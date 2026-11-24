package dev.valid7996.narcicgeteway.desktop.ui

import dev.valid7996.narcicgeteway.core.DeepLinkBus
import dev.valid7996.narcicgeteway.crypto.NrgLink
import dev.valid7996.narcicgeteway.desktop.sys.HostOs
import dev.valid7996.narcicgeteway.domain.config.DeepLinkParser
import dev.valid7996.narcicgeteway.domain.config.DeepLinkRequest
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

class SingleInstanceGuard(
    private val onActivateWindow: () -> Unit,
) {
    private val portFile = File(HostOs.runtimeDir(), "instance.port")
    private var serverSocket: ServerSocket? = null

    fun tryClaimOrForward(args: Array<String>): Boolean {
        val payload = args.firstOrNull { it.isNotBlank() }?.trim()
        val existingPort = runCatching { portFile.takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() }.getOrNull()
        if (existingPort != null && forwardToExisting(existingPort, payload)) {
            return false
        }

        val srv = runCatching {
            ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        }.getOrNull() ?: return true

        serverSocket = srv
        runCatching { portFile.writeText(srv.localPort.toString()) }

        thread(isDaemon = true, name = "single-instance-ipc") {
            while (!srv.isClosed) {
                runCatching {
                    val client = srv.accept()
                    client.use { s ->
                        s.soTimeout = 1000
                        val msg = s.getInputStream().bufferedReader().readText().trim()
                        onActivateWindow()
                        if (msg.isNotEmpty() && msg != "FOCUS") {
                            dispatchArg(msg)
                        }
                    }
                }
            }
        }

        if (payload != null) {
            dispatchArg(payload)
        }
        return true
    }

    private fun forwardToExisting(port: Int, payload: String?): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress("127.0.0.1", port), 350)
            s.getOutputStream().bufferedWriter().use { out ->
                out.write(payload ?: "FOCUS")
                out.flush()
            }
        }
        true
    }.getOrDefault(false)

    fun dispatchArg(arg: String) {
        val file = File(arg)
        if (file.exists() && file.isFile) {
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return
            if (bytes.isEmpty()) return
            val isNrgBinary = bytes.size >= 4 && (
                (bytes[0] == 'N'.code.toByte() && bytes[1] == 'R'.code.toByte() && bytes[2] == 'G'.code.toByte() && bytes[3] == '1'.code.toByte()) ||
                    (bytes[0] == 'Z'.code.toByte() && bytes[1] == 'S'.code.toByte() && bytes[2] == 'X'.code.toByte() && bytes[3] == '1'.code.toByte())
                )
            val text = if (isNrgBinary) NrgLink.encode(bytes) else bytes.decodeToString()
            val req = DeepLinkParser.parse(text) ?: DeepLinkRequest.ConfigText(text)
            DeepLinkBus.request(req)
            return
        }
        val req = DeepLinkParser.parse(arg) ?: DeepLinkRequest.ConfigText(arg)
        DeepLinkBus.request(req)
    }

    fun close() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { portFile.delete() }
    }
}
