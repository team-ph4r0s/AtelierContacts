package team.pharos.interop

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.DecryptionAuthException

class PharosInteropTest {

    private fun module(appId: String, schemaVersion: Int, text: String): SuiteModuleSnapshot {
        val payload = text.toByteArray(Charsets.UTF_8)
        return SuiteModuleSnapshot(
            appId = appId,
            schemaVersion = schemaVersion,
            payload = payload,
            sha256Hex = PharosSuiteBackupCodec.sha256Hex(payload)
        )
    }

    private fun allSevenModules(): List<SuiteModuleSnapshot> = listOf(
        module("contacts", 3, "contacts-data-vcard-Иван"),
        module("dialer", 2, "dialer-log-+79991234567"),
        module("messages", 1, "messages-sms-hello-Мир"),
        module("calendar", 4, "calendar-events-2026"),
        module("notes", 1, "notes-markdown-Заметка"),
        module("clock", 1, "clock-alarms-07:30"),
        module("files", 2, "files-index-docs/report.pdf")
    )

    private fun buildRawPlainContainer(
        magic: String = PharosSuiteBackupCodec.MAGIC_TEXT,
        version: Int = PharosSuiteBackupCodec.FORMAT_VERSION,
        flags: Int = 0,
        createdAtEpochMillis: Long = 1_735_000_000_000L,
        suiteVersion: String = "1.0.0",
        modules: List<SuiteModuleSnapshot> = emptyList()
    ): ByteArray {
        val magicBytes = magic.toByteArray(Charsets.US_ASCII)
        val suiteVersionBytes = suiteVersion.toByteArray(Charsets.UTF_8)
        val encodedModules = modules.map { snapshot ->
            val idBytes = snapshot.appId.toByteArray(Charsets.UTF_8)
            val digest = MessageDigest.getInstance("SHA-256").digest(snapshot.payload)
            Triple(idBytes, snapshot, digest)
        }
        val totalSize = magicBytes.size + 2 + 2 + 8 + 2 + suiteVersionBytes.size + 4 +
            encodedModules.sumOf { (idBytes, snapshot, digest) ->
                2 + idBytes.size + 4 + 4 + digest.size + snapshot.payload.size
            }
        val buffer = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
        buffer.put(magicBytes)
        buffer.putShort(version.toShort())
        buffer.putShort(flags.toShort())
        buffer.putLong(createdAtEpochMillis)
        buffer.putShort(suiteVersionBytes.size.toShort())
        buffer.put(suiteVersionBytes)
        buffer.putInt(encodedModules.size)
        for ((idBytes, snapshot, digest) in encodedModules) {
            buffer.putShort(idBytes.size.toShort())
            buffer.put(idBytes)
            buffer.putInt(snapshot.schemaVersion)
            buffer.putInt(snapshot.payload.size)
            buffer.put(digest)
            buffer.put(snapshot.payload)
        }
        return buffer.array()
    }

