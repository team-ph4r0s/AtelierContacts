package team.pharos.clock

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.AlarmCountdownParts
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.FRI_BIT
import team.pharos.clock.core.MON_BIT
import team.pharos.clock.core.SAT_BIT
import team.pharos.clock.core.SUN_BIT
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.WED_BIT
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.WEEKENDS_MASK
import team.pharos.clock.core.WorldClockCity
import team.pharos.clock.core.clampAlarmHour
import team.pharos.clock.core.clampAlarmMinute
import team.pharos.clock.core.computeCountdownParts
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.core.formatRemainingUntil
import team.pharos.clock.core.formatRepeatSummary
import team.pharos.clock.core.safeDeltaMillis
import team.pharos.clock.core.sanitizeRepeatDaysMask
import team.pharos.clock.data.ActiveTimerEntity
import team.pharos.clock.data.StopwatchStateEntity
import team.pharos.clock.ui.ALARM_ACTION_COOLDOWN_MS
import team.pharos.clock.ui.ALARM_LABEL_MAX_LENGTH
import team.pharos.clock.ui.AlarmChallengeFeedback
import team.pharos.clock.ui.CLOCK_RELEASES_URL
import team.pharos.clock.ui.CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS
import team.pharos.clock.ui.CLOCK_VM_MAX_SNOOZE_MINUTES
import team.pharos.clock.ui.CLOCK_VM_MAX_STOPWATCH_LAPS
import team.pharos.clock.ui.CLOCK_VM_MAX_STOPWATCH_MILLIS
import team.pharos.clock.ui.CLOCK_VM_MAX_TIMER_DURATION_SECONDS
import team.pharos.clock.ui.CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS
import team.pharos.clock.ui.CLOCK_VM_MIN_SNOOZE_MINUTES
import team.pharos.clock.ui.CLOCK_VM_ONE_MINUTE_MILLIS
import team.pharos.clock.ui.ClockFabAction
import team.pharos.clock.ui.ClockPermissionNotice
import team.pharos.clock.ui.ClockSubTab
import team.pharos.clock.ui.ClockTabIconKey
import team.pharos.clock.ui.ClockTabLabelKey
import team.pharos.clock.ui.ClockVmGenerationTracker
import team.pharos.clock.ui.PharosClockTab
import team.pharos.clock.ui.WORLD_CLOCK_SCRUB_MAX_MINUTES
import team.pharos.clock.ui.WORLD_CLOCK_SCRUB_MIN_MINUTES
import team.pharos.clock.ui.alarmBuildEditedDraft
import team.pharos.clock.ui.alarmBuildGradualVolumeOptions
import team.pharos.clock.ui.alarmBuildSnoozeOptions
import team.pharos.clock.ui.alarmEvaluateMathAnswer
import team.pharos.clock.ui.alarmIsRussianLocale
import team.pharos.clock.ui.alarmListItemKey
import team.pharos.clock.ui.alarmNormalizePreviewMode
import team.pharos.clock.ui.alarmSanitizeLabel
import team.pharos.clock.ui.alarmSanitizeMathAnswerInput
import team.pharos.clock.ui.alarmSanitizeRingtoneUri
import team.pharos.clock.ui.alarmShouldRunDebouncedAction
import team.pharos.clock.ui.alarmToggleRepeatDay
import team.pharos.clock.ui.clockBottomTabSpecs
import team.pharos.clock.ui.clockNavLocalized
import team.pharos.clock.ui.clockUpdateOfflineMessage
import team.pharos.clock.ui.clockVmAddOneMinuteTimerItem
import team.pharos.clock.ui.clockVmAlarmGuardKey
import team.pharos.clock.ui.clockVmBuildActiveTimerEntity
import team.pharos.clock.ui.clockVmClampGradualVolumeSeconds
import team.pharos.clock.ui.clockVmClampSnoozeMinutes
import team.pharos.clock.ui.clockVmClampTimerDurationSeconds
import team.pharos.clock.ui.clockVmComputeStopwatchElapsedMillis
import team.pharos.clock.ui.clockVmCreateNextStopwatchLap
import team.pharos.clock.ui.clockVmDecodeStopwatchLapsJson
import team.pharos.clock.ui.clockVmEncodeStopwatchLapsJson
import team.pharos.clock.ui.clockVmEvaluateTimerTick
import team.pharos.clock.ui.clockVmFormatSyncConflictsMessage
import team.pharos.clock.ui.clockVmGenerateTimerPresetUid
import team.pharos.clock.ui.clockVmLocalizedText
import team.pharos.clock.ui.clockVmNormalizeAlarmForSave
import team.pharos.clock.ui.clockVmResetTimerItem
import team.pharos.clock.ui.clockVmResolveRestoredStopwatch
import team.pharos.clock.ui.clockVmRestoreActiveTimerEntity
import team.pharos.clock.ui.clockVmSanitizeUserMessage
import team.pharos.clock.ui.clockVmShouldApplyGeneration
import team.pharos.clock.ui.clockVmTogglePauseTimerItem
import team.pharos.clock.ui.clockVmWipePassphrase
import team.pharos.clock.ui.cloudSignInUnavailableMessage
import team.pharos.clock.ui.computeAlarmTargetEpochDay
import team.pharos.clock.ui.computeNextAlarmSummary
import team.pharos.clock.ui.computeWorldClockScrubbedEpochMillis
import team.pharos.clock.ui.computeWorldClockSnapshot
import team.pharos.clock.ui.filterWorldCityOptions
import team.pharos.clock.ui.formatAlarmGradualVolumeHint
import team.pharos.clock.ui.formatAlarmLocalTime
import team.pharos.clock.ui.formatAlarmRingsInBanner
import team.pharos.clock.ui.formatWorldClockTime
import team.pharos.clock.ui.humanizeClockMessage
import team.pharos.clock.ui.isClockEmptyStateCtaVisible
import team.pharos.clock.ui.resolveClockDeepLinkTarget
import team.pharos.clock.ui.resolveClockFabAction
import team.pharos.clock.ui.resolveClockPermissionNotice
import team.pharos.clock.ui.resolveClockTopBarLabelKey
import team.pharos.clock.ui.resolveClockUpdateOutcome
import team.pharos.clock.ui.resolveWorldZoneId
import team.pharos.clock.ui.shouldShowClockFab
import team.pharos.clock.ui.snapWorldClockScrubMinutes
import team.pharos.clock.ui.validateClockGitHubReleaseUrl
import team.pharos.clock.ui.worldClockItemKey
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdateFailureReason

