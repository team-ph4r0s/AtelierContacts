package team.pharos.clock.data

import android.content.Context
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
import kotlinx.coroutines.flow.Flow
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
    val updatedAtMillis: Long = System.currentTimeMillis()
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

@Entity(tableName = "timer_presets")
data class TimerPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val label: String,
    val durationSeconds: Long
)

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
    updatedAtMillis = updatedAtMillis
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
    updatedAtMillis = updatedAtMillis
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
    durationSeconds = durationSeconds
)

fun TimerPreset.toEntity(): TimerPresetEntity = TimerPresetEntity(
    id = id,
    label = label,
    durationSeconds = durationSeconds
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
}

@Database(
    entities = [
        AlarmEntity::class,
        WorldClockEntity::class,
        TimerPresetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PharosClockDatabase : RoomDatabase() {
    abstract fun clockDao(): PharosClockDao

    companion object {
        const val DATABASE_NAME = "pharos_clock.db"

        @Volatile
        private var instance: PharosClockDatabase? = null

        fun getInstance(context: Context): PharosClockDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosClockDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
