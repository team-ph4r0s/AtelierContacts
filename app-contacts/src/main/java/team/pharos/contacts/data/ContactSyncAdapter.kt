package team.pharos.contacts.data

import java.security.MessageDigest
import java.util.Locale
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFieldValue

/**
 * Pure-Kotlin bidirectional converter between [ContactRecord] and [SyncEntity].
 * Avoids Android's stubbed `org.json` runtime in local JVM unit tests.
 */
object ContactSyncAdapter {
    const val ENTITY_TYPE = "contact"

    const val FIELD_DISPLAY_NAME = "displayName"
    const val FIELD_PHONES = "phones"
    const val FIELD_EMAILS = "emails"
    const val FIELD_NOTE = "note"
    const val FIELD_ORGANIZATION = "organization"
    const val FIELD_TITLE = "title"
    const val FIELD_BIRTHDAY = "birthday"
    const val FIELD_FAVORITE = "favorite"
    const val FIELD_TAGS = "tags"
    const val FIELD_ADDRESSES = "addresses"
    const val FIELD_WEBSITES = "websites"
    const val FIELD_GROUPS = "groups"

    private const val MAX_FIELD_CHARS = 1_048_576
    private const val MAX_JSON_DEPTH = 8
    private const val HEX_CHARS = "0123456789abcdef"
    private const val LOOKUP_ENTITY_PREFIX = "lk:"
    private const val UID_ENTITY_PREFIX = "uid:"
    private const val ENTITY_HASH_LENGTH = 32

