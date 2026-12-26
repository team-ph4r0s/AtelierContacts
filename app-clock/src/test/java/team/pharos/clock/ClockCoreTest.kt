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
}
