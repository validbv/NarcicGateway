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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import dev.valid7996.narcicgeteway.shared.resources.home_status_connected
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
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Shell (صدف) home theme, third beside Classic and Lotus, built to the blue
 * nautilus reference: header, rounded timer card with a live dotted world map
 * behind it (flag glides to the selected location's lat/lon), dotted arc,
 * big blue spiral shell whose centre is the power button, then
 * Tap-to-connect row with flag + server + swap.
 *
 * All numbers are real state (elapsed, rates, ping, percent from engine
 * stages) and always ASCII digits.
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

    val pulse = if (motion.allowLoops && (connected || busy)) {
        val t = rememberInfiniteTransition(label = "shell-pulse")
        val v by t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Reverse),
            label = "shell-pulse-v",
        )
        v
    } else 0.5f

    Column(
        modifier = Modifier.fillMaxSize().background(palette.bgCanvas)
            .statusBarsPadding().padding(horizontal = 18.dp)
            .padding(bottom = contentPadding.calculateBottomPadding() + 8.dp),
    ) {
        // Header like reference: round menu button + logo name.
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 10.dp)) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(palette.cardSecondary)
                    .border(1.dp, palette.hairline, CircleShape).clickable(onClick = onOpenLogs),
                contentAlignment = Alignment.Center,
            ) { Text("☰", color = palette.textPrimary, fontSize = 18.sp) }
            Spacer(Modifier.size(14.dp))
            Text("🐚", fontSize = 22.sp)
            Spacer(Modifier.size(8.dp))
            Text("Narcic", color = palette.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }

        // Timer card with live map behind.
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(238.dp).clip(RoundedCornerShape(30.dp))
                .background(Brush.verticalGradient(listOf(palette.cardSecondary, palette.cardSurface)))
                .border(1.5.dp, palette.hairline, RoundedCornerShape(30.dp)),
        ) {
            val cardW = maxWidth
            val cardH = maxHeight
            Canvas(Modifier.fillMaxSize()) { drawShellMap(palette.textTertiary, blue, pulse) }
            // Animated flag at the location's real lat/lon on the map.
            val centroid = shellCentroid(badgeCode)
            val flagLon by animateFloatAsState(centroid.first, tween(900), label = "flag-lon")
            val flagLat by animateFloatAsState(centroid.second, tween(900), label = "flag-lat")
            if (!badgeCode.isNullOrBlank()) {
                val fx = cardW * ((flagLon + 180f) / 360f)
                val fy = cardH * ((90f - flagLat) / 180f)
                Box(
                    Modifier.offset(x = fx - 17.dp, y = fy - 17.dp)
                        .graphicsLayer { val s = 1f + pulse * 0.12f; scaleX = s; scaleY = s },
                ) { FlagBadge(countryCode = badgeCode, size = 34.dp) }
            }
            Column(Modifier.padding(horizontal = 24.dp, vertical = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(if (connected) blue else palette.textTertiary))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        when (ui.state) {
                            ConnectionState.Connected -> stringResource(Res.string.home_status_connected).uppercase()
                            ConnectionState.Connecting, ConnectionState.Reconnecting ->
                                stringResource(Res.string.home_status_connecting).uppercase()
                            ConnectionState.Disconnecting -> stringResource(Res.string.home_status_stopping).uppercase()
                            else -> stringResource(Res.string.home_status_ready).uppercase()
                        },
                        color = blue, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        shellTimerText(ui.elapsedSeconds), color = palette.textPrimary,
                        fontSize = 62.sp, fontWeight = FontWeight.Light,
                        fontFamily = FontFamily.Default, maxLines = 1, softWrap = false,
                    )
                }
                Text(serverName, color = palette.textSecondary, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                // Real metrics, ASCII always.
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    ShellMetric(stringResource(Res.string.home_download_label), "${dl.first} ${dl.second}", palette.textSecondary, palette.textPrimary)
                    ShellMetric(stringResource(Res.string.home_upload_label), "${ul.first} ${ul.second}", palette.textSecondary, palette.textPrimary)
                    Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onRefreshPing)) {
                        ShellMetric("Ping", when {
                            pingLoading -> "…"
                            pingMs != null && pingMs > 0 -> "$pingMs ms"
                            else -> "—"
                        }, palette.textSecondary, blue)
                    }
                }
            }
            // Dotted arc along card bottom, like reference.
            Canvas(Modifier.fillMaxSize()) {
                val r = size.width * 0.72f
                for (i in 0..42) {
                    val a = PI * (0.08 + 0.84 * i / 42.0)
                    drawCircle(
                        blue.copy(alpha = 0.35f + 0.5f * pulse),
                        radius = 3.2f,
                        center = Offset(size.width * 0.52f + (r * cos(a)).toFloat(), size.height * 1.62f - (r * sin(a)).toFloat()),
                    )
                }
            }
        }

        // Big blue nautilus shell; centre is the power button.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val shellSize = min(maxWidth.value, maxHeight.value * 1.05f)
            Canvas(Modifier.size(shellSize.dp)) { drawNautilus(connected || busy, pulse) }
            val btn = (shellSize * 0.17f).dp
            Box(
                Modifier.offset(x = shellSize.dp * 0.10f, y = shellSize.dp * 0.16f)
                    .size(btn).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF7CC0FF), Color(0xFF1479E6))))
                    .border(2.dp, Color(0xFF0B3D75), CircleShape)
                    .clickable(onClick = onToggleConnection),
                contentAlignment = Alignment.Center,
            ) {
                if (percent != null) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text("$percent%", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, fontFamily = FontFamily.Default)
                    }
                } else {
                    Icon(painterResource(Res.drawable.ic_power), null, tint = Color.White, modifier = Modifier.size(btn * 0.5f))
                }
            }
        }

        // Stage / elapsed line (real engine stage, never fake).
        Text(
            when {
                busy -> ui.stageLabel?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.home_status_connecting)
                ui.state == ConnectionState.Error -> ui.error?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.home_status_ready)
                connected -> ipText ?: stringResource(Res.string.home_status_connected)
                else -> stringResource(Res.string.home_status_ready)
            },
            color = palette.textSecondary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (busy) {
            Text(
                stringResource(Res.string.home_connect_elapsed, ui.engineLabel?.takeIf { it.isNotBlank() } ?: "VPN", connectElapsedSeconds),
                color = palette.textTertiary, fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (connected || busy) "Tap To Disconnect" else "Tap To Connect",
            color = palette.textSecondary, fontSize = 17.sp,
            modifier = Modifier.clickable(onClick = onToggleConnection),
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = palette.hairline)
        Row(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!badgeCode.isNullOrBlank()) FlagBadge(countryCode = badgeCode, size = 38.dp)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f).clickable { if (ipText != null) onCopyIp(ipText) else onRefreshIp() }) {
                Text(serverName, color = palette.textPrimary, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        ipText ?: if (connected && netInfo.loading) stringResource(Res.string.home_ip_loading)
                        else stringResource(Res.string.home_ip_disconnected),
                        color = palette.textTertiary, fontSize = 13.sp, fontFamily = FontFamily.Default, maxLines = 1,
                    )
                }
            }
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(palette.cardSecondary)
                    .border(1.dp, palette.hairline, CircleShape).clickable(onClick = onBrowseConfigs),
                contentAlignment = Alignment.Center,
            ) { Text("⇄", color = palette.textPrimary, fontSize = 20.sp) }
        }
    }
}

