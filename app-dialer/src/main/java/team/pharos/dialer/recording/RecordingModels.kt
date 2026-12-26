package team.pharos.dialer.recording

import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt
import kotlin.math.sqrt
import team.pharos.common.PhoneNormalizer

enum class RecordingTier {
    TIER_1_NATIVE,
    TIER_2_SHIZUKU,
    TIER_3_ROOT_VOICE_CALL
}

enum class RecordingFormat(val extension: String, val mimeType: String) {
    M4A("m4a", "audio/mp4"),
    OPUS("ogg", "audio/ogg"),
    WAV("wav", "audio/wav")
}

enum class AutoRecordMode {
    OFF,
    ALL_CALLS,
    UNKNOWN_ONLY,
    ALLOWLIST_ONLY,
    EXCEPT_DENYLIST
}

enum class RecordingStatus {
    IDLE,
    RECORDING,
    SEALING,
    ERROR
}

data class RecordingConfig(
    val autoRecordMode: AutoRecordMode = AutoRecordMode.OFF,
    val preferredFormat: RecordingFormat = RecordingFormat.M4A,
    val preferredTier: RecordingTier = RecordingTier.TIER_1_NATIVE,
    val speakerphoneAssist: Boolean = false,
    val playComplianceTone: Boolean = false,
    val retentionDays: Int = 0,
    val legalConsentAcknowledged: Boolean = false
)

data class RecordingState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val activeCallId: String? = null,
    val startedAtMillis: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val currentLevel: Float = 0f,
    val tierUsed: RecordingTier = RecordingTier.TIER_1_NATIVE,
    val errorMessage: String? = null,
    val isSilenceWarning: Boolean = false,
    val warningMessage: String? = null,
    val activeFormat: RecordingFormat? = null,
    val activeSampleRateHz: Int? = null,
    val activeAudioSource: Int? = null
)

data class SimpleRecordingRule(
    val targetNumber: String,
    val allow: Boolean
)

object RecordingRuleEvaluator {
    fun shouldAutoRecord(
        mode: AutoRecordMode,
        phoneNumber: String?,
        isKnownContact: Boolean,
        rules: List<SimpleRecordingRule>
    ): Boolean {
        if (mode == AutoRecordMode.OFF) return false

        val normalizedTarget = normalizeKey(phoneNumber)
        var hasAllow = false
        var hasDeny = false

        if (normalizedTarget.isNotEmpty() && rules.isNotEmpty()) {
            for (rule in rules) {
                val ruleKey = normalizeKey(rule.targetNumber)
                if (ruleKey.isNotEmpty() && ruleKey == normalizedTarget) {
                    if (rule.allow) {
                        hasAllow = true
                    } else {
                        hasDeny = true
                    }
                }
            }
        }

        return when (mode) {
            AutoRecordMode.OFF -> false
            AutoRecordMode.ALL_CALLS,
            AutoRecordMode.EXCEPT_DENYLIST -> !hasDeny
            AutoRecordMode.UNKNOWN_ONLY -> when {
                hasDeny -> false
                hasAllow -> true
                else -> !isKnownContact
            }
            AutoRecordMode.ALLOWLIST_ONLY -> !hasDeny && hasAllow
        }
    }

    private fun normalizeKey(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return PhoneNormalizer.normalize(trimmed) ?: PhoneNormalizer.searchableDigits(trimmed)
    }
}

object WaveformSampler {
    const val DEFAULT_BAR_COUNT: Int = 64
    private const val MAX_ENCODED_PEAK: Int = 100
    private const val MAX_DECODE_TOKENS: Int = 16_384

    fun downsample(
        rawSamples: List<Float>,
        targetBars: Int = DEFAULT_BAR_COUNT
    ): List<Float> {
        if (targetBars <= 0) return emptyList()
        if (rawSamples.isEmpty()) return List(targetBars) { 0f }
        if (rawSamples.size == targetBars) return rawSamples.map(::sanitizeUnitFloat)
        if (rawSamples.size == 1) {
            val value = sanitizeUnitFloat(rawSamples[0])
            return List(targetBars) { value }
        }
        return if (rawSamples.size > targetBars) {
            bucketPeak(rawSamples, targetBars)
        } else {
            interpolateLinear(rawSamples, targetBars)
        }
    }

