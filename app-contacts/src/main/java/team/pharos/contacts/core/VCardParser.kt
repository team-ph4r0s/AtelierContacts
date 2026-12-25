package team.pharos.contacts.core

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.Base64
import java.util.Locale
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PostalAddressEntry

object VCardParser {
    private const val MAX_VCARD_BYTES = 4 * 1024 * 1024
    internal const val MAX_PHOTO_BYTES = 512 * 1024
    private const val MAX_PHOTO_BASE64_CHARS = ((MAX_PHOTO_BYTES + 2) / 3) * 4
    private const val DEFAULT_DISPLAY_NAME = "Без имени"
    private const val UTF8_BOM = '\uFEFF'
    private const val DATA_URI_PREFIX = "data:"
    private const val BASE64_MARKER = ";base64,"
    private const val TEL_URI_PREFIX = "tel:"
    private const val MAILTO_URI_PREFIX = "mailto:"

    private val TYPE_TOKEN_MAP = mapOf(
        "CELL" to ContactFieldType.MOBILE,
        "MOBILE" to ContactFieldType.MOBILE,
        "IPHONE" to ContactFieldType.MOBILE,
        "CAR" to ContactFieldType.MOBILE,
        "HOME" to ContactFieldType.HOME,
        "WORK" to ContactFieldType.WORK,
        "OFFICE" to ContactFieldType.WORK,
        "COMPANY" to ContactFieldType.WORK,
        "MAIN" to ContactFieldType.MAIN,
        "OTHER" to ContactFieldType.OTHER
    )

    private val KNOWN_BARE_CHARSETS = setOf("UTF-8", "UTF8", "ISO-8859-1", "LATIN1", "WINDOWS-1251", "CP1251")

    private data class PropertyHeader(
        val name: String,
        val types: Set<String>,
        val isPrimary: Boolean,
        val charset: Charset,
        val isQuotedPrintable: Boolean
    )

    private class CardBuilder {
        var uid: String? = null
        var formattedName: String? = null
        var structuredName: String? = null
        val phoneEntries = mutableListOf<PhoneEntry>()
        val emailEntries = mutableListOf<EmailEntry>()
        val addresses = mutableListOf<PostalAddressEntry>()
        val websites = mutableListOf<String>()
        val notes = mutableListOf<String>()
        var organization: String? = null
        var title: String? = null
        var birthday: String? = null
        val tags = linkedSetOf<String>()
    }

    fun parse(bytes: ByteArray): List<ContactRecord> {
        require(bytes.size <= MAX_VCARD_BYTES) { "vCard payload is too large" }
        val text = bytes.toString(Charsets.UTF_8).removePrefix(UTF8_BOM.toString())
        val lines = unfold(text).split("\r\n", "\n")
        val result = mutableListOf<ContactRecord>()
        var current: CardBuilder? = null
        var index = 0

        while (index < lines.size) {
            val rawLine = lines[index].trimEnd('\r')
            index++

            when {
                rawLine.equals("BEGIN:VCARD", ignoreCase = true) -> {
                    current = CardBuilder()
                }
                rawLine.equals("END:VCARD", ignoreCase = true) -> {
                    current?.let { result += toContact(it, result.size.toLong()) }
                    current = null
                }
                current != null -> {
                    val assembled = joinQuotedPrintableContinuations(rawLine, lines, index)
                    index = assembled.nextIndex
                    processPropertyLine(current, assembled.line)
                }
            }
        }
        return result
    }

    internal fun parsePhotoSafely(rawValue: String): ByteArray? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null

        val payload = if (trimmed.startsWith(DATA_URI_PREFIX, ignoreCase = true)) {
            val markerIndex = trimmed.indexOf(BASE64_MARKER, ignoreCase = true)
            if (markerIndex < 0) return null
            trimmed.substring(markerIndex + BASE64_MARKER.length)
        } else {
            trimmed
        }

        val compact = StringBuilder(minOf(payload.length, MAX_PHOTO_BASE64_CHARS))
        for (ch in payload) {
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') continue
            if (compact.length >= MAX_PHOTO_BASE64_CHARS) return null
            compact.append(ch)
        }
        if (compact.isEmpty()) return null