@Composable
private fun ShellMetric(label: String, value: String, labelColor: Color, valueColor: Color) {
    Column {
        Text(label, color = labelColor, fontSize = 11.sp, maxLines = 1)
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(value, color = valueColor, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Default, maxLines = 1)
        }
    }
}

private fun shellTimerText(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    fun two(v: Int) = v.toString().padStart(2, '0')
    return "${two(safe / 3600)}:${two((safe % 3600) / 60)}:${two(safe % 60)}"
}

/** Country centroid (lon, lat) for flag placement on the map. */
private fun shellCentroid(code: String?): Pair<Float, Float> = when (code) {
    "FI" -> 25f to 64f; "DE" -> 10f to 51f; "NL" -> 5f to 52f; "FR" -> 2f to 47f
    "IT" -> 12f to 42f; "SE" -> 15f to 62f; "GB" -> -2f to 54f; "US" -> -98f to 39f
    "CA" -> -106f to 56f; "MX" -> -102f to 23f; "SG" -> 104f to 1f; "JP" -> 138f to 37f
    "PL" -> 19f to 52f; "RO" -> 25f to 46f; "NO" -> 8f to 62f; "CH" -> 8f to 47f
    "IR" -> 53f to 32f; "TR" -> 35f to 39f; "AE" -> 54f to 24f; "ES" -> -4f to 40f
    "AT" -> 14f to 47f; "CZ" -> 15f to 50f; "DK" -> 10f to 56f; "IE" -> -8f to 53f
    "AU" -> 134f to -25f; "BR" -> -52f to -10f; "IN" -> 78f to 21f; "KR" -> 128f to 37f
    "HK" -> 114f to 22f; "TW" -> 121f to 24f; "UA" -> 32f to 49f; "RU" -> 90f to 60f
    else -> 20f to 50f
}

