package team.pharos.notes.core

import java.util.Locale
import kotlin.math.ceil

data class ParsedWikilink(
    val targetTitle: String,
    val alias: String?,
    val startIndex: Int,
    val endIndex: Int
)

data class ChecklistStats(val checked: Int, val total: Int) {
    val isComplete: Boolean get() = total > 0 && checked == total
}

object WikilinkParser {
    private const val WORDS_PER_MINUTE = 200.0
    private const val EXCERPT_MAX_CHARS = 100

    private val wikilinkRegex = Regex("""\[\[([^\]\r\n]+)]]""")
    private val tagRegex = Regex("""#([\p{L}][\p{L}\p{N}_/-]*)""")
    private val mentionRegex = Regex("""@([\p{L}][\p{L}\p{N}_-]*)""")
    private val checklistLineRegex = Regex("""^\s*[-*+]\s+\[([ xX])]\s+""")
    private val fenceLineRegex = Regex("""^[ \t]{0,3}(`{3,}|~{3,}).*$""")
    private val markdownLinkRegex = Regex("""\[([^\]]*)]\([^)]*\)""")
    private val urlRegex = Regex("""(?:https?|ftp)://\S+|www\.\S+""", RegexOption.IGNORE_CASE)
    private val wordTokenRegex = Regex("""[\p{L}\p{N}]+(?:['’-][\p{L}\p{N}]+)*""")
    private val hexColorRegex = Regex("""^(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$""")

    fun extractWikilinks(markdown: String): List<ParsedWikilink> {
        if (markdown.isEmpty()) return emptyList()
        val masked = maskCodeRegions(markdown, includeInline = true)
        val results = ArrayList<ParsedWikilink>()
        for (match in wikilinkRegex.findAll(masked)) {
            val rawInner = match.groupValues[1]
            val pipeIndex = rawInner.indexOf('|')
            val targetTitle = if (pipeIndex >= 0) {
                rawInner.substring(0, pipeIndex).trim()
            } else {
                rawInner.trim()
            }
            if (targetTitle.isEmpty()) continue
            val alias = if (pipeIndex >= 0) {
                rawInner.substring(pipeIndex + 1).trim().takeIf { it.isNotEmpty() }
            } else {
                null
            }
            results.add(
                ParsedWikilink(
                    targetTitle = targetTitle,
                    alias = alias,
                    startIndex = match.range.first,
                    endIndex = match.range.last + 1
                )
            )
        }
        return results
    }

    fun extractTags(markdown: String): List<String> {
        if (markdown.isEmpty()) return emptyList()
        val masked = maskUrls(maskCodeRegions(markdown, includeInline = true))
        val seen = LinkedHashSet<String>()
        for (match in tagRegex.findAll(masked)) {
            val hashIndex = match.range.first
            if (hashIndex > 0 && !isValidTagPrefix(masked[hashIndex - 1])) continue
            val rawTag = match.groupValues[1].trimEnd('/', '-')
            if (rawTag.isEmpty()) continue
            if (hexColorRegex.matches(rawTag)) continue
            seen.add(rawTag.lowercase(Locale.ROOT))
        }
        return seen.toList()
    }

    fun extractMentions(markdown: String): List<String> {
        if (markdown.isEmpty()) return emptyList()
        val masked = maskUrls(maskCodeRegions(markdown, includeInline = true))
        val seenKeys = HashSet<String>()
        val results = ArrayList<String>()
        for (match in mentionRegex.findAll(masked)) {
            val atIndex = match.range.first
            if (atIndex > 0 && !isValidMentionPrefix(masked[atIndex - 1])) continue
            val mention = match.groupValues[1].trimEnd('-')
            if (mention.isEmpty()) continue
            if (seenKeys.add(mention.lowercase(Locale.ROOT))) {
                results.add(mention)
            }
        }
        return results
    }

    fun countChecklist(markdown: String): ChecklistStats {
        if (markdown.isEmpty()) return ChecklistStats(checked = 0, total = 0)
        val masked = maskCodeRegions(markdown, includeInline = false)
        var checked = 0
        var total = 0
        for (line in masked.lineSequence()) {
            val match = checklistLineRegex.find(line) ?: continue
            total += 1
            val marker = match.groupValues[1]
            if (marker == "x" || marker == "X") {
                checked += 1
            }
        }
        return ChecklistStats(checked = checked, total = total)
    }

    fun countWords(markdown: String): Int {
        if (markdown.isBlank()) return 0
        val withoutFences = stripFenceMarkerLines(markdown)
        val withoutTicks = withoutFences.replace('`', ' ')
        val withoutLinkUrls = markdownLinkRegex.replace(withoutTicks, "$1")
        val withoutUrls = urlRegex.replace(withoutLinkUrls, " ")
        return wordTokenRegex.findAll(withoutUrls).count()
    }

