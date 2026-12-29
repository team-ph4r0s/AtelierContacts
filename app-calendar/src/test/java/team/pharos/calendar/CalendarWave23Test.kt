package team.pharos.calendar

import java.io.ByteArrayInputStream
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.IcsCodec
import team.pharos.calendar.reminder.AlarmScheduleMode
import team.pharos.calendar.reminder.CalendarReminderScheduler
import team.pharos.calendar.ui.CALENDAR_OBSERVER_DEBOUNCE_MS
import team.pharos.calendar.ui.CalendarPreferences
import team.pharos.calendar.ui.calendarVmComputeMonthGridSlice
import team.pharos.calendar.ui.calendarVmComputeWeekLayoutIfInRange
import team.pharos.calendar.ui.calendarVmComputeYearHeatmapCounts
import team.pharos.calendar.ui.calendarVmFilterVisibleEvents
import team.pharos.calendar.ui.calendarVmLocalizedText
import team.pharos.calendar.ui.calendarVmMatchesSearchQuery
import team.pharos.calendar.ui.calendarVmReadBoundedBytes
import team.pharos.calendar.ui.calendarVmWeekStartFor
import team.pharos.calendar.ui.shouldApplyCalendarSnapshot
import team.pharos.calendar.ui.shouldRegisterCalendarObserver
import team.pharos.calendar.widget.AGENDA_WIDGET_MAX_ROWS
import team.pharos.calendar.widget.CALENDAR_WIDGET_COLOR_BAR_MUTED
import team.pharos.calendar.widget.CALENDAR_WIDGET_COLOR_DEFAULT_TEAL
import team.pharos.calendar.widget.CALENDAR_WIDGET_MAX_EPOCH_DAY
import team.pharos.calendar.widget.CALENDAR_WIDGET_MAX_LABEL_LENGTH
import team.pharos.calendar.widget.CALENDAR_WIDGET_MIN_EPOCH_DAY
import team.pharos.calendar.widget.COMPACT_MONTH_GRID_CELLS
import team.pharos.calendar.widget.buildCalendarWidgetOpenDateUri
import team.pharos.calendar.widget.buildCompactMonthGridDates
import team.pharos.calendar.widget.calendarWidgetRequestCode
import team.pharos.calendar.widget.computeCompactMonthGridStart
import team.pharos.calendar.widget.computeNextMidnightRefreshMillis
import team.pharos.calendar.widget.defaultWidgetPrivateEventLabel
import team.pharos.calendar.widget.extractCompactMonthEventDates
import team.pharos.calendar.widget.filterCalendarWidgetEventsInWindow
import team.pharos.calendar.widget.filterUpcomingAgendaOccurrences
import team.pharos.calendar.widget.formatAgendaWidgetHeaderDate
import team.pharos.calendar.widget.formatCalendarWidgetEventTitle
import team.pharos.calendar.widget.formatCalendarWidgetTitle
import team.pharos.calendar.widget.formatCompactMonthWidgetTitle
import team.pharos.calendar.widget.normalizeCalendarWidgetOpaqueColor
import team.pharos.calendar.widget.resolveCalendarWidgetBarColor
import team.pharos.calendar.widget.sanitizeCalendarWidgetLabel
import team.pharos.interop.PharosDeepLink

class CalendarWave23Test {

    @Test
    fun wave23LocBudgets_viewModelSplitAndNavStayStrictlyWithin800Loc() {
        val maxLoc = 800
        for (relPath in STRICT_800_LOC_FILES) {
            val file = resolveSourceFile(relPath)
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue("$relPath must be non-empty", lines.isNotEmpty())
            assertTrue(
                "$relPath has ${lines.size} LOC, exceeding strict <= $maxLoc LOC budget",
                lines.size <= maxLoc
            )
        }
        for (relPath in ALL_WAVE23_FILES) {
            val file = resolveSourceFile(relPath)
            assertTrue("$relPath must exist and be non-empty", file.readLines(Charsets.UTF_8).isNotEmpty())
        }
    }

