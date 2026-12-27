package team.pharos.files.remote

import java.util.Locale

object RemoteJsonCodec {
    const val MAX_PROFILES = 64
    const val MAX_KEYS = 32
    const val MAX_HOST_KEYS = 256
    const val MAX_JSON_CHARS = 512_000

    private const val MAX_NESTING_DEPTH = 16

    private val FORBIDDEN_SECRET_KEYS = setOf(
        "password",
        "passwd",
        "pwd",
        "token",
        "access_token",
        "refresh_token",
        "id_token",
        "passphrase",
        "privatekey",
        "private_key",
        "sshprivatekey",
        "secret",
        "client_secret",
        "authorization",
        "cookie",
        "api_key",
        "apikey"
    )

    private val PROFILE_KEYS = setOf(
        "id",
        "label",
        "protocol",
        "host",
        "port",
        "basePath",
        "username",
        "authMode",
        "sshKeyId",
        "domain",
        "shareName",
        "allowPlaintextFtp",
        "requireSmbEncryption",
        "createdAtMillis",
        "updatedAtMillis"
    )

    private val SSH_KEY_KEYS = setOf(
        "id",
        "label",
        "algorithm",
        "fingerprintSha256",
        "publicKeyOpenSsh",
        "createdAtMillis"
    )

    private val HOST_KEY_KEYS = setOf(
        "hostKeyId",
        "host",
        "port",
        "algorithm",
        "fingerprintSha256",
        "trustedAtMillis"
    )

    fun encodeProfiles(profiles: List<RemoteProfile>): String {
        require(profiles.size <= MAX_PROFILES) {
            "Profile count ${profiles.size} exceeds limit $MAX_PROFILES"
        }
        val seenIds = HashSet<String>(profiles.size)
        val validated = profiles.map { profile ->
            val clean = validateProfile(profile)
            require(seenIds.add(clean.id)) { "Duplicate profile id" }
            clean
        }
        val out = StringBuilder(validated.size * 160 + 2)
        out.append('[')
        validated.forEachIndexed { index, profile ->
            if (index > 0) out.append(',')
            appendProfileJson(out, profile)
        }
        out.append(']')
        return checkEncodedSize(out.toString())
    }

    fun decodeProfiles(json: String): List<RemoteProfile> {
        val array = parseRootArray(json, MAX_PROFILES, "profiles")
        val seenIds = HashSet<String>(array.size)
        return array.map { element ->
            val obj = expectObject(element, "profile")
            checkObjectKeys(obj, PROFILE_KEYS, "profile")
            val profile = RemoteProfile(
                id = requireString(obj, "id"),
                label = requireString(obj, "label"),
                protocol = parseEnum(requireString(obj, "protocol"), "protocol"),
                host = requireString(obj, "host"),
                port = requireInt(obj, "port"),
                basePath = optionalString(obj, "basePath", "/"),
                username = optionalString(obj, "username", ""),
                authMode = optionalStringOrNull(obj, "authMode")
                    ?.let { parseEnum<RemoteAuthMode>(it, "authMode") }
                    ?: RemoteAuthMode.PASSWORD,
                sshKeyId = optionalNullableString(obj, "sshKeyId"),
                domain = optionalString(obj, "domain", ""),
                shareName = optionalString(obj, "shareName", ""),
                allowPlaintextFtp = optionalBoolean(obj, "allowPlaintextFtp", false),
                requireSmbEncryption = optionalBoolean(obj, "requireSmbEncryption", true),
                createdAtMillis = optionalLong(obj, "createdAtMillis", 0L),
                updatedAtMillis = optionalLong(obj, "updatedAtMillis", 0L)
            )
            val validated = validateProfile(profile)
            require(seenIds.add(validated.id)) { "Duplicate profile id" }
            validated
        }
    }

    fun encodeSshKeys(keys: List<SshKeyMetadata>): String {
        require(keys.size <= MAX_KEYS) {
            "SSH key count ${keys.size} exceeds limit $MAX_KEYS"
        }
        val seenIds = HashSet<String>(keys.size)
        val validated = keys.map { key ->
            val clean = validateSshKeyMetadata(key)
            require(seenIds.add(clean.id)) { "Duplicate SSH key id" }
            clean
        }
        val out = StringBuilder(validated.size * 256 + 2)
        out.append('[')
        validated.forEachIndexed { index, key ->
            if (index > 0) out.append(',')
            appendSshKeyJson(out, key)
        }
        out.append(']')
        return checkEncodedSize(out.toString())
    }

