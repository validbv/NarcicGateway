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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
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

enum class BuiltInEngineKind(
    val title: String,
    val subtitle: String,
    val accent: Color,
) {
    Windscribe("Windscribe", "WireGuard · Iran Junk · .conf", WINDSCRIBE_ACCENT),
    Geph("Geph", "رایگان · بدون ایمیل · ضد فیلتر", GEPH_ACCENT),
    Warp("Cloudflare WARP", "MASQUE · HTTP/2 · H3 · WoW", WARP_ACCENT),
    Firefox("Firefox VPN", "HTTP/3 · Fastly MASQUE", NARCISSUS_ACCENT),
    Urnetwork("URnetwork", "۳۰ گیگ روزانه رایگان", URNETWORK_ACCENT),
    TunnelBear("TunnelBear", "OpenVPN TCP 7011 Split", TUNNELBEAR_ACCENT),
    Outline("Outline", "Shadowmere · ss:// · WARP", OUTLINE_ACCENT),
    Proton("Proton VPN", "Stealth TLS 443 · WireGuard", PROTON_ACCENT),
    Argo("Argo VPN", "Bridges · Falcons · Clean IP", dev.valid7996.narcicgeteway.ui.argo.ARGO_ACCENT),
}

fun engineKindForProfile(profile: VpnProfile?): BuiltInEngineKind? = when {
    profile == null -> null
    profile.isWindscribe || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE -> BuiltInEngineKind.Windscribe
    profile.isGeph || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH -> BuiltInEngineKind.Geph
    profile.isWarp || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP -> BuiltInEngineKind.Warp
    profile.isNarcissus || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN -> BuiltInEngineKind.Firefox
    profile.isUrnetwork || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW -> BuiltInEngineKind.Urnetwork
    profile.isTunnelBear || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR -> BuiltInEngineKind.TunnelBear
    profile.isOutline || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_OUTLINE -> BuiltInEngineKind.Outline
    profile.isProton || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_PROTON -> BuiltInEngineKind.Proton
    profile.isArgo || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_ARGO -> BuiltInEngineKind.Argo
    else -> null
}

private fun EngineChoiceKind.icon(): ImageVector = when (this) {
    EngineChoiceKind.Xray -> EngineIcons.FlightTakeoff
    EngineChoiceKind.Warp -> EngineIcons.WbSunny
    EngineChoiceKind.Firefox -> EngineIcons.Pets
    EngineChoiceKind.Psiphon -> EngineIcons.Cloud
    EngineChoiceKind.Geph -> EngineIcons.Hub
    EngineChoiceKind.Tor -> EngineIcons.Layers
    EngineChoiceKind.Windscribe -> EngineIcons.VpnKey
    EngineChoiceKind.Urnetwork -> EngineIcons.PublicGlobe
    EngineChoiceKind.TunnelBear -> EngineIcons.Shield
    EngineChoiceKind.Outline -> EngineIcons.Layers
    EngineChoiceKind.Proton -> EngineIcons.VpnKey
    EngineChoiceKind.Argo -> EngineIcons.Shield
}

