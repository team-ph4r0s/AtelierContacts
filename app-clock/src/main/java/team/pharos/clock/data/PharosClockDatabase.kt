package team.pharos.clock.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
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
import java.util.TreeMap
import kotlinx.coroutines.flow.Flow
import team.pharos.clock.core.ActiveTimerState
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.TimerPreset
import team.pharos.clock.core.WorldClockCity

@Entity(
    tableName = "alarms",
    indices = [
        Index(value = ["uid"], unique = true),
        Index(value = ["isEnabled"]),
        Index(value = ["hour", "minute"])
    ]
)
data class AlarmEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val uid: String,
    val hour: Int,
    val minute: Int,
    val label: String = "",
    val repeatDaysMask: Int = 0,
    val isEnabled: Boolean = true,
    val vibrate: Boolean = true,
    val gradualVolumeSeconds: Int = 30,
    val snoozeMinutes: Int = 10,
    val dismissMode: String = DismissMode.NONE.name,
    val skipNextTriggerEpochMillis: Long? = null,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val ringtoneUri: String? = null
)

@Entity(
    tableName = "world_clocks",
    indices = [
        Index(value = ["zoneId"], unique = true),
        Index(value = ["sortOrder"])
    ]
)
data class WorldClockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val zoneId: String,
    val displayNameEn: String,
    val displayNameRu: String,
    val sortOrder: Int = 0
)

@Entity(
    tableName = "timer_presets",
    indices = [
        Index(value = ["uid"], unique = true)
    ]
)
data class TimerPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val durationSeconds: Long,
    @ColumnInfo(defaultValue = "")
    val uid: String = ""
)

@Entity(tableName = "active_timers")
data class ActiveTimerEntity(
    @PrimaryKey val timerId: String,
    val label: String = "",
    val durationMillis: Long,
    val remainingMillis: Long,
    val targetEndEpochMillis: Long = 0L,
    val isRunning: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "stopwatch_state")
data class StopwatchStateEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val isRunning: Boolean = false,
    val accumulatedMillis: Long = 0L,
    val startedAtElapsedMillis: Long = 0L,
    val startedAtEpochMillis: Long = 0L,
    val lapsJson: String = "[]",
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

fun AlarmEntity.toDomain(): AlarmItem = AlarmItem(
    id = id,
    uid = uid,
    hour = hour,
    minute = minute,
    label = label,
    repeatDaysMask = repeatDaysMask,
    isEnabled = isEnabled,
    vibrate = vibrate,
    gradualVolumeSeconds = gradualVolumeSeconds,
    snoozeMinutes = snoozeMinutes,
    dismissMode = DismissMode.entries.firstOrNull { it.name == dismissMode } ?: DismissMode.NONE,
    skipNextTriggerEpochMillis = skipNextTriggerEpochMillis,
    updatedAtMillis = updatedAtMillis,
    ringtoneUri = ringtoneUri
)

fun AlarmItem.toEntity(): AlarmEntity = AlarmEntity(
    id = id,
    uid = uid,
    hour = hour,
    minute = minute,
    label = label,
    repeatDaysMask = repeatDaysMask,
    isEnabled = isEnabled,
    vibrate = vibrate,
    gradualVolumeSeconds = gradualVolumeSeconds,
    snoozeMinutes = snoozeMinutes,
    dismissMode = dismissMode.name,
    skipNextTriggerEpochMillis = skipNextTriggerEpochMillis,
    updatedAtMillis = updatedAtMillis,
    ringtoneUri = ringtoneUri
)

fun WorldClockEntity.toDomain(): WorldClockCity = WorldClockCity(
    id = id,
    zoneId = zoneId,
    displayNameEn = displayNameEn,
    displayNameRu = displayNameRu,
    sortOrder = sortOrder
)

fun WorldClockCity.toEntity(): WorldClockEntity = WorldClockEntity(
    id = id,
    zoneId = zoneId,
    displayNameEn = displayNameEn,
    displayNameRu = displayNameRu,
    sortOrder = sortOrder
)

