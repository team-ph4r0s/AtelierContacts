package team.pharos.notes.core

import java.util.Locale

enum class CalloutKind { NOTE, TIP, WARN }

sealed interface InlineSpan {
    data class Text(val text: String) : InlineSpan
    data class Bold(val children: List<InlineSpan>) : InlineSpan
    data class Italic(val children: List<InlineSpan>) : InlineSpan
    data class BoldItalic(val children: List<InlineSpan>) : InlineSpan
    data class Strikethrough(val children: List<InlineSpan>) : InlineSpan
    data class InlineCode(val code: String) : InlineSpan
    data class Link(val label: String, val url: String) : InlineSpan
    data class Wikilink(val target: String, val label: String) : InlineSpan
    data class Tag(val tag: String) : InlineSpan
}

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String, val lineIndex: Int) : MarkdownBlock
    data class Paragraph(val text: String, val lineIndex: Int) : MarkdownBlock
    data class ChecklistItem(val indentLevel: Int, val checked: Boolean, val text: String, val lineIndex: Int) : MarkdownBlock
    data class BulletItem(val indentLevel: Int, val text: String, val lineIndex: Int) : MarkdownBlock
    data class NumberedItem(val indentLevel: Int, val number: Int, val text: String, val lineIndex: Int) : MarkdownBlock
    data class Quote(val text: String, val lineIndex: Int) : MarkdownBlock
    data class Callout(
        val kind: CalloutKind,
        val title: String,
        val body: String,
        val lineIndex: Int,
        val tag: String = MarkdownBlockParser.defaultCalloutTag(kind),
    ) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String, val lineIndex: Int) : MarkdownBlock
    data class Table(
        val headers: List<String>,
        val rows: List<List<String>>,
        val lineIndex: Int,
        val alignments: List<TableAlignment> = List(headers.size) { TableAlignment.LEFT },
    ) : MarkdownBlock
    data class Divider(val lineIndex: Int) : MarkdownBlock
}

object MarkdownBlockParser {
    private const val SPACES_PER_INDENT = 2
    private const val TAB_SPACE_EQUIVALENT = 2
    private const val MAX_INLINE_DEPTH = 8
    private const val MAX_URL_LENGTH = 2048
    private const val MAX_WIKILINK_LENGTH = 256
    private const val MIN_PORT = 1
    private const val MAX_PORT = 65535

    private val fenceOpenRegex = Regex("""^[ \t]{0,3}(`{3,}|~{3,})(.*)$""")
    private val headingRegex = Regex("""^[ \t]{0,3}(#{1,6})[ \t]+(.*)$""")
    private val dividerRegex = Regex("""^[ \t]{0,3}(?:(?:-[ \t]*){3,}|(?:\*[ \t]*){3,}|(?:_[ \t]*){3,})$""")
    private val calloutHeaderRegex = Regex("""^[ \t]{0,3}>[ \t]?\[!([A-Za-z]+)](?:[ \t]+(.*))?$""")
    private val quoteLineRegex = Regex("""^[ \t]{0,3}>[ \t]?(.*)$""")
    private val checklistRegex = Regex("""^([ \t]*)[-*+][ \t]+\[([ xX])](?:[ \t]+(.*)|[ \t]*)$""")
    private val checklistToggleRegex = Regex("""^([ \t]*[-*+][ \t]+\[)([ xX])(](?:[ \t]+.*|[ \t]*))$""")
    private val bulletRegex = Regex("""^([ \t]*)[-*+][ \t]+(.*)$""")
    private val numberedRegex = Regex("""^([ \t]*)(\d+)[.)][ \t]+(.*)$""")
    private val whitespaceRegex = Regex("""\s+""")
    private val inlineHexColorRegex = Regex("""^(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$""")
    private val digitsOnlyRegex = Regex("""^\d+$""")
    private val forbiddenWikilinkSchemes = listOf(
        "javascript:",
        "data:",
        "file:",
        "content:",
        "vbscript:",
        "intent:",
        "about:",
        "blob:",
    )

    private data class LineSegment(val content: String, val ending: String)
    private data class CalloutHeaderMatch(val kind: CalloutKind, val tag: String, val customTitle: String)

