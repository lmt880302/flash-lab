package com.lo.flashlab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Unified line icons drawn on Canvas (no material-icons dependency).
 * All glyphs share a 24-unit grid, 1.7-unit round-cap stroke — one visual family.
 */
enum class IconKind {
    Back, Undo, Redo, Compare, Export, Plus, Bolt, Gallery, Star, StarFilled,
    Check, Close, Sliders, Crop, Face, Heal, Layers, Save, Trash, Copy,
    ChevronRight, Rotate, FlipH, FlipV, Reset, Share, Open, Aperture, Folder, Logo
}

@Composable
fun LabIcon(
    kind: IconKind,
    tint: Color = Lab.Text,
    size: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val stroke = Stroke(width = 1.7f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = 1.7f * s, cap = StrokeCap.Round)
        fun path(pts: List<Pair<Float, Float>>, close: Boolean = false, fill: Boolean = false) {
            val path = Path()
            pts.forEachIndexed { i, (x, y) ->
                if (i == 0) path.moveTo(x * s, y * s) else path.lineTo(x * s, y * s)
            }
            if (close) path.close()
            if (fill) drawPath(path, tint) else drawPath(path, tint, style = stroke)
        }
        fun circle(cx: Float, cy: Float, r: Float, fill: Boolean = false) {
            if (fill) drawCircle(tint, r * s, p(cx, cy))
            else drawCircle(tint, r * s, p(cx, cy), style = stroke)
        }
        fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 2f) =
            drawRoundRect(
                tint, topLeft = p(x, y), size = Size(w * s, h * s),
                cornerRadius = CornerRadius(r * s, r * s), style = stroke
            )

        when (kind) {
            IconKind.Back -> path(listOf(15f to 5f, 8f to 12f, 15f to 19f))
            IconKind.ChevronRight -> path(listOf(9f to 5f, 16f to 12f, 9f to 19f))
            IconKind.Undo -> {
                path(listOf(9f to 6f, 4.5f to 10.5f, 9f to 15f))
                path(listOf(4.5f to 10.5f, 14f to 10.5f, 18f to 13.5f, 18f to 19f))
            }
            IconKind.Redo -> {
                path(listOf(15f to 6f, 19.5f to 10.5f, 15f to 15f))
                path(listOf(19.5f to 10.5f, 10f to 10.5f, 6f to 13.5f, 6f to 19f))
            }
            IconKind.Compare -> {
                circle(12f, 12f, 8f)
                drawArc(
                    tint, startAngle = -90f, sweepAngle = 180f, useCenter = true,
                    topLeft = p(4f, 4f), size = Size(16f * s, 16f * s)
                )
            }
            IconKind.Export -> {
                path(listOf(12f to 15f, 12f to 4f))
                path(listOf(7f to 8.5f, 12f to 3.5f, 17f to 8.5f))
                path(listOf(5f to 14f, 5f to 20f, 19f to 20f, 19f to 14f))
            }
            IconKind.Share -> {
                circle(6f, 12f, 2.6f); circle(17.5f, 5.5f, 2.6f); circle(17.5f, 18.5f, 2.6f)
                line(8.4f, 10.8f, 15.2f, 6.7f); line(8.4f, 13.2f, 15.2f, 17.3f)
            }
            IconKind.Open -> {
                path(listOf(9f to 5f, 5f to 5f, 5f to 19f, 19f to 19f, 19f to 15f))
                path(listOf(14f to 5f, 19f to 5f, 19f to 10f))
                line(19f, 5f, 11f, 13f)
            }
            IconKind.Plus -> { line(12f, 5f, 12f, 19f); line(5f, 12f, 19f, 12f) }
            IconKind.Close -> { line(6f, 6f, 18f, 18f); line(18f, 6f, 6f, 18f) }
            IconKind.Check -> path(listOf(5f to 12.5f, 10f to 17.5f, 19f to 7f))
            IconKind.Bolt -> path(
                listOf(13f to 2.5f, 5.5f to 13.5f, 11f to 13.5f, 9.5f to 21.5f, 18.5f to 10f, 12.8f to 10f),
                close = true
            )
            IconKind.Gallery -> {
                rect(3.5f, 4.5f, 17f, 15f)
                circle(8.5f, 9.5f, 1.6f)
                path(listOf(4f to 18f, 10f to 12.5f, 14f to 16f, 17f to 13.5f, 20f to 16.5f))
            }
            IconKind.Star, IconKind.StarFilled -> {
                val pts = mutableListOf<Pair<Float, Float>>()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 8.6f else 3.6f
                    val a = Math.toRadians(-90.0 + i * 36.0)
                    pts += (12f + r * kotlin.math.cos(a).toFloat()) to
                        (12f + r * kotlin.math.sin(a).toFloat())
                }
                path(pts, close = true, fill = kind == IconKind.StarFilled)
            }
            IconKind.Sliders -> {
                line(5f, 7f, 19f, 7f); line(5f, 12f, 19f, 12f); line(5f, 17f, 19f, 17f)
                circle(15f, 7f, 2.2f, fill = true)
                circle(9f, 12f, 2.2f, fill = true)
                circle(16.5f, 17f, 2.2f, fill = true)
            }
            IconKind.Crop -> {
                path(listOf(7f to 3.5f, 7f to 17f, 20.5f to 17f))
                path(listOf(3.5f to 7f, 17f to 7f, 17f to 20.5f))
            }
            IconKind.Face -> {
                circle(12f, 12f, 8.5f)
                circle(8.8f, 10f, 0.9f, fill = true)
                circle(15.2f, 10f, 0.9f, fill = true)
                drawArc(
                    tint, startAngle = 25f, sweepAngle = 130f, useCenter = false,
                    topLeft = p(7.5f, 8f), size = Size(9f * s, 9f * s), style = stroke
                )
            }
            IconKind.Heal -> {
                // bandage / spot-heal wand: circle target + sparkle
                circle(10.5f, 13.5f, 6.5f)
                circle(10.5f, 13.5f, 1.4f, fill = true)
                path(listOf(18.5f to 3.5f, 19.6f to 6.4f, 22.5f to 7.5f, 19.6f to 8.6f, 18.5f to 11.5f, 17.4f to 8.6f, 14.5f to 7.5f, 17.4f to 6.4f), close = true)
            }
            IconKind.Layers -> {
                path(listOf(12f to 4f, 20.5f to 8.5f, 12f to 13f, 3.5f to 8.5f), close = true)
                path(listOf(4.5f to 13.5f, 12f to 17.5f, 19.5f to 13.5f))
                path(listOf(4.5f to 17.5f, 12f to 21.5f, 19.5f to 17.5f))
            }
            IconKind.Save -> {
                path(listOf(5f to 4f, 16f to 4f, 19.5f to 7.5f, 19.5f to 20f, 5f to 20f), close = true)
                rect(8f, 4f, 7f, 5.5f, r = 0.5f)
                rect(8f, 13.5f, 8f, 6.5f, r = 0.5f)
            }
            IconKind.Trash -> {
                line(4.5f, 6.5f, 19.5f, 6.5f)
                path(listOf(9.5f to 6.5f, 9.5f to 4f, 14.5f to 4f, 14.5f to 6.5f))
                path(listOf(6.5f to 6.5f, 7.5f to 20f, 16.5f to 20f, 17.5f to 6.5f))
                line(10f, 10.5f, 10.4f, 16.5f); line(14f, 10.5f, 13.6f, 16.5f)
            }
            IconKind.Copy -> {
                rect(8.5f, 8.5f, 11f, 11f)
                path(listOf(15.5f to 8.5f, 15.5f to 5f, 5f to 5f, 5f to 15.5f, 8.5f to 15.5f))
            }
            IconKind.Rotate -> {
                drawArc(
                    tint, startAngle = -40f, sweepAngle = 290f, useCenter = false,
                    topLeft = p(4.5f, 4.5f), size = Size(15f * s, 15f * s), style = stroke
                )
                path(listOf(19.8f to 3.2f, 19.6f to 8.2f, 14.8f to 7.4f))
            }
            IconKind.FlipH -> {
                line(12f, 4f, 12f, 20f)
                path(listOf(9f to 7f, 4f to 12f, 9f to 17f), close = true)
                path(listOf(15f to 7f, 20f to 12f, 15f to 17f), close = true)
            }
            IconKind.FlipV -> {
                line(4f, 12f, 20f, 12f)
                path(listOf(7f to 9f, 12f to 4f, 17f to 9f), close = true)
                path(listOf(7f to 15f, 12f to 20f, 17f to 15f), close = true)
            }
            IconKind.Reset -> {
                drawArc(
                    tint, startAngle = 140f, sweepAngle = 290f, useCenter = false,
                    topLeft = p(4.5f, 4.5f), size = Size(15f * s, 15f * s), style = stroke
                )
                path(listOf(4.2f to 3.2f, 4.4f to 8.2f, 9.2f to 7.4f))
            }
            IconKind.Aperture -> {
                circle(12f, 12f, 8.5f)
                circle(12f, 12f, 3.2f)
                line(12f, 3.5f, 14.6f, 9.2f); line(19.4f, 8f, 14.8f, 10.6f)
                line(19.4f, 16f, 14.6f, 14.8f); line(12f, 20.5f, 9.4f, 14.8f)
                line(4.6f, 16f, 9.2f, 13.4f); line(4.6f, 8f, 9.4f, 9.2f)
            }
            IconKind.Logo -> {
                // Brand mark: aperture ring + filled bolt (matches launcher icon).
                circle(12f, 12f, 9.5f)
                line(12f, 2.5f, 14.8f, 8f); line(20.2f, 7.2f, 15.2f, 9.8f)
                line(20.2f, 16.8f, 15f, 14.8f); line(12f, 21.5f, 9.2f, 16f)
                line(3.8f, 16.8f, 8.8f, 14.2f); line(3.8f, 7.2f, 9f, 9.2f)
                path(
                    listOf(13.2f to 6.5f, 9.2f to 13f, 11.6f to 13f, 10.6f to 17.5f, 15.2f to 11f, 12.6f to 11f),
                    close = true, fill = true
                )
            }
            IconKind.Folder -> {
                path(listOf(3.5f to 6f, 9.5f to 6f, 11.5f to 8.5f, 20.5f to 8.5f, 20.5f to 18.5f, 3.5f to 18.5f), close = true)
            }
        }
    }
}
