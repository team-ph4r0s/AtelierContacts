package team.pharos.contacts.data

import android.Manifest
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay
import java.time.Year
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import team.pharos.common.ContactRecord
import team.pharos.common.runCatchingCancellable
import team.pharos.contacts.R

enum class BirthdayBucket {
    TODAY,
    THIS_WEEK,
    THIS_MONTH,
    LATER
}

data class UpcomingBirthday(
    val contact: ContactRecord,
    val month: Int,
    val day: Int,
    val birthYear: Int?,
    val nextDate: LocalDate,
    val daysUntil: Int,
    val turningAge: Int?,
    val bucket: BirthdayBucket
)

object BirthdaysHelper {
    private const val FEBRUARY = 2
    private const val LEAP_DAY = 29
    private const val NON_LEAP_FALLBACK_DAY = 28
    private const val WEEK_END_DAYS = 7
    private const val MONTH_END_DAYS = 30

    private val FULL_ISO_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
    private val MONTH_DAY_REGEX = Regex("^--(\\d{2})-(\\d{2})$")
    private val COMPACT_ISO_REGEX = Regex("^(\\d{4})(\\d{2})(\\d{2})$")

    fun parseBirthday(raw: String?): Triple<Int?, Int, Int>? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null

        MONTH_DAY_REGEX.matchEntire(value)?.let { match ->
            val month = match.groupValues[1].toIntOrNull() ?: return null
            val day = match.groupValues[2].toIntOrNull() ?: return null
            return try {
                val monthDay = MonthDay.of(month, day)
                Triple(null, monthDay.monthValue, monthDay.dayOfMonth)
            } catch (_: DateTimeException) {
                null
            }
        }

        FULL_ISO_REGEX.matchEntire(value)?.let { match ->
            return parseFullDate(match)
        }

        COMPACT_ISO_REGEX.matchEntire(value)?.let { match ->
            return parseFullDate(match)
        }

        return null
    }

    fun resolveDateInYear(month: Int, day: Int, year: Int): LocalDate {
        if (month == FEBRUARY && day == LEAP_DAY && !Year.isLeap(year.toLong())) {
            return LocalDate.of(year, FEBRUARY, NON_LEAP_FALLBACK_DAY)
        }
        return LocalDate.of(year, month, day)
    }

    fun bucketFor(daysUntil: Int): BirthdayBucket = when {
        daysUntil <= 0 -> BirthdayBucket.TODAY
        daysUntil <= WEEK_END_DAYS -> BirthdayBucket.THIS_WEEK
        daysUntil <= MONTH_END_DAYS -> BirthdayBucket.THIS_MONTH
        else -> BirthdayBucket.LATER
    }

    fun computeUpcoming(
        contacts: List<ContactRecord>,
        today: LocalDate
    ): List<UpcomingBirthday> {
        if (contacts.isEmpty()) return emptyList()

        val result = ArrayList<UpcomingBirthday>()
        for (contact in contacts) {
            val (birthYear, month, day) = parseBirthday(contact.birthday) ?: continue
            val candidate = resolveDateInYear(month, day, today.year)
            val nextDate = if (candidate.isBefore(today)) {
                resolveDateInYear(month, day, today.year + 1)
            } else {
                candidate
            }
            val daysUntil = ChronoUnit.DAYS.between(today, nextDate).toInt()
            val turningAge = birthYear?.let { year -> (nextDate.year - year).takeIf { it >= 0 } }
            result.add(
                UpcomingBirthday(
                    contact = contact,
                    month = month,
                    day = day,
                    birthYear = birthYear,
                    nextDate = nextDate,
                    daysUntil = daysUntil,
                    turningAge = turningAge,
                    bucket = bucketFor(daysUntil)
                )
            )
        }

        return result.sortedWith(
            compareBy(
                { it.daysUntil },
                { it.contact.displayName.lowercase(Locale.ROOT) },
                { it.contact.id }
            )
        )
    }

    private fun parseFullDate(match: MatchResult): Triple<Int?, Int, Int>? {
        val year = match.groupValues[1].toIntOrNull() ?: return null
        if (year < 1) return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        return try {
            val date = LocalDate.of(year, month, day)
            Triple(date.year, date.monthValue, date.dayOfMonth)
        } catch (_: DateTimeException) {
            null
        }
    }
}

