package com.lo.flashlab.engine

import kotlin.math.*

/**
 * Classical scene analysis. Masks are w*h, values 0..1.
 * [scene]: "night" | "portrait" | "food" | "landscape" | "indoor" | "bright".
 */
data class Analysis(
    val subjectMask: FloatArray,
    val skinMask: FloatArray,
    val meanLuminance: Float,
    val highlightRatio: Float,
    val shadowRatio: Float,
    val colorTemperatureK: Float,
    val scene: String,
    val suggestedFlashIntensity: Float,
    val width: Int,
    val height: Int
) {
    // FloatArray fields: identity equals/hashCode are misleading, provide content versions.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Analysis) return false
        return width == other.width && height == other.height && scene == other.scene &&
            meanLuminance == other.meanLuminance &&
            subjectMask.contentEquals(other.subjectMask) && skinMask.contentEquals(other.skinMask)
    }
    override fun hashCode(): Int =
        31 * (31 * width + height) + subjectMask.contentHashCode() + skinMask.contentHashCode()
}

object Analyzer {

    fun analyze(pixels: IntArray, w: Int, h: Int): Analysis {
        require(w > 0 && h > 0 && pixels.size >= w * h) { "pixels size ${pixels.size} < $w*$h" }
        val n = w * h
        val lum = FloatArray(n); val skinRaw = FloatArray(n); val sat = FloatArray(n)
        var sumL = 0.0; var sumR = 0.0; var sumG = 0.0; var sumB = 0.0
        var highlights = 0; var shadows = 0
        var warmSat = 0; var blueGreen = 0; var skinCount = 0
        var topLum = 0.0; var bottomLum = 0.0
        var centerSkin = 0.0; var centerCount = 0; var satSum = 0.0
        val hsv = FloatArray(3)
        for (y in 0 until h) {
            val ny = if (h > 1) y.toFloat() / (h - 1) else 0.5f
            for (x in 0 until w) {
                val i = y * w + x; val p = pixels[i]
                val r = ((p shr 16) and 255) / 255f
                val g = ((p shr 8) and 255) / 255f
                val b = (p and 255) / 255f
                val l = lumOf(r, g, b); lum[i] = l
                sumL += l; sumR += r; sumG += g; sumB += b
                if (l > 0.85f) highlights++
                if (l < 0.15f) shadows++
                if (ny < 0.33f) topLum += l else if (ny > 0.66f) bottomLum += l
                rgbToHsv(r, g, b, hsv); sat[i] = hsv[1]; satSum += hsv[1]
                val hue = hsv[0]
                if (hsv[1] > 0.35f && hsv[2] > 0.25f && (hue < 55f || hue > 340f)) warmSat++
                if (hsv[1] > 0.18f && hue in 70f..260f) blueGreen++
                val sk = skinLikelihood(r, g, b); skinRaw[i] = sk
                if (sk > 0.45f) skinCount++
                val nx = if (w > 1) x.toFloat() / (w - 1) else 0.5f
                // Face zone: upper-center (sofas/furniture sit lower).
                if (nx in 0.3f..0.7f && ny in 0.12f..0.58f) { centerSkin += sk; centerCount++ }
            }
        }
        val mean = (sumL / n).toFloat()
        val meanR = (sumR / n).toFloat(); val meanB = (sumB / n).toFloat()
        // Warm illuminant (high R/B) -> low Kelvin, cool -> high Kelvin.
        val rbRatio = (meanR + 0.02f) / (meanB + 0.02f)
        val tempK = (6500f / rbRatio.toDouble().pow(0.85)).toFloat().coerceIn(2400f, 9500f)

        // ---- subject mask: center prior + saliency vs blurred bg + local
        // contrast (gradient) + skin, then smoothed. ----
        val bgRadius = max(2, min(w, h) / 16)
        val bgLum = boxBlur(lum, w, h, bgRadius)
        val sorted = lum.copyOf().also { it.sort() }
        val median = sorted[n / 2]
        val maskRaw = FloatArray(n)
        for (y in 0 until h) {
            val ny = if (h > 1) y.toFloat() / (h - 1) else 0.5f
            for (x in 0 until w) {
                val i = y * w + x
                val nx = if (w > 1) x.toFloat() / (w - 1) else 0.5f
                val centerW = exp(-(((nx - 0.5f).pow(2) + (ny - 0.46f).pow(2)) / 0.14f))
                val saliency = clamp01(abs(lum[i] - bgLum[i]) * 3.2f)
                val gx = abs(lum[y * w + min(w - 1, x + 1)] - lum[y * w + max(0, x - 1)])
                val gy = abs(lum[min(h - 1, y + 1) * w + x] - lum[max(0, y - 1) * w + x])
                val localContrast = clamp01((gx + gy) * 2.4f)
                // Foreground tends to differ from the (usually darker at night /
                // brighter in day) background estimate around the frame edges.
                val fgBias = clamp01(0.5f + (bgLum[i] - median) * 0.9f)
                maskRaw[i] = clamp01(
                    centerW * 0.52f + saliency * 0.24f + localContrast * 0.14f +
                        skinRaw[i] * 0.38f + fgBias * 0.10f - 0.08f
                )
            }
        }
        val smoothR = max(1, min(w, h) / 48)
        val subjectMask = boxBlur(maskRaw, w, h, smoothR)
        for (i in 0 until n) subjectMask[i] = clamp01(subjectMask[i] * 1.12f)
        val skinMask = boxBlur(skinRaw, w, h, smoothR)
        for (i in 0 until n) skinMask[i] = clamp01(skinMask[i])

        // ---- scene heuristic ----
        val skinRatio = skinCount.toFloat() / n
        val centerSkinMean = if (centerCount > 0) (centerSkin / centerCount).toFloat() else 0f
        val warmRatio = warmSat.toFloat() / n
        val blueGreenRatio = blueGreen.toFloat() / n
        val topMean = (topLum / max(1, n / 3)).toFloat()
        val bottomMean = (bottomLum / max(1, n / 3)).toFloat()
        val scene = when {
            mean > 0.68f && highlights.toFloat() / n > 0.12f -> "bright"
            mean < 0.20f -> "night"
            // Saturated warm dishes are skin-colored but far more saturated than skin.
            warmRatio > 0.28f && (satSum / n) > 0.34 && mean in 0.2f..0.72f -> "food"
            skinRatio > 0.04f && centerSkinMean > 0.26f -> "portrait"
            warmRatio > 0.30f && skinRatio < 0.10f && mean in 0.2f..0.72f -> "food"
            blueGreenRatio > 0.28f && topMean > bottomMean + 0.04f && skinRatio < 0.03f -> "landscape"
            mean > 0.62f -> "bright"
            else -> "indoor"
        }

        // ---- suggested flash: less for bright scenes, moderate at night so
        // ambient mood is preserved instead of nuking it with full power. ----
        var suggested = 0.88f - mean * 1.05f
        suggested += when (scene) {
            "bright" -> -0.22f
            "night" -> -0.10f   // preserve ambience
            "portrait" -> 0.04f
            "food" -> -0.04f
            "landscape" -> -0.18f
            else -> 0f
        }
        if (highlights.toFloat() / n > 0.2f) suggested -= 0.12f
        suggested = suggested.coerceIn(0.08f, 0.85f)

        return Analysis(
            subjectMask = subjectMask, skinMask = skinMask,
            meanLuminance = mean,
            highlightRatio = highlights.toFloat() / n,
            shadowRatio = shadows.toFloat() / n,
            colorTemperatureK = tempK, scene = scene,
            suggestedFlashIntensity = suggested, width = w, height = h
        )
    }
}