        val decoded = runCatching { Base64.getDecoder().decode(compact.toString()) }.getOrNull()
            ?: return null
        return decoded.takeIf { it.size <= MAX_PHOTO_BYTES }
    }

    private data class AssembledLine(val line: String, val nextIndex: Int)

    private fun joinQuotedPrintableContinuations(
        firstLine: String,
        lines: List<String>,
        startIndex: Int
    ): AssembledLine {
        val sep = findHeaderSeparator(firstLine)
        if (sep <= 0) return AssembledLine(firstLine, startIndex)
        val header = parseHeader(firstLine.substring(0, sep))
        if (!header.isQuotedPrintable || !firstLine.endsWith('=')) {
            return AssembledLine(firstLine, startIndex)
        }

        val builder = StringBuilder(firstLine.dropLast(1))
        var nextIndex = startIndex
        while (nextIndex < lines.size) {
            val next = lines[nextIndex].trimEnd('\r')
            if (next.equals("END:VCARD", ignoreCase = true) ||
                next.equals("BEGIN:VCARD", ignoreCase = true)
            ) {
                break
            }
            nextIndex++
            if (next.endsWith('=')) {
                builder.append(next.dropLast(1))
            } else {
                builder.append(next)
                break
            }
        }
        return AssembledLine(builder.toString(), nextIndex)
    }

    private fun processPropertyLine(card: CardBuilder, line: String) {
        val separator = findHeaderSeparator(line)
        if (separator <= 0) return

        val header = parseHeader(line.substring(0, separator))
        val rawValue = line.substring(separator + 1)
        if (header.name == "PHOTO") {
            // Validate size cap and Base64 integrity safely; discard decoded bytes.
            parsePhotoSafely(rawValue)
            return
        }

        val decodedRaw = if (header.isQuotedPrintable) {
            decodeQuotedPrintable(rawValue, header.charset)
        } else {
            rawValue
        }

        when (header.name) {
            "UID" -> if (card.uid == null) {
                card.uid = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "FN" -> if (card.formattedName.isNullOrBlank()) {
                card.formattedName = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "N" -> if (card.structuredName.isNullOrBlank()) {
                card.structuredName = parseStructuredName(decodedRaw)
            }
            "TEL" -> addPhone(card, decodedRaw, header)
            "EMAIL" -> addEmail(card, decodedRaw, header)
            "ADR" -> addAddress(card, decodedRaw, header)
            "URL" -> {
                val url = sanitizeSingleLine(unescape(decodedRaw)).trim()
                if (url.isNotEmpty()) card.websites += url
            }
            "ORG" -> if (card.organization == null) {
                val org = splitUnescaped(decodedRaw, ';')
                    .map { sanitizeSingleLine(unescape(it)).trim() }
                    .filter(String::isNotEmpty)
                    .joinToString(", ")
                if (org.isNotEmpty()) card.organization = org
            }
            "TITLE" -> if (card.title == null) {
                card.title = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "BDAY" -> if (card.birthday == null) {
                card.birthday = sanitizeSingleLine(unescape(decodedRaw)).trim().ifEmpty { null }
            }
            "NOTE" -> {
                val note = sanitizeMultiline(unescape(decodedRaw))
                if (note.isNotEmpty()) card.notes += note
            }
            "CATEGORIES" -> {
                splitUnescaped(decodedRaw, ',')
                    .map { sanitizeSingleLine(unescape(it)).trim() }
                    .filter(String::isNotEmpty)
                    .forEach { card.tags += it }
            }
        }
    }

    private fun addPhone(card: CardBuilder, decodedRaw: String, header: PropertyHeader) {
        val raw = sanitizeSingleLine(unescape(decodedRaw)).trim()
        val number = raw.removePrefixIgnoreCase(TEL_URI_PREFIX).trim()
        if (number.isEmpty()) return
        val type = resolveFieldType(header.types, defaultType = ContactFieldType.MOBILE)
        card.phoneEntries += PhoneEntry(
            number = number,
            type = type,
            isPrimary = header.isPrimary
        )
    }

    private fun addEmail(card: CardBuilder, decodedRaw: String, header: PropertyHeader) {
        val raw = sanitizeSingleLine(unescape(decodedRaw)).trim()
        val address = raw.removePrefixIgnoreCase(MAILTO_URI_PREFIX).trim()
        if (address.isEmpty()) return
        val type = resolveFieldType(header.types, defaultType = ContactFieldType.HOME)
        card.emailEntries += EmailEntry(
            address = address,
            type = type,
            isPrimary = header.isPrimary
        )
    }

    private fun addAddress(card: CardBuilder, decodedRaw: String, header: PropertyHeader) {
        val formatted = splitUnescaped(decodedRaw, ';')
            .map { sanitizeSingleLine(unescape(it)).trim() }
            .filter(String::isNotEmpty)
            .joinToString(", ")
        if (formatted.isEmpty()) return
        val type = resolveFieldType(header.types, defaultType = ContactFieldType.HOME)
        card.addresses += PostalAddressEntry(formatted = formatted, type = type)
    }

    private fun parseStructuredName(decodedRaw: String): String? {
        val parts = splitUnescaped(decodedRaw, ';').map { sanitizeSingleLine(unescape(it)).trim() }
        val family = parts.getOrNull(0).orEmpty()
        val given = parts.getOrNull(1).orEmpty()
        val additional = parts.getOrNull(2).orEmpty()
        val prefix = parts.getOrNull(3).orEmpty()
        val suffix = parts.getOrNull(4).orEmpty()
        return listOf(prefix, given, additional, family, suffix)
            .filter(String::isNotEmpty)
            .joinToString(" ")
            .ifEmpty { null }
    }

    private fun toContact(card: CardBuilder, fallbackId: Long): ContactRecord {
        val displayName = card.formattedName?.takeIf(String::isNotBlank)
            ?: card.structuredName?.takeIf(String::isNotBlank)
            ?: DEFAULT_DISPLAY_NAME
        val phones = card.phoneEntries.map(PhoneEntry::number)
        val emails = card.emailEntries.map(EmailEntry::address)
        return ContactRecord(
            id = card.uid?.toLongOrNull() ?: fallbackId,
            displayName = displayName,
            phones = phones,
            emails = emails,
            note = card.notes.joinToString("\n"),
            organization = card.organization.orEmpty(),
            title = card.title.orEmpty(),
            birthday = card.birthday,
            tags = card.tags.toSet(),
            addresses = card.addresses.toList(),
            websites = card.websites.toList(),
            phoneEntries = card.phoneEntries.toList(),
            emailEntries = card.emailEntries.toList()
        )
    }

    private fun parseHeader(rawHeader: String): PropertyHeader {
        val parts = splitHeaderParams(rawHeader)
        val name = parts.firstOrNull().orEmpty().substringAfterLast('.').uppercase(Locale.ROOT)
        val types = linkedSetOf<String>()
        var isPrimary = false
        var charset = Charsets.UTF_8
        var isQuotedPrintable = false

        for (index in 1 until parts.size) {
            val token = parts[index].trim()
            if (token.isEmpty()) continue
            val eqIndex = token.indexOf('=')
            if (eqIndex > 0) {
                val paramName = token.substring(0, eqIndex).trim().uppercase(Locale.ROOT)
                val paramValue = token.substring(eqIndex + 1).trim().trim('"')
                when (paramName) {
                    "TYPE" -> paramValue.split(',')
                        .map { it.trim().trim('"').uppercase(Locale.ROOT) }
                        .filter(String::isNotEmpty)
                        .forEach { typeToken ->
                            types += typeToken
                            if (typeToken == "PREF") isPrimary = true
                        }
                    "PREF" -> if (paramValue == "1") isPrimary = true
                    "CHARSET" -> charset = resolveCharset(paramValue)
                    "ENCODING" -> {
                        val enc = paramValue.uppercase(Locale.ROOT)
                        if (enc == "QUOTED-PRINTABLE" || enc == "QP") {
                            isQuotedPrintable = true
                        }
                    }
                }
            } else {
                val upper = token.uppercase(Locale.ROOT)
                when {
                    upper == "QUOTED-PRINTABLE" || upper == "QP" -> isQuotedPrintable = true
                    upper == "PREF" -> isPrimary = true
                    upper in KNOWN_BARE_CHARSETS -> charset = resolveCharset(upper)
                    upper in TYPE_TOKEN_MAP -> types += upper
                }
            }
        }

        return PropertyHeader(
            name = name,
            types = types,
            isPrimary = isPrimary,
            charset = charset,
            isQuotedPrintable = isQuotedPrintable
        )
    }

    private fun resolveFieldType(
        types: Set<String>,
        defaultType: ContactFieldType
    ): ContactFieldType {
        for (token in types) {
            TYPE_TOKEN_MAP[token]?.let { return it }
        }
        return defaultType
    }

    private fun resolveCharset(name: String): Charset {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return Charsets.UTF_8
        return runCatching { Charset.forName(cleaned) }.getOrDefault(Charsets.UTF_8)
    }

    private fun unfold(value: String): String = value
        .replace("\r\n ", "")
        .replace("\r\n\t", "")
        .replace("\n ", "")
        .replace("\n\t", "")

    private fun findHeaderSeparator(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '"') {
                inQuotes = !inQuotes
            } else if (ch == ':' && !inQuotes) {
                return i
            }
        }
        return -1
    }

    private fun splitHeaderParams(header: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in header) {
            when {
                ch == '"' -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                ch == ';' && !inQuotes -> {
                    parts += current.toString()
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        parts += current.toString()
        return parts
    }

    private fun decodeQuotedPrintable(raw: String, charset: Charset): String {
        val bytes = ByteArrayOutputStream(raw.length)
        var index = 0
        while (index < raw.length) {
            val ch = raw[index]
            if (ch == '=') {
                if (index + 2 < raw.length) {
                    val hi = raw[index + 1].digitToIntOrNull(16)
                    val lo = raw[index + 2].digitToIntOrNull(16)
                    if (hi != null && lo != null) {
                        bytes.write((hi shl 4) or lo)
                        index += 3
                        continue
                    }
                } else if (index == raw.lastIndex) {
                    break
                }
            }
            if (ch.code < 0x80) {
                bytes.write(ch.code)
            } else {
                bytes.write(ch.toString().toByteArray(charset))
            }
            index++
        }
        return String(bytes.toByteArray(), charset)
    }

    private fun splitUnescaped(value: String, delimiter: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in value) {
            if (escaped) {
                current.append('\\').append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == delimiter) {
                parts += current.toString()
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        parts += current.toString()
        return parts
    }

    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var escaped = false
        value.forEach { char ->
            if (escaped) {
                out.append(if (char == 'n' || char == 'N') '\n' else char)
                escaped = false
            } else if (char == '\\') {
                escaped = true
            } else {
                out.append(char)
            }
        }
        if (escaped) out.append('\\')
        return out.toString()
    }

    private fun sanitizeSingleLine(value: String): String = buildString(value.length) {
        var pendingSpace = false
        for (ch in value) {
            when {
                ch == '\r' || ch == '\n' -> {
                    if (isNotEmpty()) pendingSpace = true
                }
                isUnsafeControlChar(ch) -> Unit
                else -> {
                    if (pendingSpace && ch != ' ') append(' ')
                    pendingSpace = false
                    append(ch)
                }
            }
        }
    }

    private fun sanitizeMultiline(value: String): String {
        val out = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            val ch = value[index]
            when {
                ch == '\r' -> {
                    out.append('\n')
                    if (index + 1 < value.length && value[index + 1] == '\n') index++
                }
                ch == '\n' -> out.append('\n')
                isUnsafeControlChar(ch) -> Unit
                else -> out.append(ch)
            }
            index++
        }
        return out.toString()
    }

    private fun isUnsafeControlChar(ch: Char): Boolean = ch == '\u0000' ||
        (ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r') ||
        ch == '\u007F'

    private fun String.removePrefixIgnoreCase(prefix: String): String =
        if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this
}
