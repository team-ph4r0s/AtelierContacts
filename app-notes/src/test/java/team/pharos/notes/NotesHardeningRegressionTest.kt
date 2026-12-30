package team.pharos.notes

import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NotebookEntity
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.export.NotePdfExporter
import team.pharos.notes.sync.NotesSyncCodec
import team.pharos.notes.sync.NotesSyncSnapshot
import team.pharos.notes.ui.filterWikilinkSuggestions
import team.pharos.notes.ui.matchesNoteSearch
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncFieldValue

class NotesHardeningRegressionTest {

    @Test
    fun syncFromEntitiesClearsPlaintextAndTagsWhenLockedFlagIsTrue() {
        val note = NoteEntity(
            id = 1L,
            uid = "locked-1",
            notebookId = 1L,
            title = "Secret",
            contentMarkdown = "tampered plaintext",
            tagsCsv = "secret,private",
            isLocked = true,
            encryptedPayload = byteArrayOf(1, 2, 3, 4),
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L,
        )
        val clock = HybridLogicalClock(nodeId = "test-node")
        val entities = NotesSyncCodec.toSyncEntities(
            NotesSyncSnapshot(
                notebooks = listOf(NotebookEntity(id = 1L, name = "Main", createdAtMillis = 1000L)),
                notes = listOf(note),
            ),
            clock,
        )

        val decoded = NotesSyncCodec.fromSyncEntities(entities).notes.single()
        assertTrue(decoded.isLocked)
        assertEquals("", decoded.contentMarkdown)
        assertEquals("", decoded.tagsCsv)
    }

    @Test
    fun syncFromEntitiesForcesLockedAndClearsPlaintextWhenPayloadPresentEvenIfFlagMalformed() {
        val note = NoteEntity(
            id = 2L,
            uid = "locked-malformed",
            notebookId = 1L,
            title = "Encrypted",
            contentMarkdown = "should be wiped",
            tagsCsv = "leak",
            isLocked = false,
            encryptedPayload = byteArrayOf(9, 8, 7, 6),
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L,
        )
        val clock = HybridLogicalClock(nodeId = "test-node")
        val rawEntities = NotesSyncCodec.toSyncEntities(
            NotesSyncSnapshot(
                notebooks = listOf(NotebookEntity(id = 1L, name = "Main", createdAtMillis = 1000L)),
                notes = listOf(note),
            ),
            clock,
        )
        val tampered = rawEntities.map { entity ->
            if (entity.entityId == "note:locked-malformed") {
                val hlc = entity.updatedHlc
                entity.copy(
                    fields = entity.fields + mapOf(
                        "isLocked" to SyncFieldValue("tru", hlc),
                        "contentMarkdown" to SyncFieldValue("leaked-body", hlc),
                        "tagsCsv" to SyncFieldValue("leaked-tag", hlc),
                    )
                )
            } else {
                entity
            }
        }

        val decoded = NotesSyncCodec.fromSyncEntities(tampered).notes.single()
        assertTrue(decoded.isLocked)
        assertEquals("", decoded.contentMarkdown)
        assertEquals("", decoded.tagsCsv)
    }

    @Test
    fun binaryCodecDecodeClearsPlaintextAndTagsForLockedNotes() {
        val snapshot = NotesSyncSnapshot(
            notebooks = listOf(NotebookEntity(id = 1L, name = "Main", createdAtMillis = 1000L)),
            notes = listOf(
                NoteEntity(
                    id = 3L,
                    uid = "bin-locked",
                    notebookId = 1L,
                    title = "Bin Secret",
                    contentMarkdown = "must not survive decode",
                    tagsCsv = "should-clear",
                    isLocked = true,
                    encryptedPayload = byteArrayOf(5, 6, 7),
                    createdAtMillis = 1000L,
                    updatedAtMillis = 2000L,
                )
            ),
        )

        val decoded = NotesSyncCodec.decode(NotesSyncCodec.encode(snapshot)).notes.single()
        assertTrue(decoded.isLocked)
        assertEquals("", decoded.contentMarkdown)
        assertEquals("", decoded.tagsCsv)
    }

    @Test
    fun pdfExporterEnforcesCharAndPageCapsAndPreservesSurrogatePairs() {
        assertEquals(200, NotePdfExporter.MAX_PDF_PAGES)
        assertEquals(500_000, NotePdfExporter.MAX_PDF_CHARS)

        val short = "hello"
        assertEquals(short, NotePdfExporter.capPdfText(short, 100))

        val emojiStream = "\uD83D\uDE00".repeat(30)
        val capped = NotePdfExporter.capPdfText(emojiStream, 11)
        assertTrue(capped.length <= 11)
        assertTrue(capped.endsWith("\n…"))
        val prefix = capped.removeSuffix("\n…")
        assertFalse(prefix.isNotEmpty() && Character.isHighSurrogate(prefix.last()))
    }

    @Test
    fun yamlFrontmatterEscapesLineSeparatorsAndHtmlHandlesUnclosedDelimitersQuickly() {
        val noteWithSep = NoteItem(
            id = 10L,
            uid = "yaml-sep",
            notebookId = 1L,
            title = "Line\u2028Break\u2029Title",
            contentMarkdown = "body",
            updatedAtMillis = 1_766_715_084_000L,
        )
        val md = NoteExportEngine.exportMarkdown(noteWithSep)
        assertTrue(md.contains("\\u2028"))
        assertTrue(md.contains("\\u2029"))

        val adversarial = NoteItem(
            id = 11L,
            uid = "adv-md",
            notebookId = 1L,
            title = "Adversarial",
            contentMarkdown = "` * _ ~~ [".repeat(1_500),
            updatedAtMillis = 1_766_715_084_000L,
        )
        val startNs = System.nanoTime()
        val html = NoteExportEngine.exportHtml(adversarial)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Expected fast HTML export, took ${elapsedMs}ms", elapsedMs < 2_000L)
        assertTrue(html.contains("<!DOCTYPE html>"))
    }

