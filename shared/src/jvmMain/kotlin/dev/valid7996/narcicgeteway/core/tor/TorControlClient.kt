package dev.valid7996.narcicgeteway.core.tor

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.tor.TorExitCountry
import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

class TorControlStream(
    private val closeable: Closeable,
    val writer: OutputStream,
    val reader: BufferedReader,
) : Closeable {
    override fun close() {
        runCatching { closeable.close() }
    }
}

expect fun openUnixControlSocket(file: File, soTimeoutMs: Int): TorControlStream?

object TorControlClient {
    private val PROGRESS = Regex("PROGRESS=(\\d+)")
    private val FINGERPRINT_STATUS = Regex("""\$([0-9A-Fa-f]{40})\S*\s+(\w+)""")

    @Volatile var controlPassword: String = ""

    fun signalShutdown(controlPort: Int, controlSocket: File?): Boolean {
        return session(controlPort, controlSocket) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            writer.write("SIGNAL SHUTDOWN\r\n".toByteArray())
            writer.flush()
            ok(reader)
        } == true
    }

    fun bootstrapPercent(controlPort: Int, controlSocket: File?): Int? {
        return session(controlPort, controlSocket) { writer, reader ->
            if (!authenticate(writer, reader)) return@session null
            writer.write("GETINFO status/bootstrap-phase\r\n".toByteArray())
            writer.flush()
            parseBootstrapProgress(readUntilComplete(reader).orEmpty())
        }
    }

    fun openWatch(controlPort: Int, controlSocket: File?): TorControlWatch? {
        tcpWatch(controlPort)?.let { return it }
        if (controlSocket != null) unixWatch(controlSocket)?.let { return it }
        return null
    }

    fun setExitCountry(
        controlPort: Int,
        controlSocket: File?,
        countryCode: String,
        strict: Boolean,
        fastExit: Boolean = false,
    ): Boolean {
        val commands = TorExitCountry.controlCommands(countryCode, strict, fastExit)
        val configured = session(
            controlPort = controlPort,
            controlSocket = controlSocket,
            connectTimeoutMs = 1_500,
            soTimeoutMs = 8_000,
        ) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            for (command in commands.filterNot { it.startsWith("SIGNAL") }) {
                writer.write("$command\r\n".toByteArray())
                writer.flush()
                val body = readUntilComplete(reader).orEmpty()
                if (isControlError(body)) {
                    LogBus.append("W/Tor $command failed: ${body.take(180)}")
                    return@session false
                }
            }
            true
        } == true
        if (!configured) return false
        val confirmed = getConf(controlPort, controlSocket, "ExitNodes")
        if (!TorExitCountry.exitNodesConfigured(confirmed.orEmpty(), countryCode, fastExit)) {
            LogBus.append("W/Tor ExitNodes did not stick: ${confirmed.orEmpty().take(120)}")
            return false
        }
        closeBuiltCircuits(controlPort, controlSocket)
        if (!signalNewNym(controlPort, controlSocket)) {
            Thread.sleep(1_000)
            signalNewNym(controlPort, controlSocket)
        }
        return true
    }

    private fun closeBuiltCircuits(controlPort: Int, controlSocket: File?) {
        val status = getInfo(controlPort, controlSocket, "circuit-status").orEmpty()
        val ids = parseBuiltCircuitIds(status)
        if (ids.isEmpty()) return
        LogBus.append("I/Tor: closing ${ids.size} built circuit(s) after ExitNodes change")
        session(
            controlPort = controlPort,
            controlSocket = controlSocket,
            connectTimeoutMs = 1_500,
            soTimeoutMs = 8_000,
        ) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            for (id in ids) {
                writer.write("CLOSECIRCUIT $id\r\n".toByteArray())
                writer.flush()
                readUntilComplete(reader)
            }
            true
        }
    }

    private fun signalNewNym(controlPort: Int, controlSocket: File?): Boolean {
        return session(
            controlPort = controlPort,
            controlSocket = controlSocket,
            connectTimeoutMs = 1_500,
            soTimeoutMs = 8_000,
        ) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            writer.write("SIGNAL NEWNYM\r\n".toByteArray())
            writer.flush()
            val body = readUntilComplete(reader).orEmpty()
            !isControlError(body)
        } == true
    }

    fun getConf(controlPort: Int, controlSocket: File?, keyword: String): String? =
        controlQuery(controlPort, controlSocket, "GETCONF $keyword")

    fun setBridges(controlPort: Int, controlSocket: File?, bridgeLines: List<String>): Boolean {
        if (bridgeLines.isEmpty() || bridgeLines.any { it.contains('"') || it.contains('\n') }) return false
        val command = buildString {
            append("SETCONF UseBridges=1")
            bridgeLines.forEach { append(" Bridge=\"").append(it).append('"') }
        }
        return session(
            controlPort = controlPort,
            controlSocket = controlSocket,
            connectTimeoutMs = 1_500,
            soTimeoutMs = 10_000,
        ) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            writer.write("$command\r\n".toByteArray())
            writer.flush()
            val body = readUntilComplete(reader).orEmpty()
            if (isControlError(body)) {
                LogBus.append("W/Tor SETCONF Bridge failed: ${body.take(180)}")
                false
            } else {
                true
            }
        } == true
    }

    fun setConf(controlPort: Int, controlSocket: File?, assignment: String): Boolean =
        session(controlPort, controlSocket, connectTimeoutMs = 1_000, soTimeoutMs = 6_000) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            writer.write("SETCONF $assignment\r\n".toByteArray())
            writer.flush()
            val body = readUntilComplete(reader).orEmpty()
            if (isControlError(body)) LogBus.append("W/Tor SETCONF failed: ${body.take(160)}")
            !isControlError(body)
        } == true

    fun bigInfo(controlPort: Int, controlSocket: File?, keyword: String): String? =
        session(controlPort, controlSocket, connectTimeoutMs = 1_500, soTimeoutMs = 20_000) { writer, reader ->
            if (!authenticate(writer, reader)) return@session null
            writer.write("GETINFO $keyword\r\n".toByteArray())
            writer.flush()
            readUntilComplete(reader)
        }

    fun signal(controlPort: Int, controlSocket: File?, name: String): Boolean =
        session(controlPort, controlSocket, connectTimeoutMs = 1_000, soTimeoutMs = 4_000) { writer, reader ->
            if (!authenticate(writer, reader)) return@session false
            writer.write("SIGNAL $name\r\n".toByteArray())
            writer.flush()
            !isControlError(readUntilComplete(reader).orEmpty())
        } == true

    fun info(controlPort: Int, controlSocket: File?, keyword: String): String? =
        getInfo(controlPort, controlSocket, keyword)

    fun parseUpGuardFingerprints(body: String): List<String> =
        FINGERPRINT_STATUS.findAll(body)
            .filter { it.groupValues[2].equals("up", ignoreCase = true) }
            .map { it.groupValues[1].uppercase() }
            .toList()

    fun parseFirstHops(body: String): List<String> =
        body.lineSequence().mapNotNull { raw ->
            val parts = raw.trim().removePrefix("250+circuit-status=").removePrefix("250-circuit-status=")
                .trim().split(Regex("\\s+"))
            if (parts.size >= 3 && parts[1].equals("BUILT", ignoreCase = true)) {
                parts[2].substringBefore(',').removePrefix("$").substringBefore('~').substringBefore('=')
                    .uppercase().takeIf { it.length == 40 }
            } else {
                null
            }
        }.distinct().toList()

    private fun getInfo(controlPort: Int, controlSocket: File?, keyword: String): String? =
        controlQuery(controlPort, controlSocket, "GETINFO $keyword")

    private fun controlQuery(controlPort: Int, controlSocket: File?, command: String): String? {
        return session(
            controlPort = controlPort,
            controlSocket = controlSocket,
            connectTimeoutMs = 1_500,
            soTimeoutMs = 8_000,
        ) { writer, reader ->
            if (!authenticate(writer, reader)) return@session null
            writer.write("$command\r\n".toByteArray())
            writer.flush()
            readUntilComplete(reader)
        }
    }

    fun parseBuiltCircuitIds(body: String): List<String> {
        val ids = linkedSetOf<String>()
        body.lineSequence().forEach { raw ->
            val line = raw.trim().let { text ->
                when {
                    text.startsWith("250-circuit-status=") -> text.removePrefix("250-circuit-status=")
                    text.startsWith("250+circuit-status=") -> text.removePrefix("250+circuit-status=")
                    text == "." || text.startsWith("250") -> ""
                    else -> text
                }
            }.trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            if (parts.size >= 2 && parts[0].all(Char::isDigit) && parts[1].equals("BUILT", ignoreCase = true)) {
                ids.add(parts[0])
            }
        }
        return ids.toList()
    }

    fun parseBootstrapProgress(body: String): Int? =
        PROGRESS.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()

    fun isControlError(body: String): Boolean =
        body.lineSequence().any { line ->
            line.startsWith("5") && line.length >= 3 && line.take(3).all(Char::isDigit)
        }

    private fun <T> session(
        controlPort: Int,
        controlSocket: File?,
        connectTimeoutMs: Int = 400,
        soTimeoutMs: Int = 800,
        block: (OutputStream, BufferedReader) -> T,
    ): T? {
        tcp(controlPort, connectTimeoutMs, soTimeoutMs, block)?.let { return it }
        if (controlSocket != null) unix(controlSocket, soTimeoutMs, block)?.let { return it }
        return null
    }

    private fun <T> tcp(
        port: Int,
        connectTimeoutMs: Int,
        soTimeoutMs: Int,
        block: (OutputStream, BufferedReader) -> T,
    ): T? = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), connectTimeoutMs)
            socket.soTimeout = soTimeoutMs
            block(socket.getOutputStream(), BufferedReader(InputStreamReader(socket.getInputStream())))
        }
    }.getOrNull()

    private fun <T> unix(
        file: File,
        soTimeoutMs: Int,
        block: (OutputStream, BufferedReader) -> T,
    ): T? {
        if (!file.exists()) return null
        return runCatching {
            val stream = openUnixControlSocket(file, soTimeoutMs) ?: return null
            stream.use { block(it.writer, it.reader) }
        }.getOrNull()
    }

    private fun tcpWatch(port: Int): TorControlWatch? = runCatching {
        val socket = Socket()
        socket.connect(InetSocketAddress("127.0.0.1", port), 400)
        socket.soTimeout = 800
        val writer = socket.getOutputStream()
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        if (!authenticate(writer, reader)) {
            socket.close()
            return@runCatching null
        }
        TorControlWatch(socket, writer, reader)
    }.getOrNull()

    private fun unixWatch(file: File): TorControlWatch? {
        if (!file.exists()) return null
        return runCatching {
            val stream = openUnixControlSocket(file, 800) ?: return@runCatching null
            if (!authenticate(stream.writer, stream.reader)) {
                stream.close()
                return@runCatching null
            }
            TorControlWatch(stream, stream.writer, stream.reader)
        }.getOrNull()
    }

    private fun authenticate(output: OutputStream, reader: BufferedReader): Boolean {
        val password = controlPassword
        val command = if (password.isEmpty()) "AUTHENTICATE\r\n" else "AUTHENTICATE \"$password\"\r\n"
        output.write(command.toByteArray())
        output.flush()
        return ok(reader)
    }

    private fun ok(reader: BufferedReader): Boolean {
        val line = reader.readLine() ?: return false
        return line.startsWith("250")
    }

    fun readUntilComplete(reader: BufferedReader): String? {
        val text = StringBuilder()
        var inData = false
        while (true) {
            val line = reader.readLine() ?: return if (text.isEmpty()) null else text.toString()
            text.appendLine(line)
            if (inData) {
                if (line == ".") inData = false
                continue
            }
            if (line.length >= 4 && line.take(3).all(Char::isDigit) && line[3] == '+') {
                inData = true
                continue
            }
            if (line.length >= 3 && line.take(3).all(Char::isDigit) && line.getOrNull(3) != '-') {
                return text.toString()
            }
        }
    }
}

class TorControlWatch(
    private val closeable: Closeable,
    private val writer: OutputStream,
    private val reader: BufferedReader,
) : Closeable {
    fun bootstrapPercent(): Int? = runCatching {
        writer.write("GETINFO status/bootstrap-phase\r\n".toByteArray())
        writer.flush()
        TorControlClient.parseBootstrapProgress(
            TorControlClient.readUntilComplete(reader).orEmpty(),
        )
    }.getOrNull()

    override fun close() {
        runCatching { closeable.close() }
    }
}
