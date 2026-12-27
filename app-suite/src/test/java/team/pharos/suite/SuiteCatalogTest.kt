package team.pharos.suite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.GITHUB_ORG
import team.pharos.suite.catalog.InstalledAppInspector
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.SuiteCatalog

class SuiteCatalogTest {

    @Test
    fun catalogContainsHubAndSevenApps() {
        assertEquals(7, SuiteCatalog.APPS.size)
        assertEquals(8, SuiteCatalog.ALL_WITH_HUB.size)
        assertSame(SuiteCatalog.HUB, SuiteCatalog.ALL_WITH_HUB.first())
        assertFalse(SuiteCatalog.HUB.supportsOfflineEdition)
        assertTrue(SuiteCatalog.APPS.all { it.supportsOfflineEdition })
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

        SuiteCatalog.APPS.forEach { entry ->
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

    private fun decodeHex(hex: String): ByteArray =
        ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
}
