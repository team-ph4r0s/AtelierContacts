package team.pharos.interop

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException

class PharosDeepLinkEdgeCasesTest {

    private fun module(appId: String, schemaVersion: Int, payload: ByteArray): SuiteModuleSnapshot =
        SuiteModuleSnapshot(
            appId = appId,
            schemaVersion = schemaVersion,
            payload = payload,
            sha256Hex = PharosSuiteBackupCodec.sha256Hex(payload)
        )

    private fun moduleUtf8(appId: String, schemaVersion: Int, text: String): SuiteModuleSnapshot =
        module(appId, schemaVersion, text.toByteArray(Charsets.UTF_8))

    private fun buildRawContainer(
        magic: ByteArray = PharosSuiteBackupCodec.MAGIC_TEXT.toByteArray(Charsets.US_ASCII),
        version: Int = PharosSuiteBackupCodec.FORMAT_VERSION,
        flags: Int = 0,
        createdAtEpochMillis: Long = 1_735_000_000_000L,
        suiteVersionBytes: ByteArray = "1.0.0".toByteArray(Charsets.UTF_8),
        declaredSuiteVersionLen: Int = suiteVersionBytes.size,
        declaredModuleCount: Int? = null,
        rawModules: List<RawModuleEntry> = emptyList()
    ): ByteArray {
        val moduleCount = declaredModuleCount ?: rawModules.size
        val size = magic.size + 2 + 2 + 8 + 2 + suiteVersionBytes.size + 4 +
            rawModules.sumOf { 2 + it.appIdBytes.size + 4 + 4 + it.digest.size + it.payload.size }
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN)
        buffer.put(magic)
        buffer.putShort(version.toShort())
        buffer.putShort(flags.toShort())
        buffer.putLong(createdAtEpochMillis)
        buffer.putShort(declaredSuiteVersionLen.toShort())
        buffer.put(suiteVersionBytes)
        buffer.putInt(moduleCount)
        for (entry in rawModules) {
            buffer.putShort(entry.declaredAppIdLen.toShort())
            buffer.put(entry.appIdBytes)
            buffer.putInt(entry.schemaVersion)
            buffer.putInt(entry.declaredPayloadLen)
            buffer.put(entry.digest)
            buffer.put(entry.payload)
        }
        return buffer.array()
    }

    private class RawModuleEntry(
        val appIdBytes: ByteArray,
        val schemaVersion: Int = 1,
        val payload: ByteArray = ByteArray(0),
        val declaredAppIdLen: Int = appIdBytes.size,
        val declaredPayloadLen: Int = payload.size,
        val digest: ByteArray = MessageDigest.getInstance("SHA-256").digest(payload)
    )

    private fun assertIllegalArgument(label: String, block: () -> Unit): IllegalArgumentException {
        try {
            block()
            fail("Expected IllegalArgumentException for: $label")
        } catch (error: IllegalArgumentException) {
            return error
        }
        throw AssertionError("Unreachable")
    }

    private fun assertDecryptionFailure(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected DecryptionAuthException for: $label")
        } catch (_: DecryptionAuthException) {
            // Expected.
        }
    }

    // ---- PharosDeepLinkParser: empty, whitespace, case sensitivity, trailing slashes ----

    @Test
    fun parseRejectsEmptyWhitespacePaddedAndMalformedSchemeUris() {
        val invalid = listOf(
            "\r\n",
            "   \t   ",
            " pharos://contacts/open",
            "pharos://contacts/open ",
            "pharos://contacts/open\t",
            "://contacts/open",
            "contacts/open",
            "pharos:/contacts/open",
            "pharos:contacts/open",
            "pharos://contacts/open?id",
            "pharos://contacts/open?=value",
            "pharos://contacts/open?id=1&=orphan"
        )
        for (uri in invalid) {
            assertNull("Expected null for '$uri'", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun parseHandlesCaseInsensitiveSchemeAppAndPathButCaseSensitiveQueryKeysAndValues() {
        assertEquals(
            PharosDeepLink.OpenContact(contactLookupOrId = "AbC-123"),
            PharosDeepLinkParser.parse("PHAROS://CONTACTS/OPEN?id=AbC-123")
        )
        assertEquals(
            PharosDeepLink.CreateNote(title = "Hello", body = "World"),
            PharosDeepLinkParser.parse("Pharos-Notes://NEW?title=Hello&body=World")
        )
        assertEquals(
            PharosDeepLink.OpenClockTab(tab = "Stopwatch"),
            PharosDeepLinkParser.parse("PHAROS-CLOCK://TAB?name=Stopwatch")
        )
        assertEquals(
            PharosDeepLink.OpenNote(noteUid = null, title = null),
            PharosDeepLinkParser.parse("pharos://notes/open?TITLE=Ignored&UID=Ignored")
        )
        assertNull(PharosDeepLinkParser.parse("pharos://dialer/dial?PHONE=%2B79991234567"))
    }

    @Test
    fun parseHandlesTrailingSlashesAndRejectsExtraOrEmptyPathSegments() {
        assertEquals(
            PharosDeepLink.OpenContact(contactLookupOrId = "42"),
            PharosDeepLinkParser.parse("pharos://contacts/open/?id=42")
        )
        assertEquals(
            PharosDeepLink.CreateNote(title = "Hi"),
            PharosDeepLinkParser.parse("pharos://notes/new///?title=Hi")
        )
        assertEquals(
            PharosDeepLink.OpenClockTab(tab = "timers"),
            PharosDeepLinkParser.parse("pharos-clock://tab/?name=timers")
        )

        val invalid = listOf(
            "pharos://contacts//open",
            "pharos://contacts///",
            "pharos-contacts:///",
            "pharos-contacts://open/extra",
            "pharos-contacts://"
        )
        for (uri in invalid) {
            assertNull("Expected null for '$uri'", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun parseHandlesEmptyQueryTrailingAmpersandsEmptyValuesAndNullLiteral() {
        assertEquals(
            PharosDeepLink.OpenContact(contactLookupOrId = null),
            PharosDeepLinkParser.parse("pharos://contacts/open?")
        )
        assertEquals(
            PharosDeepLink.OpenContact(contactLookupOrId = "42"),
            PharosDeepLinkParser.parse("pharos://contacts/open?&&id=42&&")
        )
        assertEquals(
            PharosDeepLink.OpenContact(contactLookupOrId = null),
            PharosDeepLinkParser.parse("pharos://contacts/open?id=")
        )
        assertEquals(
            PharosDeepLink.OpenClockTab(tab = "alarms"),
            PharosDeepLinkParser.parse("pharos://clock/tab?name=")
        )
        assertEquals(
            PharosDeepLink.OpenFilesPath(relativePath = null),
            PharosDeepLinkParser.parse("pharos://files/browse?path=")
        )
        assertEquals(
            PharosDeepLink.OpenContact(contactLookupOrId = "null"),
            PharosDeepLinkParser.parse("pharos://contacts/open?id=null")
        )
    }

    // ---- PharosDeepLinkParser: Unicode, Cyrillic, emoji, and special characters ----

    @Test
    fun roundTripsUnicodeCyrillicAndEmojiInNotesCalendarAndFiles() {
        val links = listOf(
            PharosDeepLink.CreateNote(title = "Задачи 🚀", body = "Купить ☕ и 📚"),
            PharosDeepLink.OpenNote(noteUid = "уид-日本語-42", title = "Café résumé"),
            PharosDeepLink.CreateCalendarEvent(
                title = "День рождения 🎉 — Встреча",
                epochDay = 20_500L
            ),
            PharosDeepLink.OpenFilesPath(relativePath = "Документы/Проекты/2026/Фото 📷")
        )

        for (link in links) {
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            val appUri = PharosDeepLinkParser.toAppUri(link)

            assertTrue("Expected unified URI <= $MAX_URI_LENGTH chars: $unified", unified.length <= MAX_URI_LENGTH)
            assertTrue("Expected app URI <= $MAX_URI_LENGTH chars: $appUri", appUri.length <= MAX_URI_LENGTH)
            assertTrue("Expected ASCII-only encoded URI: $unified", unified.all { it.code in 0x20..0x7E })
            assertTrue("Expected ASCII-only encoded app URI: $appUri", appUri.all { it.code in 0x20..0x7E })
            assertEquals("Unified round-trip failed for $unified", link, PharosDeepLinkParser.parse(unified))
            assertEquals("App round-trip failed for $appUri", link, PharosDeepLinkParser.parse(appUri))
        }
    }

    @Test
    fun roundTripsSpecialQueryCharactersAndPercentSign() {
        val links = listOf(
            PharosDeepLink.CreateNote(
                title = "a&b=c+d?e#f g",
                body = "100% done; literal=%20&x=1"
            ),
            PharosDeepLink.CreateCalendarEvent(
                title = "Q&A: 1+1=2? #1!",
                epochDay = 20_500L
            ),
            PharosDeepLink.CreateContact(
                phone = "+1 (555) 123-4567",
                name = "A & B = C + D? #1"
            ),
            PharosDeepLink.OpenFilesPath(
                relativePath = "docs/Q&A #1/a+b=c?.txt"
            )
        )

        for (link in links) {
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            val appUri = PharosDeepLinkParser.toAppUri(link)

            assertFalse("Encoded unified URI must not contain raw '#': $unified", unified.contains('#'))
            assertFalse("Encoded app URI must not contain raw '#': $appUri", appUri.contains('#'))
            assertEquals("Unified round-trip failed for $unified", link, PharosDeepLinkParser.parse(unified))
            assertEquals("App round-trip failed for $appUri", link, PharosDeepLinkParser.parse(appUri))
        }

        assertEquals(
            PharosDeepLink.CreateNote(title = "C# Notes"),
            PharosDeepLinkParser.parse("pharos://notes/new?title=C%23%20Notes")
        )
        assertEquals(
            PharosDeepLink.CreateNote(title = "C#+Notes"),
            PharosDeepLinkParser.parse("pharos://notes/new?title=C%23+Notes")
        )
    }

    @Test
    fun rejectsInvalidPercentEncodingRawHashAndOverMaxEncodedUnicodeUri() {
        val invalid = listOf(
            "pharos://notes/new?title=%ZZ",
            "pharos://notes/new?title=abc%",
            "pharos://notes/new?title=%2",
            "pharos://notes/new?title=tag#1"
        )
        for (uri in invalid) {
            assertNull("Expected null for '$uri'", PharosDeepLinkParser.parse(uri))
        }

        // 100 Cyrillic chars < MAX_PARAM_LENGTH (256), but UTF-8 percent-encoded exceeds MAX_URI_LENGTH (512).
        val cyrillicTitle = "Я".repeat(100)
        assertTrue(cyrillicTitle.length < MAX_PARAM_LENGTH)
        assertIllegalArgument("toUnifiedUri exceeding MAX_URI_LENGTH") {
            PharosDeepLinkParser.toUnifiedUri(PharosDeepLink.CreateNote(title = cyrillicTitle))
        }
        assertIllegalArgument("toAppUri exceeding MAX_URI_LENGTH") {
            PharosDeepLinkParser.toAppUri(PharosDeepLink.CreateNote(title = cyrillicTitle))
        }
        val overlongEncoded = "pharos://notes/new?title=" + "%D0%AF".repeat(100)
        assertTrue(
            "Expected encoded URI > $MAX_URI_LENGTH chars, got ${overlongEncoded.length}",
            overlongEncoded.length > MAX_URI_LENGTH
        )
        assertNull(PharosDeepLinkParser.parse(overlongEncoded))
    }

    // ---- PharosDeepLinkParser: OpenFilesPath adversarial inputs ----

    @Test
    fun openFilesPathRejectsAdversarialTraversalNullBytesLeadingSlashAndMixedSeparators() {
        val adversarial = listOf(
            "pharos://files/browse?path=%2e%2e/secret",
            "pharos://files/browse?path=%2e%2e%2fsecret",
            "pharos://files/browse?path=docs/file%00.txt",
            "pharos://files/browse?path=%00",
            "pharos://files/browse?path=docs%00/secret",
            "pharos://files/browse?path=%2Fetc%2Fpasswd",
            "pharos://files/browse?path=%5CWindows%5CSystem32",
            "pharos://files/browse?path=\\\\server\\share",
            "pharos://files/browse?path=docs/sub\\..\\secret",
            "pharos://files/browse?path=docs\\sub/file.txt",
            "pharos://files/browse?path=docs%2Fsub%5Cfile.txt",
            "pharos://files/browse?path=file%3A%2F%2F/etc/passwd",
            "pharos://files/browse?path=C%3A%5CUsers",
            "pharos://files/browse?path=docs/..",
            "pharos://files/browse?path=docs/../other"
        )
        for (uri in adversarial) {
            assertNull("Expected rejection for '$uri'", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun openFilesPathKeepsDoubleEncodedTraversalInertAndAllowsDoubleDotsInsideSegment() {
        // Single-pass URL decoding leaves %252e%252e as literal "%2e%2e" instead of decoding into "..".
        assertEquals(
            PharosDeepLink.OpenFilesPath(relativePath = "%2e%2e/secret"),
            PharosDeepLinkParser.parse("pharos://files/browse?path=%252e%252e/secret")
        )
        assertEquals(
            PharosDeepLink.OpenFilesPath(relativePath = "docs/report..v2.pdf"),
            PharosDeepLinkParser.parse("pharos://files/browse?path=docs/report..v2.pdf")
        )
        // Segments ending with '.' (including "...") are rejected for cross-platform safety.
        assertNull(PharosDeepLinkParser.parse("pharos://files/browse?path=docs/.../file.txt"))
    }

    @Test
    fun openFilesPathRejectsDotEmptySegmentTrailingSpaceOrDotControlCharsAndOverlongSegment() {
        val rejected = listOf(
            "pharos://files/browse?path=.",
            "pharos://files/browse?path=docs/.",
            "pharos://files/browse?path=docs/./file.txt",
            "pharos://files/browse?path=docs//file.txt",
            "pharos://files/browse?path=docs/sub/",
            "pharos://files/browse?path=//",
            "pharos://files/browse?path=docs/file%20",
            "pharos://files/browse?path=docs/sub%20/file.txt",
            "pharos://files/browse?path=docs/file.",
            "pharos://files/browse?path=docs/sub./file.txt",
            "pharos://files/browse?path=docs/file%09.txt",
            "pharos://files/browse?path=docs/file%1F.txt",
            "pharos://files/browse?path=docs/file%7F.txt",
            "pharos://files/browse?path=docs/${"a".repeat(121)}"
        )
        for (uri in rejected) {
            assertNull("Expected rejection for '$uri'", PharosDeepLinkParser.parse(uri))
        }

        val maxSegment = "a".repeat(120)
        assertEquals(
            PharosDeepLink.OpenFilesPath(relativePath = "docs/$maxSegment"),
            PharosDeepLinkParser.parse("pharos://files/browse?path=docs/$maxSegment")
        )
    }

    @Test
    fun openFilesPathRejectsWindowsReservedNamesAndAllowsLookalikes() {
        val reserved = listOf(
            "CON", "con", "Con.txt", "prn.tar.gz", "AUX", "nul",
            "COM1", "com5.log", "COM9.txt", "LPT1", "lpt9.dat"
        )
        for (name in reserved) {
            assertNull(
                "Expected Windows reserved name rejection for '$name'",
                PharosDeepLinkParser.parse("pharos://files/browse?path=docs/$name")
            )
            assertNull(
                "Expected Windows reserved dir rejection for '$name'",
                PharosDeepLinkParser.parse("pharos://files/browse?path=$name/file.txt")
            )
        }

        val allowed = listOf("console.txt", "COM10.txt", "null.txt", ".gitignore")
        for (name in allowed) {
            assertEquals(
                PharosDeepLink.OpenFilesPath(relativePath = "docs/$name"),
                PharosDeepLinkParser.parse("pharos://files/browse?path=docs/$name")
            )
        }
    }

    @Test
    fun parsePreservesLiteralPlusInPhoneAndQueryValues() {
        assertEquals(
            PharosDeepLink.DialNumber(phone = "+79991234567"),
            PharosDeepLinkParser.parse("pharos://dialer/dial?phone=+79991234567")
        )
        assertEquals(
            PharosDeepLink.DialNumber(phone = "+79991234567"),
            PharosDeepLinkParser.parse("pharos-dialer://dial?phone=+79991234567")
        )
        assertEquals(
            PharosDeepLink.DialNumber(phone = "+79991234567"),
            PharosDeepLinkParser.parse("pharos://dialer/dial?phone=%2B79991234567")
        )
        assertEquals(
            PharosDeepLink.CreateContact(phone = "+79991234567", name = "Alice Smith"),
            PharosDeepLinkParser.parse("pharos://contacts/new?phone=+79991234567&name=Alice%20Smith")
        )
        assertEquals(
            PharosDeepLink.OpenRecordings(filterPhone = "+79991234567"),
            PharosDeepLinkParser.parse("pharos://dialer/recordings?phone=+79991234567")
        )
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=%C3%28"))
    }

    // ---- PharosDeepLinkParser: calendar epochDay boundaries ----

    @Test
    fun calendarEpochDayRoundTripsZeroNegativeFarFutureAndLongExtremes() {
        val links = listOf(
            PharosDeepLink.OpenCalendarDate(epochDay = 0L),
            PharosDeepLink.OpenCalendarDate(epochDay = -1L),
            PharosDeepLink.OpenCalendarDate(epochDay = -25_567L),
            PharosDeepLink.OpenCalendarDate(epochDay = 365_000L),
            PharosDeepLink.OpenCalendarDate(epochDay = Long.MAX_VALUE),
            PharosDeepLink.OpenCalendarDate(epochDay = Long.MIN_VALUE),
            PharosDeepLink.CreateCalendarEvent(title = "Unix Epoch", epochDay = 0L),
            PharosDeepLink.CreateCalendarEvent(title = "Moon Landing", epochDay = -165L),
            PharosDeepLink.CreateCalendarEvent(title = "Pre-1970", epochDay = -719_162L),
            PharosDeepLink.CreateCalendarEvent(title = "Far Future", epochDay = 365_000L)
        )

        for (link in links) {
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            val appUri = PharosDeepLinkParser.toAppUri(link)
            assertEquals("Unified round-trip failed for $unified", link, PharosDeepLinkParser.parse(unified))
            assertEquals("App round-trip failed for $appUri", link, PharosDeepLinkParser.parse(appUri))
        }

        assertEquals(
            PharosDeepLink.OpenCalendarDate(epochDay = 42L),
            PharosDeepLinkParser.parse("pharos://calendar/date?day=%2B42")
        )
        assertEquals(
            PharosDeepLink.OpenCalendarDate(epochDay = null),
            PharosDeepLinkParser.parse("pharos://calendar/date?day=")
        )
        assertEquals(
            PharosDeepLink.CreateCalendarEvent(title = "Undated", epochDay = null),
            PharosDeepLinkParser.parse("pharos://calendar/new?title=Undated&day=")
        )
    }

    @Test
    fun calendarEpochDayRejectsOverflowAndNonNumericValues() {
        val badDays = listOf(
            "9223372036854775808",
            "-9223372036854775809",
            "123.45",
            "1e5",
            "%20100%20",
            "0x10",
            "100_000",
            "NaN"
        )
        for (day in badDays) {
            assertNull(
                "Expected OpenCalendarDate rejection for day=$day",
                PharosDeepLinkParser.parse("pharos://calendar/date?day=$day")
            )
            assertNull(
                "Expected CreateCalendarEvent rejection for day=$day",
                PharosDeepLinkParser.parse("pharos://calendar/new?title=Test&day=$day")
            )
        }
    }

    // ---- PharosSuiteBackupCodec: Cyrillic UTF-8, boundaries, tampering ----

    @Test
    fun multiAppSuiteBackupRoundTripsCyrillicUtf8AndEmojiPayloads() {
        val modules = listOf(
            moduleUtf8("contacts", 3, "BEGIN:VCARD\nFN:Алексей Морозов\nTEL:+79990001122\nEND:VCARD"),
            moduleUtf8("dialer", 2, "Исходящий: Мария Соколова 📞 (+79991112233)"),
            moduleUtf8("calendar", 4, "Событие: Планирование спринта — 2026-12-26 📅"),
            moduleUtf8("notes", 1, "# Итоги\nПроверить бэкап всех приложений и кодировку UTF-8 ✅"),
            moduleUtf8("clock", 1, "Будильник: Понедельник — Подъём 07:00"),
            moduleUtf8("files", 2, "Документы/Отчёты/Финансы — декабрь 2026.pdf")
        )
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_798_243_200_000L,
            suiteVersion = "2.6-релиз-🚀",
            modules = modules
        )

        val plainBytes = PharosSuiteBackupCodec.encodePlain(backup)
        val decodedPlain = PharosSuiteBackupCodec.decodePlain(plainBytes)
        assertEquals(backup.createdAtEpochMillis, decodedPlain.createdAtEpochMillis)
        assertEquals(backup.suiteVersion, decodedPlain.suiteVersion)
        assertEquals(modules.sortedBy { it.appId }, decodedPlain.modules)

        val passphrase = "cyrillic-vault-passphrase-2026".toCharArray()
        val vaultBytes = PharosSuiteBackupCodec.encryptSuiteVault(backup, passphrase)
        val decodedVault = PharosSuiteBackupCodec.decryptSuiteVault(vaultBytes, passphrase)
        assertEquals(backup.suiteVersion, decodedVault.suiteVersion)
        assertEquals(modules.sortedBy { it.appId }, decodedVault.modules)
    }

    @Test
    fun encodePlainAcceptsEmptyAndUppercaseSha256HexAndNormalizesToLowercase() {
        val notesPayload = "заметка-без-хеша".toByteArray(Charsets.UTF_8)
        val clockPayload = "таймер-верхний-регистр".toByteArray(Charsets.UTF_8)
        val expectedNotesHex = PharosSuiteBackupCodec.sha256Hex(notesPayload)
        val expectedClockHex = PharosSuiteBackupCodec.sha256Hex(clockPayload)

        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 100L,
            suiteVersion = "1.0.0",
            modules = listOf(
                SuiteModuleSnapshot("notes", 1, notesPayload, ""),
                SuiteModuleSnapshot("clock", 1, clockPayload, expectedClockHex.uppercase(Locale.ROOT))
            )
        )

        val decoded = PharosSuiteBackupCodec.decodePlain(PharosSuiteBackupCodec.encodePlain(backup))
        val byId = decoded.modules.associateBy { it.appId }
        assertEquals(expectedNotesHex, byId.getValue("notes").sha256Hex)
        assertEquals(expectedClockHex, byId.getValue("clock").sha256Hex)
    }

    @Test
    fun roundTripsZeroAndExtremeNumericMetadataAndEmptyModulePayload() {
        val emptyPayload = ByteArray(0)
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            PharosSuiteBackupCodec.sha256Hex(emptyPayload)
        )

        val modules = listOf(
            module("alpha", 0, emptyPayload),
            module("omega", Int.MAX_VALUE, byteArrayOf(0x00, 0x7F, 0x80.toByte(), 0xFF.toByte()))
        )
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = Long.MAX_VALUE,
            suiteVersion = "",
            modules = modules
        )

        val decoded = PharosSuiteBackupCodec.decodePlain(PharosSuiteBackupCodec.encodePlain(backup))
        assertEquals(Long.MAX_VALUE, decoded.createdAtEpochMillis)
        assertEquals("", decoded.suiteVersion)
        assertEquals(modules, decoded.modules)
        assertArrayEquals(emptyPayload, decoded.modules[0].payload)
        assertEquals(modules[0].hashCode(), decoded.modules[0].hashCode())
    }

    @Test
    fun enforcesMaxModulesBoundaryOnEncodeAndDecode() {
        val atLimit = (1..PharosSuiteBackupCodec.MAX_MODULES).map { index ->
            moduleUtf8("mod-%02d".format(Locale.ROOT, index), index, "payload-$index")
        }
        val validBackup = PharosSuiteBackup(1_000L, "1.0.0", atLimit)
        val decoded = PharosSuiteBackupCodec.decodePlain(PharosSuiteBackupCodec.encodePlain(validBackup))
        assertEquals(PharosSuiteBackupCodec.MAX_MODULES, decoded.modules.size)
        assertEquals(atLimit.sortedBy { it.appId }, decoded.modules)

        val overLimit = atLimit + moduleUtf8("mod-overflow", 1, "x")
        val overErr = assertIllegalArgument("MAX_MODULES + 1 on encode") {
            PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(1_000L, "1.0.0", overLimit))
        }
        assertTrue(overErr.message?.contains("Module count") == true)

        assertIllegalArgument("MAX_MODULES + 1 on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(declaredModuleCount = PharosSuiteBackupCodec.MAX_MODULES + 1)
            )
        }
        assertIllegalArgument("negative moduleCount on decode") {
            PharosSuiteBackupCodec.decodePlain(buildRawContainer(declaredModuleCount = -1))
        }
    }

    @Test
    fun enforcesUtf8ByteLimitsForSuiteVersionAndAppId() {
        // 64 Cyrillic chars == 128 UTF-8 bytes (exact max); 65 Cyrillic chars == 130 UTF-8 bytes (over max).
        val suiteVersionAtMax = "В".repeat(64)
        val appIdAtMax = "П".repeat(64)
        val backupAtMax = PharosSuiteBackup(
            createdAtEpochMillis = 500L,
            suiteVersion = suiteVersionAtMax,
            modules = listOf(moduleUtf8(appIdAtMax, 1, "ok"))
        )
        val decoded = PharosSuiteBackupCodec.decodePlain(PharosSuiteBackupCodec.encodePlain(backupAtMax))
        assertEquals(suiteVersionAtMax, decoded.suiteVersion)
        assertEquals(appIdAtMax, decoded.modules.single().appId)

        val suiteVersionOver = "В".repeat(65)
        assertIllegalArgument("suiteVersion 130 UTF-8 bytes on encode") {
            PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(500L, suiteVersionOver, emptyList()))
        }
        val appIdOver = "П".repeat(65)
        assertIllegalArgument("appId 130 UTF-8 bytes on encode") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(500L, "1.0.0", listOf(moduleUtf8(appIdOver, 1, "ok")))
            )
        }
        assertIllegalArgument("declared suiteVersionLen 129 on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(suiteVersionBytes = ByteArray(129), declaredSuiteVersionLen = 129)
            )
        }
        assertIllegalArgument("declared appIdLen 0 on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(
                    rawModules = listOf(RawModuleEntry(appIdBytes = ByteArray(0), declaredAppIdLen = 0))
                )
            )
        }
        assertIllegalArgument("declared appIdLen 129 on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(
                    rawModules = listOf(RawModuleEntry(appIdBytes = ByteArray(129), declaredAppIdLen = 129))
                )
            )
        }
    }

    @Test
    fun decodePlainRejectsPayloadSizeOverflowNegativeLengthAndInvalidUtf8() {
        val idBytes = "notes".toByteArray(Charsets.UTF_8)
        val payloadOverMax = PharosSuiteBackupCodec.MAX_TOTAL_PAYLOAD_BYTES + 1

        val maxSizeError = assertIllegalArgument("payloadLen > MAX_TOTAL_PAYLOAD_BYTES") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(
                    rawModules = listOf(
                        RawModuleEntry(appIdBytes = idBytes, declaredPayloadLen = payloadOverMax)
                    )
                )
            )
        }
        assertTrue("Expected max-size error message, got: ${maxSizeError.message}", maxSizeError.message?.contains("Total payload size") == true)

        val negativeLenError = assertIllegalArgument("negative payloadLen") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(
                    rawModules = listOf(RawModuleEntry(appIdBytes = idBytes, declaredPayloadLen = -1))
                )
            )
        }
        assertTrue(negativeLenError.message?.contains("Negative payload length") == true)

        val truncatedPayloadError = assertIllegalArgument("declared payloadLen exceeds remaining buffer") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(
                    rawModules = listOf(
                        RawModuleEntry(appIdBytes = idBytes, payload = byteArrayOf(1, 2), declaredPayloadLen = 10)
                    )
                )
            )
        }
        assertTrue(truncatedPayloadError.message?.contains("Truncated") == true)

        val invalidUtf8Bytes = byteArrayOf(0xC3.toByte(), 0x28.toByte())
        val badSuiteVersionUtf8 = assertIllegalArgument("invalid UTF-8 suiteVersion") {
            PharosSuiteBackupCodec.decodePlain(buildRawContainer(suiteVersionBytes = invalidUtf8Bytes))
        }
        assertTrue(badSuiteVersionUtf8.message?.contains("UTF-8") == true)

        val badAppIdUtf8 = assertIllegalArgument("invalid UTF-8 appId") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawContainer(rawModules = listOf(RawModuleEntry(appIdBytes = invalidUtf8Bytes)))
            )
        }
        assertTrue(badAppIdUtf8.message?.contains("UTF-8") == true)
    }

    @Test
    fun encodePlainRejectsLoneSurrogateUtf8AndBlankAppId() {
        assertIllegalArgument("lone surrogate in suiteVersion") {
            PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(100L, "\uD800", emptyList()))
        }
        assertIllegalArgument("lone surrogate in appId") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(100L, "1.0.0", listOf(moduleUtf8("\uD800", 1, "x")))
            )
        }
        assertIllegalArgument("empty appId") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(100L, "1.0.0", listOf(moduleUtf8("", 1, "x")))
            )
        }
        assertIllegalArgument("whitespace appId") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(100L, "1.0.0", listOf(moduleUtf8("   ", 1, "x")))
            )
        }
    }

    @Test
    fun decodePlainRejectsTamperedHeaderFieldsAndEmbeddedDigestAndNonFinalPayload() {
        val suiteVersion = "1.0.0"
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_000_000_000L,
            suiteVersion = suiteVersion,
            modules = listOf(
                moduleUtf8("calendar", 2, "cal-data"),
                moduleUtf8("notes", 1, "note-data")
            )
        )
        val encoded = PharosSuiteBackupCodec.encodePlain(backup)
        val headerEnd = 6 + 2 + 2 + 8 + 2 + suiteVersion.toByteArray(Charsets.UTF_8).size + 4
        val module0DigestOffset = headerEnd + 2 + "calendar".toByteArray(Charsets.UTF_8).size + 4 + 4
        val module0PayloadOffset = module0DigestOffset + 32

        // Flip byte in magic prefix.
        val badMagic = encoded.copyOf().also { it[5] = (it[5].toInt() xor 0x01).toByte() }
        assertIllegalArgument("tampered magic byte") { PharosSuiteBackupCodec.decodePlain(badMagic) }

        // Flip byte in format version.
        val badVersion = encoded.copyOf().also { it[7] = (it[7].toInt() xor 0x02).toByte() }
        assertIllegalArgument("tampered version byte") { PharosSuiteBackupCodec.decodePlain(badVersion) }

        // Flip byte in flags.
        val badFlags = encoded.copyOf().also { it[9] = (it[9].toInt() xor 0x01).toByte() }
        assertIllegalArgument("tampered flags byte") { PharosSuiteBackupCodec.decodePlain(badFlags) }

        // Flip sign bit of createdAtEpochMillis (making it negative).
        val badTimestamp = encoded.copyOf().also { it[10] = (it[10].toInt() xor 0x80).toByte() }
        assertIllegalArgument("tampered timestamp sign bit") { PharosSuiteBackupCodec.decodePlain(badTimestamp) }

        // Flip byte in moduleCount.
        val badCount = encoded.copyOf().also { it[headerEnd - 1] = (it[headerEnd - 1].toInt() xor 0x01).toByte() }
        assertIllegalArgument("tampered moduleCount") { PharosSuiteBackupCodec.decodePlain(badCount) }

        // Flip byte in embedded SHA-256 digest of first module.
        val badDigest = encoded.copyOf().also {
            it[module0DigestOffset] = (it[module0DigestOffset].toInt() xor 0xFF).toByte()
        }
        val digestError = assertIllegalArgument("tampered module SHA-256 digest") {
            PharosSuiteBackupCodec.decodePlain(badDigest)
        }
        assertTrue(digestError.message?.contains("SHA-256") == true)

        // Flip byte in payload of non-final module.
        val badNonFinalPayload = encoded.copyOf().also {
            it[module0PayloadOffset] = (it[module0PayloadOffset].toInt() xor 0x04).toByte()
        }
        val payloadError = assertIllegalArgument("tampered non-final module payload") {
            PharosSuiteBackupCodec.decodePlain(badNonFinalPayload)
        }
        assertTrue(payloadError.message?.contains("SHA-256") == true)
    }

    @Test
    fun decryptSuiteVaultRejectsTamperedHeaderCiphertextAndAuthTag() {
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_500_000_000L,
            suiteVersion = "2.0.0",
            modules = listOf(
                moduleUtf8("contacts", 1, "Иван Петров"),
                moduleUtf8("notes", 1, "Секретная заметка")
            )
        )
        val passphrase = "vault-integrity-passphrase".toCharArray()
        val vault = PharosSuiteBackupCodec.encryptSuiteVault(backup, passphrase)
        assertTrue(vault.size > 32)

        val tamperedHeader = vault.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() }
        val tamperedMid = vault.copyOf().also { it[vault.size / 2] = (it[vault.size / 2].toInt() xor 0x01).toByte() }
        val tamperedTag = vault.copyOf().also { it[vault.lastIndex] = (it[vault.lastIndex].toInt() xor 0x01).toByte() }

        assertDecryptionFailure("tampered PHAR02 header") {
            PharosSuiteBackupCodec.decryptSuiteVault(tamperedHeader, passphrase)
        }
        assertDecryptionFailure("tampered PHAR02 ciphertext") {
            PharosSuiteBackupCodec.decryptSuiteVault(tamperedMid, passphrase)
        }
        assertDecryptionFailure("tampered PHAR02 auth tag") {
            PharosSuiteBackupCodec.decryptSuiteVault(tamperedTag, passphrase)
        }
    }

    @Test
    fun suiteBackupCodecRejectsC1ControlCharsAndUnicodeEdgeWhitespace() {
        val c1Values = listOf("1.0\u00850", "1.0\u009B[31m")
        for (bad in c1Values) {
            assertIllegalArgument("encode suiteVersion C1 control") {
                PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(100L, bad, emptyList()))
            }
            assertIllegalArgument("decode suiteVersion C1 control") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawContainer(suiteVersionBytes = bad.toByteArray(Charsets.UTF_8))
                )
            }
            assertIllegalArgument("encode appId C1 control") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(100L, "1.0.0", listOf(moduleUtf8(bad, 1, "x")))
                )
            }
            assertIllegalArgument("decode appId C1 control") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawContainer(
                        rawModules = listOf(RawModuleEntry(appIdBytes = bad.toByteArray(Charsets.UTF_8)))
                    )
                )
            }
        }

        val unicodeWhitespaceIds = listOf("\u00A0notes", "notes\u2003", "\u3000notes", "notes\u00A0")
        for (badId in unicodeWhitespaceIds) {
            assertIllegalArgument("encode Unicode-untrimmed appId") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(100L, "1.0.0", listOf(moduleUtf8(badId, 1, "x")))
                )
            }
            assertIllegalArgument("decode Unicode-untrimmed appId") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawContainer(
                        rawModules = listOf(RawModuleEntry(appIdBytes = badId.toByteArray(Charsets.UTF_8)))
                    )
                )
            }
        }
    }

    @Test
    fun suiteBackupCodecRoundTripsUnknownFutureModulesAndGrowsWipeableBuffer() {
        val largePayload = ByteArray(16 * 1024) { index -> (index * 31 and 0xFF).toByte() }
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_798_243_200_000L,
            suiteVersion = "3.0.0",
            modules = listOf(
                module("wallet", 1, largePayload),
                moduleUtf8("tasks-v2", 2, "future-module-payload")
            )
        )
        val passphrase = "future-module-passphrase".toCharArray()
        val vault = PharosSuiteBackupCodec.encryptSuiteVault(backup, passphrase)
        val decrypted = PharosSuiteBackupCodec.decryptSuiteVault(vault, passphrase)
        assertEquals(backup.modules.sortedBy { it.appId }, decrypted.modules)
    }
}
