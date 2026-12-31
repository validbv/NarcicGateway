package dev.valid7996.narcicgeteway.ui.shaders

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Assistant state for [SignalOrbAgsl], ported from React Bits SignalOrb.
 * URL: https://reactbits.dev/micro/signal-orb?state=idle
 */
enum class SignalOrbState(val rate: Float) {
    IDLE(0.035f),
    LISTENING(0.44f),
    THINKING(1.0f),
    SPEAKING(0.94f),
}

/**
 * Pure AGSL port of React Bits SignalOrb fragment shader (WebGL2 GLSL ES 3.00 -> Android 13+ AGSL).
 *
 * Key GLSL -> AGSL adaptations:
 * - Entry point changed to `half4 main(float2 fragCoord)`.
 * - Y axis flipped from WebGL bottom-left origin to Android top-left origin.
 * - `fwidth(d)` replaced with the exact analytical screen-space derivative `0.5 * (dx + dy)`
 *   because derivative builtins (`dFdx`/`dFdy`/`fwidth`) are unavailable in AGSL.
 * - `resolution.y` carries the logical dp size (matching CSS px in React Bits) so `small`
 *   matches the exact 36..124 transition threshold.
 * - Output is premultiplied alpha (`clamp(col, 0.0, 1.0) * coverage, coverage`).
 */
