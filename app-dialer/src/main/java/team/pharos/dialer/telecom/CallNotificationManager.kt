package team.pharos.dialer.telecom

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import team.pharos.dialer.MainActivity
import team.pharos.dialer.R

/**
 * Builds and manages incoming and ongoing call notifications along with their channels.
 */
object CallNotificationManager {
    const val CHANNEL_INCOMING_CALL = "pharos_incoming_call"
    const val CHANNEL_ONGOING_CALL = "pharos_ongoing_call"

    const val NOTIFICATION_ID_INCOMING = 2101
    const val NOTIFICATION_ID_ONGOING = 2102

    const val ACTION_ANSWER = "team.pharos.dialer.action.ANSWER_CALL"
    const val ACTION_DECLINE = "team.pharos.dialer.action.DECLINE_CALL"
    const val ACTION_HANGUP = "team.pharos.dialer.action.HANGUP_CALL"
    const val ACTION_TOGGLE_MUTE = "team.pharos.dialer.action.TOGGLE_MUTE"
    const val EXTRA_CALL_ID = "team.pharos.dialer.extra.CALL_ID"

    private const val REQUEST_CODE_FULL_SCREEN = 2200
    private const val REQUEST_CODE_ANSWER = 2201
    private const val REQUEST_CODE_DECLINE = 2202
    private const val REQUEST_CODE_HANGUP = 2203
    private const val REQUEST_CODE_MUTE = 2204

    private val KNOWN_INCALL_ACTIVITY_CLASSES = listOf(
        "team.pharos.dialer.ui.InCallActivity",
        "team.pharos.dialer.InCallActivity"
    )

    fun ensureChannels(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
            // Telecom owns the ringtone and vibration streams; keeping this channel silent avoids double-ringing.
            val incomingChannel = NotificationChannel(
                CHANNEL_INCOMING_CALL,
                appContext.getString(R.string.call_notif_channel_incoming_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = appContext.getString(R.string.call_notif_channel_incoming_desc)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }

            val ongoingChannel = NotificationChannel(
                CHANNEL_ONGOING_CALL,
                appContext.getString(R.string.call_notif_channel_ongoing_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = appContext.getString(R.string.call_notif_channel_ongoing_desc)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }

            manager.createNotificationChannel(incomingChannel)
            manager.createNotificationChannel(ongoingChannel)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildIncomingNotification(
        context: Context,
        call: ActiveCallUi,
        fullScreenActivity: Class<*>? = null
    ): Notification {
        ensureChannels(context)
        val fullScreenPendingIntent = buildContentPendingIntent(context, fullScreenActivity)
        val answerIntent = buildActionPendingIntent(
            context = context,
            action = ACTION_ANSWER,
            callId = call.callId,
            requestCode = REQUEST_CODE_ANSWER
        )
        val declineIntent = buildActionPendingIntent(
            context = context,
            action = ACTION_DECLINE,
            callId = call.callId,
            requestCode = REQUEST_CODE_DECLINE
        )
        val title = resolveCallerTitle(context, call)
        val statusText = resolveIncomingSubtitle(context, call)

        return NotificationCompat.Builder(context, CHANNEL_INCOMING_CALL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(title)
            .setContentText(statusText)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                buildPublicRedactedNotification(
                    context = context,
                    channelId = CHANNEL_INCOMING_CALL,
                    smallIcon = android.R.drawable.sym_call_incoming,
                    textResId = R.string.call_notif_incoming
                )
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .setShowWhen(false)
            .setContentIntent(fullScreenPendingIntent)
            .setFullScreenIntent(fullScreenPendingIntent, true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.call_action_decline),
                declineIntent
            )
            .addAction(
                android.R.drawable.sym_call_incoming,
                context.getString(R.string.call_action_answer),
                answerIntent
            )
            .build()
    }

    fun buildOngoingNotification(
        context: Context,
        call: ActiveCallUi,
        isMuted: Boolean,
        fullScreenActivity: Class<*>? = null
    ): Notification {
        ensureChannels(context)
        val contentPendingIntent = buildContentPendingIntent(context, fullScreenActivity)
        val muteIntent = buildActionPendingIntent(
            context = context,
            action = ACTION_TOGGLE_MUTE,
            callId = call.callId,
            requestCode = REQUEST_CODE_MUTE
        )
        val hangupIntent = buildActionPendingIntent(
            context = context,
            action = ACTION_HANGUP,
            callId = call.callId,
            requestCode = REQUEST_CODE_HANGUP
        )
        val title = resolveCallerTitle(context, call)
        val statusText = resolveOngoingStatusText(context, call.status)
        val muteLabel = context.getString(
            if (isMuted) R.string.call_action_unmute else R.string.call_action_mute
        )
        val connectedAt = call.connectedAtMillis
        val showChronometer = call.status == CallStatus.ACTIVE && connectedAt != null && connectedAt > 0L

        return NotificationCompat.Builder(context, CHANNEL_ONGOING_CALL)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(title)
            .setContentText(statusText)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                buildPublicRedactedNotification(
                    context = context,
                    channelId = CHANNEL_ONGOING_CALL,
                    smallIcon = android.R.drawable.stat_sys_phone_call,
                    textResId = R.string.call_notif_ongoing
                )
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setUsesChronometer(showChronometer)
            .setShowWhen(showChronometer)
            .apply {
                if (showChronometer && connectedAt != null) {
                    setWhen(connectedAt)
                }
            }
            .setContentIntent(contentPendingIntent)
            .addAction(
                if (isMuted) android.R.drawable.stat_notify_call_mute else android.R.drawable.ic_btn_speak_now,
                muteLabel,
                muteIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.call_action_hangup),
                hangupIntent
            )
            .build()
    }

    fun updateForState(
        context: Context,
        state: CallUiState,
        fullScreenActivity: Class<*>? = null
    ) {
        val appContext = context.applicationContext ?: context
        ensureChannels(appContext)
        val manager = NotificationManagerCompat.from(appContext)
        val primary = state.primaryCall
        if (primary == null ||
            primary.status == CallStatus.IDLE ||
            primary.status == CallStatus.DISCONNECTING ||
            primary.status == CallStatus.DISCONNECTED
        ) {
            cancelAll(appContext)
            return
        }
        if (!canPostNotifications(appContext)) return

        try {
            if (primary.status == CallStatus.RINGING) {
                val notification = buildIncomingNotification(appContext, primary, fullScreenActivity)
                manager.cancel(NOTIFICATION_ID_ONGOING)
                notifySafely(appContext, manager, NOTIFICATION_ID_INCOMING, notification)
            } else {
                val notification = buildOngoingNotification(
                    context = appContext,
                    call = primary,
                    isMuted = state.isMuted,
                    fullScreenActivity = fullScreenActivity
                )
                manager.cancel(NOTIFICATION_ID_INCOMING)
                notifySafely(appContext, manager, NOTIFICATION_ID_ONGOING, notification)
            }
        } catch (_: SecurityException) {
            // Notification permission revoked between check and post.
        } catch (_: RuntimeException) {
            // Ignore platform notification dispatch failures.
        }
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(
        context: Context,
        manager: NotificationManagerCompat,
        notificationId: Int,
        notification: Notification
    ) {
        if (!canPostNotifications(context)) return
        manager.notify(notificationId, notification)
    }

    fun cancelAll(context: Context) {
        val appContext = context.applicationContext ?: context
        runCatching {
            val manager = NotificationManagerCompat.from(appContext)
            manager.cancel(NOTIFICATION_ID_INCOMING)
            manager.cancel(NOTIFICATION_ID_ONGOING)
        }
    }

    private fun buildContentPendingIntent(
        context: Context,
        targetActivity: Class<*>?
    ): PendingIntent {
        val resolvedClass = targetActivity ?: resolveInCallActivityClass() ?: MainActivity::class.java
        val intent = Intent(context, resolvedClass).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_NO_USER_ACTION
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_CODE_FULL_SCREEN,
            intent,
            pendingIntentFlags()
        )
    }

    private fun buildActionPendingIntent(
        context: Context,
        action: String,
        callId: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, CallNotificationReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_CALL_ID, callId)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            pendingIntentFlags()
        )
    }

