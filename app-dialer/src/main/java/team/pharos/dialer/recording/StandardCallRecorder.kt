package team.pharos.dialer.recording

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import team.pharos.dialer.telecom.AudioRoute
import team.pharos.dialer.telecom.CallController

class StandardCallRecorder(private val context: Context) {

    data class CompletedTempRecording(
        val tempFile: File,
        val format: RecordingFormat,
        val durationMs: Long,
        val waveformPeaks: List<Float>,
        val tierUsed: RecordingTier
    )

    private data class SavedAudioRouteState(
        val usedTelecomRoute: Boolean,
        val previousTelecomRoute: AudioRoute,
        val usedAudioManagerDevice: Boolean,
        val previousCommunicationDeviceId: Int?,
        val usedLegacySpeakerFlag: Boolean,
        val previousSpeakerphoneOn: Boolean
    )

    private data class ActiveSession(
        val outputFile: File,
        val format: RecordingFormat,
        val startedAtElapsedMs: Long,
        val savedAudioRoute: SavedAudioRouteState?,
        val mediaRecorder: MediaRecorder?,
        val audioRecord: AudioRecord?,
        val workerThread: Thread?,
        val runningFlag: AtomicBoolean,
        val samples: MutableList<Float>
    )

    private val stateLock = Any()
    private val samplesLock = Any()
    private var activeSession: ActiveSession? = null

    fun start(
        outputFile: File,
        format: RecordingFormat,
        audioSource: Int,
        speakerphoneAssist: Boolean,
        playComplianceTone: Boolean,
        onLevelUpdate: (Float) -> Unit
    ): Result<Unit> {
        if (!hasRecordAudioPermission()) {
            return Result.failure(SecurityException("RECORD_AUDIO permission is required"))
        }

        synchronized(stateLock) {
            if (activeSession != null) {
                return Result.failure(IllegalStateException("Recording is already in progress"))
            }
        }

        val effectiveFormat = resolveEffectiveFormat(format)
        var savedAudioRoute: SavedAudioRouteState? = null
        var mediaRecorder: MediaRecorder? = null
        var audioRecord: AudioRecord? = null
        var workerThread: Thread? = null
        val runningFlag = AtomicBoolean(false)
        val samples = ArrayList<Float>()

        return runCatching {
            prepareParentDirectory(outputFile)

            if (speakerphoneAssist) {
                savedAudioRoute = enableSpeakerphoneAssist()
            }

            if (playComplianceTone) {
                playStartComplianceTone()
            }

            val startedAtElapsedMs = SystemClock.elapsedRealtime()

            if (effectiveFormat == RecordingFormat.WAV) {
                val recorder = createAndStartAudioRecord(audioSource, outputFile)
                audioRecord = recorder
                runningFlag.set(true)
                workerThread = startWavCaptureThread(
                    audioRecord = recorder,
                    outputFile = outputFile,
                    runningFlag = runningFlag,
                    samples = samples,
                    onLevelUpdate = onLevelUpdate
                )
            } else {
                val recorder = createAndStartMediaRecorder(audioSource, effectiveFormat, outputFile)
                mediaRecorder = recorder
                runningFlag.set(true)
                workerThread = startAmplitudeSamplerThread(
                    mediaRecorder = recorder,
                    runningFlag = runningFlag,
                    samples = samples,
                    onLevelUpdate = onLevelUpdate
                )
            }

            val session = ActiveSession(
                outputFile = outputFile,
                format = effectiveFormat,
                startedAtElapsedMs = startedAtElapsedMs,
                savedAudioRoute = savedAudioRoute,
                mediaRecorder = mediaRecorder,
                audioRecord = audioRecord,
                workerThread = workerThread,
                runningFlag = runningFlag,
                samples = samples
            )

            val installed = synchronized(stateLock) {
                if (activeSession == null) {
                    activeSession = session
                    true
                } else {
                    false
                }
            }
            if (!installed) {
                error("Recording session conflicted with an active recording")
            }
        }.onFailure {
            runningFlag.set(false)
            workerThread?.interrupt()
            stopAudioRecord(audioRecord)
            joinQuietly(workerThread)
            releaseAudioRecord(audioRecord)
            releaseMediaRecorder(mediaRecorder)
            restoreAudioRoute(savedAudioRoute)
            secureOverwriteAndDelete(outputFile)
        }
    }

