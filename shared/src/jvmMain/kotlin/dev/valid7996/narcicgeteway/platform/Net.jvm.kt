package dev.valid7996.narcicgeteway.platform

import kotlinx.coroutines.CancellationException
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

    @Volatile
    var socketFactoryProvider: (() -> javax.net.SocketFactory?)? = null

    @Volatile
    var hostResolver: ((String) -> Array<InetAddress>?)? = null
}

private suspend fun rawHttpOrNull(
    method: String,
    url: String,
    headers: Map<String, String>,
    uploadBytes: Int = 0,
    socksPort: Int?,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    discardBody: Boolean,
): RawHttpResponse? = withContext(Dispatchers.IO) {
    val job = coroutineContext[Job]
    val deviceVpn = socksPort == null && dev.valid7996.narcicgeteway.core.VpnManager.deviceVpnActive()
    val useRawSocket = socksPort != null || VpnNet.socketFactoryProvider != null || !deviceVpn || VpnNet.urlOpener == null
    if (!useRawSocket) return@withContext null
    var activeSocket: Socket? = null
    withImmediateCancel(onCancel = { activeSocket.closeQuietly() }) {
        val response = rawHttpExchange(
            method = method,
            url = url,
            headers = headers,
            uploadBytes = uploadBytes,
            socksPort = socksPort,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            discardBody = discardBody,
            socketFactory = if (deviceVpn) VpnNet.socketFactoryProvider?.invoke() else null,
            hostResolver = if (deviceVpn) VpnNet.hostResolver else null,
            onOpenSocket = { sock ->
                activeSocket = sock
                if (job?.isActive == false) runCatching { sock.close() }
            },
        )
        ensureActive()
        if (response.code !in 200..299) throw IllegalStateException("HTTP ${response.code}")
        response
    }
}

internal actual suspend fun httpGetViaSocks(
    url: String,
    socksPort: Int?,
    userAgent: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    closeConnection: Boolean,
): String = withContext(Dispatchers.IO) {
    rawHttpOrNull(
        method = "GET",
        url = url,
        headers = mapOf("User-Agent" to userAgent),
        socksPort = socksPort,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
        discardBody = false,
    )?.let { return@withContext it.body }

    val connection = VpnNet.urlOpener!!(URL(url)).apply {
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", userAgent)
        if (closeConnection) setRequestProperty("Connection", "close")
    }
    try {
        withImmediateCancel(onCancel = { connection.disconnectAsync() }) {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        }
    } catch (e: NullPointerException) {
        ensureActive()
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
    rawHttpOrNull(
        method = if (upload) "POST" else "GET",
        url = url,
        headers = buildMap {
            put("User-Agent", "NarcicGeteway-SpeedTest")
            if (upload) put("Content-Type", "application/octet-stream")
        },
        uploadBytes = if (upload) uploadBytes else 0,
        socksPort = socksPort,
        connectTimeoutMs = connectTimeoutMs,
        readTimeoutMs = readTimeoutMs,
        discardBody = true,
    )?.let { response ->
        return@withContext HttpTiming(
            bytes = response.bytes,
            wallNanos = response.wallNanos,
            ttfbNanos = response.ttfbNanos,
            serverMillis = response.serverMillis,
        )
    }

    val connection = VpnNet.urlOpener!!(URL(url)).apply {
        connectTimeout = connectTimeoutMs
        readTimeout = readTimeoutMs
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "NarcicGeteway-SpeedTest")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Connection", "close")
    }
    var bytes = 0L
    val t0 = System.nanoTime()
    try {
        withImmediateCancel(onCancel = { connection.disconnectAsync() }) {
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
        }
    } catch (e: NullPointerException) {
        ensureActive()
        throw platformHttpFailure(e)
    } finally {
        connection.disconnectQuietly()
    }
}

internal fun parseServerTimingMillis(header: String?): Double {
    if (header.isNullOrBlank()) return 0.0
    val idx = header.indexOf("dur=", ignoreCase = true)
    if (idx < 0) return 0.0
    val tail = header.substring(idx + 4)
    val num = tail.takeWhile { it.isDigit() || it == '.' }
    return num.toDoubleOrNull() ?: 0.0
}

internal actual suspend fun resolveHostAddress(host: String): String? = withContext(Dispatchers.IO) {
    try {
        InetAddress.getByName(host).hostAddress
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        ensureActive()
        null
    }
}

