package team.pharos.contacts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.contacts.data.ContactsSyncController
import team.pharos.contacts.ui.sanitizeContactsUiErrorMessage

class ContactsWave35SecurityTest {

    @Test
    fun sanitizeContactsUiErrorMessage_redactsSecretsPathsUrisExceptionsAndPreservesSafeCopy() {
        val enFallback = "Failed to save contact"
        val ruFallback = "Не удалось сохранить контакт"

        val unsafeMessages = listOf(
            null,
            "",
            "   ",
            "android.database.sqlite.SQLiteException: constraint failed on +79991234567",
            "Failed to open content://com.android.contacts/raw_contacts/42",
            "https://cloud.example/sync?token=secret-value",
            "Header Bearer eyJhbGciOiJIUzI1NiJ9 rejected",
            "Cannot write /data/user/0/team.pharos.contacts/databases/contacts.db",
            "Crash at team.pharos.contacts.data.ContactsRepository(ContactsRepository.kt:88)",
            "password=hunter2",
            "Line 1\nLine 2 with control char",
            "OAuth SAF E2EE failure"
        )

        for (raw in unsafeMessages) {
            assertEquals(
                "EN fallback expected for unsafe input: $raw",
                enFallback,
                sanitizeContactsUiErrorMessage(raw, enFallback, isRussian = false)
            )
            assertEquals(
                "RU fallback expected for unsafe input: $raw",
                ruFallback,
                sanitizeContactsUiErrorMessage(raw, ruFallback, isRussian = true)
            )
        }

        assertEquals(
            "Contact could not be modified.",
            sanitizeContactsUiErrorMessage("Contact could not be modified.", enFallback, isRussian = false)
        )
        assertEquals(
            ruFallback,
            sanitizeContactsUiErrorMessage("Contact could not be modified.", ruFallback, isRussian = true)
        )
        assertEquals(
            "Контакт доступен только для чтения.",
            sanitizeContactsUiErrorMessage("Контакт доступен только для чтения.", ruFallback, isRussian = true)
        )
    }

    @Test
    fun contactsSyncController_sanitizesUnknownFailuresAndSkippedReasons() {
        val sensitiveInputs = listOf(
            "",
            "https://sync.example/backup?api_key=abc",
            "Bearer secret-token",
            "/storage/emulated/0/Download/contacts.phvault",
            "SQLiteException: disk I/O error",
            "at team.pharos.contacts.ContactsSyncController(ContactsSyncController.kt:360)",
            "SAF OAuth E2EE error"
        )

        for (raw in sensitiveInputs) {
            assertEquals(
                "Expected generic failure fallback for: $raw",
                "Sync didn't finish. Please try again.",
                ContactsSyncController.sanitizeUnknownFailureMessage(raw)
            )
            assertEquals(
                "Expected generic skipped fallback for: $raw",
                "Sync skipped.",
                ContactsSyncController.sanitizeSkippedReason(raw)
            )
        }

        assertEquals(
            "Sync passphrase is required",
            ContactsSyncController.sanitizeSkippedReason("Sync passphrase is required")
        )
        assertEquals(
            "Try syncing again later.",
            ContactsSyncController.sanitizeUnknownFailureMessage("Try syncing again later.")
        )
    }

    @Test
    fun contactsDataAndViewModel_doNotExposeRawExceptionMessagesToUi() {
        val repoSource = resolveContactsSource("data/ContactsRepository.kt").readText(Charsets.UTF_8)
        assertFalse(
            "ContactsRepository must not copy raw error.message into ContactsLoadResult.Error",
            repoSource.contains("error.message")
        )

        val writeManagerSource = resolveContactsSource("data/ContactsSystemWriteManager.kt").readText(Charsets.UTF_8)
        assertFalse(
            "ContactsSystemWriteManager must not expose raw error.message in WriteResult.Failure",
            writeManagerSource.contains("error.message")
        )

        val viewModelSource = resolveContactsSource("ui/ContactsViewModel.kt").readText(Charsets.UTF_8)
        assertTrue(
            "ContactsViewModel must sanitize UI errors via sanitizeContactsUiErrorMessage",
            viewModelSource.contains("sanitizeContactsUiErrorMessage")
        )
        val rawErrorFallbackRegex = Regex("""error\.message\s*\?:""")
        assertFalse(
            "ContactsViewModel must not pass raw error.message ?: directly to UI",
            rawErrorFallbackRegex.containsMatchIn(viewModelSource)
        )
    }

    @Test
    fun passphraseDialogs_enforcePrivacyShieldOnSeparateDialogWindows() {
        val navSource = resolveContactsSource("ui/PharosContactsNav.kt").readText(Charsets.UTF_8)
        val syncDialogStart = navSource.indexOf("private fun SyncPassphrasePromptDialog(")
        val transferDialogStart = navSource.indexOf("private fun TransferVaultPassphraseDialog(")
        assertTrue("SyncPassphrasePromptDialog missing", syncDialogStart >= 0)
        assertTrue("TransferVaultPassphraseDialog missing", transferDialogStart > syncDialogStart)

        assertTrue(
            "SyncPassphrasePromptDialog must apply PharosPrivacyShield(enabled = true)",
            navSource.substring(syncDialogStart, transferDialogStart)
                .contains("PharosPrivacyShield(enabled = true)")
        )
        assertTrue(
            "TransferVaultPassphraseDialog must apply PharosPrivacyShield(enabled = true)",
            navSource.substring(transferDialogStart, minOf(navSource.length, transferDialogStart + 4000))
                .contains("PharosPrivacyShield(enabled = true)")
        )
    }

    private fun resolveContactsSource(relPath: String): File =
        listOf(
            File("src/main/java/team/pharos/contacts/$relPath"),
            File("app-contacts/src/main/java/team/pharos/contacts/$relPath")
        ).firstOrNull(File::isFile)
            ?: error("Could not locate contacts source: $relPath")
}
