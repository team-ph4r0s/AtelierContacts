package team.pharos.sync

import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncConflictEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncItemEntity
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.engine.RemoteConflictException
import team.pharos.sync.engine.RemoteDownload
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot
import team.pharos.sync.network.HostNotAllowedException
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.network.SyncConsentRequiredException
import team.pharos.sync.network.sanitizeUrlPath
import team.pharos.sync.providers.GoogleDriveUnauthorizedException
import team.pharos.sync.providers.YandexDiskAuthException
import team.pharos.sync.update.GitHubReleaseParser
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.ReleaseParseResult
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdateFailureReason
import team.pharos.sync.update.UpdateHttpRequest
import team.pharos.sync.update.UpdateHttpResponse
import team.pharos.sync.update.shouldRunScheduledCheck

/**
 * Security regression audit tests for [SyncEngine], [HybridLogicalClock],
 * [GitHubReleaseUpdateChecker], [GitHubReleaseParser], and [PersistentNetworkAudit].
 */
class SyncEngineSecurityAuditTest {

    private class FakeRemoteStorage(
        var blob: ByteArray? = null,
        var uploadResult: Boolean = true,
        var downloadError: Throwable? = null,
        var uploadError: Throwable? = null
    ) : SyncRemoteStorage {
        var downloadCount: Int = 0
        var uploadCount: Int = 0

        override suspend fun downloadLatest(remoteKey: String): ByteArray? {
            downloadCount++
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

    private class FakeSyncDao : SyncDao {
        val inserted = mutableListOf<NetworkAuditLogEntity>()
        val pruneKeepCounts = mutableListOf<Int>()

        override suspend fun insertAuditLog(entry: NetworkAuditLogEntity): Long {
            inserted.add(entry)
            return inserted.size.toLong()
        }

        override suspend fun pruneAuditLog(keepCount: Int): Int {
            pruneKeepCounts.add(keepCount)
            return 0
        }

        override suspend fun clearAuditLog(): Int {
            val count = inserted.size
            inserted.clear()
            return count
        }

        override fun observeAuditLog(limit: Int): Flow<List<NetworkAuditLogEntity>> = emptyFlow()
        override suspend fun getRecentAuditLog(limit: Int): List<NetworkAuditLogEntity> =
            inserted.takeLast(limit).reversed()

        override suspend fun getItem(entityId: String): SyncItemEntity? = null
        override suspend fun getItemsForApp(appId: String): List<SyncItemEntity> = emptyList()
        override suspend fun getItemsByType(appId: String, entityType: String): List<SyncItemEntity> = emptyList()
        override suspend fun getDirtyItems(appId: String): List<SyncItemEntity> = emptyList()
        override suspend fun countDirtyItems(appId: String): Int = 0
        override fun observeItemsForApp(appId: String): Flow<List<SyncItemEntity>> = emptyFlow()
        override suspend fun upsertItem(item: SyncItemEntity) = Unit
        override suspend fun upsertItems(items: List<SyncItemEntity>) = Unit
        override suspend fun markItemsClean(entityIds: List<String>) = Unit
        override suspend fun deleteItem(entityId: String) = Unit
        override suspend fun deleteItemsForApp(appId: String) = Unit
        override suspend fun getProviderConfig(appId: String): SyncProviderConfigEntity? = null
        override suspend fun getAllProviderConfigs(): List<SyncProviderConfigEntity> = emptyList()
        override fun observeProviderConfig(appId: String): Flow<SyncProviderConfigEntity?> = emptyFlow()
        override suspend fun upsertProviderConfig(config: SyncProviderConfigEntity) = Unit
        override suspend fun updateSyncCheckpoint(appId: String, lastSyncMillis: Long, lastSnapshotHash: String?) = Unit
        override suspend fun deleteProviderConfig(appId: String) = Unit
        override fun observeConflicts(appId: String): Flow<List<SyncConflictEntity>> = emptyFlow()
        override suspend fun getConflicts(appId: String): List<SyncConflictEntity> = emptyList()
        override suspend fun getConflict(id: String): SyncConflictEntity? = null
        override suspend fun countConflicts(appId: String): Int = 0
        override suspend fun upsertConflict(conflict: SyncConflictEntity) = Unit
        override suspend fun upsertConflicts(conflicts: List<SyncConflictEntity>) = Unit
        override suspend fun deleteConflict(id: String) = Unit
        override suspend fun deleteConflictsForEntity(appId: String, entityId: String) = Unit
        override suspend fun deleteConflictsForApp(appId: String) = Unit
    }

    private fun hlc(millis: Long, counter: Int, nodeId: String): String =
        HlcTimestamp(millis, counter, nodeId).toString()

    private fun entity(
        id: String,
        fields: Map<String, SyncFieldValue>,
        updatedHlc: String,
        deleted: Boolean = false
    ): SyncEntity = SyncEntity(
        entityId = id,
        entityType = "contact",
        fields = fields,
        updatedHlc = updatedHlc,
        deleted = deleted
    )

    private fun encryptPlaintext(plaintext: ByteArray, passphrase: String): ByteArray =
        PharosVaultStream.encryptBytes(
            plaintext = plaintext,
            password = passphrase.toCharArray(),
            iterations = 100_000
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
        val digestHex = SyncSnapshot.computeSha256Hex(unsigned.toJsonBytes())
        val finalSnapshot = unsigned.copy(sha256 = sha256Override ?: digestHex)
        return encryptPlaintext(finalSnapshot.toJsonBytes(), passphrase)
    }

    private fun flipFirstHexChar(hex: String): String {
        val first = if (hex[0] == 'a') 'b' else 'a'
        return first + hex.substring(1)
    }

    @Test
    fun failedSyncPathsNeverModifyLocalEntitiesAdvanceHlcOrLeakSecrets() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "ultra-secret-sync-passphrase"
        val secretErrorDetail = "bearer-secret-token-leak"
        val initialHlc = HlcTimestamp(1_700_000_000_000L, 5, "device-a")
        val local = listOf(
            entity(
                id = "contact-local",
                fields = mapOf("name" to SyncFieldValue("SensitiveLocalName", hlc(1_700_000_000_000L, 5, "device-a"))),
                updatedHlc = hlc(1_700_000_000_000L, 5, "device-a")
            )
        )

        val validRemote = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(1_700_000_500_000L, 9, "device-b"),
            entities = listOf(
                entity(
                    id = "contact-remote",
                    fields = mapOf("note" to SyncFieldValue("SensitiveRemoteNote", hlc(1_700_000_500_000L, 9, "device-b"))),
                    updatedHlc = hlc(1_700_000_500_000L, 9, "device-b")
                )
            ),
            passphrase = passphrase
        )
        val validPlain = PharosVaultStream.decryptBytes(validRemote, passphrase.toCharArray())
        val validSnapshot = SyncSnapshot.fromJsonBytes(validPlain)
        val singleCharTamperedHash = flipFirstHexChar(validSnapshot.sha256)

        val cases: List<Triple<String, FakeRemoteStorage, SyncFailureReason>> = listOf(
            Triple(
                "download IOException",
                FakeRemoteStorage(downloadError = IOException(secretErrorDetail)),
                SyncFailureReason.NETWORK_ERROR
            ),
            Triple(
                "garbage remote blob",
                FakeRemoteStorage(blob = "not-a-vault-at-all".toByteArray()),
                SyncFailureReason.AUTH_FAILED
            ),
            Triple(
                "truncated PHAR02 header",
                FakeRemoteStorage(blob = validRemote.copyOfRange(0, 12)),
                SyncFailureReason.AUTH_FAILED
            ),
            Triple(
                "encrypted corrupt JSON",
                FakeRemoteStorage(blob = encryptPlaintext("{corrupt-json".toByteArray(), passphrase)),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "schemaVersion 0",
                FakeRemoteStorage(
                    blob = buildEncryptedSnapshot(appId, "device-b", hlc(1_700_000_500_000L, 1, "device-b"), emptyList(), passphrase, schemaVersion = 0)
                ),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "schemaVersion negative",
                FakeRemoteStorage(
                    blob = buildEncryptedSnapshot(appId, "device-b", hlc(1_700_000_500_000L, 1, "device-b"), emptyList(), passphrase, schemaVersion = -1)
                ),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "schemaVersion future",
                FakeRemoteStorage(
                    blob = buildEncryptedSnapshot(
                        appId,
                        "device-b",
                        hlc(1_700_000_500_000L, 1, "device-b"),
                        emptyList(),
                        passphrase,
                        schemaVersion = SyncSnapshot.CURRENT_SCHEMA_VERSION + 1
                    )
                ),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "tampered sha256 single hex char",
                FakeRemoteStorage(
                    blob = buildEncryptedSnapshot(
                        appId,
                        "device-b",
                        hlc(1_700_000_500_000L, 1, "device-b"),
                        validSnapshot.entities,
                        passphrase,
                        sha256Override = singleCharTamperedHash
                    )
                ),
                SyncFailureReason.CORRUPT_SNAPSHOT
            ),
            Triple(
                "appId case mismatch",
                FakeRemoteStorage(
                    blob = buildEncryptedSnapshot(
                        "PHAROS-CONTACTS",
                        "device-b",
                        hlc(1_700_000_500_000L, 1, "device-b"),
                        validSnapshot.entities,
                        passphrase
                    )
                ),
                SyncFailureReason.APP_MISMATCH
            ),
            Triple(
                "upload returns false",
                FakeRemoteStorage(blob = validRemote, uploadResult = false),
                SyncFailureReason.UPLOAD_FAILED
            ),
            Triple(
                "upload throws IOException",
                FakeRemoteStorage(blob = validRemote, uploadError = IOException(secretErrorDetail)),
                SyncFailureReason.NETWORK_ERROR
            )
        )

        for ((label, storage, expectedReason) in cases) {
            val store = FakeHlcStore(initial = mapOf(appId to initialHlc))
            val engine = SyncEngine(
                appId = appId,
                deviceId = "device-a",
                clock = HybridLogicalClock("device-a", nowMillis = { 1_700_000_000_000L }),
                hlcStore = store
            )
            val pw = passphrase.toCharArray()
            val (result, returned) = engine.synchronize(
                localEntities = local,
                remoteStorage = storage,
                passphraseProvider = { pw }
            )

            assertTrue("$label: passphrase must be wiped", pw.all { it == '\u0000' })
            assertTrue("$label: expected SyncResult.Failure, got $result", result is SyncResult.Failure)
            val failure = result as SyncResult.Failure
            assertEquals("$label: wrong failure reason", expectedReason, failure.reason)
            assertSame("$label: must return original localEntities unmodified", local, returned)
            assertEquals("$label: HLC store must not save on failure", 0, store.saveCalls)
            assertEquals("$label: HLC store value must remain unchanged", initialHlc, store.values[appId])
            assertFalse("$label: error leaked passphrase", failure.message.contains(passphrase))
            assertFalse("$label: error leaked secret detail", failure.message.contains(secretErrorDetail))
            assertFalse("$label: error leaked local plaintext", failure.message.contains("SensitiveLocalName"))
            assertFalse("$label: error leaked remote plaintext", failure.message.contains("SensitiveRemoteNote"))
        }
    }

