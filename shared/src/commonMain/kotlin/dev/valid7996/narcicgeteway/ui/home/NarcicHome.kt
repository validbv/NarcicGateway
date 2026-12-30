package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.net.NetworkInfo
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.home_download_label
import dev.valid7996.narcicgeteway.shared.resources.home_server_placeholder
import dev.valid7996.narcicgeteway.shared.resources.home_status_connected
import dev.valid7996.narcicgeteway.shared.resources.home_status_connecting
import dev.valid7996.narcicgeteway.shared.resources.home_status_ready
import dev.valid7996.narcicgeteway.shared.resources.home_status_stopping
import dev.valid7996.narcicgeteway.shared.resources.home_upload_label
import dev.valid7996.narcicgeteway.shared.resources.ic_power
import dev.valid7996.narcicgeteway.shared.resources.narcic_flower
import dev.valid7996.narcicgeteway.shared.resources.narcic_logo
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.connection.ConnectionUiState
import dev.valid7996.narcicgeteway.ui.format.formatBytes
import dev.valid7996.narcicgeteway.ui.format.formatRate
import dev.valid7996.narcicgeteway.ui.format.ltrIsolate
import dev.valid7996.narcicgeteway.ui.servers.cleanProfileName
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.estedadFamily
import dev.valid7996.narcicgeteway.ui.theme.interFamily
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.launch
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// Obsidian & Warm Gold palette matching the approved Narcic dashboard reference.
private val NarcicBg = Color(0xFF000000)
private val NarcicCardTop = Color(0xFF0B0B09)
private val NarcicCardBottom = Color(0xFF050504)
private val NarcicBorder = Color(0xFF232018)
private val NarcicBorderHighlight = Color(0xFF332E22)
private val NarcicDivider = Color(0xFF211F1A)
private val NarcicTextPrimary = Color(0xFFF6F3EB)
private val NarcicTextSecondary = Color(0xFF938E82)
private val NarcicTextMuted = Color(0xFF6E6A60)
private val NarcicGold = Color(0xFFE5B457)
private val NarcicGoldBright = Color(0xFFF8DB8E)
private val NarcicGoldDeep = Color(0xFFB88027)
private val NarcicError = Color(0xFFDF6B57)

/**
 * Narcic (نرگس) obsidian-black & gold home dashboard.
 *
 * Mirrors the approved reference layout:
 * - Serif "Narcic" wordmark + delicate daffodil logo left, shield-check button right
 * - Dark glass dashboard card reusing Theme 3's real world map (`files/world_countries.txt`)
 *   re-colored in obsidian/gold with the connected country's flag and golden pin
 * - Interactive Narcissus (daffodil) flower centerpiece whose saturation, glow, aura,
 *   flowing golden ribbons, base ripples, and progress arc respond dynamically to state
 * - Status label, flanked English security banner, IP address, encryption badge
 * - Bottom country + engine selector pill matching the photo
 */
