package team.pharos.notes

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.interop.PharosDeepLink
import team.pharos.notes.core.NoteFilterMode
import team.pharos.notes.core.NoteGraphEdge
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteLinkColorMode
import team.pharos.notes.core.NoteLinkColorPreset
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.export.NotePdfExporter
import team.pharos.notes.ui.GraphNodeHitTarget
import team.pharos.notes.ui.GraphViewportTransform
import team.pharos.notes.ui.MAX_GRAPH_SCALE
import team.pharos.notes.ui.MIN_GRAPH_SCALE
import team.pharos.notes.ui.MIN_NODE_TOUCH_TARGET_DP
import team.pharos.notes.ui.NotesTopOverlay
import team.pharos.notes.ui.PharosNotesTab
import team.pharos.notes.ui.buildIncomingNoteDraft
import team.pharos.notes.ui.buildNoteTemplates
import team.pharos.notes.ui.buildRevisionPreviewSnippet
import team.pharos.notes.ui.buildRevisionRowKeys
import team.pharos.notes.ui.canRestoreRevision
import team.pharos.notes.ui.computeNextGraphTransform
import team.pharos.notes.ui.computeRevisionDiffSummary
import team.pharos.notes.ui.extractFirstPreviewLine
import team.pharos.notes.ui.findHitGraphEdge
import team.pharos.notes.ui.findHitGraphNode
import team.pharos.notes.ui.formatLinkColorModeLabel
import team.pharos.notes.ui.formatLinkPreviewText
import team.pharos.notes.ui.formatRevisionDiffSummary
import team.pharos.notes.ui.formatRevisionTimestamp
import team.pharos.notes.ui.formatSignedDelta
import team.pharos.notes.ui.formatTemplateCardSummary
import team.pharos.notes.ui.iconForTemplate
import team.pharos.notes.ui.isBlankOrphanDraft
import team.pharos.notes.ui.isProtectedRevisionPayload
import team.pharos.notes.ui.normalizeGraphNodeLabel
import team.pharos.notes.ui.pointToSegmentDistance
import team.pharos.notes.ui.resolveGraphEdgeDirectionColorArgb
import team.pharos.notes.ui.resolveNotesTopOverlay
import team.pharos.notes.ui.resolveTabTransitionFilterMode
import team.pharos.notes.ui.sanitizeExpandedRevisionText
import team.pharos.notes.ui.sanitizeOutgoingInteropParam
import team.pharos.notes.ui.sortRevisionsNewestFirst

class NotesGraphExportInteropWave14Test {

    // -------------------------------------------------------------------------
    // 1. Graph & Backlinks helpers + static guards
    // -------------------------------------------------------------------------

    @Test
    fun graphTransformAndHitTesting_enforce48dpTouchTargetClampingAndTieBreaking() {
        assertEquals(48f, MIN_NODE_TOUCH_TARGET_DP, 0.001f)

        val initial = GraphViewportTransform()
        assertFalse(initial.isTransformed)

        // Zoom clamping at upper and lower bounds + pan clamping.
        val zoomedIn = computeNextGraphTransform(
            current = initial,
            viewportWidth = 400f,
            viewportHeight = 300f,
            centroidX = 200f,
            centroidY = 150f,
            panDeltaX = 10_000f,
            panDeltaY = -10_000f,
            zoomFactor = 10f,
        )
        assertEquals(MAX_GRAPH_SCALE, zoomedIn.scale, 0.001f)
        assertTrue(zoomedIn.isTransformed)
        assertTrue(zoomedIn.panX <= 400f * MAX_GRAPH_SCALE * 0.75f + 0.01f)
        assertTrue(zoomedIn.panY >= -(300f * MAX_GRAPH_SCALE * 0.75f + 0.01f))

        val zoomedOut = computeNextGraphTransform(
            current = initial,
            viewportWidth = 400f,
            viewportHeight = 300f,
            centroidX = 200f,
            centroidY = 150f,
            panDeltaX = 0f,
            panDeltaY = 0f,
            zoomFactor = 0.05f,
        )
        assertEquals(MIN_GRAPH_SCALE, zoomedOut.scale, 0.001f)

        // NaN / invalid viewport or zoomFactor must leave transform finite and safe.
        val afterNaN = computeNextGraphTransform(
            current = zoomedIn,
            viewportWidth = 400f,
            viewportHeight = 300f,
            centroidX = Float.NaN,
            centroidY = 150f,
            panDeltaX = 10f,
            panDeltaY = 10f,
            zoomFactor = 1.2f,
        )
        assertEquals(zoomedIn, afterNaN)

        // Tiny visual node (radius 6px) must still register taps within 24px (48dp touch diameter at 1x density).
        val tinyNode = GraphNodeHitTarget(noteId = 7L, graphX = 200f, graphY = 150f, radiusPx = 6f)
        assertEquals(
            7L,
            findHitGraphNode(
                nodes = listOf(tinyNode),
                tapScreenX = 223f,
                tapScreenY = 150f,
                viewportWidth = 400f,
                viewportHeight = 300f,
                transform = GraphViewportTransform(scale = 0.6f),
                hitPaddingPx = 4f,
                minScreenTouchRadiusPx = 24f,
            ),
        )
        assertNull(
            findHitGraphNode(
                nodes = listOf(tinyNode),
                tapScreenX = 230f,
                tapScreenY = 150f,
                viewportWidth = 400f,
                viewportHeight = 300f,
                transform = GraphViewportTransform(scale = 0.6f),
                hitPaddingPx = 4f,
                minScreenTouchRadiusPx = 24f,
            ),
        )

        // Deterministic tie-breaking: equidistant nodes resolve to smaller noteId.
        val pair = listOf(
            GraphNodeHitTarget(noteId = 20L, graphX = 190f, graphY = 150f, radiusPx = 10f),
            GraphNodeHitTarget(noteId = 10L, graphX = 210f, graphY = 150f, radiusPx = 10f),
        )
        assertEquals(
            10L,
            findHitGraphNode(
                nodes = pair,
                tapScreenX = 200f,
                tapScreenY = 150f,
                viewportWidth = 400f,
                viewportHeight = 300f,
                transform = initial,
                hitPaddingPx = 8f,
                minScreenTouchRadiusPx = 24f,
            ),
        )

        // Edge hit-testing skips self-loops and finds nearest segment within tolerance.
        val targetsById = mapOf(
            1L to GraphNodeHitTarget(1L, 100f, 150f, 10f),
            2L to GraphNodeHitTarget(2L, 300f, 150f, 10f),
        )
        val selfLoop = NoteGraphEdge(fromNoteId = 1L, toNoteId = 1L)
        val linkEdge = NoteGraphEdge(fromNoteId = 1L, toNoteId = 2L)
        assertEquals(
            linkEdge,
            findHitGraphEdge(
                edges = listOf(selfLoop, linkEdge),
                nodeTargetsById = targetsById,
                tapScreenX = 200f,
                tapScreenY = 165f,
                viewportWidth = 400f,
                viewportHeight = 300f,
                transform = initial,
                tolerancePx = 24f,
            ),
        )
        assertNull(
            findHitGraphEdge(
                edges = listOf(selfLoop, linkEdge),
                nodeTargetsById = targetsById,
                tapScreenX = 200f,
                tapScreenY = 210f,
                viewportWidth = 400f,
                viewportHeight = 300f,
                transform = initial,
                tolerancePx = 24f,
            ),
        )
        assertEquals(5f, pointToSegmentDistance(5f, 5f, 0f, 0f, 10f, 0f), 0.001f)
        assertTrue(pointToSegmentDistance(Float.NaN, 0f, 0f, 0f, 10f, 0f).isInfinite())
    }

