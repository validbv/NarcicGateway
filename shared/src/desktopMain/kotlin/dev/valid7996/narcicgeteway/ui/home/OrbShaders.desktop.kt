package dev.valid7996.narcicgeteway.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

/** Desktop actuals: Canvas fallbacks (AGSL is Android-only). */

@Composable
actual fun NeonGlyphBackgroundLayer(
    isDark: Boolean,
    animate: Boolean,
    touch: OrbTouchState,
    modifier: Modifier,
) = NeonGlyphBackgroundFallback(isDark, animate, touch, modifier)

@Composable
actual fun OrbRingLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    pulsing: Boolean,
    touch: OrbTouchState,
    modifier: Modifier,
) = OrbRingFallback(busy, connected, error, animate, pulsing, touch, modifier)

@Composable
actual fun SignalOrbButtonLayer(
    busy: Boolean,
    connected: Boolean,
    error: Boolean,
    animate: Boolean,
    size: Dp,
    onClick: () -> Unit,
    modifier: Modifier,
) = SignalOrbButtonFallback(busy, connected, error, animate, size, onClick, modifier)
