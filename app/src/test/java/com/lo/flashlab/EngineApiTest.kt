package com.lo.flashlab

import com.lo.flashlab.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class EngineApiTest {
    private fun px(r: Int, g: Int, b: Int) = SyntheticPhotos.px(r, g, b)
    private fun lum(p: Int) = FlashEngine.luminance(
        ((p shr 16) and 255) / 255f, ((p shr 8) and 255) / 255f, (p and 255) / 255f)

    // ---- EditState JSON ----
    @Test fun jsonRoundTripDefault() {
        assertEquals(EditState(), EditState.fromJson(EditState().toJson()))
    }

    @Test fun jsonRoundTripFullState() {
        val s = EditState(
            filterId = "fuji-classic-neg", filterStrength = 0.75f, flashEnabled = true,
            flashPresetId = "ccd", autoFlash = false, flashIntensity = 0.33f,
            subjectBrightness = -0.2f, backgroundDarkness = 0.9f, flashTemperature = 0.45f,
            highlightStrength = 0.1f, skinProtection = 0.2f, grainAmount = 0.6f,
            exposure = 0.5f, brightness = -0.1f, contrast = 0.3f, highlights = -0.4f,
            shadows = 0.25f, whites = 0.15f, blacks = -0.35f,
            curvePoints = listOf(0f, 0.05f, 0.3f, 0.4f, 0.6f, 0.55f, 1f, 0.95f),
            temperature = 0.2f, tint = -0.15f, saturation = 0.4f, vibrance = -0.3f,
            hslHueShift = mapOf("red" to 0.2f, "blue" to -0.5f),
            hslSatShift = mapOf("green" to 0.7f),
            hslLumShift = mapOf("orange" to -0.1f, "aqua" to 0.3f),
            colorBalanceShadows = listOf(0.1f, -0.2f, 0.3f),
            colorBalanceMid = listOf(-0.4f, 0.5f, 0f),
            colorBalanceHigh = listOf(0f, 0.1f, -0.6f),
            sharpness = 0.6f, clarity = -0.2f, texture = 0.45f, noiseReduction = 0.8f,
            grain = 0.35f, vignette = -0.25f, fade = 0.5f, glow = 0.2f, bloom = 0.65f,
            lightLeak = 0.15f, chromaticAberration = 0.4f,
            skinTone = 0.3f, faceExposure = -0.45f, backgroundExposure = 0.55f, skinSmoothing = 0.7f,
            rotationDegrees = 270, flipH = true, flipV = true, straighten = -2.5f,
            cropAspect = "4:5", cropLeft = 0.1f, cropTop = 0.2f, cropRight = 0.9f, cropBottom = 0.85f
        )
        assertEquals(s, EditState.fromJson(s.toJson()))
    }

    @Test fun jsonTolerantParsing() {
        assertEquals(EditState(), EditState.fromJson("not json"))
        assertEquals(EditState(), EditState.fromJson(""))
        val partial = EditState.fromJson("""{"exposure":0.5,"unknownField":[1,2],"flashEnabled":true}""")
        assertEquals(0.5f, partial.exposure, 0.0001f)
        assertTrue(partial.flashEnabled)
        assertEquals(EditState().contrast, partial.contrast, 0.0001f)
        // Escaped strings survive
        val weird = EditState(filterId = "a\"b\\c\nd")
        assertEquals(weird, EditState.fromJson(weird.toJson()))
    }

    @Test fun defaultsMatchContract() {
        val s = EditState()
        assertEquals("none", s.filterId); assertEquals(1f, s.filterStrength, 0f)
        assertFalse(s.flashEnabled); assertEquals("ricoh", s.flashPresetId)
        assertTrue(s.autoFlash); assertEquals(0.7f, s.flashIntensity, 0f)
        assertEquals(0.5f, s.backgroundDarkness, 0f); assertEquals(0.5f, s.highlightStrength, 0f)
        assertEquals(0.7f, s.skinProtection, 0f); assertEquals(0f, s.grainAmount, 0f)
        assertEquals(listOf(0f, 0f, 0.25f, 0.25f, 0.5f, 0.5f, 0.75f, 0.75f, 1f, 1f), s.curvePoints)
        assertTrue(s.hslHueShift.isEmpty() && s.hslSatShift.isEmpty() && s.hslLumShift.isEmpty())
        assertEquals(listOf(0f, 0f, 0f), s.colorBalanceMid)
        assertEquals(0, s.rotationDegrees); assertFalse(s.flipH); assertFalse(s.flipV)
        assertEquals("original", s.cropAspect)
        assertEquals(0f, s.cropLeft, 0f); assertEquals(0f, s.cropTop, 0f)
        assertEquals(1f, s.cropRight, 0f); assertEquals(1f, s.cropBottom, 0f)
    }

    // ---- Analyzer ----
    @Test fun analyzerStatsOnSyntheticScenes() {
        val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val night = Analyzer.analyze(SyntheticPhotos.night(), w, h)
        val bright = Analyzer.analyze(SyntheticPhotos.bright(), w, h)
        assertTrue(night.meanLuminance < 0.25f)
        assertTrue(bright.meanLuminance > 0.8f)
        assertTrue(night.shadowRatio > bright.shadowRatio)
        assertTrue(bright.highlightRatio > night.highlightRatio)
        assertEquals(w * h, night.subjectMask.size)
        assertEquals(w * h, night.skinMask.size)
        assertTrue(night.subjectMask.all { it in 0f..1f })
        assertTrue(night.skinMask.all { it in 0f..1f })
        assertTrue(night.colorTemperatureK in 2400f..9500f)
    }

    @Test fun analyzerSceneClassification() {
        val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        assertEquals("night", Analyzer.analyze(SyntheticPhotos.night(), w, h).scene)
        assertEquals("bright", Analyzer.analyze(SyntheticPhotos.bright(), w, h).scene)
        assertEquals("portrait", Analyzer.analyze(SyntheticPhotos.portrait(), w, h).scene)
        assertEquals("landscape", Analyzer.analyze(SyntheticPhotos.landscape(), w, h).scene)
        val food = Analyzer.analyze(SyntheticPhotos.food(), w, h).scene
        assertTrue("food scene=$food", food == "food" || food == "indoor")
        val indoor = Analyzer.analyze(SyntheticPhotos.indoor(), w, h).scene
        assertTrue("indoor scene=$indoor", indoor == "indoor" || indoor == "bright")
    }

    @Test fun suggestedIntensityBrightLessThanNight() {
        val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val bright = Analyzer.analyze(SyntheticPhotos.bright(), w, h).suggestedFlashIntensity
        val night = Analyzer.analyze(SyntheticPhotos.night(), w, h).suggestedFlashIntensity
        val indoor = Analyzer.analyze(SyntheticPhotos.indoor(), w, h).suggestedFlashIntensity
        assertTrue("bright $bright night $night", bright < night - 0.15f)
        assertTrue(bright < indoor)
        // Night preserves ambience: suggested is moderate, not full power
        assertTrue(night in 0.3f..0.85f)
        assertTrue(bright in 0.05f..0.45f)
    }

    @Test fun subjectMaskHigherAtCenterSubject() {
        val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val a = Analyzer.analyze(SyntheticPhotos.portrait(), w, h)
        val center = a.subjectMask[(h / 2) * w + w / 2]
        val corner = a.subjectMask[2 * w + 2]
        assertTrue("center $center corner $corner", center > corner + 0.1f)
        // Skin mask peaks on the face, near zero in the corner
        assertTrue(a.skinMask[30 * w + 48] > 0.3f)
        assertTrue(a.skinMask[2 * w + 2] < 0.1f)
    }

    @Test fun colorTemperatureWarmVsCool() {
        val warm = Analyzer.analyze(IntArray(32 * 32) { px(220, 160, 90) }, 32, 32)
        val cool = Analyzer.analyze(IntArray(32 * 32) { px(120, 160, 230) }, 32, 32)
        assertTrue(warm.colorTemperatureK < cool.colorTemperatureK - 1000f)
    }

    // ---- Presets ----
    @Test fun presetsCountCategoriesAndFlashSix() {
        assertTrue(Presets.all.size >= 18)
        val cats = Presets.all.map { it.category }.toSet()
        for (c in listOf("Ricoh", "Fujifilm", "CCD", "Y2K", "Film", "Vintage", "Night", "Portrait", "Food"))
            assertTrue("missing category $c in $cats", c in cats)
        assertEquals(listOf("ricoh", "fujifilm", "ccd", "y2k", "soft", "night"),
            Presets.flashPresets.map { it.id })
        for (p in Presets.flashPresets) {
            assertTrue(p.state.flashEnabled)
            assertEquals(p.id, p.state.flashPresetId)
        }
        assertEquals(Presets.all.size, Presets.all.map { it.id }.distinct().size)
        assertNull(Presets.byId("does-not-exist"))
        assertNotNull(Presets.byId("ricoh"))
    }

    @Test fun presetsHaveDistinctParameters() {
        val sigs = Presets.all.map { it.state.toJson() }
        assertEquals(sigs.size, sigs.distinct().size)
        // Six flash presets: independent physical params and curves
        val params = Presets.flashPresets.map { FlashEngine.paramsFor(it.id) }
        assertEquals(6, params.distinct().size)
        val curves = Presets.flashPresets.map { it.state.curvePoints }
        assertEquals(6, curves.distinct().size)
        assertTrue(FlashEngine.paramsFor("y2k").power > FlashEngine.paramsFor("soft").power)
        assertTrue(FlashEngine.paramsFor("night").backgroundDarken > FlashEngine.paramsFor("soft").backgroundDarken)
        assertTrue(FlashEngine.paramsFor("ricoh").temperatureShift < FlashEngine.paramsFor("fujifilm").temperatureShift)
        // Every preset renders differently on a portrait
        val img = SyntheticPhotos.portrait(); val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val hashes = Presets.all.map {
            FlashEngine.render(img, w, h, it.state.copy(autoFlash = false), null).contentHashCode()
        }
        assertTrue("distinct renders ${hashes.distinct().size}/${hashes.size}",
            hashes.distinct().size >= Presets.all.size - 2)
    }

    // ---- Geometry ----
    @Test fun geometryFlip() {
        val img = IntArray(4 * 3) { px(it * 10, 0, 0) }
        val (fh, fw, fhgt) = FlashEngine.applyGeometry(img, 4, 3, EditState(flipH = true))
        assertEquals(4, fw); assertEquals(3, fhgt)
        assertEquals(img[3], fh[0]); assertEquals(img[0], fh[3])
        val (fv, _, _) = FlashEngine.applyGeometry(img, 4, 3, EditState(flipV = true))
        assertEquals(img[8], fv[0]); assertEquals(img[0], fv[8])
        val (both, _, _) = FlashEngine.applyGeometry(img, 4, 3, EditState(flipH = true, flipV = true))
        assertEquals(img[11], both[0])
        // Double flip = identity via two calls
        val (back, _, _) = FlashEngine.applyGeometry(fh, 4, 3, EditState(flipH = true))
        assertArrayEquals(img, back)
    }

    @Test fun geometryRotate90DimsAndPixels() {
        val img = IntArray(4 * 3) { px(it * 10, 0, 0) } // w=4 h=3
        val (r90, w90, h90) = FlashEngine.applyGeometry(img, 4, 3, EditState(rotationDegrees = 90))
        assertEquals(3, w90); assertEquals(4, h90)
        assertEquals(img[8], r90[0]) // bottom-left -> top-left on CW rotation
        assertEquals(img[0], r90[2])
        val (r180, w180, h180) = FlashEngine.applyGeometry(img, 4, 3, EditState(rotationDegrees = 180))
        assertEquals(4, w180); assertEquals(3, h180); assertEquals(img[11], r180[0])
        val (r270, w270, h270) = FlashEngine.applyGeometry(img, 4, 3, EditState(rotationDegrees = 270))
        assertEquals(3, w270); assertEquals(4, h270)
        val (rNeg, wn, hn) = FlashEngine.applyGeometry(img, 4, 3, EditState(rotationDegrees = -90))
        assertEquals(3, wn); assertEquals(4, hn); assertArrayEquals(r270, rNeg)
        val (r360, _, _) = FlashEngine.applyGeometry(img, 4, 3, EditState(rotationDegrees = 360))
        assertArrayEquals(img, r360)
    }

    @Test fun geometryCropDims() {
        val img = IntArray(100 * 80) { px(it % 256, 0, 0) }
        val (c, cw, ch) = FlashEngine.applyGeometry(img, 100, 80,
            EditState(cropLeft = 0.1f, cropTop = 0.25f, cropRight = 0.6f, cropBottom = 0.75f))
        assertEquals(50, cw); assertEquals(40, ch)
        assertEquals(img[20 * 100 + 10], c[0])
        // Degenerate crop still yields >= 1px
        val (_, dw, dh) = FlashEngine.applyGeometry(img, 100, 80,
            EditState(cropLeft = 0.99f, cropTop = 0.99f, cropRight = 1f, cropBottom = 1f))
        assertTrue(dw >= 1 && dh >= 1)
        // Crop + rotate compose
        val (_, rw, rh) = FlashEngine.applyGeometry(img, 100, 80,
            EditState(cropRight = 0.5f, rotationDegrees = 90))
        assertEquals(80, rw); assertEquals(50, rh)
    }

    @Test fun geometryStraightenKeepsDims() {
        val img = SyntheticPhotos.landscape(); val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        val (out, ow, oh) = FlashEngine.applyGeometry(img, w, h, EditState(straighten = 3f))
        assertEquals(w, ow); assertEquals(h, oh)
        assertFalse(img.contentEquals(out))
        val (same, _, _) = FlashEngine.applyGeometry(img, w, h, EditState())
        assertArrayEquals(img, same)
    }

    // ---- SpotHeal ----
    @Test fun healRemovesSpotTowardNeighbors() {
        val w = 64; val h = 64
        val img = IntArray(w * h) { px(120, 130, 140) }
        for (y in 26..38) for (x in 26..38) img[y * w + x] = px(250, 20, 20) // red spot
        val out = SpotHeal.heal(img, w, h, 32, 32, 8)
        val c = out[32 * w + 32]
        assertTrue("healed center r=${(c shr 16) and 255}", abs(((c shr 16) and 255) - 120) < 25)
        assertTrue(abs(((c shr 8) and 255) - 130) < 25)
        // Far pixels untouched
        assertEquals(img[0], out[0]); assertEquals(img[w * h - 1], out[w * h - 1])
        // Original array not mutated
        assertEquals(px(250, 20, 20), img[32 * w + 32])
    }

    @Test fun healFollowsGradient() {
        val w = 64; val h = 64
        val img = IntArray(w * h) { val x = it % w; px(40 + x * 3, 40 + x * 3, 40 + x * 3) }
        for (y in 28..36) for (x in 28..36) img[y * w + x] = px(0, 0, 0)
        val out = SpotHeal.heal(img, w, h, 32, 32, 6)
        val left = lum(out[32 * w + 24]); val mid = lum(out[32 * w + 32]); val right = lum(out[32 * w + 40])
        assertTrue("left $left mid $mid right $right", mid > left && mid < right)
        assertTrue(abs(mid - (40 + 32 * 3) / 255f) < 0.08f)
    }

    @Test fun healEdgeCases() {
        val img = IntArray(16 * 16) { px(100, 100, 100) }
        assertArrayEquals(img, SpotHeal.heal(img, 16, 16, 8, 8, 0))
        val corner = SpotHeal.heal(img, 16, 16, 0, 0, 5) // must not crash
        assertEquals(16 * 16, corner.size)
    }

    // ---- Synthetic scene metrics: no clipping explosion ----
    @Test fun syntheticScenesFlashMetricsBounded() {
        val w = SyntheticPhotos.W; val h = SyntheticPhotos.H
        for ((name, img) in SyntheticPhotos.all()) {
            val analysis = Analyzer.analyze(img, w, h)
            for (preset in Presets.flashPresets) {
                val out = FlashEngine.render(img, w, h, preset.state, analysis)
                val clippedWhite = out.count { (it and 0xFFFFFF) == 0xFFFFFF }.toFloat() / out.size
                val clippedBlack = out.count { (it and 0xFFFFFF) == 0 }.toFloat() / out.size
                assertTrue("$name/${preset.id} clippedWhite=$clippedWhite", clippedWhite < 0.35f)
                assertTrue("$name/${preset.id} clippedBlack=$clippedBlack", clippedBlack < 0.45f)
                val mean = out.map { lum(it) }.average()
                assertTrue("$name/${preset.id} mean=$mean", mean in 0.02..0.95)
            }
            // Auto flash should not darken the subject region of any scene
            val auto = FlashEngine.render(img, w, h,
                EditState(flashEnabled = true, autoFlash = true), analysis)
            fun centerMean(a: IntArray): Double {
                var s = 0.0; var c = 0
                for (y in 28..44) for (x in 40..56) { s += lum(a[y * w + x]); c++ }
                return s / c
            }
            if (name != "bright") assertTrue("$name center ${centerMean(img)} -> ${centerMean(auto)}",
                centerMean(auto) >= centerMean(img) - 0.02)
        }
    }

    @Test fun legacyApiStillWorks() {
        @Suppress("DEPRECATION")
        val out = FlashEngine.process(SyntheticPhotos.portrait(), SyntheticPhotos.W, SyntheticPhotos.H,
            FlashFilter.RICOH, Adjustments())
        assertEquals(SyntheticPhotos.W * SyntheticPhotos.H, out.size)
        @Suppress("DEPRECATION")
        assertEquals(FlashFilter.Y2K, FlashFilter.byName("Y2K"))
    }
}