    fun decodeSshKeys(json: String): List<SshKeyMetadata> {
        val array = parseRootArray(json, MAX_KEYS, "sshKeys")
        val seenIds = HashSet<String>(array.size)
        return array.map { element ->
            val obj = expectObject(element, "sshKey")
            checkObjectKeys(obj, SSH_KEY_KEYS, "sshKey")
            val key = SshKeyMetadata(
                id = requireString(obj, "id"),
                label = requireString(obj, "label"),
                algorithm = requireString(obj, "algorithm"),
                fingerprintSha256 = requireString(obj, "fingerprintSha256"),
                publicKeyOpenSsh = requireString(obj, "publicKeyOpenSsh"),
                createdAtMillis = requireLong(obj, "createdAtMillis")
            )
            val validated = validateSshKeyMetadata(key)
            require(seenIds.add(validated.id)) { "Duplicate SSH key id" }
            validated
        }
    }

    fun encodeHostKeys(entries: List<TofuHostKeyEntry>): String {
        require(entries.size <= MAX_HOST_KEYS) {
            "Host key count ${entries.size} exceeds limit $MAX_HOST_KEYS"
        }
        val seenIds = HashSet<String>(entries.size)
        val validated = entries.map { entry ->
            val clean = validateTofuHostKeyEntry(entry)
            require(seenIds.add(clean.hostKeyId)) { "Duplicate host key id" }
            clean
        }
        val out = StringBuilder(validated.size * 160 + 2)
        out.append('[')
        validated.forEachIndexed { index, entry ->
            if (index > 0) out.append(',')
            appendHostKeyJson(out, entry)
        }
        out.append(']')
        return checkEncodedSize(out.toString())
    }

    fun decodeHostKeys(json: String): List<TofuHostKeyEntry> {
        val array = parseRootArray(json, MAX_HOST_KEYS, "hostKeys")
        val seenIds = HashSet<String>(array.size)
        return array.map { element ->
            val obj = expectObject(element, "hostKey")
            checkObjectKeys(obj, HOST_KEY_KEYS, "hostKey")
            val entry = TofuHostKeyEntry(
                hostKeyId = requireString(obj, "hostKeyId"),
                host = requireString(obj, "host"),
                port = requireInt(obj, "port"),
                algorithm = requireString(obj, "algorithm"),
                fingerprintSha256 = requireString(obj, "fingerprintSha256"),
                trustedAtMillis = requireLong(obj, "trustedAtMillis")
            )
            val validated = validateTofuHostKeyEntry(entry)
            require(seenIds.add(validated.hostKeyId)) { "Duplicate host key id" }
            validated
        }
    }

    private fun checkEncodedSize(encoded: String): String {
        require(encoded.length <= MAX_JSON_CHARS) {
            "Encoded JSON exceeds max size of $MAX_JSON_CHARS chars"
        }
        return encoded
    }

    private fun appendProfileJson(out: StringBuilder, profile: RemoteProfile) {
        out.append('{')
        appendField(out, "id", profile.id, first = true)
        appendField(out, "label", profile.label)
        appendField(out, "protocol", profile.protocol.name)
        appendField(out, "host", profile.host)
        appendIntField(out, "port", profile.port)
        appendField(out, "basePath", profile.basePath)
        appendField(out, "username", profile.username)
        appendField(out, "authMode", profile.authMode.name)
        appendNullableField(out, "sshKeyId", profile.sshKeyId)
        appendField(out, "domain", profile.domain)
        appendField(out, "shareName", profile.shareName)
        appendBooleanField(out, "allowPlaintextFtp", profile.allowPlaintextFtp)
        appendBooleanField(out, "requireSmbEncryption", profile.requireSmbEncryption)
        appendLongField(out, "createdAtMillis", profile.createdAtMillis)
        appendLongField(out, "updatedAtMillis", profile.updatedAtMillis)
        out.append('}')
    }

    private fun appendSshKeyJson(out: StringBuilder, key: SshKeyMetadata) {
        out.append('{')
        appendField(out, "id", key.id, first = true)
        appendField(out, "label", key.label)
        appendField(out, "algorithm", key.algorithm)
        appendField(out, "fingerprintSha256", key.fingerprintSha256)
        appendField(out, "publicKeyOpenSsh", key.publicKeyOpenSsh)
        appendLongField(out, "createdAtMillis", key.createdAtMillis)
        out.append('}')
    }