    @Test
    fun graphLabelsDirectionColorsAndPreviewUnwrapping_formatHumanCopyCleanly() {
        val edgePairs = setOf(1L to 2L, 2L to 1L, 1L to 3L, 4L to 1L)
        assertEquals(
            NoteLinkColorPreset.SLATE.colorArgb,
            resolveGraphEdgeDirectionColorArgb(1L, 2L, activeNoteId = null, edgePairs = edgePairs),
        )
        assertEquals(
            NoteLinkColorPreset.TEAL.colorArgb,
            resolveGraphEdgeDirectionColorArgb(1L, 2L, activeNoteId = 1L, edgePairs = edgePairs),
        )
        assertEquals(
            NoteLinkColorPreset.AMBER.colorArgb,
            resolveGraphEdgeDirectionColorArgb(1L, 3L, activeNoteId = 1L, edgePairs = edgePairs),
        )
        assertEquals(
            NoteLinkColorPreset.COBALT.colorArgb,
            resolveGraphEdgeDirectionColorArgb(4L, 1L, activeNoteId = 1L, edgePairs = edgePairs),
        )
        assertEquals(0, resolveGraphEdgeDirectionColorArgb(1L, 1L, activeNoteId = 1L, edgePairs = edgePairs))
        assertEquals(0, resolveGraphEdgeDirectionColorArgb(3L, 4L, activeNoteId = 1L, edgePairs = edgePairs))

        assertEquals("Авто", formatLinkColorModeLabel(NoteLinkColorMode.CUSTOM_OR_TAG, isRussian = true))
        assertEquals("Auto", formatLinkColorModeLabel(NoteLinkColorMode.CUSTOM_OR_TAG, isRussian = false))
        assertEquals("По тегу", formatLinkColorModeLabel(NoteLinkColorMode.BY_TAG, isRussian = true))
        assertEquals("By tag", formatLinkColorModeLabel(NoteLinkColorMode.BY_TAG, isRussian = false))
        assertEquals("По блокноту", formatLinkColorModeLabel(NoteLinkColorMode.BY_NOTEBOOK, isRussian = true))
        assertEquals("By notebook", formatLinkColorModeLabel(NoteLinkColorMode.BY_NOTEBOOK, isRussian = false))
        assertEquals("Направление", formatLinkColorModeLabel(NoteLinkColorMode.DIRECTION, isRussian = true))
        assertEquals("Direction", formatLinkColorModeLabel(NoteLinkColorMode.DIRECTION, isRussian = false))

        assertEquals("Без названия", normalizeGraphNodeLabel("  \n\t ", untitledFallback = "Без названия"))
        val truncatedLabel = normalizeGraphNodeLabel("  Очень   длинное\tназвание заметки  ", untitledFallback = "Fallback", maxChars = 16)
        assertTrue(truncatedLabel.length <= 16)
        assertTrue(truncatedLabel.endsWith("…"))

        assertEquals(
            "См. План релизов и Заметки",
            formatLinkPreviewText("См. [[Roadmap 2026|План релизов]] и [[Заметки]]"),
        )
        assertNull(formatLinkPreviewText("   \u0000\t "))

        val md = """
            ```kotlin
            val hidden = "inside fence"
            ```
            ---
            - [x] Проверить [[Архитектура|схему связей]]
        """.trimIndent()
        assertEquals("Проверить схему связей", extractFirstPreviewLine(md))
    }

    @Test
    fun staticGuards_backlinksAndGraphEnforceCopyStableKeysTouchTargetsAndZeroJargon() {
        val raw = resolveUiSourceFile("BacklinksAndGraphScreen.kt").readText(StandardCharsets.UTF_8)
        val code = stripCommentsAndStrings(raw)

        // No "Вики-ссылка" / "Wikilink" in UI strings or primary graph string resources.
        val forbiddenCopy = listOf(
            Regex("""Вики-ссылк""", RegexOption.IGNORE_CASE),
            Regex("""\bWikilink""", RegexOption.IGNORE_CASE),
            Regex("""Safe\s+Rust""", RegexOption.IGNORE_CASE),
            Regex("""\bWasm\b""", RegexOption.IGNORE_CASE),
        )
        for (pattern in forbiddenCopy) {
            assertFalse(
                "BacklinksAndGraphScreen.kt must not contain '${pattern.pattern}' in user-facing strings",
                pattern.containsMatchIn(extractStringLiterals(raw)),
            )
        }
        val enGraphStrings = readStringResourcesMatching("src/main/res/values/strings.xml", "notes_graph_")
        val ruGraphStrings = readStringResourcesMatching("src/main/res/values-ru/strings.xml", "notes_graph_")
        assertTrue("Expected EN notes_graph_* strings", enGraphStrings.isNotEmpty())
        assertTrue("Expected RU notes_graph_* strings", ruGraphStrings.isNotEmpty())
        for (text in enGraphStrings + ruGraphStrings) {
            for (pattern in forbiddenCopy) {
                assertFalse(
                    "Graph string resource must not contain '${pattern.pattern}': $text",
                    pattern.containsMatchIn(text),
                )
            }
        }

        // LazyColumn must supply stable key and contentType on every item(...) call.
        val lazyColumnIdx = code.indexOf("LazyColumn(")
        assertTrue("BacklinksAndGraphScreen.kt must use LazyColumn", lazyColumnIdx >= 0)
        val lazyBody = extractTrailingLambdaAfterCall(code, "LazyColumn")
        assertTrue("BacklinksAndGraphScreen.kt LazyColumn body must be non-empty", lazyBody.isNotEmpty())
        val itemCalls = Regex("""\bitem\s*\(([^)]*)\)""").findAll(lazyBody).toList()
        assertTrue("BacklinksAndGraphScreen.kt LazyColumn must declare item(...) slots", itemCalls.size >= 3)
        for (call in itemCalls) {
            val args = call.groupValues[1]
            assertTrue("LazyColumn item($args) must define a stable key", args.contains("key ="))
            assertTrue("LazyColumn item($args) must define a contentType", args.contains("contentType ="))
        }

        // >= 48.dp effective touch target in graph canvas and controls.
        assertTrue("BacklinksAndGraphScreen.kt must define 48.dp MinNodeTouchDiameter", code.contains("48.dp"))
        assertTrue("BacklinksAndGraphScreen.kt must use PharosSpacing.minTouchTarget", code.contains("PharosSpacing.minTouchTarget"))

        // Zero deprecated non-AutoMirrored arrow/open icons.
        for (deprecatedIcon in listOf("Icons.Rounded.ArrowBack", "Icons.Rounded.ArrowForward", "Icons.Rounded.OpenInNew")) {
            assertFalse("BacklinksAndGraphScreen.kt must not use deprecated $deprecatedIcon", raw.contains(deprecatedIcon))
        }
    }

