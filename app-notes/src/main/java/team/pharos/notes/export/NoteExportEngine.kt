package team.pharos.notes.export

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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
    private const val DEFAULT_FALLBACK_NAME = "note"
    private const val MIN_ZIP_TIMESTAMP_MILLIS = 315_532_800_000L // 1980-01-01T00:00:00Z
    private const val MAX_INLINE_DEPTH = 4
    private const val MAX_LANG_LENGTH = 32
    private const val MAX_HTML_LANG_LENGTH = 16
    private const val MAX_LIST_INDENT = 8
    private const val INDENT_STEP_REM = 1.25

    private val safeHrefRegex = Regex(
        """^(?:https://|http://|mailto:)[^\s<>"'`\\]+$""",
        RegexOption.IGNORE_CASE,
    )
    private val safeCodeLangRegex = Regex("""[^A-Za-z0-9_+-]""")
    private val safeHtmlLangRegex = Regex("""[^A-Za-z0-9-]""")
    private val htmlHeadingRegex = Regex("""^[ \t]{0,3}(#{1,6})[ \t]+(.*)$""")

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
     * Preserves ASCII letters/digits, Cyrillic letters, `-`, and `_`; removes traversal sequences,
     * separators, null bytes, and repeated punctuation.
     */
    fun sanitizeFileName(raw: String, fallback: String = DEFAULT_FALLBACK_NAME, maxLen: Int = 64): String {
        val safeMax = maxLen.coerceAtLeast(1)
        val cleaned = sanitizeRawStem(raw, safeMax)
        if (cleaned.isNotEmpty()) return cleaned
        val cleanedFallback = sanitizeRawStem(fallback, safeMax)
        if (cleanedFallback.isNotEmpty()) return cleanedFallback
        return DEFAULT_FALLBACK_NAME.take(safeMax)
    }

    /**
     * Exports a note as UTF-8 Markdown with safely escaped YAML frontmatter.
     */
    fun exportMarkdown(note: NoteItem): String {
        val sb = StringBuilder(note.title.length + note.contentMarkdown.length + 128)
        val tags = note.tags.map(String::trim).filter(String::isNotEmpty)
        val updatedIso = formatIsoTimestamp(note.updatedAtMillis)

        sb.append("---\n")
        sb.append("title: ").append(yamlDoubleQuoted(note.title)).append('\n')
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

        if (note.contentMarkdown.isNotEmpty()) {
            sb.append('\n').append(note.contentMarkdown)
        }
        return sb.toString()
    }

    /**
     * Exports a note as clean plain text with Markdown syntax stripped while keeping
     * headings, checklists (`[x]`/`[ ]`), lists, code blocks, quotes, callouts, and tables readable.
     */
    fun exportPlainText(note: NoteItem): String {
        val sections = ArrayList<String>()
        val title = note.title.trim()
        if (title.isNotEmpty()) {
            sections.add(title)
        }

        val blocks = MarkdownBlockParser.parseBlocks(note.contentMarkdown)
        for (block in blocks) {
            sections.add(renderPlainBlock(block))
        }
        return sections.joinToString(separator = "\n\n").trimEnd()
    }

    /**
     * Exports a note as a self-contained, zero-JavaScript, zero-external-resource HTML5 document.
     * All untrusted text and attribute values are strictly HTML-entity escaped.
     */
    fun exportHtml(note: NoteItem): String = exportHtml(note, Locale.getDefault())

    /**
     * Exports a note as a self-contained, zero-JavaScript, zero-external-resource HTML5 document
     * using [locale] for the document `lang` attribute and default callout titles.
     */
    fun exportHtml(note: NoteItem, locale: Locale): String {
        val displayTitle = note.title.trim().ifEmpty { DEFAULT_FALLBACK_NAME }
        val escapedTitle = escapeHtml(displayTitle)
        val tags = note.tags.map(String::trim).filter(String::isNotEmpty)
        val updatedIso = formatIsoTimestamp(note.updatedAtMillis)
        val rawLines = note.contentMarkdown.lines()
        val blocks = MarkdownBlockParser.parseBlocks(note.contentMarkdown)
        val isRussian = locale.language.equals("ru", ignoreCase = true)
        val htmlLang = sanitizeHtmlLanguage(locale.language)

        val sb = StringBuilder(note.contentMarkdown.length * 2 + HTML_STYLES.length + 512)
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
     * Validates a single ZIP entry name against path traversal (`..`, `/`, `\`), null bytes,
     * control characters, and leading dots.
     */
    fun isSafeZipEntryName(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.contains('\u0000')) return false
        if (entryName.contains('/') || entryName.contains('\\')) return false
        if (entryName.contains("..")) return false
        if (entryName == "." || entryName.startsWith('.')) return false
        return entryName.none { it.code < 0x20 || it.code == 0x7F }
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
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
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

    private fun sanitizeRawStem(raw: String, maxLen: Int): String {
        val sb = StringBuilder(raw.length.coerceAtMost(maxLen))
        var pendingSeparator: Char? = null

        for (ch in raw) {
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

        val capped = if (sb.length > maxLen) sb.substring(0, maxLen) else sb.toString()
        return capped.trim('-', '_')
    }

    private fun isSafeNameChar(ch: Char): Boolean =
        ch in 'a'..'z' ||
            ch in 'A'..'Z' ||
            ch in '0'..'9' ||
            ch in '\u0400'..'\u04FF'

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
        is MarkdownBlock.CodeBlock -> block.code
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

    private fun renderInline(text: String, depth: Int, htmlMode: Boolean): String {
        if (text.isEmpty()) return ""
        if (depth >= MAX_INLINE_DEPTH) {
            return if (htmlMode) escapeHtml(text) else text
        }
        val sb = StringBuilder(text.length + 16)
        val unclosedMarkers = HashSet<String>()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val consumed = when (ch) {
                '`' -> tryRenderCodeSpan(text, i, htmlMode, sb, unclosedMarkers)
                '[' -> tryRenderLink(text, i, htmlMode, sb, unclosedMarkers)
                '*' -> tryRenderStarSpan(text, i, depth, htmlMode, sb, unclosedMarkers)
                '_' -> tryRenderUnderscoreSpan(text, i, depth, htmlMode, sb, unclosedMarkers)
                '~' -> tryRenderStrikeSpan(text, i, depth, htmlMode, sb, unclosedMarkers)
                else -> 0
            }
            if (consumed > 0) {
                i += consumed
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
            out.append(inner)
        }
        return (close + tickCount) - start
    }

    private fun tryRenderLink(
        text: String,
        start: Int,
        htmlMode: Boolean,
        out: StringBuilder,
        unclosedMarkers: MutableSet<String>,
    ): Int {
        if ("](" in unclosedMarkers || ")" in unclosedMarkers) return 0
        val labelEnd = text.indexOf(']', startIndex = start + 1)
        if (labelEnd < 0) {
            unclosedMarkers.add("](")
            return 0
        }
        if (labelEnd + 1 >= text.length || text[labelEnd + 1] != '(') return 0
        val urlEnd = text.indexOf(')', startIndex = labelEnd + 2)
        if (urlEnd < 0) {
            unclosedMarkers.add(")")
            return 0
        }

        val label = text.substring(start + 1, labelEnd)
        val url = text.substring(labelEnd + 2, urlEnd).trim()
        val isSafeUrl = safeHrefRegex.matches(url) && url.none { it.code < 0x20 || it.code == 0x7F }
        if (htmlMode) {
            if (isSafeUrl) {
                out.append("<a href=\"").append(escapeHtml(url))
                    .append("\" rel=\"noopener noreferrer\">")
                    .append(escapeHtml(label))
                    .append("</a>")
            } else {
                out.append(escapeHtml(label))
            }
        } else {
            out.append(label)
        }
        return (urlEnd + 1) - start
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

    private const val PAGE_WIDTH_PT = 595
    private const val PAGE_HEIGHT_PT = 842
    private const val MARGIN_PT = 40f
    private const val CONTENT_WIDTH_PT = PAGE_WIDTH_PT - MARGIN_PT * 2f
    private const val FOOTER_RESERVE_PT = 28f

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
     * Renders [note] to a paginated A4 (595×842 pt) PDF written to [outputStream].
     * Always closes the underlying [PdfDocument] in a `finally` block.
     */
    fun writeNotePdf(note: NoteItem, outputStream: OutputStream): Result<Unit> = runCatching {
        val document = PdfDocument()
        try {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_TITLE
                textSize = TITLE_SIZE_PT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_META
                textSize = META_SIZE_PT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_BODY
                textSize = BODY_SIZE_PT
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val dividerPaint = Paint().apply {
                color = COLOR_DIVIDER
                strokeWidth = 0.75f
            }
            val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_META
                textSize = FOOTER_SIZE_PT
                textAlign = Paint.Align.RIGHT
            }

            var pageNumber = 1
            var page = startNewPage(document, pageNumber)
            var canvas = page.canvas
            var cursorY = MARGIN_PT + TITLE_SIZE_PT
            val maxBodyY = PAGE_HEIGHT_PT - MARGIN_PT - FOOTER_RESERVE_PT

            val titleText = capPdfText(note.title.trim().ifEmpty { "note" }, MAX_PDF_CHARS)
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

            val metaLine = buildMetadataLine(note)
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

                val rawBodyText = NoteExportEngine.exportPlainText(note.copy(title = ""))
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
            document.writeTo(outputStream)
            outputStream.flush()
        } finally {
            document.close()
        }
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
        val tags = note.tags.map(String::trim).filter(String::isNotEmpty)
        if (tags.isNotEmpty()) {
            parts.add(tags.joinToString(separator = "  ") { "#$it" })
        }
        return parts.joinToString(separator = "   •   ")
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val lines = ArrayList<String>()
        val words = text.split(' ')
        var current = StringBuilder()

        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current.setLength(0)
                current.append(candidate)
                continue
            }
            if (current.isNotEmpty()) {
                lines.add(current.toString())
                current.setLength(0)
            }
            if (paint.measureText(word) <= maxWidth) {
                current.append(word)
            } else {
                splitLongWord(word, paint, maxWidth, lines, current)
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
        val budget = (maxChars - suffix.length).coerceAtLeast(0)
        var end = budget
        if (end > 0 && end < text.length && Character.isHighSurrogate(text[end - 1])) {
            end -= 1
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
        var start = 0
        val length = word.length
        while (start < length) {
            val measured = paint.breakText(word, start, length, true, maxWidth, null)
            var step = maxOf(1, measured)
            if (start + step < length &&
                Character.isHighSurrogate(word[start + step - 1]) &&
                Character.isLowSurrogate(word[start + step])
            ) {
                step = if (step > 1) step - 1 else minOf(2, length - start)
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
}
