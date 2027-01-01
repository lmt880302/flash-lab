package com.lo.flashlab.ui

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaCodecList
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lo.flashlab.data.Exporter
import com.lo.flashlab.data.ImageLoader
import com.lo.flashlab.data.ProjectRepository
import com.lo.flashlab.engine.Analysis
import com.lo.flashlab.engine.Analyzer
import com.lo.flashlab.engine.EditState
import com.lo.flashlab.engine.FlashEngine
import com.lo.flashlab.engine.SpotHeal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** AI analysis cached per photo for the process lifetime. */
private object AnalysisCache {
    val map = mutableMapOf<String, Analysis>()
}

private class SourceImage(val bitmap: Bitmap, val pixels: IntArray, val w: Int, val h: Int)

/**
 * Editor — non-destructive [EditState], undo/redo stacks, debounced preview
 * rendering (~1080px, IO dispatcher, stale renders cancelled by effect key),
 * pinch zoom/pan, press-hold compare, spot heal, export + project save.
 */
@Composable
fun EditorScreen(
    uriString: String,
    initialState: EditState,
    initialTool: Tool,
    repository: ProjectRepository,
    onBack: () -> Unit,
    onProjectSaved: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var state by remember(uriString) { mutableStateOf(initialState) }
    val undoStack = remember(uriString) { mutableStateListOf<EditState>() }
    val redoStack = remember(uriString) { mutableStateListOf<EditState>() }
    var tool by remember(uriString) { mutableStateOf(initialTool) }

    var source by remember(uriString) { mutableStateOf<SourceImage?>(null) }
    var loadFailed by remember(uriString) { mutableStateOf(false) }
    var analysis by remember(uriString) { mutableStateOf<Analysis?>(AnalysisCache.map[uriString]) }
    var rendered by remember(uriString) { mutableStateOf<Bitmap?>(null) }
    var originalGeo by remember(uriString) { mutableStateOf<Bitmap?>(null) }
    var rendering by remember(uriString) { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }

    var healedPixels by remember(uriString) { mutableStateOf<IntArray?>(null) }
    val healHistory = remember(uriString) { mutableStateListOf<IntArray?>() }
    var healVersion by remember(uriString) { mutableIntStateOf(0) }
    var brushFraction by remember { mutableFloatStateOf(0.045f) }
    // Normalized heal strokes, replayed at full resolution on export.
    val healOps = remember(uriString) { mutableStateListOf<Triple<Float, Float, Float>>() }

    var showExport by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }

    // ---- pinch zoom / pan ----
    var scale by remember(uriString) { mutableFloatStateOf(1f) }
    var offset by remember(uriString) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 6f)
        offset = if (scale <= 1.01f) Offset.Zero else offset + panChange
    }
    LaunchedEffect(tool) {
        if (tool == Tool.Retouch) { scale = 1f; offset = Offset.Zero }
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    val ops = EditOps(
        state = state,
        set = { state = it },
        commitFrom = { prev ->
            undoStack.add(prev)
            if (undoStack.size > 60) undoStack.removeAt(0)
            redoStack.clear()
        },
        applyDiscrete = { new ->
            if (new != state) {
                undoStack.add(state)
                if (undoStack.size > 60) undoStack.removeAt(0)
                redoStack.clear()
                state = new
            }
        }
    )

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(state)
        state = undoStack.removeAt(undoStack.size - 1)
    }
    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(state)
        state = redoStack.removeAt(redoStack.size - 1)
    }

    BackHandler { onBack() }

    // ---- load preview + analysis (cached per photo) ----
    LaunchedEffect(uriString) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bmp = ImageLoader.loadPreview(context, Uri.parse(uriString), 1080)
                    ?: return@runCatching null
                SourceImage(bmp, bmp.toPixels(), bmp.width, bmp.height)
            }.getOrNull()
        }
        if (loaded == null) {
            loadFailed = true
            toast("照片讀取失敗，請換一張或從相簿重新匯入")
        } else {
            source = loaded
            if (analysis == null) {
                val a = withContext(Dispatchers.IO) {
                    runCatching { Analyzer.analyze(loaded.pixels, loaded.w, loaded.h) }.getOrNull()
                }
                if (a != null) {
                    AnalysisCache.map[uriString] = a
                    analysis = a
                }
            }
        }
    }

    // ---- debounced render; effect restart cancels stale work ----
    LaunchedEffect(state, source, healVersion, analysis) {
        val src = source ?: return@LaunchedEffect
        delay(50)
        rendering = true
        try {
            val base = healedPixels ?: src.pixels
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val px = FlashEngine.render(base, src.w, src.h, state, analysis)
                    val (gx, gw, gh) = FlashEngine.applyGeometry(px, src.w, src.h, state)
                    val bmp = Bitmap.createBitmap(gx, gw, gh, Bitmap.Config.ARGB_8888)
                    val (ox, ow, oh) = FlashEngine.applyGeometry(base, src.w, src.h, state)
                    val orig = Bitmap.createBitmap(ox, ow, oh, Bitmap.Config.ARGB_8888)
                    bmp to orig
                }.getOrNull()
            }
            if (result != null) {
                rendered = result.first
                originalGeo = result.second
            }
        } finally {
            rendering = false
        }
    }

    // ---- session autosave (debounced) ----
    LaunchedEffect(state) {
        delay(900)
        runCatching { repository.saveSession(uriString, state.toJson()) }
    }

    fun healAt(tap: Offset, boxW: Int, boxH: Int) {
        val src = source ?: return
        val disp = rendered ?: src.bitmap
        val imgAspect = disp.width.toFloat() / disp.height.coerceAtLeast(1)
        val boxAspect = boxW.toFloat() / boxH.coerceAtLeast(1)
        val dispW: Float
        val dispH: Float
        if (imgAspect > boxAspect) {
            dispW = boxW.toFloat(); dispH = boxW / imgAspect
        } else {
            dispH = boxH.toFloat(); dispW = boxH * imgAspect
        }
        val left = (boxW - dispW) / 2f
        val top = (boxH - dispH) / 2f
        val nx = ((tap.x - left) / dispW).coerceIn(0f, 1f)
        val ny = ((tap.y - top) / dispH).coerceIn(0f, 1f)
        val cx = (nx * (src.w - 1)).toInt()
        val cy = (ny * (src.h - 1)).toInt()
        val radius = (brushFraction * minOf(src.w, src.h)).toInt().coerceAtLeast(4)
        scope.launch {
            val before = healedPixels
            val base = (healedPixels ?: src.pixels).copyOf()
            val healed = withContext(Dispatchers.IO) {
                runCatching { SpotHeal.heal(base, src.w, src.h, cx, cy, radius) }.getOrNull()
            }
            if (healed != null) {
                healHistory.add(before)
                healOps.add(Triple(nx, ny, brushFraction))
                healedPixels = healed
                healVersion++
            } else {
                toast("修復失敗")
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Lab.Bg).statusBarsPadding()) {
        // ---- Top bar ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconBtn(IconKind.Back, "返回", onClick = onBack)
            IconBtn(IconKind.Undo, "復原", onClick = { undo() }, enabled = undoStack.isNotEmpty())
            IconBtn(IconKind.Redo, "重做", onClick = { redo() }, enabled = redoStack.isNotEmpty())
            Spacer(Modifier.weight(1f))
            // Press-and-hold compare
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(50))
                    .background(if (comparing) Lab.Accent else Lab.Bg)
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            comparing = true
                            tryAwaitRelease()
                            comparing = false
                        })
                    },
                contentAlignment = Alignment.Center
            ) {
                LabIcon(
                    IconKind.Compare,
                    tint = if (comparing) Lab.OnAccent else Lab.Text, size = 21.dp
                )
            }
            IconBtn(IconKind.Save, "儲存專案", onClick = { showSave = true })
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(Lab.Accent)
                    .clickable { showExport = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("匯出 EXPORT", color = Lab.OnAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            Spacer(Modifier.width(8.dp))
        }

        // ---- Preview ----
        Box(
            Modifier.fillMaxWidth().weight(1f).background(Lab.BgSoft)
                .transformable(transformState, enabled = tool != Tool.Retouch)
                .pointerInput(tool, source) {
                    detectTapGestures(
                        onDoubleTap = { scale = 1f; offset = Offset.Zero },
                        onTap = { tap ->
                            if (tool == Tool.Retouch) healAt(tap, size.width, size.height)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            val shown = if (comparing) (originalGeo ?: source?.bitmap) else (rendered ?: source?.bitmap)
            when {
                loadFailed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    LabIcon(IconKind.Gallery, tint = Lab.Faint, size = 44.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("無法讀取這張照片", color = Lab.Muted, fontSize = 14.sp)
                    Text("請返回後從相簿重新匯入這張照片", color = Lab.Faint, fontSize = 11.sp)
                    Spacer(Modifier.height(16.dp))
                    Box(Modifier.width(160.dp)) { GhostButton("返回 BACK", onClick = onBack) }
                }
                shown == null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Lab.Accent, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("載入照片中…", color = Lab.Muted, fontSize = 12.sp, letterSpacing = 2.sp)
                }
                else -> Image(
                    bitmap = shown.asImageBitmap(),
                    contentDescription = "編輯預覽",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().graphicsLayer(
                        scaleX = scale, scaleY = scale,
                        translationX = offset.x, translationY = offset.y
                    )
                )
            }

            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp)) {
              androidx.compose.animation.AnimatedVisibility(
                visible = comparing,
                enter = fadeIn(), exit = fadeOut()
              ) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Lab.Bg.copy(alpha = 0.75f))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("ORIGINAL 原圖", color = Lab.Text, fontSize = 11.sp, letterSpacing = 2.sp)
                }
              }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(14.dp)) {
              androidx.compose.animation.AnimatedVisibility(
                visible = scale > 1.05f && tool != Tool.Retouch,
                enter = fadeIn(), exit = fadeOut()
              ) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Lab.Bg.copy(alpha = 0.75f))
                        .clickable { scale = 1f; offset = Offset.Zero }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("${(scale * 100).toInt()}% · 點按還原", color = Lab.Text, fontSize = 11.sp)
                }
              }
            }
            if (tool == Tool.Retouch && source != null) {
                Box(
                    Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                        .clip(RoundedCornerShape(50)).background(Lab.Bg.copy(alpha = 0.75f))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text("點按瑕疵位置修復", color = Lab.Text, fontSize = 11.sp, letterSpacing = 1.sp)
                }
            }
            if (rendering) {
                LinearProgressIndicator(
                    color = Lab.Accent, trackColor = Lab.Line,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp)
                )
            }
        }

        // ---- Tool panel ----
        Column(Modifier.fillMaxWidth().background(Lab.Bg)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(tool.en, color = Lab.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.width(8.dp))
                Text(tool.zh, color = Lab.Faint, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .clickable {
                                if (tool == Tool.Retouch) {
                                    healedPixels = null
                                    healHistory.clear()
                                    healOps.clear()
                                    healVersion++
                                } else {
                                    ops.applyDiscrete(resetToolState(tool, state))
                                }
                            }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LabIcon(IconKind.Reset, tint = Lab.Muted, size = 14.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("重設此工具", color = Lab.Muted, fontSize = 11.sp)
                }
            }
            Box(
                Modifier.fillMaxWidth().heightIn(max = 330.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Crossfade(targetState = tool, label = "toolPanel") { current ->
                    when (current) {
                        Tool.Filters -> FilterPanel(
                            ops = ops,
                            sourceBitmap = source?.bitmap,
                            onSaveCustomPreset = { name ->
                                scope.launch {
                                    runCatching { repository.savePreset(name, state.toJson()) }
                                        .onSuccess { toast("已儲存預設「$name」") }
                                        .onFailure { toast("儲存預設失敗") }
                                }
                            }
                        )
                        Tool.Flash -> FlashPanel(ops, analysis)
                        Tool.Adjust -> AdjustPanel(ops)
                        Tool.Portrait -> PortraitPanel(ops)
                        Tool.Retouch -> RetouchPanel(
                            brushRadiusFraction = brushFraction,
                            onBrushChange = { brushFraction = it },
                            healCount = healHistory.size,
                            onUndoHeal = {
                                if (healHistory.isNotEmpty()) {
                                    healedPixels = healHistory.removeAt(healHistory.size - 1)
                                    if (healOps.isNotEmpty()) {
                                        healOps.removeAt(healOps.size - 1)
                                    }
                                    healVersion++
                                }
                            },
                            onClearHeal = {
                                healedPixels = null
                                healHistory.clear()
                                healOps.clear()
                                healVersion++
                            }
                        )
                        Tool.Crop -> CropPanel(
                            ops,
                            imageAspect = source?.let {
                                it.w.toFloat() / it.h.coerceAtLeast(1)
                            } ?: 1f
                        )
                    }
                }
            }

            // ---- Tool bar ----
            Row(
                Modifier.fillMaxWidth().border(1.dp, Lab.Line)
                    .navigationBarsPadding().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Tool.entries.forEach { t ->
                    val selected = t == tool
                    Column(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .clickable { tool = t }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LabIcon(t.icon, tint = if (selected) Lab.Text else Lab.Faint, size = 23.dp)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            t.zh, color = if (selected) Lab.Text else Lab.Faint,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(
                            Modifier.size(width = 16.dp, height = 2.dp)
                                .background(if (selected) Lab.Accent else Lab.Bg)
                        )
                    }
                }
            }
        }
    }

    if (showExport) {
        ExportDialog(
            uriString = uriString,
            state = state,
            healOps = healOps.toList(),
            repository = repository,
            onDismiss = { showExport = false }
        )
    }
    if (showSave) {
        SaveProjectDialog(
            onDismiss = { showSave = false },
            onSave = { name ->
                showSave = false
                scope.launch {
                    val thumbPath = withContext(Dispatchers.IO) {
                        runCatching {
                            val bmp = rendered ?: source?.bitmap ?: return@runCatching null
                            val dir = File(context.filesDir, "thumbs").apply { mkdirs() }
                            val file = File(dir, "thumb_${System.currentTimeMillis()}.jpg")
                            val scaleF = 360f / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
                            val small = Bitmap.createScaledBitmap(
                                bmp,
                                (bmp.width * scaleF).toInt().coerceAtLeast(1),
                                (bmp.height * scaleF).toInt().coerceAtLeast(1),
                                true
                            )
                            FileOutputStream(file).use { out ->
                                small.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            }
                            file.absolutePath
                        }.getOrNull()
                    }
                    runCatching {
                        repository.saveProject(name, uriString, state.toJson(), thumbPath)
                    }.onSuccess {
                        toast("專案已儲存")
                        onProjectSaved()
                    }.onFailure { toast("儲存專案失敗") }
                }
            }
        )
    }
}