    fun encodePeaks(peaks: List<Float>): String {
        if (peaks.isEmpty()) return ""
        return peaks.joinToString(",") { peak ->
            (sanitizeUnitFloat(peak) * MAX_ENCODED_PEAK)
                .roundToInt()
                .coerceIn(0, MAX_ENCODED_PEAK)
                .toString()
        }
    }

    fun decodePeaks(
        raw: String,
        targetBars: Int = DEFAULT_BAR_COUNT
    ): List<Float> {
        if (targetBars <= 0) return emptyList()
        if (raw.isBlank()) return List(targetBars) { 0f }

        val parsed = ArrayList<Float>()
        for (token in raw.splitToSequence(',')) {
            if (parsed.size >= MAX_DECODE_TOKENS) break
            val intValue = token.trim().toIntOrNull() ?: continue
            val clamped = intValue.coerceIn(0, MAX_ENCODED_PEAK)
            parsed.add(clamped / MAX_ENCODED_PEAK.toFloat())
        }
        return downsample(parsed, targetBars)
    }

    private fun bucketPeak(rawSamples: List<Float>, targetBars: Int): List<Float> {
        val size = rawSamples.size
        val result = ArrayList<Float>(targetBars)
        for (i in 0 until targetBars) {
            val start = ((i.toLong() * size) / targetBars).toInt()
            val end = (((i + 1).toLong() * size) / targetBars)
                .toInt()
                .coerceAtLeast(start + 1)
                .coerceAtMost(size)
            var peak = 0f
            for (j in start until end) {
                val sample = sanitizeUnitFloat(rawSamples[j])
                if (sample > peak) peak = sample
            }
            result.add(peak)
        }
        return result
    }

    private fun interpolateLinear(rawSamples: List<Float>, targetBars: Int): List<Float> {
        val lastIndex = rawSamples.size - 1
        val result = ArrayList<Float>(targetBars)
        for (i in 0 until targetBars) {
            val position = if (targetBars == 1) {
                0f
            } else {
                i.toFloat() * lastIndex / (targetBars - 1)
            }
            val low = position.toInt().coerceIn(0, lastIndex)
            val high = (low + 1).coerceAtMost(lastIndex)
            val fraction = position - low
            val startValue = sanitizeUnitFloat(rawSamples[low])
            val endValue = sanitizeUnitFloat(rawSamples[high])
            result.add((startValue + (endValue - startValue) * fraction).coerceIn(0f, 1f))
        }
        return result
    }

    private fun sanitizeUnitFloat(value: Float): Float =
        if (!value.isFinite()) 0f else value.coerceIn(0f, 1f)
}

/**
 * Pure-Kotlin fallback policy for audio sources, formats, and sample rates.
 *
 * Uses Android `MediaRecorder.AudioSource` constant values directly so unit tests
 * run on the JVM without Android framework stubs.
 */
object RecordingFallbackPolicy {
    const val ANDROID_API_Q: Int = 29

    const val AUDIO_SOURCE_DEFAULT: Int = 0
    const val AUDIO_SOURCE_MIC: Int = 1
    const val AUDIO_SOURCE_VOICE_CALL: Int = 4
    const val AUDIO_SOURCE_VOICE_RECOGNITION: Int = 6
    const val AUDIO_SOURCE_VOICE_COMMUNICATION: Int = 7

    val DEFAULT_SOURCE_PRIORITY: List<Int> = listOf(
        AUDIO_SOURCE_VOICE_RECOGNITION,
        AUDIO_SOURCE_VOICE_COMMUNICATION,
        AUDIO_SOURCE_MIC,
        AUDIO_SOURCE_DEFAULT
    )

    val SAMPLE_RATE_PRIORITY: List<Int> = listOf(
        48_000,
        44_100,
        16_000,
        8_000
    )

