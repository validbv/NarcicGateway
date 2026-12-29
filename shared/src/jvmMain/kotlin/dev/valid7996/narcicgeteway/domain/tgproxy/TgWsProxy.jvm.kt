package dev.valid7996.narcicgeteway.domain.tgproxy

import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Kotlin reimplementation of Flowseal/tg-ws-proxy (MIT) for Android/desktop JVM.
 * Telegram -> local MTProto proxy 127.0.0.1:1443 -> WSS kws{dc}.web.telegram.org/apiws -> DC,
 * with direct TCP to the DC as fallback. MTProto stays end-to-end encrypted; this only
 * re-wraps the obfuscated transport. Secret is never logged.
 */
actual object TgWsProxy {
    private const val PORT = 1443
    private val dcIps = mapOf(
        1 to "149.154.175.50", 2 to "149.154.167.51", 3 to "149.154.175.100",
        4 to "149.154.167.91", 5 to "149.154.171.5", 203 to "91.105.192.100",
    )
    private val running = AtomicBoolean(false)
    private val connections = AtomicInteger(0)
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "tg-ws-proxy").apply { isDaemon = true } }
    @Volatile private var server: ServerSocket? = null
    @Volatile private var secret: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }
    @Volatile private var lastDc: Int? = null
    @Volatile private var lastRoute: String = ""
    @Volatile private var pingMs: Long? = null
    private val logs = ArrayDeque<String>()

    private fun log(msg: String) {
        synchronized(logs) { logs.addLast(msg); while (logs.size > 40) logs.removeFirst() }
    }

    actual fun state(): TgWsProxyState = TgWsProxyState(
        running = running.get(), port = PORT,
        secretHex = secret.joinToString("") { "%02x".format(it) },
        connections = connections.get(), lastDc = lastDc, lastRoute = lastRoute,
        pingMs = pingMs, log = synchronized(logs) { logs.toList() },
    )

    actual fun start(): TgWsProxyState {
        if (running.get()) return state()
        return try {
            val srv = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress("127.0.0.1", PORT)) }
            server = srv; running.set(true)
            log("listening 127.0.0.1:$PORT")
            pool.execute {
                while (running.get()) {
                    try {
                        val client = srv.accept()
                        pool.execute { handle(client) }
                    } catch (e: Exception) {
                        if (running.get()) log("accept failed: ${e.message}")
                    }
                }
            }
            pool.execute { pingMs = pingDc() }
            state()
        } catch (e: Exception) {
            log("start failed: ${e.message}"); state()
        }
    }

    actual fun stop(): TgWsProxyState {
        running.set(false)
        try { server?.close() } catch (_: Exception) {}
        server = null; log("stopped")
        return state()
    }

    actual fun pingDc(): Long? {
        val t0 = System.currentTimeMillis()
        return try {
            Socket().use { it.connect(InetSocketAddress(dcIps[4], 443), 4000) }
            (System.currentTimeMillis() - t0).also { pingMs = it }
        } catch (e: Exception) { log("ping failed: ${e.message}"); null }
    }

    // --- MTProto obfuscation ---
    private class AesCtr(key: ByteArray, iv: ByteArray) {
        private val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        }
        fun apply(data: ByteArray): ByteArray = cipher.update(data) ?: ByteArray(0)
        fun skip(n: Int) { apply(ByteArray(n)) }
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun handle(client: Socket) {
        connections.incrementAndGet()
        try {
            client.soTimeout = 15000
            val cin = client.getInputStream(); val cout = client.getOutputStream()
            val init = ByteArray(64); readFully(cin, init)
            // Client -> proxy: key = SHA256(init[8..40] + secret), iv = init[40..56]
            val decKey = sha256(init.copyOfRange(8, 40) + secret)
            val clientDec = AesCtr(decKey, init.copyOfRange(40, 56))
            val plain = clientDec.apply(init)
            val tag = plain.copyOfRange(56, 60)
            val validTag = tag.all { it == 0xef.toByte() } || tag.all { it == 0xee.toByte() } || tag.all { it == 0xdd.toByte() }
            if (!validTag) { log("bad init/tag, dropped"); return }
            val dcId = (plain[60].toInt() and 0xff) or (plain[61].toInt() shl 8)
            val dc = kotlin.math.abs(dcId).takeIf { it in dcIps } ?: 4
            val media = dcId < 0
            lastDc = dc
            // Proxy -> client stream: reversed init
            val rev = init.reversedArray()
            val clientEnc = AesCtr(sha256(rev.copyOfRange(8, 40) + secret), rev.copyOfRange(40, 56))
            clientEnc.skip(64)

            // Our own init towards the DC (no secret)
            val dcInit = ByteArray(64).also { SecureRandom().nextBytes(it) }
            System.arraycopy(tag, 0, dcInit, 56, 4)
            dcInit[60] = (dcId and 0xff).toByte(); dcInit[61] = (dcId shr 8).toByte()
            val dcEnc = AesCtr(dcInit.copyOfRange(8, 40), dcInit.copyOfRange(40, 56))
            val encInit = dcEnc.apply(dcInit)
            System.arraycopy(dcInit, 0, encInit, 0, 56)
            val dcRev = dcInit.reversedArray()
            val dcDec = AesCtr(dcRev.copyOfRange(8, 40), dcRev.copyOfRange(40, 56))
            dcDec.skip(64)

            client.soTimeout = 0
            val ws = tryWs(dc, media)
            if (ws != null) {
                lastRoute = "WSS kws$dc.web.telegram.org"
                log("DC$dc${if (media) " media" else ""} via WebSocket")
                ws.sendBinary(encInit)
                bridgeWs(cin, cout, clientDec, clientEnc, ws, dcEnc, dcDec)
            } else {
                lastRoute = "direct TCP DC$dc"
                log("DC$dc via direct TCP fallback")
                Socket().use { upstream ->
                    upstream.connect(InetSocketAddress(dcIps[dc], 443), 8000)
                    val uin = upstream.getInputStream(); val uout = upstream.getOutputStream()
                    uout.write(encInit); uout.flush()
                    val t = Thread {
                        try { pump(uin, cout) { clientEnc.apply(dcDec.apply(it)) } } catch (_: Exception) {}
                        try { client.close() } catch (_: Exception) {}
                    }.apply { isDaemon = true; start() }
                    try { pump(cin, uout) { dcEnc.apply(clientDec.apply(it)) } } catch (_: Exception) {}
                    t.interrupt()
                }
            }
        } catch (e: Exception) {
            log("connection failed: ${e.message}")
        } finally {
            connections.decrementAndGet()
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) error("eof")
            off += n
        }
    }

    private fun pump(input: InputStream, output: OutputStream, transform: (ByteArray) -> ByteArray) {
        val buf = ByteArray(16384)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(transform(buf.copyOf(n))); output.flush()
        }
    }

    private fun bridgeWs(
        cin: InputStream, cout: OutputStream,
        clientDec: AesCtr, clientEnc: AesCtr,
        ws: WsClient, dcEnc: AesCtr, dcDec: AesCtr,
    ) {
        val t = Thread {
            try {
                while (true) {
                    val frame = ws.readBinary() ?: break
                    cout.write(clientEnc.apply(dcDec.apply(frame))); cout.flush()
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
        try {
            val buf = ByteArray(16384)
            while (true) {
                val n = cin.read(buf)
                if (n < 0) break
                ws.sendBinary(dcEnc.apply(clientDec.apply(buf.copyOf(n))))
            }
        } catch (_: Exception) {}
        ws.close(); t.interrupt()
    }

    private fun tryWs(dc: Int, media: Boolean): WsClient? {
        val host = if (media) "kws$dc-1.web.telegram.org" else "kws$dc.web.telegram.org"
        return try { WsClient(host, "/apiws").also { it.handshake() } }
        catch (e: Exception) { log("WS $host failed: ${e.message}"); null }
    }

    /** Minimal RFC6455 client: TLS, masked binary frames. */
    private class WsClient(private val host: String, private val path: String) {
        private val socket: SSLSocket = (SSLSocketFactory.getDefault().createSocket() as SSLSocket).apply {
            connect(InetSocketAddress(host, 443), 8000); soTimeout = 10000; startHandshake()
        }
        private val input = socket.getInputStream()
        private val output = socket.getOutputStream()
        private val random = SecureRandom()

        fun handshake() {
            val key = Base64.getEncoder().encodeToString(ByteArray(16).also { random.nextBytes(it) })
            val req = "GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n" +
                "Sec-WebSocket-Protocol: binary\r\nOrigin: https://web.telegram.org\r\n\r\n"
            output.write(req.toByteArray(Charsets.US_ASCII)); output.flush()
            val head = StringBuilder()
            val buf = ByteArray(1)
            while (!head.endsWith("\r\n\r\n")) {
                val n = input.read(buf); if (n < 0) error("ws eof")
                head.append(buf[0].toInt().toChar())
                if (head.length > 8192) error("ws head too large")
            }
            if (!head.contains("101")) error("ws upgrade rejected: ${head.lineSequence().firstOrNull()}")
            socket.soTimeout = 0
        }

        @Synchronized
        fun sendBinary(data: ByteArray) {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            val head = ArrayList<Byte>()
            head.add(0x82.toByte())
            when {
                data.size < 126 -> head.add((0x80 or data.size).toByte())
                data.size <= 0xffff -> {
                    head.add((0x80 or 126).toByte())
                    head.add((data.size shr 8).toByte()); head.add(data.size.toByte())
                }
                else -> {
                    head.add((0x80 or 127).toByte())
                    for (i in 7 downTo 0) head.add((data.size.toLong() shr (8 * i)).toByte())
                }
            }
            head.addAll(mask.toList())
            output.write(head.toByteArray())
            output.write(ByteArray(data.size) { i -> (data[i].toInt() xor mask[i % 4].toInt()).toByte() })
            output.flush()
        }

        fun readBinary(): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val b0 = input.read(); if (b0 < 0) return null
                val b1 = input.read(); if (b1 < 0) return null
                val fin = b0 and 0x80 != 0
                val opcode = b0 and 0x0f
                var len = (b1 and 0x7f).toLong()
                if (len == 126L) len = ((input.read() shl 8) or input.read()).toLong()
                if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or input.read().toLong() } }
                val mask = if (b1 and 0x80 != 0) ByteArray(4).also { readFullyWs(it) } else null
                val payload = ByteArray(len.toInt()).also { readFullyWs(it) }
                if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                when (opcode) {
                    8 -> return null
                    9 -> sendPong(payload)
                    0, 1, 2 -> { out.write(payload); if (fin) return out.toByteArray() }
                }
            }
        }

        private fun readFullyWs(buf: ByteArray) {
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n < 0) error("ws eof")
                off += n
            }
        }

        @Synchronized
        private fun sendPong(payload: ByteArray) {
            val mask = ByteArray(4).also { random.nextBytes(it) }
            output.write(byteArrayOf(0x8a.toByte(), (0x80 or payload.size).toByte()) + mask +
                ByteArray(payload.size) { i -> (payload[i].toInt() xor mask[i % 4].toInt()).toByte() })
            output.flush()
        }

        fun close() { try { socket.close() } catch (_: Exception) {} }
    }
}
