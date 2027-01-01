package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.VpnService
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import java.io.File
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * One standalone patterniha Xray core process (`libxray.so` in jniLibs).
 *
 * This replaces libv2ray/CoreController: config is a private file, TUN is
 * always the hev/zeptun bridge to the SOCKS inbound, traffic statistics and
 * autoselect helpers go through tag-only metrics behind an authenticated
 * loopback SOCKS inbound (no API/metrics listener, no pprof port, no
 * statsquery subprocess per tick), delay is measured through the SOCKS
 * inbound, and singbox outbounds are rewritten to [SingBoxBridge] by
 * [XraySeparatedConfig].
 */
internal class XrayProcess(
    private val name: String,
    private val onLost: (() -> Unit)? = null,
) {
    @Volatile
    private var process: Process? = null

    @Volatile
    private var bridge: SingBoxBridge? = null

    @Volatile
    private var prepared: XraySeparatedConfig.Prepared? = null

    @Volatile
    private var configFile: File? = null

    @Volatile
    private var startedAtMs: Long? = null

    @Volatile
    private var deliberateStop = false

    @Volatile
    private var version: String? = null

    private val reservedPorts = mutableListOf<Int>()
    private val logTail = ArrayDeque<String>()
    private val statsLock = Any()
    private var lastCounters: Map<String, Pair<Long, Long>> = emptyMap()
    private var lastStatsFetchMs = 0L

    @Volatile
    var lastError: String? = null
        private set

    val isRunning: Boolean
        get() = process?.isAlive == true

    val socksPort: Int?
        get() = prepared?.socksPort

    @Synchronized
    fun start(
        context: Context,
        configJson: String,
        service: VpnService? = null,
        settings: AppSettings = AppSettings(),
        ensureSocksPort: Int? = null,
    ): Boolean {
        stopLocked()
        lastError = null
        deliberateStop = false
        val app = context.applicationContext
        val binary = File(app.applicationInfo.nativeLibraryDir.orEmpty(), LIB_NAME)
        if (!binary.isFile) {
            lastError = "$LIB_NAME is missing from the APK"
            Log.e(TAG, lastError!!)
            return false
        }

        val allocated = mutableListOf<Int>()
        val plan = try {
            XraySeparatedConfig.prepare(
                configJson = configJson,
                allocatePort = {
                    allocatePort().also { allocated += it }
                },
                ensureSocksPort = ensureSocksPort,
            )
        } catch (e: Exception) {
            allocated.forEach { releasePort(it) }
            lastError = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
            Log.e(TAG, "separated Xray config failed", e)
            return false
        }
        reservedPorts += allocated
        prepared = plan

        val workDir = File(app.filesDir, "xray").apply { mkdirs() }
        val assetsDir = File(app.filesDir, "assets").apply { mkdirs() }
        val file = File(workDir, "$name-${System.nanoTime()}.json")
        return try {
            file.writeText(plan.configJson)
            runCatching { file.setReadable(false, false) }
            runCatching { file.setReadable(true, true) }
            runCatching { file.setWritable(false, false) }
            runCatching { file.setWritable(true, true) }
            configFile = file

            val command = EnginePacks.command(app, binary, listOf("run", "-c", file.absolutePath))
            val builder = ProcessBuilder(command)
                .directory(workDir)
                .redirectErrorStream(true)
            builder.environment().apply {
                put("XRAY_LOCATION_ASSET", assetsDir.absolutePath)
                put("HOME", workDir.absolutePath)
                put("TMPDIR", app.cacheDir.absolutePath)
            }
            val started = builder.start()
            process = started
            startedAtMs = System.currentTimeMillis()
            startLogReader(started)
            startWatcher(started)
            thread(name = "xray-version-$name", isDaemon = true) {
                version = runCli(app, binary, listOf("version"), timeoutMs = 3_000)
                    ?.lineSequence()?.firstOrNull()?.trim()
            }

            if (!awaitReady(started, plan)) {
                if (lastError.isNullOrBlank()) {
                    lastError = logTailSnapshot().lastOrNull() ?: "Xray process did not become ready"
                }
                stopLocked()
                return false
            }

            val singBoxPlan = plan.singBox
            if (singBoxPlan != null) {
                val candidate = SingBoxBridge(app, service, settings)
                bridge = candidate
                if (!candidate.start(singBoxPlan)) {
                    lastError = candidate.lastError ?: "sing-box bridge failed to start"
                    stopLocked()
                    return false
                }
            }
            true
        } catch (e: Exception) {
            lastError = e.message?.takeIf { it.isNotBlank() } ?: e.toString()
            Log.e(TAG, "Xray process failed to start", e)
            stopLocked()
            false
        }
    }

    @Synchronized
    fun stop() = stopLocked()

    private fun stopLocked() {
        deliberateStop = true
        runCatching { bridge?.stop() }
        bridge = null
        val current = process
        process = null
        if (current != null) {
            runCatching { current.destroy() }
            val exited = runCatching { current.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)
            if (!exited) {
                runCatching { current.destroyForcibly() }
                runCatching { current.waitFor(2, TimeUnit.SECONDS) }
            }
        }
        runCatching { configFile?.delete() }
        configFile = null
        prepared = null
        startedAtMs = null
        synchronized(statsLock) {
            lastCounters = emptyMap()
            lastStatsFetchMs = 0L
        }
        reservedPorts.forEach { releasePort(it) }
        reservedPorts.clear()
    }

    /**
     * Traffic delta since the previous read, from cumulative metrics
     * counters. Throttled: reads inside [STATS_MIN_INTERVAL_MS] return an
     * empty delta and the next read covers the whole interval, so a fast
     * UI tick costs no subprocess and at most one loopback HTTP request
     * per interval.
     */
    fun rawTrafficDelta(context: Context): String {
        val plan = prepared ?: return ""
        if (!isRunning) return ""
        synchronized(statsLock) {
            val now = System.currentTimeMillis()
            if (now - lastStatsFetchMs < STATS_MIN_INTERVAL_MS) return ""
            val body = metricsRequest(plan, "GET", "/debug/vars") ?: return ""
            lastStatsFetchMs = now
            val current = XraySeparatedConfig.outboundCountersFromMetricsJson(body)
            val raw = XraySeparatedConfig.trafficDeltaRaw(lastCounters, current)
            lastCounters = current
            return raw
        }
    }

    fun autoSelectStatus(): String? {
        val plan = prepared ?: return null
        if (!isRunning) return null
        val body = metricsRequest(plan, "GET", "/debug/vars") ?: return null
        return XraySeparatedConfig.autoSelectStatusFromMetricsJson(body)
    }

    fun autoSelectPin(group: String, member: String): Boolean {
        val plan = prepared ?: return false
        if (!isRunning) return false
        val query = "group=${URLEncoder.encode(group, "UTF-8")}&member=${URLEncoder.encode(member, "UTF-8")}"
        return metricsRequest(plan, "POST", "/autoselect/pin?$query") != null
    }

    fun autoSelectNetworkChanged() {
        val plan = prepared ?: return
        if (!isRunning) return
        metricsRequest(plan, "POST", "/autoselect/kick")
    }

    /**
     * HTTP to tag-only metrics through its authenticated SOCKS inbound.
     * The destination is nominal: routing sends this inbound only to the
     * metrics outbound, which serves the request itself.
     */
    private fun metricsRequest(
        plan: XraySeparatedConfig.Prepared,
        method: String,
        path: String,
    ): String? = runCatching {
        socksHttpRequest(
            socksPort = plan.metricsSocksPort,
            user = plan.metricsUser,
            pass = plan.metricsPass,
            // A domain destination, not 127.0.0.1: user routing rules
            // commonly block private IPs, which would swallow metrics.
            host = "metrics.local",
            port = 80,
            request = "$method $path HTTP/1.1\r\nHost: metrics\r\nConnection: close\r\n\r\n",
            timeoutMs = 1_500,
        )?.takeIf { it.first in 200..299 }?.second
    }.getOrNull()

    /** One SOCKS5 (username/password) CONNECT + raw HTTP request. */
    private fun socksHttpRequest(
        socksPort: Int,
        user: String?,
        pass: String?,
        host: String,
        port: Int,
        request: String,
        timeoutMs: Int,
    ): Pair<Int, String>? {
        Socket(Proxy.NO_PROXY).use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            socksConnect(input, output, user, pass, host, port)
            output.write(request.toByteArray(Charsets.US_ASCII))
            output.flush()
            val response = input.readBytes().toString(Charsets.UTF_8)
            val status = response.lineSequence().firstOrNull()
                ?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: return null
            val body = response.substringAfter("\r\n\r\n", "")
            return status to decodeChunkedIfNeeded(response, body)
        }
    }

    private fun decodeChunkedIfNeeded(response: String, body: String): String {
        if (!response.substringBefore("\r\n\r\n").contains("chunked", ignoreCase = true)) return body
        val out = StringBuilder()
        var rest = body
        while (true) {
            val lineEnd = rest.indexOf("\r\n")
            if (lineEnd < 0) break
            val size = rest.substring(0, lineEnd).trim().toIntOrNull(16) ?: break
            if (size == 0) break
            val start = lineEnd + 2
            out.append(rest.substring(start, minOf(start + size, rest.length)))
            rest = rest.substring(minOf(start + size + 2, rest.length))
        }
        return out.toString()
    }

    private fun socksConnect(
        input: InputStream,
        output: OutputStream,
        user: String?,
        pass: String?,
        host: String,
        port: Int,
    ) {
        fun readFully(count: Int): ByteArray {
            val buffer = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val read = input.read(buffer, offset, count - offset)
                if (read < 0) throw java.io.IOException("SOCKS connection closed")
                offset += read
            }
            return buffer
        }
        if (user != null && pass != null) {
            output.write(byteArrayOf(5, 1, 2))
            output.flush()
            val greeting = readFully(2)
            if (greeting[0] != 5.toByte() || greeting[1] != 2.toByte()) {
                throw java.io.IOException("SOCKS auth not accepted")
            }
            val userBytes = user.toByteArray(Charsets.UTF_8)
            val passBytes = pass.toByteArray(Charsets.UTF_8)
            output.write(byteArrayOf(1, userBytes.size.toByte()))
            output.write(userBytes)
            output.write(byteArrayOf(passBytes.size.toByte()))
            output.write(passBytes)
            output.flush()
            val authReply = readFully(2)
            if (authReply[1] != 0.toByte()) throw java.io.IOException("SOCKS auth rejected")
        } else {
            output.write(byteArrayOf(5, 1, 0))
            output.flush()
            val greeting = readFully(2)
            if (greeting[0] != 5.toByte() || greeting[1] != 0.toByte()) {
                throw java.io.IOException("SOCKS no-auth not accepted")
            }
        }
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val ipv4 = host.split('.').map { it.toIntOrNull() }
        if (ipv4.size == 4 && ipv4.all { it != null && it in 0..255 }) {
            output.write(byteArrayOf(5, 1, 0, 1))
            ipv4.forEach { output.write(it!!) }
        } else {
            output.write(byteArrayOf(5, 1, 0, 3, hostBytes.size.toByte()))
            output.write(hostBytes)
        }
        output.write(byteArrayOf((port shr 8).toByte(), port.toByte()))
        output.flush()
        val reply = readFully(4)
        if (reply[1] != 0.toByte()) throw java.io.IOException("SOCKS connect failed: ${reply[1]}")
        val boundLength = when (reply[3].toInt()) {
            1 -> 4
            3 -> readFully(1)[0].toInt() and 0xff
            4 -> 16
            else -> throw java.io.IOException("SOCKS reply address type ${reply[3]}")
        }
        readFully(boundLength + 2)
    }

    fun measureDelay(url: String, timeoutMs: Int = 8_000): CoreProbe.DelayOutcome {
        val plan = prepared ?: return CoreProbe.DelayOutcome(-1L, "core not running")
        val port = plan.socksPort ?: return CoreProbe.DelayOutcome(-1L, "core has no SOCKS inbound")
        if (!isRunning) return CoreProbe.DelayOutcome(-1L, "core not running")
        val started = System.nanoTime()
        return try {
            val target = URL(url)
            val targetPort = if (target.port > 0) target.port else target.defaultPort
            val path = target.file.ifEmpty { "/" }
            val code = if (target.protocol == "https") {
                httpsViaSocks(plan, port, target.host, targetPort, path, timeoutMs)
            } else {
                socksHttpRequest(
                    socksPort = port,
                    user = plan.socksUser,
                    pass = plan.socksPass,
                    host = target.host,
                    port = targetPort,
                    request = "GET $path HTTP/1.1\r\nHost: ${target.host}\r\n" +
                        "User-Agent: NarcicGateway delay probe\r\nConnection: close\r\n\r\n",
                    timeoutMs = timeoutMs,
                )?.first ?: -1
            }
            val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            if (code in 200..399) {
                CoreProbe.DelayOutcome(elapsed.coerceAtLeast(1L), null)
            } else {
                CoreProbe.DelayOutcome(-1L, "HTTP $code")
            }
        } catch (e: Exception) {
            CoreProbe.DelayOutcome(-1L, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun httpsViaSocks(
        plan: XraySeparatedConfig.Prepared,
        socksPort: Int,
        host: String,
        port: Int,
        path: String,
        timeoutMs: Int,
    ): Int {
        Socket(Proxy.NO_PROXY).use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            socksConnect(input, output, plan.socksUser, plan.socksPass, host, port)
            val factory = javax.net.ssl.SSLSocketFactory.getDefault() as javax.net.ssl.SSLSocketFactory
            val tls = factory.createSocket(socket, host, port, true) as javax.net.ssl.SSLSocket
            tls.soTimeout = timeoutMs
            tls.startHandshake()
            tls.outputStream.write(
                ("GET $path HTTP/1.1\r\nHost: $host\r\n" +
                    "User-Agent: NarcicGateway delay probe\r\nConnection: close\r\n\r\n")
                    .toByteArray(Charsets.US_ASCII),
            )
            tls.outputStream.flush()
            val statusLine = tls.inputStream.bufferedReader().readLine() ?: return -1
            return statusLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
        }
    }

    fun runtimeReport(context: Context, limit: Int = 12): String {
        val plan = prepared
        val sysStats = if (isRunning && plan != null) {
            metricsRequest(plan, "GET", "/debug/vars")?.let { body ->
                XrayRuntimeReport.sysStatsFromMetricsJson(body)
            }
        } else {
            null
        }
        return XrayRuntimeReport.report(
            XrayRuntimeReport.Snapshot(
                name = name,
                running = isRunning,
                pid = process?.let { pidOf(it) },
                startedAtMs = startedAtMs,
                version = version,
                metricsSocksPort = plan?.metricsSocksPort,
                socksPort = plan?.socksPort,
                lastError = lastError,
                sysStatsJson = sysStats,
                logTail = logTailSnapshot(),
            ),
            limit,
        )
    }

    private fun awaitReady(started: Process, plan: XraySeparatedConfig.Prepared): Boolean {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (!started.isAlive) {
                val exit = runCatching { started.exitValue() }.getOrNull()
                lastError = logTailSnapshot().lastOrNull()
                    ?: "Xray process exited${exit?.let { " with code $it" } ?: ""}"
                return false
            }
            if (isAccepting(plan.metricsSocksPort)) return true
            Thread.sleep(25L)
        }
        lastError = "Xray metrics SOCKS did not open on 127.0.0.1:${plan.metricsSocksPort}"
        return false
    }

    private fun startLogReader(started: Process) {
        thread(name = "xray-log-$name", isDaemon = true) {
            runCatching {
                started.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(logTail) {
                            logTail.addLast(line)
                            while (logTail.size > LOG_TAIL_LINES) logTail.removeFirst()
                        }
                        LogBus.append("I/Xray[$name] $line")
                    }
                }
            }
        }
    }

    private fun startWatcher(started: Process) {
        thread(name = "xray-watch-$name", isDaemon = true) {
            val exit = runCatching { started.waitFor() }.getOrNull()
            if (!deliberateStop && process === started) {
                lastError = logTailSnapshot().lastOrNull()
                    ?: "Xray process exited${exit?.let { " with code $it" } ?: ""}"
                Log.e(TAG, "Xray[$name] lost: $lastError")
                onLost?.invoke()
            }
        }
    }

    private fun logTailSnapshot(): List<String> = synchronized(logTail) { logTail.toList() }

    private fun runCli(
        context: Context,
        binary: File,
        args: List<String>,
        timeoutMs: Long,
    ): String? {
        if (!binary.isFile) return null
        return runCatching {
            val command = EnginePacks.command(context, binary, args)
            val cli = ProcessBuilder(command)
                .directory(File(context.filesDir, "xray").apply { mkdirs() })
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder()
            val reader = thread(name = "xray-cli-$name", isDaemon = true) {
                runCatching {
                    cli.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { synchronized(output) { output.appendLine(it) } }
                    }
                }
            }
            val exited = cli.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!exited) {
                cli.destroyForcibly()
                return@runCatching null
            }
            reader.join(500L)
            if (cli.exitValue() == 0) synchronized(output) { output.toString() } else null
        }.getOrNull()
    }

    private fun isAccepting(port: Int): Boolean = runCatching {
        Socket(Proxy.NO_PROXY).use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 120)
        }
        true
    }.getOrDefault(false)

    private fun pidOf(process: Process): Int? = runCatching {
        val field = process.javaClass.getDeclaredField("pid")
        field.isAccessible = true
        field.getInt(process)
    }.getOrNull()

    companion object {
        private const val TAG = "XrayProcess"
        private const val LIB_NAME = "libxray.so"
        private const val READY_TIMEOUT_MS = 8_000L
        private const val STATS_MIN_INTERVAL_MS = 900L
        private const val LOG_TAIL_LINES = 80

        private val reserved = mutableSetOf<Int>()

        @Synchronized
        private fun allocatePort(): Int {
            repeat(64) {
                val port = ServerSocket(0).use { it.localPort }
                if (port !in reserved) {
                    reserved += port
                    return port
                }
            }
            throw IllegalStateException("no free loopback port for separated Xray")
        }

        @Synchronized
        private fun releasePort(port: Int) {
            reserved -= port
        }

        /**
         * Ephemeral separated core for outbound delay probes: the config is
         * given a loopback SOCKS inbound, measured through it, then stopped.
         */
        fun measureOutboundDelay(
            context: Context,
            configJson: String,
            url: String,
        ): Long {
            val socksPort = allocatePort()
            val probe = XrayProcess("probe")
            try {
                val started = probe.start(
                    context = context,
                    configJson = configJson,
                    ensureSocksPort = socksPort,
                )
                if (!started) return -1L
                return probe.measureDelay(url).ms
            } finally {
                probe.stop()
                releasePort(socksPort)
            }
        }
    }
}
