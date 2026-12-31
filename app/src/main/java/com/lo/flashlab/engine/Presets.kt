package com.lo.flashlab.engine

/**
 * A preset is a template [EditState] to merge over the current edit
 * (typically: `state.copy(...)` fields from [Preset.state], or simply use
 * [Preset.state] as the new state). The six camera-flash presets have
 * flashEnabled=true and flashPresetId == id; their independent physical
 * parameters live in [FlashEngine] keyed by that id, and are also mirrored
 * into the template state (curve, saturation, temperature, grain, vignette)
 * so every preset is visibly distinct even before flash simulation.
 */
data class Preset(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val state: EditState
)

object Presets {
    private fun curve(vararg pts: Float) = pts.toList()

    val all: List<Preset> = listOf(
        // ---- Camera flash (6) ----
        Preset("ricoh", "Ricoh Flash", "Ricoh",
            "Hard direct flash, cool whites, deep background falloff, GR-style contrast.",
            EditState(filterId = "ricoh", flashEnabled = true, flashPresetId = "ricoh",
                flashIntensity = 0.78f, backgroundDarkness = 0.62f, flashTemperature = -0.28f,
                highlightStrength = 0.55f, skinProtection = 0.65f, grainAmount = 0.10f,
                contrast = 0.30f, saturation = -0.06f, temperature = -0.14f, sharpness = 0.35f,
                vignette = 0.30f, blacks = -0.18f,
                curvePoints = curve(0f, 0f, 0.25f, 0.20f, 0.5f, 0.50f, 0.75f, 0.80f, 1f, 0.98f))),
        Preset("fujifilm", "Fujifilm Flash", "Fujifilm",
            "Warm film-like flash, gentle falloff, lifted shadows, pleasing skin.",
            EditState(filterId = "fujifilm", flashEnabled = true, flashPresetId = "fujifilm",
                flashIntensity = 0.66f, backgroundDarkness = 0.38f, flashTemperature = 0.30f,
                highlightStrength = 0.68f, skinProtection = 0.85f, grainAmount = 0.16f,
                contrast = 0.12f, saturation = 0.16f, temperature = 0.18f, shadows = 0.22f,
                vignette = 0.16f, fade = 0.08f,
                curvePoints = curve(0f, 0.04f, 0.25f, 0.28f, 0.5f, 0.52f, 0.75f, 0.76f, 1f, 0.97f))),
        Preset("ccd", "CCD Classic", "CCD",
            "Early-2000s compact CCD: punchy saturation, crisp edges, slight color noise.",
            EditState(filterId = "ccd", flashEnabled = true, flashPresetId = "ccd",
                flashIntensity = 0.72f, backgroundDarkness = 0.48f, flashTemperature = 0.06f,
                highlightStrength = 0.45f, skinProtection = 0.55f, grainAmount = 0.26f,
                contrast = 0.22f, saturation = 0.30f, temperature = 0.04f, sharpness = 0.55f,
                texture = 0.25f, vignette = 0.20f,
                curvePoints = curve(0f, 0.01f, 0.25f, 0.23f, 0.5f, 0.52f, 0.75f, 0.78f, 1f, 1f))),
        Preset("y2k", "Y2K Flash", "Y2K",
            "Party-camera blast: blown highlights, heavy grain, dark corners.",
            EditState(filterId = "y2k", flashEnabled = true, flashPresetId = "y2k",
                flashIntensity = 0.95f, backgroundDarkness = 0.78f, flashTemperature = -0.10f,
                highlightStrength = 0.25f, skinProtection = 0.35f, grainAmount = 0.55f,
                contrast = 0.40f, saturation = 0.12f, temperature = -0.06f, sharpness = 0.40f,
                vignette = 0.45f, blacks = -0.25f, chromaticAberration = 0.15f,
                curvePoints = curve(0f, 0f, 0.25f, 0.17f, 0.5f, 0.50f, 0.75f, 0.83f, 1f, 1f))),
        Preset("soft", "Soft Flash", "Portrait",
            "Diffused fill flash: low power, soft highlights, protected skin tones.",
            EditState(filterId = "soft", flashEnabled = true, flashPresetId = "soft",
                flashIntensity = 0.42f, backgroundDarkness = 0.22f, flashTemperature = 0.14f,
                highlightStrength = 0.85f, skinProtection = 0.95f, grainAmount = 0.05f,
                contrast = 0.04f, saturation = 0.04f, temperature = 0.08f, shadows = 0.30f,
                glow = 0.18f, vignette = 0.08f, skinSmoothing = 0.25f,
                curvePoints = curve(0f, 0.05f, 0.25f, 0.29f, 0.5f, 0.53f, 0.75f, 0.74f, 1f, 0.95f))),
        Preset("night", "Night Flash", "Night",
            "Night portrait flash: subject pops, background sinks, ambience kept.",
            EditState(filterId = "night", flashEnabled = true, flashPresetId = "night",
                flashIntensity = 0.85f, backgroundDarkness = 0.88f, flashTemperature = -0.18f,
                highlightStrength = 0.50f, skinProtection = 0.70f, grainAmount = 0.22f,
                contrast = 0.26f, saturation = 0.06f, temperature = -0.10f, sharpness = 0.28f,
                vignette = 0.52f, blacks = -0.22f, backgroundExposure = -0.30f,
                curvePoints = curve(0f, 0f, 0.25f, 0.19f, 0.5f, 0.49f, 0.75f, 0.79f, 1f, 0.99f))),

        // ---- Ricoh ----
        Preset("ricoh-gr", "GR Positive", "Ricoh", "High-contrast positive-film look, deep blacks.",
            EditState(filterId = "ricoh-gr", contrast = 0.42f, saturation = 0.10f, blacks = -0.30f,
                whites = 0.15f, clarity = 0.30f, vignette = 0.25f, temperature = -0.05f,
                curvePoints = curve(0f, 0f, 0.25f, 0.18f, 0.5f, 0.50f, 0.75f, 0.82f, 1f, 1f))),
        Preset("ricoh-bleach", "GR Bleach Bypass", "Ricoh", "Desaturated, silvery, gritty street look.",
            EditState(filterId = "ricoh-bleach", contrast = 0.48f, saturation = -0.55f, clarity = 0.45f,
                texture = 0.35f, grain = 0.30f, blacks = -0.20f, temperature = -0.12f,
                curvePoints = curve(0f, 0.02f, 0.25f, 0.20f, 0.5f, 0.52f, 0.75f, 0.80f, 1f, 0.98f))),

        // ---- Fujifilm ----
        Preset("fuji-classic-neg", "Classic Neg", "Fujifilm", "Hard tonality, muted greens, nostalgic color.",
            EditState(filterId = "fuji-classic-neg", contrast = 0.34f, saturation = -0.12f,
                temperature = 0.06f, tint = -0.06f, grain = 0.22f, shadows = -0.10f,
                hslSatShift = mapOf("green" to -0.35f, "aqua" to -0.20f, "red" to 0.10f),
                curvePoints = curve(0f, 0.03f, 0.25f, 0.22f, 0.5f, 0.50f, 0.75f, 0.78f, 1f, 0.96f))),
        Preset("fuji-velvia", "Velvia Vivid", "Fujifilm", "Landscape slide film: saturated blues and greens.",
            EditState(filterId = "fuji-velvia", contrast = 0.28f, saturation = 0.38f, vibrance = 0.25f,
                clarity = 0.20f, temperature = -0.04f,
                hslSatShift = mapOf("blue" to 0.30f, "green" to 0.28f, "aqua" to 0.20f),
                curvePoints = curve(0f, 0f, 0.25f, 0.21f, 0.5f, 0.51f, 0.75f, 0.79f, 1f, 1f))),
        Preset("fuji-astia", "Astia Soft", "Fujifilm", "Low-contrast portrait film, gentle skin rendering.",
            EditState(filterId = "fuji-astia", contrast = -0.12f, saturation = -0.05f, shadows = 0.25f,
                highlights = -0.25f, temperature = 0.08f, skinSmoothing = 0.20f, fade = 0.10f,
                curvePoints = curve(0f, 0.06f, 0.25f, 0.30f, 0.5f, 0.52f, 0.75f, 0.73f, 1f, 0.94f))),

        // ---- CCD / Y2K ----
        Preset("ccd-cool", "CCD Cool Blue", "CCD", "Cool white balance and cyan shadows of old compacts.",
            EditState(filterId = "ccd-cool", contrast = 0.18f, saturation = 0.18f, temperature = -0.35f,
                tint = -0.10f, sharpness = 0.45f, grain = 0.20f,
                colorBalanceShadows = listOf(-0.10f, 0.05f, 0.25f),
                curvePoints = curve(0f, 0.02f, 0.25f, 0.24f, 0.5f, 0.50f, 0.75f, 0.77f, 1f, 0.99f))),
        Preset("y2k-dateback", "Y2K Dateback", "Y2K", "Orange-date-stamp era: warm cast, crunchy detail.",
            EditState(filterId = "y2k-dateback", contrast = 0.30f, saturation = 0.22f, temperature = 0.28f,
                sharpness = 0.50f, grain = 0.35f, vignette = 0.30f, chromaticAberration = 0.20f,
                curvePoints = curve(0f, 0.01f, 0.25f, 0.20f, 0.5f, 0.51f, 0.75f, 0.80f, 1f, 1f))),

        // ---- Film / Vintage ----
        Preset("film-portra", "Portra 400", "Film", "Soft pastel skin, lifted shadows, fine grain.",
            EditState(filterId = "film-portra", contrast = -0.08f, saturation = -0.08f, temperature = 0.12f,
                shadows = 0.30f, highlights = -0.30f, grain = 0.28f, fade = 0.14f, skinTone = 0.15f,
                curvePoints = curve(0f, 0.07f, 0.25f, 0.31f, 0.5f, 0.53f, 0.75f, 0.74f, 1f, 0.93f))),
        Preset("film-gold", "Kodak Gold", "Film", "Golden-hour warmth, nostalgic consumer film.",
            EditState(filterId = "film-gold", contrast = 0.10f, saturation = 0.20f, temperature = 0.34f,
                tint = 0.08f, grain = 0.32f, vignette = 0.18f, highlights = -0.15f,
                colorBalanceHigh = listOf(0.18f, 0.05f, -0.15f),
                curvePoints = curve(0f, 0.04f, 0.25f, 0.27f, 0.5f, 0.52f, 0.75f, 0.76f, 1f, 0.96f))),
        Preset("film-mono", "Ilford Mono", "Film", "Black-and-white film: strong contrast, silver grain.",
            EditState(filterId = "film-mono", contrast = 0.36f, saturation = -1f, clarity = 0.30f,
                grain = 0.42f, blacks = -0.15f, whites = 0.10f, vignette = 0.28f,
                curvePoints = curve(0f, 0f, 0.25f, 0.19f, 0.5f, 0.50f, 0.75f, 0.81f, 1f, 1f))),
        Preset("vintage-sepia", "Vintage Sepia", "Vintage", "Aged print: sepia cast, faded blacks, soft edges.",
            EditState(filterId = "vintage-sepia", contrast = -0.15f, saturation = -0.45f, temperature = 0.45f,
                fade = 0.45f, grain = 0.30f, vignette = 0.40f, glow = 0.12f,
                colorBalanceMid = listOf(0.22f, 0.08f, -0.20f),
                curvePoints = curve(0f, 0.10f, 0.25f, 0.33f, 0.5f, 0.54f, 0.75f, 0.75f, 1f, 0.92f))),
        Preset("vintage-faded", "Faded Print", "Vintage", "Washed-out snapshot with milky highlights.",
            EditState(filterId = "vintage-faded", contrast = -0.28f, saturation = -0.30f, fade = 0.60f,
                brightness = 0.10f, temperature = 0.10f, grain = 0.18f, lightLeak = 0.15f,
                curvePoints = curve(0f, 0.14f, 0.25f, 0.36f, 0.5f, 0.56f, 0.75f, 0.77f, 1f, 0.94f))),

        // ---- Night / Portrait / Food ----
        Preset("night-neon", "Neon Night", "Night", "Cyberpunk city: teal shadows, magenta highlights, bloom.",
            EditState(filterId = "night-neon", contrast = 0.32f, saturation = 0.30f, temperature = -0.20f,
                tint = 0.25f, bloom = 0.45f, blacks = -0.25f, clarity = 0.25f,
                colorBalanceShadows = listOf(-0.15f, 0.10f, 0.30f),
                colorBalanceHigh = listOf(0.25f, -0.10f, 0.20f),
                curvePoints = curve(0f, 0f, 0.25f, 0.18f, 0.5f, 0.49f, 0.75f, 0.80f, 1f, 1f))),
        Preset("night-city", "City Night", "Night", "Clean night exposure: lifted shadows, controlled highlights.",
            EditState(filterId = "night-city", exposure = 0.18f, shadows = 0.45f, highlights = -0.35f,
                contrast = 0.15f, saturation = 0.10f, noiseReduction = 0.40f, temperature = -0.08f,
                curvePoints = curve(0f, 0.02f, 0.25f, 0.28f, 0.5f, 0.51f, 0.75f, 0.76f, 1f, 0.97f))),
        Preset("portrait-golden", "Golden Portrait", "Portrait", "Warm backlit skin, soft glow, gentle vignette.",
            EditState(filterId = "portrait-golden", temperature = 0.30f, saturation = 0.08f,
                faceExposure = 0.25f, backgroundExposure = -0.15f, skinTone = 0.30f,
                skinSmoothing = 0.35f, glow = 0.30f, vignette = 0.30f, highlights = -0.20f,
                curvePoints = curve(0f, 0.04f, 0.25f, 0.28f, 0.5f, 0.53f, 0.75f, 0.75f, 1f, 0.95f))),
        Preset("portrait-clean", "Clean Portrait", "Portrait", "Neutral skin, bright face, tidy background.",
            EditState(filterId = "portrait-clean", faceExposure = 0.30f, backgroundExposure = -0.20f,
                skinSmoothing = 0.30f, saturation = 0.05f, contrast = 0.08f, sharpness = 0.20f,
                highlights = -0.15f, shadows = 0.15f,
                curvePoints = curve(0f, 0.02f, 0.25f, 0.26f, 0.5f, 0.51f, 0.75f, 0.76f, 1f, 0.98f))),
        Preset("food-warm", "Warm Table", "Food", "Appetizing warmth, rich reds and oranges.",
            EditState(filterId = "food-warm", temperature = 0.22f, saturation = 0.25f, vibrance = 0.20f,
                contrast = 0.15f, clarity = 0.20f, sharpness = 0.30f,
                hslSatShift = mapOf("red" to 0.25f, "orange" to 0.30f, "yellow" to 0.15f),
                curvePoints = curve(0f, 0.01f, 0.25f, 0.24f, 0.5f, 0.52f, 0.75f, 0.77f, 1f, 0.99f))),
        Preset("food-fresh", "Fresh & Bright", "Food", "Bright cafe look: airy whites, fresh greens.",
            EditState(filterId = "food-fresh", exposure = 0.22f, brightness = 0.08f, contrast = -0.10f,
                saturation = 0.12f, temperature = -0.06f, whites = 0.20f, shadows = 0.25f,
                hslSatShift = mapOf("green" to 0.30f, "yellow" to 0.10f),
                curvePoints = curve(0f, 0.05f, 0.25f, 0.30f, 0.5f, 0.54f, 0.75f, 0.78f, 1f, 0.98f)))
    )

    fun byId(id: String): Preset? = all.firstOrNull { it.id == id }

    /** The six camera-flash presets, in UI order. */
    val flashPresets: List<Preset> =
        listOf("ricoh", "fujifilm", "ccd", "y2k", "soft", "night").mapNotNull { byId(it) }
}
