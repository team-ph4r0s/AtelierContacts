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
 */
class InlineVoiceMemoRecorder(
    context: Context,
) {
    private val appContext: Context = context.applicationContext ?: context
    private val lock = Any()

    private var mediaRecorder: MediaRecorder? = null
    private var activeOutputFile: File? = null
    private var activeRelativePath: String? = null
    private var startedAtElapsedMs: Long = 0L
    private var recording: Boolean = false

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startRecording(): Result<File> = synchronized(lock) {
        if (!hasRecordAudioPermission()) {
            return Result.failure(SecurityException("RECORD_AUDIO permission is not granted"))
        }

        if (recording || mediaRecorder != null) {
            cancelRecordingLocked()
        }

        val voiceDir = File(appContext.filesDir, VOICE_ATTACHMENTS_DIR)
        if (!voiceDir.exists() && !voiceDir.mkdirs()) {
            return Result.failure(IOException("Unable to create voice memo directory"))
        }

        val fileName = "${UUID.randomUUID()}.m4a"
        val outputFile = File(voiceDir, fileName)
        val relativePath = "$VOICE_ATTACHMENTS_DIR/$fileName"

        val recorder = createPlatformRecorder()
        return try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioChannels(AUDIO_CHANNELS_MONO)
            recorder.setAudioSamplingRate(AUDIO_SAMPLE_RATE_HZ)
            recorder.setAudioEncodingBitRate(AUDIO_BIT_RATE_BPS)
            recorder.setOutputFile(outputFile.absolutePath)
            recorder.prepare()
            recorder.start()

            mediaRecorder = recorder
            activeOutputFile = outputFile
            activeRelativePath = relativePath
            startedAtElapsedMs = SystemClock.elapsedRealtime()
            recording = true
            Result.success(outputFile)
        } catch (_: SecurityException) {
            cleanupFailedStart(recorder, outputFile)
            Result.failure(SecurityException("Microphone access denied"))
        } catch (e: IOException) {
            cleanupFailedStart(recorder, outputFile)
            Result.failure(e)
        } catch (e: RuntimeException) {
            cleanupFailedStart(recorder, outputFile)
            Result.failure(e)
        }
    }

    fun stopRecording(): RecordedVoiceMemo? = synchronized(lock) {
        val recorder = mediaRecorder
        val outputFile = activeOutputFile
        val relativePath = activeRelativePath
        val wasRecording = recording
        val durationMillis = (SystemClock.elapsedRealtime() - startedAtElapsedMs).coerceAtLeast(0L)

        clearActiveStateLocked()

        if (!wasRecording || recorder == null || outputFile == null || relativePath == null) {
            runCatching { recorder?.release() }
            safeDelete(outputFile)
            return null
        }

        var stoppedCleanly = false
        try {
            recorder.stop()
            stoppedCleanly = true
        } catch (_: RuntimeException) {
            stoppedCleanly = false
        } finally {
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
        }

        val sizeBytes = if (outputFile.exists()) outputFile.length() else 0L
        if (!stoppedCleanly || sizeBytes <= 0L) {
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
        if (!recording || recorder == null) {
            return 0f
        }
        val rawAmplitude = try {
            recorder.maxAmplitude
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

    private fun cancelRecordingLocked() {
        val recorder = mediaRecorder
        val outputFile = activeOutputFile
        clearActiveStateLocked()

        if (recorder != null) {
            runCatching { recorder.stop() }
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
        }
        safeDelete(outputFile)
    }

    private fun clearActiveStateLocked() {
        mediaRecorder = null
        activeOutputFile = null
        activeRelativePath = null
        startedAtElapsedMs = 0L
        recording = false
    }

    private fun cleanupFailedStart(recorder: MediaRecorder, outputFile: File) {
        clearActiveStateLocked()
        runCatching { recorder.reset() }
        runCatching { recorder.release() }
        safeDelete(outputFile)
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
            player.setOnCompletionListener {
                synchronized(lock) {
                    paused = false
                    stopLocked()
                }
                onCompleted()
            }
            player.setOnErrorListener { _, _, _ ->
                synchronized(lock) {
                    stopLocked()
                }
                onCompleted()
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
            runCatching { player.release() }
            false
        } catch (_: RuntimeException) {
            runCatching { player.release() }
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
            runCatching { player.reset() }
            runCatching { player.release() }
        }
    }
}
