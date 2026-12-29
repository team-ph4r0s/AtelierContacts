package team.pharos.notes.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.sqrt

private const val ATTACHMENTS_ROOT_DIR = "attachments"
private const val VOICE_ATTACHMENTS_DIR = "attachments/voice"
private const val AUDIO_SAMPLE_RATE_HZ = 44_100
private const val AUDIO_BIT_RATE_BPS = 96_000
private const val AUDIO_CHANNELS_MONO = 1
private const val MAX_AMPLITUDE_RAW = 32_767f
private const val MIN_VALID_M4A_BYTES = 16L
private const val MAX_AMPLITUDE_CAPTURE_SAMPLES = 4_096

/**
 * Metadata for a finalized local voice memo stored under app-private files storage.
 */
data class RecordedVoiceMemo(
    val relativePath: String,
    val sizeBytes: Long,
    val durationMillis: Long,
    val waveformBars: List<Float> = emptyList(),
)

/**
 * Bounded compaction buffer preserving the full normalized amplitude history of a recording
 * without unbounded memory growth.
 */
internal class AmplitudeCaptureBuffer(
    private val capacity: Int = MAX_AMPLITUDE_CAPTURE_SAMPLES,
) {
    private val samples = FloatArray(capacity)
    private var count: Int = 0

    fun record(normalized: Float) {
        val safe = if (normalized.isFinite()) normalized.coerceIn(0f, 1f) else return
        if (count >= capacity) {
            compact()
        }
        samples[count] = safe
        count++
    }

    fun snapshot(): FloatArray = samples.copyOf(count)

    fun clear() {
        samples.fill(0f)
        count = 0
    }

    private fun compact() {
        val half = capacity / 2
        for (i in 0 until half) {
            val a = samples[i * 2].toDouble()
            val b = samples[i * 2 + 1].toDouble()
            samples[i] = sqrt((a * a + b * b) * 0.5).toFloat().coerceIn(0f, 1f)
        }
        for (i in half until capacity) {
            samples[i] = 0f
        }
        count = half
    }
}

/**
 * Local-only voice memo recorder producing MPEG-4/AAC (.m4a) files under
 * `filesDir/attachments/voice/<uuid>.m4a`.
 *
 * All lifecycle transitions are serialized under [lock] with an explicit state machine
 * to guard against rapid double-taps, illegal [MediaRecorder] calls, hardware leaks,
 * and orphaned temporary files.
 */
