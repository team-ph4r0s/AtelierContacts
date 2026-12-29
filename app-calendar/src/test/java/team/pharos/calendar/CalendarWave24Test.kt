package team.pharos.calendar

import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.FreeTimeSlot
import team.pharos.calendar.core.RRULE_MAX_BY_DAY_ENTRIES
import team.pharos.calendar.core.RRULE_MAX_BY_MONTH_DAY_ENTRIES
import team.pharos.calendar.core.RRULE_MAX_BY_MONTH_ENTRIES
import team.pharos.calendar.core.RRULE_MAX_BY_SET_POS_ENTRIES
import team.pharos.calendar.core.RRULE_MAX_COUNT
import team.pharos.calendar.core.RRULE_MAX_INTERVAL
import team.pharos.calendar.core.RRULE_MAX_LENGTH
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.calendar.core.expandEvent
import team.pharos.calendar.core.isImpossibleRRule
import team.pharos.calendar.core.parseRRule
import team.pharos.calendar.core.resolveOccurrenceStartMillis
import team.pharos.calendar.ui.CALENDAR_DEFAULT_REMINDER_OPTIONS
import team.pharos.calendar.ui.FREE_SLOT_CONTENT_TYPE_DAY_GROUP
import team.pharos.calendar.ui.FREE_SLOT_CONTENT_TYPE_EMPTY
import team.pharos.calendar.ui.FREE_SLOT_CONTENT_TYPE_FILTERS
import team.pharos.calendar.ui.FREE_SLOT_CONTENT_TYPE_RESULTS_HEADER
import team.pharos.calendar.ui.FreeSlotDayRelation
import team.pharos.calendar.ui.FreeSlotDurationParts
import team.pharos.calendar.ui.HELP_TECHNICAL_DETAILS_SECTION_ID
import team.pharos.calendar.ui.YEAR_HEATMAP_LEVEL_EMPTY
import team.pharos.calendar.ui.YEAR_HEATMAP_LEVEL_HIGH
import team.pharos.calendar.ui.YEAR_HEATMAP_LEVEL_LOW
import team.pharos.calendar.ui.YEAR_HEATMAP_LEVEL_MEDIUM
import team.pharos.calendar.ui.YEAR_HEATMAP_MAX_YEAR
import team.pharos.calendar.ui.YEAR_HEATMAP_MIN_YEAR
import team.pharos.calendar.ui.YearMonthHeatmapData
import team.pharos.calendar.ui.buildEnglishCalendarGuideSections
import team.pharos.calendar.ui.buildRussianCalendarGuideSections
import team.pharos.calendar.ui.buildYearHeatmapData
import team.pharos.calendar.ui.calendarSettingsIsRussianLocale
import team.pharos.calendar.ui.calendarSettingsNormalizeReminderMinutes
import team.pharos.calendar.ui.calendarSettingsShortEditionLabel
import team.pharos.calendar.ui.calendarSettingsSupportHost
import team.pharos.calendar.ui.freeSlotCanExpandRange
import team.pharos.calendar.ui.freeSlotClampDurationMinutes
import team.pharos.calendar.ui.freeSlotClampRangeDays
import team.pharos.calendar.ui.freeSlotDayRelation
import team.pharos.calendar.ui.freeSlotDurationParts
import team.pharos.calendar.ui.freeSlotFormatHeaderDate
import team.pharos.calendar.ui.freeSlotFormatTime
import team.pharos.calendar.ui.freeSlotGroupByDate
import team.pharos.calendar.ui.freeSlotMaxRangeDays
import team.pharos.calendar.ui.yearHeatmapClampYear
import team.pharos.calendar.ui.yearHeatmapColumnCount
import team.pharos.calendar.ui.yearHeatmapFormatMonthLabel
import team.pharos.calendar.ui.yearHeatmapGridHeightDp
import team.pharos.calendar.ui.yearHeatmapIntensityLevel
import team.pharos.calendar.ui.yearHeatmapLeadingEmptyCells

class CalendarWave24Test {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val newYork = ZoneId.of("America/New_York")

    // -------------------------------------------------------------------------
    // 1. TimeGridLayoutEngine
    // -------------------------------------------------------------------------

    @Test
    fun timeGridLayout_normalOverlapsLaneReuseAndDisjointClusters() {
        val date = LocalDate.of(2026, 6, 10)
        // Cluster 1: a [09:00-11:00], b [09:30-10:00], c [10:00-11:00] -> b and c reuse column 1
        // Cluster 2 (disjoint): d [13:00-14:00] -> column 0 of 1
        val a = timedOcc("a", date, 9, 0, 11, 0, ZoneOffset.UTC)
        val b = timedOcc("b", date, 9, 30, 10, 0, ZoneOffset.UTC)
        val c = timedOcc("c", date, 10, 0, 11, 0, ZoneOffset.UTC)
        val d = timedOcc("d", date, 13, 0, 14, 0, ZoneOffset.UTC)

        val blocks = TimeGridLayoutEngine.layoutDay(date, listOf(d, c, b, a), ZoneOffset.UTC)
        assertEquals(4, blocks.size)

        val byId = blocks.associateBy { it.occurrence.event.id }
        assertEquals(0, byId.getValue("a").column)
        assertEquals(2, byId.getValue("a").totalColumns)
        assertEquals(1, byId.getValue("b").column)
        assertEquals(2, byId.getValue("b").totalColumns)
        assertEquals(1, byId.getValue("c").column)
        assertEquals(2, byId.getValue("c").totalColumns)
        assertEquals(0, byId.getValue("d").column)
        assertEquals(1, byId.getValue("d").totalColumns)
    }

    @Test
    fun timeGridLayout_largeConcurrentClusterSafeAndNoColumnCollisions() {
        val date = LocalDate.of(2026, 6, 10)
        // 100 simultaneous events at 10:00-11:00
        val simultaneous = (0 until 100).map { idx ->
            timedOcc("sim-$idx", date, 10, 0, 11, 0, ZoneOffset.UTC)
        }
        val simBlocks = TimeGridLayoutEngine.layoutDay(date, simultaneous, ZoneOffset.UTC)
        assertEquals(100, simBlocks.size)
        assertTrue(simBlocks.all { it.totalColumns == 100 })
        assertEquals((0 until 100).toSet(), simBlocks.map { it.column }.toSet())

        // 240 staggered overlapping events across the day to exercise min-heap reuse
        val staggered = (0 until 240).map { idx ->
            val startMin = (idx * 5) % (22 * 60)
            val endMin = startMin + 45
            timedOccMinutes("stag-$idx", date, startMin, endMin, ZoneOffset.UTC)
        }
        val blocks = TimeGridLayoutEngine.layoutDay(date, staggered, ZoneOffset.UTC)
        assertEquals(240, blocks.size)
        for (block in blocks) {
            assertTrue("totalColumns must be >= 1", block.totalColumns >= 1)
            assertTrue("column out of bounds", block.column in 0 until block.totalColumns)
            assertTrue("startMinute < endMinute", block.startMinute < block.endMinute)
        }
        // Verify no two overlapping blocks share the same column
        for (i in blocks.indices) {
            val left = blocks[i]
            for (j in i + 1 until blocks.size) {
                val right = blocks[j]
                if (right.startMinute >= left.endMinute) break
                if (left.column == right.column) {
                    throw AssertionError(
                        "Overlapping blocks ${left.occurrence.event.id} and ${right.occurrence.event.id} shared column ${left.column}"
                    )
                }
            }
        }
    }

