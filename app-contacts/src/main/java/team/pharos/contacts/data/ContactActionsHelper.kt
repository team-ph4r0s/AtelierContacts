package team.pharos.contacts.data

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.io.File
import java.io.FileOutputStream
import java.net.IDN
import java.net.URI
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.contacts.R
import team.pharos.interop.MAX_PARAM_LENGTH
import team.pharos.interop.MAX_URI_LENGTH
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser
import team.pharos.interop.PharosInteropRouter

object ContactActionsHelper {
    const val SHARE_CACHE_DIR = "shared"
    const val SHARED_CACHE_MAX_AGE_MS = 5L * 60L * 1000L

    internal const val MAX_INTEROP_URI_LENGTH = MAX_URI_LENGTH
    internal const val MAX_INTEROP_PHONE_LENGTH = 32
    internal const val MAX_INTEROP_NAME_LENGTH = 120
    internal const val MAX_INTEROP_EMAIL_LENGTH = 254
    internal const val MAX_INTEROP_EMAIL_LOCAL_LENGTH = 64
    internal const val MAX_INTEROP_ADDRESS_LENGTH = 200
    internal const val MAX_INTEROP_NOTE_LENGTH = 1_000
    internal const val MAX_INTEROP_SMS_BODY_LENGTH = 400
    internal const val MAX_INTEROP_WEBSITE_LENGTH = 2_048
    internal const val MAX_INTEROP_LABEL_LENGTH = 48
    internal const val MAX_INTEROP_CONTACT_REF_LENGTH = 128
    internal const val MAX_CLIPBOARD_TEXT_LENGTH = 16_384
    internal const val MAX_RAW_INTEROP_SCAN_CHARS = 32_768

    private val sharedCacheCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val MAX_FILE_NAME_LENGTH = 48
    private const val MAX_QR_VCARD_BYTES = 400
    private const val MAX_SHORTCUT_SHORT_LABEL_LENGTH = 25
    private const val MIN_NOTE_CHUNK_BYTES = 8
    private const val FALLBACK_CONTACT_LABEL = "Contact"
    private const val FALLBACK_FILE_NAME = "file"
    private const val UTF8 = "UTF-8"
    private const val GEO_URI_PREFIX = "geo:0,0?q="
    private const val NOTES_NEW_URI_PREFIX_LEN = 18
    private const val CALENDAR_NEW_URI_PREFIX_LEN = 21
    private const val MESSAGES_COMPOSE_URI_PREFIX_LEN = 25
    private const val NOTE_TITLE_ENCODED_BUDGET = 180
    private const val NOTE_CONTACT_REF_ENCODED_BUDGET = 96
    private const val NOTE_LABEL_ENCODED_BUDGET = 72
    private const val NOTE_TAGS_ENCODED_BUDGET = 96
    private const val MIN_CALENDAR_FALLBACK_EPOCH_DAY = -719_162L
    private const val MAX_CALENDAR_FALLBACK_EPOCH_DAY = 2_932_896L

    private const val VCARD_HEADER = "BEGIN:VCARD\r\nVERSION:3.0\r\n"
    private const val VCARD_FOOTER = "END:VCARD\r\n"

    private val ALLOWED_WEB_SCHEMES = setOf("http", "https")
    private val ALLOWED_RINGTONE_SCHEMES = setOf("content", "android.resource")
    private val FORBIDDEN_EMAIL_CHARS = setOf(
        '?', '&', '#', ',', ';', '<', '>', '"', '\'', '\\', '/', ':', '(', ')', '[', ']'
    )
    private val SCHEME_PREFIX_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val HOST_PORT_SUFFIX_REGEX = Regex("^\\d{1,5}([/?#].*)?$")
    private val REPEATED_DOTS_REGEX = Regex("\\.{2,}")
    private val REPEATED_UNDERSCORES_REGEX = Regex("_{2,}")
    private val RESERVED_FILE_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    fun dial(context: Context, phone: String): Boolean {
        val safePhone = sanitizeInteropPhone(phone) ?: return false
        val callUri = buildSafeCallUri(safePhone) ?: return false
        val openedPharos = runCatching {
            PharosInteropRouter.open(context, PharosDeepLink.DialNumber(phone = safePhone))
        }.getOrDefault(false)
        if (openedPharos) return true
        val fallbackIntent = Intent(Intent.ACTION_DIAL, Uri.parse(callUri))
        return startIntentSafely(context, fallbackIntent)
    }

    fun openCallRecordings(context: Context, phone: String): Boolean {
        val safePhone = sanitizeInteropPhone(phone) ?: return false
        val link = PharosDeepLink.OpenRecordings(filterPhone = safePhone)
        return runCatching {
            PharosInteropRouter.open(context, link)
        }.getOrDefault(false)
    }

    fun sendSms(context: Context, phone: String): Boolean {
        val safePhone = sanitizeInteropPhone(phone) ?: return false
        val smsUri = buildSafeSmsUri(safePhone) ?: return false
        val openedPharos = runCatching {
            PharosInteropRouter.open(context, PharosDeepLink.OpenSmsThread(phoneOrThreadId = safePhone))
        }.getOrDefault(false)
        if (openedPharos) return true
        val fallbackIntent = Intent(Intent.ACTION_SENDTO, Uri.parse(smsUri))
        return startIntentSafely(context, fallbackIntent)
    }

