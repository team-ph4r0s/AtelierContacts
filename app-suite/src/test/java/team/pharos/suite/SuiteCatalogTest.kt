package team.pharos.suite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.ARCA_PACKAGE_ID
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.GITHUB_ORG
import team.pharos.suite.catalog.InstalledAppInspector
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseInfo

class SuiteCatalogTest {

    @Test
    fun catalogContainsHubAndEightApps() {
        assertEquals(8, SuiteCatalog.APPS.size)
        assertEquals(9, SuiteCatalog.ALL_WITH_HUB.size)
        assertSame(SuiteCatalog.HUB, SuiteCatalog.ALL_WITH_HUB.first())
        assertFalse(SuiteCatalog.HUB.supportsOfflineEdition)
        assertTrue(SuiteCatalog.HUB.supportsStandardEdition)
        assertTrue(SuiteCatalog.APPS.all { it.supportsOfflineEdition })

        assertSame(SuiteCatalog.ARCA, SuiteCatalog.byId("arca"))
        assertSame(SuiteCatalog.ARCA, SuiteCatalog.byRepoName("arca"))
        assertSame(SuiteCatalog.ARCA, SuiteCatalog.byPackageId(ARCA_PACKAGE_ID))
        assertTrue(SuiteCatalog.ARCA.supportsOfflineEdition)
        assertFalse(SuiteCatalog.ARCA.supportsStandardEdition)
        assertTrue(SuiteCatalog.ARCA.isOfflineOnly)
        assertEquals(ARCA_OFFICIAL_CERT_SHA256, SuiteCatalog.ARCA.pinnedCertSha256)
        assertEquals(ARCA_OFFICIAL_CERT_SHA256_FORMATTED, SuiteCatalog.ARCA.pinnedCertSha256Formatted)

        SuiteCatalog.APPS.filter { it.id != SuiteCatalog.ARCA_ID }.forEach { entry ->
            assertTrue("${entry.id} should support standard edition", entry.supportsStandardEdition)
            assertFalse("${entry.id} should not be offline-only", entry.isOfflineOnly)
            assertEquals(OFFICIAL_CERT_SHA256, entry.pinnedCertSha256)
        }
    }

    @Test
    fun catalogIdentifiersAndCopyAreUniqueAndPopulated() {
        val entries = SuiteCatalog.ALL_WITH_HUB
        assertEquals(entries.size, entries.map { it.id }.toSet().size)
        assertEquals(entries.size, entries.map { it.shortName }.toSet().size)
        assertEquals(entries.size, entries.map { it.repoName }.toSet().size)
        assertEquals(entries.size, entries.map { it.packageId }.toSet().size)
        assertEquals(entries.size, entries.map { it.displayName }.toSet().size)

        entries.forEach { entry ->
            assertTrue("summaryEn blank for ${entry.id}", entry.summaryEn.isNotBlank())
            assertTrue("summaryRu blank for ${entry.id}", entry.summaryRu.isNotBlank())
            assertEquals("highlightsEn size for ${entry.id}", 3, entry.highlightsEn.size)
            assertEquals("highlightsRu size for ${entry.id}", 3, entry.highlightsRu.size)
            assertTrue(entry.highlightsEn.all { it.isNotBlank() })
            assertTrue(entry.highlightsRu.all { it.isNotBlank() })
        }
    }

    @Test
    fun apkFileNamesMatchReleaseConvention() {
        val contacts = SuiteCatalog.byId("contacts")!!
        val files = SuiteCatalog.byId("files")!!

        assertEquals("app-contacts-offline-release.apk", contacts.apkFileName(AppEdition.OFFLINE))
        assertEquals("app-contacts-standard-release.apk", contacts.apkFileName(AppEdition.STANDARD))
        assertEquals("app-files-offline-release.apk", files.apkFileName(AppEdition.OFFLINE))
        assertEquals("app-files-standard-release.apk", files.apkFileName(AppEdition.STANDARD))
        assertEquals("app-suite-standard-release.apk", SuiteCatalog.HUB.apkFileName(AppEdition.STANDARD))

        SuiteCatalog.APPS.filter { it.id != SuiteCatalog.ARCA_ID }.forEach { entry ->
            assertEquals(
                "app-${entry.shortName}-offline-release.apk",
                entry.apkFileName(AppEdition.OFFLINE),
            )
            assertEquals(
                "app-${entry.shortName}-standard-release.apk",
                entry.apkFileName(AppEdition.STANDARD),
            )
        }
    }

