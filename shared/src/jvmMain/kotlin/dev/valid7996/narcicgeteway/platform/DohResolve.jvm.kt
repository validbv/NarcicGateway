package dev.valid7996.narcicgeteway.platform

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
    private val endpoints = listOf("1.1.1.1", "8.8.8.8", "1.0.0.1", "9.9.9.9")
    private const val TTL_MS = 10 * 60 * 1000L
    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    /** A-records for [host] via DoH; empty when every resolver failed. */
    fun resolve(host: String, timeoutMs: Int = 8_000): List<InetAddress> {
        val now = System.currentTimeMillis()
        cache[host]?.let { (at, addrs) -> if (now - at < TTL_MS && addrs.isNotEmpty()) return addrs }
        for (endpoint in endpoints) {
            val addrs = runCatching {
                val res = rawHttpExchange(
                    method = "GET",
                    url = "https://$endpoint/dns-query?name=$host&type=A",
                    headers = mapOf("Accept" to "application/dns-json"),
                    connectTimeoutMs = timeoutMs,
                    readTimeoutMs = timeoutMs,
                )
                if (res.code !in 200..299) return@runCatching emptyList()
                parseAnswers(host, res.body)
            }.getOrDefault(emptyList())
            if (addrs.isNotEmpty()) {
                cache[host] = now to addrs
                return addrs
            }
        }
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
