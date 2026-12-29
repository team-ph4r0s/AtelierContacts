package team.pharos.notes.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import team.pharos.common.runCatchingCancellable

/**
 * Inclusive vertical row span `[top..bottom]` representing a detected text line.
 */
data class OcrLineSpan(
    val top: Int,
    val bottom: Int,
) {
    val height: Int
        get() = (bottom - top + 1).coerceAtLeast(0)
}

/**
 * Inclusive pixel bounding box `[left..right] x [top..bottom]` of a segmented character candidate.
 */
data class OcrGlyphBox(
    val left: Int,
    val right: Int,
    val top: Int,
    val bottom: Int,
) {
    val width: Int
        get() = (right - left + 1).coerceAtLeast(0)

    val height: Int
        get() = (bottom - top + 1).coerceAtLeast(0)
}

/**
 * Output of a local offline text recognition pass.
 */
data class OcrResult(
    val text: String,
    val lineCount: Int,
    val charCount: Int,
    val elapsedMs: Long,
)

/**
 * 100% offline, zero-telemetry optical character recognition engine built on pure Kotlin
 * projection-profile segmentation and standard Android system font glyph templates.
 */
object OfflineOcrEngine {
    internal const val DEFAULT_GLYPH_WIDTH = 16
    internal const val DEFAULT_GLYPH_HEIGHT = 24
    internal const val DEFAULT_MIN_MATCH_SCORE = 0.45f

    private const val TEMPLATE_CANVAS_WIDTH = 64
    private const val TEMPLATE_CANVAS_HEIGHT = 80
    private const val TEMPLATE_TEXT_SIZE_PX = 44f
    private const val TEMPLATE_INK_LUMA_THRESHOLD = 180
    private const val MIN_DIACRITIC_TARGET_LINE_HEIGHT = 12
    private const val MAX_DIACRITIC_BAND_HEIGHT = 3
    private const val LARGE_LINE_NOISE_HEIGHT = 20
    private const val TOUCHING_GLYPH_WIDTH_RATIO = 1.6f
    private const val MIN_TOUCHING_GLYPH_WIDTH = 18
    private const val VISUAL_SCORE_WEIGHT = 0.80f
    private const val GEOMETRY_SCORE_WEIGHT = 0.20f
    private const val MIN_WORD_SPACE_WIDTH_RATIO = 0.35f
    private const val FALLBACK_SPACE_WIDTH_RATIO = 0.55f
    private const val FALLBACK_SPACE_GAP_MULTIPLIER = 2.2f
    private const val BIMODAL_GAP_JUMP_RATIO = 1.8f

    private val SUPPORTED_CHARS: CharArray = buildSupportedCharset()

    private class RawLineBand(
        val top: Int,
        val bottom: Int,
        val inkCount: Int,
    )

    private class GlyphTemplate(
        val char: Char,
        val vector: FloatArray,
        val relHeight: Float,
        val relCenterY: Float,
        val aspectRatio: Float,
    )

    private val templateMutex = Mutex()

    @Volatile
    private var cachedTemplates: List<GlyphTemplate>? = null

