package team.pharos.notes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import team.pharos.common.runCatchingCancellable
import team.pharos.notes.MainActivity
import team.pharos.notes.R
import team.pharos.notes.core.NoteItem
import team.pharos.notes.data.NotesRepository

class PinnedNotesWidgetProvider : AppWidgetProvider() {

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
                val notes = runCatchingCancellable {
                    repository.getWidgetNotes(MAX_WIDGET_ROWS)
                }.getOrDefault(emptyList())
                for (appWidgetId in widgetIdsCopy) {
                    updateWidget(appContext, appWidgetManager, appWidgetId, notes)
                }
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    companion object {
        private const val MAX_WIDGET_ROWS = 5
        private const val ROW_PREVIEW_MAX_LINES = 1
        private const val ROW_PREVIEW_MAX_CHARS = 90
        private const val REQUEST_CODE_BASE = 200_000
        private const val REQUEST_CODE_STRIDE = 16
        private const val REQUEST_CODE_WIDGET_ID_MASK = 0xFFFF
        private const val REQUEST_CODE_HEADER = 0
        private const val REQUEST_CODE_NEW_NOTE = 1
        private const val REQUEST_CODE_NEW_CHECKLIST = 2
        private const val REQUEST_CODE_ROW_BASE = 4

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        private val ROW_CONTAINER_IDS = intArrayOf(
            R.id.widget_pinned_row_1,
            R.id.widget_pinned_row_2,
            R.id.widget_pinned_row_3,
            R.id.widget_pinned_row_4,
            R.id.widget_pinned_row_5,
        )
        private val ROW_BAR_IDS = intArrayOf(
            R.id.widget_pinned_bar_1,
            R.id.widget_pinned_bar_2,
            R.id.widget_pinned_bar_3,
            R.id.widget_pinned_bar_4,
            R.id.widget_pinned_bar_5,
        )
        private val ROW_TITLE_IDS = intArrayOf(
            R.id.widget_pinned_title_1,
            R.id.widget_pinned_title_2,
            R.id.widget_pinned_title_3,
            R.id.widget_pinned_title_4,
            R.id.widget_pinned_title_5,
        )
        private val ROW_PREVIEW_IDS = intArrayOf(
            R.id.widget_pinned_preview_1,
            R.id.widget_pinned_preview_2,
            R.id.widget_pinned_preview_3,
            R.id.widget_pinned_preview_4,
            R.id.widget_pinned_preview_5,
        )
        private val ROW_REMINDER_IDS = intArrayOf(
            R.id.widget_pinned_reminder_1,
            R.id.widget_pinned_reminder_2,
            R.id.widget_pinned_reminder_3,
            R.id.widget_pinned_reminder_4,
            R.id.widget_pinned_reminder_5,
        )

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            notes: List<NoteItem>,
        ) {
            val appContext = context.applicationContext ?: context
            val views = RemoteViews(appContext.packageName, R.layout.widget_pinned_notes)
            val baseRequestCode = REQUEST_CODE_BASE +
                (appWidgetId and REQUEST_CODE_WIDGET_ID_MASK) * REQUEST_CODE_STRIDE

            val openAppIntent = createLaunchAppPendingIntent(
                context = appContext,
                requestCode = baseRequestCode + REQUEST_CODE_HEADER,
            )
            val newNoteIntent = createDeepLinkPendingIntent(
                context = appContext,
                requestCode = baseRequestCode + REQUEST_CODE_NEW_NOTE,
                uriString = buildQuickCreateUri(QUICK_CREATE_MODE_NOTE),
            )
            val newChecklistIntent = createDeepLinkPendingIntent(
                context = appContext,
                requestCode = baseRequestCode + REQUEST_CODE_NEW_CHECKLIST,
                uriString = buildQuickCreateUri(QUICK_CREATE_MODE_CHECKLIST),
            )

            views.setOnClickPendingIntent(android.R.id.background, openAppIntent)
            views.setOnClickPendingIntent(R.id.widget_pinned_title_row, openAppIntent)
            views.setOnClickPendingIntent(R.id.widget_pinned_btn_new_note, newNoteIntent)
            views.setOnClickPendingIntent(R.id.widget_pinned_btn_new_checklist, newChecklistIntent)

            val visibleNotes = notes.take(MAX_WIDGET_ROWS)
            if (visibleNotes.isEmpty()) {
                views.setViewVisibility(R.id.widget_pinned_count, View.GONE)
                views.setViewVisibility(R.id.widget_pinned_empty, View.VISIBLE)
                views.setOnClickPendingIntent(R.id.widget_pinned_empty, openAppIntent)
                for (rowId in ROW_CONTAINER_IDS) {
                    views.setViewVisibility(rowId, View.GONE)
                }
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            views.setViewVisibility(R.id.widget_pinned_empty, View.GONE)
            views.setTextViewText(R.id.widget_pinned_count, visibleNotes.size.toString())
            views.setViewVisibility(R.id.widget_pinned_count, View.VISIBLE)

            val maskedLabel = appContext.getString(R.string.widget_locked_note_masked)
            val untitledLabel = appContext.getString(R.string.notes_list_untitled)
            val nowMillis = System.currentTimeMillis()

            for (index in ROW_CONTAINER_IDS.indices) {
                val note = visibleNotes.getOrNull(index)
                if (note == null) {
                    views.setViewVisibility(ROW_CONTAINER_IDS[index], View.GONE)
                    continue
                }

                val isProtected = note.isLocked || note.hasEncryptedPayload
                val (displayTitle, rawPreview) = formatWidgetNotePreview(
                    note = note,
                    maskedLockedLabel = maskedLabel,
                    untitledLabel = untitledLabel,
                    maxLines = ROW_PREVIEW_MAX_LINES,
                    maxChars = ROW_PREVIEW_MAX_CHARS,
                )
                val singleLinePreview = rawPreview.replace('\n', ' ').trim()
                val barColor = resolveWidgetAccentBarColor(
                    noteColorArgb = note.colorArgb,
                    isLocked = note.isLocked,
                    hasEncryptedPayload = note.hasEncryptedPayload,
                )

                views.setInt(ROW_BAR_IDS[index], "setBackgroundColor", barColor)
                views.setTextViewText(ROW_TITLE_IDS[index], displayTitle)
                views.setTextColor(
                    ROW_TITLE_IDS[index],
                    if (isProtected) COLOR_WIDGET_INK_SECONDARY else COLOR_WIDGET_INK_PRIMARY,
                )

                if (singleLinePreview.isNotEmpty()) {
                    views.setTextViewText(ROW_PREVIEW_IDS[index], singleLinePreview)
                    views.setViewVisibility(ROW_PREVIEW_IDS[index], View.VISIBLE)
                } else {
                    views.setViewVisibility(ROW_PREVIEW_IDS[index], View.GONE)
                }

                val hasReminder = hasUpcomingWidgetReminder(note, nowMillis)
                views.setViewVisibility(
                    ROW_REMINDER_IDS[index],
                    if (hasReminder) View.VISIBLE else View.GONE,
                )
                views.setViewVisibility(ROW_CONTAINER_IDS[index], View.VISIBLE)

                val rowIntent = if (note.id > 0L) {
                    createDeepLinkPendingIntent(
                        context = appContext,
                        requestCode = baseRequestCode + REQUEST_CODE_ROW_BASE + index,
                        uriString = buildNoteOpenUri(note.id),
                    )
                } else {
                    openAppIntent
                }
                views.setOnClickPendingIntent(ROW_CONTAINER_IDS[index], rowIntent)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun createDeepLinkPendingIntent(
            context: Context,
            requestCode: Int,
            uriString: String,
        ): PendingIntent {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse(uriString),
                context,
                MainActivity::class.java,
            ).apply {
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

        private fun createLaunchAppPendingIntent(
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
