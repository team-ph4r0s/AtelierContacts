package team.pharos.notes.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.common.runCatchingCancellable

class NoteBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (!isRescheduleAction(action, Build.VERSION.SDK_INT)) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                runCatchingCancellable {
                    NoteReminderScheduler.rescheduleAllFutureReminders(appContext)
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        private const val ANDROID_S_API_LEVEL: Int = 31
        private const val ACTION_EXACT_ALARM_STATE_CHANGED: String =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        internal fun isRescheduleAction(
            action: String?,
            sdkInt: Int = Build.VERSION.SDK_INT,
        ): Boolean {
            if (action.isNullOrEmpty()) return false
            val isExactAlarmPermissionChange =
                sdkInt >= ANDROID_S_API_LEVEL &&
                    action == ACTION_EXACT_ALARM_STATE_CHANGED
            return action == Intent.ACTION_BOOT_COMPLETED ||
                action == Intent.ACTION_MY_PACKAGE_REPLACED ||
                action == Intent.ACTION_TIMEZONE_CHANGED ||
                action == Intent.ACTION_TIME_CHANGED ||
                isExactAlarmPermissionChange
        }
    }
}
