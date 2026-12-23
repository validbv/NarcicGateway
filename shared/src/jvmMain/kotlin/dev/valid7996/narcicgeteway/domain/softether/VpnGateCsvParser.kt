package dev.valid7996.narcicgeteway.domain.softether

import java.util.Base64

/**
 * Parses the VPN Gate `*vpn_servers` CSV (`http://www.vpngate.net/api/iphone/`), using pure JVM
 * APIs so both Android and Desktop can parse live, cached, and bundled feeds identically.
 */
object VpnGateCsvParser {
    private const val EXPECTED_COLUMNS = 15
    private val RE_REMOTE = Regex("""^\s*remote\s+(\S+)\s+(\d+)""", RegexOption.MULTILINE)

    fun decodeOvpn(configBase64: String): String {
        val clean = configBase64.trim()
        if (clean.isEmpty()) return ""
        return runCatching {
            String(Base64.getMimeDecoder().decode(clean), Charsets.UTF_8)
        }.getOrElse { "" }
    }

    fun remoteOf(ovpn: String): Pair<String, Int>? =
        RE_REMOTE.find(ovpn)?.let { m ->
            val port = m.groupValues[2].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            m.groupValues[1] to port
        }

    fun parse(csv: String): List<VpnGateServer> {
        val out = ArrayList<VpnGateServer>()
        for (rawLine in csv.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) continue

            val p = line.split(',')
            if (p.size < EXPECTED_COLUMNS) continue

            val configBase64 = p[14].trim()
            if (configBase64.isEmpty()) continue

            val hostName = p[0].trim()
            if (hostName.isEmpty()) continue

            val ip = p[1].trim()
            val countryShort = p[6].trim().uppercase()
                .takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } } ?: "XX"

            val remote = remoteOf(decodeOvpn(configBase64))
            out.add(
                VpnGateServer(
                    hostName = hostName,
                    ip = ip,
                    score = p[2].trim().toLongOrNull() ?: 0L,
                    ping = p[3].trim().toIntOrNull() ?: -1,
                    speedBps = p[4].trim().toLongOrNull() ?: 0L,
                    countryLong = p[5].trim(),
                    countryShort = countryShort,
                    numSessions = p[7].trim().toIntOrNull() ?: 0,
                    uptimeMs = p[8].trim().toLongOrNull() ?: 0L,
                    totalUsers = p[9].trim().toLongOrNull() ?: 0L,
                    totalTraffic = p[10].trim().toLongOrNull() ?: 0L,
                    logType = p[11].trim(),
                    operator = p[12].trim(),
                    message = p[13].trim(),
                    configBase64 = configBase64,
                    remoteHost = remote?.first ?: ip,
                    remotePort = remote?.second ?: 0,
                ),
            )
        }
        return out
    }
}