    /**
     * Resolves a stable cross-device entity identifier that avoids colliding on device-local
     * `ContactsProvider._ID` values.
     *
     * Priority: hashed `lookupKey` -> hashed normalized content UID -> local ID fallback.
     */
    fun resolveStableEntityId(contact: ContactRecord, fallbackIndex: Int = 0): String {
        val lookupKey = contact.lookupKey?.trim()?.takeIf { it.isNotEmpty() }
        if (lookupKey != null) {
            val digest = sha256Hex("$LOOKUP_ENTITY_PREFIX$lookupKey").take(ENTITY_HASH_LENGTH)
            return "$LOOKUP_ENTITY_PREFIX$digest"
        }

        val normalizedName = contact.displayName.trim().lowercase(Locale.ROOT)
        val normalizedPhones = contact.phones
            .ifEmpty { contact.phoneEntries.map(PhoneEntry::number) }
            .mapNotNull { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) null else PhoneNormalizer.normalize(trimmed) ?: trimmed
            }
            .distinct()
            .sorted()
        val normalizedEmails = contact.emails
            .ifEmpty { contact.emailEntries.map(EmailEntry::address) }
            .mapNotNull { raw ->
                raw.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }
            }
            .distinct()
            .sorted()

        if (normalizedName.isNotEmpty() || normalizedPhones.isNotEmpty() || normalizedEmails.isNotEmpty()) {
            val canonical = buildString {
                append(normalizedName)
                append('\u001F')
                append(normalizedPhones.joinToString("\u001E"))
                append('\u001F')
                append(normalizedEmails.joinToString("\u001E"))
            }
            val digest = sha256Hex("$UID_ENTITY_PREFIX$canonical").take(ENTITY_HASH_LENGTH)
            return "$UID_ENTITY_PREFIX$digest"
        }

        return if (contact.id > 0L) "local-${contact.id}" else "local-$fallbackIndex"
    }

    fun toSyncEntity(
        contact: ContactRecord,
        hlc: String,
        entityId: String = resolveStableEntityId(contact),
        deleted: Boolean = false
    ): SyncEntity {
        val phones = contact.phones.ifEmpty { contact.phoneEntries.map(PhoneEntry::number) }
        val emails = contact.emails.ifEmpty { contact.emailEntries.map(EmailEntry::address) }
        val birthdayValue = contact.birthday?.trim().orEmpty()

        val fields = linkedMapOf(
            FIELD_ADDRESSES to SyncFieldValue(encodeAddresses(contact.addresses), hlc),
            FIELD_BIRTHDAY to SyncFieldValue(birthdayValue, hlc, deleted = birthdayValue.isEmpty()),
            FIELD_DISPLAY_NAME to SyncFieldValue(contact.displayName, hlc),
            FIELD_EMAILS to SyncFieldValue(encodeStringList(emails), hlc),
            FIELD_FAVORITE to SyncFieldValue(contact.favorite.toString(), hlc),
            FIELD_GROUPS to SyncFieldValue(encodeStringList(contact.groups.sorted()), hlc),
            FIELD_NOTE to SyncFieldValue(contact.note, hlc),
            FIELD_ORGANIZATION to SyncFieldValue(contact.organization, hlc),
            FIELD_PHONES to SyncFieldValue(encodeStringList(phones), hlc),
            FIELD_TAGS to SyncFieldValue(encodeStringList(contact.tags.sorted()), hlc),
            FIELD_TITLE to SyncFieldValue(contact.title, hlc),
            FIELD_WEBSITES to SyncFieldValue(encodeStringList(contact.websites), hlc)
        )

        return SyncEntity(
            entityId = entityId,
            entityType = ENTITY_TYPE,
            fields = fields,
            updatedHlc = hlc,
            deleted = deleted
        )
    }

    fun fromSyncEntity(
        entity: SyncEntity,
        fallbackId: Long = 0L,
        existingLocal: ContactRecord? = null
    ): ContactRecord? {
        if (entity.entityType != ENTITY_TYPE || entity.deleted) return null

        val fields = entity.fields
        val id = existingLocal?.id ?: entity.entityId.toLongOrNull() ?: fallbackId

        val displayName = fields.activeValue(FIELD_DISPLAY_NAME).orEmpty()
        val phones = fields.activeValue(FIELD_PHONES)?.let(::decodeStringList).orEmpty()
        val emails = fields.activeValue(FIELD_EMAILS)?.let(::decodeStringList).orEmpty()
        val note = fields.activeValue(FIELD_NOTE).orEmpty()
        val organization = fields.activeValue(FIELD_ORGANIZATION).orEmpty()
        val title = fields.activeValue(FIELD_TITLE).orEmpty()
        val birthday = fields.activeValue(FIELD_BIRTHDAY)?.trim()?.takeIf { it.isNotEmpty() }
        val favorite = fields.activeValue(FIELD_FAVORITE)?.toBooleanStrictOrNull() ?: false
        val tags = fields.activeValue(FIELD_TAGS)?.let(::decodeStringList).orEmpty().toCollection(LinkedHashSet())
        val addresses = fields.activeValue(FIELD_ADDRESSES)?.let(::decodeAddresses).orEmpty()
        val websites = fields.activeValue(FIELD_WEBSITES)?.let(::decodeStringList).orEmpty()
        val groups = fields.activeValue(FIELD_GROUPS)?.let(::decodeStringList).orEmpty().toCollection(LinkedHashSet())

        return ContactRecord(
            id = id,
            displayName = displayName,
            phones = phones,
            emails = emails,
            note = note,
            organization = organization,
            title = title,
            birthday = birthday,
            favorite = favorite,
            tags = tags,
            rawContactId = existingLocal?.rawContactId,
            lookupKey = existingLocal?.lookupKey,
            accountName = existingLocal?.accountName,
            accountType = existingLocal?.accountType,
            photoUri = existingLocal?.photoUri,
            ringtoneUri = existingLocal?.ringtoneUri,
            addresses = addresses,
            websites = websites,
            groups = groups
        )
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val byte = digest[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[byte ushr 4]
            out[i * 2 + 1] = HEX_CHARS[byte and 0x0F]
        }
        return String(out)
    }

    private fun Map<String, SyncFieldValue>.activeValue(key: String): String? {
        val field = this[key] ?: return null
        return if (field.deleted) null else field.value
    }

    private fun encodeStringList(items: List<String>): String {
        val sb = StringBuilder(items.size * 16 + 2)
        sb.append('[')
        items.forEachIndexed { index, item ->
            if (index > 0) sb.append(',')
            writeQuotedString(sb, item)
        }
        sb.append(']')
        return sb.toString()
    }

    private fun encodeAddresses(addresses: List<PostalAddressEntry>): String {
        val sb = StringBuilder(addresses.size * 48 + 2)
        sb.append('[')
        addresses.forEachIndexed { index, entry ->
            if (index > 0) sb.append(',')
            sb.append('{')
            writeQuotedString(sb, "formatted")
            sb.append(':')
            writeQuotedString(sb, entry.formatted)
            val label = entry.label
            if (label != null) {
                sb.append(',')
                writeQuotedString(sb, "label")
                sb.append(':')
                writeQuotedString(sb, label)
            }
            sb.append(',')
            writeQuotedString(sb, "type")
            sb.append(':')
            writeQuotedString(sb, entry.type.name)
            sb.append('}')
        }
        sb.append(']')
        return sb.toString()
    }

    private fun decodeStringList(raw: String): List<String> {
        if (raw.isBlank() || raw.length > MAX_FIELD_CHARS) return emptyList()
        return try {
            val reader = JsonReader(raw)
            reader.skipWhitespace()
            val result = reader.readStringArray()
            reader.skipWhitespace()
            if (reader.isAtEnd()) result else emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun decodeAddresses(raw: String): List<PostalAddressEntry> {
        if (raw.isBlank() || raw.length > MAX_FIELD_CHARS) return emptyList()
        return try {
            val reader = JsonReader(raw)
            reader.skipWhitespace()
            val result = reader.readAddressArray()
            reader.skipWhitespace()
            if (reader.isAtEnd()) result else emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun writeQuotedString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u00")
                    sb.append(HEX_CHARS[(ch.code ushr 4) and 0x0F])
                    sb.append(HEX_CHARS[ch.code and 0x0F])
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    private class JsonReader(private val input: String) {
        var pos: Int = 0
            private set

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length) {
                when (input[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        fun readStringArray(): List<String> {
            checkDepth(1)
            expect('[')
            skipWhitespace()
            val result = ArrayList<String>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                result.add(readString())
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
        }

        fun readAddressArray(): List<PostalAddressEntry> {
            checkDepth(1)
            expect('[')
            skipWhitespace()
            val result = ArrayList<PostalAddressEntry>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                result.add(readAddressObject(depth = 2))
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
        }

        private fun readAddressObject(depth: Int): PostalAddressEntry {
            var formatted: String? = null
            var typeName: String? = null
            var label: String? = null

            readObject(depth) { key ->
                when (key) {
                    "formatted" -> formatted = readString()
                    "type" -> typeName = readString()
                    "label" -> label = readNullableString()
                    else -> skipValue(depth + 1)
                }
            }

            val resolvedFormatted = requireNotNull(formatted) { "Missing formatted address" }
            val resolvedType = typeName?.let { name ->
                ContactFieldType.entries.firstOrNull { it.name == name }
            } ?: ContactFieldType.HOME

            return PostalAddressEntry(
                formatted = resolvedFormatted,
                type = resolvedType,
                label = label
            )
        }

        private fun readObject(depth: Int, onEntry: (String) -> Unit) {
            checkDepth(depth)
            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                onEntry(key)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position ${pos - 1}")
                }
            }
        }

        private fun readNullableString(): String? {
            skipWhitespace()
            return if (input.startsWith("null", pos)) {
                pos += 4
                null
            } else {
                readString()
            }
        }

        private fun readString(): String {
            skipWhitespace()
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException("Unescaped control character at position ${pos - 1}")
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string literal")
        }

        private fun readEscape(): Char {
            require(pos < input.length) { "Unterminated escape sequence" }
            return when (val esc = input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> readUnicodeEscape()
                else -> throw IllegalArgumentException("Invalid escape sequence '\\$esc' at position ${pos - 1}")
            }
        }

        private fun readUnicodeEscape(): Char {
            require(pos + 4 <= input.length) { "Incomplete unicode escape at position $pos" }
            val hex = input.substring(pos, pos + 4)
            pos += 4
            val code = hex.toIntOrNull(16)
                ?: throw IllegalArgumentException("Invalid unicode escape '\\u$hex'")
            return code.toChar()
        }

        private fun skipValue(depth: Int) {
            checkDepth(depth)
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON" }
            when (input[pos]) {
                '"' -> readString()
                '{' -> readObject(depth) { skipValue(depth + 1) }
                '[' -> skipArray(depth)
                't' -> consumeLiteral("true")
                'f' -> consumeLiteral("false")
                'n' -> consumeLiteral("null")
                '-', in '0'..'9' -> skipNumber()
                else -> throw IllegalArgumentException("Unexpected token '${input[pos]}' at position $pos")
            }
        }

        private fun skipArray(depth: Int) {
            expect('[')
            skipWhitespace()
            if (peek(']')) {
                pos++
                return
            }
            while (true) {
                skipValue(depth + 1)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
        }

        private fun skipNumber() {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            if (pos < input.length && input[pos] == '.') {
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            require(pos > start) { "Invalid number at position $start" }
        }

        private fun consumeLiteral(literal: String) {
            require(input.startsWith(literal, pos)) { "Expected '$literal' at position $pos" }
            pos += literal.length
        }

        private fun expect(expected: Char) {
            require(pos < input.length && input[pos] == expected) {
                val found = if (pos < input.length) "'${input[pos]}'" else "EOF"
                "Expected '$expected' but found $found at position $pos"
            }
            pos++
        }

        private fun peek(expected: Char): Boolean = pos < input.length && input[pos] == expected

        private fun nextChar(): Char {
            require(pos < input.length) { "Unexpected end of JSON" }
            return input[pos++]
        }

        private fun checkDepth(depth: Int) {
            require(depth <= MAX_JSON_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_JSON_DEPTH" }
        }
    }
}