fun TimerPresetEntity.toDomain(): TimerPreset = TimerPreset(
    id = id,
    label = label,
    durationSeconds = durationSeconds,
    uid = uid
)

fun TimerPreset.toEntity(): TimerPresetEntity = TimerPresetEntity(
    id = id,
    label = label,
    durationSeconds = durationSeconds,
    uid = uid
)

fun ActiveTimerEntity.toDomain(): ActiveTimerState = ActiveTimerState(
    timerId = timerId,
    label = label,
    durationMillis = durationMillis,
    remainingMillis = remainingMillis,
    targetEndEpochMillis = targetEndEpochMillis,
    isRunning = isRunning,
    updatedAtMillis = updatedAtMillis
)

fun ActiveTimerState.toEntity(): ActiveTimerEntity = ActiveTimerEntity(
    timerId = timerId,
    label = label,
    durationMillis = durationMillis,
    remainingMillis = remainingMillis,
    targetEndEpochMillis = targetEndEpochMillis,
    isRunning = isRunning,
    updatedAtMillis = updatedAtMillis
)

@Dao
interface PharosClockDao {
    // Alarms
    @Query("SELECT * FROM alarms ORDER BY hour ASC, minute ASC, id ASC")
    fun observeAlarms(): Flow<List<AlarmEntity>>

