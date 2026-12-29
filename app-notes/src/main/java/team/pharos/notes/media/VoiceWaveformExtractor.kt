package team.pharos.notes.media

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

const val DEFAULT_WAVEFORM_BAR_COUNT = 48
const val MIN_WAVEFORM_BAR = 0.08f

/**
 * Pure-Kotlin waveform math and bounded Android PCM peak extractor for local voice memos.
 *
 * Decoding enforces strict file-size, sample-count, and wall-time caps so malformed or
 * oversized audio files cannot exhaust memory or block playback UI.
 */
object VoiceWaveformExtractor {
    const val MAX_EXTRACT_FILE_BYTES: Long = 32L * 1024L * 1024L

    private const val MAX_DECODED_SAMPLES: Long = 60_000_000L
    private const val MAX_EXTRACT_WALL_NS: Long = 5_000_000_000L
    private const val MAX_IDLE_POLL_LOOPS = 400
    private const val CODEC_TIMEOUT_US = 10_000L
    private const val MAX_CACHE_ENTRIES = 64
    private const val MAX_FINE_BUCKETS = 1024
    private const val MAX_CHANNEL_COUNT = 8
    private const val MAX_DURATION_MINUTES_DISPLAY = 999_999L
    private const val MIN_FALLBACK_BAR = 0.15f
    private const val MAX_FALLBACK_BAR = 0.78f
    private const val PCM_16_SCALE = 32_768f
    private const val PCM_8_OFFSET = 128
    private const val PCM_8_SCALE = 128f
    private const val FNV_OFFSET_BASIS = -3750763034362895579L
    private const val FNV_PRIME = 1099511628211L

