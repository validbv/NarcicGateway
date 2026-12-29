package dev.valid7996.narcicgeteway.platform

import dev.valid7996.narcicgeteway.core.LogBus
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * DNS-over-HTTPS resolution by resolver IP, for hosts whose system-DNS
 * lookup fails or is poisoned on the local network (device-proven in Iran:
 * `Unable to resolve host "api.proton.me"` while a tunnel was up, because
 * Android's HttpURLConnection SOCKS path resolves locally first).
 *
 * The DoH endpoints are addressed by IP literal (their certificates carry
 * IP SANs, verified by the default TLS stack in [rawHttpExchange]), and
 * the returned addresses keep the original hostname via
 * [InetAddress.getByAddress], so callers still connect with the real
 * hostname as TLS SNI and hostname verification intact. No TLS
 * verification is weakened anywhere in this path.
 */
internal object DohResolve {
    // Hostname endpoints first when dialing through a tunnel SOCKS (the
    // proxy resolves them; cloudflare-dns.com is device-proven reachable
    // from Iran through Lantern), IP literals for direct cold-start.
    private val hostEndpoints = listOf("cloudflare-dns.com", "dns.google", "dns.quad9.net")
    private val ipEndpoints = listOf("1.1.1.1", "8.8.8.8", "1.0.0.1", "9.9.9.9", "8.8.4.4", "94.140.14.14")
    private const val TTL_MS = 10 * 60 * 1000L
    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    /**
     * A-records for [host] via DoH; empty when every resolver failed.
     * When [socksPorts] are given (active tunnel candidates), DoH queries
     * go through the tunnel first — direct DoH by IP returned nothing on
     * device in Iran — then direct by resolver IP. Every failure is
     * logged with its reason instead of a silent empty result.
     */
    fun resolve(
        host: String,
        timeoutMs: Int = 8_000,
        socksPorts: List<Int> = emptyList(),
    ): List<InetAddress> {
        val now = System.currentTimeMillis()
        cache[host]?.let { (at, addrs) -> if (now - at < TTL_MS && addrs.isNotEmpty()) return addrs }
        val routes = mutableListOf<Pair<String, Int?>>()
        for (port in socksPorts) {
            for (endpoint in hostEndpoints + ipEndpoints.take(2)) routes += endpoint to port
        }
        for (endpoint in ipEndpoints) routes += endpoint to null
        for ((endpoint, socksPort) in routes) {
            val via = if (socksPort != null) " via socks:$socksPort" else " direct"
            val addrs = runCatching {
                val url = "https://$endpoint/dns-query?name=$host&type=A"
                val headers = mapOf("Accept" to "application/dns-json")
                val res = if (socksPort != null) {
                    rawHttpViaSocks("GET", url, headers, null, socksPort, timeoutMs, timeoutMs)
                } else {
                    rawHttpExchange(
                        method = "GET",
                        url = url,
                        headers = headers,
                        connectTimeoutMs = timeoutMs,
                        readTimeoutMs = timeoutMs,
                    )
                }
                if (res.code !in 200..299) {
                    LogBus.append("W/DohResolve $host via $endpoint$via -> HTTP ${res.code}")
                    return@runCatching emptyList()
                }
                parseAnswers(host, res.body)
            }.onFailure { e ->
                LogBus.append(
                    "W/DohResolve $host via $endpoint$via failed: " +
                        "${e.javaClass.simpleName}: ${e.message}",
                )
            }.getOrDefault(emptyList())
            if (addrs.isNotEmpty()) {
                LogBus.append(
                    "I/DohResolve $host via $endpoint$via -> " +
                        addrs.joinToString(",") { it.hostAddress },
                )
                cache[host] = now to addrs
                return addrs
            }
        }
        LogBus.append("W/DohResolve $host: all ${routes.size} resolver routes failed")
        return emptyList()
    }

    /**
     * Extract IPv4 A answers from a dns-json body without a JSON parser
     * dependency cycle: `"Answer":[{"name":..,"type":1,"TTL":..,"data":"1.2.3.4"}]`.
     * Only type-1 answers with a strict dotted-quad are kept.
     */
    internal fun parseAnswers(host: String, body: String): List<InetAddress> {
        val answerStart = body.indexOf("\"Answer\"")
        if (answerStart < 0) return emptyList()
        val section = body.substring(answerStart)
        val out = LinkedHashMap<String, InetAddress>()
        val entry = Regex("""\{[^{}]*\}""")
        val typeRe = Regex(""""type"\s*:\s*(\d+)""")
        val dataRe = Regex(""""data"\s*:\s*"([^"]+)"""")
        for (m in entry.findAll(section)) {
            val obj = m.value
            if (typeRe.find(obj)?.groupValues?.get(1)?.toIntOrNull() != 1) continue
            val ip = dataRe.find(obj)?.groupValues?.get(1) ?: continue
            val bytes = parseIpv4(ip) ?: continue
            out[ip] = InetAddress.getByAddress(host, bytes)
        }
        return out.values.toList()
    }

    internal fun parseIpv4(ip: String): ByteArray? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0..3) {
            val v = parts[i].toIntOrNull() ?: return null
            if (v !in 0..255 || parts[i].length > 3) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }
}