    private fun appendHostKeyJson(out: StringBuilder, entry: TofuHostKeyEntry) {
        out.append('{')
        appendField(out, "hostKeyId", entry.hostKeyId, first = true)
        appendField(out, "host", entry.host)
        appendIntField(out, "port", entry.port)
        appendField(out, "algorithm", entry.algorithm)
        appendField(out, "fingerprintSha256", entry.fingerprintSha256)
        appendLongField(out, "trustedAtMillis", entry.trustedAtMillis)
        out.append('}')
    }

    private fun appendField(out: StringBuilder, name: String, value: String, first: Boolean = false) {
        if (!first) out.append(',')
        appendJsonString(out, name)
        out.append(':')
        appendJsonString(out, value)
    }

    private fun appendNullableField(out: StringBuilder, name: String, value: String?) {
        out.append(',')
        appendJsonString(out, name)
        out.append(':')
        if (value == null) {
            out.append("null")
        } else {
            appendJsonString(out, value)
        }
    }

    private fun appendIntField(out: StringBuilder, name: String, value: Int) {
        out.append(',')
        appendJsonString(out, name)
        out.append(':')
        out.append(value)
    }

    private fun appendLongField(out: StringBuilder, name: String, value: Long) {
        out.append(',')
        appendJsonString(out, name)
        out.append(':')
        out.append(value)
    }

    private fun appendBooleanField(out: StringBuilder, name: String, value: Boolean) {
        out.append(',')
        appendJsonString(out, name)
        out.append(':')
        out.append(value)
    }

    private fun appendJsonString(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        out.append("\\u")
                        out.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
    }

    private fun parseRootArray(json: String, maxItems: Int, label: String): List<Any?> {
        require(json.length <= MAX_JSON_CHARS) {
            "JSON input exceeds max size of $MAX_JSON_CHARS chars"
        }
        val parser = JsonParser(json, MAX_NESTING_DEPTH)
        val root = parser.parse()
        val list = root as? List<*>
            ?: throw IllegalArgumentException("Expected JSON array for $label")
        require(list.size <= maxItems) {
            "Array size ${list.size} for $label exceeds limit $maxItems"
        }
        return list
    }

    @Suppress("UNCHECKED_CAST")
    private fun expectObject(value: Any?, label: String): Map<String, Any?> {
        return value as? Map<String, Any?>
            ?: throw IllegalArgumentException("Expected JSON object for $label")
    }

    private fun checkObjectKeys(obj: Map<String, Any?>, allowed: Set<String>, label: String) {
        for (key in obj.keys) {
            require(key.lowercase(Locale.ROOT) !in FORBIDDEN_SECRET_KEYS) {
                "Forbidden secret field '$key' in $label JSON"
            }
            require(key in allowed) {
                "Unknown field '$key' in $label JSON"
            }
        }
    }

    private fun requireString(obj: Map<String, Any?>, key: String): String {
        require(obj.containsKey(key)) { "Missing required string field '$key'" }
        return obj[key] as? String
            ?: throw IllegalArgumentException("Field '$key' must be a string")
    }

    private fun optionalString(obj: Map<String, Any?>, key: String, default: String): String {
        if (!obj.containsKey(key)) return default
        return obj[key] as? String
            ?: throw IllegalArgumentException("Field '$key' must be a string")
    }

    private fun optionalStringOrNull(obj: Map<String, Any?>, key: String): String? {
        if (!obj.containsKey(key) || obj[key] == null) return null
        return obj[key] as? String
            ?: throw IllegalArgumentException("Field '$key' must be a string or null")
    }

    private fun optionalNullableString(obj: Map<String, Any?>, key: String): String? {
        if (!obj.containsKey(key)) return null
        val value = obj[key] ?: return null
        return value as? String
            ?: throw IllegalArgumentException("Field '$key' must be a string or null")
    }

    private fun requireInt(obj: Map<String, Any?>, key: String): Int {
        val number = requireLong(obj, key)
        require(number in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
            "Field '$key' is out of Int range"
        }
        return number.toInt()
    }

    private fun requireLong(obj: Map<String, Any?>, key: String): Long {
        require(obj.containsKey(key)) { "Missing required integer field '$key'" }
        return obj[key] as? Long
            ?: throw IllegalArgumentException("Field '$key' must be an integer")
    }

    private fun optionalLong(obj: Map<String, Any?>, key: String, default: Long): Long {
        if (!obj.containsKey(key)) return default
        return obj[key] as? Long
            ?: throw IllegalArgumentException("Field '$key' must be an integer")
    }

