package team.pharos.calendar.data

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

@Entity(tableName = "local_calendars")
data class LocalCalendarEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorArgb: Int,
    val isVisible: Boolean = true,
    val isDefault: Boolean = false,
    val isPrivate: Boolean = true
)

@Entity(
    tableName = "calendar_events",
    indices = [
        Index(value = ["calendarId"]),
        Index(value = ["startEpochMillis"]),
        Index(value = ["uid"])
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

@Entity(tableName = "event_templates")
data class EventTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val durationMinutes: Int = 60,
    val calendarId: Long = 1L,
    val location: String = "",
    val description: String = "",
    val reminderMinutes: Int? = 15,
    val isAllDay: Boolean = false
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: EventTemplateEntity): Long

    @Update
    suspend fun updateTemplate(template: EventTemplateEntity): Int

    @Query("DELETE FROM event_templates WHERE id = :id")
    suspend fun deleteTemplate(id: Long): Int
}

@Database(
    entities = [
        LocalCalendarEntity::class,
        CalendarEventEntity::class,
        EventTemplateEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class PharosCalendarDatabase : RoomDatabase() {
    abstract fun calendarDao(): PharosCalendarDao

    companion object {
        const val DATABASE_NAME = "pharos_calendar.db"

        @Volatile
        private var instance: PharosCalendarDatabase? = null

        fun getInstance(context: Context): PharosCalendarDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    PharosCalendarDatabase::class.java,
                    DATABASE_NAME
                )
                    .build()
                    .also { created ->
                        instance = created
                    }
            }
    }
}
