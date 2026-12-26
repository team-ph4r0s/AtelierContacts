package team.pharos.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.calendar.core.TimeGridMode

class TimeGridLayoutTest {

    private val baseDate = LocalDate.of(2026, 6, 3) // Wednesday
    private val berlin = ZoneId.of("Europe/Berlin")

    @Test
    fun visibleDatesDayAndThreeDayReturnExpectedRanges() {
        assertEquals(
            listOf(baseDate),
            TimeGridLayoutEngine.visibleDates(baseDate, TimeGridMode.DAY, startOnMonday = true)
        )
        assertEquals(
            listOf(baseDate),
            TimeGridLayoutEngine.visibleDates(baseDate, TimeGridMode.DAY, startOnMonday = false)
        )
        assertEquals(
            listOf(
                LocalDate.of(2026, 6, 3),
                LocalDate.of(2026, 6, 4),
                LocalDate.of(2026, 6, 5)
            ),
            TimeGridLayoutEngine.visibleDates(baseDate, TimeGridMode.THREE_DAY, startOnMonday = true)
        )
    }

    @Test
    fun visibleDatesFullWeekRespectsMondayAndSundayStart() {
        val monWeek = TimeGridLayoutEngine.visibleDates(
            anchor = baseDate,
            mode = TimeGridMode.FULL_WEEK,
            startOnMonday = true
        )
        assertEquals(
            (1..7).map { LocalDate.of(2026, 6, it) },
            monWeek
        )

        val sunWeek = TimeGridLayoutEngine.visibleDates(
            anchor = baseDate,
            mode = TimeGridMode.FULL_WEEK,
            startOnMonday = false
        )
        assertEquals(
            listOf(LocalDate.of(2026, 5, 31)) + (1..6).map { LocalDate.of(2026, 6, it) },
            sunWeek
        )

        val sundayAnchor = LocalDate.of(2026, 6, 7)
        assertEquals(
            (1..7).map { LocalDate.of(2026, 6, it) },
            TimeGridLayoutEngine.visibleDates(sundayAnchor, TimeGridMode.FULL_WEEK, startOnMonday = true)
        )
        assertEquals(
            (7..13).map { LocalDate.of(2026, 6, it) },
            TimeGridLayoutEngine.visibleDates(sundayAnchor, TimeGridMode.FULL_WEEK, startOnMonday = false)
        )
    }

    @Test
    fun visibleDatesWorkWeekHandlesWeekdayAndWeekendAnchors() {
        val jun1To5 = (1..5).map { LocalDate.of(2026, 6, it) }
        val jun8To12 = (8..12).map { LocalDate.of(2026, 6, it) }
        val saturday = LocalDate.of(2026, 6, 6)
        val sunday = LocalDate.of(2026, 6, 7)

        assertEquals(
            jun1To5,
            TimeGridLayoutEngine.visibleDates(baseDate, TimeGridMode.WORK_WEEK, startOnMonday = true)
        )
        assertEquals(
            jun1To5,
            TimeGridLayoutEngine.visibleDates(baseDate, TimeGridMode.WORK_WEEK, startOnMonday = false)
        )
        assertEquals(
            jun1To5,
            TimeGridLayoutEngine.visibleDates(saturday, TimeGridMode.WORK_WEEK, startOnMonday = true)
        )
        assertEquals(
            jun1To5,
            TimeGridLayoutEngine.visibleDates(saturday, TimeGridMode.WORK_WEEK, startOnMonday = false)
        )
        assertEquals(
            jun1To5,
            TimeGridLayoutEngine.visibleDates(sunday, TimeGridMode.WORK_WEEK, startOnMonday = true)
        )
        assertEquals(
            jun8To12,
            TimeGridLayoutEngine.visibleDates(sunday, TimeGridMode.WORK_WEEK, startOnMonday = false)
        )
    }