const val SIGNAL_ORB_AGSL = """
uniform float time;
uniform float2 resolution; // x = pixel size, y = logical dp size
uniform float3 tint;
uniform float3 light;
uniform float2 cursor;
uniform float4 motion;     // x = energy, y = listen, z = thinking(wave), w = speak
uniform float intensity;

float grain(float2 p) {
    float3 q = fract(p.xyx * float3(0.1031, 0.103, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(grain(i), grain(i + float2(1.0, 0.0)), f.x),
        mix(grain(i + float2(0.0, 1.0)), grain(i + 1.0), f.x),
        f.y
    ) - 0.5;
}

float haze(float2 p) {
    float2x2 m = float2x2(1.69, 1.27, -1.27, 1.69);
    float2 p1 = m * p;
    float2 p2 = m * p1;
    float2 p3 = m * p2;
    return noise(p) + 0.48 * noise(p1) + 0.24 * noise(p2) + 0.12 * noise(p3);
}

float speechRipple(float a, float t, float energy) {
    float roll = sin(2.0 * a + t * 3.1 + 0.6 * sin(2.4 * t));
    float swell = sin(3.0 * a - t * 3.9 + 1.2 * sin(1.9 * t));
    float ripple = sin(5.0 * a + t * 5.8 + roll) + 0.5 * sin(7.0 * a - t * 4.4 + swell);
    return (0.51 + 0.49 * energy) * (0.038 * roll + 0.045 * swell + 0.019 * ripple);
}

half4 main(float2 fragCoord) {
    float resX = max(resolution.x, 1.0);
    // Flip Y: Android top-left -> WebGL bottom-left
    float2 frag = float2(fragCoord.x, resX - fragCoord.y);
    float2 uv = frag / resX * 2.0 - 1.0;

    float t = time;
    float energy = motion.x;
    float listen = motion.y;
    float wave = motion.z;
    float speak = motion.w;

    float small = 1.0 - smoothstep(36.0, 124.0, resolution.y);
    float radius = 0.84 + 0.024 * listen + 0.006 * sin(t * 2.0) + energy * 0.076 - 0.018 * speak
        + wave * 0.030 * sin(t * 3.4);
    float ripple = speechRipple(atan(uv.y, uv.x + 0.00001), t, energy);
    ripple *= speak * smoothstep(0.0, 0.68, length(uv));
    float peak = max(0.0, radius + ripple - 0.92);
    radius += ripple - peak * peak / (peak + 0.07);

    float2 p = uv / max(radius, 0.001);
    float phaseFreq = 5.1 - small * 0.4;
    float phase = phaseFreq * p.x - 3.2 * t + 0.34 * sin(p.x * 2.4 + t * 1.6) - cursor.x * 0.7;
    float crest = sin(phase);
    float swell = 0.5 + 0.5 * sin(2.2 * t);
    float sx = 1.0 + wave * 0.085;
    float sy = 1.0 - wave * 0.130;
    float waveAmp = wave * (0.075 + 0.045 * swell);
    p /= float2(sx, sy);
    p.y -= waveAmp * crest;

    float pLen = length(p);
    float d = pLen - 1.0;

    // Analytical replacement for fwidth(d)
    float px = 2.0 / (resX * max(radius, 0.001));
    float2 n = p / max(pLen, 0.0001);
    float dPhaseDx = phaseFreq + 0.816 * cos((uv.x / max(radius, 0.001)) * 2.4 + t * 1.6);
    float slope = waveAmp * cos(phase) * dPhaseDx;
    float dx = px * abs(n.x / sx - n.y * slope);
    float dy = px * abs(n.y / sy);
    float aa = max(1.0 / resX, 0.5 * (dx + dy));

    float coverage = 1.0 - smoothstep(-aa, aa, d);
    if (coverage <= 0.0) {
        return half4(0.0);
    }

    float3 mist = mix(light, float3(1.0), 0.65);
    float3 deep = tint * float3(0.17, 0.14, 0.28);
    float z = sqrt(max(0.0, 1.0 - dot(p, p)));
    float arc = 1.0 - z;
    float2 q = p - cursor * float2(0.12, 0.16) * z;
    q *= 1.0 + 0.80 * arc;
    float angle = (0.18 + 0.24 * sin(0.82 * t) + (0.56 + speak * 0.32) * z) * (1.0 - 0.63 * wave);
    float ca = cos(angle);
    float sa = sin(angle);
    q = float2x2(ca, sa, -sa, ca) * q;
    float band = (0.34 + 0.14 * swell) * sin(phase + 2.1 * arc);
    q.y -= 0.54 * arc;
    q.y += mix(0.24 * sin(q.x * 3.6 - t * 1.3), -0.72 * band, wave) - energy * 0.22 + ripple * 0.85;

    float2 drift = float2(
        haze(q * 1.45 - float2(t * 0.42, 0.7)),
        haze(q * 1.15 + float2(2.0, t * 0.36))
    );
    float2 flow = q + 0.62 * drift;
    float vapor = haze(flow * 1.7 - float2(0.31 * t, 0.0));
    float wisps = haze(flow * float2(2.6, 6.4) + vapor * 0.78 - t * 0.16);
    float h = q.y - 0.85 * wave * band + (0.44 * drift.y + 0.36 * vapor + (1.0 - small) * 0.092 * wisps) * (1.0 - 0.30 * wave);

    float shade = 0.26 * vapor + 0.35 * drift.x - 0.18 * drift.y;
    float offset = p.x + 0.27 + shade;
    float beam = exp(-1.85 * offset * offset);
    float cloud = h + 0.072 * wisps * (1.0 - small) + 0.10 * drift.y;
    float height = p.y + 0.61 * drift.y + 0.15 * vapor;
    float3 air = mix(tint, light, 0.49 + 0.41 * beam);
    float3 sky = mix(air, tint * 0.54, smoothstep(0.06, 1.57, height) * (0.77 + 0.23 * wave));
    float density = smoothstep(-0.15 - 0.10 * wave, 0.28 - 0.12 * wave, cloud);
    float scatter = smoothstep(-0.41, 0.16, h) * (1.0 - smoothstep(0.12, 0.68, cloud));
    sky = mix(sky, mist, (0.22 + 0.69 * beam - 0.08 * wave + 0.09 * small) * scatter);

    float wake = p.y + 0.25 - 0.23 * sin(phase + 0.84 + 2.3 * arc) + 0.26 * vapor;
    float fold = mix(h + 0.34 + 0.37 * drift.x - 0.14 * flow.x, wake, 0.55 * wave);
    float front = smoothstep(-0.32, 0.13, fold);
    float3 base = mix(deep, tint * 0.94, smoothstep(-0.95, 0.0, h - shade));
    base = mix(base, light, 0.52 * front * smoothstep(-0.45, 0.21, h + shade + 0.16));
    float3 col = mix(base, sky, density);
    col = mix(col, deep, 0.44 * (1.0 - front));
    float layer = 1.0 - smoothstep(0.0, 0.21, abs(fold + 0.07 * vapor));
    col = mix(col, light, layer * (0.035 + 0.20 * beam + 0.22 * wave));

    float3 keyDir = normalize(float3(-0.50, 0.58, 0.64) + float3(cursor * 0.14, 0.0));
    float key = dot(float3(p, z), keyDir);
    float fill = smoothstep(-0.12, 0.98, dot(p, float2(0.76, -0.65)));
    float rim = arc * arc;
    float diffuse = smoothstep(-0.18, 0.88, key + 0.10 * shade);
    col *= 0.23 + 0.85 * diffuse;
    col = mix(col, mist, 0.18 * smoothstep(0.62, 1.0, key + 0.11 * shade));
    col += tint * fill * (0.17 + 0.65 * arc);
    col = mix(col, light, rim * (0.2 + 0.46 * fill + 0.52 * smoothstep(-0.31, 0.65, key)));
    col = pow(max(col, float3(0.001)), float3(1.0 / max(0.01, intensity)));
    col += (grain(frag) - 0.5) * 0.068 * (1.0 - small);

    return half4(clamp(col, 0.0, 1.0) * coverage, coverage);
}
"""

