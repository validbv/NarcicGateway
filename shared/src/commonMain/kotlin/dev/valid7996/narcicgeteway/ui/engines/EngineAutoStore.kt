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
    val builtIn: BuiltInEngineKind? = null,
) {
    // Narcic TG sits at the top of the engines list (owner's choice).
    NarcicTg(
        id = "narcic-tg",
        title = "Narcic TG",
        builtIn = BuiltInEngineKind.NarcicTg,
    ),
    Xray(
        id = "xray",
        title = "Xray",
    ),
    Warp(
        id = "warp",
        title = "Cloudflare WARP",
        builtIn = BuiltInEngineKind.Warp,
    ),
    Firefox(
        id = "firefox",
        title = "Firefox VPN",
        builtIn = BuiltInEngineKind.Firefox,
    ),
    Psiphon(
        id = "psiphon",
        title = "Psiphon",
    ),
    Lantern(
        id = "lantern",
        title = "Lantern",
        builtIn = BuiltInEngineKind.Lantern,
    ),
    Geph(
        id = "geph",
        title = "Geph",
        builtIn = BuiltInEngineKind.Geph,
    ),
    Tor(
        id = "tor",
        title = "Tor + WebTunnel",
    ),
    Windscribe(
        id = "windscribe",
        title = "Windscribe",
        builtIn = BuiltInEngineKind.Windscribe,
    ),
    Urnetwork(
        id = "urnetwork",
        title = "URnetwork",
        builtIn = BuiltInEngineKind.Urnetwork,
    ),
    TunnelBear(
        id = "tunnelbear",
        title = "TunnelBear",
        builtIn = BuiltInEngineKind.TunnelBear,
    ),
    Outline(
        id = "outline",
        title = "Outline",
        builtIn = BuiltInEngineKind.Outline,
    ),
    Proton(
        id = "proton",
        title = "Proton VPN",
        builtIn = BuiltInEngineKind.Proton,
    ),
    Argo(
        id = "argo",
        title = "Argo VPN",
        builtIn = BuiltInEngineKind.Argo,
    ),
    GoleNarges(
        id = "golenarges",
        title = "Daffodil",
    ),
    SoftEther(
        id = "softether",
        title = "SoftEther VPN Gate",
        builtIn = BuiltInEngineKind.SoftEther,
    ),
    Veepn(
        id = "veepn",
        title = "VeePN",
    ),
    Mitm(
        id = "mitm",
        title = "MITM",
    ),
    ;

    @androidx.compose.runtime.Composable
    fun localizedTitle(): String = when (this) {
        Tor -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Tor + WebTunnel",
            fa = "تور + وب تانل",
            ar = "تور + WebTunnel",
            es = "Tor + WebTunnel",
            ru = "Tor + WebTunnel",
            zh = "Tor + WebTunnel",
        )
        GoleNarges -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Daffodil",
            fa = "دافودیل",
            ar = "Daffodil",
            es = "Daffodil",
            ru = "Daffodil",
            zh = "Daffodil",
        )
        SoftEther -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "SoftEther VPN Gate",
            fa = "SoftEther · VPN Gate",
            ar = "SoftEther · VPN Gate",
            es = "SoftEther · VPN Gate",
            ru = "SoftEther · VPN Gate",
            zh = "SoftEther · VPN Gate",
        )
        Lantern -> dev.valid7996.narcicgeteway.domain.i18n.tr(
            en = "Lantern",
            fa = "Lantern",
            ar = "Lantern",
            es = "Lantern",
            ru = "Lantern",
            zh = "Lantern",
        )
        else -> title
    }

    fun subtitle(@Suppress("UNUSED_PARAMETER") rtl: Boolean): String = when (this) {
        NarcicTg -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Telegram gateway · MTProto FakeTLS (ee/dd) + SOCKS5 · no account",
            fa = "دروازه تلگرام · MTProto FakeTLS (ee/dd) + SOCKS5 · بدون حساب",
            ar = "بوابة تيليجرام · MTProto FakeTLS (ee/dd) + SOCKS5 · بدون حساب",
            es = "Puerta de Telegram · MTProto FakeTLS (ee/dd) + SOCKS5 · sin cuenta",
            ru = "Шлюз Telegram · MTProto FakeTLS (ee/dd) + SOCKS5 · без аккаунта",
            zh = "Telegram 网关 · MTProto FakeTLS (ee/dd) + SOCKS5 · 无需账户",
        )
        Xray -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "VLESS, VMess, Trojan, Reality · your configs and subscriptions",
            fa = "VLESS، VMess، Trojan، Reality · کانفیگ و اشتراک خودتان",
            ar = "VLESS و VMess و Trojan و Reality · إعداداتك واشتراكاتك",
            es = "VLESS, VMess, Trojan, Reality · tus configs y suscripciones",
            ru = "VLESS, VMess, Trojan, Reality · ваши конфиги и подписки",
            zh = "VLESS、VMess、Trojan、Reality · 您的配置与订阅",
        )
        Warp -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "MASQUE / WireGuard on Cloudflare network",
            fa = "WireGuard / MASQUE روی کلودفلر",
            ar = "MASQUE / WireGuard على شبكة Cloudflare",
            es = "MASQUE / WireGuard en la red Cloudflare",
            ru = "MASQUE / WireGuard в сети Cloudflare",
            zh = "Cloudflare 网络上的 MASQUE / WireGuard",
        )
        Firefox -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "MASQUE with your Firefox account",
            fa = "MASQUE با حساب فایرفاکس خودتان",
            ar = "MASQUE بحساب Firefox الخاص بك",
            es = "MASQUE con tu cuenta de Firefox",
            ru = "MASQUE с вашим аккаунтом Firefox",
            zh = "使用 Firefox 账户的 MASQUE",
        )
        Psiphon -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "No config needed, resilient in heavy filtering",
            fa = "بدون کانفیگ، مقاوم در فیلترینگ سنگین",
            ar = "بدون إعداد، مقاوم للحجب الشديد",
            es = "Sin configuración, resistente a bloqueos fuertes",
            ru = "Без настроек, устойчив к сильной блокировке",
            zh = "无需配置，强抗封锁",
        )
        Lantern -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "No config needed, official Lantern network (free)",
            fa = "بدون کانفیگ، شبکه رسمی Lantern (رایگان)",
            ar = "بدون إعداد، شبكة Lantern الرسمية (مجانية)",
            es = "Sin configuración, red oficial de Lantern (gratis)",
            ru = "Без настроек, официальная сеть Lantern (бесплатно)",
            zh = "无需配置，Lantern 官方网络（免费）",
        )
        Geph -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Free anonymous account inside the app, no email required",
            fa = "حساب رایگان ناشناس داخل برنامه، بدون ایمیل",
            ar = "حساب مجاني مجهول داخل التطبيق بدون بريد",
            es = "Cuenta gratuita y anónima sin correo",
            ru = "Бесплатный анонимный аккаунт без email",
            zh = "应用内免费匿名账户，无需邮箱",
        )
        Tor -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Tor + WebTunnel · Ready to connect directly from Servers",
            fa = "تور + وب تانل · آماده اتصال مستقیم از فهرست سرورها",
            ar = "تور + WebTunnel · جاهز للاتصال المباشر من الخوادم",
            es = "Tor + WebTunnel · Listo para conectar desde Servidores",
            ru = "Tor + WebTunnel · Готов к подключению из Серверов",
            zh = "Tor + WebTunnel · 可直接在服务器列表中连接",
        )
        Windscribe -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Your free Windscribe account · WireGuard · .conf",
            fa = "حساب رایگان Windscribe · WireGuard",
            ar = "حساب Windscribe المجاني · WireGuard · .conf",
            es = "Tu cuenta gratuita Windscribe · WireGuard · .conf",
            ru = "Бесплатный аккаунт Windscribe · WireGuard · .conf",
            zh = "您的免费 Windscribe 账户 · WireGuard · .conf",
        )
        Urnetwork -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "30 GB daily free, distributed peer network",
            fa = "۳۰ گیگ روزانه رایگان، شبکه‌ی توزیع‌شده",
            ar = "30 غيغابايت يومياً مجاناً، شبكة موزعة",
            es = "30 GB diarios gratis, red distribuida",
            ru = "30 ГБ в день бесплатно, распределённая сеть",
            zh = "每日免费 30 GB，分布式节点网络",
        )
        TunnelBear -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "OpenVPN TCP 7011 split anti-censorship tunnel",
            fa = "تونل ضد فیلتر OpenVPN TCP Split",
            ar = "نفق OpenVPN TCP 7011 المقاوم للحجب",
            es = "Túnel OpenVPN TCP 7011 anticensura",
            ru = "Туннель OpenVPN TCP 7011 против блокировок",
            zh = "OpenVPN TCP 7011 抗审查隧道",
        )
        Outline -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Shadowmere & ss:// keys with WARP bypass",
            fa = "کلید ss:// و Shadowmere · عبور از WARP",
            ar = "مفاتيح Shadowmere و ss:// مع تمرير عبر WARP",
            es = "Claves Shadowmere y ss:// con bypass WARP",
            ru = "Ключи Shadowmere и ss:// через WARP",
            zh = "Shadowmere 与 ss:// 密钥（支持 WARP 转发）",
        )
        Proton -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Proton VPN Stealth TLS 443 + WireGuard",
            fa = "حساب Proton · Stealth TLS 443 + WireGuard",
            ar = "Proton VPN Stealth TLS 443 + WireGuard",
            es = "Proton VPN Stealth TLS 443 + WireGuard",
            ru = "Proton VPN Stealth TLS 443 + WireGuard",
            zh = "Proton VPN Stealth TLS 443 + WireGuard",
        )
        Argo -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "ArgoVPN bridges, falcons & clean IP · VMess TLS",
            fa = "پل‌ها، فالکن و آی‌پی تمیز آرگو · VMess TLS",
            ar = "جسور وفالكون ArgoVPN و IP النظيف · VMess TLS",
            es = "Puentes, falcons e IP limpia de ArgoVPN · VMess TLS",
            ru = "Мосты, falcons и чистый IP ArgoVPN · VMess TLS",
            zh = "ArgoVPN 网桥、Falcon 与干净 IP · VMess TLS",
        )
        GoleNarges -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Opera's free proxy · Europe, Americas & Asia exits, no account",
            fa = "پروکسی رایگان اپرا · خروجی اروپا، آمریکا و آسیا، بدون حساب",
            ar = "بروكسي Opera المجاني · مخارج أوروبا والأمريكتين وآسيا، بدون حساب",
            es = "Proxy gratuito de Opera · salidas de Europa, América y Asia, sin cuenta",
            ru = "Бесплатный прокси Opera · выходы в Европе, Америке и Азии, без аккаунта",
            zh = "Opera 免费代理 · 欧洲、美洲与亚洲出口，无需账户",
        )
        Mitm -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Domain fronting · local CA · benign SNI, fragmented ClientHello",
            fa = "فرانتینگ دامنه · CA محلی · SNI بی‌خطر و ClientHello تکه‌تکه",
            ar = "تجاوز النطاق · CA محلي · SNI حميد وClientHello مجزأ",
            es = "Domain fronting · CA local · SNI benigno, ClientHello fragmentado",
            ru = "Domain fronting · локальный CA · безобидный SNI, фрагментированный ClientHello",
            zh = "域前置 · 本地 CA · 无害 SNI、分片 ClientHello",
        )
        Veepn -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Free guest, no account · selectable countries · HTTPS proxy",
            fa = "مهمان رایگان، بدون حساب · کشور قابل انتخاب · پروکسی HTTPS",
            ar = "ضيف مجاني، بدون حساب · دول قابلة للاختيار · بروكسي HTTPS",
            es = "Invitado gratis, sin cuenta · países seleccionables · proxy HTTPS",
            ru = "Бесплатный гость, без аккаунта · выбор страны · HTTPS-прокси",
            zh = "免费访客，无需账户 · 可选国家 · HTTPS 代理",
        )
        SoftEther -> dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "SSL-VPN relays · real 4-step tester · updatable archive",
            fa = "تونل SSL-VPN · تستر واقعی ۴مرحله‌ای · لیست و آرشیو قابل بروزرسانی",
            ar = "نفق SSL-VPN · فاحص حقيقي رباعي الخطوات · أرشيف قابل للتحديث",
            es = "Túnel SSL-VPN · probador real de 4 pasos · archivo actualizable",
            ru = "SSL-VPN · реальный 4-шаговый тестер · обновляемый архив",
            zh = "SSL-VPN 中继 · 真实 4 步握手测速 · 可更新服务器库",
        )
    }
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
            EngineChoiceKind.GoleNarges.id,
            EngineChoiceKind.SoftEther.id,
            EngineChoiceKind.Veepn.id,
        )
    }
}

