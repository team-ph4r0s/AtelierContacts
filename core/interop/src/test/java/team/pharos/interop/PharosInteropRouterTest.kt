package team.pharos.interop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PharosInteropRouterTest {

    @Test
    fun createCalendarEventSanitizesBoundsAndRoundTripsUri() {
        val link = PharosInteropRouter.buildCreateCalendarEventLink(
            title = "  Team\nSync\u0000Review\u007F  ",
            epochDay = 20_500L
        )
        assertEquals("TeamSyncReview", link.title)
        assertEquals(20_500L, link.epochDay)

        val unified = PharosDeepLinkParser.toUnifiedUri(link)
        val appUri = PharosDeepLinkParser.toAppUri(link)
        assertTrue(unified.startsWith("pharos://calendar/new?"))
        assertTrue(appUri.startsWith("pharos-calendar://new?"))
        assertEquals(link, PharosDeepLinkParser.parse(unified))
        assertEquals(link, PharosDeepLinkParser.parse(appUri))

        val blankTitle = PharosInteropRouter.buildCreateCalendarEventLink(
            title = "  \u0000\t\n ",
            epochDay = null
        )
        assertNull(blankTitle.title)
        assertNull(blankTitle.epochDay)
        assertEquals(blankTitle, PharosDeepLinkParser.parse(PharosDeepLinkParser.toUnifiedUri(blankTitle)))

        val bounded = PharosInteropRouter.buildCreateCalendarEventLink(
            title = "a".repeat(MAX_PARAM_LENGTH + 40),
            epochDay = 0L
        )
        assertEquals(MAX_PARAM_LENGTH, bounded.title?.length)

        val cyrillicTooLongForUri = PharosInteropRouter.buildCreateCalendarEventLink(
            title = "Я".repeat(120),
            epochDay = 20_500L
        )
        assertEquals(120, cyrillicTooLongForUri.title?.length)
        try {
            PharosDeepLinkParser.toUnifiedUri(cyrillicTooLongForUri)
            fail("Expected IllegalArgumentException when encoded URI exceeds MAX_URI_LENGTH")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun openOrCreateContactPrefersNonBlankRefAndSanitizesFields() {
        val openLink = PharosInteropRouter.buildOpenOrCreateContactLink(
            contactRef = "  lookup\n-42\u0000  ",
            name = "Ignored Name",
            phone = "+79990001122"
        )
        assertEquals(PharosDeepLink.OpenContact(contactLookupOrId = "lookup-42"), openLink)
        val openUnified = PharosDeepLinkParser.toUnifiedUri(openLink)
        assertTrue(openUnified.startsWith("pharos://contacts/open?"))
        assertEquals(openLink, PharosDeepLinkParser.parse(openUnified))
        assertEquals(openLink, PharosDeepLinkParser.parse(PharosDeepLinkParser.toAppUri(openLink)))

        val createLink = PharosInteropRouter.buildOpenOrCreateContactLink(
            contactRef = "  \t\u0000  ",
            name = "  Alice\nSmith\u007F  ",
            phone = "  +7 (999) 123-45-67\u0000  "
        )
        assertEquals(
            PharosDeepLink.CreateContact(
                phone = "+7 (999) 123-45-67",
                name = "AliceSmith"
            ),
            createLink
        )
        val createUnified = PharosDeepLinkParser.toUnifiedUri(createLink)
        assertTrue(createUnified.startsWith("pharos://contacts/new?"))
        assertEquals(createLink, PharosDeepLinkParser.parse(createUnified))
        assertEquals(createLink, PharosDeepLinkParser.parse(PharosDeepLinkParser.toAppUri(createLink)))

        val boundedCreate = PharosInteropRouter.buildOpenOrCreateContactLink(
            contactRef = null,
            name = "n".repeat(MAX_PARAM_LENGTH + 25),
            phone = "1".repeat(MAX_PARAM_LENGTH + 25)
        ) as PharosDeepLink.CreateContact
        assertEquals(MAX_PARAM_LENGTH, boundedCreate.name?.length)
        assertEquals(MAX_PARAM_LENGTH, boundedCreate.phone?.length)
    }

    @Test
    fun dialNumberSanitizesRejectsBlankAndRoundTripsUri() {
        assertNull(PharosInteropRouter.buildDialNumberLink(""))
        assertNull(PharosInteropRouter.buildDialNumberLink("   \t\n\u0000  "))

        val international = PharosInteropRouter.buildDialNumberLink("  +79991234567\u0000\n ")
        assertEquals(PharosDeepLink.DialNumber(phone = "+79991234567"), international)
        val unified = PharosDeepLinkParser.toUnifiedUri(international!!)
        assertTrue(unified.startsWith("pharos://dialer/dial?phone=%2B79991234567"))
        assertEquals(international, PharosDeepLinkParser.parse(unified))
        assertEquals(international, PharosDeepLinkParser.parse(PharosDeepLinkParser.toAppUri(international)))

        val mmiStripped = PharosInteropRouter.buildDialNumberLink("*100#,123;")
        assertEquals(PharosDeepLink.DialNumber(phone = "100123"), mmiStripped)
        assertEquals(mmiStripped, PharosDeepLinkParser.parse(PharosDeepLinkParser.toUnifiedUri(mmiStripped!!)))

        assertNull(PharosInteropRouter.buildDialNumberLink("*#*#,;"))
        assertEquals(
            PharosDeepLink.DialNumber(phone = "21+15550001234"),
            PharosDeepLinkParser.parse("pharos://dialer/dial?phone=*21*%2B15550001234%23")
        )
        assertNull(PharosDeepLinkParser.parse("pharos://dialer/dial?phone=*#*#"))
        assertNull(PharosDeepLinkParser.parse("pharos://dialer/dial?phone=,;"))

        val bounded = PharosInteropRouter.buildDialNumberLink("9".repeat(MAX_PARAM_LENGTH + 20))
        assertEquals(MAX_PARAM_LENGTH, bounded?.phone?.length)
    }

    @Test
    fun parserRejectsBidiZeroWidthAndC1ControlChars() {
        val adversarialUris = listOf(
            "pharos://files/browse?path=invoice%E2%80%AEtxt.apk",
            "pharos://notes/new?title=hi%E2%80%8Bworld",
            "pharos://notes/new?title=hi%EF%BB%BFworld",
            "pharos://contacts/new?name=a%C2%85b",
            "pharos://contacts/new?name=a%C2%9Bb",
            "pharos://messages/compose?body=a%E2%81%A6b%E2%81%A9",
            "pharos://dialer/dial?phone=123%E2%80%8E456",
            "pharos://notes/new?title=a\u2028b",
            "pharos://notes/new?title=a\u2067b",
            "pharos://notes/new?title=a\u061Cb"
        )
        for (uri in adversarialUris) {
            assertNull("Expected rejection for '$uri'", PharosDeepLinkParser.parse(uri))
        }

        val dirty = "\u0080\u009F\u061C\u200B\u200F\u202A\u202E\u2066\u2069\uFEFF"
        assertNull(PharosDeepLinkParser.sanitizeBoundedParam("  $dirty  "))
        assertEquals("safe-text", PharosDeepLinkParser.sanitizeBoundedParam("safe${dirty}-text"))
        assertNull(PharosInteropRouter.buildOpenFilesPathLink("invoice\u202Etxt.apk"))
    }

    @Test
    fun smsBuildersSanitizeBidiC1AndBoundOversizedFields() {
        val cleanedThread = PharosInteropRouter.buildOpenSmsThreadLink("  +7999\u202E0001\u0085\u200B  ")
        assertEquals(PharosDeepLink.OpenSmsThread(phoneOrThreadId = "+79990001"), cleanedThread)

        val boundedThread = PharosInteropRouter.buildOpenSmsThreadLink("x".repeat(MAX_PARAM_LENGTH + 50))
        assertEquals(MAX_PARAM_LENGTH, boundedThread.phoneOrThreadId?.length)
        assertNull(PharosInteropRouter.buildOpenSmsThreadLink(" \u202E\u0085\uFEFF ").phoneOrThreadId)

        val oversizedCompose = PharosInteropRouter.buildComposeSmsLink(
            phone = "+7\u202E999" + "1".repeat(MAX_PARAM_LENGTH),
            body = "Я".repeat(200) + "\u200B\u009B"
        )
        assertEquals(MAX_PARAM_LENGTH, oversizedCompose.phone?.length)
        assertEquals(200, oversizedCompose.body?.length)
        assertTrue(oversizedCompose.phone?.none(PharosDeepLinkParser::isUnsafeControlOrBidiChar) == true)
        assertTrue(oversizedCompose.body?.none(PharosDeepLinkParser::isUnsafeControlOrBidiChar) == true)

        try {
            PharosDeepLinkParser.toUnifiedUri(oversizedCompose)
            fail("Expected IllegalArgumentException when encoded SMS URI exceeds MAX_URI_LENGTH")
        } catch (_: IllegalArgumentException) {
            // Expected; fallback still receives sanitized, bounded link fields.
        }

        val onlyUnsafe = PharosInteropRouter.buildComposeSmsLink(phone = "\u200B\u0085", body = "\u202A\u2069")
        assertNull(onlyUnsafe.phone)
        assertNull(onlyUnsafe.body)
    }

    @Test
    fun openClockTabDefaultsBlankSanitizesAndRoundTripsUri() {
        val defaultLink = PharosInteropRouter.buildOpenClockTabLink()
        assertEquals(PharosDeepLink.OpenClockTab(tab = "alarms"), defaultLink)
        assertEquals(defaultLink, PharosDeepLinkParser.parse(PharosDeepLinkParser.toUnifiedUri(defaultLink)))

        val blankFallback = PharosInteropRouter.buildOpenClockTabLink("  \u0000\n  ")
        assertEquals(PharosDeepLink.OpenClockTab(tab = "alarms"), blankFallback)

        val timers = PharosInteropRouter.buildOpenClockTabLink("  timers\u007F  ")
        assertEquals(PharosDeepLink.OpenClockTab(tab = "timers"), timers)
        val unified = PharosDeepLinkParser.toUnifiedUri(timers)
        assertTrue(unified.startsWith("pharos://clock/tab?name=timers"))
        assertEquals(timers, PharosDeepLinkParser.parse(unified))
        assertEquals(timers, PharosDeepLinkParser.parse(PharosDeepLinkParser.toAppUri(timers)))

        val bounded = PharosInteropRouter.buildOpenClockTabLink("t".repeat(MAX_PARAM_LENGTH + 10))
        assertEquals(MAX_PARAM_LENGTH, bounded.tab.length)
    }

    @Test
    fun openFilesPathAllowsSafePathsAndRootAndRejectsTraversal() {
        val root = PharosInteropRouter.buildOpenFilesPathLink(null)
        assertEquals(PharosDeepLink.OpenFilesPath(relativePath = null), root)
        assertEquals(root, PharosDeepLinkParser.parse(PharosDeepLinkParser.toUnifiedUri(root!!)))

        val blankRoot = PharosInteropRouter.buildOpenFilesPathLink("   ")
        assertEquals(PharosDeepLink.OpenFilesPath(relativePath = null), blankRoot)

        val valid = PharosInteropRouter.buildOpenFilesPathLink("  Documents/2026/report.pdf  ")
        assertEquals(PharosDeepLink.OpenFilesPath(relativePath = "Documents/2026/report.pdf"), valid)
        val unified = PharosDeepLinkParser.toUnifiedUri(valid!!)
        assertTrue(unified.startsWith("pharos://files/browse?path="))
        assertEquals(valid, PharosDeepLinkParser.parse(unified))
        assertEquals(valid, PharosDeepLinkParser.parse(PharosDeepLinkParser.toAppUri(valid)))

        val rejectedPaths = listOf(
            "../secret",
            "docs/../../secret",
            "/etc/passwd",
            "docs\\secret",
            "C:secret",
            "docs/CON.txt",
            "  \n\u0000  ",
            "Documents/2026/report.pdf\u0000"
        )
        for (bad in rejectedPaths) {
            assertNull("Expected rejection for '$bad'", PharosInteropRouter.buildOpenFilesPathLink(bad))
        }
    }
}
