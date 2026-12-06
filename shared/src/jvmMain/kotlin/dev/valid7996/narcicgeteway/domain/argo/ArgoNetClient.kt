package dev.valid7996.narcicgeteway.domain.argo

import dev.valid7996.narcicgeteway.platform.httpGetResponse
import dev.valid7996.narcicgeteway.platform.rawHttpExchange
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLException
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket

/**
 * Pure JVM HTTPS / TLS / SOCKS5 transport layer for ArgoVPN:
 * authentication handshake, keepalive/disconnect session requests, Telegram/GitHub fetching,
 * direct TLS SNI handshake probing, 256 KB carry check, and `cdn-cgi/trace` exit inspection.
 */
object ArgoNetClient {
    const val CARRY_URL = "https://cachefly.cachefly.net/1mb.test"
    const val CARRY_FALLBACK_URL = "https://speed.cloudflare.com/__down?bytes=262144"
    const val TRACE_URL = "https://www.cloudflare.com/cdn-cgi/trace"
    const val CARRY_UA = "Mozilla/5.0 (Linux; Android)"
    const val AUTH_UA = "okhttp/4.12.0"

    private val TRACE_LOC_RE = Regex("(?m)^loc=([A-Z]{2})")
    private val TRACE_IP_RE = Regex("(?m)^ip=(\\S+)")

    data class AuthResult(
        val ok: Boolean,
        val ms: Long,
        val code: Int = 0,
        val dead: Boolean = false,
        val error: String = "",
        val session: ArgoSessionInfo? = null,
    )

    data class FetchResult(
        val ok: Boolean,
        val code: Int,
        val body: String,
        val error: String = "",
    )

    data class TraceInfo(
        val ok: Boolean,
        val loc: String = "",
        val ip: String = "",
        val ms: Long = 0L,
    )

    data class CarryInfo(
        val carried: Boolean,
        val bytes: Long,
        val elapsedMs: Long,
        val kbps: Long,
    )

    fun authenticate(
        host: String,
        port: Int = 443,
        protocol: String = "A",
        connectIp: String = "",
        timeoutMs: Int = 8_000,
        clockOffsetSec: Long = 0L,
    ): AuthResult {
        val req = try {
            ArgoProtocol.authRequest(protocol = protocol, clockOffsetSec = clockOffsetSec)
        } catch (e: Throwable) {
            return AuthResult(ok = false, ms = 0L, error = "ساخت درخواست ناموفق بود: ${e.message}")
        }
        val started = System.currentTimeMillis()
        val url = if (port != 443) "https://$host:$port/" else "https://$host/"
        val cleanConnectIp = connectIp.trim()
        val resolver: ((String) -> Array<InetAddress>?)? = if (cleanConnectIp.isNotEmpty()) {
            { arrayOf(InetAddress.getByName(cleanConnectIp)) }
        } else {
            null
        }
        return try {
            val resp = rawHttpExchange(
                method = "GET",
                url = url,
                headers = mapOf(
                    "Authorization" to req.header,
                    "User-Agent" to AUTH_UA,
                    "Accept" to "*/*",
                ),
                body = null,
                socksPort = null,
                connectTimeoutMs = timeoutMs,
                readTimeoutMs = timeoutMs,
                redirects = 0,
                hostResolver = resolver,
            )
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            val code = resp.code
            if (code in 200..299) {
                val limited = resp.body.take(65536).trim()
                val session = runCatching {
                    ArgoProtocol.openAnswer(req, limited, clockOffsetSec)
                }.getOrNull()
                if (session != null) {
                    AuthResult(ok = true, ms = elapsed, code = code, session = session)
                } else {
                    AuthResult(
                        ok = false,
                        ms = elapsed,
                        code = code,
                        dead = true,
                        error = "پاسخ سرور باز نشد — این دامنه سرور آرگو نیست",
                    )
                }
            } else {
                val cfDead = code == 521 || code == 522 || code == 523 || code == 530
                val reason = when {
                    cfDead -> "سرور پشت این دامنه خاموش است یا دامنه دیگر به آرگو اشاره نمی‌کند"
                    code == 401 || code == 403 -> "سرور درخواست را نپذیرفت"
                    code == 404 -> "این دامنه سرور آرگو نیست"
                    else -> "پاسخ نامعتبر"
                }
                AuthResult(
                    ok = false,
                    ms = elapsed,
                    code = code,
                    dead = cfDead || code == 404,
                    error = "$reason (کد $code)",
                )
            }
        } catch (t: Throwable) {
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            val msg = t.message.orEmpty()
            val certMismatch = cleanConnectIp.isNotEmpty() && (
                t is SSLPeerUnverifiedException ||
                    (t is SSLException && msg.contains("certificate", ignoreCase = true))
                )
            when {
                certMismatch -> AuthResult(
                    ok = false,
                    ms = elapsed,
                    dead = true,
                    error = "این دامنه دیگر پشت کلادفلر نیست",
                )
                t is UnknownHostException -> AuthResult(
                    ok = false,
                    ms = elapsed,
                    dead = true,
                    error = "دامنه دیگر وجود ندارد",
                )
                t is ConnectException -> AuthResult(
                    ok = false,
                    ms = elapsed,
                    error = "اتصال رد شد",
                )
                t is InterruptedIOException -> AuthResult(
                    ok = false,
                    ms = elapsed,
                    error = "بی‌پاسخ (مهلت تمام شد)",
                )
                t is IOException && msg.contains("reset", ignoreCase = true) -> AuthResult(
                    ok = false,
                    ms = elapsed,
                    error = "اتصال در میانه قطع شد (احتمالاً فیلتر)",
                )
                else -> AuthResult(
                    ok = false,
                    ms = elapsed,
                    error = msg.ifBlank { "خطای شبکه" },
                )
            }
        }
    }

