package dev.valid7996.narcicgeteway.domain.proton

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.httpJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.random.Random

/**
 * Proton VPN API client + WireGuard `.conf` importer + Stealth relay factory.
 * Derives Proton's Ed25519 -> X25519 twin keypair using BouncyCastle (`Ed25519PrivateKeyParameters`
 * clamped SHA-512 prefix, matching Proton WebClients `getX25519PrivateKey` byte for byte).
 */
class JvmProtonActions(
    private val repository: ConfigRepository,
    private val socksPortProvider: () -> Int?,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun installHooks() {
        ProtonRuntime.takeFromCookiesAction = { uid, cookieHeader, appVersion, ua ->
            takeFromSession(uid = uid, cookieHeader = cookieHeader, appVersion = appVersion, userAgent = ua)
        }
        ProtonRuntime.importConfAction = { confText, fileName ->
            importWireGuardConf(confText = confText, fileName = fileName)
        }
        ProtonRuntime.signOutAction = { signOut() }
        ProtonRuntime.startRelayAction = { profile ->
            val socksPort = activeProxyPort()
            ProtonStealthRelay(
                proton = profile,
                mode = ProtonRuntime.settings.value.transportMode,
                socksProxyPort = socksPort,
            )
        }
    }

    fun importWireGuardConf(confText: String, fileName: String? = null): Result<ProtonProfile> = runCatching {
        val parsed = ProtonBuiltInServers.parseWireGuardConf(confText, fallbackName = fileName)
            ?: throw IllegalArgumentException("فایل .conf معتبر WireGuard Proton نبود")
        repository.upsertProtonServers(listOf(parsed))
        parsed
    }

    fun signOut() {
        repository.clearProtonServers()
        ProtonRuntime.updateSettings {
            it.copy(accountKey = null, signedInLabel = null)
        }
    }

    suspend fun takeFromSession(
        uid: String?,
        cookieHeader: String,
        appVersion: String = FALLBACK_VERSION,
        userAgent: String = DEFAULT_UA,
    ): Result<ProtonTakeOutcome> = runCatching {
        ProtonRuntime.setSyncing(true)
        try {
            val uids = buildList {
                if (!uid.isNullOrBlank()) add(uid.trim())
                parseAuthUidsFromCookie(cookieHeader).forEach { if (it !in this) add(it) }
            }
            require(uids.isNotEmpty()) { "سشن AUTH-* در کوکی یافت نشد؛ ابتدا وارد حساب Proton شوید" }

            val socksPort = activeProxyPort()
            val cleanVersion = appVersion.trim().ifBlank { FALLBACK_VERSION }

            var foundUid: String? = null
            var vpnResp: JsonObject? = null
            var lastErr: Throwable? = null

            for (candidateUid in uids) {
                val res = runCatching {
                    apiGet("vpn/v2", candidateUid, cookieHeader, cleanVersion, userAgent, socksPort)
                }
                if (res.isSuccess) {
                    foundUid = candidateUid
                    vpnResp = res.getOrThrow()
                    break
                } else {
                    lastErr = res.exceptionOrNull()
                }
            }

            val activeUid = foundUid
                ?: throw IllegalStateException(lastErr?.message ?: "نشست Proton منقضی شده است؛ دوباره وارد شوید")
            val maxTier = vpnResp?.obj("VPN")?.int("MaxTier") ?: 0
            val flags = runCatching {
                apiGet("vpn/v2/clientconfig", activeUid, cookieHeader, cleanVersion, userAgent, socksPort)
                    .obj("FeatureFlags")
            }.getOrNull()

            val logicalsResp = apiGet("vpn/v1/logicals?WithIpV6=1", activeUid, cookieHeader, cleanVersion, userAgent, socksPort)
            val logicals = logicalsResp.arr("LogicalServers") ?: JsonArray(emptyList())
            val v6Map = extractV6Map(logicals)

            val now = System.currentTimeMillis()
            val curKey = ProtonRuntime.settings.value.accountKey?.takeIf { k ->
                k.expiresAt == 0L || k.expiresAt * 1000L - now > RENEW_BEFORE_MS
            }
            val existingIps = if (curKey != null) {
                repository.profiles.value.mapNotNull { it.protonSettings()?.entryIp }.toSet()
            } else {
                emptySet()
            }

            val picks = pickFreeServers(logicals, maxTier = maxTier, have = existingIps, max = MAX_SERVERS)
            if (picks.isEmpty() && curKey != null) {
                val total = repository.profiles.value.count { it.isProton }
                ProtonRuntime.updateSettings {
                    it.copy(
                        ipv6ByIpv4 = it.ipv6ByIpv4 + v6Map,
                        lastSyncedAt = now,
                        signedInLabel = "حساب Proton ($total سرور)",
                    )
                }
                return@runCatching ProtonTakeOutcome(0, total, "همه سرورهای رایگان Proton از قبل همگام بودند")
            }

            val firstPick = picks.firstOrNull()
                ?: throw IllegalStateException("سرور فعالی برای این حساب Proton پیدا نشد")

            val activeKey = curKey ?: run {
                val kp = generateProtonKeyPair()
                val certBody = buildJsonObject {
                    put("ClientPublicKey", Base64.getEncoder().encodeToString(kp.ed25519Public))
                    put("Mode", "persistent")
                    put("DeviceName", ProtonBuiltInServers.DEVICE_NAME)
                    put("Features", buildFeaturesJson(flags, firstPick))
                }.toString()
                val certRes = apiPost("vpn/v1/certificate", activeUid, cookieHeader, cleanVersion, userAgent, certBody, socksPort)
                ProtonAccountKey(
                    privateKey = Base64.getEncoder().encodeToString(kp.x25519Private),
                    expiresAt = certRes["ExpirationTime"]?.jsonPrimitive?.longOrNull ?: 0L,
                    registeredAt = now,
                    uid = activeUid,
                )
            }

            val imported = picks.map { p ->
                ProtonProfile(
                    logicalName = p.name,
                    countryCode = p.countryCode,
                    entryIp = p.ip,
                    entryIpv6 = p.ipv6 ?: v6Map[p.ip],
                    wgPublicKey = p.publicKey,
                    privateKey = activeKey.privateKey,
                    wgPort = 51820,
                    label = p.label,
                    score = p.score,
                    load = p.load,
                )
            }

            val addedCount = repository.upsertProtonServers(
                servers = imported,
                replaceExisting = curKey == null,
            )
            val totalCount = repository.profiles.value.count { it.isProton }
            ProtonRuntime.updateSettings {
                it.copy(
                    accountKey = activeKey,
                    ipv6ByIpv4 = it.ipv6ByIpv4 + v6Map,
                    signedInLabel = "حساب Proton ($totalCount سرور)",
                    lastSyncedAt = now,
                )
            }
            ProtonTakeOutcome(
                addedOrUpdated = addedCount,
                totalCount = totalCount,
                messageFa = "$totalCount سرور رایگان Proton همگام‌سازی شد",
            )
        } catch (e: Exception) {
            LogBus.append("W/ProtonSync failed: ${e.message}")
            throw e
        } finally {
            ProtonRuntime.setSyncing(false)
        }
    }

    private suspend fun apiGet(
        path: String,
        uid: String,
        cookies: String,
        version: String,
        ua: String,
        socksPort: Int?,
    ): JsonObject = executeApi("GET", path, uid, cookies, version, ua, null, socksPort)

    private suspend fun apiPost(
        path: String,
        uid: String,
        cookies: String,
        version: String,
        ua: String,
        body: String,
        socksPort: Int?,
    ): JsonObject = executeApi("POST", path, uid, cookies, version, ua, body, socksPort)

    private suspend fun executeApi(
        method: String,
        path: String,
        uid: String,
        cookies: String,
        version: String,
        ua: String,
        body: String?,
        socksPort: Int?,
    ): JsonObject {
        val headers = buildMap {
            put("x-pm-uid", uid)
            put("x-pm-appversion", "$CLIENT_ID@$version")
            put("Accept", "application/vnd.protonmail.v1+json")
            put("Cookie", cookies)
            put("User-Agent", ua)
            if (body != null) put("Content-Type", "application/json;charset=utf-8")
        }
        val res = httpJson(
            method = method,
            url = "$BASE_API/$path",
            headers = headers,
            body = body,
            connectTimeoutMs = 20_000,
            readTimeoutMs = 30_000,
            socksPort = socksPort,
        )
        val obj = runCatching { json.parseToJsonElement(res.body).jsonObject }.getOrNull()
            ?: throw IllegalStateException("پاسخ نامعتبر از سرور Proton")
        val code = obj["Code"]?.jsonPrimitive?.intOrNull ?: 0
        if (code != 1000 && code != 1001) {
            val errMsg = obj.str("Error").ifBlank { "HTTP ${res.code} (code $code)" }
            throw IllegalStateException(errMsg)
        }
        return obj
    }

    data class ProtonPick(
        val name: String,
        val countryCode: String,
        val ip: String,
        val ipv6: String?,
        val publicKey: String,
        val label: String,
        val score: Double,
        val load: Int,
    )

    fun pickFreeServers(
        logicals: JsonArray,
        maxTier: Int,
        have: Set<String>,
        max: Int,
        random: Random = Random.Default,
    ): List<ProtonPick> {
        val usable = logicals.mapNotNull { el ->
            val l = el as? JsonObject ?: return@mapNotNull null
            val tier = l.int("Tier") ?: Int.MAX_VALUE
            val features = l.int("Features") ?: 0
            val status = l.int("Status") ?: 1
            if (tier > maxTier || (features and 3) != 0 || status == 0) return@mapNotNull null
            val servers = l.arr("Servers") ?: return@mapNotNull null
            val withKey = servers.mapNotNull { s -> s as? JsonObject }
                .filter { s -> s.str("X25519PublicKey").isNotBlank() && s.str("EntryIP").isNotBlank() }
            if (withKey.isEmpty() || withKey.any { it.str("EntryIP") in have }) return@mapNotNull null
            l to withKey
        }.sortedBy { it.first["Score"]?.jsonPrimitive?.doubleOrNull ?: Double.MAX_VALUE }

        val byCountry = LinkedHashMap<String, MutableList<Pair<JsonObject, List<JsonObject>>>>()
        for (item in usable) {
            byCountry.getOrPut(item.first.str("ExitCountry")) { ArrayList() } += item
        }
        val out = ArrayList<ProtonPick>()
        var round = 0
        while (out.size < max) {
            var any = false
            for (list in byCountry.values) {
                val (l, servers) = list.getOrNull(round) ?: continue
                val online = servers.filter { (it.int("Status") ?: 1) != 0 }.ifEmpty { servers }
                val v6Capable = online.filter { it.str("EntryIPv6").isNotBlank() }.ifEmpty { online }
                val picked = v6Capable[random.nextInt(v6Capable.size)]
                out += ProtonPick(
                    name = l.str("Name"),
                    countryCode = l.str("ExitCountry"),
                    ip = picked.str("EntryIP"),
                    ipv6 = picked.str("EntryIPv6").ifBlank { null },
                    publicKey = picked.str("X25519PublicKey"),
                    label = picked.str("Label"),
                    score = l["Score"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    load = l.int("Load") ?: 0,
                )
                any = true
                if (out.size >= max) break
            }
            if (!any) break
            round++
        }
        return out
    }

    private fun extractV6Map(logicals: JsonArray): Map<String, String> {
        val out = HashMap<String, String>()
        for (el in logicals) {
            val servers = (el as? JsonObject)?.arr("Servers") ?: continue
            for (sel in servers) {
                val s = sel as? JsonObject ?: continue
                val v4 = s.str("EntryIP")
                val v6 = s.str("EntryIPv6")
                if (v4.isNotBlank() && v6.isNotBlank()) out[v4] = v6
            }
        }
        return out
    }

    private fun buildFeaturesJson(flags: JsonObject?, pick: ProtonPick): JsonObject = buildJsonObject {
        if (pick.label.isNotBlank()) put("Bouncing", pick.label)
        if (flags?.truthy("PortForwarding") == true) put("PortForwarding", false)
        if (flags?.truthy("VpnAccelerator") == true) put("SplitTCP", true)
        put("peerName", pick.name)
        put("peerIp", pick.ip)
        put("peerPublicKey", pick.publicKey)
        put("platform", "Android")
    }

    data class ProtonKeyPair(val ed25519Public: ByteArray, val x25519Private: ByteArray)

    fun generateProtonKeyPair(seed: ByteArray? = null): ProtonKeyPair {
        val privParams = if (seed != null) {
            require(seed.size == 32)
            Ed25519PrivateKeyParameters(seed, 0)
        } else {
            val gen = Ed25519KeyPairGenerator()
            gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
            gen.generateKeyPair().private as Ed25519PrivateKeyParameters
        }
        val pubParams: Ed25519PublicKeyParameters = privParams.generatePublicKey()
        val rawSeed = privParams.encoded
        val digest = MessageDigest.getInstance("SHA-512").digest(rawSeed).copyOf(32)
        digest[0] = (digest[0].toInt() and 0xf8).toByte()
        digest[31] = ((digest[31].toInt() and 0x7f) or 0x40).toByte()
        return ProtonKeyPair(ed25519Public = pubParams.encoded, x25519Private = digest)
    }

    fun parseAuthUidsFromCookie(cookieHeader: String): List<String> =
        cookieHeader.split(';')
            .map { it.trim().substringBefore('=') }
            .filter { it.startsWith("AUTH-") && it.length > 5 }
            .map { it.removePrefix("AUTH-") }
            .distinct()

    private fun activeProxyPort(): Int? =
        if (VpnManager.deviceVpnActive() || VpnManager.status.value.state == ConnectionState.Connected) {
            socksPortProvider()
        } else {
            null
        }

    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.arr(k: String): JsonArray? = this[k] as? JsonArray
    private fun JsonObject.str(k: String): String =
        runCatching { (this[k] as? JsonPrimitive)?.content }.getOrNull().orEmpty().trim()
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.truthy(k: String): Boolean {
        val p = this[k] as? JsonPrimitive ?: return false
        p.booleanOrNull?.let { return it }
        p.doubleOrNull?.let { return it != 0.0 }
        val s = p.content
        return s.isNotEmpty() && s != "0" && !s.equals("false", ignoreCase = true)
    }

    companion object {
        private const val BASE_API = "https://account.protonvpn.com/api"
        private const val CLIENT_ID = "web-vpn-settings"
        const val FALLBACK_VERSION = "5.0.421.0"
        private const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36"
        private const val MAX_SERVERS = 150
        private const val RENEW_BEFORE_MS = 3L * 24 * 3600_000L
    }
}
