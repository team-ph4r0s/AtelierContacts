package team.pharos.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseParser
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.ReleaseListOutcome
import team.pharos.sync.update.ReleaseParseResult
import team.pharos.sync.update.SemVerComparator
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdateFailureReason
import team.pharos.sync.update.UpdateHttpRequest
import team.pharos.sync.update.UpdateHttpResponse
import team.pharos.sync.update.shouldRunScheduledCheck
import java.io.IOException
import java.nio.charset.StandardCharsets

class UpdateCheckerTest {

    // ---- SemVer ----

    @Test
    fun semVerParsesLeadingPrefixAndIgnoresBuildMetadata() {
        val v1 = SemVerComparator.parseSemVer("v2.0.0")
        val v2 = SemVerComparator.parseSemVer("V2.0.1+build.42")
        val v3 = SemVerComparator.parseSemVer("2.0.0-rc.1+sha.abcdef")

        assertNotNull(v1)
        assertEquals(2, v1?.major)
        assertEquals(0, v1?.minor)
        assertEquals(0, v1?.patch)
        assertTrue(v1?.prerelease.orEmpty().isEmpty())

        assertNotNull(v2)
        assertEquals(1, v2?.patch)

        assertNotNull(v3)
        assertEquals(listOf("rc", "1"), v3?.prerelease)

        assertEquals(0, SemVerComparator.compareVersions("v2.0.0", "2.0.0+exp.1"))
        assertTrue(SemVerComparator.isNewerVersion("2.0.1", "v2.0.0"))
        assertTrue(SemVerComparator.isNewerVersion("2.10.0", "2.2.0"))
        assertFalse(SemVerComparator.isNewerVersion("2.0.0", "2.0.0"))
        assertFalse(SemVerComparator.isNewerVersion("1.9.9", "2.0.0"))
    }

    @Test
    fun semVerRanksPrereleaseLowerThanStableAndHandlesNumericOrder() {
        assertTrue(SemVerComparator.compareVersions("2.0.0-alpha.1", "2.0.0") < 0)
        assertTrue(SemVerComparator.compareVersions("2.0.0-alpha.1", "2.0.0-beta.1") < 0)
        assertTrue(SemVerComparator.compareVersions("2.0.0-rc.2", "2.0.0-rc.10") < 0)
        assertTrue(SemVerComparator.compareVersions("2.0.0-1", "2.0.0-alpha") < 0)
        assertTrue(SemVerComparator.compareVersions("2.0.0-alpha", "2.0.0-alpha.1") < 0)
        assertTrue(
            SemVerComparator.compareVersions(
                "2.0.0-999999999999999999999999",
                "2.0.0-1000000000000000000000000"
            ) < 0
        )
        assertFalse(SemVerComparator.isNewerVersion("2.0.0-rc.1", "2.0.0"))
        assertTrue(SemVerComparator.isNewerVersion("2.0.0", "2.0.0-rc.1"))
    }

    @Test
    fun semVerRejectsInvalidVersionsSafely() {
        assertNull(SemVerComparator.parseSemVer(""))
        assertNull(SemVerComparator.parseSemVer("vv2.0.0"))
        assertNull(SemVerComparator.parseSemVer("2.0"))
        assertNull(SemVerComparator.parseSemVer("2.0.0-"))
        assertNull(SemVerComparator.parseSemVer("nightly"))
        assertNull(SemVerComparator.parseSemVer("2.0.-1"))
        assertFalse(SemVerComparator.isNewerVersion("nightly", "2.0.0"))
        assertFalse(SemVerComparator.isNewerVersion("2.0.1", "invalid"))
    }

    // ---- GitHubReleaseParser ----

