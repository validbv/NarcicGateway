package dev.valid7996.narcicgeteway.ui.home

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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Orb (گوی) home theme, third beside Classic and Lotus. Owner replaced the
 * nautilus shell entirely (2026-12-29): connect button is a Signal Orb
 * inside a harmonised Orb ring behind it (orb ~53% of the ring diameter,
 * one unit). Owner motion rule (2026-12-29): orb and ring are completely
 * still when stopped/disconnected and when connected (static glow only);
 * on tap/connecting the orb rolls its Thinking wave and the ring only
 * lights up (glow pulse + orbiting light, no ring rotation/scaling).
 * Adapted in Compose Canvas from the React Bits
 * Signal Orb / Orb visual ideas (no React/GLSL code copied).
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
    val serverName = configName?.takeIf { it.isNotBlank() }?.let(::cleanProfileName)
        ?: stringResource(Res.string.home_server_placeholder)
    val badgeCode = (netInfo.countryCode ?: countryCode)?.uppercase()
    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
    // Split-flap country name (owner 2026-12-29): real selected location,
    // ASCII uppercase; disconnected shows READY. Parsed from the real
    // server name "Amsterdam, Netherlands · Hysteria2" -> NETHERLANDS.
    val flapText = if (connected || busy) {
        val raw = serverName.substringAfter(',', "").substringBefore('·').trim()
            .ifBlank { serverName.substringBefore('·').trim() }
        raw.uppercase().filter { it in 'A'..'Z' || it == ' ' }.trim()
            .ifBlank { badgeCode ?: "READY" }
    } else "READY"
    val dl = formatRate(ui.downloadBps)
    val ul = formatRate(ui.uploadBps)

    // Real outlines of every country, shipped in the app resources.
    var countries by remember { mutableStateOf<List<ShellCountry>>(emptyList()) }
    LaunchedEffect(Unit) {
        countries = runCatching {
            parseShellCountries(Res.readBytes("files/world_countries.txt").decodeToString())
        }.getOrDefault(emptyList())
    }
    val selected = countries.firstOrNull { it.code == badgeCode }
        ?: countries.firstOrNull { badgeCode == "UK" && it.code == "GB" }
    val origin = countries.firstOrNull { it.code == "IR" }

    val pulse = if (motion.allowLoops && (connected || busy)) {
        val t = rememberInfiniteTransition(label = "shell-pulse")
        val v by t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Reverse),
            label = "shell-pulse-v",
        )
        v
    } else 0.5f
    // Phase drives ONLY the connecting motion (orb Thinking wave + ring
    // lighting). Idle/disconnected and connected are completely still:
    // no breathing, no wave, no orbit (owner 2026-12-29). Reduced motion
    // also freezes at the same calm frame.
    val phase = if (motion.allowLoops && busy) {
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
    // Map centre glides to the selected country on location change.
    val mapCx by animateFloatAsState(selected?.centroid?.x ?: 540f, tween(1000), label = "map-cx")
    val mapCy by animateFloatAsState(selected?.centroid?.y ?: 120f, tween(1000), label = "map-cy")

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
      Box(Modifier.fillMaxSize()) {
        // Neon Glyphs full background behind everything (owner 2026-12-29).
        NeonGlyphsBackground(
            isDark = palette.isDark,
            animate = motion.allowLoops,
            modifier = Modifier.fillMaxSize(),
        )
        Column(
            modifier = Modifier.fillMaxSize()
                .statusBarsPadding().padding(horizontal = 16.dp)
                .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp),
        ) {
            // Header like reference: round menu circle LEFT, logo + name next.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
            ) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(Brush.radialGradient(listOf(palette.cardPressed, palette.cardSecondary)))
                        .border(1.dp, palette.hairline, CircleShape).clickable(onClick = onOpenLogs),
                    contentAlignment = Alignment.Center,
                ) { Text("☰", color = palette.textPrimary, fontSize = 18.sp) }
                Spacer(Modifier.size(16.dp))
                Canvas(Modifier.size(34.dp)) { drawMiniOrb(phase) }
                Spacer(Modifier.size(10.dp))
                Text("Narcic", color = palette.textPrimary, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }

            // Thick-framed timer card, live map on the right inside it.
            // Compact height (owner 2026-12-29): width kept, bottom raised;
            // freed vertical space goes to the Orb ring centrepiece.
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(204.dp).clip(RoundedCornerShape(34.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                if (palette.isDark) Color(0xFF33414F) else Color(0xFFB9D2F0),
                                if (palette.isDark) Color(0xFF141C26) else Color(0xFF8FB6E4),
                                if (palette.isDark) Color(0xFF232F3D) else Color(0xFFD3E7FD),
                            ),
                        ),
                    ),
            ) {
                val cardW = maxWidth
                val timerSp = (cardW.value * 0.165f).coerceIn(48f, 68f).sp
                Box(
                    Modifier.fillMaxSize().padding(7.dp).clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    if (palette.isDark) Color(0xFF0A0F16) else Color(0xFFF4F9FF),
                                    if (palette.isDark) Color(0xFF0D1622) else Color(0xFFE1EDFB),
                                ),
                            ),
                        ),
                ) {
                    // World map: right side, all country outlines, selected
                    // country filled with its flag, animated route + pulse.
                    ShellMap(
                        countries = countries,
                        selected = selected,
                        origin = origin,
                        badgeCode = badgeCode,
                        centerX = mapCx,
                        centerY = mapCy,
                        pulse = pulse,
                        animate = motion.allowLoops && (connected || busy),
                        palette = palette,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Glass sheen diagonal like reference.
                    Canvas(Modifier.fillMaxSize()) {
                        val sheen = Path().apply {
                            moveTo(size.width * 0.38f, 0f)
                            lineTo(size.width * 0.58f, 0f)
                            lineTo(size.width * 0.40f, size.height)
                            lineTo(size.width * 0.22f, size.height)
                            close()
                        }
                        drawPath(sheen, Color.White.copy(alpha = if (palette.isDark) 0.045f else 0.20f))
                    }
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(11.dp).clip(CircleShape)
                                    .background(if (connected || busy) blue else palette.textTertiary),
                            )
                            Spacer(Modifier.size(10.dp))
                            Text(
                                when (ui.state) {
                                    ConnectionState.Connected -> "CONNECTED"
                                    ConnectionState.Connecting, ConnectionState.Reconnecting -> "CONNECTING"
                                    ConnectionState.Disconnecting ->
                                        stringResource(Res.string.home_status_stopping).uppercase()
                                    else -> stringResource(Res.string.home_status_ready).uppercase()
                                },
                                color = blue, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            shellTimerText(ui.elapsedSeconds), color = palette.textPrimary,
                            fontSize = timerSp, fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Default, maxLines = 1, softWrap = false,
                        )
                        Spacer(Modifier.height(4.dp))
                        SplitFlapText(
                            target = flapText,
                            maxWidthDp = (cardW.value * 0.58f - 44f).coerceAtLeast(120f),
                            palette = palette,
                            animate = motion.allowLoops,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            serverName, color = palette.textSecondary, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.62f),
                        )
                        Spacer(Modifier.weight(1f))
                        // Real metrics, ASCII always.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.padding(bottom = 2.dp),
                        ) {
                            Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRefreshPing)) {
                                ShellMetric("Ping", when {
                                    pingLoading -> "…"
                                    pingMs != null && pingMs > 0 -> "$pingMs ms"
                                    else -> "—"
                                }, palette.textSecondary, blue)
                            }
                            ShellMetric(stringResource(Res.string.home_download_label), "${dl.first} ${dl.second}", palette.textSecondary, palette.textPrimary)
                            ShellMetric(stringResource(Res.string.home_upload_label), "${ul.first} ${ul.second}", palette.textSecondary, palette.textPrimary)
                        }
                    }
                }
            }

            // Centrepiece: Orb ring behind the Signal Orb connect button,
            // harmonised as one unit (owner 2026-12-29: ring was huge, orb
            // small). Ring slightly smaller, orb much bigger: ring = 80%
            // of width capped by height so it never touches the card above
            // or Tap/server row below; orb = 53% of the ring diameter.
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val ringD = minOf(maxWidth * 0.80f, maxHeight * 0.92f, 360.dp)
                    .coerceAtLeast(150.dp)
                val orbD = ringD * 0.53f
                val centreX = maxWidth / 2
                val centreY = maxHeight * 0.53f
                Canvas(Modifier.fillMaxSize()) {
                    drawDottedArc(blue, pulse, palette.isDark)
                    drawOrbRing(
                        centre = Offset(centreX.toPx(), centreY.toPx()),
                        ringRadius = ringD.toPx() / 2f,
                        phase = phase,
                        active = connected,
                        busy = busy,
                        error = ui.state == ConnectionState.Error,
                        isDark = palette.isDark,
                    )
                }
                // Signal Orb button: whole orb is the tap target, press
                // scale 0.97 ease-out (Emil Kowalski motion rule).
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    if (pressed) 0.97f else 1f, tween(150), label = "orb-press",
                )
                Box(
                    Modifier.align(Alignment.TopStart)
                        .offset(x = centreX - orbD / 2, y = centreY - orbD / 2)
                        .size(orbD)
                        .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interaction, indication = null,
                            onClick = onToggleConnection,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawSignalOrb(
                            phase = phase,
                            state = ui.state,
                            isDark = palette.isDark,
                        )
                    }
                    if (percent != null) {
                        Text(
                            "$percent%", color = Color.White, fontWeight = FontWeight.Bold,
                            fontSize = (orbD.value * 0.17f).coerceIn(15f, 24f).sp,
                            fontFamily = FontFamily.Default,
                        )
                    } else {
                        Icon(
                            painterResource(Res.drawable.ic_power), null, tint = Color.White,
                            modifier = Modifier.size(orbD * 0.36f),
                        )
                    }
                }
            }

            // Real engine stage line (never fake), left like reference.
            Text(
                when {
                    busy -> ui.stageLabel?.takeIf { it.isNotBlank() }
                        ?: stringResource(Res.string.home_status_connecting)
                    ui.state == ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() }
                        ?: stringResource(Res.string.home_status_ready)
                    else -> ""
                },
                color = palette.textSecondary, fontSize = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.height(20.dp),
            )
            if (busy) {
                Text(
                    stringResource(
                        Res.string.home_connect_elapsed,
                        ui.engineLabel?.takeIf { it.isNotBlank() } ?: "VPN",
                        connectElapsedSeconds,
                    ),
                    color = palette.textTertiary, fontSize = 13.sp,
                )
            }
            Text(
                if (connected || busy) "Tap To Disconnect" else "Tap To Connect",
                color = palette.textSecondary, fontSize = 17.sp,
                modifier = Modifier.padding(vertical = 6.dp).clickable(onClick = onToggleConnection),
            )
            HorizontalDivider(color = palette.hairline)
            // Server row bottom-left: round flag + name/IP + switch circle.
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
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
                    Modifier.weight(1f, fill = false)
                        .clickable { if (ipText != null) onCopyIp(ipText) else onRefreshIp() },
                ) {
                    Text(
                        serverName, color = palette.textPrimary, fontSize = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        ipText ?: if (connected && netInfo.loading) stringResource(Res.string.home_ip_loading)
                        else stringResource(Res.string.home_ip_disconnected),
                        color = palette.textTertiary, fontSize = 13.sp,
                        fontFamily = FontFamily.Default, maxLines = 1,
                    )
                }
                Spacer(Modifier.size(16.dp))
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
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
 * Split-flap country name: mechanical departure-board tiles. On location
 * change each character clacks through intermediate glyphs, staggered
 * left-to-right, settling on the real country name. Tile size shrinks
 * with name length so long names (NETHERLANDS) fit the card's left
 * column on one line without touching timer or map. Reduced motion:
 * instant text.
 */
