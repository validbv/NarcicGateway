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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_connect
import dev.valid7996.narcicgeteway.shared.resources.action_copy
import dev.valid7996.narcicgeteway.shared.resources.action_disconnect
import dev.valid7996.narcicgeteway.shared.resources.anime_window_day
import dev.valid7996.narcicgeteway.shared.resources.anime_window_night
import dev.valid7996.narcicgeteway.shared.resources.app_name
import dev.valid7996.narcicgeteway.shared.resources.home_change_server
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
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.platform.decodeImageBitmap
import dev.valid7996.narcicgeteway.ui.servers.cleanProfileName
import dev.valid7996.narcicgeteway.ui.settings.LogSheet
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.pingTint
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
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
    lockedNote: String? = null,
    activeLocked: Boolean = false,
    @Suppress("UNUSED_PARAMETER") activeExpiresAt: Long? = null,
    activeCountryCode: String? = null,
    activePingMs: Int? = null,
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

    if (settings.homeTheme == HomeTheme.Blue) {
        BlueLightHome(
            ui = ui,
            configName = activeConfigName,
            countryCode = activeCountryCode,
            pingMs = displayPingMs,
            contentPadding = contentPadding,
            onToggleConnection = onToggleConnection,
            onBrowseConfigs = onBrowseConfigs,
        )
        return
    }
    if (settings.homeTheme == HomeTheme.NeonParticle) {
        NeonParticleHome(
            ui = ui,
            configName = activeConfigName,
            countryCode = activeCountryCode,
            pingMs = displayPingMs,
            contentPadding = contentPadding,
            onToggleConnection = onToggleConnection,
            onBrowseConfigs = onBrowseConfigs,
        )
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
                        heroArtHeight = heroArtHeight,
                        orbOuterSize = orbOuterSize,
                        orbInnerSize = orbInnerSize,
                        onToggleConnection = onToggleConnection,
                    )

                    Spacer(Modifier.height(10.dp))

                    ConnectionStatusBanner(
                        ui = ui,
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
                startAngle = spinAngle,
                sweepAngle = if (isBusy) 140f else 360f,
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
            Icon(
                painter = painterResource(Res.drawable.ic_power),
                contentDescription = null,
                tint = when {
                    isConnected -> Color.White
                    state == ConnectionState.Error -> palette.danger
                    else -> palette.accent
                },
                modifier = Modifier.size(innerSize * 0.38f),
            )
        }
    }
}

@Composable
private fun ConnectionStatusBanner(
    ui: ConnectionUiState,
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
        ConnectionState.Connecting, ConnectionState.Reconnecting -> stringResource(Res.string.home_status_connecting)
        ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
        ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.home_status_ready)
        ConnectionState.Idle -> stringResource(Res.string.home_status_ready)
    }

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

        Text(
            text = ltrIsolate(formatSessionHms(ui.elapsedSeconds)),
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = palette.textSecondary,
            maxLines = 1,
        )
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
 * Second home theme ("Neon Particle"): black canvas matching the approved design —
 * NarcicGateway wordmark top-start, status + large session timer, upload/download
 * rates under the timer, a glowing lime power button wrapped in a dense white
 * particle torus (Compose Canvas, no external assets) and a server pill with flag,
 * signal bars and real ping. Same data and actions as the classic home.
 *
 * Timer/rates deliberately avoid FontFamily.Monospace and ltrIsolate(): on the
 * device the monospace face rendered "00:00:00" as tofu diamonds. Default face
 * inside an LTR layout provider renders the digits correctly in RTL locales.
 */
