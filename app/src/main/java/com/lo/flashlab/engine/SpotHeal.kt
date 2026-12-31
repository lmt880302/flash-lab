package com.lo.flashlab.engine

import kotlin.math.*

/**
 * Spot healing / inpainting-lite: fills a disc by Laplace diffusion from the
 * surrounding ring (iterative neighbor averaging with fixed boundary), which
 * propagates surrounding color and smooth gradients into the spot. A short
 * feather ring blends the edge. Pixels outside radius+feather are untouched.
 */
object SpotHeal {

    fun heal(pixels: IntArray, w: Int, h: Int, cx: Int, cy: Int, radius: Int): IntArray {
        require(w > 0 && h > 0 && pixels.size >= w * h) { "pixels size ${pixels.size} < $w*$h" }
        val out = pixels.copyOf(w * h)
        if (radius <= 0) return out
        val feather = max(1, radius / 4)
        val outer = radius + feather
        val x0 = max(0, cx - outer); val x1 = min(w - 1, cx + outer)
        val y0 = max(0, cy - outer); val y1 = min(h - 1, cy + outer)
        if (x1 < x0 || y1 < y0) return out
        val bw = x1 - x0 + 1; val bh = y1 - y0 + 1

        // Working float channels over the bounding box.
        val r = FloatArray(bw * bh); val g = FloatArray(bw * bh); val b = FloatArray(bw * bh)
        val inside = BooleanArray(bw * bh)
        var ringR = 0.0; var ringG = 0.0; var ringB = 0.0; var ringCount = 0
        for (y in y0..y1) for (x in x0..x1) {
            val bi = (y - y0) * bw + (x - x0); val p = pixels[y * w + x]
            r[bi] = ((p shr 16) and 255) / 255f; g[bi] = ((p shr 8) and 255) / 255f; b[bi] = (p and 255) / 255f
            val d = sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toDouble())
            inside[bi] = d <= radius
            if (!inside[bi] && d <= outer + 1) {
                ringR += r[bi]; ringG += g[bi]; ringB += b[bi]; ringCount++
            }
        }
        if (ringCount == 0) return out
        // Seed interior with ring mean, then diffuse (Jacobi iterations of the
        // discrete Laplace equation; boundary pixels stay fixed).
        val seedR = (ringR / ringCount).toFloat()
        val seedG = (ringG / ringCount).toFloat()
        val seedB = (ringB / ringCount).toFloat()
        for (i in inside.indices) if (inside[i]) { r[i] = seedR; g[i] = seedG; b[i] = seedB }

        val iterations = (radius * radius * 2).coerceIn(60, 4000)
        val nr = r.copyOf(); val ng = g.copyOf(); val nb = b.copyOf()
        repeat(iterations) {
            var maxDelta = 0f
            for (y in 0 until bh) for (x in 0 until bw) {
                val i = y * bw + x
                if (!inside[i]) continue
                val l = if (x > 0) i - 1 else i; val rt = if (x < bw - 1) i + 1 else i
                val u = if (y > 0) i - bw else i; val dn = if (y < bh - 1) i + bw else i
                nr[i] = (r[l] + r[rt] + r[u] + r[dn]) * 0.25f
                ng[i] = (g[l] + g[rt] + g[u] + g[dn]) * 0.25f
                nb[i] = (b[l] + b[rt] + b[u] + b[dn]) * 0.25f
                val d = abs(nr[i] - r[i]); if (d > maxDelta) maxDelta = d
            }
            System.arraycopy(nr, 0, r, 0, r.size)
            System.arraycopy(ng, 0, g, 0, g.size)
            System.arraycopy(nb, 0, b, 0, b.size)
            if (maxDelta < 0.0004f) return@repeat
        }

        // Write back with feathered edge.
        for (y in y0..y1) for (x in x0..x1) {
            val d = sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toDouble()).toFloat()
            if (d > outer) continue
            val bi = (y - y0) * bw + (x - x0)
            val t = if (d <= radius) 1f else 1f - (d - radius) / feather
            val p = pixels[y * w + x]
            val orr = ((p shr 16) and 255) / 255f
            val og = ((p shr 8) and 255) / 255f
            val ob = (p and 255) / 255f
            out[y * w + x] = (p and -0x1000000) or
                (to255(lerp(orr, r[bi], t)) shl 16) or
                (to255(lerp(og, g[bi], t)) shl 8) or
                to255(lerp(ob, b[bi], t))
        }
        return out
    }
}
