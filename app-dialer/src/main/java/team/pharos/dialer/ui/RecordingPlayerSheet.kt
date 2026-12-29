package team.pharos.dialer.ui

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.DateTimeFormatters
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.KeystoreKeyInvalidatedException
import team.pharos.crypto.PharosVaultStream
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.EncryptedRecordingStore
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.WaveformSampler

internal const val RECORDING_PLAYER_WAVEFORM_BAR_COUNT = 64
internal const val RECORDING_PLAYER_SCRUBBER_MIN_HEIGHT_DP = 64
internal const val RECORDING_PLAYER_MIN_TOUCH_TARGET_DP = 48
internal val RECORDING_PLAYER_SPEED_OPTIONS = listOf(0.5f, 1.0f, 1.5f, 2.0f)

private const val WAVEFORM_BAR_COUNT = RECORDING_PLAYER_WAVEFORM_BAR_COUNT
private const val SKIP_INTERVAL_MS = 10_000L
private const val POLL_INTERVAL_MS = 80L
private const val SHARED_DIR_NAME = EncryptedRecordingStore.SHARED_DIR_NAME
private const val SHARED_CLEANUP_AGE_MS = 300_000L
private const val IO_COPY_BUFFER_BYTES = 32 * 1024
private const val MIN_BAR_FRACTION = 0.08f
private const val MIN_MEANINGFUL_PEAK = 0.02f
private const val BAR_GAP_RATIO = 0.36f
private const val UNPLAYED_BAR_ALPHA = 0.28f
private const val PCM_16_MAX_DOUBLE = 32_768.0
private const val WAV_HEADER_PROBE_BYTES = 12
private const val WAV_CHUNK_HEADER_BYTES = 8
private const val WAV_FORMAT_PCM = 1
private const val WAV_BITS_PER_SAMPLE_16 = 16
private const val MAX_WAV_HEADER_SCAN_BYTES = 64 * 1024L
private const val WAVEFORM_EXTRACT_TIMEOUT_NANOS = 2_500_000_000L
private const val MAX_CODEC_DECODE_ITERATIONS = 480
private const val CODEC_DEQUEUE_TIMEOUT_US = 8_000L
private const val FALLBACK_MIN_AMPLITUDE = 0.16f
private const val FALLBACK_MAX_AMPLITUDE = 0.72f
private const val SPEED_MATCH_EPSILON = 0.01f

private val PlaybackSpeeds = RECORDING_PLAYER_SPEED_OPTIONS
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val SpeedChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val WaveformHeight = RECORDING_PLAYER_SCRUBBER_MIN_HEIGHT_DP.dp
private val PlayButtonSize = 60.dp
private val SkipIconSize = 26.dp
private val ActionIconSize = 18.dp
private val HairlineWidth = 0.5.dp
private val SpinnerSize = 24.dp
private val SpinnerStroke = 2.5.dp
private val ScrubberCursorWidth = 2.5.dp
private val ScrubberThumbRadiusIdle = 4.dp
private val ScrubberThumbRadiusActive = 6.dp
private val SpeedChipMinHeight = PharosSpacing.minTouchTarget

internal fun shouldReleasePlayerOnLifecycleEvent(event: Lifecycle.Event): Boolean =
    event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY

internal fun nextPlaybackSpeed(
    currentSpeed: Float,
    options: List<Float> = RECORDING_PLAYER_SPEED_OPTIONS
): Float {
    if (options.isEmpty()) return 1.0f
    val currentIndex = options.indexOfFirst { abs(it - currentSpeed) < SPEED_MATCH_EPSILON }
    if (currentIndex < 0) return options.firstOrNull { abs(it - 1.0f) < SPEED_MATCH_EPSILON } ?: options.first()
    return options[(currentIndex + 1) % options.size]
}

internal fun formatPlaybackSpeedValue(speed: Float): String {
    if (!speed.isFinite() || speed <= 0f) return "1"
    return if (speed == speed.toInt().toFloat()) {
        speed.toInt().toString()
    } else {
        String.format(Locale.ROOT, "%.2f", speed).trimEnd('0').trimEnd('.')
    }
}

internal fun computeSeekPreviewMillis(fraction: Float, durationMs: Long): Long {
    val safeDuration = durationMs.coerceAtLeast(0L)
    if (safeDuration == 0L || !fraction.isFinite()) return 0L
    val clamped = fraction.coerceIn(0f, 1f)
    return (clamped.toDouble() * safeDuration.toDouble()).toLong().coerceIn(0L, safeDuration)
}

internal fun formatRecordingCodecLabel(rawFormat: String): String = when (resolveRecordingFormat(rawFormat)) {
    RecordingFormat.M4A -> "M4A"
    RecordingFormat.OPUS -> "Opus"
    RecordingFormat.WAV -> "WAV"
}

internal fun hasMeaningfulWaveform(peaks: List<Float>): Boolean =
    peaks.any { it.isFinite() && it >= MIN_MEANINGFUL_PEAK }

internal fun buildFallbackWaveform(
    barCount: Int = RECORDING_PLAYER_WAVEFORM_BAR_COUNT,
    seed: Long = 0L
): List<Float> {
    if (barCount <= 0) return emptyList()
    if (barCount == 1) return listOf(0.36f)
    val phaseA = ((seed and 0xFFL).toDouble() / 255.0) * PI
    val phaseB = (((seed ushr 8) and 0xFFL).toDouble() / 255.0) * PI
    return List(barCount) { index ->
        val t = index.toDouble() / (barCount - 1).toDouble()
        val envelope = 0.55 + 0.45 * sin(t * PI)
        val modulation = 0.5 + 0.30 * sin(t * 7.0 * PI + phaseA) + 0.20 * sin(t * 15.0 * PI + phaseB)
        val normalized = (envelope * modulation).toFloat().coerceIn(0f, 1f)
        (FALLBACK_MIN_AMPLITUDE + normalized * (FALLBACK_MAX_AMPLITUDE - FALLBACK_MIN_AMPLITUDE))
            .coerceIn(0f, 1f)
    }
}

internal fun isEncryptedContainerHeader(header: ByteArray, length: Int = header.size): Boolean {
    val safeLen = length.coerceIn(0, header.size)
    if (safeLen < 4) return false
    val isPharPrefix = header[0] == 'P'.code.toByte() &&
        header[1] == 'H'.code.toByte() &&
        header[2] == 'A'.code.toByte() &&
        header[3] == 'R'.code.toByte()
    val isPhrkPrefix = header[0] == 'P'.code.toByte() &&
        header[1] == 'H'.code.toByte() &&
        header[2] == 'R'.code.toByte() &&
        header[3] == 'K'.code.toByte()
    if (isPharPrefix || isPhrkPrefix) return true
    val slice = if (safeLen == header.size) header else header.copyOf(safeLen)
    return PharosVaultStream.isPhrk01(slice) ||
        PharosVaultStream.isPhrk02(slice) ||
        PharosVaultStream.isPhar03(slice) ||
        PharosVaultStream.inspectCipherSuite(slice) != null
}

