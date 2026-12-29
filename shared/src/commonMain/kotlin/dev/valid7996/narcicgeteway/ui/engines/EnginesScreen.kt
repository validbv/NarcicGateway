package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.geph.LocalGephActions
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
import dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg
import dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgUplink
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.ui.geph.GEPH_ACCENT
import dev.valid7996.narcicgeteway.ui.geph.GephManagementPanel
import dev.valid7996.narcicgeteway.ui.narcissus.NARCISSUS_ACCENT
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusAccountsAndSignInSection
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusBannerBox
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusCoreSettingsSection
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusStatusBanners
import dev.valid7996.narcicgeteway.ui.narcissus.rememberNarcissusManagementState
import dev.valid7996.narcicgeteway.ui.outline.OutlineManagementPanel
import dev.valid7996.narcicgeteway.ui.proton.PROTON_ACCENT
import dev.valid7996.narcicgeteway.ui.proton.ProtonManagementPanel
import dev.valid7996.narcicgeteway.ui.platform.BackHandler
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.settings.IpScannerSheet
import dev.valid7996.narcicgeteway.ui.settings.TelegramProxySheet
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.Personalization
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import dev.valid7996.narcicgeteway.ui.tunnelbear.TUNNELBEAR_ACCENT
import dev.valid7996.narcicgeteway.ui.tunnelbear.TunnelBearManagementContent
import dev.valid7996.narcicgeteway.ui.urnetwork.URNETWORK_ACCENT
import dev.valid7996.narcicgeteway.ui.urnetwork.UrnetworkManagementPanel
import dev.valid7996.narcicgeteway.ui.warp.WARP_ACCENT
import dev.valid7996.narcicgeteway.ui.warp.WarpManagementPanel
import dev.valid7996.narcicgeteway.ui.windscribe.WINDSCRIBE_ACCENT
import dev.valid7996.narcicgeteway.ui.windscribe.WindscribeManagementPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val OUTLINE_ACCENT = Color(0xFF10B981)

private val GOLE_NARGES_ACCENT = Color(0xFFE4573D)

private val LANTERN_ACCENT = Color(0xFFF59E0B)

private val NARCIC_TG_ACCENT = Color(0xFF2AABEE)

enum class BuiltInEngineKind(
    val title: String,
    val subtitle: String,
    val accent: Color,
) {
    Windscribe("Windscribe", "WireGuard · Iran Junk · .conf", WINDSCRIBE_ACCENT),
    Geph("Geph", "Free · No Email · Anti-Filter", GEPH_ACCENT),
    Lantern("Lantern", "Free · No Config · Official Network", LANTERN_ACCENT),
    Warp("Cloudflare WARP", "MASQUE · HTTP/2 · H3 · WoW", WARP_ACCENT),
    Firefox("Firefox VPN", "HTTP/3 · Fastly MASQUE", NARCISSUS_ACCENT),
    Urnetwork("URnetwork", "30 GB Daily Free", URNETWORK_ACCENT),
    TunnelBear("TunnelBear", "OpenVPN TCP 7011 Split", TUNNELBEAR_ACCENT),
    Outline("Outline", "Shadowmere · ss:// · WARP", OUTLINE_ACCENT),
    Proton("Proton VPN", "Stealth TLS 443 · WireGuard", PROTON_ACCENT),
    Argo("Argo VPN", "Bridges · Falcons · Clean IP", dev.valid7996.narcicgeteway.ui.argo.ARGO_ACCENT),
    SoftEther("SoftEther VPN Gate", "SSL-VPN · 4-Step Tester · Archive", SOFTETHER_ACCENT),
    NarcicTg("Narcic TG", "Telegram · FakeTLS ee/dd · SOCKS5", NARCIC_TG_ACCENT),
}

fun engineKindForProfile(profile: VpnProfile?): BuiltInEngineKind? = when {
    profile == null -> null
    profile.isWindscribe || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE -> BuiltInEngineKind.Windscribe
    profile.isGeph || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH -> BuiltInEngineKind.Geph
    profile.isLantern || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_LANTERN -> BuiltInEngineKind.Lantern
    profile.isWarp || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP -> BuiltInEngineKind.Warp
    profile.isNarcissus || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN -> BuiltInEngineKind.Firefox
    profile.isUrnetwork || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW -> BuiltInEngineKind.Urnetwork
    profile.isTunnelBear || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR -> BuiltInEngineKind.TunnelBear
    profile.isOutline || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_OUTLINE -> BuiltInEngineKind.Outline
    profile.isProton || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_PROTON -> BuiltInEngineKind.Proton
    profile.isArgo || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_ARGO -> BuiltInEngineKind.Argo
    profile.isSoftEther || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_SOFTETHER -> BuiltInEngineKind.SoftEther
    profile.isNarcicTg || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_NARCIC_TG -> BuiltInEngineKind.NarcicTg
    else -> null
}

private fun EngineChoiceKind.icon(): ImageVector = when (this) {
    EngineChoiceKind.Xray -> EngineIcons.FlightTakeoff
    EngineChoiceKind.Warp -> EngineIcons.WbSunny
    EngineChoiceKind.Firefox -> EngineIcons.Pets
    EngineChoiceKind.Psiphon -> EngineIcons.Cloud
    EngineChoiceKind.Lantern -> EngineIcons.WbSunny
    EngineChoiceKind.Geph -> EngineIcons.Hub
    EngineChoiceKind.Tor -> EngineIcons.Layers
    EngineChoiceKind.Windscribe -> EngineIcons.VpnKey
    EngineChoiceKind.Urnetwork -> EngineIcons.PublicGlobe
    EngineChoiceKind.TunnelBear -> EngineIcons.Shield
    EngineChoiceKind.Outline -> EngineIcons.Layers
    EngineChoiceKind.Proton -> EngineIcons.VpnKey
    EngineChoiceKind.Argo -> EngineIcons.Shield
    EngineChoiceKind.GoleNarges -> EngineIcons.PublicGlobe
    EngineChoiceKind.SoftEther -> EngineIcons.VpnKey
    EngineChoiceKind.NarcicTg -> EngineIcons.Hub
}

private fun EngineChoiceKind.accentFor(palette: NaturalPalette): Color = when (this) {
    EngineChoiceKind.Warp -> WARP_ACCENT
    EngineChoiceKind.Windscribe -> WINDSCRIBE_ACCENT
    EngineChoiceKind.Geph -> GEPH_ACCENT
    EngineChoiceKind.Lantern -> LANTERN_ACCENT
    EngineChoiceKind.Firefox -> NARCISSUS_ACCENT
    EngineChoiceKind.Urnetwork -> URNETWORK_ACCENT
    EngineChoiceKind.TunnelBear -> TUNNELBEAR_ACCENT
    EngineChoiceKind.Outline -> OUTLINE_ACCENT
    EngineChoiceKind.Proton -> PROTON_ACCENT
    EngineChoiceKind.Argo -> dev.valid7996.narcicgeteway.ui.argo.ARGO_ACCENT
    EngineChoiceKind.GoleNarges -> GOLE_NARGES_ACCENT
    EngineChoiceKind.SoftEther -> SOFTETHER_ACCENT
    EngineChoiceKind.NarcicTg -> NARCIC_TG_ACCENT
    else -> palette.accent
}

private sealed interface EngineSubPage {
    data object AutoSettings : EngineSubPage
    data class Detail(val choice: EngineChoiceKind) : EngineSubPage
}

private fun parseSubPage(key: String?): EngineSubPage? = when {
    key == null -> null
    key == "auto" -> EngineSubPage.AutoSettings
    key.startsWith("detail:") -> {
        val id = key.removePrefix("detail:")
        EngineChoiceKind.entries.firstOrNull { it.id == id }?.let { EngineSubPage.Detail(it) }
    }
    else -> null
}

/**
 * Engines screen matching Blackdey's exact vertical ExpressVPN/Proton-inspired protocol layout:
 * Intro header, featured Auto card with Auto order entry, single grouped manual radio card with
 * gear icons opening each engine's dedicated panel & servers, and Tools & Intelligence section.
 */
