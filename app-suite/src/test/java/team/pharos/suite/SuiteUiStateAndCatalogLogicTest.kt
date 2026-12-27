package team.pharos.suite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.InstalledAppStatus
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.suite.ui.SuiteAppItemState
import team.pharos.suite.ui.SuiteUiState
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseInfo

class SuiteUiStateAndCatalogLogicTest {

    private val notesEntry = SuiteCatalog.byId("notes")!!
    private val filesEntry = SuiteCatalog.byId("files")!!
    private val dialerEntry = SuiteCatalog.byId("dialer")!!

    @Test
    fun hasUpdateIsTrueWhenInstalledAndNewerSemVerAvailable() {
        val state = itemState(
            entry = notesEntry,
            isInstalled = true,
            installedVersion = "2.1.0",
            releaseVersion = "2.2.0",
        )
        assertTrue(state.hasUpdate)

        val prefixedTag = itemState(
            entry = notesEntry,
            isInstalled = true,
            installedVersion = "1.9.0",
            releaseVersion = "v1.10.0",
        )
        assertTrue(prefixedTag.hasUpdate)

        val prereleaseToStable = itemState(
            entry = notesEntry,
            isInstalled = true,
            installedVersion = "2.1.0-beta.1",
            releaseVersion = "2.1.0",
        )
        assertTrue(prereleaseToStable.hasUpdate)
    }

