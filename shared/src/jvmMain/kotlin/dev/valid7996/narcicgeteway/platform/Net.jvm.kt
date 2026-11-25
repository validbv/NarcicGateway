package dev.valid7996.narcicgeteway.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom
import java.security.cert.X509Certificate

internal val permissiveTrustManager = arrayOf<TrustManager>(
    object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
)

internal val permissiveSslSocketFactory: SSLSocketFactory by lazy {
    val sslContext = SSLContext.getInstance("TLS")
    sslContext.init(null, permissiveTrustManager, SecureRandom())
    sslContext.socketFactory
}

internal val permissiveHostnameVerifier = HostnameVerifier { _, _ -> true }

internal fun applySocksSslIfNeeded(connection: HttpURLConnection, socksPort: Int?) {
    if (connection is HttpsURLConnection && socksPort != null) {
        connection.sslSocketFactory = permissiveSslSocketFactory
        connection.hostnameVerifier = permissiveHostnameVerifier
    }
}

object VpnNet {
    @Volatile
    var urlOpener: ((URL) -> HttpURLConnection)? = null
}

internal actual suspend fun httpGetViaSocks(
    url: String,
    socksPort: Int?,
    userAgent: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    closeConnection: Boolean,
): String = withContext(Dispatchers.IO) {
    if (socksPort != null) {
        val response = rawHttpViaSocks("GET", url, mapOf("User-Agent" to userAgent), null, socksPort, connectTimeoutMs, readTimeoutMs)
        if (response.code !in 200..299) throw IllegalStateException("HTTP ${response.code}")
        return@withContext response.body
    }
    val connection = if (socksPort != null) {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", socksPort))
        URL(url).openConnection(proxy) as HttpURLConnection
    } else {
        val opener = VpnNet.urlOpener
        if (opener != null && dev.valid7996.narcicgeteway.core.VpnManager.deviceVpnActive()) {
            opener(URL(url))
        } else {
            URL(url).openConnection() as HttpURLConnection
        }
    }
    applySocksSslIfNeeded(connection, socksPort)
    connection.apply {
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", userAgent)
        if (closeConnection) setRequestProperty("Connection", "close")
    }
    try {
        if (connection.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${connection.responseCode}")
        }
        connection.inputStream.bufferedReader().use { it.readText() }
    } catch (e: NullPointerException) {
        throw platformHttpFailure(e)
    } finally {
        connection.disconnectQuietly()
    }
}

internal actual suspend fun httpTimedTransfer(
    url: String,
    socksPort: Int?,
    upload: Boolean,
    uploadBytes: Int,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
): HttpTiming = withContext(Dispatchers.IO) {
    if (socksPort != null && !upload) {
        val t0 = System.nanoTime()
        val response = runCatching {
            rawHttpViaSocks(
                method = "GET",
                url = url,
                headers = mapOf("User-Agent" to "NarcicGeteway-SpeedTest"),
                body = null,
                socksPort = socksPort,
                connectTimeoutMs = connectTimeoutMs,
                readTimeoutMs = readTimeoutMs,
            )
        }.getOrNull()
        if (response != null && (response.code in 200..399)) {
            val ttfb = (System.nanoTime() - t0).coerceAtLeast(1_000_000L)
            return@withContext HttpTiming(
                bytes = response.body.length.toLong(),
                wallNanos = ttfb,
                ttfbNanos = ttfb,
                serverMillis = 0.0,
            )
        }
    }
    val connection = if (socksPort != null) {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", socksPort))
        URL(url).openConnection(proxy) as HttpURLConnection
    } else {
        val opener = VpnNet.urlOpener
        if (opener != null && dev.valid7996.narcicgeteway.core.VpnManager.deviceVpnActive()) {
            opener(URL(url))
        } else {
            URL(url).openConnection() as HttpURLConnection
        }
    }
    applySocksSslIfNeeded(connection, socksPort)
    connection.apply {
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "NarcicGeteway-SpeedTest")
        setRequestProperty("Accept-Encoding", "identity")
    }
    var bytes = 0L
    val t0 = System.nanoTime()
    try {
        val buf = ByteArray(64 * 1024)
        if (upload) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(uploadBytes)
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.outputStream.use { os ->
                var remaining = uploadBytes
                while (remaining > 0) {
                    val n = minOf(buf.size, remaining)
                    os.write(buf, 0, n)
                    os.flush()
                    remaining -= n
                    bytes += n
                }
            }
        }
        val code = connection.responseCode
        val ttfb = System.nanoTime() - t0
        if (code !in 200..299) throw IllegalStateException("HTTP $code")

        connection.inputStream.use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                if (!upload) bytes += n
            }
        }
        val wall = System.nanoTime() - t0
        val server = parseServerTimingMillis(connection.getHeaderField("server-timing"))
        HttpTiming(bytes = bytes, wallNanos = wall, ttfbNanos = ttfb, serverMillis = server)
    } catch (e: NullPointerException) {
        throw platformHttpFailure(e)
    } finally {
        connection.disconnectQuietly()
    }
}

