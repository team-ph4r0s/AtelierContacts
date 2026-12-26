package team.pharos.notes.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.sqrt

private const val VOICE_ATTACHMENTS_DIR = "attachments/voice"
private const val AUDIO_SAMPLE_RATE_HZ = 44_100
private const val AUDIO_BIT_RATE_BPS = 96_000
private const val AUDIO_CHANNELS_MONO = 1
private const val MAX_AMPLITUDE_RAW = 32_767f
private const val MIN_VALID_M4A_BYTES = 16L

/**
 * Metadata for a finalized local voice memo stored under app-private files storage.
 */
data class RecordedVoiceMemo(
    val relativePath: String,
    val sizeBytes: Long,
    val durationMillis: Long,
)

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
            File(appContext.filesDir, VOICE_ATTACHMENTS_DIR).canonicalFile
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

        state = RecorderState.STOPPING
        mediaRecorder = null
        activeOutputFile = null
        activeRelativePath = null
        segmentStartedAtElapsedMs = 0L
        accumulatedDurationMs = 0L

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

        return RecordedVoiceMemo(
            relativePath = relativePath,
            sizeBytes = sizeBytes,
            durationMillis = durationMillis,
        )
    }

    fun cancelRecording(): Unit = synchronized(lock) {
        cancelRecordingLocked()
    }

    fun maxAmplitudeNormalized(): Float = synchronized(lock) {
        val recorder = mediaRecorder
        if (state != RecorderState.RECORDING || recorder == null) {
            return 0f
        }
        val rawAmplitude = try {
            recorder.maxAmplitude
        } catch (_: IllegalStateException) {
            0
        } catch (_: RuntimeException) {
            0
        }
        if (rawAmplitude <= 0) {
            return 0f
        }
        val linear = (rawAmplitude / MAX_AMPLITUDE_RAW).coerceIn(0f, 1f)
        return sqrt(linear).coerceIn(0f, 1f)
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
 * Lightweight local playback wrapper around [MediaPlayer] for voice memo previews.
 */
class VoiceMemoPlayer {
    private val lock = Any()

    private var mediaPlayer: MediaPlayer? = null
    private var activeFilePath: String? = null
    private var paused: Boolean = false
    private var cachedDurationMs: Int = 0

    fun play(
        file: File,
        onCompleted: () -> Unit = {},
    ): Boolean = synchronized(lock) {
        if (!file.exists() || !file.isFile || !file.canRead() || file.length() <= 0L) {
            return false
        }

        val targetPath = file.absolutePath
        val existing = mediaPlayer
        if (existing != null && paused && activeFilePath == targetPath) {
            return try {
                existing.start()
                paused = false
                true
            } catch (_: RuntimeException) {
                stopLocked()
                false
            }
        }

        stopLocked()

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
                val shouldNotify = synchronized(lock) {
                    if (mediaPlayer === completedPlayer) {
                        paused = false
                        stopLocked()
                        true
                    } else {
                        false
                    }
                }
                if (shouldNotify) {
                    onCompleted()
                }
            }
            player.setOnErrorListener { errorPlayer, _, _ ->
                val shouldNotify = synchronized(lock) {
                    if (mediaPlayer === errorPlayer) {
                        stopLocked()
                        true
                    } else {
                        false
                    }
                }
                if (shouldNotify) {
                    onCompleted()
                }
                true
            }
            player.prepare()
            cachedDurationMs = player.duration.coerceAtLeast(0)
            player.start()

            mediaPlayer = player
            activeFilePath = targetPath
            paused = false
            true
        } catch (_: IOException) {
            releasePlayerSafely(player)
            false
        } catch (_: RuntimeException) {
            releasePlayerSafely(player)
            false
        }
    }

    fun pause(): Unit = synchronized(lock) {
        val player = mediaPlayer ?: return
        try {
            if (player.isPlaying) {
                player.pause()
                paused = true
            }
        } catch (_: RuntimeException) {
            stopLocked()
        }
    }

    fun stop(): Unit = synchronized(lock) {
        stopLocked()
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
        val player = mediaPlayer
        if (player == null) {
            return cachedDurationMs
        }
        return try {
            player.duration.coerceAtLeast(0).also { cachedDurationMs = it }
        } catch (_: RuntimeException) {
            cachedDurationMs
        }
    }

    fun isPlaying(): Boolean = synchronized(lock) {
        val player = mediaPlayer ?: return false
        return try {
            player.isPlaying
        } catch (_: RuntimeException) {
            false
        }
    }

    fun release() {
        stop()
    }

    private fun stopLocked() {
        val player = mediaPlayer
        mediaPlayer = null
        activeFilePath = null
        paused = false
        cachedDurationMs = 0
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
}
