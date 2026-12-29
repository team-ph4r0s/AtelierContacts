package team.pharos.calendar

import androidx.compose.ui.graphics.Color
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.NaturalLanguageEventParser
import team.pharos.calendar.core.ParsedRRule
import team.pharos.calendar.core.QuickEntryChipKind
import team.pharos.calendar.core.RRuleFreq
import team.pharos.calendar.core.parseRRule
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.calendar.ui.CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB
import team.pharos.calendar.ui.CALENDAR_MANAGER_MAX_NAME_LENGTH
import team.pharos.calendar.ui.CalendarManagerCardSlot
import team.pharos.calendar.ui.EVENT_EDITOR_REMINDER_OFFSETS
import team.pharos.calendar.ui.EventDetailPrimaryAction
import team.pharos.calendar.ui.EventDetailReminderSpec
import team.pharos.calendar.ui.EventDetailReminderUnit
import team.pharos.calendar.ui.EventDetailSchedule
import team.pharos.calendar.ui.EventEditorScheduleState
import team.pharos.calendar.ui.EventEditorSnapshot
import team.pharos.calendar.ui.QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_ID
import team.pharos.calendar.ui.QUICK_ENTRY_MIN_TEMPLATE_DURATION_MINUTES
import team.pharos.calendar.ui.QUICK_ENTRY_SUBMIT_DEBOUNCE_MS
import team.pharos.calendar.ui.RECURRENCE_RULE_DAILY
import team.pharos.calendar.ui.RECURRENCE_RULE_WEEKDAYS
import team.pharos.calendar.ui.RECURRENCE_RULE_WEEKLY
import team.pharos.calendar.ui.RecurrenceEndMode
import team.pharos.calendar.ui.calendarManagerBuildRowKeys
import team.pharos.calendar.ui.calendarManagerCanDeleteLocalCalendar
import team.pharos.calendar.ui.calendarManagerCardSlot
import team.pharos.calendar.ui.calendarManagerFindColorSwatch
import team.pharos.calendar.ui.calendarManagerNormalizeSubmittedName
import team.pharos.calendar.ui.calendarManagerPartition
import team.pharos.calendar.ui.calendarManagerResolveColor
import team.pharos.calendar.ui.calendarManagerResolveInitialEditorColor
import team.pharos.calendar.ui.calendarManagerSanitizeNameInput
import team.pharos.calendar.ui.eventDetailBuildNoteBody
import team.pharos.calendar.ui.eventDetailBuildShareSummary
import team.pharos.calendar.ui.eventDetailClassifyReminder
import team.pharos.calendar.ui.eventDetailCleanAttendees
import team.pharos.calendar.ui.eventDetailFormatRecurrenceSummary
import team.pharos.calendar.ui.eventDetailFormatSchedule
import team.pharos.calendar.ui.eventDetailHasOpaqueAlpha
import team.pharos.calendar.ui.eventDetailPrimaryActions
import team.pharos.calendar.ui.eventDetailResolveZoneId
import team.pharos.calendar.ui.eventDetailSanitizeIcsFileName
import team.pharos.calendar.ui.eventDetailShouldShowReminderRow
import team.pharos.calendar.ui.eventDetailShouldStackActionsVertically
import team.pharos.calendar.ui.eventDetailSourceLabelResId
import team.pharos.calendar.ui.eventEditorAppendAttendee
import team.pharos.calendar.ui.eventEditorApplyEndChange
import team.pharos.calendar.ui.eventEditorApplyStartChange
import team.pharos.calendar.ui.eventEditorBuildCalendarEvent
import team.pharos.calendar.ui.eventEditorCanSubmitSave
import team.pharos.calendar.ui.eventEditorComputeInitialSchedule
import team.pharos.calendar.ui.eventEditorHasUnsavedChanges
import team.pharos.calendar.ui.eventEditorReminderOptions
import team.pharos.calendar.ui.eventEditorResolveDisplayCalendars
import team.pharos.calendar.ui.eventEditorToggleAllDay
import team.pharos.calendar.ui.quickEntryApplyTemplateOverrides
import team.pharos.calendar.ui.quickEntryApplyTypeOverride
import team.pharos.calendar.ui.quickEntryBuildCalendarEvent
import team.pharos.calendar.ui.quickEntryBuildTemplateEntity
import team.pharos.calendar.ui.quickEntryCanTriggerAction
import team.pharos.calendar.ui.quickEntryCapInput
import team.pharos.calendar.ui.quickEntryFormatDateWithCache
import team.pharos.calendar.ui.quickEntryFormatTimeRange
import team.pharos.calendar.ui.quickEntryResolveDefaultCalendarId
import team.pharos.calendar.ui.quickEntryToComposeColorOr
import team.pharos.calendar.ui.recurrenceBuildCustomRRule
import team.pharos.calendar.ui.recurrenceMatchesPreset
import team.pharos.calendar.ui.recurrenceResolveEndMode
import team.pharos.calendar.ui.recurrenceResolveUntilDate
import team.pharos.calendar.ui.recurrenceSanitizeCountInput
import team.pharos.calendar.ui.recurrenceStartsInCustomMode
import team.pharos.calendar.ui.recurrenceToggleWeekday
import team.pharos.calendar.ui.toEventEditorUtcEpochMillis
import team.pharos.calendar.ui.toEventEditorUtcLocalDate

class CalendarWave22Test {