@Composable
private fun NeonParticleHome(
    ui: ConnectionUiState,
    configName: String?,
    countryCode: String?,
    pingMs: Int?,
    contentPadding: PaddingValues,
    onToggleConnection: () -> Unit,
    onBrowseConfigs: () -> Unit,
) {
    val motion = LocalMotionPolicy.current
    val lime = Color(0xFFD8F34E)
    val connected = ui.state == ConnectionState.Connected
    val connecting = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting
    val accent by animateColorAsState(
        targetValue = when {
            connected -> lime
            connecting -> Color(0xFFE8D44D)
            ui.state == ConnectionState.Error -> Color(0xFFFF5A5A)
            else -> Color(0xFFA8C93A)
        },
        animationSpec = motion.easeSpec(220, 140),
        label = "neon-accent",
    )
    val transition = rememberInfiniteTransition(label = "neon-ring")
    val rotationRaw by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (connecting) 2600 else 16000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "neon-rotation",
    )
    val pulseRaw by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "neon-pulse",
    )
    // Reduced-motion / battery-saver: ring rests static, glow steady (gentler, not gone).
    val rotation = if (motion.allowLoops) rotationRaw else 0f
    val pulse = if (motion.allowLoops) pulseRaw else 0.5f
    // Press feedback: scale 0.97, ease-out, interruptible (retargets mid-press).
    val powerInteraction = remember { MutableInteractionSource() }
    val powerPressed by powerInteraction.collectIsPressedAsState()
    val powerScale by animateFloatAsState(
        targetValue = if (powerPressed && !motion.isOff) 0.97f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "neon-power-press",
    )
    // React Bits "click spark / magic rings" concept, adapted: one expanding
    // ring + short rays on press. Single Animatable, alpha/transform only.
    val spark = remember { Animatable(1f) }
    LaunchedEffect(powerPressed) {
        if (powerPressed && !motion.isOff) {
            spark.snapTo(0f)
            spark.animateTo(1f, tween(480, easing = LinearEasing))
        }
    }
    val statusText = when {
        connected -> stringResource(Res.string.home_status_connected)
        connecting -> stringResource(Res.string.home_status_connecting)
        ui.state == ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
        ui.state == ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.home_status_ready)
        else -> stringResource(Res.string.home_status_ready)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .padding(bottom = contentPadding.calculateBottomPadding())
            .padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(14.dp))
        // Wordmark row (design top bar, no PRO crown — Narcic has no paid tier).
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "N",
                    color = lime,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "NarcicGateway",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        // Status + big timer, design-style: status at the start, timer large beside it.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(if (connected) Color(0xFF2ECC40) else Color(0xFF3A3A3A)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (connected) "✓" else "•",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = statusText,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(14.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = formatSessionHms(ui.elapsedSeconds),
                    color = Color.White,
                    fontSize = 46.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Default,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        // Upload / download under the timer, arrows + big value + unit.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NeonRate("↑", stringResource(Res.string.home_upload_label), formatRate(ui.uploadBps))
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(44.dp)
                        .background(Color(0xFF2C2C2E)),
                )
                NeonRate("↓", stringResource(Res.string.home_download_label), formatRate(ui.downloadBps))
            }
        }

        Spacer(Modifier.weight(1f))

        Box(contentAlignment = Alignment.Center) {
            // Dense white/gray particle torus, wavy like the design. Particle
            // geometry is precomputed once; per frame only a canvas rotation
            // (transform) + glow alpha change — no seed/trig work per particle.
            val particles = remember {
                List(3200) { i ->
                    var seed = (i + 1) * 2654435761L
                    seed = seed xor (seed ushr 13)
                    seed *= 1274126177L
                    seed = seed xor (seed ushr 16)
                    val jitter = ((seed ushr 8) % 10000L).toFloat() / 10000f
                    val jitter2 = ((seed ushr 24) % 10000L).toFloat() / 10000f
                    val angleDeg = i * 360f / 3200
                    val wave = sin(angleDeg * 3f * PI.toFloat() / 180f)
                    val wave2 = sin(angleDeg * 7f * PI.toFloat() / 180f)
                    val band = (jitter2 - 0.5f) * 0.42f + wave * 0.045f + wave2 * 0.02f
                    val core = 1f - kotlin.math.abs(band) * 2.2f
                    val alpha = ((0.10f + jitter * 0.85f) * core.coerceIn(0.15f, 1f))
                        .coerceIn(0f, 1f)
                    floatArrayOf(angleDeg, 1f + band, alpha, 0.9f + jitter * 2.0f, jitter * 6.283f, if (jitter2 > 0.93f) 1f else 0f)
                }
            }
            Canvas(modifier = Modifier.size(348.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.375f
                val ringAlpha = if (connected || connecting) 1f else 0.8f
                withTransform({ rotate(rotation * 0.35f, center) }) {
                    for (pt in particles) {
                        val rad = pt[0] * PI.toFloat() / 180f
                        // Organic breathing wave + twinkle (React Bits Particles/
                        // Galaxy concept): radius and alpha vary per particle.
                        val breathe = 1f + 0.022f * sin(rad * 3f + pulse * 6.283f)
                        val radius = baseRadius * pt[1] * breathe
                        val twinkle = 0.72f + 0.28f * sin(pt[4] + pulse * 12.566f)
                        drawCircle(
                            color = (if (pt[5] > 0.5f) accent else Color.White)
                                .copy(alpha = (pt[2] * ringAlpha * twinkle).coerceIn(0f, 1f)),
                            radius = pt[3] * (0.85f + 0.3f * twinkle),
                            center = Offset(
                                center.x + cos(rad) * radius,
                                center.y + sin(rad) * radius,
                            ),
                        )
                    }
                }
                // Lime glow behind the button.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.55f + pulse * 0.20f),
                            accent.copy(alpha = 0.18f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = baseRadius * 0.95f,
                    ),
                    radius = baseRadius * 0.95f,
                    center = center,
                )
                if (spark.value < 1f) {
                    val t = spark.value
                    val fade = (1f - t) * (1f - t)
                    drawCircle(
                        color = accent.copy(alpha = 0.55f * fade),
                        radius = baseRadius * (0.72f + t * 0.55f),
                        center = center,
                        style = Stroke(width = 3f),
                    )
                    for (k in 0 until 12) {
                        val a = k * PI.toFloat() / 6f
                        val r0 = baseRadius * (0.78f + t * 0.35f)
                        val r1 = r0 + baseRadius * 0.16f * fade
                        drawLine(
                            color = accent.copy(alpha = 0.8f * fade),
                            start = Offset(center.x + cos(a) * r0, center.y + sin(a) * r0),
                            end = Offset(center.x + cos(a) * r1, center.y + sin(a) * r1),
                            strokeWidth = 3f,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(184.dp)
                    .graphicsLayer { scaleX = powerScale; scaleY = powerScale }
                    .shadow(36.dp, CircleShape, ambientColor = accent, spotColor = accent)
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xFFF2FF9A),
                                accent,
                                accent.copy(alpha = 0.85f),
                            ),
                        ),
                    )
                    .clickable(
                        interactionSource = powerInteraction,
                        indication = null,
                    ) { onToggleConnection() },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_power),
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(58.dp),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = when {
                            connected -> stringResource(Res.string.action_disconnect)
                            connecting -> stringResource(Res.string.home_status_connecting)
                            else -> stringResource(Res.string.action_connect)
                        },
                        color = Color.Black,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        // Server pill: round flag, name, signal bars + ping, chevron.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(Color(0xFF1C1C1E))
                .clickable { onBrowseConfigs() }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!countryCode.isNullOrBlank()) {
                Box(
                    modifier = Modifier.size(42.dp).clip(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    FlagBadge(countryCode = countryCode, size = 42.dp)
                }
                Spacer(Modifier.width(12.dp))
            }
            Text(
                text = configName?.let(::cleanProfileName)
                    ?: stringResource(Res.string.home_server_placeholder),
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (pingMs != null && pingMs > 0) {
                val bars = when {
                    pingMs < 120 -> 4
                    pingMs < 250 -> 3
                    pingMs < 450 -> 2
                    else -> 1
                }
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (b in 1..4) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height((5 + b * 3).dp)
                                .clip(RoundedCornerShape(1.dp))
                                .background(if (b <= bars) Color(0xFF2ECC40) else Color(0xFF3A3A3A)),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "$pingMs ms",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Default,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
            Icon(
                painter = painterResource(Res.drawable.ic_chevron_right),
                contentDescription = null,
                tint = Color(0xFF8E8E93),
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun NeonRate(arrow: String, label: String, rate: Pair<String, String>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = arrow, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(text = label, color = Color(0xFFB0B0B5), fontSize = 13.sp, maxLines = 1)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = rate.first,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Default,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = rate.second,
                    color = Color(0xFFB0B0B5),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Default,
                    maxLines = 1,
                )
            }
        }
    }
}
/**
 * Third home theme ("Blue"): sky-blue gradient, large white session timer,
 * glossy blue power button with thick white ring overlapping a white sheet,
 * and a large blue gradient server card (side cards peeking) with live
 * download/upload inside the card. Presentation only; same data/actions as
 * classic. No paid-subscription UI.
 *
 * Timer/rates avoid FontFamily.Monospace and ltrIsolate(): on device that
 * rendered the timer as tofu diamonds with a stray Persian digit. Default
 * face inside an LTR layout provider renders Latin digits correctly.
 */
