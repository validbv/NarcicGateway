package dev.valid7996.narcicgeteway.ui.shaders

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure AGSL port of React Bits Orb background shader (WebGL2 GLSL ES 3.00 -> Android 13+ AGSL).
 * URL: https://reactbits.dev/backgrounds/orb
 *
 * Key GLSL -> AGSL adaptations:
 * - Entry point changed to `half4 main(float2 fragCoord)`.
 * - Y axis flipped from WebGL bottom-left origin to Android top-left origin.
 * - `pow(x, 3.0)` replaced with `x * x * x` to avoid undefined `pow(0.0, y)` on mobile GPUs.
 * - Preserves exact quadratic premultiplied output `col.rgb * alpha * alpha, alpha`.
 */
const val ORB_AGSL = """
uniform float2 uResolution;
uniform float uTime;
uniform float uRotation;
uniform float2 uReach;
uniform float uNear;
uniform float uAwake;
uniform float3 uBackground;
uniform float3 uColor1;
uniform float3 uColor2;
uniform float3 uColor3;
uniform float uScale;
uniform float uWobble;
uniform float uGlow;
uniform float uBleed;
uniform float uHighlight;
uniform float uSwirl;
uniform float uOrbit;
uniform float2 uEcho;
uniform float uReveal;
uniform float uOpacity;
uniform float uTrail;
uniform float2 uTilt;

float3 hash33(float3 p3) {
    p3 = fract(p3 * float3(0.1031, 0.11369, 0.13787));
    p3 += dot(p3, p3.yxz + 19.19);
    return -1.0 + 2.0 * fract(float3(p3.x + p3.y, p3.x + p3.z, p3.y + p3.z) * p3.zyx);
}

float snoise3(float3 p) {
    const float K1 = 0.333333333;
    const float K2 = 0.166666667;
    float3 i = floor(p + (p.x + p.y + p.z) * K1);
    float3 d0 = p - (i - (i.x + i.y + i.z) * K2);
    float3 e = step(float3(0.0), d0 - d0.yzx);
    float3 i1 = e * (1.0 - e.zxy);
    float3 i2 = 1.0 - e.zxy * (1.0 - e);
    float3 d1 = d0 - (i1 - K2);
    float3 d2 = d0 - (i2 - K1);
    float3 d3 = d0 - 0.5;
    float4 h = max(0.6 - float4(dot(d0, d0), dot(d1, d1), dot(d2, d2), dot(d3, d3)), 0.0);
    float4 n = h * h * h * h * float4(
        dot(d0, hash33(i)),
        dot(d1, hash33(i + i1)),
        dot(d2, hash33(i + i2)),
        dot(d3, hash33(i + 1.0))
    );
    return dot(float4(31.316), n);
}

float light1(float intensity, float attenuation, float dist) {
    return intensity / (1.0 + dist * attenuation);
}

float light2(float intensity, float attenuation, float dist) {
    return intensity / (1.0 + dist * dist * attenuation);
}

float4 drawOrb(float2 uv) {
    float rawLen = length(uv);
    float2 dir = rawLen > 0.0001 ? uv / rawLen : float2(1.0, 0.0);
    float reachAmount = length(uReach);
    float2 reachDir = reachAmount > 0.00001 ? uReach / reachAmount : float2(1.0, 0.0);
    float facing = exp((dot(dir, reachDir) - 1.0) * 3.2);
    float len = max(rawLen - reachAmount * facing * smoothstep(0.25, 0.65, rawLen), 0.0);
    uv = dir * len;
    float ang = atan(dir.y, dir.x);
    float invLen = len > 0.0 ? 1.0 / len : 0.0;
    float near = facing * uNear;
    float bgLuminance = dot(uBackground, float3(0.299, 0.587, 0.114));

    float n0 = snoise3(float3(uv * 0.65, uTime * 0.5)) * 0.5 + 0.5;
    float r0 = mix(0.8 - 0.04 * uWobble, 0.8 + 0.04 * uWobble, n0);
    float d0 = distance(uv, (r0 * invLen) * uv);
    float v0 = light1(1.0, 10.0 / uGlow, d0);
    v0 *= smoothstep(r0 * 1.05, r0, len);
    float reach = max(uBleed, 0.04);
    float innerFade = smoothstep(r0 * (1.0 - 0.2 * reach), r0 * (1.0 - 0.05 * reach), len);
    v0 *= mix(innerFade, 1.0, bgLuminance * 0.7 * min(uBleed, 1.0));
    float body = smoothstep(0.8 - 0.2 * reach, 0.8, len);
    float cl = cos(ang + uSwirl) * 0.5 + 0.5;

    float2 head = float2(cos(uOrbit), sin(uOrbit));
    float2 pos = head * r0;
    float d = distance(uv, pos);
    float lag = atan(head.x * dir.y - head.y * dir.x, dot(dir, head));
    float trail = uTrail > 0.0 ? smoothstep(0.0, 0.35, lag) * exp(-max(lag, 0.0) * 2.6 / uTrail) : 0.0;
    float v1 = (light2(1.5, 5.0, d) + trail * 0.6) * uHighlight;
    v1 *= light1(1.0, 50.0, d0);
    float band = v0 * smoothstep(1.0, mix(0.6, 1.0, n0 * 0.5), len) * body;
    float hb = clamp(band / 0.82, 0.0, 1.0);
    float heat = hb * hb * hb;
    float bloom = light2(1.0, 160.0 / uGlow, max(len - r0, 0.0)) * smoothstep(0.4, 0.0, len - r0) * step(r0, len);

    float v2 = smoothstep(1.0, mix(0.6, 1.0, n0 * 0.5), len);
    float v3 = body;

    float3 colBase = mix(uColor1, uColor2, cl);
    float fadeAmount = mix(1.0, 0.1, bgLuminance);

    float echoD = abs(len - r0 - uEcho.x);
    float echo = light1(1.0, 60.0, echoD) * smoothstep(0.12, 0.0, echoD) * uEcho.y;

    float3 darkCol = mix(uColor3, colBase, v0);
    darkCol = (darkCol + v1) * v2 * v3 * (1.0 + uAwake + near * 0.35) + mix(colBase, float3(1.0), 0.25) * heat * (0.28 + near * 0.3);
    darkCol = clamp(darkCol + colBase * (bloom * 0.1 + echo), 0.0, 1.0);

    float3 lightCol = (colBase + v1) * mix(1.0, v2 * v3, fadeAmount);
    lightCol = mix(uBackground, lightCol, clamp(v0 + echo, 0.0, 1.0));
    lightCol = mix(lightCol, colBase, clamp(v0, 0.0, 1.0) * clamp(near * 0.4 + uAwake, 0.0, 0.6));
    lightCol = clamp(mix(lightCol, float3(1.0), clamp(v1 * 0.35, 0.0, 0.6)), 0.0, 1.0);

    float3 finalCol = mix(darkCol, lightCol, bgLuminance);
    float alpha = max(max(finalCol.r, finalCol.g), finalCol.b);
    return float4(finalCol / (alpha + 1e-5), alpha);
}

float2 toPlane(float2 p, out float hit) {
    float cx = cos(uTilt.x);
    float sx = sin(uTilt.x);
    float cy = cos(uTilt.y);
    float sy = sin(uTilt.y);
    float3 ex = float3(cy, 0.0, -sy);
    float3 ey = float3(sy * sx, cx, cy * sx);
    float3 normal = float3(sy * cx, -sx, cy * cx);
    float3 origin = float3(0.0, 0.0, 3.2);
    float3 ray = float3(p, -3.2);
    float denom = dot(normal, ray);
    float t = -dot(normal, origin) / (abs(denom) > 0.00001 ? denom : -0.00001);
    hit = t > 0.0 ? 1.0 : 0.0;
    float3 q = origin + ray * t;
    return float2(dot(q, ex), dot(q, ey));
}

half4 main(float2 fragCoord) {
    // Flip Y: Android top-left -> WebGL bottom-left
    float2 frag = float2(fragCoord.x, uResolution.y - fragCoord.y);
    float minDim = max(min(uResolution.x, uResolution.y), 1.0);
    float2 uv = (frag - uResolution * 0.5) / minDim * 2.0;
    uv *= uScale;

    float hit = 1.0;
    if (abs(uTilt.x) + abs(uTilt.y) > 0.0001) {
        uv = toPlane(uv, hit);
    }

    float s = sin(uRotation);
    float c = cos(uRotation);
    uv = float2(c * uv.x - s * uv.y, s * uv.x + c * uv.y);

    float4 col = drawOrb(uv);
    float dither = (fract(sin(dot(frag, float2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
    float alpha = clamp(col.a * hit * uReveal * uOpacity + dither, 0.0, 1.0);
    return half4(col.rgb * alpha * alpha, alpha);
}
"""

