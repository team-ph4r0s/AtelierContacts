package team.pharos.messages

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.messages.sync.MessageBackupRecord
import team.pharos.messages.sync.MessagesBackupPayload
import team.pharos.messages.sync.MessagesSyncCodec
import team.pharos.messages.sync.MessagesSyncController
import team.pharos.messages.sync.SpamRuleBackupRecord
import team.pharos.messages.sync.ThreadMetaBackupRecord
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class MessagesBackupSecurityTest {

    @Test
    fun phar02RoundTripPreservesCyrillicEmojiDualSimSpamRulesAndThreadMetaWithZeroPlaintextLeak() {
        val payload = richSecurityPayload()
        val plaintext = MessagesSyncCodec.encode(payload)
        val encryptPassphrase = PASSPHRASE.toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plaintext, encryptPassphrase)

        assertTrue("Encrypt passphrase buffer must be wiped", encryptPassphrase.all { it == '\u0000' })
        assertPhar02Header(encrypted)
        assertZeroPlaintextLeakage(encrypted, payload)

        // Independent encryption of identical plaintext must use a fresh salt and nonce.
        val secondEncrypted = PharosVaultStream.encryptBytes(plaintext, PASSPHRASE.toCharArray())
        assertPhar02Header(secondEncrypted)
        assertFalse(
            "Re-encrypting identical payload must produce a new salt",
            encrypted.copyOfRange(PHAR02_SALT_OFFSET, PHAR02_SALT_OFFSET + PHAR02_SALT_BYTES)
                .contentEquals(secondEncrypted.copyOfRange(PHAR02_SALT_OFFSET, PHAR02_SALT_OFFSET + PHAR02_SALT_BYTES))
        )
        assertFalse(
            "Re-encrypting identical payload must produce a new base nonce",
            encrypted.copyOfRange(PHAR02_NONCE_OFFSET, PHAR02_NONCE_OFFSET + PHAR02_NONCE_BYTES)
                .contentEquals(secondEncrypted.copyOfRange(PHAR02_NONCE_OFFSET, PHAR02_NONCE_OFFSET + PHAR02_NONCE_BYTES))
        )
        assertFalse("Ciphertexts must not repeat", encrypted.contentEquals(secondEncrypted))

        val decryptPassphrase = PASSPHRASE.toCharArray()
        val decrypted = PharosVaultStream.decryptBytes(encrypted, decryptPassphrase)
        assertTrue("Decrypt passphrase buffer must be wiped", decryptPassphrase.all { it == '\u0000' })
        assertArrayEquals(plaintext, decrypted)

        val restored = MessagesSyncCodec.decode(decrypted)
        assertEquals(payload.messages.sortedBy { it.uid }, restored.messages)
        assertEquals(payload.spamRules.sortedBy { it.uid }, restored.spamRules)
        assertEquals(payload.threadMeta.sortedBy { it.addressKey }, restored.threadMeta)
        assertEquals(setOf(-1, 0, 1), restored.messages.map { it.simSlot }.toSet())
        assertEquals(
            setOf("EXACT", "PREFIX", "KEYWORD"),
            restored.spamRules.map { it.matchType }.toSet()
        )
        assertEquals(
            setOf("BLOCK", "ALLOW"),
            restored.spamRules.map { it.action }.toSet()
        )
        assertTrue(restored.threadMeta.any { it.isPinned && !it.isArchived && !it.isMuted })
        assertTrue(restored.threadMeta.any { !it.isPinned && it.isArchived && it.isMuted })
        assertTrue(restored.threadMeta.any { it.isPinned && !it.isArchived && it.isMuted })

        // Verify multi-chunk streaming round-trip with small chunk size.
        val multiChunkPayload = payload.copy(
            messages = payload.messages + (1..6).map { index ->
                MessageBackupRecord(
                    uid = "msg-chunk-$index",
                    address = "+7999000770$index",
                    body = "Длинное сообщение #$index с кириллицей и эмодзи 🔐📱 — ".repeat(6),
                    timestampMillis = 1_770_001_000_000L + index,
                    isOutgoing = index % 2 == 0,
                    isRead = index % 3 != 0,
                    simSlot = index % 2
                )
            }
        )
        val multiPlain = MessagesSyncCodec.encode(multiChunkPayload)
        assertTrue("Multi-chunk test payload must span multiple 1 KiB chunks", multiPlain.size > STREAM_CHUNK_SIZE * 2)

        val streamCipherOut = ByteArrayOutputStream()
        PharosVaultStream.encryptStream(
            input = ByteArrayInputStream(multiPlain),
            output = streamCipherOut,
            password = PASSPHRASE.toCharArray(),
            chunkSize = STREAM_CHUNK_SIZE,
            iterations = TEST_KDF_ITERATIONS
        )
        val streamCipher = streamCipherOut.toByteArray()
        assertPhar02Header(streamCipher)
        assertZeroPlaintextLeakage(streamCipher, multiChunkPayload)

        val streamPlainOut = ByteArrayOutputStream()
        PharosVaultStream.decryptStream(
            input = ByteArrayInputStream(streamCipher),
            output = streamPlainOut,
            password = PASSPHRASE.toCharArray()
        )
        assertArrayEquals(multiPlain, streamPlainOut.toByteArray())
    }

    @Test
    fun phar02SingleBitFlipAcrossEveryHeaderAndBodyFieldThrowsWithZeroEmittedBytes() {
        val payload = richSecurityPayload()
        val plaintext = MessagesSyncCodec.encode(payload)
        assertTrue("Single-chunk layout required", plaintext.size < SINGLE_CHUNK_SIZE)

        val vault = encryptSingleChunkFast(plaintext)
        val ciphertextStart = PHAR02_CIPHERTEXT_OFFSET
        val tagStart = vault.size - PHAR02_TAG_BYTES
        val expectedLength = PHAR02_CHUNK_LEN_OFFSET + PHAR02_CHUNK_LEN_BYTES + plaintext.size + PHAR02_TAG_BYTES
        assertEquals(expectedLength, vault.size)

        val positionsToFlip = LinkedHashMap<String, Int>().apply {
            // Header magic (0..5), version (6), KDF ID (7)
            for (index in 0..7) {
                put("header[$index]", index)
            }
            // PBKDF2 iterations (8..11)
            for (index in 8..11) {
                put("iterations[$index]", index)
            }
            // Chunk size (12..15)
            for (index in 12..15) {
                put("chunkSize[$index]", index)
            }
            // Salt (16..47)
            put("salt[start]", PHAR02_SALT_OFFSET)
            put("salt[mid]", PHAR02_SALT_OFFSET + PHAR02_SALT_BYTES / 2)
            put("salt[end]", PHAR02_SALT_OFFSET + PHAR02_SALT_BYTES - 1)
            // Base nonce (48..59)
            put("nonce[start]", PHAR02_NONCE_OFFSET)
            put("nonce[mid]", PHAR02_NONCE_OFFSET + PHAR02_NONCE_BYTES / 2)
            put("nonce[end]", PHAR02_NONCE_OFFSET + PHAR02_NONCE_BYTES - 1)
            // Chunk length prefix (60..63)
            for (index in PHAR02_CHUNK_LEN_OFFSET until PHAR02_CHUNK_LEN_OFFSET + PHAR02_CHUNK_LEN_BYTES) {
                put("chunkLength[$index]", index)
            }
            // Ciphertext bytes
            put("ciphertext[start]", ciphertextStart)
            put("ciphertext[quarter]", ciphertextStart + plaintext.size / 4)
            put("ciphertext[mid]", ciphertextStart + plaintext.size / 2)
            put("ciphertext[end]", tagStart - 1)
            // Every byte of the 16-byte GCM tag
            for (offset in 0 until PHAR02_TAG_BYTES) {
                put("gcmTag[$offset]", tagStart + offset)
            }
        }

        val untouchedCopy = vault.copyOf()
        for ((label, index) in positionsToFlip) {
            val mutated = vault.copyOf()
            mutated[index] = (mutated[index].toInt() xor 0x01).toByte()
            assertDecryptStreamRejectsSilently(label, mutated, PASSPHRASE)
        }

        assertArrayEquals(untouchedCopy, vault)
        assertArrayEquals(plaintext, PharosVaultStream.decryptBytes(vault, PASSPHRASE.toCharArray()))
    }

    @Test
    fun phar02TruncatedAndTrailingBytesThrowWithZeroEmittedBytes() {
        val plaintext = MessagesSyncCodec.encode(richSecurityPayload())
        val vault = encryptSingleChunkFast(plaintext)

        val truncationLengths = listOf(
            0,
            1,
            5,
            6,
            7,
            PHAR02_HEADER_BYTES - 1,
            PHAR02_HEADER_BYTES,
            PHAR02_CHUNK_LEN_OFFSET + PHAR02_CHUNK_LEN_BYTES - 1,
            PHAR02_CIPHERTEXT_OFFSET,
            PHAR02_CIPHERTEXT_OFFSET + plaintext.size / 2,
            vault.size - PHAR02_TAG_BYTES,
            vault.size - 1
        )
        for (length in truncationLengths) {
            assertDecryptStreamRejectsSilently("truncated($length)", vault.copyOf(length), PASSPHRASE)
        }

        val trailingPayloads = listOf(
            "trailing(1x00)" to byteArrayOf(0x00),
            "trailing(1xFF)" to byteArrayOf(0xFF.toByte()),
            "trailing(4)" to byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()),
            "trailing(32)" to ByteArray(32) { it.toByte() }
        )
        for ((label, suffix) in trailingPayloads) {
            assertDecryptStreamRejectsSilently(label, vault + suffix, PASSPHRASE)
        }
    }

    @Test
    fun wrongPassphraseVariantsLeaveCallerDataUntouchedAndWipeBuffer() = runTest {
        val payload = richSecurityPayload()
        val plaintext = MessagesSyncCodec.encode(payload)
        val vault = encryptSingleChunkFast(plaintext)
        val vaultSnapshot = vault.copyOf()

        val wrongPassphrases = listOf(
            "wrong-passphrase-completely",
            PASSPHRASE.replaceFirstChar { it.uppercaseChar() },
            "$PASSPHRASE ",
            " $PASSPHRASE",
            "неверная-парольная-фраза-🔑",
            ""
        )

        for (candidate in wrongPassphrases) {
            val buffer = candidate.toCharArray()
            val out = ByteArrayOutputStream()
            try {
                PharosVaultStream.decryptStream(ByteArrayInputStream(vault), out, buffer)
                fail("Expected DecryptionAuthException for wrong passphrase variant")
            } catch (_: DecryptionAuthException) {
                assertEquals("Output must stay empty on auth failure", 0, out.size())
                assertTrue("Passphrase buffer must be wiped", buffer.all { it == '\u0000' })
            }
        }
        assertArrayEquals("Caller ciphertext must remain untouched", vaultSnapshot, vault)

        // SyncEngine must preserve local entities, remote blob, and HLC on wrong passphrase.
        val baseTime = 1_770_000_000_000L
        val persistedHlc = HlcTimestamp(baseTime, 3, "messages-prev-node")
        val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
        val localClock = HybridLogicalClock("messages-device-a", nowMillis = { baseTime + 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(payload, localClock)
        val localClockBefore = localClock.current()

        val remoteBlob = buildEncryptedSnapshot(
            appId = MessagesSyncController.APP_ID,
            deviceId = "messages-device-b",
            hlcTimestamp = HlcTimestamp(baseTime + 2_000L, 0, "messages-device-b").toString(),
            entities = localEntities,
            passphrase = PASSPHRASE
        )
        val remoteSnapshotBefore = remoteBlob.copyOf()
        val storage = FakeRemoteStorage(blob = remoteBlob)
        val providedBuffer = "incorrect-sync-passphrase".toCharArray()

        val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)
        val (result, returnedEntities) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { providedBuffer }
        )

        assertTrue(result is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (result as SyncResult.Failure).reason)
        assertSame(localEntities, returnedEntities)
        assertEquals(0, storage.uploadCount)
        assertArrayEquals(remoteSnapshotBefore, storage.blob)
        assertEquals(0, hlcStore.saveCalls)
        assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
        assertEquals(localClockBefore, localClock.current())
        assertTrue("SyncEngine must wipe caller passphrase buffer", providedBuffer.all { it == '\u0000' })
    }

    @Test
    fun syncEngineCorruptSnapshotsPreserveLocalEntitiesAndHlc() = runTest {
        val baseTime = 1_770_000_000_000L
        val payload = richSecurityPayload()
        val persistedHlc = HlcTimestamp(baseTime, 7, "messages-origin")
        val localClock = HybridLogicalClock("messages-device-a", nowMillis = { baseTime + 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(payload, localClock)
        val localClockBefore = localClock.current()

        val validUnsigned = SyncSnapshot(
            appId = MessagesSyncController.APP_ID,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION,
            deviceId = "messages-device-b",
            hlcTimestamp = HlcTimestamp(baseTime + 2_000L, 0, "messages-device-b").toString(),
            entities = localEntities,
            sha256 = ""
        )
        val validDigest = SyncSnapshot.computeSha256Hex(validUnsigned.toJsonBytes())
        val tamperedDigest = flipFirstHexChar(validDigest)

        val cases = listOf(
            Triple(
                "garbage plaintext",
                encryptSingleChunkFast("not-json-at-all-{[".toByteArray(StandardCharsets.UTF_8)),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "truncated json plaintext",
                encryptSingleChunkFast(validUnsigned.toJsonBytes().copyOf(24)),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "unsupported future schema version",
                buildEncryptedSnapshot(
                    appId = MessagesSyncController.APP_ID,
                    deviceId = "messages-device-b",
                    hlcTimestamp = validUnsigned.hlcTimestamp,
                    entities = localEntities,
                    passphrase = PASSPHRASE,
                    schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION + 1
                ),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "single-char tampered sha256 digest",
                buildEncryptedSnapshot(
                    appId = MessagesSyncController.APP_ID,
                    deviceId = "messages-device-b",
                    hlcTimestamp = validUnsigned.hlcTimestamp,
                    entities = localEntities,
                    passphrase = PASSPHRASE,
                    sha256Override = tamperedDigest
                ),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "unencrypted non-PHAR02 bytes",
                validUnsigned.toJsonBytes(),
                SyncFailureReason.AUTH_FAILED
            )
        )

        for ((label, blob, expectedReason) in cases) {
            val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
            val storage = FakeRemoteStorage(blob = blob.copyOf())
            val blobBefore = blob.copyOf()
            val passphraseBuffer = PASSPHRASE.toCharArray()
            val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)

            val (result, returned) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = storage,
                passphraseProvider = { passphraseBuffer }
            )

            assertTrue("Expected failure for $label", result is SyncResult.Failure)
            assertEquals("Wrong failure reason for $label", expectedReason, (result as SyncResult.Failure).reason)
            assertSame("Local entities reference must be preserved for $label", localEntities, returned)
            assertEquals("Must not upload for $label", 0, storage.uploadCount)
            assertArrayEquals("Remote blob must stay unchanged for $label", blobBefore, storage.blob)
            assertEquals("Must not save HLC for $label", 0, hlcStore.saveCalls)
            assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
            assertEquals(localClockBefore, localClock.current())
            assertTrue("Passphrase must be wiped for $label", passphraseBuffer.all { it == '\u0000' })
        }
    }

    @Test
    fun syncEngineWrongAppIdAcrossSiblingAppsPreservesLocalEntitiesAndHlc() = runTest {
        val baseTime = 1_770_000_000_000L
        val payload = richSecurityPayload()
        val persistedHlc = HlcTimestamp(baseTime, 9, "messages-origin")
        val localClock = HybridLogicalClock("messages-device-a", nowMillis = { baseTime + 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(payload, localClock)
        val localClockBefore = localClock.current()

        val siblingAppIds = listOf(
            "pharos-contacts",
            "pharos-dialer",
            "pharos-notes",
            "pharos-calendar",
            "pharos-files"
        )
        for (wrongAppId in siblingAppIds) {
            val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
            val remoteBlob = buildEncryptedSnapshot(
                appId = wrongAppId,
                deviceId = "sibling-device",
                hlcTimestamp = HlcTimestamp(baseTime + 5_000L, 0, "sibling-device").toString(),
                entities = localEntities,
                passphrase = PASSPHRASE
            )
            val storage = FakeRemoteStorage(blob = remoteBlob.copyOf())
            val passphraseBuffer = PASSPHRASE.toCharArray()
            val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)

            val (result, returned) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = storage,
                passphraseProvider = { passphraseBuffer }
            )

            assertTrue("Expected failure for appId=$wrongAppId", result is SyncResult.Failure)
            assertEquals(SyncFailureReason.APP_MISMATCH, (result as SyncResult.Failure).reason)
            assertSame(localEntities, returned)
            assertEquals(0, storage.uploadCount)
            assertArrayEquals(remoteBlob, storage.blob)
            assertEquals(0, hlcStore.saveCalls)
            assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
            assertEquals(localClockBefore, localClock.current())
            assertTrue(passphraseBuffer.all { it == '\u0000' })
        }
    }

    @Test
    fun syncEngineUploadFailureAndCancellationPreserveLocalEntitiesAndHlc() = runTest {
        val baseTime = 1_770_000_000_000L
        val payload = richSecurityPayload()
        val persistedHlc = HlcTimestamp(baseTime, 11, "messages-origin")
        val localClock = HybridLogicalClock("messages-device-a", nowMillis = { baseTime + 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(payload, localClock)
        val localClockBefore = localClock.current()

        // 1. upload() returns false -> UPLOAD_FAILED, verifies uploaded ciphertext leaks zero plaintext.
        run {
            val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
            val storage = FakeRemoteStorage(blob = null, uploadResult = false)
            val passphraseBuffer = PASSPHRASE.toCharArray()
            val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)

            val (result, returned) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = storage,
                passphraseProvider = { passphraseBuffer }
            )

            assertTrue(result is SyncResult.Failure)
            assertEquals(SyncFailureReason.UPLOAD_FAILED, (result as SyncResult.Failure).reason)
            assertSame(localEntities, returned)
            assertEquals(1, storage.uploadCount)
            assertNotNull(storage.lastUploadedBytes)
            assertPhar02Header(storage.lastUploadedBytes!!)
            assertZeroPlaintextLeakage(storage.lastUploadedBytes!!, payload)
            assertEquals(0, hlcStore.saveCalls)
            assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
            assertEquals(localClockBefore, localClock.current())
            assertTrue(passphraseBuffer.all { it == '\u0000' })
        }

        // 2. upload() throws IOException -> NETWORK_ERROR failure, HLC and localEntities preserved.
        run {
            val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
            val storage = FakeRemoteStorage(uploadError = IOException("network dropped"))
            val passphraseBuffer = PASSPHRASE.toCharArray()
            val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)

            val (result, returned) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = storage,
                passphraseProvider = { passphraseBuffer }
            )

            assertTrue(result is SyncResult.Failure)
            assertEquals(SyncFailureReason.NETWORK_ERROR, (result as SyncResult.Failure).reason)
            assertSame(localEntities, returned)
            assertEquals(0, hlcStore.saveCalls)
            assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
            assertEquals(localClockBefore, localClock.current())
            assertTrue(passphraseBuffer.all { it == '\u0000' })
        }

        // 3. CancellationException during downloadLatest must propagate and wipe passphrase.
        run {
            val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
            val storage = FakeRemoteStorage(downloadError = CancellationException("cancelled during pull"))
            val passphraseBuffer = PASSPHRASE.toCharArray()
            val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)

            try {
                engine.synchronize(
                    localEntities = localEntities,
                    remoteStorage = storage,
                    passphraseProvider = { passphraseBuffer }
                )
                fail("Expected CancellationException during downloadLatest")
            } catch (_: CancellationException) {
                assertEquals(0, storage.uploadCount)
                assertEquals(0, hlcStore.saveCalls)
                assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
                assertEquals(localClockBefore, localClock.current())
                assertTrue(passphraseBuffer.all { it == '\u0000' })
            }
        }

        // 4. CancellationException during upload must propagate without advancing HLC or modifying blob.
        run {
            val hlcStore = FakeHlcStore(mapOf(MessagesSyncController.APP_ID to persistedHlc))
            val existingBlob = buildEncryptedSnapshot(
                appId = MessagesSyncController.APP_ID,
                deviceId = "messages-device-b",
                hlcTimestamp = HlcTimestamp(baseTime + 2_000L, 0, "messages-device-b").toString(),
                entities = emptyList(),
                passphrase = PASSPHRASE
            )
            val storage = FakeRemoteStorage(
                blob = existingBlob.copyOf(),
                uploadError = CancellationException("cancelled during push")
            )
            val passphraseBuffer = PASSPHRASE.toCharArray()
            val engine = SyncEngine(MessagesSyncController.APP_ID, "messages-device-a", localClock, hlcStore = hlcStore)

            try {
                engine.synchronize(
                    localEntities = localEntities,
                    remoteStorage = storage,
                    passphraseProvider = { passphraseBuffer }
                )
                fail("Expected CancellationException during upload")
            } catch (_: CancellationException) {
                assertEquals(1, storage.uploadCount)
                assertArrayEquals(existingBlob, storage.blob)
                assertEquals(0, hlcStore.saveCalls)
                assertEquals(persistedHlc, hlcStore.values[MessagesSyncController.APP_ID])
                assertEquals(localClockBefore, localClock.current())
                assertTrue(passphraseBuffer.all { it == '\u0000' })
            }
        }
    }

    @Test
    fun messagesSyncControllerEncryptsBeforeSafTruncateAndHandlesCancellationSafely() {
        val controllerFile = listOf(
            File("src/main/java/team/pharos/messages/sync/MessagesSyncController.kt"),
            File("app-messages/src/main/java/team/pharos/messages/sync/MessagesSyncController.kt")
        ).firstOrNull(File::isFile)
            ?: error("MessagesSyncController.kt not found from working directory ${File(".").absolutePath}")

        val source = controllerFile.readText(StandardCharsets.UTF_8)

        assertTrue(
            "MessagesSyncController.kt must import runCatchingCancellable",
            source.contains("import team.pharos.common.runCatchingCancellable")
        )
        assertFalse(
            "MessagesSyncController.kt must never use plain runCatching",
            Regex("\\brunCatching\\s*[{(]").containsMatchIn(source)
        )

        // Ensure SafFileHelper.openTruncatedOutputStream is only invoked after full in-memory encryption.
        val openMatches = Regex("SafFileHelper\\.openTruncatedOutputStream\\s*\\(").findAll(source).toList()
        assertEquals(
            "Expected exactly one SafFileHelper.openTruncatedOutputStream call in MessagesSyncController.kt",
            1,
            openMatches.size
        )

        val exportToSafBody = extractFunctionBody(source, "exportToSaf")
        val encryptIndex = exportToSafBody.indexOf("PharosVaultStream.encryptBytes(")
        val wipePlainIndex = exportToSafBody.indexOf("plainBytes.fill(0)")
        val openIndex = exportToSafBody.indexOf("SafFileHelper.openTruncatedOutputStream(")
        assertTrue("exportToSaf must call PharosVaultStream.encryptBytes", encryptIndex >= 0)
        assertTrue("exportToSaf must wipe plainBytes before opening SAF output", wipePlainIndex > encryptIndex)
        assertTrue("exportToSaf must call SafFileHelper.openTruncatedOutputStream", openIndex >= 0)
        assertTrue(
            "exportToSaf must encrypt and wipe plaintext before truncating destination URI",
            encryptIndex < wipePlainIndex && wipePlainIndex < openIndex
        )
        assertTrue(
            "exportToSaf finally block must wipe encryptedBytes and passphrase buffers",
            exportToSafBody.contains("encryptedBytes.fill(0)") &&
                exportToSafBody.contains("passphraseCopy.fill('\\u0000')") &&
                exportToSafBody.contains("passphrase.fill('\\u0000')")
        )

        // Every suspend function must avoid plain runCatching and either use runCatchingCancellable
        // or explicitly rethrow CancellationException before any broader catch block.
        val suspendFunctions = extractSuspendFunctions(source)
        assertTrue(
            "Expected at least 8 suspend functions in MessagesSyncController.kt, found ${suspendFunctions.size}",
            suspendFunctions.size >= 8
        )

        val expectedRunCatchingCancellableUsers = setOf(
            "syncPayload",
            "loadAuditEntries",
            "buildSyncSetupUiState",
            "persistSafConfigCheckpoint"
        )
        val foundNames = suspendFunctions.map { it.first }.toSet()
        for (requiredName in expectedRunCatchingCancellableUsers) {
            assertTrue("Expected suspend fun $requiredName in MessagesSyncController.kt", requiredName in foundNames)
        }

        val catchHeaderRegex = Regex("\\bcatch\\s*\\([^)]*\\)")
        for ((name, body) in suspendFunctions) {
            assertFalse(
                "suspend fun $name must not use plain runCatching",
                Regex("\\brunCatching\\s*[{(]").containsMatchIn(body)
            )
            if (name in expectedRunCatchingCancellableUsers) {
                assertTrue(
                    "suspend fun $name must use runCatchingCancellable",
                    body.contains("runCatchingCancellable")
                )
            }
            val catches = catchHeaderRegex.findAll(body).toList()
            if (catches.isNotEmpty()) {
                val firstCatch = catches.first()
                assertTrue(
                    "suspend fun $name must catch CancellationException before broader catches",
                    firstCatch.value.contains("CancellationException")
                )
                val afterFirstCatch = body.substring(firstCatch.range.last + 1, (firstCatch.range.last + 80).coerceAtMost(body.length))
                assertTrue(
                    "suspend fun $name must immediately rethrow CancellationException",
                    Regex("^\\s*\\{\\s*throw\\s+[A-Za-z0-9_]+").containsMatchIn(afterFirstCatch)
                )
            }
        }
    }

    private fun assertPhar02Header(bytes: ByteArray) {
        assertTrue("Ciphertext must be at least $PHAR02_HEADER_BYTES bytes", bytes.size >= PHAR02_HEADER_BYTES)
        assertEquals("PHAR02", String(bytes, 0, 6, StandardCharsets.US_ASCII))
        assertEquals("PHAR02 version must be 0x02", 0x02.toByte(), bytes[6])
        assertEquals("PHAR02 KDF id must be PBKDF2-SHA256 (0x01)", 0x01.toByte(), bytes[7])
    }

    private fun assertZeroPlaintextLeakage(ciphertext: ByteArray, payload: MessagesBackupPayload) {
        val sensitiveStrings = buildList {
            for (message in payload.messages) {
                add(message.body)
                add(message.address)
            }
            for (rule in payload.spamRules) {
                add(rule.pattern)
                if (rule.label.isNotBlank()) add(rule.label)
            }
            for (meta in payload.threadMeta) {
                add(meta.addressKey)
            }
            add("739104")
            add("PHMSG1")
        }.distinct().filter { it.length >= 4 }

        val encodings = listOf(
            "UTF-8" to StandardCharsets.UTF_8,
            "UTF-16LE" to StandardCharsets.UTF_16LE,
            "UTF-16BE" to StandardCharsets.UTF_16BE
        )
        for (secret in sensitiveStrings) {
            for ((encodingName, charset) in encodings) {
                val needle = secret.toByteArray(charset)
                assertFalse(
                    "Ciphertext leaked $encodingName bytes of sensitive field",
                    containsSubarray(ciphertext, needle)
                )
            }
        }
    }

    private fun containsSubarray(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty()) return false
        if (needle.size > haystack.size) return false
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }

    private fun encryptSingleChunkFast(plaintext: ByteArray): ByteArray =
        PharosVaultStream.encryptBytes(
            plaintext = plaintext,
            password = PASSPHRASE.toCharArray(),
            chunkSize = SINGLE_CHUNK_SIZE,
            iterations = TEST_KDF_ITERATIONS
        )

    private fun assertDecryptStreamRejectsSilently(label: String, bytes: ByteArray, passphrase: String) {
        val output = ByteArrayOutputStream()
        val passphraseBuffer = passphrase.toCharArray()
        try {
            PharosVaultStream.decryptStream(
                input = ByteArrayInputStream(bytes),
                output = output,
                password = passphraseBuffer
            )
            fail("Expected DecryptionAuthException for $label")
        } catch (_: DecryptionAuthException) {
            assertEquals("decryptStream emitted partial bytes for $label", 0, output.size())
            assertTrue("decryptStream must wipe passphrase for $label", passphraseBuffer.all { it == '\u0000' })
        }
    }

    private fun flipFirstHexChar(hex: String): String {
        val replacement = if (hex[0] == 'a') 'b' else 'a'
        val flipped = replacement + hex.substring(1)
        assertNotEquals(hex, flipped)
        return flipped
    }

    private fun buildEncryptedSnapshot(
        appId: String,
        deviceId: String,
        hlcTimestamp: String,
        entities: List<SyncEntity>,
        passphrase: String,
        schemaVersion: Int = SyncSnapshot.CURRENT_SCHEMA_VERSION,
        sha256Override: String? = null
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
        val finalSnapshot = unsigned.copy(sha256 = sha256Override ?: digestHex)
        val plainBytes = finalSnapshot.toJsonBytes()
        return try {
            PharosVaultStream.encryptBytes(
                plaintext = plainBytes,
                password = passphrase.toCharArray(),
                chunkSize = SINGLE_CHUNK_SIZE,
                iterations = TEST_KDF_ITERATIONS
            )
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun extractSuspendFunctions(source: String): List<Pair<String, String>> {
        val regex = Regex("\\bsuspend\\s+fun\\s+([A-Za-z0-9_]+)\\s*\\(")
        return regex.findAll(source).map { match ->
            val name = match.groupValues[1]
            name to extractBodyStartingAt(source, match.range.last)
        }.toList()
    }

    private fun extractFunctionBody(source: String, functionName: String): String {
        val match = Regex("\\bfun\\s+${Regex.escape(functionName)}\\s*\\(").find(source)
            ?: error("Function $functionName not found in MessagesSyncController.kt")
        return extractBodyStartingAt(source, match.range.last)
    }

    private fun extractBodyStartingAt(source: String, openParenIndex: Int): String {
        var index = openParenIndex
        var parenDepth = 0
        while (index < source.length) {
            when (source[index]) {
                '(' -> parenDepth++
                ')' -> {
                    parenDepth--
                    if (parenDepth == 0) break
                }
            }
            index++
        }
        val openBraceIndex = source.indexOf('{', startIndex = index + 1)
        assertTrue("Opening brace not found after index $index", openBraceIndex >= 0)

        var depth = 0
        var cursor = openBraceIndex
        while (cursor < source.length) {
            val ch = source[cursor]
            val next = if (cursor + 1 < source.length) source[cursor + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    cursor = source.indexOf('\n', cursor + 2).takeIf { it >= 0 } ?: source.length
                    continue
                }
                ch == '/' && next == '*' -> {
                    cursor = source.indexOf("*/", cursor + 2).takeIf { it >= 0 }?.plus(2) ?: source.length
                    continue
                }
                ch == '"' -> {
                    cursor++
                    while (cursor < source.length) {
                        if (source[cursor] == '\\') {
                            cursor += 2
                            continue
                        }
                        if (source[cursor] == '"') break
                        cursor++
                    }
                }
                ch == '\'' -> {
                    cursor++
                    while (cursor < source.length) {
                        if (source[cursor] == '\\') {
                            cursor += 2
                            continue
                        }
                        if (source[cursor] == '\'') break
                        cursor++
                    }
                }
                ch == '{' -> depth++
                ch == '}' -> {
                    depth--
                    if (depth == 0) {
                        return source.substring(openBraceIndex, cursor + 1)
                    }
                }
            }
            cursor++
        }
        error("Unclosed function body starting at index $openBraceIndex")
    }

    private fun richSecurityPayload(): MessagesBackupPayload = MessagesBackupPayload(
        messages = listOf(
            MessageBackupRecord(
                uid = "sec-msg-1",
                address = "+79998887766",
                body = "Секретный код подтверждения: 739104. Не передавайте 🔐",
                timestampMillis = 1_770_000_100_000L,
                isOutgoing = false,
                isRead = false,
                simSlot = 0
            ),
            MessageBackupRecord(
                uid = "sec-msg-2",
                address = "+447700900123",
                body = "Встретимся у метро «Тверская» 👨‍👩‍👧‍👦🇷🇺 — заберу документы",
                timestampMillis = 1_770_000_200_000L,
                isOutgoing = true,
                isRead = true,
                simSlot = 1
            ),
            MessageBackupRecord(
                uid = "sec-msg-3",
                address = "PrivateBank",
                body = "Перевод выполнен успешно ✨\nБаланс обновлён",
                timestampMillis = 1_770_000_300_000L,
                isOutgoing = false,
                isRead = true,
                simSlot = -1
            )
        ),
        spamRules = listOf(
            SpamRuleBackupRecord(
                uid = "rule-exact-block",
                pattern = "+78005553535",
                matchType = "EXACT",
                action = "BLOCK",
                label = "Точный спам-номер",
                createdAtMillis = 1_770_000_010_000L
            ),
            SpamRuleBackupRecord(
                uid = "rule-prefix-block",
                pattern = "+7495000",
                matchType = "PREFIX",
                action = "BLOCK",
                label = "Префикс обзвона",
                createdAtMillis = 1_770_000_020_000L
            ),
            SpamRuleBackupRecord(
                uid = "rule-keyword-block",
                pattern = "микрозайм",
                matchType = "KEYWORD",
                action = "BLOCK",
                label = "Финансовый спам",
                createdAtMillis = 1_770_000_030_000L
            ),
            SpamRuleBackupRecord(
                uid = "rule-exact-allow",
                pattern = "+79991112233",
                matchType = "EXACT",
                action = "ALLOW",
                label = "Белый номер",
                createdAtMillis = 1_770_000_040_000L
            ),
            SpamRuleBackupRecord(
                uid = "rule-prefix-allow",
                pattern = "+7999888",
                matchType = "PREFIX",
                action = "ALLOW",
                label = "Семейный префикс",
                createdAtMillis = 1_770_000_050_000L
            ),
            SpamRuleBackupRecord(
                uid = "rule-keyword-allow",
                pattern = "подтверждения",
                matchType = "KEYWORD",
                action = "ALLOW",
                label = "Банковские коды",
                createdAtMillis = 1_770_000_060_000L
            )
        ),
        threadMeta = listOf(
            ThreadMetaBackupRecord(
                addressKey = "+79998887766",
                isPinned = true,
                isArchived = false,
                isMuted = false,
                updatedAtMillis = 1_770_000_300_000L
            ),
            ThreadMetaBackupRecord(
                addressKey = "+447700900123",
                isPinned = false,
                isArchived = true,
                isMuted = true,
                updatedAtMillis = 1_770_000_250_000L
            ),
            ThreadMetaBackupRecord(
                addressKey = "privatebank",
                isPinned = true,
                isArchived = false,
                isMuted = true,
                updatedAtMillis = 1_770_000_275_000L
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
        var lastUploadedBytes: ByteArray? = null

        override suspend fun downloadLatest(remoteKey: String): ByteArray? {
            downloadError?.let { throw it }
            return blob?.copyOf()
        }

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadCount++
            lastUploadedBytes = encryptedBytes.copyOf()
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

    private companion object {
        const val PASSPHRASE = "vault-security-test-пароль-2026"
        const val TEST_KDF_ITERATIONS = 100_000
        const val SINGLE_CHUNK_SIZE = 4_096
        const val STREAM_CHUNK_SIZE = 1_024
        const val PHAR02_HEADER_BYTES = 60
        const val PHAR02_SALT_OFFSET = 16
        const val PHAR02_SALT_BYTES = 32
        const val PHAR02_NONCE_OFFSET = 48
        const val PHAR02_NONCE_BYTES = 12
        const val PHAR02_CHUNK_LEN_OFFSET = 60
        const val PHAR02_CHUNK_LEN_BYTES = 4
        const val PHAR02_CIPHERTEXT_OFFSET = 64
        const val PHAR02_TAG_BYTES = 16
    }
}