internal fun extractWaveformFromPcm16Bytes(
    bytes: ByteArray,
    dataOffset: Int = 0,
    dataLength: Int = bytes.size - dataOffset,
    targetBars: Int = RECORDING_PLAYER_WAVEFORM_BAR_COUNT
): List<Float> {
    if (targetBars <= 0) return emptyList()
    val safeOffset = dataOffset.coerceIn(0, bytes.size)
    val safeLength = dataLength.coerceIn(0, bytes.size - safeOffset)
    val totalSamples = safeLength / 2
    if (totalSamples <= 0) return List(targetBars) { 0f }

    val bucketCount = minOf(targetBars, totalSamples)
    val rawLevels = ArrayList<Float>(bucketCount)
    for (bucket in 0 until bucketCount) {
        val startSample = ((bucket.toLong() * totalSamples) / bucketCount).toInt()
        val endSample = (((bucket + 1).toLong() * totalSamples) / bucketCount)
            .toInt()
            .coerceAtLeast(startSample + 1)
            .coerceAtMost(totalSamples)
        var sumSquares = 0.0
        var count = 0
        for (sampleIndex in startSample until endSample) {
            val bytePos = safeOffset + sampleIndex * 2
            val low = bytes[bytePos].toInt() and 0xFF
            val high = bytes[bytePos + 1].toInt() shl 8
            val sample = (low or high).toShort().toDouble()
            sumSquares += sample * sample
            count += 1
        }
        val rms = if (count > 0) {
            (sqrt(sumSquares / count) / PCM_16_MAX_DOUBLE).toFloat().coerceIn(0f, 1f)
        } else {
            0f
        }
        rawLevels.add(rms)
    }
    return WaveformSampler.downsample(rawLevels, targetBars)
}

internal fun extractWaveformFromWavBytes(
    bytes: ByteArray,
    targetBars: Int = RECORDING_PLAYER_WAVEFORM_BAR_COUNT
): List<Float>? {
    if (targetBars <= 0 || bytes.size < WAV_HEADER_PROBE_BYTES) return null
    if (isEncryptedContainerHeader(bytes)) return null
    if (!matchesAscii(bytes, 0, "RIFF") || !matchesAscii(bytes, 8, "WAVE")) return null

    var offset = WAV_HEADER_PROBE_BYTES
    var isPcm16 = false
    var dataOffset = -1
    var dataSize = 0
    while (offset + WAV_CHUNK_HEADER_BYTES <= bytes.size) {
        val chunkSizeLong = readLeUInt32(bytes, offset + 4)
        val payloadOffset = offset + WAV_CHUNK_HEADER_BYTES
        val availableBytes = (bytes.size - payloadOffset).coerceAtLeast(0).toLong()
        val boundedChunkSize = chunkSizeLong.coerceAtMost(availableBytes).toInt()
        when {
            matchesAscii(bytes, offset, "fmt ") -> {
                if (boundedChunkSize >= 16) {
                    val audioFormat = readLeUInt16(bytes, payloadOffset)
                    val bitsPerSample = readLeUInt16(bytes, payloadOffset + 14)
                    isPcm16 = audioFormat == WAV_FORMAT_PCM && bitsPerSample == WAV_BITS_PER_SAMPLE_16
                }
            }
            matchesAscii(bytes, offset, "data") -> {
                dataOffset = payloadOffset
                dataSize = boundedChunkSize
                break
            }
        }
        val paddedAdvance = chunkSizeLong + (chunkSizeLong and 1L)
        if (paddedAdvance < 0L || payloadOffset.toLong() + paddedAdvance > bytes.size.toLong()) break
        offset = (payloadOffset.toLong() + paddedAdvance).toInt()
    }

    if (!isPcm16 || dataOffset < 0 || dataSize < 2) return null
    val peaks = extractWaveformFromPcm16Bytes(
        bytes = bytes,
        dataOffset = dataOffset,
        dataLength = dataSize,
        targetBars = targetBars
    )
    return peaks.takeIf(::hasMeaningfulWaveform)
}

internal suspend fun extractWaveformFromWavFile(
    file: File,
    targetBars: Int = RECORDING_PLAYER_WAVEFORM_BAR_COUNT
): List<Float>? {
    coroutineContext.ensureActive()
    if (targetBars <= 0 || !file.exists() || !file.isFile || !file.canRead()) return null
    val fileLength = file.length()
    if (fileLength < WAV_HEADER_PROBE_BYTES) return null

    return BufferedInputStream(FileInputStream(file), IO_COPY_BUFFER_BYTES).use { input ->
        val riffHeader = ByteArray(WAV_HEADER_PROBE_BYTES)
        if (readExact(input, riffHeader) < WAV_HEADER_PROBE_BYTES) return@use null
        if (isEncryptedContainerHeader(riffHeader)) return@use null
        if (!matchesAscii(riffHeader, 0, "RIFF") || !matchesAscii(riffHeader, 8, "WAVE")) return@use null

        var position = WAV_HEADER_PROBE_BYTES.toLong()
        var isPcm16 = false
        var dataPayloadBytes = -1L
        val chunkHeader = ByteArray(WAV_CHUNK_HEADER_BYTES)

        while (position + WAV_CHUNK_HEADER_BYTES <= fileLength && position <= MAX_WAV_HEADER_SCAN_BYTES) {
            coroutineContext.ensureActive()
            if (readExact(input, chunkHeader) < WAV_CHUNK_HEADER_BYTES) break
            position += WAV_CHUNK_HEADER_BYTES
            val chunkSize = readLeUInt32(chunkHeader, 4)
            val remainingInFile = (fileLength - position).coerceAtLeast(0L)
            val safeChunkSize = chunkSize.coerceAtMost(remainingInFile)

            when {
                matchesAscii(chunkHeader, 0, "fmt ") -> {
                    if (safeChunkSize < 16L) return@use null
                    val fmtBytes = ByteArray(16)
                    if (readExact(input, fmtBytes) < 16) return@use null
                    position += 16L
                    val audioFormat = readLeUInt16(fmtBytes, 0)
                    val bitsPerSample = readLeUInt16(fmtBytes, 14)
                    isPcm16 = audioFormat == WAV_FORMAT_PCM && bitsPerSample == WAV_BITS_PER_SAMPLE_16
                    val remainingFmt = (safeChunkSize - 16L) + (chunkSize and 1L)
                    position += skipExact(input, remainingFmt)
                }
                matchesAscii(chunkHeader, 0, "data") -> {
                    dataPayloadBytes = safeChunkSize
                    break
                }
                else -> {
                    val toSkip = safeChunkSize + (chunkSize and 1L)
                    position += skipExact(input, toSkip)
                }
            }
        }

        if (!isPcm16 || dataPayloadBytes < 2L) return@use null
        val totalSamples = dataPayloadBytes / 2L
        if (totalSamples <= 0L) return@use null

        val bucketSquares = DoubleArray(targetBars)
        val bucketCounts = LongArray(targetBars)
        val buffer = ByteArray(IO_COPY_BUFFER_BYTES)
        var processedBytes = 0L
        var carryByte = -1
        var sampleIndex = 0L

        while (processedBytes < dataPayloadBytes) {
            coroutineContext.ensureActive()
            val toRead = minOf(buffer.size.toLong(), dataPayloadBytes - processedBytes).toInt()
            val read = input.read(buffer, 0, toRead)
            if (read <= 0) break
            processedBytes += read.toLong()

            var i = 0
            if (carryByte >= 0 && i < read) {
                val low = carryByte
                val high = buffer[i].toInt() shl 8
                val sample = (low or high).toShort().toDouble()
                val bucket = ((sampleIndex * targetBars) / totalSamples).toInt().coerceIn(0, targetBars - 1)
                bucketSquares[bucket] += sample * sample
                bucketCounts[bucket] += 1L
                sampleIndex += 1L
                carryByte = -1
                i += 1
            }

            while (i + 1 < read && sampleIndex < totalSamples) {
                val low = buffer[i].toInt() and 0xFF
                val high = buffer[i + 1].toInt() shl 8
                val sample = (low or high).toShort().toDouble()
                val bucket = ((sampleIndex * targetBars) / totalSamples).toInt().coerceIn(0, targetBars - 1)
                bucketSquares[bucket] += sample * sample
                bucketCounts[bucket] += 1L
                sampleIndex += 1L
                i += 2
            }

            if (i < read) {
                carryByte = buffer[i].toInt() and 0xFF
            }
        }

        val peaks = List(targetBars) { idx ->
            val count = bucketCounts[idx]
            if (count > 0L) {
                (sqrt(bucketSquares[idx] / count.toDouble()) / PCM_16_MAX_DOUBLE)
                    .toFloat()
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
        }
        peaks.takeIf(::hasMeaningfulWaveform)
    }
}

internal suspend fun loadWaveformPeaksOffMain(
    encodedPeaks: String,
    decryptedFile: File?,
    barCount: Int = RECORDING_PLAYER_WAVEFORM_BAR_COUNT,
    fallbackSeed: Long = 0L,
    fileDecoder: suspend (File, Int) -> List<Float>? = { file, count ->
        extractWaveformFromAudioFileOnIo(file, count)
    },
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): List<Float> = withContext(dispatcher) {
    coroutineContext.ensureActive()
    if (barCount <= 0) return@withContext emptyList()

    if (encodedPeaks.isNotBlank()) {
        val decoded = runCatchingCancellable {
            WaveformSampler.decodePeaks(encodedPeaks, barCount)
        }.getOrNull()
        coroutineContext.ensureActive()
        if (decoded != null && hasMeaningfulWaveform(decoded)) {
            return@withContext decoded
        }
    }

    val file = decryptedFile
    if (file != null) {
        val extracted = runCatchingCancellable {
            fileDecoder(file, barCount)
        }.getOrNull()
        coroutineContext.ensureActive()
        if (extracted != null && hasMeaningfulWaveform(extracted)) {
            return@withContext WaveformSampler.downsample(extracted, barCount)
        }
    }

    buildFallbackWaveform(barCount = barCount, seed = fallbackSeed)
}

private val PlaybackAudioAttributes: AudioAttributes by lazy {
    AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
}

private val SharedCacheCleanupScope: CoroutineScope by lazy {
    CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

private sealed interface PlayerLoadState {
    data object Decrypting : PlayerLoadState
    data class Ready(val file: File) : PlayerLoadState
    data class Error(val keyInvalidated: Boolean = false) : PlayerLoadState
}

private class PlaybackAudioFocusController(
    context: Context,
    private val onFocusLost: (transient: Boolean) -> Unit,
    private val onFocusGained: () -> Unit
) {
    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus: Boolean = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val dispatch = {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_GAIN -> {
                    hasFocus = true
                    onFocusGained()
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    hasFocus = false
                    onFocusLost(false)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    hasFocus = false
                    onFocusLost(true)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch()
        } else {
            mainHandler.post(dispatch)
        }
    }

    fun requestFocus(): Boolean {
        val manager = audioManager ?: return true
        if (hasFocus) return true
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = focusRequest ?: AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
                    .setAudioAttributes(PlaybackAudioAttributes)
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .build()
                    .also { focusRequest = it }
                manager.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                manager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        return hasFocus
    }

    fun abandonFocus() {
        val manager = audioManager
        val request = focusRequest
        focusRequest = null
        hasFocus = false
        if (manager == null) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (request != null) {
                    manager.abandonAudioFocusRequest(request)
                }
            } else {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(focusChangeListener)
            }
        }
    }
}

