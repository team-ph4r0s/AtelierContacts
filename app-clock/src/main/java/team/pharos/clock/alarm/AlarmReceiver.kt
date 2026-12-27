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

private const val ACTION_START_ALARM_RINGING = "team.pharos.clock.action.START_ALARM_RINGING"
private const val ACTION_SNOOZE_ALARM_RINGING = "team.pharos.clock.action.SNOOZE_ALARM_RINGING"
private const val ACTION_DISMISS_ALARM_RINGING = "team.pharos.clock.action.DISMISS_ALARM_RINGING"

private const val RC_FALLBACK_CONTENT_OFFSET = 3
private const val RC_FALLBACK_SNOOZE_OFFSET = 4
private const val RC_FALLBACK_DISMISS_OFFSET = 5

private const val DEFAULT_SNOOZE_MINUTES = 10
private const val MIN_SNOOZE_MINUTES = 1
private const val MAX_SNOOZE_MINUTES = 60
private const val MAX_URI_LENGTH = 512
private const val CHALLENGE_NONE = "NONE"

private data class AlarmTriggerPayload(
    val alarmId: Long,
    val label: String,
    val ringtoneUri: String?,
    val snoozeMinutes: Int,
    val vibrate: Boolean,
    val gradualVolume: Boolean,
    val challengeType: String,
    val isSnooze: Boolean
)

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            AlarmScheduler.ACTION_ALARM_TRIGGER -> handleAlarmTrigger(context, intent)
            ACTION_SNOOZE_ALARM_RINGING -> handleSnoozeAction(context, intent)
            ACTION_DISMISS_ALARM_RINGING -> handleDismissAction(context, intent)
        }
    }

    private fun handleAlarmTrigger(context: Context, intent: Intent) {
        val payload = extractPayload(intent) ?: return
        startRingingServiceOrFallback(context, payload)

        if (payload.isSnooze) {
            AlarmScheduler.clearPersistedSnooze(context.applicationContext, payload.alarmId)
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handlePostTriggerUpdate(appContext, payload.alarmId)
            } catch (_: Exception) {
                // Keep receiver resilient on transient storage failures.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleSnoozeAction(context: Context, intent: Intent) {
        val alarmId = extractAlarmId(intent) ?: return
        stopRingingServiceSafely(context)
        NotificationManagerCompat.from(context).cancel(AlarmScheduler.notificationIdFor(alarmId))

        val payload = extractPayload(intent)
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dao = PharosClockDatabase.getInstance(appContext).clockDao()
                val item = dao.getAlarmById(alarmId)?.toDomain()
                val snoozeMinutes = (item?.snoozeMinutes ?: payload?.snoozeMinutes ?: DEFAULT_SNOOZE_MINUTES)
                    .coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES)
                val label = AlarmScheduler.sanitizeLabel(item?.label ?: payload?.label)
                val vibrate = item?.vibrate ?: payload?.vibrate ?: true
                val gradualVolume = item?.let { it.gradualVolumeSeconds > 0 }
                    ?: payload?.gradualVolume
                    ?: false
                val challengeType = item?.let { AlarmScheduler.challengeTypeFor(it.dismissMode) }
                    ?: payload?.challengeType
                    ?: CHALLENGE_NONE

                AlarmScheduler.scheduleSnooze(
                    context = appContext,
                    alarmId = alarmId,
                    label = label,
                    snoozeMinutes = snoozeMinutes,
                    vibrate = vibrate,
                    gradualVolume = gradualVolume,
                    challengeType = challengeType,
                    ringtoneUri = payload?.ringtoneUri
                )
            } catch (_: Exception) {
                if (payload != null) {
                    AlarmScheduler.scheduleSnooze(
                        context = appContext,
                        alarmId = alarmId,
                        label = payload.label,
                        snoozeMinutes = payload.snoozeMinutes,
                        vibrate = payload.vibrate,
                        gradualVolume = payload.gradualVolume,
                        challengeType = payload.challengeType,
                        ringtoneUri = payload.ringtoneUri
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleDismissAction(context: Context, intent: Intent) {
        val alarmId = extractAlarmId(intent) ?: return
        AlarmScheduler.clearPersistedSnooze(context.applicationContext, alarmId)
        stopRingingServiceSafely(context)
        NotificationManagerCompat.from(context).cancel(AlarmScheduler.notificationIdFor(alarmId))

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handlePostTriggerUpdate(appContext, alarmId)
            } catch (_: Exception) {
                // Keep receiver resilient on transient storage failures.
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun startRingingServiceOrFallback(context: Context, payload: AlarmTriggerPayload) {
        val serviceIntent = Intent(context, AlarmRingingService::class.java).apply {
            action = ACTION_START_ALARM_RINGING
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmRingingService.EXTRA_LABEL, payload.label)
            putExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, payload.snoozeMinutes)
            putExtra(AlarmRingingService.EXTRA_VIBRATE, payload.vibrate)
            putExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, payload.gradualVolume)
            putExtra(AlarmRingingService.EXTRA_CHALLENGE_TYPE, payload.challengeType)
            if (payload.ringtoneUri != null) {
                putExtra(AlarmRingingService.EXTRA_RINGTONE_URI, payload.ringtoneUri)
            }
        }

        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (_: IllegalStateException) {
            // Covers ForegroundServiceStartNotAllowedException on API 31+.
            postFallbackAlarmNotification(context, payload)
        } catch (_: SecurityException) {
            postFallbackAlarmNotification(context, payload)
        }
    }

    private fun stopRingingServiceSafely(context: Context) {
        try {
            context.stopService(Intent(context, AlarmRingingService::class.java))
        } catch (_: IllegalStateException) {
            // Service may already be stopped or blocked from starting.
        } catch (_: SecurityException) {
            // Ignore when caller lacks permission to interact with service state.
        }
    }

    private fun postFallbackAlarmNotification(context: Context, payload: AlarmTriggerPayload) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        AlarmScheduler.ensureNotificationChannel(context)
        val isRu = Locale.getDefault().language == "ru"
        val publicTitle = if (isRu) "Будильник" else "Alarm"
        val title = payload.label.ifEmpty { publicTitle }
        val contentText = if (isRu) "Нажмите, чтобы открыть" else "Tap to open"

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, title)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            AlarmScheduler.requestCodeFor(payload.alarmId, RC_FALLBACK_CONTENT_OFFSET),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_SNOOZE_ALARM_RINGING
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmScheduler.EXTRA_ALARM_LABEL, title)
            putExtra(AlarmScheduler.EXTRA_SNOOZE_MINUTES, payload.snoozeMinutes)
            putExtra(AlarmScheduler.EXTRA_VIBRATE, payload.vibrate)
            putExtra(AlarmScheduler.EXTRA_GRADUAL_VOLUME, payload.gradualVolume)
            putExtra(AlarmScheduler.EXTRA_CHALLENGE_TYPE, payload.challengeType)
            if (payload.ringtoneUri != null) {
                putExtra(AlarmScheduler.EXTRA_RINGTONE_URI, payload.ringtoneUri)
            }
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            AlarmScheduler.requestCodeFor(payload.alarmId, RC_FALLBACK_SNOOZE_OFFSET),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_DISMISS_ALARM_RINGING
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, payload.alarmId)
            putExtra(AlarmRingingService.EXTRA_ALARM_ID, payload.alarmId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            AlarmScheduler.requestCodeFor(payload.alarmId, RC_FALLBACK_DISMISS_OFFSET),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val publicNotification = NotificationCompat.Builder(context, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(publicTitle)
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notificationBuilder = NotificationCompat.Builder(context, AlarmScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(contentPendingIntent)
            .addAction(
                android.R.drawable.ic_popup_reminder,
                if (isRu) "Отложить" else "Snooze",
                snoozePendingIntent
            )
        if (AlarmRingingService.normalizeChallengeType(payload.challengeType) ==
            AlarmRingingService.CHALLENGE_NONE
        ) {
            notificationBuilder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                if (isRu) "Отключить" else "Dismiss",
                dismissPendingIntent
            )
        }
        val notification = notificationBuilder.build()

        try {
            NotificationManagerCompat.from(context).notify(
                AlarmScheduler.notificationIdFor(payload.alarmId),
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

    private fun extractAlarmId(intent: Intent): Long? {
        val primary = intent.getLongExtra(AlarmScheduler.EXTRA_ALARM_ID, -1L)
        if (primary > 0L) return primary
        val fallback = intent.getLongExtra(AlarmRingingService.EXTRA_ALARM_ID, -1L)
        return fallback.takeIf { it > 0L }
    }

    private fun extractPayload(intent: Intent): AlarmTriggerPayload? {
        val alarmId = extractAlarmId(intent) ?: return null
        val rawLabel = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_LABEL)
            ?: intent.getStringExtra(AlarmRingingService.EXTRA_LABEL)
        val rawRingtone = intent.getStringExtra(AlarmScheduler.EXTRA_RINGTONE_URI)
            ?: intent.getStringExtra(AlarmRingingService.EXTRA_RINGTONE_URI)
        val ringtoneUri = rawRingtone?.trim()?.take(MAX_URI_LENGTH)?.takeIf { it.isNotEmpty() }
        val snoozeRaw = when {
            intent.hasExtra(AlarmScheduler.EXTRA_SNOOZE_MINUTES) ->
                intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
            intent.hasExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES) ->
                intent.getIntExtra(AlarmRingingService.EXTRA_SNOOZE_MINUTES, DEFAULT_SNOOZE_MINUTES)
            else -> DEFAULT_SNOOZE_MINUTES
        }
        val vibrate = when {
            intent.hasExtra(AlarmScheduler.EXTRA_VIBRATE) ->
                intent.getBooleanExtra(AlarmScheduler.EXTRA_VIBRATE, true)
            intent.hasExtra(AlarmRingingService.EXTRA_VIBRATE) ->
                intent.getBooleanExtra(AlarmRingingService.EXTRA_VIBRATE, true)
            else -> true
        }
        val gradualVolume = when {
            intent.hasExtra(AlarmScheduler.EXTRA_GRADUAL_VOLUME) ->
                intent.getBooleanExtra(AlarmScheduler.EXTRA_GRADUAL_VOLUME, false)
            intent.hasExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME) ->
                intent.getBooleanExtra(AlarmRingingService.EXTRA_GRADUAL_VOLUME, false)
            else -> false
        }
        val challengeType = (
            intent.getStringExtra(AlarmScheduler.EXTRA_CHALLENGE_TYPE)
                ?: intent.getStringExtra(AlarmRingingService.EXTRA_CHALLENGE_TYPE)
                ?: CHALLENGE_NONE
            ).trim().ifEmpty { CHALLENGE_NONE }
        val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false)

        return AlarmTriggerPayload(
            alarmId = alarmId,
            label = AlarmScheduler.sanitizeLabel(rawLabel),
            ringtoneUri = ringtoneUri,
            snoozeMinutes = snoozeRaw.coerceIn(MIN_SNOOZE_MINUTES, MAX_SNOOZE_MINUTES),
            vibrate = vibrate,
            gradualVolume = gradualVolume,
            challengeType = challengeType,
            isSnooze = isSnooze
        )
    }
}