    @Test
    fun timeGridLayout_zeroNegativeDurationAndExtremeInputsClampedSafely() {
        val date = LocalDate.of(2026, 6, 10)
        val zeroDuration = timedOcc("zero", date, 10, 0, 10, 0, ZoneOffset.UTC)
        val invertedDuration = timedOcc("inv", date, 12, 30, 11, 0, ZoneOffset.UTC)
        val lateZero = timedOcc("late", date, 23, 55, 23, 55, ZoneOffset.UTC)
        val allDay = makeEvent("allday", date, 0, 0, 24, 0, ZoneOffset.UTC, isAllDay = true)
            .let {
                ExpandedOccurrence(
                    event = it,
                    instanceKey = "allday:1",
                    startEpochMillis = it.startEpochMillis,
                    endEpochMillis = it.endEpochMillis,
                    displayDate = date,
                    isAllDay = true,
                    isMultiDay = false,
                    isContinuation = false
                )
            }

        val blocks = TimeGridLayoutEngine.layoutDay(
            date = date,
            occurrences = listOf(zeroDuration, invertedDuration, lateZero, allDay),
            zone = ZoneOffset.UTC,
            minVisualMinutes = 15
        )
        assertEquals(3, blocks.size)
        val byId = blocks.associateBy { it.occurrence.event.id }

        assertEquals(600, byId.getValue("zero").startMinute)
        assertEquals(615, byId.getValue("zero").endMinute)
        assertEquals(750, byId.getValue("inv").startMinute)
        assertEquals(765, byId.getValue("inv").endMinute)
        assertEquals(1435, byId.getValue("late").startMinute)
        assertEquals(1440, byId.getValue("late").endMinute)

        // Non-positive minVisualMinutes coerced to at least 1 minute
        val minClamped = TimeGridLayoutEngine.layoutDay(
            date = date,
            occurrences = listOf(zeroDuration),
            zone = ZoneOffset.UTC,
            minVisualMinutes = 0
        )
        assertEquals(1, minClamped.size)
        assertEquals(601, minClamped.single().endMinute)

        // Extreme epoch bounds must never throw
        val extremeOcc = ExpandedOccurrence(
            event = makeEvent("ext", date, 9, 0, 10, 0, ZoneOffset.UTC)
                .copy(startEpochMillis = Long.MIN_VALUE, endEpochMillis = Long.MAX_VALUE),
            instanceKey = "ext:1",
            startEpochMillis = Long.MIN_VALUE,
            endEpochMillis = Long.MAX_VALUE,
            displayDate = date,
            isAllDay = false,
            isMultiDay = true,
            isContinuation = true
        )
        val extremeBlocks = TimeGridLayoutEngine.layoutDay(date, listOf(extremeOcc), ZoneOffset.UTC)
        assertEquals(1, extremeBlocks.size)
        assertEquals(0, extremeBlocks.single().startMinute)
        assertEquals(TimeGridLayoutEngine.MINUTES_PER_DAY, extremeBlocks.single().endMinute)

        // Extreme snapEpochMillis must not crash
        assertEquals(Long.MIN_VALUE, TimeGridLayoutEngine.snapEpochMillis(Long.MIN_VALUE, ZoneOffset.UTC))
        assertEquals(Long.MAX_VALUE, TimeGridLayoutEngine.snapEpochMillis(Long.MAX_VALUE, ZoneOffset.UTC))
    }

    @Test
    fun timeGridLayout_dstSpringForwardAndFallBack() {
        val springDate = LocalDate.of(2026, 3, 29) // Europe/Berlin 23h day (02:00 -> 03:00)
        val fallDate = LocalDate.of(2026, 10, 25)  // Europe/Berlin 25h day (02:00 repeats)
        val normalDate = LocalDate.of(2026, 6, 10)

        assertEquals(1380, TimeGridLayoutEngine.dayLengthMinutes(springDate, berlin))
        assertEquals(1500, TimeGridLayoutEngine.dayLengthMinutes(fallDate, berlin))
        assertEquals(1440, TimeGridLayoutEngine.dayLengthMinutes(normalDate, berlin))
        assertEquals(1440, TimeGridLayoutEngine.dayLengthMinutes(springDate, ZoneOffset.UTC))

        assertTrue(TimeGridLayoutEngine.isDstTransitionDay(springDate, berlin))
        assertTrue(TimeGridLayoutEngine.isDstTransitionDay(fallDate, berlin))
        assertFalse(TimeGridLayoutEngine.isDstTransitionDay(normalDate, berlin))
        assertFalse(TimeGridLayoutEngine.isDstTransitionDay(springDate, ZoneOffset.UTC))

        // Spring-forward: event 01:30 CET to 03:30 CEST (actual elapsed 1 hour, wall-clock 01:30..03:30)
        val springStart = ZonedDateTime.of(2026, 3, 29, 1, 30, 0, 0, berlin).toInstant().toEpochMilli()
        val springEnd = ZonedDateTime.of(2026, 3, 29, 3, 30, 0, 0, berlin).toInstant().toEpochMilli()
        val springOcc = rawOcc("spring", springDate, springStart, springEnd)
        val springBlocks = TimeGridLayoutEngine.layoutDay(springDate, listOf(springOcc), berlin)
        assertEquals(1, springBlocks.size)
        assertEquals(90, springBlocks.single().startMinute)
        assertEquals(210, springBlocks.single().endMinute)

        // Fall-back: event from first 02:15 (+02:00) to second 02:15 (+01:00) -> 60m duration despite same wall clock
        val fallStart = ZonedDateTime.ofStrict(
            LocalDateTime.of(2026, 10, 25, 2, 15),
            ZoneOffset.ofHours(2),
            berlin
        ).toInstant().toEpochMilli()
        val fallEnd = ZonedDateTime.ofStrict(
            LocalDateTime.of(2026, 10, 25, 2, 15),
            ZoneOffset.ofHours(1),
            berlin
        ).toInstant().toEpochMilli()
        val fallOcc = rawOcc("fall", fallDate, fallStart, fallEnd)
        val fallBlocks = TimeGridLayoutEngine.layoutDay(fallDate, listOf(fallOcc), berlin)
        assertEquals(1, fallBlocks.size)
        assertEquals(135, fallBlocks.single().startMinute)
        assertEquals(195, fallBlocks.single().endMinute)
    }

