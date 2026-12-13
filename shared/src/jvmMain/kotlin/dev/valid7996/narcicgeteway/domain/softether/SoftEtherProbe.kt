package dev.valid7996.narcicgeteway.domain.softether

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.platform.VpnNet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Real 4-step SoftEther SSL-VPN handshake probe:
 * 1. TCP connect (protected from active VPN TUN on Android when running)
 * 2. Permissive TLS handshake with SNI (`www.opengw.net` for literal IPs)
 * 3. `POST /vpnsvc/connect.cgi` with SoftEther's binary watermark
 * 4. HTTP 200 carrying a valid `SoftEtherPropertyPack` with `random` and without `error`
 */
object SoftEtherProbe {
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val HARD_TIMEOUT_MS = 20_000L
    private const val PARALLELISM = 16
    private const val MAX_RESPONSE_BYTES = 64 * 1024

    @kotlin.concurrent.Volatile
    var socketProtector: ((Socket) -> Unit)? = null

    private val trustAllFactory: SSLSocketFactory by lazy {
        val trustAll = arrayOf<TrustManager>(
            object : X509TrustManager {
                override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
                override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            },
        )
        SSLContext.getInstance("TLS")
            .apply { init(null, trustAll, SecureRandom()) }
            .socketFactory
    }

    fun sniFor(host: String): String =
        if (host.contains(':') || host.all { it.isDigit() || it == '.' }) "www.opengw.net" else host

    internal fun createBypassSocket(): Socket {
        if (VpnManager.deviceVpnActive()) {
            VpnNet.socketFactoryProvider?.invoke()?.let { sf ->
                runCatching { return sf.createSocket() }
            }
        }
        var sock = Socket()
        val protector = socketProtector
        if (VpnManager.deviceVpnActive() && protector != null) {
            val boundAndProtected = runCatching {
                sock.bind(null)
                protector.invoke(sock)
                true
            }.getOrDefault(false)
            if (!boundAndProtected) {
                runCatching { sock.close() }
                sock = Socket()
            }
        }
        return sock
    }

