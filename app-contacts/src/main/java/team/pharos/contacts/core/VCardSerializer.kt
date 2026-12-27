package team.pharos.contacts.core

import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.Base64
import java.util.Locale
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer

/**
 * Summary returned by streaming vCard serialization.
 */
data class VCardSerializeResult(
    val contactCount: Int,
    val bytesWritten: Int,
    val attachedPhotos: Int,
    val skippedPhotos: Int
)

/**
 * RFC 2426 / 6350 vCard serializer with bounded streaming output and UTF-8 safe line folding.
 */
object VCardSerializer {
    const val VERSION_3_0 = "3.0"
    const val VERSION_4_0 = "4.0"

    const val MAX_VCARD_BYTES = 32 * 1024 * 1024
    const val MAX_PHOTO_BYTES = 512 * 1024
    const val MAX_TOTAL_PHOTO_BYTES = 16 * 1024 * 1024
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
        val output = ByteArrayOutputStream(minOf(maxOf(contacts.size * 256, 256), MAX_VCARD_BYTES))
        writeTo(
            outputStream = output,
            contacts = contacts,
            photos = photos,
            version = version,
            maxBytes = MAX_VCARD_BYTES
        )
        return output.toByteArray()
    }

    /**
     * Streams serialized vCard entries to [outputStream] while enforcing [maxBytes] and photo caps.
     */
    @JvmOverloads
    fun writeTo(
        outputStream: OutputStream,
        contacts: List<ContactRecord>,
        photos: Map<Long, ByteArray> = emptyMap(),
        version: String = VERSION_3_0,
        maxBytes: Int = MAX_VCARD_BYTES
    ): VCardSerializeResult {
        require(version == VERSION_3_0 || version == VERSION_4_0) {
            "Unsupported vCard version: $version"
        }
        require(maxBytes > 0) { "maxBytes must be positive" }
        val isV4 = version == VERSION_4_0
        val boundedStream = BoundedOutputStream(outputStream, maxBytes.toLong())
        val writer = BufferedWriter(OutputStreamWriter(boundedStream, Charsets.UTF_8))
        val cardBuffer = StringBuilder(512)
        var attachedPhotos = 0
        var skippedPhotos = 0
        var totalPhotoBytes = 0

        contacts.forEach { contact ->
            cardBuffer.setLength(0)
            val candidatePhoto = photos[contact.id]
            val photoToWrite = when {
                candidatePhoto == null -> null
                candidatePhoto.isNotEmpty() &&
                    candidatePhoto.size <= MAX_PHOTO_BYTES &&
                    totalPhotoBytes + candidatePhoto.size <= MAX_TOTAL_PHOTO_BYTES -> {
                    totalPhotoBytes += candidatePhoto.size
                    attachedPhotos++
                    candidatePhoto
                }
                else -> {
                    skippedPhotos++
                    null
                }
            }
            appendContact(cardBuffer, contact, photoToWrite, version, isV4)
            writer.write(cardBuffer.toString())
        }
        writer.flush()

        return VCardSerializeResult(
            contactCount = contacts.size,
            bytesWritten = boundedStream.bytesWritten.toInt(),
            attachedPhotos = attachedPhotos,
            skippedPhotos = skippedPhotos
        )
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

        val categories = linkedSetOf<String>()
        contact.tags.forEach { raw ->
            val cleaned = stripUnsafeControlChars(raw).trim()
            if (cleaned.isNotEmpty()) categories += cleaned
        }
        contact.groups.forEach { raw ->
            val cleaned = stripUnsafeControlChars(raw).trim()
            if (cleaned.isNotEmpty()) categories += cleaned
        }
        if (categories.isNotEmpty()) {
            appendFolded(out, "CATEGORIES:${categories.joinToString(",", transform = ::escape)}")
        }

        if (photoBytes != null) {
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
        if (fitsInUtf8Bytes(line, maxBytes)) return line
        val out = StringBuilder(line.length + (line.length / maxBytes) * 3 + 16)
        var currentBytes = 0
        var index = 0

        while (index < line.length) {
            val codePoint = line.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            val chunkBytes = utf8ByteLength(codePoint)

            if (currentBytes + chunkBytes > maxBytes && currentBytes > 1) {
                if (hasOddTrailingBackslashes(out) && out.length > 1) {
                    out.deleteCharAt(out.length - 1)
                    index--
                }
                out.append(CRLF).append(' ')
                currentBytes = 1
                continue
            }

            out.append(line, index, index + charCount)
            currentBytes += chunkBytes
            index += charCount
        }
        return out.toString()
    }

    private fun fitsInUtf8Bytes(value: String, maxBytes: Int): Boolean {
        if (value.length > maxBytes) return false
        var bytes = 0
        var index = 0
        while (index < value.length) {
            val codePoint = value.codePointAt(index)
            bytes += utf8ByteLength(codePoint)
            if (bytes > maxBytes) return false
            index += Character.charCount(codePoint)
        }
        return true
    }

    private fun utf8ByteLength(codePoint: Int): Int = when {
        codePoint <= 0x7F -> 1
        codePoint <= 0x7FF -> 2
        codePoint <= 0xFFFF -> 3
        else -> 4
    }

    private class BoundedOutputStream(
        private val delegate: OutputStream,
        private val maxBytes: Long
    ) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            bytesWritten++
            ensureWithinLimit()
            delegate.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            bytesWritten += len
            ensureWithinLimit()
            delegate.write(b, off, len)
        }

        private fun ensureWithinLimit() {
            require(bytesWritten <= maxBytes) { "vCard payload is too large" }
        }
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
        ch == '\u007F' ||
        ch in '\u0080'..'\u009F' ||
        ch in '\u200B'..'\u200F' ||
        ch == '\u061C' ||
        ch in '\u202A'..'\u202E' ||
        ch in '\u2066'..'\u2069' ||
        ch == '\uFEFF'
}