    fun parseBlocks(markdown: String): List<MarkdownBlock> {
        if (markdown.isEmpty()) return emptyList()
        val lines = splitLines(markdown)
        val blocks = ArrayList<MarkdownBlock>()
        var index = 0

        while (index < lines.size) {
            val line = lines[index]
            if (line.isBlank()) {
                index += 1
                continue
            }

            val fence = matchFenceOpen(line)
            if (fence != null) {
                val (block, nextIndex) = parseCodeBlock(lines, index, fence.marker, fence.language)
                blocks.add(block)
                index = nextIndex
                continue
            }

            val heading = parseHeading(line, index)
            if (heading != null) {
                blocks.add(heading)
                index += 1
                continue
            }

            if (dividerRegex.matches(line)) {
                blocks.add(MarkdownBlock.Divider(lineIndex = index))
                index += 1
                continue
            }

            val tableResult = parseTable(lines, index)
            if (tableResult != null) {
                blocks.add(tableResult.first)
                index = tableResult.second
                continue
            }

            val quoteResult = parseCalloutOrQuote(lines, index)
            if (quoteResult != null) {
                blocks.add(quoteResult.first)
                index = quoteResult.second
                continue
            }

            val checklist = parseChecklistItem(line, index)
            if (checklist != null) {
                blocks.add(checklist)
                index += 1
                continue
            }

            val bullet = parseBulletItem(line, index)
            if (bullet != null) {
                blocks.add(bullet)
                index += 1
                continue
            }

            val numbered = parseNumberedItem(line, index)
            if (numbered != null) {
                blocks.add(numbered)
                index += 1
                continue
            }

            val (paragraph, nextIndex) = parseParagraph(lines, index)
            blocks.add(paragraph)
            index = nextIndex
        }

        return blocks.toList()
    }

    fun toggleChecklistAtLine(markdown: String, lineIndex: Int): String {
        if (markdown.isEmpty() || lineIndex < 0) return markdown
        val segments = splitLineSegments(markdown)
        if (lineIndex >= segments.size) return markdown
        if (isLineInsideCodeFence(segments, lineIndex)) return markdown

        val target = segments[lineIndex]
        val match = checklistToggleRegex.matchEntire(target.content) ?: return markdown
        val nextMark = if (match.groupValues[2] == " ") "x" else " "
        val updatedContent = match.groupValues[1] + nextMark + match.groupValues[3]

        val out = StringBuilder(markdown.length)
        for (i in segments.indices) {
            val segment = segments[i]
            out.append(if (i == lineIndex) updatedContent else segment.content)
            out.append(segment.ending)
        }
        return out.toString()
    }

    fun insertAroundSelection(
        text: String,
        selStart: Int,
        selEnd: Int,
        prefix: String,
        suffix: String
    ): Pair<String, IntRange> {
        val rawStart = selStart.coerceIn(0, text.length)
        val rawEnd = selEnd.coerceIn(0, text.length)
        val start = minOf(rawStart, rawEnd)
        val end = maxOf(rawStart, rawEnd)

        val before = text.substring(0, start)
        val selected = text.substring(start, end)
        val after = text.substring(end)
        val updated = before + prefix + selected + suffix + after

        val newStart = start + prefix.length
        val newEnd = newStart + selected.length
        return updated to (newStart..newEnd)
    }

    fun prefixCurrentLine(text: String, cursor: Int, prefix: String): Pair<String, Int> {
        val safeCursor = cursor.coerceIn(0, text.length)
        if (prefix.isEmpty()) return text to safeCursor

        val lineStart = if (safeCursor == 0) {
            0
        } else {
            text.lastIndexOf('\n', startIndex = safeCursor - 1) + 1
        }
        val lineEnd = text.indexOf('\n', startIndex = safeCursor).let { idx ->
            if (idx < 0) text.length else idx
        }
        val lineText = text.substring(lineStart, lineEnd).removeSuffix("\r")

        return if (lineText.startsWith(prefix)) {
            val updated = text.removeRange(lineStart, lineStart + prefix.length)
            val newCursor = (safeCursor - prefix.length).coerceAtLeast(lineStart)
            updated to newCursor
        } else {
            val updated = text.substring(0, lineStart) + prefix + text.substring(lineStart)
            val newCursor = safeCursor + prefix.length
            updated to newCursor
        }
    }

