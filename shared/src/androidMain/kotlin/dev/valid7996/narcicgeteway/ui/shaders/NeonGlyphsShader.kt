package dev.valid7996.narcicgeteway.ui.shaders

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private const val NG_MAX_COLORS = 8
private const val NG_MAX_CLICKS = 4
private const val NG_MAX_STEPS = 56
private const val NG_INTRO_SECONDS = 2.4f
private const val NG_CLICK_SECONDS = 1.6f
private const val NG_ATLAS_CELL_SRC = 64
private const val NG_ATLAS_CELL_MIP2 = 16
private const val NG_ATLAS_CELL_MIP4 = 4
private const val NG_ATLAS_COLUMNS = 16
private const val NG_MAX_RENDER_DIM = 1920

/**
 * Default palette matching the requested React Bits URL:
 * https://reactbits.dev/backgrounds/neon-glyphs?colors=a6f3fa,3b82f6,6fd6f7,3b82f6,1b5d92
 */
val DefaultNeonGlyphsColors = listOf(
    Color(0xFFA6F3FA),
    Color(0xFF3B82F6),
    Color(0xFF6FD6F7),
    Color(0xFF3B82F6),
    Color(0xFF1B5D92),
)

const val DEFAULT_NEON_GLYPHS_CHARACTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789#$%&*+=<>?!"

/**
 * Pass 1 — 3D raymarched glyph volume (AGSL port of `SCENE` from React Bits NeonGlyphs.tsx).
 *
 * Key GLSL -> AGSL adaptations:
 * - Entry point changed to `half4 main(float2 fragCoord)`, Y flipped to WebGL bottom-left origin.
 * - `uColors[idx]` dynamic indexing replaced with constant-branch dispatch (`uColor0..uColor7`)
 *   because SkSL/AGSL forbids non-constant uniform array indexing.
 * - `uClicks` unrolled into `uClick0..uClick3` for maximum driver compatibility (Adreno/Mali).
 * - `uBasis` mat3 passed as orthonormal basis vectors `uBasisU`, `uBasisV`, `uBasisN`.
 * - `textureLod(uAtlas, uv, lod)` replaced with dual mip-baked `uniform shader` atlases
 *   (`uAtlas` at 16px/cell = mip 2, `uAtlasFar` at 4px/cell = mip 4) sampled in pixel coordinates.
 */
