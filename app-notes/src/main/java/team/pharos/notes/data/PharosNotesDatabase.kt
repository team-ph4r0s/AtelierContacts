package team.pharos.notes.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notebooks")
data class NotebookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int = 0xFF9C580C.toInt(),
    val isDefault: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "notes",
    indices = [
        Index(value = ["notebookId"]),
        Index(value = ["updatedAtMillis"]),
        Index(value = ["uid"]),
        Index(value = ["isTrashed"]),
        Index(value = ["isArchived"])
    ]
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val notebookId: Long,
    val title: String,
    val contentMarkdown: String,
    val tagsCsv: String = "",
    val colorArgb: Int = 0,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isTrashed: Boolean = false,
    val isLocked: Boolean = false,
    val encryptedPayload: ByteArray? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val trashedAtMillis: Long? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as NoteEntity

        if (id != other.id) return false
        if (uid != other.uid) return false
        if (notebookId != other.notebookId) return false
        if (title != other.title) return false
        if (contentMarkdown != other.contentMarkdown) return false
        if (tagsCsv != other.tagsCsv) return false
        if (colorArgb != other.colorArgb) return false
        if (isPinned != other.isPinned) return false
        if (isArchived != other.isArchived) return false
        if (isTrashed != other.isTrashed) return false
        if (isLocked != other.isLocked) return false
        if (!encryptedPayload.contentEquals(other.encryptedPayload)) return false
        if (createdAtMillis != other.createdAtMillis) return false
        if (updatedAtMillis != other.updatedAtMillis) return false
        if (trashedAtMillis != other.trashedAtMillis) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + uid.hashCode()
        result = 31 * result + notebookId.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + contentMarkdown.hashCode()
        result = 31 * result + tagsCsv.hashCode()
        result = 31 * result + colorArgb
        result = 31 * result + isPinned.hashCode()
        result = 31 * result + isArchived.hashCode()
        result = 31 * result + isTrashed.hashCode()
        result = 31 * result + isLocked.hashCode()
        result = 31 * result + (encryptedPayload?.contentHashCode() ?: 0)
        result = 31 * result + createdAtMillis.hashCode()
        result = 31 * result + updatedAtMillis.hashCode()
        result = 31 * result + (trashedAtMillis?.hashCode() ?: 0)
        return result
    }
}

@Fts4(contentEntity = NoteEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "notes_fts")
data class NoteFtsEntity(
    val title: String,
    val contentMarkdown: String,
    val tagsCsv: String
)

