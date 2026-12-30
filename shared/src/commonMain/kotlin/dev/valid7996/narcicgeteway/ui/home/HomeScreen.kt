package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.valid7996.narcicgeteway.data.net.NetworkInfo
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.model.HomeTheme
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTg
import dev.valid7996.narcicgeteway.domain.tgproxy.NarcicTgMode
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_copy
import dev.valid7996.narcicgeteway.shared.resources.anime_window_day
import dev.valid7996.narcicgeteway.shared.resources.anime_window_night
import dev.valid7996.narcicgeteway.shared.resources.app_name
import dev.valid7996.narcicgeteway.shared.resources.home_change_server
import dev.valid7996.narcicgeteway.shared.resources.home_connect_elapsed
import dev.valid7996.narcicgeteway.shared.resources.home_connect_failed_stage
import dev.valid7996.narcicgeteway.shared.resources.home_download_label
import dev.valid7996.narcicgeteway.shared.resources.home_exit_ip_label
import dev.valid7996.narcicgeteway.shared.resources.home_ip_copied
import dev.valid7996.narcicgeteway.shared.resources.home_ip_disconnected
import dev.valid7996.narcicgeteway.shared.resources.home_ip_loading
import dev.valid7996.narcicgeteway.shared.resources.home_ping_test_btn
import dev.valid7996.narcicgeteway.shared.resources.home_server_ping_title
import dev.valid7996.narcicgeteway.shared.resources.home_server_placeholder
import dev.valid7996.narcicgeteway.shared.resources.home_status_connected
import dev.valid7996.narcicgeteway.shared.resources.home_status_connecting
import dev.valid7996.narcicgeteway.shared.resources.home_status_ready
import dev.valid7996.narcicgeteway.shared.resources.home_status_stopping
import dev.valid7996.narcicgeteway.shared.resources.home_upload_label
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_chevron_right
import dev.valid7996.narcicgeteway.shared.resources.ic_description
import dev.valid7996.narcicgeteway.shared.resources.ic_lock
import dev.valid7996.narcicgeteway.shared.resources.ic_power
import dev.valid7996.narcicgeteway.shared.resources.nav_logs
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.connection.ConnectionUiState
import dev.valid7996.narcicgeteway.ui.connection.ConnectionViewModel
import dev.valid7996.narcicgeteway.ui.format.formatBytes
import dev.valid7996.narcicgeteway.ui.format.formatRate
import dev.valid7996.narcicgeteway.ui.format.formatSessionHms
import dev.valid7996.narcicgeteway.ui.format.ltrIsolate
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.decodeImageBitmap
import dev.valid7996.narcicgeteway.ui.servers.cleanProfileName
import dev.valid7996.narcicgeteway.ui.settings.LogSheet
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.pingTint
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Primary Narcic Gateway connection workspace matching the approved Light & Dark mockups:
 * - Clean tinted top header with `"نارسیس"`, minimal settings gear icon, and 1dp divider below
 * - Full-bleed edge-to-edge twin anime window artwork (or custom gallery photo with scrim)
 * - Unclipped full-width glowing `+` lines rendered behind the lowered circular connect orb
 *   (continuous top-to-orb vertical line + edge-to-edge horizontal line on hero bottom edge)
 * - Clean borderless status dot + inline label + monospace `00:00:00` session timer
 * - Active server selector card (`تغییر ‹`), unified 2-row Ping & Download/Upload card, and bottom IP card (`کپی`)
 */
