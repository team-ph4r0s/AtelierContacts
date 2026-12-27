package team.pharos.dialer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.EncryptedRecordingStore
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule
import team.pharos.dialer.telecom.BlocklistMatcher

class DialerWave5HardeningTest {

    @Test
    fun legalConsent_blocksStartAndForcesAutoRecordOffWhenUnacknowledged() {
        val unconsented = RecordingConfig(
            autoRecordMode = AutoRecordMode.ALL_CALLS,
            legalConsentAcknowledged = false
        )
        assertFalse(CallRecordingManager.canStartRecording(unconsented))

        for (mode in AutoRecordMode.entries) {
            val sanitized = CallRecordingManager.enforceLegalConsent(
                RecordingConfig(autoRecordMode = mode, legalConsentAcknowledged = false)
            )
            assertEquals(
                "Expected OFF for unconsented mode $mode",
                AutoRecordMode.OFF,
                sanitized.autoRecordMode
            )
        }

        val consented = RecordingConfig(
            autoRecordMode = AutoRecordMode.UNKNOWN_ONLY,
            legalConsentAcknowledged = true
        )
        assertTrue(CallRecordingManager.canStartRecording(consented))
        assertEquals(
            AutoRecordMode.UNKNOWN_ONLY,
            CallRecordingManager.enforceLegalConsent(consented).autoRecordMode
        )
    }

    @Test
    fun blocklistMatcher_exemptsEmergencyNumbersEvenUnderBroadRules() {
        val broadBlockRules = listOf(
            BlockRule(id = 1L, pattern = "112", matchType = BlockMatchType.EXACT),
            BlockRule(id = 2L, pattern = "911", matchType = BlockMatchType.EXACT),
            BlockRule(id = 3L, pattern = "1", matchType = BlockMatchType.PREFIX),
            BlockRule(id = 4L, pattern = "9", matchType = BlockMatchType.PREFIX),
            BlockRule(id = 5L, pattern = "*", matchType = BlockMatchType.MASK),
            BlockRule(id = 6L, pattern = "???", matchType = BlockMatchType.MASK)
        )
        val emergencySamples = listOf("112", "911", "101", "102", "103", "104", "999", "000", "110", "119", "9-1-1")
        for (number in emergencySamples) {
            assertTrue("Expected emergency detection for $number", BlocklistMatcher.isEmergencyNumber(number))
            val decision = BlocklistMatcher.evaluate(number, broadBlockRules, blockHiddenNumbers = true)
            assertFalse("Emergency number $number must never be blocked", decision.blocked)
            assertEquals("emergency", decision.reason)
        }

        assertFalse(BlocklistMatcher.isEmergencyNumber("+79991120000"))
        assertTrue(BlocklistMatcher.matchesEmergencyNumber("1*", BlockMatchType.MASK))
        assertTrue(BlocklistMatcher.matchesEmergencyNumber("9??", BlockMatchType.MASK))
        assertTrue(BlocklistMatcher.matchesEmergencyNumber("11", BlockMatchType.PREFIX))
        assertFalse(BlocklistMatcher.matchesEmergencyNumber("+79991234567", BlockMatchType.EXACT))
    }