const val NEON_GLYPHS_SCENE_AGSL = """
uniform shader uAtlas;
uniform shader uAtlasFar;
uniform float2 uRes;
uniform float uAtlasCols;
uniform float uCount;
uniform float uCell;
uniform float3 uBasisU;
uniform float3 uBasisV;
uniform float3 uBasisN;
uniform float uFocal;
uniform float uDepth;
uniform float uTime;
uniform float uGlyphTime;
uniform float uDensity;
uniform float uFlicker;
uniform float uBrightness;
uniform float uSeed;
uniform float3 uColor0;
uniform float3 uColor1;
uniform float3 uColor2;
uniform float3 uColor3;
uniform float3 uColor4;
uniform float3 uColor5;
uniform float3 uColor6;
uniform float3 uColor7;
uniform float uColorCount;
uniform float4 uHover;
uniform float4 uClick0;
uniform float4 uClick1;
uniform float4 uClick2;
uniform float4 uClick3;
uniform float uIntro;

float h21(float2 p) {
    float3 q = fract(float3(p.xyx) * float3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float h31(float3 p) {
    p = fract(p * float3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yxz + 33.33);
    return fract((p.x + p.y) * p.z);
}

float3 pickColor(float h) {
    float idx = min(floor(h * uColorCount), uColorCount - 1.0);
    if (idx < 0.5) return uColor0;
    if (idx < 1.5) return uColor1;
    if (idx < 2.5) return uColor2;
    if (idx < 3.5) return uColor3;
    if (idx < 4.5) return uColor4;
    if (idx < 5.5) return uColor5;
    if (idx < 6.5) return uColor6;
    return uColor7;
}

float sampleGlyph(float id, float2 local, float lod) {
    float2 q = (floor(clamp(local, 0.0, 0.999) * 14.0) + 0.5) / 14.0;
    float index = min(floor(id * uCount), uCount - 1.0);
    float column = mod(index, uAtlasCols);
    float row = floor(index / uAtlasCols);
    float2 cellUv = float2(column + q.x, row + 1.0 - q.y);
    float s2 = uAtlas.eval(cellUv * 16.0).a;
    float s4 = uAtlasFar.eval(cellUv * 4.0).a;
    return mix(s2, s4, clamp((lod - 2.0) * 0.5, 0.0, 1.0));
}

void applyClick(float4 click, float2 cellXY, float seedIdx, inout bool present, inout float power, inout float3 color, inout float rate) {
    if (click.w <= 0.0) return;
    float reach = length(cellXY + 0.5 - click.xy) - click.z * 16.0;
    float fade = 1.0 - click.z / 1.6;
    float ring = exp(-reach * reach / 5.0) * fade * fade;
    if (ring < 0.03) return;
    if (present) {
        power *= 1.0 + 2.5 * ring;
        color = mix(color, float3(1.0), 0.4 * ring);
        rate = max(rate, 16.0);
    } else if (h31(float3(cellXY, 0.0) + uSeed + seedIdx * 5.1 + 71.0) < ring * 0.5) {
        present = true;
        power = 2.0 * ring;
        color = mix(color, float3(1.0), 0.3);
        rate = 16.0;
    }
}

half4 main(float2 fragCoord) {
    // Flip Y: Android top-left -> WebGL bottom-left
    float2 frag = float2(fragCoord.x, uRes.y - fragCoord.y);
    float2 p = (frag - 0.5 * uRes) / max(uRes.y, 1.0);
    float3 rd = normalize(float3(p, -uFocal));
    float3 U = uBasisU;
    float3 V = uBasisV;
    float3 N = uBasisN;
    float3 C = float3(0.0, 0.0, -uFocal);
    float halfDepth = 0.5 * uDepth * uCell;
    float dn = dot(rd, N);
    float cn = dot(C, N);
    float tNear = 0.0;
    float tFar = 40.0 * uFocal;

    if (abs(dn) > 1e-5) {
        float ta = (cn - halfDepth) / dn;
        float tb = (cn + halfDepth) / dn;
        tNear = max(min(ta, tb), 0.0);
        tFar = max(ta, tb);
    } else if (abs(cn) > halfDepth) {
        return half4(0.0, 0.0, 0.0, 1.0);
    }
    if (tFar <= tNear) {
        return half4(0.0, 0.0, 0.0, 1.0);
    }

    float stepLen = 0.5 * uCell;
    float count = min(ceil((tFar - tNear) / max(stepLen, 1e-5)), 56.0);
    float3 right = normalize(cross(rd, float3(0.0, 1.0, 0.0)));
    float3 up = cross(right, rd);
    float jitter = fract(52.9829189 * fract(dot(frag, float2(0.06711056, 0.00583715))));
    float t = tNear + stepLen * jitter;
    float3 P0 = rd * t - C;
    float3 L = float3(dot(P0, U), dot(P0, V), dot(P0, N)) / max(uCell, 1e-5);
    float3 dL = float3(dot(rd, U), dot(rd, V), dot(rd, N)) * 0.5;
    float depthScale = uFocal * uRes.y * uCell / max(-rd.z, 0.05);
    float3 flow = float3(0.9 * sin(uTime * 0.05), uTime * 0.22, 0.6 * sin(uTime * 0.037));
    float3 accum = float3(0.0);

    for (int i = 0; i < 56; i++) {
        if (float(i) >= count) break;
        float tt = t + float(i) * stepLen;
        float layer = floor(L.z);
        float3 Lp = L + float3(h21(float2(layer, 5.3) + uSeed), h21(float2(layer, 8.1) + uSeed), 0.0) - flow;
        float3 cell = floor(Lp);
        float appear = clamp((uIntro - abs(cell.x) * 0.012 - abs(cell.y) * 0.016 - h31(cell + uSeed + 19.0) * 0.7) / 0.35, 0.0, 1.0);
        if (appear > 0.0) {
            float cycle = uTime * (0.06 + 0.07 * h31(cell + uSeed + 2.7)) + h31(cell + uSeed + 4.9);
            float slot = floor(cycle);
            float phase = cycle - slot;
            float3 id = cell + slot * 31.0;
            bool present = h31(id + uSeed + 13.7) < uDensity;
            float power = present
                ? (1.0 + 1.6 * h31(id + uSeed + 9.0)) * smoothstep(0.0, 0.2, phase) * (1.0 - smoothstep(0.7, 1.0, phase))
                : 0.0;
            float3 color = pickColor(h31(id + uSeed + 3.0));
            float rate = 4.0;

            if (uHover.w > 0.001) {
                float2 hv = (cell.xy + 0.5 - uHover.xy) / uHover.z;
                float w = exp(-dot(hv, hv)) * uHover.w;
                if (present) {
                    power *= 1.0 + 1.2 * w;
                    rate += 10.0 * w;
                } else if (w > 0.02 && h31(cell + uSeed + 63.0) < w * 0.25) {
                    present = true;
                    power = 1.4 * w;
                    rate = 12.0;
                }
            }

            applyClick(uClick0, cell.xy, 0.0, present, power, color, rate);
            applyClick(uClick1, cell.xy, 1.0, present, power, color, rate);
            applyClick(uClick2, cell.xy, 2.0, present, power, color, rate);
            applyClick(uClick3, cell.xy, 3.0, present, power, color, rate);

            if (present && power > 0.001) {
                float3 bob = 0.1 * sin(
                    uTime * (0.4 + 0.5 * float3(h31(id + 1.1), h31(id + 2.2), h31(id + 3.3))) +
                        6.2831 * float3(h31(id + 4.4), h31(id + 5.5), h31(id + 6.6))
                );
                float3 offset = (Lp - cell - 0.5 - bob) / 0.8;
                float3 world = U * offset.x + V * offset.y + N * offset.z;
                float2 local = float2(dot(world, right), dot(world, up)) + 0.5;
                if (local.x > 0.0 && local.x < 1.0 && local.y > 0.0 && local.y < 1.0) {
                    float pixels = depthScale / max(tt, 1e-4) * 0.8;
                    float lod = clamp(log2(64.0 / max(pixels, 1.0)), 2.0, 6.0);
                    float seedHash = h31(id + uSeed + 11.0);
                    float charId = h31(id * 1.31 + floor(uGlyphTime * rate + seedHash * 9.0) * 17.17 + uSeed);
                    float ink = sampleGlyph(charId, local, lod);
                    float cover = smoothstep(0.25, 0.45, ink) * ink;
                    if (cover > 0.0) {
                        float beat = floor(uTime * 3.5 + seedHash * 3.0);
                        if (h31(id * 0.73 + beat * 9.13 + uSeed) > 1.0 - uFlicker) {
                            power *= 5.5;
                            color = mix(color, float3(1.0), 0.4);
                        }
                        color = mix(color, pickColor(fract(seedHash + 0.37 + uTime * 0.05 + Lp.y * 0.012)), 0.25);
                        float fog = exp(-tt / max(uCell, 1e-5) * 0.0086);
                        accum += color * cover * power * appear * fog * smoothstep(1.5, 4.0, pixels);
                    }
                }
            }
        }
        L += dL;
    }

    return half4(accum * 0.3 * uBrightness, 1.0);
}
"""

/** Pass 2 — Exact AGSL port of `DOWN` (4-tap box downsample clamped to 2.0). */
const val NEON_GLYPHS_DOWN_AGSL = """
uniform shader uSource;
half4 main(float2 fragCoord) {
    float2 base = fragCoord * 2.0;
    float3 c = uSource.eval(base + float2(-0.5, -0.5)).rgb;
    c += uSource.eval(base + float2(0.5, -0.5)).rgb;
    c += uSource.eval(base + float2(-0.5, 0.5)).rgb;
    c += uSource.eval(base + float2(0.5, 0.5)).rgb;
    return half4(min(c * 0.25, float3(2.0)), 1.0);
}
"""

