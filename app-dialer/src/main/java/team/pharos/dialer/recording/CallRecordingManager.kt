package team.pharos.dialer.recording

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import team.pharos.dialer.data.PharosDialerDatabase

class CallRecordingManager(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val recorder = StandardCallRecorder(appContext)
    private val encryptedStore = EncryptedRecordingStore(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val sessionLock = Any()
    private var activeSession: ActiveSession? = null
    private var isSealing: Boolean = false
    private var timerJob: Job? = null
    private var autoRecordJob: Job? = null

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<RecordingConfig> = _config.asStateFlow()

    private val _recordingState = MutableStateFlow(RecordingState())
    val recordingState: StateFlow<RecordingState> = _recordingState.asStateFlow()

    fun updateConfig(next: RecordingConfig) {
        val sanitized = next.copy(retentionDays = next.retentionDays.coerceAtLeast(0))
        persistConfig(sanitized)
        _config.value = sanitized
    }

    fun startRecording(
        callId: String,
        phoneNumber: String,
        contactName: String,
        direction: String
    ) {
        val capabilities = PrivilegedTierDetector.detect(appContext)
        if (!capabilities.tier1NativeAvailable && !capabilities.tier3CaptureAudioOutputGranted) {
            _recordingState.value = RecordingState(
                status = RecordingStatus.ERROR,
                activeCallId = callId,
                errorMessage = "Microphone permission is required to record calls."
            )
            return
        }

        val currentConfig = _config.value
        val effectiveTier = PrivilegedTierDetector.resolveEffectiveTier(
            preferred = currentConfig.preferredTier,
            capabilities = capabilities
        )
        val audioSource = PrivilegedTierDetector.recommendedAudioSource(effectiveTier)
        val format = currentConfig.preferredFormat
        val tempFile = createTempRecordingFile(format) ?: run {
            _recordingState.value = RecordingState(
                status = RecordingStatus.ERROR,
                activeCallId = callId,
                tierUsed = effectiveTier,
                errorMessage = "Unable to allocate temporary recording file."
            )
            return
        }

        val startedAtMillis = System.currentTimeMillis()
        val session = ActiveSession(
            callId = callId,
            phoneNumber = phoneNumber,
            contactName = contactName,
            direction = direction,
            startedAtMillis = startedAtMillis,
            format = format,
            tierUsed = effectiveTier,
            tempFile = tempFile
        )

        val claimed = synchronized(sessionLock) {
            if (activeSession != null || isSealing) {
                false
            } else {
                activeSession = session
                true
            }
        }
        if (!claimed) {
            deleteQuietly(tempFile)
            return
        }

        val startResult = runCatching {
            recorder.start(
                outputFile = tempFile,
                format = format,
                audioSource = audioSource,
                speakerphoneAssist = currentConfig.speakerphoneAssist,
                playComplianceTone = currentConfig.playComplianceTone,
                onLevelUpdate = { level -> updateAudioLevel(callId, level) }
            )
        }.getOrElse { error -> Result.failure(error) }

        if (startResult.isFailure) {
            synchronized(sessionLock) {
                if (activeSession === session) {
                    activeSession = null
                }
            }
            deleteQuietly(tempFile)
            _recordingState.value = RecordingState(
                status = RecordingStatus.ERROR,
                activeCallId = callId,
                tierUsed = effectiveTier,
                errorMessage = startResult.exceptionOrNull()?.message
                    ?: "Failed to start call recording."
            )
            return
        }

        val stillActive = synchronized(sessionLock) { activeSession === session }
        if (!stillActive) {
            runCatching { recorder.cancelAndDelete() }
            deleteQuietly(tempFile)
            return
        }

        _recordingState.value = RecordingState(
            status = RecordingStatus.RECORDING,
            activeCallId = callId,
            startedAtMillis = startedAtMillis,
            elapsedSeconds = 0L,
            currentLevel = 0f,
            tierUsed = effectiveTier
        )
        startElapsedTimer(callId, startedAtMillis)
    }

    fun maybeAutoRecord(
        callId: String,
        phoneNumber: String,
        contactName: String,
        direction: String,
        isKnownContact: Boolean
    ) {
        val snapshot = _config.value
        if (snapshot.autoRecordMode == AutoRecordMode.OFF) return

        val job = scope.launch(start = CoroutineStart.LAZY) {
            val rules = try {
                PharosDialerDatabase.getInstance(appContext)
                    .dialerDao()
                    .getAllRecordingRules()
                    .map { entity ->
                        SimpleRecordingRule(
                            targetNumber = entity.targetNumber,
                            allow = entity.action.equals(ACTION_ALLOW, ignoreCase = true)
                        )
                    }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                emptyList()
            }

            val shouldRecord = RecordingRuleEvaluator.shouldAutoRecord(
                mode = _config.value.autoRecordMode,
                phoneNumber = phoneNumber,
                isKnownContact = isKnownContact,
                rules = rules
            )
            if (shouldRecord && isActive) {
                startRecording(
                    callId = callId,
                    phoneNumber = phoneNumber,
                    contactName = contactName,
                    direction = direction
                )
            }
        }

        val previousJob = synchronized(sessionLock) {
            if (activeSession != null || isSealing) {
                null
            } else {
                val old = autoRecordJob
                autoRecordJob = job
                old
            }
        }
        val shouldStart = synchronized(sessionLock) { autoRecordJob === job }
        previousJob?.cancel()
        if (shouldStart) {
            job.start()
        } else {
            job.cancel()
        }
    }

    fun stopAndSeal(callId: String? = null) {
        val (session, jobToCancel, pendingAutoJob) = synchronized(sessionLock) {
            val autoJob = autoRecordJob
            autoRecordJob = null
            val current = activeSession
            if (current == null || (callId != null && current.callId != callId)) {
                return@synchronized Triple(null, null, autoJob)
            }
            activeSession = null
            isSealing = true
            val existingTimer = timerJob
            timerJob = null
            Triple(current, existingTimer, autoJob)
        }
        pendingAutoJob?.cancel()
        jobToCancel?.cancel()
        if (session == null) return

        _recordingState.update { previous ->
            previous.copy(
                status = RecordingStatus.SEALING,
                activeCallId = session.callId,
                currentLevel = 0f,
                tierUsed = session.tierUsed,
                errorMessage = null
            )
        }

        scope.launch {
            var completedTempFile: File? = null
            var failureMessage: String? = null
            try {
                val completed = runCatching { recorder.stop() }.getOrNull()
                completedTempFile = completed?.tempFile
                val targetFile = completed?.tempFile ?: session.tempFile
                if (completed != null && targetFile.exists() && targetFile.length() > 0L) {
                    val elapsedFallbackMs = (System.currentTimeMillis() - session.startedAtMillis)
                        .coerceAtLeast(0L)
                    val durationMs = if (completed.durationMs > 0L) {
                        completed.durationMs
                    } else {
                        elapsedFallbackMs
                    }
                    val sealResult = encryptedStore.sealAndSave(
                        tempFile = targetFile,
                        phoneNumber = session.phoneNumber,
                        contactName = session.contactName,
                        direction = session.direction,
                        startedAtMillis = session.startedAtMillis,
                        durationMs = durationMs,
                        format = completed.format,
                        tierUsed = session.tierUsed,
                        waveformPeaks = completed.waveformPeaks
                    )
                    if (sealResult.isFailure) {
                        failureMessage = sealResult.exceptionOrNull()?.message
                            ?: "Failed to encrypt and save recording."
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (error: Exception) {
                failureMessage = error.message ?: "Failed to finalize recording."
            } finally {
                deleteQuietly(completedTempFile)
                if (completedTempFile == null || completedTempFile != session.tempFile) {
                    deleteQuietly(session.tempFile)
                }
                synchronized(sessionLock) {
                    isSealing = false
                }
                _recordingState.value = RecordingState(
                    status = RecordingStatus.IDLE,
                    errorMessage = failureMessage
                )
            }
        }
    }

    fun cancel() {
        val (session, jobToCancel, pendingAutoJob, sealingNow) = synchronized(sessionLock) {
            val autoJob = autoRecordJob
            autoRecordJob = null
            val existingTimer = timerJob
            timerJob = null
            val current = activeSession
            activeSession = null
            Quad(current, existingTimer, autoJob, isSealing)
        }
        pendingAutoJob?.cancel()
        jobToCancel?.cancel()

        if (!sealingNow) {
            runCatching { recorder.cancelAndDelete() }
            deleteQuietly(session?.tempFile)
            _recordingState.value = RecordingState(status = RecordingStatus.IDLE)
        }
    }

    fun toggleRecording(
        callId: String,
        phoneNumber: String,
        contactName: String,
        direction: String
    ) {
        val (hasActive, sealingNow) = synchronized(sessionLock) {
            (activeSession != null) to isSealing
        }
        when {
            sealingNow -> return
            hasActive -> stopAndSeal(callId)
            else -> startRecording(
                callId = callId,
                phoneNumber = phoneNumber,
                contactName = contactName,
                direction = direction
            )
        }
    }

    private fun startElapsedTimer(callId: String, startedAtMillis: Long) {
        val job = scope.launch {
            while (isActive) {
                delay(TIMER_TICK_MS)
                val shouldContinue = synchronized(sessionLock) {
                    activeSession?.callId == callId
                }
                if (!shouldContinue) break
                val elapsedSec = ((System.currentTimeMillis() - startedAtMillis) / 1_000L)
                    .coerceAtLeast(0L)
                _recordingState.update { current ->
                    if (current.status == RecordingStatus.RECORDING &&
                        current.activeCallId == callId
                    ) {
                        current.copy(elapsedSeconds = elapsedSec)
                    } else {
                        current
                    }
                }
            }
        }

        val previous = synchronized(sessionLock) {
            if (activeSession?.callId == callId) {
                val old = timerJob
                timerJob = job
                old
            } else {
                job
            }
        }
        previous?.cancel()
    }

    private fun updateAudioLevel(callId: String, level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        _recordingState.update { current ->
            if (current.status == RecordingStatus.RECORDING && current.activeCallId == callId) {
                current.copy(currentLevel = clamped)
            } else {
                current
            }
        }
    }

    private fun createTempRecordingFile(format: RecordingFormat): File? =
        runCatching {
            val dir = File(appContext.cacheDir, TEMP_DIR_NAME)
            if (!dir.exists() && !dir.mkdirs()) {
                return@runCatching null
            }
            File(dir, "rec_${UUID.randomUUID()}.${format.extension}")
        }.getOrNull()

    private fun deleteQuietly(file: File?) {
        if (file == null) return
        runCatching {
            if (file.exists()) {
                file.delete()
            }
        }
    }

    private fun loadConfig(): RecordingConfig {
        val defaults = RecordingConfig()
        val mode = parseEnum(prefs.getString(KEY_AUTO_RECORD_MODE, null), defaults.autoRecordMode)
        val format = parseEnum(prefs.getString(KEY_PREFERRED_FORMAT, null), defaults.preferredFormat)
        val tier = parseEnum(prefs.getString(KEY_PREFERRED_TIER, null), defaults.preferredTier)
        val speakerphone = prefs.getBoolean(KEY_SPEAKERPHONE_ASSIST, defaults.speakerphoneAssist)
        val complianceTone = prefs.getBoolean(KEY_COMPLIANCE_TONE, defaults.playComplianceTone)
        val retentionDays = prefs.getInt(KEY_RETENTION_DAYS, defaults.retentionDays).coerceAtLeast(0)
        return RecordingConfig(
            autoRecordMode = mode,
            preferredFormat = format,
            preferredTier = tier,
            speakerphoneAssist = speakerphone,
            playComplianceTone = complianceTone,
            retentionDays = retentionDays
        )
    }

    private fun persistConfig(config: RecordingConfig) {
        prefs.edit()
            .putString(KEY_AUTO_RECORD_MODE, config.autoRecordMode.name)
            .putString(KEY_PREFERRED_FORMAT, config.preferredFormat.name)
            .putString(KEY_PREFERRED_TIER, config.preferredTier.name)
            .putBoolean(KEY_SPEAKERPHONE_ASSIST, config.speakerphoneAssist)
            .putBoolean(KEY_COMPLIANCE_TONE, config.playComplianceTone)
            .putInt(KEY_RETENTION_DAYS, config.retentionDays)
            .apply()
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private data class ActiveSession(
        val callId: String,
        val phoneNumber: String,
        val contactName: String,
        val direction: String,
        val startedAtMillis: Long,
        val format: RecordingFormat,
        val tierUsed: RecordingTier,
        val tempFile: File
    )

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    companion object {
        const val PREFS_NAME = "pharos_dialer_prefs"
        private const val TEMP_DIR_NAME = "rec_tmp"
        private const val ACTION_ALLOW = "ALLOW"
        private const val TIMER_TICK_MS = 1_000L

        private const val KEY_AUTO_RECORD_MODE = "rec_auto_mode"
        private const val KEY_PREFERRED_FORMAT = "rec_preferred_format"
        private const val KEY_PREFERRED_TIER = "rec_preferred_tier"
        private const val KEY_SPEAKERPHONE_ASSIST = "rec_speakerphone_assist"
        private const val KEY_COMPLIANCE_TONE = "rec_compliance_tone"
        private const val KEY_RETENTION_DAYS = "rec_retention_days"

        @Volatile
        private var instance: CallRecordingManager? = null

        fun getInstance(context: Context): CallRecordingManager =
            instance ?: synchronized(this) {
                instance ?: CallRecordingManager(context.applicationContext).also { created ->
                    instance = created
                }
            }
    }
}