@Composable
fun HomeScreen(
    connectionVm: ConnectionViewModel,
    activeConfigName: String? = null,
    exitGeneration: Int = 0,
    activeConfigDetail: String? = null,
    activeEngineName: String? = null,
    lockedNote: String? = null,
    activeLocked: Boolean = false,
    @Suppress("UNUSED_PARAMETER") activeExpiresAt: Long? = null,
    activeCountryCode: String? = null,
    activePingMs: Int? = null,
    narcicTgMode: NarcicTgMode? = null,
    pingTesting: Boolean = false,
    showConnectionInfo: Boolean = true,
    ipApiUrl: String = "",
    delayTestUrl: String = "",
    settings: AppSettings = AppSettings(),
    @Suppress("UNUSED_PARAMETER") onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit = {},
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onToggleConnection: () -> Unit = {},
    onBrowseConfigs: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onOpenSettings: () -> Unit = {},
    onTestServerPing: (() -> Unit)? = null,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val palette = rememberNaturalPalette(settings.amoledBlack)
    val motion = LocalMotionPolicy.current
    val ui by connectionVm.ui.collectAsStateWithLifecycle()
    var showLogs by remember { mutableStateOf(false) }

    val homeVm: HomeViewModel = viewModel { HomeViewModel() }
    homeVm.preferredIpApiUrl = ipApiUrl.takeIf { it.isNotBlank() }
    homeVm.preferredDelayUrl = delayTestUrl.takeIf { it.isNotBlank() }
    val netInfo by homeVm.info.collectAsStateWithLifecycle()

    LaunchedEffect(ui.state, ui.sessionId, exitGeneration, showConnectionInfo) {
        if (ui.state == ConnectionState.Connected && showConnectionInfo) {
            homeVm.refresh(420L)
        } else if (!ui.state.isActive) {
            homeVm.clear()
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val isStarted = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val appInForeground by dev.valid7996.narcicgeteway.domain.power.PowerPolicy.appInForeground.collectAsState()
    val isVisible = isStarted && appInForeground

    val scrollState = rememberScrollState()
    val hasCustomBackground = !settings.heroCustomBackgroundPath.isNullOrBlank()
    val displayPingMs = netInfo.pingMs?.takeIf { it > 0 } ?: activePingMs?.takeIf { it > 0 }

    // Real connection progress: percent comes from completed engine stages
    // (VpnManager), elapsed is only a clock label, never the percent source.
    val connecting = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting
    var connectElapsedSeconds by remember(ui.sessionId) { mutableStateOf(0) }
    LaunchedEffect(connecting, ui.sessionId, ui.connectingSinceMillis) {
        if (connecting && ui.connectingSinceMillis > 0L) {
            while (true) {
                connectElapsedSeconds =
                    ((currentTimeMillis() - ui.connectingSinceMillis) / 1000L).toInt().coerceAtLeast(0)
                delay(500L)
            }
        }
    }
    var showConnectedPercent by remember { mutableStateOf(false) }
    var previousState by remember { mutableStateOf(ui.state) }
    LaunchedEffect(ui.state, ui.sessionId) {
        val prev = previousState
        previousState = ui.state
        if (ui.state == ConnectionState.Connected &&
            (prev == ConnectionState.Connecting || prev == ConnectionState.Reconnecting)
        ) {
            showConnectedPercent = true
            delay(2_500L)
            showConnectedPercent = false
        } else if (ui.state != ConnectionState.Connected) {
            showConnectedPercent = false
        }
    }
    val displayPercent: Int? = when {
        connecting -> ui.connectPercent
        ui.state == ConnectionState.Connected && showConnectedPercent -> 100
        ui.state == ConnectionState.Error -> ui.connectPercent
        else -> null
    }


    // Narcic TG only: right after the Home connect button succeeds,
    // offer importing the selected local proxy into Telegram. Exactly
    // two buttons (cancel / open Telegram); other engines never see it.
    var showTgImportPrompt by remember { mutableStateOf(false) }
    var tgPromptSession by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(ui.state, ui.sessionId, narcicTgMode) {
        if (narcicTgMode != null &&
            ui.state == ConnectionState.Connected &&
            tgPromptSession != ui.sessionId
        ) {
            tgPromptSession = ui.sessionId
            showTgImportPrompt = true
        }
        if (ui.state != ConnectionState.Connected) showTgImportPrompt = false
    }
    if (showTgImportPrompt && narcicTgMode != null) {
        val modeLabel = when (narcicTgMode) {
            NarcicTgMode.FakeTls -> "FakeTLS (ee)"
            NarcicTgMode.Padded -> tr(
                "Secure MTProto (dd)", "MTProto امن (dd)", "MTProto آمن (dd)",
                "MTProto seguro (dd)", "Безопасный MTProto (dd)", "安全 MTProto (dd)",
            )
            NarcicTgMode.Socks5 -> "SOCKS5"
        }
        val telegramMissingText = tr(
            "Telegram not found — proxy link copied",
            "تلگرام پیدا نشد؛ لینک پروکسی کپی شد",
            "لم يتم العثور على تيليجرام؛ تم نسخ رابط البروكسي",
            "Telegram no encontrado; enlace copiado",
            "Telegram не найден; ссылка скопирована",
            "未找到 Telegram，代理链接已复制",
        )
        AlertDialog(
            onDismissRequest = { showTgImportPrompt = false },
            title = {
                Text(
                    tr(
                        "Import the proxy into Telegram?",
                        "پروکسی مخصوص را وارد تلگرام کن؟",
                        "استيراد البروكسي إلى تيليجرام؟",
                        "¿Importar el proxy a Telegram?",
                        "Импортировать прокси в Telegram?",
                        "将代理导入 Telegram？",
                    ),
                )
            },
            text = {
                Text(
                    tr(
                        "Narcic TG is connected. Open Telegram to import the $modeLabel proxy.",
                        "Narcic TG وصل شد. برای وارد کردن پروکسی $modeLabel برو تلگرام.",
                        "تم اتصال Narcic TG. افتح تيليجرام لاستيراد بروكسي $modeLabel.",
                        "Narcic TG conectado. Abre Telegram para importar el proxy $modeLabel.",
                        "Narcic TG подключён. Откройте Telegram для импорта прокси $modeLabel.",
                        "Narcic TG 已连接。打开 Telegram 导入 $modeLabel 代理。",
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showTgImportPrompt = false
                    val link = NarcicTg.state().linkFor(narcicTgMode)
                    if (!platform.openExternalUri(link)) {
                        platform.copyToClipboard(link)
                        platform.toast(telegramMissingText)
                    }
                }) {
                    Text(
                        tr(
                            "Open Telegram", "برو تلگرام", "افتح تيليجرام",
                            "Abrir Telegram", "Открыть Telegram", "打开 Telegram",
                        ),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showTgImportPrompt = false }) {
                    Text(
                        tr(
                            "Cancel", "انصراف", "إلغاء",
                            "Cancelar", "Отмена", "取消",
                        ),
                    )
                }
            },
        )
    }

    if (settings.homeTheme == HomeTheme.Narcic) {
        NarcicHome(
            ui = ui,
            percent = displayPercent,
            connectElapsedSeconds = connectElapsedSeconds,
            netInfo = netInfo,
            pingMs = displayPingMs,
            pingLoading = netInfo.loading || pingTesting,
            configName = activeConfigName,
            configDetail = activeConfigDetail,
            engineName = activeEngineName,
            countryCode = activeCountryCode,
            motion = motion,
            contentPadding = contentPadding,
            onToggleConnection = onToggleConnection,
            onBrowseConfigs = onBrowseConfigs,
            onOpenLogs = { showLogs = true },
            onRefreshPing = {
                if (ui.state == ConnectionState.Connected) homeVm.refreshPingOnly()
                else onTestServerPing?.invoke() ?: homeVm.refreshPingOnly()
            },
            onCopyIp = { ipText ->
                platform.copyToClipboard(ipText)
                scope.launch { platform.toast(getString(Res.string.home_ip_copied, ipText)) }
            },
            onRefreshIp = {
                if (ui.state == ConnectionState.Connected && showConnectionInfo) homeVm.refresh(0L)
            },
        )
        if (showLogs) LogSheet(onDismiss = { showLogs = false })
        return
    }

    if (settings.homeTheme == HomeTheme.Shell) {
        ShellHome(
            ui = ui,
            percent = displayPercent,
            connectElapsedSeconds = connectElapsedSeconds,
            netInfo = netInfo,
            pingMs = displayPingMs,
            pingLoading = netInfo.loading || pingTesting,
            configName = activeConfigName,
            countryCode = activeCountryCode,
            motion = motion,
            contentPadding = contentPadding,
            onToggleConnection = onToggleConnection,
            onBrowseConfigs = onBrowseConfigs,
            onOpenLogs = { showLogs = true },
            onRefreshPing = {
                if (ui.state == ConnectionState.Connected) homeVm.refreshPingOnly()
                else onTestServerPing?.invoke() ?: homeVm.refreshPingOnly()
            },
            onCopyIp = { ipText ->
                platform.copyToClipboard(ipText)
                scope.launch { platform.toast(getString(Res.string.home_ip_copied, ipText)) }
            },
            onRefreshIp = {
                if (ui.state == ConnectionState.Connected && showConnectionInfo) homeVm.refresh(0L)
            },
        )
        if (showLogs) LogSheet(onDismiss = { showLogs = false })
        return
    }

    if (settings.homeTheme == HomeTheme.Lotus) {
        LotusHome(
            ui = ui,
            percent = displayPercent,
            connectElapsedSeconds = connectElapsedSeconds,
            netInfo = netInfo,
            pingMs = displayPingMs,
            pingLoading = netInfo.loading || pingTesting,
            configName = activeConfigName,
            countryCode = activeCountryCode,
            motion = motion,
            contentPadding = contentPadding,
            onToggleConnection = onToggleConnection,
            onBrowseConfigs = onBrowseConfigs,
            onOpenLogs = { showLogs = true },
            onRefreshPing = {
                if (ui.state == ConnectionState.Connected) homeVm.refreshPingOnly()
                else onTestServerPing?.invoke() ?: homeVm.refreshPingOnly()
            },
            onCopyIp = { ipText ->
                platform.copyToClipboard(ipText)
                scope.launch { platform.toast(getString(Res.string.home_ip_copied, ipText)) }
            },
            onRefreshIp = {
                if (ui.state == ConnectionState.Connected && showConnectionInfo) homeVm.refresh(0L)
            },
        )
        if (showLogs) LogSheet(onDismiss = { showLogs = false })
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val compactScreen = maxWidth < 360.dp || maxHeight < 660.dp
        val heroArtHeight = if (compactScreen) 186.dp else 212.dp
        val orbOuterSize = if (compactScreen) 104.dp else 114.dp
        val orbInnerSize = if (compactScreen) 84.dp else 92.dp
        val heroWidthPx = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
        val heroHeightPx = with(density) { heroArtHeight.roundToPx().coerceAtLeast(1) }
        val viewportContentMinHeight = (maxHeight - contentPadding.calculateBottomPadding()).coerceAtLeast(0.dp)

        // Decode custom gallery photo downsampled to exact hero bounds on IO/Default, and release immediately off-screen.
        var customHeroBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(settings.heroCustomBackgroundPath, heroWidthPx, heroHeightPx, isVisible) {
            val path = settings.heroCustomBackgroundPath
            if (!isVisible || path.isNullOrBlank()) {
                customHeroBitmap = null
                return@LaunchedEffect
            }
            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                platform.loadInternalFileBytes(path)
            }
            customHeroBitmap = bytes?.let {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    decodeImageBitmap(it, heroWidthPx, heroHeightPx)
                }
            }
        }
        DisposableEffect(Unit) {
            onDispose { customHeroBitmap = null }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = contentPadding.calculateBottomPadding()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = viewportContentMinHeight),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HomeTopHeader(
                        state = ui.state,
                        palette = palette,
                        motion = motion,
                        onOpenLogs = { showLogs = true },
                    )

                    HorizontalDivider(thickness = 1.dp, color = palette.hairline)

                    HeroConnectionStage(
                        palette = palette,
                        motion = motion,
                        state = ui.state,
                        isVisible = isVisible,
                        hasCustomBackground = hasCustomBackground,
                        customBitmap = customHeroBitmap,
                        showLines = settings.showConnectionLines,
                        percent = displayPercent,
                        heroArtHeight = heroArtHeight,
                        orbOuterSize = orbOuterSize,
                        orbInnerSize = orbInnerSize,
                        onToggleConnection = onToggleConnection,
                    )

                    Spacer(Modifier.height(10.dp))

                    ConnectionStatusBanner(
                        ui = ui,
                        percent = displayPercent,
                        connectElapsedSeconds = connectElapsedSeconds,
                        palette = palette,
                        motion = motion,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ActiveServerCard(
                        configName = activeConfigName,
                        configDetail = activeConfigDetail,
                        countryCode = activeCountryCode,
                        locked = activeLocked,
                        lockedNote = lockedNote,
                        palette = palette,
                        motion = motion,
                        onClick = onBrowseConfigs,
                    )

                    TelemetryMetricsCard(
                        ui = ui,
                        pingMs = displayPingMs,
                        pingLoading = netInfo.loading || pingTesting,
                        showPing = settings.showServerPing,
                        palette = palette,
                        motion = motion,
                        onRefreshPing = {
                            if (ui.state == ConnectionState.Connected) {
                                homeVm.refreshPingOnly()
                            } else {
                                onTestServerPing?.invoke() ?: homeVm.refreshPingOnly()
                            }
                        },
                    )

                    ExitIpLocationCard(
                        ui = ui,
                        netInfo = netInfo,
                        fallbackServerName = activeConfigName?.let(::cleanProfileName),
                        fallbackCountryCode = activeCountryCode,
                        showConnectionInfo = showConnectionInfo,
                        palette = palette,
                        motion = motion,
                        onCopyIp = { ipText ->
                            platform.copyToClipboard(ipText)
                            scope.launch {
                                platform.toast(getString(Res.string.home_ip_copied, ipText))
                            }
                        },
                        onRefreshIp = {
                            if (ui.state == ConnectionState.Connected && showConnectionInfo) {
                                homeVm.refresh(0L)
                            }
                        },
                    )
                }
            }
        }
    }

    if (showLogs) {
        LogSheet(onDismiss = { showLogs = false })
    }
}