    @Query("SELECT * FROM alarms ORDER BY hour ASC, minute ASC, id ASC")
    suspend fun getAlarms(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE isEnabled = 1 ORDER BY hour ASC, minute ASC, id ASC")
    suspend fun getEnabledAlarms(): List<AlarmEntity>

    @Query("SELECT * FROM alarms WHERE id = :id")
    suspend fun getAlarmById(id: Long): AlarmEntity?

    @Query("SELECT * FROM alarms WHERE uid = :uid ORDER BY id ASC LIMIT 1")
    suspend fun getAlarmByUid(uid: String): AlarmEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlarm(alarm: AlarmEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlarms(alarms: List<AlarmEntity>): List<Long>

    @Update
    suspend fun updateAlarm(alarm: AlarmEntity): Int

    @Query("UPDATE alarms SET isEnabled = :enabled WHERE id = :id")
    suspend fun setAlarmEnabled(id: Long, enabled: Boolean): Int

    @Query("UPDATE alarms SET skipNextTriggerEpochMillis = :skipNextTriggerEpochMillis WHERE id = :id")
    suspend fun setSkipNext(id: Long, skipNextTriggerEpochMillis: Long?): Int

    @Query("DELETE FROM alarms WHERE id = :id")
    suspend fun deleteAlarmById(id: Long): Int

    @Delete
    suspend fun deleteAlarm(alarm: AlarmEntity): Int

    // World clocks
    @Query("SELECT * FROM world_clocks ORDER BY sortOrder ASC, id ASC")
    fun observeWorldClocks(): Flow<List<WorldClockEntity>>

    @Query("SELECT * FROM world_clocks ORDER BY sortOrder ASC, id ASC")
    suspend fun getWorldClocks(): List<WorldClockEntity>

    @Query("SELECT * FROM world_clocks WHERE id = :id")
    suspend fun getWorldClockById(id: Long): WorldClockEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorldClock(city: WorldClockEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorldClocks(cities: List<WorldClockEntity>): List<Long>

    @Update
    suspend fun updateWorldClock(city: WorldClockEntity): Int

    @Query("DELETE FROM world_clocks WHERE id = :id")
    suspend fun deleteWorldClockById(id: Long): Int

    @Delete
    suspend fun deleteWorldClock(city: WorldClockEntity): Int

    // Timer presets
    @Query("SELECT * FROM timer_presets ORDER BY durationSeconds ASC, id ASC")
    fun observeTimerPresets(): Flow<List<TimerPresetEntity>>

    @Query("SELECT * FROM timer_presets ORDER BY durationSeconds ASC, id ASC")
    suspend fun getTimerPresets(): List<TimerPresetEntity>

    @Query("SELECT * FROM timer_presets WHERE id = :id")
    suspend fun getTimerPresetById(id: Long): TimerPresetEntity?

    @Query("SELECT * FROM timer_presets WHERE uid = :uid ORDER BY id ASC LIMIT 1")
    suspend fun getTimerPresetByUid(uid: String): TimerPresetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimerPreset(preset: TimerPresetEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimerPresets(presets: List<TimerPresetEntity>): List<Long>

    @Update
    suspend fun updateTimerPreset(preset: TimerPresetEntity): Int

    @Query("DELETE FROM timer_presets WHERE id = :id")
    suspend fun deleteTimerPresetById(id: Long): Int

    @Delete
    suspend fun deleteTimerPreset(preset: TimerPresetEntity): Int

    // Active timers
    @Query("SELECT * FROM active_timers ORDER BY updatedAtMillis ASC, timerId ASC")
    fun observeActiveTimers(): Flow<List<ActiveTimerEntity>>

    @Query("SELECT * FROM active_timers ORDER BY updatedAtMillis ASC, timerId ASC")
    suspend fun getActiveTimers(): List<ActiveTimerEntity>

    @Query("SELECT * FROM active_timers WHERE timerId = :timerId")
    suspend fun getActiveTimerById(timerId: String): ActiveTimerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActiveTimer(timer: ActiveTimerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertActiveTimers(timers: List<ActiveTimerEntity>)

    @Update
    suspend fun updateActiveTimer(timer: ActiveTimerEntity): Int

    @Query("DELETE FROM active_timers WHERE timerId = :timerId")
    suspend fun deleteActiveTimerById(timerId: String): Int

    @Delete
    suspend fun deleteActiveTimer(timer: ActiveTimerEntity): Int

    @Query("DELETE FROM active_timers")
    suspend fun clearActiveTimers(): Int

    // Stopwatch state
    @Query("SELECT * FROM stopwatch_state WHERE id = 1 LIMIT 1")
    fun observeStopwatchState(): Flow<StopwatchStateEntity?>

    @Query("SELECT * FROM stopwatch_state WHERE id = 1 LIMIT 1")
    suspend fun getStopwatchState(): StopwatchStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStopwatchState(state: StopwatchStateEntity)

    @Query("DELETE FROM stopwatch_state")
    suspend fun clearStopwatchState(): Int
}

@Database(
    entities = [
        AlarmEntity::class,
        WorldClockEntity::class,
        TimerPresetEntity::class,
        ActiveTimerEntity::class,
        StopwatchStateEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PharosClockDatabase : RoomDatabase() {
    abstract fun clockDao(): PharosClockDao

    companion object {
        const val DATABASE_NAME = "pharos_clock.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                if (!hasColumn(db, "alarms", "ringtoneUri")) {
                    db.execSQL("ALTER TABLE `alarms` ADD COLUMN `ringtoneUri` TEXT")
                }
                if (hasColumn(db, "alarms", "uid")) {
                    backfillAndDedupeUids(db, "alarms", "alarm")
                    ensureUniqueUidIndex(db, "alarms")
                }

                if (!hasColumn(db, "timer_presets", "uid")) {
                    db.execSQL(
                        "ALTER TABLE `timer_presets` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''"
                    )
                }
                backfillAndDedupeUids(db, "timer_presets", "timer-preset")
                ensureUniqueUidIndex(db, "timer_presets")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `active_timers` (
                        `timerId` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `durationMillis` INTEGER NOT NULL,
                        `remainingMillis` INTEGER NOT NULL,
                        `targetEndEpochMillis` INTEGER NOT NULL,
                        `isRunning` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`timerId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stopwatch_state` (
                        `id` INTEGER NOT NULL,
                        `isRunning` INTEGER NOT NULL,
                        `accumulatedMillis` INTEGER NOT NULL,
                        `startedAtElapsedMillis` INTEGER NOT NULL,
                        `startedAtEpochMillis` INTEGER NOT NULL,
                        `lapsJson` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private fun hasColumn(
            db: SupportSQLiteDatabase,
            tableName: String,
            columnName: String
        ): Boolean {
            db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    if (cursor.getString(nameIndex) == columnName) {
                        return true
                    }
                }
            }
            return false
        }

        private fun backfillAndDedupeUids(
            db: SupportSQLiteDatabase,
            tableName: String,
            fallbackPrefix: String
        ) {
            val rows = mutableListOf<Pair<Long, String>>()
            db.query("SELECT id, uid FROM `$tableName` ORDER BY id ASC").use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow("id")
                val uidIndex = cursor.getColumnIndexOrThrow("uid")
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIndex)
                    val uid = if (cursor.isNull(uidIndex)) "" else cursor.getString(uidIndex)
                    rows.add(id to uid)
                }
            }

            val existingTrimmed = rows.mapNotNullTo(HashSet()) { (_, raw) ->
                raw.trim().takeIf { it.isNotEmpty() }
            }
            val seen = HashSet<String>(rows.size)

            for ((id, rawUid) in rows) {
                val trimmed = rawUid.trim()
                val resolved = if (trimmed.isNotEmpty() && seen.add(trimmed)) {
                    trimmed
                } else {
                    val base = if (trimmed.isEmpty()) "$fallbackPrefix-$id" else "$trimmed-$id"
                    var unique = base
                    var suffix = 1
                    while (unique in seen || unique in existingTrimmed) {
                        unique = "$base-$suffix"
                        suffix++
                    }
                    seen.add(unique)
                    unique
                }
                if (resolved != rawUid) {
                    db.execSQL(
                        "UPDATE `$tableName` SET `uid` = ? WHERE `id` = ?",
                        arrayOf<Any>(resolved, id)
                    )
                }
            }
        }

        private fun ensureUniqueUidIndex(db: SupportSQLiteDatabase, tableName: String) {
            val expectedIndexName = "index_${tableName}_uid"
            var hasExpectedUniqueIndex = false
            val indexesToDrop = mutableListOf<String>()

            db.query("PRAGMA index_list(`$tableName`)").use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                val uniqueIndex = cursor.getColumnIndexOrThrow("unique")
                val originIndex = cursor.getColumnIndex("origin")
                while (cursor.moveToNext()) {
                    val indexName = cursor.getString(nameIndex)
                    val isUnique = cursor.getInt(uniqueIndex) != 0
                    val origin = if (originIndex >= 0 && !cursor.isNull(originIndex)) {
                        cursor.getString(originIndex)
                    } else {
                        "c"
                    }
                    if (origin == "pk" || indexName.startsWith("sqlite_autoindex_")) continue
                    if (getIndexColumns(db, indexName) == listOf("uid")) {
                        if (indexName == expectedIndexName && isUnique) {
                            hasExpectedUniqueIndex = true
                        } else if (!isUnique) {
                            indexesToDrop.add(indexName)
                        }
                    }
                }
            }

            for (indexName in indexesToDrop) {
                db.execSQL("DROP INDEX IF EXISTS `$indexName`")
            }
            if (!hasExpectedUniqueIndex) {
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `$expectedIndexName` ON `$tableName` (`uid`)"
                )
            }
        }

        private fun getIndexColumns(db: SupportSQLiteDatabase, indexName: String): List<String> {
            val ordered = TreeMap<Int, String>()
            db.query("PRAGMA index_info(`$indexName`)").use { cursor ->
                val seqnoIndex = cursor.getColumnIndexOrThrow("seqno")
                val nameIndex = cursor.getColumnIndexOrThrow("name")
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(nameIndex)) {
                        ordered[cursor.getInt(seqnoIndex)] = cursor.getString(nameIndex)
                    }
                }
            }
            return ordered.values.toList()
        }

        @Volatile
        private var instance: PharosClockDatabase? = null

        fun getInstance(context: Context): PharosClockDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosClockDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