    /**
     * Splits a binarized image into horizontal text lines using its row ink projection profile.
     * Preserves small diacritic dots immediately above taller text lines without merging distinct
     * text rows.
     */
    internal fun detectTextLines(image: BinaryImage): List<OcrLineSpan> {
        if (image.isEmpty) return emptyList()
        val width = image.width
        val height = image.height
        val rowCounts = IntArray(height)
        for (y in 0 until height) {
            val rowOffset = y * width
            var count = 0
            for (x in 0 until width) {
                if (image.pixels[rowOffset + x]) count++
            }
            rowCounts[y] = count
        }

        val rawBands = ArrayList<RawLineBand>()
        var y = 0
        while (y < height) {
            if (rowCounts[y] == 0) {
                y++
                continue
            }
            val startY = y
            var bandInk = 0
            while (y < height && rowCounts[y] > 0) {
                bandInk += rowCounts[y]
                y++
            }
            val endY = y - 1
            if (endY - startY + 1 >= 2 || bandInk >= 2) {
                rawBands.add(RawLineBand(top = startY, bottom = endY, inkCount = bandInk))
            }
        }
        if (rawBands.isEmpty()) return emptyList()

        val merged = ArrayList<OcrLineSpan>(rawBands.size)
        var i = 0
        while (i < rawBands.size) {
            val current = rawBands[i]
            if (i + 1 < rawBands.size) {
                val next = rawBands[i + 1]
                val currentHeight = current.bottom - current.top + 1
                val nextHeight = next.bottom - next.top + 1
                val gap = next.top - current.bottom - 1
                val isDiacriticAboveLine = nextHeight >= MIN_DIACRITIC_TARGET_LINE_HEIGHT &&
                    currentHeight <= MAX_DIACRITIC_BAND_HEIGHT &&
                    currentHeight * 4 <= nextHeight &&
                    gap in 1..(nextHeight / 4).coerceIn(1, 4) &&
                    current.inkCount * 5 <= next.inkCount
                if (isDiacriticAboveLine) {
                    merged.add(OcrLineSpan(top = current.top, bottom = next.bottom))
                    i += 2
                    continue
                }
            }
            merged.add(OcrLineSpan(top = current.top, bottom = current.bottom))
            i++
        }
        return merged
    }

    /**
     * Segments character candidate boxes within [line] using vertical column projection, applying
     * a tight vertical crop and minimum noise threshold to each glyph box.
     */
    internal fun segmentGlyphBoxes(image: BinaryImage, line: OcrLineSpan): List<OcrGlyphBox> {
        if (image.isEmpty) return emptyList()
        if (line.bottom < 0 || line.top >= image.height || line.top > line.bottom) return emptyList()

        val topRow = line.top.coerceIn(0, image.height - 1)
        val bottomRow = line.bottom.coerceIn(0, image.height - 1)
        val lineHeight = bottomRow - topRow + 1
        val minInkPixels = if (lineHeight >= LARGE_LINE_NOISE_HEIGHT) 3 else 2

        val width = image.width
        val colCounts = IntArray(width)
        for (y in topRow..bottomRow) {
            val rowOffset = y * width
            for (x in 0 until width) {
                if (image.pixels[rowOffset + x]) colCounts[x]++
            }
        }

        val boxes = ArrayList<OcrGlyphBox>()
        var x = 0
        while (x < width) {
            if (colCounts[x] == 0) {
                x++
                continue
            }
            val startX = x
            while (x < width && colCounts[x] > 0) {
                x++
            }
            appendSplitGlyphBoxes(
                image, colCounts, startX, x - 1, topRow, bottomRow, lineHeight, minInkPixels, boxes
            )
        }
        return boxes
    }