@Composable
fun NarcicHome(
    ui: ConnectionUiState,
    percent: Int?,
    @Suppress("UNUSED_PARAMETER") connectElapsedSeconds: Int,
    netInfo: NetworkInfo,
    pingMs: Int?,
    pingLoading: Boolean,
    configName: String?,
    configDetail: String?,
    engineName: String?,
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
    val palette = rememberNaturalPalette()
    val inter = interFamily()
    val estedad = estedadFamily()

    val connected = ui.state == ConnectionState.Connected
    val busy = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting
    val isError = ui.state == ConnectionState.Error
    val isStopping = ui.state == ConnectionState.Disconnecting

    val serverName = configName?.takeIf { it.isNotBlank() }?.let(::cleanProfileName)
        ?: stringResource(Res.string.home_server_placeholder)

    val rawCode = if (connected) {
        (netInfo.countryCode ?: countryCode)?.uppercase()
    } else {
        (countryCode ?: netInfo.countryCode)?.uppercase()
    }
    var stableCode by remember { mutableStateOf(rawCode) }
    LaunchedEffect(rawCode) {
        if (!rawCode.isNullOrBlank()) stableCode = rawCode
    }
    val badgeCode = rawCode?.takeIf { it.isNotBlank() } ?: stableCode
    val mapCountryCode = if (connected) badgeCode else null

    val displayCountry = remember(badgeCode, netInfo.country, serverName) {
        resolveCountryDisplayName(badgeCode, netInfo.country, serverName)
    }
    val mapCountryLabel = if (connected) {
        displayCountry
    } else {
        null
    }

    val engineDisplay = remember(engineName, ui.engineLabel, configDetail) {
        val raw = engineName?.takeIf { it.isNotBlank() }
            ?: ui.engineLabel?.takeIf { it.isNotBlank() }
            ?: configDetail?.substringBefore('·')?.trim()
            ?: "VPN"
        shortEngineLabel(raw)
    }

    val encryptionLabel = remember(configDetail, engineDisplay) {
        resolveEncryptionLabel(configDetail, engineDisplay)
    }

    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
    val dl = formatRate(ui.downloadBps)
    val ul = formatRate(ui.uploadBps)
    val totalUsage = formatBytes((ui.totalDownload + ui.totalUpload).coerceAtLeast(0L))

    val accentColor by animateColorAsState(
        targetValue = when {
            connected -> NarcicGold
            busy -> NarcicGoldBright
            isStopping -> Color(0xFFD9A14A)
            isError -> NarcicError
            else -> Color(0xFF7D786C)
        },
        animationSpec = motion.easeSpec(380, 200),
        label = "narcic-accent",
    )

    val topStatusEn = when (ui.state) {
        ConnectionState.Connected -> "CONNECTED"
        ConnectionState.Connecting, ConnectionState.Reconnecting -> "CONNECTING"
        ConnectionState.Disconnecting -> "DISCONNECTING"
        ConnectionState.Error -> "ERROR"
        ConnectionState.Idle -> "DISCONNECTED"
    }

    val mainStatusFa = when (ui.state) {
        ConnectionState.Connected -> stringResource(Res.string.home_status_connected)
        ConnectionState.Connecting, ConnectionState.Reconnecting ->
            ui.stageLabel?.takeIf { it.isNotBlank() }
                ?: stringResource(Res.string.home_status_connecting)
        ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping)
        ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() }
            ?: stringResource(Res.string.home_status_ready)
        ConnectionState.Idle -> stringResource(Res.string.home_status_ready)
    }

    val securityBanner = when (ui.state) {
        ConnectionState.Connected -> "SECURE CONNECTION"
        ConnectionState.Connecting, ConnectionState.Reconnecting -> "ESTABLISHING TUNNEL"
        ConnectionState.Disconnecting -> "CLOSING TUNNEL"
        ConnectionState.Error -> "CONNECTION ERROR"
        ConnectionState.Idle -> "STANDBY"
    }

    // Real world outlines shipped with the app (reused from Theme 3).
    var countries by remember { mutableStateOf<List<ShellCountry>>(emptyList()) }
    LaunchedEffect(Unit) {
        countries = runCatching {
            parseShellCountries(Res.readBytes("files/world_countries.txt").decodeToString())
        }.getOrDefault(emptyList())
    }
    val selectedCountry = remember(countries, mapCountryCode) {
        if (mapCountryCode == null) null
        else countries.firstOrNull { it.code == mapCountryCode }
            ?: countries.firstOrNull { mapCountryCode == "UK" && it.code == "GB" }
            ?: countries.firstOrNull { mapCountryCode == "TW" && it.code == "CN-TW" }
    }
    val originCountry = remember(countries) { countries.firstOrNull { it.code == "IR" } }

    val activeMotion = !motion.isOff
    val pulse = if (motion.allowLoops && (connected || busy)) {
        val t = rememberInfiniteTransition(label = "narcic-map-pulse")
        val v by t.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(if (busy) 1400 else 2600, easing = LinearEasing),
                RepeatMode.Restart,
            ),
            label = "narcic-map-pulse-v",
        )
        v
    } else 0.5f

    // Smooth camera pan & gentle zoom tuned per country size so e.g. NL fills nicely like the photo.
    val targetZoom = remember(selectedCountry) {
        if (selectedCountry == null) 78f
        else {
            val allPts = selectedCountry.polygons.flatten()
            if (allPts.isEmpty()) 64f
            else {
                val dx = allPts.maxOf { it.x } - allPts.minOf { it.x }
                val dy = allPts.maxOf { it.y } - allPts.minOf { it.y }
                (maxOf(dx * 2.2f, dy * 3.1f)).coerceIn(48f, 118f)
            }
        }
    }
    val mapCx by animateFloatAsState(
        targetValue = selectedCountry?.centroid?.x ?: 525f,
        animationSpec = tween(if (activeMotion) 850 else 0, easing = FastOutSlowInEasing),
        label = "narcic-map-cx",
    )
    val mapCy by animateFloatAsState(
        targetValue = selectedCountry?.centroid?.y ?: 118f,
        animationSpec = tween(if (activeMotion) 850 else 0, easing = FastOutSlowInEasing),
        label = "narcic-map-cy",
    )
    val mapZoom by animateFloatAsState(
        targetValue = targetZoom,
        animationSpec = tween(if (activeMotion) 850 else 0, easing = FastOutSlowInEasing),
        label = "narcic-map-zoom",
    )

    val hostDensity = LocalDensity.current
    val timerDensity = remember(hostDensity) {
        Density(hostDensity.density, hostDensity.fontScale.coerceAtMost(1.14f))
    }

    val mapStyle = remember(accentColor) {
        ShellMapStyle(
            showDotGrid = false,
            landFill = Color(0xFF0A0A09),
            landStroke = Color(0xFF2B2A25),
            landStrokeWidth = 1.05f,
            selectedFill = Color(0xFF2E2514),
            selectedStroke = accentColor.copy(alpha = 0.78f),
            selectedStrokeWidth = 1.6f,
            pulseColor = NarcicGold,
            pinOuterColor = NarcicGold,
            pinInnerColor = Color(0xFF1F1606),
            routeColor = NarcicGold,
            showRoute = false,
            showPinTeardrop = true,
            mapLeftFraction = 0.40f,
            mapCenterFraction = 0.74f,
            mapCenterYFraction = 0.41f,
            viewWidthWorldUnits = mapZoom,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NarcicBg),
    ) {
        // Subtle atmospheric radial gold glow across the center behind the flower.
        val auraAlpha by animateFloatAsState(
            targetValue = when {
                connected -> 0.14f
                busy -> 0.17f
                isError -> 0.10f
                else -> 0.03f
            },
            animationSpec = motion.easeSpec(550, 260),
            label = "narcic-bg-aura",
        )
        Canvas(Modifier.fillMaxSize()) {
            val auraColor = if (isError) NarcicError else NarcicGold
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        auraColor.copy(alpha = auraAlpha),
                        auraColor.copy(alpha = auraAlpha * 0.35f),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.52f),
                    radius = size.minDimension * 0.78f,
                ),
                radius = size.minDimension * 0.78f,
                center = Offset(size.width * 0.5f, size.height * 0.52f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ---- Top Header (LTR: Narcic flower logo + serif title left, shield-check right) ----
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(top = 6.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            painter = painterResource(Res.drawable.narcic_logo),
                            contentDescription = "Narcic logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(38.dp),
                        )
                        Text(
                            text = "Narcic",
                            color = NarcicTextPrimary,
                            fontSize = 29.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = FontFamily.Serif,
                            letterSpacing = 0.5.sp,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onOpenLogs),
                        contentAlignment = Alignment.Center,
                    ) {
                        NarcicShieldCheckIcon(
                            color = if (connected) NarcicGold.copy(alpha = 0.92f) else NarcicTextSecondary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // ---- Top Connection Dashboard Card (matches photo + Theme 3 map re-colored) ----
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(NarcicCardTop, NarcicCardBottom),
                        ),
                    )
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                if (connected || busy) NarcicGold.copy(alpha = 0.28f) else NarcicBorderHighlight,
                                NarcicBorder,
                                Color(0xFF171612),
                            ),
                        ),
                        shape = RoundedCornerShape(18.dp),
                    ),
            ) {
                val cardW = maxWidth
                val timerSp = (cardW.value * 0.105f).coerceIn(32f, 44f).sp

                Box(modifier = Modifier.fillMaxWidth()) {
                    // Background world map from Theme 3 re-styled in obsidian/gold + real flag fill.
                    ShellMap(
                        countries = countries,
                        selected = selectedCountry,
                        origin = originCountry,
                        badgeCode = mapCountryCode,
                        centerX = mapCx,
                        centerY = mapCy,
                        pulse = pulse,
                        animate = motion.allowLoops && (connected || busy),
                        palette = palette,
                        style = mapStyle,
                        modifier = Modifier.matchParentSize(),
                    )

                    // Left readability scrim so timer/status stay razor crisp over map lines.
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to Color(0xF2060605),
                                    0.46f to Color(0xCF060605),
                                    0.66f to Color(0x45060605),
                                    0.86f to Color.Transparent,
                                ),
                            ),
                    )

                    // Soft bottom fade behind the 4-column metric bar.
                    Box(
                        Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.58f to Color.Transparent,
                                    0.80f to Color(0xCC060605),
                                    1.0f to Color(0xF5050504),
                                ),
                            ),
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 14.dp),
                    ) {
                        // Top section: left = dot + status + big timer + Persian subtitle; right = map breathing room + country label.
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(accentColor),
                                        )
                                        Text(
                                            text = topStatusEn,
                                            color = if (connected || busy) Color(0xFFD6CBB4) else NarcicTextSecondary,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFamily = inter,
                                            letterSpacing = 2.6.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    CompositionLocalProvider(LocalDensity provides timerDensity) {
                                        Text(
                                            text = narcicTimerText(ui.elapsedSeconds),
                                            color = NarcicTextPrimary,
                                            fontSize = timerSp,
                                            fontWeight = FontWeight.Normal,
                                            fontFamily = inter,
                                            letterSpacing = 1.2.sp,
                                            style = TextStyle(fontFeatureSettings = "tnum"),
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "مدت زمان اتصال",
                                        color = NarcicTextSecondary,
                                        fontSize = 11.5.sp,
                                        fontFamily = estedad,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                // Country label anchored under the map on the right side (just like the photo).
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 68.dp, max = 128.dp)
                                        .padding(bottom = 1.dp),
                                    contentAlignment = Alignment.BottomEnd,
                                ) {
                                    if (!mapCountryLabel.isNullOrBlank()) {
                                        Text(
                                            text = mapCountryLabel,
                                            color = NarcicTextPrimary.copy(alpha = 0.92f),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFamily = estedad,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.End,
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(22.dp))

                        // 4-column metric bar: Ping | Download | Upload | Data Used (exact order of photo).
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NarcicMetricCell(
                                    value = when {
                                        pingLoading -> "…"
                                        pingMs != null && pingMs > 0 -> "$pingMs ms"
                                        else -> "—"
                                    },
                                    label = "پینگ",
                                    icon = NarcicMetricIcon.Ping,
                                    inter = inter,
                                    estedad = estedad,
                                    valueColor = if (connected && pingMs != null && pingMs > 0) NarcicTextPrimary else NarcicTextPrimary.copy(alpha = 0.85f),
                                    onClick = onRefreshPing,
                                    modifier = Modifier.weight(0.95f),
                                )
                                NarcicVerticalHairline()
                                NarcicMetricCell(
                                    value = "${dl.first} ${dl.second}",
                                    label = stringResource(Res.string.home_download_label),
                                    icon = NarcicMetricIcon.Download,
                                    inter = inter,
                                    estedad = estedad,
                                    modifier = Modifier.weight(1.12f),
                                )
                                NarcicVerticalHairline()
                                NarcicMetricCell(
                                    value = "${ul.first} ${ul.second}",
                                    label = stringResource(Res.string.home_upload_label),
                                    icon = NarcicMetricIcon.Upload,
                                    inter = inter,
                                    estedad = estedad,
                                    modifier = Modifier.weight(1.03f),
                                )
                                NarcicVerticalHairline()
                                NarcicMetricCell(
                                    value = totalUsage,
                                    label = "حجم مصرفی",
                                    icon = NarcicMetricIcon.Usage,
                                    inter = inter,
                                    estedad = estedad,
                                    modifier = Modifier.weight(0.98f),
                                )
                            }
                        }
                    }
                }
            }

            // ---- Centerpiece: Interactive Narcic Daffodil Flower ----
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                val flowerSlot = minOf(maxWidth * 0.90f, maxHeight * 0.98f, 326.dp)
                    .coerceAtLeast(160.dp)
                NarcicFlowerButton(
                    size = flowerSlot,
                    connected = connected,
                    busy = busy,
                    isStopping = isStopping,
                    isError = isError,
                    percent = percent,
                    motion = motion,
                    inter = inter,
                    onClick = onToggleConnection,
                )
            }

            // ---- Status + Security Banner + IP + Encryption Pill ----
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = mainStatusFa,
                    color = NarcicTextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = estedad,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(0.76f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(0.8.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color.Transparent, Color(0xFF3A362C)),
                                    ),
                                ),
                        )
                        Text(
                            text = securityBanner,
                            color = if (connected) Color(0xFFACA38E) else if (isError) NarcicError.copy(alpha = 0.85f) else NarcicTextMuted,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = inter,
                            letterSpacing = 2.4.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Box(
                            Modifier
                                .weight(1f)
                                .height(0.8.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF3A362C), Color.Transparent),
                                    ),
                                ),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { if (ipText != null) onCopyIp(ipText) else onRefreshIp() }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    val ipLabel = when {
                        ipText != null -> "آدرس ${ltrIsolate(ipText)}"
                        connected && netInfo.loading -> "در حال دریافت آدرس…"
                        else -> "آدرس متصل نیست"
                    }
                    Text(
                        text = ipLabel,
                        color = NarcicTextSecondary.copy(alpha = 0.92f),
                        fontSize = 12.5.sp,
                        fontFamily = estedad,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(7.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFF0A0A08))
                            .border(
                                1.dp,
                                if (connected) Color(0xFF2F2A1F) else Color(0xFF1F1D18),
                                RoundedCornerShape(50),
                            )
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        NarcicSmallShieldIcon(
                            color = if (connected) NarcicGold.copy(alpha = 0.85f) else NarcicTextSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = encryptionLabel,
                            color = NarcicTextSecondary,
                            fontSize = 11.sp,
                            fontFamily = estedad,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ---- Bottom Country + Engine Selector Pill (exact match to photo) ----
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                val selectorInteraction = remember { MutableInteractionSource() }
                val selectorPressed by selectorInteraction.collectIsPressedAsState()
                val selectorScale by animateFloatAsState(
                    targetValue = if (selectorPressed && !motion.isOff) 0.98f else 1f,
                    animationSpec = motion.easeSpec(motion.pressDurationMs, 90),
                    label = "narcic-selector-scale",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .height(54.dp)
                        .graphicsLayer {
                            scaleX = selectorScale
                            scaleY = selectorScale
                        }
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF0E0D0B), Color(0xFF070706)),
                            ),
                        )
                        .border(1.dp, NarcicBorderHighlight, RoundedCornerShape(20.dp))
                        .clickable(
                            interactionSource = selectorInteraction,
                            indication = null,
                            onClick = onBrowseConfigs,
                        )
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!badgeCode.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .border(1.dp, Color(0xFF2F2C24), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            FlagBadge(countryCode = badgeCode, size = 30.dp)
                        }
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        text = displayCountry.ifBlank { serverName },
                        color = NarcicTextPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = estedad,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 112.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(Color(0xFF2B2820)),
                    )
                    Spacer(Modifier.width(14.dp))
                    NarcicEngineBadge(
                        engineName = engineDisplay,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = engineDisplay,
                        color = NarcicTextPrimary.copy(alpha = 0.94f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = inter,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    NarcicChevronRightIcon(
                        color = NarcicTextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Interactive Narcic Daffodil Flower with dynamic color, aura, ribbons & ripples
// ---------------------------------------------------------------------------

@Composable
private fun NarcicFlowerButton(
    size: Dp,
    connected: Boolean,
    busy: Boolean,
    isStopping: Boolean,
    isError: Boolean,
    percent: Int?,
    motion: MotionPolicy,
    inter: FontFamily,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.94f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "narcic-flower-press",
    )
    val tapSpark = remember { Animatable(1f) }

    // Smoothly transition flower saturation & brightness based on live connection state.
    val targetSaturation = when {
        connected -> 1.12f
        busy -> 0.92f + ((percent ?: 30).coerceIn(0, 100) / 100f) * 0.25f
        isStopping -> 0.72f
        isError -> 0.85f
        else -> 0.42f
    }
    val targetBrightness = when {
        connected -> 1.06f
        busy -> 0.96f + ((percent ?: 25).coerceIn(0, 100) / 100f) * 0.14f
        isStopping -> 0.84f
        isError -> 0.82f
        else -> 0.68f
    }
    val saturation by animateFloatAsState(
        targetValue = targetSaturation,
        animationSpec = motion.easeSpec(620, 260),
        label = "narcic-sat",
    )
    val brightness by animateFloatAsState(
        targetValue = targetBrightness,
        animationSpec = motion.easeSpec(620, 260),
        label = "narcic-bright",
    )
    val glowStrength by animateFloatAsState(
        targetValue = when {
            connected -> 1.0f
            busy -> 0.92f
            isStopping -> 0.55f
            isError -> 0.65f
            else -> 0.18f
        },
        animationSpec = motion.easeSpec(550, 240),
        label = "narcic-glow",
    )
    val glowTint by animateColorAsState(
        targetValue = when {
            connected -> NarcicGold
            busy -> NarcicGoldBright
            isStopping -> Color(0xFFD69A42)
            isError -> NarcicError
            else -> Color(0xFF9C9380)
        },
        animationSpec = motion.easeSpec(520, 240),
        label = "narcic-glow-tint",
    )
    val ribbonProgress by animateFloatAsState(
        targetValue = when {
            connected -> 1f
            busy -> 0.95f
            isStopping -> 0.45f
            isError -> 0.35f
            else -> 0.16f
        },
        animationSpec = motion.easeSpec(600, 260),
        label = "narcic-ribbon-alpha",
    )

    val allowLoops = motion.allowLoops
    val flowPhase = if (allowLoops) {
        val t = rememberInfiniteTransition(label = "narcic-flow")
        val v by t.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(if (busy) 1900 else 5200, easing = LinearEasing),
                RepeatMode.Restart,
            ),
            label = "narcic-flow-v",
        )
        v
    } else 0.35f

    val breathe = if (allowLoops && (connected || busy)) {
        val t = rememberInfiniteTransition(label = "narcic-breathe")
        val v by t.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(if (busy) 1350 else 3400, easing = FastOutSlowInEasing),
                RepeatMode.Reverse,
            ),
            label = "narcic-breathe-v",
        )
        v
    } else 0.5f

    // Subtle dynamic warmth modulation while connecting so the flower genuinely pulses with gold.
    val liveBrightness = brightness + if (busy && allowLoops) (breathe - 0.5f) * 0.12f else 0f
    val liveSaturation = saturation + if (busy && allowLoops) (breathe - 0.5f) * 0.22f else 0f
    val warmR = if (isError) 1.12f else 1f + if (connected || busy) 0.05f else -0.02f
    val warmG = if (isError) 0.84f else 1f + if (connected || busy) 0.01f else -0.01f
    val warmB = if (isError) 0.78f else 1f + if (connected || busy) -0.05f else 0.04f

    val colorFilter = remember(liveSaturation, liveBrightness, warmR, warmG, warmB) {
        val matrix = ColorMatrix().apply {
            setToSaturation(liveSaturation.coerceIn(0f, 1.8f))
            val arr = values
            arr[0] *= liveBrightness * warmR
            arr[1] *= liveBrightness * warmR
            arr[2] *= liveBrightness * warmR
            arr[5] *= liveBrightness * warmG
            arr[6] *= liveBrightness * warmG
            arr[7] *= liveBrightness * warmG
            arr[10] *= liveBrightness * warmB
            arr[11] *= liveBrightness * warmB
            arr[12] *= liveBrightness * warmB
        }
        ColorFilter.colorMatrix(matrix)
    }

    val flowerScale = when {
        busy && allowLoops -> 0.985f + 0.032f * breathe
        connected && allowLoops -> 0.992f + 0.018f * breathe
        else -> 0.985f
    }

    val flowerImageSize = size * 0.76f
    val coronaButtonSize = flowerImageSize * 0.42f

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        // Back layer: golden aura, concentric base ripple rings, and rising silk-light ribbons.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height * 0.50f
            val r = this.size.minDimension * 0.48f

            // Ambient radial halo behind the flower.
            val haloR = r * (0.95f + if (connected || busy) 0.14f * breathe else 0f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowTint.copy(alpha = (0.34f * glowStrength).coerceIn(0f, 0.48f)),
                        NarcicGoldDeep.copy(alpha = (0.16f * glowStrength).coerceIn(0f, 0.24f)),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = haloR,
                ),
                radius = haloR,
                center = Offset(cx, cy),
            )

            // Concentric elliptical ripple rings below the flower (matches the photo!).
            val rippleCy = cy + r * 0.50f
            for (i in 0..3) {
                val expand = if (allowLoops && (connected || busy)) {
                    ((flowPhase + i * 0.25f) % 1f)
                } else {
                    i * 0.25f
                }
                val rx = r * (0.36f + expand * 0.58f)
                val ry = rx * 0.19f
                val alpha = (1f - expand) * (0.28f * glowStrength + 0.06f)
                drawOval(
                    color = glowTint.copy(alpha = alpha.coerceIn(0f, 0.36f)),
                    topLeft = Offset(cx - rx, rippleCy - ry),
                    size = Size(rx * 2f, ry * 2f),
                    style = Stroke(width = (1.1f + (1f - expand) * 1.1f)),
                )
            }

            // Delicate flowing golden silk ribbons rising from the stem and swirling above.
            drawNarcicRibbons(
                cx = cx,
                cy = cy,
                r = r,
                color = glowTint,
                alphaScale = ribbonProgress,
                phase = flowPhase,
                animateComets = allowLoops && (connected || busy),
                vivid = busy,
            )

            // Tap shockwave spark ring.
            if (tapSpark.value < 1f) {
                val s = tapSpark.value
                drawCircle(
                    color = NarcicGoldBright.copy(alpha = (1f - s) * 0.65f),
                    radius = r * (0.28f + 0.62f * s),
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.6f * (1f - s * 0.5f)),
                )
            }
        }

        // Real Narcissus (daffodil) flower artwork with dynamic state ColorMatrix!
        Box(
            modifier = Modifier
                .size(flowerImageSize)
                .graphicsLayer {
                    scaleX = flowerScale * pressScale
                    scaleY = flowerScale * pressScale
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(Res.drawable.narcic_flower),
                contentDescription = "Narcic connect flower",
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // Subtle foreground shimmer arc + center power button right inside the daffodil corona.
        Box(
            modifier = Modifier
                .size(coronaButtonSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(CircleShape)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                ) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (!motion.isOff) {
                        scope.launch {
                            tapSpark.snapTo(0f)
                            tapSpark.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
                        }
                    }
                    onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(this.size.width / 2f, this.size.height / 2f)
                val rad = this.size.minDimension / 2f

                // Soft glowing inner gold core behind the power icon (blends naturally into the cup).
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowTint.copy(alpha = if (connected) 0.58f else if (busy) 0.62f else 0.24f),
                            NarcicGoldDeep.copy(alpha = if (connected || busy) 0.22f else 0.08f),
                            Color.Transparent,
                        ),
                        center = c,
                        radius = rad * 0.92f,
                    ),
                    radius = rad * 0.92f,
                    center = c,
                )

                // Dynamic progress / orbital arc while connecting.
                if (busy) {
                    val arcInset = rad * 0.12f
                    val arcSize = Size(this.size.width - arcInset * 2, this.size.height - arcInset * 2)
                    val topLeft = Offset(arcInset, arcInset)
                    drawArc(
                        color = Color.White.copy(alpha = 0.16f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 3.2f, cap = StrokeCap.Round),
                    )
                    if (percent != null && percent > 0) {
                        val sweep = (percent.coerceIn(2, 100) / 100f) * 360f
                        drawArc(
                            color = NarcicGoldBright,
                            startAngle = -90f + flowPhase * 360f * 0.35f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = 4.2f, cap = StrokeCap.Round),
                        )
                    } else {
                        drawArc(
                            color = NarcicGoldBright,
                            startAngle = flowPhase * 360f,
                            sweepAngle = 98f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = 4.2f, cap = StrokeCap.Round),
                        )
                    }
                }
            }

            if (busy && percent != null) {
                Text(
                    text = "$percent%",
                    color = Color(0xFFFFFDF7),
                    fontSize = (coronaButtonSize.value * 0.22f).coerceIn(13f, 20f).sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = inter,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            } else {
                // Soft glow duplicate + crisp white power icon.
                Icon(
                    painter = painterResource(Res.drawable.ic_power),
                    contentDescription = null,
                    tint = (if (connected || busy) NarcicGoldBright else Color.White)
                        .copy(alpha = if (connected || busy) 0.42f else 0.15f),
                    modifier = Modifier.size(coronaButtonSize * 0.44f),
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_power),
                    contentDescription = "Toggle connection",
                    tint = if (connected || busy) Color(0xFFFFFDF5) else Color(0xFFE5DFD2),
                    modifier = Modifier.size(coronaButtonSize * 0.38f),
                )
            }
        }
    }
}

