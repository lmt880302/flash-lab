package com.lo.flashlab.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lo.flashlab.engine.Analysis
import com.lo.flashlab.engine.Analyzer
import com.lo.flashlab.engine.EditState
import com.lo.flashlab.engine.FlashEngine
import com.lo.flashlab.engine.Preset
import com.lo.flashlab.engine.Presets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val FILTER_CATEGORIES = listOf(
    "全部", "收藏", "Ricoh", "Fujifilm", "CCD", "Y2K",
    "Film", "Vintage", "Night", "Portrait", "Food"
)

/** Preserve the user's geometry when a look (preset) is applied. */
fun EditState.withGeometryOf(other: EditState): EditState = copy(
    rotationDegrees = other.rotationDegrees,
    flipH = other.flipH, flipV = other.flipV,
    straighten = other.straighten,
    cropAspect = other.cropAspect,
    cropLeft = other.cropLeft, cropTop = other.cropTop,
    cropRight = other.cropRight, cropBottom = other.cropBottom
)

private fun EditState.geometryReset(): EditState = copy(
    rotationDegrees = 0, flipH = false, flipV = false, straighten = 0f,
    cropLeft = 0f, cropTop = 0f, cropRight = 1f, cropBottom = 1f
)

/**
 * Filters panel — category chips, real thumbnails rendered from the user's own
 * photo with each preset (small bitmap, IO, cached), strength, favorites
 * (SharedPreferences), save-as-custom-preset.
 */