@Composable
private fun HomeTopHeader(
    state: ConnectionState,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onOpenLogs: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.92f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "logs-btn-scale",
    )

    val idleHeaderColor = if (palette.isDark) Color(0xFF131519) else Color(0xFFECECEF)
    val connectingHeaderColor = if (palette.isDark) Color(0xFF111A20) else Color(0xFFEAEFF0)
    val headerBg by animateColorAsState(
        targetValue = when (state) {
            ConnectionState.Connected -> palette.headerTint
            ConnectionState.Connecting, ConnectionState.Reconnecting -> connectingHeaderColor
            else -> idleHeaderColor
        },
        animationSpec = motion.easeSpec(220, 140),
        label = "home-header-tint",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(headerBg)
            .statusBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.app_name),
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenLogs()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_description),
                    contentDescription = stringResource(Res.string.nav_logs),
                    tint = palette.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun HeroConnectionStage(
    palette: NaturalPalette,
    motion: MotionPolicy,
    state: ConnectionState,
    isVisible: Boolean,
    hasCustomBackground: Boolean,
    customBitmap: ImageBitmap?,
    showLines: Boolean,
    percent: Int?,
    heroArtHeight: Dp,
    orbOuterSize: Dp,
    orbInnerSize: Dp,
    onToggleConnection: () -> Unit,
) {
    val stageHeight = heroArtHeight + (orbOuterSize / 2f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(stageHeight),
    ) {
        // Full-bleed edge-to-edge hero artwork (0dp padding, 0dp radius, flush under top divider)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroArtHeight)
                .align(Alignment.TopCenter),
        ) {
            when {
                !isVisible -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.cardSurface),
                )
                customBitmap != null -> CustomHeroPhoto(
                    bitmap = customBitmap,
                    palette = palette,
                    modifier = Modifier.fillMaxSize(),
                )
                hasCustomBackground -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.cardSurface),
                )
                else -> TwinAnimeWindows(
                    state = state,
                    isVisible = true,
                    palette = palette,
                    motion = motion,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Unclipped full-width layer behind the button: vertical line (0dp top -> orb) & horizontal line (0dp..width on bottom edge)
        ConnectionPlusBeamsOverlay(
            visible = showLines,
            state = state,
            palette = palette,
            motion = motion,
            heroBottomY = heroArtHeight,
            modifier = Modifier.fillMaxSize(),
        )

        // Circular Connect orb straddling exact bottom seam of hero artwork (half over art, half below)
        val orbOffsetY = heroArtHeight - (orbOuterSize / 2f)
        ConnectButtonOrb(
            state = state,
            percent = percent,
            isVisible = isVisible,
            palette = palette,
            motion = motion,
            outerSize = orbOuterSize,
            innerSize = orbInnerSize,
            onClick = onToggleConnection,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, orbOffsetY.roundToPx()) },
        )
    }
}

@Composable
private fun CustomHeroPhoto(
    bitmap: ImageBitmap,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Protective dark scrim guarantees foreground readability across bright or dark gallery photos
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.24f),
                        0.68f to Color.Black.copy(alpha = 0.42f),
                        1.0f to palette.bgCanvas.copy(alpha = 0.72f),
                    ),
                ),
        )
    }
}

