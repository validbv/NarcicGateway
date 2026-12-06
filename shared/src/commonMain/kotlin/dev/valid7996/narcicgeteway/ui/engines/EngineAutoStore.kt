package dev.valid7996.narcicgeteway.ui.engines

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.config.PsiphonProfile
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Every manual engine choice shown in the Blackdey-style Engines screen, in exact visual order.
 */
internal enum class EngineChoiceKind(
    val id: String,
    val title: String,
    val subtitleFa: String,
    val subtitleEn: String,
    val builtIn: BuiltInEngineKind? = null,
) {
    Xray(
        id = "xray",
        title = "Xray",
        subtitleFa = "VLESS، VMess، Trojan، Reality · کانفیگ و اشتراک خودتان",
        subtitleEn = "VLESS, VMess, Trojan, Reality · your configs and subscriptions",
    ),
    Warp(
        id = "warp",
        title = "Cloudflare WARP",
        subtitleFa = "WireGuard / MASQUE روی کلودفلر",
        subtitleEn = "MASQUE / WireGuard on Cloudflare network",
        builtIn = BuiltInEngineKind.Warp,
    ),
    Firefox(
        id = "firefox",
        title = "Firefox VPN",
        subtitleFa = "MASQUE با حساب فایرفاکس خودتان",
        subtitleEn = "MASQUE with your Firefox account",
        builtIn = BuiltInEngineKind.Firefox,
    ),
    Psiphon(
        id = "psiphon",
        title = "Psiphon",
        subtitleFa = "بدون کانفیگ، مقاوم در فیلترینگ سنگین",
        subtitleEn = "No config needed, resilient in heavy filtering",
    ),
    Geph(
        id = "geph",
        title = "Geph",
        subtitleFa = "حساب رایگان ناشناس داخل برنامه، بدون ایمیل",
        subtitleEn = "Free anonymous account inside the app, no email required",
        builtIn = BuiltInEngineKind.Geph,
    ),
    Tor(
        id = "tor",
        title = "Tor",
        subtitleFa = "Tor + WebTunnel HTTPS · فرگمنت ClientHello و رتبه‌بندی پل",
        subtitleEn = "Tor 0.4.9.11 over WebTunnel HTTPS bridges",
    ),
    Windscribe(
        id = "windscribe",
        title = "Windscribe",
        subtitleFa = "حساب رایگان Windscribe · WireGuard",
        subtitleEn = "Your free Windscribe account · WireGuard · .conf",
        builtIn = BuiltInEngineKind.Windscribe,
    ),
    Urnetwork(
        id = "urnetwork",
        title = "URnetwork",
        subtitleFa = "۳۰ گیگ روزانه رایگان، شبکه‌ی توزیع‌شده",
        subtitleEn = "30 GB daily free, distributed peer network",
        builtIn = BuiltInEngineKind.Urnetwork,
    ),
    TunnelBear(
        id = "tunnelbear",
        title = "TunnelBear",
        subtitleFa = "تونل ضد فیلتر OpenVPN TCP Split",
        subtitleEn = "OpenVPN TCP 7011 split anti-censorship tunnel",
        builtIn = BuiltInEngineKind.TunnelBear,
    ),
    Outline(
        id = "outline",
        title = "Outline",
        subtitleFa = "کلید ss:// و Shadowmere · عبور از WARP",
        subtitleEn = "Shadowmere & ss:// keys with WARP bypass",
        builtIn = BuiltInEngineKind.Outline,
    ),
    Proton(
        id = "proton",
        title = "Proton VPN",
        subtitleFa = "حساب Proton · Stealth TLS 443 + WireGuard",
        subtitleEn = "Proton VPN Stealth TLS 443 + WireGuard",
        builtIn = BuiltInEngineKind.Proton,
    ),
    Argo(
        id = "argo",
        title = "Argo VPN",
        subtitleFa = "پل‌ها، فالکن و آی‌پی تمیز آرگو · VMess TLS",
        subtitleEn = "ArgoVPN bridges, falcons & clean IP · VMess TLS",
        builtIn = BuiltInEngineKind.Argo,
    ),
    ;

    fun subtitle(rtl: Boolean): String = if (rtl) subtitleFa else subtitleEn
}

