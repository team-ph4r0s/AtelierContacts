package team.pharos.files

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.files.core.FileEntry
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.ui.RecentDateBucket
import team.pharos.files.ui.filterRecentFiles
import team.pharos.files.ui.groupRecentFilesByBucket

class FilesRecentsAndDrawerTest {

    // -------------------------------------------------------------------------
    // groupRecentFilesByBucket
    // -------------------------------------------------------------------------

    @Test
    fun groupRecentFilesByBucket_emptyInputReturnsEmptyList() {
        val nowMillis = utcMillis(2026, 6, 15, 12, 0, 0)
        val grouped = groupRecentFilesByBucket(
            entries = emptyList(),
            nowMillis = nowMillis,
            zone = ZoneOffset.UTC
        )
        assertTrue("Expected empty group list for empty input", grouped.isEmpty())
    }

    @Test
    fun groupRecentFilesByBucket_respectsExactMidnightAndSevenDayBoundaries() {
        val zone = ZoneOffset.UTC
        // 5 minutes past midnight on 2026-06-15 UTC.
        val nowMillis = utcMillis(2026, 6, 15, 0, 5, 0)

        val todayStart = entry("today_start.txt", utcMillis(2026, 6, 15, 0, 0, 0))
        val todayNow = entry("today_now.txt", nowMillis)
        // 1 millisecond before midnight: only ~5 minutes older than nowMillis,
        // yet strictly YESTERDAY by calendar LocalDate.
        val yesterdayLastMs = entry("yesterday_235959999.txt", utcMillis(2026, 6, 15, 0, 0, 0) - 1L)
        val yesterdayStart = entry("yesterday_start.txt", utcMillis(2026, 6, 14, 0, 0, 0))
        // 1 millisecond before yesterday start -> THIS_WEEK (2 days ago).
        val twoDaysAgoLastMs = entry("two_days_ago.txt", utcMillis(2026, 6, 14, 0, 0, 0) - 1L)
        // 6 days ago (7th calendar day including today) -> THIS_WEEK.
        val sixDaysAgoStart = entry("six_days_ago.txt", utcMillis(2026, 6, 9, 0, 0, 0))
        // 7 days ago -> EARLIER.
        val sevenDaysAgoLastMs = entry("seven_days_ago.txt", utcMillis(2026, 6, 9, 0, 0, 0) - 1L)
        val muchEarlier = entry("last_month.txt", utcMillis(2026, 5, 1, 10, 0, 0))
        val unknownTimestamp = entry("epoch_zero.txt", 0L)

        val scrambled = listOf(
            muchEarlier,
            yesterdayStart,
            sixDaysAgoStart,
            todayStart,
            unknownTimestamp,
            sevenDaysAgoLastMs,
            twoDaysAgoLastMs,
            todayNow,
            yesterdayLastMs
        )

        val grouped = groupRecentFilesByBucket(
            entries = scrambled,
            nowMillis = nowMillis,
            zone = zone
        )

        assertEquals(
            listOf(
                RecentDateBucket.TODAY,
                RecentDateBucket.YESTERDAY,
                RecentDateBucket.THIS_WEEK,
                RecentDateBucket.EARLIER
            ),
            grouped.map { it.bucket }
        )

        assertEquals(
            listOf("today_now.txt", "today_start.txt"),
            grouped[0].entries.map { it.name }
        )
        assertEquals(
            listOf("yesterday_235959999.txt", "yesterday_start.txt"),
            grouped[1].entries.map { it.name }
        )
        assertEquals(
            listOf("two_days_ago.txt", "six_days_ago.txt"),
            grouped[2].entries.map { it.name }
        )
        assertEquals(
            listOf("seven_days_ago.txt", "last_month.txt", "epoch_zero.txt"),
            grouped[3].entries.map { it.name }
        )
    }

