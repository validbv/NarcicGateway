package dev.valid7996.narcicgeteway.domain.tunnelbear

import java.net.Socket

internal actual object OpenVpnSocketTuning {
    actual fun clampReceiveWindow(socket: Socket, bytes: Int): Boolean = runCatching {
        socket.receiveBufferSize = bytes.coerceIn(1024, 16 * 1024 * 1024)
        true
    }.getOrDefault(false)
}