@Composable
private fun BlueLightHome(
    ui: ConnectionUiState,
    configName: String?,
    countryCode: String?,
    pingMs: Int?,
    contentPadding: PaddingValues,
    onToggleConnection: () -> Unit,
    onBrowseConfigs: () -> Unit,
) {
    val motion = LocalMotionPolicy.current
    val blue = Color(0xFF2E9BF0)
    val connected = ui.state == ConnectionState.Connected
    val connecting = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting
    val accent by animateColorAsState(
        targetValue = when {
            connected -> blue
            connecting -> Color(0xFF64B5F6)
            ui.state == ConnectionState.Error -> Color(0xFFE53935)
            else -> Color(0xFF7FC4F5)
        },
        animationSpec = motion.easeSpec(220, 140),
        label = "blue-accent",
    )
    // Press feedback: scale 0.97, ease-out, interruptible.
    val powerInteraction = remember { MutableInteractionSource() }
    val powerPressed by powerInteraction.collectIsPressedAsState()
    val powerScale by animateFloatAsState(
        targetValue = if (powerPressed && !motion.isOff) 0.97f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "blue-power-press",
    )
    // React Bits "Aurora / Soft Aurora" concept, adapted: slow drifting
    // radial glows behind the power button (alpha/offset only, no shader).
    val auroraTransition = rememberInfiniteTransition(label = "blue-aurora")
    val auroraRaw by auroraTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.283f,
        animationSpec = infiniteRepeatable(
            animation = tween(9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "blue-aurora-phase",
    )
    val auroraPhase = if (motion.allowLoops) auroraRaw else 0f
    val spark = remember { Animatable(1f) }
    LaunchedEffect(powerPressed) {
        if (powerPressed && !motion.isOff) {
            spark.snapTo(0f)
            spark.animateTo(1f, tween(480, easing = LinearEasing))
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF7EC8F7), Color(0xFF4FA8EC), Color(0xFF3D8FE0)),
                ),
            )
            .statusBarsPadding()
            .padding(bottom = contentPadding.calculateBottomPadding()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(34.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = formatSessionHms(ui.elapsedSeconds),
                color = Color.White,
                fontSize = 58.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = FontFamily.Default,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                connected -> stringResource(Res.string.home_status_connected)
                connecting -> stringResource(Res.string.home_status_connecting)
                ui.state == ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
                ui.state == ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() }
                    ?: stringResource(Res.string.home_status_ready)
                else -> stringResource(Res.string.home_status_ready)
            },
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(26.dp))

        // Sheet fills the lower half; the power button overlaps its top edge.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 78.dp)
                    .clip(RoundedCornerShape(topStart = 40.dp, topEnd = 40.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFF4F9FE), Color(0xFFE8F3FD), Color(0xFFB9D9F8)),
                        ),
                    )
                    .padding(top = 96.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Server cards row: side cards peeking, big gradient card center.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(238.dp)
                                .clip(RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFFBFE6FB), Color(0xFF8FCBF5)),
                                    ),
                                ),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(262.dp)
                                .shadow(18.dp, RoundedCornerShape(24.dp), ambientColor = blue, spotColor = blue)
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF8ED8F8), Color(0xFF3FA9E8), Color(0xFF2B7FE0)),
                                    ),
                                )
                                .clickable { onBrowseConfigs() }
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!countryCode.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier.size(38.dp).clip(CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        FlagBadge(countryCode = countryCode, size = 38.dp)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(
                                    text = configName?.let(::cleanProfileName)
                                        ?: stringResource(Res.string.home_server_placeholder),
                                    color = Color.White,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(if (connected) Color(0xFF2ECC40) else Color(0xFFB0BEC5)),
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = buildString {
                                    if (!countryCode.isNullOrBlank()) append(countryCode.uppercase())
                                    if (pingMs != null && pingMs > 0) {
                                        if (isNotEmpty()) append("  |  ")
                                        append("$pingMs ms")
                                    }
                                }.ifBlank { statusLabelForBlue(ui) },
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Default,
                                maxLines = 1,
                            )
                            Spacer(Modifier.weight(1f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                BlueCardRate("↓", stringResource(Res.string.home_download_label), formatRate(ui.downloadBps))
                                BlueCardRate("↑", stringResource(Res.string.home_upload_label), formatRate(ui.uploadBps))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height(238.dp)
                                .clip(RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFFBFE6FB), Color(0xFF8FCBF5)),
                                    ),
                                ),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.55f))
                        .clickable { onBrowseConfigs() }
                        .padding(horizontal = 22.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.home_change_server),
                        color = Color(0xFF5B7C99),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(300.dp),
            ) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val drift = size.minDimension * 0.10f
                val blobs = listOf(
                    Triple(Color(0xFF7FF5E8), cos(auroraPhase), sin(auroraPhase)),
                    Triple(Color(0xFFB388FF), cos(auroraPhase + 2.1f), sin(auroraPhase + 2.1f)),
                    Triple(Color(0xFF64B5F6), cos(auroraPhase + 4.2f), sin(auroraPhase + 4.2f)),
                )
                for ((col, dx, dy) in blobs) {
                    val bc = Offset(c.x + dx * drift, c.y + dy * drift * 0.6f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(col.copy(alpha = 0.38f), Color.Transparent),
                            center = bc,
                            radius = size.minDimension * 0.42f,
                        ),
                        radius = size.minDimension * 0.42f,
                        center = bc,
                    )
                }
                if (spark.value < 1f) {
                    val t = spark.value
                    val fade = (1f - t) * (1f - t)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.7f * fade),
                        radius = size.minDimension * (0.27f + t * 0.20f),
                        center = c,
                        style = Stroke(width = 3f),
                    )
                }
            }

            // Glossy blue power button, thick white ring, overlapping the sheet.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .size(156.dp)
                    .graphicsLayer { scaleX = powerScale; scaleY = powerScale }
                    .shadow(28.dp, CircleShape, ambientColor = blue, spotColor = blue)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(
                        interactionSource = powerInteraction,
                        indication = null,
                    ) { onToggleConnection() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(118.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF9ADCFB),
                                    accent,
                                    Color(0xFF1E6FE0),
                                ),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_power),
                        contentDescription = null,
                        tint = Color(0xFF8FF5F0),
                        modifier = Modifier.size(52.dp),
                    )
                }
            }
        }
    }
}

private fun statusLabelForBlue(ui: ConnectionUiState): String =
    if (ui.state == ConnectionState.Connected) "Connected" else "Ready"

@Composable
private fun BlueCardRate(arrow: String, label: String, rate: Pair<String, String>) {
    Column {
        Text(
            text = "$arrow $label",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 13.sp,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = rate.first,
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Default,
                maxLines = 1,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = rate.second,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Default,
                maxLines = 1,
            )
        }
    }
}
