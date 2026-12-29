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
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Shell (صدف) home theme, third beside Classic and Lotus, built exactly to
 * the blue nautilus reference: menu circle top-left + logo, thick-framed
 * timer card with a live world map on its right (real outlines of all 178
 * countries from files/world_countries.txt, selected country filled with
 * its flag from files/flags/<code>.svg, animated route + pulse), glowing
 * dotted arc under the card, big glossy spiral shell whose hub centre is
 * the power button, then Tap-to-connect and the server row bottom-left.
 *
 * Layout is forced LTR like the reference even in Persian; Persian strings
 * stay Persian. All numbers are real state and always ASCII digits.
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
    val blue = Color(0xFF3B9BFF)
    val serverName = configName?.takeIf { it.isNotBlank() }?.let(::cleanProfileName)
        ?: stringResource(Res.string.home_server_placeholder)
    val badgeCode = (netInfo.countryCode ?: countryCode)?.uppercase()
    val ipText = netInfo.ipv4?.takeIf { it.isNotBlank() }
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
    // Map centre glides to the selected country on location change.
    val mapCx by animateFloatAsState(selected?.centroid?.x ?: 540f, tween(1000), label = "map-cx")
    val mapCy by animateFloatAsState(selected?.centroid?.y ?: 120f, tween(1000), label = "map-cy")

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier.fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(palette.bgCanvas, palette.headerTint, palette.bgCanvas),
                    ),
                )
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
                Canvas(Modifier.size(34.dp)) { drawMiniShell() }
                Spacer(Modifier.size(10.dp))
                Text("Narcic", color = palette.textPrimary, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }

            // Thick-framed timer card, live map on the right inside it.
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(252.dp).clip(RoundedCornerShape(34.dp))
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
                val timerSp = (cardW.value * 0.185f).coerceIn(54f, 78f).sp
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
                    Column(Modifier.padding(horizontal = 22.dp, vertical = 20.dp)) {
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
                        Spacer(Modifier.height(8.dp))
                        Text(
                            shellTimerText(ui.elapsedSeconds), color = palette.textPrimary,
                            fontSize = timerSp, fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Default, maxLines = 1, softWrap = false,
                        )
                        Text(
                            serverName, color = palette.textSecondary, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(0.62f),
                        )
                        Spacer(Modifier.weight(1f))
                        // Real metrics, ASCII always.
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            modifier = Modifier.padding(bottom = 8.dp),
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

            // Big glossy nautilus shell; hub centre is the power button.
            // Glowing dotted arc curves over the wing under the card.
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val shellW = maxWidth
                val shellH = maxHeight
                val hubX = shellW * 0.52f
                val hubY = shellH * 0.62f
                Canvas(Modifier.fillMaxSize()) {
                    drawDottedArc(blue, pulse, palette.isDark)
                    drawNautilus(connected || busy, pulse)
                }
                val btn = (min(shellW.value, shellH.value) * 0.17f).dp
                Box(
                    Modifier.align(Alignment.TopStart)
                        .offset(x = hubX - btn / 2, y = hubY - btn / 2)
                        .size(btn).clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF9FD2FF), Color(0xFF2B8BF5), Color(0xFF0B5CBC)),
                            ),
                        )
                        .border(2.dp, Color(0xFF083A6E), CircleShape)
                        .clickable(onClick = onToggleConnection),
                    contentAlignment = Alignment.Center,
                ) {
                    if (percent != null) {
                        Text(
                            "$percent%", color = Color.White, fontWeight = FontWeight.Bold,
                            fontSize = 17.sp, fontFamily = FontFamily.Default,
                        )
                    } else {
                        Icon(
                            painterResource(Res.drawable.ic_power), null, tint = Color.White,
                            modifier = Modifier.size(btn * 0.52f),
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
                    drawPath(path, Color(0xFF1B74DC).copy(alpha = 0.72f + 0.20f * pulse))
                    drawPath(path, Color(0xFFD6EEFF), style = Stroke(width = 3.2f))
                }
                // Pulse rings at the selected country.
                val c = px(selected.centroid)
                val base = 14f + 26f * pulse
                drawCircle(Color(0xFF3B9BFF).copy(alpha = 0.35f * (1f - pulse)), base, c, style = Stroke(2.5f))
                drawCircle(Color(0xFF3B9BFF).copy(alpha = 0.22f * (1f - pulse)), base * 1.7f, c, style = Stroke(2f))
                drawCircle(Color.White, 4.5f, c)
                drawCircle(Color(0xFF2B8BF5), 3.2f, c)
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
                    route, Color(0xFF7CC0FF).copy(alpha = 0.75f),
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
                    drawCircle(Color(0xFFB9DEFF).copy(alpha = 0.35f), 9f, dot)
                    drawCircle(Color.White, 4f, dot)
                }
                drawCircle(Color(0xFF7CC0FF), 3.5f, a)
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
// Glossy nautilus shell: one logarithmic spiral band of curved chambers,
// each filled with a radial gradient + inset highlight, dark septa, tick
// marks on the outer rim, wing sweeping up-left under the card.
// Hub centre = (0.52w, 0.62h), matching the power button position.
// ---------------------------------------------------------------------------

private fun DrawScope.drawDottedArc(blue: Color, pulse: Float, isDark: Boolean) {
    // Dark band + glowing dots + ticks curving under the card, over the wing.
    val cx = size.width * 0.54f
    // Lower than before: on device the arc overlapped the Ping value.
    val cy = -size.height * 0.46f
    val r = size.height * 0.66f
    val band = Path()
    val steps = 48
    for (i in 0..steps) {
        val a = PI * (0.18 + 0.64 * i / steps)
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        if (i == 0) band.moveTo(x, y) else band.lineTo(x, y)
    }
    drawPath(
        band, if (isDark) Color(0xFF1A242F) else Color(0xFFB9D2F0),
        style = Stroke(width = size.height * 0.058f, cap = StrokeCap.Round),
    )
    for (i in 0..36) {
        val a = PI * (0.20 + 0.60 * i / 36.0)
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        val glow = 0.45f + 0.55f * (0.5f + 0.5f * sin(pulse * PI * 2 + i * 0.55))
        drawCircle(blue.copy(alpha = 0.30f * glow.toFloat()), size.width * 0.016f, Offset(x, y))
        drawCircle(Color(0xFF9FD2FF).copy(alpha = glow.toFloat()), size.width * 0.0075f, Offset(x, y))
        // Tick marks just inside the band.
        val r2 = r - size.height * 0.045f
        drawLine(
            Color(0xFF7CC0FF).copy(alpha = 0.55f),
            Offset(cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat()),
            Offset(cx + ((r2 - size.height * 0.018f) * cos(a)).toFloat(), cy + ((r2 - size.height * 0.018f) * sin(a)).toFloat()),
            strokeWidth = 1.6f,
        )
    }
}

private fun DrawScope.drawNautilus(active: Boolean, pulse: Float) {
    val hub = Offset(size.width * 0.52f, size.height * 0.62f)
    val r0 = min(size.width * 0.47f, size.height * 0.64f)
    val thetaStart = PI * 212.0 / 180.0 // wing tip sweeping up-left under the card
    val k = 0.115 // spiral decay; one turn shrinks to ~48%, chambers grow along the spiral
    fun radiusAt(theta: Double): Float = (r0 * exp(-k * (theta - thetaStart))).toFloat()
    fun pointAt(theta: Double, r: Float): Offset =
        Offset(hub.x + (r * cos(theta)).toFloat(), hub.y + (r * sin(theta)).toFloat())

    // Soft shadow under the shell.
    drawCircle(Color.Black.copy(alpha = 0.35f), r0 * 0.92f, Offset(hub.x + r0 * 0.06f, hub.y + r0 * 0.14f))
    if (active) {
        drawCircle(
            Color(0xFF3B9BFF).copy(alpha = 0.10f + 0.08f * pulse),
            r0 * 1.08f, hub,
        )
    }

    // Deep saturated blues like the reference (device build read pale/
    // washed-out with the previous light bases).
    val bases = listOf(
        Color(0xFF2E8CF0), Color(0xFF1B74DC), Color(0xFF0E5FB8), Color(0xFF2B84E8),
        Color(0xFF4AA3F5), Color(0xFF1668C8), Color(0xFF0A4E9E),
    )
    val total = PI * 2 * 3.15
    var theta = thetaStart
    var index = 0
    while (theta < thetaStart + total) {
        // Wing chambers are wider; inner chambers tighten.
        val step = when {
            index == 0 -> PI * 68.0 / 180.0
            index == 1 -> PI * 52.0 / 180.0
            index == 2 -> PI * 42.0 / 180.0
            else -> PI * 32.0 / 180.0
        }
        val theta2 = min(theta + step, thetaStart + total)
        // Chamber polygon: outer spiral edge, curved septum, inner spiral
        // edge (one turn later), curved septum back.
        val outerPts = (0..12).map { j ->
            val t = theta + (theta2 - theta) * j / 12.0
            pointAt(t, radiusAt(t))
        }
        val innerPts = (12 downTo 0).map { j ->
            val t = theta + (theta2 - theta) * j / 12.0
            pointAt(t, radiusAt(t + PI * 2))
        }
        fun septum(from: Offset, to: Offset, angle: Double): List<Offset> =
            (1..5).map { j ->
                val f = j / 6.0
                // Bow the septum toward the hub, concave like the reference.
                val bow = sin(f * PI) * r0 * 0.075f
                Offset(
                    (from.x + (to.x - from.x) * f - cos(angle) * bow).toFloat(),
                    (from.y + (to.y - from.y) * f - sin(angle) * bow).toFloat(),
                )
            }
        val pts = outerPts + septum(outerPts.last(), innerPts.first(), theta2) +
            innerPts + septum(innerPts.last(), outerPts.first(), theta)
        val path = Path().apply {
            moveTo(pts.first().x, pts.first().y)
            for (p in pts.drop(1)) lineTo(p.x, p.y)
            close()
        }
        val centroid = Offset(pts.map { it.x }.average().toFloat(), pts.map { it.y }.average().toFloat())
        val chamberR = max(
            pts.maxOf { kotlin.math.hypot(it.x - centroid.x, it.y - centroid.y) },
            6f,
        )
        val base = bases[index % bases.size]
        // Glossy volume: bright core offset toward top-left, deep edges.
        drawPath(
            path,
            Brush.radialGradient(
                colors = listOf(Color(0xFF9FD2FF), base, Color(0xFF062F63)),
                center = Offset(centroid.x - chamberR * 0.25f, centroid.y - chamberR * 0.30f),
                radius = chamberR * 1.25f,
            ),
        )
        // Inset highlight, scaled toward centroid.
        val hl = Path().apply {
            val scaled = pts.map {
                Offset(
                    centroid.x + (it.x - centroid.x) * 0.68f,
                    centroid.y + (it.y - centroid.y) * 0.68f - chamberR * 0.08f,
                )
            }
            moveTo(scaled.first().x, scaled.first().y)
            for (p in scaled.drop(1)) lineTo(p.x, p.y)
            close()
        }
        clipPath(path) {
            drawPath(
                hl,
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0f)),
                    center = Offset(centroid.x, centroid.y - chamberR * 0.2f),
                    radius = chamberR * 0.85f,
                ),
            )
        }
        // Dark septum outline.
        drawPath(path, Color(0xFF04294F).copy(alpha = 0.92f), style = Stroke(width = 2.6f))
        theta = theta2
        index++
    }

    // Outer rim light + tick marks along the spiral's outer edge.
    var rimTheta = thetaStart
    while (rimTheta < thetaStart + PI * 2 * 1.15) {
        val r = radiusAt(rimTheta)
        val p1 = pointAt(rimTheta, r * 0.985f)
        val p2 = pointAt(rimTheta, r * 0.945f)
        drawLine(Color(0xFFD6EEFF).copy(alpha = 0.7f), p1, p2, strokeWidth = 1.8f)
        rimTheta += PI / 60.0
    }
    // Hub ring under the power button.
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFF7CC0FF), Color(0xFF1479E6), Color(0xFF083A6E))),
        r0 * 0.155f, hub,
    )
    drawCircle(Color(0xFF083A6E).copy(alpha = 0.8f), r0 * 0.155f, hub, style = Stroke(width = 2.5f))
}