private const val ORB_INTRO_SECONDS = 1.1f
private const val ORB_FOCAL = 3.2f

/**
 * Jetpack Compose wrapper for React Bits Orb using real Android AGSL (`RuntimeShader`, API 33+).
 * Supports full spring reach/pulse physics, YIQ hue shift, 3D perspective tilt, touch tracking,
 * tap echo pulse, and intro reveal animation.
 */
@Composable
fun OrbAgsl(
    modifier: Modifier = Modifier,
    colors: List<Color> = listOf(Color(0xFF9C43FE), Color(0xFF4CC2E9), Color(0xFF101499)),
    hue: Float = 0f,
    backgroundColor: Color = Color.Black,
    size: Float = 1f,
    glow: Float = 1f,
    bleed: Float = 1f,
    wobble: Float = 1f,
    highlight: Float = 1f,
    trail: Float = 1f,
    tiltX: Float = 0f,
    tiltY: Float = 0f,
    speed: Float = 1f,
    hoverIntensity: Float = 1f,
    rotateOnHover: Boolean = false,
    forceHoverState: Boolean = false,
    followCursor: Boolean = false,
    clickPulse: Boolean = true,
    intro: Boolean = false,
    opacity: Float = 1f,
    paused: Boolean = false,
    externalPulseKey: Int = 0,
) {
    val c1 = shiftHueYiq(colors.getOrElse(0) { Color(0xFF9C43FE) }, hue)
    val c2 = shiftHueYiq(colors.getOrElse(1) { colors.getOrElse(0) { Color(0xFF4CC2E9) } }, hue)
    val c3 = shiftHueYiq(colors.getOrElse(2) { Color(0xFF101499) }, hue)

    val clampedSize = size.coerceIn(0.1f, 3f)
    val clampedGlow = glow.coerceIn(0.1f, 5f)
    val clampedBleed = bleed.coerceIn(0f, 4f)
    val clampedWobble = wobble.coerceAtLeast(0f)
    val clampedHighlight = highlight.coerceAtLeast(0f)
    val clampedTrail = trail.coerceAtLeast(0f)
    val clampedTiltX = tiltX.coerceIn(-70f, 70f)
    val clampedTiltY = tiltY.coerceIn(-70f, 70f)
    val clampedHover = hoverIntensity.coerceAtLeast(0f)
    val clampedOpacity = opacity.coerceIn(0f, 1f)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        OrbAgslCanvas(
            c1 = c1,
            c2 = c2,
            c3 = c3,
            backgroundColor = backgroundColor,
            sizeScale = clampedSize,
            glow = clampedGlow,
            bleed = clampedBleed,
            wobble = clampedWobble,
            highlight = clampedHighlight,
            trail = clampedTrail,
            tiltX = clampedTiltX,
            tiltY = clampedTiltY,
            speed = speed,
            hoverIntensity = clampedHover,
            rotateOnHover = rotateOnHover,
            forceHoverState = forceHoverState,
            followCursor = followCursor,
            clickPulse = clickPulse,
            intro = intro,
            opacity = clampedOpacity,
            paused = paused,
            externalPulseKey = externalPulseKey,
            modifier = modifier,
        )
    } else {
        // Fallback for API < 33
        Box(
            modifier = modifier.background(
                Brush.radialGradient(
                    0.5f to c3.toColor(clampedOpacity * 0.35f),
                    0.78f to c1.toColor(clampedOpacity * 0.85f),
                    0.86f to c2.toColor(clampedOpacity * 0.55f),
                    1.0f to Color.Transparent,
                ),
            ),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun OrbAgslCanvas(
    c1: Rgb,
    c2: Rgb,
    c3: Rgb,
    backgroundColor: Color,
    sizeScale: Float,
    glow: Float,
    bleed: Float,
    wobble: Float,
    highlight: Float,
    trail: Float,
    tiltX: Float,
    tiltY: Float,
    speed: Float,
    hoverIntensity: Float,
    rotateOnHover: Boolean,
    forceHoverState: Boolean,
    followCursor: Boolean,
    clickPulse: Boolean,
    intro: Boolean,
    opacity: Float,
    paused: Boolean,
    externalPulseKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val shader = remember { RuntimeShader(ORB_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }

    val sim = remember { OrbSimState(intro && !paused) }
    val latest = remember {
        mutableStateOf(
            OrbParams(
                sizeScale, tiltX, tiltY, speed, hoverIntensity,
                rotateOnHover, forceHoverState, followCursor, clickPulse, intro, paused,
            ),
        )
    }
    latest.value = OrbParams(
        sizeScale, tiltX, tiltY, speed, hoverIntensity,
        rotateOnHover, forceHoverState, followCursor, clickPulse, intro, paused,
    )

    var frameTick by remember { mutableLongStateOf(0L) }

    // External tap (connect button) pulses the ring cleanly without racing `paused`.
    LaunchedEffect(externalPulseKey) {
        if (externalPulseKey > 0 && externalPulseKey != sim.lastPulseKey) {
            sim.lastPulseKey = externalPulseKey
            sim.pulseSpeed += 1.05f
            sim.kick = 2.4f
            sim.echo = 0f
        }
    }

    fun toOrb(px: Float, py: Float, viewW: Float, viewH: Float, p: OrbParams): Pair<Float, Float> {
        val side = min(viewW, viewH).coerceAtLeast(1f)
        val scale = 1f / (p.sizeScale * (1f + sim.pulse))
        var ux = ((px - viewW / 2f) / side) * 2f * scale
        var uy = ((viewH / 2f - py) / side) * 2f * scale
        if (p.tiltX != 0f || p.tiltY != 0f) {
            val ax = (-p.tiltX * PI / 180.0).toFloat()
            val ay = (p.tiltY * PI / 180.0).toFloat()
            val cx = cos(ax)
            val sx = sin(ax)
            val cy = cos(ay)
            val sy = sin(ay)
            val nx = sy * cx
            val ny = -sx
            val nz = cy * cx
            val denom = nx * ux + ny * uy + nz * (-ORB_FOCAL)
            val t = -(nz * ORB_FOCAL) / (if (abs(denom) > 0.00001f) denom else -0.00001f)
            if (t <= 0f) return 99f to 99f
            val qx = ux * t
            val qy = uy * t
            val qz = ORB_FOCAL + (-ORB_FOCAL) * t
            ux = qx * cy - qz * sy
            uy = qx * sy * sx + qy * cx + qz * cy * sx
        }
        val s = sin(sim.rotation)
        val c = cos(sim.rotation)
        return (c * ux - s * uy) to (s * ux + c * uy)
    }

    LaunchedEffect(paused) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val p = latest.value
                val dt = if (lastNanos == 0L) 1f / 60f else ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0.0005f, 0.05f)
                lastNanos = nanos

                if (p.paused) {
                    sim.reveal = 1f
                    sim.pulse = 0f
                    sim.pulseSpeed = 0f
                    sim.echo = 1f
                    sim.kick = 0f
                    sim.hover = 0f
                    sim.near = 0f
                    sim.reachX = 0f
                    sim.reachY = 0f
                    sim.reachVx = 0f
                    sim.reachVy = 0f
                    frameTick = nanos
                    return@withFrameNanos
                }

                val (px, py) = toOrb(sim.pointerX, sim.pointerY, sim.viewW, sim.viewH, p)
                val dist = hypot(px, py)
                val region = if (sim.pointerInside) ((1.45f - dist) / 0.4f).coerceIn(0f, 1f) else 0f
                val zone = region * region * (3f - 2f * region)
                val aimed = zone * ((dist - 0.15f) / 0.45f).coerceIn(0f, 1f)
                val isNear = zone > 0.5f
                val hoverTarget = if (p.forceHoverState) 1f else zone
                sim.hover += (hoverTarget - sim.hover) * (1f - exp(-dt / 0.16f))

                val reach = 0.075f * p.hoverIntensity * aimed
                val goalX = if (dist > 0.0001f) (px / dist) * reach else 0f
                val goalY = if (dist > 0.0001f) (py / dist) * reach else 0f
                sim.reachVx += (70f * (goalX - sim.reachX) - 7f * sim.reachVx) * dt
                sim.reachVy += (70f * (goalY - sim.reachY) - 7f * sim.reachVy) * dt
                sim.reachX += sim.reachVx * dt
                sim.reachY += sim.reachVy * dt
                sim.near += (aimed * p.hoverIntensity - sim.near) * (1f - exp(-dt / 0.12f))

                val step = dt * p.speed
                sim.time += step
                sim.swirl += step * 2f * (1f + sim.kick)
                sim.echo = min(1f, sim.echo + dt / 1.2f)
                if (p.rotateOnHover) sim.rotation += dt * 0.3f * sim.hover

                val aim = atan2(py, px)
                if (p.followCursor && isNear) {
                    val delta = atan2(sin(aim - sim.orbit), cos(aim - sim.orbit))
                    sim.orbit += delta * (1f - exp(-dt * 6f))
                } else {
                    sim.orbit -= step
                }
                sim.orbit = atan2(sin(sim.orbit), cos(sim.orbit))

                sim.pulseSpeed += (-170f * sim.pulse - 11f * sim.pulseSpeed) * dt
                sim.pulse += sim.pulseSpeed * dt
                sim.kick *= exp(-dt * 2.5f)

                if (!p.intro) sim.reveal = 1f
                else if (sim.reveal < 1f) sim.reveal = min(1f, sim.reveal + dt / ORB_INTRO_SECONDS)

                frameTick = nanos
            }
            if (paused) break
        }
    }

    Canvas(
        modifier = modifier.pointerInput(clickPulse, followCursor, paused) {
            if (!clickPulse && !followCursor) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                sim.viewW = size.width.toFloat().coerceAtLeast(1f)
                sim.viewH = size.height.toFloat().coerceAtLeast(1f)
                sim.pointerX = down.position.x
                sim.pointerY = down.position.y
                sim.pointerInside = true

                val p = latest.value
                if (p.clickPulse && !p.paused) {
                    val (ox, oy) = toOrb(down.position.x, down.position.y, sim.viewW, sim.viewH, p)
                    if (hypot(ox, oy) <= 1f) {
                        sim.pulseSpeed += 0.9f
                        sim.kick = 2.2f
                        sim.echo = 0f
                    }
                }

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    sim.pointerX = change.position.x
                    sim.pointerY = change.position.y
                    sim.pointerInside = change.position.x in 0f..sim.viewW && change.position.y in 0f..sim.viewH
                }
                sim.pointerInside = false
            }
        },
    ) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick
        sim.viewW = size.width.coerceAtLeast(1f)
        sim.viewH = size.height.coerceAtLeast(1f)

        val reveal = sim.reveal
        val back = reveal - 1f
        val grow = 1f + 2.2f * back * back * back + 1.2f * back * back
        val rNorm = (reveal / 0.55f).coerceIn(0f, 1f)
        val revealSmooth = rNorm * rNorm * (3f - 2f * rNorm)
        val echoActive = if (sim.echo < 1f) (1f - sim.echo) * (1f - sim.echo) else 0f

        shader.setFloatUniform("uResolution", size.width, size.height)
        shader.setFloatUniform("uTime", sim.time)
        shader.setFloatUniform("uReach", sim.reachX, sim.reachY)
        shader.setFloatUniform("uNear", sim.near)
        shader.setFloatUniform("uAwake", sim.hover * hoverIntensity * 0.18f)
        shader.setFloatUniform("uRotation", sim.rotation)
        shader.setFloatUniform("uBackground", backgroundColor.red, backgroundColor.green, backgroundColor.blue)
        shader.setFloatUniform("uColor1", c1.r, c1.g, c1.b)
        shader.setFloatUniform("uColor2", c2.r, c2.g, c2.b)
        shader.setFloatUniform("uColor3", c3.r, c3.g, c3.b)
        shader.setFloatUniform("uScale", 1f / (sizeScale * (1f + sim.pulse) * (0.62f + 0.38f * grow)))
        shader.setFloatUniform("uWobble", wobble)
        shader.setFloatUniform("uGlow", glow)
        shader.setFloatUniform("uBleed", bleed)
        shader.setFloatUniform("uHighlight", highlight)
        shader.setFloatUniform("uEcho", sim.echo * 0.55f, echoActive)
        shader.setFloatUniform("uSwirl", sim.swirl)
        shader.setFloatUniform("uOrbit", sim.orbit)
        shader.setFloatUniform("uReveal", revealSmooth)
        shader.setFloatUniform("uOpacity", opacity)
        shader.setFloatUniform("uTrail", trail)
        shader.setFloatUniform(
            "uTilt",
            (-tiltX * PI / 180.0).toFloat(),
            (tiltY * PI / 180.0).toFloat(),
        )
        drawRect(brush = brush)
    }
}

