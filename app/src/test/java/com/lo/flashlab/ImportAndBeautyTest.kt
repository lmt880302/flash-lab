package com.lo.flashlab

import com.lo.flashlab.engine.Analyzer
import com.lo.flashlab.engine.DecodeMath
import com.lo.flashlab.engine.EditState
import com.lo.flashlab.engine.FlashEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v2.0.1: import decode sizing + beauty-flash quality metrics. */
class ImportAndBeautyTest {

    // ---- decode math (the "photos cannot be read" bug class) ----

    @Test fun sampleSizeKeepsLongestSideAtLeastMaxDim() {
        assertEquals(2, DecodeMath.sampleSize(4000, 3000, 1080))
        assertEquals(1, DecodeMath.sampleSize(800, 600, 1080))
        assertEquals(4, DecodeMath.sampleSize(8000, 6000, 1080))
        assertEquals(2, DecodeMath.sampleSize(2160, 1620, 1080))
    }

    @Test fun sampleSizeHandlesUnusableBounds() {
        // HEIC/WEBP bounds can report -1: must not crash or over-sample.
        assertEquals(1, DecodeMath.sampleSize(-1, -1, 1080))
        assertEquals(1, DecodeMath.sampleSize(0, 0, 1080))
        assertFalse(DecodeMath.boundsUsable(-1, -1))
        assertTrue(DecodeMath.boundsUsable(4000, 3000))
    }

    @Test fun targetSizeKeepsAspectAndCapsLongestSide() {
        assertEquals(1080 to 810, DecodeMath.targetSize(4000, 3000, 1080))
        assertEquals(810 to 1080, DecodeMath.targetSize(3000, 4000, 1080))
        assertEquals(800 to 600, DecodeMath.targetSize(800, 600, 1080))
        assertEquals(1 to 1, DecodeMath.targetSize(-1, -1, 1080))
    }

    @Test fun extensionForMimeCoversPhotoFormats() {
        assertEquals("jpg", DecodeMath.extensionForMime("image/jpeg"))
        assertEquals("heic", DecodeMath.extensionForMime("image/heic"))
        assertEquals("webp", DecodeMath.extensionForMime("image/webp"))
        assertEquals("png", DecodeMath.extensionForMime("image/png"))
        assertEquals("img", DecodeMath.extensionForMime(null))
    }

    // ---- beauty flash quality on synthetic portrait ----

    private fun meanLum(px: IntArray, region: (Int, Int) -> Boolean): Double {
        var sum = 0.0; var count = 0
        for (y in 0 until SyntheticPhotos.H) for (x in 0 until SyntheticPhotos.W) {
            if (!region(x, y)) continue
            val p = px[y * SyntheticPhotos.W + x]
            sum += FlashEngine.luminance(
                ((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f
            )
            count++
        }
        return if (count == 0) 0.0 else sum / count
    }

    private fun faceRegion(x: Int, y: Int): Boolean {
        val nx = x.toFloat() / SyntheticPhotos.W; val ny = y.toFloat() / SyntheticPhotos.H
        val dx = (nx - 0.5f) / 0.12f; val dy = (ny - 0.44f) / 0.18f
        return dx * dx + dy * dy <= 1f
    }

    private fun cornerRegion(x: Int, y: Int): Boolean =
        x < SyntheticPhotos.W / 8 && y < SyntheticPhotos.H / 8

    @Test fun autoFlashBrightensFaceMoreThanBackground() {
        val src = SyntheticPhotos.portrait()
        val ana = Analyzer.analyze(src, SyntheticPhotos.W, SyntheticPhotos.H)
        val out = FlashEngine.render(
            src, SyntheticPhotos.W, SyntheticPhotos.H,
            EditState(flashEnabled = true, autoFlash = true, flashPresetId = "ricoh"), ana
        )
        val faceGain = meanLum(out, ::faceRegion) - meanLum(src, ::faceRegion)
        val bgGain = meanLum(out, ::cornerRegion) - meanLum(src, ::cornerRegion)
        assertTrue("face should brighten, gain=$faceGain", faceGain > 0.04)
        assertTrue("face gain $faceGain should exceed bg gain $bgGain", faceGain > bgGain + 0.05)
    }

    @Test fun beautySmoothsSkinTexture() {
        // Noisy skin: flash+beauty must reduce local variance in face region.
        val src = SyntheticPhotos.portrait()
        val ana = Analyzer.analyze(src, SyntheticPhotos.W, SyntheticPhotos.H)
        val out = FlashEngine.render(
            src, SyntheticPhotos.W, SyntheticPhotos.H,
            EditState(flashEnabled = true, autoFlash = false, flashIntensity = 0.8f,
                flashPresetId = "soft", skinProtection = 0.9f), ana
        )
        fun roughness(px: IntArray): Double {
            var sum = 0.0; var count = 0
            for (y in 1 until SyntheticPhotos.H - 1) for (x in 1 until SyntheticPhotos.W - 1) {
                if (!faceRegion(x, y)) continue
                val c = px[y * SyntheticPhotos.W + x]
                val r = px[y * SyntheticPhotos.W + x + 1]
                sum += abs(((c shr 16) and 255) - ((r shr 16) and 255))
                count++
            }
            return sum / count
        }
        assertTrue(
            "skin roughness ${roughness(out)} should be < source ${roughness(src)}",
            roughness(out) < roughness(src)
        )
    }

    @Test fun flashDoesNotBlowOutFace() {
        val src = SyntheticPhotos.portrait()
        val ana = Analyzer.analyze(src, SyntheticPhotos.W, SyntheticPhotos.H)
        for (preset in listOf("ricoh", "fujifilm", "ccd", "y2k", "soft", "night")) {
            val out = FlashEngine.render(
                src, SyntheticPhotos.W, SyntheticPhotos.H,
                EditState(flashEnabled = true, autoFlash = true, flashPresetId = preset), ana
            )
            var blown = 0; var total = 0
            for (y in 0 until SyntheticPhotos.H) for (x in 0 until SyntheticPhotos.W) {
                if (!faceRegion(x, y)) continue
                val p = out[y * SyntheticPhotos.W + x]
                if (((p shr 16) and 255) >= 253 && ((p shr 8) and 255) >= 253) blown++
                total++
            }
            assertTrue("$preset face blown ratio ${blown.toFloat() / total}",
                blown.toFloat() / total < 0.25f)
        }
    }

    @Test fun beautyParamsDistinctPerPreset() {
        val beauties = FlashEngine.flashParams.values.map { it.beauty }.toSet()
        val glows = FlashEngine.flashParams.values.map { it.glow }.toSet()
        assertTrue("beauty values should vary: $beauties", beauties.size >= 4)
        assertTrue("glow values should vary: $glows", glows.size >= 4)
    }
}
