package dev.valid7996.narcicgeteway.ui.home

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
 * Android actuals: real AGSL shaders (API 33+ RuntimeShader, gradient
 * fallbacks below that inside the wrappers). Shader code lives in
 * ui/shaders (Antigravity port of React Bits, owner-chosen).
 */

@Composable
actual fun NeonGlyphBackgroundLayer(
    isDark: Boolean,
    animate: Boolean,
    touch: OrbTouchState,
    modifier: Modifier,
) {
    NeonGlyphsAgsl(
        modifier = modifier,
        colors = DefaultNeonGlyphsColors,
        lightMode = !isDark,
        paused = !animate,
        externalTouchX = touch.x,
        externalTouchY = touch.y,
        externalTouchDown = touch.down,
        externalPulseKey = touch.pulseKey,
    )
}

@Composable
actual fun OrbRingLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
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
        // Checklist: bleed=0 (no extra halo), size=0.90 here so the
        // visible ring is 72% of the box and bloom/echo have room;
        // host sizes the box from the wanted ring diameter. No clip.
        bleed = 0f,
        size = 0.90f,
        paused = !animate,
        externalPulseKey = touch.pulseKey,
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
        state = when {
            busy -> SignalOrbState.THINKING
            connected -> SignalOrbState.IDLE
            else -> SignalOrbState.IDLE
        },
        size = size,
        color = if (error) Color(0xFFE53935) else OrbPalette[1],
        highlight = if (error) Color(0xFFFF8A80) else OrbPalette[0],
        // Owner motion rule: still when disconnected, Thinking only
        // while connecting, calm slow drift when connected.
        speed = if (connected && !busy) 0.35f else 1f,
        paused = !animate || (!busy && !connected),
        onClick = onClick,
        contentDescription = "Connect",
    )
}
