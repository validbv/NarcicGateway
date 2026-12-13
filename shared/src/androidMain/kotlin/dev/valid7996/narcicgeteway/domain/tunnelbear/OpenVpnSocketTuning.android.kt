package dev.valid7996.narcicgeteway.domain.tunnelbear

import android.os.ParcelFileDescriptor
import android.system.Os
import java.net.Socket

internal actual object OpenVpnSocketTuning {
    private const val IPPROTO_TCP = 6
    private const val TCP_WINDOW_CLAMP = 10

    actual fun clampReceiveWindow(socket: Socket, bytes: Int): Boolean = runCatching {
        ParcelFileDescriptor.fromSocket(socket).use { pfd ->
            Os.setsockoptInt(pfd.fileDescriptor, IPPROTO_TCP, TCP_WINDOW_CLAMP, bytes)
        }
        true
    }.getOrDefault(false)
}