class InlineVoiceMemoRecorder(
    context: Context,
) {
    private enum class RecorderState {
        IDLE,
        PREPARING,
        RECORDING,
        PAUSED,
        STOPPING,
    }

    private val appContext: Context = context.applicationContext ?: context
    private val lock = Any()

    @Volatile
    private var state: RecorderState = RecorderState.IDLE

    private var mediaRecorder: MediaRecorder? = null
    private var activeOutputFile: File? = null
    private var activeRelativePath: String? = null
    private var segmentStartedAtElapsedMs: Long = 0L
    private var accumulatedDurationMs: Long = 0L
    private val amplitudeCaptureBuffer = AmplitudeCaptureBuffer()

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isRecording(): Boolean = state == RecorderState.RECORDING

    fun isPaused(): Boolean = state == RecorderState.PAUSED

    fun startRecording(): Result<File> = synchronized(lock) {
        if (!hasRecordAudioPermission()) {
            return Result.failure(SecurityException("RECORD_AUDIO permission is not granted"))
        }

        if (state != RecorderState.IDLE) {
            return Result.failure(IllegalStateException("Recorder is already active ($state)"))
        }
        if (mediaRecorder != null || activeOutputFile != null) {
            cancelRecordingLocked()
        }

        val voiceDir = try {
            val attachmentsRoot = File(appContext.filesDir, ATTACHMENTS_ROOT_DIR)
            if (NoteAttachmentHelper.isSymbolicLinkSafely(attachmentsRoot)) {
                return Result.failure(SecurityException("Voice memo root directory is a symbolic link"))
            }
            val rawVoiceDir = File(appContext.filesDir, VOICE_ATTACHMENTS_DIR)
            if (NoteAttachmentHelper.isSymbolicLinkSafely(rawVoiceDir)) {
                return Result.failure(SecurityException("Voice memo directory is a symbolic link"))
            }
            val rootCanonical = attachmentsRoot.canonicalFile
            val rootPrefix = rootCanonical.path.let { path ->
                if (path.endsWith(File.separator)) path else path + File.separator
            }
            val resolvedVoiceDir = rawVoiceDir.canonicalFile
            if (!resolvedVoiceDir.path.startsWith(rootPrefix)) {
                return Result.failure(SecurityException("Voice memo directory escaped containment"))
            }
            resolvedVoiceDir
        } catch (e: IOException) {
            return Result.failure(e)
        } catch (e: SecurityException) {
            return Result.failure(e)
        }
        if (!voiceDir.exists() && !voiceDir.mkdirs()) {
            return Result.failure(IOException("Unable to create voice memo directory"))
        }

        val fileName = "${UUID.randomUUID()}.m4a"
        val outputFile = try {
            val candidate = File(voiceDir, fileName).canonicalFile
            val rootPrefix = voiceDir.path.let { path ->
                if (path.endsWith(File.separator)) path else path + File.separator
            }
            if (!candidate.path.startsWith(rootPrefix)) {
                return Result.failure(SecurityException("Voice memo output path escaped containment"))
            }
            candidate
        } catch (e: IOException) {
            return Result.failure(e)
        } catch (e: SecurityException) {
            return Result.failure(e)
        }
        val relativePath = "$VOICE_ATTACHMENTS_DIR/$fileName"

        state = RecorderState.PREPARING
        var recorder: MediaRecorder? = null
        var started = false
        return try {
            recorder = createPlatformRecorder().apply {
                setOnErrorListener { failedRecorder, _, _ ->
                    handleRecorderError(failedRecorder)
                }
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(AUDIO_CHANNELS_MONO)
                setAudioSamplingRate(AUDIO_SAMPLE_RATE_HZ)
                setAudioEncodingBitRate(AUDIO_BIT_RATE_BPS)
                setOutputFile(outputFile.absolutePath)
                prepare()
                start()
            }

            mediaRecorder = recorder
            activeOutputFile = outputFile
            activeRelativePath = relativePath
            accumulatedDurationMs = 0L
            amplitudeCaptureBuffer.clear()
            segmentStartedAtElapsedMs = SystemClock.elapsedRealtime()
            state = RecorderState.RECORDING
            started = true
            Result.success(outputFile)
        } catch (_: SecurityException) {
            Result.failure(SecurityException("Microphone access denied"))
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: RuntimeException) {
            Result.failure(e)
        } finally {
            if (!started) {
                clearActiveStateLocked()
                releaseRecorderSafely(recorder)
                safeDelete(outputFile)
            }
        }
    }

    fun pauseRecording(): Boolean = synchronized(lock) {
        val recorder = mediaRecorder
        if (state != RecorderState.RECORDING || recorder == null) {
            return false
        }
        return try {
            recorder.pause()
            accumulatedDurationMs += elapsedSinceSegmentStart()
            segmentStartedAtElapsedMs = 0L
            state = RecorderState.PAUSED
            true
        } catch (_: IllegalStateException) {
            cancelRecordingLocked()
            false
        } catch (_: RuntimeException) {
            cancelRecordingLocked()
            false
        }
    }

    fun resumeRecording(): Boolean = synchronized(lock) {
        val recorder = mediaRecorder
        if (state != RecorderState.PAUSED || recorder == null) {
            return false
        }
        return try {
            recorder.resume()
            segmentStartedAtElapsedMs = SystemClock.elapsedRealtime()
            state = RecorderState.RECORDING
            true
        } catch (_: IllegalStateException) {
            cancelRecordingLocked()
            false
        } catch (_: RuntimeException) {
            cancelRecordingLocked()
            false
        }
    }

    fun stopRecording(): RecordedVoiceMemo? = synchronized(lock) {
        val currentState = state
        if (currentState != RecorderState.RECORDING && currentState != RecorderState.PAUSED) {
            if (currentState == RecorderState.IDLE && (mediaRecorder != null || activeOutputFile != null)) {
                cancelRecordingLocked()
            }
            return null
        }

        val recorder = mediaRecorder
        val outputFile = activeOutputFile
        val relativePath = activeRelativePath
        val activeSegmentMs = if (currentState == RecorderState.RECORDING) {
            elapsedSinceSegmentStart()
        } else {
            0L
        }
        val durationMillis = (accumulatedDurationMs + activeSegmentMs).coerceAtLeast(0L)
        val capturedAmplitudes = amplitudeCaptureBuffer.snapshot()

        state = RecorderState.STOPPING
        mediaRecorder = null
        activeOutputFile = null
        activeRelativePath = null
        segmentStartedAtElapsedMs = 0L
        accumulatedDurationMs = 0L
        amplitudeCaptureBuffer.clear()

        if (recorder == null || outputFile == null || relativePath == null) {
            try {
                releaseRecorderSafely(recorder)
                safeDelete(outputFile)
            } finally {
                state = RecorderState.IDLE
            }
            return null
        }

        var stoppedCleanly = false
        try {
            recorder.stop()
            stoppedCleanly = true
        } catch (_: IllegalStateException) {
            stoppedCleanly = false
        } catch (_: RuntimeException) {
            stoppedCleanly = false
        } finally {
            releaseRecorderSafely(recorder)
            state = RecorderState.IDLE
        }

        val sizeBytes = if (outputFile.isFile) outputFile.length() else 0L
        if (!stoppedCleanly || sizeBytes < MIN_VALID_M4A_BYTES) {
            safeDelete(outputFile)
            return null
        }

        val waveformBars = if (capturedAmplitudes.isNotEmpty()) {
            VoiceWaveformExtractor.downsamplePeaks(capturedAmplitudes, DEFAULT_WAVEFORM_BAR_COUNT)
        } else {
            emptyList()
        }

        return RecordedVoiceMemo(
            relativePath = relativePath,
            sizeBytes = sizeBytes,
            durationMillis = durationMillis,
            waveformBars = waveformBars,
        )
    }

    fun cancelRecording(): Unit = synchronized(lock) {
        cancelRecordingLocked()
    }

    /**
     * Records a normalized amplitude sample (`0f..1f`) into the bounded capture buffer while
     * recording is active. Non-finite values are ignored.
     */
    fun recordAmplitudeSample(normalized: Float): Unit = synchronized(lock) {
        if (state != RecorderState.RECORDING) return
        amplitudeCaptureBuffer.record(normalized)
    }

    fun maxAmplitudeNormalized(): Float = synchronized(lock) {
        val recorder = mediaRecorder
        if (state != RecorderState.RECORDING || recorder == null) {
            return 0f
        }
        val rawAmplitude = try {
            recorder.maxAmplitude
        } catch (_: IllegalStateException) {
            return 0f
        } catch (_: RuntimeException) {
            return 0f
        }
        val normalized = if (rawAmplitude <= 0) {
            0f
        } else {
            val linear = (rawAmplitude / MAX_AMPLITUDE_RAW).coerceIn(0f, 1f)
            sqrt(linear).coerceIn(0f, 1f)
        }
        amplitudeCaptureBuffer.record(normalized)
        return normalized
    }

    fun release() {
        cancelRecording()
    }

    private fun handleRecorderError(failedRecorder: MediaRecorder?) = synchronized(lock) {
        if (failedRecorder != null && mediaRecorder === failedRecorder) {
            cancelRecordingLocked()
        }
    }

    private fun cancelRecordingLocked() {
        val currentState = state
        val recorder = mediaRecorder
        val outputFile = activeOutputFile
        if (currentState == RecorderState.IDLE && recorder == null && outputFile == null) {
            return
        }

        val shouldStop = currentState == RecorderState.RECORDING || currentState == RecorderState.PAUSED
        state = RecorderState.STOPPING
        mediaRecorder = null
        activeOutputFile = null
        activeRelativePath = null
        segmentStartedAtElapsedMs = 0L
        accumulatedDurationMs = 0L
        amplitudeCaptureBuffer.clear()

        try {
            if (recorder != null && shouldStop) {
                runCatching { recorder.stop() }
            }
        } finally {
            releaseRecorderSafely(recorder)
            safeDelete(outputFile)
            state = RecorderState.IDLE
        }
    }

    private fun clearActiveStateLocked() {
        mediaRecorder = null
        activeOutputFile = null
        activeRelativePath = null
        segmentStartedAtElapsedMs = 0L
        accumulatedDurationMs = 0L
        amplitudeCaptureBuffer.clear()
        state = RecorderState.IDLE
    }

    private fun elapsedSinceSegmentStart(): Long {
        if (segmentStartedAtElapsedMs <= 0L) return 0L
        return (SystemClock.elapsedRealtime() - segmentStartedAtElapsedMs).coerceAtLeast(0L)
    }

    private fun releaseRecorderSafely(recorder: MediaRecorder?) {
        if (recorder == null) return
        runCatching { recorder.setOnErrorListener(null) }
        runCatching { recorder.reset() }
        runCatching { recorder.release() }
    }

    private fun createPlatformRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            createLegacyRecorder()
        }
    }

    @Suppress("DEPRECATION")
    private fun createLegacyRecorder(): MediaRecorder = MediaRecorder()

    private fun safeDelete(file: File?) {
        if (file == null) return
        runCatching {
            if (file.exists()) {
                file.delete()
            }
        }
    }
}