    @Test
    fun syncEncodeAndToSyncEntitiesScrubLockedPlaintextAndTagsBeforeWireSerialization() {
        val lockedNote = NoteEntity(
            id = 11L,
            uid = "locked-wire",
            notebookId = 1L,
            title = "Locked Title",
            contentMarkdown = "TOP_SECRET_BODY_ALPHA",
            tagsCsv = "secret_tag_alpha",
            isLocked = true,
            encryptedPayload = byteArrayOf(1, 2, 3, 4),
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L,
        )
        val payloadOnlyNote = NoteEntity(
            id = 12L,
            uid = "payload-wire",
            notebookId = 1L,
            title = "Encrypted Title",
            contentMarkdown = "TOP_SECRET_BODY_BETA",
            tagsCsv = "secret_tag_beta",
            isLocked = false,
            encryptedPayload = byteArrayOf(5, 6, 7, 8),
            createdAtMillis = 1000L,
            updatedAtMillis = 2000L,
        )
        val snapshot = NotesSyncSnapshot(
            notebooks = listOf(NotebookEntity(id = 1L, name = "Main", createdAtMillis = 1000L)),
            notes = listOf(lockedNote, payloadOnlyNote),
        )

        val wireText = String(NotesSyncCodec.encode(snapshot), StandardCharsets.ISO_8859_1)
        assertFalse(wireText.contains("TOP_SECRET_BODY_ALPHA"))
        assertFalse(wireText.contains("secret_tag_alpha"))
        assertFalse(wireText.contains("TOP_SECRET_BODY_BETA"))
        assertFalse(wireText.contains("secret_tag_beta"))

        val clock = HybridLogicalClock(nodeId = "test-node")
        val noteEntities = NotesSyncCodec.toSyncEntities(snapshot, clock)
            .filter { it.entityType == "note" }
        assertEquals(2, noteEntities.size)
        for (entity in noteEntities) {
            assertEquals("", entity.fields["contentMarkdown"]?.value)
            assertEquals("", entity.fields["tagsCsv"]?.value)
            assertEquals("true", entity.fields["isLocked"]?.value)
        }
    }

    @Test
    fun exportMarkdownSanitizesNestedAndDeeplyNestedUnsafeUrisWhilePreservingSafeBadgeLinks() {
        val content = listOf(
            "[![click](javascript:alert(1))](https://example.com)",
            "[[nested](javascript:alert(2))](javascript:bad)",
            "[<javascript:alert(3)>](https://example.com)",
            "[![badge](https://example.com/badge.png)](https://example.com)",
            "[Release [v2]](https://example.com/v2)",
            "[".repeat(12) + "deep](javascript:alert(4))" + "](https://example.com)".repeat(11),
        ).joinToString("\n")
        val note = NoteItem(
            id = 20L,
            uid = "nested-uri-md",
            notebookId = 1L,
            title = "Nested Links",
            contentMarkdown = content,
            updatedAtMillis = 1_766_715_084_000L,
        )

        val md = NoteExportEngine.exportMarkdown(note)
        assertFalse(md.contains("javascript:", ignoreCase = true))
        assertTrue(md.contains("[click](https://example.com)"))
        assertTrue(md.contains("\nnested\n"))
        assertTrue(md.contains("[![badge](https://example.com/badge.png)](https://example.com)"))
        assertTrue(md.contains("[Release [v2]](https://example.com/v2)"))
    }

    @Test
    fun lockedAndEncryptedNotesNeverLeakIntoSearchTagsWikilinksGraphOrAutocomplete() {
        val unlocked = NoteItem(
            id = 1L,
            uid = "u1",
            notebookId = 1L,
            title = "Public Hub",
            contentMarkdown = "See [[Encrypted Note]]",
            tags = listOf("public"),
        )
        val locked = NoteItem(
            id = 2L,
            uid = "u2",
            notebookId = 1L,
            title = "Locked Vault",
            contentMarkdown = "See [[Public Hub]]",
            tags = listOf("secret_tag"),
            isLocked = true,
        )
        val encryptedOnly = NoteItem(
            id = 3L,
            uid = "u3",
            notebookId = 1L,
            title = "Encrypted Note",
            contentMarkdown = "See [[Public Hub]]",
            tags = listOf("cipher_tag"),
            isLocked = false,
            hasEncryptedPayload = true,
        )
        val allNotes = listOf(unlocked, locked, encryptedOnly)

        assertFalse(matchesNoteSearch(locked, "secret_tag"))
        assertFalse(matchesNoteSearch(locked, "#secret_tag"))
        assertFalse(matchesNoteSearch(encryptedOnly, "cipher_tag"))
        assertTrue(matchesNoteSearch(locked, "Locked"))
        assertTrue(matchesNoteSearch(unlocked, "#public"))

        assertTrue(WikilinkParser.buildBacklinks(allNotes, unlocked).isEmpty())
        assertTrue(WikilinkParser.buildOutgoingLinks(allNotes, locked).isEmpty())
        assertTrue(WikilinkParser.buildOutgoingLinks(allNotes, encryptedOnly).isEmpty())

        val graph = WikilinkParser.buildLocalGraph(allNotes)
        assertEquals(listOf(1L), graph.nodes.map { it.noteId })
        assertTrue(graph.edges.isEmpty())

        val suggestions = filterWikilinkSuggestions(allNotes, currentNoteId = 99L, query = "")
        assertEquals(listOf("Public Hub"), suggestions)
    }
}