    @Test
    fun arcaAssetAndChecksumResolutionMatchReleaseConvention() {
        val arcaApk = GitHubReleaseAsset(
            name = "arca-0.8.1.apk",
            sizeBytes = 2048L,
            downloadUrl = "https://github.com/$GITHUB_ORG/arca/releases/download/v0.8.1/arca-0.8.1.apk",
        )
        val arcaSha = GitHubReleaseAsset(
            name = "arca-0.8.1.apk.sha256",
            sizeBytes = 82L,
            downloadUrl = "https://github.com/$GITHUB_ORG/arca/releases/download/v0.8.1/arca-0.8.1.apk.sha256",
        )
        val debugAsset = GitHubReleaseAsset(
            name = "arca-debug.apk",
            sizeBytes = 1024L,
            downloadUrl = "https://github.com/$GITHUB_ORG/arca/releases/download/v0.8.1/arca-debug.apk",
        )
        val betaAsset = GitHubReleaseAsset(
            name = "arca-0.8.1-beta.apk",
            sizeBytes = 1024L,
            downloadUrl = "https://github.com/$GITHUB_ORG/arca/releases/download/v0.8.1/arca-0.8.1-beta.apk",
        )
        val release = GitHubReleaseInfo(
            tagName = "v0.8.1",
            versionName = "0.8.1",
            title = "Arca 0.8.1",
            htmlUrl = "https://github.com/$GITHUB_ORG/arca/releases/tag/v0.8.1",
            publishedAtIso = "2026-12-27T00:00:00Z",
            sanitizedChangelog = "Initial Arca release",
            assets = listOf(debugAsset, betaAsset, arcaSha, arcaApk),
        )

        assertSame(arcaApk, SuiteCatalog.ARCA.resolveApkAsset(release, AppEdition.OFFLINE))
        assertNull(SuiteCatalog.ARCA.resolveApkAsset(release, AppEdition.STANDARD))
        assertSame(arcaSha, SuiteCatalog.ARCA.resolveChecksumsAsset(release, arcaApk))
        assertNull(SuiteCatalog.ARCA.resolveChecksumsAsset(release, null))

        val sumsTxt = GitHubReleaseAsset(
            name = "SHA256SUMS.txt",
            sizeBytes = 128L,
            downloadUrl = "https://github.com/$GITHUB_ORG/arca/releases/download/v0.8.1/SHA256SUMS.txt",
        )
        val releaseWithBoth = release.copy(assets = listOf(arcaApk, arcaSha, sumsTxt))
        assertSame(sumsTxt, SuiteCatalog.ARCA.resolveChecksumsAsset(releaseWithBoth, arcaApk))

        val releaseWithoutMatch = release.copy(assets = listOf(debugAsset, betaAsset))
        assertNull(SuiteCatalog.ARCA.resolveApkAsset(releaseWithoutMatch, AppEdition.OFFLINE))
    }

    @Test
    fun repoAndReleasesUrlsPointToOfficialOrg() {
        SuiteCatalog.ALL_WITH_HUB.forEach { entry ->
            assertEquals("https://github.com/$GITHUB_ORG/${entry.repoName}", entry.repoUrl())
            assertEquals(
                "https://github.com/$GITHUB_ORG/${entry.repoName}/releases",
                entry.releasesUrl(),
            )
        }
    }

    @Test
    fun lookupMethodsResolveExactMatchesAndRejectUnknown() {
        assertSame(SuiteCatalog.HUB, SuiteCatalog.byId("suite"))
        assertSame(SuiteCatalog.HUB, SuiteCatalog.byRepoName("PharosSuite"))
        assertSame(SuiteCatalog.HUB, SuiteCatalog.byPackageId("team.pharos.suite"))

        SuiteCatalog.APPS.forEach { entry ->
            assertNotNull(SuiteCatalog.byId(entry.id))
            assertSame(entry, SuiteCatalog.byId(entry.id))
            assertSame(entry, SuiteCatalog.byRepoName(entry.repoName))
            assertSame(entry, SuiteCatalog.byPackageId(entry.packageId))
        }

        assertNull(SuiteCatalog.byId("unknown"))
        assertNull(SuiteCatalog.byId("CONTACTS"))
        assertNull(SuiteCatalog.byRepoName("UnknownRepo"))
        assertNull(SuiteCatalog.byPackageId("team.pharos.unknown"))
    }

