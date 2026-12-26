package team.pharos.dialer.telecom

enum class CallStatus {
    IDLE,
    CONNECTING,
    DIALING,
    RINGING,
    ACTIVE,
    HOLDING,
    DISCONNECTING,
    DISCONNECTED
}

enum class AudioRoute {
    EARPIECE,
    SPEAKER,
    BLUETOOTH,
    WIRED_HEADSET
}

data class ActiveCallUi(
    val callId: String,
    val number: String,
    val displayName: String,
    val status: CallStatus,
    val isIncoming: Boolean,
    val connectedAtMillis: Long?,
    val isConference: Boolean = false,
    val isMuted: Boolean = false,
    val simLabel: String? = null,
    val canHold: Boolean = false,
    val canMerge: Boolean = false
)

data class CallUiState(
    val calls: List<ActiveCallUi> = emptyList(),
    val audioRoute: AudioRoute = AudioRoute.EARPIECE,
    val availableRoutes: Set<AudioRoute> = setOf(AudioRoute.EARPIECE, AudioRoute.SPEAKER),
    val isMuted: Boolean = false,
    val activeCallId: String? = null
) {
    val primaryCall: ActiveCallUi?
        get() = calls.firstOrNull { it.status == CallStatus.ACTIVE }
            ?: calls.firstOrNull { it.status == CallStatus.RINGING }
            ?: calls.firstOrNull { it.status == CallStatus.DIALING }
            ?: calls.firstOrNull { it.status == CallStatus.CONNECTING }
            ?: calls.firstOrNull { it.status == CallStatus.HOLDING }
            ?: calls.firstOrNull()

    val waitingCall: ActiveCallUi?
        get() {
            val primaryId = primaryCall?.callId ?: return null
            return calls.firstOrNull {
                it.callId != primaryId && it.status == CallStatus.RINGING
            }
        }

    val secondaryCall: ActiveCallUi?
        get() {
            val primaryId = primaryCall?.callId ?: return null
            return waitingCall
                ?: calls.firstOrNull { it.callId != primaryId && it.status == CallStatus.HOLDING }
                ?: calls.firstOrNull {
                    it.callId != primaryId &&
                        it.status != CallStatus.DISCONNECTING &&
                        it.status != CallStatus.DISCONNECTED
                }
        }
}

object CallStateReducer {
    fun upsertCall(state: CallUiState, call: ActiveCallUi): CallUiState {
        val existingIndex = state.calls.indexOfFirst { it.callId == call.callId }
        val updatedCalls = if (existingIndex >= 0) {
            state.calls.toMutableList().apply { set(existingIndex, call) }.toList()
        } else {
            state.calls + call
        }
        val intermediate = state.copy(calls = updatedCalls)
        return intermediate.copy(activeCallId = intermediate.primaryCall?.callId)
    }

    fun removeCall(state: CallUiState, callId: String): CallUiState {
        val updatedCalls = state.calls.filterNot { it.callId == callId }
        if (updatedCalls.size == state.calls.size) {
            return state
        }
        val intermediate = state.copy(calls = updatedCalls)
        return intermediate.copy(activeCallId = intermediate.primaryCall?.callId)
    }

    fun updateAudio(
        state: CallUiState,
        route: AudioRoute,
        available: Set<AudioRoute>,
        muted: Boolean
    ): CallUiState = state.copy(
        audioRoute = route,
        availableRoutes = available.toSet(),
        isMuted = muted
    )

    fun canMergeConference(state: CallUiState): Boolean =
        state.calls.size >= 2 &&
            state.calls.any { it.status == CallStatus.ACTIVE } &&
            state.calls.any { it.status == CallStatus.HOLDING }
}
