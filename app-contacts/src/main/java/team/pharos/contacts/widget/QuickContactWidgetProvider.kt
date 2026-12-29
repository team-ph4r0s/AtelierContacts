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
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R

class QuickContactWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext ?: context
        val idsCopy = appWidgetIds.copyOf()
        val pendingResult = runCatching { goAsync() }.getOrNull()
        try {
            widgetExecutor.execute {
                try {
                    for (appWidgetId in idsCopy) {
                        runCatching {
                            updateWidget(appContext, appWidgetManager, appWidgetId)
                        }
                    }
                } finally {
                    runCatching { pendingResult?.finish() }
                }
            }
        } catch (_: Throwable) {
            runCatching { pendingResult?.finish() }
        }
    }

    companion object {
        private val widgetExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pharos-quick-widget").apply { isDaemon = true }
        }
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
            val fallbackOpenIntent = createOpenContactPendingIntent(
                context = context,
                requestCode = widgetRequestCode(appWidgetId, REQUEST_CODE_OPEN),
                contactId = null
            )

            if (!hasReadContactsPermission(context)) {
                showMessageState(views, context.getString(R.string.widget_permission_needed), fallbackOpenIntent)
                runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
                return
            }

            when (val result = loadTopStarredContact(context)) {
                QuickContactLoadResult.PermissionDenied -> {
                    showMessageState(views, context.getString(R.string.widget_permission_needed), fallbackOpenIntent)
                }

                is QuickContactLoadResult.Success -> {
                    val contact = result.contact
                    if (contact == null || contact.id <= 0L) {
                        showMessageState(views, context.getString(R.string.widget_no_favorites), fallbackOpenIntent)
                    } else {
                        bindContact(context, views, contact, appWidgetId)
                    }
                }
            }

            runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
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
            views.setOnClickPendingIntent(R.id.widget_quick_title, clickIntent)
            views.setOnClickPendingIntent(R.id.widget_quick_empty, clickIntent)
        }

        private fun bindContact(
            context: Context,
            views: RemoteViews,
            contact: QuickContact,
            appWidgetId: Int
        ) {
            val label = contact.displayName.ifBlank { context.getString(R.string.contacts_unnamed) }
            val openContactIntent = createOpenContactPendingIntent(
                context = context,
                requestCode = widgetRequestCode(appWidgetId, REQUEST_CODE_OPEN),
                contactId = contact.id
            )

            views.setViewVisibility(R.id.widget_quick_empty, View.GONE)
            views.setViewVisibility(R.id.widget_quick_content, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_quick_initial,
                extractWidgetDisplayInitials(label, maxChars = 2)
            )
            views.setTextViewText(R.id.widget_quick_name, label)
            views.setOnClickPendingIntent(android.R.id.background, openContactIntent)
            views.setOnClickPendingIntent(R.id.widget_quick_title, openContactIntent)
            views.setOnClickPendingIntent(R.id.widget_quick_content, openContactIntent)

            val rawPhone = contact.phoneNumber.orEmpty()
            val formattedPhone = formatWidgetPhoneDisplay(rawPhone)
            val dialUri = buildWidgetDialUri(rawPhone)

            if (formattedPhone.isEmpty()) {
                views.setViewVisibility(R.id.widget_quick_phone, View.GONE)
                views.setViewVisibility(R.id.widget_quick_call_button, View.GONE)
            } else {
                views.setTextViewText(R.id.widget_quick_phone, formattedPhone)
                views.setViewVisibility(R.id.widget_quick_phone, View.VISIBLE)
                if (dialUri != null) {
                    views.setViewVisibility(R.id.widget_quick_call_button, View.VISIBLE)
                    views.setOnClickPendingIntent(
                        R.id.widget_quick_call_button,
                        createDialPendingIntent(
                            context = context,
                            requestCode = widgetRequestCode(appWidgetId, REQUEST_CODE_CALL),
                            dialUri = dialUri
                        )
                    )
                } else {
                    views.setViewVisibility(R.id.widget_quick_call_button, View.GONE)
                }
            }
        }

        private fun createDialPendingIntent(
            context: Context,
            requestCode: Int,
            dialUri: String
        ): PendingIntent {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse(dialUri)).apply {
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
            return try {
                val cursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    PHONE_PROJECTION,
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(contactId.toString()),
                    "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, " +
                        "${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC"
                )
                cursor?.use { c ->
                    val numberIndex = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    if (numberIndex < 0) return@use null
                    var found: String? = null
                    while (c.moveToNext()) {
                        val candidate = sanitizeSingleLine(
                            c.getString(numberIndex).orEmpty(),
                            maxLength = WIDGET_MAX_RAW_PHONE_LENGTH
                        )
                        if (candidate.isNotEmpty()) {
                            found = candidate
                            break
                        }
                    }
                    found
                }
            } catch (e: SecurityException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
}

internal const val WIDGET_MAX_PHONE_LENGTH = 32
private const val WIDGET_MAX_RAW_PHONE_LENGTH = 64

/**
 * Formats a contact phone number for display inside home-screen widgets.
 */
internal fun formatWidgetPhoneDisplay(rawPhone: String): String {
    val cleaned = sanitizeSingleLine(rawPhone, maxLength = WIDGET_MAX_RAW_PHONE_LENGTH)
    if (cleaned.isEmpty()) return ""
    return PhoneNormalizer.format(cleaned).take(WIDGET_MAX_LABEL_LENGTH)
}

/**
 * Builds a validated `tel:` URI for safe widget dialing, rejecting USSD/MMI and DTMF injections.
 */
internal fun buildWidgetDialUri(rawPhone: String): String? {
    val cleaned = sanitizeSingleLine(rawPhone, maxLength = WIDGET_MAX_RAW_PHONE_LENGTH)
    if (cleaned.isEmpty()) return null
    if (cleaned.any { it == '*' || it == '#' || it == ';' || it == ',' }) return null

    val base = PhoneNormalizer.stripExtension(cleaned)
    val normalized = PhoneNormalizer.normalize(base)
    if (normalized != null) {
        return if (normalized.length <= WIDGET_MAX_PHONE_LENGTH) "tel:$normalized" else null
    }

    if (base.any(Char::isLetter)) return null
    val digits = base.filter(Char::isDigit)
    if (digits.isEmpty()) return null
    val dialTarget = if (base.trimStart().startsWith('+') && !digits.startsWith('0')) {
        "+$digits"
    } else {
        digits
    }
    if (dialTarget.length > WIDGET_MAX_PHONE_LENGTH) return null
    return "tel:$dialTarget"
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