internal actual suspend fun tcpConnectMillis(host: String, port: Int, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        val job = coroutineContext[Job]
        val socket = Socket()
        val start = System.currentTimeMillis()
        try {
            withImmediateCancel(onCancel = { socket.closeQuietly() }) {
                ensureActive()
                if (job?.isActive == false) throw CancellationException()
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ensureActive()
            -1L
        } finally {
            runCatching { socket.takeIf { !it.isClosed }?.close() }
        }
    }

internal actual suspend fun udpProbeMillis(host: String, port: Int, payload: ByteArray, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        val job = coroutineContext[Job]
        var socket: java.net.DatagramSocket? = null
        val start = System.currentTimeMillis()
        try {
            withImmediateCancel(onCancel = { socket.closeQuietly() }) {
                ensureActive()
                socket = java.net.DatagramSocket().also {
                    if (job?.isActive == false) {
                        runCatching { it.close() }
                        throw CancellationException()
                    }
                }
                socket!!.soTimeout = timeoutMs
                val address = InetAddress.getByName(host)
                val packet = java.net.DatagramPacket(payload, payload.size, address, port)
                socket!!.send(packet)
                val buffer = ByteArray(2048)
                val response = java.net.DatagramPacket(buffer, buffer.size)
                socket!!.receive(response)
                (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ensureActive()
            -1L
        } finally {
            runCatching { socket?.close() }
        }
    }

internal actual suspend fun tlsConnectMillis(host: String, port: Int, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        val job = coroutineContext[Job]
        var plainSocket: Socket? = null
        var sslSocket: Socket? = null
        val start = System.currentTimeMillis()
        try {
            withImmediateCancel(
                onCancel = {
                    sslSocket.closeQuietly()
                    plainSocket.closeQuietly()
                },
            ) {
                ensureActive()
                val plain = Socket().also {
                    plainSocket = it
                    if (job?.isActive == false) {
                        runCatching { it.close() }
                        throw CancellationException()
                    }
                }
                plain.connect(InetSocketAddress(host, port), timeoutMs)
                val ssl = permissiveSslSocketFactory.createSocket(plain, host, port, true) as javax.net.ssl.SSLSocket
                sslSocket = ssl
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                (System.currentTimeMillis() - start).coerceAtLeast(1L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ensureActive()
            -1L
        } finally {
            runCatching { sslSocket?.takeIf { !it.isClosed }?.close() }
            runCatching { plainSocket?.takeIf { !it.isClosed }?.close() }
        }
    }

internal actual suspend fun icmpPingMillis(host: String, timeoutMs: Int): Long =
    withContext(Dispatchers.IO) {
        val job = coroutineContext[Job]
        val start = System.currentTimeMillis()
        val cleanHost = host.removePrefix("[").removeSuffix("]").trim()
        var activeProc: Process? = null
        withImmediateCancel(onCancel = { activeProc?.destroyForcibly() }) {
            try {
                val addr = InetAddress.getByName(cleanHost)
                if (addr.isReachable(timeoutMs)) {
                    return@withImmediateCancel (System.currentTimeMillis() - start).coerceAtLeast(1L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
            }

            ensureActive()
            val proc = try {
                val timeoutSec = (timeoutMs / 1000).coerceAtLeast(1)
                ProcessBuilder("ping", "-c", "1", "-W", timeoutSec.toString(), cleanHost)
                    .redirectErrorStream(true)
                    .start()
                    .also { p ->
                        activeProc = p
                        if (job?.isActive == false) p.destroyForcibly()
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ensureActive()
                null
            }
            if (proc != null) {
                try {
                    val finished = proc.waitFor(timeoutMs.toLong() + 500L, java.util.concurrent.TimeUnit.MILLISECONDS)
                    if (finished && proc.exitValue() == 0) {
                        return@withImmediateCancel (System.currentTimeMillis() - start).coerceAtLeast(1L)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ensureActive()
                } finally {
                    activeProc = null
                    runCatching { proc.inputStream.close() }
                    runCatching { proc.outputStream.close() }
                    runCatching { proc.errorStream.close() }
                    proc.destroyForcibly()
                }
            }
            -1L
        }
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

    var bytes = 0L
    val t0 = System.nanoTime()
    try {
        withImmediateCancel(onCancel = { connection.disconnectAsync() }) {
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
        }
    } catch (e: NullPointerException) {
        ensureActive()
        throw platformHttpFailure(e)
    } finally {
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
    withImmediateCancel(onCancel = { socket.closeQuietly() }) {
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
}
