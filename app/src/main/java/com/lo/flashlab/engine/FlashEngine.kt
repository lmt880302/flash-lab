package com.lo.flashlab.engine

import kotlin.math.*

/** Adjustments, all -100..100 except flashIntensity/filterStrength 0..100. */
data class Adjustments(
    val exposure: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f,
    val temperature: Float = 0f, val highlights: Float = 0f, val shadows: Float = 0f,
    val sharpness: Float = 0f, val grain: Float = 0f, val vignette: Float = 0f,
    val flashIntensity: Float = 70f, val filterStrength: Float = 100f
)

enum class FlashFilter(
    val displayName: String, val flashPower: Float, val falloff: Float,
    val backgroundDarken: Float, val contrastCurve: Float, val saturationMul: Float,
    val temperatureShift: Float, val highlightKnee: Float, val highlightSpill: Float,
    val grainAmount: Float, val sharpenAmount: Float, val skinWarmth: Float,
    val shadowLift: Float, val vignetteAmount: Float
) {
    RICOH("RICOH FLASH", 1.15f, 0.85f, 0.34f, 0.34f, 0.96f, -14f, 0.72f, 0.10f, 0.012f, 0.35f, -0.04f, -0.03f, 0.18f),
    FUJIFILM("FUJIFILM FLASH", 0.92f, 0.62f, 0.20f, 0.16f, 1.14f, 16f, 0.78f, 0.16f, 0.018f, 0.18f, 0.12f, 0.05f, 0.10f),
    CCD("CCD CLASSIC", 1.02f, 0.70f, 0.26f, 0.24f, 1.28f, 4f, 0.76f, 0.18f, 0.030f, 0.55f, 0.03f, 0.02f, 0.12f),
    Y2K("Y2K FLASH", 1.35f, 1.0f, 0.42f, 0.44f, 1.10f, -6f, 0.62f, 0.42f, 0.065f, 0.40f, -0.02f, -0.05f, 0.28f),
    SOFT("SOFT FLASH", 0.62f, 0.45f, 0.14f, 0.08f, 1.02f, 8f, 0.84f, 0.05f, 0.008f, 0.12f, 0.08f, 0.08f, 0.06f),
    NIGHT("NIGHT FLASH", 1.25f, 1.15f, 0.52f, 0.30f, 1.04f, -10f, 0.70f, 0.14f, 0.025f, 0.28f, 0.0f, -0.08f, 0.34f);
    companion object { fun byName(n: String) = entries.firstOrNull { it.name == n } ?: RICOH }
}

/**
 * Real flash simulation on ARGB pixels (pure Kotlin, unit-testable).
 * Model: estimate a subject mask from center weighting + local luminance
 * segmentation against a blurred background estimate, then add flash light
 * with inverse-square-like radial falloff, luminance-dependent gain (dark
 * foreground receives more), background darkening, soft highlight rolloff,
 * per-camera color curve / saturation / temperature, grain, vignette and
 * unsharp masking. This is not a global exposure lift or color overlay.
 */
object FlashEngine {