@Serializable
internal data class PersistedAutoEngines(
    val enabled: Boolean = false,
    val orderIds: List<String> = DEFAULT_ORDER_IDS,
    val includedIds: List<String> = DEFAULT_ORDER_IDS,
    val preferFastestPing: Boolean = true,
) {
    companion object {
        val DEFAULT_ORDER_IDS: List<String> = listOf(
            EngineChoiceKind.Warp.id,
            EngineChoiceKind.Xray.id,
            EngineChoiceKind.Geph.id,
            EngineChoiceKind.Firefox.id,
            EngineChoiceKind.Windscribe.id,
            EngineChoiceKind.Psiphon.id,
            EngineChoiceKind.Tor.id,
            EngineChoiceKind.Urnetwork.id,
            EngineChoiceKind.TunnelBear.id,
            EngineChoiceKind.Outline.id,
            EngineChoiceKind.Proton.id,
            EngineChoiceKind.Argo.id,
        )
    }
}

internal data class EngineAutoState(
    val enabled: Boolean = false,
    val order: List<EngineChoiceKind> = PersistedAutoEngines.DEFAULT_ORDER_IDS.mapNotNull(::byId),
    val included: Set<EngineChoiceKind> = EngineChoiceKind.entries.toSet(),
    val preferFastestPing: Boolean = true,
) {
    fun formattedChain(): String = order.filter { it in included }.joinToString("  →  ") { it.title }
}

private fun byId(id: String): EngineChoiceKind? =
    EngineChoiceKind.entries.firstOrNull { it.id == id }

internal object EngineAutoStore {
    private const val PREF_KEY = "engines_auto_state_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(repository: ConfigRepository): EngineAutoState {
        val raw = repository.getEngineUiPref(PREF_KEY) ?: return EngineAutoState()
        val decoded = runCatching { json.decodeFromString(PersistedAutoEngines.serializer(), raw) }.getOrNull()
            ?: return EngineAutoState()
        val parsedOrder = decoded.orderIds.mapNotNull(::byId).distinct()
        val fullOrder = parsedOrder + EngineChoiceKind.entries.filterNot { it in parsedOrder }
        val includedSet = decoded.includedIds.mapNotNull(::byId).toSet()
        return EngineAutoState(
            enabled = decoded.enabled,
            order = fullOrder,
            included = includedSet,
            preferFastestPing = decoded.preferFastestPing,
        )
    }

    fun save(repository: ConfigRepository, state: EngineAutoState) {
        val payload = PersistedAutoEngines(
            enabled = state.enabled,
            orderIds = state.order.map { it.id },
            includedIds = state.included.map { it.id },
            preferFastestPing = state.preferFastestPing,
        )
        repository.putEngineUiPref(PREF_KEY, json.encodeToString(payload))
    }
}

internal fun choiceKindForProfile(profile: VpnProfile?): EngineChoiceKind? = when {
    profile == null -> null
    profile.isWarp || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP -> EngineChoiceKind.Warp
    profile.isWindscribe || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE -> EngineChoiceKind.Windscribe
    profile.isGeph || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH -> EngineChoiceKind.Geph
    profile.isNarcissus || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN -> EngineChoiceKind.Firefox
    profile.isUrnetwork || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW -> EngineChoiceKind.Urnetwork
    profile.isTunnelBear || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR -> EngineChoiceKind.TunnelBear
    profile.isOutline || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_OUTLINE -> EngineChoiceKind.Outline
    profile.isProton || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_PROTON -> EngineChoiceKind.Proton
    profile.isArgo || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_ARGO -> EngineChoiceKind.Argo
    profile.isPsiphon -> EngineChoiceKind.Psiphon
    profile.isTor -> EngineChoiceKind.Tor
    else -> EngineChoiceKind.Xray
}

