package team.pharos.notes.data

import android.content.Context
import androidx.room.withTransaction
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import team.pharos.notes.core.AttachmentKind
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteRevision
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.crypto.LockedNoteCrypto

class NotesRepository(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val appContext = context.applicationContext
    private val database: PharosNotesDatabase = PharosNotesDatabase.getInstance(appContext)
    private val dao: PharosNotesDao = database.notesDao()
    private val defaultNotebookMutex = Mutex()

    suspend fun ensureDefaultNotebook(): List<Notebook> = withContext(ioDispatcher) {
        ensureDefaultNotebookEntities().map { it.toDomain() }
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
        ensureDefaultNotebookEntities()
        dao.upsertNotebook(
            NotebookEntity(
                name = trimmedName,
                colorArgb = colorArgb,
                isDefault = false,
                createdAtMillis = System.currentTimeMillis(),
            )
        )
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
    suspend fun saveNote(
        note: NoteItem,
        createRevisionSnapshot: Boolean = true,
    ): Long = withContext(ioDispatcher) {
        val notebooks = ensureDefaultNotebookEntities()
        val defaultNotebookId = notebooks.firstOrNull { it.isDefault }?.id ?: notebooks.first().id
        val validNotebookIds = notebooks.mapTo(HashSet()) { it.id }
        val targetNotebookId = if (note.notebookId in validNotebookIds) note.notebookId else defaultNotebookId
        val now = System.currentTimeMillis()
        val resolvedUid = note.uid.trim().ifBlank { generateUid() }

        database.withTransaction {
            val existing = if (note.id > 0L) dao.getNoteById(note.id) else null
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
                note.createdAtMillis > 0L -> note.createdAtMillis
                existing != null && existing.createdAtMillis > 0L -> existing.createdAtMillis
                else -> now
            }
            val entity = NoteEntity(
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
            )

            if (existing != null) {
                dao.updateNote(entity)
                existing.id
            } else {
                dao.upsertNote(entity)
            }
        }
    }

    suspend fun getNoteById(id: Long): NoteItem? = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext null
        dao.getNoteById(id)?.toDomain()
    }

    suspend fun lockNote(noteId: Long, passphrase: CharArray): Result<Unit> =
        withContext(ioDispatcher) {
            try {
                if (noteId <= 0L) {
                    return@withContext Result.failure(IllegalArgumentException("Invalid note id: $noteId"))
                }
                val existing = dao.getNoteById(noteId)
                    ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
                if (existing.isLocked) {
                    return@withContext Result.failure(IllegalStateException("Note is already locked"))
                }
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
                Result.success(Unit)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            } finally {
                LockedNoteCrypto.wipeChars(passphrase)
            }
        }

    suspend fun unlockNoteContent(noteId: Long, passphrase: CharArray): Result<String> =
        withContext(ioDispatcher) {
            try {
                if (noteId <= 0L) {
                    return@withContext Result.failure(IllegalArgumentException("Invalid note id: $noteId"))
                }
                val existing = dao.getNoteById(noteId)
                    ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
                if (!existing.isLocked) {
                    return@withContext Result.failure(IllegalStateException("Note is not locked"))
                }
                val payload = existing.encryptedPayload
                    ?: return@withContext Result.failure(IllegalStateException("Locked note has no encrypted payload"))
                Result.success(LockedNoteCrypto.decryptBody(payload, passphrase))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
            } finally {
                LockedNoteCrypto.wipeChars(passphrase)
            }
        }

    suspend fun removeLock(noteId: Long, passphrase: CharArray): Result<String> =
        withContext(ioDispatcher) {
            try {
                if (noteId <= 0L) {
                    return@withContext Result.failure(IllegalArgumentException("Invalid note id: $noteId"))
                }
                val existing = dao.getNoteById(noteId)
                    ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
                if (!existing.isLocked) {
                    return@withContext Result.failure(IllegalStateException("Note is not locked"))
                }
                val payload = existing.encryptedPayload
                    ?: return@withContext Result.failure(IllegalStateException("Locked note has no encrypted payload"))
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
                Result.success(plaintext)
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                Result.failure(t)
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
            if (noteId <= 0L) {
                return@withContext Result.failure(IllegalArgumentException("Invalid note id: $noteId"))
            }
            val existing = dao.getNoteById(noteId)
                ?: return@withContext Result.failure(IllegalArgumentException("Note not found: $noteId"))
            if (!existing.isLocked) {
                return@withContext Result.failure(IllegalStateException("Note is not locked"))
            }
            val currentPayload = existing.encryptedPayload
                ?: return@withContext Result.failure(IllegalStateException("Locked note has no encrypted payload"))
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
            Result.success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Result.failure(t)
        } finally {
            LockedNoteCrypto.wipeChars(passphrase)
        }
    }

    suspend fun setPinned(id: Long, pinned: Boolean) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        dao.setPinned(id, pinned)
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

    suspend fun deletePermanently(id: Long) = withContext(ioDispatcher) {
        if (id <= 0L) return@withContext
        val attachments = database.withTransaction {
            val existingAttachments = dao.getAttachments(id)
            dao.deleteAttachmentsForNote(id)
            dao.deleteRevisionsForNote(id)
            dao.deleteNoteById(id)
            existingAttachments
        }
        attachments.forEach { deleteAttachmentFileSafely(it.relativePath) }
    }

    suspend fun emptyTrash(): Int = withContext(ioDispatcher) {
        val (deletedCount, attachments) = database.withTransaction {
            val trashed = dao.getAllNotes().filter { it.isTrashed }
            if (trashed.isEmpty()) {
                return@withTransaction 0 to emptyList<NoteAttachmentEntity>()
            }
            val collected = ArrayList<NoteAttachmentEntity>()
            for (note in trashed) {
                collected.addAll(dao.getAttachments(note.id))
                dao.deleteAttachmentsForNote(note.id)
                dao.deleteRevisionsForNote(note.id)
                dao.deleteNoteById(note.id)
            }
            trashed.size to collected
        }
        attachments.forEach { deleteAttachmentFileSafely(it.relativePath) }
        deletedCount
    }

    suspend fun purgeOldTrash(maxAgeDays: Long = DEFAULT_TRASH_MAX_AGE_DAYS): Int =
        withContext(ioDispatcher) {
            val cutoffMillis = System.currentTimeMillis() - maxAgeDays.coerceAtLeast(0L) * MILLIS_PER_DAY
            val (deletedCount, attachments) = database.withTransaction {
                val expired = dao.getAllNotes().filter { note ->
                    note.isTrashed && note.trashedAtMillis != null && note.trashedAtMillis < cutoffMillis
                }
                if (expired.isEmpty()) {
                    return@withTransaction 0 to emptyList<NoteAttachmentEntity>()
                }
                val collected = ArrayList<NoteAttachmentEntity>()
                for (note in expired) {
                    collected.addAll(dao.getAttachments(note.id))
                    dao.deleteAttachmentsForNote(note.id)
                    dao.deleteRevisionsForNote(note.id)
                    dao.deleteNoteById(note.id)
                }
                expired.size to collected
            }
            attachments.forEach { deleteAttachmentFileSafely(it.relativePath) }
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
        val removed = database.withTransaction {
            val existing = dao.getAllAttachments().firstOrNull { it.id == attachmentId }
            if (existing != null) {
                dao.deleteAttachmentById(attachmentId)
            }
            existing
        }
        if (removed != null) {
            deleteAttachmentFileSafely(removed.relativePath)
        }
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

    private fun resolveContainedAttachmentFile(relativePath: String): File? {
        if (relativePath.isEmpty() || relativePath.contains('\u0000')) return null
        val candidate = File(relativePath)
        if (candidate.isAbsolute) return null
        val rootDir = File(appContext.filesDir, ATTACHMENTS_DIR_NAME)
        val canonicalRoot = runCatching { rootDir.canonicalFile }.getOrNull() ?: return null
        val canonicalTarget = runCatching { File(canonicalRoot, relativePath).canonicalFile }.getOrNull()
            ?: return null
        val rootPath = canonicalRoot.path
        val rootPrefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
        if (!canonicalTarget.path.startsWith(rootPrefix)) return null
        return canonicalTarget
    }

    private fun deleteAttachmentFileSafely(relativePath: String) {
        val target = resolveContainedAttachmentFile(relativePath.trim()) ?: return
        if (target.exists() && target.isFile) {
            runCatching { target.delete() }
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

    private fun NoteEntity.toDomain(): NoteItem = NoteItem(
        id = id,
        uid = uid,
        notebookId = notebookId,
        title = title,
        contentMarkdown = contentMarkdown,
        tags = parseTagsCsv(tagsCsv),
        colorArgb = colorArgb,
        isPinned = isPinned,
        isArchived = isArchived,
        isTrashed = isTrashed,
        isLocked = isLocked,
        hasEncryptedPayload = encryptedPayload != null && encryptedPayload.isNotEmpty(),
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis,
        trashedAtMillis = trashedAtMillis,
    )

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
        const val MAX_REVISIONS_PER_NOTE: Int = 30
        const val DEFAULT_TRASH_MAX_AGE_DAYS: Long = 30L
        const val ATTACHMENTS_DIR_NAME: String = "attachments"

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