    @Test
    fun timeGridLayout_midnightWrapAndMultiDayClamping() {
        val day = LocalDate.of(2026, 6, 10)
        val prevDay = day.minusDays(1)
        val nextDay = day.plusDays(1)

        // Starts prev day 22:00, ends current day 03:00 -> clipped to 0..180
        val carryIn = rawOcc(
            "carry-in",
            day,
            zdtMillis(prevDay, 22, 0, ZoneOffset.UTC),
            zdtMillis(day, 3, 0, ZoneOffset.UTC)
        )
        // Starts current day 22:00, ends next day 02:00 -> clipped to 1320..1440
        val carryOut = rawOcc(
            "carry-out",
            day,
            zdtMillis(day, 22, 0, ZoneOffset.UTC),
            zdtMillis(nextDay, 2, 0, ZoneOffset.UTC)
        )
        // Spans entire day: prev day 18:00 to next day 08:00 -> clipped to 0..1440
        val fullSpan = rawOcc(
            "full-span",
            day,
            zdtMillis(prevDay, 18, 0, ZoneOffset.UTC),
            zdtMillis(nextDay, 8, 0, ZoneOffset.UTC)
        )
        // Completely outside current day (prev day 10:00..11:00) -> excluded
        val outside = rawOcc(
            "outside",
            day,
            zdtMillis(prevDay, 10, 0, ZoneOffset.UTC),
            zdtMillis(prevDay, 11, 0, ZoneOffset.UTC)
        )

        val blocks = TimeGridLayoutEngine.layoutDay(day, listOf(carryIn, carryOut, fullSpan, outside), ZoneOffset.UTC)
        assertEquals(3, blocks.size)
        val byId = blocks.associateBy { it.occurrence.event.id }

        assertEquals(0, byId.getValue("carry-in").startMinute)
        assertEquals(180, byId.getValue("carry-in").endMinute)
        assertEquals(1320, byId.getValue("carry-out").startMinute)
        assertEquals(1440, byId.getValue("carry-out").endMinute)
        assertEquals(0, byId.getValue("full-span").startMinute)
        assertEquals(1440, byId.getValue("full-span").endMinute)
        assertFalse(byId.containsKey("outside"))
    }

    // -------------------------------------------------------------------------
    // 2. RecurrenceEngine
    // -------------------------------------------------------------------------

    @Test
    fun recurrenceEngine_dstSpringForwardAndFallBackDailyAndWeekly() {
        // DAILY across Europe/Berlin spring-forward (2026-03-29): keeps 09:00 wall-clock
        val dailySpring = makeEvent(
            id = "daily-spring",
            date = LocalDate.of(2026, 3, 28),
            startHour = 9,
            startMinute = 0,
            endHour = 10,
            endMinute = 0,
            zone = berlin,
            rrule = "FREQ=DAILY;COUNT=4"
        )
        val dailySpringOccs = expandEvent(
            event = dailySpring,
            windowStartDate = LocalDate.of(2026, 3, 27),
            windowEndDate = LocalDate.of(2026, 4, 2),
            displayZone = berlin
        )
        assertEquals(4, dailySpringOccs.size)
        for (occ in dailySpringOccs) {
            val zdt = Instant.ofEpochMilli(occ.startEpochMillis).atZone(berlin)
            assertEquals(LocalTime.of(9, 0), zdt.toLocalTime())
        }
        assertEquals(ZoneOffset.ofHours(1), Instant.ofEpochMilli(dailySpringOccs[0].startEpochMillis).atZone(berlin).offset)
        assertEquals(ZoneOffset.ofHours(2), Instant.ofEpochMilli(dailySpringOccs[1].startEpochMillis).atZone(berlin).offset)

        // DAILY at 02:30 across spring-forward gap: 2026-03-29 shifts to 03:30 CEST, 2026-03-30 returns to 02:30 CEST
        val gapEvent = makeEvent(
            id = "daily-gap",
            date = LocalDate.of(2026, 3, 28),
            startHour = 2,
            startMinute = 30,
            endHour = 3,
            endMinute = 0,
            zone = berlin,
            rrule = "FREQ=DAILY;COUNT=3"
        )
        val gapOccs = expandEvent(
            event = gapEvent,
            windowStartDate = LocalDate.of(2026, 3, 28),
            windowEndDate = LocalDate.of(2026, 3, 31),
            displayZone = berlin
        )
        assertEquals(3, gapOccs.size)
        assertEquals(LocalTime.of(2, 30), Instant.ofEpochMilli(gapOccs[0].startEpochMillis).atZone(berlin).toLocalTime())
        assertEquals(LocalTime.of(3, 30), Instant.ofEpochMilli(gapOccs[1].startEpochMillis).atZone(berlin).toLocalTime())
        assertEquals(LocalTime.of(2, 30), Instant.ofEpochMilli(gapOccs[2].startEpochMillis).atZone(berlin).toLocalTime())

        // WEEKLY across Europe/Berlin fall-back (2026-10-25): keeps 09:00 wall-clock
        val weeklyFall = makeEvent(
            id = "weekly-fall",
            date = LocalDate.of(2026, 10, 18),
            startHour = 9,
            startMinute = 0,
            endHour = 10,
            endMinute = 0,
            zone = berlin,
            rrule = "FREQ=WEEKLY;COUNT=3"
        )
        val weeklyFallOccs = expandEvent(
            event = weeklyFall,
            windowStartDate = LocalDate.of(2026, 10, 15),
            windowEndDate = LocalDate.of(2026, 11, 5),
            displayZone = berlin
        )
        assertEquals(3, weeklyFallOccs.size)
        assertEquals(
            listOf(LocalDate.of(2026, 10, 18), LocalDate.of(2026, 10, 25), LocalDate.of(2026, 11, 1)),
            weeklyFallOccs.map { it.displayDate }
        )
        for (occ in weeklyFallOccs) {
            assertEquals(LocalTime.of(9, 0), Instant.ofEpochMilli(occ.startEpochMillis).atZone(berlin).toLocalTime())
        }
        assertEquals(ZoneOffset.ofHours(2), Instant.ofEpochMilli(weeklyFallOccs[0].startEpochMillis).atZone(berlin).offset)
        assertEquals(ZoneOffset.ofHours(1), Instant.ofEpochMilli(weeklyFallOccs[1].startEpochMillis).atZone(berlin).offset)

        // Ambiguous fall-back hour resolution respects preferredOffset and defaults to earlier offset
        val fallDate = LocalDate.of(2026, 10, 25)
        val defaultOverlap = Instant.ofEpochMilli(
            resolveOccurrenceStartMillis(fallDate, LocalTime.of(2, 30), berlin, preferredOffset = null)
        ).atZone(berlin)
        val laterOverlap = Instant.ofEpochMilli(
            resolveOccurrenceStartMillis(fallDate, LocalTime.of(2, 30), berlin, preferredOffset = ZoneOffset.ofHours(1))
        ).atZone(berlin)
        assertEquals(ZoneOffset.ofHours(2), defaultOverlap.offset)
        assertEquals(ZoneOffset.ofHours(1), laterOverlap.offset)
    }

