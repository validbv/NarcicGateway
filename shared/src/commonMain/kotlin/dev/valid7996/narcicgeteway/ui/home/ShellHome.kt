package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import dev.valid7996.narcicgeteway.data.net.NetworkInfo
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.home_connect_elapsed
import dev.valid7996.narcicgeteway.shared.resources.home_download_label
import dev.valid7996.narcicgeteway.shared.resources.home_ip_disconnected
import dev.valid7996.narcicgeteway.shared.resources.home_ip_loading
import dev.valid7996.narcicgeteway.shared.resources.home_server_placeholder
import dev.valid7996.narcicgeteway.shared.resources.home_status_connecting
import dev.valid7996.narcicgeteway.shared.resources.home_status_ready
import dev.valid7996.narcicgeteway.shared.resources.home_status_stopping
import dev.valid7996.narcicgeteway.shared.resources.home_upload_label
import dev.valid7996.narcicgeteway.shared.resources.ic_power
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.connection.ConnectionUiState
import dev.valid7996.narcicgeteway.ui.format.formatRate
import dev.valid7996.narcicgeteway.ui.servers.cleanProfileName
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.max
import kotlin.math.min

/**
 * Orb (گوی) home theme, third beside Classic and Lotus. Owner replaced the
 * nautilus shell entirely (2026-12-29): connect button is a Signal Orb
 * inside a harmonised Orb ring behind it (orb ~53% of the ring diameter,
 * one unit). Owner motion rule (2026-12-29): orb and ring are completely
 * still when stopped/disconnected and when connected (static glow only);
 * on tap/connecting the orb rolls its Thinking wave and the ring only
 * lights up (glow pulse + orbiting light, no ring rotation/scaling).
 * Real AGSL shaders on Android API 33+ (Antigravity port of the
 * React Bits SignalOrb / Orb / NeonGlyphs components, owner-chosen;
 * see NOTICE), Canvas fallbacks on desktop / older Android.
 * Timer card keeps the live world map (real outlines of all 178 countries,
 * selected country filled with its flag, animated route + pulse).
 *
 * Layout is forced LTR; Persian strings stay Persian. All numbers are real
 * state and always ASCII digits. Enum value stays HomeTheme.Shell so saved
 * settings migrate untouched; only the label changed صدف -> گوی.
 * Full background: Neon Glyphs field (glowing glyphs in depth, icy
 * cyan/blue palette a6f3fa/3b82f6/6fd6f7/1b5d92) behind everything.
 */
