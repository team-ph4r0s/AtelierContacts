package team.pharos.sync.engine

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncErrorCode
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot
import team.pharos.sync.network.HostNotAllowedException
import team.pharos.sync.network.SyncConsentRequiredException
import team.pharos.sync.providers.GoogleDriveApiException
import team.pharos.sync.providers.GoogleDriveNotConfiguredException
import team.pharos.sync.providers.GoogleDriveUnauthorizedException
import team.pharos.sync.providers.YandexDiskAuthException

/**
 * Encrypted remote snapshot payload paired with an optional opaque version token
 * (such as an HTTP `ETag`) used for optimistic concurrency checks on upload.
 */
data class RemoteDownload(
    val bytes: ByteArray,
    val versionTag: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteDownload) return false
        return versionTag == other.versionTag && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + (versionTag?.hashCode() ?: 0)
        return result
    }
}

/**
 * Thrown when a conditional remote upload detects that another device updated the
 * snapshot between download and upload (e.g. HTTP 412 Precondition Failed).
 */
class RemoteConflictException(
    message: String = SyncErrorFormatter.format(SyncErrorCode.CONFLICT)
) : IOException(message)

/**
 * Storage transport abstraction for encrypted sync snapshots.
 *
 * Implementations (Google Drive, Yandex Disk, WebDAV, Proton Drive SAF bridge) only ever
 * receive and return opaque `PHAR02` ciphertext bytes.
 */
interface SyncRemoteStorage {
    suspend fun downloadLatest(remoteKey: String): ByteArray?
    suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean

    suspend fun downloadLatestVersioned(remoteKey: String): RemoteDownload? {
        return downloadLatest(remoteKey)?.let { RemoteDownload(bytes = it, versionTag = null) }
    }

    suspend fun uploadIfMatch(
        remoteKey: String,
        encryptedBytes: ByteArray,
        expectedVersionTag: String?
    ): Boolean {
        return upload(remoteKey, encryptedBytes)
    }
}

/**
 * Coordinates pull -> decrypt -> deserialize -> CRDT merge -> serialize -> encrypt -> push.
 *
 * Guarantees:
 * - Zero plaintext leaves the device; all snapshots are wrapped via [PharosVaultStream].
 * - Uploads are skipped when remote already matches the merged entity state.
 * - Passphrase copies are wiped by [PharosVaultStream] and the caller buffer is wiped in `finally`.
 * - No plaintext, passphrase, or raw exception detail is surfaced in logs or [SyncResult.Failure].
 * - On any [SyncResult.Failure], the original `localEntities` list is returned unmodified.
 */
