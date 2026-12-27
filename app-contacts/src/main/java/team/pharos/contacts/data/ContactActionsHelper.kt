package team.pharos.contacts.data

import android.app.Activity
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
import android.provider.ContactsContract
import androidx.core.content.FileProvider
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import java.io.File
import java.io.FileOutputStream
import java.net.URI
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
import team.pharos.interop.PharosInteropRouter

object ContactActionsHelper {
    const val SHARE_CACHE_DIR = "shared"
    const val SHARED_CACHE_MAX_AGE_MS = 5L * 60L * 1000L

    private val sharedCacheCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val MAX_FILE_NAME_LENGTH = 48
    private const val MAX_QR_VCARD_BYTES = 400
    private const val MAX_SHORTCUT_SHORT_LABEL_LENGTH = 25
    private const val MIN_NOTE_CHUNK_BYTES = 8
    private const val FALLBACK_CONTACT_LABEL = "Contact"
    private const val FALLBACK_FILE_NAME = "file"

    private const val VCARD_HEADER = "BEGIN:VCARD\r\nVERSION:3.0\r\n"
    private const val VCARD_FOOTER = "END:VCARD\r\n"

    private val ALLOWED_WEB_SCHEMES = setOf("http", "https")
    private val ALLOWED_RINGTONE_SCHEMES = setOf("content", "android.resource")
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
        val cleaned = stripControlChars(phone).trim()
        if (cleaned.isEmpty()) return false
        return PharosInteropRouter.dialNumber(context, cleaned)
    }

    fun sendSms(context: Context, phone: String): Boolean {
        val cleaned = stripControlChars(phone).trim()
        if (cleaned.isEmpty()) return false
        return PharosInteropRouter.openSmsThread(context, cleaned)
    }

    fun sendEmail(context: Context, email: String): Boolean {
        val cleaned = stripControlChars(email).trim()
        if (cleaned.isEmpty() || cleaned.any(Char::isWhitespace) || !cleaned.contains('@')) {
            return false
        }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", cleaned, null))
        return startIntentSafely(context, intent)
    }

    fun openMaps(context: Context, address: String): Boolean {
        val cleaned = stripControlCharsToSpace(address).trim()
        if (cleaned.isEmpty()) return false
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(cleaned)}")
        val intent = Intent(Intent.ACTION_VIEW, uri)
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
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@runCatching
            val clip = ClipData.newPlainText(label, text).apply {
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

        val name = contact.displayName.trim()
        if (name.isNotEmpty()) {
            lines.add(name)
        }

        val roleParts = listOf(contact.title.trim(), contact.organization.trim())
            .filter(String::isNotEmpty)
        if (roleParts.isNotEmpty()) {
            lines.add(roleParts.joinToString(", "))
        }

        val phoneLabel = context?.getString(R.string.editor_phone_label) ?: "Phone"
        val emailLabel = context?.getString(R.string.editor_email_label) ?: "Email"
        val addressLabel = context?.getString(R.string.editor_address_label) ?: "Address"
        val websiteLabel = context?.getString(R.string.editor_website_label) ?: "Website"
        val noteLabel = context?.getString(R.string.editor_note_label) ?: "Note"

        val phones = contact.effectivePhones()
            .map { it.number.trim() }
            .filter(String::isNotEmpty)
            .distinct()
        phones.forEach { phone -> lines.add("$phoneLabel: $phone") }

        val emails = contact.effectiveEmails()
            .map { it.address.trim() }
            .filter(String::isNotEmpty)
            .distinct()
        emails.forEach { email -> lines.add("$emailLabel: $email") }

        val addresses = contact.addresses
            .map { it.formatted.trim() }
            .filter(String::isNotEmpty)
            .distinct()
        addresses.forEach { address -> lines.add("$addressLabel: $address") }

        val websites = contact.websites
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
        websites.forEach { website -> lines.add("$websiteLabel: $website") }

        val note = contact.note.trim()
        if (note.isNotEmpty()) {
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
            .map { stripControlChars(it).trim() }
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
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                val subject = contact.displayName.trim()
                if (subject.isNotEmpty()) {
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                }
            }
            val chooser = Intent.createChooser(sendIntent, contact.displayName.ifBlank { null })
            startIntentSafely(context, chooser)
        }.getOrDefault(false)
    }

    fun shareVCard(context: Context, contact: ContactRecord, vCardText: String): Boolean {
        if (vCardText.isBlank()) return false
        return runCatchingCancellable {
            val baseName = sanitizeFileName(contact.displayName, "contact")
            val file = createSharedCacheFile(context, "$baseName.vcf") ?: return@runCatchingCancellable false
            var shared = false
            try {
                file.writeText(vCardText, Charsets.UTF_8)
                shared = shareCacheFile(
                    context = context,
                    file = file,
                    mimeType = "text/x-vcard",
                    chooserTitle = contact.displayName.ifBlank { null }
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
                    chooserTitle = displayName.ifBlank { null }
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
        return runCatching {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
                return@runCatching false
            }
            val contactUri = if (!contact.lookupKey.isNullOrBlank()) {
                ContactsContract.Contacts.getLookupUri(contact.id, contact.lookupKey)
            } else {
                ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contact.id)
            } ?: return@runCatching false

            val label = stripControlCharsToSpace(contact.displayName)
                .trim()
                .ifBlank { context.getString(R.string.contacts_unnamed) }
            val shortLabel = label.take(MAX_SHORTCUT_SHORT_LABEL_LENGTH)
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

    private fun sanitizeFileNameCandidate(raw: String): String {
        val withoutControl = stripControlChars(raw)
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
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || isControlChar(it) || it == '\\' }) return null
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

        return runCatching {
            val javaUri = URI(candidate)
            val scheme = javaUri.scheme?.lowercase(Locale.ROOT) ?: return@runCatching null
            if (scheme !in ALLOWED_WEB_SCHEMES) return@runCatching null
            if (javaUri.rawUserInfo != null) return@runCatching null
            val host = javaUri.host
            if (host.isNullOrBlank()) return@runCatching null

            val androidUri = Uri.parse(candidate)
            val androidScheme = androidUri.scheme?.lowercase(Locale.ROOT) ?: return@runCatching null
            if (androidScheme !in ALLOWED_WEB_SCHEMES) return@runCatching null
            if (androidUri.host.isNullOrBlank()) return@runCatching null
            androidUri
        }.getOrNull()
    }

    private fun parseSafeRingtoneUri(raw: String?): Uri? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.any(::isControlChar)) return null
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
        return runCatching {
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun escapeVCardValue(value: String): String {
        return stripControlCharsToSpace(value)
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

    private fun stripControlChars(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                if (!isControlChar(ch)) append(ch)
            }
        }

    private fun stripControlCharsToSpace(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                if (isControlChar(ch)) append(' ') else append(ch)
            }
        }

    private fun isControlChar(ch: Char): Boolean = ch < ' ' || ch == '\u007F'
}
