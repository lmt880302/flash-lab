package com.lo.flashlab

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.lo.flashlab.engine.*
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

object ImageIO {
    /** Decode with downsampling to maxDim (preview), EXIF orientation applied. HEIC via platform decoder. */
    fun decode(ctx: Context, uri: Uri, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null
        val rotation = try {
            ctx.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) { 0f }
        if (rotation != 0f) {
            val m = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            if (rotated !== bmp) bmp.recycle(); bmp = rotated
        }
        if (max(bmp.width, bmp.height) > maxDim) {
            val scale = maxDim.toFloat() / max(bmp.width, bmp.height)
            val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
                (bmp.height * scale).toInt().coerceAtLeast(1), true)
            if (scaled !== bmp) bmp.recycle(); bmp = scaled
        }
        return bmp
    }

    fun applyEngine(src: Bitmap, filter: FlashFilter, adj: Adjustments): Bitmap {
        val w = src.width; val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = FlashEngine.process(pixels, w, h, filter, adj)
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    fun rotate(src: Bitmap, degrees: Float): Bitmap {
        val m = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /** Center-crop to aspect w:h (null = original). */
    fun cropAspect(src: Bitmap, aspect: Float?): Bitmap {
        if (aspect == null) return src
        val cur = src.width.toFloat() / src.height
        if (kotlin.math.abs(cur - aspect) < 0.01f) return src
        return if (cur > aspect) {
            val nw = (src.height * aspect).toInt().coerceIn(1, src.width)
            Bitmap.createBitmap(src, (src.width - nw) / 2, 0, nw, src.height)
        } else {
            val nh = (src.width / aspect).toInt().coerceIn(1, src.height)
            Bitmap.createBitmap(src, 0, (src.height - nh) / 2, src.width, nh)
        }
    }

    /**
     * Full-resolution export: re-decode original, re-apply crop/rotate/engine,
     * write JPEG at chosen quality to SAF uri. Optionally copy EXIF tags.
     */
    fun exportFullRes(ctx: Context, srcUri: Uri, destUri: Uri, filter: FlashFilter, adj: Adjustments,
                      rotationDeg: Float, aspect: Float?, quality: Int, keepExif: Boolean): Boolean {
        val full = decode(ctx, srcUri, Int.MAX_VALUE / 2) ?: return false
        var work = full
        if (rotationDeg % 360f != 0f) work = rotate(work, rotationDeg)
        work = cropAspect(work, aspect)
        val result = applyEngine(work, filter, adj)
        val tmp = File(ctx.cacheDir, "flash_export.jpg")
        FileOutputStream(tmp).use { result.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(90, 100), it) }
        if (keepExif) copyExif(ctx, srcUri, tmp)
        ctx.contentResolver.openOutputStream(destUri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            ?: return false
        tmp.delete()
        return true
    }

    private fun copyExif(ctx: Context, srcUri: Uri, dest: File) {
        try {
            val src = ctx.contentResolver.openInputStream(srcUri)?.use { ExifInterface(it) } ?: return
            val dst = ExifInterface(dest.absolutePath)
            val tags = listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
                ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE,
                ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE_REF,
                ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS,
                ExifInterface.TAG_FOCAL_LENGTH)
            for (t in tags) src.getAttribute(t)?.let { dst.setAttribute(t, it) }
            dst.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            dst.saveAttributes()
        } catch (e: Exception) { /* EXIF copy is best-effort */ }
    }
}
