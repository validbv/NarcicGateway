package dev.valid7996.narcicgeteway.desktop.core

import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

class XrayCore(private val workDir: File) {
    private var process: Process? = null
    @Volatile private var stopping = false
    private val recent = ArrayDeque<String>()

    val isRunning: Boolean get() = process?.isAlive == true

    /** The last lines the engine printed, for an error message that says why it stopped. */
    val lastOutput: String get() = synchronized(recent) { recent.joinToString("\n") }

    fun start(configJson: String): Boolean {
        val cfg = File(workDir, "xray-config.json").apply { writeText(configJson) }
        return launch("Xray") { bin -> arrayOf(bin.absolutePath, "run", "-c", cfg.absolutePath) }
    }

    fun startSingBox(configJson: String): Boolean {
        val cfg = File(workDir, "sing-box-config.json").apply { writeText(configJson) }
        val dir = File(workDir, "sing-box").apply { mkdirs() }
        return launch("SingBox") { bin -> arrayOf(bin.absolutePath, "singbox", "-c", cfg.absolutePath, "-D", dir.absolutePath) }
    }

    /**
     * Waits until the local listener on [port] answers a SOCKS greeting. A core that has not opened it (or has died)
     * is not "connected" however alive its process looks; false ends the wait at once when the process is gone.
     */
    fun awaitSocks(port: Int, timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < deadline) {
            if (process?.isAlive != true) return false
            if (answersSocks(port)) return true
            try { Thread.sleep(200) } catch (_: InterruptedException) { return false }
        }
        return false
    }

    /** Calls [callback] with the exit code if the engine ends on its own, not through [stop]. */
    fun onExit(callback: (Int) -> Unit) {
        val running = process ?: return
        Thread({
            val code = runCatching { running.waitFor() }.getOrDefault(-1)
            if (!stopping && process === running) callback(code)
        }, "xray-exit-watch").apply { isDaemon = true; start() }
    }

    private fun launch(tag: String, command: (File) -> Array<String>): Boolean {
        stopping = false
        synchronized(recent) { recent.clear() }
        val bin = XrayBinary.extract(workDir) ?: run {
            DesktopLog.e(tag, "no bundled engine for ${Os.current}")
            return false
        }
        return try {
            val env: Array<String> = if (Os.current == Os.WINDOWS) emptyArray<String>() else arrayOf("XRAY_LOCATION_ASSET=${workDir.absolutePath}")
            val started = Runtime.getRuntime().exec(
                command(bin),
                if (env.isEmpty()) null else env,
                workDir,
            )
            process = started
            val keep: (String) -> Unit = { line ->
                synchronized(recent) {
                    recent.addLast(line)
                    while (recent.size > RECENT_LINES) recent.removeFirst()
                }
            }
            DesktopLog.pipe(tag, started.inputStream, keep)
            DesktopLog.pipe(tag, started.errorStream, keep)
            Thread.sleep(300)
            val alive = started.isAlive
            if (!alive) DesktopLog.e(tag, "the engine stopped right after it started (exit code ${runCatching { started.exitValue() }.getOrNull()})")
            alive
        } catch (e: Exception) {
            DesktopLog.e(tag, "start failed: ${e.message}")
            false
        }
    }

    fun stop() {
        val running = process ?: return
        stopping = true
        process = null
        stopProcess(running)
    }

    companion object {
        private const val RECENT_LINES = 12

        fun answersSocks(port: Int): Boolean = try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress("127.0.0.1", port), 800)
                socket.soTimeout = 800
                socket.getOutputStream().write(byteArrayOf(5, 1, 0))
                socket.getInputStream().read() == 5
            }
        } catch (_: Exception) {
            false
        }

        fun stopProcess(process: Process, graceMs: Long = 3_000) {
            runCatching {
                process.destroy()
                if (!process.waitFor(graceMs, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    process.waitFor(2, TimeUnit.SECONDS)
                }
            }
        }
    }
}

object XrayBinary {
    fun extract(workDir: File): File? {
        val (sub, name) = when (Os.current) {
            Os.LINUX -> "linux" to "xray"
            Os.MACOS -> "macos" to "xray"
            Os.WINDOWS -> "windows" to "xray.exe"
            else -> return null
        }
        val stream = XrayBinary::class.java.getResourceAsStream("/bin/$sub/$name") ?: return null
        val out = File(workDir, name)
        if (!replace(stream, out) && !out.isFile) return null
        out.setExecutable(true)

        val cronet = when (Os.current) {
            Os.LINUX -> "libcronet.so"
            Os.WINDOWS -> "libcronet.dll"
            else -> null
        }
        if (cronet != null) {
            XrayBinary::class.java.getResourceAsStream("/bin/$sub/$cronet")?.use { input ->
                val lib = File(workDir, cronet)
                val bytes = input.readBytes()
                if (!lib.isFile || lib.length() != bytes.size.toLong()) replace(bytes.inputStream(), lib)
            }
        }
        return out
    }

    fun replace(source: InputStream, target: File): Boolean {
        val staged = File(target.parentFile, "${target.name}.new")
        return runCatching {
            source.use { input -> staged.outputStream().use { input.copyTo(it) } }
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            true
        }.getOrElse {
            staged.delete()
            false
        }
    }
}
