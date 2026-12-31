package com.lo.flashlab

import com.lo.flashlab.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class FlashEngineTest {
    private fun px(r: Int, g: Int, b: Int) = SyntheticPhotos.px(r, g, b)
    private fun lum(p: Int) = FlashEngine.luminance(
        ((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f)
    private fun ch(p: Int, shift: Int) = (p shr shift) and 255
    private fun uniform(w: Int, h: Int, r: Int, g: Int, b: Int) = IntArray(w * h) { px(r, g, b) }
    private fun render(img: IntArray, w: Int, h: Int, s: EditState) = FlashEngine.render(img, w, h, s, null)
    private fun center(img: IntArray, w: Int, h: Int) = img[(h / 2) * w + w / 2]
    private fun meanLum(img: IntArray) = img.map { lum(it) }.average()
    private fun regionLum(img: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int): Double {
        var sum = 0.0; var c = 0
        for (y in y0..y1) for (x in x0..x1) { sum += lum(img[y * w + x]); c++ }
        return sum / c
    }
    private fun variance(img: IntArray): Double {
        val m = meanLum(img); return img.map { val d = lum(it) - m; d * d }.average()
    }

    // ---- helpers / flash physics ----
    @Test fun falloffCenterStrongerThanCorner() {
        assertTrue(FlashEngine.falloffAt(.5f, .5f, .85f) > FlashEngine.falloffAt(0f, 0f, .85f))
        assertEquals(1f, FlashEngine.falloffAt(.5f, .5f, .85f), .001f)
        // 1/(1+k d2) shape: monotonic in distance and in k
        assertTrue(FlashEngine.falloffAt(.7f, .5f, .85f) > FlashEngine.falloffAt(.95f, .5f, .85f))
        assertTrue(FlashEngine.falloffAt(0f, 0f, 1.15f) < FlashEngine.falloffAt(0f, 0f, .45f))
    }

    @Test fun highlightRolloffCompressesAndIsMonotonic() {
        assertEquals(.5f, FlashEngine.highlightRolloff(.5f, .72f, .1f), .001f)
        val a = FlashEngine.highlightRolloff(.9f, .72f, .1f)
        val b = FlashEngine.highlightRolloff(1.4f, .72f, .1f)
        assertTrue(a in .72f..1f); assertTrue(b >= a); assertTrue(b <= 1f)
        assertTrue(FlashEngine.highlightRolloff(1.4f, .5f) < FlashEngine.highlightRolloff(1.4f, .9f) + 0.2f)
    }

    @Test fun flashGainDarkForegroundMoreThanBright() {
        assertTrue(FlashEngine.flashGain(.1f, 1f, 1f, 1f) > FlashEngine.flashGain(.9f, 1f, 1f, 1f) * 3)
        assertEquals(0f, FlashEngine.flashGain(.1f, 0f, 1f, 1f), .001f)
    }

    @Test fun skinDetection() {
        assertTrue(FlashEngine.skinLikelihood(.85f, .62f, .48f) > .2f)
        assertEquals(0f, FlashEngine.skinLikelihood(.2f, .4f, .8f), .001f)
        assertEquals(0f, FlashEngine.skinLikelihood(.1f, .1f, .1f), .001f)
    }

    @Test fun neutralStateIsIdentity() {
        val img = SyntheticPhotos.indoor()
        assertArrayEquals(img, render(img, SyntheticPhotos.W, SyntheticPhotos.H, EditState()))
    }

    @Test fun zeroFilterStrengthReturnsOriginal() {
        val img = SyntheticPhotos.portrait()
        val out = render(img, SyntheticPhotos.W, SyntheticPhotos.H,
            EditState(filterStrength = 0f, flashEnabled = true, exposure = 1f, grain = 1f))
        assertArrayEquals(img, out)
    }

    @Test fun filterStrengthBlendsMonotonically() {
        val img = uniform(32, 32, 90, 90, 90)
        val half = meanLum(render(img, 32, 32, EditState(filterStrength = 0.5f, exposure = 1f)))
        val full = meanLum(render(img, 32, 32, EditState(filterStrength = 1f, exposure = 1f)))
        assertTrue(half > meanLum(img)); assertTrue(full > half)
    }

    @Test fun flashBrightensSubjectMoreThanBackground() {
        val w = 64; val h = 64; val img = uniform(w, h, 70, 65, 60)
        val out = render(img, w, h, EditState(flashEnabled = true, autoFlash = false, flashIntensity = 0.8f))
        val c = regionLum(out, w, 28, 28, 36, 36)
        val corner = regionLum(out, w, 0, 0, 6, 6)
        assertTrue("center $c corner $corner", c > corner + 0.08)
        assertTrue(c > lum(img[0]) + 0.05)
    }

    @Test fun flashIntensityMonotonic() {
        val img = uniform(48, 48, 80, 75, 70)
        fun c(i: Float) = regionLum(render(img, 48, 48,
            EditState(flashEnabled = true, autoFlash = false, flashIntensity = i)), 48, 20, 20, 28, 28)
        assertTrue(c(0.9f) > c(0.4f)); assertTrue(c(0.4f) > c(0.05f))
    }

    @Test fun backgroundDarknessDarkensCorners() {
        val img = uniform(64, 64, 110, 105, 100)
        fun corner(d: Float) = regionLum(render(img, 64, 64,
            EditState(flashEnabled = true, autoFlash = false, backgroundDarkness = d)), 64, 0, 0, 6, 6)
        assertTrue(corner(1f) < corner(0f) - 0.02)
    }

    @Test fun subjectBrightnessLiftsSubject() {
        val img = SyntheticPhotos.portrait(); val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val base = regionLum(render(img, w, h, EditState()), w, 40, 24, 56, 40)
        val up = regionLum(render(img, w, h, EditState(subjectBrightness = 0.8f)), w, 40, 24, 56, 40)
        assertTrue(up > base + 0.03)
    }

    @Test fun flashTemperatureWarmsFlashLight() {
        val img = uniform(48, 48, 90, 90, 90)
        fun rb(t: Float): Double {
            val p = center(render(img, 48, 48, EditState(flashEnabled = true, autoFlash = false,
                flashTemperature = t)), 48, 48)
            return ch(p, 16).toDouble() / maxOf(1, ch(p, 0))
        }
        assertTrue(rb(0.9f) > rb(-0.9f) + 0.05)
    }

    @Test fun highlightStrengthReducesClipping() {
        val img = uniform(64, 64, 215, 205, 195)
        fun whites(hs: Float) = render(img, 64, 64, EditState(flashEnabled = true,
            autoFlash = false, flashIntensity = 1f, highlightStrength = hs))
            .count { (it and 0xFFFFFF) == 0xFFFFFF }
        assertTrue(whites(1f) <= whites(0f))
        assertTrue(whites(1f) < 64 * 64 / 2)
    }

    @Test fun skinProtectionPreservesSkinSaturation() {
        val img = SyntheticPhotos.portrait(); val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        fun skinSpread(prot: Float): Double {
            val out = render(img, w, h, EditState(flashEnabled = true, autoFlash = false,
                flashIntensity = 0.9f, skinProtection = prot))
            var s = 0.0; var c = 0
            for (y in 26..38) for (x in 42..54) { val p = out[y * w + x]; s += ch(p, 16) - ch(p, 0); c++ }
            return s / c
        }
        assertTrue("protected ${skinSpread(1f)} unprotected ${skinSpread(0f)}",
            skinSpread(1f) > skinSpread(0f))
    }

    @Test fun autoFlashBoostsNightMoreThanBright() {
        fun gain(img: IntArray): Double {
            val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
            val out = render(img, w, h, EditState(flashEnabled = true, autoFlash = true))
            return regionLum(out, w, 40, 28, 56, 44) - regionLum(img, w, 40, 28, 56, 44)
        }
        assertTrue(gain(SyntheticPhotos.night()) > gain(SyntheticPhotos.bright()) + 0.03)
    }

    @Test fun sixFlashPresetsProduceDistinctResults() {
        val img = SyntheticPhotos.portrait(); val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val outs = Presets.flashPresets.map { p ->
            render(img, w, h, p.state.copy(autoFlash = false)).contentHashCode()
        }
        assertEquals(6, outs.distinct().size)
        // Y2K center brighter / grainier than Soft
        val y2k = render(img, w, h, Presets.byId("y2k")!!.state.copy(autoFlash = false))
        val soft = render(img, w, h, Presets.byId("soft")!!.state.copy(autoFlash = false))
        assertTrue(regionLum(y2k, w, 40, 28, 56, 44) > regionLum(soft, w, 40, 28, 56, 44))
    }

    // ---- light ----
    @Test fun exposureDirection() {
        val img = uniform(16, 16, 100, 100, 100)
        assertTrue(meanLum(render(img, 16, 16, EditState(exposure = 0.7f))) > meanLum(img) + 0.05)
        assertTrue(meanLum(render(img, 16, 16, EditState(exposure = -0.7f))) < meanLum(img) - 0.05)
        // -100..100 slider scale is accepted too
        assertEquals(meanLum(render(img, 16, 16, EditState(exposure = 0.7f))),
            meanLum(render(img, 16, 16, EditState(exposure = 70f))), 0.001)
    }

    @Test fun brightnessDirection() {
        val img = uniform(16, 16, 100, 110, 120)
        assertTrue(meanLum(render(img, 16, 16, EditState(brightness = 0.8f))) > meanLum(img) + 0.05)
        assertTrue(meanLum(render(img, 16, 16, EditState(brightness = -0.8f))) < meanLum(img) - 0.05)
    }

    @Test fun contrastDirection() {
        val img = IntArray(32 * 32) { if (it % 32 < 16) px(60, 60, 60) else px(190, 190, 190) }
        val up = render(img, 32, 32, EditState(contrast = 0.8f))
        val down = render(img, 32, 32, EditState(contrast = -0.8f))
        assertTrue(lum(up[16 * 32 + 4]) < lum(img[16 * 32 + 4]))
        assertTrue(lum(up[16 * 32 + 28]) > lum(img[16 * 32 + 28]))
        assertTrue(lum(down[16 * 32 + 4]) > lum(img[16 * 32 + 4]))
        assertTrue(lum(down[16 * 32 + 28]) < lum(img[16 * 32 + 28]))
    }

    @Test fun highlightsAndShadowsDirections() {
        val bright = uniform(16, 16, 215, 215, 215); val dark = uniform(16, 16, 45, 45, 45)
        assertTrue(meanLum(render(bright, 16, 16, EditState(highlights = -0.9f))) < meanLum(bright) - 0.03)
        assertTrue(meanLum(render(bright, 16, 16, EditState(highlights = 0.9f))) > meanLum(bright))
        assertTrue(meanLum(render(dark, 16, 16, EditState(shadows = 0.9f))) > meanLum(dark) + 0.03)
        assertTrue(meanLum(render(dark, 16, 16, EditState(shadows = -0.9f))) < meanLum(dark))
        // Highlights barely touch shadows and vice versa
        assertTrue(abs(meanLum(render(dark, 16, 16, EditState(highlights = -0.9f))) - meanLum(dark)) < 0.01)
        assertTrue(abs(meanLum(render(bright, 16, 16, EditState(shadows = 0.9f))) - meanLum(bright)) < 0.01)
    }

    @Test fun whitesAndBlacksDirections() {
        val bright = uniform(16, 16, 230, 230, 230); val dark = uniform(16, 16, 25, 25, 25)
        assertTrue(meanLum(render(bright, 16, 16, EditState(whites = -0.9f))) < meanLum(bright) - 0.03)
        assertTrue(meanLum(render(dark, 16, 16, EditState(blacks = 0.9f))) > meanLum(dark) + 0.03)
        assertTrue(meanLum(render(dark, 16, 16, EditState(blacks = -0.9f))) <= meanLum(dark))
    }

    @Test fun curveLiftsAndLowers() {
        val img = uniform(16, 16, 128, 128, 128)
        val lift = EditState(curvePoints = listOf(0f, 0.2f, 0.5f, 0.75f, 1f, 1f))
        val lower = EditState(curvePoints = listOf(0f, 0f, 0.5f, 0.25f, 1f, 0.8f))
        assertTrue(meanLum(render(img, 16, 16, lift)) > meanLum(img) + 0.08)
        assertTrue(meanLum(render(img, 16, 16, lower)) < meanLum(img) - 0.08)
        // Identity curve = no-op; invalid curve ignored
        assertArrayEquals(img, render(img, 16, 16, EditState()))
        assertArrayEquals(img, render(img, 16, 16, EditState(curvePoints = listOf(0.5f))))
    }

    // ---- color ----
    @Test fun temperatureAndTintDirections() {
        val img = uniform(16, 16, 140, 140, 140)
        val warm = center(render(img, 16, 16, EditState(temperature = 0.9f)), 16, 16)
        val cool = center(render(img, 16, 16, EditState(temperature = -0.9f)), 16, 16)
        assertTrue(ch(warm, 16) > ch(warm, 0)); assertTrue(ch(cool, 0) > ch(cool, 16))
        val magenta = center(render(img, 16, 16, EditState(tint = 0.9f)), 16, 16)
        val green = center(render(img, 16, 16, EditState(tint = -0.9f)), 16, 16)
        assertTrue(ch(magenta, 8) < ch(green, 8))
    }

    @Test fun saturationAndVibranceDirections() {
        val img = uniform(16, 16, 170, 110, 90)
        fun spread(s: EditState): Int { val p = center(render(img, 16, 16, s), 16, 16); return ch(p, 16) - ch(p, 0) }
        assertTrue(spread(EditState(saturation = 0.8f)) > spread(EditState()) + 10)
        assertTrue(spread(EditState(saturation = -1f)) < 8)
        assertTrue(spread(EditState(vibrance = 0.9f)) > spread(EditState()) + 5)
        assertTrue(spread(EditState(vibrance = -0.9f)) < spread(EditState()))
    }

    @Test fun hslAdjustments() {
        val red = uniform(16, 16, 200, 60, 50)
        fun p(s: EditState) = center(render(red, 16, 16, s), 16, 16)
        // Red saturation down reduces spread; blue-band shift leaves red alone
        assertTrue(ch(p(EditState(hslSatShift = mapOf("red" to -0.9f))), 16) -
            ch(p(EditState(hslSatShift = mapOf("red" to -0.9f))), 0) < ch(p(EditState()), 16) - ch(p(EditState()), 0))
        assertEquals(p(EditState()), p(EditState(hslSatShift = mapOf("blue" to -0.9f))))
        // Red luminance up brightens red; hue shift moves red toward orange (green channel up)
        assertTrue(lum(p(EditState(hslLumShift = mapOf("red" to 0.8f)))) > lum(p(EditState())) + 0.02)
        assertTrue(ch(p(EditState(hslHueShift = mapOf("red" to 0.8f))), 8) > ch(p(EditState()), 8) + 8)
        val blue = uniform(16, 16, 50, 80, 210)
        val bp = center(render(blue, 16, 16, EditState(hslSatShift = mapOf("blue" to -0.9f))), 16, 16)
        assertTrue(ch(bp, 0) - ch(bp, 16) < ch(center(blue, 16, 16), 0) - ch(center(blue, 16, 16), 16))
    }

    @Test fun colorBalanceDirections() {
        val dark = uniform(16, 16, 50, 50, 50)
        val shadowBlue = center(render(dark, 16, 16,
            EditState(colorBalanceShadows = listOf(0f, 0f, 0.9f))), 16, 16)
        assertTrue(ch(shadowBlue, 0) > ch(shadowBlue, 16) + 8)
        val bright = uniform(16, 16, 220, 220, 220)
        val highRed = center(render(bright, 16, 16,
            EditState(colorBalanceHigh = listOf(0.9f, 0f, 0f))), 16, 16)
        assertTrue(ch(highRed, 16) >= ch(highRed, 0))
        val mid = uniform(16, 16, 128, 128, 128)
        val midGreen = center(render(mid, 16, 16,
            EditState(colorBalanceMid = listOf(0f, 0.9f, 0f))), 16, 16)
        assertTrue(ch(midGreen, 8) > ch(midGreen, 16) + 8)
    }

    // ---- detail ----
    private fun stepEdge(): IntArray = IntArray(64 * 64) { if (it % 64 < 32) px(70, 70, 70) else px(180, 180, 180) }

    @Test fun sharpnessIncreasesEdgeContrast() {
        val img = stepEdge()
        val base = lum(img[32 * 64 + 32]) - lum(img[32 * 64 + 31])
        val sharp = render(img, 64, 64, EditState(sharpness = 0.9f))
        assertTrue(lum(sharp[32 * 64 + 32]) - lum(sharp[32 * 64 + 31]) > base + 0.03)
        val soft = render(img, 64, 64, EditState(sharpness = -0.9f))
        assertTrue(lum(soft[32 * 64 + 32]) - lum(soft[32 * 64 + 31]) < base)
    }

    @Test fun clarityAndTextureIncreaseLocalContrast() {
        val img = stepEdge()
        val base = lum(img[32 * 64 + 36]) - lum(img[32 * 64 + 28])
        val clarity = render(img, 64, 64, EditState(clarity = 0.9f))
        assertTrue(lum(clarity[32 * 64 + 36]) - lum(clarity[32 * 64 + 28]) > base + 0.02)
        val checker = IntArray(64 * 64) { val x = it % 64; val y = it / 64
            if ((x + y) % 2 == 0) px(100, 100, 100) else px(150, 150, 150) }
        assertTrue(variance(render(checker, 64, 64, EditState(texture = 0.9f))) > variance(checker))
        assertTrue(variance(render(checker, 64, 64, EditState(texture = -0.9f))) < variance(checker))
    }

    @Test fun noiseReductionSmooths() {
        val noisy = IntArray(64 * 64) { val v = 120 + ((it * 2654435761L) % 61).toInt() - 30; px(v, v, v) }
        assertTrue(variance(render(noisy, 64, 64, EditState(noiseReduction = 0.9f))) < variance(noisy) * 0.7)
    }

    // ---- effects ----
    @Test fun grainAddsDeterministicNoise() {
        val img = uniform(48, 48, 120, 120, 120)
        val a = render(img, 48, 48, EditState(grain = 0.9f))
        val b = render(img, 48, 48, EditState(grain = 0.9f))
        assertArrayEquals(a, b)
        assertTrue(a.distinct().size > 20)
        assertTrue(variance(render(img, 48, 48, EditState(grainAmount = 0.9f))) > 0.0005)
        assertTrue(abs(meanLum(a) - meanLum(img)) < 0.03)
    }

    @Test fun vignetteDarkensCornersOnly() {
        val img = uniform(64, 64, 150, 150, 150)
        val out = render(img, 64, 64, EditState(vignette = 0.9f))
        assertTrue(regionLum(out, 64, 0, 0, 5, 5) < regionLum(out, 64, 29, 29, 35, 35) - 0.08)
        assertTrue(abs(regionLum(out, 64, 29, 29, 35, 35) - lum(img[0])) < 0.03)
        val inverse = render(img, 64, 64, EditState(vignette = -0.9f))
        assertTrue(regionLum(inverse, 64, 0, 0, 5, 5) > lum(img[0]))
    }

    @Test fun fadeLiftsBlacksAndDesaturates() {
        val img = uniform(16, 16, 30, 20, 60)
        val out = center(render(img, 16, 16, EditState(fade = 0.9f)), 16, 16)
        assertTrue(lum(out) > lum(center(img, 16, 16)) + 0.05)
        assertTrue(ch(out, 0) - ch(out, 16) < ch(center(img, 16, 16), 0) - ch(center(img, 16, 16), 16))
    }

    @Test fun glowAndBloomBrightenAroundHighlights() {
        val img = IntArray(64 * 64) { val x = it % 64; val y = it / 64
            if (x in 28..36 && y in 28..36) px(250, 245, 235) else px(70, 70, 75) }
        val near = { a: IntArray -> regionLum(a, 64, 22, 30, 26, 34) }
        assertTrue(near(render(img, 64, 64, EditState(glow = 0.9f))) > near(img) + 0.02)
        assertTrue(near(render(img, 64, 64, EditState(bloom = 0.9f))) > near(img) + 0.02)
    }

    @Test fun lightLeakWarmsCorner() {
        val img = uniform(64, 64, 90, 90, 90)
        val out = render(img, 64, 64, EditState(lightLeak = 0.9f))
        val corner = out[2 * 64 + 61]; val far = out[61 * 64 + 2]
        assertTrue(ch(corner, 16) > ch(corner, 0) + 15)
        assertTrue(lum(corner) > lum(far) + 0.08)
    }

    @Test fun chromaticAberrationSplitsEdgeChannels() {
        val img = IntArray(96 * 96) { if (it % 96 in 70..90) px(230, 230, 230) else px(40, 40, 40) }
        val out = render(img, 96, 96, EditState(chromaticAberration = 1f))
        var maxSplit = 0
        for (x in 60..95) { val p = out[48 * 96 + x]; maxSplit = maxOf(maxSplit, abs(ch(p, 16) - ch(p, 0))) }
        assertTrue("split=$maxSplit", maxSplit > 25)
    }

    // ---- portrait ----
    @Test fun portraitAdjustments() {
        val img = SyntheticPhotos.portrait(); val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val face = { a: IntArray -> regionLum(a, w, 42, 26, 54, 38) }
        val bg = { a: IntArray -> regionLum(a, w, 2, 2, 14, 14) }
        assertTrue(face(render(img, w, h, EditState(faceExposure = 0.9f))) > face(img) + 0.03)
        assertTrue(face(render(img, w, h, EditState(faceExposure = -0.9f))) < face(img) - 0.03)
        assertTrue(bg(render(img, w, h, EditState(backgroundExposure = -0.9f))) < bg(img) - 0.02)
        assertTrue(bg(render(img, w, h, EditState(backgroundExposure = 0.9f))) > bg(img) + 0.02)
        val warmSkin = render(img, w, h, EditState(skinTone = 0.9f))
        val coolSkin = render(img, w, h, EditState(skinTone = -0.9f))
        val fp = warmSkin[32 * w + 48]; val cp = coolSkin[32 * w + 48]
        assertTrue(ch(fp, 16) - ch(fp, 0) > ch(cp, 16) - ch(cp, 0) + 8)
    }

    @Test fun skinSmoothingReducesSkinVariance() {
        // Noisy skin-toned field
        val img = IntArray(64 * 64) { val n = ((it * 2654435761L) % 41).toInt() - 20
            px(216 + n, 164 + n, 128 + n) }
        val smoothed = render(img, 64, 64, EditState(skinSmoothing = 0.95f))
        assertTrue(variance(smoothed) < variance(img) * 0.6)
        // Non-skin field is (mostly) untouched by skin smoothing
        val blue = IntArray(64 * 64) { val n = ((it * 2654435761L) % 41).toInt() - 20
            px(60 + n, 90 + n, 200 + n) }
        assertTrue(variance(render(blue, 64, 64, EditState(skinSmoothing = 0.95f))) > variance(blue) * 0.8)
    }

    @Test fun alphaPreserved() {
        val img = IntArray(16 * 16) { (0x80 shl 24) or 0x646464 }
        val out = render(img, 16, 16, EditState(exposure = 0.8f, flashEnabled = true))
        assertTrue(out.all { (it ushr 24) == 0x80 })
    }
}
