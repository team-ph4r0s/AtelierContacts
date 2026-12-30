package team.pharos.dialer.recording

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import team.pharos.dialer.MainActivity
import team.pharos.dialer.R
import team.pharos.dialer.ui.InCallActivity

/**
 * Foreground service keeping the process alive with [ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE]
 * while a call is being recorded and while the temporary capture file is encrypted and sealed.
 *
 * Register in `app-dialer/src/main/AndroidManifest.xml`:
 * ```xml
 * <service
 *     android:name=".recording.CallRecordingForegroundService"
 *     android:exported="false"
 *     android:foregroundServiceType="microphone" />
 * ```
 */
class CallRecordingForegroundService : Service() {

    private var isForeground: Boolean = false
    private var isSealingState: Boolean = false
    private var isSilenceWarningState: Boolean = false
    private var currentCallLabel: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel(this)
        when (intent?.action) {
            ACTION_START -> {
                currentCallLabel = sanitizeCallLabel(intent.getStringExtra(EXTRA_CALL_LABEL))
                isSealingState = false
                isSilenceWarningState = false
                val notification = buildRecordingNotification()
                if (!promoteToForeground(notification)) {
                    serviceRequested.set(false)
                    stopSelf(startId)
                }
            }

            ACTION_UPDATE_SEALING -> {
                isSealingState = true
                isSilenceWarningState = false
                val notification = buildSealingNotification()
                if (isForeground) {
                    updateNotificationQuietly(notification)
                } else if (!promoteToForeground(notification)) {
                    serviceRequested.set(false)
                    stopSelf(startId)
                }
            }

            ACTION_UPDATE_SILENCE_WARNING -> {
                if (!isSealingState) {
                    isSilenceWarningState = intent.getBooleanExtra(EXTRA_SILENCE_WARNING, false)
                    val notification = buildRecordingNotification()
                    if (isForeground) {
                        updateNotificationQuietly(notification)
                    } else if (!promoteToForeground(notification)) {
                        serviceRequested.set(false)
                        stopSelf(startId)
                    }
                }
            }

            ACTION_STOP_RECORDING -> {
                // Keep service alive until CallRecordingManager finishes sealing and dispatches ACTION_STOP.
                runCatching {
                    CallRecordingManager.getInstance(applicationContext).stopAndSeal()
                }
                if (!isForeground) {
                    val notification = buildSealingNotification()
                    if (!promoteToForeground(notification)) {
                        serviceRequested.set(false)
                        stopSelf(startId)
                    }
                }
            }

            ACTION_STOP,
            null -> {
                shutdownForeground()
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isForeground = false
        serviceRequested.set(false)
        super.onDestroy()
    }

    private fun promoteToForeground(notification: Notification): Boolean {
        if (!hasRecordAudioPermission(this)) {
            return false
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            isForeground = true
            true
        } catch (_: SecurityException) {
            isForeground = false
            false
        } catch (_: IllegalStateException) {
            // Covers ForegroundServiceStartNotAllowedException on API 31+ as well.
            isForeground = false
            false
        } catch (_: RuntimeException) {
            isForeground = false
            false
        }
    }

    private fun shutdownForeground() {
        isForeground = false
        serviceRequested.set(false)
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        runCatching {
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateNotificationQuietly(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notification permission revoked while recording is active.
        } catch (_: RuntimeException) {
            // Ignore transient notification dispatch failures.
        }
    }

    private fun buildRecordingNotification(): Notification {
        val title = getString(R.string.incall_recording_active)
        val subtitle = when {
            isSilenceWarningState -> localizedSilenceWarningText(this)
            currentCallLabel != null -> currentCallLabel
            else -> localizedRecordingSubtitle(this)
        }
        val stopIntent = Intent(this, CallRecordingForegroundService::class.java).apply {
            action = ACTION_STOP_RECORDING
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_STOP,
            stopIntent,
            pendingIntentFlags()
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(buildPublicRedactedNotification(isSealing = false))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setShowWhen(false)
            .setContentIntent(buildContentPendingIntent())
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.incall_action_stop_recording),
                stopPendingIntent
            )
            .build()
    }

    private fun buildSealingNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(getString(R.string.incall_recording_active))
            .setContentText(localizedSealingText(this))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(buildPublicRedactedNotification(isSealing = true))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setShowWhen(false)
            .setProgress(0, 0, true)
            .setContentIntent(buildContentPendingIntent())
            .build()

    private fun buildPublicRedactedNotification(isSealing: Boolean): Notification {
        val smallIcon = if (isSealing) {
            android.R.drawable.stat_sys_upload_done
        } else {
            android.R.drawable.ic_btn_speak_now
        }
        val redactedText = if (isSealing) {
            localizedSealingText(this)
        } else {
            localizedRecordingSubtitle(this)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(smallIcon)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(redactedText)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun buildContentPendingIntent(): PendingIntent {
        val target = if (isSealingState) MainActivity::class.java else InCallActivity::class.java
        val intent = Intent(this, target).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_CODE_CONTENT,
            intent,
            pendingIntentFlags()
        )
    }

    private fun pendingIntentFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    companion object {
        const val CHANNEL_ID = "pharos_call_recording"
        const val NOTIFICATION_ID = 2110

        const val ACTION_START = "team.pharos.dialer.recording.action.START"
        const val ACTION_UPDATE_SEALING = "team.pharos.dialer.recording.action.UPDATE_SEALING"
        const val ACTION_UPDATE_SILENCE_WARNING = "team.pharos.dialer.recording.action.UPDATE_SILENCE_WARNING"
        const val ACTION_STOP_RECORDING = "team.pharos.dialer.recording.action.STOP_RECORDING"
        const val ACTION_STOP = "team.pharos.dialer.recording.action.STOP"

        const val EXTRA_CALL_LABEL = "team.pharos.dialer.recording.extra.CALL_LABEL"
        const val EXTRA_SILENCE_WARNING = "team.pharos.dialer.recording.extra.SILENCE_WARNING"

        private const val REQUEST_CODE_CONTENT = 2300
        private const val REQUEST_CODE_STOP = 2301
        private const val MAX_CALL_LABEL_LENGTH = 80

        private val serviceRequested = AtomicBoolean(false)

        internal fun sanitizeCallLabel(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val cleaned = buildString(minOf(raw.length, MAX_CALL_LABEL_LENGTH)) {
                var i = 0
                while (i < raw.length && length < MAX_CALL_LABEL_LENGTH) {
                    val ch = raw[i]
                    when {
                        ch.isISOControl() ||
                            ch == '\u061C' ||
                            ch in '\u200B'..'\u200F' ||
                            ch in '\u2028'..'\u202E' ||
                            ch in '\u2066'..'\u2069' ||
                            ch == '\uFEFF' -> i++
                        Character.isHighSurrogate(ch) -> {
                            if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                                if (length + 2 > MAX_CALL_LABEL_LENGTH) break
                                append(ch)
                                append(raw[i + 1])
                                i += 2
                            } else {
                                i++
                            }
                        }
                        Character.isLowSurrogate(ch) -> i++
                        else -> {
                            append(ch)
                            i++
                        }
                    }
                }
            }.trim()
            return cleaned.takeIf { it.isNotEmpty() }
        }

        /**
         * Ensures the low-priority recording notification channel exists on API 26+.
         */
        fun ensureNotificationChannel(context: Context) {
            val appContext = context.applicationContext ?: context
            runCatching {
                val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    appContext.getString(R.string.settings_recording_section),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = localizedChannelDescription(appContext)
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }

        /**
         * Attempts to start the microphone foreground service. Returns `false` if the OS
         * blocks foreground launch or `RECORD_AUDIO` is unavailable so callers can degrade
         * gracefully without interrupting the call.
         */
        fun startRecording(context: Context, callLabel: String? = null): Boolean {
            val appContext = context.applicationContext ?: context
            if (!hasRecordAudioPermission(appContext)) return false
            ensureNotificationChannel(appContext)
            val safeLabel = sanitizeCallLabel(callLabel)
            val intent = Intent(appContext, CallRecordingForegroundService::class.java).apply {
                action = ACTION_START
                if (safeLabel != null) {
                    putExtra(EXTRA_CALL_LABEL, safeLabel)
                }
            }
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                serviceRequested.set(true)
                true
            } catch (_: SecurityException) {
                serviceRequested.set(false)
                false
            } catch (_: IllegalStateException) {
                serviceRequested.set(false)
                false
            } catch (_: RuntimeException) {
                serviceRequested.set(false)
                false
            }
        }

        /**
         * Transitions the active notification into the encryption/sealing state without
         * stopping the service.
         */
        fun updateSealing(context: Context): Boolean {
            if (!serviceRequested.get()) return false
            val appContext = context.applicationContext ?: context
            val intent = Intent(appContext, CallRecordingForegroundService::class.java).apply {
                action = ACTION_UPDATE_SEALING
            }
            return sendServiceCommand(appContext, intent)
        }

        /**
         * Updates the active notification to reflect whether sustained silence was detected.
         */
        fun updateSilenceWarning(context: Context, isSilent: Boolean): Boolean {
            if (!serviceRequested.get()) return false
            val appContext = context.applicationContext ?: context
            val intent = Intent(appContext, CallRecordingForegroundService::class.java).apply {
                action = ACTION_UPDATE_SILENCE_WARNING
                putExtra(EXTRA_SILENCE_WARNING, isSilent)
            }
            return sendServiceCommand(appContext, intent)
        }

        /**
         * Stops the foreground service after recording and encryption sealing complete.
         */
        fun stop(context: Context) {
            if (!serviceRequested.getAndSet(false)) return
            val appContext = context.applicationContext ?: context
            val intent = Intent(appContext, CallRecordingForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            val delivered = sendServiceCommand(appContext, intent)
            if (!delivered) {
                runCatching { appContext.stopService(intent) }
            }
        }

        private fun sendServiceCommand(context: Context, intent: Intent): Boolean = try {
            context.startService(intent) != null
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: RuntimeException) {
            false
        }

        private fun hasRecordAudioPermission(context: Context): Boolean =
            runCatching {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)

        private fun isRussianLocale(context: Context): Boolean {
            val locales = context.resources.configuration.locales
            val locale = if (locales.isEmpty) Locale.getDefault() else (locales[0] ?: Locale.getDefault())
            return locale.language.equals("ru", ignoreCase = true)
        }

        private fun localizedChannelDescription(context: Context): String =
            if (isRussianLocale(context)) {
                "Статус активной записи и шифрования вызова"
            } else {
                "Active call recording and encryption status"
            }

        private fun localizedRecordingSubtitle(context: Context): String =
            if (isRussianLocale(context)) {
                "Запись разговора"
            } else {
                "Call recording in progress"
            }

        private fun localizedSealingText(context: Context): String =
            if (isRussianLocale(context)) {
                "Шифрование и сохранение записи…"
            } else {
                "Encrypting and saving recording…"
            }

        private fun localizedSilenceWarningText(context: Context): String =
            if (isRussianLocale(context)) {
                "Тишина: проверьте звук или громкую связь"
            } else {
                "Silence detected — audio source may be muted"
            }
    }
}