/** Reset only the fields owned by [tool], back to EditState defaults. */
private fun resetToolState(tool: Tool, s: EditState): EditState {
    val d = EditState()
    return when (tool) {
        Tool.Filters -> s.copy(filterId = d.filterId, filterStrength = d.filterStrength)
        Tool.Flash -> s.copy(
            flashEnabled = d.flashEnabled, flashPresetId = d.flashPresetId,
            autoFlash = d.autoFlash, flashIntensity = d.flashIntensity,
            subjectBrightness = d.subjectBrightness,
            backgroundDarkness = d.backgroundDarkness,
            flashTemperature = d.flashTemperature,
            highlightStrength = d.highlightStrength,
            skinProtection = d.skinProtection, grainAmount = d.grainAmount
        )
        Tool.Adjust -> s.copy(
            exposure = d.exposure, brightness = d.brightness, contrast = d.contrast,
            highlights = d.highlights, shadows = d.shadows, whites = d.whites,
            blacks = d.blacks, curvePoints = d.curvePoints,
            temperature = d.temperature, tint = d.tint, saturation = d.saturation,
            vibrance = d.vibrance, hslHueShift = d.hslHueShift,
            hslSatShift = d.hslSatShift, hslLumShift = d.hslLumShift,
            colorBalanceShadows = d.colorBalanceShadows,
            colorBalanceMid = d.colorBalanceMid, colorBalanceHigh = d.colorBalanceHigh,
            sharpness = d.sharpness, clarity = d.clarity, texture = d.texture,
            noiseReduction = d.noiseReduction, grain = d.grain, vignette = d.vignette,
            fade = d.fade, glow = d.glow, bloom = d.bloom, lightLeak = d.lightLeak,
            chromaticAberration = d.chromaticAberration
        )
        Tool.Portrait -> s.copy(
            skinTone = d.skinTone, faceExposure = d.faceExposure,
            backgroundExposure = d.backgroundExposure, skinSmoothing = d.skinSmoothing
        )
        Tool.Retouch -> s
        Tool.Crop -> s.copy(
            rotationDegrees = d.rotationDegrees, flipH = d.flipH, flipV = d.flipV,
            straighten = d.straighten, cropAspect = d.cropAspect,
            cropLeft = d.cropLeft, cropTop = d.cropTop,
            cropRight = d.cropRight, cropBottom = d.cropBottom
        )
    }
}