    fun defaultCalloutTag(kind: CalloutKind): String = when (kind) {
        CalloutKind.NOTE -> "NOTE"
        CalloutKind.TIP -> "TIP"
        CalloutKind.WARN -> "WARNING"
    }

    fun localizedCalloutTitle(
        kind: CalloutKind,
        tag: String = defaultCalloutTag(kind),
        locale: Locale = Locale.getDefault(),
    ): String {
        val isRu = locale.language.equals("ru", ignoreCase = true)
        return when (tag.uppercase(Locale.ROOT)) {
            "NOTE" -> if (isRu) "Заметка" else "Note"
            "TIP" -> if (isRu) "Совет" else "Tip"
            "IMPORTANT" -> if (isRu) "Важно" else "Important"
            "WARN", "WARNING" -> if (isRu) "Внимание" else "Warning"
            "CAUTION" -> if (isRu) "Осторожно" else "Caution"
            else -> when (kind) {
                CalloutKind.NOTE -> if (isRu) "Заметка" else "Note"
                CalloutKind.TIP -> if (isRu) "Совет" else "Tip"
                CalloutKind.WARN -> if (isRu) "Внимание" else "Warning"
            }
        }
    }

    fun parseInlineSpans(raw: String): List<InlineSpan> {
        if (raw.isEmpty()) return emptyList()
        return mergeAdjacentText(parseInlineRange(raw, depth = 0))
    }

    fun isSafeLinkUrl(rawUrl: String): Boolean = sanitizeLinkUrl(rawUrl) != null

