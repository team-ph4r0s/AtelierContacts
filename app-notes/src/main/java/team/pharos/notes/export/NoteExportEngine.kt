package team.pharos.notes.export

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.notes.core.CalloutKind
import team.pharos.notes.core.MarkdownBlock
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.NoteItem

/**
 * Pure-Kotlin export formatters for PharosNotes (Markdown, plain text, self-contained HTML5, ZIP).
 * Contains zero Android framework dependencies so all formatters run directly on the JVM.
 */
object NoteExportEngine {
    const val MAX_ZIP_NOTES: Int = 500
    const val MAX_ZIP_BYTES: Int = 16 * 1024 * 1024
    const val MAX_SINGLE_EXPORT_BYTES: Int = 16 * 1024 * 1024
    const val MAX_EXPORT_URI_LENGTH: Int = 2048
    private const val DEFAULT_FALLBACK_NAME = "note"
    private const val MIN_ZIP_TIMESTAMP_MILLIS = 315_532_800_000L // 1980-01-01T00:00:00Z
    private const val MAX_INLINE_DEPTH = 4
    private const val MAX_MARKDOWN_SANITIZE_DEPTH = 8
    private const val MAX_LANG_LENGTH = 32
    private const val MAX_HTML_LANG_LENGTH = 16
    private const val MAX_LIST_INDENT = 8
    private const val INDENT_STEP_REM = 1.25
    private const val MAX_EXTENSION_LENGTH = 10
    private const val MAX_STEM_UTF8_BYTES = 200
    private const val MAX_ENTRY_UTF8_BYTES = 240
    private const val MAX_LINK_LABEL_SCAN = 1024
    private const val MAX_LINK_URL_SCAN = 4096
    private const val MAX_TEL_LENGTH = 64
    private const val MAX_ANCHOR_LENGTH = 128
    private const val MIN_PORT = 1
    private const val MAX_PORT = 65535
    private const val LOCKED_EXPORT_ERROR =
        "Cannot export locked or encrypted note without explicit decrypted content"

