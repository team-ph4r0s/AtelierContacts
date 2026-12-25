package team.pharos.contacts.core

import java.util.Base64
import java.util.Locale
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer

object VCardSerializer {
    const val VERSION_3_0 = "3.0"
    const val VERSION_4_0 = "4.0"

    private const val MAX_VCARD_BYTES = 4 * 1024 * 1024
    private const val MAX_PHOTO_BYTES = 512 * 1024
    private const val MAX_LINE_BYTES = 75
    private const val CRLF = "\r\n"

    private val WHITESPACE_REGEX = Regex("\\s+")

    @JvmOverloads
    fun serialize(contacts: List<ContactRecord>, version: String = VERSION_3_0): ByteArray {
        return serializeWithPhotos(contacts = contacts, photos = emptyMap(), version = version)
    }

    @JvmOverloads
    fun serializeWithPhotos(
        contacts: List<ContactRecord>,
        photos: Map<Long, ByteArray> = emptyMap(),
        version: String = VERSION_3_0
    ): ByteArray {
        require(version == VERSION_3_0 || version == VERSION_4_0) {
            "Unsupported vCard version: $version"
        }
        val isV4 = version == VERSION_4_0
        val body = buildString {
            contacts.forEach { contact ->
                appendContact(this, contact, photos[contact.id], version, isV4)
            }
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_VCARD_BYTES) { "vCard payload is too large" }
        return bytes
    }

    private fun appendContact(
        out: StringBuilder,
        contact: ContactRecord,
        photoBytes: ByteArray?,
        version: String,
        isV4: Boolean
    ) {
        out.append("BEGIN:VCARD").append(CRLF)
        out.append("VERSION:").append(version).append(CRLF)
        appendFolded(out, "UID:${contact.id}")
        appendFolded(out, "FN:${escape(contact.displayName)}")
        appendFolded(out, "N:${formatStructuredName(contact.displayName)}")

        appendPhones(out, contact, isV4)
        appendEmails(out, contact, isV4)
        appendAddresses(out, contact, isV4)

        contact.websites
            .map { stripUnsafeControlChars(it).trim() }
            .filter(String::isNotEmpty)
            .distinct()
            .forEach { url ->
                appendFolded(out, "URL:${escape(url)}")
            }

        contact.birthday
            ?.let { stripUnsafeControlChars(it).trim() }
            ?.takeIf(String::isNotEmpty)
            ?.let { bday ->
                appendFolded(out, "BDAY:${escape(bday)}")
            }

        if (contact.organization.isNotBlank()) {
            appendFolded(out, "ORG:${escape(contact.organization)}")
        }
        if (contact.title.isNotBlank()) {
            appendFolded(out, "TITLE:${escape(contact.title)}")
        }
        if (contact.note.isNotBlank()) {
            appendFolded(out, "NOTE:${escape(contact.note)}")
        }

        val tags = contact.tags
            .map { stripUnsafeControlChars(it).trim() }
            .filter(String::isNotEmpty)
            .distinct()
        if (tags.isNotEmpty()) {
            appendFolded(out, "CATEGORIES:${tags.joinToString(",", transform = ::escape)}")
        }

        if (photoBytes != null && photoBytes.isNotEmpty() && photoBytes.size <= MAX_PHOTO_BYTES) {
            appendPhoto(out, photoBytes, isV4)
        }

        out.append("END:VCARD").append(CRLF)
    }

    private fun appendPhones(out: StringBuilder, contact: ContactRecord, isV4: Boolean) {
        val seen = linkedSetOf<String>()
        contact.effectivePhones().forEach { entry ->
            val raw = stripUnsafeControlChars(entry.number).trim()
            if (raw.isEmpty()) return@forEach
            val value = PhoneNormalizer.normalize(raw) ?: raw
            if (!seen.add(value)) return@forEach
            val params = formatTypedParams(entry.type, entry.isPrimary, isV4)
            appendFolded(out, "TEL;$params:${escape(value)}")
        }
    }

    private fun appendEmails(out: StringBuilder, contact: ContactRecord, isV4: Boolean) {
        val seen = linkedSetOf<String>()
        contact.effectiveEmails().forEach { entry ->
            val address = stripUnsafeControlChars(entry.address).trim()
            if (address.isEmpty()) return@forEach
            if (!seen.add(address.lowercase(Locale.ROOT))) return@forEach
            val params = formatTypedParams(entry.type, entry.isPrimary, isV4)
            appendFolded(out, "EMAIL;$params:${escape(address)}")
        }
    }

