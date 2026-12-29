package team.pharos.notes

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.ui.NOTE_TINT_DARK_ALPHA
import team.pharos.notes.ui.NOTE_TINT_LIGHT_ALPHA
import team.pharos.notes.ui.UNDO_COALESCE_PAUSE_MS
import team.pharos.notes.ui.shouldStartNewUndoEntry

class NotesEditorWave11Test {

    @Test
    fun decomposedEditorFilesExistAndStayWithin800Lines() {
        val decomposedFiles = listOf(
            "NoteEditorScreen.kt",
            "NoteEditorChrome.kt",
            "NoteMarkdownPreview.kt",
            "NoteEditorDialogs.kt",
        )
        for (fileName in decomposedFiles) {
            val file = resolveUiSourceFile(fileName)
            assertTrue("Expected $fileName to exist", file.isFile)
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue("Expected $fileName to be non-empty", lines.isNotEmpty())
            assertTrue(
                "Expected $fileName to be <= 800 lines, but was ${lines.size}",
                lines.size <= 800,
            )
        }
    }

    @Test
    fun noteTintAlphaConstantsMatchSpec() {
        assertEquals(0.14f, NOTE_TINT_LIGHT_ALPHA, 0.0001f)
        assertEquals(0.22f, NOTE_TINT_DARK_ALPHA, 0.0001f)

        val screenCode = stripCommentsAndStrings(resolveUiSourceFile("NoteEditorScreen.kt").readText(Charsets.UTF_8))
        assertTrue(
            "NoteEditorScreen.kt must apply NOTE_TINT_LIGHT_ALPHA",
            screenCode.contains("NOTE_TINT_LIGHT_ALPHA"),
        )
        assertTrue(
            "NoteEditorScreen.kt must apply NOTE_TINT_DARK_ALPHA",
            screenCode.contains("NOTE_TINT_DARK_ALPHA"),
        )
    }

    @Test
    fun shouldStartNewUndoEntry_coalescesConsecutiveSingleCharEditsWithinWindow() {
        assertEquals(600L, UNDO_COALESCE_PAUSE_MS)

        // Consecutive single-character inserts within < 600 ms coalesce.
        assertFalse(shouldStartNewUndoEntry("hel", "hell", elapsedSinceLastEditMs = 0L))
        assertFalse(shouldStartNewUndoEntry("hell", "hello", elapsedSinceLastEditMs = 120L))
        assertFalse(shouldStartNewUndoEntry("hlo", "helo", elapsedSinceLastEditMs = 599L))
        assertFalse(shouldStartNewUndoEntry("", "a", elapsedSinceLastEditMs = 80L))
        assertFalse(shouldStartNewUndoEntry("aa", "aaa", elapsedSinceLastEditMs = 150L))
        assertFalse(shouldStartNewUndoEntry("приве", "привет", elapsedSinceLastEditMs = 95L))

        // Consecutive single-character deletes within < 600 ms coalesce.
        assertFalse(shouldStartNewUndoEntry("hello", "hell", elapsedSinceLastEditMs = 100L))
        assertFalse(shouldStartNewUndoEntry("hello", "helo", elapsedSinceLastEditMs = 250L))
        assertFalse(shouldStartNewUndoEntry("a", "", elapsedSinceLastEditMs = 599L))

        // Unchanged text does not start a new undo entry when within window and not forced.
        assertFalse(shouldStartNewUndoEntry("hello", "hello", elapsedSinceLastEditMs = 50L))
    }

