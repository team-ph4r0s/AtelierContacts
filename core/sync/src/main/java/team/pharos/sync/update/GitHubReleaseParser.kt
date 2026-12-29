package team.pharos.sync.update

import java.net.URI
import java.net.URISyntaxException
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Outcome of parsing a GitHub latest-release JSON document.
 */
sealed interface ReleaseParseResult {
    data class Success(val release: GitHubReleaseInfo) : ReleaseParseResult
    data object NoEligibleRelease : ReleaseParseResult
    data class BlockedUrl(val detail: String) : ReleaseParseResult
    data class InvalidResponse(val detail: String) : ReleaseParseResult
}

/**
 * Pure-Kotlin parser and changelog sanitizer for GitHub Releases API payloads.
 *
 * Avoids `org.json` so unit tests run directly on the JVM without Android stubs.
 */
object GitHubReleaseParser {

    const val MAX_RELEASE_JSON_BYTES = 256 * 1024
    const val MAX_RELEASE_LIST_JSON_BYTES = 512 * 1024
    const val MAX_ASSET_BYTES = 64L * 1024L * 1024L
    const val MAX_CHANGELOG_CHARS = 8_000
    const val GITHUB_REPO_OWNER = "team-ph4r0s"

    private const val MAX_JSON_DEPTH = 32
    private const val MAX_TAG_LENGTH = 128
    private const val MAX_TITLE_LENGTH = 200
    private const val MAX_URL_LENGTH = 512
    private const val MAX_TIMESTAMP_LENGTH = 64
    private const val MAX_CONTENT_TYPE_LENGTH = 128
    private const val DEFAULT_MAX_RELEASES = 10
    private const val MIN_RELEASES_LIMIT = 1
    private const val MAX_RELEASES_LIMIT = 20

    private val REPO_NAME_REGEX = Regex("^(Pharos[A-Za-z]+|arca)$")
    private val ASSET_FILE_NAME_REGEX = Regex(
        "^(app-[a-z]+-(standard|offline)-release\\.apk|SHA256SUMS\\.txt|arca-[0-9]+\\.[0-9]+\\.[0-9]+\\.apk(\\.sha256)?)$"
    )

    private val DANGEROUS_HTML_BLOCK_REGEX = Regex(
        pattern = "<(script|style|iframe|object|embed|svg)\\b[^>]*>[\\s\\S]*?</\\1\\s*>",
        option = RegexOption.IGNORE_CASE
    )
    private val HTML_COMMENT_REGEX = Regex("<!--[\\s\\S]*?-->")
    private val UNCLOSED_COMMENT_REGEX = Regex("<!--[\\s\\S]*$")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val UNCLOSED_TAG_REGEX = Regex(
        pattern = "<[a-zA-Z/!?][^\\n]*$",
        option = RegexOption.MULTILINE
    )
    private val REF_IMAGE_REGEX = Regex("!\\[[^\\]]*]\\[[^\\]]*]")
    private val REF_LINK_DEF_REGEX = Regex("(?m)^\\s{0,3}\\[[^\\]]+]:\\s+\\S+.*$")
    private val EXCESS_BLANK_LINES_REGEX = Regex("\\n{3,}")
    private val TRAILING_LINE_SPACES_REGEX = Regex("(?m)[ \\t]+$")

    /**
     * Parses a UTF-8 JSON byte array from the GitHub `/releases/latest` endpoint.
     */
    fun parse(rawBytes: ByteArray, repoName: String): ReleaseParseResult {
        if (!REPO_NAME_REGEX.matches(repoName)) {
            return ReleaseParseResult.BlockedUrl("Invalid repository name")
        }
        if (rawBytes.isEmpty()) {
            return ReleaseParseResult.InvalidResponse("Empty response payload")
        }
        if (rawBytes.size > MAX_RELEASE_JSON_BYTES) {
            return ReleaseParseResult.InvalidResponse("Response exceeds $MAX_RELEASE_JSON_BYTES bytes")
        }
        return parseValidatedText(String(rawBytes, StandardCharsets.UTF_8), repoName)
    }

