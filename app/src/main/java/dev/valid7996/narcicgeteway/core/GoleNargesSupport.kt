package dev.valid7996.narcicgeteway.core

import android.content.Context
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesProfile
import dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRegion
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Helpers and process lifecycle management for the Android Opera proxy core
 * (`libopera.so`, `opera-proxy-cli` from Niloofar).
 */
object GoleNargesSupport {
    const val BINARY_NAME = "libopera.so"
    private const val CA_ASSET = "ca_roots.pem"
    private const val CA_MIN_BYTES = 1024L
    private const val SOFT_STOP_MS = 3_000L
    private const val HARD_STOP_MS = 2_000L
    private const val READER_GRACE_MS = 200L

    private val probeLock = Mutex()

    val READY_MARKERS = listOf(
        "Built-in Opera proxy ready on",
        "Saved session is alive on",
    )

    fun binary(context: Context): File =
        EnginePacks.resolve(context, "opera", BINARY_NAME)

    fun isBinaryAvailable(context: Context): Boolean =
        // Downloaded packs run through the system linker (W^X), so the
        // file only needs to exist/readable; canExecute() is false for
        // packs in app storage and must not gate Opera (audit 2026-12-30).
        binary(context).isFile

    fun workDir(context: Context): File =
        File(context.applicationContext.filesDir, "daffodil").apply { mkdirs() }

    fun stateFile(context: Context): File =
        File(workDir(context), "state.json")

    /**
     * Extracts the bundled root CA certificates so Go adds `SSL_CERT_FILE` on top
     * of the system store; older Android builds otherwise fail Fastly verification.
     */
    fun ensureCaBundle(context: Context): File? {
        val app = context.applicationContext
        val target = File(workDir(app), CA_ASSET)
        if (target.length() <= CA_MIN_BYTES) {
            runCatching {
                target.parentFile?.mkdirs()
                app.assets.open(CA_ASSET).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        return target.takeIf { it.length() > CA_MIN_BYTES }
    }

    fun startProcess(
        context: Context,
        profile: GoleNargesProfile,
        httpPort: Int,
        socksPort: Int,
    ): Process {
        val bin = binary(context)
        val work = workDir(context)
        val caFile = ensureCaBundle(context)
        val command = EnginePacks.command(context, bin, buildList {
            add("-country")
            add(profile.region.cliValue)
            add("-http-bind")
            add("127.0.0.1:$httpPort")
            add("-socks-bind")
            add("127.0.0.1:$socksPort")
            add("-state")
            add(stateFile(context).absolutePath)
            val upstream = profile.upstreamSocksPort
            if (upstream != null && upstream in 1..65535) {
                add("-upstream")
                add("socks5://127.0.0.1:$upstream")
                add("-upstream-tunnel")
            }
        })
        return ProcessBuilder(command)
            .directory(work)
            .redirectErrorStream(true)
            .apply {
                environment()["HOME"] = work.absolutePath
                environment()["TMPDIR"] = context.applicationContext.cacheDir.absolutePath
                if (caFile != null) {
                    environment()["SSL_CERT_FILE"] = caFile.absolutePath
                }
            }
            .start()
    }

    fun pumpOutput(
        child: Process,
        threadName: String,
        onLine: (String) -> Unit,
    ): Thread = Thread({
        runCatching {
            // Leave stream closure to shutdownProcess so the native child never aborts on a broken pipe.
            val reader = BufferedReader(InputStreamReader(child.inputStream))
            while (true) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                val text = line.trim()
                if (text.isNotEmpty()) onLine(text)
            }
        }
    }, threadName).apply {
        isDaemon = true
        start()
    }

    fun isReadyLine(text: String): Boolean =
        READY_MARKERS.any { text.contains(it, ignoreCase = true) }

    fun canConnectTcp(host: String, port: Int, timeoutMs: Int = 350): Boolean = runCatching {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    }.getOrDefault(false)

    fun shutdownProcess(child: Process?, reader: Thread?) {
        if (child == null) return
        runCatching { child.destroy() }
        if (!waitExit(child, reader, SOFT_STOP_MS)) {
            runCatching { child.destroyForcibly() }
            waitExit(child, reader, HARD_STOP_MS)
        }
        listOf(child.inputStream, child.errorStream, child.outputStream).forEach { stream ->
            runCatching { stream.close() }
        }
    }

    private fun waitExit(child: Process, reader: Thread?, timeoutMs: Long): Boolean {
        runCatching { child.waitFor(timeoutMs, TimeUnit.MILLISECONDS) }
        runCatching { reader?.join(READER_GRACE_MS) }
        return !runCatching { child.isAlive }.getOrDefault(true)
    }

    suspend fun measureRegion(context: Context, region: GoleNargesRegion): Long {
        if (!isBinaryAvailable(context)) return -1L
        return probeLock.withLock {
            val basePort = LocalPortPicker.pickPair(
                dev.valid7996.narcicgeteway.domain.config.LocalPorts.GOLE_NARGES_SOCKS + 2,
            )
            val socksPort = basePort
            val httpPort = basePort + 1
            var proc: Process? = null
            var reader: Thread? = null
            try {
                val ready = AtomicBoolean(false)
                proc = startProcess(
                    context = context,
                    profile = GoleNargesProfile(region = region),
                    httpPort = httpPort,
                    socksPort = socksPort,
                )
                reader = pumpOutput(proc, "daffodil-probe-log") { text ->
                    if (isReadyLine(text)) ready.set(true)
                }
                val deadline = System.currentTimeMillis() + 60_000L
                while (System.currentTimeMillis() < deadline) {
                    if (!proc.isAlive) return@withLock -1L
                    if (ready.get() && canConnectTcp("127.0.0.1", socksPort)) {
                        return@withLock httpOverSocksDelay(socksPort)
                    }
                    Thread.sleep(200L)
                }
                -1L
            } catch (_: Throwable) {
                -1L
            } finally {
                shutdownProcess(proc, reader)
            }
        }
    }

    private fun httpOverSocksDelay(socksPort: Int): Long {
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        for (url in listOf("https://api.ipify.org/", "http://cp.cloudflare.com/generate_204")) {
            val started = android.os.SystemClock.elapsedRealtime()
            val ms = runCatching {
                val conn = (URL(url).openConnection(proxy) as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    instanceFollowRedirects = false
                }
                try {
                    val code = conn.responseCode
                    if (code in 200..399) (android.os.SystemClock.elapsedRealtime() - started).coerceAtLeast(1L) else -1L
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(-1L)
            if (ms > 0L) return ms
        }
        return -1L
    }
}