class ClockWave25Test {

    private val utc: ZoneId = ZoneId.of("UTC")
    private val newYork: ZoneId = ZoneId.of("America/New_York")
    private val enLocale: Locale = Locale.US
    private val ruLocale: Locale = Locale("ru", "RU")

    private fun sampleAlarm(
        id: Long = 1L,
        uid: String = "alarm-1",
        hour: Int = 7,
        minute: Int = 30,
        label: String = "Morning",
        repeatDaysMask: Int = 0,
        isEnabled: Boolean = true,
        skipNextTriggerEpochMillis: Long? = null,
        ringtoneUri: String? = null
    ): AlarmItem = AlarmItem(
        id = id,
        uid = uid,
        hour = hour,
        minute = minute,
        label = label,
        repeatDaysMask = repeatDaysMask,
        isEnabled = isEnabled,
        skipNextTriggerEpochMillis = skipNextTriggerEpochMillis,
        ringtoneUri = ringtoneUri
    )

    // -------------------------------------------------------------------------
    // 1. AlarmSchedulerMath: DST spring-forward/fall-back, clamping, countdown
    // -------------------------------------------------------------------------

    @Test
    fun alarmSchedulerMath_dstSpringForwardGapShiftsPostGapForOneShotAndRepeating() {
        // 2026-03-08 America/New_York springs forward from 02:00 EST (-05:00) to 03:00 EDT (-04:00).
        val now = ZonedDateTime.of(2026, 3, 8, 1, 15, 0, 0, newYork).toInstant().toEpochMilli()
        val expected = ZonedDateTime.of(
            LocalDateTime.of(2026, 3, 8, 3, 30),
            newYork
        ).toInstant().toEpochMilli()

        val oneShotTrigger = computeNextTriggerMillis(sampleAlarm(hour = 2, minute = 30), now, newYork)
        val repeatingTrigger = computeNextTriggerMillis(
            sampleAlarm(hour = 2, minute = 30, repeatDaysMask = SUN_BIT),
            now,
            newYork
        )

        assertEquals(expected, oneShotTrigger)
        assertEquals(expected, repeatingTrigger)
    }

    @Test
    fun alarmSchedulerMath_dstFallBackOverlapHonorsEarlierOffsetAndAvoidsRepeatingDoubleFire() {
        // 2026-11-01 America/New_York falls back from 02:00 EDT (-04:00) to 01:00 EST (-05:00).
        val earlierOffset = ZoneOffset.ofHours(-4)
        val laterOffset = ZoneOffset.ofHours(-5)
        val earlierTarget = ZonedDateTime.ofLocal(
            LocalDateTime.of(2026, 11, 1, 1, 30), newYork, earlierOffset
        ).toInstant().toEpochMilli()
        val laterTarget = ZonedDateTime.ofLocal(
            LocalDateTime.of(2026, 11, 1, 1, 30), newYork, laterOffset
        ).toInstant().toEpochMilli()
        val nextDayTarget = ZonedDateTime.ofLocal(
            LocalDateTime.of(2026, 11, 2, 1, 30), newYork, laterOffset
        ).toInstant().toEpochMilli()

        val beforeOverlap = ZonedDateTime.ofLocal(
            LocalDateTime.of(2026, 11, 1, 0, 30), newYork, earlierOffset
        ).toInstant().toEpochMilli()
        assertEquals(
            earlierTarget,
            computeNextTriggerMillis(sampleAlarm(hour = 1, minute = 30), beforeOverlap, newYork)
        )

        // Already inside later offset (-05:00) at 01:15:
        // one-shot honors upcoming 01:30 EST; repeating advances to next day to avoid firing twice.
        val insideLaterOffset = ZonedDateTime.ofLocal(
            LocalDateTime.of(2026, 11, 1, 1, 15), newYork, laterOffset
        ).toInstant().toEpochMilli()
        assertEquals(
            laterTarget,
            computeNextTriggerMillis(sampleAlarm(hour = 1, minute = 30, repeatDaysMask = 0), insideLaterOffset, newYork)
        )
        assertEquals(
            nextDayTarget,
            computeNextTriggerMillis(
                sampleAlarm(hour = 1, minute = 30, repeatDaysMask = ALL_DAYS_MASK),
                insideLaterOffset,
                newYork
            )
        )
    }

