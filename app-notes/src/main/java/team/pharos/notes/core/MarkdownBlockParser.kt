package team.pharos.notes.core

import java.util.Locale

enum class CalloutKind { NOTE, TIP, WARN }

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String, val lineIndex: Int) : MarkdownBlock
    data class Paragraph(val text: String, val lineIndex: Int) : MarkdownBlock
    data class ChecklistItem(val indentLevel: Int, val checked: Boolean, val text: String, val lineIndex: Int) : MarkdownBlock
    data class BulletItem(val indentLevel: Int, val text: String, val lineIndex: Int) : MarkdownBlock
    data class NumberedItem(val indentLevel: Int, val number: Int, val text: String, val lineIndex: Int) : MarkdownBlock
    data class Quote(val text: String, val lineIndex: Int) : MarkdownBlock
    data class Callout(val kind: CalloutKind, val title: String, val body: String, val lineIndex: Int) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String, val lineIndex: Int) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>, val lineIndex: Int) : MarkdownBlock
    data class Divider(val lineIndex: Int) : MarkdownBlock
}

object MarkdownBlockParser {
    private const val SPACES_PER_INDENT = 2
    private const val TAB_SPACE_EQUIVALENT = 2

    private val fenceOpenRegex = Regex("""^[ \t]{0,3}(`{3,}|~{3,})(.*)$""")
    private val headingRegex = Regex("""^[ \t]{0,3}(#{1,3})[ \t]+(.*)$""")
    private val dividerRegex = Regex("""^[ \t]{0,3}(?:(?:-[ \t]*){3,}|(?:\*[ \t]*){3,}|(?:_[ \t]*){3,})$""")
    private val calloutHeaderRegex = Regex("""^[ \t]{0,3}>[ \t]?\[!([A-Za-z]+)](?:[ \t]+(.*))?$""")
    private val quoteLineRegex = Regex("""^[ \t]{0,3}>[ \t]?(.*)$""")
    private val checklistRegex = Regex("""^([ \t]*)[-*+][ \t]+\[([ xX])](?:[ \t]+(.*)|[ \t]*)$""")
    private val checklistToggleRegex = Regex("""^([ \t]*[-*+][ \t]+\[)([ xX])(](?:[ \t]+.*|[ \t]*))$""")
    private val bulletRegex = Regex("""^([ \t]*)[-*+][ \t]+(.*)$""")
    private val numberedRegex = Regex("""^([ \t]*)(\d+)[.)][ \t]+(.*)$""")
    private val tableSeparatorCellRegex = Regex("""^:?-+:?$""")
    private val whitespaceRegex = Regex("""\s+""")

    private data class LineSegment(val content: String, val ending: String)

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

        val headers = splitTableRow(headerLine)
        val separatorCells = splitTableRow(separatorLine)
        if (headers.isEmpty() || separatorCells.size != headers.size) return null
        if (!separatorCells.all { tableSeparatorCellRegex.matches(it) }) return null

        val rows = ArrayList<List<String>>()
        var index = startIndex + 2
        while (index < lines.size) {
            val rowLine = lines[index]
            if (rowLine.isBlank() || !rowLine.contains('|')) break
            rows.add(normalizeRowCells(splitTableRow(rowLine), headers.size))
            index += 1
        }

        return MarkdownBlock.Table(
            headers = headers,
            rows = rows.toList(),
            lineIndex = startIndex
        ) to index
    }

    private fun splitTableRow(line: String): List<String> {
        val trimmed = line.trim()
        val start = if (trimmed.startsWith('|')) 1 else 0
        val end = if (trimmed.endsWith('|') && !isEscaped(trimmed, trimmed.lastIndex)) {
            trimmed.length - 1
        } else {
            trimmed.length
        }
        if (start >= end) return emptyList()

        val cells = ArrayList<String>()
        val current = StringBuilder()
        var i = start
        while (i < end) {
            val ch = trimmed[i]
            if (ch == '\\' && i + 1 < end && trimmed[i + 1] == '|') {
                current.append('|')
                i += 2
                continue
            }
            if (ch == '|') {
                cells.add(current.toString().trim())
                current.setLength(0)
            } else {
                current.append(ch)
            }
            i += 1
        }
        cells.add(current.toString().trim())
        return cells
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var backslashes = 0
        var i = index - 1
        while (i >= 0 && text[i] == '\\') {
            backslashes += 1
            i -= 1
        }
        return backslashes % 2 == 1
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
            val (kind, customTitle) = calloutMatch
            val title = customTitle.ifEmpty { defaultCalloutTitle(kind) }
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
                kind = kind,
                title = title,
                body = bodyLines.joinToString("\n").trim(),
                lineIndex = startIndex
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

    private fun matchCalloutHeader(line: String): Pair<CalloutKind, String>? {
        val match = calloutHeaderRegex.matchEntire(line) ?: return null
        val kind = when (match.groupValues[1].uppercase(Locale.ROOT)) {
            "NOTE" -> CalloutKind.NOTE
            "TIP" -> CalloutKind.TIP
            "WARN", "WARNING" -> CalloutKind.WARN
            else -> return null
        }
        return kind to match.groupValues[2].trim()
    }

    private fun defaultCalloutTitle(kind: CalloutKind): String = when (kind) {
        CalloutKind.NOTE -> "Note"
        CalloutKind.TIP -> "Tip"
        CalloutKind.WARN -> "Warning"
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