    @Test
    fun p1Ca1_observerDebounceGenerationAndSupportHelpers() {
        assertEquals(300L, CALENDAR_OBSERVER_DEBOUNCE_MS)

        // Monotonic generation guard prevents stale background loads from overwriting fresh snapshots
        assertFalse(shouldApplyCalendarSnapshot(requestGeneration = 0L, latestGeneration = 0L))
        assertFalse(shouldApplyCalendarSnapshot(requestGeneration = -1L, latestGeneration = 1L))
        assertFalse(shouldApplyCalendarSnapshot(requestGeneration = 1L, latestGeneration = 2L))
        assertFalse(shouldApplyCalendarSnapshot(requestGeneration = 3L, latestGeneration = 2L))
        assertTrue(shouldApplyCalendarSnapshot(requestGeneration = 5L, latestGeneration = 5L))

        // Idempotent observer registration predicate
        assertTrue(shouldRegisterCalendarObserver(hasPermission = true, isAlreadyRegistered = false, isCleared = false))
        assertFalse(shouldRegisterCalendarObserver(hasPermission = false, isAlreadyRegistered = false, isCleared = false))
        assertFalse(shouldRegisterCalendarObserver(hasPermission = true, isAlreadyRegistered = true, isCleared = false))
        assertFalse(shouldRegisterCalendarObserver(hasPermission = true, isAlreadyRegistered = false, isCleared = true))

        // Support helpers extracted to CalendarViewModelSupport.kt
        assertEquals("Привет", calendarVmLocalizedText("Привет", "Hello", Locale.forLanguageTag("ru-RU")))
        assertEquals("Hello", calendarVmLocalizedText("Привет", "Hello", Locale.US))

        val wednesday = LocalDate.of(2026, 7, 15)
        assertEquals(LocalDate.of(2026, 7, 13), calendarVmWeekStartFor(wednesday, startOnMonday = true))
        assertEquals(LocalDate.of(2026, 7, 12), calendarVmWeekStartFor(wednesday, startOnMonday = false))

        val calLocal = CalendarDescriptor("local:1", "Personal", 0xFF0F766E.toInt(), CalendarSource.LOCAL, true, isVisible = true)
        val calHidden = CalendarDescriptor("local:2", "Hidden", 0xFF1D4ED8.toInt(), CalendarSource.LOCAL, true, isVisible = false)
        val calSys = CalendarDescriptor("sys:1", "Device", 0xFF6B7280.toInt(), CalendarSource.SYSTEM, false, isVisible = true)
        val calBday = CalendarDescriptor("bday:1", "Birthdays", 0xFFD97706.toInt(), CalendarSource.BIRTHDAY, false, isVisible = true)

        val evLocal = makeEvent("e1", wednesday, 10, 11, calendarId = "local:1", source = CalendarSource.LOCAL)
        val evHidden = makeEvent("e2", wednesday, 11, 12, calendarId = "local:2", source = CalendarSource.LOCAL)
        val evSys = makeEvent("e3", wednesday, 12, 13, calendarId = "sys:1", source = CalendarSource.SYSTEM)
        val evBday = makeEvent("e4", wednesday, 0, 24, calendarId = "bday:1", source = CalendarSource.BIRTHDAY, isAllDay = true)

        val filteredAll = calendarVmFilterVisibleEvents(
            events = listOf(evLocal, evHidden, evSys, evBday),
            calendars = listOf(calLocal, calHidden, calSys, calBday),
            preferences = CalendarPreferences(showBirthdays = false, showSystemCalendars = false)
        )
        assertEquals(listOf("e1"), filteredAll.map { it.id })

        val searchable = evLocal.copy(
            title = "Планирование спринта",
            description = "Обсуждение задач",
            location = "Room 4B",
            attendees = listOf("alex@example.org")
        )
        val ruLocale = Locale.forLanguageTag("ru-RU")
        assertTrue(calendarVmMatchesSearchQuery(searchable, "спринта", ruLocale))
        assertTrue(calendarVmMatchesSearchQuery(searchable, "задач", ruLocale))
        assertTrue(calendarVmMatchesSearchQuery(searchable, "room 4b", Locale.US))
        assertTrue(calendarVmMatchesSearchQuery(searchable, "alex@example", Locale.US))
        assertFalse(calendarVmMatchesSearchQuery(searchable, "missing", Locale.US))

        val occ1 = makeOccurrence("o1", LocalDate.of(2026, 7, 15), 9, 10)
        val occ2 = makeOccurrence("o2", LocalDate.of(2026, 7, 15), 11, 12)
        val occOtherYear = makeOccurrence("o3", LocalDate.of(2027, 1, 2), 9, 10)
        val byDate = mapOf(
            LocalDate.of(2026, 7, 15) to listOf(occ1, occ2),
            LocalDate.of(2027, 1, 2) to listOf(occOtherYear)
        )
        val heatmap2026 = calendarVmComputeYearHeatmapCounts(2026, byDate)
        assertEquals(mapOf(LocalDate.of(2026, 7, 15) to 2), heatmap2026)

        val monthSlice = calendarVmComputeMonthGridSlice(YearMonth.of(2026, 7), startOnMonday = true, byDate = byDate)
        assertEquals(1, monthSlice.size)
        assertEquals(2, monthSlice[LocalDate.of(2026, 7, 15)]?.size)

        val weekStart = LocalDate.of(2026, 7, 13)
        val inRangeLayout = calendarVmComputeWeekLayoutIfInRange(
            weekStart = weekStart,
            startOnMonday = true,
            windowStart = LocalDate.of(2026, 7, 1),
            windowEnd = LocalDate.of(2026, 7, 31),
            byDate = byDate,
            zone = ZoneOffset.UTC
        )
        assertNotNull(inRangeLayout)
        assertEquals(2, inRangeLayout!![LocalDate.of(2026, 7, 15)]?.size)

        val outOfRangeLayout = calendarVmComputeWeekLayoutIfInRange(
            weekStart = weekStart,
            startOnMonday = true,
            windowStart = LocalDate.of(2026, 8, 1),
            windowEnd = LocalDate.of(2026, 8, 31),
            byDate = byDate,
            zone = ZoneOffset.UTC
        )
        assertNull(outOfRangeLayout)

        val payload = "hello-ics".toByteArray(Charsets.UTF_8)
        assertEquals("hello-ics", calendarVmReadBoundedBytes(ByteArrayInputStream(payload), 64).toString(Charsets.UTF_8))
        assertThrowsIllegalArgument {
            calendarVmReadBoundedBytes(ByteArrayInputStream(ByteArray(32)), 16)
        }
    }

    @Test
    fun p1Ca1_staticGuards_observersWiredInOnResumeAndUnregisteredInOnCleared() {
        val vmSrc = resolveSourceFile("ui/CalendarViewModel.kt").readText(Charsets.UTF_8)
        assertTrue("CalendarViewModel must observe CalendarContract.Events.CONTENT_URI", vmSrc.contains("CalendarContract.Events.CONTENT_URI"))
        assertTrue("CalendarViewModel must observe ContactsContract.Contacts.CONTENT_URI", vmSrc.contains("ContactsContract.Contacts.CONTENT_URI"))
        assertTrue("CalendarViewModel must expose ensureObserversRegistered()", vmSrc.contains("fun ensureObserversRegistered()"))
        assertTrue("CalendarViewModel must register ContentObservers", vmSrc.contains("registerContentObserver("))
        assertTrue("CalendarViewModel must unregister ContentObservers", vmSrc.contains("unregisterContentObserver("))
        assertTrue("CalendarViewModel must override onCleared()", vmSrc.contains("override fun onCleared()"))
        assertTrue("CalendarViewModel must catch SecurityException on observer registration", vmSrc.contains("SecurityException"))
        assertTrue("CalendarViewModel must debounce observer refreshes", vmSrc.contains("delay(CALENDAR_OBSERVER_DEBOUNCE_MS)"))
        assertTrue("CalendarViewModel must guard loads with AtomicLong generation", vmSrc.contains("AtomicLong") && vmSrc.contains("shouldApplyCalendarSnapshot("))

        // Verify onCleared unregisters BOTH observers
        val onClearedStart = vmSrc.indexOf("override fun onCleared()")
        assertTrue("onCleared() must exist", onClearedStart >= 0)
        val onClearedBlock = vmSrc.substring(onClearedStart, minOf(vmSrc.length, onClearedStart + 500))
        assertTrue("onCleared() must unregister calendar observer", onClearedBlock.contains("unregisterCalendarEventsObserver()"))
        assertTrue("onCleared() must unregister contacts observer", onClearedBlock.contains("unregisterContactsObserver()"))

        val navSrc = resolveSourceFile("ui/PharosCalendarNav.kt").readText(Charsets.UTF_8)
        assertTrue("PharosCalendarNav must observe Lifecycle.Event.ON_RESUME", navSrc.contains("Lifecycle.Event.ON_RESUME"))
        val onResumeIdx = navSrc.indexOf("Lifecycle.Event.ON_RESUME")
        val onResumeWindow = navSrc.substring(onResumeIdx, minOf(navSrc.length, onResumeIdx + 400))
        assertTrue("ON_RESUME observer must call viewModel.ensureObserversRegistered()", onResumeWindow.contains("viewModel.ensureObserversRegistered()"))

        val permLauncherIdx = navSrc.indexOf("RequestMultiplePermissions()")
        assertTrue("PharosCalendarNav must request runtime permissions", permLauncherIdx >= 0)
        val permWindow = navSrc.substring(permLauncherIdx, minOf(navSrc.length, permLauncherIdx + 400))
        assertTrue("Permission callback must call viewModel.ensureObserversRegistered()", permWindow.contains("viewModel.ensureObserversRegistered()"))

        // Preserve compliance references and zero WRITE_CALENDAR
        assertTrue("PharosCalendarNav must preserve PharosCalendar repo reference", navSrc.contains("\"PharosCalendar\""))
        assertTrue("PharosCalendarNav must preserve GitHubReleaseUpdateChecker", navSrc.contains("GitHubReleaseUpdateChecker"))
        assertTrue("PharosCalendarNav must preserve PersistentNetworkAudit", navSrc.contains("PersistentNetworkAudit"))
        assertTrue("PharosCalendarNav must preserve PharosTabContainer(", navSrc.contains("PharosTabContainer("))
        assertFalse("PharosCalendarNav must not request WRITE_CALENDAR", navSrc.contains("WRITE_CALENDAR"))
    }

