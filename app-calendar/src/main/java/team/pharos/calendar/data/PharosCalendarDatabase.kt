package team.pharos.calendar.data

import android.content.Context
import androidx.room.ColumnInfo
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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "local_calendars",
    indices = [
        Index(value = ["uid"], unique = true)
    ]
)
data class LocalCalendarEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    val isVisible: Boolean = true,
    val isDefault: Boolean = false,
    val isPrivate: Boolean = true,
    @ColumnInfo(defaultValue = "''") val uid: String = ""
)

@Entity(
    tableName = "calendar_events",
    indices = [
        Index(value = ["calendarId"]),
        Index(value = ["startEpochMillis"]),
        Index(value = ["uid"], unique = true)
    ]
)
data class CalendarEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uid: String,
    val calendarId: Long,
    val title: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val timeZoneId: String = "UTC",
    val isAllDay: Boolean = false,
    val rrule: String? = null,
    val exdates: String = "",
    val rdates: String = "",
    val reminderMinutes: Int? = null,
    val isTask: Boolean = false,
    val isCompleted: Boolean = false,
    val attendees: String = "",
    val linkedNoteId: String? = null,
    val systemEventId: Long? = null,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "event_templates",
    indices = [
        Index(value = ["uid"], unique = true)
    ]
)
data class EventTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val durationMinutes: Int = 60,
    val calendarId: Long = 1L,
    val location: String = "",
    val description: String = "",
    val reminderMinutes: Int? = 15,
    val isAllDay: Boolean = false,
    @ColumnInfo(defaultValue = "''") val uid: String = ""
)