@Composable
fun ShellHome(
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
    val palette = rememberNaturalPalette()
    val connected = ui.state == ConnectionState.Connected
    val busy = ui.state == ConnectionState.Connecting || ui.state == ConnectionState.Reconnecting
    val blue = Color(0xFF3B82F6)
    val statusColor = when (ui.state) {
        ConnectionState.Connected -> Color(0xFF38BDF8)
        ConnectionState.Connecting, ConnectionState.Reconnecting -> Color(0xFF6FD6F7)
        ConnectionState.Disconnecting -> Color(0xFFF59E0B)
        ConnectionState.Error -> Color(0xFFEF4444)
        else -> palette.textTertiary
    }
    val serverName = configName?.takeIf { it.isNotBlank() }?.let(::cleanProfileName)
        ?: stringResource(Res.string.home_server_placeholder)
    // Stabilize country code so disconnecting/reconnecting never clears the flag
    // or jumps the map back and forth like a refreshing webpage.
    val rawCode = if (connected) {
        (netInfo.countryCode ?: countryCode)?.uppercase()
    } else {
        (countryCode ?: netInfo.countryCode)?.uppercase()
    }
    var stableBadgeCode by remember { mutableStateOf(rawCode) }
    LaunchedEffect(rawCode) {
        if (!rawCode.isNullOrBlank()) {
            stableBadgeCode = rawCode
        }
    }
    val badgeCode = rawCode?.takeIf { it.isNotBlank() } ?: stableBadgeCode
    // Location is only claimed on a CONFIRMED connection (owner request):
    // READY/idle and connecting show no country on the map or split-flap.
    val locationBadgeCode = if (connected) badgeCode else null
    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
    // Split-flap: READY while idle, LOCATING while connecting, flips to the
    // country name only once Connected, back to READY on disconnect.
    val countryFlapText = remember(serverName, badgeCode, configName) {
        if (configName.isNullOrBlank()) {
            badgeCode ?: "READY"
        } else {
            val raw = serverName.substringAfter(',', "").substringBefore('·').trim()
                .ifBlank { serverName.substringBefore('·').trim() }
            raw.uppercase().filter { it in 'A'..'Z' || it == ' ' }.trim()
                .ifBlank { badgeCode ?: "READY" }
        }
    }
    val flapText = when {
        connected -> countryFlapText
        busy -> "LOCATING"
        else -> "READY"
    }
    // Touch observed in Initial pass (non-consuming): ONLY lights up background
    // Neon Glyphs. The Orb ring NEVER pulses on arbitrary screen taps.
    val orbTouch = remember { OrbTouchState() }
    var ringPulseActive by remember { mutableStateOf(false) }
    LaunchedEffect(orbTouch.ringPulseKey) {
        if (orbTouch.ringPulseKey > 0) {
            ringPulseActive = true
            delay(1350L)
            ringPulseActive = false
        }
    }
    val onPowerButtonTap: () -> Unit = {
        orbTouch.ringPulseKey++
        ringPulseActive = true
        onToggleConnection()
    }
    val activeMotion = !motion.isOff
    // Owner motion rule: orb and ring move ONLY while connecting/reconnecting.
    // Disconnected AND connected are true visual rest states (static glow only).
    val orbMotion = activeMotion && busy
    val dl = formatRate(ui.downloadBps)
    val ul = formatRate(ui.uploadBps)

    // Real outlines of every country, shipped in the app resources.
    var countries by remember { mutableStateOf<List<ShellCountry>>(emptyList()) }
    LaunchedEffect(Unit) {
        countries = runCatching {
            parseShellCountries(Res.readBytes("files/world_countries.txt").decodeToString())
        }.getOrDefault(emptyList())
    }
    // No highlighted country until Connected: blank map (outlines only),
    // no flag fill, no route, no pulse while READY or LOCATING.
    val selected = remember(countries, locationBadgeCode) {
        if (locationBadgeCode == null) null
        else countries.firstOrNull { it.code == locationBadgeCode }
            ?: countries.firstOrNull { locationBadgeCode == "UK" && it.code == "GB" }
            ?: countries.firstOrNull { locationBadgeCode == "TW" && it.code == "CN-TW" }
    }
    val origin = remember(countries) { countries.firstOrNull { it.code == "IR" } }

    val pulse = if (motion.allowLoops && connected) {
        val t = rememberInfiniteTransition(label = "shell-pulse")
        val v by t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Reverse),
            label = "shell-pulse-v",
        )
        v
    } else 0.5f
    // Phase drives mini-orb logo only while connecting.
    val phase = if (activeMotion && busy) {
        val t = rememberInfiniteTransition(label = "orb-phase")
        val v by t.animateFloat(
            initialValue = 0.25f, targetValue = 1.25f,
            animationSpec = infiniteRepeatable(
                tween(1700, easing = LinearEasing), RepeatMode.Restart,
            ),
            label = "orb-phase-v",
        )
        v
    } else 0.25f
    // Map centre glides smoothly only when the selected country changes.
    val mapCx by animateFloatAsState(
        targetValue = selected?.centroid?.x ?: 540f,
        animationSpec = tween(if (activeMotion) 800 else 0),
        label = "map-cx",
    )
    val mapCy by animateFloatAsState(
        targetValue = selected?.centroid?.y ?: 120f,
        animationSpec = tween(if (activeMotion) 800 else 0),
        label = "map-cy",
    )

    val hostDensity = LocalDensity.current
    // Cap fontScale ONLY on the giant timer and fixed-size tiles/orb percent so
    // labels, server name, and metrics respect the app's UiFontScale cleanly.
    val timerDensity = remember(hostDensity) {
        Density(hostDensity.density, hostDensity.fontScale.coerceAtMost(1.16f))
    }
    val fixedTileDensity = remember(hostDensity) {
        Density(hostDensity.density, hostDensity.fontScale.coerceIn(0.85f, 1.0f))
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(Modifier.fillMaxSize()) {
        // Plain deep-navy background (owner: glyph background removed).
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    if (palette.isDark) {
                        listOf(Color(0xFF020814), Color(0xFF051833), Color(0xFF02060F))
                    } else {
                        listOf(Color(0xFFDCEBF8), Color(0xFFC5DFF5), Color(0xFFE6F1FC))
                    },
                ),
            ),
        )
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding().padding(horizontal = 16.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp),
        ) {
            // Header: round menu circle LEFT, logo + name next.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
            ) {
                Box(
                    Modifier.size(46.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(palette.cardPressed, palette.cardSecondary)))
                        .border(1.dp, palette.hairline, CircleShape).clickable(onClick = onOpenLogs),
                    contentAlignment = Alignment.Center,
                ) { Text("☰", color = palette.textPrimary, fontSize = 18.sp) }
                Spacer(Modifier.size(14.dp))
                Canvas(Modifier.size(32.dp)) { drawMiniOrb(phase) }
                Spacer(Modifier.size(10.dp))
                Text("Narcic", color = palette.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }

            // Adaptive dashboard card: hugs content height so Ping, Download, and
            // Upload NEVER clip or go underneath the frame at any font scale.
            BoxWithConstraints(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                if (palette.isDark) Color(0xFF2E3E50) else Color(0xFFB9D2F0),
                                if (palette.isDark) Color(0xFF141E2B) else Color(0xFF8FB6E4),
                                if (palette.isDark) Color(0xFF233244) else Color(0xFFD3E7FD),
                            ),
                        ),
                    )
                    .border(
                        1.dp,
                        if (palette.isDark) Color(0xFF6FD6F7).copy(alpha = 0.20f) else Color.White.copy(alpha = 0.65f),
                        RoundedCornerShape(30.dp),
                    ),
            ) {
                val cardW = maxWidth
                val timerSp = (cardW.value * 0.138f).coerceIn(38f, 54f).sp
                Box(
                    Modifier.fillMaxWidth().padding(5.dp).heightIn(min = 186.dp).clip(RoundedCornerShape(25.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    if (palette.isDark) Color(0xFF0A1019) else Color(0xFFF4F9FF),
                                    if (palette.isDark) Color(0xFF0E1A2A) else Color(0xFFE1EDFB),
                                ),
                            ),
                        ),
                ) {
                    // World map fills the exact measured height of the card content.
                    ShellMap(
                        countries = countries,
                        selected = selected,
                        origin = origin,
                        badgeCode = locationBadgeCode,
                        centerX = mapCx,
                        centerY = mapCy,
                        pulse = pulse,
                        animate = motion.allowLoops && connected,
                        palette = palette,
                        modifier = Modifier.matchParentSize(),
                    )
                    // Subtle glass sheen diagonal.
                    Canvas(Modifier.matchParentSize()) {
                        val sheen = Path().apply {
                            moveTo(size.width * 0.38f, 0f)
                            lineTo(size.width * 0.56f, 0f)
                            lineTo(size.width * 0.38f, size.height)
                            lineTo(size.width * 0.22f, size.height)
                            close()
                        }
                        drawPath(sheen, Color.White.copy(alpha = if (palette.isDark) 0.04f else 0.18f))
                    }
                    // Soft left-side readability scrim so text never clashes with map lines.
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.horizontalGradient(
                                0.0f to (if (palette.isDark) Color(0xCC0A1019) else Color(0xCCF4F9FF)),
                                0.50f to (if (palette.isDark) Color(0x880A1019) else Color(0x77F4F9FF)),
                                0.78f to Color.Transparent,
                            ),
                        ),
                    )
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(9.dp).clip(CircleShape)
                                    .background(statusColor),
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                when (ui.state) {
                                    ConnectionState.Connected -> "CONNECTED"
                                    ConnectionState.Connecting, ConnectionState.Reconnecting -> "CONNECTING"
                                    ConnectionState.Disconnecting ->
                                        stringResource(Res.string.home_status_stopping).uppercase()
                                    else -> stringResource(Res.string.home_status_ready).uppercase()
                                },
                                color = if (connected || busy) Color(0xFF6FD6F7) else statusColor,
                                fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.4.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        CompositionLocalProvider(LocalDensity provides timerDensity) {
                            Text(
                                shellTimerText(ui.elapsedSeconds),
                                color = palette.textPrimary,
                                fontSize = timerSp, fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Default,
                                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1, softWrap = false,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        CompositionLocalProvider(LocalDensity provides fixedTileDensity) {
                            SplitFlapText(
                                target = flapText,
                                maxWidthDp = (cardW.value * 0.58f - 36f).coerceAtLeast(116f),
                                palette = palette,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            serverName, color = palette.textSecondary, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.62f),
                        )
                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(
                            color = if (palette.isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        // Real metrics, always comfortably inside the card at every font scale.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onRefreshPing),
                            ) {
                                ShellMetric(
                                    label = "Ping",
                                    value = when {
                                        pingLoading -> "…"
                                        pingMs != null && pingMs > 0 -> "$pingMs ms"
                                        else -> "—"
                                    },
                                    labelColor = palette.textSecondary,
                                    valueColor = if (connected || (pingMs != null && pingMs > 0)) Color(0xFF6FD6F7) else blue,
                                )
                            }
                            Box(Modifier.weight(1f)) {
                                ShellMetric(
                                    label = stringResource(Res.string.home_download_label),
                                    value = "${dl.first} ${dl.second}",
                                    labelColor = palette.textSecondary,
                                    valueColor = palette.textPrimary,
                                )
                            }
                            Box(Modifier.weight(1f)) {
                                ShellMetric(
                                    label = stringResource(Res.string.home_upload_label),
                                    value = "${ul.first} ${ul.second}",
                                    labelColor = palette.textSecondary,
                                    valueColor = palette.textPrimary,
                                )
                            }
                        }
                    }
                }
            }

            // Centrepiece: Orb ring behind the Signal Orb connect button.
            // Both use Alignment.Center + requiredSize so Compose NEVER clamps
            // the larger ring box off-center relative to the orb button.
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                // Owner 2026-12-31: ring same size as the button, tucked
                // under it; only its pulse/glow peeks out, no big halo ring.
                val orbD = (minOf(maxWidth * 0.82f, maxHeight * 0.90f, 340.dp) * 0.72f)
                    .coerceAtLeast(150.dp)
                val orbBox = orbD / 0.84f
                val ringBox = orbBox
                OrbRingLayer(
                    busy = busy,
                    connected = connected,
                    error = ui.state == ConnectionState.Error,
                    animate = orbMotion,
                    pulsing = ringPulseActive && busy,
                    touch = orbTouch,
                    modifier = Modifier.align(Alignment.Center).requiredSize(ringBox),
                )
                Box(
                    Modifier.align(Alignment.Center).requiredSize(orbBox),
                    contentAlignment = Alignment.Center,
                ) {
                    SignalOrbButtonLayer(
                        busy = busy,
                        connected = connected,
                        error = ui.state == ConnectionState.Error,
                        animate = orbMotion,
                        size = orbBox,
                        onClick = onPowerButtonTap,
                    )
                    if (percent != null) {
                        CompositionLocalProvider(LocalDensity provides fixedTileDensity) {
                            Text(
                                "$percent%", color = Color.White, fontWeight = FontWeight.Bold,
                                fontSize = (orbD.value * 0.17f).coerceIn(15f, 24f).sp,
                                fontFamily = FontFamily.Default,
                                maxLines = 1, softWrap = false,
                            )
                        }
                    } else {
                        Icon(
                            painterResource(Res.drawable.ic_power), null,
                            tint = Color.White.copy(alpha = 0.90f),
                            modifier = Modifier.size(orbD * 0.30f),
                        )
                    }
                }
            }

            // Reserved fixed slot for stage + elapsed line so tapping Connect never
            // shifts the Orb ring or button vertically.
            Column(modifier = Modifier.fillMaxWidth().height(38.dp), verticalArrangement = Arrangement.Center) {
                Text(
                    when {
                        busy -> ui.stageLabel?.takeIf { it.isNotBlank() }
                            ?: stringResource(Res.string.home_status_connecting)
                        ui.state == ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() }
                            ?: stringResource(Res.string.home_status_ready)
                        else -> ""
                    },
                    color = palette.textSecondary, fontSize = 13.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (busy) {
                        stringResource(
                            Res.string.home_connect_elapsed,
                            ui.engineLabel?.takeIf { it.isNotBlank() } ?: "VPN",
                            connectElapsedSeconds,
                        )
                    } else "",
                    color = palette.textTertiary, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                if (connected || busy) "Tap To Disconnect" else "Tap To Connect",
                color = palette.textSecondary, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 4.dp).clickable(onClick = onPowerButtonTap),
            )
            HorizontalDivider(color = palette.hairline)
            // Server row bottom: round flag + name/IP + switch circle.
            Row(
                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .border(1.dp, palette.hairline, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!badgeCode.isNullOrBlank()) FlagBadge(countryCode = badgeCode, size = 40.dp)
                }
                Spacer(Modifier.size(14.dp))
                Column(
                    Modifier.weight(1f)
                        .clickable { if (ipText != null) onCopyIp(ipText) else onRefreshIp() },
                ) {
                    Text(
                        serverName, color = palette.textPrimary, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        ipText ?: if (connected && netInfo.loading) stringResource(Res.string.home_ip_loading)
                        else stringResource(Res.string.home_ip_disconnected),
                        color = palette.textTertiary, fontSize = 12.sp,
                        fontFamily = FontFamily.Default, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.size(12.dp))
                Box(
                    Modifier.size(50.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(palette.cardPressed, palette.cardSecondary)))
                        .border(1.dp, palette.hairline, CircleShape).clickable(onClick = onBrowseConfigs),
                    contentAlignment = Alignment.Center,
                ) { Text("⇄", color = palette.textPrimary, fontSize = 20.sp) }
            }
        }
      }
    }
}


