package team.pharos.dialer.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "speed_dial")
data class SpeedDialEntity(
    @PrimaryKey val slot: Int,
    val phoneNumber: String,
    val displayName: String
)

@Entity(tableName = "blocklist_rules")
data class BlocklistRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pattern: String,
    val matchType: String,
    val label: String = "",
    val isAllowlist: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "recording_rules")
data class RecordingRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetNumber: String,
    val action: String,
    val label: String = ""
)

@Entity(tableName = "call_recordings")
data class CallRecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val phoneNumber: String,
    val contactName: String = "",
    val direction: String,
    val startedAtMillis: Long,
    val durationMs: Long,
    val format: String,
    val tierUsed: String,
    val encryptedFilePath: String,
    val fileSizeBytes: Long,
    val waveformPeaks: String = "",
    val note: String = "",
    val isStarred: Boolean = false
)

@Dao
interface PharosDialerDao {
    // Speed dial
    @Query("SELECT * FROM speed_dial ORDER BY slot ASC")
    fun observeSpeedDials(): Flow<List<SpeedDialEntity>>

    @Query("SELECT * FROM speed_dial ORDER BY slot ASC")
    suspend fun getSpeedDials(): List<SpeedDialEntity>

    @Query("SELECT * FROM speed_dial WHERE slot = :slot")
    suspend fun getSpeedDial(slot: Int): SpeedDialEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSpeedDial(entry: SpeedDialEntity)

    @Query("DELETE FROM speed_dial WHERE slot = :slot")
    suspend fun deleteSpeedDial(slot: Int): Int

    @Query("DELETE FROM speed_dial")
    suspend fun clearSpeedDials(): Int

    // Blocklist / allowlist rules
    @Query("SELECT * FROM blocklist_rules ORDER BY isAllowlist DESC, createdAtMillis DESC, id DESC")
    fun observeBlocklistRules(): Flow<List<BlocklistRuleEntity>>

    @Query("SELECT * FROM blocklist_rules ORDER BY isAllowlist DESC, createdAtMillis DESC, id DESC")
    suspend fun getAllBlocklistRules(): List<BlocklistRuleEntity>

    @Query("SELECT * FROM blocklist_rules WHERE id = :id")
    suspend fun getBlocklistRule(id: Long): BlocklistRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBlocklistRule(rule: BlocklistRuleEntity): Long

    @Update
    suspend fun updateBlocklistRule(rule: BlocklistRuleEntity): Int

    @Query("DELETE FROM blocklist_rules WHERE id = :id")
    suspend fun deleteBlocklistRule(id: Long): Int

    @Query("DELETE FROM blocklist_rules")
    suspend fun clearBlocklistRules(): Int

    // Recording rules
    @Query("SELECT * FROM recording_rules ORDER BY targetNumber ASC, id ASC")
    fun observeRecordingRules(): Flow<List<RecordingRuleEntity>>

    @Query("SELECT * FROM recording_rules ORDER BY targetNumber ASC, id ASC")
    suspend fun getAllRecordingRules(): List<RecordingRuleEntity>

    @Query("SELECT * FROM recording_rules WHERE id = :id")
    suspend fun getRecordingRule(id: Long): RecordingRuleEntity?

    @Query("SELECT * FROM recording_rules WHERE targetNumber = :targetNumber LIMIT 1")
    suspend fun getRecordingRuleByNumber(targetNumber: String): RecordingRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecordingRule(rule: RecordingRuleEntity): Long

    @Update
    suspend fun updateRecordingRule(rule: RecordingRuleEntity): Int

    @Query("DELETE FROM recording_rules WHERE id = :id")
    suspend fun deleteRecordingRule(id: Long): Int

    @Query("DELETE FROM recording_rules")
    suspend fun clearRecordingRules(): Int

    // Call recordings
    @Query("SELECT * FROM call_recordings ORDER BY startedAtMillis DESC, id DESC")
    fun observeRecordings(): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings WHERE isStarred = 1 ORDER BY startedAtMillis DESC, id DESC")
    fun observeStarredRecordings(): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings WHERE phoneNumber = :phoneNumber ORDER BY startedAtMillis DESC, id DESC")
    fun observeRecordingsForNumber(phoneNumber: String): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings ORDER BY startedAtMillis DESC, id DESC")
    suspend fun getRecordings(): List<CallRecordingEntity>

    @Query("SELECT * FROM call_recordings WHERE id = :id")
    suspend fun getRecording(id: Long): CallRecordingEntity?

    @Query("SELECT * FROM call_recordings WHERE startedAtMillis < :cutoffMillis ORDER BY startedAtMillis ASC, id ASC")
    suspend fun getRecordingsOlderThan(cutoffMillis: Long): List<CallRecordingEntity>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM call_recordings")
    suspend fun getTotalRecordingsSizeBytes(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecording(recording: CallRecordingEntity): Long

    @Update
    suspend fun updateRecording(recording: CallRecordingEntity): Int

    @Query("UPDATE call_recordings SET note = :note WHERE id = :id")
    suspend fun updateRecordingNote(id: Long, note: String): Int

    @Query("UPDATE call_recordings SET isStarred = :isStarred WHERE id = :id")
    suspend fun setRecordingStarred(id: Long, isStarred: Boolean): Int

    @Query("DELETE FROM call_recordings WHERE id = :id")
    suspend fun deleteRecording(id: Long): Int

    @Query("DELETE FROM call_recordings WHERE startedAtMillis < :cutoffMillis")
    suspend fun deleteRecordingsOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM call_recordings")
    suspend fun clearRecordings(): Int
}

@Database(
    entities = [
        SpeedDialEntity::class,
        BlocklistRuleEntity::class,
        RecordingRuleEntity::class,
        CallRecordingEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PharosDialerDatabase : RoomDatabase() {
    abstract fun dialerDao(): PharosDialerDao

    companion object {
        const val DATABASE_NAME = "pharos_dialer.db"

        @Volatile
        private var instance: PharosDialerDatabase? = null

        fun getInstance(context: Context): PharosDialerDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosDialerDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