private fun DrawScope.drawNarcicRibbons(
    cx: Float,
    cy: Float,
    r: Float,
    color: Color,
    alphaScale: Float,
    phase: Float,
    animateComets: Boolean,
    vivid: Boolean,
) {
    // Primary S-curve sweeping from the bottom stem up around the right petal to top-center.
    val stemCurve = Path().apply {
        moveTo(cx - r * 0.08f, cy + r * 1.02f)
        cubicTo(
            cx + r * 0.08f, cy + r * 0.65f,
            cx + r * 0.62f, cy + r * 0.25f,
            cx + r * 0.36f, cy - r * 0.28f,
        )
        cubicTo(
            cx + r * 0.20f, cy - r * 0.62f,
            cx - r * 0.18f, cy - r * 0.72f,
            cx - r * 0.32f, cy - r * 1.02f,
        )
    }
    // Companion ribbon curling gracefully from left-bottom up to right-top.
    val companionCurve = Path().apply {
        moveTo(cx - r * 0.02f, cy + r * 1.00f)
        cubicTo(
            cx + r * 0.24f, cy + r * 0.60f,
            cx + r * 0.74f, cy + r * 0.10f,
            cx + r * 0.46f, cy - r * 0.38f,
        )
        cubicTo(
            cx + r * 0.28f, cy - r * 0.70f,
            cx - r * 0.02f, cy - r * 0.80f,
            cx + r * 0.08f, cy - r * 1.05f,
        )
    }
    val innerWisp = Path().apply {
        moveTo(cx - r * 0.14f, cy + r * 0.96f)
        cubicTo(
            cx - r * 0.02f, cy + r * 0.56f,
            cx + r * 0.44f, cy + r * 0.18f,
            cx + r * 0.22f, cy - r * 0.22f,
        )
    }

    val strokeBase = (0.36f * alphaScale).coerceIn(0f, 0.55f)
    drawPath(stemCurve, color.copy(alpha = strokeBase), style = Stroke(width = 2.0f, cap = StrokeCap.Round))
    drawPath(stemCurve, NarcicGoldBright.copy(alpha = strokeBase * 0.55f), style = Stroke(width = 4.8f, cap = StrokeCap.Round))
    drawPath(companionCurve, color.copy(alpha = strokeBase * 0.62f), style = Stroke(width = 1.4f, cap = StrokeCap.Round))
    drawPath(innerWisp, color.copy(alpha = strokeBase * 0.45f), style = Stroke(width = 1.2f, cap = StrokeCap.Round))

    if (animateComets) {
        val pm = PathMeasure()
        pm.setPath(stemCurve, false)
        val len = pm.length
        if (len > 1f) {
            val segLen = if (vivid) len * 0.24f else len * 0.16f
            val cometCount = if (vivid) 2 else 1
            for (k in 0 until cometCount) {
                val pStart = ((phase + k * 0.5f) % 1f) * len
                val pEnd = (pStart + segLen).coerceAtMost(len)
                val seg = Path()
                pm.getSegment(pStart, pEnd, seg, true)
                drawPath(
                    seg,
                    NarcicGoldBright.copy(alpha = if (vivid) 0.78f else 0.48f),
                    style = Stroke(width = if (vivid) 3.4f else 2.4f, cap = StrokeCap.Round),
                )
                val head = pm.getPosition(pEnd)
                drawCircle(
                    color = NarcicGoldBright.copy(alpha = if (vivid) 0.35f else 0.18f),
                    radius = if (vivid) 11f else 7f,
                    center = head,
                )
                drawCircle(
                    color = Color(0xFFFFFDF4).copy(alpha = if (vivid) 0.90f else 0.65f),
                    radius = if (vivid) 3.2f else 2.2f,
                    center = head,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Dashboard card metric cell + crisp thin vector icons matching the photo
// ---------------------------------------------------------------------------

private enum class NarcicMetricIcon { Ping, Download, Upload, Usage }

@Composable
private fun NarcicMetricCell(
    value: String,
    label: String,
    icon: NarcicMetricIcon,
    inter: FontFamily,
    estedad: FontFamily,
    valueColor: Color = NarcicTextPrimary,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val baseMod = if (onClick != null) {
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 3.dp, vertical = 2.dp)
    } else {
        modifier.padding(horizontal = 3.dp, vertical = 2.dp)
    }
    Column(
        modifier = baseMod,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            NarcicTinyMetricGlyph(
                icon = icon,
                color = NarcicTextSecondary.copy(alpha = 0.86f),
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = value,
                color = valueColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = inter,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = label,
            color = NarcicTextMuted,
            fontSize = 10.sp,
            fontFamily = estedad,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NarcicVerticalHairline() {
    Box(
        Modifier
            .width(0.8.dp)
            .fillMaxHeight(0.76f)
            .background(NarcicDivider),
    )
}

@Composable
private fun NarcicTinyMetricGlyph(
    icon: NarcicMetricIcon,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.11f
        when (icon) {
            NarcicMetricIcon.Ping -> {
                val p = Path().apply {
                    moveTo(0f, h * 0.56f)
                    lineTo(w * 0.24f, h * 0.56f)
                    lineTo(w * 0.40f, h * 0.16f)
                    lineTo(w * 0.58f, h * 0.84f)
                    lineTo(w * 0.74f, h * 0.42f)
                    lineTo(w, h * 0.56f)
                }
                drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            NarcicMetricIcon.Download -> {
                drawLine(color, Offset(w * 0.5f, h * 0.12f), Offset(w * 0.5f, h * 0.82f), sw, StrokeCap.Round)
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.54f)
                    lineTo(w * 0.5f, h * 0.84f)
                    lineTo(w * 0.78f, h * 0.54f)
                }
                drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            NarcicMetricIcon.Upload -> {
                drawLine(color, Offset(w * 0.5f, h * 0.88f), Offset(w * 0.5f, h * 0.18f), sw, StrokeCap.Round)
                val p = Path().apply {
                    moveTo(w * 0.22f, h * 0.46f)
                    lineTo(w * 0.5f, h * 0.16f)
                    lineTo(w * 0.78f, h * 0.46f)
                }
                drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            NarcicMetricIcon.Usage -> {
                val ry = h * 0.16f
                drawOval(color, Offset(w * 0.16f, h * 0.08f), Size(w * 0.68f, ry * 2f), style = Stroke(sw))
                drawLine(color, Offset(w * 0.16f, h * 0.24f), Offset(w * 0.16f, h * 0.76f), sw)
                drawLine(color, Offset(w * 0.84f, h * 0.24f), Offset(w * 0.84f, h * 0.76f), sw)
                drawArc(
                    color = color,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.34f),
                    size = Size(w * 0.68f, ry * 1.9f),
                    style = Stroke(sw),
                )
                drawArc(
                    color = color,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.60f),
                    size = Size(w * 0.68f, ry * 1.9f),
                    style = Stroke(sw),
                )
            }
        }
    }
}

@Composable
private fun NarcicShieldCheckIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.068f
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.08f)
            lineTo(w * 0.86f, h * 0.22f)
            lineTo(w * 0.86f, h * 0.52f)
            cubicTo(w * 0.86f, h * 0.74f, w * 0.69f, h * 0.86f, w * 0.50f, h * 0.93f)
            cubicTo(w * 0.31f, h * 0.86f, w * 0.14f, h * 0.74f, w * 0.14f, h * 0.52f)
            lineTo(w * 0.14f, h * 0.22f)
            close()
        }
        drawPath(shield, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
        val check = Path().apply {
            moveTo(w * 0.34f, h * 0.50f)
            lineTo(w * 0.45f, h * 0.61f)
            lineTo(w * 0.67f, h * 0.39f)
        }
        drawPath(check, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
    }
}

@Composable
private fun NarcicSmallShieldIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.09f
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.09f)
            lineTo(w * 0.84f, h * 0.23f)
            lineTo(w * 0.84f, h * 0.52f)
            cubicTo(w * 0.84f, h * 0.73f, w * 0.68f, h * 0.85f, w * 0.50f, h * 0.92f)
            cubicTo(w * 0.32f, h * 0.85f, w * 0.16f, h * 0.73f, w * 0.16f, h * 0.52f)
            lineTo(w * 0.16f, h * 0.23f)
            close()
        }
        drawPath(shield, color, style = Stroke(sw, join = StrokeJoin.Round, cap = StrokeCap.Round))
    }
}

