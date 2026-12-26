package team.pharos.dialer.recording

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodecList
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
import team.pharos.dialer.telecom.AudioRoute
import team.pharos.dialer.telecom.CallController

/**
 * Native call recorder using a prioritized source, codec/container, and sample-rate
 * fallback chain (`VOICE_RECOGNITION` → `VOICE_COMMUNICATION` → `MIC` → `DEFAULT`,
 * `OPUS` → `M4A` → `WAV`, and `48000` → `44100` → `16000` → `8000`).
 *
 * Callers must invoke [start] from a background dispatcher such as `Dispatchers.IO`.
 */
class StandardCallRecorder(private val context: Context) {

    data class ActiveRecordingMetadata(
        val outputFile: File,
        val format: RecordingFormat,
        val audioSource: Int,
        val sampleRateHz: Int
    )

    data class CompletedTempRecording(
        val tempFile: File,
        val format: RecordingFormat,
        val durationMs: Long,
        val waveformPeaks: List<Float>,
        val tierUsed: RecordingTier,
        val audioSource: Int = RecordingFallbackPolicy.AUDIO_SOURCE_DEFAULT,
        val sampleRateHz: Int = DEFAULT_FALLBACK_SAMPLE_RATE_HZ,
        val silenceWarningTriggered: Boolean = false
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
        val audioSource: Int,
        val sampleRateHz: Int,
        val startedAtElapsedMs: Long,
        val savedAudioRoute: SavedAudioRouteState?,
        val mediaRecorder: MediaRecorder?,
        val audioRecord: AudioRecord?,
        val workerThread: Thread?,
        val runningFlag: AtomicBoolean,
        val silenceWarningTriggered: AtomicBoolean,
        val samples: MutableList<Float>
    )