    @Test
    fun recurrenceEngine_leapYearFeb29YearlyAndMonthEnd31Rollover() {
        // Implicit YEARLY starting Feb 29, 2024: birthday fallback to Feb 28 in non-leap years
        val leapBirthday = makeEvent(
            id = "leap-bday",
            date = LocalDate.of(2024, 2, 29),
            startHour = 10,
            startMinute = 0,
            endHour = 11,
            endMinute = 0,
            zone = ZoneOffset.UTC,
            rrule = "FREQ=YEARLY;COUNT=5"
        )
        val leapBdayDates = expandEvent(
            event = leapBirthday,
            windowStartDate = LocalDate.of(2024, 1, 1),
            windowEndDate = LocalDate.of(2029, 12, 31),
            displayZone = ZoneOffset.UTC
        ).map { it.displayDate }
        assertEquals(
            listOf(
                LocalDate.of(2024, 2, 29),
                LocalDate.of(2025, 2, 28),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2027, 2, 28),
                LocalDate.of(2028, 2, 29)
            ),
            leapBdayDates
        )

        // Explicit YEARLY;BYMONTH=2;BYMONTHDAY=29: fires strictly on leap years only
        val strictLeap = leapBirthday.copy(id = "strict-leap", rrule = "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29;COUNT=3")
        val strictLeapDates = expandEvent(
            event = strictLeap,
            windowStartDate = LocalDate.of(2024, 1, 1),
            windowEndDate = LocalDate.of(2035, 12, 31),
            displayZone = ZoneOffset.UTC
        ).map { it.displayDate }
        assertEquals(
            listOf(
                LocalDate.of(2024, 2, 29),
                LocalDate.of(2028, 2, 29),
                LocalDate.of(2032, 2, 29)
            ),
            strictLeapDates
        )

