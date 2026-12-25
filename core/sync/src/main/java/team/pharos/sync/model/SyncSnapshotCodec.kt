package team.pharos.sync.model

import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin JSON serializer and parser for [SyncSnapshot].
 * Avoids Android's stubbed `org.json` runtime in local JVM unit tests.
 */
object SyncSnapshotCodec {
    private const val MAX_PAYLOAD_BYTES = 50 * 1024 * 1024
    private const val MAX_DEPTH = 32
    private const val HEX_CHARS = "0123456789abcdef"

    fun encode(snapshot: SyncSnapshot): ByteArray {
        val sb = StringBuilder(256 + snapshot.entities.size * 128)
        sb.append('{')
        writeStringField(sb, "appId", snapshot.appId, comma = false)
        sb.append(",\"schemaVersion\":").append(snapshot.schemaVersion)
        writeStringField(sb, "deviceId", snapshot.deviceId, comma = true)
        writeStringField(sb, "hlcTimestamp", snapshot.hlcTimestamp, comma = true)
        sb.append(",\"entities\":[")
        snapshot.entities.forEachIndexed { index, entity ->
            if (index > 0) sb.append(',')
            writeEntity(sb, entity)
        }
        sb.append(']')
        writeStringField(sb, "sha256", snapshot.sha256, comma = true)
        sb.append('}')
        return sb.toString().toByteArray(StandardCharsets.UTF_8)
    }

    fun decode(bytes: ByteArray): SyncSnapshot {
        require(bytes.isNotEmpty()) { "Snapshot payload is empty" }
        require(bytes.size <= MAX_PAYLOAD_BYTES) {
            "Snapshot payload exceeds maximum size of $MAX_PAYLOAD_BYTES bytes"
        }
        val text = String(bytes, StandardCharsets.UTF_8)
        val reader = JsonReader(text)
        reader.skipWhitespace()
        val snapshot = reader.readSnapshot()
        reader.skipWhitespace()
        require(reader.isAtEnd()) { "Unexpected trailing content at position ${reader.pos}" }
        return snapshot
    }

    private fun writeEntity(sb: StringBuilder, entity: SyncEntity) {
        sb.append('{')
        writeStringField(sb, "entityId", entity.entityId, comma = false)
        writeStringField(sb, "entityType", entity.entityType, comma = true)
        sb.append(",\"fields\":{")
        val sortedKeys = entity.fields.keys.sorted()
        sortedKeys.forEachIndexed { index, key ->
            if (index > 0) sb.append(',')
            writeQuotedString(sb, key)
            sb.append(':')
            writeFieldValue(sb, entity.fields.getValue(key))
        }
        sb.append('}')
        writeStringField(sb, "updatedHlc", entity.updatedHlc, comma = true)
        sb.append(",\"deleted\":").append(entity.deleted)
        sb.append('}')
    }

    private fun writeFieldValue(sb: StringBuilder, field: SyncFieldValue) {
        sb.append('{')
        writeStringField(sb, "value", field.value, comma = false)
        writeStringField(sb, "hlc", field.hlc, comma = true)
        sb.append(",\"deleted\":").append(field.deleted)
        sb.append('}')
    }

    private fun writeStringField(sb: StringBuilder, name: String, value: String, comma: Boolean) {
        if (comma) sb.append(',')
        writeQuotedString(sb, name)
        sb.append(':')
        writeQuotedString(sb, value)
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

        fun readSnapshot(): SyncSnapshot {
            var appId: String? = null
            var schemaVersion: Int? = null
            var deviceId: String? = null
            var hlcTimestamp: String? = null
            var entities: List<SyncEntity>? = null
            var sha256: String? = null

            readObject(depth = 1) { key ->
                when (key) {
                    "appId" -> appId = readString()
                    "schemaVersion" -> schemaVersion = readInt()
                    "deviceId" -> deviceId = readString()
                    "hlcTimestamp" -> hlcTimestamp = readString()
                    "entities" -> entities = readEntities(depth = 2)
                    "sha256" -> sha256 = readString()
                    else -> skipValue(depth = 2)
                }
            }

            return SyncSnapshot(
                appId = requireNotNull(appId) { "Missing required field: appId" },
                schemaVersion = requireNotNull(schemaVersion) { "Missing required field: schemaVersion" },
                deviceId = requireNotNull(deviceId) { "Missing required field: deviceId" },
                hlcTimestamp = requireNotNull(hlcTimestamp) { "Missing required field: hlcTimestamp" },
                entities = requireNotNull(entities) { "Missing required field: entities" },
                sha256 = requireNotNull(sha256) { "Missing required field: sha256" }
            )
        }

        private fun readEntities(depth: Int): List<SyncEntity> {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            val result = ArrayList<SyncEntity>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                result.add(readEntity(depth + 1))
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']' in entities array at position ${pos - 1}")
                }
            }
        }

        private fun readEntity(depth: Int): SyncEntity {
            var entityId: String? = null
            var entityType: String? = null
            var fields: Map<String, SyncFieldValue>? = null
            var updatedHlc: String? = null
            var deleted = false

            readObject(depth) { key ->
                when (key) {
                    "entityId" -> entityId = readString()
                    "entityType" -> entityType = readString()
                    "fields" -> fields = readFieldMap(depth + 1)
                    "updatedHlc" -> updatedHlc = readString()
                    "deleted" -> deleted = readBoolean()
                    else -> skipValue(depth + 1)
                }
            }

            return SyncEntity(
                entityId = requireNotNull(entityId) { "Missing required field: entityId" },
                entityType = requireNotNull(entityType) { "Missing required field: entityType" },
                fields = requireNotNull(fields) { "Missing required field: fields" },
                updatedHlc = requireNotNull(updatedHlc) { "Missing required field: updatedHlc" },
                deleted = deleted
            )
        }

        private fun readFieldMap(depth: Int): Map<String, SyncFieldValue> {
            val map = LinkedHashMap<String, SyncFieldValue>()
            readObject(depth) { fieldName ->
                map[fieldName] = readFieldValue(depth + 1)
            }
            return map
        }

        private fun readFieldValue(depth: Int): SyncFieldValue {
            var value: String? = null
            var hlc: String? = null
            var deleted = false

            readObject(depth) { key ->
                when (key) {
                    "value" -> value = readString()
                    "hlc" -> hlc = readString()
                    "deleted" -> deleted = readBoolean()
                    else -> skipValue(depth + 1)
                }
            }

            return SyncFieldValue(
                value = requireNotNull(value) { "Missing required field: value" },
                hlc = requireNotNull(hlc) { "Missing required field: hlc" },
                deleted = deleted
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

        private fun readInt(): Int {
            skipWhitespace()
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > start) { "Expected integer at position $start" }
            val token = input.substring(start, pos)
            return token.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid integer '$token' at position $start")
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
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
        }
    }
}