    @Test
    fun allWave22UiAndParserFiles_existAndStayStrictlyWithin800Loc() {
        val maxLoc = 800
        for (relPath in WAVE22_UI_FILES + WAVE22_CORE_FILES) {
            val file = resolveSourceFile(relPath)
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue("$relPath must be non-empty", lines.isNotEmpty())
            assertTrue(
                "$relPath has ${lines.size} LOC, exceeding strict <= $maxLoc LOC budget",
                lines.size <= maxLoc
            )
        }
    }

    @Test
    fun eventEditor_saveUnsavedAttendeeAndCalendarHelpers() {
        assertTrue(eventEditorCanSubmitSave(isReadOnly = false, isSubmitting = false, title = "  Standup "))
        assertFalse(eventEditorCanSubmitSave(isReadOnly = true, isSubmitting = false, title = "Standup"))
        assertFalse(eventEditorCanSubmitSave(isReadOnly = false, isSubmitting = true, title = "Standup"))
        assertFalse(eventEditorCanSubmitSave(isReadOnly = false, isSubmitting = false, title = "   "))

        val baseSchedule = EventEditorScheduleState(
            isAllDay = false,
            startDate = LocalDate.of(2026, 7, 10),
            startTime = LocalTime.of(10, 0),
            endDate = LocalDate.of(2026, 7, 10),
            endTime = LocalTime.of(11, 0)
        )
        val initial = EventEditorSnapshot(
            isTask = false,
            title = "Design sync",
            calendarId = "local:1",
            schedule = baseSchedule,
            rrule = null,
            reminderMinutes = 15,
            location = "",
            description = "",
            attendees = listOf("alice@example.com")
        )
        assertFalse(eventEditorHasUnsavedChanges(isReadOnly = false, initial = initial, current = initial, attendeeInput = ""))
        assertTrue(eventEditorHasUnsavedChanges(isReadOnly = false, initial = initial, current = initial, attendeeInput = "bob@example.com"))
        assertTrue(eventEditorHasUnsavedChanges(isReadOnly = false, initial = initial, current = initial.copy(title = "Updated"), attendeeInput = ""))
        assertFalse(eventEditorHasUnsavedChanges(isReadOnly = true, initial = initial, current = initial.copy(title = "Updated"), attendeeInput = "bob@example.com"))

        val initialAttendees = listOf("Alice@Example.com")
        assertEquals(initialAttendees, eventEditorAppendAttendee(initialAttendees, "  "))
        assertEquals(initialAttendees, eventEditorAppendAttendee(initialAttendees, "alice@example.com"))
        assertEquals(
            listOf("Alice@Example.com", "bob@example.com"),
            eventEditorAppendAttendee(initialAttendees, "  bob@example.com  ")
        )

        val fallback = localCal(id = "local:default", isDefault = true)
        val writable = localCal(id = "local:2", name = "Work")
        val systemCal = CalendarDescriptor(
            id = "sys:7",
            name = "External",
            colorArgb = 0xFF1D4ED8.toInt(),
            source = CalendarSource.SYSTEM,
            isWritable = false
        )
        assertEquals(
            listOf(writable),
            eventEditorResolveDisplayCalendars(null, listOf(systemCal, writable), fallback, "Default", isReadOnly = false)
        )
        assertEquals(
            listOf(fallback),
            eventEditorResolveDisplayCalendars(null, listOf(systemCal), fallback, "Default", isReadOnly = false)
        )
        val readOnlyEvent = makeOccurrence("sys-1", LocalDate.of(2026, 7, 10), 9, 10).event.copy(
            calendarId = "sys:missing",
            source = CalendarSource.SYSTEM
        )
        val resolvedReadOnly = eventEditorResolveDisplayCalendars(
            readOnlyEvent,
            listOf(writable),
            fallback,
            "System fallback",
            isReadOnly = true
        )
        assertEquals(1, resolvedReadOnly.size)
        assertEquals("sys:missing", resolvedReadOnly.first().id)
        assertEquals("System fallback", resolvedReadOnly.first().name)
        assertFalse(resolvedReadOnly.first().isWritable)
    }

