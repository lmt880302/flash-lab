package com.lo.flashlab.engine

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure decode-size math (no Android types) so import sizing is unit-testable.
 * The import bug class this guards against: bounds decode returning -1 for
 * some formats (HEIC/WEBP on some devices) and the loader giving up even
 * though the pixels themselves decode fine.
 */
object DecodeMath {

    /** Largest power-of-two sample size keeping the longest side >= [maxDim]. */
    fun sampleSize(width: Int, height: Int, maxDim: Int): Int {
        if (width <= 0 || height <= 0 || maxDim <= 0) return 1
        val longest = max(width, height)
        var sample = 1
        while (longest / (sample * 2) >= maxDim) sample *= 2
        return sample
    }

    /** Exact target size fitting [maxDim] on the longest side, aspect kept. */
    fun targetSize(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val longest = max(width, height)
        if (longest <= maxDim) return width to height
        val scale = maxDim.toFloat() / longest
        return max(1, (width * scale).roundToInt()) to max(1, (height * scale).roundToInt())
    }

    /** True when bounds are usable; false means "decode anyway, scale after". */
    fun boundsUsable(width: Int, height: Int): Boolean = width > 0 && height > 0

    /** File extension for an imported copy, from MIME type. */
    fun extensionForMime(mime: String?): String = when (mime?.lowercase()) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/heic" -> "heic"
        "image/heif" -> "heif"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/bmp" -> "bmp"
        "image/avif" -> "avif"
        else -> "img"
    }
}
