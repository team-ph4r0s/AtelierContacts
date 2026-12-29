package team.pharos.interop

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class InteropWave20QaTest {

    private fun assertIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for: $label")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private fun buildRawContainerWithMeta(
        suiteVersion: String = "1.0.0",
        appId: String? = null
    ): ByteArray {
        val magic = PharosSuiteBackupCodec.MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
        val versionBytes = suiteVersion.toByteArray(Charsets.UTF_8)
        val appIdBytes = appId?.toByteArray(Charsets.UTF_8)
        val payload = "ok".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(payload)
        val moduleSize = if (appIdBytes != null) 2 + appIdBytes.size + 4 + 4 + digest.size + payload.size else 0
        val total = magic.size + 2 + 2 + 8 + 2 + versionBytes.size + 4 + moduleSize
        val buf = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        buf.put(magic)
        buf.putShort(PharosSuiteBackupCodec.FORMAT_VERSION.toShort())
        buf.putShort(0)
        buf.putLong(1_735_000_000_000L)
        buf.putShort(versionBytes.size.toShort())
        buf.put(versionBytes)
        buf.putInt(if (appIdBytes != null) 1 else 0)
        if (appIdBytes != null) {
            buf.putShort(appIdBytes.size.toShort())
            buf.put(appIdBytes)
            buf.putInt(1)
            buf.putInt(payload.size)
            buf.put(digest)
            buf.put(payload)
        }
        return buf.array()
    }

    @Test
    fun nullGuardsAcrossParserSuiteAppsRouterAndArcaHelpers() {
        assertNull(PharosDeepLinkParser.parse(null))
        assertNull(PharosDeepLinkParser.sanitizeBoundedParam(null))
        assertNull(PharosDeepLinkParser.sanitizeDialablePhone(null))

        assertNull(PharosSuiteApps.byId(null))
        assertNull(PharosSuiteApps.byId(""))
        assertNull(PharosSuiteApps.byId("suite"))
        assertNull(PharosSuiteApps.byPackageId(null))
        assertNull(PharosSuiteApps.byPackageId(""))
        assertNull(PharosSuiteApps.byPackageId(PharosSuiteApps.SUITE.packageId))

        assertEquals(PharosSuiteApps.SUITE, PharosSuiteApps.byIdWithHub("suite"))
        assertEquals(PharosSuiteApps.SUITE, PharosSuiteApps.byPackageIdWithHub("team.pharos.suite"))
        assertEquals(PharosSuiteApps.SUITE, PharosSuiteApps.byScheme("pharos-suite"))
        assertEquals(PharosSuiteApps.NOTES, PharosSuiteApps.byScheme("pharos-notes"))
        assertNull(PharosSuiteApps.byIdWithHub(null))
        assertNull(PharosSuiteApps.byPackageIdWithHub(null))
        assertNull(PharosSuiteApps.byScheme(null))
        assertNull(PharosSuiteApps.byScheme("https"))

        assertNull(PharosInteropRouter.buildDialNumberLink(null))
        assertEquals(
            PharosDeepLink.OpenClockTab(tab = "alarms"),
            PharosInteropRouter.buildOpenClockTabLink(null)
        )
        assertEquals(
            PharosDeepLink.OpenSuiteApp(appId = null),
            PharosInteropRouter.buildOpenSuiteAppLink(null)
        )
        assertEquals(
            PharosDeepLink.OpenFilesPath(relativePath = null),
            PharosInteropRouter.buildOpenFilesPathLink(null)
        )

        assertFalse(ArcaSafeOpener.isValidArcaContentUri(null, "team.pharos.files", "content://team.pharos.files/a"))
        assertFalse(ArcaSafeOpener.isValidArcaContentUri("content", null, "content://team.pharos.files/a"))
        assertFalse(ArcaSafeOpener.isValidArcaContentUri("content", "team.pharos.files", null))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType(null))
        assertNull(ArcaSafeOpener.sanitizeDisplayName(null))
    }

    @Test
    fun schemeAndAuthorityRejectNonAsciiUnicodeCaseFoldingUserInfoAndPort() {
        val rejected = listOf(
            // Kelvin sign U+212A folds to 'k' under Locale.ROOT and must be rejected.
            "pharos://cloc\u212A/tab?name=timers",
            "pharos-cloc\u212A://tab?name=timers",
            "pharos-suite://app/arc\u212A",
            // Cyrillic homograph 'o' (U+043E) in host or scheme.
            "phar\u043Es://contacts/open?id=1",
            "pharos://c\u043Entacts/open?id=1",
            "pharos://notes/\u043Epen?uid=1",
            // Userinfo and port spoofing in authority.
            "pharos://user@contacts/open?id=1",
            "pharos://contacts:8080/open?id=1",
            "pharos://contacts@evil.example/open?id=1",
            // Disallowed schemes.
            "javascript://notes/new?title=x",
            "content://contacts/open?id=1",
            "file://files/browse?path=docs",
            "1pharos://contacts/open?id=1",
            "pharos_notes://new?title=x"
        )
        for (uri in rejected) {
            assertNull("Expected rejection for '$uri'", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun percentDecoderRejectsMalformedOverlongSurrogateAndTruncatedUtf8() {
        val malformed = listOf(
            // Overlong UTF-8 encodings for '/' and NUL.
            "pharos://files/browse?path=docs%C0%AFfile.txt",
            "pharos://files/browse?path=docs%E0%80%AFfile.txt",
            "pharos://files/browse?path=docs%F0%80%80%AFfile.txt",
            "pharos://notes/new?title=%C0%80",
            // CESU-8 / UTF-8 encoded surrogates (U+D800, U+DFFF).
            "pharos://notes/new?title=%ED%A0%80",
            "pharos://notes/new?title=%ED%BF%BF",
            // Code point above U+10FFFF.
            "pharos://notes/new?title=%F4%90%80%80",
            // Truncated multi-byte UTF-8 and lone continuation byte.
            "pharos://notes/new?title=%D0",
            "pharos://notes/new?title=%E2%80",
            "pharos://notes/new?title=%F0%9D%90",
            "pharos://notes/new?title=%80",
            // Invalid hex digits and incomplete escapes in key or value.
            "pharos://notes/new?titl%ZZ=ok",
            "pharos://notes/new?title=%2G",
            "pharos://notes/new?title=%-1",
            "pharos://notes/new?title=abc%2",
            "pharos://notes/new?title=abc%"
        )
        for (uri in malformed) {
            assertNull("Expected rejection for malformed percent-encoding '$uri'", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun rawAndMixedLoneSurrogatesRejectedInParseAndEncode() {
        val loneHigh = "\uD800"
        val loneLow = "\uDC00"
        val splitPair = "\uD835%20\uDC00"

        val invalidUris = listOf(
            "pharos://notes/new?title=$loneHigh",
            "pharos://notes/new?title=$loneLow",
            "pharos://notes/new?title=prefix${loneHigh}suffix",
            "pharos://notes/new?title=$loneHigh%20ok",
            "pharos://notes/new?title=$splitPair",
            "pharos://contacts/open?id=$loneLow"
        )
        for (uri in invalidUris) {
            assertNull("Expected rejection for lone surrogate URI '$uri'", PharosDeepLinkParser.parse(uri))
        }

        assertIllegalArgument("toUnifiedUri with lone high surrogate") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.CreateNote(title = "note$loneHigh"))
        }
        assertIllegalArgument("toAppUri with lone low surrogate") {
            PharosDeepLinkParser.toAppUri(PharosDeepLink.CreateNote(body = "${loneLow}body"))
        }

        // Valid supplementary plane surrogate pair (U+1D400, non-emoji mathematical bold A) round-trips cleanly.
        val validPairLink = PharosDeepLink.CreateNote(title = "Math \uD835\uDC00 Note")
        val unified = PharosDeepLinkParser.toUnifiedUri(validPairLink)
        val appUri = PharosDeepLinkParser.toAppUri(validPairLink)
        assertTrue(unified.contains("%F0%9D%90%80"))
        assertEquals(validPairLink, PharosDeepLinkParser.parse(unified))
        assertEquals(validPairLink, PharosDeepLinkParser.parse(appUri))
    }

    @Test
    fun sanitizersStripLoneSurrogatesPreventSmugglingAndTruncatePairsSafely() {
        // Lone surrogates are stripped cleanly without fusing across removed control/bidi chars.
        assertEquals("clean", PharosDeepLinkParser.sanitizeBoundedParam("cl\uD800ea\uDC00n"))
        assertNull(PharosDeepLinkParser.sanitizeBoundedParam("\uD835\u0000\uDC00"))
        assertNull(PharosDeepLinkParser.sanitizeBoundedParam("\uD835\u202E\uDC00"))
        assertNull(PharosDeepLinkParser.sanitizeDialablePhone("\uD835\u0000\uDC00*#"))
        assertEquals("+15550100100", PharosDeepLinkParser.sanitizeDialablePhone("\uD800+15550100100\uDC00"))

        assertEquals("doc.pdf", ArcaSafeOpener.sanitizeDisplayName("doc\uD800.pdf\uDC00"))
        assertNull(ArcaSafeOpener.sanitizeDisplayName("\uD835\u202E\uDC00"))

        // Valid pair preserved inside limit, truncated safely at exact MAX_PARAM_LENGTH boundary.
        val validPair = "\uD835\uDC00"
        val atBoundary = "a".repeat(MAX_PARAM_LENGTH - 1) + validPair + "z"
        val clamped = PharosDeepLinkParser.sanitizeBoundedParam(atBoundary)
        assertEquals(MAX_PARAM_LENGTH - 1, clamped?.length)
        assertFalse(PharosDeepLinkParser.hasLoneSurrogate(clamped!!))

        val exactPairs = validPair.repeat(MAX_PARAM_LENGTH / 2)
        assertEquals(MAX_PARAM_LENGTH, exactPairs.length)
        assertEquals(exactPairs, PharosDeepLinkParser.sanitizeBoundedParam(exactPairs))

        val oneOverWithPairs = "x" + exactPairs
        val clampedPairs = PharosDeepLinkParser.sanitizeBoundedParam(oneOverWithPairs)
        assertEquals(MAX_PARAM_LENGTH - 1, clampedPairs?.length)
        assertFalse(PharosDeepLinkParser.hasLoneSurrogate(clampedPairs!!))
    }

    @Test
    fun queryValidationEnforcesParamLengthCountBlankAndEncodedDuplicateKeys() {
        // Encoded duplicate keys and empty-value duplicates must be rejected.
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=a&%74itle=b"))
        assertNull(PharosDeepLinkParser.parse("pharos://contacts/open?id=&id=42"))
        assertNull(PharosDeepLinkParser.parse("pharos://contacts/open?id=42&id=42"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/open?foo=1&%66oo=2"))

        // Whitespace-only query key must be rejected.
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?%20=abc"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?%20%20=abc"))

        // Query parameter count exceeding cap (33 distinct params within 512 chars) must be rejected.
        val thirtyTwoParams = (1..32).joinToString("&") { "k$it=1" }
        val uriAt32 = "pharos://notes/open?$thirtyTwoParams"
        assertTrue(uriAt32.length <= MAX_URI_LENGTH)
        assertEquals(PharosDeepLink.OpenNote(), PharosDeepLinkParser.parse(uriAt32))

        val thirtyThreeParams = (1..33).joinToString("&") { "k$it=1" }
        val uriAt33 = "pharos://notes/open?$thirtyThreeParams"
        assertTrue(uriAt33.length <= MAX_URI_LENGTH)
        assertNull(PharosDeepLinkParser.parse(uriAt33))

        // Clock tab whitespace-only name falls back to default "alarms".
        assertEquals(
            PharosDeepLink.OpenClockTab(tab = "alarms"),
            PharosDeepLinkParser.parse("pharos://clock/tab?name=%20%20")
        )
        assertEquals(
            PharosDeepLink.OpenClockTab(tab = "timers"),
            PharosDeepLinkParser.parse("pharos://clock/tab?name=%20timers%20")
        )
    }

    @Test
    fun toUnifiedUriAndToAppUriEnforceParamBoundsControlCharsAndSafePaths() {
        // Parameter > MAX_PARAM_LENGTH must be rejected even if total URI <= MAX_URI_LENGTH.
        val overParam = "a".repeat(MAX_PARAM_LENGTH + 1)
        assertIllegalArgument("toUnifiedUri param > MAX_PARAM_LENGTH") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.CreateNote(title = overParam))
        }
        assertIllegalArgument("toAppUri param > MAX_PARAM_LENGTH") {
            PharosDeepLinkParser.toAppUri(PharosDeepLink.CreateNote(title = overParam))
        }

        // Control and bidi chars must be rejected on emit so emitted URIs always parse cleanly.
        assertIllegalArgument("toUnifiedUri newline control char") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.CreateNote(title = "line1\nline2"))
        }
        assertIllegalArgument("toAppUri bidi override char") {
            PharosDeepLinkParser.toAppUri(PharosDeepLink.CreateContact(name = "user\u202Ename"))
        }

        // Unsafe file paths and non-dialable phone strings must be rejected on emit.
        assertIllegalArgument("toUnifiedUri traversal path") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.OpenFilesPath(relativePath = "../secret"))
        }
        assertIllegalArgument("toAppUri reserved Windows filename") {
            PharosDeepLinkParser.toAppUri(PharosDeepLink.OpenFilesPath(relativePath = "docs/CON.txt"))
        }
        assertIllegalArgument("toUnifiedUri empty dial number") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.DialNumber(phone = "*#*#"))
        }
    }

    @Test
    fun cyrillicUtf8RoundTripsAcrossAllCrossAppDeepLinksAndEnforcesUriCap() {
        val links = listOf(
            PharosDeepLink.OpenContact(contactLookupOrId = "контакт-101"),
            PharosDeepLink.CreateContact(phone = "+79005550100", name = "Тестовый Контакт"),
            PharosDeepLink.DialNumber(phone = "+79005550100"),
            PharosDeepLink.OpenRecordings(filterPhone = "+79005550100"),
            PharosDeepLink.OpenSmsThread(phoneOrThreadId = "+79005550100"),
            PharosDeepLink.ComposeSms(phone = "+79005550100", body = "Привет, встреча в 18:00"),
            PharosDeepLink.OpenNote(noteUid = "заметка-42", title = "Список дел"),
            PharosDeepLink.CreateNote(
                title = "Итоги недели",
                body = "Проверить заметки и календарь",
                tags = "работа,личное",
                label = "Важное",
                contactRef = "контакт-101"
            ),
            PharosDeepLink.OpenCalendarDate(epochDay = 20_800L),
            PharosDeepLink.CreateCalendarEvent(title = "Созвон по плану", epochDay = 20_801L),
            PharosDeepLink.OpenFilesPath(relativePath = "Документы/Архив/Отчёт 2026.pdf"),
            PharosDeepLink.OpenClockTab(tab = "timers"),
            PharosDeepLink.OpenSuiteApp(appId = "arca")
        )

        val coveredAppIds = links.map { it.app.id }.toSet()
        assertEquals(PharosSuiteApps.allWithHub.map { it.id }.toSet(), coveredAppIds)

        for (link in links) {
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            val appUri = PharosDeepLinkParser.toAppUri(link)
            assertTrue("Expected unified URI <= $MAX_URI_LENGTH: $unified", unified.length <= MAX_URI_LENGTH)
            assertTrue("Expected app URI <= $MAX_URI_LENGTH: $appUri", appUri.length <= MAX_URI_LENGTH)
            assertTrue("Expected pure ASCII unified URI: $unified", PharosDeepLinkParser.isAscii(unified))
            assertTrue("Expected pure ASCII app URI: $appUri", PharosDeepLinkParser.isAscii(appUri))
            assertEquals("Unified round-trip failed for $unified", link, PharosDeepLinkParser.parse(unified))
            assertEquals("App round-trip failed for $appUri", link, PharosDeepLinkParser.parse(appUri))
        }

        // Exact boundary: "pharos://notes/new?title=" (25 chars) + 81 Cyrillic chars (81 * 6 = 486) = 511 <= 512.
        val cyrillicFit = "Я".repeat(81)
        val fitLink = PharosDeepLink.CreateNote(title = cyrillicFit)
        val fitUri = PharosDeepLinkParser.toUnifiedUri(fitLink)
        assertEquals(511, fitUri.length)
        assertEquals(fitLink, PharosDeepLinkParser.parse(fitUri))

        // 82 Cyrillic chars -> 25 + 492 = 517 > 512 -> rejected by emit and parse.
        val cyrillicOverflow = "Я".repeat(82)
        assertIllegalArgument("82 Cyrillic chars exceed MAX_URI_LENGTH") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.CreateNote(title = cyrillicOverflow))
        }
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=" + "%D0%AF".repeat(82)))
    }

    @Test
    fun suiteDeepLinksRoundTripUnifiedAndAppUrisAndRejectAdversarialForms() {
        val arcaLink = PharosDeepLink.OpenSuiteApp(appId = ArcaSafeOpener.ARCA_APP_ID)
        assertEquals(ArcaSafeOpener.SUITE_APP_DEEP_LINK_ARCA, PharosDeepLinkParser.toAppUri(arcaLink))
        assertEquals("pharos://suite/app?id=arca", PharosDeepLinkParser.toUnifiedUri(arcaLink))
        assertEquals(arcaLink, PharosDeepLinkParser.parse(ArcaSafeOpener.SUITE_APP_DEEP_LINK_ARCA))
        assertEquals(arcaLink, PharosDeepLinkParser.parse("PHAROS-SUITE://APP/ARCA/"))
        assertEquals(arcaLink, PharosDeepLinkParser.parse("pharos://suite/app?id=arca"))
        assertEquals(arcaLink, PharosDeepLinkParser.parse("pharos://suite/app/arca"))
        assertEquals(arcaLink, PharosDeepLinkParser.parse("pharos-suite://app?id=arca"))

        val rootSuite = PharosDeepLink.OpenSuiteApp(appId = null)
        assertEquals("pharos-suite://app", PharosDeepLinkParser.toAppUri(rootSuite))
        assertEquals("pharos://suite/app", PharosDeepLinkParser.toUnifiedUri(rootSuite))
        assertEquals(rootSuite, PharosDeepLinkParser.parse("pharos-suite://app"))
        assertEquals(rootSuite, PharosDeepLinkParser.parse("pharos-suite://app/"))
        assertEquals(rootSuite, PharosDeepLinkParser.parse("pharos://suite/app"))
        assertEquals(rootSuite, PharosDeepLinkParser.parse("pharos://suite/app?id="))

        val rejected = listOf(
            "pharos-suite://app/arca?id=notes",
            "pharos-suite://app/arca?id=arca",
            "pharos://suite/app/arca?id=arca",
            "pharos-suite://app/arca/extra",
            "pharos://suite/app/arca/extra",
            "pharos-suite://app//arca",
            "pharos-suite:///app/arca",
            "pharos-suite://app/..",
            "pharos-suite://app/.",
            "pharos-suite://app/../contacts",
            "pharos-suite://install/arca",
            "pharos://suite/delete?id=arca",
            "pharos://suite/app?id=../contacts",
            "pharos://suite/app?id=ARCA",
            "pharos-suite://app/-bad",
            "pharos-suite://app/" + "a".repeat(65),
            "pharos-suite://app/arca#frag"
        )
        for (uri in rejected) {
            assertNull("Expected rejection for Suite URI '$uri'", PharosDeepLinkParser.parse(uri))
        }

        assertIllegalArgument("toAppUri invalid Suite appId") {
            PharosDeepLinkParser.toAppUri(PharosDeepLink.OpenSuiteApp(appId = "../evil"))
        }
        assertIllegalArgument("toUnifiedUri invalid Suite appId") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.OpenSuiteApp(appId = "UPPER"))
        }
    }

    @Test
    fun routerBuildersSanitizeCreateNoteSuiteAppClockTabAndFilesPath() {
        val note = PharosInteropRouter.buildCreateNoteLink(
            title = "  Заметка\u202E\u0000  ",
            body = "Текст\uD800 дня",
            tags = "  work\u200B,ops  ",
            label = "  \uFEFF  ",
            contactRef = "ref-" + "9".repeat(MAX_PARAM_LENGTH + 10)
        )
        assertEquals("Заметка", note.title)
        assertEquals("Текст дня", note.body)
        assertEquals("work,ops", note.tags)
        assertNull(note.label)
        assertEquals(MAX_PARAM_LENGTH, note.contactRef?.length)

        assertEquals(
            PharosDeepLink.OpenSuiteApp(appId = "arca"),
            PharosInteropRouter.buildOpenSuiteAppLink("  ARCA  ")
        )
        assertEquals(
            PharosDeepLink.OpenSuiteApp(appId = null),
            PharosInteropRouter.buildOpenSuiteAppLink("   ")
        )
        assertNull(PharosInteropRouter.buildOpenSuiteAppLink("../contacts"))
        assertNull(PharosInteropRouter.buildOpenSuiteAppLink("arca\u202E"))
        assertNull(PharosInteropRouter.buildOpenSuiteAppLink("arca\uD800"))
        assertNull(PharosInteropRouter.buildOpenSuiteAppLink("arc\u212A"))

        assertNull(PharosInteropRouter.buildOpenFilesPathLink("docs/\uD800.txt"))
        assertNull(PharosInteropRouter.buildOpenFilesPathLink("docs/CON .txt"))
        assertNull(PharosInteropRouter.buildOpenFilesPathLink("docs/file\u00A0"))
        assertNull(PharosInteropRouter.buildOpenFilesPathLink("docs/sub\u00A0/file.txt"))
    }

    @Test
    fun relativePathHardeningRejectsUnicodeWhitespaceReservedWithSpaceAndOverlong() {
        val rejected = listOf(
            "docs/CON .txt",
            "docs/NUL   .pdf",
            "docs/COM1 .log",
            "docs/LPT9 .dat",
            "docs/file\u00A0",
            "docs/file\u2003",
            "docs/\u00A0/file.txt",
            "docs/\u3000/file.txt",
            "docs/file\uD800.txt",
            "docs/file\uDC00.txt",
            "a/".repeat(130) + "x"
        )
        for (path in rejected) {
            assertFalse("Expected unsafe path rejection for '$path'", PharosDeepLinkParser.isSafeRelativePath(path))
        }

        assertTrue(PharosDeepLinkParser.isSafeRelativePath("Документы/Отчёт 2026/файл.pdf"))
        assertTrue(PharosDeepLinkParser.isSafeRelativePath("docs/console .txt"))
    }

    @Test
    fun arcaPinningRemainsUnchangedAndContentUriAndMimeValidatorsHardenInputs() {
        assertEquals(
            "3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E",
            ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
        )
        assertEquals(
            "3b3b819dea6a02ffdea05ac7ce53df9b2bdf004dac3082c048557383cfaf737e",
            ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256
        )
        val pinnedBytes = ArcaSafeOpener.decodeHexBytes(ArcaSafeOpener.ARCA_OFFICIAL_CERT_SHA256)
        assertTrue(ArcaSafeOpener.verifyOfficialArcaSigner(listOf(pinnedBytes)))

        assertTrue(
            ArcaSafeOpener.isValidArcaContentUri(
                scheme = "content",
                authority = "team.pharos.files.provider",
                rawUri = "content://team.pharos.files.provider/shared/doc.pdf"
            )
        )
        assertTrue(
            ArcaSafeOpener.isValidArcaContentUri(
                scheme = "CONTENT",
                authority = "team.pharos.notes.fileprovider",
                rawUri = "CONTENT://team.pharos.notes.fileprovider/attachments/1"
            )
        )

        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri("file", "team.pharos.files", "file://team.pharos.files/a")
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri("content", "   ", "content://   /a")
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri("content", "user@team.pharos.files", "content://user@team.pharos.files/a")
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri("content", "team.pharos.files\n", "content://team.pharos.files/a")
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri(
                "content",
                "team.pharos.files",
                "content://team.pharos.files/a#fragment"
            )
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri(
                "content",
                "team.pharos.files",
                "content://team.pharos.files/a\u202Epdf"
            )
        )
        assertFalse(
            ArcaSafeOpener.isValidArcaContentUri(
                "content",
                "team.pharos.files",
                "content://team.pharos.files/a\uD800"
            )
        )

        assertEquals("application/pdf", ArcaSafeOpener.sanitizeMimeType("APPLICATION/PDF; charset=UTF-8"))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("application/pdf; name=\uD800"))
        assertEquals("*/*", ArcaSafeOpener.sanitizeMimeType("text/plain; " + "x".repeat(600)))
    }

    @Test
    fun suiteBackupCodecRejectsExtendedBidiZeroWidthBomAndNormalizesHexUnderTurkishLocale() {
        val extendedUnsafe = listOf(
            "1.0\u061C0",
            "1.0\u200B0",
            "1.0\u200C0",
            "1.0\u200D0",
            "1.0\u20280",
            "1.0\u20290",
            "\uFEFF1.0.0"
        )
        for (bad in extendedUnsafe) {
            assertIllegalArgument("encode suiteVersion unsafe char") {
                PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(100L, bad, emptyList()))
            }
            assertIllegalArgument("decode suiteVersion unsafe char") {
                PharosSuiteBackupCodec.decodePlain(buildRawContainerWithMeta(suiteVersion = bad))
            }
            val payload = "ok".toByteArray(Charsets.UTF_8)
            val snapshot = SuiteModuleSnapshot(bad, 1, payload, PharosSuiteBackupCodec.sha256Hex(payload))
            assertIllegalArgument("encode appId unsafe char") {
                PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(100L, "1.0.0", listOf(snapshot)))
            }
            assertIllegalArgument("decode appId unsafe char") {
                PharosSuiteBackupCodec.decodePlain(buildRawContainerWithMeta(appId = bad))
            }
        }

        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val payload = "turkish-locale-check".toByteArray(Charsets.UTF_8)
            val hexUpper = PharosSuiteBackupCodec.sha256Hex(payload).uppercase(Locale.ROOT)
            val backup = PharosSuiteBackup(
                createdAtEpochMillis = 1_735_000_000_000L,
                suiteVersion = "2.0.0",
                modules = listOf(SuiteModuleSnapshot("notes", 1, payload, hexUpper))
            )
            val decoded = PharosSuiteBackupCodec.decodePlain(PharosSuiteBackupCodec.encodePlain(backup))
            assertEquals(1, decoded.modules.size)
            assertEquals(PharosSuiteBackupCodec.sha256Hex(payload), decoded.modules.single().sha256Hex)
        } finally {
            Locale.setDefault(previousLocale)
        }
    }
}
