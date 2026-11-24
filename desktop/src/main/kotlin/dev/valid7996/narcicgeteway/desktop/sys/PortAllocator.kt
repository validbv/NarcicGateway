package dev.valid7996.narcicgeteway.desktop.sys

import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket

object PortAllocator {
    fun isTcpPortFree(port: Int, host: String = "127.0.0.1"): Boolean {
        if (port !in 1..65535) return false
        return runCatching {
            ServerSocket(port, 1, InetAddress.getByName(host)).use { it.reuseAddress = true }
            true
        }.getOrDefault(false)
    }

    fun isUdpPortFree(port: Int, host: String = "127.0.0.1"): Boolean {
        if (port !in 1..65535) return false
        return runCatching {
            DatagramSocket(port, InetAddress.getByName(host)).use { it.reuseAddress = true }
            true
        }.getOrDefault(false)
    }

    fun allocateTcp(preferred: Int? = null, exclude: Set<Int> = emptySet(), host: String = "127.0.0.1"): Int {
        if (preferred != null && preferred !in exclude && isTcpPortFree(preferred, host)) {
            return preferred
        }
        repeat(64) {
            val candidate = runCatching {
                ServerSocket(0, 1, InetAddress.getByName(host)).use { it.localPort }
            }.getOrNull()
            if (candidate != null && candidate !in exclude && candidate > 1024) {
                return candidate
            }
        }
        error("Unable to allocate free local TCP port")
    }

    fun allocateMixedPair(
        preferredSocks: Int,
        preferredHttp: Int,
        exclude: Set<Int> = emptySet(),
    ): Pair<Int, Int> {
        val socks = allocateTcp(preferredSocks, exclude)
        val http = allocateTcp(preferredHttp, exclude + socks)
        return socks to http
    }
}
