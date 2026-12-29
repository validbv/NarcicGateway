package dev.valid7996.narcicgeteway.platform

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import java.net.InetAddress
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * DNS-over-HTTPS resolution for hosts whose system-DNS lookup fails or is
 * poisoned on the local network (device-proven in Iran while a tunnel was
 * up, because Android's HttpURLConnection SOCKS path resolves locally
 * first).
 *
 * Wire format (RFC 8484) for every endpoint: `GET /dns-query?dns=<base64url>`
 * with `Accept: application/dns-message`. The previous dns-json query
 * (`?name=..&type=A`) only exists on Cloudflare's endpoint: Google answers
 * it on `/dns-query` with HTTP 400 (its JSON API lives on `/resolve`), and
 * Quad9 answers HTTP/1.1 with 505 because it requires HTTP/2 (RFC 8484
 * section 5.2) — this raw client speaks HTTP/1.1 only, so Quad9 is not
 * listed at all. All endpoints below were verified to answer the wire
 * format over HTTP/1.1 (2026-12-29).
 *
 * Endpoints are IP literals first, dialled through the tunnel as IP
 * literals too, so no proxy-side DNS is involved anywhere; their
 * certificates carry IP SANs and are verified by the platform trust store
 * (strictTls), with the resolver hostname sent as SNI. Returned addresses
 * keep the original hostname via [InetAddress.getByAddress], so callers
 * still connect with the real hostname as TLS SNI and hostname
 * verification intact. No TLS verification is weakened anywhere here.
 */
internal object DohResolve {
    private data class Endpoint(val dialHost: String, val sni: String?)

    private data class Route(val endpoint: Endpoint, val socksPort: Int?, val connect: Boolean)

    // Cloudflare, Google, AdGuard — all answer RFC 8484 wire queries over
    // HTTP/1.1 at these IP literals (certificates carry the IP SANs).
    private val ipEndpoints = listOf(
        Endpoint("1.1.1.1", "cloudflare-dns.com"),
        Endpoint("8.8.8.8", "dns.google"),
        Endpoint("1.0.0.1", "cloudflare-dns.com"),
        Endpoint("8.8.4.4", "dns.google"),
        Endpoint("94.140.14.14", null),
    )

    // Hostname fallback through the tunnel only (the proxy resolves it;
    // cloudflare-dns.com is device-proven reachable from Iran via Lantern)
    // in case IP-literal dialling is ever routed to a dead outbound.
    private val hostEndpoint = Endpoint("cloudflare-dns.com", null)

    private const val TTL_MS = 10 * 60 * 1000L
    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val random = SecureRandom()

