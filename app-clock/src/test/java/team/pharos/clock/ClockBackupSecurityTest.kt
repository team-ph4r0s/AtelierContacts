package team.pharos.clock

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.FRI_BIT
import team.pharos.clock.core.MON_BIT
import team.pharos.clock.core.WED_BIT
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.WEEKENDS_MASK
import team.pharos.clock.data.AlarmEntity
import team.pharos.clock.data.TimerPresetEntity
import team.pharos.clock.data.WorldClockEntity
import team.pharos.clock.sync.ClockSyncCodec
import team.pharos.clock.sync.ClockSyncController
import team.pharos.clock.sync.ClockSyncSnapshot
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

/**
 * Pure-JVM security tests for clock `PHAR02` `.phvault` encrypted backups,
 * chunk authentication and partial-output suppression, `SyncEngine` failure/cancellation
 * atomicity, passphrase wiping, and static checks on [ClockSyncController].
 */
class ClockBackupSecurityTest {

    @Test
    fun fullPhar02RoundTripPreservesUnicodeEmojiDismissModesAndLeaksNoPlaintext() {
        val snapshot = richSecuritySnapshot()
        val plainBytes = ClockSyncCodec.encode(snapshot)
        val passphrase = "Северный-маяк-92-🔐-vault-key"

        val sensitiveMarkers = listOf(
            "secret-alarm-uid-alpha",
            "Утренний подъём 🌅 «Важно»",
            "Вечерняя тренировка 🏃",
            "Ночной бэкап 🔐\nстрока 2",
            "alarm-ringtone-token-99",
            "Europe/Moscow",
            "Asia/Tokyo",
            "America/New_York",
            "Москва 🕰️",
            "Токио 🗼",
            "Чай улун 🍵",
            "Глубокий фокус 🎯"
        )
        for (marker in sensitiveMarkers) {
            if (marker == "alarm-ringtone-token-99") continue
            assertTrue(
                "Expected marker in PHCLK1 plaintext before encryption: $marker",
                plainBytes.containsSubarray(marker.toByteArray(StandardCharsets.UTF_8))
            )
        }

        val encryptPassphrase = passphrase.toCharArray()
        val vaultOutput = ByteArrayOutputStream()
        PharosVaultStream.encryptStream(
            input = ByteArrayInputStream(plainBytes),
            output = vaultOutput,
            password = encryptPassphrase
        )
        val encryptedBytes = vaultOutput.toByteArray()

        assertTrue("Encrypt must zero caller passphrase", encryptPassphrase.all { it == '\u0000' })
        assertTrue("PHAR02 output must exceed header + tag", encryptedBytes.size > PHAR02_HEADER_BYTES + 4 + GCM_TAG_BYTES)
        assertEquals("PHAR02", String(encryptedBytes, 0, 6, StandardCharsets.US_ASCII))
        assertEquals(0x02.toByte(), encryptedBytes[6])
        assertEquals(0x01.toByte(), encryptedBytes[7])
        assertEquals(DEFAULT_KDF_ITERATIONS, ByteBuffer.wrap(encryptedBytes, 8, 4).int)
        assertEquals(DEFAULT_CHUNK_SIZE, ByteBuffer.wrap(encryptedBytes, 12, 4).int)

        for (marker in sensitiveMarkers) {
            assertFalse(
                "UTF-8 marker leaked in PHAR02 ciphertext: $marker",
                encryptedBytes.containsSubarray(marker.toByteArray(StandardCharsets.UTF_8))
            )
            assertFalse(
                "UTF-16BE marker leaked in PHAR02 ciphertext: $marker",
                encryptedBytes.containsSubarray(marker.toByteArray(StandardCharsets.UTF_16BE))
            )
            assertFalse(
                "UTF-16LE marker leaked in PHAR02 ciphertext: $marker",
                encryptedBytes.containsSubarray(marker.toByteArray(StandardCharsets.UTF_16LE))
            )
        }

        val decryptPassphrase = passphrase.toCharArray()
        val decryptedOutput = ByteArrayOutputStream()
        PharosVaultStream.decryptStream(
            input = ByteArrayInputStream(encryptedBytes),
            output = decryptedOutput,
            password = decryptPassphrase
        )
        assertTrue("Decrypt must zero caller passphrase", decryptPassphrase.all { it == '\u0000' })

        val decoded = ClockSyncCodec.decode(decryptedOutput.toByteArray())
        // Note: ClockSyncCodec currently omits AlarmEntity.ringtoneUri and TimerPresetEntity.uid.
        assertEquals(snapshot.alarms.size, decoded.alarms.size)
        val expectedAlarmsByUid = snapshot.alarms.associateBy { it.uid }
        for (actual in decoded.alarms) {
            val expected = expectedAlarmsByUid[actual.uid]
                ?: error("Unexpected decoded alarm uid: ${actual.uid}")
            assertEquals(expected.id, actual.id)
            assertEquals(expected.hour, actual.hour)
            assertEquals(expected.minute, actual.minute)
            assertEquals(expected.label, actual.label)
            assertEquals(expected.repeatDaysMask, actual.repeatDaysMask)
            assertEquals(expected.isEnabled, actual.isEnabled)
            assertEquals(expected.vibrate, actual.vibrate)
            assertEquals(expected.gradualVolumeSeconds, actual.gradualVolumeSeconds)
            assertEquals(expected.snoozeMinutes, actual.snoozeMinutes)
            assertEquals(expected.dismissMode, actual.dismissMode)
            assertEquals(expected.skipNextTriggerEpochMillis, actual.skipNextTriggerEpochMillis)
            assertEquals(expected.updatedAtMillis, actual.updatedAtMillis)
        }
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, decoded.worldClocks)
        assertEquals(
            snapshot.timerPresets.sortedBy { it.id }.map { Triple(it.id, it.label, it.durationSeconds) },
            decoded.timerPresets.map { Triple(it.id, it.label, it.durationSeconds) }
        )
    }

    @Test
    fun identicalSnapshotsEncryptToDistinctSaltsNoncesAndCiphertexts() {
        val plainBytes = ClockSyncCodec.encode(richSecuritySnapshot())
        val first = encryptFastVault(plainBytes, "same-passphrase-for-uniqueness")
        val second = encryptFastVault(plainBytes, "same-passphrase-for-uniqueness")

        assertEquals(first.size, second.size)
        assertNotEquals(
            first.copyOfRange(SALT_START, SALT_END).toList(),
            second.copyOfRange(SALT_START, SALT_END).toList()
        )
        assertNotEquals(
            first.copyOfRange(NONCE_START, NONCE_END).toList(),
            second.copyOfRange(NONCE_START, NONCE_END).toList()
        )
        assertNotEquals(
            first.copyOfRange(CHUNK_CIPHERTEXT_START, first.size).toList(),
            second.copyOfRange(CHUNK_CIPHERTEXT_START, second.size).toList()
        )
    }

    @Test
    fun singleBitFlipAcrossEveryPhar02FieldThrowsDecryptionAuthWithZeroOutput() {
        val plainBytes = ClockSyncCodec.encode(richSecuritySnapshot())
        val passphrase = "bit-flip-adversarial-passphrase"
        val validVault = encryptFastVault(plainBytes, passphrase)
        assertTrue(plainBytes.size < DEFAULT_CHUNK_SIZE)

        val tagStart = validVault.size - GCM_TAG_BYTES
        val ciphertextEnd = tagStart - 1
        val offsetsToFlip = listOf(
            // Magic ("PHAR02")
            0 to "magic[0]",
            2 to "magic[2]",
            5 to "magic[5]",
            // Version & KDF ID
            6 to "version",
            7 to "kdfId",
            // Iterations (4B BE)
            8 to "iterations[0]",
            11 to "iterations[3]",
            // Chunk size (4B BE)
            12 to "chunkSize[0]",
            15 to "chunkSize[3]",
            // Salt (32B)
            SALT_START to "salt[0]",
            (SALT_START + SALT_END) / 2 to "salt[mid]",
            SALT_END - 1 to "salt[31]",
            // Base nonce (12B)
            NONCE_START to "baseNonce[0]",
            (NONCE_START + NONCE_END) / 2 to "baseNonce[mid]",
            NONCE_END - 1 to "baseNonce[11]",
            // Chunk length prefix (4B BE)
            CHUNK_LENGTH_START to "chunkLen[0]",
            CHUNK_LENGTH_START + 1 to "chunkLen[1]",
            CHUNK_LENGTH_START + 2 to "chunkLen[2]",
            CHUNK_LENGTH_START + 3 to "chunkLen[3]",
            // Ciphertext payload
            CHUNK_CIPHERTEXT_START to "ciphertext[0]",
            (CHUNK_CIPHERTEXT_START + ciphertextEnd) / 2 to "ciphertext[mid]",
            ciphertextEnd to "ciphertext[last]",
            // GCM authentication tag (16B)
            tagStart to "gcmTag[0]",
            tagStart + 7 to "gcmTag[7]",
            validVault.size - 1 to "gcmTag[15]"
        )

        for ((offset, label) in offsetsToFlip) {
            val tampered = validVault.copyOf()
            tampered[offset] = (tampered[offset].toInt() xor 0x01).toByte()
            assertDecryptStreamRejectedWithZeroBytes(
                label = "single-bit flip at $label (offset=$offset)",
                vaultBytes = tampered,
                passphrase = passphrase
            )
        }
    }

    @Test
    fun truncationAtEveryStructuralBoundaryThrowsDecryptionAuthWithZeroOutput() {
        val plainBytes = ClockSyncCodec.encode(richSecuritySnapshot())
        val passphrase = "truncation-adversarial-passphrase"
        val validVault = encryptFastVault(plainBytes, passphrase)
        val tagStart = validVault.size - GCM_TAG_BYTES

        val cutLengths = linkedSetOf(
            0,
            1,
            5,
            6,
            7,
            8,
            15,
            16,
            47,
            48,
            PHAR02_HEADER_BYTES - 1,
            PHAR02_HEADER_BYTES,
            CHUNK_LENGTH_START + 1,
            CHUNK_LENGTH_START + 3,
            CHUNK_CIPHERTEXT_START,
            CHUNK_CIPHERTEXT_START + 1,
            validVault.size / 2,
            tagStart - 1,
            tagStart,
            tagStart + 8,
            validVault.size - 1
        )

        for (length in cutLengths) {
            val truncated = validVault.copyOf(length)
            assertDecryptStreamRejectedWithZeroBytes(
                label = "truncated to $length/${validVault.size} bytes",
                vaultBytes = truncated,
                passphrase = passphrase
            )
        }
    }

    @Test
    fun trailingBytesThrowDecryptionAuthWithZeroOutput() {
        val plainBytes = ClockSyncCodec.encode(richSecuritySnapshot())
        val passphrase = "trailing-bytes-adversarial-passphrase"
        val validVault = encryptFastVault(plainBytes, passphrase)

        val suffixes = listOf(
            "single zero byte" to byteArrayOf(0x00),
            "single 0xFF byte" to byteArrayOf(0xFF.toByte()),
            "four-byte fake chunk length" to byteArrayOf(0x00, 0x00, 0x00, 0x10),
            "32 trailing bytes" to ByteArray(32) { it.toByte() }
        )

        for ((label, suffix) in suffixes) {
            assertDecryptStreamRejectedWithZeroBytes(
                label = "trailing bytes ($label)",
                vaultBytes = validVault + suffix,
                passphrase = passphrase
            )
        }
    }

    @Test
    fun forgedHeadersUnsupportedFormatsAndSizeLimitFailClosedWithZeroOutput() {
        val plainBytes = ClockSyncCodec.encode(richSecuritySnapshot())
        val passphrase = "forged-header-passphrase"
        val validVault = encryptFastVault(plainBytes, passphrase)

        val badFormats = listOf(
            "PHAR01 magic" to validVault.copyOf().also {
                "PHAR01".toByteArray(StandardCharsets.US_ASCII).copyInto(it, 0)
            },
            "PHRK01 magic" to validVault.copyOf().also {
                "PHRK01".toByteArray(StandardCharsets.US_ASCII).copyInto(it, 0)
            },
            "raw PHCLK1 plaintext" to plainBytes,
            "iterations below min" to validVault.copyOf().also {
                ByteBuffer.wrap(it, 8, 4).putInt(99_999)
            },
            "iterations above max" to validVault.copyOf().also {
                ByteBuffer.wrap(it, 8, 4).putInt(2_000_001)
            },
            "chunk size below min" to validVault.copyOf().also {
                ByteBuffer.wrap(it, 12, 4).putInt(1_023)
            },
            "chunk size above max" to validVault.copyOf().also {
                ByteBuffer.wrap(it, 12, 4).putInt(4 * 1024 * 1024 + 1)
            },
            "chunk length zero" to validVault.copyOf().also {
                ByteBuffer.wrap(it, CHUNK_LENGTH_START, 4).putInt(0)
            },
            "chunk length smaller than GCM tag" to validVault.copyOf().also {
                ByteBuffer.wrap(it, CHUNK_LENGTH_START, 4).putInt(GCM_TAG_BYTES - 1)
            },
            "chunk length negative" to validVault.copyOf().also {
                ByteBuffer.wrap(it, CHUNK_LENGTH_START, 4).putInt(-1)
            },
            "chunk length above max ciphertext" to validVault.copyOf().also {
                ByteBuffer.wrap(it, CHUNK_LENGTH_START, 4).putInt(DEFAULT_CHUNK_SIZE + GCM_TAG_BYTES + 1)
            }
        )

        for ((label, payload) in badFormats) {
            assertDecryptStreamRejectedWithZeroBytes(
                label = label,
                vaultBytes = payload,
                passphrase = passphrase
            )
        }

        val cappedOut = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(validVault),
                output = cappedOut,
                password = passphrase.toCharArray(),
                maxPlaintextBytes = (plainBytes.size - 1).toLong()
            )
            fail("Expected DecryptionAuthException when plaintext exceeds maxPlaintextBytes")
        } catch (_: DecryptionAuthException) {
            assertEquals("Zero bytes must be emitted when maxPlaintextBytes is exceeded", 0, cappedOut.size())
        }
    }

    @Test
    fun syncEngineWrongPassphraseAndTamperedRemoteBlobPreserveLocalEntitiesAndWipePassphrase() = runTest {
        val baseTime = 1_771_000_000_000L
        val initialHlc = HlcTimestamp(baseTime, 5, "clock-dev-a")
        val hlcStore = FakeHlcStore(mapOf(ClockSyncController.APP_ID to initialHlc))
        val localClock = HybridLogicalClock("clock-dev-a", nowMillis = { baseTime + 1_000L }).apply {
            seed(initialHlc)
        }
        val localEntities = ClockSyncCodec.toSyncEntities(richSecuritySnapshot(), localClock)
        val afterLocalEncodeHlc = localClock.current()

        val remoteClock = HybridLogicalClock("clock-dev-b", nowMillis = { baseTime + 20_000L })
        val remoteEntities = ClockSyncCodec.toSyncEntities(richSecuritySnapshot(), remoteClock)
        val validRemoteBlob = buildEncryptedSnapshot(
            appId = ClockSyncController.APP_ID,
            deviceId = "clock-dev-b",
            hlcTimestamp = remoteClock.current().toString(),
            entities = remoteEntities,
            passphrase = "correct-sync-passphrase"
        )

        val engine = SyncEngine(
            appId = ClockSyncController.APP_ID,
            deviceId = "clock-dev-a",
            clock = localClock,
            hlcStore = hlcStore
        )

        val wrongPassphrase = "correct-sync-passphrasE".toCharArray()
        val wrongStorage = FakeRemoteStorage(blob = validRemoteBlob)
        val (wrongResult, wrongReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = wrongStorage,
            passphraseProvider = { wrongPassphrase }
        )
        assertTrue(wrongResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (wrongResult as SyncResult.Failure).reason)
        assertSame(localEntities, wrongReturned)
        assertEquals(0, wrongStorage.uploadCount)
        assertEquals(0, hlcStore.saveCalls)
        assertEquals(initialHlc, hlcStore.values[ClockSyncController.APP_ID])
        assertEquals(afterLocalEncodeHlc, localClock.current())
        assertTrue("Passphrase must be wiped on AUTH_FAILED", wrongPassphrase.all { it == '\u0000' })

        val tamperedBlob = validRemoteBlob.copyOf().also {
            it[it.size - 1] = (it[it.size - 1].toInt() xor 0x40).toByte()
        }
        val tamperedStorage = FakeRemoteStorage(blob = tamperedBlob)
        val tamperedPassphrase = "correct-sync-passphrase".toCharArray()
        val (tamperedResult, tamperedReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = tamperedStorage,
            passphraseProvider = { tamperedPassphrase }
        )
        assertTrue(tamperedResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (tamperedResult as SyncResult.Failure).reason)
        assertSame(localEntities, tamperedReturned)
        assertEquals(0, tamperedStorage.uploadCount)
        assertEquals(0, hlcStore.saveCalls)
        assertEquals(afterLocalEncodeHlc, localClock.current())
        assertTrue("Passphrase must be wiped on tampered remote blob", tamperedPassphrase.all { it == '\u0000' })
    }

    @Test
    fun syncEngineCorruptSnapshotAppMismatchAndIoFailuresPreserveLocalEntitiesAndHlc() = runTest {
        val baseTime = 1_771_100_000_000L
        val passphrase = "atomicity-test-passphrase"
        val initialHlc = HlcTimestamp(baseTime, 9, "clock-dev-a")
        val hlcStore = FakeHlcStore(mapOf(ClockSyncController.APP_ID to initialHlc))
        val localClock = HybridLogicalClock("clock-dev-a", nowMillis = { baseTime + 500L }).apply {
            seed(initialHlc)
        }
        val localEntities = ClockSyncCodec.toSyncEntities(richSecuritySnapshot(), localClock)
        val expectedClockHlc = localClock.current()
        val engine = SyncEngine(
            appId = ClockSyncController.APP_ID,
            deviceId = "clock-dev-a",
            clock = localClock,
            hlcStore = hlcStore
        )

        // Malformed plaintext inside an authenticated PHAR02 envelope.
        val garbageJsonBlob = encryptFastVault(
            "{not valid json".toByteArray(StandardCharsets.UTF_8),
            passphrase
        )
        val garbageStorage = FakeRemoteStorage(blob = garbageJsonBlob)
        val (garbageResult, garbageReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = garbageStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (garbageResult as SyncResult.Failure).reason)
        assertSame(localEntities, garbageReturned)
        assertEquals(0, garbageStorage.uploadCount)

        // Unsupported future schemaVersion inside a valid-hash envelope.
        val futureSchemaBlob = buildEncryptedSnapshot(
            appId = ClockSyncController.APP_ID,
            deviceId = "clock-dev-b",
            hlcTimestamp = HlcTimestamp(baseTime + 2_000L, 0, "clock-dev-b").toString(),
            entities = emptyList(),
            passphrase = passphrase,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION + 1
        )
        val futureSchemaStorage = FakeRemoteStorage(blob = futureSchemaBlob)
        val (schemaResult, schemaReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = futureSchemaStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (schemaResult as SyncResult.Failure).reason)
        assertSame(localEntities, schemaReturned)
        assertEquals(0, futureSchemaStorage.uploadCount)

        // Case-sensitive appId mismatch with attacker-supplied entities.
        val caseMismatchBlob = buildEncryptedSnapshot(
            appId = "CLOCK",
            deviceId = "clock-dev-evil",
            hlcTimestamp = HlcTimestamp(baseTime + 5_000L, 0, "clock-dev-evil").toString(),
            entities = localEntities,
            passphrase = passphrase
        )
        val mismatchStorage = FakeRemoteStorage(blob = caseMismatchBlob)
        val (mismatchResult, mismatchReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = mismatchStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertEquals(SyncFailureReason.APP_MISMATCH, (mismatchResult as SyncResult.Failure).reason)
        assertSame(localEntities, mismatchReturned)
        assertEquals(0, mismatchStorage.uploadCount)

        // Upload IOException and download IOException keep local state and HLC intact.
        val uploadThrowStorage = FakeRemoteStorage(uploadError = IOException("disk full"))
        val (uploadThrowResult, uploadThrowReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = uploadThrowStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertEquals(SyncFailureReason.NETWORK_ERROR, (uploadThrowResult as SyncResult.Failure).reason)
        assertSame(localEntities, uploadThrowReturned)
        assertFalse(uploadThrowResult.message.contains("disk full"))

        val downloadThrowStorage = FakeRemoteStorage(downloadError = IOException("storage offline"))
        val (downloadThrowResult, downloadThrowReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = downloadThrowStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertEquals(SyncFailureReason.NETWORK_ERROR, (downloadThrowResult as SyncResult.Failure).reason)
        assertSame(localEntities, downloadThrowReturned)
        assertFalse(downloadThrowResult.message.contains("storage offline"))

        assertEquals(0, hlcStore.saveCalls)
        assertEquals(initialHlc, hlcStore.values[ClockSyncController.APP_ID])
        assertEquals(expectedClockHlc, localClock.current())
    }

    @Test
    fun syncEnginePropagatesCancellationWithoutMutatingLocalEntitiesOrHlc() = runTest {
        val baseTime = 1_771_200_000_000L
        val initialHlc = HlcTimestamp(baseTime, 4, "clock-dev-a")
        val hlcStore = FakeHlcStore(mapOf(ClockSyncController.APP_ID to initialHlc))
        val localClock = HybridLogicalClock("clock-dev-a", nowMillis = { baseTime + 1_000L }).apply {
            seed(initialHlc)
        }
        val localEntities = ClockSyncCodec.toSyncEntities(richSecuritySnapshot(), localClock)
        val expectedClockHlc = localClock.current()
        val engine = SyncEngine(
            appId = ClockSyncController.APP_ID,
            deviceId = "clock-dev-a",
            clock = localClock,
            hlcStore = hlcStore
        )

        val downloadCancelPass = "cancel-during-download-pass".toCharArray()
        val downloadCancelStorage = FakeRemoteStorage(downloadError = CancellationException("cancelled download"))
        try {
            engine.synchronize(
                localEntities = localEntities,
                remoteStorage = downloadCancelStorage,
                passphraseProvider = { downloadCancelPass }
            )
            fail("Expected CancellationException to propagate from downloadLatest")
        } catch (_: CancellationException) {
            // Expected
        }
        assertTrue("Passphrase must be wiped on download cancellation", downloadCancelPass.all { it == '\u0000' })
        assertEquals(0, downloadCancelStorage.uploadCount)
        assertEquals(0, hlcStore.saveCalls)
        assertEquals(initialHlc, hlcStore.values[ClockSyncController.APP_ID])
        assertEquals(expectedClockHlc, localClock.current())

        val uploadCancelPass = "cancel-during-upload-pass".toCharArray()
        val uploadCancelStorage = FakeRemoteStorage(uploadError = CancellationException("cancelled upload"))
        try {
            engine.synchronize(
                localEntities = localEntities,
                remoteStorage = uploadCancelStorage,
                passphraseProvider = { uploadCancelPass }
            )
            fail("Expected CancellationException to propagate from upload")
        } catch (_: CancellationException) {
            // Expected
        }
        assertTrue("Passphrase must be wiped on upload cancellation", uploadCancelPass.all { it == '\u0000' })
        assertEquals(1, uploadCancelStorage.uploadCount)
        assertEquals(0, hlcStore.saveCalls)
        assertEquals(initialHlc, hlcStore.values[ClockSyncController.APP_ID])
        assertEquals(expectedClockHlc, localClock.current())
    }

    @Test
    fun clockSyncControllerExportToSafEncryptsBeforeOpeningStreamAndUsesCancellableCatching() {
        val controllerFile = resolveExistingFile(
            "src/main/java/team/pharos/clock/sync/ClockSyncController.kt",
            "app-clock/src/main/java/team/pharos/clock/sync/ClockSyncController.kt"
        )
        val source = controllerFile.readText(StandardCharsets.UTF_8)
        val stripped = stripCommentsAndStrings(source)

        assertFalse(
            "ClockSyncController.kt must not call openOutputStream directly",
            stripped.contains("openOutputStream(")
        )

        val exportToSafBody = extractFunctionBody(source, "suspend fun exportToSaf")
        val encodeIndex = exportToSafBody.indexOf("ClockSyncCodec.encode(")
        val encryptIndex = exportToSafBody.indexOf("PharosVaultStream.encryptBytes(")
        val plainWipeIndex = exportToSafBody.indexOf("plainBytes.fill(0)")
        val openStreamIndex = exportToSafBody.indexOf("SafFileHelper.openTruncatedOutputStream(")
        val writeIndex = exportToSafBody.indexOf("stream.write(encryptedBytes)")
        val finallyIndex = exportToSafBody.indexOf("finally")

        assertTrue("exportToSaf must encode snapshot", encodeIndex >= 0)
        assertTrue("exportToSaf must encrypt AFTER encoding", encryptIndex > encodeIndex)
        assertTrue("exportToSaf must wipe plainBytes AFTER encrypting", plainWipeIndex > encryptIndex)
        assertTrue(
            "exportToSaf must encrypt and wipe plainBytes BEFORE calling SafFileHelper.openTruncatedOutputStream",
            openStreamIndex > plainWipeIndex
        )
        assertTrue("exportToSaf must write encryptedBytes AFTER opening stream", writeIndex > openStreamIndex)
        assertTrue("exportToSaf must clean up buffers in finally", finallyIndex > writeIndex)

        val finallyBlock = exportToSafBody.substring(finallyIndex)
        assertTrue("exportToSaf finally must wipe plainBytes", finallyBlock.contains("plainBytes.fill(0)"))
        assertTrue("exportToSaf finally must wipe encryptedBytes", finallyBlock.contains("encryptedBytes.fill(0)"))
        assertTrue("exportToSaf finally must wipe passphraseCopy", finallyBlock.contains("passphraseCopy.fill('\\u0000')"))
        assertTrue("exportToSaf finally must wipe caller passphrase", finallyBlock.contains("passphrase.fill('\\u0000')"))

        assertTrue(
            "ClockSyncController.kt must use runCatchingCancellable in suspend functions",
            stripped.contains("runCatchingCancellable")
        )
        val suspendFunctions = extractSuspendFunctions(source)
        assertTrue("Expected suspend functions in ClockSyncController.kt", suspendFunctions.isNotEmpty())
        val rawRunCatchingRegex = Regex("""\brunCatching\s*\{""")
        val catchAllExceptionRegex = Regex("""catch\s*\([^)]*:\s*Exception\s*\)""")
        for ((name, body) in suspendFunctions) {
            val cleanedBody = stripCommentsAndStrings(body)
            assertFalse(
                "suspend fun $name must use runCatchingCancellable instead of raw runCatching",
                rawRunCatchingRegex.containsMatchIn(cleanedBody)
            )
            if (catchAllExceptionRegex.containsMatchIn(cleanedBody)) {
                assertTrue(
                    "suspend fun $name catches Exception and must rethrow CancellationException",
                    cleanedBody.contains("CancellationException") && cleanedBody.contains("throw cancelled")
                )
            }
        }
    }

    @Test
    fun clockSyncControllerPassphraseEntryPointsCopyAndWipeInFinally() {
        val controllerFile = resolveExistingFile(
            "src/main/java/team/pharos/clock/sync/ClockSyncController.kt",
            "app-clock/src/main/java/team/pharos/clock/sync/ClockSyncController.kt"
        )
        val source = controllerFile.readText(StandardCharsets.UTF_8)

        listOf(
            "fun exportEncryptedBytes",
            "fun importEncryptedBytes",
            "suspend fun exportEncryptedVault",
            "suspend fun importEncryptedVault",
            "suspend fun exportToSaf",
            "suspend fun importFromSaf",
            "suspend fun syncSnapshot",
            "suspend fun syncWithProvider",
            "suspend fun syncWithSafBridge"
        ).forEach { signature ->
            val body = extractFunctionBody(source, signature)
            assertTrue("$signature must copy passphrase", body.contains("passphrase.copyOf()"))
            assertTrue("$signature must wipe passphraseCopy", body.contains("passphraseCopy.fill('\\u0000')"))
            assertTrue("$signature must wipe caller passphrase", body.contains("passphrase.fill('\\u0000')"))
            assertTrue("$signature must wipe inside finally block", body.contains("finally"))
        }
    }

    private fun encryptFastVault(plaintext: ByteArray, passphrase: String): ByteArray =
        PharosVaultStream.encryptBytes(
            plaintext = plaintext,
            password = passphrase.toCharArray(),
            chunkSize = DEFAULT_CHUNK_SIZE,
            iterations = TEST_KDF_ITERATIONS
        )

    private fun assertDecryptStreamRejectedWithZeroBytes(
        label: String,
        vaultBytes: ByteArray,
        passphrase: String
    ) {
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(vaultBytes),
                output = output,
                password = passphrase.toCharArray()
            )
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            assertEquals("Expected 0 partial bytes emitted for $label", 0, output.size())
        }
    }

    private fun buildEncryptedSnapshot(
        appId: String,
        deviceId: String,
        hlcTimestamp: String,
        entities: List<SyncEntity>,
        passphrase: String,
        schemaVersion: Int = SyncSnapshot.CURRENT_SCHEMA_VERSION
    ): ByteArray {
        val unsigned = SyncSnapshot(
            appId = appId,
            schemaVersion = schemaVersion,
            deviceId = deviceId,
            hlcTimestamp = hlcTimestamp,
            entities = entities,
            sha256 = ""
        )
        val unsignedBytes = unsigned.toJsonBytes()
        val digestHex = try {
            SyncSnapshot.computeSha256Hex(unsignedBytes)
        } finally {
            unsignedBytes.fill(0)
        }
        val plainBytes = unsigned.copy(sha256 = digestHex).toJsonBytes()
        return try {
            PharosVaultStream.encryptBytes(
                plaintext = plainBytes,
                password = passphrase.toCharArray(),
                iterations = TEST_KDF_ITERATIONS
            )
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun richSecuritySnapshot(): ClockSyncSnapshot = ClockSyncSnapshot(
        alarms = listOf(
            AlarmEntity(
                id = 11L,
                uid = "secret-alarm-uid-alpha",
                hour = 6,
                minute = 15,
                label = "Утренний подъём 🌅 «Важно»",
                repeatDaysMask = WEEKDAYS_MASK,
                isEnabled = true,
                vibrate = true,
                gradualVolumeSeconds = 45,
                snoozeMinutes = 5,
                dismissMode = DismissMode.MATH_HARD.name,
                skipNextTriggerEpochMillis = 1_771_050_000_000L,
                updatedAtMillis = 1_771_000_100_000L,
                ringtoneUri = "content://media/internal/audio/alarm-ringtone-token-99"
            ),
            AlarmEntity(
                id = 12L,
                uid = "secret-alarm-uid-beta",
                hour = 19,
                minute = 0,
                label = "Вечерняя тренировка 🏃",
                repeatDaysMask = MON_BIT or WED_BIT or FRI_BIT,
                isEnabled = false,
                vibrate = false,
                gradualVolumeSeconds = 0,
                snoozeMinutes = 15,
                dismissMode = DismissMode.SHAKE.name,
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = 1_771_000_200_000L
            ),
            AlarmEntity(
                id = 13L,
                uid = "secret-alarm-uid-gamma",
                hour = 23,
                minute = 30,
                label = "Ночной бэкап 🔐\nстрока 2",
                repeatDaysMask = ALL_DAYS_MASK,
                isEnabled = true,
                vibrate = true,
                gradualVolumeSeconds = 120,
                snoozeMinutes = 20,
                dismissMode = DismissMode.MATH_EASY.name,
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = 1_771_000_300_000L
            ),
            AlarmEntity(
                id = 14L,
                uid = "secret-alarm-uid-delta",
                hour = 9,
                minute = 45,
                label = "Выходной\tкофе ☕",
                repeatDaysMask = WEEKENDS_MASK,
                isEnabled = true,
                vibrate = true,
                gradualVolumeSeconds = 30,
                snoozeMinutes = 10,
                dismissMode = DismissMode.MATH_MEDIUM.name,
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = 1_771_000_400_000L
            ),
            AlarmEntity(
                id = 15L,
                uid = "secret-alarm-uid-epsilon",
                hour = 12,
                minute = 0,
                label = "Одноразовый",
                repeatDaysMask = 0,
                isEnabled = false,
                vibrate = false,
                gradualVolumeSeconds = 15,
                snoozeMinutes = 1,
                dismissMode = DismissMode.NONE.name,
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = 1_771_000_500_000L
            )
        ),
        worldClocks = listOf(
            WorldClockEntity(
                id = 21L,
                zoneId = "Europe/Moscow",
                displayNameEn = "Moscow",
                displayNameRu = "Москва 🕰️",
                sortOrder = 0
            ),
            WorldClockEntity(
                id = 22L,
                zoneId = "Asia/Tokyo",
                displayNameEn = "Tokyo",
                displayNameRu = "Токио 🗼",
                sortOrder = 1
            ),
            WorldClockEntity(
                id = 23L,
                zoneId = "America/New_York",
                displayNameEn = "New York",
                displayNameRu = "Нью-Йорк",
                sortOrder = 2
            )
        ),
        timerPresets = listOf(
            TimerPresetEntity(
                id = 31L,
                label = "Чай улун 🍵",
                durationSeconds = 180L,
                uid = "tp-oolong-tea"
            ),
            TimerPresetEntity(
                id = 32L,
                label = "Глубокий фокус 🎯",
                durationSeconds = 3_600L,
                uid = "tp-deep-focus"
            )
        )
    )

    private class FakeRemoteStorage(
        var blob: ByteArray? = null,
        var uploadResult: Boolean = true,
        var downloadError: Throwable? = null,
        var uploadError: Throwable? = null
    ) : SyncRemoteStorage {
        var uploadCount: Int = 0

        override suspend fun downloadLatest(remoteKey: String): ByteArray? {
            downloadError?.let { throw it }
            return blob?.copyOf()
        }

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadCount++
            uploadError?.let { throw it }
            if (!uploadResult) return false
            blob = encryptedBytes.copyOf()
            return true
        }
    }

    private class FakeHlcStore(initial: Map<String, HlcTimestamp> = emptyMap()) : HlcStore {
        val values = LinkedHashMap<String, HlcTimestamp>(initial)
        var saveCalls: Int = 0

        override fun load(appId: String): HlcTimestamp? = values[appId]

        override fun save(appId: String, timestamp: HlcTimestamp) {
            saveCalls++
            values[appId] = timestamp
        }
    }

    private fun ByteArray.containsSubarray(needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > size) return false
        outer@ for (i in 0..(size - needle.size)) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun extractSuspendFunctions(source: String): List<Pair<String, String>> {
        val signatureRegex = Regex("""\bsuspend\s+fun\s+([A-Za-z0-9_]+)\s*\(""")
        return signatureRegex.findAll(source).map { match ->
            val name = match.groupValues[1]
            name to extractFunctionBody(source, match.value)
        }.toList()
    }

    private fun extractFunctionBody(source: String, signatureSnippet: String): String {
        val start = source.indexOf(signatureSnippet)
        require(start >= 0) { "Function signature not found: $signatureSnippet" }
        val openBrace = findFunctionBodyStart(source, start + signatureSnippet.length)
        val closeBrace = findMatchingBrace(source, openBrace)
        return source.substring(openBrace, closeBrace + 1)
    }

    private fun findFunctionBodyStart(source: String, fromIndex: Int): Int {
        var i = fromIndex
        var parenDepth = 0
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '(' -> parenDepth++
                ch == ')' -> if (parenDepth > 0) parenDepth--
                ch == '{' && parenDepth == 0 -> return i
            }
            i++
        }
        error("Opening brace for function body not found from index $fromIndex")
    }

    private fun findMatchingBrace(source: String, openBraceIndex: Int): Int {
        var depth = 0
        var i = openBraceIndex
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '/' && i + 1 < source.length && source[i + 1] == '/' -> {
                    i = source.indexOf('\n', i + 2).let { if (it < 0) source.length else it + 1 }
                    continue
                }
                ch == '/' && i + 1 < source.length && source[i + 1] == '*' -> {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                    continue
                }
                ch == '"' -> {
                    i = skipQuoted(source, i, '"')
                    continue
                }
                ch == '\'' -> {
                    i = skipQuoted(source, i, '\'')
                    continue
                }
                ch == '{' -> depth++
                ch == '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        error("Unmatched opening brace at index $openBraceIndex")
    }

    private fun skipQuoted(source: String, start: Int, quote: Char): Int {
        var i = start + 1
        while (i < source.length) {
            val ch = source[i]
            if (ch == '\\') {
                i += 2
                continue
            }
            if (ch == quote) return i + 1
            i++
        }
        return source.length
    }

    private fun stripCommentsAndStrings(source: String): String {
        val sb = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            when {
                ch == '/' && i + 1 < source.length && source[i + 1] == '/' -> {
                    i = source.indexOf('\n', i + 2).let { if (it < 0) source.length else it }
                }
                ch == '/' && i + 1 < source.length && source[i + 1] == '*' -> {
                    val end = source.indexOf("*/", i + 2)
                    i = if (end < 0) source.length else end + 2
                }
                ch == '"' -> {
                    i = skipQuoted(source, i, '"')
                    sb.append("\"\"")
                }
                ch == '\'' -> {
                    i = skipQuoted(source, i, '\'')
                    sb.append("''")
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private companion object {
        const val PHAR02_HEADER_BYTES = 60
        const val SALT_START = 16
        const val SALT_END = 48
        const val NONCE_START = 48
        const val NONCE_END = 60
        const val CHUNK_LENGTH_START = 60
        const val CHUNK_CIPHERTEXT_START = 64
        const val GCM_TAG_BYTES = 16
        const val DEFAULT_CHUNK_SIZE = 65_536
        const val DEFAULT_KDF_ITERATIONS = 600_000
        const val TEST_KDF_ITERATIONS = 100_000
    }
}