    @Test
    fun groupRecentFilesByBucket_honorsExplicitTimeZoneAcrossMidnight() {
        val moscowZone = ZoneId.of("UTC+03:00")
        // 2026-06-14T22:00:00Z is 2026-06-15T01:00:00+03:00 (already June 15 in UTC+3).
        val nowMillis = utcMillis(2026, 6, 14, 22, 0, 0)
        // 2026-06-14T21:05:00Z is 2026-06-15T00:05:00+03:00 -> TODAY in UTC+3.
        val afterLocalMidnight = entry("after_local_midnight.jpg", utcMillis(2026, 6, 14, 21, 5, 0))
        // 2026-06-14T20:55:00Z is 2026-06-14T23:55:00+03:00 -> YESTERDAY in UTC+3,
        // even though both timestamps are June 14 in UTC.
        val beforeLocalMidnight = entry("before_local_midnight.jpg", utcMillis(2026, 6, 14, 20, 55, 0))

        val groupedUtcPlus3 = groupRecentFilesByBucket(
            entries = listOf(beforeLocalMidnight, afterLocalMidnight),
            nowMillis = nowMillis,
            zone = moscowZone
        )
        assertEquals(
            listOf(RecentDateBucket.TODAY, RecentDateBucket.YESTERDAY),
            groupedUtcPlus3.map { it.bucket }
        )
        assertEquals(listOf("after_local_midnight.jpg"), groupedUtcPlus3[0].entries.map { it.name })
        assertEquals(listOf("before_local_midnight.jpg"), groupedUtcPlus3[1].entries.map { it.name })

        // In UTC, both timestamps fall on 2026-06-14 (TODAY).
        val groupedUtc = groupRecentFilesByBucket(
            entries = listOf(beforeLocalMidnight, afterLocalMidnight),
            nowMillis = nowMillis,
            zone = ZoneOffset.UTC
        )
        assertEquals(listOf(RecentDateBucket.TODAY), groupedUtc.map { it.bucket })
        assertEquals(
            listOf("after_local_midnight.jpg", "before_local_midnight.jpg"),
            groupedUtc[0].entries.map { it.name }
        )
    }

    @Test
    fun groupRecentFilesByBucket_sortsDescendingWithinBucketAndOmitsEmptyBuckets() {
        val zone = ZoneOffset.UTC
        val nowMillis = utcMillis(2026, 6, 15, 18, 0, 0)

        val yOld = entry("y_old.pdf", utcMillis(2026, 6, 14, 8, 0, 0))
        val yMid = entry("y_mid.pdf", utcMillis(2026, 6, 14, 14, 30, 0))
        val yNew = entry("y_new.pdf", utcMillis(2026, 6, 14, 22, 45, 0))

        val eOld = entry("e_old.zip", utcMillis(2025, 12, 1, 9, 0, 0))
        val eNew = entry("e_new.zip", utcMillis(2026, 5, 20, 16, 0, 0))

        // Deliberately omit TODAY and THIS_WEEK entries.
        val grouped = groupRecentFilesByBucket(
            entries = listOf(yMid, eOld, yOld, eNew, yNew),
            nowMillis = nowMillis,
            zone = zone
        )

        assertEquals(
            "Empty TODAY and THIS_WEEK buckets must be omitted",
            listOf(RecentDateBucket.YESTERDAY, RecentDateBucket.EARLIER),
            grouped.map { it.bucket }
        )
        assertEquals(
            listOf("y_new.pdf", "y_mid.pdf", "y_old.pdf"),
            grouped[0].entries.map { it.name }
        )
        assertEquals(
            listOf("e_new.zip", "e_old.zip"),
            grouped[1].entries.map { it.name }
        )
    }

    // -------------------------------------------------------------------------
    // filterRecentFiles across ALL, IMAGES, VIDEOS, AUDIO, DOCUMENTS, ARCHIVES, APK
    // -------------------------------------------------------------------------

