package dev.valid7996.narcicgeteway.desktop.core

enum class Os { LINUX, WINDOWS, MACOS, OTHER;
    companion object {
        val current: Os by lazy {
            val n = System.getProperty("os.name")?.lowercase().orEmpty()
            when {
                n.contains("linux") -> LINUX
                n.contains("win") -> WINDOWS
                n.contains("mac") || n.contains("darwin") -> MACOS
                else -> OTHER
            }
        }
    }
}

/**
 * Runs a command and returns (exit code, output). A command that fails is written to the in-app log with its name
 * and the first line it printed (never its arguments, which can hold passwords); pass [quiet] when a failure is an
 * expected answer, like asking for a registry value that is not there.
 */
internal fun exec(vararg cmd: String, timeoutSec: Long = 30, quiet: Boolean = false): Pair<Int, String> {
    val result = try {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        val done = p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
        if (!done) { p.destroyForcibly(); -1 to out } else p.exitValue() to out
    } catch (e: Exception) {
        -1 to (e.message ?: "exec failed")
    }
    if (result.first != 0 && !quiet) {
        val name = cmd.firstOrNull().orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val line = result.second.trim().lines().firstOrNull { it.isNotBlank() }.orEmpty().take(200)
        DesktopLog.w("Desktop", "$name exited with ${result.first}" + if (line.isNotEmpty()) ": $line" else "")
    }
    return result
}
