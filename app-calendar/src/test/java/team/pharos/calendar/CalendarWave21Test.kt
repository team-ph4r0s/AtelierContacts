package team.pharos.calendar

import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.PositionedTimeBlock
import team.pharos.calendar.core.TimeGridMode
import team.pharos.calendar.ui.AGENDA_CONTENT_TYPE_EVENT
import team.pharos.calendar.ui.AGENDA_CONTENT_TYPE_TASK
import team.pharos.calendar.ui.AgendaDaySection
import team.pharos.calendar.ui.AgendaTodayDirection
import team.pharos.calendar.ui.CalendarTopBarOverflowAction
import team.pharos.calendar.ui.PharosCalendarTab
import team.pharos.calendar.ui.TimeGridDragKind
import team.pharos.calendar.ui.agendaDividerKey
import team.pharos.calendar.ui.agendaEmptyKey
import team.pharos.calendar.ui.agendaEventContentType
import team.pharos.calendar.ui.agendaEventRowKey
import team.pharos.calendar.ui.agendaHeaderKey
import team.pharos.calendar.ui.buildAgendaLayoutModel
import team.pharos.calendar.ui.buildAgendaRowKeys
import team.pharos.calendar.ui.buildDeepLinkPrefillEvent
import team.pharos.calendar.ui.buildMonthGridWeeks
import team.pharos.calendar.ui.calendarTopBarOverflowActions
import team.pharos.calendar.ui.formatMonthOccurrenceTimeRange
import team.pharos.calendar.ui.formatMonthShortWeekday
import team.pharos.calendar.ui.formatMonthYearTitle
import team.pharos.calendar.ui.hasUpcomingCalendarEvents
import team.pharos.calendar.ui.humanizeCalendarMessage
import team.pharos.calendar.ui.isCalendarEmptyStateCtaVisible
import team.pharos.calendar.ui.isMonthWeekendDay
import team.pharos.calendar.ui.isoWeekNumberForMonthRow
import team.pharos.calendar.ui.orderedMonthWeekdays
import team.pharos.calendar.ui.resolveAgendaTodayDirection
import team.pharos.calendar.ui.resolveCalendarUpdateOutcome
import team.pharos.calendar.ui.resolveMonthCellMaxBars
import team.pharos.calendar.ui.safeEpochDayToLocalDate
import team.pharos.calendar.ui.shouldShowAgendaHeaderAddAction
import team.pharos.calendar.ui.shouldShowCalendarFab
import team.pharos.calendar.ui.shouldShowInlineDayAddHint
import team.pharos.calendar.ui.shouldShowInlineDayHeaderAddAction
import team.pharos.calendar.ui.sortMonthOccurrencesForDisplay
import team.pharos.calendar.ui.timeGridApplyMoveDrag
import team.pharos.calendar.ui.timeGridApplyResizeDrag
import team.pharos.calendar.ui.timeGridBeginDrag
import team.pharos.calendar.ui.timeGridBuildWeekendMask
import team.pharos.calendar.ui.timeGridComputeRescheduledMillis
import team.pharos.calendar.ui.timeGridFormatDateRangeHeader
import team.pharos.calendar.ui.timeGridFormatMinuteOfDay
import team.pharos.calendar.ui.timeGridFormatMinuteRange
import team.pharos.calendar.ui.timeGridFormatShortWeekday
import team.pharos.calendar.ui.timeGridIsWeekendDay
import team.pharos.calendar.ui.timeGridShiftAnchorDate
import team.pharos.calendar.ui.timeGridSortAllDayOccurrences
import team.pharos.calendar.ui.validateCalendarGitHubReleaseUrl
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.UpdateCheckOutcome

class CalendarWave21Test {

    @Test
    fun allWave21SplitAndTrimmedFiles_existAndStayStrictlyWithin800Loc() {
        val maxLoc = 800
        for (relPath in WAVE21_FILES) {
            val file = resolveSourceFile(relPath)
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue("$relPath must be non-empty", lines.isNotEmpty())
            assertTrue(
                "$relPath has ${lines.size} LOC, exceeding strict <= $maxLoc LOC budget",
                lines.size <= maxLoc
            )
        }
        val agendaLines = resolveSourceFile("ui/AgendaScreen.kt").readLines(Charsets.UTF_8).size
        assertTrue(
            "AgendaScreen.kt has $agendaLines LOC; must be strictly < 800 LOC",
            agendaLines < maxLoc
        )
    }

