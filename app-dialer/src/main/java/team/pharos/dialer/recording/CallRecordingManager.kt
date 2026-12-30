package team.pharos.dialer.recording

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.util.Locale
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
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.KeystoreKeyInvalidatedException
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
    private var startJob: Job? = null
    private var timerJob: Job? = null
    private var autoRecordJob: Job? = null

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<RecordingConfig> = _config.asStateFlow()

    private val _recordingState = MutableStateFlow(RecordingState())
    val recordingState: StateFlow<RecordingState> = _recordingState.asStateFlow()

    init {
        scope.launch {
            sweepOrphanedTempFiles()
        }
    }

    fun updateConfig(next: RecordingConfig) {
        val sanitized = enforceLegalConsent(next.copy(retentionDays = next.retentionDays.coerceAtLeast(0)))
        persistConfig(sanitized)
        _config.value = sanitized
    }

    fun startRecording(
        callId: String,
        phoneNumber: String,
        contactName: String,
        direction: String
    ) {
        val currentConfig = _config.value
        if (!canStartRecording(currentConfig)) {
            _recordingState.value = RecordingState(
                status = RecordingStatus.ERROR,
                activeCallId = callId,
                errorMessage = localizedLegalConsentRequired()
            )
            return
        }

        val capabilities = PrivilegedTierDetector.detect(appContext)
        if (!capabilities.tier1NativeAvailable && !capabilities.tier3CaptureAudioOutputGranted) {
            _recordingState.value = RecordingState(
                status = RecordingStatus.ERROR,
                activeCallId = callId,
                errorMessage = localizedMicPermissionRequired()
            )
            return
        }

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
                errorMessage = localized(
                    "Не удалось создать временный файл для записи.",
                    "Unable to create a temporary recording file."
                )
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

        val callLabel = contactName.trim().ifEmpty { phoneNumber.trim() }.ifEmpty { null }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val currentJob = coroutineContext[Job]
            if (!isSessionStillOwned(session)) {
                recorder.secureWipeAndDelete(tempFile)
                clearStartJobIfCurrent(currentJob)
                stopFgsIfIdle()
                return@launch
            }

            val outcome = executeStartWithStandardFallback(
                session = session,
                requestedTier = effectiveTier,
                initialAudioSource = audioSource,
                standardAvailable = capabilities.tier1NativeAvailable,
                config = currentConfig,
                currentJob = currentJob
            ) ?: return@launch

            val metadata = outcome.metadata
            val actualTier = outcome.actualTier
            val shouldAbort = synchronized(sessionLock) {
                if (startJob === currentJob) startJob = null
                if (activeSession === session) {
                    activeSession = session.copy(
                        format = metadata.format,
                        tierUsed = actualTier,
                        tempFile = metadata.outputFile
                    )
                    false
                } else {
                    true
                }
            }
            if (shouldAbort) {
                try {
                    runCatchingCancellable { recorder.cancelAndDelete() }
                } finally {
                    recorder.secureWipeAndDelete(metadata.outputFile)
                    if (metadata.outputFile != tempFile) {
                        recorder.secureWipeAndDelete(tempFile)
                    }
                    stopFgsIfIdle()
                }
                return@launch
            }

            _recordingState.value = RecordingState(
                status = RecordingStatus.RECORDING,
                activeCallId = callId,
                startedAtMillis = startedAtMillis,
                elapsedSeconds = 0L,
                currentLevel = 0f,
                tierUsed = actualTier,
                isSilenceWarning = false,
                warningMessage = null,
                activeFormat = metadata.format,
                activeSampleRateHz = metadata.sampleRateHz,
                activeAudioSource = metadata.audioSource
            )
            startElapsedTimer(callId, startedAtMillis)
        }

        val claimed = synchronized(sessionLock) {
            if (activeSession != null || isSealing) {
                false
            } else {
                activeSession = session
                startJob = job
                true
            }
        }
        if (!claimed) {
            job.cancel()
            deleteQuietly(tempFile)
            return
        }

        val stillOwned = synchronized(sessionLock) { activeSession === session }
        if (!stillOwned) {
            job.cancel()
            deleteQuietly(tempFile)
            return
        }

        // Start microphone FGS best-effort; if blocked by OS, continue recording gracefully.
        CallRecordingForegroundService.startRecording(appContext, callLabel)
        job.start()
    }

    fun maybeAutoRecord(
        callId: String,
        phoneNumber: String,
        contactName: String,
        direction: String,
        isKnownContact: Boolean
    ) {
        val snapshot = _config.value
        if (!snapshot.legalConsentAcknowledged || snapshot.autoRecordMode == AutoRecordMode.OFF) return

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

            val latestConfig = _config.value
            if (!latestConfig.legalConsentAcknowledged || latestConfig.autoRecordMode == AutoRecordMode.OFF) {
                return@launch
            }
            val shouldRecord = RecordingRuleEvaluator.shouldAutoRecord(
                mode = latestConfig.autoRecordMode,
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
        val snapshot = synchronized(sessionLock) {
            val autoJob = autoRecordJob
            autoRecordJob = null
            val current = activeSession
            if (current == null || (callId != null && current.callId != callId)) {
                return@synchronized StopSnapshot(null, null, autoJob, null)
            }
            activeSession = null
            isSealing = true
            val existingTimer = timerJob
            timerJob = null
            val existingStart = startJob
            startJob = null
            StopSnapshot(current, existingTimer, autoJob, existingStart)
        }
        snapshot.pendingAutoJob?.cancel()
        snapshot.timerJob?.cancel()
        val session = snapshot.session ?: return

        CallRecordingForegroundService.updateSealing(appContext)
        _recordingState.update { previous ->
            previous.copy(
                status = RecordingStatus.SEALING,
                activeCallId = session.callId,
                currentLevel = 0f,
                tierUsed = session.tierUsed,
                errorMessage = null,
                isSilenceWarning = false,
                warningMessage = null
            )
        }

        scope.launch {
            var completedTempFile: File? = null
            var failureMessage: String? = null
            try {
                // Ensure any in-flight start() finishes and aborts cleanly before stopping/sealing.
                snapshot.pendingStartJob?.join()

                val stopResult = runCatchingCancellable { recorder.stop() }
                val completed = stopResult.getOrNull()
                completedTempFile = completed?.tempFile
                val targetFile = completed?.tempFile ?: session.tempFile
                if (stopResult.isFailure) {
                    failureMessage = localized(
                        "Не удалось остановить запись и сохранить аудиофайл.",
                        "Failed to stop recording and save audio file."
                    )
                } else if (completed == null && snapshot.pendingStartJob == null) {
                    failureMessage = localized(
                        "Запись не была получена и не сохранена.",
                        "Recording audio was unavailable and could not be saved."
                    )
                } else if (completed != null) {
                    val elapsedFallbackMs = (System.currentTimeMillis() - session.startedAtMillis)
                        .coerceAtLeast(0L)
                    val durationMs = if (completed.durationMs > 0L) {
                        completed.durationMs
                    } else {
                        elapsedFallbackMs
                    }
                    val recordedTier = resolveActualTierAfterStart(
                        requestedTier = session.tierUsed,
                        actualAudioSource = completed.audioSource
                    )
                    when (val validation = RecordingFileValidator.validate(targetFile, completed.format, durationMs)) {
                        is RecordingValidationResult.Invalid -> {
                            failureMessage = localizedValidationError(validation.reason)
                        }
                        is RecordingValidationResult.Valid -> {
                            val sealResult = encryptedStore.sealAndSave(
                                tempFile = targetFile,
                                phoneNumber = session.phoneNumber,
                                contactName = session.contactName,
                                direction = session.direction,
                                startedAtMillis = session.startedAtMillis,
                                durationMs = durationMs,
                                format = completed.format,
                                tierUsed = recordedTier,
                                waveformPeaks = completed.waveformPeaks
                            )
                            if (sealResult.isFailure) {
                                failureMessage = if (sealResult.exceptionOrNull() is KeystoreKeyInvalidatedException) {
                                    localized(
                                        "Ключ шифрования записей стал недоступен. Запись не сохранена.",
                                        "Recording encryption key is unavailable. Recording was not saved."
                                    )
                                } else {
                                    localized(
                                        "Не удалось зашифровать и сохранить запись.",
                                        "Failed to encrypt and save recording."
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                failureMessage = localized(
                    "Не удалось завершить сохранение записи.",
                    "Failed to finalize recording."
                )
            } finally {
                if (completedTempFile != null) {
                    recorder.secureWipeAndDelete(completedTempFile)
                }
                if (completedTempFile == null || completedTempFile != session.tempFile) {
                    recorder.secureWipeAndDelete(session.tempFile)
                }
                synchronized(sessionLock) {
                    isSealing = false
                }
                CallRecordingForegroundService.stop(appContext)
                _recordingState.value = RecordingState(
                    status = RecordingStatus.IDLE,
                    errorMessage = failureMessage
                )
            }
        }
    }

    fun cancel() {
        val snapshot = synchronized(sessionLock) {
            val autoJob = autoRecordJob
            autoRecordJob = null
            val existingTimer = timerJob
            timerJob = null
            val existingStart = startJob
            startJob = null
            val current = activeSession
            activeSession = null
            CancelSnapshot(current, existingTimer, autoJob, existingStart, isSealing)
        }
        snapshot.pendingAutoJob?.cancel()
        snapshot.timerJob?.cancel()

        if (!snapshot.sealingNow) {
            _recordingState.value = RecordingState(status = RecordingStatus.IDLE)
            scope.launch {
                try {
                    snapshot.pendingStartJob?.join()
                    runCatchingCancellable { recorder.cancelAndDelete() }
                } finally {
                    snapshot.session?.tempFile?.let { recorder.secureWipeAndDelete(it) }
                    stopFgsIfIdle()
                }
            }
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

    private fun updateSilenceWarning(callId: String, isSilent: Boolean) {
        val warningText = if (isSilent) localizedSilenceWarningMessage() else null
        var transitioned = false
        _recordingState.update { current ->
            if (current.status == RecordingStatus.RECORDING && current.activeCallId == callId) {
                if (current.isSilenceWarning != isSilent) {
                    transitioned = true
                }
                current.copy(
                    isSilenceWarning = isSilent,
                    warningMessage = warningText
                )
            } else {
                current
            }
        }
        if (transitioned) {
            CallRecordingForegroundService.updateSilenceWarning(appContext, isSilent)
        }
    }

    private fun isSessionStillOwned(session: ActiveSession): Boolean =
        synchronized(sessionLock) { activeSession === session }

    private fun clearStartJobIfCurrent(currentJob: Job?) {
        synchronized(sessionLock) {
            if (startJob === currentJob) startJob = null
        }
    }

    private fun executeStartWithStandardFallback(
        session: ActiveSession,
        requestedTier: RecordingTier,
        initialAudioSource: Int,
        standardAvailable: Boolean,
        config: RecordingConfig,
        currentJob: Job?
    ): StartAttemptOutcome? {
        var attemptedTier = requestedTier
        var startResult = invokeRecorderStart(
            session = session,
            audioSource = initialAudioSource,
            config = config,
            playComplianceTone = config.playComplianceTone,
            currentJob = currentJob
        )

        if (startResult.isFailure &&
            shouldFallbackToStandardRecording(
                attemptedTier = attemptedTier,
                standardAvailable = standardAvailable,
                failure = startResult.exceptionOrNull()
            )
        ) {
            recorder.secureWipeAndDelete(session.tempFile)
            if (!isSessionStillOwned(session)) {
                clearStartJobIfCurrent(currentJob)
                stopFgsIfIdle()
                return null
            }
            attemptedTier = RecordingTier.TIER_1_NATIVE
            startResult = invokeRecorderStart(
                session = session,
                audioSource = PrivilegedTierDetector.recommendedAudioSource(RecordingTier.TIER_1_NATIVE),
                config = config,
                playComplianceTone = false,
                currentJob = currentJob
            )
        }

        if (startResult.isFailure) {
            val shouldReportError = synchronized(sessionLock) {
                val owned = activeSession === session
                if (owned) activeSession = null
                if (startJob === currentJob) startJob = null
                owned && !isSealing
            }
            recorder.secureWipeAndDelete(session.tempFile)
            if (shouldReportError) {
                CallRecordingForegroundService.stop(appContext)
                val failureMessage = if (startResult.exceptionOrNull() is SecurityException) {
                    localizedMicPermissionRequired()
                } else {
                    localized("Не удалось начать запись разговора.", "Failed to start call recording.")
                }
                _recordingState.value = RecordingState(
                    status = RecordingStatus.ERROR,
                    activeCallId = session.callId,
                    tierUsed = attemptedTier,
                    errorMessage = failureMessage
                )
            }
            return null
        }

        val metadata = startResult.getOrThrow()
        return StartAttemptOutcome(
            metadata = metadata,
            actualTier = resolveActualTierAfterStart(attemptedTier, metadata.audioSource)
        )
    }

    private fun invokeRecorderStart(
        session: ActiveSession,
        audioSource: Int,
        config: RecordingConfig,
        playComplianceTone: Boolean,
        currentJob: Job?
    ): Result<StandardCallRecorder.ActiveRecordingMetadata> = try {
        recorder.start(
            outputFile = session.tempFile,
            format = session.format,
            audioSource = audioSource,
            speakerphoneAssist = config.speakerphoneAssist,
            playComplianceTone = playComplianceTone,
            onLevelUpdate = { level -> updateAudioLevel(session.callId, level) },
            onSilenceWarning = { isSilent -> updateSilenceWarning(session.callId, isSilent) }
        )
    } catch (ce: CancellationException) {
        recorder.secureWipeAndDelete(session.tempFile)
        synchronized(sessionLock) {
            if (activeSession === session) activeSession = null
            if (startJob === currentJob) startJob = null
        }
        stopFgsIfIdle()
        throw ce
    } catch (error: Exception) {
        Result.failure(error)
    }

    private fun stopFgsIfIdle() {
        val shouldStop = synchronized(sessionLock) {
            activeSession == null && !isSealing && startJob == null
        }
        if (shouldStop) {
            CallRecordingForegroundService.stop(appContext)
        }
    }

    private fun localizedSilenceWarningMessage(): String = localized(
        "Обнаружена тишина — проверьте микрофон или громкую связь.",
        "Silence detected — audio source may be muted by the device."
    )

    private fun localizedMicPermissionRequired(): String = localized(
        "Для записи разговоров требуется разрешение на микрофон.",
        "Microphone permission is required to record calls."
    )

    private fun localizedLegalConsentRequired(): String = localized(
        "Подтвердите уведомление о законности записи перед началом записи.",
        "Acknowledge the legal recording notice before starting a recording."
    )

    fun cleanupSharedRecordings(maxAgeMs: Long = SHARED_CLEANUP_AGE_MS) {
        scope.launch {
            val sharedDir = File(appContext.cacheDir, EncryptedRecordingStore.SHARED_DIR_NAME)
            sweepDirectoryFiles(
                dir = sharedDir,
                excludedCanonicalPath = null,
                maxAgeMs = maxAgeMs.coerceAtLeast(0L)
            )
        }
    }

    fun scheduleSharedCopyCleanup(file: File, delayMs: Long = SHARED_CLEANUP_AGE_MS) {
        val clampedDelayMs = delayMs.coerceAtLeast(0L)
        scope.launch {
            if (clampedDelayMs > 0L) {
                delay(clampedDelayMs)
            }
            runCatchingCancellable {
                val sharedDir = File(appContext.cacheDir, EncryptedRecordingStore.SHARED_DIR_NAME)
                    .canonicalFile
                val candidate = file.canonicalFile
                if (candidate.parentFile == sharedDir && candidate.isFile) {
                    EncryptedRecordingStore.wipeFileBlocking(candidate)
                }
            }
        }
    }

    private fun sweepOrphanedTempFiles() {
        val activeTempPath = synchronized(sessionLock) {
            activeSession?.tempFile?.let { runCatching { it.canonicalPath }.getOrNull() }
        }
        val recTmpDir = File(appContext.cacheDir, TEMP_DIR_NAME)
        val playbackDir = File(appContext.cacheDir, EncryptedRecordingStore.DEFAULT_PLAYBACK_DIR_NAME)
        val sharedDir = File(appContext.cacheDir, EncryptedRecordingStore.SHARED_DIR_NAME)
        val vaultExportDir = File(appContext.cacheDir, EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME)
        sweepDirectoryFiles(recTmpDir, excludedCanonicalPath = activeTempPath)
        sweepDirectoryFiles(playbackDir, excludedCanonicalPath = null)
        sweepDirectoryFiles(vaultExportDir, excludedCanonicalPath = null)
        sweepDirectoryFiles(
            dir = sharedDir,
            excludedCanonicalPath = null,
            maxAgeMs = SHARED_CLEANUP_AGE_MS
        )
    }

    private fun localizedValidationError(reason: String): String {
        val lower = reason.lowercase(Locale.ROOT)
        return when {
            "too short" in lower -> localized(
                "Запись слишком короткая, чтобы сохранить её.",
                "Recording is too short to save."
            )
            "empty" in lower || "insufficient" in lower || "too small" in lower -> localized(
                "Не удалось записать достаточно звука.",
                "Not enough audio was captured to save the recording."
            )
            "missing" in lower || "unreadable" in lower -> localized(
                "Файл записи недоступен.",
                "Recording file could not be read."
            )
            else -> localized(
                "Файл записи повреждён или записан не полностью.",
                "Recording file appears incomplete or damaged."
            )
        }
    }

    private fun isRussianLocale(): Boolean {
        val locales = appContext.resources.configuration.locales
        val locale = if (locales.isEmpty) Locale.getDefault() else (locales[0] ?: Locale.getDefault())
        return locale.language.equals("ru", ignoreCase = true)
    }

    private fun localized(ru: String, en: String): String =
        if (isRussianLocale()) ru else en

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
        val legalConsentAcknowledged = prefs.getBoolean(
            KEY_LEGAL_CONSENT_ACKNOWLEDGED,
            defaults.legalConsentAcknowledged
        )
        return enforceLegalConsent(
            RecordingConfig(
                autoRecordMode = mode,
                preferredFormat = format,
                preferredTier = tier,
                speakerphoneAssist = speakerphone,
                playComplianceTone = complianceTone,
                retentionDays = retentionDays,
                legalConsentAcknowledged = legalConsentAcknowledged
            )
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
            .putBoolean(KEY_LEGAL_CONSENT_ACKNOWLEDGED, config.legalConsentAcknowledged)
            .apply()
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private data class StartAttemptOutcome(
        val metadata: StandardCallRecorder.ActiveRecordingMetadata,
        val actualTier: RecordingTier
    )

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

    private data class StopSnapshot(
        val session: ActiveSession?,
        val timerJob: Job?,
        val pendingAutoJob: Job?,
        val pendingStartJob: Job?
    )

    private data class CancelSnapshot(
        val session: ActiveSession?,
        val timerJob: Job?,
        val pendingAutoJob: Job?,
        val pendingStartJob: Job?,
        val sealingNow: Boolean
    )

    companion object {
        const val PREFS_NAME = "pharos_dialer_prefs"
        const val SHARED_CLEANUP_AGE_MS = 300_000L
        private const val TEMP_DIR_NAME = "rec_tmp"
        private const val ACTION_ALLOW = "ALLOW"
        private const val TIMER_TICK_MS = 1_000L

        private const val KEY_AUTO_RECORD_MODE = "rec_auto_mode"
        private const val KEY_PREFERRED_FORMAT = "rec_preferred_format"
        private const val KEY_PREFERRED_TIER = "rec_preferred_tier"
        private const val KEY_SPEAKERPHONE_ASSIST = "rec_speakerphone_assist"
        private const val KEY_COMPLIANCE_TONE = "rec_compliance_tone"
        private const val KEY_RETENTION_DAYS = "rec_retention_days"
        private const val KEY_LEGAL_CONSENT_ACKNOWLEDGED = "legal_consent_acknowledged"

        fun canStartRecording(config: RecordingConfig): Boolean =
            config.legalConsentAcknowledged

        fun enforceLegalConsent(config: RecordingConfig): RecordingConfig =
            if (!config.legalConsentAcknowledged && config.autoRecordMode != AutoRecordMode.OFF) {
                config.copy(autoRecordMode = AutoRecordMode.OFF)
            } else {
                config
            }

        internal fun resolveActualTierAfterStart(
            requestedTier: RecordingTier,
            actualAudioSource: Int,
            shizukuBridgeBundled: Boolean = PrivilegedTierDetector.SHIZUKU_BRIDGE_BUNDLED
        ): RecordingTier = when (requestedTier) {
            RecordingTier.TIER_3_ROOT_VOICE_CALL -> {
                if (actualAudioSource == RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_CALL) {
                    RecordingTier.TIER_3_ROOT_VOICE_CALL
                } else {
                    RecordingTier.TIER_1_NATIVE
                }
            }
            RecordingTier.TIER_2_SHIZUKU -> {
                if (shizukuBridgeBundled) RecordingTier.TIER_2_SHIZUKU else RecordingTier.TIER_1_NATIVE
            }
            RecordingTier.TIER_1_NATIVE -> RecordingTier.TIER_1_NATIVE
        }

        internal fun shouldFallbackToStandardRecording(
            attemptedTier: RecordingTier,
            standardAvailable: Boolean,
            failure: Throwable?
        ): Boolean =
            attemptedTier != RecordingTier.TIER_1_NATIVE &&
                standardAvailable &&
                failure !is CancellationException &&
                failure !is SecurityException

        internal fun sweepDirectoryFiles(
            dir: File,
            excludedCanonicalPath: String?,
            maxAgeMs: Long = 0L,
            nowMillis: Long = System.currentTimeMillis()
        ) {
            if (!dir.exists() || !dir.isDirectory || EncryptedRecordingStore.isSymbolicLinkSafe(dir)) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (EncryptedRecordingStore.isSymbolicLinkSafe(child)) {
                    EncryptedRecordingStore.wipeFileBlocking(child)
                    continue
                }
                if (!child.isFile) continue
                val childCanonical = runCatching { child.canonicalPath }.getOrNull()
                if (excludedCanonicalPath != null && childCanonical == excludedCanonicalPath) continue
                if (maxAgeMs > 0L) {
                    val lastModified = child.lastModified()
                    if (lastModified > 0L && nowMillis - lastModified < maxAgeMs) continue
                }
                EncryptedRecordingStore.wipeFileBlocking(child)
            }
        }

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
