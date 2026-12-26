package team.pharos.calendar

import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.expandAll
import team.pharos.calendar.core.expandEvent
import team.pharos.calendar.ui.CalendarPreferences
import team.pharos.calendar.ui.CalendarUiState
import team.pharos.calendar.ui.PharosCalendarTab

class CalendarPerformanceAndTabTest {

    @Test
    fun pharosCalendarNav_usesPharosTabContainer() {
        val navFile = resolveSourceFile("ui/PharosCalendarNav.kt")
        val sanitized = stripCommentsAndStrings(navFile.readText(Charsets.UTF_8))

        assertTrue(
            "PharosCalendarNav.kt must call PharosTabContainer for animated tab transitions and state retention",
            Regex("""\bPharosTabContainer\s*\(""").containsMatchIn(sanitized)
        )
    }

    @Test
    fun calendarUiState_defaultsMatchExpectedInitialState() {
        val state = CalendarUiState()

        assertEquals(PharosCalendarTab.MONTH, state.activeTab)
        assertTrue(state.calendars.isEmpty())
        assertTrue(state.allEvents.isEmpty())
        assertTrue(state.expandedOccurrences.isEmpty())
        assertTrue(state.occurrencesByDate.isEmpty())
        assertTrue(state.filteredAgendaEvents.isEmpty())
        assertTrue(state.searchResults.isEmpty())
        assertTrue(state.templates.isEmpty())
        assertEquals("", state.searchQuery)
        assertEquals(CalendarPreferences(), state.preferences)
        assertFalse(state.isLoading)
        assertFalse(state.hasCalendarPermission)
        assertFalse(state.hasContactsPermission)
        assertTrue(state.syncConflicts.isEmpty())
        assertNull(state.pendingSnackbarMessage)
    }

