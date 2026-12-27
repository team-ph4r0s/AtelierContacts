package team.pharos.calendar

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.expandEvent
import team.pharos.calendar.reminder.CalendarReminderScheduler

class CalendarHardeningRegressionTest {

    @Test
    fun dailyCount5000StartingSixYearsAgoStillExpandsPast2000Periods() {
        val startDate = LocalDate.of(2020, 1, 1)
        val startMillis = startDate.atTime(9, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        val event = CalendarEvent(
            id = "daily-5000",
            uid = "uid-daily-5000",
            calendarId = "local:1",
            title = "Daily habit",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;COUNT=5000"
        )

        val windowStart = LocalDate.of(2026, 1, 1) // ~2192 days after startDate
        val windowEnd = LocalDate.of(2026, 1, 5)
        val occurrences = expandEvent(event, windowStart, windowEnd, ZoneOffset.UTC)

        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 2),
                LocalDate.of(2026, 1, 3),
                LocalDate.of(2026, 1, 4),
                LocalDate.of(2026, 1, 5)
            ),
            occurrences.map { it.displayDate }
        )
    }

    @Test
    fun dailyCountSeriesEndedBeforeWindowReturnsEmpty() {
        val startDate = LocalDate.of(2020, 1, 1)
        val startMillis = startDate.atTime(9, 0).atZone(ZoneOffset.UTC).toInstant().toEpochMilli()
        val event = CalendarEvent(
            id = "daily-100",
            uid = "uid-daily-100",
            calendarId = "local:1",
            title = "Old sprint",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;COUNT=100"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 1, 1),
            windowEndDate = LocalDate.of(2026, 1, 10),
            displayZone = ZoneOffset.UTC
        )
        assertTrue(occurrences.isEmpty())
    }

    @Test
    fun weeklyByDayCount5000ExpandsPast2000Periods() {
        // 2020-01-06 is Monday; 3 occurrences/week -> 2500th period is ~16 years later.
        // Verify a 3x/week series with COUNT=6000 starting 2020-01-06 is NOT truncated at 2000 occurrences.
        val startMillis = ZonedDateTime.of(2020, 1, 6, 10, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val event = CalendarEvent(
            id = "weekly-6000",
            uid = "uid-weekly-6000",
            calendarId = "local:1",
            title = "MWF standup",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=6000"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2035, 1, 1),
            windowEndDate = LocalDate.of(2035, 1, 7),
            displayZone = ZoneOffset.UTC
        )
        assertTrue("Expected occurrences well past 2000th occurrence", occurrences.isNotEmpty())
    }

    @Test
    fun recurringRescheduleHelperDetectsRruleAndRdates() {
        assertTrue(CalendarReminderScheduler.shouldUseRecurringReschedule("FREQ=WEEKLY", ""))
        assertTrue(CalendarReminderScheduler.shouldUseRecurringReschedule(null, "1700000000000"))
        assertTrue(CalendarReminderScheduler.shouldUseRecurringReschedule("  ", "1700000000000"))
        assertFalse(CalendarReminderScheduler.shouldUseRecurringReschedule(null, ""))
        assertFalse(CalendarReminderScheduler.shouldUseRecurringReschedule("   ", "   "))
    }

    @Test
    fun allDayUtcMidnightEventDoesNotShiftBackwardInNegativeUtcZone() {
        val utcDate = LocalDate.of(2026, 7, 15)
        val utcMidnight = utcDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val nextUtcMidnight = utcDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val event = CalendarEvent(
            id = "allday-ny",
            uid = "uid-allday-ny",
            calendarId = "local:1",
            title = "Holiday",
            startEpochMillis = utcMidnight,
            endEpochMillis = nextUtcMidnight,
            isAllDay = true,
            timeZoneId = "America/New_York"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 7, 14),
            windowEndDate = LocalDate.of(2026, 7, 16),
            displayZone = ZoneId.of("America/New_York")
        )

        assertEquals(listOf(utcDate), occurrences.map { it.displayDate })
    }
}