private fun EngineChoiceKind.accentFor(palette: NaturalPalette): Color = when (this) {
    EngineChoiceKind.Warp -> WARP_ACCENT
    EngineChoiceKind.Windscribe -> WINDSCRIBE_ACCENT
    EngineChoiceKind.Geph -> GEPH_ACCENT
    EngineChoiceKind.Firefox -> NARCISSUS_ACCENT
    EngineChoiceKind.Urnetwork -> URNETWORK_ACCENT
    EngineChoiceKind.TunnelBear -> TUNNELBEAR_ACCENT
    EngineChoiceKind.Outline -> OUTLINE_ACCENT
    EngineChoiceKind.Proton -> PROTON_ACCENT
    EngineChoiceKind.Argo -> dev.valid7996.narcicgeteway.ui.argo.ARGO_ACCENT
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
    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(2_400L)
            toastMessage = null
        }
    }

    var showIpScanner by rememberSaveable { mutableStateOf(false) }
    var showTgProxySheet by rememberSaveable { mutableStateOf(false) }
    var testingAllEngines by remember { mutableStateOf(false) }

    fun openSubPage(key: String?) {
        toastMessage = null
        subPageKey = key
    }

    BackHandler(enabled = currentSubPage != null) {
        openSubPage(null)
    }

    fun showDisconnectedGuardToast() {
        toastMessage = if (rtl) "برای تغییر موتور، اول اتصال را قطع کنید" else "Disconnect first before switching engines"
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
        if (chosen == null && choice == EngineChoiceKind.Xray) {
            toastMessage = if (rtl) {
                "ابتدا در بخش سرورها یک کانفیگ یا اشتراک Xray اضافه کنید"
            } else {
                "Add an Xray config or subscription in Servers first"
            }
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
                    .ifEmpty { EngineChoiceKind.entries }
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
                    toastMessage = if (rtl) "موتور آماده‌ای برای تست پیدا نشد" else "No ready engine targets found"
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
                        toastMessage = if (rtl) {
                            "سریع‌ترین مسیر انتخاب شد: ${kind?.title ?: winner.name} (${bestMs} ms)"
                        } else {
                            "Fastest route selected: ${kind?.title ?: winner.name} (${bestMs} ms)"
                        }
                    } else {
                        toastMessage = if (rtl) "پاسخ سالم از موتورهای آماده دریافت نشد" else "No reachable engine responded"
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
                                    title = if (rtl) "موتورها" else "Engines",
                                    palette = palette,
                                )
                                Text(
                                    text = if (rtl) {
                                        "موتور، راهی است که نارسیس گت‌وی از فیلتر عبور می‌کند. اگر مطمئن نیستید Auto را نگه دارید."
                                    } else {
                                        "An engine is how Narcic Getway bypasses filtering. Keep Auto if you're unsure."
                                    },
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
                                title = if (rtl) "انتخاب دستی" else "Manual selection",
                                palette = palette,
                            )
                        }

                        item(key = "list", contentType = "list") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .blackdeyCard(palette),
                            ) {
                                EngineChoiceKind.entries.forEachIndexed { index, choice ->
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
                                    )
                                }
                            }
                        }

                        item(key = "tools-h", contentType = "header") {
                            EngineSectionTitle(
                                title = if (rtl) "هوشمندی و ابزارها" else "Tools & intelligence",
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
                                    title = if (rtl) "اسکنر آی‌پی تمیز" else "Clean IP scanner",
                                    subtitle = if (rtl) {
                                        "آی‌پی‌های سالم کلودفلر روی همین شبکه، برای کانفیگ‌های CDN"
                                    } else {
                                        "Healthy Cloudflare IPs on this network for CDN configs"
                                    },
                                    palette = palette,
                                    motion = motion,
                                    onClick = { showIpScanner = true },
                                )
                                EngineRowDivider(palette = palette, inset = 64.dp)
                                BlackdeyToolRow(
                                    icon = EngineIcons.SpeedGauge,
                                    title = if (rtl) "تست پینگ موتورهای آماده" else "Benchmark ready engines",
                                    subtitle = if (rtl) {
                                        "تست واقعی مسیرهای فعال و انتخاب کم‌تاخیرترین موتور"
                                    } else {
                                        "Live probe ready routes and switch to the lowest latency engine"
                                    },
                                    palette = palette,
                                    motion = motion,
                                    busy = testingAllEngines,
                                    onClick = ::onMeasureFastestAndSelect,
                                )
                                EngineRowDivider(palette = palette, inset = 64.dp)
                                BlackdeyToolRow(
                                    icon = EngineIcons.Cloud,
                                    title = if (rtl) "ساخت پروکسی تلگرام روی کلادفلر" else "Build Telegram Proxy on Cloudflare",
                                    subtitle = if (rtl) {
                                        "ساخت و تست واقعی پروکسی WEB تلگرام با Workers / Pages و دامنه اختصاصی"
                                    } else {
                                        "Deploy & verify personal Telegram WEB proxy on Workers / Pages"
                                    },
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
            title = if (rtl) "تنظیمات Auto" else "Auto settings",
            subtitle = if (rtl) "ترتیب امتحان موتورها و انتخاب بهترین مسیر" else "Engine priority order and auto selection behavior",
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
                                text = if (rtl) "Auto روشن باشد" else "Keep Auto enabled",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = if (rtl) {
                                    "بهترین موتور آماده بر اساس ترتیب زیر انتخاب می‌شود"
                                } else {
                                    "Automatically selects the best ready engine following this priority list"
                                },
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
                    title = if (rtl) "ترتیب امتحان" else "Priority order",
                    footer = if (rtl) {
                        "موتورهای خاموش در Auto امتحان نمی‌شوند. با فلش‌ها ترتیب را عوض کنید."
                    } else {
                        "Disabled engines are skipped by Auto. Use the arrows to reorder."
                    },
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
                    title = if (rtl) "گزینه‌ها" else "Options",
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
                                text = if (rtl) "ترجیح سریع‌ترین پینگ اندازه‌گیری‌شده" else "Prefer lowest measured ping",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                            )
                            Text(
                                text = if (rtl) {
                                    "در صورت وجود نتایج پینگ واقعی، کم‌تاخیرترین موتور اول انتخاب می‌شود"
                                } else {
                                    "Uses measured RTT scores across ready engines before falling back to list order"
                                },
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
                        title = if (rtl) "تست پینگ و انتخاب بهترین موتور" else "Benchmark and pick best engine",
                        subtitle = if (rtl) {
                            "تست زنده روی موتورهای روشن لیست و فعال‌سازی سریع‌ترین مسیر"
                        } else {
                            "Probes enabled engines right now and activates the fastest route"
                        },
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
                    contentDescription = "Move up",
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
                    contentDescription = "Move down",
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
            text = choice.title,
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

    val onSync: (() -> Unit)? = when (choice) {
        EngineChoiceKind.Windscribe -> ({
            if (!syncing) {
                syncing = true
                scope.launch(Dispatchers.IO) {
                    try {
                        if (wsActions != null && WindscribeRuntime.hasUsableAccount()) {
                            wsActions.refreshActiveAccountAndServers()
                                .onSuccess { c -> platform.toast("$c سرور Windscribe به‌روزرسانی شد") }
                                .onFailure { err -> platform.toast(err.message ?: "خطا در دریافت سرورها") }
                        } else if (wsActions != null) {
                            wsActions.syncPublicFreeServers()
                                .onSuccess { c -> platform.toast("$c سرور رایگان Windscribe همگام‌سازی شد؛ برای اتصال و پینگ واقعی وارد شوید") }
                                .onFailure {
                                    repository.ensureBuiltInWindscribeServers()
                                    platform.toast("فهرست پایه Windscribe همگام شد")
                                }
                        } else {
                            repository.ensureBuiltInWindscribeServers()
                            platform.toast("فهرست پایه Windscribe همگام شد")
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
                                .onSuccess { c -> platform.toast("$c کشور خروجی Geph به‌روزرسانی شد") }
                                .onFailure { err ->
                                    repository.ensureBuiltInGephServers()
                                    platform.toast(err.message ?: "خطا در دریافت لیست کشورهای Geph")
                                }
                        } else {
                            repository.ensureBuiltInGephServers()
                            platform.toast("پروفایل خودکار Geph همگام شد")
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
                        platform.toast("$c مسیر Cloudflare WARP همگام‌سازی شد")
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
                            .onSuccess { c -> platform.toast("$c سرور Firefox VPN همگام‌سازی شد") }
                            .onFailure {
                                repository.ensureBuiltInNarcissusServers()
                                platform.toast("لیست سرورهای Firefox VPN همگام شد")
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
                        if (c > 0) platform.toast("$c کشور URnetwork به‌روزرسانی شد")
                        else {
                            repository.ensureBuiltInUrnetworkServers()
                            platform.toast("فهرست پایه URnetwork همگام شد")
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
                        platform.toast("$c سرور TunnelBear همگام‌سازی شد")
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
                                    platform.toast("${res.addedCount} سرور جدید Outline · مجموع ${res.totalCount}")
                                }
                                .onFailure {
                                    repository.ensureBuiltInOutlineServers()
                                    platform.toast("فهرست Shadowmere همگام شد")
                                }
                        } else {
                            val c = repository.ensureBuiltInOutlineServers()
                            platform.toast("$c سرور پایه Shadowmere همگام شد")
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
                                    platform.toast(err.message ?: "فهرست پایه آرگو همگام شد")
                                }
                        } else {
                            val c = repository.ensureBuiltInArgoServers()
                            platform.toast("$c سرور پایه آرگو همگام شد")
                        }
                    } finally {
                        syncing = false
                    }
                }
            }
        })
        else -> null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas)
            .padding(top = contentPadding.calculateTopPadding()),
    ) {
        BlackdeySubPageHeader(
            title = choice.title,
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
                                    text = "بخش مدیریت Firefox VPN (Narcissus) در این حالت در دسترس نیست.",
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
                                                text = "تنظیمات هسته و رله Firefox VPN",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = if (fxConfigExpanded) "بستن" else "تنظیم",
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
                        EngineChoiceKind.Xray, EngineChoiceKind.Psiphon -> {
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
                                            text = if (choice == EngineChoiceKind.Xray) {
                                                if (rtl) "کانفیگ‌ها و اشتراک‌های Xray" else "Xray configs & subscriptions"
                                            } else {
                                                if (rtl) "تونل خودکار Psiphon" else "Automatic Psiphon tunnel"
                                            },
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary,
                                        )
                                        Text(
                                            text = if (choice == EngineChoiceKind.Xray) {
                                                if (rtl) {
                                                    "از لیست زیر می‌توانید سرور Xray را پینگ بگیرید یا مستقیماً فعال کنید."
                                                } else {
                                                    "Ping or pick any Xray server below."
                                                }
                                            } else {
                                                if (rtl) {
                                                    "بدون نیاز به کانفیگ؛ تنظیمات پیشرفته‌ی Psiphon از کارت زیر قابل انتخاب است."
                                                } else {
                                                    "Ready out of the box without configs."
                                                }
                                            },
                                            fontSize = 12.5.sp,
                                            color = palette.textSecondary,
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    OutlinedButton(onClick = onActivateEngine) {
                                        Text(if (rtl) "فعال‌سازی" else "Select")
                                    }
                                }
                            }
                        }
                        EngineChoiceKind.Tor -> {
                            val torSettings by dev.valid7996.narcicgeteway.domain.tor.TorRuntime.settings
                                .collectAsStateWithLifecycle()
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
                                            text = if (rtl) "Tor + WebTunnel (موتور جدید)" else "Tor + WebTunnel",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = palette.textPrimary,
                                        )
                                        Text(
                                            text = if (rtl) {
                                                "پیش‌اسکن HTTP 101، تکه‌سازی ClientHello، Conflux و انتخاب کشور خروجی."
                                            } else {
                                                "WebTunnel HTTPS + ClientHello fragment + live trace."
                                            },
                                            fontSize = 12.5.sp,
                                            color = palette.textSecondary,
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    OutlinedButton(onClick = onActivateEngine) {
                                        Text(if (rtl) "فعال‌سازی" else "Select")
                                    }
                                }
                            }
                            dev.valid7996.narcicgeteway.ui.tor.TorSettingsPanel(
                                torSettings = torSettings,
                                onUpdateTor = dev.valid7996.narcicgeteway.domain.tor.TorRuntime::updateSettings,
                                palette = palette,
                                accent = accent,
                            )
                        }
                    }
                }
                }
            }

            engineServerListItems(
                sectionTitle = if (rtl) "سرورهای ${choice.title}" else "${choice.title} servers",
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
                    val gephBlocked = choice == EngineChoiceKind.Geph &&
                        (gephActions?.isBinaryAvailable() != true || !gephHasAccount)
                    val warpBlocked = choice == EngineChoiceKind.Warp &&
                        warpActions?.isBinaryAvailable() != true
                    if (choice == EngineChoiceKind.Windscribe &&
                        !wsHasUsable &&
                        filteredServers.none { it.windscribeSettings()?.hasInlineWireGuard() == true }
                    ) {
                        val msg = "برای پینگ واقعی WireGuard ابتدا وارد حساب Windscribe شوید یا فایل .conf وارد کنید"
                        onToast(msg); platform.toast(msg)
                    } else if (gephBlocked) {
                        val msg = if (gephActions?.isBinaryAvailable() != true) "موتور Geph در این بیلد موجود نیست"
                        else "برای اندازه‌گیری پینگ Geph ابتدا «ساخت حساب رایگان» را بزنید"
                        onToast(msg); platform.toast(msg)
                    } else if (warpBlocked) {
                        val msg = "هسته Cloudflare WARP در این بیلد موجود نیست"
                        onToast(msg); platform.toast(msg)
                    } else if (!pingingAll && filteredServers.isNotEmpty()) {
                        val targets = when (choice) {
                            EngineChoiceKind.Geph -> filteredServers.filter { it.gephSettings()?.isAuto != true }.take(8)
                                .ifEmpty { filteredServers.take(8) }
                            EngineChoiceKind.Warp -> filteredServers.take(4)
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
                    if (ws != null && !ws.hasInlineWireGuard() && !WindscribeRuntime.hasUsableAccount()) {
                        val msg = "برای پینگ واقعی WireGuard ابتدا وارد حساب Windscribe شوید یا فایل .conf وارد کنید"
                        onToast(msg); platform.toast(msg)
                    } else if (gp != null && (gephActions?.isBinaryAvailable() != true || !gephHasAccount)) {
                        val msg = if (gephActions?.isBinaryAvailable() != true) "موتور Geph در این بیلد موجود نیست"
                        else "برای اندازه‌گیری پینگ Geph ابتدا «ساخت حساب رایگان» را بزنید"
                        onToast(msg); platform.toast(msg)
                    } else if (wp != null && warpActions?.isBinaryAvailable() != true) {
                        val msg = "هسته Cloudflare WARP در این بیلد موجود نیست"
                        onToast(msg); platform.toast(msg)
                    } else if (pingingSingleId == null) {
                        pingingSingleId = profile.id
                        scope.launch(Dispatchers.Default) {
                            try {
                                val ms = PingService.realDelay(profile, chainConfig = repository::chainProbeConfig)
                                val msInt = if (ms > 0L) ms.toInt() else PingService.FAILED_PING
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
            )
        }
    }
}
