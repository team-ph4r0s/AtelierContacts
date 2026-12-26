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

        val dtmf = PharosInteropRouter.buildDialNumberLink("*100#,123;")
        assertEquals(PharosDeepLink.DialNumber(phone = "*100#,123;"), dtmf)
        assertEquals(dtmf, PharosDeepLinkParser.parse(PharosDeepLinkParser.toUnifiedUri(dtmf!!)))

        val bounded = PharosInteropRouter.buildDialNumberLink("9".repeat(MAX_PARAM_LENGTH + 20))
        assertEquals(MAX_PARAM_LENGTH, bounded?.phone?.length)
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

        val blankRoot = PharosInteropRouter.buildOpenFilesPathLink("  \n\u0000  ")
        assertEquals(PharosDeepLink.OpenFilesPath(relativePath = null), blankRoot)

        val valid = PharosInteropRouter.buildOpenFilesPathLink("  Documents/2026/report.pdf\u0000  ")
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
            "docs/CON.txt"
        )
        for (bad in rejectedPaths) {
            assertNull("Expected rejection for '$bad'", PharosInteropRouter.buildOpenFilesPathLink(bad))
        }
    }
}
