package dev.valid7996.narcicgeteway.domain.veepn

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.net.SocksUdpDnsRelay
import dev.valid7996.narcicgeteway.domain.net.VirtualDns
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * VeePN free-guest client, independently rewritten from the observed
 * protocol behavior (no code copied; the reference repo has no license).
 *
 * Control plane: guest launch -> free locations -> per-region HTTPS proxy
 * servers, rotating API domains, optional SOCKS bootstrap (Lantern).
 * Data plane: local SOCKS5 -> TLS to the VeePN proxy -> HTTP CONNECT with
 * Basic credentials. TCP only; UDP does not traverse an HTTPS proxy.
 * Tokens/credentials are never logged.
 */
object VeepnClient {
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
    private const val APP_VERSION = "5.0.2"
    private const val TOKEN_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val SERVERS_TTL_MS = 3L * 60 * 60 * 1000

    private val apiDomains = listOf(
        "antpeak.com", "hibchr.com", "hisball.com", "bitphox.com",
        "freloop.com", "tronlit.com", "tronyza.com",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lock = Any()

    @kotlin.concurrent.Volatile
    private var lastWorkingDomain: String? = null

    // Resolved proxy/API addresses, cached: resolving on every dial made
    // each real connection pay a poisoned system-DNS lookup plus a DoH
    // round trip before TLS even started, so pages timed out while the
    // ping probe (which had all day) still answered. The reference
    // client resolves its endpoints once and reuses them.
    private val resolveCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<String>>>()
    private const val RESOLVE_TTL_MS = 10L * 60 * 1000

    // ---- control plane ----------------------------------------------------

    fun syncLocations(socksPort: Int?): List<VeepnLocation> {
        val pool = Executors.newFixedThreadPool(2)
        val (optBody, extBody) = try {
            val optFuture = pool.submit(Callable {
                runCatching { apiRequest("GET", "/v3/location/optimal/", null, socksPort) }.getOrNull()
            })
            val extFuture = pool.submit(Callable {
                apiRequest("GET", "/v3/location/extension/", null, socksPort)
            })
            val ext = extFuture.get(45, TimeUnit.SECONDS)
            val opt = runCatching { optFuture.get(3, TimeUnit.SECONDS) }.getOrNull()
            opt to ext
        } finally {
            pool.shutdownNow()
        }

        val ordered = ArrayList<VeepnLocation>()
        var optimalRegion = ""
        if (!optBody.isNullOrBlank()) {
            runCatching {
                val obj = json.parseToJsonElement(optBody).jsonObject
                if ((obj["proxyType"]?.jsonPrimitive?.intOrNull ?: -1) == 0) {
                    val region = obj["region"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    if (region != null) {
                        optimalRegion = region
                        val country = obj["countryCode"]?.jsonPrimitive?.contentOrNull
                            ?.takeIf { it.length == 2 }?.uppercase()
                            ?: region.substringBefore('-').uppercase()
                        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                            ?: VeepnBuiltInServers.defaultLocations.firstOrNull { it.region == region }?.name
                            ?: region
                        ordered += VeepnLocation(region = region, name = name, countryCode = country)
                    }
                }
            }
        }

        val root = json.parseToJsonElement(extBody).jsonObject
        val locations = (root["locations"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val proxyType = obj["proxyType"]?.jsonPrimitive?.intOrNull ?: 0
            if (proxyType != 0) return@mapNotNull null // free tier only
            val region = obj["region"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val country = obj["countryCode"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.length == 2 }?.uppercase()
                ?: region.substringBefore('-').uppercase()
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: VeepnBuiltInServers.defaultLocations.firstOrNull { it.region == region }?.name
                ?: region
            VeepnLocation(region = region, name = name, countryCode = country)
        }
        ordered.addAll(locations)
        val merged = ordered.distinctBy { it.region }.toMutableList()
        if (merged.size < 2) {
            for (fallback in VeepnBuiltInServers.defaultLocations) {
                if (merged.none { it.region == fallback.region }) merged += fallback
            }
        }
        val result = merged.take(12)
        VeepnRuntime.update {
            it.copy(
                lastSyncedAt = System.currentTimeMillis(),
                optimalRegion = optimalRegion,
            )
        }
        return result
    }

    fun ensureServers(region: String, socksPort: Int?, forceRefresh: Boolean = false): List<VeepnServer> {
        // Never hold the lock across the network fetch: every SOCKS dial
        // used to queue behind one slow API race (3.7 s monitor
        // contention in the device log) and pages timed out in a row.
        val cached: List<VeepnServer>
        val fetchedAt: Long
        synchronized(lock) {
            val state = VeepnRuntime.state.value
            cached = state.serversByRegion[region].orEmpty()
            fetchedAt = state.serversFetchedAt[region] ?: 0L
        }
        if (!forceRefresh && cached.isNotEmpty() &&
            System.currentTimeMillis() - fetchedAt < SERVERS_TTL_MS
        ) {
            return cached
        }
        val fresh = runCatching { fetchServers(region, socksPort) }.getOrElse { error ->
            if (cached.isNotEmpty()) {
                LogBus.append("W/Veepn servers refresh failed for $region; using cache (${error.javaClass.simpleName})")
                return cached
            }
            throw error
        }
        if (fresh.isEmpty()) {
            if (cached.isNotEmpty()) return cached
            throw IllegalStateException("VeePN returned no free servers for $region")
        }
        synchronized(lock) {
            VeepnRuntime.update {
                it.copy(
                    serversByRegion = it.serversByRegion + (region to fresh),
                    serversFetchedAt = it.serversFetchedAt + (region to System.currentTimeMillis()),
                )
            }
        }
        return fresh
    }

    private fun fetchServers(region: String, socksPort: Int?): List<VeepnServer> {
        val payload = """{"protocol":"https","region":"$region","type":0}"""
        val body = apiRequest("POST", "/v3/server/list/", payload, socksPort)
        val array = json.parseToJsonElement(body) as? JsonArray ?: return emptyList()
        val servers = ArrayList<VeepnServer>()
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val username = obj["username"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val password = obj["password"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val port = obj["port"]?.jsonPrimitive?.intOrNull ?: 0
            if (username.isBlank() || password.isBlank() || port !in 1..65535) continue
            val addresses = (obj["addresses"] as? JsonArray).orEmpty()
                .mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { a -> a.isNotBlank() } }
            for (address in addresses) {
                servers += VeepnServer(address = address, port = port, username = username, password = password)
            }
        }
        return servers.distinctBy { "${it.address}:${it.port}" }.take(24)
    }

    private fun guestToken(socksPort: Int?, forceNew: Boolean = false): String {
        val state = VeepnRuntime.state.value
        if (!forceNew && state.token.isNotBlank() &&
            System.currentTimeMillis() - state.tokenFetchedAt < TOKEN_TTL_MS
        ) {
            return state.token
        }
        val udid = VeepnRuntime.udid()
        val payload = "{" +
            "\"udid\":\"$udid\",\"appVersion\":\"$APP_VERSION\",\"platform\":\"chrome\"," +
            "\"platformVersion\":\"$USER_AGENT\",\"timeZone\":\"UTC\",\"deviceName\":\"Chrome 130\"}"
        val body = rawApiRequest("POST", "/v3/launch/", payload, token = null, socksPort = socksPort)
        val token = json.parseToJsonElement(body).jsonObject["access"]
            ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("VeePN guest launch returned no token")
        VeepnRuntime.update {
            it.copy(token = token, tokenFetchedAt = System.currentTimeMillis())
        }
        LogBus.append("I/Veepn guest session ready")
        return token
    }

    private fun apiRequest(method: String, path: String, payload: String?, socksPort: Int?): String {
        var token = guestToken(socksPort)
        try {
            return rawApiRequest(method, path, payload, token, socksPort)
        } catch (e: VeepnAuthException) {
            token = guestToken(socksPort, forceNew = true)
            return rawApiRequest(method, path, payload, token, socksPort)
        }
    }

    private class VeepnAuthException : Exception("VeePN guest token rejected")

    private fun rawApiRequest(
        method: String,
        path: String,
        payload: String?,
        token: String?,
        socksPort: Int?,
    ): String {
        val domains = buildList {
            lastWorkingDomain?.let { add(it) }
            addAll(apiDomains.filter { it != lastWorkingDomain })
        }
        // Race every API domain like the reference client: on a filtered
        // network most of them hang, and trying them one by one (12 s each)
        // is what made guest sync look like a permanent Timeout.
        raceDomains(domains, method, path, payload, token, socksPort)?.let { return it }
        // Reserve domains published for the extension; validate strictly
        // because the guest token is sent to whatever answers.
        raceDomains(reserveDomains(socksPort), method, path, payload, token, socksPort)?.let { return it }
        throw IllegalStateException("VeePN API unreachable")
    }

    private fun raceDomains(
        domains: List<String>,
        method: String,
        path: String,
        payload: String?,
        token: String?,
        socksPort: Int?,
    ): String? {
        if (domains.isEmpty()) return null
        val pool = Executors.newFixedThreadPool(domains.size)
        try {
            val futures = domains.mapIndexed { index, domain ->
                pool.submit(Callable<Pair<String, String>> {
                    if (index > 0) Thread.sleep(350L * minOf(index, 6))
                    domain to httpRequest(domain, path, method, payload, token, socksPort)
                })
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(if (socksPort != null) 40 else 20)
            var authError: VeepnAuthException? = null
            val pending = futures.toMutableList()
            while (pending.isNotEmpty() && System.nanoTime() < deadline) {
                val done = pending.filter { it.isDone }
                if (done.isEmpty()) {
                    Thread.sleep(50)
                    continue
                }
                for (future in done) {
                    pending.remove(future)
                    try {
                        val (domain, text) = future.get()
                        lastWorkingDomain = domain
                        return text
                    } catch (e: Exception) {
                        val cause = e.cause ?: e
                        if (cause is VeepnAuthException) authError = cause
                    }
                }
            }
            // A real 401/403 from a domain that answered beats silence.
            if (authError != null) throw authError
            return null
        } finally {
            pool.shutdownNow()
        }
    }

    private fun reserveDomains(socksPort: Int?): List<String> {
        val sources = listOf(
            "s3-oregon-1.s3-us-west-2.amazonaws.com" to "/api.json",
            "proigor.com" to "/payload.json",
        )
        val found = LinkedHashSet<String>()
        for ((host, path) in sources) {
            runCatching {
                val text = httpRequest(host, path, "GET", null, token = null, socksPort = socksPort)
                val root = json.parseToJsonElement(text).jsonObject
                val free = (root["domains"] as? JsonObject)?.get("free") ?: root["free"]
                val values = when (free) {
                    is JsonArray -> free.mapNotNull { it.jsonPrimitive.contentOrNull }
                    else -> listOfNotNull(free?.jsonPrimitive?.contentOrNull)
                }
                for (value in values) {
                    val domain = value.removePrefix("https://").removePrefix("http://")
                        .substringBefore('/').substringBefore(':').trim().lowercase()
                    if (domain.matches(Regex("[a-z0-9.-]+\\.[a-z]{2,}")) && domain.length <= 80) {
                        found += domain
                    }
                }
            }
            if (found.isNotEmpty()) break
        }
        return found.take(10)
    }

    /**
     * One HTTPS request to [host] without trusting the system resolver:
     * the name is resolved with a public-IP filter and DNS-over-HTTPS
     * fallback, then we connect to the IP with SNI + certificate check
     * against the real host name. On Iranian networks the system DNS
     * answers these names with poisoned/private addresses, which is why
     * plain HttpURLConnection guest sync always timed out.
     */
    private fun httpRequest(
        host: String,
        path: String,
        method: String,
        payload: String?,
        token: String?,
        socksPort: Int?,
    ): String {
        val ips = resolveHost(host, socksPort)
        if (ips.isEmpty()) throw IllegalStateException("VeePN cannot resolve $host")
        var lastError: Exception? = null
        for (ip in ips.take(3)) {
            try {
                tlsSocket(ip, 443, host, socksPort, timeoutMs = 10_000).use { tls ->
                    val body = payload?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                    val head = buildString {
                        append("$method $path HTTP/1.1\r\n")
                        append("Host: $host\r\n")
                        append("Accept: application/json\r\n")
                        if (body.isNotEmpty()) {
                            append("Content-Type: application/json\r\n")
                            append("Content-Length: ${body.size}\r\n")
                        }
                        append("User-Agent: $USER_AGENT\r\n")
                        if (token != null) append("Authorization: Bearer $token\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    tls.outputStream.write(head.toByteArray(Charsets.US_ASCII))
                    if (body.isNotEmpty()) tls.outputStream.write(body)
                    tls.outputStream.flush()
                    val (headText, responseBody) = readHttpResponse(tls.inputStream)
                    val code = headText.lineSequence().firstOrNull()
                        ?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
                    if (code == 401 || code == 403) throw VeepnAuthException()
                    if (code == 429 || code >= 500) throw IllegalStateException("VeePN API HTTP $code")
                    if (code !in 200..299) throw IllegalStateException("VeePN API HTTP $code")
                    return String(responseBody, Charsets.UTF_8)
                }
            } catch (e: VeepnAuthException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("VeePN API unreachable")
    }

    private fun indexOfHeaderEnd(raw: ByteArray): Int {
        for (i in 0 until raw.size - 3) {
            if (raw[i] == '\r'.code.toByte() && raw[i + 1] == '\n'.code.toByte() &&
                raw[i + 2] == '\r'.code.toByte() && raw[i + 3] == '\n'.code.toByte()
            ) return i
        }
        return -1
    }

    private fun readHttpResponse(input: InputStream): Pair<String, ByteArray> {
        val buf = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        var headerEnd = -1
        while (buf.size() < 65_536) {
            val n = input.read(chunk)
            if (n < 0) break
            buf.write(chunk, 0, n)
            headerEnd = indexOfHeaderEnd(buf.toByteArray())
            if (headerEnd >= 0) break
        }
        if (headerEnd < 0) throw IllegalStateException("VeePN API empty answer")
        val initial = buf.toByteArray()
        val headText = String(initial, 0, headerEnd, Charsets.US_ASCII)
        val bodyStream = java.io.ByteArrayOutputStream()
        val already = initial.size - (headerEnd + 4)
        if (already > 0) bodyStream.write(initial, headerEnd + 4, already)

        val isChunked = headText.contains("transfer-encoding: chunked", ignoreCase = true)
        val contentLength = headText.lineSequence().firstNotNullOfOrNull { line ->
            val lower = line.lowercase()
            if (lower.startsWith("content-length:")) lower.substringAfter(':').trim().toIntOrNull() else null
        }

        if (contentLength != null && !isChunked) {
            while (bodyStream.size() < contentLength) {
                val want = minOf(chunk.size, contentLength - bodyStream.size())
                val n = input.read(chunk, 0, want)
                if (n < 0) break
                bodyStream.write(chunk, 0, n)
            }
            return headText to bodyStream.toByteArray()
        }

        if (isChunked) {
            while (bodyStream.size() < 2 * 1024 * 1024) {
                val current = bodyStream.toByteArray()
                if (current.size >= 5 &&
                    String(current, current.size - 5, 5, Charsets.US_ASCII) == "0\r\n\r\n"
                ) {
                    break
                }
                val n = input.read(chunk)
                if (n < 0) break
                bodyStream.write(chunk, 0, n)
            }
            return headText to decodeChunked(bodyStream.toByteArray())
        }

        while (bodyStream.size() < 2 * 1024 * 1024) {
            val n = input.read(chunk)
            if (n < 0) break
            bodyStream.write(chunk, 0, n)
        }
        return headText to bodyStream.toByteArray()
    }

    private fun decodeChunked(raw: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var pos = 0
        while (pos < raw.size) {
            var lineEnd = pos
            while (lineEnd < raw.size - 1 &&
                !(raw[lineEnd] == '\r'.code.toByte() && raw[lineEnd + 1] == '\n'.code.toByte())
            ) lineEnd++
            if (lineEnd >= raw.size - 1) break
            val size = String(raw, pos, lineEnd - pos, Charsets.US_ASCII)
                .substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size <= 0) break
            val start = lineEnd + 2
            val end = minOf(start + size, raw.size)
            out.write(raw, start, end - start)
            pos = end + 2
        }
        return out.toByteArray()
    }

    // ---- name resolution (system, public only, then DoH) ------------------

    private fun isPublicIp(ip: String): Boolean {
        val parts = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return ip.contains(':') && ip != "::1"
        val (a, b) = parts[0] to parts[1]
        return when {
            a == 0 || a == 10 || a == 127 -> false
            a == 172 && b in 16..31 -> false
            a == 192 && b == 168 -> false
            a == 169 && b == 254 -> false
            a == 100 && b in 64..127 -> false // CGNAT / poisoned answers
            a == 198 && (b == 18 || b == 19) -> false // fake-ip ranges
            a >= 224 -> false
            else -> true
        }
    }

    /** IPv4 first. IP literals pass through. With a bootstrap SOCKS only DoH is used. */
    fun resolveHost(host: String, socksPort: Int? = null, preferDoh: Boolean = false): List<String> {
        val clean = host.trim('[', ']')
        if (isIpLiteral(clean)) return listOf(clean)
        val cacheKey = if (preferDoh) "$clean|doh" else clean
        if (socksPort == null) {
            resolveCache[cacheKey]?.let { (at, ips) ->
                if (System.currentTimeMillis() - at < RESOLVE_TTL_MS && ips.isNotEmpty()) return ips
            }
        }
        var out: List<String> = emptyList()
        if (preferDoh && socksPort == null) {
            out = dohResolve(clean, socksPort = null)
            if (out.isEmpty()) out = dnsTcpResolve(clean)
            if (out.isEmpty()) {
                out = runCatching {
                    InetAddress.getAllByName(clean).mapNotNull { it.hostAddress }
                }.getOrDefault(emptyList()).filter { isPublicIp(it) }
            }
        } else {
            if (socksPort == null) {
                out = runCatching {
                    InetAddress.getAllByName(clean).mapNotNull { it.hostAddress }
                }.getOrDefault(emptyList()).filter { isPublicIp(it) }
            }
            if (out.isEmpty() && socksPort == null) out = dnsTcpResolve(clean)
            if (out.isEmpty()) out = dohResolve(clean, socksPort)
        }
        val result = out.distinct().sortedBy { it.contains(':') }
        if (socksPort == null && result.isNotEmpty()) {
            resolveCache[cacheKey] = System.currentTimeMillis() to result
        }
        return result
    }

    /** DNS-over-TCP to public resolvers (the reference MITM/VeePN resolver):
     *  works when system DNS is poisoned and DoH-over-HTTPS is filtered. */
    private fun dnsTcpResolve(name: String): List<String> {
        val query = java.io.ByteArrayOutputStream().apply {
            write(byteArrayOf(0x5A, 0x5B, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
            name.split('.').forEach { label ->
                write(label.length)
                write(label.toByteArray(Charsets.US_ASCII))
            }
            write(0)
            write(byteArrayOf(0, 1, 0, 1))
        }.toByteArray()
        for (resolver in listOf("1.1.1.1", "8.8.8.8", "9.9.9.9")) {
            val ips = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(resolver, 53), 3_000)
                    socket.soTimeout = 4_000
                    val out = socket.outputStream
                    out.write(byteArrayOf((query.size shr 8).toByte(), query.size.toByte()))
                    out.write(query)
                    out.flush()
                    val input = socket.inputStream
                    val lenBytes = ByteArray(2)
                    var read = 0
                    while (read < 2) {
                        val n = input.read(lenBytes, read, 2 - read)
                        if (n < 0) return@use emptyList<String>()
                        read += n
                    }
                    val length = ((lenBytes[0].toInt() and 0xFF) shl 8) or
                        (lenBytes[1].toInt() and 0xFF)
                    if (length !in 12..8192) return@use emptyList<String>()
                    val resp = ByteArray(length)
                    read = 0
                    while (read < length) {
                        val n = input.read(resp, read, length - read)
                        if (n < 0) return@use emptyList<String>()
                        read += n
                    }
                    parseDnsAnswers(resp)
                }
            }.getOrDefault(emptyList()).filter { isPublicIp(it) }
            if (ips.isNotEmpty()) return ips
        }
        return emptyList()
    }

    private fun parseDnsAnswers(resp: ByteArray): List<String> {
        fun u16(pos: Int): Int =
            ((resp[pos].toInt() and 0xFF) shl 8) or (resp[pos + 1].toInt() and 0xFF)
        fun skipName(start: Int): Int? {
            var pos = start
            repeat(128) {
                if (pos >= resp.size) return null
                val len = resp[pos].toInt() and 0xFF
                if (len and 0xC0 == 0xC0) return pos + 2
                if (len == 0) return pos + 1
                pos += 1 + len
            }
            return null
        }
        if (resp.size < 12) return emptyList()
        var pos = 12
        repeat(u16(4)) {
            pos = skipName(pos) ?: return emptyList()
            pos += 4
        }
        val out = ArrayList<String>()
        repeat(u16(6)) {
            pos = skipName(pos) ?: return out
            if (pos + 10 > resp.size) return out
            val type = u16(pos)
            val rdLength = u16(pos + 8)
            pos += 10
            if (type == 1 && rdLength == 4 && pos + 4 <= resp.size) {
                out += (0 until 4).joinToString(".") {
                    (resp[pos + it].toInt() and 0xFF).toString()
                }
            }
            pos += rdLength
        }
        return out
    }

    private fun dohResolve(name: String, socksPort: Int?): List<String> {
        val resolvers = listOf(
            Triple("1.1.1.1", "cloudflare-dns.com", "/dns-query"),
            Triple("8.8.8.8", "dns.google", "/resolve"),
        )
        val pool = Executors.newFixedThreadPool(resolvers.size)
        val completion = java.util.concurrent.ExecutorCompletionService<List<String>>(pool)
        try {
            val futures = resolvers.map { (ip, host, path) ->
                completion.submit(Callable<List<String>> {
                    runCatching {
                        tlsSocket(ip, 443, host, socksPort, timeoutMs = if (socksPort != null) 25_000 else 6_000).use { tls ->
                            val request = "GET $path?name=$name&type=A HTTP/1.1\r\n" +
                                "Host: $host\r\nAccept: application/dns-json\r\n" +
                                "User-Agent: NarcicGateway\r\nConnection: close\r\n\r\n"
                            tls.outputStream.write(request.toByteArray(Charsets.US_ASCII))
                            tls.outputStream.flush()
                            val (headText, body) = readHttpResponse(tls.inputStream)
                            val code = headText.lineSequence().firstOrNull()
                                ?.split(' ')?.getOrNull(1)?.toIntOrNull() ?: -1
                            if (code != 200) return@use emptyList()
                            val root = json.parseToJsonElement(String(body, Charsets.UTF_8)).jsonObject
                            (root["Answer"] as? JsonArray).orEmpty().mapNotNull { element ->
                                val obj = element as? JsonObject ?: return@mapNotNull null
                                if (obj["type"]?.jsonPrimitive?.intOrNull != 1) return@mapNotNull null
                                obj["data"]?.jsonPrimitive?.contentOrNull
                            }.filter { isPublicIp(it) }
                        }
                    }.getOrDefault(emptyList())
                })
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(if (socksPort != null) 30 else 8)
            repeat(futures.size) {
                val leftMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()).coerceAtLeast(1)
                val done = runCatching { completion.poll(leftMs, TimeUnit.MILLISECONDS) }.getOrNull() ?: return emptyList()
                val result = runCatching { done.get() }.getOrDefault(emptyList())
                if (result.isNotEmpty()) {
                    futures.forEach { if (it !== done) it.cancel(true) }
                    return result
                }
            }
            return emptyList()
        } finally {
            pool.shutdownNow()
        }
    }

    /** TLS to [ip]:[port] (optionally through the Lantern SOCKS bootstrap), SNI/cert name = [serverName]. */
    private fun tlsSocket(ip: String, port: Int, serverName: String, socksPort: Int?, timeoutMs: Int): SSLSocket {
        val plain = if (socksPort != null && socksPort in 1..65535) {
            socksConnect(socksPort, ip, port, timeoutMs)
        } else {
            Socket().apply {
                tcpNoDelay = true
                connect(InetSocketAddress(ip, port), timeoutMs)
                soTimeout = timeoutMs
            }
        }
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val tls = factory.createSocket(plain, serverName, port, true) as SSLSocket
        val params: SSLParameters = tls.sslParameters
        params.endpointIdentificationAlgorithm = "HTTPS"
        if (!isIpLiteral(serverName)) {
            params.serverNames = listOf(SNIHostName(serverName))
        }
        tls.sslParameters = params
        tls.soTimeout = timeoutMs
        tls.startHandshake()
        return tls
    }

    private fun socksConnect(socksPort: Int, ip: String, port: Int, timeoutMs: Int): Socket {
        val socket = Socket()
        socket.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)
        socket.soTimeout = timeoutMs
        val out = socket.outputStream
        val input = BufferedInputStream(socket.inputStream)
        out.write(byteArrayOf(5, 1, 0))
        out.flush()
        val greeting = ByteArray(2)
        if (input.read(greeting) != 2 || greeting[0].toInt() != 5 || greeting[1].toInt() != 0) {
            runCatching { socket.close() }
            throw IllegalStateException("bootstrap SOCKS refused")
        }
        val addressBytes = InetAddress.getByName(ip).address
        val request = ByteArray(4 + addressBytes.size + 2)
        request[0] = 5
        request[1] = 1
        request[2] = 0
        request[3] = if (addressBytes.size == 4) 1 else 4
        addressBytes.copyInto(request, 4)
        request[4 + addressBytes.size] = (port shr 8).toByte()
        request[5 + addressBytes.size] = port.toByte()
        out.write(request)
        out.flush()
        val head = ByteArray(4)
        var read = 0
        while (read < 4) {
            val n = input.read(head, read, 4 - read)
            if (n < 0) break
            read += n
        }
        if (read < 4 || head[1].toInt() != 0) {
            runCatching { socket.close() }
            throw IllegalStateException("bootstrap SOCKS connect failed")
        }
        val skip = when (head[3].toInt() and 0xFF) {
            1 -> 4 + 2
            4 -> 16 + 2
            3 -> (input.read() and 0xFF) + 2
            else -> 0
        }
        var skipped = 0
        while (skipped < skip) {
            val n = input.read(ByteArray(skip - skipped))
            if (n < 0) break
            skipped += n
        }
        return socket
    }

    // ---- data plane -------------------------------------------------------

    /** Open TLS to the proxy only (no CONNECT yet); used for the warm pool. */
    fun openTls(server: VeepnServer, timeoutMs: Int = 12_000): SSLSocket {
        // Resolve like the reference client: system DNS answers for the
        // proxy host names are poisoned on filtered networks, so fall back
        // to DoH and connect to the real IP with SNI = the server name.
        // The answer is cached, so this is paid once per server, not
        // once per connection.
        val ips = resolveHost(server.address)
        if (ips.isEmpty()) throw IllegalStateException("VeePN cannot resolve ${server.address}")
        var lastError: Exception? = null
        for (ip in ips.take(3)) {
            try {
                return tlsSocket(ip, server.port, server.address, socksPort = null, timeoutMs = timeoutMs)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw (lastError ?: IllegalStateException("VeePN proxy unreachable"))
    }

    /** TLS to the proxy + CONNECT; returns the open tunnel socket. */
    fun dial(server: VeepnServer, host: String, port: Int, timeoutMs: Int = 12_000): Socket =
        connectOn(openTls(server, timeoutMs), server, host, port, timeoutMs)

    /** CONNECT over an already-open (possibly warm) TLS stream. */
    fun connectOn(tls: SSLSocket, server: VeepnServer, host: String, port: Int, timeoutMs: Int = 12_000): Socket {
        tls.soTimeout = timeoutMs

        val target = if (host.contains(':') && !host.startsWith("[")) "[$host]:$port" else "$host:$port"
        val auth = Base64.getEncoder()
            .encodeToString("${server.username}:${server.password}".toByteArray(Charsets.UTF_8))
        val request = "CONNECT $target HTTP/1.1\r\n" +
            "Host: $target\r\n" +
            "Proxy-Authorization: Basic $auth\r\n" +
            "User-Agent: $USER_AGENT\r\n" +
            "Proxy-Connection: keep-alive\r\n\r\n"
        tls.outputStream.write(request.toByteArray(Charsets.US_ASCII))
        tls.outputStream.flush()
        val status = readHttpHead(tls.inputStream)
        if (status == -1) {
            // No HTTP answer at all (warm stream closed while idle, or the
            // proxy dropped us): transport failure, not a target refusal.
            // Classifying this as Target killed failover on build #156.
            runCatching { tls.close() }
            throw java.io.IOException("VeePN proxy closed without answering CONNECT")
        }
        if (status == 401 || status == 403 || status == 407 || status == 429) {
            runCatching { tls.close() }
            throw VeepnProxyAuthException(status)
        }
        if (status != 200) {
            runCatching { tls.close() }
            // The proxy answered and refused this destination: retrying
            // other servers or renewing credentials cannot change that.
            throw VeepnProxyTargetException(status)
        }
        tls.soTimeout = 0
        return tls
    }

    class VeepnProxyAuthException(val status: Int) : Exception("VeePN proxy auth HTTP $status")

    class VeepnProxyTargetException(val status: Int) :
        Exception("VeePN proxy refused target HTTP $status")

    private fun isIpLiteral(host: String): Boolean =
        host.matches(Regex("[0-9.]+")) || host.contains(':')

    /** Reads an HTTP response head byte-wise so tunnel bytes after it are preserved by the caller stream. */
    private fun readHttpHead(input: InputStream): Int {
        val head = StringBuilder()
        var matched = 0
        val terminator = "\r\n\r\n"
        while (head.length < 8192) {
            val b = input.read()
            if (b < 0) break
            head.append(b.toChar())
            matched = if (b.toChar() == terminator[matched]) matched + 1 else 0
            if (matched == terminator.length) break
        }
        val firstLine = head.lineSequence().firstOrNull().orEmpty()
        return firstLine.split(' ').getOrNull(1)?.toIntOrNull() ?: -1
    }

    /**
     * Real measured ping for a region: fastest full CONNECT + HTTP 204
     * round trip through a free server of that region. -1 when none works.
     */
    fun measureRegion(region: String, socksPort: Int? = null): Long =
        measureRegionBest(region, socksPort)?.second ?: -1L

    /** Fastest proven server + its ping, so the data plane starts on it. */
    fun measureRegionBest(region: String, socksPort: Int? = null): Pair<VeepnServer, Long>? {
        val ranked = rankRegionServers(region, socksPort)
        val first = ranked.firstOrNull() ?: return null
        return first.first to first.second
    }

    /**
     * All working servers of [region] sorted HTTPS-443-proven first, then
     * fastest RTT, using early-exit timing matching x-vpn: 16 s hard cap,
     * 1.2 s grace after the first server answers, 0.4 s after the tenth.
     */
    fun rankRegionServers(
        region: String,
        socksPort: Int? = null,
    ): List<Triple<VeepnServer, Long, Boolean>> {
        val servers = runCatching { ensureServers(region, socksPort) }.getOrNull()
            ?: return emptyList()
        val candidates = servers.take(16)
        if (candidates.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(16, candidates.size))
        val completion = java.util.concurrent.ExecutorCompletionService<Triple<VeepnServer, Long, Boolean>>(pool)
        try {
            val futures = candidates.map { server ->
                completion.submit(Callable {
                    val (ms, httpsOk) = probe(server)
                    Triple(server, ms, httpsOk)
                })
            }
            val now = System.nanoTime()
            val hard = now + TimeUnit.SECONDS.toNanos(16)
            var cut = hard
            val working = ArrayList<Triple<VeepnServer, Long, Boolean>>()
            var seen = 0
            while (seen < candidates.size) {
                val waitMs = TimeUnit.NANOSECONDS.toMillis(cut - System.nanoTime())
                if (waitMs <= 0) break
                val done = runCatching { completion.poll(waitMs, TimeUnit.MILLISECONDS) }.getOrNull()
                    ?: break
                seen++
                val item = runCatching { done.get() }.getOrNull()
                if (item != null && item.second > 0) {
                    working += item
                    val t = System.nanoTime()
                    if (cut == hard) {
                        cut = minOf(t + TimeUnit.MILLISECONDS.toNanos(1_200), hard)
                    }
                    if (working.size >= 10) {
                        cut = minOf(cut, t + TimeUnit.MILLISECONDS.toNanos(400))
                    }
                }
            }
            futures.forEach { it.cancel(true) }
            // Rank by real HTTPS (443) traffic first: build #156 ranked by
            // plain HTTP 80 only, then verify/real traffic on 443 failed.
            return working.sortedWith(
                compareByDescending<Triple<VeepnServer, Long, Boolean>> { it.third }
                    .thenBy { it.second },
            )
        } finally {
            pool.shutdownNow()
        }
    }

    /** Returns (ms, https443Proven). HTTPS first, plain HTTP as fallback. */
    private fun probe(server: VeepnServer): Pair<Long, Boolean> {
        val started = System.nanoTime()
        for (checkHost in listOf("cp.cloudflare.com", "connectivitycheck.gstatic.com")) {
            try {
                val ok = dial(server, checkHost, 443, timeoutMs = 8_000).use { socket ->
                    socket.soTimeout = 8_000
                    val context = javax.net.ssl.SSLContext.getDefault()
                    val tls = context.socketFactory
                        .createSocket(socket, checkHost, 443, true) as SSLSocket
                    val params = tls.sslParameters
                    params.serverNames = listOf(SNIHostName(checkHost))
                    params.endpointIdentificationAlgorithm = "HTTPS"
                    runCatching { params.applicationProtocols = arrayOf("http/1.1") }
                    tls.sslParameters = params
                    tls.soTimeout = 8_000
                    tls.startHandshake()
                    tls.outputStream.write(
                        "GET /generate_204 HTTP/1.1\r\nHost: $checkHost\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    tls.outputStream.flush()
                    readHttpHead(BufferedInputStream(tls.inputStream)) == 204
                }
                if (ok) return (System.nanoTime() - started) / 1_000_000 to true
            } catch (_: Exception) {
                // try the next check host / plain HTTP through the same server
            }
        }
        for (checkHost in listOf("cp.cloudflare.com", "connectivitycheck.gstatic.com")) {
            try {
                val ok = dial(server, checkHost, 80, timeoutMs = 8_000).use { socket ->
                    socket.soTimeout = 8_000
                    socket.outputStream.write(
                        "GET /generate_204 HTTP/1.1\r\nHost: $checkHost\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII),
                    )
                    socket.outputStream.flush()
                    readHttpHead(BufferedInputStream(socket.inputStream)) == 204
                }
                if (ok) return (System.nanoTime() - started) / 1_000_000 to false
            } catch (_: Exception) {
                // try the next check host through the same server
            }
        }
        return -1L to false
    }
}

/** Local SOCKS5 (CONNECT only) in front of the region's VeePN HTTPS proxies, with failover. */
class VeepnSocksServer(
    private val region: String,
    private val requestedPort: Int,
    initialServers: List<VeepnServer> = emptyList(),
) {
    // Snapshot taken at start (best proven server first). Dials never
    // touch the API or its lock; only a total failure renews once.
    @kotlin.concurrent.Volatile
    private var snapshot: List<VeepnServer> = initialServers
    private val dialLog = java.util.concurrent.atomic.AtomicInteger(0)
    private val lastDialReason = ThreadLocal<String>()

    /** Virtual DNS for the TUN: fake IPs stand for names, dialled by name. */
    val virtualDns = VirtualDns()
    @kotlin.concurrent.Volatile
    private var serverSocket: ServerSocket? = null

    @kotlin.concurrent.Volatile
    var port: Int = -1
        private set

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "veepn-socks").apply { isDaemon = true }
    }

    // Warm TLS streams to the current best server, waiting for a CONNECT:
    // one round trip per connection instead of resolve + TCP + TLS +
    // CONNECT (the reference client's pool). Without this every page
    // load paid the full handshake through a filtered network and
    // timed out even though the ping probe answered.
    private val idle = java.util.concurrent.ConcurrentLinkedQueue<Pair<Long, SSLSocket>>()
    private val idlePending = java.util.concurrent.atomic.AtomicInteger(0)
    @kotlin.concurrent.Volatile
    private var bestServer: VeepnServer? = null

    private fun refillIdle() {
        val server = bestServer ?: return
        val want = 4 - idle.size - idlePending.get()
        repeat(want.coerceAtLeast(0)) {
            idlePending.incrementAndGet()
            pool.execute {
                try {
                    val tls = VeepnClient.openTls(server, timeoutMs = 10_000)
                    if (isRunning && bestServer == server) {
                        idle.add(System.currentTimeMillis() to tls)
                    } else {
                        runCatching { tls.close() }
                    }
                } catch (_: Exception) {
                    // warm-up failure is fine; the real dial retries
                } finally {
                    idlePending.decrementAndGet()
                }
            }
        }
    }

    private fun takeIdle(server: VeepnServer): SSLSocket? {
        if (bestServer != server) return null
        while (true) {
            val entry = idle.poll() ?: return null
            val (at, tls) = entry
            if (System.currentTimeMillis() - at < 20_000 && !tls.isClosed) return tls
            runCatching { tls.close() }
        }
    }

    fun start(): Int {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), requestedPort))
        serverSocket = socket
        port = socket.localPort
        // Prime the warm pool so the first page does not pay full setup.
        pool.execute {
            if (snapshot.isEmpty()) {
                snapshot = runCatching { VeepnClient.ensureServers(region, socksPort = null) }
                    .getOrNull().orEmpty()
            }
            val first = snapshot.firstOrNull()
            if (first != null && bestServer == null) {
                bestServer = first
                refillIdle()
            }
        }
        pool.execute {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                pool.execute { handle(client) }
            }
        }
        return port
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        while (true) {
            val entry = idle.poll() ?: break
            runCatching { entry.second.close() }
        }
        pool.shutdownNow()
    }

    private fun handle(client: Socket) {
        // A cancelled staggered dial may have interrupted this pool
        // thread; a stale interrupt flag would kill the next poll/sleep.
        Thread.interrupted()
        var upstream: Socket? = null
        try {
            client.tcpNoDelay = true
            client.soTimeout = 15_000
            val input = BufferedInputStream(client.inputStream)
            val output = client.outputStream
            val greeting = ByteArray(2)
            if (!readFully(input, greeting) || greeting[0].toInt() != 5) return
            val methods = ByteArray(greeting[1].toInt() and 0xFF)
            if (!readFully(input, methods)) return
            output.write(byteArrayOf(5, 0))
            output.flush()

            val head = ByteArray(4)
            if (!readFully(input, head) || head[0].toInt() != 5) return
            val command = head[1].toInt() and 0xFF
            val addressType = head[3].toInt() and 0xFF
            val host: String = when (addressType) {
                1 -> {
                    val bytes = ByteArray(4)
                    if (!readFully(input, bytes)) return
                    bytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                }
                3 -> {
                    val length = input.read()
                    if (length <= 0) return
                    val bytes = ByteArray(length)
                    if (!readFully(input, bytes)) return
                    String(bytes, Charsets.UTF_8)
                }
                4 -> {
                    val bytes = ByteArray(16)
                    if (!readFully(input, bytes)) return
                    InetAddress.getByAddress(bytes).hostAddress ?: return
                }
                else -> {
                    reply(output, 8)
                    return
                }
            }
            val portBytes = ByteArray(2)
            if (!readFully(input, portBytes)) return
            val targetPort = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
            if (command == 3) {
                // UDP ASSOCIATE: only DNS (port 53) is answered, locally,
                // with fake IPs. Other UDP cannot traverse an HTTPS proxy.
                val relay = SocksUdpDnsRelay(virtualDns) { LogBus.append(it) }
                val udpPort = relay.bind()
                output.write(
                    byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, (udpPort shr 8).toByte(), udpPort.toByte()),
                )
                output.flush()
                Thread({ relay.serve() }, "veepn-udp-dns").apply { isDaemon = true }.start()
                try {
                    val drain = ByteArray(1024)
                    while (input.read(drain) >= 0) Unit
                } catch (_: Exception) {
                } finally {
                    relay.stop()
                }
                return
            }
            if (command != 1) {
                reply(output, 7)
                return
            }

            val dialHost = if (virtualDns.isFakeIp(host)) {
                virtualDns.domainFor(host) ?: run {
                    reply(output, 5)
                    return
                }
            } else {
                host
            }
            upstream = if (dialHost.lowercase().endsWith(".ir") || dialHost.lowercase() == "ir") {
                // .ir goes direct, like the reference client.
                runCatching {
                    Socket().apply {
                        tcpNoDelay = true
                        connect(InetSocketAddress(dialHost, targetPort), 10_000)
                        soTimeout = 0
                    }
                }.getOrNull()
            } else {
                dialWithFailover(dialHost, targetPort)
            }
            if (dialLog.incrementAndGet() <= 50) {
                LogBus.append(
                    if (upstream != null) "I/Veepn dial $dialHost:$targetPort ok"
                    else "W/Veepn dial $dialHost:$targetPort failed ${lastDialReason.get().orEmpty()}",
                )
            }
            if (upstream == null) {
                reply(output, 5)
                return
            }
            reply(output, 0)
            client.soTimeout = 0
            relay(client, input, output, upstream)
        } catch (e: Exception) {
            if (dialLog.get() <= 10) {
                LogBus.append("W/Veepn socks handle error: ${e.javaClass.simpleName}: ${e.message}")
            }
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private sealed interface DialOutcome {
        data class Ok(val server: VeepnServer, val socket: Socket) : DialOutcome
        data object Auth : DialOutcome
        data object Target : DialOutcome
        data object Server : DialOutcome
    }

    private fun dialOne(server: VeepnServer, host: String, port: Int): DialOutcome =
        try {
            val warm = takeIdle(server)
            val socket = if (warm != null) {
                try {
                    VeepnClient.connectOn(warm, server, host, port, timeoutMs = 10_000)
                } catch (e: VeepnClient.VeepnProxyAuthException) {
                    runCatching { warm.close() }
                    throw e
                } catch (e: Exception) {
                    // A warm stream can be stale in any way (closed idle,
                    // refused, reset): always retry once on a fresh TLS
                    // stream before classifying the failure.
                    runCatching { warm.close() }
                    VeepnClient.dial(server, host, port, timeoutMs = 10_000)
                }
            } else {
                VeepnClient.dial(server, host, port, timeoutMs = 10_000)
            }
            DialOutcome.Ok(server, socket)
        } catch (e: VeepnClient.VeepnProxyAuthException) {
            lastDialReason.set("auth HTTP ${e.status}")
            DialOutcome.Auth
        } catch (e: VeepnClient.VeepnProxyTargetException) {
            lastDialReason.set("target HTTP ${e.status}")
            DialOutcome.Target
        } catch (e: Exception) {
            lastDialReason.set("${e.javaClass.simpleName}: ${e.message}")
            DialOutcome.Server
        }

    /**
     * Reference dial behaviour: warm TLS to the current server first;
     * a target refusal fails immediately (no failover, no renewal);
     * an auth refusal renews credentials once; transport failures
     * stagger up to six servers with a 1.5 s head start, first wins.
     * Renewing after every failure turned dead DNS/fake-IP dials into
     * full API races and stalled all traffic (build #155).
     */
    private fun dialWithFailover(host: String, port: Int): Socket? {
        var servers = snapshot.ifEmpty {
            runCatching { VeepnClient.ensureServers(region, socksPort = null) }
                .getOrNull().orEmpty().also { snapshot = it }
        }
        bestServer?.let { best ->
            servers = listOf(best) + servers.filter { it != best }
        }
        if (servers.isEmpty()) return null

        // Warm/current server alone first.
        when (val first = dialOne(servers.first(), host, port)) {
            is DialOutcome.Ok -> return adopt(first)
            // One server refusing this target does not prove the others
            // will: fall through to the staggered failover list.
            DialOutcome.Target -> Unit
            DialOutcome.Auth -> return renewAndDial(host, port)
            DialOutcome.Server -> Unit
        }
        return when (val outcome = dialStaggered(servers.drop(1), host, port)) {
            is DialOutcome.Ok -> adopt(outcome)
            DialOutcome.Auth -> renewAndDial(host, port)
            else -> null
        }
    }

    private fun renewAndDial(host: String, port: Int): Socket? {
        val servers = runCatching {
            VeepnClient.ensureServers(region, socksPort = null, forceRefresh = true)
        }.getOrNull().orEmpty().also { if (it.isNotEmpty()) snapshot = it }
        if (servers.isEmpty()) return null
        bestServer = null
        while (true) {
            val entry = idle.poll() ?: break
            runCatching { entry.second.close() }
        }
        return when (val outcome = dialStaggered(servers, host, port)) {
            is DialOutcome.Ok -> adopt(outcome)
            else -> null
        }
    }

    private fun adopt(outcome: DialOutcome.Ok): Socket {
        if (bestServer != outcome.server) {
            bestServer = outcome.server
            while (true) {
                val entry = idle.poll() ?: break
                runCatching { entry.second.close() }
            }
        }
        refillIdle()
        return outcome.socket
    }

    private fun dialStaggered(servers: List<VeepnServer>, host: String, port: Int): DialOutcome {
        val candidates = servers.take(6)
        if (candidates.isEmpty()) return DialOutcome.Server
        val completion = java.util.concurrent.ExecutorCompletionService<DialOutcome>(pool)
        val futures = ArrayList<java.util.concurrent.Future<DialOutcome>>()
        var launched = 0
        fun launchNext() {
            if (launched >= candidates.size) return
            val server = candidates[launched++]
            futures += completion.submit(Callable { dialOne(server, host, port) })
        }
        launchNext()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        var finished = 0
        var sawAuth = false
        var sawTarget = false
        while (finished < candidates.size && System.nanoTime() < deadline) {
            val waitMs = if (launched < candidates.size) 1_500L else 5_000L
            val done = completion.poll(waitMs, TimeUnit.MILLISECONDS)
            if (done == null) {
                if (launched < candidates.size) launchNext() else break
                continue
            }
            finished++
            when (val outcome = runCatching { done.get() }.getOrNull()) {
                is DialOutcome.Ok -> {
                    futures.forEach { if (it !== done) it.cancel(true) }
                    pool.execute {
                        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
                        while (System.nanoTime() < until) {
                            val late = runCatching { completion.poll(500, TimeUnit.MILLISECONDS) }
                            .getOrNull() ?: continue
                            val lateOutcome = runCatching { late.get() }.getOrNull()
                            if (lateOutcome is DialOutcome.Ok) {
                                runCatching { lateOutcome.socket.close() }
                            }
                        }
                    }
                    return outcome
                }
                DialOutcome.Target -> sawTarget = true
                DialOutcome.Auth -> sawAuth = true
                else -> Unit
            }
            if (launched < candidates.size) launchNext()
        }
        futures.forEach { it.cancel(true) }
        return when {
            sawAuth -> DialOutcome.Auth
            sawTarget -> DialOutcome.Target
            else -> DialOutcome.Server
        }
    }

    private fun relay(client: Socket, clientInput: InputStream, clientOutput: OutputStream, upstream: Socket) {
        val upInput = BufferedInputStream(upstream.inputStream)
        val upOutput = upstream.outputStream
        val pump = Thread {
            runCatching {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = upInput.read(buffer)
                    if (read < 0) break
                    clientOutput.write(buffer, 0, read)
                    clientOutput.flush()
                }
            }
            runCatching { client.shutdownOutput() }
        }
        pump.isDaemon = true
        pump.start()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = clientInput.read(buffer)
            if (read < 0) break
            upOutput.write(buffer, 0, read)
            upOutput.flush()
        }
        runCatching { upstream.shutdownOutput() }
        pump.join(10_000)
    }

    private fun reply(output: OutputStream, code: Int) {
        output.write(byteArrayOf(5, code.toByte(), 0, 1, 127, 0, 0, 1, 0, 0))
        output.flush()
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val read = input.read(buffer, offset, buffer.size - offset)
            if (read < 0) return false
            offset += read
        }
        return true
    }
}