    @Test
    fun calendarUiState_immutableTabSwitchPreservesOriginalAndState() {
        assertEquals(
            listOf(
                PharosCalendarTab.AGENDA,
                PharosCalendarTab.MONTH,
                PharosCalendarTab.GRID,
                PharosCalendarTab.SETTINGS
            ),
            PharosCalendarTab.entries
        )

        val anchorDate = LocalDate.of(2026, 6, 15)
        val anchorMonth = YearMonth.of(2026, 6)
        val calendar = CalendarDescriptor(
            id = "local:1",
            name = "Personal",
            colorArgb = 0xFF0F766E.toInt(),
            source = CalendarSource.LOCAL,
            isWritable = true,
            isVisible = true,
            isDefault = true,
            localId = 1L
        )
        val startMillis = ZonedDateTime.of(2026, 6, 15, 10, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val event = CalendarEvent(
            id = "evt-1",
            uid = "evt-1@pharos.local",
            calendarId = calendar.id,
            title = "Design review",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 60L * 60_000L,
            timeZoneId = "UTC",
            source = CalendarSource.LOCAL
        )
        val occurrence = ExpandedOccurrence(
            event = event,
            instanceKey = "evt-1@$startMillis:$anchorDate",
            startEpochMillis = startMillis,
            endEpochMillis = event.endEpochMillis,
            displayDate = anchorDate,
            isAllDay = false,
            isMultiDay = false,
            isContinuation = false
        )
        val prefs = CalendarPreferences(
            startOnMonday = false,
            showWeekNumbers = false,
            highlightWeekends = true,
            showBirthdays = false,
            showSystemCalendars = true,
            defaultReminderMinutes = 30
        )

        val initial = CalendarUiState(
            activeTab = PharosCalendarTab.AGENDA,
            selectedDate = anchorDate,
            displayedMonth = anchorMonth,
            displayedYear = 2026,
            calendars = listOf(calendar),
            allEvents = listOf(event),
            expandedOccurrences = listOf(occurrence),
            occurrencesByDate = mapOf(anchorDate to listOf(occurrence)),
            filteredAgendaEvents = listOf(event),
            searchResults = listOf(occurrence),
            searchQuery = "Design",
            preferences = prefs,
            isLoading = true,
            hasCalendarPermission = true,
            hasContactsPermission = true,
            pendingSnackbarMessage = "Saved"
        )

        val switchedStates = PharosCalendarTab.entries.map { tab ->
            initial.copy(activeTab = tab)
        }

        assertEquals(PharosCalendarTab.AGENDA, initial.activeTab)
        for ((index, tab) in PharosCalendarTab.entries.withIndex()) {
            val next = switchedStates[index]
            assertEquals(tab, next.activeTab)
            assertEquals(anchorDate, next.selectedDate)
            assertEquals(anchorMonth, next.displayedMonth)
            assertEquals(2026, next.displayedYear)
            assertEquals(listOf(calendar), next.calendars)
            assertEquals(listOf(event), next.allEvents)
            assertEquals(listOf(occurrence), next.expandedOccurrences)
            assertEquals(mapOf(anchorDate to listOf(occurrence)), next.occurrencesByDate)
            assertEquals(listOf(event), next.filteredAgendaEvents)
            assertEquals(listOf(occurrence), next.searchResults)
            assertEquals("Design", next.searchQuery)
            assertEquals(prefs, next.preferences)
            assertTrue(next.isLoading)
            assertTrue(next.hasCalendarPermission)
            assertTrue(next.hasContactsPermission)
            assertEquals("Saved", next.pendingSnackbarMessage)
            assertEquals(initial.copy(activeTab = tab), next)
        }
    }

    @Test
    fun recurrenceEngine_expansionIsDeterministicAcrossRepeatedCalls() {
        val berlin = ZoneId.of("Europe/Berlin")
        val dailyStart = ZonedDateTime.of(2026, 5, 1, 9, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val weeklyStart = ZonedDateTime.of(2026, 5, 4, 14, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val excludedWeekly = ZonedDateTime.of(2026, 5, 6, 14, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val extraWeekly = ZonedDateTime.of(2026, 5, 16, 14, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val monthlyStart = ZonedDateTime.of(2026, 5, 11, 11, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val dstStart = ZonedDateTime.of(2026, 3, 28, 10, 0, 0, 0, berlin)
            .toInstant()
            .toEpochMilli()

        val events = listOf(
            CalendarEvent(
                id = "daily-1",
                uid = "uid-daily-1",
                calendarId = "local:1",
                title = "Standup",
                startEpochMillis = dailyStart,
                endEpochMillis = dailyStart + 30L * 60_000L,
                timeZoneId = "UTC",
                rrule = "FREQ=DAILY;INTERVAL=2;COUNT=6"
            ),
            CalendarEvent(
                id = "weekly-1",
                uid = "uid-weekly-1",
                calendarId = "local:1",
                title = "Sync",
                startEpochMillis = weeklyStart,
                endEpochMillis = weeklyStart + 60L * 60_000L,
                timeZoneId = "UTC",
                rrule = "FREQ=WEEKLY;BYDAY=MO,WE,FR",
                exdates = listOf(excludedWeekly),
                rdates = listOf(extraWeekly)
            ),
            CalendarEvent(
                id = "monthly-1",
                uid = "uid-monthly-1",
                calendarId = "local:1",
                title = "Monthly review",
                startEpochMillis = monthlyStart,
                endEpochMillis = monthlyStart + 60L * 60_000L,
                timeZoneId = "UTC",
                rrule = "FREQ=MONTHLY;BYDAY=2MO"
            ),
            CalendarEvent(
                id = "dst-1",
                uid = "uid-dst-1",
                calendarId = "local:1",
                title = "Briefing",
                startEpochMillis = dstStart,
                endEpochMillis = dstStart + 45L * 60_000L,
                timeZoneId = "Europe/Berlin",
                rrule = "FREQ=DAILY;COUNT=4"
            )
        )

        val windowStart = LocalDate.of(2026, 3, 27)
        val windowEnd = LocalDate.of(2026, 6, 30)

        val baselineAll = expandAll(events, windowStart, windowEnd, ZoneOffset.UTC)
        assertTrue("Expected expanded occurrences to be non-empty", baselineAll.isNotEmpty())
        assertEquals(
            "Occurrence instanceKeys must be unique across expansion",
            baselineAll.size,
            baselineAll.map { it.instanceKey }.toSet().size
        )

        repeat(5) { attempt ->
            val repeatedAll = expandAll(events, windowStart, windowEnd, ZoneOffset.UTC)
            assertEquals("expandAll drifted on attempt $attempt", baselineAll, repeatedAll)

            for (event in events) {
                val zone = if (event.timeZoneId == "Europe/Berlin") berlin else ZoneOffset.UTC
                val firstSingle = expandEvent(event, windowStart, windowEnd, zone)
                val secondSingle = expandEvent(event, windowStart, windowEnd, zone)
                assertEquals(
                    "expandEvent drifted for ${event.id} on attempt $attempt",
                    firstSingle,
                    secondSingle
                )
            }
        }
    }

    @Test
    fun recurrenceEngine_invertedWindowReturnsEmptyListDeterministically() {
        val startMillis = ZonedDateTime.of(2026, 5, 1, 9, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val event = CalendarEvent(
            id = "inv-1",
            uid = "uid-inv-1",
            calendarId = "local:1",
            title = "Single",
            startEpochMillis = startMillis,
            endEpochMillis = startMillis + 30L * 60_000L,
            timeZoneId = "UTC",
            rrule = "FREQ=DAILY;COUNT=5"
        )
        val start = LocalDate.of(2026, 5, 10)
        val end = LocalDate.of(2026, 5, 1)

        assertTrue(expandEvent(event, start, end, ZoneOffset.UTC).isEmpty())
        assertTrue(expandAll(listOf(event), start, end, ZoneOffset.UTC).isEmpty())
    }

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/calendar/$relativeUnderPackage"),
            File("app-calendar/src/main/java/team/pharos/calendar/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }

                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (cur == '\n') '\n' else ' ')
                            i++
                        }
                    }
                }

                source.startsWith("\"\"\"", i) -> {
                    out.append("   ")
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(if (source[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < source.length) {
                        out.append("   ")
                        i += 3
                    }
                }

                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (source[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
