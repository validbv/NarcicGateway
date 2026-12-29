package dev.valid7996.narcicgeteway.ui.home

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.valid7996.narcicgeteway.ui.shaders.OrbAgsl
import dev.valid7996.narcicgeteway.ui.shaders.SignalOrbAgsl
import dev.valid7996.narcicgeteway.ui.shaders.SignalOrbState

/**
 * Android actuals: real AGSL shaders (API 33+ RuntimeShader, Canvas
 * fallbacks below that). Shader code lives in ui/shaders.
 */

@Composable
actual fun OrbRingLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    pulsing: Boolean,
    touch: OrbTouchState,
    modifier: Modifier,
) {
    OrbAgsl(
        modifier = modifier,
        // Harmonised with the Neon Glyphs palette, no violet.
        colors = if (error) {
            listOf(Color(0xFFFF8A80), Color(0xFFE53935), Color(0xFF7F1D1D))
        } else {
            listOf(OrbPalette[0], OrbPalette[2], OrbPalette[4])
        },
        // Black background: shader alpha = brightness, so the ring
        // composites over the glyphs with no black box.
        backgroundColor = Color.Black,
        // bleed=0 (no extra halo), size=0.90 so visible ring is 72% of box.
        bleed = 0.35f,
        size = 0.90f,
        // Ring ONLY pulses when pressing the Connect/Disconnect button
        // and only orbits/lights while connecting. Never reacts to random taps.
        clickPulse = false,
        followCursor = false,
        rotateOnHover = false,
        intro = false,
        forceHoverState = busy || pulsing,
        paused = !animate || (!busy && !pulsing),
        externalPulseKey = touch.ringPulseKey,
    )
}

@Composable
actual fun SignalOrbButtonLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    SignalOrbAgsl(
        modifier = modifier,
        state = if (busy) SignalOrbState.THINKING else SignalOrbState.IDLE,
        size = size,
        color = if (error) Color(0xFFE53935) else OrbPalette[1],
        highlight = if (error) Color(0xFFFF8A80) else OrbPalette[0],
        // Owner motion rule: completely still when idle/disconnected or connected;
        // crisp Thinking wave while connecting.
        // Thinking runs obviously while connecting; connected keeps a
        // slow calm drift; idle/disconnected is completely still.
        speed = when {
            busy -> 1.6f
            connected -> 0.35f
            else -> 1f
        },
        paused = !animate || (!busy && !connected),
        onClick = onClick,
        contentDescription = "Connect",
    )
}