    // -------------------------------------------------------------------------
    // 2. Revisions & Templates helpers + static guards
    // -------------------------------------------------------------------------

    @Test
    fun templatesAndRevisionHelpers_formatCleanSummariesGuardLockedAndComputeDiffs() {
        val fixedDate = LocalDate.of(2026, 4, 15)
        val ruTemplates = buildNoteTemplates(isRussian = true, today = fixedDate)
        val enTemplates = buildNoteTemplates(isRussian = false, today = fixedDate)
        assertEquals(6, ruTemplates.size)
        assertEquals(6, enTemplates.size)
        assertEquals(ruTemplates.size, ruTemplates.map { it.id }.toSet().size)

        for (spec in ruTemplates) {
            assertFalse("RU template defaultTitle must not contain Markdown", spec.defaultTitle.contains("Markdown", ignoreCase = true))
            val summary = formatTemplateCardSummary(spec.markdownBody, isRussian = true)
            assertTrue(summary.isNotBlank())
            assertFalse("RU template summary must not contain Markdown", summary.contains("Markdown", ignoreCase = true))
        }
        for (spec in enTemplates) {
            assertFalse("EN template defaultTitle must not contain Markdown", spec.defaultTitle.contains("Markdown", ignoreCase = true))
            val summary = formatTemplateCardSummary(spec.markdownBody, isRussian = false)
            assertTrue(summary.isNotBlank())
            assertFalse("EN template summary must not contain Markdown", summary.contains("Markdown", ignoreCase = true))
        }

        assertEquals(Icons.AutoMirrored.Rounded.MenuBook, iconForTemplate("reading_notes"))
        assertEquals(Icons.AutoMirrored.Rounded.TextSnippet, iconForTemplate("project_brief"))
        assertEquals(Icons.AutoMirrored.Rounded.TextSnippet, iconForTemplate("unknown_fallback"))

        assertEquals("Текст", formatTemplateCardSummary("   ", isRussian = true))
        assertEquals("Text", formatTemplateCardSummary("   ", isRussian = false))
        assertEquals("Чек-лист · 1 раздел", formatTemplateCardSummary("## Дела\n- [ ] Один", isRussian = true))
        assertEquals("Structured note · table", formatTemplateCardSummary("## Plan\n| A | B |\n| --- | --- |\n| 1 | 2 |", isRussian = false))
        assertEquals(
            "Текст",
            formatTemplateCardSummary("```\n## Not a heading\n| a | b |\n| --- | --- |\n```", isRussian = true),
        )

        // Revisions sorting & guaranteed-unique keys.
        val revOld = NoteRevision(id = 2L, noteId = 1L, title = "Old", contentMarkdown = "one two", createdAtMillis = 1000L)
        val revNew = NoteRevision(id = 5L, noteId = 1L, title = "New", contentMarkdown = "one two three four", createdAtMillis = 2000L)
        val revTieHigherId = NoteRevision(id = 6L, noteId = 1L, title = "Tie", contentMarkdown = "a", createdAtMillis = 2000L)
        val sorted = sortRevisionsNewestFirst(listOf(revOld, revNew, revTieHigherId))
        assertEquals(listOf(6L, 5L, 2L), sorted.map { it.id })

        val dupKeys = buildRevisionRowKeys(
            listOf(
                revNew,
                revNew.copy(),
                NoteRevision(id = 0L, noteId = 1L, title = "U1", contentMarkdown = "x", createdAtMillis = 3000L),
                NoteRevision(id = 0L, noteId = 1L, title = "U2", contentMarkdown = "y", createdAtMillis = 3000L),
            ),
        )
        assertEquals(4, dupKeys.toSet().size)

        // Protected payload & empty revision guards.
        assertTrue(isProtectedRevisionPayload("PHAR02ciphertextPayload"))
        assertTrue(isProtectedRevisionPayload("  ATEL01legacyCiphertext"))
        assertTrue(isProtectedRevisionPayload("binary\u0000data"))
        assertFalse(isProtectedRevisionPayload("Обычный текст заметки"))
        assertFalse(isProtectedRevisionPayload(""))

        val protectedRev = NoteRevision(id = 10L, noteId = 1L, title = "Vault", contentMarkdown = "PHAR02secret", createdAtMillis = 5000L)
        val blankRev = NoteRevision(id = 11L, noteId = 1L, title = "  ", contentMarkdown = " \n ", createdAtMillis = 5000L)
        assertFalse(canRestoreRevision(protectedRev, isNoteLocked = false))
        assertFalse(canRestoreRevision(blankRev, isNoteLocked = false))
        assertFalse(canRestoreRevision(revNew, isNoteLocked = true))
        assertTrue(canRestoreRevision(revNew, isNoteLocked = false))

        // Diff summary & preview snippet sanitization.
        val diff = computeRevisionDiffSummary(revNew, currentWordCount = 2)
        assertEquals(4, diff.revisionWordCount)
        assertEquals(2, diff.wordDelta)
        assertEquals("+2", formatSignedDelta(2))
        assertEquals("-3", formatSignedDelta(-3))
        assertEquals("0", formatSignedDelta(0))
        assertTrue(formatRevisionDiffSummary(diff, isRussian = true).contains("+2"))
        assertTrue(formatRevisionDiffSummary(diff, isRussian = false).contains("+2"))

        val protectedDiff = computeRevisionDiffSummary(protectedRev, currentWordCount = 10)
        assertTrue(protectedDiff.isProtectedPayload)
        assertEquals(0, protectedDiff.revisionWordCount)
        assertEquals("" to false, buildRevisionPreviewSnippet("PHAR02secret"))
        assertEquals("", sanitizeExpandedRevisionText("PHAR02secret"))

        val (snippet, truncated) = buildRevisionPreviewSnippet(
            "Первая строка\u0007\n\n\n\nВторая строка с длинным продолжением для обрезки",
            maxChars = 28,
        )
        assertTrue(truncated)
        assertFalse(snippet.contains('\u0007'))
        assertTrue(snippet.length <= 28)
        assertTrue(snippet.endsWith("…"))

        // Timestamp formatting: today, yesterday, same-year, previous-year, unknown.
        val zone = ZoneOffset.UTC
        val nowMillis = Instant.parse("2026-06-15T14:30:00Z").toEpochMilli()
        val todayMillis = Instant.parse("2026-06-15T09:15:00Z").toEpochMilli()
        val yesterdayMillis = Instant.parse("2026-06-14T18:45:00Z").toEpochMilli()
        val prevYearMillis = Instant.parse("2025-03-10T08:00:00Z").toEpochMilli()
        val en = Locale.ENGLISH

        assertEquals(
            "Today, 09:15",
            formatRevisionTimestamp(todayMillis, nowMillis, zone, en, true, "Today, %1\$s", "Yesterday, %1\$s", "Unknown"),
        )
        assertEquals(
            "Yesterday, 18:45",
            formatRevisionTimestamp(yesterdayMillis, nowMillis, zone, en, true, "Today, %1\$s", "Yesterday, %1\$s", "Unknown"),
        )
        assertTrue(
            formatRevisionTimestamp(prevYearMillis, nowMillis, zone, en, true, "Today, %1\$s", "Yesterday, %1\$s", "Unknown")
                .contains("2025"),
        )
        assertEquals(
            "Unknown",
            formatRevisionTimestamp(0L, nowMillis, zone, en, true, "Today, %1\$s", "Yesterday, %1\$s", "Unknown"),
        )
    }

