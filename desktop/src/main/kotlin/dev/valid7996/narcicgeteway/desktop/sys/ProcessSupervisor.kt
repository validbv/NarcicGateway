package dev.valid7996.narcicgeteway.desktop.sys

import dev.valid7996.narcicgeteway.core.LogBus
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class ManagedProcess(
    val tag: String,
    val process: Process,
    private val logToBus: Boolean,
    private val onLine: ((String) -> Unit)? = null,
) {
    val pid: Long get() = runCatching { process.pid() }.getOrDefault(-1L)
    val isAlive: Boolean get() = process.isAlive

    private val recentLines = ArrayDeque<String>(64)

    init {
        ProcessSupervisor.register(this)
        pumpStream(process.inputStream, isError = false)
        pumpStream(process.errorStream, isError = true)
    }

    private fun pumpStream(stream: java.io.InputStream, isError: Boolean) {
        thread(isDaemon = true, name = "proc-$tag-${if (isError) "err" else "out"}") {
            runCatching {
                stream.bufferedReader().useLines { lines ->
                    lines.forEach { raw ->
                        val line = raw.trimEnd()
                        if (line.isBlank()) return@forEach
                        synchronized(recentLines) {
                            if (recentLines.size >= 40) recentLines.removeFirst()
                            recentLines.addLast(line)
                        }
                        if (logToBus) {
                            val level = if (isError && ("error" in line.lowercase() || "fatal" in line.lowercase())) "E" else "I"
                            LogBus.append("$level/$tag($pid): $line")
                        }
                        onLine?.invoke(line)
                    }
                }
            }
        }
    }

    fun recentOutput(maxLines: Int = 15): String = synchronized(recentLines) {
        recentLines.takeLast(maxLines).joinToString("\n")
    }

    fun stop(graceMs: Long = 800L) {
        ProcessSupervisor.unregister(this)
        if (!process.isAlive) return
        val pId = pid
        runCatching {
            process.descendants().forEach { child ->
                runCatching { child.destroy() }
            }
            process.destroy()
        }
        val exited = runCatching { process.waitFor(graceMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!exited && process.isAlive) {
            runCatching {
                process.descendants().forEach { child ->
                    runCatching { child.destroyForcibly() }
                }
                process.destroyForcibly()
            }
            if (HostOs.current == HostOs.WINDOWS && pId > 0) {
                runCatching {
                    ProcessBuilder("taskkill", "/F", "/T", "/PID", pId.toString())
                        .redirectErrorStream(true)
                        .start()
                        .waitFor(2, TimeUnit.SECONDS)
                }
            }
            runCatching { process.waitFor(1000, TimeUnit.MILLISECONDS) }
        }
    }

    fun waitForTcpPort(port: Int, timeoutMs: Long = 10_000L, host: String = "127.0.0.1"): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) return false
            val open = runCatching {
                Socket().use { s ->
                    s.connect(InetSocketAddress(host, port), 250)
                    true
                }
            }.getOrDefault(false)
            if (open) return true
            Thread.sleep(60)
        }
        return false
    }
}

object ProcessSupervisor {
    private val active = ConcurrentHashMap.newKeySet<ManagedProcess>()

    fun register(proc: ManagedProcess) {
        active.add(proc)
    }

    fun unregister(proc: ManagedProcess) {
        active.remove(proc)
    }

    fun start(
        tag: String,
        command: List<String>,
        workingDir: File? = null,
        env: Map<String, String> = emptyMap(),
        logToBus: Boolean = true,
        onLine: ((String) -> Unit)? = null,
    ): ManagedProcess {
        val pb = ProcessBuilder(command).apply {
            workingDir?.let { directory(it.apply { mkdirs() }) }
            val e = environment()
            env.forEach { (k, v) -> e[k] = v }
        }
        val proc = pb.start()
        return ManagedProcess(tag, proc, logToBus, onLine)
    }

    fun stopAll() {
        val snapshot = active.toList()
        snapshot.forEach { runCatching { it.stop() } }
    }
}