    /**
     * A-records for [host] via DoH; empty when every resolver failed.
     * When [socksPorts] are given (known bootstrap/active tunnel ports,
     * at most the first two are used), DoH queries go through the tunnel
     * first — direct DoH by IP returned nothing on device in Iran — then
     * direct by resolver IP. Every failure is logged with its reason
     * instead of a silent empty result.
     */
    fun resolve(
        host: String,
        timeoutMs: Int = 8_000,
        socksPorts: List<Int> = emptyList(),
    ): List<InetAddress> {
        val now = System.currentTimeMillis()
        cache[host]?.let { (at, addrs) -> if (now - at < TTL_MS && addrs.isNotEmpty()) return addrs }
        val txid = random.nextInt(0x10000)
        val query = buildDnsQuery(host, txid)
            ?: run {
                LogBus.append("W/DohResolve $host: not a valid DNS name")
                return emptyList()
            }
        val encoded = base64Url(query)
        val headers = mapOf("Accept" to "application/dns-message")
        val tunnelPorts = socksPorts.distinct().take(2)
        val tunnelTimeoutMs = minOf(timeoutMs, 4_000)
        val directTimeoutMs = minOf(timeoutMs, 5_000)

        // Route plan, bounded on purpose: the old plan multiplied every
        // candidate port by five endpoints (50+ attempts at 8 s each).
        // Endpoint-outer so a dead first port does not burn every resolver.
        val routes = mutableListOf<Route>()
        for (endpoint in ipEndpoints.take(3) + hostEndpoint) {
            for (port in tunnelPorts) {
                // Lantern's inbound is mixed SOCKS/HTTP: CONNECT first,
                // it is the path the core's own HTTP proxying uses.
                if (port == LocalPorts.LANTERN_SOCKS) routes += Route(endpoint, port, connect = true)
                routes += Route(endpoint, port, connect = false)
            }
        }
        for (endpoint in ipEndpoints) routes += Route(endpoint, null, connect = false)

        for (route in routes) {
            val endpoint = route.endpoint
            val via = when {
                route.socksPort == null -> " direct"
                route.connect -> " via connect:${route.socksPort}"
                else -> " via socks:${route.socksPort}"
            }
            val addrs = runCatching {
                val url = "https://${endpoint.dialHost}/dns-query?dns=$encoded"
                val res = when {
                    route.socksPort != null && route.connect -> rawHttpViaHttpConnect(
                        method = "GET",
                        url = url,
                        headers = headers,
                        body = null,
                        proxyPort = route.socksPort,
                        connectTimeoutMs = tunnelTimeoutMs,
                        readTimeoutMs = tunnelTimeoutMs,
                        redirects = 0,
                        strictTls = true,
                        handshakeTimeoutMs = tunnelTimeoutMs,
                        tlsServerName = endpoint.sni,
                    )
                    route.socksPort != null -> rawHttpViaSocks(
                        method = "GET",
                        url = url,
                        headers = headers,
                        body = null,
                        socksPort = route.socksPort,
                        connectTimeoutMs = tunnelTimeoutMs,
                        readTimeoutMs = tunnelTimeoutMs,
                        redirects = 0,
                        strictTls = true,
                        handshakeTimeoutMs = tunnelTimeoutMs,
                        tlsServerName = endpoint.sni,
                    )
                    else -> rawHttpExchange(
                        method = "GET",
                        url = url,
                        headers = headers,
                        connectTimeoutMs = directTimeoutMs,
                        readTimeoutMs = directTimeoutMs,
                        redirects = 0,
                        strictTls = true,
                        tlsServerName = endpoint.sni,
                        handshakeTimeoutMs = directTimeoutMs,
                    )
                }
                if (res.code !in 200..299) {
                    LogBus.append("W/DohResolve $host via ${endpoint.dialHost}$via -> HTTP ${res.code}")
                    return@runCatching emptyList()
                }
                // Binary body: rawBytes, never the String decode.
                parseWireAnswers(host, res.rawBytes, txid)
            }.onFailure { e ->
                LogBus.append(
                    "W/DohResolve $host via ${endpoint.dialHost}$via failed: " +
                        "${e.javaClass.simpleName}: ${e.message}",
                )
            }.getOrDefault(emptyList())
            if (addrs.isNotEmpty()) {
                LogBus.append(
                    "I/DohResolve $host via ${endpoint.dialHost}$via -> " +
                        addrs.joinToString(",") { it.hostAddress },
                )
                cache[host] = now to addrs
                return addrs
            }
        }
        LogBus.append("W/DohResolve $host: all ${routes.size} resolver routes failed")
        return emptyList()
    }

