package team.pharos.notes.sync

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import androidx.room.withTransaction
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.notes.BuildConfig
import team.pharos.notes.core.DEFAULT_NOTEBOOK_COLOR_ARGB
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NoteLinkColorStore
import team.pharos.notes.data.NotebookEntity
import team.pharos.notes.data.PharosNotesDao
import team.pharos.notes.data.PharosNotesDatabase
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState
import team.pharos.sync.SyncStatus
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncConflictEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.hlc.SharedPrefsHlcStore
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.providers.ProtonDriveSafBridge
import team.pharos.sync.ui.SyncSetupUiState

/**
 * Immutable snapshot of local notes storage used by [NotesSyncCodec] and
 * [NotesSyncController] for encrypted backups and HLC-based synchronization.
 */
data class NotesSyncSnapshot(
    val notebooks: List<NotebookEntity> = emptyList(),
    val notes: List<NoteEntity> = emptyList(),
    val linkColorsJson: String? = null
) {
    val totalItemCount: Int
        get() = notebooks.size + notes.size
}

/**
 * Pure-Kotlin versioned binary codec (`PHNOT1`) for [NotesSyncSnapshot].
 *
 * Uses strict length-prefixed UTF-8 encoding with zero `org.json` dependency so
 * round-trip and validation tests execute directly on the JVM. Output order is
 * canonicalized deterministically and preserves raw [NoteEntity.encryptedPayload]
 * bytes for locked notes.
 */
object NotesSyncCodec {
    const val MAGIC_TEXT: String = "PHNOT1"
    const val VERSION: Int = 1
    const val MAX_PAYLOAD_BYTES: Int = 16 * 1024 * 1024

    internal const val HEADER_BYTES: Int = 8
    private const val FLAGS_NONE: Byte = 0x00
    private const val FLAG_HAS_LINK_COLORS: Byte = 0x02
    private const val FLAG_FALSE: Byte = 0x00
    private const val FLAG_TRUE: Byte = 0x01

    private const val MAX_NOTEBOOKS: Int = 1_000
    private const val MAX_NOTES: Int = 50_000

    private const val MAX_NAME_BYTES: Int = 4 * 1024
    private const val MAX_UID_BYTES: Int = 1024
    private const val MAX_TITLE_BYTES: Int = 8 * 1024
    private const val MAX_CONTENT_BYTES: Int = 4 * 1024 * 1024
    private const val MAX_TAGS_BYTES: Int = 16 * 1024
    private const val MAX_ENCRYPTED_PAYLOAD_BYTES: Int = 4 * 1024 * 1024
    private const val MAX_LINK_COLORS_BYTES: Int = 64 * 1024

    private const val ENTITY_TYPE_NOTEBOOK: String = "notebook"
    private const val ENTITY_TYPE_NOTE: String = "note"
    private const val ENTITY_TYPE_LINK_COLORS: String = "meta_link_colors"
    private const val ENTITY_ID_LINK_COLORS: String = "meta:link_colors"

