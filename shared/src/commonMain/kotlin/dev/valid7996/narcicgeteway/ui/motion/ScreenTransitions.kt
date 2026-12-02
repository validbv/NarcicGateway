package dev.valid7996.narcicgeteway.ui.motion

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import dev.valid7996.narcicgeteway.domain.model.ScreenTransition
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import kotlin.math.abs

fun screenTransition(
    style: ScreenTransition,
    forward: Boolean,
    direction: Int = 1,
    policy: MotionPolicy = MotionPolicy(),
): ContentTransform {
    if (policy.isOff) {
        return fadeIn(snap()) togetherWith fadeOut(snap())
    }
    val sign = (if (forward) 1 else -1) * direction
    if (policy.isMedium) {
        val slideSpec = policy.easeSpec<IntOffset>(normalMs = 140, mediumMs = 135)
        val fadeSpec = policy.easeSpec<Float>(normalMs = 120, mediumMs = 115)
        return (slideInHorizontally(slideSpec) { w -> sign * w / 16 } + fadeIn(fadeSpec)) togetherWith
            (slideOutHorizontally(slideSpec) { w -> -sign * w / 16 } + fadeOut(fadeSpec))
    }

    val ease = MotionPolicy.EaseOutExpo
    return when (style) {
        ScreenTransition.Fade -> fadeIn(tween(200, easing = ease)) togetherWith fadeOut(tween(150, easing = ease))

        ScreenTransition.Slide ->
            (slideInHorizontally(tween(260, easing = ease)) { w -> sign * w / 4 } + fadeIn(tween(190, easing = ease))) togetherWith
                (slideOutHorizontally(tween(240, easing = ease)) { w -> -sign * w / 4 } + fadeOut(tween(160, easing = ease)))

        ScreenTransition.Push ->
            (slideInHorizontally(tween(280, easing = MotionPolicy.DrawerEase)) { w -> sign * w } + fadeIn(tween(140))) togetherWith
                (slideOutHorizontally(tween(280, easing = MotionPolicy.DrawerEase)) { w -> -sign * w / 3 } + fadeOut(tween(240)))

        ScreenTransition.Depth -> if (forward) {
            (scaleIn(tween(240, easing = ease), initialScale = 0.94f) + fadeIn(tween(180))) togetherWith
                (scaleOut(tween(240, easing = ease), targetScale = 1.04f) + fadeOut(tween(150)))
        } else {
            (scaleIn(tween(240, easing = ease), initialScale = 1.04f) + fadeIn(tween(180))) togetherWith
                (scaleOut(tween(240, easing = ease), targetScale = 0.94f) + fadeOut(tween(150)))
        }

        ScreenTransition.Elastic ->
            (slideInVertically(
                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            ) { h -> h / 12 } + fadeIn(tween(160, easing = ease))) togetherWith
                (scaleOut(tween(180, easing = ease), targetScale = 0.97f) + fadeOut(tween(140)))

        ScreenTransition.Curtain -> if (forward) {
            (slideInVertically(tween(280, easing = ease)) { h -> h / 3 } + fadeIn(tween(180))) togetherWith
                (scaleOut(tween(260, easing = ease), targetScale = 0.96f) + fadeOut(tween(200)))
        } else {
            (scaleIn(tween(260, easing = ease), initialScale = 0.96f) + fadeIn(tween(180))) togetherWith
                (slideOutVertically(tween(260, easing = ease)) { h -> h / 3 } + fadeOut(tween(200)))
        }

        ScreenTransition.Flip -> fadeIn(tween(190, easing = ease)) togetherWith fadeOut(tween(140))
    }
}

@Composable
fun AnimatedVisibilityScope.transitionDecoration(
    style: ScreenTransition,
    forward: Boolean,
    direction: Int = 1,
    reduceMotion: Boolean = false,
): Modifier {
    if (style != ScreenTransition.Flip || reduceMotion) return Modifier
    val sign = (if (forward) 1 else -1) * direction
    val angle by transition.animateFloat(
        transitionSpec = { tween(280, easing = MotionPolicy.EaseOutExpo) },
        label = "flip-angle",
    ) { state ->
        when (state) {
            EnterExitState.PreEnter -> 54f * sign
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> -54f * sign
        }
    }
    return Modifier.graphicsLayer {
        rotationY = angle
        cameraDistance = 14f * density
        transformOrigin = TransformOrigin(if (sign > 0) 0.15f else 0.85f, 0.5f)
        alpha = 1f - (abs(angle) / 110f)
    }
}

@Composable
fun layoutSign(): Int = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
