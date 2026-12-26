package team.pharos.contacts.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "triage_state")
data class ContactTriageStateEntity(
    @PrimaryKey val contactId: Long,
    val healthScore: Int,
    val skippedAt: Long? = null,
    val cleanedAt: Long? = null
)

@Entity(
    tableName = "undo_operations",
    indices = [Index(value = ["createdAt"])]
)
data class UndoOperationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val operationType: String,
    val snapshot: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_tags")
data class CustomTagEntity(@PrimaryKey val tag: String)

@Entity(
    primaryKeys = ["contactId", "tag"],
    tableName = "contact_tag_cross_ref",
    indices = [Index(value = ["tag"])]
)
data class ContactTagCrossRef(val contactId: Long, val tag: String)

@Entity(
    tableName = "trashed_contacts",
    indices = [
        Index(value = ["deletedAtMillis"]),
        Index(value = ["originalContactId"])
    ]
)
data class TrashedContactEntity(
    @PrimaryKey(autoGenerate = true) val trashId: Long = 0,
    val originalContactId: Long,
    val displayName: String,
    val snapshotJson: String,
    val deletedAtMillis: Long
)

@Entity(tableName = "blocked_numbers")
data class BlockedNumberEntity(
    @PrimaryKey val normalizedNumber: String,
    val label: String = "",
    val addedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    primaryKeys = ["contactId", "noteId"],
    tableName = "contact_note_links",
    indices = [Index(value = ["noteId"])]
)
data class ContactNoteLinkEntity(
    val contactId: Long,
    val noteId: String,
    val noteTitle: String,
    val linkedAtMillis: Long = System.currentTimeMillis()
)

class PharosContactsConverters {
    @TypeConverter
    fun tagsToString(tags: Set<String>): String = tags.sorted().joinToString("\u001F")

    @TypeConverter
    fun stringToTags(value: String): Set<String> =
        value.split("\u001F").filter(String::isNotEmpty).toSet()
}

@Dao
interface PharosContactsDao {
    // Triage state
    @Query("SELECT * FROM triage_state WHERE contactId = :contactId")
    suspend fun triage(contactId: Long): ContactTriageStateEntity?

    @Query("SELECT * FROM triage_state ORDER BY contactId ASC")
    fun observeAllTriage(): Flow<List<ContactTriageStateEntity>>

    @Query("SELECT * FROM triage_state ORDER BY contactId ASC")
    suspend fun getAllTriage(): List<ContactTriageStateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTriage(state: ContactTriageStateEntity)

    @Query("DELETE FROM triage_state WHERE contactId = :contactId")
    suspend fun deleteTriage(contactId: Long): Int

    // Undo journal
    @Insert
    suspend fun addUndo(entry: UndoOperationLogEntity)

    @Insert
    suspend fun insertUndo(entry: UndoOperationLogEntity): Long

    @Query("SELECT * FROM undo_operations ORDER BY createdAt DESC, id DESC LIMIT 1")
    suspend fun latestUndo(): UndoOperationLogEntity?