    /**
     * Builds the ordered audio source fallback chain.
     *
     * Standard (non-privileged) captures always try `VOICE_RECOGNITION`,
     * `VOICE_COMMUNICATION`, `MIC`, and `DEFAULT` in that order. When
     * [isPrivilegedVoiceCall] is true (or [preferredSource] is `VOICE_CALL`),
     * `VOICE_CALL` is attempted first before degrading to the standard chain.
     */
    fun buildAudioSourceFallbackChain(
        preferredSource: Int,
        isPrivilegedVoiceCall: Boolean = false
    ): List<Int> {
        val result = ArrayList<Int>(DEFAULT_SOURCE_PRIORITY.size + 1)
        if (isPrivilegedVoiceCall || preferredSource == AUDIO_SOURCE_VOICE_CALL) {
            result.add(AUDIO_SOURCE_VOICE_CALL)
        }
        for (source in DEFAULT_SOURCE_PRIORITY) {
            if (source !in result) {
                result.add(source)
            }
        }
        return result
    }

    /**
     * Builds the codec/container fallback chain ending in uncompressed PCM WAV.
     *
     * On API 29+ with Opus support, [RecordingFormat.OPUS] degrades to
     * [RecordingFormat.M4A] and then [RecordingFormat.WAV].
     */
    fun buildFormatFallbackChain(
        preferred: RecordingFormat,
        sdkInt: Int,
        opusSupported: Boolean = true
    ): List<RecordingFormat> {
        val chain = ArrayList<RecordingFormat>(3)
        when (preferred) {
            RecordingFormat.OPUS -> {
                if (sdkInt >= ANDROID_API_Q && opusSupported) {
                    chain.add(RecordingFormat.OPUS)
                }
                chain.add(RecordingFormat.M4A)
                chain.add(RecordingFormat.WAV)
            }
            RecordingFormat.M4A -> {
                chain.add(RecordingFormat.M4A)
                chain.add(RecordingFormat.WAV)
            }
            RecordingFormat.WAV -> {
                chain.add(RecordingFormat.WAV)
            }
        }
        return chain
    }

    /**
     * Filters [candidates] in priority order to sample rates for which
     * [minBufferSizeProvider] reports a strictly positive buffer size.
     */
    fun selectSupportedSampleRates(
        candidates: List<Int> = SAMPLE_RATE_PRIORITY,
        minBufferSizeProvider: (Int) -> Int
    ): List<Int> = candidates.filter { rate ->
        rate > 0 && runCatching { minBufferSizeProvider(rate) > 0 }.getOrDefault(false)
    }
}

/**
 * Immutable snapshot tracked by [RecordingSilenceDetector].
 */
data class SilenceWatchdogState(
    val firstSilentAtMs: Long? = null,
    val isSilenceWarningActive: Boolean = false,
    val hasEverHeardAudio: Boolean = false,
    val warningEverTriggered: Boolean = false
)

/**
 * Pure-Kotlin RMS energy calculator and sustained-silence watchdog.
 */
object RecordingSilenceDetector {
    const val DEFAULT_SILENCE_THRESHOLD: Float = 0.008f
    const val DEFAULT_SUSTAINED_SILENCE_MS: Long = 5_000L
    const val DEFAULT_RMS_WINDOW_SIZE: Int = 5
    private const val PCM_16_MAX_DOUBLE: Double = 32_768.0