@Entity(
    tableName = "persisted_snoozes",
    primaryKeys = ["eventId", "occurrenceStartMillis"],
    indices = [
        Index(value = ["triggerAtMillis"])
    ]
)
data class PersistedSnoozeEntity(
    val eventId: Long,
    val eventUid: String = "",
    val occurrenceStartMillis: Long = 0L,
    val triggerAtMillis: Long,
    val title: String = "",
    val location: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Dao
interface PharosCalendarDao {
    // Local calendars
    @Query("SELECT * FROM local_calendars ORDER BY isDefault DESC, id ASC")
    fun observeCalendars(): Flow<List<LocalCalendarEntity>>

    @Query("SELECT * FROM local_calendars ORDER BY isDefault DESC, id ASC")
    suspend fun getCalendars(): List<LocalCalendarEntity>

    @Query("SELECT * FROM local_calendars WHERE id = :id")
    suspend fun getCalendarById(id: Long): LocalCalendarEntity?

    @Query("SELECT * FROM local_calendars WHERE uid = :uid ORDER BY id ASC LIMIT 1")
    suspend fun getCalendarByUid(uid: String): LocalCalendarEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCalendar(calendar: LocalCalendarEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCalendar(calendar: LocalCalendarEntity): Long

    @Update
    suspend fun updateCalendar(calendar: LocalCalendarEntity): Int

    @Query("UPDATE local_calendars SET isVisible = :visible WHERE id = :id")
    suspend fun setCalendarVisible(id: Long, visible: Boolean): Int

    @Query("DELETE FROM local_calendars WHERE id = :id")
    suspend fun deleteCalendar(id: Long): Int

    // Calendar events and tasks
    @Query("SELECT * FROM calendar_events ORDER BY startEpochMillis ASC, id ASC")
    fun observeEvents(): Flow<List<CalendarEventEntity>>

    @Query(
        "SELECT * FROM calendar_events " +
            "WHERE (startEpochMillis <= :rangeEndMillis AND endEpochMillis >= :rangeStartMillis) " +
            "OR (rrule IS NOT NULL AND rrule != '') " +
            "ORDER BY startEpochMillis ASC, id ASC"
    )
    fun observeEventsInRange(
        rangeStartMillis: Long,
        rangeEndMillis: Long
    ): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events ORDER BY startEpochMillis ASC, id ASC")
    suspend fun getEvents(): List<CalendarEventEntity>

    @Query(
        "SELECT * FROM calendar_events " +
            "WHERE (startEpochMillis <= :rangeEndMillis AND endEpochMillis >= :rangeStartMillis) " +
            "OR (rrule IS NOT NULL AND rrule != '') " +
            "ORDER BY startEpochMillis ASC, id ASC"
    )
    suspend fun getEventsInRange(
        rangeStartMillis: Long,
        rangeEndMillis: Long
    ): List<CalendarEventEntity>

    @Query("SELECT * FROM calendar_events WHERE id = :id")
    suspend fun getEventById(id: Long): CalendarEventEntity?

    @Query("SELECT * FROM calendar_events WHERE uid = :uid ORDER BY id ASC LIMIT 1")
    suspend fun getEventByUid(uid: String): CalendarEventEntity?

    @Query("SELECT * FROM calendar_events WHERE reminderMinutes IS NOT NULL ORDER BY startEpochMillis ASC, id ASC")
    suspend fun getEventsWithReminders(): List<CalendarEventEntity>

    @Query("SELECT * FROM calendar_events WHERE isTask = 1 ORDER BY isCompleted ASC, startEpochMillis ASC, id ASC")
    fun observeTasks(): Flow<List<CalendarEventEntity>>

    @Query("SELECT * FROM calendar_events WHERE isTask = 1 ORDER BY isCompleted ASC, startEpochMillis ASC, id ASC")
    suspend fun getTasks(): List<CalendarEventEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEvent(event: CalendarEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvent(event: CalendarEventEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEvents(events: List<CalendarEventEntity>): List<Long>

    @Update
    suspend fun updateEvent(event: CalendarEventEntity): Int

    @Query("UPDATE calendar_events SET isCompleted = :completed WHERE id = :id")
    suspend fun setEventCompleted(id: Long, completed: Boolean): Int

    @Query("DELETE FROM calendar_events WHERE id = :id")
    suspend fun deleteEvent(id: Long): Int

    @Query("DELETE FROM calendar_events WHERE calendarId = :calendarId")
    suspend fun deleteEventsForCalendar(calendarId: Long): Int

    // Event templates
    @Query("SELECT * FROM event_templates ORDER BY id ASC")
    fun observeTemplates(): Flow<List<EventTemplateEntity>>

    @Query("SELECT * FROM event_templates ORDER BY id ASC")
    suspend fun getTemplates(): List<EventTemplateEntity>

    @Query("SELECT * FROM event_templates WHERE id = :id")
    suspend fun getTemplateById(id: Long): EventTemplateEntity?

    @Query("SELECT * FROM event_templates WHERE uid = :uid ORDER BY id ASC LIMIT 1")
    suspend fun getTemplateByUid(uid: String): EventTemplateEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTemplate(template: EventTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: EventTemplateEntity): Long

    @Update
    suspend fun updateTemplate(template: EventTemplateEntity): Int

    @Query("DELETE FROM event_templates WHERE id = :id")
    suspend fun deleteTemplate(id: Long): Int

    // Persisted reminder snoozes
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnooze(snooze: PersistedSnoozeEntity)

    @Query("SELECT * FROM persisted_snoozes ORDER BY triggerAtMillis ASC, eventId ASC")
    suspend fun getAllSnoozes(): List<PersistedSnoozeEntity>

    @Query(
        "DELETE FROM persisted_snoozes " +
            "WHERE eventId = :eventId AND occurrenceStartMillis = :occurrenceStartMillis"
    )
    suspend fun deleteSnooze(eventId: Long, occurrenceStartMillis: Long): Int

    @Query("DELETE FROM persisted_snoozes WHERE eventId = :eventId")
    suspend fun deleteSnoozesForEvent(eventId: Long): Int

    @Query("DELETE FROM persisted_snoozes WHERE triggerAtMillis <= :nowMillis")
    suspend fun deleteExpiredSnoozes(nowMillis: Long): Int
}

@Database(
    entities = [
        LocalCalendarEntity::class,
        CalendarEventEntity::class,
        EventTemplateEntity::class,
        PersistedSnoozeEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class PharosCalendarDatabase : RoomDatabase() {
    abstract fun calendarDao(): PharosCalendarDao

    companion object {
        const val DATABASE_NAME = "pharos_calendar.db"

        /**
         * Migrates schema v1 -> v2:
         * 1. Adds `uid` column (`TEXT NOT NULL DEFAULT ''`) to `local_calendars` and
         *    `event_templates` if missing.
         * 2. Backfills blank/whitespace-only `uid` values across `local_calendars`,
         *    `calendar_events`, and `event_templates` with unique fallback UIDs.
         * 3. Deduplicates duplicate `uid` rows:
         *    - `local_calendars`: reparents `calendar_events.calendarId` and
         *      `event_templates.calendarId` to the highest `id` row per `uid`, then removes duplicates.
         *    - `calendar_events`: keeps the latest `updatedAtMillis` (tie-breaking by highest `id`).
         *    - `event_templates`: keeps the highest `id` row per `uid`.
         * 4. Drops any legacy non-unique `uid` indexes and creates UNIQUE indexes on `uid` for
         *    `local_calendars`, `calendar_events`, and `event_templates`.
         * 5. Creates `persisted_snoozes` table and its `triggerAtMillis` index.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                if (!hasColumn(db, "local_calendars", "uid")) {
                    db.execSQL(
                        "ALTER TABLE `local_calendars` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''"
                    )
                }
                if (!hasColumn(db, "event_templates", "uid")) {
                    db.execSQL(
                        "ALTER TABLE `event_templates` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''"
                    )
                }

                backfillBlankUids(db, "local_calendars", "legacy-cal-")
                backfillBlankUids(db, "calendar_events", "legacy-evt-")
                backfillBlankUids(db, "event_templates", "legacy-tpl-")

                val duplicateCalendarIdsSubquery =
                    "SELECT dup.`id` FROM `local_calendars` AS dup " +
                        "WHERE EXISTS (" +
                        "SELECT 1 FROM `local_calendars` AS newer " +
                        "WHERE newer.`uid` = dup.`uid` AND newer.`id` > dup.`id`" +
                        ")"

                reparentCalendarForeignKey(db, "calendar_events", duplicateCalendarIdsSubquery)
                reparentCalendarForeignKey(db, "event_templates", duplicateCalendarIdsSubquery)

                db.execSQL(
                    "DELETE FROM `local_calendars` " +
                        "WHERE EXISTS (" +
                        "SELECT 1 FROM `local_calendars` AS newer " +
                        "WHERE newer.`uid` = `local_calendars`.`uid` " +
                        "AND newer.`id` > `local_calendars`.`id`" +
                        ")"
                )

                db.execSQL(
                    "DELETE FROM `calendar_events` " +
                        "WHERE EXISTS (" +
                        "SELECT 1 FROM `calendar_events` AS newer " +
                        "WHERE newer.`uid` = `calendar_events`.`uid` " +
                        "AND (" +
                        "newer.`updatedAtMillis` > `calendar_events`.`updatedAtMillis` " +
                        "OR (newer.`updatedAtMillis` = `calendar_events`.`updatedAtMillis` " +
                        "AND newer.`id` > `calendar_events`.`id`)" +
                        ")" +
                        ")"
                )

                db.execSQL(
                    "DELETE FROM `event_templates` " +
                        "WHERE EXISTS (" +
                        "SELECT 1 FROM `event_templates` AS newer " +
                        "WHERE newer.`uid` = `event_templates`.`uid` " +
                        "AND newer.`id` > `event_templates`.`id`" +
                        ")"
                )

                db.execSQL("DROP INDEX IF EXISTS `index_local_calendars_uid`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_local_calendars_uid` " +
                        "ON `local_calendars` (`uid`)"
                )

                db.execSQL("DROP INDEX IF EXISTS `index_calendar_events_uid`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_calendar_events_uid` " +
                        "ON `calendar_events` (`uid`)"
                )

                db.execSQL("DROP INDEX IF EXISTS `index_event_templates_uid`")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_event_templates_uid` " +
                        "ON `event_templates` (`uid`)"
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `persisted_snoozes` (" +
                        "`eventId` INTEGER NOT NULL, " +
                        "`eventUid` TEXT NOT NULL, " +
                        "`occurrenceStartMillis` INTEGER NOT NULL, " +
                        "`triggerAtMillis` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`location` TEXT NOT NULL, " +
                        "`createdAtMillis` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`eventId`, `occurrenceStartMillis`)" +
                        ")"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_persisted_snoozes_triggerAtMillis` " +
                        "ON `persisted_snoozes` (`triggerAtMillis`)"
                )
            }
        }

        private fun hasColumn(
            db: SupportSQLiteDatabase,
            tableName: String,
            columnName: String
        ): Boolean = db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            if (nameIndex < 0) return@use false
            while (cursor.moveToNext()) {
                if (cursor.getString(nameIndex) == columnName) {
                    return@use true
                }
            }
            false
        }

        private fun backfillBlankUids(
            db: SupportSQLiteDatabase,
            tableName: String,
            prefix: String
        ) {
            db.execSQL(
                "UPDATE `$tableName` " +
                    "SET `uid` = '$prefix' || `id` || '-' || lower(hex(randomblob(8))) || '@pharos.local' " +
                    "WHERE trim(replace(replace(replace(`uid`, char(9), ''), char(10), ''), char(13), '')) = ''"
            )
        }

        private fun reparentCalendarForeignKey(
            db: SupportSQLiteDatabase,
            childTable: String,
            duplicateCalendarIdsSubquery: String
        ) {
            db.execSQL(
                "UPDATE `$childTable` " +
                    "SET `calendarId` = (" +
                    "SELECT keeper.`id` FROM `local_calendars` AS keeper " +
                    "WHERE keeper.`uid` = (" +
                    "SELECT old.`uid` FROM `local_calendars` AS old " +
                    "WHERE old.`id` = `$childTable`.`calendarId`" +
                    ") " +
                    "ORDER BY keeper.`id` DESC " +
                    "LIMIT 1" +
                    ") " +
                    "WHERE `calendarId` IN ($duplicateCalendarIdsSubquery)"
            )
        }

        @Volatile
        private var instance: PharosCalendarDatabase? = null

        fun getInstance(context: Context): PharosCalendarDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosCalendarDatabase::class.java,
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