    fun sessionRequest(
        kind: String,
        host: String,
        port: Int,
        session: ArgoSessionInfo,
        socksPort: Int?,
        timeoutMs: Int = 8_000,
    ): Pair<Boolean, Int> = try {
        val url = if (port != 443) "https://$host:$port/" else "https://$host/"
        val header = ArgoProtocol.sessionHeader(kind, session)
        val resp = rawHttpExchange(
            method = "GET",
            url = url,
            headers = mapOf(
                "Authorization" to header,
                "User-Agent" to AUTH_UA,
                "Accept" to "*/*",
            ),
            body = null,
            socksPort = socksPort,
            connectTimeoutMs = timeoutMs,
            readTimeoutMs = timeoutMs,
            redirects = 0,
        )
        val ok = resp.code in 200..299 && (resp.body.length % 2 == 1)
        ok to resp.code
    } catch (_: Throwable) {
        false to 0
    }

    fun fetchText(
        url: String,
        socksPort: Int? = null,
        connectTimeoutMs: Int = 8_000,
        readTimeoutMs: Int = 15_000,
        headers: Map<String, String> = emptyMap(),
    ): FetchResult {
        if (headers.isEmpty()) {
            return try {
                val res = httpGetResponse(
                    url = url,
                    userAgent = CARRY_UA,
                    socksPort = socksPort,
                    connectTimeoutMs = connectTimeoutMs,
                    readTimeoutMs = readTimeoutMs,
                )
                FetchResult(ok = true, code = res.code, body = res.body)
            } catch (t: Throwable) {
                val codeMatch = Regex("HTTP (\\d{3})").find(t.message.orEmpty())
                val code = codeMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                FetchResult(ok = false, code = code, body = "", error = t.message.orEmpty())
            }
        }
        return try {
            val res = rawHttpExchange(
                method = "GET",
                url = url,
                headers = mapOf("User-Agent" to CARRY_UA, "Accept" to "*/*") + headers,
                body = null,
                socksPort = socksPort,
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs,
                redirects = 5,
            )
            FetchResult(ok = res.code in 200..299, code = res.code, body = res.body)
        } catch (t: Throwable) {
            FetchResult(ok = false, code = 0, body = "", error = t.message.orEmpty())
        }
    }

