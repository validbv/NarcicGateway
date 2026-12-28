package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.model.DesignStyle
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.theme.LocalDesignStyle
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sculptural hero element for the element design styles (Lotus/Wave/Galaxy/Phoenix),
 * inspired by the Sadaf shell reference: a large central motif behind the connect orb.
 * The flag badge and country code follow the selected location, like the reference map.
 */
@Composable
fun DesignHeroElement(palette: NaturalPalette, countryCode: String?, modifier: Modifier = Modifier) {
    val style = LocalDesignStyle.current
    if (style !in listOf(DesignStyle.Lotus, DesignStyle.Wave, DesignStyle.Galaxy, DesignStyle.Phoenix, DesignStyle.Kashi, DesignStyle.Shafagh)) return
    Box(modifier = modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height * 0.92f)
            val r = size.minDimension * 0.42f
            val accent = palette.accent
            when (style) {
                DesignStyle.Lotus -> {
                    for (i in -3..3) {
                        val a = (i * 22f) * PI.toFloat() / 180f
                        val tip = Offset(c.x + sin(a) * r * 1.15f, c.y - cos(a) * r * 1.15f)
                        val path = Path().apply {
                            moveTo(c.x, c.y)
                            quadraticTo(c.x + sin(a - 0.35f) * r * 0.7f, c.y - cos(a - 0.35f) * r * 0.7f, tip.x, tip.y)
                            quadraticTo(c.x + sin(a + 0.35f) * r * 0.7f, c.y - cos(a + 0.35f) * r * 0.7f, c.x, c.y)
                        }
                        drawPath(path, Brush.verticalGradient(listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.25f))))
                    }
                }
                DesignStyle.Wave -> {
                    for (k in 0..4) {
                        val path = Path()
                        val baseY = c.y - k * r * 0.22f
                        path.moveTo(0f, baseY)
                        var x = 0f
                        while (x <= size.width) {
                            path.lineTo(x, baseY - sin(x / size.width * PI.toFloat() * 2f + k) * r * 0.16f)
                            x += 12f
                        }
                        drawPath(path, accent.copy(alpha = 0.75f - k * 0.13f), style = Stroke(width = 10f - k))
                    }
                }
                DesignStyle.Galaxy -> {
                    for (ring in 1..4) {
                        drawCircle(accent.copy(alpha = 0.55f - ring * 0.1f), radius = r * ring / 4f, center = c, style = Stroke(width = 3f))
                    }
                    for (i in 0 until 90) {
                        val a = i * 2.399963f
                        val rr = r * (i / 90f)
                        drawCircle(Color.White.copy(alpha = 0.8f), radius = 2.2f, center = Offset(c.x + cos(a) * rr, c.y + sin(a) * rr * 0.62f))
                    }
                }
                DesignStyle.Phoenix -> {
                    for (side in listOf(-1f, 1f)) {
                        for (i in 0..4) {
                            val path = Path().apply {
                                moveTo(c.x, c.y)
                                quadraticTo(c.x + side * r * (0.55f + i * 0.16f), c.y - r * (0.9f - i * 0.1f), c.x + side * r * (1.05f + i * 0.08f), c.y - r * (0.25f + i * 0.16f))
                                quadraticTo(c.x + side * r * 0.5f, c.y - r * 0.18f, c.x, c.y)
                            }
                            drawPath(path, Brush.horizontalGradient(listOf(Color(0xFFFBBF24).copy(alpha = 0.8f), accent.copy(alpha = 0.3f))))
                        }
                    }
                }
                DesignStyle.Kashi -> {
                    for (i in 0 until 8) {
                        val a = i * PI.toFloat() / 4f
                        drawLine(accent.copy(alpha = 0.7f), c, Offset(c.x + cos(a) * r, c.y + sin(a) * r), strokeWidth = 5f)
                    }
                    drawCircle(Color(0xFFD4A017), radius = r * 0.55f, center = c, style = Stroke(width = 4f))
                }
                else -> { // Shafagh aurora bands
                    for (k in 0..3) {
                        val path = Path()
                        path.moveTo(0f, c.y - k * r * 0.28f)
                        path.cubicTo(size.width * 0.3f, c.y - r * (0.9f + k * 0.2f), size.width * 0.7f, c.y - r * 0.1f, size.width, c.y - r * (0.6f + k * 0.2f))
                        drawPath(path, listOf(Color(0xFF34D399), Color(0xFFA78BFA), Color(0xFFF472B6), Color(0xFF38BDF8))[k].copy(alpha = 0.5f), style = Stroke(width = 26f))
                    }
                }
            }
        }
        // Flag/map follows the selected location.
        if (!countryCode.isNullOrBlank()) {
            Box(Modifier.align(Alignment.TopEnd).padding(14.dp)) {
                FlagBadge(countryCode = countryCode, size = 34.dp, bordered = true)
            }
            Text(
                text = countryCode.uppercase(),
                color = palette.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 22.dp),
            )
        }
    }
}