internal data class EngineAutoState(
    val enabled: Boolean = false,
    val order: List<EngineChoiceKind> = PersistedAutoEngines.DEFAULT_ORDER_IDS.mapNotNull(::byId),
    // Lantern and Narcic TG are manual-only: not in DEFAULT_ORDER_IDS and
    // not pre-included in Auto (Narcic TG is Telegram-only, not a tunnel).
    val included: Set<EngineChoiceKind> = EngineChoiceKind.entries
        .filterNot {
            it == EngineChoiceKind.Warp || it == EngineChoiceKind.Lantern ||
                it == EngineChoiceKind.NarcicTg || it == EngineChoiceKind.Mitm
        }.toSet(),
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
        val fullOrder = (parsedOrder + EngineChoiceKind.entries)
            .filterNot { it == EngineChoiceKind.Warp }
            .distinct()
        val includedSet = decoded.includedIds.mapNotNull(::byId).toSet()
            .filterNot { it == EngineChoiceKind.Warp }
            .toSet()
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
    profile.isGoleNarges || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_GOLE_NARGES -> EngineChoiceKind.GoleNarges
    profile.isSoftEther || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_SOFTETHER -> EngineChoiceKind.SoftEther
    profile.isVeepn || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_VEEPN -> EngineChoiceKind.Veepn
    profile.isMitm || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_MITM -> EngineChoiceKind.Mitm
    profile.isLantern || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_LANTERN -> EngineChoiceKind.Lantern
    profile.isNarcicTg || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_NARCIC_TG -> EngineChoiceKind.NarcicTg
    profile.isPsiphon -> EngineChoiceKind.Psiphon
    profile.isTor -> EngineChoiceKind.Tor
    else -> EngineChoiceKind.Xray
}

