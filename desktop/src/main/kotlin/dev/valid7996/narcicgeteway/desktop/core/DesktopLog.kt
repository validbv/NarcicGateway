package dev.valid7996.narcicgeteway.desktop.core

import dev.valid7996.narcicgeteway.platform.InAppLog
import java.io.InputStream

/**
 * Everything a desktop engine prints goes to the in-app log (Settings -> Log) as well as to the console. Before
 * this the output of Xray, sing-box, Tor, Psiphon and the TUN helpers was only printed to a terminal nobody sees.
 * The tags are the ones the log screen sorts by, so each engine lands under its own filter.
 */
internal object DesktopLog {
    private val pid: Int = runCatching { ProcessHandle.current().pid().toInt() }.getOrDefault(0)

    private val ansi = Regex("\u001B\\[[;?0-9]*[ -/]*[@-~]")
    private val bracketLevel = Regex("""\[(Debug|Info|Warning|Warn|Error|Fatal)]""", RegexOption.IGNORE_CASE)
    private val wordLevel = Regex("""\b(TRACE|DEBUG|INFO|WARN|WARNING|ERROR|FATAL|PANIC)\b""")

    fun write(level: Char, tag: String, message: String) {
        message.lines().forEach { raw ->
            val line = raw.trimEnd()
            if (line.isNotBlank()) {
                runCatching { InAppLog.write(level, tag, line, null, pid) }
                println("[$tag] $line")
            }
        }
    }

    fun i(tag: String, message: String) = write('I', tag, message)

    fun w(tag: String, message: String) = write('W', tag, message)

    fun e(tag: String, message: String) = write('E', tag, message)

    /** The level a line of engine output stands for. */
    fun levelOf(line: String): Char {
        val word = bracketLevel.find(line)?.groupValues?.get(1)?.uppercase()
            ?: wordLevel.find(line)?.groupValues?.get(1)
        return when (word) {
            "TRACE", "DEBUG" -> 'D'
            "WARN", "WARNING" -> 'W'
            "ERROR", "FATAL", "PANIC" -> 'E'
            else -> 'I'
        }
    }

    /** Reads [stream] line by line on a daemon thread into the log under [tag]; [keep] sees every cleaned line. */
    fun pipe(tag: String, stream: InputStream, keep: ((String) -> Unit)? = null): Thread =
        Thread({
            runCatching {
                stream.bufferedReader().forEachLine { raw ->
                    val line = ansi.replace(raw, "").trim()
                    if (line.isNotEmpty()) {
                        write(levelOf(line), tag, line)
                        keep?.invoke(line)
                    }
                }
            }
        }, "log-$tag").apply { isDaemon = true; start() }
}