    private val cacheLock = Any()
    private val waveformCache = object : LinkedHashMap<String, List<Float>>(
        MAX_CACHE_ENTRIES,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Float>>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    /**
     * Computes RMS peaks across [barCount] evenly spaced buckets and normalizes the result
     * smoothly into `MIN_WAVEFORM_BAR..1.0f`. Handles empty, all-zero, short, and non-finite
     * inputs safely.
     */
    fun downsamplePeaks(
        rawAmplitudes: FloatArray,
        barCount: Int = DEFAULT_WAVEFORM_BAR_COUNT,
    ): List<Float> {
        if (barCount <= 0) return emptyList()
        if (rawAmplitudes.isEmpty()) {
            return List(barCount) { MIN_WAVEFORM_BAR }
        }

        val bucketRms = DoubleArray(barCount)
        val size = rawAmplitudes.size
        if (size >= barCount) {
            for (i in 0 until barCount) {
                val start = ((i.toLong() * size) / barCount).toInt()
                val rawEnd = (((i + 1).toLong() * size) / barCount).toInt()
                val end = rawEnd.coerceAtLeast(start + 1).coerceAtMost(size)
                var sumSquares = 0.0
                var count = 0
                for (j in start until end) {
                    val sample = sanitizeAmplitude(rawAmplitudes[j])
                    sumSquares += sample * sample
                    count++
                }
                bucketRms[i] = if (count > 0) sqrt(sumSquares / count) else 0.0
            }
        } else if (size == 1 || barCount == 1) {
            val single = sanitizeAmplitude(rawAmplitudes[0])
            for (i in 0 until barCount) {
                bucketRms[i] = single
            }
        } else {
            val sanitized = DoubleArray(size) { index -> sanitizeAmplitude(rawAmplitudes[index]) }
            val maxIndex = (size - 1).toDouble()
            val denom = (barCount - 1).toDouble()
            for (i in 0 until barCount) {
                val position = (i * maxIndex) / denom
                val low = floor(position).toInt().coerceIn(0, size - 1)
                val high = ceil(position).toInt().coerceIn(0, size - 1)
                val weight = position - low
                bucketRms[i] = sanitized[low] * (1.0 - weight) + sanitized[high] * weight
            }
        }

        var maxRms = 0.0
        for (value in bucketRms) {
            if (value.isFinite() && value > maxRms) {
                maxRms = value
            }
        }
        if (maxRms <= 0.0 || !maxRms.isFinite()) {
            return List(barCount) { MIN_WAVEFORM_BAR }
        }

        val range = 1.0f - MIN_WAVEFORM_BAR
        return List(barCount) { i ->
            val value = bucketRms[i]
            val normalized = if (value.isFinite() && value > 0.0) {
                (value / maxRms).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
            (MIN_WAVEFORM_BAR + normalized * range).coerceIn(MIN_WAVEFORM_BAR, 1.0f)
        }
    }

    /**
     * Converts a normalized scrubber [fraction] (`0f..1f`) into a safe `Int` millisecond position.
     */
    fun positionMsForFraction(fraction: Float, durationMs: Long): Int {
        if (durationMs <= 0L || !fraction.isFinite()) return 0
        val clampedFraction = fraction.coerceIn(0f, 1f)
        val maxIntDuration = durationMs.coerceAtMost(Int.MAX_VALUE.toLong())
        val raw = (clampedFraction.toDouble() * durationMs.toDouble()).roundToLong()
        return raw.coerceIn(0L, maxIntDuration).toInt()
    }

    /**
     * Converts a playback [positionMs] into a normalized scrubber fraction (`0f..1f`).
     */
    fun fractionForPositionMs(positionMs: Int, durationMs: Long): Float {
        if (durationMs <= 0L || positionMs <= 0) return 0f
        return (positionMs.toDouble() / durationMs.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Formats [durationMs] as tabular `mm:ss` (for example `00:00`, `01:24`, `12:05`).
     */
    fun formatDurationMmSs(durationMs: Long): String {
        if (durationMs <= 0L) return "00:00"
        val totalSeconds = durationMs / 1_000L
        val minutes = (totalSeconds / 60L).coerceAtMost(MAX_DURATION_MINUTES_DISPLAY)
        val seconds = totalSeconds % 60L
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }

    /**
     * Generates a deterministic, softly modulated organic envelope bounded in `0.15f..0.78f`
     * when decoding is unavailable or a file cannot be read.
     */
    fun fallbackEnvelope(
        seed: String,
        barCount: Int = DEFAULT_WAVEFORM_BAR_COUNT,
    ): List<Float> {
        if (barCount <= 0) return emptyList()
        var hash = fnv1a64(seed)
        val phaseA = nextUnitFloat(hash) * (2.0 * PI)
        hash = splitMix64(hash)
        val phaseB = nextUnitFloat(hash) * (2.0 * PI)
        val span = MAX_FALLBACK_BAR - MIN_FALLBACK_BAR

        return List(barCount) { index ->
            hash = splitMix64(hash)
            val t = if (barCount == 1) 0.5 else index.toDouble() / (barCount - 1).toDouble()
            val edgeTaper = 0.55 + 0.45 * sin(t * PI)
            val waveA = 0.5 + 0.5 * sin(t * PI * 3.1 + phaseA)
            val waveB = 0.5 + 0.5 * sin(t * PI * 7.3 + phaseB)
            val jitter = nextUnitFloat(hash)
            val combined = ((waveA * 0.42 + waveB * 0.28 + jitter * 0.30) * edgeTaper)
                .toFloat()
                .coerceIn(0f, 1f)
            (MIN_FALLBACK_BAR + combined * span).coerceIn(MIN_FALLBACK_BAR, MAX_FALLBACK_BAR)
        }
    }

    /**
     * Decodes [file] on [Dispatchers.IO] via [MediaExtractor] and [MediaCodec] to produce
     * [barCount] normalized waveform bars. Results are cached in a bounded LRU map (max 64).
     * Falls back cleanly to [fallbackEnvelope] when the file is missing, oversized, unreadable,
     * has no audio track, or fails decoding.
     */
    suspend fun extractWaveform(
        file: File,
        barCount: Int = DEFAULT_WAVEFORM_BAR_COUNT,
    ): List<Float> = withContext(Dispatchers.IO) {
        if (barCount <= 0) return@withContext emptyList()
        val fileLength = file.length()
        val fallbackSeed = "${file.name}:$fileLength"
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return@withContext fallbackEnvelope(fallbackSeed, barCount)
        }
        if (fileLength <= 0L) {
            return@withContext fallbackEnvelope(fallbackSeed, barCount)
        }

        val cacheKey = "${file.absolutePath}|$fileLength|${file.lastModified()}|$barCount"
        getCached(cacheKey)?.let { return@withContext it }

        val extracted = if (fileLength > MAX_EXTRACT_FILE_BYTES) {
            fallbackEnvelope(fallbackSeed, barCount)
        } else {
            try {
                decodeWaveformBars(file, barCount, fallbackSeed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                fallbackEnvelope(fallbackSeed, barCount)
            } catch (_: IllegalArgumentException) {
                fallbackEnvelope(fallbackSeed, barCount)
            } catch (_: IllegalStateException) {
                fallbackEnvelope(fallbackSeed, barCount)
            } catch (_: MediaCodec.CodecException) {
                fallbackEnvelope(fallbackSeed, barCount)
            } catch (_: SecurityException) {
                fallbackEnvelope(fallbackSeed, barCount)
            } catch (_: RuntimeException) {
                fallbackEnvelope(fallbackSeed, barCount)
            }
        }

        putCached(cacheKey, extracted)
        extracted
    }

    internal fun clearCache() {
        synchronized(cacheLock) {
            waveformCache.clear()
        }
    }

    private suspend fun decodeWaveformBars(
        file: File,
        barCount: Int,
        fallbackSeed: String,
    ): List<Float> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val audioTrackIndex = findAudioTrackIndex(extractor)
            if (audioTrackIndex < 0) {
                return fallbackEnvelope(fallbackSeed, barCount)
            }

            extractor.selectTrack(audioTrackIndex)
            val inputFormat = extractor.getTrackFormat(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: return fallbackEnvelope(fallbackSeed, barCount)
            val channels = readSafeInt(inputFormat, MediaFormat.KEY_CHANNEL_COUNT, defaultValue = 1)
            if (channels !in 1..MAX_CHANNEL_COUNT) {
                return fallbackEnvelope(fallbackSeed, barCount)
            }

            inputFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            val createdCodec = MediaCodec.createDecoderByType(mime)
            codec = createdCodec
            createdCodec.configure(inputFormat, null, null, 0)
            createdCodec.start()

            val accumulator = StreamingRmsAccumulator(MAX_FINE_BUCKETS)
            val bufferInfo = MediaCodec.BufferInfo()
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var inputDone = false
            var outputDone = false
            var totalSamples = 0L
            var idleLoops = 0
            val deadlineNs = System.nanoTime() + MAX_EXTRACT_WALL_NS

            while (!outputDone && totalSamples < MAX_DECODED_SAMPLES && System.nanoTime() < deadlineNs) {
                coroutineContext.ensureActive()
                var progressed = false

                if (!inputDone) {
                    val inputIndex = createdCodec.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inputIndex >= 0) {
                        progressed = true
                        val inputBuffer = createdCodec.getInputBuffer(inputIndex)
                        if (inputBuffer == null) {
                            createdCodec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            inputBuffer.clear()
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                createdCodec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                createdCodec.queueInputBuffer(inputIndex, 0, sampleSize, ptsUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = createdCodec.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        pcmEncoding = readSafeInt(
                            createdCodec.outputFormat,
                            MediaFormat.KEY_PCM_ENCODING,
                            defaultValue = AudioFormat.ENCODING_PCM_16BIT,
                        )
                    }
                    outputIndex >= 0 -> {
                        progressed = true
                        val outputBuffer = createdCodec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0 && bufferInfo.offset >= 0) {
                            val remainingCap = MAX_DECODED_SAMPLES - totalSamples
                            val consumed = consumePcmSamples(
                                buffer = outputBuffer,
                                offset = bufferInfo.offset,
                                size = bufferInfo.size,
                                pcmEncoding = pcmEncoding,
                                maxSamples = remainingCap,
                                accumulator = accumulator,
                            )
                            if (consumed < 0L) {
                                createdCodec.releaseOutputBuffer(outputIndex, false)
                                return fallbackEnvelope(fallbackSeed, barCount)
                            }
                            totalSamples += consumed
                        }
                        createdCodec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> Unit
                }

                if (progressed) {
                    idleLoops = 0
                } else {
                    idleLoops++
                    if (idleLoops >= MAX_IDLE_POLL_LOOPS) {
                        break
                    }
                }
            }

            val peaks = accumulator.toFloatArray()
            if (peaks.isEmpty()) {
                return fallbackEnvelope(fallbackSeed, barCount)
            }
            return downsamplePeaks(peaks, barCount)
        } finally {
            codec?.let { activeCodec ->
                runCatching { activeCodec.stop() }
                runCatching { activeCodec.release() }
            }
            runCatching { extractor.release() }
        }
    }

    private fun consumePcmSamples(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        pcmEncoding: Int,
        maxSamples: Long,
        accumulator: StreamingRmsAccumulator,
    ): Long {
        if (maxSamples <= 0L || offset < 0 || size <= 0 || offset >= buffer.capacity()) return 0L
        val end = (offset.toLong() + size.toLong()).coerceAtMost(buffer.capacity().toLong()).toInt()
        if (end <= offset) return 0L
        buffer.limit(end)
        buffer.position(offset)
        buffer.order(ByteOrder.LITTLE_ENDIAN)

        var consumed = 0L
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_16BIT -> {
                while (buffer.remaining() >= 2 && consumed < maxSamples) {
                    val sample = buffer.short.toFloat() / PCM_16_SCALE
                    accumulator.addSample(sample)
                    consumed++
                }
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                while (buffer.remaining() >= 4 && consumed < maxSamples) {
                    val sample = buffer.float
                    accumulator.addSample(sample)
                    consumed++
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                while (buffer.remaining() >= 1 && consumed < maxSamples) {
                    val unsigned = buffer.get().toInt() and 0xFF
                    val sample = (unsigned - PCM_8_OFFSET) / PCM_8_SCALE
                    accumulator.addSample(sample)
                    consumed++
                }
            }
            else -> return -1L
        }
        return consumed
    }

    private fun findAudioTrackIndex(extractor: MediaExtractor): Int {
        val count = extractor.trackCount
        for (index in 0 until count) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/", ignoreCase = true)) {
                return index
            }
        }
        return -1
    }

    private fun readSafeInt(format: MediaFormat, key: String, defaultValue: Int): Int =
        if (format.containsKey(key)) {
            try {
                format.getInteger(key)
            } catch (_: RuntimeException) {
                defaultValue
            }
        } else {
            defaultValue
        }

    private fun sanitizeAmplitude(value: Float): Double =
        if (value.isFinite()) value.toDouble() else 0.0

    private fun getCached(key: String): List<Float>? = synchronized(cacheLock) {
        waveformCache[key]
    }

    private fun putCached(key: String, bars: List<Float>) = synchronized(cacheLock) {
        waveformCache[key] = bars
    }

    private fun fnv1a64(input: String): Long {
        var hash = FNV_OFFSET_BASIS
        for (byte in input.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFFL)
            hash *= FNV_PRIME
        }
        return hash
    }

    private fun splitMix64(state: Long): Long {
        var z = state + -7046029254386353131L
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }

    private fun nextUnitFloat(hash: Long): Double {
        val unsigned24 = (hash ushr 40) and 0xFFFFFFL
        return unsigned24.toDouble() / 0x1000000L.toDouble()
    }

    /**
     * Bounded-memory RMS bucket accumulator that compacts adjacent pairs whenever capacity
     * is reached, preserving the full envelope regardless of missing duration metadata.
     */
    private class StreamingRmsAccumulator(
        private val maxBuckets: Int,
    ) {
        private val sumSquares = DoubleArray(maxBuckets)
        private val counts = LongArray(maxBuckets)
        private var samplesPerBucket: Long = 1L
        private var activeIndex: Int = 0

        fun addSample(rawSample: Float) {
            val sample = if (rawSample.isFinite()) rawSample.toDouble() else 0.0
            sumSquares[activeIndex] += sample * sample
            counts[activeIndex] += 1L
            if (counts[activeIndex] >= samplesPerBucket) {
                activeIndex++
                if (activeIndex >= maxBuckets) {
                    compact()
                }
            }
        }

        fun toFloatArray(): FloatArray {
            val usedCount = if (activeIndex < maxBuckets && counts[activeIndex] > 0L) {
                activeIndex + 1
            } else {
                activeIndex
            }
            if (usedCount <= 0) return FloatArray(0)
            return FloatArray(usedCount) { index ->
                val count = counts[index]
                if (count <= 0L) 0f else sqrt(sumSquares[index] / count.toDouble()).toFloat()
            }
        }

        private fun compact() {
            val half = maxBuckets / 2
            for (i in 0 until half) {
                val left = i * 2
                val right = left + 1
                sumSquares[i] = sumSquares[left] + sumSquares[right]
                counts[i] = counts[left] + counts[right]
            }
            for (i in half until maxBuckets) {
                sumSquares[i] = 0.0
                counts[i] = 0L
            }
            samplesPerBucket = (samplesPerBucket * 2L).coerceAtLeast(2L)
            activeIndex = half
        }
    }
}