private fun parseServerTimingMillis(header: String?): Double {
    if (header.isNullOrBlank()) return 0.0
    val idx = header.indexOf("dur=", ignoreCase = true)
    if (idx < 0) return 0.0
    val tail = header.substring(idx + 4)
    val num = tail.takeWhile { it.isDigit() || it == '.' }
    return num.toDoubleOrNull() ?: 0.0
}

internal actual suspend fun resolveHostAddress(host: String): String? = withContext(Dispatchers.IO) {
    runCatching { InetAddress.getByName(host).hostAddress }.getOrNull()
}

internal actual suspend fun tcpConnectMillis(host: String, port: Int, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        var socket: Socket? = null
        val start = System.currentTimeMillis()
        try {
            socket = Socket()
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            (System.currentTimeMillis() - start).coerceAtLeast(1L)
        } catch (e: Exception) {
            -1L
        } finally {
            runCatching { socket?.takeIf { !it.isClosed }?.close() }
        }
    }

internal actual suspend fun udpProbeMillis(host: String, port: Int, payload: ByteArray, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        var socket: java.net.DatagramSocket? = null
        val start = System.currentTimeMillis()
        try {
            socket = java.net.DatagramSocket()
            socket.soTimeout = timeoutMs
            val address = java.net.InetAddress.getByName(host)
            val packet = java.net.DatagramPacket(payload, payload.size, address, port)
            socket.send(packet)
            val buffer = ByteArray(2048)
            val response = java.net.DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            (System.currentTimeMillis() - start).coerceAtLeast(1L)
        } catch (e: Exception) {
            -1L
        } finally {
            runCatching { socket?.close() }
        }
    }

internal actual suspend fun tlsConnectMillis(host: String, port: Int, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        var socket: Socket? = null
        val start = System.currentTimeMillis()
        try {
            val plain = Socket()
            plain.connect(InetSocketAddress(host, port), timeoutMs)
            val ssl = permissiveSslSocketFactory.createSocket(plain, host, port, true) as javax.net.ssl.SSLSocket
            socket = ssl
            ssl.soTimeout = timeoutMs
            ssl.startHandshake()
            (System.currentTimeMillis() - start).coerceAtLeast(1L)
        } catch (e: Exception) {
            -1L
        } finally {
            runCatching { socket?.takeIf { !it.isClosed }?.close() }
        }
    }

