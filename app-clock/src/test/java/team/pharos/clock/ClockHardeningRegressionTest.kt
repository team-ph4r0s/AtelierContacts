package team.pharos.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import team.pharos.clock.alarm.AlarmRingingService
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.alarm.RC_SNOOZE_OFFSET
import team.pharos.clock.core.DismissMode

class ClockHardeningRegressionTest {

    @Test
    fun challengeTypeForPreservesExactDismissModeDifficulty() {
        assertEquals("NONE", AlarmScheduler.challengeTypeFor(DismissMode.NONE))
        assertEquals("MATH_EASY", AlarmScheduler.challengeTypeFor(DismissMode.MATH_EASY))
        assertEquals("MATH_MEDIUM", AlarmScheduler.challengeTypeFor(DismissMode.MATH_MEDIUM))
        assertEquals("MATH_HARD", AlarmScheduler.challengeTypeFor(DismissMode.MATH_HARD))
        assertEquals("SHAKE", AlarmScheduler.challengeTypeFor(DismissMode.SHAKE))
    }

    @Test
    fun ringingServiceNormalizesRoutingWhilePreservingMathDifficulty() {
        assertEquals("MATH", AlarmRingingService.normalizeChallengeType("MATH_EASY"))
        assertEquals("MATH", AlarmRingingService.normalizeChallengeType("MATH_MEDIUM"))
        assertEquals("MATH", AlarmRingingService.normalizeChallengeType("MATH_HARD"))
        assertEquals("SHAKE", AlarmRingingService.normalizeChallengeType("SHAKE"))
        assertEquals("NONE", AlarmRingingService.normalizeChallengeType("unknown"))

        assertEquals("MATH_MEDIUM", AlarmRingingService.preserveChallengeMode("math_medium"))
        assertEquals("MATH_HARD", AlarmRingingService.preserveChallengeMode("MATH_HARD"))
        assertEquals("MATH_EASY", AlarmRingingService.preserveChallengeMode("MATH_EASY"))
        assertEquals("SHAKE", AlarmRingingService.preserveChallengeMode("shake"))
        assertEquals("NONE", AlarmRingingService.preserveChallengeMode(null))
    }

    @Test
    fun snoozeRequestCodeMatchesUnifiedCancelOffsetAndDiffersFromPrimary() {
        for (alarmId in listOf(1L, 42L, 99_999L, Long.MAX_VALUE / 2)) {
            val snoozeRc = AlarmScheduler.snoozeRequestCodeFor(alarmId)
            val cancelSnoozeRc = AlarmScheduler.requestCodeFor(alarmId, RC_SNOOZE_OFFSET)
            val primaryRc = AlarmScheduler.requestCodeFor(alarmId, 0)

            assertEquals(cancelSnoozeRc, snoozeRc)
            assertNotEquals(primaryRc, snoozeRc)
        }
    }
}