    private data class CaptureAttemptResult(
        val outputFile: File,
        val format: RecordingFormat,
        val audioSource: Int,
        val sampleRateHz: Int,
        val mediaRecorder: MediaRecorder?,
        val audioRecord: AudioRecord?,
        val workerThread: Thread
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
        onLevelUpdate: (Float) -> Unit,
        onSilenceWarning: (Boolean) -> Unit = {}
    ): Result<ActiveRecordingMetadata> {
        if (!hasRecordAudioPermission()) {
            return Result.failure(SecurityException("RECORD_AUDIO permission is required"))
        }

        synchronized(stateLock) {
            if (activeSession != null) {
                return Result.failure(IllegalStateException("Recording is already in progress"))
            }
        }

        val formatChain = RecordingFallbackPolicy.buildFormatFallbackChain(
            preferred = format,
            sdkInt = Build.VERSION.SDK_INT,
            opusSupported = isOpusEncoderAvailable()
        )
        val sourceChain = RecordingFallbackPolicy.buildAudioSourceFallbackChain(
            preferredSource = audioSource,
            isPrivilegedVoiceCall = audioSource == MediaRecorder.AudioSource.VOICE_CALL
        )
        val supportedRates = RecordingFallbackPolicy.selectSupportedSampleRates(
            candidates = RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY
        ) { candidateRate ->
            AudioRecord.getMinBufferSize(
                candidateRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        }

        var savedAudioRoute: SavedAudioRouteState? = null
        var attemptResult: CaptureAttemptResult? = null
        val runningFlag = AtomicBoolean(false)
        val silenceWarningTriggered = AtomicBoolean(false)
        val samples = ArrayList<Float>()

        return runCatching {
            prepareParentDirectory(outputFile)

            if (speakerphoneAssist) {
                savedAudioRoute = enableSpeakerphoneAssist()
            }

            if (playComplianceTone) {
                playStartComplianceToneAsync()
            }

            val startedAtElapsedMs = SystemClock.elapsedRealtime()
            attemptResult = startWithFallbackChain(
                baseOutputFile = outputFile,
                formatChain = formatChain,
                sourceChain = sourceChain,
                supportedRates = supportedRates,
                runningFlag = runningFlag,
                silenceWarningTriggered = silenceWarningTriggered,
                samples = samples,
                onLevelUpdate = onLevelUpdate,
                onSilenceWarning = onSilenceWarning
            )
            val chosen = attemptResult ?: error("Unable to initialize any audio capture configuration")

            val session = ActiveSession(
                outputFile = chosen.outputFile,
                format = chosen.format,
                audioSource = chosen.audioSource,
                sampleRateHz = chosen.sampleRateHz,
                startedAtElapsedMs = startedAtElapsedMs,
                savedAudioRoute = savedAudioRoute,
                mediaRecorder = chosen.mediaRecorder,
                audioRecord = chosen.audioRecord,
                workerThread = chosen.workerThread,
                runningFlag = runningFlag,
                silenceWarningTriggered = silenceWarningTriggered,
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

            ActiveRecordingMetadata(
                outputFile = chosen.outputFile,
                format = chosen.format,
                audioSource = chosen.audioSource,
                sampleRateHz = chosen.sampleRateHz
            )
        }.onFailure {
            runningFlag.set(false)
            val failed = attemptResult
            failed?.workerThread?.interrupt()
            stopAudioRecord(failed?.audioRecord)
            joinQuietly(failed?.workerThread)
            releaseAudioRecord(failed?.audioRecord)
            releaseMediaRecorder(failed?.mediaRecorder)
            restoreAudioRoute(savedAudioRoute)
            if (failed != null) {
                secureOverwriteAndDelete(failed.outputFile)
            }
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
            finalizeWavHeader(session.outputFile, session.sampleRateHz)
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
            tierUsed = RecordingTier.TIER_1_NATIVE,
            audioSource = session.audioSource,
            sampleRateHz = session.sampleRateHz,
            silenceWarningTriggered = session.silenceWarningTriggered.get()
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

    /**
     * Overwrites [file] with zeroes, fsyncs, and removes it from disk.
     */
    fun secureWipeAndDelete(file: File) {
        secureOverwriteAndDelete(file)
    }

    private fun startWithFallbackChain(
        baseOutputFile: File,
        formatChain: List<RecordingFormat>,
        sourceChain: List<Int>,
        supportedRates: List<Int>,
        runningFlag: AtomicBoolean,
        silenceWarningTriggered: AtomicBoolean,
        samples: MutableList<Float>,
        onLevelUpdate: (Float) -> Unit,
        onSilenceWarning: (Boolean) -> Unit
    ): CaptureAttemptResult {
        var lastError: Throwable? = null
        val mediaRecorderRates = supportedRates.ifEmpty { RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY }

        for (candidateFormat in formatChain) {
            val candidateFile = fileForFormat(baseOutputFile, candidateFormat)
            val candidateRates = if (candidateFormat == RecordingFormat.WAV) {
                supportedRates
            } else {
                mediaRecorderRates
            }
            if (candidateRates.isEmpty()) {
                lastError = IllegalStateException("No supported sample rate found for $candidateFormat")
                continue
            }

            for (candidateSource in sourceChain) {
                for (candidateRate in candidateRates) {
                    val attempt = runCatching {
                        if (candidateFormat == RecordingFormat.WAV) {
                            val recorder = createAndStartAudioRecord(
                                audioSource = candidateSource,
                                sampleRateHz = candidateRate,
                                outputFile = candidateFile
                            )
                            runningFlag.set(true)
                            val worker = startWavCaptureThread(
                                audioRecord = recorder,
                                outputFile = candidateFile,
                                sampleRateHz = candidateRate,
                                runningFlag = runningFlag,
                                silenceWarningTriggered = silenceWarningTriggered,
                                samples = samples,
                                onLevelUpdate = onLevelUpdate,
                                onSilenceWarning = onSilenceWarning
                            )
                            CaptureAttemptResult(
                                outputFile = candidateFile,
                                format = candidateFormat,
                                audioSource = candidateSource,
                                sampleRateHz = candidateRate,
                                mediaRecorder = null,
                                audioRecord = recorder,
                                workerThread = worker
                            )
                        } else {
                            val recorder = createAndStartMediaRecorder(
                                audioSource = candidateSource,
                                format = candidateFormat,
                                sampleRateHz = candidateRate,
                                outputFile = candidateFile
                            )
                            runningFlag.set(true)
                            val worker = startAmplitudeSamplerThread(
                                mediaRecorder = recorder,
                                runningFlag = runningFlag,
                                silenceWarningTriggered = silenceWarningTriggered,
                                samples = samples,
                                onLevelUpdate = onLevelUpdate,
                                onSilenceWarning = onSilenceWarning
                            )
                            CaptureAttemptResult(
                                outputFile = candidateFile,
                                format = candidateFormat,
                                audioSource = candidateSource,
                                sampleRateHz = candidateRate,
                                mediaRecorder = recorder,
                                audioRecord = null,
                                workerThread = worker
                            )
                        }
                    }

                    if (attempt.isSuccess) {
                        return attempt.getOrThrow()
                    }
                    lastError = attempt.exceptionOrNull()
                    runningFlag.set(false)
                    secureOverwriteAndDelete(candidateFile)
                }
            }
        }

        throw lastError ?: IllegalStateException("Failed to start call recording with all fallbacks")
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    private fun isOpusEncoderAvailable(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching false
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { type ->
                type.equals(OPUS_MIME_TYPE, ignoreCase = true)
            }
        }
    }.getOrDefault(false)

    private fun fileForFormat(baseFile: File, format: RecordingFormat): File {
        val currentName = baseFile.name
        val dotIndex = currentName.lastIndexOf('.')
        val stem = if (dotIndex > 0) currentName.substring(0, dotIndex) else currentName
        val targetName = "$stem.${format.extension}"
        return if (targetName == currentName) {
            baseFile
        } else {
            File(baseFile.parentFile, targetName)
        }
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
        sampleRateHz: Int,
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
            recorder.setAudioSamplingRate(sampleRateHz)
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
        sampleRateHz: Int,
        outputFile: File
    ): AudioRecord {
        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferSize <= 0) {
            throw IllegalStateException("AudioRecord minimum buffer size unavailable: $minBufferSize")
        }

        val minTargetBytes = (sampleRateHz / 5) * BYTES_PER_SAMPLE
        val targetBufferBytes = maxOf(minBufferSize * 2, minTargetBytes)
        val alignedBufferBytes = if (targetBufferBytes % 2 == 0) {
            targetBufferBytes
        } else {
            targetBufferBytes + 1
        }

        val audioRecord = AudioRecord(
            audioSource,
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            alignedBufferBytes
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { audioRecord.release() }
            throw IllegalStateException("AudioRecord failed to initialize")
        }

        try {
            writePlaceholderWavHeader(outputFile, sampleRateHz)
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
        silenceWarningTriggered: AtomicBoolean,
        samples: MutableList<Float>,
        onLevelUpdate: (Float) -> Unit,
        onSilenceWarning: (Boolean) -> Unit
    ): Thread = Thread(
        {
            var rmsWindow: List<Float> = emptyList()
            var watchdogState = SilenceWatchdogState()
            var lastReportedWarning = false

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

                rmsWindow = RecordingSilenceDetector.pushWindowSample(rmsWindow, normalized)
                val windowRms = RecordingSilenceDetector.computeWindowRms(rmsWindow)
                watchdogState = RecordingSilenceDetector.update(
                    state = watchdogState,
                    level = windowRms,
                    timestampMs = SystemClock.elapsedRealtime()
                )
                if (watchdogState.warningEverTriggered) {
                    silenceWarningTriggered.set(true)
                }
                if (watchdogState.isSilenceWarningActive != lastReportedWarning) {
                    lastReportedWarning = watchdogState.isSilenceWarningActive
                    runCatching { onSilenceWarning(lastReportedWarning) }
                }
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
        sampleRateHz: Int,
        runningFlag: AtomicBoolean,
        silenceWarningTriggered: AtomicBoolean,
        samples: MutableList<Float>,
        onLevelUpdate: (Float) -> Unit,
        onSilenceWarning: (Boolean) -> Unit
    ): Thread = Thread(
        {
            val chunkShorts = (sampleRateHz / WAV_CHUNKS_PER_SECOND).coerceAtLeast(MIN_WAV_CHUNK_SHORTS)
            val shortBuffer = ShortArray(chunkShorts)
            val byteBuffer = ByteArray(chunkShorts * BYTES_PER_SAMPLE)
            var lastLevelEmitMs = 0L
            var consecutiveZeroReads = 0
            var consecutiveReadErrors = 0
            var rmsWindow: List<Float> = emptyList()
            var watchdogState = SilenceWatchdogState()
            var lastReportedWarning = false

            runCatching {
                RandomAccessFile(outputFile, "rw").use { raf ->
                    raf.seek(WAV_HEADER_SIZE.toLong())
                    while (runningFlag.get() && !Thread.currentThread().isInterrupted) {
                        val readCount = audioRecord.read(shortBuffer, 0, shortBuffer.size)
                        if (readCount == 0) {
                            consecutiveZeroReads++
                            if (consecutiveZeroReads >= MAX_CONSECUTIVE_ZERO_READS) break
                            if (!sleepQuietly(ZERO_READ_BACKOFF_MS)) break
                            continue
                        }
                        if (readCount < 0) {
                            if (isFatalAudioReadError(readCount)) break
                            consecutiveReadErrors++
                            if (consecutiveReadErrors >= MAX_CONSECUTIVE_READ_ERRORS) break
                            if (!sleepQuietly(ZERO_READ_BACKOFF_MS)) break
                            continue
                        }
                        consecutiveZeroReads = 0
                        consecutiveReadErrors = 0

                        for (i in 0 until readCount) {
                            val sample = shortBuffer[i].toInt()
                            val byteIndex = i * BYTES_PER_SAMPLE
                            byteBuffer[byteIndex] = (sample and 0xFF).toByte()
                            byteBuffer[byteIndex + 1] = ((sample ushr 8) and 0xFF).toByte()
                        }
                        raf.write(byteBuffer, 0, readCount * BYTES_PER_SAMPLE)

                        val nowMs = SystemClock.elapsedRealtime()
                        if (nowMs - lastLevelEmitMs >= SAMPLER_INTERVAL_MS) {
                            lastLevelEmitMs = nowMs
                            val rms = RecordingSilenceDetector.computePcm16RmsNormalized(shortBuffer, readCount)
                            appendSample(samples, rms)
                            runCatching { onLevelUpdate(rms) }

                            rmsWindow = RecordingSilenceDetector.pushWindowSample(rmsWindow, rms)
                            val windowRms = RecordingSilenceDetector.computeWindowRms(rmsWindow)
                            watchdogState = RecordingSilenceDetector.update(
                                state = watchdogState,
                                level = windowRms,
                                timestampMs = nowMs
                            )
                            if (watchdogState.warningEverTriggered) {
                                silenceWarningTriggered.set(true)
                            }
                            if (watchdogState.isSilenceWarningActive != lastReportedWarning) {
                                lastReportedWarning = watchdogState.isSilenceWarningActive
                                runCatching { onSilenceWarning(lastReportedWarning) }
                            }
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

    private fun isFatalAudioReadError(code: Int): Boolean =
        code == AudioRecord.ERROR_INVALID_OPERATION ||
            code == AudioRecord.ERROR_BAD_VALUE ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && code == AudioRecord.ERROR_DEAD_OBJECT)

    private fun sleepQuietly(durationMs: Long): Boolean = try {
        Thread.sleep(durationMs)
        true
    } catch (_: InterruptedException) {
        false
    }

    private fun appendSample(samples: MutableList<Float>, value: Float) {
        synchronized(samplesLock) {
            if (samples.size < MAX_RAW_SAMPLES) {
                samples.add(value)
            }
        }
    }

    private fun writePlaceholderWavHeader(file: File, sampleRateHz: Int) {
        RandomAccessFile(file, "rw").use { raf ->
            raf.setLength(0L)
            raf.write(buildWavHeader(0L, sampleRateHz))
        }
    }

    private fun finalizeWavHeader(file: File, sampleRateHz: Int) {
        runCatching {
            if (!file.exists()) return
            val dataBytes = (file.length() - WAV_HEADER_SIZE).coerceAtLeast(0L)
            RandomAccessFile(file, "rw").use { raf ->
                if (raf.length() < WAV_HEADER_SIZE) return
                raf.seek(0L)
                raf.write(buildWavHeader(dataBytes, sampleRateHz))
            }
        }
    }

    private fun buildWavHeader(dataBytes: Long, sampleRateHz: Int): ByteArray {
        val clampedDataBytes = dataBytes.coerceIn(0L, MAX_UINT32 - (WAV_HEADER_SIZE - 8L))
        val chunkSize = (36L + clampedDataBytes).toInt()
        val safeRate = sampleRateHz.coerceAtLeast(1)
        val byteRate = safeRate * CHANNEL_COUNT * (WAV_BITS_PER_SAMPLE / 8)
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
                putInt(safeRate)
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

    private fun playStartComplianceToneAsync() {
        Thread(
            {
                var toneGenerator: ToneGenerator? = null
                try {
                    toneGenerator = runCatching {
                        ToneGenerator(AudioManager.STREAM_VOICE_CALL, COMPLIANCE_TONE_VOLUME)
                    }.getOrNull() ?: return@Thread
                    toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, COMPLIANCE_TONE_DURATION_MS)
                    sleepQuietly(COMPLIANCE_TONE_RELEASE_DELAY_MS)
                    runCatching { toneGenerator.stopTone() }
                } catch (_: Throwable) {
                    // Non-fatal: recording proceeds even if compliance tone fails on a device.
                } finally {
                    runCatching { toneGenerator?.release() }
                }
            },
            COMPLIANCE_TONE_THREAD_NAME
        ).apply {
            isDaemon = true
            start()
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
        const val DEFAULT_FALLBACK_SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_COUNT = 1
        const val AAC_BITRATE_BPS = 64_000
        const val OPUS_BITRATE_BPS = 32_000
        const val OPUS_MIME_TYPE = "audio/opus"

        const val WAV_HEADER_SIZE = 44
        const val WAV_BITS_PER_SAMPLE = 16
        const val BYTES_PER_SAMPLE = WAV_BITS_PER_SAMPLE / 8
        const val PCM_SUBCHUNK1_SIZE = 16
        const val PCM_AUDIO_FORMAT: Short = 1
        const val WAV_CHUNKS_PER_SECOND = 20
        const val MIN_WAV_CHUNK_SHORTS = 400
        const val MAX_UINT32 = 0xFFFF_FFFFL

        const val ZERO_READ_BACKOFF_MS = 10L
        const val MAX_CONSECUTIVE_ZERO_READS = 300
        const val MAX_CONSECUTIVE_READ_ERRORS = 5

        const val SAMPLER_INTERVAL_MS = 100L
        const val MAX_AMPLITUDE_FLOAT = 32_767f
        const val MAX_RAW_SAMPLES = 360_000

        const val COMPLIANCE_TONE_DURATION_MS = 160
        const val COMPLIANCE_TONE_RELEASE_DELAY_MS = 180L
        const val COMPLIANCE_TONE_VOLUME = 70

        const val WORKER_JOIN_TIMEOUT_MS = 2_000L
        const val SECURE_WIPE_CHUNK_BYTES = 8 * 1024

        const val SAMPLER_THREAD_NAME = "PharosRecorderSampler"
        const val WAV_THREAD_NAME = "PharosWavRecorder"
        const val COMPLIANCE_TONE_THREAD_NAME = "PharosComplianceTone"
    }
}
