package dev.valid7996.narcicgeteway.core

import android.os.Build
import java.io.File

/**
 * App-layer replacement for libv2ray's runtimeReport/cryptoAcceleration.
 * The separated core is a process, so the report is built from process
 * state, metrics memstats (through the authenticated metrics SOCKS) and
 * CPU features instead of
 * Go runtime internals inside the app process.
 */
internal object XrayRuntimeReport {
    data class Snapshot(
        val name: String,
        val running: Boolean,
        val pid: Int?,
        val startedAtMs: Long?,
        val version: String?,
        val metricsSocksPort: Int?,
        val socksPort: Int?,
        val lastError: String?,
        val sysStatsJson: String?,
        val logTail: List<String>,
    )

    fun report(snapshot: Snapshot, limit: Int = 12): String {
        val lines = mutableListOf<String>()
        lines += "xray-process name=${snapshot.name} running=${snapshot.running}" +
            (snapshot.pid?.let { " pid=$it" } ?: "") +
            (snapshot.startedAtMs?.let { " uptimeMs=${(System.currentTimeMillis() - it).coerceAtLeast(0)}" } ?: "")
        snapshot.version?.takeIf { it.isNotBlank() }?.let { lines += "version=$it" }
        lines += "metricsSocks=${snapshot.metricsSocksPort?.let { "127.0.0.1:$it" } ?: "none"} " +
            "socks=${snapshot.socksPort?.let { "127.0.0.1:$it" } ?: "none"}"
        lines += "abi=${Build.SUPPORTED_ABIS.joinToString(",")}"
        lines += "crypto=${cryptoAcceleration()}"
        snapshot.sysStatsJson?.takeIf { it.isNotBlank() }?.let { lines += "sysStats=$it" }
        snapshot.lastError?.takeIf { it.isNotBlank() }?.let { lines += "lastError=$it" }
        if (snapshot.logTail.isNotEmpty()) {
            lines += "logTail:"
            lines += snapshot.logTail.map { "  $it" }
        }
        return lines.take(limit.coerceAtLeast(1)).joinToString("\n")
    }

    fun cryptoAcceleration(): String {
        val features = cpuFeatures()
        val accelerated = listOf(
            "aes", "sha1", "sha2", "sha3", "sha512", "pmull", "crc32",
            "asimddp", "sve", "sve2", "avx", "avx2", "avx512f", "aes_ni",
        ).filter { it in features }
        return if (accelerated.isEmpty()) {
            "cpu=${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()} features=unknown"
        } else {
            "cpu=${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()} accelerated=${accelerated.joinToString(",")}"
        }
    }

    private fun cpuFeatures(): Set<String> {
        val text = runCatching { File("/proc/cpuinfo").readText() }.getOrDefault("")
        val features = linkedSetOf<String>()
        for (line in text.lineSequence()) {
            val lower = line.lowercase()
            if (lower.startsWith("features") || lower.startsWith("flags") || lower.startsWith("cpu features")) {
                lower.substringAfter(':')
                    .split(Regex("\\s+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { features += it }
            }
        }
        return features
    }

    /** Compact memstats subset of a metrics /debug/vars payload. */
    fun sysStatsFromMetricsJson(metricsJson: String): String? {
        val memstats = Regex("\"memstats\"\\s*:\\s*(\\{[^}]*\\})")
            .find(metricsJson)?.groupValues?.get(1) ?: return null
        val fields = listOf("Alloc", "Sys", "NumGC", "PauseTotalNs")
        val picked = fields.mapNotNull { field ->
            Regex("\"$field\"\\s*:\\s*([0-9]+)").find(memstats)
                ?.let { "$field=${it.groupValues[1]}" }
        }
        return picked.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}