    private val safeCodeLangRegex = Regex("""[^A-Za-z0-9_+-]""")
    private val safeHtmlLangRegex = Regex("""[^A-Za-z0-9-]""")
    private val htmlHeadingRegex = Regex("""^[ \t]{0,3}(#{1,6})[ \t]+(.*)$""")
    private val digitsOnlyRegex = Regex("""^\d+$""")
    private val fenceOpenRegex = Regex("""^[ \t]{0,3}(`{3,}|~{3,})(.*)$""")
    private val refLinkDefRegex = Regex("""^[ \t]{0,3}\[([^\]]+)\]:[ \t]*(.+)$""")
    private val windowsReservedChars = charArrayOf('<', '>', ':', '"', '|', '?', '*', '/', '\\')
    private val windowsReservedNames = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )
    private val forbiddenUriSchemes = setOf(
        "javascript",
        "vbscript",
        "data",
        "file",
        "content",
        "intent",
        "blob",
        "about",
        "filesystem",
        "jar",
    )

    /**
     * Honest result summary for ZIP archive exports, distinguishing written notes from
     * locked, encrypted, empty, and cap-exceeded entries.
     */
    data class ZipExportResult(
        val bytes: ByteArray,
        val exportedCount: Int,
        val skippedLockedCount: Int,
        val skippedEncryptedCount: Int,
        val skippedEmptyCount: Int,
        val skippedOverLimitCount: Int,
        val totalInputCount: Int,
    ) {
        val skippedCount: Int
            get() = skippedLockedCount + skippedEncryptedCount + skippedEmptyCount + skippedOverLimitCount

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ZipExportResult) return false
            return bytes.contentEquals(other.bytes) &&
                exportedCount == other.exportedCount &&
                skippedLockedCount == other.skippedLockedCount &&
                skippedEncryptedCount == other.skippedEncryptedCount &&
                skippedEmptyCount == other.skippedEmptyCount &&
                skippedOverLimitCount == other.skippedOverLimitCount &&
                totalInputCount == other.totalInputCount
        }

        override fun hashCode(): Int {
            var result = bytes.contentHashCode()
            result = 31 * result + exportedCount
            result = 31 * result + skippedLockedCount
            result = 31 * result + skippedEncryptedCount
            result = 31 * result + skippedEmptyCount
            result = 31 * result + skippedOverLimitCount
            result = 31 * result + totalInputCount
            return result
        }
    }

    private enum class TableAlign(val cssValue: String) {
        LEFT("left"),
        CENTER("center"),
        RIGHT("right"),
    }

    private const val HTML_STYLES = """
        :root { color-scheme: light dark; }
        body {
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
            line-height: 1.6;
            max-width: 760px;
            margin: 0 auto;
            padding: 32px 20px;
            color: #1f2328;
            background: #ffffff;
        }
        @media (prefers-color-scheme: dark) {
            body { color: #e6edf3; background: #0d1117; }
            blockquote { border-color: #3d444d; color: #9198a1; }
            pre, code { background: #161b22; }
            th, td { border-color: #30363d; }
            .tag { background: #21262d; color: #c9d1d9; }
            .meta { color: #8b949e; }
        }
        header { margin-bottom: 24px; border-bottom: 1px solid #d0d7de; padding-bottom: 12px; }
        header h1 { margin: 0 0 8px 0; font-size: 1.9rem; line-height: 1.25; }
        .meta { font-size: 0.875rem; color: #57606a; display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
        .tag { background: #eff1f3; color: #24292f; padding: 2px 8px; border-radius: 999px; font-size: 0.8rem; }
        h1, h2, h3, h4, h5, h6 { line-height: 1.3; margin-top: 1.4em; margin-bottom: 0.5em; }
        h4 { font-size: 1.05rem; }
        h5 { font-size: 0.95rem; }
        h6 { font-size: 0.875rem; color: #57606a; }
        p { margin: 0.7em 0; }
        ul, ol { padding-left: 1.5em; margin: 0.6em 0; }
        ul.checklist { list-style: none; padding-left: 0; }
        li.checklist-item { display: flex; gap: 8px; align-items: flex-start; margin: 4px 0; }
        li.checklist-item.checked span { text-decoration: line-through; opacity: 0.7; }
        blockquote { border-left: 4px solid #d0d7de; margin: 0.9em 0; padding: 2px 14px; color: #57606a; }
        .callout { border-left: 4px solid #0969da; background: rgba(9,105,218,0.08); padding: 10px 14px; margin: 1em 0; border-radius: 4px; }
        .callout-tip { border-left-color: #1a7f37; background: rgba(26,127,55,0.08); }
        .callout-warn { border-left-color: #bf8700; background: rgba(191,135,0,0.10); }
        .callout-title { font-weight: 600; margin-bottom: 4px; }
        pre { background: #f6f8fa; padding: 12px 14px; border-radius: 6px; overflow-x: auto; font-size: 0.9rem; }
        code { background: #f6f8fa; padding: 1px 5px; border-radius: 4px; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 0.9em; }
        pre code { background: transparent; padding: 0; }
        table { border-collapse: collapse; width: 100%; margin: 1em 0; }
        th, td { border: 1px solid #d0d7de; padding: 6px 10px; text-align: left; }
        th { font-weight: 600; }
        hr { border: 0; border-top: 1px solid #d0d7de; margin: 1.5em 0; }
    """

    /**
     * Converts an arbitrary note title into a filesystem-safe filename stem without extension.
     * Preserves ASCII letters/digits, Cyrillic letters (NFC-normalized), `-`, and `_`; removes
     * traversal sequences, separators, Windows/Android reserved chars and device names, null bytes,
     * control/bidi characters, and repeated punctuation while enforcing UTF-8 byte caps.
     */
    fun sanitizeFileName(raw: String, fallback: String = DEFAULT_FALLBACK_NAME, maxLen: Int = 64): String {
        val safeMax = maxLen.coerceAtLeast(1)
        val cleaned = guardReservedFileNameStem(sanitizeRawStem(raw, safeMax), safeMax)
        if (cleaned.isNotEmpty()) return cleaned
        val cleanedFallback = guardReservedFileNameStem(sanitizeRawStem(fallback, safeMax), safeMax)
        if (cleanedFallback.isNotEmpty()) return cleanedFallback
        return DEFAULT_FALLBACK_NAME.take(safeMax)
    }

    /**
     * Builds a sanitized export filename combining a safe stem with a normalized [extension],
     * capping total length to [maxLen] (and UTF-8 filesystem byte limits) while preserving the
     * extension and Cyrillic/UTF-8 readability.
     */
    fun buildExportFileName(
        rawTitle: String,
        extension: String,
        fallback: String = DEFAULT_FALLBACK_NAME,
        maxLen: Int = 64,
    ): String {
        val safeMax = maxLen.coerceAtLeast(1)
        val cleanExt = sanitizeExtension(extension)
        if (cleanExt.isEmpty()) {
            return sanitizeFileName(rawTitle, fallback, safeMax)
        }
        val dotExt = ".$cleanExt"
        val stemCharBudget = (safeMax - dotExt.length).coerceAtLeast(1)
        val stemByteBudget = (MAX_ENTRY_UTF8_BYTES - dotExt.length).coerceAtLeast(1)
        val stem = capStemUtf8Bytes(
            sanitizeFileName(rawTitle, fallback, stemCharBudget),
            stemByteBudget,
            fallback,
        )
        return "$stem$dotExt"
    }

    /**
     * Sanitizes a raw filename that may already include a trailing extension (e.g. `Отчёт.pdf`),
     * stripping path separators, `..`, reserved characters/names, control/bidi chars, and
     * leading/trailing dots or spaces while preserving the valid extension and capping length.
     */
    internal fun sanitizeFileNameWithExtension(
        raw: String,
        fallback: String = DEFAULT_FALLBACK_NAME,
        maxLen: Int = 64,
    ): String {
        val safeMax = maxLen.coerceAtLeast(1)
        val stripped = buildString(raw.length) {
            for (ch in normalizeNfcSafely(raw)) {
                if (!isUnsafeEntryChar(ch)) {
                    append(ch)
                }
            }
        }.trim()
        val lastDot = stripped.lastIndexOf('.')
        val lastSep = maxOf(stripped.lastIndexOf('/'), stripped.lastIndexOf('\\'))
        if (lastDot > lastSep + 1 && lastDot < stripped.lastIndex) {
            val rawExt = stripped.substring(lastDot + 1)
            val extCandidate = extractStrictExtension(rawExt)
            if (extCandidate != null) {
                val rawStem = stripped.substring(0, lastDot)
                return buildExportFileName(rawStem, extCandidate, fallback, safeMax)
            }
        }
        return sanitizeFileName(stripped, fallback, safeMax)
    }

    /**
     * Exports a note as UTF-8 Markdown with safely escaped YAML frontmatter and sanitized URIs.
     * Refuses locked or encrypted notes unless [decryptedContent] is explicitly provided.
     */
    @JvmOverloads
    fun exportMarkdown(note: NoteItem, decryptedContent: String? = null): String {
        val resolvedBody = resolveExportContent(note, decryptedContent)
        val cleanTitle = sanitizeExportText(note.title, preserveLineSeparators = true)
        val cleanBody = sanitizeExportText(sanitizeMarkdownUris(resolvedBody))
        val tags = note.tags
            .map { sanitizeExportText(it, preserveLineSeparators = true).trim() }
            .filter(String::isNotEmpty)
        val updatedIso = formatIsoTimestamp(note.updatedAtMillis)

        val sb = StringBuilder(cleanTitle.length + cleanBody.length + 128)
        sb.append("---\n")
        sb.append("title: ").append(yamlDoubleQuoted(cleanTitle)).append('\n')
        if (tags.isEmpty()) {
            sb.append("tags: []\n")
        } else {
            sb.append("tags:\n")
            for (tag in tags) {
                sb.append("  - ").append(yamlDoubleQuoted(tag)).append('\n')
            }
        }
        sb.append("updated: ").append(yamlDoubleQuoted(updatedIso)).append('\n')
        sb.append("---\n")

        if (cleanBody.isNotEmpty()) {
            sb.append('\n').append(cleanBody)
        }
        return sb.toString()
    }

    /**
     * Exports a note as clean plain text with Markdown syntax stripped while keeping
     * headings, checklists (`[x]`/`[ ]`), lists, code blocks, quotes, callouts, and tables readable.
     * Refuses locked or encrypted notes unless [decryptedContent] is explicitly provided.
     */
    @JvmOverloads
    fun exportPlainText(note: NoteItem, decryptedContent: String? = null): String {
        val resolvedBody = resolveExportContent(note, decryptedContent)
        val normalizedBody = normalizeNfcSafely(resolvedBody)
        val sections = ArrayList<String>()
        val title = sanitizeSingleLineMetadata(note.title)
        if (title.isNotEmpty()) {
            sections.add(title)
        }

        val blocks = MarkdownBlockParser.parseBlocks(normalizedBody)
        for (block in blocks) {
            sections.add(renderPlainBlock(block))
        }
        return sections.joinToString(separator = "\n\n").trimEnd()
    }

    /**
     * Exports a note as a self-contained, zero-JavaScript, zero-external-resource HTML5 document
     * using [locale] for the document `lang` attribute and default callout titles.
     * All untrusted text and attribute values are strictly HTML-entity escaped and link/image URIs
     * are allowlist-sanitized. Refuses locked or encrypted notes unless [decryptedContent] is
     * explicitly provided.
     */
    @JvmOverloads
    fun exportHtml(
        note: NoteItem,
        locale: Locale = Locale.getDefault(),
        decryptedContent: String? = null,
    ): String {
        val resolvedBody = resolveExportContent(note, decryptedContent)
        val normalizedBody = normalizeNfcSafely(resolvedBody)
        val displayTitle = sanitizeSingleLineMetadata(note.title).ifEmpty { DEFAULT_FALLBACK_NAME }
        val escapedTitle = escapeHtml(displayTitle)
        val tags = note.tags.map(::sanitizeSingleLineMetadata).filter(String::isNotEmpty)
        val updatedIso = formatIsoTimestamp(note.updatedAtMillis)
        val rawLines = normalizedBody.lines()
        val blocks = MarkdownBlockParser.parseBlocks(normalizedBody)
        val isRussian = locale.language.equals("ru", ignoreCase = true)
        val htmlLang = sanitizeHtmlLanguage(locale.language)

        val sb = StringBuilder(normalizedBody.length * 2 + HTML_STYLES.length + 512)
        sb.append("<!DOCTYPE html>\n")
        sb.append("<html lang=\"").append(htmlLang).append("\">\n<head>\n")
        sb.append("<meta charset=\"utf-8\">\n")
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        sb.append("<meta http-equiv=\"Content-Security-Policy\" ")
        sb.append("content=\"default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none';\">\n")
        sb.append("<title>").append(escapedTitle).append("</title>\n")
        sb.append("<style>").append(HTML_STYLES.trimIndent()).append("</style>\n")
        sb.append("</head>\n<body>\n<article>\n")

        sb.append("<header>\n<h1>").append(escapedTitle).append("</h1>\n")
        if (updatedIso.isNotEmpty() || tags.isNotEmpty()) {
            sb.append("<div class=\"meta\">\n")
            if (updatedIso.isNotEmpty()) {
                val escapedDate = escapeHtml(updatedIso)
                sb.append("<time datetime=\"").append(escapedDate).append("\">")
                    .append(escapedDate).append("</time>\n")
            }
            for (tag in tags) {
                sb.append("<span class=\"tag\">").append(escapeHtml(tag)).append("</span>\n")
            }
            sb.append("</div>\n")
        }
        sb.append("</header>\n")

        renderHtmlBlocks(blocks, rawLines, isRussian, sb)
        sb.append("</article>\n</body>\n</html>\n")
        return sb.toString()
    }

    /**
     * Validates a single ZIP entry name against path traversal (`..`, `/`, `\`), Windows/Android
     * reserved characters and device names, null bytes, control/bidi characters, leading/trailing
     * dots or spaces, and UTF-8 byte length bounds.
     */
    fun isSafeZipEntryName(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.startsWith(' ') || entryName.endsWith(' ')) return false
        if (entryName == "." || entryName.startsWith('.') || entryName.endsWith('.')) return false
        if (entryName.contains("..")) return false
        if (entryName.toByteArray(Charsets.UTF_8).size > MAX_ENTRY_UTF8_BYTES) return false
        if (hasUnpairedSurrogate(entryName)) return false
        for (ch in entryName) {
            if (isUnsafeEntryChar(ch)) return false
            if (ch in windowsReservedChars) return false
        }
        val baseName = entryName.substringBefore('.').trim().uppercase(Locale.ROOT)
        if (baseName in windowsReservedNames) return false
        return true
    }

    /**
     * Returns the honest count of notes eligible for ZIP export under [MAX_ZIP_NOTES].
     */
    fun countExportableNotes(notes: List<NoteItem>, skipEmptyNotes: Boolean = false): Int {
        var count = 0
        for (note in notes) {
            if (note.isLocked || note.hasEncryptedPayload) continue
            if (skipEmptyNotes && note.title.isBlank() && note.contentMarkdown.isBlank()) continue
            count += 1
            if (count >= MAX_ZIP_NOTES) break
        }
        return count
    }

    /**
     * Packs unlocked notes into an in-memory UTF-8 ZIP archive containing `<safeName>.md` entries.
     * Locked notes and notes carrying encrypted payloads are skipped so ciphertext is never leaked.
     * Deduplicates colliding filenames case-insensitively and enforces [MAX_ZIP_NOTES] / [MAX_ZIP_BYTES].
     */
    fun exportZipBytes(notes: List<NoteItem>): ByteArray =
        exportZipWithStats(notes, skipEmptyNotes = false).bytes

    /**
     * Packs unlocked notes into an in-memory UTF-8 ZIP archive and returns honest counts of
     * exported versus skipped entries. Guarantees `exportedCount + skippedCount == notes.size`.
     */
    fun exportZipWithStats(
        notes: List<NoteItem>,
        skipEmptyNotes: Boolean = false,
    ): ZipExportResult {
        val output = ByteArrayOutputStream()
        val usedNames = HashSet<String>()
        var addedCount = 0
        var skippedLocked = 0
        var skippedEncrypted = 0
        var skippedEmpty = 0
        var skippedOverLimit = 0
        var totalPayloadBytes = 0L
        var byteLimitReached = false

        ZipOutputStream(output, Charsets.UTF_8).use { zip ->
            for (note in notes) {
                when {
                    note.isLocked -> {
                        skippedLocked += 1
                        continue
                    }
                    note.hasEncryptedPayload -> {
                        skippedEncrypted += 1
                        continue
                    }
                    skipEmptyNotes && note.title.isBlank() && note.contentMarkdown.isBlank() -> {
                        skippedEmpty += 1
                        continue
                    }
                    byteLimitReached || addedCount >= MAX_ZIP_NOTES -> {
                        skippedOverLimit += 1
                        continue
                    }
                }

                val payload = exportMarkdown(note).toByteArray(Charsets.UTF_8)
                if (totalPayloadBytes + payload.size > MAX_ZIP_BYTES) {
                    byteLimitReached = true
                    skippedOverLimit += 1
                    continue
                }

                val baseName = sanitizeFileName(note.title)
                val entryName = nextUniqueEntryName(baseName, usedNames)
                if (!isSafeZipEntryName(entryName)) {
                    val fallbackEntry = nextUniqueEntryName(DEFAULT_FALLBACK_NAME, usedNames)
                    if (!isSafeZipEntryName(fallbackEntry)) {
                        skippedOverLimit += 1
                        continue
                    }
                    val entry = ZipEntry(fallbackEntry)
                    if (note.updatedAtMillis >= MIN_ZIP_TIMESTAMP_MILLIS) {
                        entry.time = note.updatedAtMillis
                    }
                    zip.putNextEntry(entry)
                    zip.write(payload)
                    zip.closeEntry()
                } else {
                    val entry = ZipEntry(entryName)
                    if (note.updatedAtMillis >= MIN_ZIP_TIMESTAMP_MILLIS) {
                        entry.time = note.updatedAtMillis
                    }
                    zip.putNextEntry(entry)
                    zip.write(payload)
                    zip.closeEntry()
                }

                addedCount += 1
                totalPayloadBytes += payload.size
            }
        }
        return ZipExportResult(
            bytes = output.toByteArray(),
            exportedCount = addedCount,
            skippedLockedCount = skippedLocked,
            skippedEncryptedCount = skippedEncrypted,
            skippedEmptyCount = skippedEmpty,
            skippedOverLimitCount = skippedOverLimit,
            totalInputCount = notes.size,
        )
    }

    internal fun escapeHtml(raw: String): String {
        val cleaned = sanitizeExportText(raw)
        val sb = StringBuilder(cleaned.length + 16)
        for (ch in cleaned) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    internal fun formatIsoTimestamp(millis: Long): String {
        if (millis <= 0L) return ""
        return DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(millis))
    }

    internal fun canExportWithoutDecryption(note: NoteItem): Boolean =
        !note.isLocked && !note.hasEncryptedPayload

    internal fun resolveExportContent(note: NoteItem, decryptedContent: String? = null): String {
        if (note.isLocked || note.hasEncryptedPayload) {
            if (decryptedContent == null) {
                throw IllegalStateException(LOCKED_EXPORT_ERROR)
            }
            return decryptedContent
        }
        return decryptedContent ?: note.contentMarkdown
    }

    internal fun isSafeExportUri(raw: String): Boolean = sanitizeExportUri(raw) != null

    /**
     * Validates a URI for link/image export across HTML, PDF, and Markdown.
     * Rejects `javascript:`, `vbscript:`, `data:`, `file:`, `content:`, `intent:`, control/bidi
     * obfuscated schemes, attribute-breakout characters, and malformed authorities.
     * Allows only `https://`, `http://`, `mailto:`, `tel:`, and safe `#anchor` fragments.
     */
    internal fun sanitizeExportUri(raw: String): String? {
        if (raw.isEmpty() || raw.length > MAX_EXPORT_URI_LENGTH) return null
        if (raw.any(::isUnsafeUriControlChar)) return null
        if (hasUnpairedSurrogate(raw)) return null

        var candidate = raw.trim(' ')
        if (candidate.startsWith('<') && candidate.endsWith('>') && candidate.length >= 2) {
            candidate = candidate.substring(1, candidate.length - 1).trim(' ')
        }
        if (candidate.isEmpty() || candidate.length > MAX_EXPORT_URI_LENGTH) return null

        for (ch in candidate) {
            if (ch.isWhitespace() ||
                ch == '<' ||
                ch == '>' ||
                ch == '"' ||
                ch == '\'' ||
                ch == '`' ||
                ch == '\\'
            ) {
                return null
            }
        }

        val lower = candidate.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("https://") ->
                candidate.takeIf { hasValidHttpAuthority(candidate, "https://".length) }
            lower.startsWith("http://") ->
                candidate.takeIf { hasValidHttpAuthority(candidate, "http://".length) }
            lower.startsWith("mailto:") ->
                candidate.takeIf { hasValidMailtoAddress(candidate.substring("mailto:".length)) }
            lower.startsWith("tel:") ->
                candidate.takeIf { hasValidTelNumber(candidate.substring("tel:".length)) }
            candidate.startsWith('#') ->
                candidate.takeIf { hasValidRelativeAnchor(candidate) }
            else -> null
        }
    }

    /**
     * Strips null bytes, unsafe C0/C1 control characters, Unicode bidi overrides, stray BOMs, and
     * unpaired UTF-16 surrogates, and applies NFC normalization so decomposed Cyrillic stays intact.
     */
    internal fun sanitizeExportText(raw: String, preserveLineSeparators: Boolean = false): String {
        if (raw.isEmpty()) return ""
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    sb.append(ch)
                    sb.append(raw[i + 1])
                    i += 2
                } else {
                    i += 1
                }
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                i += 1
                continue
            }
            if (ch == '\u2028' || ch == '\u2029') {
                sb.append(if (preserveLineSeparators) ch else '\n')
                i += 1
                continue
            }
            if (!isUnsafeExportControlChar(ch)) {
                sb.append(ch)
            }
            i += 1
        }
        return normalizeNfcSafely(sb.toString())
    }

    /**
     * Strips unsafe link, image, reference-definition, and autolink URIs from Markdown while
     * preserving fenced code blocks, inline code spans, and safe URLs verbatim.
     */
    internal fun sanitizeMarkdownUris(markdown: String): String {
        if (markdown.isEmpty()) return ""
        val lines = markdown.split('\n')
        val out = ArrayList<String>(lines.size)
        var activeFenceChar: Char? = null
        var activeFenceLen = 0

        for (line in lines) {
            val trimmedCr = line.removeSuffix("\r")
            val hadCr = trimmedCr.length != line.length
            val fenceChar = activeFenceChar
            if (fenceChar != null) {
                out.add(line)
                if (isMarkdownFenceClose(trimmedCr, fenceChar, activeFenceLen)) {
                    activeFenceChar = null
                    activeFenceLen = 0
                }
                continue
            }

            val openFence = matchMarkdownFenceOpen(trimmedCr)
            if (openFence != null) {
                activeFenceChar = openFence.first
                activeFenceLen = openFence.second
                out.add(line)
                continue
            }

            val refMatch = refLinkDefRegex.matchEntire(trimmedCr)
            if (refMatch != null) {
                val dest = extractMarkdownDestination(refMatch.groupValues[2])?.first
                if (dest == null || sanitizeExportUri(dest) == null) {
                    out.add(if (hadCr) "\r" else "")
                } else {
                    out.add(line)
                }
                continue
            }

            val sanitizedLine = sanitizeMarkdownInlineLine(trimmedCr)
            out.add(if (hadCr) "$sanitizedLine\r" else sanitizedLine)
        }
        return out.joinToString("\n")
    }

    internal class BoundedOutputStream(
        private val delegate: OutputStream,
        private val maxBytes: Long,
    ) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        init {
            require(maxBytes >= 0L) { "maxBytes must be non-negative" }
        }

        override fun write(b: Int) {
            checkRemaining(1L)
            delegate.write(b)
            bytesWritten += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (off < 0 || len < 0 || off > b.size - len) {
                throw IndexOutOfBoundsException("Invalid buffer slice")
            }
            if (len == 0) return
            checkRemaining(len.toLong())
            delegate.write(b, off, len)
            bytesWritten += len.toLong()
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }

        private fun checkRemaining(delta: Long) {
            if (delta > maxBytes - bytesWritten) {
                throw IllegalStateException("Export payload exceeds maximum size of $maxBytes bytes")
            }
        }
    }

    /**
     * Writes an export payload atomically to [targetFile] on [dispatcher] (default [Dispatchers.IO])
     * through a sibling temporary file and [BoundedOutputStream]. On any error or cancellation,
     * the partial temp file is removed before returning so zero temp files are leaked and any
     * existing [targetFile] remains untouched.
     */
    internal suspend fun writeExportAtomically(
        targetFile: File,
        maxBytes: Long = MAX_SINGLE_EXPORT_BYTES.toLong(),
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        writer: (OutputStream) -> Unit,
    ): Long = withContext(dispatcher) {
        require(maxBytes >= 0L) { "maxBytes must be non-negative" }
        val absTarget = targetFile.absoluteFile
        val parentDir = absTarget.parentFile
            ?: throw IOException("Target file has no parent directory")
        if (!parentDir.exists() && !parentDir.mkdirs() && !parentDir.isDirectory) {
            throw IOException("Unable to create export directory")
        }
        val tempFile = File.createTempFile(".pharos-export-", ".tmp", parentDir)
        var moved = false
        try {
            val written = FileOutputStream(tempFile).use { rawOut ->
                val bounded = BoundedOutputStream(rawOut, maxBytes)
                writer(bounded)
                bounded.flush()
                try {
                    rawOut.fd.sync()
                } catch (_: IOException) {
                    // Best-effort sync for filesystems that do not support fsync.
                }
                bounded.bytesWritten
            }
            moveTempIntoPlace(tempFile, absTarget)
            moved = true
            written
        } finally {
            if (!moved && tempFile.exists()) {
                deleteQuietly(tempFile)
            }
        }
    }

    /**
     * Formats [note] via [formatter] and writes the UTF-8 bytes atomically on [dispatcher]
     * (default [Dispatchers.IO]). Validates locked/encrypted note refusal and [maxBytes] before
     * touching the filesystem so failed calls leave zero temp files.
     */
    internal suspend fun exportTextToFile(
        note: NoteItem,
        targetFile: File,
        formatter: (NoteItem, String?) -> String,
        decryptedContent: String? = null,
        maxBytes: Long = MAX_SINGLE_EXPORT_BYTES.toLong(),
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Long = withContext(dispatcher) {
        require(maxBytes >= 0L) { "maxBytes must be non-negative" }
        val rendered = formatter(note, decryptedContent)
        val payload = rendered.toByteArray(Charsets.UTF_8)
        if (payload.size.toLong() > maxBytes) {
            throw IllegalStateException("Export payload exceeds maximum size of $maxBytes bytes")
        }
        writeExportAtomically(targetFile, maxBytes, dispatcher) { out ->
            out.write(payload)
        }
    }

    private fun moveTempIntoPlace(tempFile: File, targetFile: File) {
        val src = tempFile.toPath()
        val dst = targetFile.toPath()
        try {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(src, dst, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun deleteQuietly(file: File) {
        try {
            file.delete()
        } catch (_: SecurityException) {
            // Best-effort temp cleanup.
        }
    }

    internal fun normalizeNfcSafely(text: String): String {
        if (text.isEmpty() || Normalizer.isNormalized(text, Normalizer.Form.NFC)) {
            return text
        }
        return Normalizer.normalize(text, Normalizer.Form.NFC)
    }

    private fun sanitizeSingleLineMetadata(raw: String): String {
        val cleaned = sanitizeExportText(raw)
        if (cleaned.isEmpty()) return ""
        val sb = StringBuilder(cleaned.length)
        for (ch in cleaned) {
            when (ch) {
                '\n', '\r', '\t' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString().trim()
    }

    private fun sanitizeRawStem(raw: String, maxLen: Int): String {
        val normalized = normalizeNfcSafely(raw)
        val sb = StringBuilder(normalized.length.coerceAtMost(maxLen))
        var pendingSeparator: Char? = null

        for (ch in normalized) {
            when {
                isSafeNameChar(ch) -> {
                    val sep = pendingSeparator
                    if (sep != null && sb.isNotEmpty()) {
                        sb.append(sep)
                    }
                    pendingSeparator = null
                    sb.append(ch)
                }
                ch == '-' || ch == '_' -> {
                    if (sb.isNotEmpty() && pendingSeparator == null) {
                        pendingSeparator = ch
                    }
                }
                else -> {
                    if (sb.isNotEmpty()) {
                        pendingSeparator = '-'
                    }
                }
            }
            if (sb.length >= maxLen) break
        }

        return capStemToLimits(sb.toString(), maxLen)
    }

    private fun capStemToLimits(rawStem: String, maxLen: Int): String {
        val charCapped = if (rawStem.length > maxLen) rawStem.substring(0, maxLen) else rawStem
        var end = charCapped.length
        while (end > 0 && charCapped.substring(0, end).toByteArray(Charsets.UTF_8).size > MAX_STEM_UTF8_BYTES) {
            end -= 1
        }
        return charCapped.substring(0, end).trim('-', '_')
    }

    private fun capStemUtf8Bytes(stem: String, maxUtf8Bytes: Int, fallback: String): String {
        if (stem.toByteArray(Charsets.UTF_8).size <= maxUtf8Bytes) return stem
        var end = stem.length
        while (end > 0 && stem.substring(0, end).toByteArray(Charsets.UTF_8).size > maxUtf8Bytes) {
            end -= 1
        }
        val trimmed = stem.substring(0, end).trim('-', '_')
        if (trimmed.isNotEmpty()) return trimmed
        val safeFallback = sanitizeFileName(fallback, DEFAULT_FALLBACK_NAME, maxUtf8Bytes)
        return safeFallback.take(maxUtf8Bytes).trim('-', '_').ifEmpty { DEFAULT_FALLBACK_NAME.take(maxUtf8Bytes) }
    }

    private fun guardReservedFileNameStem(stem: String, maxLen: Int): String {
        if (stem.isEmpty()) return ""
        if (stem.uppercase(Locale.ROOT) !in windowsReservedNames) return stem
        val prefixed = "$DEFAULT_FALLBACK_NAME-$stem"
        val guarded = capStemToLimits(prefixed, maxLen)
        return if (guarded.uppercase(Locale.ROOT) in windowsReservedNames) {
            DEFAULT_FALLBACK_NAME.take(maxLen)
        } else {
            guarded
        }
    }

    private fun sanitizeExtension(extension: String): String =
        buildString(extension.length.coerceAtMost(MAX_EXTENSION_LENGTH)) {
            for (ch in extension.trim().trimStart('.')) {
                if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') {
                    append(ch.lowercaseChar())
                    if (length >= MAX_EXTENSION_LENGTH) break
                }
            }
        }

    private fun extractStrictExtension(rawExt: String): String? {
        if (rawExt.isEmpty() || rawExt.length > MAX_EXTENSION_LENGTH) return null
        val sb = StringBuilder(rawExt.length)
        for (ch in rawExt) {
            if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9') {
                sb.append(ch.lowercaseChar())
            } else {
                return null
            }
        }
        return sb.toString()
    }

    private fun isSafeNameChar(ch: Char): Boolean =
        ch in 'a'..'z' ||
            ch in 'A'..'Z' ||
            ch in '0'..'9' ||
            ch in '\u0400'..'\u052F' ||
            (ch in '\u00C0'..'\u024F' && ch != '\u00D7' && ch != '\u00F7')

    private fun isUnsafeExportControlChar(ch: Char): Boolean {
        val code = ch.code
        return (code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') ||
            code == 0x7F ||
            code in 0x80..0x9F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069 ||
            code == 0xFEFF
    }

    private fun isUnsafeEntryChar(ch: Char): Boolean {
        val code = ch.code
        return code < 0x20 ||
            code == 0x7F ||
            code in 0x80..0x9F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069 ||
            code == 0x200E ||
            code == 0x200F ||
            code == 0xFEFF
    }

    private fun isUnsafeUriControlChar(ch: Char): Boolean {
        val code = ch.code
        return code < 0x20 ||
            code == 0x7F ||
            code in 0x80..0x9F ||
            Character.isISOControl(ch) ||
            code in 0x200B..0x200F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069 ||
            code == 0xFEFF
    }

    private fun hasUnpairedSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return true
                i += 2
            } else if (Character.isLowSurrogate(ch)) {
                return true
            } else {
                i += 1
            }
        }
        return false
    }

    private fun hasValidHttpAuthority(url: String, schemeEnd: Int): Boolean {
        if (schemeEnd >= url.length) return false
        var authorityEnd = url.length
        for (i in schemeEnd until url.length) {
            val ch = url[i]
            if (ch == '/' || ch == '?' || ch == '#') {
                authorityEnd = i
                break
            }
        }
        val authority = url.substring(schemeEnd, authorityEnd)
        if (authority.isEmpty() || authority.contains('@')) return false

        val host: String
        val portPart: String?
        if (authority.startsWith('[')) {
            val closeBracket = authority.indexOf(']')
            if (closeBracket <= 1) return false
            host = authority.substring(0, closeBracket + 1)
            portPart = when {
                closeBracket + 1 == authority.length -> null
                authority[closeBracket + 1] == ':' -> authority.substring(closeBracket + 2)
                else -> return false
            }
        } else {
            val colonIdx = authority.lastIndexOf(':')
            if (colonIdx >= 0) {
                host = authority.substring(0, colonIdx)
                portPart = authority.substring(colonIdx + 1)
            } else {
                host = authority
                portPart = null
            }
            if (host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        }
        if (host.isEmpty()) return false
        if (portPart != null) {
            if (portPart.isEmpty() || !digitsOnlyRegex.matches(portPart)) return false
            val port = portPart.toIntOrNull() ?: return false
            if (port !in MIN_PORT..MAX_PORT) return false
        }
        return true
    }

    private fun hasValidMailtoAddress(remainder: String): Boolean {
        if (remainder.isEmpty()) return false
        val addressPart = remainder.substringBefore('?')
        if (addressPart.isEmpty() || addressPart.contains('/')) return false
        val atIdx = addressPart.indexOf('@')
        if (atIdx <= 0 || atIdx >= addressPart.lastIndex) return false
        if (addressPart.indexOf('@', atIdx + 1) >= 0) return false
        val domain = addressPart.substring(atIdx + 1)
        return domain.isNotEmpty() && !domain.startsWith('.') && !domain.endsWith('.')
    }

    private fun hasValidTelNumber(remainder: String): Boolean {
        if (remainder.isEmpty() || remainder.length > MAX_TEL_LENGTH) return false
        var hasDigit = false
        for (ch in remainder) {
            when {
                ch in '0'..'9' -> hasDigit = true
                ch == '+' || ch == '-' || ch == '.' || ch == '(' || ch == ')' || ch == '*' || ch == '#' -> Unit
                else -> return false
            }
        }
        return hasDigit
    }

    private fun hasValidRelativeAnchor(anchor: String): Boolean {
        if (anchor.length < 2 || anchor.length > MAX_ANCHOR_LENGTH || anchor[0] != '#') return false
        if (anchor.contains("..")) return false
        for (i in 1 until anchor.length) {
            val ch = anchor[i]
            val allowed = ch in 'a'..'z' ||
                ch in 'A'..'Z' ||
                ch in '0'..'9' ||
                ch in '\u0400'..'\u052F' ||
                ch == '-' || ch == '_' || ch == '.'
            if (!allowed) return false
        }
        return true
    }

    private fun matchMarkdownFenceOpen(line: String): Pair<Char, Int>? {
        val match = fenceOpenRegex.matchEntire(line) ?: return null
        val marker = match.groupValues[1]
        val info = match.groupValues[2]
        if (marker[0] == '`' && info.contains('`')) return null
        return marker[0] to marker.length
    }

    private fun isMarkdownFenceClose(line: String, fenceChar: Char, minLength: Int): Boolean {
        val trimmed = line.trimStart(' ', '\t')
        if (line.length - trimmed.length > 3) return false
        var count = 0
        while (count < trimmed.length && trimmed[count] == fenceChar) {
            count += 1
        }
        if (count < minLength) return false
        return trimmed.substring(count).all { it == ' ' || it == '\t' }
    }

    private fun sanitizeMarkdownInlineLine(line: String, depth: Int = 0): String {
        if (line.isEmpty()) return ""
        val sb = StringBuilder(line.length)
        val unclosedMarkers = HashSet<String>()
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '`') {
                var tickCount = 0
                while (i + tickCount < line.length && line[i + tickCount] == '`') {
                    tickCount += 1
                }
                val marker = line.substring(i, i + tickCount)
                val close = if (marker in unclosedMarkers) {
                    -1
                } else {
                    line.indexOf(marker, startIndex = i + tickCount)
                }
                if (close >= 0) {
                    sb.append(line, i, close + tickCount)
                    i = close + tickCount
                } else {
                    unclosedMarkers.add(marker)
                    sb.append(marker)
                    i += tickCount
                }
                continue
            }

            if (ch == '!' && i + 1 < line.length && line[i + 1] == '[') {
                val parsed = parseMarkdownLinkAt(line, i + 1, unclosedMarkers)
                if (parsed != null) {
                    val safeLabel = sanitizeNestedMarkdownLabel(parsed.label, depth + 1)
                    val destPair = extractMarkdownDestination(parsed.rawDestination)
                    val safeUrl = if (destPair != null) sanitizeExportUri(destPair.first) else null
                    if (destPair != null && safeUrl != null) {
                        sb.append("![").append(safeLabel).append("](").append(safeUrl)
                            .append(destPair.second).append(')')
                    } else {
                        sb.append(safeLabel)
                    }
                    i = parsed.endExclusive
                    continue
                }
            }

            if (ch == '[') {
                val parsed = parseMarkdownLinkAt(line, i, unclosedMarkers)
                if (parsed != null) {
                    val safeLabel = sanitizeNestedMarkdownLabel(parsed.label, depth + 1)
                    val destPair = extractMarkdownDestination(parsed.rawDestination)
                    val safeUrl = if (destPair != null) sanitizeExportUri(destPair.first) else null
                    if (destPair != null && safeUrl != null) {
                        sb.append('[').append(safeLabel).append("](").append(safeUrl)
                            .append(destPair.second).append(')')
                    } else {
                        sb.append(safeLabel)
                    }
                    i = parsed.endExclusive
                    continue
                }
            }

            if (ch == '<') {
                val autolink = matchUriAutolink(line, i, unclosedMarkers)
                if (autolink != null) {
                    val safeUrl = sanitizeExportUri(autolink.first)
                    if (safeUrl != null) {
                        sb.append('<').append(safeUrl).append('>')
                    }
                    i = autolink.second
                    continue
                }
            }

            sb.append(ch)
            i += 1
        }
        return sb.toString()
    }

    private fun sanitizeNestedMarkdownLabel(label: String, nextDepth: Int): String {
        if (label.isEmpty()) return ""
        if (!label.contains('[') && !label.contains('<')) return label
        if (nextDepth >= MAX_MARKDOWN_SANITIZE_DEPTH) return ""
        return sanitizeMarkdownInlineLine(label, nextDepth)
    }

    private fun extractMarkdownDestination(rawDestination: String): Pair<String, String>? {
        if (rawDestination.any(::isUnsafeUriControlChar)) return null
        val trimmed = rawDestination.trim(' ')
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith('<')) {
            val closeAngle = trimmed.indexOf('>')
            if (closeAngle <= 1) return null
            val dest = trimmed.substring(1, closeAngle)
            val tail = trimmed.substring(closeAngle + 1)
            if (tail.isNotEmpty() && !isValidOptionalLinkTitle(tail)) return null
            return dest to tail
        }
        val spaceIdx = trimmed.indexOf(' ')
        if (spaceIdx < 0) return trimmed to ""
        val dest = trimmed.substring(0, spaceIdx)
        val tail = trimmed.substring(spaceIdx)
        return if (isValidOptionalLinkTitle(tail)) {
            dest to tail
        } else {
            trimmed to ""
        }
    }

    private fun isValidOptionalLinkTitle(tail: String): Boolean {
        val trimmed = tail.trim(' ')
        if (trimmed.isEmpty()) return true
        if (trimmed.length < 2) return false
        val first = trimmed.first()
        val last = trimmed.last()
        val closeDelimiter = when {
            first == '"' && last == '"' -> '"'
            first == '\'' && last == '\'' -> '\''
            first == '(' && last == ')' -> ')'
            else -> return false
        }
        val inner = trimmed.substring(1, trimmed.length - 1)
        return inner.none { it == closeDelimiter || it == '<' || it == '>' }
    }

    private fun nextUniqueEntryName(baseName: String, usedNamesLower: MutableSet<String>): String {
        var candidate = "$baseName.md"
        if (usedNamesLower.add(candidate.lowercase(Locale.ROOT))) {
            return candidate
        }
        var suffix = 2
        while (true) {
            candidate = "$baseName-$suffix.md"
            if (usedNamesLower.add(candidate.lowercase(Locale.ROOT))) {
                return candidate
            }
            suffix += 1
        }
    }

    private fun yamlDoubleQuoted(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else -> if (ch.code < 0x20 || ch.code == 0x7F) {
                    sb.append(String.format(Locale.ROOT, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    private fun renderPlainBlock(block: MarkdownBlock): String = when (block) {
        is MarkdownBlock.Heading -> stripInlineMarkdown(block.text)
        is MarkdownBlock.Paragraph -> block.text.lines().joinToString("\n") { stripInlineMarkdown(it) }
        is MarkdownBlock.ChecklistItem -> {
            val indent = "  ".repeat(block.indentLevel.coerceIn(0, MAX_LIST_INDENT))
            val mark = if (block.checked) "[x]" else "[ ]"
            "$indent$mark ${stripInlineMarkdown(block.text)}"
        }
        is MarkdownBlock.BulletItem -> {
            val indent = "  ".repeat(block.indentLevel.coerceIn(0, MAX_LIST_INDENT))
            "$indent- ${stripInlineMarkdown(block.text)}"
        }
        is MarkdownBlock.NumberedItem -> {
            val indent = "  ".repeat(block.indentLevel.coerceIn(0, MAX_LIST_INDENT))
            "$indent${block.number}. ${stripInlineMarkdown(block.text)}"
        }
        is MarkdownBlock.Quote -> block.text.lines().joinToString("\n") { "  ${stripInlineMarkdown(it)}" }
        is MarkdownBlock.Callout -> {
            val header = "${block.kind.name}: ${stripInlineMarkdown(block.title)}"
            val body = block.body.lines()
                .filter(String::isNotBlank)
                .joinToString("\n") { "  ${stripInlineMarkdown(it)}" }
            if (body.isEmpty()) header else "$header\n$body"
        }
        is MarkdownBlock.CodeBlock -> sanitizeExportText(block.code)
        is MarkdownBlock.Table -> {
            val rows = ArrayList<String>(block.rows.size + 1)
            rows.add(block.headers.joinToString(" | ") { stripInlineMarkdown(it) })
            for (row in block.rows) {
                rows.add(row.joinToString(" | ") { stripInlineMarkdown(it) })
            }
            rows.joinToString("\n")
        }
        is MarkdownBlock.Divider -> "---"
    }

    private fun renderHtmlBlocks(
        blocks: List<MarkdownBlock>,
        rawLines: List<String>,
        isRussian: Boolean,
        sb: StringBuilder,
    ) {
        var i = 0
        while (i < blocks.size) {
            when (val block = blocks[i]) {
                is MarkdownBlock.ChecklistItem -> {
                    sb.append("<ul class=\"checklist\">\n")
                    while (i < blocks.size && blocks[i] is MarkdownBlock.ChecklistItem) {
                        val item = blocks[i] as MarkdownBlock.ChecklistItem
                        renderHtmlChecklistItem(item, sb)
                        i += 1
                    }
                    sb.append("</ul>\n")
                }
                is MarkdownBlock.BulletItem -> {
                    sb.append("<ul>\n")
                    while (i < blocks.size && blocks[i] is MarkdownBlock.BulletItem) {
                        val item = blocks[i] as MarkdownBlock.BulletItem
                        val style = indentStyleAttr(item.indentLevel)
                        sb.append("<li").append(style).append(">")
                            .append(renderInlineHtml(item.text)).append("</li>\n")
                        i += 1
                    }
                    sb.append("</ul>\n")
                }
                is MarkdownBlock.NumberedItem -> {
                    sb.append("<ol>\n")
                    while (i < blocks.size && blocks[i] is MarkdownBlock.NumberedItem) {
                        val item = blocks[i] as MarkdownBlock.NumberedItem
                        val style = indentStyleAttr(item.indentLevel)
                        sb.append("<li value=\"").append(item.number.coerceAtLeast(1)).append("\"").append(style).append(">")
                            .append(renderInlineHtml(item.text)).append("</li>\n")
                        i += 1
                    }
                    sb.append("</ol>\n")
                }
                else -> {
                    renderSingleHtmlBlock(block, rawLines, isRussian, sb)
                    i += 1
                }
            }
        }
    }

    private fun renderHtmlChecklistItem(item: MarkdownBlock.ChecklistItem, sb: StringBuilder) {
        val checkedClass = if (item.checked) " checked" else ""
        val checkedAttr = if (item.checked) " checked" else ""
        val style = indentStyleAttr(item.indentLevel)
        sb.append("<li class=\"checklist-item").append(checkedClass).append("\"").append(style).append(">")
            .append("<input type=\"checkbox\" disabled").append(checkedAttr).append("> ")
            .append("<span>").append(renderInlineHtml(item.text)).append("</span>")
            .append("</li>\n")
    }

    private fun renderSingleHtmlBlock(
        block: MarkdownBlock,
        rawLines: List<String>,
        isRussian: Boolean,
        sb: StringBuilder,
    ) {
        when (block) {
            is MarkdownBlock.Heading -> {
                val level = block.level.coerceIn(1, 6)
                sb.append("<h").append(level).append(">")
                    .append(renderInlineHtml(block.text))
                    .append("</h").append(level).append(">\n")
            }
            is MarkdownBlock.Paragraph -> renderHtmlParagraphWithHeadings(block.text, sb)
            is MarkdownBlock.Quote -> {
                sb.append("<blockquote>").append(renderInlineHtmlLines(block.text)).append("</blockquote>\n")
            }
            is MarkdownBlock.Callout -> {
                val kindClass = when (block.kind) {
                    CalloutKind.NOTE -> "note"
                    CalloutKind.TIP -> "tip"
                    CalloutKind.WARN -> "warn"
                }
                val resolvedTitle = resolveCalloutTitle(block.kind, block.title, isRussian)
                sb.append("<aside class=\"callout callout-").append(kindClass).append("\">\n")
                    .append("<div class=\"callout-title\">").append(escapeHtml(resolvedTitle)).append("</div>\n")
                    .append("<div class=\"callout-body\">").append(renderInlineHtmlLines(block.body)).append("</div>\n")
                    .append("</aside>\n")
            }
            is MarkdownBlock.CodeBlock -> {
                val safeLang = sanitizeCodeLanguage(block.language)
                val langAttr = if (safeLang.isNotEmpty()) " class=\"language-$safeLang\"" else ""
                sb.append("<pre><code").append(langAttr).append(">")
                    .append(escapeHtml(block.code))
                    .append("</code></pre>\n")
            }
            is MarkdownBlock.Table -> renderHtmlTable(block, rawLines, sb)
            is MarkdownBlock.Divider -> sb.append("<hr>\n")
            is MarkdownBlock.ChecklistItem,
            is MarkdownBlock.BulletItem,
            is MarkdownBlock.NumberedItem -> Unit
        }
    }

    private fun renderHtmlParagraphWithHeadings(text: String, sb: StringBuilder) {
        val lines = text.lines()
        val buffer = ArrayList<String>()
        fun flushParagraph() {
            if (buffer.isEmpty()) return
            sb.append("<p>")
                .append(buffer.joinToString("<br>") { renderInlineHtml(it) })
                .append("</p>\n")
            buffer.clear()
        }

        for (line in lines) {
            val headingMatch = htmlHeadingRegex.matchEntire(line)
            if (headingMatch != null) {
                flushParagraph()
                val level = headingMatch.groupValues[1].length.coerceIn(1, 6)
                val headingText = headingMatch.groupValues[2].trim()
                sb.append("<h").append(level).append(">")
                    .append(renderInlineHtml(headingText))
                    .append("</h").append(level).append(">\n")
            } else {
                buffer.add(line)
            }
        }
        flushParagraph()
    }

    private fun resolveCalloutTitle(kind: CalloutKind, parsedTitle: String, isRussian: Boolean): String {
        if (!isRussian) return parsedTitle
        return when {
            kind == CalloutKind.NOTE && parsedTitle == "Note" -> "Заметка"
            kind == CalloutKind.TIP && parsedTitle == "Tip" -> "Совет"
            kind == CalloutKind.WARN && parsedTitle == "Warning" -> "Внимание"
            else -> parsedTitle
        }
    }

    private fun renderHtmlTable(
        table: MarkdownBlock.Table,
        rawLines: List<String>,
        sb: StringBuilder,
    ) {
        val alignments = parseTableAlignments(rawLines.getOrNull(table.lineIndex + 1), table.headers.size)
        sb.append("<table>\n<thead>\n<tr>")
        for (col in table.headers.indices) {
            val alignAttr = tableAlignStyleAttr(alignments.getOrNull(col))
            sb.append("<th").append(alignAttr).append(">")
                .append(renderInlineHtml(table.headers[col]))
                .append("</th>")
        }
        sb.append("</tr>\n</thead>\n<tbody>\n")
        for (row in table.rows) {
            sb.append("<tr>")
            for (col in row.indices) {
                val alignAttr = tableAlignStyleAttr(alignments.getOrNull(col))
                sb.append("<td").append(alignAttr).append(">")
                    .append(renderInlineHtml(row[col]))
                    .append("</td>")
            }
            sb.append("</tr>\n")
        }
        sb.append("</tbody>\n</table>\n")
    }

    private fun parseTableAlignments(separatorLine: String?, columnCount: Int): List<TableAlign?> {
        if (separatorLine == null || !separatorLine.contains('|')) return List(columnCount) { null }
        val trimmed = separatorLine.trim().removePrefix("|").removeSuffix("|")
        val cells = trimmed.split('|').map(String::trim)
        return List(columnCount) { index ->
            val cell = cells.getOrNull(index).orEmpty()
            val hasLeft = cell.startsWith(':')
            val hasRight = cell.endsWith(':')
            when {
                hasLeft && hasRight -> TableAlign.CENTER
                hasRight -> TableAlign.RIGHT
                hasLeft -> TableAlign.LEFT
                else -> null
            }
        }
    }

    private fun tableAlignStyleAttr(align: TableAlign?): String =
        if (align == null) "" else " style=\"text-align: ${align.cssValue};\""

    private fun sanitizeCodeLanguage(raw: String): String =
        raw.trim().replace(safeCodeLangRegex, "").take(MAX_LANG_LENGTH)

    private fun sanitizeHtmlLanguage(raw: String): String {
        val cleaned = raw.trim().replace(safeHtmlLangRegex, "").take(MAX_HTML_LANG_LENGTH)
        return cleaned.ifEmpty { "en" }
    }

    private fun indentStyleAttr(indentLevel: Int): String {
        val clamped = indentLevel.coerceIn(0, MAX_LIST_INDENT)
        if (clamped == 0) return ""
        val rem = String.format(Locale.ROOT, "%.2f", clamped * INDENT_STEP_REM)
        return " style=\"margin-left: ${rem}rem;\""
    }

    private fun renderInlineHtmlLines(text: String): String =
        text.lines().joinToString("<br>") { renderInlineHtml(it) }

    private fun stripInlineMarkdown(text: String, depth: Int = 0): String =
        renderInline(text, depth, htmlMode = false)

    private fun renderInlineHtml(text: String, depth: Int = 0): String =
        renderInline(text, depth, htmlMode = true)

    private data class ParsedMarkdownLink(
        val label: String,
        val rawDestination: String,
        val endExclusive: Int,
    )

    private fun renderInline(text: String, depth: Int, htmlMode: Boolean): String {
        if (text.isEmpty()) return ""
        if (depth >= MAX_INLINE_DEPTH) {
            return if (htmlMode) escapeHtml(text) else sanitizeExportText(text)
        }
        val sb = StringBuilder(text.length + 16)
        val unclosedMarkers = HashSet<String>()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val consumed = when (ch) {
                '`' -> tryRenderCodeSpan(text, i, htmlMode, sb, unclosedMarkers)
                '!' -> tryRenderImage(text, i, htmlMode, sb, unclosedMarkers)
                '[' -> tryRenderLink(text, i, htmlMode, sb, unclosedMarkers)
                '<' -> tryRenderAutolink(text, i, htmlMode, sb, unclosedMarkers)
                '*' -> tryRenderStarSpan(text, i, depth, htmlMode, sb, unclosedMarkers)
                '_' -> tryRenderUnderscoreSpan(text, i, depth, htmlMode, sb, unclosedMarkers)
                '~' -> tryRenderStrikeSpan(text, i, depth, htmlMode, sb, unclosedMarkers)
                else -> 0
            }
            if (consumed > 0) {
                i += consumed
            } else if (Character.isHighSurrogate(ch)) {
                if (i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                    sb.append(ch)
                    sb.append(text[i + 1])
                    i += 2
                } else {
                    i += 1
                }
            } else if (Character.isLowSurrogate(ch) || isUnsafeExportControlChar(ch)) {
                i += 1
            } else if (ch == '\u2028' || ch == '\u2029') {
                sb.append(if (htmlMode) "<br>" else "\n")
                i += 1
            } else {
                sb.append(if (htmlMode) escapeHtmlChar(ch) else ch)
                i += 1
            }
        }
        return sb.toString()
    }

    private fun tryRenderCodeSpan(
        text: String,
        start: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        var tickCount = 0
        while (start + tickCount < text.length && text[start + tickCount] == '`') {
            tickCount += 1
        }
        val marker = text.substring(start, start + tickCount)
        if (marker in unclosedMarkers) return 0
        val close = text.indexOf(marker, startIndex = start + tickCount)
        if (close < 0) {
            unclosedMarkers.add(marker)
            return 0
        }
        val inner = text.substring(start + tickCount, close)
        if (htmlMode) {
            out.append("<code>").append(escapeHtml(inner)).append("</code>")
        } else {
            out.append(sanitizeExportText(inner))
        }
        return (close + tickCount) - start
    }

    private fun tryRenderImage(
        text: String,
        start: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        if (start + 1 >= text.length || text[start + 1] != '[') return 0
        val parsed = parseMarkdownLinkAt(text, start + 1, unclosedMarkers) ?: return 0
        val dest = extractMarkdownDestination(parsed.rawDestination)?.first
        val safeUrl = dest?.let(::sanitizeExportUri)
        if (htmlMode) {
            if (safeUrl != null &&
                (safeUrl.startsWith("https://", ignoreCase = true) ||
                    safeUrl.startsWith("http://", ignoreCase = true))
            ) {
                val displayLabel = parsed.label.ifEmpty { safeUrl }
                out.append("<a href=\"").append(escapeHtml(safeUrl))
                    .append("\" rel=\"noopener noreferrer\">")
                    .append(escapeHtml(displayLabel))
                    .append("</a>")
            } else {
                out.append(escapeHtml(parsed.label))
            }
        } else {
            out.append(sanitizeExportText(parsed.label))
        }
        return parsed.endExclusive - start
    }

    private fun tryRenderLink(
        text: String,
        start: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        val parsed = parseMarkdownLinkAt(text, start, unclosedMarkers) ?: return 0
        val dest = extractMarkdownDestination(parsed.rawDestination)?.first
        val safeUrl = dest?.let(::sanitizeExportUri)
        if (htmlMode) {
            if (safeUrl != null) {
                out.append("<a href=\"").append(escapeHtml(safeUrl))
                    .append("\" rel=\"noopener noreferrer\">")
                    .append(escapeHtml(parsed.label))
                    .append("</a>")
            } else {
                out.append(escapeHtml(parsed.label))
            }
        } else {
            out.append(sanitizeExportText(parsed.label))
        }
        return parsed.endExclusive - start
    }

    private fun tryRenderAutolink(
        text: String,
        start: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        val match = matchUriAutolink(text, start, unclosedMarkers) ?: return 0
        val safeUrl = sanitizeExportUri(match.first)
        if (safeUrl != null) {
            if (htmlMode) {
                val escaped = escapeHtml(safeUrl)
                out.append("<a href=\"").append(escaped)
                    .append("\" rel=\"noopener noreferrer\">")
                    .append(escaped)
                    .append("</a>")
            } else {
                out.append(sanitizeExportText(safeUrl))
            }
        }
        return match.second - start
    }

    private fun parseMarkdownLinkAt(
        text: String,
        bracketStart: Int,
        unclosedMarkers: MutableSet<String>,
    ): ParsedMarkdownLink? {
        if ("](" in unclosedMarkers || ")" in unclosedMarkers) return null
        val labelLimit = minOf(text.length, bracketStart + 1 + MAX_LINK_LABEL_SCAN)
        var idx = bracketStart + 1
        var bracketDepth = 1
        while (idx < labelLimit && bracketDepth > 0) {
            val c = text[idx]
            if (c == '\\' && idx + 1 < labelLimit) {
                idx += 2
                continue
            }
            if (c == '\n' || c == '\r') return null
            if (c == '[') bracketDepth += 1
            else if (c == ']') bracketDepth -= 1
            idx += 1
        }
        if (bracketDepth != 0) {
            if (text.indexOf(']', startIndex = bracketStart + 1) < 0) {
                unclosedMarkers.add("](")
            }
            return null
        }
        val labelEnd = idx - 1
        if (idx >= text.length || text[idx] != '(') return null

        val urlStart = idx + 1
        val urlLimit = minOf(text.length, urlStart + MAX_LINK_URL_SCAN)
        var urlIdx = urlStart
        var parenDepth = 1
        var firstCloseParen = -1
        while (urlIdx < urlLimit && parenDepth > 0) {
            val c = text[urlIdx]
            if (c == '\\' && urlIdx + 1 < urlLimit) {
                urlIdx += 2
                continue
            }
            if (c == '\n' || c == '\r') break
            if (c == '(') {
                parenDepth += 1
            } else if (c == ')') {
                if (firstCloseParen < 0) firstCloseParen = urlIdx
                parenDepth -= 1
            }
            urlIdx += 1
        }
        if (parenDepth == 0) {
            val label = text.substring(bracketStart + 1, labelEnd)
            val rawDest = text.substring(urlStart, urlIdx - 1)
            return ParsedMarkdownLink(label = label, rawDestination = rawDest, endExclusive = urlIdx)
        }
        if (firstCloseParen >= 0) {
            val candidateDest = text.substring(urlStart, firstCloseParen)
            if (sanitizeExportUri(candidateDest) == null) {
                val label = text.substring(bracketStart + 1, labelEnd)
                return ParsedMarkdownLink(
                    label = label,
                    rawDestination = candidateDest,
                    endExclusive = firstCloseParen + 1,
                )
            }
            return null
        }
        if (text.indexOf(')', startIndex = urlStart) < 0) {
            unclosedMarkers.add(")")
        }
        return null
    }

    private fun matchUriAutolink(
        text: String,
        start: Int,
        unclosedMarkers: MutableSet<String>,
    ): Pair<String, Int>? {
        if (">" in unclosedMarkers) return null
        val limit = minOf(text.length, start + 1 + MAX_EXPORT_URI_LENGTH)
        var close = -1
        for (idx in (start + 1) until limit) {
            val c = text[idx]
            if (c == '\n' || c == '\r' || c == '<') return null
            if (c == '>') {
                close = idx
                break
            }
        }
        if (close < 0) {
            if (text.indexOf('>', startIndex = start + 1) < 0) {
                unclosedMarkers.add(">")
            }
            return null
        }
        if (close <= start + 1) return null
        val inner = text.substring(start + 1, close)
        val colonIdx = inner.indexOf(':')
        if (colonIdx <= 0) return null
        val rawScheme = inner.substring(0, colonIdx)
        // Exclude HTML tags like <a href="javascript:..."> where attribute syntax precedes ':'.
        if (rawScheme.any { it == '=' || it == '"' || it == '\'' || it == '/' }) return null
        val normalizedScheme = buildString(rawScheme.length) {
            for (ch in rawScheme) {
                if (!ch.isWhitespace() && !isUnsafeUriControlChar(ch)) {
                    append(ch.lowercaseChar())
                }
            }
        }
        if (normalizedScheme.isEmpty() || normalizedScheme[0] !in 'a'..'z') return null
        val isSafeAutolink = sanitizeExportUri(inner) != null
        val isForbiddenAutolink = normalizedScheme in forbiddenUriSchemes
        if (!isSafeAutolink && !isForbiddenAutolink) return null
        return inner to (close + 1)
    }

    private fun tryRenderStarSpan(
        text: String,
        start: Int,
        depth: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        if (text.startsWith("***", start) && "***" !in unclosedMarkers) {
            val close = text.indexOf("***", startIndex = start + 3)
            if (close < 0) {
                unclosedMarkers.add("***")
            } else if (close > start + 3 && !text[start + 3].isWhitespace() && !text[close - 1].isWhitespace()) {
                val inner = renderInline(text.substring(start + 3, close), depth + 1, htmlMode)
                if (htmlMode) out.append("<strong><em>").append(inner).append("</em></strong>") else out.append(inner)
                return (close + 3) - start
            }
        }
        if (text.startsWith("**", start) && "**" !in unclosedMarkers) {
            val close = text.indexOf("**", startIndex = start + 2)
            if (close < 0) {
                unclosedMarkers.add("**")
            } else if (close > start + 2 && !text[start + 2].isWhitespace() && !text[close - 1].isWhitespace()) {
                val inner = renderInline(text.substring(start + 2, close), depth + 1, htmlMode)
                if (htmlMode) out.append("<strong>").append(inner).append("</strong>") else out.append(inner)
                return (close + 2) - start
            }
        }
        if ("*" in unclosedMarkers) return 0
        val close = text.indexOf('*', startIndex = start + 1)
        if (close < 0) {
            unclosedMarkers.add("*")
            return 0
        }
        if (close > start + 1 && !text[start + 1].isWhitespace() && !text[close - 1].isWhitespace()) {
            val inner = renderInline(text.substring(start + 1, close), depth + 1, htmlMode)
            if (htmlMode) out.append("<em>").append(inner).append("</em>") else out.append(inner)
            return (close + 1) - start
        }
        return 0
    }

    private fun tryRenderUnderscoreSpan(
        text: String,
        start: Int,
        depth: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        if (start > 0 && text[start - 1].isLetterOrDigit()) return 0
        if (text.startsWith("___", start) && "___" !in unclosedMarkers) {
            val close = text.indexOf("___", startIndex = start + 3)
            if (close < 0) {
                unclosedMarkers.add("___")
            } else if (close > start + 3 &&
                !text[start + 3].isWhitespace() &&
                !text[close - 1].isWhitespace() &&
                !isFollowedByWordChar(text, close + 3)
            ) {
                val inner = renderInline(text.substring(start + 3, close), depth + 1, htmlMode)
                if (htmlMode) out.append("<strong><em>").append(inner).append("</em></strong>") else out.append(inner)
                return (close + 3) - start
            }
        }
        if (text.startsWith("__", start) && "__" !in unclosedMarkers) {
            val close = text.indexOf("__", startIndex = start + 2)
            if (close < 0) {
                unclosedMarkers.add("__")
            } else if (close > start + 2 &&
                !text[start + 2].isWhitespace() &&
                !text[close - 1].isWhitespace() &&
                !isFollowedByWordChar(text, close + 2)
            ) {
                val inner = renderInline(text.substring(start + 2, close), depth + 1, htmlMode)
                if (htmlMode) out.append("<strong>").append(inner).append("</strong>") else out.append(inner)
                return (close + 2) - start
            }
        }
        if ("_" in unclosedMarkers) return 0
        val close = text.indexOf('_', startIndex = start + 1)
        if (close < 0) {
            unclosedMarkers.add("_")
            return 0
        }
        if (close > start + 1 &&
            !text[start + 1].isWhitespace() &&
            !text[close - 1].isWhitespace() &&
            !isFollowedByWordChar(text, close + 1)
        ) {
            val inner = renderInline(text.substring(start + 1, close), depth + 1, htmlMode)
            if (htmlMode) out.append("<em>").append(inner).append("</em>") else out.append(inner)
            return (close + 1) - start
        }
        return 0
    }

    private fun tryRenderStrikeSpan(
        text: String,
        start: Int,
        depth: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        if (!text.startsWith("~~", start) || "~~" in unclosedMarkers) return 0
        val close = text.indexOf("~~", startIndex = start + 2)
        if (close < 0) {
            unclosedMarkers.add("~~")
            return 0
        }
        if (close <= start + 2) return 0
        val inner = renderInline(text.substring(start + 2, close), depth + 1, htmlMode)
        if (htmlMode) out.append("<del>").append(inner).append("</del>") else out.append(inner)
        return (close + 2) - start
    }

    private fun isFollowedByWordChar(text: String, index: Int): Boolean =
        index < text.length && text[index].isLetterOrDigit()

    private fun escapeHtmlChar(ch: Char): String = when (ch) {
        '&' -> "&amp;"
        '<' -> "&lt;"
        '>' -> "&gt;"
        '"' -> "&quot;"
        '\'' -> "&#39;"
        else -> ch.toString()
    }
}

/**
 * Android-backed paginated A4 PDF exporter isolated from [NoteExportEngine] so JVM unit tests
 * never load `android.graphics.pdf.PdfDocument`.
 */
object NotePdfExporter {
    const val MAX_PDF_PAGES = 200
    const val MAX_PDF_CHARS = 500_000
    const val MAX_PDF_BYTES: Long = 16L * 1024L * 1024L

    private const val PAGE_WIDTH_PT = 595
    private const val PAGE_HEIGHT_PT = 842
    private const val MARGIN_PT = 40f
    private const val CONTENT_WIDTH_PT = PAGE_WIDTH_PT - MARGIN_PT * 2f
    private const val FOOTER_RESERVE_PT = 28f
    private const val MAX_INDENT_WIDTH_RATIO = 0.5f

    private const val TITLE_SIZE_PT = 18f
    private const val TITLE_LINE_HEIGHT_PT = 23f
    private const val META_SIZE_PT = 9.5f
    private const val META_LINE_HEIGHT_PT = 14f
    private const val BODY_SIZE_PT = 11f
    private const val BODY_LINE_HEIGHT_PT = 16f
    private const val FOOTER_SIZE_PT = 8.5f

    private const val COLOR_TITLE = 0xFF1A1A1A.toInt()
    private const val COLOR_META = 0xFF5A6570.toInt()
    private const val COLOR_BODY = 0xFF22262A.toInt()
    private const val COLOR_DIVIDER = 0xFFD0D7DE.toInt()

    /**
     * Renders [note] to a paginated A4 (595×842 pt) PDF written to [outputStream] via a bounded
     * stream. Refuses locked or encrypted notes unless [decryptedContent] is explicitly provided,
     * before instantiating [PdfDocument]. Always closes [PdfDocument] in a `finally` block.
     */
    @JvmOverloads
    fun writeNotePdf(
        note: NoteItem,
        outputStream: OutputStream,
        decryptedContent: String? = null,
        locale: Locale = Locale.getDefault(),
    ): Result<Unit> = runCatching {
        val resolvedBody = NoteExportEngine.resolveExportContent(note, decryptedContent)
        val rawBodyText = sanitizePdfText(
            NoteExportEngine.exportPlainText(note.copy(title = ""), decryptedContent = resolvedBody),
        )
        val cleanTitle = sanitizePdfText(note.title).replace('\n', ' ').trim().ifEmpty { "note" }
        val cleanMeta = sanitizePdfText(buildMetadataLine(note)).replace('\n', ' ').trim()

        val document = PdfDocument()
        try {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_TITLE
                textSize = TITLE_SIZE_PT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textLocale = locale
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_META
                textSize = META_SIZE_PT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textLocale = locale
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_BODY
                textSize = BODY_SIZE_PT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                textLocale = locale
            }
            val dividerPaint = Paint().apply {
                color = COLOR_DIVIDER
                strokeWidth = 0.75f
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_META
                textSize = FOOTER_SIZE_PT
                textAlign = Paint.Align.RIGHT
                textLocale = locale
            }

            var pageNumber = 1
            var page = startNewPage(document, pageNumber)
            var canvas = page.canvas
            var cursorY = MARGIN_PT + TITLE_SIZE_PT
            val maxBodyY = PAGE_HEIGHT_PT - MARGIN_PT - FOOTER_RESERVE_PT

            val titleText = capPdfText(cleanTitle, MAX_PDF_CHARS)
            var remainingBudget = (MAX_PDF_CHARS - titleText.length).coerceAtLeast(0)
            var pageLimitReached = false
            for (line in wrapText(titleText, titlePaint, CONTENT_WIDTH_PT)) {
                if (cursorY > maxBodyY) {
                    if (pageNumber >= MAX_PDF_PAGES) {
                        pageLimitReached = true
                        break
                    }
                    finishPageWithFooter(document, page, canvas, footerPaint, pageNumber)
                    pageNumber += 1
                    page = startNewPage(document, pageNumber)
                    canvas = page.canvas
                    cursorY = MARGIN_PT + TITLE_SIZE_PT
                }
                canvas.drawText(line, MARGIN_PT, cursorY, titlePaint)
                cursorY += TITLE_LINE_HEIGHT_PT
            }

            val metaLine = capPdfText(cleanMeta, remainingBudget)
            remainingBudget = (remainingBudget - metaLine.length).coerceAtLeast(0)
            if (!pageLimitReached && metaLine.isNotEmpty()) {
                for (line in wrapText(metaLine, metaPaint, CONTENT_WIDTH_PT)) {
                    if (cursorY > maxBodyY) {
                        if (pageNumber >= MAX_PDF_PAGES) {
                            pageLimitReached = true
                            break
                        }
                        finishPageWithFooter(document, page, canvas, footerPaint, pageNumber)
                        pageNumber += 1
                        page = startNewPage(document, pageNumber)
                        canvas = page.canvas
                        cursorY = MARGIN_PT + META_SIZE_PT
                    }
                    canvas.drawText(line, MARGIN_PT, cursorY, metaPaint)
                    cursorY += META_LINE_HEIGHT_PT
                }
            }

            if (!pageLimitReached) {
                if (cursorY > maxBodyY) {
                    if (pageNumber >= MAX_PDF_PAGES) {
                        pageLimitReached = true
                    } else {
                        finishPageWithFooter(document, page, canvas, footerPaint, pageNumber)
                        pageNumber += 1
                        page = startNewPage(document, pageNumber)
                        canvas = page.canvas
                        cursorY = MARGIN_PT + BODY_SIZE_PT
                    }
                }
            }
            if (!pageLimitReached) {
                val dividerY = cursorY - 4f
                canvas.drawLine(MARGIN_PT, dividerY, PAGE_WIDTH_PT - MARGIN_PT, dividerY, dividerPaint)
                cursorY = dividerY + BODY_LINE_HEIGHT_PT + 6f

                val bodyText = capPdfText(rawBodyText, remainingBudget)
                val paragraphs = bodyText.lines()
                outer@ for (rawLine in paragraphs) {
                    if (rawLine.isEmpty()) {
                        cursorY += BODY_LINE_HEIGHT_PT * 0.65f
                        if (cursorY > maxBodyY) {
                            if (pageNumber >= MAX_PDF_PAGES) {
                                break@outer
                            }
                            finishPageWithFooter(document, page, canvas, footerPaint, pageNumber)
                            pageNumber += 1
                            page = startNewPage(document, pageNumber)
                            canvas = page.canvas
                            cursorY = MARGIN_PT + BODY_SIZE_PT
                        }
                        continue
                    }
                    for (wrapped in wrapText(rawLine, bodyPaint, CONTENT_WIDTH_PT)) {
                        if (cursorY > maxBodyY) {
                            if (pageNumber >= MAX_PDF_PAGES) {
                                break@outer
                            }
                            finishPageWithFooter(document, page, canvas, footerPaint, pageNumber)
                            pageNumber += 1
                            page = startNewPage(document, pageNumber)
                            canvas = page.canvas
                            cursorY = MARGIN_PT + BODY_SIZE_PT
                        }
                        canvas.drawText(wrapped, MARGIN_PT, cursorY, bodyPaint)
                        cursorY += BODY_LINE_HEIGHT_PT
                    }
                }
            }

            finishPageWithFooter(document, page, canvas, footerPaint, pageNumber)
            val bounded = NoteExportEngine.BoundedOutputStream(outputStream, MAX_PDF_BYTES)
            document.writeTo(bounded)
            bounded.flush()
        } finally {
            document.close()
        }
    }

    /**
     * Renders [note] to a PDF file atomically on [dispatcher] (default [Dispatchers.IO]) with
     * bounded output and guaranteed temp-file cleanup on failure.
     */
    internal suspend fun writeNotePdfToFile(
        note: NoteItem,
        targetFile: File,
        decryptedContent: String? = null,
        locale: Locale = Locale.getDefault(),
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): Result<Long> = try {
        val resolvedBody = NoteExportEngine.resolveExportContent(note, decryptedContent)
        val written = NoteExportEngine.writeExportAtomically(
            targetFile = targetFile,
            maxBytes = MAX_PDF_BYTES,
            dispatcher = dispatcher,
        ) { out ->
            writeNotePdf(note, out, decryptedContent = resolvedBody, locale = locale).getOrThrow()
        }
        Result.success(written)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

    private fun startNewPage(document: PdfDocument, pageNumber: Int): PdfDocument.Page {
        val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, pageNumber).create()
        return document.startPage(info)
    }

    private fun finishPageWithFooter(
        document: PdfDocument,
        page: PdfDocument.Page,
        canvas: Canvas,
        footerPaint: Paint,
        pageNumber: Int,
    ) {
        canvas.drawText(
            pageNumber.toString(),
            PAGE_WIDTH_PT - MARGIN_PT,
            PAGE_HEIGHT_PT - MARGIN_PT * 0.6f,
            footerPaint,
        )
        document.finishPage(page)
    }

    private fun buildMetadataLine(note: NoteItem): String {
        val parts = ArrayList<String>(2)
        val updatedIso = NoteExportEngine.formatIsoTimestamp(note.updatedAtMillis)
        if (updatedIso.isNotEmpty()) {
            parts.add(updatedIso)
        }
        val tags = note.tags
            .map { NoteExportEngine.sanitizeExportText(it).trim() }
            .filter(String::isNotEmpty)
        if (tags.isNotEmpty()) {
            parts.add(tags.joinToString(separator = "  ") { "#$it" })
        }
        return parts.joinToString(separator = "   •   ")
    }

    /**
     * Normalizes Cyrillic/UTF-8 text for PDF canvas drawing: strips null/control/bidi/unpaired
     * surrogate chars, normalizes CRLF/CR to LF, expands tabs to spaces, and applies NFC.
     */
    internal fun sanitizePdfText(raw: String): String {
        if (raw.isEmpty()) return ""
        val cleaned = NoteExportEngine.sanitizeExportText(raw)
        val sb = StringBuilder(cleaned.length)
        var i = 0
        while (i < cleaned.length) {
            when (val ch = cleaned[i]) {
                '\r' -> {
                    sb.append('\n')
                    if (i + 1 < cleaned.length && cleaned[i + 1] == '\n') {
                        i += 1
                    }
                }
                '\t' -> sb.append("    ")
                else -> sb.append(ch)
            }
            i += 1
        }
        return sb.toString()
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> =
        wrapPdfLine(
            text = text,
            maxWidth = maxWidth,
            measureWidth = paint::measureText,
            breakIndex = { word, start, end, limit ->
                paint.breakText(word, start, end, true, limit, null)
            },
        )

    /**
     * Pure-JVM line wrapper used by [NotePdfExporter] so Cyrillic, indentation, surrogate pairs,
     * and combining-mark wrapping can be verified without Android framework classes.
     */
    internal fun wrapPdfLine(
        text: String,
        maxWidth: Float,
        measureWidth: (String) -> Float,
        breakIndex: (String, Int, Int, Float) -> Int = { value, start, end, limit ->
            defaultBreakIndex(value, start, end, limit, measureWidth)
        },
    ): List<String> {
        if (text.isEmpty()) return listOf("")
        if (maxWidth <= 0f) return listOf(text)

        var indentEnd = 0
        while (indentEnd < text.length && text[indentEnd] == ' ') {
            indentEnd += 1
        }
        val rawIndent = text.substring(0, indentEnd)
        val body = text.substring(indentEnd)
        if (body.isEmpty()) return listOf("")

        val effectiveIndent = if (rawIndent.isNotEmpty() && measureWidth(rawIndent) <= maxWidth * MAX_INDENT_WIDTH_RATIO) {
            rawIndent
        } else {
            ""
        }

        val lines = ArrayList<String>()
        val words = body.split(' ')
        val current = StringBuilder(effectiveIndent)
        var hasWordOnLine = false

        for (word in words) {
            val candidate = if (!hasWordOnLine) "$current$word" else "$current $word"
            if (measureWidth(candidate) <= maxWidth) {
                current.setLength(0)
                current.append(candidate)
                hasWordOnLine = true
                continue
            }
            if (hasWordOnLine) {
                lines.add(current.toString())
                current.setLength(0)
                hasWordOnLine = false
            } else {
                current.setLength(0)
            }
            if (measureWidth(word) <= maxWidth) {
                current.append(word)
                hasWordOnLine = true
            } else {
                splitLongWordWith(word, maxWidth, lines, current, breakIndex)
                hasWordOnLine = current.isNotEmpty()
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return if (lines.isEmpty()) listOf("") else lines
    }

    internal fun capPdfText(text: String, maxChars: Int = MAX_PDF_CHARS): String {
        if (maxChars <= 0) return ""
        if (text.length <= maxChars) return text
        val suffix = "\n…"
        if (maxChars <= suffix.length) {
            var cut = maxChars
            if (cut > 0 && cut < text.length && Character.isHighSurrogate(text[cut - 1])) {
                cut -= 1
            }
            return text.substring(0, cut)
        }
        val budget = (maxChars - suffix.length).coerceAtLeast(0)
        var end = budget
        if (end > 0 && end < text.length && Character.isHighSurrogate(text[end - 1])) {
            end -= 1
        }
        while (end > 0 && end < text.length && isCombiningMark(text[end])) {
            end -= 1
            if (end > 0 && end < text.length && Character.isHighSurrogate(text[end - 1])) {
                end -= 1
            }
        }
        return text.substring(0, end) + suffix
    }

    internal fun splitLongWord(
        word: String,
        paint: Paint,
        maxWidth: Float,
        lines: MutableList<String>,
        remainder: StringBuilder,
    ) {
        splitLongWordWith(word, maxWidth, lines, remainder) { value, start, end, limit ->
            paint.breakText(value, start, end, true, limit, null)
        }
    }

    private fun splitLongWordWith(
        word: String,
        maxWidth: Float,
        lines: MutableList<String>,
        remainder: StringBuilder,
        breakIndex: (String, Int, Int, Float) -> Int,
    ) {
        var start = 0
        val length = word.length
        while (start < length) {
            val measured = breakIndex(word, start, length, maxWidth)
            var step = maxOf(1, measured)
            if (start + step < length &&
                Character.isHighSurrogate(word[start + step - 1]) &&
                Character.isLowSurrogate(word[start + step])
            ) {
                step = if (step > 1) step - 1 else minOf(2, length - start)
            }
            while (start + step < length && isCombiningMark(word[start + step])) {
                if (step > 1) {
                    step -= 1
                    if (start + step < length &&
                        Character.isHighSurrogate(word[start + step - 1]) &&
                        Character.isLowSurrogate(word[start + step])
                    ) {
                        step = if (step > 1) step - 1 else minOf(2, length - start)
                        break
                    }
                } else {
                    while (start + step < length && isCombiningMark(word[start + step])) {
                        step += 1
                    }
                    break
                }
            }
            val end = (start + step).coerceAtMost(length)
            if (end < length) {
                lines.add(word.substring(start, end))
            } else {
                remainder.append(word, start, end)
            }
            start = end
        }
    }

    private fun defaultBreakIndex(
        text: String,
        start: Int,
        end: Int,
        maxWidth: Float,
        measureWidth: (String) -> Float,
    ): Int {
        var low = 1
        var high = end - start
        var best = 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (measureWidth(text.substring(start, start + mid)) <= maxWidth) {
                best = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return best
    }

    private fun isCombiningMark(ch: Char): Boolean {
        val type = Character.getType(ch)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }
}