    @Test
    fun alarmSchedulerMath_clampsInvalidHourMinuteAndSanitizesRepeatMasks() {
        assertEquals(0, clampAlarmHour(-10))
        assertEquals(23, clampAlarmHour(99))
        assertEquals(0, clampAlarmMinute(-5))
        assertEquals(59, clampAlarmMinute(125))
        assertEquals(0, sanitizeRepeatDaysMask(-1))
        assertEquals(0, sanitizeRepeatDaysMask(128))
        assertEquals(MON_BIT or FRI_BIT, sanitizeRepeatDaysMask(MON_BIT or FRI_BIT or 512))

        // Out-of-range hour/minute clamped to 23:59 on same day; high-bit-only mask treated as one-shot.
        val now = ZonedDateTime.of(2026, 6, 1, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
        val expected = ZonedDateTime.of(2026, 6, 1, 23, 59, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(
            expected,
            computeNextTriggerMillis(
                sampleAlarm(hour = 42, minute = 99, repeatDaysMask = 256),
                now,
                utc
            )
        )

        // Repeating Mon/Wed/Fri skipping Monday advances to Wednesday.
        val monMorning = ZonedDateTime.of(2026, 6, 1, 6, 0, 0, 0, utc).toInstant().toEpochMilli()
        val monTrigger = ZonedDateTime.of(2026, 6, 1, 7, 30, 0, 0, utc).toInstant().toEpochMilli()
        val wedTrigger = ZonedDateTime.of(2026, 6, 3, 7, 30, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(
            wedTrigger,
            computeNextTriggerMillis(
                sampleAlarm(
                    hour = 7,
                    minute = 30,
                    repeatDaysMask = MON_BIT or WED_BIT or FRI_BIT,
                    skipNextTriggerEpochMillis = monTrigger
                ),
                monMorning,
                utc
            )
        )
        assertEquals("Once", formatRepeatSummary(-5, isRu = false))
        assertEquals("По будням", formatRepeatSummary(WEEKDAYS_MASK or 1024, isRu = true))
    }

    @Test
    fun alarmSchedulerMath_countdownPartsAndOverflowProtection() {
        val base = 1_000_000L
        val twoDaysThreeHoursTenMin = ((2L * 24L + 3L) * 60L + 10L) * 60_000L
        val parts = computeCountdownParts(base + twoDaysThreeHoursTenMin, base)
        assertEquals(AlarmCountdownParts(days = 2, hours = 3, minutes = 10), parts)
        assertEquals(51, parts.totalHours)
        assertEquals(51 to 10, formatRemainingUntil(base + twoDaysThreeHoursTenMin, base))

        // Past or equal triggers clamp to zero.
        assertEquals(AlarmCountdownParts(0, 0, 0), computeCountdownParts(base, base))
        assertEquals(AlarmCountdownParts(0, 0, 0), computeCountdownParts(base - 60_000L, base))
        assertEquals(0L, safeDeltaMillis(100L, 200L))
        // Overflow near Long bounds saturates safely without throwing or wrapping negative.
        assertEquals(Long.MAX_VALUE, safeDeltaMillis(Long.MAX_VALUE, -100L))
        val maxParts = computeCountdownParts(Long.MAX_VALUE, -100L)
        assertTrue(maxParts.days > 0)
        assertTrue(maxParts.totalHours > 0)
    }

    // -------------------------------------------------------------------------
    // 2. w25-clock-world: AlarmScheduler & WorldClockScreen pure-JVM helpers
    // -------------------------------------------------------------------------

    @Test
    fun alarmScheduler_reschedulePlanAndValidationHelpers() {
        val now = ZonedDateTime.of(2026, 6, 1, 6, 0, 0, 0, utc).toInstant().toEpochMilli()
        val enabledValid = sampleAlarm(id = 10L, uid = "a10", hour = 7, minute = 0, isEnabled = true)
        val disabledValid = sampleAlarm(id = 11L, uid = "a11", hour = 8, minute = 0, isEnabled = false)
        val invalidId = sampleAlarm(id = 0L, uid = "a0", hour = 9, minute = 0, isEnabled = true)

        val plan = AlarmScheduler.planEnabledAlarmReschedule(
            listOf(enabledValid, disabledValid, invalidId),
            now,
            utc
        )
        assertEquals(1, plan.toSchedule.size)
        assertEquals(10L, plan.toSchedule.first().first.id)
        assertEquals(listOf(11L), plan.toCancelIds)
        assertEquals(1, plan.skippedInvalidCount)

        assertTrue(AlarmScheduler.isValidScheduleId(1L))
        assertFalse(AlarmScheduler.isValidScheduleId(0L))
        assertFalse(AlarmScheduler.isValidScheduleId(-4L))

        assertEquals(
            "content://media/internal/audio/media/42",
            AlarmScheduler.sanitizeRingtoneUri("  content://media/internal/audio/media/42  ")
        )
        assertNull(AlarmScheduler.sanitizeRingtoneUri("   "))
        assertNull(AlarmScheduler.sanitizeRingtoneUri("content://bad\nuri"))

        assertEquals(Long.MAX_VALUE, AlarmScheduler.safeAddElapsedMillis(Long.MAX_VALUE - 10L, 100L))
        assertEquals(500L, AlarmScheduler.safeAddElapsedMillis(-20L, 500L))
    }

    @Test
    fun worldClockScreen_scrubberSnapshotZoneCacheAndCityFiltering() {
        assertEquals(0, snapWorldClockScrubMinutes(Float.NaN))
        assertEquals(0, snapWorldClockScrubMinutes(Float.POSITIVE_INFINITY))
        assertEquals(WORLD_CLOCK_SCRUB_MIN_MINUTES, snapWorldClockScrubMinutes(-9999f))
        assertEquals(WORLD_CLOCK_SCRUB_MAX_MINUTES, snapWorldClockScrubMinutes(9999f))
        assertEquals(30, snapWorldClockScrubMinutes(24f))
        assertEquals(-15, snapWorldClockScrubMinutes(-20f))

        val baseEpoch = 1_780_000_123_456L
        assertEquals(baseEpoch, computeWorldClockScrubbedEpochMillis(baseEpoch, 0))
        val shifted = computeWorldClockScrubbedEpochMillis(baseEpoch, 60)
        assertEquals(0L, Math.floorMod(shifted, 60_000L))
        assertEquals(baseEpoch - Math.floorMod(baseEpoch, 60_000L) + 3_600_000L, shifted)

        assertEquals("id:7", worldClockItemKey(WorldClockCity(7L, "Asia/Tokyo", "Tokyo", "Токио")))
        assertEquals("zone:Asia/Tokyo", worldClockItemKey(WorldClockCity(0L, "Asia/Tokyo", "Tokyo", "Токио")))
        assertEquals(utc, resolveWorldZoneId(""))
        assertEquals(utc, resolveWorldZoneId("Mars/Olympus_Mons"))
        assertEquals(ZoneId.of("Asia/Tokyo"), resolveWorldZoneId("Asia/Tokyo"))

        val instant = Instant.parse("2026-06-01T22:15:30Z")
        val snap = computeWorldClockSnapshot(
            instant = instant,
            cityZoneId = "Asia/Tokyo",
            localDate = LocalDate.of(2026, 6, 1),
            localOffsetSeconds = 0,
            use24Hour = true,
            includeSeconds = false,
            locale = enLocale
        )
        assertEquals(1L, snap.diffDays)
        assertEquals(9 * 3600, snap.offsetDiffSeconds)
        assertEquals("07:15", snap.timeText)
        assertEquals("07:15:30", formatWorldClockTime(LocalTime.of(7, 15, 30), true, true, enLocale))

        val ruMatches = filterWorldCityOptions("Токио", isRu = true)
        assertTrue(ruMatches.any { it.zoneId == "Asia/Tokyo" })
        val enMatches = filterWorldCityOptions("America/New_York", isRu = false)
        assertTrue(enMatches.any { it.nameEn == "New York" })
    }

    // -------------------------------------------------------------------------
    // 3. w25-clock-alarms: banner, debounce, sanitization, draft, challenge
    // -------------------------------------------------------------------------

    @Test
    fun alarmsHelpers_ringsInBannerDebounceAndNextSummary() {
        assertTrue(alarmIsRussianLocale(ruLocale))
        assertFalse(alarmIsRussianLocale(enLocale))

        assertEquals("Rings in less than a minute", formatAlarmRingsInBanner(0, 0, enLocale))
        assertEquals("Звонок меньше чем через минуту", formatAlarmRingsInBanner(0, 0, ruLocale))
        assertEquals("Rings in 5 h 20 m", formatAlarmRingsInBanner(5, 20, enLocale))
        assertEquals("Звонок через 5 ч 20 мин", formatAlarmRingsInBanner(5, 20, ruLocale))
        assertEquals("Rings in 2 d 1 h 5 m", formatAlarmRingsInBanner(49, 5, enLocale))
        assertEquals("Звонок через 2 дн. 1 ч 5 мин", formatAlarmRingsInBanner(49, 5, ruLocale))

        assertTrue(alarmShouldRunDebouncedAction(null, 100L))
        assertFalse(alarmShouldRunDebouncedAction(1000L, 1000L + ALARM_ACTION_COOLDOWN_MS - 1L))
        assertTrue(alarmShouldRunDebouncedAction(1000L, 1000L + ALARM_ACTION_COOLDOWN_MS))
        assertTrue(alarmShouldRunDebouncedAction(1000L, 500L))

        assertEquals("alarm:id:9", alarmListItemKey(sampleAlarm(id = 9L), 0))
        assertEquals("alarm:uid:abc", alarmListItemKey(sampleAlarm(id = 0L, uid = " abc "), 2))
        assertEquals("alarm:idx:3", alarmListItemKey(sampleAlarm(id = 0L, uid = "   "), 3))

        val now = ZonedDateTime.of(2026, 6, 1, 6, 0, 0, 0, utc).toInstant().toEpochMilli()
        val summary = computeNextAlarmSummary(
            listOf(
                sampleAlarm(id = 1L, hour = 9, minute = 0, isEnabled = true),
                sampleAlarm(id = 2L, hour = 6, minute = 15, isEnabled = false),
                sampleAlarm(id = 3L, hour = 7, minute = 30, isEnabled = true)
            ),
            now,
            utc
        )
        assertNotNull(summary)
        assertEquals(3L, summary!!.alarm.id)
        assertEquals(1, summary.hoursRemaining)
        assertEquals(30, summary.minutesRemaining)
        assertNull(computeNextAlarmSummary(listOf(sampleAlarm(isEnabled = false)), now, utc))
        assertEquals("07:05", formatAlarmLocalTime(7, 5, use24Hour = true, locale = enLocale))
        assertEquals(LocalDate.of(2026, 6, 1).toEpochDay(), computeAlarmTargetEpochDay(sampleAlarm(hour = 8, minute = 0), now, utc))
    }

    @Test
    fun alarmsHelpers_sanitizationOptionsDraftAndChallengeValidation() {
        assertEquals("Wake up", alarmSanitizeLabel("  Wake\nup  "))
        val sanitizedCrLf = alarmSanitizeLabel("a\r\nb")
        assertFalse(sanitizedCrLf.contains('\r') || sanitizedCrLf.contains('\n'))
        assertEquals(ALARM_LABEL_MAX_LENGTH, alarmSanitizeLabel("a".repeat(200)).length)

        assertEquals("content://settings/system/alarm_alert", alarmSanitizeRingtoneUri("content://settings/system/alarm_alert"))
        assertEquals("android.resource://team.pharos.clock/1", alarmSanitizeRingtoneUri("android.resource://team.pharos.clock/1"))
        assertNull(alarmSanitizeRingtoneUri("file:///etc/passwd"))
        assertNull(alarmSanitizeRingtoneUri("javascript:alert(1)"))

        assertEquals(listOf(5, 7, 10, 15, 20, 30), alarmBuildSnoozeOptions(7))
        assertEquals(listOf(0, 15, 30, 45, 60), alarmBuildGradualVolumeOptions(45))
        assertEquals(MON_BIT or SAT_BIT, alarmToggleRepeatDay(MON_BIT, SAT_BIT))
        assertEquals(0, alarmToggleRepeatDay(MON_BIT, MON_BIT))
        assertTrue(formatAlarmGradualVolumeHint(0, enLocale).contains("full"))
        assertTrue(formatAlarmGradualVolumeHint(30, ruLocale).contains("30"))

        val existing = sampleAlarm(
            id = 5L,
            uid = "keep-uid",
            hour = 7,
            minute = 0,
            isEnabled = false,
            skipNextTriggerEpochMillis = 123456L
        )
        val sameSchedule = alarmBuildEditedDraft(
            initialAlarm = existing,
            hour = 7,
            minute = 0,
            label = "Edited",
            repeatDaysMask = 0,
            snoozeMinutes = 12,
            gradualVolumeSeconds = 20,
            dismissMode = DismissMode.MATH_EASY,
            vibrate = false,
            ringtoneUri = "content://media/1"
        )
        assertEquals(123456L, sameSchedule.skipNextTriggerEpochMillis)
        assertFalse(sameSchedule.isEnabled)

        val changedSchedule = alarmBuildEditedDraft(
            initialAlarm = existing,
            hour = 8,
            minute = 15,
            label = "Moved",
            repeatDaysMask = WEEKENDS_MASK,
            snoozeMinutes = 999,
            gradualVolumeSeconds = -5,
            dismissMode = DismissMode.SHAKE,
            vibrate = true,
            ringtoneUri = "file:///bad"
        )
        assertNull(changedSchedule.skipNextTriggerEpochMillis)
        assertEquals(60, changedSchedule.snoozeMinutes)
        assertEquals(0, changedSchedule.gradualVolumeSeconds)
        assertNull(changedSchedule.ringtoneUri)

        assertEquals(DismissMode.MATH_EASY, alarmNormalizePreviewMode(DismissMode.NONE))
        assertEquals(DismissMode.SHAKE, alarmNormalizePreviewMode(DismissMode.SHAKE))
        assertEquals("-42", alarmSanitizeMathAnswerInput(" -4a-2b "))
        assertEquals("1234", alarmSanitizeMathAnswerInput("123456", maxLength = 4))
        assertEquals(AlarmChallengeFeedback.CORRECT, alarmEvaluateMathAnswer(" -42 ", -42))
        assertEquals(AlarmChallengeFeedback.INCORRECT, alarmEvaluateMathAnswer("42", -42))
    }

    // -------------------------------------------------------------------------
    // 4. w25-clock-nav: P1-CL1 tabs, FAB empty-state hide, notices, URLs, copy
    // -------------------------------------------------------------------------

    @Test
    fun navHelpers_p1Cl1FourTabsAlignedAndFabHiddenOnEmptyState() {
        val specs = clockBottomTabSpecs()
        assertEquals(4, specs.size)
        assertEquals(
            listOf(PharosClockTab.CLOCK, PharosClockTab.TIMERS, PharosClockTab.STOPWATCH, PharosClockTab.SETTINGS),
            specs.map { it.tab }
        )
        assertEquals(ClockTabLabelKey.ALARMS, specs.first().labelKey)
        assertEquals(ClockTabIconKey.ALARM, specs.first().iconKey)
        assertEquals(ClockTabLabelKey.ALARMS, resolveClockTopBarLabelKey(PharosClockTab.CLOCK, ClockSubTab.ALARMS))
        assertEquals(ClockTabLabelKey.WORLD, resolveClockTopBarLabelKey(PharosClockTab.CLOCK, ClockSubTab.WORLD))

        // P1-CL1: FAB MUST be hidden when empty-state primary CTA is visible on Alarms or World Clock.
        assertTrue(isClockEmptyStateCtaVisible(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasAlarms = false, hasWorldClocks = true))
        assertFalse(shouldShowClockFab(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasAlarms = false, hasWorldClocks = true))
        assertNull(resolveClockFabAction(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasAlarms = false, hasWorldClocks = true))

        assertTrue(isClockEmptyStateCtaVisible(PharosClockTab.CLOCK, ClockSubTab.WORLD, hasAlarms = true, hasWorldClocks = false))
        assertFalse(shouldShowClockFab(PharosClockTab.CLOCK, ClockSubTab.WORLD, hasAlarms = true, hasWorldClocks = false))
        assertNull(resolveClockFabAction(PharosClockTab.CLOCK, ClockSubTab.WORLD, hasAlarms = true, hasWorldClocks = false))

        // Non-empty states show matching FAB; overlays or other tabs hide FAB.
        assertEquals(
            ClockFabAction.ADD_ALARM,
            resolveClockFabAction(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasAlarms = true, hasWorldClocks = false)
        )
        assertEquals(
            ClockFabAction.ADD_WORLD_CITY,
            resolveClockFabAction(PharosClockTab.CLOCK, ClockSubTab.WORLD, hasAlarms = false, hasWorldClocks = true)
        )
        assertFalse(shouldShowClockFab(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasAlarms = true, hasWorldClocks = true, hasActiveOverlay = true))
        assertFalse(shouldShowClockFab(PharosClockTab.TIMERS, ClockSubTab.ALARMS, hasAlarms = true, hasWorldClocks = true))
        assertFalse(shouldShowClockFab(PharosClockTab.STOPWATCH, ClockSubTab.ALARMS, hasAlarms = true, hasWorldClocks = true))
        assertFalse(shouldShowClockFab(PharosClockTab.SETTINGS, ClockSubTab.ALARMS, hasAlarms = true, hasWorldClocks = true))
    }

    @Test
    fun navHelpers_permissionNoticesReleaseUrlUpdatesAndMessages() {
        assertEquals(
            ClockPermissionNotice.NOTIFICATIONS_DISABLED,
            resolveClockPermissionNotice(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasNotificationPermission = false, canScheduleExactAlarms = true)
        )
        // Exact-alarm notice appears on Timers (AlarmsScreen renders its own exact-alarm banner).
        assertEquals(
            ClockPermissionNotice.NONE,
            resolveClockPermissionNotice(PharosClockTab.CLOCK, ClockSubTab.ALARMS, hasNotificationPermission = true, canScheduleExactAlarms = false)
        )
        assertEquals(
            ClockPermissionNotice.EXACT_ALARMS_DISABLED,
            resolveClockPermissionNotice(PharosClockTab.TIMERS, ClockSubTab.ALARMS, hasNotificationPermission = true, canScheduleExactAlarms = false)
        )
        assertEquals(
            ClockPermissionNotice.NONE,
            resolveClockPermissionNotice(
                PharosClockTab.TIMERS,
                ClockSubTab.ALARMS,
                hasNotificationPermission = true,
                canScheduleExactAlarms = false,
                dismissedNotice = ClockPermissionNotice.EXACT_ALARMS_DISABLED
            )
        )
        assertEquals(
            ClockPermissionNotice.NONE,
            resolveClockPermissionNotice(PharosClockTab.SETTINGS, ClockSubTab.ALARMS, hasNotificationPermission = false, canScheduleExactAlarms = false)
        )

        assertEquals(CLOCK_RELEASES_URL, validateClockGitHubReleaseUrl(CLOCK_RELEASES_URL))
        assertNull(validateClockGitHubReleaseUrl("http://github.com/team-ph4r0s/PharosClock/releases"))
        assertNull(validateClockGitHubReleaseUrl("https://evil.example/team-ph4r0s/PharosClock/releases"))
        assertNull(validateClockGitHubReleaseUrl("https://user@github.com/team-ph4r0s/PharosClock/releases"))
        assertNull(validateClockGitHubReleaseUrl("https://github.com:8443/team-ph4r0s/PharosClock/releases"))
        assertNull(validateClockGitHubReleaseUrl("https://github.com/team-ph4r0s/PharosClock/releases/../other"))
        assertNull(validateClockGitHubReleaseUrl("https://github.com/team-ph4r0s/PharosClock/releases/%2e%2e/other"))

        val release = GitHubReleaseInfo(
            tagName = "v2.2.0",
            versionName = "2.2.0",
            title = "Release 2.2.0",
            htmlUrl = CLOCK_RELEASES_URL,
            publishedAtIso = "2026-06-01T00:00:00Z",
            sanitizedChangelog = "Fixes"
        )
        assertNotNull(resolveClockUpdateOutcome(UpdateCheckOutcome.UpdateAvailable(release), force = false, dismissedTag = null, locale = enLocale).releaseToPrompt)
        assertNull(resolveClockUpdateOutcome(UpdateCheckOutcome.UpdateAvailable(release), force = false, dismissedTag = "v2.2.0", locale = enLocale).releaseToPrompt)
        assertNotNull(resolveClockUpdateOutcome(UpdateCheckOutcome.UpdateAvailable(release), force = true, dismissedTag = "v2.2.0", locale = enLocale).releaseToPrompt)
        assertEquals(
            clockUpdateOfflineMessage(ruLocale),
            resolveClockUpdateOutcome(UpdateCheckOutcome.DisabledInOfflineEdition, force = false, dismissedTag = null, locale = ruLocale).statusMessage
        )
        assertNull(resolveClockUpdateOutcome(UpdateCheckOutcome.Failure(UpdateFailureReason.NETWORK_ERROR), force = false, dismissedTag = null, locale = enLocale).noticeMessage)
        assertNotNull(resolveClockUpdateOutcome(UpdateCheckOutcome.Failure(UpdateFailureReason.NETWORK_ERROR), force = true, dismissedTag = null, locale = enLocale).noticeMessage)

        assertEquals(PharosClockTab.CLOCK to ClockSubTab.WORLD, resolveClockDeepLinkTarget("world_clock"))
        assertEquals(PharosClockTab.TIMERS to null, resolveClockDeepLinkTarget("timers"))
        assertNull(resolveClockDeepLinkTarget("unknown"))
        assertEquals("Привет", clockNavLocalized("Привет", "Hello", ruLocale))
        assertTrue(cloudSignInUnavailableMessage(isOfflineFlavor = true, locale = enLocale).contains("Offline"))
        assertEquals("Encrypted backup saved (4 entries)", humanizeClockMessage("Backup saved (4 items)", false, enLocale))
        assertEquals("Восстановлено записей: 3", humanizeClockMessage("Восстановлено объектов: 3", false, ruLocale))
        assertEquals(
            "Sync completed (5 entries, 1 conflicts)",
            humanizeClockMessage("Sync completed (5 items, 1 conflicts)", false, enLocale)
        )
        val cleanedClockMsg = humanizeClockMessage("SAF OAuth E2EE PBKDF2 AES-256-GCM WebDAV issue", false, enLocale)
        for (jargon in listOf("SAF", "OAuth", "E2EE", "PBKDF2", "AES-256-GCM", "WebDAV")) {
            assertFalse("humanizeClockMessage must strip $jargon", cleanedClockMsg.contains(jargon, ignoreCase = true))
        }
        assertTrue(
            humanizeClockMessage("WebDAV transport is not configured", true, ruLocale)
                .contains("офлайн-версии")
        )
    }

    // -------------------------------------------------------------------------
    // 5. w25-clock-vm: generation guards, clamping, wipe, timers, stopwatch
    // -------------------------------------------------------------------------

    @Test
    fun viewModelSupport_generationsClampingWipeAndNormalization() {
        val tracker = ClockVmGenerationTracker<Long>()
        assertFalse(tracker.hasGeneration(1L))
        val g1 = tracker.nextGeneration(1L)
        val g2 = tracker.nextGeneration(1L)
        assertTrue(tracker.hasGeneration(1L))
        assertFalse(tracker.isCurrent(1L, g1))
        assertTrue(tracker.isCurrent(1L, g2))
        assertFalse(clockVmShouldApplyGeneration(0L, 0L))
        tracker.clear()
        assertFalse(tracker.hasGeneration(1L))

        assertEquals(42L, clockVmAlarmGuardKey(sampleAlarm(id = 42L)))
        assertEquals(CLOCK_VM_MIN_SNOOZE_MINUTES, clockVmClampSnoozeMinutes(-5))
        assertEquals(CLOCK_VM_MAX_SNOOZE_MINUTES, clockVmClampSnoozeMinutes(999))
        assertEquals(CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS, clockVmClampGradualVolumeSeconds(-1))
        assertEquals(CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS, clockVmClampGradualVolumeSeconds(999))
        assertEquals(1L, clockVmClampTimerDurationSeconds(0L))
        assertEquals(CLOCK_VM_MAX_TIMER_DURATION_SECONDS, clockVmClampTimerDurationSeconds(Long.MAX_VALUE))
        assertEquals("tp-abc@pharos.local", clockVmGenerateTimerPresetUid("abc"))

        val existing = sampleAlarm(id = 7L, uid = "orig-uid", isEnabled = false)
        val normalized = clockVmNormalizeAlarmForSave(
            alarm = sampleAlarm(id = 7L, uid = "", hour = 29, minute = -3, label = "  Desk  ", isEnabled = true, skipNextTriggerEpochMillis = 999L),
            existing = existing,
            nowMillis = 5_000L,
            generatedUid = "gen"
        )
        assertEquals("orig-uid", normalized.uid)
        assertEquals(23, normalized.hour)
        assertEquals(0, normalized.minute)
        assertEquals("Desk", normalized.label)
        assertFalse(normalized.isEnabled)
        assertNull(normalized.skipNextTriggerEpochMillis)
        assertEquals(5_000L, normalized.updatedAtMillis)

        val secret = "correct-horse-battery".toCharArray()
        clockVmWipePassphrase(secret)
        assertTrue(secret.all { it == '\u0000' })
        clockVmWipePassphrase(null)

        assertEquals("Ок", clockVmLocalizedText("Ок", "Ok", ruLocale))
        assertTrue(clockVmFormatSyncConflictsMessage(5, 2, enLocale).contains("5 entries, 2 conflicts"))
        assertEquals("Fallback", clockVmSanitizeUserMessage("IOException at /data/db", "Fallback"))
        assertEquals("Fallback", clockVmSanitizeUserMessage("OAuth error with PHAR02", "Fallback"))
        assertEquals("Fallback", clockVmSanitizeUserMessage("Line 1\nLine 2", "Fallback"))
        assertEquals("Saved safely", clockVmSanitizeUserMessage("  Saved safely  ", "Fallback"))
    }

    @Test
    fun viewModelSupport_timersAndStopwatchPureMathRoundTrips() {
        val tRunning = ActiveTimer(id = 1L, label = "Tea", totalMillis = 120_000L, remainingMillis = 120_000L, isRunning = true, endElapsedRealtimeMillis = 10_000L)
        val tDone = ActiveTimer(id = 2L, label = "Pasta", totalMillis = 60_000L, remainingMillis = 5_000L, isRunning = true, endElapsedRealtimeMillis = 4_000L)
        val eval = clockVmEvaluateTimerTick(listOf(tRunning, tDone), nowElapsedMillis = 5_000L)
        assertEquals(5_000L, eval.remainingById[1L])
        assertEquals(0L, eval.remainingById[2L])
        assertEquals(setOf(2L), eval.finishedIds)
        assertEquals("Pasta", eval.firstFinishedLabel)
        assertTrue(eval.anyStillRunning)

        val paused = clockVmTogglePauseTimerItem(tRunning, nowElapsedMillis = 6_000L)
        assertFalse(paused.isRunning)
        assertEquals(4_000L, paused.remainingMillis)
        val resumed = clockVmTogglePauseTimerItem(paused, nowElapsedMillis = 20_000L)
        assertTrue(resumed.isRunning)
        assertEquals(24_000L, resumed.endElapsedRealtimeMillis)

        val extended = clockVmAddOneMinuteTimerItem(paused, nowElapsedMillis = 20_000L)
        assertEquals(4_000L + CLOCK_VM_ONE_MINUTE_MILLIS, extended.remainingMillis)
        val reset = clockVmResetTimerItem(extended)
        assertFalse(reset.isRunning)
        assertEquals(extended.totalMillis, reset.remainingMillis)

        val entity = clockVmBuildActiveTimerEntity(resumed, referenceElapsedMillis = 21_000L, referenceEpochMillis = 1_000_000L)
        val restored = clockVmRestoreActiveTimerEntity(entity, nowElapsedMillis = 50_000L, nowEpochMillis = 1_001_000L)
        assertNotNull(restored)
        assertEquals(2_000L, restored!!.remainingMillis)
        assertTrue(restored.isRunning)
        assertNull(clockVmRestoreActiveTimerEntity(ActiveTimerEntity("bad", durationMillis = 1000L, remainingMillis = 1000L), 0L, 0L))

        assertEquals(CLOCK_VM_MAX_STOPWATCH_MILLIS, clockVmComputeStopwatchElapsedMillis(CLOCK_VM_MAX_STOPWATCH_MILLIS - 10L, 0L, 500L))
        val lap1 = clockVmCreateNextStopwatchLap(emptyList(), 5_000L)!!
        val lap2 = clockVmCreateNextStopwatchLap(listOf(lap1), 12_500L)!!
        assertEquals(2, lap2.number)
        assertEquals(7_500L, lap2.lapMillis)
        assertNull(clockVmCreateNextStopwatchLap(List(CLOCK_VM_MAX_STOPWATCH_LAPS) { lap1 }, 20_000L))

        val encoded = clockVmEncodeStopwatchLapsJson(listOf(lap2, lap1))
        val decoded = clockVmDecodeStopwatchLapsJson(encoded)
        assertEquals(listOf(lap2, lap1), decoded)
        assertTrue(clockVmDecodeStopwatchLapsJson("not-json").isEmpty())

        val swRestored = clockVmResolveRestoredStopwatch(
            StopwatchStateEntity(
                isRunning = true,
                accumulatedMillis = 2_000L,
                startedAtElapsedMillis = 10_000L,
                startedAtEpochMillis = 1_000_000L,
                lapsJson = encoded
            ),
            nowElapsedMillis = 13_000L,
            nowEpochMillis = 1_003_000L
        )
        assertEquals(5_000L, swRestored.currentElapsedMillis)
        assertTrue(swRestored.isRunning)
        assertEquals(2, swRestored.laps.size)
    }

    // -------------------------------------------------------------------------
    // 6. Static security & compliance checks (W25 gates)
    // -------------------------------------------------------------------------

    @Test
    fun alarmScheduler_staticSecurityInvariantsHold() {
        val schedulerFile = resolveSourceFile("app-clock/src/main/java/team/pharos/clock/alarm/AlarmScheduler.kt")
        val text = schedulerFile.readText(Charsets.UTF_8)

        assertFalse("AlarmScheduler.kt must never reference USE_EXACT_ALARM", text.contains("USE_EXACT_ALARM"))
        assertFalse("AlarmScheduler.kt must never reference FLAG_MUTABLE", text.contains("FLAG_MUTABLE"))
        assertFalse("AlarmScheduler.kt must not use android.util.Log", Regex("""\bLog\.[vdiwe]\s*\(""").containsMatchIn(text))

        val callStarts = Regex("""PendingIntent\.get(?:Broadcast|Activity|Service|ForegroundService)\s*\(""")
            .findAll(text)
            .toList()
        assertTrue("Expected PendingIntent creations in AlarmScheduler.kt", callStarts.size >= 6)
        for (match in callStarts) {
            val openIndex = match.range.last
            var depth = 0
            var closeIndex = -1
            for (i in openIndex until text.length) {
                when (text[i]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) {
                            closeIndex = i
                            break
                        }
                    }
                }
            }
            assertTrue("Unbalanced PendingIntent call in AlarmScheduler.kt", closeIndex > openIndex)
            val callText = text.substring(match.range.first, closeIndex + 1)
            assertTrue(
                "Every PendingIntent call must enforce FLAG_IMMUTABLE: $callText",
                callText.contains("FLAG_IMMUTABLE")
            )
        }

        assertTrue(
            "AlarmScheduler.kt must guard exact alarms with SecurityException catch",
            text.contains("catch (_: SecurityException)") || text.contains("SecurityException")
        )
        assertTrue(
            "AlarmScheduler.kt must fall back to setAndAllowWhileIdle",
            text.contains("setAndAllowWhileIdle")
        )
        assertTrue(
            "AlarmScheduler.kt must guard canScheduleExactAlarms with runCatching",
            text.contains("runCatching { alarmManager.canScheduleExactAlarms() }")
        )
    }

    @Test
    fun wave25TargetFiles_areStrictlyWithin800LocAndSecurityCompliant() {
        val targetFiles = listOf(
            "app-clock/src/main/java/team/pharos/clock/ui/AlarmsScreen.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/AlarmEditorSheet.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/AlarmChallengeDialog.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/PharosClockNav.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/PharosClockChrome.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockViewModel.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockViewModelSupport.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/WorldClockScreen.kt"
        )
        val logCallRegex = Regex("""\bLog\.[vdiwe]\s*\(""")
        val worldModePrefixRegex = Regex("""\bMODE_WORLD_""")

        for (relPath in targetFiles) {
            val file = resolveSourceFile(relPath)
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue("$relPath exceeds 800 LOC (${lines.size})", lines.size <= 800)
            val text = lines.joinToString("\n")
            assertFalse("$relPath must not contain Log.* calls", logCallRegex.containsMatchIn(text))
            assertFalse("$relPath must not contain world-accessible mode flags", worldModePrefixRegex.containsMatchIn(text))
        }

        val clockNavText = resolveSourceFile("app-clock/src/main/java/team/pharos/clock/ui/PharosClockNav.kt").readText(Charsets.UTF_8)
        assertTrue("PharosClockNav.kt must delegate to SyncErrorFormatter", clockNavText.contains("SyncErrorFormatter.formatSyncMessage("))
        assertFalse(
            "PharosClockNav.kt must retire duplicate LEGACY_* regex scrubbers",
            clockNavText.contains("LEGACY_JARGON_TERM_REGEX") ||
                clockNavText.contains("LEGACY_VAULT_") ||
                clockNavText.contains("LEGACY_SYNC_")
        )

        val vmSupportText = resolveSourceFile("app-clock/src/main/java/team/pharos/clock/ui/ClockViewModelSupport.kt").readText(Charsets.UTF_8)
        assertTrue("ClockViewModelSupport.kt must delegate to SyncErrorFormatter", vmSupportText.contains("SyncErrorFormatter."))
        assertFalse(
            "ClockViewModelSupport.kt must retire duplicate CLOCK_VM_TECHNICAL_JARGON_REGEX scrubber",
            vmSupportText.contains("CLOCK_VM_TECHNICAL_JARGON_REGEX")
        )
    }

    private fun resolveSourceFile(repoRelPath: String): File {
        val moduleRelPath = repoRelPath.removePrefix("app-clock/")
        val candidates = listOf(
            File(moduleRelPath),
            File(repoRelPath),
            File("..", repoRelPath)
        )
        val found = candidates.firstOrNull { it.isFile }
        assertNotNull("Could not locate $repoRelPath from working dir ${File(".").absolutePath}", found)
        return found!!
    }
}