@Composable
fun RecordingPlayerSheetContent(
    recording: CallRecordingEntity,
    onSaveNote: (recordingId: Long, note: String) -> Unit,
    onToggleStar: (CallRecordingEntity) -> Unit,
    onDelete: (CallRecordingEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenContact: (() -> Unit)? = null,
    onCreateCalendarEvent: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        val primaryLocale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0] ?: Locale.getDefault()
        }
        primaryLocale.language.equals("ru", ignoreCase = true)
    }
    val appContext = context.applicationContext ?: context
    val store = remember(appContext) { EncryptedRecordingStore(appContext) }
    val haptics = rememberPharosHaptics()
    val scope = rememberCoroutineScope()

    val fallbackPeaks = remember(recording.id) {
        buildFallbackWaveform(WAVEFORM_BAR_COUNT, recording.id)
    }
    var peaks by remember(recording.id) {
        mutableStateOf(fallbackPeaks)
    }
    var hasResolvedRealWaveform by remember(recording.id, recording.waveformPeaks) {
        mutableStateOf(false)
    }

    var loadState by remember(recording.id) { mutableStateOf<PlayerLoadState>(PlayerLoadState.Decrypting) }
    var decryptAttempt by remember(recording.id) { mutableIntStateOf(0) }
    var playerSessionAttempt by remember(recording.id) { mutableIntStateOf(0) }
    var needsRePrepareAfterStop by remember(recording.id) { mutableStateOf(false) }
    var pendingSeekAfterPrepareMs by remember(recording.id) { mutableLongStateOf(0L) }
    var isPlayerPrepared by remember(recording.id) { mutableStateOf(false) }
    var isPlaying by remember(recording.id) { mutableStateOf(false) }
    var positionMs by remember(recording.id) { mutableLongStateOf(0L) }
    var durationMs by remember(recording.id) { mutableLongStateOf(recording.durationMs.coerceAtLeast(0L)) }
    var playbackSpeed by remember(recording.id) { mutableFloatStateOf(1.0f) }
    var playbackError by remember(recording.id) { mutableStateOf<String?>(null) }
    var isScrubbing by remember(recording.id) { mutableStateOf(false) }
    var scrubFraction by remember(recording.id) { mutableFloatStateOf(0f) }
    var isSharing by remember(recording.id) { mutableStateOf(false) }
    var shareError by remember(recording.id) { mutableStateOf<String?>(null) }
    var noteText by remember(recording.id) { mutableStateOf(recording.note) }
    var noteJustSaved by remember(recording.id) { mutableStateOf(false) }
    var showDeleteDialog by remember(recording.id) { mutableStateOf(false) }

    val activeFileRef = remember(recording.id) { AtomicReference<File?>(null) }
    val activePlayerRef = remember(recording.id) { AtomicReference<MediaPlayer?>(null) }
    val resumeOnFocusGainRef = remember(recording.id) { AtomicBoolean(false) }
    val currentSpeed by rememberUpdatedState(playbackSpeed)
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val currentIsPrepared by rememberUpdatedState(isPlayerPrepared)
    val currentPositionMs by rememberUpdatedState(positionMs)
    val currentDurationMs by rememberUpdatedState(durationMs)
    val playbackErrorMessage = stringResource(R.string.recording_player_playback_error)
    val shareErrorMessage = stringResource(R.string.recording_player_share_error)
    val shareChooserTitle = stringResource(R.string.recording_player_share_chooser)

    val onFocusLostCallback: (Boolean) -> Unit = { transient ->
        val wasPlaying = currentIsPlaying
        resumeOnFocusGainRef.set(transient && wasPlaying)
        activePlayerRef.get()?.let { player ->
            if (wasPlaying) {
                runCatching { player.pause() }
            }
        }
        isPlaying = false
    }
    val handleFocusLost by rememberUpdatedState(onFocusLostCallback)

    val onFocusGainedCallback: () -> Unit = {
        val shouldResume = resumeOnFocusGainRef.getAndSet(false)
        val player = activePlayerRef.get()
        if (shouldResume && player != null && currentIsPrepared && !currentIsPlaying) {
            val started = runCatching {
                player.start()
                applyPlaybackSpeed(player, currentSpeed)
            }.isSuccess
            if (started) {
                isPlaying = true
            } else {
                playbackError = playbackErrorMessage
            }
        }
    }
    val handleFocusGained by rememberUpdatedState(onFocusGainedCallback)

    val audioFocusController = remember(appContext, recording.id) {
        PlaybackAudioFocusController(
            context = appContext,
            onFocusLost = { transient -> handleFocusLost(transient) },
            onFocusGained = { handleFocusGained() }
        )
    }

    DisposableEffect(appContext, recording.id, isPlaying) {
        if (!isPlaying) return@DisposableEffect onDispose {}
        val noisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
                resumeOnFocusGainRef.set(false)
                activePlayerRef.get()?.let { player ->
                    runCatching { player.pause() }
                }
                isPlaying = false
                audioFocusController.abandonFocus()
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        val registered = runCatching {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            true
        }.getOrDefault(false)
        onDispose {
            if (registered) {
                runCatching { appContext.unregisterReceiver(noisyReceiver) }
            }
        }
    }

    DisposableEffect(lifecycleOwner, recording.id, audioFocusController) {
        val observer = LifecycleEventObserver { _, event ->
            if (shouldReleasePlayerOnLifecycleEvent(event)) {
                resumeOnFocusGainRef.set(false)
                audioFocusController.abandonFocus()
                val playerToRelease = activePlayerRef.getAndSet(null)
                if (playerToRelease != null) {
                    val savedPos = runCatching { playerToRelease.currentPosition.toLong() }.getOrNull()
                    val resolvedPos = if (savedPos != null && savedPos >= 0L) {
                        savedPos.coerceIn(0L, currentDurationMs.coerceAtLeast(savedPos))
                    } else {
                        currentPositionMs
                    }
                    positionMs = resolvedPos
                    pendingSeekAfterPrepareMs = resolvedPos
                    needsRePrepareAfterStop = activeFileRef.get() != null
                    releasePlayer(playerToRelease)
                }
                isPlaying = false
                isPlayerPrepared = false
            } else if (event == Lifecycle.Event.ON_START && needsRePrepareAfterStop) {
                needsRePrepareAfterStop = false
                if (activePlayerRef.get() == null && activeFileRef.get() != null) {
                    playerSessionAttempt += 1
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(recording.id, store, audioFocusController) {
        onDispose {
            resumeOnFocusGainRef.set(false)
            needsRePrepareAfterStop = false
            audioFocusController.abandonFocus()
            releasePlayer(activePlayerRef.getAndSet(null))
            val fileToWipe = activeFileRef.getAndSet(null)
            store.wipeTempFile(fileToWipe)
            scheduleSharedCacheCleanup(File(appContext.cacheDir, SHARED_DIR_NAME))
        }
    }

    LaunchedEffect(recording.id, decryptAttempt) {
        resumeOnFocusGainRef.set(false)
        needsRePrepareAfterStop = false
        pendingSeekAfterPrepareMs = 0L
        audioFocusController.abandonFocus()
        releasePlayer(activePlayerRef.getAndSet(null))
        activeFileRef.getAndSet(null)?.let { previous ->
            withContext(NonCancellable + Dispatchers.IO) {
                store.wipeTempFile(previous)
            }
        }

        isPlayerPrepared = false
        isPlaying = false
        positionMs = 0L
        durationMs = recording.durationMs.coerceAtLeast(0L)
        playbackError = null
        shareError = null
        loadState = PlayerLoadState.Decrypting

        val playbackDir = File(appContext.cacheDir, EncryptedRecordingStore.DEFAULT_PLAYBACK_DIR_NAME)
        val result = store.decryptToTempFile(recording, playbackDir)
        if (result.isFailure) {
            loadState = PlayerLoadState.Error(
                keyInvalidated = result.exceptionOrNull() is KeystoreKeyInvalidatedException
            )
            return@LaunchedEffect
        }

        val decryptedFile = result.getOrThrow()
        if (!coroutineContext.isActive) {
            withContext(NonCancellable + Dispatchers.IO) {
                store.wipeTempFile(decryptedFile)
            }
            return@LaunchedEffect
        }

        activeFileRef.set(decryptedFile)
        loadState = PlayerLoadState.Ready(decryptedFile)
    }

    val readyFile = (loadState as? PlayerLoadState.Ready)?.file

    LaunchedEffect(recording.id, recording.waveformPeaks, readyFile) {
        if (hasResolvedRealWaveform) return@LaunchedEffect
        if (readyFile == null && recording.waveformPeaks.isBlank()) return@LaunchedEffect
        val loadedPeaks = loadWaveformPeaksOffMain(
            encodedPeaks = recording.waveformPeaks,
            decryptedFile = readyFile,
            barCount = WAVEFORM_BAR_COUNT,
            fallbackSeed = recording.id
        )
        peaks = loadedPeaks
        if (readyFile != null || loadedPeaks != fallbackPeaks) {
            hasResolvedRealWaveform = true
        }
    }

    LaunchedEffect(recording.id, readyFile, playerSessionAttempt) {
        val file = readyFile ?: return@LaunchedEffect
        resumeOnFocusGainRef.set(false)
        audioFocusController.abandonFocus()
        releasePlayer(activePlayerRef.getAndSet(null))
        isPlayerPrepared = false
        isPlaying = false
        playbackError = null

        val readable = withContext(Dispatchers.IO) {
            file.exists() && file.isFile && file.canRead() && file.length() > 0L
        }
        coroutineContext.ensureActive()
        if (!readable) {
            playbackError = playbackErrorMessage
            return@LaunchedEffect
        }

        val player = MediaPlayer()
        activePlayerRef.set(player)
        val preparedStarted = configureAndPrepareMediaPlayer(
            player = player,
            file = file,
            onPrepared = { prepared ->
                if (activePlayerRef.get() !== prepared) {
                    releasePlayer(prepared)
                    return@configureAndPrepareMediaPlayer
                }
                val detectedDuration = runCatching { prepared.duration.toLong() }.getOrDefault(0L)
                if (detectedDuration > 0L) {
                    durationMs = detectedDuration
                }
                val resumePosition = pendingSeekAfterPrepareMs
                pendingSeekAfterPrepareMs = 0L
                if (resumePosition > 0L && detectedDuration > 0L) {
                    val clampedResume = resumePosition.coerceIn(0L, detectedDuration)
                    runCatching { prepared.seekTo(clampedResume.toInt()) }
                    positionMs = clampedResume
                }
                isPlayerPrepared = true
            },
            onCompletion = { completed ->
                if (activePlayerRef.get() === completed) {
                    resumeOnFocusGainRef.set(false)
                    isPlaying = false
                    positionMs = currentDurationMs
                    audioFocusController.abandonFocus()
                }
            },
            onError = { errored ->
                if (activePlayerRef.get() === errored) {
                    resumeOnFocusGainRef.set(false)
                    isPlaying = false
                    isPlayerPrepared = false
                    playbackError = playbackErrorMessage
                    audioFocusController.abandonFocus()
                }
            }
        )

        if (!preparedStarted) {
            activePlayerRef.compareAndSet(player, null)
            playbackError = playbackErrorMessage
        }
    }

    LaunchedEffect(recording.id, isPlaying, isPlayerPrepared, isScrubbing) {
        if (!isPlaying || !isPlayerPrepared) return@LaunchedEffect
        while (isActive && isPlaying) {
            delay(POLL_INTERVAL_MS)
            if (!isScrubbing) {
                val player = activePlayerRef.get()
                if (player != null) {
                    val currentPos = runCatching { player.currentPosition.toLong() }.getOrNull()
                    if (currentPos != null) {
                        positionMs = currentPos.coerceIn(0L, durationMs.coerceAtLeast(currentPos))
                    }
                }
            }
        }
    }

    val effectiveDurationMs = durationMs.coerceAtLeast(0L)
    val playbackProgress = when {
        isScrubbing -> scrubFraction.coerceIn(0f, 1f)
        effectiveDurationMs > 0L -> (positionMs.toFloat() / effectiveDurationMs).coerceIn(0f, 1f)
        else -> 0f
    }
    val displayedPositionMs = if (isScrubbing && effectiveDurationMs > 0L) {
        computeSeekPreviewMillis(scrubFraction, effectiveDurationMs)
    } else {
        positionMs.coerceIn(0L, effectiveDurationMs.coerceAtLeast(positionMs))
    }

    val seekToMillis: (Long) -> Unit = { targetMs ->
        val clamped = if (effectiveDurationMs > 0L) {
            targetMs.coerceIn(0L, effectiveDurationMs)
        } else {
            0L
        }
        positionMs = clamped
        val player = activePlayerRef.get()
        if (player != null && isPlayerPrepared) {
            runCatching { player.seekTo(clamped.toInt()) }
        }
    }

    val togglePlayPause: () -> Unit = {
        val player = activePlayerRef.get()
        if (player != null && isPlayerPrepared) {
            if (isPlaying) {
                resumeOnFocusGainRef.set(false)
                runCatching { player.pause() }
                isPlaying = false
                audioFocusController.abandonFocus()
            } else {
                playbackError = null
                if (audioFocusController.requestFocus()) {
                    if (effectiveDurationMs > 0L && positionMs >= effectiveDurationMs) {
                        runCatching { player.seekTo(0) }
                        positionMs = 0L
                    }
                    val started = runCatching {
                        player.start()
                        applyPlaybackSpeed(player, currentSpeed)
                    }.isSuccess
                    if (started) {
                        isPlaying = true
                    } else {
                        audioFocusController.abandonFocus()
                        playbackError = playbackErrorMessage
                    }
                }
            }
            haptics.tick()
        }
    }

    val selectSpeed: (Float) -> Unit = { speed ->
        playbackSpeed = speed
        haptics.tick()
        val player = activePlayerRef.get()
        if (player != null && isPlayerPrepared && isPlaying) {
            applyPlaybackSpeed(player, speed)
        }
    }

    val canShare = readyFile != null && !isSharing

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        RecordingHeader(
            recording = recording,
            onToggleStar = {
                haptics.tick()
                onToggleStar(recording)
            },
            onDismiss = onDismiss
        )

        PlayerCard(
            loadState = loadState,
            peaks = peaks,
            progress = playbackProgress,
            isScrubbing = isScrubbing,
            isRu = isRu,
            displayedPositionMs = displayedPositionMs,
            totalDurationMs = effectiveDurationMs,
            formatLabel = formatRecordingCodecLabel(recording.format),
            isPlayerPrepared = isPlayerPrepared,
            isPlaying = isPlaying,
            playbackSpeed = playbackSpeed,
            playbackError = playbackError,
            onRetryDecrypt = {
                haptics.tick()
                decryptAttempt += 1
            },
            onScrubStart = { fraction ->
                isScrubbing = true
                scrubFraction = fraction.coerceIn(0f, 1f)
                haptics.dragDetent()
            },
            onScrubChange = { fraction ->
                scrubFraction = fraction.coerceIn(0f, 1f)
            },
            onScrubEnd = { fraction ->
                val clamped = fraction.coerceIn(0f, 1f)
                isScrubbing = false
                scrubFraction = clamped
                seekToMillis(computeSeekPreviewMillis(clamped, effectiveDurationMs))
                haptics.dragDetent()
            },
            onSeekFraction = { fraction ->
                val clamped = fraction.coerceIn(0f, 1f)
                scrubFraction = clamped
                seekToMillis(computeSeekPreviewMillis(clamped, effectiveDurationMs))
                haptics.dragDetent()
            },
            onRewind = {
                seekToMillis(positionMs - SKIP_INTERVAL_MS)
                haptics.tick()
            },
            onForward = {
                seekToMillis(positionMs + SKIP_INTERVAL_MS)
                haptics.tick()
            },
            onTogglePlayPause = togglePlayPause,
            onSelectSpeed = selectSpeed
        )

        NoteEditorSection(
            noteText = noteText,
            hasUnsavedChanges = noteText != recording.note,
            showSavedConfirmation = noteJustSaved && noteText == recording.note,
            onNoteChange = { updated ->
                noteText = updated
                noteJustSaved = false
            },
            onSave = {
                haptics.confirm()
                onSaveNote(recording.id, noteText)
                noteJustSaved = true
            }
        )

        if (onOpenContact != null || onCreateCalendarEvent != null) {
            InteropActionsRow(
                isRu = isRu,
                onOpenContact = onOpenContact?.let { callback ->
                    {
                        haptics.tick()
                        callback()
                    }
                },
                onCreateCalendarEvent = onCreateCalendarEvent?.let { callback ->
                    {
                        haptics.tick()
                        callback()
                    }
                }
            )
        }

        if (shareError != null) {
            Text(
                text = shareError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = PharosTheme.colors.danger
            )
        }

        BottomActionsRow(
            canShare = canShare,
            isSharing = isSharing,
            onShare = {
                val source = activeFileRef.get() ?: return@BottomActionsRow
                haptics.tick()
                shareError = null
                isSharing = true
                scope.launch {
                    val shareResult = shareDecryptedRecording(
                        context = context,
                        sourceFile = source,
                        recording = recording,
                        chooserTitle = shareChooserTitle
                    )
                    isSharing = false
                    if (shareResult.isFailure) {
                        shareError = shareErrorMessage
                    }
                }
            },
            onDeleteClick = {
                haptics.warning()
                showDeleteDialog = true
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.recording_player_delete_confirm_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.recording_player_delete_confirm_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        haptics.warning()
                        onDelete(recording)
                    },
                    shape = ControlShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.recording_player_delete),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }
}

@Composable
private fun RecordingHeader(
    recording: CallRecordingEntity,
    onToggleStar: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val formattedPhone = remember(recording.phoneNumber) {
        if (recording.phoneNumber.isBlank()) "" else PhoneNormalizer.format(recording.phoneNumber)
    }
    val displayTitle = recording.contactName.trim()
        .ifEmpty { formattedPhone }
        .ifEmpty { stringResource(R.string.recents_unknown) }

    val directionLabel = when (recording.direction.uppercase(Locale.ROOT)) {
        "INCOMING" -> stringResource(R.string.recording_player_direction_incoming)
        "OUTGOING" -> stringResource(R.string.recording_player_direction_outgoing)
        else -> stringResource(R.string.recording_player_direction_call)
    }
    val timestampLabel = remember(context, recording.startedAtMillis) {
        DateUtils.formatDateTime(
            context,
            recording.startedAtMillis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
        )
    }
    val sizeLabel = remember(context, recording.fileSizeBytes) {
        Formatter.formatShortFileSize(context, recording.fileSizeBytes.coerceAtLeast(0L))
    }
    val metadataLine = remember(directionLabel, timestampLabel, sizeLabel) {
        listOf(directionLabel, timestampLabel, sizeLabel).joinToString(" · ")
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (recording.contactName.isNotBlank() && formattedPhone.isNotBlank()) {
                Text(
                    text = formattedPhone,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = metadataLine,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        IconButton(
            onClick = onToggleStar,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = if (recording.isStarred) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                contentDescription = stringResource(
                    if (recording.isStarred) R.string.recording_player_unstar else R.string.recording_player_star
                ),
                tint = if (recording.isStarred) {
                    PharosTheme.colors.warning
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PlayerCard(
    loadState: PlayerLoadState,
    peaks: List<Float>,
    progress: Float,
    isScrubbing: Boolean,
    isRu: Boolean,
    displayedPositionMs: Long,
    totalDurationMs: Long,
    formatLabel: String,
    isPlayerPrepared: Boolean,
    isPlaying: Boolean,
    playbackSpeed: Float,
    playbackError: String?,
    onRetryDecrypt: () -> Unit,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSelectSpeed: (Float) -> Unit
) {
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SurfaceShape,
        color = PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        when (loadState) {
            PlayerLoadState.Decrypting -> DecryptingContent()
            is PlayerLoadState.Error -> DecryptErrorContent(onRetry = onRetryDecrypt)
            is PlayerLoadState.Ready -> ReadyPlayerContent(
                peaks = peaks,
                progress = progress,
                isScrubbing = isScrubbing,
                isRu = isRu,
                displayedPositionMs = displayedPositionMs,
                totalDurationMs = totalDurationMs,
                formatLabel = formatLabel,
                isPlayerPrepared = isPlayerPrepared,
                isPlaying = isPlaying,
                playbackSpeed = playbackSpeed,
                playbackError = playbackError,
                onScrubStart = onScrubStart,
                onScrubChange = onScrubChange,
                onScrubEnd = onScrubEnd,
                onSeekFraction = onSeekFraction,
                onRewind = onRewind,
                onForward = onForward,
                onTogglePlayPause = onTogglePlayPause,
                onSelectSpeed = onSelectSpeed
            )
        }
    }
}

@Composable
private fun DecryptingContent() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xxl),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(SpinnerSize),
            strokeWidth = SpinnerStroke,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Text(
            text = stringResource(R.string.recording_player_decrypting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DecryptErrorContent(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(PharosSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = PharosTheme.colors.danger,
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = stringResource(R.string.recording_player_decrypt_error_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.recording_player_decrypt_error_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        OutlinedButton(
            onClick = onRetry,
            shape = ControlShape,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Text(
                text = stringResource(R.string.recording_player_retry),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReadyPlayerContent(
    peaks: List<Float>,
    progress: Float,
    isScrubbing: Boolean,
    isRu: Boolean,
    displayedPositionMs: Long,
    totalDurationMs: Long,
    formatLabel: String,
    isPlayerPrepared: Boolean,
    isPlaying: Boolean,
    playbackSpeed: Float,
    playbackError: String?,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSeekFraction: (Float) -> Unit,
    onRewind: () -> Unit,
    onForward: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSelectSpeed: (Float) -> Unit
) {
    val currentTimeText = DateTimeFormatters.formatDuration(displayedPositionMs)
    val totalTimeText = DateTimeFormatters.formatDuration(totalDurationMs)
    val seekPreviewPrefix = if (isRu) "Перемотка" else "Seek"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        WaveformScrubber(
            peaks = peaks,
            progress = progress,
            isScrubbing = isScrubbing,
            enabled = isPlayerPrepared && totalDurationMs > 0L,
            onScrubStart = onScrubStart,
            onScrubChange = onScrubChange,
            onScrubEnd = onScrubEnd,
            onSeekFraction = onSeekFraction
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isScrubbing) {
                Box(
                    modifier = Modifier
                        .clip(SpeedChipShape)
                        .background(PharosTheme.colors.accentSoft)
                        .padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
                ) {
                    Text(
                        text = "$seekPreviewPrefix · $currentTimeText / $totalTimeText",
                        style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.SemiBold),
                        color = PharosTheme.colors.accentInk,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = "$currentTimeText / $totalTimeText",
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = formatLabel,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = PharosSpacing.xxs),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onRewind,
                enabled = isPlayerPrepared,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Replay10,
                    contentDescription = stringResource(R.string.recording_player_rewind_10),
                    tint = if (isPlayerPrepared) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(SkipIconSize)
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.lg))

            FilledIconButton(
                onClick = onTogglePlayPause,
                enabled = isPlayerPrepared,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                    disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                ),
                modifier = Modifier.size(PlayButtonSize)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(
                        if (isPlaying) R.string.recording_player_pause else R.string.recording_player_play
                    ),
                    modifier = Modifier.size(30.dp)
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.lg))

            IconButton(
                onClick = onForward,
                enabled = isPlayerPrepared,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Forward10,
                    contentDescription = stringResource(R.string.recording_player_forward_10),
                    tint = if (isPlayerPrepared) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
                    modifier = Modifier.size(SkipIconSize)
                )
            }
        }

        SpeedSelectorRow(
            selectedSpeed = playbackSpeed,
            enabled = isPlayerPrepared,
            onSelectSpeed = onSelectSpeed
        )

        if (!playbackError.isNullOrBlank()) {
            Text(
                text = playbackError,
                style = MaterialTheme.typography.bodySmall,
                color = PharosTheme.colors.danger,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun WaveformScrubber(
    peaks: List<Float>,
    progress: Float,
    isScrubbing: Boolean,
    enabled: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
    onSeekFraction: (Float) -> Unit
) {
    val playedColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = UNPLAYED_BAR_ALPHA)
    val cursorColor = MaterialTheme.colorScheme.primary
    val waveformDescription = stringResource(R.string.recording_player_waveform_desc)

    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubChange by rememberUpdatedState(onScrubChange)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentOnSeekFraction by rememberUpdatedState(onSeekFraction)

    var latestDragFraction by remember { mutableFloatStateOf(progress) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .height(WaveformHeight)
            .semantics {
                contentDescription = waveformDescription
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = progress.coerceIn(0f, 1f),
                    range = 0f..1f
                )
                if (enabled) {
                    setProgress { target ->
                        currentOnSeekFraction(target.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    currentOnSeekFraction((offset.x / width).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val fraction = (offset.x / width).coerceIn(0f, 1f)
                        latestDragFraction = fraction
                        currentOnScrubStart(fraction)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val fraction = (change.position.x / width).coerceIn(0f, 1f)
                        latestDragFraction = fraction
                        currentOnScrubChange(fraction)
                    },
                    onDragEnd = {
                        currentOnScrubEnd(latestDragFraction)
                    },
                    onDragCancel = {
                        currentOnScrubEnd(latestDragFraction)
                    }
                )
            }
    ) {
        val count = WAVEFORM_BAR_COUNT
        if (size.width <= 0f || size.height <= 0f) return@Canvas

        val slotWidth = size.width / count
        val barWidth = (slotWidth * (1f - BAR_GAP_RATIO)).coerceAtLeast(2f)
        val horizontalOffset = (slotWidth - barWidth) / 2f
        val maxBarHeight = size.height * 0.84f
        val centerY = size.height / 2f
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val clampedProgress = progress.coerceIn(0f, 1f)

        for (index in 0 until count) {
            val rawPeak = peaks.getOrElse(index) { 0f }.coerceIn(0f, 1f)
            val amplitude = rawPeak.coerceAtLeast(MIN_BAR_FRACTION)
            val barHeight = (maxBarHeight * amplitude).coerceAtLeast(barWidth)
            val barCenterFraction = (index + 0.5f) / count
            val barColor = if (barCenterFraction <= clampedProgress && clampedProgress > 0f) {
                playedColor
            } else {
                unplayedColor
            }

            drawRoundRect(
                color = barColor,
                topLeft = Offset(
                    x = index * slotWidth + horizontalOffset,
                    y = centerY - barHeight / 2f
                ),
                size = Size(width = barWidth, height = barHeight),
                cornerRadius = corner
            )
        }

        if (enabled && (isScrubbing || (clampedProgress > 0f && clampedProgress < 1f))) {
            val cursorWidthPx = ScrubberCursorWidth.toPx()
            val thumbRadiusPx = if (isScrubbing) {
                ScrubberThumbRadiusActive.toPx()
            } else {
                ScrubberThumbRadiusIdle.toPx()
            }
            val cursorCenterX = (clampedProgress * size.width)
                .coerceIn(thumbRadiusPx, (size.width - thumbRadiusPx).coerceAtLeast(thumbRadiusPx))
            val cursorLeft = (cursorCenterX - cursorWidthPx / 2f)
                .coerceIn(0f, (size.width - cursorWidthPx).coerceAtLeast(0f))
            drawRoundRect(
                color = cursorColor,
                topLeft = Offset(x = cursorLeft, y = thumbRadiusPx),
                size = Size(
                    width = cursorWidthPx,
                    height = (size.height - thumbRadiusPx * 2f).coerceAtLeast(cursorWidthPx)
                ),
                cornerRadius = CornerRadius(cursorWidthPx / 2f, cursorWidthPx / 2f)
            )
            drawCircle(
                color = cursorColor,
                radius = thumbRadiusPx,
                center = Offset(x = cursorCenterX, y = centerY)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpeedSelectorRow(
    selectedSpeed: Float,
    enabled: Boolean,
    onSelectSpeed: (Float) -> Unit
) {
    val groupLabel = stringResource(R.string.recording_player_speed_label)
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = groupLabel },
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        PlaybackSpeeds.forEach { speed ->
            val isSelected = abs(selectedSpeed - speed) < SPEED_MATCH_EPSILON
            val formattedNumber = formatPlaybackSpeedValue(speed)
            val label = stringResource(R.string.recording_player_speed_value, formattedNumber)
            val containerColor = if (isSelected) {
                PharosTheme.colors.accentSoft
            } else {
                Color.Transparent
            }
            val textColor = when {
                !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                isSelected -> PharosTheme.colors.accentInk
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = SpeedChipMinHeight)
                    .clip(SpeedChipShape)
                    .background(containerColor)
                    .clickable(
                        enabled = enabled,
                        role = Role.Button,
                        onClick = { onSelectSpeed(speed) }
                    )
                    .semantics { selected = isSelected }
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = textColor,
                    maxLines = 2,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun NoteEditorSection(
    noteText: String,
    hasUnsavedChanges: Boolean,
    showSavedConfirmation: Boolean,
    onNoteChange: (String) -> Unit,
    onSave: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        OutlinedTextField(
            value = noteText,
            onValueChange = onNoteChange,
            label = { Text(stringResource(R.string.recording_player_note_label)) },
            placeholder = { Text(stringResource(R.string.recording_player_note_placeholder)) },
            minLines = 2,
            maxLines = 4,
            shape = ControlShape,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showSavedConfirmation) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = PharosTheme.colors.success,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.recording_player_note_saved),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.success
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }

            Button(
                onClick = onSave,
                enabled = hasUnsavedChanges,
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.action_save),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteropActionsRow(
    isRu: Boolean,
    onOpenContact: (() -> Unit)?,
    onCreateCalendarEvent: (() -> Unit)?
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        if (onOpenContact != null) {
            AssistChip(
                onClick = onOpenContact,
                label = {
                    Text(
                        text = if (isRu) "Открыть в PharosContacts" else "Open in PharosContacts",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                },
                shape = SpeedChipShape,
                colors = AssistChipDefaults.assistChipColors(
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    leadingIconContentColor = PharosTheme.colors.accentInk
                ),
                border = AssistChipDefaults.assistChipBorder(
                    enabled = true,
                    borderColor = PharosTheme.colors.hairline
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            )
        }
        if (onCreateCalendarEvent != null) {
            AssistChip(
                onClick = onCreateCalendarEvent,
                label = {
                    Text(
                        text = if (isRu) "Событие в PharosCalendar" else "Event in PharosCalendar",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Event,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                },
                shape = SpeedChipShape,
                colors = AssistChipDefaults.assistChipColors(
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    leadingIconContentColor = PharosTheme.colors.accentInk
                ),
                border = AssistChipDefaults.assistChipBorder(
                    enabled = true,
                    borderColor = PharosTheme.colors.hairline
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            )
        }
    }
}

@Composable
private fun BottomActionsRow(
    canShare: Boolean,
    isSharing: Boolean,
    onShare: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onShare,
            enabled = canShare,
            shape = ControlShape,
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            if (isSharing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(ActionIconSize),
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.recording_player_share),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        TextButton(
            onClick = onDeleteClick,
            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                tint = PharosTheme.colors.danger,
                modifier = Modifier.size(ActionIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.recording_player_delete),
                color = PharosTheme.colors.danger,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun configureAndPrepareMediaPlayer(
    player: MediaPlayer,
    file: File,
    onPrepared: (MediaPlayer) -> Unit,
    onCompletion: (MediaPlayer) -> Unit,
    onError: (MediaPlayer) -> Unit
): Boolean {
    return try {
        player.setAudioAttributes(PlaybackAudioAttributes)
        player.setDataSource(file.absolutePath)
        player.setOnPreparedListener(onPrepared)
        player.setOnCompletionListener(onCompletion)
        player.setOnErrorListener { mp, _, _ ->
            onError(mp)
            true
        }
        player.prepareAsync()
        true
    } catch (_: Exception) {
        releasePlayer(player)
        false
    }
}

private fun applyPlaybackSpeed(player: MediaPlayer, speed: Float) {
    runCatching {
        val params = PlaybackParams().setSpeed(speed)
        player.playbackParams = params
    }
}

private fun releasePlayer(player: MediaPlayer?) {
    if (player == null) return
    runCatching { player.setOnPreparedListener(null) }
    runCatching { player.setOnCompletionListener(null) }
    runCatching { player.setOnErrorListener(null) }
    runCatching {
        if (player.isPlaying) {
            player.stop()
        }
    }
    runCatching { player.reset() }
    runCatching { player.release() }
}

private suspend fun extractWaveformFromAudioFileOnIo(
    file: File,
    barCount: Int
): List<Float>? = withContext(Dispatchers.IO) {
    coroutineContext.ensureActive()
    if (barCount <= 0 || !file.exists() || !file.isFile || !file.canRead() || file.length() <= 0L) {
        return@withContext null
    }

    val header = ByteArray(WAV_HEADER_PROBE_BYTES)
    val headerRead = runCatchingCancellable {
        FileInputStream(file).use { input -> readExact(input, header) }
    }.getOrDefault(0)
    coroutineContext.ensureActive()
    if (headerRead <= 0 || isEncryptedContainerHeader(header, headerRead)) {
        return@withContext null
    }

    if (headerRead >= WAV_HEADER_PROBE_BYTES &&
        matchesAscii(header, 0, "RIFF") &&
        matchesAscii(header, 8, "WAVE")
    ) {
        val wavPeaks = runCatchingCancellable {
            extractWaveformFromWavFile(file, barCount)
        }.getOrNull()
        coroutineContext.ensureActive()
        if (wavPeaks != null) return@withContext wavPeaks
    }

    extractWaveformWithMediaCodecOnIo(file, barCount)
}

private suspend fun extractWaveformWithMediaCodecOnIo(
    file: File,
    barCount: Int
): List<Float>? {
    coroutineContext.ensureActive()
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    return try {
        extractor.setDataSource(file.absolutePath)
        var audioTrackIndex = -1
        var audioFormat: MediaFormat? = null
        var audioMime: String? = null
        for (index in 0 until extractor.trackCount) {
            val trackFormat = extractor.getTrackFormat(index)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) {
                audioTrackIndex = index
                audioFormat = trackFormat
                audioMime = mime
                break
            }
        }
        val selectedFormat = audioFormat ?: return null
        val selectedMime = audioMime ?: return null
        if (audioTrackIndex < 0) return null

        extractor.selectTrack(audioTrackIndex)
        val decoder = MediaCodec.createDecoderByType(selectedMime)
        codec = decoder
        decoder.configure(selectedFormat, null, null, 0)
        decoder.start()

        val bufferInfo = MediaCodec.BufferInfo()
        val windowLevels = ArrayList<Float>(barCount * 2)
        val startNanos = System.nanoTime()
        var inputDone = false
        var outputDone = false
        var iterations = 0

        while (!outputDone &&
            iterations < MAX_CODEC_DECODE_ITERATIONS &&
            System.nanoTime() - startNanos < WAVEFORM_EXTRACT_TIMEOUT_NANOS
        ) {
            coroutineContext.ensureActive()
            iterations += 1

            if (!inputDone) {
                val inputIndex = decoder.dequeueInputBuffer(CODEC_DEQUEUE_TIMEOUT_US)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex)
                    val sampleSize = if (inputBuffer != null) {
                        extractor.readSampleData(inputBuffer, 0)
                    } else {
                        -1
                    }
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(
                            inputIndex,
                            0,
                            0,
                            0L,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        inputDone = true
                    } else {
                        val presentationUs = extractor.sampleTime.coerceAtLeast(0L)
                        decoder.queueInputBuffer(inputIndex, 0, sampleSize, presentationUs, 0)
                        extractor.advance()
                    }
                }
            }

            val outputIndex = decoder.dequeueOutputBuffer(bufferInfo, CODEC_DEQUEUE_TIMEOUT_US)
            if (outputIndex >= 0) {
                val outputBuffer = decoder.getOutputBuffer(outputIndex)
                if (outputBuffer != null &&
                    bufferInfo.size >= 2 &&
                    bufferInfo.offset >= 0 &&
                    bufferInfo.offset + bufferInfo.size <= outputBuffer.capacity()
                ) {
                    val pcmSlice = outputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
                    pcmSlice.position(bufferInfo.offset)
                    pcmSlice.limit(bufferInfo.offset + bufferInfo.size)
                    val sampleCount = bufferInfo.size / 2
                    var sumSquares = 0.0
                    var counted = 0
                    val step = (sampleCount / 256).coerceAtLeast(1)
                    var sampleIdx = 0
                    while (sampleIdx < sampleCount) {
                        val byteOffset = bufferInfo.offset + sampleIdx * 2
                        if (byteOffset + 1 < pcmSlice.limit()) {
                            val value = pcmSlice.getShort(byteOffset).toDouble()
                            sumSquares += value * value
                            counted += 1
                        }
                        sampleIdx += step
                    }
                    if (counted > 0) {
                        val rms = (sqrt(sumSquares / counted.toDouble()) / PCM_16_MAX_DOUBLE)
                            .toFloat()
                            .coerceIn(0f, 1f)
                        windowLevels.add(rms)
                    }
                }
                decoder.releaseOutputBuffer(outputIndex, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    outputDone = true
                }
            }
        }

        if (windowLevels.isEmpty()) {
            null
        } else {
            WaveformSampler.downsample(windowLevels, barCount).takeIf(::hasMeaningfulWaveform)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Throwable) {
        null
    } finally {
        codec?.let { active ->
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        runCatching { extractor.release() }
    }
}

private fun matchesAscii(bytes: ByteArray, offset: Int, expected: String): Boolean {
    if (offset < 0 || offset + expected.length > bytes.size) return false
    for (index in expected.indices) {
        if (bytes[offset + index] != expected[index].code.toByte()) return false
    }
    return true
}

private fun readLeUInt16(bytes: ByteArray, offset: Int): Int {
    if (offset < 0 || offset + 2 > bytes.size) return 0
    return (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8)
}

private fun readLeUInt32(bytes: ByteArray, offset: Int): Long {
    if (offset < 0 || offset + 4 > bytes.size) return 0L
    return (bytes[offset].toLong() and 0xFFL) or
        ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
        ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
        ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
}

private fun readExact(input: java.io.InputStream, buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
        val read = input.read(buffer, total, buffer.size - total)
        if (read <= 0) break
        total += read
    }
    return total
}

private fun skipExact(input: java.io.InputStream, bytesToSkip: Long): Long {
    var remaining = bytesToSkip.coerceAtLeast(0L)
    var skippedTotal = 0L
    while (remaining > 0L) {
        val skipped = input.skip(remaining)
        if (skipped > 0L) {
            skippedTotal += skipped
            remaining -= skipped
        } else {
            val single = input.read()
            if (single < 0) break
            skippedTotal += 1L
            remaining -= 1L
        }
    }
    return skippedTotal
}

private suspend fun shareDecryptedRecording(
    context: Context,
    sourceFile: File,
    recording: CallRecordingEntity,
    chooserTitle: String
): Result<Unit> = runCatchingCancellable {
    val appContext = context.applicationContext ?: context
    val format = resolveRecordingFormat(recording.format)
    val createdShareFile = AtomicReference<File?>(null)
    var handedOffToChooser = false
    try {
        val shareFile = withContext(Dispatchers.IO) {
            val sharedDir = File(appContext.cacheDir, SHARED_DIR_NAME)
            if (!sharedDir.exists() && !sharedDir.mkdirs() && !sharedDir.isDirectory) {
                error("Unable to create shared cache directory")
            }
            SafFileHelper.cleanupSharedCache(sharedDir, SHARED_CLEANUP_AGE_MS)

            val target = File(sharedDir, "pharos_recording_${recording.id}.${format.extension}")
            createdShareFile.set(target)
            BufferedInputStream(FileInputStream(sourceFile), IO_COPY_BUFFER_BYTES).use { input ->
                BufferedOutputStream(FileOutputStream(target), IO_COPY_BUFFER_BYTES).use { output ->
                    input.copyTo(output, IO_COPY_BUFFER_BYTES)
                }
            }
            target
        }

        coroutineContext.ensureActive()

        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            shareFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(shareFile.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        coroutineContext.ensureActive()
        context.startActivity(chooser)
        handedOffToChooser = true
        CallRecordingManager.getInstance(appContext).scheduleSharedCopyCleanup(shareFile)
    } finally {
        if (!handedOffToChooser) {
            val orphan = createdShareFile.getAndSet(null)
            if (orphan != null) {
                withContext(NonCancellable + Dispatchers.IO) {
                    EncryptedRecordingStore.wipeFileBlocking(orphan)
                }
            }
        }
    }
}

private fun scheduleSharedCacheCleanup(sharedDir: File) {
    SharedCacheCleanupScope.launch {
        runCatching {
            SafFileHelper.cleanupSharedCache(sharedDir, SHARED_CLEANUP_AGE_MS)
        }
    }
}

private fun resolveRecordingFormat(rawFormat: String): RecordingFormat {
    val trimmed = rawFormat.trim()
    return RecordingFormat.entries.firstOrNull {
        it.name.equals(trimmed, ignoreCase = true) ||
            it.extension.equals(trimmed, ignoreCase = true)
    } ?: RecordingFormat.M4A
}
