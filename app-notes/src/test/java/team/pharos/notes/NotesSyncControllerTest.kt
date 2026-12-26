package team.pharos.notes

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.notes.data.NoteEntity
import team.pharos.notes.data.NotebookEntity
import team.pharos.notes.sync.NotesSyncCodec
import team.pharos.notes.sync.NotesSyncSnapshot
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.model.SyncSnapshot

class NotesSyncControllerTest {

    @Test
    fun roundTripFullSnapshotPreservesCyrillicMarkdownAndLockedPayload() {
        val snapshot = sampleSnapshot()

        val encoded = NotesSyncCodec.encode(snapshot)
        val decoded = NotesSyncCodec.decode(encoded)

        assertEquals(snapshot.notebooks.sortedBy { it.id }, decoded.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, decoded.notes)
        val lockedOriginal = snapshot.notes.first { it.isLocked }
        val lockedDecoded = decoded.notes.first { it.isLocked }
        assertArrayEquals(lockedOriginal.encryptedPayload, lockedDecoded.encryptedPayload)
    }

    @Test
    fun roundTripEmptySnapshotSucceeds() {
        val empty = NotesSyncSnapshot()

        val encoded = NotesSyncCodec.encode(empty)
        val decoded = NotesSyncCodec.decode(encoded)

        assertEquals(NotesSyncCodec.HEADER_BYTES + 8, encoded.size)
        assertEquals(empty, decoded)
    }

    @Test
    fun encodingIsDeterministicRegardlessOfInputOrder() {
        val snapshotA = sampleSnapshot()
        val snapshotB = NotesSyncSnapshot(
            notebooks = snapshotA.notebooks.reversed(),
            notes = snapshotA.notes.reversed()
        )

        val encodedA = NotesSyncCodec.encode(snapshotA)
        val encodedB = NotesSyncCodec.encode(snapshotB)

        assertArrayEquals(encodedA, encodedB)
    }

    @Test
    fun rejectsBadMagicHeader() {
        val encoded = NotesSyncCodec.encode(sampleSnapshot())
        encoded[0] = 'X'.code.toByte()

        assertThrowsIllegalArgument("bad magic") {
            NotesSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsUnsupportedVersion() {
        val zeroVersion = NotesSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x00
        }
        val futureVersion = NotesSyncCodec.encode(sampleSnapshot()).apply {
            this[6] = 0x02
        }

        assertThrowsIllegalArgument("version 0") {
            NotesSyncCodec.decode(zeroVersion)
        }
        assertThrowsIllegalArgument("version 2") {
            NotesSyncCodec.decode(futureVersion)
        }
    }

    @Test
    fun rejectsUnsupportedFlags() {
        val encoded = NotesSyncCodec.encode(sampleSnapshot()).apply {
            this[7] = 0x01
        }

        assertThrowsIllegalArgument("non-zero flags") {
            NotesSyncCodec.decode(encoded)
        }
    }

    @Test
    fun rejectsTruncatedAndTrailingPayloads() {
        val encoded = NotesSyncCodec.encode(sampleSnapshot())

        assertThrowsIllegalArgument("empty payload") {
            NotesSyncCodec.decode(ByteArray(0))
        }
        assertThrowsIllegalArgument("short header") {
            NotesSyncCodec.decode(encoded.copyOf(NotesSyncCodec.HEADER_BYTES - 1))
        }
        assertThrowsIllegalArgument("truncated mid-record") {
            NotesSyncCodec.decode(encoded.copyOf(encoded.size / 2))
        }
        assertThrowsIllegalArgument("truncated last byte") {
            NotesSyncCodec.decode(encoded.copyOf(encoded.size - 1))
        }
        assertThrowsIllegalArgument("trailing byte") {
            NotesSyncCodec.decode(encoded + byteArrayOf(0x42))
        }
    }

    @Test
    fun rejectsOversizedPayload() {
        val oversized = ByteArray(NotesSyncCodec.MAX_PAYLOAD_BYTES + 1)

        assertThrowsIllegalArgument("oversized payload") {
            NotesSyncCodec.decode(oversized)
        }
    }

    @Test
    fun rejectsInvalidBooleanFlagAndCorruptStringLength() {
        val invalidBool = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            stringBytes("General") +
            intBytes(0xFF9C580C.toInt()) +
            byteArrayOf(0x02) +
            longBytes(1_770_000_000_000L) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid boolean flag") {
            NotesSyncCodec.decode(invalidBool)
        }

        val negativeLength = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            intBytes(-5)

        assertThrowsIllegalArgument("negative string length") {
            NotesSyncCodec.decode(negativeLength)
        }

        val lengthOverflow = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            intBytes(1024) +
            byteArrayOf(0x41, 0x42)

        assertThrowsIllegalArgument("string length exceeding remaining bytes") {
            NotesSyncCodec.decode(lengthOverflow)
        }
    }