    @Test
    fun staticGuards_revisionsAndTemplatesEnforceAutoMirroredIconsCopyAndRestoreConfirmDialog() {
        val tplRaw = resolveUiSourceFile("NoteTemplatesSheet.kt").readText(StandardCharsets.UTF_8)
        val tplCode = stripCommentsAndStrings(tplRaw)
        val revRaw = resolveUiSourceFile("RevisionHistorySheet.kt").readText(StandardCharsets.UTF_8)
        val revCode = stripCommentsAndStrings(revRaw)

        // AutoMirrored icons required; deprecated non-AutoMirrored icons forbidden.
        assertTrue(
            "NoteTemplatesSheet.kt must import and use Icons.AutoMirrored.Rounded.MenuBook",
            tplRaw.contains("Icons.AutoMirrored.Rounded.MenuBook"),
        )
        assertTrue(
            "NoteTemplatesSheet.kt must import and use Icons.AutoMirrored.Rounded.TextSnippet",
            tplRaw.contains("Icons.AutoMirrored.Rounded.TextSnippet"),
        )
        val deprecatedIcons = listOf(
            "Icons.Rounded.MenuBook",
            "Icons.Rounded.TextSnippet",
            "Icons.Rounded.ArrowBack",
            "Icons.Rounded.ArrowForward",
            "Icons.Rounded.OpenInNew",
            "Icons.Rounded.FormatListBulleted",
        )
        for (icon in deprecatedIcons) {
            assertFalse("NoteTemplatesSheet.kt must not use deprecated $icon", tplRaw.contains(icon))
            assertFalse("RevisionHistorySheet.kt must not use deprecated $icon", revRaw.contains(icon))
        }

        // Zero "Markdown" jargon in primary template cards (code literals + EN/RU strings.xml).
        assertFalse(
            "NoteTemplatesSheet.kt UI literals must not contain Markdown jargon",
            extractStringLiterals(tplRaw).contains("Markdown", ignoreCase = true),
        )
        val enTemplateStrings = readStringResourcesMatching("src/main/res/values/strings.xml", "notes_templates_")
        val ruTemplateStrings = readStringResourcesMatching("src/main/res/values-ru/strings.xml", "notes_templates_")
        assertTrue("Expected EN notes_templates_* strings", enTemplateStrings.isNotEmpty())
        assertTrue("Expected RU notes_templates_* strings", ruTemplateStrings.isNotEmpty())
        for (text in enTemplateStrings + ruTemplateStrings) {
            assertFalse("Template string must not contain Markdown jargon: $text", text.contains("Markdown", ignoreCase = true))
        }

        // Stable LazyColumn keys & >= 48.dp touch targets in both sheets.
        assertTrue("NoteTemplatesSheet.kt must use stable LazyColumn keys", tplCode.contains("key =") && tplCode.contains("contentType ="))
        assertTrue("RevisionHistorySheet.kt must use stable LazyColumn keys", revCode.contains("key =") && revCode.contains("contentType ="))
        assertTrue("NoteTemplatesSheet.kt must use PharosSpacing.minTouchTarget", tplCode.contains("PharosSpacing.minTouchTarget"))
        assertTrue("RevisionHistorySheet.kt must use PharosSpacing.minTouchTarget", revCode.contains("PharosSpacing.minTouchTarget"))

        // Restore confirmation dialog guard in RevisionHistorySheet.kt.
        assertTrue("RevisionHistorySheet.kt must define RestoreRevisionConfirmDialog", revCode.contains("fun RestoreRevisionConfirmDialog("))
        val dialogBody = extractFunctionBody(revCode, "RestoreRevisionConfirmDialog")
        assertTrue("RestoreRevisionConfirmDialog must wrap AlertDialog", dialogBody.contains("AlertDialog("))
        assertTrue(
            "RevisionHistorySheetContent must route restore through pendingRestore and RestoreRevisionConfirmDialog",
            revCode.contains("pendingRestore = revision") &&
                revCode.contains("RestoreRevisionConfirmDialog(") &&
                revCode.contains("restoreSubmitted") &&
                revCode.contains("canRestoreRevision(target, isNoteLocked = isLocked)"),
        )
    }

    // -------------------------------------------------------------------------
    // 3. Export Engine security, UTF-8/Cyrillic, locked refusal, filenames & IO
    // -------------------------------------------------------------------------

