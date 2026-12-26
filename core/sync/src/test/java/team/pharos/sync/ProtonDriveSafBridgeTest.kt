package team.pharos.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.providers.ProtonDriveSafBridge

class ProtonDriveSafBridgeTest {

    @Test
    fun mapRemoteKeyToSafFileNameFlattensNestedKeysDeterministically() {
        assertEquals(
            "pharos-sync__pharos-contacts__snapshot.phvault",
            ProtonDriveSafBridge.mapRemoteKeyToSafFileName(
                "pharos-sync/pharos-contacts/snapshot.phvault"
            )
        )
        assertEquals(
            "snapshot.phvault",
            ProtonDriveSafBridge.mapRemoteKeyToSafFileName("snapshot.phvault")
        )
    }

    @Test
    fun mapRemoteKeyToSafFileNameRejectsTraversalEmptyAndDelimiterCollisions() {
        val invalidKeys = listOf(
            "",
            "   ",
            ".",
            "..",
            "../snapshot.phvault",
            "pharos-sync/../snapshot.phvault",
            "pharos-sync/./snapshot.phvault",
            "/pharos-sync/snapshot.phvault",
            "pharos-sync/snapshot.phvault/",
            "pharos-sync//snapshot.phvault",
            "pharos-sync\\snapshot.phvault",
            "pharos-sync/sub__name/snapshot.phvault",
            "pharos__sync/snapshot.phvault",
            "snapshot__v2.phvault",
            "pharos-sync/snapshot.phvault?a=1",
            "pharos-sync/snapshot.phvault#frag",
            "pharos-sync:contacts/snapshot.phvault",
            "pharos-sync/snap shot.phvault",
            "pharos-sync/%2f/snapshot.phvault",
            "pharos-sync/%5c/snapshot.phvault",
            "%2e%2e/snapshot.phvault",
            "pharos-sync/snap\u0000shot.phvault"
        )

        for (badKey in invalidKeys) {
            try {
                ProtonDriveSafBridge.mapRemoteKeyToSafFileName(badKey)
                fail("Expected IllegalArgumentException for SAF key '$badKey'")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun mapRemoteKeyToSafFileNameRejectsMappedNameOverMaxLength() {
        val longKey = "${"a".repeat(130)}/${"b".repeat(130)}"
        try {
            ProtonDriveSafBridge.mapRemoteKeyToSafFileName(longKey)
            fail("Expected IllegalArgumentException for mapped SAF filename > 255 chars")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun selectNewestMatchingPicksMostRecentlyModifiedDuplicate() {
        data class Candidate(val id: String, val name: String, val modified: Long)

        val target = "pharos-sync__pharos-contacts__snapshot.phvault"
        val entries = listOf(
            Candidate(id = "old", name = target, modified = 1_000L),
            Candidate(id = "other", name = "unrelated.phvault", modified = 9_999L),
            Candidate(id = "newest", name = target, modified = 3_500L),
            Candidate(id = "middle", name = target, modified = 2_000L)
        )

        val picked = ProtonDriveSafBridge.selectNewestMatching(
            entries = entries,
            displayName = target,
            nameOf = Candidate::name,
            lastModifiedOf = Candidate::modified
        )
        assertEquals("newest", picked?.id)

        val missing = ProtonDriveSafBridge.selectNewestMatching(
            entries = entries,
            displayName = "missing.phvault",
            nameOf = Candidate::name,
            lastModifiedOf = Candidate::modified
        )
        assertNull(missing)
    }
}
