package com.ciallo.hyperbackground.hook.materials.liquid

private const val LENS_GEOMETRY = """
float distanceToEdge(float2 p) {
    float2 halfSize = (box.zw - box.xy) * .5;
    float r = min(p.y < box.y + halfSize.y ? corner.x : corner.y, min(halfSize.x, halfSize.y));
    float2 q = abs(p - (box.xy + halfSize)) - halfSize + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}
float2 edgeNormal(float2 p) {
    return float2(distanceToEdge(p + float2(.5,0)) - distanceToEdge(p - float2(.5,0)),
                  distanceToEdge(p + float2(0,.5)) - distanceToEdge(p - float2(0,.5)));
}
"""

/** Inverse-map a convex bevel and a local press lens against the existing wallpaper.
 * At rest the interior is literally undrawn; no fake glow or background tint in the shader.
 */
private const val LENS_INPUTS = """
uniform shader wallpaper;
uniform float4 box;
uniform float2 corner;
uniform float edge;
uniform float amount;
uniform float concentration;
uniform float maxWarp;
uniform float3 touch;
uniform float reach;
uniform float pressAmount;
""" + LENS_GEOMETRY

private const val LENS_BODY = """
half4 main(float2 p) {
    // Short cards cannot spend their entire height on the bevel.
    float bevelWidth = min(edge, min(box.z-box.x, box.w-box.y) * .45);
    float sd = distanceToEdge(p);
    float depth = max(-sd, 0.0);
    float rim = 1.0 - smoothstep(0.0, bevelWidth, depth);
    float2 off = float2(0.0);
    if (rim > .001 && amount > 0.0) {
        float2 n = edgeNormal(p);
        // A wider optical slope makes nearby pattern lines bend/fold at the lip.
        // The spatially varying displacement (not a painted outline) creates the rim.
        float wide = pow(rim, .68);
        // Regularized circular cross-section. The old wide curve has zero slope
        // at the lip; a circular bevel gains a steep but finite slope there.
        // Blend profiles without changing the maximum displacement or the centre.
        float u = clamp(1.0 - depth / max(bevelWidth, .001), 0.0, 1.0);
        float epsilon = .12;
        float norm = sqrt(1.0 + epsilon*epsilon);
        float focused = (norm - sqrt(max(1.0-u*u,0.0) + epsilon*epsilon)) / (norm-epsilon);
        float bend = mix(wide, focused, concentration);
        float amplitude = min(bevelWidth * 2.65, maxWarp) * amount;
        off -= n * (amplitude * bend);
    }
    if (touch.z > 0.0 && pressAmount > 0.0) {
        float2 v = p - touch.xy;
        float u = length(v) / reach;
        float fall = 1.0 - smoothstep(0.0, 1.0, u);
        // A local concave press: the lens enlarges its centre and smoothly restores outside.
        float2 wave = -v * (fall * 1.45 * touch.z * pressAmount);
        off += wave * min(1.0, maxWarp/max(length(wave), .001));
    }
    // Bound combined edge + touch offset even when strength and range are both at maximum.
    off *= min(1.0, maxWarp/max(length(off), .001));
"""
// The zero-radius variant has exactly the original shader and never evaluates a blur kernel.
internal const val LENS_SHADER = LENS_INPUTS + LENS_BODY + """
    float mixWeight = smoothstep(0.0, .55, length(off));
    if (mixWeight <= .0001) return half4(0);
    return wallpaper.eval(p + off) * half(mixWeight);
}
"""


// Compose over an opaque page needs the exact same source at the optical centre.
internal const val LENS_FULL_BACKDROP_SHADER = LENS_INPUTS + LENS_BODY + """
    return wallpaper.eval(p + off);
}
"""

