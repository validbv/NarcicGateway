package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import dev.valid7996.narcicgeteway.ui.shaders.OrbAgsl
import dev.valid7996.narcicgeteway.ui.shaders.SignalOrbAgsl
import dev.valid7996.narcicgeteway.ui.shaders.SignalOrbState

/**
 * Android actuals for the common Orb layers.
 *
 * Motion contract:
 * - Disconnected: both shader clocks paused; no drift, orbit, wobble or glow pulse.
 * - Connecting/Reconnecting: fast, purposeful orbit and SignalOrb THINKING
 *   deformation. This is the ONLY state that moves.
 * - Connected: both shader clocks paused; static glow only, like disconnected.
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
    val active = animate && busy
    val colors = if (error) {
        listOf(Color(0xFFFFB4AB), Color(0xFFE45A58), Color(0xFF54252B))
    } else {
        listOf(
            Color(0xFFA6F3FA),
            Color(0xFF3B82F6),
            Color(0xFF6FD6F7),
        )
    }
    OrbAgsl(
        modifier = modifier,
        colors = colors,
        backgroundColor = Color.Transparent,
        size = 1.0f,
        glow = if (busy) 0.90f else 0.50f,
        bleed = if (busy) 0.55f else 0.30f,
        wobble = if (busy) 0.72f else 0.12f,
        highlight = if (busy) 1.35f else 0.72f,
        trail = if (busy) 1.15f else 0.28f,
        speed = if (busy) 1.0f else 0.12f,
        rotateOnHover = false,
        followCursor = false,
        clickPulse = false,
        intro = false,
        opacity = when {
            error -> 0.95f
            busy -> 0.92f
            connected -> 0.72f
            else -> 0.28f
        },
        paused = !active,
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
    val active = animate && busy
    SignalOrbAgsl(
        modifier = modifier,
        state = if (busy) SignalOrbState.THINKING else SignalOrbState.IDLE,
        size = size,
        color = if (error) Color(0xFFB8323A) else Color(0xFF2852F5),
        highlight = if (error) Color(0xFFFFB4AB) else Color(0xFFA6F3FA),
        speed = if (busy) 1.0f else 0.32f,
        intensity = if (busy) 1.08f else 0.94f,
        sensitivity = if (busy) 1.0f else 0.22f,
        followPointer = false,
        paused = !active,
        onClick = onClick,
        contentDescription = when {
            error -> "Connection error. Retry connection"
            busy -> "Connecting. Thinking animation"
            connected -> "Connected. Tap to disconnect"
            else -> "Disconnected. Tap to connect"
        },
    )
}
