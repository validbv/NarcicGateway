package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Touch observed by the host screen in PointerEventPass.Initial
 * Ring pulse key is incremented only by the connect button.
 * Coordinates are fractions of the host size (0..1), -1 = none yet.
 */
class OrbTouchState {
    var x by mutableFloatStateOf(-1f)
    var y by mutableFloatStateOf(-1f)
    var down by mutableStateOf(false)
    /** Orb ring pulse: incremented ONLY when pressing the Connect/Disconnect button. */
    var ringPulseKey by mutableIntStateOf(0)
}

/** Owner palette (React Bits Neon Glyphs URL): a6f3fa,3b82f6,6fd6f7,3b82f6,1b5d92. */
internal val OrbPalette = listOf(
    Color(0xFFA6F3FA),
    Color(0xFF3B82F6),
    Color(0xFF6FD6F7),
    Color(0xFF3B82F6),
    Color(0xFF1B5D92),
)

/**
 * Glowing Orb ring behind the connect button, same centre, one
 * harmonised unit. Android API 33+ runs the real AGSL Orb shader;
 * [touch] ringPulseKey pulses the ring ONLY on connect-button taps.
 */
@Composable
expect fun OrbRingLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    pulsing: Boolean,
    touch: OrbTouchState,
    modifier: Modifier = Modifier,
)

/**
 * Signal Orb connect button. Idle = still/calm when disconnected,
 * Thinking deformation while connecting, calm when connected.
 * Android API 33+ runs the real AGSL SignalOrb shader.
 */
@Composable
expect fun SignalOrbButtonLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
)

// ---------------------------------------------------------------------
// Canvas fallbacks (desktop actuals; Android <33 uses the wrappers'
// own gradient fallbacks). Decent approximation, not the shaders.
// ---------------------------------------------------------------------

@Composable
internal fun OrbRingFallback(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    pulsing: Boolean,
    touch: OrbTouchState,
    modifier: Modifier = Modifier,
) {
    // Motion only while connecting; disconnected/connected stay still.
    val active = animate && busy
    val phase = if (active) {
        val t = rememberInfiniteTransition(label = "ring-fallback")
        val v by t.animateFloat(
            0f, 1f,
            infiniteRepeatable(
                tween(2600, easing = LinearEasing),
                RepeatMode.Restart,
            ),
            label = "ring-fallback-v",
        )
        v
    } else 0f
    Canvas(modifier) {
        val centre = Offset(size.width / 2f, size.height / 2f)
        // Ring diameter = 72% of box, matching the AGSL size=0.90 geometry.
        val r = size.minDimension * 0.36f
        val colors = if (error) {
            listOf(Color(0xFFFF8A80), Color(0xFFE53935), Color(0xFF7F1D1D))
        } else {
            listOf(OrbPalette[0], OrbPalette[2], OrbPalette[1], OrbPalette[4], OrbPalette[0])
        }
        val brush = Brush.sweepGradient(colors, centre)
        val glowAlpha = when { error -> 0.30f; busy -> 0.38f; connected -> 0.24f; else -> 0.13f }
        drawCircle(brush, r, centre, style = Stroke(r * 0.16f, cap = StrokeCap.Round), alpha = glowAlpha)
        drawCircle(brush, r, centre, style = Stroke(r * 0.07f, cap = StrokeCap.Round), alpha = 0.95f)
        if (active) {
            val ang = phase * 2f * PI.toFloat()
            val head = Offset(centre.x + cos(ang) * r, centre.y + sin(ang) * r)
            drawCircle(Color.White.copy(alpha = 0.92f), r * 0.038f, head)
            drawCircle(OrbPalette[0].copy(alpha = 0.30f), r * 0.095f, head)
        }
    }
}

@Composable
internal fun SignalOrbButtonFallback(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val phase = if (animate && busy) {
        val t = rememberInfiniteTransition(label = "orb-fallback")
        val v by t.animateFloat(
            0f, 1f,
            infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart),
            label = "orb-fallback-v",
        )
        v
    } else 0.25f
    Box(
        modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val centre = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension * 0.42f
            val tint = if (error) Color(0xFFE53935) else OrbPalette[1]
            val light = if (error) Color(0xFFFF8A80) else OrbPalette[0]
            drawCircle(
                Brush.radialGradient(
                    listOf(light, tint, OrbPalette[4]),
                    center = Offset(centre.x - r * 0.3f, centre.y - r * 0.35f),
                    radius = r * 1.25f,
                ),
                r, centre,
            )
            if (busy) {
                // Thinking wave band through the centre.
                val path = androidx.compose.ui.graphics.Path()
                val steps = 48
                for (i in 0..steps) {
                    val fx = i.toFloat() / steps
                    val x = centre.x - r + fx * 2f * r
                    val y = centre.y + sin((fx * 5.1f - phase * 6.28f).toDouble()).toFloat() * r * 0.16f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Color.White.copy(alpha = 0.72f), style = Stroke(r * 0.045f, cap = StrokeCap.Round))
                val echo = androidx.compose.ui.graphics.Path()
                for (i in 0..steps) {
                    val fx = i.toFloat() / steps
                    val x = centre.x - r + fx * 2f * r
                    val y = centre.y + sin((fx * 5.1f - phase * 6.28f + 1.1f).toDouble()).toFloat() * r * 0.075f
                    if (i == 0) echo.moveTo(x, y) else echo.lineTo(x, y)
                }
                drawPath(echo, Color(0xFFA6F3FA).copy(alpha = 0.30f), style = Stroke(r * 0.022f, cap = StrokeCap.Round))
            }
        }
    }
}