/**
 * Lightweight local playback wrapper around [MediaPlayer] for voice memo previews and
 * inline waveform playback with seeking and variable speed (`1.0x`, `1.5x`, `2.0x`).
 */
class VoiceMemoPlayer {
    private val lock = Any()

    private var mediaPlayer: MediaPlayer? = null
    private var activeFilePath: String? = null
    private var activeOnCompleted: (() -> Unit)? = null
    private var paused: Boolean = false
    private var cachedDurationMs: Int = 0
    private var playbackSpeed: Float = DEFAULT_PLAYBACK_SPEED
    private var appliedPlaybackSpeed: Float = DEFAULT_PLAYBACK_SPEED

    fun play(
        file: File,
        onCompleted: () -> Unit = {},
    ): Boolean = synchronized(lock) {
        if (!isPlayableFile(file)) {
            return false
        }

        val targetPath = file.absolutePath
        val existing = mediaPlayer
        if (existing != null && paused && activeFilePath == targetPath) {
            activeOnCompleted = onCompleted
            return try {
                existing.start()
                if (appliedPlaybackSpeed != playbackSpeed &&
                    applyPlaybackSpeedLocked(existing, playbackSpeed)
                ) {
                    appliedPlaybackSpeed = playbackSpeed
                }
                paused = false
                true
            } catch (_: RuntimeException) {
                stopLocked(resetSpeed = false)
                false
            }
        }

        return prepareAndStartLocked(
            file = file,
            initialPositionMs = 0,
            autoPlay = true,
            onCompleted = onCompleted,
        )
    }

