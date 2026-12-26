package team.pharos.sync.oauth

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.KeystoreKeyInvalidatedException
import team.pharos.crypto.KeystoreKeyManager
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

/**
 * OAuth 2.0 bearer credentials for a configured cloud sync provider.
 */
data class OAuthTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtMillis: Long,
    val scope: String? = null
) {
    /**
     * Returns `true` when the access token has expired or falls within
     * [skewMillis] of expiration.
     */
    fun isExpired(
        nowMillis: Long = System.currentTimeMillis(),
        skewMillis: Long = DEFAULT_EXPIRY_SKEW_MILLIS
    ): Boolean {
        val safeSkew = skewMillis.coerceAtLeast(0L)
        return nowMillis >= expiresAtMillis || (expiresAtMillis - nowMillis) <= safeSkew
    }

    override fun toString(): String {
        return "OAuthTokens(accessToken=<redacted>, " +
            "hasRefreshToken=${!refreshToken.isNullOrEmpty()}, " +
            "expiresAtMillis=$expiresAtMillis, " +
            "scope=${scope ?: "<none>"})"
    }

    companion object {
        const val DEFAULT_EXPIRY_SKEW_MILLIS = 60_000L
    }
}

/**
 * Persistence boundary for provider-scoped OAuth tokens.
 */
interface TokenStore {
    fun save(providerKey: String, tokens: OAuthTokens)
    fun load(providerKey: String): OAuthTokens?
    fun clear(providerKey: String)
}

/**
 * Thread-safe in-memory [TokenStore] intended for local unit tests.
 */
class InMemoryTokenStore : TokenStore {
    private val storage = ConcurrentHashMap<String, OAuthTokens>()

    override fun save(providerKey: String, tokens: OAuthTokens) {
        require(providerKey.isNotBlank()) { "Provider key must not be blank" }
        storage[providerKey] = tokens
    }

    override fun load(providerKey: String): OAuthTokens? {
        require(providerKey.isNotBlank()) { "Provider key must not be blank" }
        return storage[providerKey]
    }

    override fun clear(providerKey: String) {
        require(providerKey.isNotBlank()) { "Provider key must not be blank" }
        storage.remove(providerKey)
    }
}

/**
 * Encrypted [TokenStore] backed by private [SharedPreferences] and
 * [KeystoreKeyManager] (AES-256-GCM with `providerKey` bound as AAD).
 *
 * No plaintext tokens are ever written to disk.
 */
