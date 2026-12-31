package com.lo.flashlab.engine

/**
 * Complete, serializable edit state. Pure Kotlin, no Android dependencies.
 *
 * Scale convention (canonical): bipolar adjustments are -1..1 (0 = neutral),
 * unipolar amounts are 0..1. For robustness against UIs that use a -100..100
 * slider scale, the engine normalizes any magnitude > 1.5 by dividing by 100
 * (see [normSigned] / [normUnit]), so both conventions render identically.
 * [curvePoints] are x,y pairs in 0..1. HSL map keys: red, orange, yellow,
 * green, aqua, blue, purple, magenta. Color-balance lists are R,G,B shifts.
 */
data class EditState(
    // Filter / flash
    val filterId: String = "none",
    val filterStrength: Float = 1f,
    val flashEnabled: Boolean = false,
    val flashPresetId: String = "ricoh",
    val autoFlash: Boolean = true,
    val flashIntensity: Float = 0.7f,
    val subjectBrightness: Float = 0f,
    val backgroundDarkness: Float = 0.5f,
    val flashTemperature: Float = 0f,
    val highlightStrength: Float = 0.5f,
    val skinProtection: Float = 0.7f,
    val grainAmount: Float = 0f,
    // Light
    val exposure: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val curvePoints: List<Float> = listOf(0f, 0f, 0.25f, 0.25f, 0.5f, 0.5f, 0.75f, 0.75f, 1f, 1f),
    // Color
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val hslHueShift: Map<String, Float> = emptyMap(),
    val hslSatShift: Map<String, Float> = emptyMap(),
    val hslLumShift: Map<String, Float> = emptyMap(),
    val colorBalanceShadows: List<Float> = listOf(0f, 0f, 0f),
    val colorBalanceMid: List<Float> = listOf(0f, 0f, 0f),
    val colorBalanceHigh: List<Float> = listOf(0f, 0f, 0f),
    // Detail
    val sharpness: Float = 0f,
    val clarity: Float = 0f,
    val texture: Float = 0f,
    val noiseReduction: Float = 0f,
    // Effects
    val grain: Float = 0f,
    val vignette: Float = 0f,
    val fade: Float = 0f,
    val glow: Float = 0f,
    val bloom: Float = 0f,
    val lightLeak: Float = 0f,
    val chromaticAberration: Float = 0f,
    // Portrait
    val skinTone: Float = 0f,
    val faceExposure: Float = 0f,
    val backgroundExposure: Float = 0f,
    val skinSmoothing: Float = 0f,
    // Geometry
    val rotationDegrees: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val straighten: Float = 0f,
    val cropAspect: String = "original",
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f
) {
    fun toJson(): String {
        val sb = StringBuilder("{")
        var first = true
        fun raw(name: String, value: String) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(name).append("\":").append(value)
        }
        fun str(name: String, v: String) = raw(name, '"' + escape(v) + '"')
        fun num(name: String, v: Float) = raw(name, fmt(v))
        fun bool(name: String, v: Boolean) = raw(name, v.toString())
        fun list(name: String, v: List<Float>) = raw(name, v.joinToString(",", "[", "]") { fmt(it) })
        fun map(name: String, v: Map<String, Float>) =
            raw(name, v.entries.joinToString(",", "{", "}") { "\"${escape(it.key)}\":${fmt(it.value)}" })

        str("filterId", filterId); num("filterStrength", filterStrength)
        bool("flashEnabled", flashEnabled); str("flashPresetId", flashPresetId)
        bool("autoFlash", autoFlash); num("flashIntensity", flashIntensity)
        num("subjectBrightness", subjectBrightness); num("backgroundDarkness", backgroundDarkness)
        num("flashTemperature", flashTemperature); num("highlightStrength", highlightStrength)
        num("skinProtection", skinProtection); num("grainAmount", grainAmount)
        num("exposure", exposure); num("brightness", brightness); num("contrast", contrast)
        num("highlights", highlights); num("shadows", shadows); num("whites", whites); num("blacks", blacks)
        list("curvePoints", curvePoints)
        num("temperature", temperature); num("tint", tint); num("saturation", saturation); num("vibrance", vibrance)
        map("hslHueShift", hslHueShift); map("hslSatShift", hslSatShift); map("hslLumShift", hslLumShift)
        list("colorBalanceShadows", colorBalanceShadows); list("colorBalanceMid", colorBalanceMid)
        list("colorBalanceHigh", colorBalanceHigh)
        num("sharpness", sharpness); num("clarity", clarity); num("texture", texture)
        num("noiseReduction", noiseReduction)
        num("grain", grain); num("vignette", vignette); num("fade", fade); num("glow", glow)
        num("bloom", bloom); num("lightLeak", lightLeak); num("chromaticAberration", chromaticAberration)
        num("skinTone", skinTone); num("faceExposure", faceExposure)
        num("backgroundExposure", backgroundExposure); num("skinSmoothing", skinSmoothing)
        raw("rotationDegrees", rotationDegrees.toString()); bool("flipH", flipH); bool("flipV", flipV)
        num("straighten", straighten); str("cropAspect", cropAspect)
        num("cropLeft", cropLeft); num("cropTop", cropTop); num("cropRight", cropRight); num("cropBottom", cropBottom)
        return sb.append('}').toString()
    }

    companion object {
        private fun fmt(v: Float): String =
            if (v.isNaN() || v.isInfinite()) "0" else v.toString()

        private fun escape(s: String): String = buildString {
            for (c in s) when (c) {
                '"' -> append("\\\""); '\\' -> append("\\\\")
                '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }

        /** Tolerant: unknown/missing fields fall back to defaults; malformed input -> default state. */
        fun fromJson(json: String): EditState {
            val root = try { JsonParser(json).parse() as? Map<*, *> } catch (e: Exception) { null }
                ?: return EditState()
            fun s(k: String, d: String) = (root[k] as? String) ?: d
            fun f(k: String, d: Float) = ((root[k] as? Number)?.toFloat()) ?: d
            fun b(k: String, d: Boolean) = (root[k] as? Boolean) ?: d
            fun fl(k: String, d: List<Float>): List<Float> {
                val v = root[k] as? List<*> ?: return d
                val out = v.mapNotNull { (it as? Number)?.toFloat() }
                return if (out.size == v.size && out.isNotEmpty()) out else d
            }
            fun fm(k: String): Map<String, Float> {
                val v = root[k] as? Map<*, *> ?: return emptyMap()
                return v.entries.mapNotNull { (key, value) ->
                    val n = (value as? Number)?.toFloat() ?: return@mapNotNull null
                    key.toString() to n
                }.toMap()
            }
            val d = EditState()
            return EditState(
                filterId = s("filterId", d.filterId), filterStrength = f("filterStrength", d.filterStrength),
                flashEnabled = b("flashEnabled", d.flashEnabled), flashPresetId = s("flashPresetId", d.flashPresetId),
                autoFlash = b("autoFlash", d.autoFlash), flashIntensity = f("flashIntensity", d.flashIntensity),
                subjectBrightness = f("subjectBrightness", d.subjectBrightness),
                backgroundDarkness = f("backgroundDarkness", d.backgroundDarkness),
                flashTemperature = f("flashTemperature", d.flashTemperature),
                highlightStrength = f("highlightStrength", d.highlightStrength),
                skinProtection = f("skinProtection", d.skinProtection), grainAmount = f("grainAmount", d.grainAmount),
                exposure = f("exposure", d.exposure), brightness = f("brightness", d.brightness),
                contrast = f("contrast", d.contrast), highlights = f("highlights", d.highlights),
                shadows = f("shadows", d.shadows), whites = f("whites", d.whites), blacks = f("blacks", d.blacks),
                curvePoints = fl("curvePoints", d.curvePoints),
                temperature = f("temperature", d.temperature), tint = f("tint", d.tint),
                saturation = f("saturation", d.saturation), vibrance = f("vibrance", d.vibrance),
                hslHueShift = fm("hslHueShift"), hslSatShift = fm("hslSatShift"), hslLumShift = fm("hslLumShift"),
                colorBalanceShadows = fl("colorBalanceShadows", d.colorBalanceShadows),
                colorBalanceMid = fl("colorBalanceMid", d.colorBalanceMid),
                colorBalanceHigh = fl("colorBalanceHigh", d.colorBalanceHigh),
                sharpness = f("sharpness", d.sharpness), clarity = f("clarity", d.clarity),
                texture = f("texture", d.texture), noiseReduction = f("noiseReduction", d.noiseReduction),
                grain = f("grain", d.grain), vignette = f("vignette", d.vignette), fade = f("fade", d.fade),
                glow = f("glow", d.glow), bloom = f("bloom", d.bloom), lightLeak = f("lightLeak", d.lightLeak),
                chromaticAberration = f("chromaticAberration", d.chromaticAberration),
                skinTone = f("skinTone", d.skinTone), faceExposure = f("faceExposure", d.faceExposure),
                backgroundExposure = f("backgroundExposure", d.backgroundExposure),
                skinSmoothing = f("skinSmoothing", d.skinSmoothing),
                rotationDegrees = ((root["rotationDegrees"] as? Number)?.toInt()) ?: d.rotationDegrees,
                flipH = b("flipH", d.flipH), flipV = b("flipV", d.flipV),
                straighten = f("straighten", d.straighten), cropAspect = s("cropAspect", d.cropAspect),
                cropLeft = f("cropLeft", d.cropLeft), cropTop = f("cropTop", d.cropTop),
                cropRight = f("cropRight", d.cropRight), cropBottom = f("cropBottom", d.cropBottom)
            )
        }
    }
}

/** Normalize a bipolar adjustment: accepts -1..1 or -100..100. */
internal fun normSigned(v: Float): Float =
    (if (kotlin.math.abs(v) > 1.5f) v / 100f else v).coerceIn(-1f, 1f)

/** Normalize a unipolar amount: accepts 0..1 or 0..100. Negative passes through clamped (e.g. vignette lighten). */
internal fun normUnit(v: Float): Float =
    (if (kotlin.math.abs(v) > 1.5f) v / 100f else v).coerceIn(-1f, 1f)

/** Minimal JSON parser (objects, arrays, strings, numbers, booleans, null). */
private class JsonParser(private val s: String) {
    private var i = 0
    fun parse(): Any? { val v = value(); ws(); return v }
    private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
    private fun value(): Any? {
        ws(); if (i >= s.length) return null
        return when (s[i]) {
            '{' -> obj(); '[' -> arr(); '"' -> str()
            't' -> { expect("true"); true }; 'f' -> { expect("false"); false }
            'n' -> { expect("null"); null }; else -> num()
        }
    }
    private fun expect(lit: String) { require(s.startsWith(lit, i)) { "bad literal" }; i += lit.length }
    private fun obj(): Map<String, Any?> {
        val m = LinkedHashMap<String, Any?>(); i++; ws()
        if (i < s.length && s[i] == '}') { i++; return m }
        while (true) {
            ws(); val k = str(); ws(); require(i < s.length && s[i] == ':'); i++
            m[k] = value(); ws()
            if (i < s.length && s[i] == ',') { i++; continue }
            if (i < s.length && s[i] == '}') { i++; return m }
            throw IllegalArgumentException("bad object")
        }
    }
    private fun arr(): List<Any?> {
        val l = ArrayList<Any?>(); i++; ws()
        if (i < s.length && s[i] == ']') { i++; return l }
        while (true) {
            l.add(value()); ws()
            if (i < s.length && s[i] == ',') { i++; continue }
            if (i < s.length && s[i] == ']') { i++; return l }
            throw IllegalArgumentException("bad array")
        }
    }
    private fun str(): String {
        require(i < s.length && s[i] == '"'); i++
        val sb = StringBuilder()
        while (i < s.length) {
            val c = s[i++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (i >= s.length) break
                    when (val e = s[i++]) {
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                        'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                }
                else -> sb.append(c)
            }
        }
        throw IllegalArgumentException("unterminated string")
    }
    private fun num(): Double {
        val start = i
        while (i < s.length && s[i] in "-+0123456789.eE") i++
        require(i > start) { "bad number" }
        return s.substring(start, i).toDouble()
    }
}