    @Test
    fun orphanedTempSweepAndSharedCopyCleanup_zeroWipeAndDeleteTargetFilesOnly() {
        val tempRoot = createTempDir(prefix = "pharos_dialer_w5_")
        try {
            val recTmp = File(tempRoot, "rec_tmp").apply { mkdirs() }
            val activeFile = File(recTmp, "rec_active.m4a").apply { writeBytes(ByteArray(128) { 0x5A }) }
            val orphanFile = File(recTmp, "rec_orphan.m4a").apply { writeBytes(ByteArray(256) { 0x7B }) }

            CallRecordingManager.sweepDirectoryFiles(
                dir = recTmp,
                excludedCanonicalPath = activeFile.canonicalPath
            )
            assertTrue("Active recording temp file must remain", activeFile.exists())
            assertFalse("Orphaned temp file must be removed", orphanFile.exists())

            val sharedDir = File(tempRoot, "shared").apply { mkdirs() }
            val targetShareM4a = File(sharedDir, "pharos_recording_42.m4a").apply { writeBytes(ByteArray(64) { 1 }) }
            val targetShareWav = File(sharedDir, "pharos_recording_42.wav").apply { writeBytes(ByteArray(64) { 2 }) }
            val otherShare = File(sharedDir, "pharos_recording_420.m4a").apply { writeBytes(ByteArray(64) { 3 }) }

            EncryptedRecordingStore.wipeSharedCopiesForRecording(sharedDir, recordingId = 42L)
            assertFalse(targetShareM4a.exists())
            assertFalse(targetShareWav.exists())
            assertTrue("Prefix boundary must preserve recording 420", otherShare.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun sweepDirectoryFiles_respectsSharedCacheMaxAgeBoundariesAndNonFiles() {
        val tempRoot = createTempDir(prefix = "pharos_dialer_w8_")
        try {
            val sharedDir = File(tempRoot, "shared").apply { mkdirs() }
            val nowMs = 1_700_000_000_000L
            val maxAgeMs = CallRecordingManager.SHARED_CLEANUP_AGE_MS
            assertEquals(300_000L, maxAgeMs)

            val freshFile = File(sharedDir, "pharos_recording_1.m4a").apply {
                writeBytes(ByteArray(32) { 1 })
                setLastModified(nowMs - maxAgeMs + 1_000L)
            }
            val exactBoundaryFile = File(sharedDir, "pharos_recording_2.m4a").apply {
                writeBytes(ByteArray(32) { 2 })
                setLastModified(nowMs - maxAgeMs)
            }
            val expiredFile = File(sharedDir, "pharos_recording_3.m4a").apply {
                writeBytes(ByteArray(32) { 3 })
                setLastModified(nowMs - maxAgeMs - 1_000L)
            }
            val futureFile = File(sharedDir, "pharos_recording_4.m4a").apply {
                writeBytes(ByteArray(32) { 4 })
                setLastModified(nowMs + 60_000L)
            }
            val excludedExpiredFile = File(sharedDir, "pharos_recording_5.m4a").apply {
                writeBytes(ByteArray(32) { 5 })
                setLastModified(nowMs - maxAgeMs - 60_000L)
            }
            val nestedDir = File(sharedDir, "nested").apply {
                mkdirs()
                setLastModified(nowMs - maxAgeMs - 60_000L)
            }

            CallRecordingManager.sweepDirectoryFiles(
                dir = sharedDir,
                excludedCanonicalPath = excludedExpiredFile.canonicalPath,
                maxAgeMs = maxAgeMs,
                nowMillis = nowMs
            )

            assertTrue("File newer than maxAgeMs must remain", freshFile.exists())
            assertFalse("File at exact maxAgeMs boundary must be wiped", exactBoundaryFile.exists())
            assertFalse("Expired file must be wiped", expiredFile.exists())
            assertTrue("Future-dated file under clock skew must remain", futureFile.exists())
            assertTrue("Excluded canonical path must remain even when expired", excludedExpiredFile.exists())
            assertTrue("Subdirectories must be skipped", nestedDir.exists())

            CallRecordingManager.sweepDirectoryFiles(
                dir = File(tempRoot, "missing"),
                excludedCanonicalPath = null,
                maxAgeMs = maxAgeMs,
                nowMillis = nowMs
            )
            CallRecordingManager.sweepDirectoryFiles(
                dir = freshFile,
                excludedCanonicalPath = null,
                maxAgeMs = maxAgeMs,
                nowMillis = nowMs
            )
            assertTrue("Passing a regular file as dir must be a safe no-op", freshFile.exists())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun recordingConfig_defaultsFailClosedAndEnforceLegalConsentPreservesOtherFields() {
        val defaultConfig = RecordingConfig()
        assertFalse(defaultConfig.legalConsentAcknowledged)
        assertEquals(AutoRecordMode.OFF, defaultConfig.autoRecordMode)
        assertFalse(CallRecordingManager.canStartRecording(defaultConfig))

        val unconsented = RecordingConfig(
            autoRecordMode = AutoRecordMode.ALL_CALLS,
            speakerphoneAssist = true,
            playComplianceTone = true,
            retentionDays = 90,
            legalConsentAcknowledged = false
        )
        val sanitized = CallRecordingManager.enforceLegalConsent(unconsented)
        assertEquals(AutoRecordMode.OFF, sanitized.autoRecordMode)
        assertFalse(sanitized.legalConsentAcknowledged)
        assertTrue(sanitized.speakerphoneAssist)
        assertTrue(sanitized.playComplianceTone)
        assertEquals(90, sanitized.retentionDays)
        assertEquals(sanitized, CallRecordingManager.enforceLegalConsent(sanitized))
    }
}
