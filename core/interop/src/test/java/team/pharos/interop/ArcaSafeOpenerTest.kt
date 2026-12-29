package team.pharos.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.util.Locale

class ArcaSafeOpenerTest {

    private fun officialDigestCopy(): ByteArray =
        ArcaSafeOpener.decodeHexBytes(ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256)

    @Test
    fun verifyOfficialArcaSignerAcceptsOnlyExactSingleOfficialDigest() {
        val official = officialDigestCopy()
        assertEquals(32, official.size)
        assertTrue(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(official)))

        val wrong = officialDigestCopy().apply { this[0] = (this[0].toInt() xor 0x01).toByte() }
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(wrong)))

        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(emptyList()))

        val other = ByteArray(32) { 0x42.toByte() }
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(officialDigestCopy(), other)))
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(officialDigestCopy(), officialDigestCopy())))

        val truncated = officialDigestCopy().copyOf(31)
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(truncated)))

        val extended = officialDigestCopy().copyOf(33)
        assertFalse(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(extended)))
    }

    @Test
    fun signerFingerprintConstantsAreValidAndConsistent() {
        val hex = ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256
        assertEquals(64, hex.length)
        assertTrue(hex.all { it in '0'..'9' || it in 'a'..'f' })

        val formatted = ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
        assertEquals(95, formatted.length)
        assertEquals(hex.uppercase(Locale.ROOT), formatted.replace(":", ""))
        assertEquals(32, formatted.split(':').size)
        assertTrue(formatted.split(':').all { it.length == 2 && it.all { ch -> ch in '0'..'9' || ch in 'A'..'F' } })
    }

    @Test
    fun deepLinkAndReleasesUrlConstantsSatisfyInvariants() {
        assertEquals("org.arca.viewer", ArcaSafeOpener.ARCA_PACKAGE_ID)
        assertEquals("arca", ArcaSafeOpener.ARCA_APP_ID)

        val deepLink = URI(ArcaSafeOpener.SUITE_APP_DEEP_LINK_ARCA)
        assertEquals(PharosSuiteApps.SUITE.deepLinkScheme, deepLink.scheme)
        assertEquals("app", deepLink.host)
        assertEquals("/${ArcaSafeOpener.ARCA_APP_ID}", deepLink.rawPath)
        assertNull(deepLink.rawQuery)
        assertNull(deepLink.rawFragment)

        val releases = URI(ArcaSafeOpener.ARCA_GITHUB_RELEASES_URL)
        assertEquals("https", releases.scheme)
        assertEquals("github.com", releases.host)
        assertEquals("/team-ph4r0s/arca/releases", releases.rawPath)
        assertNull(releases.rawUserInfo)
        assertEquals(-1, releases.port)
        assertNull(releases.rawQuery)
        assertNull(releases.rawFragment)
    }

    @Test
    fun metadataSanitizersRejectInvalidMimeAndStripBidiFromDisplayName() {
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType(null))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("   \u202E\u0000  "))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("application/pdf\r\n\u200B"))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("text/plain\u202Eevil"))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("a/".repeat(100)))
        assertEquals("application/pdf", ArcaSafeOpener.sanitizeMimeType("application/pdf; charset=utf-8"))

        assertNull(ArcaSafeOpener.sanitizeDisplayName(null))
        assertNull(ArcaSafeOpener.sanitizeDisplayName("  \u202E\uFEFF\n "))
        assertEquals("report.pdf", ArcaSafeOpener.sanitizeDisplayName("report\u202E.pdf\u0007"))
        assertEquals(256, ArcaSafeOpener.sanitizeDisplayName("x".repeat(400))?.length)
    }

    @Test
    fun metadataSanitizersHandleAdversarialBidiCrlfSurrogateAndHexCases() {
        val bidiAndControls = "\u061C\u200B\u200C\u200D\u200E\u200F\u2028\u2029\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069\uFEFF\u0000\u001B\u007F\r\n\t"
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType(""))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType(bidiAndControls))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("  image/png$bidiAndControls  "))
        assertEquals("image/png", ArcaSafeOpener.sanitizeMimeType("  image/png  "))

        val mimeWithSurrogateBoundary = "a".repeat(127) + "\uD835\uDC00z"
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType(mimeWithSurrogateBoundary))

        assertNull(ArcaSafeOpener.sanitizeDisplayName(""))
        assertNull(ArcaSafeOpener.sanitizeDisplayName(bidiAndControls))
        assertEquals("invoice.pdf", ArcaSafeOpener.sanitizeDisplayName("${bidiAndControls}invoice.pdf$bidiAndControls"))

        val nameWithSurrogateBoundary = "n".repeat(255) + "\uD835\uDC00z"
        val truncatedName = ArcaSafeOpener.sanitizeDisplayName(nameWithSurrogateBoundary)
        assertEquals(255, truncatedName?.length)
        assertFalse(Character.isHighSurrogate(truncatedName!!.last()))

        val nameWithTrailingSpaceAfterCap = "a".repeat(255) + " b"
        assertEquals("a".repeat(255), ArcaSafeOpener.sanitizeDisplayName(nameWithTrailingSpaceAfterCap))

        assertThrowsIllegalArgument { ArcaSafeOpener.decodeHexBytes("abc") }
        assertThrowsIllegalArgument { ArcaSafeOpener.decodeHexBytes("zz") }
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }
}
