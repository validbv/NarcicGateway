package dev.valid7996.narcicgeteway.desktop.sys

import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object PortAllocator {
    private const val RANGE_START = 24_000
    private const val RANGE_END = 44_000
    private val cursor = AtomicInteger(RANGE_START + ((System.nanoTime() and 0xFFFL).toInt()))
    private val recentCooldowns = ConcurrentHashMap<Int, Long>()

    private val windowsExcludedRanges: List<IntRange> by lazy {
        if (HostOs.current != HostOs.WINDOWS) emptyList()
        else loadWindowsExcludedRanges()
    }

    private fun loadWindowsExcludedRanges(): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        for (proto in listOf("tcp", "udp")) {
            val out = runCatching {
                val p = ProcessBuilder("netsh", "interface", "ipv4", "show", "excludedportrange", "protocol=$proto")
                    .redirectErrorStream(true)
                    .start()
                val text = p.inputStream.bufferedReader().readText()
                p.waitFor(2, TimeUnit.SECONDS)
                text
            }.getOrNull().orEmpty()
            val regex = Regex("^\\s*(\\d+)\\s+(\\d+)\\b", RegexOption.MULTILINE)
            regex.findAll(out).forEach { m ->
                val start = m.groupValues[1].toIntOrNull()
                val end = m.groupValues[2].toIntOrNull()
                if (start != null && end != null && start <= end) {
                    ranges.add(start..end)
                }
            }
        }
        return ranges
    }

    private fun isExcluded(port: Int): Boolean =
        windowsExcludedRanges.any { port in it }

    fun isTcpPortFree(port: Int, host: String = "127.0.0.1"): Boolean {
        if (port !in 1..65535 || isExcluded(port)) return false
        val hosts = listOf(host, "0.0.0.0").distinct()
        return hosts.all { bindHost ->
            runCatching {
                ServerSocket().use { srv ->
                    srv.reuseAddress = false
                    srv.bind(InetSocketAddress(InetAddress.getByName(bindHost), port), 1)
                }
                true
            }.getOrDefault(false)
        }
    }

    fun isUdpPortFree(port: Int, host: String = "127.0.0.1"): Boolean {
        if (port !in 1..65535 || isExcluded(port)) return false
        val hosts = listOf(host, "0.0.0.0").distinct()
        return hosts.all { bindHost ->
            runCatching {
                DatagramSocket(null).use { sock ->
                    sock.reuseAddress = false
                    sock.bind(InetSocketAddress(InetAddress.getByName(bindHost), port))
                }
                true
            }.getOrDefault(false)
        }
    }

    fun allocateTcp(preferred: Int? = null, exclude: Set<Int> = emptySet(), host: String = "127.0.0.1"): Int {
        if (preferred != null && preferred > 1024 && preferred !in exclude && isTcpPortFree(preferred, host) && isUdpPortFree(preferred, host)) {
            recentCooldowns[preferred] = System.currentTimeMillis() + 5_000L
            return preferred
        }

        val now = System.currentTimeMillis()
        recentCooldowns.entries.removeIf { it.value < now }

        synchronized(this) {
            repeat(500) {
                val raw = cursor.getAndIncrement()
                val span = RANGE_END - RANGE_START
                val candidate = RANGE_START + (((raw - RANGE_START) % span + span) % span)
                if (candidate !in exclude && !recentCooldowns.containsKey(candidate) &&
                    isTcpPortFree(candidate, host) && isUdpPortFree(candidate, host)
                ) {
                    recentCooldowns[candidate] = now + 8_000L
                    return candidate
                }
            }
        }

        // Fallback to ephemeral port if safe range is exhausted
        repeat(64) {
            val candidate = runCatching {
                ServerSocket(0, 1, InetAddress.getByName(host)).use { it.localPort }
            }.getOrNull()
            if (candidate != null && candidate !in exclude && !isExcluded(candidate) && candidate > 1024) {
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