    fun estimateReadingMinutes(markdown: String): Int {
        val words = countWords(markdown)
        return if (words == 0) 0 else maxOf(1, ceil(words / WORDS_PER_MINUTE).toInt())
    }

    fun buildBacklinks(notes: List<NoteItem>, targetNote: NoteItem): List<NoteBacklink> {
        val targetKey = targetNote.title.trim().lowercase(Locale.ROOT)
        if (targetKey.isEmpty()) return emptyList()
        val backlinks = ArrayList<NoteBacklink>()
        for (note in notes) {
            if (note.isTrashed || note.isLocked || note.hasEncryptedPayload || note.id == targetNote.id) continue
            val match = extractWikilinks(note.contentMarkdown).firstOrNull { link ->
                link.targetTitle.lowercase(Locale.ROOT) == targetKey
            } ?: continue
            backlinks.add(
                NoteBacklink(
                    sourceNoteId = note.id,
                    sourceTitle = note.title,
                    targetTitle = targetNote.title,
                    excerpt = extractExcerpt(note.contentMarkdown, match, EXCERPT_MAX_CHARS)
                )
            )
        }
        return backlinks
    }

    fun buildOutgoingLinks(notes: List<NoteItem>, sourceNote: NoteItem): List<NoteItem> {
        if (sourceNote.isLocked || sourceNote.hasEncryptedPayload) return emptyList()
        val byTitle = indexNotesByTitle(notes.filter { !it.isTrashed })
        val seenIds = HashSet<Long>()
        val results = ArrayList<NoteItem>()
        for (link in extractWikilinks(sourceNote.contentMarkdown)) {
            val target = byTitle[link.targetTitle.lowercase(Locale.ROOT)] ?: continue
            if (target.id == sourceNote.id) continue
            if (seenIds.add(target.id)) {
                results.add(target)
            }
        }
        return results
    }

    fun buildLocalGraph(notes: List<NoteItem>): NoteGraph {
        val eligible = notes.filter { !it.isTrashed && !it.isLocked && !it.hasEncryptedPayload }
        val byTitle = indexNotesByTitle(eligible)
        val edgeSet = LinkedHashSet<NoteGraphEdge>()
        val inDegree = HashMap<Long, Int>()
        val outDegree = HashMap<Long, Int>()

        for (note in eligible) {
            for (link in extractWikilinks(note.contentMarkdown)) {
                val target = byTitle[link.targetTitle.lowercase(Locale.ROOT)] ?: continue
                if (target.id == note.id) continue
                val edge = NoteGraphEdge(fromNoteId = note.id, toNoteId = target.id)
                if (edgeSet.add(edge)) {
                    outDegree[note.id] = (outDegree[note.id] ?: 0) + 1
                    inDegree[target.id] = (inDegree[target.id] ?: 0) + 1
                }
            }
        }

        val nodes = eligible.map { note ->
            NoteGraphNode(
                noteId = note.id,
                title = note.title,
                linkCount = (inDegree[note.id] ?: 0) + (outDegree[note.id] ?: 0)
            )
        }
        return NoteGraph(nodes = nodes, edges = edgeSet.toList())
    }

    private fun indexNotesByTitle(notes: List<NoteItem>): Map<String, NoteItem> {
        val map = LinkedHashMap<String, NoteItem>()
        for (note in notes) {
            val key = note.title.trim().lowercase(Locale.ROOT)
            if (key.isNotEmpty()) {
                map.putIfAbsent(key, note)
            }
        }
        return map
    }

    private fun isValidTagPrefix(ch: Char): Boolean =
        ch.isWhitespace() || ch == '(' || ch == '[' || ch == '{' || ch == ',' || ch == ';' || ch == ':'

    private fun isValidMentionPrefix(ch: Char): Boolean =
        !ch.isLetterOrDigit() && ch != '.' && ch != '_' && ch != '%' && ch != '+' && ch != '-' && ch != '@'

    private fun maskUrls(text: String): String {
        val chars = text.toCharArray()
        for (match in urlRegex.findAll(text)) {
            for (i in match.range) {
                if (chars[i] != '\n' && chars[i] != '\r') {
                    chars[i] = ' '
                }
            }
        }
        return String(chars)
    }

    private fun maskCodeRegions(markdown: String, includeInline: Boolean): String {
        val chars = markdown.toCharArray()
        maskFencedBlocks(chars)
        if (includeInline) {
            maskInlineCodeSpans(chars)
        }
        return String(chars)
    }