class KeystoreOAuthTokenStore(
    context: Context,
    private val keyManager: KeystoreKeyManager = KeystoreKeyManager()
) : TokenStore {
    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun save(providerKey: String, tokens: OAuthTokens) {
        require(providerKey.isNotBlank()) { "Provider key must not be blank" }
        val json = OAuthJsonCodec.encodeTokens(tokens)
        val encrypted = keyManager.encryptStringToBase64(json, associatedData = providerKey)
        preferences.edit {
            putString(providerKey, encrypted)
        }
    }

    override fun load(providerKey: String): OAuthTokens? {
        require(providerKey.isNotBlank()) { "Provider key must not be blank" }
        val encrypted = preferences.getString(providerKey, null) ?: return null
        return try {
            val json = keyManager.decryptStringFromBase64(encrypted, associatedData = providerKey)
            OAuthJsonCodec.decodeTokens(json)
        } catch (_: DecryptionAuthException) {
            null
        } catch (_: KeystoreKeyInvalidatedException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    override fun clear(providerKey: String) {
        require(providerKey.isNotBlank()) { "Provider key must not be blank" }
        preferences.edit {
            remove(providerKey)
        }
    }

    companion object {
        const val PREFS_NAME = "pharos_oauth_tokens"
    }
}

/**
 * Minimal pure-Kotlin JSON codec for OAuth payloads and stored token blobs.
 * Avoids Android's stubbed `org.json` runtime in local JVM unit tests.
 */
internal object OAuthJsonCodec {
    private const val MAX_JSON_BYTES = 64 * 1024
    private const val MAX_DEPTH = 8
    private const val HEX_CHARS = "0123456789abcdef"

    fun encodeTokens(tokens: OAuthTokens): String {
        val sb = StringBuilder(160)
        sb.append('{')
        writeKeyValueString(sb, "accessToken", tokens.accessToken, comma = false)
        writeNullableString(sb, "refreshToken", tokens.refreshToken, comma = true)
        sb.append(",\"expiresAtMillis\":").append(tokens.expiresAtMillis)
        writeNullableString(sb, "scope", tokens.scope, comma = true)
        sb.append('}')
        return sb.toString()
    }

    fun decodeTokens(json: String): OAuthTokens {
        val fields = parseFlatObject(json)
        val accessToken = fields["accessToken"] as? String
            ?: throw IllegalArgumentException("Missing accessToken field")
        require(accessToken.isNotBlank()) { "accessToken must not be blank" }

        val refreshToken = when (val raw = fields["refreshToken"]) {
            null -> null
            is String -> raw.ifBlank { null }
            else -> throw IllegalArgumentException("Invalid refreshToken field")
        }
        val expiresAtMillis = when (val raw = fields["expiresAtMillis"]) {
            is Long -> raw
            else -> throw IllegalArgumentException("Missing or invalid expiresAtMillis field")
        }
        val scope = when (val raw = fields["scope"]) {
            null -> null
            is String -> raw.ifBlank { null }
            else -> throw IllegalArgumentException("Invalid scope field")
        }

        return OAuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtMillis = expiresAtMillis,
            scope = scope
        )
    }

    fun parseFlatObject(json: String): Map<String, Any?> {
        require(json.isNotBlank()) { "JSON payload is empty" }
        val byteSize = json.toByteArray(StandardCharsets.UTF_8).size
        require(byteSize <= MAX_JSON_BYTES) {
            "JSON payload exceeds maximum size of $MAX_JSON_BYTES bytes"
        }
        val reader = JsonObjectReader(json)
        reader.skipWhitespace()
        val result = reader.readObject()
        reader.skipWhitespace()
        require(reader.isAtEnd()) { "Unexpected trailing JSON content at position ${reader.pos}" }
        return result
    }

    private fun writeKeyValueString(sb: StringBuilder, name: String, value: String, comma: Boolean) {
        if (comma) sb.append(',')
        writeQuotedString(sb, name)
        sb.append(':')
        writeQuotedString(sb, value)
    }

    private fun writeNullableString(sb: StringBuilder, name: String, value: String?, comma: Boolean) {
        if (comma) sb.append(',')
        writeQuotedString(sb, name)
        sb.append(':')
        if (value == null) {
            sb.append("null")
        } else {
            writeQuotedString(sb, value)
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

    private class JsonObjectReader(private val input: String) {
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

        fun readObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val result = LinkedHashMap<String, Any?>()
            if (peek('}')) {
                pos++
                return result
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                result[key] = readValue(depth = 1)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position ${pos - 1}")
                }
            }
        }

        private fun readValue(depth: Int): Any? {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON" }
            return when (input[pos]) {
                '"' -> readString()
                'n' -> {
                    consumeLiteral("null")
                    null
                }
                't' -> {
                    consumeLiteral("true")
                    true
                }
                'f' -> {
                    consumeLiteral("false")
                    false
                }
                '-', in '0'..'9' -> readNumber()
                '{' -> {
                    skipNestedObject(depth + 1)
                    null
                }
                '[' -> {
                    skipArray(depth + 1)
                    null
                }
                else -> throw IllegalArgumentException("Unexpected JSON token '${input[pos]}' at position $pos")
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException(
                        "Unescaped control character at position ${pos - 1}"
                    )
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

        private fun readNumber(): Number {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            val digitsStart = pos
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > digitsStart) { "Invalid number at position $start" }

            var isFloating = false
            if (pos < input.length && input[pos] == '.') {
                isFloating = true
                pos++
                val fracStart = pos
                while (pos < input.length && input[pos] in '0'..'9') pos++
                require(pos > fracStart) { "Invalid fractional number at position $start" }
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                isFloating = true
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                val expStart = pos
                while (pos < input.length && input[pos] in '0'..'9') pos++
                require(pos > expStart) { "Invalid exponent in number at position $start" }
            }

            val token = input.substring(start, pos)
            return if (isFloating) {
                token.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid number '$token'")
            } else {
                token.toLongOrNull() ?: throw IllegalArgumentException("Invalid integer '$token'")
            }
        }

        private fun skipNestedObject(depth: Int) {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
                readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                readValue(depth + 1)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position ${pos - 1}")
                }
            }
        }

        private fun skipArray(depth: Int) {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
            expect('[')
            skipWhitespace()
            if (peek(']')) {
                pos++
                return
            }
            while (true) {
                readValue(depth + 1)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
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
    }
}