    @Test
    fun emptyPassphraseSkipsWithoutTouchingRemoteAndCancellationPropagatesWithWipe() = runTest {
        val appId = "pharos-contacts"
        val initialHlc = HlcTimestamp(1_700_000_000_000L, 1, "device-a")
        val local = listOf(
            entity(
                id = "c-1",
                fields = mapOf("name" to SyncFieldValue("Alice", hlc(1_700_000_000_000L, 1, "device-a"))),
                updatedHlc = hlc(1_700_000_000_000L, 1, "device-a")
            )
        )

        val storage = FakeRemoteStorage()
        val store = FakeHlcStore(initial = mapOf(appId to initialHlc))
        val engine = SyncEngine(appId = appId, deviceId = "device-a", hlcStore = store)

        val (skippedResult, skippedEntities) = engine.synchronize(
            localEntities = local,
            remoteStorage = storage,
            passphraseProvider = { CharArray(0) }
        )
        assertTrue(skippedResult is SyncResult.Skipped)
        assertSame(local, skippedEntities)
        assertEquals(0, storage.downloadCount)
        assertEquals(0, storage.uploadCount)
        assertEquals(0, store.saveCalls)

        val cancelStorage = FakeRemoteStorage(downloadError = CancellationException("cancelled"))
        val cancelPw = "cancel-wipe-pass".toCharArray()
        try {
            engine.synchronize(
                localEntities = local,
                remoteStorage = cancelStorage,
                passphraseProvider = { cancelPw }
            )
            fail("Expected CancellationException to propagate")
        } catch (_: CancellationException) {
            // Expected.
        } finally {
            assertTrue("passphrase must be wiped even on cancellation", cancelPw.all { it == '\u0000' })
        }
        assertEquals(0, store.saveCalls)
        assertEquals(initialHlc, store.values[appId])
    }