    @Test
    fun parserDecodesValidReleaseJson() {
        val json = """
            {
              "tag_name": "v2.4.0",
              "name": "Pharos Contacts 2.4.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
              "published_at": "2026-12-20T10:30:00Z",
              "draft": false,
              "prerelease": false,
              "body": "## What's new\n- Improved import speed\n- Fixed vCard \u003c3.0\u003e escaping"
            }
        """.trimIndent()

        val result = GitHubReleaseParser.parse(json, "PharosContacts")
        assertTrue(result is ReleaseParseResult.Success)
        val release = (result as ReleaseParseResult.Success).release
        assertEquals("v2.4.0", release.tagName)
        assertEquals("2.4.0", release.versionName)
        assertEquals("Pharos Contacts 2.4.0", release.title)
        assertEquals(
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            release.htmlUrl
        )
        assertEquals("2026-12-20T10:30:00Z", release.publishedAtIso)
        assertTrue(release.sanitizedChangelog.contains("## What's new"))
        assertTrue(release.sanitizedChangelog.contains("- Improved import speed"))
        assertFalse(release.sanitizedChangelog.contains("<3.0>"))
    }

    @Test
    fun parserSkipsDraftAndPrerelease() {
        val draftJson = """
            {
              "tag_name": "v2.5.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.5.0",
              "draft": true,
              "prerelease": false,
              "body": "Draft notes"
            }
        """.trimIndent()
        val preJson = """
            {
              "tag_name": "v2.5.0-beta.1",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.5.0-beta.1",
              "draft": false,
              "prerelease": true,
              "body": "Beta notes"
            }
        """.trimIndent()

        assertEquals(
            ReleaseParseResult.NoEligibleRelease,
            GitHubReleaseParser.parse(draftJson, "PharosContacts")
        )
        assertEquals(
            ReleaseParseResult.NoEligibleRelease,
            GitHubReleaseParser.parse(preJson, "PharosContacts")
        )
    }

    @Test
    fun parserRejectsOversizedAndMalformedPayloads() {
        val oversized = ByteArray(GitHubReleaseParser.MAX_RELEASE_JSON_BYTES + 1) { ' '.code.toByte() }
        assertTrue(
            GitHubReleaseParser.parse(oversized, "PharosContacts") is ReleaseParseResult.InvalidResponse
        )
        assertTrue(
            GitHubReleaseParser.parse("{not-json", "PharosContacts") is ReleaseParseResult.InvalidResponse
        )
        assertTrue(
            GitHubReleaseParser.parse("[]", "PharosContacts") is ReleaseParseResult.InvalidResponse
        )
        assertTrue(
            GitHubReleaseParser.parse("{} trailing", "PharosContacts") is ReleaseParseResult.InvalidResponse
        )
    }

    @Test
    fun parserBlocksMaliciousHtmlUrls() {
        val maliciousUrls = listOf(
            "https://evil.example/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "http://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://user:pass@github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://github.com@evil.example/releases/tag/v2.4.0",
            "https://github.com/other-org/PharosContacts/releases/tag/v2.4.0",
            "https://github.com/team-ph4r0s/PharosOther/releases/tag/v2.4.0",
            "https://github.com/team-ph4r0s/PharosContacts/releases/../settings",
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0\nEvil"
        )

        for (badUrl in maliciousUrls) {
            val json = """
                {
                  "tag_name": "v2.4.0",
                  "html_url": "${badUrl.replace("\n", "\\n")}",
                  "draft": false,
                  "prerelease": false
                }
            """.trimIndent()
            assertTrue(
                "Expected BlockedUrl for $badUrl",
                GitHubReleaseParser.parse(json, "PharosContacts") is ReleaseParseResult.BlockedUrl
            )
        }
    }