    fun luminance(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

    /** Soft-knee highlight compression: identity below knee, rolls off to 1. */
    fun highlightRolloff(x: Float, knee: Float, spill: Float): Float {
        if (x <= knee) return x
        val t = (x - knee) / (1f - knee).coerceAtLeast(0.01f)
        val compressed = knee + (1f - knee) * (1f - exp(-t * (1.6f - spill)))
        return compressed.coerceAtMost(1f + spill * 0.15f).coerceAtMost(1f)
    }

    /** Flash gain: stronger on dark foreground, weaker where already bright. */
    fun flashGain(lum: Float, mask: Float, power: Float, intensity: Float): Float {
        val headroom = (1f - lum).pow(1.35f)
        return power * intensity * mask * headroom
    }

    /** Radial distance falloff of an on-camera flash. */
    fun falloffAt(nx: Float, ny: Float, falloff: Float): Float {
        val d2 = ((nx - 0.5f) * 2f).pow(2) + ((ny - 0.5f) * 2f).pow(2)
        return (1f / (1f + falloff * d2 * 1.6f)).coerceIn(0.08f, 1f)
    }

    fun sCurve(x: Float, amount: Float): Float {
        val s = x * x * (3f - 2f * x)
        return (x + (s - x) * amount).coerceIn(0f, 1f)
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(src.size); val out = FloatArray(src.size)
        for (y in 0 until h) {
            var acc = 0f
            for (x in 0 until w) {
                val add = min(w - 1, x + radius); val sub = x - radius - 1
                if (x == 0) { acc = 0f; for (i in 0..add) acc += src[y * w + i] }
                else { acc += src[y * w + add]; if (sub >= 0) acc -= src[y * w + sub] }
                tmp[y * w + x] = acc / (min(w - 1, x + radius) - max(0, x - radius) + 1)
            }
        }
        for (x in 0 until w) {
            var acc = 0f
            for (y in 0 until h) {
                val add = min(h - 1, y + radius); val sub = y - radius - 1
                if (y == 0) { acc = 0f; for (i in 0..add) acc += tmp[i * w + x] }
                else { acc += tmp[add * w + x]; if (sub >= 0) acc -= tmp[sub * w + x] }
                out[y * w + x] = acc / (min(h - 1, y + radius) - max(0, y - radius) + 1)
            }
        }
        return out
    }

    fun process(pixels: IntArray, w: Int, h: Int, filter: FlashFilter, adj: Adjustments): IntArray {
        require(pixels.size == w * h)
        val n = pixels.size
        val lum = FloatArray(n)
        for (i in 0 until n) {
            val p = pixels[i]
            lum[i] = luminance(((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f)
        }
        val radius = max(2, min(w, h) / 24)
        val bgLum = boxBlur(lum, w, h, radius)          // background estimate
        val sharpBlur = boxBlur(lum, w, h, 1)           // for unsharp mask
        val sorted = lum.copyOf().also { it.sort() }
        val median = sorted[n / 2]
        val intensity = adj.flashIntensity / 100f
        val strength = (adj.filterStrength / 100f).coerceIn(0f, 1f)
        val out = IntArray(n)
        for (y in 0 until h) {
            val ny = if (h > 1) y.toFloat() / (h - 1) else 0.5f
            for (x in 0 until w) {
                val i = y * w + x
                val nx = if (w > 1) x.toFloat() / (w - 1) else 0.5f
                val p = pixels[i]
                var r = ((p shr 16) and 255) / 255f
                var g = ((p shr 8) and 255) / 255f
                var b = (p and 255) / 255f
                val origR = r; val origG = g; val origB = b
                val l = lum[i]

                // --- subject mask: center weight + local segmentation ---
                val centerW = exp(-(((nx - 0.5f).pow(2) + (ny - 0.46f).pow(2)) / 0.16f))
                val localDiff = (l - bgLum[i]) // foreground brighter/darker than surroundings
                val seg = (0.55f + localDiff * 2.2f + (median - bgLum[i]) * 0.6f).coerceIn(0.05f, 1f)
                val mask = (centerW * 0.72f + seg * 0.38f).coerceIn(0f, 1f) *
                        falloffAt(nx, ny, filter.falloff)

                // --- flash light addition (slightly cool white, skin-aware) ---
                val gain = flashGain(l, mask, filter.flashPower, intensity)
                val skin = skinLikelihood(r, g, b)
                r += gain * (0.98f + filter.skinWarmth * skin)
                g += gain * (0.99f + filter.skinWarmth * 0.4f * skin)
                b += gain * (1.04f - filter.skinWarmth * skin)

                // --- background darkening relative to subject ---
                val bgMul = 1f - filter.backgroundDarken * (1f - mask) * (0.35f + 0.65f * intensity)
                r *= bgMul; g *= bgMul; b *= bgMul

                // --- shadow lift / crush per camera ---
                val lift = filter.shadowLift * (1f - l).pow(2)
                r += lift; g += lift; b += lift

                // --- highlight rolloff per channel ---
                r = highlightRolloff(r, filter.highlightKnee, filter.highlightSpill)
                g = highlightRolloff(g, filter.highlightKnee, filter.highlightSpill)
                b = highlightRolloff(b, filter.highlightKnee, filter.highlightSpill)

                // --- camera color curve + saturation + temperature ---
                r = sCurve(r.coerceIn(0f, 1f), filter.contrastCurve)
                g = sCurve(g.coerceIn(0f, 1f), filter.contrastCurve)
                b = sCurve(b.coerceIn(0f, 1f), filter.contrastCurve)
                val temp = (filter.temperatureShift + adj.temperature) / 100f
                r *= (1f + temp * 0.16f); b *= (1f - temp * 0.16f)
                val gray = luminance(r, g, b)
                val sat = filter.saturationMul * (1f + adj.saturation / 100f)
                r = gray + (r - gray) * sat; g = gray + (g - gray) * sat; b = gray + (b - gray) * sat

                // --- user adjustments ---
                val expMul = 2f.pow(adj.exposure / 60f)
                r *= expMul; g *= expMul; b *= expMul
                val con = 1f + adj.contrast / 100f
                r = (r - 0.5f) * con + 0.5f; g = (g - 0.5f) * con + 0.5f; b = (b - 0.5f) * con + 0.5f
                val l2 = luminance(r.coerceIn(0f,1f), g.coerceIn(0f,1f), b.coerceIn(0f,1f))
                val hiAdj = adj.highlights / 100f * smoothstep(0.55f, 1f, l2) * 0.35f
                val shAdj = adj.shadows / 100f * (1f - smoothstep(0f, 0.45f, l2)) * 0.35f
                r += hiAdj + shAdj; g += hiAdj + shAdj; b += hiAdj + shAdj

                // --- unsharp mask (filter sharpen + slider) ---
                val sharpAmt = filter.sharpenAmount + adj.sharpness / 100f
                if (sharpAmt != 0f) {
                    val detail = (l - sharpBlur[i]) * sharpAmt
                    r += detail; g += detail; b += detail
                }

                // --- vignette (filter + slider) ---
                val vig = filter.vignetteAmount + adj.vignette / 100f * 0.6f
                if (vig != 0f) {
                    val d2 = ((nx - 0.5f) * 2f).pow(2) + ((ny - 0.5f) * 2f).pow(2)
                    val vm = (1f - vig * smoothstep(0.35f, 1.6f, d2)).coerceIn(0.25f, 1.4f)
                    r *= vm; g *= vm; b *= vm
                }

                // --- grain (deterministic per-pixel hash, luminance-weighted) ---
                val grainAmt = filter.grainAmount + adj.grain / 100f * 0.09f
                if (grainAmt > 0.0005f) {
                    val noise = (hash01(x, y) - 0.5f) * 2f * grainAmt * (0.45f + 0.55f * (1f - l2))
                    r += noise; g += noise; b += noise
                }

                // --- filter strength blend ---
                r = origR + (r - origR) * strength
                g = origG + (g - origG) * strength
                b = origB + (b - origB) * strength

                out[i] = (p and -0x1000000) or
                        (to255(r) shl 16) or (to255(g) shl 8) or to255(b)
            }
        }
        return out
    }

    fun skinLikelihood(r: Float, g: Float, b: Float): Float {
        if (r < 0.25f || r <= g || g <= b) return 0f
        val spread = r - b
        return (spread * 2.4f).coerceIn(0f, 1f) * (1f - abs(r - 0.72f)).coerceIn(0f, 1f)
    }

    fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3f - 2f * t)
    }

    fun hash01(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) and 0xFFFFFF) / 16777215f
    }

    private fun to255(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
}