    private fun appendAddresses(out: StringBuilder, contact: ContactRecord, isV4: Boolean) {
        contact.addresses.forEach { entry ->
            val formatted = stripUnsafeControlChars(entry.formatted).trim()
            if (formatted.isEmpty()) return@forEach
            val typeParam = formatTypeToken(entry.type, isV4)
            appendFolded(out, "ADR;TYPE=$typeParam:;;${escape(formatted)};;;;")
        }
    }

    private fun appendPhoto(out: StringBuilder, photoBytes: ByteArray, isV4: Boolean) {
        val mimeSubtype = detectImageSubtype(photoBytes)
        val encoded = Base64.getEncoder().encodeToString(photoBytes)
        val line = if (isV4) {
            "PHOTO:data:image/${mimeSubtype.lowercase(Locale.ROOT)};base64,$encoded"
        } else {
            "PHOTO;ENCODING=b;TYPE=$mimeSubtype:$encoded"
        }
        appendFolded(out, line)
    }

    private fun detectImageSubtype(bytes: ByteArray): String = when {
        bytes.size >= 4 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() -> "PNG"
        bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte() -> "WEBP"
        else -> "JPEG"
    }

    private fun formatTypedParams(type: ContactFieldType, isPrimary: Boolean, isV4: Boolean): String {
        val token = formatTypeToken(type, isV4)
        return when {
            isPrimary && isV4 -> "TYPE=$token;PREF=1"
            isPrimary -> "TYPE=$token,PREF"
            else -> "TYPE=$token"
        }
    }

    private fun formatTypeToken(type: ContactFieldType, isV4: Boolean): String {
        val upper = when (type) {
            ContactFieldType.MOBILE -> "CELL"
            ContactFieldType.HOME -> "HOME"
            ContactFieldType.WORK -> "WORK"
            ContactFieldType.MAIN -> "MAIN"
            ContactFieldType.OTHER -> "OTHER"
        }
        return if (isV4) upper.lowercase(Locale.ROOT) else upper
    }

    private fun formatStructuredName(displayName: String): String {
        val clean = sanitizeSingleLine(displayName).trim()
        if (clean.isEmpty()) return ";;;;"
        val parts = clean.split(WHITESPACE_REGEX).filter(String::isNotEmpty)
        return when (parts.size) {
            1 -> ";${escape(parts[0])};;;"
            2 -> "${escape(parts[1])};${escape(parts[0])};;;"
            else -> {
                val given = escape(parts.first())
                val family = escape(parts.last())
                val additional = parts.subList(1, parts.size - 1)
                    .joinToString(" ", transform = ::escape)
                "$family;$given;$additional;;"
            }
        }
    }

    private fun appendFolded(out: StringBuilder, line: String) {
        out.append(foldLine(line)).append(CRLF)
    }

    internal fun foldLine(line: String, maxBytes: Int = MAX_LINE_BYTES): String {
        if (line.toByteArray(Charsets.UTF_8).size <= maxBytes) return line
        val out = StringBuilder(line.length + 16)
        var currentBytes = 0
        var index = 0

        while (index < line.length) {
            val codePoint = line.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            val chunk = line.substring(index, index + charCount)
            val chunkBytes = chunk.toByteArray(Charsets.UTF_8).size

            if (currentBytes + chunkBytes > maxBytes && currentBytes > 1) {
                if (hasOddTrailingBackslashes(out) && out.length > 1) {
                    out.deleteCharAt(out.length - 1)
                    index--
                }
                out.append(CRLF).append(' ')
                currentBytes = 1
                continue
            }

            out.append(chunk)
            currentBytes += chunkBytes
            index += charCount
        }
        return out.toString()
    }

    private fun hasOddTrailingBackslashes(buffer: CharSequence): Boolean {
        var count = 0
        var pos = buffer.length - 1
        while (pos >= 0 && buffer[pos] == '\\') {
            count++
            pos--
        }
        return count % 2 == 1
    }

    internal fun escape(value: String): String = stripUnsafeControlChars(value)
        .replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace("\r", "\\n")
        .replace(";", "\\;")
        .replace(",", "\\,")

    private fun sanitizeSingleLine(value: String): String = buildString(value.length) {
        var pendingSpace = false
        for (ch in value) {
            when {
                ch == '\r' || ch == '\n' -> if (isNotEmpty()) pendingSpace = true
                isUnsafeControlChar(ch) -> Unit
                else -> {
                    if (pendingSpace && ch != ' ') append(' ')
                    pendingSpace = false
                    append(ch)
                }
            }
        }
    }

    private fun stripUnsafeControlChars(value: String): String = buildString(value.length) {
        for (ch in value) {
            if (!isUnsafeControlChar(ch)) append(ch)
        }
    }

    private fun isUnsafeControlChar(ch: Char): Boolean = ch == '\u0000' ||
        (ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r') ||
        ch == '\u007F'
}
