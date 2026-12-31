package com.lo.flashlab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lo.flashlab.engine.Analysis
import com.lo.flashlab.engine.EditState
import com.lo.flashlab.engine.Presets
import kotlin.math.abs
import kotlin.math.roundToInt

// ---------------------------------------------------------------- Flash ----

/** Normalize a 0..1 or 0..100 engine value to 0..100 for display. */
fun norm100(v: Float): Float = if (abs(v) <= 1.5f) v * 100f else v

fun sceneZh(scene: String): String = when (scene.lowercase()) {
    "night" -> "夜景 Night"
    "portrait" -> "人像 Portrait"
    "food" -> "食物 Food"
    "landscape" -> "風景 Landscape"
    "indoor" -> "室內 Indoor"
    "bright" -> "明亮 Bright"
    else -> scene
}

@Composable
fun FlashPanel(ops: EditOps, analysis: Analysis?) {
    val s = ops.state
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        // AI analysis summary
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(Lab.Surface).border(1.dp, Lab.Line, RoundedCornerShape(14.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LabIcon(IconKind.Aperture, tint = Lab.Text, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text("AI ANALYSIS", color = Lab.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.width(8.dp))
                Text("場景分析", color = Lab.Faint, fontSize = 11.sp)
            }
            Spacer(Modifier.height(10.dp))
            if (analysis == null) {
                Text("分析中…", color = Lab.Muted, fontSize = 12.sp)
            } else {
                AnalysisRow("場景 Scene", sceneZh(analysis.scene.toString()))
                AnalysisRow("平均亮度 Brightness", "${norm100(analysis.meanLuminance.toFloat()).roundToInt()}%")
                AnalysisRow("高光比例 Highlights", "${norm100(analysis.highlightRatio.toFloat()).roundToInt()}%")
                AnalysisRow("暗部比例 Shadows", "${norm100(analysis.shadowRatio.toFloat()).roundToInt()}%")
                AnalysisRow("色溫 Color Temp", "${analysis.colorTemperatureK.toFloat().roundToInt()} K")
                AnalysisRow(
                    "建議閃光強度 Suggested",
                    "${norm100(analysis.suggestedFlashIntensity.toFloat()).roundToInt()}"
                )
            }
        }

        ToggleRow(
            label = "Auto Flash 智慧閃光",
            sub = "依場景分析自動決定閃光強度",
            checked = s.autoFlash
        ) { on ->
            // Engine scales the manual intensity by scene need when autoFlash
            // is on (0.7 default maps to the suggested intensity).
            ops.applyDiscrete(
                if (on) s.copy(autoFlash = true, flashEnabled = true)
                else s.copy(autoFlash = false)
            )
        }
        ToggleRow(
            label = "Flash 閃光燈",
            sub = "主體補光 · 背景壓暗",
            checked = s.flashEnabled
        ) { on -> ops.applyDiscrete(s.copy(flashEnabled = on)) }

        // 6 camera flash presets
        SectionTitle("CAMERA", "相機閃光預設")
        val flashPresets = remember {
            runCatching { Presets.flashPresets }.getOrDefault(emptyList())
                .ifEmpty {
                    runCatching { Presets.all }.getOrDefault(emptyList())
                        .filter { it.name.contains("flash", true) }.take(6)
                }
        }
        if (flashPresets.isEmpty()) {
            Text("閃光預設載入中或尚無預設", color = Lab.Faint, fontSize = 12.sp)
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                flashPresets.forEach { preset ->
                    LabChip(
                        label = preset.name,
                        selected = s.flashPresetId == preset.id && s.flashEnabled,
                        onClick = {
                            val p = preset.state
                            ops.applyDiscrete(
                                s.copy(
                                    flashEnabled = true,
                                    flashPresetId = preset.id,
                                    flashIntensity = p.flashIntensity,
                                    subjectBrightness = p.subjectBrightness,
                                    backgroundDarkness = p.backgroundDarkness,
                                    flashTemperature = p.flashTemperature,
                                    highlightStrength = p.highlightStrength,
                                    skinProtection = p.skinProtection,
                                    grainAmount = p.grainAmount
                                )
                            )
                        }
                    )
                }
            }
        }

        SectionTitle("FLASH CONTROL", "閃光控制")
        val en = s.flashEnabled
        UnitSlider("Intensity 閃光強度", s.flashIntensity, false, ops, defaultValue = 0.7f, enabled = en) { st, v -> st.copy(flashIntensity = v) }
        UnitSlider("Subject Brightness 主體亮度", s.subjectBrightness, true, ops, enabled = en) { st, v -> st.copy(subjectBrightness = v) }
        UnitSlider("Background Darkness 背景壓暗", s.backgroundDarkness, false, ops, enabled = en) { st, v -> st.copy(backgroundDarkness = v) }
        UnitSlider("Flash Temperature 閃光色溫", s.flashTemperature, true, ops, enabled = en) { st, v -> st.copy(flashTemperature = v) }
        UnitSlider("Highlight Strength 高光強度", s.highlightStrength, false, ops, enabled = en) { st, v -> st.copy(highlightStrength = v) }
        UnitSlider("Skin Protection 膚色保護", s.skinProtection, false, ops, enabled = en) { st, v -> st.copy(skinProtection = v) }
        UnitSlider("Grain 顆粒", s.grainAmount, false, ops, enabled = en) { st, v -> st.copy(grainAmount = v) }
        UnitSlider("Filter Strength 濾鏡強度", s.filterStrength, false, ops, defaultValue = 1f) { st, v -> st.copy(filterStrength = v) }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun AnalysisRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = Lab.Muted, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(value, color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

// --------------------------------------------------------------- Adjust ----

private val HSL_CHANNELS = listOf(
    "red" to "紅", "orange" to "橙", "yellow" to "黃", "green" to "綠",
    "aqua" to "青", "blue" to "藍", "purple" to "紫", "magenta" to "洋紅"
)

@Composable
fun AdjustPanel(ops: EditOps) {
    val s = ops.state
    var hslChannel by remember { mutableStateOf("red") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SectionTitle("LIGHT", "光線")
        UnitSlider("Exposure 曝光", s.exposure, true, ops) { st, v -> st.copy(exposure = v) }
        UnitSlider("Brightness 亮度", s.brightness, true, ops) { st, v -> st.copy(brightness = v) }
        UnitSlider("Contrast 對比", s.contrast, true, ops) { st, v -> st.copy(contrast = v) }
        UnitSlider("Highlights 高光", s.highlights, true, ops) { st, v -> st.copy(highlights = v) }
        UnitSlider("Shadows 陰影", s.shadows, true, ops) { st, v -> st.copy(shadows = v) }
        UnitSlider("Whites 白色", s.whites, true, ops) { st, v -> st.copy(whites = v) }
        UnitSlider("Blacks 黑色", s.blacks, true, ops) { st, v -> st.copy(blacks = v) }

        SectionTitle("TONE CURVE", "曲線 · 拖曳控制點")
        CurveEditor(ops)

        SectionTitle("COLOR", "色彩")
        UnitSlider("Temperature 色溫", s.temperature, true, ops) { st, v -> st.copy(temperature = v) }
        UnitSlider("Tint 色調", s.tint, true, ops) { st, v -> st.copy(tint = v) }
        UnitSlider("Saturation 飽和度", s.saturation, true, ops) { st, v -> st.copy(saturation = v) }
        UnitSlider("Vibrance 自然飽和", s.vibrance, true, ops) { st, v -> st.copy(vibrance = v) }

        SectionTitle("HSL", "色相 / 飽和 / 明度")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HSL_CHANNELS.forEach { (key, zh) ->
                LabChip(zh, selected = hslChannel == key, onClick = { hslChannel = key })
            }
        }
        Spacer(Modifier.height(6.dp))
        UnitSlider("Hue 色相", s.hslHueShift[hslChannel] ?: 0f, true, ops) { st, v ->
            st.copy(hslHueShift = st.hslHueShift + (hslChannel to v))
        }
        UnitSlider("Saturation 飽和", s.hslSatShift[hslChannel] ?: 0f, true, ops) { st, v ->
            st.copy(hslSatShift = st.hslSatShift + (hslChannel to v))
        }
        UnitSlider("Luminance 明度", s.hslLumShift[hslChannel] ?: 0f, true, ops) { st, v ->
            st.copy(hslLumShift = st.hslLumShift + (hslChannel to v))
        }

        SectionTitle("COLOR BALANCE", "色彩平衡")
        ColorBalanceGroup("Shadows 暗部", s.colorBalanceShadows, ops) { st, list ->
            st.copy(colorBalanceShadows = list)
        }
        ColorBalanceGroup("Midtones 中間調", s.colorBalanceMid, ops) { st, list ->
            st.copy(colorBalanceMid = list)
        }
        ColorBalanceGroup("Highlights 亮部", s.colorBalanceHigh, ops) { st, list ->
            st.copy(colorBalanceHigh = list)
        }

        SectionTitle("DETAIL", "細節")
        UnitSlider("Sharpness 銳化", s.sharpness, false, ops) { st, v -> st.copy(sharpness = v) }
        UnitSlider("Clarity 清晰度", s.clarity, true, ops) { st, v -> st.copy(clarity = v) }
        UnitSlider("Texture 紋理", s.texture, true, ops) { st, v -> st.copy(texture = v) }
        UnitSlider("Noise Reduction 降噪", s.noiseReduction, false, ops) { st, v -> st.copy(noiseReduction = v) }

        SectionTitle("EFFECTS", "效果")
        UnitSlider("Grain 顆粒", s.grain, false, ops) { st, v -> st.copy(grain = v) }
        UnitSlider("Vignette 暗角", s.vignette, false, ops) { st, v -> st.copy(vignette = v) }
        UnitSlider("Fade 褪色", s.fade, false, ops) { st, v -> st.copy(fade = v) }
        UnitSlider("Glow 柔光", s.glow, false, ops) { st, v -> st.copy(glow = v) }
        UnitSlider("Bloom 光暈", s.bloom, false, ops) { st, v -> st.copy(bloom = v) }
        UnitSlider("Light Leak 漏光", s.lightLeak, false, ops) { st, v -> st.copy(lightLeak = v) }
        UnitSlider("Chromatic Aberration 色散", s.chromaticAberration, false, ops) { st, v -> st.copy(chromaticAberration = v) }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ColorBalanceGroup(
    title: String,
    values: List<Float>,
    ops: EditOps,
    apply: (EditState, List<Float>) -> EditState
) {
    val padded = List(3) { values.getOrElse(it) { 0f } }
    Text(title, color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
    listOf("R 紅", "G 綠", "B 藍").forEachIndexed { i, label ->
        UnitSlider("$title $label", padded[i], true, ops) { st, v ->
            val cur = padded.toMutableList()
            cur[i] = v
            apply(st, cur)
        }
    }
}

/**
 * Tone curve editor. curvePoints are x,y pairs in 0..1 (engine convention).
 * Drag a point to move it (endpoints keep x = 0 / 1); undo commits on drag end.
 */
@Composable
fun CurveEditor(ops: EditOps) {
    val raw = ops.state.curvePoints
    val points: List<Pair<Float, Float>> =
        if (raw.size >= 4 && raw.size % 2 == 0)
            (raw.indices step 2).map { raw[it].coerceIn(0f, 1f) to raw[it + 1].coerceIn(0f, 1f) }
        else listOf(0f to 0f, 0.25f to 0.25f, 0.5f to 0.5f, 0.75f to 0.75f, 1f to 1f)
    val currentOps by rememberUpdatedState(ops)
    val currentPoints by rememberUpdatedState(points)
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragStartState by remember { mutableStateOf<EditState?>(null) }

    fun writePoints(pts: List<Pair<Float, Float>>) {
        currentOps.set(
            currentOps.state.copy(
                curvePoints = pts.flatMap { listOf(it.first, it.second) }
            )
        )
    }

    Column {
        Canvas(
            Modifier.fillMaxWidth().height(180.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Lab.Surface)
                .border(1.dp, Lab.Line, RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val pts = currentPoints
                            var best = 0
                            var bestDist = Float.MAX_VALUE
                            pts.forEachIndexed { i, (x, y) ->
                                val dx = offset.x - size.width * x
                                val dy = offset.y - size.height * (1f - y)
                                val d = dx * dx + dy * dy
                                if (d < bestDist) { bestDist = d; best = i }
                            }
                            dragIndex = best
                            dragStartState = currentOps.state
                        },
                        onDragEnd = {
                            dragStartState?.let {
                                if (it != currentOps.state) currentOps.commitFrom(it)
                            }
                            dragIndex = -1
                            dragStartState = null
                        },
                        onDragCancel = { dragIndex = -1; dragStartState = null },
                        onDrag = { change, _ ->
                            change.consume()
                            val i = dragIndex
                            val pts = currentPoints
                            if (i in pts.indices) {
                                val ny = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                                val nx = when (i) {
                                    0 -> 0f
                                    pts.size - 1 -> 1f
                                    else -> (change.position.x / size.width).coerceIn(
                                        pts[i - 1].first + 0.02f, pts[i + 1].first - 0.02f
                                    )
                                }
                                val updated = pts.toMutableList()
                                updated[i] = nx to ny
                                writePoints(updated)
                            }
                        }
                    )
                }
        ) {
            val w = size.width
            val h = size.height
            for (i in 1..3) {
                drawLine(Lab.Line, Offset(w * i / 4, 0f), Offset(w * i / 4, h), strokeWidth = 1f)
                drawLine(Lab.Line, Offset(0f, h * i / 4), Offset(w, h * i / 4), strokeWidth = 1f)
            }
            drawLine(Lab.LineHi, Offset(0f, h), Offset(w, 0f), strokeWidth = 1f)
            val path = Path()
            points.forEachIndexed { i, (x, y) ->
                val px = w * x
                val py = h * (1f - y)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(
                path, Lab.Accent,
                style = Stroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            points.forEachIndexed { i, (x, y) ->
                val center = Offset(w * x, h * (1f - y))
                drawCircle(Lab.Accent, radius = if (i == dragIndex) 11f else 8f, center = center)
                drawCircle(Lab.Bg, radius = 3.5f, center = center)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("拖曳控制點調整明暗曲線", color = Lab.Faint, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(50)).clickable {
                    ops.applyDiscrete(
                        ops.state.copy(
                            curvePoints = listOf(
                                0f, 0f, 0.25f, 0.25f, 0.5f, 0.5f, 0.75f, 0.75f, 1f, 1f
                            )
                        )
                    )
                }.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LabIcon(IconKind.Reset, tint = Lab.Muted, size = 14.dp)
                Spacer(Modifier.width(5.dp))
                Text("重設曲線", color = Lab.Muted, fontSize = 11.sp)
            }
        }
    }
}

// ------------------------------------------------------------- Portrait ----

@Composable
fun PortraitPanel(ops: EditOps) {
    val s = ops.state
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SectionTitle("PORTRAIT", "人像")
        UnitSlider("Skin Tone 膚色", s.skinTone, true, ops) { st, v -> st.copy(skinTone = v) }
        UnitSlider("Face Exposure 臉部曝光", s.faceExposure, true, ops) { st, v -> st.copy(faceExposure = v) }
        UnitSlider("Background Exposure 背景曝光", s.backgroundExposure, true, ops) { st, v -> st.copy(backgroundExposure = v) }
        UnitSlider("Skin Smoothing 磨皮", s.skinSmoothing, false, ops) { st, v -> st.copy(skinSmoothing = v) }
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Lab.Surface).border(1.dp, Lab.Line, RoundedCornerShape(12.dp))
                .padding(14.dp)
        ) {
            Text("關於人像遮罩", color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "使用古典影像分析的主體與膚色遮罩（非雲端 AI 人臉辨識），" +
                    "在裝置本機運算，照片不會上傳。遮罩邊緣效果依照片內容而異。",
                color = Lab.Muted, fontSize = 11.sp, lineHeight = 16.sp
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

// -------------------------------------------------------------- Retouch ----

@Composable
fun RetouchPanel(
    brushRadiusFraction: Float,
    onBrushChange: (Float) -> Unit,
    healCount: Int,
    onUndoHeal: () -> Unit,
    onClearHeal: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SectionTitle("SPOT HEAL", "點修復")
        Text(
            "點按預覽圖上的瑕疵位置即可修復。修復模式會固定畫面以確保點按精準。",
            color = Lab.Muted, fontSize = 12.sp, lineHeight = 17.sp
        )
        Spacer(Modifier.height(8.dp))
        LabSlider(
            label = "Brush Size 筆刷大小",
            value = brushRadiusFraction * 100f,
            range = 1f..15f,
            onChange = { onBrushChange(it / 100f) }
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.weight(1f)) {
                GhostButton("復原修復 ($healCount)", onClick = onUndoHeal)
            }
            Box(Modifier.weight(1f)) {
                GhostButton("清除全部修復", onClick = onClearHeal)
            }
        }

        SectionTitle("OBJECT REMOVAL", "物件移除")
        Row(
            Modifier.fillMaxWidth().alpha(0.45f).clip(RoundedCornerShape(12.dp))
                .background(Lab.Surface).border(1.dp, Lab.Line, RoundedCornerShape(12.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LabIcon(IconKind.Heal, tint = Lab.Muted, size = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("智慧物件移除", color = Lab.Text, fontSize = 13.sp)
                Text("需要生成式修復模型，目前版本不提供假效果", color = Lab.Faint, fontSize = 11.sp)
            }
            Box(
                Modifier.clip(RoundedCornerShape(50)).border(1.dp, Lab.LineHi, RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text("尚未支援", color = Lab.Muted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ----------------------------------------------------------------- Crop ----

private val CROP_ASPECTS = listOf(
    "original" to "原圖", "free" to "自由", "1:1" to "1:1", "4:5" to "4:5",
    "3:4" to "3:4", "3:2" to "3:2", "16:9" to "16:9", "9:16" to "9:16"
)

/**
 * Crop panel. The engine crops by the normalized rect
 * (cropLeft/Top/Right/Bottom), so aspect chips compute a centered rect
 * from the photo's aspect ratio; the rect sliders then fine-tune it.
 */
@Composable
fun CropPanel(ops: EditOps, imageAspect: Float) {
    val s = ops.state
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        SectionTitle("ASPECT", "比例")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CROP_ASPECTS.forEach { (value, label) ->
                LabChip(
                    label = label,
                    selected = s.cropAspect.equals(value, ignoreCase = true),
                    onClick = {
                        ops.applyDiscrete(
                            when (value) {
                                "original", "free" -> s.copy(
                                    cropAspect = value,
                                    cropLeft = 0f, cropTop = 0f,
                                    cropRight = 1f, cropBottom = 1f
                                )
                                else -> {
                                    val parts = value.split(":")
                                    val target = (parts[0].toFloatOrNull() ?: 1f) /
                                        (parts.getOrNull(1)?.toFloatOrNull() ?: 1f)
                                    val img = imageAspect.coerceAtLeast(0.01f)
                                    if (img > target) {
                                        val wf = target / img
                                        val inset = (1f - wf) / 2f
                                        s.copy(
                                            cropAspect = value,
                                            cropLeft = inset, cropRight = 1f - inset,
                                            cropTop = 0f, cropBottom = 1f
                                        )
                                    } else {
                                        val hf = img / target
                                        val inset = (1f - hf) / 2f
                                        s.copy(
                                            cropAspect = value,
                                            cropTop = inset, cropBottom = 1f - inset,
                                            cropLeft = 0f, cropRight = 1f
                                        )
                                    }
                                }
                            }
                        )
                    }
                )
            }
        }

        SectionTitle("TRANSFORM", "旋轉與翻轉")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TransformButton(IconKind.Rotate, "旋轉 90°", selected = false, modifier = Modifier.weight(1f)) {
                ops.applyDiscrete(s.copy(rotationDegrees = (s.rotationDegrees + 90) % 360))
            }
            TransformButton(IconKind.FlipH, "水平翻轉", selected = s.flipH, modifier = Modifier.weight(1f)) {
                ops.applyDiscrete(s.copy(flipH = !s.flipH))
            }
            TransformButton(IconKind.FlipV, "垂直翻轉", selected = s.flipV, modifier = Modifier.weight(1f)) {
                ops.applyDiscrete(s.copy(flipV = !s.flipV))
            }
        }
        if (s.rotationDegrees != 0) {
            Spacer(Modifier.height(6.dp))
            Text("目前旋轉 ${s.rotationDegrees}°", color = Lab.Faint, fontSize = 11.sp)
        }

        SectionTitle("STRAIGHTEN", "拉直")
        StateSlider("Straighten 角度", s.straighten, -45f..45f, ops) { st, v -> st.copy(straighten = v) }

        SectionTitle("CROP RECT", "裁切範圍 %")
        StateSlider("Left 左邊界", s.cropLeft * 100f, 0f..90f, ops) { st, v -> st.copy(cropLeft = v / 100f) }
        StateSlider("Top 上邊界", s.cropTop * 100f, 0f..90f, ops) { st, v -> st.copy(cropTop = v / 100f) }
        StateSlider("Right 右邊界", s.cropRight * 100f, 10f..100f, ops, defaultValue = 100f) { st, v -> st.copy(cropRight = v / 100f) }
        StateSlider("Bottom 下邊界", s.cropBottom * 100f, 10f..100f, ops, defaultValue = 100f) { st, v -> st.copy(cropBottom = v / 100f) }

        Spacer(Modifier.height(8.dp))
        GhostButton("重設裁切  RESET CROP", onClick = {
            ops.applyDiscrete(
                s.copy(
                    rotationDegrees = 0, flipH = false, flipV = false, straighten = 0f,
                    cropAspect = "original",
                    cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f
                )
            )
        })
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun TransformButton(
    icon: IconKind, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp))
            .background(if (selected) Lab.Accent else Lab.Surface)
            .border(1.dp, if (selected) Lab.Accent else Lab.Line, RoundedCornerShape(12.dp))
            .clickable { onClick() }.padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LabIcon(icon, tint = if (selected) Lab.OnAccent else Lab.Text, size = 22.dp)
        Spacer(Modifier.height(6.dp))
        Text(label, color = if (selected) Lab.OnAccent else Lab.Muted, fontSize = 11.sp)
    }
}
