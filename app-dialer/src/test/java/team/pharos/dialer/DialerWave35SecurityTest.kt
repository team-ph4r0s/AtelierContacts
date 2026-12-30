package team.pharos.dialer

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.dialer.data.DialerSyncController
import team.pharos.dialer.recording.CallRecordingForegroundService
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.EncryptedRecordingStore

class DialerWave35SecurityTest {

    @Test
    fun callRecordingForegroundService_sanitizesCallLabelAndRedactsLockScreenPublicVersion() {
        assertNull(CallRecordingForegroundService.sanitizeCallLabel(null))
        assertNull(CallRecordingForegroundService.sanitizeCallLabel("   \n\t\u202E\uFEFF "))
        assertEquals(
            "Alice +79991234567",
            CallRecordingForegroundService.sanitizeCallLabel(" \u202EAlice\r\n +79991234567\u200B ")
        )

        val capped = CallRecordingForegroundService.sanitizeCallLabel("A".repeat(120))
        assertEquals(80, capped?.length)

        val surrogateBoundary = "A".repeat(79) + "\uD835\uDC00Z"
        val safeCapped = CallRecordingForegroundService.sanitizeCallLabel(surrogateBoundary)
        assertEquals(79, safeCapped?.length)
        assertFalse(Character.isHighSurrogate(safeCapped!!.last()))

        val serviceSource = resolveDialerSource("recording/CallRecordingForegroundService.kt")
            .readText(Charsets.UTF_8)
        assertTrue(
            "CallRecordingForegroundService must set VISIBILITY_PRIVATE",
            serviceSource.contains("NotificationCompat.VISIBILITY_PRIVATE")
        )
        assertTrue(
            "buildRecordingNotification must attach redacted setPublicVersion",
            serviceSource.contains(".setPublicVersion(buildPublicRedactedNotification(isSealing = false))")
        )
        assertTrue(
            "buildSealingNotification must attach redacted setPublicVersion",
            serviceSource.contains(".setPublicVersion(buildPublicRedactedNotification(isSealing = true))")
        )

        val publicFnStart = serviceSource.indexOf("private fun buildPublicRedactedNotification(")
        assertTrue("buildPublicRedactedNotification missing", publicFnStart >= 0)
        val publicFnEnd = serviceSource.indexOf("private fun buildContentPendingIntent(", publicFnStart)
        assertTrue("buildPublicRedactedNotification boundary missing", publicFnEnd > publicFnStart)
        val publicFnBody = serviceSource.substring(publicFnStart, publicFnEnd)
        assertFalse(
            "Redacted public lock-screen notification must never reference currentCallLabel",
            publicFnBody.contains("currentCallLabel")
        )
        assertFalse(
            "Redacted public lock-screen notification must not expose action buttons",
            publicFnBody.contains("addAction(")
        )
    }

