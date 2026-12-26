package team.pharos.contacts.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import team.pharos.common.ContactRecord
import team.pharos.common.runCatchingCancellable

/**
 * Coordinates the Room undo operation journal and soft-delete trash bin using
 * [ContactSnapshotCodec] for pure-Kotlin JSON persistence.
 */
class ContactUndoRepository(
    private val dao: PharosContactsDao,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    suspend fun recordUndo(operationType: String, snapshot: ContactRecord) {
        recordUndoBatch(operationType, listOf(snapshot))
    }

    suspend fun recordUndoBatch(operationType: String, contacts: List<ContactRecord>) {
        if (contacts.isEmpty()) return
        val normalizedType = operationType.trim()
        require(normalizedType.isNotEmpty()) { "operationType must not be blank" }
        val encoded = ContactSnapshotCodec.encodeList(contacts)
        val latest = dao.latestUndo()
        if (latest != null && latest.operationType == normalizedType && latest.snapshot == encoded) {
            return
        }
        dao.addUndo(
            UndoOperationLogEntity(
                operationType = normalizedType,
                snapshot = encoded,
                createdAt = nowMillis()
            )
        )
        dao.pruneUndoHistory(PharosContactsDatabase.MAX_UNDO_ENTRIES)
    }

    /**
     * Commits the latest undo operation via [commitWrite] before removing the DB row.
     * If decoding or [commitWrite] fails, the undo row remains intact.
     */
    suspend fun popLatestUndo(
        commitWrite: suspend (operationType: String, contacts: List<ContactRecord>) -> Boolean
    ): Result<Pair<String, List<ContactRecord>>> {
        val entry = dao.latestUndo()
            ?: return Result.failure(NoSuchElementException("No undo operation available"))
        val decoded = decodeSnapshotContacts(entry.snapshot)
            ?: return Result.failure(IllegalStateException("Undo snapshot is invalid or corrupted"))
        val committed = try {
            commitWrite(entry.operationType, decoded)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return Result.failure(error)
        }
        if (!committed) {
            return Result.failure(IllegalStateException("Failed to apply undo to contacts provider"))
        }
        dao.deleteUndo(entry.id)
        return Result.success(entry.operationType to decoded)
    }

    @Deprecated(
        message = "Use popLatestUndo(commitWrite) so the ContactsProvider write commits before deleting the DB row.",
        replaceWith = ReplaceWith("popLatestUndo(commitWrite)")
    )
    suspend fun popLatestUndo(): Pair<String, List<ContactRecord>>? {
        val entry = dao.latestUndo() ?: return null
        val decoded = decodeSnapshotContacts(entry.snapshot) ?: return null
        dao.deleteUndo(entry.id)
        return entry.operationType to decoded
    }

    suspend fun moveToTrash(contact: ContactRecord): Long {
        val encoded = ContactSnapshotCodec.encode(contact)
        val existing = if (contact.id > 0L) {
            dao.getTrashedContactByOriginalId(contact.id)
        } else {
            null
        }
        return if (existing != null) {
            dao.upsertTrashedContact(
                TrashedContactEntity(
                    trashId = existing.trashId,
                    originalContactId = contact.id,
                    displayName = contact.displayName,
                    snapshotJson = encoded,
                    deletedAtMillis = nowMillis()
                )
            )
        } else {
            dao.insertTrashedContact(
                TrashedContactEntity(
                    originalContactId = contact.id,
                    displayName = contact.displayName,
                    snapshotJson = encoded,
                    deletedAtMillis = nowMillis()
                )
            )
        }
    }

    /**
     * Restores a trashed contact via [commitWrite] before removing the trash DB row.
     * If decoding or [commitWrite] fails, the trash row remains intact.
     */
    suspend fun restoreFromTrash(
        trashId: Long,
        commitWrite: suspend (ContactRecord) -> Boolean
    ): Result<ContactRecord> {
        val entry = dao.getTrashedContact(trashId)
            ?: return Result.failure(NoSuchElementException("Trash entry not found"))
        val decoded = runCatchingCancellable { ContactSnapshotCodec.decode(entry.snapshotJson) }.getOrNull()
            ?: return Result.failure(IllegalStateException("Trashed contact snapshot is invalid or corrupted"))
        val committed = try {
            commitWrite(decoded)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return Result.failure(error)
        }
        if (!committed) {
            return Result.failure(IllegalStateException("Failed to restore contact to provider"))
        }
        dao.deleteTrashedContact(trashId)
        return Result.success(decoded)
    }

    @Deprecated(
        message = "Use restoreFromTrash(trashId, commitWrite) so the ContactsProvider write commits before deleting the DB row.",
        replaceWith = ReplaceWith("restoreFromTrash(trashId, commitWrite)")
    )
    suspend fun restoreFromTrash(trashId: Long): ContactRecord? {
        val entry = dao.getTrashedContact(trashId) ?: return null
        val decoded = runCatchingCancellable { ContactSnapshotCodec.decode(entry.snapshotJson) }.getOrNull()
            ?: return null
        dao.deleteTrashedContact(trashId)
        return decoded
    }

    fun observeTrash(): Flow<List<TrashedContactEntity>> = dao.observeTrash()

    fun observeUndoHistory(): Flow<List<UndoOperationLogEntity>> =
        dao.observeUndoHistory(PharosContactsDatabase.MAX_UNDO_ENTRIES)

    suspend fun purgeExpiredTrash(
        maxAgeMillis: Long = PharosContactsDatabase.DEFAULT_TRASH_MAX_AGE_MILLIS
    ) {
        require(maxAgeMillis >= 0L) { "maxAgeMillis must be non-negative" }
        val cutoffMillis = (nowMillis() - maxAgeMillis).coerceAtLeast(0L)
        dao.purgeTrashOlderThan(cutoffMillis)
    }

    private fun decodeSnapshotContacts(raw: String): List<ContactRecord>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatchingCancellable {
            when (trimmed[0]) {
                '[' -> ContactSnapshotCodec.decodeList(trimmed)
                '{' -> listOf(ContactSnapshotCodec.decode(trimmed))
                else -> null
            }
        }.getOrNull()
    }
}