class SyncEngine(
    private val appId: String,
    private val deviceId: String,
    private val clock: HybridLogicalClock = HybridLogicalClock(deviceId),
    private val merger: SyncMergeEngine = SyncMergeEngine,
    private val hlcStore: HlcStore? = null
) {
    init {
        SyncScheduler.requireValidAppId(appId)
        require(deviceId.isNotBlank()) { "deviceId must not be blank" }
    }

    val remoteKey: String = "pharos-sync/$appId/snapshot.phvault"

    private class CorruptSnapshotException : Exception()

    private data class DecodedSnapshot(
        val snapshot: SyncSnapshot,
        val verifiedSha256: String?
    )

    private data class EncryptedSnapshot(
        val bytes: ByteArray,
        val sha256: String
    )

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
            return SyncResult.Skipped(
                SyncErrorFormatter.format(SyncErrorCode.PASSPHRASE_MISSING)
            ) to localEntities
        }

        try {
            var attempt = 0
            while (true) {
                val stagedClock = clock.fork()
                hlcStore?.load(appId)?.let { stagedClock.seed(it) }

                val remoteDownload = remoteStorage.downloadLatestVersioned(remoteKey)
                val remoteEncrypted = remoteDownload?.bytes
                var bytesTransferred = remoteEncrypted?.size?.toLong() ?: 0L

                val pulledCount: Int
                val autoMergedCount: Int
                val conflicts: List<SyncConflict>
                val shouldUpload: Boolean
                val mergedEntities: List<SyncEntity>
                var computedSha256: String? = null

                if (remoteEncrypted != null) {
                    val decoded = decryptAndDecode(
                        remoteEncrypted = remoteEncrypted,
                        passphrase = passphrase,
                        serializer = serializer,
                        deserializer = deserializer
                    )
                    val remoteSnapshot = decoded.snapshot

                    if (remoteSnapshot.appId != appId) {
                        return SyncResult.Failure(
                            message = SyncErrorFormatter.format(SyncErrorCode.APP_MISMATCH),
                            reason = SyncFailureReason.APP_MISMATCH,
                            retryable = false
                        ) to localEntities
                    }

                    HlcTimestamp.parse(remoteSnapshot.hlcTimestamp)?.let { remoteHlc ->
                        try {
                            stagedClock.receive(remoteHlc)
                        } catch (_: IllegalArgumentException) {
                            throw CorruptSnapshotException()
                        }
                    }

                    val outcome = merger.mergeSnapshots(
                        local = localEntities,
                        remote = remoteSnapshot.entities
                    )
                    mergedEntities = outcome.mergedEntities
                    pulledCount = remoteSnapshot.entities.size
                    autoMergedCount = outcome.autoMergedCount
                    conflicts = outcome.conflicts
                    computedSha256 = decoded.verifiedSha256
                    shouldUpload = entitiesDiffer(mergedEntities, remoteSnapshot.entities)
                } else {
                    val canonicalLocal = merger.mergeSnapshots(
                        local = localEntities,
                        remote = emptyList()
                    )
                    mergedEntities = canonicalLocal.mergedEntities
                    pulledCount = 0
                    autoMergedCount = 0
                    conflicts = emptyList()
                    shouldUpload = true
                }

                var pushedCount = 0
                if (shouldUpload) {
                    val encryptedSnapshot = encodeAndEncrypt(
                        entities = mergedEntities,
                        passphrase = passphrase,
                        serializer = serializer,
                        targetClock = stagedClock
                    )
                    val uploaded = try {
                        remoteStorage.uploadIfMatch(
                            remoteKey = remoteKey,
                            encryptedBytes = encryptedSnapshot.bytes,
                            expectedVersionTag = remoteDownload?.versionTag
                        )
                    } catch (_: RemoteConflictException) {
                        if (attempt < MAX_CONFLICT_RETRIES - 1) {
                            attempt++
                            continue
                        }
                        return SyncResult.Failure(
                            message = SyncErrorFormatter.format(SyncErrorCode.CONFLICT),
                            reason = SyncFailureReason.UPLOAD_FAILED
                        ) to localEntities
                    }
                    if (!uploaded) {
                        return SyncResult.Failure(
                            message = SyncErrorFormatter.format(SyncErrorCode.UPLOAD_FAILED),
                            reason = SyncFailureReason.UPLOAD_FAILED
                        ) to localEntities
                    }
                    bytesTransferred += encryptedSnapshot.bytes.size.toLong()
                    pushedCount = mergedEntities.size
                    computedSha256 = encryptedSnapshot.sha256
                }

                val committedHlc = stagedClock.current()
                clock.seed(committedHlc)
                hlcStore?.save(appId, committedHlc)

                val result = SyncResult.Success(
                    pushed = pushedCount,
                    pulled = pulledCount,
                    merged = autoMergedCount,
                    bytesTransferred = bytesTransferred,
                    conflicts = conflicts,
                    snapshotHash = computedSha256
                )
                return result to mergedEntities
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DecryptionAuthException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.WRONG_PASSPHRASE),
                reason = SyncFailureReason.AUTH_FAILED,
                retryable = false
            ) to localEntities
        } catch (_: CorruptSnapshotException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.CORRUPT_SNAPSHOT),
                reason = SyncFailureReason.CORRUPT_SNAPSHOT,
                retryable = false
            ) to localEntities
        } catch (_: GoogleDriveNotConfiguredException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.CLOUD_NOT_CONFIGURED),
                reason = SyncFailureReason.UNKNOWN,
                retryable = false
            ) to localEntities
        } catch (_: GoogleDriveUnauthorizedException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.TOKEN_EXPIRED),
                requiresReauth = true,
                reason = SyncFailureReason.REAUTH_REQUIRED,
                retryable = false
            ) to localEntities
        } catch (_: YandexDiskAuthException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.TOKEN_EXPIRED),
                requiresReauth = true,
                reason = SyncFailureReason.REAUTH_REQUIRED,
                retryable = false
            ) to localEntities
        } catch (_: SyncConsentRequiredException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.SYNC_DISABLED),
                reason = SyncFailureReason.UNKNOWN,
                retryable = false
            ) to localEntities
        } catch (_: HostNotAllowedException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.HOST_BLOCKED),
                reason = SyncFailureReason.UNKNOWN,
                retryable = false
            ) to localEntities
        } catch (_: SecurityException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.PERMISSION_REVOKED),
                reason = SyncFailureReason.STORAGE_ERROR,
                retryable = false
            ) to localEntities
        } catch (apiError: GoogleDriveApiException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(
                    SyncErrorFormatter.fromHttpStatus(apiError.statusCode)
                ),
                reason = SyncFailureReason.NETWORK_ERROR
            ) to localEntities
        } catch (_: IOException) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.OFFLINE_OR_NETWORK),
                reason = SyncFailureReason.NETWORK_ERROR
            ) to localEntities
        } catch (_: Exception) {
            return SyncResult.Failure(
                message = SyncErrorFormatter.format(SyncErrorCode.UNKNOWN),
                reason = SyncFailureReason.UNKNOWN
            ) to localEntities
        } finally {
            passphrase.fill('\u0000')
        }
    }

    private fun decryptAndDecode(
        remoteEncrypted: ByteArray,
        passphrase: CharArray,
        serializer: (SyncSnapshot) -> ByteArray,
        deserializer: (ByteArray) -> SyncSnapshot
    ): DecodedSnapshot {
        val passphraseCopy = passphrase.copyOf()
        val plaintext = try {
            PharosVaultStream.decryptBytes(remoteEncrypted, passphraseCopy)
        } finally {
            passphraseCopy.fill('\u0000')
        }

        val snapshot = try {
            deserializer(plaintext)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw CorruptSnapshotException()
        } finally {
            plaintext.fill(0)
        }

        if (snapshot.schemaVersion < 1 || snapshot.schemaVersion > SyncSnapshot.CURRENT_SCHEMA_VERSION) {
            throw CorruptSnapshotException()
        }

        val verifiedSha256 = verifySnapshotSha256(snapshot, serializer)
        return DecodedSnapshot(snapshot = snapshot, verifiedSha256 = verifiedSha256)
    }

    private fun verifySnapshotSha256(
        snapshot: SyncSnapshot,
        serializer: (SyncSnapshot) -> ByteArray
    ): String? {
        if (snapshot.sha256.isBlank()) {
            return null
        }
        val unsignedBytes = serializer(snapshot.copy(sha256 = ""))
        val expectedHex = try {
            SyncSnapshot.computeSha256Hex(unsignedBytes)
        } finally {
            unsignedBytes.fill(0)
        }
        val normalizedActual = snapshot.sha256.lowercase(Locale.US)
        val normalizedExpected = expectedHex.lowercase(Locale.US)
        val matches = MessageDigest.isEqual(
            normalizedActual.toByteArray(StandardCharsets.UTF_8),
            normalizedExpected.toByteArray(StandardCharsets.UTF_8)
        )
        if (!matches) {
            throw CorruptSnapshotException()
        }
        return normalizedExpected
    }

    private fun encodeAndEncrypt(
        entities: List<SyncEntity>,
        passphrase: CharArray,
        serializer: (SyncSnapshot) -> ByteArray,
        targetClock: HybridLogicalClock
    ): EncryptedSnapshot {
        val nextHlc = targetClock.tick().toString()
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
        val encryptedBytes = try {
            PharosVaultStream.encryptBytes(mergedPlainBytes, passphraseCopy)
        } finally {
            mergedPlainBytes.fill(0)
            passphraseCopy.fill('\u0000')
        }
        return EncryptedSnapshot(bytes = encryptedBytes, sha256 = digestHex)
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

    private companion object {
        const val MAX_CONFLICT_RETRIES = 2
    }
}
