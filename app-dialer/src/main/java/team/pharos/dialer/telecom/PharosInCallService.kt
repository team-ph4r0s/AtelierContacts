package team.pharos.dialer.telecom

import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.InCallService
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.PhoneNormalizer
import team.pharos.dialer.data.DialerRepository
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.RecordingStatus
import team.pharos.dialer.ui.InCallActivity

class PharosInCallService : InCallService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var recordingManager: CallRecordingManager
    private val autoRecordEvaluatedCallIds = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        recordingManager = CallRecordingManager.getInstance(this)
        CallController.attachService(this)
        serviceScope.launch {
            CallController.callState.collect { state ->
                if (state.calls.isEmpty()) {
                    autoRecordEvaluatedCallIds.clear()
                    recordingManager.stopAndSeal()
                    CallNotificationManager.cancelAll(this@PharosInCallService)
                } else {
                    val recState = recordingManager.recordingState.value
                    val recordedCallId = recState.activeCallId
                        ?.takeIf { recState.status == RecordingStatus.RECORDING }
                    if (recordedCallId != null) {
                        val recordedCall = state.calls.firstOrNull { it.callId == recordedCallId }
                        if (recordedCall == null || recordedCall.status == CallStatus.DISCONNECTED) {
                            recordingManager.stopAndSeal(recordedCallId)
                        }
                    }
                    CallNotificationManager.updateForState(
                        context = this@PharosInCallService,
                        state = state,
                        fullScreenActivity = InCallActivity::class.java
                    )
                    maybeEvaluateAutoRecord(state.primaryCall)
                }
            }
        }
    }

    override fun onDestroy() {
        autoRecordEvaluatedCallIds.clear()
        recordingManager.stopAndSeal()
        serviceScope.cancel()
        CallNotificationManager.cancelAll(this)
        CallController.detachService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallController.onCallAdded(call)
        val launchIntent = Intent(this, InCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { startActivity(launchIntent) }
    }

    override fun onCallRemoved(call: Call) {
        val beforeCallIds = CallController.callState.value.calls.mapTo(HashSet()) { it.callId }
        CallController.onCallRemoved(call)
        val afterState = CallController.callState.value
        val afterCallIds = afterState.calls.mapTo(HashSet()) { it.callId }
        val removedCallIds = beforeCallIds - afterCallIds
        autoRecordEvaluatedCallIds.removeAll(removedCallIds)

        val recState = recordingManager.recordingState.value
        val activeRecordingCallId = recState.activeCallId
            ?.takeIf { recState.status == RecordingStatus.RECORDING }
        val recordedCall = activeRecordingCallId?.let { id ->
            afterState.calls.firstOrNull { it.callId == id }
        }
        val shouldStopRecording = when {
            afterState.calls.isEmpty() -> true
            activeRecordingCallId != null ->
                activeRecordingCallId in removedCallIds ||
                    recordedCall == null ||
                    recordedCall.status == CallStatus.DISCONNECTED ||
                    recordedCall.status == CallStatus.DISCONNECTING
            else -> afterState.calls.none {
                it.status != CallStatus.DISCONNECTED && it.status != CallStatus.DISCONNECTING
            }
        }
        if (shouldStopRecording) {
            if (activeRecordingCallId != null) {
                recordingManager.stopAndSeal(activeRecordingCallId)
            } else {
                recordingManager.stopAndSeal()
            }
        }
        super.onCallRemoved(call)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        CallController.onCallAudioStateChanged(audioState)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onCallEndpointChanged(callEndpoint: CallEndpoint) {
        super.onCallEndpointChanged(callEndpoint)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            CallController.onCallEndpointChanged(callEndpoint)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onAvailableCallEndpointsChanged(availableEndpoints: MutableList<CallEndpoint>) {
        super.onAvailableCallEndpointsChanged(availableEndpoints)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            CallController.onAvailableCallEndpointsChanged(availableEndpoints)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onMuteStateChanged(isMuted: Boolean) {
        super.onMuteStateChanged(isMuted)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            CallController.onMuteStateChanged(isMuted)
        }
    }

    private fun maybeEvaluateAutoRecord(primary: ActiveCallUi?) {
        if (primary == null || primary.status != CallStatus.ACTIVE) return
        if (!autoRecordEvaluatedCallIds.add(primary.callId)) return

        val quickKnownContact = primary.displayName.isNotBlank() && primary.displayName != primary.number
        val direction = if (primary.isIncoming) DIRECTION_INCOMING else DIRECTION_OUTGOING
        val needsDirectoryLookup =
            recordingManager.config.value.autoRecordMode == AutoRecordMode.UNKNOWN_ONLY && !quickKnownContact

        if (needsDirectoryLookup) {
            serviceScope.launch {
                val isKnownContact = resolveIsKnownContact(primary)
                val stillActive = CallController.callState.value.calls.any {
                    it.callId == primary.callId && it.status == CallStatus.ACTIVE
                }
                if (stillActive) {
                    recordingManager.maybeAutoRecord(
                        callId = primary.callId,
                        phoneNumber = primary.number,
                        contactName = primary.displayName,
                        direction = direction,
                        isKnownContact = isKnownContact
                    )
                }
            }
        } else {
            recordingManager.maybeAutoRecord(
                callId = primary.callId,
                phoneNumber = primary.number,
                contactName = primary.displayName,
                direction = direction,
                isKnownContact = quickKnownContact
            )
        }
    }

    private suspend fun resolveIsKnownContact(call: ActiveCallUi): Boolean {
        val normalizedTarget = PhoneNormalizer.normalize(call.number)
        val suffixTarget = PhoneNormalizer.suffix10(call.number)
        if (normalizedTarget.isNullOrEmpty() && suffixTarget.isNullOrEmpty()) return false

        return withContext(Dispatchers.IO) {
            val contacts = DialerRepository(contentResolver).loadContactsForDialer()
            contacts.any { contact ->
                contact.phones.any { phone ->
                    (!normalizedTarget.isNullOrEmpty() && PhoneNormalizer.normalize(phone) == normalizedTarget) ||
                        (!suffixTarget.isNullOrEmpty() && PhoneNormalizer.suffix10(phone) == suffixTarget)
                }
            }
        }
    }

    private companion object {
        const val DIRECTION_INCOMING = "INCOMING"
        const val DIRECTION_OUTGOING = "OUTGOING"
    }
}