    private val MAGIC_BYTES: ByteArray = MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII)

    private val NOTEBOOK_COMPARATOR: Comparator<NotebookEntity> = compareBy(
        { it.id },
        { it.name },
        { it.colorArgb },
        { it.isDefault },
        { it.createdAtMillis }
    )

    private val NOTE_COMPARATOR: Comparator<NoteEntity> = Comparator { a, b ->
        var cmp = a.uid.compareTo(b.uid)
        if (cmp != 0) return@Comparator cmp
        cmp = a.id.compareTo(b.id)
        if (cmp != 0) return@Comparator cmp
        cmp = a.notebookId.compareTo(b.notebookId)
        if (cmp != 0) return@Comparator cmp
        cmp = a.title.compareTo(b.title)
        if (cmp != 0) return@Comparator cmp
        cmp = a.updatedAtMillis.compareTo(b.updatedAtMillis)
        if (cmp != 0) return@Comparator cmp
        cmp = a.createdAtMillis.compareTo(b.createdAtMillis)
        if (cmp != 0) return@Comparator cmp
        cmp = a.tagsCsv.compareTo(b.tagsCsv)
        if (cmp != 0) return@Comparator cmp
        cmp = a.colorArgb.compareTo(b.colorArgb)
        if (cmp != 0) return@Comparator cmp
        cmp = a.isPinned.compareTo(b.isPinned)
        if (cmp != 0) return@Comparator cmp
        cmp = a.isArchived.compareTo(b.isArchived)
        if (cmp != 0) return@Comparator cmp
        cmp = a.isTrashed.compareTo(b.isTrashed)
        if (cmp != 0) return@Comparator cmp
        cmp = a.isLocked.compareTo(b.isLocked)
        if (cmp != 0) return@Comparator cmp
        cmp = (a.trashedAtMillis ?: -1L).compareTo(b.trashedAtMillis ?: -1L)
        if (cmp != 0) return@Comparator cmp
        cmp = a.contentMarkdown.compareTo(b.contentMarkdown)
        if (cmp != 0) return@Comparator cmp
        compareByteArrays(a.encryptedPayload, b.encryptedPayload)
    }

    fun encode(snapshot: NotesSyncSnapshot): ByteArray {
        require(snapshot.notebooks.size <= MAX_NOTEBOOKS) { "Too many notebooks in snapshot" }
        require(snapshot.notes.size <= MAX_NOTES) { "Too many notes in snapshot" }

        val sortedNotebooks = snapshot.notebooks.sortedWith(NOTEBOOK_COMPARATOR)
        val sortedNotes = snapshot.notes.sortedWith(NOTE_COMPARATOR)

        val linkColorsJson = snapshot.linkColorsJson?.takeIf { it.isNotBlank() }
        val flags = if (linkColorsJson != null) FLAG_HAS_LINK_COLORS else FLAGS_NONE

        val estimatedSize = (HEADER_BYTES + 8 +
            sortedNotebooks.size * 48 +
            sortedNotes.size * 192 +
            (linkColorsJson?.length ?: 0)).coerceAtMost(MAX_PAYLOAD_BYTES)
        val writer = BoundedBinaryWriter(estimatedSize, MAX_PAYLOAD_BYTES)

        writer.writeRawBytes(MAGIC_BYTES)
        writer.writeByte(VERSION.toByte())
        writer.writeByte(flags)

        writer.writeInt(sortedNotebooks.size)
        for (notebook in sortedNotebooks) {
            writeNotebook(writer, notebook)
        }

        writer.writeInt(sortedNotes.size)
        for (note in sortedNotes) {
            writeNote(writer, note)
        }

        if (linkColorsJson != null) {
            writer.writeString(linkColorsJson, MAX_LINK_COLORS_BYTES)
        }

        return writer.toByteArray()
    }

    fun decode(bytes: ByteArray): NotesSyncSnapshot {
        require(bytes.size <= MAX_PAYLOAD_BYTES) {
            "Notes snapshot exceeds maximum allowed size of $MAX_PAYLOAD_BYTES bytes"
        }
        require(bytes.size >= HEADER_BYTES) { "Notes snapshot is truncated" }

        val reader = BoundedBinaryReader(bytes)
        val magic = reader.readRawBytes(MAGIC_BYTES.size)
        require(magic.contentEquals(MAGIC_BYTES)) { "Invalid notes snapshot header" }

        val version = reader.readByte().toInt() and 0xFF
        require(version == VERSION) { "Unsupported notes snapshot version: $version" }

        val flags = reader.readByte()
        require(flags == FLAGS_NONE || flags == FLAG_HAS_LINK_COLORS) {
            "Unsupported notes snapshot flags"
        }

        val notebookCount = reader.readInt()
        require(notebookCount in 0..MAX_NOTEBOOKS) { "Invalid notebook count: $notebookCount" }
        val notebooks = ArrayList<NotebookEntity>(notebookCount)
        repeat(notebookCount) {
            notebooks.add(readNotebook(reader))
        }

        val noteCount = reader.readInt()
        require(noteCount in 0..MAX_NOTES) { "Invalid note count: $noteCount" }
        val notes = ArrayList<NoteEntity>(noteCount)
        repeat(noteCount) {
            notes.add(readNote(reader))
        }

        val linkColorsJson = if (flags == FLAG_HAS_LINK_COLORS) {
            reader.readString(MAX_LINK_COLORS_BYTES).takeIf { it.isNotBlank() }
        } else {
            null
        }

        require(reader.remaining() == 0) { "Unexpected trailing bytes in notes snapshot" }

        return NotesSyncSnapshot(
            notebooks = notebooks,
            notes = notes,
            linkColorsJson = linkColorsJson
        )
    }

    fun toSyncEntities(
        snapshot: NotesSyncSnapshot,
        clock: HybridLogicalClock
    ): List<SyncEntity> {
        val sortedNotebooks = snapshot.notebooks.sortedWith(NOTEBOOK_COMPARATOR)
        val sortedNotes = snapshot.notes.sortedWith(NOTE_COMPARATOR)
        val entities = ArrayList<SyncEntity>(sortedNotebooks.size + sortedNotes.size)

        for (notebook in sortedNotebooks) {
            validateNotebook(notebook)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_NOTEBOOK:${notebook.id}",
                    entityType = ENTITY_TYPE_NOTEBOOK,
                    fields = mapOf(
                        "id" to SyncFieldValue(notebook.id.toString(), hlc),
                        "name" to SyncFieldValue(notebook.name, hlc),
                        "colorArgb" to SyncFieldValue(notebook.colorArgb.toString(), hlc),
                        "isDefault" to SyncFieldValue(notebook.isDefault.toString(), hlc),
                        "createdAtMillis" to SyncFieldValue(notebook.createdAtMillis.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        val base64Encoder = Base64.getEncoder()
        for (note in sortedNotes) {
            validateNote(note)
            val hlc = clock.tick().toString()
            val effectiveLocked = note.isLocked || note.encryptedPayload != null
            val safeContent = if (effectiveLocked) "" else note.contentMarkdown
            val safeTags = if (effectiveLocked) "" else note.tagsCsv
            val encodedPayload = note.encryptedPayload?.let { payload ->
                base64Encoder.encodeToString(payload)
            }
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_NOTE:${note.uid}",
                    entityType = ENTITY_TYPE_NOTE,
                    fields = mapOf(
                        "id" to SyncFieldValue(note.id.toString(), hlc),
                        "uid" to SyncFieldValue(note.uid, hlc),
                        "notebookId" to SyncFieldValue(note.notebookId.toString(), hlc),
                        "title" to SyncFieldValue(note.title, hlc),
                        "contentMarkdown" to SyncFieldValue(safeContent, hlc),
                        "tagsCsv" to SyncFieldValue(safeTags, hlc),
                        "colorArgb" to SyncFieldValue(note.colorArgb.toString(), hlc),
                        "isPinned" to SyncFieldValue(note.isPinned.toString(), hlc),
                        "isArchived" to SyncFieldValue(note.isArchived.toString(), hlc),
                        "isTrashed" to SyncFieldValue(note.isTrashed.toString(), hlc),
                        "isLocked" to SyncFieldValue(effectiveLocked.toString(), hlc),
                        "encryptedPayload" to optionalField(encodedPayload, hlc),
                        "createdAtMillis" to SyncFieldValue(note.createdAtMillis.toString(), hlc),
                        "updatedAtMillis" to SyncFieldValue(note.updatedAtMillis.toString(), hlc),
                        "trashedAtMillis" to optionalField(note.trashedAtMillis?.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        val linkColorsJson = snapshot.linkColorsJson?.takeIf {
            it.isNotBlank() && it.toByteArray(StandardCharsets.UTF_8).size <= MAX_LINK_COLORS_BYTES
        }
        if (linkColorsJson != null) {
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = ENTITY_ID_LINK_COLORS,
                    entityType = ENTITY_TYPE_LINK_COLORS,
                    fields = mapOf(
                        "json" to SyncFieldValue(linkColorsJson, hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        return entities
    }

    fun fromSyncEntities(entities: List<SyncEntity>): NotesSyncSnapshot {
        val notebooks = ArrayList<NotebookEntity>()
        val notes = ArrayList<NoteEntity>()
        var linkColorsJson: String? = null

        for (entity in entities) {
            if (entity.deleted) continue
            when (entity.entityType) {
                ENTITY_TYPE_NOTEBOOK -> decodeNotebookEntity(entity)?.let(notebooks::add)
                ENTITY_TYPE_NOTE -> decodeNoteEntity(entity)?.let(notes::add)
                ENTITY_TYPE_LINK_COLORS -> {
                    val candidate = entity.readField("json")?.takeIf {
                        it.isNotBlank() && it.toByteArray(StandardCharsets.UTF_8).size <= MAX_LINK_COLORS_BYTES
                    }
                    if (candidate != null) {
                        linkColorsJson = candidate
                    }
                }
            }
        }

        return NotesSyncSnapshot(
            notebooks = notebooks.sortedWith(NOTEBOOK_COMPARATOR),
            notes = notes.sortedWith(NOTE_COMPARATOR),
            linkColorsJson = linkColorsJson
        )
    }

    /**
     * Collects stable note UIDs marked as tombstoned (`deleted == true`) in [entities]
     * so local database restoration can delete them instead of resurrecting deleted notes.
     */
    fun extractDeletedNoteUids(entities: List<SyncEntity>): Set<String> {
        val deletedUids = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_NOTE) continue
            val uid = entity.readField("uid")?.takeIf { it.isNotBlank() }
                ?: entity.entityId
                    .takeIf { it.startsWith("$ENTITY_TYPE_NOTE:") }
                    ?.removePrefix("$ENTITY_TYPE_NOTE:")
                    ?.takeIf { it.isNotBlank() }
            if (uid != null) {
                deletedUids.add(uid)
            }
        }
        return deletedUids
    }

    private fun writeNotebook(writer: BoundedBinaryWriter, notebook: NotebookEntity) {
        validateNotebook(notebook)
        writer.writeLong(notebook.id)
        writer.writeString(notebook.name, MAX_NAME_BYTES)
        writer.writeInt(notebook.colorArgb)
        writer.writeBoolean(notebook.isDefault)
        writer.writeLong(notebook.createdAtMillis)
    }

    private fun readNotebook(reader: BoundedBinaryReader): NotebookEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Notebook id must be non-negative" }
        val name = reader.readString(MAX_NAME_BYTES)
        val colorArgb = reader.readInt()
        val isDefault = reader.readBoolean()
        val createdAtMillis = reader.readLong()
        require(createdAtMillis >= 0L) { "Notebook createdAtMillis must be non-negative" }
        return NotebookEntity(
            id = id,
            name = name,
            colorArgb = colorArgb,
            isDefault = isDefault,
            createdAtMillis = createdAtMillis
        )
    }

    private fun writeNote(writer: BoundedBinaryWriter, note: NoteEntity) {
        validateNote(note)
        val effectiveLocked = note.isLocked || note.encryptedPayload != null
        writer.writeLong(note.id)
        writer.writeString(note.uid, MAX_UID_BYTES)
        writer.writeLong(note.notebookId)
        writer.writeString(note.title, MAX_TITLE_BYTES)
        writer.writeString(if (effectiveLocked) "" else note.contentMarkdown, MAX_CONTENT_BYTES)
        writer.writeString(if (effectiveLocked) "" else note.tagsCsv, MAX_TAGS_BYTES)
        writer.writeInt(note.colorArgb)
        writer.writeBoolean(note.isPinned)
        writer.writeBoolean(note.isArchived)
        writer.writeBoolean(note.isTrashed)
        writer.writeBoolean(effectiveLocked)
        writer.writeNullableBytes(note.encryptedPayload, MAX_ENCRYPTED_PAYLOAD_BYTES)
        writer.writeLong(note.createdAtMillis)
        writer.writeLong(note.updatedAtMillis)
        writer.writeNullableLong(note.trashedAtMillis)
    }

    private fun readNote(reader: BoundedBinaryReader): NoteEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Note id must be non-negative" }
        val uid = reader.readString(MAX_UID_BYTES)
        require(uid.isNotBlank()) { "Note uid must not be blank" }
        val notebookId = reader.readLong()
        require(notebookId > 0L) { "Note notebookId must be positive" }
        val title = reader.readString(MAX_TITLE_BYTES)
        val contentMarkdown = reader.readString(MAX_CONTENT_BYTES)
        val tagsCsv = reader.readString(MAX_TAGS_BYTES)
        val colorArgb = reader.readInt()
        val isPinned = reader.readBoolean()
        val isArchived = reader.readBoolean()
        val isTrashed = reader.readBoolean()
        val isLocked = reader.readBoolean()
        val encryptedPayload = reader.readNullableBytes(MAX_ENCRYPTED_PAYLOAD_BYTES)
        val createdAtMillis = reader.readLong()
        require(createdAtMillis >= 0L) { "Note createdAtMillis must be non-negative" }
        val updatedAtMillis = reader.readLong()
        require(updatedAtMillis >= 0L) { "Note updatedAtMillis must be non-negative" }
        val trashedAtMillis = reader.readNullableLong()
        require(trashedAtMillis == null || trashedAtMillis >= 0L) {
            "Note trashedAtMillis must be non-negative"
        }

        val effectiveLocked = isLocked || encryptedPayload != null
        return NoteEntity(
            id = id,
            uid = uid,
            notebookId = notebookId,
            title = title,
            contentMarkdown = if (effectiveLocked) "" else contentMarkdown,
            tagsCsv = if (effectiveLocked) "" else tagsCsv,
            colorArgb = colorArgb,
            isPinned = isPinned,
            isArchived = isArchived,
            isTrashed = isTrashed,
            isLocked = effectiveLocked,
            encryptedPayload = encryptedPayload,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
            trashedAtMillis = trashedAtMillis
        )
    }

    private fun validateNotebook(notebook: NotebookEntity) {
        require(notebook.id >= 0L) { "Notebook id must be non-negative" }
        require(notebook.createdAtMillis >= 0L) { "Notebook createdAtMillis must be non-negative" }
    }

    private fun validateNote(note: NoteEntity) {
        require(note.id >= 0L) { "Note id must be non-negative" }
        require(note.uid.isNotBlank()) { "Note uid must not be blank" }
        require(note.notebookId > 0L) { "Note notebookId must be positive" }
        val payloadSize = note.encryptedPayload?.size ?: 0
        require(payloadSize <= MAX_ENCRYPTED_PAYLOAD_BYTES) {
            "Note encryptedPayload exceeds maximum allowed size of $MAX_ENCRYPTED_PAYLOAD_BYTES bytes"
        }
        require(note.createdAtMillis >= 0L) { "Note createdAtMillis must be non-negative" }
        require(note.updatedAtMillis >= 0L) { "Note updatedAtMillis must be non-negative" }
        require(note.trashedAtMillis == null || note.trashedAtMillis >= 0L) {
            "Note trashedAtMillis must be non-negative"
        }
    }

    private fun compareByteArrays(a: ByteArray?, b: ByteArray?): Int {
        if (a == null && b == null) return 0
        if (a == null) return -1
        if (b == null) return 1
        val minLen = minOf(a.size, b.size)
        for (i in 0 until minLen) {
            val diff = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return a.size.compareTo(b.size)
    }

    private fun optionalField(value: String?, hlc: String): SyncFieldValue =
        if (value == null) {
            SyncFieldValue(value = "", hlc = hlc, deleted = true)
        } else {
            SyncFieldValue(value = value, hlc = hlc, deleted = false)
        }

    private fun SyncEntity.readField(key: String): String? =
        fields[key]?.takeUnless { it.deleted }?.value

    private fun decodeNotebookEntity(entity: SyncEntity): NotebookEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val name = entity.readField("name") ?: return null
        val colorArgb = entity.readField("colorArgb")?.toIntOrNull() ?: DEFAULT_NOTEBOOK_COLOR_ARGB
        val isDefault = entity.readField("isDefault")?.toBooleanStrictOrNull() ?: false
        val createdAtMillis = entity.readField("createdAtMillis")?.toLongOrNull() ?: 0L
        if (createdAtMillis < 0L) return null
        return NotebookEntity(
            id = id,
            name = name,
            colorArgb = colorArgb,
            isDefault = isDefault,
            createdAtMillis = createdAtMillis
        )
    }

    private fun decodeNoteEntity(entity: SyncEntity): NoteEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val uid = entity.readField("uid")?.takeIf { it.isNotBlank() } ?: return null
        val notebookId = entity.readField("notebookId")?.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val title = entity.readField("title") ?: return null
        val createdAtMillis = entity.readField("createdAtMillis")?.toLongOrNull() ?: 0L
        if (createdAtMillis < 0L) return null
        val updatedAtMillis = entity.readField("updatedAtMillis")?.toLongOrNull() ?: 0L
        if (updatedAtMillis < 0L) return null
        val trashedAtRaw = entity.readField("trashedAtMillis")
        val trashedAtMillis = if (trashedAtRaw == null) {
            null
        } else {
            trashedAtRaw.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        }

        val payloadRaw = entity.readField("encryptedPayload")
        val encryptedPayload = if (payloadRaw == null) {
            null
        } else {
            try {
                val decoded = Base64.getDecoder().decode(payloadRaw)
                if (decoded.size > MAX_ENCRYPTED_PAYLOAD_BYTES) return null
                decoded
            } catch (_: IllegalArgumentException) {
                return null
            }
        }

        val rawIsLocked = entity.readField("isLocked")?.toBooleanStrictOrNull() ?: false
        val effectiveLocked = rawIsLocked || encryptedPayload != null
        return NoteEntity(
            id = id,
            uid = uid,
            notebookId = notebookId,
            title = title,
            contentMarkdown = if (effectiveLocked) "" else entity.readField("contentMarkdown").orEmpty(),
            tagsCsv = if (effectiveLocked) "" else entity.readField("tagsCsv").orEmpty(),
            colorArgb = entity.readField("colorArgb")?.toIntOrNull() ?: 0,
            isPinned = entity.readField("isPinned")?.toBooleanStrictOrNull() ?: false,
            isArchived = entity.readField("isArchived")?.toBooleanStrictOrNull() ?: false,
            isTrashed = entity.readField("isTrashed")?.toBooleanStrictOrNull() ?: false,
            isLocked = effectiveLocked,
            encryptedPayload = encryptedPayload,
            createdAtMillis = createdAtMillis,
            updatedAtMillis = updatedAtMillis,
            trashedAtMillis = trashedAtMillis
        )
    }

    private class BoundedBinaryWriter(initialCapacity: Int, private val maxBytes: Int) {
        private val output = ByteArrayOutputStream(initialCapacity)
        private val scratch = ByteArray(Long.SIZE_BYTES)

        fun writeRawBytes(bytes: ByteArray) {
            ensureCapacity(bytes.size)
            output.write(bytes)
        }

        fun writeByte(value: Byte) {
            ensureCapacity(1)
            output.write(value.toInt() and 0xFF)
        }

        fun writeBoolean(value: Boolean) {
            writeByte(if (value) FLAG_TRUE else FLAG_FALSE)
        }

        fun writeInt(value: Int) {
            ensureCapacity(Int.SIZE_BYTES)
            scratch[0] = ((value ushr 24) and 0xFF).toByte()
            scratch[1] = ((value ushr 16) and 0xFF).toByte()
            scratch[2] = ((value ushr 8) and 0xFF).toByte()
            scratch[3] = (value and 0xFF).toByte()
            output.write(scratch, 0, Int.SIZE_BYTES)
        }

        fun writeLong(value: Long) {
            ensureCapacity(Long.SIZE_BYTES)
            for (i in 0 until Long.SIZE_BYTES) {
                val shift = (Long.SIZE_BYTES - 1 - i) * 8
                scratch[i] = ((value ushr shift) and 0xFFL).toByte()
            }
            output.write(scratch, 0, Long.SIZE_BYTES)
        }

        fun writeString(value: String, maxFieldBytes: Int) {
            val utf8 = value.toByteArray(StandardCharsets.UTF_8)
            require(utf8.size <= maxFieldBytes) {
                "Field exceeds maximum allowed size of $maxFieldBytes bytes"
            }
            writeInt(utf8.size)
            writeRawBytes(utf8)
        }

        fun writeNullableBytes(value: ByteArray?, maxFieldBytes: Int) {
            if (value == null) {
                writeBoolean(false)
            } else {
                require(value.size <= maxFieldBytes) {
                    "Binary field exceeds maximum allowed size of $maxFieldBytes bytes"
                }
                writeBoolean(true)
                writeInt(value.size)
                writeRawBytes(value)
            }
        }

        fun writeNullableLong(value: Long?) {
            if (value == null) {
                writeBoolean(false)
            } else {
                writeBoolean(true)
                writeLong(value)
            }
        }

        fun toByteArray(): ByteArray = output.toByteArray()

        private fun ensureCapacity(additionalBytes: Int) {
            require(additionalBytes >= 0 && additionalBytes <= maxBytes - output.size()) {
                "Notes snapshot exceeds maximum allowed size of $maxBytes bytes"
            }
        }
    }

    private class BoundedBinaryReader(private val input: ByteArray) {
        private var pos: Int = 0
        private val utf8Decoder = StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        fun remaining(): Int = input.size - pos

        fun readRawBytes(length: Int): ByteArray {
            require(length >= 0 && length <= remaining()) { "Notes snapshot is truncated" }
            val slice = input.copyOfRange(pos, pos + length)
            pos += length
            return slice
        }

        fun readByte(): Byte {
            require(remaining() >= 1) { "Notes snapshot is truncated" }
            return input[pos++]
        }

        fun readBoolean(): Boolean = when (readByte()) {
            FLAG_FALSE -> false
            FLAG_TRUE -> true
            else -> throw IllegalArgumentException("Invalid boolean flag in notes snapshot")
        }

        fun readInt(): Int {
            require(remaining() >= Int.SIZE_BYTES) { "Notes snapshot is truncated" }
            val value = ((input[pos].toInt() and 0xFF) shl 24) or
                ((input[pos + 1].toInt() and 0xFF) shl 16) or
                ((input[pos + 2].toInt() and 0xFF) shl 8) or
                (input[pos + 3].toInt() and 0xFF)
            pos += Int.SIZE_BYTES
            return value
        }

        fun readLong(): Long {
            require(remaining() >= Long.SIZE_BYTES) { "Notes snapshot is truncated" }
            var value = 0L
            for (i in 0 until Long.SIZE_BYTES) {
                value = (value shl 8) or (input[pos + i].toLong() and 0xFFL)
            }
            pos += Long.SIZE_BYTES
            return value
        }

        fun readString(maxFieldBytes: Int): String {
            val length = readInt()
            require(length in 0..maxFieldBytes) { "Invalid field length in notes snapshot: $length" }
            require(length <= remaining()) { "Notes snapshot is truncated" }
            val decoded = try {
                utf8Decoder.reset()
                utf8Decoder.decode(ByteBuffer.wrap(input, pos, length)).toString()
            } catch (error: CharacterCodingException) {
                throw IllegalArgumentException("Invalid UTF-8 sequence in notes snapshot", error)
            }
            pos += length
            return decoded
        }

        fun readNullableBytes(maxFieldBytes: Int): ByteArray? {
            if (!readBoolean()) return null
            val length = readInt()
            require(length in 0..maxFieldBytes) {
                "Invalid binary field length in notes snapshot: $length"
            }
            return readRawBytes(length)
        }

        fun readNullableLong(): Long? =
            if (readBoolean()) readLong() else null
    }
}

/**
 * Coordinates local `PHAR02` encrypted vault export/import, SAF folder bridge sync,
 * provider-agnostic [SyncEngine] sync, network audit log access, and [SyncSetupUiState]
 * assembly for PharosNotes.
 *
 * Offline builds (`BuildConfig.FLAVOR == "offline"`) never expose or invoke network
 * sync providers; only local encrypted archives and user-selected SAF folders are allowed.
 */
class NotesSyncController(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val notesDatabaseProvider: () -> PharosNotesDatabase = {
        PharosNotesDatabase.getInstance(context.applicationContext)
    },
    private val syncDatabaseProvider: () -> SyncDatabase = {
        SyncDatabase.getInstance(context.applicationContext)
    },
    private val hlcStore: HlcStore = SharedPrefsHlcStore(context.applicationContext)
) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val linkColorStore: NoteLinkColorStore = NoteLinkColorStore.getInstance(appContext)

    fun isOfflineFlavor(): Boolean = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val isGoogleDriveOAuthConfigured: Boolean
        get() = !isOfflineFlavor() && BuildConfig.PHAROS_GDRIVE_CLIENT_ID.isNotBlank()

    val isYandexDiskOAuthConfigured: Boolean
        get() = !isOfflineFlavor() && BuildConfig.PHAROS_YANDEX_CLIENT_ID.isNotBlank()

    fun exportEncryptedBytes(snapshot: NotesSyncSnapshot, passphrase: CharArray): ByteArray {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            plainBytes = NotesSyncCodec.encode(snapshot)
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun importEncryptedBytes(bytes: ByteArray, passphrase: CharArray): NotesSyncSnapshot {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            require(bytes.isNotEmpty()) {
                localized("Файл резервной копии пуст", "Backup file is empty")
            }
            require(bytes.size.toLong() <= MAX_VAULT_BYTES) {
                localized(
                    "Размер резервной копии превышает допустимый предел",
                    "Backup file exceeds maximum allowed size"
                )
            }
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            if (!hasPhar02Header(bytes)) {
                throw DecryptionAuthException(
                    localized(
                        "Неподдерживаемый формат резервной копии",
                        "Unsupported backup format"
                    )
                )
            }
            plainBytes = PharosVaultStream.decryptBytes(bytes, passphraseCopy)
            NotesSyncCodec.decode(plainBytes)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun exportEncryptedVault(
        passphrase: CharArray,
        outputStream: OutputStream
    ): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val snapshot = loadLocalSnapshot()
            plainBytes = NotesSyncCodec.encode(snapshot)
            PharosVaultStream.encryptStream(
                input = ByteArrayInputStream(plainBytes),
                output = outputStream,
                password = passphraseCopy
            )
            Result.success(snapshot.totalItemCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importEncryptedVault(
        passphrase: CharArray,
        inputStream: InputStream
    ): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val snapshot = decryptVaultStream(inputStream, passphraseCopy)
            val restoredCount = restoreSnapshot(snapshot)
            Result.success(restoredCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun exportToSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        val encryptedOutput = BoundedByteArrayOutputStream(MAX_VAULT_BYTES.toInt())
        var encryptedBytes = ByteArray(0)
        try {
            val exportedCount = exportEncryptedVault(passphraseCopy, encryptedOutput)
                .getOrElse { error -> return@withContext Result.failure(error) }
            encryptedBytes = encryptedOutput.toByteArray()
            encryptedOutput.wipe()

            val outputStream = try {
                SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri)
            } catch (_: IOException) {
                return@withContext Result.failure(
                    IOException(
                        localized(
                            "Не удалось открыть выбранный файл для записи",
                            "Unable to open destination file"
                        )
                    )
                )
            }

            outputStream.use { stream ->
                stream.write(encryptedBytes)
                stream.flush()
            }
            Result.success(exportedCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            encryptedBytes.fill(0)
            encryptedOutput.wipe()
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importFromSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            val resolver = appContext.contentResolver
            val inputStream = resolver.openInputStream(uri)
                ?: return@withContext Result.failure(
                    IOException(
                        localized(
                            "Не удалось открыть выбранный файл",
                            "Unable to open selected file"
                        )
                    )
                )

            inputStream.use { stream ->
                importEncryptedVault(passphraseCopy, stream)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun syncSnapshot(
        remoteStorage: SyncRemoteStorage,
        passphrase: CharArray
    ): Pair<SyncResult, NotesSyncSnapshot> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var localSnapshot = NotesSyncSnapshot()
        try {
            localSnapshot = loadLocalSnapshot()
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped(
                    localizedPassphraseRequired()
                ) to localSnapshot
            }

            val deviceId = getOrCreateDeviceId()
            val clock = HybridLogicalClock(deviceId)
            runCatchingCancellable { hlcStore.load(APP_ID) }.getOrNull()?.let { persisted ->
                clock.seed(persisted)
            }
            val localEntities = NotesSyncCodec.toSyncEntities(localSnapshot, clock)
            val engine = SyncEngine(
                appId = APP_ID,
                deviceId = deviceId,
                clock = clock,
                hlcStore = hlcStore
            )

            val (rawResult, mergedEntities) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = remoteStorage,
                passphraseProvider = { passphraseCopy.copyOf() }
            )

            when (rawResult) {
                is SyncResult.Success -> {
                    val deletedNoteUids = NotesSyncCodec.extractDeletedNoteUids(mergedEntities)
                    val mergedSnapshot = NotesSyncCodec.fromSyncEntities(mergedEntities)
                    restoreSnapshot(mergedSnapshot, deletedNoteUids)
                    saveLastSyncEpochMillis(System.currentTimeMillis())
                    if (!rawResult.snapshotHash.isNullOrBlank()) {
                        saveLastSnapshotHash(rawResult.snapshotHash)
                    }
                    if (rawResult.conflicts.isNotEmpty()) {
                        runCatchingCancellable {
                            syncDao().upsertConflicts(
                                rawResult.conflicts.map { it.toEntity(APP_ID) }
                            )
                        }
                    }
                    rawResult to mergedSnapshot
                }

                is SyncResult.Failure -> mapSyncFailure(rawResult) to localSnapshot
                is SyncResult.Skipped -> mapSyncSkipped(rawResult) to localSnapshot
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = localizedFolderRevokedError(),
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to localSnapshot
        } catch (_: Exception) {
            SyncResult.Failure(
                message = localizedDefaultSyncFailure(),
                reason = SyncFailureReason.UNKNOWN
            ) to localSnapshot
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun syncWithProvider(
        remoteStorage: SyncRemoteStorage,
        passphrase: CharArray
    ): Pair<SyncResult, Int> {
        val passphraseCopy = passphrase.copyOf()
        return try {
            val (result, merged) = syncSnapshot(remoteStorage, passphraseCopy)
            result to merged.totalItemCount
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun syncWithSafBridge(passphrase: CharArray): Pair<SyncResult, Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped(localizedPassphraseRequired()) to 0
            }

            val folderUri = getSavedSafFolderUri()
                ?: return@withContext SyncResult.Skipped(localizedFolderNotSelected()) to 0

            if (!ProtonDriveSafBridge.hasPersistedPermission(appContext, folderUri)) {
                return@withContext SyncResult.Failure(
                    message = localizedStorageError(),
                    requiresReauth = true,
                    reason = SyncFailureReason.STORAGE_ERROR
                ) to 0
            }

            val bridge = ProtonDriveSafBridge(
                context = appContext,
                treeUri = folderUri,
                ioDispatcher = ioDispatcher
            )
            val (result, merged) = syncSnapshot(bridge, passphraseCopy)
            if (result is SyncResult.Success) {
                persistSafConfigCheckpoint(
                    folderUri = folderUri,
                    lastSyncMillis = getLastSyncEpochMillis(),
                    snapshotHash = result.snapshotHash
                )
            }
            result to merged.totalItemCount
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = localizedFolderRevokedError(),
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to 0
        } catch (_: Exception) {
            SyncResult.Failure(
                message = localizedDefaultSyncFailure(),
                reason = SyncFailureReason.UNKNOWN
            ) to 0
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun observeAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): Flow<List<NetworkAuditEntry>> {
        runCatching { PersistentNetworkAudit.getOrCreate(appContext) }
        val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
        return syncDao().observeAuditLog(safeLimit).map { rows ->
            rows.map(NetworkAuditLogEntity::toAuditEntry)
        }
    }

    suspend fun loadAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): List<NetworkAuditEntry> =
        withContext(ioDispatcher) {
            runCatchingCancellable { PersistentNetworkAudit.getOrCreate(appContext) }
            val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
            syncDao().getRecentAuditLog(safeLimit).map(NetworkAuditLogEntity::toAuditEntry)
        }

    suspend fun clearAuditLog(): Int = withContext(ioDispatcher) {
        PersistentNetworkAudit.getOrCreate(appContext).clear()
        syncDao().clearAuditLog()
    }

    fun getSavedProvider(): SyncProviderType? {
        val raw = prefs.getString(KEY_PROVIDER_TYPE, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return parseAllowedProvider(raw)
    }

    fun saveProvider(provider: SyncProviderType?) {
        val safeProvider = when {
            provider == null || provider == SyncProviderType.SYSTEM_LOCAL -> null
            isOfflineFlavor() && provider != SyncProviderType.PROTON_DRIVE_BRIDGE -> null
            else -> provider
        }
        prefs.edit {
            if (safeProvider == null) {
                remove(KEY_PROVIDER_TYPE)
            } else {
                putString(KEY_PROVIDER_TYPE, safeProvider.name)
            }
        }
    }

    fun getSavedSafFolderUri(): Uri? {
        val raw = prefs.getString(KEY_SAF_FOLDER_URI, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveSafFolderUri(uri: Uri?) {
        val previous = getSavedSafFolderUri()
        if (previous != null && previous != uri) {
            runCatching { ProtonDriveSafBridge.releaseFolderPermission(appContext, previous) }
        }

        if (uri == null) {
            prefs.edit {
                remove(KEY_SAF_FOLDER_URI)
                if (getSavedProvider() == SyncProviderType.PROTON_DRIVE_BRIDGE) {
                    remove(KEY_PROVIDER_TYPE)
                }
            }
            return
        }

        runCatching { ProtonDriveSafBridge.persistFolderPermission(appContext, uri) }
        prefs.edit {
            putString(KEY_SAF_FOLDER_URI, uri.toString())
            putString(KEY_PROVIDER_TYPE, SyncProviderType.PROTON_DRIVE_BRIDGE.name)
        }
    }

    fun isWifiOnly(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY, true)

    fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit { putBoolean(KEY_WIFI_ONLY, wifiOnly) }
    }

    fun isChargingOnly(): Boolean = prefs.getBoolean(KEY_CHARGING_ONLY, false)

    fun setChargingOnly(chargingOnly: Boolean) {
        prefs.edit { putBoolean(KEY_CHARGING_ONLY, chargingOnly) }
    }

    fun getLastSyncEpochMillis(): Long = prefs.getLong(KEY_LAST_SYNC_MILLIS, 0L)

    fun saveLastSyncEpochMillis(epochMillis: Long) {
        prefs.edit { putLong(KEY_LAST_SYNC_MILLIS, epochMillis.coerceAtLeast(0L)) }
    }

    fun getLastSnapshotHash(): String? =
        prefs.getString(KEY_LAST_SNAPSHOT_HASH, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveLastSnapshotHash(hash: String?) {
        val cleaned = hash?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit {
            if (cleaned == null) {
                remove(KEY_LAST_SNAPSHOT_HASH)
            } else {
                putString(KEY_LAST_SNAPSHOT_HASH, cleaned)
            }
        }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val created = "pharos-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        prefs.edit { putString(KEY_DEVICE_ID, created) }
        return created
    }

    suspend fun buildSyncSetupUiState(
        passphraseConfigured: Boolean = false,
        pendingChanges: Int = 0,
        isBusy: Boolean = false,
        inlineError: String? = null
    ): SyncSetupUiState = withContext(ioDispatcher) {
        val dao = syncDao()
        val storedConfig = runCatchingCancellable { dao.getProviderConfig(APP_ID) }.getOrNull()
        val conflicts = runCatchingCancellable { dao.countConflicts(APP_ID) }.getOrDefault(0)

        val configuredProvider = getSavedProvider()
            ?: storedConfig
                ?.takeIf { it.enabled }
                ?.let { parseAllowedProvider(it.providerType) }

        val lastSyncMillis = maxOf(getLastSyncEpochMillis(), storedConfig?.lastSyncMillis ?: 0L)
        val lastHash = getLastSnapshotHash() ?: storedConfig?.lastSnapshotHash
        val safUri = getSavedSafFolderUri()

        val statusProvider = configuredProvider ?: SyncProviderType.SYSTEM_LOCAL
        val statusState = when {
            configuredProvider == null -> SyncState.UNCONFIGURED
            isBusy -> SyncState.SYNCING
            !inlineError.isNullOrBlank() -> SyncState.FAILED
            lastSyncMillis > 0L -> SyncState.SUCCEEDED
            else -> SyncState.IDLE
        }

        val remoteEndpoint = when (configuredProvider) {
            SyncProviderType.PROTON_DRIVE_BRIDGE -> safUri?.lastPathSegment
            SyncProviderType.WEBDAV -> storedConfig?.remoteEndpoint
            SyncProviderType.GOOGLE_DRIVE -> null
            SyncProviderType.YANDEX_DISK -> null
            SyncProviderType.SYSTEM_LOCAL, null -> null
        }

        SyncSetupUiState(
            status = SyncStatus(
                provider = statusProvider,
                state = statusState,
                lastSyncEpochMillis = lastSyncMillis.takeIf { it > 0L },
                pendingChanges = pendingChanges.coerceAtLeast(0),
                errorMessage = inlineError
            ),
            enabled = configuredProvider != null,
            activeProvider = configuredProvider,
            remoteEndpoint = remoteEndpoint,
            lastSnapshotHash = lastHash,
            passphraseConfigured = passphraseConfigured,
            autoSyncWifiOnly = isWifiOnly(),
            autoSyncChargingOnly = isChargingOnly(),
            conflictCount = conflicts,
            isBusy = isBusy,
            inlineError = inlineError
        )
    }

    private suspend fun loadLocalSnapshot(): NotesSyncSnapshot {
        val dao = notesDao()
        return NotesSyncSnapshot(
            notebooks = dao.getNotebooks(),
            notes = dao.getAllNotes(),
            linkColorsJson = linkColorStore.exportSnapshotJson().takeIf { it.isNotBlank() }
        )
    }

    private suspend fun restoreSnapshot(
        snapshot: NotesSyncSnapshot,
        deletedNoteUids: Set<String> = emptySet()
    ): Int {
        val db = notesDatabaseProvider()
        val dao = db.notesDao()
        val importedCount = db.withTransaction {
            val existingNotebooks = dao.getNotebooks().toMutableList()
            val claimedLocalNotebookIds = HashSet<Long>(existingNotebooks.size)
            val notebookIdMap = HashMap<Long, Long>(snapshot.notebooks.size)
            var importedCount = 0

            for (notebook in snapshot.notebooks) {
                val normalizedName = notebook.name.trim()
                val matchedLocal = existingNotebooks.firstOrNull { candidate ->
                    candidate.id !in claimedLocalNotebookIds &&
                        candidate.name.trim().equals(normalizedName, ignoreCase = true)
                } ?: if (notebook.createdAtMillis > 0L) {
                    existingNotebooks.firstOrNull { candidate ->
                        candidate.id !in claimedLocalNotebookIds &&
                            candidate.createdAtMillis == notebook.createdAtMillis
                    }
                } else {
                    null
                } ?: if (notebook.isDefault) {
                    existingNotebooks.firstOrNull { candidate ->
                        candidate.id !in claimedLocalNotebookIds && candidate.isDefault
                    }
                } else {
                    null
                }

                val savedId = if (matchedLocal != null) {
                    val updatedNotebook = notebook.copy(
                        id = matchedLocal.id,
                        isDefault = matchedLocal.isDefault || notebook.isDefault
                    )
                    if (updatedNotebook != matchedLocal) {
                        dao.updateNotebook(updatedNotebook)
                    }
                    val idx = existingNotebooks.indexOfFirst { it.id == matchedLocal.id }
                    if (idx >= 0) existingNotebooks[idx] = updatedNotebook
                    matchedLocal.id
                } else {
                    val toInsert = notebook.copy(id = 0L)
                    val insertedId = dao.upsertNotebook(toInsert)
                    existingNotebooks.add(toInsert.copy(id = insertedId))
                    insertedId
                }

                claimedLocalNotebookIds.add(savedId)
                if (notebook.id > 0L) {
                    notebookIdMap[notebook.id] = savedId
                }
                importedCount++
            }

            val existingNotesByUid = HashMap<String, NoteEntity>()
            for (localNote in dao.getAllNotes()) {
                val current = existingNotesByUid[localNote.uid]
                if (current == null || localNote.id < current.id) {
                    existingNotesByUid[localNote.uid] = localNote
                }
            }

            if (deletedNoteUids.isNotEmpty()) {
                for (deletedUid in deletedNoteUids) {
                    val localToDelete = existingNotesByUid.remove(deletedUid) ?: continue
                    dao.deleteNoteById(localToDelete.id)
                }
            }

            val activeIncomingNotes = snapshot.notes.filter {
                it.uid.isNotBlank() && it.uid !in deletedNoteUids
            }
            if (existingNotebooks.isEmpty() && activeIncomingNotes.isNotEmpty()) {
                val defaultName = localized("Общие", "General")
                val defaultNotebook = NotebookEntity(
                    id = 0L,
                    name = defaultName,
                    colorArgb = DEFAULT_NOTEBOOK_COLOR_ARGB,
                    isDefault = true,
                    createdAtMillis = System.currentTimeMillis()
                )
                val defaultId = dao.upsertNotebook(defaultNotebook)
                existingNotebooks.add(defaultNotebook.copy(id = defaultId))
            }

            val knownNotebookIds = existingNotebooks.mapTo(HashSet()) { it.id }
            val fallbackNotebookId = existingNotebooks.firstOrNull { it.isDefault }?.id
                ?: existingNotebooks.firstOrNull()?.id
                ?: 1L

            for (note in activeIncomingNotes) {
                val targetNotebookId = notebookIdMap[note.notebookId]
                    ?: note.notebookId.takeIf { it in knownNotebookIds }
                    ?: fallbackNotebookId
                val existing = existingNotesByUid[note.uid]
                if (existing != null) {
                    val existingTs = effectiveNoteTimestamp(existing)
                    val incomingTs = effectiveNoteTimestamp(note)
                    val shouldSkip = when {
                        existing.isTrashed && !note.isTrashed -> existingTs >= incomingTs
                        else -> existingTs > incomingTs
                    }
                    if (shouldSkip) {
                        continue
                    }
                    val updated = note.copy(
                        id = existing.id,
                        notebookId = targetNotebookId,
                        encryptedPayload = note.encryptedPayload?.copyOf()
                    )
                    dao.updateNote(updated)
                    existingNotesByUid[note.uid] = updated
                } else {
                    val toInsert = note.copy(
                        id = 0L,
                        notebookId = targetNotebookId,
                        encryptedPayload = note.encryptedPayload?.copyOf()
                    )
                    val insertedId = dao.upsertNote(toInsert)
                    existingNotesByUid[note.uid] = toInsert.copy(id = insertedId)
                }
                importedCount++
            }

            importedCount
        }
        snapshot.linkColorsJson?.takeIf { it.isNotBlank() }?.let { json ->
            linkColorStore.importSnapshotJson(json)
        }
        return importedCount
    }

    private fun decryptVaultStream(
        inputStream: InputStream,
        passphrase: CharArray
    ): NotesSyncSnapshot {
        val headerMagic = ByteArray(PHAR02_MAGIC.size)
        if (!readExact(inputStream, headerMagic)) {
            throw DecryptionAuthException(
                localized(
                    "Файл резервной копии повреждён или неполный",
                    "Backup file is incomplete or damaged"
                )
            )
        }
        if (!headerMagic.contentEquals(PHAR02_MAGIC)) {
            throw DecryptionAuthException(
                localized(
                    "Неподдерживаемый формат резервной копии",
                    "Unsupported backup format"
                )
            )
        }

        val combinedInput = SequenceInputStream(
            ByteArrayInputStream(headerMagic),
            BoundedInputStream(inputStream, MAX_VAULT_BYTES - PHAR02_MAGIC.size)
        )
        val plainOutput = BoundedByteArrayOutputStream(NotesSyncCodec.MAX_PAYLOAD_BYTES)
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            PharosVaultStream.decryptStream(combinedInput, plainOutput, passphraseCopy)
            plainBytes = plainOutput.toByteArray()
            NotesSyncCodec.decode(plainBytes)
        } finally {
            plainBytes.fill(0)
            plainOutput.wipe()
            passphraseCopy.fill('\u0000')
        }
    }

    private fun mapSyncFailure(failure: SyncResult.Failure): SyncResult.Failure {
        val message = when (failure.reason) {
            SyncFailureReason.AUTH_FAILED -> localized(
                "Неверная парольная фраза. Попробуйте снова.",
                "Incorrect sync passphrase. Please try again."
            )
            SyncFailureReason.CORRUPT_SNAPSHOT -> localized(
                "Файл резервной копии повреждён или нечитаем.",
                "The backup file could not be read or appears damaged."
            )
            SyncFailureReason.APP_MISMATCH -> localized(
                "Эта резервная копия создана другим приложением.",
                "This backup belongs to a different app."
            )
            SyncFailureReason.UPLOAD_FAILED -> localized(
                "Не удалось сохранить резервную копию в папку синхронизации.",
                "Couldn't save your encrypted backup to the sync folder."
            )
            SyncFailureReason.REAUTH_REQUIRED -> localized(
                "Войдите снова, чтобы продолжить синхронизацию.",
                "Sign in again to continue syncing."
            )
            SyncFailureReason.NETWORK_ERROR -> localized(
                "Не удалось связаться с сервисом синхронизации. Проверьте подключение и попробуйте снова.",
                "Couldn't reach the sync service. Check your connection and try again."
            )
            SyncFailureReason.STORAGE_ERROR -> localizedStorageError()
            SyncFailureReason.UNKNOWN -> sanitizeUnknownFailureMessage(failure.message)
        }
        return failure.copy(message = message)
    }

    private fun mapSyncSkipped(skipped: SyncResult.Skipped): SyncResult.Skipped {
        val raw = skipped.reason.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val message = when {
            raw.isEmpty() || TECHNICAL_JARGON_REGEX.containsMatchIn(raw) -> localized(
                "Синхронизация пропущена",
                "Sync skipped"
            )
            "passphrase" in lower -> localizedPassphraseRequired()
            "folder" in lower && "not selected" in lower -> localizedFolderNotSelected()
            else -> raw
        }
        return if (message == skipped.reason) skipped else skipped.copy(reason = message)
    }

    private fun sanitizeUnknownFailureMessage(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed)) {
            return localizedDefaultSyncFailure()
        }
        return trimmed
    }

    private suspend fun persistSafConfigCheckpoint(
        folderUri: Uri,
        lastSyncMillis: Long,
        snapshotHash: String?
    ) {
        runCatchingCancellable {
            val dao = syncDao()
            val existing = dao.getProviderConfig(APP_ID)
            val resolvedHash = snapshotHash?.trim()?.takeIf { it.isNotEmpty() }
                ?: getLastSnapshotHash()
                ?: existing?.lastSnapshotHash
            if (existing != null &&
                existing.providerType == SyncProviderType.PROTON_DRIVE_BRIDGE.name &&
                existing.safTreeUri == folderUri.toString() &&
                existing.enabled
            ) {
                dao.updateSyncCheckpoint(
                    appId = APP_ID,
                    lastSyncMillis = lastSyncMillis,
                    lastSnapshotHash = resolvedHash
                )
            } else {
                dao.upsertProviderConfig(
                    SyncProviderConfigEntity(
                        appId = APP_ID,
                        providerType = SyncProviderType.PROTON_DRIVE_BRIDGE.name,
                        enabled = true,
                        remoteEndpoint = folderUri.lastPathSegment,
                        safTreeUri = folderUri.toString(),
                        autoSyncWifiOnly = isWifiOnly(),
                        autoSyncChargingOnly = isChargingOnly(),
                        intervalMinutes = existing?.intervalMinutes ?: DEFAULT_INTERVAL_MINUTES,
                        lastSyncMillis = lastSyncMillis,
                        lastSnapshotHash = resolvedHash
                    )
                )
            }
        }
    }

    private fun localizedPassphraseRequired(): String = localized(
        "Для синхронизации нужна парольная фраза",
        "Sync passphrase is required"
    )

    private fun localizedFolderNotSelected(): String = localized(
        "Папка синхронизации не выбрана",
        "Sync folder is not selected"
    )

    private fun localizedStorageError(): String = localized(
        "Нет доступа к папке. Выберите папку синхронизации снова.",
        "Folder access is missing. Choose the sync folder again."
    )

    private fun localizedFolderRevokedError(): String = localized(
        "Доступ к папке отозван. Выберите папку синхронизации снова.",
        "Folder access was removed. Choose the sync folder again."
    )

    private fun localizedDefaultSyncFailure(): String = localized(
        "Не удалось завершить синхронизацию. Попробуйте снова.",
        "Sync didn't finish. Please try again."
    )

    private fun effectiveNoteTimestamp(note: NoteEntity): Long =
        maxOf(note.updatedAtMillis, note.trashedAtMillis ?: 0L)

    private fun isRussianLocale(): Boolean =
        Locale.getDefault().language == "ru"

    private fun localized(ru: String, en: String): String =
        if (isRussianLocale()) ru else en

    private fun parseAllowedProvider(raw: String): SyncProviderType? {
        val parsed = SyncProviderType.entries.firstOrNull { it.name == raw } ?: return null
        if (parsed == SyncProviderType.SYSTEM_LOCAL) return null
        if (isOfflineFlavor() && parsed != SyncProviderType.PROTON_DRIVE_BRIDGE) return null
        return parsed
    }

    private fun notesDao(): PharosNotesDao = notesDatabaseProvider().notesDao()

    private fun syncDao(): SyncDao = syncDatabaseProvider().syncDao()

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long
    ) : InputStream() {
        private var readBytes: Long = 0L

        override fun read(): Int {
            val value = delegate.read()
            if (value >= 0) {
                account(1L)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                account(count.toLong())
            }
            return count
        }

        private fun account(delta: Long) {
            readBytes += delta
            if (readBytes > maxBytes) {
                throw IOException(
                    if (Locale.getDefault().language == "ru") {
                        "Размер резервной копии превышает допустимый предел"
                    } else {
                        "Backup file exceeds maximum allowed size"
                    }
                )
            }
        }
    }

    private class BoundedByteArrayOutputStream(private val maxBytes: Int) : ByteArrayOutputStream() {
        override fun write(b: Int) {
            ensureRoom(1)
            super.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            ensureRoom(len)
            super.write(b, off, len)
        }

        fun wipe() {
            buf.fill(0)
            reset()
        }

        private fun ensureRoom(additional: Int) {
            if (additional < 0 || additional > maxBytes - count) {
                throw IOException(
                    if (Locale.getDefault().language == "ru") {
                        "Размер резервной копии превышает допустимый предел"
                    } else {
                        "Backup file exceeds maximum allowed size"
                    }
                )
            }
        }
    }

    companion object {
        const val APP_ID: String = "notes"
        const val MIN_PASSPHRASE_LENGTH: Int = 8
        const val DEFAULT_AUDIT_LIMIT: Int = 200
        const val MAX_AUDIT_LIMIT: Int = 500
        const val MAX_VAULT_BYTES: Long = 32L * 1024L * 1024L

        private const val FLAVOR_OFFLINE: String = "offline"
        private const val DEFAULT_INTERVAL_MINUTES: Int = 60
        private val TECHNICAL_JARGON_REGEX = Regex(
            "\\b(SAF|OAuth|E2EE|HLC|PBKDF2|PHAR02|SQLite|Exception|Throwable|IOException)\\b",
            RegexOption.IGNORE_CASE
        )
        private val PHAR02_MAGIC: ByteArray = "PHAR02".toByteArray(Charsets.US_ASCII)

        private const val PREFS_NAME: String = "pharos_notes_sync_prefs"
        private const val KEY_PROVIDER_TYPE: String = "provider_type"
        private const val KEY_SAF_FOLDER_URI: String = "saf_folder_uri"
        private const val KEY_WIFI_ONLY: String = "wifi_only"
        private const val KEY_CHARGING_ONLY: String = "charging_only"
        private const val KEY_LAST_SYNC_MILLIS: String = "last_sync_millis"
        private const val KEY_LAST_SNAPSHOT_HASH: String = "last_snapshot_hash"
        private const val KEY_DEVICE_ID: String = "device_id"

        private fun hasPhar02Header(bytes: ByteArray): Boolean {
            if (bytes.size < PHAR02_MAGIC.size) return false
            for (index in PHAR02_MAGIC.indices) {
                if (bytes[index] != PHAR02_MAGIC[index]) return false
            }
            return true
        }

        private fun readExact(input: InputStream, target: ByteArray): Boolean {
            var offset = 0
            while (offset < target.size) {
                val read = input.read(target, offset, target.size - offset)
                if (read < 0) return false
                offset += read
            }
            return true
        }
    }
}

private fun NetworkAuditLogEntity.toAuditEntry(): NetworkAuditEntry = NetworkAuditEntry(
    timestampMillis = timestampMillis,
    method = method,
    host = host,
    sanitizedPath = sanitizedPath,
    requestBytes = requestBytes,
    responseBytes = responseBytes,
    statusCode = statusCode,
    durationMs = durationMs,
    providerType = providerType,
    blocked = blocked,
    errorNote = errorNote
)

private fun SyncConflict.toEntity(appId: String): SyncConflictEntity = SyncConflictEntity(
    id = id,
    appId = appId,
    entityId = entityId,
    entityType = entityType,
    fieldName = fieldName,
    localValue = localValue.value,
    localHlc = localValue.hlc,
    remoteValue = remoteValue.value,
    remoteHlc = remoteValue.hlc,
    detectedAtMillis = detectedAtMillis
)