    @Test
    fun shouldStartNewUndoEntry_startsNewEntryOnPauseWhitespacePasteBulkDeleteAndForceBreak() {
        // Pause >= 600 ms starts a new undo entry.
        assertTrue(shouldStartNewUndoEntry("hel", "hell", elapsedSinceLastEditMs = 600L))
        assertTrue(shouldStartNewUndoEntry("hello", "hell", elapsedSinceLastEditMs = 1_250L))

        // Whitespace and newline inserts/deletes start a new undo entry even within < 600 ms.
        assertTrue(shouldStartNewUndoEntry("hello", "hello ", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("hello ", "hello", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("hello", "hello\t", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("hello", "hello\n", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("hello\n", "hello", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("hello", "hello\r", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("a b", "ab", elapsedSinceLastEditMs = 50L))

        // Multi-character paste and bulk delete start a new undo entry.
        assertTrue(shouldStartNewUndoEntry("hello", "hello world", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("", "ab", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("hello world", "hello", elapsedSinceLastEditMs = 50L))
        assertTrue(shouldStartNewUndoEntry("abc", "a", elapsedSinceLastEditMs = 50L))

        // In-place single-character replacement (1 removed + 1 inserted) starts a new undo entry.
        assertTrue(shouldStartNewUndoEntry("cat", "bat", elapsedSinceLastEditMs = 50L))

        // Explicit forceBreak always starts a new undo entry.
        assertTrue(shouldStartNewUndoEntry("hel", "hell", elapsedSinceLastEditMs = 20L, forceBreak = true))
        assertTrue(shouldStartNewUndoEntry("hello", "hell", elapsedSinceLastEditMs = 20L, forceBreak = true))
        assertTrue(shouldStartNewUndoEntry("hello", "hello", elapsedSinceLastEditMs = 20L, forceBreak = true))
    }

    @Test
    fun noteEditorScreen_staticGuardsEnforceAutosaveOnStopOffMainStatsEagerDraftAndWaveformIo() {
        val rawScreen = resolveUiSourceFile("NoteEditorScreen.kt").readText(Charsets.UTF_8)
        val screenCode = stripCommentsAndStrings(rawScreen)

        // 1. ON_STOP invokes save-before-leave via rememberUpdatedState.
        val updatedStateMatch = Regex(
            """val\s+(\w+)\s+by\s+rememberUpdatedState\s*\(\s*::saveDirtyBeforeLeave\s*\)""",
        ).find(screenCode)
        assertTrue(
            "NoteEditorScreen.kt must capture ::saveDirtyBeforeLeave with rememberUpdatedState",
            updatedStateMatch != null,
        )
        val updatedStateName = updatedStateMatch!!.groupValues[1]
        assertTrue(
            "NoteEditorScreen.kt ON_STOP lifecycle observer must invoke $updatedStateName()",
            Regex("""Lifecycle\.Event\.ON_STOP[\s\S]{0,220}\b$updatedStateName\s*\(\s*\)""").containsMatchIn(screenCode),
        )

        // 2. Debounced autosave delay(800...) present.
        assertTrue(
            "NoteEditorScreen.kt must include debounced autosave delay(800...)",
            Regex("""\bdelay\s*\(\s*800(?:L)?\s*\)""").containsMatchIn(screenCode),
        )

        // 3. Stats computed on Dispatchers.Default and zero estimateReadingMinutes( call on main thread.
        assertTrue(
            "NoteEditorScreen.kt must compute editor text stats on Dispatchers.Default",
            Regex("""withContext\s*\(\s*Dispatchers\.Default\s*\)\s*\{[\s\S]{0,400}WikilinkParser\.countWords\s*\(""").containsMatchIn(screenCode),
        )
        assertFalse(
            "NoteEditorScreen.kt must not call estimateReadingMinutes( on main thread",
            screenCode.contains("estimateReadingMinutes("),
        )

        // 4. ensurePersistedDraftThen present and zero requireSavedNoteOrHint.
        assertTrue(
            "NoteEditorScreen.kt must define ensurePersistedDraftThen",
            Regex("""\bfun\s+ensurePersistedDraftThen\s*\(""").containsMatchIn(screenCode),
        )
        assertFalse(
            "NoteEditorScreen.kt must not contain requireSavedNoteOrHint",
            rawScreen.contains("requireSavedNoteOrHint"),
        )

        // 5. Every VoiceWaveformExtractor.extractWaveform call is wrapped inside withContext(Dispatchers.IO).
        val extractMatches = Regex("""VoiceWaveformExtractor\.extractWaveform\s*\(""").findAll(screenCode).toList()
        assertTrue(
            "NoteEditorScreen.kt must extract voice waveforms via VoiceWaveformExtractor.extractWaveform",
            extractMatches.isNotEmpty(),
        )
        val ioBlocks = findWithContextBlocks(screenCode, "Dispatchers.IO")
        assertTrue(
            "NoteEditorScreen.kt must use withContext(Dispatchers.IO) for waveform extraction",
            ioBlocks.isNotEmpty(),
        )
        for (match in extractMatches) {
            val idx = match.range.first
            assertTrue(
                "VoiceWaveformExtractor.extractWaveform at offset $idx must be wrapped in withContext(Dispatchers.IO)",
                ioBlocks.any { idx in it },
            )
        }
    }

    @Test
    fun noteEditorChrome_staticGuardsEnforceFormattingBarTopBarAndEnabledActions() {
        val rawChrome = resolveUiSourceFile("NoteEditorChrome.kt").readText(Charsets.UTF_8)
        val chromeCode = stripCommentsAndStrings(rawChrome)

        // 1. EasyNotesFormattingBar exists with fixed 7 primary buttons (6 icon actions + 1 Aa trigger).
        val formattingBarBody = extractFunctionBody(chromeCode, "EasyNotesFormattingBar")
        assertTrue("NoteEditorChrome.kt must define EasyNotesFormattingBar", formattingBarBody.isNotEmpty())
        val iconActionCount = Regex("""\bFormattingBarIconAction\s*\(""").findAll(formattingBarBody).count()
        val hasMoreTrigger = formattingBarBody.contains("onOpenMoreFormatting")
        assertEquals(
            "EasyNotesFormattingBar must render exactly 6 primary icon actions plus the Aa button (7 total)",
            6,
            iconActionCount,
        )
        assertTrue("EasyNotesFormattingBar must include the 7th Aa trigger calling onOpenMoreFormatting", hasMoreTrigger)
        assertFalse(
            "EasyNotesFormattingBar must be a fixed 7-button strip without horizontalScroll",
            formattingBarBody.contains("horizontalScroll"),
        )

        // 2. Zero 0.35f disabled alpha on Lock/Overflow.
        assertFalse(
            "NoteEditorChrome.kt must not contain 0.35f disabled alpha",
            rawChrome.contains("0.35f"),
        )

        // 3. Zero manual Save checkmark button inside EditorTopBar.
        val topBarBody = extractFunctionBody(chromeCode, "EditorTopBar")
        assertTrue("NoteEditorChrome.kt must define EditorTopBar", topBarBody.isNotEmpty())
        assertFalse(
            "EditorTopBar must not contain a manual Save checkmark icon (Icons.Rounded.Check)",
            Regex("""\bIcons\.(?:Rounded|Filled|Outlined)\.Check\b""").containsMatchIn(topBarBody),
        )
        assertFalse(
            "EditorTopBar must not reference notes_editor_save",
            topBarBody.contains("notes_editor_save"),
        )
        assertTrue("EditorTopBar must keep Lock action wired via onLockClick", topBarBody.contains("onLockClick"))
        assertTrue("EditorTopBar must keep Overflow action wired via MoreVert", topBarBody.contains("Icons.Rounded.MoreVert"))

        // 4. AutoMirrored icons required; zero deprecated non-AutoMirrored directional icons.
        assertTrue(
            "NoteEditorChrome.kt must use Icons.AutoMirrored.Rounded.MenuBook",
            rawChrome.contains("Icons.AutoMirrored.Rounded.MenuBook"),
        )
        assertTrue(
            "NoteEditorChrome.kt must use Icons.AutoMirrored.Rounded.TextSnippet",
            rawChrome.contains("Icons.AutoMirrored.Rounded.TextSnippet"),
        )
        val deprecatedIcons = listOf(
            "Icons.Rounded.ArrowBack",
            "Icons.Rounded.ArrowForward",
            "Icons.Rounded.MenuBook",
            "Icons.Rounded.TextSnippet",
            "Icons.Rounded.FormatListBulleted",
            "Icons.Rounded.List",
            "Icons.Rounded.Redo",
            "Icons.Rounded.Undo",
            "Icons.Rounded.Help",
            "Icons.Rounded.HelpOutline",
            "Icons.Rounded.Sort",
        )
        for (icon in deprecatedIcons) {
            assertFalse("NoteEditorChrome.kt must not use deprecated $icon", rawChrome.contains(icon))
        }
    }

    @Test
    fun noteEditorDialogs_staticGuardsForbidTechnicalJargon() {
        val rawDialogs = resolveUiSourceFile("NoteEditorDialogs.kt").readText(Charsets.UTF_8)
        assertFalse(
            "NoteEditorDialogs.kt must not contain hardcoded Safe Rust prose",
            Regex("""(?i)safe\s+rust""").containsMatchIn(rawDialogs),
        )
        assertFalse(
            "NoteEditorDialogs.kt must not contain hardcoded Wasm prose",
            Regex("""(?i)\bwasm\b""").containsMatchIn(rawDialogs),
        )
        assertTrue(
            "NoteEditorDialogs.kt must declare NoteEditorModalHost",
            rawDialogs.contains("fun NoteEditorModalHost("),
        )
        assertTrue(
            "NoteEditorDialogs.kt must declare ArcaRequiredDialog",
            rawDialogs.contains("fun ArcaRequiredDialog("),
        )
    }

    private fun resolveUiSourceFile(fileName: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/notes/ui/$fileName"),
            File("app-notes/src/main/java/team/pharos/notes/ui/$fileName"),
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected UI source paths exist: ${candidates.joinToString()}")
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

    private fun findWithContextBlocks(code: String, dispatcherExpr: String): List<IntRange> {
        val pattern = Regex("""\bwithContext\s*\(\s*${Regex.escape(dispatcherExpr)}\s*\)\s*\{""")
        val ranges = mutableListOf<IntRange>()
        for (match in pattern.findAll(code)) {
            val openBrace = match.range.last
            val closeBrace = findMatchingDelimiter(code, openBrace, '{', '}')
            if (closeBrace > openBrace) {
                ranges.add(openBrace..closeBrace)
            }
        }
        return ranges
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