    /**
     * Prepares [file] (or reuses it if already loaded), seeks cleanly to [positionMs] clamped
     * to the media duration, and either starts playback or stays paused ready for Play.
     */
    fun prepareAndSeek(
        file: File,
        positionMs: Int,
        autoPlay: Boolean,
        onCompleted: () -> Unit = {},
    ): Boolean = synchronized(lock) {
        if (!isPlayableFile(file)) {
            return false
        }

        val targetPath = file.absolutePath
        val existing = mediaPlayer
        if (existing != null && activeFilePath == targetPath) {
            activeOnCompleted = onCompleted
            val clamped = clampPositionLocked(positionMs, durationMsLocked())
            if (!seekPlayerSafely(existing, clamped)) {
                stopLocked(resetSpeed = false)
                return false
            }
            return try {
                if (autoPlay) {
                    if (!isPlayingLocked(existing)) {
                        existing.start()
                    }
                    if (appliedPlaybackSpeed != playbackSpeed &&
                        applyPlaybackSpeedLocked(existing, playbackSpeed)
                    ) {
                        appliedPlaybackSpeed = playbackSpeed
                    }
                    paused = false
                } else {
                    if (isPlayingLocked(existing)) {
                        existing.pause()
                    }
                    paused = true
                }
                true
            } catch (_: RuntimeException) {
                stopLocked(resetSpeed = false)
                false
            }
        }

        return prepareAndStartLocked(
            file = file,
            initialPositionMs = positionMs,
            autoPlay = autoPlay,
            onCompleted = onCompleted,
        )
    }