    fun stop(): CompletedTempRecording? {
        val session = synchronized(stateLock) {
            val current = activeSession ?: return null
            activeSession = null
            current
        }

        val durationMs = (SystemClock.elapsedRealtime() - session.startedAtElapsedMs)
            .coerceAtLeast(0L)

        session.runningFlag.set(false)
        session.workerThread?.interrupt()

        if (session.format == RecordingFormat.WAV) {
            stopAudioRecord(session.audioRecord)
            joinQuietly(session.workerThread)
            releaseAudioRecord(session.audioRecord)
            finalizeWavHeader(session.outputFile)
        } else {
            joinQuietly(session.workerThread)
            releaseMediaRecorder(session.mediaRecorder)
        }

        restoreAudioRoute(session.savedAudioRoute)

        val collectedSamples = synchronized(samplesLock) {
            val copy = ArrayList(session.samples)
            session.samples.clear()
            copy
        }
        val peaks = WaveformSampler.downsample(collectedSamples, WaveformSampler.DEFAULT_BAR_COUNT)

        return CompletedTempRecording(
            tempFile = session.outputFile,
            format = session.format,
            durationMs = durationMs,
            waveformPeaks = peaks,
            tierUsed = RecordingTier.TIER_1_NATIVE
        )
    }

    fun cancelAndDelete() {
        val session = synchronized(stateLock) {
            val current = activeSession ?: return
            activeSession = null
            current
        }

        session.runningFlag.set(false)
        session.workerThread?.interrupt()

        if (session.format == RecordingFormat.WAV) {
            stopAudioRecord(session.audioRecord)
            joinQuietly(session.workerThread)
            releaseAudioRecord(session.audioRecord)
        } else {
            joinQuietly(session.workerThread)
            releaseMediaRecorder(session.mediaRecorder)
        }

        restoreAudioRoute(session.savedAudioRoute)

        synchronized(samplesLock) {
            session.samples.clear()
        }
        secureOverwriteAndDelete(session.outputFile)
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun resolveEffectiveFormat(requested: RecordingFormat): RecordingFormat =
        if (requested == RecordingFormat.OPUS && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            RecordingFormat.M4A
        } else {
            requested
        }

    private fun prepareParentDirectory(outputFile: File) {
        val parent = outputFile.parentFile ?: return
        if (!parent.exists()) {
            parent.mkdirs()
        }
    }

    private fun createAndStartMediaRecorder(
        audioSource: Int,
        format: RecordingFormat,
        outputFile: File
    ): MediaRecorder {
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        try {
            recorder.setAudioSource(audioSource)
            configureMediaRecorderFormat(recorder, format)
            recorder.setAudioSamplingRate(SAMPLE_RATE_HZ)
            recorder.setAudioChannels(CHANNEL_COUNT)
            recorder.setOutputFile(outputFile.absolutePath)
            recorder.prepare()
            recorder.start()
            return recorder
        } catch (error: Throwable) {
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
            throw error
        }
    }

    private fun configureMediaRecorderFormat(recorder: MediaRecorder, format: RecordingFormat) {
        if (format == RecordingFormat.OPUS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            recorder.setOutputFormat(MediaRecorder.OutputFormat.OGG)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            recorder.setAudioEncodingBitRate(OPUS_BITRATE_BPS)
        } else {
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioEncodingBitRate(AAC_BITRATE_BPS)
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAndStartAudioRecord(
        audioSource: Int,
        outputFile: File
    ): AudioRecord {
        val minBufferSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferSize <= 0) {
            throw IllegalStateException("AudioRecord minimum buffer size unavailable: $minBufferSize")
        }

        val targetBufferBytes = maxOf(minBufferSize * 2, MIN_WAV_BUFFER_BYTES)
        val alignedBufferBytes = if (targetBufferBytes % 2 == 0) {
            targetBufferBytes
        } else {
            targetBufferBytes + 1
        }

        val audioRecord = AudioRecord(
            audioSource,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            alignedBufferBytes
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { audioRecord.release() }
            throw IllegalStateException("AudioRecord failed to initialize")
        }

        try {
            writePlaceholderWavHeader(outputFile)
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("AudioRecord failed to enter recording state")
            }
            return audioRecord
        } catch (error: Throwable) {
            runCatching { audioRecord.stop() }
            runCatching { audioRecord.release() }
            throw error
        }
    }

    private fun startAmplitudeSamplerThread(
        mediaRecorder: MediaRecorder,
        runningFlag: AtomicBoolean,
        samples: MutableList<Float>,
        onLevelUpdate: (Float) -> Unit
    ): Thread = Thread(
        {
            while (runningFlag.get() && !Thread.currentThread().isInterrupted) {
                try {
                    Thread.sleep(SAMPLER_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (!runningFlag.get()) break

                val rawAmplitude = runCatching { mediaRecorder.maxAmplitude }.getOrDefault(0)
                val normalized = (rawAmplitude / MAX_AMPLITUDE_FLOAT).coerceIn(0f, 1f)
                appendSample(samples, normalized)
                runCatching { onLevelUpdate(normalized) }
            }
        },
        SAMPLER_THREAD_NAME
    ).apply {
        isDaemon = true
        start()
    }

    private fun startWavCaptureThread(
        audioRecord: AudioRecord,
        outputFile: File,
        runningFlag: AtomicBoolean,
        samples: MutableList<Float>,
        onLevelUpdate: (Float) -> Unit
    ): Thread = Thread(
        {
            val shortBuffer = ShortArray(WAV_READ_CHUNK_SHORTS)
            val byteBuffer = ByteArray(WAV_READ_CHUNK_SHORTS * BYTES_PER_SAMPLE)
            var lastLevelEmitMs = 0L

            runCatching {
                RandomAccessFile(outputFile, "rw").use { raf ->
                    raf.seek(WAV_HEADER_SIZE.toLong())
                    while (runningFlag.get() && !Thread.currentThread().isInterrupted) {
                        val readCount = audioRecord.read(shortBuffer, 0, shortBuffer.size)
                        if (readCount <= 0) {
                            if (readCount < 0) break
                            continue
                        }

                        var sumSquares = 0.0
                        for (i in 0 until readCount) {
                            val sample = shortBuffer[i].toInt()
                            val byteIndex = i * BYTES_PER_SAMPLE
                            byteBuffer[byteIndex] = (sample and 0xFF).toByte()
                            byteBuffer[byteIndex + 1] = ((sample ushr 8) and 0xFF).toByte()
                            val sampleFloat = sample.toDouble()
                            sumSquares += sampleFloat * sampleFloat
                        }
                        raf.write(byteBuffer, 0, readCount * BYTES_PER_SAMPLE)

                        val nowMs = SystemClock.elapsedRealtime()
                        if (nowMs - lastLevelEmitMs >= SAMPLER_INTERVAL_MS) {
                            lastLevelEmitMs = nowMs
                            val rms = sqrt(sumSquares / readCount).toFloat() / PCM_MAX_FLOAT
                            val normalized = rms.coerceIn(0f, 1f)
                            appendSample(samples, normalized)
                            runCatching { onLevelUpdate(normalized) }
                        }
                    }
                }
            }
        },
        WAV_THREAD_NAME
    ).apply {
        isDaemon = true
        start()
    }

    private fun appendSample(samples: MutableList<Float>, value: Float) {
        synchronized(samplesLock) {
            if (samples.size < MAX_RAW_SAMPLES) {
                samples.add(value)
            }
        }
    }

    private fun writePlaceholderWavHeader(file: File) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(0L)
            raf.write(buildWavHeader(0L))
        }
    }

    private fun finalizeWavHeader(file: File) {
        runCatching {
            if (!file.exists()) return
            val dataBytes = (file.length() - WAV_HEADER_SIZE).coerceAtLeast(0L)
            RandomAccessFile(file, "rw").use { raf ->
                if (raf.length() < WAV_HEADER_SIZE) return
                raf.seek(0L)
                raf.write(buildWavHeader(dataBytes))
            }
        }
    }

    private fun buildWavHeader(dataBytes: Long): ByteArray {
        val clampedDataBytes = dataBytes.coerceIn(0L, MAX_UINT32 - (WAV_HEADER_SIZE - 8L))
        val chunkSize = (36L + clampedDataBytes).toInt()
        val byteRate = SAMPLE_RATE_HZ * CHANNEL_COUNT * (WAV_BITS_PER_SAMPLE / 8)
        val blockAlign = (CHANNEL_COUNT * (WAV_BITS_PER_SAMPLE / 8)).toShort()

        return ByteBuffer.allocate(WAV_HEADER_SIZE)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                put('R'.code.toByte())
                put('I'.code.toByte())
                put('F'.code.toByte())
                put('F'.code.toByte())
                putInt(chunkSize)
                put('W'.code.toByte())
                put('A'.code.toByte())
                put('V'.code.toByte())
                put('E'.code.toByte())
                put('f'.code.toByte())
                put('m'.code.toByte())
                put('t'.code.toByte())
                put(' '.code.toByte())
                putInt(PCM_SUBCHUNK1_SIZE)
                putShort(PCM_AUDIO_FORMAT)
                putShort(CHANNEL_COUNT.toShort())
                putInt(SAMPLE_RATE_HZ)
                putInt(byteRate)
                putShort(blockAlign)
                putShort(WAV_BITS_PER_SAMPLE.toShort())
                put('d'.code.toByte())
                put('a'.code.toByte())
                put('t'.code.toByte())
                put('a'.code.toByte())
                putInt(clampedDataBytes.toInt())
            }
            .array()
    }

