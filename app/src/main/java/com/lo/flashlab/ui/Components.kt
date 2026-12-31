package com.lo.flashlab.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lo.flashlab.data.ImageLoader
import com.lo.flashlab.engine.EditState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Editor tools, English name + zh-TW label. */
enum class Tool(val en: String, val zh: String, val icon: IconKind) {
    Filters("FILTERS", "濾鏡", IconKind.Layers),
    Flash("FLASH", "閃光", IconKind.Bolt),
    Adjust("ADJUST", "調整", IconKind.Sliders),
    Portrait("PORTRAIT", "人像", IconKind.Face),
    Retouch("RETOUCH", "修復", IconKind.Heal),
    Crop("CROP", "裁切", IconKind.Crop)
}

/**
 * How panels mutate the non-destructive [EditState].
 * [set] = continuous (slider drag, no history), [commitFrom] = push the
 * pre-gesture state onto the undo stack, [applyDiscrete] = push current then set.
 */
class EditOps(
    val state: EditState,
    val set: (EditState) -> Unit,
    val commitFrom: (EditState) -> Unit,
    val applyDiscrete: (EditState) -> Unit
)

fun fmtValue(v: Float, signed: Boolean): String {
    val r = v.roundToInt()
    return if (signed && r > 0) "+$r" else "$r"
}

@Composable
fun SectionTitle(en: String, zh: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(en, color = Lab.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.width(8.dp))
        Text(zh, color = Lab.Faint, fontSize = 11.sp, letterSpacing = 1.sp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Lab.Line))
    }
}

/** Premium minimal slider row: label left, value right, thin white track, tap value to reset. */
@Composable
fun LabSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit = {},
    onReset: (() -> Unit)? = null,
    signed: Boolean = range.start < 0f,
    enabled: Boolean = true
) {
    Column(Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.35f)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Lab.Muted, fontSize = 12.sp, letterSpacing = 0.5.sp)
            Spacer(Modifier.weight(1f))
            Text(
                fmtValue(value, signed),
                color = Lab.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = if (onReset != null && enabled)
                    Modifier.clip(RoundedCornerShape(4.dp)).clickable { onReset() }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                else Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = { if (enabled) onChange(it) },
            onValueChangeFinished = { if (enabled) onFinished() },
            valueRange = range,
            modifier = Modifier.fillMaxWidth().height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = Lab.Accent,
                activeTrackColor = Lab.Accent,
                inactiveTrackColor = Lab.LineHi
            )
        )
    }
}

/** Slider bound to an [EditState] field, with undo commit + tap-value reset. */
@Composable
fun StateSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    ops: EditOps,
    defaultValue: Float = 0f,
    enabled: Boolean = true,
    transform: (EditState, Float) -> EditState
) {
    var gestureStart by remember(label) { mutableStateOf<EditState?>(null) }
    LabSlider(
        label = label, value = value, range = range, enabled = enabled,
        onChange = { v ->
            if (gestureStart == null) gestureStart = ops.state
            ops.set(transform(ops.state, v))
        },
        onFinished = {
            gestureStart?.let { if (it != ops.state) ops.commitFrom(it) }
            gestureStart = null
        },
        onReset = { ops.applyDiscrete(transform(ops.state, defaultValue)) }
    )
}

/** Slider for engine-scale values (-1..1 bipolar or 0..1 unipolar), shown as -100..100 / 0..100. */
@Composable
fun UnitSlider(
    label: String,
    value: Float,
    bipolar: Boolean,
    ops: EditOps,
    defaultValue: Float = 0f,
    enabled: Boolean = true,
    transform: (EditState, Float) -> EditState
) {
    StateSlider(
        label = label,
        value = value * 100f,
        range = if (bipolar) -100f..100f else 0f..100f,
        ops = ops,
        defaultValue = defaultValue * 100f,
        enabled = enabled
    ) { st, v -> transform(st, v / 100f) }
}

@Composable
fun LabChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Lab.Accent else Lab.Surface)
            .border(1.dp, if (selected) Lab.Accent else Lab.Line, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = if (selected) Lab.OnAccent else Lab.Muted,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            letterSpacing = 0.5.sp
        )
    }
}

@Composable
fun IconBtn(
    kind: IconKind,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = Lab.Text,
    enabled: Boolean = true,
    size: Int = 40
) {
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(enabled = enabled) { onClick() }
            .alpha(if (enabled) 1f else 0.28f),
        contentAlignment = Alignment.Center
    ) {
        LabIcon(kind, tint = tint, size = 21.dp)
    }
}

@Composable
fun ToggleRow(label: String, sub: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Lab.Text, fontSize = 14.sp)
            if (sub != null) Text(sub, color = Lab.Faint, fontSize = 11.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Lab.OnAccent,
                checkedTrackColor = Lab.Accent,
                uncheckedThumbColor = Lab.Muted,
                uncheckedTrackColor = Lab.SurfaceHi,
                uncheckedBorderColor = Lab.LineHi
            )
        )
    }
}

@Composable
fun PrimaryButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (enabled) Lab.Accent else Lab.SurfaceHi)
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = if (enabled) Lab.OnAccent else Lab.Faint,
            fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
    }
}

@Composable
fun GhostButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .border(1.dp, Lab.LineHi, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Lab.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
    }
}

/** Load a downscaled bitmap for a content Uri (IO), null while loading / on failure. */
@Composable
fun rememberUriBitmap(uriString: String?, maxDim: Int = 512): Bitmap? {
    val context = LocalContext.current
    val state = produceState<Bitmap?>(initialValue = null, uriString, maxDim) {
        value = if (uriString.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { ImageLoader.loadPreview(context, Uri.parse(uriString), maxDim) }.getOrNull()
        }
    }
    return state.value
}

/** Load a bitmap from a local file path (project thumbnails). */
@Composable
fun rememberFileBitmap(path: String?): Bitmap? {
    val state = produceState<Bitmap?>(initialValue = null, path) {
        value = if (path.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                if (File(path).exists()) BitmapFactory.decodeFile(path) else null
            }.getOrNull()
        }
    }
    return state.value
}

@Composable
fun BitmapOrPlaceholder(bitmap: Bitmap?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    Box(modifier.background(Lab.Surface), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = contentScale)
        } else {
            LabIcon(IconKind.Gallery, tint = Lab.Faint, size = 28.dp)
        }
    }
}

fun Bitmap.toPixels(): IntArray {
    val px = IntArray(width * height)
    getPixels(px, 0, width, 0, 0, width, height)
    return px
}