@Entity(
    tableName = "note_revisions",
    indices = [
        Index(value = ["noteId"]),
        Index(value = ["createdAtMillis"])
    ]
)
data class NoteRevisionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val title: String,
    val contentMarkdown: String,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "note_attachments",
    indices = [
        Index(value = ["noteId"])
    ]
)
data class NoteAttachmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val kind: String,
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface PharosNotesDao {
    // Notebooks
    @Query("SELECT * FROM notebooks ORDER BY isDefault DESC, name COLLATE NOCASE ASC, id ASC")
    fun observeNotebooks(): Flow<List<NotebookEntity>>

    @Query("SELECT * FROM notebooks ORDER BY isDefault DESC, name COLLATE NOCASE ASC, id ASC")
    suspend fun getNotebooks(): List<NotebookEntity>

    @Query("SELECT * FROM notebooks WHERE id = :id")
    suspend fun getNotebookById(id: Long): NotebookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotebook(notebook: NotebookEntity): Long

    @Update
    suspend fun updateNotebook(notebook: NotebookEntity): Int

    @Query("DELETE FROM notebooks WHERE id = :id")
    suspend fun deleteNotebook(id: Long): Int

    // Notes
    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 0 AND isArchived = 0 AND isLocked = 0 " +
            "ORDER BY isPinned DESC, updatedAtMillis DESC, id DESC"
    )
    fun observeActiveNotes(): Flow<List<NoteEntity>>

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 0 AND isArchived = 1 AND isLocked = 0 " +
            "ORDER BY isPinned DESC, updatedAtMillis DESC, id DESC"
    )
    fun observeArchivedNotes(): Flow<List<NoteEntity>>

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 1 " +
            "ORDER BY trashedAtMillis DESC, updatedAtMillis DESC, id DESC"
    )
    fun observeTrashedNotes(): Flow<List<NoteEntity>>

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 0 AND isLocked = 1 " +
            "ORDER BY isPinned DESC, updatedAtMillis DESC, id DESC"
    )
    fun observeLockedNotes(): Flow<List<NoteEntity>>

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 0 " +
            "ORDER BY isPinned DESC, updatedAtMillis DESC, id DESC"
    )
    fun observeAllNonTrashedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY isPinned DESC, updatedAtMillis DESC, id DESC")
    suspend fun getAllNotes(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteById(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE uid = :uid ORDER BY id ASC LIMIT 1")
    suspend fun getNoteByUid(uid: String): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotes(notes: List<NoteEntity>): List<Long>

    @Update
    suspend fun updateNote(note: NoteEntity): Int

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNoteById(id: Long): Int

    @Query("DELETE FROM notes WHERE notebookId = :notebookId")
    suspend fun deleteNotesForNotebook(notebookId: Long): Int

    @Query("UPDATE notes SET notebookId = :toNotebookId WHERE notebookId = :fromNotebookId")
    suspend fun moveNotesToNotebook(fromNotebookId: Long, toNotebookId: Long): Int

    @Query("UPDATE notes SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean): Int

    @Query("UPDATE notes SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean): Int

    @Query("UPDATE notes SET isTrashed = :trashed, trashedAtMillis = :trashedAtMillis WHERE id = :id")
    suspend fun setTrashed(id: Long, trashed: Boolean, trashedAtMillis: Long?): Int

    @Query(
        "DELETE FROM notes " +
            "WHERE isTrashed = 1 AND trashedAtMillis IS NOT NULL AND trashedAtMillis < :cutoffMillis"
    )
    suspend fun purgeTrashOlderThan(cutoffMillis: Long): Int

    // FTS4 search (locked notes are excluded so plaintext is never leaked via search)
    @Query(
        "SELECT notes.* FROM notes " +
            "JOIN notes_fts ON notes.id = notes_fts.rowid " +
            "WHERE notes_fts MATCH :ftsQuery AND notes.isTrashed = 0 AND notes.isLocked = 0 " +
            "ORDER BY notes.isPinned DESC, notes.updatedAtMillis DESC"
    )
    suspend fun searchNotesFts(ftsQuery: String): List<NoteEntity>

    // Revisions
    @Query("SELECT * FROM note_revisions WHERE noteId = :noteId ORDER BY createdAtMillis DESC, id DESC")
    fun observeRevisions(noteId: Long): Flow<List<NoteRevisionEntity>>

    @Query("SELECT * FROM note_revisions WHERE noteId = :noteId ORDER BY createdAtMillis DESC, id DESC")
    suspend fun getRevisions(noteId: Long): List<NoteRevisionEntity>

    @Query("SELECT * FROM note_revisions WHERE id = :id")
    suspend fun getRevisionById(id: Long): NoteRevisionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRevision(revision: NoteRevisionEntity): Long

    @Query(
        "DELETE FROM note_revisions " +
            "WHERE noteId = :noteId AND id NOT IN (" +
            "SELECT id FROM note_revisions WHERE noteId = :noteId " +
            "ORDER BY createdAtMillis DESC, id DESC LIMIT :keepCount" +
            ")"
    )
    suspend fun trimRevisionsForNote(noteId: Long, keepCount: Int): Int

    @Query("DELETE FROM note_revisions WHERE noteId = :noteId")
    suspend fun deleteRevisionsForNote(noteId: Long): Int

    // Attachments
    @Query("SELECT * FROM note_attachments WHERE noteId = :noteId ORDER BY createdAtMillis ASC, id ASC")
    fun observeAttachments(noteId: Long): Flow<List<NoteAttachmentEntity>>

    @Query("SELECT * FROM note_attachments WHERE noteId = :noteId ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAttachments(noteId: Long): List<NoteAttachmentEntity>

    @Query("SELECT * FROM note_attachments ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAllAttachments(): List<NoteAttachmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachment(attachment: NoteAttachmentEntity): Long

    @Query("DELETE FROM note_attachments WHERE id = :id")
    suspend fun deleteAttachmentById(id: Long): Int

    @Query("DELETE FROM note_attachments WHERE noteId = :noteId")
    suspend fun deleteAttachmentsForNote(noteId: Long): Int
}

@Database(
    entities = [
        NotebookEntity::class,
        NoteEntity::class,
        NoteFtsEntity::class,
        NoteRevisionEntity::class,
        NoteAttachmentEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PharosNotesDatabase : RoomDatabase() {
    abstract fun notesDao(): PharosNotesDao

    companion object {
        const val DATABASE_NAME = "pharos_notes.db"

        @Volatile
        private var instance: PharosNotesDatabase? = null

        fun getInstance(context: Context): PharosNotesDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosNotesDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
