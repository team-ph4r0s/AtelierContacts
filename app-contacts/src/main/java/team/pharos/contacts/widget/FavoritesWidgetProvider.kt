package team.pharos.contacts.widget

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.Executors
import team.pharos.contacts.MainActivity
import team.pharos.contacts.R

class FavoritesWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val appContext = context.applicationContext ?: context
        val idsCopy = appWidgetIds.copyOf()
        val pendingResult = runCatching { goAsync() }.getOrNull()
        widgetExecutor.execute {
            try {
                for (appWidgetId in idsCopy) {
                    updateWidget(appContext, appWidgetManager, appWidgetId)
                }
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    companion object {
        const val EXTRA_CONTACT_ID = "team.pharos.contacts.EXTRA_CONTACT_ID"

        private val widgetExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-contacts-widget").apply { isDaemon = true }
        }

        private const val MAX_FAVORITES = 4
        private const val REQUEST_CODE_STRIDE = 100
        private const val REQUEST_CODE_HEADER = 0
        private const val REQUEST_CODE_ROW_BASE = 10

        private val ROW_CONTAINER_IDS = intArrayOf(
            R.id.widget_favorite_row_0,
            R.id.widget_favorite_row_1,
            R.id.widget_favorite_row_2,
            R.id.widget_favorite_row_3
        )
        private val ROW_INITIAL_IDS = intArrayOf(
            R.id.widget_favorite_initial_0,
            R.id.widget_favorite_initial_1,
            R.id.widget_favorite_initial_2,
            R.id.widget_favorite_initial_3
        )
        private val ROW_NAME_IDS = intArrayOf(
            R.id.widget_favorite_name_0,
            R.id.widget_favorite_name_1,
            R.id.widget_favorite_name_2,
            R.id.widget_favorite_name_3
        )

        private val CONTACTS_PROJECTION = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY
        )

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_favorites)
            val baseRequestCode = appWidgetId * REQUEST_CODE_STRIDE

            val openAppIntent = createOpenContactPendingIntent(
                context = context,
                requestCode = baseRequestCode + REQUEST_CODE_HEADER,
                contactId = null
            )
            views.setOnClickPendingIntent(R.id.widget_favorites_title, openAppIntent)

            if (!hasReadContactsPermission(context)) {
                showMessageState(views, context.getString(R.string.widget_permission_needed), openAppIntent)
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            when (val result = loadStarredContacts(context)) {
                FavoriteLoadResult.PermissionDenied -> {
                    showMessageState(views, context.getString(R.string.widget_permission_needed), openAppIntent)
                }

                is FavoriteLoadResult.Success -> {
                    if (result.contacts.isEmpty()) {
                        showMessageState(views, context.getString(R.string.widget_no_favorites), openAppIntent)
                    } else {
                        bindFavorites(context, views, result.contacts, baseRequestCode)
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun showMessageState(
            views: RemoteViews,
            message: String,
            clickIntent: PendingIntent
        ) {
            for (rowId in ROW_CONTAINER_IDS) {
                views.setViewVisibility(rowId, View.GONE)
            }
            views.setTextViewText(R.id.widget_favorites_empty, message)
            views.setViewVisibility(R.id.widget_favorites_empty, View.VISIBLE)
            views.setOnClickPendingIntent(R.id.widget_favorites_empty, clickIntent)
            views.setOnClickPendingIntent(android.R.id.background, clickIntent)
        }

        private fun bindFavorites(
            context: Context,
            views: RemoteViews,
            contacts: List<FavoriteContact>,
            baseRequestCode: Int
        ) {
            views.setViewVisibility(R.id.widget_favorites_empty, View.GONE)
            val unnamedLabel = context.getString(R.string.contacts_unnamed)

            for (index in ROW_CONTAINER_IDS.indices) {
                val contact = contacts.getOrNull(index)
                if (contact == null) {
                    views.setViewVisibility(ROW_CONTAINER_IDS[index], View.GONE)
                    continue
                }

                val label = contact.displayName.ifBlank { unnamedLabel }
                views.setTextViewText(ROW_INITIAL_IDS[index], extractInitial(label))
                views.setTextViewText(ROW_NAME_IDS[index], label)
                views.setViewVisibility(ROW_CONTAINER_IDS[index], View.VISIBLE)
                views.setOnClickPendingIntent(
                    ROW_CONTAINER_IDS[index],
                    createOpenContactPendingIntent(
                        context = context,
                        requestCode = baseRequestCode + REQUEST_CODE_ROW_BASE + index,
                        contactId = contact.id
                    )
                )
            }
        }

        private fun loadStarredContacts(context: Context): FavoriteLoadResult {
            val contacts = ArrayList<FavoriteContact>(MAX_FAVORITES)
            return try {
                val cursor = context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    CONTACTS_PROJECTION,
                    "${ContactsContract.Contacts.STARRED} = 1",
                    null,
                    "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC"
                )
                cursor?.use { c ->
                    val idIndex = c.getColumnIndex(ContactsContract.Contacts._ID)
                    val nameIndex = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                    if (idIndex < 0) return@use

                    while (c.moveToNext() && contacts.size < MAX_FAVORITES) {
                        val id = c.getLong(idIndex)
                        if (id <= 0L) continue
                        val name = if (nameIndex >= 0) {
                            sanitizeSingleLine(c.getString(nameIndex).orEmpty())
                        } else {
                            ""
                        }
                        contacts.add(FavoriteContact(id = id, displayName = name))
                    }
                }
                FavoriteLoadResult.Success(contacts)
            } catch (_: SecurityException) {
                FavoriteLoadResult.PermissionDenied
            } catch (_: Exception) {
                FavoriteLoadResult.Success(emptyList())
            }
        }
    }
}

internal data class FavoriteContact(
    val id: Long,
    val displayName: String
)

private sealed class FavoriteLoadResult {
    data class Success(val contacts: List<FavoriteContact>) : FavoriteLoadResult()
    data object PermissionDenied : FavoriteLoadResult()
}

internal fun hasReadContactsPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED
}

internal fun createOpenContactPendingIntent(
    context: Context,
    requestCode: Int,
    contactId: Long?
): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (contactId != null && contactId > 0L) {
            putExtra(FavoritesWidgetProvider.EXTRA_CONTACT_ID, contactId)
        }
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

internal fun extractInitial(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    val firstLetterIndex = trimmed.indexOfFirst { it.isLetterOrDigit() }
    val startIndex = if (firstLetterIndex >= 0) firstLetterIndex else 0
    val codePoint = trimmed.codePointAt(startIndex)
    return String(Character.toChars(codePoint)).uppercase(Locale.getDefault())
}

internal fun sanitizeSingleLine(raw: String): String {
    return buildString(raw.length) {
        for (ch in raw) {
            when {
                ch in '\u200B'..'\u200F' || ch == '\u061C' ||
                    ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069' ||
                    ch == '\uFEFF' || ch in '\u0080'..'\u009F' -> Unit
                ch < ' ' || ch == '\u007F' -> append(' ')
                else -> append(ch)
            }
        }
    }.trim()
}
