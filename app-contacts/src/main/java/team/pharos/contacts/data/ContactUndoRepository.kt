package team.pharos.contacts.data

import kotlinx.coroutines.flow.Flow
import team.pharos.common.ContactRecord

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
        dao.addUndo(
            UndoOperationLogEntity(
                operationType = normalizedType,
                snapshot = encoded,
                createdAt = nowMillis()
            )
        )
        dao.pruneUndoHistory(PharosContactsDatabase.MAX_UNDO_ENTRIES)
    }

    suspend fun popLatestUndo(): Pair<String, List<ContactRecord>>? {
        val entry = dao.latestUndo() ?: return null
        dao.deleteUndo(entry.id)
        val decoded = decodeSnapshotContacts(entry.snapshot) ?: return null
        return entry.operationType to decoded
    }

    suspend fun moveToTrash(contact: ContactRecord): Long {
        val encoded = ContactSnapshotCodec.encode(contact)
        return dao.insertTrashedContact(
            TrashedContactEntity(
                originalContactId = contact.id,
                displayName = contact.displayName,
                snapshotJson = encoded,
                deletedAtMillis = nowMillis()
            )
        )
    }

    suspend fun restoreFromTrash(trashId: Long): ContactRecord? {
        val entry = dao.getTrashedContact(trashId) ?: return null
        val decoded = runCatching { ContactSnapshotCodec.decode(entry.snapshotJson) }.getOrNull()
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
        return runCatching {
            when (trimmed[0]) {
                '[' -> ContactSnapshotCodec.decodeList(trimmed)
                '{' -> listOf(ContactSnapshotCodec.decode(trimmed))
                else -> null
            }
        }.getOrNull()
    }
}