@Composable
private fun TwinAnimeWindows(
    state: ConnectionState,
    isVisible: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val parallaxX = remember { Animatable(0f) }
    val parallaxY = remember { Animatable(0f) }

    LaunchedEffect(motion.allowGestures) {
        if (!motion.allowGestures) {
            parallaxX.snapTo(0f)
            parallaxY.snapTo(0f)
        }
    }

    val animePainter = painterResource(
        if (palette.isDark) Res.drawable.anime_window_night else Res.drawable.anime_window_day,
    )

    val veilAlpha by animateFloatAsState(
        targetValue = when (state) {
            ConnectionState.Connected -> 0f
            ConnectionState.Connecting, ConnectionState.Reconnecting -> 0.22f
            else -> 0.42f
        },
        animationSpec = motion.easeSpec(260, 140),
        label = "window-veil-alpha",
    )

    val gestureModifier = if (motion.allowGestures) {
        Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragEnd = {
                    scope.launch { parallaxX.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 260f)) }
                    scope.launch { parallaxY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 260f)) }
                },
                onDragCancel = {
                    scope.launch { parallaxX.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 260f)) }
                    scope.launch { parallaxY.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 260f)) }
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    val nextX = (tanh(((parallaxX.value + dragAmount.x * 0.42f) / 28f).toDouble()) * 16f).toFloat()
                    val nextY = (tanh(((parallaxY.value + dragAmount.y * 0.35f) / 22f).toDouble()) * 10f).toFloat()
                    scope.launch { parallaxX.snapTo(nextX) }
                    scope.launch { parallaxY.snapTo(nextY) }
                },
            )
        }
    } else {
        Modifier
    }

    val veilColor = if (palette.isDark) Color(0xFF111419) else Color(0xFFE7E9EE)

    Box(
        modifier = modifier
            .clip(androidx.compose.ui.graphics.RectangleShape)
            .then(gestureModifier),
    ) {
        Image(
            painter = animePainter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.06f
                    scaleY = 1.06f
                    translationX = parallaxX.value
                    translationY = parallaxY.value
                },
        )

        // Atmospheric daytime/nighttime calm breeze wisps ONLY in Normal mode when visible & active
        if (isVisible && motion.allowLoops && state == ConnectionState.Connected) {
            AmbientWindowWisps(isDark = palette.isDark, modifier = Modifier.fillMaxSize())
        }

        // Subtle mist veil when idle/connecting (pure GPU alpha)
        if (veilAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = veilAlpha }
                    .background(veilColor),
            )
        }
    }
}

@Composable
private fun AmbientWindowWisps(
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "window-breeze")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "breeze-phase",
    )
    val particleColor = if (isDark) Color(0x66A7F3D0) else Color(0x70FFFFFF)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (i in 0..4) {
            val seed = i * 1.37f
            val fracX = ((i + 0.5f) / 5f + 0.08f * sin(phase + seed)).coerceIn(0.05f, 0.95f)
            val fracY = (0.18f + 0.55f * ((i % 3) / 2.2f) + 0.05f * cos(phase * 1.3f + seed)).coerceIn(0.10f, 0.80f)
            drawCircle(
                color = particleColor,
                radius = (2.4f + (i % 2) * 1.1f).dp.toPx(),
                center = Offset(w * fracX, h * fracY),
            )
        }
    }
}

@Composable
private fun ConnectionPlusBeamsOverlay(
    visible: Boolean,
    state: ConnectionState,
    palette: NaturalPalette,
    motion: MotionPolicy,
    heroBottomY: Dp,
    modifier: Modifier = Modifier,
) {
    val visibilityAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = motion.easeSpec(normalMs = 200, mediumMs = 130),
        label = "beam-visibility",
    )
    if (visibilityAlpha <= 0.005f) return

    val glowStrength by animateFloatAsState(
        targetValue = when (state) {
            ConnectionState.Connected -> 1f
            ConnectionState.Connecting, ConnectionState.Reconnecting -> 0.86f
            ConnectionState.Error -> 0.82f
            ConnectionState.Disconnecting -> 0.72f
            ConnectionState.Idle -> 0.74f
        },
        animationSpec = motion.uiSpec(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "beam-glow-strength",
    )

    val beamTint by animateColorAsState(
        targetValue = when (state) {
            ConnectionState.Error -> palette.danger
            else -> palette.connectBeamGreen
        },
        animationSpec = motion.easeSpec(220, 130),
        label = "beam-tint",
    )

    Canvas(modifier = modifier) {
        val centerX = size.width * 0.5f
        val seamY = heroBottomY.toPx()

        val haloWidth = 8.dp.toPx()
        val beamWidth = 3.dp.toPx()
        val crispHighlightWidth = 2.5.dp.toPx()
        val halfGap = beamWidth * 0.5f

        val haloColor = beamTint.copy(alpha = (0.28f * glowStrength * visibilityAlpha).coerceIn(0f, 1f))
        val coreColor = beamTint.copy(alpha = (0.94f * glowStrength * visibilityAlpha).coerceIn(0f, 1f))
        val highlightColor = palette.connectBeamWhite.copy(alpha = (0.92f * visibilityAlpha).coerceIn(0f, 1f))

        // Vertical beam: continuous from VERY TOP (y = 0f, 0dp below header divider) straight down into button center
        drawLine(
            color = haloColor,
            start = Offset(centerX, 0f),
            end = Offset(centerX, seamY),
            strokeWidth = haloWidth,
            cap = StrokeCap.Butt,
        )
        drawLine(
            color = coreColor,
            start = Offset(centerX - halfGap * 0.6f, 0f),
            end = Offset(centerX - halfGap * 0.6f, seamY),
            strokeWidth = beamWidth,
            cap = StrokeCap.Butt,
        )
        drawLine(
            color = highlightColor,
            start = Offset(centerX + halfGap * 0.75f, 0f),
            end = Offset(centerX + halfGap * 0.75f, seamY),
            strokeWidth = crispHighlightWidth,
            cap = StrokeCap.Butt,
        )

        // Horizontal beam: FULL-WIDTH edge-to-edge (0f -> size.width) along bottom edge of hero artwork behind button
        drawLine(
            color = haloColor,
            start = Offset(0f, seamY),
            end = Offset(size.width, seamY),
            strokeWidth = haloWidth,
            cap = StrokeCap.Butt,
        )
        drawLine(
            color = coreColor,
            start = Offset(0f, seamY - halfGap * 0.55f),
            end = Offset(size.width, seamY - halfGap * 0.55f),
            strokeWidth = beamWidth,
            cap = StrokeCap.Butt,
        )
        drawLine(
            color = highlightColor,
            start = Offset(0f, seamY + halfGap * 0.75f),
            end = Offset(size.width, seamY + halfGap * 0.75f),
            strokeWidth = crispHighlightWidth,
            cap = StrokeCap.Butt,
        )
    }
}