/** Small blue shell logo mark for the header. */
private fun DrawScope.drawMiniShell() {
    val hub = Offset(size.width * 0.55f, size.height * 0.62f)
    val r0 = size.width * 0.46f
    val thetaStart = PI * 198.0 / 180.0
    fun radiusAt(theta: Double): Float = (r0 * exp(-0.085 * (theta - thetaStart))).toFloat()
    var theta = thetaStart
    var index = 0
    val bases = listOf(Color(0xFF6FB7FF), Color(0xFF2B8BF5), Color(0xFF8CC8FF), Color(0xFF1F7FE8))
    while (theta < thetaStart + PI * 2 * 2.2) {
        val theta2 = theta + PI * 36.0 / 180.0
        val path = Path()
        for (j in 0..8) {
            val t = theta + (theta2 - theta) * j / 8.0
            val r = radiusAt(t)
            val x = hub.x + (r * cos(t)).toFloat()
            val y = hub.y + (r * sin(t)).toFloat()
            if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        for (j in 8 downTo 0) {
            val t = theta + (theta2 - theta) * j / 8.0
            val r = radiusAt(t + PI * 2)
            path.lineTo(hub.x + (r * cos(t)).toFloat(), hub.y + (r * sin(t)).toFloat())
        }
        path.close()
        drawPath(path, bases[index % bases.size])
        theta = theta2
        index++
    }
}
