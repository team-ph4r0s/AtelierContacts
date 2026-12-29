package team.pharos.notes

import java.io.File
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.NoteItem
import team.pharos.notes.ui.buildHighlightedSnippet
import team.pharos.notes.ui.computeToggledChecklistMarkdown
import team.pharos.notes.ui.findSearchHighlightRanges
import team.pharos.notes.ui.formatAttachmentTypeLabel
import team.pharos.notes.ui.matchesNoteSearch
import team.pharos.notes.ui.nextVoicePlaybackSpeed
import team.pharos.notes.ui.shouldRequireArcaViewer

class NotesVoiceAndSearchWave13Test {

    @Test
    fun findSearchHighlightRanges_handlesCyrillicLatinCaseInsensitiveMultiWordAndBlankQuery() {
        assertTrue(findSearchHighlightRanges("Привет Pharos", "").isEmpty())
        assertTrue(findSearchHighlightRanges("Привет Pharos", "   \t\n ").isEmpty())
        assertTrue(findSearchHighlightRanges("", "pharos").isEmpty())

        val text = "Встреча по проекту Pharos Notes — Обсуждение Архитектуры"
        val ranges = findSearchHighlightRanges(text, "  встреча   PHAROS  архитектуры  ")

        assertEquals(3, ranges.size)
        val matchedSlices = ranges.map { text.substring(it.first, it.last + 1) }
        assertEquals(listOf("Встреча", "Pharos", "Архитектуры"), matchedSlices)
        assertTrue(
            "Highlight ranges must be strictly sorted and non-overlapping",
            ranges.zipWithNext().all { (a, b) -> a.last + 1 < b.first },
        )
    }

    @Test
    fun findSearchHighlightRanges_mergesOverlappingAndAdjacentRangesAndHandlesRegexMetachars() {
        val text = "Заметка notebook заметки abcdef"
        val merged = findSearchHighlightRanges(text, "замет метка note tebo abc def")

        val slices = merged.map { text.substring(it.first, it.last + 1) }
        assertEquals(listOf("Заметка", "notebo", "замет", "abcdef"), slices)

        // Repeated overlapping matches of a single token collapse cleanly into one range.
        assertEquals(listOf(0..3), findSearchHighlightRanges("aaaa", "aa"))

        // Regex metacharacters must be matched literally without throwing PatternSyntaxException.
        val literalText = "Formula [a+b]*(c) = 42"
        val literalRanges = findSearchHighlightRanges(literalText, "[a+b]*(c)")
        assertEquals(1, literalRanges.size)
        assertEquals("[a+b]*(c)", literalText.substring(literalRanges[0].first, literalRanges[0].last + 1))

        // Metacharacters must not act as regex wildcards.
        assertTrue(findSearchHighlightRanges("plain text sample", ".*").isEmpty())
        assertTrue(findSearchHighlightRanges("plain text sample", "[a-z]+").isEmpty())
    }

    @Test
    fun buildHighlightedSnippet_centersMatchPastChar200WithEllipsesAndHandlesBlankOrShortInput() {
        // Short text stays intact with exact highlight ranges.
        val shortResult = buildHighlightedSnippet("Заметка про отпуск", "отпуск", maxChars = 180)
        assertEquals("Заметка про отпуск", shortResult.first)
        assertEquals(listOf(12..17), shortResult.second)

        // Blank query produces zero ranges; long text truncates cleanly with trailing ellipsis.
        val longPlain = List(45) { idx -> "слово$idx" }.joinToString(" ")
        val blankQueryResult = buildHighlightedSnippet(longPlain, "   ", maxChars = 64)
        assertTrue("Blank query must yield zero highlight ranges", blankQueryResult.second.isEmpty())
        assertTrue("Long snippet without query must end with ellipsis", blankQueryResult.first.endsWith("…"))
        assertTrue(
            "Truncated snippet length (${blankQueryResult.first.length}) must not exceed maxChars",
            blankQueryResult.first.length <= 64,
        )

        // Match well past char 200 centers the snippet with both leading and trailing ellipses.
        val prefix = List(36) { idx -> "запись$idx" }.joinToString(" ") // > 250 chars
        val target = "Синхронизация"
        val suffix = List(32) { idx -> "архив$idx" }.joinToString(" ") // > 200 chars
        val longBody = "$prefix $target $suffix"
        val matchStartInRaw = longBody.indexOf(target)
        assertTrue("Precondition: match must start past char 200 (was $matchStartInRaw)", matchStartInRaw > 200)

        val (snippet, ranges) = buildHighlightedSnippet(
            rawSnippet = longBody,
            query = "синхронизация",
            maxChars = 120,
        )

        assertTrue("Centered snippet length (${snippet.length}) must be <= 120", snippet.length <= 120)
        assertTrue("Centered snippet must start with leading ellipsis: $snippet", snippet.startsWith("…"))
        assertTrue("Centered snippet must end with trailing ellipsis: $snippet", snippet.endsWith("…"))
        assertEquals("Expected exactly one remapped highlight range", 1, ranges.size)

        val range = ranges.single()
        assertTrue("Highlight must not cover leading ellipsis", range.first >= 1)
        assertTrue("Highlight must not cover trailing ellipsis", range.last < snippet.length - 1)
        assertEquals(target, snippet.substring(range.first, range.last + 1))

        val charsBeforeMatch = range.first - 1
        val charsAfterMatch = (snippet.length - 2) - range.last
        assertTrue(
            "Centered snippet should preserve surrounding context before ($charsBeforeMatch) and after ($charsAfterMatch) match",
            charsBeforeMatch >= 15 && charsAfterMatch >= 15,
        )
    }