    /**
     * Resamples the glyph inside [box] into an aspect-preserving centered raster of size
     * `targetW * targetH` with normalized intensities in `0f..1f`.
     */
    internal fun normalizeGlyphBitmap(
        image: BinaryImage,
        box: OcrGlyphBox,
        targetW: Int = DEFAULT_GLYPH_WIDTH,
        targetH: Int = DEFAULT_GLYPH_HEIGHT,
    ): FloatArray {
        if (targetW <= 0 || targetH <= 0) return FloatArray(0)
        val output = FloatArray(targetW * targetH)
        if (image.isEmpty) return output
        if (box.right < 0 || box.left >= image.width ||
            box.bottom < 0 || box.top >= image.height ||
            box.left > box.right || box.top > box.bottom
        ) {
            return output
        }

        val srcLeft = box.left.coerceIn(0, image.width - 1)
        val srcRight = box.right.coerceIn(0, image.width - 1)
        val srcTop = box.top.coerceIn(0, image.height - 1)
        val srcBottom = box.bottom.coerceIn(0, image.height - 1)
        val srcW = srcRight - srcLeft + 1
        val srcH = srcBottom - srcTop + 1

        val scale = min(targetW.toFloat() / srcW.toFloat(), targetH.toFloat() / srcH.toFloat())
        val offsetX = (targetW - srcW * scale) * 0.5f
        val offsetY = (targetH - srcH * scale) * 0.5f
        val invScale = 1f / scale
        val cellArea = invScale * invScale

        for (ty in 0 until targetH) {
            val clampedSy0 = ((ty - offsetY) * invScale).coerceIn(0f, srcH.toFloat())
            val clampedSy1 = ((ty + 1 - offsetY) * invScale).coerceIn(0f, srcH.toFloat())
            if (clampedSy1 <= clampedSy0) continue

            val iyStart = floor(clampedSy0).toInt().coerceIn(0, srcH - 1)
            val iyEnd = (ceil(clampedSy1).toInt() - 1).coerceIn(iyStart, srcH - 1)
            val outRow = ty * targetW

            for (tx in 0 until targetW) {
                val clampedSx0 = ((tx - offsetX) * invScale).coerceIn(0f, srcW.toFloat())
                val clampedSx1 = ((tx + 1 - offsetX) * invScale).coerceIn(0f, srcW.toFloat())
                if (clampedSx1 <= clampedSx0) continue

                val ixStart = floor(clampedSx0).toInt().coerceIn(0, srcW - 1)
                val ixEnd = (ceil(clampedSx1).toInt() - 1).coerceIn(ixStart, srcW - 1)

                var inkArea = 0f
                for (iy in iyStart..iyEnd) {
                    val yOverlap = min(clampedSy1, (iy + 1).toFloat()) - max(clampedSy0, iy.toFloat())
                    if (yOverlap <= 0f) continue
                    val imgRow = (srcTop + iy) * image.width + srcLeft
                    for (ix in ixStart..ixEnd) {
                        if (!image.pixels[imgRow + ix]) continue
                        val xOverlap = min(clampedSx1, (ix + 1).toFloat()) - max(clampedSx0, ix.toFloat())
                        if (xOverlap > 0f) inkArea += xOverlap * yOverlap
                    }
                }
                output[outRow + tx] = (inkArea / cellArea).coerceIn(0f, 1f)
            }
        }
        return output
    }