    /** base64url without padding (java.util.Base64 needs Android API 26; minSdk is 24). */
    internal fun base64Url(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i + 3 <= data.size) {
            val n = ((data[i].toInt() and 0xff) shl 16) or
                ((data[i + 1].toInt() and 0xff) shl 8) or (data[i + 2].toInt() and 0xff)
            out.append(alphabet[n shr 18]).append(alphabet[(n shr 12) and 63])
                .append(alphabet[(n shr 6) and 63]).append(alphabet[n and 63])
            i += 3
        }
        when (data.size - i) {
            1 -> {
                val n = (data[i].toInt() and 0xff) shl 16
                out.append(alphabet[n shr 18]).append(alphabet[(n shr 12) and 63])
            }
            2 -> {
                val n = ((data[i].toInt() and 0xff) shl 16) or ((data[i + 1].toInt() and 0xff) shl 8)
                out.append(alphabet[n shr 18]).append(alphabet[(n shr 12) and 63])
                    .append(alphabet[(n shr 6) and 63])
            }
        }
        return out.toString()
    }

    /** RFC 8484 query: one A/IN question, recursion desired. */
    internal fun buildDnsQuery(host: String, txid: Int): ByteArray? {
        val labels = host.trim().trimEnd('.').split('.')
        if (labels.isEmpty() || labels.any { it.isEmpty() || it.length > 63 }) return null
        if (labels.sumOf { it.length + 1 } > 254) return null
        val out = ArrayList<Byte>(64)
        fun u16(v: Int) {
            out.add((v shr 8).toByte())
            out.add(v.toByte())
        }
        u16(txid and 0xffff)
        u16(0x0100) // RD
        u16(1) // QDCOUNT
        u16(0)
        u16(0)
        u16(0)
        for (label in labels) {
            val bytes = label.encodeToByteArray()
            if (bytes.size > 63) return null
            out.add(bytes.size.toByte())
            bytes.forEach { out.add(it) }
        }
        out.add(0)
        u16(1) // A
        u16(1) // IN
        return ByteArray(out.size) { out[it] }
    }

    /**
     * Extract IPv4 A answers from an RFC 8484 response. Validates the
     * transaction id, QR bit and RCODE; name skipping bounds compression
     * pointers so a hostile/broken resolver cannot loop the parser.
     * NXDOMAIN (RCODE 3) yields an empty list — that is an answer, not a
     * transport failure, and it is exactly what the old guest host
     * `api.proton.me` returns in public DNS.
     */
    internal fun parseWireAnswers(host: String, data: ByteArray, txid: Int): List<InetAddress> {
        if (data.size < 12) return emptyList()
        fun u16(at: Int): Int = ((data[at].toInt() and 0xff) shl 8) or (data[at + 1].toInt() and 0xff)
        if (u16(0) != (txid and 0xffff)) return emptyList()
        val flags = u16(2)
        if (flags and 0x8000 == 0) return emptyList() // not a response
        if (flags and 0x000f != 0) return emptyList() // NXDOMAIN / SERVFAIL / ...
        val qdCount = u16(4)
        val anCount = u16(6)
        var offset = 12
        fun skipName(at: Int): Int? {
            var pos = at
            while (true) {
                if (pos >= data.size) return null
                val len = data[pos].toInt() and 0xff
                when {
                    len == 0 -> return pos + 1
                    // Compression pointer: the name ends after these
                    // two bytes in the original stream; the target is
                    // never followed, so pointer loops cannot occur.
                    len and 0xc0 == 0xc0 -> return if (pos + 1 < data.size) pos + 2 else null
                    len and 0xc0 != 0 -> return null
                    else -> pos += 1 + len
                }
            }
        }
        repeat(qdCount) {
            offset = skipName(offset)?.plus(4) ?: return emptyList()
            if (offset > data.size) return emptyList()
        }
        val out = LinkedHashMap<String, InetAddress>()
        repeat(anCount) {
            offset = skipName(offset) ?: return out.values.toList()
            if (offset + 10 > data.size) return out.values.toList()
            val type = u16(offset)
            val rdLength = u16(offset + 8)
            offset += 10
            if (offset + rdLength > data.size) return out.values.toList()
            if (type == 1 && rdLength == 4) {
                val bytes = data.copyOfRange(offset, offset + 4)
                val ip = bytes.joinToString(".") { (it.toInt() and 0xff).toString() }
                out[ip] = InetAddress.getByAddress(host, bytes)
            }
            offset += rdLength
        }
        return out.values.toList()
    }

    /**
     * Extract IPv4 A answers from a dns-json body (kept for the JSON
     * endpoints and existing tests): `"Answer":[{"name":..,"type":1,..}]`.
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

    internal fun parseIpv4(ip: String): ByteArray? = parseIpv4Literal(ip)
}
