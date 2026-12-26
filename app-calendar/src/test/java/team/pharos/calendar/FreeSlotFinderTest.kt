package team.pharos.calendar

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.FreeSlotFinder

class FreeSlotFinderTest {

    private val zone = ZoneId.of("UTC")
    private val baseDate = LocalDate.of(2026, 6, 3)
    private val beforeBaseDayMillis = millis(baseDate.minusDays(1), 8, 0)

    @Test
    fun emptyCalendarReturnsFullDaySlotsForEachDay() {
        val slots = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = 3,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(3, slots.size)
        for (i in 0..2) {
            val expectedDate = baseDate.plusDays(i.toLong())
            assertEquals(expectedDate, slots[i].date)
            assertEquals(millis(expectedDate, 9, 0), slots[i].startEpochMillis)
            assertEquals(millis(expectedDate, 18, 0), slots[i].endEpochMillis)
            assertEquals(540, slots[i].durationMinutes)
        }
    }

    @Test
    fun gapsBetweenBusyEventsAreComputedCorrectly() {
        val occurrences = listOf(
            occurrence(id = "e1", date = baseDate, startHour = 10, startMin = 0, endHour = 11, endMin = 30),
            occurrence(id = "e2", date = baseDate, startHour = 13, startMin = 0, endHour = 14, endMin = 0),
            occurrence(id = "e3", date = baseDate, startHour = 16, startMin = 30, endHour = 19, endMin = 0)
        )

        val slots = FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(3, slots.size)
        assertSlot(slots[0], baseDate, 9, 0, 10, 0, 60)
        assertSlot(slots[1], baseDate, 11, 30, 13, 0, 90)
        assertSlot(slots[2], baseDate, 14, 0, 16, 30, 150)
    }

    @Test
    fun overlappingNestedAndTouchingBusyEventsMergeCleanly() {
        val occurrences = listOf(
            occurrence(id = "e1", date = baseDate, startHour = 9, startMin = 0, endHour = 11, endMin = 0),
            occurrence(id = "e2", date = baseDate, startHour = 10, startMin = 30, endHour = 12, endMin = 0),
            occurrence(id = "e3", date = baseDate, startHour = 10, startMin = 45, endHour = 11, endMin = 15),
            occurrence(id = "e4", date = baseDate, startHour = 12, startMin = 0, endHour = 13, endMin = 0),
            occurrence(id = "e5", date = baseDate, startHour = 12, startMin = 0, endHour = 13, endMin = 0)
        )

        val slots = FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(1, slots.size)
        assertSlot(slots[0], baseDate, 13, 0, 18, 0, 300)
    }

    @Test
    fun allDayEventsAndCompletedTasksAreIgnoredWhileOpenTasksBlockTime() {
        val occurrences = listOf(
            occurrence(
                id = "all-day-occ",
                date = baseDate,
                startHour = 0,
                startMin = 0,
                endHour = 23,
                endMin = 59,
                occAllDay = true,
                eventAllDay = false
            ),
            occurrence(
                id = "all-day-event",
                date = baseDate,
                startHour = 9,
                startMin = 0,
                endHour = 18,
                endMin = 0,
                occAllDay = false,
                eventAllDay = true
            ),
            occurrence(
                id = "done-task",
                date = baseDate,
                startHour = 10,
                startMin = 0,
                endHour = 12,
                endMin = 0,
                isTask = true,
                isCompleted = true
            ),
            occurrence(
                id = "open-task",
                date = baseDate,
                startHour = 14,
                startMin = 0,
                endHour = 15,
                endMin = 0,
                isTask = true,
                isCompleted = false
            )
        )

        val slots = FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(2, slots.size)
        assertSlot(slots[0], baseDate, 9, 0, 14, 0, 300)
        assertSlot(slots[1], baseDate, 15, 0, 18, 0, 180)
    }

    @Test
    fun pastSlotsSkippedOnTodayRoundingUpToNextQuarterHour() {
        val midQuarterNow = millis(baseDate, 10, 7) + 23_000L
        val midQuarterSlots = FreeSlotFinder.findSlots(
            occurrences = listOf(
                occurrence(id = "e1", date = baseDate, startHour = 11, startMin = 0, endHour = 12, endMin = 0)
            ),
            startDate = baseDate,
            daysToSearch = 2,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = midQuarterNow
        )

        assertEquals(3, midQuarterSlots.size)
        assertSlot(midQuarterSlots[0], baseDate, 10, 15, 11, 0, 45)
        assertSlot(midQuarterSlots[1], baseDate, 12, 0, 18, 0, 360)
        assertSlot(midQuarterSlots[2], baseDate.plusDays(1), 9, 0, 18, 0, 540)

        val exactQuarterNow = millis(baseDate, 10, 0)
        val exactQuarterSlots = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = exactQuarterNow
        )