    fun tlsProbe(
        ip: String,
        sniHost: String,
        port: Int = 443,
        timeoutMs: Int = 4_000,
    ): Long {
        val started = System.currentTimeMillis()
        var tcp: Socket? = null
        var tls: SSLSocket? = null
        return try {
            tcp = Socket()
            tcp.tcpNoDelay = true
            tcp.soTimeout = timeoutMs
            tcp.connect(InetSocketAddress(InetAddress.getByName(ip), port), timeoutMs)
            val factory = HttpsURLConnection.getDefaultSSLSocketFactory()
            tls = factory.createSocket(tcp, sniHost, port, true) as SSLSocket
            tls.useClientMode = true
            tls.soTimeout = timeoutMs
            tls.sslParameters = SSLParameters().apply {
                endpointIdentificationAlgorithm = "HTTPS"
                serverNames = listOf(SNIHostName(sniHost))
            }
            tls.startHandshake()
            (System.currentTimeMillis() - started).coerceAtLeast(1L)
        } catch (_: Throwable) {
            -1L
        } finally {
            runCatching { tls?.close() }
            runCatching { tcp?.close() }
        }
    }

    fun traceViaSocks(socksPort: Int, timeoutMs: Int = 15_000): TraceInfo {
        val started = System.currentTimeMillis()
        return try {
            val resp = rawHttpExchange(
                method = "GET",
                url = TRACE_URL,
                headers = mapOf("User-Agent" to CARRY_UA, "Accept" to "text/plain"),
                socksPort = socksPort,
                connectTimeoutMs = timeoutMs,
                readTimeoutMs = timeoutMs,
                redirects = 2,
            )
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            val loc = TRACE_LOC_RE.find(resp.body)?.groupValues?.getOrNull(1).orEmpty()
            val ip = TRACE_IP_RE.find(resp.body)?.groupValues?.getOrNull(1).orEmpty()
            val ok = resp.code in 200..299 && ip.isNotEmpty()
            TraceInfo(ok = ok, loc = loc, ip = ip, ms = elapsed)
        } catch (_: Throwable) {
            TraceInfo(ok = false)
        }
    }

    fun carryViaSocks(
        socksPort: Int,
        targetBytes: Long = 262_144L,
        minPassBytes: Long = 250_000L,
        timeoutMs: Int = 20_000,
    ): CarryInfo {
        val first = attemptCarryUrl(
            url = CARRY_URL,
            useRange = true,
            socksPort = socksPort,
            targetBytes = targetBytes,
            minPassBytes = minPassBytes,
            timeoutMs = timeoutMs,
        )
        if (first.carried) return first
        val second = attemptCarryUrl(
            url = CARRY_FALLBACK_URL,
            useRange = false,
            socksPort = socksPort,
            targetBytes = targetBytes,
            minPassBytes = minPassBytes,
            timeoutMs = timeoutMs,
        )
        return if (second.bytes > first.bytes) second else first
    }

    private fun attemptCarryUrl(
        url: String,
        useRange: Boolean,
        socksPort: Int,
        targetBytes: Long,
        minPassBytes: Long,
        timeoutMs: Int,
    ): CarryInfo {
        val started = System.currentTimeMillis()
        return try {
            val headers = buildMap {
                put("User-Agent", CARRY_UA)
                put("Accept", "*/*")
                if (useRange) put("Range", "bytes=0-${targetBytes - 1}")
            }
            val resp = rawHttpExchange(
                method = "GET",
                url = url,
                headers = headers,
                socksPort = socksPort,
                connectTimeoutMs = timeoutMs,
                readTimeoutMs = timeoutMs,
                redirects = 2,
                discardBody = true,
            )
            val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            val passed = resp.code in 200..299 && resp.bytes >= minPassBytes
            val kbps = if (resp.bytes > 0L) (resp.bytes * 8L / elapsed).coerceAtLeast(1L) else 0L
            CarryInfo(carried = passed, bytes = resp.bytes, elapsedMs = elapsed, kbps = kbps)
        } catch (_: Throwable) {
            CarryInfo(carried = false, bytes = 0L, elapsedMs = System.currentTimeMillis() - started, kbps = 0L)
        }
    }
}