private data class Rgb(val r: Float, val g: Float, val b: Float) {
    fun toColor(alpha: Float): Color = Color(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f), alpha.coerceIn(0f, 1f))
}

private fun shiftHueYiq(color: Color, degrees: Float): Rgb {
    if (degrees == 0f) return Rgb(color.red, color.green, color.blue)
    val angle = degrees * PI / 180.0
    val c = cos(angle).toFloat()
    val s = sin(angle).toFloat()
    val r = color.red
    val g = color.green
    val b = color.blue
    val y = 0.299f * r + 0.587f * g + 0.114f * b
    val i = 0.596f * r - 0.274f * g - 0.322f * b
    val q = 0.211f * r - 0.523f * g + 0.312f * b
    val ni = i * c - q * s
    val nq = i * s + q * c
    return Rgb(
        r = y + 0.956f * ni + 0.621f * nq,
        g = y - 0.272f * ni - 0.647f * nq,
        b = y - 1.106f * ni + 1.703f * nq,
    )
}

private class OrbSimState(runIntro: Boolean) {
    var time = 0f
    var swirl = 0f
    var orbit = 0f
    var echo = 1f
    var rotation = 0f
    var hover = 0f
    var near = 0f
    var reachX = 0f
    var reachY = 0f
    var reachVx = 0f
    var reachVy = 0f
    var pulse = 0f
    var pulseSpeed = 0f
    var kick = if (runIntro) 2.5f else 0f
    var reveal = if (runIntro) 0f else 1f
    var pointerX = 0f
    var pointerY = 0f
    var pointerInside = false
    var viewW = 1f
    var viewH = 1f
    var lastPulseKey = 0
}

private data class OrbParams(
    val sizeScale: Float,
    val tiltX: Float,
    val tiltY: Float,
    val speed: Float,
    val hoverIntensity: Float,
    val rotateOnHover: Boolean,
    val forceHoverState: Boolean,
    val followCursor: Boolean,
    val clickPulse: Boolean,
    val intro: Boolean,
    val paused: Boolean,
)
