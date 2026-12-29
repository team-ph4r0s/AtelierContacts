package team.pharos.notes.ocr

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable

const val MAX_OCR_IMAGE_DIMENSION_PX: Int = 2048

/**
 * Monochrome image representation where `true` denotes foreground ink and `false` denotes background.
 */
internal data class BinaryImage(
    val width: Int,
    val height: Int,
    val pixels: BooleanArray,
) {
    init {
        require(width >= 0) { "width must be non-negative, was $width" }
        require(height >= 0) { "height must be non-negative, was $height" }
        require(width.toLong() * height.toLong() == pixels.size.toLong()) {
            "pixels length (${pixels.size}) must match width * height (${width.toLong() * height.toLong()})"
        }
    }

    val isEmpty: Boolean
        get() = width == 0 || height == 0 || pixels.isEmpty()

    fun isInk(x: Int, y: Int): Boolean {
        if (x < 0 || x >= width || y < 0 || y >= height) return false
        return pixels[y * width + x]
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BinaryImage) return false
        return width == other.width &&
            height == other.height &&
            pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }
}

/**
 * On-device image decoding and binarization pipeline for offline text recognition.
 *
 * All pixel-processing steps are pure Kotlin and runnable directly on the JVM. Android bitmap
 * decoding enforces strict stream byte limits, dimension caps, and guaranteed bitmap recycling.
 */
object OcrPreprocessor {
    const val MAX_OCR_IMAGE_BYTES: Long = 24L * 1024L * 1024L

    private const val MAX_RAW_DIMENSION_PX = 32_768
    private const val MAX_RAW_PIXELS = 64L * 1024L * 1024L
    private const val READ_BUFFER_BYTES = 16 * 1024
    private const val DEFAULT_OTSU_THRESHOLD = 128
    private const val PERCENTILE_NUMERATOR = 5L
    private const val PERCENTILE_DENOMINATOR = 1000L
    private const val MIN_PERCENTILE_SPAN = 8
    private const val VARIANCE_TIE_EPSILON = 1e-9

