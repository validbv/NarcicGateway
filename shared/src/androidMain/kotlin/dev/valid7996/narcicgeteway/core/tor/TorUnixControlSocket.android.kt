package dev.valid7996.narcicgeteway.core.tor

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

actual fun openUnixControlSocket(file: File, soTimeoutMs: Int): TorControlStream? {
    if (!file.exists()) return null
    val socket = LocalSocket()
    return try {
        socket.connect(LocalSocketAddress(file.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
        socket.soTimeout = soTimeoutMs
        TorControlStream(
            closeable = socket,
            writer = socket.outputStream,
            reader = BufferedReader(InputStreamReader(socket.inputStream)),
        )
    } catch (t: Throwable) {
        runCatching { socket.close() }
        null
    }
}