    @Test
    fun matchesNoteSearch_supportsTitleBodyTagsMultiWordAndAndLiteralMetachars() {
        val note = sampleNote(
            title = "Квартальный план Q4",
            contentMarkdown = "Подготовить отчёт по формуле [a+b]*(c) и проверить (test)+ релиз",
            tags = listOf("Работа", "Финансы", "release"),
        )

        // Blank query matches every note.
        assertTrue(matchesNoteSearch(note, ""))
        assertTrue(matchesNoteSearch(note, "   \t  "))

        // Single-field matches across title, body, and tags (with or without leading '#').
        assertTrue(matchesNoteSearch(note, "квартальный"))
        assertTrue(matchesNoteSearch(note, "q4"))
        assertTrue(matchesNoteSearch(note, "ОТЧЁТ"))
        assertTrue(matchesNoteSearch(note, "финансы"))
        assertTrue(matchesNoteSearch(note, "#работа"))
        assertTrue(matchesNoteSearch(note, "#RELEASE"))

        // Multi-word AND semantics across title + body + tags.
        assertTrue(matchesNoteSearch(note, "план отчёт #работа"))
        assertFalse(matchesNoteSearch(note, "план несуществующее"))
        assertFalse(matchesNoteSearch(note, "отчёт #другойтег"))

        // Regex metacharacters handled literally without throwing and without wildcard expansion.
        assertTrue(matchesNoteSearch(note, "[a+b]*(c)"))
        assertTrue(matchesNoteSearch(note, "["))
        assertTrue(matchesNoteSearch(note, "("))
        assertTrue(matchesNoteSearch(note, "*"))
        assertTrue(matchesNoteSearch(note, "+"))
        assertTrue(matchesNoteSearch(note, "(test)+"))
        assertFalse(matchesNoteSearch(note, ".*"))
        assertFalse(matchesNoteSearch(note, ".+"))
        assertFalse(matchesNoteSearch(note, "[z+9]*(x)"))
    }

    @Test
    fun matchesNoteSearch_neverMatchesBodyPlaintextOnLockedOrEncryptedNotes() {
        val lockedNote = sampleNote(
            title = "Личный сейф",
            contentMarkdown = "секретный_маркер_alpha_991 конфиденциальный текст",
            tags = listOf("vault"),
            isLocked = true,
            hasEncryptedPayload = false,
        )
        val encryptedNote = sampleNote(
            title = "Зашифрованный дневник",
            contentMarkdown = "секретный_маркер_beta_882 приватные записи",
            tags = listOf("diary"),
            isLocked = false,
            hasEncryptedPayload = true,
        )
        val lockedAndEncrypted = sampleNote(
            title = "Резервные коды",
            contentMarkdown = "секретный_маркер_gamma_773",
            isLocked = true,
            hasEncryptedPayload = true,
        )

        // Body plaintext must NEVER match when locked or encrypted.
        assertFalse(matchesNoteSearch(lockedNote, "секретный_маркер_alpha_991"))
        assertFalse(matchesNoteSearch(lockedNote, "конфиденциальный"))
        assertFalse(matchesNoteSearch(lockedNote, "сейф секретный_маркер_alpha_991"))
        assertFalse(matchesNoteSearch(encryptedNote, "секретный_маркер_beta_882"))
        assertFalse(matchesNoteSearch(encryptedNote, "приватные"))
        assertFalse(matchesNoteSearch(lockedAndEncrypted, "секретный_маркер_gamma_773"))

        // Non-body metadata (title/tags) and blank query still work cleanly.
        assertTrue(matchesNoteSearch(lockedNote, ""))
        assertTrue(matchesNoteSearch(lockedNote, "сейф"))
        assertTrue(matchesNoteSearch(encryptedNote, "дневник"))
        assertTrue(matchesNoteSearch(lockedAndEncrypted, "коды"))
    }

