package team.pharos.design

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.design.theme.PharosDesignPreferences
import team.pharos.design.theme.shouldShowSupportBannerFor

class PharosDesignPreferencesTest {

    private val dayMillis = 86_400_000L
    private val thirtyDaysMillis = PharosDesignPreferences.SUPPORT_BANNER_INTERVAL_MILLIS
    private val baseTimeMillis = 1_700_000_000_000L

    @Test
    fun returnsFalseWhenFirstLaunchNotRecorded() {
        assertFalse(
            shouldShowSupportBannerFor(
                launchCount = 10,
                firstLaunchEpochMillis = 0L,
                lastPromptEpochMillis = 0L,
                dismissedForever = false,
                nowMillis = baseTimeMillis + thirtyDaysMillis * 2
            )
        )
    }

    @Test
    fun returnsFalseWhenLaunchCountBelowMinimum() {
        assertFalse(
            shouldShowSupportBannerFor(
                launchCount = 4,
                firstLaunchEpochMillis = baseTimeMillis,
                lastPromptEpochMillis = 0L,
                dismissedForever = false,
                nowMillis = baseTimeMillis + thirtyDaysMillis
            )
        )
    }

    @Test
    fun returnsFalseBeforeThirtyDaysSinceFirstLaunch() {
        assertFalse(
            shouldShowSupportBannerFor(
                launchCount = 5,
                firstLaunchEpochMillis = baseTimeMillis,
                lastPromptEpochMillis = 0L,
                dismissedForever = false,
                nowMillis = baseTimeMillis + thirtyDaysMillis - 1L
            )
        )
    }

    @Test
    fun returnsFalseBeforeThirtyDaysSinceLastPrompt() {
        assertFalse(
            shouldShowSupportBannerFor(
                launchCount = 12,
                firstLaunchEpochMillis = baseTimeMillis,
                lastPromptEpochMillis = baseTimeMillis + 40L * dayMillis,
                dismissedForever = false,
                nowMillis = baseTimeMillis + 69L * dayMillis
            )
        )
    }

    @Test
    fun returnsFalseWhenDismissedForever() {
        assertFalse(
            shouldShowSupportBannerFor(
                launchCount = 20,
                firstLaunchEpochMillis = baseTimeMillis,
                lastPromptEpochMillis = 0L,
                dismissedForever = true,
                nowMillis = baseTimeMillis + thirtyDaysMillis * 3
            )
        )
    }

    @Test
    fun returnsTrueAtMinimumLaunchesAndInterval() {
        assertTrue(
            shouldShowSupportBannerFor(
                launchCount = 5,
                firstLaunchEpochMillis = baseTimeMillis,
                lastPromptEpochMillis = 0L,
                dismissedForever = false,
                nowMillis = baseTimeMillis + thirtyDaysMillis
            )
        )
    }

    @Test
    fun returnsTrueAfterThirtyDaysSinceLastPrompt() {
        assertTrue(
            shouldShowSupportBannerFor(
                launchCount = 8,
                firstLaunchEpochMillis = baseTimeMillis,
                lastPromptEpochMillis = baseTimeMillis + 40L * dayMillis,
                dismissedForever = false,
                nowMillis = baseTimeMillis + 70L * dayMillis
            )
        )
    }
}
