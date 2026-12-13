@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package dev.valid7996.narcicgeteway.domain.windscribe

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.config.WindscribeProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.platform.VpnNet
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.bouncycastle.math.ec.rfc7748.X25519
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.io.encoding.Base64

/**
 * Windscribe REST client & failover transport ported from Blackdey (`WsApi` / `WsClient` / `WgKeys` / `WgConfigParser`):
 * - Official `Windscribe/4.4 (android)` contract (`AuthToken/login`, `Session`, `WgConfigs/init`, `WgConfigs/connect`, `Users`)
 * - Unsigned `assets/serverlist/mob-v2/{0|1}/{locHash}` inventory endpoint with health-based best-node selection
 * - 5-tier censorship failover: remembered route -> `windscribe.com` -> `totallyacdn.com` ->
 *   DoH TXT `dynamic-api-host3.windscribe.com` -> Fastly domain fronting (`pizdets.ca` via `esquire`/`yelp`/`pypi`)
 *   -> active VPN SOCKS5 tunnel fallback.
 */
object WindscribeApiClient {
    const val PLATFORM = "android"
    const val APP_VERSION = "4.4"
    const val SESSION_TYPE_ID = "4"
    const val USER_AGENT = "Windscribe/$APP_VERSION ($PLATFORM)"
    const val WG_PORT = 443
    const val DEFAULT_DNS = "10.255.255.1"

    private const val CLIENT_AUTH_SECRET = "952b4412f002315aa50751032fcaab03"
    private const val SIGNATURE_TOKEN = "if_you_copy_this_you_might_die_a_painful_death"
    private const val DOH_NAME = "dynamic-api-host3.windscribe.com"
    private val DOH_URLS = listOf(
        "https://1.1.1.1/dns-query?name=$DOH_NAME&type=TXT",
        "https://dns.google/resolve?name=$DOH_NAME&type=TXT",
    )
    private const val PRIMARY_DOMAIN = "windscribe.com"
    private const val BACKUP_DOMAIN = "totallyacdn.com"
    private const val FRONTED_ROOT = "pizdets.ca"
    private val FRONTS = listOf("www.esquire.com", "cdn.yelp.com", "pypi.org")

    const val ERR_ARGUMENT = 502
    const val ERR_SESSION_INVALID = 701
    const val ERR_TOO_MANY_FAILURES = 703
    const val ERR_RATE_LIMITED = 707
    const val ERR_BAD_CAPTCHA = 708
    const val ERR_WG_PSK = 1310
    const val ERR_WG_BAD_KEY = 1311
    const val ERR_WG_NO_IP = 1312
    const val ERR_WG_KEY_LIMIT = 1313
    const val ERR_2FA_REQUIRED = 1340
    const val ERR_2FA_INVALID = 1341
    const val ERR_BANNED = 1700

    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 8_000
    private const val MAX_BODY_BYTES = 4 * 1024 * 1024

    private val NEAR_COUNTRIES = listOf(
        "TR", "AE", "BG", "RO", "GR", "AT", "HU", "DE", "CH", "NL",
        "FR", "GB", "BE", "IT", "PL", "CZ", "NO", "SE", "DK", "FI", "ES",
    )
    private val DOMAIN_REGEX = Regex("^(?=.{4,200}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,24}$")
    private val BASE64_REGEX = Regex("^[A-Za-z0-9+/]+={0,2}$")
    private val AMNEZIA_KEYS = setOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val secureRandom = SecureRandom()
    private val lenientBase64 = Base64.Default.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    enum class Kind { API, ASSETS }

    data class Route(val id: String, val domain: String, val front: String? = null) {
        fun host(kind: Kind): String {
            val sub = if (kind == Kind.API) "api" else "assets"
            return if (front != null) "$sub.$FRONTED_ROOT" else "$sub.$domain"
        }

        fun connectHost(kind: Kind): String = front ?: host(kind)

        fun hostHeader(kind: Kind): String? = if (front != null) host(kind) else null
    }

    val PRIMARY = Route("primary", PRIMARY_DOMAIN)
    val BACKUP = Route("backup", BACKUP_DOMAIN)
    fun dynamicRoute(domain: String) = Route("dyn:$domain", domain)
    val FRONTED: List<Route> = FRONTS.map { Route("front:$it", FRONTED_ROOT, it) }

    data class ApiRequest(
        val method: String,
        val path: String,
        val params: List<Pair<String, String>> = emptyList(),
        val bearer: String? = null,
        val kind: Kind = Kind.API,
        val signed: Boolean = true,
    ) {
        override fun toString(): String = "$method $path"
    }

    data class HttpWire(
        val method: String,
        val url: String,
        val hostHeader: String?,
        val body: String?,
        val bearer: String?,
    ) {
        override fun toString(): String = "$method ${url.substringBefore('?')}"
    }

    sealed class Answer {
        data class Data(val element: JsonElement, val root: JsonObject) : Answer()
        data class Error(val code: Int, val message: String) : Answer()
    }

    data class AuthTokenResponse(
        val token: String,
        val asciiCaptcha: String? = null,
        val puzzleCaptcha: Boolean = false,
    )

    data class WgKeyPair(
        val privateKeyBase64: String,
        val publicKeyBase64: String,
    )

    data class NodeInfo(
        val hostname: String,
        val ip: String,
        val ip2: String,
        val ip3: String,
        val health: Int,
        val weight: Int,
    )

    // ── Base64 & Curve25519 keys ──────────────────────────────────────────────────────────────

    private fun encodeBase64(bytes: ByteArray): String = Base64.Default.encode(bytes)

    private fun decodeBase64(encoded: String): ByteArray {
        val clean = encoded.filterNot { it.isWhitespace() }.replace('-', '+').replace('_', '/')
        return lenientBase64.decode(clean)
    }

    fun isWgKey(value: String): Boolean = runCatching {
        decodeBase64(value).size == X25519.POINT_SIZE
    }.getOrDefault(false)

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
        require(prefix in 0..32) { "Invalid CIDR prefix: $prefix" }
        val octets = parts[0].split('.').map { it.toInt().also { b -> require(b in 0..255) } }
        require(octets.size == 4) { "Invalid CIDR IP" }
        val network = (octets[0] shl 24) or (octets[1] shl 16) or (octets[2] shl 8) or octets[3]
        val pubBytes = decodeBase64(publicKeyBase64)
        require(pubBytes.size == 32) { "Invalid WireGuard public key" }
        val digest = MessageDigest.getInstance("SHA-256").digest(pubBytes)
        val hash = ((digest[0].toInt() and 0xFF) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        val hostBits = 32 - prefix
        val hostMask = if (hostBits == 32) -1 else (1 shl hostBits) - 1
        val ip = (network and hostMask.inv()) or (hash and hostMask)
        return "${(ip ushr 24) and 0xFF}.${(ip ushr 16) and 0xFF}.${(ip ushr 8) and 0xFF}.${ip and 0xFF}/32"
    }