    fun composeSms(context: Context, phone: String, body: String? = null): Boolean {
        val safePhone = sanitizeInteropPhone(phone) ?: return false
        val smsUri = buildSafeSmsUri(safePhone) ?: return false
        val link = buildSafeComposeSmsLink(phone = safePhone, body = body)
        if (link != null) {
            val openedPharos = runCatching {
                PharosInteropRouter.open(context, link)
            }.getOrDefault(false)
            if (openedPharos) return true
        }
        val safeFallbackBody = sanitizeInteropText(
            raw = body,
            maxChars = MAX_INTEROP_SMS_BODY_LENGTH,
            allowMultiline = true
        )
        val fallbackIntent = Intent(Intent.ACTION_SENDTO, Uri.parse(smsUri)).apply {
            if (!safeFallbackBody.isNullOrEmpty()) {
                putExtra("sms_body", safeFallbackBody)
            }
        }
        return startIntentSafely(context, fallbackIntent)
    }

    fun createNoteForContact(
        context: Context,
        title: String?,
        body: String? = null,
        tags: String? = null,
        label: String? = null,
        contactRef: String? = null,
        fallbackToShare: Boolean = false
    ): Boolean {
        val link = buildSafeCreateNoteLink(
            title = title,
            body = body,
            tags = tags,
            label = label,
            contactRef = contactRef
        ) ?: return false
        val openedPharos = runCatching {
            PharosInteropRouter.open(context, link)
        }.getOrDefault(false)
        if (openedPharos) return true
        if (!fallbackToShare) return false

        val safeTitle = sanitizeInteropText(title, maxChars = MAX_INTEROP_NAME_LENGTH, allowMultiline = false)
        val safeBody = sanitizeInteropText(body, maxChars = MAX_INTEROP_NOTE_LENGTH, allowMultiline = true)
        val sharePayload = listOfNotNull(safeTitle, safeBody).joinToString("\n\n")
        if (sharePayload.isBlank()) return false
        val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, sharePayload)
            safeTitle?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        }
        val chooser = Intent.createChooser(fallbackIntent, safeTitle)
        return startIntentSafely(context, chooser)
    }

    fun createCalendarEvent(
        context: Context,
        title: String?,
        epochDay: Long? = null
    ): Boolean {
        val link = buildSafeCreateCalendarEventLink(title = title, epochDay = epochDay) ?: return false
        val openedPharos = runCatching {
            PharosInteropRouter.open(context, link)
        }.getOrDefault(false)
        if (openedPharos) return true

        val fallbackIntent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            link.title?.let { putExtra(CalendarContract.Events.TITLE, it) }
            if (epochDay != null && epochDay in MIN_CALENDAR_FALLBACK_EPOCH_DAY..MAX_CALENDAR_FALLBACK_EPOCH_DAY) {
                runCatching {
                    val startDate = LocalDate.ofEpochDay(epochDay)
                    val startMs = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    val endMs = startDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
                    putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                }
            }
        }
        return startIntentSafely(context, fallbackIntent)
    }

    fun sendEmail(context: Context, email: String): Boolean {
        val mailtoUri = buildSafeMailtoUri(email) ?: return false
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse(mailtoUri))
        return startIntentSafely(context, intent)
    }

    fun openMaps(context: Context, address: String): Boolean {
        val geoUri = buildSafeGeoUri(address) ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(geoUri))
        return startIntentSafely(context, intent)
    }

    fun openWebsite(context: Context, url: String): Boolean {
        val safeUri = parseSafeWebUri(url) ?: return false
        val intent = Intent(Intent.ACTION_VIEW, safeUri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        return startIntentSafely(context, intent)
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        runCatching {
            val safeText = sanitizeInteropText(
                raw = text,
                maxChars = MAX_CLIPBOARD_TEXT_LENGTH,
                allowMultiline = true
            ) ?: return@runCatching
            val safeLabel = sanitizeInteropText(
                raw = label,
                maxChars = MAX_INTEROP_NAME_LENGTH,
                allowMultiline = false
            ) ?: FALLBACK_CONTACT_LABEL
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@runCatching
            val clip = ClipData.newPlainText(safeLabel, safeText).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
            }
            clipboard.setPrimaryClip(clip)
        }
    }

    fun buildShareableText(contact: ContactRecord, context: Context? = null): String {
        val lines = mutableListOf<String>()

        val name = sanitizeInteropText(
            raw = contact.displayName,
            maxChars = MAX_INTEROP_NAME_LENGTH,
            allowMultiline = false
        )
        if (name != null) {
            lines.add(name)
        }

        val roleParts = listOfNotNull(
            sanitizeInteropText(contact.title, maxChars = MAX_INTEROP_NAME_LENGTH, allowMultiline = false),
            sanitizeInteropText(contact.organization, maxChars = MAX_INTEROP_NAME_LENGTH, allowMultiline = false)
        )
        if (roleParts.isNotEmpty()) {
            lines.add(roleParts.joinToString(", "))
        }

        val phoneLabel = context?.getString(R.string.editor_phone_label) ?: "Phone"
        val emailLabel = context?.getString(R.string.editor_email_label) ?: "Email"
        val addressLabel = context?.getString(R.string.editor_address_label) ?: "Address"
        val websiteLabel = context?.getString(R.string.editor_website_label) ?: "Website"
        val noteLabel = context?.getString(R.string.editor_note_label) ?: "Note"

        val phones = contact.effectivePhones()
            .mapNotNull { sanitizeInteropText(it.number, maxChars = MAX_INTEROP_PHONE_LENGTH * 2, allowMultiline = false) }
            .distinct()
        phones.forEach { phone -> lines.add("$phoneLabel: $phone") }

        val emails = contact.effectiveEmails()
            .mapNotNull { sanitizeInteropText(it.address, maxChars = MAX_INTEROP_EMAIL_LENGTH, allowMultiline = false) }
            .distinct()
        emails.forEach { email -> lines.add("$emailLabel: $email") }

        val addresses = contact.addresses
            .mapNotNull { sanitizeInteropText(it.formatted, maxChars = MAX_INTEROP_ADDRESS_LENGTH, allowMultiline = false) }
            .distinct()
        addresses.forEach { address -> lines.add("$addressLabel: $address") }

        val websites = contact.websites
            .mapNotNull { sanitizeInteropText(it, maxChars = MAX_INTEROP_WEBSITE_LENGTH, allowMultiline = false) }
            .distinct()
        websites.forEach { website -> lines.add("$websiteLabel: $website") }

        val note = sanitizeInteropText(
            raw = contact.note,
            maxChars = MAX_INTEROP_NOTE_LENGTH,
            allowMultiline = true
        )
        if (note != null) {
            lines.add("$noteLabel: $note")
        }

        return lines.joinToString("\n")
    }

    fun buildCompactQrVCard(contact: ContactRecord): String {
        val footerBytes = VCARD_FOOTER.toByteArray(Charsets.UTF_8).size
        val baseFnPrefix = "FN:"
        val lineEnd = "\r\n"
        val overheadBytes = VCARD_HEADER.toByteArray(Charsets.UTF_8).size +
            baseFnPrefix.toByteArray(Charsets.UTF_8).size +
            lineEnd.toByteArray(Charsets.UTF_8).size +
            footerBytes

        val safeNameRaw = escapeVCardValue(contact.displayName).ifBlank { FALLBACK_CONTACT_LABEL }
        val maxNameBytes = (MAX_QR_VCARD_BYTES - overheadBytes).coerceAtLeast(0)
        val safeName = truncateToUtf8Bytes(safeNameRaw, maxNameBytes)

        val builder = StringBuilder(VCARD_HEADER)
        builder.append(baseFnPrefix).append(safeName).append(lineEnd)
        var usedBytes = builder.toString().toByteArray(Charsets.UTF_8).size

        fun tryAppendLine(prefix: String, value: String): Boolean {
            if (value.isBlank()) return false
            val line = "$prefix$value$lineEnd"
            val lineBytes = line.toByteArray(Charsets.UTF_8).size
            if (usedBytes + lineBytes + footerBytes > MAX_QR_VCARD_BYTES) return false
            builder.append(line)
            usedBytes += lineBytes
            return true
        }

        val phones = contact.effectivePhones()
            .map { PhoneNormalizer.normalize(it.number) ?: it.number.trim() }
            .map(::escapeVCardValue)
            .filter(String::isNotEmpty)
            .distinct()
        phones.forEach { phone -> tryAppendLine("TEL:", phone) }

        val emails = contact.effectiveEmails()
            .map { escapeVCardValue(it.address) }
            .filter(String::isNotEmpty)
            .distinct()
        emails.forEach { email -> tryAppendLine("EMAIL:", email) }

        val organization = escapeVCardValue(contact.organization)
        if (organization.isNotEmpty()) {
            tryAppendLine("ORG:", organization)
        }

        val title = escapeVCardValue(contact.title)
        if (title.isNotEmpty()) {
            tryAppendLine("TITLE:", title)
        }

        val website = contact.websites
            .map { stripControlAndBidiChars(it).trim() }
            .firstOrNull(String::isNotEmpty)
        if (website != null) {
            tryAppendLine("URL:", website)
        }

        val note = escapeVCardValue(contact.note)
        if (note.isNotEmpty()) {
            val notePrefix = "NOTE:"
            val remaining = MAX_QR_VCARD_BYTES - usedBytes - footerBytes -
                notePrefix.toByteArray(Charsets.UTF_8).size -
                lineEnd.toByteArray(Charsets.UTF_8).size
            if (remaining >= MIN_NOTE_CHUNK_BYTES) {
                val truncatedNote = truncateToUtf8Bytes(note, remaining)
                if (truncatedNote.isNotEmpty()) {
                    tryAppendLine(notePrefix, truncatedNote)
                }
            }
        }

        builder.append(VCARD_FOOTER)
        return builder.toString()
    }

    fun shareText(context: Context, contact: ContactRecord): Boolean {
        val text = buildShareableText(contact, context)
        if (text.isBlank()) return false
        return runCatching {
            val subject = sanitizeInteropText(
                raw = contact.displayName,
                maxChars = MAX_INTEROP_NAME_LENGTH,
                allowMultiline = false
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                if (subject != null) {
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                }
            }
            val chooser = Intent.createChooser(sendIntent, subject)
            startIntentSafely(context, chooser)
        }.getOrDefault(false)
    }

    fun shareVCard(context: Context, contact: ContactRecord, vCardText: String): Boolean {
        if (vCardText.isBlank()) return false
        return runCatchingCancellable {
            val baseName = sanitizeFileName(contact.displayName, "contact")
            val chooserTitle = sanitizeInteropText(
                raw = contact.displayName,
                maxChars = MAX_INTEROP_NAME_LENGTH,
                allowMultiline = false
            )
            val file = createSharedCacheFile(context, "$baseName.vcf") ?: return@runCatchingCancellable false
            var shared = false
            try {
                file.writeText(vCardText, Charsets.UTF_8)
                shared = shareCacheFile(
                    context = context,
                    file = file,
                    mimeType = "text/x-vcard",
                    chooserTitle = chooserTitle
                )
                shared
            } finally {
                if (!shared) {
                    runCatching { file.delete() }
                } else {
                    scheduleSharedCacheCleanup(
                        context = context,
                        maxAgeMs = SHARED_CACHE_MAX_AGE_MS,
                        delayMs = SHARED_CACHE_MAX_AGE_MS
                    )
                }
            }
        }.getOrDefault(false)
    }

    fun shareQrBitmap(context: Context, displayName: String, bitmap: Bitmap): Boolean {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return false
        return runCatchingCancellable {
            val baseName = sanitizeFileName(displayName, "contact_qr")
            val chooserTitle = sanitizeInteropText(
                raw = displayName,
                maxChars = MAX_INTEROP_NAME_LENGTH,
                allowMultiline = false
            )
            val file = createSharedCacheFile(context, "$baseName.png") ?: return@runCatchingCancellable false
            var shared = false
            try {
                val saved = FileOutputStream(file).use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
                if (!saved) {
                    return@runCatchingCancellable false
                }
                shared = shareCacheFile(
                    context = context,
                    file = file,
                    mimeType = "image/png",
                    chooserTitle = chooserTitle
                )
                shared
            } finally {
                if (!shared) {
                    runCatching { file.delete() }
                } else {
                    scheduleSharedCacheCleanup(
                        context = context,
                        maxAgeMs = SHARED_CACHE_MAX_AGE_MS,
                        delayMs = SHARED_CACHE_MAX_AGE_MS
                    )
                }
            }
        }.getOrDefault(false)
    }

    fun cleanupSharedCache(context: Context, maxAgeMs: Long = SHARED_CACHE_MAX_AGE_MS): Int {
        return runCatchingCancellable {
            val dir = File(context.cacheDir, SHARE_CACHE_DIR)
            SafFileHelper.cleanupSharedCache(cacheDir = dir, maxAgeMs = maxAgeMs)
        }.getOrDefault(0)
    }

    fun scheduleSharedCacheCleanup(
        context: Context,
        maxAgeMs: Long = SHARED_CACHE_MAX_AGE_MS,
        delayMs: Long = 0L
    ) {
        val appContext = context.applicationContext ?: context
        val clampedDelayMs = delayMs.coerceAtLeast(0L)
        sharedCacheCleanupScope.launch {
            if (clampedDelayMs > 0L) {
                delay(clampedDelayMs)
            }
            cleanupSharedCache(appContext, maxAgeMs)
        }
    }

    fun pinContactShortcut(context: Context, contact: ContactRecord): Boolean {
        if (contact.id <= 0L) return false
        return runCatching {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
                return@runCatching false
            }
            val contactUri = if (!contact.lookupKey.isNullOrBlank()) {
                ContactsContract.Contacts.getLookupUri(contact.id, contact.lookupKey)
            } else {
                ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.id)
            } ?: return@runCatching false

            val label = sanitizeInteropText(
                raw = contact.displayName,
                maxChars = MAX_INTEROP_NAME_LENGTH,
                allowMultiline = false
            ) ?: context.getString(R.string.contacts_unnamed)
            val shortLabel = sanitizeInteropText(
                raw = label,
                maxChars = MAX_SHORTCUT_SHORT_LABEL_LENGTH,
                allowMultiline = false
            ) ?: context.getString(R.string.contacts_unnamed).take(MAX_SHORTCUT_SHORT_LABEL_LENGTH)
            val shortcutIntent = Intent(Intent.ACTION_VIEW, contactUri)

            val shortcut = ShortcutInfoCompat.Builder(context, "contact_${contact.id}")
                .setShortLabel(shortLabel)
                .setLongLabel(label)
                .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(shortcutIntent)
                .build()

            ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
        }.getOrDefault(false)
    }

    fun createRingtonePickerIntent(currentRingtoneUri: String?): Intent {
        return Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            putExtra(
                RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            )
            parseSafeRingtoneUri(currentRingtoneUri)?.let { existingUri ->
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
            }
        }
    }

    fun sanitizeFileName(raw: String, fallback: String): String {
        val cleaned = sanitizeFileNameCandidate(raw)
        if (cleaned.isNotEmpty()) return cleaned
        val cleanedFallback = sanitizeFileNameCandidate(fallback)
        return cleanedFallback.ifEmpty { FALLBACK_FILE_NAME }
    }

    internal fun isUnsafeInteropChar(ch: Char): Boolean =
        PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch)

    internal fun sanitizeInteropText(
        raw: String?,
        maxChars: Int = MAX_INTEROP_NOTE_LENGTH,
        allowMultiline: Boolean = false
    ): String? {
        if (raw.isNullOrEmpty() || maxChars <= 0) return null
        val scanLimit = minOf(raw.length, maxOf(maxChars * 4, MAX_RAW_INTEROP_SCAN_CHARS))
        return if (allowMultiline) {
            sanitizeMultilineInteropText(raw, scanLimit, maxChars)
        } else {
            sanitizeSingleLineInteropText(raw, scanLimit, maxChars)
        }
    }

    private fun sanitizeMultilineInteropText(raw: String, scanLimit: Int, maxChars: Int): String? {
        val out = StringBuilder(minOf(scanLimit, maxChars))
        var i = 0
        while (i < scanLimit && out.length < maxChars) {
            val ch = raw[i]
            when {
                ch == '\r' -> {
                    if (i + 1 < scanLimit && raw[i + 1] == '\n') i++
                    if (out.isNotEmpty()) out.append('\n')
                    i++
                }
                ch == '\n' || ch == '\u2028' || ch == '\u2029' -> {
                    if (out.isNotEmpty()) out.append('\n')
                    i++
                }
                ch == '\t' -> {
                    if (out.isNotEmpty()) out.append('\t')
                    i++
                }
                isUnsafeInteropChar(ch) || (out.isEmpty() && ch.isWhitespace()) -> i++
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < scanLimit && Character.isLowSurrogate(raw[i + 1])) {
                        if (out.length + 2 > maxChars) break
                        out.append(ch).append(raw[i + 1])
                        i += 2
                    } else {
                        i++
                    }
                }
                Character.isLowSurrogate(ch) -> i++
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString().trimEnd().takeIf { it.isNotEmpty() }
    }

    private fun sanitizeSingleLineInteropText(raw: String, scanLimit: Int, maxChars: Int): String? {
        val out = StringBuilder(minOf(scanLimit, maxChars))
        var pendingSpace = false
        var i = 0
        while (i < scanLimit && out.length < maxChars) {
            val ch = raw[i]
            when {
                ch == '\r' || ch == '\n' || ch == '\t' ||
                    ch == '\u2028' || ch == '\u2029' || ch.isWhitespace() -> {
                    if (out.isNotEmpty()) pendingSpace = true
                    i++
                }
                isUnsafeInteropChar(ch) -> i++
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < scanLimit && Character.isLowSurrogate(raw[i + 1])) {
                        val needed = (if (pendingSpace) 1 else 0) + 2
                        if (out.length + needed > maxChars) break
                        if (pendingSpace) {
                            out.append(' ')
                            pendingSpace = false
                        }
                        out.append(ch).append(raw[i + 1])
                        i += 2
                    } else {
                        i++
                    }
                }
                Character.isLowSurrogate(ch) -> i++
                else -> {
                    val needed = if (pendingSpace) 2 else 1
                    if (out.length + needed > maxChars) break
                    if (pendingSpace) {
                        out.append(' ')
                        pendingSpace = false
                    }
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString().trimEnd().takeIf { it.isNotEmpty() }
    }

    internal fun sanitizeInteropTextForUriBudget(
        raw: String?,
        maxChars: Int,
        maxEncodedChars: Int,
        allowMultiline: Boolean = false
    ): String? {
        if (maxChars <= 0 || maxEncodedChars <= 0) return null
        val cleaned = sanitizeInteropText(
            raw = raw,
            maxChars = maxChars,
            allowMultiline = allowMultiline
        ) ?: return null
        val out = StringBuilder(cleaned.length)
        var encodedUsed = 0
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (Character.isHighSurrogate(ch) && i + 1 < cleaned.length && Character.isLowSurrogate(cleaned[i + 1])) {
                if (encodedUsed + 12 > maxEncodedChars) break
                out.append(ch)
                out.append(cleaned[i + 1])
                encodedUsed += 12
                i += 2
            } else {
                val cost = encodedUriCharCost(ch)
                if (encodedUsed + cost > maxEncodedChars) break
                out.append(ch)
                encodedUsed += cost
                i++
            }
        }
        return out.toString().trimEnd().takeIf { it.isNotEmpty() }
    }

    internal fun encodeUriComponentRfc3986(value: String): String =
        URLEncoder.encode(value, UTF8)
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    internal fun sanitizeInteropPhone(raw: String?): String? {
        if (raw.isNullOrEmpty() || raw.length > MAX_INTEROP_PHONE_LENGTH * 4) return null
        val stripped = stripControlAndBidiChars(raw).trim()
        if (stripped.isEmpty()) return null
        if (stripped.any { it == '*' || it == '#' || it == ',' || it == ';' }) return null
        val base = PhoneNormalizer.stripExtension(stripped)
        if (base.isEmpty()) return null
        val out = StringBuilder(minOf(base.length, MAX_INTEROP_PHONE_LENGTH))
        var digitCount = 0
        for (ch in base) {
            when {
                ch in '0'..'9' -> {
                    out.append(ch)
                    digitCount++
                }
                ch == '+' -> {
                    if (out.isNotEmpty()) return null
                    out.append(ch)
                }
                ch == ' ' || ch == '-' || ch == '(' || ch == ')' || ch == '.' ||
                    ch == '\u00A0' || ch in '\u2010'..'\u2015' || ch == '\u2212' -> Unit
                else -> return null
            }
            if (out.length > MAX_INTEROP_PHONE_LENGTH) return null
        }
        if (digitCount == 0) return null
        return out.toString()
    }

    internal fun buildSafeCallUri(phone: String?): String? {
        val safePhone = sanitizeInteropPhone(phone) ?: return null
        return "tel:$safePhone"
    }

    internal fun buildSafeSmsUri(phone: String?): String? {
        val safePhone = sanitizeInteropPhone(phone) ?: return null
        return "smsto:$safePhone"
    }

    internal fun sanitizeInteropEmail(raw: String?): String? {
        if (raw.isNullOrEmpty() || raw.length > MAX_INTEROP_EMAIL_LENGTH * 4) return null
        val cleaned = stripControlAndBidiChars(raw).trim()
        if (cleaned.isEmpty() || cleaned.length > MAX_INTEROP_EMAIL_LENGTH) return null
        if (cleaned.any { it.isWhitespace() || it in FORBIDDEN_EMAIL_CHARS }) return null
        val atIndex = cleaned.indexOf('@')
        if (atIndex <= 0 || atIndex != cleaned.lastIndexOf('@') || atIndex == cleaned.lastIndex) return null
        val local = cleaned.substring(0, atIndex)
        val domain = cleaned.substring(atIndex + 1)
        if (local.length > MAX_INTEROP_EMAIL_LOCAL_LENGTH) return null
        if (local.startsWith('.') || local.endsWith('.') || local.contains("..")) return null
        if (domain.length < 3 || !domain.contains('.')) return null
        if (domain.startsWith('.') || domain.endsWith('.') || domain.contains("..")) return null
        val labels = domain.split('.')
        if (labels.size < 2) return null
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) return null
            if (label.startsWith('-') || label.endsWith('-')) return null
        }
        return cleaned
    }

    internal fun buildSafeMailtoUri(email: String?): String? {
        val safeEmail = sanitizeInteropEmail(email) ?: return null
        val atIndex = safeEmail.indexOf('@')
        val local = safeEmail.substring(0, atIndex)
        val domain = safeEmail.substring(atIndex + 1)
        val uri = "mailto:${encodeMailtoPart(local)}@${encodeMailtoPart(domain)}"
        return uri.takeIf { it.length <= MAX_INTEROP_URI_LENGTH }
    }

    internal fun buildSafeGeoUri(address: String?): String? {
        val safeAddress = sanitizeInteropTextForUriBudget(
            raw = address,
            maxChars = MAX_INTEROP_ADDRESS_LENGTH,
            maxEncodedChars = MAX_INTEROP_URI_LENGTH - GEO_URI_PREFIX.length,
            allowMultiline = false
        ) ?: return null
        return "$GEO_URI_PREFIX${encodeUriComponentRfc3986(safeAddress)}"
    }

    internal fun sanitizeSafeWebUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_INTEROP_WEBSITE_LENGTH) return null
        if (trimmed.any { it.isWhitespace() || isUnsafeInteropChar(it) || it == '\\' }) return null
        if (trimmed.startsWith("//")) return null

        val candidate = if (trimmed.contains("://")) {
            val scheme = trimmed.substringBefore("://").lowercase(Locale.ROOT)
            if (scheme !in ALLOWED_WEB_SCHEMES) return null
            trimmed
        } else {
            val schemeMatch = SCHEME_PREFIX_REGEX.find(trimmed)
            if (schemeMatch != null) {
                val beforeColon = schemeMatch.value.dropLast(1)
                val afterColon = trimmed.substring(schemeMatch.value.length)
                val isHostWithPort = beforeColon.contains('.') &&
                    HOST_PORT_SUFFIX_REGEX.matches(afterColon)
                if (!isHostWithPort) return null
            }
            "https://$trimmed"
        }

        val schemeSepIdx = candidate.indexOf("://")
        if (schemeSepIdx <= 0) return null
        val scheme = candidate.substring(0, schemeSepIdx).lowercase(Locale.ROOT)
        if (scheme !in ALLOWED_WEB_SCHEMES) return null
        val afterScheme = candidate.substring(schemeSepIdx + 3)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it < 0) afterScheme.length else it
        }
        val authority = afterScheme.substring(0, authorityEnd)
        val suffix = afterScheme.substring(authorityEnd)
        if (authority.isEmpty() || authority.contains('@')) return null

        val normalizedAuthority = normalizeWebAuthority(authority) ?: return null
        val normalizedCandidate = "$scheme://$normalizedAuthority$suffix"
        if (normalizedCandidate.length > MAX_INTEROP_WEBSITE_LENGTH) return null

        return runCatching {
            val javaUri = URI(normalizedCandidate)
            val parsedScheme = javaUri.scheme?.lowercase(Locale.ROOT) ?: return@runCatching null
            if (parsedScheme !in ALLOWED_WEB_SCHEMES) return@runCatching null
            if (javaUri.rawUserInfo != null) return@runCatching null
            if (javaUri.host.isNullOrBlank()) return@runCatching null
            normalizedCandidate
        }.getOrNull()
    }

    internal fun buildSafeDialDeepLinkUri(phone: String?): String? {
        val safePhone = sanitizeInteropPhone(phone) ?: return null
        return runCatching {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.DialNumber(phone = safePhone))
        }.getOrNull()
    }

    internal fun buildSafeOpenRecordingsDeepLinkUri(phone: String?): String? {
        val safePhone = sanitizeInteropPhone(phone) ?: return null
        return runCatching {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.OpenRecordings(filterPhone = safePhone))
        }.getOrNull()
    }

    internal fun buildSafeSmsThreadDeepLinkUri(phone: String?): String? {
        val safePhone = sanitizeInteropPhone(phone) ?: return null
        return runCatching {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.OpenSmsThread(phoneOrThreadId = safePhone))
        }.getOrNull()
    }

    internal fun buildSafeComposeSmsLink(phone: String?, body: String? = null): PharosDeepLink.ComposeSms? {
        val safePhone = sanitizeInteropPhone(phone)
        var remaining = MAX_INTEROP_URI_LENGTH - MESSAGES_COMPOSE_URI_PREFIX_LEN
        if (safePhone != null) {
            val phoneCost = 1 + "phone".length + 1 + encodedUriBudgetLength(safePhone)
            remaining -= phoneCost
        }
        val bodyOverhead = 1 + "body".length + 1
        val bodyBudget = (remaining - bodyOverhead).coerceAtLeast(0)
        val safeBody = sanitizeInteropTextForUriBudget(
            raw = body,
            maxChars = minOf(MAX_INTEROP_SMS_BODY_LENGTH, MAX_PARAM_LENGTH),
            maxEncodedChars = bodyBudget,
            allowMultiline = false
        )
        if (safePhone == null && safeBody == null) return null
        return PharosDeepLink.ComposeSms(phone = safePhone, body = safeBody)
    }

    internal fun buildSafeComposeSmsDeepLinkUri(phone: String?, body: String? = null): String? {
        val link = buildSafeComposeSmsLink(phone = phone, body = body) ?: return null
        return runCatching { PharosDeepLinkParser.toUnifiedUri(link) }.getOrNull()
    }

    internal fun buildSafeCreateNoteLink(
        title: String?,
        body: String? = null,
        tags: String? = null,
        label: String? = null,
        contactRef: String? = null
    ): PharosDeepLink.CreateNote? {
        var remaining = MAX_INTEROP_URI_LENGTH - NOTES_NEW_URI_PREFIX_LEN

        fun takeBudgeted(raw: String?, keyLength: Int, maxChars: Int, fieldEncodedCap: Int): String? {
            val overhead = 1 + keyLength + 1
            val available = minOf(fieldEncodedCap, remaining - overhead)
            if (available <= 0) return null
            val cleaned = sanitizeInteropTextForUriBudget(
                raw = raw,
                maxChars = minOf(maxChars, MAX_PARAM_LENGTH),
                maxEncodedChars = available,
                allowMultiline = false
            ) ?: return null
            remaining -= (overhead + encodedUriBudgetLength(cleaned))
            return cleaned
        }

        val safeTitle = takeBudgeted(
            raw = title,
            keyLength = "title".length,
            maxChars = MAX_INTEROP_NAME_LENGTH,
            fieldEncodedCap = NOTE_TITLE_ENCODED_BUDGET
        )
        val safeContactRef = takeBudgeted(
            raw = contactRef,
            keyLength = "contactRef".length,
            maxChars = MAX_INTEROP_CONTACT_REF_LENGTH,
            fieldEncodedCap = NOTE_CONTACT_REF_ENCODED_BUDGET
        )
        val safeLabel = takeBudgeted(
            raw = label,
            keyLength = "label".length,
            maxChars = MAX_INTEROP_LABEL_LENGTH,
            fieldEncodedCap = NOTE_LABEL_ENCODED_BUDGET
        )
        val safeTags = takeBudgeted(
            raw = tags,
            keyLength = "tags".length,
            maxChars = MAX_INTEROP_NAME_LENGTH,
            fieldEncodedCap = NOTE_TAGS_ENCODED_BUDGET
        )
        val safeBody = takeBudgeted(
            raw = body,
            keyLength = "body".length,
            maxChars = MAX_INTEROP_NOTE_LENGTH,
            fieldEncodedCap = remaining
        )

        if (safeTitle == null && safeBody == null && safeTags == null && safeLabel == null && safeContactRef == null) {
            return null
        }
        return PharosDeepLink.CreateNote(
            title = safeTitle,
            body = safeBody,
            tags = safeTags,
            label = safeLabel,
            contactRef = safeContactRef
        )
    }

    internal fun buildSafeCreateNoteDeepLinkUri(
        title: String?,
        body: String? = null,
        tags: String? = null,
        label: String? = null,
        contactRef: String? = null
    ): String? {
        val link = buildSafeCreateNoteLink(
            title = title,
            body = body,
            tags = tags,
            label = label,
            contactRef = contactRef
        ) ?: return null
        return runCatching { PharosDeepLinkParser.toUnifiedUri(link) }.getOrNull()
    }

    internal fun buildSafeCreateCalendarEventLink(
        title: String?,
        epochDay: Long? = null
    ): PharosDeepLink.CreateCalendarEvent? {
        val dayCost = if (epochDay != null) {
            1 + "day".length + 1 + encodedUriBudgetLength(epochDay.toString())
        } else {
            0
        }
        val titleOverhead = 1 + "title".length + 1
        val titleBudget = (MAX_INTEROP_URI_LENGTH - CALENDAR_NEW_URI_PREFIX_LEN - dayCost - titleOverhead)
            .coerceAtLeast(0)
        val safeTitle = sanitizeInteropTextForUriBudget(
            raw = title,
            maxChars = minOf(MAX_INTEROP_NAME_LENGTH, MAX_PARAM_LENGTH),
            maxEncodedChars = titleBudget,
            allowMultiline = false
        )
        if (safeTitle == null && epochDay == null) return null
        return PharosDeepLink.CreateCalendarEvent(title = safeTitle, epochDay = epochDay)
    }

    internal fun buildSafeCreateCalendarEventDeepLinkUri(
        title: String?,
        epochDay: Long? = null
    ): String? {
        val link = buildSafeCreateCalendarEventLink(title = title, epochDay = epochDay) ?: return null
        return runCatching { PharosDeepLinkParser.toUnifiedUri(link) }.getOrNull()
    }

    private fun normalizeWebAuthority(authority: String): String? {
        if (authority.startsWith('[')) return authority
        val colonIdx = authority.lastIndexOf(':')
        val rawHost: String
        val portSuffix: String
        if (colonIdx >= 0) {
            rawHost = authority.substring(0, colonIdx)
            val port = authority.substring(colonIdx + 1)
            val portNumber = port.toIntOrNull() ?: return null
            if (port.length > 5 || !port.all { it in '0'..'9' } || portNumber !in 1..65535) return null
            portSuffix = ":$port"
        } else {
            rawHost = authority
            portSuffix = ""
        }
        if (rawHost.isEmpty()) return null
        val asciiHost = if (rawHost.any { it.code > 0x7F }) {
            runCatching { IDN.toASCII(rawHost, IDN.ALLOW_UNASSIGNED) }.getOrNull() ?: return null
        } else {
            rawHost
        }
        if (asciiHost.isEmpty() || asciiHost.any { it.isWhitespace() || isUnsafeInteropChar(it) }) {
            return null
        }
        return "$asciiHost$portSuffix"
    }

    private fun encodeMailtoPart(part: String): String = buildString(part.length) {
        var i = 0
        while (i < part.length) {
            val ch = part[i]
            if (Character.isHighSurrogate(ch) && i + 1 < part.length && Character.isLowSurrogate(part[i + 1])) {
                append(encodeUriComponentRfc3986(part.substring(i, i + 2)))
                i += 2
            } else if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch == '.' || ch == '-' || ch == '_' || ch == '+'
            ) {
                append(ch)
                i++
            } else {
                append(encodeUriComponentRfc3986(ch.toString()))
                i++
            }
        }
    }

    private fun encodedUriBudgetLength(value: String): Int {
        var total = 0
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (Character.isHighSurrogate(ch) && i + 1 < value.length && Character.isLowSurrogate(value[i + 1])) {
                total += 12
                i += 2
            } else {
                total += encodedUriCharCost(ch)
                i++
            }
        }
        return total
    }

    private fun encodedUriCharCost(ch: Char): Int {
        val code = ch.code
        return when {
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' ||
                ch == '-' || ch == '_' || ch == '.' -> 1
            code <= 0x7F -> 3
            code <= 0x7FF -> 6
            else -> 9
        }
    }

    private fun sanitizeFileNameCandidate(raw: String): String {
        val withoutControl = stripControlAndBidiChars(raw)
        val filtered = buildString(withoutControl.length) {
            for (ch in withoutControl) {
                when {
                    ch.isLetter() || ch.isDigit() || ch == '-' || ch == '_' || ch == '.' -> append(ch)
                    ch.isWhitespace() -> append('_')
                    else -> append('_')
                }
            }
        }
        val collapsed = filtered
            .replace(REPEATED_DOTS_REGEX, "_")
            .replace(REPEATED_UNDERSCORES_REGEX, "_")
            .trim('.', '_', '-', ' ')
        val capped = collapsed
            .take(MAX_FILE_NAME_LENGTH)
            .trimEnd('.', '_', '-')
        if (capped.isEmpty()) return ""
        val basePart = capped.substringBefore('.').uppercase(Locale.ROOT)
        return if (basePart in RESERVED_FILE_NAMES) "_$capped".take(MAX_FILE_NAME_LENGTH) else capped
    }

    private fun parseSafeWebUri(rawUrl: String): Uri? {
        val normalizedCandidate = sanitizeSafeWebUrl(rawUrl) ?: return null
        return runCatching {
            val androidUri = Uri.parse(normalizedCandidate)
            val androidScheme = androidUri.scheme?.lowercase(Locale.ROOT) ?: return@runCatching null
            if (androidScheme !in ALLOWED_WEB_SCHEMES) return@runCatching null
            if (androidUri.host.isNullOrBlank()) return@runCatching null
            androidUri
        }.getOrNull()
    }

    private fun parseSafeRingtoneUri(raw: String?): Uri? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_INTEROP_URI_LENGTH) return null
        if (trimmed.any(::isUnsafeInteropChar)) return null
        return runCatching {
            val uri = Uri.parse(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            if (scheme in ALLOWED_RINGTONE_SCHEMES) uri else null
        }.getOrNull()
    }

    private fun createSharedCacheFile(context: Context, fileName: String): File? {
        cleanupSharedCache(context)
        val dir = File(context.cacheDir, SHARE_CACHE_DIR)
        if (!dir.exists() && !dir.mkdirs()) return null
        val dirCanonical = dir.canonicalFile
        val target = File(dirCanonical, fileName)
        val targetCanonical = target.canonicalFile
        if (targetCanonical.parentFile != dirCanonical) return null
        return targetCanonical
    }

    private fun shareCacheFile(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String?
    ): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return startIntentSafely(context, chooser)
    }

    private fun startIntentSafely(context: Context, intent: Intent): Boolean {
        return try {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun escapeVCardValue(value: String): String {
        return stripControlAndBidiCharsToSpace(value)
            .trim()
            .replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
    }

    private fun truncateToUtf8Bytes(raw: String, maxBytes: Int): String {
        if (maxBytes <= 0 || raw.isEmpty()) return ""
        var byteCount = 0
        val out = StringBuilder()
        var index = 0
        while (index < raw.length) {
            val codePoint = raw.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            val chunk = raw.substring(index, index + charCount)
            val chunkBytes = chunk.toByteArray(Charsets.UTF_8).size
            if (byteCount + chunkBytes > maxBytes) break
            out.append(chunk)
            byteCount += chunkBytes
            index += charCount
        }
        var trailingBackslashes = 0
        var pos = out.length - 1
        while (pos >= 0 && out[pos] == '\\') {
            trailingBackslashes++
            pos--
        }
        if (trailingBackslashes % 2 == 1) {
            out.deleteCharAt(out.length - 1)
        }
        return out.toString()
    }

    private fun stripControlAndBidiChars(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                if (!isUnsafeInteropChar(ch)) append(ch)
            }
        }

    private fun stripControlAndBidiCharsToSpace(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                when {
                    ch == '\r' || ch == '\n' || ch == '\t' || ch == '\u2028' || ch == '\u2029' -> append(' ')
                    isUnsafeInteropChar(ch) -> Unit
                    else -> append(ch)
                }
            }
        }
}