internal fun profilesForChoice(kind: EngineChoiceKind, profiles: List<VpnProfile>): List<VpnProfile> = when (kind) {
    EngineChoiceKind.Xray -> profiles.filter { choiceKindForProfile(it) == EngineChoiceKind.Xray }
    EngineChoiceKind.Warp -> profiles.filter { it.isWarp || it.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP }
    EngineChoiceKind.Firefox -> profiles.filter { it.isNarcissus || it.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN }
    EngineChoiceKind.Psiphon -> profiles.filter { it.isPsiphon }
    EngineChoiceKind.Lantern -> profiles.filter { it.isLantern || it.subscriptionId == ConfigRepository.DEFAULT_SUB_LANTERN }
    EngineChoiceKind.Geph -> profiles.filter { it.isGeph || it.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH }
    EngineChoiceKind.Tor -> profiles.filter { it.isTor }
    EngineChoiceKind.Windscribe -> profiles.filter { it.isWindscribe || it.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE }
    EngineChoiceKind.Urnetwork -> profiles.filter { it.isUrnetwork || it.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW }
    EngineChoiceKind.TunnelBear -> profiles.filter { it.isTunnelBear || it.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR }
    EngineChoiceKind.Outline -> profiles.filter { it.isOutline || it.subscriptionId == ConfigRepository.DEFAULT_SUB_OUTLINE }
    EngineChoiceKind.Proton -> profiles.filter { it.isProton || it.subscriptionId == ConfigRepository.DEFAULT_SUB_PROTON }
    EngineChoiceKind.Argo -> profiles.filter { it.isArgo || it.subscriptionId == ConfigRepository.DEFAULT_SUB_ARGO }
    EngineChoiceKind.GoleNarges ->
        profiles.filter { it.isGoleNarges || it.subscriptionId == ConfigRepository.DEFAULT_SUB_GOLE_NARGES }
    EngineChoiceKind.SoftEther ->
        profiles.filter { it.isSoftEther || it.subscriptionId == ConfigRepository.DEFAULT_SUB_SOFTETHER }
    EngineChoiceKind.Veepn ->
        profiles.filter { it.isVeepn || it.subscriptionId == ConfigRepository.DEFAULT_SUB_VEEPN }
    EngineChoiceKind.Mitm ->
        profiles.filter { it.isMitm || it.subscriptionId == ConfigRepository.DEFAULT_SUB_MITM }
    EngineChoiceKind.NarcicTg ->
        profiles.filter { it.isNarcicTg || it.subscriptionId == ConfigRepository.DEFAULT_SUB_NARCIC_TG }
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
        EngineChoiceKind.Lantern -> true
        EngineChoiceKind.Geph -> gephReady
        EngineChoiceKind.Tor -> true
        EngineChoiceKind.Windscribe ->
            windscribeReady || profilesForChoice(kind, profiles).any { it.windscribeSettings()?.hasInlineWireGuard() == true }
        EngineChoiceKind.Urnetwork -> urnetworkReady
        EngineChoiceKind.TunnelBear -> tunnelBearReady
        EngineChoiceKind.Outline -> outlineReady
        EngineChoiceKind.Proton -> protonReady
        EngineChoiceKind.Argo -> argoReady
        EngineChoiceKind.GoleNarges ->
            dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRuntime.isCoreAvailable()
        EngineChoiceKind.SoftEther -> true
        EngineChoiceKind.Veepn -> profilesForChoice(kind, profiles).isNotEmpty()
        EngineChoiceKind.Mitm -> profilesForChoice(kind, profiles).isNotEmpty()
        EngineChoiceKind.NarcicTg -> true
    }
}

