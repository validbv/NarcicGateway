package dev.valid7996.narcicgeteway.domain.tunnelbear

import java.net.Socket

internal expect object OpenVpnSocketTuning {
    fun clampReceiveWindow(socket: Socket, bytes: Int): Boolean
}
