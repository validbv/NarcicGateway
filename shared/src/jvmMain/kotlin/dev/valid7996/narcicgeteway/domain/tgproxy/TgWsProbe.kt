package dev.valid7996.narcicgeteway.domain.tgproxy

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.SecureRandom
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class TgProbeOutcome(
    val ok: Boolean,
    val step: String?,
    val ms: Long,
)

/**
 * Pure Java TLS + HTTP/1.1 + RFC 6455 WebSocket prober performing MLM's 5-step end-to-end
 * Telegram Data Center 2 verification (`bridge page -> HELLO session -> WebSocket upgrade ->
 * OPEN + obfuscated2 req_pq_multi -> res_pq nonce verification`) without external dependencies.
 * Supports routing via an active tunnel SOCKS5 proxy OR direct + pinned clean Cloudflare IP.
 */
object TgWsProbe {
    private val BOOT_RE = Regex("BOOT=\"([A-Za-z0-9_-]{43})\"")
    private val TOKEN_RE = Regex("^[A-Za-z0-9_-]{43}$")
    private const val INTERMEDIATE = 0xeeeeeeee.toInt()
    private const val PADDED = 0xdddddddd.toInt()
    private const val ANSWER_BYTES = 4 + 24 + 16
    private const val STEP_MS = 10_000L

    suspend fun probe(
        host: String,
        secret: String,
        socksPort: Int? = null,
        pinnedIp: String? = null,
    ): TgProbeOutcome = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        fun fail(step: String) = TgProbeOutcome(false, step, System.currentTimeMillis() - t0)

        // 1. Bridge page
        val bridgePath = "/?bridge=${TgLink.capability(host, secret)}"
        val pageRes = withTimeoutOrNull(STEP_MS) {
            runCatching { httpRequest(host, 443, "GET", bridgePath, emptyMap(), null, socksPort, pinnedIp) }.getOrNull()
        }
        val bootstrap = pageRes?.takeIf { it.code == 200 }?.bodyText?.let { BOOT_RE.find(it)?.groupValues?.get(1) }
            ?: return@withContext fail("page")

        // 2. Session
        val sessionRes = withTimeoutOrNull(STEP_MS) {
            runCatching {
                httpRequest(
                    host = host,
                    port = 443,
                    method = "POST",
                    path = "/api/v1/session",
                    headers = mapOf(
                        "Authorization" to "Bearer $bootstrap",
                        "Content-Type" to "application/octet-stream",
                    ),
                    body = TgFrames.HELLO_FRAME,
                    socksPort = socksPort,
                    pinnedIp = pinnedIp,
                )
            }.getOrNull()
        } ?: return@withContext fail("session")

        val carrierMode = sessionRes.headers["x-carrier-mode"]?.trim()
        val sessionToken = sessionRes.headers["x-session-token"]?.trim()
        if (sessionRes.code != 200 || carrierMode != "websocket" || sessionToken == null || !TOKEN_RE.matches(sessionToken)) {
            return@withContext fail("session")
        }

        // 3. WebSocket upgrade + 4. obfuscated2 stream + 5. Telegram res_pq verification
        val ssl = runCatching { openTlsSocket(host, 443, socksPort, pinnedIp, 10_000) }.getOrNull()
            ?: return@withContext fail("socket")