internal fun EngineChoiceKind.needsAuthWarning(
    readiness: EngineReadiness,
    profiles: List<VpnProfile>,
    @Suppress("UNUSED_PARAMETER") rtl: Boolean,
): String? = when (this) {
    EngineChoiceKind.Windscribe -> if (!readiness.isReady(this, profiles)) {
        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Selected; tap gear to sign in to Windscribe",
            fa = "انتخاب شد؛ برای اتصال از آیکون چرخ‌دنده وارد Windscribe شوید",
            ar = "تم التحديد؛ اضغط الترس لتسجيل الدخول إلى Windscribe",
            es = "Seleccionado; toca el engranaje para entrar en Windscribe",
            ru = "Выбрано; нажмите шестерёнку для входа в Windscribe",
            zh = "已选择；点击齿轮图标登录 Windscribe",
        )
    } else null
    EngineChoiceKind.Firefox -> if (!readiness.firefoxReady) {
        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Selected; tap gear to sign in to Firefox VPN",
            fa = "انتخاب شد؛ برای اتصال از آیکون چرخ‌دنده وارد Firefox VPN شوید",
            ar = "تم التحديد؛ اضغط الترس لتسجيل الدخول إلى Firefox VPN",
            es = "Seleccionado; toca el engranaje para entrar en Firefox VPN",
            ru = "Выбрано; нажмите шестерёнку для входа в Firefox VPN",
            zh = "已选择；点击齿轮图标登录 Firefox VPN",
        )
    } else null
    EngineChoiceKind.Geph -> if (!GephRuntime.hasAccount.value) {
        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Selected; tap gear to create a free Geph account",
            fa = "انتخاب شد؛ از آیکون چرخ‌دنده حساب رایگان Geph بسازید",
            ar = "تم التحديد؛ اضغط الترس لإنشاء حساب Geph مجاني",
            es = "Seleccionado; toca el engranaje para crear cuenta Geph gratis",
            ru = "Выбрано; нажмите шестерёнку для создания аккаунта Geph",
            zh = "已选择；点击齿轮图标创建免费 Geph 账户",
        )
    } else null
    EngineChoiceKind.Urnetwork -> if (!UrnetworkRuntime.hasAccount.value) {
        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Selected; tap gear to connect URnetwork account",
            fa = "انتخاب شد؛ از آیکون چرخ‌دنده حساب URnetwork را وارد کنید",
            ar = "تم التحديد؛ اضغط الترس لربط حساب URnetwork",
            es = "Seleccionado; toca el engranaje para conectar URnetwork",
            ru = "Выбрано; нажмите шестерёнку для настройки URnetwork",
            zh = "已选择；点击齿轮图标连接 URnetwork 账户",
        )
    } else null
    EngineChoiceKind.TunnelBear -> if (TunnelBearRuntime.accounts.value.isEmpty()) {
        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Selected; tap gear to set up TunnelBear account",
            fa = "انتخاب شد؛ از آیکون چرخ‌دنده حساب TunnelBear را بسازید یا وارد شوید",
            ar = "تم التحديد؛ اضغط الترس لإعداد حساب TunnelBear",
            es = "Seleccionado; toca el engranaje para configurar TunnelBear",
            ru = "Выбрано; нажмите шестерёнку для настройки TunnelBear",
            zh = "已选择；点击齿轮图标设置 TunnelBear 账户",
        )
    } else null
    EngineChoiceKind.Proton -> if (!readiness.protonReady) {
        dev.valid7996.narcicgeteway.domain.i18n.trRuntime(
            en = "Selected; free Proton guest servers load automatically, or tap gear to sign in / import .conf",
            fa = "انتخاب شد؛ سرورهای رایگان مهمان Proton خودکار می‌آیند، یا از چرخ‌دنده وارد شوید / .conf وارد کنید",
            ar = "تم التحديد؛ اضغط الترس لتسجيل الدخول إلى Proton أو استيراد .conf",
            es = "Seleccionado; toca el engranaje para entrar en Proton o importar .conf",
            ru = "Выбрано; нажмите шестерёнку для входа в Proton или импорта .conf",
            zh = "已选择；点击齿轮图标登录 Proton VPN 或导入 .conf",
        )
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
        EngineChoiceKind.Lantern -> repository.ensureBuiltInLanternServers()
        EngineChoiceKind.Tor -> repository.ensureBuiltInTorServers()
        EngineChoiceKind.GoleNarges ->
            if (dev.valid7996.narcicgeteway.domain.golenarges.GoleNargesRuntime.isCoreAvailable()) {
                repository.ensureBuiltInGoleNargesServers()
            }
        EngineChoiceKind.SoftEther -> repository.ensureBuiltInSoftEtherServers()
        EngineChoiceKind.Veepn -> repository.ensureBuiltInVeepnServers()
        EngineChoiceKind.Mitm -> repository.ensureBuiltInMitmServers()
        EngineChoiceKind.NarcicTg -> repository.ensureBuiltInNarcicTgServers()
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