    @Test
    fun concurrentEditsAndTombstoneConflictsPreservedDeterministically() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "conflict-audit-passphrase"
        val baseTime = 1_700_000_000_000L
        val sharedHlc = hlc(baseTime + 5_000L, 2, "device-tie")

        val sideA = listOf(
            entity(
                id = "contact-1",
                fields = mapOf(
                    "email" to SyncFieldValue("alpha@example.org", hlc(baseTime + 4_000L, 0, "device-a")),
                    "phone" to SyncFieldValue("+70001110001", hlc(baseTime + 5_000L, 2, "device-a"))
                ),
                updatedHlc = hlc(baseTime + 5_000L, 2, "device-a"),
                deleted = false
            )
        )
        val sideB = listOf(
            entity(
                id = "contact-1",
                fields = mapOf(
                    "email" to SyncFieldValue("beta@example.org", hlc(baseTime + 6_000L, 0, "device-b")),
                    "phone" to SyncFieldValue("+70002220002", hlc(baseTime + 5_000L, 2, "device-b"))
                ),
                updatedHlc = hlc(baseTime + 6_000L, 0, "device-b"),
                deleted = true
            )
        )

        val storageAB = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(appId, "device-b", hlc(baseTime + 6_000L, 0, "device-b"), sideB, passphrase)
        )
        val engineAB = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { baseTime + 10_000L }),
            hlcStore = FakeHlcStore()
        )
        val (resAB, mergedAB) = engineAB.synchronize(sideA, storageAB, { passphrase.toCharArray() })

        val storageBA = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(appId, "device-a", hlc(baseTime + 5_000L, 2, "device-a"), sideA, passphrase)
        )
        val engineBA = SyncEngine(
            appId = appId,
            deviceId = "device-b",
            clock = HybridLogicalClock("device-b", nowMillis = { baseTime + 10_000L }),
            hlcStore = FakeHlcStore()
        )
        val (resBA, mergedBA) = engineBA.synchronize(sideB, storageBA, { passphrase.toCharArray() })

        assertTrue(resAB is SyncResult.Success)
        assertTrue(resBA is SyncResult.Success)
        val successAB = resAB as SyncResult.Success
        val successBA = resBA as SyncResult.Success

        assertEquals(mergedAB, mergedBA)
        assertEquals(
            setOf("email", "phone", SyncMergeEngine.ENTITY_TOMBSTONE_FIELD),
            successAB.conflicts.map { it.fieldName }.toSet()
        )
        assertEquals(
            successAB.conflicts.map { it.entityId to it.fieldName }.toSet(),
            successBA.conflicts.map { it.entityId to it.fieldName }.toSet()
        )

        val emailConflict = successAB.conflicts.single { it.fieldName == "email" }
        assertEquals("alpha@example.org", emailConflict.localValue.value)
        assertEquals("beta@example.org", emailConflict.remoteValue.value)

        val phoneConflict = successAB.conflicts.single { it.fieldName == "phone" }
        assertEquals("+70001110001", phoneConflict.localValue.value)
        assertEquals("+70002220002", phoneConflict.remoteValue.value)

        val tombstoneConflict = successAB.conflicts.single { it.fieldName == SyncMergeEngine.ENTITY_TOMBSTONE_FIELD }
        assertFalse(tombstoneConflict.localValue.deleted)
        assertTrue(tombstoneConflict.remoteValue.deleted)
    }

    @Test
    fun updateCheckerRejectsMaliciousUrlsAndShortCircuitsInOfflineEdition() {
        val validUrl = "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0"
        assertTrue(GitHubReleaseParser.isValidReleaseHtmlUrl(validUrl, "PharosContacts"))

        val rejectedUrls = listOf(
            "http://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "ftp://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "https://api.github.com/repos/team-ph4r0s/PharosContacts/releases/latest",
            "https://github.com.evil.example/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://notgithub.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://raw.githubusercontent.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://gist.github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://user@github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://user:pass@github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://@github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://github.com@evil.example/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://github.com:443/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://github.com:8443/team-ph4r0s/PharosContacts/releases/tag/v2.4.0",
            "https://github.com/team-ph4r0s/PharosContacts/releases/../settings",
            "https://github.com/team-ph4r0s/PharosContacts/releases/./tag/v2.4.0",
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag%2f..%2fsettings",
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag%5Cevil",
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0%00.apk",
            "https://github.com/team-ph4r0s/PharosContacts/releases\\tag\\v2.4.0",
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.4.0\r\nX-Injected: 1",
            "https://github.com/other-org/PharosContacts/releases/tag/v2.4.0",
            "https://github.com/team-ph4r0s/PharosVault/releases/tag/v2.4.0",
            "https://github.com/team-ph4r0s/PharosContacts/archive/v2.4.0.zip",
            "https://github.com/team-ph4r0s/PharosContacts/releases/tag/" + "a".repeat(520)
        )
        for (url in rejectedUrls) {
            assertFalse("must reject URL: $url", GitHubReleaseParser.isValidReleaseHtmlUrl(url, "PharosContacts"))
            val escapedUrl = url
                .replace("\\", "\\\\")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
            val json = """{"tag_name":"v2.4.0","html_url":"$escapedUrl"}"""
            val parsed = GitHubReleaseParser.parse(json, "PharosContacts")
            assertTrue("expected BlockedUrl or InvalidResponse for $url, got $parsed", parsed is ReleaseParseResult.BlockedUrl || parsed is ReleaseParseResult.InvalidResponse)
        }

        // Offline edition completely short-circuits with zero transport calls and zero audit entries.
        var offlineCalls = 0
        val offlineAudit = NetworkAuditLogger()
        val offlineChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "1.0.0",
            isOfflineEdition = true,
            auditLogger = offlineAudit,
            transport = {
                offlineCalls++
                throw AssertionError("transport must never be called in offline edition")
            }
        )
        assertEquals(UpdateCheckOutcome.DisabledInOfflineEdition, offlineChecker.checkForUpdate())
        assertEquals(0, offlineCalls)
        assertEquals(0, offlineAudit.size())

        // Invalid repo names are blocked before touching transport.
        val badRepoNames = listOf(
            "../PharosContacts",
            "PharosContacts/../../evil",
            "PharosContacts?token=abc",
            "PharosContacts#frag",
            "PharosContacts@evil.com",
            "OtherApp",
            "Pharos Contacts",
            ""
        )
        for (badRepo in badRepoNames) {
            var calls = 0
            val audit = NetworkAuditLogger()
            val checker = GitHubReleaseUpdateChecker(
                repoName = badRepo,
                currentVersion = "1.0.0",
                isOfflineEdition = false,
                auditLogger = audit,
                transport = {
                    calls++
                    UpdateHttpResponse(200, ByteArray(0))
                }
            )
            assertEquals(
                "expected BLOCKED_URL for repo='$badRepo'",
                UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
                checker.checkForUpdate()
            )
            assertEquals(0, calls)
            assertTrue(audit.entries().single().blocked)
        }

        // Redirects are refused and headers never carry cookies or auth.
        for (redirectStatus in listOf(301, 302, 307, 308)) {
            var captured: UpdateHttpRequest? = null
            val checker = GitHubReleaseUpdateChecker(
                repoName = "PharosContacts",
                currentVersion = "1.0.0",
                isOfflineEdition = false,
                transport = { req ->
                    captured = req
                    UpdateHttpResponse(redirectStatus, ByteArray(0))
                }
            )
            assertEquals(
                UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
                checker.checkForUpdate()
            )
            val req = checkNotNull(captured)
            assertFalse(req.followRedirects)
            assertFalse(req.headers.keys.any { it.equals("Authorization", ignoreCase = true) || it.equals("Cookie", ignoreCase = true) })
        }

        // Malicious html_url inside 200 JSON payload is blocked.
        val spoofedJson = """
            {
              "tag_name": "v9.9.9",
              "html_url": "https://github.com@evil.example/team-ph4r0s/PharosContacts/releases/tag/v9.9.9",
              "draft": false,
              "prerelease": false
            }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val spoofChecker = GitHubReleaseUpdateChecker(
            repoName = "PharosContacts",
            currentVersion = "1.0.0",
            isOfflineEdition = false,
            transport = { UpdateHttpResponse(200, spoofedJson) }
        )
        assertEquals(
            UpdateCheckOutcome.Failure(UpdateFailureReason.BLOCKED_URL),
            spoofChecker.checkForUpdate()
        )

        // Clock rollback guard in schedule check.
        assertFalse(shouldRunScheduledCheck(intervalDays = 7, lastCheckEpochMs = 1_700_000_000_000L, nowEpochMs = 1_699_000_000_000L))
    }

    @Test
    fun hybridLogicalClockRemainsStrictlyMonotonicUnderBackwardWallClockJumpsAndRollover() {
        var wall = 1_700_000_100_000L
        val clock = HybridLogicalClock(nodeId = "device-a", nowMillis = { wall })

        val seen = mutableListOf<HlcTimestamp>()
        seen += clock.tick()
        seen += clock.tick()

        val backwardJumps = listOf(
            1_700_000_000_000L,
            1_699_900_000_000L,
            0L,
            -50_000L,
            Long.MIN_VALUE
        )
        for (jumpedWall in backwardJumps) {
            wall = jumpedWall
            val ticked = clock.tick()
            assertTrue("tick after jump to $jumpedWall must strictly advance: $ticked vs ${seen.last()}", ticked > seen.last())
            seen += ticked

            val staleRemote = HlcTimestamp(physicalMillis = 1_000L, counter = 500, nodeId = "device-b")
            val received = clock.receive(staleRemote)
            assertTrue("receive(stale) after jump to $jumpedWall must strictly advance", received > seen.last())
            seen += received
        }

        // Within-24h future remote timestamp followed by backward wall clock keeps advancing strictly.
        wall = 1_700_000_000_000L
        val nearFutureRemote = HlcTimestamp(physicalMillis = wall + 6L * 3_600_000L, counter = 42, nodeId = "device-z")
        val afterFuture = clock.receive(nearFutureRemote)
        assertTrue(afterFuture > nearFutureRemote)
        wall = 1_500_000_000_000L
        val afterBackwardFromFuture = clock.tick()
        assertTrue(afterBackwardFromFuture > afterFuture)

        // Far-future remote timestamp (>24h skew) is rejected to prevent HLC poisoning.
        val poisonedFuture = HlcTimestamp(physicalMillis = 2_000_000_000_000L, counter = 0, nodeId = "device-evil")
        try {
            clock.receive(poisonedFuture)
            fail("Expected far-future HLC skew to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }

        // Counter rollover at MAX_COUNTER increments physicalMillis without overflow.
        val rolloverClock = HybridLogicalClock(nodeId = "device-r", nowMillis = { 100L })
        val atMax = HlcTimestamp(physicalMillis = 500_000L, counter = HlcTimestamp.MAX_COUNTER, nodeId = "seed")
        rolloverClock.seed(atMax)
        val rolled = rolloverClock.tick()
        assertEquals(500_001L, rolled.physicalMillis)
        assertEquals(0, rolled.counter)
        assertTrue(rolled > atMax)

        // Reject malformed/oversized/negative HLC encodings.
        val invalidEncodings = listOf(
            "",
            "123-0-node",
            "-000000000000001-000000-node",
            "0000000000000001-00000a-node",
            "0000000000000001-000000-" + "x".repeat(HlcTimestamp.MAX_NODE_ID_LENGTH + 1),
            "0000000000000001-000000-bad/node"
        )
        for (raw in invalidEncodings) {
            assertNull("must reject invalid HLC '$raw'", HlcTimestamp.parse(raw))
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun auditSanitizationStripsQueryTokensCookiesCredentialsAndPii() = runTest {
        val sensitivePaths = mapOf(
            "https://alice:hunter2@nas.example.org/remote.php/dav/addressbooks/users/alice/contacts.vcf?access_token=AT1&cookie=CK1&email=alice@example.org&phone=+79990001122#frag" to
                "/remote.php/dav/addressbooks/users/<redacted>/contacts.vcf",
            "https://nas.example.org/remote.php/dav/calendars/users/bob/cal.ics?session=S1" to
                "/remote.php/dav/calendars/users/<redacted>/cal.ics",
            "https://nas.example.org/remote.php/dav/principals/users/carol/?sig=SIG1" to
                "/remote.php/dav/principals/users/<redacted>/",
            "/api/cookie=sid_secret/sync" to "/api/<redacted>/sync",
            "/api/session=sess_secret/sync" to "/api/<redacted>/sync",
            "/api/api_key=key_secret/sync" to "/api/<redacted>/sync",
            "/api/apikey=key2_secret/sync" to "/api/<redacted>/sync",
            "/api/passwd=pw_secret/sync" to "/api/<redacted>/sync",
            "/api/id_token=jwt_secret/sync" to "/api/<redacted>/sync",
            "/api/signature=sig_secret/sync" to "/api/<redacted>/sync",
            "/api/Basic%20dXNlcjpwYXNz/sync" to "/api/<redacted>/sync",
            "/api/OAuth%20oauth_secret/sync" to "/api/<redacted>/sync",
            "https://oauth.example/authorize;access_token=mat_secret?code=code_secret" to "/authorize"
        )
        for ((input, expected) in sensitivePaths) {
            assertEquals("sanitization mismatch for $input", expected, PersistentNetworkAudit.sanitizePathForAudit(input))
        }

        // Malformed URL with spaces still strips query string and fragment via fallback path.
        val malformed = "https://user:pw@dav.example.org/my contacts/file.vcf?token=raw_tok#raw_frag"
        val fallbackSanitized = sanitizeUrlPath(malformed)
        assertFalse(fallbackSanitized.contains("raw_tok"))
        assertFalse(fallbackSanitized.contains("raw_frag"))
        assertFalse(fallbackSanitized.contains("pw"))

        // Error note sanitization drops tokens, cookies, PII, URLs, control chars, and oversized notes.
        val droppedNotes = listOf(
            "Cookie session=abc123",
            "alice@example.org unauthorized",
            "+79990001122 lookup failed",
            "https://evil.example/cb?code=1",
            "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0",
            "Basic dXNlcjpwYXNz",
            "OAuth token_value",
            "line1\r\nline2",
            "x".repeat(121)
        )
        for (note in droppedNotes) {
            assertNull("must drop sensitive errorNote '$note'", PersistentNetworkAudit.sanitizeErrorNote(note))
        }

        // End-to-end persistence redacts before touching SQLite.
        val fakeDao = FakeSyncDao()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val logger = PersistentNetworkAudit.create(
            dao = fakeDao,
            scope = this,
            maxEntries = 100,
            dispatcher = dispatcher
        )
        logger.record(
            NetworkAuditEntry(
                timestampMillis = 123L,
                method = "GET",
                host = "nas.example.org",
                sanitizedPath = "https://alice:hunter2@nas.example.org/remote.php/dav/addressbooks/users/alice/contacts.vcf?access_token=AT_SECRET&cookie=CK_SECRET#FRAG_SECRET",
                requestBytes = 0L,
                responseBytes = 42L,
                statusCode = 200,
                durationMs = 10L,
                providerType = "WEBDAV",
                blocked = false,
                errorNote = "Cookie sid=COOKIE_SECRET for alice@example.org"
            )
        )
        advanceUntilIdle()

        val persisted = fakeDao.inserted.single()
        assertEquals("/remote.php/dav/addressbooks/users/<redacted>/contacts.vcf", persisted.sanitizedPath)
        assertNull(persisted.errorNote)
        val dumped = persisted.toString()
        listOf("hunter2", "alice", "AT_SECRET", "CK_SECRET", "FRAG_SECRET", "COOKIE_SECRET").forEach { secret ->
            assertFalse("persisted audit leaked '$secret': $dumped", dumped.contains(secret))
        }
        assertFalse("sanitizedPath leaked email domain", persisted.sanitizedPath.contains("example.org"))
        assertFalse("errorNote leaked email domain", (persisted.errorNote ?: "").contains("example.org"))
    }

    @Test
    fun syncEngineMapsAuthConsentAndHostExceptionsAccurately() = runTest {
        val appId = "pharos-contacts"
        val engine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { 1_700_000_000_000L })
        )

        val (gDriveRes, _) = engine.synchronize(
            localEntities = emptyList(),
            remoteStorage = FakeRemoteStorage(downloadError = GoogleDriveUnauthorizedException()),
            passphraseProvider = { "pw".toCharArray() }
        )
        val gDriveFail = gDriveRes as SyncResult.Failure
        assertEquals(SyncFailureReason.REAUTH_REQUIRED, gDriveFail.reason)
        assertTrue(gDriveFail.requiresReauth)
        assertFalse(gDriveFail.retryable)

        val (yandexRes, _) = engine.synchronize(
            localEntities = emptyList(),
            remoteStorage = FakeRemoteStorage(downloadError = YandexDiskAuthException(401, "expired")),
            passphraseProvider = { "pw".toCharArray() }
        )
        val yandexFail = yandexRes as SyncResult.Failure
        assertEquals(SyncFailureReason.REAUTH_REQUIRED, yandexFail.reason)
        assertTrue(yandexFail.requiresReauth)
        assertFalse(yandexFail.retryable)

        val (consentRes, _) = engine.synchronize(
            localEntities = emptyList(),
            remoteStorage = FakeRemoteStorage(downloadError = SyncConsentRequiredException("disabled")),
            passphraseProvider = { "pw".toCharArray() }
        )
        assertFalse((consentRes as SyncResult.Failure).retryable)

        val (hostRes, _) = engine.synchronize(
            localEntities = emptyList(),
            remoteStorage = FakeRemoteStorage(downloadError = HostNotAllowedException("blocked")),
            passphraseProvider = { "pw".toCharArray() }
        )
        assertFalse((hostRes as SyncResult.Failure).retryable)
    }

    @Test
    fun syncEngineRetriesOnceOnRemoteConflictException() = runTest {
        val appId = "pharos-contacts"
        val passphrase = "correct horse battery staple"
        val baseMillis = 1_700_000_000_000L
        val remoteV1 = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-b",
            hlcTimestamp = hlc(baseMillis + 1000, 1, "device-b"),
            entities = listOf(
                entity(
                    id = "remote-1",
                    fields = mapOf("name" to SyncFieldValue("R1", hlc(baseMillis + 1000, 1, "device-b"))),
                    updatedHlc = hlc(baseMillis + 1000, 1, "device-b")
                )
            ),
            passphrase = passphrase
        )
        val remoteV2 = buildEncryptedSnapshot(
            appId = appId,
            deviceId = "device-c",
            hlcTimestamp = hlc(baseMillis + 2000, 1, "device-c"),
            entities = listOf(
                entity(
                    id = "remote-2",
                    fields = mapOf("name" to SyncFieldValue("R2", hlc(baseMillis + 2000, 1, "device-c"))),
                    updatedHlc = hlc(baseMillis + 2000, 1, "device-c")
                )
            ),
            passphrase = passphrase
        )

        val seenEtags = mutableListOf<String?>()
        val storage = object : SyncRemoteStorage {
            private var downloads = 0
            override suspend fun downloadLatest(remoteKey: String): ByteArray? =
                downloadLatestVersioned(remoteKey)?.bytes

            override suspend fun downloadLatestVersioned(remoteKey: String): RemoteDownload {
                downloads++
                return if (downloads == 1) {
                    RemoteDownload(remoteV1.copyOf(), versionTag = "\"etag-v1\"")
                } else {
                    RemoteDownload(remoteV2.copyOf(), versionTag = "\"etag-v2\"")
                }
            }

            override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean = true

            override suspend fun uploadIfMatch(
                remoteKey: String,
                encryptedBytes: ByteArray,
                expectedVersionTag: String?
            ): Boolean {
                seenEtags.add(expectedVersionTag)
                if (seenEtags.size == 1) {
                    throw RemoteConflictException("412")
                }
                return true
            }
        }

        val engine = SyncEngine(
            appId = appId,
            deviceId = "device-a",
            clock = HybridLogicalClock("device-a", nowMillis = { baseMillis })
        )
        val (result, merged) = engine.synchronize(
            localEntities = listOf(
                entity(
                    id = "local-1",
                    fields = mapOf("name" to SyncFieldValue("L1", hlc(baseMillis, 1, "device-a"))),
                    updatedHlc = hlc(baseMillis, 1, "device-a")
                )
            ),
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )

        assertTrue(result is SyncResult.Success)
        assertEquals(listOf("\"etag-v1\"", "\"etag-v2\""), seenEtags)
        assertTrue(merged.any { it.entityId == "remote-2" })
        assertTrue(merged.any { it.entityId == "local-1" })
    }

    @Test
    fun gitHubReleaseParserRejectsExplicitNullDraftAndPrerelease() {
        val nullDraft = """
            {"tag_name":"v2.1.0","html_url":"https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0","draft":null,"prerelease":false}
        """.trimIndent()
        val nullPre = """
            {"tag_name":"v2.1.0","html_url":"https://github.com/team-ph4r0s/PharosContacts/releases/tag/v2.1.0","draft":false,"prerelease":null}
        """.trimIndent()
        assertTrue(GitHubReleaseParser.parse(nullDraft, "PharosContacts") is ReleaseParseResult.InvalidResponse)
        assertTrue(GitHubReleaseParser.parse(nullPre, "PharosContacts") is ReleaseParseResult.InvalidResponse)
    }
}