    @Test
    fun sanitizeChangelogStripsHtmlScriptsBeaconsAndUnwrapsLinks() {
        val dirty = """
            <!-- hidden comment -->
            <script>alert('xss')</script>
            <style>body { display: none; }</style>
            ## Highlights
            ![tracking](https://tracker.evil.example/pixel.png)
            [![badge](https://tracker.evil.example/badge.svg)](https://evil.example)
            ![ref-beacon][beacon]
            - See [Release notes](https://github.com/team-ph4r0s/PharosContacts/releases) for details
            - Safe item with <b>bold</b> text and <img src="https://evil.example/x.png">
            [beacon]: https://tracker.evil.example/ref.png
            <img src="unclosed
        """.trimIndent()

        val sanitized = GitHubReleaseParser.sanitizeChangelog(dirty)
        assertFalse(sanitized.contains("hidden comment"))
        assertFalse(sanitized.contains("script"))
        assertFalse(sanitized.contains("alert"))
        assertFalse(sanitized.contains("style"))
        assertFalse(sanitized.contains("tracker.evil.example"))
        assertFalse(sanitized.contains("pixel.png"))
        assertFalse(sanitized.contains("badge.svg"))
        assertFalse(sanitized.contains("<b>"))
        assertFalse(sanitized.contains("<img"))
        assertFalse(sanitized.contains("https://github.com/team-ph4r0s/PharosContacts/releases"))
        assertTrue(sanitized.contains("## Highlights"))
        assertTrue(sanitized.contains("- See Release notes for details"))
        assertTrue(sanitized.contains("- Safe item with bold text and"))
    }

    @Test
    fun sanitizeChangelogCapsLengthAt8000Chars() {
        val huge = "- bullet line\n".repeat(1_000)
        val sanitized = GitHubReleaseParser.sanitizeChangelog(huge)
        assertEquals(GitHubReleaseParser.MAX_CHANGELOG_CHARS, sanitized.length)
    }

    // ---- Scheduling ----

    @Test
    fun intervalEnumDefaultsToSevenDays() {
        assertEquals(UpdateCheckInterval.DISABLED, UpdateCheckInterval.fromDays(0))
        assertEquals(UpdateCheckInterval.EVERY_7_DAYS, UpdateCheckInterval.fromDays(7))
        assertEquals(UpdateCheckInterval.EVERY_14_DAYS, UpdateCheckInterval.fromDays(14))
        assertEquals(UpdateCheckInterval.EVERY_21_DAYS, UpdateCheckInterval.fromDays(21))
        assertEquals(UpdateCheckInterval.EVERY_30_DAYS, UpdateCheckInterval.fromDays(30))
        assertEquals(UpdateCheckInterval.EVERY_7_DAYS, UpdateCheckInterval.fromDays(999))
        assertEquals(UpdateCheckInterval.EVERY_7_DAYS, UpdateCheckInterval.fromDays(-3))
    }

    @Test
    fun shouldRunScheduledCheckRespectsIntervalsAndClockRollback() {
        val dayMs = 86_400_000L
        val base = 1_700_000_000_000L

        assertFalse(shouldRunScheduledCheck(intervalDays = 0, lastCheckEpochMs = 0L, nowEpochMs = base))
        assertFalse(shouldRunScheduledCheck(intervalDays = -7, lastCheckEpochMs = 0L, nowEpochMs = base))
        assertTrue(shouldRunScheduledCheck(intervalDays = 7, lastCheckEpochMs = 0L, nowEpochMs = base))

        for (days in listOf(7, 14, 21, 30)) {
            assertFalse(
                "Expected false 1ms before $days days",
                shouldRunScheduledCheck(days, base, base + days * dayMs - 1L)
            )
            assertTrue(
                "Expected true at exactly $days days",
                shouldRunScheduledCheck(days, base, base + days * dayMs)
            )
        }

        // Clock regression must never trigger an unscheduled check.
        assertFalse(shouldRunScheduledCheck(intervalDays = 7, lastCheckEpochMs = base, nowEpochMs = base - dayMs))
        // Overflow guard.
        assertFalse(
            shouldRunScheduledCheck(
                intervalDays = Int.MAX_VALUE,
                lastCheckEpochMs = base,
                nowEpochMs = base + 365 * dayMs
            )
        )
    }