/** Pass 3 — Exact AGSL port of `BLUR` (5-tap separable Gaussian blur). */
const val NEON_GLYPHS_BLUR_AGSL = """
uniform shader uSource;
uniform float2 uStep; // (1,0) or (0,1) in pixels
half4 main(float2 fragCoord) {
    float3 c = uSource.eval(fragCoord).rgb * 0.2270270;
    c += uSource.eval(fragCoord + uStep * 1.3846154).rgb * 0.3162162;
    c += uSource.eval(fragCoord - uStep * 1.3846154).rgb * 0.3162162;
    c += uSource.eval(fragCoord + uStep * 3.2307692).rgb * 0.0702703;
    c += uSource.eval(fragCoord - uStep * 3.2307692).rgb * 0.0702703;
    return half4(c, 1.0);
}
"""

/** Pass 4 — Exact AGSL port of `UP` (upsample pyramid add). */
const val NEON_GLYPHS_UP_AGSL = """
uniform shader uSource;
uniform shader uBase;
uniform float2 uScale; // sourceSize / baseSize
half4 main(float2 fragCoord) {
    return half4(uBase.eval(fragCoord).rgb + uSource.eval(fragCoord * uScale).rgb * 0.8, 1.0);
}
"""

/** Pass 5 — Exact AGSL port of `ACCUM` (temporal trail ping-pong). */
const val NEON_GLYPHS_ACCUM_AGSL = """
uniform shader uScene;
uniform shader uBloom;
uniform shader uPrev;
uniform float2 uSceneScale; // sceneBitmapSize / outputSize
uniform float2 uBloomScale; // bloomBitmapSize / outputSize
uniform float uGlow;
uniform float uBlend;

half4 main(float2 fragCoord) {
    float3 sceneCol = uScene.eval(fragCoord * uSceneScale).rgb;
    float3 bloomCol = uBloom.eval(fragCoord * uBloomScale).rgb;
    float3 current = sceneCol + bloomCol * uGlow;
    float3 previous = uPrev.eval(fragCoord).rgb;
    return half4(mix(previous, current, uBlend), 1.0);
}
"""

/** Pass 6 — Exact AGSL port of `COMPOSITE` (feather mask, chromatic aberration, tone map, light mode). */
const val NEON_GLYPHS_COMPOSITE_AGSL = """
uniform shader uScene;
uniform float2 uRes;
uniform float uFade;
uniform float uAberration;
uniform float uLightMode;
uniform float uOpacity;

float feather(float x, float w) {
    if (w <= 0.0) return 1.0;
    float t = clamp(min(x, 1.0 - x) / w, 0.0, 1.0);
    return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
}

float mask(float2 uv) {
    return feather(uv.x, uFade * 0.34) * feather(uv.y, uFade * 0.44);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uRes, float2(1.0));
    float m = mask(uv);
    float aspect = uRes.x / max(uRes.y, 1.0);
    float2 dir = (uv - 0.5) * float2(aspect, 1.0);
    float edge = 1.0 - m;
    float2 shift = dir * uAberration * (0.004 + 0.05 * edge * edge) / float2(aspect, 1.0);
    float2 ur = uv + shift;
    float2 ub = uv - shift;

    float3 c = float3(
        uScene.eval(ur * uRes).r * mask(ur),
        uScene.eval(uv * uRes).g * m,
        uScene.eval(ub * uRes).b * mask(ub)
    );
    float peak = max(max(c.r, c.g), c.b);
    if (peak <= 0.0005) {
        return half4(0.0);
    }

    float mapped = peak < 0.75 ? peak : 0.75 + 0.25 * (1.0 - exp(-(peak - 0.75) / 0.25));
    float3 col = c * (mapped / peak);
    col = mix(col, float3(mapped), smoothstep(0.9, 2.6, peak) * 0.55);

    float alpha;
    if (uLightMode > 0.5) {
        float3 hue = c / peak;
        float lum = dot(hue, float3(0.2126, 0.7152, 0.0722));
        hue = clamp(mix(float3(lum), hue, 1.7), 0.0, 1.0);
        lum = dot(hue, float3(0.2126, 0.7152, 0.0722));
        float3 ink = clamp(hue * (0.46 / max(lum, 0.2)), 0.0, 1.0);
        float lift = max(peak - 0.14, 0.0) / 0.86;
        alpha = (1.0 - exp(-3.2 * lift)) * 0.95;
        col = ink * alpha;
    } else {
        alpha = max(max(col.r, col.g), col.b);
    }
    return half4(col * uOpacity, alpha * uOpacity);
}
"""

/**
 * Jetpack Compose wrapper for React Bits NeonGlyphs using real Android AGSL (`RuntimeShader`, API 33+).
 *
 * Uses zero-copy GPU `HardwareRenderer` + `ImageReader`/`HardwareBuffer` offscreen targets to execute:
 * 1. `NEON_GLYPHS_SCENE_AGSL` (3D raymarched glyph volume with mip-baked bitmap atlas).
 * 2. Multi-scale GPU Gaussian bloom (`RenderEffect.createBlurEffect` additive stack).
 * 3. `NEON_GLYPHS_ACCUM_AGSL` (true ping-pong temporal trails).
 * 4. `NEON_GLYPHS_COMPOSITE_AGSL` (quintic edge fade, chromatic aberration, tone mapping, light mode).
 *
 * Note: [NEON_GLYPHS_DOWN_AGSL], [NEON_GLYPHS_BLUR_AGSL], and [NEON_GLYPHS_UP_AGSL] are also
 * exported verbatim above for callers that want to run the manual 6-level pyramid.
 */
