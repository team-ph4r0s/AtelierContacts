package team.pharos.notes.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Metadata returned after safely storing a note attachment inside app-private storage.
 */
data class SavedAttachmentFile(
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/**
 * Safe attachment storage and URI helper for PharosNotes.
 *
 * All files live strictly beneath `files/attachments/` (matching `file_paths.xml`).
 * Imported photos are decoded with bounded sampling and re-encoded as JPEG to strip
 * all EXIF/GPS/camera metadata. Sketches are persisted as lossless PNGs.
 */
object NoteAttachmentHelper {
    const val MAX_IMAGE_BYTES = 16 * 1024 * 1024
    const val MAX_DIMENSION_PX = 2048

    private const val ATTACHMENTS_ROOT_DIR = "attachments"
    private const val IMAGES_SUBDIR = "images"
    private const val SKETCHES_SUBDIR = "sketches"
    private const val JPEG_QUALITY = 88
    private const val MAX_RAW_DIMENSION_PX = 32_768
    private const val READ_BUFFER_BYTES = 16 * 1024
    private const val MIME_JPEG = "image/jpeg"
    private const val MIME_PNG = "image/png"
    private const val FILE_PROVIDER_SUFFIX = ".fileprovider"

    /**
     * Resolves [relativePath] strictly within `filesDir/attachments/`.
     * Returns `null` for traversal segments, absolute paths, null bytes, backslashes,
     * symlinks escaping the root directory, or any canonicalization failure.
     */
    fun resolveContainedFile(context: Context, relativePath: String): File? {
        if (!isSafeRelativePath(relativePath)) return null
        return runCatching {
            val rootCanonical = attachmentsRoot(context).canonicalFile
            val rootPrefix = rootCanonical.path.let { path ->
                if (path.endsWith(File.separator)) path else path + File.separator
            }
            val candidateCanonical = File(rootCanonical, relativePath).canonicalFile
            if (!candidateCanonical.path.startsWith(rootPrefix)) {
                null
            } else {
                candidateCanonical
            }
        }.getOrNull()
    }

    /**
     * Returns a `FileProvider` content URI for an existing contained attachment file,
     * or `null` if the path is rejected or the file does not exist.
     */
    fun getShareableUri(context: Context, relativePath: String): Uri? {
        val file = resolveContainedFile(context, relativePath) ?: return null
        if (!file.isFile) return null
        return runCatching {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}$FILE_PROVIDER_SUFFIX",
                file,
            )
        }.getOrNull()
    }

    /**
     * Decodes a user-selected photo URI with bounded memory usage, normalizes EXIF
     * orientation, scales down to fit [MAX_DIMENSION_PX], and re-encodes as JPEG (88)
     * so all EXIF/GPS/camera metadata is stripped. Never copies raw source bytes.
     */
    suspend fun copyPhotoStrippingExif(
        context: Context,
        sourceUri: Uri,
    ): Result<SavedAttachmentFile> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        var decoded: Bitmap? = null
        var oriented: Bitmap? = null
        var scaled: Bitmap? = null
        var flattened: Bitmap? = null
        try {
            val scheme = sourceUri.scheme
            require(
                scheme == ContentResolver.SCHEME_CONTENT ||
                    scheme == ContentResolver.SCHEME_ANDROID_RESOURCE
            ) { "Unsupported image URI scheme" }

            val rawBytes = readBoundedBytes(appContext.contentResolver, sourceUri, MAX_IMAGE_BYTES)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            val srcWidth = bounds.outWidth
            val srcHeight = bounds.outHeight
            require(srcWidth > 0 && srcHeight > 0) { "Source URI is not a valid image" }
            require(srcWidth <= MAX_RAW_DIMENSION_PX && srcHeight <= MAX_RAW_DIMENSION_PX) {
                "Image dimensions exceed safe decoding limits"
            }

            val sampleSize = computeInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                ?: throw IllegalArgumentException("Could not decode image")

            val orientation = readExifOrientation(rawBytes)
            oriented = applyExifOrientation(decoded, orientation)

            scaled = scaleDownIfNeeded(oriented, MAX_DIMENSION_PX)
            flattened = flattenAlphaToWhite(scaled)

            val relativePath = "$IMAGES_SUBDIR/${UUID.randomUUID()}.jpg"
            val savedFile = writeBitmapAtomically(
                context = appContext,
                relativePath = relativePath,
                bitmap = flattened,
                format = Bitmap.CompressFormat.JPEG,
                quality = JPEG_QUALITY,
            )
            Result.success(
                SavedAttachmentFile(
                    relativePath = relativePath,
                    mimeType = MIME_JPEG,
                    sizeBytes = savedFile.length(),
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            if (flattened != null && flattened !== scaled) flattened.recycle()
            if (scaled != null && scaled !== oriented) scaled.recycle()
            if (oriented != null && oriented !== decoded) oriented.recycle()
            decoded?.recycle()
        }
    }

    /**
     * Persists a rendered sketch bitmap as a lossless PNG under `files/attachments/sketches/`.
     * Does not recycle the caller-owned [bitmap].
     */
    suspend fun saveSketchBitmap(
        context: Context,
        bitmap: Bitmap,
    ): Result<SavedAttachmentFile> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        var bounded: Bitmap? = null
        try {
            require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
                "Invalid sketch bitmap"
            }
            bounded = scaleDownIfNeeded(bitmap, MAX_DIMENSION_PX)

            val relativePath = "$SKETCHES_SUBDIR/${UUID.randomUUID()}.png"
            val savedFile = writeBitmapAtomically(
                context = appContext,
                relativePath = relativePath,
                bitmap = bounded,
                format = Bitmap.CompressFormat.PNG,
                quality = 100,
            )
            Result.success(
                SavedAttachmentFile(
                    relativePath = relativePath,
                    mimeType = MIME_PNG,
                    sizeBytes = savedFile.length(),
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            if (bounded != null && bounded !== bitmap) bounded.recycle()
        }
    }

    /**
     * Deletes a contained attachment file. Returns `false` if the path escapes containment,
     * does not refer to a regular file, or deletion fails.
     */
    fun deleteAttachmentFile(context: Context, relativePath: String): Boolean {
        val file = resolveContainedFile(context, relativePath) ?: return false
        return runCatching {
            file.isFile && file.delete()
        }.getOrDefault(false)
    }

    private fun attachmentsRoot(context: Context): File =
        File(context.filesDir, ATTACHMENTS_ROOT_DIR)

    private fun isSafeRelativePath(relativePath: String): Boolean {
        if (relativePath.isBlank()) return false
        if (relativePath.contains('\u0000')) return false
        if (relativePath.contains('\\')) return false
        if (relativePath.startsWith('/')) return false
        if (File(relativePath).isAbsolute) return false
        val segments = relativePath.split('/')
        return segments.none { it.isEmpty() || it == "." || it == ".." }
    }

    private fun readBoundedBytes(
        resolver: ContentResolver,
        uri: Uri,
        maxBytes: Int,
    ): ByteArray {
        val input = resolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Could not open image stream")
        input.use { stream ->
            val buffer = ByteArray(READ_BUFFER_BYTES)
            val output = ByteArrayOutputStream(READ_BUFFER_BYTES)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("Image exceeds maximum allowed size")
                }
                output.write(buffer, 0, read)
            }
            if (total == 0) {
                throw IllegalArgumentException("Image stream is empty")
            }
            return output.toByteArray()
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDimension: Int): Int {
        var sampleSize = 1
        while (width / sampleSize > maxDimension || height / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun readExifOrientation(bytes: ByteArray): Int = runCatching {
        ByteArrayInputStream(bytes).use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyExifOrientation(source: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return source
        }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDimension: Int): Bitmap {
        val largest = max(source.width, source.height)
        if (largest <= maxDimension) return source
        val scale = maxDimension.toFloat() / largest.toFloat()
        val targetWidth = (source.width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
    }

    private fun flattenAlphaToWhite(source: Bitmap): Bitmap {
        if (!source.hasAlpha()) return source
        val flattened = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flattened)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, 0f, 0f, null)
        return flattened
    }

    private fun writeBitmapAtomically(
        context: Context,
        relativePath: String,
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        quality: Int,
    ): File {
        val targetFile = resolveContainedFile(context, relativePath)
            ?: throw SecurityException("Attachment path escaped containment")
        val parentDir = targetFile.parentFile
            ?: throw IllegalStateException("Attachment parent directory missing")
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw IllegalStateException("Could not create attachment directory")
        }
        val tempFile = File(parentDir, "${UUID.randomUUID()}.tmp")
        var committed = false
        try {
            FileOutputStream(tempFile).use { out ->
                check(bitmap.compress(format, quality, out)) { "Failed to encode attachment image" }
                out.flush()
            }
            check(tempFile.length() > 0L) { "Encoded attachment file is empty" }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
            }
            val verified = resolveContainedFile(context, relativePath)
                ?: throw SecurityException("Saved attachment escaped containment")
            check(verified.isFile && verified.length() > 0L) { "Saved attachment verification failed" }
            committed = true
            return verified
        } finally {
            if (tempFile.exists()) {
                tempFile.delete()
            }
            if (!committed && targetFile.exists()) {
                targetFile.delete()
            }
        }
    }
}