    @Query("SELECT * FROM undo_operations ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeUndoHistory(limit: Int = PharosContactsDatabase.MAX_UNDO_ENTRIES): Flow<List<UndoOperationLogEntity>>

    @Query("SELECT * FROM undo_operations ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun getUndoHistory(limit: Int = PharosContactsDatabase.MAX_UNDO_ENTRIES): List<UndoOperationLogEntity>

    @Query("DELETE FROM undo_operations WHERE id = :id")
    suspend fun deleteUndo(id: Long)

    @Query(
        "DELETE FROM undo_operations " +
            "WHERE id NOT IN (" +
            "SELECT id FROM undo_operations ORDER BY createdAt DESC, id DESC LIMIT :keepCount" +
            ")"
    )
    suspend fun pruneUndoHistory(keepCount: Int = PharosContactsDatabase.MAX_UNDO_ENTRIES): Int

    @Query("DELETE FROM undo_operations")
    suspend fun clearUndoHistory(): Int

    // Trash bin
    @Query("SELECT * FROM trashed_contacts ORDER BY deletedAtMillis DESC, trashId DESC")
    fun observeTrash(): Flow<List<TrashedContactEntity>>

    @Query("SELECT * FROM trashed_contacts ORDER BY deletedAtMillis DESC, trashId DESC")
    suspend fun getTrash(): List<TrashedContactEntity>

    @Query("SELECT COUNT(*) FROM trashed_contacts")
    fun observeTrashCount(): Flow<Int>

    @Query("SELECT * FROM trashed_contacts WHERE trashId = :trashId")
    suspend fun getTrashedContact(trashId: Long): TrashedContactEntity?

    @Query(
        "SELECT * FROM trashed_contacts " +
            "WHERE originalContactId = :originalContactId " +
            "ORDER BY deletedAtMillis DESC, trashId DESC LIMIT 1"
    )
    suspend fun getTrashedContactByOriginalId(originalContactId: Long): TrashedContactEntity?

    @Insert
    suspend fun insertTrashedContact(entry: TrashedContactEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrashedContact(entry: TrashedContactEntity): Long

    @Query("DELETE FROM trashed_contacts WHERE trashId = :trashId")
    suspend fun deleteTrashedContact(trashId: Long): Int

    @Query("DELETE FROM trashed_contacts WHERE deletedAtMillis < :cutoffMillis")
    suspend fun purgeTrashOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM trashed_contacts")
    suspend fun clearTrash(): Int

    // Custom tags and cross-refs
    @Query("SELECT * FROM custom_tags ORDER BY tag ASC")
    fun observeCustomTags(): Flow<List<CustomTagEntity>>

    @Query("SELECT * FROM custom_tags ORDER BY tag ASC")
    suspend fun getCustomTags(): List<CustomTagEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCustomTag(tag: CustomTagEntity)

    @Query("DELETE FROM custom_tags WHERE tag = :tag")
    suspend fun deleteCustomTag(tag: String): Int

    @Query("DELETE FROM contact_tag_cross_ref WHERE tag = :tag")
    suspend fun deleteAllTagRefsForTag(tag: String): Int

    @Query("SELECT tag FROM contact_tag_cross_ref WHERE contactId = :contactId ORDER BY tag ASC")
    fun observeTagsForContact(contactId: Long): Flow<List<String>>

    @Query("SELECT tag FROM contact_tag_cross_ref WHERE contactId = :contactId ORDER BY tag ASC")
    suspend fun getTagsForContact(contactId: Long): List<String>

    @Query("SELECT * FROM contact_tag_cross_ref ORDER BY contactId ASC, tag ASC")
    fun observeAllContactTagRefs(): Flow<List<ContactTagCrossRef>>

    @Query("SELECT contactId FROM contact_tag_cross_ref WHERE tag = :tag ORDER BY contactId ASC")
    suspend fun getContactIdsForTag(tag: String): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTagToContact(ref: ContactTagCrossRef)

    @Query("DELETE FROM contact_tag_cross_ref WHERE contactId = :contactId AND tag = :tag")
    suspend fun removeTagFromContact(contactId: Long, tag: String): Int

    // Blocked numbers
    @Query("SELECT * FROM blocked_numbers ORDER BY addedAtMillis DESC, normalizedNumber ASC")
    fun observeBlockedNumbers(): Flow<List<BlockedNumberEntity>>

    @Query("SELECT * FROM blocked_numbers ORDER BY addedAtMillis DESC, normalizedNumber ASC")
    suspend fun getBlockedNumbers(): List<BlockedNumberEntity>

    @Query("SELECT * FROM blocked_numbers WHERE normalizedNumber = :normalizedNumber")
    suspend fun getBlockedNumber(normalizedNumber: String): BlockedNumberEntity?

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_numbers WHERE normalizedNumber = :normalizedNumber)")
    suspend fun isNumberBlocked(normalizedNumber: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlockedNumber(entry: BlockedNumberEntity)

    @Query("DELETE FROM blocked_numbers WHERE normalizedNumber = :normalizedNumber")
    suspend fun deleteBlockedNumber(normalizedNumber: String): Int

    // Contact-note links
    @Query(
        "SELECT * FROM contact_note_links " +
            "WHERE contactId = :contactId " +
            "ORDER BY linkedAtMillis DESC, noteId ASC"
    )
    fun observeNoteLinksForContact(contactId: Long): Flow<List<ContactNoteLinkEntity>>

    @Query(
        "SELECT * FROM contact_note_links " +
            "WHERE contactId = :contactId " +
            "ORDER BY linkedAtMillis DESC, noteId ASC"
    )
    suspend fun getNoteLinksForContact(contactId: Long): List<ContactNoteLinkEntity>

    @Query(
        "SELECT * FROM contact_note_links " +
            "WHERE noteId = :noteId " +
            "ORDER BY linkedAtMillis DESC, contactId ASC"
    )
    fun observeContactsForNote(noteId: String): Flow<List<ContactNoteLinkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNoteLink(link: ContactNoteLinkEntity)

    @Query("DELETE FROM contact_note_links WHERE contactId = :contactId AND noteId = :noteId")
    suspend fun deleteNoteLink(contactId: Long, noteId: String): Int

    @Query("DELETE FROM contact_note_links WHERE contactId = :contactId")
    suspend fun deleteAllNoteLinksForContact(contactId: Long): Int
}

@Database(
    entities = [
        ContactTriageStateEntity::class,
        UndoOperationLogEntity::class,
        CustomTagEntity::class,
        ContactTagCrossRef::class,
        TrashedContactEntity::class,
        BlockedNumberEntity::class,
        ContactNoteLinkEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(PharosContactsConverters::class)
abstract class PharosContactsDatabase : RoomDatabase() {
    abstract fun contactsDao(): PharosContactsDao

    companion object {
        const val DATABASE_NAME = "pharos_contacts.db"
        const val MAX_UNDO_ENTRIES = 100
        const val DEFAULT_TRASH_MAX_AGE_MILLIS = 30L * 86_400_000L

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `trashed_contacts` (" +
                        "`trashId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`originalContactId` INTEGER NOT NULL, " +
                        "`displayName` TEXT NOT NULL, " +
                        "`snapshotJson` TEXT NOT NULL, " +
                        "`deletedAtMillis` INTEGER NOT NULL" +
                        ")"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `blocked_numbers` (" +
                        "`normalizedNumber` TEXT NOT NULL, " +
                        "`label` TEXT NOT NULL, " +
                        "`addedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`normalizedNumber`)" +
                        ")"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `contact_note_links` (" +
                        "`contactId` INTEGER NOT NULL, " +
                        "`noteId` TEXT NOT NULL, " +
                        "`noteTitle` TEXT NOT NULL, " +
                        "`linkedAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`contactId`, `noteId`)" +
                        ")"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_undo_operations_createdAt` " +
                        "ON `undo_operations` (`createdAt`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_trashed_contacts_deletedAtMillis` " +
                        "ON `trashed_contacts` (`deletedAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_trashed_contacts_originalContactId` " +
                        "ON `trashed_contacts` (`originalContactId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_contact_tag_cross_ref_tag` " +
                        "ON `contact_tag_cross_ref` (`tag`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_contact_note_links_noteId` " +
                        "ON `contact_note_links` (`noteId`)"
                )
            }
        }

        @Volatile
        private var instance: PharosContactsDatabase? = null

        fun getInstance(context: Context): PharosContactsDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosContactsDatabase::class.java,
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