/**
 * Jetpack Compose wrapper for React Bits SignalOrb using real Android AGSL (`RuntimeShader`, API 33+).
 * Falls back to a radial gradient on API < 33.
 */
@Composable
fun SignalOrbAgsl(
    modifier: Modifier = Modifier,
    state: SignalOrbState = SignalOrbState.IDLE,
    level: Float? = null,
    size: Dp = 204.dp,
    color: Color = Color(0xFF2852F5),
    highlight: Color = Color(0xFF7EC9FF),
    speed: Float = 1f,
    intensity: Float = 1f,
    sensitivity: Float = 1f,
    followPointer: Boolean = false,
    paused: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentDescription: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 0.97f else 1f,
        animationSpec = tween(durationMillis = 300),
        label = "signalOrbPress",
    )
    val listeningGlowAlpha by animateFloatAsState(
        targetValue = if (state == SignalOrbState.LISTENING) 1f else 0f,
        animationSpec = tween(durationMillis = 500),
        label = "signalOrbListeningGlow",
    )

    val containerModifier = modifier
        .size(size)
        .aspectRatio(1f)
        .semantics {
            this.contentDescription = contentDescription ?: "Assistant ${state.name.lowercase()}"
            if (onClick != null) this.role = Role.Button
        }
        .let { base ->
            if (onClick != null) {
                base.clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                )
            } else {
                base
            }
        }

    Box(
        modifier = containerModifier.drawBehind {
            if (listeningGlowAlpha > 0.001f) {
                // Soft outer listening aura approximating SignalOrb.css box-shadow
                val w = this.size.width
                val rTop = w * 0.52f
                val rBot = w * 0.58f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to highlight.copy(alpha = 0.55f * listeningGlowAlpha),
                        0.55f to highlight.copy(alpha = 0.18f * listeningGlowAlpha),
                        1f to Color.Transparent,
                        center = androidx.compose.ui.geometry.Offset(center.x, center.y - w * 0.04f),
                        radius = rTop,
                    ),
                    radius = rTop,
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to color.copy(alpha = 0.55f * listeningGlowAlpha),
                        0.6f to color.copy(alpha = 0.2f * listeningGlowAlpha),
                        1f to Color.Transparent,
                        center = androidx.compose.ui.geometry.Offset(center.x, center.y + w * 0.04f),
                        radius = rBot,
                    ),
                    radius = rBot,
                )
            }
        },
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            SignalOrbAgslCanvas(
                state = state,
                level = level,
                logicalSizeDp = size.value,
                color = color,
                highlight = highlight,
                speed = speed,
                intensity = intensity,
                sensitivity = sensitivity,
                followPointer = followPointer,
                paused = paused,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    },
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            0.13f to highlight,
                            0.84f to color,
                            0.85f to Color.Transparent,
                        ),
                    ),
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun SignalOrbAgslCanvas(
    state: SignalOrbState,
    level: Float?,
    logicalSizeDp: Float,
    color: Color,
    highlight: Color,
    speed: Float,
    intensity: Float,
    sensitivity: Float,
    followPointer: Boolean,
    paused: Boolean,
    modifier: Modifier = Modifier,
) {
    val shader = remember { RuntimeShader(SIGNAL_ORB_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val density = LocalDensity.current.density

    var targetX by remember { mutableFloatStateOf(0f) }
    var targetY by remember { mutableFloatStateOf(0f) }

    val animState = remember { SignalOrbAnimState(state) }
    var frameTick by remember { mutableStateOf(0L) }

    // Keep latest props in a holder without restarting the frame loop
    val latest = remember { mutableStateOf(SignalOrbParams(state, level, speed, sensitivity, followPointer, paused)) }
    latest.value = SignalOrbParams(state, level, speed, sensitivity, followPointer, paused)

    LaunchedEffect(paused, state, level) {
        var prevNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val opts = latest.value
                val dt = if (prevNanos == 0L) 0.016f else ((nanos - prevNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                prevNanos = nanos

                val isThinking = opts.state == SignalOrbState.THINKING
                val k = if (opts.paused) 1f else 1f - exp(-dt * if (isThinking) 16f else 7.5f)
                if (!opts.paused && isThinking && animState.thinking < 1f) {
                    animState.thinking = 1f
                    animState.velocity = opts.state.rate
                }
                animState.velocity += (opts.state.rate - animState.velocity) * k
                animState.listening += ((if (opts.state == SignalOrbState.LISTENING) 1f else 0f) - animState.listening) * k
                animState.thinking += ((if (isThinking) 1f else 0f) - animState.thinking) * k
                animState.speaking += ((if (opts.state == SignalOrbState.SPEAKING) 1f else 0f) - animState.speaking) * k

                val t = animState.time
                val speech = 0.16f + 0.68f * abs(sin(8f * t) * sin(5.4f * t + 0.72f))
                val signal = opts.level ?: (
                    animState.speaking * speech +
                        animState.listening * (0.24f + 0.15f * sin(t * 5f))
                    )
                val amplitude = (signal * opts.sensitivity).coerceIn(0f, 1f)
                val energyK = if (opts.paused) 1f else 1f - exp(-dt * 16f)
                animState.energy += (amplitude - animState.energy) * energyK

                if (!opts.paused) {
                    animState.time += dt * animState.velocity * opts.speed
                }

                val goalX = if (opts.followPointer && !opts.paused) targetX else 0f
                val goalY = if (opts.followPointer && !opts.paused) targetY else 0f
                animState.px += (goalX - animState.px) * k
                animState.py += (goalY - animState.py) * k

                frameTick = nanos
            }
            if (paused) break
        }
    }

    Canvas(
        modifier = modifier.pointerInput(followPointer) {
            if (!followPointer) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                targetX = ((down.position.x / size.width.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                targetY = (1f - (down.position.y / size.height.coerceAtLeast(1)) * 2f).coerceIn(-1f, 1f)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    targetX = ((change.position.x / size.width.coerceAtLeast(1)) * 2f - 1f).coerceIn(-1f, 1f)
                    targetY = (1f - (change.position.y / size.height.coerceAtLeast(1)) * 2f).coerceIn(-1f, 1f)
                }
                targetX = 0f
                targetY = 0f
            }
        },
    ) {
        // Read frameTick so Canvas invalidates each vsync frame without recomposing
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        val logicalSize = if (logicalSizeDp > 0f) logicalSizeDp else size.width / density
        shader.setFloatUniform("time", animState.time)
        shader.setFloatUniform("resolution", size.width, logicalSize)
        shader.setFloatUniform("tint", color.red, color.green, color.blue)
        shader.setFloatUniform("light", highlight.red, highlight.green, highlight.blue)
        shader.setFloatUniform("cursor", animState.px, animState.py)
        shader.setFloatUniform(
            "motion",
            animState.energy,
            animState.listening,
            animState.thinking,
            animState.speaking,
        )
        shader.setFloatUniform("intensity", intensity)
        drawRect(brush = brush)
    }
}

private class SignalOrbAnimState(initial: SignalOrbState) {
    var time = 0f
    var velocity = initial.rate
    var listening = if (initial == SignalOrbState.LISTENING) 1f else 0f
    var thinking = if (initial == SignalOrbState.THINKING) 1f else 0f
    var speaking = if (initial == SignalOrbState.SPEAKING) 1f else 0f
    var energy = 0f
    var px = 0f
    var py = 0f
}

private data class SignalOrbParams(
    val state: SignalOrbState,
    val level: Float?,
    val speed: Float,
    val sensitivity: Float,
    val followPointer: Boolean,
    val paused: Boolean,
)
