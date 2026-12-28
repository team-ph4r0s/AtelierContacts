package team.pharos.messages.receiver

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * In-process event bus signaling that incoming SMS/MMS or quarantine storage has changed.
 */
object MessagesChangeBus {
    private val _changes = MutableSharedFlow<Long>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val changes: SharedFlow<Long> = _changes.asSharedFlow()

    fun notifyChanged() {
        _changes.tryEmit(System.currentTimeMillis())
    }
}
