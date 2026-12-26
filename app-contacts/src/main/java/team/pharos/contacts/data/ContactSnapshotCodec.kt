package team.pharos.contacts.data

import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PostalAddressEntry

/**
 * Pure-Kotlin deterministic JSON serializer and deserializer for [ContactRecord].
 * Avoids Android's stubbed `org.json` runtime so JVM unit tests execute cleanly.
 */
object ContactSnapshotCodec {
    const val MAX_PAYLOAD_CHARS = 32 * 1024 * 1024
    const val MAX_CONTACTS = 25_000
    private const val MAX_DEPTH = 16
    private const val HEX_CHARS = "0123456789abcdef"

    fun encode(contact: ContactRecord): String {
        val sb = StringBuilder(256)
        writeContact(sb, contact)
        return sb.toString()
    }

    fun decode(json: String): ContactRecord {
        validatePayloadSize(json)
        val reader = JsonReader(json)
        reader.skipWhitespace()
        val contact = reader.readContact(depth = 1)
        reader.skipWhitespace()
        require(reader.isAtEnd()) { "Unexpected trailing content at position ${reader.pos}" }
        return contact
    }

    fun encodeList(contacts: List<ContactRecord>): String {
        require(contacts.size <= MAX_CONTACTS) {
            "Contact snapshot exceeds maximum count of $MAX_CONTACTS"
        }
        val sb = StringBuilder(64 + contacts.size * 256)
        sb.append('[')
        contacts.forEachIndexed { index, contact ->
            if (index > 0) sb.append(',')
            writeContact(sb, contact)
            require(sb.length <= MAX_PAYLOAD_CHARS) {
                "Contact snapshot JSON exceeds maximum length of $MAX_PAYLOAD_CHARS characters"
            }
        }
        sb.append(']')
        return sb.toString()
    }

    fun decodeList(json: String): List<ContactRecord> {
        validatePayloadSize(json)
        val reader = JsonReader(json)
        reader.skipWhitespace()
        val contacts = reader.readContactList(depth = 1)
        reader.skipWhitespace()
        require(reader.isAtEnd()) { "Unexpected trailing content at position ${reader.pos}" }
        return contacts
    }

    private fun validatePayloadSize(json: String) {
        require(json.isNotBlank()) { "Contact snapshot JSON is empty" }
        require(json.length <= MAX_PAYLOAD_CHARS) {
            "Contact snapshot JSON exceeds maximum length of $MAX_PAYLOAD_CHARS characters"
        }
    }

    private fun writeContact(sb: StringBuilder, contact: ContactRecord) {
        sb.append('{')
        writeKey(sb, "id", comma = false)
        sb.append(contact.id)
        writeStringField(sb, "displayName", contact.displayName)
        writeStringListField(sb, "phones", contact.phones)
        writeStringListField(sb, "emails", contact.emails)
        writeStringField(sb, "note", contact.note)
        writeStringField(sb, "organization", contact.organization)
        writeStringField(sb, "title", contact.title)
        writeNullableStringField(sb, "birthday", contact.birthday)
        writeBooleanField(sb, "favorite", contact.favorite)
        writeStringListField(sb, "tags", contact.tags.sorted())
        writeNullableLongField(sb, "rawContactId", contact.rawContactId)
        writeNullableStringField(sb, "lookupKey", contact.lookupKey)
        writeNullableStringField(sb, "accountName", contact.accountName)
        writeNullableStringField(sb, "accountType", contact.accountType)
        writeNullableStringField(sb, "photoUri", contact.photoUri)
        writeNullableStringField(sb, "ringtoneUri", contact.ringtoneUri)
        writeAddressListField(sb, "addresses", contact.addresses)
        writeStringListField(sb, "websites", contact.websites)
        writeStringListField(sb, "groups", contact.groups.sorted())
        writePhoneEntryListField(sb, "phoneEntries", contact.phoneEntries)
        writeEmailEntryListField(sb, "emailEntries", contact.emailEntries)
        sb.append('}')
    }

    private fun writeAddressListField(
        sb: StringBuilder,
        name: String,
        addresses: List<PostalAddressEntry>
    ) {
        writeKey(sb, name, comma = true)
        sb.append('[')
        addresses.forEachIndexed { index, entry ->
            if (index > 0) sb.append(',')
            sb.append('{')
            writeStringField(sb, "formatted", entry.formatted, comma = false)
            writeStringField(sb, "type", entry.type.name)
            writeNullableStringField(sb, "label", entry.label)
            sb.append('}')
        }
        sb.append(']')
    }

