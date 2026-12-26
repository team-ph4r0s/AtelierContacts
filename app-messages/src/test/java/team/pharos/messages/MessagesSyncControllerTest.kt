package team.pharos.messages

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import team.pharos.sync.hlc.SharedPrefsHlcStore
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class MessagesSyncControllerTest {

    @Test
    fun appIdMatchesPharosMessagesContract() {
        assertEquals("pharos-messages", MessagesSyncController.APP_ID)
    }

    @Test
    fun roundTripFullPayloadPreservesCyrillicEmojiAndAllFields() {
        val payload = samplePayload()

        val encoded = MessagesSyncCodec.encode(payload)
        val decoded = MessagesSyncCodec.decode(encoded)

        assertEquals(payload.messages.sortedBy { it.uid }, decoded.messages)
        assertEquals(payload.spamRules.sortedBy { it.uid }, decoded.spamRules)
        assertEquals(payload.threadMeta.sortedBy { it.addressKey }, decoded.threadMeta)
        assertEquals(payload.totalItemCount, decoded.totalItemCount)
    }

    @Test
    fun roundTripEmptyPayloadSucceeds() {
        val empty = MessagesBackupPayload()

        val encoded = MessagesSyncCodec.encode(empty)
        val decoded = MessagesSyncCodec.decode(encoded)

        assertEquals(MessagesSyncCodec.HEADER_BYTES + 12, encoded.size)
        assertEquals(empty, decoded)
    }

    @Test
    fun encodingIsDeterministicRegardlessOfInputOrder() {
        val payloadA = samplePayload()
        val payloadB = MessagesBackupPayload(
            messages = payloadA.messages.reversed(),
            spamRules = payloadA.spamRules.reversed(),
            threadMeta = payloadA.threadMeta.reversed()
        )

        val encodedA = MessagesSyncCodec.encode(payloadA)
        val encodedB = MessagesSyncCodec.encode(payloadB)

        assertArrayEquals(encodedA, encodedB)
    }

    @Test
    fun rejectsBadMagicHeader() {
        val encoded = MessagesSyncCodec.encode(samplePayload())
        encoded[0] = 'X'.code.toByte()

        assertThrowsIllegalArgument("bad magic") {
            MessagesSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsUnsupportedVersionAndFlags() {
        val zeroVersion = MessagesSyncCodec.encode(samplePayload()).apply {
            this[6] = 0x00
        }
        val futureVersion = MessagesSyncCodec.encode(samplePayload()).apply {
            this[6] = 0x02
        }
        val badFlags = MessagesSyncCodec.encode(samplePayload()).apply {
            this[7] = 0x01
        }

        assertThrowsIllegalArgument("version 0") {
            MessagesSyncCodec.decode(zeroVersion)
        }
        assertThrowsIllegalArgument("version 2") {
            MessagesSyncCodec.decode(futureVersion)
        }
        assertThrowsIllegalArgument("non-zero flags") {
            MessagesSyncCodec.decode(badFlags)
        }
    }

    @Test
    fun rejectsTruncatedAndTrailingPayloads() {
        val encoded = MessagesSyncCodec.encode(samplePayload())

        assertThrowsIllegalArgument("empty payload") {
            MessagesSyncCodec.decode(ByteArray(0))
        }
        assertThrowsIllegalArgument("short header") {
            MessagesSyncCodec.decode(encoded.copyOf(MessagesSyncCodec.HEADER_BYTES - 1))
        }
        assertThrowsIllegalArgument("truncated mid-record") {
            MessagesSyncCodec.decode(encoded.copyOf(encoded.size / 2))
        }
        assertThrowsIllegalArgument("truncated last byte") {
            MessagesSyncCodec.decode(encoded.copyOf(encoded.size - 1))
        }
        assertThrowsIllegalArgument("trailing byte") {
            MessagesSyncCodec.decode(encoded + byteArrayOf(0x42))
        }
    }

    @Test
    fun rejectsOversizedPayloadAndOversizedMessageBody() {
        val oversized = ByteArray(MessagesSyncCodec.MAX_PAYLOAD_BYTES + 1)
        assertThrowsIllegalArgument("oversized payload") {
            MessagesSyncCodec.decode(oversized)
        }

        val oversizedBody = "я".repeat((MessagesSyncCodec.MAX_BODY_BYTES / 2) + 1)
        assertThrowsIllegalArgument("oversized Cyrillic body") {
            MessagesSyncCodec.encode(
                MessagesBackupPayload(
                    messages = listOf(validMessage().copy(body = oversizedBody))
                )
            )
        }
    }

    @Test
    fun rejectsInvalidBooleanFlagCorruptLengthAndInvalidUtf8() {
        val invalidBool = buildRawHeader(messageCount = 1) +
            stringBytes("msg-1") +
            stringBytes("+79990001122") +
            stringBytes("Привет") +
            longBytes(1_000L) +
            byteArrayOf(0x02, 0x01) +
            intBytes(0) +
            intBytes(0) +
            intBytes(0)
        assertThrowsIllegalArgument("invalid boolean flag") {
            MessagesSyncCodec.decode(invalidBool)
        }

        val negativeLength = buildRawHeader(messageCount = 1) + intBytes(-4)
        assertThrowsIllegalArgument("negative string length") {
            MessagesSyncCodec.decode(negativeLength)
        }

        val lengthOverflow = buildRawHeader(messageCount = 1) +
            intBytes(512) +
            byteArrayOf(0x41, 0x42)
        assertThrowsIllegalArgument("length overflow") {
            MessagesSyncCodec.decode(lengthOverflow)
        }

        val invalidUtf8 = buildRawHeader(messageCount = 1) +
            intBytes(2) +
            byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
            stringBytes("+79990001122") +
            stringBytes("Body") +
            longBytes(1_000L) +
            byteArrayOf(0x00, 0x01) +
            intBytes(0) +
            intBytes(0) +
            intBytes(0)
        assertThrowsIllegalArgument("invalid UTF-8") {
            MessagesSyncCodec.decode(invalidUtf8)
        }
    }

    @Test
    fun rejectsInvalidDomainFieldsOnEncodeAndDecode() {
        assertThrowsIllegalArgument("blank message uid") {
            MessagesSyncCodec.encode(MessagesBackupPayload(messages = listOf(validMessage().copy(uid = "  "))))
        }
        assertThrowsIllegalArgument("negative timestamp") {
            MessagesSyncCodec.encode(MessagesBackupPayload(messages = listOf(validMessage().copy(timestampMillis = -1L))))
        }
        assertThrowsIllegalArgument("simSlot below -1") {
            MessagesSyncCodec.encode(MessagesBackupPayload(messages = listOf(validMessage().copy(simSlot = -2))))
        }
        assertThrowsIllegalArgument("simSlot above max") {
            MessagesSyncCodec.encode(
                MessagesBackupPayload(messages = listOf(validMessage().copy(simSlot = MessagesSyncCodec.MAX_SIM_SLOT + 1)))
            )
        }
        assertThrowsIllegalArgument("blank spam rule pattern") {
            MessagesSyncCodec.encode(MessagesBackupPayload(spamRules = listOf(validSpamRule().copy(pattern = " "))))
        }
        assertThrowsIllegalArgument("blank spam rule matchType") {
            MessagesSyncCodec.encode(MessagesBackupPayload(spamRules = listOf(validSpamRule().copy(matchType = ""))))
        }
        assertThrowsIllegalArgument("blank spam rule action") {
            MessagesSyncCodec.encode(MessagesBackupPayload(spamRules = listOf(validSpamRule().copy(action = ""))))
        }
        assertThrowsIllegalArgument("negative rule createdAtMillis") {
            MessagesSyncCodec.encode(MessagesBackupPayload(spamRules = listOf(validSpamRule().copy(createdAtMillis = -5L))))
        }
        assertThrowsIllegalArgument("blank thread addressKey") {
            MessagesSyncCodec.encode(MessagesBackupPayload(threadMeta = listOf(validThreadMeta().copy(addressKey = ""))))
        }
        assertThrowsIllegalArgument("negative thread updatedAtMillis") {
            MessagesSyncCodec.encode(MessagesBackupPayload(threadMeta = listOf(validThreadMeta().copy(updatedAtMillis = -1L))))
        }

        val negativeCount = buildRawHeader(messageCount = -1)
        assertThrowsIllegalArgument("negative message count") {
            MessagesSyncCodec.decode(negativeCount)
        }
    }

    @Test
    fun syncEntityMappingRoundTripsAndSkipsDeletedEntities() {
        val payload = samplePayload()
        val clock = HybridLogicalClock("messages-test-device-1")
        val entities = MessagesSyncCodec.toSyncEntities(payload, clock)
        val withTombstones = entities + listOf(
            entities.first().copy(entityId = "message:deleted-msg-9", deleted = true, entityType = "message"),
            entities.first().copy(entityId = "spam_rule:deleted-rule-7", deleted = true, entityType = "spam_rule"),
            entities.first().copy(entityId = "thread_meta:+79995554433", deleted = true, entityType = "thread_meta")
        )

        val restored = MessagesSyncCodec.fromSyncEntities(withTombstones)
        val tombstones = MessagesSyncCodec.extractTombstones(withTombstones)

        assertEquals(payload.messages.sortedBy { it.uid }, restored.messages)
        assertEquals(payload.spamRules.sortedBy { it.uid }, restored.spamRules)
        assertEquals(payload.threadMeta.sortedBy { it.addressKey }, restored.threadMeta)
        assertEquals(setOf("deleted-msg-9"), tombstones.messageUids)
        assertEquals(setOf("deleted-rule-7"), tombstones.spamRuleUids)
        assertEquals(setOf("+79995554433"), tombstones.threadAddressKeys)
    }

    @Test
    fun phar02VaultRoundTripAndWrongPassphraseRejection() {
        val payload = samplePayload()
        val plain = MessagesSyncCodec.encode(payload)
        val passphrase = "correct-horse-battery-staple".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plain, passphrase)

        assertEquals("PHAR02", String(encrypted, 0, 6, StandardCharsets.US_ASCII))
        assertTrue(passphrase.all { it == '\u0000' })

        val decrypted = PharosVaultStream.decryptBytes(
            encrypted,
            "correct-horse-battery-staple".toCharArray()
        )
        val restored = MessagesSyncCodec.decode(decrypted)
        assertEquals(payload.messages.sortedBy { it.uid }, restored.messages)
        assertEquals(payload.spamRules.sortedBy { it.uid }, restored.spamRules)
        assertEquals(payload.threadMeta.sortedBy { it.addressKey }, restored.threadMeta)

        try {
            PharosVaultStream.decryptBytes(encrypted, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    @Test
    fun syncEngineReturnsConflictsOnConcurrentMessageEditsAndSavesHlc() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "messages-sync-passphrase"
        val deviceA = "messages-device-a"
        val deviceB = "messages-device-b"

        val localMsg = validMessage().copy(uid = "msg-concurrent-1", body = "Локальный текст")
        val remoteMsg = localMsg.copy(body = "Удалённый текст")

        val remoteClock = HybridLogicalClock(deviceB, nowMillis = { baseTime + 5_000L })
        val remoteEntities = MessagesSyncCodec.toSyncEntities(
            MessagesBackupPayload(messages = listOf(remoteMsg)),
            remoteClock
        )
        val storage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = MessagesSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = remoteEntities,
                passphrase = passphrase
            )
        )
        val hlcStore = FakeHlcStore()
        val localClock = HybridLogicalClock(deviceA, nowMillis = { baseTime + 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(
            MessagesBackupPayload(messages = listOf(localMsg)),
            localClock
        )
        val engine = SyncEngine(
            appId = MessagesSyncController.APP_ID,
            deviceId = deviceA,
            clock = localClock,
            hlcStore = hlcStore
        )

        val (result, mergedEntities) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Success)
        val success = result as SyncResult.Success
        val bodyConflict = success.conflicts.firstOrNull {
            it.entityId == "message:msg-concurrent-1" && it.fieldName == "body"
        }
        assertNotNull(bodyConflict)
        assertEquals("message", bodyConflict!!.entityType)
        assertEquals("Локальный текст", bodyConflict.localValue.value)
        assertEquals("Удалённый текст", bodyConflict.remoteValue.value)
        assertNotNull(success.snapshotHash)
        assertEquals(1, hlcStore.loadCalls)
        assertEquals(1, hlcStore.saveCalls)

        val mergedPayload = MessagesSyncCodec.fromSyncEntities(mergedEntities)
        assertEquals(1, mergedPayload.messages.size)
        assertEquals("Удалённый текст", mergedPayload.messages.single().body)
    }

    @Test
    fun syncEngineFailureReasonsPreserveLocalEntitiesAndSkipHlcSave() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "messages-sync-passphrase"
        val deviceA = "messages-device-a"
        val deviceB = "messages-device-b"
        val localClock = HybridLogicalClock(deviceA, nowMillis = { baseTime + 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(
            MessagesBackupPayload(messages = listOf(validMessage())),
            localClock
        )
        val remoteClock = HybridLogicalClock(deviceB, nowMillis = { baseTime + 2_000L })
        val remoteEntities = MessagesSyncCodec.toSyncEntities(
            MessagesBackupPayload(messages = listOf(validMessage())),
            remoteClock
        )

        val hlcStore = FakeHlcStore()
        val wrongPassStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = MessagesSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = remoteEntities,
                passphrase = "wrong-passphrase"
            )
        )
        val engine = SyncEngine(MessagesSyncController.APP_ID, deviceA, hlcStore = hlcStore)
        val (authResult, authReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = wrongPassStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(authResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (authResult as SyncResult.Failure).reason)
        assertSame(localEntities, authReturned)

        val corruptStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = MessagesSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = remoteEntities,
                passphrase = passphrase,
                sha256Override = "a".repeat(64)
            )
        )
        val (corruptResult, corruptReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = corruptStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(corruptResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (corruptResult as SyncResult.Failure).reason)
        assertSame(localEntities, corruptReturned)

        val mismatchStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = "clock",
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = emptyList(),
                passphrase = passphrase
            )
        )
        val (mismatchResult, mismatchReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = mismatchStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(mismatchResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.APP_MISMATCH, (mismatchResult as SyncResult.Failure).reason)
        assertSame(localEntities, mismatchReturned)

        val uploadFailStorage = FakeRemoteStorage(uploadResult = false)
        val (uploadResult, uploadReturned) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = uploadFailStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(uploadResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.UPLOAD_FAILED, (uploadResult as SyncResult.Failure).reason)
        assertSame(localEntities, uploadReturned)

        assertEquals(0, wrongPassStorage.uploadCount)
        assertEquals(0, corruptStorage.uploadCount)
        assertEquals(0, mismatchStorage.uploadCount)
        assertEquals(1, uploadFailStorage.uploadCount)
        assertEquals(0, hlcStore.saveCalls)
    }

    @Test
    fun hlcStoreSeedsBeforeSyncAndSharedPrefsHlcStoreImplementsContract() = runTest {
        assertTrue(HlcStore::class.java.isAssignableFrom(SharedPrefsHlcStore::class.java))

        val persisted = HlcTimestamp(physicalMillis = 9_000_000_000_000L, counter = 5, nodeId = "prev-msg")
        val hlcStore = FakeHlcStore(initial = mapOf(MessagesSyncController.APP_ID to persisted))
        val storage = FakeRemoteStorage()
        val clock = HybridLogicalClock("messages-device-a", nowMillis = { 1_000L })
        val localEntities = MessagesSyncCodec.toSyncEntities(
            MessagesBackupPayload(messages = listOf(validMessage())),
            clock
        )
        val engine = SyncEngine(
            appId = MessagesSyncController.APP_ID,
            deviceId = "messages-device-a",
            clock = clock,
            hlcStore = hlcStore
        )

        val (skippedResult, _) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { null }
        )
        assertTrue(skippedResult is SyncResult.Skipped)
        assertEquals(0, storage.uploadCount)
        assertEquals(0, hlcStore.saveCalls)

        val (okResult, _) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { "messages-sync-passphrase".toCharArray() }
        )
        assertTrue(okResult is SyncResult.Success)
        assertEquals(1, hlcStore.saveCalls)
        val saved = hlcStore.values[MessagesSyncController.APP_ID]
        assertNotNull(saved)
        assertTrue(saved!! > persisted)
        assertEquals(9_000_000_000_000L, saved.physicalMillis)
    }

    @Test
    fun tombstonesPropagateAcrossMessagesRulesAndThreadsWithoutResurrection() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "messages-sync-passphrase"
        val deviceA = "messages-device-a"
        val deviceB = "messages-device-b"

        val clockA = HybridLogicalClock(deviceA, nowMillis = { baseTime + 1_000L })
        val livePayload = MessagesBackupPayload(
            messages = listOf(
                validMessage().copy(uid = "msg-delete", body = "Remove"),
                validMessage().copy(uid = "msg-keep", body = "Keep")
            ),
            spamRules = listOf(validSpamRule().copy(uid = "rule-delete")),
            threadMeta = listOf(validThreadMeta().copy(addressKey = "+79991112233"))
        )
        val localLiveEntities = MessagesSyncCodec.toSyncEntities(livePayload, clockA)

        val deleteHlc = HlcTimestamp(baseTime + 120_000L, 0, deviceB).toString()
        val tombstones = listOf(
            SyncEntity("message:msg-delete", "message", emptyMap(), deleteHlc, deleted = true),
            SyncEntity("spam_rule:rule-delete", "spam_rule", emptyMap(), deleteHlc, deleted = true),
            SyncEntity("thread_meta:+79991112233", "thread_meta", emptyMap(), deleteHlc, deleted = true)
        )

        val mergeAB = SyncMergeEngine.mergeSnapshots(localLiveEntities, tombstones)
        val mergeBA = SyncMergeEngine.mergeSnapshots(tombstones, localLiveEntities)
        assertEquals(mergeAB.mergedEntities, mergeBA.mergedEntities)
        assertTrue(mergeAB.conflicts.isEmpty())

        val afterMerge = MessagesSyncCodec.fromSyncEntities(mergeAB.mergedEntities)
        assertEquals(listOf("msg-keep"), afterMerge.messages.map { it.uid })
        assertTrue(afterMerge.spamRules.isEmpty())
        assertTrue(afterMerge.threadMeta.isEmpty())

        val extracted = MessagesSyncCodec.extractTombstones(mergeAB.mergedEntities)
        assertEquals(setOf("msg-delete"), extracted.messageUids)
        assertEquals(setOf("rule-delete"), extracted.spamRuleUids)
        assertEquals(setOf("+79991112233"), extracted.threadAddressKeys)

        val storage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = MessagesSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = deleteHlc,
                entities = mergeAB.mergedEntities,
                passphrase = passphrase
            )
        )
        val staleEngine = SyncEngine(
            appId = MessagesSyncController.APP_ID,
            deviceId = deviceA,
            clock = HybridLogicalClock(deviceA, nowMillis = { baseTime + 2_000L })
        )
        val (roundTripResult, roundTripEntities) = staleEngine.synchronize(
            localEntities = localLiveEntities,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(roundTripResult is SyncResult.Success)
        val roundTripPayload = MessagesSyncCodec.fromSyncEntities(roundTripEntities)
        assertEquals(listOf("msg-keep"), roundTripPayload.messages.map { it.uid })
        assertTrue(roundTripPayload.spamRules.isEmpty())
        assertTrue(roundTripPayload.threadMeta.isEmpty())
    }

    @Test
    fun mapSyncFailureCoversEveryReasonWithCalmLocalizedCopyAndZeroJargon() {
        val jargon = Regex(
            "\\b(SAF|OAuth|E2EE|HLC|PBKDF2|PHAR02|PHMSG1|SQLite|Exception|Throwable|IOException)\\b",
            RegexOption.IGNORE_CASE
        )

        for (reason in SyncFailureReason.entries) {
            val raw = SyncResult.Failure(
                message = "IOException SAF OAuth E2EE HLC PBKDF2 PHAR02",
                reason = reason
            )
            val ru = MessagesSyncController.mapSyncFailure(raw, isRussian = true)
            val en = MessagesSyncController.mapSyncFailure(raw, isRussian = false)

            assertTrue("RU message blank for $reason", ru.message.isNotBlank())
            assertTrue("EN message blank for $reason", en.message.isNotBlank())
            assertFalse("RU message leaked jargon for $reason: ${ru.message}", jargon.containsMatchIn(ru.message))
            assertFalse("EN message leaked jargon for $reason: ${en.message}", jargon.containsMatchIn(en.message))
            assertEquals(reason, ru.reason)
            assertEquals(reason, en.reason)
        }

        val skippedJargon = MessagesSyncController.mapSyncSkipped(
            SyncResult.Skipped("OAuth token missing in SAF"),
            isRussian = false
        )
        assertFalse(jargon.containsMatchIn(skippedJargon.reason))
        assertEquals("Sync skipped", skippedJargon.reason)

        val skippedPassRu = MessagesSyncController.mapSyncSkipped(
            SyncResult.Skipped("Sync passphrase is unavailable"),
            isRussian = true
        )
        assertTrue(skippedPassRu.reason.contains("парольн", ignoreCase = true))
    }

    @Test
    fun messagesSyncControllerHasZeroHardcodedOAuthMissingLabelAndNoPlainRunCatching() {
        val controllerFile = listOf(
            File("src/main/java/team/pharos/messages/sync/MessagesSyncController.kt"),
            File("app-messages/src/main/java/team/pharos/messages/sync/MessagesSyncController.kt")
        ).firstOrNull(File::isFile)
            ?: error("MessagesSyncController.kt not found from working directory ${File(".").absolutePath}")

        val source = controllerFile.readText(StandardCharsets.UTF_8)
        assertFalse(
            "MessagesSyncController.kt must not contain hardcoded \"OAuth client ID not configured\"",
            source.contains("OAuth client ID not configured")
        )
        assertFalse(
            "MessagesSyncController.kt must use runCatchingCancellable instead of plain runCatching",
            Regex("\\brunCatching\\s*\\{").containsMatchIn(source)
        )
    }

    private class FakeRemoteStorage(
        var blob: ByteArray? = null,
        var uploadResult: Boolean = true
    ) : SyncRemoteStorage {
        var uploadCount: Int = 0

        override suspend fun downloadLatest(remoteKey: String): ByteArray? = blob?.copyOf()

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            uploadCount++
            if (!uploadResult) return false
            blob = encryptedBytes.copyOf()
            return true
        }
    }

    private class FakeHlcStore(initial: Map<String, HlcTimestamp> = emptyMap()) : HlcStore {
        val values = LinkedHashMap<String, HlcTimestamp>(initial)
        var loadCalls: Int = 0
        var saveCalls: Int = 0

        override fun load(appId: String): HlcTimestamp? {
            loadCalls++
            return values[appId]
        }

        override fun save(appId: String, timestamp: HlcTimestamp) {
            saveCalls++
            values[appId] = timestamp
        }
    }

    private fun buildEncryptedSnapshot(
        appId: String,
        deviceId: String,
        hlcTimestamp: String,
        entities: List<SyncEntity>,
        passphrase: String,
        sha256Override: String? = null
    ): ByteArray {
        val unsigned = SyncSnapshot(
            appId = appId,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION,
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
                iterations = 100_000
            )
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun samplePayload(): MessagesBackupPayload = MessagesBackupPayload(
        messages = listOf(
            MessageBackupRecord(
                uid = "msg-002",
                address = "+79991234567",
                body = "Встреча в 18:30 — «Кафе на углу» ☕\nНе опаздывай!",
                timestampMillis = 1_770_000_200_000L,
                isOutgoing = false,
                isRead = false,
                simSlot = 1
            ),
            MessageBackupRecord(
                uid = "msg-001",
                address = "MyBank",
                body = "Код подтверждения: 482910. Никому не сообщайте.",
                timestampMillis = 1_770_000_100_000L,
                isOutgoing = false,
                isRead = true,
                simSlot = -1
            ),
            MessageBackupRecord(
                uid = "msg-003",
                address = "+79991234567",
                body = "Буду вовремя\t«Ок»",
                timestampMillis = 1_770_000_300_000L,
                isOutgoing = true,
                isRead = true,
                simSlot = 0
            )
        ),
        spamRules = listOf(
            SpamRuleBackupRecord(
                uid = "rule-002",
                pattern = "выигрыш",
                matchType = "CONTAINS",
                action = "BLOCK",
                label = "Реклама и призы",
                createdAtMillis = 1_770_000_050_000L
            ),
            SpamRuleBackupRecord(
                uid = "rule-001",
                pattern = "+7800",
                matchType = "PREFIX",
                action = "SILENCE",
                label = "Колл-центры",
                createdAtMillis = 1_770_000_010_000L
            )
        ),
        threadMeta = listOf(
            ThreadMetaBackupRecord(
                addressKey = "+79991234567",
                isPinned = true,
                isArchived = false,
                isMuted = false,
                updatedAtMillis = 1_770_000_300_000L
            ),
            ThreadMetaBackupRecord(
                addressKey = "mybank",
                isPinned = false,
                isArchived = true,
                isMuted = true,
                updatedAtMillis = 1_770_000_150_000L
            )
        )
    )

    private fun validMessage(): MessageBackupRecord = MessageBackupRecord(
        uid = "msg-valid-1",
        address = "+79990001122",
        body = "Привет!",
        timestampMillis = 1_770_000_000_000L,
        isOutgoing = false,
        isRead = true,
        simSlot = 0
    )

    private fun validSpamRule(): SpamRuleBackupRecord = SpamRuleBackupRecord(
        uid = "rule-valid-1",
        pattern = "promo",
        matchType = "CONTAINS",
        action = "BLOCK",
        label = "Promo",
        createdAtMillis = 1_770_000_000_000L
    )

    private fun validThreadMeta(): ThreadMetaBackupRecord = ThreadMetaBackupRecord(
        addressKey = "+79990001122",
        isPinned = true,
        isArchived = false,
        isMuted = false,
        updatedAtMillis = 1_770_000_000_000L
    )

    private fun buildRawHeader(
        messageCount: Int = 0,
        magic: String = MessagesSyncCodec.MAGIC_TEXT,
        version: Byte = MessagesSyncCodec.VERSION.toByte(),
        flags: Byte = 0x00
    ): ByteArray = magic.toByteArray(StandardCharsets.US_ASCII) +
        byteArrayOf(version, flags) +
        intBytes(messageCount)

    private fun intBytes(value: Int): ByteArray =
        ByteBuffer.allocate(Int.SIZE_BYTES).putInt(value).array()

    private fun longBytes(value: Long): ByteArray =
        ByteBuffer.allocate(Long.SIZE_BYTES).putLong(value).array()

    private fun stringBytes(value: String): ByteArray {
        val utf8 = value.toByteArray(StandardCharsets.UTF_8)
        return intBytes(utf8.size) + utf8
    }

    private fun assertThrowsIllegalArgument(label: String, block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException for $label")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
