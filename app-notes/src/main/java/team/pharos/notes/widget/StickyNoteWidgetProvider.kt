package team.pharos.notes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.common.runCatchingCancellable
import team.pharos.notes.MainActivity
import team.pharos.notes.R
import team.pharos.notes.core.NoteItem
import team.pharos.notes.data.NotesRepository

class StickyNoteWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext ?: context
        val widgetIdsCopy = appWidgetIds.copyOf()
        val pendingResult = runCatching { goAsync() }.getOrNull()

        widgetScope.launch {
            try {
                val repository = NotesRepository(appContext)
                for (appWidgetId in widgetIdsCopy) {
                    runCatchingCancellable {
                        val note = resolveStickyNote(appContext, repository, appWidgetId)
                        updateWidget(appContext, appWidgetManager, appWidgetId, note)
                    }
                }
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext ?: context
        runCatching {
            val prefs = appContext.getSharedPreferences(WIDGET_PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit {
                for (appWidgetId in appWidgetIds) {
                    remove(stickyNotePrefKey(appWidgetId))
                }
            }
        }
    }

    companion object {
        private const val REQUEST_CODE_BASE = 10_000
        private const val REQUEST_CODE_STRIDE = 4
        private const val REQUEST_CODE_WIDGET_ID_MASK = 0xFFFF
        private const val STICKY_PREVIEW_MAX_LINES = 4
        private const val STICKY_PREVIEW_MAX_CHARS = 180

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun saveSelectedNoteId(context: Context, appWidgetId: Int, noteId: Long) {
            val appContext = context.applicationContext ?: context
            val prefs = appContext.getSharedPreferences(WIDGET_PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit {
                putLong(stickyNotePrefKey(appWidgetId), noteId)
            }
        }

        fun loadSelectedNoteId(context: Context, appWidgetId: Int): Long {
            val appContext = context.applicationContext ?: context
            val prefs = appContext.getSharedPreferences(WIDGET_PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getLong(stickyNotePrefKey(appWidgetId), STICKY_NOTE_ID_LATEST_PINNED)
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val appContext = context.applicationContext ?: context
            widgetScope.launch {
                runCatchingCancellable {
                    val repository = NotesRepository(appContext)
                    val note = resolveStickyNote(appContext, repository, appWidgetId)
                    updateWidget(appContext, appWidgetManager, appWidgetId, note)
                }
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            note: NoteItem?,
        ) {
            val appContext = context.applicationContext ?: context
            val views = RemoteViews(appContext.packageName, R.layout.widget_sticky_note)
            val requestCode = REQUEST_CODE_BASE +
                (appWidgetId and REQUEST_CODE_WIDGET_ID_MASK) * REQUEST_CODE_STRIDE

            if (note == null) {
                views.setInt(
                    android.R.id.background,
                    "setBackgroundColor",
                    COLOR_WIDGET_SURFACE_DEFAULT,
                )
                views.setInt(
                    R.id.widget_sticky_accent_bar,
                    "setBackgroundColor",
                    COLOR_WIDGET_ACCENT_AMBER,
                )
                views.setViewVisibility(R.id.widget_sticky_title, View.GONE)
                views.setViewVisibility(R.id.widget_sticky_body, View.GONE)
                views.setViewVisibility(R.id.widget_sticky_reminder_dot, View.GONE)
                views.setViewVisibility(R.id.widget_sticky_empty, View.VISIBLE)
                views.setTextViewText(
                    R.id.widget_sticky_empty,
                    appContext.getString(R.string.widget_empty_hint),
                )

                val fallbackIntent = createFallbackLaunchPendingIntent(appContext, requestCode)
                views.setOnClickPendingIntent(android.R.id.background, fallbackIntent)
                views.setOnClickPendingIntent(R.id.widget_sticky_content, fallbackIntent)
                views.setOnClickPendingIntent(R.id.widget_sticky_empty, fallbackIntent)
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            val isProtected = note.isLocked || note.hasEncryptedPayload
            val maskedLabel = appContext.getString(R.string.widget_locked_note_masked)
            val untitledLabel = appContext.getString(R.string.notes_list_untitled)
            val (displayTitle, displayPreview) = formatWidgetNotePreview(
                note = note,
                maskedLockedLabel = maskedLabel,
                untitledLabel = untitledLabel,
                maxLines = STICKY_PREVIEW_MAX_LINES,
                maxChars = STICKY_PREVIEW_MAX_CHARS,
            )

            val backgroundColor = blendSubtleStickyTint(
                baseColorArgb = COLOR_WIDGET_SURFACE_DEFAULT,
                noteColorArgb = note.colorArgb,
                isLocked = note.isLocked,
                hasEncryptedPayload = note.hasEncryptedPayload,
            )
            val accentBarColor = resolveWidgetAccentBarColor(
                noteColorArgb = note.colorArgb,
                isLocked = note.isLocked,
                hasEncryptedPayload = note.hasEncryptedPayload,
            )

            views.setInt(android.R.id.background, "setBackgroundColor", backgroundColor)
            views.setInt(R.id.widget_sticky_accent_bar, "setBackgroundColor", accentBarColor)
            views.setViewVisibility(R.id.widget_sticky_empty, View.GONE)
            views.setViewVisibility(R.id.widget_sticky_title, View.VISIBLE)
            views.setTextViewText(R.id.widget_sticky_title, displayTitle)
            views.setTextColor(
                R.id.widget_sticky_title,
                if (isProtected) COLOR_WIDGET_INK_SECONDARY else COLOR_WIDGET_INK_PRIMARY,
            )

            if (displayPreview.isNotEmpty()) {
                views.setTextViewText(R.id.widget_sticky_body, displayPreview)
                views.setViewVisibility(R.id.widget_sticky_body, View.VISIBLE)
            } else {
                views.setViewVisibility(R.id.widget_sticky_body, View.GONE)
            }

            val hasReminder = hasUpcomingWidgetReminder(note, System.currentTimeMillis())
            views.setViewVisibility(
                R.id.widget_sticky_reminder_dot,
                if (hasReminder) View.VISIBLE else View.GONE,
            )

            val openIntent = if (note.id > 0L) {
                createNoteOpenPendingIntent(appContext, requestCode, note.id)
            } else {
                createFallbackLaunchPendingIntent(appContext, requestCode)
            }
            views.setOnClickPendingIntent(android.R.id.background, openIntent)
            views.setOnClickPendingIntent(R.id.widget_sticky_content, openIntent)
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private suspend fun resolveStickyNote(
            context: Context,
            repository: NotesRepository,
            appWidgetId: Int,
        ): NoteItem? {
            val chosenId = loadSelectedNoteId(context, appWidgetId)
            if (chosenId > 0L) {
                val chosen = runCatchingCancellable { repository.getNoteById(chosenId) }.getOrNull()
                if (chosen != null && !chosen.isTrashed) {
                    return chosen
                }
            }
            return runCatchingCancellable { repository.getWidgetNotes(1).firstOrNull() }.getOrNull()
        }

        private fun createNoteOpenPendingIntent(
            context: Context,
            requestCode: Int,
            noteId: Long,
        ): PendingIntent {
            val uri = Uri.parse(buildNoteOpenUri(noteId))
            val intent = Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java).apply {
                `package` = context.packageName
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun createFallbackLaunchPendingIntent(
            context: Context,
            requestCode: Int,
        ): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                `package` = context.packageName
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
