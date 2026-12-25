package team.pharos.contacts.data

import android.content.ContentResolver
import android.content.ContentValues
import android.provider.CalendarContract
import java.time.LocalDate
import java.util.TimeZone
import team.pharos.common.ContactRecord

data class BirthdayEvent(
    val contactId: Long,
    val title: String,
    val monthDay: String,
    val age: Int?
)

class BirthdayCalendarSyncManager(private val resolver: ContentResolver) {
    fun eventFor(contact: ContactRecord, currentYear: Int): BirthdayEvent? {
        val birthday = contact.birthday ?: return null
        val monthDay = birthday.takeLast(5).takeIf { it.matches(MONTH_DAY_REGEX) } ?: return null
        val year = birthday.takeIf { it.length >= 10 }?.take(4)?.toIntOrNull()
        return BirthdayEvent(
            contactId = contact.id,
            title = "День рождения: ${contact.displayName}",
            monthDay = monthDay,
            age = year?.let { currentYear - it }
        )
    }

    fun upsert(event: BirthdayEvent, calendarId: Long, year: Int): Boolean = runCatching {
        val marker = "$EVENT_UID_PREFIX${event.contactId}"
        val startDate = LocalDate.parse("$year-${event.monthDay}")
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, event.title)
            put(CalendarContract.Events.DESCRIPTION, event.age?.let { "Возраст: $it" }.orEmpty())
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getTimeZone("UTC").id)
            put(CalendarContract.Events.RRULE, "FREQ=YEARLY")
            put(CalendarContract.Events.DTSTART, startDate.toEpochDay() * MILLIS_PER_DAY)
            put(CalendarContract.Events.DTEND, startDate.plusDays(1).toEpochDay() * MILLIS_PER_DAY)
            put(CalendarContract.Events.UID_2445, marker)
        }
        val existingId = resolver.query(
            CalendarContract.Events.CONTENT_URI,
            arrayOf(CalendarContract.Events._ID),
            "${CalendarContract.Events.UID_2445} = ?",
            arrayOf(marker),
            null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }
        if (existingId == null) {
            resolver.insert(CalendarContract.Events.CONTENT_URI, values) != null
        } else {
            resolver.update(
                CalendarContract.Events.CONTENT_URI,
                values,
                "${CalendarContract.Events._ID} = ?",
                arrayOf(existingId.toString())
            ) == 1
        }
    }.getOrDefault(false)

    private companion object {
        const val EVENT_UID_PREFIX = "pharos_contact_birthday_"
        const val MILLIS_PER_DAY = 86_400_000L
        val MONTH_DAY_REGEX = Regex("\\d{2}-\\d{2}")
    }
}
