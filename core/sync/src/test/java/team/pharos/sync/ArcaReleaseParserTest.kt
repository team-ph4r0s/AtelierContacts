package team.pharos.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseParser
import team.pharos.sync.update.ReleaseListOutcome
import team.pharos.sync.update.ReleaseParseResult
import team.pharos.sync.update.UpdateFailureReason

class ArcaReleaseParserTest {

    @Test
    fun parsesArcaReleaseAndFiltersNonAndroidAssets() {
        val json = """
            {
              "tag_name": "v0.8.1",
              "name": "Arca 0.8.1",
              "html_url": "https://github.com/team-ph4r0s/arca/releases/tag/v0.8.1",
              "published_at": "2026-12-26T18:00:00Z",
              "draft": false,
              "prerelease": false,
              "body": "## Arca 0.8.1\n- Faster PDF rendering",
              "assets": [
                {
                  "name": "arca-0.8.1.apk",
                  "size": 15728640,
                  "content_type": "application/vnd.android.package-archive",
                  "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk"
                },
                {
                  "name": "arca-0.8.1.apk.sha256",
                  "size": 84,
                  "content_type": "text/plain",
                  "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk.sha256"
                },
                {
                  "name": "arca-0.8.1-ios.ipa",
                  "size": 12000000,
                  "content_type": "application/octet-stream",
                  "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1-ios.ipa"
                },
                {
                  "name": "arca-0.8.1.dmg",
                  "size": 18000000,
                  "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.dmg"
                }
              ]
            }
        """.trimIndent()

        val result = GitHubReleaseParser.parse(json, "arca")
        assertTrue(result is ReleaseParseResult.Success)
        val release = (result as ReleaseParseResult.Success).release
        assertEquals("v0.8.1", release.tagName)
        assertEquals("0.8.1", release.versionName)
        assertEquals("Arca 0.8.1", release.title)
        assertEquals("https://github.com/team-ph4r0s/arca/releases/tag/v0.8.1", release.htmlUrl)
        assertEquals(
            listOf(
                GitHubReleaseAsset(
                    name = "arca-0.8.1.apk",
                    sizeBytes = 15728640L,
                    downloadUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk",
                    contentType = "application/vnd.android.package-archive"
                ),
                GitHubReleaseAsset(
                    name = "arca-0.8.1.apk.sha256",
                    sizeBytes = 84L,
                    downloadUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk.sha256",
                    contentType = "text/plain"
                )
            ),
            release.assets
        )
    }

    @Test
    fun parsesArcaReleaseListSkippingDraftsPrereleasesAndBlockedUrls() {
        val json = """
            [
              {
                "tag_name": "v0.9.0",
                "html_url": "https://github.com/team-ph4r0s/arca/releases/tag/v0.9.0",
                "draft": true,
                "prerelease": false
              },
              {
                "tag_name": "v0.9.0-rc.1",
                "html_url": "https://github.com/team-ph4r0s/arca/releases/tag/v0.9.0-rc.1",
                "draft": false,
                "prerelease": true
              },
              {
                "tag_name": "v0.8.2",
                "html_url": "http://github.com/team-ph4r0s/arca/releases/tag/v0.8.2",
                "draft": false,
                "prerelease": false
              },
              {
                "tag_name": "v0.8.1",
                "html_url": "https://github.com/team-ph4r0s/arca/releases/tag/v0.8.1",
                "draft": false,
                "prerelease": false,
                "assets": [
                  {
                    "name": "arca-0.8.1.apk",
                    "size": 1024,
                    "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk"
                  }
                ]
              }
            ]
        """.trimIndent()

        val outcome = GitHubReleaseParser.parseReleaseList(json, "arca")
        assertTrue(outcome is ReleaseListOutcome.Success)
        val releases = (outcome as ReleaseListOutcome.Success).releases
        assertEquals(listOf("v0.8.1"), releases.map { it.tagName })
        assertEquals(listOf("arca-0.8.1.apk"), releases.single().assets.map { it.name })
    }