@Composable
fun EnginesScreen(
    repository: ConfigRepository,
    contentPadding: PaddingValues,
    personalization: Personalization,
    onServerActivated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberNaturalPalette(amoled = personalization.amoledBlack)
    val motion = LocalMotionPolicy.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()

    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val activeId by repository.activeId.collectAsStateWithLifecycle()
    val activeProfile = remember(profiles, activeId) { profiles.firstOrNull { it.id == activeId } }
    val vpnStatus by VpnManager.status.collectAsStateWithLifecycle()
    val connected = vpnStatus.state == ConnectionState.Connected
    val vpnBusy = vpnStatus.state.isActive || vpnStatus.state.isTransitioning

    val wsAccounts by WindscribeRuntime.accounts.collectAsStateWithLifecycle()
    val wsHasUsable = wsAccounts.any { it.sessionValid && it.sessionAuthHash.isNotBlank() }
    val gephHasAccount by GephRuntime.hasAccount.collectAsStateWithLifecycle()
    val warpIdentity by WarpRuntime.identity.collectAsStateWithLifecycle()
    val warpCoreReady by WarpRuntime.coreAvailable.collectAsStateWithLifecycle()
    val warpReady = warpCoreReady || warpIdentity.enrolled
    val fxAccounts by NarcissusRuntime.accounts.collectAsStateWithLifecycle()
    val fxHasUsable = fxAccounts.isNotEmpty()
    val urnHasAccount by UrnetworkRuntime.hasAccount.collectAsStateWithLifecycle()
    val tbAccounts by TunnelBearRuntime.accounts.collectAsStateWithLifecycle()
    val tbHasAccount = tbAccounts.isNotEmpty()
    val xrayHasConfigs = remember(profiles) {
        profiles.any { choiceKindForProfile(it) == EngineChoiceKind.Xray }
    }
    val outlineHasServers = remember(profiles) {
        profiles.any { it.isOutline }
    }
    val protonHasServers = remember(profiles) {
        profiles.any { it.isProton }
    }
    val argoHasServers = remember(profiles) {
        profiles.any { it.isArgo }
    }

    val readiness = remember(xrayHasConfigs, warpReady, fxHasUsable, gephHasAccount, wsHasUsable, urnHasAccount, tbHasAccount, outlineHasServers, protonHasServers, argoHasServers) {
        EngineReadiness(
            xrayReady = xrayHasConfigs,
            warpReady = warpReady,
            firefoxReady = fxHasUsable,
            gephReady = gephHasAccount,
            windscribeReady = wsHasUsable,
            urnetworkReady = urnHasAccount,
            tunnelBearReady = tbHasAccount,
            outlineReady = outlineHasServers,
            protonReady = protonHasServers,
            argoReady = argoHasServers,
        )
    }

    var autoState by remember(repository) { mutableStateOf(EngineAutoStore.load(repository)) }
    fun updateAuto(transform: (EngineAutoState) -> EngineAutoState) {
        val next = transform(autoState)
        autoState = next
        EngineAutoStore.save(repository, next)
    }

    val activeChoice = remember(activeProfile) { choiceKindForProfile(activeProfile) }
    val selectedChoice: EngineChoiceKind? = if (autoState.enabled) null else activeChoice

    var subPageKey by rememberSaveable { mutableStateOf<String?>(null) }
    val currentSubPage = parseSubPage(subPageKey)

    var toastMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.servers.value.isEmpty()) {
            dev.valid7996.narcicgeteway.domain.softether.SoftEtherRuntime.ensureLoaded()
            repository.ensureBuiltInSoftEtherServers()
        }
    }
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2_400L)
            toastMessage = null
        }
    }

    val subscriptions by repository.subscriptions.collectAsStateWithLifecycle()
    var showIpScanner by rememberSaveable { mutableStateOf(false) }
    var showTgProxySheet by rememberSaveable { mutableStateOf(false) }
    var showSubCodeDialog by rememberSaveable { mutableStateOf(false) }
    var testingAllEngines by remember { mutableStateOf(false) }

    fun openSubPage(key: String?) {
        toastMessage = null
        subPageKey = key
    }

    BackHandler(enabled = currentSubPage != null) {
        openSubPage(null)
    }

    fun showDisconnectedGuardToast() {
        toastMessage = trRuntime(
            "Disconnect first before switching engines",
            "برای تغییر موتور، اول اتصال را قطع کنید",
            "افصل الاتصال أولاً قبل تبديل المحرك",
            "Desconecta primero antes de cambiar de motor",
            "Сначала отключитесь перед сменой движка",
            "切换引擎前请先断开连接",
        )
    }

    fun onPickAuto() {
        if (vpnBusy && !autoState.enabled) {
            showDisconnectedGuardToast()
            return
        }
        val nextState = autoState.copy(enabled = true)
        autoState = nextState
        EngineAutoStore.save(repository, nextState)
        pickBestAutoChoice(nextState, repository, readiness)
    }

    fun onPickManual(choice: EngineChoiceKind) {
        val currentOrActive = activeChoice
        if (vpnBusy && (autoState.enabled || currentOrActive != choice)) {
            showDisconnectedGuardToast()
            return
        }
        val nextState = autoState.copy(enabled = false)
        autoState = nextState
        EngineAutoStore.save(repository, nextState)

        val chosen = activateChoiceProfile(choice, repository, createOnDemand = true)
        if (chosen == null && choice == EngineChoiceKind.Proton) {
            // Lazy guest sync: Proton with no servers yet loads its free
            // Tier-0 servers credentiallessly, like other engines that
            // create their profile on demand, then activates the best one.
            if (ProtonRuntime.takeAsGuestAction == null) {
                toastMessage = trRuntime(
                    "Proton sync module not ready",
                    "ماژول همگام‌سازی Proton آماده نیست",
                    "وحدة مزامنة Proton غير جاهزة",
                    "El módulo de Proton no está listo",
                    "Модуль Proton не готов",
                    "Proton 同步模块未就绪",
                )
                return
            }
            toastMessage = trRuntime(
                "Loading free Proton guest servers…",
                "در حال دریافت سرورهای رایگان مهمان Proton…",
                "جارٍ جلب خوادم ضيف Proton المجانية…",
                "Cargando servidores gratuitos de invitado Proton…",
                "Загрузка бесплатных гостевых серверов Proton…",
                "正在加载 Proton 免费访客服务器…",
            )
            // Durable scope: leaving Engines must not kill guest sync.
            ProtonRuntime.launchGuestSync { result ->
                result.onSuccess {
                    activateChoiceProfile(EngineChoiceKind.Proton, repository, createOnDemand = true)
                }
                toastMessage = result.fold(
                    onSuccess = { it.messageFa },
                    onFailure = { err ->
                        err.message ?: trRuntime(
                            "Failed to load Proton guest servers",
                            "خطا در دریافت سرورهای مهمان Proton",
                            "فشل جلب خوادم ضيف Proton",
                            "Error al cargar servidores de invitado Proton",
                            "Ошибка загрузки гостевых серверов Proton",
                            "加载 Proton 访客服务器失败",
                        )
                    },
                )
            }
            return
        }
        if (chosen == null && choice == EngineChoiceKind.Xray) {
            toastMessage = trRuntime(
                "Add an Xray config or subscription in Servers first",
                "ابتدا در بخش سرورها یک کانفیگ یا اشتراک Xray اضافه کنید",
                "أضف إعداد Xray أو اشتراكًا في قسم الخوادم أولاً",
                "Añade primero una config o suscripción Xray en Servidores",
                "Сначала добавьте конфиг или подписку Xray в разделе Серверы",
                "请先在服务器页面添加 Xray 配置或订阅",
            )
            return
        }
        val authHint = choice.needsAuthWarning(readiness, repository.profiles.value, rtl)
        if (authHint != null) {
            toastMessage = authHint
        }
    }

    fun onMeasureFastestAndSelect() {
        if (testingAllEngines) return
        if (vpnBusy) {
            showDisconnectedGuardToast()
            return
        }
        testingAllEngines = true
        scope.launch(Dispatchers.Default) {
            try {
                val eligible = autoState.order.filter { it in autoState.included }
                    .ifEmpty { EngineChoiceKind.entries.filterNot { it == EngineChoiceKind.Warp } }
                val probes = eligible.flatMap { kind ->
                    val list = profilesForChoice(kind, repository.profiles.value)
                    if (!readiness.isReady(kind, list)) emptyList()
                    else when (kind) {
                        EngineChoiceKind.Geph -> list.filter { it.gephSettings()?.isAuto != true }.take(2)
                            .ifEmpty { list.take(1) }
                        EngineChoiceKind.Warp -> list.take(2)
                        EngineChoiceKind.Xray -> list.take(4)
                        else -> list.take(2)
                    }
                }.distinctBy { it.id }

                if (probes.isEmpty()) {
                    toastMessage = trRuntime(
                        "No ready engine targets found",
                        "موتور آماده‌ای برای تست پیدا نشد",
                        "لم يُعثر على محرك جاهز للاختبار",
                        "No se encontraron motores listos para probar",
                        "Готовые движки для теста не найдены",
                        "未找到可测试的就绪引擎",
                    )
                } else {
                    var bestId: String? = null
                    var bestMs = Int.MAX_VALUE
                    PingService.measureAll(
                        profiles = probes,
                        useRealDelay = true,
                        concurrency = 6,
                        chainConfig = repository::chainProbeConfig,
                        detectCountry = false,
                    ) { id, ms, cc ->
                        repository.setPing(id, ms ?: PingService.FAILED_PING, cc, persist = false)
                        if (ms != null && ms > 0 && ms < bestMs) {
                            bestMs = ms
                            bestId = id
                        }
                    }
                    repository.flushProfiles()
                    val winner = bestId?.let { repository.profile(it) }
                    if (winner != null) {
                        repository.setActive(winner.id)
                        val kind = choiceKindForProfile(winner)
                        val routeName = kind?.title ?: winner.name
                        toastMessage = trRuntime(
                            "Fastest route selected: $routeName (${bestMs} ms)",
                            "سریع‌ترین مسیر انتخاب شد: $routeName (${bestMs} ms)",
                            "تم اختيار أسرع مسار: $routeName (${bestMs} ms)",
                            "Ruta más rápida seleccionada: $routeName (${bestMs} ms)",
                            "Выбран быстрейший маршрут: $routeName (${bestMs} мс)",
                            "已选择最快线路: $routeName (${bestMs} ms)",
                        )
                    } else {
                        toastMessage = trRuntime(
                            "No reachable engine responded",
                            "پاسخ سالم از موتورهای آماده دریافت نشد",
                            "لم يستجب أي محرك جاهز",
                            "Ningún motor disponible respondió",
                            "Ни один готовый движок не ответил",
                            "没有就绪引擎响应",
                        )
                    }
                }
            } finally {
                testingAllEngines = false
            }
        }
    }

    val slideSign = if (rtl) -1 else 1
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        AnimatedContent(
            targetState = currentSubPage,
            transitionSpec = {
                val transform = if (motion.isOff) {
                    fadeIn(snap()).togetherWith(fadeOut(snap()))
                } else {
                    val enteringSubPage = targetState != null
                    val enterMs = motion.fastDurationMs.coerceAtLeast(140)
                    val exitMs = (enterMs * 0.72f).toInt().coerceAtLeast(100)
                    if (enteringSubPage) {
                        (slideInHorizontally(
                            animationSpec = tween(enterMs, easing = MotionPolicy.EaseOutExpo),
                            initialOffsetX = { full -> (full * 0.16f).toInt() * slideSign },
                        ) + fadeIn(tween(enterMs, easing = MotionPolicy.EaseOutExpo)))
                            .togetherWith(
                                slideOutHorizontally(
                                    animationSpec = tween(exitMs, easing = MotionPolicy.EaseOutExpo),
                                    targetOffsetX = { full -> -(full * 0.06f).toInt() * slideSign },
                                ) + fadeOut(tween(exitMs, easing = MotionPolicy.EaseOutExpo)),
                            )
                    } else {
                        (slideInHorizontally(
                            animationSpec = tween(enterMs, easing = MotionPolicy.EaseOutExpo),
                            initialOffsetX = { full -> -(full * 0.08f).toInt() * slideSign },
                        ) + fadeIn(tween(enterMs, easing = MotionPolicy.EaseOutExpo)))
                            .togetherWith(
                                slideOutHorizontally(
                                    animationSpec = tween(exitMs, easing = MotionPolicy.EaseOutExpo),
                                    targetOffsetX = { full -> (full * 0.16f).toInt() * slideSign },
                                ) + fadeOut(tween(exitMs, easing = MotionPolicy.EaseOutExpo)),
                            )
                    }
                }
                transform.using(SizeTransform(clip = false))
            },
            label = "enginesSubPage",
        ) { page ->
            when (page) {
                null -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = contentPadding.calculateTopPadding() + 8.dp,
                            bottom = contentPadding.calculateBottomPadding() + 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item(key = "head", contentType = "head") {
                            Column(Modifier.fillMaxWidth()) {
                                EngineScreenTitle(
                                    title = tr("Engines", "موتورها", "المحركات", "Motores", "Движки", "引擎"),
                                    palette = palette,
                                )
                                Text(
                                    text = tr(
                                        "An engine is how Narcic Getway bypasses filtering. Keep Auto if you're unsure.",
                                        "موتور، راهی است که نارسیس گت‌وی از فیلتر عبور می‌کند. اگر مطمئن نیستید Auto را نگه دارید.",
                                        "المحرك هو الطريقة التي يتجاوز بها Narcic Getway الحجب. أبقِ خيار Auto إذا لم تكن متأكدًا.",
                                        "Un motor es cómo Narcic Getway evade el bloqueo. Mantén Auto si no estás seguro.",
                                        "Движок определяет способ обхода блокировок Narcic Getway. Если не уверены, оставьте Auto.",
                                        "引擎决定 Narcic Getway 如何绕过封锁。如果不确定，请保持自动 (Auto)。",
                                    ),
                                    fontSize = 13.5.sp,
                                    lineHeight = 20.sp,
                                    color = palette.textSecondary,
                                    maxLines = 3,
                                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
                                )
                            }
                        }

                        item(key = "auto", contentType = "auto") {
                            BlackdeyAutoCard(
                                selected = autoState.enabled,
                                running = connected && autoState.enabled,
                                chain = autoState.formattedChain(),
                                palette = palette,
                                motion = motion,
                                rtl = rtl,
                                onPick = ::onPickAuto,
                                onSettings = { openSubPage("auto") },
                            )
                        }

                        item(key = "list-h", contentType = "header") {
                            EngineSectionTitle(
                                title = tr("Manual selection", "انتخاب دستی", "اختيار يدوي", "Selección manual", "Ручной выбор", "手动选择"),
                                palette = palette,
                            )
                        }

                        item(key = "list", contentType = "list") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .blackdeyCard(palette),
                            ) {
                                EngineChoiceKind.entries
                                    .filterNot { it == EngineChoiceKind.Warp }
                                    .forEachIndexed { index, choice ->
                                    if (index > 0) EngineRowDivider(palette = palette, inset = 56.dp)
                                    val isSelected = selectedChoice == choice
                                    val isRunning = connected && !autoState.enabled && activeChoice == choice
                                    BlackdeyChoiceRow(
                                        choice = choice,
                                        icon = choice.icon(),
                                        selected = isSelected,
                                        running = isRunning,
                                        palette = palette,
                                        motion = motion,
                                        rtl = rtl,
                                        onSettings = { openSubPage("detail:${choice.id}") },
                                        onClick = { onPickManual(choice) },
                                        needsSetup = choice in setOf(
                                            EngineChoiceKind.Windscribe,
                                            EngineChoiceKind.Firefox,
                                            EngineChoiceKind.Geph,
                                            EngineChoiceKind.Urnetwork,
                                            EngineChoiceKind.TunnelBear,
                                            EngineChoiceKind.Proton,
                                        ) && !readiness.isReady(choice, profiles),
                                    )
                                }
                            }
                        }


                        item(key = "tools-h", contentType = "header") {
                            EngineSectionTitle(
                                title = tr("Tools & intelligence", "هوشمندی و ابزارها", "الأدوات والذكاء", "Herramientas e inteligencia", "Инструменты", "工具与智能"),
                                palette = palette,
                            )
                        }

                        item(key = "tools", contentType = "tools") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .blackdeyCard(palette),
                            ) {
                                BlackdeyToolRow(
                                    icon = EngineIcons.CleaningServices,
                                    title = tr("Clean IP scanner", "اسکنر آی‌پی تمیز", "فاحص IP النظيف", "Escáner de IP limpias", "Сканер чистых IP", "优选 IP 扫描器"),
                                    subtitle = tr(
                                        "Healthy Cloudflare IPs on this network for CDN configs",
                                        "آی‌پی‌های سالم کلودفلر روی همین شبکه، برای کانفیگ‌های CDN",
                                        "عناوين Cloudflare السليمة على هذه الشبكة لإعدادات CDN",
                                        "IPs saludables de Cloudflare en esta red para configs CDN",
                                        "Чистые IP Cloudflare в текущей сети для CDN-конфигов",
                                        "探测当前网络可用的 Cloudflare 优选 IP 用于 CDN 配置",
                                    ),
                                    palette = palette,
                                    motion = motion,
                                    onClick = { showIpScanner = true },
                                )
                                EngineRowDivider(palette = palette, inset = 64.dp)
                                BlackdeyToolRow(
                                    icon = EngineIcons.SpeedGauge,
                                    title = tr("Benchmark ready engines", "تست پینگ موتورهای آماده", "اختبار سرعة المحركات الجاهزة", "Probar motores listos", "Тест готовых движков", "测速就绪引擎"),
                                    subtitle = tr(
                                        "Live probe ready routes and switch to the lowest latency engine",
                                        "تست واقعی مسیرهای فعال و انتخاب کم‌تاخیرترین موتور",
                                        "فحص المسارات الجاهزة واختيار الأقل تأخيرًا",
                                        "Sondea rutas listas y cambia al motor más rápido",
                                        "Проверка готовых маршрутов и выбор самого быстрого",
                                        "实测可用线路并自动切换至最低延迟引擎",
                                    ),
                                    palette = palette,
                                    motion = motion,
                                    busy = testingAllEngines,
                                    onClick = ::onMeasureFastestAndSelect,
                                )
                                EngineRowDivider(palette = palette, inset = 64.dp)
                                if (repository.isVaultCodeEntryAvailable()) {
                                    val vaultActive = repository.hasRedeemedVaultSecret()
                                    val vaultSubCount = subscriptions.count {
                                        ConfigRepository.isVaultSubscription(it.id)
                                    }
                                    BlackdeyToolRow(
                                        icon = EngineIcons.VpnKey,
                                        title = tr(
                                            "Redeem subscription code",
                                            "دریافت کد اشتراک",
                                            "استرداد رمز الاشتراك",
                                            "Canjear código de suscripción",
                                            "Активировать код подписки",
                                            "兑换订阅代码",
                                        ),
                                        subtitle = if (vaultActive) {
                                            tr(
                                                "Active ($vaultSubCount locked subscriptions)",
                                                "کد فعال ($vaultSubCount اشتراک قفل‌شده)",
                                                "الرمز نشط ($vaultSubCount اشتراكات مقفلة)",
                                                "Código activo ($vaultSubCount suscripciones bloqueadas)",
                                                "Код активен ($vaultSubCount закрытых подписок)",
                                                "代码已激活（$vaultSubCount 个锁定订阅）",
                                            )
                                        } else {
                                            tr(
                                                "Enter a code to fetch locked subscriptions",
                                                "برای دریافت اشتراک‌های قفل‌شده کد را وارد کنید",
                                                "أدخل الرمز لجلب الاشتراكات المقفلة",
                                                "Ingresa un código para obtener suscripciones bloqueadas",
                                                "Введите код для загрузки закрытых подписок",
                                                "输入代码以获取锁定订阅",
                                            )
                                        },
                                        palette = palette,
                                        motion = motion,
                                        onClick = { showSubCodeDialog = true },
                                    )
                                    EngineRowDivider(palette = palette, inset = 64.dp)
                                }
                                BlackdeyToolRow(
                                    icon = EngineIcons.Cloud,
                                    title = tr(
                                        "Build Telegram Proxy on Cloudflare",
                                        "ساخت پروکسی تلگرام روی کلادفلر",
                                        "إنشاء وكيل تيليجرام على Cloudflare",
                                        "Crear proxy de Telegram en Cloudflare",
                                        "Прокси Telegram на Cloudflare",
                                        "在 Cloudflare 构建 Telegram 代理",
                                    ),
                                    subtitle = tr(
                                        "Deploy & verify personal Telegram WEB proxy on Workers / Pages",
                                        "ساخت و تست واقعی پروکسی WEB تلگرام با Workers / Pages و دامنه اختصاصی",
                                        "نشر واختبار وكيل Telegram WEB الشخصي عبر Workers / Pages",
                                        "Despliega y verifica proxy WEB personal en Workers / Pages",
                                        "Развёртывание и тест личного WEB-прокси на Workers / Pages",
                                        "通过 Workers / Pages 部署并验证个人 Telegram WEB 代理",
                                    ),
                                    palette = palette,
                                    motion = motion,
                                    onClick = { showTgProxySheet = true },
                                )
                            }
                        }
                    }
                }

                EngineSubPage.AutoSettings -> {
                    AutoSettingsSubPage(
                        auto = autoState,
                        palette = palette,
                        motion = motion,
                        rtl = rtl,
                        contentPadding = contentPadding,
                        testingFastest = testingAllEngines,
                        onBack = { openSubPage(null) },
                        onToggleAuto = { on ->
                            if (on) {
                                onPickAuto()
                            } else {
                                updateAuto { it.copy(enabled = false) }
                            }
                        },
                        onIncludeChange = { choice, include ->
                            updateAuto { s ->
                                val nextInc = if (include) s.included + choice else s.included - choice
                                s.copy(included = nextInc)
                            }
                        },
                        onMove = { choice, delta ->
                            updateAuto { s ->
                                val list = s.order.toMutableList()
                                val i = list.indexOf(choice)
                                val j = (i + delta).coerceIn(0, list.lastIndex)
                                if (i >= 0 && i != j) {
                                    list.removeAt(i)
                                    list.add(j, choice)
                                }
                                s.copy(order = list)
                            }
                        },
                        onPreferFastestChange = { prefer ->
                            updateAuto { it.copy(preferFastestPing = prefer) }
                        },
                        onRunFastestNow = ::onMeasureFastestAndSelect,
                    )
                }

                is EngineSubPage.Detail -> {
                    EngineDetailSubPage(
                        choice = page.choice,
                        repository = repository,
                        profiles = profiles,
                        activeId = activeId,
                        palette = palette,
                        motion = motion,
                        rtl = rtl,
                        contentPadding = contentPadding,
                        wsHasUsable = wsHasUsable,
                        gephHasAccount = gephHasAccount,
                        fxAccounts = fxAccounts,
                        onBack = { openSubPage(null) },
                        onActivateEngine = {
                            onPickManual(page.choice)
                        },
                        onServerActivated = {
                            updateAuto { it.copy(enabled = false) }
                            onServerActivated()
                        },
                        onToast = { toastMessage = it },
                    )
                }
            }
        }

        BlackdeyToastBanner(
            message = toastMessage,
            palette = palette,
            motion = motion,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp),
        )
    }

    if (showIpScanner) {
        IpScannerSheet(onDismiss = { showIpScanner = false })
    }
    if (showTgProxySheet) {
        TelegramProxySheet(onDismiss = { showTgProxySheet = false }, initialBuilderTab = true)
    }
    if (showSubCodeDialog) {
        SubscriptionCodeDialog(
            repository = repository,
            palette = palette,
            onDismiss = { showSubCodeDialog = false },
            onToast = { toastMessage = it },
        )
    }
}