    // ---- Checker ----

    @Test
    fun offlineEditionMakesZeroTransportCallsAndZeroAuditEntries() {
        var calls = 0
        val audit = NetworkAuditLogger()
        val checker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "1.0.0",
            isOfflineEdition = true,
            auditLogger = audit,
            transport = {
                calls++
                UpdateHttpResponse(200, ByteArray(0))
            }
        )

        val outcome = checker.checkForUpdate()
        assertEquals(UpdateCheckOutcome.DisabledInOfflineEdition, outcome)
        assertEquals(0, calls)
        assertEquals(0, audit.size())
    }

    @Test
    fun checkerSendsOnlyStaticZeroPiiHeadersAndAuditsRequest() {
        var captured: UpdateHttpRequest? = null
        val audit = NetworkAuditLogger()
        val body = """
            {
              "tag_name": "v2.1.0",
              "name": "v2.1.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0",
              "published_at": "2026-12-25T12:00:00Z",
              "draft": false,
              "prerelease": false,
              "body": "- Stability fixes"
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val checker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            auditLogger = audit,
            transport = { req ->
                captured = req
                UpdateHttpResponse(200, body)
            },
            clockMillis = { 10_000L }
        )

        val outcome = checker.checkForUpdate()
        assertTrue(outcome is UpdateCheckOutcome.UpdateAvailable)
        assertEquals("v2.1.0", (outcome as UpdateCheckOutcome.UpdateAvailable).release.tagName)

        val req = checkNotNull(captured)
        assertEquals("GET", req.method)
        assertEquals("https://api.github.com/repos/team-ph4r0s/PharosContacts/releases/latest", req.url)
        assertFalse(req.followRedirects)
        assertEquals(10_000, req.connectTimeoutMs)
        assertEquals(15_000, req.readTimeoutMs)
        assertEquals(
            mapOf(
                "User-Agent" to "PharosUpdater/1.0",
                "Accept" to "application/vnd.github+json",
                "Cache-Control" to "no-store"
            ),
            req.headers
        )

        val entry = audit.entries().single()
        assertEquals("UPDATE_CHECK", entry.providerType)
        assertEquals("api.github.com", entry.host)
        assertEquals("/repos/team-ph4r0s/PharosContacts/releases/latest", entry.sanitizedPath)
        assertEquals("GET", entry.method)
        assertEquals(200, entry.statusCode)
        assertEquals(0L, entry.requestBytes)
        assertEquals(body.size.toLong(), entry.responseBytes)
        assertFalse(entry.blocked)
    }

    @Test
    fun checkerReturnsUpToDateAndMapsHttpAndNetworkErrors() {
        val sameVersionBody = """
            {
              "tag_name": "v2.0.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.0.0",
              "draft": false,
              "prerelease": false
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val upToDateChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            transport = { UpdateHttpResponse(200, sameVersionBody) }
        )
        assertEquals(
            UpdateCheckOutcome.UpToDate("2.0.0", "v2.0.0"),
            upToDateChecker.checkForUpdate()
        )

        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.NO_RELEASE),
            checkerWithStatus(404).checkForUpdate()
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.RATE_LIMITED),
            checkerWithStatus(403).checkForUpdate()
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.RATE_LIMITED),
            checkerWithStatus(429).checkForUpdate()
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
            checkerWithStatus(302).checkForUpdate()
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.NETWORK_ERROR),
            checkerWithStatus(503).checkForUpdate()
        )

        val ioErrorChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            transport = { throw IOException("offline") }
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.NETWORK_ERROR),
            ioErrorChecker.checkForUpdate()
        )

        val oversizedChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            transport = { UpdateHttpResponse(200, ByteArray(GitHubReleaseParser.MAX_RELEASE_JSON_BYTES + 1)) }
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE),
            oversizedChecker.checkForUpdate()
        )
    }

    @Test
    fun checkerBlocksInvalidRepoNameBeforeTouchingTransport() {
        var calls = 0
        val audit = NetworkAuditLogger()
        val checker = GitHubReleaseUpdateChecker(
            repoName = "../EvilRepo",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            auditLogger = audit,
            transport = {
                calls++
                UpdateHttpResponse(200, ByteArray(0))
            }
        )

        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
            checker.checkForUpdate()
        )
        assertEquals(0, calls)
        assertTrue(audit.entries().single().blocked)
    }

    // ---- Assets & Release Lists ----

    @Test
    fun parserDecodesValidReleaseAssetsAndKeepsMissingAssetsEmpty() {
        val jsonWithAssets = """
            {
              "tag_name": "v2.1.0",
              "name": "Pharos Contacts 2.1.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0",
              "published_at": "2026-12-26T10:00:00Z",
              "draft": false,
              "prerelease": false,
              "assets": [
                {
                  "name": "app-contacts-offline-release.apk",
                  "size": 12345678,
                  "content_type": "application/vnd.android.package-archive",
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-offline-release.apk"
                },
                {
                  "name": "app-contacts-standard-release.apk",
                  "size": 12999999,
                  "content_type": "application/vnd.android.package-archive",
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-standard-release.apk"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 256,
                  "content_type": "text/plain",
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt"
                },
                {
                  "name": "notes.zip",
                  "size": 100,
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/notes.zip"
                }
              ]
            }
        """.trimIndent()

        val result = GitHubReleaseParser.parse(jsonWithAssets, "PharosContacts")
        assertTrue(result is ReleaseParseResult.Success)
        val release = (result as ReleaseParseResult.Success).release
        assertEquals(
            listOf(
                GitHubReleaseAsset(
                    name = "app-contacts-offline-release.apk",
                    sizeBytes = 12345678L,
                    downloadUrl = "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-offline-release.apk",
                    contentType = "application/vnd.android.package-archive"
                ),
                GitHubReleaseAsset(
                    name = "app-contacts-standard-release.apk",
                    sizeBytes = 12999999L,
                    downloadUrl = "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-standard-release.apk",
                    contentType = "application/vnd.android.package-archive"
                ),
                GitHubReleaseAsset(
                    name = "SHA256SUMS.txt",
                    sizeBytes = 256L,
                    downloadUrl = "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt",
                    contentType = "text/plain"
                )
            ),
            release.assets
        )

        val jsonWithoutAssets = """
            {
              "tag_name": "v2.1.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0"
            }
        """.trimIndent()
        val noAssetsResult = GitHubReleaseParser.parse(jsonWithoutAssets, "PharosContacts")
        assertTrue(noAssetsResult is ReleaseParseResult.Success)
        assertTrue((noAssetsResult as ReleaseParseResult.Success).release.assets.isEmpty())
    }

    @Test
    fun parserRejectsSpoofedAndOversizedAssetEntriesSilently() {
        val oversized = GitHubReleaseParser.MAX_ASSET_BYTES + 1L
        val badEntries = listOf(
            "https://evil.example/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt",
            "http://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt",
            "https://user:pass@github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt",
            "https://github.com:443/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt",
            "https://github.com/other-org/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt",
            "https://github.com/team-ph4r0s/PharosDialer/releases/download/v2.1.0/SHA256SUMS.txt",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v9.9.9/SHA256SUMS.txt",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/../v2.0.0/SHA256SUMS.txt",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt?x=1",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt#frag",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0%2fSHA256SUMS.txt",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0%5cSHA256SUMS.txt",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS%2etxt",
            "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS%00.txt"
        )

        for (badUrl in badEntries) {
            assertFalse(
                "Expected invalid asset URL: $badUrl",
                GitHubReleaseParser.isValidAssetDownloadUrl(
                    rawUrl = badUrl,
                    repoName = "PharosContacts",
                    expectedTag = "v2.1.0",
                    expectedFileName = "SHA256SUMS.txt"
                )
            )
        }

        assertFalse(GitHubReleaseParser.isValidReleaseTag("v2.1.0/evil"))
        assertFalse(GitHubReleaseParser.isValidReleaseTag("v2.1.0\\evil"))
        assertFalse(GitHubReleaseParser.isValidReleaseTag("v2.1.0?q=1"))
        assertFalse(GitHubReleaseParser.isValidReleaseTag("v2.1.0#f"))
        assertFalse(GitHubReleaseParser.isValidReleaseTag("v2.1.0-..a"))
        assertFalse(GitHubReleaseParser.isValidReleaseTag("nightly"))
        assertTrue(GitHubReleaseParser.isValidReleaseTag("v2.1.0"))
        assertTrue(GitHubReleaseParser.isValidReleaseTag("2.1.0-rc.1"))

        val json = """
            {
              "tag_name": "v2.1.0",
              "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0",
              "assets": [
                {
                  "name": "app-contacts-offline-release.apk",
                  "size": $oversized,
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-offline-release.apk"
                },
                {
                  "name": "app-contacts-standard-release.apk",
                  "size": 0,
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-standard-release.apk"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 128,
                  "browser_download_url": "https://evil.example/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt"
                },
                {
                  "name": "SHA256SUMS.txt",
                  "size": 128.5,
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/SHA256SUMS.txt"
                },
                {
                  "name": "app-contacts-debug.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/team-ph4r0s/PharosContacts/releases/download/v2.1.0/app-contacts-debug.apk"
                },
                "not-an-object"
              ]
            }
        """.trimIndent()

        val result = GitHubReleaseParser.parse(json, "PharosContacts")
        assertTrue(result is ReleaseParseResult.Success)
        assertTrue((result as ReleaseParseResult.Success).release.assets.isEmpty())
    }

    @Test
    fun parseReleaseListSkipsDraftsPrereleasesHonorsLimitAndRejectsBadPayloads() {
        val listJson = """
            [
              {
                "tag_name": "v2.4.0",
                "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
                "draft": true,
                "prerelease": false
              },
              {
                "tag_name": "v2.4.0-rc.1",
                "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0-rc.1",
                "draft": false,
                "prerelease": true
              },
              {
                "tag_name": "v2.3.0",
                "html_url": "https://evil.example/team-ph4r0s/PharosContacts/releases/tag/v2.3.0",
                "draft": false,
                "prerelease": false
              },
              {
                "tag_name": "v2.2.0",
                "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.2.0",
                "draft": false,
                "prerelease": false,
                "body": "- Latest stable"
              },
              {
                "tag_name": "v2.1.0",
                "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0",
                "draft": false,
                "prerelease": false
              },
              {
                "tag_name": "v2.0.0",
                "html_url": "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.0.0",
                "draft": false,
                "prerelease": false
              }
            ]
        """.trimIndent()

        val limited = GitHubReleaseParser.parseReleaseList(listJson, "PharosContacts", maxReleases = 2)
        assertTrue(limited is ReleaseListOutcome.Success)
        val releases = (limited as ReleaseListOutcome.Success).releases
        assertEquals(listOf("v2.2.0", "v2.1.0"), releases.map { it.tagName })

        assertEquals(
            ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE),
            GitHubReleaseParser.parseReleaseList("{}", "PharosContacts")
        )
        assertEquals(
            ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE),
            GitHubReleaseParser.parseReleaseList("[123]", "PharosContacts")
        )
        assertEquals(
            ReleaseListOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
            GitHubReleaseParser.parseReleaseList("[]", "../BadRepo")
        )
        val oversized = ByteArray(GitHubReleaseParser.MAX_RELEASE_LIST_JSON_BYTES + 1) { ' '.code.toByte() }
        assertEquals(
            ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE),
            GitHubReleaseParser.parseReleaseList(oversized, "PharosContacts")
        )
    }

    @Test
    fun fetchRecentReleasesEnforcesQueryAllowlistRedirectsAndOfflineGuard() {
        val capturedRequests = mutableListOf<UpdateHttpRequest>()
        val audit = NetworkAuditLogger()
        val listBody = """
            [
              {
                "tag_name": "v2.1.0",
                "html_url": "https://github.com/team-ph4r0s/PharosSuite/releases/tag/v2.1.0",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "SHA256SUMS.txt",
                    "size": 120,
                    "browser_download_url": "https://github.com/team-ph4r0s/PharosSuite/releases/download/v2.1.0/SHA256SUMS.txt"
                  }
                ]
              }
            ]
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)

        val checker = GitHubReleaseUpdateChecker(
            repoName = "PharosSuite",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            auditLogger = audit,
            transport = { req ->
                capturedRequests.add(req)
                UpdateHttpResponse(200, listBody)
            }
        )

        val ok = checker.fetchRecentReleases(limit = 5)
        assertTrue(ok is ReleaseListOutcome.Success)
        assertEquals("v2.1.0", (ok as ReleaseListOutcome.Success).releases.single().tagName)
        assertEquals(
            "https://api.github.com/repos/team-ph4r0s/PharosSuite/releases?per_page=5",
            capturedRequests.last().url
        )
        assertFalse(capturedRequests.last().followRedirects)
        assertEquals(GitHubReleaseUpdateChecker.STATIC_REQUEST_HEADERS, capturedRequests.last().headers)
        assertEquals("/repos/team-ph4r0s/PharosSuite/releases", audit.entries().last().sanitizedPath)

        // Verify limit clamping (0 -> 1, 99 -> 20).
        checker.fetchRecentReleases(limit = 0)
        assertEquals(
            "https://api.github.com/repos/team-ph4r0s/PharosSuite/releases?per_page=1",
            capturedRequests.last().url
        )
        checker.fetchRecentReleases(limit = 99)
        assertEquals(
            "https://api.github.com/repos/team-ph4r0s/PharosSuite/releases?per_page=20",
            capturedRequests.last().url
        )

        // Redirects are blocked and audited.
        val redirectAudit = NetworkAuditLogger()
        val redirectChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosSuite",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            auditLogger = redirectAudit,
            transport = { UpdateHttpResponse(302, ByteArray(0)) }
        )
        assertEquals(
            ReleaseListOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
            redirectChecker.fetchRecentReleases()
        )
        assertTrue(redirectAudit.entries().single().blocked)

        // Oversized list response is rejected.
        val oversizedChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosSuite",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            transport = {
                UpdateHttpResponse(200, ByteArray(GitHubReleaseParser.MAX_RELEASE_LIST_JSON_BYTES + 1))
            }
        )
        assertEquals(
            ReleaseListOutcome.Failure(UpdateFailureReason.INVALID_RESPONSE),
            oversizedChecker.fetchRecentReleases()
        )

        // Offline edition short-circuits with zero transport or audit activity.
        var offlineCalls = 0
        val offlineAudit = NetworkAuditLogger()
        val offlineChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosSuite",
            currentVersion = "2.0.0",
            isOfflineEdition = true,
            auditLogger = offlineAudit,
            transport = {
                offlineCalls++
                UpdateHttpResponse(200, listBody)
            }
        )
        assertEquals(
            ReleaseListOutcome.DisabledInOfflineEdition,
            offlineChecker.fetchRecentReleases()
        )
        assertEquals(0, offlineCalls)
        assertEquals(0, offlineAudit.size())
    }

    private fun checkerWithStatus(statusCode: Int): GitHubReleaseUpdateChecker {
        return GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "2.0.0",
            isOfflineEdition = false,
            transport = { UpdateHttpResponse(statusCode, ByteArray(0)) }
        )
    }
}
