package dev.valid7996.narcicgeteway.platform

import dev.valid7996.narcicgeteway.domain.config.LocalProxyAuth
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.SocketFactory
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

internal object JvmRuntime {
    val android: Boolean = System.getProperty("java.vm.name").orEmpty().contains("Dalvik", ignoreCase = true) ||
        System.getProperty("java.vendor").orEmpty().contains("Android", ignoreCase = true)

    val resolvesThroughProxy: Boolean get() = !android
}

internal class RawHttpResponse(
    val code: Int,
    val body: String,
    val headers: Map<String, String>,
    val rawBytes: ByteArray = ByteArray(0),
    val bytes: Long = rawBytes.size.toLong(),
    val wallNanos: Long = 0L,
    val ttfbNanos: Long = 0L,
    val serverMillis: Double = 0.0,
)

internal fun socks5Handshake(raw: Socket, host: String, port: Int, auth: LocalProxyAuth.Credentials?) {
    val out = raw.getOutputStream()
    val inp = raw.getInputStream()
    out.write(if (auth != null) byteArrayOf(5, 2, 0, 2) else byteArrayOf(5, 1, 0))
    out.flush()
    val method = readExactly(inp, 2)
    if (method[0].toInt() != 5) throw IOException("not a SOCKS5 proxy")
    when (method[1].toInt() and 0xff) {
        0 -> Unit
        2 -> {
            val credentials = auth ?: throw IOException("the local proxy wants a password")
            val user = credentials.user.encodeToByteArray()
            val pass = credentials.pass.encodeToByteArray()
            out.write(byteArrayOf(1, user.size.toByte()) + user + byteArrayOf(pass.size.toByte()) + pass)
            out.flush()
            val reply = readExactly(inp, 2)
            if (reply[1].toInt() != 0) throw IOException("the local proxy refused the password")
        }
        else -> throw IOException("the local proxy offered no usable login")
    }
    // Dial target may be an IP literal (ATYP 1/4) so the proxy never has
    // to resolve a name itself: a proxy-side DNS failure (NXDOMAIN from a
    // poisoned/filtered resolver, device log 2026-12-29) otherwise closes
    // the connection before TLS even starts, which surfaced as
    // SSLHandshakeException "connection closed". Domain targets keep
    // ATYP 3 exactly as before.
    val ipv4 = parseIpv4Literal(host)
    val ipv6 = if (ipv4 == null && host.contains(':')) {
        runCatching { InetAddress.getByName(host).address }.getOrNull()?.takeIf { it.size == 16 }
    } else {
        null
    }
    val request = when {
        ipv4 != null -> byteArrayOf(5, 1, 0, 1) + ipv4
        ipv6 != null -> byteArrayOf(5, 1, 0, 4) + ipv6
        else -> {
            val name = host.encodeToByteArray()
            require(name.size in 1..255) { "bad host name" }
            byteArrayOf(5, 1, 0, 3, name.size.toByte()) + name
        }
    }
    out.write(request + byteArrayOf((port shr 8).toByte(), port.toByte()))
    out.flush()
    val reply = readExactly(inp, 4)
    if (reply[0].toInt() != 5) throw IOException("bad SOCKS reply version")
    if (reply[1].toInt() != 0) throw IOException("the tunnel could not reach $host (SOCKS ${reply[1].toInt() and 0xff})")
    when (reply[3].toInt() and 0xff) {
        1 -> readExactly(inp, 4 + 2)
        3 -> readExactly(inp, (readExactly(inp, 1)[0].toInt() and 0xff) + 2)
        4 -> readExactly(inp, 16 + 2)
        else -> throw IOException("bad SOCKS reply")
    }
}

internal fun readExactly(inp: InputStream, count: Int): ByteArray {
    val bytes = ByteArray(count)
    var read = 0
    while (read < count) {
        val n = inp.read(bytes, read, count - read)
        if (n < 0) throw EOFException("the proxy closed the connection")
        read += n
    }
    return bytes
}