    /**
     * Seeks the currently loaded voice memo to [positionMs] clamped to `0..durationMs`,
     * working smoothly both while playing and while paused.
     */
    fun seekTo(positionMs: Int): Boolean = synchronized(lock) {
        val player = mediaPlayer ?: return false
        val clamped = clampPositionLocked(positionMs, durationMsLocked())
        return seekPlayerSafely(player, clamped)
    }

    /**
     * Sets playback speed to one of [SUPPORTED_PLAYBACK_SPEEDS] (`1.0f`, `1.5f`, `2.0f`).
     * Stores the chosen speed so it re-applies cleanly when playback starts or resumes.
     * Avoids calling `setPlaybackParams` while paused because Android's `MediaPlayer` may
     * implicitly start playback when playback params are modified on a paused instance.
     */
    fun setPlaybackSpeed(speed: Float): Boolean = synchronized(lock) {
        if (!speed.isFinite() || SUPPORTED_PLAYBACK_SPEEDS.none { it == speed }) {
            return false
        }
        val player = mediaPlayer
        if (player != null && isPlayingLocked(player)) {
            if (!applyPlaybackSpeedLocked(player, speed)) {
                return false
            }
            appliedPlaybackSpeed = speed
        }
        playbackSpeed = speed
        true
    }

    fun playbackSpeed(): Float = synchronized(lock) { playbackSpeed }

    fun activeFilePath(): String? = synchronized(lock) { activeFilePath }

    fun isPaused(): Boolean = synchronized(lock) { paused && mediaPlayer != null }

    fun pause(): Unit = synchronized(lock) {
        val player = mediaPlayer ?: return
        try {
            if (player.isPlaying) {
                player.pause()
                paused = true
            }
        } catch (_: RuntimeException) {
            stopLocked(resetSpeed = false)
        }
    }

    fun stop(): Unit = synchronized(lock) {
        stopLocked(resetSpeed = true)
    }

    fun currentPositionMs(): Int = synchronized(lock) {
        val player = mediaPlayer ?: return 0
        return try {
            player.currentPosition.coerceAtLeast(0)
        } catch (_: RuntimeException) {
            0
        }
    }

    fun durationMs(): Int = synchronized(lock) {
        durationMsLocked()
    }

    fun isPlaying(): Boolean = synchronized(lock) {
        val player = mediaPlayer ?: return false
        return isPlayingLocked(player)
    }

    fun release() {
        stop()
    }

