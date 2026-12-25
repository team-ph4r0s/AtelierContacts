package team.pharos.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.merge.SyncMergeEngine
import team.pharos.sync.model.ConflictResolution
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFieldValue

class SyncMergeEngineTest {
    private fun hlc(millis: Long, counter: Int, nodeId: String): String {
        return HlcTimestamp(millis, counter, nodeId).toString()
    }

    @Test
    fun nonOverlappingFieldEditsAutoMergeWithoutConflict() {
        val baseTime = 1_700_000_000_000L
        val local = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = mapOf(
                    "phone" to SyncFieldValue("+79991112233", hlc(baseTime + 1_000, 0, "device-a"))
                ),
                updatedHlc = hlc(baseTime + 1_000, 0, "device-a")
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = mapOf(
                    "note" to SyncFieldValue("Met at conference", hlc(baseTime + 2_000, 0, "device-b"))
                ),
                updatedHlc = hlc(baseTime + 2_000, 0, "device-b")
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local, remote)

        assertTrue(outcome.conflicts.isEmpty())
        assertEquals(2, outcome.autoMergedCount)
        assertEquals(1, outcome.mergedEntities.size)
        val merged = outcome.mergedEntities.single()
        assertEquals("+79991112233", merged.fields["phone"]?.value)
        assertEquals("Met at conference", merged.fields["note"]?.value)
        assertEquals(hlc(baseTime + 2_000, 0, "device-b"), merged.updatedHlc)
    }

    @Test
    fun identicalValuesDeduplicateWithoutConflict() {
        val baseTime = 1_700_000_000_000L
        val local = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = mapOf(
                    "name" to SyncFieldValue("Elena", hlc(baseTime + 1_000, 0, "device-a"))
                ),
                updatedHlc = hlc(baseTime + 1_000, 0, "device-a")
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = mapOf(
                    "name" to SyncFieldValue("Elena", hlc(baseTime + 1_500, 0, "device-b"))
                ),
                updatedHlc = hlc(baseTime + 1_500, 0, "device-b")
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local, remote)

        assertTrue(outcome.conflicts.isEmpty())
        assertEquals(1, outcome.autoMergedCount)
        assertEquals("Elena", outcome.mergedEntities.single().fields["name"]?.value)
        assertEquals(hlc(baseTime + 1_500, 0, "device-b"), outcome.mergedEntities.single().fields["name"]?.hlc)
    }

    @Test
    fun concurrentSameFieldEditsEmitConflictWithDeterministicLwwWinner() {
        val baseTime = 1_700_000_000_000L
        val detectedAt = baseTime + 90_000L
        val local = listOf(
            SyncEntity(
                entityId = "contact-42",
                entityType = "contact",
                fields = mapOf(
                    "email" to SyncFieldValue("local@example.org", hlc(baseTime + 5_000, 0, "device-a"))
                ),
                updatedHlc = hlc(baseTime + 5_000, 0, "device-a")
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "contact-42",
                entityType = "contact",
                fields = mapOf(
                    "email" to SyncFieldValue("remote@example.org", hlc(baseTime + 12_000, 0, "device-b"))
                ),
                updatedHlc = hlc(baseTime + 12_000, 0, "device-b")
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(
            local = local,
            remote = remote,
            concurrentWindowMillis = 60_000L,
            nowMillis = detectedAt
        )

        assertEquals(1, outcome.conflicts.size)
        val conflict = outcome.conflicts.single()
        assertEquals("contact-42", conflict.entityId)
        assertEquals("email", conflict.fieldName)
        assertEquals("local@example.org", conflict.localValue.value)
        assertEquals("remote@example.org", conflict.remoteValue.value)
        assertEquals(detectedAt, conflict.detectedAtMillis)
        assertEquals("remote@example.org", outcome.mergedEntities.single().fields["email"]?.value)
    }

    @Test
    fun sequentialSameFieldEditsOutsideWindowAutoMergeWithoutConflict() {
        val baseTime = 1_700_000_000_000L
        val local = listOf(
            SyncEntity(
                entityId = "contact-9",
                entityType = "contact",
                fields = mapOf(
                    "email" to SyncFieldValue("old@example.org", hlc(baseTime, 0, "device-a"))
                ),
                updatedHlc = hlc(baseTime, 0, "device-a")
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "contact-9",
                entityType = "contact",
                fields = mapOf(
                    "email" to SyncFieldValue("new@example.org", hlc(baseTime + 120_000L, 0, "device-b"))
                ),
                updatedHlc = hlc(baseTime + 120_000L, 0, "device-b")
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local, remote, concurrentWindowMillis = 60_000L)

        assertTrue(outcome.conflicts.isEmpty())
        assertEquals(1, outcome.autoMergedCount)
        assertEquals("new@example.org", outcome.mergedEntities.single().fields["email"]?.value)
    }

    @Test
    fun mergeIsCommutativeEvenOnEqualHlcTieBreak() {
        val baseTime = 1_700_000_000_000L
        val sharedHlc = hlc(baseTime + 5_000, 1, "device-a")
        val a = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = mapOf(
                    "name" to SyncFieldValue("Alpha", sharedHlc),
                    "phone" to SyncFieldValue("+70001112233", hlc(baseTime + 1_000, 0, "device-a"))
                ),
                updatedHlc = sharedHlc
            ),
            SyncEntity(
                entityId = "contact-2",
                entityType = "contact",
                fields = mapOf("title" to SyncFieldValue("Lead", hlc(baseTime + 2_000, 0, "device-a"))),
                updatedHlc = hlc(baseTime + 2_000, 0, "device-a")
            )
        )
        val b = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = mapOf(
                    "name" to SyncFieldValue("Beta", sharedHlc),
                    "note" to SyncFieldValue("VIP", hlc(baseTime + 3_000, 0, "device-b"))
                ),
                updatedHlc = sharedHlc
            )
        )

        val ab = SyncMergeEngine.mergeSnapshots(a, b, nowMillis = baseTime)
        val ba = SyncMergeEngine.mergeSnapshots(b, a, nowMillis = baseTime)

        assertEquals(ab.mergedEntities, ba.mergedEntities)
        assertEquals(ab.autoMergedCount, ba.autoMergedCount)
        assertEquals("Beta", ab.mergedEntities.first().fields["name"]?.value)
    }

    @Test
    fun mergeIsAssociative() {
        val baseTime = 1_700_000_000_000L
        val a = listOf(
            SyncEntity(
                entityId = "note-1",
                entityType = "note",
                fields = mapOf("body" to SyncFieldValue("v1", hlc(baseTime + 1_000, 0, "node-a"))),
                updatedHlc = hlc(baseTime + 1_000, 0, "node-a")
            )
        )
        val b = listOf(
            SyncEntity(
                entityId = "note-1",
                entityType = "note",
                fields = mapOf(
                    "body" to SyncFieldValue("v2", hlc(baseTime + 2_000, 0, "node-b")),
                    "tag" to SyncFieldValue("work", hlc(baseTime + 2_500, 0, "node-b"))
                ),
                updatedHlc = hlc(baseTime + 2_500, 0, "node-b")
            )
        )
        val c = listOf(
            SyncEntity(
                entityId = "note-1",
                entityType = "note",
                fields = mapOf("body" to SyncFieldValue("v3", hlc(baseTime + 3_000, 0, "node-c"))),
                updatedHlc = hlc(baseTime + 3_000, 0, "node-c")
            )
        )

        val abThenC = SyncMergeEngine.mergeSnapshots(
            SyncMergeEngine.mergeSnapshots(a, b).mergedEntities,
            c
        ).mergedEntities
        val aThenBc = SyncMergeEngine.mergeSnapshots(
            a,
            SyncMergeEngine.mergeSnapshots(b, c).mergedEntities
        ).mergedEntities

        assertEquals(abThenC, aThenBc)
    }

    @Test
    fun mergeIsIdempotent() {
        val baseTime = 1_700_000_000_000L
        val snapshot = listOf(
            SyncEntity(
                entityId = "contact-1",
                entityType = "contact",
                fields = sortedMapOf(
                    "name" to SyncFieldValue("Ivan", hlc(baseTime, 0, "device-a")),
                    "phone" to SyncFieldValue("+79990000001", hlc(baseTime + 100, 1, "device-a"))
                ),
                updatedHlc = hlc(baseTime + 100, 1, "device-a"),
                deleted = false
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(snapshot, snapshot)

        assertEquals(snapshot, outcome.mergedEntities)
        assertTrue(outcome.conflicts.isEmpty())
        assertEquals(0, outcome.autoMergedCount)
    }

    @Test
    fun tombstonePropagatesCleanlyWhenDeletionIsLaterOutsideWindow() {
        val baseTime = 1_700_000_000_000L
        val local = listOf(
            SyncEntity(
                entityId = "contact-7",
                entityType = "contact",
                fields = mapOf("name" to SyncFieldValue("Alex", hlc(baseTime, 0, "device-a"))),
                updatedHlc = hlc(baseTime, 0, "device-a"),
                deleted = false
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "contact-7",
                entityType = "contact",
                fields = mapOf("name" to SyncFieldValue("Alex", hlc(baseTime, 0, "device-a"))),
                updatedHlc = hlc(baseTime + 180_000L, 0, "device-b"),
                deleted = true
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local, remote, concurrentWindowMillis = 60_000L)

        assertTrue(outcome.conflicts.isEmpty())
        assertTrue(outcome.mergedEntities.single().deleted)
        assertEquals(hlc(baseTime + 180_000L, 0, "device-b"), outcome.mergedEntities.single().updatedHlc)
    }

    @Test
    fun concurrentEditVersusDeleteEmitsConflictAndPreservesFields() {
        val baseTime = 1_700_000_000_000L
        val local = listOf(
            SyncEntity(
                entityId = "contact-8",
                entityType = "contact",
                fields = mapOf("phone" to SyncFieldValue("+79995554433", hlc(baseTime + 4_000, 0, "device-a"))),
                updatedHlc = hlc(baseTime + 4_000, 0, "device-a"),
                deleted = false
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "contact-8",
                entityType = "contact",
                fields = emptyMap(),
                updatedHlc = hlc(baseTime + 10_000, 0, "device-b"),
                deleted = true
            )
        )

        val outcome = SyncMergeEngine.mergeSnapshots(local, remote, concurrentWindowMillis = 60_000L)

        assertEquals(1, outcome.conflicts.size)
        val conflict = outcome.conflicts.single()
        assertEquals(SyncMergeEngine.ENTITY_TOMBSTONE_FIELD, conflict.fieldName)
        assertFalse(conflict.localValue.deleted)
        assertTrue(conflict.remoteValue.deleted)
        assertEquals("+79995554433", outcome.mergedEntities.single().fields["phone"]?.value)
        assertTrue(outcome.mergedEntities.single().deleted)

        val restored = SyncMergeEngine.resolveConflict(
            entity = outcome.mergedEntities.single(),
            conflict = conflict,
            resolution = ConflictResolution.KEEP_LOCAL,
            resolutionHlc = hlc(baseTime + 20_000, 0, "device-a")
        )
        assertFalse(restored.deleted)
        assertEquals("+79995554433", restored.fields["phone"]?.value)
    }

    @Test
    fun resolveConflictSupportsAllThreeResolutionModes() {
        val baseTime = 1_700_000_000_000L
        val local = listOf(
            SyncEntity(
                entityId = "note-5",
                entityType = "note",
                fields = mapOf("title" to SyncFieldValue("Local Title", hlc(baseTime + 1_000, 0, "device-a"))),
                updatedHlc = hlc(baseTime + 1_000, 0, "device-a")
            )
        )
        val remote = listOf(
            SyncEntity(
                entityId = "note-5",
                entityType = "note",
                fields = mapOf("title" to SyncFieldValue("Remote Title", hlc(baseTime + 2_000, 0, "device-b"))),
                updatedHlc = hlc(baseTime + 2_000, 0, "device-b")
            )
        )
        val outcome = SyncMergeEngine.mergeSnapshots(local, remote)
        val entity = outcome.mergedEntities.single()
        val conflict = outcome.conflicts.single()
        val resolutionHlc = hlc(baseTime + 30_000, 0, "device-a")

        val keptLocal = SyncMergeEngine.resolveConflict(
            entity = entity,
            conflict = conflict,
            resolution = ConflictResolution.KEEP_LOCAL,
            resolutionHlc = resolutionHlc
        )
        assertEquals("Local Title", keptLocal.fields["title"]?.value)
        assertEquals(resolutionHlc, keptLocal.fields["title"]?.hlc)
        assertEquals(resolutionHlc, keptLocal.updatedHlc)

        val keptRemote = SyncMergeEngine.resolveConflict(
            entity = entity,
            conflict = conflict,
            resolution = ConflictResolution.KEEP_REMOTE,
            resolutionHlc = resolutionHlc
        )
        assertEquals("Remote Title", keptRemote.fields["title"]?.value)
        assertEquals(resolutionHlc, keptRemote.fields["title"]?.hlc)
        assertEquals(resolutionHlc, keptRemote.updatedHlc)

        val mergedCustom = SyncMergeEngine.resolveConflict(
            entity = entity,
            conflict = conflict,
            resolution = ConflictResolution.MERGE_CUSTOM,
            resolutionHlc = resolutionHlc,
            customValue = "Combined Title"
        )
        assertEquals("Combined Title", mergedCustom.fields["title"]?.value)
        assertEquals(resolutionHlc, mergedCustom.fields["title"]?.hlc)
        assertFalse(mergedCustom.fields["title"]!!.deleted)
        assertEquals(resolutionHlc, mergedCustom.updatedHlc)
    }
}
