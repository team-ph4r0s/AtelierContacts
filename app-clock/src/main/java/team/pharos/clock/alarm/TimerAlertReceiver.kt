package team.pharos.clock.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import team.pharos.clock.MainActivity

private const val RC_TIMER_CONTENT_OFFSET = 101
private const val RC_TIMER_DISMISS_OFFSET = 102
private const val VIBRATION_OFF_FIRST = 0L
private const val VIBRATION_ON_MS = 350L
private const val VIBRATION_PAUSE_MS = 200L
private val TIMER_VIBRATION_PATTERN = longArrayOf(
    VIBRATION_OFF_FIRST,
    VIBRATION_ON_MS,
    VIBRATION_PAUSE_MS,
    VIBRATION_ON_MS
)

class TimerAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val timerId = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
        if (timerId <= 0L) return

        when (action) {
            AlarmScheduler.ACTION_TIMER_ALERT -> handleTimerCompleted(context, intent, timerId)
            ACTION_DISMISS_TIMER -> handleDismissTimer(context, timerId)
        }
    }

    private fun handleTimerCompleted(context: Context, intent: Intent, timerId: Long) {
        val label = AlarmScheduler.sanitizeLabel(intent.getStringExtra(AlarmScheduler.EXTRA_TIMER_LABEL))
        val shouldVibrate = intent.getBooleanExtra(AlarmScheduler.EXTRA_TIMER_VIBRATE, true)

        if (shouldVibrate) {
            vibrateOnce(context)
        }
        postTimerNotification(context, timerId, label)
    }

    private fun handleDismissTimer(context: Context, timerId: Long) {
        NotificationManagerCompat.from(context).cancel(AlarmScheduler.timerNotificationIdFor(timerId))
    }

    private fun ensureTimerNotificationChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val isRu = Locale.getDefault().language == "ru"
        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val channel = NotificationChannel(
            AlarmScheduler.TIMER_CHANNEL_ID,
            if (isRu) "Таймеры" else "Timers",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = if (isRu) {
                "Уведомления о завершении таймеров"
            } else {
                "Alerts for completed timers"
            }
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(alarmSound, audioAttributes)
            enableVibration(true)
            setBypassDnd(true)
        }
        manager.createNotificationChannel(channel)
    }

    private fun postTimerNotification(context: Context, timerId: Long, label: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureTimerNotificationChannel(context)
        val isRu = Locale.getDefault().language == "ru"
        val publicTitle = if (isRu) "Таймер завершён" else "Timer finished"
        val publicText = if (isRu) "Нажмите, чтобы открыть" else "Tap to open"
        val title = label.ifEmpty { if (isRu) "Таймер" else "Timer" }
        val contentText = if (isRu) "Время вышло" else "Time's up"

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_TIMER_ID, timerId)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            AlarmScheduler.timerRequestCodeFor(timerId, RC_TIMER_CONTENT_OFFSET),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, TimerAlertReceiver::class.java).apply {
            action = ACTION_DISMISS_TIMER
            putExtra(AlarmScheduler.EXTRA_TIMER_ID, timerId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            AlarmScheduler.timerRequestCodeFor(timerId, RC_TIMER_DISMISS_OFFSET),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicNotification = NotificationCompat.Builder(context, AlarmScheduler.TIMER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(publicTitle)
            .setContentText(publicText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notification = NotificationCompat.Builder(context, AlarmScheduler.TIMER_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (isRu) "Закрыть" else "Dismiss",
                dismissPendingIntent
            )
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                AlarmScheduler.timerNotificationIdFor(timerId),
                notification
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateOnce(context: Context) {
        val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                ?: return
            manager.defaultVibrator
        } else {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        }
        if (!vibrator.hasVibrator()) return
        try {
            vibrator.vibrate(VibrationEffect.createWaveform(TIMER_VIBRATION_PATTERN, -1))
        } catch (_: SecurityException) {
            // Ignore missing vibration capability or permission restrictions.
        }
    }

    companion object {
        const val ACTION_DISMISS_TIMER = "team.pharos.clock.action.DISMISS_TIMER_ALERT"
    }
}