    private fun optionalBoolean(obj: Map<String, Any?>, key: String, default: Boolean): Boolean {
        if (!obj.containsKey(key)) return default
        return obj[key] as? Boolean
            ?: throw IllegalArgumentException("Field '$key' must be a boolean")
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String, fieldName: String): T {
        return try {
            enumValueOf<T>(raw)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid value for $fieldName")
        }
    }

    private class JsonParser(
        private val input: String,
        private val maxDepth: Int
    ) {
        private var pos = 0

        fun parse(): Any? {
            skipWhitespace()
            val value = parseValue(depth = 0)
            skipWhitespace()
            if (pos != input.length) {
                throw IllegalArgumentException("Unexpected trailing content at index $pos")
            }
            return value
        }

        private fun parseValue(depth: Int): Any? {
            if (depth > maxDepth) {
                throw IllegalArgumentException("JSON nesting exceeds max depth of $maxDepth")
            }
            if (pos >= input.length) {
                throw IllegalArgumentException("Unexpected end of JSON input")
            }
            return when (val ch = input[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') {
                    throw IllegalArgumentException("Expected object key string at index $pos")
                }
                val key = parseString()
                if (map.containsKey(key)) {
                    throw IllegalArgumentException("Duplicate JSON key '$key'")
                }
                skipWhitespace()
                expect(':')
                skipWhitespace()
                map[key] = parseValue(depth)
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(depth: Int): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = ArrayList<Any?>()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                skipWhitespace()
                list.add(parseValue(depth))
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val out = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return out.toString()
                    ch == '\\' -> out.append(parseEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException(
                        "Unescaped control character in JSON string at index ${pos - 1}"
                    )
                    else -> out.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseEscape(): Char {
            if (pos >= input.length) {
                throw IllegalArgumentException("Unterminated escape sequence")
            }
            return when (val esc = input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> parseUnicodeEscape()
                else -> throw IllegalArgumentException("Invalid escape sequence '\\$esc' at index ${pos - 1}")
            }
        }

        private fun parseUnicodeEscape(): Char {
            if (pos + 4 > input.length) {
                throw IllegalArgumentException("Truncated Unicode escape at index $pos")
            }
            val hex = input.substring(pos, pos + 4)
            pos += 4
            var codePoint = 0
            for (ch in hex) {
                val digit = when (ch) {
                    in '0'..'9' -> ch - '0'
                    in 'a'..'f' -> ch - 'a' + 10
                    in 'A'..'F' -> ch - 'A' + 10
                    else -> throw IllegalArgumentException("Invalid hex digit '$ch' in Unicode escape")
                }
                codePoint = (codePoint shl 4) or digit
            }
            return codePoint.toChar()
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') {
                pos++
            }
            if (pos >= input.length || input[pos] !in '0'..'9') {
                throw IllegalArgumentException("Invalid number at index $start")
            }
            if (input[pos] == '0') {
                pos++
                if (pos < input.length && input[pos] in '0'..'9') {
                    throw IllegalArgumentException("Leading zero not allowed in JSON number at index $start")
                }
            } else {
                while (pos < input.length && input[pos] in '0'..'9') {
                    pos++
                }
            }

            var isFloating = false
            if (pos < input.length && input[pos] == '.') {
                isFloating = true
                pos++
                if (pos >= input.length || input[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid fractional number at index $start")
                }
                while (pos < input.length && input[pos] in '0'..'9') {
                    pos++
                }
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                isFloating = true
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) {
                    pos++
                }
                if (pos >= input.length || input[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid exponent in JSON number at index $start")
                }
                while (pos < input.length && input[pos] in '0'..'9') {
                    pos++
                }
            }

            val token = input.substring(start, pos)
            return if (isFloating) {
                token.toDoubleOrNull()
                    ?: throw IllegalArgumentException("Invalid floating-point number '$token'")
            } else {
                token.toLongOrNull()
                    ?: throw IllegalArgumentException("Integer out of Long range '$token'")
            }
        }

        private fun parseLiteral(expected: String, result: Any?): Any? {
            if (!input.startsWith(expected, startIndex = pos)) {
                throw IllegalArgumentException("Expected '$expected' at index $pos")
            }
            pos += expected.length
            return result
        }

        private fun skipWhitespace() {
            while (pos < input.length) {
                when (input[pos]) {
                    ' ', '\t', '\n', '\r' -> pos++
                    else -> return
                }
            }
        }

        private fun peek(): Char? = if (pos < input.length) input[pos] else null

        private fun expect(expected: Char) {
            if (pos >= input.length || input[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' at index $pos")
            }
            pos++
        }
    }
}