    @Test
    fun checklistToggleAndArcaAndVoiceHelpers_enforceSafetyAndSpeedTransitions() {
        val editable = sampleNote(
            title = "Список дел",
            contentMarkdown = "- [ ] Купить молоко\n- [x] Позвонить врачу\nОбычная строка",
        )
        assertEquals(
            "- [x] Купить молоко\n- [x] Позвонить врачу\nОбычная строка",
            computeToggledChecklistMarkdown(editable, lineIndex = 0),
        )
        assertEquals(
            "- [ ] Купить молоко\n- [ ] Позвонить врачу\nОбычная строка",
            computeToggledChecklistMarkdown(editable, lineIndex = 1),
        )
        assertNull(computeToggledChecklistMarkdown(editable, lineIndex = -1))
        assertNull(computeToggledChecklistMarkdown(editable, lineIndex = 2))
        assertNull(computeToggledChecklistMarkdown(editable, lineIndex = 99))
        assertNull(computeToggledChecklistMarkdown(editable.copy(isLocked = true), lineIndex = 0))
        assertNull(computeToggledChecklistMarkdown(editable.copy(hasEncryptedPayload = true), lineIndex = 0))
        assertNull(computeToggledChecklistMarkdown(editable.copy(isTrashed = true), lineIndex = 0))

        assertTrue(shouldRequireArcaViewer(AttachmentKind.IMAGE, openFilesOnlyInArca = true))
        assertFalse(shouldRequireArcaViewer(AttachmentKind.IMAGE, openFilesOnlyInArca = false))
        assertFalse(shouldRequireArcaViewer(AttachmentKind.SKETCH, openFilesOnlyInArca = true))
        assertFalse(shouldRequireArcaViewer(AttachmentKind.VOICE, openFilesOnlyInArca = true))

        assertEquals("PNG", formatAttachmentTypeLabel("image/png", isRussian = true))
        assertEquals("JPEG", formatAttachmentTypeLabel("image/jpeg; charset=binary", isRussian = false))
        assertEquals("Изображение", formatAttachmentTypeLabel("application/octet-stream", isRussian = true))
        assertEquals("Image", formatAttachmentTypeLabel("application/octet-stream", isRussian = false))

        assertEquals(1.5f, nextVoicePlaybackSpeed(1.0f), 0.001f)
        assertEquals(2.0f, nextVoicePlaybackSpeed(1.5f), 0.001f)
        assertEquals(1.0f, nextVoicePlaybackSpeed(2.0f), 0.001f)
        assertEquals(1.0f, nextVoicePlaybackSpeed(3.0f), 0.001f)
    }

