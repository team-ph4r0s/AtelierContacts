package team.pharos.dialer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import team.pharos.design.PharosAppAccent
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.PharosTheme
import team.pharos.dialer.R
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.RecordingStatus
import team.pharos.dialer.telecom.ActiveCallUi
import team.pharos.dialer.telecom.AudioRoute
import team.pharos.dialer.telecom.CallController
import team.pharos.dialer.telecom.CallStatus
import team.pharos.dialer.telecom.CallUiState

private const val DISCONNECT_FINISH_DELAY_MS = 1_200L
private const val DTMF_TONE_DURATION_MS = 120L
private const val PROXIMITY_WAKE_LOCK_TIMEOUT_MS = 4L * 60L * 60L * 1_000L
private const val PROXIMITY_WAKE_LOCK_TAG = "PharosDialer:InCallProximity"

class InCallActivity : ComponentActivity() {
    private var proximityWakeLock: PowerManager.WakeLock? = null
    private var hasObservedCall = false
    private var isActivityResumed = false
    private var finishJob: Job? = null
    private var stopDtmfJob: Job? = null
    private var pendingRecordCall: ActiveCallUi? = null
    private var pendingLegalConsentCall by mutableStateOf<ActiveCallUi?>(null)
    private var recordingPermissionError by mutableStateOf<String?>(null)

