package team.pharos.clock

import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import team.pharos.clock.alarm.AlarmRingingService
import team.pharos.clock.alarm.RINGING_ACTION_DEBOUNCE_MS
import team.pharos.clock.alarm.buildRingingMathChallenge
import team.pharos.clock.alarm.computeShakeGForce
import team.pharos.clock.alarm.formatRingingAlarmTitle
import team.pharos.clock.alarm.formatRingingClockSnapshot
import team.pharos.clock.alarm.formatRingingSnoozeLabel
import team.pharos.clock.alarm.isRussianRingingLocale
import team.pharos.clock.alarm.sanitizeRingingMathInput
import team.pharos.clock.alarm.shouldAcceptRingingAction
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.TimerPreset
import team.pharos.clock.ui.CLOCK_SETTINGS_DEFAULT_GRADUAL_VOLUME_OPTIONS_SECONDS
import team.pharos.clock.ui.CLOCK_SETTINGS_DEFAULT_SNOOZE_OPTIONS_MINUTES
import team.pharos.clock.ui.CLOCK_SETTINGS_LARGE_FONT_SCALE
import team.pharos.clock.ui.CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS
import team.pharos.clock.ui.CLOCK_VM_MAX_SNOOZE_MINUTES
import team.pharos.clock.ui.CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS
import team.pharos.clock.ui.CLOCK_VM_MIN_SNOOZE_MINUTES
import team.pharos.clock.ui.ClockPermissionNotice
import team.pharos.clock.ui.HELP_TECHNICAL_DETAILS_SECTION_ID
import team.pharos.clock.ui.TIMER_ACTION_COOLDOWN_MS
import team.pharos.clock.ui.TIMER_ADD_MINUTE_COOLDOWN_MS
import team.pharos.clock.ui.TIMER_BUILT_IN_PRESET_SECONDS
import team.pharos.clock.ui.TIMER_DIALOG_QUICK_PRESET_SECONDS
import team.pharos.clock.ui.TIMER_EXACT_ALARM_MIN_SDK
import team.pharos.clock.ui.TIMER_LARGE_FONT_SCALE_THRESHOLD
import team.pharos.clock.ui.TIMER_MAX_HOURS
import team.pharos.clock.ui.TIMER_MAX_LABEL_LENGTH
import team.pharos.clock.ui.TIMER_MAX_MINUTES_OR_SECONDS
import team.pharos.clock.ui.TIMER_MILLIS_PER_SECOND
import team.pharos.clock.ui.TIMER_SECONDS_PER_HOUR
import team.pharos.clock.ui.TIMER_SECONDS_PER_MINUTE
import team.pharos.clock.ui.TIMER_TABULAR_NUMBERS
import team.pharos.clock.ui.TIMER_TOGGLE_COOLDOWN_MS
import team.pharos.clock.ui.TimerDurationParts
import team.pharos.clock.ui.TimerDurationValidation
import team.pharos.clock.ui.buildClockGuideSections
import team.pharos.clock.ui.buildEnglishClockGuideSections
import team.pharos.clock.ui.buildRussianClockGuideSections
import team.pharos.clock.ui.clockHelpIsRussianLocale
import team.pharos.clock.ui.clockHelpScreenTitle
import team.pharos.clock.ui.clockSettingsBuildMeta
import team.pharos.clock.ui.clockSettingsGradualVolumeOptions
import team.pharos.clock.ui.clockSettingsIsRussianLocale
import team.pharos.clock.ui.clockSettingsNormalizeGradualVolumeSeconds
import team.pharos.clock.ui.clockSettingsNormalizeSnoozeMinutes
import team.pharos.clock.ui.clockSettingsShortEditionLabel
import team.pharos.clock.ui.clockSettingsShouldShowPermissionsSection
import team.pharos.clock.ui.clockSettingsSnoozeOptions
import team.pharos.clock.ui.clockSettingsSupportHost
import team.pharos.clock.ui.clockSettingsThemeSelectorColumns
import team.pharos.clock.ui.computeStopwatchCurrentLapMillis
import team.pharos.clock.ui.computeStopwatchLapStats
import team.pharos.clock.ui.formatStopwatchCentiseconds
import team.pharos.clock.ui.formatStopwatchCurrentLapText
import team.pharos.clock.ui.formatStopwatchFromCentiseconds
import team.pharos.clock.ui.formatStopwatchLapsForClipboard
import team.pharos.clock.ui.splitStopwatchCurrentLapTemplate
import team.pharos.clock.ui.stopwatchShouldRunDebouncedAction
import team.pharos.clock.ui.timerCeilingRemainingSeconds
import team.pharos.clock.ui.timerComputePercent
import team.pharos.clock.ui.timerComputeProgress
import team.pharos.clock.ui.timerComputeTotalSeconds
import team.pharos.clock.ui.timerDeduplicatePresets
import team.pharos.clock.ui.timerExactAlarmNoticeBody
import team.pharos.clock.ui.timerFormatCompactDurationFallback
import team.pharos.clock.ui.timerFormatCountdownFromSeconds
import team.pharos.clock.ui.timerFormatCountdownHms
import team.pharos.clock.ui.timerFormatQuickPresetChipLabel
import team.pharos.clock.ui.timerHasActiveCountdown
import team.pharos.clock.ui.timerIsRussianLocale
import team.pharos.clock.ui.timerResolveEffectiveLabel
import team.pharos.clock.ui.timerSanitizeLabel
import team.pharos.clock.ui.timerSanitizeNumericPart
import team.pharos.clock.ui.timerShouldRunDebouncedAction
import team.pharos.clock.ui.timerShouldShowInlineExactAlarmNotice
import team.pharos.clock.ui.timerSplitDurationParts
import team.pharos.clock.ui.timerValidateCustomDuration
import team.pharos.design.components.PharosGuideSection

