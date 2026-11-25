package dev.valid7996.narcicgeteway.desktop.sys

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Queries OS network interface byte counters (download, upload) and normalizes per-session baselines.
 * Windows RAS/IKEv2 subinterfaces retain cumulative counters across connections on the same phonebook entry,
 * so each session records a baseline before dialing and resets automatically if the OS counter resets to zero.
 */
internal object InterfaceTrafficMonitor {
    fun queryRawInterfaceTotals(interfaceNames: List<String>): Pair<Long, Long>? = when (HostOs.current) {
        HostOs.WINDOWS -> queryWindowsSubinterfaces(interfaceNames)
        HostOs.LINUX -> queryLinuxNetDev(interfaceNames)
        HostOs.MACOS -> queryMacosNetstat(interfaceNames)
    }

    private fun queryWindowsSubinterfaces(interfaceNames: List<String>): Pair<Long, Long>? = runCatching {
        val proc = ProcessBuilder("netsh", "interface", "ipv4", "show", "subinterfaces")
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText()
        if (!proc.waitFor(3, TimeUnit.SECONDS) || proc.exitValue() != 0) return null
        parseWindowsSubinterfacesOutput(out, interfaceNames)
    }.getOrNull()

    private fun queryLinuxNetDev(interfaceNames: List<String>): Pair<Long, Long>? {
        val candidates = interfaceNames.ifEmpty { listOf("ppp0", "tun0") }
        for (name in candidates) {
            val base = File("/sys/class/net/$name/statistics")
            if (!base.isDirectory) continue
            val rx = File(base, "rx_bytes").takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: continue
            val tx = File(base, "tx_bytes").takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: continue
            return rx to tx
        }
        return null
    }

    private fun queryMacosNetstat(interfaceNames: List<String>): Pair<Long, Long>? = runCatching {
        val proc = ProcessBuilder("netstat", "-ibn")
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText()
        if (!proc.waitFor(3, TimeUnit.SECONDS) || proc.exitValue() != 0) return null
        parseMacosNetstatOutput(out, interfaceNames)
    }.getOrNull()

    private val winRowRegex = Regex("^\\s*\\d+\\s+\\d+\\s+(\\d+)\\s+(\\d+)\\s+(.+?)\\s*$")

    internal fun parseWindowsSubinterfacesOutput(output: String, interfaceNames: List<String>): Pair<Long, Long>? {
        if (output.isBlank() || interfaceNames.isEmpty()) return null
        for (line in output.lines()) {
            val match = winRowRegex.matchEntire(line) ?: continue
            val iface = match.groupValues[3].trim()
            if (interfaceNames.any { iface.equals(it, ignoreCase = true) }) {
                val bytesIn = match.groupValues[1].toLongOrNull() ?: continue
                val bytesOut = match.groupValues[2].toLongOrNull() ?: continue
                return bytesIn to bytesOut
            }
        }
        return null
    }

    internal fun parseMacosNetstatOutput(output: String, interfaceNames: List<String>): Pair<Long, Long>? {
        if (output.isBlank()) return null
        val targets = interfaceNames.ifEmpty { listOf("ipsec0", "utun0", "ppp0") }
        val lines = output.lines().filter { it.isNotBlank() }
        val header = lines.firstOrNull()?.trim()?.split(Regex("\\s+")) ?: return null
        val iBytesIdx = header.indexOfFirst { it.equals("Ibytes", ignoreCase = true) }
        val oBytesIdx = header.indexOfFirst { it.equals("Obytes", ignoreCase = true) }
        if (iBytesIdx < 0 || oBytesIdx < 0) return null

        for (line in lines.drop(1)) {
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size <= maxOf(iBytesIdx, oBytesIdx)) continue
            val name = cols[0].trimEnd('*')
            if (!targets.any { name.equals(it, ignoreCase = true) }) continue
            val ib = cols[iBytesIdx].toLongOrNull() ?: continue
            val ob = cols[oBytesIdx].toLongOrNull() ?: continue
            return ib to ob
        }
        return null
    }
}

internal class SessionTrafficTracker(private val interfaceNames: List<String>) {
    @Volatile
    private var baseDown: Long = 0L

    @Volatile
    private var baseUp: Long = 0L

    fun captureBaseline() {
        val raw = InterfaceTrafficMonitor.queryRawInterfaceTotals(interfaceNames)
        baseDown = raw?.first ?: 0L
        baseUp = raw?.second ?: 0L
    }

    fun querySessionTotals(): Pair<Long, Long>? {
        val raw = InterfaceTrafficMonitor.queryRawInterfaceTotals(interfaceNames) ?: return null
        return computeDelta(raw.first, raw.second)
    }

    internal fun computeDelta(rawDown: Long, rawUp: Long): Pair<Long, Long> {
        if (rawDown < baseDown || rawUp < baseUp) {
            baseDown = 0L
            baseUp = 0L
        }
        return (rawDown - baseDown).coerceAtLeast(0L) to (rawUp - baseUp).coerceAtLeast(0L)
    }
}