@Composable
private fun ConnectButtonOrb(
    state: ConnectionState,
    percent: Int?,
    isVisible: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    outerSize: Dp,
    innerSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.94f else 1f,
        animationSpec = motion.uiSpec(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium,
            mediumMs = 95,
        ),
        label = "connect-orb-press",
    )

    val isConnected = state == ConnectionState.Connected
    val isBusy = state.isTransitioning

    val containerBg by animateColorAsState(
        targetValue = if (isConnected) palette.accent else palette.cardSurface,
        animationSpec = motion.easeSpec(220, 140),
        label = "orb-bg",
    )
    val ringColor by animateColorAsState(
        targetValue = when {
            state == ConnectionState.Error -> palette.danger
            isConnected || isBusy -> palette.accent
            else -> palette.accent.copy(alpha = 0.72f)
        },
        animationSpec = motion.easeSpec(200, 130),
        label = "orb-ring",
    )

    // Infinite spinner composed strictly when visible && motion.allowLoops && isBusy (released cleanly otherwise)
    val spinAngle = if (isVisible && motion.allowLoops && isBusy) {
        val infinite = rememberInfiniteTransition(label = "orb-spin")
        val angle by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 920, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "spin-deg",
        )
        angle
    } else {
        -90f
    }

    val outerHostColor = if (palette.isDark) palette.cardSurface else Color.White

    Box(
        modifier = modifier
            .size(outerSize)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(
                elevation = if (palette.isDark) 14.dp else 10.dp,
                shape = CircleShape,
                ambientColor = if (isConnected) palette.accent else Color.Black,
                spotColor = if (isConnected) palette.accent else Color.Black,
            )
            .clip(CircleShape)
            .background(outerHostColor),
        contentAlignment = Alignment.Center,
    ) {
        // Outer progress/status ring matching mockup's crisp emerald ring inside host disc
        Canvas(modifier = Modifier.size(outerSize - 8.dp)) {
            val stroke = 3.5.dp.toPx()
            val inset = stroke / 2f
            drawArc(
                color = palette.cardSecondary,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke),
            )
            drawArc(
                color = ringColor,
                startAngle = if (percent != null) -90f else spinAngle,
                sweepAngle = when {
                    percent != null -> percent.coerceIn(0, 100) * 3.6f
                    isBusy -> 140f
                    else -> 360f
                },
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }

        val idlePowerBorder = if (isConnected) Color.Transparent else palette.hairline
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(CircleShape)
                .background(containerBg)
                .border(1.dp, idlePowerBorder, CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(Res.drawable.ic_power),
                    contentDescription = null,
                    tint = when {
                        isConnected -> Color.White
                        state == ConnectionState.Error -> palette.danger
                        else -> palette.accent
                    },
                    modifier = Modifier.size(innerSize * if (percent != null) 0.30f else 0.38f),
                )
                if (percent != null) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "$percent%",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Default,
                            color = when {
                                isConnected -> Color.White
                                state == ConnectionState.Error -> palette.danger
                                else -> palette.accent
                            },
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionStatusBanner(
    ui: ConnectionUiState,
    percent: Int?,
    connectElapsedSeconds: Int,
    palette: NaturalPalette,
    motion: MotionPolicy,
) {
    val dotColor by animateColorAsState(
        targetValue = when (ui.state) {
            ConnectionState.Connected -> palette.accent
            ConnectionState.Connecting, ConnectionState.Reconnecting, ConnectionState.Disconnecting -> palette.warning
            ConnectionState.Error -> palette.danger
            ConnectionState.Idle -> palette.textTertiary
        },
        animationSpec = motion.easeSpec(180, 120),
        label = "status-dot",
    )

    val label = when (ui.state) {
        ConnectionState.Connected -> stringResource(Res.string.home_status_connected)
        ConnectionState.Connecting, ConnectionState.Reconnecting ->
            ui.stageLabel?.takeIf { it.isNotBlank() }
                ?: stringResource(Res.string.home_status_connecting)
        ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
        ConnectionState.Error -> ui.stageLabel?.takeIf { it.isNotBlank() }
            ?.let { stringResource(Res.string.home_connect_failed_stage, it) }
            ?: ui.error?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.home_status_ready)
        ConnectionState.Idle -> stringResource(Res.string.home_status_ready)
    }
    val busy = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting

    Column(
        modifier = Modifier.padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = if (ui.state == ConnectionState.Error) palette.danger else palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        when {
            busy -> Text(
                text = stringResource(
                    Res.string.home_connect_elapsed,
                    ui.engineLabel?.takeIf { it.isNotBlank() } ?: "VPN",
                    connectElapsedSeconds,
                ) + (percent?.let { " · $it%" } ?: ""),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ui.state == ConnectionState.Error && !ui.error.isNullOrBlank() -> Text(
                text = ui.error.orEmpty(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = palette.danger,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            else -> Text(
                text = ltrIsolate(formatSessionHms(ui.elapsedSeconds)),
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ActiveServerCard(
    configName: String?,
    configDetail: String?,
    countryCode: String?,
    locked: Boolean,
    lockedNote: String?,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onClick: () -> Unit,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.985f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "server-card-scale",
    )

    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .border(1.dp, palette.hairline, shape)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        shape = shape,
        color = palette.cardSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!countryCode.isNullOrBlank()) {
                FlagBadge(
                    countryCode = countryCode,
                    size = 26.dp,
                    modifier = Modifier.border(1.dp, palette.hairline, RoundedCornerShape(6.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 26.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.accentSoft)
                        .border(1.dp, palette.hairline, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_bolt),
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = configName?.takeIf { it.isNotBlank() }?.let(::cleanProfileName)
                            ?: stringResource(Res.string.home_server_placeholder),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (locked) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_lock),
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                val subtitle = lockedNote?.takeIf { it.isNotBlank() } ?: configDetail?.takeIf { it.isNotBlank() }
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(Res.string.home_change_server),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onAccentSoft,
                    maxLines = 1,
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = palette.onAccentSoft,
                    modifier = Modifier
                        .size(15.dp)
                        .graphicsLayer { scaleX = if (isRtl) -1f else 1f },
                )
            }
        }
    }
}

@Composable
private fun TelemetryMetricsCard(
    ui: ConnectionUiState,
    pingMs: Int?,
    pingLoading: Boolean,
    showPing: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onRefreshPing: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val dlRate = formatRate(ui.downloadBps)
    val ulRate = formatRate(ui.uploadBps)

    val testInteraction = remember { MutableInteractionSource() }
    val testPressed by testInteraction.collectIsPressedAsState()
    val testScale by animateFloatAsState(
        targetValue = if (testPressed && !motion.isOff) 0.94f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "ping-test-scale",
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.hairline, shape),
        shape = shape,
        color = palette.cardSurface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showPing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(Res.string.home_server_ping_title),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = when {
                                pingLoading -> "…"
                                pingMs != null && pingMs > 0 -> ltrIsolate("$pingMs ms")
                                else -> "—"
                            },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = if (pingMs != null && pingMs > 0) palette.pingTint(pingMs) else palette.textSecondary,
                            maxLines = 1,
                        )

                        Box(
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = testScale
                                    scaleY = testScale
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.cardSecondary)
                                .clickable(interactionSource = testInteraction, indication = null, onClick = onRefreshPing)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(Res.string.home_ping_test_btn),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = palette.hairline)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                TrafficHalfCell(
                    label = "↓ ${stringResource(Res.string.home_download_label)}",
                    rate = ltrIsolate("${dlRate.first} ${dlRate.second}"),
                    total = ltrIsolate(formatBytes(ui.totalDownload)),
                    palette = palette,
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(palette.hairline),
                )

                TrafficHalfCell(
                    label = "↑ ${stringResource(Res.string.home_upload_label)}",
                    rate = ltrIsolate("${ulRate.first} ${ulRate.second}"),
                    total = ltrIsolate(formatBytes(ui.totalUpload)),
                    palette = palette,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TrafficHalfCell(
    label: String,
    rate: String,
    total: String,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = rate,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = total,
            fontSize = 11.5.sp,
            fontFamily = FontFamily.Monospace,
            color = palette.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExitIpLocationCard(
    ui: ConnectionUiState,
    netInfo: NetworkInfo,
    fallbackServerName: String?,
    fallbackCountryCode: String?,
    showConnectionInfo: Boolean,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onCopyIp: (String) -> Unit,
    onRefreshIp: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
    val copyInteraction = remember { MutableInteractionSource() }
    val copyPressed by copyInteraction.collectIsPressedAsState()
    val copyScale by animateFloatAsState(
        targetValue = if (copyPressed && !motion.isOff) 0.94f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "copy-ip-scale",
    )

    val locationLine = listOfNotNull(
        netInfo.isp?.takeIf { it.isNotBlank() },
        netInfo.countryCode?.takeIf { it.isNotBlank() }?.uppercase(),
    ).joinToString(" · ").ifBlank {
        netInfo.country?.takeIf { it.isNotBlank() }
            ?: fallbackServerName?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.home_exit_ip_label)
    }

    val primaryText = when {
        ipText != null -> ltrIsolate(ipText)
        ui.state == ConnectionState.Connected && showConnectionInfo && netInfo.loading ->
            stringResource(Res.string.home_ip_loading)
        else -> stringResource(Res.string.home_ip_disconnected)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.hairline, shape)
            .clip(shape)
            .clickable(onClick = onRefreshIp),
        shape = shape,
        color = palette.cardSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val badgeCode = netInfo.countryCode ?: fallbackCountryCode
            if (!badgeCode.isNullOrBlank()) {
                FlagBadge(
                    countryCode = badgeCode,
                    size = 26.dp,
                    modifier = Modifier.border(1.dp, palette.hairline, RoundedCornerShape(6.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 26.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.cardSecondary)
                        .border(1.dp, palette.hairline, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "IP",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textSecondary,
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = if (ipText != null) FontFamily.Monospace else FontFamily.Default,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = locationLine,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val valueToCopy = ipText ?: fallbackServerName.orEmpty()
            Surface(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = copyScale
                        scaleY = copyScale
                    }
                    .border(1.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(
                        interactionSource = copyInteraction,
                        indication = null,
                        enabled = valueToCopy.isNotBlank(),
                    ) {
                        if (ipText != null) {
                            onCopyIp(ipText)
                        } else if (valueToCopy.isNotBlank()) {
                            onCopyIp(valueToCopy)
                        }
                    },
                shape = RoundedCornerShape(10.dp),
                color = palette.cardSecondary,
            ) {
                Text(
                    text = stringResource(Res.string.action_copy),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (ipText != null) palette.textPrimary else palette.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * Lotus home theme: layout of the approved green-lotus reference.
 * Dark green-black canvas, mint/teal accent, top timer card, a large lotus
 * flower whose centre is the connect button, dotted arc above the petals,
 * and a bottom exit-IP pill. All values are the real connection state:
 * timer, upload/download rate, measured ping and exit IP.
 *
 * Responsive: the flower lives in a weighted slot between the top card and
 * the IP pill and is capped by both the available width and the height left
 * over, so card + flower + pill + bottom nav fit at normal and large
 * display sizes (not only at the smallest display size). Timer size scales
 * with width and its fontScale is capped so large system fonts cannot blow
 * up the card.
 *
 * Motion (Emil Kowalski principles, React Bits concepts only):
 * press feedback scale 0.97 ease-out, state colour ease-out 220ms,
 * gentle petal breathing + dotted-arc twinkle only when motion allows loops,
 * one expanding spark ring on press. Nothing animates when motion is off.
 */

/**
 * Plain ASCII `HH:MM:SS` for the Lotus timer.
 *
 * Do NOT use formatSessionHms here: it is `"%02d:%02d:%02d".format(...)`,
 * and String.format follows the default locale, so under fa_IR it emits
 * Persian digits (U+06F0..). At the big Lotus size the Persian zero renders
 * as a solid diamond in the device font, so the whole timer read as
 * diamonds. Classic only hides this because its timer is 13sp monospace.
 * Building the digits by hand always yields ASCII 0-9 and ':'.
 */
private fun lotusTimerText(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    fun two(value: Int): String = value.toString().padStart(2, '0')
    return "${two(safe / 3600)}:${two((safe % 3600) / 60)}:${two(safe % 60)}"
}

@Composable
private fun LotusHome(
    ui: ConnectionUiState,
    percent: Int?,
    connectElapsedSeconds: Int,
    netInfo: NetworkInfo,
    pingMs: Int?,
    pingLoading: Boolean,
    configName: String?,
    countryCode: String?,
    motion: MotionPolicy,
    contentPadding: PaddingValues,
    onToggleConnection: () -> Unit,
    onBrowseConfigs: () -> Unit,
    onOpenLogs: () -> Unit,
    onRefreshPing: () -> Unit,
    onCopyIp: (String) -> Unit,
    onRefreshIp: () -> Unit,
) {
    val bg = Color(0xFF04120E)
    val cardBg = Color(0xFF0A211A)
    val cardBorder = Color(0xFF1E4D3E)
    val mint = Color(0xFF5EEAD4)
    val accent = Color(0xFF2DD4BF)
    val textPrimary = Color(0xFFE9FFFA)
    val textSecondary = Color(0xFF93BBAE)
    val connected = ui.state == ConnectionState.Connected
    val busy = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting

    val accentState by animateColorAsState(
        targetValue = when {
            connected -> accent
            busy -> Color(0xFF14B8A6)
            else -> Color(0xFF2A9D8F)
        },
        animationSpec = motion.easeSpec(220, 140),
        label = "lotus-accent",
    )
    val petalAlpha by animateFloatAsState(
        targetValue = if (connected || busy) 1f else 0.88f,
        animationSpec = motion.easeSpec(220, 140),
        label = "lotus-petal-alpha",
    )

    // Short status in the card header; the full real stage text is the hint
    // line below the server pill, where it has room to wrap.
    val statusLabel = when (ui.state) {
        ConnectionState.Connected -> stringResource(Res.string.home_status_connected)
        ConnectionState.Connecting, ConnectionState.Reconnecting ->
            stringResource(Res.string.home_status_connecting)
        ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
        ConnectionState.Error -> ui.stageLabel?.takeIf { it.isNotBlank() }
            ?.let { stringResource(Res.string.home_connect_failed_stage, it) }
            ?: ui.error?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.home_status_ready)
        ConnectionState.Idle -> stringResource(Res.string.home_status_ready)
    }
    val dlRate = formatRate(ui.downloadBps)
    val ulRate = formatRate(ui.uploadBps)
    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
    val locationLine = listOfNotNull(
        netInfo.isp?.takeIf { it.isNotBlank() },
        netInfo.countryCode?.takeIf { it.isNotBlank() }?.uppercase(),
    ).joinToString(" · ").ifBlank {
        netInfo.country?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.home_exit_ip_label)
    }

    // Cap fontScale for the big timer only, so a large system font setting
    // cannot push the card/flower/IP pill into each other.
    val density = LocalDensity.current
    val timerDensity = remember(density) {
        Density(density.density, density.fontScale.coerceAtMost(1.15f))
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp, top = 8.dp),
    ) {
        val compact = maxHeight < 720.dp || maxWidth < 370.dp
        val timerSize = minOf(maxWidth.value * 0.13f, if (compact) 42f else 52f)
            .coerceAtLeast(32f).sp
        val cardPaddingH = if (compact) 14.dp else 18.dp
        val cardPaddingV = if (compact) 12.dp else 16.dp
        val metricValueSize = if (compact) 14.sp else 15.sp
        val lotusMaxWidth = maxWidth

        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ---- Top timer card (reference: rounded card, big timer, status, server pill, metrics) ----
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF0D2A20), cardBg)))
                    .border(1.dp, cardBorder, RoundedCornerShape(24.dp))
                    .padding(horizontal = cardPaddingH, vertical = cardPaddingV),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenLogs),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_description),
                            contentDescription = null,
                            tint = textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(statusLabel, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = mint, maxLines = 1)
                        Box(Modifier.size(9.dp).clip(CircleShape).background(accentState))
                    }
                }

                CompositionLocalProvider(
                    LocalLayoutDirection provides LayoutDirection.Ltr,
                    LocalDensity provides timerDensity,
                ) {
                    Text(
                        text = lotusTimerText(ui.elapsedSeconds),
                        fontSize = timerSize,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Default,
                        letterSpacing = 1.sp,
                        color = textPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Server pill (tap = change server), flag + name like the reference.
                    // Capped to a fraction of the card so a long config name
                    // ellipsises instead of squeezing the hint text.
                    Row(
                        modifier = Modifier
                            .widthIn(max = lotusMaxWidth * 0.58f)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF071A14))
                            .border(1.dp, cardBorder, RoundedCornerShape(50))
                            .clickable(onClick = onBrowseConfigs)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!countryCode.isNullOrBlank()) {
                            FlagBadge(countryCode = countryCode, size = 22.dp)
                        }
                        Text(
                            text = configName?.takeIf { it.isNotBlank() }?.let(::cleanProfileName)
                                ?: stringResource(Res.string.home_server_placeholder),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = when {
                            busy -> ui.stageLabel?.takeIf { it.isNotBlank() }
                                ?: stringResource(Res.string.home_status_connecting)
                            ui.state == ConnectionState.Error ->
                                ui.error?.takeIf { it.isNotBlank() }
                                    ?: "برای اتصال، گل نیلوفر را لمس کنید"
                            connected -> "اتصال برقرار است · ترافیک از تونل می‌گذرد"
                            else -> "برای اتصال، گل نیلوفر را لمس کنید"
                        },
                        fontSize = if (compact) 11.sp else 12.sp,
                        color = textSecondary,
                        maxLines = 2,
                        modifier = Modifier.weight(1f),
                    )
                }

                Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
                HorizontalDivider(thickness = 1.dp, color = cardBorder)
                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))

                Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    LotusMetric(
                        label = stringResource(Res.string.home_upload_label),
                        value = "${ulRate.first} ${ulRate.second}",
                        labelColor = textSecondary, valueColor = textPrimary,
                        valueSize = metricValueSize,
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.width(1.dp).fillMaxHeight().background(cardBorder))
                    LotusMetric(
                        label = stringResource(Res.string.home_download_label),
                        value = "${dlRate.first} ${dlRate.second}",
                        labelColor = textSecondary, valueColor = textPrimary,
                        valueSize = metricValueSize,
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.width(1.dp).fillMaxHeight().background(cardBorder))
                    Column(
                        modifier = Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClick = onRefreshPing)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("پینگ", fontSize = 11.sp, color = textSecondary, maxLines = 1)
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = when {
                                    pingLoading -> "…"
                                    pingMs != null && pingMs > 0 -> "$pingMs ms"
                                    else -> "—"
                                },
                                fontSize = metricValueSize, fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Default, color = mint, maxLines = 1,
                            )
                        }
                    }
                }
            }

            // ---- Lotus flower: weighted slot, sized by what is actually left ----
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                BoxWithConstraints(contentAlignment = Alignment.Center) {
                    val flowerSize = minOf(maxWidth * 0.96f, maxHeight * 0.98f, 344.dp)
                    if (flowerSize > 0.dp) {
                        LotusFlower(
                            size = flowerSize,
                            connected = connected,
                            busy = busy,
                            percent = percent,
                            accent = accentState,
                            petalAlpha = petalAlpha,
                            motion = motion,
                            onToggleConnection = onToggleConnection,
                        )
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (busy) {
                        stringResource(
                            Res.string.home_connect_elapsed,
                            ui.engineLabel?.takeIf { it.isNotBlank() } ?: "VPN",
                            connectElapsedSeconds,
                        )
                    } else if (connected) "برای قطع، لمس کنید" else "برای اتصال، لمس کنید",
                    fontSize = 12.sp, color = textSecondary, maxLines = 1,
                )
                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
                // ---- Bottom exit-IP pill ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .clip(RoundedCornerShape(50))
                        .background(cardBg)
                        .border(1.dp, cardBorder, RoundedCornerShape(50))
                        .clickable { if (ipText != null) onCopyIp(ipText) else onRefreshIp() }
                        .padding(horizontal = 16.dp, vertical = if (compact) 9.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val badgeCode = netInfo.countryCode ?: countryCode
                    if (!badgeCode.isNullOrBlank()) {
                        FlagBadge(countryCode = badgeCode, size = if (compact) 24.dp else 26.dp)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = ipText ?: if (connected && netInfo.loading)
                                    stringResource(Res.string.home_ip_loading)
                                else stringResource(Res.string.home_ip_disconnected),
                                fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Default, color = textPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(locationLine, fontSize = 12.sp, color = textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .border(1.dp, cardBorder, CircleShape)
                            .clickable(onClick = onRefreshIp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("↻", fontSize = 17.sp, color = mint)
                    }
                }
            }
        }
    }
}