    private fun assertIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for: $label")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private fun assertDecryptionFailure(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected DecryptionAuthException for: $label")
        } catch (_: DecryptionAuthException) {
            // Expected.
        }
    }

    // ---- PharosDeepLink & PharosDeepLinkParser ----

    @Test
    fun allTenDeepLinkVariantsRoundTripUnifiedAndAppUris() {
        val links: List<PharosDeepLink> = listOf(
            PharosDeepLink.OpenContact(contactLookupOrId = "lookup-42"),
            PharosDeepLink.OpenContact(contactLookupOrId = null),
            PharosDeepLink.CreateContact(phone = "+79991234567", name = "Alice"),
            PharosDeepLink.CreateContact(phone = null, name = null),
            PharosDeepLink.DialNumber(phone = "+79991234567"),
            PharosDeepLink.OpenRecordings(filterPhone = "+79991234567"),
            PharosDeepLink.OpenRecordings(filterPhone = null),
            PharosDeepLink.OpenCalendarDate(epochDay = 20_450L),
            PharosDeepLink.OpenCalendarDate(epochDay = null),
            PharosDeepLink.CreateCalendarEvent(title = "Sync Meeting", epochDay = 20_451L),
            PharosDeepLink.CreateCalendarEvent(title = null, epochDay = null),
            PharosDeepLink.OpenNote(noteUid = "note-abc-123", title = "Checklist"),
            PharosDeepLink.OpenNote(noteUid = null, title = null),
            PharosDeepLink.CreateNote(title = "Draft", body = "Line 1 and Line 2"),
            PharosDeepLink.CreateNote(title = null, body = null),
            PharosDeepLink.OpenClockTab(tab = "timers"),
            PharosDeepLink.OpenClockTab(),
            PharosDeepLink.OpenFilesPath(relativePath = "Documents/2026/invoices"),
            PharosDeepLink.OpenFilesPath(relativePath = null),
            PharosDeepLink.OpenSmsThread(phoneOrThreadId = "+79991234567"),
            PharosDeepLink.OpenSmsThread(phoneOrThreadId = null),
            PharosDeepLink.ComposeSms(phone = "+79991234567", body = "Hello"),
            PharosDeepLink.ComposeSms(phone = null, body = null)
        )

        val coveredApps = links.map { it.app.id }.toSet()
        assertEquals(PharosSuiteApps.all.map { it.id }.toSet(), coveredApps)

        for (link in links) {
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            assertTrue("Expected unified scheme for $unified", unified.startsWith("pharos://${link.app.id}/"))
            assertEquals("Unified round-trip failed for $unified", link, PharosDeepLinkParser.parse(unified))

            val appUri = PharosDeepLinkParser.toAppUri(link)
            assertTrue("Expected app scheme for $appUri", appUri.startsWith("${link.app.deepLinkScheme}://"))
            assertEquals("App URI round-trip failed for $appUri", link, PharosDeepLinkParser.parse(appUri))
        }
    }

    @Test
    fun cyrillicAndPlusPhoneUrlEncodeAndRoundTripCleanly() {
        val phone = "+79991234567"
        val cyrillicName = "Мария Соколова"
        val cyrillicTitle = "Встреча по проекту"
        val cyrillicBody = "Позвонить по номеру +79991234567 и обсудить план."

        val links = listOf(
            PharosDeepLink.CreateContact(phone = phone, name = cyrillicName),
            PharosDeepLink.DialNumber(phone = phone),
            PharosDeepLink.OpenRecordings(filterPhone = phone),
            PharosDeepLink.CreateCalendarEvent(title = cyrillicTitle, epochDay = 20_500L),
            PharosDeepLink.OpenNote(noteUid = "заметка-7", title = cyrillicTitle),
            PharosDeepLink.CreateNote(title = cyrillicTitle, body = cyrillicBody)
        )

        for (link in links) {
            val unified = PharosDeepLinkParser.toUnifiedUri(link)
            val appUri = PharosDeepLinkParser.toAppUri(link)

            if (link is PharosDeepLink.DialNumber || link is PharosDeepLink.CreateContact || link is PharosDeepLink.OpenRecordings) {
                assertTrue("Expected encoded '+' in $unified", unified.contains("%2B79991234567"))
                assertTrue("Expected encoded '+' in $appUri", appUri.contains("%2B79991234567"))
            }
            if (link is PharosDeepLink.CreateNote || link is PharosDeepLink.CreateCalendarEvent) {
                assertTrue("Expected percent-encoded UTF-8 in $unified", unified.contains("%"))
                assertFalse("Expected no raw Cyrillic in $unified", unified.any { it in '\u0400'..'\u04FF' })
            }

            assertEquals(link, PharosDeepLinkParser.parse(unified))
            assertEquals(link, PharosDeepLinkParser.parse(appUri))
        }
    }

    @Test
    fun rejectsUnknownSchemeUnknownAppAndUnknownPath() {
        val invalid = listOf(
            "https://contacts/open?id=1",
            "mailto:user@example.com",
            "pharos://unknown/open",
            "pharos-unknown://open",
            "pharos://contacts",
            "pharos://contacts/",
            "pharos://contacts/delete?id=1",
            "pharos-contacts://unknown",
            "pharos://dialer/sms?phone=%2B79991234567",
            "pharos://calendar/delete?day=100",
            "pharos://notes/export",
            "pharos://clock/reset",
            "pharos://files/delete?path=a",
            "pharos://contacts/open/extra"
        )
        for (uri in invalid) {
            assertNull("Expected null for $uri", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun rejectsBlankOverlongControlCharsAndFragments() {
        assertNull(PharosDeepLinkParser.parse(""))
        assertNull(PharosDeepLinkParser.parse("   "))
        assertNull(PharosDeepLinkParser.parse("\t\n"))

        val overMaxUri = "pharos://notes/new?title=${"a".repeat(250)}&body=${"b".repeat(250)}"
        assertTrue(overMaxUri.length > MAX_URI_LENGTH)
        assertNull(PharosDeepLinkParser.parse(overMaxUri))

        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=hello\nworld"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=hello\u0000world"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=hello%0Aworld"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=hello%00world"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/new?title=hello%7Fworld"))
        assertNull(PharosDeepLinkParser.parse("pharos://contacts/open?id=1#section"))
        assertNull(PharosDeepLinkParser.parse("pharos://notes/open?title=a&title=b"))
    }

    @Test
    fun rejectsInvalidEpochDayOverlongParamBlankPhoneAndPathTraversal() {
        assertNull(PharosDeepLinkParser.parse("pharos://calendar/date?day=not-a-day"))
        assertNull(PharosDeepLinkParser.parse("pharos://calendar/date?day=99999999999999999999999"))
        assertNull(PharosDeepLinkParser.parse("pharos://calendar/new?title=Test&day=abc"))

        val atLimit = "a".repeat(MAX_PARAM_LENGTH)
        val atLimitUri = "pharos://notes/new?title=$atLimit"
        assertTrue(atLimitUri.length <= MAX_URI_LENGTH)
        assertEquals(PharosDeepLink.CreateNote(title = atLimit), PharosDeepLinkParser.parse(atLimitUri))

        val overLimit = "a".repeat(MAX_PARAM_LENGTH + 1)
        val overLimitUri = "pharos://notes/new?title=$overLimit"
        assertTrue(overLimitUri.length <= MAX_URI_LENGTH)
        assertNull(PharosDeepLinkParser.parse(overLimitUri))

        assertNull(PharosDeepLinkParser.parse("pharos://dialer/dial"))
        assertNull(PharosDeepLinkParser.parse("pharos://dialer/dial?phone="))
        assertNull(PharosDeepLinkParser.parse("pharos://dialer/dial?phone=%20%20"))

        val traversalUris = listOf(
            "pharos://files/browse?path=../secret",
            "pharos://files/browse?path=docs/../../secret",
            "pharos://files/browse?path=..",
            "pharos://files/browse?path=..%2Fsecret",
            "pharos://files/browse?path=/etc/passwd",
            "pharos://files/browse?path=docs\\secret",
            "pharos://files/browse?path=C:secret"
        )
        for (uri in traversalUris) {
            assertNull("Expected traversal rejection for $uri", PharosDeepLinkParser.parse(uri))
        }
    }

    @Test
    fun createNoteRoundTripsAllFieldsUnifiedAndAppUris() {
        val link = PharosDeepLink.CreateNote(
            title = "Call notes",
            body = "Follow up Friday",
            tags = "work,client",
            label = "VIP",
            contactRef = "lookup-99"
        )

        val unified = PharosDeepLinkParser.toUnifiedUri(link)
        assertTrue(unified.startsWith("pharos://notes/new?"))
        assertTrue(unified.contains("tags=work%2Cclient"))
        assertTrue(unified.contains("label=VIP"))
        assertTrue(unified.contains("contactRef=lookup-99"))
        assertEquals(link, PharosDeepLinkParser.parse(unified))

        val appUri = PharosDeepLinkParser.toAppUri(link)
        assertTrue(appUri.startsWith("pharos-notes://new?"))
        assertTrue(appUri.contains("tags=work%2Cclient"))
        assertTrue(appUri.contains("label=VIP"))
        assertTrue(appUri.contains("contactRef=lookup-99"))
        assertEquals(link, PharosDeepLinkParser.parse(appUri))

        val withBlanks = PharosDeepLink.CreateNote(
            title = "Draft",
            tags = "   ",
            label = "",
            contactRef = " \t "
        )
        val encodedBlanks = PharosDeepLinkParser.toUnifiedUri(withBlanks)
        assertFalse(encodedBlanks.contains("tags="))
        assertFalse(encodedBlanks.contains("label="))
        assertFalse(encodedBlanks.contains("contactRef="))
        assertEquals(PharosDeepLink.CreateNote(title = "Draft"), PharosDeepLinkParser.parse(encodedBlanks))
    }

    @Test
    fun createNoteBackwardCompatibleWithLegacyTitleBodyUris() {
        val legacy = PharosDeepLink.CreateNote(title = "Legacy", body = "Only body")
        val unified = PharosDeepLinkParser.toUnifiedUri(legacy)
        assertFalse(unified.contains("tags="))
        assertFalse(unified.contains("label="))
        assertFalse(unified.contains("contactRef="))

        assertEquals(
            legacy,
            PharosDeepLinkParser.parse("pharos://notes/new?title=Legacy&body=Only%20body")
        )
        assertEquals(
            PharosDeepLink.CreateNote(title = "Legacy"),
            PharosDeepLinkParser.parse("pharos-notes://new?title=Legacy")
        )
        assertEquals(
            PharosDeepLink.CreateNote(),
            PharosDeepLinkParser.parse("pharos://notes/new")
        )
    }

    @Test
    fun createNoteCyrillicTagsLabelAndContactRefRoundTrip() {
        val link = PharosDeepLink.CreateNote(
            title = "Звонок",
            body = "Итоги встречи",
            tags = "работа,клиент,важное",
            label = "Семья",
            contactRef = "контакт-42"
        )

        val unified = PharosDeepLinkParser.toUnifiedUri(link)
        val appUri = PharosDeepLinkParser.toAppUri(link)

        assertTrue("Expected percent-encoded UTF-8 in $unified", unified.contains("%"))
        assertFalse("Expected no raw Cyrillic in $unified", unified.any { it in '\u0400'..'\u04FF' })
        assertTrue("Expected percent-encoded UTF-8 in $appUri", appUri.contains("%"))
        assertFalse("Expected no raw Cyrillic in $appUri", appUri.any { it in '\u0400'..'\u04FF' })

        assertEquals(link, PharosDeepLinkParser.parse(unified))
        assertEquals(link, PharosDeepLinkParser.parse(appUri))
    }

    @Test
    fun createNoteSanitizesAndRejectsControlCharsAndOversizedParams() {
        assertEquals(
            PharosDeepLink.CreateNote(title = "Clean"),
            PharosDeepLinkParser.parse("pharos://notes/new?title=Clean&tags=%20%20&label=%20&contactRef=%20%20")
        )
        assertEquals(
            PharosDeepLink.CreateNote(tags = "work", label = "VIP", contactRef = "ref-1"),
            PharosDeepLinkParser.parse("pharos://notes/new?tags=%20work%20&label=%20VIP%20&contactRef=%20ref-1%20")
        )

        for (param in listOf("tags", "label", "contactRef")) {
            assertNull(PharosDeepLinkParser.parse("pharos://notes/new?$param=a\nb"))
            assertNull(PharosDeepLinkParser.parse("pharos://notes/new?$param=a%0Ab"))
            assertNull(PharosDeepLinkParser.parse("pharos://notes/new?$param=a%00b"))
            assertNull(PharosDeepLinkParser.parse("pharos://notes/new?$param=a%7Fb"))

            val overLimit = "x".repeat(MAX_PARAM_LENGTH + 1)
            val overLimitUri = "pharos://notes/new?$param=$overLimit"
            assertTrue(overLimitUri.length <= MAX_URI_LENGTH)
            assertNull("Expected rejection for oversized $param", PharosDeepLinkParser.parse(overLimitUri))

            val atLimit = "x".repeat(MAX_PARAM_LENGTH)
            val atLimitUri = "pharos://notes/new?$param=$atLimit"
            assertTrue(atLimitUri.length <= MAX_URI_LENGTH)
            val parsedAtLimit = PharosDeepLinkParser.parse(atLimitUri) as PharosDeepLink.CreateNote
            when (param) {
                "tags" -> assertEquals(atLimit, parsedAtLimit.tags)
                "label" -> assertEquals(atLimit, parsedAtLimit.label)
                "contactRef" -> assertEquals(atLimit, parsedAtLimit.contactRef)
            }
        }

        assertEquals(
            "workclient",
            PharosDeepLinkParser.sanitizeBoundedParam("  work\u0000\n\u001Fclient\u007F  ")
        )
        assertNull(PharosDeepLinkParser.sanitizeBoundedParam("  \u0000\n\t\u007F  "))
        assertEquals(
            "z".repeat(MAX_PARAM_LENGTH),
            PharosDeepLinkParser.sanitizeBoundedParam("z".repeat(MAX_PARAM_LENGTH + 50))
        )
        val emojiBoundary = "a".repeat(MAX_PARAM_LENGTH - 1) + "\uD83D\uDE00"
        assertEquals(
            "a".repeat(MAX_PARAM_LENGTH - 1),
            PharosDeepLinkParser.sanitizeBoundedParam(emojiBoundary)
        )
    }

    // ---- PharosSuiteBackupCodec ----

    @Test
    fun encodeAndDecodePlainRoundTripAllSevenModules() {
        val modules = allSevenModules()
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_123_456_789L,
            suiteVersion = "2.4.0",
            modules = modules
        )

        val encoded = PharosSuiteBackupCodec.encodePlain(backup)
        val decoded = PharosSuiteBackupCodec.decodePlain(encoded)

        assertEquals(backup.createdAtEpochMillis, decoded.createdAtEpochMillis)
        assertEquals(backup.suiteVersion, decoded.suiteVersion)
        assertEquals(modules.sortedBy { it.appId }, decoded.modules)
        assertEquals(PharosSuiteBackupCodec.KNOWN_MODULE_IDS, decoded.modules.map { it.appId }.toSet())
    }

    @Test
    fun emptyModulesListRoundTrip() {
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 0L,
            suiteVersion = "1.0.0",
            modules = emptyList()
        )
        val encoded = PharosSuiteBackupCodec.encodePlain(backup)
        val decoded = PharosSuiteBackupCodec.decodePlain(encoded)
        assertEquals(backup, decoded)
    }

    @Test
    fun encodePlainIsDeterministicRegardlessOfModuleOrder() {
        val modules = allSevenModules()
        val forward = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_000_000_000L,
            suiteVersion = "1.5.0",
            modules = modules
        )
        val reversed = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_000_000_000L,
            suiteVersion = "1.5.0",
            modules = modules.reversed()
        )
        val shuffled = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_000_000_000L,
            suiteVersion = "1.5.0",
            modules = listOf(modules[4], modules[1], modules[6], modules[5], modules[0], modules[3], modules[2])
        )

        val encodedForward = PharosSuiteBackupCodec.encodePlain(forward)
        assertArrayEquals(encodedForward, PharosSuiteBackupCodec.encodePlain(reversed))
        assertArrayEquals(encodedForward, PharosSuiteBackupCodec.encodePlain(shuffled))
    }

    @Test
    fun decodePlainRejectsBadMagicVersionFlagsTrailingAndTruncated() {
        val valid = PharosSuiteBackupCodec.encodePlain(
            PharosSuiteBackup(
                createdAtEpochMillis = 1_735_000_000_000L,
                suiteVersion = "1.0.0",
                modules = listOf(module("contacts", 1, "payload"))
            )
        )

        assertIllegalArgument("bad magic") {
            PharosSuiteBackupCodec.decodePlain(buildRawPlainContainer(magic = "BADMAG"))
        }
        assertIllegalArgument("unsupported version") {
            PharosSuiteBackupCodec.decodePlain(buildRawPlainContainer(version = 99))
        }
        assertIllegalArgument("unsupported flags") {
            PharosSuiteBackupCodec.decodePlain(buildRawPlainContainer(flags = 1))
        }
        assertIllegalArgument("trailing byte") {
            PharosSuiteBackupCodec.decodePlain(valid + byteArrayOf(0x42))
        }
        assertIllegalArgument("truncated payload") {
            PharosSuiteBackupCodec.decodePlain(valid.copyOfRange(0, valid.size - 1))
        }
        assertIllegalArgument("truncated header") {
            PharosSuiteBackupCodec.decodePlain(valid.copyOfRange(0, 5))
        }
        assertIllegalArgument("empty buffer") {
            PharosSuiteBackupCodec.decodePlain(ByteArray(0))
        }
    }

    @Test
    fun rejectsDuplicateAppIdTamperedModuleByteNegativeFieldsAndMismatchedSha256() {
        val m1 = module("contacts", 1, "alpha-payload")
        val m1Dup = module("contacts", 2, "beta-payload")

        assertIllegalArgument("duplicate appId on encode") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(100L, "1.0.0", listOf(m1, m1Dup))
            )
        }
        assertIllegalArgument("duplicate appId on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawPlainContainer(modules = listOf(m1, m1Dup))
            )
        }

        val encoded = PharosSuiteBackupCodec.encodePlain(
            PharosSuiteBackup(100L, "1.0.0", listOf(m1))
        )
        val tampered = encoded.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0x01).toByte()
        try {
            PharosSuiteBackupCodec.decodePlain(tampered)
            fail("Expected SHA-256 integrity failure for tampered module byte")
        } catch (error: IllegalArgumentException) {
            assertTrue(
                "Expected SHA-256 message, got: ${error.message}",
                error.message?.contains("SHA-256") == true
            )
        }

        assertIllegalArgument("negative schemaVersion on encode") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(100L, "1.0.0", listOf(module("notes", -1, "x")))
            )
        }
        assertIllegalArgument("negative schemaVersion on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawPlainContainer(modules = listOf(module("notes", -1, "x")))
            )
        }
        assertIllegalArgument("negative createdAtEpochMillis on encode") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(-5L, "1.0.0", emptyList())
            )
        }
        assertIllegalArgument("negative createdAtEpochMillis on decode") {
            PharosSuiteBackupCodec.decodePlain(
                buildRawPlainContainer(createdAtEpochMillis = -5L)
            )
        }

        val mismatched = SuiteModuleSnapshot(
            appId = "notes",
            schemaVersion = 1,
            payload = "hello".toByteArray(Charsets.UTF_8),
            sha256Hex = "0".repeat(64)
        )
        assertIllegalArgument("mismatched sha256Hex on encode") {
            PharosSuiteBackupCodec.encodePlain(
                PharosSuiteBackup(100L, "1.0.0", listOf(mismatched))
            )
        }
    }

    @Test
    fun encryptAndDecryptSuiteVaultRoundTripAndPreservesPassphrase() {
        val backup = PharosSuiteBackup(
            createdAtEpochMillis = 1_735_500_000_000L,
            suiteVersion = "3.0.0",
            modules = allSevenModules()
        )
        val originalPassphrase = "strong-suite-passphrase".toCharArray()
        val expectedPassphrase = originalPassphrase.copyOf()

        val vault = PharosSuiteBackupCodec.encryptSuiteVault(backup, originalPassphrase)
        assertTrue("Caller passphrase must be preserved on encrypt", originalPassphrase.contentEquals(expectedPassphrase))
        assertTrue("Vault must use PHAR02 format", CryptoVaultEngine.isPhar02(vault))

        val decrypted = PharosSuiteBackupCodec.decryptSuiteVault(vault, originalPassphrase)
        assertTrue("Caller passphrase must be preserved on decrypt", originalPassphrase.contentEquals(expectedPassphrase))
        assertEquals(backup.createdAtEpochMillis, decrypted.createdAtEpochMillis)
        assertEquals(backup.suiteVersion, decrypted.suiteVersion)
        assertEquals(backup.modules.sortedBy { it.appId }, decrypted.modules)

        val wrongPassphrase = "wrong-suite-passphrase".toCharArray()
        val expectedWrong = wrongPassphrase.copyOf()
        assertDecryptionFailure("wrong passphrase") {
            PharosSuiteBackupCodec.decryptSuiteVault(vault, wrongPassphrase)
        }
        assertTrue("Caller wrong passphrase must be preserved", wrongPassphrase.contentEquals(expectedWrong))
    }

    @Test
    fun encryptSuiteVaultRejectsShortPassphraseAndDecryptRejectsNonPhar02() {
        val backup = PharosSuiteBackup(100L, "1.0.0", emptyList())
        val shortPassphrase = "a".repeat(PharosSuiteBackupCodec.MIN_PASSPHRASE_LENGTH - 1).toCharArray()
        val expectedShort = shortPassphrase.copyOf()
        assertIllegalArgument("short passphrase") {
            PharosSuiteBackupCodec.encryptSuiteVault(backup, shortPassphrase)
        }
        assertTrue("Short passphrase must be preserved", shortPassphrase.contentEquals(expectedShort))

        val plainBytes = PharosSuiteBackupCodec.encodePlain(backup)
        val validPassphrase = "valid-passphrase-123".toCharArray()
        assertDecryptionFailure("plain PHSTE1 passed to decryptSuiteVault") {
            PharosSuiteBackupCodec.decryptSuiteVault(plainBytes, validPassphrase)
        }
    }

    // ---- PharosSuiteApps ----

    @Test
    fun suiteAppsHaveUniqueIdsPackageIdsAndDeepLinkSchemes() {
        val apps = PharosSuiteApps.all
        assertEquals(7, apps.size)
        assertEquals(7, apps.map { it.id }.toSet().size)
        assertEquals(7, apps.map { it.packageId }.toSet().size)
        assertEquals(7, apps.map { it.deepLinkScheme }.toSet().size)
        assertEquals(PharosSuiteBackupCodec.KNOWN_MODULE_IDS, apps.map { it.id }.toSet())

        for (app in apps) {
            assertEquals(app, PharosSuiteApps.byId(app.id))
            assertEquals(app, PharosSuiteApps.byPackageId(app.packageId))
            assertNotNull(app.deepLinkUri("open"))
            assertTrue(app.deepLinkUri("/open").startsWith("${app.deepLinkScheme}://open"))
        }
        assertNull(PharosSuiteApps.byId("nonexistent"))
        assertNull(PharosSuiteApps.byPackageId("team.pharos.nonexistent"))
    }

    @Test
    fun deepLinkEventGeneratesStrictlyIncreasingDistinctIdsForSameLink() {
        val contactLink = PharosDeepLink.OpenContact(contactLookupOrId = "lookup-42")
        val first = DeepLinkEvent.next(contactLink)
        val second = DeepLinkEvent.next(contactLink)
        val third = DeepLinkEvent.next(PharosDeepLink.OpenNote(noteUid = "note-1"))

        assertEquals(contactLink, first.link)
        assertEquals(contactLink, second.link)
        assertTrue("Expected first id > 0", first.id > 0L)
        assertTrue("Expected strictly increasing ids", second.id > first.id && third.id > second.id)
        assertFalse("Identical links must produce distinct events", first == second)
    }

    @Test
    fun suiteBackupCodecRejectsControlCharsAndUntrimmedAppId() {
        val controlValues = listOf("1.0\n0", "1.0\u0000", "1.0\u001F", "1.0\u007F")
        for (bad in controlValues) {
            assertIllegalArgument("encode suiteVersion control char") {
                PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(100L, bad, emptyList()))
            }
            assertIllegalArgument("decode suiteVersion control char") {
                PharosSuiteBackupCodec.decodePlain(buildRawPlainContainer(suiteVersion = bad))
            }
            assertIllegalArgument("encode appId control char") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(100L, "1.0.0", listOf(module(bad, 1, "x")))
                )
            }
            assertIllegalArgument("decode appId control char") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawPlainContainer(modules = listOf(module(bad, 1, "x")))
                )
            }
        }

        for (untrimmed in listOf(" notes", "notes ", "\tnotes")) {
            assertIllegalArgument("encode untrimmed appId '$untrimmed'") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(100L, "1.0.0", listOf(module(untrimmed, 1, "x")))
                )
            }
            assertIllegalArgument("decode untrimmed appId '$untrimmed'") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawPlainContainer(modules = listOf(module(untrimmed, 1, "x")))
                )
            }
        }
    }

    @Test
    fun decodePlainFailsCleanlyOnLaterModuleIntegrityErrorAndDecryptUsesBoundedStream() {
        val first = module("calendar", 1, "calendar-payload")
        val second = module("notes", 1, "notes-payload")
        val encoded = PharosSuiteBackupCodec.encodePlain(
            PharosSuiteBackup(1_735_000_000_000L, "1.0.0", listOf(first, second))
        )
        val tamperedSecond = encoded.copyOf().also {
            it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte()
        }
        assertIllegalArgument("tampered second module payload") {
            PharosSuiteBackupCodec.decodePlain(tamperedSecond)
        }

        val passphrase = "bounded-stream-passphrase".toCharArray()
        val backup = PharosSuiteBackup(1_735_000_000_000L, "1.0.0", listOf(first, second))
        val vault = PharosSuiteBackupCodec.encryptSuiteVault(backup, passphrase)
        val decrypted = PharosSuiteBackupCodec.decryptSuiteVault(vault, passphrase)
        assertEquals(backup.modules, decrypted.modules)

        val truncatedVault = vault.copyOfRange(0, vault.size - 16)
        assertDecryptionFailure("truncated PHAR02 vault") {
            PharosSuiteBackupCodec.decryptSuiteVault(truncatedVault, passphrase)
        }
    }

    @Test
    fun suiteBackupCodecRejectsBidiAndPathSeparatorAppIdsAndInvalidHex() {
        val bidiValues = listOf(
            "notes\u202Etxt",
            "\u202Anotes",
            "notes\u2066",
            "notes\u2069",
            "notes\u200E",
            "notes\u200F"
        )
        for (bad in bidiValues) {
            assertIllegalArgument("encode appId bidi char") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(100L, "1.0.0", listOf(module(bad, 1, "x")))
                )
            }
            assertIllegalArgument("decode appId bidi char") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawPlainContainer(modules = listOf(module(bad, 1, "x")))
                )
            }
            assertIllegalArgument("encode suiteVersion bidi char") {
                PharosSuiteBackupCodec.encodePlain(PharosSuiteBackup(100L, bad, emptyList()))
            }
            assertIllegalArgument("decode suiteVersion bidi char") {
                PharosSuiteBackupCodec.decodePlain(buildRawPlainContainer(suiteVersion = bad))
            }
        }

        val pathValues = listOf("a/b", "a\\b", "..", "a..b", ".", "../notes")
        for (bad in pathValues) {
            assertIllegalArgument("encode appId path char '$bad'") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(100L, "1.0.0", listOf(module(bad, 1, "x")))
                )
            }
            assertIllegalArgument("decode appId path char '$bad'") {
                PharosSuiteBackupCodec.decodePlain(
                    buildRawPlainContainer(modules = listOf(module(bad, 1, "x")))
                )
            }
        }

        val payload = "hex-check".toByteArray(Charsets.UTF_8)
        val validHex = PharosSuiteBackupCodec.sha256Hex(payload)
        // Uppercase valid SHA-256 hex is accepted.
        val upperEncoded = PharosSuiteBackupCodec.encodePlain(
            PharosSuiteBackup(
                100L,
                "1.0.0",
                listOf(SuiteModuleSnapshot("notes", 1, payload, validHex.uppercase(Locale.ROOT)))
            )
        )
        assertEquals(1, PharosSuiteBackupCodec.decodePlain(upperEncoded).modules.size)

        val badHexValues = listOf(
            "not-hex",
            validHex.dropLast(1),
            validHex + "0",
            "g".repeat(64)
        )
        for (badHex in badHexValues) {
            assertIllegalArgument("encode invalid sha256Hex '$badHex'") {
                PharosSuiteBackupCodec.encodePlain(
                    PharosSuiteBackup(
                        100L,
                        "1.0.0",
                        listOf(SuiteModuleSnapshot("notes", 1, payload, badHex))
                    )
                )
            }
        }
    }
}
