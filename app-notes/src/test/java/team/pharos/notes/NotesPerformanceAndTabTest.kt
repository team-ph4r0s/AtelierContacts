package team.pharos.notes

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.NoteEdgeStyle
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteGraphEdge
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteLinkColorMode
import team.pharos.notes.core.NoteLinkColorPreset
import team.pharos.notes.core.NoteSortOrder
import team.pharos.notes.core.canonicalEdgeKey
import team.pharos.notes.core.resolveEdgeStyle
import team.pharos.notes.core.uidEdgeKey
import team.pharos.notes.ui.NotesUiState
import team.pharos.notes.ui.PharosNotesTab

class NotesPerformanceAndTabTest {

    @Test
    fun pharosNotesNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosNotesNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosNotesNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun notesListScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/NotesListScreen.kt",
            requireCollectionCall = false
        )
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/NotesListCardParts.kt",
            requireCollectionCall = true
        )
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/NotesListBars.kt",
            requireCollectionCall = true
        )
    }

    @Test
    fun backlinksAndGraphScreen_usesKeyedLazyItems() {
        assertScreenUsesKeyedLazyItems(
            relativePath = "ui/BacklinksAndGraphScreen.kt",
            requireCollectionCall = false
        )
    }

    @Test
    fun noteEditorAndState_preserveIsSavingAndDuplicateSaveGuards() {
        val uiStateSource = stripCommentsAndStrings(resolveSourceFile("ui/NotesUiState.kt").readText(Charsets.UTF_8))
        assertTrue(
            "NotesUiState.kt must declare val isSaving: Boolean = false",
            Regex("""val\s+isSaving\s*:\s*Boolean\s*=\s*false""").containsMatchIn(uiStateSource)
        )

        val viewModelSource = stripCommentsAndStrings(resolveSourceFile("ui/NotesViewModel.kt").readText(Charsets.UTF_8))
        assertTrue(
            "NotesViewModel.kt must set isSaving = true when initiating a save",
            Regex("""\bisSaving\s*=\s*true\b""").containsMatchIn(viewModelSource)
        )
        assertTrue(
            "NotesViewModel.kt must reconcile isSaving when saves complete",
            Regex("""\bisSaving\s*=\s*stillSaving\b""").containsMatchIn(viewModelSource)
        )

        val editorSource = stripCommentsAndStrings(resolveSourceFile("ui/NoteEditorScreen.kt").readText(Charsets.UTF_8))
        assertTrue(
            "NoteEditorScreen.kt must use IdempotentActionGuard for duplicate-save protection",
            editorSource.contains("IdempotentActionGuard()") &&
                editorSource.contains("saveActionGuard") &&
                editorSource.contains("pinActionGuard")
        )
        assertTrue(
            "NoteEditorScreen.kt must debounce manual saves via SAVE_DEBOUNCE_MS",
            editorSource.contains("SAVE_DEBOUNCE_MS") &&
                editorSource.contains("lastManualSaveElapsedMs")
        )
        assertTrue(
            "NoteEditorScreen.kt must guard against persisting unlocked plaintext for unpersisted locked notes",
            Regex("""if\s*\(\s*isLocked\s*&&\s*!hasExistingNote\s*\)\s*return\s+false""").containsMatchIn(editorSource)
        )
    }

    @Test
    fun notesUiState_immutableTabSwitchPreservesOriginalAndFilters() {
        assertEquals(
            listOf(
                PharosNotesTab.NOTES,
                PharosNotesTab.NOTEBOOKS,
                PharosNotesTab.ARCHIVE,
                PharosNotesTab.SETTINGS
            ),
            PharosNotesTab.entries
        )

        val sampleNote = NoteItem(
            id = 12L,
            uid = "note-12@pharos.local",
            notebookId = 3L,
            title = "Architecture",
            contentMarkdown = "Links [[Roadmap]]",
            tags = listOf("project")
        )
        val initial = NotesUiState(
            activeTab = PharosNotesTab.NOTES,
            filterMode = NoteFilterMode.PINNED,
            sortOrder = NoteSortOrder.TITLE_ASC,
            selectedNotebookId = 3L,
            selectedTag = "project",
            searchQuery = "Arch",
            activeNotes = listOf(sampleNote),
            allNonTrashedNotes = listOf(sampleNote),
            selectedNoteIds = setOf(12L),
            persistedNoteId = 12L,
            isSaving = true,
            isLoading = false
        )

        val switchedStates = PharosNotesTab.entries.map { tab ->
            initial.copy(activeTab = tab)
        }

        assertEquals(PharosNotesTab.NOTES, initial.activeTab)
        for ((index, tab) in PharosNotesTab.entries.withIndex()) {
            val next = switchedStates[index]
            assertEquals(tab, next.activeTab)
            assertEquals(NoteFilterMode.PINNED, next.filterMode)
            assertEquals(NoteSortOrder.TITLE_ASC, next.sortOrder)
            assertEquals(3L, next.selectedNotebookId)
            assertEquals("project", next.selectedTag)
            assertEquals("Arch", next.searchQuery)
            assertEquals(listOf(sampleNote), next.activeNotes)
            assertEquals(setOf(12L), next.selectedNoteIds)
            assertEquals(12L, next.persistedNoteId)
            assertTrue(next.isSaving)
            assertFalse(next.isLoading)
            assertEquals(initial.copy(activeTab = tab), next)
        }
    }

    @Test
    fun resolveEdgeStyle_isDeterministicAcrossAllFourColorModes() {
        assertEquals(
            listOf(
                NoteLinkColorMode.CUSTOM_OR_TAG,
                NoteLinkColorMode.BY_TAG,
                NoteLinkColorMode.BY_NOTEBOOK,
                NoteLinkColorMode.DIRECTION
            ),
            NoteLinkColorMode.entries
        )

        val customColor = NoteLinkColorPreset.ROSE.colorArgb
        val edgeColor = NoteLinkColorPreset.INDIGO.colorArgb
        val sharedTagColor = NoteLinkColorPreset.EMERALD.colorArgb
        val targetTagColor = NoteLinkColorPreset.TEAL.colorArgb
        val sourceTagColor = NoteLinkColorPreset.COBALT.colorArgb
        val notebookColor = NoteLinkColorPreset.SLATE.colorArgb
        val directionColor = NoteLinkColorPreset.AMBER.colorArgb

        val sourceUid = "uid-src"
        val targetUid = "uid-dst"
        val edgeWithFallback = NoteGraphEdge(
            fromNoteId = 1L,
            toNoteId = 2L,
            colorArgb = edgeColor,
            relationLabel = "mentions"
        )
        val customStyles = mapOf(
            uidEdgeKey(sourceUid, targetUid) to NoteEdgeStyle(
                colorArgb = customColor,
                relationLabel = "blocks"
            )
        )
        val tagColors = mapOf(
            "shared" to sharedTagColor,
            "target-only" to targetTagColor,
            "source-only" to sourceTagColor
        )

        val expectedByMode = mapOf(
            NoteLinkColorMode.CUSTOM_OR_TAG to NoteEdgeStyle(
                colorArgb = customColor,
                relationLabel = "blocks"
            ),
            NoteLinkColorMode.BY_TAG to NoteEdgeStyle(
                colorArgb = sharedTagColor,
                relationLabel = "blocks"
            ),
            NoteLinkColorMode.BY_NOTEBOOK to NoteEdgeStyle(
                colorArgb = notebookColor,
                relationLabel = "blocks"
            ),
            NoteLinkColorMode.DIRECTION to NoteEdgeStyle(
                colorArgb = directionColor,
                relationLabel = "blocks"
            )
        )

        for (mode in NoteLinkColorMode.entries) {
            val first = resolveEdgeStyle(
                edge = edgeWithFallback,
                sourceTags = listOf("#SOURCE-ONLY", "Shared"),
                targetTags = listOf("target-only", "#shared"),
                sourceNotebookColor = notebookColor,
                customEdgeStyles = customStyles,
                tagColors = tagColors,
                mode = mode,
                sourceUid = sourceUid,
                targetUid = targetUid,
                directionColorArgb = directionColor
            )
            val second = resolveEdgeStyle(
                edge = edgeWithFallback,
                sourceTags = listOf("#SOURCE-ONLY", "Shared"),
                targetTags = listOf("target-only", "#shared"),
                sourceNotebookColor = notebookColor,
                customEdgeStyles = customStyles,
                tagColors = tagColors,
                mode = mode,
                sourceUid = sourceUid,
                targetUid = targetUid,
                directionColorArgb = directionColor
            )
            assertEquals("resolveEdgeStyle must be deterministic for $mode", first, second)
            assertEquals("Unexpected style for mode $mode", expectedByMode[mode], first)
        }

        // Verify CUSTOM_OR_TAG fallback order: edge color before tag color, then tag color when edge color is unset.
        val edgeColorFallback = resolveEdgeStyle(
            edge = edgeWithFallback,
            sourceTags = listOf("source-only"),
            targetTags = listOf("target-only"),
            tagColors = tagColors,
            mode = NoteLinkColorMode.CUSTOM_OR_TAG
        )
        assertEquals(NoteEdgeStyle(colorArgb = edgeColor, relationLabel = "mentions"), edgeColorFallback)

        val tagFallback = resolveEdgeStyle(
            edge = NoteGraphEdge(fromNoteId = 1L, toNoteId = 2L, relationLabel = "rel"),
            sourceTags = listOf("source-only"),
            targetTags = listOf("target-only"),
            tagColors = tagColors,
            mode = NoteLinkColorMode.CUSTOM_OR_TAG
        )
        assertEquals(NoteEdgeStyle(colorArgb = targetTagColor, relationLabel = "rel"), tagFallback)

        val sourceTagOnly = resolveEdgeStyle(
            edge = NoteGraphEdge(fromNoteId = 1L, toNoteId = 2L),
            sourceTags = listOf("source-only"),
            targetTags = emptyList(),
            tagColors = tagColors,
            mode = NoteLinkColorMode.BY_TAG
        )
        assertEquals(NoteEdgeStyle(colorArgb = sourceTagColor, relationLabel = ""), sourceTagOnly)
    }

    @Test
    fun resolveEdgeStyle_prefersUidKeyOverCanonicalIdKeyDeterministically() {
        val edge = NoteGraphEdge(fromNoteId = 10L, toNoteId = 20L, relationLabel = "default")
        val uidStyle = NoteEdgeStyle(colorArgb = NoteLinkColorPreset.EMERALD.colorArgb, relationLabel = "uid-link")
        val idStyle = NoteEdgeStyle(colorArgb = NoteLinkColorPreset.ROSE.colorArgb, relationLabel = "id-link")
        val styles = mapOf(
            uidEdgeKey("a-uid", "b-uid") to uidStyle,
            canonicalEdgeKey(10L, 20L) to idStyle
        )

        val withUids = resolveEdgeStyle(
            edge = edge,
            customEdgeStyles = styles,
            mode = NoteLinkColorMode.CUSTOM_OR_TAG,
            sourceUid = "a-uid",
            targetUid = "b-uid"
        )
        assertEquals(uidStyle, withUids)

        val withoutUids = resolveEdgeStyle(
            edge = edge,
            customEdgeStyles = styles,
            mode = NoteLinkColorMode.CUSTOM_OR_TAG
        )
        assertEquals(idStyle, withoutUids)
    }

    private fun assertScreenUsesKeyedLazyItems(
        relativePath: String,
        requireCollectionCall: Boolean
    ) {
        val file = resolveSourceFile(relativePath)
        val calls = findLazyDslCalls(file.readText(Charsets.UTF_8))

        assertTrue(
            "$relativePath must define at least one keyed lazy list entry",
            calls.isNotEmpty()
        )
        val unkeyed = calls.filterNot { it.hasExplicitKey }
        assertTrue(
            "$relativePath contains unkeyed lazy list calls: " +
                unkeyed.joinToString { "${it.name} (line ${it.lineNumber})" },
            unkeyed.isEmpty()
        )
        if (requireCollectionCall) {
            val hasKeyedCollection = calls.any {
                (it.name == "items" || it.name == "itemsIndexed" || it.name == "staggeredItems") &&
                    it.hasExplicitKey
            }
            assertTrue(
                "$relativePath must use keyed items(...), itemsIndexed(...), or staggeredItems(...) calls",
                hasKeyedCollection
            )
        }
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/notes/$relativeUnderPackage"),
            File("app-notes/src/main/java/team/pharos/notes/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun findLazyDslCalls(source: String): List<LazyDslCall> {
        val sanitized = stripCommentsAndStrings(source)
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|stickyHeader|staggeredItems)\s*\(""")
        val calls = mutableListOf<LazyDslCall>()
        for (match in matcher.findAll(sanitized)) {
            val name = match.groupValues[1]
            val openParen = match.range.last
            val closeParen = findMatchingCloseParen(sanitized, openParen)
            val args = if (closeParen > openParen) {
                sanitized.substring(openParen + 1, closeParen)
            } else {
                ""
            }
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            calls.add(
                LazyDslCall(
                    name = name,
                    lineNumber = lineNumber,
                    hasExplicitKey = hasTopLevelKeyArgument(args)
                )
            )
        }
        return calls
    }

    private fun findMatchingCloseParen(text: String, openIndex: Int): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun hasTopLevelKeyArgument(args: String): Boolean {
        var parenDepth = 0
        var braceDepth = 0
        var bracketDepth = 0
        var i = 0
        while (i < args.length) {
            val ch = args[i]
            when (ch) {
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                '{' -> braceDepth++
                '}' -> if (braceDepth > 0) braceDepth--
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                else -> if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0 && ch == 'k') {
                    val prevOk = i == 0 || !isIdentPart(args[i - 1])
                    if (prevOk && args.startsWith("key", i)) {
                        val afterKey = i + 3
                        val nextOk = afterKey >= args.length || !isIdentPart(args[afterKey])
                        if (nextOk) {
                            var j = afterKey
                            while (j < args.length && args[j].isWhitespace()) j++
                            if (j < args.length && args[j] == '=' &&
                                (j + 1 >= args.length || args[j + 1] != '=')
                            ) {
                                return true
                            }
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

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

    private data class LazyDslCall(
        val name: String,
        val lineNumber: Int,
        val hasExplicitKey: Boolean
    )
}