    // ── Request construction & answer parsing ─────────────────────────────────────────────────

    fun clientAuthHash(time: String): String =
        md5Hex(CLIENT_AUTH_SECRET + time)

    fun secureTokenSig(token: String): String =
        sha256Hex(token + SIGNATURE_TOKEN)

    fun finalParams(req: ApiRequest, timeSec: Long): List<Pair<String, String>> {
        val own = req.params.filter { it.second.isNotEmpty() }
        if (!req.signed) return own
        val t = timeSec.toString()
        return own + listOf(
            "platform" to PLATFORM,
            "app_version" to APP_VERSION,
            "time" to t,
            "client_auth_hash" to clientAuthHash(t),
        )
    }

    fun toHttp(req: ApiRequest, route: Route, timeSec: Long, customHttpsBase: String? = null): HttpWire {
        val query = finalParams(req, timeSec).joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val base = if (!customHttpsBase.isNullOrBlank()) {
            "${customHttpsBase.trimEnd('/')}/${req.path.trimStart('/')}"
        } else {
            "https://${route.connectHost(req.kind)}/${req.path.trimStart('/')}"
        }
        val hasBody = req.method == "POST" || req.method == "PUT"
        val url = if (!hasBody && query.isNotEmpty()) "$base?$query" else base
        val hostHeader = if (customHttpsBase.isNullOrBlank()) route.hostHeader(req.kind) else null
        return HttpWire(req.method, url, hostHeader, if (hasBody) query else null, req.bearer)
    }

    fun parseDoh(body: String): String? = runCatching {
        val obj = json.parseToJsonElement(body) as? JsonObject ?: return null
        val answers = obj["Answer"] as? JsonArray ?: return null
        answers.asSequence()
            .mapNotNull { (it as? JsonObject)?.str("data")?.trim('"')?.trim()?.lowercase() }
            .firstOrNull { DOMAIN_REGEX.matches(it) }
    }.getOrNull()

    fun parseAnswer(httpCode: Int, body: String): Answer? {
        if (httpCode in 500..599) return null
        val root = runCatching { json.parseToJsonElement(body.trim()) as? JsonObject }.getOrNull() ?: return null
        if (root.containsKey("errorCode")) {
            val code = root.int("errorCode") ?: 0
            if (code != 0) {
                val msg = root.str("errorMessage").orEmpty().ifBlank { root.str("errorDescription").orEmpty() }
                return Answer.Error(code, msg)
            }
        }
        val data = root["data"] ?: return null
        if (data is JsonNull) return null
        return Answer.Data(data, root)
    }

    fun decodeCaptchaArt(raw: String): String {
        val clean = raw.filterNot { it.isWhitespace() }
        if (clean.isEmpty() || !BASE64_REGEX.matches(clean)) return raw
        val decoded = runCatching { decodeBase64(clean).decodeToString() }.getOrNull() ?: return raw
        val readable = decoded.isNotBlank() && decoded.all {
            it == '\n' || it == '\r' || it == '\t' || it in ' '..'~' || it.code > 0x9F
        }
        return if (readable && decoded.contains('\n')) decoded else raw
    }

    // ── Public API operations ─────────────────────────────────────────────────────────────────

    suspend fun authTokenLogin(username: String): AuthTokenResponse = withContext(Dispatchers.IO) {
        val req = ApiRequest(
            method = "POST",
            path = "AuthToken/login",
            params = listOf("username" to username.trim(), "captcha_type" to "ascii"),
        )
        when (val ans = executeApi(req)) {
            is Answer.Data -> {
                val obj = ans.element as? JsonObject ?: return@withContext AuthTokenResponse("")
                val captcha = obj["captcha"] as? JsonObject
                val ascii = captcha?.str("ascii_art")?.let(::decodeCaptchaArt)
                val puzzle = ascii == null && captcha != null && captcha.containsKey("background")
                if (puzzle) {
                    throw WindscribeException(
                        WindscribeError.CAPTCHA,
                        trRuntime(
                            "Windscribe requested a puzzle CAPTCHA that is unsupported here; retry in a few minutes.",
                            "Windscribe کپچای تصویری خواست که این برنامه پشتیبانی نمی‌کند؛ چند دقیقه بعد دوباره امتحان کنید.",
                            "طلب Windscribe كابتشا صورية غير مدعومة؛ حاول بعد بضع دقائق.",
                            "Windscribe pidió un CAPTCHA gráfico no soportado; intenta más tarde.",
                            "Windscribe запросил графическую капчу; попробуйте через несколько минут.",
                            "Windscribe 要求图形验证码（暂不支持）；请几分钟后重试。",
                        ),
                    )
                }
                AuthTokenResponse(token = obj.str("token").orEmpty(), asciiCaptcha = ascii, puzzleCaptcha = false)
            }
            is Answer.Error -> {
                log("auth token refused (${ans.code})")
                if (ans.code == ERR_RATE_LIMITED || ans.code == ERR_TOO_MANY_FAILURES) {
                    throw WindscribeException(WindscribeError.AUTH, WindscribeErrorMessages.errorFa(ans.code, ans.message))
                }
                AuthTokenResponse("")
            }
        }
    }

    suspend fun login(
        username: String,
        password: String,
        twoFa: String = "",
        secureToken: String = "",
        captchaSolution: String = "",
    ): WindscribeAccount = withContext(Dispatchers.IO) {
        val params = mutableListOf(
            "username" to username.trim(),
            "password" to password,
            "2fa_code" to twoFa.trim(),
            "session_type_id" to SESSION_TYPE_ID,
        )
        if (secureToken.isNotBlank()) {
            params += "secure_token" to secureToken.trim()
            params += "secure_token_sig" to secureTokenSig(secureToken.trim())
            params += "captcha_solution" to captchaSolution.trim()
        }
        when (val ans = executeApi(ApiRequest("POST", "Session", params))) {
            is Answer.Error -> throw mapApiError(ans.code, ans.message)
            is Answer.Data -> {
                val data = ans.element as? JsonObject
                    ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
                parseAccount(data, existingToken = null, fallbackUsername = username.trim(), now = currentTimeMillis())
            }
        }
    }

    suspend fun session(token: String): WindscribeAccount = withContext(Dispatchers.IO) {
        when (val ans = executeApi(ApiRequest("GET", "Session", bearer = token))) {
            is Answer.Error -> throw mapApiError(ans.code, ans.message)
            is Answer.Data -> {
                val data = ans.element as? JsonObject
                    ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
                parseAccount(data, existingToken = token, fallbackUsername = "", now = currentTimeMillis())
            }
        }
    }

    suspend fun deleteSession(token: String) = withContext(Dispatchers.IO) {
        runCatching { executeApi(ApiRequest("DELETE", "Session", bearer = token)) }
        Unit
    }