/**
 * Real split-flap departure board: each tile flips through intermediate
 * glyphs, staggered left to right, whenever the target text changes
 * (READY -> LOCATING -> country only once Connected -> READY).
 */
@Composable
private fun SplitFlapText(
    target: String,
    maxWidthDp: Float,
    palette: NaturalPalette,
) {
    val slots = max(5, target.length)
    val padded = target.padEnd(slots, ' ')
    val tileW = min(22f, (maxWidthDp - 2f * (slots - 1)) / slots).coerceAtLeast(10f)
    val tileH = tileW * 1.38f
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        padded.forEachIndexed { index, finalChar ->
            var shown by remember(index) { mutableStateOf(' ') }
            LaunchedEffect(padded, index) {
                val glyphs = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
                delay(index * 70L)
                val steps = 7 + index * 2
                repeat(steps) { step ->
                    shown = glyphs[(index * 11 + step * 7) % glyphs.length]
                    delay(45L)
                }
                shown = finalChar
            }
            Box(
                Modifier.size(width = tileW.dp, height = tileH.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        Brush.verticalGradient(
                            if (palette.isDark) {
                                listOf(Color(0xFF1F2F42), Color(0xFF0E1926), Color(0xFF182636))
                            } else {
                                listOf(Color(0xFF2B3A4D), Color(0xFF16222F), Color(0xFF223146))
                            },
                        ),
                    )
                    .border(0.8.dp, Color(0xFF6FD6F7).copy(alpha = if (palette.isDark) 0.25f else 0.18f), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    shown.toString(),
                    color = Color(0xFFA6F3FA),
                    fontSize = (tileW * 0.68f).coerceAtLeast(8f).sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Default,
                    maxLines = 1,
                    softWrap = false,
                )
                Box(
                    Modifier.fillMaxWidth().height(0.8.dp)
                        .background(Color.Black.copy(alpha = 0.45f)),
                )
            }
        }
    }
}

