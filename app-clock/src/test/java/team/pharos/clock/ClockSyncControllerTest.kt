package team.pharos.clock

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
import team.pharos.clock.core.DismissMode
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
import team.pharos.sync.hlc.SharedPrefsHlcStore
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class ClockSyncControllerTest {

    @Test
    fun roundTripFullSnapshotPreservesCyrillicAndAllFields() {
        val snapshot = sampleSnapshot()

        val encoded = ClockSyncCodec.encode(snapshot)
        val decoded = ClockSyncCodec.decode(encoded)

        assertEquals(snapshot.alarms.sortedBy { it.uid }, decoded.alarms)
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, decoded.worldClocks)
        assertEquals(snapshot.timerPresets.sortedBy { it.id }, decoded.timerPresets)
        assertEquals(snapshot.totalItemCount, decoded.totalItemCount)
    }

    @Test
    fun roundTripEmptySnapshotSucceeds() {
        val empty = ClockSyncSnapshot()

        val encoded = ClockSyncCodec.encode(empty)
        val decoded = ClockSyncCodec.decode(encoded)

        assertEquals(ClockSyncCodec.HEADER_BYTES + 12, encoded.size)
        assertEquals(empty, decoded)
    }

    @Test
    fun encodingIsDeterministicRegardlessOfInputOrder() {
        val snapshotA = sampleSnapshot()
        val snapshotB = ClockSyncSnapshot(
            alarms = snapshotA.alarms.reversed(),
            worldClocks = snapshotA.worldClocks.reversed(),
            timerPresets = snapshotA.timerPresets.reversed()
        )

        val encodedA = ClockSyncCodec.encode(snapshotA)
        val encodedB = ClockSyncCodec.encode(snapshotB)

        assertArrayEquals(encodedA, encodedB)
    }

    @Test
    fun rejectsBadMagicHeader() {
        val encoded = ClockSyncCodec.encode(sampleSnapshot())
        encoded[0] = 'X'.code.toByte()

        assertThrowsIllegalArgument("bad magic") {
            ClockSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val zeroVersion = ClockSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x00
        }
        val futureVersion = ClockSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x02
        }

        assertThrowsIllegalArgument("version 0") {
            ClockSyncCodec.decode(zeroVersion)
        }
        assertThrowsIllegalArgument("version 2") {
            ClockSyncCodec.decode(futureVersion)
        }
    }

    @Test
    fun rejectsUnsupportedFlags() {
        val encoded = ClockSyncCodec.encode(sampleSnapshot()).apply {
            this[7] = 0x01
        }

        assertThrowsIllegalArgument("non-zero flags") {
            ClockSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsTruncatedAndTrailingPayloads() {
        val encoded = ClockSyncCodec.encode(sampleSnapshot())

        assertThrowsIllegalArgument("empty payload") {
            ClockSyncCodec.decode(ByteArray(0))
        }
        assertThrowsIllegalArgument("short header") {
            ClockSyncCodec.decode(encoded.copyOf(ClockSyncCodec.HEADER_BYTES - 1))
        }
        assertThrowsIllegalArgument("truncated mid-record") {
            ClockSyncCodec.decode(encoded.copyOf(encoded.size / 2))
        }
        assertThrowsIllegalArgument("truncated last byte") {
            ClockSyncCodec.decode(encoded.copyOf(encoded.size - 1))
        }
        assertThrowsIllegalArgument("trailing byte") {
            ClockSyncCodec.decode(encoded + byteArrayOf(0x42))
        }
    }

    @Test
    fun rejectsOversizedPayload() {
        val oversized = ByteArray(ClockSyncCodec.MAX_PAYLOAD_BYTES + 1)

        assertThrowsIllegalArgument("oversized payload") {
            ClockSyncCodec.decode(oversized)
        }
    }

    @Test
    fun rejectsInvalidBooleanFlagAndCorruptStringLength() {
        val invalidBool = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            stringBytes("uid-1") +
            intBytes(7) +
            intBytes(30) +
            stringBytes("Wake") +
            intBytes(0) +
            byteArrayOf(0x02, 0x01) +
            intBytes(30) +
            intBytes(10) +
            stringBytes(DismissMode.NONE.name) +
            byteArrayOf(0x00) +
            longBytes(1_000L) +
            intBytes(0) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid boolean flag") {
            ClockSyncCodec.decode(invalidBool)
        }

        val negativeLength = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            intBytes(-5)

        assertThrowsIllegalArgument("negative string length") {
            ClockSyncCodec.decode(negativeLength)
        }

        val lengthOverflow = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            intBytes(1024) +
            byteArrayOf(0x41, 0x42)

        assertThrowsIllegalArgument("string length exceeding remaining bytes") {
            ClockSyncCodec.decode(lengthOverflow)
        }
    }

    @Test
    fun rejectsInvalidUtf8Sequence() {
        val invalidUtf8 = buildRawHeader(alarmCount = 1) +
            longBytes(1L) +
            intBytes(2) +
            byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
            intBytes(7) +
            intBytes(0) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01, 0x01) +
            intBytes(0) +
            intBytes(5) +
            stringBytes(DismissMode.NONE.name) +
            byteArrayOf(0x00) +
            longBytes(0L) +
            intBytes(0) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid UTF-8") {
            ClockSyncCodec.decode(invalidUtf8)
        }
    }

    @Test
    fun rejectsInvalidDomainFieldsOnEncodeAndDecode() {
        assertThrowsIllegalArgument("negative alarm id") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(id = -1L))))
        }
        assertThrowsIllegalArgument("blank alarm uid") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(uid = "  "))))
        }
        assertThrowsIllegalArgument("alarm hour out of range") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(hour = 24))))
        }
        assertThrowsIllegalArgument("alarm minute out of range") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(minute = 60))))
        }
        assertThrowsIllegalArgument("invalid repeatDaysMask") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(repeatDaysMask = 128))))
        }
        assertThrowsIllegalArgument("negative gradualVolumeSeconds") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(gradualVolumeSeconds = -1))))
        }
        assertThrowsIllegalArgument("zero snoozeMinutes") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(snoozeMinutes = 0))))
        }
        assertThrowsIllegalArgument("invalid dismissMode") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(dismissMode = "INVALID"))))
        }
        assertThrowsIllegalArgument("negative skipNext") {
            ClockSyncCodec.encode(
                ClockSyncSnapshot(alarms = listOf(validAlarm().copy(skipNextTriggerEpochMillis = -5L)))
            )
        }
        assertThrowsIllegalArgument("negative updatedAtMillis") {
            ClockSyncCodec.encode(ClockSyncSnapshot(alarms = listOf(validAlarm().copy(updatedAtMillis = -1L))))
        }
        assertThrowsIllegalArgument("blank world clock zoneId") {
            ClockSyncCodec.encode(
                ClockSyncSnapshot(
                    worldClocks = listOf(WorldClockEntity(id = 1L, zoneId = "", displayNameEn = "X", displayNameRu = "X"))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive timer preset duration") {
            ClockSyncCodec.encode(
                ClockSyncSnapshot(timerPresets = listOf(TimerPresetEntity(id = 1L, label = "Bad", durationSeconds = 0L)))
            )
        }

        val negativeCount = buildRawHeader(alarmCount = -1)
        assertThrowsIllegalArgument("negative alarm count") {
            ClockSyncCodec.decode(negativeCount)
        }

        val negativeAlarmId = buildRawHeader(alarmCount = 1) +
            longBytes(-3L) +
            stringBytes("uid-bad") +
            intBytes(7) +
            intBytes(0) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01, 0x01) +
            intBytes(0) +
            intBytes(10) +
            stringBytes(DismissMode.NONE.name) +
            byteArrayOf(0x00) +
            longBytes(0L) +
            intBytes(0) +
            intBytes(0)
        assertThrowsIllegalArgument("negative decoded alarm id") {
            ClockSyncCodec.decode(negativeAlarmId)
        }
    }

    @Test
    fun syncEntityMappingRoundTripsAndSkipsDeletedEntities() {
        val snapshot = sampleSnapshot()
        val clock = HybridLogicalClock("clock-test-device-1")
        val entities = ClockSyncCodec.toSyncEntities(snapshot, clock)
        val withTombstone = entities + entities.first().copy(
            entityId = "alarm:deleted-uid-999",
            deleted = true
        )

        val restored = ClockSyncCodec.fromSyncEntities(withTombstone)

        assertEquals(snapshot.alarms.sortedBy { it.uid }, restored.alarms)
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, restored.worldClocks)
        assertEquals(snapshot.timerPresets.sortedBy { it.id }, restored.timerPresets)
        assertFalse(restored.alarms.any { it.uid == "deleted-uid-999" })
    }

    @Test
    fun phar02VaultRoundTripAndWrongPassphraseRejection() {
        val snapshot = sampleSnapshot()
        val plain = ClockSyncCodec.encode(snapshot)
        val passphrase = "correct-horse-battery-staple".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plain, passphrase)

        assertEquals("PHAR02", String(encrypted, 0, 6, StandardCharsets.US_ASCII))
        assertTrue(passphrase.all { it == '\u0000' })

        val decrypted = PharosVaultStream.decryptBytes(
            encrypted,
            "correct-horse-battery-staple".toCharArray()
        )
        val restored = ClockSyncCodec.decode(decrypted)
        assertEquals(snapshot.alarms.sortedBy { it.uid }, restored.alarms)
        assertEquals(snapshot.worldClocks.sortedBy { it.zoneId }, restored.worldClocks)
        assertEquals(snapshot.timerPresets.sortedBy { it.id }, restored.timerPresets)

        try {
            PharosVaultStream.decryptBytes(encrypted, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    @Test
    fun syncEngineReturnsConflictsOnConcurrentAlarmEditsAndSavesHlc() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "clock-sync-passphrase"
        val deviceA = "clock-device-a"
        val deviceB = "clock-device-b"

        val localAlarm = validAlarm().copy(
            uid = "alarm-concurrent-1",
            label = "Local label",
            updatedAtMillis = baseTime + 1_000L
        )
        val remoteAlarm = localAlarm.copy(
            label = "Remote label",
            updatedAtMillis = baseTime + 5_000L
        )
        val remoteClock = HybridLogicalClock(deviceB, nowMillis = { baseTime + 5_000L })
        val remoteEntities = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(remoteAlarm)), remoteClock)
        val storage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = ClockSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = remoteEntities,
                passphrase = passphrase
            )
        )
        val hlcStore = FakeHlcStore()
        val localClock = HybridLogicalClock(deviceA, nowMillis = { baseTime + 1_000L })
        val localEntities = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(localAlarm)), localClock)
        val engine = SyncEngine(
            appId = ClockSyncController.APP_ID,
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
        assertTrue(success.conflicts.isNotEmpty())
        val labelConflict = success.conflicts.firstOrNull {
            it.entityId == "alarm:alarm-concurrent-1" && it.fieldName == "label"
        }
        assertNotNull(labelConflict)
        assertEquals("alarm", labelConflict!!.entityType)
        assertEquals("Local label", labelConflict.localValue.value)
        assertEquals("Remote label", labelConflict.remoteValue.value)
        assertNotNull(success.snapshotHash)
        assertEquals(1, hlcStore.loadCalls)
        assertEquals(1, hlcStore.saveCalls)

        val mergedSnapshot = ClockSyncCodec.fromSyncEntities(mergedEntities)
        assertEquals(1, mergedSnapshot.alarms.size)
        assertEquals("Remote label", mergedSnapshot.alarms.single().label)
    }

    @Test
    fun syncEngineFailureReasonsPreserveLocalEntitiesAndSkipHlcSave() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "clock-sync-passphrase"
        val deviceA = "clock-device-a"
        val deviceB = "clock-device-b"
        val localClock = HybridLogicalClock(deviceA, nowMillis = { baseTime + 1_000L })
        val localEntities = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(validAlarm())), localClock)
        val remoteClock = HybridLogicalClock(deviceB, nowMillis = { baseTime + 2_000L })
        val remoteEntities = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(validAlarm())), remoteClock)

        val hlcStore = FakeHlcStore()
        val wrongPassStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = ClockSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = remoteEntities,
                passphrase = "other-passphrase"
            )
        )
        val authEngine = SyncEngine(ClockSyncController.APP_ID, deviceA, hlcStore = hlcStore)
        val (authResult, authReturned) = authEngine.synchronize(
            localEntities = localEntities,
            remoteStorage = wrongPassStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(authResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (authResult as SyncResult.Failure).reason)
        assertSame(localEntities, authReturned)

        val corruptStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = ClockSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = remoteEntities,
                passphrase = passphrase,
                sha256Override = "f".repeat(64)
            )
        )
        val (corruptResult, corruptReturned) = authEngine.synchronize(
            localEntities = localEntities,
            remoteStorage = corruptStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(corruptResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (corruptResult as SyncResult.Failure).reason)
        assertSame(localEntities, corruptReturned)

        val mismatchStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = "notes",
                deviceId = deviceB,
                hlcTimestamp = remoteClock.current().toString(),
                entities = emptyList(),
                passphrase = passphrase
            )
        )
        val (mismatchResult, mismatchReturned) = authEngine.synchronize(
            localEntities = localEntities,
            remoteStorage = mismatchStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(mismatchResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.APP_MISMATCH, (mismatchResult as SyncResult.Failure).reason)
        assertSame(localEntities, mismatchReturned)

        val uploadFailStorage = FakeRemoteStorage(uploadResult = false)
        val (uploadResult, uploadReturned) = authEngine.synchronize(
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
    fun hlcStoreSeedsBeforeClockSyncAndSharedPrefsHlcStoreImplementsContract() = runTest {
        assertTrue(HlcStore::class.java.isAssignableFrom(SharedPrefsHlcStore::class.java))

        val persisted = HlcTimestamp(physicalMillis = 9_000_000_000_000L, counter = 3, nodeId = "prev-clock")
        val hlcStore = FakeHlcStore(initial = mapOf(ClockSyncController.APP_ID to persisted))
        val storage = FakeRemoteStorage()
        val clock = HybridLogicalClock("clock-device-a", nowMillis = { 1_000L })
        val localEntities = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(validAlarm())), clock)
        val engine = SyncEngine(
            appId = ClockSyncController.APP_ID,
            deviceId = "clock-device-a",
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
            passphraseProvider = { "clock-sync-passphrase".toCharArray() }
        )
        assertTrue(okResult is SyncResult.Success)
        assertEquals(1, hlcStore.saveCalls)
        val saved = hlcStore.values[ClockSyncController.APP_ID]
        assertNotNull(saved)
        assertTrue(saved!! > persisted)
        assertEquals(9_000_000_000_000L, saved.physicalMillis)
    }

    @Test
    fun pkCollisionSafeMergePreservesDistinctUidsAndMergesMatchingUidInPlace() {
        val baseTime = 1_770_000_000_000L
        val clockA = HybridLogicalClock("clock-device-a", nowMillis = { baseTime + 1_000L })
        val clockB = HybridLogicalClock("clock-device-b", nowMillis = { baseTime + 100_000L })

        val alarmA = validAlarm().copy(
            id = 1L,
            uid = "alarm-alpha",
            hour = 6,
            minute = 30,
            label = "Alpha",
            updatedAtMillis = baseTime + 1_000L
        )
        val alarmB = validAlarm().copy(
            id = 1L,
            uid = "alarm-beta",
            hour = 8,
            minute = 0,
            label = "Beta",
            updatedAtMillis = baseTime + 100_000L
        )

        val entitiesA = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(alarmA)), clockA)
        val entitiesB = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(alarmB)), clockB)

        val forward = SyncMergeEngine.mergeSnapshots(entitiesA, entitiesB)
        val reverse = SyncMergeEngine.mergeSnapshots(entitiesB, entitiesA)
        assertEquals(forward.mergedEntities, reverse.mergedEntities)

        val distinctMerged = ClockSyncCodec.fromSyncEntities(forward.mergedEntities)
        assertEquals(2, distinctMerged.alarms.size)
        assertEquals(setOf("alarm-alpha", "alarm-beta"), distinctMerged.alarms.map { it.uid }.toSet())

        val sameUidLocal = validAlarm().copy(
            id = 1L,
            uid = "alarm-shared",
            hour = 6,
            minute = 0,
            label = "Old",
            updatedAtMillis = baseTime + 1_000L
        )
        val sameUidRemote = validAlarm().copy(
            id = 42L,
            uid = "alarm-shared",
            hour = 7,
            minute = 45,
            label = "Updated",
            updatedAtMillis = baseTime + 100_000L
        )
        val sharedA = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(sameUidLocal)), clockA)
        val sharedB = ClockSyncCodec.toSyncEntities(ClockSyncSnapshot(alarms = listOf(sameUidRemote)), clockB)
        val sharedMerged = ClockSyncCodec.fromSyncEntities(
            SyncMergeEngine.mergeSnapshots(sharedA, sharedB).mergedEntities
        )
        assertEquals(1, sharedMerged.alarms.size)
        assertEquals("alarm-shared", sharedMerged.alarms.single().uid)
        assertEquals("Updated", sharedMerged.alarms.single().label)
        assertEquals(7, sharedMerged.alarms.single().hour)
        assertEquals(45, sharedMerged.alarms.single().minute)
    }

    @Test
    fun tombstonesPropagateForAlarmsAndTimerPresetsWithoutResurrection() = runTest {
        val baseTime = 1_770_000_000_000L
        val passphrase = "clock-sync-passphrase"
        val deviceA = "clock-device-a"
        val deviceB = "clock-device-b"

        val clockA = HybridLogicalClock(deviceA, nowMillis = { baseTime + 1_000L })
        val liveAlarm = validAlarm().copy(uid = "alarm-to-delete", label = "Remove me")
        val livePreset = TimerPresetEntity(id = 7L, label = "Old tea", durationSeconds = 240L)
        val survivingAlarm = validAlarm().copy(id = 2L, uid = "alarm-keep", label = "Keep me")

        val localLiveEntities = ClockSyncCodec.toSyncEntities(
            ClockSyncSnapshot(alarms = listOf(liveAlarm, survivingAlarm), timerPresets = listOf(livePreset)),
            clockA
        )

        val deleteHlc = HlcTimestamp(baseTime + 120_000L, 0, deviceB).toString()
        val alarmTombstone = SyncEntity(
            entityId = "alarm:alarm-to-delete",
            entityType = "alarm",
            fields = emptyMap(),
            updatedHlc = deleteHlc,
            deleted = true
        )
        val presetTombstone = SyncEntity(
            entityId = "timer_preset:7",
            entityType = "timer_preset",
            fields = emptyMap(),
            updatedHlc = deleteHlc,
            deleted = true
        )

        val mergeAB = SyncMergeEngine.mergeSnapshots(localLiveEntities, listOf(alarmTombstone, presetTombstone))
        val mergeBA = SyncMergeEngine.mergeSnapshots(listOf(alarmTombstone, presetTombstone), localLiveEntities)
        assertEquals(mergeAB.mergedEntities, mergeBA.mergedEntities)
        assertTrue(mergeAB.conflicts.isEmpty())
        assertTrue(mergeAB.mergedEntities.first { it.entityId == "alarm:alarm-to-delete" }.deleted)
        assertTrue(mergeAB.mergedEntities.first { it.entityId == "timer_preset:7" }.deleted)

        val snapshotAfterMerge = ClockSyncCodec.fromSyncEntities(mergeAB.mergedEntities)
        assertEquals(listOf("alarm-keep"), snapshotAfterMerge.alarms.map { it.uid })
        assertTrue(snapshotAfterMerge.timerPresets.isEmpty())

        // Verify tombstone survives a full SyncEngine round-trip against a stale device
        val storage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = ClockSyncController.APP_ID,
                deviceId = deviceB,
                hlcTimestamp = deleteHlc,
                entities = mergeAB.mergedEntities,
                passphrase = passphrase
            )
        )
        val staleEngine = SyncEngine(
            appId = ClockSyncController.APP_ID,
            deviceId = deviceA,
            clock = HybridLogicalClock(deviceA, nowMillis = { baseTime + 2_000L })
        )
        val (roundTripResult, roundTripEntities) = staleEngine.synchronize(
            localEntities = localLiveEntities,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(roundTripResult is SyncResult.Success)
        val roundTripSnapshot = ClockSyncCodec.fromSyncEntities(roundTripEntities)
        assertEquals(listOf("alarm-keep"), roundTripSnapshot.alarms.map { it.uid })
        assertTrue(roundTripSnapshot.timerPresets.isEmpty())
    }

    @Test
    fun clockSyncControllerHasZeroHardcodedOAuthMissingLabel() {
        val controllerFile = listOf(
            File("src/main/java/team/pharos/clock/sync/ClockSyncController.kt"),
            File("app-clock/src/main/java/team/pharos/clock/sync/ClockSyncController.kt")
        ).firstOrNull(File::isFile)
            ?: error("ClockSyncController.kt not found from working directory ${File(".").absolutePath}")

        val source = controllerFile.readText(StandardCharsets.UTF_8)
        assertFalse(
            "ClockSyncController.kt must not contain hardcoded \"OAuth client ID not configured\"",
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

    private fun sampleSnapshot(): ClockSyncSnapshot {
        val alarms = listOf(
            AlarmEntity(
                id = 2L,
                uid = "alarm-weekend-02",
                hour = 9,
                minute = 15,
                label = "Выходной — «Кофе и чтение»",
                repeatDaysMask = WEEKENDS_MASK,
                isEnabled = false,
                vibrate = false,
                gradualVolumeSeconds = 60,
                snoozeMinutes = 15,
                dismissMode = DismissMode.SHAKE.name,
                skipNextTriggerEpochMillis = null,
                updatedAtMillis = 1_770_000_200_000L
            ),
            AlarmEntity(
                id = 1L,
                uid = "alarm-weekday-01",
                hour = 6,
                minute = 45,
                label = "Подъём\t\"Работа\"",
                repeatDaysMask = WEEKDAYS_MASK,
                isEnabled = true,
                vibrate = true,
                gradualVolumeSeconds = 30,
                snoozeMinutes = 10,
                dismissMode = DismissMode.MATH_MEDIUM.name,
                skipNextTriggerEpochMillis = 1_770_050_000_000L,
                updatedAtMillis = 1_770_000_100_000L
            )
        )
        val worldClocks = listOf(
            WorldClockEntity(
                id = 2L,
                zoneId = "Europe/Moscow",
                displayNameEn = "Moscow",
                displayNameRu = "Москва",
                sortOrder = 1
            ),
            WorldClockEntity(
                id = 1L,
                zoneId = "Asia/Tokyo",
                displayNameEn = "Tokyo",
                displayNameRu = "Токио",
                sortOrder = 0
            )
        )
        val timerPresets = listOf(
            TimerPresetEntity(
                id = 2L,
                label = "Чай (улун)",
                durationSeconds = 180L
            ),
            TimerPresetEntity(
                id = 1L,
                label = "Фокус-сессия",
                durationSeconds = 1_500L
            )
        )
        return ClockSyncSnapshot(
            alarms = alarms,
            worldClocks = worldClocks,
            timerPresets = timerPresets
        )
    }

    private fun validAlarm(): AlarmEntity = AlarmEntity(
        id = 1L,
        uid = "alarm-valid-1",
        hour = 7,
        minute = 30,
        label = "Valid",
        repeatDaysMask = 0,
        isEnabled = true,
        vibrate = true,
        gradualVolumeSeconds = 30,
        snoozeMinutes = 10,
        dismissMode = DismissMode.NONE.name,
        skipNextTriggerEpochMillis = null,
        updatedAtMillis = 1_000L
    )

    private fun buildRawHeader(alarmCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ClockSyncCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII))
        out.write(ClockSyncCodec.VERSION)
        out.write(0x00)
        out.write(intBytes(alarmCount))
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