@Composable
fun NeonGlyphsAgsl(
    modifier: Modifier = Modifier,
    colors: List<Color> = DefaultNeonGlyphsColors,
    characters: String = DEFAULT_NEON_GLYPHS_CHARACTERS,
    typeface: Typeface = Typeface.MONOSPACE,
    cellSizeDp: Float = 16f,
    depth: Int = 12,
    tilt: Float = 25f,
    turn: Float = 0f,
    rotation: Float = 0f,
    perspective: Float = 60f,
    sway: Float = 0.5f,
    speed: Float = 0.15f,
    density: Float = 0.1f,
    trails: Float = 0.25f,
    glow: Float = 0.75f,
    flicker: Float = 0.5f,
    scramble: Float = 0.5f,
    brightness: Float = 1f,
    fade: Float = 0.75f,
    aberration: Float = 0.5f,
    variation: Float = 0f,
    opacity: Float = 1f,
    intro: Boolean = true,
    touchInteraction: Boolean = true,
    burstOnClick: Boolean = true,
    lightMode: Boolean = false,
    paused: Boolean = false,
    externalTouchX: Float = -1f,
    externalTouchY: Float = -1f,
    externalTouchDown: Boolean = false,
    externalPulseKey: Int = 0,
) {
    val palette = remember(colors) {
        (colors.ifEmpty { DefaultNeonGlyphsColors }).take(NG_MAX_COLORS)
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        NeonGlyphsAgslCanvas(
            palette = palette,
            characters = characters.ifEmpty { DEFAULT_NEON_GLYPHS_CHARACTERS },
            typeface = typeface,
            cellSizeDp = cellSizeDp.coerceIn(6f, 80f),
            depth = depth.coerceIn(1, 32),
            tilt = tilt.coerceIn(-80f, 80f),
            turn = turn.coerceIn(-80f, 80f),
            rotation = rotation,
            perspective = perspective.coerceIn(10f, 120f),
            sway = sway.coerceIn(0f, 2f),
            speed = speed.coerceAtLeast(0f),
            glyphDensity = density.coerceIn(0f, 1f),
            trails = trails.coerceIn(0f, 1f),
            glow = glow.coerceIn(0f, 3f),
            flicker = flicker.coerceIn(0f, 1f),
            scramble = scramble.coerceIn(0f, 4f),
            brightness = brightness.coerceAtLeast(0f),
            fade = fade.coerceIn(0f, 1f),
            aberration = aberration.coerceIn(0f, 2f),
            variation = variation,
            opacity = opacity.coerceIn(0f, 1f),
            intro = intro,
            touchInteraction = touchInteraction,
            burstOnClick = burstOnClick,
            lightMode = lightMode,
            paused = paused,
            externalTouchX = externalTouchX,
            externalTouchY = externalTouchY,
            externalTouchDown = externalTouchDown,
            externalPulseKey = externalPulseKey,
            modifier = modifier,
        )
    } else {
        // Fallback for API < 33
        val c0 = palette.first()
        val c1 = palette.getOrElse(1) { c0 }
        Box(
            modifier = modifier.background(
                Brush.linearGradient(
                    colors = listOf(c0.copy(alpha = 0.25f * opacity), c1.copy(alpha = 0.15f * opacity), Color.Transparent),
                ),
            ),
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun NeonGlyphsAgslCanvas(
    palette: List<Color>,
    characters: String,
    typeface: Typeface,
    cellSizeDp: Float,
    depth: Int,
    tilt: Float,
    turn: Float,
    rotation: Float,
    perspective: Float,
    sway: Float,
    speed: Float,
    glyphDensity: Float,
    trails: Float,
    glow: Float,
    flicker: Float,
    scramble: Float,
    brightness: Float,
    fade: Float,
    aberration: Float,
    variation: Float,
    opacity: Float,
    intro: Boolean,
    touchInteraction: Boolean,
    burstOnClick: Boolean,
    lightMode: Boolean,
    paused: Boolean,
    externalTouchX: Float = -1f,
    externalTouchY: Float = -1f,
    externalTouchDown: Boolean = false,
    externalPulseKey: Int = 0,
    modifier: Modifier = Modifier,
) {
    val pxDensity = LocalDensity.current.density
    val atlas = remember(characters, typeface) { buildNeonGlyphAtlas(characters, typeface) }
    val pipeline = remember { NeonGlyphsPipeline() }
    val sim = remember { NeonGlyphsSimState(intro && !paused) }

    val latest = remember {
        mutableStateOf(
            NeonGlyphsParams(
                cellSizePx = cellSizeDp * pxDensity,
                depth = depth,
                tilt = tilt,
                turn = turn,
                rotation = rotation,
                perspective = perspective,
                sway = sway,
                speed = speed,
                density = glyphDensity,
                trails = trails,
                glow = glow,
                flicker = flicker,
                scramble = scramble,
                brightness = brightness,
                fade = fade,
                aberration = aberration,
                variation = variation,
                opacity = opacity,
                lightMode = lightMode,
                touchInteraction = touchInteraction,
                burstOnClick = burstOnClick,
                paused = paused,
                palette = palette,
                externalTouchX = externalTouchX,
                externalTouchY = externalTouchY,
                externalTouchDown = externalTouchDown,
            ),
        )
    }
    latest.value = NeonGlyphsParams(
        cellSizePx = cellSizeDp * pxDensity,
        depth = depth,
        tilt = tilt,
        turn = turn,
        rotation = rotation,
        perspective = perspective,
        sway = sway,
        speed = speed,
        density = glyphDensity,
        trails = trails,
        glow = glow,
        flicker = flicker,
        scramble = scramble,
        brightness = brightness,
        fade = fade,
        aberration = aberration,
        variation = variation,
        opacity = opacity,
        lightMode = lightMode,
        touchInteraction = touchInteraction,
        burstOnClick = burstOnClick,
        paused = paused,
        palette = palette,
    )

    DisposableEffect(atlas) {
        onDispose { atlas.recycle() }
    }
    DisposableEffect(pipeline) {
        onDispose { pipeline.close() }
    }

    var frameTick by remember { mutableLongStateOf(0L) }

    fun syncAngles(p: NeonGlyphsParams) {
        val t = sim.clock
        sim.angleTilt = p.tilt + p.sway * 4f * sin(t * 0.17f + 1.1f) + sim.leanY
        sim.angleTurn = p.turn + p.sway * 9f * sin(t * 0.11f) + sim.leanX
    }

    fun project(px: Float, py: Float, p: NeonGlyphsParams): Pair<Float, Float>? {
        val w = sim.width.coerceAtLeast(1f)
        val h = sim.height.coerceAtLeast(1f)
        val focal = (1.0 / tan((p.perspective * PI) / 180.0 / 2.0)).toFloat()
        val (u, v, n) = planeBasis(sim.angleTilt, sim.angleTurn, p.rotation)
        val dx = (px - w / 2f) / h
        val dy = (h / 2f - py) / h
        val dz = -focal
        val dn = dx * n.x + dy * n.y + dz * n.z
        if (dn > -1e-5f) return null
        val t = (-focal * n.z) / dn
        val qx = dx * t
        val qy = dy * t
        val qz = dz * t + focal
        val cell = (p.cellSizePx / h).coerceAtLeast(1e-4f)
        return ((qx * u.x + qy * u.y + qz * u.z) / cell) to ((qx * v.x + qy * v.y + qz * v.z) / cell)
    }

    LaunchedEffect(paused) {
        var lastNanos = 0L
        while (true) {
            withFrameNanos { nanos ->
                val p = latest.value
                val dt = if (lastNanos == 0L) 0f else ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                lastNanos = nanos
                sim.lastDt = dt

                if (!p.paused) {
                    sim.clock += dt
                    sim.intro += dt
                    sim.time += dt * p.speed
                    sim.glyphTime += dt * p.scramble
                    sim.clicks.removeAll { sim.clock - it.start >= NG_CLICK_SECONDS }
                } else if (sim.intro < NG_INTRO_SECONDS) {
                    sim.intro = NG_INTRO_SECONDS
                }

                // External touch observed in Initial pass by the host screen:
                // tap anywhere (incl. connect button) brightens glyphs here.
                if (p.externalTouchDown && p.externalTouchX >= 0f && sim.width > 1f) {
                    sim.pointerX = p.externalTouchX * sim.width
                    sim.pointerY = p.externalTouchY * sim.height
                    sim.pointerInside = true
                } else if (p.externalTouchX >= 0f && !p.externalTouchDown) {
                    sim.pointerInside = false
                }
                val leaning = p.touchInteraction && sim.pointerInside
                val w = sim.width.coerceAtLeast(1f)
                val h = sim.height.coerceAtLeast(1f)
                val leanX = if (leaning) ((sim.pointerX / w) * 2f - 1f) * 5f else 0f
                val leanY = if (leaning) ((sim.pointerY / h) * 2f - 1f) * 3f else 0f
                if (dt > 0f) {
                    sim.leanVx += (40f * (leanX - sim.leanX) - 12f * sim.leanVx) * dt
                    sim.leanVy += (40f * (leanY - sim.leanY) - 12f * sim.leanVy) * dt
                    sim.leanX += sim.leanVx * dt
                    sim.leanY += sim.leanVy * dt
                }
                syncAngles(p)

                val target = if (leaning) project(sim.pointerX, sim.pointerY, p) else null
                if (target != null) {
                    if (!sim.hoverPlaced) {
                        sim.hoverX = target.first
                        sim.hoverY = target.second
                        sim.hoverVx = 0f
                        sim.hoverVy = 0f
                        sim.hoverPlaced = true
                    }
                    if (dt > 0f) {
                        sim.hoverVx += (90f * (target.first - sim.hoverX) - 18f * sim.hoverVx) * dt
                        sim.hoverVy += (90f * (target.second - sim.hoverY) - 18f * sim.hoverVy) * dt
                        sim.hoverX += sim.hoverVx * dt
                        sim.hoverY += sim.hoverVy * dt
                    }
                }
                val goal = if (target != null) 1f else 0f
                val tau = if (goal > sim.hoverPresence) 0.25f else 0.6f
                sim.hoverPresence += (goal - sim.hoverPresence) * (1f - exp(-dt / tau))
                if (target == null && sim.hoverPresence < 0.001f) sim.hoverPlaced = false

                frameTick = nanos
            }
            if (paused) break
        }
    }

    // External tap burst (connect button tap bursts background too).
    LaunchedEffect(externalPulseKey) {
        if (externalPulseKey > 0 && burstOnClick && !paused && sim.width > 1f) {
            val p = latest.value
            if (p.externalTouchX >= 0f) {
                syncAngles(p)
                project(p.externalTouchX * sim.width, p.externalTouchY * sim.height, p)?.let { (cx, cy) ->
                    sim.clicks.add(NeonClick(cx, cy, sim.clock))
                    while (sim.clicks.size > NG_MAX_CLICKS) sim.clicks.removeAt(0)
                }
            }
        }
    }

    Canvas(
        modifier = modifier.pointerInput(touchInteraction, burstOnClick, paused) {
            if (!touchInteraction) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                sim.width = size.width.toFloat().coerceAtLeast(1f)
                sim.height = size.height.toFloat().coerceAtLeast(1f)
                sim.pointerX = down.position.x
                sim.pointerY = down.position.y
                sim.pointerInside = true

                val p = latest.value
                if (p.burstOnClick && !p.paused) {
                    syncAngles(p)
                    project(down.position.x, down.position.y, p)?.let { (cx, cy) ->
                        sim.clicks.add(NeonClick(cx, cy, sim.clock))
                        while (sim.clicks.size > NG_MAX_CLICKS) sim.clicks.removeAt(0)
                    }
                }

                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    if (!change.pressed) break
                    sim.pointerX = change.position.x
                    sim.pointerY = change.position.y
                    sim.pointerInside = change.position.x in 0f..sim.width && change.position.y in 0f..sim.height
                }
                sim.pointerInside = false
            }
        },
    ) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        val p = latest.value
        val w = size.width.roundToInt().coerceAtLeast(1)
        val h = size.height.roundToInt().coerceAtLeast(1)
        sim.width = size.width.coerceAtLeast(1f)
        sim.height = size.height.coerceAtLeast(1f)

        val longest = max(w, h)
        val renderScale = if (longest > NG_MAX_RENDER_DIM) NG_MAX_RENDER_DIM.toFloat() / longest else 1f
        val rw = (w * renderScale).roundToInt().coerceAtLeast(1)
        val rh = (h * renderScale).roundToInt().coerceAtLeast(1)

        pipeline.ensureSize(rw, rh, pxDensity)
        val compositeShader = pipeline.renderFrame(rw, rh, atlas, p, sim)

        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            if (compositeShader != null) {
                val paint = pipeline.compositePaint
                paint.shader = compositeShader
                nativeCanvas.save()
                if (rw != w || rh != h) {
                    nativeCanvas.scale(w.toFloat() / rw, h.toFloat() / rh)
                }
                nativeCanvas.drawRect(0f, 0f, rw.toFloat(), rh.toFloat(), paint)
                nativeCanvas.restore()
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class NeonGlyphsPipeline {
    private val sceneShader = RuntimeShader(NEON_GLYPHS_SCENE_AGSL)
    private val accumShader = RuntimeShader(NEON_GLYPHS_ACCUM_AGSL)
    private val compositeShader = RuntimeShader(NEON_GLYPHS_COMPOSITE_AGSL)

    private val srcPaint = Paint().apply { blendMode = BlendMode.SRC }
    private val scalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val addPaint = Paint().apply { blendMode = BlendMode.PLUS }
    val compositePaint = Paint()

    private var sceneTarget: OffscreenTarget? = null
    private var bloomTarget: OffscreenTarget? = null
    private var trailA: OffscreenTarget? = null
    private var trailB: OffscreenTarget? = null

    private val bloomTightNode = RenderNode("ng_bloom_tight")
    private val bloomMidNode = RenderNode("ng_bloom_mid")
    private val bloomWideNode = RenderNode("ng_bloom_wide")

    private var flip = 0
    private var fresh = true
    private var width = 0
    private var height = 0
    private var sceneW = 0
    private var sceneH = 0
    private var bloomW = 0
    private var bloomH = 0

    fun ensureSize(w: Int, h: Int, density: Float) {
        if (w == width && h == height && sceneTarget != null) return
        close()
        width = w
        height = h
        val quality = min(1f, 1.5f / max(density, 1f))
        sceneW = (w * quality).roundToInt().coerceAtLeast(1)
        sceneH = (h * quality).roundToInt().coerceAtLeast(1)
        bloomW = (sceneW / 2f).roundToInt().coerceAtLeast(1)
        bloomH = (sceneH / 2f).roundToInt().coerceAtLeast(1)

        sceneTarget = OffscreenTarget(sceneW, sceneH, "ng_scene")
        bloomTarget = OffscreenTarget(bloomW, bloomH, "ng_bloom")
        trailA = OffscreenTarget(w, h, "ng_trail_a")
        trailB = OffscreenTarget(w, h, "ng_trail_b")

        bloomTightNode.setPosition(0, 0, bloomW, bloomH)
        bloomMidNode.setPosition(0, 0, bloomW, bloomH)
        bloomWideNode.setPosition(0, 0, bloomW, bloomH)
        bloomTightNode.setRenderEffect(RenderEffect.createBlurEffect(3.5f, 3.5f, Shader.TileMode.CLAMP))
        bloomMidNode.setRenderEffect(RenderEffect.createBlurEffect(12f, 12f, Shader.TileMode.CLAMP))
        bloomWideNode.setRenderEffect(RenderEffect.createBlurEffect(34f, 34f, Shader.TileMode.CLAMP))

        flip = 0
        fresh = true
    }

    fun renderFrame(
        w: Int,
        h: Int,
        atlas: NeonGlyphAtlas,
        p: NeonGlyphsParams,
        sim: NeonGlyphsSimState,
    ): RuntimeShader? {
        val scene = sceneTarget ?: return null
        val bloom = bloomTarget ?: return null
        val read = (if (flip == 0) trailA else trailB) ?: return null
        val write = (if (flip == 0) trailB else trailA) ?: return null

        // 1. Render SCENE_AGSL into offscreen HardwareBuffer
        val (u, v, n) = planeBasis(sim.angleTilt, sim.angleTurn, p.rotation)
        val focal = (1.0 / tan((p.perspective * PI) / 180.0 / 2.0)).toFloat()
        val cellNorm = (p.cellSizePx / sim.height.coerceAtLeast(1f)).coerceAtLeast(1e-4f)

        sceneShader.setInputShader("uAtlas", atlas.mip2Shader)
        sceneShader.setInputShader("uAtlasFar", atlas.mip4Shader)
        sceneShader.setFloatUniform("uRes", sceneW.toFloat(), sceneH.toFloat())
        sceneShader.setFloatUniform("uAtlasCols", atlas.columns.toFloat())
        sceneShader.setFloatUniform("uCount", atlas.count.toFloat())
        sceneShader.setFloatUniform("uCell", cellNorm)
        sceneShader.setFloatUniform("uBasisU", u.x, u.y, u.z)
        sceneShader.setFloatUniform("uBasisV", v.x, v.y, v.z)
        sceneShader.setFloatUniform("uBasisN", n.x, n.y, n.z)
        sceneShader.setFloatUniform("uFocal", focal)
        sceneShader.setFloatUniform("uDepth", p.depth.toFloat())
        sceneShader.setFloatUniform("uTime", sim.time)
        sceneShader.setFloatUniform("uGlyphTime", sim.glyphTime)
        sceneShader.setFloatUniform("uDensity", p.density)
        sceneShader.setFloatUniform("uFlicker", p.flicker * 0.07f)
        sceneShader.setFloatUniform("uBrightness", p.brightness)
        sceneShader.setFloatUniform("uSeed", (p.variation % 1000f) * 13.37f)

        val pal = p.palette
        for (i in 0 until NG_MAX_COLORS) {
            val c = pal.getOrElse(i) { Color.Black }
            sceneShader.setFloatUniform("uColor$i", c.red, c.green, c.blue)
        }
        sceneShader.setFloatUniform("uColorCount", pal.size.coerceIn(1, NG_MAX_COLORS).toFloat())
        sceneShader.setFloatUniform("uHover", sim.hoverX, sim.hoverY, 5.5f, sim.hoverPresence)

        for (i in 0 until NG_MAX_CLICKS) {
            val click = sim.clicks.getOrNull(i)
            if (click != null) {
                sceneShader.setFloatUniform("uClick$i", click.x, click.y, sim.clock - click.start, 1f)
            } else {
                sceneShader.setFloatUniform("uClick$i", 0f, 0f, 0f, 0f)
            }
        }
        sceneShader.setFloatUniform("uIntro", sim.intro)

        val sceneBitmap = scene.render { c ->
            srcPaint.shader = sceneShader
            c.drawRect(0f, 0f, sceneW.toFloat(), sceneH.toFloat(), srcPaint)
        } ?: return null

        // 2. Render multi-scale GPU Gaussian bloom onto single half-res target (additive)
        val bloomBitmap = bloom.render { c ->
            c.drawColor(AndroidColor.BLACK, BlendMode.SRC)
            recordScaledBitmap(bloomTightNode, sceneBitmap, bloomW, bloomH, 1.0f)
            recordScaledBitmap(bloomMidNode, sceneBitmap, bloomW, bloomH, 0.72f)
            recordScaledBitmap(bloomWideNode, sceneBitmap, bloomW, bloomH, 0.50f)
            c.drawRenderNode(bloomTightNode)
            c.saveLayer(0f, 0f, bloomW.toFloat(), bloomH.toFloat(), addPaint)
            c.drawRenderNode(bloomMidNode)
            c.restore()
            c.saveLayer(0f, 0f, bloomW.toFloat(), bloomH.toFloat(), addPaint)
            c.drawRenderNode(bloomWideNode)
            c.restore()
        } ?: return null

        // 3. Temporal trails ping-pong (ACCUM_AGSL)
        val sceneShaderIn = BitmapShader(sceneBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
        val bloomShaderIn = BitmapShader(bloomBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
        val prevBitmap = read.currentBitmap
        val prevShaderIn = if (prevBitmap != null && !fresh) {
            BitmapShader(prevBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
        } else {
            sceneShaderIn
        }

        val tau = p.trails * 0.15f
        val blend = if (fresh || tau <= 0.001f) {
            1f
        } else {
            1f - exp(-max(sim.lastDt, 1f / 240f) / tau)
        }

        accumShader.setInputShader("uScene", sceneShaderIn)
        accumShader.setInputShader("uBloom", bloomShaderIn)
        accumShader.setInputShader("uPrev", prevShaderIn)
        accumShader.setFloatUniform("uSceneScale", sceneW.toFloat() / w, sceneH.toFloat() / h)
        accumShader.setFloatUniform("uBloomScale", bloomW.toFloat() / w, bloomH.toFloat() / h)
        accumShader.setFloatUniform("uGlow", p.glow * if (p.lightMode) 0.25f else 1.8f)
        accumShader.setFloatUniform("uBlend", blend)

        val accumBitmap = write.render { c ->
            srcPaint.shader = accumShader
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), srcPaint)
        } ?: return null

        flip = 1 - flip
        fresh = false

        // 4. Composite (COMPOSITE_AGSL)
        val accumShaderIn = BitmapShader(accumBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
        compositeShader.setInputShader("uScene", accumShaderIn)
        compositeShader.setFloatUniform("uRes", w.toFloat(), h.toFloat())
        compositeShader.setFloatUniform("uFade", p.fade)
        compositeShader.setFloatUniform("uAberration", p.aberration)
        compositeShader.setFloatUniform("uLightMode", if (p.lightMode) 1f else 0f)
        compositeShader.setFloatUniform("uOpacity", p.opacity)
        return compositeShader
    }

    private fun recordScaledBitmap(node: RenderNode, bitmap: Bitmap, dstW: Int, dstH: Int, alpha: Float) {
        val rc = node.beginRecording(dstW, dstH)
        try {
            rc.drawColor(AndroidColor.BLACK, BlendMode.SRC)
            scalePaint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
            rc.save()
            rc.scale(dstW.toFloat() / bitmap.width.coerceAtLeast(1), dstH.toFloat() / bitmap.height.coerceAtLeast(1))
            rc.drawBitmap(bitmap, 0f, 0f, scalePaint)
            rc.restore()
        } finally {
            node.endRecording()
        }
    }

    fun close() {
        sceneTarget?.close()
        bloomTarget?.close()
        trailA?.close()
        trailB?.close()
        sceneTarget = null
        bloomTarget = null
        trailA = null
        trailB = null
        width = 0
        height = 0
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class OffscreenTarget(
    private val width: Int,
    private val height: Int,
    name: String,
) {
    private val reader = ImageReader.newInstance(
        width,
        height,
        PixelFormat.RGBA_8888,
        2,
        HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
    )
    private val node = RenderNode(name).apply { setPosition(0, 0, width, height) }
    private val renderer = HardwareRenderer().apply {
        setContentRoot(node)
        setSurface(reader.surface)
    }
    private var lastImage: Image? = null
    var currentBitmap: Bitmap? = null
        private set

    fun render(draw: (AndroidCanvas) -> Unit): Bitmap? {
        val rc = node.beginRecording(width, height)
        try {
            draw(rc)
        } finally {
            node.endRecording()
        }
        renderer.createRenderRequest()
            .setWaitForPresent(true)
            .syncAndDraw()

        val next = reader.acquireLatestImage() ?: return currentBitmap
        val hb = next.hardwareBuffer ?: run {
            next.close()
            return currentBitmap
        }
        val wrapped = Bitmap.wrapHardwareBuffer(hb, ColorSpace.get(ColorSpace.Named.SRGB))
        hb.close()
        lastImage?.close()
        lastImage = next
        currentBitmap = wrapped
        return wrapped
    }

    fun close() {
        lastImage?.close()
        lastImage = null
        currentBitmap = null
        renderer.destroy()
        reader.close()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class NeonGlyphAtlas(
    private val mip2Bitmap: Bitmap,
    private val mip4Bitmap: Bitmap,
    val count: Int,
    val columns: Int,
) {
    val mip2Shader: BitmapShader = BitmapShader(mip2Bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }
    val mip4Shader: BitmapShader = BitmapShader(mip4Bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
    }

    fun recycle() {
        if (!mip2Bitmap.isRecycled) mip2Bitmap.recycle()
        if (!mip4Bitmap.isRecycled) mip4Bitmap.recycle()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildNeonGlyphAtlas(characters: String, typeface: Typeface): NeonGlyphAtlas {
    val list = buildList {
        val seen = HashSet<Int>()
        var i = 0
        while (i < characters.length) {
            val cp = characters.codePointAt(i)
            i += Character.charCount(cp)
            if (!Character.isWhitespace(cp) && seen.add(cp)) {
                add(String(Character.toChars(cp)))
            }
        }
        if (isEmpty()) add("#")
    }
    val columns = min(NG_ATLAS_COLUMNS, list.size)
    val rows = ceil(list.size.toFloat() / columns).toInt().coerceAtLeast(1)

    val src = Bitmap.createBitmap(NG_ATLAS_CELL_SRC * columns, NG_ATLAS_CELL_SRC * rows, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(src)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = (NG_ATLAS_CELL_SRC * 0.74f)
        textAlign = Paint.Align.CENTER
        this.typeface = Typeface.create(typeface, Typeface.NORMAL)
    }
    val fm = paint.fontMetrics
    val baselineOffset = -(fm.ascent + fm.descent) * 0.5f + 2f

    list.forEachIndexed { index, glyph ->
        val col = index % columns
        val row = index / columns
        val cx = col * NG_ATLAS_CELL_SRC + NG_ATLAS_CELL_SRC * 0.5f
        val cy = row * NG_ATLAS_CELL_SRC + NG_ATLAS_CELL_SRC * 0.5f + baselineOffset
        canvas.drawText(glyph, cx, cy, paint)
    }

    val mip2 = Bitmap.createScaledBitmap(src, NG_ATLAS_CELL_MIP2 * columns, NG_ATLAS_CELL_MIP2 * rows, true)
    val mip4 = Bitmap.createScaledBitmap(mip2, NG_ATLAS_CELL_MIP4 * columns, NG_ATLAS_CELL_MIP4 * rows, true)
    src.recycle()

    return NeonGlyphAtlas(
        mip2Bitmap = mip2,
        mip4Bitmap = mip4,
        count = list.size,
        columns = columns,
    )
}

private data class Vec3(val x: Float, val y: Float, val z: Float)

private fun planeBasis(tilt: Float, turn: Float, rotation: Float): Triple<Vec3, Vec3, Vec3> {
    val a = (tilt * PI / 180.0).toFloat()
    val b = (turn * PI / 180.0).toFloat()
    val c = (rotation * PI / 180.0).toFloat()
    val cc = cos(c); val sc = sin(c)
    val ca = cos(a); val sa = sin(a)
    val cb = cos(b); val sb = sin(b)

    fun apply(vx: Float, vy: Float, vz: Float): Vec3 {
        val rx = vx * cc - vy * sc
        val ry = vx * sc + vy * cc
        val rz = vz
        val px = rx
        val py = ry * ca + rz * sa
        val pz = -ry * sa + rz * ca
        return Vec3(px * cb + pz * sb, py, -px * sb + pz * cb)
    }
    return Triple(apply(1f, 0f, 0f), apply(0f, 1f, 0f), apply(0f, 0f, 1f))
}

private data class NeonClick(val x: Float, val y: Float, val start: Float)

private class NeonGlyphsSimState(runIntro: Boolean) {
    var time = 0f
    var glyphTime = 0f
    var clock = 0f
    var intro = if (runIntro) 0f else NG_INTRO_SECONDS
    var lastDt = 1f / 60f
    var width = 1f
    var height = 1f
    var pointerX = 0f
    var pointerY = 0f
    var pointerInside = false
    var hoverX = 0f
    var hoverY = 0f
    var hoverVx = 0f
    var hoverVy = 0f
    var hoverPresence = 0f
    var hoverPlaced = false
    var leanX = 0f
    var leanY = 0f
    var leanVx = 0f
    var leanVy = 0f
    var angleTilt = 0f
    var angleTurn = 0f
    val clicks = ArrayList<NeonClick>(NG_MAX_CLICKS)
}

private data class NeonGlyphsParams(
    val cellSizePx: Float,
    val depth: Int,
    val tilt: Float,
    val turn: Float,
    val rotation: Float,
    val perspective: Float,
    val sway: Float,
    val speed: Float,
    val density: Float,
    val trails: Float,
    val glow: Float,
    val flicker: Float,
    val scramble: Float,
    val brightness: Float,
    val fade: Float,
    val aberration: Float,
    val variation: Float,
    val opacity: Float,
    val lightMode: Boolean,
    val touchInteraction: Boolean,
    val burstOnClick: Boolean,
    val paused: Boolean,
    val palette: List<Color>,
    val externalTouchX: Float = -1f,
    val externalTouchY: Float = -1f,
    val externalTouchDown: Boolean = false,
)
