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
import java.io.IOException
import java.nio.file.Files
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable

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
    const val DEFAULT_ORPHAN_GRACE_PERIOD_MS = 10L * 60L * 1000L
    const val DEFAULT_SHARED_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    private const val ATTACHMENTS_ROOT_DIR = "attachments"
    private const val IMAGES_SUBDIR = "images"
    private const val SKETCHES_SUBDIR = "sketches"
    private const val VOICE_SUBDIR = "voice"
    private const val SHARED_CACHE_DIR = "shared"
    private const val JPEG_QUALITY = 88
    private const val MAX_RAW_DIMENSION_PX = 32_768
    private const val MAX_RAW_PIXELS = 64L * 1024L * 1024L
    private const val READ_BUFFER_BYTES = 16 * 1024
    private const val MIME_JPEG = "image/jpeg"
    private const val MIME_PNG = "image/png"
    private const val MIME_OCTET_STREAM = "application/octet-stream"
    private const val FILE_PROVIDER_SUFFIX = ".fileprovider"

    private val ALLOWED_SOURCE_IMAGE_MIMES = setOf(
        MIME_JPEG,
        "image/jpg",
        MIME_PNG,
        "image/webp",
        "image/heic",
        "image/heif",
        "image/bmp",
        "image/gif",
        MIME_OCTET_STREAM,
    )

    private val ALLOWED_DECODED_IMAGE_MIMES = setOf(
        MIME_JPEG,
        MIME_PNG,
        "image/webp",
        "image/heic",
        "image/heif",
        "image/bmp",
        "image/gif",
    )

    /**
     * Resolves [relativePath] strictly within `filesDir/attachments/`.
     * Returns `null` for traversal segments, absolute paths, null bytes, backslashes,
     * symlinks within the attachment directory, symlinks escaping the root directory,
     * or any canonicalization failure.
     */
    fun resolveContainedFile(context: Context, relativePath: String): File? {
        if (!isSafeRelativePath(relativePath)) return null
        return runCatchingCancellable {
            val rawRoot = attachmentsRoot(context)
            if (isSymbolicLinkSafely(rawRoot)) {
                return@runCatchingCancellable null
            }
            val rootCanonical = rawRoot.canonicalFile
            if (hasSymlinkSegmentInside(rootCanonical, relativePath)) {
                return@runCatchingCancellable null
            }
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
     * Resolves a voice memo path strictly within `filesDir/attachments/voice/`.
     * Accepts either `voice/<filename>` or `attachments/voice/<filename>` after validating
     * against traversal, backslashes, null bytes, non-voice subdirectories, and symlinks.
     */
    fun resolveContainedVoiceMemoFile(context: Context, relativePath: String): File? {
        if (!isSafeRelativePath(relativePath)) return null
        val normalizedUnderAttachments = relativePath.removePrefix("$ATTACHMENTS_ROOT_DIR/")
        if (!normalizedUnderAttachments.startsWith("$VOICE_SUBDIR/")) return null
        if (normalizedUnderAttachments.length <= VOICE_SUBDIR.length + 1) return null
        return runCatchingCancellable {
            val rawRoot = attachmentsRoot(context)
            if (isSymbolicLinkSafely(rawRoot)) {
                return@runCatchingCancellable null
            }
            val rootCanonical = rawRoot.canonicalFile
            if (hasSymlinkSegmentInside(rootCanonical, normalizedUnderAttachments)) {
                return@runCatchingCancellable null
            }
            val voiceDirCanonical = File(rootCanonical, VOICE_SUBDIR).canonicalFile
            val rootPrefix = rootCanonical.path.let { path ->
                if (path.endsWith(File.separator)) path else path + File.separator
            }
            if (!voiceDirCanonical.path.startsWith(rootPrefix)) {
                return@runCatchingCancellable null
            }
            val voicePrefix = voiceDirCanonical.path.let { path ->
                if (path.endsWith(File.separator)) path else path + File.separator
            }
            val candidateCanonical = File(rootCanonical, normalizedUnderAttachments).canonicalFile
            if (!candidateCanonical.path.startsWith(voicePrefix)) {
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
        return runCatchingCancellable {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}$FILE_PROVIDER_SUFFIX",
                file,
            )
        }.getOrNull()
    }

    /**
     * Decodes a user-selected photo URI with bounded memory usage, validates MIME type
     * and pixel bounds, normalizes EXIF orientation, scales down to fit [MAX_DIMENSION_PX],
     * and re-encodes as JPEG (88) so all EXIF/GPS/camera metadata is stripped. Never copies
     * raw source bytes.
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
            runCatchingCancellable {
                val scheme = sourceUri.scheme
                require(
                    scheme == ContentResolver.SCHEME_CONTENT ||
                        scheme == ContentResolver.SCHEME_ANDROID_RESOURCE
                ) { "Unsupported image URI scheme" }

                val resolver = appContext.contentResolver
                val declaredMime = normalizeMimeType(resolver.getType(sourceUri))
                require(declaredMime == null || declaredMime in ALLOWED_SOURCE_IMAGE_MIMES) {
                    "Unsupported attachment MIME type"
                }

                val rawBytes = readBoundedBytes(resolver, sourceUri, MAX_IMAGE_BYTES)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
                val srcWidth = bounds.outWidth
                val srcHeight = bounds.outHeight
                require(srcWidth > 0 && srcHeight > 0) { "Source URI is not a valid image" }
                require(srcWidth <= MAX_RAW_DIMENSION_PX && srcHeight <= MAX_RAW_DIMENSION_PX) {
                    "Image dimensions exceed safe decoding limits"
                }
                require(srcWidth.toLong() * srcHeight.toLong() <= MAX_RAW_PIXELS) {
                    "Image pixel count exceeds safe decoding limits"
                }
                val decodedMime = normalizeMimeType(bounds.outMimeType)
                require(decodedMime != null && decodedMime in ALLOWED_DECODED_IMAGE_MIMES) {
                    "Unsupported image format"
                }

                val sampleSize = computeInSampleSize(srcWidth, srcHeight, MAX_DIMENSION_PX)
                val decodeOptions = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val decodedBitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                    ?: throw IllegalArgumentException("Could not decode image")
                decoded = decodedBitmap

                val orientation = readExifOrientation(rawBytes)
                val orientedBitmap = applyExifOrientation(decodedBitmap, orientation)
                oriented = orientedBitmap

                val scaledBitmap = scaleDownIfNeeded(orientedBitmap, MAX_DIMENSION_PX)
                scaled = scaledBitmap
                val flattenedBitmap = flattenAlphaToWhite(scaledBitmap)
                flattened = flattenedBitmap

                val relativePath = "$IMAGES_SUBDIR/${UUID.randomUUID()}.jpg"
                val savedFile = writeBitmapAtomically(
                    context = appContext,
                    relativePath = relativePath,
                    bitmap = flattenedBitmap,
                    format = Bitmap.CompressFormat.JPEG,
                    quality = JPEG_QUALITY,
                )
                SavedAttachmentFile(
                    relativePath = relativePath,
                    mimeType = MIME_JPEG,
                    sizeBytes = savedFile.length(),
                )
            }
        } finally {
            val f = flattened
            val s = scaled
            val o = oriented
            val d = decoded
            if (f != null && f !== s) f.recycle()
            if (s != null && s !== o) s.recycle()
            if (o != null && o !== d) o.recycle()
            d?.recycle()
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
            runCatchingCancellable {
                require(!bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
                    "Invalid sketch bitmap"
                }
                val boundedBitmap = scaleDownIfNeeded(bitmap, MAX_DIMENSION_PX)
                bounded = boundedBitmap

                val relativePath = "$SKETCHES_SUBDIR/${UUID.randomUUID()}.png"
                val savedFile = writeBitmapAtomically(
                    context = appContext,
                    relativePath = relativePath,
                    bitmap = boundedBitmap,
                    format = Bitmap.CompressFormat.PNG,
                    quality = 100,
                )
                SavedAttachmentFile(
                    relativePath = relativePath,
                    mimeType = MIME_PNG,
                    sizeBytes = savedFile.length(),
                )
            }
        } finally {
            val b = bounded
            if (b != null && b !== bitmap) b.recycle()
        }
    }

    /**
     * Deletes a contained attachment file. Returns `false` if the path escapes containment,
     * is a symlink, does not refer to a regular file, or deletion fails.
     */
    fun deleteAttachmentFile(context: Context, relativePath: String): Boolean {
        val file = resolveContainedFile(context, relativePath) ?: return false
        return runCatchingCancellable {
            file.isFile && file.delete()
        }.getOrDefault(false)
    }

    /**
     * Deletes unreferenced attachment and voice memo files under `filesDir/attachments/`
     * that are older than [gracePeriodMs]. Entries in [referencedPaths] may be relative
     * paths (with or without a leading `attachments/` prefix) or bare filenames.
     *
     * Never throws if the managed directory does not exist, enforces canonical containment,
     * skips symlinks, and ignores individual delete failures. Returns the number of
     * deleted files.
     */
    fun cleanupOrphanFiles(
        context: Context,
        referencedPaths: Set<String>,
        gracePeriodMs: Long = DEFAULT_ORPHAN_GRACE_PERIOD_MS,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int = cleanupOrphanFilesInRoot(
        rootDir = attachmentsRoot(context),
        referencedPaths = referencedPaths,
        gracePeriodMs = gracePeriodMs,
        nowMillis = nowMillis,
    )

    /**
     * Deletes stale exported/preview files under `cacheDir/shared/` via [SafFileHelper.cleanupSharedCache].
     * Never throws if the cache directory does not exist. Returns the number of deleted entries.
     */
    fun cleanupSharedCache(
        context: Context,
        maxAgeMs: Long = DEFAULT_SHARED_CACHE_MAX_AGE_MS,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int {
        val sharedDir = File(context.cacheDir, SHARED_CACHE_DIR)
        return runCatchingCancellable {
            SafFileHelper.cleanupSharedCache(
                cacheDir = sharedDir,
                maxAgeMs = maxAgeMs,
                nowMillis = nowMillis,
            )
        }.getOrDefault(0)
    }

    internal fun cleanupOrphanFilesInRoot(
        rootDir: File,
        referencedPaths: Set<String>,
        gracePeriodMs: Long = DEFAULT_ORPHAN_GRACE_PERIOD_MS,
        nowMillis: Long = System.currentTimeMillis(),
    ): Int {
        require(gracePeriodMs >= 0L) { "gracePeriodMs must be non-negative, was $gracePeriodMs" }
        if (!rootDir.exists() || !rootDir.isDirectory) return 0

        val rootCanonical = try {
            rootDir.canonicalFile
        } catch (_: IOException) {
            return 0
        } catch (_: SecurityException) {
            return 0
        }
        val rootPrefix = rootCanonical.path.let { path ->
            if (path.endsWith(File.separator)) path else path + File.separator
        }

        val normalizedRelPaths = HashSet<String>(referencedPaths.size)
        val referencedBareNames = HashSet<String>()
        for (raw in referencedPaths) {
            val trimmed = raw.trim().replace('\\', '/').trimStart('/')
            if (trimmed.isEmpty()) continue
            val withoutRootPrefix = trimmed.removePrefix("$ATTACHMENTS_ROOT_DIR/")
            if (withoutRootPrefix.contains('/')) {
                normalizedRelPaths.add(withoutRootPrefix)
            } else {
                referencedBareNames.add(withoutRootPrefix)
            }
        }

        return deleteOrphansRecursively(
            dir = rootCanonical,
            relativeDir = "",
            rootPrefix = rootPrefix,
            normalizedRelPaths = normalizedRelPaths,
            referencedBareNames = referencedBareNames,
            gracePeriodMs = gracePeriodMs,
            nowMillis = nowMillis,
        )
    }

    private fun deleteOrphansRecursively(
        dir: File,
        relativeDir: String,
        rootPrefix: String,
        normalizedRelPaths: Set<String>,
        referencedBareNames: Set<String>,
        gracePeriodMs: Long,
        nowMillis: Long,
    ): Int {
        val children = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return 0

        var deleted = 0
        for (child in children) {
            if (isSymbolicLinkSafely(child)) continue
            val canonicalChild = try {
                child.canonicalFile
            } catch (_: IOException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
            if (!canonicalChild.path.startsWith(rootPrefix)) continue

            val relPath = if (relativeDir.isEmpty()) child.name else "$relativeDir/${child.name}"
            if (canonicalChild.isDirectory) {
                deleted += deleteOrphansRecursively(
                    dir = canonicalChild,
                    relativeDir = relPath,
                    rootPrefix = rootPrefix,
                    normalizedRelPaths = normalizedRelPaths,
                    referencedBareNames = referencedBareNames,
                    gracePeriodMs = gracePeriodMs,
                    nowMillis = nowMillis,
                )
            } else if (canonicalChild.isFile) {
                val isReferenced = relPath in normalizedRelPaths || child.name in referencedBareNames
                if (!isReferenced && isOlderThanGrace(canonicalChild.lastModified(), gracePeriodMs, nowMillis)) {
                    val deletedOk = try {
                        canonicalChild.delete()
                    } catch (_: SecurityException) {
                        false
                    }
                    if (deletedOk) {
                        deleted++
                    }
                }
            }
        }
        return deleted
    }

    private fun isOlderThanGrace(lastModified: Long, gracePeriodMs: Long, nowMillis: Long): Boolean {
        if (lastModified <= 0L || lastModified > nowMillis) return false
        return (nowMillis - lastModified) >= gracePeriodMs
    }

    private fun attachmentsRoot(context: Context): File =
        File(context.filesDir, ATTACHMENTS_ROOT_DIR)

    private fun hasSymlinkSegmentInside(rootCanonical: File, relativePath: String): Boolean {
        var current = rootCanonical
        for (segment in relativePath.split('/')) {
            current = File(current, segment)
            if (isSymbolicLinkSafely(current)) {
                return true
            }
        }
        return false
    }

    internal fun isSymbolicLinkSafely(file: File): Boolean = try {
        Files.isSymbolicLink(file.toPath())
    } catch (_: SecurityException) {
        true
    }

    private fun normalizeMimeType(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw.substringBefore(';').trim().lowercase(Locale.ROOT).ifEmpty { null }
    }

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
            val output = ByteArrayOutputStream(READ_BUFFER_BYTES)
            val total = SafFileHelper.copyWithLimit(stream, output, maxBytes.toLong())
            if (total == 0L) {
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