    @Test
    fun exportEngine_escapesHtmlXssAndRejectsUnsafeSchemesAcrossFormats() {
        assertEquals(
            "&amp;&lt;&gt;&quot;&#39;",
            NoteExportEngine.escapeHtml("&<>\"'\u0000\u202E"),
        )

        val unsafeUris = listOf(
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "  JaVa\tScript:alert(1)",
            "java\u0000script:alert(1)",
            "java\u200Bscript:alert(1)",
            "vbscript:msgbox(1)",
            "data:text/html,<script>alert(1)</script>",
            "file:///etc/passwd",
            "content://com.android.contacts/data",
            "intent://scan/#Intent;end",
            "blob:https://example.com/123",
            "about:blank",
            "//evil.example/payload",
            "https://user@evil.example/path",
            "https://example.com/\"onclick=\"alert(1)",
            "https://example.com/" + "a".repeat(NoteExportEngine.MAX_EXPORT_URI_LENGTH),
        )
        for (uri in unsafeUris) {
            assertNull("Unsafe URI must be rejected: $uri", NoteExportEngine.sanitizeExportUri(uri))
            assertFalse("isSafeExportUri must be false: $uri", NoteExportEngine.isSafeExportUri(uri))
        }

        val safeUris = listOf(
            "https://example.com/docs?q=1&p=2",
            "http://example.org:8080/item",
            "mailto:support@example.com",
            "tel:+79991234567",
            "#раздел-1",
            "#overview_2",
        )
        for (uri in safeUris) {
            assertEquals("Safe URI must survive: $uri", uri, NoteExportEngine.sanitizeExportUri(uri))
            assertTrue("isSafeExportUri must be true: $uri", NoteExportEngine.isSafeExportUri(uri))
        }

        val maliciousBody = listOf(
            "[JS](javascript:alert(1))",
            "[VBS](vbscript:msgbox(1))",
            "[DATA](data:text/html,<img src=x onerror=alert(1)>)",
            "[FILE](file:///etc/passwd)",
            "![IMG](javascript:alert(2))",
            "![SAFEIMG](https://example.com/pic.png)",
            "<javascript:alert(3)>",
            "[ref]: file:///secret.txt",
            "`[inline-code](javascript:stay)`",
            "```md",
            "[fenced](javascript:stay)",
            "```",
            "[OK](https://example.com/a?x=1&y=2)",
        ).joinToString("\n")

        val note = sampleNote(
            title = """<script>alert("x")</script>'&""",
            content = maliciousBody,
            tags = listOf("<img src=x onerror=alert(1)>"),
        )

        val html = NoteExportEngine.exportHtml(note, Locale.forLanguageTag("ru-RU"))
        assertTrue(html.contains("<meta charset=\"utf-8\">"))
        assertTrue(html.contains("default-src 'none'"))
        assertTrue(html.contains("base-uri 'none'"))
        assertTrue(html.contains("form-action 'none'"))
        assertFalse(html.contains("<script", ignoreCase = true))
        assertFalse(html.contains("<img", ignoreCase = true))
        assertFalse(html.contains("href=\"javascript:", ignoreCase = true))
        assertFalse(html.contains("href=\"vbscript:", ignoreCase = true))
        assertFalse(html.contains("href=\"data:", ignoreCase = true))
        assertFalse(html.contains("href=\"file:", ignoreCase = true))
        assertFalse("Balanced data-URI parsing must not leak trailing >)", html.contains("&gt;)"))
        assertTrue(html.contains("<a href=\"https://example.com/a?x=1&amp;y=2\" rel=\"noopener noreferrer\">OK</a>"))

        val md = NoteExportEngine.exportMarkdown(note)
        assertFalse(md.contains("javascript:alert(", ignoreCase = true))
        assertFalse(md.contains("(vbscript:", ignoreCase = true))
        assertFalse(md.contains("(data:", ignoreCase = true))
        assertFalse(md.contains("(file:", ignoreCase = true))
        assertFalse(md.contains("[ref]: file:///secret.txt"))
        assertFalse(md.contains("<javascript:alert(3)>"))
        assertTrue("Inline code span must stay untouched in Markdown", md.contains("`[inline-code](javascript:stay)`"))
        assertTrue("Fenced code block must stay untouched in Markdown", md.contains("[fenced](javascript:stay)"))
        assertTrue(md.contains("[OK](https://example.com/a?x=1&y=2)"))
    }

    @Test
    fun exportEngine_preservesCyrillicUtf8NfcAndRefusesLockedOrEncryptedPlaintextExport() {
        // Decomposed Cyrillic ("е" + U+0308 -> "ё", "и" + U+0306 -> "й").
        val decomposed = "Е\u0308лка и и\u0306огурт\u0000\u202E"
        val normalized = NoteExportEngine.sanitizeExportText(decomposed)
        assertEquals("Ёлка и йогурт", normalized)

        val cyrNote = sampleNote(
            title = "Е\u0308жедневный отче\u0308т",
            content = "Привет, мир! Строка с и\u0306 и е\u0308.",
            tags = listOf("личное"),
        )
        val html = NoteExportEngine.exportHtml(cyrNote, Locale.forLanguageTag("ru-RU"))
        assertTrue(html.contains("Ёжедневный отчёт"))
        assertTrue(html.contains("Привет, мир! Строка с й и ё."))

        val md = NoteExportEngine.exportMarkdown(cyrNote)
        assertTrue(md.contains("Ёжедневный отчёт"))
        assertTrue(md.contains("Строка с й и ё."))

        val plain = NoteExportEngine.exportPlainText(cyrNote)
        assertTrue(plain.contains("Ёжедневный отчёт"))
        assertTrue(plain.contains("Строка с й и ё."))

        // PDF pure-JVM UTF-8/Cyrillic helpers.
        assertEquals("Привет\n    мир", NotePdfExporter.sanitizePdfText("Привет\r\n\tмир\u0000"))
        val wrapped = NotePdfExporter.wrapPdfLine(
            text = "  Привет длинноеслово",
            maxWidth = 80f,
            measureWidth = { s -> s.length * 10f },
        )
        assertTrue(wrapped.first().startsWith("  "))
        assertTrue(wrapped.all { it.length <= 8 })

        // Combining mark + surrogate pair must not split in capPdfText.
        val musicalPair = "\uD834\uDD1E"
        val cappedSurrogate = NotePdfExporter.capPdfText("ab${musicalPair}cd", maxChars = 5)
        assertFalse(cappedSurrogate.any { Character.isHighSurrogate(it) } && !cappedSurrogate.any { Character.isLowSurrogate(it) })

        // Locked & encrypted note refusal across all export formats.
        val lockedNote = sampleNote(
            title = "Сейф",
            content = "PHAR02_RAW_CIPHERTEXT_MUST_NOT_LEAK",
            isLocked = true,
        )
        val encryptedNote = sampleNote(
            title = "Шифр",
            content = "PHAR02_ENCRYPTED_PAYLOAD",
            hasEncryptedPayload = true,
        )
        assertFalse(NoteExportEngine.canExportWithoutDecryption(lockedNote))
        assertFalse(NoteExportEngine.canExportWithoutDecryption(encryptedNote))

        for (protectedNote in listOf(lockedNote, encryptedNote)) {
            assertThrowsIllegalState { NoteExportEngine.exportMarkdown(protectedNote) }
            assertThrowsIllegalState { NoteExportEngine.exportPlainText(protectedNote) }
            assertThrowsIllegalState { NoteExportEngine.exportHtml(protectedNote) }

            val pdfOut = ByteArrayOutputStream()
            val pdfResult = NotePdfExporter.writeNotePdf(protectedNote, pdfOut)
            assertTrue("Locked/encrypted PDF export must return failure", pdfResult.isFailure)
            assertTrue(pdfResult.exceptionOrNull() is IllegalStateException)
            assertEquals("Locked/encrypted PDF refusal must write zero bytes", 0, pdfOut.size())
        }

        // Explicit decrypted content is allowed and never reads ciphertext from note.contentMarkdown.
        val unlockedHtml = NoteExportEngine.exportHtml(lockedNote, Locale.ENGLISH, decryptedContent = "Decrypted body")
        assertTrue(unlockedHtml.contains("Decrypted body"))
        assertFalse(unlockedHtml.contains("PHAR02_RAW_CIPHERTEXT_MUST_NOT_LEAK"))
        val unlockedMd = NoteExportEngine.exportMarkdown(encryptedNote, decryptedContent = "Clean markdown")
        assertTrue(unlockedMd.contains("Clean markdown"))
        assertFalse(unlockedMd.contains("PHAR02_ENCRYPTED_PAYLOAD"))
    }