    @Test
    fun vaultExportTempSweepAndSymlinkSafeWipe_cleanOrphanedTempWithoutFollowingSymlinks() {
        assertEquals("vault_export_tmp", EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME)

        val managerSource = resolveDialerSource("recording/CallRecordingManager.kt")
            .readText(Charsets.UTF_8)
        assertTrue(
            "CallRecordingManager.sweepOrphanedTempFiles must sweep VAULT_EXPORT_TEMP_DIR_NAME",
            managerSource.contains("EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME")
        )

        val recordingsScreenSource = resolveDialerSource("ui/RecordingsScreen.kt")
            .readText(Charsets.UTF_8)
        assertTrue(
            "RecordingsScreen must share EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME",
            recordingsScreenSource.contains("EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME")
        )

        val tempRoot = Files.createTempDirectory("pharos_dialer_w35_").toFile()
        try {
            val exportTmp = File(tempRoot, EncryptedRecordingStore.VAULT_EXPORT_TEMP_DIR_NAME).apply { mkdirs() }
            val orphanAudio = File(exportTmp, "orphan.m4a").apply { writeBytes(ByteArray(128) { 0x3C }) }
            val orphanZip = File(exportTmp, "export_123.zip").apply { writeBytes(ByteArray(256) { 0x5A }) }

            assertFalse(EncryptedRecordingStore.isSymbolicLinkSafe(orphanAudio))

            CallRecordingManager.sweepDirectoryFiles(
                dir = exportTmp,
                excludedCanonicalPath = null
            )
            assertFalse("Orphaned decrypted export audio must be wiped", orphanAudio.exists())
            assertFalse("Orphaned unencrypted export zip must be wiped", orphanZip.exists())

            val outsideTarget = File(tempRoot, "protected_target.dat")
            val originalBytes = "do-not-overwrite-via-symlink".toByteArray(Charsets.UTF_8)
            outsideTarget.writeBytes(originalBytes)

            val symlinkFile = File(exportTmp, "escape_link.m4a")
            val createdSymlink = runCatching {
                Files.createSymbolicLink(symlinkFile.toPath(), outsideTarget.toPath())
                true
            }.getOrDefault(false)

            if (createdSymlink) {
                assertTrue(EncryptedRecordingStore.isSymbolicLinkSafe(symlinkFile))
                CallRecordingManager.sweepDirectoryFiles(
                    dir = exportTmp,
                    excludedCanonicalPath = null
                )
                assertFalse("Symlink entry inside temp dir must be removed", Files.exists(symlinkFile.toPath()))
                assertFalse("Symlink must not remain", Files.isSymbolicLink(symlinkFile.toPath()))
                assertTrue("External target must remain intact", outsideTarget.exists())
                assertArrayEquals(
                    "Wiping a symlink must never zero-overwrite the target file",
                    originalBytes,
                    outsideTarget.readBytes()
                )
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun dialerSyncController_rejectsSensitiveOrTechnicalUnknownFailures() {
        val leakedInputs = listOf(
            "",
            "   ",
            "https://sync.example.org/upload?access_token=secret123",
            "Authorization failed: Bearer eyJhbGciOiJIUzI1NiJ9",
            "Failed reading /data/user/0/team.pharos.dialer/files/recordings/a.phrec",
            "android.database.sqlite.SQLiteException: near syntax error",
            "Failure at team.pharos.dialer.DialerSyncController(DialerSyncController.kt:42)",
            "password=top-secret-passphrase",
            "OAuth token expired in SAF bridge"
        )
        for (raw in leakedInputs) {
            val en = DialerSyncController.sanitizeUnknownFailureMessage(raw, isRussian = false)
            val ru = DialerSyncController.sanitizeUnknownFailureMessage(raw, isRussian = true)
            assertEquals("Expected generic EN fallback for: $raw", "Sync didn't finish. Please try again.", en)
            assertEquals(
                "Expected generic RU fallback for: $raw",
                "Не удалось завершить синхронизацию. Попробуйте снова.",
                ru
            )
        }

        assertEquals(
            "Please try again in a moment.",
            DialerSyncController.sanitizeUnknownFailureMessage("Please try again in a moment.", isRussian = false)
        )
    }

    @Test
    fun passphraseDialogs_enforcePrivacyShieldOnSeparateDialogWindows() {
        val navSource = resolveDialerSource("ui/PharosDialerNav.kt").readText(Charsets.UTF_8)
        val syncDialogStart = navSource.indexOf("private fun SyncPassphraseDialog(")
        assertTrue("SyncPassphraseDialog missing", syncDialogStart >= 0)
        val syncDialogEnd = navSource.indexOf("fun openSms(", syncDialogStart)
        assertTrue("SyncPassphraseDialog boundary missing", syncDialogEnd > syncDialogStart)
        assertTrue(
            "SyncPassphraseDialog must apply PharosPrivacyShield(enabled = true)",
            navSource.substring(syncDialogStart, syncDialogEnd).contains("PharosPrivacyShield(enabled = true)")
        )

        val recSource = resolveDialerSource("ui/RecordingsScreen.kt").readText(Charsets.UTF_8)
        val vaultDialogStart = recSource.indexOf("private fun RecordingVaultPassphraseDialog(")
        assertTrue("RecordingVaultPassphraseDialog missing", vaultDialogStart >= 0)
        assertTrue(
            "RecordingVaultPassphraseDialog must apply PharosPrivacyShield(enabled = true)",
            recSource.substring(vaultDialogStart, minOf(recSource.length, vaultDialogStart + 3500))
                .contains("PharosPrivacyShield(enabled = true)")
        )
    }

    private fun resolveDialerSource(relPath: String): File =
        listOf(
            File("src/main/java/team/pharos/dialer/$relPath"),
            File("app-dialer/src/main/java/team/pharos/dialer/$relPath")
        ).firstOrNull(File::isFile)
            ?: error("Could not locate dialer source: $relPath")
}
