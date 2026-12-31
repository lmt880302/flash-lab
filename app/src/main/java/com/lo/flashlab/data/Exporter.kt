package com.lo.flashlab.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import androidx.heifwriter.HeifWriter
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Writes edited bitmaps to the gallery via MediaStore
 * (Pictures/FLASH LAB). On API 29+ — our minSdk — inserting our own
 * media needs no storage permission.
 */
object Exporter {

    /**
     * Exports [bitmap] and returns the new MediaStore [Uri], or null on
     * failure.
     *
     * [format] is case-insensitive: "JPG"/"JPEG", "PNG", "HEIC"/"HEIF"
     * (anything else falls back to JPEG). [quality] is 1..100 and only
     * affects lossy formats. When [keepExif] is true and [sourceUri] is
     * given, camera/date/GPS/exposure tags are copied from the source
     * (JPEG/PNG only; orientation is reset because the bitmap is already
     * oriented).
     *
     * HEIC encoding uses [HeifWriter] (API 28+; there is no
     * Bitmap.CompressFormat.HEIC) and needs a device HEVC encoder. On
     * devices without one the write fails, in which case this silently
     * retries as JPEG — the returned file then has a .jpg name, which is
     * the visible signal of the fallback.
     *
     * [onProgress], if given, is invoked with values in 0f..1f from a
     * background thread; marshal to the UI thread if your consumer needs
     * it (Compose snapshot state is safe to write from any thread).
     */
    suspend fun export(
        context: Context,
        bitmap: Bitmap,
        format: String,
        quality: Int,
        keepExif: Boolean,
        sourceUri: Uri?,
        onProgress: ((Float) -> Unit)? = null
    ): Uri? = withContext(Dispatchers.IO) {
        onProgress?.invoke(0f)
        val wanted = ExportFormat.from(format)
        val result = try {
            writeToMediaStore(context, bitmap, wanted, quality, keepExif, sourceUri, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (result != null) {
            onProgress?.invoke(1f)
            return@withContext result
        }
        // HEIC is the one format whose encoder is device-dependent:
        // fall back to JPEG instead of failing the whole export.
        if (wanted == ExportFormat.HEIC) {
            val fallback = try {
                writeToMediaStore(
                    context, bitmap, ExportFormat.JPEG, quality, keepExif, sourceUri, onProgress
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (fallback != null) onProgress?.invoke(1f)
            return@withContext fallback
        }
        null
    }

    private fun writeToMediaStore(
        context: Context,
        bitmap: Bitmap,
        format: ExportFormat,
        quality: Int,
        keepExif: Boolean,
        sourceUri: Uri?,
        onProgress: ((Float) -> Unit)?
    ): Uri? {
        val resolver = context.contentResolver
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "FLASH_LAB_${timestamp}_${System.currentTimeMillis() % 1000}.${format.extension}"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FLASH LAB")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val uri = resolver.insert(collection, values) ?: return null

        try {
            onProgress?.invoke(0.1f)
            val written = if (format == ExportFormat.HEIC) {
                writeHeic(context, uri, bitmap, quality.coerceIn(1, 100))
            } else {
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(format.compressFormat!!, quality.coerceIn(1, 100), out)
                } ?: false
            }
            if (!written) {
                resolver.delete(uri, null, null)
                return null
            }
            onProgress?.invoke(0.6f)

            if (keepExif && sourceUri != null && format.supportsExifWrite) {
                // Best effort: a failed EXIF copy must not lose the image.
                runCatching { copyExif(context, sourceUri, uri, bitmap) }
            }
            onProgress?.invoke(0.9f)

            val publish = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            return uri
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    /**
     * Encodes [bitmap] as HEIC via [HeifWriter] into the MediaStore
     * entry. Returns false when the device has no HEVC encoder or the
     * encode fails, so the caller can fall back to JPEG.
     */
    private fun writeHeic(context: Context, uri: Uri, bitmap: Bitmap, quality: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val descriptor = context.contentResolver.openFileDescriptor(uri, "w") ?: return false
        return descriptor.use { pfd ->
            var writer: HeifWriter? = null
            try {
                writer = HeifWriter.Builder(
                    pfd.fileDescriptor, bitmap.width, bitmap.height,
                    HeifWriter.INPUT_MODE_BITMAP
                ).setQuality(quality).setMaxImages(1).build()
                writer.start()
                writer.addBitmap(bitmap)
                writer.stop(10_000)
                true
            } catch (e: Exception) {
                false
            } finally {
                runCatching { writer?.close() }
            }
        }
    }

    private fun copyExif(context: Context, sourceUri: Uri, destUri: Uri, bitmap: Bitmap) {
        val resolver = context.contentResolver
        val source = resolver.openInputStream(sourceUri)?.use { input ->
            ExifInterface(input)
        } ?: return

        resolver.openFileDescriptor(destUri, "rw")?.use { descriptor ->
            val dest = ExifInterface(descriptor.fileDescriptor)
            for (tag in COPIED_TAGS) {
                source.getAttribute(tag)?.let { value -> dest.setAttribute(tag, value) }
            }
            // The bitmap is already orientation-corrected and may be
            // cropped/resized, so these must describe the output, not
            // the source.
            dest.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL.toString()
            )
            dest.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, bitmap.width.toString())
            dest.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, bitmap.height.toString())
            dest.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, bitmap.width.toString())
            dest.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, bitmap.height.toString())
            dest.setAttribute(ExifInterface.TAG_SOFTWARE, "FLASH LAB")
            dest.saveAttributes()
        }
    }

    private enum class ExportFormat(
        val extension: String,
        val mimeType: String,
        /** Null for HEIC, which is encoded with HeifWriter instead. */
        val compressFormat: Bitmap.CompressFormat?,
        val supportsExifWrite: Boolean
    ) {
        JPEG("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG, supportsExifWrite = true),
        PNG("png", "image/png", Bitmap.CompressFormat.PNG, supportsExifWrite = true),
        HEIC("heic", "image/heic", null, supportsExifWrite = false);

        companion object {
            fun from(format: String): ExportFormat = when (format.uppercase(Locale.US)) {
                "PNG" -> PNG
                "HEIC", "HEIF" -> HEIC
                else -> JPEG
            }
        }
    }

    /** Tags carried over when the user opts to keep EXIF. */
    private val COPIED_TAGS = arrayOf(
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_IMAGE_DESCRIPTION
    )
}
