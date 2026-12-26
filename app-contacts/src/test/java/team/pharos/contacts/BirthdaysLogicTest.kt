package team.pharos.contacts

import java.time.Instant
import java.time.LocalDate
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import team.pharos.common.ContactRecord
import team.pharos.contacts.data.BirthdayBucket
import team.pharos.contacts.data.BirthdayCalendarSyncManager
import team.pharos.contacts.data.BirthdaysHelper

class BirthdaysLogicTest {

    @Test
    fun parseBirthdayHandlesIsoFullCompactAndYearlessFormats() {
        assertEquals(Triple(1990, 5, 15), BirthdaysHelper.parseBirthday("1990-05-15"))
        assertEquals(Triple(1990, 5, 15), BirthdaysHelper.parseBirthday("  1990-05-15  "))
        assertEquals(Triple(null, 5, 15), BirthdaysHelper.parseBirthday("--05-15"))
        assertEquals(Triple(1990, 5, 15), BirthdaysHelper.parseBirthday("19900515"))
        assertEquals(Triple(2000, 2, 29), BirthdaysHelper.parseBirthday("2000-02-29"))
        assertEquals(Triple(2000, 2, 29), BirthdaysHelper.parseBirthday("20000229"))
        assertEquals(Triple(null, 2, 29), BirthdaysHelper.parseBirthday("--02-29"))
    }

    @Test
    fun parseBirthdayRejectsInvalidStrings() {
        val invalid = listOf(
            null,
            "",
            "   ",
            "not-a-date",
            "2020-13-01",
            "2020-00-10",
            "2020-02-30",
            "2021-02-29",
            "20210229",
            "--02-30",
            "--13-01",
            "0000-05-15",
            "1990/05/15"
        )
        invalid.forEach { value ->
            assertNull("Expected null for '$value'", BirthdaysHelper.parseBirthday(value))
        }
    }

    @Test
    fun feb29MapsToFeb28InNonLeapYearsAndFeb29InLeapYears() {
        val leapContact = ContactRecord(id = 1L, displayName = "Anna", birthday = "2000-02-29")
        val yearlessLeap = ContactRecord(id = 2L, displayName = "Boris", birthday = "--02-29")

        val nonLeapResult = BirthdaysHelper.computeUpcoming(
            contacts = listOf(leapContact, yearlessLeap),
            today = LocalDate.of(2025, 2, 27)
        )
        assertEquals(LocalDate.of(2025, 2, 28), nonLeapResult[0].nextDate)
        assertEquals(1, nonLeapResult[0].daysUntil)
        assertEquals(25, nonLeapResult[0].turningAge)
        assertEquals(BirthdayBucket.THIS_WEEK, nonLeapResult[0].bucket)
        assertEquals(LocalDate.of(2025, 2, 28), nonLeapResult[1].nextDate)
        assertNull(nonLeapResult[1].turningAge)

        val leapResult = BirthdaysHelper.computeUpcoming(
            contacts = listOf(leapContact),
            today = LocalDate.of(2024, 2, 27)
        )
        assertEquals(LocalDate.of(2024, 2, 29), leapResult.single().nextDate)
        assertEquals(2, leapResult.single().daysUntil)
        assertEquals(24, leapResult.single().turningAge)

        val afterNonLeapFallback = BirthdaysHelper.computeUpcoming(
            contacts = listOf(leapContact),
            today = LocalDate.of(2025, 3, 1)
        )
        assertEquals(LocalDate.of(2026, 2, 28), afterNonLeapFallback.single().nextDate)
        assertEquals(364, afterNonLeapFallback.single().daysUntil)
        assertEquals(26, afterNonLeapFallback.single().turningAge)
        assertEquals(BirthdayBucket.LATER, afterNonLeapFallback.single().bucket)
    }

    @Test
    fun computeUpcomingAssignsBucketBoundariesAndSortsByDaysThenName() {
        val today = LocalDate.of(2026, 4, 10)
        val contacts = listOf(
            ContactRecord(id = 1L, displayName = "Later 31", birthday = "1990-05-11"),
            ContactRecord(id = 2L, displayName = "Month 30", birthday = "1990-05-10"),
            ContactRecord(id = 3L, displayName = "Month 8", birthday = "1990-04-18"),
            ContactRecord(id = 4L, displayName = "Week 7", birthday = "1990-04-17"),
            ContactRecord(id = 5L, displayName = "Week 1", birthday = "1990-04-11"),
            ContactRecord(id = 6L, displayName = "Zoe Today", birthday = "1990-04-10"),
            ContactRecord(id = 7L, displayName = "Anna Today", birthday = "1995-04-10")
        )

        val upcoming = BirthdaysHelper.computeUpcoming(contacts, today)
        assertEquals(
            listOf(
                "Anna Today",
                "Zoe Today",
                "Week 1",
                "Week 7",
                "Month 8",
                "Month 30",
                "Later 31"
            ),
            upcoming.map { it.contact.displayName }
        )
        assertEquals(
            listOf(
                BirthdayBucket.TODAY,
                BirthdayBucket.TODAY,
                BirthdayBucket.THIS_WEEK,
                BirthdayBucket.THIS_WEEK,
                BirthdayBucket.THIS_MONTH,
                BirthdayBucket.THIS_MONTH,
                BirthdayBucket.LATER
            ),
            upcoming.map { it.bucket }
        )
    }