/** Coarse continent polygons (lon/lat) for the dotted world map. */
private val shellLand: List<List<Pair<Float, Float>>> = listOf(
    listOf(-168f to 66f, -140f to 70f, -125f to 71f, -110f to 68f, -95f to 69f, -85f to 66f, -80f to 62f, -78f to 58f, -65f to 50f, -60f to 46f, -70f to 42f, -74f to 39f, -76f to 35f, -81f to 31f, -81f to 26f, -84f to 30f, -89f to 30f, -94f to 29f, -97f to 26f, -97f to 22f, -94f to 18f, -87f to 21f, -90f to 14f, -83f to 9f, -79f to 9f, -83f to 15f, -92f to 15f, -105f to 20f, -110f to 24f, -114f to 30f, -117f to 33f, -122f to 37f, -124f to 46f, -130f to 54f, -145f to 60f, -158f to 58f, -165f to 60f),
    listOf(-79f to 9f, -72f to 12f, -64f to 10f, -52f to 5f, -50f to 0f, -44f to -3f, -35f to -8f, -39f to -15f, -40f to -22f, -48f to -28f, -52f to -33f, -58f to -39f, -65f to -45f, -68f to -52f, -71f to -54f, -74f to -50f, -73f to -40f, -71f to -30f, -70f to -18f, -75f to -15f, -80f to -5f, -80f to 1f, -77f to 4f),
    listOf(-17f to 15f, -10f to 31f, -6f to 35f, 10f to 37f, 11f to 34f, 20f to 32f, 30f to 31f, 35f to 28f, 43f to 12f, 48f to 11f, 51f to 12f, 48f to 5f, 42f to -2f, 40f to -10f, 36f to -20f, 33f to -26f, 27f to -34f, 19f to -35f, 17f to -29f, 14f to -22f, 13f to -12f, 9f to -1f, 9f to 4f, -8f to 5f, -13f to 8f),
    listOf(-9f to 43f, -2f to 49f, 0f to 51f, 5f to 53f, 8f to 55f, 8f to 57f, 18f to 56f, 21f to 60f, 25f to 60f, 30f to 60f, 28f to 66f, 32f to 70f, 45f to 68f, 60f to 69f, 75f to 72f, 90f to 75f, 105f to 77f, 120f to 73f, 140f to 72f, 160f to 70f, 178f to 66f, 170f to 60f, 158f to 52f, 142f to 50f, 140f to 40f, 135f to 35f, 129f to 33f, 122f to 31f, 120f to 25f, 108f to 15f, 105f to 9f, 103f to 2f, 100f to 7f, 98f to 16f, 92f to 16f, 89f to 22f, 80f to 13f, 77f to 8f, 72f to 20f, 66f to 25f, 61f to 25f, 57f to 27f, 52f to 26f, 50f to 29f, 48f to 30f, 43f to 12f, 39f to 21f, 35f to 29f, 36f to 36f, 30f to 36f, 27f to 37f, 23f to 36f, 19f to 40f, 15f to 38f, 12f to 44f, 7f to 44f, 3f to 43f, -2f to 37f, -9f to 37f, -9f to 43f),
    listOf(113f to -22f, 114f to -34f, 118f to -35f, 124f to -33f, 130f to -32f, 136f to -35f, 140f to -38f, 145f to -38f, 150f to -37f, 153f to -27f, 153f to -22f, 146f to -19f, 142f to -11f, 142f to -15f, 136f to -15f, 132f to -11f, 126f to -14f, 122f to -17f, 117f to -20f),
)

