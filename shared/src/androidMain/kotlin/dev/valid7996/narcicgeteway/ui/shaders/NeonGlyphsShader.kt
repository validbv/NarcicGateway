package dev.valid7996.narcicgeteway.ui.shaders

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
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
 * Direct single-pass 3D raymarched Neon Glyphs shader for Android 13+ AGSL.
 * Eliminates the fragile HardwareRenderer/ImageReader/HardwareBuffer offscreen
 * pipeline while preserving 3D depth layers, perspective tilt/turn, flow drift,
 * glyph scrambling, flicker, hover lighting, click ripples, soft mip-4 bloom
 * halos, chromatic edge shift, feather vignette, and light-mode ink inversion.
 */
const val NEON_GLYPHS_DIRECT_AGSL = """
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
uniform float uGlow;
uniform float uFade;
uniform float uAberration;
uniform float uLightMode;
uniform float uOpacity;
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

float2 sampleGlyphWithHalo(float id, float2 local, float lod) {
    float2 q = clamp(local, 0.0, 0.999);
    float index = min(floor(id * uCount), uCount - 1.0);
    float column = index - uAtlasCols * floor(index / uAtlasCols);
    float row = floor(index / uAtlasCols);
    float2 cellUv = float2(column + q.x, row + 1.0 - q.y);
    float s2 = uAtlas.eval(cellUv * 16.0).a;
    float s4 = uAtlasFar.eval(cellUv * 4.0).a;
    float core = mix(s2, s4, clamp((lod - 2.0) * 0.5, 0.0, 1.0));
    // Soft bloom halo directly from blurred mip-4 atlas + wide radial falloff.
    float2 haloOffset = (q - 0.5) * 0.35;
    float2 hUv1 = float2(column + clamp(q.x + haloOffset.x, 0.01, 0.99), row + 1.0 - clamp(q.y + haloOffset.y, 0.01, 0.99));
    float2 hUv2 = float2(column + clamp(q.x - haloOffset.x, 0.01, 0.99), row + 1.0 - clamp(q.y - haloOffset.y, 0.01, 0.99));
    float halo = s4 * 0.65 + (uAtlasFar.eval(hUv1 * 4.0).a + uAtlasFar.eval(hUv2 * 4.0).a) * 0.35;
    return float2(core, halo);
}

float clickRing(float4 click, float2 cellXY) {
    if (click.w <= 0.0) return 0.0;
    float reach = length(cellXY + 0.5 - click.xy) - click.z * 16.0;
    float fade = max(1.0 - click.z / 1.6, 0.0);
    return exp(-reach * reach / 5.5) * fade * fade;
}

float featherEdge(float x, float w) {
    if (w <= 0.0) return 1.0;
    float t = clamp(min(x, 1.0 - x) / w, 0.0, 1.0);
    return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
}

half4 main(float2 fragCoord) {
    // Flip Y: Android top-left -> WebGL bottom-left
    float2 frag = float2(fragCoord.x, uRes.y - fragCoord.y);
    float2 uvNorm = fragCoord / max(uRes, float2(1.0));
    float edgeMask = featherEdge(uvNorm.x, uFade * 0.24) * featherEdge(uvNorm.y, uFade * 0.22);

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
        return half4(0.0);
    }
    if (tFar <= tNear) {
        return half4(0.0);
    }

    float stepLen = 0.5 * uCell;
    float count = min(ceil((tFar - tNear) / max(stepLen, 1e-5)), 48.0);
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

    for (int i = 0; i < 48; i++) {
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
            float present = h31(id + uSeed + 13.7) < uDensity ? 1.0 : 0.0;
            float power = present > 0.5
                ? (1.0 + 1.5 * h31(id + uSeed + 9.0)) * smoothstep(0.0, 0.18, phase) * (1.0 - smoothstep(0.74, 1.0, phase))
                : 0.0;
            float3 color = pickColor(h31(id + uSeed + 3.0));
            float rate = 4.0;

            if (uHover.w > 0.001) {
                float2 hv = (cell.xy + 0.5 - uHover.xy) / max(uHover.z, 0.001);
                float w = exp(-dot(hv, hv)) * uHover.w;
                if (present > 0.5) {
                    power *= 1.0 + 1.2 * w;
                    rate += 10.0 * w;
                } else if (w > 0.02 && h31(cell + uSeed + 63.0) < w * 0.28) {
                    present = 1.0;
                    power = 1.45 * w;
                    rate = 12.0;
                }
            }

            float rMax = max(
                max(clickRing(uClick0, cell.xy), clickRing(uClick1, cell.xy)),
                max(clickRing(uClick2, cell.xy), clickRing(uClick3, cell.xy))
            );
            if (rMax >= 0.03) {
                if (present > 0.5) {
                    power *= 1.0 + 2.4 * rMax;
                    color = mix(color, float3(1.0), 0.38 * rMax);
                    rate = max(rate, 16.0);
                } else if (h31(float3(cell.xy, 0.0) + uSeed + 71.0) < rMax * 0.45) {
                    present = 1.0;
                    power = 1.9 * rMax;
                    color = mix(color, float3(1.0), 0.28);
                    rate = 16.0;
                }
            }

            if (present > 0.5 && power > 0.001) {
                float3 bob = 0.09 * sin(
                    uTime * (0.4 + 0.5 * float3(h31(id + 1.1), h31(id + 2.2), h31(id + 3.3))) +
                        6.2831 * float3(h31(id + 4.4), h31(id + 5.5), h31(id + 6.6))
                );
                float3 offset = (Lp - cell - 0.5 - bob) / 0.82;
                float3 world = U * offset.x + V * offset.y + N * offset.z;
                float2 local = float2(dot(world, right), dot(world, up)) + 0.5;
                if (local.x > 0.0 && local.x < 1.0 && local.y > 0.0 && local.y < 1.0) {
                    float pixels = depthScale / max(tt, 1e-4) * 0.82;
                    float lod = clamp(log2(64.0 / max(pixels, 1.0)), 2.0, 6.0);
                    float seedHash = h31(id + uSeed + 11.0);
                    float charId = h31(id * 1.31 + floor(uGlyphTime * rate + seedHash * 9.0) * 17.17 + uSeed);
                    float2 samp = sampleGlyphWithHalo(charId, local, lod);
                    float core = smoothstep(0.20, 0.45, samp.x) * samp.x;
                    float halo = samp.y * uGlow * 0.95;
                    float cover = core + halo;
                    if (cover > 0.001) {
                        float beat = floor(uTime * 3.5 + seedHash * 3.0);
                        if (h31(id * 0.73 + beat * 9.13 + uSeed) > 1.0 - uFlicker) {
                            power *= 4.0;
                            color = mix(color, float3(1.0), 0.35);
                        }
                        color = mix(color, pickColor(fract(seedHash + 0.37 + uTime * 0.05 + Lp.y * 0.012)), 0.25);
                        // Subtle chromatic edge warmth at far periphery.
                        float edgeShift = (1.0 - edgeMask) * uAberration * 0.14;
                        color.r += edgeShift * color.g;
                        color.b += edgeShift * 0.8;
                        float fog = exp(-tt / max(uCell, 1e-5) * 0.0082);
                        accum += color * cover * power * appear * fog * smoothstep(1.2, 3.8, pixels);
                    }
                }
            }
        }
        L += dL;
    }

    float3 c = accum * (0.42 * uBrightness) * edgeMask;
    float peak = max(max(c.r, c.g), c.b);
    if (peak <= 0.0008) {
        return half4(0.0);
    }

    float mapped = peak < 0.78 ? peak : 0.78 + 0.22 * (1.0 - exp(-(peak - 0.78) / 0.22));
    float3 col = c * (mapped / peak);
    col = mix(col, float3(mapped), smoothstep(0.95, 2.5, peak) * 0.45);

    float alpha;
    if (uLightMode > 0.5) {
        float3 hue = c / peak;
        float lum = dot(hue, float3(0.2126, 0.7152, 0.0722));
        hue = clamp(mix(float3(lum), hue, 1.65), 0.0, 1.0);
        lum = dot(hue, float3(0.2126, 0.7152, 0.0722));
        float3 ink = clamp(hue * (0.46 / max(lum, 0.2)), 0.0, 1.0);
        float lift = max(peak - 0.10, 0.0) / 0.90;
        alpha = (1.0 - exp(-2.8 * lift)) * 0.72;
        col = ink * alpha;
    } else {
        alpha = clamp(peak, 0.0, 1.0);
    }
    return half4(col * uOpacity, alpha * uOpacity);
}
"""

