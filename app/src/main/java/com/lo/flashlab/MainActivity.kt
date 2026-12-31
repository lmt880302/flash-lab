package com.lo.flashlab

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lo.flashlab.engine.*
import kotlinx.coroutines.*

private val Bg = Color(0xFF0A0A0A); private val Panel = Color(0xFF161616)
private val Ink = Color(0xFFF5F5F5); private val Dim = Color(0xFF9A9A9A); private val Line = Color(0xFF2A2A2A)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Bg, surface = Panel, onBackground = Ink, onSurface = Ink,
                primary = Ink, onPrimary = Bg)) { Surface(color = Bg) { FlashLabApp() } }
        }
    }
}

@Composable
fun FlashLabApp() {
    val ctx = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var recents by remember { mutableStateOf(RecentStore.load(ctx)) }
    var pendingRecent by remember { mutableStateOf<RecentEdit?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) {
            try { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
            pendingRecent = null; uri = u
        }
    }
    if (uri == null) {
        Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center) {
            Text("FLASH LAB", color = Ink, fontSize = 42.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Text("DIGITAL CAMERA FLASH EDITOR", color = Dim, fontSize = 13.sp, letterSpacing = 3.sp)
            Spacer(Modifier.height(40.dp))
            Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Bg),
                modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("Import Photo", fontSize = 16.sp) }
            Spacer(Modifier.height(36.dp))
            Text("Recent Edits", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            if (recents.isEmpty()) Text("No edits yet", color = Dim, fontSize = 13.sp)
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recents) { e ->
                    var thumb by remember(e.uri) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(e.uri) { withContext(Dispatchers.IO) {
                        thumb = ImageIO.decode(ctx, Uri.parse(e.uri), 240)?.let {
                            ImageIO.applyEngine(it, FlashFilter.byName(e.filter), e.adj) } } }
                    Column(Modifier.width(92.dp).clickable { pendingRecent = e; uri = Uri.parse(e.uri) }) {
                        Box(Modifier.size(92.dp).background(Panel).border(1.dp, Line), Alignment.Center) {
                            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(FlashFilter.byName(e.filter).displayName, color = Dim, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        }
    } else {
        EditorScreen(uri!!, pendingRecent, onBack = { uri = null; recents = RecentStore.load(ctx) })
    }
}

private data class EditState(val filter: FlashFilter, val adj: Adjustments, val rotation: Float, val aspect: Float?)

@Composable
fun EditorScreen(uri: Uri, recent: RecentEdit?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember(uri) { mutableStateOf(
        if (recent != null) EditState(FlashFilter.byName(recent.filter), recent.adj, recent.rotation, recent.aspect)
        else EditState(FlashFilter.RICOH, Adjustments(), 0f, null)) }
    val undoStack = remember(uri) { mutableStateListOf<EditState>() }
    var original by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var preview by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var comparing by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(95f) }
    var keepExif by remember { mutableStateOf(true) }

    fun pushUndo() { undoStack.add(state); if (undoStack.size > 40) undoStack.removeAt(0) }
    fun update(s: EditState, record: Boolean = true) { if (record) pushUndo(); state = s }

    LaunchedEffect(uri) {
        withContext(Dispatchers.IO) { original = ImageIO.decode(ctx, uri, 1280) }
    }
    // Realtime preview: downscaled source, engine on IO, debounced by key change
    LaunchedEffect(original, state) {
        val src = original ?: return@LaunchedEffect
        delay(30)
        withContext(Dispatchers.Default) {
            var work = src
            if (state.rotation % 360f != 0f) work = ImageIO.rotate(work, state.rotation)
            work = ImageIO.cropAspect(work, state.aspect)
            preview = ImageIO.applyEngine(work, state.filter, state.adj)
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/jpeg")) { dest ->
        if (dest != null) {
            busy = true
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    ImageIO.exportFullRes(ctx, uri, dest, state.filter, state.adj,
                        state.rotation, state.aspect, quality.toInt(), keepExif)
                }
                busy = false
                if (ok) RecentStore.save(ctx, RecentEdit(uri.toString(), state.filter.name, state.adj,
                    state.rotation, state.aspect, System.currentTimeMillis()))
                Toast.makeText(ctx, if (ok) "Exported" else "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("‹", color = Ink, fontSize = 26.sp, modifier = Modifier.clickable { onBack() }.padding(end = 14.dp))
            Text("FLASH LAB", color = Ink, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Text("Undo", color = if (undoStack.isEmpty()) Dim else Ink, fontSize = 13.sp,
                modifier = Modifier.clickable(enabled = undoStack.isNotEmpty()) {
                    state = undoStack.removeAt(undoStack.lastIndex) }.padding(8.dp))
            Text("Reset", color = Ink, fontSize = 13.sp, modifier = Modifier.clickable {
                update(EditState(state.filter, Adjustments(), 0f, null)) }.padding(8.dp))
            Text("Export", color = Bg, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(Ink).clickable { showExport = true }
                    .padding(horizontal = 14.dp, vertical = 7.dp))
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)
            .pointerInput(Unit) { detectTapGestures(onPress = {
                comparing = true; tryAwaitRelease(); comparing = false }) }, Alignment.Center) {
            val shown = if (comparing) original else preview
            if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize().padding(10.dp),
                contentScale = ContentScale.Fit)
            else CircularProgressIndicator(color = Ink)
            if (comparing) Text("ORIGINAL", color = Ink, fontSize = 11.sp, letterSpacing = 2.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                    .background(Color(0xAA000000)).padding(horizontal = 10.dp, vertical = 4.dp))
            if (busy) CircularProgressIndicator(color = Ink)
        }
        // Filter strength
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Strength", color = Dim, fontSize = 12.sp, modifier = Modifier.width(64.dp))
            Slider(state.adj.filterStrength, { v -> state = state.copy(adj = state.adj.copy(filterStrength = v)) },
                valueRange = 0f..100f, modifier = Modifier.weight(1f),
                colors = SliderDefaults.colors(thumbColor = Ink, activeTrackColor = Ink, inactiveTrackColor = Line))
            Text(state.adj.filterStrength.toInt().toString(), color = Dim, fontSize = 12.sp)
        }
        // Filter strip with live thumbnails
        LazyRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(FlashFilter.entries) { f ->
                var thumb by remember(uri, f) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(original, f) {
                    val src = original ?: return@LaunchedEffect
                    withContext(Dispatchers.Default) {
                        val small = Bitmap.createScaledBitmap(src, 96,
                            (96f * src.height / src.width).toInt().coerceAtLeast(1), true)
                        thumb = ImageIO.applyEngine(small, f, Adjustments())
                    }
                }
                val selected = state.filter == f
                Column(Modifier.width(78.dp).clickable { update(state.copy(filter = f)) },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(78.dp, 62.dp).background(Panel)
                        .border(if (selected) 2.dp else 1.dp, if (selected) Ink else Line)) {
                        thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(f.displayName, color = if (selected) Ink else Dim, fontSize = 9.sp, maxLines = 1)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("Edit", "Crop", "Rotate", "Compare").forEach { label ->
                Text(label, color = Ink, fontSize = 13.sp, modifier = Modifier.clickable {
                    when (label) {
                        "Edit" -> showEdit = !showEdit
                        "Rotate" -> update(state.copy(rotation = state.rotation + 90f))
                        "Crop" -> {
                            val options = listOf<Float?>(null, 1f, 4f/5f, 3f/4f, 9f/16f, 16f/9f, 3f/2f)
                            val next = options[(options.indexOf(state.aspect) + 1) % options.size]
                            update(state.copy(aspect = next))
                            Toast.makeText(ctx, "Aspect: " + when (next) {
                                null -> "Original"; 1f -> "1:1"; 0.8f -> "4:5"; 0.75f -> "3:4"
                                0.5625f -> "9:16"; 1.7777778f -> "16:9"; else -> "3:2" },
                                Toast.LENGTH_SHORT).show()
                        }
                        "Compare" -> { comparing = !comparing }
                    }
                }.padding(8.dp))
            }
        }
        if (showEdit) {
            Column(Modifier.fillMaxWidth().height(300.dp).background(Panel)
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp)) {
                AdjSlider("Flash Intensity", state.adj.flashIntensity, 0f..100f) { state = state.copy(adj = state.adj.copy(flashIntensity = it)) }
                AdjSlider("Exposure", state.adj.exposure, -100f..100f) { state = state.copy(adj = state.adj.copy(exposure = it)) }
                AdjSlider("Contrast", state.adj.contrast, -100f..100f) { state = state.copy(adj = state.adj.copy(contrast = it)) }
                AdjSlider("Saturation", state.adj.saturation, -100f..100f) { state = state.copy(adj = state.adj.copy(saturation = it)) }
                AdjSlider("Temperature", state.adj.temperature, -100f..100f) { state = state.copy(adj = state.adj.copy(temperature = it)) }
                AdjSlider("Highlights", state.adj.highlights, -100f..100f) { state = state.copy(adj = state.adj.copy(highlights = it)) }
                AdjSlider("Shadows", state.adj.shadows, -100f..100f) { state = state.copy(adj = state.adj.copy(shadows = it)) }
                AdjSlider("Sharpness", state.adj.sharpness, -100f..100f) { state = state.copy(adj = state.adj.copy(sharpness = it)) }
                AdjSlider("Grain", state.adj.grain, 0f..100f) { state = state.copy(adj = state.adj.copy(grain = it)) }
                AdjSlider("Vignette", state.adj.vignette, -100f..100f) { state = state.copy(adj = state.adj.copy(vignette = it)) }
            }
        }
    }
    if (showExport) {
        AlertDialog(onDismissRequest = { showExport = false }, containerColor = Panel,
            title = { Text("Export", color = Ink) },
            text = { Column {
                Text("Original resolution JPEG", color = Dim, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quality", color = Ink, fontSize = 13.sp, modifier = Modifier.width(64.dp))
                    Slider(quality, { quality = it }, valueRange = 90f..100f, modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = Ink, activeTrackColor = Ink, inactiveTrackColor = Line))
                    Text(quality.toInt().toString(), color = Dim, fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Keep EXIF", color = Ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(keepExif, { keepExif = it })
                }
            } },
            confirmButton = { TextButton(onClick = {
                showExport = false
                exportLauncher.launch("FLASH_LAB_${System.currentTimeMillis()}.jpg")
            }) { Text("Export", color = Ink) } },
            dismissButton = { TextButton(onClick = { showExport = false }) { Text("Cancel", color = Dim) } })
    }
}

@Composable
private fun AdjSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Dim, fontSize = 12.sp, modifier = Modifier.width(112.dp))
        Slider(value, onChange, valueRange = range, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Ink, activeTrackColor = Ink, inactiveTrackColor = Line))
        Text(value.toInt().toString(), color = Dim, fontSize = 12.sp, modifier = Modifier.width(34.dp))
    }
}
