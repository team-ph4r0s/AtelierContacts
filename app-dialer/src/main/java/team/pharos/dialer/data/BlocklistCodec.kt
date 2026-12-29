package team.pharos.dialer.data

import android.content.ContentResolver
import android.net.Uri
import java.util.Locale
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule
import team.pharos.dialer.telecom.BlocklistMatcher

/**
 * Pure-Kotlin JSON and plain-text serializer/parser for [BlockRule] lists.
 * Avoids Android's `org.json` so JVM unit tests and backup/import paths behave identically.
 */
object BlocklistCodec {
    const val MAX_PAYLOAD_BYTES: Int = 1024 * 1024
    const val MAX_RULES: Int = 5_000
    const val MAX_PATTERN_LENGTH: Int = BlocklistMatcher.MAX_PATTERN_LENGTH
    const val MAX_LABEL_LENGTH: Int = 256

    private const val MAX_DEPTH: Int = 16
    private const val HEX_CHARS: String = "0123456789abcdef"
    private const val UTF8_BOM: Char = '\uFEFF'
    private val FORMATTING_CHARS: Set<Char> = setOf(
        ' ', '\t', '(', ')', '-', '.', '/',
        '\u00A0', '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212'
    )

    /**
     * Serializes [rules] into a clean JSON array containing
     * `pattern`, `matchType`, `label`, and `isAllowlist`.
     *
     * Callers writing the returned JSON to a SAF [Uri] should open the destination
     * stream in truncate mode (`"wt"`) via [SafFileHelper.openTruncatedOutputStream]
     * (or call [exportJsonToUri]) so shorter exports do not leave stale trailing bytes.
     */
    fun encodeJson(rules: List<BlockRule>): String {
        if (rules.isEmpty()) return "[]"
        val sb = StringBuilder(32 + rules.size * 128)
        sb.append("[\n")
        rules.forEachIndexed { index, rule ->
            if (index > 0) sb.append(",\n")
            sb.append("  {\n")
            sb.append("    \"pattern\": ")
            writeQuotedString(sb, rule.pattern)
            sb.append(",\n")
            sb.append("    \"matchType\": ")
            writeQuotedString(sb, rule.matchType.name)
            sb.append(",\n")
            sb.append("    \"label\": ")
            writeQuotedString(sb, rule.label)
            sb.append(",\n")
            sb.append("    \"isAllowlist\": ")
            sb.append(rule.isAllowlist)
            sb.append('\n')
            sb.append("  }")
        }
        sb.append("\n]")
        return sb.toString()
    }

    /**
     * Serializes [rules] to UTF-8 JSON and writes the payload to [uri] using
     * truncate mode (`"wt"`) via [SafFileHelper.openTruncatedOutputStream].
     * Encoding completes before opening or truncating [uri].
     */
    fun exportJsonToUri(
        resolver: ContentResolver,
        uri: Uri,
        rules: List<BlockRule>
    ): Long = SafFileHelper.writeBytesAfterPrepare(resolver, uri) {
        encodeJson(rules).toByteArray(Charsets.UTF_8)
    }