/**
 * Jetpack Compose wrapper for React Bits NeonGlyphs using real Android AGSL (`RuntimeShader`, API 33+).
 * Renders an atmospheric navy/cyan backdrop with the direct single-pass 3D raymarched glyph volume
 * and built-in mip-4 neon bloom halos straight onto the Compose Canvas (no HardwareRenderer/ImageReader).
 *
 * Note: [NEON_GLYPHS_SCENE_AGSL], [NEON_GLYPHS_DOWN_AGSL], [NEON_GLYPHS_BLUR_AGSL],
 * [NEON_GLYPHS_UP_AGSL], [NEON_GLYPHS_ACCUM_AGSL], and [NEON_GLYPHS_COMPOSITE_AGSL]
 * remain exported above for reference.
 */
@Composable
fun NeonGlyphsAgsl(
    modifier: Modifier = Modifier,
    colors: List<Color> = DefaultNeonGlyphsColors,
    characters: String = DEFAULT_NEON_GLYPHS_CHARACTERS,
    typeface: Typeface = Typeface.MONOSPACE,
    cellSizeDp: Float = 18f,
    depth: Int = 12,
    tilt: Float = 25f,
    turn: Float = 0f,
    rotation: Float = 0f,
    perspective: Float = 60f,
    sway: Float = 0.5f,
    speed: Float = 0.18f,
    density: Float = 0.22f,
    trails: Float = 0.25f,
    glow: Float = 0.85f,
    flicker: Float = 0.5f,
    scramble: Float = 0.45f,
    brightness: Float = 1.45f,
    fade: Float = 0.45f,
    aberration: Float = 0.45f,
    variation: Float = 0f,
    opacity: Float = 1f,
    intro: Boolean = false,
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

    val backdropBrush = remember(lightMode) {
        if (lightMode) {
            Brush.verticalGradient(
                listOf(Color(0xFFDCEBF8), Color(0xFFC5DFF5), Color(0xFFE6F1FC)),
            )
        } else {
            Brush.verticalGradient(
                listOf(Color(0xFF020814), Color(0xFF051833), Color(0xFF030B18)),
            )
        }
    }

    Box(modifier = modifier.background(backdropBrush)) {
        // Subtle radial icy-blue aura behind the centrepiece so the background feels deep and lit.
        Canvas(Modifier.matchParentSize()) {
            val auraCenter = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.52f)
            val auraRadius = max(size.width, size.height) * 0.62f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = if (lightMode) {
                        listOf(Color(0xFF6FD6F7).copy(alpha = 0.22f), Color.Transparent)
                    } else {
                        listOf(Color(0xFF1B5D92).copy(alpha = 0.30f), Color(0xFF0B2545).copy(alpha = 0.14f), Color.Transparent)
                    },
                    center = auraCenter,
                    radius = auraRadius,
                ),
                radius = auraRadius,
                center = auraCenter,
            )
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
                modifier = Modifier.matchParentSize(),
            )
        }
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
    val shader = remember { runCatching { RuntimeShader(NEON_GLYPHS_DIRECT_AGSL) }.getOrNull() }
    val brush = remember(shader) { shader?.let { androidx.compose.ui.graphics.ShaderBrush(it) } }
    val atlas = remember(characters, typeface) { buildNeonGlyphAtlas(characters, typeface) }
    val sim = remember { NeonGlyphsSimState(intro && !paused) }

    val params = NeonGlyphsParams(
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
    )
    val latest = remember { mutableStateOf(params) }
    latest.value = params

    DisposableEffect(atlas) {
        onDispose { atlas.recycle() }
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
                    sim.intro = min(NG_INTRO_SECONDS, sim.intro + dt)
                    sim.time += dt * p.speed
                    sim.glyphTime += dt * p.scramble
                    sim.clicks.removeAll { sim.clock - it.start >= NG_CLICK_SECONDS }
                } else if (sim.intro < NG_INTRO_SECONDS) {
                    sim.intro = NG_INTRO_SECONDS
                }

                // External touch observed in Initial pass by the host screen:
                // tap anywhere subtly lights up nearby background glyphs.
                if (p.externalTouchDown && p.externalTouchX >= 0f && sim.width > 1f) {
                    sim.pointerX = p.externalTouchX * sim.width
                    sim.pointerY = p.externalTouchY * sim.height
                    sim.pointerInside = true
                } else if (p.externalTouchX >= 0f && !p.externalTouchDown) {
                    sim.pointerInside = false
                }
                val leaning = p.touchInteraction && sim.pointerInside && !p.paused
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

    // External tap burst for background glyphs only (never touches the Orb ring).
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

    if (shader == null || brush == null) {
        return
    }

    Canvas(modifier = modifier) {
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick

        val p = latest.value
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        sim.width = w
        sim.height = h
        syncAngles(p)

        val (u, v, n) = planeBasis(sim.angleTilt, sim.angleTurn, p.rotation)
        val focal = (1.0 / tan((p.perspective * PI) / 180.0 / 2.0)).toFloat()
        val cellNorm = (p.cellSizePx / h).coerceAtLeast(1e-4f)

        shader.setInputShader("uAtlas", atlas.mip2Shader)
        shader.setInputShader("uAtlasFar", atlas.mip4Shader)
        shader.setFloatUniform("uRes", w, h)
        shader.setFloatUniform("uAtlasCols", atlas.columns.toFloat())
        shader.setFloatUniform("uCount", atlas.count.toFloat())
        shader.setFloatUniform("uCell", cellNorm)
        shader.setFloatUniform("uBasisU", u.x, u.y, u.z)
        shader.setFloatUniform("uBasisV", v.x, v.y, v.z)
        shader.setFloatUniform("uBasisN", n.x, n.y, n.z)
        shader.setFloatUniform("uFocal", focal)
        shader.setFloatUniform("uDepth", p.depth.toFloat())
        shader.setFloatUniform("uTime", sim.time)
        shader.setFloatUniform("uGlyphTime", sim.glyphTime)
        shader.setFloatUniform("uDensity", p.density)
        shader.setFloatUniform("uFlicker", p.flicker * 0.07f)
        shader.setFloatUniform("uBrightness", p.brightness)
        shader.setFloatUniform("uGlow", p.glow)
        shader.setFloatUniform("uFade", p.fade)
        shader.setFloatUniform("uAberration", p.aberration)
        shader.setFloatUniform("uLightMode", if (p.lightMode) 1f else 0f)
        shader.setFloatUniform("uOpacity", p.opacity)
        shader.setFloatUniform("uSeed", (p.variation % 1000f) * 13.37f)

        val pal = p.palette
        for (i in 0 until NG_MAX_COLORS) {
            val c = pal.getOrElse(i) { Color.Black }
            shader.setFloatUniform("uColor$i", c.red, c.green, c.blue)
        }
        shader.setFloatUniform("uColorCount", pal.size.coerceIn(1, NG_MAX_COLORS).toFloat())
        shader.setFloatUniform("uHover", sim.hoverX, sim.hoverY, 5.5f, sim.hoverPresence)

        for (i in 0 until NG_MAX_CLICKS) {
            val click = sim.clicks.getOrNull(i)
            if (click != null) {
                shader.setFloatUniform("uClick$i", click.x, click.y, sim.clock - click.start, 1f)
            } else {
                shader.setFloatUniform("uClick$i", 0f, 0f, 0f, 0f)
            }
        }
        shader.setFloatUniform("uIntro", sim.intro)

        drawRect(brush = brush)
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
