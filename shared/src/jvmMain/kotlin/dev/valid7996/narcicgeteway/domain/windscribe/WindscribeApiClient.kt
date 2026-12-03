@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.config.DnsGuard
import dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.platform.VpnNet
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.math.ec.rfc7748.X25519
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Pure-Kotlin cross-platform Windscribe REST API client (works on both Android & Desktop).
 *
 * Implements the official Windscribe WSNet v2 REST contract (`client_auth_hash`, `time`,
 * `AuthToken/login`, `Session`, `Inventory/locations`, `Inventory/servers`, `PortMap`,
 * `WgConfigs/init`, `ServerCredentials`, `ServerConfigs`, `Users`) with automatic DoH failover
 * and optional user-configured API proxy/mirror relay for censored networks.
 */
object WindscribeApiClient {
    private const val PRIMARY_API_HOST = "api.windscribe.com"
    private const val SHARED_KEY = "952b4412f002315aa50751032fcaab03"
    private const val SIGNATURE_TOKEN = "if_you_copy_this_you_might_die_a_painful_death"
    private const val APP_VERSION = "3.95.0"
    private const val DEFAULT_PLATFORM = "android"
    private const val SESSION_TYPE_MOBILE = "4"
    private const val TIMEOUT_MS = 12_000

    private val NEAR_COUNTRIES = listOf(
        "TR", "AE", "BG", "RO", "GR", "AT", "HU", "DE", "CH", "NL",
        "FR", "GB", "BE", "IT", "PL", "CZ", "NO", "SE", "DK", "FI", "ES",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val secureRandom = SecureRandom()
    private val lenientBase64 = Base64.Default.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    private fun encodeBase64(bytes: ByteArray): String = Base64.Default.encode(bytes)

    private fun decodeBase64(encoded: String): ByteArray =
        lenientBase64.decode(encoded.filterNot { it.isWhitespace() })

    data class AuthTokenResponse(
        val token: String,
        val asciiCaptcha: String? = null,
    )

    data class WgKeyPair(
        val privateKeyBase64: String,
        val publicKeyBase64: String,
    )

    fun generateWireGuardKeyPair(): WgKeyPair {
        val priv = ByteArray(X25519.SCALAR_SIZE)
        X25519.generatePrivateKey(secureRandom, priv)
        val pub = ByteArray(X25519.POINT_SIZE)
        X25519.scalarMultBase(priv, 0, pub, 0)
        return WgKeyPair(
            privateKeyBase64 = encodeBase64(priv),
            publicKeyBase64 = encodeBase64(pub),
        )
    }

    fun deriveWireGuardPublicKey(privateKeyBase64: String): String {
        val priv = decodeBase64(privateKeyBase64)
        require(priv.size == X25519.SCALAR_SIZE) { "Invalid WireGuard private key size" }
        val pub = ByteArray(X25519.POINT_SIZE)
        X25519.scalarMultBase(priv, 0, pub, 0)
        return encodeBase64(pub)
    }

    /**
     * Derives the deterministic internal WireGuard IP/32 matching official `WireguardUtil`:
     * SHA-256(decoded public key), first 32 bits masked into API `HashedCIDR`.
     */
    fun deriveWireGuardAddress(publicKeyBase64: String, hashedCidr: String): String {
        val parts = hashedCidr.trim().split('/')
        require(parts.size == 2) { "Invalid HashedCIDR: $hashedCidr" }
        val prefix = parts[1].toInt()
        require(prefix in 1..32) { "Invalid CIDR prefix: $prefix" }
        val octets = parts[0].split('.').map { it.toInt().also { b -> require(b in 0..255) } }
        require(octets.size == 4)
        val network = octets.fold(0L) { acc, b -> (acc shl 8) or b.toLong() }
        val pubBytes = decodeBase64(publicKeyBase64)
        require(pubBytes.size == 32)
        val digest = MessageDigest.getInstance("SHA-256").digest(pubBytes)
        val hash32 = (0 until 4).fold(0L) { acc, i -> (acc shl 8) or (digest[i].toLong() and 0xFFL) }
        val hostMask = if (prefix == 32) 0L else (1L shl (32 - prefix)) - 1L
        val ip = (network and hostMask.inv()) or (hash32 and hostMask)
        return listOf(24, 16, 8, 0).joinToString(".") { ((ip shr it) and 0xFFL).toString() } + "/32"
    }

    suspend fun authTokenLogin(username: String): AuthTokenResponse = withContext(Dispatchers.IO) {
        val data = requestJson(
            method = "POST",
            path = "AuthToken/login",
            params = linkedMapOf(
                "username" to username.trim(),
                "captcha_type" to "ascii",
            ),
        )
        val token = data.str("token").orEmpty()
        if (token.isBlank()) throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
        val ascii = (data["captcha"] as? JsonObject)?.str("ascii_art")?.takeIf { it.isNotBlank() }?.let(::decodeCaptchaArt)
        AuthTokenResponse(token = token, asciiCaptcha = ascii)
    }

    suspend fun login(
        username: String,
        password: String,
        twoFa: String,
        secureToken: String,
        captchaSolution: String,
    ): WindscribeAccount = withContext(Dispatchers.IO) {
        val params = linkedMapOf(
            "username" to username.trim(),
            "password" to password,
            "session_type_id" to SESSION_TYPE_MOBILE,
            "secure_token" to secureToken,
            "secure_token_sig" to sha256Hex(secureToken + SIGNATURE_TOKEN),
        )
        if (twoFa.isNotBlank()) params["2fa_code"] = twoFa.trim()
        if (captchaSolution.isNotBlank()) params["captcha_solution"] = captchaSolution.trim()
        val data = requestJson(method = "POST", path = "Session", params = params)
        parseAccount(data, existingToken = null, now = currentTimeMillis())
    }

    suspend fun session(token: String): WindscribeAccount = withContext(Dispatchers.IO) {
        val data = requestJson(method = "GET", path = "Session", bearerToken = token)
        parseAccount(data, existingToken = token, now = currentTimeMillis())
    }

    suspend fun deleteSession(token: String) = withContext(Dispatchers.IO) {
        runCatching {
            requestJson(method = "DELETE", path = "Session", bearerToken = token)
        }
        Unit
    }

    suspend fun fetchCatalog(
        token: String,
        account: WindscribeAccount,
    ): Pair<List<WindscribeProfile>, WindscribePortMap> = withContext(Dispatchers.IO) {
        val locData = requestJson(method = "GET", path = "Inventory/locations", bearerToken = token)
        val srvData = requestJson(method = "GET", path = "Inventory/servers", bearerToken = token)
        val portData = requestJson(
            method = "GET",
            path = "PortMap",
            params = linkedMapOf("version" to "5", "force_protocols[0]" to "wstunnel"),
            bearerToken = token,
        )
        val ports = parsePortMap(portData)
        val profiles = parseCatalogServers(locData, srvData, account.premium, account.alc.toSet(), ports)
        profiles to ports
    }

    suspend fun initWireGuard(
        token: String,
        existingPrivateKey: String?,
        deviceId: String,
        forceInit: Boolean = false,
    ): WindscribeWireGuardCredentials = withContext(Dispatchers.IO) {
        val pair = if (!forceInit && !existingPrivateKey.isNullOrBlank()) {
            val pub = runCatching { deriveWireGuardPublicKey(existingPrivateKey) }.getOrNull()
            if (pub != null) WgKeyPair(existingPrivateKey, pub) else generateWireGuardKeyPair()
        } else {
            generateWireGuardKeyPair()
        }
        val params = linkedMapOf(
            "wg_pubkey" to pair.publicKeyBase64,
            "device_id" to deviceId,
        )
        if (forceInit) params["force_init"] = "1"
        val data = requestJson(method = "POST", path = "WgConfigs/init", params = params, bearerToken = token)
        val cfg = (data["config"] as? JsonObject) ?: data
        val psk = cfg.str("PresharedKey").orEmpty()
        val hashedCidrs = (cfg["HashedCIDR"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val allowed = (cfg["AllowedIPs"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
            ?.takeIf { it.isNotEmpty() } ?: listOf("0.0.0.0/0")
        if (psk.isBlank() || hashedCidrs.isEmpty()) {
            throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
        }
        WindscribeWireGuardCredentials(
            privateKey = pair.privateKeyBase64,
            publicKey = pair.publicKeyBase64,
            presharedKey = psk,
            hashedCidr = hashedCidrs,
            allowedIps = allowed,
            registeredAt = currentTimeMillis(),
        )
    }

    suspend fun fetchOpenVpnCredentialsAndTemplate(token: String): WindscribeOvpnCredentials = withContext(Dispatchers.IO) {
        val credData = requestJson(
            method = "GET",
            path = "ServerCredentials",
            params = linkedMapOf("type" to "openvpn"),
            bearerToken = token,
        )
        val rawUser = decodeBase64(credData.str("username").orEmpty()).decodeToString()
        val rawPass = decodeBase64(credData.str("password").orEmpty()).decodeToString()
        val rawTemplateB64 = requestRaw(
            method = "GET",
            path = "ServerConfigs",
            params = linkedMapOf("ovpn_version" to "2.6.0"),
            bearerToken = token,
        )
        val template = decodeBase64(rawTemplateB64).decodeToString()
        if (rawUser.isBlank() || rawPass.isBlank() || !template.contains("<ca>", ignoreCase = true)) {
            throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
        }
        WindscribeOvpnCredentials(
            username = rawUser,
            password = rawPass,
            template = template,
            fetchedAt = currentTimeMillis(),
        )
    }

    suspend fun confirmEmail(token: String) = withContext(Dispatchers.IO) {
        requestJson(
            method = "PUT",
            path = "Users",
            params = linkedMapOf("resend_confirmation" to "1"),
            bearerToken = token,
        )
        Unit
    }

    suspend fun addEmail(token: String, email: String) = withContext(Dispatchers.IO) {
        requestJson(
            method = "PUT",
            path = "Users",
            params = linkedMapOf("email" to email.trim(), "email_forced" to "1"),
            bearerToken = token,
        )
        Unit
    }

    private fun parseAccount(data: JsonObject, existingToken: String?, now: Long): WindscribeAccount {
        val id = data.str("user_id").orEmpty()
        val sessionHash = data.str("session_auth_hash") ?: existingToken.orEmpty()
        if (id.isBlank() || sessionHash.isBlank()) {
            throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
        }
        val alcList = (data["alc"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf { s -> s.isNotBlank() } }.orEmpty()
        return WindscribeAccount(
            id = id,
            username = data.str("username").orEmpty(),
            sessionAuthHash = sessionHash,
            email = data.str("email"),
            verified = data.int("email_status") == 1,
            premium = data.int("is_premium") == 1,
            status = data.int("status") ?: 1,
            quotaBytes = data.str("traffic_max")?.toLongOrNull()?.takeIf { it >= 0L } ?: data.long("traffic_max")?.takeIf { it >= 0L },
            usedBytes = data.str("traffic_used")?.toLongOrNull()?.takeIf { it >= 0L } ?: data.long("traffic_used")?.takeIf { it >= 0L },
            lastReset = data.str("last_reset"),
            alc = alcList,
            checkedAt = now,
            sessionValid = true,
        )
    }

    private fun parsePortMap(data: JsonObject): WindscribePortMap {
        val list = (data["portmap"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val byCode = mutableMapOf<String, List<Int>>()
        for (entry in list) {
            val code = entry.str("protocol") ?: continue
            val ports = (entry["ports"] as? JsonArray)
                ?.mapNotNull { el -> el.jsonPrimitive.contentOrNull?.toIntOrNull()?.takeIf { it in 1..65535 } }
                ?.distinct()
                .orEmpty()
            if (ports.isNotEmpty()) byCode[code] = ports
        }
        return WindscribePortMap(
            wgPorts = byCode["wg"] ?: listOf(443, 80, 53, 1194, 65142),
            ovpnTcpPorts = byCode["tcp"] ?: listOf(443, 1194, 80, 54783),
            ovpnUdpPorts = byCode["udp"] ?: listOf(443, 1194, 80, 54783),
        )
    }

    private fun parseCatalogServers(
        locData: JsonObject,
        srvData: JsonObject,
        premium: Boolean,
        alc: Set<String>,
        ports: WindscribePortMap,
    ): List<WindscribeProfile> {
        data class DcInfo(
            val locationId: String,
            val countryCode: String,
            val dcId: String,
            val city: String,
            val nick: String,
            val wgPubKey: String,
            val ovpnX509: String,
            val premiumOnly: Boolean,
        )
        val dcMap = mutableMapOf<String, DcInfo>()
        val locations = (locData["locations"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        for (loc in locations) {
            val locId = loc.str("id").orEmpty()
            val locPremium = loc.int("premium_only") == 1
            if (!premium && locPremium && locId !in alc) continue
            val countryCode = loc.str("country_code").orEmpty().uppercase()
            val dcs = (loc["datacenters"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            for (dc in dcs) {
                if (dc.int("status") != 1) continue
                val dcPremium = locPremium || dc.int("premium") == 1
                if (!premium && dcPremium && locId !in alc) continue
                val dcId = dc.str("id").orEmpty().ifBlank { continue }
                dcMap[dcId] = DcInfo(
                    locationId = locId,
                    countryCode = countryCode,
                    dcId = dcId,
                    city = dc.str("city").orEmpty(),
                    nick = dc.str("nick").orEmpty(),
                    wgPubKey = dc.str("wg_pubkey").orEmpty(),
                    ovpnX509 = dc.str("ovpn_x509").orEmpty(),
                    premiumOnly = dcPremium,
                )
            }
        }

        val rawNodes = (srvData["servers"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val wgPort = ports.preferredPort(WindscribeProtocol.WIREGUARD, WindscribeRuntime.preferredWgPort.value)
        val tcpPort = ports.preferredPort(WindscribeProtocol.OPENVPN_TCP)
        val udpPort = ports.preferredPort(WindscribeProtocol.OPENVPN_UDP)

        val candidates = rawNodes.mapNotNull { node ->
            if (node.int("fd") == 1) return@mapNotNull null
            val dcId = node.str("dc_id") ?: return@mapNotNull null
            val dc = dcMap[dcId] ?: return@mapNotNull null
            val host = node.str("host").orEmpty()
            val id = node.str("id").orEmpty()
            if (host.isBlank() || id.isBlank()) return@mapNotNull null
            WindscribeProfile(
                serverId = id,
                dcId = dcId,
                locationId = dc.locationId,
                countryCode = dc.countryCode,
                cityName = dc.city,
                nick = dc.nick,
                hostname = host,
                ip = node.str("ip").orEmpty(),
                ip2 = node.str("ip2").orEmpty(),
                ip3 = node.str("ip3").orEmpty(),
                wgPublicKey = dc.wgPubKey,
                ovpnX509 = dc.ovpnX509,
                load = node.str("net_load")?.toIntOrNull() ?: node.int("net_load"),
                weight = node.int("weight") ?: 0,
                wgPort = wgPort,
                ovpnTcpPort = tcpPort,
                ovpnUdpPort = udpPort,
                premiumOnly = dc.premiumOnly,
            )
        }

        // Keep least-loaded representative per datacenter for a clean, fast-navigable engine list.
        return candidates
            .groupBy { it.dcId }
            .values
            .map { group -> group.minWithOrNull(compareBy<WindscribeProfile> { it.load ?: 100 }.thenByDescending { it.weight })!! }
            .sortedWith(
                compareBy<WindscribeProfile> {
                    val idx = NEAR_COUNTRIES.indexOf(it.countryCode.uppercase())
                    if (idx < 0) NEAR_COUNTRIES.size else idx / 4
                }.thenBy { it.load ?: 100 }.thenBy { it.cityName },
            )
    }

    private suspend fun requestJson(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        bearerToken: String? = null,
    ): JsonObject {
        val raw = requestRaw(method = method, path = path, params = params, bearerToken = bearerToken)
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
        val errCode = root.int("errorCode") ?: 0
        if (errCode != 0) {
            val mapped = when (errCode) {
                701 -> WindscribeError.SESSION_EXPIRED
                1340, 1341 -> WindscribeError.TWO_FA
                708 -> WindscribeError.CAPTCHA
                1700 -> WindscribeError.ACCOUNT_UNAVAILABLE
                else -> WindscribeError.AUTH
            }
            val apiMsg = root.str("errorMessage")?.takeIf { it.isNotBlank() }
            throw WindscribeException(mapped, apiMsg ?: WindscribeErrorMessages.localized(mapped))
        }
        return (root["data"] as? JsonObject)
            ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
    }

    private suspend fun requestRaw(
        method: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        bearerToken: String? = null,
    ): String {
        val nowSec = (currentTimeMillis() / 1000L).toString()
        val allParams = linkedMapOf<String, String>().apply {
            putAll(params)
            put("platform", DEFAULT_PLATFORM)
            put("app_version", APP_VERSION)
            put("time", nowSec)
            put("client_auth_hash", md5Hex(SHARED_KEY + nowSec))
        }
        val encodedParams = allParams.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

        val relaySetting = WindscribeRuntime.apiRelayUrl.value.trim()
        val (proxy, customHttpsBase) = parseRelaySetting(relaySetting)
        val cleanPath = path.trimStart('/')

        val base = customHttpsBase?.trimEnd('/') ?: "https://$PRIMARY_API_HOST"
        val fullUrl = if (method == "GET" || method == "DELETE") {
            "$base/$cleanPath?$encodedParams"
        } else {
            "$base/$cleanPath"
        }
        val bodyBytes = if (method == "POST" || method == "PUT") {
            encodedParams.toByteArray(StandardCharsets.UTF_8)
        } else {
            null
        }

        val firstAttempt = runCatching {
            executeHttp(method = method, url = fullUrl, body = bodyBytes, bearerToken = bearerToken, proxy = proxy, overrideIp = null)
        }
        if (firstAttempt.isSuccess) return firstAttempt.getOrThrow()

        // Fallback via DNS over HTTPS if direct DNS failed or is censored (and no custom HTTP mirror/proxy took precedence).
        if (customHttpsBase == null && proxy == null) {
            val cleanIp = runCatching { DnsGuard.lookup(PRIMARY_API_HOST) }.getOrNull()
            if (!cleanIp.isNullOrBlank()) {
                LogBus.append("I/windscribe Retrying $cleanPath via DoH IP $cleanIp")
                return runCatching {
                    executeHttp(
                        method = method,
                        url = fullUrl,
                        body = bodyBytes,
                        bearerToken = bearerToken,
                        proxy = null,
                        overrideIp = cleanIp,
                    )
                }.getOrElse { err ->
                    throw WindscribeException(WindscribeError.NETWORK, err.message ?: WindscribeErrorMessages.localized(WindscribeError.NETWORK))
                }
            }
        }

        val err = firstAttempt.exceptionOrNull()
        if (err is WindscribeException) throw err
        throw WindscribeException(WindscribeError.NETWORK, err?.message ?: WindscribeErrorMessages.localized(WindscribeError.NETWORK))
    }

    private fun parseRelaySetting(raw: String): Pair<Proxy?, String?> {
        if (raw.isBlank()) return null to null
        val lower = raw.lowercase()
        if (lower.startsWith("socks5://") || lower.startsWith("socks://") || lower.startsWith("http://")) {
            val uri = runCatching { java.net.URI(raw) }.getOrNull()
            val host = uri?.host
            val port = uri?.port?.takeIf { it in 1..65535 }
            if (!host.isNullOrBlank() && port != null) {
                val type = if (lower.startsWith("http://")) Proxy.Type.HTTP else Proxy.Type.SOCKS
                return Proxy(type, InetSocketAddress.createUnresolved(host, port)) to null
            }
        }
        if (lower.startsWith("https://")) {
            return null to raw
        }
        return null to null
    }

    private fun executeHttp(
        method: String,
        url: String,
        body: ByteArray?,
        bearerToken: String?,
        proxy: Proxy?,
        overrideIp: String?,
    ): String {
        if (overrideIp != null) {
            return executeTlsSocketOverIp(method, URL(url), overrideIp, body, bearerToken)
        }
        val target = URL(url)
        val conn = (
            when {
                proxy != null -> target.openConnection(proxy)
                VpnNet.urlOpener != null && VpnManager.deviceVpnActive() -> VpnNet.urlOpener!!.invoke(target)
                else -> target.openConnection()
            }
        ) as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "Windscribe/3.95.0")
            if (!bearerToken.isNullOrBlank()) {
                conn.setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code >= 500 && !text.trimStart().startsWith("{")) {
                throw WindscribeException(WindscribeError.NETWORK, "HTTP $code")
            }
            return text
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun executeTlsSocketOverIp(
        method: String,
        url: URL,
        ip: String,
        body: ByteArray?,
        bearerToken: String?,
    ): String {
        val port = if (url.port > 0) url.port else 443
        val rawSocket = Socket()
        rawSocket.connect(InetSocketAddress(ip, port), TIMEOUT_MS)
        rawSocket.soTimeout = TIMEOUT_MS
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = factory.createSocket(rawSocket, url.host, port, true) as SSLSocket
        try {
            sslSocket.sslParameters = sslSocket.sslParameters.apply {
                serverNames = listOf(SNIHostName(url.host))
                endpointIdentificationAlgorithm = "HTTPS"
            }
            sslSocket.startHandshake()
            val reqPath = buildString {
                append(url.path.ifBlank { "/" })
                if (!url.query.isNullOrBlank()) append('?').append(url.query)
            }
            val reqHeaders = buildString {
                append("$method $reqPath HTTP/1.1\r\n")
                append("Host: ${url.host}\r\n")
                append("Accept: application/json\r\n")
                append("User-Agent: Windscribe/3.95.0\r\n")
                append("Connection: close\r\n")
                if (!bearerToken.isNullOrBlank()) append("Authorization: Bearer $bearerToken\r\n")
                if (body != null) {
                    append("Content-Type: application/x-www-form-urlencoded; charset=utf-8\r\n")
                    append("Content-Length: ${body.size}\r\n")
                }
                append("\r\n")
            }
            val out = sslSocket.outputStream
            out.write(reqHeaders.toByteArray(Charsets.US_ASCII))
            if (body != null) out.write(body)
            out.flush()

            val responseBytes = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            val input = sslSocket.inputStream
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                responseBytes.write(buf, 0, n)
            }
            return parseHttpResponseBody(responseBytes.toByteArray())
        } finally {
            runCatching { sslSocket.close() }
            runCatching { rawSocket.close() }
        }
    }

    private fun parseHttpResponseBody(rawBytes: ByteArray): String {
        val text = rawBytes.toString(Charsets.ISO_8859_1)
        val headerEnd = text.indexOf("\r\n\r\n")
        if (headerEnd < 0) return rawBytes.decodeToString()
        val head = text.substring(0, headerEnd)
        val bodyBytes = rawBytes.copyOfRange(headerEnd + 4, rawBytes.size)
        return if (head.contains("Transfer-Encoding: chunked", ignoreCase = true)) {
            decodeChunked(bodyBytes)
        } else {
            bodyBytes.decodeToString()
        }
    }

    private fun decodeChunked(bytes: ByteArray): String {
        val out = ByteArrayOutputStream()
        var pos = 0
        while (pos < bytes.size) {
            var lineEnd = pos
            while (lineEnd + 1 < bytes.size && !(bytes[lineEnd] == '\r'.code.toByte() && bytes[lineEnd + 1] == '\n'.code.toByte())) {
                lineEnd++
            }
            val sizeHex = bytes.copyOfRange(pos, lineEnd).decodeToString().substringBefore(';').trim()
            val chunkLen = sizeHex.toIntOrNull(16) ?: break
            pos = lineEnd + 2
            if (chunkLen == 0) break
            val take = chunkLen.coerceAtMost(bytes.size - pos)
            out.write(bytes, pos, take)
            pos += take + 2
        }
        return out.toByteArray().decodeToString()
    }

    private fun decodeCaptchaArt(raw: String): String {
        val decoded = runCatching { decodeBase64(raw).decodeToString() }.getOrNull()
            ?: return raw
        val printable = decoded.isNotBlank() && decoded.all { it == '\n' || it == '\r' || it == '\t' || it in ' '..'~' }
        return if (printable && decoded.contains('\n')) decoded else raw
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun JsonObject.str(key: String): String? {
        val el = this[key] ?: return null
        val p = el as? JsonPrimitive ?: return null
        return if (p.isString) p.content.takeIf { it.isNotBlank() } else p.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull ?: str(key)?.toIntOrNull()

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
}