data class BirthdayEvent(
    val contactId: Long,
    val title: String,
    val monthDay: String,
    val age: Int?
)

class BirthdayCalendarSyncManager(
    private val resolver: ContentResolver,
    private val context: Context? = null,
    private val birthdayLabelProvider: (() -> String)? = null
) {
    fun hasWriteCalendarPermission(): Boolean {
        val ctx = context ?: return true
        return ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasReadCalendarPermission(): Boolean {
        val ctx = context ?: return true
        return ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun computeAllDayUtcBounds(date: LocalDate): Pair<Long, Long> {
        val startUtcMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val endUtcMillis = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        return startUtcMillis to endUtcMillis
    }

    fun eventFor(contact: ContactRecord, currentYear: Int): BirthdayEvent? {
        val (birthYear, month, day) = BirthdaysHelper.parseBirthday(contact.birthday) ?: return null
        val monthDay = String.format(Locale.ROOT, "%02d-%02d", month, day)
        val label = resolveBirthdayLabel()
        val displayName = contact.displayName.trim()
        val title = if (displayName.isNotEmpty()) "$label: $displayName" else label
        return BirthdayEvent(
            contactId = contact.id,
            title = title,
            monthDay = monthDay,
            age = birthYear?.let { (currentYear - it).takeIf { age -> age >= 0 } }
        )
    }

    fun upsert(event: BirthdayEvent, calendarId: Long, year: Int): Boolean {
        if (!hasWriteCalendarPermission() || !hasReadCalendarPermission()) return false
        return runCatchingCancellable {
            val (_, month, day) = BirthdaysHelper.parseBirthday("--${event.monthDay}")
                ?: return@runCatchingCancellable false
            val marker = "$EVENT_UID_PREFIX${event.contactId}"
            val startDate = BirthdaysHelper.resolveDateInYear(month, day, year)
            val (startUtcMillis, endUtcMillis) = computeAllDayUtcBounds(startDate)
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, event.title)
                put(CalendarContract.Events.DESCRIPTION, "")
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.EVENT_TIMEZONE, UTC_TIMEZONE_ID)
                put(CalendarContract.Events.RRULE, RRULE_YEARLY)
                put(CalendarContract.Events.DTSTART, startUtcMillis)
                put(CalendarContract.Events.DTEND, endUtcMillis)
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
    }

    fun findPrimaryWritableCalendarId(): Long? {
        if (!hasReadCalendarPermission()) return null
        return runCatchingCancellable {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.VISIBLE
            )
            val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
            val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())

            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                var fallbackId: Long? = null
                var visibleId: Long? = null
                var primaryId: Long? = null

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val isPrimary = cursor.getInt(1) == 1
                    val isVisible = cursor.getInt(2) == 1

                    if (isPrimary && isVisible) {
                        return@use id
                    }
                    if (isPrimary && primaryId == null) {
                        primaryId = id
                    }
                    if (isVisible && visibleId == null) {
                        visibleId = id
                    }
                    if (fallbackId == null) {
                        fallbackId = id
                    }
                }

                primaryId ?: visibleId ?: fallbackId
            }
        }.getOrNull()
    }

    fun syncAllBirthdays(contacts: List<ContactRecord>, year: Int): Int {
        if (!hasWriteCalendarPermission()) return 0
        return runCatchingCancellable {
            val calendarId = findPrimaryWritableCalendarId() ?: return@runCatchingCancellable 0
            var syncedCount = 0
            for (contact in contacts) {
                val event = eventFor(contact, year) ?: continue
                if (upsert(event, calendarId, year)) {
                    syncedCount++
                }
            }
            syncedCount
        }.getOrDefault(0)
    }

    private fun resolveBirthdayLabel(): String {
        birthdayLabelProvider?.invoke()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        context?.let { ctx ->
            runCatchingCancellable { ctx.getString(R.string.detail_section_birthday) }
                .getOrNull()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
        }
        return DEFAULT_BIRTHDAY_LABEL
    }

    private companion object {
        const val EVENT_UID_PREFIX = "pharos_contact_birthday_"
        const val UTC_TIMEZONE_ID = "UTC"
        const val RRULE_YEARLY = "FREQ=YEARLY"
        const val DEFAULT_BIRTHDAY_LABEL = "Birthday"
    }
}