    @Test
    fun snapMinutesRoundsClampsAndHandlesNonPositiveStep() {
        assertEquals(0, TimeGridLayoutEngine.snapMinutes(0))
        assertEquals(15, TimeGridLayoutEngine.snapMinutes(15))
        assertEquals(0, TimeGridLayoutEngine.snapMinutes(7))
        assertEquals(15, TimeGridLayoutEngine.snapMinutes(8))
        assertEquals(30, TimeGridLayoutEngine.snapMinutes(23))
        assertEquals(15, TimeGridLayoutEngine.snapMinutes(22))
        assertEquals(0, TimeGridLayoutEngine.snapMinutes(-40))
        assertEquals(1440, TimeGridLayoutEngine.snapMinutes(1440))
        assertEquals(1440, TimeGridLayoutEngine.snapMinutes(1600))
        assertEquals(1440, TimeGridLayoutEngine.snapMinutes(1435))
        assertEquals(1425, TimeGridLayoutEngine.snapMinutes(1430))
        assertEquals(30, TimeGridLayoutEngine.snapMinutes(15, step = 30))
        assertEquals(0, TimeGridLayoutEngine.snapMinutes(14, step = 30))
        assertEquals(37, TimeGridLayoutEngine.snapMinutes(37, step = 0))
        assertEquals(37, TimeGridLayoutEngine.snapMinutes(37, step = -15))
        assertEquals(0, TimeGridLayoutEngine.snapMinutes(-5, step = 0))
        assertEquals(1440, TimeGridLayoutEngine.snapMinutes(1500, step = -10))
    }

