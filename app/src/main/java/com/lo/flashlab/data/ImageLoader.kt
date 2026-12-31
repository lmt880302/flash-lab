package com.lo.flashlab.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Decoding helpers. All functions do blocking IO / CPU work: call them
 * from a background dispatcher, never the main thread.
 *
 * HEIC/HEIF decoding is delegated to the platform decoder
 * (BitmapFactory); whether a given HEIC file decodes depends on the
 * device's HEVC decoder, which is present on most API 29+ devices but
 * is not guaranteed.
 */
object ImageLoader {

    /** App-private directory (under filesDir) holding project thumbnails. */
    const val THUMB_DIR = "thumbs"

    private const val THUMB_MAX_DIM = 512
    private const val THUMB_JPEG_QUALITY = 80

    /**
     * Decodes [uri] downsampled so its longest side is at most [maxDim],
     * with EXIF orientation applied. Sampling happens in the decoder
     * (power-of-two inSampleSize) before a final exact scale, so a huge
     * source never materialises at full size. Returns null on failure.
     */
    fun loadPreview(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val limit = maxDim.coerceAtLeast(1)
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            } ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sampleSize * 2) >= limit) {
                sampleSize *= 2
            }

            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            } ?: return null

            val oriented = applyExifOrientation(context, uri, decoded)
            scaleDownTo(oriented, limit)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /**
     * Decodes [uri] at full resolution with EXIF orientation applied.
     * Used for export; a very large source can still run out of memory,
     * in which case this returns null rather than crashing.
     */
    fun loadFull(context: Context, uri: Uri): Bitmap? {
        return try {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            } ?: return null
            applyExifOrientation(context, uri, decoded)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /**
     * Writes a JPEG thumbnail (longest side <= 512) of [bitmap] into
     * app-private storage and returns its absolute path, or null on
     * failure. The path is what gets stored in ProjectEntity.thumbPath.
     */
    fun saveThumbnail(context: Context, bitmap: Bitmap): String? {
        return try {
            val dir = File(context.filesDir, THUMB_DIR).apply { mkdirs() }
            val file = File(dir, "thumb_${System.currentTimeMillis()}.jpg")
            // Never recycle the caller's bitmap; it is still on screen.
            val thumb = scaleDownTo(bitmap, THUMB_MAX_DIM, recycleInput = false)
            FileOutputStream(file).use { out ->
                thumb.compress(Bitmap.CompressFormat.JPEG, THUMB_JPEG_QUALITY, out)
            }
            if (thumb !== bitmap) thumb.recycle()
            file.absolutePath
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun scaleDownTo(bitmap: Bitmap, maxDim: Int, recycleInput: Boolean = true): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val scale = maxDim.toFloat() / longest
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        if (recycleInput && scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val exif = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input)
            }
        } catch (e: Exception) {
            null
        } ?: return bitmap

        val rotation = exif.rotationDegrees
        val flipped = exif.isFlipped
        if (rotation == 0 && !flipped) return bitmap

        val matrix = Matrix()
        if (flipped) matrix.postScale(-1f, 1f)
        if (rotation != 0) matrix.postRotate(rotation.toFloat())

        return try {
            val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (oriented !== bitmap) bitmap.recycle()
            oriented
        } catch (e: Exception) {
            bitmap
        } catch (e: OutOfMemoryError) {
            bitmap
        }
    }
}
