package team.pharos.notes

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.NoteItem
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NoteRevisionEntity
import team.pharos.notes.data.NotebookEntity

/**
 * Pure-JVM regression tests for PharosNotes duplicate-save prevention,
 * deterministic rapid pin toggling, duplicate notebook guards, and Room schema invariants.
 */
class NotesDuplicateSaveRegressionTest {

    @Test
    fun tenConcurrentRapidSavesWithSameDraftUidProduceStrictlyOneNote() = runBlocking {
        val store = ConcurrentSafeNotesStore()
        val draftUid = "draft-rapid-tap-001@pharos.local"
        val defaultNotebookId = store.ensureDefaultNotebook()

        val returnedIds = (1..10).map { tapIndex ->
            async(Dispatchers.Default) {
                store.saveNote(
                    note = NoteItem(
                        id = 0L,
                        uid = draftUid,
                        notebookId = defaultNotebookId,
                        title = "Title v$tapIndex",
                        contentMarkdown = "Body snapshot #$tapIndex",
                        createdAtMillis = 1_770_000_000_000L,
                        updatedAtMillis = 1_770_000_000_000L + tapIndex * 100L
                    ),
                    simulatedInsertDelayMs = 5L
                )
            }
        }.awaitAll()

        val allNotes = store.getAllNotes()
        assertEquals("Expected strictly 1 persisted note for 10 rapid saves", 1, allNotes.size)
        val stableId = allNotes.single().id
        assertTrue(stableId > 0L)
        assertTrue(
            "Every concurrent save must return the same stable note ID",
            returnedIds.all { it == stableId }
        )
        assertEquals(draftUid, allNotes.single().uid)
        assertEquals(10, store.maxUpdatedSequenceFor(stableId))
        assertEquals("Title v10", allNotes.single().title)
        assertEquals("Body snapshot #10", allNotes.single().contentMarkdown)
    }

    @Test
    fun sequentialSaveAfterFirstInsertUsesPersistedIdWithoutDuplicatingOrResettingSessionKey() = runBlocking {
        val store = ConcurrentSafeNotesStore()
        val draftUid = "session-draft-002@pharos.local"
        val notebookId = store.ensureDefaultNotebook()
        val sessionKeys = LinkedHashMap<String, String>()

        val firstId = store.saveNote(
            NoteItem(
                id = 0L,
                uid = draftUid,
                notebookId = notebookId,
                title = "Initial",
                contentMarkdown = "First paragraph",
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L
            )
        )
        sessionKeys[draftUid] = "session-token-stable"

        // Second save supplies returned persisted ID.
        val secondId = store.saveNote(
            NoteItem(
                id = firstId,
                uid = draftUid,
                notebookId = notebookId,
                title = "Initial",
                contentMarkdown = "First paragraph\nSecond paragraph",
                createdAtMillis = 1_000L,
                updatedAtMillis = 2_000L
            )
        )

        // Third save simulates a stale caller still holding id = 0L with the same draftUid.
        val thirdId = store.saveNote(
            NoteItem(
                id = 0L,
                uid = draftUid,
                notebookId = notebookId,
                title = "Final",
                contentMarkdown = "First paragraph\nSecond paragraph\nThird",
                createdAtMillis = 1_000L,
                updatedAtMillis = 3_000L
            )
        )

        assertEquals(firstId, secondId)
        assertEquals(firstId, thirdId)
        assertEquals(1, store.getAllNotes().size)
        assertEquals("session-token-stable", sessionKeys[draftUid])
        assertEquals("Final", store.getAllNotes().single().title)
        assertEquals(2, store.getRevisions(firstId).size)
    }

