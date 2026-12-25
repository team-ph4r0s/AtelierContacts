package team.pharos.dialer.recording

import kotlin.math.roundToInt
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
    val retentionDays: Int = 0
)

data class RecordingState(
    val status: RecordingStatus = RecordingStatus.IDLE,
    val activeCallId: String? = null,
    val startedAtMillis: Long = 0L,
    val elapsedSeconds: Long = 0L,
    val currentLevel: Float = 0f,
    val tierUsed: RecordingTier = RecordingTier.TIER_1_NATIVE,
    val errorMessage: String? = null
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