@Composable
private fun ShellMetric(label: String, value: String, labelColor: Color, valueColor: Color) {
    Column {
        Text(
            label,
            color = labelColor,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                (fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 3 }) togetherWith
                    (fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it / 4 })
            },
            label = "shell-metric-value",
        ) { shown ->
            Text(
                shown,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Default,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun shellTimerText(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    fun two(v: Int) = v.toString().padStart(2, '0')
    return "${two(safe / 3600)}:${two((safe % 3600) / 60)}:${two(safe % 60)}"
}

// ---------------------------------------------------------------------------
// World map: real outlines of all countries (files/world_countries.txt,
// 1000x420 world space), selected country filled with its flag asset,
// animated route from Iran + pulse rings at the selected country.
// ---------------------------------------------------------------------------

internal data class ShellCountry(
    val code: String,
    val centroid: Offset,
    val polygons: List<List<Offset>>,
)

internal fun parseShellCountries(text: String): List<ShellCountry> =
    text.lineSequence().mapNotNull { line ->
        val parts = line.split('|')
        if (parts.size < 3) return@mapNotNull null
        val c = parts[1].split(',')
        val cx = c.getOrNull(0)?.toFloatOrNull() ?: return@mapNotNull null
        val cy = c.getOrNull(1)?.toFloatOrNull() ?: return@mapNotNull null
        val polys = parts.drop(2).mapNotNull { poly ->
            val nums = poly.split(',').mapNotNull { it.toFloatOrNull() }
            if (nums.size < 6) null
            else nums.chunked(2).filter { it.size == 2 }.map { Offset(it[0], it[1]) }
        }
        // Tiny states (SG/BH/HK) ship without a polygon: synthesize a small
        // octagon around the centroid so they still get a shape + flag fill.
        // UK is excluded: it aliases to the real GB outline at lookup time.
        val shapes = if (polys.isNotEmpty()) polys else if (parts[0] == "UK") emptyList() else {
            val r = 2.2f
            listOf(
                listOf(
                    Offset(cx + r, cy), Offset(cx + r * 0.71f, cy + r * 0.71f),
                    Offset(cx, cy + r), Offset(cx - r * 0.71f, cy + r * 0.71f),
                    Offset(cx - r, cy), Offset(cx - r * 0.71f, cy - r * 0.71f),
                    Offset(cx, cy - r), Offset(cx + r * 0.71f, cy - r * 0.71f),
                ),
            )
        }
        if (shapes.isEmpty()) null else {
            // Fiji straddles the dateline and ships a centroid at x=500, far
            // from its polygons at x~994: fall back to the largest polygon's
            // bbox centre so the camera/pin actually land on the country.
            val largest = shapes.maxByOrNull { it.size }.orEmpty()
            val minX = largest.minOfOrNull { it.x } ?: cx
            val maxX = largest.maxOfOrNull { it.x } ?: cx
            val minY = largest.minOfOrNull { it.y } ?: cy
            val maxY = largest.maxOfOrNull { it.y } ?: cy
            val centre = if (cx in (minX - 5f)..(maxX + 5f) && cy in (minY - 5f)..(maxY + 5f)) {
                Offset(cx, cy)
            } else {
                Offset((minX + maxX) / 2f, (minY + maxY) / 2f)
            }
            ShellCountry(parts[0], centre, shapes)
        }
    }.toList()

internal data class ShellMapStyle(
    val showDotGrid: Boolean = true,
    val landFill: Color,
    val landStroke: Color,
    val landStrokeWidth: Float = 1.1f,
    val selectedFill: Color,
    val selectedStroke: Color,
    val selectedStrokeWidth: Float = 2.8f,
    val pulseColor: Color,
    val pinOuterColor: Color,
    val pinInnerColor: Color,
    val routeColor: Color,
    val showRoute: Boolean = true,
    val showPinTeardrop: Boolean = false,
    val mapLeftFraction: Float = 0.42f,
    val mapCenterFraction: Float = 0.71f,
    val mapCenterYFraction: Float = 0.46f,
    val viewWidthWorldUnits: Float = 78f,
)

@Composable
internal fun ShellMap(
    countries: List<ShellCountry>,
    selected: ShellCountry?,
    origin: ShellCountry?,
    badgeCode: String?,
    centerX: Float,
    centerY: Float,
    pulse: Float,
    animate: Boolean,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
    style: ShellMapStyle = ShellMapStyle(
        showDotGrid = true,
        landFill = palette.textTertiary.copy(alpha = if (palette.isDark) 0.10f else 0.14f),
        landStroke = palette.textSecondary.copy(alpha = 0.36f),
        landStrokeWidth = 1.1f,
        selectedFill = Color(0xFF1B5D92),
        selectedStroke = Color(0xFFA6F3FA),
        selectedStrokeWidth = 2.8f,
        pulseColor = Color(0xFF3B82F6),
        pinOuterColor = Color.White,
        pinInnerColor = Color(0xFF3B82F6),
        routeColor = Color(0xFF6FD6F7),
        showRoute = true,
        showPinTeardrop = false,
    ),
) {
    // Keep loaded flag SVG bytes cached so toggling VPN state never flashes a placeholder.
    val flagCache = remember { mutableMapOf<String, ByteArray>() }
    val assetKey = badgeCode?.lowercase()?.let { if (it == "uk") "gb" else it }
    var activeFlagBytes by remember { mutableStateOf<ByteArray?>(assetKey?.let { flagCache[it] }) }
    LaunchedEffect(assetKey) {
        if (assetKey == null) {
            activeFlagBytes = null
            return@LaunchedEffect
        }
        // Never show the previous country's flag while the new one loads.
        activeFlagBytes = flagCache[assetKey]
        val cached = flagCache[assetKey]
        if (cached != null) {
            activeFlagBytes = cached
            return@LaunchedEffect
        }
        val loaded = runCatching { Res.readBytes("files/flags/$assetKey.svg") }.getOrNull()
        if (loaded != null) {
            flagCache[assetKey] = loaded
            activeFlagBytes = loaded
        }
    }
    val platformContext = LocalPlatformContext.current
    // Flag painter drawn inside the map Canvas with a real clipPath per
    // country polygon (see below). The previous Box + GenericShape clip let
    // the flag paint as a detached rectangle on device (US) or not at all
    // (IR), so the flag now goes through the exact same projected Path the
    // country outline is drawn with -- it cannot leave the shape.
    val flagBytes = activeFlagBytes
    val flagPainter = rememberAsyncImagePainter(
        model = remember(flagBytes) {
            flagBytes?.let { ImageRequest.Builder(platformContext).data(it).build() }
        },
        contentScale = ContentScale.Crop,
    )
    val flagState by flagPainter.state.collectAsState()
    val flagReady = flagState is AsyncImagePainter.State.Success

    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        val density = LocalDensity.current.density
        val visibleFraction = (1f - style.mapLeftFraction).coerceAtLeast(0.2f)
        val scale = (w * visibleFraction).value / style.viewWidthWorldUnits // dp per world unit
        fun project(p: Offset): Offset = Offset(
            (w * style.mapCenterFraction).value + (p.x - centerX) * scale,
            h.value * style.mapCenterYFraction + (p.y - centerY) * scale,
        )

        // Pre-build projected paths once per camera/size change instead of per animation frame.
        val cachedPaths = remember(countries, selected?.code, centerX, centerY, w, h, density, style.viewWidthWorldUnits, style.mapCenterFraction, style.mapCenterYFraction) {
            val others = ArrayList<Path>()
            val sel = ArrayList<Path>()
            val selBounds = ArrayList<Rect>()
            for (country in countries) {
                val isSel = country.code == selected?.code
                for (poly in country.polygons) {
                    if (poly.size < 3) continue
                    var minX = Float.MAX_VALUE
                    var maxX = -Float.MAX_VALUE
                    var minY = Float.MAX_VALUE
                    var maxY = -Float.MAX_VALUE
                    val path = Path().apply {
                        val first = project(poly.first())
                        moveTo(first.x * density, first.y * density)
                        for (i in 1 until poly.size) {
                            val o = project(poly[i])
                            lineTo(o.x * density, o.y * density)
                        }
                        close()
                    }
                    if (isSel) {
                        for (p in poly) {
                            val o = project(p)
                            if (o.x < minX) minX = o.x
                            if (o.x > maxX) maxX = o.x
                            if (o.y < minY) minY = o.y
                            if (o.y > maxY) maxY = o.y
                        }
                        sel.add(path)
                        selBounds.add(
                            Rect(
                                minX * density, minY * density,
                                maxX * density, maxY * density,
                            ),
                        )
                    } else {
                        others.add(path)
                    }
                }
            }
            Triple(others, sel, selBounds)
        }

        Canvas(Modifier.matchParentSize()) {
            // Subtle dotted texture over the map area (used by Orb theme).
            if (style.showDotGrid) {
                var gx = size.width * (style.mapLeftFraction + 0.02f)
                while (gx < size.width) {
                    var gy = 6f
                    while (gy < size.height) {
                        drawCircle(palette.textTertiary.copy(alpha = 0.14f), 1.5f, Offset(gx, gy))
                        gy += 14f
                    }
                    gx += 14f
                }
            }
            val (otherPaths, selectedPaths, selectedBounds) = cachedPaths
            for (path in otherPaths) {
                drawPath(path, style.landFill)
                drawPath(path, style.landStroke, style = Stroke(width = style.landStrokeWidth))
            }
            // Selected country under-fill, flag fill clipped exactly inside
            // every polygon of the country, then the crisp outline on top.
            if (selected != null) {
                val fillCol = style.selectedFill.copy(alpha = 0.72f + 0.18f * pulse)
                for (path in selectedPaths) {
                    drawPath(path, fillCol)
                }
                if (flagReady) {
                    // Cover-fit the flag over each polygon's own bounding box
                    // (mainland, islands, dateline parts alike) and clip with
                    // the identical Path used for the outline, so no flag
                    // pixel can ever land outside the country shape.
                    val intrinsic = flagPainter.intrinsicSize
                    val flagW = intrinsic.width.takeIf { it > 0f && it.isFinite() } ?: 640f
                    val flagH = intrinsic.height.takeIf { it > 0f && it.isFinite() } ?: 480f
                    for (i in selectedPaths.indices) {
                        val bounds = selectedBounds.getOrNull(i) ?: continue
                        if (bounds.width < 2f || bounds.height < 2f) continue
                        val cover = max(bounds.width / flagW, bounds.height / flagH)
                        val drawW = flagW * cover
                        val drawH = flagH * cover
                        withTransform({
                            clipPath(selectedPaths[i])
                            translate(
                                bounds.center.x - drawW / 2f,
                                bounds.center.y - drawH / 2f,
                            )
                        }) {
                            with(flagPainter) { draw(Size(drawW, drawH), alpha = 0.96f) }
                        }
                    }
                }
                for (path in selectedPaths) {
                    drawPath(path, style.selectedStroke, style = Stroke(width = style.selectedStrokeWidth))
                }
                if (!style.showPinTeardrop) {
                    val cd = project(selected.centroid)
                    val c = Offset(cd.x * density, cd.y * density)
                    val base = 14f + 24f * pulse
                    drawCircle(style.pulseColor.copy(alpha = 0.35f * (1f - pulse)), base, c, style = Stroke(2.2f))
                    drawCircle(style.pulseColor.copy(alpha = 0.22f * (1f - pulse)), base * 1.65f, c, style = Stroke(1.8f))
                    drawCircle(style.pinOuterColor, 4.2f, c)
                    drawCircle(style.pinInnerColor, 3.0f, c)
                }
            }
            // Animated dashed route Iran -> selected country.
            if (style.showRoute && origin != null && selected != null && origin.code != selected.code) {
                val ad = project(origin.centroid)
                val bd = project(selected.centroid)
                val a = Offset(ad.x * density, ad.y * density)
                val b = Offset(bd.x * density, bd.y * density)
                val ctrl = Offset((a.x + b.x) / 2f, min(a.y, b.y) - size.height * 0.22f)
                val route = Path().apply {
                    moveTo(a.x, a.y)
                    quadraticTo(ctrl.x, ctrl.y, b.x, b.y)
                }
                drawPath(
                    route, style.routeColor.copy(alpha = 0.75f),
                    style = Stroke(
                        width = 2.2f, cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(
                            floatArrayOf(10f, 9f), if (animate) -pulse * 38f else 0f,
                        ),
                    ),
                )
                if (animate) {
                    val t = pulse
                    val mt = 1f - t
                    val dot = Offset(
                        mt * mt * a.x + 2f * mt * t * ctrl.x + t * t * b.x,
                        mt * mt * a.y + 2f * mt * t * ctrl.y + t * t * b.y,
                    )
                    drawCircle(style.selectedStroke.copy(alpha = 0.35f), 8.5f, dot)
                    drawCircle(Color.White, 3.8f, dot)
                }
                drawCircle(style.routeColor, 3.4f, a)
            }
        }

        // Crisp Narcic teardrop location pin drawn above the flag fill (matching the photo!).
        if (selected != null && style.showPinTeardrop) {
            Canvas(Modifier.matchParentSize()) {
                val cd = project(selected.centroid)
                val tip = Offset(cd.x * density, cd.y * density)
                val base = 12f + 22f * pulse
                drawCircle(style.pulseColor.copy(alpha = 0.34f * (1f - pulse)), base, tip, style = Stroke(1.8f))
                val pinR = 7.5f * density
                val headCenter = Offset(tip.x, tip.y - pinR * 1.45f)
                val pin = Path().apply {
                    moveTo(tip.x, tip.y)
                    cubicTo(
                        tip.x - pinR * 0.65f, tip.y - pinR * 0.55f,
                        headCenter.x - pinR, headCenter.y + pinR * 0.4f,
                        headCenter.x - pinR, headCenter.y,
                    )
                    cubicTo(
                        headCenter.x - pinR, headCenter.y - pinR * 0.62f,
                        headCenter.x - pinR * 0.55f, headCenter.y - pinR,
                        headCenter.x, headCenter.y - pinR,
                    )
                    cubicTo(
                        headCenter.x + pinR * 0.55f, headCenter.y - pinR,
                        headCenter.x + pinR, headCenter.y - pinR * 0.62f,
                        headCenter.x + pinR, headCenter.y,
                    )
                    cubicTo(
                        headCenter.x + pinR, headCenter.y + pinR * 0.4f,
                        tip.x + pinR * 0.65f, tip.y - pinR * 0.55f,
                        tip.x, tip.y,
                    )
                    close()
                }
                drawPath(pin, Color.Black.copy(alpha = 0.45f))
                drawPath(pin, style.pinOuterColor)
                drawPath(pin, Color.White.copy(alpha = 0.85f), style = Stroke(width = 1.2f * density))
                drawCircle(style.pinInnerColor, radius = pinR * 0.38f, center = headCenter)
            }
        }
    }
}

/** Small orb logo mark for the header: ring + glowing core. */
private fun DrawScope.drawMiniOrb(phase: Float) {
    val centre = Offset(size.width / 2f, size.height / 2f)
    val r = size.minDimension * 0.42f
    drawArc(
        Brush.sweepGradient(
            listOf(Color(0xFF6FD6F7), Color(0xFF3B82F6), Color(0xFFA6F3FA), Color(0xFF6FD6F7)),
            centre,
        ),
        startAngle = phase * 360f, sweepAngle = 320f, useCenter = false,
        topLeft = Offset(centre.x - r, centre.y - r), size = Size(r * 2, r * 2),
        style = Stroke(width = r * 0.22f, cap = StrokeCap.Round),
    )
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFFA6F3FA), Color(0xFF3B82F6), Color(0xFF1B5D92)),
            center = Offset(centre.x - r * 0.2f, centre.y - r * 0.25f), radius = r * 0.9f,
        ),
        r * 0.52f, centre,
    )
}