        assertEquals(1, exactQuarterSlots.size)
        assertSlot(exactQuarterSlots[0], baseDate, 10, 0, 18, 0, 480)

        val afterWorkNow = millis(baseDate, 19, 10)
        val afterWorkSlots = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = 2,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = afterWorkNow
        )

        assertEquals(1, afterWorkSlots.size)
        assertSlot(afterWorkSlots[0], baseDate.plusDays(1), 9, 0, 18, 0, 540)
    }

    @Test
    fun maxResultsCapIsRespected() {
        val slots = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = 14,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis,
            maxResults = 4
        )

        assertEquals(4, slots.size)
        assertEquals(baseDate, slots.first().date)
        assertEquals(baseDate.plusDays(3), slots.last().date)

        val zeroCap = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = 5,
            durationMinutes = 30,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis,
            maxResults = 0
        )
        assertTrue(zeroCap.isEmpty())
    }

    @Test
    fun durationMinutesFiltersOutShorterGaps() {
        val occurrences = listOf(
            occurrence(id = "e1", date = baseDate, startHour = 9, startMin = 45, endHour = 10, endMin = 0),
            occurrence(id = "e2", date = baseDate, startHour = 11, startMin = 0, endHour = 11, endMin = 30),
            occurrence(id = "e3", date = baseDate, startHour = 12, startMin = 0, endHour = 17, endMin = 0)
        )

        val sixtyMinSlots = FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 60,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(2, sixtyMinSlots.size)
        assertSlot(sixtyMinSlots[0], baseDate, 10, 0, 11, 0, 60)
        assertSlot(sixtyMinSlots[1], baseDate, 17, 0, 18, 0, 60)

        val ninetyMinSlots = FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 90,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertTrue(ninetyMinSlots.isEmpty())
    }

    @Test
    fun invalidParametersAreSafelyClamped() {
        val invertedHours = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = 0,
            durationMinutes = 5,
            workStartHour = 18,
            workEndHour = 9,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(1, invertedHours.size)
        assertSlot(invertedHours[0], baseDate, 18, 0, 19, 0, 60)

        val outOfBoundsHours = FreeSlotFinder.findSlots(
            occurrences = emptyList(),
            startDate = baseDate,
            daysToSearch = -3,
            durationMinutes = -10,
            workStartHour = 25,
            workEndHour = 30,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(1, outOfBoundsHours.size)
        assertEquals(millis(baseDate, 23, 0), outOfBoundsHours[0].startEpochMillis)
        assertEquals(millis(baseDate.plusDays(1), 0, 0), outOfBoundsHours[0].endEpochMillis)
        assertEquals(60, outOfBoundsHours[0].durationMinutes)

        val tinyGapFilteredByMinDuration = FreeSlotFinder.findSlots(
            occurrences = listOf(
                occurrence(id = "e1", date = baseDate, startHour = 9, startMin = 10, endHour = 18, endMin = 0)
            ),
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 5,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )
        assertTrue(tinyGapFilteredByMinDuration.isEmpty())
    }

    @Test
    fun multiDayTimedOccurrenceClipsToEachDayWindow() {
        val start = millis(baseDate, 15, 0)
        val end = millis(baseDate.plusDays(1), 11, 30)
        val multiDayEvent = CalendarEvent(
            id = "multi",
            uid = "multi",
            calendarId = "local",
            title = "Conference",
            startEpochMillis = start,
            endEpochMillis = end,
            timeZoneId = zone.id
        )
        val occurrence = ExpandedOccurrence(
            event = multiDayEvent,
            instanceKey = "multi-1",
            startEpochMillis = start,
            endEpochMillis = end,
            displayDate = baseDate,
            isAllDay = false,
            isMultiDay = true,
            isContinuation = false
        )

        val slots = FreeSlotFinder.findSlots(
            occurrences = listOf(occurrence),
            startDate = baseDate,
            daysToSearch = 2,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(2, slots.size)
        assertSlot(slots[0], baseDate, 9, 0, 15, 0, 360)
        assertSlot(slots[1], baseDate.plusDays(1), 11, 30, 18, 0, 390)
    }

    @Test
    fun allBusyEventsBlockSlotsRegardlessOfTitleOrMetadata() {
        val alphaBusy = occurrence(
            id = "alpha",
            date = baseDate,
            startHour = 10,
            startMin = 0,
            endHour = 11,
            endMin = 0
        )
        val unrelatedBusy = occurrence(
            id = "dentist",
            date = baseDate,
            startHour = 13,
            startMin = 0,
            endHour = 15,
            endMin = 0
        )
        val privateBusy = occurrence(
            id = "hidden-context",
            date = baseDate,
            startHour = 16,
            startMin = 0,
            endHour = 17,
            endMin = 0
        )
        val allOccurrences = listOf(alphaBusy, unrelatedBusy, privateBusy)

        val slots = FreeSlotFinder.findSlots(
            occurrences = allOccurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(4, slots.size)
        assertSlot(slots[0], baseDate, 9, 0, 10, 0, 60)
        assertSlot(slots[1], baseDate, 11, 0, 13, 0, 120)
        assertSlot(slots[2], baseDate, 15, 0, 16, 0, 60)
        assertSlot(slots[3], baseDate, 17, 0, 18, 0, 60)
        for (slot in slots) {
            for (busy in allOccurrences) {
                assertTrue(
                    "Free slot $slot must not overlap busy occurrence ${busy.event.id}",
                    slot.endEpochMillis <= busy.startEpochMillis || slot.startEpochMillis >= busy.endEpochMillis
                )
            }
        }
    }

    @Test
    fun zeroLengthAndInvertedOccurrencesDoNotBlockFreeSlots() {
        val occurrences = listOf(
            occurrence(id = "zero", date = baseDate, startHour = 10, startMin = 0, endHour = 10, endMin = 0),
            occurrence(id = "inverted", date = baseDate, startHour = 14, startMin = 0, endHour = 13, endMin = 0)
        )

        val slots = FreeSlotFinder.findSlots(
            occurrences = occurrences,
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 30,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertEquals(1, slots.size)
        assertSlot(slots[0], baseDate, 9, 0, 18, 0, 540)
    }

    @Test
    fun fullyBookedWorkWindowReturnsNoSlots() {
        val slots = FreeSlotFinder.findSlots(
            occurrences = listOf(
                occurrence(id = "full-day-block", date = baseDate, startHour = 8, startMin = 0, endHour = 19, endMin = 0)
            ),
            startDate = baseDate,
            daysToSearch = 1,
            durationMinutes = 15,
            workStartHour = 9,
            workEndHour = 18,
            zone = zone,
            nowEpochMillis = beforeBaseDayMillis
        )

        assertTrue(slots.isEmpty())
    }

    private fun occurrence(
        id: String,
        date: LocalDate,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        occAllDay: Boolean = false,
        eventAllDay: Boolean = false,
        isTask: Boolean = false,
        isCompleted: Boolean = false
    ): ExpandedOccurrence {
        val startMillis = millis(date, startHour, startMin)
        val endMillis = millis(date, endHour, endMin)
        val event = CalendarEvent(
            id = id,
            uid = id,
            calendarId = "local",
            title = "Event $id",
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = zone.id,
            isAllDay = eventAllDay,
            isTask = isTask,
            isCompleted = isCompleted
        )
        return ExpandedOccurrence(
            event = event,
            instanceKey = "$id-key",
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            displayDate = date,
            isAllDay = occAllDay,
            isMultiDay = false,
            isContinuation = false
        )
    }

    private fun millis(date: LocalDate, hour: Int, minute: Int): Long {
        return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    }

    private fun assertSlot(
        actual: team.pharos.calendar.core.FreeTimeSlot,
        expectedDate: LocalDate,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        expectedDurationMinutes: Int
    ) {
        assertEquals(expectedDate, actual.date)
        assertEquals(millis(expectedDate, startHour, startMin), actual.startEpochMillis)
        assertEquals(millis(expectedDate, endHour, endMin), actual.endEpochMillis)
        assertEquals(expectedDurationMinutes, actual.durationMinutes)
    }
}
