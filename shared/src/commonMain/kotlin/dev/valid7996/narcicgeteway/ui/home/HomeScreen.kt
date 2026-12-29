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
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_copy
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
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.shared.resources.nav_logs
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.components.NrgBadge
import dev.valid7996.narcicgeteway.ui.components.NrgInsetDivider
import dev.valid7996.narcicgeteway.ui.components.nrgPressScale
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
import dev.valid7996.narcicgeteway.ui.theme.pingSoftTint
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
 * Primary Narcic Gateway connection workspace (4.4.0).
 *
 * Keeps every behaviour of the previous version — tinted header with logs, full-bleed twin anime
 * window artwork (or a custom gallery photo with scrim), the circular Connect orb straddling the
 * hero seam with the glowing `+` beams behind it, status + session timer, the active-server card,
 * the Ping / Download / Upload card, the exit-IP card, and the logs sheet — and restyles them on
 * the shared 20dp cards, 12dp icon tiles, monospace `ltrIsolate` metrics and hairline dividers.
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val compactScreen = maxWidth < 360.dp || maxHeight < 660.dp
        val heroArtHeight = if (compactScreen) 186.dp else 214.dp
        val orbOuterSize = if (compactScreen) 108.dp else 118.dp
        val orbInnerSize = if (compactScreen) 86.dp else 96.dp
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

                    HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)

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
                        countryCode = activeCountryCode,
                    )

                    Spacer(Modifier.height(12.dp))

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
                        .padding(horizontal = 16.dp, vertical = 14.dp),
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