    /**
     * Parses a JSON array of block rules.
     * Enforces payload size (1 MiB UTF-8), rule count (5,000), and pattern length (64).
     * Control characters are stripped from decoded text, [BlockMatchType.EXACT] numbers are
     * normalized via [PhoneNormalizer], invalid or non-phone entries are skipped,
     * and malformed or oversized payloads safely return an empty list.
     */
    fun decodeJson(raw: String): List<BlockRule> {
        if (raw.isBlank() || exceedsMaxBytes(raw)) return emptyList()
        val input = stripLeadingBom(raw)
        val reader = JsonReader(input)
        return try {
            reader.skipWhitespace()
            val rules = reader.readRuleArray()
            reader.skipWhitespace()
            if (!reader.isAtEnd()) emptyList() else rules
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    /**
     * Parses a plain-text blocklist with one number or wildcard mask per line.
     * Ignores blank lines, `#` comment lines, and arbitrary non-phone garbage lines,
     * strips control characters, auto-detects `*` / `?` as [BlockMatchType.MASK],
     * otherwise [BlockMatchType.EXACT] normalized via [PhoneNormalizer].
     */
    fun decodePlainLines(raw: String): List<BlockRule> {
        if (raw.isBlank() || exceedsMaxBytes(raw)) return emptyList()
        val input = stripLeadingBom(raw)
        val results = ArrayList<BlockRule>()
        for (line in input.lineSequence()) {
            if (results.size >= MAX_RULES) break
            val cleaned = stripControlChars(line).trim()
            if (cleaned.isEmpty() || cleaned.startsWith('#')) continue
            if (cleaned.length > MAX_PATTERN_LENGTH) continue
            val matchType = if ('*' in cleaned || '?' in cleaned) {
                BlockMatchType.MASK
            } else {
                BlockMatchType.EXACT
            }
            val normalizedPattern = normalizeAndValidatePattern(cleaned, matchType) ?: continue
            results.add(
                BlockRule(
                    id = 0L,
                    pattern = normalizedPattern,
                    matchType = matchType,
                    label = "",
                    isAllowlist = false
                )
            )
        }
        return results
    }

    private fun normalizeAndValidatePattern(
        cleaned: String,
        matchType: BlockMatchType
    ): String? {
        val normalized = when (matchType) {
            BlockMatchType.EXACT -> normalizeExactPattern(cleaned)
            BlockMatchType.PREFIX -> cleaned.takeIf { isValidPatternSyntax(it, allowWildcards = false) }
            BlockMatchType.MASK -> cleaned.takeIf { isValidPatternSyntax(it, allowWildcards = true) }
        } ?: return null
        // Never allow importing rules that match or wildcard-block emergency numbers.
        if (BlocklistMatcher.matchesEmergencyNumber(normalized, matchType)) {
            return null
        }
        return normalized
    }

    private fun normalizeExactPattern(cleaned: String): String? {
        if (cleaned.isEmpty() || cleaned.length > MAX_PATTERN_LENGTH) return null
        PhoneNormalizer.normalize(cleaned)?.let { return it }
        if (!cleaned.startsWith('+') &&
            !cleaned.contains('*') &&
            !cleaned.contains('#') &&
            PhoneNormalizer.isShortOrServiceCode(cleaned)
        ) {
            return PhoneNormalizer.searchableDigits(cleaned).takeIf { it.isNotEmpty() }
        }
        return null
    }

    private fun isValidPatternSyntax(cleaned: String, allowWildcards: Boolean): Boolean {
        if (cleaned.isEmpty() || cleaned.length > MAX_PATTERN_LENGTH) return false
        var hasDigit = false
        var plusCount = 0
        for ((index, ch) in cleaned.withIndex()) {
            when {
                ch.isDigit() -> hasDigit = true
                ch == '+' -> {
                    plusCount++
                    if (plusCount > 1 || index != 0) return false
                }
                ch in FORMATTING_CHARS -> Unit
                allowWildcards && (ch == '*' || ch == '?') -> Unit
                else -> return false
            }
        }
        return hasDigit
    }

    private fun stripLeadingBom(value: String): String =
        if (value.isNotEmpty() && value[0] == UTF8_BOM) value.substring(1) else value

    private fun exceedsMaxBytes(value: String): Boolean {
        if (value.length > MAX_PAYLOAD_BYTES) return true
        var bytes = 0
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            val code = ch.code
            bytes += when {
                code <= 0x7F -> 1
                code <= 0x7FF -> 2
                ch.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate() -> {
                    i++
                    4
                }
                else -> 3
            }
            if (bytes > MAX_PAYLOAD_BYTES) return true
            i++
        }
        return false
    }

    private fun stripControlChars(value: String): String {
        var hasControl = false
        for (ch in value) {
            if (isControlChar(ch)) {
                hasControl = true
                break
            }
        }
        if (!hasControl) return value
        val sb = StringBuilder(value.length)
        for (ch in value) {
            if (!isControlChar(ch)) sb.append(ch)
        }
        return sb.toString()
    }

    private fun isControlChar(ch: Char): Boolean = ch.code < 0x20 || ch.code == 0x7F

    private fun parseMatchType(raw: String): BlockMatchType? {
        val normalized = raw.trim().uppercase(Locale.ROOT)
        return BlockMatchType.entries.firstOrNull { it.name == normalized }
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
            while (pos < input.length && input[pos] in " \t\r\n") {
                pos++
            }
        }

        fun readRuleArray(): List<BlockRule> {
            expect('[')
            skipWhitespace()
            val results = ArrayList<BlockRule>()
            if (peek(']')) {
                pos++
                return results
            }
            while (true) {
                skipWhitespace()
                if (peek('{')) {
                    val rule = readRuleObject(depth = 2)
                    if (rule != null && results.size < MAX_RULES) {
                        results.add(rule)
                    }
                } else {
                    skipValue(depth = 2)
                }
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return results
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
        }

        private fun readRuleObject(depth: Int): BlockRule? {
            checkDepth(depth)
            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return null
            }

            var valid = true
            var pattern: String? = null
            var matchType: BlockMatchType? = null
            var label = ""
            var isAllowlist = false

            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                when (key) {
                    "pattern" -> {
                        if (peek('"')) {
                            pattern = readString()
                        } else {
                            skipValue(depth + 1)
                            valid = false
                        }
                    }
                    "matchType" -> {
                        if (peek('"')) {
                            val parsed = parseMatchType(readString())
                            if (parsed == null) {
                                valid = false
                            } else {
                                matchType = parsed
                            }
                        } else {
                            skipValue(depth + 1)
                            valid = false
                        }
                    }
                    "label" -> {
                        when {
                            peek('"') -> label = readString()
                            input.startsWith("null", pos) -> {
                                consumeLiteral("null")
                                label = ""
                            }
                            else -> {
                                skipValue(depth + 1)
                                valid = false
                            }
                        }
                    }
                    "isAllowlist" -> {
                        when {
                            input.startsWith("true", pos) -> {
                                consumeLiteral("true")
                                isAllowlist = true
                            }
                            input.startsWith("false", pos) -> {
                                consumeLiteral("false")
                                isAllowlist = false
                            }
                            else -> {
                                skipValue(depth + 1)
                                valid = false
                            }
                        }
                    }
                    else -> skipValue(depth + 1)
                }
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> break
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position ${pos - 1}")
                }
            }

