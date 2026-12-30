package team.pharos.notes.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.core.content.edit
import androidx.room.withTransaction
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import team.pharos.common.runCatchingCancellable
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteBadgeCatalog
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NotePaperStyle
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.core.computeManualSortUpdates
import team.pharos.notes.crypto.LockedNoteCrypto
import team.pharos.notes.media.NoteAttachmentHelper

class NotesRepository(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val database: PharosNotesDatabase = PharosNotesDatabase.getInstance(appContext)
    private val dao: PharosNotesDao = database.notesDao()
    private val defaultNotebookMutex = Mutex()
    private val notebookCreationMutex = Mutex()
    private val uidLockTableGuard = Any()
    private val noteUidLocks = HashMap<String, RefCountedMutex>()

    private class RefCountedMutex {
        val mutex = Mutex()
        var waiters = 0
    }

    suspend fun ensureDefaultNotebook(): List<Notebook> = withContext(ioDispatcher) {
        ensureDefaultNotebookEntities().map { it.toDomain() }
    }

    fun isVoiceRecordingLegalConsentAcknowledged(): Boolean =
        prefs.getBoolean(KEY_VOICE_RECORDING_LEGAL_CONSENT, false)

    fun setVoiceRecordingLegalConsentAcknowledged(acknowledged: Boolean) {
        prefs.edit { putBoolean(KEY_VOICE_RECORDING_LEGAL_CONSENT, acknowledged) }
    }

    fun isOpenAttachmentsOnlyInArca(): Boolean =
        prefs.getBoolean(KEY_OPEN_ATTACHMENTS_ONLY_IN_ARCA, true)

    fun setOpenAttachmentsOnlyInArca(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_OPEN_ATTACHMENTS_ONLY_IN_ARCA, enabled) }
    }

    // Observers
    fun observeNotebooks(): Flow<List<Notebook>> =
        dao.observeNotebooks().map { list -> list.map { it.toDomain() } }

    fun observeActiveNotes(): Flow<List<NoteItem>> =
        dao.observeActiveNotes().map { list -> list.map { it.toDomain() } }

    fun observeArchivedNotes(): Flow<List<NoteItem>> =
        dao.observeArchivedNotes().map { list -> list.map { it.toDomain() } }

    fun observeTrashedNotes(): Flow<List<NoteItem>> =
        dao.observeTrashedNotes().map { list -> list.map { it.toDomain() } }

    fun observeLockedNotes(): Flow<List<NoteItem>> =
        dao.observeLockedNotes().map { list -> list.map { it.toDomain() } }

    fun observeAllNonTrashedNotes(): Flow<List<NoteItem>> =
        dao.observeAllNonTrashedNotes().map { list -> list.map { it.toDomain() } }

    fun observeRevisions(noteId: Long): Flow<List<NoteRevision>> =
        dao.observeRevisions(noteId).map { list -> list.map { it.toDomain() } }

    fun observeAttachments(noteId: Long): Flow<List<NoteAttachment>> =
        dao.observeAttachments(noteId).map { list -> list.map { it.toDomain() } }

    // Notebook CRUD
    suspend fun createNotebook(
        name: String,
        colorArgb: Int = DEFAULT_NOTEBOOK_COLOR_ARGB,
    ): Long = withContext(ioDispatcher) {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Notebook name must not be blank" }
        notebookCreationMutex.withLock {
            ensureDefaultNotebookEntities()
            database.withTransaction {
                val existing = dao.getNotebooks().firstOrNull { notebook ->
                    notebook.name.trim().equals(trimmedName, ignoreCase = true)
                }
                if (existing != null) {
                    return@withTransaction existing.id
                }
                dao.upsertNotebook(
                    NotebookEntity(
                        name = trimmedName,
                        colorArgb = colorArgb,
                        isDefault = false,
                        createdAtMillis = System.currentTimeMillis(),
                    )
                )
            }
        }
    }

    suspend fun updateNotebook(
        id: Long,
        name: String,
        colorArgb: Int,
    ) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Notebook name must not be blank" }
        val existing = dao.getNotebookById(id) ?: return@withContext
        dao.updateNotebook(
            existing.copy(
                name = trimmedName,
                colorArgb = colorArgb,
            )
        )
    }

    suspend fun deleteNotebook(id: Long): Boolean = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext false
        database.withTransaction {
            val notebooks = dao.getNotebooks()
            val target = notebooks.firstOrNull { it.id == id } ?: return@withTransaction false
            if (target.isDefault || notebooks.size <= 1) {
                return@withTransaction false
            }
            val fallback = notebooks.firstOrNull { it.isDefault && it.id != id }
                ?: notebooks.firstOrNull { it.id != id }
                ?: return@withTransaction false
            dao.moveNotesToNotebook(fromNotebookId = id, toNotebookId = fallback.id)
            dao.deleteNotebook(id) > 0
        }
    }

    // Note CRUD
    /**
     * Persists [note] idempotently, serialized per note `uid`.
     *
     * Matches an existing row by positive `id` or by `uid`, updating in place while preserving
     * `id` and `createdAtMillis`. On a cross-instance `SQLiteConstraintException` on `notes(uid)`,
     * reloads by `uid` and updates that row instead of creating a duplicate.
     *
     * @return the persisted row `id`.
     */
    suspend fun saveNote(
        note: NoteItem,
        createRevisionSnapshot: Boolean = true,
    ): Long = withContext(ioDispatcher) {
        val notebooks = ensureDefaultNotebookEntities()
        val defaultNotebookId = notebooks.firstOrNull { it.isDefault }?.id ?: notebooks.first().id
        val validNotebookIds = notebooks.mapTo(HashSet()) { it.id }
        val targetNotebookId = if (note.notebookId in validNotebookIds) note.notebookId else defaultNotebookId
        val now = System.currentTimeMillis()
        val resolvedUid = resolveCanonicalUid(note)

        withNoteUidLock(resolvedUid) {
            try {
                persistNoteInTransaction(
                    note = note,
                    resolvedUid = resolvedUid,
                    targetNotebookId = targetNotebookId,
                    now = now,
                    createRevisionSnapshot = createRevisionSnapshot,
                    allowInsert = true,
                )
            } catch (constraint: SQLiteConstraintException) {
                recoverFromUidConflict(
                    note = note,
                    resolvedUid = resolvedUid,
                    targetNotebookId = targetNotebookId,
                    now = now,
                    createRevisionSnapshot = createRevisionSnapshot,
                    originalError = constraint,
                )
            }
        }
    }

    private suspend fun resolveCanonicalUid(note: NoteItem): String {
        val explicitUid = note.uid.trim()
        if (explicitUid.isNotEmpty()) return explicitUid
        if (note.id > 0L) {
            val existingUid = dao.getNoteById(note.id)?.uid?.trim().orEmpty()
            if (existingUid.isNotEmpty()) return existingUid
        }
        return generateUid()
    }

    private suspend fun persistNoteInTransaction(
        note: NoteItem,
        resolvedUid: String,
        targetNotebookId: Long,
        now: Long,
        createRevisionSnapshot: Boolean,
        allowInsert: Boolean,
    ): Long = database.withTransaction {
        val existingById = if (note.id > 0L) dao.getNoteById(note.id) else null
        val existing = existingById ?: dao.getNoteByUid(resolvedUid)
        if (existing == null && !allowInsert) {
            return@withTransaction INVALID_NOTE_ID
        }
        val entity = buildEntityForSave(
            existing = existing,
            note = note,
            resolvedUid = resolvedUid,
            targetNotebookId = targetNotebookId,
            now = now,
            createRevisionSnapshot = createRevisionSnapshot,
        )
        if (existing != null) {
            dao.updateNote(entity)
            existing.id
        } else {
            dao.insertNoteOrThrow(entity)
        }
    }

    private suspend fun recoverFromUidConflict(
        note: NoteItem,
        resolvedUid: String,
        targetNotebookId: Long,
        now: Long,
        createRevisionSnapshot: Boolean,
        originalError: SQLiteConstraintException,
    ): Long {
        val recoveredId = persistNoteInTransaction(
            note = note,
            resolvedUid = resolvedUid,
            targetNotebookId = targetNotebookId,
            now = now,
            createRevisionSnapshot = createRevisionSnapshot,
            allowInsert = false,
        )
        if (recoveredId > 0L) return recoveredId
        throw originalError
    }

    private suspend fun buildEntityForSave(
        existing: NoteEntity?,
        note: NoteItem,
        resolvedUid: String,
        targetNotebookId: Long,
        now: Long,
        createRevisionSnapshot: Boolean,
    ): NoteEntity {
        val preserveLocked = existing?.isLocked == true || note.isLocked
        val contentToStore = if (preserveLocked) "" else note.contentMarkdown
        val tagsCsvToStore = if (preserveLocked) {
            ""
        } else {
            mergeTags(note.tags, note.contentMarkdown).joinToString(",")
        }
        val encryptedPayloadToStore = if (existing?.isLocked == true) {
            existing.encryptedPayload
        } else {
            null
        }

        if (existing != null && !existing.isLocked && !preserveLocked && createRevisionSnapshot) {
            val changedMeaningfully = existing.title != note.title ||
                existing.contentMarkdown != note.contentMarkdown
            val hadContent = existing.title.isNotBlank() || existing.contentMarkdown.isNotBlank()
            if (changedMeaningfully && hadContent) {
                dao.insertRevision(
                    NoteRevisionEntity(
                        noteId = existing.id,
                        title = existing.title,
                        contentMarkdown = existing.contentMarkdown,
                        createdAtMillis = now,
                    )
                )
                dao.trimRevisionsForNote(existing.id, MAX_REVISIONS_PER_NOTE)
            }
        }

        val createdAt = when {
            existing != null && existing.createdAtMillis > 0L -> existing.createdAtMillis
            note.createdAtMillis > 0L -> note.createdAtMillis
            else -> now
        }
        val reminderAtMillisToStore = note.reminderAtMillis?.takeIf { it > 0L }
            ?: existing?.reminderAtMillis
        val manualSortOrderToStore = if (existing != null && note.manualSortOrder == 0) {
            existing.manualSortOrder
        } else {
            note.manualSortOrder
        }
        val paperStyleToStore = if (existing != null && note.paperStyle == NotePaperStyle.PLAIN) {
            NotePaperStyle.fromStorage(existing.paperStyle).name
        } else {
            note.paperStyle.name
        }
        val fontStyleToStore = if (existing != null && note.fontStyle == NoteFontStyle.DEFAULT) {
            NoteFontStyle.fromStorage(existing.fontStyle).name
        } else {
            note.fontStyle.name
        }
        val normalizedNoteBadge = sanitizeBadgeKey(note.badgeKey)
        val badgeKeyToStore = if (existing != null && normalizedNoteBadge.isEmpty()) {
            sanitizeBadgeKey(existing.badgeKey)
        } else {
            normalizedNoteBadge
        }
        return NoteEntity(
            id = existing?.id ?: 0L,
            uid = existing?.uid?.ifBlank { resolvedUid } ?: resolvedUid,
            notebookId = targetNotebookId,
            title = note.title,
            contentMarkdown = contentToStore,
            tagsCsv = tagsCsvToStore,
            colorArgb = note.colorArgb,
            isPinned = note.isPinned,
            isArchived = note.isArchived,
            isTrashed = note.isTrashed,
            isLocked = preserveLocked,
            encryptedPayload = encryptedPayloadToStore,
            createdAtMillis = createdAt,
            updatedAtMillis = now,
            trashedAtMillis = if (note.isTrashed) note.trashedAtMillis ?: now else null,
            reminderAtMillis = reminderAtMillisToStore,
            manualSortOrder = manualSortOrderToStore,
            paperStyle = paperStyleToStore,
            fontStyle = fontStyleToStore,
            badgeKey = badgeKeyToStore,
        )
    }

    private suspend fun <T> withNoteUidLock(uid: String, block: suspend () -> T): T {
        val entry = synchronized(uidLockTableGuard) {
            noteUidLocks.getOrPut(uid) { RefCountedMutex() }.also { it.waiters++ }
        }
        return try {
            entry.mutex.withLock { block() }
        } finally {
            synchronized(uidLockTableGuard) {
                entry.waiters--
                if (entry.waiters <= 0 && noteUidLocks[uid] === entry) {
                    noteUidLocks.remove(uid)
                }
            }
        }
    }

    suspend fun getNoteById(id: Long): NoteItem? = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext null
        dao.getNoteById(id)?.toDomain()
    }

    suspend fun getNoteByUid(uid: String): NoteItem? = withContext(ioDispatcher) {
        val trimmed = uid.trim()
        if (trimmed.isEmpty()) return@withContext null
        dao.getNoteByUid(trimmed)?.toDomain()
    }

    suspend fun lockNote(noteId: Long, passphrase: CharArray): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                runCatchingCancellable {
                    require(noteId > 0L) { "Invalid note id: $noteId" }
                    val initial = dao.getNoteById(noteId)
                        ?: throw IllegalArgumentException("Note not found: $noteId")
                    withNoteUidLock(initial.uid.ifBlank { "id:$noteId" }) {
                        val existing = dao.getNoteById(noteId)
                            ?: throw IllegalArgumentException("Note not found: $noteId")
                        check(!existing.isLocked) { "Note is already locked" }
                        val encrypted = LockedNoteCrypto.encryptBody(existing.contentMarkdown, passphrase)
                        val now = System.currentTimeMillis()
                        database.withTransaction {
                            dao.updateNote(
                                existing.copy(
                                    contentMarkdown = "",
                                    tagsCsv = "",
                                    isLocked = true,
                                    encryptedPayload = encrypted,
                                    updatedAtMillis = now,
                                )
                            )
                            dao.deleteRevisionsForNote(noteId)
                        }
                    }
                    Unit
                }
            } finally {
                LockedNoteCrypto.wipeChars(passphrase)
            }
        }

    suspend fun unlockNoteContent(noteId: Long, passphrase: CharArray): Result<String> =
        withContext(ioDispatcher) {
            try {
                runCatchingCancellable {
                    require(noteId > 0L) { "Invalid note id: $noteId" }
                    val existing = dao.getNoteById(noteId)
                        ?: throw IllegalArgumentException("Note not found: $noteId")
                    check(existing.isLocked) { "Note is not locked" }
                    val payload = existing.encryptedPayload
                        ?: throw IllegalStateException("Locked note has no encrypted payload")
                    LockedNoteCrypto.decryptBody(payload, passphrase)
                }
            } finally {
                LockedNoteCrypto.wipeChars(passphrase)
            }
        }

    suspend fun removeLock(noteId: Long, passphrase: CharArray): Result<String> =
        withContext(ioDispatcher) {
            try {
                runCatchingCancellable {
                    require(noteId > 0L) { "Invalid note id: $noteId" }
                    val initial = dao.getNoteById(noteId)
                        ?: throw IllegalArgumentException("Note not found: $noteId")
                    withNoteUidLock(initial.uid.ifBlank { "id:$noteId" }) {
                        val existing = dao.getNoteById(noteId)
                            ?: throw IllegalArgumentException("Note not found: $noteId")
                        check(existing.isLocked) { "Note is not locked" }
                        val payload = existing.encryptedPayload
                            ?: throw IllegalStateException("Locked note has no encrypted payload")
                        val plaintext = LockedNoteCrypto.decryptBody(payload, passphrase)
                        val restoredTagsCsv = mergeTags(emptyList(), plaintext).joinToString(",")
                        val now = System.currentTimeMillis()
                        dao.updateNote(
                            existing.copy(
                                contentMarkdown = plaintext,
                                tagsCsv = restoredTagsCsv,
                                isLocked = false,
                                encryptedPayload = null,
                                updatedAtMillis = now,
                            )
                        )
                        plaintext
                    }
                }
            } finally {
                LockedNoteCrypto.wipeChars(passphrase)
            }
        }

    suspend fun saveLockedNoteContent(
        noteId: Long,
        newPlaintext: String,
        passphrase: CharArray,
    ): Result<Unit> = withContext(ioDispatcher) {
        try {
            runCatchingCancellable {
                require(noteId > 0L) { "Invalid note id: $noteId" }
                val initial = dao.getNoteById(noteId)
                    ?: throw IllegalArgumentException("Note not found: $noteId")
                withNoteUidLock(initial.uid.ifBlank { "id:$noteId" }) {
                    val existing = dao.getNoteById(noteId)
                        ?: throw IllegalArgumentException("Note not found: $noteId")
                    check(existing.isLocked) { "Note is not locked" }
                    val currentPayload = existing.encryptedPayload
                        ?: throw IllegalStateException("Locked note has no encrypted payload")
                    // Verify passphrase matches existing payload before overwriting it.
                    LockedNoteCrypto.decryptBody(currentPayload, passphrase)
                    val reencrypted = LockedNoteCrypto.encryptBody(newPlaintext, passphrase)
                    val now = System.currentTimeMillis()
                    database.withTransaction {
                        dao.updateNote(
                            existing.copy(
                                contentMarkdown = "",
                                tagsCsv = "",
                                isLocked = true,
                                encryptedPayload = reencrypted,
                                updatedAtMillis = now,
                            )
                        )
                        dao.deleteRevisionsForNote(noteId)
                    }
                }
                Unit
            }
        } finally {
            LockedNoteCrypto.wipeChars(passphrase)
        }
    }

    /**
     * Sets the note's pin state explicitly to [pinned] (target boolean state, never inverted).
     */
    suspend fun setPinned(id: Long, pinned: Boolean) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        dao.setPinned(id, pinned)
    }

    /**
     * Atomically flips the persisted `isPinned` flag for note [id].
     *
     * @return the new persisted `isPinned` value, or `null` if the note does not exist.
     */
    suspend fun togglePin(id: Long): Boolean? = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext null
        database.withTransaction {
            val existing = dao.getNoteById(id) ?: return@withTransaction null
            val nextPinned = !existing.isPinned
            dao.setPinned(id, nextPinned)
            nextPinned
        }
    }

    suspend fun setArchived(id: Long, archived: Boolean) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        dao.setArchived(id, archived)
    }

    suspend fun moveToTrash(id: Long) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        dao.setTrashed(id, trashed = true, trashedAtMillis = System.currentTimeMillis())
    }

    suspend fun restoreFromTrash(id: Long) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        dao.setTrashed(id, trashed = false, trashedAtMillis = null)
    }

    suspend fun updateReminder(noteId: Long, reminderAtMillis: Long?) {
        if (noteId <= 0L) return
        val sanitizedReminder = reminderAtMillis?.takeIf { it > 0L }
        withContext(ioDispatcher) {
            dao.updateReminder(noteId, sanitizedReminder)
        }
    }

    suspend fun getNotesWithFutureReminders(
        nowMillis: Long = System.currentTimeMillis(),
    ): List<NoteItem> = withContext(ioDispatcher) {
        dao.getNotesWithFutureReminders(nowMillis).map { it.toDomain() }
    }

    suspend fun updateManualSortOrders(orderedNoteIds: List<Long>) {
        val updates = computeManualSortUpdates(orderedNoteIds)
        if (updates.isEmpty()) return
        withContext(ioDispatcher) {
            database.withTransaction {
                for ((noteId, sortOrder) in updates) {
                    dao.updateManualSortOrder(noteId, sortOrder)
                }
            }
        }
    }

    suspend fun updateNoteAppearance(
        noteId: Long,
        paperStyle: NotePaperStyle,
        fontStyle: NoteFontStyle,
        badgeKey: String,
    ) {
        if (noteId <= 0L) return
        val sanitizedBadge = sanitizeBadgeKey(badgeKey)
        withContext(ioDispatcher) {
            dao.updateNoteAppearance(
                id = noteId,
                paperStyle = paperStyle.name,
                fontStyle = fontStyle.name,
                badgeKey = sanitizedBadge,
            )
        }
    }

    suspend fun getWidgetNotes(limit: Int = 5): List<NoteItem> = withContext(ioDispatcher) {
        if (limit <= 0) return@withContext emptyList()
        dao.getPinnedOrRecentNotesForWidget(limit.coerceAtMost(MAX_WIDGET_NOTES_LIMIT))
            .map { it.toDomain() }
    }

    suspend fun deletePermanently(id: Long) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        val (attachments, stillReferencedPaths) = database.withTransaction {
            val existingAttachments = dao.getAttachments(id)
            dao.deleteAttachmentsForNote(id)
            dao.deleteRevisionsForNote(id)
            dao.deleteNoteById(id)
            val remaining = if (existingAttachments.isEmpty()) {
                emptySet()
            } else {
                dao.getAllAttachmentPaths().mapTo(HashSet()) { it.trim() }
            }
            existingAttachments to remaining
        }
        deleteUnreferencedAttachmentFiles(attachments, stillReferencedPaths)
    }

    suspend fun emptyTrash(): Int = withContext(ioDispatcher) {
        val (deletedCount, attachments, stillReferencedPaths) = database.withTransaction {
            val trashed = dao.getTrashedNotes()
            if (trashed.isEmpty()) {
                return@withTransaction Triple(0, emptyList<NoteAttachmentEntity>(), emptySet<String>())
            }
            val collected = ArrayList<NoteAttachmentEntity>()
            for (note in trashed) {
                collected.addAll(dao.getAttachments(note.id))
                dao.deleteAttachmentsForNote(note.id)
                dao.deleteRevisionsForNote(note.id)
                dao.deleteNoteById(note.id)
            }
            val remaining = if (collected.isEmpty()) {
                emptySet()
            } else {
                dao.getAllAttachmentPaths().mapTo(HashSet()) { it.trim() }
            }
            Triple(trashed.size, collected, remaining)
        }
        deleteUnreferencedAttachmentFiles(attachments, stillReferencedPaths)
        deletedCount
    }

    suspend fun purgeOldTrash(maxAgeDays: Long = DEFAULT_TRASH_MAX_AGE_DAYS): Int =
        withContext(ioDispatcher) {
            val cutoffMillis = System.currentTimeMillis() - maxAgeDays.coerceAtLeast(0L) * MILLIS_PER_DAY
            val (deletedCount, attachments, stillReferencedPaths) = database.withTransaction {
                val expired = dao.getExpiredTrashedNotes(cutoffMillis)
                if (expired.isEmpty()) {
                    return@withTransaction Triple(0, emptyList<NoteAttachmentEntity>(), emptySet<String>())
                }
                val collected = ArrayList<NoteAttachmentEntity>()
                for (note in expired) {
                    collected.addAll(dao.getAttachments(note.id))
                    dao.deleteAttachmentsForNote(note.id)
                    dao.deleteRevisionsForNote(note.id)
                    dao.deleteNoteById(note.id)
                }
                val remaining = if (collected.isEmpty()) {
                    emptySet()
                } else {
                    dao.getAllAttachmentPaths().mapTo(HashSet()) { it.trim() }
                }
                Triple(expired.size, collected, remaining)
            }
            deleteUnreferencedAttachmentFiles(attachments, stillReferencedPaths)
            deletedCount
        }

    // Search
    suspend fun searchNotes(query: String): List<NoteItem> = withContext(ioDispatcher) {
        val ftsQuery = sanitizeFtsQuery(query)
        if (ftsQuery.isEmpty()) return@withContext emptyList()
        dao.searchNotesFts(ftsQuery).map { it.toDomain() }
    }

    // Attachment CRUD
    suspend fun addAttachment(
        noteId: Long,
        kind: AttachmentKind,
        relativePath: String,
        mimeType: String,
        sizeBytes: Long,
        durationMillis: Long? = null,
    ): Long = withContext(ioDispatcher) {
        require(noteId > 0L) { "Note id must be positive" }
        require(sizeBytes >= 0L) { "Attachment size must be non-negative" }
        val trimmedPath = relativePath.trim()
        require(resolveContainedAttachmentFile(trimmedPath) != null) {
            "Attachment path must reside within $ATTACHMENTS_DIR_NAME/"
        }
        dao.insertAttachment(
            NoteAttachmentEntity(
                noteId = noteId,
                kind = kind.name,
                relativePath = trimmedPath,
                mimeType = mimeType.trim(),
                sizeBytes = sizeBytes,
                durationMillis = durationMillis,
                createdAtMillis = System.currentTimeMillis(),
            )
        )
    }

    suspend fun deleteAttachment(attachmentId: Long) = withContext(ioDispatcher) {
        if (attachmentId <= 0L) return@withContext
        val (removed, stillReferencedPaths) = database.withTransaction {
            val existing = dao.getAttachmentById(attachmentId)
            if (existing != null) {
                dao.deleteAttachmentById(attachmentId)
            }
            val remaining = if (existing == null) {
                emptySet()
            } else {
                dao.getAllAttachmentPaths().mapTo(HashSet()) { it.trim() }
            }
            existing to remaining
        }
        if (removed != null) {
            deleteUnreferencedAttachmentFiles(listOf(removed), stillReferencedPaths)
        }
    }

    /**
     * Deletes orphaned attachment files (images, sketches, voice memos) inside app-private
     * `files/attachments/` that are not referenced by any `note_attachments` row and are older
     * than [minAgeMillis], avoiding interference with active recordings or in-flight imports.
     */
    suspend fun cleanupOrphanAttachmentFiles(
        minAgeMillis: Long = ORPHAN_ATTACHMENT_MIN_AGE_MS,
    ): Int = withContext(ioDispatcher) {
        val rootDir = File(appContext.filesDir, ATTACHMENTS_DIR_NAME)
        val canonicalRoot = runCatchingCancellable { rootDir.canonicalFile }.getOrNull()
            ?: return@withContext 0
        if (!canonicalRoot.isDirectory) return@withContext 0

        val referencedPaths = dao.getAllAttachmentPaths()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toHashSet()
        NoteAttachmentHelper.cleanupOrphanFilesInRoot(
            rootDir = File(appContext.filesDir, ATTACHMENTS_DIR_NAME),
            referencedPaths = referencedPaths,
            gracePeriodMs = minAgeMillis.coerceAtLeast(0L),
        )
    }

    private suspend fun ensureDefaultNotebookEntities(): List<NotebookEntity> {
        val current = dao.getNotebooks()
        if (current.isNotEmpty()) return current
        return defaultNotebookMutex.withLock {
            val rechecked = dao.getNotebooks()
            if (rechecked.isNotEmpty()) return@withLock rechecked
            val defaultName = if (isRussianLocale()) "Общие" else "General"
            dao.upsertNotebook(
                NotebookEntity(
                    name = defaultName,
                    colorArgb = DEFAULT_NOTEBOOK_COLOR_ARGB,
                    isDefault = true,
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
            dao.getNotebooks()
        }
    }

    private fun resolveContainedAttachmentFile(relativePath: String): File? =
        NoteAttachmentHelper.resolveContainedFile(appContext, relativePath)

    private fun isSafeRelativeAttachmentPath(relativePath: String): Boolean {
        if (relativePath.isBlank()) return false
        if (relativePath.contains('\u0000')) return false
        if (relativePath.contains('\\')) return false
        if (relativePath.startsWith('/')) return false
        if (File(relativePath).isAbsolute) return false
        return relativePath.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    private fun deleteUnreferencedAttachmentFiles(
        candidates: List<NoteAttachmentEntity>,
        stillReferencedPaths: Set<String>,
    ) {
        if (candidates.isEmpty()) return
        val referencedCanonicalPaths = stillReferencedPaths
            .asSequence()
            .mapNotNull { resolveContainedAttachmentFile(it)?.path }
            .toHashSet()
        for (attachment in candidates) {
            val normalized = attachment.relativePath.trim()
            if (normalized in stillReferencedPaths) continue
            val target = resolveContainedAttachmentFile(normalized) ?: continue
            if (target.path in referencedCanonicalPaths) continue
            deleteAttachmentFileSafely(target)
        }
    }

    private fun deleteAttachmentFileSafely(target: File) {
        if (target.exists() && target.isFile) {
            runCatchingCancellable { target.delete() }
        }
    }

    private fun isRussianLocale(): Boolean = Locale.getDefault().language == "ru"

    private fun generateUid(): String = "${UUID.randomUUID()}@$UID_DOMAIN"

    private fun mergeTags(explicitTags: List<String>, markdown: String): List<String> {
        val merged = LinkedHashSet<String>()
        for (raw in explicitTags) {
            val normalized = raw.trim().removePrefix("#").trim().lowercase(Locale.ROOT)
            if (normalized.isNotEmpty()) {
                merged.add(normalized)
            }
        }
        merged.addAll(WikilinkParser.extractTags(markdown))
        return merged.toList()
    }

    private fun parseTagsCsv(tagsCsv: String): List<String> {
        if (tagsCsv.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (part in tagsCsv.split(',')) {
            val normalized = part.trim()
            if (normalized.isNotEmpty()) {
                seen.add(normalized)
            }
        }
        return seen.toList()
    }

    private fun NotebookEntity.toDomain(): Notebook = Notebook(
        id = id,
        name = name,
        colorArgb = colorArgb,
        isDefault = isDefault,
        createdAtMillis = createdAtMillis,
    )

    private fun sanitizeBadgeKey(raw: String?): String {
        val candidate = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return if (NoteBadgeCatalog.isValidKey(candidate)) candidate else ""
    }

    private fun NoteEntity.toDomain(): NoteItem {
        val hasPayload = encryptedPayload != null && encryptedPayload.isNotEmpty()
        val effectiveLocked = isLocked || hasPayload
        return NoteItem(
            id = id,
            uid = uid,
            notebookId = notebookId,
            title = title,
            contentMarkdown = if (effectiveLocked) "" else contentMarkdown,
            tags = if (effectiveLocked) emptyList() else parseTagsCsv(tagsCsv),
            colorArgb = colorArgb,
            isPinned = isPinned,
            isArchived = isArchived,
            isTrashed = isTrashed,
            isLocked = effectiveLocked,
            hasEncryptedPayload = hasPayload,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
            trashedAtMillis = trashedAtMillis,
            reminderAtMillis = reminderAtMillis,
            manualSortOrder = manualSortOrder,
            paperStyle = NotePaperStyle.fromStorage(paperStyle),
            fontStyle = NoteFontStyle.fromStorage(fontStyle),
            badgeKey = sanitizeBadgeKey(badgeKey),
        )
    }

    private fun NoteRevisionEntity.toDomain(): NoteRevision = NoteRevision(
        id = id,
        noteId = noteId,
        title = title,
        contentMarkdown = contentMarkdown,
        createdAtMillis = createdAtMillis,
    )

    private fun NoteAttachmentEntity.toDomain(): NoteAttachment = NoteAttachment(
        id = id,
        noteId = noteId,
        kind = runCatching { AttachmentKind.valueOf(kind) }.getOrDefault(AttachmentKind.IMAGE),
        relativePath = relativePath,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        durationMillis = durationMillis,
        createdAtMillis = createdAtMillis,
    )

    companion object {
        const val PREFS_NAME: String = "pharos_notes_prefs"
        const val KEY_VOICE_RECORDING_LEGAL_CONSENT: String = "voice_recording_legal_consent_acknowledged"
        const val KEY_OPEN_ATTACHMENTS_ONLY_IN_ARCA: String = "open_attachments_only_in_arca"
        const val MAX_REVISIONS_PER_NOTE: Int = 30
        const val DEFAULT_TRASH_MAX_AGE_DAYS: Long = 30L
        const val ATTACHMENTS_DIR_NAME: String = "attachments"
        const val ORPHAN_ATTACHMENT_MIN_AGE_MS: Long = 10L * 60L * 1_000L

        private const val INVALID_NOTE_ID = -1L
        private const val MAX_WIDGET_NOTES_LIMIT = 500
        private const val MILLIS_PER_DAY = 86_400_000L
        private const val UID_DOMAIN = "pharos.local"
        private const val MAX_SEARCH_TOKENS = 32
        private val FTS_TOKEN_REGEX = Regex("""[\p{L}\p{N}]+""")

        fun sanitizeFtsQuery(raw: String): String {
            if (raw.isBlank()) return ""
            return FTS_TOKEN_REGEX.findAll(raw)
                .map { it.value.lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() }
                .take(MAX_SEARCH_TOKENS)
                .joinToString(" ") { "$it*" }
        }
    }
}