@Composable
private fun SplitFlapText(
    target: String,
    maxWidthDp: Float,
    palette: NaturalPalette,
    animate: Boolean,
) {
    var shown by remember { mutableStateOf(target) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(target, animate) {
        if (!animate) {
            shown = target
            return@LaunchedEffect
        }
        val charset = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val steps = target.length + 9
        for (step in 0 until steps) {
            tick = step
            shown = buildString {
                target.forEachIndexed { i, c ->
                    append(
                        when {
                            c == ' ' -> ' '
                            step > i + 7 -> c
                            else -> charset[(step * 3 + i * 5) % charset.length]
                        },
                    )
                }
            }
            delay(46)
        }
        shown = target
    }
    val len = max(target.length, 1)
    // Suitable size: fit one line in the left column, readable at a glance.
    val tileW = min(23f, (maxWidthDp - 2f * (len - 1)) / len).coerceAtLeast(9f)
    val tileH = tileW * 1.42f
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        shown.forEachIndexed { i, c ->
            val settled = shown == target
            Box(
                Modifier.size(width = tileW.dp, height = tileH.dp)
                    .graphicsLayer {
                        // Mechanical flip pulse while this tile is clacking.
                        rotationX = if (!settled && c != ' ') {
                            if ((tick + i) % 2 == 0) 14f else -14f
                        } else 0f
                        cameraDistance = 8f * density
                    }
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        Brush.verticalGradient(
                            if (palette.isDark) {
                                listOf(Color(0xFF1C2836), Color(0xFF0D1622), Color(0xFF16222F))
                            } else {
                                listOf(Color(0xFF2B3A4D), Color(0xFF16222F), Color(0xFF223146))
                            },
                        ),
                    )
                    .border(0.7.dp, palette.hairline, RoundedCornerShape(3.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    c.toString(), color = Color(0xFFA6F3FA),
                    fontSize = (tileW * 0.74f).coerceAtLeast(8f).sp,
                    fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default,
                    maxLines = 1, softWrap = false,
                )
                // Split line across the tile middle.
                Box(
                    Modifier.fillMaxWidth().height(0.8.dp)
                        .background(Color.Black.copy(alpha = 0.55f)),
                )
            }
        }
    }
}