    @Test
    fun staticGuards_voiceSketchAttachmentAndNotesListEnforceWave13Contracts() {
        // 1. VoiceMemoSheet.kt wraps every VoiceWaveformExtractor.extractWaveform call in Dispatchers.IO.
        val voiceSheetRaw = resolveUiSourceFile("VoiceMemoSheet.kt").readText(StandardCharsets.UTF_8)
        val voiceSheetCode = stripCommentsAndStrings(voiceSheetRaw)
        val extractCallPositions = Regex("""VoiceWaveformExtractor\s*\.\s*extractWaveform\s*\(""")
            .findAll(voiceSheetCode)
            .map { it.range.first }
            .toList()
        assertTrue(
            "VoiceMemoSheet.kt must invoke VoiceWaveformExtractor.extractWaveform",
            extractCallPositions.isNotEmpty(),
        )
        val voiceIoBlocks = findWithContextIoBlockRanges(voiceSheetCode)
        assertTrue("VoiceMemoSheet.kt must contain withContext(Dispatchers.IO) block", voiceIoBlocks.isNotEmpty())
        for (pos in extractCallPositions) {
            assertTrue(
                "Every VoiceWaveformExtractor.extractWaveform call in VoiceMemoSheet.kt must run inside withContext(Dispatchers.IO)",
                voiceIoBlocks.any { pos in it },
            )
        }
        assertTrue(
            "VoiceMemoSheet.kt must release recorder and player on Lifecycle.Event.ON_STOP",
            voiceSheetCode.contains("Lifecycle.Event.ON_STOP") &&
                voiceSheetCode.contains("recorder.release()") &&
                voiceSheetCode.contains("player.release()"),
        )

        // VoiceMemoPlayerCard.kt must not invoke extractWaveform on main thread and must keep >= 48dp scrubber.
        val voiceCardRaw = resolveUiSourceFile("VoiceMemoPlayerCard.kt").readText(StandardCharsets.UTF_8)
        val voiceCardCode = stripCommentsAndStrings(voiceCardRaw)
        assertFalse(
            "VoiceMemoPlayerCard.kt must not call VoiceWaveformExtractor.extractWaveform directly",
            voiceCardCode.contains("extractWaveform("),
        )
        val scrubberBody = extractFunctionBody(voiceCardCode, "InteractiveWaveformScrubber")
        assertTrue("VoiceMemoPlayerCard.kt must define InteractiveWaveformScrubber", scrubberBody.isNotEmpty())
        assertTrue(
            "InteractiveWaveformScrubber must enforce minTouchTarget height and haptic feedback",
            scrubberBody.contains("PharosSpacing.minTouchTarget") && scrubberBody.contains("haptics.tick()"),
        )

        // 2. SketchCanvasSheet.kt encodes & saves PNG on Dispatchers.IO and recycles rendered Bitmap in finally.
        val sketchRaw = resolveUiSourceFile("SketchCanvasSheet.kt").readText(StandardCharsets.UTF_8)
        val sketchCode = stripCommentsAndStrings(sketchRaw)
        val sketchIoBlocks = findWithContextIoBlockRanges(sketchCode)
        assertTrue("SketchCanvasSheet.kt must encode sketch inside withContext(Dispatchers.IO)", sketchIoBlocks.isNotEmpty())
        val saveSketchCall = Regex("""NoteAttachmentHelper\s*\.\s*saveSketchBitmap\s*\(""").find(sketchCode)
        assertTrue("SketchCanvasSheet.kt must call NoteAttachmentHelper.saveSketchBitmap", saveSketchCall != null)
        val enclosingSketchIoBlock = sketchIoBlocks.firstOrNull { saveSketchCall!!.range.first in it }
        assertTrue(
            "SketchCanvasSheet.kt must wrap renderSketchBitmap + NoteAttachmentHelper.saveSketchBitmap inside withContext(Dispatchers.IO)",
            enclosingSketchIoBlock != null,
        )
        val sketchIoBlockText = sketchCode.substring(enclosingSketchIoBlock!!.first, enclosingSketchIoBlock.last + 1)
        assertTrue(
            "SketchCanvasSheet.kt Dispatchers.IO block must render and recycle temporary bitmap in finally",
            sketchIoBlockText.contains("renderSketchBitmap(") &&
                sketchIoBlockText.contains("finally") &&
                sketchIoBlockText.contains(".recycle()"),
        )

        // Confirm NoteAttachmentHelper.saveSketchBitmap persists lossless PNG on Dispatchers.IO.
        val attachmentHelperCode = stripCommentsAndStrings(
            resolveModuleFile("src/main/java/team/pharos/notes/media/NoteAttachmentHelper.kt")
                .readText(StandardCharsets.UTF_8),
        )
        val saveSketchHelperIdx = attachmentHelperCode.indexOf("fun saveSketchBitmap(")
        assertTrue("NoteAttachmentHelper.kt must define saveSketchBitmap", saveSketchHelperIdx >= 0)
        val saveSketchHelperSlice = attachmentHelperCode.substring(
            saveSketchHelperIdx,
            minOf(attachmentHelperCode.length, saveSketchHelperIdx + 1200),
        )
        assertTrue(
            "NoteAttachmentHelper.saveSketchBitmap must compress PNG inside withContext(Dispatchers.IO)",
            saveSketchHelperSlice.contains("withContext(Dispatchers.IO)") &&
                saveSketchHelperSlice.contains("Bitmap.CompressFormat.PNG"),
        )

        // 3. Zero Safe Rust / Wasm jargon in AttachmentViewerDialog.kt + Arca-only BitmapFactory guard.
        val attachmentViewerRaw = resolveUiSourceFile("AttachmentViewerDialog.kt").readText(StandardCharsets.UTF_8)
        val attachmentViewerCode = stripCommentsAndStrings(attachmentViewerRaw)
        val forbiddenJargon = listOf(
            Regex("""safe\s+rust""", RegexOption.IGNORE_CASE),
            Regex("""\bwasm\b""", RegexOption.IGNORE_CASE),
        )
        for (pattern in forbiddenJargon) {
            assertFalse(
                "AttachmentViewerDialog.kt must contain zero '${pattern.pattern}' jargon",
                pattern.containsMatchIn(attachmentViewerRaw),
            )
        }
        assertTrue(
            "AttachmentViewerDialog.kt must compute requireArcaViewer via shouldRequireArcaViewer",
            attachmentViewerCode.contains("shouldRequireArcaViewer("),
        )
        assertTrue(
            "AttachmentViewerDialog.kt must short-circuit to AttachmentLoadState.ArcaOnly before decodeAttachmentSafely",
            Regex("""if\s*\(\s*requireArcaViewer\s*\)\s*\{\s*loadState\s*=\s*AttachmentLoadState\.ArcaOnly""")
                .containsMatchIn(attachmentViewerCode),
        )

        // 4. NotesListScreen.kt renders highlighted search results cleanly and protects encrypted bodies.
        val notesListRaw = resolveUiSourceFile("NotesListScreen.kt").readText(StandardCharsets.UTF_8)
        val notesListCode = stripCommentsAndStrings(notesListRaw)
        val noteListCardBody = extractFunctionBody(notesListCode, "NoteListCard")
        assertTrue("NotesListScreen.kt must define NoteListCard", noteListCardBody.isNotEmpty())
        assertTrue(
            "NoteListCard must compute highlight ranges via findSearchHighlightRanges",
            noteListCardBody.contains("findSearchHighlightRanges("),
        )
        assertTrue(
            "NoteListCard must build centered snippets via buildHighlightedSnippet",
            noteListCardBody.contains("buildHighlightedSnippet("),
        )
        assertTrue(
            "NoteListCard must build AnnotatedString highlights with SpanStyle + FontWeight.SemiBold",
            noteListCardBody.contains("buildHighlightedAnnotatedString(") &&
                noteListCardBody.contains("SpanStyle(") &&
                noteListCardBody.contains("FontWeight.SemiBold"),
        )
        assertTrue(
            "NoteListCard must guard encrypted/locked notes before inspecting body text",
            noteListCardBody.contains("note.isLocked || note.hasEncryptedPayload"),
        )
    }