    private fun playStartComplianceTone() {
        var toneGenerator: ToneGenerator? = null
        try {
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_VOICE_CALL, COMPLIANCE_TONE_VOLUME)
            }.getOrNull() ?: return

            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, COMPLIANCE_TONE_DURATION_MS)
            runCatching { Thread.sleep(COMPLIANCE_TONE_WAIT_MS) }
            runCatching { toneGenerator.stopTone() }
        } catch (_: Throwable) {
            // Non-fatal: recording proceeds even if compliance tone fails on a device.
        } finally {
            runCatching { toneGenerator?.release() }
        }
    }

    private fun enableSpeakerphoneAssist(): SavedAudioRouteState? = runCatching {
        val callState = CallController.callState.value
        val previousTelecomRoute = callState.audioRoute

        if (callState.calls.isNotEmpty()) {
            val changed = previousTelecomRoute != AudioRoute.SPEAKER
            if (changed) {
                CallController.setAudioRoute(AudioRoute.SPEAKER)
            }
            return@runCatching SavedAudioRouteState(
                usedTelecomRoute = changed,
                previousTelecomRoute = previousTelecomRoute,
                usedAudioManagerDevice = false,
                previousCommunicationDeviceId = null,
                usedLegacySpeakerFlag = false,
                previousSpeakerphoneOn = false
            )
        }

        val audioManager = context.getSystemService(AudioManager::class.java) ?: return@runCatching null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val previousDeviceId = audioManager.communicationDevice?.id
            val speakerDevice = audioManager.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            if (speakerDevice != null && previousDeviceId != speakerDevice.id) {
                val applied = audioManager.setCommunicationDevice(speakerDevice)
                if (applied) {
                    return@runCatching SavedAudioRouteState(
                        usedTelecomRoute = false,
                        previousTelecomRoute = previousTelecomRoute,
                        usedAudioManagerDevice = true,
                        previousCommunicationDeviceId = previousDeviceId,
                        usedLegacySpeakerFlag = false,
                        previousSpeakerphoneOn = false
                    )
                }
            }
        }

        @Suppress("DEPRECATION")
        val wasSpeakerOn = audioManager.isSpeakerphoneOn
        if (!wasSpeakerOn) {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = true
        }
        SavedAudioRouteState(
            usedTelecomRoute = false,
            previousTelecomRoute = previousTelecomRoute,
            usedAudioManagerDevice = false,
            previousCommunicationDeviceId = null,
            usedLegacySpeakerFlag = !wasSpeakerOn,
            previousSpeakerphoneOn = wasSpeakerOn
        )
    }.getOrNull()

    private fun restoreAudioRoute(saved: SavedAudioRouteState?) {
        if (saved == null) return
        runCatching {
            if (saved.usedTelecomRoute) {
                CallController.setAudioRoute(saved.previousTelecomRoute)
                return@runCatching
            }

            val audioManager = context.getSystemService(AudioManager::class.java) ?: return@runCatching

            if (saved.usedAudioManagerDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val previousId = saved.previousCommunicationDeviceId
                val restoredDevice = if (previousId != null) {
                    audioManager.availableCommunicationDevices.firstOrNull { it.id == previousId }
                } else {
                    null
                }
                if (restoredDevice != null) {
                    audioManager.setCommunicationDevice(restoredDevice)
                } else {
                    audioManager.clearCommunicationDevice()
                }
                return@runCatching
            }

            if (saved.usedLegacySpeakerFlag) {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = saved.previousSpeakerphoneOn
            }
        }
    }

    private fun releaseMediaRecorder(recorder: MediaRecorder?) {
        if (recorder == null) return
        runCatching { recorder.stop() }
        runCatching { recorder.reset() }
        runCatching { recorder.release() }
    }

    private fun stopAudioRecord(recorder: AudioRecord?) {
        if (recorder == null) return
        runCatching { recorder.stop() }
    }

    private fun releaseAudioRecord(recorder: AudioRecord?) {
        if (recorder == null) return
        runCatching { recorder.release() }
    }

    private fun joinQuietly(thread: Thread?) {
        if (thread == null || thread === Thread.currentThread()) return
        runCatching { thread.join(WORKER_JOIN_TIMEOUT_MS) }
    }

    private fun secureOverwriteAndDelete(file: File) {
        runCatching {
            if (!file.exists()) return
            val length = file.length()
            if (length > 0L) {
                val zeroBlock = ByteArray(SECURE_WIPE_CHUNK_BYTES)
                RandomAccessFile(file, "rw").use { raf ->
                    raf.seek(0L)
                    var remaining = length
                    while (remaining > 0L) {
                        val toWrite = minOf(remaining, zeroBlock.size.toLong()).toInt()
                        raf.write(zeroBlock, 0, toWrite)
                        remaining -= toWrite
                    }
                    raf.fd.sync()
                }
            }
            file.delete()
        }
    }

    private companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_COUNT = 1
        const val AAC_BITRATE_BPS = 64_000
        const val OPUS_BITRATE_BPS = 32_000

        const val WAV_HEADER_SIZE = 44
        const val WAV_BITS_PER_SAMPLE = 16
        const val BYTES_PER_SAMPLE = WAV_BITS_PER_SAMPLE / 8
        const val PCM_SUBCHUNK1_SIZE = 16
        const val PCM_AUDIO_FORMAT: Short = 1
        const val MIN_WAV_BUFFER_BYTES = (SAMPLE_RATE_HZ / 5) * BYTES_PER_SAMPLE
        const val WAV_READ_CHUNK_SHORTS = 800
        const val MAX_UINT32 = 0xFFFF_FFFFL

        const val SAMPLER_INTERVAL_MS = 100L
        const val MAX_AMPLITUDE_FLOAT = 32_767f
        const val PCM_MAX_FLOAT = 32_768f
        const val MAX_RAW_SAMPLES = 360_000

        const val COMPLIANCE_TONE_DURATION_MS = 160
        const val COMPLIANCE_TONE_WAIT_MS = 200L
        const val COMPLIANCE_TONE_VOLUME = 70

        const val WORKER_JOIN_TIMEOUT_MS = 2_000L
        const val SECURE_WIPE_CHUNK_BYTES = 8 * 1024

        const val SAMPLER_THREAD_NAME = "PharosRecorderSampler"
        const val WAV_THREAD_NAME = "PharosWavRecorder"
    }
}
