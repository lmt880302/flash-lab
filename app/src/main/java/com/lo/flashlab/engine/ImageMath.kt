package com.lo.flashlab.engine

import kotlin.math.*

/** Shared pure-Kotlin image math for the engine. ARGB IntArray, channels 0..1 floats. */

internal fun clamp01(v: Float) = v.coerceIn(0f, 1f)
internal fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

internal fun lumOf(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

internal fun smoothstep(a: Float, b: Float, x: Float): Float {
    val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t)
}

/** Separable box blur via prefix sums; window shrinks at borders (no edge bias). */
internal fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
    if (radius <= 0) return src.copyOf()
    val tmp = FloatArray(src.size); val out = FloatArray(src.size)
    val prefix = DoubleArray(max(w, h) + 1)
    for (y in 0 until h) {
        val row = y * w; prefix[0] = 0.0
        for (x in 0 until w) prefix[x + 1] = prefix[x] + src[row + x]
        for (x in 0 until w) {
            val a = max(0, x - radius); val b = min(w - 1, x + radius)
            tmp[row + x] = ((prefix[b + 1] - prefix[a]) / (b - a + 1)).toFloat()
        }
    }
    for (x in 0 until w) {
        prefix[0] = 0.0
        for (y in 0 until h) prefix[y + 1] = prefix[y] + tmp[y * w + x]
        for (y in 0 until h) {
            val a = max(0, y - radius); val b = min(h - 1, y + radius)
            out[y * w + x] = ((prefix[b + 1] - prefix[a]) / (b - a + 1)).toFloat()
        }
    }
    return out
}

/** Skin likelihood 0..1 from RGB in YCbCr-ish + ordering rules (classical, no ML). */
internal fun skinLikelihood(r: Float, g: Float, b: Float): Float {
    if (r < 0.18f || r <= g || g < b * 0.92f) return 0f
    val cb = 0.5f - 0.1687f * r - 0.3313f * g + 0.5f * b
    val cr = 0.5f + 0.5f * r - 0.4187f * g - 0.0813f * b
    // Skin cluster in Cb/Cr space, soft membership.
    val dCb = (cb - 0.42f) / 0.09f; val dCr = (cr - 0.58f) / 0.09f
    val cluster = exp(-(dCb * dCb + dCr * dCr) * 0.7f)
    val spread = clamp01((r - b) * 2.6f)
    val tone = clamp01(1f - abs(r - 0.72f) * 1.1f)
    // Gates: skin has a clear R-B spread but moderate saturation; this rejects
    // warm gray walls (tiny spread) and saturated food/orange objects.
    val spreadGate = smoothstep(0.04f, 0.16f, r - b)
    val sat = if (r > 0f) (r - b) / r else 0f
    val satGate = 1f - smoothstep(0.55f, 0.80f, sat)
    return clamp01((cluster * 0.75f + spread * tone * 0.45f) * spreadGate * satGate)
}

/** RGB (0..1) -> HSV: h in degrees 0..360, s/v 0..1. Writes into [out] (size>=3). */
internal fun rgbToHsv(r: Float, g: Float, b: Float, out: FloatArray) {
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
    var h = 0f
    if (d > 1e-6f) {
        h = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        if (h < 0f) h += 360f
    }
    out[0] = h; out[1] = if (mx <= 0f) 0f else d / mx; out[2] = mx
}

/** HSV -> RGB (0..1). Writes into [out] (size>=3). */
internal fun hsvToRgb(hDeg: Float, s: Float, v: Float, out: FloatArray) {
    var h = hDeg % 360f; if (h < 0f) h += 360f
    val c = v * s; val x = c * (1f - abs((h / 60f) % 2f - 1f)); val m = v - c
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f); h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x); h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
    }
    out[0] = r + m; out[1] = g + m; out[2] = b + m
}

internal fun hash01(x: Int, y: Int): Float {
    var h = x * 374761393 + y * 668265263
    h = (h xor (h shr 13)) * 1274126177
    return ((h xor (h shr 16)) and 0xFFFFFF) / 16777215f
}

internal fun to255(v: Float) = (clamp01(v) * 255f + 0.5f).toInt()
