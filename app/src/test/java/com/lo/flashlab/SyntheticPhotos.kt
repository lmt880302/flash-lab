package com.lo.flashlab

import kotlin.math.*

/** Deterministic synthetic photos (6 scene types) shared by engine tests.
 *  Mirrors tools/synthetic_photos.py which renders the same scenes to PNG. */
object SyntheticPhotos {
    const val W = 96
    const val H = 72

    fun px(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private fun noise(x: Int, y: Int, amp: Int): Int {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h shr 13)) * 1274126177
        return ((h xor (h shr 16)) % (2 * amp + 1)) - amp
    }

    private fun ellipse(nx: Float, ny: Float, cx: Float, cy: Float, rx: Float, ry: Float): Boolean {
        val dx = (nx - cx) / rx; val dy = (ny - cy) / ry
        return dx * dx + dy * dy <= 1f
    }

    private fun build(f: (nx: Float, ny: Float, x: Int, y: Int) -> Int): IntArray =
        IntArray(W * H) { i ->
            val x = i % W; val y = i / W
            f(x.toFloat() / (W - 1), y.toFloat() / (H - 1), x, y)
        }

    fun portrait(): IntArray = build { nx, ny, x, y ->
        val n = noise(x, y, 4)
        when {
            ellipse(nx, ny, 0.5f, 0.42f, 0.16f, 0.24f) -> px(216 + n, 164 + n, 128 + n) // skin face
            ellipse(nx, ny, 0.5f, 0.24f, 0.19f, 0.16f) -> px(52 + n, 38 + n, 30 + n)    // hair
            ny > 0.72f && ellipse(nx, ny, 0.5f, 0.95f, 0.34f, 0.32f) -> px(70 + n, 80 + n, 110 + n) // shirt
            else -> { val v = (58 - ny * 22).toInt(); px(v + n, v + 4 + n, v + 12 + n) } // dim room
        }
    }

    fun food(): IntArray = build { nx, ny, x, y ->
        val n = noise(x, y, 5)
        when {
            ellipse(nx, ny, 0.42f, 0.48f, 0.20f, 0.26f) -> px(228 + n, 120 + n, 42 + n)  // orange dish
            ellipse(nx, ny, 0.60f, 0.40f, 0.14f, 0.18f) -> px(196 + n, 52 + n, 38 + n)   // red dish
            ellipse(nx, ny, 0.52f, 0.62f, 0.13f, 0.15f) -> px(214 + n, 168 + n, 60 + n)  // yellow dish
            ellipse(nx, ny, 0.5f, 0.5f, 0.38f, 0.44f) -> px(238 + n, 232 + n, 220 + n)   // plate
            else -> px(112 + n, 76 + n, 50 + n)                                          // warm table
        }
    }

    fun night(): IntArray = build { nx, ny, x, y ->
        val n = noise(x, y, 3)
        val building = (nx in 0.05f..0.30f && ny > 0.45f) || (nx in 0.62f..0.92f && ny > 0.38f)
        val window = building && (x % 9 in 2..4) && (y % 11 in 3..5)
        when {
            window -> px(240, 200, 120)
            ellipse(nx, ny, 0.82f, 0.16f, 0.05f, 0.07f) -> px(235, 238, 245) // moon
            building -> px(18 + n, 20 + n, 30 + n)
            ny > 0.85f -> px(14 + n, 14 + n, 20 + n)
            else -> { val v = (16 + ny * 14).toInt(); px(v + n, v + 4 + n, v + 16 + n) } // dark sky
        }
    }

    fun landscape(): IntArray = build { nx, ny, x, y ->
        val n = noise(x, y, 4)
        when {
            ellipse(nx, ny, 0.78f, 0.18f, 0.07f, 0.10f) -> px(252, 240, 190) // sun
            ny < 0.52f -> { val t = ny / 0.52f; px((90 + t * 90).toInt() + n, (150 + t * 60).toInt() + n, 225 + n) } // sky
            ny < 0.68f -> px(70 + n, 130 + n, 74 + n)  // far hills
            else -> px(52 + n, 112 + n, 48 + n)        // meadow
        }
    }

    fun indoor(): IntArray = build { nx, ny, x, y ->
        val n = noise(x, y, 4)
        when {
            nx in 0.68f..0.92f && ny in 0.12f..0.55f -> px(225 + n, 232 + n, 238 + n) // window
            ny > 0.78f -> px(96 + n, 74 + n, 56 + n)                                   // floor
            nx in 0.10f..0.45f && ny in 0.55f..0.80f -> px(120 + n, 96 + n, 84 + n)    // sofa
            else -> { val v = (150 - ny * 30).toInt(); px(v + n, v - 8 + n, v - 22 + n) } // warm wall
        }
    }

    fun bright(): IntArray = build { nx, ny, x, y ->
        val n = noise(x, y, 3)
        when {
            ellipse(nx, ny, 0.5f, 0.5f, 0.22f, 0.30f) -> px(242 + n, 226 + n, 210 + n)
            ny > 0.8f -> px(228 + n, 224 + n, 216 + n)
            else -> { val v = (238 - ny * 12).toInt(); px(v + n, v - 2 + n, v - 8 + n) }
        }
    }

    fun all(): Map<String, IntArray> = linkedMapOf(
        "portrait" to portrait(), "food" to food(), "night" to night(),
        "landscape" to landscape(), "indoor" to indoor(), "bright" to bright()
    )
}