    @Test
    fun hasUpdateIsFalseWhenEqualOrOlderOrUninstalledOrMissingRelease() {
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = "2.1.0",
                releaseVersion = "2.1.0",
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = "2.1.0",
                releaseVersion = "v2.1.0",
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = "2.2.0",
                releaseVersion = "2.1.0",
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = false,
                installedVersion = "1.0.0",
                releaseVersion = "2.0.0",
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = "1.0.0",
                releaseVersion = null,
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = null,
                releaseVersion = "2.0.0",
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = "   ",
                releaseVersion = "2.0.0",
            ).hasUpdate
        )
        assertFalse(
            itemState(
                entry = notesEntry,
                isInstalled = true,
                installedVersion = "1.0.0",
                releaseVersion = "not-a-semver",
            ).hasUpdate
        )
    }

    @Test
    fun assetResolutionMatchesExactReleaseFilenamesAndEdition() {
        val notesOffline = asset("app-notes-offline-release.apk")
        val notesStandard = asset("app-notes-standard-release.apk")
        val checksums = asset("SHA256SUMS.txt")
        val unrelated = asset("app-notes-offline-debug.apk")

        val notesState = itemState(
            entry = notesEntry,
            isInstalled = true,
            installedVersion = "2.0.0",
            releaseVersion = "2.1.0",
            assets = listOf(unrelated, checksums, notesStandard, notesOffline),
        )
        assertSame(notesOffline, notesState.offlineAsset)
        assertSame(notesStandard, notesState.standardAsset)
        assertSame(checksums, notesState.checksumsAsset)
        assertSame(notesOffline, notesState.assetForEdition(AppEdition.OFFLINE))
        assertSame(notesStandard, notesState.assetForEdition(AppEdition.STANDARD))

        val filesStandard = asset("app-files-standard-release.apk")
        val filesState = itemState(
            entry = filesEntry,
            isInstalled = false,
            installedVersion = null,
            releaseVersion = "2.1.0",
            assets = listOf(filesStandard, asset("SHA256SUMS.txt")),
        )
        assertNull(filesState.offlineAsset)
        assertNull(filesState.assetForEdition(AppEdition.OFFLINE))
        assertSame(filesStandard, filesState.standardAsset)
        assertSame(filesStandard, filesState.assetForEdition(AppEdition.STANDARD))
        assertEquals("SHA256SUMS.txt", filesState.checksumsAsset?.name)
    }

    @Test
    fun hubNeverExposesOfflineAssetAndMissingAssetsReturnNull() {
        val spoofedHubOffline = asset("app-suite-offline-release.apk")
        val realHubStandard = asset("app-suite-standard-release.apk")
        val hubState = itemState(
            entry = SuiteCatalog.HUB,
            isInstalled = true,
            installedVersion = "2.0.0",
            releaseVersion = "2.1.0",
            assets = listOf(spoofedHubOffline, realHubStandard),
        )
        assertNull(hubState.offlineAsset)
        assertNull(hubState.assetForEdition(AppEdition.OFFLINE))
        assertSame(realHubStandard, hubState.standardAsset)
        assertSame(realHubStandard, hubState.assetForEdition(AppEdition.STANDARD))
        assertNull(hubState.checksumsAsset)

        val noReleaseState = itemState(
            entry = notesEntry,
            isInstalled = true,
            installedVersion = "2.0.0",
            releaseVersion = null,
        )
        assertNull(noReleaseState.offlineAsset)
        assertNull(noReleaseState.standardAsset)
        assertNull(noReleaseState.checksumsAsset)
    }

    @Test
    fun suiteUiStateCountsInstalledAppsAndUpdatesIncludingHub() {
        val emptyState = SuiteUiState()
        assertEquals(0, emptyState.installedCount)
        assertEquals(0, emptyState.updateCount)

        val apps = listOf(
            // Installed with update
            itemState(notesEntry, isInstalled = true, installedVersion = "2.0.0", releaseVersion = "2.1.0"),
            // Installed and up to date
            itemState(filesEntry, isInstalled = true, installedVersion = "2.1.0", releaseVersion = "2.1.0"),
            // Installed with no release metadata
            itemState(dialerEntry, isInstalled = true, installedVersion = "1.5.0", releaseVersion = null),
            // Not installed (even though release exists)
            itemState(SuiteCatalog.byId("clock")!!, isInstalled = false, installedVersion = null, releaseVersion = "2.0.0"),
        )

        val withoutHubUpdate = SuiteUiState(
            apps = apps,
            hubState = itemState(
                SuiteCatalog.HUB,
                isInstalled = true,
                installedVersion = "2.1.0",
                releaseVersion = "2.1.0",
            ),
        )
        assertEquals(3, withoutHubUpdate.installedCount)
        assertEquals(1, withoutHubUpdate.updateCount)

        val withHubUpdate = SuiteUiState(
            apps = apps,
            hubState = itemState(
                SuiteCatalog.HUB,
                isInstalled = true,
                installedVersion = "2.0.0",
                releaseVersion = "2.1.0",
            ),
        )
        assertEquals(3, withHubUpdate.installedCount)
        assertEquals(2, withHubUpdate.updateCount)

        val withNullHub = SuiteUiState(apps = apps, hubState = null)
        assertEquals(3, withNullHub.installedCount)
        assertEquals(1, withNullHub.updateCount)
    }

    @Test
    fun arcaItemStateResolvesVersionedApkAndPerFileChecksumAndHidesStandard() {
        val arcaApk = GitHubReleaseAsset(
            name = "arca-0.8.1.apk",
            sizeBytes = 4096L,
            downloadUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk",
        )
        val arcaSha = GitHubReleaseAsset(
            name = "arca-0.8.1.apk.sha256",
            sizeBytes = 82L,
            downloadUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk.sha256",
        )
        val arcaState = itemState(
            entry = SuiteCatalog.ARCA,
            isInstalled = false,
            installedVersion = null,
            releaseVersion = "0.8.1",
            assets = listOf(arcaApk, arcaSha),
            selectedEdition = AppEdition.OFFLINE,
        )
        assertSame(arcaApk, arcaState.offlineAsset)
        assertNull(arcaState.standardAsset)
        assertSame(arcaApk, arcaState.assetForEdition(AppEdition.OFFLINE))
        assertNull(arcaState.assetForEdition(AppEdition.STANDARD))
        assertSame(arcaSha, arcaState.checksumsAsset)
        assertSame(arcaSha, arcaState.checksumsAssetForEdition(AppEdition.OFFLINE))
        assertNull(arcaState.checksumsAssetForEdition(AppEdition.STANDARD))
    }

    @Test
    fun catalogHubIsStandardOnlyAndAllEightAppsSupportOfflineWithRuEnHighlights() {
        assertFalse(SuiteCatalog.HUB.supportsOfflineEdition)
        assertTrue(SuiteCatalog.HUB.supportsStandardEdition)
        assertTrue(SuiteCatalog.HUB.highlightsEn.isNotEmpty())
        assertTrue(SuiteCatalog.HUB.highlightsRu.isNotEmpty())
        assertTrue(SuiteCatalog.HUB.highlightsEn.all { it.isNotBlank() })
        assertTrue(SuiteCatalog.HUB.highlightsRu.all { it.isNotBlank() })

        assertEquals(8, SuiteCatalog.APPS.size)
        for (app in SuiteCatalog.APPS) {
            assertTrue("${app.id} should support offline edition", app.supportsOfflineEdition)
            if (app.id == SuiteCatalog.ARCA_ID) {
                assertFalse("arca must be offline-only", app.supportsStandardEdition)
            } else {
                assertTrue("${app.id} should support standard edition", app.supportsStandardEdition)
            }
            assertTrue("${app.id} highlightsEn must not be empty", app.highlightsEn.isNotEmpty())
            assertTrue("${app.id} highlightsRu must not be empty", app.highlightsRu.isNotEmpty())
            assertTrue("${app.id} highlightsEn must not contain blank items", app.highlightsEn.all { it.isNotBlank() })
            assertTrue("${app.id} highlightsRu must not contain blank items", app.highlightsRu.all { it.isNotBlank() })
        }
    }

    private fun itemState(
        entry: SuiteAppEntry,
        isInstalled: Boolean,
        installedVersion: String?,
        releaseVersion: String?,
        assets: List<GitHubReleaseAsset> = emptyList(),
        selectedEdition: AppEdition = if (entry.supportsOfflineEdition) AppEdition.OFFLINE else AppEdition.STANDARD,
    ): SuiteAppItemState {
        val status = InstalledAppStatus(
            packageId = entry.packageId,
            isInstalled = isInstalled,
            versionName = installedVersion,
            versionCode = if (isInstalled) 10L else 0L,
            detectedEdition = if (isInstalled) selectedEdition else null,
            isOfficialSignature = isInstalled,
            signerSha256Hex = if (isInstalled) "0".repeat(64) else null,
        )
        val release = releaseVersion?.let { version ->
            GitHubReleaseInfo(
                tagName = if (version.startsWith('v')) version else "v$version",
                versionName = version,
                title = "${entry.displayName} $version",
                htmlUrl = "${entry.releasesUrl()}/tag/v$version",
                publishedAtIso = "2026-12-27T00:00:00Z",
                sanitizedChangelog = "Release notes",
                assets = assets,
            )
        }
        return SuiteAppItemState(
            entry = entry,
            installed = status,
            latestRelease = release,
            recentReleases = listOfNotNull(release),
            selectedEdition = selectedEdition,
        )
    }

    private fun asset(name: String): GitHubReleaseAsset = GitHubReleaseAsset(
        name = name,
        sizeBytes = 1024L,
        downloadUrl = "https://github.com/team-ph4r0s/PharosNotes/releases/download/v2.1.0/$name",
    )
}
