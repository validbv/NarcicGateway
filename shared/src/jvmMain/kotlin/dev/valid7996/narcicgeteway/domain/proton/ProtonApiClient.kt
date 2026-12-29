package dev.valid7996.narcicgeteway.domain.proton

import dev.valid7996.narcicgeteway.core.ConnectStage
import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.LocalPorts
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.DohResolve
import dev.valid7996.narcicgeteway.platform.HttpTextResponse
import dev.valid7996.narcicgeteway.platform.httpJson
import dev.valid7996.narcicgeteway.platform.rawHttpExchange
import dev.valid7996.narcicgeteway.platform.rawHttpViaSocks
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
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
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/**
 * Proton VPN API client + WireGuard `.conf` importer + Stealth relay factory.
 * Derives Proton's Ed25519 -> X25519 twin keypair using BouncyCastle (`Ed25519PrivateKeyParameters`
 * clamped SHA-512 prefix, matching Proton WebClients `getX25519PrivateKey` byte for byte).
 *
 * Two auth flavours share one server-sync path:
 * - account: WebView session cookie (`AUTH-*`) against the web settings API;
 * - guest: credentialless session (official Android "Continue as guest" flow:
 *   `POST auth/v4/sessions` -> `POST auth/v4/credentialless` with the device
 *   challenge frame) against `api.proton.me`, Bearer-authenticated, Tier 0 only.
 *   The official app restricts free-server choice client-side (fastest/random
 *   with a cooldown); here the synced Tier-0 servers are selectable in the
 *   normal server list, as the user explicitly requested. Paid tiers are
 *   never listed for guest, and the guest certificate is bound server-side to
 *   the free tier regardless of which free server is picked.
 */