internal fun profilesForChoice(kind: EngineChoiceKind, profiles: List<VpnProfile>): List<VpnProfile> = when (kind) {
    EngineChoiceKind.Xray -> profiles.filter { choiceKindForProfile(it) == EngineChoiceKind.Xray }
    EngineChoiceKind.Warp -> profiles.filter { it.isWarp || it.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP }
    EngineChoiceKind.Firefox -> profiles.filter { it.isNarcissus || it.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN }
    EngineChoiceKind.Psiphon -> profiles.filter { it.isPsiphon }
    EngineChoiceKind.Geph -> profiles.filter { it.isGeph || it.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH }
    EngineChoiceKind.Tor -> profiles.filter { it.isTor }
    EngineChoiceKind.Windscribe -> profiles.filter { it.isWindscribe || it.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE }
    EngineChoiceKind.Urnetwork -> profiles.filter { it.isUrnetwork || it.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW }
    EngineChoiceKind.TunnelBear -> profiles.filter { it.isTunnelBear || it.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR }
    EngineChoiceKind.Outline -> profiles.filter { it.isOutline || it.subscriptionId == ConfigRepository.DEFAULT_SUB_OUTLINE }
    EngineChoiceKind.Proton -> profiles.filter { it.isProton || it.subscriptionId == ConfigRepository.DEFAULT_SUB_PROTON }
    EngineChoiceKind.Argo -> profiles.filter { it.isArgo || it.subscriptionId == ConfigRepository.DEFAULT_SUB_ARGO }
}

internal data class EngineReadiness(
    val xrayReady: Boolean,
    val warpReady: Boolean,
    val firefoxReady: Boolean,
    val gephReady: Boolean,
    val windscribeReady: Boolean,
    val urnetworkReady: Boolean,
    val tunnelBearReady: Boolean,
    val outlineReady: Boolean,
    val protonReady: Boolean,
    val argoReady: Boolean = true,
) {
    fun isReady(kind: EngineChoiceKind, profiles: List<VpnProfile>): Boolean = when (kind) {
        EngineChoiceKind.Xray -> xrayReady
        EngineChoiceKind.Warp -> warpReady
        EngineChoiceKind.Firefox -> firefoxReady
        EngineChoiceKind.Psiphon -> true
        EngineChoiceKind.Geph -> gephReady
        EngineChoiceKind.Tor -> true
        EngineChoiceKind.Windscribe ->
            windscribeReady || profilesForChoice(kind, profiles).any { it.windscribeSettings()?.hasInlineWireGuard() == true }
        EngineChoiceKind.Urnetwork -> urnetworkReady
        EngineChoiceKind.TunnelBear -> tunnelBearReady
        EngineChoiceKind.Outline -> outlineReady
        EngineChoiceKind.Proton -> protonReady
        EngineChoiceKind.Argo -> argoReady
    }
}

internal fun EngineChoiceKind.needsAuthWarning(
    readiness: EngineReadiness,
    profiles: List<VpnProfile>,
    rtl: Boolean,
): String? = when (this) {
    EngineChoiceKind.Windscribe -> if (!readiness.isReady(this, profiles)) {
        if (rtl) "انتخاب شد؛ برای اتصال از آیکون چرخ‌دنده وارد Windscribe شوید" else "Selected; tap gear to sign in to Windscribe"
    } else null
    EngineChoiceKind.Firefox -> if (!readiness.firefoxReady) {
        if (rtl) "انتخاب شد؛ برای اتصال از آیکون چرخ‌دنده وارد Firefox VPN شوید" else "Selected; tap gear to sign in to Firefox VPN"
    } else null
    EngineChoiceKind.Geph -> if (!GephRuntime.hasAccount.value) {
        if (rtl) "انتخاب شد؛ از آیکون چرخ‌دنده حساب رایگان Geph بسازید" else "Selected; tap gear to create a free Geph account"
    } else null
    EngineChoiceKind.Urnetwork -> if (!UrnetworkRuntime.hasAccount.value) {
        if (rtl) "انتخاب شد؛ از آیکون چرخ‌دنده حساب URnetwork را وارد کنید" else "Selected; tap gear to connect URnetwork account"
    } else null
    EngineChoiceKind.TunnelBear -> if (TunnelBearRuntime.accounts.value.isEmpty()) {
        if (rtl) "انتخاب شد؛ از آیکون چرخ‌دنده حساب TunnelBear را بسازید یا وارد شوید" else "Selected; tap gear to set up TunnelBear account"
    } else null
    EngineChoiceKind.Proton -> if (!readiness.protonReady) {
        if (rtl) "انتخاب شد؛ از آیکون چرخ‌دنده وارد Proton شوید یا فایل .conf وارد کنید" else "Selected; tap gear to sign in to Proton VPN or import .conf"
    } else null
    else -> null
}