// Centre + twelve antithetic pairs: a bounded, approximately Gaussian disc in host pixels.
// Sample only the module wallpaper, before the native card path/tint/highlight and host text.
private const val WALLPAPER_BLUR = """
uniform float blurRadius;
half4 softened(float2 p) {
    half4 acc = wallpaper.eval(p);
    float2 d0 = blurRadius * float2(0.159568, 0.000000);
    acc += wallpaper.eval(p + d0) + wallpaper.eval(p - d0);
    float2 d1 = blurRadius * float2(-0.083524, 0.214825);
    acc += wallpaper.eval(p + d1) + wallpaper.eval(p - d1);
    float2 d2 = blurRadius * float2(-0.212958, -0.195087);
    acc += wallpaper.eval(p + d2) + wallpaper.eval(p - d2);
    float2 d3 = blurRadius * float2(0.306567, -0.151260);
    acc += wallpaper.eval(p + d3) + wallpaper.eval(p - d3);
    float2 d4 = blurRadius * float2(0.034333, 0.391212);
    acc += wallpaper.eval(p + d4) + wallpaper.eval(p - d4);
    float2 d5 = blurRadius * float2(-0.425653, -0.123910);
    acc += wallpaper.eval(p + d5) + wallpaper.eval(p - d5);
    float2 d6 = blurRadius * float2(0.301347, -0.393054);
    acc += wallpaper.eval(p + d6) + wallpaper.eval(p - d6);
    float2 d7 = blurRadius * float2(0.285719, 0.470347);
    acc += wallpaper.eval(p + d7) + wallpaper.eval(p - d7);
    float2 d8 = blurRadius * float2(-0.601478, 0.106393);
    acc += wallpaper.eval(p + d8) + wallpaper.eval(p - d8);
    float2 d9 = blurRadius * float2(0.132371, -0.667599);
    acc += wallpaper.eval(p + d9) + wallpaper.eval(p - d9);
    float2 d10 = blurRadius * float2(0.647611, 0.411957);
    acc += wallpaper.eval(p + d10) + wallpaper.eval(p - d10);
    float2 d11 = blurRadius * float2(-0.720746, 0.529299);
    acc += wallpaper.eval(p + d11) + wallpaper.eval(p - d11);
    return acc * half(0.04);
}
"""

internal const val BLURRED_LENS_SHADER = LENS_INPUTS + WALLPAPER_BLUR + LENS_BODY + """
    return softened(p + off);
}
"""

// The chromatic path is compiled separately. A zero-strength or zero-refraction
// card still uses its original program, with no extra uniforms or texture reads.
internal fun lensDispersionEnabled(strength: Int, refraction: Int): Boolean =
    strength.coerceIn(0,100) > 0 && refraction.coerceIn(0,100) > 0

internal fun lensDispersionPixels(strength: Int, density: Float): Float =
    if (density.isFinite() && density > 0f) 8f * density * (strength.coerceIn(0,100) / 100f) else 0f

internal fun liquidLensShaderSource(blurred: Boolean, fullBackdrop: Boolean,
                                    dispersion: Int, refraction: Int): String =
    if (!lensDispersionEnabled(dispersion,refraction)) when {
        blurred -> BLURRED_LENS_SHADER
        fullBackdrop -> LENS_FULL_BACKDROP_SHADER
        else -> LENS_SHADER
    } else when {
        blurred -> BLURRED_DISPERSIVE_LENS_SHADER
        fullBackdrop -> FULL_DISPERSIVE_LENS_SHADER
        else -> DISPERSIVE_LENS_SHADER
    }

private const val DISPERSION_INPUTS = """
uniform float dispersionPx;
uniform float4 dispersionViewport;
"""

private const val SHARP_BACKDROP_SAMPLE = """
half4 sampleBackdrop(float2 p) {
    return wallpaper.eval(p);
}
"""

private const val SOFT_BACKDROP_SAMPLE = """
half4 sampleBackdrop(float2 p) {
    return softened(p);
}
"""

