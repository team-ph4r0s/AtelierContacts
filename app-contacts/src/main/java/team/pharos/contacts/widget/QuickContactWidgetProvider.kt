package team.pharos.contacts.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.view.View
import android.widget.RemoteViews
import java.util.concurrent.Executors
import team.pharos.contacts.R

class QuickContactWidgetProvider : AppWidgetProvider() {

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
        private val widgetExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-quick-widget").apply { isDaemon = true }
        }
        private const val REQUEST_CODE_STRIDE = 100
        private const val REQUEST_CODE_OPEN = 0
        private const val REQUEST_CODE_CALL = 1

        private val CONTACT_PROJECTION = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.HAS_PHONE_NUMBER
        )

        private val PHONE_PROJECTION = arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_quick_contact)
            val baseRequestCode = appWidgetId * REQUEST_CODE_STRIDE
            val fallbackOpenIntent = createOpenContactPendingIntent(
                context = context,
                requestCode = baseRequestCode + REQUEST_CODE_OPEN,
                contactId = null
            )

            if (!hasReadContactsPermission(context)) {
                showMessageState(views, context.getString(R.string.widget_permission_needed), fallbackOpenIntent)
                appWidgetManager.updateAppWidget(appWidgetId, views)
                return
            }

            when (val result = loadTopStarredContact(context)) {
                QuickContactLoadResult.PermissionDenied -> {
                    showMessageState(views, context.getString(R.string.widget_permission_needed), fallbackOpenIntent)
                }

                is QuickContactLoadResult.Success -> {
                    val contact = result.contact
                    if (contact == null) {
                        showMessageState(views, context.getString(R.string.widget_no_favorites), fallbackOpenIntent)
                    } else {
                        bindContact(context, views, contact, baseRequestCode)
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
            views.setViewVisibility(R.id.widget_quick_content, View.GONE)
            views.setViewVisibility(R.id.widget_quick_call_button, View.GONE)
            views.setTextViewText(R.id.widget_quick_empty, message)
            views.setViewVisibility(R.id.widget_quick_empty, View.VISIBLE)
            views.setOnClickPendingIntent(android.R.id.background, clickIntent)
            views.setOnClickPendingIntent(R.id.widget_quick_empty, clickIntent)
        }

        private fun bindContact(
            context: Context,
            views: RemoteViews,
            contact: QuickContact,
            baseRequestCode: Int
        ) {
            val label = contact.displayName.ifBlank { context.getString(R.string.contacts_unnamed) }
            val openContactIntent = createOpenContactPendingIntent(
                context = context,
                requestCode = baseRequestCode + REQUEST_CODE_OPEN,
                contactId = contact.id
            )

            views.setViewVisibility(R.id.widget_quick_empty, View.GONE)
            views.setViewVisibility(R.id.widget_quick_content, View.VISIBLE)
            views.setTextViewText(R.id.widget_quick_initial, extractInitial(label))
            views.setTextViewText(R.id.widget_quick_name, label)
            views.setOnClickPendingIntent(android.R.id.background, openContactIntent)
            views.setOnClickPendingIntent(R.id.widget_quick_content, openContactIntent)

            val phone = contact.phoneNumber
            if (phone.isNullOrBlank()) {
                views.setViewVisibility(R.id.widget_quick_phone, View.GONE)
                views.setViewVisibility(R.id.widget_quick_call_button, View.GONE)
            } else {
                views.setTextViewText(R.id.widget_quick_phone, phone)
                views.setViewVisibility(R.id.widget_quick_phone, View.VISIBLE)
                views.setViewVisibility(R.id.widget_quick_call_button, View.VISIBLE)
                views.setOnClickPendingIntent(
                    R.id.widget_quick_call_button,
                    createDialPendingIntent(
                        context = context,
                        requestCode = baseRequestCode + REQUEST_CODE_CALL,
                        phoneNumber = phone
                    )
                )
            }
        }

        private fun createDialPendingIntent(
            context: Context,
            requestCode: Int,
            phoneNumber: String
        ): PendingIntent {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phoneNumber, null)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                dialIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun loadTopStarredContact(context: Context): QuickContactLoadResult {
            return try {
                val cursor = context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    CONTACT_PROJECTION,
                    "${ContactsContract.Contacts.STARRED} = 1",
                    null,
                    "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC"
                )

                val top = cursor?.use { c ->
                    val idIndex = c.getColumnIndex(ContactsContract.Contacts._ID)
                    val nameIndex = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                    val hasPhoneIndex = c.getColumnIndex(ContactsContract.Contacts.HAS_PHONE_NUMBER)
                    if (idIndex < 0) return@use null

                    var found: Triple<Long, String, Boolean>? = null
                    while (c.moveToNext()) {
                        val id = c.getLong(idIndex)
                        if (id <= 0L) continue
                        val name = if (nameIndex >= 0) {
                            sanitizeSingleLine(c.getString(nameIndex).orEmpty())
                        } else {
                            ""
                        }
                        val hasPhone = hasPhoneIndex >= 0 && c.getInt(hasPhoneIndex) > 0
                        found = Triple(id, name, hasPhone)
                        break
                    }
                    found
                } ?: return QuickContactLoadResult.Success(null)

                val phoneNumber = if (top.third) {
                    loadPrimaryPhone(context, top.first)
                } else {
                    null
                }

                QuickContactLoadResult.Success(
                    QuickContact(
                        id = top.first,
                        displayName = top.second,
                        phoneNumber = phoneNumber
                    )
                )
            } catch (_: SecurityException) {
                QuickContactLoadResult.PermissionDenied
            } catch (_: Exception) {
                QuickContactLoadResult.Success(null)
            }
        }

        private fun loadPrimaryPhone(context: Context, contactId: Long): String? {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                PHONE_PROJECTION,
                "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, " +
                    "${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC"
            )
            return cursor?.use { c ->
                val numberIndex = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (numberIndex < 0) return@use null
                var found: String? = null
                while (c.moveToNext()) {
                    val candidate = sanitizeSingleLine(c.getString(numberIndex).orEmpty())
                    if (candidate.isNotEmpty()) {
                        found = candidate
                        break
                    }
                }
                found
            }
        }
    }
}

private data class QuickContact(
    val id: Long,
    val displayName: String,
    val phoneNumber: String?
)

private sealed class QuickContactLoadResult {
    data class Success(val contact: QuickContact?) : QuickContactLoadResult()
    data object PermissionDenied : QuickContactLoadResult()
}
