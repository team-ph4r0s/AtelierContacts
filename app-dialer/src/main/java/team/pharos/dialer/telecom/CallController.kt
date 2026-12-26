package team.pharos.dialer.telecom

import android.os.Build
import android.os.OutcomeReceiver
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.CallEndpoint
import android.telecom.CallEndpointException
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.annotation.RequiresApi
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object CallController {
    private val lock = Any()
    private val idSequence = AtomicLong(1L)
    private val callsById = LinkedHashMap<String, Call>()
    private val callbacksById = HashMap<String, Call.Callback>()
    private val disconnectingCallIds = HashSet<String>()
    private val endpointsByRoute = HashMap<AudioRoute, Any>()

    @Volatile
    private var serviceRef: WeakReference<InCallService>? = null

    private val _callState = MutableStateFlow(CallUiState())
    val callState: StateFlow<CallUiState> = _callState.asStateFlow()

    fun attachService(service: InCallService) {
        synchronized(lock) {
            serviceRef = WeakReference(service)
        }
    }

    fun detachService(service: InCallService) {
        synchronized(lock) {
            if (serviceRef?.get() === service) {
                serviceRef = null
                endpointsByRoute.clear()
            }
        }
    }

    fun onCallAdded(call: Call) {
        val (callId, callback, isNew) = synchronized(lock) {
            val existing = callsById.entries.firstOrNull { it.value === call }
            if (existing != null) {
                Triple(existing.key, callbacksById[existing.key], false)
            } else {
                val newId = "call-${idSequence.getAndIncrement()}"
                val newCallback = createCallback(newId)
                callsById[newId] = call
                callbacksById[newId] = newCallback
                Triple(newId, newCallback, true)
            }
        }

        if (isNew && callback != null) {
            runCatching { call.registerCallback(callback) }
        }
        publishCallSnapshot(callId, call)
    }

    fun onCallRemoved(call: Call) {
        val (removedId, removedCallback) = synchronized(lock) {
            val entry = callsById.entries.firstOrNull { it.value === call }
                ?: return@synchronized null to null
            callsById.remove(entry.key)
            disconnectingCallIds.remove(entry.key)
            val callback = callbacksById.remove(entry.key)
            entry.key to callback
        }

        if (removedId == null) return
        if (removedCallback != null) {
            runCatching { call.unregisterCallback(removedCallback) }
        }
        _callState.update { current -> CallStateReducer.removeCall(current, removedId) }
    }

    @Suppress("DEPRECATION")
    fun onCallAudioStateChanged(audioState: CallAudioState?) {
        if (audioState == null) return
        val currentRoute = audioState.route.toAudioRoute()
        val available = decodeSupportedRoutes(audioState.supportedRouteMask)
        val muted = audioState.isMuted
        _callState.update { current ->
            CallStateReducer.updateAudio(
                state = current,
                route = currentRoute,
                available = available,
                muted = muted
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun onCallEndpointChanged(endpoint: CallEndpoint) {
        val route = endpoint.endpointType.toAudioRouteOrNull() ?: return
        synchronized(lock) {
            endpointsByRoute[route] = endpoint
        }
        _callState.update { current ->
            val available = current.availableRoutes + route
            CallStateReducer.updateAudio(
                state = current,
                route = route,
                available = available,
                muted = current.isMuted
            )
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun onAvailableCallEndpointsChanged(endpoints: List<CallEndpoint>) {
        val resolved = LinkedHashSet<AudioRoute>()
        synchronized(lock) {
            endpointsByRoute.clear()
            for (endpoint in endpoints) {
                val route = endpoint.endpointType.toAudioRouteOrNull() ?: continue
                endpointsByRoute[route] = endpoint
                resolved.add(route)
            }
        }
        if (resolved.isEmpty()) return
        _callState.update { current ->
            val nextRoute = if (current.audioRoute in resolved) {
                current.audioRoute
            } else {
                resolved.first()
            }
            CallStateReducer.updateAudio(
                state = current,
                route = nextRoute,
                available = resolved,
                muted = current.isMuted
            )
        }
    }

    fun onMuteStateChanged(isMuted: Boolean) {
        _callState.update { current ->
            CallStateReducer.updateAudio(
                state = current,
                route = current.audioRoute,
                available = current.availableRoutes,
                muted = isMuted
            )
        }
    }

    fun answer(callId: String? = null) {
        val call = resolveTargetCall(callId, preferredStatus = CallStatus.RINGING) ?: return
        if (isDisconnectingOrDisconnected(call)) return
        runCatching { call.answer(VideoProfile.STATE_AUDIO_ONLY) }
    }

    fun answerWaitingCall(callId: String? = null) {
        val (waitingId, waitingCall, activeCall) = synchronized(lock) {
            val snapshot = _callState.value
            val waitingUi = if (callId != null) {
                snapshot.calls.firstOrNull { it.callId == callId && it.status == CallStatus.RINGING }
            } else {
                snapshot.waitingCall
            } ?: return@synchronized Triple(null, null, null)

            if (waitingUi.callId in disconnectingCallIds) {
                return@synchronized Triple(null, null, null)
            }
            val waiting = callsById[waitingUi.callId]
                ?: return@synchronized Triple(null, null, null)
            val active = snapshot.calls
                .firstOrNull { it.callId != waitingUi.callId && it.status == CallStatus.ACTIVE }
                ?.callId?.let { callsById[it] }
            Triple(waitingUi.callId, waiting, active)
        }
        if (waitingId == null || waitingCall == null) return
        if (isDisconnectingOrDisconnected(waitingCall)) return

        if (activeCall != null &&
            !isDisconnectingOrDisconnected(activeCall) &&
            activeCall.details?.can(Call.Details.CAPABILITY_HOLD) == true
        ) {
            runCatching { activeCall.hold() }
        }
        runCatching { waitingCall.answer(VideoProfile.STATE_AUDIO_ONLY) }
    }

    fun reject(callId: String? = null) {
        val (targetId, call) = synchronized(lock) {
            val resolved = resolveTargetEntry(callId, preferredStatus = CallStatus.RINGING)
                ?: return@synchronized null to null
            val (id, targetCall) = resolved
            val currentUiStatus = _callState.value.calls.firstOrNull { it.callId == id }?.status
            if (id in disconnectingCallIds ||
                currentUiStatus == CallStatus.DISCONNECTING ||
                currentUiStatus == CallStatus.DISCONNECTED ||
                isDisconnectingOrDisconnected(targetCall)
            ) {
                return@synchronized null to null
            }
            disconnectingCallIds.add(id)
            id to targetCall
        }
        if (targetId == null || call == null) return
        val result = runCatching { call.reject(false, null) }
        if (result.isFailure) {
            synchronized(lock) {
                disconnectingCallIds.remove(targetId)
            }
        }
    }

    fun declineWaitingCall(callId: String? = null) {
        val (waitingId, waitingCall) = synchronized(lock) {
            val snapshot = _callState.value
            val waitingUi = if (callId != null) {
                snapshot.calls.firstOrNull { it.callId == callId && it.status == CallStatus.RINGING }
            } else {
                snapshot.waitingCall
            } ?: return@synchronized null to null

            if (waitingUi.callId in disconnectingCallIds) {
                return@synchronized null to null
            }
            val waiting = callsById[waitingUi.callId]
                ?: return@synchronized null to null
            if (isDisconnectingOrDisconnected(waiting)) {
                return@synchronized null to null
            }
            disconnectingCallIds.add(waitingUi.callId)
            waitingUi.callId to waiting
        }
        if (waitingId == null || waitingCall == null) return
        val result = runCatching { waitingCall.reject(false, null) }
        if (result.isFailure) {
            synchronized(lock) {
                disconnectingCallIds.remove(waitingId)
            }
        }
    }

    fun disconnect(callId: String? = null) {
        val (targetId, call) = synchronized(lock) {
            val resolved = resolveTargetEntry(callId) ?: return@synchronized null to null
            val (id, targetCall) = resolved
            val currentUiStatus = _callState.value.calls.firstOrNull { it.callId == id }?.status
            if (id in disconnectingCallIds ||
                currentUiStatus == CallStatus.DISCONNECTING ||
                currentUiStatus == CallStatus.DISCONNECTED ||
                isDisconnectingOrDisconnected(targetCall)
            ) {
                return@synchronized null to null
            }
            disconnectingCallIds.add(id)
            id to targetCall
        }
        if (targetId == null || call == null) return
        val result = runCatching { call.disconnect() }
        if (result.isFailure) {
            synchronized(lock) {
                disconnectingCallIds.remove(targetId)
            }
        }
    }

    fun setHold(callId: String? = null, hold: Boolean) {
        val preferred = if (hold) CallStatus.ACTIVE else CallStatus.HOLDING
        val call = resolveTargetCall(callId, preferredStatus = preferred) ?: return
        runCatching {
            if (hold) call.hold() else call.unhold()
        }
    }

    fun setMuted(muted: Boolean) {
        val service = synchronized(lock) { serviceRef?.get() } ?: return
        runCatching {
            service.setMuted(muted)
            onMuteStateChanged(muted)
        }
    }

    fun setAudioRoute(route: AudioRoute) {
        val (service, rawEndpoint) = synchronized(lock) {
            serviceRef?.get() to endpointsByRoute[route]
        }
        if (service == null) return

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                rawEndpoint is CallEndpoint
            ) {
                service.requestCallEndpointChange(
                    rawEndpoint,
                    service.mainExecutor,
                    object : OutcomeReceiver<Void?, CallEndpointException> {
                        override fun onResult(result: Void?) = Unit
                        override fun onError(error: CallEndpointException) = Unit
                    }
                )
            } else {
                @Suppress("DEPRECATION")
                service.setAudioRoute(route.toTelecomRoute())
            }
        }
    }

    fun playDtmf(callId: String? = null, digit: Char) {
        val normalized = normalizeDtmfDigit(digit) ?: return
        val call = resolveTargetCall(callId, preferredStatus = CallStatus.ACTIVE) ?: return
        runCatching { call.playDtmfTone(normalized) }
    }

    fun stopDtmf(callId: String? = null) {
        val call = resolveTargetCall(callId, preferredStatus = CallStatus.ACTIVE) ?: return
        runCatching { call.stopDtmfTone() }
    }

    fun swapCalls() {
        val (activeCall, holdingCall) = synchronized(lock) {
            val snapshot = _callState.value
            val active = snapshot.calls.firstOrNull { it.status == CallStatus.ACTIVE }
                ?.callId?.let { callsById[it] }
            val holding = snapshot.calls.firstOrNull { it.status == CallStatus.HOLDING }
                ?.callId?.let { callsById[it] }
            active to holding
        }

        runCatching {
            when {
                activeCall != null && holdingCall != null -> {
                    activeCall.hold()
                    holdingCall.unhold()
                }
                holdingCall != null -> holdingCall.unhold()
                activeCall != null -> activeCall.hold()
            }
        }
    }

    fun mergeConference() {
        val (activeCall, holdingCall) = synchronized(lock) {
            val snapshot = _callState.value
            if (!CallStateReducer.canMergeConference(snapshot)) {
                return@synchronized null to null
            }
            val active = snapshot.calls.firstOrNull { it.status == CallStatus.ACTIVE }
                ?.callId?.let { callsById[it] }
            val holding = snapshot.calls.firstOrNull { it.status == CallStatus.HOLDING }
                ?.callId?.let { callsById[it] }
            active to holding
        }
        if (activeCall == null || holdingCall == null) return

        runCatching {
            val conferenceable = activeCall.conferenceableCalls.orEmpty()
            val canMergeExisting = activeCall.details?.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) == true
            when {
                conferenceable.contains(holdingCall) -> activeCall.conference(holdingCall)
                canMergeExisting -> activeCall.mergeConference()
                else -> activeCall.conference(holdingCall)
            }
        }
    }

    fun splitFromConference(callId: String) {
        val call = synchronized(lock) { callsById[callId] } ?: return
        runCatching { call.splitFromConference() }
    }

    private fun createCallback(callId: String): Call.Callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            publishCallSnapshot(callId, call, explicitState = state)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details) {
            publishCallSnapshot(callId, call)
        }

        override fun onChildrenChanged(call: Call, children: MutableList<Call>) {
            publishCallSnapshot(callId, call)
        }

        override fun onParentChanged(call: Call, parent: Call?) {
            publishCallSnapshot(callId, call)
        }

        override fun onConferenceableCallsChanged(
            call: Call,
            conferenceableCalls: MutableList<Call>
        ) {
            publishCallSnapshot(callId, call)
        }
    }

    private fun publishCallSnapshot(
        callId: String,
        call: Call,
        explicitState: Int? = null
    ) {
        val details = call.details
        val telecomState = explicitState ?: resolveTelecomState(call)
        val status = mapTelecomState(telecomState)
        val number = details?.handle?.schemeSpecificPart?.trim().orEmpty()
        val displayName = resolveDisplayName(details, number)
        val isConference = details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) == true ||
            call.children.orEmpty().isNotEmpty()
        val canHold = details?.can(Call.Details.CAPABILITY_HOLD) == true ||
            details?.can(Call.Details.CAPABILITY_SUPPORT_HOLD) == true
        val canMerge = details?.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) == true ||
            call.conferenceableCalls.orEmpty().isNotEmpty()
        val simLabel = resolveSimLabel(details)
        val nowMillis = System.currentTimeMillis()
        val detailsConnectTime = details?.connectTimeMillis ?: 0L

        if (status == CallStatus.DISCONNECTING || status == CallStatus.DISCONNECTED) {
            synchronized(lock) {
                disconnectingCallIds.add(callId)
            }
        }

        _callState.update { current ->
            val existing = current.calls.firstOrNull { it.callId == callId }
            val connectedAtMillis = when {
                detailsConnectTime > 0L -> detailsConnectTime
                status == CallStatus.ACTIVE -> existing?.connectedAtMillis ?: nowMillis
                else -> existing?.connectedAtMillis
            }
            val isIncoming = resolveIsIncoming(details, telecomState, existing?.isIncoming)
            val uiModel = ActiveCallUi(
                callId = callId,
                number = number,
                displayName = displayName,
                status = status,
                isIncoming = isIncoming,
                connectedAtMillis = connectedAtMillis,
                isConference = isConference,
                isMuted = current.isMuted,
                simLabel = simLabel,
                canHold = canHold,
                canMerge = canMerge
            )
            CallStateReducer.upsertCall(current, uiModel)
        }
    }

    private fun resolveTargetCall(
        callId: String?,
        preferredStatus: CallStatus? = null
    ): Call? = synchronized(lock) {
        resolveTargetEntry(callId, preferredStatus)?.second
    }

    private fun resolveTargetEntry(
        callId: String?,
        preferredStatus: CallStatus? = null
    ): Pair<String, Call>? {
        if (callId != null) {
            return callsById[callId]?.let { callId to it }
        }
        val snapshot = _callState.value
        val targetId = preferredStatus?.let { status ->
            snapshot.calls.firstOrNull { it.status == status }?.callId
        } ?: snapshot.primaryCall?.callId
        return targetId?.let { id -> callsById[id]?.let { id to it } }
    }

    private fun isDisconnectingOrDisconnected(call: Call): Boolean {
        val telecomState = resolveTelecomState(call)
        return telecomState == Call.STATE_DISCONNECTING || telecomState == Call.STATE_DISCONNECTED
    }

    @Suppress("DEPRECATION")
    private fun resolveTelecomState(call: Call): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details?.state ?: call.state
        } else {
            call.state
        }

    private fun resolveDisplayName(details: Call.Details?, fallbackNumber: String): String {
        val contactName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            details?.contactDisplayName?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val callerName = details?.callerDisplayName?.trim()?.takeIf { it.isNotEmpty() }
        return contactName ?: callerName ?: fallbackNumber
    }

    private fun resolveIsIncoming(
        details: Call.Details?,
        telecomState: Int,
        previous: Boolean?
    ): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && details != null) {
            return when (details.callDirection) {
                Call.Details.DIRECTION_INCOMING -> true
                Call.Details.DIRECTION_OUTGOING -> false
                else -> previous ?: (telecomState == Call.STATE_RINGING)
            }
        }
        return previous ?: (telecomState == Call.STATE_RINGING)
    }

    private fun resolveSimLabel(details: Call.Details?): String? {
        val handle = details?.accountHandle ?: return null
        val service = synchronized(lock) { serviceRef?.get() } ?: return null
        return runCatching {
            service.getSystemService(TelecomManager::class.java)
                ?.getPhoneAccount(handle)
                ?.label
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    internal fun mapTelecomState(state: Int): CallStatus = when (state) {
        Call.STATE_NEW -> CallStatus.IDLE
        Call.STATE_CONNECTING,
        Call.STATE_SELECT_PHONE_ACCOUNT,
        Call.STATE_PULLING_CALL,
        Call.STATE_AUDIO_PROCESSING -> CallStatus.CONNECTING
        Call.STATE_DIALING -> CallStatus.DIALING
        Call.STATE_RINGING,
        Call.STATE_SIMULATED_RINGING -> CallStatus.RINGING
        Call.STATE_ACTIVE -> CallStatus.ACTIVE
        Call.STATE_HOLDING -> CallStatus.HOLDING
        Call.STATE_DISCONNECTING -> CallStatus.DISCONNECTING
        Call.STATE_DISCONNECTED -> CallStatus.DISCONNECTED
        else -> CallStatus.IDLE
    }

    private fun normalizeDtmfDigit(digit: Char): Char? {
        val upper = digit.uppercaseChar()
        return when {
            upper in '0'..'9' -> upper
            upper == '*' || upper == '#' -> upper
            upper in 'A'..'D' -> upper
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun Int.toAudioRoute(): AudioRoute = when (this) {
        CallAudioState.ROUTE_SPEAKER -> AudioRoute.SPEAKER
        CallAudioState.ROUTE_BLUETOOTH -> AudioRoute.BLUETOOTH
        CallAudioState.ROUTE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
        else -> AudioRoute.EARPIECE
    }

    @Suppress("DEPRECATION")
    private fun decodeSupportedRoutes(mask: Int): Set<AudioRoute> {
        val routes = LinkedHashSet<AudioRoute>()
        if (mask and CallAudioState.ROUTE_EARPIECE != 0) routes.add(AudioRoute.EARPIECE)
        if (mask and CallAudioState.ROUTE_SPEAKER != 0) routes.add(AudioRoute.SPEAKER)
        if (mask and CallAudioState.ROUTE_BLUETOOTH != 0) routes.add(AudioRoute.BLUETOOTH)
        if (mask and CallAudioState.ROUTE_WIRED_HEADSET != 0) routes.add(AudioRoute.WIRED_HEADSET)
        if (routes.isEmpty()) {
            routes.add(AudioRoute.EARPIECE)
            routes.add(AudioRoute.SPEAKER)
        }
        return routes
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun Int.toAudioRouteOrNull(): AudioRoute? = when (this) {
        CallEndpoint.TYPE_EARPIECE -> AudioRoute.EARPIECE
        CallEndpoint.TYPE_SPEAKER -> AudioRoute.SPEAKER
        CallEndpoint.TYPE_BLUETOOTH -> AudioRoute.BLUETOOTH
        CallEndpoint.TYPE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
        else -> null
    }

    @Suppress("DEPRECATION")
    private fun AudioRoute.toTelecomRoute(): Int = when (this) {
        AudioRoute.EARPIECE -> CallAudioState.ROUTE_EARPIECE
        AudioRoute.SPEAKER -> CallAudioState.ROUTE_SPEAKER
        AudioRoute.BLUETOOTH -> CallAudioState.ROUTE_BLUETOOTH
        AudioRoute.WIRED_HEADSET -> CallAudioState.ROUTE_WIRED_HEADSET
    }
}