        return@withContext ssl.use { sock ->
            sock.soTimeout = STEP_MS.toInt()
            val out = sock.outputStream
            val input = sock.inputStream
            val wsKeyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val wsKeyB64 = java.util.Base64.getEncoder().encodeToString(wsKeyBytes)
            val upgradeReq = buildString {
                append("GET /api/v1/ws HTTP/1.1\r\n")
                append("Host: ").append(host).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(wsKeyB64).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Sec-WebSocket-Protocol: tproxy-v1.").append(sessionToken).append("\r\n")
                append("\r\n")
            }
            out.write(upgradeReq.toByteArray(Charsets.US_ASCII))
            out.flush()

            val headerText = readHttpHeaders(input) ?: return@withContext fail("socket")
            val statusLine = headerText.lineSequence().firstOrNull().orEmpty()
            if (!statusLine.contains("101")) return@withContext fail("socket")

            val padded = TgLink.isPadded(secret)
            val obfs = TgObfs2Client(TgLink.keyBytes(secret), dc = 2, tag = if (padded) PADDED else INTERMEDIATE)
            val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
            writeWsBinaryFrame(out, TgFrames.encode(TgFrames.OPEN, 1))
            writeWsBinaryFrame(out, TgFrames.encode(TgFrames.DATA, 1, obfs.header + obfs.seal(reqPqMulti(nonce))))

            val deadline = System.currentTimeMillis() + STEP_MS
            var plain = ByteArray(0)
            var sawData = false
            var closedByRelay = false

            while (System.currentTimeMillis() < deadline) {
                val frame = runCatching { readWsFrame(input) }.getOrNull() ?: break
                if (frame.opcode == 8) break
                if (frame.opcode == 9) {
                    runCatching { writeWsPong(out, frame.payload) }
                    continue
                }
                if (frame.opcode != 2) continue
                val tgFrames = TgFrames.parse(frame.payload) ?: continue
                for (f in tgFrames) {
                    if (f.stream != 1) continue
                    if (f.type == TgFrames.CLOSE) {
                        closedByRelay = true
                        break
                    }
                    if (f.type == TgFrames.DATA) {
                        sawData = true
                        plain += obfs.open(f.payload)
                        if (plain.size >= ANSWER_BYTES && isResPq(plain, nonce)) {
                            runCatching { writeWsBinaryFrame(out, TgFrames.encode(TgFrames.CLOSE, 1)) }
                            return@withContext TgProbeOutcome(true, null, System.currentTimeMillis() - t0)
                        }
                    }
                }
                if (closedByRelay) break
            }

            return@withContext when {
                closedByRelay && !sawData -> fail("stream")
                else -> fail("telegram")
            }
        }
    }

    suspend fun quickBridgeShot(
        host: String,
        secret: String,
        pinnedIp: String,
        socksPort: Int? = null,
    ): Long? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(6_000L) {
            val t0 = System.currentTimeMillis()
            val path = "/?bridge=${TgLink.capability(host, secret)}"
            val res = runCatching { httpRequest(host, 443, "GET", path, emptyMap(), null, socksPort, pinnedIp) }.getOrNull()
            if (res?.code == 200 && res.bodyText.contains("BOOT=")) System.currentTimeMillis() - t0 else null
        }
    }

    private data class HttpResp(
        val code: Int,
        val headers: Map<String, String>,
        val bodyText: String,
    )

    private fun httpRequest(
        host: String,
        port: Int,
        method: String,
        path: String,
        headers: Map<String, String>,
        body: ByteArray?,
        socksPort: Int?,
        pinnedIp: String?,
    ): HttpResp {
        openTlsSocket(host, port, socksPort, pinnedIp, 8_000).use { sock ->
            sock.soTimeout = 12_000
            val req = buildString {
                append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(host).append("\r\n")
                append("User-Agent: NarcicGetway-TgProxy\r\n")
                append("Connection: close\r\n")
                if (body != null) {
                    append("Content-Length: ").append(body.size).append("\r\n")
                }
                headers.forEach { (k, v) -> append(k).append(": ").append(v).append("\r\n") }
                append("\r\n")
            }
            val out = sock.outputStream
            out.write(req.toByteArray(Charsets.US_ASCII))
            if (body != null) out.write(body)
            out.flush()

            val input = sock.inputStream
            val hdrRaw = readHttpHeaders(input) ?: throw EOFException("empty HTTP response")
            val lines = hdrRaw.split("\r\n")
            val statusCode = lines.firstOrNull()?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: 0
            val map = LinkedHashMap<String, String>()
            for (i in 1 until lines.size) {
                val idx = lines[i].indexOf(':')
                if (idx > 0) {
                    map[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
                }
            }
            val bodyBytes = input.readBytes()
            val decoded = if (map["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                decodeChunked(bodyBytes)
            } else {
                bodyBytes
            }
            return HttpResp(statusCode, map, decoded.toString(Charsets.UTF_8))
        }
    }

    private fun openTlsSocket(
        sniHost: String,
        port: Int,
        socksPort: Int?,
        pinnedIp: String?,
        timeoutMs: Int,
    ): SSLSocket {
        val targetHost = pinnedIp?.trim()?.takeIf { it.isNotBlank() } ?: sniHost
        val raw = if (socksPort != null) {
            Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", socksPort))).apply {
                connect(InetSocketAddress.createUnresolved(targetHost, port), timeoutMs)
            }
        } else {
            Socket().apply {
                connect(InetSocketAddress(targetHost, port), timeoutMs)
            }
        }
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket(raw, sniHost, port, true) as SSLSocket
        val params = ssl.sslParameters
        params.serverNames = listOf(SNIHostName(sniHost))
        ssl.sslParameters = params
        ssl.soTimeout = timeoutMs
        ssl.startHandshake()
        return ssl
    }

    private fun readHttpHeaders(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var state = 0
        while (buf.size() < 32 * 1024) {
            val b = input.read()
            if (b < 0) return if (buf.size() > 0) buf.toString(Charsets.US_ASCII.name()) else null
            buf.write(b)
            state = when {
                (state == 0 || state == 2) && b == '\r'.code -> state + 1
                state == 1 && b == '\n'.code -> 2
                state == 3 && b == '\n'.code -> return buf.toString(Charsets.US_ASCII.name())
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return null
    }

    private fun decodeChunked(raw: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < raw.size) {
            var crlf = -1
            var i = pos
            while (i + 1 < raw.size) {
                if (raw[i] == '\r'.code.toByte() && raw[i + 1] == '\n'.code.toByte()) {
                    crlf = i
                    break
                }
                i++
            }
            if (crlf < 0) break
            val sizeStr = String(raw, pos, crlf - pos, Charsets.US_ASCII).substringBefore(';').trim()
            val chunkSize = sizeStr.toIntOrNull(16) ?: break
            pos = crlf + 2
            if (chunkSize <= 0 || pos + chunkSize > raw.size) break
            out.write(raw, pos, chunkSize)
            pos += chunkSize + 2
        }
        return out.toByteArray()
    }

    private class WsFrame(val opcode: Int, val payload: ByteArray)

    private fun writeWsBinaryFrame(out: OutputStream, payload: ByteArray) =
        writeWsFrame(out, opcode = 2, payload = payload)

    private fun writeWsPong(out: OutputStream, payload: ByteArray) =
        writeWsFrame(out, opcode = 10, payload = payload)

    private fun writeWsFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        val hdr = ByteArrayOutputStream()
        hdr.write(0x80 or (opcode and 0x0F))
        val len = payload.size
        when {
            len <= 125 -> hdr.write(0x80 or len)
            len <= 65535 -> {
                hdr.write(0x80 or 126)
                hdr.write((len ushr 8) and 0xFF)
                hdr.write(len and 0xFF)
            }
            else -> {
                hdr.write(0x80 or 127)
                val l = len.toLong()
                for (shift in 56 downTo 0 step 8) hdr.write(((l ushr shift) and 0xFFL).toInt())
            }
        }
        hdr.write(mask)
        val masked = ByteArray(len) { i -> (payload[i].toInt() xor mask[i % 4].toInt()).toByte() }
        hdr.write(masked)
        out.write(hdr.toByteArray())
        out.flush()
    }

    private fun readWsFrame(input: InputStream): WsFrame? {
        val b0 = input.read()
        if (b0 < 0) return null
        val b1 = input.read()
        if (b1 < 0) return null
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) {
            val hi = input.read(); val lo = input.read()
            if (hi < 0 || lo < 0) return null
            len = ((hi shl 8) or lo).toLong()
        } else if (len == 127L) {
            var v = 0L
            for (i in 0 until 8) {
                val b = input.read()
                if (b < 0) return null
                v = (v shl 8) or b.toLong()
            }
            len = v
        }
        if (len < 0 || len > 2 * 1024 * 1024) return null
        val mask = if (masked) readExact(input, 4) else null
        val payload = readExact(input, len.toInt())
        if (mask != null) {
            for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        }
        return WsFrame(opcode, payload)
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(buf, offset, count - offset)
            if (n < 0) throw EOFException("unexpected EOF")
            offset += n
        }
        return buf
    }

    fun reqPqMulti(nonce: ByteArray, nowSeconds: Long = System.currentTimeMillis() / 1000): ByteArray {
        val body = byteArrayOf(0xf1.toByte(), 0x8e.toByte(), 0x7e, 0xbe.toByte()) + nonce
        val message = ByteArray(20 + body.size)
        val id = nowSeconds shl 32
        for (i in 0 until 8) message[8 + i] = (id ushr (8 * i)).toByte()
        message[16] = body.size.toByte()
        body.copyInto(message, 20)
        val packet = ByteArray(4 + message.size)
        packet[0] = message.size.toByte()
        message.copyInto(packet, 4)
        return packet
    }

    fun isResPq(plain: ByteArray, nonce: ByteArray): Boolean {
        if (plain.size < ANSWER_BYTES) return false
        val constructor = (plain[24].toInt() and 0xFF) or
            ((plain[25].toInt() and 0xFF) shl 8) or
            ((plain[26].toInt() and 0xFF) shl 16) or
            ((plain[27].toInt() and 0xFF) shl 24)
        return constructor == 0x05162463 && plain.copyOfRange(28, 44).contentEquals(nonce)
    }
}