    private val ALLOWED_SOURCE_IMAGE_MIMES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif",
        "image/bmp",
        "image/gif",
        "application/octet-stream",
    )

    private val ALLOWED_DECODED_IMAGE_MIMES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/heic",
        "image/heif",
        "image/bmp",
        "image/gif",
    )

    private class DecodedArgbFrame(
        val width: Int,
        val height: Int,
        val argbPixels: IntArray,
    )

    /**
     * Computes the smallest power-of-2 `BitmapFactory.Options.inSampleSize` so the decoded
     * dimensions stay within [maxDimension].
     */
    internal fun computeSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        maxDimension: Int = MAX_OCR_IMAGE_DIMENSION_PX,
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxDimension <= 0) return 1
        val largest = max(srcWidth, srcHeight).toLong()
        val limit = maxDimension.toLong()
        var sampleSize = 1
        while (largest > limit * sampleSize.toLong()) {
            if (sampleSize > Int.MAX_VALUE / 2) break
            sampleSize *= 2
        }
        return sampleSize
    }

    /**
     * Converts packed ARGB pixels into ITU-R BT.601 grayscale luminance values in `0..255`.
     */
    internal fun toGrayscaleLuminance(argbPixels: IntArray): IntArray {
        if (argbPixels.isEmpty()) return IntArray(0)
        return IntArray(argbPixels.size) { index ->
            val pixel = argbPixels[index]
            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF
            (299 * r + 587 * g + 114 * b + 500) / 1000
        }
    }

    /**
     * Stretches grayscale contrast into `0..255` using a robust 0.5%-99.5% percentile window with
     * automatic min-max fallback for sparse text pages. Returns an immutable copy unchanged on
     * flat images without dividing by zero.
     */
    internal fun normalizeContrast(gray: IntArray): IntArray {
        if (gray.isEmpty()) return IntArray(0)
        val histogram = IntArray(256)
        var minVal = 255
        var maxVal = 0
        for (raw in gray) {
            val v = raw.coerceIn(0, 255)
            histogram[v]++
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }
        if (minVal >= maxVal) {
            return IntArray(gray.size) { minVal }
        }

        val total = gray.size.toLong()
        val lowRank = (total * PERCENTILE_NUMERATOR) / PERCENTILE_DENOMINATOR
        val highRank = (total - 1L - lowRank).coerceAtLeast(lowRank)

        var cumulative = 0L
        var pLow = minVal
        var foundLow = false
        var pHigh = maxVal
        for (level in 0..255) {
            cumulative += histogram[level].toLong()
            if (!foundLow && cumulative > lowRank) {
                pLow = level
                foundLow = true
            }
            if (cumulative > highRank) {
                pHigh = level
                break
            }
        }

        val lo: Int
        val hi: Int
        if (pHigh - pLow >= MIN_PERCENTILE_SPAN) {
            lo = pLow
            hi = pHigh
        } else {
            lo = minVal
            hi = maxVal
        }

        val range = (hi - lo).coerceAtLeast(1)
        val halfRange = range / 2
        return IntArray(gray.size) { index ->
            val v = gray[index].coerceIn(0, 255)
            when {
                v <= lo -> 0
                v >= hi -> 255
                else -> (((v - lo) * 255 + halfRange) / range).coerceIn(0, 255)
            }
        }
    }

    /**
     * Computes Otsu's global threshold maximizing between-class variance across `0..255`.
     * Safe on empty and uniform images; averages tied plateaus to place the split cleanly
     * in the valley between bimodal peaks.
     */
    internal fun computeOtsuThreshold(gray: IntArray): Int {
        if (gray.isEmpty()) return DEFAULT_OTSU_THRESHOLD
        val histogram = IntArray(256)
        var minVal = 255
        var maxVal = 0
        var sumAll = 0.0
        for (raw in gray) {
            val v = raw.coerceIn(0, 255)
            histogram[v]++
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
            sumAll += v.toDouble()
        }
        if (minVal >= maxVal) {
            return minVal.coerceIn(0, 255)
        }

        val total = gray.size.toLong()
        var wBackground = 0L
        var sumBackground = 0.0
        var maxVariance = -1.0
        var bestFirst = minVal
        var bestLast = minVal

        for (t in 0 until 255) {
            val count = histogram[t].toLong()
            if (count > 0L) {
                wBackground += count
                sumBackground += t.toDouble() * count.toDouble()
            }
            if (wBackground == 0L) continue
            val wForeground = total - wBackground
            if (wForeground == 0L) break

            val meanBackground = sumBackground / wBackground.toDouble()
            val meanForeground = (sumAll - sumBackground) / wForeground.toDouble()
            val diff = meanBackground - meanForeground
            val variance = wBackground.toDouble() * wForeground.toDouble() * diff * diff

            val tolerance = max(1.0, maxVariance) * VARIANCE_TIE_EPSILON
            when {
                variance > maxVariance + tolerance -> {
                    maxVariance = variance
                    bestFirst = t
                    bestLast = t
                }
                variance >= maxVariance - tolerance -> {
                    bestLast = t
                }
            }
        }
        return ((bestFirst + bestLast) / 2).coerceIn(0, 255)
    }

    /**
     * Binarizes a grayscale buffer with Otsu thresholding so ink pixels are always `true`.
     * Automatically inverts dark-mode screenshots whose background is predominantly dark.
     */
    internal fun binarizeWithOtsu(gray: IntArray, width: Int, height: Int): BinaryImage {
        require(width >= 0) { "width must be non-negative, was $width" }
        require(height >= 0) { "height must be non-negative, was $height" }
        require(width.toLong() * height.toLong() == gray.size.toLong()) {
            "gray length (${gray.size}) must match width * height (${width.toLong() * height.toLong()})"
        }
        if (width == 0 || height == 0 || gray.isEmpty()) {
            return BinaryImage(width, height, BooleanArray(0))
        }

        var minVal = 255
        var maxVal = 0
        for (raw in gray) {
            val v = raw.coerceIn(0, 255)
            if (v < minVal) minVal = v
            if (v > maxVal) maxVal = v
        }
        if (minVal >= maxVal) {
            return BinaryImage(width, height, BooleanArray(gray.size))
        }

        val threshold = computeOtsuThreshold(gray)
        val pixels = BooleanArray(gray.size)
        var darkCount = 0
        for (i in gray.indices) {
            val isDark = gray[i].coerceIn(0, 255) <= threshold
            pixels[i] = isDark
            if (isDark) darkCount++
        }

        val total = pixels.size
        val shouldInvert = darkCount > total / 2 ||
            (darkCount * 2 == total && isBorderMostlyDark(pixels, width, height))
        if (shouldInvert) {
            for (i in pixels.indices) {
                pixels[i] = !pixels[i]
            }
        }
        return BinaryImage(width = width, height = height, pixels = pixels)
    }

    /**
     * Removes isolated 1-pixel foreground specks that have zero foreground 8-neighbors.
     * Returns a new [BinaryImage] without mutating [image].
     */
    internal fun removeIsolatedSpecks(image: BinaryImage): BinaryImage {
        if (image.isEmpty) {
            return BinaryImage(image.width, image.height, image.pixels.copyOf())
        }
        val width = image.width
        val height = image.height
        val src = image.pixels
        val dst = BooleanArray(src.size)

        for (y in 0 until height) {
            val rowOffset = y * width
            val yStart = max(0, y - 1)
            val yEnd = minOf(height - 1, y + 1)
            for (x in 0 until width) {
                val idx = rowOffset + x
                if (!src[idx]) continue
                val xStart = max(0, x - 1)
                val xEnd = minOf(width - 1, x + 1)
                var hasNeighbor = false
                neighborLoop@ for (ny in yStart..yEnd) {
                    val nRowOffset = ny * width
                    for (nx in xStart..xEnd) {
                        if (nx == x && ny == y) continue
                        if (src[nRowOffset + nx]) {
                            hasNeighbor = true
                            break@neighborLoop
                        }
                    }
                }
                dst[idx] = hasNeighbor
            }
        }
        return BinaryImage(width = width, height = height, pixels = dst)
    }

    /**
     * Decodes a user-selected image [uri] on [Dispatchers.IO], enforces the 24 MiB stream cap,
     * normalizes orientation and alpha, guarantees bitmap recycling, and runs grayscale, contrast,
     * Otsu binarization, and despeckling on [Dispatchers.Default].
     */
    internal suspend fun decodeAndPreprocess(
        context: Context,
        uri: Uri,
    ): Result<BinaryImage> = runCatchingCancellable {
        val frame = decodeBoundedFrame(context, uri)
        preprocessFrame(frame)
    }

    private suspend fun decodeBoundedFrame(
        context: Context,
        uri: Uri,
    ): DecodedArgbFrame = withContext(Dispatchers.IO) {
        ensureActive()
        val appContext = context.applicationContext ?: context
        val scheme = uri.scheme
        require(
            scheme == ContentResolver.SCHEME_CONTENT ||
                scheme == ContentResolver.SCHEME_ANDROID_RESOURCE
        ) { "Unsupported image URI scheme" }

        val resolver = appContext.contentResolver
        val declaredMime = normalizeMimeType(resolver.getType(uri))
        require(declaredMime == null || declaredMime in ALLOWED_SOURCE_IMAGE_MIMES) {
            "Unsupported image MIME type"
        }

        val rawBytes = readBoundedBytes(resolver, uri, MAX_OCR_IMAGE_BYTES)
        ensureActive()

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

        val sampleSize = computeSampleSize(srcWidth, srcHeight, MAX_OCR_IMAGE_DIMENSION_PX)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        var decoded: Bitmap? = null
        var oriented: Bitmap? = null
        var scaled: Bitmap? = null
        var flattened: Bitmap? = null
        try {
            val decodedBitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                ?: throw IllegalArgumentException("Could not decode image")
            decoded = decodedBitmap
            ensureActive()

            val orientation = readExifOrientation(rawBytes)
            val orientedBitmap = applyExifOrientation(decodedBitmap, orientation)
            oriented = orientedBitmap

            val scaledBitmap = scaleDownIfNeeded(orientedBitmap, MAX_OCR_IMAGE_DIMENSION_PX)
            scaled = scaledBitmap

            val flattenedBitmap = flattenAlphaToWhite(scaledBitmap)
            flattened = flattenedBitmap

            val width = flattenedBitmap.width
            val height = flattenedBitmap.height
            require(width > 0 && height > 0) { "Decoded image is empty" }
            val pixels = IntArray(width * height)
            flattenedBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            DecodedArgbFrame(width = width, height = height, argbPixels = pixels)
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

    private suspend fun preprocessFrame(frame: DecodedArgbFrame): BinaryImage =
        withContext(Dispatchers.Default) {
            ensureActive()
            val gray = toGrayscaleLuminance(frame.argbPixels)
            ensureActive()
            val normalized = normalizeContrast(gray)
            ensureActive()
            val binary = binarizeWithOtsu(normalized, frame.width, frame.height)
            ensureActive()
            removeIsolatedSpecks(binary)
        }

    private fun isBorderMostlyDark(pixels: BooleanArray, width: Int, height: Int): Boolean {
        var borderTotal = 0
        var borderDark = 0
        for (x in 0 until width) {
            borderTotal++
            if (pixels[x]) borderDark++
            if (height > 1) {
                borderTotal++
                if (pixels[(height - 1) * width + x]) borderDark++
            }
        }
        for (y in 1 until height - 1) {
            borderTotal++
            if (pixels[y * width]) borderDark++
            if (width > 1) {
                borderTotal++
                if (pixels[y * width + (width - 1)]) borderDark++
            }
        }
        return borderTotal > 0 && borderDark * 2 > borderTotal
    }

    private fun normalizeMimeType(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return raw.substringBefore(';').trim().lowercase(Locale.ROOT).ifEmpty { null }
    }

    private fun readBoundedBytes(
        resolver: ContentResolver,
        uri: Uri,
        maxBytes: Long,
    ): ByteArray {
        val input = resolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Could not open image stream")
        input.use { stream ->
            val output = ByteArrayOutputStream(READ_BUFFER_BYTES)
            val total = SafFileHelper.copyWithLimit(stream, output, maxBytes)
            require(total > 0L) { "Image stream is empty" }
            return output.toByteArray()
        }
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
}