class JvmProtonActions(
    private val repository: ConfigRepository,
    private val socksPortProvider: () -> Int?,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Last tunnel SOCKS port that actually carried a Proton request. */
    @Volatile
    private var lastGoodSocksPort: Int? = null

    /** Proton API failure with enough shape to decide refresh/retry vs. stop. */
    class ProtonApiException(
        message: String,
        val httpCode: Int = 0,
        val apiCode: Int = 0,
        val humanVerification: Boolean = false,
    ) : IllegalStateException(message) {
        val rateLimited: Boolean get() = httpCode == 429
        val authExpired: Boolean
            get() = httpCode == 401 || apiCode in setOf(401, 403, 10013, 10014, 10015)
    }

    private sealed interface ProtonAuth {
        val uid: String
        fun authHeaders(version: String): Map<String, String>
    }

    private data class CookieAuth(
        override val uid: String,
        val cookies: String,
    ) : ProtonAuth {
        override fun authHeaders(version: String): Map<String, String> = mapOf(
            "x-pm-uid" to uid,
            "x-pm-appversion" to "web-vpn-settings@$version",
            "Cookie" to cookies,
        )
    }

    /** Guest/unauthenticated-session Bearer auth as the official Android app sends it. */
    private data class BearerAuth(
        override val uid: String,
        val accessToken: String,
    ) : ProtonAuth {
        override fun authHeaders(version: String): Map<String, String> = buildMap {
            put("x-pm-uid", uid)
            put("x-pm-appversion", "android-vpn@5.15.95.5+play")
            put("x-pm-apiversion", "4")
            put("x-pm-locale", Locale.getDefault().toLanguageTag().replace('-', '_'))
            if (accessToken.isNotBlank()) put("Authorization", "Bearer $accessToken")
        }
    }

    fun installHooks() {
        ProtonRuntime.takeFromCookiesAction = { uid, cookieHeader, appVersion, ua ->
            takeFromSession(uid = uid, cookieHeader = cookieHeader, appVersion = appVersion, userAgent = ua)
        }
        ProtonRuntime.takeAsGuestAction = { takeAsGuest() }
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
            ?: throw IllegalArgumentException(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Not a valid Proton WireGuard .conf file",
                    fa = "فایل .conf معتبر WireGuard Proton نبود",
                    ar = "ملف .conf غير صالح لـ Proton WireGuard",
                    es = "No es un archivo .conf válido de Proton WireGuard",
                    ru = "Недопустимый файл .conf Proton WireGuard",
                    zh = "不是有效的 Proton WireGuard .conf 文件",
                ),
            )
        repository.upsertProtonServers(listOf(parsed))
        parsed
    }

    fun signOut() {
        repository.clearProtonServers()
        ProtonRuntime.updateSettings {
            it.copy(accountKey = null, signedInLabel = null, guestMode = false, guestSession = null)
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
            require(uids.isNotEmpty()) {
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "AUTH-* session cookie not found; sign in to Proton first",
                    fa = "سشن AUTH-* در کوکی یافت نشد؛ ابتدا وارد حساب Proton شوید",
                    ar = "لم يتم العثور على جلسة AUTH-*؛ سجّل الدخول إلى Proton أولاً",
                    es = "No se encontró la cookie de sesión AUTH-*; inicia sesión en Proton primero",
                    ru = "Сессия AUTH-* не найдена в cookie; сначала войдите в Proton",
                    zh = "未在 Cookie 中找到 AUTH-* 会话；请先登录 Proton",
                )
            }

            val socksPort = activeProxyPort()
            val cleanVersion = appVersion.trim().ifBlank { FALLBACK_VERSION }

            var foundUid: String? = null
            var foundBaseApi = BASE_API
            var foundCookies = cookieHeader
            var vpnResp: JsonObject? = null
            var lastErr: Throwable? = null

            outer@ for (candidateUid in uids) {
                val scopedCookies = cookieHeaderForUid(cookieHeader, candidateUid)
                for (baseApi in API_BASES) {
                    val res = runCatching {
                        apiGet("vpn/v2", candidateUid, scopedCookies, cleanVersion, userAgent, socksPort, baseApi)
                    }
                    if (res.isSuccess) {
                        foundUid = candidateUid
                        foundBaseApi = baseApi
                        foundCookies = scopedCookies
                        vpnResp = res.getOrThrow()
                        break@outer
                    } else {
                        lastErr = res.exceptionOrNull()
                    }
                }
            }

            val activeUid = foundUid
                ?: throw IllegalStateException(
                    lastErr?.message ?: dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Proton session expired; please sign in again",
                        fa = "نشست Proton منقضی شده است؛ دوباره وارد شوید",
                        ar = "انتهت صلاحية جلسة Proton؛ يرجى تسجيل الدخول مجدداً",
                        es = "La sesión de Proton ha caducado; vuelve a iniciar sesión",
                        ru = "Сессия Proton истекла; войдите заново",
                        zh = "Proton 会话已过期；请重新登录",
                    ),
                )
            syncServers(
                auth = CookieAuth(activeUid, foundCookies),
                baseApi = foundBaseApi,
                version = cleanVersion,
                userAgent = userAgent,
                socksPort = socksPort,
                guest = false,
                prefetchedVpn = vpnResp,
            )
        } catch (e: Exception) {
            LogBus.append("W/ProtonSync failed: ${e.message}")
            throw e
        } finally {
            ProtonRuntime.setSyncing(false)
        }
    }

    /**
     * Credentialless guest sync. Reuses the stored guest session while it is
     * valid, refreshes it when the access token is near expiry, and only
     * creates a brand-new guest session when there is none or refresh fails.
     * Human-verification / rate-limit answers are surfaced, never retried in
     * a loop (that would only make the block worse).
     */
    suspend fun takeAsGuest(): Result<ProtonTakeOutcome> = runCatching {
        ProtonRuntime.setSyncing(true)
        var bootstrap: ProtonRuntime.BootstrapHandle? = null
        try {
            // Cold start: nothing connected means direct routes to
            // api.proton.me are filtered, so bootstrap a free engine
            // (Lantern) just for this sync, then restore prior state.
            if (VpnManager.status.value.state != ConnectionState.Connected) {
                bootstrap = runCatching { ProtonRuntime.bootstrapTunnelAction?.invoke() }
                    .onFailure {
                        LogBus.append("W/ProtonGuestSync bootstrap failed: ${it.javaClass.simpleName}: ${it.message}")
                    }
                    .getOrNull()
                if (bootstrap != null) {
                    LogBus.append("I/ProtonGuestSync bootstrap via Lantern socks=${bootstrap.socksPort}")
                }
            }
            val socksPort = bootstrap?.socksPort ?: activeProxyPort()
                ?: runCatching { socksPortProvider() }.getOrNull()
            var session = ensureGuestSession(socksPort)
            try {
                syncServers(
                    auth = BearerAuth(session.uid, session.accessToken),
                    baseApi = GUEST_API,
                    version = GUEST_APP_VERSION,
                    userAgent = GUEST_UA,
                    socksPort = socksPort,
                    guest = true,
                )
            } catch (e: ProtonApiException) {
                if (!e.authExpired || e.humanVerification || e.rateLimited) throw e
                // Stored access token died earlier than its stated expiry:
                // refresh once (or recreate if refresh is dead) and retry once.
                session = refreshOrRecreateGuestSession(session, socksPort)
                syncServers(
                    auth = BearerAuth(session.uid, session.accessToken),
                    baseApi = GUEST_API,
                    version = GUEST_APP_VERSION,
                    userAgent = GUEST_UA,
                    socksPort = socksPort,
                    guest = true,
                )
            }
        } catch (e: Exception) {
            LogBus.append("W/ProtonGuestSync failed: ${e.javaClass.simpleName}: ${e.message}")
            if (e is IllegalStateException && e.message?.contains("unreachable") == true) {
                throw IllegalStateException(
                    dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                        en = "Could not reach Proton. Connect Lantern (or another free engine) first, keep it connected, then tap Continue as guest again.",
                        fa = "به Proton نرسیدیم. اول Lantern (یا یک موتور رایگان دیگر) را وصل کن، وصل نگهش دار، بعد دوباره «ادامه به‌عنوان مهمان» را بزن.",
                        ar = "تعذر الوصول إلى Proton. اتصل بـ Lantern (أو محرك مجاني آخر) أولاً وأبقه متصلاً، ثم اضغط «المتابعة كضيف» مجدداً.",
                        es = "No se pudo llegar a Proton. Conecta Lantern (u otro motor gratuito) primero, mantenlo conectado y toca «Continuar como invitado» otra vez.",
                        ru = "Не удалось достичь Proton. Сначала подключите Lantern (или другой бесплатный движок), не отключайте его и нажмите «Продолжить как гость» ещё раз.",
                        zh = "无法连接 Proton。请先连接 Lantern（或其他免费引擎）并保持连接，然后再次点击“以访客身份继续”。",
                    ) + " (" + e.message + ")",
                )
            }
            throw e
        } finally {
            runCatching { bootstrap?.release?.invoke() }
                .onFailure { LogBus.append("W/ProtonGuestSync bootstrap release failed: ${it.message}") }
            ProtonRuntime.setSyncing(false)
        }
    }

    private suspend fun ensureGuestSession(socksPort: Int?): ProtonGuestSession {
        VpnManager.onStage(ConnectStage.Account)
        val stored = ProtonRuntime.settings.value.guestSession
            ?.takeIf { it.uid.isNotBlank() && it.accessToken.isNotBlank() }
        if (stored != null) {
            val nowSec = System.currentTimeMillis() / 1000L
            if (stored.expiresAt == 0L || stored.expiresAt - nowSec > GUEST_REFRESH_BEFORE_SEC) {
                return stored
            }
            return refreshOrRecreateGuestSession(stored, socksPort)
        }
        return createGuestSession(socksPort)
    }

    private suspend fun refreshOrRecreateGuestSession(
        stored: ProtonGuestSession,
        socksPort: Int?,
    ): ProtonGuestSession {
        if (stored.refreshToken.isNotBlank()) {
            val refreshed = runCatching { refreshGuestSession(stored, socksPort) }
            refreshed.getOrNull()?.let { return it }
            val err = refreshed.exceptionOrNull()
            // A verification/rate-limit answer must not be "fixed" by minting
            // a fresh guest session; surface it as-is.
            if (err is ProtonApiException && (err.humanVerification || err.rateLimited)) throw err
        }
        return createGuestSession(socksPort)
    }

    private suspend fun refreshGuestSession(
        stored: ProtonGuestSession,
        socksPort: Int?,
    ): ProtonGuestSession {
        val body = buildJsonObject {
            put("UID", stored.uid)
            put("RefreshToken", stored.refreshToken)
            put("ResponseType", "token")
            put("GrantType", "refresh_token")
            put("RedirectURI", "http://protonmail.ch")
        }.toString()
        val res = executeApi(
            "POST", "auth/v4/refresh",
            BearerAuth(stored.uid, ""),
            GUEST_APP_VERSION, GUEST_UA, body, socksPort, GUEST_API,
        )
        val session = parseGuestSession(res, fallback = stored)
        persistGuestSession(session)
        return session
    }

    private suspend fun createGuestSession(socksPort: Int?): ProtonGuestSession {
        val payload = buildJsonObject {
            put("Payload", buildJsonObject {
                put(CHALLENGE_FRAME_KEY, buildGuestChallengeFrame())
            })
        }.toString()
        // 1) Unauthenticated session; the server assigns the real UID.
        val anon = executeApi(
            "POST", "auth/v4/sessions",
            BearerAuth(UUID.randomUUID().toString(), ""),
            GUEST_APP_VERSION, GUEST_UA, payload, socksPort, GUEST_API,
        )
        val anonUid = anon.str("UID")
        val anonToken = anon.str("AccessToken")
        require(anonUid.isNotBlank() && anonToken.isNotBlank()) {
            "Proton guest session was not created"
        }
        // 2) Credentialless upgrade: same device frame, Bearer of step 1.
        val credless = executeApi(
            "POST", "auth/v4/credentialless",
            BearerAuth(anonUid, anonToken),
            GUEST_APP_VERSION, GUEST_UA, payload, socksPort, GUEST_API,
        )
        val session = parseGuestSession(
            credless,
            fallback = ProtonGuestSession(
                uid = anonUid,
                accessToken = anonToken,
                refreshToken = anon.str("RefreshToken"),
                userId = anon.str("UserID"),
            ),
        )
        require(session.accessToken.isNotBlank() && session.uid.isNotBlank()) {
            "Proton guest login returned no session"
        }
        persistGuestSession(session)
        return session
    }

    private fun parseGuestSession(res: JsonObject, fallback: ProtonGuestSession): ProtonGuestSession {
        val nowSec = System.currentTimeMillis() / 1000L
        val expiresIn = res["ExpiresIn"]?.jsonPrimitive?.longOrNull ?: GUEST_DEFAULT_TTL_SEC
        return ProtonGuestSession(
            uid = res.str("UID").ifBlank { fallback.uid },
            accessToken = res.str("AccessToken").ifBlank { fallback.accessToken },
            refreshToken = res.str("RefreshToken").ifBlank { fallback.refreshToken },
            userId = res.str("UserID").ifBlank { fallback.userId },
            expiresAt = nowSec + expiresIn.coerceAtLeast(60L),
        )
    }

    private fun persistGuestSession(session: ProtonGuestSession) {
        // Tokens go to the existing Proton KV store only; never to logs.
        ProtonRuntime.updateSettings { it.copy(guestSession = session) }
    }

    /**
     * Device challenge frame (`ChallengeFrame.Device` in protoncore-android).
     * Locale/timezone are the device's real values; the rest are the plain
     * stock-Android defaults the official client reports.
     */
    fun buildGuestChallengeFrame(
        locale: Locale = Locale.getDefault(),
        timeZone: TimeZone = TimeZone.getDefault(),
        nowMs: Long = System.currentTimeMillis(),
    ): JsonObject = buildJsonObject {
        put("v", CHALLENGE_VERSION)
        put("appLang", locale.language.ifBlank { "en" })
        put("timezone", timeZone.id)
        put("deviceName", abs("NarcicGateway-${locale.language}".hashCode()).toLong())
        put("regionCode", locale.country.ifBlank { "US" })
        put("timezoneOffset", timeZone.getOffset(nowMs) / 60_000)
        put("isJailbreak", false)
        put("preferredContentSize", "1.0")
        put("storageCapacity", 128.0)
        put("isDarkmodeOn", false)
        put("keyboards", buildJsonArray { add(JsonPrimitive("com.google.android.inputmethod.latin")) })
    }

    /** Ed25519 public key as PKIX SubjectPublicKeyInfo PEM (official cert form). */
    fun ed25519PublicKeyPem(rawPublicKey: ByteArray): String {
        require(rawPublicKey.size == 32)
        val spki = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
        ) + rawPublicKey
        val b64 = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(spki)
        return "-----BEGIN PUBLIC KEY-----\n$b64\n-----END PUBLIC KEY-----\n"
    }

    /**
     * Shared account/guest server sync: VPN status, logicals, certificate,
     * upsert. Guest is hard-capped at Tier 0. Switching guest <-> account (or
     * a new guest UID) forces a fresh keypair and replaces the server list,
     * so a certificate minted for one identity is never reused for another.
     */
    private suspend fun syncServers(
        auth: ProtonAuth,
        baseApi: String,
        version: String,
        userAgent: String,
        socksPort: Int?,
        guest: Boolean,
        prefetchedVpn: JsonObject? = null,
    ): ProtonTakeOutcome {
        VpnManager.onStage(ConnectStage.Account)
        val settings = ProtonRuntime.settings.value
        val transition = settings.guestMode != guest
        val vpnResp = prefetchedVpn ?: executeApi(
            "GET", "vpn/v2", auth, version, userAgent, null, socksPort, baseApi,
        )
        val maxTier = if (guest) 0 else (vpnResp.obj("VPN")?.int("MaxTier") ?: 0)
        val flags = runCatching {
            executeApi("GET", "vpn/v2/clientconfig", auth, version, userAgent, null, socksPort, baseApi)
                .obj("FeatureFlags")
        }.getOrNull()

        VpnManager.onStage(ConnectStage.ConfigFetch)
        val logicalsResp = fetchLogicals(auth, baseApi, version, userAgent, socksPort, guest)
        val logicals = logicalsResp.arr("LogicalServers") ?: JsonArray(emptyList())
        val v6Map = extractV6Map(logicals)

        val now = System.currentTimeMillis()
        val renewBeforeMs = if (guest) GUEST_CERT_RENEW_BEFORE_MS else RENEW_BEFORE_MS
        val curKey = settings.accountKey?.takeIf { k ->
            !transition &&
                (k.uid == auth.uid || (k.uid.isBlank() && !guest)) &&
                (k.expiresAt == 0L || k.expiresAt * 1000L - now > renewBeforeMs)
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
                    guestMode = guest,
                    guestSession = if (guest) it.guestSession else null,
                    signedInLabel = signedInLabel(guest, total),
                )
            }
            return ProtonTakeOutcome(
                0,
                total,
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "All free Proton servers are already synced",
                    fa = "همه سرورهای رایگان Proton از قبل همگام بودند",
                    ar = "جميع خوادم Proton المجانية متزامنة بالفعل",
                    es = "Todos los servidores gratuitos de Proton ya están sincronizados",
                    ru = "Все бесплатные серверы Proton уже синхронизированы",
                    zh = "所有免费 Proton 服务器均已同步",
                ),
            )
        }

        val firstPick = picks.firstOrNull()
            ?: throw IllegalStateException(
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "No active free Proton server found",
                    fa = "سرور رایگان فعالی برای Proton پیدا نشد",
                    ar = "لم يتم العثور على خادم Proton مجاني نشط",
                    es = "No se encontró ningún servidor gratuito activo de Proton",
                    ru = "Активных бесплатных серверов Proton не найдено",
                    zh = "未找到可用的 Proton 免费服务器",
                ),
            )

        val activeKey = curKey ?: run {
            val kp = generateProtonKeyPair()
            val certBody = if (guest) {
                buildJsonObject {
                    put("ClientPublicKey", ed25519PublicKeyPem(kp.ed25519Public))
                    put("ClientPublicKeyMode", "EC")
                    put("DeviceName", ProtonBuiltInServers.DEVICE_NAME)
                    put("Mode", "session")
                    put("Features", JsonArray(emptyList()))
                }.toString()
            } else {
                buildJsonObject {
                    put("ClientPublicKey", Base64.getEncoder().encodeToString(kp.ed25519Public))
                    put("Mode", "persistent")
                    put("DeviceName", ProtonBuiltInServers.DEVICE_NAME)
                    put("Features", buildFeaturesJson(flags, firstPick))
                }.toString()
            }
            val certRes = executeApi(
                "POST", "vpn/v1/certificate", auth, version, userAgent, certBody, socksPort, baseApi,
            )
            ProtonAccountKey(
                privateKey = Base64.getEncoder().encodeToString(kp.x25519Private),
                expiresAt = certRes["ExpirationTime"]?.jsonPrimitive?.longOrNull ?: 0L,
                registeredAt = now,
                uid = auth.uid,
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
                guestMode = guest,
                guestSession = if (guest) it.guestSession else null,
                signedInLabel = signedInLabel(guest, totalCount),
                lastSyncedAt = now,
            )
        }
        return ProtonTakeOutcome(
            addedOrUpdated = addedCount,
            totalCount = totalCount,
            messageFa = if (guest) {
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Proton guest: $totalCount free server(s) synced",
                    fa = "مهمان Proton: $totalCount سرور رایگان همگام شد",
                    ar = "ضيف Proton: تمت مزامنة $totalCount خادم مجاني",
                    es = "Invitado Proton: $totalCount servidor(es) gratuitos sincronizados",
                    ru = "Гость Proton: синхронизировано $totalCount бесплатных серверов",
                    zh = "Proton 访客：已同步 $totalCount 台免费服务器",
                )
            } else {
                dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                    en = "Synced $totalCount free Proton server(s)",
                    fa = "$totalCount سرور رایگان Proton همگام‌سازی شد",
                    ar = "تمت مزامنة $totalCount خادم Proton مجاني",
                    es = "Se sincronizaron $totalCount servidor(es) gratuitos de Proton",
                    ru = "Синхронизировано $totalCount бесплатных серверов Proton",
                    zh = "已同步 $totalCount 台免费 Proton 服务器",
                )
            },
        )
    }

    private fun signedInLabel(guest: Boolean, total: Int): String =
        if (guest) {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Proton Guest ($total free servers)",
                fa = "مهمان Proton ($total سرور رایگان)",
                ar = "ضيف Proton ($total خوادم مجانية)",
                es = "Invitado Proton ($total servidores gratuitos)",
                ru = "Гость Proton ($total бесплатных серверов)",
                zh = "Proton 访客（$total 台免费服务器）",
            )
        } else {
            dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Proton Account ($total servers)",
                fa = "حساب Proton ($total سرور)",
                ar = "حساب Proton ($total خوادم)",
                es = "Cuenta Proton ($total servidores)",
                ru = "Аккаунт Proton ($total серверов)",
                zh = "Proton 账户 ($total 台服务器)",
            )
        }

    private suspend fun fetchLogicals(
        auth: ProtonAuth,
        baseApi: String,
        version: String,
        userAgent: String,
        socksPort: Int?,
        guest: Boolean,
    ): JsonObject {
        if (!guest) {
            return executeApi(
                "GET", "vpn/v1/logicals?WithIpV6=1", auth, version, userAgent, null, socksPort, baseApi,
            )
        }
        // Guest: official Android logicals first, v1 as fallback when the v2
        // shape carries no usable entries. Verification/rate-limit answers
        // are not retried against the other endpoint.
        val v2 = runCatching {
            executeApi(
                "GET",
                "vpn/v2/logicals?WithEntriesForProtocols=WireGuardUDP,WireGuardTLS&WithState=true",
                auth, version, userAgent, null, socksPort, baseApi,
            )
        }
        val v2Logicals = v2.getOrNull()?.arr("LogicalServers")
        if (!v2Logicals.isNullOrEmpty()) return v2.getOrThrow()
        val err = v2.exceptionOrNull()
        if (err is ProtonApiException && (err.humanVerification || err.rateLimited || err.authExpired)) {
            throw err
        }
        return executeApi(
            "GET", "vpn/v1/logicals?WithIpV6=1&WithState=true",
            auth, version, userAgent, null, socksPort, baseApi,
        )
    }

    private suspend fun apiGet(
        path: String,
        uid: String,
        cookies: String,
        version: String,
        ua: String,
        socksPort: Int?,
        baseApi: String = BASE_API,
    ): JsonObject = executeApi("GET", path, CookieAuth(uid, cookies), version, ua, null, socksPort, baseApi)

    private suspend fun executeApi(
        method: String,
        path: String,
        auth: ProtonAuth,
        version: String,
        ua: String,
        body: String?,
        socksPort: Int?,
        baseApi: String = BASE_API,
    ): JsonObject {
        val headers = buildMap {
            putAll(auth.authHeaders(version))
            put("Accept", "application/vnd.protonmail.v1+json")
            put("User-Agent", ua)
            if (body != null) put("Content-Type", "application/json;charset=utf-8")
        }
        val res = protonHttp(method, "$baseApi/$path", headers, body, socksPort, baseApi)
        val obj = runCatching { json.parseToJsonElement(res.body).jsonObject }.getOrNull()
            ?: throw ProtonApiException(
                "Invalid Proton server response (HTTP ${res.code})",
                httpCode = res.code,
            )
        val code = obj["Code"]?.jsonPrimitive?.intOrNull ?: 0
        if (code != 1000 && code != 1001) {
            throw protonError(obj, res.code, code)
        }
        // Auth endpoints wrap fields in `Response`; VPN endpoints are flat.
        // Merge so callers can read either level.
        val response = obj["Response"] as? JsonObject
        return if (response.isNullOrEmpty()) obj else JsonObject(obj + response)
    }

    /**
     * Transport with route fallbacks, after the device log showed guest
     * sync dying on `Unable to resolve host "api.proton.me"` and then
     * `connection closed`: on Android, httpJson's SOCKS path goes through
     * HttpURLConnection, which resolves the hostname locally first, so a
     * blocked/poisoned local DNS kills the request even with a tunnel up.
     * Routes, in order, each logged with its real failure cause:
     *  1. raw SOCKS5 through the active tunnel, hostname sent to the proxy
     *     (no local DNS at all);
     *  2. direct to a DoH-resolved IP, hostname kept as TLS SNI with
     *     hostname verification intact (cold start, no tunnel);
     *  3. system-DNS httpJson as the last resort.
     * Only transport failures fall through; an HTTP answer (even an error
     * code) is returned as-is so auth/verification handling never retries
     * a request the server already saw.
     */
    private suspend fun protonHttp(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        socksPort: Int?,
        baseApi: String,
    ): HttpTextResponse {
        val tag = if (baseApi == GUEST_API) "ProtonGuestSync" else "ProtonSync"
        val shownPath = url.substringAfter(baseApi).substringBefore('?')
        val failures = mutableListOf<String>()
        suspend fun attempt(route: String, block: suspend () -> HttpTextResponse): HttpTextResponse? =
            try {
                block().also { LogBus.append("I/$tag $method $shownPath via $route -> HTTP ${it.code}") }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val cause = "${e.javaClass.simpleName}: ${e.message}"
                failures += "$route ($cause)"
                LogBus.append("W/$tag $method $shownPath via $route failed: $cause")
                null
            }
        // Candidate tunnel SOCKS ports, probed with the real request.
        // Device-proven: with Lantern up the provider handed us the
        // routing-front port (10808) and Proton TLS closed through it,
        // while Lantern's own SOCKS is 10970. Never assume one port:
        // last known-good first, then engine core ports, then provider.
        // ALWAYS probe: device log 2026-12-29 showed guest sync after
        // Lantern disconnect trying only DoH/system-DNS (both filtered)
        // because candidates were gated on a recorded active port. A
        // still-listening engine SOCKS (Lantern 10970 first) must be
        // tried even when nothing is recorded as connected; closed
        // loopback ports refuse instantly and every probe is logged.
        val candidates = run {
            listOfNotNull(
                lastGoodSocksPort,
                LocalPorts.LANTERN_SOCKS,
                socksPort,
                VpnManager.engineSocksPort,
                VpnManager.activeSocksPort,
                LocalPorts.XRAY_SOCKS,
                LocalPorts.WARP_SOCKS,
                LocalPorts.GEPH_SOCKS,
                LocalPorts.GOLE_NARGES_SOCKS,
                LocalPorts.URNWORK_SOCKS,
                LocalPorts.NARCISSUS_SOCKS,
                LocalPorts.PSIPHON_SOCKS,
                LocalPorts.AETHER_SOCKS,
                LocalPorts.TOR_SOCKS,
            ).distinct()
        }
        LogBus.append("I/$tag $method $shownPath probing tunnel SOCKS ports $candidates")
        for (candidate in candidates) {
            attempt("tunnel-socks:$candidate") {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val r = rawHttpViaSocks(
                        method, url, headers, body?.encodeToByteArray(),
                        candidate, 6_000, 30_000,
                    )
                    HttpTextResponse(r.code, r.body, r.headers)
                }
            }?.let {
                if (lastGoodSocksPort != candidate) {
                    lastGoodSocksPort = candidate
                    LogBus.append("I/$tag tunnel SOCKS port $candidate works; using it first")
                }
                return it
            }
        }
        val host = runCatching { java.net.URI(url).host }.getOrNull()
        if (!host.isNullOrBlank()) {
            val addrs = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DohResolve.resolve(host, socksPorts = candidates)
            }
            if (addrs.isEmpty()) {
                failures += "doh (no answer for $host)"
                LogBus.append("W/$tag DoH resolution returned nothing for $host")
            }
            for (addr in addrs.take(3)) {
                attempt("doh-direct:${addr.hostAddress}") {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val r = rawHttpExchange(
                            method = method,
                            url = url,
                            headers = headers,
                            body = body?.encodeToByteArray(),
                            connectTimeoutMs = 15_000,
                            readTimeoutMs = 30_000,
                            hostResolver = { arrayOf(addr) },
                        )
                        HttpTextResponse(r.code, r.body, r.headers)
                    }
                }?.let { return it }
            }
        }
        attempt("system-dns") {
            httpJson(
                method = method,
                url = url,
                headers = headers,
                body = body,
                connectTimeoutMs = 20_000,
                readTimeoutMs = 30_000,
                socksPort = null,
            )
        }?.let { return it }
        throw IllegalStateException(
            "Proton API unreachable ($method $shownPath); routes tried: " +
                failures.joinToString("; "),
        )
    }

    private fun protonError(obj: JsonObject, httpCode: Int, apiCode: Int): ProtonApiException {
        val errorObj = obj["Error"] as? JsonObject
        val rawMessage = obj.str("Error")
            .ifBlank { errorObj?.str("Message").orEmpty() }
            .ifBlank { obj.obj("Details")?.str("HumanVerificationToken").orEmpty() }
        val humanVerification = apiCode == 9001 ||
            obj["Details"]?.toString()?.contains("HumanVerification", ignoreCase = true) == true ||
            rawMessage.contains("human verification", ignoreCase = true) ||
            rawMessage.contains("captcha", ignoreCase = true)
        val message = when {
            humanVerification -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Proton asked for human verification; guest sign-in cannot continue automatically. Try again later or sign in with an account.",
                fa = "Proton تأیید انسانی خواست؛ ورود مهمان به‌صورت خودکار ادامه پیدا نمی‌کند. بعداً دوباره تلاش کنید یا با حساب وارد شوید.",
                ar = "طلب Proton تحققاً بشرياً؛ لا يمكن متابعة دخول الضيف تلقائياً. حاول لاحقاً أو سجّل الدخول بحساب.",
                es = "Proton pidió verificación humana; el acceso como invitado no puede continuar automáticamente. Inténtalo más tarde o inicia sesión con una cuenta.",
                ru = "Proton запросил проверку человека; гостевой вход не может продолжиться автоматически. Попробуйте позже или войдите с аккаунтом.",
                zh = "Proton 要求人机验证；访客登录无法自动继续。请稍后再试或使用账户登录。",
            )
            httpCode == 429 -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
                en = "Proton rate-limited the request (HTTP 429); wait a while before trying guest sign-in again.",
                fa = "Proton درخواست را محدود کرد (HTTP 429)؛ مدتی صبر کنید و بعد ورود مهمان را دوباره تلاش کنید.",
                ar = "قيّد Proton الطلب (HTTP 429)؛ انتظر قليلاً قبل محاولة دخول الضيف مجدداً.",
                es = "Proton limitó la solicitud (HTTP 429); espera un poco antes de reintentar como invitado.",
                ru = "Proton ограничил запрос (HTTP 429); подождите перед повторной гостевой попыткой.",
                zh = "Proton 对请求限流（HTTP 429）；请稍等后再尝试访客登录。",
            )
            rawMessage.isNotBlank() -> rawMessage
            else -> "HTTP $httpCode (code $apiCode)"
        }
        return ProtonApiException(message, httpCode, apiCode, humanVerification)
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
            .map { it.trim().substringBefore('=').trim() }
            .filter { it.startsWith("AUTH-") && it.length > 5 }
            .map { it.removePrefix("AUTH-") }
            .distinct()

    fun cookieHeaderForUid(cookieHeader: String, targetUid: String): String {
        val byName = LinkedHashMap<String, String>()
        cookieHeader.split(';').forEach { rawPart ->
            val part = rawPart.trim()
            val eq = part.indexOf('=')
            if (eq <= 0) return@forEach
            val name = part.substring(0, eq).trim()
            val keep = when {
                name.startsWith("AUTH-") -> name == "AUTH-$targetUid"
                name.startsWith("REFRESH-") -> name == "REFRESH-$targetUid"
                else -> true
            }
            if (keep && !byName.containsKey(name)) {
                byName[name] = part
            }
        }
        return byName.values.joinToString("; ")
    }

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
        private val API_BASES = listOf(
            "https://account.protonvpn.com/api",
            "https://account.proton.me/api",
        )
        private const val GUEST_API = "https://api.proton.me"
        private const val CLIENT_ID = "web-vpn-settings"
        const val FALLBACK_VERSION = "5.0.421.0"
        private const val GUEST_APP_VERSION = "5.15.95.5+play"
        private const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36"
        private const val GUEST_UA = "ProtonVPN/5.15.95.5 (Android 14)"
        private const val CHALLENGE_VERSION = "2.0.7"
        private const val CHALLENGE_FRAME_KEY = "vpn-android-v4-challenge-0"
        private const val MAX_SERVERS = 150
        private const val RENEW_BEFORE_MS = 3L * 24 * 3600_000L
        // Guest "session" certificates are short-lived; renew close to expiry
        // instead of the account path's 3-day window (which would re-mint on
        // every sync).
        private const val GUEST_CERT_RENEW_BEFORE_MS = 30L * 60_000L
        private const val GUEST_REFRESH_BEFORE_SEC = 120L
        private const val GUEST_DEFAULT_TTL_SEC = 3600L
    }
}