    @Test
    fun detectEditionFromPermissionsClassifiesCorrectly() {
        assertEquals(
            AppEdition.OFFLINE,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = null,
                supportsOfflineEdition = true,
            ),
        )
        assertEquals(
            AppEdition.OFFLINE,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = emptyArray(),
                supportsOfflineEdition = true,
            ),
        )
        assertEquals(
            AppEdition.OFFLINE,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = arrayOf("android.permission.READ_CONTACTS"),
                supportsOfflineEdition = true,
            ),
        )
        assertEquals(
            AppEdition.STANDARD,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = arrayOf(
                    "android.permission.READ_CONTACTS",
                    InstalledAppInspector.INTERNET_PERMISSION,
                ),
                supportsOfflineEdition = true,
            ),
        )
        assertEquals(
            AppEdition.STANDARD,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = emptyArray(),
                supportsOfflineEdition = false,
            ),
        )
        assertEquals(
            AppEdition.OFFLINE,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = emptyArray(),
                supportsOfflineEdition = true,
                supportsStandardEdition = false,
            ),
        )
        assertEquals(
            AppEdition.OFFLINE,
            InstalledAppInspector.detectEditionFromPermissions(
                requestedPermissions = arrayOf(InstalledAppInspector.INTERNET_PERMISSION),
                supportsOfflineEdition = true,
                supportsStandardEdition = false,
            ),
        )
    }

    @Test
    fun arcaAndPharosCertPinningRejectCrossKeys() {
        val normalizedArcaFormatted = ARCA_OFFICIAL_CERT_SHA256_FORMATTED.replace(":", "").lowercase()
        assertEquals(ARCA_OFFICIAL_CERT_SHA256, normalizedArcaFormatted)

        val pharosBytes = decodeHex(OFFICIAL_CERT_SHA256)
        val arcaBytes = decodeHex(ARCA_OFFICIAL_CERT_SHA256)
        assertEquals(32, arcaBytes.size)

        assertTrue(InstalledAppInspector.isPinnedCertDigest(arcaBytes, SuiteCatalog.ARCA.pinnedCertSha256))
        assertFalse(InstalledAppInspector.isPinnedCertDigest(pharosBytes, SuiteCatalog.ARCA.pinnedCertSha256))

        val contacts = SuiteCatalog.byId("contacts")!!
        assertTrue(InstalledAppInspector.isPinnedCertDigest(pharosBytes, contacts.pinnedCertSha256))
        assertFalse(InstalledAppInspector.isPinnedCertDigest(arcaBytes, contacts.pinnedCertSha256))
        assertFalse(InstalledAppInspector.isPinnedCertDigest(arcaBytes, "not-a-valid-hex"))
    }

    @Test
    fun officialCertDigestMatchesConstantAndRejectsMismatches() {
        val normalizedFormatted = OFFICIAL_CERT_SHA256_FORMATTED.replace(":", "").lowercase()
        assertEquals(OFFICIAL_CERT_SHA256, normalizedFormatted)

        val officialBytes = decodeHex(OFFICIAL_CERT_SHA256)
        assertEquals(32, officialBytes.size)
        assertTrue(InstalledAppInspector.isOfficialCertDigest(officialBytes))

        val singleBitFlipped = officialBytes.copyOf()
        singleBitFlipped[0] = (singleBitFlipped[0].toInt() xor 0x01).toByte()
        assertFalse(InstalledAppInspector.isOfficialCertDigest(singleBitFlipped))

        val lastBitFlipped = officialBytes.copyOf()
        lastBitFlipped[31] = (lastBitFlipped[31].toInt() xor 0x80).toByte()
        assertFalse(InstalledAppInspector.isOfficialCertDigest(lastBitFlipped))

        assertFalse(InstalledAppInspector.isOfficialCertDigest(ByteArray(32)))
        assertFalse(InstalledAppInspector.isOfficialCertDigest(ByteArray(0)))
        assertFalse(InstalledAppInspector.isOfficialCertDigest(officialBytes.copyOf(31)))
        assertFalse(InstalledAppInspector.isOfficialCertDigest(officialBytes.copyOf(33)))
    }

    @Test
    fun sha256HexProducesExpectedLowercaseDigest() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            InstalledAppInspector.sha256Hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            InstalledAppInspector.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun dialerCopyNotesRecordingDefaultOffAndConsentLaws() {
        val dialer = SuiteCatalog.byId("dialer")!!
        val enText = dialer.summaryEn + " " + dialer.highlightsEn.joinToString(" ")
        val ruText = dialer.summaryRu + " " + dialer.highlightsRu.joinToString(" ")
        assertTrue(enText.contains("off by default", ignoreCase = true))
        assertTrue(enText.contains("consent", ignoreCase = true))
        assertTrue(ruText.contains("выключена по умолчанию", ignoreCase = true))
        assertTrue(ruText.contains("согласии", ignoreCase = true))
    }

    @Test
    fun arcaEntryEnforcesOfflineOnlyAndCrossKeyAndDeepLinkHygiene() {
        assertEquals(AppEdition.OFFLINE, SuiteCatalog.ARCA.normalizeEdition(AppEdition.STANDARD))
        assertEquals(AppEdition.OFFLINE, SuiteCatalog.ARCA.normalizeEdition(AppEdition.OFFLINE))
        assertNotEquals(OFFICIAL_CERT_SHA256, SuiteCatalog.ARCA.pinnedCertSha256)
        assertNotEquals(OFFICIAL_CERT_SHA256, ARCA_OFFICIAL_CERT_SHA256)

        assertNull(SuiteCatalog.byId("ARCA"))
        assertNull(SuiteCatalog.byId("arca/"))
        assertNull(SuiteCatalog.byId("arca?x=1"))
        assertNull(SuiteCatalog.byId("../arca"))
        assertNull(SuiteCatalog.byId("arca\u202E"))
        assertNull(SuiteCatalog.byId(" arca "))

        val releasesUri = URI(SuiteCatalog.ARCA.releasesUrl())
        assertEquals("https", releasesUri.scheme)
        assertEquals("github.com", releasesUri.host)
        assertEquals("/$GITHUB_ORG/arca/releases", releasesUri.rawPath)
        assertNull(releasesUri.rawUserInfo)
        assertEquals(-1, releasesUri.port)
        assertNull(releasesUri.rawQuery)
        assertNull(releasesUri.rawFragment)
    }

    private fun decodeHex(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