    @Test
    fun snapEpochMillisSnapsLocalTimeAndIsDstSafe() {
        val t1 = utcMillis(2026, 6, 3, 10, 7)
        assertEquals(
            utcMillis(2026, 6, 3, 10, 0),
            TimeGridLayoutEngine.snapEpochMillis(t1, ZoneOffset.UTC)
        )
        val t2 = utcMillis(2026, 6, 3, 10, 8)
        assertEquals(
            utcMillis(2026, 6, 3, 10, 15),
            TimeGridLayoutEngine.snapEpochMillis(t2, ZoneOffset.UTC)
        )
        val midpoint = ZonedDateTime.of(2026, 6, 3, 10, 7, 30, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        assertEquals(
            utcMillis(2026, 6, 3, 10, 15),
            TimeGridLayoutEngine.snapEpochMillis(midpoint, ZoneOffset.UTC)
        )
        val nearMidnight = utcMillis(2026, 6, 3, 23, 55)
        assertEquals(
            utcMillis(2026, 6, 4, 0, 0),
            TimeGridLayoutEngine.snapEpochMillis(nearMidnight, ZoneOffset.UTC)
        )
        assertEquals(t1, TimeGridLayoutEngine.snapEpochMillis(t1, ZoneOffset.UTC, stepMinutes = 0))

        // DST spring-forward in Europe/Berlin: 2026-03-29 jumps 02:00 CET -> 03:00 CEST
        val springMillis = ZonedDateTime.of(2026, 3, 29, 3, 7, 0, 0, berlin)
            .toInstant()
            .toEpochMilli()
        val springSnapped = Instant.ofEpochMilli(
            TimeGridLayoutEngine.snapEpochMillis(springMillis, berlin)
        ).atZone(berlin)
        assertEquals(LocalDate.of(2026, 3, 29), springSnapped.toLocalDate())
        assertEquals(LocalTime.of(3, 0), springSnapped.toLocalTime())
        assertEquals(ZoneOffset.ofHours(2), springSnapped.offset)

        // DST fall-back in Europe/Berlin: 2026-10-25 repeats 02:xx (+02:00 then +01:00)
        val firstTwoTwenty = ZonedDateTime.ofStrict(
            LocalDateTime.of(2026, 10, 25, 2, 20),
            ZoneOffset.ofHours(2),
            berlin
        ).toInstant().toEpochMilli()
        val secondTwoTwenty = ZonedDateTime.ofStrict(
            LocalDateTime.of(2026, 10, 25, 2, 20),
            ZoneOffset.ofHours(1),
            berlin
        ).toInstant().toEpochMilli()

        val firstSnapped = Instant.ofEpochMilli(
            TimeGridLayoutEngine.snapEpochMillis(firstTwoTwenty, berlin)
        ).atZone(berlin)
        val secondSnapped = Instant.ofEpochMilli(
            TimeGridLayoutEngine.snapEpochMillis(secondTwoTwenty, berlin)
        ).atZone(berlin)

        assertEquals(LocalTime.of(2, 15), firstSnapped.toLocalTime())
        assertEquals(ZoneOffset.ofHours(2), firstSnapped.offset)
        assertEquals(LocalTime.of(2, 15), secondSnapped.toLocalTime())
        assertEquals(ZoneOffset.ofHours(1), secondSnapped.offset)
    }

    @Test
    fun partitionAllDayDeduplicatesByInstanceKeyAndExcludesTimed() {
        val allDayA = occ("a", "Holiday", 0, 0, isAllDay = true, key = "all:1")
        val allDayADup = occ("a", "Holiday dup", 0, 0, isAllDay = true, key = "all:1")
        val timed = occ("t", "Standup", 9 * 60, 9 * 60 + 30, isAllDay = false, key = "timed:1")
        val allDayB = occ("b", "Birthday", 0, 0, isAllDay = true, key = "all:2")

        val result = TimeGridLayoutEngine.partitionAllDay(
            listOf(allDayA, timed, allDayADup, allDayB)
        )

        assertEquals(listOf("all:1", "all:2"), result.map { it.instanceKey })
        assertEquals("Holiday", result.first().event.title)
        assertTrue(result.all { it.isAllDay })
    }

    @Test
    fun layoutDayHandlesEmptyAndSingleEvent() {
        assertTrue(
            TimeGridLayoutEngine.layoutDay(baseDate, emptyList(), ZoneOffset.UTC).isEmpty()
        )

        val single = occ("1", "Focus", 9 * 60, 10 * 60)
        val blocks = TimeGridLayoutEngine.layoutDay(baseDate, listOf(single), ZoneOffset.UTC)

        assertEquals(1, blocks.size)
        val block = blocks.single()
        assertEquals(baseDate, block.date)
        assertEquals(540, block.startMinute)
        assertEquals(600, block.endMinute)
        assertEquals(0, block.column)
        assertEquals(1, block.totalColumns)
    }

    @Test
    fun layoutDayBackToBackEventsStayFullWidth() {
        val a = occ("a", "First", 9 * 60, 10 * 60)
        val b = occ("b", "Second", 10 * 60, 11 * 60)

        val blocks = TimeGridLayoutEngine.layoutDay(baseDate, listOf(b, a), ZoneOffset.UTC)

        assertEquals(listOf("a", "b"), blocks.map { it.occurrence.event.id })
        assertEquals(listOf(0, 0), blocks.map { it.column })
        assertEquals(listOf(1, 1), blocks.map { it.totalColumns })
    }

    @Test
    fun layoutDayTwoWayOverlapSplitsIntoTwoColumns() {
        val a = occ("a", "Design", 9 * 60, 10 * 60)
        val b = occ("b", "Review", 9 * 60 + 30, 10 * 60 + 30)

        val blocks = TimeGridLayoutEngine.layoutDay(baseDate, listOf(b, a), ZoneOffset.UTC)

        assertEquals(listOf("a", "b"), blocks.map { it.occurrence.event.id })
        assertEquals(listOf(0, 1), blocks.map { it.column })
        assertEquals(listOf(2, 2), blocks.map { it.totalColumns })
    }

    @Test
    fun layoutDayThreeWayChainOverlapReusesColumnZero() {
        val a = occ("a", "A", 9 * 60, 10 * 60)
        val b = occ("b", "B", 9 * 60 + 30, 11 * 60)
        val c = occ("c", "C", 10 * 60, 11 * 60 + 30)

        val blocks = TimeGridLayoutEngine.layoutDay(baseDate, listOf(c, a, b), ZoneOffset.UTC)
        val byId = blocks.associateBy { it.occurrence.event.id }

        assertEquals(3, blocks.size)
        assertEquals(0, byId.getValue("a").column)
        assertEquals(2, byId.getValue("a").totalColumns)
        assertEquals(1, byId.getValue("b").column)
        assertEquals(2, byId.getValue("b").totalColumns)
        assertEquals(0, byId.getValue("c").column)
        assertEquals(2, byId.getValue("c").totalColumns)
    }

    @Test
    fun layoutDayNestedIntervalsShareSecondColumn() {
        val outer = occ("outer", "Workshop", 9 * 60, 12 * 60)
        val inner1 = occ("i1", "Check-in", 9 * 60 + 30, 10 * 60)
        val inner2 = occ("i2", "Demo", 10 * 60, 10 * 60 + 30)

        val blocks = TimeGridLayoutEngine.layoutDay(
            baseDate,
            listOf(inner2, outer, inner1),
            ZoneOffset.UTC
        )
        val byId = blocks.associateBy { it.occurrence.event.id }

        assertEquals(0, byId.getValue("outer").column)
        assertEquals(2, byId.getValue("outer").totalColumns)
        assertEquals(1, byId.getValue("i1").column)
        assertEquals(2, byId.getValue("i1").totalColumns)
        assertEquals(1, byId.getValue("i2").column)
        assertEquals(2, byId.getValue("i2").totalColumns)
    }

    @Test
    fun layoutDayClipsMidnightCrossingAcrossBothDays() {
        val start = utcMillis(2026, 6, 3, 22, 30)
        val end = utcMillis(2026, 6, 4, 2, 15)
        val overnight = occRaw("night", "Overnight", start, end, baseDate)

        val day1Blocks = TimeGridLayoutEngine.layoutDay(
            LocalDate.of(2026, 6, 3),
            listOf(overnight),
            ZoneOffset.UTC
        )
        assertEquals(1, day1Blocks.size)
        assertEquals(22 * 60 + 30, day1Blocks.single().startMinute)
        assertEquals(TimeGridLayoutEngine.MINUTES_PER_DAY, day1Blocks.single().endMinute)

        val day2Blocks = TimeGridLayoutEngine.layoutDay(
            LocalDate.of(2026, 6, 4),
            listOf(overnight),
            ZoneOffset.UTC
        )
        assertEquals(1, day2Blocks.size)
        assertEquals(0, day2Blocks.single().startMinute)
        assertEquals(2 * 60 + 15, day2Blocks.single().endMinute)

        val day3Blocks = TimeGridLayoutEngine.layoutDay(
            LocalDate.of(2026, 6, 5),
            listOf(overnight),
            ZoneOffset.UTC
        )
        assertTrue(day3Blocks.isEmpty())
    }

    @Test
    fun layoutDayClampsShortAndZeroDurationEventsAndSeparatesVisualCollisions() {
        val short1 = occ("s1", "Ping 1", 10 * 60, 10 * 60 + 5)
        val short2 = occ("s2", "Ping 2", 10 * 60 + 5, 10 * 60 + 10)
        val lateShort = occ("late", "Late", 23 * 60 + 55, 24 * 60)
        val zeroSameDay = occRaw(
            id = "z1",
            title = "Marker",
            startMillis = utcMillis(2026, 6, 3, 12, 0),
            endMillis = utcMillis(2026, 6, 3, 12, 0),
            date = baseDate
        )
        val zeroOtherDay = occRaw(
            id = "z2",
            title = "Other Marker",
            startMillis = utcMillis(2026, 6, 4, 12, 0),
            endMillis = utcMillis(2026, 6, 4, 12, 0),
            date = baseDate.plusDays(1)
        )

        val blocks = TimeGridLayoutEngine.layoutDay(
            baseDate,
            listOf(short1, short2, lateShort, zeroSameDay, zeroOtherDay),
            ZoneOffset.UTC,
            minVisualMinutes = 15
        )
        val byId = blocks.associateBy { it.occurrence.event.id }

        assertEquals(4, blocks.size)
        assertEquals(600, byId.getValue("s1").startMinute)
        assertEquals(615, byId.getValue("s1").endMinute)
        assertEquals(0, byId.getValue("s1").column)
        assertEquals(2, byId.getValue("s1").totalColumns)
        assertEquals(605, byId.getValue("s2").startMinute)
        assertEquals(620, byId.getValue("s2").endMinute)
        assertEquals(1, byId.getValue("s2").column)
        assertEquals(2, byId.getValue("s2").totalColumns)
        assertEquals(720, byId.getValue("z1").startMinute)
        assertEquals(735, byId.getValue("z1").endMinute)
        assertEquals(1435, byId.getValue("late").startMinute)
        assertEquals(1440, byId.getValue("late").endMinute)
    }

    @Test
    fun layoutDaySkipsAllDayAndSortsDeterministically() {
        val allDay = occ("all", "All Day", 0, 1440, isAllDay = true)
        val shortA = occ("id-b", "Alpha", 9 * 60, 10 * 60, key = "k-2")
        val longZ = occ("id-z", "Zulu", 9 * 60, 11 * 60, key = "k-3")
        val shortB = occ("id-a", "Beta", 9 * 60, 10 * 60, key = "k-1")
        val shortAKey1 = occ("id-c", "Alpha", 9 * 60, 10 * 60, key = "k-0")

        val blocks = TimeGridLayoutEngine.layoutDay(
            baseDate,
            listOf(allDay, shortB, shortA, longZ, shortAKey1),
            ZoneOffset.UTC
        )

        assertEquals(
            listOf("k-3", "k-0", "k-2", "k-1"),
            blocks.map { it.occurrence.instanceKey }
        )
        assertTrue(blocks.all { it.totalColumns == 4 })
        assertEquals(listOf(0, 1, 2, 3), blocks.map { it.column })
    }

    @Test
    fun layoutDayHandlesDstSpringForwardAndFallBack() {
        val springDate = LocalDate.of(2026, 3, 29)
        val springStart = ZonedDateTime.of(2026, 3, 29, 3, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val springEnd = ZonedDateTime.of(2026, 3, 29, 4, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val springBlock = TimeGridLayoutEngine.layoutDay(
            springDate,
            listOf(occRaw("sp", "Spring", springStart, springEnd, springDate)),
            berlin
        ).single()
        assertEquals(180, springBlock.startMinute)
        assertEquals(240, springBlock.endMinute)

        // Fall-back day: 02:30+02:00 to 02:15+01:00 is 45 real minutes across repeated hour.
        val fallDate = LocalDate.of(2026, 10, 25)
        val fallStart = ZonedDateTime.ofStrict(
            LocalDateTime.of(2026, 10, 25, 2, 30),
            ZoneOffset.ofHours(2),
            berlin
        ).toInstant().toEpochMilli()
        val fallEnd = ZonedDateTime.ofStrict(
            LocalDateTime.of(2026, 10, 25, 2, 15),
            ZoneOffset.ofHours(1),
            berlin
        ).toInstant().toEpochMilli()
        val fallBlock = TimeGridLayoutEngine.layoutDay(
            fallDate,
            listOf(occRaw("fb", "FallBack", fallStart, fallEnd, fallDate)),
            berlin
        ).single()
        assertEquals(150, fallBlock.startMinute)
        assertEquals(195, fallBlock.endMinute)
    }

    @Test
    fun layoutDayGuaranteesZeroSameColumnOverlapAndIsolatedClusterWidth() {
        val occurrences = listOf(
            occ("a", "A", 9 * 60, 11 * 60),
            occ("b", "B", 9 * 60 + 15, 10 * 60),
            occ("c", "C", 9 * 60 + 30, 10 * 60 + 45),
            occ("d", "D", 9 * 60 + 45, 11 * 60 + 30),
            occ("e", "E", 10 * 60, 10 * 60 + 5),
            occ("f", "F", 10 * 60 + 5, 10 * 60 + 10),
            occ("solo", "Solo", 14 * 60, 15 * 60)
        )

        val blocks = TimeGridLayoutEngine.layoutDay(baseDate, occurrences, ZoneOffset.UTC)
        assertEquals(occurrences.size, blocks.size)

        for (block in blocks) {
            assertTrue("Expected 0 <= startMinute < endMinute <= 1440 for $block",
                block.startMinute in 0 until block.endMinute &&
                    block.endMinute <= TimeGridLayoutEngine.MINUTES_PER_DAY
            )
            assertTrue("Expected 0 <= column < totalColumns for $block",
                block.column in 0 until block.totalColumns
            )
        }

        for (i in blocks.indices) {
            for (j in i + 1 until blocks.size) {
                val first = blocks[i]
                val second = blocks[j]
                if (first.column == second.column) {
                    val disjoint = first.endMinute <= second.startMinute || second.endMinute <= first.startMinute
                    assertTrue(
                        "Blocks sharing column ${first.column} must not overlap: $first vs $second",
                        disjoint
                    )
                }
            }
        }

        val solo = blocks.single { it.occurrence.event.id == "solo" }
        assertEquals(0, solo.column)
        assertEquals(1, solo.totalColumns)
    }

    private fun occ(
        id: String,
        title: String,
        startMinute: Int,
        endMinute: Int,
        isAllDay: Boolean = false,
        key: String = "$id:$baseDate"
    ): ExpandedOccurrence {
        val start = if (startMinute >= 1440) {
            baseDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            utcMillis(baseDate.year, baseDate.monthValue, baseDate.dayOfMonth, startMinute / 60, startMinute % 60)
        }
        val end = if (endMinute >= 1440) {
            baseDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            utcMillis(baseDate.year, baseDate.monthValue, baseDate.dayOfMonth, endMinute / 60, endMinute % 60)
        }
        return occRaw(id, title, start, end, baseDate, isAllDay = isAllDay, key = key)
    }

    private fun occRaw(
        id: String,
        title: String,
        startMillis: Long,
        endMillis: Long,
        date: LocalDate,
        isAllDay: Boolean = false,
        key: String = "$id:$date"
    ): ExpandedOccurrence {
        val event = CalendarEvent(
            id = id,
            uid = "uid-$id",
            calendarId = "local:1",
            title = title,
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = "UTC",
            isAllDay = isAllDay
        )
        return ExpandedOccurrence(
            event = event,
            instanceKey = key,
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            displayDate = date,
            isAllDay = isAllDay,
            isMultiDay = false,
            isContinuation = false
        )
    }

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
}