class ClockWave26Test {

    private val enLocale: Locale = Locale.US
    private val ruLocale: Locale = Locale("ru", "RU")
    private val utc: ZoneId = ZoneId.of("UTC")

    // -------------------------------------------------------------------------
    // 1. TimersScreen & CustomTimerDialog pure-JVM helpers (w26-clock-timers)
    // -------------------------------------------------------------------------

    @Test
    fun timersScreen_exactAlarmNoticeAntiDuplicationAndCountdownHelpers() {
        assertEquals(60L, TIMER_SECONDS_PER_MINUTE)
        assertEquals(3600L, TIMER_SECONDS_PER_HOUR)
        assertEquals(1000L, TIMER_MILLIS_PER_SECOND)
        assertEquals(31, TIMER_EXACT_ALARM_MIN_SDK)
        assertEquals(1.3f, TIMER_LARGE_FONT_SCALE_THRESHOLD, 0.0001f)
        assertEquals("tnum", TIMER_TABULAR_NUMBERS)
        assertTrue(TIMER_BUILT_IN_PRESET_SECONDS.isNotEmpty())
        assertTrue(TIMER_DIALOG_QUICK_PRESET_SECONDS.isNotEmpty())
        assertTrue(TIMER_ACTION_COOLDOWN_MS > 0L && TIMER_TOGGLE_COOLDOWN_MS > 0L && TIMER_ADD_MINUTE_COOLDOWN_MS > 0L)

        val finished = ActiveTimer(id = 1L, label = "Tea", totalMillis = 60_000L, remainingMillis = 0L, isRunning = false)
        val running = ActiveTimer(id = 2L, label = "Pasta", totalMillis = 300_000L, remainingMillis = 120_000L, isRunning = true)
        assertFalse(timerHasActiveCountdown(emptyList()))
        assertFalse(timerHasActiveCountdown(listOf(finished)))
        assertTrue(timerHasActiveCountdown(listOf(finished, running)))

        // P1-CL2 anti-duplication: never stack when PharosClockChrome already shows EXACT_ALARMS_DISABLED.
        assertFalse(
            timerShouldShowInlineExactAlarmNotice(
                sdkInt = 34,
                canScheduleExactAlarms = false,
                hasActiveTimer = true,
                chromeNotice = ClockPermissionNotice.EXACT_ALARMS_DISABLED
            )
        )
        // Shows inline banner when notifications are also disabled or when hosted standalone (NONE).
        assertTrue(
            timerShouldShowInlineExactAlarmNotice(
                sdkInt = 34,
                canScheduleExactAlarms = false,
                hasActiveTimer = true,
                chromeNotice = ClockPermissionNotice.NOTIFICATIONS_DISABLED
            )
        )
        assertTrue(
            timerShouldShowInlineExactAlarmNotice(
                sdkInt = 31,
                canScheduleExactAlarms = false,
                hasActiveTimer = true,
                chromeNotice = ClockPermissionNotice.NONE
            )
        )
        // Hidden on API < 31, when granted, when no active timer, or after dismissal.
        assertFalse(timerShouldShowInlineExactAlarmNotice(30, false, true, ClockPermissionNotice.NONE))
        assertFalse(timerShouldShowInlineExactAlarmNotice(34, true, true, ClockPermissionNotice.NONE))
        assertFalse(timerShouldShowInlineExactAlarmNotice(34, false, false, ClockPermissionNotice.NONE))
        assertFalse(timerShouldShowInlineExactAlarmNotice(34, false, true, ClockPermissionNotice.NONE, dismissed = true))

        val enNotice = timerExactAlarmNoticeBody(enLocale)
        val ruNotice = timerExactAlarmNoticeBody(ruLocale)
        assertTrue(enNotice.contains("exact alarm", ignoreCase = true))
        assertTrue(ruNotice.contains("точные сигналы", ignoreCase = true))
        assertFalse(enNotice.contains("SCHEDULE_EXACT_ALARM"))
        assertFalse(ruNotice.contains("SCHEDULE_EXACT_ALARM"))

        assertTrue(timerIsRussianLocale(ruLocale))
        assertFalse(timerIsRussianLocale(enLocale))
        assertTrue(timerShouldRunDebouncedAction(null, 100L, 450L))
        assertFalse(timerShouldRunDebouncedAction(100L, 549L, 450L))
        assertTrue(timerShouldRunDebouncedAction(100L, 550L, 450L))
        assertTrue(timerShouldRunDebouncedAction(500L, 100L, 450L))
    }