        // Month-end 31st rollover: skips 28/30-day months without consuming COUNT
        val monthly31 = makeEvent(
            id = "m31",
            date = LocalDate.of(2026, 1, 31),
            startHour = 12,
            startMinute = 0,
            endHour = 13,
            endMinute = 0,
            zone = ZoneOffset.UTC,
            rrule = "FREQ=MONTHLY;COUNT=4"
        )
        val monthly31Dates = expandEvent(
            event = monthly31,
            windowStartDate = LocalDate.of(2026, 1, 1),
            windowEndDate = LocalDate.of(2026, 12, 31),
            displayZone = ZoneOffset.UTC
        ).map { it.displayDate }
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 5, 31),
                LocalDate.of(2026, 7, 31)
            ),
            monthly31Dates
        )

        // BYMONTHDAY=-1 hits exact last day of every month
        val monthEndNeg = monthly31.copy(id = "m-last", rrule = "FREQ=MONTHLY;BYMONTHDAY=-1;COUNT=4")
        val monthEndNegDates = expandEvent(
            event = monthEndNeg,
            windowStartDate = LocalDate.of(2026, 1, 1),
            windowEndDate = LocalDate.of(2026, 6, 30),
            displayZone = ZoneOffset.UTC
        ).map { it.displayDate }
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 31),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 31),
                LocalDate.of(2026, 4, 30)
            ),
            monthEndNegDates
        )
    }

    @Test
    fun recurrenceEngine_impossibleRuleAndDosBoundsSafety() {
        // Adversarial INTERVAL and COUNT rejected at parse time
        assertNull(parseRRule("FREQ=DAILY;INTERVAL=0"))
        assertNull(parseRRule("FREQ=DAILY;INTERVAL=-3"))
        assertNull(parseRRule("FREQ=DAILY;INTERVAL=${RRULE_MAX_INTERVAL + 1}"))
        assertNull(parseRRule("FREQ=DAILY;COUNT=0"))
        assertNull(parseRRule("FREQ=DAILY;COUNT=-1"))
        assertNull(parseRRule("FREQ=DAILY;COUNT=${RRULE_MAX_COUNT + 1}"))
        assertNull(parseRRule("FREQ=DAILY;COUNT=99999999"))
        assertNotNull(parseRRule("FREQ=DAILY;COUNT=$RRULE_MAX_COUNT"))

        // Invalid calendar UNTIL dates rejected
        assertNull(parseRRule("FREQ=DAILY;UNTIL=20260230"))
        assertNull(parseRRule("FREQ=DAILY;UNTIL=20250229"))
        assertNull(parseRRule("FREQ=DAILY;UNTIL=20260431"))

        // Duplicate keys, excessive length, and oversized BY* lists rejected
        assertNull(parseRRule("FREQ=DAILY;FREQ=WEEKLY"))
        assertNull(parseRRule("FREQ=DAILY;" + "A=1;".repeat(RRULE_MAX_LENGTH)))
        val tooManyMonths = (1..(RRULE_MAX_BY_MONTH_ENTRIES + 1)).joinToString(",") { "1" }
        assertNull(parseRRule("FREQ=YEARLY;BYMONTH=$tooManyMonths"))
        val tooManyMonthDays = (1..(RRULE_MAX_BY_MONTH_DAY_ENTRIES + 1)).joinToString(",") { "1" }
        assertNull(parseRRule("FREQ=MONTHLY;BYMONTHDAY=$tooManyMonthDays"))
        val tooManyDays = (1..(RRULE_MAX_BY_DAY_ENTRIES + 1)).joinToString(",") { "MO" }
        assertNull(parseRRule("FREQ=WEEKLY;BYDAY=$tooManyDays"))
        val tooManySetPos = (1..(RRULE_MAX_BY_SET_POS_ENTRIES + 1)).joinToString(",") { "1" }
        assertNull(parseRRule("FREQ=MONTHLY;BYDAY=MO;BYSETPOS=$tooManySetPos"))

        // Impossible rules detected in O(1)
        val feb31 = parseRRule("FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=31")!!
        val apr31 = parseRRule("FREQ=YEARLY;BYMONTH=4,6,9,11;BYMONTHDAY=31")!!
        val sixthMonday = parseRRule("FREQ=MONTHLY;BYDAY=6MO")!!
        val badWeeklyPos = parseRRule("FREQ=WEEKLY;BYDAY=MO;BYSETPOS=8")!!
        val validRule = parseRRule("FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=29")!!

        assertTrue(isImpossibleRRule(feb31))
        assertTrue(isImpossibleRRule(apr31))
        assertTrue(isImpossibleRRule(sixthMonday))
        assertTrue(isImpossibleRRule(badWeeklyPos))
        assertFalse(isImpossibleRRule(validRule))

        // Expanding impossible rule over a 100-year window returns bounded result quickly without hanging
        val impossibleEvent = makeEvent(
            id = "impossible-feb31",
            date = LocalDate.of(2026, 1, 15),
            startHour = 9,
            startMinute = 0,
            endHour = 10,
            endMinute = 0,
            zone = ZoneOffset.UTC,
            rrule = "FREQ=YEARLY;BYMONTH=2;BYMONTHDAY=31;COUNT=500"
        )
        val startNs = System.nanoTime()
        val futureWindow = expandEvent(
            event = impossibleEvent,
            windowStartDate = LocalDate.of(2027, 1, 1),
            windowEndDate = LocalDate.of(2126, 12, 31),
            displayZone = ZoneOffset.UTC
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Impossible rule should emit zero future occurrences", futureWindow.isEmpty())
        assertTrue("Impossible rule must short-circuit quickly (was ${elapsedMs}ms)", elapsedMs < 2_000L)
    }

    @Test
    fun recurrenceEngine_exdateAndRdateCorrectness() {
        val baseDate = LocalDate.of(2026, 6, 1)
        val excludedDay2 = zdtMillis(LocalDate.of(2026, 6, 2), 9, 0, ZoneOffset.UTC)
        val extraRdate = zdtMillis(LocalDate.of(2026, 6, 10), 15, 30, ZoneOffset.UTC)
        val excludedRdate = zdtMillis(LocalDate.of(2026, 6, 12), 14, 0, ZoneOffset.UTC)

        val timedEvent = makeEvent(
            id = "ex-rd",
            date = baseDate,
            startHour = 9,
            startMinute = 0,
            endHour = 10,
            endMinute = 0,
            zone = ZoneOffset.UTC,
            rrule = "FREQ=DAILY;COUNT=3",
            exdates = listOf(excludedDay2, excludedRdate),
            rdates = listOf(extraRdate, excludedRdate)
        )
        val timedOccs = expandEvent(
            event = timedEvent,
            windowStartDate = LocalDate.of(2026, 6, 1),
            windowEndDate = LocalDate.of(2026, 6, 20),
            displayZone = ZoneOffset.UTC
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 3),
                LocalDate.of(2026, 6, 10)
            ),
            timedOccs.map { it.displayDate }
        )

        // Date-only timed EXDATE (midnight) excludes RRULE occurrence on that day while preserving explicit RDATE
        val dateOnlyExdate = zdtMillis(LocalDate.of(2026, 6, 2), 0, 0, ZoneOffset.UTC)
        val rdateSameDayOtherTime = zdtMillis(LocalDate.of(2026, 6, 2), 16, 0, ZoneOffset.UTC)
        val dateOnlyExEvent = timedEvent.copy(
            id = "ex-date-only",
            exdates = listOf(dateOnlyExdate),
            rdates = listOf(rdateSameDayOtherTime)
        )
        val dateOnlyOccs = expandEvent(
            event = dateOnlyExEvent,
            windowStartDate = LocalDate.of(2026, 6, 1),
            windowEndDate = LocalDate.of(2026, 6, 5),
            displayZone = ZoneOffset.UTC
        )
        assertEquals(3, dateOnlyOccs.size)
        val june2Occs = dateOnlyOccs.filter { it.displayDate == LocalDate.of(2026, 6, 2) }
        assertEquals(1, june2Occs.size)
        assertEquals(rdateSameDayOtherTime, june2Occs.single().startEpochMillis)

        // Recurring all-day event in negative UTC offset (America/New_York) with UTC-midnight EXDATE
        val allDayStartUtc = zdtMillis(LocalDate.of(2026, 6, 1), 0, 0, ZoneOffset.UTC)
        val allDayEndUtc = zdtMillis(LocalDate.of(2026, 6, 2), 0, 0, ZoneOffset.UTC)
        val allDayExUtc = zdtMillis(LocalDate.of(2026, 6, 2), 0, 0, ZoneOffset.UTC)
        val allDayEvent = CalendarEvent(
            id = "allday-ny",
            uid = "allday-ny@pharos.local",
            calendarId = "local:1",
            title = "Team Sprint",
            startEpochMillis = allDayStartUtc,
            endEpochMillis = allDayEndUtc,
            timeZoneId = "America/New_York",
            isAllDay = true,
            rrule = "FREQ=DAILY;COUNT=3",
            exdates = listOf(allDayExUtc)
        )
        val allDayOccs = expandEvent(
            event = allDayEvent,
            windowStartDate = LocalDate.of(2026, 5, 31),
            windowEndDate = LocalDate.of(2026, 6, 5),
            displayZone = newYork
        )
        assertEquals(
            listOf(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 3)),
            allDayOccs.map { it.displayDate }
        )
    }

    // -------------------------------------------------------------------------
    // 3. YearHeatmapScreen, FreeSlotFinderSheet & CalendarSettingsScreen pure-JVM helpers
    // -------------------------------------------------------------------------

    @Test
    fun yearHeatmapHelpers_clampingIntensityLayoutAndDataBuild() {
        assertEquals(YEAR_HEATMAP_MIN_YEAR, yearHeatmapClampYear(-50))
        assertEquals(YEAR_HEATMAP_MIN_YEAR, yearHeatmapClampYear(0))
        assertEquals(2026, yearHeatmapClampYear(2026))
        assertEquals(YEAR_HEATMAP_MAX_YEAR, yearHeatmapClampYear(12000))

        assertEquals(YEAR_HEATMAP_LEVEL_EMPTY, yearHeatmapIntensityLevel(-5))
        assertEquals(YEAR_HEATMAP_LEVEL_EMPTY, yearHeatmapIntensityLevel(0))
        assertEquals(YEAR_HEATMAP_LEVEL_LOW, yearHeatmapIntensityLevel(1))
        assertEquals(YEAR_HEATMAP_LEVEL_MEDIUM, yearHeatmapIntensityLevel(2))
        assertEquals(YEAR_HEATMAP_LEVEL_MEDIUM, yearHeatmapIntensityLevel(3))
        assertEquals(YEAR_HEATMAP_LEVEL_HIGH, yearHeatmapIntensityLevel(4))
        assertEquals(YEAR_HEATMAP_LEVEL_HIGH, yearHeatmapIntensityLevel(25))

        // July 2026 starts on Wednesday: Monday-start -> 2 empty cells; Sunday-start -> 3 empty cells
        val july2026 = YearMonth.of(2026, 7)
        assertEquals(2, yearHeatmapLeadingEmptyCells(july2026, DayOfWeek.MONDAY))
        assertEquals(3, yearHeatmapLeadingEmptyCells(july2026, DayOfWeek.SUNDAY))

        // Column count adapts for narrow width and fontScale >= 1.3f, safe on NaN/Infinity
        assertEquals(2, yearHeatmapColumnCount(availableWidthDp = 300f, fontScale = 1.0f))
        assertEquals(3, yearHeatmapColumnCount(availableWidthDp = 360f, fontScale = 1.0f))
        assertEquals(2, yearHeatmapColumnCount(availableWidthDp = 360f, fontScale = 1.3f))
        assertEquals(3, yearHeatmapColumnCount(availableWidthDp = 480f, fontScale = 1.3f))
        assertEquals(3, yearHeatmapColumnCount(availableWidthDp = Float.NaN, fontScale = Float.NaN))

        // Grid height stays finite and positive across edge inputs
        val normalHeight = yearHeatmapGridHeightDp(360f, 3)
        val largeFontHeight = yearHeatmapGridHeightDp(360f, 2)
        assertTrue(normalHeight.isFinite() && normalHeight > 0f)
        assertTrue(largeFontHeight.isFinite() && largeFontHeight > normalHeight)
        assertTrue(yearHeatmapGridHeightDp(Float.POSITIVE_INFINITY, 0).isFinite())

        // Data builder handles leap year (2024 Feb = 29 days) vs non-leap year (2026 Feb = 28 days)
        val d1 = LocalDate.of(2024, 2, 29)
        val d2 = LocalDate.of(2024, 7, 10)
        val otherYear = LocalDate.of(2025, 1, 5)
        val occurrencesByDate = mapOf(
            d1 to listOf(timedOcc("o1", d1, 9, 0, 10, 0, ZoneOffset.UTC)),
            d2 to (1..4).map { timedOcc("o2-$it", d2, 9 + it, 0, 10 + it, 0, ZoneOffset.UTC) },
            otherYear to listOf(timedOcc("o3", otherYear, 9, 0, 10, 0, ZoneOffset.UTC))
        )
        val leapData = buildYearHeatmapData(2024, occurrencesByDate)
        assertEquals(12, leapData.size)
        assertEquals(29, leapData[1].dayLevels.size)
        assertEquals(YEAR_HEATMAP_LEVEL_LOW, leapData[1].dayLevels[28])
        assertEquals(1, leapData[1].totalCount)
        assertEquals(YEAR_HEATMAP_LEVEL_HIGH, leapData[6].dayLevels[9])
        assertEquals(4, leapData[6].totalCount)
        assertEquals(0, leapData[0].totalCount)

        val nonLeapData = buildYearHeatmapData(2026, emptyMap())
        assertEquals(28, nonLeapData[1].dayLevels.size)
        assertEquals(
            YearMonthHeatmapData(YearMonth.of(2026, 2), IntArray(28), 0),
            nonLeapData[1]
        )
        assertEquals(
            YearMonthHeatmapData(YearMonth.of(2026, 2), IntArray(28), 0).hashCode(),
            nonLeapData[1].hashCode()
        )

        // Month labels capitalize cleanly in EN and RU
        val enJan = yearHeatmapFormatMonthLabel(Month.JANUARY, TextStyle.SHORT_STANDALONE, Locale.US)
        val ruJan = yearHeatmapFormatMonthLabel(Month.JANUARY, TextStyle.FULL_STANDALONE, Locale.forLanguageTag("ru-RU"))
        assertTrue(enJan.isNotEmpty() && !enJan[0].isLowerCase())
        assertTrue(ruJan.isNotEmpty() && !ruJan[0].isLowerCase())
    }

    @Test
    fun freeSlotAndSettingsHelpers_formattingGroupingClampingAndNormalization() {
        val contentTypes = setOf(
            FREE_SLOT_CONTENT_TYPE_FILTERS,
            FREE_SLOT_CONTENT_TYPE_EMPTY,
            FREE_SLOT_CONTENT_TYPE_RESULTS_HEADER,
            FREE_SLOT_CONTENT_TYPE_DAY_GROUP
        )
        assertEquals(4, contentTypes.size)
        assertTrue(contentTypes.all { it.isNotBlank() })

        assertEquals(FreeSlotDurationParts(0, 0), freeSlotDurationParts(-15))
        assertEquals(FreeSlotDurationParts(0, 0), freeSlotDurationParts(0))
        assertEquals(FreeSlotDurationParts(0, 45), freeSlotDurationParts(45))
        assertEquals(FreeSlotDurationParts(1, 0), freeSlotDurationParts(60))
        assertEquals(FreeSlotDurationParts(1, 30), freeSlotDurationParts(90))
        assertEquals(FreeSlotDurationParts(3, 0), freeSlotDurationParts(180))

        val today = LocalDate.of(2026, 6, 10)
        assertEquals(FreeSlotDayRelation.TODAY, freeSlotDayRelation(today, today))
        assertEquals(FreeSlotDayRelation.TOMORROW, freeSlotDayRelation(today.plusDays(1), today))
        assertEquals(FreeSlotDayRelation.OTHER, freeSlotDayRelation(today.plusDays(2), today))
        assertEquals(FreeSlotDayRelation.TODAY, freeSlotDayRelation(LocalDate.MAX, LocalDate.MAX))
        assertEquals(FreeSlotDayRelation.OTHER, freeSlotDayRelation(today, LocalDate.MAX))

        val ruLocale = Locale.forLanguageTag("ru-RU")
        val ruHeader = freeSlotFormatHeaderDate(today, DateTimeFormatter.ofPattern("EEE, d MMM", ruLocale), ruLocale)
        val enHeader = freeSlotFormatHeaderDate(today, DateTimeFormatter.ofPattern("EEE, d MMM", Locale.US), Locale.US)
        assertTrue(ruHeader.isNotEmpty() && !ruHeader[0].isLowerCase())
        assertTrue(enHeader.isNotEmpty() && !enHeader[0].isLowerCase())

        val slotStart = zdtMillis(today, 14, 30, ZoneOffset.UTC)
        assertEquals(
            "14:30",
            freeSlotFormatTime(slotStart, ZoneOffset.UTC, DateTimeFormatter.ofPattern("HH:mm", Locale.US))
        )

        assertTrue(freeSlotGroupByDate(emptyList()).isEmpty())
        val s1 = FreeTimeSlot(today.plusDays(1), zdtMillis(today.plusDays(1), 11, 0, ZoneOffset.UTC), zdtMillis(today.plusDays(1), 12, 0, ZoneOffset.UTC), 60)
        val s2 = FreeTimeSlot(today, zdtMillis(today, 15, 0, ZoneOffset.UTC), zdtMillis(today, 16, 0, ZoneOffset.UTC), 60)
        val s3 = FreeTimeSlot(today, zdtMillis(today, 9, 0, ZoneOffset.UTC), zdtMillis(today, 10, 0, ZoneOffset.UTC), 60)
        val grouped = freeSlotGroupByDate(listOf(s1, s2, s3))
        assertEquals(listOf(today, today.plusDays(1)), grouped.map { it.date })
        assertEquals(listOf(s3, s2), grouped[0].slots)
        assertEquals(listOf(s1), grouped[1].slots)

        assertEquals(14, freeSlotMaxRangeDays())
        assertTrue(freeSlotCanExpandRange(3))
        assertTrue(freeSlotCanExpandRange(7))
        assertFalse(freeSlotCanExpandRange(14))
        assertEquals(15, freeSlotClampDurationMinutes(5))
        assertEquals(60, freeSlotClampDurationMinutes(60))
        assertEquals(180, freeSlotClampDurationMinutes(999))
        assertEquals(3, freeSlotClampRangeDays(0))
        assertEquals(7, freeSlotClampRangeDays(7))
        assertEquals(14, freeSlotClampRangeDays(90))

        // CalendarSettingsScreen pure-JVM helpers
        assertEquals(listOf(-1, 0, 5, 10, 15, 30, 60, 1440), CALENDAR_DEFAULT_REMINDER_OPTIONS)
        assertTrue(calendarSettingsIsRussianLocale(ruLocale))
        assertFalse(calendarSettingsIsRussianLocale(Locale.US))
        assertEquals(-1, calendarSettingsNormalizeReminderMinutes(-99))
        assertEquals(0, calendarSettingsNormalizeReminderMinutes(0))
        assertEquals(15, calendarSettingsNormalizeReminderMinutes(15))
        assertEquals("lava.top", calendarSettingsSupportHost("https://app.lava.top/pharos"))
        assertEquals("example.org", calendarSettingsSupportHost("https://example.org/donate"))
        assertEquals("lava.top", calendarSettingsSupportHost("not a valid uri"))
        assertEquals("Офлайн", calendarSettingsShortEditionLabel("Офлайн-версия"))
        assertEquals("Стандартная", calendarSettingsShortEditionLabel("Стандартная версия"))
        assertEquals("Offline", calendarSettingsShortEditionLabel("Offline edition"))
    }

    // -------------------------------------------------------------------------
    // 4. Static & i18n compliance checks
    // -------------------------------------------------------------------------

    @Test
    fun wave24StaticCompliance_locBudgetsAndSettingsSubtitleMaxLines() {
        val strictUnder800Files = listOf(
            "ui/CalendarSettingsScreen.kt",
            "ui/CalendarHelpGuideScreen.kt",
            "ui/YearHeatmapScreen.kt",
            "ui/FreeSlotFinderSheet.kt"
        )
        for (relPath in strictUnder800Files) {
            val lines = resolveSourceFile(relPath).readLines(Charsets.UTF_8)
            assertTrue("$relPath must be non-empty", lines.isNotEmpty())
            assertTrue("$relPath has ${lines.size} LOC; must be strictly < 800 LOC", lines.size < 800)
        }

        val settingsSrc = resolveSourceFile("ui/CalendarSettingsScreen.kt").readText(Charsets.UTF_8)
        val rowStarts = Regex("""\bPharosListRow\s*\(""").findAll(settingsSrc).map { it.range.first }.toList()
        assertTrue("CalendarSettingsScreen must contain PharosListRow calls", rowStarts.size >= 10)
        for (start in rowStarts) {
            val callBody = extractBalancedParenCall(settingsSrc, start)
            assertTrue(
                "Every PharosListRow in CalendarSettingsScreen.kt must specify subtitleMaxLines = 6; missing in:\n$callBody",
                callBody.contains("subtitleMaxLines = 6")
            )
        }
        assertFalse(
            "CalendarSettingsScreen.kt must not truncate labels with maxLines = 1",
            Regex("""\bmaxLines\s*=\s*1\b""").containsMatchIn(settingsSrc)
        )
        assertFalse(
            "CalendarSettingsScreen.kt must use AutoMirrored NavigateNext instead of ChevronRight",
            settingsSrc.contains("Icons.Rounded.ChevronRight")
        )
        assertTrue(settingsSrc.contains("Icons.AutoMirrored.Rounded.NavigateNext"))
        assertTrue(settingsSrc.contains("Icons.AutoMirrored.Rounded.OpenInNew"))
    }

    @Test
    fun wave24StaticCompliance_helpGuidePrimaryHeadingsCleanAndTechnicalDetailsCollapsed() {
        val enSections = buildEnglishCalendarGuideSections()
        val ruSections = buildRussianCalendarGuideSections()

        assertEquals("EN and RU help guides must have identical section IDs", enSections.map { it.id }, ruSections.map { it.id })
        assertTrue("Help guide must have primary sections plus Technical details", enSections.size >= 2)

        val enTech = enSections.firstOrNull { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
        val ruTech = ruSections.firstOrNull { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
        assertNotNull("EN Technical details section missing", enTech)
        assertNotNull("RU Technical details section missing", ruTech)
        assertFalse("EN Technical details must start collapsed", enTech!!.initiallyExpanded)
        assertFalse("RU Technical details must start collapsed", ruTech!!.initiallyExpanded)

        val forbiddenPrimaryTokens = listOf(
            "VISIBILITY_PRIVATE",
            "FLAG_IMMUTABLE",
            "FLAG_SECURE",
            "RFC 5545",
            "READ_CALENDAR",
            "READ_CONTACTS",
            "WRITE_CALENDAR",
            "SCHEDULE_EXACT_ALARM",
            "PHAR02",
            "AES-256-GCM",
            "PBKDF2"
        )
        for ((lang, sections) in listOf("EN" to enSections, "RU" to ruSections)) {
            val primarySections = sections.filter { it.id != HELP_TECHNICAL_DETAILS_SECTION_ID }
            for (section in primarySections) {
                val allPrimaryText = buildString {
                    appendLine(section.title)
                    appendLine(section.summary)
                    for (item in section.items) {
                        appendLine(item.title)
                        appendLine(item.body)
                        item.callout?.let {
                            appendLine(it.title)
                            appendLine(it.body)
                        }
                        item.table?.let { table ->
                            appendLine(table.headers.joinToString(" "))
                            for (row in table.rows) appendLine(row.joinToString(" "))
                        }
                        appendLine(item.keywords.joinToString(" "))
                    }
                }
                for (token in forbiddenPrimaryTokens) {
                    assertFalse(
                        "$lang primary help section '${section.id}' must not expose raw constant '$token'",
                        allPrimaryText.contains(token)
                    )
                }
            }
        }
        assertTrue(
            "Technical details section should still document VISIBILITY_PRIVATE for auditors",
            enTech.items.any { it.body.contains("VISIBILITY_PRIVATE") } &&
                ruTech.items.any { it.body.contains("VISIBILITY_PRIVATE") }
        )
    }

    @Test
    fun wave24StaticCompliance_stringsParityNoIcalendarJargonAndHygiene() {
        val enRes = parseAndroidStringResources(resolveResFile("values/strings.xml"))
        val ruRes = parseAndroidStringResources(resolveResFile("values-ru/strings.xml"))

        assertEquals("EN strings.xml must have zero duplicate keys", emptySet<String>(), enRes.duplicateKeys)
        assertEquals("RU strings.xml must have zero duplicate keys", emptySet<String>(), ruRes.duplicateKeys)
        assertEquals("EN and RU string keys must have 1:1 parity", enRes.strings.keys, ruRes.strings.keys)
        assertEquals("EN and RU plurals keys must have 1:1 parity", enRes.pluralsKeys, ruRes.pluralsKeys)

        val placeholderRegex = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")
        for ((key, enVal) in enRes.strings) {
            val ruVal = ruRes.strings.getValue(key)
            val enPlaceholders = placeholderRegex.findAll(enVal).map { it.value }.sorted().toList()
            val ruPlaceholders = placeholderRegex.findAll(ruVal).map { it.value }.sorted().toList()
            assertEquals("Format placeholder mismatch for key '$key'", enPlaceholders, ruPlaceholders)

            assertFalse(
                "EN key '$key' must not use 'iCalendar file' jargon: $enVal",
                enVal.contains("iCalendar file", ignoreCase = true) || enVal.contains("iCalendar", ignoreCase = true)
            )
            assertFalse(
                "RU key '$key' must not use 'файла iCalendar' / 'iCalendar' jargon: $ruVal",
                ruVal.contains("файла iCalendar", ignoreCase = true) || ruVal.contains("iCalendar", ignoreCase = true)
            )
            assertFalse("EN key '$key' must not expose VISIBILITY_PRIVATE", enVal.contains("VISIBILITY_PRIVATE"))
            assertFalse("RU key '$key' must not expose VISIBILITY_PRIVATE", ruVal.contains("VISIBILITY_PRIVATE"))
            assertFalse("EN key '$key' must not contain emojis", containsEmojiCodePoint(enVal))
            assertFalse("RU key '$key' must not contain emojis", containsEmojiCodePoint(ruVal))
        }

        assertFalse(enRes.strings.containsKey("agenda_no_events_today"))
        assertFalse(enRes.strings.containsKey("calendar_month_no_events_hint"))
        assertTrue(enRes.strings.getValue("cal_settings_import_ics_desc").contains("calendar file (.ics)"))
        assertTrue(ruRes.strings.getValue("cal_settings_import_ics_desc").contains("файла календаря (.ics)"))

        val allW24KotlinFiles = listOf(
            "ui/CalendarSettingsScreen.kt",
            "ui/CalendarHelpGuideScreen.kt",
            "ui/YearHeatmapScreen.kt",
            "ui/FreeSlotFinderSheet.kt",
            "core/TimeGridLayoutEngine.kt",
            "core/RecurrenceEngine.kt"
        )
        val forbiddenLogRegex = Regex("""\bLog\.[devwi]|Log\.wtf\b""")
        for (relPath in allW24KotlinFiles) {
            val content = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertFalse("$relPath must not contain Log.* calls", forbiddenLogRegex.containsMatchIn(content))
            assertFalse("$relPath must not contain MODE_WORLD_*", content.contains("MODE_WORLD_"))
            assertFalse("$relPath must not contain USE_EXACT_ALARM", content.contains("USE_EXACT_ALARM"))
            assertFalse("$relPath must not contain emojis", containsEmojiCodePoint(content))
            assertNotEquals(0, content.length)
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun zdtMillis(date: LocalDate, hour: Int, minute: Int, zone: ZoneId): Long =
        ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, hour, minute, 0, 0, zone)
            .toInstant()
            .toEpochMilli()

    private fun makeEvent(
        id: String,
        date: LocalDate,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        zone: ZoneId,
        isAllDay: Boolean = false,
        rrule: String? = null,
        exdates: List<Long> = emptyList(),
        rdates: List<Long> = emptyList()
    ): CalendarEvent {
        val startMillis = zdtMillis(date, startHour, startMinute, zone)
        val endMillis = if (endHour >= 24) {
            zdtMillis(date.plusDays(1), 0, 0, zone)
        } else {
            zdtMillis(date, endHour, endMinute, zone)
        }
        return CalendarEvent(
            id = id,
            uid = "$id@pharos.local",
            calendarId = "local:1",
            title = "Event $id",
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = zone.id,
            isAllDay = isAllDay,
            rrule = rrule,
            exdates = exdates,
            rdates = rdates,
            source = CalendarSource.LOCAL
        )
    }

    private fun timedOcc(
        id: String,
        date: LocalDate,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
        zone: ZoneId
    ): ExpandedOccurrence {
        val event = makeEvent(id, date, startHour, startMinute, endHour, endMinute, zone)
        return ExpandedOccurrence(
            event = event,
            instanceKey = "$id@${event.startEpochMillis}:$date",
            startEpochMillis = event.startEpochMillis,
            endEpochMillis = event.endEpochMillis,
            displayDate = date,
            isAllDay = false,
            isMultiDay = false,
            isContinuation = false
        )
    }

    private fun timedOccMinutes(
        id: String,
        date: LocalDate,
        startTotalMin: Int,
        endTotalMin: Int,
        zone: ZoneId
    ): ExpandedOccurrence = timedOcc(
        id = id,
        date = date,
        startHour = startTotalMin / 60,
        startMinute = startTotalMin % 60,
        endHour = endTotalMin / 60,
        endMinute = endTotalMin % 60,
        zone = zone
    )

    private fun rawOcc(
        id: String,
        displayDate: LocalDate,
        startEpochMillis: Long,
        endEpochMillis: Long
    ): ExpandedOccurrence {
        val event = CalendarEvent(
            id = id,
            uid = "$id@pharos.local",
            calendarId = "local:1",
            title = "Event $id",
            startEpochMillis = startEpochMillis,
            endEpochMillis = endEpochMillis,
            timeZoneId = "UTC",
            isAllDay = false
        )
        return ExpandedOccurrence(
            event = event,
            instanceKey = "$id@$startEpochMillis:$displayDate",
            startEpochMillis = startEpochMillis,
            endEpochMillis = endEpochMillis,
            displayDate = displayDate,
            isAllDay = false,
            isMultiDay = false,
            isContinuation = false
        )
    }

    private fun extractBalancedParenCall(source: String, startIndex: Int): String {
        val openIdx = source.indexOf('(', startIndex)
        if (openIdx < 0) return ""
        var depth = 0
        var inString = false
        var escaped = false
        var i = openIdx
        while (i < source.length) {
            val ch = source[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) return source.substring(startIndex, i + 1)
                    }
                }
            }
            i++
        }
        return source.substring(startIndex)
    }

    private data class ParsedStringResources(
        val strings: Map<String, String>,
        val pluralsKeys: Set<String>,
        val duplicateKeys: Set<String>
    )

    private fun parseAndroidStringResources(file: File): ParsedStringResources {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val strings = LinkedHashMap<String, String>()
        val pluralsKeys = LinkedHashSet<String>()
        val duplicateKeys = LinkedHashSet<String>()

        val stringNodes = doc.getElementsByTagName("string")
        for (i in 0 until stringNodes.length) {
            val el = stringNodes.item(i) as Element
            val name = el.getAttribute("name")
            if (!strings.containsKey(name)) {
                strings[name] = el.textContent ?: ""
            } else {
                duplicateKeys.add("string:$name")
            }
        }
        val pluralNodes = doc.getElementsByTagName("plurals")
        for (i in 0 until pluralNodes.length) {
            val el = pluralNodes.item(i) as Element
            val name = el.getAttribute("name")
            if (!pluralsKeys.add(name)) {
                duplicateKeys.add("plurals:$name")
            }
        }
        return ParsedStringResources(strings, pluralsKeys, duplicateKeys)
    }

    private fun containsEmojiCodePoint(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isEmoji = (cp in 0x1F300..0x1FAFF) ||
                (cp in 0x2600..0x27BF) ||
                cp == 0xFE0F
            if (isEmoji) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/calendar/$relativeUnderPackage"),
            File("app-calendar/src/main/java/team/pharos/calendar/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun resolveResFile(relativeUnderRes: String): File {
        val candidates = listOf(
            File("src/main/res/$relativeUnderRes"),
            File("app-calendar/src/main/res/$relativeUnderRes")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected resource paths exist: ${candidates.joinToString()}")
    }
}
