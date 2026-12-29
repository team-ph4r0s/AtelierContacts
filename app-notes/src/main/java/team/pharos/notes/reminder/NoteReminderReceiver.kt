package team.pharos.notes.reminder

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.common.runCatchingCancellable
import team.pharos.notes.data.NotesRepository

class NoteReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val noteId = intent.getLongExtra(NoteReminderScheduler.EXTRA_NOTE_ID, -1L)
        if (noteId <= 0L) return

        val appContext = context.applicationContext
        val fallbackTitle = intent.getStringExtra(NoteReminderScheduler.EXTRA_NOTE_TITLE).orEmpty()
        val fallbackLocked = intent.getBooleanExtra(NoteReminderScheduler.EXTRA_IS_LOCKED, false)
        val notificationId = NoteReminderScheduler.notificationIdFor(noteId)

        when (action) {
            NoteReminderScheduler.ACTION_SHOW_REMINDER -> {
                handleShowReminder(
                    appContext = appContext,
                    noteId = noteId,
                    fallbackTitle = fallbackTitle,
                    fallbackLocked = fallbackLocked,
                )
            }
            NoteReminderScheduler.ACTION_SNOOZE_15M -> {
                runCatching {
                    NotificationManagerCompat.from(appContext).cancel(notificationId)
                }
                handleSnooze15m(
                    appContext = appContext,
                    noteId = noteId,
                    fallbackTitle = fallbackTitle,
                    fallbackLocked = fallbackLocked,
                )
            }
            NoteReminderScheduler.ACTION_DISMISS -> {
                runCatching {
                    NotificationManagerCompat.from(appContext).cancel(notificationId)
                }
            }
        }
    }

    private fun handleShowReminder(
        appContext: Context,
        noteId: Long,
        fallbackTitle: String,
        fallbackLocked: Boolean,
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                var effectiveTitle = fallbackTitle
                var effectiveLocked = fallbackLocked
                var shouldDisplay = true

                val lookup = runCatchingCancellable {
                    NotesRepository(appContext).getNoteById(noteId)
                }
                if (lookup.isSuccess) {
                    val note = lookup.getOrNull()
                    if (note == null || note.isTrashed || note.reminderAtMillis == null) {
                        shouldDisplay = false
                    } else {
                        effectiveLocked = note.isLocked || note.hasEncryptedPayload
                        effectiveTitle = if (effectiveLocked) "" else note.title
                    }
                }

                if (shouldDisplay) {
                    showReminderNotification(
                        context = appContext,
                        noteId = noteId,
                        rawTitle = effectiveTitle,
                        isLocked = effectiveLocked,
                    )
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun handleSnooze15m(
        appContext: Context,
        noteId: Long,
        fallbackTitle: String,
        fallbackLocked: Boolean,
    ) {
        val snoozedTriggerAt = NoteReminderScheduler.computeSnoozeTriggerMillis(
            nowMillis = System.currentTimeMillis(),
        )
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = NotesRepository(appContext)
                val existing = runCatchingCancellable {
                    repository.getNoteById(noteId)
                }.getOrNull()
                if (existing != null && existing.isTrashed) {
                    NoteReminderScheduler.cancelReminder(appContext, noteId)
                    return@launch
                }
                val effectiveLocked = if (existing != null) {
                    existing.isLocked || existing.hasEncryptedPayload
                } else {
                    fallbackLocked
                }
                val effectiveTitle = if (effectiveLocked) {
                    ""
                } else {
                    existing?.title ?: fallbackTitle
                }
                val scheduled = NoteReminderScheduler.scheduleReminder(
                    context = appContext,
                    noteId = noteId,
                    title = effectiveTitle,
                    triggerAtMillis = snoozedTriggerAt,
                    isLocked = effectiveLocked,
                )
                if (scheduled) {
                    runCatchingCancellable {
                        repository.updateReminder(noteId, snoozedTriggerAt)
                    }
                }
            } finally {
                pendingResult?.finish()
            }
        }
    }

    private fun showReminderNotification(
        context: Context,
        noteId: Long,
        rawTitle: String,
        isLocked: Boolean,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        NoteReminderScheduler.ensureNotificationChannel(context)
        val isRu = Locale.getDefault().language == "ru"
        val displayTitle = NoteReminderScheduler.resolveNotificationTitle(
            rawTitle = rawTitle,
            isLocked = isLocked,
            isRussian = isRu,
        )
        val contentText = when {
            isLocked && isRu -> "Откройте заметку и введите пароль"
            isLocked -> "Open note to unlock"
            isRu -> "Нажмите, чтобы открыть заметку"
            else -> "Tap to open note"
        }

        val openIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(NoteReminderScheduler.buildNoteOpenUri(noteId)),
        ).apply {
            setPackage(context.packageName)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NoteReminderScheduler.EXTRA_NOTE_ID, noteId)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            NoteReminderScheduler.requestCodeFor(noteId, NoteReminderScheduler.RC_OPEN_OFFSET),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val snoozeTitle = if (isLocked) {
            ""
        } else {
            rawTitle.take(NoteReminderScheduler.MAX_NOTIFICATION_TITLE_LENGTH)
        }
        val snoozeIntent = Intent(context, NoteReminderReceiver::class.java).apply {
            action = NoteReminderScheduler.ACTION_SNOOZE_15M
            putExtra(NoteReminderScheduler.EXTRA_NOTE_ID, noteId)
            putExtra(NoteReminderScheduler.EXTRA_NOTE_TITLE, snoozeTitle)
            putExtra(NoteReminderScheduler.EXTRA_IS_LOCKED, isLocked)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            NoteReminderScheduler.requestCodeFor(noteId, NoteReminderScheduler.RC_SNOOZE_15M_OFFSET),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val publicNotification = NotificationCompat.Builder(context, NoteReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(if (isRu) "Напоминание о заметке" else "Note reminder")
            .setContentText(
                if (isRu) "У вас есть запланированное напоминание" else "You have a scheduled note reminder",
            )
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notification = NotificationCompat.Builder(context, NoteReminderScheduler.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(displayTitle)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setAutoCancel(true)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(openPendingIntent)
            .addAction(0, if (isRu) "Открыть" else "Open", openPendingIntent)
            .addAction(0, if (isRu) "Отложить на 15 мин" else "Snooze 15m", snoozePendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(
                NoteReminderScheduler.notificationIdFor(noteId),
                notification,
            )
        } catch (_: SecurityException) {
            // Permission may have been revoked between check and notify.
        }
    }
}
