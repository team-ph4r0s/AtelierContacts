package team.pharos.notes.data

import android.content.Context
import androidx.room.ColumnInfo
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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
        Index(value = ["uid"], unique = true),
        Index(value = ["isTrashed"]),
        Index(value = ["isArchived"]),
        Index(value = ["reminderAtMillis"])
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
    val trashedAtMillis: Long? = null,
    val reminderAtMillis: Long? = null,
    @ColumnInfo(defaultValue = "0") val manualSortOrder: Int = 0,
    @ColumnInfo(defaultValue = "'PLAIN'") val paperStyle: String = "PLAIN",
    @ColumnInfo(defaultValue = "'DEFAULT'") val fontStyle: String = "DEFAULT",
    @ColumnInfo(defaultValue = "''") val badgeKey: String = ""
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
        if (reminderAtMillis != other.reminderAtMillis) return false
        if (manualSortOrder != other.manualSortOrder) return false
        if (paperStyle != other.paperStyle) return false
        if (fontStyle != other.fontStyle) return false
        if (badgeKey != other.badgeKey) return false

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
        result = 31 * result + (reminderAtMillis?.hashCode() ?: 0)
        result = 31 * result + manualSortOrder
        result = 31 * result + paperStyle.hashCode()
        result = 31 * result + fontStyle.hashCode()
        result = 31 * result + badgeKey.hashCode()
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

    @Query("SELECT * FROM notes WHERE isTrashed = 1 ORDER BY trashedAtMillis DESC, id DESC")
    suspend fun getTrashedNotes(): List<NoteEntity>

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 1 AND trashedAtMillis IS NOT NULL AND trashedAtMillis < :cutoffMillis"
    )
    suspend fun getExpiredTrashedNotes(cutoffMillis: Long): List<NoteEntity>

    @Query("SELECT * FROM notes ORDER BY isPinned DESC, updatedAtMillis DESC, id DESC")
    suspend fun getAllNotes(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun getNoteById(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE uid = :uid ORDER BY updatedAtMillis DESC, id DESC LIMIT 1")
    suspend fun getNoteByUid(uid: String): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNoteOrThrow(note: NoteEntity): Long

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

    @Query("UPDATE notes SET reminderAtMillis = :reminderAtMillis WHERE id = :id")
    suspend fun updateReminder(id: Long, reminderAtMillis: Long?): Int

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 0 AND reminderAtMillis IS NOT NULL AND reminderAtMillis > :nowMillis " +
            "ORDER BY reminderAtMillis ASC, id ASC"
    )
    suspend fun getNotesWithFutureReminders(nowMillis: Long): List<NoteEntity>

    @Query("UPDATE notes SET manualSortOrder = :sortOrder WHERE id = :id")
    suspend fun updateManualSortOrder(id: Long, sortOrder: Int): Int

    @Query(
        "UPDATE notes SET paperStyle = :paperStyle, fontStyle = :fontStyle, badgeKey = :badgeKey " +
            "WHERE id = :id"
    )
    suspend fun updateNoteAppearance(
        id: Long,
        paperStyle: String,
        fontStyle: String,
        badgeKey: String
    ): Int

    @Query(
        "SELECT * FROM notes " +
            "WHERE isTrashed = 0 AND isArchived = 0 " +
            "ORDER BY isPinned DESC, manualSortOrder ASC, updatedAtMillis DESC, id DESC " +
            "LIMIT :limit"
    )
    suspend fun getPinnedOrRecentNotesForWidget(limit: Int): List<NoteEntity>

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

    @Query("SELECT * FROM note_attachments WHERE id = :id LIMIT 1")
    suspend fun getAttachmentById(id: Long): NoteAttachmentEntity?

    @Query("SELECT * FROM note_attachments ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAllAttachments(): List<NoteAttachmentEntity>

    @Query("SELECT relativePath FROM note_attachments")
    suspend fun getAllAttachmentPaths(): List<String>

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
    version = 3,
    exportSchema = false
)
abstract class PharosNotesDatabase : RoomDatabase() {
    abstract fun notesDao(): PharosNotesDao

    companion object {
        const val DATABASE_NAME = "pharos_notes.db"

        /**
         * Migrates schema v1 -> v2:
         * 1. Assigns unique fallback UIDs to any blank/whitespace-only note UIDs.
         * 2. Reparents revisions and attachments from duplicate UID rows to the winning row
         *    (latest `updatedAtMillis`, breaking ties by highest `id`).
         * 3. Deletes duplicate note rows sharing a UID.
         * 4. Drops the legacy non-unique `index_notes_uid` and creates a UNIQUE index on `notes(uid)`.
         * 5. Rebuilds `notes_fts` so FTS4 mirrors the deduplicated `notes` table.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "UPDATE `notes` " +
                        "SET `uid` = 'legacy-' || `id` || '-' || lower(hex(randomblob(8))) || '@pharos.local' " +
                        "WHERE trim(`uid`) = ''"
                )

                val duplicateIdsSubquery =
                    "SELECT dup.`id` FROM `notes` AS dup " +
                        "WHERE EXISTS (" +
                        "SELECT 1 FROM `notes` AS newer " +
                        "WHERE newer.`uid` = dup.`uid` " +
                        "AND (" +
                        "newer.`updatedAtMillis` > dup.`updatedAtMillis` " +
                        "OR (newer.`updatedAtMillis` = dup.`updatedAtMillis` AND newer.`id` > dup.`id`)" +
                        ")" +
                        ")"

                db.execSQL(
                    "UPDATE `note_revisions` " +
                        "SET `noteId` = (" +
                        "SELECT keeper.`id` FROM `notes` AS keeper " +
                        "WHERE keeper.`uid` = (SELECT old.`uid` FROM `notes` AS old WHERE old.`id` = `note_revisions`.`noteId`) " +
                        "ORDER BY keeper.`updatedAtMillis` DESC, keeper.`id` DESC " +
                        "LIMIT 1" +
                        ") " +
                        "WHERE `noteId` IN ($duplicateIdsSubquery)"
                )

                db.execSQL(
                    "UPDATE `note_attachments` " +
                        "SET `noteId` = (" +
                        "SELECT keeper.`id` FROM `notes` AS keeper " +
                        "WHERE keeper.`uid` = (SELECT old.`uid` FROM `notes` AS old WHERE old.`id` = `note_attachments`.`noteId`) " +
                        "ORDER BY keeper.`updatedAtMillis` DESC, keeper.`id` DESC " +
                        "LIMIT 1" +
                        ") " +
                        "WHERE `noteId` IN ($duplicateIdsSubquery)"
                )

                db.execSQL(
                    "DELETE FROM `notes` " +
                        "WHERE EXISTS (" +
                        "SELECT 1 FROM `notes` AS newer " +
                        "WHERE newer.`uid` = `notes`.`uid` " +
                        "AND (" +
                        "newer.`updatedAtMillis` > `notes`.`updatedAtMillis` " +
                        "OR (newer.`updatedAtMillis` = `notes`.`updatedAtMillis` AND newer.`id` > `notes`.`id`)" +
                        ")" +
                        ")"
                )

                db.execSQL("DROP INDEX IF EXISTS `index_notes_uid`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_notes_uid` ON `notes` (`uid`)")
                db.execSQL("INSERT INTO `notes_fts`(`notes_fts`) VALUES('rebuild')")
            }
        }

        internal val MIGRATION_2_3_STATEMENTS: List<String> = listOf(
            "ALTER TABLE `notes` ADD COLUMN `reminderAtMillis` INTEGER DEFAULT NULL",
            "ALTER TABLE `notes` ADD COLUMN `manualSortOrder` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `notes` ADD COLUMN `paperStyle` TEXT NOT NULL DEFAULT 'PLAIN'",
            "ALTER TABLE `notes` ADD COLUMN `fontStyle` TEXT NOT NULL DEFAULT 'DEFAULT'",
            "ALTER TABLE `notes` ADD COLUMN `badgeKey` TEXT NOT NULL DEFAULT ''",
            "CREATE INDEX IF NOT EXISTS `index_notes_reminderAtMillis` ON `notes` (`reminderAtMillis`)"
        )

        /**
         * Migrates schema v2 -> v3 non-destructively:
         * Adds reminder timestamp, manual sort order, paper style, font style, and badge key
         * columns with safe defaults plus an index on `reminderAtMillis`, preserving `notes_fts`
         * and all existing note records.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (statement in MIGRATION_2_3_STATEMENTS) {
                    db.execSQL(statement)
                }
            }
        }

        @Volatile
        private var instance: PharosNotesDatabase? = null

        fun getInstance(context: Context): PharosNotesDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosNotesDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