    private val recordAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        val requestedCall = pendingRecordCall
        pendingRecordCall = null
        if (isGranted) {
            recordingPermissionError = null
            val targetCall = requestedCall?.let { pending ->
                CallController.callState.value.calls.firstOrNull { it.callId == pending.callId }
                    ?: pending
            } ?: CallController.callState.value.primaryCall
            if (targetCall != null && targetCall.status == CallStatus.ACTIVE) {
                val recordingManager = CallRecordingManager.getInstance(applicationContext)
                if (!recordingManager.config.value.legalConsentAcknowledged) {
                    pendingLegalConsentCall = targetCall
                } else {
                    startRecordingForCall(targetCall)
                }
            }
        } else {
            recordingPermissionError = if (
                shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            ) {
                getString(R.string.in_call_mic_permission_denied)
            } else {
                getString(R.string.in_call_mic_permission_settings)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenWindow()
        enableEdgeToEdge()
        initProximityWakeLock()

        val initialState = CallController.callState.value
        if (initialState.calls.isEmpty()) {
            finish()
            return
        }
        hasObservedCall = true
        applyWindowKeepScreenOn(initialState)

        observeCallLifecycle()

        setContent {
            val prefs = remember { PharosDesignPreferences(this) }
            val themeMode = remember(prefs) { prefs.themeMode }
            val hapticsEnabled = remember(prefs) { prefs.hapticsEnabled }
            val callState by CallController.callState.collectAsStateWithLifecycle()
            val recordingManager = remember { CallRecordingManager.getInstance(applicationContext) }
            val recState by recordingManager.recordingState.collectAsStateWithLifecycle()
            val recordingErrorMessage = recordingPermissionError
                ?: recState.errorMessage?.takeIf { it.isNotBlank() }

            PharosTheme(
                accent = PharosAppAccent.EMERALD,
                mode = themeMode,
                dynamicColor = false,
                hapticsEnabled = hapticsEnabled
            ) {
                PharosPrivacyShield(enabled = true)
                InCallScreen(
                    state = callState,
                    isRecording = recState.status == RecordingStatus.RECORDING,
                    recordingElapsedSeconds = recState.elapsedSeconds,
                    recordingLevel = recState.currentLevel,
                    onAnswer = { callId -> CallController.answer(callId) },
                    onReject = { callId -> CallController.reject(callId) },
                    onDisconnect = { callId -> CallController.disconnect(callId) },
                    onToggleMute = { CallController.setMuted(!callState.isMuted) },
                    onToggleHold = { callId, hold -> CallController.setHold(callId, hold) },
                    onSelectAudioRoute = { route -> CallController.setAudioRoute(route) },
                    onPlayDtmf = { callId, digit -> playShortDtmf(callId, digit) },
                    onSwapCalls = { CallController.swapCalls() },
                    onMergeConference = { CallController.mergeConference() },
                    onToggleRecording = {
                        callState.primaryCall?.let(::handleRecordToggle)
                    },
                    recordingErrorMessage = recordingErrorMessage,
                    onDismissRecordingError = { recordingPermissionError = null },
                    onAnswerWaiting = { callId -> CallController.answerWaitingCall(callId) },
                    onDeclineWaiting = { callId -> CallController.declineWaitingCall(callId) }
                )

                val consentCall = pendingLegalConsentCall
                if (consentCall != null) {
                    RecordingLegalWarningDialog(
                        requireConsent = true,
                        onConfirm = {
                            pendingLegalConsentCall = null
                            val currentConfig = recordingManager.config.value
                            recordingManager.updateConfig(
                                currentConfig.copy(legalConsentAcknowledged = true)
                            )
                            val liveCall = CallController.callState.value.calls
                                .firstOrNull { it.callId == consentCall.callId }
                            if (liveCall != null && liveCall.status == CallStatus.ACTIVE) {
                                proceedWithRecordToggle(liveCall)
                            }
                        },
                        onDismiss = {
                            pendingLegalConsentCall = null
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        val currentState = CallController.callState.value
        applyWindowKeepScreenOn(currentState)
        updateProximityWakeLock(currentState)
    }

    override fun onPause() {
        isActivityResumed = false
        releaseProximityWakeLock(waitForNoProximity = false)
        super.onPause()
    }

    override fun onDestroy() {
        pendingRecordCall = null
        pendingLegalConsentCall = null
        finishJob?.cancel()
        stopDtmfJob?.cancel()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        releaseProximityWakeLock(waitForNoProximity = false)
        super.onDestroy()
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun initProximityWakeLock() {
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        val supported = runCatching {
            powerManager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)
        }.getOrDefault(false)
        if (!supported) return

        proximityWakeLock = runCatching {
            powerManager.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                PROXIMITY_WAKE_LOCK_TAG
            ).apply {
                setReferenceCounted(false)
            }
        }.getOrNull()
    }

    private fun observeCallLifecycle() {
        lifecycleScope.launch {
            CallController.callState.collectLatest { state ->
                if (state.calls.isNotEmpty()) {
                    hasObservedCall = true
                }
                val consentCall = pendingLegalConsentCall
                if (consentCall != null) {
                    val liveCall = state.calls.firstOrNull { it.callId == consentCall.callId }
                    if (liveCall == null ||
                        liveCall.status == CallStatus.DISCONNECTED ||
                        liveCall.status == CallStatus.DISCONNECTING
                    ) {
                        pendingLegalConsentCall = null
                    }
                }
                applyWindowKeepScreenOn(state)
                updateProximityWakeLock(state)
                handleFinishCondition(state)
            }
        }
    }

    private fun applyWindowKeepScreenOn(state: CallUiState) {
        val shouldKeepOn = state.calls.any { it.status == CallStatus.RINGING } ||
            (state.audioRoute == AudioRoute.SPEAKER && state.calls.isNotEmpty())
        if (shouldKeepOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun updateProximityWakeLock(state: CallUiState) {
        val primaryStatus = state.primaryCall?.status
        val isEarpieceCall = state.audioRoute == AudioRoute.EARPIECE &&
            (primaryStatus == CallStatus.ACTIVE ||
                primaryStatus == CallStatus.DIALING ||
                primaryStatus == CallStatus.CONNECTING)

        if (isActivityResumed && isEarpieceCall) {
            acquireProximityWakeLock()
        } else {
            releaseProximityWakeLock(waitForNoProximity = state.calls.isNotEmpty())
        }
    }

    private fun acquireProximityWakeLock() {
        val wakeLock = proximityWakeLock ?: return
        if (wakeLock.isHeld) return
        runCatching { wakeLock.acquire(PROXIMITY_WAKE_LOCK_TIMEOUT_MS) }
    }

    private fun releaseProximityWakeLock(waitForNoProximity: Boolean) {
        val wakeLock = proximityWakeLock ?: return
        if (!wakeLock.isHeld) return
        runCatching {
            if (waitForNoProximity) {
                wakeLock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
            } else {
                wakeLock.release()
            }
        }
    }

    private fun handleFinishCondition(state: CallUiState) {
        val allEnded = state.calls.isEmpty() ||
            state.calls.all { it.status == CallStatus.DISCONNECTED }

        if (!allEnded) {
            finishJob?.cancel()
            finishJob = null
            return
        }

        if (!hasObservedCall) {
            finish()
            return
        }

        if (finishJob?.isActive == true) return
        finishJob = lifecycleScope.launch {
            delay(DISCONNECT_FINISH_DELAY_MS)
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }
    }

    private fun handleRecordToggle(call: ActiveCallUi) {
        val recordingManager = CallRecordingManager.getInstance(applicationContext)
        val status = recordingManager.recordingState.value.status
        if (status == RecordingStatus.RECORDING || status == RecordingStatus.SEALING) {
            recordingManager.toggleRecording(
                call.callId,
                call.number,
                call.displayName,
                if (call.isIncoming) "INCOMING" else "OUTGOING"
            )
            return
        }

        if (!recordingManager.config.value.legalConsentAcknowledged) {
            pendingLegalConsentCall = call
            return
        }

        proceedWithRecordToggle(call)
    }

    private fun proceedWithRecordToggle(call: ActiveCallUi) {
        val recordingManager = CallRecordingManager.getInstance(applicationContext)
        if (!recordingManager.config.value.legalConsentAcknowledged) {
            pendingLegalConsentCall = call
            return
        }
        recordingPermissionError = null
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMicPermission) {
            recordingManager.toggleRecording(
                call.callId,
                call.number,
                call.displayName,
                if (call.isIncoming) "INCOMING" else "OUTGOING"
            )
        } else {
            pendingRecordCall = call
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startRecordingForCall(call: ActiveCallUi) {
        val recordingManager = CallRecordingManager.getInstance(applicationContext)
        if (!recordingManager.config.value.legalConsentAcknowledged) {
            pendingLegalConsentCall = call
            return
        }
        val status = recordingManager.recordingState.value.status
        if (status == RecordingStatus.RECORDING || status == RecordingStatus.SEALING) {
            return
        }
        recordingManager.startRecording(
            call.callId,
            call.number,
            call.displayName,
            if (call.isIncoming) "INCOMING" else "OUTGOING"
        )
    }

    private fun playShortDtmf(callId: String, digit: Char) {
        stopDtmfJob?.cancel()
        CallController.playDtmf(callId, digit)
        stopDtmfJob = lifecycleScope.launch {
            delay(DTMF_TONE_DURATION_MS)
            CallController.stopDtmf(callId)
        }
    }
}
