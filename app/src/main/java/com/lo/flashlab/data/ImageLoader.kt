package com.lo.flashlab.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import com.lo.flashlab.engine.DecodeMath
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

    /** App-private directory holding imported photo copies. */
    const val IMPORT_DIR = "imports"

    private const val THUMB_MAX_DIM = 512
    private const val THUMB_JPEG_QUALITY = 80

    /**
     * Copies the picked photo into app-private storage and returns a file
     * Uri for it. Photo Picker grants can expire / fail to persist, which
     * made imported photos unreadable later; a private copy always reads.
     * Returns null if the copy fails (caller falls back to the raw Uri).
     */
    fun importCopy(context: Context, uri: Uri): Uri? {
        return try {
            val dir = File(context.filesDir, IMPORT_DIR).apply { mkdirs() }
            val ext = DecodeMath.extensionForMime(context.contentResolver.getType(uri))
            val file = File(dir, "img_${System.currentTimeMillis()}.$ext")
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { ins ->
                FileOutputStream(file).use { out -> ins.copyTo(out, 64 * 1024) }
            }
            if (file.length() <= 0L) { file.delete(); return null }
            Uri.fromFile(file)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Decodes [uri] downsampled so its longest side is at most [maxDim],
     * EXIF orientation applied. Robust order:
     * 1. BitmapFactory with bounds + power-of-two sampling (JPEG/PNG/WEBP).
     * 2. If bounds are unusable (HEIC/WEBP on some devices report -1),
     *    decode anyway and scale after — never give up on bounds alone.
     * 3. ImageDecoder fallback (HEIC/HEIF/AVIF, animated first frame).
     * Returns null only when every decoder fails.
     */
    fun loadPreview(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val limit = maxDim.coerceAtLeast(1)
        decodeWithFactory(context, uri, limit)?.let { return it }
        return decodeWithImageDecoder(context, uri, limit)
    }

    /** Full-resolution decode for export; same decoder fallbacks. */
    fun loadFull(context: Context, uri: Uri): Bitmap? {
        decodeWithFactory(context, uri, Int.MAX_VALUE)?.let { return it }
        return decodeWithImageDecoder(context, uri, Int.MAX_VALUE)
    }

    private fun decodeWithFactory(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                }
            }
            val sample = if (DecodeMath.boundsUsable(bounds.outWidth, bounds.outHeight) &&
                maxDim != Int.MAX_VALUE
            ) DecodeMath.sampleSize(bounds.outWidth, bounds.outHeight, maxDim) else 1
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            } ?: return null
            val oriented = applyExifOrientation(context, uri, decoded)
            if (maxDim == Int.MAX_VALUE) oriented else scaleDownTo(oriented, maxDim)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun decodeWithImageDecoder(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        return try {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                if (maxDim != Int.MAX_VALUE) {
                    val (tw, th) = DecodeMath.targetSize(info.size.width, info.size.height, maxDim)
                    if (tw != info.size.width || th != info.size.height) {
                        decoder.setTargetSize(tw, th)
                    }
                }
            }
            // ImageDecoder output may be HARDWARE-backed on some devices;
            // pixels must be readable, so normalize to ARGB_8888.
            val soft = if (decoded.config == Bitmap.Config.ARGB_8888) decoded
            else decoded.copy(Bitmap.Config.ARGB_8888, false).also {
                if (it !== decoded) decoded.recycle()
            }
            // ImageDecoder already applies EXIF/HEIF orientation; applying
            // it again would double-rotate.
            soft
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