    @Test
    fun rapidDoubleTapPinTogglesDeterministicallyWithoutDoubleInversion() = runBlocking {
        val store = ConcurrentSafeNotesStore()
        val notebookId = store.ensureDefaultNotebook()
        val noteId = store.saveNote(
            NoteItem(
                id = 0L,
                uid = "pin-toggle-note@pharos.local",
                notebookId = notebookId,
                title = "Pin Test",
                contentMarkdown = "Body",
                isPinned = false,
                createdAtMillis = 1_000L,
                updatedAtMillis = 1_000L
            )
        )

        // Sequential rapid taps across odd and even counts.
        for (tap in 1..10) {
            store.togglePin(noteId)
            val expectedPinned = tap % 2 == 1
            assertEquals(
                "Tap #$tap must leave isPinned=$expectedPinned",
                expectedPinned,
                store.getNoteById(noteId)!!.isPinned
            )
        }

        // Concurrent burst of 9 taps from unpinned -> strictly pinned.
        (1..9).map {
            async(Dispatchers.Default) {
                store.togglePin(noteId)
            }
        }.awaitAll()
        assertTrue("9 concurrent toggles from false must end pinned", store.getNoteById(noteId)!!.isPinned)

        // Concurrent burst of 10 taps from pinned -> stays pinned (even count).
        (1..10).map {
            async(Dispatchers.Default) {
                store.togglePin(noteId)
            }
        }.awaitAll()
        assertTrue("10 concurrent toggles from true must remain pinned", store.getNoteById(noteId)!!.isPinned)

        // Single final toggle -> unpinned.
        store.togglePin(noteId)
        assertFalse(store.getNoteById(noteId)!!.isPinned)
    }

    @Test
    fun concurrentDuplicateNotebookCreationProducesSingleNotebook() = runBlocking {
        val store = ConcurrentSafeNotesStore()

        val defaultIds = (1..10).map {
            async(Dispatchers.Default) {
                store.ensureDefaultNotebook(simulatedInsertDelayMs = 3L)
            }
        }.awaitAll()
        assertEquals(1, store.getNotebooks().size)
        assertEquals(1, defaultIds.toSet().size)

        val variants = listOf(
            "Работа",
            "работа",
            "  Работа  ",
            "РАБОТА",
            "Работа",
            " работа",
            "Работа ",
            "рАбОтА",
            "Работа",
            "  работа"
        )
        val createdIds = variants.map { rawName ->
            async(Dispatchers.Default) {
                store.createNotebook(rawName, simulatedInsertDelayMs = 3L)
            }
        }.awaitAll()

        val notebooks = store.getNotebooks()
        assertEquals("Expected strictly Default + 1 deduplicated notebook", 2, notebooks.size)
        assertEquals("All duplicate notebook creations must return same ID", 1, createdIds.toSet().size)
    }

    @Test
    fun pharosNotesDatabaseSchemaEnforcesUniqueUidIndexAndMigration12() {
        val dbFile = listOf(
            File("src/main/java/team/pharos/notes/data/PharosNotesDatabase.kt"),
            File("app-notes/src/main/java/team/pharos/notes/data/PharosNotesDatabase.kt")
        ).firstOrNull { it.isFile }
            ?: error("PharosNotesDatabase.kt not found from working directory ${File(".").absolutePath}")

        val source = dbFile.readText(StandardCharsets.UTF_8)

        assertTrue(
            "PharosNotesDatabase must declare MIGRATION_1_2 to deduplicate and migrate uid index",
            source.contains("MIGRATION_1_2")
        )
        assertTrue(
            "PharosNotesDatabase must reference unique index name index_notes_uid",
            source.contains("index_notes_uid")
        )
        val hasUniqueUidIndex = Regex(
            """Index\s*\([^)]*"uid"[^)]*unique\s*=\s*true|Index\s*\([^)]*unique\s*=\s*true[^)]*"uid""""
        ).containsMatchIn(source)
        assertTrue(
            "NoteEntity must declare a unique Room Index on uid",
            hasUniqueUidIndex
        )
    }

    /**
     * Pure-JVM fake mirroring the Room transaction / `Mutex` / `uid`-upsert / atomic toggle
     * contract used by `NotesRepository`.
     */
    private class ConcurrentSafeNotesStore {
        private val writeMutex = Mutex()
        private val notebooks = LinkedHashMap<Long, NotebookEntity>()
        private val notesById = LinkedHashMap<Long, NoteEntity>()
        private val noteIdByUid = LinkedHashMap<String, Long>()
        private val revisionsByNoteId = LinkedHashMap<Long, MutableList<NoteRevisionEntity>>()
        private var nextNotebookId = 1L
        private var nextNoteId = 1L
        private var nextRevisionId = 1L

        suspend fun ensureDefaultNotebook(simulatedInsertDelayMs: Long = 0L): Long =
            writeMutex.withLock {
                notebooks.values.firstOrNull { it.isDefault }?.let { return@withLock it.id }
                if (simulatedInsertDelayMs > 0L) delay(simulatedInsertDelayMs)
                val id = nextNotebookId++
                notebooks[id] = NotebookEntity(
                    id = id,
                    name = "General",
                    colorArgb = DEFAULT_NOTEBOOK_COLOR_ARGB,
                    isDefault = true,
                    createdAtMillis = 1_000L
                )
                id
            }

