package team.pharos.dialer.telecom

import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

class PharosInCallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        CallController.attachService(this)
    }

    override fun onDestroy() {
        CallController.detachService(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallController.onCallAdded(call)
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