    /**
     * Parses a JSON string from the GitHub `/releases/latest` endpoint.
     */
    fun parse(rawJson: String, repoName: String): ReleaseParseResult {
        return parse(rawJson.toByteArray(StandardCharsets.UTF_8), repoName)
    }

    /**
     * Parses a UTF-8 JSON byte array from the GitHub `/releases` list endpoint,
     * skipping drafts, prereleases, and entries failing validation.
     */
    fun parseReleaseList(
        rawBytes: ByteArray,
        repoName: String,
        maxReleases: Int = DEFAULT_MAX_RELEASES
    ): ReleaseListOutcome {
        if (!REPO_NAME_REGEX.matches(repoName)) {
            return ReleaseListOutcome.Failure(UpdateFailureReason.BLOCKED_URL)
        }
        if (rawBytes.isEmpty() || rawBytes.size > MAX_RELEASE_LIST_JSON_BYTES) {
            return ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE)
        }
        val text = String(rawBytes, StandardCharsets.UTF_8)
        val root = try {
            parseJsonRoot(text)
        } catch (_: JsonParseException) {
            return ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE)
        }
        val array = root as? List<*>
            ?: return ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE)

        val limit = maxReleases.coerceIn(MIN_RELEASES_LIMIT, MAX_RELEASES_LIMIT)
        val releases = ArrayList<GitHubReleaseInfo>(minOf(array.size, limit))
        for (element in array) {
            val obj = element as? Map<*, *>
                ?: return ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE)
            val parsed = parseReleaseObject(obj, repoName)
            if (parsed is ReleaseParseResult.Success) {
                releases.add(parsed.release)
                if (releases.size >= limit) break
            }
        }
        return ReleaseListOutcome.Success(releases)
    }

    /**
     * Parses a JSON string from the GitHub `/releases` list endpoint.
     */
    fun parseReleaseList(
        rawJson: String,
        repoName: String,
        maxReleases: Int = DEFAULT_MAX_RELEASES
    ): ReleaseListOutcome {
        return parseReleaseList(rawJson.toByteArray(StandardCharsets.UTF_8), repoName, maxReleases)
    }

    /**
     * Validates that a release tag is a strict semantic version with no path-injection characters.
     */
    fun isValidReleaseTag(tag: String): Boolean {
        if (tag.isEmpty() || tag.length > MAX_TAG_LENGTH) return false
        if (tag.any { it.code <= 0x20 || it.code == 0x7F }) return false
        if (stripControlAndBidiChars(tag) != tag) return false
        if ('/' in tag || '\\' in tag || '?' in tag || '#' in tag || ".." in tag) return false
        return SemVerComparator.parseSemVer(tag) != null
    }

    /**
     * Validates that an asset `browser_download_url` exactly targets the expected
     * GitHub release download path over HTTPS with no query, fragment, userinfo,
     * port override, or path traversal segments.
     */
    fun isValidAssetDownloadUrl(
        rawUrl: String,
        repoName: String,
        expectedTag: String,
        expectedFileName: String
    ): Boolean {
        if (!REPO_NAME_REGEX.matches(repoName)) return false
        if (!isValidReleaseTag(expectedTag)) return false
        if (!ASSET_FILE_NAME_REGEX.matches(expectedFileName)) return false
        if (rawUrl.isBlank() || rawUrl.length > MAX_URL_LENGTH) return false
        if (rawUrl.any { it.code <= 0x20 || it.code == 0x7F || it == '\\' }) return false

        val lower = rawUrl.lowercase(Locale.ROOT)
        if ("%2f" in lower || "%5c" in lower || "%00" in lower || "%2e" in lower) return false

        val expectedPath = "/$GITHUB_REPO_OWNER/$repoName/releases/download/$expectedTag/$expectedFileName"
        val expectedUrl = "https://github.com$expectedPath"
        if (rawUrl != expectedUrl) return false

        val uri = try {
            URI(rawUrl)
        } catch (_: URISyntaxException) {
            return false
        }

        if (uri.scheme != "https") return false
        if (uri.host != "github.com") return false
        if (uri.rawUserInfo != null) return false
        if (uri.port != -1) return false
        if (uri.rawQuery != null || uri.rawFragment != null) return false

        val rawPath = uri.rawPath ?: return false
        if (rawPath != expectedPath) return false
        if (rawPath.split('/').any { it == ".." || it == "." }) return false

        return true
    }

    /**
     * Validates that a release `html_url` strictly targets the expected GitHub
     * repository releases path over HTTPS with no userinfo or control chars.
     */
    fun isValidReleaseHtmlUrl(rawUrl: String, repoName: String): Boolean {
        if (!REPO_NAME_REGEX.matches(repoName)) return false
        if (rawUrl.isBlank() || rawUrl.length > MAX_URL_LENGTH) return false
        if (rawUrl.any { it.code <= 0x20 || it.code == 0x7F || it == '\\' }) return false

        val expectedPrefix = "https://github.com/$GITHUB_REPO_OWNER/$repoName/releases/"
        if (!rawUrl.startsWith(expectedPrefix)) return false

        val lower = rawUrl.lowercase(Locale.ROOT)
        if ("%2f" in lower || "%5c" in lower || "%00" in lower || "%2e" in lower) return false

        val uri = try {
            URI(rawUrl)
        } catch (_: URISyntaxException) {
            return false
        }

        if (uri.scheme != "https") return false
        if (uri.host != "github.com") return false
        if (uri.rawUserInfo != null) return false
        if (uri.port != -1) return false
        if (uri.rawQuery != null || uri.rawFragment != null) return false

        val rawPath = uri.rawPath ?: return false
        val expectedPathPrefix = "/$GITHUB_REPO_OWNER/$repoName/releases/"
        if (!rawPath.startsWith(expectedPathPrefix)) return false
        if (rawPath.split('/').any { it == ".." || it == "." }) return false

        return true
    }

    /**
     * Sanitizes a GitHub release Markdown body for safe offline display.
     *
     * Strips HTML comments, script/style/embed blocks, HTML tags, remote image
     * beacons, and control/bidi characters. Converts Markdown links to their
     * plain link text while preserving readable headings and bullet lines.
     */
    fun sanitizeChangelog(raw: String): String {
        if (raw.isEmpty()) return ""

        var cleaned = raw.replace("\r\n", "\n").replace('\r', '\n')
        cleaned = stripControlAndBidiChars(cleaned)
        cleaned = DANGEROUS_HTML_BLOCK_REGEX.replace(cleaned, "")
        cleaned = HTML_COMMENT_REGEX.replace(cleaned, "")
        cleaned = UNCLOSED_COMMENT_REGEX.replace(cleaned, "")
        cleaned = HTML_TAG_REGEX.replace(cleaned, "")
        cleaned = UNCLOSED_TAG_REGEX.replace(cleaned, "")
        cleaned = stripInlineMarkdownImages(cleaned)
        cleaned = REF_IMAGE_REGEX.replace(cleaned, "")
        cleaned = REF_LINK_DEF_REGEX.replace(cleaned, "")
        cleaned = unwrapMarkdownLinks(cleaned)
        cleaned = TRAILING_LINE_SPACES_REGEX.replace(cleaned, "")
        cleaned = EXCESS_BLANK_LINES_REGEX.replace(cleaned, "\n\n")
        cleaned = cleaned.trim()

        return truncateSafely(cleaned, MAX_CHANGELOG_CHARS)
    }

    private fun parseJsonRoot(text: String): Any? {
        val reader = JsonReader(text)
        val parsed = reader.readValue(depth = 0)
        reader.skipWhitespace()
        if (!reader.isAtEnd()) {
            throw JsonParseException("Unexpected trailing content")
        }
        return parsed
    }

    private fun parseValidatedText(text: String, repoName: String): ReleaseParseResult {
        val root = try {
            parseJsonRoot(text)
        } catch (e: JsonParseException) {
            return ReleaseParseResult.InvalidResponse(e.message ?: "Malformed JSON")
        }

        val obj = root as? Map<*, *>
            ?: return ReleaseParseResult.InvalidResponse("Expected root JSON object")

        return parseReleaseObject(obj, repoName)
    }

    private fun parseReleaseObject(obj: Map<*, *>, repoName: String): ReleaseParseResult {
        val draft = readOptionalBoolean(obj, "draft")
            ?: return ReleaseParseResult.InvalidResponse("Invalid 'draft' field")
        if (draft) return ReleaseParseResult.NoEligibleRelease

        val prerelease = readOptionalBoolean(obj, "prerelease")
            ?: return ReleaseParseResult.InvalidResponse("Invalid 'prerelease' field")
        if (prerelease) return ReleaseParseResult.NoEligibleRelease

        val tagName = readRequiredString(obj, "tag_name")
            ?.let { stripControlAndBidiChars(it).trim() }
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_TAG_LENGTH }
            ?: return ReleaseParseResult.InvalidResponse("Missing or invalid 'tag_name'")

        if (!isValidReleaseTag(tagName)) {
            return ReleaseParseResult.InvalidResponse("Release tag is not a valid semantic version")
        }

        val htmlUrl = readRequiredString(obj, "html_url")
            ?: return ReleaseParseResult.InvalidResponse("Missing or invalid 'html_url'")
        if (!isValidReleaseHtmlUrl(htmlUrl, repoName)) {
            return ReleaseParseResult.BlockedUrl("Release URL failed allowlist validation")
        }

        val rawName = readOptionalString(obj, "name")
        val title = rawName
            ?.let { stripControlAndBidiChars(it).trim() }
            ?.takeIf { it.isNotEmpty() }
            ?.let { truncateSafely(it, MAX_TITLE_LENGTH) }
            ?: tagName

        val publishedAtIso = readOptionalString(obj, "published_at")
            ?.let { stripControlAndBidiChars(it).trim() }
            ?.let { truncateSafely(it, MAX_TIMESTAMP_LENGTH) }
            .orEmpty()

        val body = readOptionalString(obj, "body").orEmpty()
        val versionName = SemVerComparator.stripLeadingV(tagName)
        val assets = parseAssets(obj, repoName, tagName)

        return ReleaseParseResult.Success(
            GitHubReleaseInfo(
                tagName = tagName,
                versionName = versionName,
                title = title,
                htmlUrl = htmlUrl,
                publishedAtIso = publishedAtIso,
                sanitizedChangelog = sanitizeChangelog(body),
                assets = assets
            )
        )
    }

    private fun parseAssets(
        obj: Map<*, *>,
        repoName: String,
        tagName: String
    ): List<GitHubReleaseAsset> {
        val rawAssets = obj["assets"] as? List<*> ?: return emptyList()
        val validAssets = ArrayList<GitHubReleaseAsset>(rawAssets.size)
        for (entry in rawAssets) {
            val assetObj = entry as? Map<*, *> ?: continue
            val name = readRequiredString(assetObj, "name") ?: continue
            if (!ASSET_FILE_NAME_REGEX.matches(name)) continue
            val sizeBytes = readExactLong(assetObj, "size") ?: continue
            if (sizeBytes !in 1L..MAX_ASSET_BYTES) continue
            val downloadUrl = readRequiredString(assetObj, "browser_download_url") ?: continue
            if (!isValidAssetDownloadUrl(downloadUrl, repoName, tagName, name)) continue
            val contentType = readOptionalString(assetObj, "content_type")
                ?.let { stripControlAndBidiChars(it).trim() }
                ?.let { truncateSafely(it, MAX_CONTENT_TYPE_LENGTH) }
                .orEmpty()
            validAssets.add(
                GitHubReleaseAsset(
                    name = name,
                    sizeBytes = sizeBytes,
                    downloadUrl = downloadUrl,
                    contentType = contentType
                )
            )
        }
        return validAssets
    }

    private fun readExactLong(obj: Map<*, *>, key: String): Long? {
        return when (val value = obj[key]) {
            is Long -> value
            is Int -> value.toLong()
            else -> null
        }
    }

    private fun readOptionalBoolean(obj: Map<*, *>, key: String): Boolean? {
        if (!obj.containsKey(key)) return false
        return when (val value = obj[key]) {
            is Boolean -> value
            else -> null
        }
    }

    private fun readRequiredString(obj: Map<*, *>, key: String): String? {
        val value = obj[key]
        return if (value is String) value else null
    }

    private fun readOptionalString(obj: Map<*, *>, key: String): String? {
        if (!obj.containsKey(key)) return null
        return when (val value = obj[key]) {
            null -> null
            is String -> value
            else -> null
        }
    }

    private fun stripInlineMarkdownImages(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '!' && i + 1 < input.length && input[i + 1] == '[') {
                val endIndex = findMarkdownBracketLinkEnd(input, i + 1)
                if (endIndex > 0) {
                    i = endIndex
                    continue
                }
            }
            out.append(input[i])
            i++
        }
        return out.toString()
    }

    private fun unwrapMarkdownLinks(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '[') {
                val labelClose = findClosingBracket(input, i)
                if (labelClose > i && labelClose + 1 < input.length && input[labelClose + 1] == '(') {
                    val parenClose = findClosingParen(input, labelClose + 1)
                    if (parenClose > labelClose + 1) {
                        val label = input.substring(i + 1, labelClose).trim()
                        out.append(label)
                        i = parenClose + 1
                        continue
                    }
                }
            }
            out.append(input[i])
            i++
        }
        return out.toString()
    }

    private fun findMarkdownBracketLinkEnd(input: String, openBracketIndex: Int): Int {
        val labelClose = findClosingBracket(input, openBracketIndex)
        if (labelClose < 0 || labelClose + 1 >= input.length) return -1
        if (input[labelClose + 1] != '(') return -1
        val parenClose = findClosingParen(input, labelClose + 1)
        return if (parenClose >= 0) parenClose + 1 else -1
    }

    private fun findClosingBracket(input: String, openIndex: Int): Int {
        var depth = 0
        var i = openIndex
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                i += 2
                continue
            }
            if (ch == '\n') return -1
            if (ch == '[') depth++
            else if (ch == ']') {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    private fun findClosingParen(input: String, openIndex: Int): Int {
        var depth = 0
        var i = openIndex
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                i += 2
                continue
            }
            if (ch == '\n') return -1
            if (ch == '(') depth++
            else if (ch == ')') {
                depth--
                if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    private fun stripControlAndBidiChars(input: String): String {
        val out = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            val isAllowedWhitespace = ch == '\n' || ch == '\t'
            val isControl = (code < 0x20 && !isAllowedWhitespace) || code == 0x7F
            val isBidiOrZeroWidth =
                code in 0x200B..0x200F ||
                    code in 0x202A..0x202E ||
                    code in 0x2066..0x2069 ||
                    code == 0xFEFF
            if (!isControl && !isBidiOrZeroWidth) {
                out.append(ch)
            }
        }
        return out.toString()
    }

    private fun truncateSafely(input: String, maxChars: Int): String {
        if (input.length <= maxChars) return input
        val end = if (maxChars > 0 && Character.isHighSurrogate(input[maxChars - 1])) {
            maxChars - 1
        } else {
            maxChars
        }
        return input.substring(0, end)
    }

    private class JsonParseException(message: String) : RuntimeException(message)

    private class JsonReader(private val input: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length && input[pos].isJsonWhitespace()) {
                pos++
            }
        }

        fun readValue(depth: Int): Any? {
            if (depth > MAX_JSON_DEPTH) {
                throw JsonParseException("JSON nesting exceeds maximum depth")
            }
            skipWhitespace()
            if (isAtEnd()) throw JsonParseException("Unexpected end of JSON")
            return when (val ch = input[pos]) {
                '{' -> readObject(depth + 1)
                '[' -> readArray(depth + 1)
                '"' -> readString()
                't' -> {
                    expectLiteral("true")
                    true
                }
                'f' -> {
                    expectLiteral("false")
                    false
                }
                'n' -> {
                    expectLiteral("null")
                    null
                }
                '-', in '0'..'9' -> readNumber()
                else -> throw JsonParseException("Unexpected character '$ch'")
            }
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            expectChar('{')
            skipWhitespace()
            val result = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                pos++
                return result
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') throw JsonParseException("Expected object key string")
                val key = readString()
                skipWhitespace()
                expectChar(':')
                val value = readValue(depth)
                result[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return result
                    }
                    else -> throw JsonParseException("Expected ',' or '}' in object")
                }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            expectChar('[')
            skipWhitespace()
            val result = ArrayList<Any?>()
            if (peek() == ']') {
                pos++
                return result
            }
            while (true) {
                val value = readValue(depth)
                result.add(value)
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return result
                    }
                    else -> throw JsonParseException("Expected ',' or ']' in array")
                }
            }
        }

        private fun readString(): String {
            expectChar('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw JsonParseException("Unescaped control character in string")
                    else -> sb.append(ch)
                }
            }
            throw JsonParseException("Unterminated JSON string")
        }

        private fun readEscape(): Char {
            if (isAtEnd()) throw JsonParseException("Unterminated escape sequence")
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
                else -> throw JsonParseException("Invalid escape sequence '\\$esc'")
            }
        }

        private fun readUnicodeEscape(): Char {
            if (pos + 4 > input.length) throw JsonParseException("Incomplete unicode escape")
            val hex = input.substring(pos, pos + 4)
            pos += 4
            val codePoint = hex.toIntOrNull(16)
                ?: throw JsonParseException("Invalid unicode escape '\\u$hex'")
            return codePoint.toChar()
        }

        private fun readNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            val firstDigit = peek()
            when {
                firstDigit == null -> throw JsonParseException("Invalid number")
                firstDigit == '0' -> pos++
                firstDigit in '1'..'9' -> {
                    while (isAsciiDigit(peek())) pos++
                }
                else -> throw JsonParseException("Invalid number")
            }
            var isFloating = false
            if (peek() == '.') {
                isFloating = true
                pos++
                if (!isAsciiDigit(peek())) throw JsonParseException("Invalid fraction")
                while (isAsciiDigit(peek())) pos++
            }
            val expMarker = peek()
            if (expMarker == 'e' || expMarker == 'E') {
                isFloating = true
                pos++
                val sign = peek()
                if (sign == '+' || sign == '-') pos++
                if (!isAsciiDigit(peek())) throw JsonParseException("Invalid exponent")
                while (isAsciiDigit(peek())) pos++
            }
            val token = input.substring(start, pos)
            return if (isFloating) {
                token.toDoubleOrNull() ?: throw JsonParseException("Invalid floating-point number")
            } else {
                token.toLongOrNull() ?: token.toDoubleOrNull()
                    ?: throw JsonParseException("Invalid integer number")
            }
        }

        private fun isAsciiDigit(ch: Char?): Boolean = ch != null && ch in '0'..'9'

        private fun expectLiteral(literal: String) {
            if (!input.startsWith(literal, startIndex = pos)) {
                throw JsonParseException("Expected literal '$literal'")
            }
            pos += literal.length
        }

        private fun expectChar(expected: Char) {
            if (isAtEnd() || input[pos] != expected) {
                throw JsonParseException("Expected '$expected'")
            }
            pos++
        }

        private fun peek(): Char? = if (pos < input.length) input[pos] else null

        private fun Char.isJsonWhitespace(): Boolean =
            this == ' ' || this == '\t' || this == '\r' || this == '\n'
    }
}
