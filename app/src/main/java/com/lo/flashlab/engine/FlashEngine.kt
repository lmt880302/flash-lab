package com.lo.flashlab.engine

import kotlin.math.*

/**
 * Flash simulation + full edit pipeline on ARGB [IntArray] pixels.
 * Pure Kotlin, no Android dependencies, JVM-testable.
 *
 * Render order: flash simulation -> light (exposure/tonal/curve) -> color
 * (WB/saturation/HSL/color balance) -> detail (NR/sharpen/clarity/texture)
 * -> portrait (skin/face/background) -> effects (fade/glow/bloom/leak/CA/
 * vignette/grain) -> filter-strength blend with the original.
 * Geometry (crop/rotate/flip/straighten) is separate: [applyGeometry].
 */
object FlashEngine {

    /** Physical-ish per-camera flash character, keyed by EditState.flashPresetId. */
    data class FlashParams(
        val power: Float, val falloffK: Float, val backgroundDarken: Float,
        val contrastCurve: Float, val saturationMul: Float, val temperatureShift: Float,
        val highlightKnee: Float, val grain: Float, val sharpen: Float,
        val skinWarmth: Float, val shadowLift: Float, val vignette: Float,
        // Meitu-style polish: skin smoothing/brightening strength and
        // highlight glow baked into each camera preset.
        val beauty: Float = 0.5f, val glow: Float = 0.25f
    )

    val flashParams: Map<String, FlashParams> = mapOf(
        "ricoh"    to FlashParams(1.22f, 0.80f, 0.32f, 0.32f, 1.04f, -0.12f, 0.74f, 0.010f, 0.38f, -0.02f, -0.02f, 0.16f, beauty = 0.55f, glow = 0.30f),
        "fujifilm" to FlashParams(1.00f, 0.58f, 0.18f, 0.15f, 1.20f,  0.15f, 0.80f, 0.015f, 0.20f,  0.13f,  0.06f, 0.09f, beauty = 0.75f, glow = 0.38f),
        "ccd"      to FlashParams(1.10f, 0.66f, 0.24f, 0.23f, 1.34f,  0.04f, 0.77f, 0.026f, 0.58f,  0.04f,  0.03f, 0.11f, beauty = 0.45f, glow = 0.28f),
        "y2k"      to FlashParams(1.42f, 0.95f, 0.40f, 0.42f, 1.16f, -0.05f, 0.64f, 0.058f, 0.42f, -0.01f, -0.04f, 0.26f, beauty = 0.40f, glow = 0.42f),
        "soft"     to FlashParams(0.72f, 0.42f, 0.12f, 0.07f, 1.08f,  0.08f, 0.85f, 0.006f, 0.14f,  0.09f,  0.09f, 0.05f, beauty = 0.90f, glow = 0.45f),
        "night"    to FlashParams(1.32f, 1.08f, 0.50f, 0.28f, 1.10f, -0.09f, 0.72f, 0.022f, 0.30f,  0.01f, -0.07f, 0.32f, beauty = 0.60f, glow = 0.36f)
    )

    fun paramsFor(presetId: String): FlashParams = flashParams[presetId] ?: flashParams.getValue("ricoh")

    // ---- public helpers (also used by tests / legacy UI) ----
    fun luminance(r: Float, g: Float, b: Float) = lumOf(r, g, b)

    /** Soft-knee highlight compression: identity below [knee], rolls off toward 1 above. */
    fun highlightRolloff(x: Float, knee: Float, spill: Float = 0.1f): Float {
        if (x <= knee) return x
        val t = (x - knee) / (1f - knee).coerceAtLeast(0.01f)
        val compressed = knee + (1f - knee) * (1f - exp(-t * (1.6f - spill.coerceIn(0f, 1f))))
        return compressed.coerceAtMost(1f)
    }

    /** Flash gain: dark foreground receives far more light than bright areas. */
    fun flashGain(lum: Float, mask: Float, power: Float, intensity: Float): Float =
        power * intensity * mask * (1f - clamp01(lum)).pow(1.12f)

    /** Inverse-square-like radial falloff: 1 / (1 + k*d^2), d normalized from center. */
    fun falloffAt(nx: Float, ny: Float, k: Float): Float {
        val d2 = ((nx - 0.5f) * 2f).pow(2) + ((ny - 0.5f) * 2f).pow(2)
        return (1f / (1f + k * d2 * 1.6f)).coerceIn(0.08f, 1f)
    }

    fun sCurve(x: Float, amount: Float): Float {
        val cx = clamp01(x); val s = cx * cx * (3f - 2f * cx)
        return clamp01(cx + (s - cx) * amount)
    }

    fun skinLikelihood(r: Float, g: Float, b: Float): Float =
        com.lo.flashlab.engine.skinLikelihood(r, g, b)