@Composable
private fun ShellMetric(label: String, value: String, labelColor: Color, valueColor: Color) {
    Column {
        Text(label, color = labelColor, fontSize = 11.sp, maxLines = 1)
        Text(
            value, color = valueColor, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Default, maxLines = 1,
        )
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

private data class ShellCountry(
    val code: String,
    val centroid: Offset,
    val polygons: List<List<Offset>>,
)

private fun parseShellCountries(text: String): List<ShellCountry> =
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
        if (polys.isEmpty()) null else ShellCountry(parts[0], Offset(cx, cy), polys)
    }.toList()

@Composable
private fun ShellMap(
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
) {
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        // Map window: right ~58% of the card, ~120 world units wide, so the
        // selected country shape is large and clear like the reference
        // (Finland fills the right side); neighbours stay visible around it.
        val mapLeft = w * 0.42f
        // Tighter zoom (was /120): small selected countries (Netherlands
        // on device) were tiny; /78 makes shape+flag readable like the
        // reference Finland while neighbours stay visible.
        val scale = (w * 0.58f).value / 78f // dp per world unit
        fun project(p: Offset): Offset = Offset(
            mapLeft.value + (w * 0.29f).value + (p.x - centerX) * scale,
            h.value * 0.46f + (p.y - centerY) * scale,
        )

        Canvas(Modifier.fillMaxSize()) {
            val s = scale * density
            fun px(p: Offset): Offset {
                val d = project(p)
                return Offset(d.x * density, d.y * density)
            }
            // Dotted texture over the map area.
            var gx = size.width * 0.44f
            while (gx < size.width) {
                var gy = 6f
                while (gy < size.height) {
                    drawCircle(palette.textTertiary.copy(alpha = 0.16f), 1.6f, Offset(gx, gy))
                    gy += 14f
                }
                gx += 14f
            }
            // Every country outline, faint; land fill slightly lighter.
            for (country in countries) {
                val isSel = country.code == selected?.code
                for (poly in country.polygons) {
                    if (poly.size < 3) continue
                    val path = Path().apply {
                        val first = px(poly.first())
                        moveTo(first.x, first.y)
                        for (pt in poly.drop(1)) {
                            val o = px(pt)
                            lineTo(o.x, o.y)
                        }
                        close()
                    }
                    if (!isSel) {
                        drawPath(path, palette.textTertiary.copy(alpha = if (palette.isDark) 0.10f else 0.14f))
                        drawPath(
                            path, palette.textSecondary.copy(alpha = 0.38f),
                            style = Stroke(width = 1.1f),
                        )
                    }
                }
            }
            // Selected country: blue under-fill + bright outline (flag asset
            // is clipped over the largest polygon below).
            if (selected != null) {
                for (poly in selected.polygons) {
                    if (poly.size < 3) continue
                    val path = Path().apply {
                        val first = px(poly.first())
                        moveTo(first.x, first.y)
                        for (pt in poly.drop(1)) {
                            val o = px(pt)
                            lineTo(o.x, o.y)
                        }
                        close()
                    }
                    drawPath(path, Color(0xFF1B5D92).copy(alpha = 0.72f + 0.20f * pulse))
                    drawPath(path, Color(0xFFA6F3FA), style = Stroke(width = 3.2f))
                }
                // Pulse rings at the selected country.
                val c = px(selected.centroid)
                val base = 14f + 26f * pulse
                drawCircle(Color(0xFF3B82F6).copy(alpha = 0.35f * (1f - pulse)), base, c, style = Stroke(2.5f))
                drawCircle(Color(0xFF3B82F6).copy(alpha = 0.22f * (1f - pulse)), base * 1.7f, c, style = Stroke(2f))
                drawCircle(Color.White, 4.5f, c)
                drawCircle(Color(0xFF3B82F6), 3.2f, c)
            }
            // Animated dashed route Iran -> selected country, moving dot.
            if (origin != null && selected != null && origin.code != selected.code) {
                val a = px(origin.centroid)
                val b = px(selected.centroid)
                val ctrl = Offset((a.x + b.x) / 2f, min(a.y, b.y) - size.height * 0.22f)
                val route = Path().apply {
                    moveTo(a.x, a.y)
                    quadraticTo(ctrl.x, ctrl.y, b.x, b.y)
                }
                drawPath(
                    route, Color(0xFF6FD6F7).copy(alpha = 0.75f),
                    style = Stroke(
                        width = 2.4f, cap = StrokeCap.Round,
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
                    drawCircle(Color(0xFFA6F3FA).copy(alpha = 0.35f), 9f, dot)
                    drawCircle(Color.White, 4f, dot)
                }
                drawCircle(Color(0xFF6FD6F7), 3.5f, a)
            }
            // Scale hint so `s` is not unused on tiny maps.
            if (s <= 0f) drawCircle(Color.Transparent, 0f, Offset.Zero)
        }

        // Flag fill: real flag asset clipped to the selected country's
        // largest polygon shape, exactly like Finland in the reference.
        val largest = selected?.polygons?.maxByOrNull { it.size }
        if (selected != null && largest != null && !badgeCode.isNullOrBlank()) {
            val pts = largest.map { project(it) }
            val minX = pts.minOf { it.x }
            val maxX = pts.maxOf { it.x }
            val minY = pts.minOf { it.y }
            val maxY = pts.maxOf { it.y }
            val rawBw = max(maxX - minX, 8f)
            val rawBh = max(maxY - minY, 8f)
            // Minimum flag-fill size so small countries stay readable;
            // shape normalizes by the raw bounds, so it stretches to fit.
            val bw = max(rawBw, 36f)
            val bh = max(rawBh, 36f)
            val shape = GenericShape { size, _ ->
                pts.forEachIndexed { i, p ->
                    val x = (p.x - minX) / rawBw * size.width
                    val y = (p.y - minY) / rawBh * size.height
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            Box(
                Modifier.offset(x = (minX - (bw - rawBw) / 2f).dp, y = (minY - (bh - rawBh) / 2f).dp)
                    .size(width = bw.dp, height = bh.dp)
                    .clip(shape),
                contentAlignment = Alignment.Center,
            ) {
                FlagBadge(
                    countryCode = badgeCode,
                    size = max(bw / 1.4f, bh).dp,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Orb ring background + Signal Orb button, adapted in Canvas from the
// React Bits visual ideas (owner request 2026-12-29; no React/GLSL copied):
//  - Orb: glowing ring behind the orb, harmonised size/colour. Still when
//    idle/connected; on tap/connecting it only lights up (glow pulse +
//    orbiting light) — the ring itself never rotates or scales.
//  - Signal Orb: glowing sphere, completely still when stopped/connected;
//    Thinking wave rolls through its centre only while connecting.
// ---------------------------------------------------------------------------

// Dotted arc curving under the compact map card, above the Orb ring.
// Restored after the orb rewrite dropped the definition but kept the call
// (build #68). Lowered/thinned vs the shell version so it stays clear of
// the card metrics (Ping) above and the ring below.
private fun DrawScope.drawDottedArc(blue: Color, pulse: Float, isDark: Boolean) {
    val cx = size.width * 0.54f
    val cy = -size.height * 0.46f
    val r = size.height * 0.60f
    val band = Path()
    val steps = 48
    for (i in 0..steps) {
        val a = PI * (0.18 + 0.64 * i / steps)
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        if (i == 0) band.moveTo(x, y) else band.lineTo(x, y)
    }
    drawPath(
        band, if (isDark) Color(0xFF0A1E38) else Color(0xFFB9D2F0),
        style = Stroke(width = size.height * 0.055f, cap = StrokeCap.Round),
    )
    for (i in 0..36) {
        val a = PI * (0.20 + 0.60 * i / 36.0)
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        val glow = 0.45f + 0.55f * (0.5f + 0.5f * sin(pulse * PI * 2 + i * 0.55))
        drawCircle(blue.copy(alpha = 0.30f * glow.toFloat()), size.width * 0.016f, Offset(x, y))
        drawCircle(Color(0xFFA6F3FA).copy(alpha = glow.toFloat()), size.width * 0.0075f, Offset(x, y))
        // Tick marks just inside the band.
        val r2 = r - size.height * 0.035f
        drawLine(
            Color(0xFF6FD6F7).copy(alpha = 0.55f),
            Offset(cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat()),
            Offset(cx + ((r2 - size.height * 0.015f) * cos(a)).toFloat(), cy + ((r2 - size.height * 0.015f) * sin(a)).toFloat()),
            strokeWidth = 1.6f,
        )
    }
}

private fun DrawScope.drawOrbRing(
    centre: Offset,
    ringRadius: Float,
    phase: Float,
    active: Boolean,
    busy: Boolean,
    error: Boolean,
    isDark: Boolean,
) {
    // Lighting pulse only while connecting; geometry never moves.
    val breathe = 0.5f + 0.5f * sin(phase * PI * 2).toFloat()
    val r = ringRadius
    val swirl = if (error) {
        listOf(
            Color(0xFFFF7A6B), Color(0xFFE5484D), Color(0xFF7A1F2B),
            Color(0xFFFFB3A7), Color(0xFFE5484D), Color(0xFFFF7A6B),
        )
    } else {
        listOf(
            Color(0xFF6FD6F7), Color(0xFF3B82F6), Color(0xFF1B5D92),
            Color(0xFFA6F3FA), Color(0xFF6FD6F7), Color(0xFF3B82F6),
        )
    }
    val glowAlpha = when {
        busy -> 0.34f + 0.14f * breathe
        active || error -> 0.30f
        else -> 0.20f
    }
    // Soft halo behind the ring.
    drawCircle(
        Brush.radialGradient(
            colors = listOf(
                swirl[2].copy(alpha = glowAlpha * 0.55f),
                swirl[1].copy(alpha = glowAlpha * 0.22f),
                Color.Transparent,
            ),
            center = centre, radius = r * 1.18f,
        ),
        r * 1.18f, centre,
    )
    // Ring band: layered sweep-gradient arcs, thinner/elegant, FIXED in
    // place (no rotation ever). Only its lighting changes: brighter and
    // pulsing while connecting, steady glow otherwise.
    val topLeft = Offset(centre.x - r, centre.y - r)
    val arcSize = Size(r * 2, r * 2)
    drawArc(
        Brush.sweepGradient(swirl, centre), startAngle = 0f, sweepAngle = 360f,
        useCenter = false, topLeft = topLeft, size = arcSize,
        style = Stroke(width = r * 0.10f, cap = StrokeCap.Round),
        alpha = glowAlpha,
    )
    drawArc(
        Brush.sweepGradient(swirl.reversed(), centre), startAngle = 40f, sweepAngle = 300f,
        useCenter = false, topLeft = topLeft, size = arcSize,
        style = Stroke(width = r * 0.050f, cap = StrokeCap.Round),
        alpha = if (busy) 0.80f + 0.20f * breathe else 0.85f,
    )
    drawArc(
        Brush.sweepGradient(
            listOf(Color.Transparent, swirl[4], swirl[3], Color.Transparent), centre,
        ),
        startAngle = 0f, sweepAngle = 360f, useCenter = false,
        topLeft = Offset(centre.x - r * 0.94f, centre.y - r * 0.94f),
        size = Size(r * 1.88f, r * 1.88f),
        style = Stroke(width = r * 0.025f, cap = StrokeCap.Round),
        alpha = if (busy) 0.65f + 0.35f * breathe else 0.8f,
    )
    // Bright core line of the ring.
    drawCircle(
        if (isDark) Color(0xFFA6F3FA) else Color(0xFF6FD6F7),
        r, centre, style = Stroke(width = r * 0.012f + 1f),
        alpha = when {
            busy -> 0.65f + 0.35f * breathe
            active -> 0.85f
            else -> 0.55f
        },
    )
    // Orbiting light with a fading trail: lighting effect while
    // connecting only; idle/connected ring is completely still.
    if (busy) for (i in 0..14) {
        val a = (phase - i * 0.012f) * PI * 2
        val pos = Offset(centre.x + (r * cos(a)).toFloat(), centre.y + (r * sin(a)).toFloat())
        val f = 1f - i / 15f
        drawCircle(swirl[4].copy(alpha = 0.16f * f), r * 0.055f * f + 2f, pos)
        if (i == 0) {
            drawCircle(Color.White.copy(alpha = 0.95f), r * 0.020f + 2f, pos)
        }
    }
}

private fun DrawScope.drawSignalOrb(phase: Float, state: ConnectionState, isDark: Boolean) {
    val centre = Offset(size.width / 2f, size.height / 2f)
    val r = size.minDimension / 2f
    val busy = state == ConnectionState.Connecting || state == ConnectionState.Reconnecting
    val connected = state == ConnectionState.Connected
    val error = state == ConnectionState.Error
    val breathe = 0.5f + 0.5f * sin(phase * PI * 2).toFloat()
    val core = when {
        error -> listOf(Color(0xFFFFB3A7), Color(0xFFE5484D), Color(0xFF7A1F2B))
        connected -> listOf(Color(0xFFA6F3FA), Color(0xFF3B82F6), Color(0xFF1B5D92))
        busy -> listOf(Color(0xFFA6F3FA), Color(0xFF6FD6F7), Color(0xFF1B5D92))
        else -> listOf(Color(0xFFA6F3FA), Color(0xFF3B82F6), Color(0xFF1B5D92))
    }
    // Outer glow: static when idle/connected, lighting pulse while
    // connecting. The orb itself never breathes or scales.
    drawCircle(
        Brush.radialGradient(
            colors = listOf(
                core[1].copy(
                    alpha = when {
                        busy -> 0.42f + 0.10f * breathe
                        connected || error -> 0.40f
                        else -> 0.26f
                    },
                ),
                Color.Transparent,
            ),
            center = centre, radius = r * 1.22f,
        ),
        r * 1.22f, centre,
    )
    // Sphere body.
    drawCircle(
        Brush.radialGradient(
            colors = core,
            center = Offset(centre.x - r * 0.32f, centre.y - r * 0.38f),
            radius = r * 1.35f,
        ),
        r * 0.94f, centre,
    )
    // Thinking wave rolling through the centre, clipped to the sphere:
    // ONLY while connecting (owner: orb must not move at all when
    // stopped; it moves when tapped). Idle/connected/error: no wave,
    // just the static sphere + specular highlight below.
    val clip = Path().apply { addOval(androidx.compose.ui.geometry.Rect(centre.x - r * 0.94f, centre.y - r * 0.94f, centre.x + r * 0.94f, centre.y + r * 0.94f)) }
    clipPath(clip) {
        val bands = if (busy) 3 else 0
        for (band in 0 until bands) {
            val amp = r * (0.20f - band * 0.045f)
            val yOff = (band - (bands - 1) / 2f) * r * 0.20f
            val wave = Path()
            val steps = 56
            for (i in 0..steps) {
                val x = centre.x - r + (2f * r) * i / steps
                val nx = (x - centre.x) / r
                val envelope = max(0f, 1f - nx * nx)
                val y = centre.y + yOff + amp * envelope *
                    sin(nx * 4.2f - phase * PI.toFloat() * 4f + band * 1.15f)
                if (i == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
            }
            drawPath(
                wave,
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White, core[0], Color.Transparent),
                ),
                style = Stroke(width = r * 0.045f, cap = StrokeCap.Round),
                alpha = 0.95f - band * 0.22f,
            )
            // Particles riding the Thinking wave.
            run {
                for (k in 0..7) {
                    val nx = -0.85f + ((k / 8f + phase * 1.6f) % 1f) * 1.7f
                    val envelope = max(0f, 1f - nx * nx)
                    val y = centre.y + yOff + amp * envelope *
                        sin(nx * 4.2f - phase * PI.toFloat() * 4f + band * 1.15f)
                    drawCircle(
                        Color.White.copy(alpha = 0.85f * envelope),
                        r * 0.022f + 1f, Offset(centre.x + nx * r, y),
                    )
                }
            }
        }
        // Top-left specular highlight.
        drawCircle(
            Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.55f), Color.Transparent),
                center = Offset(centre.x - r * 0.36f, centre.y - r * 0.42f),
                radius = r * 0.55f,
            ),
            r * 0.55f, Offset(centre.x - r * 0.36f, centre.y - r * 0.42f),
        )
    }
    // Rim light.
    drawCircle(
        if (isDark) Color(0xFFA6F3FA) else Color(0xFF6FD6F7),
        r * 0.94f, centre, style = Stroke(width = 2f), alpha = 0.75f,
    )
    // Connected: still orb, steady rim/glow only (no ripples, no wave).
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

/**
 * Neon Glyphs full background (owner 2026-12-29, React Bits idea adapted
 * in Canvas, no React/GLSL copied): deep field of glowing glyphs floating
 * at varying depth over a dark navy base, bloom via layered alpha strokes,
 * slow upward drift + sway + twinkle, parallax by depth, vignette edge
 * fade so card/text stay readable. Palette exactly from the owner's URL:
 * a6f3fa, 3b82f6, 6fd6f7, 3b82f6, 1b5d92. Light mode: pale blue-grey base,
 * soft low-alpha glyphs. Field precomputed once (seeded); reduced motion
 * renders it static. Draw uses only line/circle primitives, no per-frame
 * Path allocations.
 */
private data class NeonGlyph(
    val x: Float,          // 0..1 of width
    val y: Float,          // 0..1 of height
    val depth: Float,      // 0 far .. 1 near
    val kind: Int,         // glyph shape 0..7
    val colorIndex: Int,   // into neon palette
    val phase: Float,      // twinkle/sway phase 0..1
    val drift: Float,      // upward drift speed factor
    val spin: Float,       // slow rotation factor (signed)
)

private val neonGlyphPalette = listOf(
    Color(0xFFA6F3FA), Color(0xFF3B82F6), Color(0xFF6FD6F7),
    Color(0xFF3B82F6), Color(0xFF1B5D92),
)

@Composable
private fun NeonGlyphsBackground(isDark: Boolean, animate: Boolean, modifier: Modifier = Modifier) {
    val glyphs = remember {
        val rnd = Random(20261229)
        List(120) {
            val depth = rnd.nextFloat().let { it * it * 0.7f + it * 0.3f }
            NeonGlyph(
                x = rnd.nextFloat(),
                y = rnd.nextFloat(),
                depth = depth,
                kind = rnd.nextInt(8),
                colorIndex = rnd.nextInt(neonGlyphPalette.size),
                phase = rnd.nextFloat(),
                drift = 0.25f + rnd.nextFloat() * 0.75f,
                spin = (rnd.nextFloat() - 0.5f) * 2f,
            )
        }.sortedBy { it.depth }
    }
    val phase = if (animate) {
        val t = rememberInfiniteTransition(label = "neon-glyphs")
        val v by t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(36000, easing = LinearEasing), RepeatMode.Restart),
            label = "neon-glyphs-v",
        )
        v
    } else 0f
    Canvas(modifier) {
        // Deep navy base (pale coordinated base in light mode).
        drawRect(
            Brush.verticalGradient(
                if (isDark) listOf(Color(0xFF020814), Color(0xFF04122B), Color(0xFF02060F))
                else listOf(Color(0xFFEDF4FC), Color(0xFFDCEBFA), Color(0xFFF4F9FF)),
            ),
        )
        val w = size.width
        val h = size.height
        val unit = size.minDimension
        for (g in glyphs) {
            // Slow upward drift, faster for near glyphs (parallax), wraps.
            val yy = ((g.y - phase * 0.05f * g.drift * (0.3f + g.depth)) % 1f + 1f) % 1f
            val sway = sin((phase + g.phase) * 2f * PI.toFloat()) * 0.012f * (0.4f + g.depth)
            val cx = (g.x + sway) * w
            val cy = yy * h
            val r = unit * (0.006f + g.depth * 0.020f)
            val twinkle = 0.72f + 0.28f * sin((phase * 3f + g.phase) * 2f * PI.toFloat())
            val baseAlpha = (if (isDark) 0.10f + g.depth * 0.52f else 0.05f + g.depth * 0.26f) * twinkle
            val color = neonGlyphPalette[g.colorIndex]
            val rot = g.phase * 360f + phase * 40f * g.spin
            // Bloom: wide faint halo stroke, mid glow, bright core; plus a
            // slight cyan/blue color-split offset copy for the neon edge.
            drawNeonGlyph(g.kind, cx + r * 0.16f, cy, r, rot,
                Color(0xFF6FD6F7), baseAlpha * 0.20f, r * 0.34f)
            drawNeonGlyph(g.kind, cx - r * 0.16f, cy, r, rot,
                Color(0xFF3B82F6), baseAlpha * 0.20f, r * 0.34f)
            drawNeonGlyph(g.kind, cx, cy, r, rot, color, baseAlpha * 0.30f, r * 0.52f)
            drawNeonGlyph(g.kind, cx, cy, r, rot, color, baseAlpha * 0.55f, r * 0.28f)
            drawNeonGlyph(g.kind, cx, cy, r, rot,
                if (isDark) Color(0xFFA6F3FA) else color, baseAlpha, r * 0.14f)
        }
        // Vignette / edge fade: keeps centre content focal and readable.
        drawRect(
            Brush.radialGradient(
                colors = listOf(
                    Color.Transparent,
                    (if (isDark) Color(0xFF01040C) else Color(0xFFC9DEF5)).copy(alpha = 0.55f),
                ),
                center = Offset(w / 2f, h * 0.46f),
                radius = max(w, h) * 0.72f,
            ),
        )
    }
}

/** One neon glyph drawn with line/circle primitives only. */
private fun DrawScope.drawNeonGlyph(
    kind: Int, cx: Float, cy: Float, r: Float, rotDeg: Float,
    color: Color, alpha: Float, stroke: Float,
) {
    if (alpha <= 0.003f) return
    val c = color.copy(alpha = alpha.coerceIn(0f, 1f))
    val wdt = max(stroke, 1f)
    rotate(rotDeg, Offset(cx, cy)) {
        when (kind) {
            0 -> { // plus
                drawLine(c, Offset(cx - r, cy), Offset(cx + r, cy), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx, cy - r), Offset(cx, cy + r), wdt, StrokeCap.Round)
            }
            1 -> { // diamond
                drawLine(c, Offset(cx, cy - r), Offset(cx + r * 0.7f, cy), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx + r * 0.7f, cy), Offset(cx, cy + r), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx, cy + r), Offset(cx - r * 0.7f, cy), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx - r * 0.7f, cy), Offset(cx, cy - r), wdt, StrokeCap.Round)
            }
            2 -> // ring
                drawCircle(c, r * 0.72f, Offset(cx, cy), style = Stroke(width = wdt))
            3 -> { // triangle
                drawLine(c, Offset(cx, cy - r), Offset(cx + r * 0.85f, cy + r * 0.7f), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx + r * 0.85f, cy + r * 0.7f), Offset(cx - r * 0.85f, cy + r * 0.7f), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx - r * 0.85f, cy + r * 0.7f), Offset(cx, cy - r), wdt, StrokeCap.Round)
            }
            4 -> { // X
                drawLine(c, Offset(cx - r * 0.75f, cy - r * 0.75f), Offset(cx + r * 0.75f, cy + r * 0.75f), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx + r * 0.75f, cy - r * 0.75f), Offset(cx - r * 0.75f, cy + r * 0.75f), wdt, StrokeCap.Round)
            }
            5 -> { // rune: stem with two branches
                drawLine(c, Offset(cx, cy - r), Offset(cx, cy + r), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx, cy - r * 0.55f), Offset(cx + r * 0.75f, cy - r * 0.95f), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx, cy + r * 0.05f), Offset(cx + r * 0.75f, cy - r * 0.35f), wdt, StrokeCap.Round)
            }
            6 -> // dot with halo ring
                drawCircle(c, r * 0.30f, Offset(cx, cy))
            else -> { // chevron
                drawLine(c, Offset(cx - r * 0.8f, cy + r * 0.45f), Offset(cx, cy - r * 0.55f), wdt, StrokeCap.Round)
                drawLine(c, Offset(cx, cy - r * 0.55f), Offset(cx + r * 0.8f, cy + r * 0.45f), wdt, StrokeCap.Round)
            }
        }
    }
}
