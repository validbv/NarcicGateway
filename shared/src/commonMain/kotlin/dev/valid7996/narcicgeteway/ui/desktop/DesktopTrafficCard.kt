package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.model.TrafficCardStyle
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.traffic_download_label
import dev.valid7996.narcicgeteway.shared.resources.traffic_style_graph_title
import dev.valid7996.narcicgeteway.shared.resources.traffic_upload_label
import dev.valid7996.narcicgeteway.ui.format.formatBytes
import dev.valid7996.narcicgeteway.ui.format.formatRate
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionBudget
import dev.valid7996.narcicgeteway.ui.theme.MotionBudget
import org.jetbrains.compose.resources.stringResource
import kotlin.math.PI
import kotlin.math.sin

/**
 * Harmonized, zero-lag Desktop Live Traffic Panel supporting all [TrafficCardStyle] presets.
 * Disables continuous waveform animation automatically when traffic is idle or MotionBudget is Paused.
 */
@Composable
fun DesktopTrafficCard(
    downloadBps: Long,
    uploadBps: Long,
    totalDownload: Long,
    totalUpload: Long,
    style: TrafficCardStyle,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val (downVal, downUnit) = formatRate(downloadBps)
    val (upVal, upUnit) = formatRate(uploadBps)
    val downColor = palette.download
    val upColor = palette.upload
    val hasTraffic = downloadBps > 0L || uploadBps > 0L
    val animate = hasTraffic && LocalMotionBudget.current != MotionBudget.Paused

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = palette.dashBg,
        border = BorderStroke(1.dp, palette.subtleBorder),
        modifier = modifier,
    ) {
        when (style) {
            TrafficCardStyle.CyberGauges -> DesktopCyberGaugesBody(
                downVal = downVal,
                downUnit = downUnit,
                upVal = upVal,
                upUnit = upUnit,
                downloadBps = downloadBps,
                uploadBps = uploadBps,
                downColor = downColor,
                upColor = upColor,
                palette = palette,
                isDark = isDark,
            )

            TrafficCardStyle.Rings -> DesktopRingsBody(
                downVal = downVal,
                downUnit = downUnit,
                upVal = upVal,
                upUnit = upUnit,
                downColor = downColor,
                upColor = upColor,
                palette = palette,
                animate = animate,
            )

            TrafficCardStyle.Cards,
            TrafficCardStyle.Duo,
            TrafficCardStyle.NeonPills,
            TrafficCardStyle.Minimal -> DesktopSplitCardsBody(
                downVal = downVal,
                downUnit = downUnit,
                upVal = upVal,
                upUnit = upUnit,
                totalDownload = totalDownload,
                totalUpload = totalUpload,
                downColor = downColor,
                upColor = upColor,
                palette = palette,
            )

            TrafficCardStyle.Graph,
            TrafficCardStyle.WaveEqualizer -> DesktopWaveGraphBody(
                downVal = downVal,
                downUnit = downUnit,
                upVal = upVal,
                upUnit = upUnit,
                totalDownload = totalDownload,
                totalUpload = totalUpload,
                downColor = downColor,
                upColor = upColor,
                palette = palette,
                animate = animate,
            )
        }
    }
}