    private fun writePhoneEntryListField(
        sb: StringBuilder,
        name: String,
        entries: List<PhoneEntry>
    ) {
        writeKey(sb, name, comma = true)
        sb.append('[')
        entries.forEachIndexed { index, entry ->
            if (index > 0) sb.append(',')
            sb.append('{')
            writeStringField(sb, "number", entry.number, comma = false)
            writeStringField(sb, "type", entry.type.name)
            writeNullableStringField(sb, "label", entry.label)
            writeBooleanField(sb, "isPrimary", entry.isPrimary)
            sb.append('}')
        }
        sb.append(']')
    }

    private fun writeEmailEntryListField(
        sb: StringBuilder,
        name: String,
        entries: List<EmailEntry>
    ) {
        writeKey(sb, name, comma = true)
        sb.append('[')
        entries.forEachIndexed { index, entry ->
            if (index > 0) sb.append(',')
            sb.append('{')
            writeStringField(sb, "address", entry.address, comma = false)
            writeStringField(sb, "type", entry.type.name)
            writeNullableStringField(sb, "label", entry.label)
            writeBooleanField(sb, "isPrimary", entry.isPrimary)
            sb.append('}')
        }
        sb.append(']')
    }

    private fun writeStringListField(sb: StringBuilder, name: String, values: List<String>) {
        writeKey(sb, name, comma = true)
        sb.append('[')
        values.forEachIndexed { index, item ->
            if (index > 0) sb.append(',')
            writeQuotedString(sb, item)
        }
        sb.append(']')
    }

    private fun writeKey(sb: StringBuilder, name: String, comma: Boolean) {
        if (comma) sb.append(',')
        writeQuotedString(sb, name)
        sb.append(':')
    }

    private fun writeStringField(
        sb: StringBuilder,
        name: String,
        value: String,
        comma: Boolean = true
    ) {
        writeKey(sb, name, comma)
        writeQuotedString(sb, value)
    }

    private fun writeNullableStringField(sb: StringBuilder, name: String, value: String?) {
        writeKey(sb, name, comma = true)
        if (value == null) sb.append("null") else writeQuotedString(sb, value)
    }

    private fun writeNullableLongField(sb: StringBuilder, name: String, value: Long?) {
        writeKey(sb, name, comma = true)
        if (value == null) sb.append("null") else sb.append(value)
    }