    /**
     * Computes normalized RMS energy in `[0f, 1f]` over the first [count] PCM-16 samples.
     */
    fun computePcm16RmsNormalized(samples: ShortArray, count: Int): Float {
        if (count <= 0 || samples.isEmpty()) return 0f
        val safeCount = count.coerceAtMost(samples.size)
        var sumSquares = 0.0
        for (i in 0 until safeCount) {
            val value = samples[i].toDouble()
            sumSquares += value * value
        }
        return (sqrt(sumSquares / safeCount) / PCM_16_MAX_DOUBLE).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Appends [sample] to a bounded immutable rolling window.
     */
    fun pushWindowSample(
        window: List<Float>,
        sample: Float,
        maxSize: Int = DEFAULT_RMS_WINDOW_SIZE
    ): List<Float> {
        if (maxSize <= 0) return emptyList()
        val sanitized = if (sample.isFinite()) sample.coerceIn(0f, 1f) else 0f
        val dropCount = (window.size + 1 - maxSize).coerceAtLeast(0)
        return ArrayList<Float>((window.size - dropCount + 1).coerceAtLeast(1)).apply {
            for (i in dropCount until window.size) {
                val existing = window[i]
                add(if (existing.isFinite()) existing.coerceIn(0f, 1f) else 0f)
            }
            add(sanitized)
        }
    }

    /**
     * Computes the RMS energy of a rolling window of normalized `[0f, 1f]` levels.
     */
    fun computeWindowRms(window: Collection<Float>): Float {
        if (window.isEmpty()) return 0f
        var sumSquares = 0.0
        for (value in window) {
            val sanitized = if (value.isFinite()) value.coerceIn(0f, 1f).toDouble() else 0.0
            sumSquares += sanitized * sanitized
        }
        return sqrt(sumSquares / window.size).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Advances the silence watchdog state immutably for a newly observed [level] at [timestampMs].
     */
    fun update(
        state: SilenceWatchdogState,
        level: Float,
        timestampMs: Long,
        silenceThreshold: Float = DEFAULT_SILENCE_THRESHOLD,
        sustainedSilenceMs: Long = DEFAULT_SUSTAINED_SILENCE_MS
    ): SilenceWatchdogState {
        val sanitized = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
        if (sanitized >= silenceThreshold) {
            return SilenceWatchdogState(
                firstSilentAtMs = null,
                isSilenceWarningActive = false,
                hasEverHeardAudio = true,
                warningEverTriggered = state.warningEverTriggered
            )
        }
        val silenceStart = state.firstSilentAtMs ?: timestampMs
        val elapsedSilentMs = (timestampMs - silenceStart).coerceAtLeast(0L)
        val shouldWarn = elapsedSilentMs >= sustainedSilenceMs
        return state.copy(
            firstSilentAtMs = silenceStart,
            isSilenceWarningActive = shouldWarn,
            warningEverTriggered = state.warningEverTriggered || shouldWarn
        )
    }
}

sealed class RecordingValidationResult {
    data class Valid(val sizeBytes: Long, val payloadBytes: Long) : RecordingValidationResult()
    data class Invalid(val reason: String) : RecordingValidationResult()
}

/**
 * Pure-Kotlin validator rejecting empty 44-byte WAV headers, truncated containers,
 * and tiny/corrupt M4A or OGG Opus recordings before encryption sealing.
 */
object RecordingFileValidator {
    const val WAV_HEADER_SIZE: Long = 44L
    const val MIN_WAV_PAYLOAD_BYTES: Long = 1_600L // ~100 ms at 8 kHz 16-bit mono PCM
    const val MIN_M4A_SIZE_BYTES: Long = 512L
    const val MIN_OPUS_SIZE_BYTES: Long = 256L
    const val MIN_DURATION_MS: Long = 250L
    private const val HEADER_READ_BYTES: Int = 64

    private val VALID_MP4_BOX_TYPES = setOf("ftyp", "moov", "mdat", "free", "wide")

    fun validate(
        file: File,
        format: RecordingFormat,
        durationMs: Long
    ): RecordingValidationResult {
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return RecordingValidationResult.Invalid("Recording file is missing or unreadable.")
        }
        val fileLength = file.length()
        if (fileLength <= 0L) {
            return RecordingValidationResult.Invalid("Recording file is empty.")
        }
        val toRead = minOf(fileLength, HEADER_READ_BYTES.toLong()).toInt()
        val header = ByteArray(toRead)
        val bytesRead = runCatching {
            FileInputStream(file).use { input ->
                var offset = 0
                while (offset < toRead) {
                    val read = input.read(header, offset, toRead - offset)
                    if (read <= 0) break
                    offset += read
                }
                offset
            }
        }.getOrDefault(0)
        val trimmedHeader = if (bytesRead == header.size) header else header.copyOf(bytesRead)
        return validateHeaderBytes(
            header = trimmedHeader,
            fileLength = fileLength,
            format = format,
            durationMs = durationMs
        )
    }

    fun validateHeaderBytes(
        header: ByteArray,
        fileLength: Long,
        format: RecordingFormat,
        durationMs: Long
    ): RecordingValidationResult {
        if (fileLength <= 0L) {
            return RecordingValidationResult.Invalid("Recording file is empty.")
        }
        if (durationMs in 0L until MIN_DURATION_MS) {
            return RecordingValidationResult.Invalid("Recording is too short to save.")
        }
        return when (format) {
            RecordingFormat.WAV -> validateWav(header, fileLength)
            RecordingFormat.M4A -> validateM4a(header, fileLength)
            RecordingFormat.OPUS -> validateOggOpus(header, fileLength)
        }
    }

    private fun validateWav(header: ByteArray, fileLength: Long): RecordingValidationResult {
        if (fileLength <= WAV_HEADER_SIZE) {
            return RecordingValidationResult.Invalid("Recording contains only an empty WAV header.")
        }
        if (header.size < WAV_HEADER_SIZE.toInt()) {
            return RecordingValidationResult.Invalid("WAV header is truncated.")
        }
        val isRiff = asciiEquals(header, 0, "RIFF")
        val isWave = asciiEquals(header, 8, "WAVE")
        val isFmt = asciiEquals(header, 12, "fmt ")
        if (!isRiff || !isWave || !isFmt) {
            return RecordingValidationResult.Invalid("WAV header signature is invalid.")
        }
        val rawPayload = fileLength - WAV_HEADER_SIZE
        val declaredDataBytes = if (asciiEquals(header, 36, "data")) {
            readLittleEndianUInt32(header, 40)
        } else {
            rawPayload
        }
        val effectivePayload = minOf(rawPayload, declaredDataBytes)
        if (effectivePayload < MIN_WAV_PAYLOAD_BYTES) {
            return RecordingValidationResult.Invalid("WAV recording contains insufficient audio data.")
        }
        return RecordingValidationResult.Valid(sizeBytes = fileLength, payloadBytes = effectivePayload)
    }

    private fun validateM4a(header: ByteArray, fileLength: Long): RecordingValidationResult {
        if (fileLength < MIN_M4A_SIZE_BYTES) {
            return RecordingValidationResult.Invalid("M4A recording file is too small.")
        }
        if (header.size < 8) {
            return RecordingValidationResult.Invalid("M4A container header is truncated.")
        }
        val boxSize = readBigEndianUInt32(header, 0)
        val boxType = asciiSlice(header, 4, 4)
        val validBoxSize = boxSize == 0L || boxSize == 1L || boxSize >= 8L
        if (!validBoxSize || boxType !in VALID_MP4_BOX_TYPES) {
            return RecordingValidationResult.Invalid("M4A container header is invalid.")
        }
        return RecordingValidationResult.Valid(sizeBytes = fileLength, payloadBytes = fileLength)
    }

    private fun validateOggOpus(header: ByteArray, fileLength: Long): RecordingValidationResult {
        if (fileLength < MIN_OPUS_SIZE_BYTES) {
            return RecordingValidationResult.Invalid("Opus recording file is too small.")
        }
        if (header.size < 4 || !asciiEquals(header, 0, "OggS")) {
            return RecordingValidationResult.Invalid("Opus OGG container header is invalid.")
        }
        return RecordingValidationResult.Valid(sizeBytes = fileLength, payloadBytes = fileLength)
    }

    private fun asciiEquals(bytes: ByteArray, offset: Int, expected: String): Boolean {
        if (offset < 0 || offset + expected.length > bytes.size) return false
        for (i in expected.indices) {
            if (bytes[offset + i] != expected[i].code.toByte()) return false
        }
        return true
    }

    private fun asciiSlice(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > bytes.size) return ""
        return buildString(length) {
            for (i in 0 until length) {
                append((bytes[offset + i].toInt() and 0xFF).toChar())
            }
        }
    }

    private fun readLittleEndianUInt32(bytes: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 4 > bytes.size) return 0L
        return ((bytes[offset].toLong() and 0xFFL)) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
    }

    private fun readBigEndianUInt32(bytes: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 4 > bytes.size) return 0L
        return ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 3].toLong() and 0xFFL))
    }
}
