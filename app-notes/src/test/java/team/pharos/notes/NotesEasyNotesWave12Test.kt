package team.pharos.notes

import java.io.File
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import team.pharos.design.components.PharosGuideSection
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.ui.CardChecklistPreviewItem
import team.pharos.notes.ui.HELP_TECHNICAL_DETAILS_SECTION_ID
import team.pharos.notes.ui.PharosNotesTab
import team.pharos.notes.ui.QUICK_CREATE_CHECKLIST_TEMPLATE
import team.pharos.notes.ui.buildEnglishNotesGuideSections
import team.pharos.notes.ui.buildRussianNotesGuideSections
import team.pharos.notes.ui.extractCardChecklistItems
import team.pharos.notes.ui.isNotesListEmptyStateCtaVisible
import team.pharos.notes.ui.shouldShowCreateFab

class NotesEasyNotesWave12Test {

    @Test
    fun extractCardChecklistItems_parsesMarkersPreservesLineIndexCapsAtThreeAndIgnoresFences() {
        val markdown = listOf(
            "# Daily plan",                                   // 0: heading (ignored)
            "Regular intro paragraph",                        // 1: prose (ignored)
            "- [ ] Buy milk",                                 // 2: unchecked dash
            "- [x] Send report",                              // 3: checked lowercase x
            "```markdown",                                    // 4: backtick fence open
            "- [ ] Inside fenced backtick block",             // 5: ignored
            "- [X] Also inside fenced backtick block",        // 6: ignored
            "```",                                            // 7: backtick fence close
            "- [X]   Call doctor  ",                          // 8: checked uppercase X (trimmed)
            "* [ ] Walk the dog",                             // 9: 4th item -> capped by default maxItems = 3
            "* [x] Water plants",                             // 10: 5th item
        ).joinToString("\n")

        val defaultCapped = extractCardChecklistItems(markdown)
        assertEquals(
            listOf(
                CardChecklistPreviewItem(lineIndex = 2, text = "Buy milk", checked = false),
                CardChecklistPreviewItem(lineIndex = 3, text = "Send report", checked = true),
                CardChecklistPreviewItem(lineIndex = 8, text = "Call doctor", checked = true),
            ),
            defaultCapped,
        )

        val expanded = extractCardChecklistItems(markdown, maxItems = 10)
        assertEquals(
            listOf(
                CardChecklistPreviewItem(lineIndex = 2, text = "Buy milk", checked = false),
                CardChecklistPreviewItem(lineIndex = 3, text = "Send report", checked = true),
                CardChecklistPreviewItem(lineIndex = 8, text = "Call doctor", checked = true),
                CardChecklistPreviewItem(lineIndex = 9, text = "Walk the dog", checked = false),
                CardChecklistPreviewItem(lineIndex = 10, text = "Water plants", checked = true),
            ),
            expanded,
        )
    }

    @Test
    fun extractCardChecklistItems_ignoresTildeFencesPlainBulletsBlankItemsAndHandlesEdgeInputs() {
        assertTrue(extractCardChecklistItems("").isEmpty())
        assertTrue(extractCardChecklistItems("   \n\t  ").isEmpty())
        assertTrue(extractCardChecklistItems("- [ ] Task", maxItems = 0).isEmpty())
        assertTrue(extractCardChecklistItems("- [ ] Task", maxItems = -2).isEmpty())

        val markdown = listOf(
            "~~~",                                            // 0: tilde fence open
            "- [ ] Ignored inside tilde fence",               // 1: ignored
            "~~~",                                            // 2: tilde fence close
            "- Plain bullet item",                            // 3: non-checklist
            "* Another plain bullet",                         // 4: non-checklist
            "> - [ ] Quoted checklist line",                  // 5: blockquote, not top-level checklist
            "- [ ]    ",                                      // 6: blank text (ignored)
            "- [?] Unknown checkbox marker",                  // 7: invalid marker
            "  * [ ] Indented star task",                     // 8: valid unchecked star item
            "\t- [X] Tab-indented done task",                 // 9: valid checked dash item
            "````",                                           // 10: 4-backtick fence open
            "```",                                            // 11: shorter close does not end 4-backtick fence
            "- [ ] Still inside 4-backtick fence",            // 12: ignored
            "````",                                           // 13: 4-backtick fence close
            "* [x] Final visible task",                       // 14: valid checked star item
        ).joinToString("\r\n")

        val items = extractCardChecklistItems(markdown, maxItems = 5)
        assertEquals(
            listOf(
                CardChecklistPreviewItem(lineIndex = 8, text = "Indented star task", checked = false),
                CardChecklistPreviewItem(lineIndex = 9, text = "Tab-indented done task", checked = true),
                CardChecklistPreviewItem(lineIndex = 14, text = "Final visible task", checked = true),
            ),
            items,
        )
    }