@Composable
private fun AutoSettingsSubPage(
    auto: EngineAutoState,
    palette: NaturalPalette,
    motion: MotionPolicy,
    rtl: Boolean,
    contentPadding: PaddingValues,
    testingFastest: Boolean,
    onBack: () -> Unit,
    onToggleAuto: (Boolean) -> Unit,
    onIncludeChange: (EngineChoiceKind, Boolean) -> Unit,
    onMove: (EngineChoiceKind, Int) -> Unit,
    onPreferFastestChange: (Boolean) -> Unit,
    onRunFastestNow: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        BlackdeySubPageHeader(
            title = tr("Auto settings", "تنظیمات Auto", "إعدادات Auto", "Ajustes de Auto", "Настройки Auto", "自动设置"),
            subtitle = tr(
                "Engine priority order and auto selection behavior",
                "ترتیب امتحان موتورها و انتخاب بهترین مسیر",
                "ترتيب أولوية المحركات والاختيار التلقائي",
                "Orden de prioridad y selección automática",
                "Приоритет движков и автовыбор",
                "引擎优先级与自动选择行为",
            ),
            palette = palette,
            motion = motion,
            rtl = rtl,
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 4.dp,
                bottom = contentPadding.calculateBottomPadding() + 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "on") {
                BlackdeyGroupCard(palette = palette) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactilePressClick(motion = motion, onClick = { onToggleAuto(!auto.enabled) })
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EngineIconBox(
                            icon = EngineIcons.AutoAwesome,
                            size = 38.dp,
                            tint = palette.accent,
                            filled = false,
                            palette = palette,
                            motion = motion,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = tr("Keep Auto enabled", "Auto روشن باشد", "إبقاء Auto مفعلًا", "Mantener Auto activo", "Оставлять Auto включённым", "保持 Auto 启用"),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = tr(
                                    "Automatically selects the best ready engine following this priority list",
                                    "بهترین موتور آماده بر اساس ترتیب زیر انتخاب می‌شود",
                                    "يختار تلقائيًا أفضل محرك جاهز وفق قائمة الأولوية",
                                    "Selecciona automáticamente el mejor motor según esta lista",
                                    "Автоматически выбирает лучший готовый движок по списку",
                                    "按下方优先级自动选择最佳就绪引擎",
                                ),
                                fontSize = 12.5.sp,
                                color = palette.textSecondary,
                                maxLines = 2,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        BlackdeySwitch(checked = auto.enabled, onCheckedChange = onToggleAuto, palette = palette)
                    }
                }
            }

            item(key = "order") {
                BlackdeyGroupCard(
                    title = tr("Priority order", "ترتیب امتحان", "ترتيب الأولوية", "Orden de prioridad", "Порядок проверки", "尝试顺序"),
                    footer = tr(
                        "Disabled engines are skipped by Auto. Use the arrows to reorder.",
                        "موتورهای خاموش در Auto امتحان نمی‌شوند. با فلش‌ها ترتیب را عوض کنید.",
                        "يتم تخطي المحركات المعطلة في Auto. استخدم الأسهم لإعادة الترتيب.",
                        "Los motores desactivados se omiten en Auto. Usa las flechas para reordenar.",
                        "Отключённые движки пропускаются в Auto. Меняйте порядок стрелками.",
                        "已禁用的引擎会在 Auto 中跳过，可用箭头调整顺序。",
                    ),
                    palette = palette,
                ) {
                    auto.order.forEachIndexed { index, choice ->
                        if (index > 0) EngineRowDivider(palette = palette, inset = 16.dp)
                        val included = choice in auto.included
                        AutoChainRow(
                            choice = choice,
                            index = index,
                            isLast = index == auto.order.lastIndex,
                            included = included,
                            palette = palette,
                            motion = motion,
                            onInclude = { onIncludeChange(choice, it) },
                            onMove = { delta -> onMove(choice, delta) },
                        )
                    }
                }
            }

            item(key = "opts") {
                BlackdeyGroupCard(
                    title = tr("Options", "گزینه‌ها", "الخيارات", "Opciones", "Параметры", "选项"),
                    palette = palette,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactilePressClick(motion = motion, onClick = { onPreferFastestChange(!auto.preferFastestPing) })
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = tr(
                                    "Prefer lowest measured ping",
                                    "ترجیح سریع‌ترین پینگ اندازه‌گیری‌شده",
                                    "تفضيل أقل بينغ مقاس",
                                    "Preferir menor ping medido",
                                    "Предпочитать минимальный пинг",
                                    "优先最低实测延迟",
                                ),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = tr(
                                    "Uses measured RTT scores across ready engines before falling back to list order",
                                    "در صورت وجود نتایج پینگ واقعی، کم‌تاخیرترین موتور اول انتخاب می‌شود",
                                    "يستخدم نتائج البينغ المقاسة للمحركات الجاهزة قبل الترتيب الافتراضي",
                                    "Usa los pings reales de motores listos antes del orden manual",
                                    "Учитывает реальный пинг готовых движков до порядка в списке",
                                    "有实测延迟时优先选择延迟最低的就绪引擎",
                                ),
                                fontSize = 12.5.sp,
                                color = palette.textSecondary,
                                maxLines = 2,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        BlackdeySwitch(
                            checked = auto.preferFastestPing,
                            onCheckedChange = onPreferFastestChange,
                            palette = palette,
                        )
                    }
                    EngineRowDivider(palette = palette, inset = 14.dp)
                    BlackdeyToolRow(
                        icon = EngineIcons.SpeedGauge,
                        title = tr(
                            "Benchmark and pick best engine",
                            "تست پینگ و انتخاب بهترین موتور",
                            "اختبار واختيار أفضل محرك",
                            "Probar y elegir el mejor motor",
                            "Проверить и выбрать лучший движок",
                            "测速并选择最佳引擎",
                        ),
                        subtitle = tr(
                            "Probes enabled engines right now and activates the fastest route",
                            "تست زنده روی موتورهای روشن لیست و فعال‌سازی سریع‌ترین مسیر",
                            "يفحص المحركات المفعّلة الآن ويفعّل المسار الأسرع",
                            "Sondea los motores activos ahora y elige la ruta más rápida",
                            "Проверяет включённые движки сейчас и выбирает самый быстрый",
                            "立即探测已启用的引擎并激活最快线路",
                        ),
                        palette = palette,
                        motion = motion,
                        busy = testingFastest,
                        onClick = onRunFastestNow,
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoChainRow(
    choice: EngineChoiceKind,
    index: Int,
    isLast: Boolean,
    included: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onInclude: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .tactilePressClick(
                        motion = motion,
                        pressedScale = 0.88f,
                        enabled = index > 0,
                        role = Role.Button,
                        onClick = { onMove(-1) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = EngineIcons.ArrowUp,
                    contentDescription = tr("Move up", "بالا", "للأعلى", "Subir", "Вверх", "上移"),
                    tint = if (index == 0) palette.textTertiary.copy(alpha = 0.3f) else palette.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .tactilePressClick(
                        motion = motion,
                        pressedScale = 0.88f,
                        enabled = !isLast,
                        role = Role.Button,
                        onClick = { onMove(1) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = EngineIcons.ArrowDown,
                    contentDescription = tr("Move down", "پایین", "للأسفل", "Bajar", "Вниз", "下移"),
                    tint = if (isLast) palette.textTertiary.copy(alpha = 0.3f) else palette.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(if (included) palette.accent.copy(alpha = 0.14f) else palette.cardSecondary),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "${index + 1}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (included) palette.accent else palette.textTertiary,
            )
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = choice.icon(),
            contentDescription = null,
            tint = if (included) palette.textPrimary else palette.textTertiary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = choice.localizedTitle(),
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (included) palette.textPrimary else palette.textTertiary,
            style = TextStyle(textDirection = TextDirection.Ltr),
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        BlackdeySwitch(checked = included, onCheckedChange = onInclude, palette = palette)
    }
}

@Composable
private fun EngineDetailSubPage(
    choice: EngineChoiceKind,
    repository: ConfigRepository,
    profiles: List<VpnProfile>,
    activeId: String?,
    palette: NaturalPalette,
    motion: MotionPolicy,
    rtl: Boolean,
    contentPadding: PaddingValues,
    wsHasUsable: Boolean,
    gephHasAccount: Boolean,
    fxAccounts: List<dev.valid7996.narcicgeteway.domain.narcissus.NarcissusAccount>,
    onBack: () -> Unit,
    onActivateEngine: () -> Unit,
    onServerActivated: () -> Unit,
    onToast: (String) -> Unit,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val cardColor = if (palette.isDark) Color(0xFF1C202E) else Color(0xFFF3F5FA)
    val accent = choice.accentFor(palette)

    val wsActions = LocalWindscribeActions.current
    val gephActions = LocalGephActions.current
    val warpActions = LocalWarpActions.current
    val fxActions = LocalNarcissusActions.current
    val urnActions = LocalUrnetworkActions.current

    // Lantern locations live in the core, not in a subscription: once the
    // core has reported them (after a connect), materialize them as real
    // entries in this list so they are selectable here, not only in the
    // edit sheet. Sync is idempotent and preserves the selection.
    if (choice == EngineChoiceKind.Lantern) {
        val lanternLocations by dev.valid7996.narcicgeteway.domain.config.LanternLocationStore.locations
            .collectAsStateWithLifecycle()
        LaunchedEffect(lanternLocations) {
            if (lanternLocations.isNotEmpty()) {
                repository.syncBuiltInLanternServers(lanternLocations)
            }
        }
    }

    val engineServers = remember(profiles, choice) { profilesForChoice(choice, profiles) }
    var searchQuery by rememberSaveable(choice.id) { mutableStateOf("") }
    val filteredServers = remember(engineServers, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) engineServers
        else engineServers.filter { p ->
            p.name.lowercase().contains(q) ||
                p.address.lowercase().contains(q) ||
                p.protocol.lowercase().contains(q) ||
                (p.countryCode?.lowercase()?.contains(q) == true)
        }
    }

    var pingingAll by remember(choice.id) { mutableStateOf(false) }
    var pingProgress by remember(choice.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var pingingSingleId by remember(choice.id) { mutableStateOf<String?>(null) }
    var syncing by remember(choice.id) { mutableStateOf(false) }
    var fxConfigExpanded by rememberSaveable { mutableStateOf(false) }
    val softEtherFilter = rememberSoftEtherFilterState()

    fun pingValidationError(
        forWindscribe: Boolean,
        forGeph: Boolean,
        forWarp: Boolean,
    ): String? = when {
        forWindscribe -> trRuntime(
            "Sign in to Windscribe or import a .conf first for live WireGuard ping",
            "برای پینگ واقعی WireGuard ابتدا وارد حساب Windscribe شوید یا فایل .conf وارد کنید",
            "سجّل الدخول إلى Windscribe أو استورد ملف .conf أولاً لاختبار WireGuard",
            "Inicia sesión en Windscribe o importa un .conf para ping WireGuard",
            "Войдите в Windscribe или импортируйте .conf для пинга WireGuard",
            "请先登录 Windscribe 或导入 .conf 再测试 WireGuard 延迟",
        )
        forGeph -> if (gephActions?.isBinaryAvailable() != true) {
            trRuntime(
                "Geph engine binary is not included in this build",
                "موتور Geph در این بیلد موجود نیست",
                "محرك Geph غير متوفر في هذا الإصدار",
                "El motor Geph no está incluido en esta compilación",
                "Движок Geph отсутствует в этой сборке",
                "此版本未包含 Geph 引擎",
            )
        } else {
            trRuntime(
                "Tap \"Create free account\" first to measure Geph ping",
                "برای اندازه‌گیری پینگ Geph ابتدا «ساخت حساب رایگان» را بزنید",
                "اضغط «إنشاء حساب مجاني» أولاً لقياس بينغ Geph",
                "Toca «Crear cuenta gratis» primero para medir el ping de Geph",
                "Сначала нажмите «Создать бесплатный аккаунт» для пинга Geph",
                "请先点击“创建免费账户”再测量 Geph 延迟",
            )
        }
        forWarp -> trRuntime(
            "Cloudflare WARP core is missing from this build",
            "هسته Cloudflare WARP در این بیلد موجود نیست",
            "نواة Cloudflare WARP غير موجودة في هذا الإصدار",
            "Falta el núcleo de Cloudflare WARP en esta compilación",
            "Ядро Cloudflare WARP отсутствует в этой сборке",
            "此版本缺少 Cloudflare WARP 核心",
        )
        else -> null
    }

    val onSync: (() -> Unit)? = when (choice) {
        EngineChoiceKind.Windscribe -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        if (wsActions != null && WindscribeRuntime.hasUsableAccount()) {
                            wsActions.refreshActiveAccountAndServers()
                                .onSuccess { c ->
                                    platform.toast(
                                        trRuntime(
                                            "$c Windscribe server(s) updated",
                                            "$c سرور Windscribe به‌روزرسانی شد",
                                            "تم تحديث $c من خوادم Windscribe",
                                            "$c servidor(es) de Windscribe actualizado(s)",
                                            "Обновлено серверов Windscribe: $c",
                                            "已更新 $c 个 Windscribe 服务器",
                                        ),
                                    )
                                }
                                .onFailure { err ->
                                    platform.toast(
                                        err.message ?: trRuntime(
                                            "Failed to load servers",
                                            "خطا در دریافت سرورها",
                                            "تعذر جلب الخوادم",
                                            "Error al obtener servidores",
                                            "Ошибка загрузки серверов",
                                            "获取服务器失败",
                                        ),
                                    )
                                }
                        } else if (wsActions != null) {
                            wsActions.syncPublicFreeServers()
                                .onSuccess { c ->
                                    platform.toast(
                                        trRuntime(
                                            "$c free Windscribe server(s) synced; sign in for real connect & ping",
                                            "$c سرور رایگان Windscribe همگام‌سازی شد؛ برای اتصال و پینگ واقعی وارد شوید",
                                            "تمت مزامنة $c خوادم Windscribe مجانية؛ سجّل الدخول للاتصال والبينغ الحقيقي",
                                            "$c servidor(es) gratis de Windscribe sincronizado(s); inicia sesión para conectar",
                                            "Синхронизировано серверов Windscribe: $c; войдите для подключения и пинга",
                                            "已同步 $c 个免费 Windscribe 服务器；登录后可真实连接与测速",
                                        ),
                                    )
                                }
                                .onFailure {
                                    repository.ensureBuiltInWindscribeServers()
                                    platform.toast(
                                        trRuntime(
                                            "Windscribe base list synced",
                                            "فهرست پایه Windscribe همگام شد",
                                            "تمت مزامنة قائمة Windscribe الأساسية",
                                            "Lista base de Windscribe sincronizada",
                                            "Базовый список Windscribe синхронизирован",
                                            "已同步 Windscribe 基础列表",
                                        ),
                                    )
                                }
                        } else {
                            repository.ensureBuiltInWindscribeServers()
                            platform.toast(
                                trRuntime(
                                    "Windscribe base list synced",
                                    "فهرست پایه Windscribe همگام شد",
                                    "تمت مزامنة قائمة Windscribe الأساسية",
                                    "Lista base de Windscribe sincronizada",
                                    "Базовый список Windscribe синхронизирован",
                                    "已同步 Windscribe 基础列表",
                                ),
                            )
                        }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.Geph -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        if (gephActions != null && gephActions.isBinaryAvailable()) {
                            gephActions.syncExits()
                                .onSuccess { c ->
                                    platform.toast(
                                        trRuntime(
                                            "$c Geph exit countries updated",
                                            "$c کشور خروجی Geph به‌روزرسانی شد",
                                            "تم تحديث $c من دول خروج Geph",
                                            "$c países de salida de Geph actualizados",
                                            "Обновлено стран выхода Geph: $c",
                                            "已更新 $c 个 Geph 出口国家",
                                        ),
                                    )
                                }
                                .onFailure { err ->
                                    repository.ensureBuiltInGephServers()
                                    platform.toast(
                                        err.message ?: trRuntime(
                                            "Failed to load Geph exit list",
                                            "خطا در دریافت لیست کشورهای Geph",
                                            "تعذر جلب قائمة دول Geph",
                                            "Error al obtener países de Geph",
                                            "Ошибка загрузки стран Geph",
                                            "获取 Geph 国家列表失败",
                                        ),
                                    )
                                }
                        } else {
                            repository.ensureBuiltInGephServers()
                            platform.toast(
                                trRuntime(
                                    "Automatic Geph profile synced",
                                    "پروفایل خودکار Geph همگام شد",
                                    "تمت مزامنة ملف Geph التلقائي",
                                    "Perfil automático de Geph sincronizado",
                                    "Автопрофиль Geph синхронизирован",
                                    "已同步 Geph 自动配置",
                                ),
                            )
                        }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.Warp -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val c = repository.syncWarpServers(WarpRuntime.settings.value)
                        warpActions?.refreshState()
                        platform.toast(
                            trRuntime(
                                "$c Cloudflare WARP route(s) synced",
                                "$c مسیر Cloudflare WARP همگام‌سازی شد",
                                "تمت مزامنة $c مسارات Cloudflare WARP",
                                "$c ruta(s) de Cloudflare WARP sincronizada(s)",
                                "Синхронизировано маршрутов Cloudflare WARP: $c",
                                "已同步 $c 条 Cloudflare WARP 线路",
                            ),
                        )
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.Firefox -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        repository.updateSubscription(ConfigRepository.DEFAULT_SUB_FIREFOX_VPN)
                            .onSuccess { c ->
                                platform.toast(
                                    trRuntime(
                                        "$c Firefox VPN server(s) synced",
                                        "$c سرور Firefox VPN همگام‌سازی شد",
                                        "تمت مزامنة $c خوادم Firefox VPN",
                                        "$c servidor(es) de Firefox VPN sincronizado(s)",
                                        "Синхронизировано серверов Firefox VPN: $c",
                                        "已同步 $c 个 Firefox VPN 服务器",
                                    ),
                                )
                            }
                            .onFailure {
                                repository.ensureBuiltInNarcissusServers()
                                platform.toast(
                                    trRuntime(
                                        "Firefox VPN server list synced",
                                        "لیست سرورهای Firefox VPN همگام شد",
                                        "تمت مزامنة قائمة خوادم Firefox VPN",
                                        "Lista de servidores de Firefox VPN sincronizada",
                                        "Список серверов Firefox VPN синхронизирован",
                                        "已同步 Firefox VPN 服务器列表",
                                    ),
                                )
                            }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.Urnetwork -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val c = urnActions?.syncServers() ?: 0
                        if (c > 0) {
                            platform.toast(
                                trRuntime(
                                    "$c URnetwork location(s) updated",
                                    "$c کشور URnetwork به‌روزرسانی شد",
                                    "تم تحديث $c مواقع URnetwork",
                                    "$c ubicaciones de URnetwork actualizadas",
                                    "Обновлено локаций URnetwork: $c",
                                    "已更新 $c 个 URnetwork 地区",
                                ),
                            )
                        } else {
                            repository.ensureBuiltInUrnetworkServers()
                            platform.toast(
                                trRuntime(
                                    "URnetwork base list synced",
                                    "فهرست پایه URnetwork همگام شد",
                                    "تمت مزامنة قائمة URnetwork الأساسية",
                                    "Lista base de URnetwork sincronizada",
                                    "Базовый список URnetwork синхронизирован",
                                    "已同步 URnetwork 基础列表",
                                ),
                            )
                        }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.TunnelBear -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val c = repository.syncBuiltInTunnelBearServers()
                        platform.toast(
                            trRuntime(
                                "$c TunnelBear server(s) synced",
                                "$c سرور TunnelBear همگام‌سازی شد",
                                "تمت مزامنة $c خوادم TunnelBear",
                                "$c servidor(es) de TunnelBear sincronizado(s)",
                                "Синхронизировано серверов TunnelBear: $c",
                                "已同步 $c 个 TunnelBear 服务器",
                            ),
                        )
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.Outline -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val action = OutlineRuntime.syncAction
                        if (action != null) {
                            action(true)
                                .onSuccess { res ->
                                    platform.toast(
                                        trRuntime(
                                            "${res.addedCount} new Outline server(s) · total ${res.totalCount}",
                                            "${res.addedCount} سرور جدید Outline · مجموع ${res.totalCount}",
                                            "${res.addedCount} خوادم Outline جديدة · المجموع ${res.totalCount}",
                                            "${res.addedCount} servidor(es) nuevo(s) Outline · total ${res.totalCount}",
                                            "Новых серверов Outline: ${res.addedCount} · всего ${res.totalCount}",
                                            "新增 ${res.addedCount} 个 Outline 服务器 · 共 ${res.totalCount} 个",
                                        ),
                                    )
                                }
                                .onFailure {
                                    repository.ensureBuiltInOutlineServers()
                                    platform.toast(
                                        trRuntime(
                                            "Shadowmere list synced",
                                            "فهرست Shadowmere همگام شد",
                                            "تمت مزامنة قائمة Shadowmere",
                                            "Lista de Shadowmere sincronizada",
                                            "Список Shadowmere синхронизирован",
                                            "已同步 Shadowmere 列表",
                                        ),
                                    )
                                }
                        } else {
                            val c = repository.ensureBuiltInOutlineServers()
                            platform.toast(
                                trRuntime(
                                    "$c Shadowmere server(s) synced",
                                    "$c سرور پایه Shadowmere همگام شد",
                                    "تمت مزامنة $c خوادم Shadowmere",
                                    "$c servidor(es) base Shadowmere sincronizado(s)",
                                    "Синхронизировано базовых серверов Shadowmere: $c",
                                    "已同步 $c 个基础 Shadowmere 服务器",
                                ),
                            )
                        }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        EngineChoiceKind.Argo -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        val action = dev.valid7996.narcicgeteway.domain.argo.ArgoRuntime.refreshSourcesAction
                        if (action != null) {
                            action(null)
                                .onSuccess { msg -> platform.toast(msg) }
                                .onFailure { err ->
                                    repository.ensureBuiltInArgoServers()
                                    platform.toast(
                                        err.message ?: trRuntime(
                                            "Argo base list synced",
                                            "فهرست پایه آرگو همگام شد",
                                            "تمت مزامنة قائمة Argo الأساسية",
                                            "Lista base de Argo sincronizada",
                                            "Базовый список Argo синхронизирован",
                                            "已同步 Argo 基础列表",
                                        ),
                                    )
                                }
                        } else {
                            val c = repository.ensureBuiltInArgoServers()
                            platform.toast(
                                trRuntime(
                                    "$c Argo base server(s) synced",
                                    "$c سرور پایه آرگو همگام شد",
                                    "تمت مزامنة $c خوادم Argo أساسية",
                                    "$c servidor(es) base de Argo sincronizado(s)",
                                    "Синхронизировано базовых серверов Argo: $c",
                                    "已同步 $c 个基础 Argo 服务器",
                                ),
                            )
                        }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        else -> null
    }

    val engineLabel = choice.localizedTitle()
    val detailServersTitle = tr(
        "$engineLabel servers",
        "سرورهای $engineLabel",
        "خوادم $engineLabel",
        "Servidores de $engineLabel",
        "Серверы $engineLabel",
        "$engineLabel 服务器",
    )
    val argoManualSectionTitle = if (choice == EngineChoiceKind.Argo) {
        tr(
            "My Manual Bridges & Falcons",
            "پل‌ها و فالکن‌های شخصی من",
            "جسوري وفالكون المضافة يدويًا",
            "Mis puentes y falcons manuales",
            "Мои ручные мосты и Falcon",
            "我的手动网桥与 Falcon",
        )
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        BlackdeySubPageHeader(
            title = engineLabel,
            subtitle = choice.subtitle(rtl),
            palette = palette,
            motion = motion,
            rtl = rtl,
            ltrTitle = true,
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "engine-controls-${choice.id}") {
                CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (choice) {
                        EngineChoiceKind.Windscribe -> WindscribeManagementPanel(
                            cardColor = cardColor,
                            repository = repository,
                            showConnectionOptionsExpanded = false,
                        )
                        EngineChoiceKind.Geph -> GephManagementPanel(
                            cardColor = cardColor,
                            repository = repository,
                            showAdvancedExpanded = false,
                        )
                        EngineChoiceKind.Warp -> WarpManagementPanel(
                            cardColor = cardColor,
                            showAdvancedExpanded = false,
                        )
                        EngineChoiceKind.Firefox -> {
                            if (fxActions == null) {
                                NarcissusBannerBox(
                                    text = tr(
                                        "Firefox VPN (Narcissus) management is unavailable in this mode.",
                                        "بخش مدیریت Firefox VPN (Narcissus) در این حالت در دسترس نیست.",
                                        "إدارة Firefox VPN (Narcissus) غير متوفرة في هذا الوضع.",
                                        "La gestión de Firefox VPN (Narcissus) no está disponible en este modo.",
                                        "Управление Firefox VPN (Narcissus) недоступно в этом режиме.",
                                        "当前模式下 Firefox VPN (Narcissus) 管理不可用。",
                                    ),
                                    color = NARCISSUS_ACCENT,
                                )
                            } else {
                                val fxState = rememberNarcissusManagementState(actions = fxActions)
                                NarcissusStatusBanners(state = fxState, showIntroBanner = false)
                                NarcissusAccountsAndSignInSection(
                                    state = fxState,
                                    accounts = fxAccounts,
                                    cardColor = cardColor,
                                    showRefreshHeader = true,
                                )
                                Surface(
                                    color = cardColor,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .tactilePressClick(motion = motion, onClick = { fxConfigExpanded = !fxConfigExpanded }),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = tr(
                                                    "Firefox VPN Core & Relay Settings",
                                                    "تنظیمات هسته و رله Firefox VPN",
                                                    "إعدادات نواة وتمرير Firefox VPN",
                                                    "Ajustes de núcleo y relé de Firefox VPN",
                                                    "Настройки ядра и реле Firefox VPN",
                                                    "Firefox VPN 核心与中继设置",
                                                ),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = if (fxConfigExpanded) {
                                                    tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "收起")
                                                } else {
                                                    tr("Configure", "تنظیم", "ضبط", "Ajustar", "Настроить", "配置")
                                                },
                                                color = NARCISSUS_ACCENT,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                        if (fxConfigExpanded) {
                                            HorizontalDivider()
                                            NarcissusCoreSettingsSection(
                                                state = fxState,
                                                cardColor = cardColor,
                                                includeAdvanced = true,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        EngineChoiceKind.Urnetwork -> UrnetworkManagementPanel(
                            cardColor = cardColor,
                            showExpandedConfig = false,
                        )
                        EngineChoiceKind.TunnelBear -> TunnelBearManagementContent(
                            cardColor = cardColor,
                            repository = repository,
                            showConnectionOptionsExpanded = false,
                        )
                        EngineChoiceKind.Outline -> OutlineManagementPanel(
                            repository = repository,
                            cardColor = cardColor,
                            palette = palette,
                            onActivateProfile = { onServerActivated() },
                        )
                        EngineChoiceKind.Proton -> ProtonManagementPanel(
                            repository = repository,
                            cardColor = cardColor,
                            palette = palette,
                        )
                        EngineChoiceKind.Argo -> dev.valid7996.narcicgeteway.ui.argo.ArgoManagementPanel(
                            repository = repository,
                            cardColor = cardColor,
                            palette = palette,
                            onActivateProfile = { vp ->
                                repository.setActive(vp.id)
                                onServerActivated()
                            },
                        )
                        EngineChoiceKind.GoleNarges -> {
                            val coreAvailable by dev.valid7996.narcicgeteway.domain.golenarges
                                .GoleNargesRuntime.coreAvailable.collectAsStateWithLifecycle()
                            Surface(
                                color = palette.cardSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = tr(
                                            "Opera's free proxy, no account needed",
                                            "پروکسی رایگان اپرا، بدون نیاز به حساب",
                                            "بروكسي Opera المجاني، دون حساب",
                                            "El proxy gratuito de Opera, sin cuenta",
                                            "Бесплатный прокси Opera, без аккаунта",
                                            "Opera 免费代理，无需账户",
                                        ),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary,
                                    )
                                    Text(
                                        text = if (coreAvailable) {
                                            tr(
                                                "Pick a region below: Europe, Americas, Asia or Auto.",
                                                "از لیست زیر منطقه را انتخاب کنید: اروپا، آمریکا، آسیا یا خودکار.",
                                                "اختر منطقة من القائمة أدناه: أوروبا أو الأمريكتان أو آسيا أو تلقائي.",
                                                "Elige una región abajo: Europa, América, Asia o Auto.",
                                                "Выберите регион ниже: Европа, Америка, Азия или Авто.",
                                                "在下方选择区域：欧洲、美洲、亚洲或自动。",
                                            )
                                        } else {
                                            tr(
                                                "The Daffodil core (Opera proxy) is not bundled in this build.",
                                                "هسته دافودیل (پروکسی اپرا) در این نسخه موجود نیست.",
                                                "نواة Daffodil (بروكسي Opera) غير مضمنة في هذا الإصدار.",
                                                "El núcleo de Daffodil (proxy de Opera) no está incluido en esta compilación.",
                                                "Ядро Daffodil (прокси Opera) не входит в эту сборку.",
                                                "此版本未内置 Daffodil（Opera 代理）核心。",
                                            )
                                        },
                                        fontSize = 12.5.sp,
                                        color = if (coreAvailable) palette.textSecondary else palette.warning,
                                    )
                                }
                            }
                        }
                        EngineChoiceKind.Xray, EngineChoiceKind.Psiphon, EngineChoiceKind.Lantern -> {
                            Surface(
                                color = palette.cardSurface,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = when (choice) {
                                                EngineChoiceKind.Xray -> tr(
                                                    "Xray configs & subscriptions",
                                                    "کانفیگ‌ها و اشتراک‌های Xray",
                                                    "إعدادات واشتراكات Xray",
                                                    "Configs y suscripciones Xray",
                                                    "Конфиги и подписки Xray",
                                                    "Xray 配置与订阅",
                                                )
                                                EngineChoiceKind.Lantern -> tr(
                                                    "Automatic Lantern tunnel",
                                                    "تونل خودکار Lantern",
                                                    "نفق Lantern التلقائي",
                                                    "Túnel automático de Lantern",
                                                    "Автоматический туннель Lantern",
                                                    "Lantern 自动隧道",
                                                )
                                                else -> tr(
                                                    "Automatic Psiphon tunnel",
                                                    "تونل خودکار Psiphon",
                                                    "نفق Psiphon التلقائي",
                                                    "Túnel automático de Psiphon",
                                                    "Автоматический туннель Psiphon",
                                                    "Psiphon 自动隧道",
                                                )
                                            },
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary,
                                        )
                                        Text(
                                            text = when (choice) {
                                                EngineChoiceKind.Xray -> tr(
                                                    "Ping or pick any Xray server below.",
                                                    "از لیست زیر می‌توانید سرور Xray را پینگ بگیرید یا مستقیماً فعال کنید.",
                                                    "يمكنك فحص بينغ أي خادم Xray أو تفعيله مباشرة من القائمة أدناه.",
                                                    "Haz ping o selecciona cualquier servidor Xray abajo.",
                                                    "Проверьте пинг или выберите сервер Xray ниже.",
                                                    "可从下方测速并直接选择任意 Xray 服务器。",
                                                )
                                                EngineChoiceKind.Lantern -> tr(
                                                    "Ready out of the box on the official Lantern network (free).",
                                                    "بدون نیاز به کانفیگ، روی شبکه رسمی Lantern (رایگان) آماده است.",
                                                    "جاهز للاستخدام على شبكة Lantern الرسمية (مجانية) دون إعدادات.",
                                                    "Listo para usar en la red oficial de Lantern (gratis).",
                                                    "Готов к работе в официальной сети Lantern (бесплатно).",
                                                    "无需配置即可使用 Lantern 官方网络（免费）。",
                                                )
                                                else -> tr(
                                                    "Ready out of the box without configs.",
                                                    "بدون نیاز به کانفیگ؛ تنظیمات پیشرفته‌ی Psiphon از کارت زیر قابل انتخاب است.",
                                                    "جاهز للاستخدام دون إعدادات مسبقة.",
                                                    "Listo para usar sin configuraciones.",
                                                    "Готов к работе без конфигов.",
                                                    "无需配置即可使用。",
                                                )
                                            },
                                            fontSize = 12.5.sp,
                                            color = palette.textSecondary,
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    OutlinedButton(onClick = onActivateEngine) {
                                        Text(tr("Select", "فعال‌سازی", "تفعيل", "Seleccionar", "Выбрать", "选择"))
                                    }
                                }
                            }
                        }
                        EngineChoiceKind.NarcicTg -> NarcicTgManagementPanel(
                            repository = repository,
                            palette = palette,
                            cardColor = cardColor,
                        )
                        EngineChoiceKind.Tor -> {
                            val torSettings by dev.valid7996.narcicgeteway.domain.tor.TorRuntime.settings
                                .collectAsStateWithLifecycle()
                            dev.valid7996.narcicgeteway.ui.tor.TorSettingsPanel(
                                torSettings = torSettings,
                                onUpdateTor = dev.valid7996.narcicgeteway.domain.tor.TorRuntime::updateSettings,
                                palette = palette,
                                accent = accent,
                            )
                        }
                        EngineChoiceKind.SoftEther -> SoftEtherManagementPanel(
                            repository = repository,
                            filterState = softEtherFilter,
                            cardColor = cardColor,
                            palette = palette,
                            onToast = onToast,
                        )
                    }
                }
                }
            }

            if (choice == EngineChoiceKind.SoftEther) {
                softEtherServerItems(
                    sectionTitle = detailServersTitle,
                    palette = palette,
                    repository = repository,
                    profiles = profiles,
                    activeId = activeId,
                    filterState = softEtherFilter,
                    onSelectProfile = { vp ->
                        repository.setActive(vp.id)
                        onServerActivated()
                    },
                    onToast = onToast,
                )
            } else {
            engineServerListItems(
                sectionTitle = detailServersTitle,
                accent = accent,
                palette = palette,
                servers = filteredServers,
                activeId = activeId,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                pingingAll = pingingAll,
                pingProgress = pingProgress,
                syncing = syncing,
                pingingServerId = pingingSingleId,
                onPingAll = {
                    val blockMsg = pingValidationError(
                        forWindscribe = choice == EngineChoiceKind.Windscribe &&
                            !wsHasUsable &&
                            filteredServers.none { it.windscribeSettings()?.hasInlineWireGuard() == true },
                        forGeph = choice == EngineChoiceKind.Geph &&
                            (gephActions?.isBinaryAvailable() != true || !gephHasAccount),
                        forWarp = choice == EngineChoiceKind.Warp &&
                            warpActions?.isBinaryAvailable() != true,
                    )
                    if (blockMsg != null) {
                        onToast(blockMsg); platform.toast(blockMsg)
                    } else if (!pingingAll && filteredServers.isNotEmpty()) {
                        val targets = when (choice) {
                            EngineChoiceKind.Geph -> filteredServers.filter { it.gephSettings()?.isAuto != true }.take(8)
                                .ifEmpty { filteredServers.take(8) }
                            EngineChoiceKind.Warp -> filteredServers.take(4)
                            // Lantern locations carry the core's own probe
                            // RTT (synced from selection_history), so they
                            // already show a real ping; ping-all additionally
                            // measures the active entry through the tunnel.
                            // Never overwrite a probe ping with the
                            // "needs connection" placeholder.
                            EngineChoiceKind.Lantern -> {
                                filteredServers.filter {
                                    it.id != activeId &&
                                        (it.lastPingMs == null || it.lastPingMs <= 0)
                                }.forEach {
                                    repository.setPing(
                                        it.id,
                                        PingService.NEEDS_CONNECTION_PING,
                                        it.countryCode,
                                        persist = false,
                                    )
                                }
                                filteredServers.filter { it.id == activeId }
                            }
                            else -> filteredServers
                        }
                        pingingAll = true
                        pingProgress = 0 to targets.size
                        scope.launch(Dispatchers.Default) {
                            try {
                                PingService.measureAll(
                                    profiles = targets,
                                    useRealDelay = true,
                                    concurrency = 8,
                                    chainConfig = repository::chainProbeConfig,
                                    detectCountry = false,
                                    onProgress = { done, total -> pingProgress = done to total },
                                ) { id, ms, cc ->
                                    repository.setPing(id, ms ?: PingService.FAILED_PING, cc, persist = false)
                                }
                                repository.flushProfiles()
                            } finally {
                                pingingAll = false
                                pingProgress = null
                            }
                        }
                    }
                },
                onSync = onSync,
                onPingSingle = { profile ->
                    val ws = profile.windscribeSettings()
                    val gp = profile.gephSettings()
                    val wp = profile.warpSettings()
                    val blockMsg = pingValidationError(
                        forWindscribe = ws != null && !ws.hasInlineWireGuard() && !WindscribeRuntime.hasUsableAccount(),
                        forGeph = gp != null && (gephActions?.isBinaryAvailable() != true || !gephHasAccount),
                        forWarp = wp != null && warpActions?.isBinaryAvailable() != true,
                    )
                    if (blockMsg != null) {
                        onToast(blockMsg); platform.toast(blockMsg)
                    } else if (profile.isLantern && profile.id != activeId) {
                        // A non-active location's ping is the core's own
                        // probe RTT, refreshed while Lantern is connected;
                        // measuring through the tunnel here would store the
                        // active location's ping on this row.
                        if (profile.lastPingMs == null || profile.lastPingMs <= 0) {
                            repository.setPing(
                                profile.id,
                                PingService.NEEDS_CONNECTION_PING,
                                profile.countryCode,
                                persist = true,
                            )
                        }
                        val msg = if ((profile.lastPingMs ?: 0) > 0) {
                            trRuntime(
                                "Ping measured by the Lantern core probe",
                                "پینگ اندازه‌گرفته‌شده توسط پروب هسته لنترنت",
                                "بينغ مقاس بواسطة فحص نواة Lantern",
                                "Ping medido por la sonda del núcleo Lantern",
                                "Пинг измерен пробой ядра Lantern",
                                "由 Lantern 核心探测测量的延迟",
                            )
                        } else {
                            trRuntime(
                                "Connect to Lantern first; location pings come from the core probe",
                                "اول به لنترنت وصل شو؛ پینگ لوکیشن‌ها از پروب هسته میاد",
                                "اتصل بـ Lantern أولاً؛ بينغ المواقع يأتي من فحص النواة",
                                "Conéctate primero a Lantern; los pings vienen de la sonda del núcleo",
                                "Сначала подключитесь к Lantern; пинги даёт проба ядра",
                                "先连接 Lantern；位置延迟来自核心探测",
                            )
                        }
                        onToast(msg); platform.toast(msg)
                    } else if (pingingSingleId == null) {
                        pingingSingleId = profile.id
                        scope.launch(Dispatchers.Default) {
                            try {
                                val ms = PingService.realDelay(profile, chainConfig = repository::chainProbeConfig)
                                val msInt = when {
                                    ms > 0L -> ms.toInt()
                                    ms == PingService.NEEDS_CONNECTION_PING.toLong() ->
                                        PingService.NEEDS_CONNECTION_PING
                                    else -> PingService.FAILED_PING
                                }
                                repository.setPing(profile.id, msInt, profile.countryCode, persist = true)
                            } finally {
                                pingingSingleId = null
                            }
                        }
                    }
                },
                onSelectServer = { profile ->
                    profile.urNetworkSettings()?.let { urn ->
                        if (urn.isBest) {
                            urnActions?.setLocation(null)
                        } else {
                            val cc = urn.countryCode.lowercase()
                            val locId = runCatching {
                                urn.locationJson.substringAfter("\"country_location_id\":\"").substringBefore('"')
                            }.getOrNull().orEmpty()
                            if (locId.isNotBlank()) {
                                urnActions?.setLocation(
                                    UrnetworkLocationUi(
                                        id = locId,
                                        code = cc,
                                        name = urn.countryName.ifBlank { profile.name },
                                        providers = 0,
                                    ),
                                )
                            }
                        }
                    }
                    repository.setActive(profile.id)
                    onServerActivated()
                },
                onDeleteServer = { profile ->
                    repository.remove(profile.id)
                },
                manualSectionTitle = argoManualSectionTitle,
                isManualItem = if (choice == EngineChoiceKind.Argo) {
                    { it.argoSettings()?.userAdded == true }
                } else {
                    null
                },
            )
            }
        }
    }
}


/**
 * Narcic TG detail panel: Start/Stop (same toggle path as the Home
 * connect button), uplink choice, Worker host, live gateway state and
 * the tg:// links for Telegram (actual bound port + persistent secret).
 */
@androidx.compose.runtime.Composable
private fun NarcicTgManagementPanel(
    repository: ConfigRepository,
    palette: NaturalPalette,
    cardColor: Color,
) {
    val platform = LocalPlatform.current
    var tgState by androidx.compose.runtime.remember {
        dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.configure(repository.keyValueStore)
        androidx.compose.runtime.mutableStateOf(dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.state())
    }
    var workerText by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(tgState.workerHost) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(2000)
            tgState = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.state()
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().blackdeyCard(palette).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = tr(
                "Telegram gateway: press Start here (or connect from Home), then open its link in Telegram. Telegram only, no account.",
                "دروازه تلگرام: همین‌جا «شروع» را بزن (یا از صفحه اصلی وصل شو)، بعد لینکش رو در تلگرام باز کن. فقط تلگرام، بدون حساب.",
                "بوابة تيليجرام: اضغط «ابدأ» هنا (أو اتصل من الرئيسية)، ثم افتح رابطه في تيليجرام.",
                "Puerta de Telegram: pulsa Iniciar aquí (o conecta desde Inicio) y abre su enlace en Telegram.",
                "Шлюз Telegram: нажмите «Старт» здесь (или подключитесь с главного экрана) и откройте ссылку в Telegram.",
                "Telegram 网关：在此点击“启动”（或从主页连接），然后在 Telegram 中打开链接。",
            ),
            fontSize = 13.sp, color = palette.textSecondary,
        )
        // Explicit Start/Stop in the panel, same start path as Home:
        // activate a Narcic TG server entry, then run the Home toggle.
        val vpnStatus by VpnManager.status.collectAsStateWithLifecycle()
        val otherActive = (vpnStatus.state.isActive || vpnStatus.state.isTransitioning) &&
            vpnStatus.engineKind != VpnManager.KIND_NARCIC_TG && !tgState.running
        val tgActive = !otherActive &&
            (vpnStatus.state.isActive || vpnStatus.state.isTransitioning)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                if (otherActive) {
                    platform.toast(
                        tr(
                            "Disconnect the current engine first",
                            "اول موتور فعلی را قطع کن",
                            "افصل المحرك الحالي أولاً",
                            "Desconecta primero el motor actual",
                            "Сначала отключите текущий движок",
                            "请先断开当前引擎",
                        ),
                    )
                    return@Button
                }
                if (!tgActive) {
                    val tgProfiles = profilesForChoice(EngineChoiceKind.NarcicTg, repository.profiles.value)
                    val target = tgProfiles.firstOrNull { it.id == repository.activeId.value }
                        ?: tgProfiles.firstOrNull()
                    if (target != null) repository.setActive(target.id)
                }
                dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgRuntime.toggleAction?.invoke()
                    ?: platform.toast(
                        tr(
                            "Connect from Home",
                            "از صفحه اصلی وصل شو",
                            "اتصل من الرئيسية",
                            "Conecta desde Inicio",
                            "Подключитесь с главного экрана",
                            "从主页连接",
                        ),
                    )
            }) {
                Text(
                    if (tgActive || tgState.running)
                        tr("Stop Narcic TG", "توقف Narcic TG", "إيقاف Narcic TG", "Detener Narcic TG", "Остановить Narcic TG", "停止 Narcic TG")
                    else
                        tr("Start Narcic TG", "شروع Narcic TG", "بدء Narcic TG", "Iniciar Narcic TG", "Запустить Narcic TG", "启动 Narcic TG"),
                )
            }
            Text(
                text = when {
                    tgState.running -> tr("Running", "در حال اجرا", "يعمل", "En ejecución", "Работает", "运行中")
                    tgActive -> tr("Starting…", "در حال شروع…", "جارٍ البدء…", "Iniciando…", "Запуск…", "启动中…")
                    else -> tr("Stopped", "خاموش", "متوقف", "Detenido", "Остановлен", "已停止")
                },
                fontSize = 13.sp,
                color = if (tgState.running) palette.accent else palette.textTertiary,
            )
        }
        Text(
            text = if (tgState.running)
                "MTProto 127.0.0.1:${tgState.mtprotoPort} · SOCKS5 127.0.0.1:${tgState.socksPort}" +
                    " · DC${tgState.lastDc ?: "-"} · ${tgState.lastRoute}" +
                    " · pool ${tgState.poolWarm}" +
                    (tgState.pingMs?.let { " · $it ms" } ?: "")
            else tr("Stopped — press Start above", "خاموش — «شروع» بالا را بزن", "متوقف — اضغط «ابدأ» بالأعلى", "Detenido — pulsa Iniciar arriba", "Остановлен — нажмите «Старт» выше", "已停止 — 点击上方“启动”"),
            fontSize = 13.sp, color = if (tgState.running) palette.accent else palette.textTertiary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgUplink.entries.forEach { mode ->
                OutlinedButton(onClick = {
                    tgState = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.setUplink(mode)
                    // Persist the choice on the seeded server entries.
                    profilesForChoice(EngineChoiceKind.NarcicTg, repository.profiles.value).forEach { vp ->
                        vp.narcicTgSettings()?.let { st ->
                            repository.update(
                                vp.copy(
                                    source = dev.valid7996.narcicgeteway.domain.config.ProfileSource.NarcicTg(
                                        st.copy(uplink = mode.name, workerHost = workerText.trim()),
                                    ),
                                ),
                            )
                        }
                    }
                }) {
                    Text(text = (if (tgState.uplink == mode) "● " else "") + mode.name, fontSize = 12.sp)
                }
            }
        }
        OutlinedTextField(
            value = workerText,
            onValueChange = { workerText = it },
            label = { Text("Cloudflare Worker host") },
            placeholder = { Text("my-proxy.workers.dev") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                tgState = dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg.setWorkerHost(workerText)
                profilesForChoice(EngineChoiceKind.NarcicTg, repository.profiles.value).forEach { vp ->
                    vp.narcicTgSettings()?.let { st ->
                        repository.update(
                            vp.copy(
                                source = dev.valid7996.narcicgeteway.domain.config.ProfileSource.NarcicTg(
                                    st.copy(workerHost = workerText.trim()),
                                ),
                            ),
                        )
                    }
                }
            }) { Text(tr("Save", "ذخیره", "حفظ", "Guardar", "Сохранить", "保存")) }
            OutlinedButton(onClick = { platform.openUri(tgState.fakeTlsLink) }) { Text("FakeTLS ee") }
            OutlinedButton(onClick = {
                platform.copyToClipboard(tgState.link); platform.toast("tg://proxy dd")
            }) { Text("dd") }
            OutlinedButton(onClick = {
                platform.copyToClipboard(tgState.socksLink); platform.toast("tg://socks")
            }) { Text("SOCKS5") }
        }
        tgState.log.takeLast(5).forEach { line ->
            Text(text = line, fontSize = 11.sp, color = palette.textTertiary)
        }
    }
}