    fun smoothstep(a: Float, b: Float, x: Float): Float =
        com.lo.flashlab.engine.smoothstep(a, b, x)

    fun hash01(x: Int, y: Int): Float = com.lo.flashlab.engine.hash01(x, y)

    // ================= render =================

    fun render(pixels: IntArray, w: Int, h: Int, state: EditState, analysis: Analysis?): IntArray {
        require(w > 0 && h > 0 && pixels.size >= w * h) { "pixels size ${pixels.size} < $w*$h" }
        val n = w * h
        val strength = normUnit(state.filterStrength).coerceIn(0f, 1f)
        if (strength <= 0f) return pixels.copyOf(n)

        val needsMasks = state.flashEnabled || state.subjectBrightness != 0f ||
            state.skinTone != 0f || state.faceExposure != 0f ||
            state.backgroundExposure != 0f || state.skinSmoothing != 0f
        val ana = when {
            analysis != null && analysis.width == w && analysis.height == h &&
                analysis.subjectMask.size >= n -> analysis
            needsMasks -> Analyzer.analyze(pixels, w, h)
            else -> null
        }

        val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n)
        val origR = FloatArray(n); val origG = FloatArray(n); val origB = FloatArray(n)
        for (i in 0 until n) {
            val p = pixels[i]
            r[i] = ((p shr 16) and 255) / 255f; g[i] = ((p shr 8) and 255) / 255f; b[i] = (p and 255) / 255f
            origR[i] = r[i]; origG[i] = g[i]; origB[i] = b[i]
        }

        var presetGrain = 0f; var presetVignette = 0f; var presetSharpen = 0f
        if (state.flashEnabled) {
            val fp = paramsFor(state.flashPresetId)
            presetGrain = fp.grain; presetVignette = fp.vignette; presetSharpen = fp.sharpen
            applyFlash(r, g, b, w, h, state, ana!!, fp)
        } else if (state.subjectBrightness != 0f && ana != null) {
            val sb = normSigned(state.subjectBrightness) * 0.35f
            for (i in 0 until n) {
                val add = sb * ana.subjectMask[i]
                r[i] += add; g[i] += add; b[i] += add
            }
        }

        applyLight(r, g, b, state)
        applyColor(r, g, b, state)
        applyDetail(r, g, b, w, h, state, ana, presetSharpen)
        applyPortrait(r, g, b, state, ana)
        applyEffects(r, g, b, w, h, state, presetGrain, presetVignette)