@Composable
private fun DesktopWaveGraphBody(
    downVal: String,
    downUnit: String,
    upVal: String,
    upUnit: String,
    totalDownload: Long,
    totalUpload: Long,
    downColor: Color,
    upColor: Color,
    palette: HarmonizedThemePalette,
    animate: Boolean,
) {
    val phase = if (animate) {
        val transition = rememberInfiniteTransition(label = "desktop-traffic-wave")
        val anim by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
            label = "phase",
        )
        anim
    } else {
        0.9f
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.traffic_style_graph_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.ink,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendChip("↓ $downVal $downUnit", downColor, palette)
                LegendChip("↑ $upVal $upUnit", upColor, palette)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(94.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.cardBg)
                .border(1.dp, palette.subtleBorder, RoundedCornerShape(14.dp)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) return@Canvas

                val baseDown = h * 0.56f
                val ampDown = if (animate) h * 0.22f else h * 0.08f
                val dy0 = baseDown + sin(phase) * ampDown
                val dy1 = baseDown + sin(phase + 1.8f) * ampDown
                val dy2 = baseDown + sin(phase + 3.6f) * ampDown
                val dy3 = baseDown + sin(phase + 5.2f) * ampDown

                val downPath = Path().apply {
                    moveTo(0f, h)
                    lineTo(0f, dy0)
                    cubicTo(w * 0.28f, dy0, w * 0.28f, dy1, w * 0.52f, dy1)
                    cubicTo(w * 0.76f, dy1, w * 0.76f, dy2, w, dy3)
                    lineTo(w, h)
                    close()
                }
                drawPath(
                    path = downPath,
                    brush = Brush.verticalGradient(
                        listOf(downColor.copy(alpha = 0.28f), downColor.copy(alpha = 0.03f)),
                        startY = baseDown - ampDown,
                        endY = h,
                    ),
                )

                val baseUp = h * 0.42f
                val ampUp = if (animate) h * 0.16f else h * 0.06f
                val uy0 = baseUp + sin(phase * 1.2f + 1.1f) * ampUp
                val uy1 = baseUp + sin(phase * 1.2f + 2.7f) * ampUp
                val uy2 = baseUp + sin(phase * 1.2f + 4.4f) * ampUp
                val uy3 = baseUp + sin(phase * 1.2f + 5.9f) * ampUp

                val upPath = Path().apply {
                    moveTo(0f, uy0)
                    cubicTo(w * 0.28f, uy0, w * 0.28f, uy1, w * 0.52f, uy1)
                    cubicTo(w * 0.76f, uy1, w * 0.76f, uy2, w, uy3)
                }
                drawPath(
                    path = upPath,
                    brush = Brush.horizontalGradient(listOf(upColor, downColor)),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr(
                    "Total RX: ${formatBytes(totalDownload)}",
                    "دریافت کل: ${formatBytes(totalDownload)}",
                    "إجمالي التنزيل: ${formatBytes(totalDownload)}",
                    "Descarga total: ${formatBytes(totalDownload)}",
                    "Всего получено: ${formatBytes(totalDownload)}",
                    "总下载: ${formatBytes(totalDownload)}",
                ),
                style = MaterialTheme.typography.labelSmall,
                color = palette.subInk,
            )
            Text(
                text = tr(
                    "Total TX: ${formatBytes(totalUpload)}",
                    "ارسال کل: ${formatBytes(totalUpload)}",
                    "إجمالي الرفع: ${formatBytes(totalUpload)}",
                    "Subida total: ${formatBytes(totalUpload)}",
                    "Всего отправлено: ${formatBytes(totalUpload)}",
                    "总上传: ${formatBytes(totalUpload)}",
                ),
                style = MaterialTheme.typography.labelSmall,
                color = palette.subInk,
            )
        }
    }
}

