package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import dev.valid7996.narcicgeteway.domain.model.AnimationMode

enum class MotionBudget { Full, Throttled, Paused }

val LocalMotionBudget = compositionLocalOf { MotionBudget.Full }

/**
 * 3-tier global motion policy driving every spring, ease-out tween, gesture,
 * staggered entrance, and ambient anime/background loop across the app:
 *
 * - Normal: full spring physics, 1:1 interruptible gestures, choreographed staggers,
 *   and calm ambient loops while foregrounded.
 * - Medium (Balanced): fast functional ease-out transitions <= 150ms only; zero
 *   infinite loops or decorative staggers; state transitions play once and rest.
 * - Off (Battery Saver): 0ms instant snap transitions, zero motion loops/decoders.
 */
@Immutable
data class MotionPolicy(
    val mode: AnimationMode = AnimationMode.Normal,
    val powerThrottled: Boolean = false,
) {
    val effectiveMode: AnimationMode
        get() = if (powerThrottled) AnimationMode.Off else mode

    val isFull: Boolean get() = effectiveMode == AnimationMode.Normal
    val isMedium: Boolean get() = effectiveMode == AnimationMode.Medium
    val isOff: Boolean get() = effectiveMode == AnimationMode.Off

    val allowLoops: Boolean get() = isFull
    val allowStagger: Boolean get() = isFull
    val allowGestures: Boolean get() = isFull

    val budget: MotionBudget
        get() = when (effectiveMode) {
            AnimationMode.Normal -> MotionBudget.Full
            AnimationMode.Medium -> MotionBudget.Throttled
            AnimationMode.Off -> MotionBudget.Paused
        }

    val pressDurationMs: Int
        get() = when (effectiveMode) {
            AnimationMode.Normal -> 130
            AnimationMode.Medium -> 95
            AnimationMode.Off -> 0
        }

    val fastDurationMs: Int
        get() = when (effectiveMode) {
            AnimationMode.Normal -> 200
            AnimationMode.Medium -> 140
            AnimationMode.Off -> 0
        }

    val sheetDurationMs: Int
        get() = when (effectiveMode) {
            AnimationMode.Normal -> 320
            AnimationMode.Medium -> 150
            AnimationMode.Off -> 0
        }

    fun <T> uiSpec(
        dampingRatio: Float = Spring.DampingRatioNoBouncy,
        stiffness: Float = Spring.StiffnessMediumLow,
        mediumMs: Int = fastDurationMs.coerceAtMost(150),
    ): FiniteAnimationSpec<T> = when (effectiveMode) {
        AnimationMode.Normal -> spring(dampingRatio = dampingRatio, stiffness = stiffness)
        AnimationMode.Medium -> tween(durationMillis = mediumMs.coerceIn(1, 150), easing = EaseOutExpo)
        AnimationMode.Off -> snap()
    }

    fun <T> easeSpec(
        normalMs: Int = 220,
        mediumMs: Int = 140,
    ): FiniteAnimationSpec<T> = when (effectiveMode) {
        AnimationMode.Normal -> tween(durationMillis = normalMs, easing = EaseOutExpo)
        AnimationMode.Medium -> tween(durationMillis = mediumMs.coerceIn(1, 150), easing = EaseOutExpo)
        AnimationMode.Off -> snap()
    }

    companion object {
        val EaseOutExpo = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
        val DrawerEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    }
}

val LocalMotionPolicy = compositionLocalOf { MotionPolicy() }
