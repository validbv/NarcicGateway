package dev.valid7996.narcicgeteway.desktop.engines

import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Result of a short-lived helper command. [output] is stdout+stderr merged. */
internal data class ProtocolCommandResult(
    val exitCode: Int?,
    val output: String,
    val timedOut: Boolean = false,
) {
    val succeeded: Boolean get() = exitCode == 0 && !timedOut

    fun firstUsefulLine(): String =
        output.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
}

internal typealias ProtocolCommandRunner =
    (command: List<String>, timeoutMs: Long, stdin: String?) -> ProtocolCommandResult

/**
 * Runs a helper command without a shell, so profile fields can never become shell syntax.
 * Secrets must still not be placed in [command]: process arguments are visible to other
 * local users on every desktop OS. Use [stdin] or a private file for those.
 */
internal fun runProtocolCommand(
    command: List<String>,
    timeoutMs: Long = 10_000L,
    stdin: String? = null,
): ProtocolCommandResult {
    if (command.isEmpty()) return ProtocolCommandResult(null, "empty command")
    return runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = StringBuilder()
        val reader = thread(isDaemon = true, name = "protocol-cmd-read") {
            runCatching {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(output) {
                            if (output.length < 64_000) output.appendLine(line)
                        }
                    }
                }
            }
        }
        if (stdin != null) {
            runCatching {
                process.outputStream.bufferedWriter().use { it.write(stdin) }
            }
        } else {
            runCatching { process.outputStream.close() }
        }
        val exited = process.waitFor(timeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        if (!exited) {
            runCatching { process.destroyForcibly() }
            reader.join(500)
            return@runCatching ProtocolCommandResult(
                exitCode = null,
                output = synchronized(output) { output.toString() },
                timedOut = true,
            )
        }
        reader.join(1_000)
        ProtocolCommandResult(
            exitCode = process.exitValue(),
            output = synchronized(output) { output.toString() },
        )
    }.getOrElse { err ->
        ProtocolCommandResult(null, err.message ?: err.javaClass.simpleName)
    }
}

/** Writes [content] with owner-only permissions where the filesystem supports POSIX modes. */
internal fun writePrivateFile(file: File, content: String): File {
    file.parentFile?.mkdirs()
    // Create/truncate first, then tighten before writing the secret-bearing content.
    if (!file.exists()) file.createNewFile()
    runCatching {
        Files.setPosixFilePermissions(
            file.toPath(),
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
        )
    }
    file.writeText(content)
    runCatching {
        Files.setPosixFilePermissions(
            file.toPath(),
            setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
        )
    }
    file.setReadable(false, false)
    file.setReadable(true, true)
    file.setWritable(false, false)
    file.setWritable(true, true)
    return file
}

internal fun shellQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

/** Quotes a value as an AppleScript string literal. */
internal fun appleScriptQuote(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

/**
 * macOS administrator prompt for a script file. The script path is the only thing in
 * argv; the script itself must not contain secrets (it reads them from private files).
 */
internal fun macAdminScriptCommand(script: File): List<String> =
    listOf(
        "osascript",
        "-e",
        "do shell script ${appleScriptQuote("/bin/bash ${shellQuote(script.absolutePath)}")} " +
            "with administrator privileges",
    )

internal fun findExecutable(
    names: List<String>,
    candidateDirs: List<File> = emptyList(),
    pathEnv: String? = System.getenv("PATH"),
): File? {
    for (dir in candidateDirs) {
        for (name in names) {
            val candidate = File(dir, name)
            if (candidate.isFile && (HostOs.current == HostOs.WINDOWS || candidate.canExecute())) {
                return candidate
            }
        }
    }
    val pathDirs = pathEnv.orEmpty().split(File.pathSeparatorChar).filter { it.isNotBlank() }.map(::File)
    for (dir in pathDirs) {
        for (name in names) {
            val candidate = File(dir, name)
            if (candidate.isFile && (HostOs.current == HostOs.WINDOWS || candidate.canExecute())) {
                return candidate
            }
        }
    }
    return null
}
