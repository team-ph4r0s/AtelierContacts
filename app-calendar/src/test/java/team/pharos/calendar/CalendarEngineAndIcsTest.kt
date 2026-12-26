package team.pharos.calendar

import java.io.File
import java.nio.charset.StandardCharsets
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.IcsCodec
import team.pharos.calendar.core.ParsedRRule
import team.pharos.calendar.core.RRuleFreq
import team.pharos.calendar.core.RRuleWeekday
import team.pharos.calendar.core.expandEvent
import team.pharos.calendar.core.formatRRule
import team.pharos.calendar.core.humanSummary
import team.pharos.calendar.core.parseRRule

class CalendarEngineAndIcsTest {

    @Test
    fun dailyIntervalTwoCountFourExpandsExactDates() {
        val start = utcMillis(2026, 5, 1, 10, 0)
        val event = CalendarEvent(
            id = "daily-1",
            uid = "uid-daily-1",
            calendarId = "local:1",
            title = "Standup",
            startEpochMillis = start,
            endEpochMillis = start + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;INTERVAL=2;COUNT=4"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 5, 1),
            windowEndDate = LocalDate.of(2026, 5, 31),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 1),
                LocalDate.of(2026, 5, 3),
                LocalDate.of(2026, 5, 5),
                LocalDate.of(2026, 5, 7)
            ),
            occurrences.map { it.displayDate }
        )
    }

    @Test
    fun weeklyByDayMoWeFrExpandsMatchingWeekdays() {
        val start = utcMillis(2026, 6, 1, 9, 0) // 2026-06-01 is Monday
        val event = CalendarEvent(
            id = "weekly-1",
            uid = "uid-weekly-1",
            calendarId = "local:1",
            title = "Training",
            startEpochMillis = start,
            endEpochMillis = start + 60L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=WEEKLY;BYDAY=MO,WE,FR"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 6, 1),
            windowEndDate = LocalDate.of(2026, 6, 14),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 3),
                LocalDate.of(2026, 6, 5),
                LocalDate.of(2026, 6, 8),
                LocalDate.of(2026, 6, 10),
                LocalDate.of(2026, 6, 12)
            ),
            occurrences.map { it.displayDate }
        )
        assertTrue(
            occurrences.all {
                it.displayDate.dayOfWeek in setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)
            }
        )
    }

    @Test
    fun monthlyOrdinalSecondMondayAndLastFridayExpandCorrectly() {
        val secondMondayStart = utcMillis(2026, 6, 8, 11, 0) // 2nd Monday of June 2026
        val secondMondayEvent = CalendarEvent(
            id = "monthly-2mo",
            uid = "uid-monthly-2mo",
            calendarId = "local:1",
            title = "Architecture sync",
            startEpochMillis = secondMondayStart,
            endEpochMillis = secondMondayStart + 60L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=MONTHLY;BYDAY=2MO"
        )

        val secondMondays = expandEvent(
            event = secondMondayEvent,
            windowStartDate = LocalDate.of(2026, 6, 1),
            windowEndDate = LocalDate.of(2026, 8, 31),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 8),
                LocalDate.of(2026, 7, 13),
                LocalDate.of(2026, 8, 10)
            ),
            secondMondays.map { it.displayDate }
        )

        val lastFridayStart = utcMillis(2026, 6, 26, 16, 0) // Last Friday of June 2026
        val lastFridayEvent = CalendarEvent(
            id = "monthly-lastfr",
            uid = "uid-monthly-lastfr",
            calendarId = "local:1",
            title = "Monthly retro",
            startEpochMillis = lastFridayStart,
            endEpochMillis = lastFridayStart + 60L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=MONTHLY;BYDAY=-1FR"
        )

        val lastFridays = expandEvent(
            event = lastFridayEvent,
            windowStartDate = LocalDate.of(2026, 6, 1),
            windowEndDate = LocalDate.of(2026, 8, 31),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 26),
                LocalDate.of(2026, 7, 31),
                LocalDate.of(2026, 8, 28)
            ),
            lastFridays.map { it.displayDate }
        )
    }

    @Test
    fun yearlyLeapDayBirthdayMapsCleanlyInNonLeapYears() {
        val start = LocalDate.of(2024, 2, 29).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val end = LocalDate.of(2024, 3, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val birthday = CalendarEvent(
            id = "bday-leap",
            uid = "uid-bday-leap",
            calendarId = "birthday:1",
            title = "День рождения",
            startEpochMillis = start,
            endEpochMillis = end,
            timeZoneId = "UTC",
            isAllDay = true,
            rrule = "FREQ=YEARLY"
        )

        val occurrences = expandEvent(
            event = birthday,
            windowStartDate = LocalDate.of(2025, 1, 1),
            windowEndDate = LocalDate.of(2028, 12, 31),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2025, 2, 28),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2027, 2, 28),
                LocalDate.of(2028, 2, 29)
            ),
            occurrences.map { it.displayDate }
        )
    }

    @Test
    fun exdateExcludesOccurrenceAndRdateAddsExtraOccurrence() {
        val start = utcMillis(2026, 5, 10, 9, 0)
        val excluded = utcMillis(2026, 5, 11, 9, 0)
        val extra = utcMillis(2026, 5, 20, 9, 0)
        val event = CalendarEvent(
            id = "exr-1",
            uid = "uid-exr-1",
            calendarId = "local:1",
            title = "Check-in",
            startEpochMillis = start,
            endEpochMillis = start + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;COUNT=4",
            exdates = listOf(excluded),
            rdates = listOf(extra)
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 5, 1),
            windowEndDate = LocalDate.of(2026, 5, 31),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 10),
                LocalDate.of(2026, 5, 12),
                LocalDate.of(2026, 5, 13),
                LocalDate.of(2026, 5, 20)
            ),
            occurrences.map { it.displayDate }
        )
    }

    @Test
    fun dstSpringForwardPreservesWallClockTimeInEuropeBerlin() {
        val berlin = ZoneId.of("Europe/Berlin")
        // Europe/Berlin transitions from CET (+01:00) to CEST (+02:00) on 2026-03-29.
        val start = ZonedDateTime.of(2026, 3, 27, 14, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val event = CalendarEvent(
            id = "dst-1",
            uid = "uid-dst-1",
            calendarId = "local:1",
            title = "Afternoon briefing",
            startEpochMillis = start,
            endEpochMillis = start + 60L * 60_000L,
            timeZoneId = "Europe/Berlin",
            rrule = "FREQ=DAILY;COUNT=5"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 3, 27),
            windowEndDate = LocalDate.of(2026, 3, 31),
            displayZone = berlin
        )

        assertEquals(5, occurrences.size)
        occurrences.forEach { occ ->
            val startZdt = Instant.ofEpochMilli(occ.startEpochMillis).atZone(berlin)
            val endZdt = Instant.ofEpochMilli(occ.endEpochMillis).atZone(berlin)
            assertEquals(LocalTime.of(14, 0), startZdt.toLocalTime())
            assertEquals(LocalTime.of(15, 0), endZdt.toLocalTime())
        }
        val beforeOffset = Instant.ofEpochMilli(occurrences[1].startEpochMillis).atZone(berlin).offset
        val afterOffset = Instant.ofEpochMilli(occurrences[2].startEpochMillis).atZone(berlin).offset
        assertEquals(ZoneOffset.ofHours(1), beforeOffset)
        assertEquals(ZoneOffset.ofHours(2), afterOffset)
    }

    @Test
    fun multiDayEventSpansExactDaysWithContinuationFlags() {
        val allDayStart = LocalDate.of(2026, 4, 10).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayEnd = LocalDate.of(2026, 4, 13).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayEvent = CalendarEvent(
            id = "multi-all-day",
            uid = "uid-multi-all-day",
            calendarId = "local:1",
            title = "Конференция",
            startEpochMillis = allDayStart,
            endEpochMillis = allDayEnd,
            timeZoneId = "UTC",
            isAllDay = true
        )

        val allDayOccurrences = expandEvent(
            event = allDayEvent,
            windowStartDate = LocalDate.of(2026, 4, 1),
            windowEndDate = LocalDate.of(2026, 4, 30),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 4, 10),
                LocalDate.of(2026, 4, 11),
                LocalDate.of(2026, 4, 12)
            ),
            allDayOccurrences.map { it.displayDate }
        )
        assertTrue(allDayOccurrences.all { it.isMultiDay })
        assertEquals(listOf(false, true, true), allDayOccurrences.map { it.isContinuation })

        val timedEvent = CalendarEvent(
            id = "multi-timed",
            uid = "uid-multi-timed",
            calendarId = "local:1",
            title = "Перелёт",
            startEpochMillis = utcMillis(2026, 4, 15, 22, 0),
            endEpochMillis = utcMillis(2026, 4, 17, 8, 0),
            timeZoneId = "UTC"
        )

        val timedOccurrences = expandEvent(
            event = timedEvent,
            windowStartDate = LocalDate.of(2026, 4, 1),
            windowEndDate = LocalDate.of(2026, 4, 30),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 4, 15),
                LocalDate.of(2026, 4, 16),
                LocalDate.of(2026, 4, 17)
            ),
            timedOccurrences.map { it.displayDate }
        )
        assertTrue(timedOccurrences.all { it.isMultiDay })
        assertEquals(listOf(false, true, true), timedOccurrences.map { it.isContinuation })
    }

    @Test
    fun humanSummaryProducesNonBlankRuAndEnDescriptions() {
        val rules = listOf(
            "FREQ=DAILY;INTERVAL=2;COUNT=4",
            "FREQ=WEEKLY;BYDAY=MO,WE,FR",
            "FREQ=MONTHLY;BYDAY=2MO",
            "FREQ=YEARLY"
        )
        rules.forEach { rule ->
            val ru = humanSummary(rule, isRu = true)
            val en = humanSummary(rule, isRu = false)
            assertTrue("Expected non-blank RU summary for $rule", ru.isNotBlank())
            assertTrue("Expected non-blank EN summary for $rule", en.isNotBlank())
            assertTrue("Expected Cyrillic chars in RU summary '$ru'", ru.any { it in '\u0400'..'\u04FF' })
            assertTrue("Expected ASCII letters in EN summary '$en'", en.any { it in 'a'..'z' || it in 'A'..'Z' })
        }
        assertEquals("", humanSummary(null, isRu = true))
        assertEquals("", humanSummary("INVALID", isRu = false))
    }

    @Test
    fun parseAndFormatRRuleRoundTrip() {
        val raw = "RRULE:FREQ=MONTHLY;INTERVAL=2;COUNT=6;BYMONTH=1,4,7,10;BYMONTHDAY=15;BYDAY=2MO;WKST=SU"
        val parsed = parseRRule(raw)
        assertNotNull(parsed)
        val expected = ParsedRRule(
            freq = RRuleFreq.MONTHLY,
            interval = 2,
            count = 6,
            byDay = listOf(RRuleWeekday(ordinal = 2, dayOfWeek = DayOfWeek.MONDAY)),
            byMonthDay = listOf(15),
            byMonth = listOf(1, 4, 7, 10),
            wkst = DayOfWeek.SUNDAY
        )
        assertEquals(expected, parsed)

        val formatted = formatRRule(parsed!!)
        assertEquals(parsed, parseRRule(formatted))
        assertTrue(formatted.contains("FREQ=MONTHLY"))
        assertTrue(formatted.contains("INTERVAL=2"))
        assertTrue(formatted.contains("COUNT=6"))
        assertTrue(formatted.contains("BYDAY=2MO"))
        assertTrue(formatted.contains("WKST=SU"))

        val withUntil = parseRRule("FREQ=WEEKLY;UNTIL=20261231T235959Z;BYDAY=MO,FR")
        assertNotNull(withUntil)
        assertEquals(withUntil, parseRRule(formatRRule(withUntil!!)))
    }

    @Test
    fun icsCodecRoundTripsFullCyrillicVEventAndVTodo() {
        val moscow = ZoneId.of("Europe/Moscow")
        val eventStart = ZonedDateTime.of(2026, 9, 10, 14, 30, 0, 0, moscow).toInstant().toEpochMilli()
        val eventEnd = ZonedDateTime.of(2026, 9, 10, 15, 45, 0, 0, moscow).toInstant().toEpochMilli()
        val taskStart = utcMillis(2026, 9, 12, 9, 0)
        val taskDue = utcMillis(2026, 9, 12, 18, 0)

        val originalEvent = CalendarEvent(
            id = "ev-ru-1",
            uid = "ev-ru-1",
            calendarId = "local:1",
            title = "Совещание команды разработки",
            description = "Повестка дня:\n1. План релиза; сроки, риски\n2. Проверка локализации",
            location = "Москва, переговорная «Север», офис 402",
            startEpochMillis = eventStart,
            endEpochMillis = eventEnd,
            timeZoneId = "Europe/Moscow",
            rrule = "FREQ=WEEKLY;BYDAY=TH;COUNT=8",
            reminderMinutes = 15,
            attendees = listOf("olga@example.com", "ivan@example.org")
        )
        val originalTask = CalendarEvent(
            id = "todo-ru-1",
            uid = "todo-ru-1",
            calendarId = "local:1",
            title = "Подготовить отчёт по тестированию",
            description = "Включить метрики;\nприложить лог проверок, графики",
            location = "Домашний офис",
            startEpochMillis = taskStart,
            endEpochMillis = taskDue,
            timeZoneId = "UTC",
            rrule = "FREQ=MONTHLY;BYMONTHDAY=12",
            reminderMinutes = 60,
            isTask = true,
            isCompleted = true,
            attendees = listOf("dmitry@example.com")
        )

        val bytes = IcsCodec.serialize(listOf(originalEvent, originalTask))
        val text = String(bytes, StandardCharsets.UTF_8)
        assertTrue(text.contains("BEGIN:VEVENT"))
        assertTrue(text.contains("BEGIN:VTODO"))
        assertTrue(text.contains("BEGIN:VALARM"))
        assertTrue(text.contains("ATTENDEE:mailto:olga@example.com"))

        val parsed = IcsCodec.parse(bytes, defaultCalendarId = "local:1", defaultZone = ZoneOffset.UTC)
        assertEquals(2, parsed.size)

        val parsedEvent = parsed[0]
        assertFalse(parsedEvent.isTask)
        assertEquals(originalEvent.uid, parsedEvent.uid)
        assertEquals(originalEvent.title, parsedEvent.title)
        assertEquals(originalEvent.description, parsedEvent.description)
        assertEquals(originalEvent.location, parsedEvent.location)
        assertEquals(originalEvent.startEpochMillis, parsedEvent.startEpochMillis)
        assertEquals(originalEvent.endEpochMillis, parsedEvent.endEpochMillis)
        assertEquals("Europe/Moscow", parsedEvent.timeZoneId)
        assertEquals(originalEvent.rrule, parsedEvent.rrule)
        assertEquals(15, parsedEvent.reminderMinutes)
        assertEquals(originalEvent.attendees, parsedEvent.attendees)

        val parsedTask = parsed[1]
        assertTrue(parsedTask.isTask)
        assertTrue(parsedTask.isCompleted)
        assertEquals(originalTask.uid, parsedTask.uid)
        assertEquals(originalTask.title, parsedTask.title)
        assertEquals(originalTask.description, parsedTask.description)
        assertEquals(originalTask.location, parsedTask.location)
        assertEquals(originalTask.startEpochMillis, parsedTask.startEpochMillis)
        assertEquals(originalTask.endEpochMillis, parsedTask.endEpochMillis)
        assertEquals("UTC", parsedTask.timeZoneId)
        assertEquals(originalTask.rrule, parsedTask.rrule)
        assertEquals(60, parsedTask.reminderMinutes)
        assertEquals(originalTask.attendees, parsedTask.attendees)
    }

    @Test
    fun icsCodecAllDayValueDateRoundTrip() {
        val start = LocalDate.of(2026, 7, 4).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val end = LocalDate.of(2026, 7, 6).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val original = CalendarEvent(
            id = "allday-1",
            uid = "allday-1",
            calendarId = "local:1",
            title = "Выездные выходные",
            startEpochMillis = start,
            endEpochMillis = end,
            timeZoneId = "UTC",
            isAllDay = true
        )

        val bytes = IcsCodec.serialize(listOf(original))
        val text = String(bytes, StandardCharsets.UTF_8)
        assertTrue(text.contains("DTSTART;VALUE=DATE:20260704"))
        assertTrue(text.contains("DTEND;VALUE=DATE:20260706"))

        val parsed = IcsCodec.parse(bytes, defaultZone = ZoneOffset.UTC).single()
        assertTrue(parsed.isAllDay)
        assertEquals(
            LocalDate.of(2026, 7, 4),
            Instant.ofEpochMilli(parsed.startEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
        )
        assertEquals(
            LocalDate.of(2026, 7, 6),
            Instant.ofEpochMilli(parsed.endEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
        )
    }

    @Test
    fun icsCodecHandlesMoscowTzidAndUtcTimestamps() {
        val moscow = ZoneId.of("Europe/Moscow")
        val mskStart = ZonedDateTime.of(2026, 8, 15, 18, 30, 0, 0, moscow).toInstant().toEpochMilli()
        val mskEnd = ZonedDateTime.of(2026, 8, 15, 19, 30, 0, 0, moscow).toInstant().toEpochMilli()
        val utcStart = utcMillis(2026, 8, 15, 15, 30)
        val utcEnd = utcMillis(2026, 8, 15, 16, 30)

        val mskEvent = CalendarEvent(
            id = "tz-msk",
            uid = "tz-msk",
            calendarId = "local:1",
            title = "Встреча в Москве",
            startEpochMillis = mskStart,
            endEpochMillis = mskEnd,
            timeZoneId = "Europe/Moscow"
        )
        val utcEvent = CalendarEvent(
            id = "tz-utc",
            uid = "tz-utc",
            calendarId = "local:1",
            title = "Global sync",
            startEpochMillis = utcStart,
            endEpochMillis = utcEnd,
            timeZoneId = "UTC"
        )

        val bytes = IcsCodec.serialize(listOf(mskEvent, utcEvent))
        val text = String(bytes, StandardCharsets.UTF_8)
        assertTrue(text.contains("DTSTART;TZID=Europe/Moscow:20260815T183000"))
        assertTrue(text.contains("DTSTART:20260815T153000Z"))

        val parsed = IcsCodec.parse(bytes, defaultZone = ZoneOffset.UTC)
        assertEquals(2, parsed.size)
        assertEquals("Europe/Moscow", parsed[0].timeZoneId)
        assertEquals(mskStart, parsed[0].startEpochMillis)
        assertEquals(mskEnd, parsed[0].endEpochMillis)
        assertEquals("UTC", parsed[1].timeZoneId)
        assertEquals(utcStart, parsed[1].startEpochMillis)
        assertEquals(utcEnd, parsed[1].endEpochMillis)
        assertEquals(parsed[0].startEpochMillis, parsed[1].startEpochMillis)
    }

    @Test
    fun icsCodecUnfoldsSpaceAndTabAndFoldsUtf8SafelyAt75Bytes() {
        val raw = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Pharos Team//Test//EN\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:fold-1\r\n")
            append("DTSTART:20261001T080000Z\r\n")
            append("DTEND:20261001T090000Z\r\n")
            append("SUMMARY:Очень длинное\r\n")
            append(" название\n")
            append("\tсобытия\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }
        val unfolded = IcsCodec.parse(raw.toByteArray(StandardCharsets.UTF_8), defaultZone = ZoneOffset.UTC).single()
        assertEquals("Очень длинноеназваниесобытия", unfolded.title)

        val longDescription = "Подробное описание встречи с кириллическими символами и длинным текстом ".repeat(5).trim()
        val event = CalendarEvent(
            id = "utf8-fold",
            uid = "utf8-fold",
            calendarId = "local:1",
            title = "Тест свёртки",
            description = longDescription,
            startEpochMillis = utcMillis(2026, 10, 2, 12, 0),
            endEpochMillis = utcMillis(2026, 10, 2, 13, 0),
            timeZoneId = "UTC"
        )

        val bytes = IcsCodec.serialize(listOf(event))
        val encoded = String(bytes, StandardCharsets.UTF_8)
        assertTrue(encoded.contains("\r\n "))
        encoded.split("\r\n").forEach { physicalLine ->
            val byteSize = physicalLine.toByteArray(StandardCharsets.UTF_8).size
            assertTrue("Line exceeds 75 UTF-8 bytes ($byteSize): $physicalLine", byteSize <= 75)
            assertFalse("Split UTF-8 replacement character detected", physicalLine.contains('\uFFFD'))
        }

        val roundTripped = IcsCodec.parse(bytes, defaultZone = ZoneOffset.UTC).single()
        assertEquals(longDescription, roundTripped.description)
        assertNull(roundTripped.reminderMinutes)
    }

    @Test
    fun icsCodecRejectsOversizedPayload() {
        val oversized = ByteArray(IcsCodec.MAX_ICS_BYTES + 1) { 'A'.code.toByte() }
        try {
            IcsCodec.parse(oversized)
            fail("Expected IllegalArgumentException for oversized ICS payload")
        } catch (expected: IllegalArgumentException) {
            assertNotNull(expected.message)
        }
    }

    @Test
    fun dstFallBackPreservesWallClockTimeInEuropeBerlin() {
        val berlin = ZoneId.of("Europe/Berlin")
        // Europe/Berlin transitions from CEST (+02:00) to CET (+01:00) on 2026-10-25.
        val start = ZonedDateTime.of(2026, 10, 23, 9, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val event = CalendarEvent(
            id = "dst-berlin-fallback",
            uid = "uid-dst-berlin-fallback",
            calendarId = "local:1",
            title = "Morning standup",
            startEpochMillis = start,
            endEpochMillis = start + 60L * 60_000L,
            timeZoneId = "Europe/Berlin",
            rrule = "FREQ=DAILY;COUNT=5"
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 10, 23),
            windowEndDate = LocalDate.of(2026, 10, 27),
            displayZone = berlin
        )

        assertEquals(5, occurrences.size)
        occurrences.forEach { occ ->
            val startZdt = Instant.ofEpochMilli(occ.startEpochMillis).atZone(berlin)
            val endZdt = Instant.ofEpochMilli(occ.endEpochMillis).atZone(berlin)
            assertEquals(LocalTime.of(9, 0), startZdt.toLocalTime())
            assertEquals(LocalTime.of(10, 0), endZdt.toLocalTime())
        }
        assertEquals(
            ZoneOffset.ofHours(2),
            Instant.ofEpochMilli(occurrences[1].startEpochMillis).atZone(berlin).offset
        )
        assertEquals(
            ZoneOffset.ofHours(1),
            Instant.ofEpochMilli(occurrences[2].startEpochMillis).atZone(berlin).offset
        )
    }

    @Test
    fun dstTransitionsPreserveWallClockTimeInAmericaNewYork() {
        val newYork = ZoneId.of("America/New_York")

        // Spring-forward: EST (-05:00) -> EDT (-04:00) on 2026-03-08.
        val springStart = ZonedDateTime.of(2026, 3, 6, 9, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val springEvent = CalendarEvent(
            id = "dst-ny-spring",
            uid = "uid-dst-ny-spring",
            calendarId = "local:1",
            title = "NY spring standup",
            startEpochMillis = springStart,
            endEpochMillis = springStart + 60L * 60_000L,
            timeZoneId = "America/New_York",
            rrule = "FREQ=DAILY;COUNT=5"
        )
        val springOccurrences = expandEvent(
            event = springEvent,
            windowStartDate = LocalDate.of(2026, 3, 6),
            windowEndDate = LocalDate.of(2026, 3, 10),
            displayZone = newYork
        )
        assertEquals(5, springOccurrences.size)
        springOccurrences.forEach { occ ->
            val startZdt = Instant.ofEpochMilli(occ.startEpochMillis).atZone(newYork)
            val endZdt = Instant.ofEpochMilli(occ.endEpochMillis).atZone(newYork)
            assertEquals(LocalTime.of(9, 0), startZdt.toLocalTime())
            assertEquals(LocalTime.of(10, 0), endZdt.toLocalTime())
        }
        assertEquals(
            ZoneOffset.ofHours(-5),
            Instant.ofEpochMilli(springOccurrences[1].startEpochMillis).atZone(newYork).offset
        )
        assertEquals(
            ZoneOffset.ofHours(-4),
            Instant.ofEpochMilli(springOccurrences[2].startEpochMillis).atZone(newYork).offset
        )

        // Fall-back: EDT (-04:00) -> EST (-05:00) on 2026-11-01.
        val fallStart = ZonedDateTime.of(2026, 10, 30, 9, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val fallEvent = CalendarEvent(
            id = "dst-ny-fall",
            uid = "uid-dst-ny-fall",
            calendarId = "local:1",
            title = "NY fall standup",
            startEpochMillis = fallStart,
            endEpochMillis = fallStart + 60L * 60_000L,
            timeZoneId = "America/New_York",
            rrule = "FREQ=DAILY;COUNT=5"
        )
        val fallOccurrences = expandEvent(
            event = fallEvent,
            windowStartDate = LocalDate.of(2026, 10, 30),
            windowEndDate = LocalDate.of(2026, 11, 3),
            displayZone = newYork
        )
        assertEquals(5, fallOccurrences.size)
        fallOccurrences.forEach { occ ->
            val startZdt = Instant.ofEpochMilli(occ.startEpochMillis).atZone(newYork)
            val endZdt = Instant.ofEpochMilli(occ.endEpochMillis).atZone(newYork)
            assertEquals(LocalTime.of(9, 0), startZdt.toLocalTime())
            assertEquals(LocalTime.of(10, 0), endZdt.toLocalTime())
        }
        assertEquals(
            ZoneOffset.ofHours(-4),
            Instant.ofEpochMilli(fallOccurrences[1].startEpochMillis).atZone(newYork).offset
        )
        assertEquals(
            ZoneOffset.ofHours(-5),
            Instant.ofEpochMilli(fallOccurrences[2].startEpochMillis).atZone(newYork).offset
        )
    }

    @Test
    fun untilUtcInclusiveBoundaryIncludesExactInstantAndExcludesLater() {
        val start = utcMillis(2026, 5, 8, 9, 0)
        val inclusiveEvent = CalendarEvent(
            id = "until-utc-inc",
            uid = "uid-until-utc-inc",
            calendarId = "local:1",
            title = "UTC inclusive",
            startEpochMillis = start,
            endEpochMillis = start + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;UNTIL=20260510T090000Z"
        )
        val inclusiveDates = expandEvent(
            event = inclusiveEvent,
            windowStartDate = LocalDate.of(2026, 5, 1),
            windowEndDate = LocalDate.of(2026, 5, 31),
            displayZone = ZoneOffset.UTC
        ).map { it.displayDate }
        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 8),
                LocalDate.of(2026, 5, 9),
                LocalDate.of(2026, 5, 10)
            ),
            inclusiveDates
        )

        val oneSecondBeforeEvent = inclusiveEvent.copy(
            id = "until-utc-before",
            uid = "uid-until-utc-before",
            rrule = "FREQ=DAILY;UNTIL=20260510T085959Z"
        )
        val excludedDates = expandEvent(
            event = oneSecondBeforeEvent,
            windowStartDate = LocalDate.of(2026, 5, 1),
            windowEndDate = LocalDate.of(2026, 5, 31),
            displayZone = ZoneOffset.UTC
        ).map { it.displayDate }
        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 8),
                LocalDate.of(2026, 5, 9)
            ),
            excludedDates
        )
    }

    @Test
    fun untilFloatingAndAllDayDateOnlyAreInclusive() {
        val allDayStart = LocalDate.of(2026, 5, 8).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayEvent = CalendarEvent(
            id = "until-allday",
            uid = "uid-until-allday",
            calendarId = "local:1",
            title = "All-day sprint",
            startEpochMillis = allDayStart,
            endEpochMillis = LocalDate.of(2026, 5, 9).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            timeZoneId = "UTC",
            isAllDay = true,
            rrule = "FREQ=DAILY;UNTIL=20260510"
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 8),
                LocalDate.of(2026, 5, 9),
                LocalDate.of(2026, 5, 10)
            ),
            expandEvent(
                event = allDayEvent,
                windowStartDate = LocalDate.of(2026, 5, 1),
                windowEndDate = LocalDate.of(2026, 5, 31),
                displayZone = ZoneOffset.UTC
            ).map { it.displayDate }
        )

        val floatingStart = utcMillis(2026, 5, 8, 9, 0)
        val floatingEvent = CalendarEvent(
            id = "until-floating",
            uid = "uid-until-floating",
            calendarId = "local:1",
            title = "Floating check-in",
            startEpochMillis = floatingStart,
            endEpochMillis = floatingStart + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;UNTIL=20260510T090000"
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 8),
                LocalDate.of(2026, 5, 9),
                LocalDate.of(2026, 5, 10)
            ),
            expandEvent(
                event = floatingEvent,
                windowStartDate = LocalDate.of(2026, 5, 1),
                windowEndDate = LocalDate.of(2026, 5, 31),
                displayZone = ZoneOffset.UTC
            ).map { it.displayDate }
        )
    }

    @Test
    fun exdateSkipsExactInstantsAndAllDayDates() {
        val berlin = ZoneId.of("Europe/Berlin")
        val timedStart = ZonedDateTime.of(2026, 6, 1, 9, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val exactEx1 = ZonedDateTime.of(2026, 6, 2, 9, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val nonMatchingTime = ZonedDateTime.of(2026, 6, 3, 10, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val exactEx2 = ZonedDateTime.of(2026, 6, 4, 9, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val timedEvent = CalendarEvent(
            id = "exdate-exact",
            uid = "uid-exdate-exact",
            calendarId = "local:1",
            title = "Berlin daily",
            startEpochMillis = timedStart,
            endEpochMillis = timedStart + 30L * 60_000L,
            timeZoneId = "Europe/Berlin",
            rrule = "FREQ=DAILY;UNTIL=20260605T090000Z",
            exdates = listOf(exactEx1, nonMatchingTime, exactEx2)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 3),
                LocalDate.of(2026, 6, 5)
            ),
            expandEvent(
                event = timedEvent,
                windowStartDate = LocalDate.of(2026, 6, 1),
                windowEndDate = LocalDate.of(2026, 6, 10),
                displayZone = berlin
            ).map { it.displayDate }
        )

        val allDayStart = LocalDate.of(2026, 6, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayExMidnight = LocalDate.of(2026, 6, 2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayExMidday = utcMillis(2026, 6, 4, 12, 0)
        val allDayEvent = CalendarEvent(
            id = "exdate-allday",
            uid = "uid-exdate-allday",
            calendarId = "local:1",
            title = "All-day daily",
            startEpochMillis = allDayStart,
            endEpochMillis = LocalDate.of(2026, 6, 2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            timeZoneId = "UTC",
            isAllDay = true,
            rrule = "FREQ=DAILY;UNTIL=20260605",
            exdates = listOf(allDayExMidnight, allDayExMidday)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 3),
                LocalDate.of(2026, 6, 5)
            ),
            expandEvent(
                event = allDayEvent,
                windowStartDate = LocalDate.of(2026, 6, 1),
                windowEndDate = LocalDate.of(2026, 6, 10),
                displayZone = ZoneOffset.UTC
            ).map { it.displayDate }
        )
    }

    @Test
    fun bySetPosLastWeekdayOfMonthExpandsCorrectly() {
        val raw = "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1"
        val parsed = parseRRule(raw)
        assertNotNull("Expected BYSETPOS rule to parse: $raw", parsed)
        val formatted = formatRRule(parsed!!)
        assertTrue("Expected formatted RRULE to retain BYSETPOS=-1, got: $formatted", formatted.contains("BYSETPOS=-1"))
        assertEquals(parsed, parseRRule(formatted))

        val start = utcMillis(2026, 1, 30, 10, 0) // Last weekday of Jan 2026 (Fri)
        val event = CalendarEvent(
            id = "bysetpos-last-wd",
            uid = "uid-bysetpos-last-wd",
            calendarId = "local:1",
            title = "Month-end close",
            startEpochMillis = start,
            endEpochMillis = start + 60L * 60_000L,
            timeZoneId = "UTC",
            rrule = raw
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 1, 1),
            windowEndDate = LocalDate.of(2026, 6, 30),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 30),
                LocalDate.of(2026, 2, 27),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 4, 30),
                LocalDate.of(2026, 5, 29),
                LocalDate.of(2026, 6, 30)
            ),
            occurrences.map { it.displayDate }
        )
    }

    @Test
    fun countFollowsRfc5545AndSubtractsExdatesAfterCounting() {
        val start = utcMillis(2026, 5, 10, 9, 0)
        val excluded1 = utcMillis(2026, 5, 11, 9, 0)
        val excluded2 = utcMillis(2026, 5, 13, 9, 0)
        val event = CalendarEvent(
            id = "count-rfc5545",
            uid = "uid-count-rfc5545",
            calendarId = "local:1",
            title = "RFC 5545 standup",
            startEpochMillis = start,
            endEpochMillis = start + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;COUNT=4",
            exdates = listOf(excluded1, excluded2)
        )

        val occurrences = expandEvent(
            event = event,
            windowStartDate = LocalDate.of(2026, 5, 1),
            windowEndDate = LocalDate.of(2026, 5, 31),
            displayZone = ZoneOffset.UTC
        )

        assertEquals(
            listOf(
                LocalDate.of(2026, 5, 10),
                LocalDate.of(2026, 5, 12)
            ),
            occurrences.map { it.displayDate }
        )
    }

    @Test
    fun icsCodecAllDayValueDateStaysOnUtcDateWithoutDayShift() {
        val raw = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Pharos Team//Test//EN\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:allday-noshift\r\n")
            append("DTSTART;VALUE=DATE:20260704\r\n")
            append("DTEND;VALUE=DATE:20260705\r\n")
            append("SUMMARY:Holiday\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }.toByteArray(StandardCharsets.UTF_8)

        listOf(
            ZoneId.of("Europe/Moscow"),
            ZoneId.of("America/New_York"),
            ZoneId.of("Asia/Tokyo"),
            ZoneOffset.UTC
        ).forEach { zone ->
            val parsed = IcsCodec.parse(raw, defaultZone = zone).single()
            assertTrue("Expected all-day for zone $zone", parsed.isAllDay)
            assertEquals("Expected UTC zone for all-day VALUE=DATE when defaultZone=$zone", "UTC", parsed.timeZoneId)
            assertEquals(
                LocalDate.of(2026, 7, 4),
                Instant.ofEpochMilli(parsed.startEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
            )
            assertEquals(
                LocalDate.of(2026, 7, 5),
                Instant.ofEpochMilli(parsed.endEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
            )
            val reserialized = String(IcsCodec.serialize(listOf(parsed)), StandardCharsets.UTF_8)
            assertTrue(reserialized.contains("DTSTART;VALUE=DATE:20260704"))
            assertTrue(reserialized.contains("DTEND;VALUE=DATE:20260705"))
        }
    }

    @Test
    fun icsCodecMapsWindowsTzidsToIanaZones() {
        val raw = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Pharos Team//Test//EN\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:win-ru\r\n")
            append("DTSTART;TZID=Russian Standard Time:20260815T183000\r\n")
            append("DTEND;TZID=Russian Standard Time:20260815T193000\r\n")
            append("SUMMARY:Moscow call\r\n")
            append("END:VEVENT\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:win-est\r\n")
            append("DTSTART;TZID=Eastern Standard Time:20260815T090000\r\n")
            append("DTEND;TZID=Eastern Standard Time:20260815T100000\r\n")
            append("SUMMARY:New York call\r\n")
            append("END:VEVENT\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:win-pst\r\n")
            append("DTSTART;TZID=Pacific Standard Time:20260115T080000\r\n")
            append("DTEND;TZID=Pacific Standard Time:20260115T090000\r\n")
            append("SUMMARY:LA call\r\n")
            append("END:VEVENT\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:win-cet\r\n")
            append("DTSTART;TZID=Central European Standard Time:20260329T140000\r\n")
            append("DTEND;TZID=Central European Standard Time:20260329T150000\r\n")
            append("SUMMARY:CET call\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }.toByteArray(StandardCharsets.UTF_8)

        val parsed = IcsCodec.parse(raw, defaultZone = ZoneOffset.UTC).associateBy { it.uid }
        assertEquals(4, parsed.size)

        val moscow = ZoneId.of("Europe/Moscow")
        val ruEvent = parsed.getValue("win-ru")
        assertEquals("Europe/Moscow", ruEvent.timeZoneId)
        assertEquals(
            ZonedDateTime.of(2026, 8, 15, 18, 30, 0, 0, moscow).toInstant().toEpochMilli(),
            ruEvent.startEpochMillis
        )
        assertEquals(
            ZonedDateTime.of(2026, 8, 15, 19, 30, 0, 0, moscow).toInstant().toEpochMilli(),
            ruEvent.endEpochMillis
        )

        val newYork = ZoneId.of("America/New_York")
        val estEvent = parsed.getValue("win-est")
        assertEquals("America/New_York", estEvent.timeZoneId)
        assertEquals(
            ZonedDateTime.of(2026, 8, 15, 9, 0, 0, 0, newYork).toInstant().toEpochMilli(),
            estEvent.startEpochMillis
        )
        assertEquals(
            ZonedDateTime.of(2026, 8, 15, 10, 0, 0, 0, newYork).toInstant().toEpochMilli(),
            estEvent.endEpochMillis
        )

        val losAngeles = ZoneId.of("America/Los_Angeles")
        val pstEvent = parsed.getValue("win-pst")
        assertEquals("America/Los_Angeles", pstEvent.timeZoneId)
        assertEquals(
            ZonedDateTime.of(2026, 1, 15, 8, 0, 0, 0, losAngeles).toInstant().toEpochMilli(),
            pstEvent.startEpochMillis
        )

        val berlin = ZoneId.of("Europe/Berlin")
        val cetEvent = parsed.getValue("win-cet")
        assertTrue("Expected non-UTC zone for Central European Standard Time", cetEvent.timeZoneId != "UTC")
        assertEquals(
            ZonedDateTime.of(2026, 3, 29, 14, 0, 0, 0, berlin).toInstant().toEpochMilli(),
            cetEvent.startEpochMillis
        )
    }

    @Test
    fun icsCodecSkipsStatusCancelledVEvent() {
        val raw = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Pharos Team//Test//EN\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:active-ev\r\n")
            append("DTSTART:20260901T100000Z\r\n")
            append("DTEND:20260901T110000Z\r\n")
            append("SUMMARY:Active meeting\r\n")
            append("STATUS:CONFIRMED\r\n")
            append("END:VEVENT\r\n")
            append("BEGIN:VEVENT\r\n")
            append("UID:cancelled-ev\r\n")
            append("DTSTART:20260902T100000Z\r\n")
            append("DTEND:20260902T110000Z\r\n")
            append("SUMMARY:Cancelled meeting\r\n")
            append("STATUS:CANCELLED\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }.toByteArray(StandardCharsets.UTF_8)

        val parsed = IcsCodec.parse(raw, defaultZone = ZoneOffset.UTC)
        assertTrue("Active VEVENT must be imported", parsed.any { it.uid == "active-ev" })
        assertFalse("STATUS:CANCELLED VEVENT must not be imported", parsed.any { it.uid == "cancelled-ev" })
        assertEquals(1, parsed.size)
    }

    @Test
    fun icsCodecGeneratesDeterministicUidWhenUidOmitted() {
        val rawFirst = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Pharos Team//Test//EN\r\n")
            append("BEGIN:VEVENT\r\n")
            append("DTSTART:20261010T120000Z\r\n")
            append("DTEND:20261010T130000Z\r\n")
            append("SUMMARY:No UID event\r\n")
            append("LOCATION:Room 101\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }.toByteArray(StandardCharsets.UTF_8)

        val rawDifferent = buildString {
            append("BEGIN:VCALENDAR\r\n")
            append("VERSION:2.0\r\n")
            append("PRODID:-//Pharos Team//Test//EN\r\n")
            append("BEGIN:VEVENT\r\n")
            append("DTSTART:20261011T120000Z\r\n")
            append("DTEND:20261011T130000Z\r\n")
            append("SUMMARY:Different no UID event\r\n")
            append("LOCATION:Room 101\r\n")
            append("END:VEVENT\r\n")
            append("END:VCALENDAR\r\n")
        }.toByteArray(StandardCharsets.UTF_8)

        val firstImport = IcsCodec.parse(rawFirst, defaultZone = ZoneOffset.UTC).single()
        val secondImport = IcsCodec.parse(rawFirst, defaultZone = ZoneOffset.UTC).single()
        val differentImport = IcsCodec.parse(rawDifferent, defaultZone = ZoneOffset.UTC).single()

        assertTrue(firstImport.uid.isNotBlank())
        assertEquals(
            "Re-importing identical VEVENT without UID must produce the same deterministic UID",
            firstImport.uid,
            secondImport.uid
        )
        assertFalse(
            "Distinct VEVENTs without UID must produce distinct UIDs",
            firstImport.uid == differentImport.uid
        )
    }

    @Test
    fun manifestCompliesWithFossAndZeroNetworkRules() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app-calendar/src/main/AndroidManifest.xml")
        )
        val manifest = candidates.firstOrNull(File::exists)?.readText() ?: error("manifest not found")

        assertFalse(manifest.contains("android.permission.INTERNET"))
        assertFalse(manifest.contains("android.permission.USE_EXACT_ALARM"))
        assertTrue(manifest.contains("CalendarReminderReceiver"))
        assertTrue(manifest.contains("CalendarBootReceiver"))
        assertTrue(manifest.contains("FileProvider"))
    }

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
}