    private fun prepareAndStartLocked(
        file: File,
        initialPositionMs: Int,
        autoPlay: Boolean,
        onCompleted: () -> Unit,
    ): Boolean {
        stopLocked(resetSpeed = false)

        val targetPath = file.absolutePath
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.setDataSource(targetPath)
            player.setOnCompletionListener { completedPlayer ->
                val callback = synchronized(lock) {
                    if (mediaPlayer === completedPlayer) {
                        val cb = activeOnCompleted
                        stopLocked(resetSpeed = false)
                        cb
                    } else {
                        null
                    }
                }
                callback?.invoke()
            }
            player.setOnErrorListener { errorPlayer, _, _ ->
                val callback = synchronized(lock) {
                    if (mediaPlayer === errorPlayer) {
                        val cb = activeOnCompleted
                        stopLocked(resetSpeed = false)
                        cb
                    } else {
                        null
                    }
                }
                callback?.invoke()
                true
            }
            player.prepare()
            val duration = player.duration.coerceAtLeast(0)
            cachedDurationMs = duration
            val clampedPosition = clampPositionLocked(initialPositionMs, duration)
            if (clampedPosition > 0) {
                seekPlayerSafely(player, clampedPosition)
            }

            appliedPlaybackSpeed = DEFAULT_PLAYBACK_SPEED
            if (autoPlay) {
                player.start()
                if (playbackSpeed != DEFAULT_PLAYBACK_SPEED &&
                    applyPlaybackSpeedLocked(player, playbackSpeed)
                ) {
                    appliedPlaybackSpeed = playbackSpeed
                }
                paused = false
            } else {
                paused = true
            }

            mediaPlayer = player
            activeFilePath = targetPath
            activeOnCompleted = onCompleted
            true
        } catch (_: IOException) {
            releasePlayerSafely(player)
            false
        } catch (_: RuntimeException) {
            releasePlayerSafely(player)
            false
        }
    }

    private fun durationMsLocked(): Int {
        val player = mediaPlayer ?: return cachedDurationMs
        return try {
            player.duration.coerceAtLeast(0).also { cachedDurationMs = it }
        } catch (_: RuntimeException) {
            cachedDurationMs
        }
    }

    private fun isPlayingLocked(player: MediaPlayer): Boolean = try {
        player.isPlaying
    } catch (_: RuntimeException) {
        false
    }

    private fun clampPositionLocked(positionMs: Int, durationMs: Int): Int {
        if (durationMs <= 0) return 0
        return positionMs.coerceIn(0, durationMs)
    }

    private fun seekPlayerSafely(player: MediaPlayer, positionMs: Int): Boolean = try {
        player.seekTo(positionMs.toLong(), MediaPlayer.SEEK_CLOSEST)
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    private fun applyPlaybackSpeedLocked(player: MediaPlayer, speed: Float): Boolean = try {
        val params = player.playbackParams ?: PlaybackParams()
        player.playbackParams = params.setSpeed(speed)
        true
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    private fun isPlayableFile(file: File): Boolean =
        file.exists() && file.isFile && file.canRead() && file.length() > 0L

    private fun stopLocked(resetSpeed: Boolean) {
        val player = mediaPlayer
        mediaPlayer = null
        activeFilePath = null
        activeOnCompleted = null
        paused = false
        cachedDurationMs = 0
        appliedPlaybackSpeed = DEFAULT_PLAYBACK_SPEED
        if (resetSpeed) {
            playbackSpeed = DEFAULT_PLAYBACK_SPEED
        }
        if (player != null) {
            runCatching {
                if (player.isPlaying) {
                    player.stop()
                }
            }
            runCatching { player.setOnCompletionListener(null) }
            runCatching { player.setOnErrorListener(null) }
            releasePlayerSafely(player)
        }
    }

    private fun releasePlayerSafely(player: MediaPlayer) {
        runCatching { player.reset() }
        runCatching { player.release() }
    }

    companion object {
        const val DEFAULT_PLAYBACK_SPEED: Float = 1.0f
        val SUPPORTED_PLAYBACK_SPEEDS: List<Float> = listOf(1.0f, 1.5f, 2.0f)
    }
}