    private fun sampleNote(
        id: Long = 1L,
        title: String,
        contentMarkdown: String,
        tags: List<String> = emptyList(),
        isLocked: Boolean = false,
        hasEncryptedPayload: Boolean = false,
        isTrashed: Boolean = false,
    ): NoteItem = NoteItem(
        id = id,
        uid = "note-$id",
        notebookId = 1L,
        title = title,
        contentMarkdown = contentMarkdown,
        tags = tags,
        isLocked = isLocked,
        hasEncryptedPayload = hasEncryptedPayload,
        isTrashed = isTrashed,
    )

    private fun resolveUiSourceFile(fileName: String): File =
        resolveModuleFile("src/main/java/team/pharos/notes/ui/$fileName")

    private fun resolveModuleFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("app-notes/$relPath"))
        return candidates.firstOrNull(File::exists)
            ?: error("Could not resolve $relPath from ${File(".").absolutePath}")
    }

    private fun findWithContextIoBlockRanges(code: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        val pattern = Regex("""withContext\s*\(\s*Dispatchers\s*\.\s*IO\s*\)\s*\{""")
        for (match in pattern.findAll(code)) {
            val openBrace = match.range.last
            val closeBrace = findMatchingDelimiter(code, openBrace, '{', '}')
            if (closeBrace > openBrace) {
                ranges.add(openBrace..closeBrace)
            }
        }
        return ranges
    }

    private fun extractFunctionBody(code: String, functionName: String): String {
        val match = Regex("""\bfun\s+$functionName\s*\(""").find(code) ?: return ""
        val openParen = match.range.last
        val closeParen = findMatchingDelimiter(code, openParen, '(', ')')
        if (closeParen < 0) return ""
        val openBrace = code.indexOf('{', startIndex = closeParen + 1)
        if (openBrace < 0) return ""
        val closeBrace = findMatchingDelimiter(code, openBrace, '{', '}')
        if (closeBrace < 0) return ""
        return code.substring(openBrace, closeBrace + 1)
    }

    private fun findMatchingDelimiter(text: String, openIndex: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }

                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (cur == '\n') '\n' else ' ')
                            i++
                        }
                    }
                }

                source.startsWith("\"\"\"", i) -> {
                    out.append("   ")
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(if (source[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < source.length) {
                        out.append("   ")
                        i += 3
                    }
                }

                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (source[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