    @Test
    fun mainActivity_deepLinkSanitizationAndStrictValidation() {
        assertEquals(512, MAX_INCOMING_CALENDAR_URI_LENGTH)
        assertEquals(200, MAX_INCOMING_EVENT_TITLE_LENGTH)

        val targetDay = LocalDate.of(2026, 6, 15).toEpochDay()
        assertEquals(
            PharosDeepLink.OpenCalendarDate(epochDay = targetDay),
            parseSafeCalendarDeepLink("pharos://calendar/date?day=$targetDay")
        )
        assertEquals(
            PharosDeepLink.OpenCalendarDate(epochDay = targetDay),
            parseSafeCalendarDeepLink("pharos-calendar://date?day=$targetDay")
        )
        assertEquals(
            PharosDeepLink.OpenCalendarDate(epochDay = targetDay),
            parseSafeCalendarDeepLink("PHAROS://CALENDAR/date?day=$targetDay")
        )
        assertEquals(
            PharosDeepLink.CreateCalendarEvent(title = "Standup Sync", epochDay = targetDay),
            parseSafeCalendarDeepLink("pharos://calendar/new?title=Standup%20Sync&day=$targetDay")
        )
        assertEquals(
            PharosDeepLink.CreateCalendarEvent(title = "Встреча", epochDay = targetDay),
            parseSafeCalendarDeepLink("pharos-calendar://new?title=%D0%92%D1%81%D1%82%D1%80%D0%B5%D1%87%D0%B0&day=$targetDay")
        )

        // Strict scheme/host & foreign app rejection
        assertNull(parseSafeCalendarDeepLink(null))
        assertNull(parseSafeCalendarDeepLink("   "))
        assertNull(parseSafeCalendarDeepLink("https://example.org/calendar"))
        assertNull(parseSafeCalendarDeepLink("pharos://notes/open?uid=123"))
        assertNull(parseSafeCalendarDeepLink("pharos-notes://open?uid=123"))

        // Length cap > 512 rejected
        val overCapUri = "pharos://calendar/new?title=" + "a".repeat(MAX_INCOMING_CALENDAR_URI_LENGTH)
        assertTrue(overCapUri.length > MAX_INCOMING_CALENDAR_URI_LENGTH)
        assertNull(parseSafeCalendarDeepLink(overCapUri))

        // Fragment '#', control chars, bidi overrides, lone surrogates, invalid epochDay rejected
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/date?day=$targetDay#fragment"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u0000World"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u0007World"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u007FWorld"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u009FWorld"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u202EWorld"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u2066World"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Hello\u061CWorld"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Bad\uD800Surrogate"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/new?title=Bad\uDC00Surrogate"))
        assertNull(parseSafeCalendarDeepLink("pharos://calendar/date?day=${Long.MAX_VALUE}"))

        // Lone surrogate detector & valid supplementary pair (U+1D400 Mathematical Bold A, non-emoji)
        assertTrue(hasCalendarLoneSurrogate("a\uD800b"))
        assertTrue(hasCalendarLoneSurrogate("a\uDC00b"))
        assertTrue(hasCalendarLoneSurrogate("\uD835"))
        assertFalse(hasCalendarLoneSurrogate("Plain $VALID_SUPPLEMENTARY_PAIR text"))

        // Epoch day bounds & widget fallback
        assertTrue(isValidCalendarEpochDay(targetDay))
        assertFalse(isValidCalendarEpochDay(Long.MAX_VALUE))
        assertFalse(isValidCalendarEpochDay(Long.MIN_VALUE))
        assertEquals(PharosDeepLink.OpenCalendarDate(targetDay), parseWidgetDateEpochDay(targetDay))
        assertNull(parseWidgetDateEpochDay(Long.MIN_VALUE))

        // Extra sanitization: strips control/bidi/lone surrogates, collapses whitespace, surrogate-safe cap
        val dirtyExtra = "\uFEFF\u202E\u0000  Team\r\n\tSync\uD800  \u007F  "
        assertEquals("Team Sync", sanitizeCalendarDeepLinkExtra(dirtyExtra))
        assertNull(sanitizeCalendarDeepLinkExtra("\u0000\u202E\uD800   "))

        val longTitle = "X".repeat(MAX_INCOMING_EVENT_TITLE_LENGTH + 80)
        assertEquals(MAX_INCOMING_EVENT_TITLE_LENGTH, sanitizeCalendarDeepLinkExtra(longTitle)?.length)

        // Ensure capping at boundary does not leave a lone high surrogate
        val pairAtBoundary = "A".repeat(4) + VALID_SUPPLEMENTARY_PAIR + "B"
        val cappedAt5 = sanitizeCalendarDeepLinkExtra(pairAtBoundary, maxLength = 5)
        assertEquals("AAAA", cappedAt5)
        assertFalse(hasCalendarLoneSurrogate(cappedAt5!!))

        // sanitizeCalendarDeepLink enforces calendar-only & non-empty sanitized title when epochDay is null
        assertNull(sanitizeCalendarDeepLink(PharosDeepLink.OpenNote(noteUid = "n1")))
        assertNull(sanitizeCalendarDeepLink(PharosDeepLink.CreateCalendarEvent(title = "\u0000\u202E", epochDay = null)))
        assertNull(sanitizeCalendarDeepLink(PharosDeepLink.OpenCalendarDate(epochDay = Long.MAX_VALUE)))
        val sanitizedCreate = sanitizeCalendarDeepLink(
            PharosDeepLink.CreateCalendarEvent(title = "  \u202E" + "Z".repeat(250), epochDay = targetDay)
        ) as? PharosDeepLink.CreateCalendarEvent
        assertNotNull(sanitizedCreate)
        assertEquals(MAX_INCOMING_EVENT_TITLE_LENGTH, sanitizedCreate!!.title?.length)
    }