@Composable
private fun DesktopSplitCardsBody(
    downVal: String,
    downUnit: String,
    upVal: String,
    upUnit: String,
    totalDownload: Long,
    totalUpload: Long,
    downColor: Color,
    upColor: Color,
    palette: HarmonizedThemePalette,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(Res.string.traffic_style_graph_title),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = palette.ink,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.downloadTile,
                border = BorderStroke(1.dp, downColor.copy(alpha = 0.28f)),
                modifier = Modifier.weight(1f),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(Res.string.traffic_download_label), style = MaterialTheme.typography.labelSmall, color = palette.subInk)
                    Text("↓ $downVal $downUnit", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = downColor)
                    Text(
                        tr(
                            "Total: ${formatBytes(totalDownload)}",
                            "مجموع: ${formatBytes(totalDownload)}",
                            "المجموع: ${formatBytes(totalDownload)}",
                            "Total: ${formatBytes(totalDownload)}",
                            "Итого: ${formatBytes(totalDownload)}",
                            "总计: ${formatBytes(totalDownload)}",
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.subInk,
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.uploadTile,
                border = BorderStroke(1.dp, upColor.copy(alpha = 0.28f)),
                modifier = Modifier.weight(1f),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(Res.string.traffic_upload_label), style = MaterialTheme.typography.labelSmall, color = palette.subInk)
                    Text("↑ $upVal $upUnit", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold), color = upColor)
                    Text(
                        tr(
                            "Total: ${formatBytes(totalUpload)}",
                            "مجموع: ${formatBytes(totalUpload)}",
                            "المجموع: ${formatBytes(totalUpload)}",
                            "Total: ${formatBytes(totalUpload)}",
                            "Итого: ${formatBytes(totalUpload)}",
                            "总计: ${formatBytes(totalUpload)}",
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.subInk,
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopCyberGaugesBody(
    downVal: String,
    downUnit: String,
    upVal: String,
    upUnit: String,
    downloadBps: Long,
    uploadBps: Long,
    downColor: Color,
    upColor: Color,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
) {
    val downPct = (downloadBps.toFloat() / 5_000_000f).coerceIn(0.08f, 1f)
    val upPct = (uploadBps.toFloat() / 2_000_000f).coerceIn(0.08f, 1f)
    val animDown by animateFloatAsState(downPct * 220f, tween(350), label = "desktop-down-gauge")
    val animUp by animateFloatAsState(upPct * 220f, tween(350), label = "desktop-up-gauge")
    val trackColor = if (isDark) Color(0x30FFFFFF) else Color(0xFFCBD5E1)

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GaugeItem(
            arrow = "↓",
            label = stringResource(Res.string.traffic_download_label),
            rate = "$downVal $downUnit",
            sweep = animDown,
            accent = downColor,
            track = trackColor,
            palette = palette,
        )
        Box(modifier = Modifier.height(52.dp).width(1.dp).background(palette.subtleBorder))
        GaugeItem(
            arrow = "↑",
            label = stringResource(Res.string.traffic_upload_label),
            rate = "$upVal $upUnit",
            sweep = animUp,
            accent = upColor,
            track = trackColor,
            palette = palette,
        )
    }
}

@Composable
private fun GaugeItem(
    arrow: String,
    label: String,
    rate: String,
    sweep: Float,
    accent: Color,
    track: Color,
    palette: HarmonizedThemePalette,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(modifier = Modifier.size(62.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 4.5.dp.toPx()
                drawArc(track, 160f, 220f, false, style = Stroke(strokeW, cap = StrokeCap.Round))
                drawArc(accent, 160f, sweep, false, style = Stroke(strokeW, cap = StrokeCap.Round))
            }
            Text(arrow, fontWeight = FontWeight.Bold, color = accent, fontSize = 18.sp)
        }
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.subInk)
            Text(rate, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.ink)
        }
    }
}

@Composable
private fun DesktopRingsBody(
    downVal: String,
    downUnit: String,
    upVal: String,
    upUnit: String,
    downColor: Color,
    upColor: Color,
    palette: HarmonizedThemePalette,
    animate: Boolean,
) {
    val ringScale = if (animate) {
        val transition = rememberInfiniteTransition(label = "desktop-rings")
        val anim by transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.05f,
            animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "scale",
        )
        anim
    } else {
        1f
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RingMetric("↓", stringResource(Res.string.traffic_download_label), "$downVal $downUnit", downColor, ringScale, palette)
        RingMetric("↑", stringResource(Res.string.traffic_upload_label), "$upVal $upUnit", upColor, ringScale, palette)
    }
}

@Composable
private fun RingMetric(
    arrow: String,
    label: String,
    rate: String,
    accent: Color,
    scale: Float,
    palette: HarmonizedThemePalette,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f))
                .border(2.2.dp, accent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(arrow, fontWeight = FontWeight.ExtraBold, color = accent, fontSize = 18.sp)
        }
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.subInk)
            Text(rate, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = palette.ink)
        }
    }
}

@Composable
private fun LegendChip(text: String, color: Color, palette: HarmonizedThemePalette) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = palette.ink,
        )
    }
}