    @Test
    fun exportEngine_sanitizesTraversalReservedFilenamesAndAtomicIoLeavesZeroTempFiles() {
        // Traversal, Windows reserved chars, bidi RTLO, and Windows reserved device names.
        val nasty = "../../CON:<>|?*\u202Etxt"
        val safeStem = NoteExportEngine.sanitizeFileName(nasty)
        assertFalse(safeStem.contains(".."))
        assertFalse(safeStem.contains('/'))
        assertFalse(safeStem.contains('\\'))
        assertFalse(safeStem.contains('\u202E'))

        assertEquals("note-CON", NoteExportEngine.sanitizeFileName("CON"))
        assertEquals("note-nul", NoteExportEngine.sanitizeFileName("nul"))
        assertEquals("note-COM1", NoteExportEngine.sanitizeFileName("COM1"))
        assertEquals("note-LPT9", NoteExportEngine.sanitizeFileName("LPT9"))

        assertFalse(NoteExportEngine.isSafeZipEntryName("CON.md"))
        assertFalse(NoteExportEngine.isSafeZipEntryName("aux.md"))
        assertFalse(NoteExportEngine.isSafeZipEntryName("bad:name.md"))
        assertFalse(NoteExportEngine.isSafeZipEntryName("bad|name.md"))
        assertFalse(NoteExportEngine.isSafeZipEntryName("trailing."))
        assertFalse(NoteExportEngine.isSafeZipEntryName("lead "))
        assertFalse(NoteExportEngine.isSafeZipEntryName("bidi\u202E.md"))

        val withExt = NoteExportEngine.sanitizeFileNameWithExtension("../../Отче\u0308т:2026?.pdf", maxLen = 20)
        assertTrue(withExt.endsWith(".pdf"))
        assertTrue(withExt.length <= 20)
        assertTrue(withExt.contains("Отчёт"))
        assertTrue(NoteExportEngine.isSafeZipEntryName(withExt))

        val built = NoteExportEngine.buildExportFileName("Очень длинное кириллическое название заметки", "html", maxLen = 24)
        assertTrue(built.endsWith(".html"))
        assertTrue(built.length <= 24)
        assertTrue(NoteExportEngine.isSafeZipEntryName(built))

        // Atomic Dispatchers.IO write & zero leaked temp files on success, cap breach, and locked refusal.
        val tempDir = Files.createTempDirectory("pharos-w14-export-test").toFile()
        try {
            val target = File(tempDir, "export-cyrillic.html")
            val normalNote = sampleNote(title = "Отчёт", content = "Кириллица UTF-8")
            val written = runBlocking {
                NoteExportEngine.exportTextToFile(
                    note = normalNote,
                    targetFile = target,
                    formatter = { n, dec -> NoteExportEngine.exportHtml(n, Locale.forLanguageTag("ru-RU"), dec) },
                    dispatcher = Dispatchers.IO,
                )
            }
            assertTrue(written > 0L)
            assertTrue(target.exists())
            assertTrue(target.readText(Charsets.UTF_8).contains("Кириллица UTF-8"))
            assertTrue(
                "Zero temp files may remain after successful export",
                tempDir.listFiles { _, name -> name.startsWith(".pharos-export-") }.isNullOrEmpty(),
            )

            // Cap breach preserves original file and deletes partial temp file.
            val originalBytes = target.readBytes()
            assertThrowsIllegalState {
                runBlocking {
                    NoteExportEngine.writeExportAtomically(
                        targetFile = target,
                        maxBytes = 16L,
                        dispatcher = Dispatchers.IO,
                    ) { out ->
                        out.write("012345678901234567890123456789".toByteArray(Charsets.UTF_8))
                    }
                }
            }
            assertEquals(originalBytes.toList(), target.readBytes().toList())
            assertTrue(
                "Zero temp files may leak after BoundedOutputStream cap breach",
                tempDir.listFiles { _, name -> name.startsWith(".pharos-export-") }.isNullOrEmpty(),
            )

            // Locked note PDF file export fails cleanly before creating file or temp file.
            val lockedPdfTarget = File(tempDir, "locked.pdf")
            val lockedNote = sampleNote(title = "Locked", content = "PHAR02cipher", isLocked = true)
            val lockedPdfRes = runBlocking {
                NotePdfExporter.writeNotePdfToFile(lockedNote, lockedPdfTarget, dispatcher = Dispatchers.IO)
            }
            assertTrue(lockedPdfRes.isFailure)
            assertFalse(lockedPdfTarget.exists())
            assertTrue(
                "Zero temp files may leak after locked PDF refusal",
                tempDir.listFiles { _, name -> name.startsWith(".pharos-export-") }.isNullOrEmpty(),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // 4. Interop & Navigation hardening helpers + static guards
    // -------------------------------------------------------------------------

    @Test
    fun interopSanitizers_capLengthsStripControlsDeduplicateTagsAndRejectMalformedUris() {
        // Control & bidi stripping, single-line vs multiline, surrogate-safe capping.
        assertEquals(
            "Hello world",
            sanitizeIncomingExtra("  \u0000Hello\u202E\n\tworld\u0007  ", maxLength = 32, allowMultiline = false),
        )
        assertEquals(
            "Line 1\nLine 2\tindented",
            sanitizeIncomingExtra("\r\n  Line 1\r\nLine 2\tindented\u0000\u202E", maxLength = 64, allowMultiline = true),
        )
        assertNull(sanitizeIncomingExtra("   \u0000\u202E\r\n  ", maxLength = 32, allowMultiline = true))
        assertNull(sanitizeIncomingExtra("abc", maxLength = 0))

        // Length cap must not split a UTF-16 surrogate pair.
        val pair = "\uD834\uDD1E"
        val cappedPair = sanitizeIncomingExtra("ab${pair}cd", maxLength = 3, allowMultiline = false)
        assertEquals("ab", cappedPair)

        // Tag deduplication (case-insensitive, leading #, delimiters, count & length caps).
        val deduped = normalizeIncomingTags(
            rawTags = "#Work, work; WORK\n#Проект, проект, \u0000#bad\u202Etag",
            rawLabel = "  #WORK ",
        )
        assertEquals(listOf("work", "проект", "badtag"), deduped)

        val manyTags = (1..25).joinToString(",") { "tag$it" }
        val cappedTags = normalizeIncomingTags(manyTags)
        assertEquals(MAX_INCOMING_TAG_COUNT, cappedTags.size)

        val longTag = normalizeIncomingTags("a".repeat(80)).single()
        assertEquals(MAX_INCOMING_TAG_LENGTH, longTag.length)

        // Deep link parsing: valid notes URIs vs malformed/oversized/cross-app URIs.
        val openLink = parseSafeNoteDeepLink("pharos://notes/open?uid=note-42&title=%D0%9F%D0%BB%D0%B0%D0%BD")
        assertTrue(openLink is PharosDeepLink.OpenNote)
        assertEquals("note-42", (openLink as PharosDeepLink.OpenNote).noteUid)
        assertEquals("План", openLink.title)

        val createLink = parseSafeNoteDeepLink("pharos-notes://new?title=Meet&tags=Work,work,Ops&label=ops")
        assertTrue(createLink is PharosDeepLink.CreateNote)
        assertEquals("work,ops", (createLink as PharosDeepLink.CreateNote).tags)

        assertNull(parseSafeNoteDeepLink(null))
        assertNull(parseSafeNoteDeepLink("   "))
        assertNull(parseSafeNoteDeepLink("pharos://notes/open?uid=" + "a".repeat(MAX_INCOMING_URI_LENGTH)))
        assertNull(parseSafeNoteDeepLink("pharos://notes/open?uid=1#fragment"))
        assertNull(parseSafeNoteDeepLink("pharos://notes/open?uid=1\u202E"))
        assertNull(parseSafeNoteDeepLink("pharos://notes/open?uid=1\u0000"))
        assertNull(parseSafeNoteDeepLink("pharos://contacts/open?id=1"))
        assertNull(parseSafeNoteDeepLink("javascript:alert(1)"))
        assertNull(parseSafeNoteDeepLink("https://example.com/notes"))

        // sanitizeNoteDeepLink caps oversized extras and rejects non-Notes deep links.
        assertNull(sanitizeNoteDeepLink(PharosDeepLink.OpenContact(contactLookupOrId = "c1")))
        val cappedCreate = sanitizeNoteDeepLink(
            PharosDeepLink.CreateNote(
                title = "T".repeat(MAX_INCOMING_TITLE_LENGTH + 50),
                body = "B".repeat(MAX_INCOMING_BODY_LENGTH + 50),
                label = "L".repeat(MAX_INCOMING_LABEL_LENGTH + 20),
                contactRef = "C".repeat(MAX_INCOMING_CONTACT_REF_LENGTH + 20),
                tags = "Alpha, ALPHA, Beta",
            ),
        ) as PharosDeepLink.CreateNote
        assertEquals(MAX_INCOMING_TITLE_LENGTH, cappedCreate.title?.length)
        assertEquals(MAX_INCOMING_BODY_LENGTH, cappedCreate.body?.length)
        assertEquals(MAX_INCOMING_LABEL_LENGTH, cappedCreate.label?.length)
        assertEquals(MAX_INCOMING_CONTACT_REF_LENGTH, cappedCreate.contactRef?.length)
        assertEquals("alpha,beta", cappedCreate.tags)

        // Share intent MIME allowlist and payload parsing.
        assertTrue(isSupportedShareMimeType(null))
        assertTrue(isSupportedShareMimeType("text/plain; charset=utf-8"))
        assertTrue(isSupportedShareMimeType("text/markdown"))
        assertFalse(isSupportedShareMimeType("text/html"))
        assertFalse(isSupportedShareMimeType("application/octet-stream"))

        val shared = parseSafeSharePayload(
            action = ACTION_SEND_INTENT,
            mimeType = "text/plain; charset=utf-8",
            subject = "  Тема\u0000 ",
            text = "Строка 1\r\nСтрока 2",
        )
        assertNotNull(shared)
        assertEquals("Тема", shared?.title)
        assertEquals("Строка 1\nСтрока 2", shared?.body)
        assertNull(parseSafeSharePayload("android.intent.action.VIEW", "text/plain", "Subj", "Body"))
        assertNull(parseSafeSharePayload(ACTION_SEND_INTENT, "image/png", "Subj", "Body"))
        assertNull(parseSafeSharePayload(ACTION_SEND_INTENT, "text/plain", "   ", "\u0000"))
    }

    @Test
    fun duplicateIntentGuardAndNavHelpers_preventDuplicateNotesOrphansAndFilterStuckStates() {
        val linkA = PharosDeepLink.CreateNote(title = "Task A", body = "Body A")
        val linkB = PharosDeepLink.CreateNote(title = "Task B", body = "Body B")
        val fpA = buildDeepLinkFingerprint(linkA)
        val fpB = buildDeepLinkFingerprint(linkB)
        assertEquals(64, fpA.length)
        assertNotEquals(fpA, fpB)

        // Launch intent accepted once, blocked on recreation (savedInstanceState) or history launch.
        val guard = IncomingIntentGuard(dedupWindowMs = 1_500L)
        assertTrue(guard.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 1_000L))
        assertFalse(guard.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 1_100L))

        val recreatedGuard = IncomingIntentGuard(dedupWindowMs = 1_500L)
        assertFalse(recreatedGuard.shouldAcceptLaunchIntent(hasSavedInstanceState = true, isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 2_000L))

        val historyGuard = IncomingIntentGuard(dedupWindowMs = 1_500L)
        assertFalse(historyGuard.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = true, link = linkA, nowElapsedMs = 2_000L))

        // Duplicate onNewIntent within dedup window or while pending is rejected; distinct link or post-window passes.
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 1_800L))
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 5_000L, pendingLink = linkA))
        assertTrue(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkB, nowElapsedMs = 1_800L))
        assertTrue(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 4_000L))
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = true, link = linkB, nowElapsedMs = 6_000L))

        // State restoration preserves dedup fingerprint across recreation.
        val restored = IncomingIntentGuard(dedupWindowMs = 1_500L)
        restored.restore(launchIntentConsumed = true, lastFingerprint = fpA, lastConsumedElapsedMs = 10_000L)
        assertFalse(restored.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 10_500L))

        // Overlay priority & tab filter transitions.
        assertEquals(NotesTopOverlay.AUDIT_LOG, resolveNotesTopOverlay(true, true, true, true, true))
        assertEquals(NotesTopOverlay.CLOUD_SYNC, resolveNotesTopOverlay(true, true, true, true, false))
        assertEquals(NotesTopOverlay.HELP_GUIDE, resolveNotesTopOverlay(true, true, true, false, false))
        assertEquals(NotesTopOverlay.GRAPH, resolveNotesTopOverlay(true, true, false, false, false))
        assertEquals(NotesTopOverlay.EDITOR, resolveNotesTopOverlay(true, false, false, false, false))
        assertEquals(NotesTopOverlay.NONE, resolveNotesTopOverlay(false, false, false, false, false))

        assertEquals(NoteFilterMode.ARCHIVED, resolveTabTransitionFilterMode(PharosNotesTab.ARCHIVE, NoteFilterMode.ALL))
        assertEquals(NoteFilterMode.ALL, resolveTabTransitionFilterMode(PharosNotesTab.NOTES, NoteFilterMode.ARCHIVED))
        assertEquals(NoteFilterMode.PINNED, resolveTabTransitionFilterMode(PharosNotesTab.NOTES, NoteFilterMode.PINNED))
        assertEquals(NoteFilterMode.ARCHIVED, resolveTabTransitionFilterMode(PharosNotesTab.SETTINGS, NoteFilterMode.ARCHIVED))

        // Incoming draft formatting & orphan blank draft detection.
        val draftRu = buildIncomingNoteDraft(
            PharosDeepLink.CreateNote(title = "Звонок", body = "Обсудить план", tags = "Work, work", label = "Клиент", contactRef = "Иван"),
            isRussian = true,
        )
        assertEquals("Звонок", draftRu.title)
        assertTrue(draftRu.body.startsWith("> Клиент · Контакт: Иван\n\nОбсудить план"))
        assertEquals(listOf("work", "клиент"), draftRu.tags)

        assertTrue(
            isBlankOrphanDraft(
                openedAsNewDraft = true,
                persistedNoteId = 99L,
                title = "  ",
                body = "\n",
                tags = emptyList(),
                attachmentsCount = 0,
                hasPendingAttachment = false,
                isLocked = false,
                hasEncryptedPayload = false,
            ),
        )
        assertFalse(
            isBlankOrphanDraft(
                openedAsNewDraft = false,
                persistedNoteId = 99L,
                title = "",
                body = "",
                tags = emptyList(),
                attachmentsCount = 0,
                hasPendingAttachment = false,
                isLocked = false,
                hasEncryptedPayload = false,
            ),
        )
        assertFalse(
            isBlankOrphanDraft(
                openedAsNewDraft = true,
                persistedNoteId = 99L,
                title = "",
                body = "",
                tags = emptyList(),
                attachmentsCount = 0,
                hasPendingAttachment = false,
                isLocked = true,
                hasEncryptedPayload = false,
            ),
        )
        assertFalse(
            isBlankOrphanDraft(
                openedAsNewDraft = true,
                persistedNoteId = 99L,
                title = "",
                body = "",
                tags = listOf("tag"),
                attachmentsCount = 0,
                hasPendingAttachment = false,
                isLocked = false,
                hasEncryptedPayload = false,
            ),
        )

        // Outgoing interop parameter capping respects Cyrillic UTF-8 percent-encoded budget.
        val outgoing = sanitizeOutgoingInteropParam("Привет мир проверка длинной кириллицы", maxChars = 64, maxEncodedChars = 36)
        assertNotNull(outgoing)
        assertTrue(outgoing!!.length <= 6)

        // Static guard: MainActivity persists consumed intent state & checks history flag.
        val mainRaw = resolveModuleFile("src/main/java/team/pharos/notes/MainActivity.kt").readText(StandardCharsets.UTF_8)
        val mainCode = stripCommentsAndStrings(mainRaw)
        assertTrue("MainActivity must persist launch intent guard in onSaveInstanceState", mainCode.contains("onSaveInstanceState(") && mainCode.contains("STATE_LAUNCH_INTENT_CONSUMED"))
        assertTrue("MainActivity must guard FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY", mainCode.contains("FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY"))
        assertTrue("MainActivity must clear handled intent payload", mainCode.contains("clearHandledIntent("))
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun sampleNote(
        id: Long = 1L,
        title: String,
        content: String,
        tags: List<String> = emptyList(),
        isLocked: Boolean = false,
        hasEncryptedPayload: Boolean = false,
    ): NoteItem = NoteItem(
        id = id,
        uid = "note-$id",
        notebookId = 1L,
        title = title,
        contentMarkdown = content,
        tags = tags,
        isLocked = isLocked,
        hasEncryptedPayload = hasEncryptedPayload,
    )

    private fun assertThrowsIllegalState(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("Expected IllegalStateException to be thrown", threw)
    }

    private fun resolveUiSourceFile(fileName: String): File =
        resolveModuleFile("src/main/java/team/pharos/notes/ui/$fileName")

    private fun resolveModuleFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("app-notes/$relPath"))
        return candidates.firstOrNull(File::exists)
            ?: error("Could not resolve $relPath from ${File(".").absolutePath}")
    }

    private fun readStringResourcesMatching(relPath: String, keyPrefix: String): List<String> {
        val xml = resolveModuleFile(relPath).readText(StandardCharsets.UTF_8)
        val regex = Regex("""<string\s+name="(${Regex.escape(keyPrefix)}[^"]*)"[^>]*>(.*?)</string>""")
        return regex.findAll(xml).map { it.groupValues[2] }.toList()
    }

    private fun extractTrailingLambdaAfterCall(code: String, callName: String): String {
        val match = Regex("""\b$callName\s*\(""").find(code) ?: return ""
        val openParen = match.range.last
        val closeParen = findMatchingDelimiter(code, openParen, '(', ')')
        if (closeParen < 0) return ""
        val openBrace = code.indexOf('{', startIndex = closeParen + 1)
        if (openBrace < 0) return ""
        val closeBrace = findMatchingDelimiter(code, openBrace, '{', '}')
        if (closeBrace < 0) return ""
        return code.substring(openBrace, closeBrace + 1)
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

    private fun extractStringLiterals(source: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    i += 2
                    while (i < source.length && source[i] != '\n') i++
                }
                ch == '/' && next == '*' -> {
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            i += 2
                        } else {
                            i++
                        }
                    }
                }
                source.startsWith("\"\"\"", i) -> {
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(source[i])
                        i++
                    }
                    out.append('\n')
                    if (i < source.length) i += 3
                }
                ch == '"' -> {
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append(source[i + 1])
                            i += 2
                        } else {
                            out.append(source[i])
                            i++
                        }
                    }
                    out.append('\n')
                    if (i < source.length) i++
                }
                else -> i++
            }
        }
        return out.toString()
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
