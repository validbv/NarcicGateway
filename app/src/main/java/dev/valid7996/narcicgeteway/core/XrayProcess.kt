package dev.valid7996.narcicgeteway.core

import android.content.Context
import android.net.VpnService
import dev.valid7996.narcicgeteway.core.AppLog as Log
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import java.io.File
import java.net.HttpURLConnection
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
 * always the hev/zeptun bridge to the SOCKS inbound, traffic statistics come
 * from the StatsService API, delay is measured through the SOCKS inbound,
 * and singbox outbounds are rewritten to [SingBoxBridge] by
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
        reservedPorts.forEach { releasePort(it) }
        reservedPorts.clear()
    }

    fun rawTrafficDelta(context: Context): String {
        val plan = prepared ?: return ""
        if (!isRunning) return ""
        synchronized(statsLock) {
            val binary = File(context.applicationInfo.nativeLibraryDir.orEmpty(), LIB_NAME)
            val output = runCli(
                context,
                binary,
                listOf(
                    "api", "statsquery",
                    "--server=127.0.0.1:${plan.apiPort}",
                    "-pattern", "outbound>>>",
                    "-reset=true",
                    "-timeout=2",
                ),
                timeoutMs = 3_000,
            ) ?: return ""
            return XraySeparatedConfig.statsRawFromApiJson(output)
        }
    }

    fun autoSelectStatus(): String? {
        val plan = prepared ?: return null
        if (!isRunning) return null
        val body = metricsRequest(plan.metricsPort, "GET", "/debug/vars") ?: return null
        return XraySeparatedConfig.autoSelectStatusFromMetricsJson(body)
    }

    fun autoSelectPin(group: String, member: String): Boolean {
        val plan = prepared ?: return false
        if (!isRunning) return false
        val query = "group=${URLEncoder.encode(group, "UTF-8")}&member=${URLEncoder.encode(member, "UTF-8")}"
        return metricsRequest(plan.metricsPort, "POST", "/autoselect/pin?$query") != null
    }

    fun autoSelectNetworkChanged() {
        val plan = prepared ?: return
        if (!isRunning) return
        metricsRequest(plan.metricsPort, "POST", "/autoselect/kick")
    }

    private fun metricsRequest(port: Int, method: String, path: String): String? = runCatching {
        val connection = URL("http://127.0.0.1:$port$path")
            .openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 1_500
        connection.readTimeout = 1_500
        connection.useCaches = false
        val code = connection.responseCode
        val body = runCatching {
            (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        connection.disconnect()
        if (code in 200..299) body ?: "" else null
    }.getOrNull()

    fun measureDelay(url: String, timeoutMs: Int = 8_000): CoreProbe.DelayOutcome {
        val port = socksPort ?: return CoreProbe.DelayOutcome(-1L, "core has no SOCKS inbound")
        if (!isRunning) return CoreProbe.DelayOutcome(-1L, "core not running")
        val started = System.nanoTime()
        return try {
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
            val connection = URL(url).openConnection(proxy) as HttpURLConnection
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "NarcicGateway delay probe")
            val code = connection.responseCode
            runCatching { connection.inputStream?.close() }
            runCatching { connection.errorStream?.close() }
            connection.disconnect()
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

    fun runtimeReport(context: Context, limit: Int = 12): String {
        val plan = prepared
        val sysStats = if (isRunning && plan != null) {
            val binary = File(context.applicationInfo.nativeLibraryDir.orEmpty(), LIB_NAME)
            runCli(
                context,
                binary,
                listOf(
                    "api", "statssys",
                    "--server=127.0.0.1:${plan.apiPort}",
                    "-timeout=2",
                ),
                timeoutMs = 3_000,
            )?.trim()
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
                apiPort = plan?.apiPort,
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
            if (isAccepting(plan.apiPort)) return true
            Thread.sleep(25L)
        }
        lastError = "Xray API did not open on 127.0.0.1:${plan.apiPort}"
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
