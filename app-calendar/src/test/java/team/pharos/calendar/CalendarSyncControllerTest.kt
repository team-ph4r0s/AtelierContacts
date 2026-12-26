package team.pharos.calendar

import java.io.ByteArrayOutputStream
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
import team.pharos.calendar.data.CalendarEventEntity
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.calendar.data.LocalCalendarEntity
import team.pharos.calendar.sync.CalendarSyncCodec
import team.pharos.calendar.sync.CalendarSyncController
import team.pharos.calendar.sync.CalendarSyncSnapshot
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.hlc.SharedPrefsHlcStore
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class CalendarSyncControllerTest {

    @Test
    fun roundTripFullSnapshotPreservesAllFieldsAndUnicode() {
        val snapshot = sampleSnapshot()

        val encoded = CalendarSyncCodec.encode(snapshot)
        val decoded = CalendarSyncCodec.decode(encoded)

        assertEquals(snapshot.calendars.sortedBy { it.id }, decoded.calendars)
        assertEquals(snapshot.events.sortedBy { it.uid }, decoded.events)
        assertEquals(snapshot.templates.sortedBy { it.id }, decoded.templates)
    }

    @Test
    fun roundTripEmptySnapshotSucceeds() {
        val empty = CalendarSyncSnapshot()

        val encoded = CalendarSyncCodec.encode(empty)
        val decoded = CalendarSyncCodec.decode(encoded)

        assertEquals(CalendarSyncCodec.HEADER_BYTES + 12, encoded.size)
        assertEquals(empty, decoded)
    }

    @Test
    fun encodingIsDeterministicRegardlessOfInputOrder() {
        val snapshotA = sampleSnapshot()
        val snapshotB = CalendarSyncSnapshot(
            calendars = snapshotA.calendars.reversed(),
            events = snapshotA.events.reversed(),
            templates = snapshotA.templates.reversed()
        )

        val encodedA = CalendarSyncCodec.encode(snapshotA)
        val encodedB = CalendarSyncCodec.encode(snapshotB)

        assertArrayEquals(encodedA, encodedB)
    }

    @Test
    fun rejectsBadMagicHeader() {
        val encoded = CalendarSyncCodec.encode(sampleSnapshot())
        encoded[0] = 'X'.code.toByte()

        assertThrowsIllegalArgument("bad magic") {
            CalendarSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val zeroVersion = CalendarSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x00
        }
        val futureVersion = CalendarSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x02
        }

        assertThrowsIllegalArgument("version 0") {
            CalendarSyncCodec.decode(zeroVersion)
        }
        assertThrowsIllegalArgument("version 2") {
            CalendarSyncCodec.decode(futureVersion)
        }
    }

    @Test
    fun rejectsUnsupportedFlags() {
        val encoded = CalendarSyncCodec.encode(sampleSnapshot()).apply {
            this[7] = 0x01
        }

        assertThrowsIllegalArgument("non-zero flags") {
            CalendarSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsTruncatedAndTrailingPayloads() {
        val encoded = CalendarSyncCodec.encode(sampleSnapshot())

        assertThrowsIllegalArgument("empty payload") {
            CalendarSyncCodec.decode(ByteArray(0))
        }
        assertThrowsIllegalArgument("short header") {
            CalendarSyncCodec.decode(encoded.copyOf(CalendarSyncCodec.HEADER_BYTES - 1))
        }
        assertThrowsIllegalArgument("truncated mid-record") {
            CalendarSyncCodec.decode(encoded.copyOf(encoded.size / 2))
        }
        assertThrowsIllegalArgument("truncated last byte") {
            CalendarSyncCodec.decode(encoded.copyOf(encoded.size - 1))
        }
        assertThrowsIllegalArgument("trailing byte") {
            CalendarSyncCodec.decode(encoded + byteArrayOf(0x42))
        }
    }

    @Test
    fun rejectsOversizedPayload() {
        val oversized = ByteArray(CalendarSyncCodec.MAX_PAYLOAD_BYTES + 1)

        assertThrowsIllegalArgument("oversized payload") {
            CalendarSyncCodec.decode(oversized)
        }
    }

    @Test
    fun rejectsInvalidBooleanFlagAndCorruptStringLength() {
        val invalidBool = buildRawHeader(calendarCount = 1) +
            longBytes(1L) +
            stringBytes("Work") +
            intBytes(0xFF0F766E.toInt()) +
            byteArrayOf(0x02, 0x00, 0x00) +
            intBytes(0) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid boolean flag") {
            CalendarSyncCodec.decode(invalidBool)
        }

        val negativeLength = buildRawHeader(calendarCount = 1) +
            longBytes(1L) +
            intBytes(-5)

        assertThrowsIllegalArgument("negative string length") {
            CalendarSyncCodec.decode(negativeLength)
        }

        val lengthOverflow = buildRawHeader(calendarCount = 1) +
            longBytes(1L) +
            intBytes(1024) +
            byteArrayOf(0x41, 0x42)

        assertThrowsIllegalArgument("string length exceeding remaining bytes") {
            CalendarSyncCodec.decode(lengthOverflow)
        }
    }

    @Test
    fun rejectsInvalidUtf8Sequence() {
        val invalidUtf8 = buildRawHeader(calendarCount = 1) +
            longBytes(1L) +
            intBytes(2) +
            byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
            intBytes(0xFF000000.toInt()) +
            byteArrayOf(0x01, 0x01, 0x01) +
            intBytes(0) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid UTF-8") {
            CalendarSyncCodec.decode(invalidUtf8)
        }
    }

    @Test
    fun rejectsNegativeAndInvalidFieldsOnEncodeAndDecode() {
        assertThrowsIllegalArgument("negative calendar id") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    calendars = listOf(LocalCalendarEntity(id = -1L, name = "Bad", colorArgb = 0))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive event calendarId") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(calendarId = 0L))
                )
            )
        }
        assertThrowsIllegalArgument("blank event uid") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(uid = "   "))
                )
            )
        }
        assertThrowsIllegalArgument("blank event timezone") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(timeZoneId = ""))
                )
            )
        }
        assertThrowsIllegalArgument("event end before start") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(startEpochMillis = 2000L, endEpochMillis = 1000L))
                )
            )
        }
        assertThrowsIllegalArgument("negative event reminderMinutes") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(reminderMinutes = -5))
                )
            )
        }
        assertThrowsIllegalArgument("negative event systemEventId") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(systemEventId = -2L))
                )
            )
        }
        assertThrowsIllegalArgument("negative event updatedAtMillis") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    events = listOf(validEvent().copy(updatedAtMillis = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive template durationMinutes") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    templates = listOf(validTemplate().copy(durationMinutes = 0))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive template calendarId") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    templates = listOf(validTemplate().copy(calendarId = -3L))
                )
            )
        }
        assertThrowsIllegalArgument("negative template reminderMinutes") {
            CalendarSyncCodec.encode(
                CalendarSyncSnapshot(
                    templates = listOf(validTemplate().copy(reminderMinutes = -1))
                )
            )
        }

        val negativeCount = buildRawHeader(calendarCount = -1)
        assertThrowsIllegalArgument("negative calendar count") {
            CalendarSyncCodec.decode(negativeCount)
        }

        val negativeCalendarId = buildRawHeader(calendarCount = 1) +
            longBytes(-9L) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01, 0x00, 0x01) +
            intBytes(0) +
            intBytes(0)
        assertThrowsIllegalArgument("negative decoded calendar id") {
            CalendarSyncCodec.decode(negativeCalendarId)
        }
    }

    @Test
    fun syncEntityMappingRoundTripsAndSkipsDeletedEntities() {
        val snapshot = sampleSnapshot()
        val clock = HybridLogicalClock("test-device-1")
        val entities = CalendarSyncCodec.toSyncEntities(snapshot, clock)
        val withTombstone = entities + entities.first().copy(
            entityId = "calendar:999",
            deleted = true
        )

        val restored = CalendarSyncCodec.fromSyncEntities(withTombstone)

        assertEquals(snapshot.calendars.sortedBy { it.id }, restored.calendars)
        assertEquals(snapshot.events.sortedBy { it.uid }, restored.events)
        assertEquals(snapshot.templates.sortedBy { it.id }, restored.templates)
        assertFalse(restored.calendars.any { it.id == 999L })
    }

    @Test
    fun phar02VaultRoundTripAndWrongPassphraseRejection() {
        val snapshot = sampleSnapshot()
        val plain = CalendarSyncCodec.encode(snapshot)
        val passphrase = "correct-horse-battery-staple".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plain, passphrase)

        assertEquals("PHAR02", String(encrypted, 0, 6, StandardCharsets.US_ASCII))
        assertTrue(passphrase.all { it == '\u0000' })

        val decrypted = PharosVaultStream.decryptBytes(
            encrypted,
            "correct-horse-battery-staple".toCharArray()
        )
        val restored = CalendarSyncCodec.decode(decrypted)
        assertEquals(snapshot.events.sortedBy { it.uid }, restored.events)

        try {
            PharosVaultStream.decryptBytes(encrypted, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    @Test
    fun syncEngineV2ReturnsConflictsAndSnapshotHashAndPersistsHlc() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "calendar-sync-passphrase"
        val storage = FakeRemoteStorage()
        val hlcStore = FakeHlcStore()
        val localClock = HybridLogicalClock("device-a", nowMillis = { baseTime })
        val engine = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = localClock,
            hlcStore = hlcStore
        )

        val localSnapshot = CalendarSyncSnapshot(
            events = listOf(validEvent().copy(uid = "uid-sync-v2", title = "Local title"))
        )
        val localEntities = CalendarSyncCodec.toSyncEntities(localSnapshot, localClock)

        val (firstResult, firstMerged) = engine.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(firstResult is SyncResult.Success)
        val firstSuccess = firstResult as SyncResult.Success
        val firstConflicts: List<SyncConflict> = firstSuccess.conflicts
        assertTrue(firstConflicts.isEmpty())
        assertEquals(1, firstSuccess.pushed)
        assertEquals(0, firstSuccess.pulled)
        assertNotNull(firstSuccess.snapshotHash)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(firstSuccess.snapshotHash!!))
        assertEquals(1, hlcStore.loadCalls)
        assertEquals(1, hlcStore.saveCalls)

        // Simulate concurrent remote edit to the same uid within the default 60s conflict window.
        val remoteClock = HybridLogicalClock("device-b", nowMillis = { baseTime + 10_000L })
        val remoteSnapshot = CalendarSyncSnapshot(
            events = listOf(validEvent().copy(uid = "uid-sync-v2", title = "Remote title"))
        )
        val remoteEntities = CalendarSyncCodec.toSyncEntities(remoteSnapshot, remoteClock)
        storage.blob = encryptSnapshot(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-b",
            hlcTimestamp = remoteClock.current().toString(),
            entities = remoteEntities,
            passphrase = passphrase
        )

        val (secondResult, secondMerged) = engine.synchronize(
            localEntities = firstMerged,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(secondResult is SyncResult.Success)
        val secondSuccess = secondResult as SyncResult.Success
        val secondConflicts: List<SyncConflict> = secondSuccess.conflicts
        assertTrue(
            "Expected conflict on concurrent title edit for event:uid-sync-v2",
            secondConflicts.any { it.entityId == "event:uid-sync-v2" && it.fieldName == "title" }
        )
        assertEquals(2, hlcStore.loadCalls)
        assertEquals(2, hlcStore.saveCalls)

        val restored = CalendarSyncCodec.fromSyncEntities(secondMerged)
        assertEquals(1, restored.events.size)
        assertEquals("Remote title", restored.events.single().title)
    }

    @Test
    fun syncEngineV2ReturnsTypedFailureReasonsAndPreservesLocalEntities() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "right-sync-passphrase"
        val clock = HybridLogicalClock("device-a", nowMillis = { baseTime })
        val local = CalendarSyncCodec.toSyncEntities(
            CalendarSyncSnapshot(events = listOf(validEvent())),
            clock
        )

        // AUTH_FAILED on wrong passphrase.
        val authStore = FakeHlcStore()
        val authStorage = FakeRemoteStorage(
            blob = encryptSnapshot(
                appId = CalendarSyncController.APP_ID,
                deviceId = "device-b",
                hlcTimestamp = HlcTimestamp(baseTime + 1_000L, 0, "device-b").toString(),
                entities = local,
                passphrase = passphrase
            )
        )
        val (authResult, authReturned) = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = clock,
            hlcStore = authStore
        ).synchronize(
            localEntities = local,
            remoteStorage = authStorage,
            passphraseProvider = { "wrong-passphrase".toCharArray() }
        )
        assertTrue(authResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (authResult as SyncResult.Failure).reason)
        assertSame(local, authReturned)
        assertEquals(0, authStore.saveCalls)

        // APP_MISMATCH when remote snapshot belongs to another app.
        val mismatchStorage = FakeRemoteStorage(
            blob = encryptSnapshot(
                appId = "contacts",
                deviceId = "device-b",
                hlcTimestamp = HlcTimestamp(baseTime + 2_000L, 0, "device-b").toString(),
                entities = emptyList(),
                passphrase = passphrase
            )
        )
        val (mismatchResult, mismatchReturned) = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = clock
        ).synchronize(
            localEntities = local,
            remoteStorage = mismatchStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(mismatchResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.APP_MISMATCH, (mismatchResult as SyncResult.Failure).reason)
        assertSame(local, mismatchReturned)

        // CORRUPT_SNAPSHOT when decrypted payload is invalid JSON.
        val corruptStorage = FakeRemoteStorage(
            blob = PharosVaultStream.encryptBytes(
                plaintext = "{not-valid-snapshot".toByteArray(StandardCharsets.UTF_8),
                password = passphrase.toCharArray(),
                iterations = 100_000
            )
        )
        val (corruptResult, corruptReturned) = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = clock
        ).synchronize(
            localEntities = local,
            remoteStorage = corruptStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(corruptResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (corruptResult as SyncResult.Failure).reason)
        assertSame(local, corruptReturned)

        // UPLOAD_FAILED when remote storage refuses upload.
        val failingUploadStorage = FakeRemoteStorage(blob = null, uploadResult = false)
        val (uploadResult, uploadReturned) = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = clock
        ).synchronize(
            localEntities = local,
            remoteStorage = failingUploadStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(uploadResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.UPLOAD_FAILED, (uploadResult as SyncResult.Failure).reason)
        assertSame(local, uploadReturned)
    }

    @Test
    fun hlcStoreContractSeedsAndAdvancesClockMonotonically() = runTest {
        assertTrue(
            "SharedPrefsHlcStore must implement HlcStore",
            HlcStore::class.java.isAssignableFrom(SharedPrefsHlcStore::class.java)
        )

        val persisted = HlcTimestamp(physicalMillis = 2_000_000_000_000L, counter = 5, nodeId = "device-old")
        val hlcStore = FakeHlcStore(mapOf(CalendarSyncController.APP_ID to persisted))
        val storage = FakeRemoteStorage()
        val clock = HybridLogicalClock("device-a", nowMillis = { 1_700_000_000_000L })

        val (result, _) = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = clock,
            hlcStore = hlcStore
        ).synchronize(
            localEntities = emptyList(),
            remoteStorage = storage,
            passphraseProvider = { "passphrase-12345".toCharArray() }
        )

        assertTrue(result is SyncResult.Success)
        val saved = hlcStore.values[CalendarSyncController.APP_ID]
        assertNotNull(saved)
        assertTrue("Saved HLC must strictly advance past seeded HLC", saved!! > persisted)
        assertEquals("device-a", saved.nodeId)
    }

    @Test
    fun distinctUidsWithSameLocalNumericIdBothSurviveMerge() {
        val baseTime = 1_770_000_000_000L
        val clockA = HybridLogicalClock("device-a", nowMillis = { baseTime })
        val clockB = HybridLogicalClock("device-b", nowMillis = { baseTime + 5_000L })

        val deviceAEntities = CalendarSyncCodec.toSyncEntities(
            CalendarSyncSnapshot(
                events = listOf(validEvent().copy(id = 1L, uid = "uid-device-a-meeting", title = "Device A meeting"))
            ),
            clockA
        )
        val deviceBEntities = CalendarSyncCodec.toSyncEntities(
            CalendarSyncSnapshot(
                events = listOf(validEvent().copy(id = 1L, uid = "uid-device-b-meeting", title = "Device B meeting"))
            ),
            clockB
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local = deviceAEntities, remote = deviceBEntities)
        val restored = CalendarSyncCodec.fromSyncEntities(outcome.mergedEntities)

        assertEquals(2, restored.events.size)
        assertEquals(
            setOf("uid-device-a-meeting", "uid-device-b-meeting"),
            restored.events.mapTo(HashSet()) { it.uid }
        )
        assertEquals(
            setOf("Device A meeting", "Device B meeting"),
            restored.events.mapTo(HashSet()) { it.title }
        )
    }

    @Test
    fun sameUidWithDifferentLocalIdsMergesInPlace() {
        val baseTime = 1_770_000_000_000L
        val clockA = HybridLogicalClock("device-a", nowMillis = { baseTime })
        val clockB = HybridLogicalClock("device-b", nowMillis = { baseTime + 120_000L })

        val olderLocal = CalendarSyncCodec.toSyncEntities(
            CalendarSyncSnapshot(
                events = listOf(
                    validEvent().copy(
                        id = 10L,
                        uid = "uid-shared-event",
                        title = "Old title",
                        updatedAtMillis = baseTime
                    )
                )
            ),
            clockA
        )
        val newerRemote = CalendarSyncCodec.toSyncEntities(
            CalendarSyncSnapshot(
                events = listOf(
                    validEvent().copy(
                        id = 99L,
                        uid = "uid-shared-event",
                        title = "Updated title",
                        updatedAtMillis = baseTime + 120_000L
                    )
                )
            ),
            clockB
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local = olderLocal, remote = newerRemote)
        assertEquals(1, outcome.mergedEntities.size)
        assertEquals("event:uid-shared-event", outcome.mergedEntities.single().entityId)

        val restored = CalendarSyncCodec.fromSyncEntities(outcome.mergedEntities)
        assertEquals(1, restored.events.size)
        assertEquals("uid-shared-event", restored.events.single().uid)
        assertEquals("Updated title", restored.events.single().title)
    }

    @Test
    fun tombstonedEventStaysDeletedAndDoesNotResurrectAcrossSyncMerge() = runTest {
        val baseTime = 1_770_000_000_000L
        val clockA = HybridLogicalClock("device-a", nowMillis = { baseTime })
        val liveEntity = CalendarSyncCodec.toSyncEntities(
            CalendarSyncSnapshot(
                events = listOf(validEvent().copy(id = 7L, uid = "uid-deleted-event", title = "Soon deleted"))
            ),
            clockA
        ).single()

        val deleteHlc = HlcTimestamp(baseTime + 120_000L, 0, "device-b").toString()
        val tombstone = SyncEntity(
            entityId = "event:uid-deleted-event",
            entityType = "event",
            fields = emptyMap(),
            updatedHlc = deleteHlc,
            deleted = true
        )

        val forward = SyncMergeEngine.mergeSnapshots(local = listOf(liveEntity), remote = listOf(tombstone))
        val reverse = SyncMergeEngine.mergeSnapshots(local = listOf(tombstone), remote = listOf(liveEntity))

        assertTrue(forward.mergedEntities.single().deleted)
        assertTrue(reverse.mergedEntities.single().deleted)
        assertTrue(CalendarSyncCodec.fromSyncEntities(forward.mergedEntities).events.isEmpty())
        assertTrue(CalendarSyncCodec.fromSyncEntities(reverse.mergedEntities).events.isEmpty())

        // Verify tombstone also survives a full SyncEngine round-trip without resurrecting.
        val passphrase = "tombstone-passphrase"
        val storage = FakeRemoteStorage(
            blob = encryptSnapshot(
                appId = CalendarSyncController.APP_ID,
                deviceId = "device-b",
                hlcTimestamp = deleteHlc,
                entities = listOf(tombstone),
                passphrase = passphrase
            )
        )
        val (result, merged) = SyncEngine(
            appId = CalendarSyncController.APP_ID,
            deviceId = "device-a",
            clock = clockA
        ).synchronize(
            localEntities = listOf(liveEntity),
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Success)
        assertTrue(merged.single().deleted)
        assertFalse(CalendarSyncCodec.fromSyncEntities(merged).events.any { it.uid == "uid-deleted-event" })
    }

    @Test
    fun calendarSyncControllerHasNoHardcodedOAuthMissingString() {
        val candidates = listOf(
            File("src/main/java/team/pharos/calendar/sync/CalendarSyncController.kt"),
            File("app-calendar/src/main/java/team/pharos/calendar/sync/CalendarSyncController.kt")
        )
        val source = candidates.firstOrNull(File::exists)?.readText()
            ?: error("CalendarSyncController.kt not found")

        assertFalse(
            "CalendarSyncController.kt must not contain hardcoded English OAuth missing string",
            source.contains("OAuth client ID not configured")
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

    private fun encryptSnapshot(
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
                iterations = 100_000
            )
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun sampleSnapshot(): CalendarSyncSnapshot {
        val calendars = listOf(
            LocalCalendarEntity(
                id = 2L,
                name = "Работа / Work \"Core\"",
                colorArgb = 0xFF1D4ED8.toInt(),
                isVisible = false,
                isDefault = false,
                isPrivate = true
            ),
            LocalCalendarEntity(
                id = 1L,
                name = "Личный\tкалендарь",
                colorArgb = 0xFF0F766E.toInt(),
                isVisible = true,
                isDefault = true,
                isPrivate = false
            )
        )
        val events = listOf(
            CalendarEventEntity(
                id = 20L,
                uid = "uid-recurring-cyrillic-02",
                calendarId = 2L,
                title = "Планерка команды \"Север\" — обзор\tрелизов",
                description = "Строка 1\nСтрока 2\r\nКавычки: \"один\" и 'два', путь C:\\docs\\plan",
                location = "Переговорная №3; корпус B, этаж 4",
                startEpochMillis = 1_770_000_000_000L,
                endEpochMillis = 1_770_000_000_000L + 3_600_000L,
                timeZoneId = "Europe/Moscow",
                isAllDay = false,
                rrule = "FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=12",
                exdates = "1770172800000,1770345600000",
                rdates = "1770604800000",
                reminderMinutes = 15,
                isTask = false,
                isCompleted = false,
                attendees = "anna@example.org\nivan@example.org",
                linkedNoteId = "note-42",
                systemEventId = 1001L,
                updatedAtMillis = 1_769_999_999_000L
            ),
            CalendarEventEntity(
                id = 10L,
                uid = "uid-allday-task-01",
                calendarId = 1L,
                title = "Отпуск / Дедлайн оплаты",
                description = "Подготовить документы;\tпроверить билеты — без задержек",
                location = "Москва",
                startEpochMillis = 1_770_086_400_000L,
                endEpochMillis = 1_770_172_800_000L,
                timeZoneId = "UTC",
                isAllDay = true,
                rrule = null,
                exdates = "",
                rdates = "",
                reminderMinutes = 0,
                isTask = true,
                isCompleted = true,
                attendees = "",
                linkedNoteId = null,
                systemEventId = null,
                updatedAtMillis = 1_770_000_123_000L
            ),
            CalendarEventEntity(
                id = 30L,
                uid = "uid-simple-event-03",
                calendarId = 1L,
                title = "Встреча с врачом — «Осмотр»",
                description = "",
                location = "",
                startEpochMillis = 1_770_200_000_000L,
                endEpochMillis = 1_770_200_000_000L + 1_800_000L,
                timeZoneId = "UTC",
                isAllDay = false,
                rrule = null,
                exdates = "",
                rdates = "",
                reminderMinutes = null,
                isTask = false,
                isCompleted = false,
                attendees = "",
                linkedNoteId = null,
                systemEventId = null,
                updatedAtMillis = 1_770_000_500_000L
            )
        )
        val templates = listOf(
            EventTemplateEntity(
                id = 2L,
                title = "Фокус-блок",
                durationMinutes = 90,
                calendarId = 2L,
                location = "Кабинет",
                description = "Без уведомлений\nСфокусированная работа",
                reminderMinutes = null,
                isAllDay = false
            ),
            EventTemplateEntity(
                id = 1L,
                title = "День напоминания",
                durationMinutes = 1440,
                calendarId = 1L,
                location = "",
                description = "Шаблон на весь день",
                reminderMinutes = 60,
                isAllDay = true
            )
        )
        return CalendarSyncSnapshot(
            calendars = calendars,
            events = events,
            templates = templates
        )
    }

    private fun validEvent(): CalendarEventEntity = CalendarEventEntity(
        id = 1L,
        uid = "uid-valid-1",
        calendarId = 1L,
        title = "Valid",
        startEpochMillis = 1_000L,
        endEpochMillis = 2_000L,
        timeZoneId = "UTC",
        updatedAtMillis = 1_000L
    )

    private fun validTemplate(): EventTemplateEntity = EventTemplateEntity(
        id = 1L,
        title = "Template",
        durationMinutes = 30,
        calendarId = 1L
    )

    private fun buildRawHeader(calendarCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(CalendarSyncCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII))
        out.write(CalendarSyncCodec.VERSION)
        out.write(0x00)
        out.write(intBytes(calendarCount))
        return out.toByteArray()
    }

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