    @Test
    fun filterRecentFiles_filtersAccuratelyAcrossAllCategories() {
        val imgJpg = entry("vacation.jpg", 100L, "image/jpeg")
        val imgWebp = entry("diagram.webp", 99L, "image/webp")
        val imgByMime = entry("camera_blob", 98L, "image/heic")
        val vidMp4 = entry("clip.mp4", 97L, "video/mp4")
        val vidMkv = entry("movie.MKV", 96L, "video/x-matroska")
        val audMp3 = entry("track.mp3", 95L, "audio/mpeg")
        val audFlac = entry("voice.flac", 94L, "audio/flac")
        val docPdf = entry("report.pdf", 93L, "application/pdf")
        val docDocx = entry("notes.docx", 92L, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        val docTxt = entry("readme.txt", 91L, "text/plain")
        val arcZip = entry("bundle.zip", 90L, "application/zip")
        val arcVault = entry("secrets.phvault", 89L, "application/x-pharos-vault")
        val apkMain = entry("release.apk", 88L, "application/vnd.android.package-archive")
        val apkSplit = entry("bundle.xapk", 87L, "application/octet-stream")
        val unknownBin = entry("firmware.bin", 86L, "application/octet-stream")
        val fakeImageDir = FileEntry(
            path = "/storage/emulated/0/Download/dir.jpg",
            name = "dir.jpg",
            isDirectory = true,
            sizeBytes = 0L,
            lastModifiedMillis = 85L,
            mimeType = "inode/directory"
        )

        val allEntries = listOf(
            imgJpg, imgWebp, imgByMime,
            vidMp4, vidMkv,
            audMp3, audFlac,
            docPdf, docDocx, docTxt,
            arcZip, arcVault,
            apkMain, apkSplit,
            unknownBin,
            fakeImageDir
        )

        assertEquals(
            allEntries.map { it.name },
            filterRecentFiles(allEntries, RecentMediaFilter.ALL).map { it.name }
        )
        assertEquals(
            listOf("vacation.jpg", "diagram.webp", "camera_blob"),
            filterRecentFiles(allEntries, RecentMediaFilter.IMAGES).map { it.name }
        )
        assertEquals(
            listOf("clip.mp4", "movie.MKV"),
            filterRecentFiles(allEntries, RecentMediaFilter.VIDEOS).map { it.name }
        )
        assertEquals(
            listOf("track.mp3", "voice.flac"),
            filterRecentFiles(allEntries, RecentMediaFilter.AUDIO).map { it.name }
        )
        assertEquals(
            listOf("report.pdf", "notes.docx", "readme.txt"),
            filterRecentFiles(allEntries, RecentMediaFilter.DOCUMENTS).map { it.name }
        )
        assertEquals(
            listOf("bundle.zip", "secrets.phvault"),
            filterRecentFiles(allEntries, RecentMediaFilter.ARCHIVES).map { it.name }
        )
        assertEquals(
            listOf("release.apk", "bundle.xapk"),
            filterRecentFiles(allEntries, RecentMediaFilter.APK).map { it.name }
        )

        // Empty input returns empty for every filter value.
        for (filter in RecentMediaFilter.entries) {
            assertTrue(
                "Expected empty output for filter $filter on empty input",
                filterRecentFiles(emptyList(), filter).isEmpty()
            )
        }
    }

    // -------------------------------------------------------------------------
    // Static UI & Localization Guards
    // -------------------------------------------------------------------------

    @Test
    fun staticUiGuard_navUsesNetworkStringNotOldRussianLabel() {
        val navFile = resolveExistingFile(
            "src/main/java/team/pharos/files/ui/PharosFilesNav.kt",
            "app-files/src/main/java/team/pharos/files/ui/PharosFilesNav.kt"
        )
        val navText = navFile.readText(Charsets.UTF_8)

        assertTrue(
            "PharosFilesNav.kt must reference files_nav_network for the Network tab",
            navText.contains("files_nav_network")
        )
        assertFalse(
            "PharosFilesNav.kt must NOT contain legacy label \"Удалённые\"",
            navText.contains("Удалённые")
        )
        assertFalse(
            "PharosFilesNav.kt must NOT contain legacy label \"Удаленные\"",
            navText.contains("Удаленные")
        )
    }

    @Test
    fun staticUiGuard_russianStringsDefineNetworkAndTrash() {
        val ruStringsFile = resolveExistingFile(
            "src/main/res/values-ru/strings.xml",
            "app-files/src/main/res/values-ru/strings.xml"
        )
        val ruStrings = extractStringMap(ruStringsFile)

        assertEquals(
            "values-ru/strings.xml must define files_nav_network as \"Сеть\"",
            "Сеть",
            ruStrings["files_nav_network"]
        )
        assertEquals(
            "values-ru/strings.xml must define files_trash_title as \"Корзина\"",
            "Корзина",
            ruStrings["files_trash_title"]
        )
        assertTrue(
            "values-ru/strings.xml must define \"Сеть\"",
            ruStrings.values.contains("Сеть")
        )
        assertTrue(
            "values-ru/strings.xml must define \"Корзина\"",
            ruStrings.values.contains("Корзина")
        )
    }

    @Test
    fun staticUiGuard_primaryUiFilesContainNoCryptoOrWorkspaceJargon() {
        val targetFiles = listOf(
            resolveExistingFile(
                "src/main/java/team/pharos/files/ui/FilesRecentsHub.kt",
                "app-files/src/main/java/team/pharos/files/ui/FilesRecentsHub.kt"
            ),
            resolveExistingFile(
                "src/main/java/team/pharos/files/ui/FilesStorageDrawer.kt",
                "app-files/src/main/java/team/pharos/files/ui/FilesStorageDrawer.kt"
            ),
            resolveExistingFile(
                "src/main/java/team/pharos/files/ui/FilesSettingsScreen.kt",
                "app-files/src/main/java/team/pharos/files/ui/FilesSettingsScreen.kt"
            )
        )

        val forbiddenPatterns = listOf(
            "AEAD" to Regex("""\bAEAD\b""", RegexOption.IGNORE_CASE),
            "EtM" to Regex("""\bEtM\b""", RegexOption.IGNORE_CASE),
            "HKDF-SHA256" to Regex("""HKDF-SHA256""", RegexOption.IGNORE_CASE),
            "PHAR02" to Regex("""PHAR02""", RegexOption.IGNORE_CASE),
            "рабочей области" to Regex("""рабочей области""", RegexOption.IGNORE_CASE)
        )

        val offenders = mutableListOf<String>()
        for (file in targetFiles) {
            val content = file.readText(Charsets.UTF_8)
            for ((label, pattern) in forbiddenPatterns) {
                if (pattern.containsMatchIn(content)) {
                    offenders.add("${file.name} contains forbidden primary UI jargon '$label'")
                }
            }
        }

        assertTrue(
            "Primary UI files must not leak developer/crypto jargon: $offenders",
            offenders.isEmpty()
        )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun entry(
        name: String,
        lastModifiedMillis: Long,
        mimeType: String = "application/octet-stream"
    ): FileEntry = FileEntry(
        path = "/storage/emulated/0/Download/$name",
        name = name,
        isDirectory = false,
        sizeBytes = 1024L,
        lastModifiedMillis = lastModifiedMillis,
        mimeType = mimeType
    )

    private fun utcMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int
    ): Long = LocalDateTime.of(LocalDate.of(year, month, day), java.time.LocalTime.of(hour, minute, second))
        .toInstant(ZoneOffset.UTC)
        .toEpochMilli()

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun extractStringMap(xmlFile: File): Map<String, String> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("string")
        val result = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) {
                result[name] = element.textContent.orEmpty()
            }
        }
        return result
    }

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(file)
    }
}