/** Strict dotted-quad parse; null for anything that is not an IPv4 literal. */
internal fun parseIpv4Literal(host: String): ByteArray? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val bytes = ByteArray(4)
    for (i in 0..3) {
        val part = parts[i]
        if (part.isEmpty() || part.length > 3 || !part.all { it.isDigit() }) return null
        val v = part.toInt()
        if (v !in 0..255) return null
        bytes[i] = v.toByte()
    }
    return bytes
}

/**
 * HTTP CONNECT through a mixed SOCKS/HTTP inbound (Lantern/Radiance on
 * [dev.valid7996.narcicgeteway.domain.config.LocalPorts.LANTERN_SOCKS]).
 * The target may be a domain or an IP literal; IP-literal targets skip
 * proxy-side DNS entirely (see [socks5Handshake]). No Proxy-Authorization
 * is sent: the mixed inbound needs none, and the local-proxy credentials
 * belong to the Xray front inbound, not to Lantern. A non-200 answer is
 * reported by status code only, never by echoing proxy headers.
 */
internal fun httpConnectHandshake(raw: Socket, host: String, port: Int) {
    val shownHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
    val out = raw.getOutputStream()
    out.write(
        (
            "CONNECT $shownHost:$port HTTP/1.1\r\n" +
                "Host: $shownHost:$port\r\n" +
                "Proxy-Connection: keep-alive\r\n" +
                "\r\n"
            ).encodeToByteArray(),
    )
    out.flush()
    // Byte-wise reads on the unbuffered stream: nothing past the header
    // terminator may be swallowed before TLS starts on this socket.
    val inp = raw.getInputStream()
    val statusLine = readHttpLine(inp) ?: throw EOFException("the proxy closed the CONNECT")
    val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
        ?: throw IOException("bad CONNECT status line")
    while (true) {
        val line = readHttpLine(inp) ?: throw EOFException("the CONNECT headers were cut short")
        if (line.isEmpty()) break
    }
    if (code != 200) throw IOException("HTTP CONNECT to $host:$port refused (HTTP $code)")
}

/**
 * Fast liveness check for a candidate local SOCKS port: TCP connect plus
 * the SOCKS5 greeting, each bounded by [timeoutMs]. Closed loopback ports
 * refuse instantly, but a blackholing listener (accepts, never answers)
 * previously cost the full connect/read timeout per dead candidate
 * (~1 min for 8 ports in the 2026-12-29 device log). No credentials are
 * sent; a port that merely asks for auth still counts as alive.
 */
internal fun socks5PortAlive(port: Int, timeoutMs: Int = 450): Boolean = runCatching {
    Socket().use { raw ->
        raw.tcpNoDelay = true
        raw.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
        raw.soTimeout = timeoutMs
        val out = raw.getOutputStream()
        out.write(byteArrayOf(5, 2, 0, 2))
        out.flush()
        val method = readExactly(raw.getInputStream(), 2)
        method[0].toInt() == 5 && (method[1].toInt() and 0xff) in setOf(0, 2)
    }
}.getOrDefault(false)

internal fun rawHttpViaSocks(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: ByteArray?,
    socksPort: Int,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    redirects: Int = 5,
    onOpenSocket: ((Socket) -> Unit)? = null,
    dialHost: String? = null,
    strictTls: Boolean = false,
    handshakeTimeoutMs: Int = 10_000,
    tlsServerName: String? = null,
): RawHttpResponse = rawHttpExchange(
    method = method,
    url = url,
    headers = headers,
    body = body,
    uploadBytes = 0,
    socksPort = socksPort,
    connectTimeoutMs = connectTimeoutMs,
    readTimeoutMs = readTimeoutMs,
    redirects = redirects,
    discardBody = false,
    onOpenSocket = onOpenSocket,
    dialHost = dialHost,
    strictTls = strictTls,
    handshakeTimeoutMs = handshakeTimeoutMs,
    tlsServerName = tlsServerName,
)

/**
 * Same exchange as [rawHttpViaSocks] but tunnelled with HTTP CONNECT
 * through a mixed SOCKS/HTTP inbound. [dialHost] overrides only the
 * CONNECT target (e.g. a DoH-resolved IP); TLS SNI, hostname verification
 * and the Host header still use the URL host.
 */