/** Tinted header: app name, live status chip, and the logs shortcut. */
@Composable
private fun HomeTopHeader(
    state: ConnectionState,
    palette: NaturalPalette,
    motion: MotionPolicy,
    onOpenLogs: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }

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
    val chipText = when (state) {
        ConnectionState.Connected -> stringResource(Res.string.home_status_connected)
        ConnectionState.Connecting, ConnectionState.Reconnecting -> stringResource(Res.string.home_status_connecting)
        ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
        ConnectionState.Error -> stringResource(Res.string.home_status_ready)
        ConnectionState.Idle -> stringResource(Res.string.home_status_ready)
    }
    val chipColor = when (state) {
        ConnectionState.Connected -> palette.onAccentSoft to palette.accentSoft
        ConnectionState.Connecting, ConnectionState.Reconnecting -> palette.warning to palette.warningSoft
        else -> palette.textSecondary to palette.chipBg
    }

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
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )

            Spacer(Modifier.width(10.dp))

            NrgBadge(text = chipText, color = chipColor.first, soft = chipColor.second)

            Spacer(Modifier.width(10.dp))

            Box(
                modifier = Modifier
                    .size(36.dp)
                    .nrgPressScale(interaction, pressedScale = 0.92f)
                    .clip(CircleShape)
                    .background(palette.cardSurface.copy(alpha = if (palette.isDark) 0.6f else 0.7f))
                    .clickable(interactionSource = interaction, indication = null) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenLogs()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_description),
                    contentDescription = stringResource(Res.string.nav_logs),
                    tint = palette.textSecondary,
                    modifier = Modifier.size(19.dp),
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
    countryCode: String? = null,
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
            // Soft fade into the canvas so the artwork meets the orb seam without a hard edge.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroArtHeight * 0.35f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0f to palette.bgCanvas.copy(alpha = 0f),
                            1f to palette.bgCanvas.copy(alpha = 0.85f),
                        ),
                    ),
            )
        }

        DesignHeroElement(palette = palette, countryCode = countryCode, modifier = Modifier.fillMaxSize())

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
            .nrgPressScale(interaction, pressedScale = 0.94f)
            .shadow(
                elevation = if (isConnected) 16.dp else if (palette.isDark) 14.dp else 10.dp,
                shape = CircleShape,
                ambientColor = if (isConnected) palette.accent else Color.Black,
                spotColor = if (isConnected) palette.accent else Color.Black,
            )
            .clip(CircleShape)
            .background(outerHostColor),
        contentAlignment = Alignment.Center,
    ) {
        // Outer progress/status ring: track only while busy, otherwise a crisp status ring
        Canvas(modifier = Modifier.size(outerSize - 8.dp)) {
            val stroke = 3.5.dp.toPx()
            val inset = stroke / 2f
            if (isBusy) {
                drawArc(
                    color = palette.cardSecondary,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke),
                )
            }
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
                    role = androidx.compose.ui.semantics.Role.Button,
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_power),
                contentDescription = stringResource(Res.string.home_status_connected),
                tint = when {
                    isConnected -> palette.onAccent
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
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = if (ui.state == ConnectionState.Error) palette.danger else palette.textPrimary,
                maxLines = 2,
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
private fun HomeCardFrame(
    palette: NaturalPalette,
    motion: MotionPolicy,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .nrgPressScale(interaction, pressedScale = 0.985f, enabled = onClick != null)
            .then(if (palette.isDark) Modifier else Modifier.border(1.dp, palette.hairline, RoundedCornerShape(20.dp)))
            .clip(RoundedCornerShape(20.dp))
            .then(
                if (onClick != null) {
                    Modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        shape = RoundedCornerShape(20.dp),
        color = palette.cardSurface,
    ) {
        content()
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

    HomeCardFrame(palette = palette, motion = motion, onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!countryCode.isNullOrBlank()) {
                FlagBadge(countryCode = countryCode, size = 26.dp, bordered = true)
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_bolt),
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                val subtitle = lockedNote?.takeIf { it.isNotBlank() } ?: configDetail?.takeIf { it.isNotBlank() }
                Text(
                    text = subtitle ?: stringResource(Res.string.home_change_server),
                    fontSize = 12.sp,
                    color = if (subtitle != null) palette.textSecondary else palette.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(Res.string.home_change_server),
                    fontSize = 12.sp,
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
    val dlRate = formatRate(ui.downloadBps)
    val ulRate = formatRate(ui.uploadBps)

    val testInteraction = remember { MutableInteractionSource() }

    HomeCardFrame(palette = palette, motion = motion) {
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
                        // Latency pill tinted by real ping
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(palette.pingSoftTint(if (pingLoading || pingMs == null || pingMs <= 0) null else pingMs))
                                .border(1.dp, palette.hairline, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = when {
                                    pingLoading -> "…"
                                    pingMs != null && pingMs > 0 -> ltrIsolate("$pingMs ms")
                                    else -> "—"
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = if (pingMs != null && pingMs > 0 && !pingLoading) palette.pingTint(pingMs) else palette.textSecondary,
                                maxLines = 1,
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .nrgPressScale(testInteraction, pressedScale = 0.9f)
                                .clip(CircleShape)
                                .background(palette.chipBg)
                                .clickable(interactionSource = testInteraction, indication = null, onClick = onRefreshPing),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (pingLoading) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = palette.accent,
                                )
                            } else {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_bolt),
                                    contentDescription = stringResource(Res.string.home_ping_test_btn),
                                    tint = palette.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                NrgInsetDivider(insetStart = 14.dp, insetEnd = 14.dp, palette = palette)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                TrafficHalfCell(
                    label = stringResource(Res.string.home_download_label),
                    arrow = "↓",
                    rate = ltrIsolate("${dlRate.first} ${dlRate.second}"),
                    total = ltrIsolate(formatBytes(ui.totalDownload)),
                    palette = palette,
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .width(0.5.dp)
                        .fillMaxHeight()
                        .background(palette.divider),
                )

                TrafficHalfCell(
                    label = stringResource(Res.string.home_upload_label),
                    arrow = "↑",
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
    arrow: String,
    rate: String,
    total: String,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = arrow,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = palette.accent,
            )
            Text(
                text = label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = rate,
            fontSize = 15.sp,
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
    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
    val copyInteraction = remember { MutableInteractionSource() }
    val refreshInteraction = remember { MutableInteractionSource() }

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

    HomeCardFrame(palette = palette, motion = motion) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val badgeCode = netInfo.countryCode ?: fallbackCountryCode
            if (!badgeCode.isNullOrBlank()) {
                FlagBadge(countryCode = badgeCode, size = 26.dp, bordered = true)
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.chipBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "IP",
                        fontSize = 11.sp,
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
                    color = if (ipText != null) palette.textPrimary else palette.textSecondary,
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
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .nrgPressScale(copyInteraction, pressedScale = 0.9f, enabled = valueToCopy.isNotBlank())
                    .clip(CircleShape)
                    .background(if (ipText != null) palette.accentSoft else palette.chipBg)
                    .clickable(
                        interactionSource = copyInteraction,
                        indication = null,
                        enabled = valueToCopy.isNotBlank(),
                    ) {
                        if (ipText != null) onCopyIp(ipText) else if (valueToCopy.isNotBlank()) onCopyIp(valueToCopy)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(Res.string.action_copy),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (ipText != null) palette.onAccentSoft else palette.textSecondary,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .nrgPressScale(refreshInteraction, pressedScale = 0.9f)
                    .clip(CircleShape)
                    .background(palette.chipBg)
                    .clickable(interactionSource = refreshInteraction, indication = null, onClick = onRefreshIp),
                contentAlignment = Alignment.Center,
            ) {
                if (netInfo.loading) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = palette.accent,
                    )
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_sync),
                        contentDescription = stringResource(Res.string.home_ip_loading),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
