package dev.valid7996.narcicgeteway.ui.home

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.valid7996.narcicgeteway.ui.shaders.DefaultNeonGlyphsColors
import dev.valid7996.narcicgeteway.ui.shaders.NeonGlyphsAgsl
import dev.valid7996.narcicgeteway.ui.shaders.OrbAgsl
import dev.valid7996.narcicgeteway.ui.shaders.SignalOrbAgsl
import dev.valid7996.narcicgeteway.ui.shaders.SignalOrbState

/**
 * Android actuals: real AGSL shaders (API 33+ RuntimeShader, Canvas
 * fallbacks below that). Shader code lives in ui/shaders.
 */

@Composable
actual fun NeonGlyphBackgroundLayer(
    isDark: Boolean,
    animate: Boolean,
    touch: OrbTouchState,
    modifier: Modifier,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        NeonGlyphsAgsl(
            modifier = modifier,
            colors = DefaultNeonGlyphsColors,
            lightMode = !isDark,
            paused = !animate,
            intro = false,
            externalTouchX = touch.x,
            externalTouchY = touch.y,
            externalTouchDown = touch.down,
            externalPulseKey = touch.glyphPulseKey,
        )
    } else {
        NeonGlyphBackgroundFallback(
            isDark = isDark,
            animate = animate,
            touch = touch,
            modifier = modifier,
        )
    }
}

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
        bleed = 0f,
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
        speed = if (busy) 1.15f else 1f,
        paused = !animate || !busy,
        onClick = onClick,
        contentDescription = "Connect",
    )
}

