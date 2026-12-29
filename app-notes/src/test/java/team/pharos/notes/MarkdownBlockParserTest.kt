package team.pharos.notes

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.CalloutKind
import team.pharos.notes.core.InlineSpan
import team.pharos.notes.core.MarkdownBlock
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.TableAlignment

class MarkdownBlockParserTest {

    // --- Headings & Paragraphs ---

    @Test
    fun parseBlocksHandlesEmptyAndBlankInput() {
        assertTrue(MarkdownBlockParser.parseBlocks("").isEmpty())
        assertTrue(MarkdownBlockParser.parseBlocks("   \n\n\t\r\n  ").isEmpty())
    }

    @Test
    fun parseBlocksParsesHeadingsH1ToH6AndLeavesTagAsParagraph() {
        val markdown = listOf(
            "# Title One",
            "## Section Two",
            "### Subsection Three",
            "#### Four Is Heading",
            "##### Five Is Heading",
            "###### Six Is Heading",
            "####### Seven Is Paragraph",
            "#tag stays paragraph"
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(7, blocks.size)
        assertEquals(MarkdownBlock.Heading(level = 1, text = "Title One", lineIndex = 0), blocks[0])
        assertEquals(MarkdownBlock.Heading(level = 2, text = "Section Two", lineIndex = 1), blocks[1])
        assertEquals(MarkdownBlock.Heading(level = 3, text = "Subsection Three", lineIndex = 2), blocks[2])
        assertEquals(MarkdownBlock.Heading(level = 4, text = "Four Is Heading", lineIndex = 3), blocks[3])
        assertEquals(MarkdownBlock.Heading(level = 5, text = "Five Is Heading", lineIndex = 4), blocks[4])
        assertEquals(MarkdownBlock.Heading(level = 6, text = "Six Is Heading", lineIndex = 5), blocks[5])
        assertEquals(
            MarkdownBlock.Paragraph(text = "####### Seven Is Paragraph\n#tag stays paragraph", lineIndex = 6),
            blocks[6]
        )
    }

    @Test
    fun parseBlocksGroupsConsecutiveParagraphLinesAndStopsBeforeBlock() {
        val markdown = "Line one\nLine two\n\nSingle line\n### Next"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)

        assertEquals(
            listOf(
                MarkdownBlock.Paragraph(text = "Line one\nLine two", lineIndex = 0),
                MarkdownBlock.Paragraph(text = "Single line", lineIndex = 3),
                MarkdownBlock.Heading(level = 3, text = "Next", lineIndex = 4)
            ),
            blocks
        )
    }

    @Test
    fun parseBlocksPreservesLineIndicesAcrossCrlf() {
        val markdown = "# Header\r\n\r\n- [ ] Task\r\n\r\nBody"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)

