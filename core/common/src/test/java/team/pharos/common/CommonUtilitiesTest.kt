package team.pharos.common

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class CommonUtilitiesTest {

    // -------------------------------------------------------------------------
    // SupportLinks
    // -------------------------------------------------------------------------

    @Test
    fun supportLinksExposeCanonicalUrls() {
        assertEquals("https://app.lava.top/pharosteam", SupportLinks.DONATION_URL)
        assertEquals("https://github.com/team-ph4r0s/PharosSuite", SupportLinks.REPO_URL)
        assertEquals("https://github.com/team-ph4r0s", SupportLinks.ORG_URL)
        assertEquals(
            "https://github.com/team-ph4r0s/PharosSuite/blob/main/PRIVACY_POLICY.md",
            SupportLinks.PRIVACY_URL
        )
        assertTrue(SupportLinks.REPO_URL.startsWith(SupportLinks.ORG_URL))
        assertTrue(SupportLinks.PRIVACY_URL.startsWith(SupportLinks.REPO_URL))
    }

    @Test
    fun supportLinksExposeAllFiveDistinctPharosHandles() {
        val expected = listOf(
            "@team-ph4r0s",
            "@Johnny-Wickky",
            "@ph4r0s-team",
            "@bezpaniki-arch",
            "@ghostoftheeleven"
        )
        assertEquals(expected, SupportLinks.TEAM_HANDLES)
        assertEquals(5, SupportLinks.TEAM_HANDLES.size)
        assertEquals(5, SupportLinks.TEAM_HANDLES.toSet().size)
        assertEquals(listOf("@team-ph4r0s", "@ph4r0s-team"), SupportLinks.ORG_HANDLES)
        assertEquals(
            listOf("@Johnny-Wickky", "@bezpaniki-arch", "@ghostoftheeleven"),
            SupportLinks.DEVELOPER_HANDLES
        )
        assertTrue(SupportLinks.TEAM_HANDLES.all { it.startsWith("@") && it.length > 1 })
    }

    @Test
    fun supportLinksAllUrlsUseHttpsSchemeWithoutWhitespace() {
        val urls = listOf(
            SupportLinks.DONATION_URL,
            SupportLinks.REPO_URL,
            SupportLinks.ORG_URL,
            SupportLinks.PRIVACY_URL
        )
        assertTrue(urls.all { it.startsWith("https://") && !it.any(Char::isWhitespace) })
    }

    // -------------------------------------------------------------------------
    // ContactHealthAnalyzer
    // -------------------------------------------------------------------------

    @Test
    fun healthAnalyzerReturnsPerfectScoreForCompleteContact() {
        val contact = ContactRecord(
            id = 1L,
            displayName = "Alice Smith",
            phones = listOf("+79991234567", "8 (495) 123-45-67"),
            emails = listOf("alice@example.com"),
            birthday = "1990-05-15",
            note = "Colleague"
        )
        val health = ContactHealthAnalyzer.analyze(contact)
        assertEquals(100, health.score)
        assertTrue(health.issues.isEmpty())
    }

    @Test
    fun healthAnalyzerAcceptsTagsWithoutNoteAsComplete() {
        val contact = ContactRecord(
            id = 2L,
            displayName = "Bob Johnson",
            phones = listOf("+14155550199"),
            birthday = "--05-15",
            note = "",
            tags = setOf("family")
        )
        val health = ContactHealthAnalyzer.analyze(contact)
        assertEquals(100, health.score)
        assertTrue(health.issues.isEmpty())
    }

    @Test
    fun healthAnalyzerDoesNotPenalizeEmptyPhoneList() {
        val contact = ContactRecord(
            id = 3L,
            displayName = "Clara Oswald",
            phones = emptyList(),
            birthday = "1986-11-23",
            note = "Friend"
        )
        val health = ContactHealthAnalyzer.analyze(contact)
        assertEquals(100, health.score)
        assertTrue(health.issues.isEmpty())
    }

    @Test
    fun healthAnalyzerFlagsDisplayNameCleanupCases() {
        val namesNeedingCleanup = listOf(
            "",
            "   ",
            " Alice Smith",
            "Alice Smith ",
            "alice smith",
            "ALICE SMITH",
            "911" // No letter casing: trimmed == lowercase == uppercase
        )
        for (name in namesNeedingCleanup) {
            val health = ContactHealthAnalyzer.analyze(
                ContactRecord(
                    id = 4L,
                    displayName = name,
                    phones = listOf("+79991234567"),
                    birthday = "1990-01-01",
                    note = "ok"
                )
            )
            assertEquals("Expected score 80 for '$name'", 80, health.score)
            assertEquals(listOf("Display name needs cleanup"), health.issues)
        }
    }

    @Test
    fun healthAnalyzerFlagsUnnormalizedPhoneNumbersInEffectivePhones() {
        val badPhoneLists = listOf(
            listOf("12345"),
            listOf("+79991234567", "*100#"),
            listOf("not-a-phone")
        )
        for (phones in badPhoneLists) {
            val health = ContactHealthAnalyzer.analyze(
                ContactRecord(
                    id = 5L,
                    displayName = "Alice Smith",
                    phones = phones,
                    birthday = "1990-01-01",
                    note = "ok"
                )
            )
            assertEquals("Expected score 80 for $phones", 80, health.score)
            assertEquals(listOf("Phone number is not normalized"), health.issues)
        }

        // Structured phoneEntries alone are also inspected via effectivePhones().
        val entriesOnlyHealth = ContactHealthAnalyzer.analyze(
            ContactRecord(
                id = 6L,
                displayName = "Alice Smith",
                phones = emptyList(),
                phoneEntries = listOf(PhoneEntry("invalid")),
                birthday = "1990-01-01",
                note = "ok"
            )
        )
        assertEquals(80, entriesOnlyHealth.score)
        assertEquals(listOf("Phone number is not normalized"), entriesOnlyHealth.issues)

        // When structured phoneEntries are present, they take precedence over legacy phones.
        val validEntriesOverride = ContactHealthAnalyzer.analyze(
            ContactRecord(
                id = 11L,
                displayName = "Alice Smith",
                phones = listOf("invalid"),
                phoneEntries = listOf(PhoneEntry("+79991234567")),
                birthday = "1990-01-01",
                note = "ok"
            )
        )
        assertEquals(100, validEntriesOverride.score)
        assertTrue(validEntriesOverride.issues.isEmpty())
    }

    @Test
    fun healthAnalyzerUsesRootLocaleForCaseChecks() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val mixed = ContactHealthAnalyzer.analyze(
                ContactRecord(
                    id = 12L,
                    displayName = "Istanbul Guide",
                    phones = listOf("+79991234567"),
                    birthday = "1990-01-01",
                    note = "ok"
                )
            )
            assertEquals(100, mixed.score)
            assertTrue(mixed.issues.isEmpty())

            val allUpper = ContactHealthAnalyzer.analyze(
                ContactRecord(
                    id = 13L,
                    displayName = "ISTANBUL",
                    phones = listOf("+79991234567"),
                    birthday = "1990-01-01",
                    note = "ok"
                )
            )
            assertEquals(80, allUpper.score)
            assertEquals(listOf("Display name needs cleanup"), allUpper.issues)
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun healthAnalyzerFlagsMissingBirthdayAndMissingNoteAndTags() {
        val missingNullBirthday = ContactHealthAnalyzer.analyze(
            ContactRecord(id = 7L, displayName = "Alice Smith", birthday = null, note = "hi")
        )
        assertEquals(80, missingNullBirthday.score)
        assertEquals(listOf("Birthday is missing"), missingNullBirthday.issues)

        val missingBlankBirthday = ContactHealthAnalyzer.analyze(
            ContactRecord(id = 8L, displayName = "Alice Smith", birthday = "   ", note = "hi")
        )
        assertEquals(80, missingBlankBirthday.score)
        assertEquals(listOf("Birthday is missing"), missingBlankBirthday.issues)

        val missingNoteAndTags = ContactHealthAnalyzer.analyze(
            ContactRecord(
                id = 9L,
                displayName = "Alice Smith",
                birthday = "1990-01-01",
                note = "   ",
                tags = emptySet()
            )
        )
        assertEquals(80, missingNoteAndTags.score)
        assertEquals(listOf("Note and tags are missing"), missingNoteAndTags.issues)
    }

    @Test
    fun healthAnalyzerAggregatesAllFourIssuesToScoreTwenty() {
        val contact = ContactRecord(
            id = 10L,
            displayName = "JOHN",
            phones = listOf("abc"),
            birthday = "",
            note = "",
            tags = emptySet()
        )
        val health = ContactHealthAnalyzer.analyze(contact)
        assertEquals(20, health.score)
        assertEquals(
            listOf(
                "Display name needs cleanup",
                "Phone number is not normalized",
                "Birthday is missing",
                "Note and tags are missing"
            ),
            health.issues
        )
    }

    // -------------------------------------------------------------------------
    // DateTimeFormatters
    // -------------------------------------------------------------------------

    @Test
    fun formatRelativeDayReturnsEnglishAndRussianLabels() {
        val today = LocalDate.of(2026, 6, 15)
        val ru = Locale.forLanguageTag("ru")

        assertEquals("Today", DateTimeFormatters.formatRelativeDay(today, today, Locale.US))
        assertEquals("Yesterday", DateTimeFormatters.formatRelativeDay(today.minusDays(1), today, Locale.US))
        assertEquals("Tomorrow", DateTimeFormatters.formatRelativeDay(today.plusDays(1), today, Locale.US))
        assertEquals("5 March", DateTimeFormatters.formatRelativeDay(LocalDate.of(2026, 3, 5), today, Locale.US))
        assertEquals(
            "31 December 2025",
            DateTimeFormatters.formatRelativeDay(LocalDate.of(2025, 12, 31), today, Locale.US)
        )

        assertEquals("Сегодня", DateTimeFormatters.formatRelativeDay(today, today, ru))
        assertEquals("Вчера", DateTimeFormatters.formatRelativeDay(today.minusDays(1), today, ru))
        assertEquals("Завтра", DateTimeFormatters.formatRelativeDay(today.plusDays(1), today, ru))
        val sameYearRu = DateTimeFormatters.formatRelativeDay(LocalDate.of(2026, 3, 5), today, ru)
        assertEquals(DateTimeFormatter.ofPattern("d MMMM", ru).format(LocalDate.of(2026, 3, 5)), sameYearRu)
        assertTrue(sameYearRu.contains("5"))
        assertFalse(sameYearRu.contains("2026"))

        val otherYearRu = DateTimeFormatters.formatRelativeDay(LocalDate.of(2025, 12, 31), today, ru)
        assertEquals(DateTimeFormatter.ofPattern("d MMMM yyyy", ru).format(LocalDate.of(2025, 12, 31)), otherYearRu)
        assertTrue(otherYearRu.contains("31") && otherYearRu.contains("2025"))
    }

    @Test
    fun formatRelativeDayHandlesYearBoundaryForAdjacentDays() {
        val newYearsDay = LocalDate.of(2026, 1, 1)
        assertEquals("Yesterday", DateTimeFormatters.formatRelativeDay(LocalDate.of(2025, 12, 31), newYearsDay, Locale.US))
        assertEquals(
            "30 December 2025",
            DateTimeFormatters.formatRelativeDay(LocalDate.of(2025, 12, 30), newYearsDay, Locale.US)
        )

        val newYearsEve = LocalDate.of(2026, 12, 31)
        assertEquals("Tomorrow", DateTimeFormatters.formatRelativeDay(LocalDate.of(2027, 1, 1), newYearsEve, Locale.US))
    }

    @Test
    fun formatDurationFormatsSubHourHourAndNegativeValues() {
        assertEquals("0:00", DateTimeFormatters.formatDuration(-5_000L))
        assertEquals("0:00", DateTimeFormatters.formatDuration(0L))
        assertEquals("0:00", DateTimeFormatters.formatDuration(999L))
        assertEquals("0:01", DateTimeFormatters.formatDuration(1_000L))
        assertEquals("0:59", DateTimeFormatters.formatDuration(59_999L))
        assertEquals("1:00", DateTimeFormatters.formatDuration(60_000L))
        assertEquals("1:05", DateTimeFormatters.formatDuration(65_000L))
        assertEquals("59:59", DateTimeFormatters.formatDuration(3_599_000L))
        assertEquals("1:00:00", DateTimeFormatters.formatDuration(3_600_000L))
        assertEquals("1:01:01", DateTimeFormatters.formatDuration(3_661_000L))
        assertEquals("25:01:01", DateTimeFormatters.formatDuration(90_061_000L))
    }

    @Test
    fun formatBirthdayFormatsFullAndYearlessDatesIncludingLeapDay() {
        val ru = Locale.forLanguageTag("ru")
        assertEquals("7 May 1990", DateTimeFormatters.formatBirthday("1990-05-07", Locale.US))
        assertEquals("7 May 1990", DateTimeFormatters.formatBirthday("  1990-05-07  ", Locale.US))
        assertEquals("7 May", DateTimeFormatters.formatBirthday("--05-07", Locale.US))
        assertEquals("29 February", DateTimeFormatters.formatBirthday("--02-29", Locale.US))
        assertEquals("29 February 2000", DateTimeFormatters.formatBirthday("2000-02-29", Locale.US))
        assertEquals(
            DateTimeFormatter.ofPattern("d MMMM yyyy", ru).format(LocalDate.of(1990, 5, 7)),
            DateTimeFormatters.formatBirthday("1990-05-07", ru)
        )
    }

    @Test
    fun formatBirthdayRejectsNullBlankAndInvalidDates() {
        val invalid = listOf(
            null,
            "",
            "   ",
            "1990-13-01",
            "1990-02-30",
            "2025-02-29",
            "--02-30",
            "--00-10",
            "--13-01",
            "05-07",
            "1990/05/07",
            "1990-5-7",
            "1990-05-07T00:00:00",
            "invalid"
        )
        for (input in invalid) {
            assertNull("Expected null for '$input'", DateTimeFormatters.formatBirthday(input, Locale.US))
        }
    }

    @Test
    fun daysUntilBirthdayHandlesTodayUpcomingPassedAndYearRollover() {
        assertEquals(0, DateTimeFormatters.daysUntilBirthday("1990-06-15", LocalDate.of(2026, 6, 15)))
        assertEquals(1, DateTimeFormatters.daysUntilBirthday("--06-16", LocalDate.of(2026, 6, 15)))
        assertEquals(364, DateTimeFormatters.daysUntilBirthday("1990-06-14", LocalDate.of(2026, 6, 15)))
        assertEquals(365, DateTimeFormatters.daysUntilBirthday("1990-01-10", LocalDate.of(2024, 1, 11)))
        assertEquals(3, DateTimeFormatters.daysUntilBirthday("--01-02", LocalDate.of(2026, 12, 30)))
        assertNull(DateTimeFormatters.daysUntilBirthday(null, LocalDate.of(2026, 6, 15)))
        assertNull(DateTimeFormatters.daysUntilBirthday("2023-02-29", LocalDate.of(2026, 6, 15)))
    }

    @Test
    fun daysUntilBirthdayHandlesLeapDayInLeapAndNonLeapYears() {
        assertEquals(1, DateTimeFormatters.daysUntilBirthday("2000-02-29", LocalDate.of(2024, 2, 28)))
        assertEquals(0, DateTimeFormatters.daysUntilBirthday("2000-02-29", LocalDate.of(2024, 2, 29)))
        assertEquals(364, DateTimeFormatters.daysUntilBirthday("2000-02-29", LocalDate.of(2024, 3, 1)))
        assertEquals(1, DateTimeFormatters.daysUntilBirthday("--02-29", LocalDate.of(2025, 2, 27)))
        assertEquals(0, DateTimeFormatters.daysUntilBirthday("--02-29", LocalDate.of(2025, 2, 28)))
        assertEquals(364, DateTimeFormatters.daysUntilBirthday("--02-29", LocalDate.of(2025, 3, 1)))
        assertEquals(365, DateTimeFormatters.daysUntilBirthday("--02-29", LocalDate.of(2027, 3, 1)))
    }

    @Test
    fun ageOnNextBirthdayComputesExpectedAgesAndEdgeCases() {
        val today = LocalDate.of(2026, 6, 15)
        assertEquals(36, DateTimeFormatters.ageOnNextBirthday("1990-06-20", today))
        assertEquals(36, DateTimeFormatters.ageOnNextBirthday("1990-06-15", today))
        assertEquals(37, DateTimeFormatters.ageOnNextBirthday("1990-06-14", today))
        assertEquals(0, DateTimeFormatters.ageOnNextBirthday("2026-06-15", today))
        assertNull(DateTimeFormatters.ageOnNextBirthday("2026-06-16", today))
        assertNull(DateTimeFormatters.ageOnNextBirthday("--06-20", today))
        assertNull(DateTimeFormatters.ageOnNextBirthday(null, today))
        assertNull(DateTimeFormatters.ageOnNextBirthday("bad", today))
        assertNull(DateTimeFormatters.ageOnNextBirthday("2025-02-29", today))
    }

    @Test
    fun ageOnNextBirthdayHandlesLeapDayBirthdate() {
        assertEquals(24, DateTimeFormatters.ageOnNextBirthday("2000-02-29", LocalDate.of(2024, 2, 29)))
        assertEquals(25, DateTimeFormatters.ageOnNextBirthday("2000-02-29", LocalDate.of(2025, 2, 28)))
        assertEquals(26, DateTimeFormatters.ageOnNextBirthday("2000-02-29", LocalDate.of(2025, 3, 1)))
        assertEquals(28, DateTimeFormatters.ageOnNextBirthday("2000-02-29", LocalDate.of(2028, 2, 28)))
        assertEquals(28, DateTimeFormatters.ageOnNextBirthday("2000-02-29", LocalDate.of(2028, 2, 29)))
    }

    // -------------------------------------------------------------------------
    // SafFileHelper (pure-JVM helpers; readBoundedBytes requires Android Uri)
    // -------------------------------------------------------------------------

    @Test
    fun sanitizeFileNameRemovesTraversalReservedAndControlCharacters() {
        assertEquals("etcpasswd", SafFileHelper.sanitizeFileName("../../etc/passwd"))
        assertEquals(
            "WindowsSystem32cmd.exe",
            SafFileHelper.sanitizeFileName("..\\..\\Windows\\System32\\cmd.exe")
        )
        assertEquals("abcdefghij.vcf", SafFileHelper.sanitizeFileName("a<b>c:d\"e|f?g*h/i\\j.vcf"))
        assertEquals("ab.vcf", SafFileHelper.sanitizeFileName("a....b.vcf"))
        assertEquals("a.b.vcf", SafFileHelper.sanitizeFileName("a...b.vcf"))
        assertEquals("hidden", SafFileHelper.sanitizeFileName("...hidden"))
        assertEquals("filename.vcf", SafFileHelper.sanitizeFileName("file\u0000name\u0007\u007F.vcf"))
        assertEquals(
            "my contacts list .vcf",
            SafFileHelper.sanitizeFileName("  my\t\ncontacts\r  list  .vcf  ")
        )
    }

    @Test
    fun sanitizeFileNameUsesFallbackWhenCleanedNameIsEmpty() {
        assertEquals("pharos_export", SafFileHelper.sanitizeFileName(""))
        assertEquals("pharos_export", SafFileHelper.sanitizeFileName("   "))
        assertEquals("pharos_export", SafFileHelper.sanitizeFileName("..."))
        assertEquals("pharos_export", SafFileHelper.sanitizeFileName("///\\\\\\:*?"))
        assertEquals("backup.vcf", SafFileHelper.sanitizeFileName("///", "backup.vcf"))
        assertEquals("pharos_export", SafFileHelper.sanitizeFileName("", "   "))
        assertEquals("pharos_export", SafFileHelper.sanitizeFileName("", "../..///"))
    }

    @Test
    fun sanitizeFileNameGuardsWindowsReservedNamesCaseInsensitively() {
        assertEquals("_CON", SafFileHelper.sanitizeFileName("CON"))
        assertEquals("_con.vcf", SafFileHelper.sanitizeFileName("con.vcf"))
        assertEquals("_PRN.txt", SafFileHelper.sanitizeFileName("PRN.txt"))
        assertEquals("_aux", SafFileHelper.sanitizeFileName("aux"))
        assertEquals("_NUL.tar.gz", SafFileHelper.sanitizeFileName("NUL.tar.gz"))
        assertEquals("_com1", SafFileHelper.sanitizeFileName("com1"))
        assertEquals("_COM9.csv", SafFileHelper.sanitizeFileName("COM9.csv"))
        assertEquals("_lpt1", SafFileHelper.sanitizeFileName("lpt1"))
        assertEquals("_LPT9.vcf", SafFileHelper.sanitizeFileName("LPT9.vcf"))
        assertEquals("CON1.txt", SafFileHelper.sanitizeFileName("CON1.txt"))
        assertEquals("COM10.txt", SafFileHelper.sanitizeFileName("COM10.txt"))
        assertEquals("_CON", SafFileHelper.sanitizeFileName("", "CON"))
    }

    @Test
    fun sanitizeFileNameTruncatesToMaxLengthPreservingValidExtension() {
        val vcfResult = SafFileHelper.sanitizeFileName("a".repeat(150) + ".vcf")
        assertEquals(120, vcfResult.length)
        assertEquals("a".repeat(116) + ".vcf", vcfResult)

        val maxExtResult = SafFileHelper.sanitizeFileName("a".repeat(150) + ".1234567890123456")
        assertEquals(120, maxExtResult.length)
        assertEquals("a".repeat(103) + ".1234567890123456", maxExtResult)

        val overExtResult = SafFileHelper.sanitizeFileName("a".repeat(150) + ".12345678901234567")
        assertEquals(120, overExtResult.length)
        assertEquals("a".repeat(120), overExtResult)

        val noExtResult = SafFileHelper.sanitizeFileName("a".repeat(150))
        assertEquals(120, noExtResult.length)
        assertEquals("a".repeat(120), noExtResult)

        val reservedOverflow = SafFileHelper.sanitizeFileName("CON." + "a".repeat(112) + ".vcf")
        assertEquals(120, reservedOverflow.length)
        assertEquals("_CON." + "a".repeat(111) + ".vcf", reservedOverflow)

        val trimSpaceAfterCut = SafFileHelper.sanitizeFileName("a".repeat(115) + " bc.vcf")
        assertEquals(119, trimSpaceAfterCut.length)
        assertEquals("a".repeat(115) + ".vcf", trimSpaceAfterCut)
    }

    @Test
    fun buildTimestampedFileNameFormatsUtcTimestampAndExtension() {
        assertEquals(
            "contacts_19700101_000000.vcf",
            SafFileHelper.buildTimestampedFileName("contacts", "vcf", 0L)
        )
        assertEquals(
            "contacts_19700101_000000.vcf",
            SafFileHelper.buildTimestampedFileName("contacts", ".VCF", 0L)
        )
        assertEquals(
            "contacts_19700101_000000.csv_2-bak",
            SafFileHelper.buildTimestampedFileName("contacts", "  .CSV_2-bak!  ", 0L)
        )
        assertEquals(
            "contacts_19700101_000000",
            SafFileHelper.buildTimestampedFileName("contacts", "", 0L)
        )
        assertEquals(
            "contacts_19700101_000000",
            SafFileHelper.buildTimestampedFileName("contacts", "  ...  ", 0L)
        )
        val leapMillis = LocalDateTime.of(2024, 2, 29, 23, 59, 58)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
        assertEquals(
            "backup_20240229_235958.vcf",
            SafFileHelper.buildTimestampedFileName("backup", "vcf", leapMillis)
        )
    }

    @Test
    fun buildTimestampedFileNameSanitizesPrefixAndCapsLengths() {
        assertEquals(
            "pharos_export_19700101_000000.vcf",
            SafFileHelper.buildTimestampedFileName("///", "vcf", 0L)
        )
        assertEquals(
            "_CON_19700101_000000.vcf",
            SafFileHelper.buildTimestampedFileName("CON", "vcf", 0L)
        )
        val longPrefix = SafFileHelper.buildTimestampedFileName("x".repeat(200), "vcf", 0L)
        assertEquals(120, longPrefix.length)
        assertEquals("x".repeat(100) + "_19700101_000000.vcf", longPrefix)

        val trimmedPrefix = SafFileHelper.buildTimestampedFileName("a".repeat(99) + " bc", "vcf", 0L)
        assertEquals("a".repeat(99) + "_19700101_000000.vcf", trimmedPrefix)

        assertEquals(
            "contacts_19700101_000000." + "a".repeat(16),
            SafFileHelper.buildTimestampedFileName("contacts", "a".repeat(30), 0L)
        )
        assertEquals(
            "contacts_19700101_000000.targz",
            SafFileHelper.buildTimestampedFileName("contacts", "tar.gz", 0L)
        )
    }

    @Test
    fun formatFileSizeFormatsEnglishUnitsAndBounds() {
        assertEquals("0 B", SafFileHelper.formatFileSize(-100L, Locale.US))
        assertEquals("0 B", SafFileHelper.formatFileSize(0L, Locale.US))
        assertEquals("1023 B", SafFileHelper.formatFileSize(1023L, Locale.US))
        assertEquals("1.0 KB", SafFileHelper.formatFileSize(1024L, Locale.US))
        assertEquals("1.5 KB", SafFileHelper.formatFileSize(1536L, Locale.US))
        assertEquals("1.0 MB", SafFileHelper.formatFileSize(1024L * 1024L, Locale.US))
        assertEquals("1.0 GB", SafFileHelper.formatFileSize(1024L * 1024L * 1024L, Locale.US))
        assertEquals("5120.0 GB", SafFileHelper.formatFileSize(5L * 1024L * 1024L * 1024L * 1024L, Locale.US))
    }

    @Test
    fun formatFileSizeFormatsRussianUnits() {
        val ru = Locale.forLanguageTag("ru")
        assertEquals("0 Б", SafFileHelper.formatFileSize(-1L, ru))
        assertEquals("512 Б", SafFileHelper.formatFileSize(512L, ru))
        assertEquals(String.format(ru, "%.1f %s", 1.5, "КБ"), SafFileHelper.formatFileSize(1536L, ru))
        assertEquals(String.format(ru, "%.1f %s", 1.0, "МБ"), SafFileHelper.formatFileSize(1024L * 1024L, ru))
        assertEquals(
            String.format(ru, "%.1f %s", 1.0, "ГБ"),
            SafFileHelper.formatFileSize(1024L * 1024L * 1024L, ru)
        )
    }

    @Test
    fun copyWithLimitCopiesWithinLimitAndExactBoundary() {
        assertEquals(50L * 1024L * 1024L, SafFileHelper.DEFAULT_MAX_BYTES)

        val emptyOut = ByteArrayOutputStream()
        assertEquals(0L, SafFileHelper.copyWithLimit(ByteArrayInputStream(ByteArray(0)), emptyOut, 0L))
        assertEquals(0, emptyOut.size())

        val exactBytes = ByteArray(128) { it.toByte() }
        val exactOut = ByteArrayOutputStream()
        assertEquals(128L, SafFileHelper.copyWithLimit(ByteArrayInputStream(exactBytes), exactOut, 128L))
        assertArrayEquals(exactBytes, exactOut.toByteArray())

        val multiChunk = ByteArray(40_000) { (it % 251).toByte() }
        val multiOut = ByteArrayOutputStream()
        assertEquals(40_000L, SafFileHelper.copyWithLimit(ByteArrayInputStream(multiChunk), multiOut, 40_000L))
        assertArrayEquals(multiChunk, multiOut.toByteArray())
    }

    @Test
    fun copyWithLimitRejectsNegativeLimitAndOversizedStream() {
        assertIllegalArgument {
            SafFileHelper.copyWithLimit(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), -1L)
        }
        assertIllegalArgument {
            SafFileHelper.copyWithLimit(ByteArrayInputStream(byteArrayOf(1)), ByteArrayOutputStream(), 0L)
        }
        assertIllegalArgument {
            SafFileHelper.copyWithLimit(ByteArrayInputStream(ByteArray(101)), ByteArrayOutputStream(), 100L)
        }
        assertIllegalArgument {
            SafFileHelper.copyWithLimit(ByteArrayInputStream(ByteArray(20_000)), ByteArrayOutputStream(), 18_000L)
        }
    }

    @Test
    fun copyWithLimitSkipsZeroByteReadsFromInputStream() {
        val payload = "hello".toByteArray(Charsets.UTF_8)
        var step = 0
        val input = object : InputStream() {
            override fun read(): Int = -1

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                return when (step++) {
                    0 -> 0
                    1 -> {
                        payload.copyInto(b, destinationOffset = off)
                        payload.size
                    }
                    else -> -1
                }
            }
        }
        val output = ByteArrayOutputStream()
        assertEquals(5L, SafFileHelper.copyWithLimit(input, output, 10L))
        assertArrayEquals(payload, output.toByteArray())
    }

    // -------------------------------------------------------------------------
    // ContactModels
    // -------------------------------------------------------------------------

    @Test
    fun contactRecordEffectivePhonesAndEmailsFallBackAndPreferStructuredEntries() {
        val rawOnly = ContactRecord(
            id = 1L,
            displayName = "Alice",
            phones = listOf("+79991234567"),
            emails = listOf("alice@example.com")
        )
        assertEquals(
            listOf(PhoneEntry("+79991234567", ContactFieldType.MOBILE, null, false)),
            rawOnly.effectivePhones()
        )
        assertEquals(
            listOf(EmailEntry("alice@example.com", ContactFieldType.HOME, null, false)),
            rawOnly.effectiveEmails()
        )

        val structuredPhones = listOf(PhoneEntry("+14155550199", ContactFieldType.WORK, "Office", true))
        val structuredEmails = listOf(EmailEntry("work@example.com", ContactFieldType.WORK, "Corp", true))
        val withStructured = rawOnly.copy(phoneEntries = structuredPhones, emailEntries = structuredEmails)
        assertEquals(structuredPhones, withStructured.effectivePhones())
        assertEquals(structuredEmails, withStructured.effectiveEmails())

        val empty = ContactRecord(id = 2L, displayName = "Empty")
        assertTrue(empty.effectivePhones().isEmpty())
        assertTrue(empty.effectiveEmails().isEmpty())
    }

    @Test
    fun contactModelsExposeExpectedDefaultsAndEnumValues() {
        val record = ContactRecord(id = 42L, displayName = "Default User")
        assertTrue(record.phones.isEmpty())
        assertTrue(record.emails.isEmpty())
        assertEquals("", record.note)
        assertEquals("", record.organization)
        assertEquals("", record.title)
        assertNull(record.birthday)
        assertFalse(record.favorite)
        assertTrue(record.tags.isEmpty())
        assertNull(record.rawContactId)
        assertNull(record.lookupKey)
        assertNull(record.accountName)
        assertNull(record.accountType)
        assertNull(record.photoUri)
        assertNull(record.ringtoneUri)
        assertTrue(record.addresses.isEmpty())
        assertTrue(record.websites.isEmpty())
        assertTrue(record.groups.isEmpty())
        assertTrue(record.phoneEntries.isEmpty())
        assertTrue(record.emailEntries.isEmpty())

        val cluster = DuplicateCluster(contacts = listOf(record), key = "k")
        assertEquals(DuplicateReason.EXACT_PHONE, cluster.reason)

        assertEquals(
            listOf(
                ContactFieldType.MOBILE,
                ContactFieldType.HOME,
                ContactFieldType.WORK,
                ContactFieldType.MAIN,
                ContactFieldType.OTHER
            ),
            ContactFieldType.values().toList()
        )
        assertEquals(
            listOf(
                DuplicateReason.EXACT_PHONE,
                DuplicateReason.PHONE_SUFFIX,
                DuplicateReason.EXACT_EMAIL,
                DuplicateReason.SIMILAR_NAME
            ),
            DuplicateReason.values().toList()
        )
    }

    private fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException to be thrown")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