    @Test
    fun quickCreateFabGating_hidesFabWhenEmptyStateCtaVisibleAndRespectsTabModes() {
        assertEquals("- [ ] ", QUICK_CREATE_CHECKLIST_TEMPLATE)

        // Empty ALL list shows inline empty-state CTA -> bottom-right FAB must stay hidden.
        assertTrue(
            isNotesListEmptyStateCtaVisible(
                activeTab = PharosNotesTab.NOTES,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 0,
                isLoading = false,
            ),
        )
        assertFalse(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.NOTES,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 0,
                notebooksCount = 1,
                isLoading = false,
                isSelectionMode = false,
            ),
        )

        // Populated Notes list shows FAB (unless in selection mode or Trash).
        assertFalse(
            isNotesListEmptyStateCtaVisible(
                activeTab = PharosNotesTab.NOTES,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 3,
                isLoading = false,
            ),
        )
        assertTrue(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.NOTES,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 3,
                notebooksCount = 1,
                isLoading = false,
                isSelectionMode = false,
            ),
        )
        assertFalse(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.NOTES,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 3,
                notebooksCount = 1,
                isLoading = false,
                isSelectionMode = true,
            ),
        )
        assertFalse(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.NOTES,
                filterMode = NoteFilterMode.TRASH,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 2,
                notebooksCount = 1,
                isLoading = false,
                isSelectionMode = false,
            ),
        )

        // Archive and Settings tabs never show create FAB; Notebooks hides FAB when empty.
        assertFalse(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.ARCHIVE,
                filterMode = NoteFilterMode.ARCHIVED,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 2,
                notebooksCount = 1,
                isLoading = false,
            ),
        )
        assertFalse(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.SETTINGS,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 2,
                notebooksCount = 1,
                isLoading = false,
            ),
        )
        assertFalse(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.NOTEBOOKS,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 0,
                notebooksCount = 0,
                isLoading = false,
            ),
        )
        assertTrue(
            shouldShowCreateFab(
                activeTab = PharosNotesTab.NOTEBOOKS,
                filterMode = NoteFilterMode.ALL,
                searchQuery = "",
                selectedTag = null,
                displayedNotesCount = 0,
                notebooksCount = 2,
                isLoading = false,
            ),
        )
    }

    @Test
    fun notesListScreen_staticGuardsVerifyPastelWashesNoDuplicateArchiveChipAndChecklistToggle() {
        val screenRaw = resolveUiSourceFile("NotesListScreen.kt").readText(StandardCharsets.UTF_8)
        val screenCode = stripCommentsAndStrings(screenRaw)
        val cardsRaw = resolveUiSourceFile("NotesListCards.kt").readText(StandardCharsets.UTF_8)
        val cardsCode = stripCommentsAndStrings(cardsRaw)
        val notesListSources = listOf(
            "NotesListScreen.kt" to screenRaw,
            "NotesListCards.kt" to cardsRaw,
            "NotesListBars.kt" to resolveUiSourceFile("NotesListBars.kt").readText(StandardCharsets.UTF_8),
            "NotesListCardParts.kt" to resolveUiSourceFile("NotesListCardParts.kt").readText(StandardCharsets.UTF_8),
            "NotesListContent.kt" to resolveUiSourceFile("NotesListContent.kt").readText(StandardCharsets.UTF_8),
            "NotesListHelpers.kt" to resolveUiSourceFile("NotesListHelpers.kt").readText(StandardCharsets.UTF_8),
        )

        assertTrue(
            "NotesListCards.kt must apply NOTE_TINT_LIGHT_ALPHA for light-mode card washes",
            cardsCode.contains("NOTE_TINT_LIGHT_ALPHA"),
        )
        assertTrue(
            "NotesListCards.kt must apply NOTE_TINT_DARK_ALPHA for dark-mode card washes",
            cardsCode.contains("NOTE_TINT_DARK_ALPHA"),
        )
        assertTrue(
            "NotesListCards.kt must composite pastel card tint over baseCardSurface",
            cardsCode.contains("compositeOver(baseCardSurface)"),
        )
        for ((fileName, raw) in notesListSources) {
            assertFalse(
                "$fileName must not render duplicate R.string.notes_list_filter_archived chip",
                raw.contains("notes_list_filter_archived"),
            )
            assertFalse(
                "$fileName must not contain duplicate filter_archived chip key",
                raw.contains("\"filter_archived\""),
            )
        }
        assertTrue(
            "NotesListScreen must expose onToggleChecklistLine callback parameter",
            Regex("""fun\s+NotesListScreen\s*\([\s\S]{0,1400}\bonToggleChecklistLine\s*:\s*\(\s*noteId\s*:\s*Long\s*,\s*lineIndex\s*:\s*Int\s*\)\s*->\s*Unit""").containsMatchIn(screenCode),
        )
        assertTrue(
            "NotesListCards.kt must render checklist previews using extractCardChecklistItems",
            cardsCode.contains("extractCardChecklistItems("),
        )
    }

    @Test
    fun pharosNotesNavAndSettings_staticGuardsVerifySpeedDialFabGatingChecklistWiringAndSubtitleLines() {
        val rawNav = resolveUiSourceFile("PharosNotesNav.kt").readText(StandardCharsets.UTF_8)
        val navCode = stripCommentsAndStrings(rawNav)

        // FAB hidden when empty state CTA visible.
        assertTrue(
            "PharosNotesNav.kt must compute showFab via shouldShowCreateFab(...)",
            Regex("""val\s+showFab\s*=\s*shouldShowCreateFab\s*\(""").containsMatchIn(navCode),
        )
        assertTrue(
            "PharosNotesNav.kt must gate empty-state CTA inside shouldShowCreateFab via isNotesListEmptyStateCtaVisible",
            navCode.contains("isNotesListEmptyStateCtaVisible("),
        )
        assertTrue(
            "PharosNotesNav.kt must gate floatingActionButton on if (showFab)",
            Regex("""floatingActionButton\s*=\s*\{\s*if\s*\(\s*showFab\s*\)""").containsMatchIn(navCode),
        )

        // 3-option speed dial + scrim + BackHandler.
        val speedDialBody = extractFunctionBody(navCode, "NotesQuickCreateSpeedDial")
        assertTrue("PharosNotesNav.kt must define NotesQuickCreateSpeedDial", speedDialBody.isNotEmpty())
        val optionCount = Regex("""\bQuickCreateSpeedDialOption\s*\(""").findAll(speedDialBody).count()
        assertEquals(
            "NotesQuickCreateSpeedDial must offer exactly 3 quick-create options (Note, Checklist, Voice)",
            3,
            optionCount,
        )
        assertTrue(
            "PharosNotesNav.kt must dismiss expanded speed dial on BackHandler",
            Regex("""BackHandler\s*\(\s*enabled\s*=\s*showFab\s*&&\s*isSpeedDialExpanded\s*\)""").containsMatchIn(navCode),
        )
        assertTrue(
            "PharosNotesNav.kt must wire onToggleChecklistLine into NotesListScreen",
            Regex("""NotesListScreen\s*\([\s\S]{0,2200}\bonToggleChecklistLine\s*=\s*\{[\s\S]{0,350}viewModel\.toggleChecklistLine\s*\(""").containsMatchIn(navCode),
        )

        // NotesSettingsScreen subtitleMaxLines = 6 and scrubbed technical jargon.
        val rawSettings = resolveUiSourceFile("NotesSettingsScreen.kt").readText(StandardCharsets.UTF_8)
        val settingsCode = stripCommentsAndStrings(rawSettings)
        val subtitleMax6Count = Regex("""\bsubtitleMaxLines\s*=\s*6\b""").findAll(settingsCode).count()
        assertTrue(
            "NotesSettingsScreen.kt must set subtitleMaxLines = 6 on Arca status and toggle rows (found $subtitleMax6Count)",
            subtitleMax6Count >= 2,
        )
        val arcaStatusBody = extractFunctionBody(settingsCode, "ArcaStatusSettingsRow")
        assertTrue(
            "ArcaStatusSettingsRow must pass subtitleMaxLines = 6",
            Regex("""\bsubtitleMaxLines\s*=\s*6\b""").containsMatchIn(arcaStatusBody),
        )
        assertFalse(
            "NotesSettingsScreen.kt must scrub raw Markdown/wikilinks jargon from primary copy",
            rawSettings.contains("Markdown, вики-ссылки", ignoreCase = true),
        )
        assertFalse(
            "NotesSettingsScreen.kt must scrub 'Справочник Markdown' from primary copy",
            rawSettings.contains("Справочник Markdown", ignoreCase = true),
        )
    }

    @Test
    fun stringsXml_enRuParityZeroSafeRustOrWasmAndApprovedA3Copy() {
        val enStrings = parseStringResources(resolveModuleFile("src/main/res/values/strings.xml"))
        val ruStrings = parseStringResources(resolveModuleFile("src/main/res/values-ru/strings.xml"))

        assertEquals("EN/RU strings.xml key parity mismatch", enStrings.keys, ruStrings.keys)

        val forbiddenPatterns = listOf(
            Regex("""safe\s+rust""", RegexOption.IGNORE_CASE),
            Regex("""\bwasm\b""", RegexOption.IGNORE_CASE),
        )
        val violations = mutableListOf<String>()
        for ((locale, entries) in listOf("EN" to enStrings, "RU" to ruStrings)) {
            for ((key, value) in entries) {
                for (regex in forbiddenPatterns) {
                    if (regex.containsMatchIn(value)) {
                        violations.add("$locale:$key matched ${regex.pattern}")
                    }
                }
            }
        }
        assertTrue("Forbidden Safe Rust/Wasm strings found in strings.xml: $violations", violations.isEmpty())

        assertEquals("Locked", enStrings["notes_list_filter_locked"])
        assertEquals("С паролем", ruStrings["notes_list_filter_locked"])
        assertEquals("Lock with password", enStrings["notes_editor_lock"])
        assertEquals("Защитить паролем", ruStrings["notes_editor_lock"])
        assertEquals("Start writing…", enStrings["notes_editor_body_placeholder"])
        assertEquals("Текст заметки…", ruStrings["notes_editor_body_placeholder"])
        assertEquals("Tap + to write a note or checklist.", enStrings["notes_list_empty_all_desc"])
        assertEquals("Нажмите +, чтобы записать мысль или список.", ruStrings["notes_list_empty_all_desc"])
        assertEquals("Link to note", enStrings["notes_editor_fmt_link"])
        assertEquals("Ссылка на заметку", ruStrings["notes_editor_fmt_link"])
        assertFalse(
            "EN notes_templates_subtitle must not mention raw Markdown",
            enStrings["notes_templates_subtitle"].orEmpty().contains("Markdown", ignoreCase = true),
        )
        assertFalse(
            "RU notes_templates_subtitle must not mention raw Markdown",
            ruStrings["notes_templates_subtitle"].orEmpty().contains("Markdown", ignoreCase = true),
        )
    }

    @Test
    fun notesHelpGuidePrimarySections_haveZeroCryptoOrSandboxJargonAndKeepTechDetailsCollapsed() {
        val forbiddenPrimaryTerms = listOf(
            Regex("""\bPBKDF2\b""", RegexOption.IGNORE_CASE),
            Regex("""\bPHAR02\b""", RegexOption.IGNORE_CASE),
            Regex("""\bAEAD\b""", RegexOption.IGNORE_CASE),
            Regex("""\bWasm\b""", RegexOption.IGNORE_CASE),
            Regex("""safe\s+rust""", RegexOption.IGNORE_CASE),
        )

        val localizedGuides = listOf(
            "EN" to buildEnglishNotesGuideSections(),
            "RU" to buildRussianNotesGuideSections(),
        )
        val violations = mutableListOf<String>()

        for ((locale, sections) in localizedGuides) {
            val technicalSection = sections.firstOrNull { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
            assertTrue("$locale guide must include $HELP_TECHNICAL_DETAILS_SECTION_ID section", technicalSection != null)
            assertFalse(
                "$locale technical details section must start collapsed",
                technicalSection!!.initiallyExpanded,
            )

            val primarySections = sections.filter { it.id != HELP_TECHNICAL_DETAILS_SECTION_ID }
            assertTrue("$locale guide must have primary user-facing sections", primarySections.isNotEmpty())

            for (section in primarySections) {
                val sectionText = collectSectionText(section)
                for (regex in forbiddenPrimaryTerms) {
                    if (regex.containsMatchIn(sectionText)) {
                        violations.add("$locale:${section.id} matched ${regex.pattern}")
                    }
                }
            }
        }

        assertTrue(
            "Primary NotesHelpGuideScreen sections must contain zero PBKDF2/PHAR02/AEAD/Wasm/Safe Rust jargon: $violations",
            violations.isEmpty(),
        )
    }

    private fun collectSectionText(section: PharosGuideSection): String = buildString {
        appendLine(section.title)
        section.summary?.let(::appendLine)
        for (item in section.items) {
            appendLine(item.title)
            appendLine(item.body)
            item.keywords.forEach(::appendLine)
            item.callout?.let { callout ->
                callout.title?.let(::appendLine)
                appendLine(callout.body)
            }
            item.table?.let { table ->
                table.headers.forEach(::appendLine)
                table.rows.flatten().forEach(::appendLine)
                table.caption?.let(::appendLine)
            }
            item.codeExamples.forEach { example ->
                example.label?.let(::appendLine)
                appendLine(example.code)
                example.caption?.let(::appendLine)
            }
        }
    }

    private fun resolveUiSourceFile(fileName: String): File =
        resolveModuleFile("src/main/java/team/pharos/notes/ui/$fileName")

    private fun resolveModuleFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("app-notes/$relPath"))
        return candidates.firstOrNull(File::exists)
            ?: error("Could not resolve $relPath from ${File(".").absolutePath}")
    }

    private fun parseStringResources(file: File): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNotBlank()) {
                map[name] = el.textContent.orEmpty()
            }
        }
        return map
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