// The green ray retains the principal refraction. Lower-index red bends slightly
// less and blue slightly more at the bevel, fading to the unmodified sample in
// the centre. The same helper is shared by the sharp, full-background and blur
// programs; the selected source sampler owns the existing filter/blur behavior.
private const val DISPERSION_OPTICS = """
float2 boundedRay(float2 v) {
    return v * min(1.0, maxWarp/max(length(v), .001));
}
half4 separatedBackdrop(float2 p, float2 off, float rim) {
    float2 base = p + off;
    // Carry spectral separation into the inner bevel, past the optional bright
    // reflection lip. Preserve the clear optical centre and bound each ray.
    float spread = dispersionPx * amount * smoothstep(.015, .50, rim);
    // Away from the refractive lip, fall back to the exact old source sample.
    // Includes motion-only lens waves, no RGB fringe in the optical centre.
    if (spread <= .001) return sampleBackdrop(base);
    float2 n = edgeNormal(p);
    float normalLength = length(n);
    if (normalLength <= .001) return sampleBackdrop(base);
    float2 chroma = n * (spread / normalLength);
    float2 midpoint = (dispersionViewport.xy + dispersionViewport.zw) * .5;
    float2 inset = min(float2(.5), (dispersionViewport.zw - dispersionViewport.xy) * .5);
    float2 lo = min(midpoint, dispersionViewport.xy + inset);
    float2 hi = max(midpoint, dispersionViewport.zw - inset);
    float2 redAt = clamp(p + boundedRay(off + chroma), lo, hi);
    float2 blueAt = clamp(p + boundedRay(off - chroma), lo, hi);
    half4 greenRay = sampleBackdrop(clamp(base, lo, hi));
    float a = clamp(float(greenRay.a), 0.0, 1.0);
    if (a <= .0001) return greenRay;
    half4 redRay = sampleBackdrop(redAt);
    half4 blueRay = sampleBackdrop(blueAt);
    // Texture evaluation returns premultiplied colours. Assemble straight RGB
    // before restoring the principal ray's alpha, avoiding coloured/black halos
    // where a side ray falls on a transparent wallpaper texel.
    float3 centerRgb = float3(greenRay.rgb) / a;
    float red = redRay.a > .0001 ? float(redRay.r) / float(redRay.a) : centerRgb.r;
    float blue = blueRay.a > .0001 ? float(blueRay.b) / float(blueRay.a) : centerRgb.b;
    float3 straight = clamp(float3(red, centerRgb.g, blue), 0.0, 1.0);
    return half4(half3(straight * a), half(a));
}
"""

internal const val DISPERSIVE_LENS_SHADER = LENS_INPUTS + DISPERSION_INPUTS +
    SHARP_BACKDROP_SAMPLE + DISPERSION_OPTICS + LENS_BODY + """
    float mixWeight = smoothstep(0.0, .55, length(off));
    if (mixWeight <= .0001) return half4(0);
    return separatedBackdrop(p, off, rim) * half(mixWeight);
}
"""

internal const val FULL_DISPERSIVE_LENS_SHADER = LENS_INPUTS + DISPERSION_INPUTS +
    SHARP_BACKDROP_SAMPLE + DISPERSION_OPTICS + LENS_BODY + """
    return separatedBackdrop(p, off, rim);
}
"""

internal const val BLURRED_DISPERSIVE_LENS_SHADER = LENS_INPUTS + WALLPAPER_BLUR +
    DISPERSION_INPUTS + SOFT_BACKDROP_SAMPLE + DISPERSION_OPTICS + LENS_BODY + """
    return separatedBackdrop(p, off, rim);
}
"""

// An opt-in, sub-dp directional reflection at the bevel lip. No white wash on
// the interior; the darker opposing reflection is useful on light wallpapers.
internal const val LENS_HIGHLIGHT = """
uniform float4 box;
uniform float2 corner;
uniform float lipWidth;
uniform float highlightStrength;
""" + LENS_GEOMETRY + """
half4 main(float2 p) {
    float width = min(lipWidth, min(box.z-box.x,box.w-box.y) * .2);
    float depth = max(-distanceToEdge(p),0.0);
    float grazing = 1.0 - smoothstep(0.0,width,depth);
    if (grazing <= .0001) return half4(0);
    float2 normal = edgeNormal(p);
    normal /= max(length(normal),.001);
    float facing = .5 + .5*dot(normal,float2(-.6,-.8));
    float light = pow(clamp(facing,0.0,1.0),2.2) * .52 * grazing;
    float dark = pow(clamp(1.0-facing,0.0,1.0),2.2) * .24 * grazing;
    // Keep premultiplied output valid even at maximum brightness.
    float gain = min(highlightStrength, 1.0 / max(light + dark, .001));
    return half4(half3(half(light * gain)),half((light + dark) * gain));
}
"""