@Composable
private fun NarcicChevronRightIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.34f, h * 0.18f)
            lineTo(w * 0.66f, h * 0.50f)
            lineTo(w * 0.34f, h * 0.82f)
        }
        drawPath(p, color, style = Stroke(w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Floral engine icon for the bottom selector pill. Owner-supplied icons for
 *  WARP/Lantern/Geph/Tor/Windscribe/TunnelBear/Outline/Firefox/URnetwork and
 *  matching generated floral icons for the remaining engines are stored as
 *  base64 JPEG resources (256x256, white margins trimmed, centre-square) and
 *  shown circle-clipped with Crop so they are never stretched. */
private val narcicEngineIconCache = mutableMapOf<String, ByteArray?>()

private fun narcicEngineIconKey(engineName: String): String? {
    val key = engineName.lowercase()
    return when {
        key.contains("firefox") || key.contains("narcissus") -> "firefox"
        key.contains("warp") || key.contains("cloudflare") -> "warp"
        key.contains("lantern") -> "lantern"
        key.contains("geph") -> "geph"
        key.contains("windscribe") -> "windscribe"
        key.contains("tunnelbear") -> "tunnelbear"
        key.contains("outline") -> "outline"
        key.contains("urnetwork") -> "urnetwork"
        key.contains("psiphon") -> "psiphon"
        key.contains("proton") -> "proton"
        key.contains("xray") -> "xray"
        key.contains("sing") -> "singbox"
        key.contains("aether") -> "aether"
        key.contains("wireguard") || key.contains("amnezia") -> "wireguard"
        key.contains("argo") -> "argo"
        key.contains("opera") || engineName.contains("دافودیل") -> "opera"
        key.contains("softether") || key.contains("vpngate") -> "softether"
        key.contains("openvpn") -> "openvpn"
        key.contains("tor") -> "tor"
        else -> null
    }
}

@OptIn(ExperimentalEncodingApi::class)
@Composable
private fun NarcicEngineBadge(engineName: String, modifier: Modifier = Modifier) {
    val iconKey = narcicEngineIconKey(engineName)
    var bytes by remember(iconKey) { mutableStateOf(iconKey?.let { narcicEngineIconCache[it] }) }
    LaunchedEffect(iconKey) {
        if (iconKey != null && !narcicEngineIconCache.containsKey(iconKey)) {
            val loaded = runCatching {
                Base64.decode(Res.readBytes("files/engine_icons/engine_$iconKey.b64").decodeToString().trim())
            }.getOrNull()
            narcicEngineIconCache[iconKey] = loaded
            bytes = loaded
        }
    }
    val data = bytes
    if (iconKey != null && data != null) {
        val platformContext = LocalPlatformContext.current
        AsyncImage(
            model = remember(data) { ImageRequest.Builder(platformContext).data(data).build() },
            contentDescription = engineName,
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(CircleShape).border(1.dp, Color(0xFF3A3524), CircleShape),
        )
    } else {
        // Floral-ring fallback (e.g. Narcic TG): gold disc, cream petals and
        // green leaves around a paper-plane glyph, never a plain letter.
        Canvas(modifier.clip(CircleShape).background(Color(0xFF123A5E))) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            for (i in 0 until 12) {
                val a = i * (Math.PI * 2.0 / 12.0)
                val p = Offset(c.x + (kotlin.math.cos(a) * r * 0.82f).toFloat(), c.y + (kotlin.math.sin(a) * r * 0.82f).toFloat())
                drawCircle(if (i % 2 == 0) Color(0xFFF6E7C8) else Color(0xFF8FAE7A), r * 0.11f, p)
            }
            val plane = Path().apply {
                moveTo(c.x - r * 0.42f, c.y + r * 0.05f)
                lineTo(c.x + r * 0.45f, c.y - r * 0.38f)
                lineTo(c.x + r * 0.12f, c.y + r * 0.42f)
                lineTo(c.x - r * 0.02f, c.y + r * 0.12f)
                close()
            }
            drawPath(plane, Color.White)
        }
    }
}

// ---------------------------------------------------------------------------
// Formatting & localization helpers
// ---------------------------------------------------------------------------

private fun narcicTimerText(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    fun two(v: Int) = v.toString().padStart(2, '0')
    return "${two(safe / 3600)}:${two((safe % 3600) / 60)}:${two(safe % 60)}"
}

private fun shortEngineLabel(raw: String): String = when {
    raw.contains("Firefox", ignoreCase = true) || raw.contains("Narcissus", ignoreCase = true) -> "Firefox"
    raw.contains("WARP", ignoreCase = true) -> "WARP"
    raw.contains("Proton", ignoreCase = true) -> "Proton"
    raw.contains("TunnelBear", ignoreCase = true) -> "TunnelBear"
    raw.contains("Windscribe", ignoreCase = true) -> "Windscribe"
    raw.contains("URnetwork", ignoreCase = true) -> "URnetwork"
    raw.contains("Argo", ignoreCase = true) -> "Argo"
    raw.contains("SoftEther", ignoreCase = true) -> "SoftEther"
    else -> raw.substringBefore('·').trim().ifBlank { "VPN" }
}

private fun resolveEncryptionLabel(configDetail: String?, engineName: String): String {
    val detail = configDetail.orEmpty()
    val cipher = when {
        detail.contains("CHACHA", ignoreCase = true) -> "ChaCha20"
        detail.contains("AES-256", ignoreCase = true) -> "AES-256"
        detail.contains("AES-128", ignoreCase = true) -> "AES-128"
        detail.contains("H3", ignoreCase = true) || detail.contains("HTTP/3", ignoreCase = true) -> "AES-256"
        detail.contains("REALITY", ignoreCase = true) || detail.contains("TLS", ignoreCase = true) -> "AES-256"
        engineName.equals("WARP", ignoreCase = true) -> "ChaCha20"
        else -> "AES-256"
    }
    return "رمزنگاری $cipher"
}

private fun resolveCountryDisplayName(code: String?, apiCountry: String?, fallbackName: String): String {
    val cc = code?.uppercase()?.trim()
    val persian = when (cc) {
        "NL" -> "هلند"
        "DE" -> "آلمان"
        "US" -> "آمریکا"
        "GB", "UK" -> "انگلیس"
        "FR" -> "فرانسه"
        "CH" -> "سوئیس"
        "SE" -> "سوئد"
        "NO" -> "نروژ"
        "FI" -> "فنلاند"
        "DK" -> "دانمارک"
        "AT" -> "اتریش"
        "BE" -> "بلژیک"
        "IT" -> "ایتالیا"
        "ES" -> "اسپانیا"
        "PT" -> "پرتغال"
        "PL" -> "لهستان"
        "CZ" -> "چک"
        "RO" -> "رومانی"
        "BG" -> "بلغارستان"
        "HU" -> "مجارستان"
        "IE" -> "ایرلند"
        "LU" -> "لوکزامبورگ"
        "TR" -> "ترکیه"
        "AE" -> "امارات"
        "CA" -> "کانادا"
        "JP" -> "ژاپن"
        "SG" -> "سنگاپور"
        "KR" -> "کره جنوبی"
        "HK" -> "هنگ‌کنگ"
        "TW" -> "تایوان"
        "IN" -> "هند"
        "AU" -> "استرالیا"
        "NZ" -> "نیوزیلند"
        "BR" -> "برزیل"
        "AR" -> "آرژانتین"
        "MX" -> "مکزیک"
        "ZA" -> "آفریقای جنوبی"
        "UA" -> "اوکراین"
        "RU" -> "روسیه"
        "EE" -> "استونی"
        "LV" -> "لتونی"
        "LT" -> "لیتوانی"
        "GR" -> "یونان"
        "HR" -> "کرواسی"
        "RS" -> "صربستان"
        "SK" -> "اسلواکی"
        "SI" -> "اسلوونی"
        "IS" -> "ایسلند"
        "IL" -> "اسرائیل"
        "MY" -> "مالزی"
        "TH" -> "تایلند"
        "VN" -> "ویتنام"
        "ID" -> "اندونزی"
        "IR" -> "ایران"
        else -> null
    }
    if (persian != null) return persian
    if (!apiCountry.isNullOrBlank()) return apiCountry
    return fallbackName.substringAfter(',', fallbackName).substringBefore('·').trim().ifBlank { cc ?: fallbackName }
}