internal fun rawHttpViaHttpConnect(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: ByteArray?,
    proxyPort: Int,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    redirects: Int = 5,
    dialHost: String? = null,
    strictTls: Boolean = false,
    handshakeTimeoutMs: Int = 10_000,
    tlsServerName: String? = null,
): RawHttpResponse = rawHttpExchange(
    method = method,
    url = url,
    headers = headers,
    body = body,
    uploadBytes = 0,
    httpProxyPort = proxyPort,
    connectTimeoutMs = connectTimeoutMs,
    readTimeoutMs = readTimeoutMs,
    redirects = redirects,
    discardBody = false,
    dialHost = dialHost,
    strictTls = strictTls,
    handshakeTimeoutMs = handshakeTimeoutMs,
    tlsServerName = tlsServerName,
)

/**
 * Executes an HTTP/1.1 (+ optional TLS) exchange directly over a raw [Socket] (or via local SOCKS5),
 * invoking [onOpenSocket] before connect/IO so coroutine cancellation can immediately close the socket
 * without contending on JDK `HttpURLConnection` monitors.
 */
internal fun rawHttpExchange(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: ByteArray? = null,
    uploadBytes: Int = 0,
    socksPort: Int? = null,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    redirects: Int = 5,
    discardBody: Boolean = false,
    socketFactory: SocketFactory? = null,
    hostResolver: ((String) -> Array<InetAddress>?)? = null,
    onOpenSocket: ((Socket) -> Unit)? = null,
    httpProxyPort: Int? = null,
    dialHost: String? = null,
    strictTls: Boolean = false,
    tlsServerName: String? = null,
    handshakeTimeoutMs: Int = 10_000,
): RawHttpResponse {
    val uri = URI(url)
    val https = uri.scheme.equals("https", ignoreCase = true)
    if (!https && !uri.scheme.equals("http", ignoreCase = true)) throw IOException("unsupported address $url")
    val host = uri.host?.removePrefix("[")?.removeSuffix("]") ?: throw IOException("no host in $url")
    val port = if (uri.port > 0) uri.port else if (https) 443 else 80
    val target = (uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
    val shownHost = if (host.contains(':')) "[$host]" else host
    val hostHeader = if (port == (if (https) 443 else 80)) shownHost else "$shownHost:$port"

    val raw = if (socksPort == null && socketFactory != null) socketFactory.createSocket() else Socket()
    var redirectUrl: String? = null
    var redirectMethod = method
    var redirectBody = body
    var redirectUploadBytes = uploadBytes
    try {
        onOpenSocket?.invoke(raw)
        raw.tcpNoDelay = true
        // Proxy/TLS handshakes get their own bounded budget; the long
        // read timeout only applies once the request is on the wire. A
        // blackholing candidate must not cost readTimeoutMs per probe.
        raw.soTimeout = handshakeTimeoutMs
        if (httpProxyPort != null) {
            raw.connect(InetSocketAddress("127.0.0.1", httpProxyPort), connectTimeoutMs)
            httpConnectHandshake(raw, dialHost ?: host, port)
        } else if (socksPort != null) {
            raw.connect(InetSocketAddress("127.0.0.1", socksPort), connectTimeoutMs)
            socks5Handshake(raw, dialHost ?: host, port, LocalProxyAuth.current)
        } else {
            val resolved = hostResolver?.invoke(host)
                ?.let { addrs -> addrs.firstOrNull { it is java.net.Inet4Address } ?: addrs.firstOrNull() }
            val endpoint = resolved?.let { InetSocketAddress(it, port) } ?: InetSocketAddress(host, port)
            raw.connect(endpoint, connectTimeoutMs)
        }
        val socket: Socket = if (https) {
            tlsOver(
                raw, host, port, readTimeoutMs,
                // Credential-bearing callers pass strictTls=true: the
                // tunnel is untrusted transport, so the platform trust
                // store and HTTPS hostname verification always apply.
                permissive = !strictTls && (socksPort != null || httpProxyPort != null),
                tlsServerName = tlsServerName,
                handshakeTimeoutMs = handshakeTimeoutMs,
            )
        } else {
            raw.also { it.soTimeout = readTimeoutMs }
        }
        val out = BufferedOutputStream(socket.getOutputStream())
        val contentLength = when {
            uploadBytes > 0 -> uploadBytes
            body != null -> body.size
            else -> -1
        }
        val head = buildString {
            append(method).append(' ').append(target).append(" HTTP/1.1\r\n")
            append("Host: ").append(hostHeader).append("\r\n")
            headers.forEach { (key, value) ->
                val lower = key.lowercase()
                if (lower != "host" && lower != "connection" && lower != "content-length" && lower != "accept-encoding") {
                    append(key).append(": ").append(value).append("\r\n")
                }
            }
            if (headers.keys.none { it.equals("accept", ignoreCase = true) }) append("Accept: */*\r\n")
            append("Accept-Encoding: identity\r\n")
            if (contentLength >= 0) append("Content-Length: ").append(contentLength).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        val t0 = System.nanoTime()
        out.write(head.encodeToByteArray())
        if (uploadBytes > 0) {
            val chunk = ByteArray(minOf(64 * 1024, uploadBytes))
            var remaining = uploadBytes
            while (remaining > 0) {
                val n = minOf(chunk.size, remaining)
                out.write(chunk, 0, n)
                remaining -= n
            }
        } else if (body != null) {
            out.write(body)
        }
        out.flush()

        val inp = BufferedInputStream(socket.getInputStream())
        var code: Int
        val responseHeaders = LinkedHashMap<String, String>()
        while (true) {
            val statusLine = readHttpLine(inp) ?: throw EOFException("the server sent no response")
            code = statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("bad status line")
            responseHeaders.clear()
            while (true) {
                val line = readHttpLine(inp) ?: throw EOFException("the response headers were cut short")
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon <= 0) continue
                val name = line.substring(0, colon).trim().lowercase()
                val value = line.substring(colon + 1).trim()
                responseHeaders[name] = responseHeaders[name]?.let { "$it, $value" } ?: value
            }
            if (code in 100..199) continue
            break
        }
        val ttfb = (System.nanoTime() - t0).coerceAtLeast(1L)

        val location = responseHeaders["location"]
        if (code in 300..399 && code != 304 && location != null && redirects > 0) {
            val keep = code == 307 || code == 308
            redirectUrl = uri.resolve(location).toString()
            redirectMethod = if (keep) method else "GET"
            redirectBody = if (keep) body else null
            redirectUploadBytes = if (keep) uploadBytes else 0
        } else {
            val bodyless = method.equals("HEAD", ignoreCase = true) || code == 204 || code == 304
            val (payload, bodyBytes) = if (bodyless) {
                ByteArray(0) to 0L
            } else {
                readHttpBodyCounted(inp, responseHeaders, discardBody)
            }
            val wall = (System.nanoTime() - t0).coerceAtLeast(1L)
            val measuredBytes = if (uploadBytes > 0) uploadBytes.toLong() else bodyBytes
            val serverMillis = parseServerTimingMillis(responseHeaders["server-timing"])
            return RawHttpResponse(
                code = code,
                body = if (discardBody) "" else payload.decodeToString(),
                headers = responseHeaders,
                rawBytes = payload,
                bytes = measuredBytes,
                wallNanos = wall,
                ttfbNanos = ttfb,
                serverMillis = serverMillis,
            )
        }
    } finally {
        runCatching { raw.close() }
    }
    val redirectHost = runCatching { URI(redirectUrl!!).host }.getOrNull()
    val sameHost = redirectHost != null && redirectHost.equals(host, ignoreCase = true)
    return rawHttpExchange(
        method = redirectMethod,
        url = redirectUrl!!,
        headers = headers,
        body = redirectBody,
        uploadBytes = redirectUploadBytes,
        socksPort = socksPort,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
        redirects = redirects - 1,
        discardBody = discardBody,
        socketFactory = socketFactory,
        hostResolver = hostResolver,
        onOpenSocket = onOpenSocket,
        httpProxyPort = httpProxyPort,
        // A pre-resolved dial IP / SNI override is only valid for the
        // original host; a cross-host redirect dials by name again.
        dialHost = if (sameHost) dialHost else null,
        strictTls = strictTls,
        tlsServerName = if (sameHost) tlsServerName else null,
        handshakeTimeoutMs = handshakeTimeoutMs,
    )
}

private fun tlsOver(
    raw: Socket,
    host: String,
    port: Int,
    readTimeoutMs: Int,
    permissive: Boolean,
    tlsServerName: String? = null,
    handshakeTimeoutMs: Int = 10_000,
): SSLSocket {
    val factory: SSLSocketFactory = if (permissive) {
        permissiveSslSocketFactory
    } else {
        HttpsURLConnection.getDefaultSSLSocketFactory()
    }
    val tls = factory.createSocket(raw, host, port, true) as SSLSocket
    tls.useClientMode = true
    tls.sslParameters = tls.sslParameters.apply {
        if (!permissive || !isIpLiteral(host)) {
            endpointIdentificationAlgorithm = "HTTPS"
        } else {
            endpointIdentificationAlgorithm = null
        }
        // SNI is the real hostname even when the proxy dialled an IP
        // literal; for IP-literal URLs (DoH endpoints) the caller may
        // name the resolver host so SNI-routing servers answer, while
        // verification above still checks the URL host / IP SAN.
        val sni = tlsServerName ?: host.takeIf { !isIpLiteral(it) }
        if (sni != null && !isIpLiteral(sni)) {
            serverNames = listOf(SNIHostName(sni))
        }
        // This client speaks HTTP/1.1 only; never let ALPN negotiate
        // h2 (a server that then expects HTTP/2 frames answers our
        // request line with 400/505). setApplicationProtocols is
        // API 29+ on Android (minSdk 24) and JDK 9+ on desktop, and
        // older stacks offer no ALPN at all, so reflection is safe.
        runCatching {
            javaClass.getMethod("setApplicationProtocols", Array<String>::class.java)
                .invoke(this, *arrayOf<Any>(arrayOf("http/1.1")))
        }
    }
    tls.soTimeout = handshakeTimeoutMs
    tls.startHandshake()
    tls.soTimeout = readTimeoutMs
    return tls
}

private fun isIpLiteral(host: String): Boolean =
    host.contains(':') || (host.isNotEmpty() && host.all { it.isDigit() || it == '.' })

private fun readHttpLine(inp: InputStream): String? {
    val line = ByteArrayOutputStream()
    while (true) {
        val c = inp.read()
        if (c < 0) return if (line.size() == 0) null else line.toByteArray().decodeToString()
        if (c == '\n'.code) break
        line.write(c)
    }
    return line.toByteArray().decodeToString().removeSuffix("\r")
}

private fun readHttpBodyCounted(
    inp: InputStream,
    headers: Map<String, String>,
    discardBody: Boolean,
): Pair<ByteArray, Long> {
    val out = if (discardBody) null else ByteArrayOutputStream()
    var total = 0L
    val buffer = ByteArray(16 * 1024)
    val chunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
    val length = headers["content-length"]?.substringBefore(',')?.trim()?.toLongOrNull()
    when {
        chunked -> while (true) {
            val sizeLine = readHttpLine(inp) ?: throw EOFException("the chunked body was cut short")
            val size = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: throw IOException("bad chunk size")
            if (size == 0L) {
                while (true) {
                    val trailer = readHttpLine(inp) ?: break
                    if (trailer.isEmpty()) break
                }
                break
            }
            var left = size
            while (left > 0) {
                val n = inp.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (n < 0) throw EOFException("the chunked body was cut short")
                out?.write(buffer, 0, n)
                total += n
                left -= n
            }
            readHttpLine(inp)
        }
        length != null -> {
            var left = length
            while (left > 0) {
                val n = inp.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (n < 0) throw EOFException("the body was cut short")
                out?.write(buffer, 0, n)
                total += n
                left -= n
            }
        }
        else -> while (true) {
            val n = inp.read(buffer)
            if (n < 0) break
            out?.write(buffer, 0, n)
            total += n
        }
    }
    return (out?.toByteArray() ?: ByteArray(0)) to total
}