    suspend fun probe(host: String, port: Int = SoftEtherBuiltInServers.DEFAULT_SSL_PORT): SoftEtherProbeResult =
        coroutineScope {
            val cleanHost = host.trim()
            if (cleanHost.isEmpty()) {
                return@coroutineScope SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.UNREACHABLE)
            }
            val listedPort = port.takeIf { it in 1..65535 } ?: SoftEtherBuiltInServers.DEFAULT_SSL_PORT
            val socketRef = AtomicReference<Socket?>(null)
            val watchdog = launch {
                delay(HARD_TIMEOUT_MS)
                runCatching { socketRef.get()?.close() }
            }
            try {
                val first = probeSinglePort(cleanHost, listedPort, socketRef)
                if (first is SoftEtherProbeResult.Ok) return@coroutineScope first
                val reason = (first as SoftEtherProbeResult.Failed).reason
                if (reason != SoftEtherProbeResult.Failure.UNREACHABLE &&
                    reason != SoftEtherProbeResult.Failure.TIMEOUT &&
                    reason != SoftEtherProbeResult.Failure.TLS_BLOCKED
                ) {
                    return@coroutineScope first
                }

                for (alt in SoftEtherBuiltInServers.ALT_SSL_PORTS) {
                    if (alt == listedPort) continue
                    if (!isActive) break
                    val altRes = probeSinglePort(cleanHost, alt, socketRef)
                    if (altRes is SoftEtherProbeResult.Ok) {
                        LogBus.append("I/SoftEtherProbe port fallback ok: $cleanHost:$alt (listed $listedPort, ${altRes.ms}ms)")
                        return@coroutineScope altRes
                    }
                }
                first
            } finally {
                watchdog.cancel()
                runCatching { socketRef.get()?.close() }
            }
        }

    private suspend fun probeSinglePort(
        host: String,
        port: Int,
        socketRef: AtomicReference<Socket?>,
    ): SoftEtherProbeResult = withContext(Dispatchers.IO) {
        var sslSocket: SSLSocket? = null
        var plainSocket: Socket? = null
        try {
            val started = System.currentTimeMillis()
            val raw = createBypassSocket().apply {
                socketRef.set(this)
                soTimeout = READ_TIMEOUT_MS
            }
            plainSocket = raw
            raw.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            if (VpnManager.deviceVpnActive()) {
                runCatching { socketProtector?.invoke(raw) }
            }

            val sni = sniFor(host)
            val tls = (trustAllFactory.createSocket(raw, sni, port, true) as SSLSocket).apply {
                socketRef.set(this)
                soTimeout = READ_TIMEOUT_MS
            }
            sslSocket = tls

            runCatching {
                val params = tls.sslParameters
                params.serverNames = listOf(SNIHostName(sni))
                tls.sslParameters = params
            }

            try {
                tls.startHandshake()
            } catch (_: Exception) {
                return@withContext SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.TLS_BLOCKED)
            }

            val body = SoftEtherWire.WATERMARK
            val request = buildString {
                append("POST /vpnsvc/connect.cgi HTTP/1.1\r\n")
                append("Host: ").append(host).append("\r\n")
                append("Content-Type: image/jpeg\r\n")
                append("Content-Length: ").append(body.size).append("\r\n")
                append("Connection: Keep-Alive\r\n")
                append("\r\n")
            }.toByteArray(Charsets.UTF_8)

            tls.outputStream.apply {
                write(request)
                write(body)
                flush()
            }

            val response = readHttpResponse(tls.inputStream)
                ?: return@withContext SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.NOT_SOFTETHER)

            if (!response.first.startsWith("HTTP/1.1 200") && !response.first.startsWith("HTTP/1.0 200")) {
                return@withContext SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.REFUSED)
            }

            val pack = try {
                SoftEtherWire.PropertyPack().also { it.read(ByteBuffer.wrap(response.second)) }
            } catch (_: Exception) {
                return@withContext SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.NOT_SOFTETHER)
            }
            if (pack.intProperties[SoftEtherWire.SEP_ERROR] != null) {
                return@withContext SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.REFUSED)
            }
            if (pack.bytesProperties[SoftEtherWire.SEP_RANDOM] == null) {
                return@withContext SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.NOT_SOFTETHER)
            }

            SoftEtherProbeResult.Ok(
                ms = (System.currentTimeMillis() - started).toInt().coerceAtLeast(1),
                port = port,
            )
        } catch (_: SocketTimeoutException) {
            SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.TIMEOUT)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            SoftEtherProbeResult.Failed(SoftEtherProbeResult.Failure.UNREACHABLE)
        } finally {
            runCatching { sslSocket?.close() }
            runCatching { plainSocket?.close() }
        }
    }

    internal fun readHttpResponse(input: InputStream): Pair<String, ByteArray>? {
        val header = StringBuilder()
        var matched = 0
        while (matched < 4) {
            val b = input.read()
            if (b < 0) return null
            val c = b.toChar()
            header.append(c)
            matched = when {
                (matched == 0 || matched == 2) && c == '\r' -> matched + 1
                (matched == 1 || matched == 3) && c == '\n' -> matched + 1
                else -> 0
            }
            if (header.length > 8192) return null
        }

        val lines = header.toString().split("\r\n")
        val startLine = lines.firstOrNull() ?: return null
        val length = lines
            .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull()
            ?: return startLine to ByteArray(0)

        if (length !in 0..MAX_RESPONSE_BYTES) return null

        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) return null
            read += n
        }
        return startLine to body
    }

    suspend fun probeAll(
        servers: List<VpnGateServer>,
        onResult: (VpnGateServer, SoftEtherProbeResult) -> Unit,
    ) = coroutineScope {
        if (servers.isEmpty()) return@coroutineScope
        val cursor = AtomicInteger(0)
        val completed = AtomicInteger(0)
        LogBus.append("I/SoftEtherProbe scanning ${servers.size} servers ($PARALLELISM workers)")
        List(minOf(PARALLELISM, servers.size)) {
            launch(Dispatchers.IO) {
                while (isActive) {
                    val idx = cursor.getAndIncrement()
                    if (idx >= servers.size) break
                    val server = servers[idx]
                    val targetHost = server.ip.trim().ifEmpty { server.hostName.trim() }
                    val res = probe(targetHost, SoftEtherBuiltInServers.DEFAULT_SSL_PORT)
                    try {
                        onResult(server, res)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Throwable) {
                    }
                    completed.incrementAndGet()
                }
            }
        }.joinAll()
        LogBus.append("I/SoftEtherProbe finished ${completed.get()}/${servers.size}")
    }
}

/**
 * Bounded-parallel TCP connect latency measurement against each server's dial endpoint.
 */
