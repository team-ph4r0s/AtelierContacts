package team.pharos.sync

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.PharosVaultStream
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

class SyncEngineTest {

    private class FakeRemoteStorage(
        var blob: ByteArray? = null,
        var uploadResult: Boolean = true
    ) : SyncRemoteStorage {
        var lastDownloadKey: String? = null
        var lastUploadKey: String? = null
        var uploadCount: Int = 0

        override suspend fun downloadLatest(remoteKey: String): ByteArray? {
            lastDownloadKey = remoteKey
            return blob?.copyOf()
        }

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            lastUploadKey = remoteKey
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

    private fun hlc(millis: Long, counter: Int, nodeId: String): String =
        HlcTimestamp(millis, counter, nodeId).toString()

    private fun entity(
        id: String,
        fields: Map<String, SyncFieldValue>,
        updatedHlc: String,
        type: String = "contact"
    ): SyncEntity = SyncEntity(
        entityId = id,
        entityType = type,
        fields = fields,
        updatedHlc = updatedHlc
    )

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
                iterations = 100_000
            )
        } finally {
            plainBytes.fill(0)
        }
    }

    @Test
    fun remoteKeyMatchesExpectedFormatAndRoundTripsWithSnapshotHash() = runTest {
        val appId = "pharos-contacts"
        val deviceId = "device-a"
        val passphrase = "correct horse battery staple"
        val expectedKey = "pharos-sync/$appId/snapshot.phvault"
        val storage = FakeRemoteStorage()
        val store = FakeHlcStore()
        val engine = SyncEngine(
            appId = appId,
            deviceId = deviceId,
            clock = HybridLogicalClock(deviceId, nowMillis = { 1_700_000_000_000L }),
            hlcStore = store
        )

        assertEquals(expectedKey, engine.remoteKey)

        val local = listOf(
            entity(
                id = "contact-1",
                fields = mapOf("name" to SyncFieldValue("Elena", hlc(1_700_000_000_000L, 0, deviceId))),
                updatedHlc = hlc(1_700_000_000_000L, 0, deviceId)
            )
        )

        val providedPassphrase = passphrase.toCharArray()
        val (firstResult, firstMerged) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { providedPassphrase }
        )

        assertTrue(providedPassphrase.all { it == '\u0000' })
        assertTrue(firstResult is SyncResult.Success)
        val firstSuccess = firstResult as SyncResult.Success
        assertEquals(expectedKey, storage.lastDownloadKey)
        assertEquals(expectedKey, storage.lastUploadKey)
        assertEquals(1, firstSuccess.pushed)
        assertEquals(0, firstSuccess.pulled)
        assertTrue(firstSuccess.conflicts.isEmpty())
        assertNotNull(firstSuccess.snapshotHash)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(firstSuccess.snapshotHash!!))
        assertEquals(1, firstMerged.size)
        assertEquals(1, store.saveCalls)

        val uploadedSnapshot = SyncSnapshot.fromJsonBytes(
            PharosVaultStream.decryptBytes(storage.blob!!.copyOf(), passphrase.toCharArray())
        )
        assertEquals(firstSuccess.snapshotHash, uploadedSnapshot.sha256)

        val (secondResult, secondMerged) = engine.synchronize(
            localEntities = firstMerged,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(secondResult is SyncResult.Success)
        val secondSuccess = secondResult as SyncResult.Success
        assertEquals(0, secondSuccess.pushed)
        assertEquals(1, secondSuccess.pulled)
        assertEquals(1, storage.uploadCount)
        assertEquals(firstSuccess.snapshotHash, secondSuccess.snapshotHash)
        assertEquals(firstMerged, secondMerged)
    }

    @Test
    fun wrongPassphraseReturnsAuthFailedAndPreservesLocalEntities() = runTest {
        val appId = "pharos-contacts"
        val remoteBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_000_010_000L, 0, "device-b"),
            entities = listOf(
                entity(
                    id = "contact-remote",
                    fields = mapOf("name" to SyncFieldValue("Remote", hlc(1_700_000_010_000L, 0, "device-b"))),
                    updatedHlc = hlc(1_700_000_010_000L, 0, "device-b")
                )
            ),
            passphrase = "right-passphrase"
        )
        val storage = FakeRemoteStorage(blob = remoteBlob)
        val store = FakeHlcStore()
        val engine = SyncEngine(appId = appId, deviceId = "device-a", hlcStore = store)
        val local = listOf(
            entity(
                id = "contact-local",
                fields = mapOf("name" to SyncFieldValue("Local", hlc(1_700_000_001_000L, 0, "device-a"))),
                updatedHlc = hlc(1_700_000_001_000L, 0, "device-a")
            )
        )

        val (result, returned) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { "wrong-passphrase".toCharArray() }
        )

        assertTrue(result is SyncResult.Failure)
        assertEquals(SyncFailureReason.AUTH_FAILED, (result as SyncResult.Failure).reason)
        assertSame(local, returned)
        assertEquals(0, store.saveCalls)
        assertEquals(0, storage.uploadCount)
    }

    @Test
    fun uploadFailureReturnsOriginalLocalEntitiesNotMerged() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "sync-passphrase"
        val baseTime = 1_700_000_000_000L
        val remoteBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(baseTime + 2_000L, 0, "device-b"),
            entities = listOf(
                entity(
                    id = "contact-1",
                    fields = mapOf("note" to SyncFieldValue("Remote note", hlc(baseTime + 2_000L, 0, "device-b"))),
                    updatedHlc = hlc(baseTime + 2_000L, 0, "device-b")
                )
            ),
            passphrase = passphrase
        )
        val storage = FakeRemoteStorage(blob = remoteBlob, uploadResult = false)
        val store = FakeHlcStore()
        val engine = SyncEngine(appId = appId, deviceId = "device-a", hlcStore = store)
        val local = listOf(
            entity(
                id = "contact-1",
                fields = mapOf("phone" to SyncFieldValue("+79990001122", hlc(baseTime + 1_000L, 0, "device-a"))),
                updatedHlc = hlc(baseTime + 1_000L, 0, "device-a")
            )
        )

        val (result, returned) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Failure)
        assertEquals(SyncFailureReason.UPLOAD_FAILED, (result as SyncResult.Failure).reason)
        assertSame(local, returned)
        assertEquals(1, storage.uploadCount)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun tamperedSha256ReturnsCorruptSnapshot() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "sync-passphrase"
        val remoteBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_000_005_000L, 0, "device-b"),
            entities = listOf(
                entity(
                    id = "contact-1",
                    fields = mapOf("name" to SyncFieldValue("Tampered", hlc(1_700_000_005_000L, 0, "device-b"))),
                    updatedHlc = hlc(1_700_000_005_000L, 0, "device-b")
                )
            ),
            passphrase = passphrase,
            sha256Override = "0".repeat(64)
        )
        val storage = FakeRemoteStorage(blob = remoteBlob)
        val store = FakeHlcStore()
        val engine = SyncEngine(appId = appId, deviceId = "device-a", hlcStore = store)
        val local = emptyList<SyncEntity>()

        val (result, returned) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (result as SyncResult.Failure).reason)
        assertSame(local, returned)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun unsupportedSchemaVersionReturnsCorruptSnapshot() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "sync-passphrase"
        val remoteBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_000_005_000L, 0, "device-b"),
            entities = emptyList(),
            passphrase = passphrase,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION + 1
        )
        val storage = FakeRemoteStorage(blob = remoteBlob)
        val store = FakeHlcStore()
        val engine = SyncEngine(appId = appId, deviceId = "device-a", hlcStore = store)
        val local = emptyList<SyncEntity>()

        val (result, returned) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (result as SyncResult.Failure).reason)
        assertSame(local, returned)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun appIdMismatchReturnsAppMismatchFailure() = runTest {
        val passphrase = "sync-passphrase"
        val remoteBlob = buildEncryptedSnapshot(
            appId = "atelier-notes",
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_000_005_000L, 0, "device-b"),
            entities = emptyList(),
            passphrase = passphrase
        )
        val storage = FakeRemoteStorage(blob = remoteBlob)
        val store = FakeHlcStore()
        val engine = SyncEngine(appId = "atelier-contacts", deviceId = "device-a", hlcStore = store)
        val local = emptyList<SyncEntity>()

        val (result, returned) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Failure)
        assertEquals(SyncFailureReason.APP_MISMATCH, (result as SyncResult.Failure).reason)
        assertSame(local, returned)
        assertEquals(0, store.saveCalls)
    }

    @Test
    fun concurrentFieldEditsSurfaceConflictsOnSuccess() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "sync-passphrase"
        val baseTime = 1_700_000_000_000L
        val remoteBlob = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(baseTime + 6_000L, 0, "device-b"),
            entities = listOf(
                entity(
                    id = "contact-42",
                    fields = mapOf("email" to SyncFieldValue("remote@example.org", hlc(baseTime + 6_000L, 0, "device-b"))),
                    updatedHlc = hlc(baseTime + 6_000L, 0, "device-b")
                )
            ),
            passphrase = passphrase
        )
        val storage = FakeRemoteStorage(blob = remoteBlob)
        val store = FakeHlcStore()
        val engine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { baseTime + 7_000L }),
            hlcStore = store
        )
        val local = listOf(
            entity(
                id = "contact-42",
                fields = mapOf("email" to SyncFieldValue("local@example.org", hlc(baseTime + 5_000L, 0, "device-a"))),
                updatedHlc = hlc(baseTime + 5_000L, 0, "device-a")
            )
        )

        val (result, _) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Success)
        val success = result as SyncResult.Success
        assertEquals(1, success.conflicts.size)
        val conflict = success.conflicts.single()
        assertEquals("contact-42", conflict.entityId)
        assertEquals("email", conflict.fieldName)
        assertEquals("local@example.org", conflict.localValue.value)
        assertEquals("remote@example.org", conflict.remoteValue.value)
        assertNotNull(success.snapshotHash)
        assertEquals(1, store.saveCalls)
    }

    @Test
    fun hybridLogicalClockSeedIsMonotonic() {
        val clock = HybridLogicalClock(nodeId = "device-a", nowMillis = { 1_000L })

        clock.seed(HlcTimestamp(physicalMillis = 5_000L, counter = 4, nodeId = "other"))
        assertEquals(HlcTimestamp(5_000L, 4, "device-a"), clock.current())

        clock.seed(HlcTimestamp(physicalMillis = 3_000L, counter = 99, nodeId = "other"))
        assertEquals(HlcTimestamp(5_000L, 4, "device-a"), clock.current())

        clock.seed(HlcTimestamp(physicalMillis = 5_000L, counter = 2, nodeId = "other"))
        assertEquals(HlcTimestamp(5_000L, 4, "device-a"), clock.current())

        clock.seed(HlcTimestamp(physicalMillis = 5_000L, counter = 4, nodeId = "zzz-node"))
        assertEquals(HlcTimestamp(5_000L, 4, "device-a"), clock.current())

        clock.seed(HlcTimestamp(physicalMillis = 5_000L, counter = 9, nodeId = "other"))
        assertEquals(HlcTimestamp(5_000L, 9, "device-a"), clock.current())

        val ticked = clock.tick()
        assertEquals(HlcTimestamp(5_000L, 10, "device-a"), ticked)
    }

    @Test
    fun hlcStoreSeedsBeforeSyncAndSavesOnlyOnSuccess() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "sync-passphrase"
        val persisted = HlcTimestamp(physicalMillis = 9_000_000_000_000L, counter = 7, nodeId = "prev-device")
        val store = FakeHlcStore(initial = mapOf(appId to persisted))
        val local = listOf(
            entity(
                id = "contact-1",
                fields = mapOf("name" to SyncFieldValue("Alice", hlc(1_000L, 0, "device-a"))),
                updatedHlc = hlc(1_000L, 0, "device-a")
            )
        )

        val failingStorage = FakeRemoteStorage(uploadResult = false)
        val skippedEngine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { 1_000L }),
            hlcStore = store
        )
        val (skippedResult, _) = skippedEngine.synchronize(
            localEntities = local,
            remoteStorage = failingStorage,
            passphraseProvider = { null }
        )
        assertTrue(skippedResult is SyncResult.Skipped)
        assertEquals(0, store.saveCalls)

        val failingEngine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { 1_000L }),
            hlcStore = store
        )
        val (failResult, _) = failingEngine.synchronize(
            localEntities = local,
            remoteStorage = failingStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(failResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.UPLOAD_FAILED, (failResult as SyncResult.Failure).reason)
        assertEquals(0, store.saveCalls)
        assertEquals(persisted, store.values[appId])

        val okStorage = FakeRemoteStorage(uploadResult = true)
        val okEngine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { 1_000L }),
            hlcStore = store
        )
        val (okResult, _) = okEngine.synchronize(
            localEntities = local,
            remoteStorage = okStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(okResult is SyncResult.Success)
        assertEquals(1, store.saveCalls)
        val saved = store.values[appId]
        assertEquals(HlcTimestamp(9_000_000_000_000L, 8, "device-a"), saved)

        val uploadedSnapshot = SyncSnapshot.fromJsonBytes(
            PharosVaultStream.decryptBytes(okStorage.blob!!.copyOf(), passphrase.toCharArray())
        )
        assertEquals(saved.toString(), uploadedSnapshot.hlcTimestamp)
    }
}