    /**
     * Fetches the live Windscribe `assets/serverlist/mob-v2` inventory (same unsigned endpoint used
     * by official clients & Blackdey). Works both signed-in (pro/alc) and unsigned (free preview).
     */
    suspend fun fetchServerList(
        premium: Boolean = false,
        locHash: String = "",
        alc: Set<String> = emptySet(),
    ): List<WindscribeProfile> = withContext(Dispatchers.IO) {
        val rev = locHash.ifBlank { "0" }
        val req = ApiRequest(
            method = "GET",
            path = "serverlist/mob-v2/${if (premium) 1 else 0}/$rev",
            kind = Kind.ASSETS,
            signed = false,
        )
        val body = executeRaw(req) { code, text ->
            text.takeIf { code in 200..299 && it.trimStart().startsWith("{") && it.contains("\"data\"") }
        }
        parseServerList(body, premium = premium, alc = alc)
    }

    fun parseServerList(
        body: String,
        premium: Boolean,
        alc: Set<String> = emptySet(),
    ): List<WindscribeProfile> {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: throw IOException("server list unreadable")
        val data = root["data"] as? JsonArray ?: throw IOException("server list unreadable")
        val preferredWgPort = WindscribeRuntime.portMap.value.preferredPort(
            dev.valid7996.narcicgeteway.domain.config.WindscribeProtocol.WIREGUARD,
            WindscribeRuntime.preferredWgPort.value,
        )
        val out = mutableListOf<WindscribeProfile>()
        for (locEl in data) {
            val loc = locEl as? JsonObject ?: continue
            val locId = loc.str("id").orEmpty()
            val locShort = loc.str("short_name").orEmpty()
            val isUnlocked = locId in alc || locShort in alc
            val locPremium = (loc.int("premium_only") ?: 0) != 0
            if (!premium && locPremium && !isUnlocked) continue
            if (loc.containsKey("status") && (loc.int("status") ?: 1) != 1) continue
            val countryCode = loc.str("country_code").orEmpty().uppercase()
            val groups = loc["groups"] as? JsonArray ?: continue
            for (groupEl in groups) {
                val g = groupEl as? JsonObject ?: continue
                val dcPremium = locPremium || (g.int("pro") ?: 0) != 0
                if (!premium && dcPremium && !isUnlocked) continue
                val wgPub = g.str("wg_pubkey").orEmpty()
                if (!isWgKey(wgPub)) continue
                val dcId = g.str("id").orEmpty().ifBlank { continue }
                val rawNodes = (g["nodes"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                val nodes = rawNodes.mapNotNull { n ->
                    val ip3 = n.str("ip3").orEmpty().trim()
                    val hostname = n.str("hostname").orEmpty().trim()
                    if (ip3.isEmpty() || hostname.isEmpty()) return@mapNotNull null
                    NodeInfo(
                        hostname = hostname,
                        ip = n.str("ip").orEmpty().trim(),
                        ip2 = n.str("ip2").orEmpty().trim(),
                        ip3 = ip3,
                        health = n.int("health") ?: 0,
                        weight = n.int("weight") ?: 0,
                    )
                }
                val best = nodes.minByOrNull { it.health } ?: continue
                out += WindscribeProfile(
                    serverId = dcId,
                    dcId = dcId,
                    locationId = locId,
                    countryCode = countryCode,
                    cityName = g.str("city").orEmpty(),
                    nick = g.str("nick").orEmpty(),
                    hostname = best.hostname,
                    ip = best.ip,
                    ip2 = best.ip2,
                    ip3 = best.ip3,
                    wgPublicKey = wgPub,
                    ovpnX509 = g.str("ovpn_x509").orEmpty(),
                    load = best.health,
                    weight = best.weight,
                    wgPort = preferredWgPort,
                    premiumOnly = dcPremium,
                )
            }
        }
        return out.sortedWith(
            compareBy<WindscribeProfile> {
                val idx = NEAR_COUNTRIES.indexOf(it.countryCode.uppercase())
                if (idx < 0) NEAR_COUNTRIES.size else idx / 4
            }.thenBy { it.load ?: 100 }.thenBy { it.cityName },
        )
    }

    /**
     * Registers or reuses an X25519 key with `POST WgConfigs/init`. Automatically retries with
     * `force_init=1` if Windscribe responds `1313` (WireGuard key limit reached).
     */
    suspend fun initWireGuard(
        token: String,
        existingPrivateKey: String?,
        deviceId: String,
        forceInit: Boolean = false,
    ): WindscribeWireGuardCredentials = withContext(Dispatchers.IO) {
        val pair = existingPrivateKey?.takeIf { isWgKey(it) }?.let { priv ->
            WgKeyPair(priv.trim(), deriveWireGuardPublicKey(priv))
        } ?: generateWireGuardKeyPair()

        var force = forceInit
        var lastError: WindscribeException? = null
        repeat(3) {
            val req = ApiRequest(
                method = "POST",
                path = "WgConfigs/init",
                params = listOf(
                    "wg_pubkey" to pair.publicKeyBase64,
                    "device_id" to deviceId,
                    "force_init" to if (force) "1" else "",
                ),
                bearer = token,
            )
            when (val ans = executeApi(req)) {
                is Answer.Data -> {
                    val data = ans.element as? JsonObject
                        ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
                    val cfg = data["config"] as? JsonObject
                        ?: throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG))
                    val psk = cfg.str("PresharedKey").orEmpty()
                    if (!isWgKey(psk)) {
                        throw WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.errorFa(ERR_WG_PSK, ""))
                    }
                    val allowedRaw = cfg.str("AllowedIPs").orEmpty().ifBlank { "0.0.0.0/0" }
                    val allowed = allowedRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("0.0.0.0/0") }
                    val cidrs = (cfg["HashedCIDR"] as? JsonArray)
                        ?.mapNotNull { it.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.takeIf { c -> c.isNotEmpty() } }
                        .orEmpty()
                    return@withContext WindscribeWireGuardCredentials(
                        privateKey = pair.privateKeyBase64,
                        publicKey = pair.publicKeyBase64,
                        presharedKey = psk,
                        hashedCidr = cidrs,
                        allowedIps = allowed,
                        registeredAt = currentTimeMillis(),
                    )
                }
                is Answer.Error -> {
                    log("wg init refused (${ans.code})")
                    lastError = mapApiError(ans.code, ans.message)
                    when (ans.code) {
                        ERR_WG_KEY_LIMIT -> force = true
                        ERR_WG_PSK -> Unit
                        else -> throw lastError
                    }
                }
            }
        }
        throw (lastError ?: WindscribeException(WindscribeError.CONFIG, WindscribeErrorMessages.localized(WindscribeError.CONFIG)))
    }

    suspend fun wgConnectAddress(
        token: String,
        publicKey: String,
        hostname: String,
        deviceId: String,
    ): Pair<String, String> = withContext(Dispatchers.IO) {
        val req = ApiRequest(
            method = "POST",
            path = "WgConfigs/connect",
            params = listOf(
                "wg_pubkey" to publicKey,
                "hostname" to hostname,
                "device_id" to deviceId,
            ),
            bearer = token,
        )
        when (val ans = executeApi(req)) {
            is Answer.Error -> throw mapApiError(ans.code, ans.message)
            is Answer.Data -> {
                val data = ans.element as? JsonObject ?: throw IOException("WgConfigs/connect: no data")
                val cfg = data["config"] as? JsonObject ?: throw IOException("WgConfigs/connect: no config")
                val address = cfg.str("Address").orEmpty().trim()
                if (address.isEmpty()) throw IOException("WgConfigs/connect: no Address")
                val dns = cfg.str("DNS").orEmpty().ifBlank { DEFAULT_DNS }
                address to dns
            }
        }
    }

    suspend fun confirmEmail(token: String) = withContext(Dispatchers.IO) {
        val req = ApiRequest("PUT", "Users", params = listOf("resend_confirmation" to "1"), bearer = token)
        when (val ans = executeApi(req)) {
            is Answer.Error -> throw mapApiError(ans.code, ans.message)
            is Answer.Data -> Unit
        }
    }

    suspend fun addEmail(token: String, email: String) = withContext(Dispatchers.IO) {
        val req = ApiRequest("PUT", "Users", params = listOf("email" to email.trim(), "email_forced" to "1"), bearer = token)
        when (val ans = executeApi(req)) {
            is Answer.Error -> throw mapApiError(ans.code, ans.message)
            is Answer.Data -> Unit
        }
    }

    // ── .conf & wireguard:// parser (from Blackdey WgConfigParser) ────────────────────────────

    fun parseImportedConfigs(text: String, nameHint: String? = null): List<WindscribeProfile> {
        val out = mutableListOf<WindscribeProfile>()
        val links = Regex("(?i)(?<![a-z])(?:wireguard|wg)://[^\\s<>\"']+").findAll(text).map { it.value }.toList()
        links.forEachIndexed { idx, link ->
            val hint = nameHint?.let { if (links.size > 1) "$it ${idx + 1}" else it }
            out += parseWgLink(link, hint)
        }
        if (text.contains("[Interface]", ignoreCase = true)) {
            val blocks = text.split(Regex("(?im)^(?=\\s*\\[Interface\\])")).filter { it.contains("[Interface]", ignoreCase = true) }
            blocks.forEachIndexed { idx, block ->
                val hint = nameHint?.let { if (blocks.size > 1) "$it ${idx + 1}" else it }
                out += parseWgIni(block, hint)
            }
        }
        if (out.isEmpty()) {
            throw IllegalArgumentException(
                trRuntime(
                    "No WireGuard config found",
                    "هیچ کانفیگ WireGuard پیدا نشد",
                    "لم يُعثر على أي إعداد WireGuard",
                    "No se encontró configuración WireGuard",
                    "Конфиг WireGuard не найден",
                    "未找到 WireGuard 配置",
                ),
            )
        }
        return out
    }

    private fun parseWgIni(text: String, nameHint: String?): WindscribeProfile {
        var section = ""
        val iface = LinkedHashMap<String, String>()
        val peers = mutableListOf<LinkedHashMap<String, String>>()
        var current: LinkedHashMap<String, String>? = null
        var comment: String? = null
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.startsWith("#")) {
                val c = line.removePrefix("#").trim()
                if (comment == null && c.isNotBlank()) comment = c.substringAfter('=', c).trim().take(60)
                return@forEach
            }
            if (line.isEmpty() || line.startsWith(";")) return@forEach
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase()
                if (section == "peer") current = LinkedHashMap<String, String>().also { peers += it }
                return@forEach
            }
            val eq = line.indexOf('=')
            if (eq <= 0) return@forEach
            val key = line.substring(0, eq).trim().lowercase()
            val value = line.substring(eq + 1).substringBefore(" #").trim()
            when (section) {
                "interface" -> iface[key] = if (iface[key] != null && key in setOf("address", "dns")) "${iface[key]},$value" else value
                "peer" -> current?.put(key, value)
            }
        }
        rejectAmnezia(iface)
        val priv = iface["privatekey"]?.trim()?.takeIf { isWgKey(it) }
            ?: throw IllegalArgumentException(trRuntime("Invalid PrivateKey in [Interface]", "PrivateKey در بخش [Interface] معتبر نیست", "مفتاح PrivateKey غير صالح في [Interface]", "PrivateKey inválido en [Interface]", "Неверный PrivateKey в [Interface]", "[Interface] 中的 PrivateKey 无效"))
        val addrs = splitCsv(iface["address"]).map(::withCidrPrefix)
        require(addrs.isNotEmpty()) { trRuntime("Missing Address in [Interface]", "Address در بخش [Interface] نیست", "حقل Address مفقود في [Interface]", "Falta Address en [Interface]", "Отсутствует Address в [Interface]", "[Interface] 中缺少 Address") }
        val peer = peers.firstOrNull() ?: throw IllegalArgumentException(trRuntime("Missing [Peer] section", "بخش [Peer] پیدا نشد", "قسم [Peer] مفقود", "Falta la sección [Peer]", "Секция [Peer] не найдена", "未找到 [Peer] 部分"))
        val peerPub = peer["publickey"]?.trim()?.takeIf { isWgKey(it) }
            ?: throw IllegalArgumentException(trRuntime("Invalid Peer PublicKey", "PublicKey برای Peer معتبر نیست", "مفتاح PublicKey لـ Peer غير صالح", "PublicKey del Peer inválido", "Неверный PublicKey в [Peer]", "Peer PublicKey 无效"))
        val psk = peer["presharedkey"]?.trim().orEmpty().also {
            if (it.isNotEmpty() && !isWgKey(it)) throw IllegalArgumentException(trRuntime("Invalid PresharedKey", "PresharedKey نامعتبر است", "مفتاح PresharedKey غير صالح", "PresharedKey inválido", "Неверный PresharedKey", "PresharedKey 无效"))
        }
        val (host, port) = splitEndpoint(peer["endpoint"] ?: throw IllegalArgumentException(trRuntime("Missing Peer Endpoint", "Endpoint برای Peer نیست", "حقل Endpoint مفقود لـ Peer", "Falta Endpoint en Peer", "Отсутствует Endpoint у Peer", "Peer 缺少 Endpoint")))
        val allowed = splitCsv(peer["allowedips"]).ifEmpty { listOf("0.0.0.0/0", "::/0") }.joinToString(",")
        val dns = splitCsv(iface["dns"]).joinToString(",")
        val mtu = iface["mtu"]?.toIntOrNull()?.coerceIn(576, 1500) ?: WindscribeProfile.DEFAULT_WG_MTU
        val keepalive = peer["persistentkeepalive"]?.toIntOrNull()?.coerceIn(0, 3600) ?: 0
        val label = (nameHint?.takeIf { it.isNotBlank() } ?: comment ?: host).take(60)
        val idHash = md5Hex("$priv|$peerPub|$host:$port").take(12)
        return WindscribeProfile(
            serverId = "${WindscribeBuiltInServers.MANUAL_PREFIX}$idHash",
            countryCode = countryFromLabel(label).orEmpty(),
            cityName = label,
            hostname = host,
            ip3 = if (isIpLiteral(host)) host else "",
            wgPublicKey = peerPub,
            wgPort = port,
            inlinePrivateKey = priv,
            inlineAddresses = addrs.joinToString(","),
            inlinePresharedKey = psk,
            inlineAllowedIps = allowed,
            inlineDns = dns,
            inlineMtu = mtu,
            inlineKeepAlive = keepalive,
            isManualImport = true,
        )
    }

    private fun parseWgLink(link: String, nameHint: String?): WindscribeProfile {
        val normalized = link.trim().replaceFirst(Regex("(?i)^wg://"), "wireguard://")
        val uri = runCatching { URI(normalized) }.getOrElse { throw IllegalArgumentException(trRuntime("Malformed WireGuard link", "لینک WireGuard خراب است", "رابط WireGuard تالف", "Enlace WireGuard inválido", "Некорректная ссылка WireGuard", "WireGuard 链接格式错误")) }
        val query = (uri.rawQuery ?: "").split('&').filter { it.contains('=') }.associate {
            urlDecode(it.substringBefore('=')).lowercase() to urlDecode(it.substringAfter('='))
        }
        rejectAmnezia(query)
        val priv = urlDecode(uri.rawUserInfo ?: query["privatekey"] ?: query["secretkey"] ?: "")
            .trim().takeIf { isWgKey(it) } ?: throw IllegalArgumentException(trRuntime("Invalid private key in link", "کلید خصوصی در لینک معتبر نیست", "المفتاح الخاص في الرابط غير صالح", "Clave privada inválida en el enlace", "Неверный приватный ключ в ссылке", "链接中的私钥无效"))
        val host = uri.host?.removeSurrounding("[", "]").orEmpty().ifBlank {
            throw IllegalArgumentException(trRuntime("Missing server host in link", "آدرس سرور در لینک نیست", "عنوان الخادم مفقود في الرابط", "Falta el servidor en el enlace", "В ссылке нет адреса сервера", "链接中缺少服务器地址"))
        }
        val port = uri.port.takeIf { it in 1..65535 } ?: throw IllegalArgumentException(trRuntime("Missing server port in link", "پورت سرور در لینک نیست", "منفذ الخادم مفقود في الرابط", "Falta el puerto en el enlace", "В ссылке нет порта сервера", "链接中缺少端口"))
        val peerPub = (query["publickey"] ?: query["peerpublickey"]).orEmpty().trim().takeIf { isWgKey(it) }
            ?: throw IllegalArgumentException(trRuntime("Invalid PublicKey in link", "PublicKey در لینک معتبر نیست", "مفتاح PublicKey في الرابط غير صالح", "PublicKey inválido en el enlace", "Неверный PublicKey в ссылке", "链接中的 PublicKey 无效"))
        val psk = (query["presharedkey"] ?: query["psk"]).orEmpty().trim().also {
            if (it.isNotEmpty() && !isWgKey(it)) throw IllegalArgumentException(trRuntime("Invalid PresharedKey", "PresharedKey نامعتبر است", "مفتاح PresharedKey غير صالح", "PresharedKey inválido", "Неверный PresharedKey", "PresharedKey 无效"))
        }
        val addrs = splitCsv(query["address"] ?: query["ip"] ?: throw IllegalArgumentException(trRuntime("Missing Address in link", "Address در لینک نیست", "حقل Address مفقود في الرابط", "Falta Address en el enlace", "В ссылке нет Address", "链接中缺少 Address")))
            .map(::withCidrPrefix)
        val label = (uri.rawFragment?.let(::urlDecode)?.takeIf { it.isNotBlank() } ?: nameHint ?: host).take(60)
        val idHash = md5Hex("$priv|$peerPub|$host:$port").take(12)
        return WindscribeProfile(
            serverId = "${WindscribeBuiltInServers.MANUAL_PREFIX}$idHash",
            countryCode = countryFromLabel(label).orEmpty(),
            cityName = label,
            hostname = host,
            ip3 = if (isIpLiteral(host)) host else "",
            wgPublicKey = peerPub,
            wgPort = port,
            inlinePrivateKey = priv,
            inlineAddresses = addrs.joinToString(","),
            inlinePresharedKey = psk,
            inlineAllowedIps = splitCsv(query["allowedips"]).ifEmpty { listOf("0.0.0.0/0", "::/0") }.joinToString(","),
            inlineDns = splitCsv(query["dns"]).joinToString(","),
            inlineMtu = query["mtu"]?.toIntOrNull()?.coerceIn(576, 1500) ?: WindscribeProfile.DEFAULT_WG_MTU,
            inlineReserved = query["reserved"].orEmpty().trim(),
            inlineKeepAlive = query["keepalive"]?.toIntOrNull()?.coerceIn(0, 3600) ?: 0,
            isManualImport = true,
        )
    }

    private fun rejectAmnezia(kv: Map<String, String>) {
        val present = kv.filterKeys { it in AMNEZIA_KEYS }
        if (present.isEmpty()) return
        val neutral = present.all { (k, v) ->
            val n = v.trim().toLongOrNull()
            when (k) {
                "h1" -> n == 1L
                "h2" -> n == 2L
                "h3" -> n == 3L
                "h4" -> n == 4L
                "i1", "i2", "i3", "i4", "i5" -> v.isBlank()
                else -> n == 0L
            }
        }
        if (!neutral) {
            throw IllegalArgumentException(
                trRuntime(
                    "This is an AmneziaWG config (Jc/S1/H1…). Xray core supports standard WireGuard only.",
                    "این کانفیگ AmneziaWG است (Jc/S1/H1…). هسته‌ی Xray فقط WireGuard استاندارد را اجرا می‌کند.",
                    "هذا إعداد AmneziaWG (Jc/S1/H1…). نواة Xray تدعم WireGuard القياسي فقط.",
                    "Es una config AmneziaWG (Jc/S1/H1…). Xray solo admite WireGuard estándar.",
                    "Это конфиг AmneziaWG (Jc/S1/H1…). Ядро Xray поддерживает только стандартный WireGuard.",
                    "这是 AmneziaWG 配置（含 Jc/S1/H1 等）；Xray 核心仅支持标准 WireGuard。",
                ),
            )
        }
    }

    // ── Account/error mapping & failover execution ────────────────────────────────────────────

    private fun parseAccount(
        data: JsonObject,
        existingToken: String?,
        fallbackUsername: String,
        now: Long,
    ): WindscribeAccount {
        val hash = data.str("session_auth_hash") ?: existingToken.orEmpty()
        if (hash.isBlank()) {
            throw WindscribeException(
                WindscribeError.CONFIG,
                trRuntime(
                    "Windscribe returned an incomplete response; please retry.",
                    "Windscribe پاسخ ناقص داد؛ دوباره امتحان کنید.",
                    "أرجع Windscribe استجابة غير مكتملة؛ حاول مجددًا.",
                    "Windscribe devolvió una respuesta incompleta; reintenta.",
                    "Windscribe вернул неполный ответ; повторите попытку.",
                    "Windscribe 返回了不完整的响应；请重试。",
                ),
            )
        }
        val username = data.str("username").orEmpty().ifBlank { fallbackUsername }
        val id = data.str("user_id").orEmpty().ifBlank { username.ifBlank { hash.take(12) } }
        val alcList = (data["alc"] as? JsonArray)
            ?.mapNotNull { it.jsonPrimitiveOrNull()?.contentOrNull?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
        return WindscribeAccount(
            id = id,
            username = username,
            sessionAuthHash = hash,
            locHash = data.str("loc_hash").orEmpty(),
            email = data.str("email"),
            verified = (data.int("email_status") ?: 0) == 1,
            premium = (data.int("is_premium") ?: 0) == 1,
            status = data.int("status") ?: 1,
            quotaBytes = data.long("traffic_max"),
            usedBytes = data.long("traffic_used") ?: 0L,
            lastReset = data.str("last_reset"),
            alc = alcList,
            checkedAt = now,
            sessionValid = true,
        )
    }

    private fun mapApiError(code: Int, message: String): WindscribeException {
        val err = when (code) {
            ERR_SESSION_INVALID -> WindscribeError.SESSION_EXPIRED
            ERR_2FA_REQUIRED, ERR_2FA_INVALID -> WindscribeError.TWO_FA
            ERR_BAD_CAPTCHA -> WindscribeError.CAPTCHA
            ERR_BANNED -> WindscribeError.ACCOUNT_UNAVAILABLE
            ERR_WG_KEY_LIMIT, ERR_WG_PSK, ERR_WG_BAD_KEY, ERR_WG_NO_IP -> WindscribeError.CONFIG
            else -> WindscribeError.AUTH
        }
        return WindscribeException(err, WindscribeErrorMessages.errorFa(code, message))
    }

    private suspend fun executeApi(req: ApiRequest): Answer =
        executeRaw(req) { code, body -> parseAnswer(code, body) }

    private fun <T : Any> executeRaw(req: ApiRequest, accept: (Int, String) -> T?): T {
        val relaySetting = WindscribeRuntime.apiRelayUrl.value.trim()
        val (userProxy, customHttpsBase) = parseRelaySetting(relaySetting)
        if (!customHttpsBase.isNullOrBlank()) {
            val wire = toHttp(req, PRIMARY, nowSec(), customHttpsBase)
            val (code, body) = sendHttp(wire, acceptHeader = null, proxy = userProxy ?: Proxy.NO_PROXY)
            return accept(code, body) ?: throw WindscribeException(WindscribeError.NETWORK, "HTTP $code")
        }

        val initialProxy = userProxy ?: Proxy.NO_PROXY
        try {
            return runWithFailover(req, initialProxy, accept)
        } catch (e: WindscribeException) {
            if (userProxy == null && VpnManager.deviceVpnActive()) {
                val tunnelPort = VpnManager.activeSocksPort?.takeIf { it in 1..65535 }
                if (tunnelPort != null) {
                    log("direct routes failed; retrying through active tunnel")
                    val socks = Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", tunnelPort))
                    return runWithFailover(req, socks, accept)
                }
            }
            throw e
        }
    }

    private fun <T : Any> runWithFailover(req: ApiRequest, proxy: Proxy, accept: (Int, String) -> T?): T {
        val tried = mutableSetOf<String>()
        var lastErr: Throwable? = null
        val preferred = WindscribeRuntime.workingRoute.value
            .ifBlank { WindscribeRuntime.activeAccount()?.workingRoute.orEmpty() }
            .takeIf { it.isNotBlank() }

        val staticRoutes = listOf(PRIMARY, BACKUP) + FRONTED
        val initialOrder = buildList {
            preferred?.let { p ->
                if (p.startsWith("dyn:")) add(dynamicRoute(p.removePrefix("dyn:")))
                else staticRoutes.firstOrNull { it.id == p }?.let(::add)
            }
            add(PRIMARY)
            add(BACKUP)
        }

        fun tryRoute(route: Route): T? {
            if (!tried.add(route.id)) return null
            val wire = toHttp(req, route, nowSec())
            val result = runCatching {
                val (code, body) = sendHttp(wire, acceptHeader = null, proxy = proxy)
                val parsed = accept(code, body)
                val errSuffix = (parsed as? Answer.Error)?.let { " errorCode=${it.code}" }.orEmpty()
                log("$req via ${route.id}: HTTP $code$errSuffix${if (parsed == null) " (not an API answer)" else ""}")
                parsed ?: throw IOException("route ${route.id}: HTTP $code")
            }
            result.exceptionOrNull()?.let { ex ->
                if (ex is CancellationException) throw ex
                lastErr = ex
                if (ex !is IOException || ex.message?.startsWith("route ") != true) {
                    log("$req via ${route.id}: ${ex.javaClass.simpleName} ${ex.message.orEmpty().take(80)}")
                }
            }
            val ok = result.getOrNull() ?: return null
            if (preferred != route.id) {
                WindscribeRuntime.setWorkingRoute(route.id)
            }
            return ok
        }

        for (r in initialOrder) tryRoute(r)?.let { return it }
        resolveDynamicDomain(proxy)?.let { dyn -> tryRoute(dynamicRoute(dyn))?.let { return it } }
        for (r in FRONTED) tryRoute(r)?.let { return it }

        val cause = lastErr
        if (cause is java.net.UnknownHostException) {
            throw WindscribeException(
                WindscribeError.NETWORK,
                trRuntime(
                    "Could not resolve Windscribe host (DNS); check your internet.",
                    "نام سرور Windscribe پیدا نشد (DNS)؛ اینترنت را بررسی کنید.",
                    "تعذر حل عنوان خادم Windscribe (DNS)؛ تحقق من الإنترنت.",
                    "No se resolvió el host de Windscribe (DNS); revisa tu conexión.",
                    "Не удалось определить адрес Windscribe (DNS); проверьте интернет.",
                    "无法解析 Windscribe 域名 (DNS)；请检查网络。",
                ),
            )
        }
        if (cause is java.net.SocketTimeoutException || cause is java.io.InterruptedIOException) {
            throw WindscribeException(
                WindscribeError.NETWORK,
                trRuntime(
                    "Windscribe timed out; network is slow or blocked. Retry again.",
                    "زمان پاسخ Windscribe تمام شد؛ شبکه کند است یا مسدود. دوباره امتحان کنید.",
                    "انتهت مهلة استجابة Windscribe؛ الشبكة بطيئة أو محجوبة. أعد المحاولة.",
                    "Tiempo de espera agotado en Windscribe; red lenta o bloqueada.",
                    "Таймаут Windscribe; сеть медленная или заблокирована.",
                    "Windscribe 响应超时；网络较慢或受阻，请重试。",
                ),
            )
        }
        throw WindscribeException(WindscribeError.NETWORK, WindscribeErrorMessages.UNREACHABLE_FA)
    }

    private fun resolveDynamicDomain(proxy: Proxy): String? {
        for (url in DOH_URLS) {
            val wire = HttpWire("GET", url, hostHeader = null, body = null, bearer = null)
            val domain = runCatching {
                val (code, body) = sendHttp(wire, acceptHeader = "application/dns-json", proxy = proxy)
                if (code in 200..299) parseDoh(body) else null
            }.getOrNull()
            if (domain != null) return domain
        }
        return null
    }

    private fun sendHttp(wire: HttpWire, acceptHeader: String?, proxy: Proxy): Pair<Int, String> {
        val url = URL(wire.url)
        if (wire.hostHeader != null || proxy.type() == Proxy.Type.SOCKS || (proxy == Proxy.NO_PROXY && VpnManager.deviceVpnActive())) {
            return sendHttp1TlsSocket(wire, url, acceptHeader, proxy)
        }
        val conn = (if (proxy != Proxy.NO_PROXY) url.openConnection(proxy) else url.openConnection()) as HttpURLConnection
        try {
            conn.requestMethod = wire.method
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", acceptHeader ?: "application/json")
            wire.bearer?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            if (wire.body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                conn.outputStream.use { it.write(wire.body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.let { readLimited(it) }.orEmpty()
            return code to text
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /**
     * HTTP/1.1 TLS socket transport supporting SNI + custom `Host` header for Fastly domain fronting
     * (without OkHttp HTTP/2 `:authority` or HttpURLConnection restricted `Host` interference) and
     * direct SOCKS5 / active-tunnel routing.
     */
    private fun sendHttp1TlsSocket(
        wire: HttpWire,
        url: URL,
        acceptHeader: String?,
        proxy: Proxy,
    ): Pair<Int, String> {
        val port = if (url.port > 0) url.port else 443
        val rawSocket: Socket = when {
            proxy.type() == Proxy.Type.SOCKS -> {
                val addr = proxy.address() as InetSocketAddress
                Socket().also { sock ->
                    sock.tcpNoDelay = true
                    sock.soTimeout = READ_TIMEOUT_MS
                    sock.connect(InetSocketAddress(addr.hostString, addr.port), CONNECT_TIMEOUT_MS)
                    socks5Connect(sock, url.host, port)
                }
            }
            VpnManager.deviceVpnActive() && VpnNet.socketFactoryProvider != null -> {
                val sf = VpnNet.socketFactoryProvider?.invoke()
                val sock = sf?.createSocket() ?: Socket()
                val resolved = VpnNet.hostResolver?.invoke(url.host)?.firstOrNull() ?: InetAddress.getByName(url.host)
                sock.also {
                    it.tcpNoDelay = true
                    it.soTimeout = READ_TIMEOUT_MS
                    it.connect(InetSocketAddress(resolved, port), CONNECT_TIMEOUT_MS)
                }
            }
            else -> Socket().also { sock ->
                sock.tcpNoDelay = true
                sock.soTimeout = READ_TIMEOUT_MS
                sock.connect(InetSocketAddress(url.host, port), CONNECT_TIMEOUT_MS)
            }
        }

        val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val sslSocket = sslFactory.createSocket(rawSocket, url.host, port, true) as SSLSocket
        try {
            sslSocket.sslParameters = sslSocket.sslParameters.apply {
                serverNames = listOf(SNIHostName(url.host))
                endpointIdentificationAlgorithm = "HTTPS"
            }
            sslSocket.soTimeout = READ_TIMEOUT_MS
            sslSocket.startHandshake()

            val reqPath = buildString {
                append(url.path.ifBlank { "/" })
                if (!url.query.isNullOrBlank()) append('?').append(url.query)
            }
            val bodyBytes = wire.body?.toByteArray(StandardCharsets.UTF_8)
            val headers = buildString {
                append(wire.method).append(' ').append(reqPath).append(" HTTP/1.1\r\n")
                append("Host: ").append(wire.hostHeader ?: url.host).append("\r\n")
                append("User-Agent: ").append(USER_AGENT).append("\r\n")
                append("Accept: ").append(acceptHeader ?: "application/json").append("\r\n")
                append("Connection: close\r\n")
                wire.bearer?.let { append("Authorization: Bearer ").append(it).append("\r\n") }
                if (bodyBytes != null) {
                    append("Content-Type: application/x-www-form-urlencoded; charset=utf-8\r\n")
                    append("Content-Length: ").append(bodyBytes.size).append("\r\n")
                }
                append("\r\n")
            }
            val out = sslSocket.outputStream
            out.write(headers.toByteArray(Charsets.US_ASCII))
            if (bodyBytes != null) out.write(bodyBytes)
            out.flush()

            val inp = BufferedInputStream(sslSocket.inputStream, 8192)
            val headerLines = mutableListOf<String>()
            val statusLine = readHeaderLine(inp) ?: throw IOException("Empty HTTP response")
            val code = statusLine.split(' ').getOrNull(1)?.toIntOrNull()
                ?: throw IOException("Invalid HTTP status: $statusLine")
            while (true) {
                val line = readHeaderLine(inp) ?: break
                if (line.isEmpty()) break
                headerLines += line
            }
            val chunked = headerLines.any {
                it.startsWith("Transfer-Encoding:", ignoreCase = true) && it.contains("chunked", ignoreCase = true)
            }
            val contentLen = headerLines
                .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                ?.substringAfter(':')?.trim()?.toIntOrNull()
            val bodyText = when {
                chunked -> readChunkedBody(inp)
                contentLen != null && contentLen >= 0 -> readExactLimited(inp, contentLen)
                else -> readLimited(inp)
            }
            return code to bodyText
        } finally {
            runCatching { sslSocket.close() }
            runCatching { rawSocket.close() }
        }
    }

    private fun socks5Connect(sock: Socket, host: String, port: Int) {
        val out = sock.getOutputStream()
        val inp = sock.getInputStream()
        out.write(byteArrayOf(0x05, 0x01, 0x00))
        out.flush()
        val greet = readBytesExact(inp, 2)
        if (greet[0] != 0x05.toByte() || greet[1] != 0x00.toByte()) throw IOException("SOCKS5 auth refused")
        val hostBytes = host.toByteArray(Charsets.US_ASCII)
        val req = ByteArray(7 + hostBytes.size).apply {
            this[0] = 0x05; this[1] = 0x01; this[2] = 0x00; this[3] = 0x03
            this[4] = hostBytes.size.toByte()
            System.arraycopy(hostBytes, 0, this, 5, hostBytes.size)
            this[5 + hostBytes.size] = ((port ushr 8) and 0xFF).toByte()
            this[6 + hostBytes.size] = (port and 0xFF).toByte()
        }
        out.write(req)
        out.flush()
        val head = readBytesExact(inp, 4)
        if (head[1] != 0x00.toByte()) throw IOException("SOCKS5 connect failed (${head[1].toInt() and 0xFF})")
        when (head[3].toInt() and 0xFF) {
            0x01 -> readBytesExact(inp, 6)
            0x04 -> readBytesExact(inp, 18)
            0x03 -> readBytesExact(inp, (readBytesExact(inp, 1)[0].toInt() and 0xFF) + 2)
            else -> throw IOException("SOCKS5 bad ATYP")
        }
    }

    private fun readHeaderLine(inp: InputStream): String? {
        val sb = StringBuilder(128)
        while (sb.length < 8192) {
            val b = inp.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString()
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun readChunkedBody(inp: InputStream): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readHeaderLine(inp) ?: break
            val size = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) break
            var remaining = size
            val buf = ByteArray(minOf(remaining, 8192))
            while (remaining > 0) {
                val n = inp.read(buf, 0, minOf(remaining, buf.size))
                if (n < 0) break
                val take = n.coerceAtMost(MAX_BODY_BYTES - out.size())
                if (take > 0) out.write(buf, 0, take)
                remaining -= n
            }
            readHeaderLine(inp) // consume trailing CRLF after chunk
            if (out.size() >= MAX_BODY_BYTES) break
        }
        return out.toByteArray().decodeToString()
    }

    private fun readExactLimited(inp: InputStream, totalLen: Int): String {
        val cap = totalLen.coerceAtMost(MAX_BODY_BYTES)
        val out = ByteArrayOutputStream(cap)
        val buf = ByteArray(8192)
        var left = totalLen
        while (left > 0) {
            val n = inp.read(buf, 0, minOf(left, buf.size))
            if (n < 0) break
            val take = n.coerceAtMost(MAX_BODY_BYTES - out.size())
            if (take > 0) out.write(buf, 0, take)
            left -= n
            if (out.size() >= MAX_BODY_BYTES) break
        }
        return out.toByteArray().decodeToString()
    }

    private fun readLimited(inp: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < MAX_BODY_BYTES) {
            val n = inp.read(buf, 0, minOf(buf.size, MAX_BODY_BYTES - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray().decodeToString()
    }

    private fun readBytesExact(inp: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = inp.read(buf, off, count - off)
            if (n <= 0) throw EOFException("Unexpected EOF")
            off += n
        }
        return buf
    }

    private fun parseRelaySetting(raw: String): Pair<Proxy?, String?> {
        if (raw.isBlank()) return null to null
        val lower = raw.lowercase()
        if (lower.startsWith("socks5://") || lower.startsWith("socks://") || lower.startsWith("http://")) {
            val uri = runCatching { URI(raw) }.getOrNull()
            val host = uri?.host
            val port = uri?.port?.takeIf { it in 1..65535 }
            if (!host.isNullOrBlank() && port != null) {
                val type = if (lower.startsWith("http://")) Proxy.Type.HTTP else Proxy.Type.SOCKS
                return Proxy(type, InetSocketAddress.createUnresolved(host, port)) to null
            }
        }
        if (lower.startsWith("https://")) return null to raw
        return null to null
    }

    private fun splitEndpoint(raw: String): Pair<String, Int> {
        val s = raw.trim()
        val host: String
        val port: String
        if (s.startsWith("[")) {
            val close = s.indexOf(']')
            require(close >= 0) { trRuntime("Invalid Endpoint: $s", "Endpoint نامعتبر: $s", "نقطة نهاية غير صالحة: $s", "Endpoint inválido: $s", "Неверный Endpoint: $s", "无效的 Endpoint: $s") }
            host = s.substring(1, close)
            port = s.substring(close + 1).removePrefix(":")
        } else {
            val colon = s.lastIndexOf(':')
            require(colon > 0 && s.count { it == ':' } == 1) { trRuntime("Invalid Endpoint: $s", "Endpoint نامعتبر: $s", "نقطة نهاية غير صالحة: $s", "Endpoint inválido: $s", "Неверный Endpoint: $s", "无效的 Endpoint: $s") }
            host = s.substring(0, colon)
            port = s.substring(colon + 1)
        }
        val p = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: throw IllegalArgumentException(trRuntime("Invalid Endpoint port", "پورت Endpoint نامعتبر است", "منفذ Endpoint غير صالح", "Puerto de Endpoint inválido", "Неверный порт Endpoint", "Endpoint 端口无效"))
        require(host.isNotBlank() && host.none { it.isWhitespace() }) { trRuntime("Invalid Endpoint: $s", "Endpoint نامعتبر: $s", "نقطة نهاية غير صالحة: $s", "Endpoint inválido: $s", "Неверный Endpoint: $s", "无效的 Endpoint: $s") }
        return host to p
    }

    private fun splitCsv(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun withCidrPrefix(addr: String): String {
        val a = addr.trim()
        if ('/' in a) return a
        return if (':' in a) "$a/128" else "$a/32"
    }

    private fun urlDecode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    private fun countryFromLabel(label: String): String? {
        val code = Regex("^([A-Za-z]{2})[-_ #]").find(label.trim())?.groupValues?.get(1)?.uppercase()
        return code?.takeIf { it in Locale.getISOCountries() }
    }

    private fun isIpLiteral(host: String): Boolean {
        val h = host.trim().removeSurrounding("[", "]")
        if (':' in h) return true
        val parts = h.split('.')
        return parts.size == 4 && parts.all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
    }

    private fun nowSec(): Long = currentTimeMillis() / 1000L

    private fun log(line: String) {
        runCatching { LogBus.append("I/windscribe [Windscribe] $line") }
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun sha256Hex(input: String): String =
        MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun JsonElement.jsonPrimitiveOrNull(): JsonPrimitive? = this as? JsonPrimitive

    private fun JsonObject.str(key: String): String? {
        val p = this[key] as? JsonPrimitive ?: return null
        return if (p.isString) p.content.takeIf { it.isNotBlank() }
        else p.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
    }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull ?: str(key)?.toIntOrNull()

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
            ?: str(key)?.toLongOrNull()
            ?: str(key)?.toDoubleOrNull()?.toLong()
}