        assertEquals(
            listOf(
                MarkdownBlock.Heading(level = 1, text = "Header", lineIndex = 0),
                MarkdownBlock.ChecklistItem(indentLevel = 0, checked = false, text = "Task", lineIndex = 2),
                MarkdownBlock.Paragraph(text = "Body", lineIndex = 4)
            ),
            blocks
        )
    }

    // --- Checklists, Bullets, Numbered Lists ---

    @Test
    fun parseBlocksParsesNestedChecklistsWithVariousMarkers() {
        val markdown = listOf(
            "- [ ] Root open",
            "  * [x] Child done",
            "    + [X] Grandchild upper x",
            "  - [ ] Empty check",
            "      - [ ] Deep indent"
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(5, blocks.size)
        assertEquals(MarkdownBlock.ChecklistItem(0, false, "Root open", 0), blocks[0])
        assertEquals(MarkdownBlock.ChecklistItem(1, true, "Child done", 1), blocks[1])
        assertEquals(MarkdownBlock.ChecklistItem(2, true, "Grandchild upper x", 2), blocks[2])
        assertEquals(MarkdownBlock.ChecklistItem(1, false, "Empty check", 3), blocks[3])
        assertEquals(MarkdownBlock.ChecklistItem(3, false, "Deep indent", 4), blocks[4])
    }

    @Test
    fun parseBlocksParsesChecklistWithEmptyText() {
        val blocks = MarkdownBlockParser.parseBlocks("- [ ]\n  - [x]")
        assertEquals(
            listOf(
                MarkdownBlock.ChecklistItem(indentLevel = 0, checked = false, text = "", lineIndex = 0),
                MarkdownBlock.ChecklistItem(indentLevel = 1, checked = true, text = "", lineIndex = 1)
            ),
            blocks
        )
    }

    @Test
    fun parseBlocksParsesBulletsAndNumberedListsWithIndentation() {
        val markdown = listOf(
            "- Alpha",
            "  * Beta",
            "    + Gamma",
            "1. First",
            "  2) Second",
            "    10. Tenth"
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(
                MarkdownBlock.BulletItem(0, "Alpha", 0),
                MarkdownBlock.BulletItem(1, "Beta", 1),
                MarkdownBlock.BulletItem(2, "Gamma", 2),
                MarkdownBlock.NumberedItem(0, 1, "First", 3),
                MarkdownBlock.NumberedItem(1, 2, "Second", 4),
                MarkdownBlock.NumberedItem(2, 10, "Tenth", 5)
            ),
            blocks
        )
    }

    // --- Quotes & Callouts ---

    @Test
    fun parseBlocksGroupsRegularQuoteLines() {
        val markdown = "> First line\n> Second line\n\n> Another quote"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)

        assertEquals(
            listOf(
                MarkdownBlock.Quote(text = "First line\nSecond line", lineIndex = 0),
                MarkdownBlock.Quote(text = "Another quote", lineIndex = 3)
            ),
            blocks
        )
    }

    @Test
    fun parseBlocksParsesNoteTipAndWarnCallouts() {
        val markdown = listOf(
            "> [!NOTE]",
            "> Remember to backup.",
            "> Line two.",
            "> [!TIP] Shortcut",
            "> Press Ctrl+K.",
            "> [!WARNING] Caution",
            "> Action cannot be undone.",
            "> [!WARN]",
            "> Short alias works."
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(
                MarkdownBlock.Callout(CalloutKind.NOTE, "Note", "Remember to backup.\nLine two.", 0),
                MarkdownBlock.Callout(CalloutKind.TIP, "Shortcut", "Press Ctrl+K.", 3),
                MarkdownBlock.Callout(CalloutKind.WARN, "Caution", "Action cannot be undone.", 5),
                MarkdownBlock.Callout(CalloutKind.WARN, "Warning", "Short alias works.", 7)
            ),
            blocks
        )
    }

    @Test
    fun parseBlocksTreatsUnknownCalloutMarkerAsRegularQuote() {
        val markdown = "> [!INFO]\n> Details"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(MarkdownBlock.Quote(text = "[!INFO]\nDetails", lineIndex = 0)),
            blocks
        )
    }

    // --- Fenced Code Blocks ---

    @Test
    fun parseBlocksKeepsHeadingsAndChecklistsLiteralInsideBacktickFence() {
        val markdown = listOf(
            "# Before",
            "```kotlin",
            "# Not a heading",
            "- [ ] Not a task",
            "> [!NOTE] Not a callout",
            "---",
            "| a | b |",
            "| --- | --- |",
            "```",
            "- [ ] Real task"
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(3, blocks.size)
        assertEquals(MarkdownBlock.Heading(1, "Before", 0), blocks[0])
        assertEquals(
            MarkdownBlock.CodeBlock(
                language = "kotlin",
                code = "# Not a heading\n- [ ] Not a task\n> [!NOTE] Not a callout\n---\n| a | b |\n| --- | --- |",
                lineIndex = 1
            ),
            blocks[1]
        )
        assertEquals(MarkdownBlock.ChecklistItem(0, false, "Real task", 9), blocks[2])
    }

    @Test
    fun parseBlocksSupportsTildeFenceAndUnclosedFence() {
        val tilde = "~~~sql\nSELECT 1;\n~~~"
        assertEquals(
            listOf(MarkdownBlock.CodeBlock("sql", "SELECT 1;", 0)),
            MarkdownBlockParser.parseBlocks(tilde)
        )

        val unclosed = "```\n# Still code\nline 2"
        assertEquals(
            listOf(MarkdownBlock.CodeBlock("", "# Still code\nline 2", 0)),
            MarkdownBlockParser.parseBlocks(unclosed)
        )
    }

    @Test
    fun parseBlocksRespectsLongerFenceNesting() {
        val markdown = "````md\n```kotlin\nval x = 1\n```\n````"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(MarkdownBlock.CodeBlock("md", "```kotlin\nval x = 1\n```", 0)),
            blocks
        )
    }

    // --- Tables ---

    @Test
    fun parseBlocksParsesGfmTableWithAlignmentAndEscapedPipe() {
        val markdown = listOf(
            "Intro",
            "| Name | Role | Note |",
            "| :--- | :---: | ---: |",
            "| Ada | Dev | A \\| B |",
            "| Grace | Lead | Ships |"
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(
                MarkdownBlock.Paragraph("Intro", 0),
                MarkdownBlock.Table(
                    headers = listOf("Name", "Role", "Note"),
                    rows = listOf(
                        listOf("Ada", "Dev", "A | B"),
                        listOf("Grace", "Lead", "Ships")
                    ),
                    lineIndex = 1,
                    alignments = listOf(TableAlignment.LEFT, TableAlignment.CENTER, TableAlignment.RIGHT)
                )
            ),
            blocks
        )
    }

    @Test
    fun parseBlocksNormalizesShortAndLongTableRows() {
        val markdown = listOf(
            "| A | B |",
            "| --- | --- |",
            "| only one |",
            "| one | two | extra |"
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(
                MarkdownBlock.Table(
                    headers = listOf("A", "B"),
                    rows = listOf(
                        listOf("only one", ""),
                        listOf("one", "two")
                    ),
                    lineIndex = 0
                )
            ),
            blocks
        )
    }

    @Test
    fun parseBlocksDoesNotTreatPipeTextWithoutSeparatorAsTable() {
        val blocks = MarkdownBlockParser.parseBlocks("a | b\nc | d")
        assertEquals(listOf(MarkdownBlock.Paragraph("a | b\nc | d", 0)), blocks)
    }

    // --- Dividers ---

    @Test
    fun parseBlocksParsesHorizontalDividers() {
        val markdown = "---\n***\n___\n- - -\n--- not divider"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)

        assertEquals(
            listOf(
                MarkdownBlock.Divider(0),
                MarkdownBlock.Divider(1),
                MarkdownBlock.Divider(2),
                MarkdownBlock.Divider(3),
                MarkdownBlock.Paragraph("--- not divider", 4)
            ),
            blocks
        )
    }

    // --- toggleChecklistAtLine ---

    @Test
    fun toggleChecklistAtLineFlipsBothWaysPreservingIndentAndMarker() {
        val initial = "# List\n- [ ] One\n  * [x] Two\n    + [X] Three"
        val toggled1 = MarkdownBlockParser.toggleChecklistAtLine(initial, 1)
        assertEquals("# List\n- [x] One\n  * [x] Two\n    + [X] Three", toggled1)

        val toggled2 = MarkdownBlockParser.toggleChecklistAtLine(toggled1, 2)
        assertEquals("# List\n- [x] One\n  * [ ] Two\n    + [X] Three", toggled2)

        val toggled3 = MarkdownBlockParser.toggleChecklistAtLine(toggled2, 3)
        assertEquals("# List\n- [x] One\n  * [ ] Two\n    + [ ] Three", toggled3)

        val toggledBack = MarkdownBlockParser.toggleChecklistAtLine(toggled3, 1)
        assertEquals("# List\n- [ ] One\n  * [ ] Two\n    + [ ] Three", toggledBack)
    }

    @Test
    fun toggleChecklistAtLinePreservesCrlfEndings() {
        val crlf = "# Header\r\n- [ ] Buy milk\r\n- [x] Walk dog\r\n"
        val updated = MarkdownBlockParser.toggleChecklistAtLine(crlf, 1)
        assertEquals("# Header\r\n- [x] Buy milk\r\n- [x] Walk dog\r\n", updated)
    }

    @Test
    fun toggleChecklistAtLineReturnsUnchangedForInvalidOrNonChecklistOrFencedLines() {
        val markdown = "# Heading\nPlain line\n```\n- [ ] In code\n```\n- [ ] Real"
        assertEquals(markdown, MarkdownBlockParser.toggleChecklistAtLine(markdown, -1))
        assertEquals(markdown, MarkdownBlockParser.toggleChecklistAtLine(markdown, 99))
        assertEquals(markdown, MarkdownBlockParser.toggleChecklistAtLine(markdown, 0))
        assertEquals(markdown, MarkdownBlockParser.toggleChecklistAtLine(markdown, 1))
        assertEquals(markdown, MarkdownBlockParser.toggleChecklistAtLine(markdown, 3))
        assertEquals(
            "# Heading\nPlain line\n```\n- [ ] In code\n```\n- [x] Real",
            MarkdownBlockParser.toggleChecklistAtLine(markdown, 5)
        )
    }

    @Test
    fun toggleChecklistMapsDirectlyFromParsedLineIndex() {
        val markdown = "# Plan\r\n\r\n> Quote\r\n\r\n- [ ] First\r\n  - [ ] Second"
        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        val second = blocks.filterIsInstance<MarkdownBlock.ChecklistItem>()[1]
        assertFalse(second.checked)

        val toggled = MarkdownBlockParser.toggleChecklistAtLine(markdown, second.lineIndex)
        val updatedSecond = MarkdownBlockParser.parseBlocks(toggled)
            .filterIsInstance<MarkdownBlock.ChecklistItem>()[1]
        assertTrue(updatedSecond.checked)
    }

    // --- insertAroundSelection ---

    @Test
    fun insertAroundSelectionWrapsSelectedRangeAndKeepsSelectionInside() {
        val (text, range) = MarkdownBlockParser.insertAroundSelection(
            text = "hello world",
            selStart = 0,
            selEnd = 5,
            prefix = "**",
            suffix = "**"
        )
        assertEquals("**hello** world", text)
        assertEquals(2..7, range)
        assertEquals("hello", text.substring(range.first, range.last))
    }

    @Test
    fun insertAroundSelectionPlacesCursorBetweenMarkersWhenEmpty() {
        val (text, range) = MarkdownBlockParser.insertAroundSelection(
            text = "hello world",
            selStart = 6,
            selEnd = 6,
            prefix = "_",
            suffix = "_"
        )
        assertEquals("hello __world", text)
        assertEquals(7..7, range)
    }

    @Test
    fun insertAroundSelectionClampsOutOfBoundsAndReversedSelection() {
        val (text, range) = MarkdownBlockParser.insertAroundSelection(
            text = "abc",
            selStart = 10,
            selEnd = -4,
            prefix = "`",
            suffix = "`"
        )
        assertEquals("`abc`", text)
        assertEquals(1..4, range)
    }

    // --- prefixCurrentLine ---

    @Test
    fun prefixCurrentLineAddsAndTogglesPrefixOnMiddleLine() {
        val initial = "first\nsecond line\nthird"
        val (added, addedCursor) = MarkdownBlockParser.prefixCurrentLine(initial, 9, "- ")
        assertEquals("first\n- second line\nthird", added)
        assertEquals(11, addedCursor)

        val (removed, removedCursor) = MarkdownBlockParser.prefixCurrentLine(added, addedCursor, "- ")
        assertEquals(initial, removed)
        assertEquals(9, removedCursor)
    }

    @Test
    fun prefixCurrentLineHandlesCursorInsidePrefixAndEmptyLine() {
        val (removed, cursor) = MarkdownBlockParser.prefixCurrentLine("## Title", 1, "## ")
        assertEquals("Title", removed)
        assertEquals(0, cursor)

        val (addedAtEnd, endCursor) = MarkdownBlockParser.prefixCurrentLine("line1\n", 6, "- [ ] ")
        assertEquals("line1\n- [ ] ", addedAtEnd)
        assertEquals(12, endCursor)

        val (clamped, clampedCursor) = MarkdownBlockParser.prefixCurrentLine("abc", 99, "> ")
        assertEquals("> abc", clamped)
        assertEquals(5, clampedCursor)
    }

    @Test
    fun prefixCurrentLineTogglesCleanlyWithCrlf() {
        val initial = "one\r\ntwo\r\nthree"
        val (added, addedCursor) = MarkdownBlockParser.prefixCurrentLine(initial, 6, "> ")
        assertEquals("one\r\n> two\r\nthree", added)
        assertEquals(8, addedCursor)

        val (removed, removedCursor) = MarkdownBlockParser.prefixCurrentLine(added, addedCursor, "> ")
        assertEquals(initial, removed)
        assertEquals(6, removedCursor)
    }

    // --- Inline Emphasis & Word Boundaries ---

    @Test
    fun parseInlineSpansHandlesAsteriskAndUnderscoreEmphasisVariants() {
        assertEquals(
            listOf(InlineSpan.BoldItalic(listOf(InlineSpan.Text("bold italic")))),
            MarkdownBlockParser.parseInlineSpans("***bold italic***"),
        )
        assertEquals(
            listOf(InlineSpan.BoldItalic(listOf(InlineSpan.Text("bold italic")))),
            MarkdownBlockParser.parseInlineSpans("___bold italic___"),
        )
        assertEquals(
            listOf(InlineSpan.Bold(listOf(InlineSpan.Text("bold")))),
            MarkdownBlockParser.parseInlineSpans("__bold__"),
        )
        assertEquals(
            listOf(InlineSpan.Italic(listOf(InlineSpan.Text("italic")))),
            MarkdownBlockParser.parseInlineSpans("_italic_"),
        )
        assertEquals(
            listOf(
                InlineSpan.BoldItalic(listOf(InlineSpan.Text("all"))),
                InlineSpan.Text(" "),
                InlineSpan.BoldItalic(listOf(InlineSpan.Text("three"))),
                InlineSpan.Text(" "),
                InlineSpan.Bold(listOf(InlineSpan.Text("two"))),
                InlineSpan.Text(" "),
                InlineSpan.Italic(listOf(InlineSpan.Text("one"))),
            ),
            MarkdownBlockParser.parseInlineSpans("***all*** ___three___ __two__ _one_"),
        )
    }

    @Test
    fun parseInlineSpansKeepsUnderscoreIdentifiersPlainText() {
        assertEquals(
            listOf(InlineSpan.Text("snake_case_identifier")),
            MarkdownBlockParser.parseInlineSpans("snake_case_identifier"),
        )
        assertEquals(
            listOf(InlineSpan.Text("foo_bar_baz")),
            MarkdownBlockParser.parseInlineSpans("foo_bar_baz"),
        )
        assertEquals(
            listOf(InlineSpan.Text("a__bold__b and a_italic_b")),
            MarkdownBlockParser.parseInlineSpans("a__bold__b and a_italic_b"),
        )
        assertEquals(
            listOf(
                InlineSpan.Text("Keep snake_case_identifier and foo_bar_baz beside "),
                InlineSpan.Italic(listOf(InlineSpan.Text("real"))),
                InlineSpan.Text("."),
            ),
            MarkdownBlockParser.parseInlineSpans("Keep snake_case_identifier and foo_bar_baz beside _real_."),
        )
    }

    // --- Link Sanitization ---

    @Test
    fun sanitizeLinkUrlAcceptsSafeSchemesAndRejectsUnsafeSchemesAndControlChars() {
        val safeUrls = listOf(
            "https://example.com" to "https://example.com",
            "https://example.com:8443/path?a=1&b=2#top" to "https://example.com:8443/path?a=1&b=2#top",
            "http://localhost:8080/notes" to "http://localhost:8080/notes",
            "mailto:user@example.com" to "mailto:user@example.com",
            "mailto:user@example.com?subject=Hello" to "mailto:user@example.com?subject=Hello",
            "  https://example.com/trimmed  " to "https://example.com/trimmed",
            "HTTPS://EXAMPLE.COM/doc" to "HTTPS://EXAMPLE.COM/doc",
        )
        for ((input, expected) in safeUrls) {
            assertEquals("Expected safe URL for <$input>", expected, MarkdownBlockParser.sanitizeLinkUrl(input))
            assertTrue("Expected isSafeLinkUrl=true for <$input>", MarkdownBlockParser.isSafeLinkUrl(input))
        }

        val unsafeUrls = listOf(
            "",
            "   ",
            "javascript:alert(1)",
            "JavaScript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/passwd",
            "content://com.android.contacts/data/1",
            "vbscript:msgbox(1)",
            "https://example.com/has space",
            "https://exa\tmple.com",
            "https://example.com\n",
            "https://example.com\r\n",
            "https://example.com\u0000",
            "https://\u200Bexample.com",
            "https://example.com\\path",
            "https://user@example.com",
            "https://example.com:99999",
            "mailto:not-an-email",
        )
        for (input in unsafeUrls) {
            assertNull("Expected null for unsafe URL <$input>", MarkdownBlockParser.sanitizeLinkUrl(input))
            assertFalse("Expected isSafeLinkUrl=false for unsafe URL <$input>", MarkdownBlockParser.isSafeLinkUrl(input))
        }
    }

    @Test
    fun parseInlineSpansDegradesUnsafeMarkdownLinksToPlainText() {
        val markdown = listOf(
            "[Docs](https://example.com/docs)",
            "[Local](http://localhost:8080)",
            "[Mail](mailto:hi@example.com)",
            "[Js](javascript:alert(1))",
            "[Data](data:text/html,<script>alert(1)</script>)",
            "[File](file:///etc/passwd)",
            "[Content](content://provider/item)",
            "[Ctrl](https://exa\tmple.com)",
            "[Space](https://example.com/a b)",
        ).joinToString(" ")

        val spans = MarkdownBlockParser.parseInlineSpans(markdown)
        val links = spans.filterIsInstance<InlineSpan.Link>()
        assertEquals(
            listOf(
                InlineSpan.Link("Docs", "https://example.com/docs"),
                InlineSpan.Link("Local", "http://localhost:8080"),
                InlineSpan.Link("Mail", "mailto:hi@example.com"),
            ),
            links,
        )
        val text = spans.filterIsInstance<InlineSpan.Text>().joinToString("") { it.text }
        for (label in listOf("Js", "Data", "File", "Content", "Ctrl", "Space")) {
            assertTrue("Expected degraded label '$label' in text: $text", text.contains(label))
        }
    }

    // --- Localized Callout Titles ---

    @Test
    fun localizedCalloutTitleSupportsEnglishAndRussianForAllCalloutTags() {
        val ru = Locale.forLanguageTag("ru-RU")
        val en = Locale.ENGLISH

        assertEquals("Note", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.NOTE, "NOTE", en))
        assertEquals("Заметка", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.NOTE, "NOTE", ru))

        assertEquals("Tip", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.TIP, "TIP", en))
        assertEquals("Совет", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.TIP, "TIP", ru))

        assertEquals("Important", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.NOTE, "IMPORTANT", en))
        assertEquals("Важно", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.NOTE, "IMPORTANT", ru))

        assertEquals("Warning", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "WARNING", en))
        assertEquals("Внимание", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "WARNING", ru))
        assertEquals("Warning", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "WARN", en))
        assertEquals("Внимание", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "WARN", ru))

        assertEquals("Caution", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "CAUTION", en))
        assertEquals("Осторожно", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "CAUTION", ru))

        assertEquals("Важно", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.NOTE, "important", ru))
        assertEquals("Осторожно", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "caution", ru))
        assertEquals("Совет", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.TIP, "UNKNOWN", ru))
        assertEquals("Warning", MarkdownBlockParser.localizedCalloutTitle(CalloutKind.WARN, "UNKNOWN", en))
    }

    @Test
    fun parseBlocksPreservesImportantAndCautionCalloutTags() {
        val markdown = listOf(
            "> [!IMPORTANT]",
            "> Read carefully.",
            "> [!CAUTION]",
            "> Irreversible action.",
        ).joinToString("\n")

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(
            listOf(
                MarkdownBlock.Callout(CalloutKind.NOTE, "Important", "Read carefully.", 0, tag = "IMPORTANT"),
                MarkdownBlock.Callout(CalloutKind.WARN, "Caution", "Irreversible action.", 2, tag = "CAUTION"),
            ),
            blocks,
        )
    }
}