    @Test
    fun mainActivity_consumedIntentGuardAndStaticRotationProtection() {
        val linkA = PharosDeepLink.CreateCalendarEvent(title = "Design review", epochDay = 20_600L)
        val linkB = PharosDeepLink.OpenCalendarDate(epochDay = 20_601L)

        val fpA = buildCalendarDeepLinkFingerprint(linkA)
        val fpB = buildCalendarDeepLinkFingerprint(linkB)
        assertEquals(64, fpA.length)
        assertEquals(fpA, buildCalendarDeepLinkFingerprint(linkA.copy()))
        assertNotEquals(fpA, fpB)

        // Fresh launch accepts once, rejects repeat and rejects rotation (hasSavedInstanceState = true)
        val guard = IncomingCalendarIntentGuard(dedupWindowMs = CALENDAR_INTENT_DEDUP_WINDOW_MS)
        assertTrue(guard.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 1_000L))
        assertTrue(guard.launchIntentConsumed)
        assertFalse(guard.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 5_000L))

        val rotatedGuard = IncomingCalendarIntentGuard()
        assertFalse(rotatedGuard.shouldAcceptLaunchIntent(hasSavedInstanceState = true, isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 1_000L))
        assertTrue(rotatedGuard.launchIntentConsumed)

        val historyGuard = IncomingCalendarIntentGuard()
        assertFalse(historyGuard.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = true, link = linkA, nowElapsedMs = 1_000L))

        // New intent dedup window, pending-link dedup, and restore across recreation
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = true, link = linkB, nowElapsedMs = 1_100L))
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = null, nowElapsedMs = 1_100L))
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 1_500L))
        assertFalse(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 10_000L, pendingLink = linkA))
        assertTrue(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkA, nowElapsedMs = 10_000L, pendingLink = null))
        assertTrue(guard.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkB, nowElapsedMs = 10_100L, pendingLink = null))

        val restored = IncomingCalendarIntentGuard()
        restored.restore(
            launchIntentConsumed = guard.launchIntentConsumed,
            lastFingerprint = guard.lastFingerprint,
            lastConsumedElapsedMs = guard.lastConsumedElapsedMs
        )
        assertFalse(restored.shouldAcceptLaunchIntent(hasSavedInstanceState = false, isLaunchedFromHistory = false, link = linkB, nowElapsedMs = 10_200L))
        assertFalse(restored.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkB, nowElapsedMs = 10_200L))
        assertTrue(restored.shouldAcceptNewIntent(isLaunchedFromHistory = false, link = linkB, nowElapsedMs = 12_000L))

        val mainSrc = resolveSourceFile("MainActivity.kt").readText(Charsets.UTF_8)
        assertTrue("MainActivity must reject FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY", mainSrc.contains("FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY"))
        assertTrue("MainActivity must persist consumed state in onSaveInstanceState", mainSrc.contains("override fun onSaveInstanceState("))
        assertTrue("MainActivity must scrub handled intents", mainSrc.contains("clearHandledIntent("))
        assertTrue("MainActivity must use IncomingCalendarIntentGuard", mainSrc.contains("IncomingCalendarIntentGuard"))
        assertTrue("MainActivity must clear pendingDeepLink via onDeepLinkConsumed", mainSrc.contains("onDeepLinkConsumed"))
    }

    @Test
    fun icsCodec_utf8CyrillicFoldingUnfoldingEscapingAndAdversarialBounds() {
        // 1. UTF-8 Cyrillic folding keeps every line <= 75 UTF-8 bytes and unfolds losslessly
        val cyrillicLine = "SUMMARY:" + "Совещание команды разработки календаря по квартальному планированию и тестированию ".repeat(3).trim()
        val foldedCyrillic = IcsCodec.foldLine(cyrillicLine)
        val segments = foldedCyrillic.split("\r\n")
        assertTrue("Long Cyrillic line must fold into multiple lines", segments.size >= 4)
        for (segment in segments) {
            val byteLen = segment.toByteArray(Charsets.UTF_8).size
            assertTrue("Folded segment exceeded ${IcsCodec.MAX_LINE_BYTES} UTF-8 bytes: $byteLen", byteLen <= IcsCodec.MAX_LINE_BYTES)
            assertFalse("Folded segment must not contain replacement char", segment.contains('\uFFFD'))
        }
        assertEquals(listOf(cyrillicLine), IcsCodec.unfoldLines(foldedCyrillic))

        // 2. Surrogate-pair boundary safety (4-byte UTF-8 non-emoji math symbol U+1D400) and lone-surrogate drop
        val boundaryLine = "X" + "a".repeat(71) + VALID_SUPPLEMENTARY_PAIR + "tail"
        val foldedBoundary = IcsCodec.foldLine(boundaryLine)
        for (segment in foldedBoundary.split("\r\n")) {
            assertTrue(segment.toByteArray(Charsets.UTF_8).size <= IcsCodec.MAX_LINE_BYTES)
            assertFalse(hasCalendarLoneSurrogate(segment))
        }
        assertEquals(listOf(boundaryLine), IcsCodec.unfoldLines(foldedBoundary))
        assertEquals("CleanText", IcsCodec.foldLine("Clean\uD800\uDC00Text".replace("\uD800\uDC00", "\uD800")))

        // 3. Byte-level unfolding heals improperly split multi-byte UTF-8 Cyrillic across CRLF+SPACE and LF+TAB
        val expectedSummary = "Приветствие и проверка переноса кириллицы"
        val rawSummaryBytes = "SUMMARY:$expectedSummary".toByteArray(Charsets.UTF_8)
        val cyrillicStart = "SUMMARY:".toByteArray(Charsets.UTF_8).size
        // Split right inside the first 2-byte Cyrillic UTF-8 char (byte 0xD0 | CRLF+SPACE | byte 0x9F)
        val split1 = cyrillicStart + 1
        // Split again inside a later 2-byte Cyrillic char using LF+HTAB
        val split2 = cyrillicStart + 15
        val brokenIcsBytes = concatBytes(
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:cyr-fold-1\r\nDTSTART:20260715T100000Z\r\nDTEND:20260715T110000Z\r\n".toByteArray(Charsets.UTF_8),
            rawSummaryBytes.copyOfRange(0, split1),
            byteArrayOf(0x0D, 0x0A, 0x20),
            rawSummaryBytes.copyOfRange(split1, split2),
            byteArrayOf(0x0A, 0x09),
            rawSummaryBytes.copyOfRange(split2, rawSummaryBytes.size),
            "\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n".toByteArray(Charsets.UTF_8)
        )
        val healedEvents = IcsCodec.parse(brokenIcsBytes, defaultZone = ZoneOffset.UTC)
        assertEquals(1, healedEvents.size)
        assertEquals(expectedSummary, healedEvents.first().title)

        // 4. Strict escaping/unescaping & control/bidi stripping
        val specialText = "Line 1, part; path\\sub\nLine 2\r\nLine 3"
        val escaped = IcsCodec.escapeText(specialText)
        assertEquals("Line 1\\, part\\; path\\\\sub\\nLine 2\\nLine 3", escaped)
        assertEquals("Line 1, part; path\\sub\nLine 2\nLine 3", IcsCodec.unescapeText(escaped))
        assertEquals("A\nB\\x", IcsCodec.unescapeText("A\\NB\\x"))
        assertTrue(IcsCodec.isBidiControlChar('\u202E'))
        assertTrue(IcsCodec.isBidiControlChar('\u061C'))
        assertTrue(IcsCodec.isBidiControlChar('\u2066'))
        assertFalse(IcsCodec.isBidiControlChar('A'))
        assertEquals(
            "Safe\tText",
            IcsCodec.stripControlAndBidiChars("\uFEFF\u202E\u0000Safe\t\u0007\u007F\u009F\uD800Text\u2066", allowNewline = false)
        )
        assertEquals(
            "Safe\nText",
            IcsCodec.stripControlAndBidiChars("Safe\n\u202EText", allowNewline = true)
        )

        // 5. Full serialize -> parse round-trip with Cyrillic + special characters + reminder
        val richEvent = makeEvent(
            id = "rt-1",
            date = LocalDate.of(2026, 9, 1),
            startHour = 10,
            endHour = 11,
            title = "Встреча: архитектура, дизайн; ревью\\релиз — квартальный план разработки"
        ).copy(
            description = "Пункт 1, детали;\nПункт 2\\путь\n" + "Подробное описание на русском языке ".repeat(5),
            location = "Переговорная №3, корпус А; этаж 4",
            reminderMinutes = 15,
            attendees = listOf("lead@example.org", "qa@example.org")
        )
        val serializedBytes = IcsCodec.serialize(listOf(richEvent))
        val roundTripped = IcsCodec.parse(serializedBytes, defaultZone = ZoneOffset.UTC)
        assertEquals(1, roundTripped.size)
        assertEquals(richEvent.title, roundTripped.first().title)
        assertEquals(richEvent.description, roundTripped.first().description)
        assertEquals(richEvent.location, roundTripped.first().location)
        assertEquals(15, roundTripped.first().reminderMinutes)
        assertEquals(listOf("lead@example.org", "qa@example.org"), roundTripped.first().attendees)

        // 6. Adversarial bounds prevent OOM / DoS
        assertThrowsIllegalArgument { IcsCodec.parse(ByteArray(IcsCodec.MAX_ICS_BYTES + 1)) }
        assertThrowsIllegalArgument { IcsCodec.decodeIcsBytes(ByteArray(IcsCodec.MAX_ICS_BYTES + 1)) }
        assertThrowsIllegalArgument { IcsCodec.unfoldRawBytes(ByteArray(IcsCodec.MAX_ICS_BYTES + 1)) }

        val tooLongLine = "SUMMARY:" + "A".repeat(IcsCodec.MAX_UNFOLDED_LINE_CHARS + 16)
        assertThrowsIllegalArgument { IcsCodec.unfoldLines(tooLongLine) }

        val deepNesting = buildString {
            repeat(IcsCodec.MAX_NESTING_DEPTH + 1) { append("BEGIN:VEVENT\r\n") }
        }.toByteArray(Charsets.UTF_8)
        assertThrowsIllegalArgument { IcsCodec.parse(deepNesting) }

        val tooManyEventsPayload = buildString {
            append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n")
            repeat(IcsCodec.MAX_EVENTS + 1) { idx ->
                append("BEGIN:VEVENT\r\nUID:e$idx\r\nDTSTART:20260715T100000Z\r\nEND:VEVENT\r\n")
            }
            append("END:VCALENDAR\r\n")
        }.toByteArray(Charsets.UTF_8)
        assertThrowsIllegalArgument { IcsCodec.parse(tooManyEventsPayload) }

        val tooManyEventsList = List(IcsCodec.MAX_EVENTS + 1) { idx ->
            richEvent.copy(id = "bulk-$idx", uid = "bulk-$idx@pharos.local")
        }
        assertThrowsIllegalArgument { IcsCodec.serialize(tooManyEventsList) }
    }

    @Test
    fun reminderScheduler_pureJvmFallbackPrivacySanitizationAndTiming() {
        // Exact alarm scheduling & SecurityException fallback to setAndAllowWhileIdle
        var exactCalls = 0
        var inexactCalls = 0
        val exactMode = CalendarReminderScheduler.executeAlarmScheduleWithFallback(
            canScheduleExact = true,
            scheduleExact = { exactCalls++ },
            scheduleInexact = { inexactCalls++ }
        )
        assertEquals(AlarmScheduleMode.EXACT, exactMode)
        assertEquals(1, exactCalls)
        assertEquals(0, inexactCalls)

        var fallbackCalled = false
        val secFallbackMode = CalendarReminderScheduler.executeAlarmScheduleWithFallback(
            canScheduleExact = true,
            scheduleExact = { throw SecurityException("revoked") },
            scheduleInexact = { fallbackCalled = true }
        )
        assertEquals(AlarmScheduleMode.INEXACT_FALLBACK, secFallbackMode)
        assertTrue(fallbackCalled)

        var exactSkipped = true
        val inexactOnlyMode = CalendarReminderScheduler.executeAlarmScheduleWithFallback(
            canScheduleExact = false,
            scheduleExact = { exactSkipped = false },
            scheduleInexact = { }
        )
        assertEquals(AlarmScheduleMode.INEXACT_FALLBACK, inexactOnlyMode)
        assertTrue(exactSkipped)

        assertEquals(
            AlarmScheduleMode.FAILED,
            CalendarReminderScheduler.executeAlarmScheduleWithFallback(
                canScheduleExact = true,
                scheduleExact = { throw IllegalStateException("limit reached") },
                scheduleInexact = { fail("IllegalStateException should return FAILED without re-invoking") }
            )
        )
        assertEquals(
            AlarmScheduleMode.FAILED,
            CalendarReminderScheduler.executeAlarmScheduleWithFallback(
                canScheduleExact = false,
                scheduleExact = { },
                scheduleInexact = { throw SecurityException("restricted") }
            )
        )

        // Trigger timing & overflow protection
        val startMs = 1_780_000_000_000L
        assertEquals(startMs - 15L * 60_000L, CalendarReminderScheduler.computeTriggerAtMillis(startMs, 15))
        assertNull(CalendarReminderScheduler.computeTriggerAtMillis(startMs, -1))
        assertNull(CalendarReminderScheduler.computeTriggerAtMillis(Long.MIN_VALUE + 1_000L, 10))

        // Reminder text sanitization & surrogate-safe truncation
        assertEquals(
            "Meeting Room 2",
            CalendarReminderScheduler.sanitizeReminderText("\uFEFF\u202E\u0000Meeting\nRoom\t2\uD800\u007F")
        )
        val crlfSanitized = CalendarReminderScheduler.sanitizeReminderText("Line1\r\nLine2")
        assertFalse(crlfSanitized.contains('\r') || crlfSanitized.contains('\n'))
        assertTrue(crlfSanitized.startsWith("Line1") && crlfSanitized.endsWith("Line2"))
        val cappedReminder = CalendarReminderScheduler.sanitizeReminderText("AB$VALID_SUPPLEMENTARY_PAIR", maxLength = 3)
        assertEquals("AB", cappedReminder)
        assertFalse(hasCalendarLoneSurrogate(cappedReminder))

        // Redacted lock-screen public notification copy (RU & EN)
        val (pubRuTitle, pubRuBody) = CalendarReminderScheduler.buildRedactedPublicNotificationText(isRu = true)
        val (pubEnTitle, pubEnBody) = CalendarReminderScheduler.buildRedactedPublicNotificationText(isRu = false)
        assertTrue(pubRuTitle.isNotBlank() && pubRuBody.isNotBlank())
        assertTrue(pubEnTitle.isNotBlank() && pubEnBody.isNotBlank())

        // Content text formatting & tomorrow 09:00 snooze
        val noonUtc = ZonedDateTime.of(2026, 7, 15, 12, 30, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals("12:30 · Room A", CalendarReminderScheduler.formatReminderContentText(noonUtc, "Room A", isRu = false, zone = ZoneOffset.UTC))
        assertEquals("Event reminder", CalendarReminderScheduler.formatReminderContentText(0L, "   ", isRu = false, zone = ZoneOffset.UTC))

        val tomorrow9am = CalendarReminderScheduler.computeTomorrowSnoozeMillis(noonUtc, ZoneOffset.UTC)
        val expectedTomorrow9am = ZonedDateTime.of(2026, 7, 16, 9, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(expectedTomorrow9am, tomorrow9am)

        assertEquals(CalendarReminderScheduler.notificationIdFor(42L), CalendarReminderScheduler.notificationIdFor(42L))
        assertNotEquals(
            CalendarReminderScheduler.requestCodeFor(42L, 0),
            CalendarReminderScheduler.requestCodeFor(42L, 1)
        )
    }

    @Test
    fun widgets_pureJvmUriLabelPrivacyGridAndWindowHelpers() {
        val day = LocalDate.of(2026, 7, 15).toEpochDay()
        assertEquals("pharos://calendar/date", buildCalendarWidgetOpenDateUri(null))
        val dayUri = buildCalendarWidgetOpenDateUri(day)
        assertEquals("pharos://calendar/date?day=$day", dayUri)
        // Widget URI round-trips cleanly through MainActivity's strict deep-link validator
        assertEquals(PharosDeepLink.OpenCalendarDate(day), parseSafeCalendarDeepLink(dayUri))
        assertNull(buildCalendarWidgetOpenDateUri(CALENDAR_WIDGET_MIN_EPOCH_DAY - 1L))
        assertNull(buildCalendarWidgetOpenDateUri(CALENDAR_WIDGET_MAX_EPOCH_DAY + 1L))

        val rc1 = calendarWidgetRequestCode(appWidgetId = 7, slot = 0)
        val rc2 = calendarWidgetRequestCode(appWidgetId = 7, slot = 1)
        val rcHigh = calendarWidgetRequestCode(appWidgetId = Int.MAX_VALUE, slot = 50)
        assertNotEquals(rc1, rc2)
        assertTrue(rc1 >= 0 && rcHigh >= 0)

        // Binder-safe widget label sanitization, capping & surrogate safety
        assertEquals("Team Sync", sanitizeCalendarWidgetLabel("  \uFEFF\u202E\u0000Team\r\n\t  Sync\uD800  "))
        val overMax = "A".repeat(CALENDAR_WIDGET_MAX_LABEL_LENGTH + 40)
        val capped = sanitizeCalendarWidgetLabel(overMax)
        assertTrue(capped.length <= CALENDAR_WIDGET_MAX_LABEL_LENGTH)
        assertTrue(capped.endsWith("\u2026"))

        val surrogateCap = sanitizeCalendarWidgetLabel("ABCD${VALID_SUPPLEMENTARY_PAIR}EF", maxLength = 6)
        assertTrue(surrogateCap.length <= 6)
        assertFalse(hasCalendarLoneSurrogate(surrogateCap))

        // Privacy masking & bar colors
        assertEquals("Личное событие", defaultWidgetPrivateEventLabel(Locale.forLanguageTag("ru-RU")))
        assertEquals("Private event", defaultWidgetPrivateEventLabel(Locale.US))

        val privateEvent = makeEvent("p1", LocalDate.of(2026, 7, 15), 10, 11, title = "Confidential Visit").copy(isPrivate = true)
        assertEquals("Private event", formatCalendarWidgetEventTitle(privateEvent, "Private event", "Untitled"))
        assertEquals("Untitled", formatCalendarWidgetTitle("  \u202E  ", isPrivate = false, privateLabel = "Private event", untitledLabel = "Untitled"))
        assertEquals("Public Sync", formatCalendarWidgetTitle("Public Sync", isPrivate = false, privateLabel = "Private event", untitledLabel = "Untitled"))

        assertEquals(CALENDAR_WIDGET_COLOR_DEFAULT_TEAL, normalizeCalendarWidgetOpaqueColor(0))
        assertEquals(0xFF123456.toInt(), normalizeCalendarWidgetOpaqueColor(0x00123456))
        assertEquals(CALENDAR_WIDGET_COLOR_BAR_MUTED, resolveCalendarWidgetBarColor(0xFF123456.toInt(), isCompleted = false, isPrivate = true))
        assertEquals(CALENDAR_WIDGET_COLOR_BAR_MUTED, resolveCalendarWidgetBarColor(0xFF123456.toInt(), isCompleted = true, isPrivate = false))
        assertEquals(0xFF123456.toInt(), resolveCalendarWidgetBarColor(0x00123456, isCompleted = false, isPrivate = false))

        // Midnight refresh schedule & visible window filtering
        val today = LocalDate.of(2026, 7, 15)
        val expectedMidnight = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + 5_000L
        assertEquals(expectedMidnight, computeNextMidnightRefreshMillis(today, ZoneOffset.UTC))

        val winStart = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val winEnd = today.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val inWin = makeEvent("w1", today, 10, 11, calendarId = "local:1")
        val hiddenCal = makeEvent("w2", today, 10, 11, calendarId = "local:hidden")
        val outOfWin = makeEvent("w3", today.plusDays(10), 10, 11, calendarId = "local:1")
        val recurringOut = outOfWin.copy(id = "w4", rrule = "FREQ=DAILY")
        assertEquals(
            listOf("w1", "w4"),
            filterCalendarWidgetEventsInWindow(listOf(inWin, hiddenCal, outOfWin, recurringOut), setOf("local:1"), winStart, winEnd).map { it.id }
        )

        // Agenda widget upcoming filter & header
        val nowMs = ZonedDateTime.of(2026, 7, 15, 12, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
        val pastToday = makeOccurrence("past", today, 9, 10)
        val ongoingToday = makeOccurrence("now", today, 11, 13)
        val allDayToday = makeOccurrence("allday", today, 0, 24, isAllDay = true)
        val tomorrow = makeOccurrence("tom", today.plusDays(1), 8, 9)
        val upcoming = filterUpcomingAgendaOccurrences(
            occurrences = listOf(pastToday, ongoingToday, allDayToday, tomorrow),
            today = today,
            nowMillis = nowMs,
            maxRows = 2
        )
        assertEquals(2, upcoming.size)
        assertEquals(listOf("now", "allday"), upcoming.map { it.event.id })
        assertEquals(5, AGENDA_WIDGET_MAX_ROWS)
        assertTrue(formatAgendaWidgetHeaderDate(today, Locale.US).isNotBlank())

        // CompactMonthWidgetProvider: strictly Monday-first 42-cell grid across Mon/Sun/Wed month starts
        assertEquals(42, COMPACT_MONTH_GRID_CELLS)
        for (month in listOf(YearMonth.of(2026, 6), YearMonth.of(2026, 3), YearMonth.of(2026, 7))) {
            val start = computeCompactMonthGridStart(month)
            assertEquals("Grid for $month must start on Monday", DayOfWeek.MONDAY, start.dayOfWeek)
            val dates = buildCompactMonthGridDates(month)
            assertEquals(COMPACT_MONTH_GRID_CELLS, dates.size)
            assertEquals(DayOfWeek.MONDAY, dates.first().dayOfWeek)
            assertEquals(DayOfWeek.SUNDAY, dates.last().dayOfWeek)
            assertTrue("Grid for $month must include first day of month", month.atDay(1) in dates)
            assertTrue("Grid for $month must include last day of month", month.atEndOfMonth() in dates)
        }

        val completedTask = makeOccurrence("ct", today, 10, 11).let {
            it.copy(event = it.event.copy(isTask = true, isCompleted = true))
        }
        val activeEvent = makeOccurrence("ae", today.plusDays(1), 10, 11)
        assertEquals(setOf(today.plusDays(1)), extractCompactMonthEventDates(listOf(completedTask, activeEvent)))
        assertTrue(formatCompactMonthWidgetTitle(YearMonth.of(2026, 7), Locale.forLanguageTag("ru-RU")).isNotBlank())
    }

    @Test
    fun reminderAndWidgets_staticSecurityAndZeroSlopGuards() {
        val flagMutableToken = "FLAG_" + "MUTABLE"
        val useExactAlarmToken = "USE_EXACT_" + "ALARM"
        val worldReadableToken = "MODE_WORLD_" + "READABLE"
        val worldWriteableToken = "MODE_WORLD_" + "WRITEABLE"

        val pendingIntentFiles = listOf(
            "reminder/CalendarReminderScheduler.kt",
            "widget/AgendaWidgetProvider.kt",
            "widget/CompactMonthWidgetProvider.kt",
            "widget/CalendarWidgetUpdater.kt"
        )
        for (relPath in pendingIntentFiles) {
            val src = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertFalse("$relPath must have zero $flagMutableToken", src.contains(flagMutableToken))
            assertTrue("$relPath must enforce PendingIntent.FLAG_IMMUTABLE", src.contains("FLAG_IMMUTABLE"))
            assertFalse("$relPath must have zero $useExactAlarmToken", src.contains(useExactAlarmToken))
            assertTrue("$relPath must handle SecurityException", src.contains("SecurityException"))
        }

        val reminderSrc = resolveSourceFile("reminder/CalendarReminderScheduler.kt").readText(Charsets.UTF_8)
        assertTrue("CalendarReminderScheduler must enforce VISIBILITY_PRIVATE", reminderSrc.contains("NotificationCompat.VISIBILITY_PRIVATE"))
        assertTrue("CalendarReminderScheduler must attach redacted publicVersion", reminderSrc.contains("setPublicVersion("))
        assertTrue("CalendarReminderScheduler must check canScheduleExactAlarms()", reminderSrc.contains("canScheduleExactAlarms()"))
        assertTrue("CalendarReminderScheduler must fall back to setAndAllowWhileIdle()", reminderSrc.contains("setAndAllowWhileIdle("))

        val manifestSrc = resolveManifestFile().readText(Charsets.UTF_8)
        assertFalse("AndroidManifest.xml must have zero $useExactAlarmToken", manifestSrc.contains(useExactAlarmToken))
        assertTrue("AndroidManifest.xml must declare allowBackup=false", manifestSrc.contains("""android:allowBackup="false""""))

        for (widgetRel in listOf("widget/AgendaWidgetProvider.kt", "widget/CompactMonthWidgetProvider.kt")) {
            val src = resolveSourceFile(widgetRel).readText(Charsets.UTF_8)
            assertTrue("$widgetRel must use goAsync()", src.contains("goAsync()"))
            assertTrue("$widgetRel must guarantee pendingResult?.finish()", src.contains("pendingResult?.finish()"))
            assertTrue("$widgetRel must use daemon worker thread", src.contains("isDaemon = true"))
            assertTrue("$widgetRel must use SupervisorJob()", src.contains("SupervisorJob()"))
            assertTrue("$widgetRel must use FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE", src.contains("PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE"))
        }

        val monthWidgetSrc = resolveSourceFile("widget/CompactMonthWidgetProvider.kt").readText(Charsets.UTF_8)
        assertTrue("CompactMonthWidgetProvider must enforce Monday-first week", monthWidgetSrc.contains("DayOfWeek.MONDAY"))
        assertTrue("CompactMonthWidgetProvider must start headers with Monday", monthWidgetSrc.contains("R.string.widget_month_dow_mon"))

        // Zero AI traces, zero emojis, zero world modes, zero Log.* across all 9 W23 files
        val aiTokens = listOf(
            "cl" + "aude",
            "anth" + "ropic",
            "co" + "dex",
            "open" + "ai",
            "chat" + "gpt",
            "ge" + "mini",
            "co" + "pilot",
            "anti" + "gravity",
            "co-authored-" + "by"
        )
        val aiRegex = Regex("\\b(${aiTokens.joinToString("|")})\\b", RegexOption.IGNORE_CASE)
        val logCallRegex = Regex("""\bLog\.[vdiwe]\s*\(""")

        for (relPath in ALL_WAVE23_FILES) {
            val src = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            assertFalse("$relPath must not contain $worldReadableToken", src.contains(worldReadableToken))
            assertFalse("$relPath must not contain $worldWriteableToken", src.contains(worldWriteableToken))
            assertFalse("$relPath must not contain Log.* calls", logCallRegex.containsMatchIn(src))
            assertFalse("$relPath must contain zero AI traces", aiRegex.containsMatchIn(src))
            assertFalse("$relPath must contain zero emojis", containsEmojiCodePoint(src))
        }
    }

    private fun makeEvent(
        id: String,
        date: LocalDate,
        startHour: Int,
        endHour: Int,
        title: String = "Event $id",
        calendarId: String = "local:1",
        source: CalendarSource = CalendarSource.LOCAL,
        isAllDay: Boolean = false
    ): CalendarEvent {
        val startMillis = ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, startHour, 0, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val endMillis = if (endHour >= 24) {
            val next = date.plusDays(1)
            ZonedDateTime.of(next.year, next.monthValue, next.dayOfMonth, 0, 0, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        } else {
            ZonedDateTime.of(date.year, date.monthValue, date.dayOfMonth, endHour, 0, 0, 0, ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        return CalendarEvent(
            id = id,
            uid = "$id@pharos.local",
            calendarId = calendarId,
            title = title,
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = "UTC",
            isAllDay = isAllDay,
            source = source
        )
    }

    private fun makeOccurrence(
        id: String,
        date: LocalDate,
        startHour: Int,
        endHour: Int,
        isAllDay: Boolean = false
    ): ExpandedOccurrence {
        val event = makeEvent(id, date, startHour, endHour, isAllDay = isAllDay)
        return ExpandedOccurrence(
            event = event,
            instanceKey = "$id@${event.startEpochMillis}:$date",
            startEpochMillis = event.startEpochMillis,
            endEpochMillis = event.endEpochMillis,
            displayDate = date,
            isAllDay = isAllDay,
            isMultiDay = false,
            isContinuation = false
        )
    }

    private fun concatBytes(vararg chunks: ByteArray): ByteArray {
        val total = chunks.sumOf { it.size }
        val result = ByteArray(total)
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, result, offset, chunk.size)
            offset += chunk.size
        }
        return result
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException to be thrown")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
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

    private fun resolveManifestFile(): File {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app-calendar/src/main/AndroidManifest.xml")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected manifest paths exist: ${candidates.joinToString()}")
    }

    private companion object {
        // U+1D400 MATHEMATICAL BOLD CAPITAL A (4-byte UTF-8, valid UTF-16 surrogate pair, non-emoji)
        const val VALID_SUPPLEMENTARY_PAIR = "\uD835\uDC00"

        val STRICT_800_LOC_FILES = listOf(
            "ui/CalendarViewModel.kt",
            "ui/CalendarViewModelSupport.kt",
            "ui/PharosCalendarNav.kt",
            "MainActivity.kt",
            "widget/AgendaWidgetProvider.kt",
            "widget/CompactMonthWidgetProvider.kt",
            "widget/CalendarWidgetUpdater.kt"
        )

        val ALL_WAVE23_FILES = listOf(
            "ui/CalendarViewModel.kt",
            "ui/CalendarViewModelSupport.kt",
            "ui/PharosCalendarNav.kt",
            "MainActivity.kt",
            "core/IcsCodec.kt",
            "reminder/CalendarReminderScheduler.kt",
            "widget/AgendaWidgetProvider.kt",
            "widget/CompactMonthWidgetProvider.kt",
            "widget/CalendarWidgetUpdater.kt"
        )
    }
}
