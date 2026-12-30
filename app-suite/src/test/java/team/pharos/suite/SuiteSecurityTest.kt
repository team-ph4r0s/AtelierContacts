package team.pharos.suite

import android.content.Intent
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.SupportLinks
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256
import team.pharos.suite.catalog.ARCA_PACKAGE_ID
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256
import team.pharos.suite.installer.SuiteInstallResultReceiver
import team.pharos.suite.installer.SuitePackageInstaller
import team.pharos.suite.security.ApkIntegrityVerifier
import team.pharos.suite.security.Sha256SumsParser
import team.pharos.suite.security.SuiteDownloadClient
import team.pharos.suite.security.VerificationFailureReason
import team.pharos.suite.ui.detailIsAllowedReleaseUrl
import team.pharos.suite.ui.validateAboutUrl
import team.pharos.suite.ui.validateGitHubOrgUrl

class SuiteSecurityTest {

    private val digestA = "a".repeat(64)
    private val digestB = "0123456789abcdef".repeat(4)
    private val digestUpper = "ABCDEF0123456789".repeat(4)

    @Test
    fun parseValidAndCrlfAndBlankLines() {
        val raw = "\r\n$digestA  app-notes-offline-release.apk\r\n\n$digestUpper  app-notes-standard-release.apk\r\n"
        val parsed = Sha256SumsParser.parse(raw)
        assertEquals(2, parsed.size)
        assertEquals(digestA, parsed["app-notes-offline-release.apk"])
        assertEquals(digestUpper.lowercase(), parsed["app-notes-standard-release.apk"])
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsDuplicateFilename() {
        val raw = "$digestA  app-notes-offline-release.apk\n$digestB  app-notes-offline-release.apk\n"
        Sha256SumsParser.parse(raw)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsShortDigest() {
        Sha256SumsParser.parse("${"a".repeat(63)}  app-notes-offline-release.apk")
    }

    @Test
    fun parseAcceptsSingleSpaceAndBinaryStarPrefix() {
        assertEquals(
            mapOf("arca-0.8.1.apk" to digestA),
            Sha256SumsParser.parse("$digestA arca-0.8.1.apk"),
        )
        assertEquals(
            mapOf("arca-0.8.1.apk" to digestA),
            Sha256SumsParser.parse("$digestA *arca-0.8.1.apk"),
        )
        assertEquals(
            mapOf("arca-0.8.1.apk" to digestUpper.lowercase()),
            Sha256SumsParser.parse("$digestUpper  *arca-0.8.1.apk\n"),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsMissingWhitespaceSeparator() {
        Sha256SumsParser.parse("${digestA}arca-0.8.1.apk")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsDoubleStarPrefix() {
        Sha256SumsParser.parse("$digestA **arca-0.8.1.apk")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsBinaryStarWithTraversal() {
        Sha256SumsParser.parse("$digestA *../arca-0.8.1.apk")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsPathTraversalWithSlash() {
        Sha256SumsParser.parse("$digestA  ../app-notes-offline-release.apk")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsDoubleDotFilename() {
        Sha256SumsParser.parse("$digestA  app..notes.apk")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsNonHexDigest() {
        Sha256SumsParser.parse("${"g".repeat(64)}  app-notes-offline-release.apk")
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseRejectsOversizedText() {
        val line = "$digestA  app-notes-offline-release.apk\n"
        val oversized = line.repeat((Sha256SumsParser.MAX_SUMS_BYTES / line.length) + 2)
        Sha256SumsParser.parse(oversized)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBytesRejectsOversizedBytes() {
        Sha256SumsParser.parseBytes(ByteArray(Sha256SumsParser.MAX_SUMS_BYTES + 1) { ' '.code.toByte() })
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBytesRejectsInvalidUtf8() {
        Sha256SumsParser.parseBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0xFD.toByte()))
    }

    @Test
    fun matchesConstantTimeValidAndInvalid() {
        val payload = "pharos-suite".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
        val hex = digest.joinToString("") { "%02x".format(it) }

        assertTrue(Sha256SumsParser.matchesConstantTime(hex, digest))
        assertTrue(Sha256SumsParser.matchesConstantTime(hex.uppercase(), digest))

        val tampered = digest.copyOf()
        tampered[0] = (tampered[0].toInt() xor 0x01).toByte()
        assertFalse(Sha256SumsParser.matchesConstantTime(hex, tampered))
        assertFalse(Sha256SumsParser.matchesConstantTime("not-hex", digest))
        assertFalse(Sha256SumsParser.matchesConstantTime(hex, ByteArray(16)))
    }

    @Test
    fun downloadUrlAcceptsValidInitialAndCdnRedirectUrls() {
        val initial = "https://github.com/team-ph4r0s/PharosNotes/releases/download/v2.1.0/app-notes-offline-release.apk"
        assertTrue(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = initial,
                isInitialHop = true,
                expectedRepo = "PharosNotes",
                expectedFileName = "app-notes-offline-release.apk",
            )
        )

        val cdnObjects = "https://objects.githubusercontent.com/github-production-release-asset-2e65be/12345/67890?X-Amz-Signature=abc123&X-Amz-Expires=300"
        assertTrue(SuiteDownloadClient.isAllowedDownloadUrl(cdnObjects, isInitialHop = false))

        val cdnReleaseAssets = "https://release-assets.githubusercontent.com/github-production-release-asset/12345?sig=xyz"
        assertTrue(SuiteDownloadClient.isAllowedDownloadUrl(cdnReleaseAssets, isInitialHop = false))
    }

    @Test
    fun downloadUrlRejectsHostileUrls() {
        val repo = "PharosNotes"
        val file = "app-notes-offline-release.apk"

        val hostileInitial = listOf(
            "http://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://evil.example.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://github.com.evil.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://github.com/other-org/$repo/releases/download/v2.1.0/$file",
            "https://github.com/team-ph4r0s/OtherRepo/releases/download/v2.1.0/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/other.apk",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file?redirect=https://evil.example",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file#frag",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0%2f$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0%5c$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0%00/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0%2e/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/../download/v2.1.0/$file",
            "https://user:pass@github.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://github.com:8443/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/a/b/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0\\$file",
        )
        for (url in hostileInitial) {
            assertFalse(
                "Expected rejection for initial URL: $url",
                SuiteDownloadClient.isAllowedDownloadUrl(url, isInitialHop = true, expectedRepo = repo, expectedFileName = file),
            )
        }

        val hostileRedirects = listOf(
            "http://objects.githubusercontent.com/asset/123",
            "https://evil.githubusercontent.com/asset/123",
            "https://objects.githubusercontent.com:443/asset/123",
            "https://user@objects.githubusercontent.com/asset/123",
            "https://objects.githubusercontent.com/asset/../secret",
            "https://objects.githubusercontent.com/asset/123#frag",
            "https://objects.githubusercontent.com/asset\n/123",
        )
        for (url in hostileRedirects) {
            assertFalse(
                "Expected rejection for redirect URL: $url",
                SuiteDownloadClient.isAllowedDownloadUrl(url, isInitialHop = false),
            )
        }
    }

    @Test
    fun archivePolicyAcceptsValidOfflineAndStandardAndSameVersionSwitch() {
        val officialDigest = hexToBytes(OFFICIAL_CERT_SHA256)

        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = arrayOf("android.permission.POST_NOTIFICATIONS"),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.STANDARD,
                requestedPermissions = arrayOf("android.permission.INTERNET"),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 5L,
                isEditionSwitch = true,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
    }

    @Test
    fun archivePolicyRejectsAllViolations() {
        val officialDigest = hexToBytes(OFFICIAL_CERT_SHA256)
        val wrongDigest = officialDigest.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }

        assertEquals(
            VerificationFailureReason.OFFLINE_HAS_INTERNET,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = arrayOf("android.permission.INTERNET"),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        assertEquals(
            VerificationFailureReason.PACKAGE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "com.evil.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        assertEquals(
            VerificationFailureReason.SIGNATURE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = emptyList(),
            )
        )

        assertEquals(
            VerificationFailureReason.MULTI_SIGNER_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest, wrongDigest),
            )
        )

        assertEquals(
            VerificationFailureReason.SIGNATURE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(wrongDigest),
            )
        )

        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 3L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.STANDARD,
                requestedPermissions = arrayOf("android.permission.INTERNET"),
                archiveVersionCode = 3L,
                installedVersionCode = 4L,
                isEditionSwitch = true,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
    }

    @Test
    fun receiverNonceValidationRejectsSpoofedAndMissing() {
        val expected = "0123456789abcdef0123456789abcdef"
        assertTrue(SuiteInstallResultReceiver.isValidNonce(expected, expected))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(expected, "fedcba98765432100123456789abcdef"))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(expected, expected.uppercase()))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(expected, "short"))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(expected, null))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(expected, ""))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(null, expected))
        assertFalse(SuiteInstallResultReceiver.isValidNonce("", ""))
    }

    @Test
    fun downloadUrlExtraEdgeCases() {
        val repo = "PharosNotes"
        val file = "app-notes-offline-release.apk"

        // RFC 3986 hostnames are case-insensitive; canonical uppercase matches after Locale.ROOT lowercasing
        assertTrue(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://GITHUB.COM/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
                isInitialHop = true,
                expectedRepo = repo,
                expectedFileName = file,
            )
        )
        assertTrue(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://OBJECTS.GITHUBUSERCONTENT.COM/github-production-release-asset/12345",
                isInitialHop = false,
            )
        )

        val extraHostileInitial = listOf(
            // Uppercase spoofing and Turkish dotted-I case-folding trap
            "https://GITHUB.COM.EVIL.COM/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://G\u0130THUB.COM/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://EVIL-GITHUB.COM/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            // Trailing dot host
            "https://github.com./team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            // Explicit default HTTPS port :443 rejected
            "https://github.com:443/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            "https://github.com:/team-ph4r0s/$repo/releases/download/v2.1.0/$file",
            // Backslash in path
            "https://github.com/team-ph4r0s/$repo/releases\\download/v2.1.0/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0%5C$file",
            // Null byte in tag or filename
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file%00.txt",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0%00/v2.1.0/$file",
            // Encoded double-dot traversal (lower and upper hex)
            "https://github.com/team-ph4r0s/$repo/releases/download/%2e%2e/$file",
            "https://github.com/team-ph4r0s/$repo/releases/download/%2E%2E/$file",
            // Double slash in path
            "https://github.com/team-ph4r0s/$repo/releases/download//v2.1.0/$file",
            // Filename mismatch variants on initial hop
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/app-notes-standard-release.apk",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/$file.sig",
            "https://github.com/team-ph4r0s/$repo/releases/download/v2.1.0/APP-NOTES-OFFLINE-RELEASE.APK",
        )
        for (url in extraHostileInitial) {
            assertFalse(
                "Expected rejection for initial URL: $url",
                SuiteDownloadClient.isAllowedDownloadUrl(url, isInitialHop = true, expectedRepo = repo, expectedFileName = file),
            )
        }

        val extraHostileRedirects = listOf(
            "https://raw.githubusercontent.com/team-ph4r0s/$repo/main/README.md",
            "https://evil.objects.githubusercontent.com/asset/123",
            "https://objects.githubusercontent.com./asset/123",
            "https://release-assets.githubusercontent.com./asset/123",
            "https://release-assets.githubusercontent.com:443/asset/123",
            "https://OBJECTS.GITHUBUSERCONTENT.COM.EVIL.COM/asset/123",
            "https://objects.githubusercontent.com/asset\\123",
            "https://objects.githubusercontent.com/asset%00/123",
            "https://objects.githubusercontent.com/asset/%2e%2e/secret",
            "https://objects.githubusercontent.com/asset/%2E%2E/secret",
            "https://objects.githubusercontent.com//asset/123",
        )
        for (url in extraHostileRedirects) {
            assertFalse(
                "Expected rejection for redirect URL: $url",
                SuiteDownloadClient.isAllowedDownloadUrl(url, isInitialHop = false),
            )
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBytesRejectsTruncatedUtf8Sequence() {
        val prefix = "$digestA  app-notes-offline-release.apk\n".toByteArray(Charsets.UTF_8)
        Sha256SumsParser.parseBytes(prefix + byteArrayOf(0xC3.toByte()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBytesRejectsDuplicateFilenameWithDifferentHash() {
        val raw = "$digestA  app-notes-offline-release.apk\n$digestB  app-notes-offline-release.apk\n"
        Sha256SumsParser.parseBytes(raw.toByteArray(Charsets.UTF_8))
    }

    @Test
    fun parseBytesNormalizesUppercaseHexToLowercase() {
        val raw = "$digestUpper  app-notes-standard-release.apk\r\n"
        val parsed = Sha256SumsParser.parseBytes(raw.toByteArray(Charsets.UTF_8))
        assertEquals(1, parsed.size)
        assertEquals(digestUpper.lowercase(), parsed["app-notes-standard-release.apk"])
    }

    @Test
    fun parseBytesAcceptsExact64KiBLimit() {
        val entryLine = "$digestA  app-notes-offline-release.apk\n".toByteArray(Charsets.UTF_8)
        val paddingLength = Sha256SumsParser.MAX_SUMS_BYTES - entryLine.size
        assertTrue(paddingLength > 0)
        val exactLimitBytes = entryLine + ByteArray(paddingLength) { '\n'.code.toByte() }
        assertEquals(Sha256SumsParser.MAX_SUMS_BYTES, exactLimitBytes.size)

        val parsed = Sha256SumsParser.parseBytes(exactLimitBytes)
        assertEquals(mapOf("app-notes-offline-release.apk" to digestA), parsed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun parseBytesRejects64KiBPlusOneByte() {
        val entryLine = "$digestA  app-notes-offline-release.apk\n".toByteArray(Charsets.UTF_8)
        val paddingLength = Sha256SumsParser.MAX_SUMS_BYTES - entryLine.size + 1
        val overLimitBytes = entryLine + ByteArray(paddingLength) { '\n'.code.toByte() }
        assertEquals(Sha256SumsParser.MAX_SUMS_BYTES + 1, overLimitBytes.size)

        Sha256SumsParser.parseBytes(overLimitBytes)
    }

    @Test
    fun archivePolicyAllowsEditionSwitchAtEqualVersionAndStandardWithInternet() {
        val officialDigest = hexToBytes(OFFICIAL_CERT_SHA256)

        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.STANDARD,
                requestedPermissions = arrayOf(
                    "android.permission.POST_NOTIFICATIONS",
                    "android.permission.INTERNET",
                ),
                archiveVersionCode = 5L,
                installedVersionCode = 5L,
                isEditionSwitch = true,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = arrayOf("android.permission.POST_NOTIFICATIONS"),
                archiveVersionCode = 5L,
                installedVersionCode = 5L,
                isEditionSwitch = true,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
    }

    @Test
    fun archivePolicyRejectsDowngradeOnSwitchMultiPermsOfflineAndSignerEdgeCases() {
        val officialDigest = hexToBytes(OFFICIAL_CERT_SHA256)
        val wrongDigest = officialDigest.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }

        // Downgrade v3 -> v2 rejected even on edition switch (both editions)
        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.STANDARD,
                requestedPermissions = arrayOf("android.permission.INTERNET"),
                archiveVersionCode = 2L,
                installedVersionCode = 3L,
                isEditionSwitch = true,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 2L,
                installedVersionCode = 3L,
                isEditionSwitch = true,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        // Offline APK declaring INTERNET alongside other permissions rejected
        assertEquals(
            VerificationFailureReason.OFFLINE_HAS_INTERNET,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = arrayOf(
                    "android.permission.POST_NOTIFICATIONS",
                    "android.permission.INTERNET",
                    "android.permission.RECORD_AUDIO",
                ),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )

        // Wrong signer digest length rejected (31 bytes and 33 bytes)
        assertEquals(
            VerificationFailureReason.SIGNATURE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest.copyOf(31)),
            )
        )
        assertEquals(
            VerificationFailureReason.SIGNATURE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest + byteArrayOf(0x00)),
            )
        )

        // Two signers rejected even when first (or both) match the official certificate
        assertEquals(
            VerificationFailureReason.MULTI_SIGNER_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest, wrongDigest),
            )
        )
        assertEquals(
            VerificationFailureReason.MULTI_SIGNER_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest, officialDigest.copyOf()),
            )
        )
    }

    @Test
    fun receiverRejectsNullConfirmIntentAndValidatesNonceBoundaries() {
        val validNonce = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
        assertTrue(SuiteInstallResultReceiver.isValidNonce(validNonce, validNonce))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(validNonce, "0".repeat(validNonce.length)))
        assertFalse(SuiteInstallResultReceiver.isValidNonce(validNonce, ""))
        assertFalse(SuiteInstallResultReceiver.isValidNonce("", validNonce))
        assertFalse(SuiteInstallResultReceiver.isSafeConfirmIntent(null))
    }

    @Test
    fun confirmIntentPolicyRejectsUnsafeComponentsFlagsAndSchemes() {
        val confirmInstall = "android.content.pm.action.CONFIRM_INSTALL"
        val confirmPermissions = "android.content.pm.action.CONFIRM_PERMISSIONS"

        assertTrue(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmInstall,
                dataScheme = "session",
                componentPackage = "com.android.packageinstaller",
                hasSelector = false,
                hasClipData = false,
                flags = 0,
            )
        )
        assertTrue(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmPermissions,
                dataScheme = "package",
                componentPackage = null,
                hasSelector = false,
                hasClipData = false,
                flags = Intent.FLAG_ACTIVITY_NEW_TASK,
            )
        )
        // Arbitrary component alone (no installer action) rejected
        assertFalse(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = "android.intent.action.VIEW",
                dataScheme = "package",
                componentPackage = "team.pharos.suite",
                hasSelector = false,
                hasClipData = false,
                flags = 0,
            )
        )
        // Untrusted component package even with installer action rejected
        assertFalse(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmInstall,
                dataScheme = "session",
                componentPackage = "com.evil.launcher",
                hasSelector = false,
                hasClipData = false,
                flags = 0,
            )
        )
        // Selector, clipData, URI grant flags, and disallowed scheme rejected
        assertFalse(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmInstall,
                dataScheme = "session",
                componentPackage = null,
                hasSelector = true,
                hasClipData = false,
                flags = 0,
            )
        )
        assertFalse(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmInstall,
                dataScheme = "session",
                componentPackage = null,
                hasSelector = false,
                hasClipData = true,
                flags = 0,
            )
        )
        assertFalse(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmInstall,
                dataScheme = "session",
                componentPackage = null,
                hasSelector = false,
                hasClipData = false,
                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        )
        assertFalse(
            SuiteInstallResultReceiver.evaluateConfirmIntentPolicy(
                action = confirmInstall,
                dataScheme = "content",
                componentPackage = null,
                hasSelector = false,
                hasClipData = false,
                flags = 0,
            )
        )
    }

    @Test
    fun streamWithDigestCheckCopiesValidPayloadAndAbortsOnMismatch() {
        val payload = "verified-apk-bytes-v2.1.0".toByteArray(Charsets.UTF_8)
        val digestHex = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val validOut = ByteArrayOutputStream()
        val copied = SuitePackageInstaller.streamWithDigestCheck(
            input = ByteArrayInputStream(payload),
            output = validOut,
            expectedSha256Hex = digestHex,
        )
        assertEquals(payload.size.toLong(), copied)
        assertArrayEquals(payload, validOut.toByteArray())

        val tampered = payload.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        var threwSecurity = false
        try {
            SuitePackageInstaller.streamWithDigestCheck(
                input = ByteArrayInputStream(tampered),
                output = ByteArrayOutputStream(),
                expectedSha256Hex = digestHex,
            )
        } catch (_: SecurityException) {
            threwSecurity = true
        }
        assertTrue("Expected SecurityException on tampered APK stream", threwSecurity)
    }

    @Test
    fun archivePolicyEnforcesNegativeVersionAndSameVersionWithoutSwitch() {
        val officialDigest = hexToBytes(OFFICIAL_CERT_SHA256)
        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = -1L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 5L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
    }

    @Test
    fun archivePolicyPinsArcaKeyIndependentlyFromPharosKey() {
        val pharosDigest = hexToBytes(OFFICIAL_CERT_SHA256)
        val arcaDigest = hexToBytes(ARCA_OFFICIAL_CERT_SHA256)

        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = ARCA_PACKAGE_ID,
                actualPackageId = ARCA_PACKAGE_ID,
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 1L,
                installedVersionCode = 0L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(arcaDigest),
                pinnedCertHex = ARCA_OFFICIAL_CERT_SHA256,
            )
        )

        assertEquals(
            VerificationFailureReason.SIGNATURE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = ARCA_PACKAGE_ID,
                actualPackageId = ARCA_PACKAGE_ID,
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 1L,
                installedVersionCode = 0L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(pharosDigest),
                pinnedCertHex = ARCA_OFFICIAL_CERT_SHA256,
            )
        )

        assertEquals(
            VerificationFailureReason.SIGNATURE_MISMATCH,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(arcaDigest),
                pinnedCertHex = OFFICIAL_CERT_SHA256,
            )
        )

        assertEquals(
            VerificationFailureReason.OFFLINE_HAS_INTERNET,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = ARCA_PACKAGE_ID,
                actualPackageId = ARCA_PACKAGE_ID,
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = arrayOf("android.permission.INTERNET"),
                archiveVersionCode = 1L,
                installedVersionCode = 0L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(arcaDigest),
                pinnedCertHex = ARCA_OFFICIAL_CERT_SHA256,
            )
        )
    }

    @Test
    fun parseRejectsTrailingSpacesLeadingSpacesBomAndMalformedArcaEntries() {
        val mixedCase = "AbCdEf0123456789".repeat(4)
        assertEquals(
            mapOf("arca-0.8.1.apk" to mixedCase.lowercase()),
            Sha256SumsParser.parse("$mixedCase  arca-0.8.1.apk\n"),
        )

        val malformedInputs = listOf(
            "$digestA  arca-0.8.1.apk ",
            "$digestA  arca-0.8.1.apk\t",
            " $digestA  arca-0.8.1.apk",
            "\uFEFF$digestA  arca-0.8.1.apk",
            "# comment\n$digestA  arca-0.8.1.apk",
            "$digestA  arca-0.8.1.apk extra",
            "$digestA  ",
            "  arca-0.8.1.apk",
            "$digestA  .",
            "$digestA  sub\\arca-0.8.1.apk",
            "${"0".repeat(65)}  arca-0.8.1.apk",
        )
        for (raw in malformedInputs) {
            assertThrowsIllegalArgument("Expected rejection for: $raw") {
                Sha256SumsParser.parse(raw)
            }
        }
    }

    @Test
    fun archivePolicyAcceptsUppercasePinnedHexAndRejectsInvalidPinnedHex() {
        val arcaDigest = hexToBytes(ARCA_OFFICIAL_CERT_SHA256)
        assertNull(
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = ARCA_PACKAGE_ID,
                actualPackageId = ARCA_PACKAGE_ID,
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 1L,
                installedVersionCode = 0L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(arcaDigest),
                pinnedCertHex = ARCA_OFFICIAL_CERT_SHA256.uppercase(),
            )
        )

        val badPins = listOf("", "deadbeef", ARCA_OFFICIAL_CERT_SHA256.drop(2), "${ARCA_OFFICIAL_CERT_SHA256}00", "z".repeat(64))
        for (badPin in badPins) {
            assertEquals(
                VerificationFailureReason.SIGNATURE_MISMATCH,
                ApkIntegrityVerifier.validateArchivePolicy(
                    expectedPackageId = ARCA_PACKAGE_ID,
                    actualPackageId = ARCA_PACKAGE_ID,
                    expectedEdition = AppEdition.OFFLINE,
                    requestedPermissions = emptyArray(),
                    archiveVersionCode = 1L,
                    installedVersionCode = 0L,
                    isEditionSwitch = false,
                    signerDigestsSha256 = listOf(arcaDigest),
                    pinnedCertHex = badPin,
                ),
            )
        }
    }

    @Test
    fun downloadUrlValidatesArcaReleaseAssetsAndRejectsCrossRepoMismatch() {
        assertTrue(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk",
                isInitialHop = true,
                expectedRepo = "arca",
                expectedFileName = "arca-0.8.1.apk",
            )
        )
        assertTrue(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk.sha256",
                isInitialHop = true,
                expectedRepo = "arca",
                expectedFileName = "arca-0.8.1.apk.sha256",
            )
        )
        assertFalse(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk",
                isInitialHop = true,
                expectedRepo = "PharosNotes",
                expectedFileName = "arca-0.8.1.apk",
            )
        )
        assertFalse(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/arca/releases/download/v0.8.1/arca-0.8.1.apk?token=1",
                isInitialHop = true,
                expectedRepo = "arca",
                expectedFileName = "arca-0.8.1.apk",
            )
        )
    }

    @Test
    fun streamWithDigestCheckRejectsMalformedExpectedHash() {
        val payload = "apk-bytes".toByteArray(Charsets.UTF_8)
        for (badHash in listOf("", "short", "z".repeat(64), "a".repeat(63), "a".repeat(65))) {
            assertThrowsIllegalArgument("Expected rejection for bad SHA-256: $badHash") {
                SuitePackageInstaller.streamWithDigestCheck(
                    input = ByteArrayInputStream(payload),
                    output = ByteArrayOutputStream(),
                    expectedSha256Hex = badHash,
                )
            }
        }
    }

    @Test
    fun installerAndReceiverEnforceCacheContainmentAndStrict128BitNonce() {
        val tempRoot = Files.createTempDirectory("suite_sec_test").toFile()
        try {
            val downloadDir = File(tempRoot, SuiteDownloadClient.DOWNLOAD_SUBDIR).apply { mkdirs() }
            val insideApk = File(downloadDir, "verified.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val outsideCacheApk = File(tempRoot, "outside.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val traversalApk = File(downloadDir, "../outside.apk")
            val siblingDir = File(tempRoot, "${SuiteDownloadClient.DOWNLOAD_SUBDIR}_evil").apply { mkdirs() }
            val siblingApk = File(siblingDir, "evil.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }

            assertTrue(SuitePackageInstaller.isContainedInDownloadDir(tempRoot, insideApk))
            assertFalse(SuitePackageInstaller.isContainedInDownloadDir(tempRoot, outsideCacheApk))
            assertFalse(SuitePackageInstaller.isContainedInDownloadDir(tempRoot, traversalApk))
            assertFalse(SuitePackageInstaller.isContainedInDownloadDir(tempRoot, siblingApk))

            assertTrue(SuiteInstallResultReceiver.isFileContainedInDir(downloadDir, insideApk))
            assertFalse(SuiteInstallResultReceiver.isFileContainedInDir(downloadDir, outsideCacheApk))
            assertFalse(SuiteInstallResultReceiver.isFileContainedInDir(downloadDir, traversalApk))
            assertFalse(SuiteInstallResultReceiver.isFileContainedInDir(downloadDir, siblingApk))

            assertFalse(SuiteInstallResultReceiver.isValidNonce("abc", "abc"))
            assertFalse(SuiteInstallResultReceiver.isValidNonce("a".repeat(31), "a".repeat(31)))
            assertFalse(SuiteInstallResultReceiver.isValidNonce("A".repeat(32), "A".repeat(32)))
            assertThrowsIllegalArgument("Expected rejection of non-128-bit nonce in registerSession") {
                SuiteInstallResultReceiver.registerSession(
                    sessionId = 99991,
                    packageId = "team.pharos.notes",
                    nonce = "too-short",
                    apkFile = insideApk,
                    allowedDir = downloadDir,
                )
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun archivePolicyRejectsZeroVersionAndOfflineAccessNetworkState() {
        val officialDigest = hexToBytes(OFFICIAL_CERT_SHA256)

        assertEquals(
            VerificationFailureReason.INVALID_ARCHIVE,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 0L,
                installedVersionCode = 0L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
        assertEquals(
            VerificationFailureReason.DOWNGRADE_REJECTED,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = emptyArray(),
                archiveVersionCode = 0L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
        assertEquals(
            VerificationFailureReason.OFFLINE_HAS_INTERNET,
            ApkIntegrityVerifier.validateArchivePolicy(
                expectedPackageId = "team.pharos.notes",
                actualPackageId = "team.pharos.notes",
                expectedEdition = AppEdition.OFFLINE,
                requestedPermissions = arrayOf(ApkIntegrityVerifier.ACCESS_NETWORK_STATE_PERMISSION),
                archiveVersionCode = 5L,
                installedVersionCode = 4L,
                isEditionSwitch = false,
                signerDigestsSha256 = listOf(officialDigest),
            )
        )
    }

    @Test
    fun downloadRedirectAndUiUrlValidatorsPinTeamPharosOrgStrictly() {
        val repo = "PharosNotes"
        val file = "app-notes-offline-release.apk"

        assertTrue(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/$repo/releases/download/v2.2.0/$file",
                isInitialHop = false,
                expectedRepo = repo,
                expectedFileName = file,
            )
        )
        assertFalse(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/other-org/evil/releases/download/v1.0.0/evil.apk",
                isInitialHop = false,
            )
        )
        assertFalse(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/OtherRepo/releases/download/v2.2.0/$file",
                isInitialHop = false,
                expectedRepo = repo,
                expectedFileName = file,
            )
        )
        assertFalse(
            SuiteDownloadClient.isAllowedDownloadUrl(
                rawUrl = "https://github.com/team-ph4r0s/$repo/releases/download/v2.2.0/$file?token=leak",
                isInitialHop = false,
                expectedRepo = repo,
                expectedFileName = file,
            )
        )

        assertEquals(
            "https://github.com/team-ph4r0s/PharosNotes/releases",
            validateGitHubOrgUrl("https://github.com/team-ph4r0s/PharosNotes/releases"),
        )
        assertEquals(SupportLinks.DONATION_URL, validateAboutUrl(SupportLinks.DONATION_URL))
        assertEquals(SupportLinks.ORG_URL, validateAboutUrl(SupportLinks.ORG_URL))

        val hostileOrgUrls = listOf(
            "http://github.com/team-ph4r0s/PharosNotes/releases",
            "https://github.com./team-ph4r0s/PharosNotes/releases",
            "https://github.com/team-ph4r0s/",
            "https://github.com/other-org/PharosNotes/releases",
            "https://github.com/team-ph4r0s/PharosNotes/releases?next=https://evil.example",
            "https://github.com/team-ph4r0s/PharosNotes/releases#frag",
            "https://github.com/team-ph4r0s/PharosNotes/releases%0aX-Inject:1",
            "https://evil@github.com/team-ph4r0s/PharosNotes/releases",
            "https://github.com:8443/team-ph4r0s/PharosNotes/releases",
            "https://github.com/team-ph4r0s/PharosNotes/releases\u202E",
        )
        for (url in hostileOrgUrls) {
            assertNull("Expected validateGitHubOrgUrl to reject: $url", validateGitHubOrgUrl(url))
            assertFalse("Expected detailIsAllowedReleaseUrl to reject: $url", detailIsAllowedReleaseUrl(url))
        }
        assertTrue(detailIsAllowedReleaseUrl("https://github.com/team-ph4r0s/PharosNotes/releases/tag/v2.2.0"))
    }

    private fun assertThrowsIllegalArgument(message: String, block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(message, threw)
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
