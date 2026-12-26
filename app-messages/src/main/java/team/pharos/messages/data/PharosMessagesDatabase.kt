package team.pharos.messages.data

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
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "thread_metadata")
data class ThreadMetadataEntity(
    @PrimaryKey val addressKey: String,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isMuted: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "spam_rules",
    indices = [Index(value = ["uid"], unique = true)]
)
data class SpamRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val pattern: String,
    val matchType: String,
    val action: String,
    val label: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        const val MATCH_TYPE_EXACT = "EXACT"
        const val MATCH_TYPE_PREFIX = "PREFIX"
        const val MATCH_TYPE_KEYWORD = "KEYWORD"

        const val ACTION_BLOCK = "BLOCK"
        const val ACTION_ALLOW = "ALLOW"
    }
}

@Entity(
    tableName = "quarantined_messages",
    indices = [Index(value = ["uid"], unique = true)]
)
data class QuarantinedMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val sender: String,
    val body: String,
    val receivedAtMillis: Long,
    val matchedRuleLabel: String = "",
    val simSubscriptionId: Int = -1
)

@Entity(tableName = "message_drafts")
data class MessageDraftEntity(
    @PrimaryKey val addressKey: String,
    val recipient: String,
    val body: String,
    val simSubscriptionId: Int = -1,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface PharosMessagesDao {
    // Thread metadata
    @Query("SELECT * FROM thread_metadata ORDER BY updatedAtMillis DESC")
    fun observeAllThreadMetadata(): Flow<List<ThreadMetadataEntity>>

    @Query("SELECT * FROM thread_metadata WHERE addressKey = :addressKey LIMIT 1")
    fun observeThreadMetadata(addressKey: String): Flow<ThreadMetadataEntity?>

    @Query("SELECT * FROM thread_metadata ORDER BY updatedAtMillis DESC")
    suspend fun getAllThreadMetadata(): List<ThreadMetadataEntity>

    @Query("SELECT * FROM thread_metadata WHERE addressKey = :addressKey LIMIT 1")
    suspend fun getThreadMetadata(addressKey: String): ThreadMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertThreadMetadata(metadata: ThreadMetadataEntity)

    @Query("DELETE FROM thread_metadata WHERE addressKey = :addressKey")
    suspend fun deleteThreadMetadata(addressKey: String): Int

    @Query("DELETE FROM thread_metadata")
    suspend fun clearThreadMetadata(): Int

    // Spam rules
    @Query("SELECT * FROM spam_rules ORDER BY action ASC, createdAtMillis DESC, id DESC")
    fun observeSpamRules(): Flow<List<SpamRuleEntity>>

    @Query("SELECT * FROM spam_rules ORDER BY action ASC, createdAtMillis DESC, id DESC")
    suspend fun getAllSpamRules(): List<SpamRuleEntity>

    @Query("SELECT * FROM spam_rules WHERE id = :id LIMIT 1")
    suspend fun getSpamRule(id: Long): SpamRuleEntity?

    @Query("SELECT * FROM spam_rules WHERE uid = :uid LIMIT 1")
    suspend fun getSpamRuleByUid(uid: String): SpamRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSpamRule(rule: SpamRuleEntity): Long

    @Update
    suspend fun updateSpamRule(rule: SpamRuleEntity): Int

    @Query("DELETE FROM spam_rules WHERE id = :id")
    suspend fun deleteSpamRule(id: Long): Int

    @Query("DELETE FROM spam_rules WHERE uid = :uid")
    suspend fun deleteSpamRuleByUid(uid: String): Int

    @Query("DELETE FROM spam_rules")
    suspend fun clearSpamRules(): Int

    // Quarantined messages
    @Query("SELECT * FROM quarantined_messages ORDER BY receivedAtMillis DESC, id DESC")
    fun observeQuarantinedMessages(): Flow<List<QuarantinedMessageEntity>>

    @Query("SELECT COUNT(*) FROM quarantined_messages")
    fun observeQuarantinedCount(): Flow<Int>

    @Query("SELECT * FROM quarantined_messages ORDER BY receivedAtMillis DESC, id DESC")
    suspend fun getAllQuarantinedMessages(): List<QuarantinedMessageEntity>

    @Query("SELECT * FROM quarantined_messages WHERE id = :id LIMIT 1")
    suspend fun getQuarantinedMessage(id: Long): QuarantinedMessageEntity?

    @Query("SELECT * FROM quarantined_messages WHERE uid = :uid LIMIT 1")
    suspend fun getQuarantinedMessageByUid(uid: String): QuarantinedMessageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertQuarantinedMessage(message: QuarantinedMessageEntity): Long

    @Query("DELETE FROM quarantined_messages WHERE id = :id")
    suspend fun deleteQuarantinedMessage(id: Long): Int

    @Query("DELETE FROM quarantined_messages WHERE uid = :uid")
    suspend fun deleteQuarantinedMessageByUid(uid: String): Int

    @Query("DELETE FROM quarantined_messages WHERE receivedAtMillis < :cutoffMillis")
    suspend fun deleteQuarantinedOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM quarantined_messages")
    suspend fun clearQuarantinedMessages(): Int

    // Message drafts
    @Query("SELECT * FROM message_drafts ORDER BY updatedAtMillis DESC")
    fun observeAllDrafts(): Flow<List<MessageDraftEntity>>

    @Query("SELECT * FROM message_drafts WHERE addressKey = :addressKey LIMIT 1")
    fun observeDraft(addressKey: String): Flow<MessageDraftEntity?>

    @Query("SELECT * FROM message_drafts ORDER BY updatedAtMillis DESC")
    suspend fun getAllDrafts(): List<MessageDraftEntity>

    @Query("SELECT * FROM message_drafts WHERE addressKey = :addressKey LIMIT 1")
    suspend fun getDraft(addressKey: String): MessageDraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(draft: MessageDraftEntity)

    @Query("DELETE FROM message_drafts WHERE addressKey = :addressKey")
    suspend fun deleteDraft(addressKey: String): Int

    @Query("DELETE FROM message_drafts")
    suspend fun clearDrafts(): Int
}

@Database(
    entities = [
        ThreadMetadataEntity::class,
        SpamRuleEntity::class,
        QuarantinedMessageEntity::class,
        MessageDraftEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PharosMessagesDatabase : RoomDatabase() {
    abstract fun messagesDao(): PharosMessagesDao

    companion object {
        const val DATABASE_NAME = "pharos_messages.db"

        @Volatile
        private var instance: PharosMessagesDatabase? = null

        fun getInstance(context: Context): PharosMessagesDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosMessagesDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