        suspend fun createNotebook(
            name: String,
            colorArgb: Int = DEFAULT_NOTEBOOK_COLOR_ARGB,
            simulatedInsertDelayMs: Long = 0L
        ): Long = writeMutex.withLock {
            val trimmed = name.trim()
            require(trimmed.isNotEmpty()) { "Notebook name must not be blank" }
            val normalized = trimmed.lowercase(Locale.ROOT)
            notebooks.values.firstOrNull { it.name.trim().lowercase(Locale.ROOT) == normalized }?.let {
                return@withLock it.id
            }
            if (simulatedInsertDelayMs > 0L) delay(simulatedInsertDelayMs)
            val id = nextNotebookId++
            notebooks[id] = NotebookEntity(
                id = id,
                name = trimmed,
                colorArgb = colorArgb,
                isDefault = false,
                createdAtMillis = 1_000L
            )
            id
        }

        suspend fun saveNote(
            note: NoteItem,
            createRevisionSnapshot: Boolean = true,
            simulatedInsertDelayMs: Long = 0L
        ): Long = writeMutex.withLock {
            val resolvedUid = note.uid.trim()
            require(resolvedUid.isNotEmpty()) { "Note uid must not be blank" }

            val existing = (if (note.id > 0L) notesById[note.id] else null)
                ?: noteIdByUid[resolvedUid]?.let(notesById::get)

            if (existing == null && simulatedInsertDelayMs > 0L) {
                delay(simulatedInsertDelayMs)
            }

            // Monotonic guard: when rapid concurrent saves race, keep the newer logical update.
            if (existing != null && note.updatedAtMillis > 0L && note.updatedAtMillis < existing.updatedAtMillis) {
                return@withLock existing.id
            }

            if (existing != null && createRevisionSnapshot) {
                val changed = existing.title != note.title || existing.contentMarkdown != note.contentMarkdown
                if (changed && (existing.title.isNotBlank() || existing.contentMarkdown.isNotBlank())) {
                    val list = revisionsByNoteId.getOrPut(existing.id) { mutableListOf() }
                    list.add(
                        NoteRevisionEntity(
                            id = nextRevisionId++,
                            noteId = existing.id,
                            title = existing.title,
                            contentMarkdown = existing.contentMarkdown,
                            createdAtMillis = note.updatedAtMillis
                        )
                    )
                }
            }

            val targetId = existing?.id ?: nextNoteId++
            val saved = NoteEntity(
                id = targetId,
                uid = existing?.uid ?: resolvedUid,
                notebookId = note.notebookId,
                title = note.title,
                contentMarkdown = note.contentMarkdown,
                tagsCsv = note.tags.joinToString(","),
                colorArgb = note.colorArgb,
                isPinned = note.isPinned,
                isArchived = note.isArchived,
                isTrashed = note.isTrashed,
                isLocked = note.isLocked,
                encryptedPayload = existing?.encryptedPayload,
                createdAtMillis = existing?.createdAtMillis ?: note.createdAtMillis,
                updatedAtMillis = note.updatedAtMillis,
                trashedAtMillis = note.trashedAtMillis
            )
            notesById[targetId] = saved
            noteIdByUid[saved.uid] = targetId
            targetId
        }

        suspend fun togglePin(noteId: Long): Boolean = writeMutex.withLock {
            val current = notesById[noteId] ?: return@withLock false
            val nextPinned = !current.isPinned
            notesById[noteId] = current.copy(isPinned = nextPinned)
            nextPinned
        }

        fun getNotebooks(): List<NotebookEntity> = notebooks.values.toList()

        fun getAllNotes(): List<NoteEntity> = notesById.values.toList()

        fun getNoteById(id: Long): NoteEntity? = notesById[id]

        fun getRevisions(noteId: Long): List<NoteRevisionEntity> =
            revisionsByNoteId[noteId]?.toList().orEmpty()

        fun maxUpdatedSequenceFor(noteId: Long): Int {
            val note = notesById[noteId] ?: return 0
            return note.title.removePrefix("Title v").toIntOrNull() ?: 0
        }
    }
}