@Composable
fun FilterPanel(
    ops: EditOps,
    sourceBitmap: Bitmap?,
    onSaveCustomPreset: (String) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("flashlab_ui", Context.MODE_PRIVATE) }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet("fav_filters", emptySet())?.toSet() ?: emptySet())
    }
    var category by remember { mutableStateOf("全部") }
    var showSaveDialog by remember { mutableStateOf(false) }

    val allPresets = remember { runCatching { Presets.all }.getOrDefault(emptyList()) }
    val visible = remember(category, allPresets, favorites) {
        when (category) {
            "全部" -> allPresets
            "收藏" -> allPresets.filter { it.id in favorites }
            else -> allPresets.filter {
                it.category.contains(category, ignoreCase = true) ||
                    it.name.contains(category, ignoreCase = true)
            }
        }
    }

    // ---- Real thumbnails: render the user's photo small with each preset ----
    val thumbs = remember { mutableStateMapOf<String, Bitmap>() }
    LaunchedEffect(sourceBitmap, allPresets) {
        val src = sourceBitmap ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val scale = 160f / maxOf(src.width, src.height).coerceAtLeast(1)
                val tw = (src.width * scale).toInt().coerceAtLeast(1)
                val th = (src.height * scale).toInt().coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(src, tw, th, true)
                val pixels = small.toPixels()
                val smallAnalysis: Analysis? =
                    runCatching { Analyzer.analyze(pixels, tw, th) }.getOrNull()
                withContext(Dispatchers.Main) { thumbs["__original__"] = small }
                for (preset in allPresets) {
                    if (thumbs.containsKey(preset.id)) continue
                    runCatching {
                        val rendered = FlashEngine.render(
                            pixels, tw, th, preset.state.geometryReset(), smallAnalysis
                        )
                        val thumbBmp =
                            Bitmap.createBitmap(rendered, tw, th, Bitmap.Config.ARGB_8888)
                        withContext(Dispatchers.Main) { thumbs[preset.id] = thumbBmp }
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        // Category chips
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FILTER_CATEGORIES.forEach { cat ->
                LabChip(cat, selected = category == cat, onClick = { category = cat })
            }
        }
        Spacer(Modifier.height(14.dp))

        if (allPresets.isEmpty()) {
            Text("濾鏡預設載入中或尚無預設", color = Lab.Faint, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
        } else if (visible.isEmpty()) {
            Text(
                if (category == "收藏") "尚無收藏 — 點濾鏡右上角星號加入收藏" else "此分類尚無預設",
                color = Lab.Faint, fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
        }

        // Thumbnail strip: Original first, then presets
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FilterThumb(
                label = "ORIGINAL",
                sub = "原圖",
                bitmap = thumbs["__original__"],
                selected = ops.state.filterId.isNullOrBlank() || ops.state.filterId == "none",
                favorite = false,
                showStar = false,
                onClick = {
                    ops.applyDiscrete(
                        EditState().withGeometryOf(ops.state)
                            .copy(filterStrength = ops.state.filterStrength)
                    )
                },
                onToggleFavorite = {}
            )
            visible.forEach { preset ->
                FilterThumb(
                    label = preset.name,
                    sub = preset.category,
                    bitmap = thumbs[preset.id],
                    selected = ops.state.filterId == preset.id,
                    favorite = preset.id in favorites,
                    showStar = true,
                    onClick = {
                        ops.applyDiscrete(
                            preset.state.withGeometryOf(ops.state)
                                .copy(filterStrength = ops.state.filterStrength)
                        )
                    },
                    onToggleFavorite = {
                        favorites = if (preset.id in favorites) favorites - preset.id
                        else favorites + preset.id
                        prefs.edit().putStringSet("fav_filters", favorites).apply()
                    }
                )
            }
        }

        val selectedPreset: Preset? = allPresets.firstOrNull { it.id == ops.state.filterId }
        if (selectedPreset != null && selectedPreset.description.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(selectedPreset.description, color = Lab.Faint, fontSize = 11.sp)
        }

        Spacer(Modifier.height(6.dp))
        UnitSlider(
            label = "Filter Strength 濾鏡強度",
            value = ops.state.filterStrength,
            bipolar = false,
            ops = ops, defaultValue = 1f
        ) { s, v -> s.copy(filterStrength = v) }

        Spacer(Modifier.height(8.dp))
        GhostButton("儲存為自訂預設  SAVE PRESET", onClick = { showSaveDialog = true })
        Spacer(Modifier.height(16.dp))
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = Lab.Surface,
            title = { Text("儲存自訂預設", color = Lab.Text) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("預設名稱") }, singleLine = true
                )
            },
            confirmButton = {
                Text(
                    "儲存", color = Lab.Text, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        if (name.isNotBlank()) onSaveCustomPreset(name.trim())
                        showSaveDialog = false
                    }.padding(8.dp)
                )
            },
            dismissButton = {
                Text(
                    "取消", color = Lab.Muted,
                    modifier = Modifier.clickable { showSaveDialog = false }.padding(8.dp)
                )
            }
        )
    }
}

@Composable
private fun FilterThumb(
    label: String,
    sub: String,
    bitmap: Bitmap?,
    selected: Boolean,
    favorite: Boolean,
    showStar: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            BitmapOrPlaceholder(
                bitmap,
                Modifier.size(width = 84.dp, height = 104.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(
                        if (selected) 2.dp else 1.dp,
                        if (selected) Lab.Accent else Lab.Line,
                        RoundedCornerShape(10.dp)
                    )
                    .clickable { onClick() }
            )
            if (showStar) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp)
                        .clip(CircleShape).background(Lab.Bg.copy(alpha = 0.6f))
                        .clickable { onToggleFavorite() },
                    contentAlignment = Alignment.Center
                ) {
                    LabIcon(
                        if (favorite) IconKind.StarFilled else IconKind.Star,
                        tint = if (favorite) Lab.Text else Lab.Muted, size = 14.dp
                    )
                }
            }
            if (selected) {
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(5.dp).size(20.dp)
                        .clip(CircleShape).background(Lab.Accent),
                    contentAlignment = Alignment.Center
                ) {
                    LabIcon(IconKind.Check, tint = Lab.OnAccent, size = 12.dp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label, color = if (selected) Lab.Text else Lab.Muted,
            fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            letterSpacing = 0.5.sp, maxLines = 1
        )
        Text(sub, color = Lab.Faint, fontSize = 9.sp, maxLines = 1)
    }
}