    @Test
    fun customTimerDialog_durationValidationSanitizationAndFormatting() {
        val presets = listOf(
            TimerPreset(id = 1L, label = "  Tea ", durationSeconds = 180L),
            TimerPreset(id = 2L, label = "tea", durationSeconds = 180L),
            TimerPreset(id = 3L, label = "Coffee", durationSeconds = 240L)
        )
        val unique = timerDeduplicatePresets(presets)
        assertEquals(2, unique.size)
        assertEquals(1L, unique[0].id)
        assertEquals(3L, unique[1].id)

        assertEquals(0L, timerCeilingRemainingSeconds(-50L))
        assertEquals(0L, timerCeilingRemainingSeconds(0L))
        assertEquals(1L, timerCeilingRemainingSeconds(1L))
        assertEquals(1L, timerCeilingRemainingSeconds(1_000L))
        assertEquals(2L, timerCeilingRemainingSeconds(1_001L))

        assertEquals(0f, timerComputeProgress(500L, 0L), 0.0001f)
        assertEquals(0.5f, timerComputeProgress(5_000L, 10_000L), 0.0001f)
        assertEquals(1f, timerComputeProgress(20_000L, 10_000L), 0.0001f)
        assertEquals(50, timerComputePercent(5_000L, 10_000L))
        assertEquals(0, timerComputePercent(0L, 0L))

        assertEquals("00:00:00", timerFormatCountdownFromSeconds(-5L))
        assertEquals("01:05:09", timerFormatCountdownFromSeconds(3909L))
        assertEquals("100:00:00", timerFormatCountdownFromSeconds(360_000L))
        assertEquals("00:01:01", timerFormatCountdownHms(60_001L))
        assertEquals("05:00", timerFormatCompactDurationFallback(300L))
        assertEquals("1:02:03", timerFormatCompactDurationFallback(3723L))

        assertEquals("", timerSanitizeNumericPart("abc", TIMER_MAX_MINUTES_OR_SECONDS))
        assertEquals("05", timerSanitizeNumericPart("0a5", TIMER_MAX_MINUTES_OR_SECONDS))
        assertEquals("59", timerSanitizeNumericPart("99", TIMER_MAX_MINUTES_OR_SECONDS))
        assertEquals("99", timerSanitizeNumericPart("999", TIMER_MAX_HOURS))

        val sanitizedLabel = timerSanitizeLabel("Line1\nLine2\t\u0000" + "x".repeat(60))
        assertEquals(TIMER_MAX_LABEL_LENGTH, sanitizedLabel.length)
        assertFalse(sanitizedLabel.contains('\n'))
        assertFalse(sanitizedLabel.contains('\u0000'))

        assertEquals(TimerDurationValidation.ZERO_DURATION, timerValidateCustomDuration("00", "00", "00"))
        assertEquals(TimerDurationValidation.VALID, timerValidateCustomDuration("00", "01", "30"))
        assertEquals(90L, timerComputeTotalSeconds("00", "01", "30"))
        assertEquals(
            TimerDurationParts("01", "02", "03"),
            timerSplitDurationParts(3723L)
        )
        assertEquals(TimerDurationParts("00", "00", "00"), timerSplitDurationParts(-10L))
        assertEquals(TimerDurationParts("99", "59", "59"), timerSplitDurationParts(9_999_999L))

        assertEquals("05:00", timerResolveEffectiveLabel("   \n ", 300L))
        assertEquals("Tea", timerResolveEffectiveLabel("  Tea\r ", 300L))
        assertEquals("5 min", timerFormatQuickPresetChipLabel(300L, enLocale))
        assertEquals("5 мин", timerFormatQuickPresetChipLabel(300L, ruLocale))
        assertEquals("1 h", timerFormatQuickPresetChipLabel(3600L, enLocale))
        assertEquals("1 ч", timerFormatQuickPresetChipLabel(3600L, ruLocale))
        assertEquals("01:30", timerFormatQuickPresetChipLabel(90L, enLocale))
    }

    // -------------------------------------------------------------------------
    // 2. StopwatchScreen, AlarmRingingActivity & AlarmRingingService helpers
    // -------------------------------------------------------------------------

