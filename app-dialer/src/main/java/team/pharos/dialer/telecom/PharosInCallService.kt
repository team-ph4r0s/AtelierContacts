package team.pharos.dialer.telecom

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import team.pharos.dialer.ui.InCallActivity

class PharosInCallService : InCallService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        CallController.attachService(this)
        serviceScope.launch {
            CallController.callState.collect { state ->
                if (state.calls.isEmpty()) {
                    CallNotificationManager.cancelAll(this@PharosInCallService)
                } else {
                    CallNotificationManager.updateForState(
                        context = this@PharosInCallService,
                        state = state,
                        fullScreenActivity = InCallActivity::class.java
                    )
                }
            }
        }
    }

    override fun onDestroy() {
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
        CallController.onCallRemoved(call)
        super.onCallRemoved(call)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        CallController.onCallAudioStateChanged(audioState)
    }
}