private fun shellInPolygon(lon: Float, lat: Float, poly: List<Pair<Float, Float>>): Boolean {
    var inside = false
    var j = poly.size - 1
    for (i in poly.indices) {
        val (xi, yi) = poly[i]; val (xj, yj) = poly[j]
        if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
        j = i
    }
    return inside
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawShellMap(dot: Color, blue: Color, pulse: Float) {
    val cols = 56; val rows = 28
    for (c in 0 until cols) for (r in 0 until rows) {
        val lon = -180f + 360f * c / cols
        val lat = 90f - 180f * r / rows
        if (shellLand.any { shellInPolygon(lon, lat, it) }) {
            drawCircle(
                dot.copy(alpha = 0.28f + 0.18f * pulse), radius = 2.4f,
                center = Offset(size.width * c / cols, size.height * r / rows),
            )
        }
    }
    // Soft blue glow top-right like reference country highlight.
    drawCircle(blue.copy(alpha = 0.10f + 0.06f * pulse), radius = size.width * 0.30f, center = Offset(size.width * 0.82f, size.height * 0.30f))
}

/** Blue nautilus: big wing sweeping top-left + spiral chambers to centre. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNautilus(active: Boolean, pulse: Float) {
    val cx = size.width * 0.60f
    val cy = size.height * 0.66f
    val r = min(size.width, size.height) * 0.40f
    val blues = listOf(
        Color(0xFF9FD2FF), Color(0xFF6FB7FF), Color(0xFF45A2FF), Color(0xFF2B8BF5),
        Color(0xFF5FB0FF), Color(0xFF8CC8FF), Color(0xFF3D9BFF), Color(0xFF1F7FE8),
    )
    // Outer wing (the sweeping top-left blade in the reference).
    val wing = Path().apply {
        moveTo(cx - r * 1.55f, cy - r * 1.05f)
        cubicTo(cx - r * 0.7f, cy - r * 1.55f, cx + r * 0.75f, cy - r * 1.45f, cx + r * 1.02f, cy - r * 0.55f)
        cubicTo(cx + r * 0.55f, cy - r * 0.75f, cx - r * 0.35f, cy - r * 0.55f, cx - r * 0.72f, cy - r * 0.18f)
        cubicTo(cx - r * 1.05f, cy - r * 0.55f, cx - r * 1.35f, cy - r * 0.85f, cx - r * 1.55f, cy - r * 1.05f)
        close()
    }
    drawPath(wing, Brush.linearGradient(listOf(Color(0xFFB9DEFF), Color(0xFF3D9BFF), Color(0xFF1479E6))))
    drawPath(wing, Color(0xFF0B3D75).copy(alpha = 0.55f), style = Stroke(width = 2.5f))

    // Spiral chambers: wedge rings rotating inward.
    val glow = if (active) 0.10f + 0.10f * pulse else 0f
    drawCircle(Color(0xFF3B9BFF).copy(alpha = glow), radius = r * 1.12f, center = Offset(cx, cy))
    var radius = r
    var start = -95f
    var layer = 0
    while (radius > r * 0.16f) {
        val inner = radius * 0.72f
        val chambers = 9
        for (i in 0 until chambers) {
            val sweep = 360f / chambers
            val a0 = start + i * sweep
            drawArc(
                color = blues[(i + layer * 3) % blues.size],
                startAngle = a0, sweepAngle = sweep - 2.5f, useCenter = true,
                topLeft = Offset(cx - radius, cy - radius), size = Size(radius * 2, radius * 2),
            )
            drawArc(
                color = Color(0xFF0B3D75).copy(alpha = 0.45f),
                startAngle = a0, sweepAngle = sweep - 2.5f, useCenter = true,
                topLeft = Offset(cx - radius, cy - radius), size = Size(radius * 2, radius * 2),
                style = Stroke(width = 1.6f),
            )
        }
        // Cover centre with next layer colour base so rings read as chambers.
        drawCircle(blues[(layer * 3 + 2) % blues.size], radius = inner, center = Offset(cx, cy))
        radius = inner
        start += 22f
        layer++
    }
    drawCircle(Color(0xFF1479E6), radius = r * 0.17f, center = Offset(cx, cy))
    // Tick marks around outer rim like reference.
    for (i in 0 until 72) {
        val a = i * PI / 36.0
        val p1 = Offset(cx + (r * 1.01f * cos(a)).toFloat(), cy + (r * 1.01f * sin(a)).toFloat())
        val p2 = Offset(cx + (r * 1.06f * cos(a)).toFloat(), cy + (r * 1.06f * sin(a)).toFloat())
        drawLine(Color(0xFF7CC0FF).copy(alpha = 0.6f), p1, p2, strokeWidth = 1.6f)
    }
}
