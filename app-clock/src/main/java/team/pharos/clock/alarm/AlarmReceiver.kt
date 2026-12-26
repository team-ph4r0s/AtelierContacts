package team.pharos.clock.alarm

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.clock.MainActivity
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.toDomain

private const val RC_CONTENT_OFFSET = 1

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != AlarmScheduler.ACTION_ALARM_TRIGGER) return
        val alarmId = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
        if (alarmId <= 0L) return

        val label = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL).orEmpty()
        postAlarmNotification(context, alarmId, label)

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handlePostTriggerUpdate(appContext, alarmId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postAlarmNotification(context: Context, alarmId: Long, rawLabel: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        AlarmScheduler.ensureNotificationChannel(context)
        val isRu = Locale.getDefault().language == "ru"
        val title = rawLabel.trim().ifEmpty {
            if (isRu) "Будильник" else "Alarm"
        }
        val contentText = if (isRu) "Нажмите, чтобы открыть" else "Tap to open"

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, title)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            AlarmScheduler.requestCodeFor(alarmId, RC_CONTENT_OFFSET),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(contentPendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                AlarmScheduler.notificationIdFor(alarmId),
                notification
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    private suspend fun handlePostTriggerUpdate(appContext: Context, alarmId: Long) {
        val dao = PharosClockDatabase.getInstance(appContext).clockDao()
        val entity = dao.getAlarmById(alarmId) ?: return
        val item = entity.toDomain()

        if (item.skipNextTriggerEpochMillis != null) {
            dao.setSkipNext(alarmId, null)
        }

        if (item.repeatDaysMask != 0 && item.isEnabled) {
            AlarmScheduler.scheduleAlarm(
                appContext,
                item.copy(skipNextTriggerEpochMillis = null)
            )
        } else {
            dao.setAlarmEnabled(alarmId, false)
        }
    }
}