    private fun resolveInCallActivityClass(): Class<*>? {
        for (className in KNOWN_INCALL_ACTIVITY_CLASSES) {
            val found = runCatching { Class.forName(className) }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun resolveCallerTitle(context: Context, call: ActiveCallUi): String =
        call.displayName.trim()
            .ifEmpty { call.number.trim() }
            .ifEmpty { context.getString(R.string.recents_unknown) }

    private fun resolveIncomingSubtitle(context: Context, call: ActiveCallUi): String {
        val base = context.getString(R.string.call_notif_incoming)
        val sim = call.simLabel?.trim().orEmpty()
        return if (sim.isNotEmpty()) "$base · $sim" else base
    }

    private fun resolveOngoingStatusText(context: Context, status: CallStatus): String =
        when (status) {
            CallStatus.DIALING,
            CallStatus.CONNECTING -> context.getString(R.string.call_status_dialing)
            CallStatus.HOLDING -> context.getString(R.string.call_status_holding)
            else -> context.getString(R.string.call_notif_ongoing)
        }

    private fun buildPublicRedactedNotification(
        context: Context,
        channelId: String,
        smallIcon: Int,
        textResId: Int
    ): Notification {
        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(smallIcon)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(context.getString(textResId))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun pendingIntentFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
}

/**
 * Handles call control actions triggered from incoming and ongoing call notifications.
 * Register in AndroidManifest.xml with android:exported="false".
 */
class CallNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val callId = intent.getStringExtra(CallNotificationManager.EXTRA_CALL_ID)
            ?.takeIf { it.isNotBlank() }

        runCatching {
            when (action) {
                CallNotificationManager.ACTION_ANSWER -> CallController.answer(callId)
                CallNotificationManager.ACTION_DECLINE -> CallController.reject(callId)
                CallNotificationManager.ACTION_HANGUP -> CallController.disconnect(callId)
                CallNotificationManager.ACTION_TOGGLE_MUTE -> {
                    val currentlyMuted = CallController.callState.value.isMuted
                    CallController.setMuted(!currentlyMuted)
                }
            }
        }
    }
}