@Composable
private fun SaveProjectDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember {
        mutableStateOf(
            "FLASH LAB " + SimpleDateFormat("MM/dd HH:mm", Locale.TAIWAN).format(Date())
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Lab.Surface,
        title = { Text("儲存專案", color = Lab.Text) },
        text = {
            Column {
                Text("之後可在首頁「最近專案」重新開啟，繼續非破壞式編輯。", color = Lab.Muted, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("專案名稱") }, singleLine = true
                )
            }
        },
        confirmButton = {
            Text(
                "儲存", color = Lab.Text, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable {
                    onSave(name.ifBlank { "FLASH LAB" })
                }.padding(8.dp)
            )
        },
        dismissButton = {
            Text(
                "取消", color = Lab.Muted,
                modifier = Modifier.clickable { onDismiss() }.padding(8.dp)
            )
        }
    )
}

/** Export dialog: JPG/PNG/HEIC, quality, EXIF keep, progress, share/open after. */
@Composable
private fun ExportDialog(
    uriString: String,
    state: EditState,
    healOps: List<Triple<Float, Float, Float>>,
    repository: ProjectRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf("JPG") }
    var quality by remember { mutableIntStateOf(95) }
    var keepExif by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportedUri by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val heicSupported = remember {
        runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any {
                    it.equals("video/hevc", ignoreCase = true)
                }
            }
        }.getOrDefault(false)
    }

    AlertDialog(
        onDismissRequest = { if (!exporting) onDismiss() },
        containerColor = Lab.Surface,
        title = { Text("匯出照片 EXPORT", color = Lab.Text, letterSpacing = 1.sp) },
        text = {
            Column {
                if (exportedUri == null) {
                    Text("格式 Format", color = Lab.Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("JPG", "PNG", "HEIC").forEach { f ->
                            LabChip(
                                label = if (f == "HEIC" && !heicSupported) "HEIC（不支援）" else f,
                                selected = format == f,
                                onClick = { if (f != "HEIC" || heicSupported) format = f }
                            )
                        }
                    }
                    if (!heicSupported) {
                        Spacer(Modifier.height(6.dp))
                        Text("此裝置未偵測到 HEVC 編碼器，HEIC 尚未支援", color = Lab.Faint, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("品質 Quality", color = Lab.Muted, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(90, 95, 100).forEach { q ->
                            LabChip(
                                label = "$q",
                                selected = quality == q && format != "PNG",
                                onClick = { quality = q }
                            )
                        }
                    }
                    if (format == "PNG") {
                        Spacer(Modifier.height(6.dp))
                        Text("PNG 為無損格式，不需品質設定", color = Lab.Faint, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    ToggleRow(
                        label = "保留 EXIF 資訊",
                        sub = "拍攝時間、相機型號等（位置資訊依系統設定）",
                        checked = keepExif
                    ) { keepExif = it }
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(error ?: "", color = Lab.Danger, fontSize = 12.sp)
                    }
                    if (exporting) {
                        Spacer(Modifier.height(16.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = Lab.Accent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "以原始解析度渲染並匯出中… ${(exportProgress * 100).toInt()}%",
                                color = Lab.Muted, fontSize = 12.sp
                            )
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(50))
                                .background(Lab.Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            LabIcon(IconKind.Check, tint = Lab.OnAccent, size = 18.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("匯出完成", color = Lab.Text, fontWeight = FontWeight.Bold)
                            Text("已儲存至相簿 Pictures / FLASH LAB", color = Lab.Muted, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.weight(1f)) {
                            GhostButton("分享 SHARE", onClick = {
                                val uri = exportedUri ?: return@GhostButton
                                runCatching {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = when (format) {
                                            "PNG" -> "image/png"
                                            "HEIC" -> "image/heic"
                                            else -> "image/jpeg"
                                        }
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "分享照片"))
                                }.onFailure {
                                    Toast.makeText(context, "無法開啟分享", Toast.LENGTH_SHORT).show()
                                }
                            })
                        }
                        Box(Modifier.weight(1f)) {
                            GhostButton("開啟 OPEN", onClick = {
                                val uri = exportedUri ?: return@GhostButton
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(uri, "image/*")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(intent)
                                }.onFailure {
                                    Toast.makeText(context, "無法開啟照片", Toast.LENGTH_SHORT).show()
                                }
                            })
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (exportedUri == null) {
                Text(
                    if (exporting) "匯出中…" else "匯出",
                    color = if (exporting) Lab.Faint else Lab.Text,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(enabled = !exporting) {
                        exporting = true
                        error = null
                        scope.launch {
                            val uri = withContext(Dispatchers.IO) {
                                runCatching {
                                    val full = ImageLoader.loadFull(context, Uri.parse(uriString))
                                        ?: return@runCatching null
                                    var pixels = full.toPixels()
                                    // Replay spot-heal strokes at full resolution.
                                    for ((hnx, hny, hr) in healOps) {
                                        pixels = runCatching {
                                            SpotHeal.heal(
                                                pixels, full.width, full.height,
                                                (hnx * (full.width - 1)).toInt(),
                                                (hny * (full.height - 1)).toInt(),
                                                (hr * minOf(full.width, full.height))
                                                    .toInt().coerceAtLeast(4)
                                            )
                                        }.getOrDefault(pixels)
                                    }
                                    // Full-res analysis only when memory-safe; otherwise
                                    // the engine renders without a precomputed analysis.
                                    val fullAnalysis = if (pixels.size <= 12_000_000) {
                                        runCatching {
                                            Analyzer.analyze(pixels, full.width, full.height)
                                        }.getOrNull()
                                    } else null
                                    val px = FlashEngine.render(
                                        pixels, full.width, full.height, state, fullAnalysis
                                    )
                                    val (gx, gw, gh) = FlashEngine.applyGeometry(
                                        px, full.width, full.height, state
                                    )
                                    val bmp = Bitmap.createBitmap(
                                        gx, gw, gh, Bitmap.Config.ARGB_8888
                                    )
                                    Exporter.export(
                                        context, bmp, format, quality, keepExif,
                                        Uri.parse(uriString)
                                    ) { p -> exportProgress = p }
                                }.getOrNull()
                            }
                            exporting = false
                            if (uri != null) {
                                exportedUri = uri
                                runCatching {
                                    repository.saveSession(uriString, state.toJson())
                                }
                            } else {
                                error = "匯出失敗 — 照片可能過大或格式不支援，請改用 JPG 重試"
                            }
                        }
                    }.padding(8.dp)
                )
            } else {
                Text(
                    "完成", color = Lab.Text, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onDismiss() }.padding(8.dp)
                )
            }
        },
        dismissButton = {
            if (exportedUri == null && !exporting) {
                Text(
                    "取消", color = Lab.Muted,
                    modifier = Modifier.clickable { onDismiss() }.padding(8.dp)
                )
            }
        }
    )
}