/**
 * Ensures the engine's built-in/default profile exists and activates its best server
 * (preferring the already-active one if it belongs to [kind], else lowest positive ping,
 * else the first profile of that engine). Returns null when Xray has zero configs yet.
 */
internal fun activateChoiceProfile(
    kind: EngineChoiceKind,
    repository: ConfigRepository,
    createOnDemand: Boolean = true,
): VpnProfile? {
    val active = repository.activeProfile()
    when (kind) {
        EngineChoiceKind.Warp -> repository.ensureBuiltInWarpServers()
        EngineChoiceKind.Firefox -> repository.ensureBuiltInNarcissusServers()
        EngineChoiceKind.Geph -> repository.ensureBuiltInGephServers()
        EngineChoiceKind.Windscribe -> repository.ensureBuiltInWindscribeServers()
        EngineChoiceKind.Urnetwork -> repository.ensureBuiltInUrnetworkServers()
        EngineChoiceKind.TunnelBear -> repository.ensureBuiltInTunnelBearServers()
        EngineChoiceKind.Outline -> repository.ensureBuiltInOutlineServers()
        EngineChoiceKind.Argo -> repository.ensureBuiltInArgoServers()
        EngineChoiceKind.Psiphon -> if (createOnDemand && profilesForChoice(kind, repository.profiles.value).isEmpty()) {
            repository.addPsiphon(PsiphonProfile(), "Psiphon")
        }
        EngineChoiceKind.Tor -> if (createOnDemand && profilesForChoice(kind, repository.profiles.value).isEmpty()) {
            repository.addTor("Tor")
        }
        EngineChoiceKind.Proton -> Unit
        EngineChoiceKind.Xray -> Unit
    }

    val candidates = profilesForChoice(kind, repository.profiles.value)
    if (candidates.isEmpty()) return null

    val chosen = active?.takeIf { choiceKindForProfile(it) == kind }
        ?: candidates.filter { (it.lastPingMs ?: 0) > 0 && it.lastPingMs != PingService.FAILED_PING }
            .minByOrNull { it.lastPingMs ?: Int.MAX_VALUE }
        ?: candidates.first()

    if (repository.activeId.value != chosen.id) {
        repository.setActive(chosen.id)
    }
    return chosen
}

internal fun pickBestAutoChoice(
    auto: EngineAutoState,
    repository: ConfigRepository,
    readiness: EngineReadiness,
): Pair<EngineChoiceKind, VpnProfile>? {
    val profiles = repository.profiles.value
    val eligible = auto.order.filter { it in auto.included }
        .ifEmpty { EngineChoiceKind.entries }

    if (auto.preferFastestPing) {
        val fastestReady = eligible
            .asSequence()
            .filter { readiness.isReady(it, profiles) }
            .mapNotNull { kind ->
                val bestProfile = profilesForChoice(kind, profiles)
                    .filter { (it.lastPingMs ?: 0) > 0 && it.lastPingMs != PingService.FAILED_PING }
                    .minByOrNull { it.lastPingMs ?: Int.MAX_VALUE }
                    ?: return@mapNotNull null
                Triple(kind, bestProfile, bestProfile.lastPingMs ?: Int.MAX_VALUE)
            }
            .minByOrNull { it.third }
        if (fastestReady != null) {
            return fastestReady.first to fastestReady.second
        }
    }

    for (kind in eligible) {
        if (!readiness.isReady(kind, profiles)) continue
        val prof = activateChoiceProfile(kind, repository, createOnDemand = true) ?: continue
        return kind to prof
    }
    val fallbackKind = eligible.firstOrNull { profilesForChoice(it, profiles).isNotEmpty() } ?: return null
    val fallbackProf = activateChoiceProfile(fallbackKind, repository, createOnDemand = false) ?: return null
    return fallbackKind to fallbackProf
}