    @Test
    fun rejectsHostileRepoNamesAcrossParserEntryPoints() {
        val hostileRepos = listOf("arca2", "evil-arca", "Arca", "arca/evil", "../arca", "ARCA")
        for (repo in hostileRepos) {
            val json = """
                {
                  "tag_name": "v0.8.1",
                  "html_url": "https://github.com/team-ph4r0s/$repo/releases/tag/v0.8.1"
                }
            """.trimIndent()
            assertTrue(
                "Expected BlockedUrl for parse($repo)",
                GitHubReleaseParser.parse(json, repo) is ReleaseParseResult.BlockedUrl
            )
            assertEquals(
                "Expected BLOCKED_URL for parseReleaseList($repo)",
                ReleaseListOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
                GitHubReleaseParser.parseReleaseList("[]", repo)
            )
            assertFalse(
                "Expected invalid html url for $repo",
                GitHubReleaseParser.isValidReleaseHtmlUrl(
                    "https://github.com/team-ph4r0s/$repo/releases/tag/v0.8.1",
                    repo
                )
            )
            assertFalse(
                "Expected invalid asset url for $repo",
                GitHubReleaseParser.isValidAssetDownloadUrl(
                    rawUrl = "https://github.com/team-ph4r0s/$repo/releases/download/v0.8.1/arca-0.8.1.apk",
                    repoName = repo,
                    expectedTag = "v0.8.1",
                    expectedFileName = "arca-0.8.1.apk"
                )
            )
        }
    }

    @Test
    fun rejectsWrongOwnerHttpDowngradeAndHostileArcaAssetFilenames() {
        assertTrue(
            GitHubReleaseParser.isValidReleaseHtmlUrl(
                "https://github.com/team-ph4r0s/arca/releases/tag/v0.8.1",
                "arca"
            )
        )
        assertTrue(
            GitHubReleaseParser.isValidAssetDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk",
                repoName = "arca",
                expectedTag = "v0.8.1",
                expectedFileName = "arca-0.8.1.apk"
            )
        )
        assertTrue(
            GitHubReleaseParser.isValidAssetDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk.sha256",
                repoName = "arca",
                expectedTag = "v0.8.1",
                expectedFileName = "arca-0.8.1.apk.sha256"
            )
        )

        val badHtmlUrls = listOf(
            "https://github.com/other-org/arca/releases/tag/v0.8.1",
            "http://github.com/team-ph4r0s/arca/releases/tag/v0.8.1",
            "https://github.com/team-ph4r0s/arca2/releases/tag/v0.8.1",
            "https://github.com/team-ph4r0s/arca/releases/../settings"
        )
        for (badUrl in badHtmlUrls) {
            assertFalse(
                "Expected blocked html URL: $badUrl",
                GitHubReleaseParser.isValidReleaseHtmlUrl(badUrl, "arca")
            )
        }

        val badAssetUrls = listOf(
            "https://github.com/other-org/arca/releases/download/v0.8.1/arca-0.8.1.apk",
            "http://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk",
            "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk?x=1",
            "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk#frag"
        )
        for (badUrl in badAssetUrls) {
            assertFalse(
                "Expected blocked asset URL: $badUrl",
                GitHubReleaseParser.isValidAssetDownloadUrl(badUrl, "arca", "v0.8.1", "arca-0.8.1.apk")
            )
        }

        val badFileNames = listOf(
            "arca-0.8.1.apk.exe",
            "../arca-0.8.1.apk",
            "sub/arca-0.8.1.apk",
            "arca-0.8.1-ios.ipa",
            "arca-0.8.apk",
            "arca-0.8.1.apk.sha256.sig",
            "Arca-0.8.1.apk"
        )
        for (badName in badFileNames) {
            assertFalse(
                "Expected rejected asset filename: $badName",
                GitHubReleaseParser.isValidAssetDownloadUrl(
                    rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/$badName",
                    repoName = "arca",
                    expectedTag = "v0.8.1",
                    expectedFileName = badName
                )
            )
        }

        val jsonWithHostileAssets = """
            {
              "tag_name": "v0.8.1",
              "html_url": "https://github.com/team-ph4r0s/arca/releases/tag/v0.8.1",
              "assets": [
                {
                  "name": "arca-0.8.1.apk.exe",
                  "size": 1000,
                  "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk.exe"
                },
                {
                  "name": "../arca-0.8.1.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/../arca-0.8.1.apk"
                },
                {
                  "name": "arca-0.8.1.apk",
                  "size": 1000,
                  "browser_download_url": "https://github.com/other-org/arca/releases/download/v0.8.1/arca-0.8.1.apk"
                },
                {
                  "name": "arca-0.8.1.apk",
                  "size": 1000,
                  "browser_download_url": "http://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk"
                }
              ]
            }
        """.trimIndent()

        val result = GitHubReleaseParser.parse(jsonWithHostileAssets, "arca")
        assertTrue(result is ReleaseParseResult.Success)
        assertTrue((result as ReleaseParseResult.Success).release.assets.isEmpty())
    }
}
