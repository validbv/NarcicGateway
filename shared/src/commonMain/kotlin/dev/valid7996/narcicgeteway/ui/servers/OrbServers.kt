// Adapted from the incoming theme pack for validbv/NarcicGateway main.
// Minimal safe wiring: this file is appearance only (hero/header art).
// All list logic, callbacks and protections stay in the existing screen.
package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Orb servers hero. Real values only: [serverCount]/[groupCount] are the
 * existing screen's shown/group counts, [activePingMs] is the stored measured
 * ping of the active profile (null or <= 0 renders as an em dash, never a
 * fabricated number). Animation runs only while connecting.
 */
@Composable
internal fun OrbServersHeroHeader(
    serverCount: Int,
    groupCount: Int,
    activeName: String?,
    activePingMs: Int?,
    isConnecting: Boolean,
    isConnected: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val surface = if (dark) Color(0xFF101A35) else Color(0xFFFFFFFF)
    val ink = if (dark) Color(0xFFEAF0FF) else Color(0xFF182448)
    val muted = if (dark) Color(0xFF8998C1) else Color(0xFF68779E)
    val accent = if (dark) Color(0xFF5B7CFA) else Color(0xFF3569D4)
    val border = if (dark) Color(0xFF293653) else Color(0xFFD9E9FA)
    val glow = Color(0xFFB9F7FF)
    val moving = isConnecting && !reducedMotion
    val phase = if (moving) {
        val transition = rememberInfiniteTransition(label = "orb-servers-hero")
        val v by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Restart),
            label = "orb-servers-phase",
        )
        v
    } else 0f
    Surface(
        color = surface,
        shape = RoundedCornerShape(22.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, border),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("ORBITAL • SIGNAL ORB", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(
                    text = activeName ?: tr("No server selected", "سروری انتخاب نشده", "لم يتم اختيار خادم", "Sin servidor seleccionado", "Сервер не выбран", "未选择服务器"),
                    color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$serverCount " + tr("servers", "سرور", "خادم", "servidores", "серверов", "个服务器") +
                        " · $groupCount " + tr("groups", "گروه", "مجموعات", "grupos", "групп", "个分组") +
                        " · " + when {
                            isConnecting -> tr("Connecting", "در حال اتصال", "جارٍ الاتصال", "Conectando", "Подключение", "连接中")
                            isConnected -> tr("Connected", "متصل", "متصل", "Conectado", "Подключено", "已连接")
                            else -> tr("Ready", "آماده", "جاهز", "Listo", "Готово", "就绪")
                        },
                    color = muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = activePingMs?.takeIf { it > 0 }?.let { "$it ms" } ?: "—",
                    color = accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                )
                Text("PING", color = muted, fontSize = 8.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.size(56.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2, size.height / 2)
                    val r = size.minDimension * 0.30f
                    drawCircle(accent.copy(alpha = 0.12f), r * 1.65f, c)
                    drawCircle(Brush.radialGradient(listOf(glow, accent, surface), c, r * 1.5f), r, c)
                    rotate(phase * 360f, c) {
                        drawArc(Color.White, 20f, 125f, false, Offset(c.x - r * 1.5f, c.y - r * 1.5f), Size(r * 3f, r * 3f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                        drawArc(glow, 195f, 90f, false, Offset(c.x - r * 1.3f, c.y - r * 1.3f), Size(r * 2.6f, r * 2.6f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                    if (moving) for (i in 0 until 12) {
                        val angle = (i * 30f + phase * 360f) * (PI.toFloat() / 180f)
                        val distance = r * (1.35f + (i % 3) * 0.18f)
                        val point = Offset(c.x + cos(angle) * distance, c.y + sin(angle) * distance)
                        drawCircle(glow.copy(alpha = 0.75f), (1.2f + (i % 2)).dp.toPx(), point)
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
}
