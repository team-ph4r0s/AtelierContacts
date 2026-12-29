package team.pharos.notes

import java.io.ByteArrayInputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.NoteItem
import team.pharos.notes.export.NoteExportEngine

class NoteExportEngineTest {

    private fun sampleNote(
        id: Long = 1L,
        title: String = "Roadmap",
        content: String = "",
        tags: List<String> = emptyList(),
        updatedAtMillis: Long = 1_766_715_084_000L,
        isLocked: Boolean = false,
        hasEncryptedPayload: Boolean = false,
    ): NoteItem = NoteItem(
        id = id,
        uid = "note-$id",
        notebookId = 1L,
        title = title,
        contentMarkdown = content,
        tags = tags,
        updatedAtMillis = updatedAtMillis,
        isLocked = isLocked,
        hasEncryptedPayload = hasEncryptedPayload,
    )

    private fun unzipAll(bytes: ByteArray): List<Pair<String, String>> {
        val entries = ArrayList<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(bytes), Charsets.UTF_8).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val content = zip.readBytes().toString(Charsets.UTF_8)
                entries.add(entry.name to content)
                zip.closeEntry()
            }
        }
        return entries
    }

    // --- sanitizeFileName ---

    @Test
    fun sanitizeFileNamePreservesAsciiCyrillicDigitsAndSeparators() {
        assertEquals("Meeting_2026-Q4", NoteExportEngine.sanitizeFileName("Meeting_2026-Q4"))
        assertEquals("План-проекта-2026", NoteExportEngine.sanitizeFileName("План проекта 2026"))
        assertEquals("Ёлка-и-ёжик", NoteExportEngine.sanitizeFileName("Ёлка и ёжик"))
    }

    @Test
    fun sanitizeFileNameCollapsesSpacesAndRepeatedPunctuation() {
        assertEquals("Quarterly-review", NoteExportEngine.sanitizeFileName("  Quarterly   review!!!  "))
        assertEquals("a-b-c", NoteExportEngine.sanitizeFileName("a---b///c   "))
        assertEquals("notes_v2", NoteExportEngine.sanitizeFileName("__notes___v2__"))
    }

    @Test
    fun sanitizeFileNameBlocksPathTraversalAndSeparators() {
        val unix = NoteExportEngine.sanitizeFileName("../../etc/passwd")
        assertFalse(unix.contains(".."))
        assertFalse(unix.contains('/'))
        assertFalse(unix.contains('\\'))
        assertEquals("etc-passwd", unix)

        val windows = NoteExportEngine.sanitizeFileName("..\\..\\Windows\\System32\\cmd")
        assertFalse(windows.contains(".."))
        assertFalse(windows.contains('\\'))
        assertEquals("Windows-System32-cmd", windows)
    }

    @Test
    fun sanitizeFileNameStripsNullBytesAndControlCharacters() {
        val result = NoteExportEngine.sanitizeFileName("report\u0000name\t\n\r.md")
        assertFalse(result.contains('\u0000'))
        assertFalse(result.contains('\n'))
        assertFalse(result.contains('\t'))
        assertEquals("report-name-md", result)
    }

    @Test
    fun sanitizeFileNameUsesFallbackOnEmptyOrInvalidInput() {
        assertEquals("note", NoteExportEngine.sanitizeFileName(""))
        assertEquals("note", NoteExportEngine.sanitizeFileName("   ///...   "))
        assertEquals("untitled", NoteExportEngine.sanitizeFileName("\u0000\u0000", fallback = "untitled"))
        assertEquals("safe-fb", NoteExportEngine.sanitizeFileName("...", fallback = "../safe fb"))
        assertEquals("note", NoteExportEngine.sanitizeFileName("...", fallback = "..."))
    }

    @Test
    fun sanitizeFileNameEnforcesMaxLenAndTrimsTrailingSeparators() {
        val longName = "a".repeat(120)
        val capped = NoteExportEngine.sanitizeFileName(longName, maxLen = 64)
        assertEquals(64, capped.length)

        val trimmed = NoteExportEngine.sanitizeFileName("hello   world", maxLen = 6)
        assertEquals("hello", trimmed)

        val tiny = NoteExportEngine.sanitizeFileName("abcdef", maxLen = 0)
        assertEquals(1, tiny.length)
        assertEquals("a", tiny)
    }

    // --- exportMarkdown ---

    @Test
    fun exportMarkdownIncludesFrontmatterAndPreservesBodyRoundTrip() {
        val body = "# Heading\n\n- [x] Done\n- [ ] Next\n\nBody text with **bold**."
        val note = sampleNote(
            title = "Release Notes",
            content = body,
            tags = listOf("release", "mobile"),
            updatedAtMillis = 1_700_000_000_000L,
        )

        val md = NoteExportEngine.exportMarkdown(note)
        assertTrue(md.startsWith("---\n"))
        assertTrue(md.contains("title: \"Release Notes\"\n"))
        assertTrue(md.contains("tags:\n  - \"release\"\n  - \"mobile\"\n"))
        assertTrue(md.contains("updated: \"2023-11-14T22:13:20Z\"\n"))
        assertTrue(md.endsWith("\n---\n\n$body"))
    }

    @Test
    fun exportMarkdownPreservesCyrillicAndEscapesYamlSpecialCharacters() {
        val note = sampleNote(
            title = "План \"А\": шаг \\ 1\nвторая строка",
            content = "Привет, мир! Это тело заметки.",
            tags = listOf("проект", "важно: \"1\"", "   "),
            updatedAtMillis = 0L,
        )

        val md = NoteExportEngine.exportMarkdown(note)
        assertTrue(md.contains("title: \"План \\\"А\\\": шаг \\\\ 1\\nвторая строка\"\n"))
        assertTrue(md.contains("  - \"проект\"\n"))
        assertTrue(md.contains("  - \"важно: \\\"1\\\"\"\n"))
        assertFalse(md.contains("  - \"\""))
        assertTrue(md.contains("updated: \"\"\n"))
        assertTrue(md.endsWith("Привет, мир! Это тело заметки."))
    }

    @Test
    fun exportMarkdownFormatsEmptyTagsAsEmptyYamlArray() {
        val note = sampleNote(title = "Scratch", content = "Simple", tags = emptyList())
        val md = NoteExportEngine.exportMarkdown(note)
        assertTrue(md.contains("tags: []\n"))
    }

    // --- exportPlainText ---

    @Test
    fun exportPlainTextStripsMarkdownSyntaxAndPreservesReadableLines() {
        val content = listOf(
            "# Weekly Plan",
            "Intro with **bold**, *italic*, ~~old~~, `code`, and [Docs](https://example.com).",
            "- [x] Verify backup",
            "  - [ ] Send summary",
            "- First bullet",
            "2. Second step",
            "> A wise quote",
            "> [!TIP] Shortcut",
            "> Use quick search.",
            "```kotlin",
            "val answer = 42",
            "```",
            "| Name | Status |",
            "| --- | --- |",
            "| Alpha | Ready |",
            "---",
        ).joinToString("\n")

        val plain = NoteExportEngine.exportPlainText(sampleNote(title = "Summary", content = content))
        assertTrue(plain.startsWith("Summary\n\nWeekly Plan"))
        assertTrue(plain.contains("Intro with bold, italic, old, code, and Docs."))
        assertFalse(plain.contains("**bold**"))
        assertFalse(plain.contains("~~old~~"))
        assertFalse(plain.contains("```"))
        assertFalse(plain.contains("https://example.com"))
        assertTrue(plain.contains("[x] Verify backup"))
        assertTrue(plain.contains("  [ ] Send summary"))
        assertTrue(plain.contains("- First bullet"))
        assertTrue(plain.contains("2. Second step"))
        assertTrue(plain.contains("  A wise quote"))
        assertTrue(plain.contains("TIP: Shortcut"))
        assertTrue(plain.contains("val answer = 42"))
        assertTrue(plain.contains("Name | Status"))
        assertTrue(plain.contains("Alpha | Ready"))
    }

    @Test
    fun exportPlainTextHandlesBlankTitleAndEmptyBody() {
        assertEquals("", NoteExportEngine.exportPlainText(sampleNote(title = "   ", content = "")))
        assertEquals("Only Title", NoteExportEngine.exportPlainText(sampleNote(title = "Only Title", content = "")))
    }

    // --- exportHtml ---

    @Test
    fun exportHtmlEscapesScriptInjectionAcrossTitleTagsAndBlocks() {
        val xss = "<script>alert(1)</script>"
        val content = listOf(
            "# $xss",
            "Paragraph with $xss",
            "- [x] Task $xss",
            "> Quote $xss",
            "> [!WARN] Warn $xss",
            "> Body $xss",
            "```kotlin",
            xss,
            "```",
            "| Col $xss |",
            "| --- |",
            "| Cell $xss |",
        ).joinToString("\n")

        val html = NoteExportEngine.exportHtml(
            sampleNote(title = xss, content = content, tags = listOf(xss)),
        )
        assertFalse(html.contains("<script", ignoreCase = true))
        assertFalse(html.contains("</script>", ignoreCase = true))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertTrue(html.contains("default-src 'none'"))
        assertTrue(html.contains("style-src 'unsafe-inline'"))
    }

    @Test
    fun exportHtmlEscapesAttributeBreakoutImgOnerrorAndCodeLanguage() {
        val breakout = "\"><img src=x onerror=alert(1)>"
        val content = listOf(
            "Text $breakout and single 'quote' & amp",
            "```js$breakout",
            "console.log(1)",
            "```",
        ).joinToString("\n")

        val html = NoteExportEngine.exportHtml(
            sampleNote(title = breakout, content = content, tags = listOf(breakout)),
        )
        assertFalse(html.contains("<img", ignoreCase = true))
        assertTrue(html.contains("&quot;&gt;&lt;img src=x onerror=alert(1)&gt;"))
        assertTrue(html.contains("&#39;quote&#39; &amp; amp"))
        assertTrue(html.contains("class=\"language-jsimg\""))
    }

    @Test
    fun exportHtmlBlocksJavascriptAndUnsafeLinkSchemesWhileAllowingHttps() {
        val content = listOf(
            "[Bad1](javascript:alert(1))",
            "[Bad2](vbscript:msgbox(1))",
            "[Bad3](data:text/html,<script>alert(1)</script>)",
            "[Bad4](  JaVa\tScript:alert(1))",
            "[Good](https://example.com/a?x=1&y=2)",
            "[Mail](mailto:user@example.com)",
        ).joinToString("\n")

        val html = NoteExportEngine.exportHtml(sampleNote(title = "Links", content = content))
        assertFalse(html.contains("href=\"javascript:", ignoreCase = true))
        assertFalse(html.contains("href=\"vbscript:", ignoreCase = true))
        assertFalse(html.contains("href=\"data:", ignoreCase = true))
        assertFalse(html.contains("javascript:", ignoreCase = true))
        assertFalse(html.contains("<script", ignoreCase = true))
        assertTrue(html.contains("Bad1"))
        assertTrue(html.contains("<a href=\"https://example.com/a?x=1&amp;y=2\" rel=\"noopener noreferrer\">Good</a>"))
        assertTrue(html.contains("<a href=\"mailto:user@example.com\" rel=\"noopener noreferrer\">Mail</a>"))
    }

    @Test
    fun exportHtmlRendersAllMarkdownBlocksAndCyrillicContent() {
        val content = listOf(
            "# Заголовок один",
            "## Секция два",
            "### Подсекция три",
            "Обычный ***жирно-курсив***, **жирный**, *курсив*, ~~старый~~, `код`.",
            "- [ ] Открыто",
            "- [x] Готово",
            "- Пункт списка",
            "1. Первый",
            "> Цитата",
            "> [!NOTE] Заметка",
            "> Важный текст.",
            "> [!TIP] Совет",
            "> Попробуйте поиск.",
            "> [!WARN] Внимание",
            "> Необратимое действие.",
            "```kotlin",
            "val greeting = \"Привет\"",
            "```",
            "| Ключ | Значение |",
            "| --- | --- |",
            "| Имя | Тест |",
            "---",
        ).joinToString("\n")

        val html = NoteExportEngine.exportHtml(
            sampleNote(title = "Кириллица", content = content, tags = listOf("тег")),
        )
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertTrue(html.contains("<h1>Кириллица</h1>"))
        assertTrue(html.contains("<span class=\"tag\">тег</span>"))
        assertTrue(html.contains("<h1>Заголовок один</h1>"))
        assertTrue(html.contains("<h2>Секция два</h2>"))
        assertTrue(html.contains("<h3>Подсекция три</h3>"))
        assertTrue(html.contains("<strong><em>жирно-курсив</em></strong>"))
        assertTrue(html.contains("<strong>жирный</strong>"))
        assertTrue(html.contains("<em>курсив</em>"))
        assertTrue(html.contains("<del>старый</del>"))
        assertTrue(html.contains("<code>код</code>"))
        assertTrue(html.contains("<ul class=\"checklist\">"))
        assertTrue(html.contains("<input type=\"checkbox\" disabled>"))
        assertTrue(html.contains("<input type=\"checkbox\" disabled checked>"))
        assertTrue(html.contains("<ul>"))
        assertTrue(html.contains("<ol>"))
        assertTrue(html.contains("<blockquote>Цитата</blockquote>"))
        assertTrue(html.contains("callout-note"))
        assertTrue(html.contains("callout-tip"))
        assertTrue(html.contains("callout-warn"))
        assertTrue(html.contains("<pre><code class=\"language-kotlin\">val greeting = &quot;Привет&quot;</code></pre>"))
        assertTrue(html.contains("<table>"))
        assertTrue(html.contains("<th>Ключ</th><th>Значение</th>"))
        assertTrue(html.contains("<td>Имя</td><td>Тест</td>"))
        assertTrue(html.contains("<hr>"))
    }

    @Test
    fun exportHtmlHandlesDeeplyNestedInlineMarkersWithoutOverflow() {
        val tricky = "**".repeat(30) + "deep" + "**".repeat(30)
        val html = NoteExportEngine.exportHtml(sampleNote(title = "Stress", content = tricky))
        assertTrue(html.contains("deep"))
        assertTrue(html.contains("</html>"))
    }

    @Test
    fun exportHtmlProducesZeroExternalLinksOrScripts() {
        val html = NoteExportEngine.exportHtml(sampleNote(title = "Offline", content = "Plain note"))
        assertFalse(html.contains("<script", ignoreCase = true))
        assertFalse(html.contains("<link ", ignoreCase = true))
        assertFalse(html.contains("http://", ignoreCase = true))
        assertFalse(html.contains("https://", ignoreCase = true))
    }

    // --- exportZipBytes ---

    @Test
    fun exportZipBytesPacksUnlockedNotesWithMarkdownFrontmatter() {
        val notes = listOf(
            sampleNote(id = 1L, title = "Alpha", content = "Body A", tags = listOf("one")),
            sampleNote(id = 2L, title = "Beta", content = "Body B"),
        )
        val entries = unzipAll(NoteExportEngine.exportZipBytes(notes))
        assertEquals(2, entries.size)
        assertEquals("Alpha.md", entries[0].first)
        assertTrue(entries[0].second.contains("title: \"Alpha\""))
        assertTrue(entries[0].second.endsWith("Body A"))
        assertEquals("Beta.md", entries[1].first)
        assertTrue(entries[1].second.endsWith("Body B"))
    }

    @Test
    fun exportZipBytesDeduplicatesCollidingFilenamesCaseInsensitively() {
        val notes = listOf(
            sampleNote(id = 1L, title = "Meeting", content = "One"),
            sampleNote(id = 2L, title = "meeting", content = "Two"),
            sampleNote(id = 3L, title = "Meeting!", content = "Three"),
        )
        val entries = unzipAll(NoteExportEngine.exportZipBytes(notes))
        assertEquals(listOf("Meeting.md", "meeting-2.md", "Meeting-3.md"), entries.map { it.first })
        assertTrue(entries[0].second.endsWith("One"))
        assertTrue(entries[1].second.endsWith("Two"))
        assertTrue(entries[2].second.endsWith("Three"))
    }

    @Test
    fun exportZipBytesSkipsLockedAndEncryptedPayloadNotes() {
        val notes = listOf(
            sampleNote(id = 1L, title = "Public", content = "Safe text"),
            sampleNote(id = 2L, title = "Locked", content = "PHAR02ciphertext", isLocked = true),
            sampleNote(id = 3L, title = "Encrypted", content = "PHAR02secret", hasEncryptedPayload = true),
        )
        val entries = unzipAll(NoteExportEngine.exportZipBytes(notes))
        assertEquals(1, entries.size)
        assertEquals("Public.md", entries[0].first)
        assertFalse(entries[0].second.contains("PHAR02"))
    }

    @Test
    fun exportZipBytesPreservesCyrillicFilenamesAndUtf8Content() {
        val notes = listOf(
            sampleNote(id = 1L, title = "План недели", content = "Купить кофе и проверить почту", tags = listOf("личное")),
        )
        val entries = unzipAll(NoteExportEngine.exportZipBytes(notes))
        assertEquals(1, entries.size)
        assertEquals("План-недели.md", entries[0].first)
        assertTrue(entries[0].second.contains("Купить кофе и проверить почту"))
        assertTrue(entries[0].second.contains("\"личное\""))
    }

    @Test
    fun exportZipBytesProducesValidEmptyArchiveForEmptyOrLockedOnlyLists() {
        val emptyZip = NoteExportEngine.exportZipBytes(emptyList())
        assertTrue(emptyZip.isNotEmpty())
        ZipInputStream(ByteArrayInputStream(emptyZip)).use { zip ->
            assertNull(zip.nextEntry)
        }

        val lockedOnlyZip = NoteExportEngine.exportZipBytes(
            listOf(sampleNote(id = 1L, title = "Secret", content = "ciphertext", isLocked = true)),
        )
        assertTrue(unzipAll(lockedOnlyZip).isEmpty())
    }

    @Test
    fun exportZipBytesEnforcesNoteCountCap() {
        val many = (1..520).map { i -> sampleNote(id = i.toLong(), title = "Note $i", content = "c$i") }
        val entries = unzipAll(NoteExportEngine.exportZipBytes(many))
        assertEquals(NoteExportEngine.MAX_ZIP_NOTES, entries.size)
    }

    @Test
    fun exportZipBytesEnforcesMaxByteCap() {
        val largeChunk = "x".repeat(5 * 1024 * 1024)
        val notes = (1..5).map { i -> sampleNote(id = i.toLong(), title = "Big $i", content = largeChunk) }
        val entries = unzipAll(NoteExportEngine.exportZipBytes(notes))
        assertEquals(3, entries.size)
        val total = entries.sumOf { it.second.toByteArray(Charsets.UTF_8).size.toLong() }
        assertTrue(total <= NoteExportEngine.MAX_ZIP_BYTES)
    }

    // --- HTML Parity, XSS, Traversal & Honest Export Counts ---

    @Test
    fun exportHtmlSupportsEmphasisVariantsAndWordBoundarySafeUnderscores() {
        val content = "Mix ***star both***, ___under both___, __under bold__, _under italic_, snake_case_identifier, and foo_bar_baz."
        val html = NoteExportEngine.exportHtml(sampleNote(title = "Emphasis", content = content), Locale.ENGLISH)

        assertTrue(html.contains("<strong><em>star both</em></strong>"))
        assertTrue(html.contains("<strong><em>under both</em></strong>"))
        assertTrue(html.contains("<strong>under bold</strong>"))
        assertTrue(html.contains("<em>under italic</em>"))
        assertTrue(html.contains("snake_case_identifier"))
        assertTrue(html.contains("foo_bar_baz"))
        assertFalse(html.contains("<em>case</em>"))
        assertFalse(html.contains("<em>bar</em>"))

        val plain = NoteExportEngine.exportPlainText(sampleNote(title = "Emphasis", content = content))
        assertTrue(plain.contains("Mix star both, under both, under bold, under italic, snake_case_identifier, and foo_bar_baz."))
    }

    @Test
    fun exportHtmlRendersHeadingsH4ToH6TableAlignmentsAndRussianCallouts() {
        val content = listOf(
            "#### Level 4",
            "##### Level 5",
            "###### Level 6",
            "| Left | Center | Right | Default |",
            "| :--- | :---: | ---: | --- |",
            "| l | c | r | d |",
            "> [!NOTE]",
            "> Default note body",
            "> [!TIP]",
            "> Default tip body",
            "> [!WARNING]",
            "> Default warn body",
            "> [!NOTE] Custom",
            "> Keep custom title",
        ).joinToString("\n")

        val html = NoteExportEngine.exportHtml(
            sampleNote(title = "Parity", content = content),
            Locale.forLanguageTag("ru-RU"),
        )
        assertTrue(html.contains("<html lang=\"ru\">"))
        assertTrue(html.contains("<h4>Level 4</h4>"))
        assertTrue(html.contains("<h5>Level 5</h5>"))
        assertTrue(html.contains("<h6>Level 6</h6>"))
        assertTrue(html.contains("<th style=\"text-align: left;\">Left</th>"))
        assertTrue(html.contains("<th style=\"text-align: center;\">Center</th>"))
        assertTrue(html.contains("<th style=\"text-align: right;\">Right</th>"))
        assertTrue(html.contains("<th>Default</th>"))
        assertTrue(html.contains("<td style=\"text-align: left;\">l</td>"))
        assertTrue(html.contains("<td style=\"text-align: center;\">c</td>"))
        assertTrue(html.contains("<td style=\"text-align: right;\">r</td>"))
        assertTrue(html.contains("<td>d</td>"))
        assertTrue(html.contains("<div class=\"callout-title\">Заметка</div>"))
        assertTrue(html.contains("<div class=\"callout-title\">Совет</div>"))
        assertTrue(html.contains("<div class=\"callout-title\">Внимание</div>"))
        assertTrue(html.contains("<div class=\"callout-title\">Custom</div>"))
    }

    @Test
    fun exportHtmlEscapesSpecialCharsInTitlesTextAndUrlsAndRejectsUnsafeSchemes() {
        val rawSpecial = """A & B <tag> "quoted" 'single'"""
        val content = listOf(
            rawSpecial,
            "[Safe](https://example.com/search?q=1&p=2)",
            "[Http](http://example.org/item?x=1&y=2)",
            "[BadJs](javascript:alert('xss'))",
            "[BadData](data:text/html,<img src=x onerror=alert(1)>)",
            "[BadVbs](vbscript:msgbox(\"hi\"))",
        ).joinToString("\n")

        val html = NoteExportEngine.exportHtml(
            sampleNote(title = rawSpecial, content = content),
            Locale.ENGLISH,
        )
        val escapedSpecial = "A &amp; B &lt;tag&gt; &quot;quoted&quot; &#39;single&#39;"
        assertTrue(html.contains("<title>$escapedSpecial</title>"))
        assertTrue(html.contains("<h1>$escapedSpecial</h1>"))
        assertTrue(html.contains("<p>$escapedSpecial<br>"))
        assertTrue(html.contains("<a href=\"https://example.com/search?q=1&amp;p=2\" rel=\"noopener noreferrer\">Safe</a>"))
        assertTrue(html.contains("<a href=\"http://example.org/item?x=1&amp;y=2\" rel=\"noopener noreferrer\">Http</a>"))
        assertFalse(html.contains("href=\"javascript:", ignoreCase = true))
        assertFalse(html.contains("href=\"data:", ignoreCase = true))
        assertFalse(html.contains("href=\"vbscript:", ignoreCase = true))
        assertFalse(html.contains("<img", ignoreCase = true))
        assertTrue(html.contains("BadJs"))
        assertTrue(html.contains("BadData"))
        assertTrue(html.contains("BadVbs"))
    }

    @Test
    fun isSafeZipEntryNameRejectsTraversalSeparatorsAndControlChars() {
        val validNames = listOf("note.md", "План-недели.md", "Meeting_2026-Q4.md")
        for (name in validNames) {
            assertTrue("Expected safe entry name <$name>", NoteExportEngine.isSafeZipEntryName(name))
        }

        val invalidNames = listOf(
            "",
            "   ",
            ".",
            "..",
            ".hidden.md",
            "../escape.md",
            "a..b.md",
            "sub/note.md",
            "sub\\note.md",
            "bad\u0000.md",
            "bad\n.md",
            "bad\r.md",
            "bad\t.md",
            "bad\u001F.md",
            "bad\u007F.md",
        )
        for (name in invalidNames) {
            assertFalse("Expected unsafe entry name <$name>", NoteExportEngine.isSafeZipEntryName(name))
        }
    }

    @Test
    fun exportZipWithStatsAndCountExportableNotesReportHonestCounts() {
        val notes = listOf(
            sampleNote(id = 1L, title = "Normal", content = "Plain body"),
            sampleNote(id = 2L, title = "   ", content = ""),
            sampleNote(id = 3L, title = "Locked", content = "cipher", isLocked = true),
            sampleNote(id = 4L, title = "Encrypted", content = "cipher", hasEncryptedPayload = true),
            sampleNote(id = 5L, title = "Both", content = "cipher", isLocked = true, hasEncryptedPayload = true),
        )

        val keepEmpty = NoteExportEngine.exportZipWithStats(notes, skipEmptyNotes = false)
        assertEquals(notes.size, keepEmpty.totalInputCount)
        assertEquals(2, keepEmpty.exportedCount)
        assertEquals(2, keepEmpty.skippedLockedCount)
        assertEquals(1, keepEmpty.skippedEncryptedCount)
        assertEquals(0, keepEmpty.skippedEmptyCount)
        assertEquals(0, keepEmpty.skippedOverLimitCount)
        assertEquals(3, keepEmpty.skippedCount)
        assertEquals(notes.size, keepEmpty.exportedCount + keepEmpty.skippedCount)
        assertEquals(keepEmpty.exportedCount, NoteExportEngine.countExportableNotes(notes, skipEmptyNotes = false))
        assertEquals(keepEmpty.exportedCount, unzipAll(keepEmpty.bytes).size)

        val skipEmpty = NoteExportEngine.exportZipWithStats(notes, skipEmptyNotes = true)
        assertEquals(notes.size, skipEmpty.totalInputCount)
        assertEquals(1, skipEmpty.exportedCount)
        assertEquals(2, skipEmpty.skippedLockedCount)
        assertEquals(1, skipEmpty.skippedEncryptedCount)
        assertEquals(1, skipEmpty.skippedEmptyCount)
        assertEquals(0, skipEmpty.skippedOverLimitCount)
        assertEquals(4, skipEmpty.skippedCount)
        assertEquals(notes.size, skipEmpty.exportedCount + skipEmpty.skippedCount)
        assertEquals(skipEmpty.exportedCount, NoteExportEngine.countExportableNotes(notes, skipEmptyNotes = true))
        assertEquals(skipEmpty.exportedCount, unzipAll(skipEmpty.bytes).size)

        val overLimitNotes = (1..510).map { i -> sampleNote(id = i.toLong(), title = "N$i", content = "c$i") }
        val overLimit = NoteExportEngine.exportZipWithStats(overLimitNotes)
        assertEquals(NoteExportEngine.MAX_ZIP_NOTES, overLimit.exportedCount)
        assertEquals(10, overLimit.skippedOverLimitCount)
        assertEquals(overLimitNotes.size, overLimit.exportedCount + overLimit.skippedCount)
        assertEquals(NoteExportEngine.MAX_ZIP_NOTES, NoteExportEngine.countExportableNotes(overLimitNotes))
    }
}