internal actual suspend fun icmpPingMillis(host: String, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val cleanHost = host.removePrefix("[").removeSuffix("]").trim()
        try {
            val addr = InetAddress.getByName(cleanHost)
            if (addr.isReachable(timeoutMs)) {
                return@withContext (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }
        } catch (_: Exception) {}

        try {
            val timeoutSec = (timeoutMs / 1000).coerceAtLeast(1)
            val proc = ProcessBuilder("ping", "-c", "1", "-W", timeoutSec.toString(), cleanHost)
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(timeoutMs.toLong() + 500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (finished && proc.exitValue() == 0) {
                return@withContext (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }
        } catch (_: Exception) {}

        -1L
    }

internal actual suspend fun httpStreamTransfer(
    url: String,
    socksPort: Int?,
    upload: Boolean,
    uploadBytes: Long,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    onChunk: (deltaBytes: Long) -> Boolean,
): HttpTiming = withContext(Dispatchers.IO) {
    val connection = if (socksPort != null) {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", socksPort))
        URL(url).openConnection(proxy) as HttpURLConnection
    } else {
        URL(url).openConnection() as HttpURLConnection
    }
    applySocksSslIfNeeded(connection, socksPort)
    connection.apply {
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "NarcicGeteway-SpeedTest")
        setRequestProperty("Accept-Encoding", "identity")
    }

    val cancelHandle = coroutineContext[Job]?.invokeOnCompletion {
        connection.disconnectQuietly()
    }
    var bytes = 0L
    val t0 = System.nanoTime()
    try {
        val buf = ByteArray(CHUNK)
        if (upload) {
            connection.requestMethod = "POST"
            connection.doOutput = true

            connection.setFixedLengthStreamingMode(uploadBytes)
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.outputStream.use { os ->
                while (bytes < uploadBytes) {
                    val n = minOf(buf.size.toLong(), uploadBytes - bytes).toInt()
                    os.write(buf, 0, n)
                    bytes += n

                    if (!onChunk(n.toLong())) break
                }
                os.flush()
            }
        }

        val code = connection.responseCode
        val ttfb = System.nanoTime() - t0
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        connection.inputStream.use { ins ->
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                if (!upload) {
                    bytes += n
                    if (!onChunk(n.toLong())) break
                }
            }
        }
        val wall = System.nanoTime() - t0
        val server = parseServerTimingMillis(connection.getHeaderField("server-timing"))
        HttpTiming(bytes = bytes, wallNanos = wall, ttfbNanos = ttfb, serverMillis = server)
    } catch (e: NullPointerException) {
        ensureActive()
        throw platformHttpFailure(e)
    } finally {
        cancelHandle?.dispose()
        connection.disconnectQuietly()
    }
}

private const val CHUNK = 64 * 1024

internal actual suspend fun dnsOverTcp(
    server: String,
    port: Int,
    query: ByteArray,
    socksPort: Int?,
    timeoutMs: Int,
): ByteArray = withContext(Dispatchers.IO) {
    val socket = if (socksPort != null) {
        Socket(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)))
    } else {
        Socket()
    }
    socket.use { s ->
        s.soTimeout = timeoutMs
        s.connect(InetSocketAddress(server, port), timeoutMs)
        val out = s.getOutputStream()
        out.write(byteArrayOf(((query.size shr 8) and 0xff).toByte(), (query.size and 0xff).toByte()) + query)
        out.flush()
        val inp = s.getInputStream()
        fun readFully(count: Int): ByteArray {
            val buf = ByteArray(count)
            var read = 0
            while (read < count) {
                val n = inp.read(buf, read, count - read)
                if (n < 0) throw java.io.EOFException("the DNS server closed the connection")
                read += n
            }
            return buf
        }
        val head = readFully(2)
        val length = ((head[0].toInt() and 0xff) shl 8) or (head[1].toInt() and 0xff)
        readFully(length)
    }
}

actual suspend fun httpCheck204(
    url: String,
    socksPort: Int?,
    timeoutMs: Int,
): Long = withContext(Dispatchers.IO) {
    if (socksPort != null) {
        val t0 = System.nanoTime()
        val response = rawHttpViaSocks(
            method = "GET",
            url = url,
            headers = mapOf("User-Agent" to "NarcicGetway-RealTest"),
            body = null,
            socksPort = socksPort,
            connectTimeoutMs = timeoutMs,
            readTimeoutMs = timeoutMs,
            redirects = 0,
        )
        if (response.code != 204) throw HttpStatusException(response.code)
        return@withContext ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
    }

    val opener = VpnNet.urlOpener
    val parsedUrl = URL(url)
    val connection = if (opener != null && dev.valid7996.narcicgeteway.core.VpnManager.deviceVpnActive()) {
        opener(parsedUrl)
    } else {
        parsedUrl.openConnection() as HttpURLConnection
    }
    connection.apply {
        requestMethod = "GET"
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", "NarcicGetway-RealTest")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Connection", "close")
    }
    val t0 = System.nanoTime()
    try {
        val code = connection.responseCode
        val elapsedMs = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
        if (code != 204) throw HttpStatusException(code)
        elapsedMs
    } catch (e: NullPointerException) {
        throw platformHttpFailure(e)
    } finally {
        connection.disconnectQuietly()
    }
}

internal actual suspend fun probeWireGuardTunnelHandshake(
    profile: dev.valid7996.narcicgeteway.domain.config.VpnProfile,
    timeoutMs: Int,
): dev.valid7996.narcicgeteway.data.net.RealTestResult? =
    dev.valid7996.narcicgeteway.data.net.WireGuardHandshakeProbe.verifyHandshake(profile, timeoutMs)