            if (!valid) return null
            val rawPattern = pattern ?: return null
            val resolvedType = matchType ?: return null
            val cleanPattern = stripControlChars(rawPattern).trim()
            if (cleanPattern.isEmpty() || cleanPattern.length > MAX_PATTERN_LENGTH) {
                return null
            }
            val normalizedPattern = normalizeAndValidatePattern(cleanPattern, resolvedType)
                ?: return null
            val cleanLabel = stripControlChars(label).take(MAX_LABEL_LENGTH)
            return BlockRule(
                id = 0L,
                pattern = normalizedPattern,
                matchType = resolvedType,
                label = cleanLabel,
                isAllowlist = isAllowlist
            )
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
                    ch.code < 0x20 -> {
                        throw IllegalArgumentException("Unescaped control character at position ${pos - 1}")
                    }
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
                '{' -> skipObject(depth)
                '[' -> skipArray(depth)
                't' -> consumeLiteral("true")
                'f' -> consumeLiteral("false")
                'n' -> consumeLiteral("null")
                '-', in '0'..'9' -> skipNumber()
                else -> throw IllegalArgumentException("Unexpected token '${input[pos]}' at position $pos")
            }
        }

        private fun skipObject(depth: Int) {
            checkDepth(depth)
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
                skipValue(depth + 1)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position ${pos - 1}")
                }
            }
        }

        private fun skipArray(depth: Int) {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            if (peek(']')) {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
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
            if (pos < input.length && input[pos] == '-') pos++
            val intStart = pos
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > intStart) { "Invalid number at position $intStart" }
            if (pos < input.length && input[pos] == '.') {
                pos++
                val fracStart = pos
                while (pos < input.length && input[pos] in '0'..'9') pos++
                require(pos > fracStart) { "Invalid fractional part at position $fracStart" }
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                val expStart = pos
                while (pos < input.length && input[pos] in '0'..'9') pos++
                require(pos > expStart) { "Invalid exponent at position $expStart" }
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

        private fun checkDepth(depth: Int) {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
        }
    }
}
