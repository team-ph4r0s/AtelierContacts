package team.pharos.messages

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.messages.sync.MessagesSyncController
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult

class MessagesWave35SecurityTest {

    @Test
    fun messagesViewModel_preflightChecksArcaBeforeStagingUntrustedAttachmentBytes() {
        val vmSource = resolveMessagesSource("ui/MessagesViewModel.kt").readText(Charsets.UTF_8)
        val fnStart = vmSource.indexOf("private suspend fun openAttachmentViaArcaInternal(")
        assertTrue("openAttachmentViaArcaInternal missing in MessagesViewModel.kt", fnStart >= 0)
        val fnEnd = vmSource.indexOf("private suspend fun inspectAttachmentInGuestSandboxInternal(", fnStart)
        assertTrue("openAttachmentViaArcaInternal end boundary missing", fnEnd > fnStart)
        val fnBody = vmSource.substring(fnStart, fnEnd)

        val inspectIdx = fnBody.indexOf("ArcaSafeOpener.inspectArca(")
        val stageIdx = fnBody.indexOf("repository.stageMmsAttachmentForHandoff(")
        val openIdx = fnBody.indexOf("ArcaSafeOpener.openInArca(")

        assertTrue("Arca preflight check missing", inspectIdx >= 0)
        assertTrue("MMS handoff staging missing", stageIdx >= 0)
        assertTrue("ArcaSafeOpener.openInArca missing", openIdx >= 0)
        assertTrue(
            "ArcaSafeOpener.inspectArca must run BEFORE staging untrusted attachment bytes to disk",
            inspectIdx < stageIdx
        )
        assertTrue(
            "ArcaSafeOpener.openInArca must still execute after staging for TOCTOU-safe verification",
            stageIdx < openIdx
        )
    }

    @Test
    fun messagesSyncController_redactsSensitiveDetailsInUnknownFailureAndSkippedReasons() {
        val sensitiveInputs = listOf(
            "https://sync.example/dl?access_token=secret-token",
            "Bearer eyJhbGciOiJIUzI1NiJ9",
            "Failed reading /data/user/0/team.pharos.messages/cache/mms_handoff/a.bin",
            "at team.pharos.messages.sync.MessagesSyncController(MessagesSyncController.kt:99)",
            "password=secret-passphrase"
        )

        for (raw in sensitiveInputs) {
            val enFailure = MessagesSyncController.mapSyncFailure(
                SyncResult.Failure(message = raw, reason = SyncFailureReason.UNKNOWN),
                isRussian = false
            )
            val ruFailure = MessagesSyncController.mapSyncFailure(
                SyncResult.Failure(message = raw, reason = SyncFailureReason.UNKNOWN),
                isRussian = true
            )
            assertEquals("Sync didn't finish. Please try again.", enFailure.message)
            assertEquals("Не удалось завершить синхронизацию. Попробуйте снова.", ruFailure.message)

            val enSkipped = MessagesSyncController.mapSyncSkipped(
                SyncResult.Skipped(reason = raw),
                isRussian = false
            )
            val ruSkipped = MessagesSyncController.mapSyncSkipped(
                SyncResult.Skipped(reason = raw),
                isRussian = true
            )
            assertEquals("Sync skipped", enSkipped.reason)
            assertEquals("Синхронизация пропущена", ruSkipped.reason)
        }
    }

    @Test
    fun backupPassphraseDialog_enforcesPrivacyShieldOnDialogWindow() {
        val navSource = resolveMessagesSource("ui/PharosMessagesNav.kt").readText(Charsets.UTF_8)
        val dialogStart = navSource.indexOf("private fun BackupPassphraseDialog(")
        assertTrue("BackupPassphraseDialog missing", dialogStart >= 0)
        assertTrue(
            "BackupPassphraseDialog must apply PharosPrivacyShield(enabled = true)",
            navSource.substring(dialogStart, minOf(navSource.length, dialogStart + 4000))
                .contains("PharosPrivacyShield(enabled = true)")
        )
    }

    private fun resolveMessagesSource(relPath: String): File =
        listOf(
            File("src/main/java/team/pharos/messages/$relPath"),
            File("app-messages/src/main/java/team/pharos/messages/$relPath")
        ).firstOrNull(File::isFile)
            ?: error("Could not locate messages source: $relPath")
}
