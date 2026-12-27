package team.pharos.dialer

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.dialer.data.BlocklistCodec
import team.pharos.dialer.data.BlocklistRuleEntity
import team.pharos.dialer.data.DialerBackupPayload
import team.pharos.dialer.data.DialerSyncController
import team.pharos.dialer.data.RecordingRuleEntity
import team.pharos.dialer.data.SpeedDialEntity
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class DialerBackupSecurityTest {

    // region PHAR02 .phvault Backup Round-Trip & Integrity

    @Test
    fun phar02Backup_roundTripPreservesSpeedDialsBlocklistAndRecordingRules() {
        val speedDials = listOf(
            SpeedDialEntity(slot = 2, phoneNumber = "+79991234567", displayName = "Анна \"Дом\""),
            SpeedDialEntity(slot = 9, phoneNumber = "+74950001122", displayName = "Office \\ Main")
        )
        val blocklist = listOf(
            BlocklistRuleEntity(
                id = 11L,
                pattern = "+79991112233",
                matchType = BlockMatchType.EXACT.name,
                label = "Спам-бот\nлиния",
                isAllowlist = false,
                createdAtMillis = 1_700_000_000_000L
            ),
            BlocklistRuleEntity(
                id = 12L,
                pattern = "+7495",
                matchType = BlockMatchType.PREFIX.name,
                label = "Белый список",
                isAllowlist = true,
                createdAtMillis = 1_700_000_005_000L
            ),
            BlocklistRuleEntity(
                id = 13L,
                pattern = "+7812*99??",
                matchType = BlockMatchType.MASK.name,
                label = "",
                isAllowlist = false,
                createdAtMillis = 1_700_000_010_000L
            )
        )
        val recordingRules = listOf(
            RecordingRuleEntity(
                id = 21L,
                targetNumber = "+79997654321",
                action = "ALWAYS_RECORD",
                label = "Юрист"
            ),
            RecordingRuleEntity(
                id = 22L,
                targetNumber = "+74951230000",
                action = "NEVER_RECORD",
                label = "Личный"
            )
        )

        val passphrase = "dialer-backup-passphrase-v2"
        val json = DialerSyncController.encodeRulesSnapshot(speedDials, blocklist, recordingRules)
        val encrypted = PharosVaultStream.encryptBytes(
            plaintext = json.toByteArray(Charsets.UTF_8),
            password = passphrase.toCharArray()
        )

        assertTrue("Expected PHAR02 vault magic", CryptoVaultEngine.isPhar02(encrypted))
        assertArrayEquals(
            PHAR02_MAGIC,
            encrypted.copyOfRange(0, PHAR02_MAGIC.size)
        )
        assertFalse(
            "Ciphertext must not leak plaintext phone numbers",
            String(encrypted, Charsets.ISO_8859_1).contains("+79991234567")
        )

        val decrypted = PharosVaultStream.decryptBytes(encrypted, passphrase.toCharArray())
        val restored: DialerBackupPayload = DialerSyncController.decodeRulesSnapshot(
            String(decrypted, Charsets.UTF_8)
        )

        assertEquals(speedDials, restored.speedDials)
        assertEquals(blocklist, restored.blocklist)
        assertEquals(recordingRules, restored.recordingRules)
    }

    @Test
    fun phar02Backup_rejectsWrongPassphraseBitFlipTruncationAndTrailingBytes() {
        val passphrase = "strong-vault-passphrase"
        val snapshotBytes = DialerSyncController.encodeRulesSnapshot(
            speedDials = listOf(SpeedDialEntity(slot = 3, phoneNumber = "+79990001122", displayName = "Test")),
            blocklist = listOf(
                BlocklistRuleEntity(
                    id = 1L,
                    pattern = "+79990002233",
                    matchType = BlockMatchType.EXACT.name,
                    label = "Spam",
                    isAllowlist = false,
                    createdAtMillis = 1_700_000_000_000L
                )
            ),
            recordingRules = listOf(
                RecordingRuleEntity(id = 2L, targetNumber = "+79990003344", action = "ALWAYS_RECORD", label = "Work")
            )
        ).toByteArray(Charsets.UTF_8)

        val envelope = PharosVaultStream.encryptBytes(
            plaintext = snapshotBytes,
            password = passphrase.toCharArray(),
            iterations = FAST_PBKDF2_ITERATIONS
        )

        // Wrong passphrase
        assertDecryptStreamThrowsZeroBytes(envelope, "wrong-vault-passphrase")

        // Single-bit flip in header, chunk length, and ciphertext/tag
        val tamperPositions = listOf(
            PHAR02_MAGIC.size,          // version byte
            PHAR02_HEADER_BYTES - 1,    // base nonce byte
            PHAR02_HEADER_BYTES + 3,    // chunk length byte
            envelope.size - 1           // final GCM tag byte
        )
        for (pos in tamperPositions) {
            val flipped = envelope.copyOf()
            flipped[pos] = (flipped[pos].toInt() xor 0x01).toByte()
            assertDecryptStreamThrowsZeroBytes(flipped, passphrase)
        }

        // Truncated magic, header, chunk length, and body/tag
        val truncatedSizes = listOf(0, 3, PHAR02_HEADER_BYTES - 1, PHAR02_HEADER_BYTES + 2, envelope.size - 1)
        for (size in truncatedSizes) {
            val truncated = envelope.copyOf(size)
            assertDecryptStreamThrowsZeroBytes(truncated, passphrase)
        }

        // Trailing bytes appended after the final authenticated chunk
        val withSingleTrailingByte = envelope + byteArrayOf(0x00)
        assertDecryptStreamThrowsZeroBytes(withSingleTrailingByte, passphrase)

        val withMultipleTrailingBytes = envelope + byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        assertDecryptStreamThrowsZeroBytes(withMultipleTrailingBytes, passphrase)
    }

    // endregion

    // region PHRK01 Call-Recording Stream Encryption & Tamper Detection

    @Test
    fun phrk01RecordingStream_roundTripWithDistinctRecordingIdContext() {
        val masterKey = ByteArray(MASTER_KEY_BYTES) { index -> ((index * 13 + 7) and 0xFF).toByte() }
        val originalKeySnapshot = masterKey.copyOf()
        val recordingContextA = "team.pharos.dialer.recordings.phrk01.v1:rec-1001".toByteArray(Charsets.UTF_8)
        val recordingContextB = "team.pharos.dialer.recordings.phrk01.v1:rec-1002".toByteArray(Charsets.UTF_8)

        // Multi-chunk synthetic audio payload (3 chunks at MIN_CHUNK_SIZE = 1024)
        val audioPayload = ByteArray(PHRK01_TEST_CHUNK_SIZE * 2 + 371) { index ->
            ((index * 29 + 5) and 0xFF).toByte()
        }

        val cipherA = encryptPhrk01(audioPayload, masterKey, recordingContextA)
        val cipherB = encryptPhrk01(audioPayload, masterKey, recordingContextB)

        assertTrue("Expected PHRK01 magic header", PharosVaultStream.isPhrk01(cipherA))
        assertTrue("Expected PHRK01 magic header", PharosVaultStream.isPhrk01(cipherB))
        assertArrayEquals("encryptStreamWithKey must not mutate caller masterKey", originalKeySnapshot, masterKey)

        val outA = ByteArrayOutputStream()
        PharosVaultStream.decryptStreamWithKey(
            input = ByteArrayInputStream(cipherA),
            output = outA,
            masterKey = masterKey,
            associatedContext = recordingContextA
        )
        assertArrayEquals(audioPayload, outA.toByteArray())
        assertArrayEquals("decryptStreamWithKey must not mutate caller masterKey", originalKeySnapshot, masterKey)

        val outB = ByteArrayOutputStream()
        PharosVaultStream.decryptStreamWithKey(
            input = ByteArrayInputStream(cipherB),
            output = outB,
            masterKey = masterKey,
            associatedContext = recordingContextB
        )
        assertArrayEquals(audioPayload, outB.toByteArray())
    }

    @Test
    fun phrk01RecordingStream_wrongKeyWrongContextHeaderOrChunk0FlipAndSwapEmitZeroBytes() {
        val masterKey = ByteArray(MASTER_KEY_BYTES) { index -> ((index * 17 + 3) and 0xFF).toByte() }
        val wrongKey = masterKey.copyOf().also { it[0] = (it[0].toInt() xor 0xFF).toByte() }
        val contextA = "recording-id:alpha".toByteArray(Charsets.UTF_8)
        val contextB = "recording-id:beta".toByteArray(Charsets.UTF_8)

        val multiChunkAudio = ByteArray(PHRK01_TEST_CHUNK_SIZE * 2 + 257) { index ->
            ((index * 41 + 11) and 0xFF).toByte()
        }
        val envelope = encryptPhrk01(multiChunkAudio, masterKey, contextA)

        // Wrong master key -> 0 bytes emitted directly
        assertPhrk01ThrowsZeroBytes(envelope, wrongKey, contextA)

        // Wrong associated context (swapped recording ID) -> 0 bytes emitted directly
        assertPhrk01ThrowsZeroBytes(envelope, masterKey, contextB)

        // Missing associated context -> 0 bytes emitted directly
        assertPhrk01ThrowsZeroBytes(envelope, masterKey, null)

        // Single-bit flip in header (version, chunk size, salt, base nonce) -> 0 bytes emitted directly
        val headerPositions = listOf(6, 10, 20, PHRK01_HEADER_BYTES - 1)
        for (pos in headerPositions) {
            val flipped = envelope.copyOf()
            flipped[pos] = (flipped[pos].toInt() xor 0x01).toByte()
            assertPhrk01ThrowsZeroBytes(flipped, masterKey, contextA)
        }

        // Single-bit flip in chunk 0 length and ciphertext -> 0 bytes emitted directly
        val chunk0FlipPositions = listOf(PHRK01_HEADER_BYTES + 3, PHRK01_HEADER_BYTES + 12)
        for (pos in chunk0FlipPositions) {
            val flipped = envelope.copyOf()
            flipped[pos] = (flipped[pos].toInt() xor 0x01).toByte()
            assertPhrk01ThrowsZeroBytes(flipped, masterKey, contextA)
        }

        // Chunk swap (chunk 0 <-> chunk 1) -> fails immediately at chunk 0 with 0 bytes emitted directly
        val swapped = swapFirstTwoChunks(envelope, PHRK01_HEADER_BYTES)
        assertPhrk01ThrowsZeroBytes(swapped, masterKey, contextA)

        // Single-chunk stream truncation at header, chunk length, and ciphertext/tag -> 0 bytes emitted directly
        val singleChunkEnvelope = encryptPhrk01(ByteArray(320) { it.toByte() }, masterKey, contextA)
        for (size in listOf(0, 4, PHRK01_HEADER_BYTES - 1, PHRK01_HEADER_BYTES + 2, singleChunkEnvelope.size - 1)) {
            assertPhrk01ThrowsZeroBytes(singleChunkEnvelope.copyOf(size), masterKey, contextA)
        }
    }

    @Test
    fun phrk01RecordingStream_multiChunkMidStreamFlipAndTruncationEmitZeroCommittedBytes() {
        val masterKey = ByteArray(MASTER_KEY_BYTES) { index -> ((index * 23 + 9) and 0xFF).toByte() }
        val context = "recording-id:multi-chunk".toByteArray(Charsets.UTF_8)
        val payload = ByteArray(PHRK01_TEST_CHUNK_SIZE * 2 + 180) { index ->
            ((index * 19 + 1) and 0xFF).toByte()
        }
        val envelope = encryptPhrk01(payload, masterKey, context)

        // Bit flip inside the final chunk
        val flippedLastChunk = envelope.copyOf()
        flippedLastChunk[flippedLastChunk.size - 1] =
            (flippedLastChunk[flippedLastChunk.size - 1].toInt() xor 0x01).toByte()
        assertPhrk01ThrowsWithZeroCommittedBytes(flippedLastChunk, masterKey, context)

        // Truncated inside the final chunk
        val truncatedLastChunk = envelope.copyOf(envelope.size - 12)
        assertPhrk01ThrowsWithZeroCommittedBytes(truncatedLastChunk, masterKey, context)

        // Truncated cleanly between chunk 0 and chunk 1 (premature EOF marks chunk 0 as final -> AAD mismatch)
        val chunk0Len = ByteBuffer.wrap(envelope, PHRK01_HEADER_BYTES, Int.SIZE_BYTES).int
        val truncatedAfterChunk0 = envelope.copyOf(PHRK01_HEADER_BYTES + Int.SIZE_BYTES + chunk0Len)
        assertPhrk01ThrowsZeroBytes(truncatedAfterChunk0, masterKey, context)
    }

    // endregion

    // region BlocklistCodec Security & Normalization

    @Test
    fun blocklistCodec_handlesMalformedJsonOversizedPayloadsAndControlChars() {
        val malformed = listOf(
            "",
            "{}",
            "not-json",
            "[{\"pattern\":\"+79991234567\",\"matchType\":\"EXACT\"}",
            "[{\"pattern\":\"+79991234567\",\"matchType\":\"EXACT\"}] trailing",
            "[{\"pattern\":\"+7999\u00011234567\",\"matchType\":\"EXACT\"}]",
            "[{\"pattern\":\"+7999\\x123\",\"matchType\":\"EXACT\"}]",
            "[{\"pattern\":\"+7999\\uZZZZ\",\"matchType\":\"EXACT\"}]",
            "[".repeat(24) + "]".repeat(24)
        )
        for (sample in malformed) {
            assertTrue(
                "Expected empty list for malformed JSON: $sample",
                BlocklistCodec.decodeJson(sample).isEmpty()
            )
        }

        // Oversized UTF-8 payload (Cyrillic 2 bytes/char exceeds 1 MiB before char count hits 1M)
        val cyrillicLabel = "Я".repeat(540_000)
        val oversizedJson = """[{"pattern":"+79991234567","matchType":"EXACT","label":"$cyrillicLabel"}]"""
        assertTrue(oversizedJson.length < BlocklistCodec.MAX_PAYLOAD_BYTES)
        assertTrue(BlocklistCodec.decodeJson(oversizedJson).isEmpty())

        // Oversized rule count capped safely
        val overCap = (1..(BlocklistCodec.MAX_RULES + 20)).map { index ->
            BlockRule(id = index.toLong(), pattern = "+7999%07d".format(index), matchType = BlockMatchType.EXACT)
        }
        val capped = BlocklistCodec.decodeJson(BlocklistCodec.encodeJson(overCap))
        assertEquals(BlocklistCodec.MAX_RULES, capped.size)
    }

    @Test
    fun blocklistCodec_normalizesRuPlusSevenAndEightAndRoundTripsDuplicatesSafely() {
        val json = """
            [
              {"pattern": "+7 (999) 123-45-67", "matchType": "EXACT", "label": "RU e164"},
              {"pattern": "8 (999) 123-45-67", "matchType": "EXACT", "label": "RU trunk"},
              {"pattern": "999-123-45-67", "matchType": "EXACT", "label": "RU national"},
              {"pattern": "8-495-000-11-22", "matchType": "EXACT", "label": "Allow", "isAllowlist": true},
              {"pattern": "112", "matchType": "EXACT", "label": "Emergency"}
            ]
        """.trimIndent()

        val firstPass = BlocklistCodec.decodeJson(json)
        assertEquals(4, firstPass.size)
        assertEquals("+79991234567", firstPass[0].pattern)
        assertEquals("+79991234567", firstPass[1].pattern)
        assertEquals("+79991234567", firstPass[2].pattern)
        assertEquals("+74950001122", firstPass[3].pattern)
        assertTrue(firstPass[3].isAllowlist)
        assertFalse(firstPass.any { it.pattern == "112" })

        val encoded = BlocklistCodec.encodeJson(firstPass)
        val secondPass = BlocklistCodec.decodeJson(encoded)
        assertEquals(firstPass, secondPass)
        assertEquals(encoded, BlocklistCodec.encodeJson(secondPass))

        val plainLines = """
            # Duplicates across RU formats
            +7 (999) 123-45-67
            8 999 123 45 67
            9991234567
            =SUM(A1:A2)
            +cmd|' /C calc'!A0
        """.trimIndent()
        val decodedLines = BlocklistCodec.decodePlainLines(plainLines)
        assertEquals(3, decodedLines.size)
        assertTrue(decodedLines.all { it.pattern == "+79991234567" && it.matchType == BlockMatchType.EXACT })
    }

    // endregion

    // region SyncEngine Failure Atomicity

    @Test
    fun syncEngine_corruptSnapshotPreservesLocalStateAndSkipsHlcSave() = runTest {
        val localEntities = listOf(sampleBlocklistEntity(hlc = "0000001700000000-000001-local-dev"))
        val initialHlc = HlcTimestamp(physicalMillis = 1_700_000_000L, counter = 1, nodeId = "local-dev")
        val hlcStore = RecordingHlcStore(stored = initialHlc)
        val clock = HybridLogicalClock(nodeId = "local-dev", nowMillis = { 1_700_000_050L })
        val engine = SyncEngine(
            appId = DialerSyncController.APP_ID,
            deviceId = "local-dev",
            clock = clock,
            hlcStore = hlcStore
        )

        // Valid PHAR02 wrapper around malformed snapshot JSON
        val corruptEnvelope = PharosVaultStream.encryptBytes(
            plaintext = "{not-a-valid-snapshot".toByteArray(Charsets.UTF_8),
            password = SYNC_PASSPHRASE.toCharArray(),
            iterations = FAST_PBKDF2_ITERATIONS
        )
        val storage = FakeRemoteStorage(downloaded = corruptEnvelope, uploadSucceeds = true)

        val (result, returnedEntities) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { SYNC_PASSPHRASE.toCharArray() }
        )

        assertTrue("Expected Failure, got $result", result is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (result as SyncResult.Failure).reason)
        assertSame(localEntities, returnedEntities)
        assertEquals(0, storage.uploadCount)
        assertEquals(0, hlcStore.saveCount)
        assertEquals(initialHlc, hlcStore.stored)
        assertEquals(0L, clock.current().physicalMillis)
    }

    @Test
    fun syncEngine_wrongAppIdPreservesLocalStateAndSkipsHlcSave() = runTest {
        val localEntities = listOf(sampleBlocklistEntity(hlc = "0000001700000000-000002-local-dev"))
        val initialHlc = HlcTimestamp(physicalMillis = 1_700_000_000L, counter = 2, nodeId = "local-dev")
        val hlcStore = RecordingHlcStore(stored = initialHlc)
        val clock = HybridLogicalClock(nodeId = "local-dev", nowMillis = { 1_700_000_100L })
        val engine = SyncEngine(
            appId = DialerSyncController.APP_ID,
            deviceId = "local-dev",
            clock = clock,
            hlcStore = hlcStore
        )

        val wrongAppEnvelope = buildSignedEncryptedSnapshot(
            appId = "contacts",
            deviceId = "other-dev",
            hlcTimestamp = "0000001700000010-000001-other-dev",
            entities = emptyList(),
            passphrase = SYNC_PASSPHRASE
        )
        val storage = FakeRemoteStorage(downloaded = wrongAppEnvelope, uploadSucceeds = true)

        val (result, returnedEntities) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { SYNC_PASSPHRASE.toCharArray() }
        )

        assertTrue("Expected Failure, got $result", result is SyncResult.Failure)
        assertEquals(SyncFailureReason.APP_MISMATCH, (result as SyncResult.Failure).reason)
        assertSame(localEntities, returnedEntities)
        assertEquals(0, storage.uploadCount)
        assertEquals(0, hlcStore.saveCount)
        assertEquals(initialHlc, hlcStore.stored)
        assertEquals(0L, clock.current().physicalMillis)
    }

    @Test
    fun syncEngine_uploadFailurePreservesLocalStateAndSkipsHlcSave() = runTest {
        val localEntities = listOf(sampleBlocklistEntity(hlc = "0000001700000000-000003-local-dev"))
        val initialHlc = HlcTimestamp(physicalMillis = 1_700_000_000L, counter = 3, nodeId = "local-dev")
        val hlcStore = RecordingHlcStore(stored = initialHlc)
        val clock = HybridLogicalClock(nodeId = "local-dev", nowMillis = { 1_700_000_200L })
        val engine = SyncEngine(
            appId = DialerSyncController.APP_ID,
            deviceId = "local-dev",
            clock = clock,
            hlcStore = hlcStore
        )

        val storage = FakeRemoteStorage(downloaded = null, uploadSucceeds = false)
        val (result, returnedEntities) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { SYNC_PASSPHRASE.toCharArray() }
        )

        assertTrue("Expected Failure, got $result", result is SyncResult.Failure)
        assertEquals(SyncFailureReason.UPLOAD_FAILED, (result as SyncResult.Failure).reason)
        assertSame(localEntities, returnedEntities)
        assertEquals(1, storage.uploadCount)
        assertEquals(0, hlcStore.saveCount)
        assertEquals(initialHlc, hlcStore.stored)
        assertEquals(0L, clock.current().physicalMillis)
    }

    // endregion

    // region Static Source Checks

    @Test
    fun dialerSyncController_usesSafFileHelperOpenTruncatedOutputStreamAfterEncrypting() {
        val source = resolveExistingFile(
            "src/main/java/team/pharos/dialer/data/DialerSyncController.kt",
            "app-dialer/src/main/java/team/pharos/dialer/data/DialerSyncController.kt"
        ).readText(Charsets.UTF_8)

        val exportBodyMatch = Regex(
            """suspend fun exportToSaf\([\s\S]*?(?=\n    suspend fun |\n    fun )"""
        ).find(source)
        assertNotNull("Could not locate exportToSaf in DialerSyncController.kt", exportBodyMatch)
        val exportBody = exportBodyMatch!!.value

        val encryptIdx = exportBody.indexOf("exportEncryptedBackup(")
        val openTruncatedIdx = exportBody.indexOf("SafFileHelper.openTruncatedOutputStream(")
        assertTrue("exportToSaf must encrypt via exportEncryptedBackup", encryptIdx >= 0)
        assertTrue(
            "DialerSyncController.exportToSaf must open output via SafFileHelper.openTruncatedOutputStream",
            openTruncatedIdx >= 0
        )
        assertTrue(
            "DialerSyncController.exportToSaf must encrypt before calling SafFileHelper.openTruncatedOutputStream",
            encryptIdx < openTruncatedIdx
        )
        assertFalse(
            "DialerSyncController.exportToSaf must not bypass SafFileHelper with raw openOutputStream",
            exportBody.contains("resolver.openOutputStream(")
        )
    }

    @Test
    fun recordingPlayerSheet_usesRunCatchingCancellable() {
        val source = resolveExistingFile(
            "src/main/java/team/pharos/dialer/ui/RecordingPlayerSheet.kt",
            "app-dialer/src/main/java/team/pharos/dialer/ui/RecordingPlayerSheet.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "RecordingPlayerSheet.kt must use runCatchingCancellable",
            source.contains("runCatchingCancellable")
        )
        assertFalse(
            "shareDecryptedRecording must use runCatchingCancellable instead of runCatching",
            Regex("""private suspend fun shareDecryptedRecording\([\s\S]*?:\s*Result<Unit>\s*=\s*runCatching\s*\{""")
                .containsMatchIn(source)
        )
    }

    // endregion

    // region Helpers

    private fun assertDecryptStreamThrowsZeroBytes(envelope: ByteArray, passphrase: String) {
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(envelope),
                output = output,
                password = passphrase.toCharArray()
            )
            fail("Expected DecryptionAuthException for invalid PHAR02 input")
        } catch (_: DecryptionAuthException) {
            assertEquals(
                "Expected 0 partial bytes emitted on PHAR02 decryption failure",
                0,
                output.size()
            )
        }
    }

    private fun encryptPhrk01(
        plaintext: ByteArray,
        masterKey: ByteArray,
        associatedContext: ByteArray?
    ): ByteArray {
        val output = ByteArrayOutputStream()
        PharosVaultStream.encryptStreamWithKey(
            input = ByteArrayInputStream(plaintext),
            output = output,
            masterKey = masterKey,
            chunkSize = PHRK01_TEST_CHUNK_SIZE,
            associatedContext = associatedContext
        )
        return output.toByteArray()
    }

    private fun assertPhrk01ThrowsZeroBytes(
        envelope: ByteArray,
        masterKey: ByteArray,
        associatedContext: ByteArray?
    ) {
        val output = ByteArrayOutputStream()
        try {
            PharosVaultStream.decryptStreamWithKey(
                input = ByteArrayInputStream(envelope),
                output = output,
                masterKey = masterKey,
                associatedContext = associatedContext
            )
            fail("Expected DecryptionAuthException for invalid PHRK01 input")
        } catch (_: DecryptionAuthException) {
            assertEquals(
                "Expected 0 partial bytes emitted on PHRK01 decryption failure",
                0,
                output.size()
            )
        }
    }

    private fun assertPhrk01ThrowsWithZeroCommittedBytes(
        envelope: ByteArray,
        masterKey: ByteArray,
        associatedContext: ByteArray?
    ) {
        val staging = ByteArrayOutputStream()
        var committed = ByteArray(0)
        try {
            PharosVaultStream.decryptStreamWithKey(
                input = ByteArrayInputStream(envelope),
                output = staging,
                masterKey = masterKey,
                associatedContext = associatedContext
            )
            committed = staging.toByteArray()
            fail("Expected DecryptionAuthException for tampered multi-chunk PHRK01 input")
        } catch (_: DecryptionAuthException) {
            staging.reset()
            assertEquals(
                "Atomic caller must commit 0 bytes when PHRK01 decryption throws",
                0,
                committed.size
            )
        }
    }

    private fun swapFirstTwoChunks(envelope: ByteArray, headerSize: Int): ByteArray {
        val chunk0Len = ByteBuffer.wrap(envelope, headerSize, Int.SIZE_BYTES).int
        val chunk0Start = headerSize
        val chunk0End = chunk0Start + Int.SIZE_BYTES + chunk0Len

        val chunk1Len = ByteBuffer.wrap(envelope, chunk0End, Int.SIZE_BYTES).int
        val chunk1Start = chunk0End
        val chunk1End = chunk1Start + Int.SIZE_BYTES + chunk1Len

        val swapped = ByteArrayOutputStream(envelope.size)
        swapped.write(envelope, 0, headerSize)
        swapped.write(envelope, chunk1Start, chunk1End - chunk1Start)
        swapped.write(envelope, chunk0Start, chunk0End - chunk0Start)
        swapped.write(envelope, chunk1End, envelope.size - chunk1End)
        return swapped.toByteArray()
    }

    private fun sampleBlocklistEntity(hlc: String): SyncEntity = SyncEntity(
        entityId = "blocklist_rule:1",
        entityType = "blocklist_rule",
        fields = mapOf(
            "pattern" to SyncFieldValue("+79991234567", hlc),
            "matchType" to SyncFieldValue(BlockMatchType.EXACT.name, hlc),
            "isAllowlist" to SyncFieldValue("false", hlc)
        ),
        updatedHlc = hlc
    )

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
        val digest = SyncSnapshot.computeSha256Hex(unsigned.toJsonBytes())
        val signedBytes = unsigned.copy(sha256 = digest).toJsonBytes()
        return PharosVaultStream.encryptBytes(
            plaintext = signedBytes,
            password = passphrase.toCharArray(),
            iterations = FAST_PBKDF2_ITERATIONS
        )
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private class FakeRemoteStorage(
        private val downloaded: ByteArray?,
        private val uploadSucceeds: Boolean
    ) : SyncRemoteStorage {
        var uploadCount: Int = 0
            private set

        override suspend fun downloadLatest(remoteKey: String): ByteArray? = downloaded?.copyOf()

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadCount++
            return uploadSucceeds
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
        private val PHAR02_MAGIC = "PHAR02".toByteArray(Charsets.US_ASCII)
        private const val PHAR02_HEADER_BYTES = 60
        private const val PHRK01_HEADER_BYTES = 55
        private const val PHRK01_TEST_CHUNK_SIZE = 1_024
        private const val MASTER_KEY_BYTES = 32
        private const val FAST_PBKDF2_ITERATIONS = 100_000
        private const val SYNC_PASSPHRASE = "dialer-sync-test-passphrase"
    }

    // endregion
}