@Composable
private fun LotusMetric(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
    valueSize: androidx.compose.ui.unit.TextUnit = 15.sp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, fontSize = 11.sp, color = labelColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                value, fontSize = valueSize, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Default, color = valueColor,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LotusFlower(
    size: Dp,
    connected: Boolean,
    busy: Boolean,
    percent: Int?,
    accent: Color,
    petalAlpha: Float,
    motion: MotionPolicy,
    onToggleConnection: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.97f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "lotus-press",
    )
    val spark = remember { Animatable(1f) }

    val breathe = if (motion.allowLoops && (connected || busy)) {
        val transition = rememberInfiniteTransition(label = "lotus-breathe")
        val v by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), RepeatMode.Reverse),
            label = "lotus-breathe-v",
        )
        0.992f + 0.02f * v
    } else 1f
    val twinkle = if (motion.allowLoops) {
        val transition = rememberInfiniteTransition(label = "lotus-twinkle")
        val v by transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Reverse),
            label = "lotus-twinkle-v",
        )
        v
    } else 0.5f

    val centreSize = (size * 0.30f).coerceIn(84.dp, 112.dp)

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = breathe
                    scaleY = breathe
                },
        ) {
            val canvasSize = this.size
            val cx = canvasSize.width / 2f
            val cy = canvasSize.height / 2f
            val r = canvasSize.minDimension / 2f

            // Dotted arc above the flower only (reference): white dots along
            // the top semicircle, outside the petal tips.
            val arcR = r * 0.97f
            var deg = 188.0
            var dotIndex = 0
            while (deg <= 352.0) {
                val rad = deg * PI / 180.0
                val a = (0.45f + 0.5f * ((dotIndex % 3) / 2f) * (0.5f + twinkle * 0.5f)) * petalAlpha
                drawCircle(
                    color = Color(0xFFF0FDF9).copy(alpha = a.coerceIn(0f, 1f)),
                    radius = (r * 0.013f).coerceAtLeast(1.6f),
                    center = Offset(cx + (arcR * cos(rad)).toFloat(), cy + (arcR * sin(rad)).toFloat()),
                )
                deg += 7.5
                dotIndex++
            }

            // Rounded lotus petal pointing up from the centre: wide cubic
            // sides and a quadratic cap over the tip, so the tip is round
            // like the reference instead of a pointed leaf/star point.
            fun petalPath(length: Float, width: Float): Path {
                val base = r * 0.06f
                val tipHalf = width * 0.26f
                return Path().apply {
                    moveTo(cx, cy - base)
                    cubicTo(
                        cx - width, cy - length * 0.28f,
                        cx - width * 0.94f, cy - length * 0.74f,
                        cx - tipHalf, cy - length * 0.96f,
                    )
                    quadraticTo(cx, cy - length * 1.04f, cx + tipHalf, cy - length * 0.96f)
                    cubicTo(
                        cx + width * 0.94f, cy - length * 0.74f,
                        cx + width, cy - length * 0.28f,
                        cx, cy - base,
                    )
                    close()
                }
            }

            // Radial mint gradient: deep teal at the centre, bright mint at
            // the petal tips, whichever way a petal is rotated.
            val outerBrush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0F766E).copy(alpha = petalAlpha),
                    Color(0xFF2FBFA5).copy(alpha = petalAlpha),
                    Color(0xFF6EE7C8).copy(alpha = petalAlpha),
                    Color(0xFFA7F3D0).copy(alpha = petalAlpha),
                ),
                center = Offset(cx, cy),
                radius = r * 0.92f,
            )
            val innerBrush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF14B8A6).copy(alpha = 0.95f * petalAlpha),
                    Color(0xFF5EEAD4).copy(alpha = 0.95f * petalAlpha),
                    Color(0xFFCCFBF1).copy(alpha = 0.95f * petalAlpha),
                ),
                center = Offset(cx, cy),
                radius = r * 0.68f,
            )
            val petalStroke = Color(0xFF0B4F45).copy(alpha = 0.28f * petalAlpha)

            // Outer ring: 8 broad rounded petals (reference count).
            val outerPetal = petalPath(length = r * 0.90f, width = r * 0.32f)
            for (i in 0 until 8) {
                withTransform({ rotate(degrees = i * 45f, pivot = Offset(cx, cy)) }) {
                    drawPath(outerPetal, outerBrush)
                    drawPath(outerPetal, petalStroke, style = Stroke(width = 1.2f))
                }
            }
            // Inner ring: 8 shorter, paler petals offset by half a step.
            val innerPetal = petalPath(length = r * 0.66f, width = r * 0.25f)
            for (i in 0 until 8) {
                withTransform({ rotate(degrees = i * 45f + 22.5f, pivot = Offset(cx, cy)) }) {
                    drawPath(innerPetal, innerBrush)
                    drawPath(innerPetal, petalStroke, style = Stroke(width = 1f))
                }
            }

            // Tiny gold speckles around the centre button (reference).
            var speckleDeg = 0.0
            while (speckleDeg < 360.0) {
                val rad = speckleDeg * PI / 180.0
                val speckleR = r * 0.345f
                drawCircle(
                    color = Color(0xFFD9B45B).copy(alpha = 0.75f * petalAlpha),
                    radius = (r * 0.009f).coerceAtLeast(1.2f),
                    center = Offset(
                        cx + (speckleR * cos(rad)).toFloat(),
                        cy + (speckleR * sin(rad)).toFloat(),
                    ),
                )
                speckleDeg += 24.0
            }

            // Press spark ring (React Bits click-spark concept, single ring).
            if (spark.value < 1f) {
                drawCircle(
                    color = accent.copy(alpha = (1f - spark.value) * 0.7f),
                    radius = r * (0.38f + 0.5f * spark.value),
                    center = Offset(cx, cy),
                    style = Stroke(width = 3f),
                )
            }
        }

        // Centre connect button: bright teal disc (also when idle, like the
        // reference), thin gold ring, power icon + label.
        Box(
            modifier = Modifier
                .size(centreSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .shadow(18.dp, CircleShape)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        if (connected || busy) {
                            listOf(Color(0xFF5EEAD4), Color(0xFF14B8A6), Color(0xFF0F766E))
                        } else {
                            listOf(Color(0xFF2DD4BF), Color(0xFF14957F), Color(0xFF0B5A4E))
                        },
                    ),
                )
                .border(2.dp, Color(0xFFD9B45B).copy(alpha = 0.9f), CircleShape)
                .clickable(interactionSource = interaction, indication = null) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (!motion.isOff) {
                        scope.launch {
                            spark.snapTo(0f)
                            spark.animateTo(1f, tween(480, easing = LinearEasing))
                        }
                    }
                    onToggleConnection()
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(Res.drawable.ic_power),
                    contentDescription = null,
                    tint = Color(0xFF04211B),
                    modifier = Modifier.size(centreSize * if (percent != null) 0.22f else 0.27f),
                )
                Text(
                    text = if (connected || busy) "قطع" else "اتصال",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF04211B),
                    maxLines = 1,
                )
                if (percent != null) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "$percent%",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Default,
                            color = Color(0xFF04211B),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