    @Test
    fun rejectsInvalidUtf8Sequence() {
        val invalidUtf8 = buildRawHeader(notebookCount = 1) +
            longBytes(1L) +
            intBytes(2) +
            byteArrayOf(0xC3.toByte(), 0x28.toByte()) +
            intBytes(0xFF000000.toInt()) +
            byteArrayOf(0x01) +
            longBytes(1_770_000_000_000L) +
            intBytes(0)

        assertThrowsIllegalArgument("invalid UTF-8") {
            NotesSyncCodec.decode(invalidUtf8)
        }
    }

    @Test
    fun rejectsNegativeAndInvalidFieldsOnEncodeAndDecode() {
        assertThrowsIllegalArgument("negative notebook id") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notebooks = listOf(NotebookEntity(id = -1L, name = "Bad", createdAtMillis = 0L))
                )
            )
        }
        assertThrowsIllegalArgument("negative notebook createdAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notebooks = listOf(NotebookEntity(id = 1L, name = "Bad", createdAtMillis = -10L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note id") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(id = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("blank note uid") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(uid = "   "))
                )
            )
        }
        assertThrowsIllegalArgument("non-positive note notebookId") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(notebookId = 0L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note createdAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(createdAtMillis = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note updatedAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(updatedAtMillis = -1L))
                )
            )
        }
        assertThrowsIllegalArgument("negative note trashedAtMillis") {
            NotesSyncCodec.encode(
                NotesSyncSnapshot(
                    notes = listOf(validNote().copy(trashedAtMillis = -5L))
                )
            )
        }

        val negativeCount = buildRawHeader(notebookCount = -1)
        assertThrowsIllegalArgument("negative notebook count") {
            NotesSyncCodec.decode(negativeCount)
        }

        val negativeNotebookId = buildRawHeader(notebookCount = 1) +
            longBytes(-9L) +
            stringBytes("Bad") +
            intBytes(0) +
            byteArrayOf(0x01) +
            longBytes(0L) +
            intBytes(0)
        assertThrowsIllegalArgument("negative decoded notebook id") {
            NotesSyncCodec.decode(negativeNotebookId)
        }
    }

    @Test
    fun syncEntityMappingRoundTripsAndSkipsTombstones() {
        val snapshot = sampleSnapshot()
        val clock = HybridLogicalClock("notes-test-device-1")
        val entities = NotesSyncCodec.toSyncEntities(snapshot, clock)
        assertTrue(entities.any { it.entityId == "notebook:1" })
        assertTrue(entities.any { it.entityId == "note:note-locked-02" })

        val withTombstones = entities +
            entities.first { it.entityType == "notebook" }.copy(
                entityId = "notebook:999",
                deleted = true
            ) +
            entities.first { it.entityType == "note" }.copy(
                entityId = "note:tombstoned-uid",
                deleted = true
            )

        val restored = NotesSyncCodec.fromSyncEntities(withTombstones)

        assertEquals(snapshot.notebooks.sortedBy { it.id }, restored.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, restored.notes)
        assertFalse(restored.notebooks.any { it.id == 999L })
        assertFalse(restored.notes.any { it.uid == "tombstoned-uid" })
    }

    @Test
    fun phar02VaultRoundTripAndWrongPassphraseRejection() {
        val snapshot = sampleSnapshot()
        val plain = NotesSyncCodec.encode(snapshot)
        val passphrase = "correct-horse-battery-staple".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(plain, passphrase)

        assertEquals("PHAR02", String(encrypted, 0, 6, StandardCharsets.US_ASCII))
        assertTrue(passphrase.all { it == '\u0000' })

        val decrypted = PharosVaultStream.decryptBytes(
            encrypted,
            "correct-horse-battery-staple".toCharArray()
        )
        val restored = NotesSyncCodec.decode(decrypted)
        assertEquals(snapshot.notebooks.sortedBy { it.id }, restored.notebooks)
        assertEquals(snapshot.notes.sortedBy { it.uid }, restored.notes)

        try {
            PharosVaultStream.decryptBytes(encrypted, "wrong-passphrase".toCharArray())
            fail("Expected DecryptionAuthException for wrong passphrase")
        } catch (_: DecryptionAuthException) {
            // Expected
        }
    }

    @Test
    fun syncEngineV2RoundTripExposesConflictsAndSnapshotHashWithNotesEntities() = runBlocking {
        val baseMillis = 1_770_000_000_000L
        val passphrase = "notes-sync-v2-passphrase"
        val storage = FakeRemoteStorage()
        val hlcStore = FakeHlcStore()
        val clockA = HybridLogicalClock("notes-dev-a", nowMillis = { baseMillis })
        val engineA = SyncEngine(
            appId = "notes",
            deviceId = "notes-dev-a",
            clock = clockA,
            hlcStore = hlcStore
        )

        val localSnapshot = NotesSyncSnapshot(
            notebooks = listOf(NotebookEntity(id = 1L, name = "General", isDefault = true, createdAtMillis = baseMillis)),
            notes = listOf(validNote().copy(uid = "uid-shared", title = "Local Title", updatedAtMillis = baseMillis))
        )
        val localEntities = NotesSyncCodec.toSyncEntities(localSnapshot, clockA)

        val (firstResult, firstMerged) = engineA.synchronize(
            localEntities = localEntities,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(firstResult is SyncResult.Success)
        val firstSuccess = firstResult as SyncResult.Success
        assertTrue(firstSuccess.conflicts.isEmpty())
        assertEquals(1, hlcStore.saveCalls)
        assertNotNull(firstSuccess.snapshotHash)
        assertTrue(Regex("^[0-9a-f]{64}$").matches(firstSuccess.snapshotHash!!))
        assertEquals(2, firstMerged.size)

        // Device B writes a concurrent update to the same note UID within the 60s conflict window.
        val clockB = HybridLogicalClock("notes-dev-b", nowMillis = { baseMillis + 5_000L })
        val remoteSnapshot = NotesSyncSnapshot(
            notebooks = localSnapshot.notebooks,
            notes = listOf(validNote().copy(uid = "uid-shared", title = "Remote Title", updatedAtMillis = baseMillis + 5_000L))
        )
        val remoteEntities = NotesSyncCodec.toSyncEntities(remoteSnapshot, clockB)
        storage.blob = buildEncryptedSnapshot(
            appId = "notes",
            deviceId = "notes-dev-b",
            hlcTimestamp = clockB.current().toString(),
            entities = remoteEntities,
            passphrase = passphrase
        )

        val (secondResult, secondMerged) = engineA.synchronize(
            localEntities = firstMerged,
            remoteStorage = storage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(secondResult is SyncResult.Success)
        val secondSuccess = secondResult as SyncResult.Success
        val conflicts: List<SyncConflict> = secondSuccess.conflicts
        assertTrue("Expected concurrent title conflict", conflicts.any {
            it.entityId == "note:uid-shared" && it.fieldName == "title"
        })
        assertTrue(secondMerged.any { it.entityId == "note:uid-shared" })

        val (wrongPassResult, preservedLocal) = engineA.synchronize(
            localEntities = secondMerged,
            remoteStorage = storage,
            passphraseProvider = { "wrong-sync-passphrase".toCharArray() }
        )
        assertTrue(wrongPassResult is SyncResult.Failure)
        val authFailure = wrongPassResult as SyncResult.Failure
        assertEquals(SyncFailureReason.AUTH_FAILED, authFailure.reason)
        assertEquals(secondMerged, preservedLocal)
        assertNoDevJargon(authFailure.message)
    }

    @Test
    fun syncEngineV2MapsFailureReasonsWithoutDevJargon() = runBlocking {
        val baseMillis = 1_770_000_000_000L
        val passphrase = "notes-sync-v2-failure-pass"
        val clock = HybridLogicalClock("notes-dev-a", nowMillis = { baseMillis })
        val local = NotesSyncCodec.toSyncEntities(
            NotesSyncSnapshot(notes = listOf(validNote())),
            clock
        )

        // Corrupt JSON payload wrapped in valid PHAR02 envelope.
        val corruptStorage = FakeRemoteStorage(
            blob = PharosVaultStream.encryptBytes(
                "{not-valid-json".toByteArray(StandardCharsets.UTF_8),
                passphrase.toCharArray()
            )
        )
        val engine = SyncEngine(appId = "notes", deviceId = "notes-dev-a", clock = clock)
        val (corruptResult, corruptPreserved) = engine.synchronize(
            localEntities = local,
            remoteStorage = corruptStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(corruptResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.CORRUPT_SNAPSHOT, (corruptResult as SyncResult.Failure).reason)
        assertEquals(local, corruptPreserved)
        assertNoDevJargon(corruptResult.message)

        // App identifier mismatch (e.g. contacts snapshot uploaded into notes folder).
        val mismatchStorage = FakeRemoteStorage(
            blob = buildEncryptedSnapshot(
                appId = "contacts",
                deviceId = "notes-dev-b",
                hlcTimestamp = clock.tick().toString(),
                entities = local,
                passphrase = passphrase
            )
        )
        val (mismatchResult, _) = engine.synchronize(
            localEntities = local,
            remoteStorage = mismatchStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(mismatchResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.APP_MISMATCH, (mismatchResult as SyncResult.Failure).reason)
        assertNoDevJargon((mismatchResult as SyncResult.Failure).message)

        // Upload failure.
        val failingUploadStorage = FakeRemoteStorage(blob = null, uploadResult = false)
        val (uploadResult, _) = engine.synchronize(
            localEntities = local,
            remoteStorage = failingUploadStorage,
            passphraseProvider = { passphrase.toCharArray() }
        )
        assertTrue(uploadResult is SyncResult.Failure)
        assertEquals(SyncFailureReason.UPLOAD_FAILED, (uploadResult as SyncResult.Failure).reason)
        assertNoDevJargon((uploadResult as SyncResult.Failure).message)
    }

    @Test
    fun mergeByUidUpdatesSameUidAcrossDifferentLocalIdsInPlace() {
        val baseMillis = 1_770_000_000_000L
        val clockA = HybridLogicalClock("dev-a", nowMillis = { baseMillis })
        val clockB = HybridLogicalClock("dev-b", nowMillis = { baseMillis + 120_000L })

        val localNote = validNote().copy(
            id = 10L,
            uid = "shared-note-uid",
            title = "Old Title",
            contentMarkdown = "Old Body",
            updatedAtMillis = baseMillis
        )
        val remoteNote = validNote().copy(
            id = 999L,
            uid = "shared-note-uid",
            title = "Updated Title",
            contentMarkdown = "Updated Body",
            updatedAtMillis = baseMillis + 120_000L
        )

        val localEntities = NotesSyncCodec.toSyncEntities(NotesSyncSnapshot(notes = listOf(localNote)), clockA)
        val remoteEntities = NotesSyncCodec.toSyncEntities(NotesSyncSnapshot(notes = listOf(remoteNote)), clockB)

        val outcome = SyncMergeEngine.mergeSnapshots(
            local = localEntities,
            remote = remoteEntities,
            nowMillis = baseMillis + 120_000L
        )
        assertTrue(outcome.conflicts.isEmpty())
        assertEquals(1, outcome.mergedEntities.size)

        val mergedSnapshot = NotesSyncCodec.fromSyncEntities(outcome.mergedEntities)
        assertEquals(1, mergedSnapshot.notes.size)
        assertEquals("Updated Title", mergedSnapshot.notes.single().title)

        val store = UidKeyedNoteStore()
        val localInsertedId = store.upsertByUid(localNote)
        assertEquals(10L, localInsertedId)

        store.applyMergedSnapshot(mergedSnapshot)
        val persisted = store.allNotes()
        assertEquals(1, persisted.size)
        assertEquals(localInsertedId, persisted.single().id)
        assertEquals("shared-note-uid", persisted.single().uid)
        assertEquals("Updated Title", persisted.single().title)
        assertEquals("Updated Body", persisted.single().contentMarkdown)
    }

    @Test
    fun mergeByUidPreservesBothNotesWhenDistinctUidsShareNumericId() {
        val baseMillis = 1_770_000_000_000L
        val clockA = HybridLogicalClock("dev-a", nowMillis = { baseMillis })
        val clockB = HybridLogicalClock("dev-b", nowMillis = { baseMillis + 10_000L })

        val localNote = validNote().copy(
            id = 1L,
            uid = "uid-local-alpha",
            title = "Local Alpha",
            contentMarkdown = "Created on device A",
            updatedAtMillis = baseMillis
        )
        val remoteNote = validNote().copy(
            id = 1L,
            uid = "uid-remote-beta",
            title = "Remote Beta",
            contentMarkdown = "Created on device B with same local PK 1",
            updatedAtMillis = baseMillis + 10_000L
        )

        val localEntities = NotesSyncCodec.toSyncEntities(NotesSyncSnapshot(notes = listOf(localNote)), clockA)
        val remoteEntities = NotesSyncCodec.toSyncEntities(NotesSyncSnapshot(notes = listOf(remoteNote)), clockB)

        val outcome = SyncMergeEngine.mergeSnapshots(local = localEntities, remote = remoteEntities)
        assertEquals(2, outcome.mergedEntities.size)

        val mergedSnapshot = NotesSyncCodec.fromSyncEntities(outcome.mergedEntities)
        assertEquals(2, mergedSnapshot.notes.size)

        val store = UidKeyedNoteStore()
        val alphaId = store.upsertByUid(localNote)
        assertEquals(1L, alphaId)

        // Must never overwrite "uid-local-alpha" just because remoteNote carries id = 1L.
        store.applyMergedSnapshot(mergedSnapshot)
        val persisted = store.allNotes()
        assertEquals(2, persisted.size)

        val savedAlpha = persisted.first { it.uid == "uid-local-alpha" }
        val savedBeta = persisted.first { it.uid == "uid-remote-beta" }
        assertEquals(alphaId, savedAlpha.id)
        assertEquals("Local Alpha", savedAlpha.title)
        assertNotEquals(savedAlpha.id, savedBeta.id)
        assertEquals("Remote Beta", savedBeta.title)
    }

    @Test
    fun tombstonePropagationKeepsDeletedNoteDeletedAndDoesNotResurrect() {
        val baseMillis = 1_770_000_000_000L
        val clockCreate = HybridLogicalClock("dev-a", nowMillis = { baseMillis })
        val clockDelete = HybridLogicalClock("dev-b", nowMillis = { baseMillis + 120_000L })

        val liveNote = validNote().copy(
            id = 7L,
            uid = "uid-tombstone-target",
            title = "To Delete",
            updatedAtMillis = baseMillis
        )
        val liveEntity = NotesSyncCodec.toSyncEntities(
            NotesSyncSnapshot(notes = listOf(liveNote)),
            clockCreate
        ).single()

        val deleteHlc = clockDelete.tick().toString()
        val tombstonedEntity = liveEntity.copy(
            fields = liveEntity.fields.mapValues { (_, field) ->
                field.copy(hlc = deleteHlc)
            },
            updatedHlc = deleteHlc,
            deleted = true
        )

        val forward = SyncMergeEngine.mergeSnapshots(
            local = listOf(liveEntity),
            remote = listOf(tombstonedEntity),
            nowMillis = baseMillis + 120_000L
        )
        val reverse = SyncMergeEngine.mergeSnapshots(
            local = listOf(tombstonedEntity),
            remote = listOf(liveEntity),
            nowMillis = baseMillis + 120_000L
        )

        assertTrue(forward.mergedEntities.single().deleted)
        assertTrue(reverse.mergedEntities.single().deleted)

        val forwardSnapshot = NotesSyncCodec.fromSyncEntities(forward.mergedEntities)
        val reverseSnapshot = NotesSyncCodec.fromSyncEntities(reverse.mergedEntities)
        assertTrue(forwardSnapshot.notes.isEmpty())
        assertTrue(reverseSnapshot.notes.isEmpty())

        // Applying a strictly newer edit after an older tombstone preserves the newer live note.
        val clockRecreate = HybridLogicalClock("dev-a", nowMillis = { baseMillis + 300_000L })
        val recreatedEntity = NotesSyncCodec.toSyncEntities(
            NotesSyncSnapshot(notes = listOf(liveNote.copy(title = "Recreated", updatedAtMillis = baseMillis + 300_000L))),
            clockRecreate
        ).single()
        val afterRecreate = SyncMergeEngine.mergeSnapshots(
            local = listOf(tombstonedEntity),
            remote = listOf(recreatedEntity),
            nowMillis = baseMillis + 300_000L
        )
        assertFalse(afterRecreate.mergedEntities.single().deleted)
        assertEquals(
            "Recreated",
            NotesSyncCodec.fromSyncEntities(afterRecreate.mergedEntities).notes.single().title
        )
    }

    @Test
    fun hlcStoreContractAdvancesMonotonicallyAcrossTicksAndReceives() {
        val baseMillis = 1_770_000_000_000L
        val store = FakeHlcStore()
        val clock = HybridLogicalClock("notes-dev-a", nowMillis = { baseMillis })

        val first = clock.tick()
        store.save("notes", first)
        val remoteFuture = HlcTimestamp(baseMillis + 50_000L, 7, "notes-dev-b")
        val merged = clock.receive(remoteFuture)
        store.save("notes", merged)

        val loaded = store.load("notes")
        assertNotNull(loaded)
        assertTrue(merged > first)
        assertTrue(merged > remoteFuture)
        assertEquals(merged, loaded)
        assertEquals(loaded, HlcTimestamp.parse(loaded!!.toString()))

        val stale = HlcTimestamp(baseMillis, 0, "notes-dev-old")
        store.save("notes", stale)
        assertEquals(merged, store.load("notes"))
    }

    @Test
    fun notesSyncControllerContainsNoHardcodedOAuthClientIdJargon() {
        val source = readProjectSource(
            "src/main/java/team/pharos/notes/sync/NotesSyncController.kt",
            "app-notes/src/main/java/team/pharos/notes/sync/NotesSyncController.kt"
        )
        assertFalse(
            "NotesSyncController must not expose hardcoded OAuth client ID jargon",
            source.contains("OAuth client ID not configured", ignoreCase = true)
        )
        assertFalse(
            "NotesSyncController must not surface raw OAuth client ID strings in UI state",
            source.contains("OAUTH_MISSING_LABEL = \"OAuth client ID", ignoreCase = true)
        )
        val viewModelSource = readProjectSource(
            "src/main/java/team/pharos/notes/ui/NotesViewModel.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesViewModel.kt"
        )
        assertFalse(
            "NotesViewModel must not expose hardcoded OAuth client ID jargon",
            viewModelSource.contains("OAuth client ID not configured", ignoreCase = true)
        )
    }

    private fun sampleSnapshot(): NotesSyncSnapshot {
        val notebooks = listOf(
            NotebookEntity(
                id = 2L,
                name = "Работа / Projects \"Core\"",
                colorArgb = 0xFF1D4ED8.toInt(),
                isDefault = false,
                createdAtMillis = 1_770_000_010_000L
            ),
            NotebookEntity(
                id = 1L,
                name = "Личные\tзаметки",
                colorArgb = 0xFF9C580C.toInt(),
                isDefault = true,
                createdAtMillis = 1_770_000_000_000L
            )
        )
        val rawLockedPayload = ByteArray(48) { index -> ((index * 37 + 11) and 0xFF).toByte() }
        rawLockedPayload[0] = 0x00
        rawLockedPayload[1] = 0xFF.toByte()
        rawLockedPayload[2] = 0x7F

        val notes = listOf(
            NoteEntity(
                id = 30L,
                uid = "note-trashed-03",
                notebookId = 2L,
                title = "Черновик отчёта",
                contentMarkdown = "Строка 1\nСтрока 2\n- [x] Проверено",
                tagsCsv = "archive,draft",
                colorArgb = 0xFF334155.toInt(),
                isPinned = false,
                isArchived = true,
                isTrashed = true,
                isLocked = false,
                encryptedPayload = null,
                createdAtMillis = 1_770_000_200_000L,
                updatedAtMillis = 1_770_000_300_000L,
                trashedAtMillis = 1_770_000_350_000L
            ),
            NoteEntity(
                id = 10L,
                uid = "note-cyrillic-md-01",
                notebookId = 1L,
                title = "Заметка «Север» — план\tнедели",
                contentMarkdown = "# Заголовок\n\nТекст с **выделением** и `кодом`.\r\n" +
                    "> Цитата: \"один\" и 'два', путь C:\\docs\\notes.md\n\n" +
                    "| Колонка | Значение |\n| --- | --- |\n| α | 42 |\n\n" +
                    "Ссылка: [[Архитектура]]",
                tagsCsv = "план,личное,markdown",
                colorArgb = 0xFF9C580C.toInt(),
                isPinned = true,
                isArchived = false,
                isTrashed = false,
                isLocked = false,
                encryptedPayload = null,
                createdAtMillis = 1_770_000_100_000L,
                updatedAtMillis = 1_770_000_150_000L,
                trashedAtMillis = null
            ),
            NoteEntity(
                id = 20L,
                uid = "note-locked-02",
                notebookId = 2L,
                title = "Закрытая запись",
                contentMarkdown = "",
                tagsCsv = "private",
                colorArgb = 0,
                isPinned = false,
                isArchived = false,
                isTrashed = false,
                isLocked = true,
                encryptedPayload = rawLockedPayload,
                createdAtMillis = 1_770_000_120_000L,
                updatedAtMillis = 1_770_000_180_000L,
                trashedAtMillis = null
            )
        )
        return NotesSyncSnapshot(
            notebooks = notebooks,
            notes = notes
        )
    }

    private fun validNote(): NoteEntity = NoteEntity(
        id = 1L,
        uid = "note-valid-1",
        notebookId = 1L,
        title = "Valid",
        contentMarkdown = "Body",
        createdAtMillis = 1_000L,
        updatedAtMillis = 1_000L
    )

    private fun buildRawHeader(notebookCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(NotesSyncCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII))
        out.write(NotesSyncCodec.VERSION)
        out.write(0x00)
        out.write(intBytes(notebookCount))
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

    private fun assertNoDevJargon(message: String) {
        val forbidden = listOf(
            "OAuth client ID",
            "NullPointerException",
            "IllegalStateException",
            "IllegalArgumentException",
            "stack trace"
        )
        for (token in forbidden) {
            assertFalse(
                "Error message must not contain dev jargon '$token': $message",
                message.contains(token, ignoreCase = true)
            )
        }
    }

    private fun buildEncryptedSnapshot(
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
        val digestHex = SyncSnapshot.computeSha256Hex(unsignedBytes)
        val signedPlain = unsigned.copy(sha256 = digestHex).toJsonBytes()
        return PharosVaultStream.encryptBytes(signedPlain, passphrase.toCharArray())
    }

    private fun readProjectSource(vararg candidates: String): String {
        val file = candidates.map(::File).firstOrNull { it.isFile }
            ?: error("Source file not found in any candidate path: ${candidates.joinToString()}")
        return file.readText(StandardCharsets.UTF_8)
    }

    private class FakeRemoteStorage(
        var blob: ByteArray? = null,
        var uploadResult: Boolean = true
    ) : SyncRemoteStorage {
        override suspend fun downloadLatest(remoteKey: String): ByteArray? = blob?.copyOf()

        override suspend fun upload(remoteKey: String, encryptedBytes: ByteArray): Boolean {
            if (!uploadResult) return false
            blob = encryptedBytes.copyOf()
            return true
        }
    }

    private class FakeHlcStore : HlcStore {
        private val stored = LinkedHashMap<String, HlcTimestamp>()
        var saveCalls: Int = 0

        override fun load(appId: String): HlcTimestamp? = stored[appId]

        override fun save(appId: String, timestamp: HlcTimestamp) {
            saveCalls++
            val existing = stored[appId]
            if (existing == null || timestamp > existing) {
                stored[appId] = timestamp
            }
        }
    }

    /**
     * Pure-JVM mirror of the PK-collision-safe `uid`-based upsert contract:
     * existing rows keep their local PK, and unseen `uid`s always allocate a fresh PK
     * instead of adopting a remote numeric `id` that could overwrite another local note.
     */
    private class UidKeyedNoteStore {
        private val byId = LinkedHashMap<Long, NoteEntity>()
        private val idByUid = LinkedHashMap<String, Long>()
        private var nextId = 1L

        fun upsertByUid(note: NoteEntity): Long {
            val existingId = idByUid[note.uid]
            val targetId = when {
                existingId != null -> existingId
                note.id > 0L && !byId.containsKey(note.id) -> {
                    nextId = maxOf(nextId, note.id + 1L)
                    note.id
                }
                else -> {
                    while (byId.containsKey(nextId)) nextId++
                    nextId++
                }
            }
            val stored = note.copy(id = targetId, encryptedPayload = note.encryptedPayload?.copyOf())
            byId[targetId] = stored
            idByUid[stored.uid] = targetId
            return targetId
        }

        fun applyMergedSnapshot(snapshot: NotesSyncSnapshot) {
            for (note in snapshot.notes) {
                val existing = idByUid[note.uid]?.let(byId::get)
                if (existing != null && existing.updatedAtMillis > note.updatedAtMillis) {
                    continue
                }
                val resolvedId = existing?.id ?: 0L
                upsertByUid(note.copy(id = resolvedId))
            }
        }

        fun allNotes(): List<NoteEntity> = byId.values.toList()
    }
}