    /**
     * Computes cosine similarity between [a] and [b] in `-1f..1f`.
     * Returns `0f` safely on empty, mismatched, zero-norm, or non-finite inputs.
     */
    internal fun cosineOrNormalizedCorrelation(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val va = a[i]
            val vb = b[i]
            if (!va.isFinite() || !vb.isFinite()) return 0f
            val da = va.toDouble()
            val db = vb.toDouble()
            dot += da * db
            normA += da * da
            normB += db * db
        }
        if (normA <= 0.0 || normB <= 0.0) return 0f
        val denom = sqrt(normA) * sqrt(normB)
        if (!denom.isFinite() || denom <= 0.0) return 0f
        val score = (dot / denom).toFloat()
        return if (score.isFinite()) score.coerceIn(-1f, 1f) else 0f
    }

    /**
     * Finds the best matching character from [templates] whose similarity meets [minScore],
     * or returns `null` when no template qualifies.
     */
    internal fun matchGlyphTemplate(
        glyph: FloatArray,
        templates: List<Pair<Char, FloatArray>>,
        minScore: Float = DEFAULT_MIN_MATCH_SCORE,
    ): Char? {
        if (glyph.isEmpty() || templates.isEmpty()) return null
        var bestChar: Char? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for ((ch, templateVector) in templates) {
            val score = cosineOrNormalizedCorrelation(glyph, templateVector)
            if (score > bestScore) {
                bestScore = score
                bestChar = ch
            }
        }
        return if (bestScore >= minScore) bestChar else null
    }

    /**
     * Estimates the inter-glyph pixel gap threshold separating adjacent letters within a word
     * from spaces between words.
     */
    internal fun estimateWordSpaceThreshold(boxes: List<OcrGlyphBox>): Int {
        if (boxes.isEmpty()) return 0
        if (boxes.size == 1) {
            return (boxes[0].width * FALLBACK_SPACE_WIDTH_RATIO).roundToInt().coerceAtLeast(1)
        }

        val sorted = boxes.sortedBy { it.left }
        val widths = IntArray(sorted.size) { index -> sorted[index].width.coerceAtLeast(1) }
        widths.sort()
        val medianWidth = widths[widths.size / 2]

        val gaps = IntArray(sorted.size - 1) { index ->
            (sorted[index + 1].left - sorted[index].right - 1).coerceAtLeast(0)
        }
        val sortedGaps = gaps.sortedArray()
        val medianGap = sortedGaps[sortedGaps.size / 2]

        if (sortedGaps.size >= 2) {
            val minWordSpaceFloor = max(2, (medianWidth * MIN_WORD_SPACE_WIDTH_RATIO).roundToInt())
            for (i in 1 until sortedGaps.size) {
                val prevGap = sortedGaps[i - 1]
                val nextGap = sortedGaps[i]
                val isCleanJump = nextGap >= minWordSpaceFloor &&
                    (nextGap - prevGap) >= 2 &&
                    nextGap.toFloat() >= prevGap.toFloat() * BIMODAL_GAP_JUMP_RATIO
                if (isCleanJump) {
                    return ((prevGap + nextGap + 1) / 2).coerceAtLeast(1)
                }
            }
        }

        val widthBased = (medianWidth * FALLBACK_SPACE_WIDTH_RATIO).roundToInt()
        val gapBased = (medianGap * FALLBACK_SPACE_GAP_MULTIPLIER).roundToInt()
        return maxOf(widthBased, gapBased, 2)
    }

    /**
     * Cleans recognized text by stripping control and bidi characters, normalizing line endings,
     * collapsing repeated spaces and blank lines, and trimming each line.
     */
    internal fun cleanupRecognizedText(raw: String): String {
        if (raw.isEmpty()) return ""
        val sanitized = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    sanitized.append(ch).append(raw[i + 1])
                    i += 2
                } else {
                    i++
                }
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                i++
                continue
            }
            when {
                ch == '\r' -> {
                    sanitized.append('\n')
                    if (i + 1 < raw.length && raw[i + 1] == '\n') i++
                }
                ch == '\n' || ch == '\u2028' || ch == '\u2029' -> sanitized.append('\n')
                ch == '\t' -> sanitized.append(' ')
                isDisallowedControlChar(ch) -> Unit
                ch.isWhitespace() -> sanitized.append(' ')
                else -> sanitized.append(ch)
            }
            i++
        }

        val rawLines = sanitized.toString().split('\n')
        val outLines = ArrayList<String>(rawLines.size)
        var pendingBlank = false
        for (rawLine in rawLines) {
            val collapsed = collapseHorizontalSpaces(rawLine)
            if (collapsed.isEmpty()) {
                if (outLines.isNotEmpty()) pendingBlank = true
            } else {
                if (pendingBlank) {
                    outLines.add("")
                    pendingBlank = false
                }
                outLines.add(collapsed)
            }
        }
        return outLines.joinToString(separator = "\n")
    }

    /**
     * Performs 100% offline text recognition on the user-selected image [uri], reporting progress
     * in `0f..1f` via [onProgress] and checking coroutine cancellation between every detected line.
     */
    suspend fun recognizeText(
        context: Context,
        uri: Uri,
        onProgress: (Float) -> Unit = {},
    ): Result<OcrResult> = withContext(Dispatchers.Default) {
        val startNs = System.nanoTime()
        runCatchingCancellable {
            ensureActive()
            onProgress(0.05f)

            val binaryImage = OcrPreprocessor.decodeAndPreprocess(context, uri).getOrThrow()
            ensureActive()
            onProgress(0.25f)

            val templates = getOrBuildTemplates()
            ensureActive()
            onProgress(0.35f)

            val lines = detectTextLines(binaryImage)
            if (lines.isEmpty()) {
                onProgress(1f)
                return@runCatchingCancellable OcrResult(
                    text = "",
                    lineCount = 0,
                    charCount = 0,
                    elapsedMs = elapsedMillisSince(startNs),
                )
            }

            val recognizedLines = ArrayList<String>(lines.size)
            for ((lineIndex, line) in lines.withIndex()) {
                ensureActive()
                val boxes = segmentGlyphBoxes(binaryImage, line)
                if (boxes.isNotEmpty()) {
                    val spaceThreshold = estimateWordSpaceThreshold(boxes)
                    val lineText = recognizeLineText(binaryImage, line, boxes, spaceThreshold, templates)
                    if (lineText.isNotBlank()) {
                        recognizedLines.add(lineText)
                    }
                }
                val fraction = 0.35f + 0.60f * ((lineIndex + 1).toFloat() / lines.size.toFloat())
                onProgress(fraction.coerceIn(0f, 0.99f))
            }

            val cleaned = cleanupRecognizedText(recognizedLines.joinToString(separator = "\n"))
            val finalLineCount = if (cleaned.isEmpty()) {
                0
            } else {
                cleaned.split('\n').count { it.isNotEmpty() }
            }
            onProgress(1f)
            OcrResult(
                text = cleaned,
                lineCount = finalLineCount,
                charCount = cleaned.length,
                elapsedMs = elapsedMillisSince(startNs),
            )
        }
    }

    private fun recognizeLineText(
        image: BinaryImage,
        line: OcrLineSpan,
        boxes: List<OcrGlyphBox>,
        spaceThreshold: Int,
        templates: List<GlyphTemplate>,
    ): String {
        val lineHeight = line.height.toFloat().coerceAtLeast(1f)
        val sb = StringBuilder(boxes.size + 8)
        for ((boxIndex, box) in boxes.withIndex()) {
            val glyph = normalizeGlyphBitmap(image, box, DEFAULT_GLYPH_WIDTH, DEFAULT_GLYPH_HEIGHT)
            val matched = matchTemplateWithGeometry(glyph, box, line.top, lineHeight, templates)
                ?: continue
            if (boxIndex > 0 && spaceThreshold > 0 && sb.isNotEmpty()) {
                val gap = (box.left - boxes[boxIndex - 1].right - 1).coerceAtLeast(0)
                if (gap >= spaceThreshold) {
                    sb.append(' ')
                }
            }
            sb.append(matched)
        }
        return sb.toString()
    }

    private fun matchTemplateWithGeometry(
        glyph: FloatArray,
        box: OcrGlyphBox,
        lineTop: Int,
        lineHeight: Float,
        templates: List<GlyphTemplate>,
    ): Char? {
        if (glyph.isEmpty() || templates.isEmpty()) return null
        val boxHeight = box.height.toFloat().coerceAtLeast(1f)
        val boxWidth = box.width.toFloat().coerceAtLeast(1f)
        val boxRelHeight = (boxHeight / lineHeight).coerceIn(0f, 1.5f)
        val boxRelCenterY = (((box.top + box.bottom) * 0.5f) - lineTop.toFloat()) / lineHeight
        val boxLogAspect = ln((boxWidth / boxHeight).coerceIn(0.1f, 10f))

        var bestChar: Char? = null
        var bestCombined = Float.NEGATIVE_INFINITY
        for (template in templates) {
            val visual = cosineOrNormalizedCorrelation(glyph, template.vector)
            if (visual < DEFAULT_MIN_MATCH_SCORE) continue

            val heightDiff = abs(boxRelHeight - template.relHeight).coerceAtMost(1f)
            val centerDiff = abs(boxRelCenterY - template.relCenterY).coerceAtMost(1f)
            val aspectDiff = (abs(boxLogAspect - ln(template.aspectRatio.coerceIn(0.1f, 10f))) / 1.5f)
                .coerceAtMost(1f)
            val geometryScore = (1f - (heightDiff * 0.45f + centerDiff * 0.35f + aspectDiff * 0.20f))
                .coerceIn(0f, 1f)
            val combined = visual * VISUAL_SCORE_WEIGHT + geometryScore * GEOMETRY_SCORE_WEIGHT
            if (combined > bestCombined) {
                bestCombined = combined
                bestChar = template.char
            }
        }
        return bestChar
    }

    private suspend fun getOrBuildTemplates(): List<GlyphTemplate> {
        cachedTemplates?.let { return it }
        return templateMutex.withLock {
            cachedTemplates?.let { return@withLock it }
            val built = buildSystemFontTemplates()
            cachedTemplates = built
            built
        }
    }

    private suspend fun buildSystemFontTemplates(): List<GlyphTemplate> {
        val typefaces = listOf(Typeface.SANS_SERIF, Typeface.SERIF, Typeface.MONOSPACE)
        val templates = ArrayList<GlyphTemplate>(SUPPORTED_CHARS.size * typefaces.size)
        val bitmap = Bitmap.createBitmap(
            TEMPLATE_CANVAS_WIDTH,
            TEMPLATE_CANVAS_HEIGHT,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = TEMPLATE_TEXT_SIZE_PX
            textAlign = Paint.Align.CENTER
        }
        val argbBuffer = IntArray(TEMPLATE_CANVAS_WIDTH * TEMPLATE_CANVAS_HEIGHT)
        val binaryPixels = BooleanArray(TEMPLATE_CANVAS_WIDTH * TEMPLATE_CANVAS_HEIGHT)
        val binaryCanvas = BinaryImage(TEMPLATE_CANVAS_WIDTH, TEMPLATE_CANVAS_HEIGHT, binaryPixels)

        try {
            for (typeface in typefaces) {
                paint.typeface = typeface
                val metrics = paint.fontMetrics
                val lineSpan = (metrics.descent - metrics.ascent).coerceAtLeast(1f)
                val baselineY = -metrics.ascent + 12f
                val fontTopY = baselineY + metrics.ascent
                val centerX = TEMPLATE_CANVAS_WIDTH * 0.5f

                for (ch in SUPPORTED_CHARS) {
                    coroutineContext.ensureActive()
                    canvas.drawColor(Color.WHITE)
                    canvas.drawText(ch.toString(), centerX, baselineY, paint)
                    bitmap.getPixels(
                        argbBuffer, 0, TEMPLATE_CANVAS_WIDTH, 0, 0,
                        TEMPLATE_CANVAS_WIDTH, TEMPLATE_CANVAS_HEIGHT,
                    )

                    val box = rasterizeTemplateInk(argbBuffer, binaryPixels) ?: continue
                    val normalized = normalizeGlyphBitmap(
                        binaryCanvas, box, DEFAULT_GLYPH_WIDTH, DEFAULT_GLYPH_HEIGHT
                    )
                    val boxH = box.height.toFloat().coerceAtLeast(1f)
                    val boxW = box.width.toFloat().coerceAtLeast(1f)
                    templates.add(
                        GlyphTemplate(
                            char = ch,
                            vector = normalized,
                            relHeight = (boxH / lineSpan).coerceIn(0f, 1.5f),
                            relCenterY = (((box.top + box.bottom) * 0.5f - fontTopY) / lineSpan)
                                .coerceIn(-0.5f, 1.5f),
                            aspectRatio = (boxW / boxH).coerceIn(0.1f, 10f),
                        )
                    )
                }
            }
        } finally {
            bitmap.recycle()
        }
        return templates
    }

    private fun rasterizeTemplateInk(argbBuffer: IntArray, binaryPixels: BooleanArray): OcrGlyphBox? {
        var minX = TEMPLATE_CANVAS_WIDTH
        var maxX = -1
        var minY = TEMPLATE_CANVAS_HEIGHT
        var maxY = -1
        for (y in 0 until TEMPLATE_CANVAS_HEIGHT) {
            val rowOffset = y * TEMPLATE_CANVAS_WIDTH
            for (x in 0 until TEMPLATE_CANVAS_WIDTH) {
                val idx = rowOffset + x
                val pixel = argbBuffer[idx]
                val r = (pixel ushr 16) and 0xFF
                val g = (pixel ushr 8) and 0xFF
                val b = pixel and 0xFF
                val isInk = (299 * r + 587 * g + 114 * b + 500) / 1000 < TEMPLATE_INK_LUMA_THRESHOLD
                binaryPixels[idx] = isInk
                if (isInk) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return if (maxX >= minX && maxY >= minY) {
            OcrGlyphBox(left = minX, right = maxX, top = minY, bottom = maxY)
        } else {
            null
        }
    }

    private fun appendSplitGlyphBoxes(
        image: BinaryImage,
        colCounts: IntArray,
        startX: Int,
        endX: Int,
        topRow: Int,
        bottomRow: Int,
        lineHeight: Int,
        minInkPixels: Int,
        out: MutableList<OcrGlyphBox>,
    ) {
        val spanWidth = endX - startX + 1
        val wideThreshold = max(
            MIN_TOUCHING_GLYPH_WIDTH,
            (lineHeight * TOUCHING_GLYPH_WIDTH_RATIO).roundToInt(),
        )
        if (spanWidth > wideThreshold) {
            val margin = (spanWidth / 4).coerceAtLeast(2)
            var bestSplit = -1
            var bestValley = Int.MAX_VALUE
            for (cx in (startX + margin)..(endX - margin)) {
                val count = colCounts[cx]
                if (count <= 1 && count < bestValley) {
                    bestValley = count
                    bestSplit = cx
                }
            }
            if (bestSplit > startX && bestSplit < endX) {
                appendSplitGlyphBoxes(
                    image, colCounts, startX, bestSplit - 1, topRow, bottomRow, lineHeight, minInkPixels, out
                )
                appendSplitGlyphBoxes(
                    image, colCounts, bestSplit + 1, endX, topRow, bottomRow, lineHeight, minInkPixels, out
                )
                return
            }
        }
        tightenGlyphBox(image, startX, endX, topRow, bottomRow, minInkPixels)?.let(out::add)
    }

    private fun tightenGlyphBox(
        image: BinaryImage,
        startX: Int,
        endX: Int,
        topRow: Int,
        bottomRow: Int,
        minInkPixels: Int,
    ): OcrGlyphBox? {
        var minX = endX + 1
        var maxX = startX - 1
        var minY = bottomRow + 1
        var maxY = topRow - 1
        var inkCount = 0
        for (y in topRow..bottomRow) {
            val rowOffset = y * image.width
            for (x in startX..endX) {
                if (image.pixels[rowOffset + x]) {
                    inkCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (inkCount < minInkPixels || maxX < minX || maxY < minY) return null
        return OcrGlyphBox(left = minX, right = maxX, top = minY, bottom = maxY)
    }

    private fun collapseHorizontalSpaces(line: String): String {
        val sb = StringBuilder(line.length)
        var inSpace = false
        for (ch in line) {
            if (ch == ' ') {
                if (sb.isNotEmpty()) inSpace = true
            } else {
                if (inSpace) {
                    sb.append(' ')
                    inSpace = false
                }
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun isDisallowedControlChar(ch: Char): Boolean {
        val code = ch.code
        return code < 0x20 ||
            code == 0x7F ||
            code in 0x80..0x9F ||
            code == 0xFEFF ||
            code == 0x200E ||
            code == 0x200F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069
    }

    private fun elapsedMillisSince(startNs: Long): Long =
        ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    private fun buildSupportedCharset(): CharArray {
        val chars = ArrayList<Char>(144)
        for (ch in 'A'..'Z') chars.add(ch)
        for (ch in 'a'..'z') chars.add(ch)
        for (ch in 'А'..'Я') chars.add(ch)
        chars.add('Ё')
        for (ch in 'а'..'я') chars.add(ch)
        chars.add('ё')
        for (ch in '0'..'9') chars.add(ch)
        for (ch in ".,:;!?-()/\"'") chars.add(ch)
        return chars.toCharArray()
    }
}
