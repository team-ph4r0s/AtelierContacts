package team.pharos.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.FRI_BIT
import team.pharos.clock.core.MON_BIT
import team.pharos.clock.core.SAT_BIT
import team.pharos.clock.core.StopwatchLap
import team.pharos.clock.core.SUN_BIT
import team.pharos.clock.core.THU_BIT
import team.pharos.clock.core.TUE_BIT
import team.pharos.clock.core.WED_BIT
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.WEEKENDS_MASK
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.core.dayBitFor
import team.pharos.clock.core.formatRemainingUntil
import team.pharos.clock.core.formatRepeatSummary
import team.pharos.clock.core.generateMathChallenge
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ClockCoreTest {

    private val utc: ZoneId = ZoneId.of("UTC")
    private val newYork: ZoneId = ZoneId.of("America/New_York")

    private fun epoch(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int = 0,
        zone: ZoneId = utc
    ): Long = ZonedDateTime.of(year, month, day, hour, minute, second, 0, zone)
        .toInstant()
        .toEpochMilli()

    private fun alarm(
        hour: Int = 7,
        minute: Int = 30,
        repeatDaysMask: Int = 0,
        isEnabled: Boolean = true,
        skipNextTriggerEpochMillis: Long? = null
    ): AlarmItem = AlarmItem(
        id = 1L,
        uid = "test-alarm",
        hour = hour,
        minute = minute,
        label = "Wake up",
        repeatDaysMask = repeatDaysMask,
        isEnabled = isEnabled,
        skipNextTriggerEpochMillis = skipNextTriggerEpochMillis
    )

    @Test
    fun disabledAlarmReturnsNull() {
        val now = epoch(2026, 5, 4, 6, 0)
        assertNull(computeNextTriggerMillis(alarm(isEnabled = false), now, utc))
    }

    @Test
    fun oneShotLaterTodayReturnsToday() {
        val now = epoch(2026, 5, 4, 6, 0)
        val expected = epoch(2026, 5, 4, 7, 30)
        assertEquals(expected, computeNextTriggerMillis(alarm(hour = 7, minute = 30), now, utc))
    }

    @Test
    fun oneShotAtExactNowReturnsTomorrow() {
        val now = epoch(2026, 5, 4, 7, 30)
        val expected = epoch(2026, 5, 5, 7, 30)
        assertEquals(expected, computeNextTriggerMillis(alarm(hour = 7, minute = 30), now, utc))
    }

    @Test
    fun oneShotEarlierTodayReturnsTomorrow() {
        val now = epoch(2026, 5, 4, 8, 15)
        val expected = epoch(2026, 5, 5, 7, 30)
        assertEquals(expected, computeNextTriggerMillis(alarm(hour = 7, minute = 30), now, utc))
    }

    @Test
    fun oneShotSkipsNextTriggerAndReturnsFollowingDay() {
        val now = epoch(2026, 5, 4, 6, 0)
        val skipped = epoch(2026, 5, 4, 7, 30)
        val expected = epoch(2026, 5, 5, 7, 30)
        val result = computeNextTriggerMillis(
            alarm(hour = 7, minute = 30, skipNextTriggerEpochMillis = skipped),
            now,
            utc
        )
        assertEquals(expected, result)
    }

    @Test
    fun repeatingWeekdaysOnFridayAfterTimeJumpsToMonday() {
        // 2026-05-08 is Friday
        val now = epoch(2026, 5, 8, 9, 0)
        val expected = epoch(2026, 5, 11, 7, 30)
        assertEquals(
            expected,
            computeNextTriggerMillis(alarm(hour = 7, minute = 30, repeatDaysMask = WEEKDAYS_MASK), now, utc)
        )
    }

    @Test
    fun repeatingWeekdaysOnSaturdayJumpsToMonday() {
        // 2026-05-09 is Saturday
        val now = epoch(2026, 5, 9, 6, 0)
        val expected = epoch(2026, 5, 11, 7, 30)
        assertEquals(
            expected,
            computeNextTriggerMillis(alarm(hour = 7, minute = 30, repeatDaysMask = WEEKDAYS_MASK), now, utc)
        )
    }

    @Test
    fun repeatingWeekendsOnMondayJumpsToSaturday() {
        // 2026-05-04 is Monday
        val now = epoch(2026, 5, 4, 6, 0)
        val expected = epoch(2026, 5, 9, 9, 0)
        assertEquals(
            expected,
            computeNextTriggerMillis(alarm(hour = 9, minute = 0, repeatDaysMask = WEEKENDS_MASK), now, utc)
        )
    }

    @Test
    fun repeatingCustomDaysSelectsNextMatchingDay() {
        // 2026-05-04 is Monday; after 08:00 next Mon/Wed/Fri is Wednesday 2026-05-06
        val now = epoch(2026, 5, 4, 8, 0)
        val expected = epoch(2026, 5, 6, 7, 30)
        val mask = MON_BIT or WED_BIT or FRI_BIT
        assertEquals(
            expected,
            computeNextTriggerMillis(alarm(hour = 7, minute = 30, repeatDaysMask = mask), now, utc)
        )
    }

    @Test
    fun repeatingAlarmSkipsExactOccurrenceAndFindsFollowing() {
        // 2026-05-04 is Monday; skipping Monday 07:30 advances to Wednesday 07:30
        val now = epoch(2026, 5, 4, 6, 0)
        val skipped = epoch(2026, 5, 4, 7, 30)
        val expected = epoch(2026, 5, 6, 7, 30)
        val mask = MON_BIT or WED_BIT or FRI_BIT
        val result = computeNextTriggerMillis(
            alarm(hour = 7, minute = 30, repeatDaysMask = mask, skipNextTriggerEpochMillis = skipped),
            now,
            utc
        )
        assertEquals(expected, result)
    }

    @Test
    fun repeatingSingleDaySkipAdvancesToFollowingWeek() {
        // 2026-05-05 is Tuesday; next Monday is 2026-05-11; skipping it yields 2026-05-18
        val now = epoch(2026, 5, 5, 10, 0)
        val skipped = epoch(2026, 5, 11, 7, 30)
        val expected = epoch(2026, 5, 18, 7, 30)
        val result = computeNextTriggerMillis(
            alarm(hour = 7, minute = 30, repeatDaysMask = MON_BIT, skipNextTriggerEpochMillis = skipped),
            now,
            utc
        )
        assertEquals(expected, result)
    }

    @Test
    fun stalePastSkipDoesNotAffectNextTrigger() {
        val now = epoch(2026, 5, 4, 6, 0)
        val staleSkip = epoch(2026, 5, 3, 7, 30)
        val expected = epoch(2026, 5, 4, 7, 30)
        val result = computeNextTriggerMillis(
            alarm(hour = 7, minute = 30, repeatDaysMask = ALL_DAYS_MASK, skipNextTriggerEpochMillis = staleSkip),
            now,
            utc
        )
        assertEquals(expected, result)
    }

    @Test
    fun dstSpringForwardResolvesGapSafely() {
        // 2026-03-08 02:00 jumps to 03:00 in America/New_York
        val now = ZonedDateTime.of(2026, 3, 8, 1, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val trigger = computeNextTriggerMillis(alarm(hour = 2, minute = 30, repeatDaysMask = ALL_DAYS_MASK), now, newYork)
        assertNotNull(trigger)
        val zdt = Instant.ofEpochMilli(trigger!!).atZone(newYork)
        assertEquals(2026, zdt.year)
        assertEquals(3, zdt.monthValue)
        assertEquals(8, zdt.dayOfMonth)
        assertEquals(3, zdt.hour)
        assertEquals(30, zdt.minute)
        assertTrue(trigger > now)
    }

    @Test
    fun dstFallBackSchedulesNextValidDayCleanly() {
        // 2026-11-01 02:00 falls back to 01:00 in America/New_York (25-hour day)
        val before = ZonedDateTime.of(2026, 10, 31, 22, 0, 0, 0, newYork).toInstant().toEpochMilli()
        val trigger = computeNextTriggerMillis(alarm(hour = 7, minute = 0, repeatDaysMask = ALL_DAYS_MASK), before, newYork)
        assertNotNull(trigger)
        val zdt = Instant.ofEpochMilli(trigger!!).atZone(newYork)
        assertEquals(11, zdt.monthValue)
        assertEquals(1, zdt.dayOfMonth)
        assertEquals(7, zdt.hour)
        // Elapsed wall time between 22:00 EDT and 07:00 EST is 10 hours (not 9)
        assertEquals(10 to 0, formatRemainingUntil(trigger, before))
    }

    @Test
    fun dayBitForCoversAllSevenDaysUniquely() {
        assertEquals(MON_BIT, dayBitFor(DayOfWeek.MONDAY))
        assertEquals(TUE_BIT, dayBitFor(DayOfWeek.TUESDAY))
        assertEquals(WED_BIT, dayBitFor(DayOfWeek.WEDNESDAY))
        assertEquals(THU_BIT, dayBitFor(DayOfWeek.THURSDAY))
        assertEquals(FRI_BIT, dayBitFor(DayOfWeek.FRIDAY))
        assertEquals(SAT_BIT, dayBitFor(DayOfWeek.SATURDAY))
        assertEquals(SUN_BIT, dayBitFor(DayOfWeek.SUNDAY))
        val combined = DayOfWeek.entries.fold(0) { acc, day -> acc or dayBitFor(day) }
        assertEquals(ALL_DAYS_MASK, combined)
    }

    @Test
    fun formatRemainingUntilComputesHoursAndMinutes() {
        val now = epoch(2026, 5, 4, 6, 0)
        val trigger = now + ((8 * 60 + 45) * 60_000L) + 30_000L
        assertEquals(8 to 45, formatRemainingUntil(trigger, now))
    }

    @Test
    fun formatRemainingUntilClampsNegativeDeltaToZero() {
        val now = epoch(2026, 5, 4, 6, 0)
        assertEquals(0 to 0, formatRemainingUntil(now - 120_000L, now))
    }

    @Test
    fun generateMathChallengeIsDeterministicAcrossModes() {
        listOf(DismissMode.MATH_EASY, DismissMode.MATH_MEDIUM, DismissMode.MATH_HARD).forEach { mode ->
            val first = generateMathChallenge(mode, seed = 42L)
            val second = generateMathChallenge(mode, seed = 42L)
            assertEquals(first, second)
            assertTrue(first.prompt.isNotBlank())
        }
        val easy = generateMathChallenge(DismissMode.MATH_EASY, seed = 99L)
        val medium = generateMathChallenge(DismissMode.MATH_MEDIUM, seed = 99L)
        val hard = generateMathChallenge(DismissMode.MATH_HARD, seed = 99L)
        assertTrue(easy.prompt.contains("+"))
        assertTrue(medium.prompt.contains("×") && medium.prompt.contains("+"))
        assertTrue(hard.prompt.contains("×") && hard.prompt.contains("-"))
        assertNotEquals(easy, generateMathChallenge(DismissMode.MATH_EASY, seed = 100L))
    }

    @Test
    fun generateMathChallengeAnswersMatchPrompts() {
        for (seed in 0L until 25L) {
            val easy = generateMathChallenge(DismissMode.MATH_EASY, seed)
            val easyParts = easy.prompt.split(" + ").map { it.toInt() }
            assertEquals(easyParts[0] + easyParts[1], easy.answer)

            val medium = generateMathChallenge(DismissMode.MATH_MEDIUM, seed)
            val mediumMatch = Regex("""(\d+) × (\d+) \+ (\d+)""").matchEntire(medium.prompt)
            assertNotNull(mediumMatch)
            val (ma, mb, mc) = mediumMatch!!.destructured
            assertEquals(ma.toInt() * mb.toInt() + mc.toInt(), medium.answer)

            val hard = generateMathChallenge(DismissMode.MATH_HARD, seed)
            val hardMatch = Regex("""(\d+) × (\d+) - (\d+) × (\d+)""").matchEntire(hard.prompt)
            assertNotNull(hardMatch)
            val (ha, hb, hc, hd) = hardMatch!!.destructured
            assertEquals(ha.toInt() * hb.toInt() - hc.toInt() * hd.toInt(), hard.answer)
            assertTrue(hard.answer > 0)
        }
    }

    @Test
    fun formatRepeatSummaryEnglish() {
        assertEquals("Once", formatRepeatSummary(0, isRu = false))
        assertEquals("Daily", formatRepeatSummary(ALL_DAYS_MASK, isRu = false))
        assertEquals("Weekdays", formatRepeatSummary(WEEKDAYS_MASK, isRu = false))
        assertEquals("Weekends", formatRepeatSummary(WEEKENDS_MASK, isRu = false))
        assertEquals("Mon, Wed, Fri", formatRepeatSummary(MON_BIT or WED_BIT or FRI_BIT, isRu = false))
    }

    @Test
    fun formatRepeatSummaryRussian() {
        assertEquals("Один раз", formatRepeatSummary(0, isRu = true))
        assertEquals("Ежедневно", formatRepeatSummary(ALL_DAYS_MASK, isRu = true))
        assertEquals("По будням", formatRepeatSummary(WEEKDAYS_MASK, isRu = true))
        assertEquals("По выходным", formatRepeatSummary(WEEKENDS_MASK, isRu = true))
        assertEquals("Пн, Ср, Пт", formatRepeatSummary(MON_BIT or WED_BIT or FRI_BIT, isRu = true))
    }

    @Test
    fun oneShotMidnightAlarmWrapsAcrossMidnight() {
        val now = epoch(2026, 5, 4, 23, 59, second = 30)
        val expected = epoch(2026, 5, 5, 0, 0)
        assertEquals(expected, computeNextTriggerMillis(alarm(hour = 0, minute = 0), now, utc))
    }

    @Test
    fun oneShotWrapsAcrossYearBoundary() {
        val now = epoch(2026, 12, 31, 23, 55)
        val expected = epoch(2027, 1, 1, 0, 5)
        assertEquals(expected, computeNextTriggerMillis(alarm(hour = 0, minute = 5), now, utc))
    }

    @Test
    fun oneShotLateNightFromMidnightStaysSameDay() {
        val now = epoch(2026, 5, 4, 0, 0)
        val expected = epoch(2026, 5, 4, 23, 59)
        assertEquals(expected, computeNextTriggerMillis(alarm(hour = 23, minute = 59), now, utc))
    }

    @Test
    fun repeatingAlarmWrapsFromSundayNightToMondayMidnight() {
        // 2026-05-10 is Sunday
        val now = epoch(2026, 5, 10, 23, 50)
        val expected = epoch(2026, 5, 11, 0, 0)
        assertEquals(
            expected,
            computeNextTriggerMillis(alarm(hour = 0, minute = 0, repeatDaysMask = MON_BIT), now, utc)
        )
    }

    @Test
    fun extraBitsAboveAllDaysMaskAreIgnored() {
        // 2026-05-08 is Friday
        val now = epoch(2026, 5, 8, 9, 0)
        val expectedOneShot = epoch(2026, 5, 9, 7, 30)
        assertEquals(
            expectedOneShot,
            computeNextTriggerMillis(alarm(hour = 7, minute = 30, repeatDaysMask = 128), now, utc)
        )

        val expectedWeekday = epoch(2026, 5, 11, 7, 30)
        assertEquals(
            expectedWeekday,
            computeNextTriggerMillis(
                alarm(hour = 7, minute = 30, repeatDaysMask = WEEKDAYS_MASK or 0xFF00),
                now,
                utc
            )
        )
    }

    @Test
    fun eachSingleDayBitSchedulesStrictlyOnMatchingDayOfWeek() {
        // 2026-05-04 is Monday 12:00 UTC
        val now = epoch(2026, 5, 4, 12, 0)
        for (targetDay in DayOfWeek.entries) {
            val mask = dayBitFor(targetDay)
            val trigger = computeNextTriggerMillis(
                alarm(hour = 7, minute = 0, repeatDaysMask = mask),
                now,
                utc
            )
            assertNotNull("Expected trigger for $targetDay", trigger)
            val zdt = Instant.ofEpochMilli(trigger!!).atZone(utc)
            assertEquals(targetDay, zdt.dayOfWeek)
            assertEquals(7, zdt.hour)
            assertEquals(0, zdt.minute)
            assertTrue(trigger > now)
        }
    }

    @Test
    fun repeatingWeekendsAdvancesFromSaturdayAfterTimeToSundayThenNextSaturday() {
        // 2026-05-09 is Saturday, 2026-05-10 is Sunday
        val saturdayAfter = epoch(2026, 5, 9, 10, 0)
        assertEquals(
            epoch(2026, 5, 10, 9, 0),
            computeNextTriggerMillis(alarm(hour = 9, minute = 0, repeatDaysMask = WEEKENDS_MASK), saturdayAfter, utc)
        )

        val sundayAfter = epoch(2026, 5, 10, 10, 0)
        assertEquals(
            epoch(2026, 5, 16, 9, 0),
            computeNextTriggerMillis(alarm(hour = 9, minute = 0, repeatDaysMask = WEEKENDS_MASK), sundayAfter, utc)
        )
    }

    @Test
    fun repeatingSingleSundayAfterTimeSchedulesNextWeek() {
        // 2026-05-10 is Sunday
        val now = epoch(2026, 5, 10, 10, 0)
        val expected = epoch(2026, 5, 17, 7, 30)
        assertEquals(
            expected,
            computeNextTriggerMillis(alarm(hour = 7, minute = 30, repeatDaysMask = SUN_BIT), now, utc)
        )
    }

    @Test
    fun formatRepeatSummaryMasksHighBits() {
        assertEquals("Once", formatRepeatSummary(128, isRu = false))
        assertEquals("Один раз", formatRepeatSummary(128, isRu = true))
        assertEquals("Sat", formatRepeatSummary(SAT_BIT or 256, isRu = false))
        assertEquals("Сб", formatRepeatSummary(SAT_BIT or 256, isRu = true))
    }

    @Test
    fun dstSpringForwardOneShotInGapResolvesSafelyAfterNow() {
        val now = ZonedDateTime.of(2026, 3, 8, 1, 30, 0, 0, newYork).toInstant().toEpochMilli()
        val trigger = computeNextTriggerMillis(alarm(hour = 2, minute = 15, repeatDaysMask = 0), now, newYork)
        assertNotNull(trigger)
        val zdt = Instant.ofEpochMilli(trigger!!).atZone(newYork)
        assertEquals(2026, zdt.year)
        assertEquals(3, zdt.monthValue)
        assertEquals(8, zdt.dayOfMonth)
        assertEquals(3, zdt.hour)
        assertEquals(15, zdt.minute)
        assertTrue(trigger > now)
    }

    @Test
    fun dstFallBackAmbiguousLocalTimeResolvesAfterNow() {
        // 2026-11-01 01:30 occurs twice in America/New_York (EDT then EST)
        val now = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, newYork).toInstant().toEpochMilli()
        val trigger = computeNextTriggerMillis(alarm(hour = 1, minute = 30, repeatDaysMask = ALL_DAYS_MASK), now, newYork)
        assertNotNull(trigger)
        val zdt = Instant.ofEpochMilli(trigger!!).atZone(newYork)
        assertEquals(11, zdt.monthValue)
        assertEquals(1, zdt.dayOfMonth)
        assertEquals(1, zdt.hour)
        assertEquals(30, zdt.minute)
        assertTrue(trigger > now)
    }

    @Test
    fun dstEuropeBerlinSpringForwardResolvesGapSafely() {
        val berlin = ZoneId.of("Europe/Berlin")
        // 2026-03-29 02:00 jumps to 03:00 in Europe/Berlin
        val now = ZonedDateTime.of(2026, 3, 29, 1, 0, 0, 0, berlin).toInstant().toEpochMilli()
        val trigger = computeNextTriggerMillis(alarm(hour = 2, minute = 45, repeatDaysMask = ALL_DAYS_MASK), now, berlin)
        assertNotNull(trigger)
        val zdt = Instant.ofEpochMilli(trigger!!).atZone(berlin)
        assertEquals(2026, zdt.year)
        assertEquals(3, zdt.monthValue)
        assertEquals(29, zdt.dayOfMonth)
        assertEquals(3, zdt.hour)
        assertEquals(45, zdt.minute)
        assertTrue(trigger > now)
    }

    @Test
    fun snoozeOffsetComputesExpectedRemainingHoursAndMinutes() {
        val defaultAlarm = AlarmItem(uid = "default-snooze", hour = 7, minute = 0)
        assertEquals(10, defaultAlarm.snoozeMinutes)
        assertEquals(30, defaultAlarm.gradualVolumeSeconds)

        val now = epoch(2026, 5, 4, 6, 50)
        val baseTrigger = computeNextTriggerMillis(defaultAlarm, now, utc)!!
        for (snoozeMinutes in listOf(5, 10, 15, 60)) {
            val snoozedTrigger = baseTrigger + snoozeMinutes * 60_000L
            assertEquals(
                (snoozeMinutes / 60) to (snoozeMinutes % 60),
                formatRemainingUntil(snoozedTrigger, baseTrigger)
            )
        }
        assertEquals(0 to 9, formatRemainingUntil(baseTrigger + 9 * 60_000L + 59_999L, baseTrigger))
    }

    @Test
    fun outOfRangeHourAndMinuteAreCoercedSafely() {
        val now = epoch(2026, 5, 4, 6, 0)
        val highTrigger = computeNextTriggerMillis(alarm(hour = 25, minute = 90), now, utc)
        assertEquals(epoch(2026, 5, 4, 23, 59), highTrigger)

        val lowTrigger = computeNextTriggerMillis(alarm(hour = -3, minute = -5), now, utc)
        assertEquals(epoch(2026, 5, 5, 0, 0), lowTrigger)
    }

    @Test
    fun disabledAlarmReturnsNullAcrossRepeatingMidnightAndSkipCases() {
        val midnight = epoch(2026, 5, 4, 23, 59)
        assertNull(computeNextTriggerMillis(alarm(hour = 0, minute = 0, isEnabled = false), midnight, utc))
        assertNull(
            computeNextTriggerMillis(
                alarm(
                    hour = 7,
                    minute = 30,
                    repeatDaysMask = WEEKDAYS_MASK,
                    isEnabled = false,
                    skipNextTriggerEpochMillis = epoch(2026, 5, 5, 7, 30)
                ),
                midnight,
                utc
            )
        )
        assertNull(computeNextTriggerMillis(alarm(hour = 99, minute = -1, isEnabled = false), midnight, utc))
    }

    @Test
    fun formatRemainingUntilHandlesBoundaryAndMultiDayDeltas() {
        val now = epoch(2026, 5, 4, 6, 0)
        assertEquals(0 to 0, formatRemainingUntil(now, now))
        assertEquals(0 to 0, formatRemainingUntil(now + 59_999L, now))
        assertEquals(0 to 1, formatRemainingUntil(now + 60_000L, now))
        assertEquals(25 to 5, formatRemainingUntil(now + ((25 * 60 + 5) * 60_000L), now))
    }

    @Test
    fun stopwatchLapPreservesSplitsAndTotals() {
        val lap1 = StopwatchLap(number = 1, lapMillis = 12_345L, totalMillis = 12_345L)
        val lap2 = StopwatchLap(number = 2, lapMillis = 15_000L, totalMillis = 27_345L)
        val longLap = StopwatchLap(number = 3, lapMillis = 360_000_000L, totalMillis = 360_027_345L)
        assertEquals(1, lap1.number)
        assertEquals(lap1.totalMillis + lap2.lapMillis, lap2.totalMillis)
        assertEquals(lap2.totalMillis + longLap.lapMillis, longLap.totalMillis)
    }
}