    private fun maskFencedBlocks(chars: CharArray) {
        var i = 0
        var activeFenceChar = '\u0000'
        var activeFenceLen = 0
        while (i < chars.size) {
            var lineEnd = i
            while (lineEnd < chars.size && chars[lineEnd] != '\n') lineEnd++
            val contentEnd = if (lineEnd > i && chars[lineEnd - 1] == '\r') lineEnd - 1 else lineEnd
            val fence = parseFenceMarker(chars, i, contentEnd)

            if (activeFenceLen > 0) {
                if (fence != null && fence.first == activeFenceChar && fence.second >= activeFenceLen &&
                    isRestWhitespace(chars, fence.third, contentEnd)
                ) {
                    activeFenceLen = 0
                    activeFenceChar = '\u0000'
                }
                blankRange(chars, i, contentEnd)
            } else if (fence != null) {
                activeFenceChar = fence.first
                activeFenceLen = fence.second
                blankRange(chars, i, contentEnd)
            }

            i = if (lineEnd < chars.size) lineEnd + 1 else chars.size
        }
    }

    private fun parseFenceMarker(chars: CharArray, lineStart: Int, lineEnd: Int): Triple<Char, Int, Int>? {
        var pos = lineStart
        var indent = 0
        while (pos < lineEnd && (chars[pos] == ' ' || chars[pos] == '\t') && indent < 3) {
            pos++
            indent++
        }
        if (pos >= lineEnd) return null
        val marker = chars[pos]
        if (marker != '`' && marker != '~') return null
        var count = 0
        while (pos + count < lineEnd && chars[pos + count] == marker) {
            count++
        }
        if (count < 3) return null
        return Triple(marker, count, pos + count)
    }

    private fun isRestWhitespace(chars: CharArray, start: Int, end: Int): Boolean {
        for (idx in start until end) {
            if (chars[idx] != ' ' && chars[idx] != '\t') return false
        }
        return true
    }

    private fun maskInlineCodeSpans(chars: CharArray) {
        var i = 0
        while (i < chars.size) {
            if (chars[i] != '`') {
                i++
                continue
            }
            val tickLen = countRun(chars, i, '`')
            val closeStart = findClosingBackticks(chars, i + tickLen, tickLen)
            if (closeStart >= 0) {
                blankRange(chars, i, closeStart + tickLen)
                i = closeStart + tickLen
            } else {
                i += tickLen
            }
        }
    }

    private fun findClosingBackticks(chars: CharArray, start: Int, targetLen: Int): Int {
        var i = start
        var sawNewline = false
        while (i < chars.size) {
            val ch = chars[i]
            if (ch == '\n') {
                if (sawNewline) return -1
                sawNewline = true
                i++
                continue
            }
            if (ch != '\r' && !ch.isWhitespace()) {
                sawNewline = false
            }
            if (ch == '`') {
                val runLen = countRun(chars, i, '`')
                if (runLen == targetLen) return i
                i += runLen
            } else {
                i++
            }
        }
        return -1
    }

    private fun countRun(chars: CharArray, start: Int, ch: Char): Int {
        var count = 0
        while (start + count < chars.size && chars[start + count] == ch) count++
        return count
    }

    private fun blankRange(chars: CharArray, start: Int, end: Int) {
        for (idx in start until end) {
            if (chars[idx] != '\n' && chars[idx] != '\r') {
                chars[idx] = ' '
            }
        }
    }

    private fun stripFenceMarkerLines(markdown: String): String =
        markdown.lineSequence()
            .filterNot { fenceLineRegex.matches(it) }
            .joinToString("\n")

    private fun extractExcerpt(markdown: String, link: ParsedWikilink, maxLen: Int): String {
        val lineStart = markdown.lastIndexOf('\n', (link.startIndex - 1).coerceAtLeast(0))
            .let { if (it < 0) 0 else it + 1 }
        val lineEnd = markdown.indexOf('\n', link.endIndex)
            .let { if (it < 0) markdown.length else it }
        val rawLine = markdown.substring(lineStart, lineEnd).trim().replace(Regex("""\s+"""), " ")
        if (rawLine.length <= maxLen) return rawLine

        val rawBefore = markdown.substring(lineStart, link.startIndex.coerceAtLeast(lineStart))
        val approxCenter = rawBefore.trimStart().replace(Regex("""\s+"""), " ").length
        val windowStart = (approxCenter - maxLen / 2).coerceIn(0, (rawLine.length - maxLen).coerceAtLeast(0))
        val windowEnd = (windowStart + maxLen).coerceAtMost(rawLine.length)
        val prefix = if (windowStart > 0) "…" else ""
        val suffix = if (windowEnd < rawLine.length) "…" else ""
        return prefix + rawLine.substring(windowStart, windowEnd).trim() + suffix
    }
}