    fun sanitizeLinkUrl(rawUrl: String): String? {
        if (rawUrl.isEmpty() || rawUrl.length > MAX_URL_LENGTH) return null
        if (rawUrl.any { isUnsafeUrlChar(it) }) return null
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it == '\\' }) return null

        val lower = trimmed.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("https://") -> trimmed.takeIf { hasValidHttpAuthority(trimmed, "https://".length) }
            lower.startsWith("http://") -> trimmed.takeIf { hasValidHttpAuthority(trimmed, "http://".length) }
            lower.startsWith("mailto:") -> trimmed.takeIf { hasValidMailtoAddress(trimmed.substring("mailto:".length)) }
            else -> null
        }
    }

    fun sanitizeWikilinkTarget(rawTarget: String): String? {
        if (rawTarget.isEmpty() || rawTarget.any { isUnsafeUrlChar(it) }) return null
        val trimmed = rawTarget.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_WIKILINK_LENGTH) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (forbiddenWikilinkSchemes.any { lower.startsWith(it) }) return null
        return trimmed
    }

    private fun isUnsafeUrlChar(ch: Char): Boolean {
        val code = ch.code
        return code < 0x20 ||
            code == 0x7F ||
            Character.isISOControl(ch) ||
            ch in '\u200B'..'\u200F' ||
            ch in '\u202A'..'\u202E' ||
            ch in '\u2066'..'\u2069' ||
            ch == '\uFEFF'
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

    private fun parseInlineRange(raw: String, depth: Int): List<InlineSpan> {
        if (depth >= MAX_INLINE_DEPTH) return listOf(InlineSpan.Text(raw))
        val spans = ArrayList<InlineSpan>()
        val textBuf = StringBuilder()

        fun flushText() {
            if (textBuf.isNotEmpty()) {
                spans.add(InlineSpan.Text(textBuf.toString()))
                textBuf.setLength(0)
            }
        }

        var i = 0
        val len = raw.length
        while (i < len) {
            val ch = raw[i]

            if (ch == '\\' && i + 1 < len) {
                textBuf.append(raw[i + 1])
                i += 2
                continue
            }

            if (ch == '`') {
                val tickLen = countCharRun(raw, i, '`')
                val closeIdx = findClosingBacktickRun(raw, i + tickLen, tickLen)
                if (closeIdx >= 0) {
                    flushText()
                    spans.add(InlineSpan.InlineCode(raw.substring(i + tickLen, closeIdx)))
                    i = closeIdx + tickLen
                    continue
                }
                textBuf.append(raw, i, i + tickLen)
                i += tickLen
                continue
            }

            if (ch == '[' && i + 1 < len && raw[i + 1] == '[') {
                val wikilink = matchWikilink(raw, i)
                if (wikilink != null) {
                    flushText()
                    spans.add(wikilink.first)
                    i = wikilink.second
                    continue
                }
            }

            if (ch == '[') {
                val link = matchMarkdownLink(raw, i)
                if (link != null) {
                    flushText()
                    spans.add(link.first)
                    i = link.second
                    continue
                }
            }

            if (ch == '*') {
                val starEmphasis = matchAsteriskEmphasis(raw, i, depth)
                if (starEmphasis != null) {
                    flushText()
                    spans.add(starEmphasis.first)
                    i = starEmphasis.second
                    continue
                }
            }

            if (ch == '_') {
                val underscoreEmphasis = matchUnderscoreEmphasis(raw, i, depth)
                if (underscoreEmphasis != null) {
                    flushText()
                    spans.add(underscoreEmphasis.first)
                    i = underscoreEmphasis.second
                    continue
                }
            }

            if (ch == '~' && i + 1 < len && raw[i + 1] == '~') {
                val closeIdx = raw.indexOf("~~", startIndex = i + 2)
                if (closeIdx > i + 2 && !raw[i + 2].isWhitespace() && !raw[closeIdx - 1].isWhitespace()) {
                    flushText()
                    val inner = raw.substring(i + 2, closeIdx)
                    spans.add(InlineSpan.Strikethrough(parseInlineRange(inner, depth + 1)))
                    i = closeIdx + 2
                    continue
                }
            }

            if (ch == '#' && (i == 0 || isInlineTagBoundary(raw[i - 1]))) {
                val tagEnd = scanInlineTagEnd(raw, i + 1)
                if (tagEnd > i + 1) {
                    val candidate = raw.substring(i + 1, tagEnd).trimEnd('/', '-')
                    if (candidate.isNotEmpty() && !inlineHexColorRegex.matches(candidate)) {
                        flushText()
                        spans.add(InlineSpan.Tag(candidate))
                        i = i + 1 + candidate.length
                        continue
                    }
                }
            }

            textBuf.append(ch)
            i += 1
        }
        flushText()
        return spans
    }

    private fun matchWikilink(raw: String, start: Int): Pair<InlineSpan, Int>? {
        val closeIdx = raw.indexOf("]]", startIndex = start + 2)
        if (closeIdx <= start + 2) return null
        val inner = raw.substring(start + 2, closeIdx)
        if (inner.contains('\n') || inner.contains('\r')) return null

        val pipeIdx = inner.indexOf('|')
        val rawTarget = if (pipeIdx >= 0) inner.substring(0, pipeIdx) else inner
        val rawAlias = if (pipeIdx >= 0) inner.substring(pipeIdx + 1).trim() else ""
        val target = sanitizeWikilinkTarget(rawTarget)
            ?: return InlineSpan.Text(rawAlias.ifEmpty { rawTarget.trim() }) to (closeIdx + 2)
        val label = rawAlias.ifEmpty { target }
        return InlineSpan.Wikilink(target = target, label = label) to (closeIdx + 2)
    }

    private fun matchMarkdownLink(raw: String, start: Int): Pair<InlineSpan, Int>? {
        var idx = start + 1
        var bracketDepth = 1
        while (idx < raw.length && bracketDepth > 0) {
            val ch = raw[idx]
            if (ch == '\\' && idx + 1 < raw.length) {
                idx += 2
                continue
            }
            if (ch == '\n' || ch == '\r') return null
            if (ch == '[') bracketDepth += 1
            else if (ch == ']') bracketDepth -= 1
            idx += 1
        }
        if (bracketDepth != 0) return null
        val labelEnd = idx - 1
        if (labelEnd <= start + 1) return null
        if (idx >= raw.length || raw[idx] != '(') return null

        val urlStart = idx + 1
        var urlIdx = urlStart
        var parenDepth = 1
        while (urlIdx < raw.length && parenDepth > 0) {
            val ch = raw[urlIdx]
            if (ch == '\\' && urlIdx + 1 < raw.length) {
                urlIdx += 2
                continue
            }
            if (ch == '(') parenDepth += 1
            else if (ch == ')') parenDepth -= 1
            urlIdx += 1
        }
        if (parenDepth != 0) return null
        val urlEnd = urlIdx - 1
        val label = raw.substring(start + 1, labelEnd)
        val rawUrl = raw.substring(urlStart, urlEnd)
        val safeUrl = sanitizeLinkUrl(rawUrl)
        val span = if (safeUrl != null) {
            InlineSpan.Link(label = label, url = safeUrl)
        } else {
            InlineSpan.Text(label)
        }
        return span to urlIdx
    }

    private fun matchAsteriskEmphasis(raw: String, start: Int, depth: Int): Pair<InlineSpan, Int>? {
        val runLen = countCharRun(raw, start, '*')
        if (runLen >= 3) {
            val closeIdx = findClosingAsteriskDelim(raw, start + 3, 3)
            if (closeIdx > start + 3) {
                val inner = raw.substring(start + 3, closeIdx)
                return InlineSpan.BoldItalic(parseInlineRange(inner, depth + 1)) to (closeIdx + 3)
            }
        }
        if (runLen >= 2) {
            val closeIdx = findClosingAsteriskDelim(raw, start + 2, 2)
            if (closeIdx > start + 2) {
                val inner = raw.substring(start + 2, closeIdx)
                return InlineSpan.Bold(parseInlineRange(inner, depth + 1)) to (closeIdx + 2)
            }
        }
        val closeIdx = findClosingAsteriskDelim(raw, start + 1, 1)
        if (closeIdx > start + 1) {
            val inner = raw.substring(start + 1, closeIdx)
            return InlineSpan.Italic(parseInlineRange(inner, depth + 1)) to (closeIdx + 1)
        }
        return null
    }

    private fun matchUnderscoreEmphasis(raw: String, start: Int, depth: Int): Pair<InlineSpan, Int>? {
        if (!isUnderscoreLeftBoundary(raw, start)) return null
        val runLen = countCharRun(raw, start, '_')
        if (runLen >= 3) {
            val closeIdx = findClosingUnderscoreDelim(raw, start + 3, 3)
            if (closeIdx > start + 3) {
                val inner = raw.substring(start + 3, closeIdx)
                return InlineSpan.BoldItalic(parseInlineRange(inner, depth + 1)) to (closeIdx + 3)
            }
        }
        if (runLen >= 2) {
            val closeIdx = findClosingUnderscoreDelim(raw, start + 2, 2)
            if (closeIdx > start + 2) {
                val inner = raw.substring(start + 2, closeIdx)
                return InlineSpan.Bold(parseInlineRange(inner, depth + 1)) to (closeIdx + 2)
            }
        }
        val closeIdx = findClosingUnderscoreDelim(raw, start + 1, 1)
        if (closeIdx > start + 1) {
            val inner = raw.substring(start + 1, closeIdx)
            return InlineSpan.Italic(parseInlineRange(inner, depth + 1)) to (closeIdx + 1)
        }
        return null
    }

    private fun findClosingAsteriskDelim(raw: String, contentStart: Int, delimLen: Int): Int {
        if (contentStart >= raw.length || raw[contentStart].isWhitespace()) return -1
        var i = contentStart
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                i += 2
                continue
            }
            if (ch == '`') {
                val tickLen = countCharRun(raw, i, '`')
                val close = findClosingBacktickRun(raw, i + tickLen, tickLen)
                i = if (close >= 0) close + tickLen else i + tickLen
                continue
            }
            if (ch == '*') {
                val runLen = countCharRun(raw, i, '*')
                if (runLen >= delimLen && !raw[i - 1].isWhitespace()) {
                    if (delimLen == 1 && runLen == 2) {
                        i += runLen
                        continue
                    }
                    // For **foo *bar***, close ** at the trailing two stars so inner *bar* stays intact.
                    return if (runLen > delimLen) i + (runLen - delimLen) else i
                }
                i += runLen
                continue
            }
            i += 1
        }
        return -1
    }

    private fun findClosingUnderscoreDelim(raw: String, contentStart: Int, delimLen: Int): Int {
        if (contentStart >= raw.length || raw[contentStart].isWhitespace() || raw[contentStart] == '_') return -1
        var i = contentStart
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                i += 2
                continue
            }
            if (ch == '`') {
                val tickLen = countCharRun(raw, i, '`')
                val close = findClosingBacktickRun(raw, i + tickLen, tickLen)
                i = if (close >= 0) close + tickLen else i + tickLen
                continue
            }
            if (ch == '_') {
                val runLen = countCharRun(raw, i, '_')
                val closePos = if (runLen > delimLen) i + (runLen - delimLen) else i
                if (runLen >= delimLen &&
                    !raw[closePos - 1].isWhitespace() &&
                    isUnderscoreRightBoundary(raw, closePos + delimLen)
                ) {
                    if (delimLen == 1 && runLen == 2) {
                        i += runLen
                        continue
                    }
                    return closePos
                }
                i += runLen
                continue
            }
            i += 1
        }
        return -1
    }

    private fun isUnderscoreLeftBoundary(raw: String, index: Int): Boolean {
        if (index == 0) return true
        val prev = raw[index - 1]
        return !prev.isLetterOrDigit() && prev != '_'
    }

    private fun isUnderscoreRightBoundary(raw: String, endExclusive: Int): Boolean {
        if (endExclusive >= raw.length) return true
        val next = raw[endExclusive]
        return !next.isLetterOrDigit() && next != '_'
    }

    private fun countCharRun(text: String, start: Int, ch: Char): Int {
        var count = 0
        while (start + count < text.length && text[start + count] == ch) {
            count += 1
        }
        return count
    }

    private fun findClosingBacktickRun(text: String, start: Int, targetLen: Int): Int {
        var i = start
        while (i < text.length) {
            if (text[i] == '`') {
                val runLen = countCharRun(text, i, '`')
                if (runLen == targetLen) return i
                i += runLen
            } else {
                i += 1
            }
        }
        return -1
    }

    private fun isInlineTagBoundary(ch: Char): Boolean =
        ch.isWhitespace() || ch == '(' || ch == '[' || ch == '{' || ch == ',' || ch == ';' || ch == ':'

    private fun scanInlineTagEnd(text: String, start: Int): Int {
        if (start >= text.length || !text[start].isLetter()) return start
        var end = start + 1
        while (end < text.length) {
            val c = text[end]
            if (c.isLetterOrDigit() || c == '_' || c == '/' || c == '-') {
                end += 1
            } else {
                break
            }
        }
        return end
    }

    private fun mergeAdjacentText(spans: List<InlineSpan>): List<InlineSpan> {
        if (spans.size <= 1) return spans
        val merged = ArrayList<InlineSpan>(spans.size)
        for (span in spans) {
            val last = merged.lastOrNull()
            if (span is InlineSpan.Text && last is InlineSpan.Text) {
                merged[merged.lastIndex] = InlineSpan.Text(last.text + span.text)
            } else {
                merged.add(span)
            }
        }
        return merged
    }

    private data class FenceSpec(val marker: String, val language: String)

    private fun matchFenceOpen(line: String): FenceSpec? {
        val match = fenceOpenRegex.matchEntire(line) ?: return null
        val marker = match.groupValues[1]
        val info = match.groupValues[2].trim()
        if (marker[0] == '`' && info.contains('`')) return null
        val language = info.split(whitespaceRegex).firstOrNull().orEmpty()
        return FenceSpec(marker = marker, language = language)
    }

    private fun isFenceClose(line: String, openMarker: String): Boolean {
        val trimmed = line.trimStart(' ', '\t')
        val leadingWhitespace = line.length - trimmed.length
        if (leadingWhitespace > 3) return false
        val fenceChar = openMarker[0]
        var count = 0
        while (count < trimmed.length && trimmed[count] == fenceChar) {
            count += 1
        }
        if (count < openMarker.length) return false
        return trimmed.substring(count).all { it == ' ' || it == '\t' }
    }

    private fun parseCodeBlock(
        lines: List<String>,
        startIndex: Int,
        openMarker: String,
        language: String
    ): Pair<MarkdownBlock.CodeBlock, Int> {
        val codeLines = ArrayList<String>()
        var index = startIndex + 1
        while (index < lines.size) {
            if (isFenceClose(lines[index], openMarker)) {
                index += 1
                break
            }
            codeLines.add(lines[index])
            index += 1
        }
        return MarkdownBlock.CodeBlock(
            language = language,
            code = codeLines.joinToString("\n"),
            lineIndex = startIndex
        ) to index
    }

    private fun parseHeading(line: String, lineIndex: Int): MarkdownBlock.Heading? {
        val match = headingRegex.matchEntire(line) ?: return null
        return MarkdownBlock.Heading(
            level = match.groupValues[1].length,
            text = match.groupValues[2].trim(),
            lineIndex = lineIndex
        )
    }

    private fun parseTable(lines: List<String>, startIndex: Int): Pair<MarkdownBlock.Table, Int>? {
        if (startIndex + 1 >= lines.size) return null
        val headerLine = lines[startIndex]
        val separatorLine = lines[startIndex + 1]
        if (!headerLine.contains('|') || !separatorLine.contains('|')) return null

        val headers = MarkdownTableCodec.splitRow(headerLine)
        val separatorCells = MarkdownTableCodec.splitRow(separatorLine)
        if (headers.isEmpty() || separatorCells.size != headers.size) return null
        if (!separatorCells.all { MarkdownTableCodec.isSeparatorCell(it) }) return null

        val alignments = separatorCells.map(MarkdownTableCodec::parseAlignment)
        val rows = ArrayList<List<String>>()
        var index = startIndex + 2
        while (index < lines.size) {
            val rowLine = lines[index]
            if (rowLine.isBlank() || !rowLine.contains('|')) break
            rows.add(normalizeRowCells(MarkdownTableCodec.splitRow(rowLine), headers.size))
            index += 1
        }

        return MarkdownBlock.Table(
            headers = headers,
            rows = rows.toList(),
            lineIndex = startIndex,
            alignments = alignments,
        ) to index
    }

    private fun normalizeRowCells(cells: List<String>, targetSize: Int): List<String> {
        if (cells.size == targetSize) return cells
        if (cells.size > targetSize) return cells.take(targetSize)
        val padded = ArrayList<String>(targetSize)
        padded.addAll(cells)
        while (padded.size < targetSize) {
            padded.add("")
        }
        return padded
    }

    private fun parseCalloutOrQuote(lines: List<String>, startIndex: Int): Pair<MarkdownBlock, Int>? {
        val firstLine = lines[startIndex]
        val calloutMatch = matchCalloutHeader(firstLine)
        if (calloutMatch != null) {
            val title = calloutMatch.customTitle.ifEmpty {
                localizedCalloutTitle(calloutMatch.kind, calloutMatch.tag, Locale.ROOT)
            }
            val bodyLines = ArrayList<String>()
            var index = startIndex + 1
            while (index < lines.size) {
                val nextLine = lines[index]
                val quoteMatch = quoteLineRegex.matchEntire(nextLine) ?: break
                if (matchCalloutHeader(nextLine) != null) break
                bodyLines.add(quoteMatch.groupValues[1])
                index += 1
            }
            return MarkdownBlock.Callout(
                kind = calloutMatch.kind,
                title = title,
                body = bodyLines.joinToString("\n").trim(),
                lineIndex = startIndex,
                tag = calloutMatch.tag,
            ) to index
        }

        val firstQuoteMatch = quoteLineRegex.matchEntire(firstLine) ?: return null
        val quoteLines = ArrayList<String>()
        quoteLines.add(firstQuoteMatch.groupValues[1])
        var index = startIndex + 1
        while (index < lines.size) {
            val nextLine = lines[index]
            val quoteMatch = quoteLineRegex.matchEntire(nextLine) ?: break
            if (matchCalloutHeader(nextLine) != null) break
            quoteLines.add(quoteMatch.groupValues[1])
            index += 1
        }
        return MarkdownBlock.Quote(
            text = quoteLines.joinToString("\n").trimEnd(),
            lineIndex = startIndex
        ) to index
    }

    private fun matchCalloutHeader(line: String): CalloutHeaderMatch? {
        val match = calloutHeaderRegex.matchEntire(line) ?: return null
        val (kind, tag) = when (match.groupValues[1].uppercase(Locale.ROOT)) {
            "NOTE" -> CalloutKind.NOTE to "NOTE"
            "TIP" -> CalloutKind.TIP to "TIP"
            "IMPORTANT" -> CalloutKind.NOTE to "IMPORTANT"
            "WARN", "WARNING" -> CalloutKind.WARN to "WARNING"
            "CAUTION" -> CalloutKind.WARN to "CAUTION"
            else -> return null
        }
        return CalloutHeaderMatch(
            kind = kind,
            tag = tag,
            customTitle = match.groupValues[2].trim(),
        )
    }

    private fun parseChecklistItem(line: String, lineIndex: Int): MarkdownBlock.ChecklistItem? {
        val match = checklistRegex.matchEntire(line) ?: return null
        return MarkdownBlock.ChecklistItem(
            indentLevel = computeIndentLevel(match.groupValues[1]),
            checked = match.groupValues[2].equals("x", ignoreCase = true),
            text = match.groupValues[3],
            lineIndex = lineIndex
        )
    }

    private fun parseBulletItem(line: String, lineIndex: Int): MarkdownBlock.BulletItem? {
        val match = bulletRegex.matchEntire(line) ?: return null
        return MarkdownBlock.BulletItem(
            indentLevel = computeIndentLevel(match.groupValues[1]),
            text = match.groupValues[2],
            lineIndex = lineIndex
        )
    }

    private fun parseNumberedItem(line: String, lineIndex: Int): MarkdownBlock.NumberedItem? {
        val match = numberedRegex.matchEntire(line) ?: return null
        val number = match.groupValues[2].toIntOrNull() ?: return null
        return MarkdownBlock.NumberedItem(
            indentLevel = computeIndentLevel(match.groupValues[1]),
            number = number,
            text = match.groupValues[3],
            lineIndex = lineIndex
        )
    }

    private fun parseParagraph(lines: List<String>, startIndex: Int): Pair<MarkdownBlock.Paragraph, Int> {
        val paragraphLines = ArrayList<String>()
        paragraphLines.add(lines[startIndex])
        var index = startIndex + 1
        while (index < lines.size) {
            val nextLine = lines[index]
            if (nextLine.isBlank() || startsOtherBlock(lines, index)) break
            paragraphLines.add(nextLine)
            index += 1
        }
        return MarkdownBlock.Paragraph(
            text = paragraphLines.joinToString("\n"),
            lineIndex = startIndex
        ) to index
    }

    private fun startsOtherBlock(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        return matchFenceOpen(line) != null ||
            headingRegex.matches(line) ||
            dividerRegex.matches(line) ||
            parseTable(lines, index) != null ||
            quoteLineRegex.matches(line) ||
            checklistRegex.matches(line) ||
            bulletRegex.matches(line) ||
            numberedRegex.matches(line)
    }

    private fun computeIndentLevel(leadingWhitespace: String): Int {
        var columns = 0
        for (ch in leadingWhitespace) {
            columns += if (ch == '\t') TAB_SPACE_EQUIVALENT else 1
        }
        return columns / SPACES_PER_INDENT
    }

    private fun isLineInsideCodeFence(segments: List<LineSegment>, targetLineIndex: Int): Boolean {
        var activeFence: String? = null
        for (i in 0 until targetLineIndex) {
            val content = segments[i].content
            val open = activeFence
            if (open == null) {
                activeFence = matchFenceOpen(content)?.marker
            } else if (isFenceClose(content, open)) {
                activeFence = null
            }
        }
        return activeFence != null
    }

    private fun splitLines(markdown: String): List<String> {
        val lines = ArrayList<String>()
        var lineStart = 0
        var i = 0
        while (i < markdown.length) {
            when (markdown[i]) {
                '\r' -> {
                    lines.add(markdown.substring(lineStart, i))
                    if (i + 1 < markdown.length && markdown[i + 1] == '\n') {
                        i += 1
                    }
                    lineStart = i + 1
                }
                '\n' -> {
                    lines.add(markdown.substring(lineStart, i))
                    lineStart = i + 1
                }
            }
            i += 1
        }
        lines.add(markdown.substring(lineStart))
        return lines
    }

    private fun splitLineSegments(markdown: String): List<LineSegment> {
        val segments = ArrayList<LineSegment>()
        var lineStart = 0
        var i = 0
        while (i < markdown.length) {
            when (markdown[i]) {
                '\r' -> {
                    val isCrlf = i + 1 < markdown.length && markdown[i + 1] == '\n'
                    val ending = if (isCrlf) "\r\n" else "\r"
                    segments.add(LineSegment(markdown.substring(lineStart, i), ending))
                    if (isCrlf) i += 1
                    lineStart = i + 1
                }
                '\n' -> {
                    segments.add(LineSegment(markdown.substring(lineStart, i), "\n"))
                    lineStart = i + 1
                }
            }
            i += 1
        }
        segments.add(LineSegment(markdown.substring(lineStart), ""))
        return segments
    }
}
