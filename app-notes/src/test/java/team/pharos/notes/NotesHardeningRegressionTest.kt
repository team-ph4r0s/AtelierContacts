package team.pharos.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.NoteItem
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NotebookEntity
import team.pharos.notes.export.NoteExportEngine
import team.pharos.notes.export.NotePdfExporter
import team.pharos.notes.sync.NotesSyncCodec
import team.pharos.notes.sync.NotesSyncSnapshot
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
}
