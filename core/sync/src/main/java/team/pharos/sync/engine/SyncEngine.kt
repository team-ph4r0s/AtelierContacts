package team.pharos.sync.engine

import kotlinx.coroutines.CancellationException
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

/**
 * Storage transport abstraction for encrypted sync snapshots.
 *
 * Implementations (Google Drive, Yandex Disk, WebDAV, Proton Drive SAF bridge) only ever
 * receive and return opaque `PHAR02` ciphertext bytes.
 */
interface SyncRemoteStorage {
    suspend fun downloadLatest(remoteKey: String): ByteArray?
    suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean
}

/**
 * Coordinates pull -> decrypt -> deserialize -> CRDT merge -> serialize -> encrypt -> push.
 *
 * Guarantees:
 * - Zero plaintext leaves the device; all snapshots are wrapped via [PharosVaultStream].
 * - Uploads are skipped when remote already matches the merged entity state.
 * - Passphrase copies are wiped by [PharosVaultStream] and the caller buffer is wiped in `finally`.
 * - No plaintext, passphrase, or raw exception detail is surfaced in logs or [SyncResult.Failure].
 */
class SyncEngine(
    private val appId: String,
    private val deviceId: String,
    private val clock: HybridLogicalClock = HybridLogicalClock(deviceId),
    private val merger: SyncMergeEngine = SyncMergeEngine
) {
    init {
        SyncScheduler.requireValidAppId(appId)
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
    }

    val remoteKey: String = "pharos-sync/$appId/snapshot.phvault"

    suspend fun synchronize(
        localEntities: List<SyncEntity>,
        remoteStorage: SyncRemoteStorage,
        passphraseProvider: () -> CharArray?,
        serializer: (SyncSnapshot) -> ByteArray = SyncSnapshot::toJsonBytes,
        deserializer: (ByteArray) -> SyncSnapshot = SyncSnapshot::fromJsonBytes
    ): Pair<SyncResult, List<SyncEntity>> {
        val passphrase = passphraseProvider()
        if (passphrase == null || passphrase.isEmpty()) {
            passphrase?.fill('\u0000')
            return SyncResult.Skipped("Sync passphrase is unavailable") to localEntities
        }

        var currentEntities = localEntities
        try {
            val remoteEncrypted = remoteStorage.downloadLatest(remoteKey)
            var bytesTransferred = remoteEncrypted?.size?.toLong() ?: 0L

            val pulledCount: Int
            val autoMergedCount: Int
            val conflictCount: Int
            val shouldUpload: Boolean
            val mergedEntities: List<SyncEntity>

            if (remoteEncrypted != null) {
                val remoteSnapshot = decryptAndDecode(
                    remoteEncrypted = remoteEncrypted,
                    passphrase = passphrase,
                    deserializer = deserializer
                ) ?: return SyncResult.Failure(
                    message = "Failed to decrypt or decode remote sync snapshot"
                ) to localEntities

                if (remoteSnapshot.appId != appId) {
                    return SyncResult.Failure(
                        message = "Remote sync snapshot does not match app identifier"
                    ) to localEntities
                }

                HlcTimestamp.parse(remoteSnapshot.hlcTimestamp)?.let { clock.receive(it) }

                val outcome = merger.mergeSnapshots(
                    local = localEntities,
                    remote = remoteSnapshot.entities
                )
                mergedEntities = outcome.mergedEntities
                currentEntities = mergedEntities
                pulledCount = remoteSnapshot.entities.size
                autoMergedCount = outcome.autoMergedCount
                conflictCount = outcome.conflicts.size
                shouldUpload = entitiesDiffer(mergedEntities, remoteSnapshot.entities)
            } else {
                val canonicalLocal = merger.mergeSnapshots(
                    local = localEntities,
                    remote = emptyList()
                )
                mergedEntities = canonicalLocal.mergedEntities
                currentEntities = mergedEntities
                pulledCount = 0
                autoMergedCount = 0
                conflictCount = 0
                shouldUpload = true
            }

            var pushedCount = 0
            if (shouldUpload) {
                val encryptedPayload = encodeAndEncrypt(
                    entities = mergedEntities,
                    passphrase = passphrase,
                    serializer = serializer
                )
                val uploaded = remoteStorage.upload(remoteKey, encryptedPayload)
                if (!uploaded) {
                    return SyncResult.Failure(
                        message = "Failed to upload encrypted sync snapshot"
                    ) to mergedEntities
                }
                bytesTransferred += encryptedPayload.size.toLong()
                pushedCount = mergedEntities.size
            }

            val result = SyncResult.Success(
                pushed = pushedCount,
                pulled = pulledCount,
                merged = autoMergedCount,
                conflicts = conflictCount,
                bytesTransferred = bytesTransferred
            )
            return result to mergedEntities
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DecryptionAuthException) {
            return SyncResult.Failure(
                message = "Failed to authenticate remote sync snapshot"
            ) to currentEntities
        } catch (_: Exception) {
            return SyncResult.Failure(
                message = "Sync operation failed"
            ) to currentEntities
        } finally {
            passphrase.fill('\u0000')
        }
    }

    private fun decryptAndDecode(
        remoteEncrypted: ByteArray,
        passphrase: CharArray,
        deserializer: (ByteArray) -> SyncSnapshot
    ): SyncSnapshot? {
        val passphraseCopy = passphrase.copyOf()
        val plaintext = try {
            PharosVaultStream.decryptBytes(remoteEncrypted, passphraseCopy)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DecryptionAuthException) {
            return null
        } finally {
            passphraseCopy.fill('\u0000')
        }

        return try {
            deserializer(plaintext)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } finally {
            plaintext.fill(0)
        }
    }

    private fun encodeAndEncrypt(
        entities: List<SyncEntity>,
        passphrase: CharArray,
        serializer: (SyncSnapshot) -> ByteArray
    ): ByteArray {
        val nextHlc = clock.tick().toString()
        val unsignedSnapshot = SyncSnapshot(
            appId = appId,
            schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION,
            deviceId = deviceId,
            hlcTimestamp = nextHlc,
            entities = entities,
            sha256 = ""
        )
        val unsignedBytes = serializer(unsignedSnapshot)
        val digestHex = try {
            SyncSnapshot.computeSha256Hex(unsignedBytes)
        } finally {
            unsignedBytes.fill(0)
        }

        val finalSnapshot = unsignedSnapshot.copy(sha256 = digestHex)
        val mergedPlainBytes = serializer(finalSnapshot)
        val passphraseCopy = passphrase.copyOf()
        return try {
            PharosVaultStream.encryptBytes(mergedPlainBytes, passphraseCopy)
        } finally {
            mergedPlainBytes.fill(0)
            passphraseCopy.fill('\u0000')
        }
    }

    private fun entitiesDiffer(
        first: List<SyncEntity>,
        second: List<SyncEntity>
    ): Boolean {
        val firstMap = toCanonicalEntityMap(first)
        val secondMap = toCanonicalEntityMap(second)
        return firstMap != secondMap
    }

    private fun toCanonicalEntityMap(entities: List<SyncEntity>): Map<String, SyncEntity> {
        val canonical = merger.mergeSnapshots(local = entities, remote = emptyList()).mergedEntities
        val map = LinkedHashMap<String, SyncEntity>(canonical.size)
        for (entity in canonical) {
            map[entity.entityId] = entity
        }
        return map
    }
}