    @Test
    fun p1Ca2_shouldShowCalendarFab_fullTruthTable() {
        for (tab in PharosCalendarTab.entries) {
            for (isLoading in listOf(false, true)) {
                for (isSearching in listOf(false, true)) {
                    for (hasUpcoming in listOf(false, true)) {
                        for (hasSelectedDay in listOf(false, true)) {
                            for (hasOverlay in listOf(false, true)) {
                                val actual = shouldShowCalendarFab(
                                    activeTab = tab,
                                    isLoading = isLoading,
                                    isSearching = isSearching,
                                    hasUpcomingEvents = hasUpcoming,
                                    hasSelectedDayEvents = hasSelectedDay,
                                    hasActiveOverlay = hasOverlay
                                )
                                val expected = when {
                                    tab == PharosCalendarTab.SETTINGS -> false
                                    hasOverlay -> false
                                    tab == PharosCalendarTab.AGENDA -> when {
                                        hasUpcoming -> true
                                        isLoading -> false
                                        else -> isSearching
                                    }
                                    tab == PharosCalendarTab.MONTH -> hasSelectedDay
                                    tab == PharosCalendarTab.GRID -> true
                                    else -> false
                                }
                                assertEquals(
                                    "FAB mismatch for tab=$tab loading=$isLoading searching=$isSearching " +
                                        "upcoming=$hasUpcoming selectedDay=$hasSelectedDay overlay=$hasOverlay",
                                    expected,
                                    actual
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun p1Ca2_emptyStateCtaVisibility_alignsWithFabDiscipline() {
        assertTrue(
            isCalendarEmptyStateCtaVisible(
                activeTab = PharosCalendarTab.AGENDA,
                isLoading = false,
                isSearching = false,
                hasUpcomingEvents = false
            )
        )
        assertFalse(
            isCalendarEmptyStateCtaVisible(
                activeTab = PharosCalendarTab.AGENDA,
                isLoading = false,
                isSearching = true,
                hasUpcomingEvents = false
            )
        )
        assertFalse(
            isCalendarEmptyStateCtaVisible(
                activeTab = PharosCalendarTab.AGENDA,
                isLoading = true,
                isSearching = false,
                hasUpcomingEvents = false
            )
        )
        assertTrue(
            isCalendarEmptyStateCtaVisible(
                activeTab = PharosCalendarTab.MONTH,
                isLoading = false,
                hasSelectedDayEvents = false
            )
        )
        assertFalse(
            isCalendarEmptyStateCtaVisible(
                activeTab = PharosCalendarTab.MONTH,
                isLoading = false,
                hasSelectedDayEvents = true
            )
        )
        assertFalse(isCalendarEmptyStateCtaVisible(PharosCalendarTab.GRID, isLoading = false))
        assertFalse(isCalendarEmptyStateCtaVisible(PharosCalendarTab.SETTINGS, isLoading = false))
    }

    @Test
    fun p1Ca2_hasUpcomingCalendarEvents_countsTodayAndFutureOnly() {
        val today = LocalDate.of(2026, 6, 15)
        val pastOcc = makeOccurrence("past", today.minusDays(1), 9, 10)
        val todayOcc = makeOccurrence("today", today, 10, 11)
        val futureOcc = makeOccurrence("future", today.plusDays(2), 14, 15)

        assertFalse(hasUpcomingCalendarEvents(emptyMap(), today))
        assertFalse(hasUpcomingCalendarEvents(mapOf(today.minusDays(1) to listOf(pastOcc)), today))
        assertFalse(hasUpcomingCalendarEvents(mapOf(today to emptyList()), today))
        assertTrue(hasUpcomingCalendarEvents(mapOf(today to listOf(todayOcc)), today))
        assertTrue(hasUpcomingCalendarEvents(mapOf(today.plusDays(2) to listOf(futureOcc)), today))
    }

    @Test
    fun p1Ca2_topBarOverflowMenu_replacesCrowdedThreeIconStrip() {
        val expectedScheduleActions = listOf(
            CalendarTopBarOverflowAction.FREE_SLOT_FINDER,
            CalendarTopBarOverflowAction.YEAR_HEATMAP,
            CalendarTopBarOverflowAction.CLOUD_SYNC,
            CalendarTopBarOverflowAction.HELP_GUIDE
        )
        assertEquals(expectedScheduleActions, calendarTopBarOverflowActions(PharosCalendarTab.AGENDA))
        assertEquals(expectedScheduleActions, calendarTopBarOverflowActions(PharosCalendarTab.MONTH))
        assertEquals(expectedScheduleActions, calendarTopBarOverflowActions(PharosCalendarTab.GRID))
        assertTrue(calendarTopBarOverflowActions(PharosCalendarTab.SETTINGS).isEmpty())

        val navSource = resolveSourceFile("ui/PharosCalendarNav.kt").readText(Charsets.UTF_8)
        assertTrue(
            "PharosCalendarNav.kt must gate FAB via shouldShowCalendarFab(",
            navSource.contains("shouldShowCalendarFab(")
        )
        assertTrue(
            "PharosCalendarNav.kt must render CalendarTopBarOverflowMenu",
            navSource.contains("CalendarTopBarOverflowMenu(")
        )
        assertTrue(
            "Overflow menu must use Icons.Rounded.MoreVert",
            navSource.contains("Icons.Rounded.MoreVert")
        )
        assertTrue(
            "Overflow menu must use DropdownMenu and DropdownMenuItem",
            navSource.contains("DropdownMenu(") && navSource.contains("DropdownMenuItem(")
        )

        val topBarBlock = Regex(
            """PharosTopBar\s*\((.*?)floatingActionButton\s*=""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        ).find(navSource)?.groupValues?.get(1)
        assertNotNull("Expected PharosTopBar block in PharosCalendarNav.kt", topBarBlock)
        val actionsText = topBarBlock!!
        assertTrue("Top bar must keep Icons.Rounded.Today", actionsText.contains("Icons.Rounded.Today"))
        assertTrue("Top bar must call CalendarTopBarOverflowMenu", actionsText.contains("CalendarTopBarOverflowMenu"))
        assertFalse(
            "Top bar must not keep crowded standalone Icons.Rounded.Schedule icon button",
            actionsText.contains("Icons.Rounded.Schedule")
        )
        assertFalse(
            "Top bar must not keep crowded standalone Icons.Rounded.GridView icon button",
            actionsText.contains("Icons.Rounded.GridView")
        )
    }

    @Test
    fun p1Ca2_noDuplicateEchoingEmptyStateHintsInMonthOrAgenda() {
        assertTrue(shouldShowInlineDayAddHint(hasInlineCreateButton = false, hasFloatingCreateButton = false))
        assertFalse(shouldShowInlineDayAddHint(hasInlineCreateButton = true, hasFloatingCreateButton = false))
        assertFalse(shouldShowInlineDayAddHint(hasInlineCreateButton = false, hasFloatingCreateButton = true))
        assertFalse(shouldShowInlineDayAddHint(hasInlineCreateButton = true, hasFloatingCreateButton = true))

        assertTrue(shouldShowInlineDayHeaderAddAction(hasEvents = true, hasFloatingCreateButton = false))
        assertFalse(shouldShowInlineDayHeaderAddAction(hasEvents = true, hasFloatingCreateButton = true))
        assertFalse(shouldShowInlineDayHeaderAddAction(hasEvents = false, hasFloatingCreateButton = false))
        assertFalse(shouldShowInlineDayHeaderAddAction(hasEvents = false, hasFloatingCreateButton = true))

        val today = LocalDate.of(2026, 6, 15)
        val emptyToday = AgendaDaySection(date = today, occurrences = emptyList(), isToday = true)
        val busyToday = AgendaDaySection(
            date = today,
            occurrences = listOf(makeOccurrence("evt-1", today, 10, 11)),
            isToday = true
        )
        assertFalse(shouldShowAgendaHeaderAddAction(emptyToday, hasUpcomingEvents = false, isSearching = false))
        assertTrue(shouldShowAgendaHeaderAddAction(emptyToday, hasUpcomingEvents = true, isSearching = false))
        assertTrue(shouldShowAgendaHeaderAddAction(emptyToday, hasUpcomingEvents = false, isSearching = true))
        assertTrue(shouldShowAgendaHeaderAddAction(busyToday, hasUpcomingEvents = true, isSearching = false))

        val checkedFiles = listOf(
            "ui/MonthViewScreen.kt",
            "ui/MonthDayAgendaPane.kt",
            "ui/AgendaScreen.kt"
        )
        for (relPath in checkedFiles) {
            val content = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertFalse(
                "$relPath must not reference removed echoing hint R.string.calendar_month_no_events_hint",
                content.contains("calendar_month_no_events_hint")
            )
            assertFalse(
                "$relPath must not reference removed echoing hint R.string.agenda_no_events_today",
                content.contains("agenda_no_events_today")
            )
            assertFalse(
                "$relPath must not hardcode echoing 'Tap + to add' hint",
                content.contains("Tap + to add", ignoreCase = true)
            )
            assertFalse(
                "$relPath must not hardcode echoing Russian 'Нажмите +' hint",
                content.contains("Нажмите +", ignoreCase = true)
            )
        }
    }

    @Test
    fun monthHelpers_weekdayOrderingGridWeeksSortingAndFormattingWorkOnPureJvm() {
        val mondayFirst = orderedMonthWeekdays(startOnMonday = true)
        assertEquals(DayOfWeek.MONDAY, mondayFirst.first())
        assertEquals(DayOfWeek.SUNDAY, mondayFirst.last())
        assertEquals(7, mondayFirst.toSet().size)

        val sundayFirst = orderedMonthWeekdays(startOnMonday = false)
        assertEquals(DayOfWeek.SUNDAY, sundayFirst.first())
        assertEquals(DayOfWeek.SATURDAY, sundayFirst.last())
        assertEquals(7, sundayFirst.toSet().size)

        assertTrue(isMonthWeekendDay(DayOfWeek.SATURDAY))
        assertTrue(isMonthWeekendDay(DayOfWeek.SUNDAY))
        assertFalse(isMonthWeekendDay(DayOfWeek.MONDAY))
        assertFalse(isMonthWeekendDay(DayOfWeek.FRIDAY))

        val june2026 = YearMonth.of(2026, 6)
        val weeksMon = buildMonthGridWeeks(june2026, startOnMonday = true)
        assertEquals(5, weeksMon.size)
        assertTrue(weeksMon.all { it.size == 7 })
        assertEquals(LocalDate.of(2026, 6, 1), weeksMon.first().first())
        assertEquals(DayOfWeek.MONDAY, weeksMon.first().first().dayOfWeek)
        assertEquals(23, isoWeekNumberForMonthRow(weeksMon.first()))

        val weeksSun = buildMonthGridWeeks(june2026, startOnMonday = false)
        assertEquals(DayOfWeek.SUNDAY, weeksSun.first().first().dayOfWeek)
        assertEquals(LocalDate.of(2026, 5, 31), weeksSun.first().first())

        assertEquals(3, resolveMonthCellMaxBars(62f))
        assertEquals(2, resolveMonthCellMaxBars(48f))
        assertEquals(1, resolveMonthCellMaxBars(47.9f))

        val date = LocalDate.of(2026, 6, 15)
        val timedLate = makeOccurrence("late", date, 14, 15, title = "Review")
        val timedDone = makeOccurrence("done", date, 9, 10, title = "Done", isCompleted = true)
        val allDay = makeOccurrence("allday", date, 0, 24, title = "Holiday", isAllDay = true)
        val timedEarly = makeOccurrence("early", date, 9, 10, title = "Alpha")
        val sorted = sortMonthOccurrencesForDisplay(listOf(timedLate, timedDone, allDay, timedEarly))
        assertEquals(listOf("allday", "early", "late", "done"), sorted.map { it.event.id })

        val ruLocale = Locale.forLanguageTag("ru-RU")
        val enLocale = Locale.US
        assertFalse(formatMonthShortWeekday(DayOfWeek.MONDAY, ruLocale).endsWith("."))
        assertTrue(formatMonthShortWeekday(DayOfWeek.MONDAY, ruLocale).isNotBlank())
        assertTrue(formatMonthYearTitle(june2026, ruLocale).contains("2026"))
        assertTrue(formatMonthYearTitle(june2026, enLocale).contains("2026"))

        val (start24, end24) = formatMonthOccurrenceTimeRange(
            startEpochMillis = timedEarly.startEpochMillis,
            endEpochMillis = timedEarly.endEpochMillis,
            is24Hour = true,
            displayZone = ZoneOffset.UTC,
            locale = enLocale
        )
        assertEquals("09:00", start24)
        assertEquals("10:00", end24)
    }

    @Test
    fun timeGridHelpers_navigationMaskDragRescheduleAndFormattingWorkOnPureJvm() {
        val anchor = LocalDate.of(2026, 6, 15)
        assertEquals(LocalDate.of(2026, 6, 16), timeGridShiftAnchorDate(anchor, TimeGridMode.DAY, 1))
        assertEquals(LocalDate.of(2026, 6, 18), timeGridShiftAnchorDate(anchor, TimeGridMode.THREE_DAY, 1))
        assertEquals(LocalDate.of(2026, 6, 22), timeGridShiftAnchorDate(anchor, TimeGridMode.WORK_WEEK, 1))
        assertEquals(LocalDate.of(2026, 6, 8), timeGridShiftAnchorDate(anchor, TimeGridMode.FULL_WEEK, -1))

        val week = (0L..6L).map { anchor.plusDays(it) } // Mon..Sun
        assertEquals((1 shl 5) or (1 shl 6), timeGridBuildWeekendMask(week, highlightWeekends = true))
        assertEquals(0, timeGridBuildWeekendMask(week, highlightWeekends = false))
        assertTrue(timeGridIsWeekendDay(DayOfWeek.SUNDAY))
        assertFalse(timeGridIsWeekendDay(DayOfWeek.WEDNESDAY))

        val allDayDone = makeOccurrence("z", anchor, 0, 24, title = "Alpha", isAllDay = true, isCompleted = true)
        val allDayB = makeOccurrence("b", anchor, 0, 24, title = "Beta", isAllDay = true)
        val allDayA = makeOccurrence("a", anchor, 0, 24, title = "Alpha", isAllDay = true)
        assertEquals(
            listOf("a", "b", "z"),
            timeGridSortAllDayOccurrences(listOf(allDayDone, allDayB, allDayA)).map { it.event.id }
        )

        val occ = makeOccurrence("move-1", anchor, 10, 11, title = "Sync")
        val block = PositionedTimeBlock(
            occurrence = occ,
            date = anchor,
            startMinute = 600,
            endMinute = 660,
            column = 0,
            totalColumns = 1
        )
        val startDrag = timeGridBeginDrag(block, TimeGridDragKind.MOVE)
        assertNull(timeGridApplyMoveDrag(startDrag, 10f, 10f, emptyList(), 100f, 60f))
        assertNull(timeGridApplyMoveDrag(startDrag, 10f, 10f, week, 0f, 60f))

        val moved = timeGridApplyMoveDrag(startDrag, dx = 100f, dy = 30f, dates = week, colWidthPx = 100f, hourHeightPx = 60f)
        assertNotNull(moved)
        assertEquals(anchor.plusDays(1), moved!!.currentDate)
        assertEquals(630, moved.currentStartMinute)
        assertEquals(690, moved.currentEndMinute)

        val resizeDrag = timeGridBeginDrag(block, TimeGridDragKind.RESIZE_END)
        assertNull(timeGridApplyResizeDrag(resizeDrag, 10f, 0f))
        val resized = timeGridApplyResizeDrag(resizeDrag, dy = 45f, hourHeightPx = 60f)
        assertNotNull(resized)
        assertEquals(705, resized!!.currentEndMinute)

        val (movedStartMs, movedEndMs) = timeGridComputeRescheduledMillis(
            event = occ.event,
            originDate = anchor,
            originStartMinute = 600,
            newDate = anchor.plusDays(1),
            newStartMinute = 630,
            newEndMinute = 690,
            isResize = false,
            displayZone = ZoneOffset.UTC
        )
        assertEquals(60L * 60_000L, movedEndMs - movedStartMs)

        val (resizedStartMs, resizedEndMs) = timeGridComputeRescheduledMillis(
            event = occ.event,
            originDate = anchor,
            originStartMinute = 600,
            newDate = anchor,
            newStartMinute = 600,
            newEndMinute = 705,
            isResize = true,
            displayZone = ZoneOffset.UTC
        )
        assertEquals(occ.event.startEpochMillis, resizedStartMs)
        assertEquals(105L * 60_000L, resizedEndMs - resizedStartMs)

        val ruLocale = Locale.forLanguageTag("ru-RU")
        assertTrue(timeGridFormatShortWeekday(DayOfWeek.MONDAY, ruLocale).isNotBlank())
        assertEquals("", timeGridFormatDateRangeHeader(emptyList(), Locale.US))
        assertTrue(timeGridFormatDateRangeHeader(listOf(anchor), Locale.US).contains("2026"))
        assertTrue(timeGridFormatDateRangeHeader(listOf(anchor, anchor.plusDays(4)), Locale.US).contains("15–19"))
        assertTrue(
            timeGridFormatDateRangeHeader(
                listOf(LocalDate.of(2026, 6, 29), LocalDate.of(2026, 7, 5)),
                Locale.US
            ).contains("2026")
        )
        assertTrue(
            timeGridFormatDateRangeHeader(
                listOf(LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 4)),
                Locale.US
            ).contains("2027")
        )
        assertEquals("09:00", timeGridFormatMinuteOfDay(540, is24Hour = true, locale = Locale.US))
        assertEquals("09:00–10:30", timeGridFormatMinuteRange(540, 630, is24Hour = true, locale = Locale.US))
    }

    @Test
    fun agendaHelpers_keysContentTypesLayoutAndTodayDirectionWorkOnPureJvm() {
        val today = LocalDate.of(2026, 6, 15)
        val tomorrow = today.plusDays(1)
        val yesterday = today.minusDays(1)

        assertEquals("header_2026-06-15", agendaHeaderKey(today))
        assertEquals("empty_2026-06-15", agendaEmptyKey(today))
        assertEquals("divider_after_2026-06-15", agendaDividerKey(today))

        val eventOcc = makeOccurrence("e1", today, 10, 11, title = "Standup", isTask = false)
        val dupOcc = makeOccurrence("e1", today, 10, 11, title = "Standup", isTask = false)
        val taskOcc = makeOccurrence("t1", tomorrow, 11, 12, title = "Submit report", isTask = true)
        val pastOcc = makeOccurrence("p1", yesterday, 8, 9, title = "Retro", location = "Room B")

        assertEquals(AGENDA_CONTENT_TYPE_EVENT, agendaEventContentType(eventOcc))
        assertEquals(AGENDA_CONTENT_TYPE_TASK, agendaEventContentType(taskOcc))

        val keys = buildAgendaRowKeys(today, listOf(eventOcc, dupOcc))
        assertEquals(2, keys.toSet().size)
        assertEquals(agendaEventRowKey(today, eventOcc, 0), keys[0])
        assertEquals(agendaEventRowKey(today, dupOcc, 1), keys[1])

        val emptyModel = buildAgendaLayoutModel(emptyMap(), normalizedQuery = "", today = today, locale = Locale.US)
        assertEquals(1, emptyModel.sections.size)
        assertTrue(emptyModel.sections.first().isToday)
        assertEquals(0, emptyModel.todayHeaderIndex)
        assertEquals(1, emptyModel.todaySectionEndIndex)
        assertFalse(emptyModel.hasUpcomingEvents)
        assertEquals(0, emptyModel.totalFilteredEvents)

        val fullModel = buildAgendaLayoutModel(
            occurrencesByDate = mapOf(
                yesterday to listOf(pastOcc),
                tomorrow to listOf(taskOcc)
            ),
            normalizedQuery = "",
            today = today,
            locale = Locale.US
        )
        assertEquals(listOf(yesterday, today, tomorrow), fullModel.sections.map { it.date })
        assertTrue(fullModel.hasUpcomingEvents)
        assertEquals(2, fullModel.totalFilteredEvents)
        // yesterday: header(0), row(1), divider(2); today: header(3), empty(4), divider(5); tomorrow: header(6), row(7)
        assertEquals(3, fullModel.todayHeaderIndex)
        assertEquals(4, fullModel.todaySectionEndIndex)

        val searchModel = buildAgendaLayoutModel(
            occurrencesByDate = mapOf(yesterday to listOf(pastOcc), tomorrow to listOf(taskOcc)),
            normalizedQuery = "room b",
            today = today,
            locale = Locale.US
        )
        assertEquals(1, searchModel.sections.size)
        assertEquals(yesterday, searchModel.sections.first().date)
        assertEquals(-1, searchModel.todayHeaderIndex)

        assertEquals(AgendaTodayDirection.VISIBLE, resolveAgendaTodayDirection(0, 4, 3, 4))
        assertEquals(AgendaTodayDirection.VISIBLE, resolveAgendaTodayDirection(4, 7, 3, 4))
        assertEquals(AgendaTodayDirection.ABOVE, resolveAgendaTodayDirection(5, 7, 3, 4))
        assertEquals(AgendaTodayDirection.BELOW, resolveAgendaTodayDirection(0, 2, 3, 4))
        assertEquals(AgendaTodayDirection.VISIBLE, resolveAgendaTodayDirection(0, 2, -1, -1))
    }

    @Test
    fun navHelpers_releaseUrlValidationDeepLinksHumanizerAndUpdateOutcomes() {
        val validUrl = "https://github.com/team-ph4r0s/PharosCalendar/releases/tag/v2.0.0"
        assertEquals(validUrl, validateCalendarGitHubReleaseUrl("  $validUrl  "))
        assertNull(validateCalendarGitHubReleaseUrl(""))
        assertNull(validateCalendarGitHubReleaseUrl("http://github.com/team-ph4r0s/PharosCalendar/releases"))
        assertNull(validateCalendarGitHubReleaseUrl("https://evil.example/team-ph4r0s/PharosCalendar/releases"))
        assertNull(validateCalendarGitHubReleaseUrl("https://user@github.com/team-ph4r0s/PharosCalendar/releases"))
        assertNull(validateCalendarGitHubReleaseUrl("https://github.com:8443/team-ph4r0s/PharosCalendar/releases"))
        assertNull(validateCalendarGitHubReleaseUrl("https://github.com/team-ph4r0s/PharosCalendar/../other"))
        assertNull(validateCalendarGitHubReleaseUrl("https://github.com/team-ph4r0s/PharosCalendar/%2e%2e/other"))
        assertNull(validateCalendarGitHubReleaseUrl("https://github.com/team-ph4r0s/PharosCalendar/releases\\x"))

        assertEquals(LocalDate.of(2026, 6, 15), safeEpochDayToLocalDate(LocalDate.of(2026, 6, 15).toEpochDay()))
        assertEquals(1970, safeEpochDayToLocalDate(LocalDate.of(1800, 3, 10).toEpochDay())?.year)
        assertEquals(2100, safeEpochDayToLocalDate(LocalDate.of(2500, 3, 10).toEpochDay())?.year)
        assertNull(safeEpochDayToLocalDate(Long.MAX_VALUE))

        val localCal = CalendarDescriptor(
            id = "local:7",
            name = "Personal",
            colorArgb = 0xFF112233.toInt(),
            source = CalendarSource.LOCAL,
            isWritable = true,
            isVisible = true,
            isDefault = true,
            localId = 7L
        )
        val targetDate = LocalDate.of(2026, 6, 20)
        assertNull(buildDeepLinkPrefillEvent("   ", targetDate, listOf(localCal), 15, ZoneOffset.UTC, nowHour = 10))
        val prefill = buildDeepLinkPrefillEvent("  Call dentist  ", targetDate, listOf(localCal), 15, ZoneOffset.UTC, nowHour = 23)
        assertNotNull(prefill)
        assertEquals("Call dentist", prefill!!.title)
        assertEquals("local:7", prefill.calendarId)
        assertEquals(15, prefill.reminderMinutes)
        assertEquals(
            ZonedDateTime.of(2026, 6, 20, 9, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli(),
            prefill.startEpochMillis
        )
        assertEquals(60L * 60_000L, prefill.endEpochMillis - prefill.startEpochMillis)

        val ru = Locale.forLanguageTag("ru-RU")
        val en = Locale.US
        val cleanedRu = humanizeCalendarMessage("Ошибка SAF и OAuth для E2EE PBKDF2 AES-256-GCM WebDAV", false, ru)
        for (jargon in listOf("SAF", "OAuth", "E2EE", "PBKDF2", "AES-256-GCM", "WebDAV")) {
            assertFalse("humanizeCalendarMessage must strip $jargon", cleanedRu.contains(jargon, ignoreCase = true))
        }
        assertEquals(
            "Зашифрованная копия сохранена (записей: 12)",
            humanizeCalendarMessage("Резервная копия сохранена (объектов: 12)", false, ru)
        )
        assertEquals(
            "Sync completed (5 entries, 2 conflicts)",
            humanizeCalendarMessage("Sync completed (5 items, 2 conflicts)", false, en)
        )
        assertTrue(
            humanizeCalendarMessage("Cloud login is disabled в этой сборке", true, ru)
                .contains("офлайн-версии")
        )
        val rateLimitedEn = humanizeCalendarMessage("HTTP 429 Too Many Requests", false, en)
        assertFalse("humanizeCalendarMessage must not expose raw HTTP status", rateLimitedEn.contains("429"))
        assertTrue(rateLimitedEn.isNotBlank())

        val release = GitHubReleaseInfo(
            tagName = "v2.5.0",
            versionName = "2.5.0",
            title = "Release 2.5.0",
            htmlUrl = validUrl,
            publishedAtIso = "2026-06-15T10:00:00Z",
            sanitizedChangelog = "Fixes"
        )
        val dismissedUi = resolveCalendarUpdateOutcome(
            outcome = UpdateCheckOutcome.UpdateAvailable(release),
            force = false,
            dismissedTag = "v2.5.0",
            locale = en
        )
        assertNull(dismissedUi.releaseToPrompt)
        assertTrue(dismissedUi.statusMessage.orEmpty().contains("2.5.0"))

        val forcedUi = resolveCalendarUpdateOutcome(
            outcome = UpdateCheckOutcome.UpdateAvailable(release),
            force = true,
            dismissedTag = "v2.5.0",
            locale = en
        )
        assertEquals(release, forcedUi.releaseToPrompt)

        val upToDateForced = resolveCalendarUpdateOutcome(
            outcome = UpdateCheckOutcome.UpToDate(currentVersion = "2.5.0", latestTag = "v2.5.0"),
            force = true,
            dismissedTag = null,
            locale = en
        )
        assertNotNull(upToDateForced.noticeMessage)
        val offlineOutcome = resolveCalendarUpdateOutcome(
            outcome = UpdateCheckOutcome.DisabledInOfflineEdition,
            force = false,
            dismissedTag = null,
            locale = en
        )
        assertTrue(offlineOutcome.statusMessage.orEmpty().contains("offline", ignoreCase = true))
    }

    @Test
    fun staticGuards_lazyColumnKeysTouchTargetsCanvasHygieneAndZeroEmojisOrAiTraces() {
        // Stable LazyColumn keys + contentType in AgendaScreen.kt and MonthDayAgendaPane.kt
        val agendaSrc = resolveSourceFile("ui/AgendaScreen.kt").readText(Charsets.UTF_8)
        assertTrue(agendaSrc.contains("stickyHeader(key = agendaHeaderKey("))
        assertTrue(agendaSrc.contains("contentType = AGENDA_CONTENT_TYPE_HEADER"))
        assertTrue(agendaSrc.contains("key = agendaEmptyKey("))
        assertTrue(agendaSrc.contains("key = { index, _ -> section.rowKeys[index] }"))
        assertTrue(agendaSrc.contains("contentType = { _, occurrence -> agendaEventContentType(occurrence) }"))
        assertTrue(agendaSrc.contains("key = agendaDividerKey("))
        assertTrue(agendaSrc.contains("contentType = AGENDA_CONTENT_TYPE_DIVIDER"))

        val monthPaneSrc = resolveSourceFile("ui/MonthDayAgendaPane.kt").readText(Charsets.UTF_8)
        assertTrue(monthPaneSrc.contains("key = { _, occ -> occ.instanceKey }"))
        assertTrue(monthPaneSrc.contains("contentType = { _, occ ->"))

        // TimeGridCanvas performance & keying guards
        val canvasSrc = resolveSourceFile("ui/TimeGridCanvas.kt").readText(Charsets.UTF_8)
        assertTrue("TimeGridCanvas.kt must key event blocks", canvasSrc.contains("key("))
        assertFalse(
            "TimeGridCanvas.kt must reuse lazy TimeGridHalfHourDashEffect instead of allocating dashPathEffect per frame",
            canvasSrc.contains("PathEffect.dashPathEffect(")
        )

        // >= 48.dp touch target references in interactive UI files
        val interactiveFiles = listOf(
            "ui/MonthViewScreen.kt",
            "ui/MonthDayAgendaPane.kt",
            "ui/TimeGridChrome.kt",
            "ui/AgendaScreen.kt",
            "ui/PharosCalendarNav.kt"
        )
        for (relPath in interactiveFiles) {
            val content = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertTrue(
                "$relPath must reference PharosSpacing.minTouchTarget or 48.dp for touch targets",
                content.contains("PharosSpacing.minTouchTarget") || content.contains("48.dp")
            )
        }

        // Zero emojis and zero AI traces across all 9 Wave 21 files
        val aiTokens = listOf("cl" + "aude", "anth" + "ropic", "chat" + "gpt", "open" + "ai", "cop" + "ilot")
        val aiRegex = Regex("\\b(${aiTokens.joinToString("|")})\\b", RegexOption.IGNORE_CASE)
        val jargonRegex = Regex("""\b(E2EE|PBKDF2|AES-256-GCM)\b""", RegexOption.IGNORE_CASE)

        for (relPath in WAVE21_FILES) {
            val content = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertFalse("$relPath must contain zero AI traces", aiRegex.containsMatchIn(content))
            assertFalse("$relPath must contain zero emojis", containsEmojiCodePoint(content))
            assertFalse(
                "$relPath must not contain user-facing cryptographic jargon",
                jargonRegex.containsMatchIn(content)
            )
        }

        val navHelpersSrc = resolveSourceFile("ui/CalendarNavHelpers.kt").readText(Charsets.UTF_8)
        assertTrue(
            "CalendarNavHelpers.kt must delegate message formatting to SyncErrorFormatter",
            navHelpersSrc.contains("SyncErrorFormatter.formatSyncMessage(")
        )
        assertFalse(
            "CalendarNavHelpers.kt must retire duplicate LEGACY_JARGON_TERM_REGEX scrubber",
            navHelpersSrc.contains("LEGACY_JARGON_TERM_REGEX") ||
                navHelpersSrc.contains("LEGACY_VAULT_") ||
                navHelpersSrc.contains("LEGACY_SYNC_")
        )
    }

    private fun makeOccurrence(
        id: String,
        date: LocalDate,
        startHour: Int,
        endHour: Int,
        title: String = "Event $id",
        location: String = "",
        isAllDay: Boolean = false,
        isTask: Boolean = false,
        isCompleted: Boolean = false
    ): ExpandedOccurrence {
        val startMillis = ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, startHour, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val endMillis = if (endHour >= 24) {
            ZonedDateTime.of(date.plusDays(1).year, date.plusDays(1).monthValue, date.plusDays(1).dayOfMonth, 0, 0, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        } else {
            ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, endHour, 0, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        val event = CalendarEvent(
            id = id,
            uid = "$id@pharos.local",
            calendarId = "local:1",
            title = title,
            location = location,
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = "UTC",
            isAllDay = isAllDay,
            isTask = isTask,
            isCompleted = isCompleted,
            source = CalendarSource.LOCAL
        )
        return ExpandedOccurrence(
            event = event,
            instanceKey = "$id@$startMillis:$date",
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            displayDate = date,
            isAllDay = isAllDay,
            isMultiDay = false,
            isContinuation = false
        )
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

    private companion object {
        val WAVE21_FILES = listOf(
            "ui/MonthViewScreen.kt",
            "ui/MonthDayAgendaPane.kt",
            "ui/TimeGridScreen.kt",
            "ui/TimeGridChrome.kt",
            "ui/TimeGridCanvas.kt",
            "ui/AgendaScreen.kt",
            "ui/PharosCalendarNav.kt",
            "ui/CalendarNavOverlays.kt",
            "ui/CalendarNavHelpers.kt"
        )
    }
}