    @Test
    fun eventEditor_scheduleMutationsBuildEventAndReminderOptions() {
        val zone = ZoneOffset.UTC
        val date = LocalDate.of(2026, 8, 20)
        val initialNew = eventEditorComputeInitialSchedule(
            initialEvent = null,
            initialDate = date,
            initialStartMinutes = 14 * 60 + 30,
            displayZone = zone,
            fallbackNowHour = 8
        )
        assertFalse(initialNew.isAllDay)
        assertEquals(LocalTime.of(14, 30), initialNew.startTime)
        assertEquals(LocalTime.of(15, 30), initialNew.endTime)

        val shifted = eventEditorApplyStartChange(initialNew, date, LocalTime.of(17, 0))
        assertEquals(LocalTime.of(17, 0), shifted.startTime)
        assertEquals(LocalTime.of(18, 0), shifted.endTime)

        val clampedEnd = eventEditorApplyEndChange(shifted, date, LocalTime.of(15, 0))
        assertEquals(shifted.startTime, clampedEnd.endTime)

        val allDaySchedule = eventEditorToggleAllDay(shifted, nextAllDay = true)
        assertTrue(allDaySchedule.isAllDay)
        val timedAgain = eventEditorToggleAllDay(
            allDaySchedule.copy(endDate = date.minusDays(1)),
            nextAllDay = false
        )
        assertFalse(timedAgain.isAllDay)
        assertFalse(LocalDateTime.of(timedAgain.endDate, timedAgain.endTime).isBefore(LocalDateTime.of(timedAgain.startDate, timedAgain.startTime)))

        val cal = localCal(id = "local:3", name = "Personal", colorArgb = 0xFF047857.toInt())
        val existingPrivate = makeOccurrence("ev-priv", date, 9, 10).event.copy(isPrivate = true, isCompleted = true)
        val snapshot = EventEditorSnapshot(
            isTask = true,
            title = "  Renew passport  ",
            calendarId = cal.id,
            schedule = EventEditorScheduleState(
                isAllDay = true,
                startDate = date,
                startTime = LocalTime.of(9, 0),
                endDate = date.plusDays(2),
                endTime = LocalTime.of(10, 0)
            ),
            rrule = "   ",
            reminderMinutes = 45,
            location = "  Office  ",
            description = "  Bring ID ",
            attendees = listOf(" a@test.local ", "A@TEST.LOCAL", "", "b@test.local")
        )
        val built = eventEditorBuildCalendarEvent(
            initialEvent = existingPrivate,
            selectedCalendar = cal,
            snapshot = snapshot,
            displayZone = zone,
            generatedUid = "gen@pharos.local"
        )
        assertEquals("Renew passport", built.title)
        assertEquals("Office", built.location)
        assertEquals("Bring ID", built.description)
        assertTrue(built.isAllDay)
        assertTrue(built.isPrivate)
        assertTrue(built.isCompleted)
        assertNull(built.rrule)
        assertEquals("UTC", built.timeZoneId)
        assertEquals(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), built.startEpochMillis)
        assertEquals(date.plusDays(3).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), built.endEpochMillis)
        assertEquals(listOf("a@test.local", "b@test.local"), built.attendees)

        // All-day edit roundtrip restores inclusive end date (Aug 20..Aug 22)
        val reloaded = eventEditorComputeInitialSchedule(built, date, null, zone)
        assertTrue(reloaded.isAllDay)
        assertEquals(date, reloaded.startDate)
        assertEquals(date.plusDays(2), reloaded.endDate)

        // Reminder options & UTC date roundtrip from EventEditorFields.kt
        assertEquals(EVENT_EDITOR_REMINDER_OFFSETS, eventEditorReminderOptions(null))
        assertEquals(EVENT_EDITOR_REMINDER_OFFSETS, eventEditorReminderOptions(-5))
        assertEquals(EVENT_EDITOR_REMINDER_OFFSETS, eventEditorReminderOptions(15))
        val customOptions = eventEditorReminderOptions(45)
        assertTrue(45 in customOptions)
        assertEquals(listOf(0, 5, 10, 15, 30, 45, 60, 1440), customOptions.filterNotNull())
        assertEquals(date, date.toEventEditorUtcEpochMillis().toEventEditorUtcLocalDate())
    }

    @Test
    fun recurrencePicker_presetDetectionSanitizationAndCustomRRuleBuilder() {
        val daily = parseRRule(RECURRENCE_RULE_DAILY)
        val weekdays = parseRRule(RECURRENCE_RULE_WEEKDAYS)
        val customBiWeekly = parseRRule("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=12")
        val untilDate = LocalDate.of(2026, 12, 31)

        assertTrue(recurrenceMatchesPreset(null, null))
        assertTrue(recurrenceMatchesPreset(daily, RECURRENCE_RULE_DAILY))
        assertTrue(recurrenceMatchesPreset(weekdays, RECURRENCE_RULE_WEEKDAYS))
        assertFalse(recurrenceMatchesPreset(customBiWeekly, RECURRENCE_RULE_WEEKLY))
        assertFalse(recurrenceStartsInCustomMode(daily))
        assertTrue(recurrenceStartsInCustomMode(customBiWeekly))

        assertEquals(RecurrenceEndMode.NEVER, recurrenceResolveEndMode(daily))
        assertEquals(RecurrenceEndMode.COUNT, recurrenceResolveEndMode(customBiWeekly))
        val withLocalUntil = ParsedRRule(freq = RRuleFreq.DAILY, untilLocalDate = untilDate)
        assertEquals(untilDate, recurrenceResolveUntilDate(withLocalUntil))
        assertEquals(RecurrenceEndMode.UNTIL, recurrenceResolveEndMode(withLocalUntil))
        val withDateTimeUntil = ParsedRRule(freq = RRuleFreq.DAILY, untilLocalDateTime = untilDate.atTime(18, 0))
        assertEquals(untilDate, recurrenceResolveUntilDate(withDateTimeUntil))
        val withEpochUntil = ParsedRRule(
            freq = RRuleFreq.DAILY,
            untilEpochMillis = untilDate.atTime(23, 59, 59).toInstant(ZoneOffset.UTC).toEpochMilli()
        )
        assertEquals(untilDate, recurrenceResolveUntilDate(withEpochUntil))

        assertEquals("123", recurrenceSanitizeCountInput("a1b2c3d4"))
        assertEquals(setOf(DayOfWeek.MONDAY), recurrenceToggleWeekday(setOf(DayOfWeek.MONDAY), DayOfWeek.MONDAY))
        assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), recurrenceToggleWeekday(setOf(DayOfWeek.MONDAY), DayOfWeek.WEDNESDAY))
        assertEquals(setOf(DayOfWeek.WEDNESDAY), recurrenceToggleWeekday(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY), DayOfWeek.MONDAY))

        val builtWeekly = recurrenceBuildCustomRRule(
            freq = RRuleFreq.WEEKLY,
            interval = 200,
            weekdays = setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY),
            endMode = RecurrenceEndMode.COUNT,
            countText = "5000",
            untilDate = untilDate
        )
        val parsedWeekly = parseRRule(builtWeekly)
        assertNotNull(parsedWeekly)
        assertEquals(RRuleFreq.WEEKLY, parsedWeekly!!.freq)
        assertEquals(99, parsedWeekly.interval)
        assertEquals(999, parsedWeekly.count)
        assertEquals(listOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), parsedWeekly.byDay.map { it.dayOfWeek })

        val builtUntil = recurrenceBuildCustomRRule(
            freq = RRuleFreq.MONTHLY,
            interval = 0,
            weekdays = emptySet(),
            endMode = RecurrenceEndMode.UNTIL,
            countText = "",
            untilDate = untilDate
        )
        val parsedUntil = parseRRule(builtUntil)
        assertNotNull(parsedUntil)
        assertEquals(1, parsedUntil!!.interval)
        assertTrue(parsedUntil.byDay.isEmpty())
        assertEquals(untilDate, recurrenceResolveUntilDate(parsedUntil))
    }

    @Test
    fun quickEntry_guardsTemplateOverridesAndFormattingHelpers() {
        val overMax = "a".repeat(NaturalLanguageEventParser.MAX_INPUT_LENGTH + 75)
        assertEquals(NaturalLanguageEventParser.MAX_INPUT_LENGTH, quickEntryCapInput(overMax).length)
        assertEquals("short", quickEntryCapInput("short"))

        // Long.MIN_VALUE sentinel allows first tap even at elapsedRealtime == 0L
        assertTrue(quickEntryCanTriggerAction(nowMs = 0L, lastActionMs = Long.MIN_VALUE, debounceMs = QUICK_ENTRY_SUBMIT_DEBOUNCE_MS))
        assertFalse(quickEntryCanTriggerAction(nowMs = 200L, lastActionMs = 100L, debounceMs = QUICK_ENTRY_SUBMIT_DEBOUNCE_MS))
        assertTrue(quickEntryCanTriggerAction(nowMs = 900L, lastActionMs = 100L, debounceMs = QUICK_ENTRY_SUBMIT_DEBOUNCE_MS))
        assertFalse(quickEntryCanTriggerAction(nowMs = 5_000L, lastActionMs = Long.MIN_VALUE, debounceMs = QUICK_ENTRY_SUBMIT_DEBOUNCE_MS, isBusy = true))
        assertFalse(quickEntryCanTriggerAction(nowMs = 5_000L, lastActionMs = Long.MIN_VALUE, debounceMs = QUICK_ENTRY_SUBMIT_DEBOUNCE_MS, enabled = false))

        assertEquals(QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_ID, quickEntryResolveDefaultCalendarId(emptyList()))
        assertEquals(
            "local:9",
            quickEntryResolveDefaultCalendarId(listOf(localCal("local:2"), localCal("local:9", isDefault = true)))
        )

        val anchor = LocalDate.of(2026, 5, 11)
        val parsedTimed = NaturalLanguageEventParser.parse("Standup tomorrow at 10:00", anchor, LocalTime.of(9, 0))
        val toggledToTask = quickEntryApplyTypeOverride(parsedTimed, typeOverride = true, taskChipLabel = "Task")
        assertTrue(toggledToTask.isTask)
        assertEquals(1, toggledToTask.detectedChips.count { it.kind == QuickEntryChipKind.TASK })
        val toggledBack = quickEntryApplyTypeOverride(toggledToTask, typeOverride = false, taskChipLabel = "Task")
        assertFalse(toggledBack.isTask)
        assertTrue(toggledBack.detectedChips.none { it.kind == QuickEntryChipKind.TASK })

        val allDayTemplate = EventTemplateEntity(
            id = 5L,
            title = "Offsite",
            durationMinutes = 45,
            calendarId = 2L,
            location = "Room B",
            description = "Template notes",
            reminderMinutes = 30,
            isAllDay = true
        )
        // Explicit time in input must NOT collapse to all-day even with all-day template
        val mergedTimed = quickEntryApplyTemplateOverrides(parsedTimed, allDayTemplate)
        assertFalse(mergedTimed.isAllDay)
        assertEquals(45, mergedTimed.durationMinutes)
        assertEquals("Room B", mergedTimed.location)
        assertEquals(30, mergedTimed.reminderMinutes)

        // Timed template on plain title applies timed duration and keeps isAllDay = false
        val timedTemplate = allDayTemplate.copy(isAllDay = false, durationMinutes = 90, reminderMinutes = -1)
        val plainParsed = NaturalLanguageEventParser.parse("Review PR", anchor, LocalTime.of(9, 0))
        val mergedFromTimedTemplate = quickEntryApplyTemplateOverrides(plainParsed, timedTemplate)
        assertFalse(mergedFromTimedTemplate.isAllDay)
        assertEquals(90, mergedFromTimedTemplate.durationMinutes)
        assertNull(mergedFromTimedTemplate.reminderMinutes)

        val builtEvent = quickEntryBuildCalendarEvent(
            parsed = parsedTimed,
            effectiveParsed = mergedTimed,
            appliedTemplate = allDayTemplate,
            selectedCalendar = localCal("local:2", colorArgb = 0xFF1D4ED8.toInt()),
            fallbackCalendarId = QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_ID,
            displayZone = ZoneOffset.UTC,
            defaultReminderMinutes = -1
        )
        assertEquals("local:2", builtEvent.calendarId)
        assertEquals("Template notes", builtEvent.description)
        assertEquals(30, builtEvent.reminderMinutes)
        assertEquals(0xFF1D4ED8.toInt(), builtEvent.colorArgb)

        assertNull(quickEntryBuildTemplateEntity(plainParsed.copy(title = "   "), null, null))
        val template = quickEntryBuildTemplateEntity(
            plainParsed.copy(durationMinutes = 5, reminderMinutes = -1),
            appliedTemplate = allDayTemplate,
            selectedCalendar = localCal("local:4", localId = 4L)
        )
        assertNotNull(template)
        assertEquals(QUICK_ENTRY_MIN_TEMPLATE_DURATION_MINUTES, template!!.durationMinutes)
        assertEquals(4L, template.calendarId)
        assertNull(template.reminderMinutes)

        // Overnight rollover suffix in EN and RU + date cache + color fallback
        val enOvernight = quickEntryFormatTimeRange(23 * 60, 120, use24Hour = true, locale = Locale.US)
        assertEquals("23:00", enOvernight.first)
        assertTrue(enOvernight.second.contains("+1d"))
        val ruOvernight = quickEntryFormatTimeRange(23 * 60, 120, use24Hour = true, locale = Locale("ru", "RU"))
        assertTrue(ruOvernight.second.contains("+1 д"))
        assertTrue(quickEntryFormatDateWithCache(LocalDate.of(2027, 1, 5), anchorYear = 2026, locale = Locale.US).contains("2027"))
        assertFalse(quickEntryFormatDateWithCache(LocalDate.of(2026, 6, 5), anchorYear = 2026, locale = Locale.US).contains("2026"))
        assertEquals(Color.Red, (0x00112233).quickEntryToComposeColorOr(Color.Red))
        assertEquals(Color(0xFF112233), (0xFF112233.toInt()).quickEntryToComposeColorOr(Color.Red))
    }

    @Test
    fun naturalLanguageParser_ruEnSafetyBoundsAndReDoSProtection() {
        val anchor = LocalDate.of(2026, 5, 11) // Monday
        val anchorTime = LocalTime.of(10, 0)

        // Null, blank, control chars & bidi overrides
        val nullParsed = NaturalLanguageEventParser.parse(null, anchor, anchorTime)
        assertEquals("", nullParsed.title)
        assertEquals(anchor, nullParsed.date)
        assertTrue(nullParsed.isAllDay)

        val dirty = "\uFEFF\u202E\u0000Встреча\tзавтра\u0007 в 15 часов\r\n"
        val cleanedParsed = NaturalLanguageEventParser.parse(dirty, anchor, anchorTime)
        assertEquals(anchor.plusDays(1), cleanedParsed.date)
        assertEquals(15 * 60, cleanedParsed.startMinutes)
        assertEquals("Встреча", cleanedParsed.title)

        // Oversized adversarial input completes rapidly (zero ReDoS) and respects MAX_INPUT_LENGTH
        val adversarial = "в " + "9".repeat(20_000) + " " + "@".repeat(10_000) + " " + "-".repeat(10_000) + " tomorrow"
        val startNs = System.nanoTime()
        val advParsed = NaturalLanguageEventParser.parse(adversarial, anchor, anchorTime)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue("Adversarial parse took ${elapsedMs}ms, expected < 1000ms", elapsedMs < 1_000L)
        assertTrue(advParsed.title.length <= NaturalLanguageEventParser.MAX_INPUT_LENGTH)

        // RU time-of-day, compound duration, relative weeks, all-day suppression, range
        assertEquals(9 * 60, NaturalLanguageEventParser.parse("Созвон в 9 утра", anchor, anchorTime).startMinutes)
        assertEquals(15 * 60, NaturalLanguageEventParser.parse("Обед в 3 дня", anchor, anchorTime).startMinutes)
        assertEquals(19 * 60, NaturalLanguageEventParser.parse("Ужин в 7 вечера", anchor, anchorTime).startMinutes)
        assertEquals(2 * 60, NaturalLanguageEventParser.parse("Релиз в 2 ночи", anchor, anchorTime).startMinutes)
        assertEquals(90, NaturalLanguageEventParser.parse("Семинар 1ч 30м", anchor, anchorTime).durationMinutes)
        assertEquals(90, NaturalLanguageEventParser.parse("Семинар 1ч30м", anchor, anchorTime).durationMinutes)
        assertEquals(90, NaturalLanguageEventParser.parse("Лекция полтора часа", anchor, anchorTime).durationMinutes)
        assertEquals(anchor.plusWeeks(2), NaturalLanguageEventParser.parse("Отчет через 2 недели", anchor, anchorTime).date)
        assertEquals(anchor.plusWeeks(1), NaturalLanguageEventParser.parse("Встреча на следующей неделе", anchor, anchorTime).date)
        assertEquals(LocalDate.of(2027, 5, 15), NaturalLanguageEventParser.parse("Юбилей 15 мая 2027 года", anchor, anchorTime).date)
        assertEquals(anchor.plusDays(1), NaturalLanguageEventParser.parse("План в этот вторник", anchor, anchorTime).date)

        val ruRange = NaturalLanguageEventParser.parse("Воркшоп в 10:00-12:00", anchor, anchorTime)
        assertEquals(10 * 60, ruRange.startMinutes)
        assertEquals(120, ruRange.durationMinutes)

        // EN phrases & explicit all-day suppresses contradictory TIME/DURATION chips
        assertEquals(90, NaturalLanguageEventParser.parse("Workshop 1h30m", anchor, anchorTime).durationMinutes)
        assertEquals(anchor.plusWeeks(2), NaturalLanguageEventParser.parse("Demo in 2 weeks", anchor, anchorTime).date)
        assertEquals(30, NaturalLanguageEventParser.parse("Flight remind half an hour", anchor, anchorTime).reminderMinutes)
        assertEquals(anchor.plusDays(4), NaturalLanguageEventParser.parse("Retro this friday", anchor, anchorTime).date)

        val allDayOverride = NaturalLanguageEventParser.parse("Conference all-day at 14:00 for 2h", anchor, anchorTime)
        assertTrue(allDayOverride.isAllDay)
        assertNull(allDayOverride.startMinutes)
        assertNull(allDayOverride.durationMinutes)
        assertTrue(allDayOverride.detectedChips.none { it.kind == QuickEntryChipKind.TIME || it.kind == QuickEntryChipKind.DURATION })

        val ruAllDay = NaturalLanguageEventParser.parse("Отпуск целый день", anchor, anchorTime)
        assertTrue(ruAllDay.isAllDay)

        // toCalendarEvent clamps extreme duration/start and drops negative defaultReminderMinutes
        val extreme = NaturalLanguageEventParser.parse("Ping", anchor, anchorTime).copy(
            isAllDay = false,
            startMinutes = 9999,
            durationMinutes = 99999,
            reminderMinutes = null
        )
        val built = NaturalLanguageEventParser.toCalendarEvent(
            parsed = extreme,
            calendarId = "local:1",
            zone = ZoneOffset.UTC,
            defaultReminderMinutes = -1
        )
        assertNull(built.reminderMinutes)
        assertEquals(1440L * 60_000L, built.endEpochMillis - built.startEpochMillis)
    }

    @Test
    fun eventDetail_actionsReminderScheduleSummaryAndIcsSanitization() {
        assertEquals(
            listOf(
                EventDetailPrimaryAction.EDIT,
                EventDetailPrimaryAction.DUPLICATE,
                EventDetailPrimaryAction.OPEN_IN_NOTES,
                EventDetailPrimaryAction.DELETE
            ),
            eventDetailPrimaryActions(isLocal = true)
        )
        assertEquals(
            listOf(EventDetailPrimaryAction.OPEN_IN_NOTES, EventDetailPrimaryAction.SHARE_ICS),
            eventDetailPrimaryActions(isLocal = false)
        )
        assertFalse(eventDetailShouldStackActionsVertically(1.4f))
        assertTrue(eventDetailShouldStackActionsVertically(1.5f))

        assertEquals(EventDetailReminderSpec(EventDetailReminderUnit.NONE), eventDetailClassifyReminder(null))
        assertEquals(EventDetailReminderSpec(EventDetailReminderUnit.NONE), eventDetailClassifyReminder(-1))
        assertEquals(EventDetailReminderSpec(EventDetailReminderUnit.AT_START), eventDetailClassifyReminder(0))
        assertEquals(EventDetailReminderSpec(EventDetailReminderUnit.MINUTES, 15), eventDetailClassifyReminder(15))
        assertEquals(EventDetailReminderSpec(EventDetailReminderUnit.HOURS, 2), eventDetailClassifyReminder(120))
        assertEquals(EventDetailReminderSpec(EventDetailReminderUnit.DAYS, 2), eventDetailClassifyReminder(2880))

        assertTrue(eventDetailShouldShowReminderRow(null, CalendarSource.LOCAL))
        assertFalse(eventDetailShouldShowReminderRow(null, CalendarSource.SYSTEM))
        assertTrue(eventDetailShouldShowReminderRow(10, CalendarSource.SYSTEM))

        assertEquals("", eventDetailFormatRecurrenceSummary("  ", isRu = false, locale = Locale.US))
        assertTrue(eventDetailFormatRecurrenceSummary("FREQ=WEEKLY", isRu = false, locale = Locale.US).isNotEmpty())
        assertTrue(eventDetailFormatRecurrenceSummary("FREQ=WEEKLY", isRu = true, locale = Locale("ru", "RU")).isNotEmpty())
        assertEquals(listOf("alice", "bob"), eventDetailCleanAttendees(listOf(" alice ", "", "  ", "bob")))

        assertEquals(ZoneOffset.UTC, eventDetailResolveZoneId("Invalid/Zone", ZoneOffset.UTC))
        assertEquals(ZoneId.of("Europe/Moscow"), eventDetailResolveZoneId(" Europe/Moscow ", ZoneOffset.UTC))

        val day = LocalDate.of(2026, 6, 15)
        val timedOcc = makeOccurrence("d1", day, 10, 11)
        val timedSchedule = eventDetailFormatSchedule(timedOcc, ZoneOffset.UTC, Locale.US, use24Hour = true, allDayLabel = "All day")
        assertEquals("10:00 – 11:00", timedSchedule.secondaryLine)
        assertFalse(timedSchedule.useTabularOnPrimary)

        val allDayOcc = makeOccurrence("d2", day, 0, 24, isAllDay = true)
        val allDaySchedule = eventDetailFormatSchedule(allDayOcc, ZoneOffset.UTC, Locale.US, use24Hour = true, allDayLabel = "All day")
        assertEquals("All day", allDaySchedule.secondaryLine)

        assertFalse(eventDetailHasOpaqueAlpha(0x00FFFFFF))
        assertTrue(eventDetailHasOpaqueAlpha(0xFF0F766E.toInt()))
        assertNotEquals(eventDetailSourceLabelResId(CalendarSource.LOCAL), eventDetailSourceLabelResId(CalendarSource.SYSTEM))
        assertNotEquals(eventDetailSourceLabelResId(CalendarSource.LOCAL), eventDetailSourceLabelResId(CalendarSource.BIRTHDAY))

        val schedule = EventDetailSchedule(primaryLine = "Mon, 15 Jun 2026", secondaryLine = "10:00 – 11:00")
        assertEquals("Mon, 15 Jun 2026\n10:00 – 11:00\nRoom 1\nNotes", eventDetailBuildNoteBody(schedule, "Room 1", "Notes"))
        assertEquals("Sync\nMon, 15 Jun 2026\n10:00 – 11:00", eventDetailBuildShareSummary("Sync", schedule, "", ""))

        // Path traversal & special-char ICS filename sanitization
        val traversal = eventDetailSanitizeIcsFileName("../../etc/passwd")
        assertFalse(traversal.contains(".."))
        assertFalse(traversal.contains("/"))
        assertFalse(traversal.contains("\\"))
        assertTrue(traversal.endsWith(".ics"))
        assertEquals("event.ics", eventDetailSanitizeIcsFileName("   ///...---   "))
        val veryLong = eventDetailSanitizeIcsFileName("Meeting_" + "x".repeat(120))
        assertTrue(veryLong.endsWith(".ics"))
        assertTrue(veryLong.removeSuffix(".ics").length <= 48)
    }

    @Test
    fun calendarManager_partitionKeysDeleteRulesAndDialogHelpers() {
        val localDefault = localCal("local:1", name = "Main", isDefault = true)
        val localWork = localCal("local:2", name = "Work", isDefault = false)
        val localDup = localCal("local:2", name = "Work Copy", isDefault = false)
        val systemCal = CalendarDescriptor(
            id = "sys:10",
            name = "Device",
            colorArgb = 0xFF1D4ED8.toInt(),
            source = CalendarSource.SYSTEM,
            isWritable = false
        )
        val birthdayCal = CalendarDescriptor(
            id = "bday:1",
            name = "Birthdays",
            colorArgb = 0xFFD97706.toInt(),
            source = CalendarSource.BIRTHDAY,
            isWritable = false
        )

        val partition = calendarManagerPartition(listOf(localDefault, localWork, localDup, systemCal, birthdayCal))
        assertEquals(3, partition.localCalendars.size)
        assertEquals(1, partition.systemCalendars.size)
        assertEquals(listOf("cal_local:local:1", "cal_local:local:2", "cal_local:local:2#1"), partition.localRowKeys)
        assertEquals(listOf("cal_system:sys:10"), partition.systemRowKeys)
        assertEquals(
            listOf("p:a", "p:a#1", "p:a#2"),
            calendarManagerBuildRowKeys("p", listOf(localCal("a"), localCal("a"), localCal("a")))
        )

        assertFalse(calendarManagerCanDeleteLocalCalendar(localDefault, localCalendarCount = 2))
        assertFalse(calendarManagerCanDeleteLocalCalendar(localWork, localCalendarCount = 1))
        assertTrue(calendarManagerCanDeleteLocalCalendar(localWork, localCalendarCount = 2))
        assertFalse(calendarManagerCanDeleteLocalCalendar(systemCal, localCalendarCount = 3))

        assertEquals(CalendarManagerCardSlot.SINGLE, calendarManagerCardSlot(0, 1))
        assertEquals(CalendarManagerCardSlot.FIRST, calendarManagerCardSlot(0, 3))
        assertEquals(CalendarManagerCardSlot.MIDDLE, calendarManagerCardSlot(1, 3))
        assertEquals(CalendarManagerCardSlot.LAST, calendarManagerCardSlot(2, 3))

        val rawWithControls = "Work\r\n\u0007 " + "A".repeat(100)
        val sanitized = calendarManagerSanitizeNameInput(rawWithControls)
        assertEquals(CALENDAR_MANAGER_MAX_NAME_LENGTH, sanitized.length)
        assertFalse(sanitized.contains('\r') || sanitized.contains('\n') || sanitized.contains('\u0007'))
        assertNull(calendarManagerNormalizeSubmittedName("  \r\n\t  "))
        assertEquals("Team", calendarManagerNormalizeSubmittedName("  Team\n "))

        assertEquals(CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB, calendarManagerResolveInitialEditorColor(null))
        assertEquals(
            CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB,
            calendarManagerResolveInitialEditorColor(localWork.copy(colorArgb = 0x00112233))
        )
        assertEquals(0xFF1D4ED8.toInt(), calendarManagerResolveInitialEditorColor(localWork.copy(colorArgb = 0xFF1D4ED8.toInt())))
        assertEquals(Color.Blue, calendarManagerResolveColor(0x00123456, Color.Blue))
        assertEquals(Color(0xFF0F766E), calendarManagerResolveColor(CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB, Color.Blue))
        assertNotNull(calendarManagerFindColorSwatch(CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB))
        assertNull(calendarManagerFindColorSwatch(0xFF123456.toInt()))
    }

    @Test
    fun wave22StaticGuards_touchTargetsMaxLinesGuardsDeleteConfirmAndZeroSlop() {
        val touchTargetRegex = Regex(
            """PharosSpacing\.minTouchTarget|48\.dp|CalendarManagerSwatchTouchSize|QuickEntryActionButtonMinHeight|QuickEntryTemplateChipMinHeight|QuickEntryTemplateDeleteTouchSize"""
        )
        val maxLines2Regex = Regex("""maxLines\s*=\s*2""")

        for (relPath in WAVE22_UI_FILES) {
            val content = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertTrue("$relPath must enforce >= 48.dp touch targets", touchTargetRegex.containsMatchIn(content))
            assertTrue("$relPath must enforce maxLines = 2 for localization safety", maxLines2Regex.containsMatchIn(content))
        }

        // Double-save / rapid-tap guards
        val editorSrc = resolveSourceFile("ui/EventEditorScreen.kt").readText(Charsets.UTF_8)
        assertTrue("EventEditorScreen.kt must guard save/delete against double-submit via isSubmitting", editorSrc.contains("isSubmitting"))
        assertTrue("EventEditorScreen.kt must confirm delete/discard via AlertDialog", editorSrc.contains("AlertDialog("))

        val quickSrc = resolveSourceFile("ui/QuickEntrySheet.kt").readText(Charsets.UTF_8)
        assertTrue("QuickEntrySheet.kt must guard submit via isSubmitting", quickSrc.contains("isSubmitting"))
        assertTrue("QuickEntrySheet.kt must debounce actions via quickEntryCanTriggerAction", quickSrc.contains("quickEntryCanTriggerAction("))

        val quickChipsSrc = resolveSourceFile("ui/QuickEntryChipsAndTemplates.kt").readText(Charsets.UTF_8)
        assertTrue("QuickEntryChipsAndTemplates.kt must confirm template delete via AlertDialog", quickChipsSrc.contains("AlertDialog("))
        assertTrue("QuickEntryChipsAndTemplates.kt must guard delete confirm via confirmTriggered", quickChipsSrc.contains("confirmTriggered"))

        val detailSrc = resolveSourceFile("ui/EventDetailSheet.kt").readText(Charsets.UTF_8)
        assertTrue("EventDetailSheet.kt must throttle actions via EventDetailActionThrottle", detailSrc.contains("EventDetailActionThrottle"))
        assertTrue("EventDetailSheet.kt must confirm delete via AlertDialog", detailSrc.contains("AlertDialog("))
        assertTrue("EventDetailSheet.kt must verify canonical path prefix before ICS share", detailSrc.contains("canonicalDir"))

        val managerSrc = resolveSourceFile("ui/CalendarManagerSheet.kt").readText(Charsets.UTF_8)
        assertTrue("CalendarManagerSheet.kt must use LazyColumn with stable keys and contentType", managerSrc.contains("LazyColumn(") && managerSrc.contains("contentType ="))

        val managerDialogsSrc = resolveSourceFile("ui/CalendarManagerDialogs.kt").readText(Charsets.UTF_8)
        assertTrue("CalendarManagerDialogs.kt must confirm calendar delete via AlertDialog", managerDialogsSrc.contains("AlertDialog("))
        assertTrue("CalendarManagerDialogs.kt must guard delete confirmation via isConfirming", managerDialogsSrc.contains("isConfirming"))

        // Zero emojis, zero AI traces, zero user-facing crypto jargon across all 10 W22 files
        val aiTokens = listOf("cl" + "aude", "anth" + "ropic", "chat" + "gpt", "open" + "ai", "cop" + "ilot")
        val aiRegex = Regex("\\b(${aiTokens.joinToString("|")})\\b", RegexOption.IGNORE_CASE)
        val jargonRegex = Regex("""\b(E2EE|PBKDF2|AES-256-GCM)\b""", RegexOption.IGNORE_CASE)

        for (relPath in WAVE22_UI_FILES + WAVE22_CORE_FILES) {
            val content = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertFalse("$relPath must contain zero AI traces", aiRegex.containsMatchIn(content))
            assertFalse("$relPath must contain zero emojis", containsEmojiCodePoint(content))
            assertFalse("$relPath must contain zero user-facing crypto jargon", jargonRegex.containsMatchIn(content))
        }
    }

    private fun localCal(
        id: String,
        name: String = "Local",
        colorArgb: Int = CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB,
        isDefault: Boolean = false,
        localId: Long? = 1L
    ): CalendarDescriptor = CalendarDescriptor(
        id = id,
        name = name,
        colorArgb = colorArgb,
        source = CalendarSource.LOCAL,
        isWritable = true,
        isVisible = true,
        isDefault = isDefault,
        localId = localId
    )

    private fun makeOccurrence(
        id: String,
        date: LocalDate,
        startHour: Int,
        endHour: Int,
        title: String = "Event $id",
        isAllDay: Boolean = false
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
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = "UTC",
            isAllDay = isAllDay,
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
        val WAVE22_UI_FILES = listOf(
            "ui/EventEditorScreen.kt",
            "ui/EventEditorFields.kt",
            "ui/EventRecurrencePickerSheet.kt",
            "ui/QuickEntrySheet.kt",
            "ui/QuickEntryChipsAndTemplates.kt",
            "ui/EventDetailSheet.kt",
            "ui/EventDetailSections.kt",
            "ui/CalendarManagerSheet.kt",
            "ui/CalendarManagerDialogs.kt"
        )
        val WAVE22_CORE_FILES = listOf(
            "core/NaturalLanguageEventParser.kt"
        )
    }
}