object VpnGatePinger {
    const val FAILED = -1
    private const val TIMEOUT_MS = 3_000
    private const val ATTEMPTS = 2
    private const val PARALLELISM = 12

    suspend fun ping(host: String, port: Int): Int = withContext(Dispatchers.IO) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) return@withContext FAILED
        val validPort = port.takeIf { it in 1..65535 } ?: SoftEtherBuiltInServers.DEFAULT_SSL_PORT
        var best = FAILED
        repeat(ATTEMPTS) {
            if (!isActive) throw CancellationException()
            val rtt = singleConnect(cleanHost, validPort)
            if (rtt != FAILED && (best == FAILED || rtt < best)) best = rtt
        }
        best
    }

    suspend fun ping(server: VpnGateServer): Int {
        val host = server.ip.trim().ifEmpty { server.remoteHost.trim() }.ifEmpty { server.hostName.trim() }
        val port = SoftEtherRuntime.workingPortFor(
            server.hostName,
            fallbackPort = server.remotePort.takeIf { it in 1..65535 } ?: SoftEtherBuiltInServers.DEFAULT_SSL_PORT,
        )
        return ping(host, port)
    }

    suspend fun pingAll(
        servers: List<VpnGateServer>,
        onResult: (VpnGateServer, Int) -> Unit,
    ) = coroutineScope {
        if (servers.isEmpty()) return@coroutineScope
        val cursor = AtomicInteger(0)
        List(minOf(PARALLELISM, servers.size)) {
            launch(Dispatchers.IO) {
                while (isActive) {
                    val idx = cursor.getAndIncrement()
                    if (idx >= servers.size) break
                    val server = servers[idx]
                    val rtt = try {
                        ping(server)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Exception) {
                        FAILED
                    }
                    try {
                        onResult(server, rtt)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Throwable) {
                    }
                }
            }
        }.joinAll()
    }

    private fun singleConnect(host: String, port: Int): Int {
        var socket: Socket? = null
        return try {
            val s = SoftEtherProbe.createBypassSocket()
            socket = s
            s.soTimeout = TIMEOUT_MS
            val started = System.currentTimeMillis()
            s.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            (System.currentTimeMillis() - started).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            FAILED
        } finally {
            runCatching { socket?.close() }
        }
    }
}

/**
 * Coordinates one active bulk test sweep (TCP ping or real SoftEther handshake probe) across screens.
 */
object VpnGateSweepController {
    private val counter = AtomicInteger(0)

    @kotlin.concurrent.Volatile
    private var activeJob: Job? = null

    fun isRunning(): Boolean = SoftEtherRuntime.sweep.value != null

    fun startProbeSweep(
        scope: kotlinx.coroutines.CoroutineScope,
        servers: List<VpnGateServer>,
        onEach: (VpnGateServer, SoftEtherProbeResult) -> Unit = { _, _ -> },
    ) {
        if (servers.isEmpty() || isRunning()) return
        val batch = servers.toList()
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                SoftEtherProbe.probeAll(batch) { server, result ->
                    SoftEtherRuntime.putHandshake(server.hostName, result)
                    onEach(server, result)
                    tick()
                }
            } finally {
                end()
            }
        }
        begin(VpnGateSweepKind.PROBE, batch.size, job)
        job.start()
    }

    fun startPingSweep(
        scope: kotlinx.coroutines.CoroutineScope,
        servers: List<VpnGateServer>,
        onEach: (VpnGateServer, Int) -> Unit = { _, _ -> },
    ) {
        if (servers.isEmpty() || isRunning()) return
        val batch = servers.toList()
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                VpnGatePinger.pingAll(batch) { server, rtt ->
                    SoftEtherRuntime.putPing(server.hostName, rtt)
                    onEach(server, rtt)
                    tick()
                }
            } finally {
                end()
            }
        }
        begin(VpnGateSweepKind.PING, batch.size, job)
        job.start()
    }

    fun cancel() {
        activeJob?.cancel()
    }

    private fun begin(kind: VpnGateSweepKind, total: Int, job: Job) {
        activeJob = job
        counter.set(0)
        SoftEtherRuntime.setSweep(VpnGateSweepState(kind, 0, total))
    }

    private fun tick() {
        val done = counter.incrementAndGet()
        val cur = SoftEtherRuntime.sweep.value ?: return
        SoftEtherRuntime.setSweep(cur.copy(done = done))
    }

    private fun end() {
        activeJob = null
        SoftEtherRuntime.setSweep(null)
    }
}
