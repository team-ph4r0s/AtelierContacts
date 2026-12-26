package team.pharos.calendar

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.calendar.data.CalendarEventEntity
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.calendar.data.LocalCalendarEntity
import team.pharos.calendar.sync.CalendarSyncCodec
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.calendar.sync.CalendarSyncSnapshot
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class CalendarBackupSecurityTest {

    // region PHAR02 .phvault Round-Trip & Confidentiality

    @Test
    fun phar02RoundTrip_preservesCyrillicEmojiDstRruleExdateRemindersCalendarsAndTemplatesWithZeroLeakage() {
        val snapshot = richSecuritySnapshot()
        val encodedPlain = CalendarSyncCodec.encode(snapshot)

        val passphrase = VALID_PASSPHRASE.toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(
            plaintext = encodedPlain,
            password = passphrase,
            iterations = TEST_KDF_ITERATIONS
        )
        assertTrue("Encrypt must wipe caller passphrase buffer", passphrase.all { it == '\u0000' })
        assertTrue("Expected PHAR02 magic header", CryptoVaultEngine.isPhar02(encrypted))
        assertArrayEquals(PHAR02_MAGIC, encrypted.copyOfRange(0, PHAR02_MAGIC.size))

        val secondPassphrase = VALID_PASSPHRASE.toCharArray()
        val encryptedSecond = PharosVaultStream.encryptBytes(
            plaintext = encodedPlain,
            password = secondPassphrase,
            iterations = TEST_KDF_ITERATIONS
        )
        assertFalse(
            "Encrypting identical plaintext twice must produce distinct PHAR02 salt/nonce/ciphertext",
            encrypted.contentEquals(encryptedSecond)
        )

        val sensitiveMarkers = listOf(
            CalendarSyncCodec.MAGIC_TEXT,
            "Личный",
            "Работа",
            "Проект «Север»",
            "📅",
            "🚀",
            "Встреча по релизу",
            "🔐",
            "секретная повестка",
            "uid-dst-spring-01",
            "uid-dst-autumn-02",
            "Europe/Berlin",
            "America/New_York",
            "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=10",
            "1775520000000",
            "1776124800000",
            "olga@example.org",
            "note-secret-77",
            "Фокус-сессия",
            "Шаблон с напоминанием",
            "Переговорная №5"
        )
        for (marker in sensitiveMarkers) {
            assertFalse(
                "Plaintext marker '$marker' must not appear in PHAR02 ciphertext",
                containsUtf8(encrypted, marker)
            )
        }

        val decryptPass = VALID_PASSPHRASE.toCharArray()
        val decrypted = PharosVaultStream.decryptBytes(encrypted, decryptPass)
        assertTrue("Decrypt must wipe caller passphrase buffer", decryptPass.all { it == '\u0000' })

        val restored = CalendarSyncCodec.decode(decrypted)
        assertEquals(snapshot.calendars.sortedBy { it.id }, restored.calendars)
        assertEquals(snapshot.events.sortedBy { it.uid }, restored.events)
        assertEquals(snapshot.templates.sortedBy { it.id }, restored.templates)

        val dstSpring = restored.events.first { it.uid == "uid-dst-spring-01" }
        assertEquals("Europe/Berlin", dstSpring.timeZoneId)
        assertEquals("FREQ=WEEKLY;BYDAY=TU,TH;COUNT=10", dstSpring.rrule)
        assertEquals("1775520000000,1776124800000", dstSpring.exdates)
        assertEquals("1776729600000", dstSpring.rdates)
        assertEquals(15, dstSpring.reminderMinutes)
        assertEquals("note-secret-77", dstSpring.linkedNoteId)
        assertEquals(42L, dstSpring.systemEventId)

        val dstAutumn = restored.events.first { it.uid == "uid-dst-autumn-02" }
        assertEquals("America/New_York", dstAutumn.timeZoneId)
        assertEquals(0, dstAutumn.reminderMinutes)
        assertTrue(dstAutumn.isTask)
        assertTrue(dstAutumn.isCompleted)
    }

    @Test
    fun phar02MultiChunkStreamRoundTrip_preservesLargeCalendarSnapshot() {
        val base = richSecuritySnapshot()
        val expandedEvents = base.events + (1..24).map { index ->
            CalendarEventEntity(
                id = 100L + index,
                uid = "uid-chunk-event-%02d".format(index),
                calendarId = if (index % 2 == 0) 2L else 1L,
                title = "Событие №$index 🗓️",
                description = "Детальное описание блока $index — ".repeat(8),
                location = "Зал $index",
                startEpochMillis = BASE_MILLIS + index * 3_600_000L,
                endEpochMillis = BASE_MILLIS + index * 3_600_000L + 1_800_000L,
                timeZoneId = "Europe/Moscow",
                isAllDay = false,
                rrule = if (index % 3 == 0) "FREQ=DAILY;COUNT=5" else null,
                exdates = if (index % 3 == 0) "${BASE_MILLIS + 86_400_000L}" else "",
                reminderMinutes = index * 5,
                updatedAtMillis = BASE_MILLIS + index * 1_000L
            )
        }
        val largeSnapshot = base.copy(events = expandedEvents)
        val plain = CalendarSyncCodec.encode(largeSnapshot)
        assertTrue(
            "Expected snapshot plaintext to span multiple MIN_CHUNK_SIZE chunks",
            plain.size > 1_024 * 2
        )

        val ciphertextOut = ByteArrayOutputStream()
        PharosVaultStream.encryptStream(
            input = ByteArrayInputStream(plain),
            output = ciphertextOut,
            password = VALID_PASSPHRASE.toCharArray(),
            chunkSize = 1_024,
            iterations = TEST_KDF_ITERATIONS
        )
        val vault = ciphertextOut.toByteArray()
        assertFalse(
            "Plaintext event title must not leak into multi-chunk PHAR02 ciphertext",
            containsUtf8(vault, "Событие №12")
        )

        val plaintextOut = ByteArrayOutputStream()
        PharosVaultStream.decryptStream(
            input = ByteArrayInputStream(vault),
            output = plaintextOut,
            password = VALID_PASSPHRASE.toCharArray()
        )
        val restored = CalendarSyncCodec.decode(plaintextOut.toByteArray())
        assertEquals(largeSnapshot.events.sortedBy { it.uid }, restored.events)
        assertEquals(largeSnapshot.calendars.sortedBy { it.id }, restored.calendars)
        assertEquals(largeSnapshot.templates.sortedBy { it.id }, restored.templates)
    }

    // endregion

    // region Tamper, Truncation, Trailing Bytes & Wrong Passphrase

    @Test
    fun singleBitFlipsAcrossHeaderSaltNonceChunkLenCiphertextAndTag_throwWithZeroBytesEmitted() {
        val plain = CalendarSyncCodec.encode(richSecuritySnapshot())
        val vault = PharosVaultStream.encryptBytes(
            plaintext = plain,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )
        assertTrue("Expected single-chunk PHAR02 vault > 80 bytes", vault.size > PHAR02_HEADER_BYTES + 20)

        val chunkLenStart = PHAR02_HEADER_BYTES
        val ciphertextStart = PHAR02_HEADER_BYTES + CHUNK_LEN_BYTES
        val tagStart = vault.size - GCM_TAG_BYTES
        val ciphertextMid = ciphertextStart + (tagStart - ciphertextStart) / 2

        val tamperTargets = linkedMapOf(
            "magic-start" to (0 to 0x01),
            "magic-end" to (5 to 0x02),
            "version" to (6 to 0x01),
            "kdf-id" to (7 to 0x01),
            "iterations-msb" to (8 to 0x80),
            "iterations-lsb" to (11 to 0x01),
            "chunk-size-msb" to (12 to 0x80),
            "chunk-size-lsb" to (15 to 0x01),
            "salt-start" to (16 to 0x01),
            "salt-mid" to (32 to 0x40),
            "salt-end" to (47 to 0x80),
            "nonce-start" to (48 to 0x01),
            "nonce-mid" to (54 to 0x10),
            "nonce-end" to (59 to 0x80),
            "chunk-len-msb" to (chunkLenStart to 0x80),
            "chunk-len-lsb" to (chunkLenStart + 3 to 0x01),
            "ciphertext-start" to (ciphertextStart to 0x01),
            "ciphertext-mid" to (ciphertextMid to 0x20),
            "ciphertext-end" to (tagStart - 1 to 0x80),
            "gcm-tag-start" to (tagStart to 0x01),
            "gcm-tag-mid" to (tagStart + 8 to 0x08),
            "gcm-tag-end" to (vault.size - 1 to 0x80)
        )

        for ((label, offsetAndMask) in tamperTargets) {
            val (offset, mask) = offsetAndMask
            val tampered = vault.copyOf()
            tampered[offset] = (tampered[offset].toInt() xor mask).toByte()
            assertDecryptStreamFailsWithZeroBytes(label, tampered, VALID_PASSPHRASE)
        }
    }

    @Test
    fun truncationTrailingBytesAndInvalidMagic_throwWithZeroBytesEmitted() {
        val plain = CalendarSyncCodec.encode(richSecuritySnapshot())
        val vault = PharosVaultStream.encryptBytes(
            plaintext = plain,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )

        val truncationLengths = listOf(
            0,
            1,
            5,
            6,
            7,
            16,
            48,
            PHAR02_HEADER_BYTES - 1,
            PHAR02_HEADER_BYTES,
            PHAR02_HEADER_BYTES + 1,
            PHAR02_HEADER_BYTES + CHUNK_LEN_BYTES - 1,
            PHAR02_HEADER_BYTES + CHUNK_LEN_BYTES,
            vault.size / 2,
            vault.size - GCM_TAG_BYTES - 1,
            vault.size - GCM_TAG_BYTES,
            vault.size - 1
        )
        for (length in truncationLengths) {
            assertDecryptStreamFailsWithZeroBytes(
                label = "truncated-at-$length",
                inputBytes = vault.copyOf(length),
                passphrase = VALID_PASSPHRASE
            )
        }

        val trailingVariants = linkedMapOf(
            "trailing-1-byte" to (vault + byteArrayOf(0x00)),
            "trailing-4-bytes" to (vault + byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())),
            "trailing-32-bytes" to (vault + ByteArray(32) { it.toByte() }),
            "trailing-duplicate-chunk" to (vault + vault.copyOfRange(PHAR02_HEADER_BYTES, vault.size))
        )
        for ((label, candidate) in trailingVariants) {
            assertDecryptStreamFailsWithZeroBytes(label, candidate, VALID_PASSPHRASE)
        }

        assertDecryptStreamFailsWithZeroBytes("raw-phcal1-plaintext", plain, VALID_PASSPHRASE)
        assertDecryptStreamFailsWithZeroBytes(
            "unsupported-magic",
            "ATEL01".toByteArray(StandardCharsets.US_ASCII) + ByteArray(64),
            VALID_PASSPHRASE
        )
    }

    @Test
    fun multiChunkCleanTruncationAfterChunk0_failsFinalFlagAadWithZeroBytesEmitted() {
        val plain = ByteArray(1_024 + 256) { index ->
            ((index * 31 + 7) and 0xFF).toByte()
        }
        val cipherOut = ByteArrayOutputStream()
        PharosVaultStream.encryptStream(
            input = ByteArrayInputStream(plain),
            output = cipherOut,
            password = VALID_PASSPHRASE.toCharArray(),
            chunkSize = 1_024,
            iterations = TEST_KDF_ITERATIONS
        )
        val vault = cipherOut.toByteArray()
        val chunk0Len = ByteBuffer.wrap(vault, PHAR02_HEADER_BYTES, Int.SIZE_BYTES).int
        val truncatedAfterChunk0 = vault.copyOf(PHAR02_HEADER_BYTES + Int.SIZE_BYTES + chunk0Len)

        assertDecryptStreamFailsWithZeroBytes(
            label = "multi-chunk-truncated-between-chunk-0-and-1",
            inputBytes = truncatedAfterChunk0,
            passphrase = VALID_PASSPHRASE
        )
    }

    @Test
    fun wrongPassphrase_throwsDecryptionAuthExceptionEmitsZeroBytesAndWipesBuffer() {
        val plain = CalendarSyncCodec.encode(richSecuritySnapshot())
        val vault = PharosVaultStream.encryptBytes(
            plaintext = plain,
            password = VALID_PASSPHRASE.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )

        val wrong = "incorrect-calendar-passphrase".toCharArray()
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(ByteArrayInputStream(vault), output, wrong)
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
        assertEquals("Zero partial bytes may be emitted on wrong passphrase", 0, output.size())
        assertTrue("Passphrase buffer must be wiped after decrypt failure", wrong.all { it == '\u0000' })
    }

    // endregion

    // region SyncEngine Failure Atomicity

    @Test
    fun syncEngineFailures_preserveLocalCalendarEntitiesAndHlcAtomically() = runTest {
        val clock = HybridLogicalClock(nodeId = "cal-sec-local", nowMillis = { BASE_MILLIS })
        val localEntities = CalendarSyncCodec.toSyncEntities(richSecuritySnapshot(), clock)
        val committedHlc = clock.current()
        val hlcStore = RecordingHlcStore(stored = committedHlc)
        val engine = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "cal-sec-local",
            clock = clock,
            hlcStore = hlcStore
        )

        // 1. Wrong passphrase
        val validRemoteBlob = buildSignedEncryptedSnapshot(
            appId = CalendarSyncController.APP_ID,
            deviceId = "cal-sec-remote",
            hlcTimestamp = HlcTimestamp(BASE_MILLIS + 30_000L, 1, "cal-sec-remote").toString(),
            entities = localEntities,
            passphrase = VALID_PASSPHRASE
        )
        val authStorage = TrackingRemoteStorage(blob = validRemoteBlob)
        val (authResult, authReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = authStorage,
            passphraseProvider = { "wrong-sync-passphrase".toCharArray() }
        )
        assertFailureAtomic(
            expectedReason = SyncFailureReason.AUTH_FAILED,
            result = authResult,
            localEntities = localEntities,
            returnedEntities = authReturned,
            expectedHlc = committedHlc,
            hlcStore = hlcStore,
            clock = clock,
            storage = authStorage,
            expectedUploads = 0
        )

        // 2. Corrupt snapshot (valid PHAR02 wrapper around malformed JSON)
        val corruptJsonStorage = TrackingRemoteStorage(
            blob = PharosVaultStream.encryptBytes(
                plaintext = "{corrupt-calendar-snapshot".toByteArray(StandardCharsets.UTF_8),
                password = VALID_PASSPHRASE.toCharArray(),
                iterations = TEST_KDF_ITERATIONS
            )
        )
        val (corruptResult, corruptReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = corruptJsonStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailureAtomic(
            expectedReason = SyncFailureReason.CORRUPT_SNAPSHOT,
            result = corruptResult,
            localEntities = localEntities,
            returnedEntities = corruptReturned,
            expectedHlc = committedHlc,
            hlcStore = hlcStore,
            clock = clock,
            storage = corruptJsonStorage,
            expectedUploads = 0
        )

        // 3. Corrupt snapshot (tampered SHA-256 digest inside valid JSON envelope)
        val tamperedDigestSnapshot = SyncSnapshot(
            appId = CalendarSyncController.APP_ID,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION,
            deviceId = "cal-sec-remote",
            hlcTimestamp = HlcTimestamp(BASE_MILLIS + 40_000L, 1, "cal-sec-remote").toString(),
            entities = emptyList(),
            sha256 = "0".repeat(64)
        )
        val tamperedDigestStorage = TrackingRemoteStorage(
            blob = PharosVaultStream.encryptBytes(
                plaintext = tamperedDigestSnapshot.toJsonBytes(),
                password = VALID_PASSPHRASE.toCharArray(),
                iterations = TEST_KDF_ITERATIONS
            )
        )
        val (digestResult, digestReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = tamperedDigestStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailureAtomic(
            expectedReason = SyncFailureReason.CORRUPT_SNAPSHOT,
            result = digestResult,
            localEntities = localEntities,
            returnedEntities = digestReturned,
            expectedHlc = committedHlc,
            hlcStore = hlcStore,
            clock = clock,
            storage = tamperedDigestStorage,
            expectedUploads = 0
        )

        // 4. Wrong appId snapshot
        val mismatchStorage = TrackingRemoteStorage(
            blob = buildSignedEncryptedSnapshot(
                appId = "notes",
                deviceId = "cal-sec-remote",
                hlcTimestamp = HlcTimestamp(BASE_MILLIS + 50_000L, 2, "cal-sec-remote").toString(),
                entities = localEntities,
                passphrase = VALID_PASSPHRASE
            )
        )
        val (mismatchResult, mismatchReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = mismatchStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailureAtomic(
            expectedReason = SyncFailureReason.APP_MISMATCH,
            result = mismatchResult,
            localEntities = localEntities,
            returnedEntities = mismatchReturned,
            expectedHlc = committedHlc,
            hlcStore = hlcStore,
            clock = clock,
            storage = mismatchStorage,
            expectedUploads = 0
        )

        // 5. Upload failure
        val uploadFailStorage = TrackingRemoteStorage(blob = null, uploadResult = false)
        val (uploadResult, uploadReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = uploadFailStorage,
            passphraseProvider = { VALID_PASSPHRASE.toCharArray() }
        )
        assertFailureAtomic(
            expectedReason = SyncFailureReason.UPLOAD_FAILED,
            result = uploadResult,
            localEntities = localEntities,
            returnedEntities = uploadReturned,
            expectedHlc = committedHlc,
            hlcStore = hlcStore,
            clock = clock,
            storage = uploadFailStorage,
            expectedUploads = 1
        )
    }

    // endregion

    // region Static Source Checks

    @Test
    fun calendarSyncControllerExportToSaf_encryptsBeforeOpenTruncatedOutputStreamWithoutDirectOpenOutputStream() {
        val source = readProjectSource(
            "src/main/java/team/pharos/calendar/sync/CalendarSyncController.kt",
            "app-calendar/src/main/java/team/pharos/calendar/sync/CalendarSyncController.kt"
        )
        val exportBody = stripComments(extractFunctionBody(source, "suspend fun exportToSaf("))

        assertFalse(
            "CalendarSyncController.exportToSaf must not call openOutputStream( directly",
            exportBody.contains("openOutputStream(")
        )

        val openTruncatedIdx = exportBody.indexOf("SafFileHelper.openTruncatedOutputStream(")
        assertTrue(
            "CalendarSyncController.exportToSaf must open destination via SafFileHelper.openTruncatedOutputStream",
            openTruncatedIdx >= 0
        )

        val encryptIdx = listOf(
            "exportEncryptedVault(",
            "exportEncryptedBytes(",
            "PharosVaultStream.encryptBytes(",
            "PharosVaultStream.encryptStream("
        ).map(exportBody::indexOf)
            .filter { it >= 0 }
            .minOrNull() ?: -1

        assertTrue(
            "CalendarSyncController.exportToSaf must encrypt payload before opening destination stream",
            encryptIdx >= 0
        )
        assertTrue(
            "CalendarSyncController.exportToSaf must encrypt BEFORE calling SafFileHelper.openTruncatedOutputStream",
            encryptIdx < openTruncatedIdx
        )
        assertNotEquals(openTruncatedIdx, encryptIdx)
    }

    @Test
    fun calendarWidgetUpdater_usesRunCatchingCancellableForSuspendLoads() {
        val source = readProjectSource(
            "src/main/java/team/pharos/calendar/widget/CalendarWidgetUpdater.kt",
            "app-calendar/src/main/java/team/pharos/calendar/widget/CalendarWidgetUpdater.kt"
        )
        val loaderBody = stripComments(extractFunctionBody(source, "internal suspend fun loadVisibleEventsInWindow("))

        assertTrue(
            "CalendarWidgetUpdater.loadVisibleEventsInWindow must use runCatchingCancellable",
            loaderBody.contains("runCatchingCancellable")
        )
        assertFalse(
            "CalendarWidgetUpdater.loadVisibleEventsInWindow must not swallow CancellationException via bare runCatching",
            Regex("""\brunCatching\s*[{(]""").containsMatchIn(loaderBody)
        )
    }

    // endregion

    // region Fixtures & Helpers

    private fun richSecuritySnapshot(): CalendarSyncSnapshot {
        val berlinSpringStart = ZonedDateTime.of(2026, 3, 29, 1, 30, 0, 0, ZoneId.of("Europe/Berlin"))
            .toInstant()
            .toEpochMilli()
        val nyAutumnStart = ZonedDateTime.of(2026, 11, 1, 0, 30, 0, 0, ZoneId.of("America/New_York"))
            .toInstant()
            .toEpochMilli()

        val calendars = listOf(
            LocalCalendarEntity(
                id = 1L,
                name = "Личный 📅",
                colorArgb = 0xFF0F766E.toInt(),
                isVisible = true,
                isDefault = true,
                isPrivate = true
            ),
            LocalCalendarEntity(
                id = 2L,
                name = "Работа / Проект «Север» 🚀",
                colorArgb = 0xFF1D4ED8.toInt(),
                isVisible = false,
                isDefault = false,
                isPrivate = true
            )
        )
        val events = listOf(
            CalendarEventEntity(
                id = 10L,
                uid = "uid-dst-spring-01",
                calendarId = 2L,
                title = "Встреча по релизу 🔐",
                description = "Синхронизация: секретная повестка\nПроверка DST-перехода",
                location = "Переговорная №5 — Берлин",
                startEpochMillis = berlinSpringStart,
                endEpochMillis = berlinSpringStart + 5_400_000L,
                timeZoneId = "Europe/Berlin",
                isAllDay = false,
                rrule = "FREQ=WEEKLY;BYDAY=TU,TH;COUNT=10",
                exdates = "1775520000000,1776124800000",
                rdates = "1776729600000",
                reminderMinutes = 15,
                isTask = false,
                isCompleted = false,
                attendees = "olga@example.org\nivan@example.org",
                linkedNoteId = "note-secret-77",
                systemEventId = 42L,
                updatedAtMillis = BASE_MILLIS + 1_000L
            ),
            CalendarEventEntity(
                id = 20L,
                uid = "uid-dst-autumn-02",
                calendarId = 1L,
                title = "Контрольная проверка ⏰",
                description = "Осенний перевод часов и задача без сдвигов",
                location = "Нью-Йорк",
                startEpochMillis = nyAutumnStart,
                endEpochMillis = nyAutumnStart + 3_600_000L,
                timeZoneId = "America/New_York",
                isAllDay = false,
                rrule = null,
                exdates = "",
                rdates = "",
                reminderMinutes = 0,
                isTask = true,
                isCompleted = true,
                attendees = "",
                linkedNoteId = null,
                systemEventId = null,
                updatedAtMillis = BASE_MILLIS + 2_000L
            )
        )
        val templates = listOf(
            EventTemplateEntity(
                id = 1L,
                title = "Фокус-сессия 🧠",
                durationMinutes = 90,
                calendarId = 2L,
                location = "Кабинет",
                description = "Шаблон с напоминанием",
                reminderMinutes = 10,
                isAllDay = false
            ),
            EventTemplateEntity(
                id = 2L,
                title = "Выходной день 🌴",
                durationMinutes = 1_440,
                calendarId = 1L,
                location = "",
                description = "Весь день без уведомления",
                reminderMinutes = null,
                isAllDay = true
            )
        )
        return CalendarSyncSnapshot(
            calendars = calendars,
            events = events,
            templates = templates
        )
    }

    private fun assertDecryptStreamFailsWithZeroBytes(
        label: String,
        inputBytes: ByteArray,
        passphrase: String
    ) {
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(inputBytes),
                output = output,
                password = passphrase.toCharArray()
            )
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
        assertEquals("Partial plaintext emitted for $label", 0, output.size())
    }

    private fun assertFailureAtomic(
        expectedReason: SyncFailureReason,
        result: SyncResult,
        localEntities: List<SyncEntity>,
        returnedEntities: List<SyncEntity>,
        expectedHlc: HlcTimestamp,
        hlcStore: RecordingHlcStore,
        clock: HybridLogicalClock,
        storage: TrackingRemoteStorage,
        expectedUploads: Int
    ) {
        assertTrue("Expected SyncResult.Failure($expectedReason), got $result", result is SyncResult.Failure)
        assertEquals(expectedReason, (result as SyncResult.Failure).reason)
        assertSame("Failure must return original local entities reference", localEntities, returnedEntities)
        assertEquals("HLC must remain unchanged on $expectedReason", expectedHlc, hlcStore.stored)
        assertEquals("HLC save must not be called on $expectedReason", 0, hlcStore.saveCount)
        assertEquals("In-memory clock must remain unchanged on $expectedReason", expectedHlc, clock.current())
        assertEquals("Unexpected upload count on $expectedReason", expectedUploads, storage.uploadCount)
    }

    private fun buildSignedEncryptedSnapshot(
        appId: String,
        deviceId: String,
        hlcTimestamp: String,
        entities: List<SyncEntity>,
        passphrase: String
    ): ByteArray {
        val unsigned = SyncSnapshot(
            appId = appId,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION,
            deviceId = deviceId,
            hlcTimestamp = hlcTimestamp,
            entities = entities,
            sha256 = ""
        )
        val digestHex = SyncSnapshot.computeSha256Hex(unsigned.toJsonBytes())
        val signedPlain = unsigned.copy(sha256 = digestHex).toJsonBytes()
        return PharosVaultStream.encryptBytes(
            plaintext = signedPlain,
            password = passphrase.toCharArray(),
            iterations = TEST_KDF_ITERATIONS
        )
    }

    private fun readProjectSource(vararg candidates: String): String {
        val file = candidates.map(::File).firstOrNull(File::isFile)
            ?: error("Source file not found in any candidate path: ${candidates.joinToString()}")
        return file.readText(StandardCharsets.UTF_8)
    }

    private fun extractFunctionBody(source: String, signaturePrefix: String): String {
        val start = source.indexOf(signaturePrefix)
        assertTrue("Function signature not found: $signaturePrefix", start >= 0)
        val paramsOpen = source.indexOf('(', start)
        assertTrue("Opening parenthesis not found for $signaturePrefix", paramsOpen >= 0)
        var parenDepth = 0
        var idx = paramsOpen
        while (idx < source.length) {
            when (source[idx]) {
                '(' -> parenDepth++
                ')' -> {
                    parenDepth--
                    if (parenDepth == 0) break
                }
            }
            idx++
        }
        val bodyOpen = source.indexOf('{', idx)
        assertTrue("Opening brace not found for $signaturePrefix", bodyOpen >= 0)

        var depth = 0
        var i = bodyOpen
        while (i < source.length) {
            val next = skipNonCode(source, i)
            if (next != i) {
                i = next
                continue
            }
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(bodyOpen, i + 1)
                }
            }
            i++
        }
        error("Unclosed function body for $signaturePrefix")
    }

    private fun stripComments(code: String): String {
        val out = StringBuilder(code.length)
        var i = 0
        while (i < code.length) {
            when {
                code.startsWith("//", i) -> {
                    val newline = code.indexOf('\n', i + 2)
                    i = if (newline < 0) code.length else newline
                }
                code.startsWith("/*", i) -> {
                    val close = code.indexOf("*/", i + 2)
                    i = if (close < 0) code.length else close + 2
                }
                code.startsWith("\"\"\"", i) -> {
                    val close = code.indexOf("\"\"\"", i + 3)
                    val end = if (close < 0) code.length else close + 3
                    out.append(code, i, end)
                    i = end
                }
                code[i] == '"' -> {
                    out.append(code[i++])
                    while (i < code.length) {
                        val ch = code[i++]
                        out.append(ch)
                        if (ch == '\\' && i < code.length) {
                            out.append(code[i++])
                        } else if (ch == '"') {
                            break
                        }
                    }
                }
                else -> out.append(code[i++])
            }
        }
        return out.toString()
    }

    private fun skipNonCode(source: String, start: Int): Int {
        if (source.startsWith("//", start)) {
            val newline = source.indexOf('\n', start + 2)
            return if (newline < 0) source.length else newline + 1
        }
        if (source.startsWith("/*", start)) {
            val close = source.indexOf("*/", start + 2)
            return if (close < 0) source.length else close + 2
        }
        if (source.startsWith("\"\"\"", start)) {
            val close = source.indexOf("\"\"\"", start + 3)
            return if (close < 0) source.length else close + 3
        }
        if (source[start] == '"') {
            var i = start + 1
            while (i < source.length) {
                if (source[i] == '\\') {
                    i += 2
                } else if (source[i] == '"') {
                    return i + 1
                } else {
                    i++
                }
            }
            return source.length
        }
        return start
    }

    private fun containsUtf8(haystack: ByteArray, needle: String): Boolean {
        val target = needle.toByteArray(StandardCharsets.UTF_8)
        if (target.isEmpty() || target.size > haystack.size) return false
        outer@ for (i in 0..(haystack.size - target.size)) {
            for (j in target.indices) {
                if (haystack[i + j] != target[j]) continue@outer
            }
            return true
        }
        return false
    }

    private class TrackingRemoteStorage(
        var blob: ByteArray? = null,
        private val uploadResult: Boolean = true
    ) : SyncRemoteStorage {
        var uploadCount: Int = 0
            private set

        override suspend fun downloadLatest(remoteKey: String): ByteArray? = blob?.copyOf()

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadCount++
            if (!uploadResult) return false
            blob = encryptedBytes.copyOf()
            return true
        }
    }

    private class RecordingHlcStore(
        var stored: HlcTimestamp? = null
    ) : HlcStore {
        var saveCount: Int = 0
            private set

        override fun load(appId: String): HlcTimestamp? = stored

        override fun save(appId: String, timestamp: HlcTimestamp) {
            saveCount++
            stored = timestamp
        }
    }

    companion object {
        private val PHAR02_MAGIC = "PHAR02".toByteArray(StandardCharsets.US_ASCII)
        private const val PHAR02_HEADER_BYTES = 60
        private const val CHUNK_LEN_BYTES = 4
        private const val GCM_TAG_BYTES = 16
        private const val TEST_KDF_ITERATIONS = 100_000
        private const val BASE_MILLIS = 1_774_700_000_000L
        private const val VALID_PASSPHRASE = "calendar-vault-security-passphrase"
    }

    // endregion
}