    private fun writeBooleanField(sb: StringBuilder, name: String, value: Boolean) {
        writeKey(sb, name, comma = true)
        sb.append(value)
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

    private fun parseFieldType(raw: String, fallback: ContactFieldType): ContactFieldType =
        ContactFieldType.entries.firstOrNull { it.name == raw } ?: fallback

    private class JsonReader(private val input: String) {
        var pos: Int = 0
            private set

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length) {
                val ch = input[pos]
                if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                    pos++
                } else {
                    break
                }
            }
        }

        fun readContactList(depth: Int): List<ContactRecord> {
            var count = 0
            return readArray(depth) { itemDepth ->
                count++
                require(count <= MAX_CONTACTS) {
                    "Contact snapshot exceeds maximum count of $MAX_CONTACTS"
                }
                readContact(itemDepth)
            }
        }

        fun readContact(depth: Int): ContactRecord {
            var id: Long? = null
            var displayName: String? = null
            var phones: List<String> = emptyList()
            var emails: List<String> = emptyList()
            var note = ""
            var organization = ""
            var title = ""
            var birthday: String? = null
            var favorite = false
            var tags: Set<String> = emptySet()
            var rawContactId: Long? = null
            var lookupKey: String? = null
            var accountName: String? = null
            var accountType: String? = null
            var photoUri: String? = null
            var ringtoneUri: String? = null
            var addresses: List<PostalAddressEntry> = emptyList()
            var websites: List<String> = emptyList()
            var groups: Set<String> = emptySet()
            var phoneEntries: List<PhoneEntry> = emptyList()
            var emailEntries: List<EmailEntry> = emptyList()

            readObject(depth) { key ->
                when (key) {
                    "id" -> id = readLong()
                    "displayName" -> displayName = readString()
                    "phones" -> phones = readArray(depth + 1) { readString() }
                    "emails" -> emails = readArray(depth + 1) { readString() }
                    "note" -> note = readString()
                    "organization" -> organization = readString()
                    "title" -> title = readString()
                    "birthday" -> birthday = readNullableString()
                    "favorite" -> favorite = readBoolean()
                    "tags" -> tags = readArray(depth + 1) { readString() }.toSet()
                    "rawContactId" -> rawContactId = readNullableLong()
                    "lookupKey" -> lookupKey = readNullableString()
                    "accountName" -> accountName = readNullableString()
                    "accountType" -> accountType = readNullableString()
                    "photoUri" -> photoUri = readNullableString()
                    "ringtoneUri" -> ringtoneUri = readNullableString()
                    "addresses" -> addresses = readArray(depth + 1) { d -> readAddress(d) }
                    "websites" -> websites = readArray(depth + 1) { readString() }
                    "groups" -> groups = readArray(depth + 1) { readString() }.toSet()
                    "phoneEntries" -> phoneEntries = readArray(depth + 1) { d -> readPhoneEntry(d) }
                    "emailEntries" -> emailEntries = readArray(depth + 1) { d -> readEmailEntry(d) }
                    else -> skipValue(depth + 1)
                }
            }

            return ContactRecord(
                id = requireNotNull(id) { "Missing required field: id" },
                displayName = requireNotNull(displayName) { "Missing required field: displayName" },
                phones = phones,
                emails = emails,
                note = note,
                organization = organization,
                title = title,
                birthday = birthday,
                favorite = favorite,
                tags = tags,
                rawContactId = rawContactId,
                lookupKey = lookupKey,
                accountName = accountName,
                accountType = accountType,
                photoUri = photoUri,
                ringtoneUri = ringtoneUri,
                addresses = addresses,
                websites = websites,
                groups = groups,
                phoneEntries = phoneEntries,
                emailEntries = emailEntries
            )
        }

        private fun readAddress(depth: Int): PostalAddressEntry {
            var formatted: String? = null
            var type = ContactFieldType.HOME
            var label: String? = null
            readObject(depth) { key ->
                when (key) {
                    "formatted" -> formatted = readString()
                    "type" -> type = parseFieldType(readString(), ContactFieldType.HOME)
                    "label" -> label = readNullableString()
                    else -> skipValue(depth + 1)
                }
            }
            return PostalAddressEntry(
                formatted = requireNotNull(formatted) { "Missing required field: formatted" },
                type = type,
                label = label
            )
        }

        private fun readPhoneEntry(depth: Int): PhoneEntry {
            var number: String? = null
            var type = ContactFieldType.MOBILE
            var label: String? = null
            var isPrimary = false
            readObject(depth) { key ->
                when (key) {
                    "number" -> number = readString()
                    "type" -> type = parseFieldType(readString(), ContactFieldType.MOBILE)
                    "label" -> label = readNullableString()
                    "isPrimary" -> isPrimary = readBoolean()
                    else -> skipValue(depth + 1)
                }
            }
            return PhoneEntry(
                number = requireNotNull(number) { "Missing required field: number" },
                type = type,
                label = label,
                isPrimary = isPrimary
            )
        }

        private fun readEmailEntry(depth: Int): EmailEntry {
            var address: String? = null
            var type = ContactFieldType.HOME
            var label: String? = null
            var isPrimary = false
            readObject(depth) { key ->
                when (key) {
                    "address" -> address = readString()
                    "type" -> type = parseFieldType(readString(), ContactFieldType.HOME)
                    "label" -> label = readNullableString()
                    "isPrimary" -> isPrimary = readBoolean()
                    else -> skipValue(depth + 1)
                }
            }
            return EmailEntry(
                address = requireNotNull(address) { "Missing required field: address" },
                type = type,
                label = label,
                isPrimary = isPrimary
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

        private fun <T> readArray(depth: Int, readItem: (Int) -> T): List<T> {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            val result = ArrayList<T>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                skipWhitespace()
                result.add(readItem(depth + 1))
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
        }

        private fun readNullableString(): String? {
            skipWhitespace()
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            return readString()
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

        private fun readNullableLong(): Long? {
            skipWhitespace()
            if (input.startsWith("null", pos)) {
                pos += 4
                return null
            }
            return readLong()
        }

        private fun readLong(): Long {
            skipWhitespace()
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > start) { "Expected integer at position $start" }
            val token = input.substring(start, pos)
            return token.toLongOrNull()
                ?: throw IllegalArgumentException("Invalid long '$token' at position $start")
        }

        private fun readBoolean(): Boolean {
            skipWhitespace()
            return when {
                input.startsWith("true", pos) -> {
                    pos += 4
                    true
                }
                input.startsWith("false", pos) -> {
                    pos += 5
                    false
                }
                else -> throw IllegalArgumentException("Expected boolean at position $pos")
            }
        }

        private fun skipValue(depth: Int) {
            checkDepth(depth)
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON" }
            when (input[pos]) {
                '"' -> readString()
                '{' -> readObject(depth) { skipValue(depth + 1) }
                '[' -> readArray(depth) { d -> skipValue(d) }
                't' -> consumeLiteral("true")
                'f' -> consumeLiteral("false")
                'n' -> consumeLiteral("null")
                '-', in '0'..'9' -> skipNumber()
                else -> throw IllegalArgumentException("Unexpected token '${input[pos]}' at position $pos")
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
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
        }
    }
}
