package dev.valid7996.narcicgeteway.domain.veepn

import dev.valid7996.narcicgeteway.core.LogBus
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
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.Base64
import java.util.concurrent.Executors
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

    // ---- control plane ----------------------------------------------------

    fun syncLocations(socksPort: Int?): List<VeepnLocation> {
        val body = apiRequest("GET", "/v3/location/extension/", null, socksPort)
        val root = json.parseToJsonElement(body).jsonObject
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
        }.distinctBy { it.region }
        val result = if (locations.size >= 2) locations else VeepnBuiltInServers.defaultLocations
        VeepnRuntime.update { it.copy(lastSyncedAt = System.currentTimeMillis()) }
        return result
    }

    fun ensureServers(region: String, socksPort: Int?, forceRefresh: Boolean = false): List<VeepnServer> {
        synchronized(lock) {
            val state = VeepnRuntime.state.value
            val cached = state.serversByRegion[region].orEmpty()
            val fetchedAt = state.serversFetchedAt[region] ?: 0L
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
            VeepnRuntime.update {
                it.copy(
                    serversByRegion = it.serversByRegion + (region to fresh),
                    serversFetchedAt = it.serversFetchedAt + (region to System.currentTimeMillis()),
                )
            }
            return fresh
        }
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
        var lastError: Exception? = null
        for (domain in domains) {
            try {
                val text = httpRequest("https://$domain$path", method, payload, token, socksPort)
                lastWorkingDomain = domain
                return text
            } catch (e: VeepnAuthException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        // Reserve domains published for the extension; validate strictly
        // because the guest token is sent to whatever answers.
        for (domain in reserveDomains(socksPort)) {
            try {
                val text = httpRequest("https://$domain$path", method, payload, token, socksPort)
                lastWorkingDomain = domain
                return text
            } catch (e: VeepnAuthException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("VeePN API unreachable")
    }

    private fun reserveDomains(socksPort: Int?): List<String> {
        val sources = listOf(
            "https://s3-oregon-1.s3-us-west-2.amazonaws.com/api.json",
            "https://proigor.com/payload.json",
        )
        val found = LinkedHashSet<String>()
        for (source in sources) {
            runCatching {
                val text = httpRequest(source, "GET", null, token = null, socksPort = socksPort)
                val root = json.parseToJsonElement(text).jsonObject
                val free = (root["domains"] as? JsonObject)?.get("free") ?: root["free"]
                val values = when (free) {
                    is JsonArray -> free.mapNotNull { it.jsonPrimitive.contentOrNull }
                    else -> listOfNotNull(free?.jsonPrimitive?.contentOrNull)
                }
                for (value in values) {
                    val host = value.removePrefix("https://").removePrefix("http://")
                        .substringBefore('/').substringBefore(':').trim().lowercase()
                    if (host.matches(Regex("[a-z0-9.-]+\\.[a-z]{2,}")) && host.length <= 80) {
                        found += host
                    }
                }
            }
            if (found.isNotEmpty()) break
        }
        return found.take(10)
    }

    private fun httpRequest(
        urlText: String,
        method: String,
        payload: String?,
        token: String?,
        socksPort: Int?,
    ): String {
        val proxy = if (socksPort != null && socksPort in 1..65535) {
            Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort))
        } else {
            Proxy.NO_PROXY
        }
        val connection = URL(urlText).openConnection(proxy) as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 12_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", USER_AGENT)
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (payload != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            if (code == 401 || code == 403) throw VeepnAuthException()
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("VeePN API HTTP $code")
            return text
        } finally {
            connection.disconnect()
        }
    }

    // ---- data plane -------------------------------------------------------

    /** TLS to the proxy + CONNECT; returns the open tunnel socket. */
    fun dial(server: VeepnServer, host: String, port: Int, timeoutMs: Int = 12_000): Socket {
        val plain = Socket()
        plain.connect(InetSocketAddress(server.address, server.port), timeoutMs)
        plain.soTimeout = timeoutMs
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val tls = factory.createSocket(plain, server.address, server.port, true) as SSLSocket
        val params: SSLParameters = tls.sslParameters
        params.endpointIdentificationAlgorithm = "HTTPS"
        if (!isIpLiteral(server.address)) {
            params.serverNames = listOf(SNIHostName(server.address))
        }
        tls.sslParameters = params
        tls.soTimeout = timeoutMs
        tls.startHandshake()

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
        if (status == 401 || status == 403 || status == 407 || status == 429) {
            runCatching { tls.close() }
            throw VeepnProxyAuthException(status)
        }
        if (status != 200) {
            runCatching { tls.close() }
            throw IllegalStateException("VeePN proxy CONNECT HTTP $status")
        }
        tls.soTimeout = 0
        return tls
    }

    class VeepnProxyAuthException(val status: Int) : Exception("VeePN proxy auth HTTP $status")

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
    fun measureRegion(region: String, socksPort: Int? = null): Long {
        val servers = runCatching { ensureServers(region, socksPort) }.getOrNull()
            ?: return -1L
        val pool = Executors.newFixedThreadPool(minOf(4, servers.size.coerceAtLeast(1)))
        try {
            val futures = servers.take(8).map { server ->
                pool.submit<Long> { probe(server) }
            }
            val results = futures.mapNotNull { future ->
                runCatching { future.get() }.getOrNull()?.takeIf { it > 0 }
            }
            return results.minOrNull() ?: -1L
        } finally {
            pool.shutdownNow()
        }
    }

    private fun probe(server: VeepnServer): Long {
        val started = System.nanoTime()
        return try {
            dial(server, "cp.cloudflare.com", 80, timeoutMs = 10_000).use { socket ->
                socket.soTimeout = 10_000
                socket.outputStream.write(
                    "GET /generate_204 HTTP/1.1\r\nHost: cp.cloudflare.com\r\nConnection: close\r\n\r\n"
                        .toByteArray(Charsets.US_ASCII),
                )
                socket.outputStream.flush()
                val status = readHttpHead(BufferedInputStream(socket.inputStream))
                if (status == 204) (System.nanoTime() - started) / 1_000_000 else -1L
            }
        } catch (_: Exception) {
            -1L
        }
    }
}

/** Local SOCKS5 (CONNECT only) in front of the region's VeePN HTTPS proxies, with failover. */
class VeepnSocksServer(
    private val region: String,
    private val requestedPort: Int,
) {
    @kotlin.concurrent.Volatile
    private var serverSocket: ServerSocket? = null

    @kotlin.concurrent.Volatile
    var port: Int = -1
        private set

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "veepn-socks").apply { isDaemon = true }
    }

    fun start(): Int {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), requestedPort))
        serverSocket = socket
        port = socket.localPort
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
        pool.shutdownNow()
    }

    private fun handle(client: Socket) {
        var upstream: Socket? = null
        try {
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
            if (command != 1) { // UDP ASSOCIATE etc. cannot traverse an HTTPS proxy
                reply(output, 7)
                return
            }

            upstream = dialWithFailover(host, targetPort)
            if (upstream == null) {
                reply(output, 5)
                return
            }
            reply(output, 0)
            client.soTimeout = 0
            relay(input, output, upstream)
        } catch (_: Exception) {
            // Client or upstream went away; nothing credential-bearing to log.
        } finally {
            runCatching { upstream?.close() }
            runCatching { client.close() }
        }
    }

    private fun dialWithFailover(host: String, port: Int): Socket? {
        var servers = runCatching { VeepnClient.ensureServers(region, socksPort = null) }
            .getOrNull().orEmpty()
        var authFailed = false
        for (server in servers.take(6)) {
            try {
                return VeepnClient.dial(server, host, port)
            } catch (e: VeepnClient.VeepnProxyAuthException) {
                authFailed = true
            } catch (_: Exception) {
                // try next server
            }
        }
        if (authFailed) {
            // Credentials went stale: renew once and retry.
            servers = runCatching {
                VeepnClient.ensureServers(region, socksPort = null, forceRefresh = true)
            }.getOrNull().orEmpty()
            for (server in servers.take(6)) {
                try {
                    return VeepnClient.dial(server, host, port)
                } catch (_: Exception) {
                    // try next server
                }
            }
        }
        return null
    }

    private fun relay(clientInput: InputStream, clientOutput: OutputStream, upstream: Socket) {
        val upInput = BufferedInputStream(upstream.inputStream)
        val upOutput = upstream.outputStream
        val pump = Thread {
            runCatching {
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = upInput.read(buffer)
                    if (read < 0) break
                    clientOutput.write(buffer, 0, read)
                    clientOutput.flush()
                }
            }
            runCatching { clientOutput.close() }
        }
        pump.isDaemon = true
        pump.start()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = clientInput.read(buffer)
            if (read < 0) break
            upOutput.write(buffer, 0, read)
            upOutput.flush()
        }
        runCatching { upstream.shutdownOutput() }
        pump.join(2_000)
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