    @Test
    fun stopwatchScreen_lapStatsFormattingAndClipboardExport() {
        assertTrue(stopwatchShouldRunDebouncedAction(null, 50L, 250L))
        assertFalse(stopwatchShouldRunDebouncedAction(50L, 299L, 250L))
        assertTrue(stopwatchShouldRunDebouncedAction(50L, 300L, 250L))
        assertTrue(stopwatchShouldRunDebouncedAction(500L, 100L, 250L))

        assertEquals(2_500L, computeStopwatchCurrentLapMillis(12_500L, 10_000L))
        assertEquals(0L, computeStopwatchCurrentLapMillis(5_000L, 10_000L))

        val emptyStats = computeStopwatchLapStats(emptyList())
        assertTrue(emptyStats.rows.isEmpty())
        assertNull(emptyStats.fastestMillis)
        assertNull(emptyStats.slowestMillis)
        assertEquals(0L, emptyStats.lastTotalMillis)

        // Equal splits must NOT highlight fastest/slowest.
        val tiedStats = computeStopwatchLapStats(
            listOf(
                StopwatchLap(number = 1, lapMillis = 4_000L, totalMillis = 4_000L),
                StopwatchLap(number = 2, lapMillis = 4_000L, totalMillis = 8_000L)
            )
        )
        assertNull(tiedStats.fastestMillis)
        assertNull(tiedStats.slowestMillis)
        assertTrue(tiedStats.rows.none { it.isFastest || it.isSlowest })

        // Distinct splits sorted descending with fastest/slowest highlighted and collision-proof keys.
        val stats = computeStopwatchLapStats(
            listOf(
                StopwatchLap(number = 1, lapMillis = 5_000L, totalMillis = 5_000L),
                StopwatchLap(number = 2, lapMillis = 3_250L, totalMillis = 8_250L),
                StopwatchLap(number = 3, lapMillis = 7_100L, totalMillis = 15_350L)
            )
        )
        assertEquals(listOf(3, 2, 1), stats.rows.map { it.number })
        assertEquals(3_250L, stats.fastestMillis)
        assertEquals(7_100L, stats.slowestMillis)
        assertEquals(15_350L, stats.lastTotalMillis)
        assertTrue(stats.rows.first { it.number == 2 }.isFastest)
        assertTrue(stats.rows.first { it.number == 3 }.isSlowest)
        assertEquals(3, stats.rows.map { it.stableKey }.distinct().size)

        val dupKeys = computeStopwatchLapStats(
            listOf(
                StopwatchLap(number = 1, lapMillis = 1_000L, totalMillis = 1_000L),
                StopwatchLap(number = 1, lapMillis = 2_000L, totalMillis = 3_000L),
                StopwatchLap(number = 0, lapMillis = 1_500L, totalMillis = 4_500L)
            )
        )
        assertEquals(3, dupKeys.rows.map { it.stableKey }.distinct().size)

        assertEquals("00:00.00", formatStopwatchCentiseconds(-100L))
        assertEquals("59:59.99", formatStopwatchFromCentiseconds(359_999L))
        assertEquals("1:00:00.00", formatStopwatchFromCentiseconds(360_000L))
        assertEquals("1:02:03.45", formatStopwatchCentiseconds(3_723_450L))

        val splitParts = splitStopwatchCurrentLapTemplate("Lap %1\$s")
        assertEquals("Lap " to "", splitParts)
        assertNull(splitStopwatchCurrentLapTemplate("Lap %s"))
        assertEquals("Lap 00:12.34", formatStopwatchCurrentLapText("Lap %1\$s", 1234L, enLocale))
        assertEquals("Lap 00:12.34", formatStopwatchCurrentLapText("Lap %s", 1234L, enLocale))

        assertEquals("", formatStopwatchLapsForClipboard(emptyList()))
        val clipboardText = formatStopwatchLapsForClipboard(stats.rows)
        val lines = clipboardText.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("#1  00:05.00  (00:05.00)"))
        assertTrue(lines[1].startsWith("#2  00:03.25  (00:08.25)"))
        assertTrue(lines[2].startsWith("#3  00:07.10  (00:15.35)"))
    }

    @Test
    fun alarmRingingActivityAndService_lockScreenPrivacyDebounceAndValidation() {
        assertEquals(600L, RINGING_ACTION_DEBOUNCE_MS)
        assertTrue(isRussianRingingLocale(ruLocale))
        assertFalse(isRussianRingingLocale(enLocale))

        // Single-action guard + debounce window.
        assertTrue(shouldAcceptRingingAction(null, 1_000L, actionDispatched = false))
        assertFalse(shouldAcceptRingingAction(1_000L, 1_599L, actionDispatched = false))
        assertTrue(shouldAcceptRingingAction(1_000L, 1_600L, actionDispatched = false))
        assertFalse(shouldAcceptRingingAction(1_000L, 5_000L, actionDispatched = true))

        val instantMs = ZonedDateTime.of(2026, 6, 15, 14, 5, 0, 0, utc).toInstant().toEpochMilli()
        val snap24 = formatRingingClockSnapshot(instantMs, utc, use24Hour = true, locale = enLocale)
        assertEquals("14:05", snap24.timeText)
        assertNull(snap24.periodText)
        assertTrue(snap24.dateText.isNotEmpty() && snap24.dateText[0].isUpperCase())

        val snap12 = formatRingingClockSnapshot(instantMs, utc, use24Hour = false, locale = enLocale)
        assertEquals("2:05", snap12.timeText)
        assertNotNull(snap12.periodText)

        assertEquals("Alarm", formatRingingAlarmTitle("  \r\n ", enLocale))
        assertEquals("Будильник", formatRingingAlarmTitle(null, ruLocale))
        assertEquals("Morning run", formatRingingAlarmTitle("Morning\nrun\u0007", enLocale))
        assertEquals("Snooze · 1 min", formatRingingSnoozeLabel(0, enLocale))
        assertEquals("Отложить · 60 мин", formatRingingSnoozeLabel(120, ruLocale))

        assertEquals("-123", sanitizeRingingMathInput("-1a2-3b"))
        assertEquals("123456", sanitizeRingingMathInput("123456789", maxLength = 6))
        assertEquals(1.0f, computeShakeGForce(0f, 9.80665f, 0f), 0.01f)
        assertTrue(computeShakeGForce(25f, 0f, 0f) > 2.2f)

        val easy = buildRingingMathChallenge(null, seed = 42L)
        val medium = buildRingingMathChallenge(DismissMode.MATH_MEDIUM.name, seed = 42L)
        val hard = buildRingingMathChallenge(DismissMode.MATH_HARD.name, seed = 42L)
        assertTrue(easy.prompt.isNotBlank() && medium.prompt.isNotBlank() && hard.prompt.isNotBlank())
        assertEquals(easy, buildRingingMathChallenge(null, seed = 42L))

        // AlarmRingingService pure-JVM helpers
        assertEquals(AlarmRingingService.CHALLENGE_SHAKE, AlarmRingingService.normalizeChallengeType("shake"))
        assertEquals(AlarmRingingService.CHALLENGE_MATH, AlarmRingingService.normalizeChallengeType("MATH_HARD"))
        assertEquals(AlarmRingingService.CHALLENGE_NONE, AlarmRingingService.normalizeChallengeType("unknown"))
        assertEquals("MATH_HARD", AlarmRingingService.preserveChallengeMode(" math_hard "))
        assertEquals(AlarmRingingService.CHALLENGE_NONE, AlarmRingingService.preserveChallengeMode(null))
        assertEquals(1, AlarmRingingService.clampSnoozeMinutes(-5))
        assertEquals(60, AlarmRingingService.clampSnoozeMinutes(999))
        assertEquals("Take meds", AlarmRingingService.sanitizeAlarmLabel(" Take\nmeds\u0000 "))

        // Strict ringtone URI allowlist
        assertTrue(AlarmRingingService.isAllowedRingtoneUriString("content://media/internal/audio/media/1"))
        assertTrue(AlarmRingingService.isAllowedRingtoneUriString("android.resource://team.pharos.clock/raw/chime"))
        assertFalse(AlarmRingingService.isAllowedRingtoneUriString("file:///etc/passwd"))
        assertFalse(AlarmRingingService.isAllowedRingtoneUriString("https://example.com/alarm.mp3"))
        assertFalse(AlarmRingingService.isAllowedRingtoneUriString("content://bad\nuri"))
        assertFalse(AlarmRingingService.isAllowedRingtoneUriString("content://" + "a".repeat(520)))
        assertFalse(AlarmRingingService.isAllowedRingtoneUriString(""))

        // Lock-screen privacy: publicVersion title must NEVER leak private alarm label.
        val privateLabel = "Take blood pressure pill"
        val copyEn = AlarmRingingService.buildRingingNotificationCopy(privateLabel, 10, enLocale)
        assertEquals(privateLabel, copyEn.privateTitle)
        assertEquals("Alarm", copyEn.publicTitle)
        assertFalse(copyEn.publicTitle.contains(privateLabel))
        assertEquals("Snooze (10 min)", copyEn.snoozeActionLabel)

        val copyRu = AlarmRingingService.buildRingingNotificationCopy(privateLabel, 15, ruLocale)
        assertEquals(privateLabel, copyRu.privateTitle)
        assertEquals("Будильник", copyRu.publicTitle)
        assertFalse(copyRu.publicTitle.contains(privateLabel))
        assertEquals("Отложить (15 мин)", copyRu.snoozeActionLabel)

        // Quick dismiss action omitted whenever a math or shake challenge is active.
        assertTrue(AlarmRingingService.shouldShowQuickDismissAction(AlarmRingingService.CHALLENGE_NONE))
        assertTrue(AlarmRingingService.shouldShowQuickDismissAction(null))
        assertFalse(AlarmRingingService.shouldShowQuickDismissAction("MATH_EASY"))
        assertFalse(AlarmRingingService.shouldShowQuickDismissAction("MATH_HARD"))
        assertFalse(AlarmRingingService.shouldShowQuickDismissAction(AlarmRingingService.CHALLENGE_SHAKE))

        // Snooze preserves full math difficulty across snooze cycles for the same alarm.
        assertEquals(
            "MATH_HARD",
            AlarmRingingService.resolveSnoozeChallengeMode(
                incomingChallenge = AlarmRingingService.CHALLENGE_MATH,
                hasChallengeExtra = true,
                incomingAlarmId = 7L,
                currentAlarmId = 7L,
                currentRawChallengeType = "MATH_HARD"
            )
        )
        assertEquals(
            "MATH_MEDIUM",
            AlarmRingingService.resolveSnoozeChallengeMode(
                incomingChallenge = null,
                hasChallengeExtra = false,
                incomingAlarmId = 7L,
                currentAlarmId = 7L,
                currentRawChallengeType = "MATH_MEDIUM"
            )
        )

        val v0 = AlarmRingingService.computeGradualVolumeForStep(0, 30)
        val vMid = AlarmRingingService.computeGradualVolumeForStep(15, 30)
        val vEnd = AlarmRingingService.computeGradualVolumeForStep(30, 30)
        assertTrue(v0 < vMid && vMid < vEnd)
        assertEquals(1.0f, vEnd, 0.0001f)
        assertEquals(1.0f, AlarmRingingService.computeGradualVolumeForStep(1, 0), 0.0001f)
    }

    // -------------------------------------------------------------------------
    // 3. ClockSettingsScreen pure-JVM helpers (w26-clock-settings)
    // -------------------------------------------------------------------------

    @Test
    fun clockSettings_optionsNormalizationMetaAndResponsiveColumns() {
        assertEquals(1.3f, CLOCK_SETTINGS_LARGE_FONT_SCALE, 0.0001f)
        assertEquals(listOf(5, 10, 15, 20), CLOCK_SETTINGS_DEFAULT_SNOOZE_OPTIONS_MINUTES)
        assertEquals(listOf(0, 15, 30, 60), CLOCK_SETTINGS_DEFAULT_GRADUAL_VOLUME_OPTIONS_SECONDS)

        assertTrue(clockSettingsIsRussianLocale(ruLocale))
        assertFalse(clockSettingsIsRussianLocale(enLocale))

        assertEquals(CLOCK_VM_MIN_SNOOZE_MINUTES, clockSettingsNormalizeSnoozeMinutes(-10))
        assertEquals(CLOCK_VM_MAX_SNOOZE_MINUTES, clockSettingsNormalizeSnoozeMinutes(999))
        assertEquals(CLOCK_VM_MIN_GRADUAL_VOLUME_SECONDS, clockSettingsNormalizeGradualVolumeSeconds(-5))
        assertEquals(CLOCK_VM_MAX_GRADUAL_VOLUME_SECONDS, clockSettingsNormalizeGradualVolumeSeconds(999))

        assertEquals(listOf(5, 10, 15, 20), clockSettingsSnoozeOptions(10))
        assertEquals(listOf(5, 7, 10, 15, 20), clockSettingsSnoozeOptions(7))
        assertEquals(listOf(0, 15, 30, 60), clockSettingsGradualVolumeOptions(30))
        assertEquals(listOf(0, 15, 30, 45, 60), clockSettingsGradualVolumeOptions(45))

        assertEquals("lava.top", clockSettingsSupportHost("https://app.lava.top/pharos"))
        assertEquals("example.org", clockSettingsSupportHost("https://example.org/support"))
        assertEquals("lava.top", clockSettingsSupportHost("not a valid uri ://"))

        assertEquals("Offline", clockSettingsShortEditionLabel("Offline edition"))
        assertEquals("Офлайн", clockSettingsShortEditionLabel("Офлайн-версия"))
        assertEquals("Стандартная", clockSettingsShortEditionLabel("Стандартная версия"))
        assertEquals("2.2.0 · Offline", clockSettingsBuildMeta("2.2.0", "Offline edition"))
        assertEquals("2.2.0", clockSettingsBuildMeta("2.2.0", "   "))
        assertEquals("Offline", clockSettingsBuildMeta("", "Offline edition"))

        assertEquals(4, clockSettingsThemeSelectorColumns(1.0f))
        assertEquals(4, clockSettingsThemeSelectorColumns(1.29f))
        assertEquals(2, clockSettingsThemeSelectorColumns(1.3f))
        assertEquals(2, clockSettingsThemeSelectorColumns(1.6f))
        assertEquals(4, clockSettingsThemeSelectorColumns(Float.NaN))

        assertFalse(clockSettingsShouldShowPermissionsSection(hasNotificationPermission = true, canScheduleExactAlarms = true))
        assertTrue(clockSettingsShouldShowPermissionsSection(hasNotificationPermission = false, canScheduleExactAlarms = true))
        assertTrue(clockSettingsShouldShowPermissionsSection(hasNotificationPermission = true, canScheduleExactAlarms = false))
    }

    // -------------------------------------------------------------------------
    // 4. ClockHelpGuideScreen pure-JVM helpers & technical isolation (w26-clock-copy)
    // -------------------------------------------------------------------------

    @Test
    fun clockHelpGuide_keepsRawApiAndCryptoConstantsOnlyInCollapsedTechnicalDetails() {
        assertEquals("technical_details", HELP_TECHNICAL_DETAILS_SECTION_ID)
        assertTrue(clockHelpIsRussianLocale(ruLocale))
        assertFalse(clockHelpIsRussianLocale(enLocale))
        assertEquals("Help & guide", clockHelpScreenTitle(isRu = false))
        assertEquals("Справка и руководство", clockHelpScreenTitle(isRu = true))

        val enSections = buildClockGuideSections(isRu = false)
        val ruSections = buildClockGuideSections(isRu = true)
        assertEquals(buildEnglishClockGuideSections(), enSections)
        assertEquals(buildRussianClockGuideSections(), ruSections)
        assertEquals(enSections.map { it.id }, ruSections.map { it.id })
        assertEquals(enSections.map { s -> s.items.map { it.id } }, ruSections.map { s -> s.items.map { it.id } })

        val rawApiCryptoTokens = listOf(
            "SCHEDULE_EXACT_ALARM",
            "USE_EXACT_ALARM",
            "VISIBILITY_PRIVATE",
            "FLAG_IMMUTABLE",
            "FLAG_MUTABLE",
            "FLAG_SECURE",
            "POST_NOTIFICATIONS",
            "PHAR02",
            "PHCLK1",
            "AES-256-GCM",
            "PBKDF2",
            "ACTION_BOOT_COMPLETED",
            "elapsedRealtime",
            "allowBackup",
            "usesCleartextTraffic"
        )
        val expectedTechTokens = listOf(
            "VISIBILITY_PRIVATE",
            "FLAG_IMMUTABLE",
            "SCHEDULE_EXACT_ALARM",
            "POST_NOTIFICATIONS",
            "ACTION_BOOT_COMPLETED",
            "FLAG_SECURE",
            "PHAR02",
            "AES-256-GCM",
            "PBKDF2"
        )

        for ((lang, sections) in listOf("EN" to enSections, "RU" to ruSections)) {
            val techSections = sections.filter { it.id == HELP_TECHNICAL_DETAILS_SECTION_ID }
            assertEquals("$lang must have exactly one technical_details section", 1, techSections.size)
            val techSection = techSections.single()
            assertFalse("$lang technical_details must start collapsed", techSection.initiallyExpanded)

            val techBlob = flattenGuideSectionText(techSection)
            for (token in expectedTechTokens) {
                assertTrue("$lang technical_details should document $token", techBlob.contains(token))
            }
            assertFalse("$lang technical_details must never mention USE_EXACT_ALARM", techBlob.contains("USE_EXACT_ALARM"))
            assertFalse("$lang technical_details must never mention FLAG_MUTABLE", techBlob.contains("FLAG_MUTABLE"))

            val primarySections = sections.filter { it.id != HELP_TECHNICAL_DETAILS_SECTION_ID }
            assertTrue("$lang should have primary user-facing sections", primarySections.size >= 5)
            for (section in primarySections) {
                val blob = flattenGuideSectionText(section)
                assertFalse("$lang/${section.id} must not contain '...'", blob.contains("..."))
                assertFalse("$lang/${section.id} must not contain ellipsis", blob.contains('\u2026'))
                for (token in rawApiCryptoTokens) {
                    assertFalse(
                        "$lang primary section ${section.id} leaked raw constant $token",
                        blob.contains(token)
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. Static compliance & security gates across all W26 files
    // -------------------------------------------------------------------------

    @Test
    fun clockSettingsScreen_enforcesSubtitleMaxLines6AndZeroSingleLineTruncation() {
        val text = resolveSourceFile("app-clock/src/main/java/team/pharos/clock/ui/ClockSettingsScreen.kt")
            .readText(Charsets.UTF_8)

        val rowCalls = extractFunctionCalls(text, Regex("""\bPharosListRow\s*\("""))
        assertTrue("Expected at least 10 PharosListRow calls in ClockSettingsScreen.kt", rowCalls.size >= 10)
        for (call in rowCalls) {
            assertTrue(
                "Every PharosListRow in ClockSettingsScreen.kt must specify subtitleMaxLines = 6: $call",
                Regex("""\bsubtitleMaxLines\s*=\s*6\b""").containsMatchIn(call)
            )
        }
        assertFalse(
            "ClockSettingsScreen.kt must not contain maxLines = 1",
            Regex("""\bmaxLines\s*=\s*1\b""").containsMatchIn(text)
        )
        assertFalse(
            "ClockSettingsScreen.kt must not contain softWrap = false",
            Regex("""\bsoftWrap\s*=\s*false\b""").containsMatchIn(text)
        )
        assertFalse("ClockSettingsScreen.kt must not use deprecated ChevronRight", text.contains("ChevronRight"))
        assertTrue(
            "ClockSettingsScreen.kt must use AutoMirrored NavigateNext",
            text.contains("Icons.AutoMirrored.Rounded.NavigateNext")
        )
        assertTrue(
            "ClockSettingsScreen.kt toggle rows must use Role.Switch + null Switch callback",
            text.contains("role = Role.Switch") && text.contains("onCheckedChange = null")
        )
    }

    @Test
    fun alarmRingingService_enforcesLockScreenPrivacyImmutablePendingIntentsAndZeroForbiddenApis() {
        val text = resolveSourceFile("app-clock/src/main/java/team/pharos/clock/alarm/AlarmRingingService.kt")
            .readText(Charsets.UTF_8)

        assertTrue("AlarmRingingService must enforce VISIBILITY_PRIVATE", text.contains("NotificationCompat.VISIBILITY_PRIVATE"))
        assertTrue("AlarmRingingService must set redacted publicVersion", text.contains(".setPublicVersion("))
        assertFalse("AlarmRingingService must never use FLAG_MUTABLE", text.contains("FLAG_MUTABLE"))
        assertFalse("AlarmRingingService must never use USE_EXACT_ALARM", text.contains("USE_EXACT_ALARM"))
        assertFalse("AlarmRingingService must not call Log.*", Regex("""\bLog\.[vdiwe]\s*\(""").containsMatchIn(text))

        val pendingIntentCalls = extractFunctionCalls(
            text,
            Regex("""PendingIntent\.get(?:Broadcast|Activity|Service|ForegroundService)\s*\(""")
        )
        assertTrue("Expected at least 3 PendingIntent creations in AlarmRingingService.kt", pendingIntentCalls.size >= 3)
        for (call in pendingIntentCalls) {
            assertTrue(
                "Every PendingIntent in AlarmRingingService.kt must enforce FLAG_IMMUTABLE: $call",
                call.contains("FLAG_IMMUTABLE")
            )
        }
        assertTrue("AlarmRingingService must guard SecurityException", text.contains("SecurityException"))
        assertTrue("AlarmRingingService must stop foreground cleanly", text.contains("stopForeground("))
    }

    @Test
    fun stringsXmlEnAndRu_haveStrictOneToOneParityMatchingPlaceholdersAndZeroEllipsis() {
        val enStrings = parseAndroidStringsXml(resolveSourceFile("app-clock/src/main/res/values/strings.xml"))
        val ruStrings = parseAndroidStringsXml(resolveSourceFile("app-clock/src/main/res/values-ru/strings.xml"))

        assertTrue("Expected at least 194 strings in app-clock EN strings.xml", enStrings.size >= 194)
        assertEquals("EN and RU strings.xml keys must match 1:1", enStrings.keys, ruStrings.keys)

        val formatSpecifierRegex = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")
        for ((key, enVal) in enStrings) {
            val ruVal = ruStrings.getValue(key)
            assertFalse("EN string '$key' must not contain '...'", enVal.contains("..."))
            assertFalse("RU string '$key' must not contain '...'", ruVal.contains("..."))
            assertFalse("EN string '$key' must not contain Unicode ellipsis", enVal.contains('\u2026'))
            assertFalse("RU string '$key' must not contain Unicode ellipsis", ruVal.contains('\u2026'))

            val enSpecs = formatSpecifierRegex.findAll(enVal).map { it.value }.sorted().toList()
            val ruSpecs = formatSpecifierRegex.findAll(ruVal).map { it.value }.sorted().toList()
            assertEquals("Format specifiers mismatch for string key '$key'", enSpecs, ruSpecs)
        }
    }

    @Test
    fun wave26TargetFiles_areStrictlyWithin800LocAndSecurityCompliant() {
        val targetFiles = listOf(
            "app-clock/src/main/java/team/pharos/clock/ui/TimersScreen.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/CustomTimerDialog.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/StopwatchScreen.kt",
            "app-clock/src/main/java/team/pharos/clock/alarm/AlarmRingingActivity.kt",
            "app-clock/src/main/java/team/pharos/clock/alarm/AlarmRingingService.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockSettingsScreen.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockHelpGuideScreen.kt"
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
            assertFalse("$relPath must not reference USE_EXACT_ALARM", text.contains("USE_EXACT_ALARM"))
            assertFalse("$relPath must not reference FLAG_MUTABLE", text.contains("FLAG_MUTABLE"))
        }
    }

    private fun flattenGuideSectionText(section: PharosGuideSection): String = buildString {
        appendLine(section.title)
        section.summary?.let(::appendLine)
        for (item in section.items) {
            appendLine(item.title)
            appendLine(item.body)
            item.keywords.forEach(::appendLine)
            item.table?.let { table ->
                table.headers.forEach(::appendLine)
                table.rows.forEach { row -> row.forEach(::appendLine) }
                table.caption?.let(::appendLine)
            }
            item.callout?.let { callout ->
                callout.title?.let(::appendLine)
                appendLine(callout.body)
            }
            item.codeExamples.forEach { ex ->
                appendLine(ex.code)
                ex.label?.let(::appendLine)
                ex.caption?.let(::appendLine)
            }
        }
    }

    private fun extractFunctionCalls(source: String, startPattern: Regex): List<String> {
        val result = mutableListOf<String>()
        for (match in startPattern.findAll(source)) {
            val openIndex = match.range.last
            var depth = 0
            var closeIndex = -1
            for (i in openIndex until source.length) {
                when (source[i]) {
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
            assertTrue("Unbalanced parentheses for call starting at ${match.range.first}", closeIndex > openIndex)
            result.add(source.substring(match.range.first, closeIndex + 1))
        }
        return result
    }

    private fun parseAndroidStringsXml(file: File): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>(nodes.length)
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            assertTrue("Blank string name in ${file.name}", name.isNotBlank())
            assertFalse("Duplicate string key '$name' in ${file.name}", map.containsKey(name))
            map[name] = element.textContent
        }
        return map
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