        val out = IntArray(n)
        for (i in 0 until n) {
            val fr = lerp(origR[i], r[i], strength)
            val fg = lerp(origG[i], g[i], strength)
            val fb = lerp(origB[i], b[i], strength)
            out[i] = (pixels[i] and -0x1000000) or (to255(fr) shl 16) or (to255(fg) shl 8) or to255(fb)
        }
        return out
    }

    private fun applyFlash(
        r: FloatArray, g: FloatArray, b: FloatArray, w: Int, h: Int,
        state: EditState, ana: Analysis, fp: FlashParams
    ) {
        val n = w * h
        val manual = normUnit(state.flashIntensity).coerceIn(0f, 1.5f)
        // Auto: scale the manual setting by scene need (default 0.7 -> suggested).
        val intensity = if (state.autoFlash)
            (manual * ana.suggestedFlashIntensity / 0.7f).coerceIn(0f, 1.5f) else manual
        val bgDark = normUnit(state.backgroundDarkness).coerceIn(0f, 1f)
        val skinProt = normUnit(state.skinProtection).coerceIn(0f, 1f)
        val flashTemp = normSigned(state.flashTemperature)
        val subjectBright = normSigned(state.subjectBrightness) * 0.35f
        // highlightStrength 0 -> knee high (hard clip), 1 -> knee low (soft rolloff)
        val knee = (fp.highlightKnee + (0.5f - normUnit(state.highlightStrength).coerceIn(0f, 1f)) * 0.30f)
            .coerceIn(0.35f, 0.97f)

        val lum = FloatArray(n) { lumOf(r[it], g[it], b[it]) }
        val detailBlur = boxBlur(lum, w, h, max(1, min(w, h) / 64))

        for (y in 0 until h) {
            val ny = if (h > 1) y.toFloat() / (h - 1) else 0.5f
            for (x in 0 until w) {
                val i = y * w + x
                val nx = if (w > 1) x.toFloat() / (w - 1) else 0.5f
                val subject = clamp01(ana.subjectMask[i])
                val skin = clamp01(ana.skinMask[i])
                val fall = falloffAt(nx, ny, fp.falloffK)
                // Subject gets full flash; non-subject foreground still catches
                // some direct light near the lens axis, background very little.
                val mask = clamp01(subject * (0.45f + 0.55f * fall) + (1f - subject) * fall * 0.18f)
                var gain = flashGain(lum[i], mask, fp.power, intensity)
                // Skin preservation: less raw gain on skin, warmer flash color there.
                gain *= (1f - 0.45f * skinProt * skin)
                val warm = fp.skinWarmth * skin * skinProt + flashTemp * 0.35f
                r[i] += gain * (0.98f + warm) + subjectBright * subject
                g[i] += gain * (0.99f + warm * 0.35f) + subjectBright * subject
                b[i] += gain * (1.04f - warm) + subjectBright * subject

                // Background darkening relative to the lit subject.
                val bgMul = 1f - fp.backgroundDarken * bgDark * 2f * (1f - subject) *
                    (0.30f + 0.70f * intensity.coerceAtMost(1f))
                val m = bgMul.coerceIn(0.15f, 1f)
                r[i] *= m; g[i] *= m; b[i] *= m

                // Per-camera shadow lift/crush + local contrast.
                val lift = fp.shadowLift * (1f - clamp01(lum[i])).pow(2)
                val local = (lum[i] - detailBlur[i]) * 0.35f * intensity.coerceAtMost(1f)
                r[i] += lift + local; g[i] += lift + local; b[i] += lift + local

                // Highlight soft-knee compression (protects skin highlights more).
                val k = (knee + 0.06f * skinProt * skin).coerceAtMost(0.98f)
                r[i] = highlightRolloff(r[i], k, 0.15f)
                g[i] = highlightRolloff(g[i], k, 0.15f)
                b[i] = highlightRolloff(b[i], k, 0.15f)

                // Camera color response: S-curve, temperature, saturation.
                r[i] = sCurve(r[i], fp.contrastCurve)
                g[i] = sCurve(g[i], fp.contrastCurve)
                b[i] = sCurve(b[i], fp.contrastCurve)
                r[i] *= (1f + fp.temperatureShift * 0.55f)
                b[i] *= (1f - fp.temperatureShift * 0.55f)
                val gray = lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i]))
                // Skin saturation is protected from the camera saturation push.
                val sat = 1f + (fp.saturationMul - 1f) * (1f - 0.6f * skinProt * skin)
                r[i] = gray + (r[i] - gray) * sat
                g[i] = gray + (g[i] - gray) * sat
                b[i] = gray + (b[i] - gray) * sat
            }
        }
        applyBeauty(r, g, b, w, h, ana, fp, intensity, skinProt)
    }

    /**
     * Beauty polish (the part that makes flash portraits look good, not
     * just bright): skin-masked smoothing toward a two-pass blur, gentle
     * skin brightening with a hint of pink, highlight glow via screen
     * blend, and a vibrance pop that protects already-saturated colors.
     */
    private fun applyBeauty(
        r: FloatArray, g: FloatArray, b: FloatArray, w: Int, h: Int,
        ana: Analysis, fp: FlashParams, intensity: Float, skinProt: Float
    ) {
        val n = w * h
        val amt = (fp.beauty * intensity.coerceIn(0f, 1.2f)).coerceIn(0f, 1f)
        if (amt <= 0.01f && fp.glow <= 0.01f) return
        val rad = max(2, min(w, h) / 40)
        val br = boxBlur(boxBlur(r, w, h, rad), w, h, rad)
        val bg = boxBlur(boxBlur(g, w, h, rad), w, h, rad)
        val bb = boxBlur(boxBlur(b, w, h, rad), w, h, rad)
        for (i in 0 until n) {
            val skin = clamp01(ana.skinMask[i])
            if (skin > 0.02f && amt > 0f) {
                // Smooth skin texture, keep edges: blend less where the
                // pixel differs strongly from its blur (eyes, lips, hairline).
                val detail = abs(lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i])) -
                    lumOf(clamp01(br[i]), clamp01(bg[i]), clamp01(bb[i])))
                val edgeGuard = 1f - smoothstep(0.04f, 0.16f, detail)
                val t = amt * skin * (0.35f + 0.65f * skinProt) * 0.72f * edgeGuard
                r[i] = lerp(r[i], br[i], t)
                g[i] = lerp(g[i], bg[i], t)
                b[i] = lerp(b[i], bb[i], t)
                // Brighten + slight pink: clean, lit skin instead of gray.
                val lift = amt * skin * 0.055f * (1f - clamp01(lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i]))))
                r[i] += lift * 1.15f; g[i] += lift * 0.92f; b[i] += lift * 0.78f
            }
            // Highlight glow: screen-blend bright areas toward their blur.
            if (fp.glow > 0f) {
                val l = lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i]))
                val gw = fp.glow * intensity.coerceAtMost(1f) * smoothstep(0.45f, 0.95f, l) * 0.55f
                if (gw > 0f) {
                    r[i] = lerp(r[i], 1f - (1f - clamp01(r[i])) * (1f - clamp01(br[i])), gw)
                    g[i] = lerp(g[i], 1f - (1f - clamp01(g[i])) * (1f - clamp01(bg[i])), gw)
                    b[i] = lerp(b[i], 1f - (1f - clamp01(b[i])) * (1f - clamp01(bb[i])), gw)
                }
            }
            // Vibrance pop on the subject: dull colors gain most.
            val subject = clamp01(ana.subjectMask[i])
            if (subject > 0.05f) {
                val gray = lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i]))
                val maxC = max(clamp01(r[i]), max(clamp01(g[i]), clamp01(b[i])))
                val minC = min(clamp01(r[i]), min(clamp01(g[i]), clamp01(b[i])))
                val satNow = if (maxC > 0.001f) (maxC - minC) / maxC else 0f
                val pop = 1f + 0.16f * intensity.coerceAtMost(1f) * subject * (1f - satNow)
                r[i] = gray + (r[i] - gray) * pop
                g[i] = gray + (g[i] - gray) * pop
                b[i] = gray + (b[i] - gray) * pop
            }
        }
    }

    private fun applyLight(r: FloatArray, g: FloatArray, b: FloatArray, s: EditState) {
        val exposure = normSigned(s.exposure); val brightness = normSigned(s.brightness)
        val contrast = normSigned(s.contrast); val highlights = normSigned(s.highlights)
        val shadows = normSigned(s.shadows); val whites = normSigned(s.whites); val blacks = normSigned(s.blacks)
        val lut = curveLut(s.curvePoints)
        val expMul = 2f.pow(exposure * 1.2f)
        val conMul = 1f + contrast * 0.9f
        for (i in r.indices) {
            var rr = r[i] * expMul + brightness * 0.22f
            var gg = g[i] * expMul + brightness * 0.22f
            var bb = b[i] * expMul + brightness * 0.22f
            rr = (rr - 0.5f) * conMul + 0.5f; gg = (gg - 0.5f) * conMul + 0.5f; bb = (bb - 0.5f) * conMul + 0.5f
            val l = clamp01(lumOf(clamp01(rr), clamp01(gg), clamp01(bb)))
            val hiW = smoothstep(0.55f, 1f, l); val shW = 1f - smoothstep(0f, 0.45f, l)
            val whW = smoothstep(0.75f, 1f, l); val blW = 1f - smoothstep(0f, 0.25f, l)
            val add = highlights * 0.35f * hiW + shadows * 0.35f * shW +
                whites * 0.30f * whW + blacks * 0.30f * blW
            rr += add; gg += add; bb += add
            if (lut != null) {
                rr = lutSample(lut, rr); gg = lutSample(lut, gg); bb = lutSample(lut, bb)
            }
            r[i] = rr; g[i] = gg; b[i] = bb
        }
    }

    /** 1024-entry LUT from x,y curve points; null when identity / invalid. */
    internal fun curveLut(points: List<Float>): FloatArray? {
        if (points.size < 4 || points.size % 2 != 0) return null
        val pts = (points.indices step 2).map { clamp01(points[it]) to clamp01(points[it + 1]) }
            .sortedBy { it.first }
        if (pts.all { abs(it.first - it.second) < 0.001f }) return null
        val lut = FloatArray(1024)
        for (idx in lut.indices) {
            val x = idx / 1023f
            lut[idx] = when {
                x <= pts.first().first -> pts.first().second
                x >= pts.last().first -> pts.last().second
                else -> {
                    var j = 0
                    while (j < pts.size - 2 && pts[j + 1].first < x) j++
                    val (x0, y0) = pts[j]; val (x1, y1) = pts[j + 1]
                    val t = if (x1 - x0 < 1e-6f) 0f else (x - x0) / (x1 - x0)
                    // Smooth (Catmull-Rom-lite via smoothstep blend) interpolation.
                    lerp(y0, y1, t * t * (3f - 2f * t) * 0.5f + t * 0.5f)
                }
            }
        }
        return lut
    }

    private fun lutSample(lut: FloatArray, v: Float): Float {
        val x = clamp01(v) * 1023f; val i = x.toInt().coerceAtMost(1022)
        return lerp(lut[i], lut[i + 1], x - i)
    }

    private val hslBands = listOf(
        "red" to 0f, "orange" to 30f, "yellow" to 60f, "green" to 120f,
        "aqua" to 180f, "blue" to 240f, "purple" to 285f, "magenta" to 320f
    )

    private fun applyColor(r: FloatArray, g: FloatArray, b: FloatArray, s: EditState) {
        val temp = normSigned(s.temperature); val tint = normSigned(s.tint)
        val saturation = normSigned(s.saturation); val vibrance = normSigned(s.vibrance)
        val hasHsl = s.hslHueShift.isNotEmpty() || s.hslSatShift.isNotEmpty() || s.hslLumShift.isNotEmpty()
        val cbS = s.colorBalanceShadows; val cbM = s.colorBalanceMid; val cbH = s.colorBalanceHigh
        val hasBalance = listOf(cbS, cbM, cbH).any { l -> l.any { it != 0f } }
        if (temp == 0f && tint == 0f && saturation == 0f && vibrance == 0f && !hasHsl && !hasBalance) return
        val hsv = FloatArray(3); val rgb = FloatArray(3)
        for (i in r.indices) {
            var rr = clamp01(r[i]); var gg = clamp01(g[i]); var bb = clamp01(b[i])
            rr *= (1f + temp * 0.22f); bb *= (1f - temp * 0.22f)
            gg *= (1f - tint * 0.14f); rr *= (1f + tint * 0.06f); bb *= (1f + tint * 0.06f)
            if (saturation != 0f || vibrance != 0f) {
                rgbToHsv(rr, gg, bb, hsv)
                val vibFactor = 1f + vibrance * 0.9f * (1f - hsv[1]) // protects already-saturated colors
                val gray = lumOf(rr, gg, bb)
                val satMul = ((1f + saturation * 1.2f) * vibFactor).coerceAtLeast(0f)
                rr = gray + (rr - gray) * satMul; gg = gray + (gg - gray) * satMul; bb = gray + (bb - gray) * satMul
            }
            if (hasHsl) {
                rgbToHsv(clamp01(rr), clamp01(gg), clamp01(bb), hsv)
                if (hsv[1] > 0.03f) {
                    var hueShift = 0f; var satShift = 0f; var lumShift = 0f; var wSum = 0f
                    for ((name, center) in hslBands) {
                        var d = abs(hsv[0] - center); if (d > 180f) d = 360f - d
                        val weight = max(0f, 1f - d / 55f)
                        if (weight <= 0f) continue
                        wSum += weight
                        hueShift += weight * normSigned(s.hslHueShift[name] ?: 0f)
                        satShift += weight * normSigned(s.hslSatShift[name] ?: 0f)
                        lumShift += weight * normSigned(s.hslLumShift[name] ?: 0f)
                    }
                    if (wSum > 0f) {
                        val inv = 1f / max(1f, wSum)
                        hsvToRgb(
                            hsv[0] + hueShift * inv * 40f,
                            clamp01(hsv[1] * (1f + satShift * inv * 1.2f)),
                            clamp01(hsv[2] * (1f + lumShift * inv * 0.7f) + lumShift * inv * 0.08f),
                            rgb
                        )
                        rr = rgb[0]; gg = rgb[1]; bb = rgb[2]
                    }
                }
            }
            if (hasBalance) {
                val l = clamp01(lumOf(clamp01(rr), clamp01(gg), clamp01(bb)))
                val wS = (1f - smoothstep(0f, 0.5f, l)); val wH = smoothstep(0.5f, 1f, l)
                val wM = (1f - abs(l - 0.5f) * 2f).coerceIn(0f, 1f)
                fun bal(list: List<Float>, idx: Int) =
                    if (idx < list.size) normSigned(list[idx]) else 0f
                rr += (bal(cbS, 0) * wS + bal(cbM, 0) * wM + bal(cbH, 0) * wH) * 0.18f
                gg += (bal(cbS, 1) * wS + bal(cbM, 1) * wM + bal(cbH, 1) * wH) * 0.18f
                bb += (bal(cbS, 2) * wS + bal(cbM, 2) * wM + bal(cbH, 2) * wH) * 0.18f
            }
            r[i] = rr; g[i] = gg; b[i] = bb
        }
    }

    private fun applyDetail(
        r: FloatArray, g: FloatArray, b: FloatArray, w: Int, h: Int,
        s: EditState, ana: Analysis?, presetSharpen: Float
    ) {
        val sharpness = normSigned(s.sharpness) + presetSharpen
        val clarity = normSigned(s.clarity); val texture = normSigned(s.texture)
        val nr = normUnit(s.noiseReduction).coerceIn(0f, 1f)
        val skinSmooth = normUnit(s.skinSmoothing).coerceIn(0f, 1f)
        if (sharpness == 0f && clarity == 0f && texture == 0f && nr == 0f && skinSmooth == 0f) return
        val n = w * h
        if (nr > 0f || skinSmooth > 0f) {
            val rad = max(2, min(w, h) / 48)
            // Two passes approximate a Gaussian for NR / skin smoothing.
            val br = boxBlur(boxBlur(r, w, h, rad), w, h, rad)
            val bg = boxBlur(boxBlur(g, w, h, rad), w, h, rad)
            val bb = boxBlur(boxBlur(b, w, h, rad), w, h, rad)
            for (i in 0 until n) {
                val skinAmt = if (ana != null) skinSmooth * clamp01(ana.skinMask[i]) * 0.85f else 0f
                val t = (nr * 0.75f + skinAmt).coerceIn(0f, 0.92f)
                if (t > 0f) { r[i] = lerp(r[i], br[i], t); g[i] = lerp(g[i], bg[i], t); b[i] = lerp(b[i], bb[i], t) }
            }
        }
        if (sharpness != 0f || clarity != 0f || texture != 0f) {
            val lum = FloatArray(n) { lumOf(clamp01(r[it]), clamp01(g[it]), clamp01(b[it])) }
            val small = boxBlur(lum, w, h, 1)
            val large = if (clarity != 0f) boxBlur(lum, w, h, max(3, min(w, h) / 12)) else small
            for (i in 0 until n) {
                val fine = lum[i] - small[i]
                val midWeight = 1f - abs(clamp01(lum[i]) - 0.5f) * 2f // clarity: midtones only
                // Negative detail softens toward the blur; cap so it never inverts.
                val fineCoeff = (sharpness * 1.6f + texture * 2.2f).coerceAtLeast(-0.95f)
                val clarityCoeff = (clarity * 1.1f).coerceAtLeast(-0.9f)
                val add = fine * fineCoeff +
                    (lum[i] - large[i]) * clarityCoeff * midWeight.coerceIn(0f, 1f)
                r[i] += add; g[i] += add; b[i] += add
            }
        }
    }

    private fun applyPortrait(r: FloatArray, g: FloatArray, b: FloatArray, s: EditState, ana: Analysis?) {
        if (ana == null) return
        val skinTone = normSigned(s.skinTone); val face = normSigned(s.faceExposure)
        val bgExp = normSigned(s.backgroundExposure)
        if (skinTone == 0f && face == 0f && bgExp == 0f) return
        for (i in r.indices) {
            val skin = clamp01(ana.skinMask[i]); val subject = clamp01(ana.subjectMask[i])
            val faceMask = clamp01(skin * 0.8f + subject * skin * 0.5f)
            val faceMul = 2f.pow(face * 0.9f * faceMask)
            val bgMul = 2f.pow(bgExp * 0.9f * (1f - subject))
            r[i] *= faceMul * bgMul * (1f + skinTone * 0.16f * skin)
            g[i] *= faceMul * bgMul * (1f + skinTone * 0.04f * skin)
            b[i] *= faceMul * bgMul * (1f - skinTone * 0.16f * skin)
        }
    }

    private fun applyEffects(
        r: FloatArray, g: FloatArray, b: FloatArray, w: Int, h: Int,
        s: EditState, presetGrain: Float, presetVignette: Float
    ) {
        val n = w * h
        val fade = normUnit(s.fade).coerceIn(0f, 1f)
        val glow = normUnit(s.glow).coerceIn(0f, 1f)
        val bloom = normUnit(s.bloom).coerceIn(0f, 1f)
        val leak = normUnit(s.lightLeak).coerceIn(0f, 1f)
        val ca = normUnit(s.chromaticAberration).coerceIn(0f, 1f)
        val vignette = normSigned(s.vignette) * 0.7f + presetVignette
        val grainAmt = presetGrain + normUnit(s.grain).coerceIn(0f, 1f) * 0.09f +
            normUnit(s.grainAmount).coerceIn(0f, 1f) * 0.09f
        if (fade == 0f && glow == 0f && bloom == 0f && leak == 0f && ca == 0f &&
            vignette == 0f && grainAmt <= 0.0005f) return

        if (fade > 0f) {
            for (i in 0 until n) {
                val gray = lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i]))
                val desat = 1f - fade * 0.35f
                r[i] = (gray + (r[i] - gray) * desat) * (1f - fade * 0.30f) + fade * 0.16f
                g[i] = (gray + (g[i] - gray) * desat) * (1f - fade * 0.30f) + fade * 0.15f
                b[i] = (gray + (b[i] - gray) * desat) * (1f - fade * 0.30f) + fade * 0.14f
            }
        }
        if (glow > 0f || bloom > 0f) {
            val rad = max(2, min(w, h) / 32)
            fun blurred(ch: FloatArray, highlightOnly: Boolean): FloatArray {
                val src = if (highlightOnly) FloatArray(n) {
                    val l = lumOf(clamp01(r[it]), clamp01(g[it]), clamp01(b[it]))
                    clamp01(ch[it]) * smoothstep(0.55f, 0.95f, l)
                } else FloatArray(n) { clamp01(ch[it]) }
                return boxBlur(src, w, h, rad)
            }
            if (glow > 0f) {
                val br = blurred(r, false); val bg = blurred(g, false); val bb = blurred(b, false)
                for (i in 0 until n) {
                    // Screen blend toward blurred image = soft glow.
                    r[i] = lerp(r[i], 1f - (1f - clamp01(r[i])) * (1f - br[i]), glow * 0.7f)
                    g[i] = lerp(g[i], 1f - (1f - clamp01(g[i])) * (1f - bg[i]), glow * 0.7f)
                    b[i] = lerp(b[i], 1f - (1f - clamp01(b[i])) * (1f - bb[i]), glow * 0.7f)
                }
            }
            if (bloom > 0f) {
                val br = blurred(r, true); val bg = blurred(g, true); val bb = blurred(b, true)
                for (i in 0 until n) {
                    r[i] += br[i] * bloom * 0.8f; g[i] += bg[i] * bloom * 0.8f; b[i] += bb[i] * bloom * 0.8f
                }
            }
        }
        if (ca > 0f) {
            val srcR = r.copyOf(); val srcB = b.copyOf()
            val maxShift = ca * max(w, h) * 0.012f
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                val dx = (x - w / 2f) / max(1f, w / 2f); val dy = (y - h / 2f) / max(1f, h / 2f)
                val shift = maxShift * sqrt(dx * dx + dy * dy)
                val rx = (x + dx * shift).roundToInt().coerceIn(0, w - 1)
                val ry = (y + dy * shift).roundToInt().coerceIn(0, h - 1)
                val bx = (x - dx * shift).roundToInt().coerceIn(0, w - 1)
                val by = (y - dy * shift).roundToInt().coerceIn(0, h - 1)
                r[i] = srcR[ry * w + rx]; b[i] = srcB[by * w + bx]
            }
        }
        for (y in 0 until h) {
            val ny = if (h > 1) y.toFloat() / (h - 1) else 0.5f
            for (x in 0 until w) {
                val i = y * w + x
                val nx = if (w > 1) x.toFloat() / (w - 1) else 0.5f
                if (leak > 0f) {
                    // Warm leak bleeding from the top-right corner.
                    val d = sqrt((1f - nx).pow(2) + ny.pow(2))
                    val amt = leak * exp(-d * d * 3.2f) * 0.55f
                    r[i] += amt; g[i] += amt * 0.45f; b[i] += amt * 0.12f
                }
                if (vignette != 0f) {
                    val d2 = ((nx - 0.5f) * 2f).pow(2) + ((ny - 0.5f) * 2f).pow(2)
                    val m = (1f - vignette * smoothstep(0.35f, 1.6f, d2)).coerceIn(0.2f, 1.5f)
                    r[i] *= m; g[i] *= m; b[i] *= m
                }
                if (grainAmt > 0.0005f) {
                    val l = clamp01(lumOf(clamp01(r[i]), clamp01(g[i]), clamp01(b[i])))
                    val noise = (hash01(x, y) - 0.5f) * 2f * grainAmt * (0.45f + 0.55f * (1f - l))
                    r[i] += noise; g[i] += noise; b[i] += noise
                }
            }
        }
    }

    // ================= geometry =================

    /**
     * Crop -> rotate (multiples of 90 exact; other angles bilinear into the
     * bounding box) -> straighten (same dimensions, edge-clamped sampling)
     * -> flips. Returns (pixels, width, height).
     */
    fun applyGeometry(pixels: IntArray, w: Int, h: Int, state: EditState): Triple<IntArray, Int, Int> {
        require(w > 0 && h > 0 && pixels.size >= w * h) { "pixels size ${pixels.size} < $w*$h" }
        var cur = pixels.copyOf(w * h); var cw = w; var ch = h

        // Crop (fractions of the original frame).
        val left = clamp01(state.cropLeft); val top = clamp01(state.cropTop)
        val right = clamp01(state.cropRight); val bottom = clamp01(state.cropBottom)
        if (left > 0f || top > 0f || right < 1f || bottom < 1f) {
            val x0 = (left * cw).toInt().coerceIn(0, cw - 1)
            val y0 = (top * ch).toInt().coerceIn(0, ch - 1)
            val x1 = (right * cw).roundToInt().coerceIn(x0 + 1, cw)
            val y1 = (bottom * ch).roundToInt().coerceIn(y0 + 1, ch)
            val nw = x1 - x0; val nh = y1 - y0
            val out = IntArray(nw * nh)
            for (y in 0 until nh) System.arraycopy(cur, (y0 + y) * cw + x0, out, y * nw, nw)
            cur = out; cw = nw; ch = nh
        }

        // Rotation.
        val rot = ((state.rotationDegrees % 360) + 360) % 360
        if (rot != 0) {
            if (rot % 90 == 0) {
                repeat(rot / 90) {
                    val out = IntArray(cw * ch)
                    for (y in 0 until ch) for (x in 0 until cw) {
                        // 90° clockwise: (x,y) -> (ch-1-y, x), new width = ch
                        out[x * ch + (ch - 1 - y)] = cur[y * cw + x]
                    }
                    cur = out; val t = cw; cw = ch; ch = t
                }
            } else {
                val rad = Math.toRadians(rot.toDouble())
                val cosA = abs(cos(rad)); val sinA = abs(sin(rad))
                val nw = max(1, (cw * cosA + ch * sinA).roundToInt())
                val nh = max(1, (cw * sinA + ch * cosA).roundToInt())
                cur = rotateBilinear(cur, cw, ch, nw, nh, rot.toFloat(), clampEdges = false)
                cw = nw; ch = nh
            }
        }

        // Straighten: small angle, keep dimensions.
        if (state.straighten != 0f) {
            cur = rotateBilinear(cur, cw, ch, cw, ch, state.straighten, clampEdges = true)
        }

        if (state.flipH || state.flipV) {
            val out = IntArray(cw * ch)
            for (y in 0 until ch) for (x in 0 until cw) {
                val sx = if (state.flipH) cw - 1 - x else x
                val sy = if (state.flipV) ch - 1 - y else y
                out[y * cw + x] = cur[sy * cw + sx]
            }
            cur = out
        }
        return Triple(cur, cw, ch)
    }

    private fun rotateBilinear(
        src: IntArray, w: Int, h: Int, nw: Int, nh: Int, degrees: Float, clampEdges: Boolean
    ): IntArray {
        val out = IntArray(nw * nh)
        val rad = Math.toRadians(degrees.toDouble())
        val cosA = cos(rad).toFloat(); val sinA = sin(rad).toFloat()
        val cx = (w - 1) / 2f; val cy = (h - 1) / 2f
        val ncx = (nw - 1) / 2f; val ncy = (nh - 1) / 2f
        for (y in 0 until nh) for (x in 0 until nw) {
            val dx = x - ncx; val dy = y - ncy
            // Inverse rotation (clockwise positive in image coordinates).
            var sx = cx + dx * cosA + dy * sinA
            var sy = cy - dx * sinA + dy * cosA
            if (clampEdges) { sx = sx.coerceIn(0f, w - 1f); sy = sy.coerceIn(0f, h - 1f) }
            else if (sx < -0.5f || sy < -0.5f || sx > w - 0.5f || sy > h - 0.5f) {
                out[y * nw + x] = 0; continue
            }
            sx = sx.coerceIn(0f, w - 1f); sy = sy.coerceIn(0f, h - 1f)
            val x0 = sx.toInt(); val y0 = sy.toInt()
            val x1 = min(w - 1, x0 + 1); val y1 = min(h - 1, y0 + 1)
            val fx = sx - x0; val fy = sy - y0
            var argb = 0
            for (shift in intArrayOf(24, 16, 8, 0)) {
                val c00 = (src[y0 * w + x0] shr shift) and 255
                val c10 = (src[y0 * w + x1] shr shift) and 255
                val c01 = (src[y1 * w + x0] shr shift) and 255
                val c11 = (src[y1 * w + x1] shr shift) and 255
                val v = lerp(lerp(c00.toFloat(), c10.toFloat(), fx), lerp(c01.toFloat(), c11.toFloat(), fx), fy)
                argb = argb or (v.roundToInt().coerceIn(0, 255) shl shift)
            }
            out[y * nw + x] = argb
        }
        return out
    }

    // ================= legacy compatibility (Flash Lab 1.0 UI) =================

    /** @deprecated Use [EditState]. Kept so the 1.0 UI compiles during migration. */
    @Deprecated("Use EditState + render()")
    fun process(pixels: IntArray, w: Int, h: Int, filter: FlashFilter, adj: Adjustments): IntArray {
        val state = EditState(
            filterId = filter.name.lowercase(), flashEnabled = true,
            flashPresetId = filter.name.lowercase(), autoFlash = false,
            flashIntensity = adj.flashIntensity, filterStrength = adj.filterStrength,
            exposure = adj.exposure, contrast = adj.contrast, saturation = adj.saturation,
            temperature = adj.temperature, highlights = adj.highlights, shadows = adj.shadows,
            sharpness = adj.sharpness, grain = adj.grain, vignette = adj.vignette
        )
        return render(pixels, w, h, state, null)
    }
}

/** @deprecated Use [EditState]. Values -100..100 except flashIntensity/filterStrength 0..100. */
@Deprecated("Use EditState")
data class Adjustments(
    val exposure: Float = 0f, val contrast: Float = 0f, val saturation: Float = 0f,
    val temperature: Float = 0f, val highlights: Float = 0f, val shadows: Float = 0f,
    val sharpness: Float = 0f, val grain: Float = 0f, val vignette: Float = 0f,
    val flashIntensity: Float = 70f, val filterStrength: Float = 100f
)

/** @deprecated Use [Presets.flashPresets] + [EditState.flashPresetId]. */
@Deprecated("Use Presets.flashPresets")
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