    @Test
    fun computeUpcomingCalculatesTurningAgeAndYearRollover() {
        val today = LocalDate.of(2026, 12, 30)
        val rollover = ContactRecord(id = 1L, displayName = "Ivan", birthday = "1990-01-02")
        val noYear = ContactRecord(id = 2L, displayName = "Elena", birthday = "--01-05")
        val futureYear = ContactRecord(id = 3L, displayName = "Future", birthday = "2030-01-03")
        val missing = ContactRecord(id = 4L, displayName = "NoDate", birthday = null)
        val invalid = ContactRecord(id = 5L, displayName = "BadDate", birthday = "bad")

        val upcoming = BirthdaysHelper.computeUpcoming(
            contacts = listOf(rollover, noYear, futureYear, missing, invalid),
            today = today
        )

        assertEquals(listOf("Ivan", "Future", "Elena"), upcoming.map { it.contact.displayName })

        assertEquals(LocalDate.of(2027, 1, 2), upcoming[0].nextDate)
        assertEquals(3, upcoming[0].daysUntil)
        assertEquals(37, upcoming[0].turningAge)
        assertEquals(BirthdayBucket.THIS_WEEK, upcoming[0].bucket)

        assertEquals(LocalDate.of(2027, 1, 3), upcoming[1].nextDate)
        assertEquals(4, upcoming[1].daysUntil)
        assertNull(upcoming[1].turningAge)

        assertEquals(LocalDate.of(2027, 1, 5), upcoming[2].nextDate)
        assertEquals(6, upcoming[2].daysUntil)
        assertNull(upcoming[2].turningAge)
    }

    @Test
    fun computeAllDayUtcBoundsReturnsUtcMidnightAndExact24HourSpan() {
        val manager = allocateBirthdaySyncManager()
        val oneDayMillis = 86_400_000L

        val cases = listOf(
            LocalDate.of(2026, 6, 15) to ("2026-06-15T00:00:00Z" to "2026-06-16T00:00:00Z"),
            LocalDate.of(2024, 2, 29) to ("2024-02-29T00:00:00Z" to "2024-03-01T00:00:00Z"),
            LocalDate.of(2026, 12, 31) to ("2026-12-31T00:00:00Z" to "2027-01-01T00:00:00Z")
        )
        cases.forEach { (date, expectedIso) ->
            val (startMs, endMs) = manager.computeAllDayUtcBounds(date)
            assertEquals(Instant.parse(expectedIso.first).toEpochMilli(), startMs)
            assertEquals(Instant.parse(expectedIso.second).toEpochMilli(), endMs)
            assertEquals(oneDayMillis, endMs - startMs)
        }
    }

    @Test
    fun computeAllDayUtcBoundsIgnoresJvmDefaultTimezoneAndDst() {
        val manager = allocateBirthdaySyncManager()
        val oneDayMillis = 86_400_000L
        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val (springStart, springEnd) = manager.computeAllDayUtcBounds(LocalDate.of(2026, 3, 8))
            assertEquals(Instant.parse("2026-03-08T00:00:00Z").toEpochMilli(), springStart)
            assertEquals(Instant.parse("2026-03-09T00:00:00Z").toEpochMilli(), springEnd)
            assertEquals(oneDayMillis, springEnd - springStart)

            val (fallStart, fallEnd) = manager.computeAllDayUtcBounds(LocalDate.of(2026, 11, 1))
            assertEquals(Instant.parse("2026-11-01T00:00:00Z").toEpochMilli(), fallStart)
            assertEquals(Instant.parse("2026-11-02T00:00:00Z").toEpochMilli(), fallEnd)
            assertEquals(oneDayMillis, fallEnd - fallStart)

            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Moscow"))
            val (mskStart, mskEnd) = manager.computeAllDayUtcBounds(LocalDate.of(2026, 5, 15))
            assertEquals(Instant.parse("2026-05-15T00:00:00Z").toEpochMilli(), mskStart)
            assertEquals(Instant.parse("2026-05-16T00:00:00Z").toEpochMilli(), mskEnd)
            assertEquals(oneDayMillis, mskEnd - mskStart)
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    private fun allocateBirthdaySyncManager(): BirthdayCalendarSyncManager {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val theUnsafeField = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = theUnsafeField.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateInstance.invoke(unsafe, BirthdayCalendarSyncManager::class.java)
            as BirthdayCalendarSyncManager
    }
}
