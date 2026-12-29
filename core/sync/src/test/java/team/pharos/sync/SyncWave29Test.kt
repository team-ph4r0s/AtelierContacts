package team.pharos.sync

import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncErrorCode
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncUserError
import team.pharos.sync.network.HostAllowlist
import team.pharos.sync.network.HttpResponse
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.NetworkAuditLogger
import team.pharos.sync.network.PharosHttpClient
import team.pharos.sync.providers.DEFAULT_WEBDAV_PRESETS
import team.pharos.sync.providers.WebDavConfig
import team.pharos.sync.providers.WebDavCredentials
import team.pharos.sync.providers.WebDavPreset
import team.pharos.sync.providers.WebDavSyncProvider
import team.pharos.sync.ui.ConflictSheetContentTypes
import team.pharos.sync.ui.NetworkAuditContentTypes
import team.pharos.sync.ui.SYNC_LARGE_FONT_SCALE
import team.pharos.sync.ui.SyncSetupContentTypes
import team.pharos.sync.ui.SyncSetupUiState
import team.pharos.sync.ui.SyncStrings
import team.pharos.sync.ui.WEBDAV_DIALOG_LARGE_FONT_SCALE
import team.pharos.sync.ui.WebDavConfigDraft
import team.pharos.sync.ui.WebDavPasswordBuffer
import team.pharos.sync.ui.applyWebDavPreset
import team.pharos.sync.ui.buildNetworkAuditEntryKey
import team.pharos.sync.ui.buildStatusSubtitle
import team.pharos.sync.ui.formatAuditBlockedBadge
import team.pharos.sync.ui.formatSyncProviderTitle
import team.pharos.sync.ui.resolveSyncDisplayLocale
import team.pharos.sync.ui.resolveSyncUiLocale
import team.pharos.sync.ui.sanitizeWebDavDraft
import team.pharos.sync.ui.seedConflictCustomText
import team.pharos.sync.ui.shouldStackAuditHeader
import team.pharos.sync.ui.shouldStackConflictMetadata
import team.pharos.sync.ui.shouldStackSyncActions
import team.pharos.sync.ui.shouldStackWebDavDialogActions
import team.pharos.sync.ui.stripSyncTrailingEllipsis
import team.pharos.sync.ui.validateWebDavUrl

class SyncWave29Test {

    private val ruLocale: Locale = Locale.forLanguageTag("ru")
    private val enLocale: Locale = Locale.ENGLISH

    private val forbiddenJargonRegex = Regex(
        """\b(?:SAF|OAuth|E2EE|PHAR02|PBKDF2|AES-256-GCM|WebDAV|stack\s*trace|stacktrace|provider|HTTP\s+[1-5]\d\d)\b""",
        RegexOption.IGNORE_CASE
    )

    // -------------------------------------------------------------------------
    // 1. P1-SY1: SyncErrorFormatter coverage across all SyncErrorCode values
    // -------------------------------------------------------------------------

    @Test
    fun syncErrorFormatter_allCodesProduceCleanRuAndEnSentenceCaseMessages() {
        assertEquals(20, SyncErrorCode.entries.size)

        for (code in SyncErrorCode.entries) {
            for (isOfflineFlavor in listOf(false, true)) {
                val ru = SyncErrorFormatter.format(code, locale = ruLocale, isOfflineFlavor = isOfflineFlavor)
                val en = SyncErrorFormatter.format(code, locale = enLocale, isOfflineFlavor = isOfflineFlavor)

                assertNaturalSentenceCase("RU $code (offline=$isOfflineFlavor)", ru)
                assertNaturalSentenceCase("EN $code (offline=$isOfflineFlavor)", en)

                assertTrue("RU message for $code should contain Cyrillic: $ru", ru.any { it in '\u0400'..'\u04FF' })
                assertFalse("EN message for $code must not contain Cyrillic: $en", en.any { it in '\u0400'..'\u04FF' })

                assertFalse("RU message for $code leaked jargon: $ru", forbiddenJargonRegex.containsMatchIn(ru))
                assertFalse("EN message for $code leaked jargon: $en", forbiddenJargonRegex.containsMatchIn(en))

                assertTrue("RU message for $code should pass isSafeUserMessage: $ru", SyncErrorFormatter.isSafeUserMessage(ru))
                assertTrue("EN message for $code should pass isSafeUserMessage: $en", SyncErrorFormatter.isSafeUserMessage(en))
            }
        }
    }

    @Test
    fun syncErrorFormatter_offlineFlavorRoutesCloudOnlyCodesAndRedactsUserErrorDetail() {
        val cloudCodes = listOf(
            SyncErrorCode.NOT_SIGNED_IN,
            SyncErrorCode.CLOUD_NOT_CONFIGURED,
            SyncErrorCode.TOKEN_EXPIRED,
            SyncErrorCode.OFFLINE_EDITION
        )
        val expectedOfflineRu = SyncErrorFormatter.format(SyncErrorCode.OFFLINE_EDITION, ruLocale, isOfflineFlavor = true)
        val expectedOfflineEn = SyncErrorFormatter.format(SyncErrorCode.OFFLINE_EDITION, enLocale, isOfflineFlavor = true)

        for (code in cloudCodes) {
            assertEquals(expectedOfflineRu, SyncErrorFormatter.format(code, ruLocale, isOfflineFlavor = true))
            assertEquals(expectedOfflineEn, SyncErrorFormatter.format(code, enLocale, isOfflineFlavor = true))
        }

        val secretDetail = "internal-diagnostic-secret-tag"
        val userError = SyncUserError(code = SyncErrorCode.TOKEN_EXPIRED, detail = secretDetail)
        assertFalse("SyncUserError.toString() must omit detail", userError.toString().contains(secretDetail))
        assertEquals(
            SyncErrorFormatter.format(SyncErrorCode.TOKEN_EXPIRED, enLocale, isOfflineFlavor = false),
            SyncErrorFormatter.format(userError, enLocale, isOfflineFlavor = false)
        )
    }

    @Test
    fun syncErrorFormatter_fromHttpStatusMapsKnownCodes() {
        assertEquals(SyncErrorCode.TOKEN_EXPIRED, SyncErrorFormatter.fromHttpStatus(401))
        assertEquals(SyncErrorCode.PERMISSION_REVOKED, SyncErrorFormatter.fromHttpStatus(403))
        assertEquals(SyncErrorCode.FOLDER_UNAVAILABLE, SyncErrorFormatter.fromHttpStatus(404))
        assertEquals(SyncErrorCode.CONFLICT, SyncErrorFormatter.fromHttpStatus(409))
        assertEquals(SyncErrorCode.CONFLICT, SyncErrorFormatter.fromHttpStatus(412))
        assertEquals(SyncErrorCode.OVERSIZED_SNAPSHOT, SyncErrorFormatter.fromHttpStatus(413))
        assertEquals(SyncErrorCode.RATE_LIMITED, SyncErrorFormatter.fromHttpStatus(429))
        assertEquals(SyncErrorCode.QUOTA_EXCEEDED, SyncErrorFormatter.fromHttpStatus(507))
        assertEquals(SyncErrorCode.OFFLINE_OR_NETWORK, SyncErrorFormatter.fromHttpStatus(503))
        assertEquals(SyncErrorCode.UNKNOWN, SyncErrorFormatter.fromHttpStatus(418))
    }

    @Test
    fun syncErrorFormatter_formatSyncMessageNormalizesLegacyCountsAndOsProviderErrors() {
        assertEquals(
            "Зашифрованная копия сохранена (записей: 12)",
            SyncErrorFormatter.formatSyncMessage("Резервная копия сохранена (объектов: 12)", false, ruLocale)
        )
        assertEquals(
            "Encrypted backup saved (12 entries)",
            SyncErrorFormatter.formatSyncMessage("Encrypted backup saved (12 items)", false, enLocale)
        )
        assertEquals(
            "Восстановлено записей: 7",
            SyncErrorFormatter.formatSyncMessage("Восстановлено объектов: 7", false, ruLocale)
        )
        assertEquals(
            "Restored 7 entries",
            SyncErrorFormatter.formatSyncMessage("Backup restored (7 items)", false, enLocale)
        )
        assertEquals(
            "Синхронизация завершена (записей: 9, конфликтов: 2)",
            SyncErrorFormatter.formatSyncMessage("Синхронизация завершена (объектов: 9, конфликтов: 2)", false, ruLocale)
        )
        assertEquals(
            "Sync completed (9 entries, 2 conflicts)",
            SyncErrorFormatter.formatSyncMessage("Sync completed (9 items, 2 conflicts)", false, enLocale)
        )
        assertEquals(
            "Синхронизация завершена (записей: 9)",
            SyncErrorFormatter.formatSyncMessage("Синхронизация завершена (объектов: 9)", false, ruLocale)
        )
        assertEquals(
            "Sync completed (9 entries)",
            SyncErrorFormatter.formatSyncMessage("Sync completed (9 items)", false, enLocale)
        )

        val unconfiguredRaw = "Google Drive sync is not configured in this build (PHAROS_GDRIVE_CLIENT_ID missing)"
        assertEquals(
            SyncErrorFormatter.format(SyncErrorCode.CLOUD_NOT_CONFIGURED, enLocale, isOfflineFlavor = false),
            SyncErrorFormatter.formatSyncMessage(unconfiguredRaw, isOfflineFlavor = false, locale = enLocale)
        )
        assertEquals(
            SyncErrorFormatter.format(SyncErrorCode.OFFLINE_EDITION, ruLocale, isOfflineFlavor = true),
            SyncErrorFormatter.formatSyncMessage(unconfiguredRaw, isOfflineFlavor = true, locale = ruLocale)
        )

        val technicalCases = listOf(
            "Google Drive download failed (HTTP 429)" to SyncErrorCode.RATE_LIMITED,
            "OAuth token expired (HTTP 401)" to SyncErrorCode.TOKEN_EXPIRED,
            "Persisted SAF folder permission is missing" to SyncErrorCode.PERMISSION_REVOKED,
            "SAF provider does not support truncating write mode ('wt')" to SyncErrorCode.FOLDER_UNAVAILABLE,
            "DecryptionAuthException: AEADBadTagException" to SyncErrorCode.WRONG_PASSPHRASE,
            "Invalid PHAR02 header in remote snapshot" to SyncErrorCode.CORRUPT_SNAPSHOT,
            "java.net.UnknownHostException: dav.example.org" to SyncErrorCode.OFFLINE_OR_NETWORK,
            "Sync consent is disabled" to SyncErrorCode.SYNC_DISABLED,
            "Host is blocked by allowlist" to SyncErrorCode.HOST_BLOCKED,
            "ENOSPC: no space left on device" to SyncErrorCode.QUOTA_EXCEEDED,
            "Operation cancelled by user" to SyncErrorCode.CANCELLED
        )
        for ((raw, expectedCode) in technicalCases) {
            val formattedRu = SyncErrorFormatter.formatSyncMessage(raw, false, ruLocale)
            val formattedEn = SyncErrorFormatter.formatSyncMessage(raw, false, enLocale)
            assertEquals("RU mapping mismatch for: $raw", SyncErrorFormatter.format(expectedCode, ruLocale), formattedRu)
            assertEquals("EN mapping mismatch for: $raw", SyncErrorFormatter.format(expectedCode, enLocale), formattedEn)
            assertFalse("RU leaked jargon for: $raw -> $formattedRu", forbiddenJargonRegex.containsMatchIn(formattedRu))
            assertFalse("EN leaked jargon for: $raw -> $formattedEn", forbiddenJargonRegex.containsMatchIn(formattedEn))
        }

        val leakyInputs = listOf(
            "Failed https://alice:top-secret-pw@dav.example.org/files?access_token=TOK_LEAK_99",
            "Authorization: Bearer SECRET_BEARER_XYZ",
            "Read error at /data/user/0/team.pharos.notes/files/vault.db",
            "Failure at team.pharos.sync.engine.SyncEngine.run(SyncEngine.kt:42) stacktrace"
        )
        for (raw in leakyInputs) {
            val formatted = SyncErrorFormatter.formatSyncMessage(raw, false, enLocale)
            assertFalse("Leaked secret/token in: $formatted", formatted.contains("top-secret-pw"))
            assertFalse("Leaked token in: $formatted", formatted.contains("TOK_LEAK_99"))
            assertFalse("Leaked bearer in: $formatted", formatted.contains("SECRET_BEARER_XYZ"))
            assertFalse("Leaked path in: $formatted", formatted.contains("/data/user/"))
            assertFalse("Leaked stacktrace in: $formatted", forbiddenJargonRegex.containsMatchIn(formatted))
            assertFalse("Unsafe raw input must fail isSafeUserMessage: $raw", SyncErrorFormatter.isSafeUserMessage(raw))
        }

        val inlineEn = SyncErrorFormatter.formatSyncMessage("SAF provider synced E2EE snapshot over OAuth", false, enLocale)
        assertFalse("Inline EN jargon remained: $inlineEn", forbiddenJargonRegex.containsMatchIn(inlineEn))
        assertFalse("Inline EN snapshot word remained: $inlineEn", Regex("""\bsnapshot\b""", RegexOption.IGNORE_CASE).containsMatchIn(inlineEn))

        val inlineRu = SyncErrorFormatter.formatSyncMessage("Снимок синхронизации через SAF и OAuth защищён E2EE", false, ruLocale)
        assertFalse("Inline RU jargon remained: $inlineRu", forbiddenJargonRegex.containsMatchIn(inlineRu))
        assertFalse("Inline RU snapshot word remained: $inlineRu", inlineRu.contains("снимок", ignoreCase = true))
    }

    // -------------------------------------------------------------------------
    // 2. P1-SY2: Unified single WebDavPreset across core/sync/src/main
    // -------------------------------------------------------------------------

    @Test
    fun webDavPreset_strictlyOneEnumDeclarationExistsUnderCoreSyncMain() {
        val coreSyncMain = resolveRepoFile("core/sync/src/main")
        assertTrue("core/sync/src/main must exist", coreSyncMain.isDirectory)

        val enumDeclRegex = Regex("""\benum\s+class\s+WebDavPreset\b""")
        val anyDeclRegex = Regex("""\b(?:data\s+|sealed\s+|enum\s+|value\s+|inner\s+)?(?:class|interface|object|typealias)\s+WebDavPreset\b""")

        val enumDeclFiles = mutableListOf<String>()
        val allDeclFiles = mutableListOf<String>()

        coreSyncMain.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val content = file.readText(Charsets.UTF_8)
                val rel = file.relativeTo(coreSyncMain).invariantSeparatorsPath
                repeat(enumDeclRegex.findAll(content).count()) { enumDeclFiles.add(rel) }
                repeat(anyDeclRegex.findAll(content).count()) { allDeclFiles.add(rel) }
            }

        assertEquals("Expected strictly ONE enum class WebDavPreset under core/sync/src/main", 1, enumDeclFiles.size)
        assertEquals("Expected zero duplicate WebDavPreset declarations under core/sync/src/main", 1, allDeclFiles.size)
        assertTrue(
            "Canonical WebDavPreset should reside in WebDavSyncProvider.kt, found: ${enumDeclFiles.first()}",
            enumDeclFiles.first().endsWith("providers/WebDavSyncProvider.kt")
        )

        assertEquals(WebDavPreset.entries, DEFAULT_WEBDAV_PRESETS)
        assertEquals(WebDavPreset.entries, SyncStrings.russian().webDavPresets())
        assertEquals(WebDavPreset.entries, SyncStrings.english().webDavPresets())
        assertEquals(WebDavPreset.YANDEX_WEBDAV, WebDavPreset.fromId("yandex"))
        assertEquals(WebDavPreset.NEXTCLOUD, WebDavPreset.fromId("NEXTCLOUD"))
        assertEquals(WebDavPreset.CUSTOM, WebDavPreset.fromId("unknown-id"))
        assertEquals(WebDavPreset.KOOFR, WebDavPreset.resolveFromUrl("https://app.koofr.net/dav/Koofr"))

        for (preset in WebDavPreset.entries) {
            assertTrue("Preset ${preset.id} baseUrl must use HTTPS", preset.baseUrl.startsWith("https://"))
            assertTrue("RU label blank for ${preset.id}", SyncStrings.russian().webDavPresetLabel(preset).isNotBlank())
            assertTrue("EN label blank for ${preset.id}", SyncStrings.english().webDavPresetLabel(preset).isNotBlank())
        }
    }

    // -------------------------------------------------------------------------
    // 3. P2-SY1: CharArray credential wiping on close() and zero password leaks
    // -------------------------------------------------------------------------

    @Test
    fun webDavCredentials_wipesAllCharArrayBuffersOnCloseAndNeverLeaksPassword() {
        val secretPassword = "w29-ephemeral-pass-9876"
        val passwordChars = secretPassword.toCharArray()
        val credentials = WebDavCredentials(username = "alice", password = passwordChars)

        assertFalse(credentials.isClosed)
        assertFalse(credentials.isBufferWiped())
        assertFalse("toString() must never leak password", credentials.toString().contains(secretPassword))
        assertFalse("toString() must never leak username", credentials.toString().contains("alice"))

        var leakedEphemeralRef: CharArray? = null
        val decodedHeader = credentials.useAuthorizationHeaderChars { headerChars ->
            leakedEphemeralRef = headerChars
            String(headerChars)
        }
        val expectedBase64 = Base64.getEncoder().encodeToString("alice:$secretPassword".toByteArray(StandardCharsets.UTF_8))
        assertEquals("Basic $expectedBase64", decodedHeader)
        assertNotNull(leakedEphemeralRef)
        assertTrue("Ephemeral header copy must be wiped after block exits", leakedEphemeralRef!!.all { it == '\u0000' })

        var exceptionEphemeralRef: CharArray? = null
        try {
            credentials.useAuthorizationHeaderChars { headerChars ->
                exceptionEphemeralRef = headerChars
                throw IllegalStateException("simulated failure")
            }
            fail("Expected simulated exception")
        } catch (_: IllegalStateException) {
            assertNotNull(exceptionEphemeralRef)
            assertTrue("Ephemeral header copy must be wiped even on exception", exceptionEphemeralRef!!.all { it == '\u0000' })
        }

        credentials.close()
        assertTrue(credentials.isClosed)
        assertTrue("All internal CharArray buffers must be zeroed on close()", credentials.isBufferWiped())

        // Idempotent close
        credentials.close()
        assertTrue(credentials.isBufferWiped())

        try {
            credentials.useAuthorizationHeaderChars { String(it) }
            fail("Closed WebDavCredentials must reject subsequent header access")
        } catch (e: IllegalStateException) {
            assertFalse("Closed error message must not leak password", e.message.orEmpty().contains(secretPassword))
        }

        // Validation failure error messages must never leak password characters.
        val badPass = "secret-with-\n-newline"
        try {
            WebDavCredentials(username = "alice", password = badPass.toCharArray())
            fail("Expected control-char password rejection")
        } catch (e: IllegalArgumentException) {
            assertFalse("Validation error must not leak password", e.message.orEmpty().contains("secret-with"))
        }

        passwordChars.fill('\u0000')
    }

    @Test
    fun webDavConfigProviderAndDialogBuffer_wipeCredentialsAndRedactToString() = runTest {
        val secretPassword = "w29-provider-pass-4321"
        val configPasswordChars = secretPassword.toCharArray()
        val config = WebDavConfig(
            baseUrl = "https://cloud.example.org/remote.php/dav/files/workspace/",
            folderPath = "PharosSuite",
            username = "dav-user-secret",
            password = configPasswordChars
        )
        assertFalse("WebDavConfig.toString() must not leak password", config.toString().contains(secretPassword))
        assertFalse("WebDavConfig.toString() must not leak raw username", config.toString().contains("dav-user-secret"))

        val allowlist = HostAllowlist(allowInsecureLocalLan = false)
        val httpClient = PharosHttpClient(
            allowlist = allowlist,
            consentProvider = { true },
            auditLogger = NetworkAuditLogger(),
            transport = { HttpResponse(500, emptyMap(), ByteArray(0)) }
        )
        val provider = WebDavSyncProvider(config = config, allowlist = allowlist, httpClient = httpClient)
        assertFalse(provider.isClosed)
        assertFalse(provider.areCredentialsWiped())
        assertFalse("WebDavSyncProvider.toString() must not leak password", provider.toString().contains(secretPassword))

        try {
            provider.downloadLatest("notes.phvault")
            fail("Expected IOException on HTTP 500")
        } catch (e: IOException) {
            assertFalse("Provider error message must not leak password", e.message.orEmpty().contains(secretPassword))
        }

        provider.close()
        assertTrue(provider.isClosed)
        assertTrue("WebDavSyncProvider.close() must wipe credential buffers", provider.areCredentialsWiped())

        config.close()
        assertTrue("WebDavConfig.close() must wipe password CharArray", config.isPasswordWiped())
        assertTrue(configPasswordChars.all { it == '\u0000' })

        val buffer = WebDavPasswordBuffer("initial-pass")
        assertFalse("WebDavPasswordBuffer.toString() must not leak password", buffer.toString().contains("initial-pass"))
        buffer.update(secretPassword)
        val copied = buffer.copyChars()
        assertEquals(secretPassword, String(copied))
        copied.fill('\u0000')
        buffer.close()
        assertTrue("WebDavPasswordBuffer.close() must clear buffer", buffer.isCleared())
        assertEquals("", buffer.snapshotForField())

        val draft = WebDavConfigDraft(
            presetId = WebDavPreset.NEXTCLOUD.id,
            serverUrl = "https://cloud.example.org/dav/",
            username = "alice",
            password = secretPassword
        )
        assertFalse("WebDavConfigDraft.toString() must not leak password", draft.toString().contains(secretPassword))
        assertEquals("", draft.withoutPassword().password)

        val applied = applyWebDavPreset(draft, WebDavPreset.KOOFR)
        assertEquals(WebDavPreset.KOOFR.id, applied.presetId)
        assertEquals(WebDavPreset.KOOFR.defaultUrl, applied.serverUrl)
        val sanitized = sanitizeWebDavDraft(draft.copy(folderPath = "PharosSuite"), passwordChars = "abc".toCharArray())
        assertEquals("/PharosSuite", sanitized.folderPath)
        assertNull(validateWebDavUrl("https://cloud.example.org/dav/", allowInsecureLocalLan = false, strings = SyncStrings.english()))
        assertNotNull(validateWebDavUrl("http://cloud.example.org/dav/", allowInsecureLocalLan = false, strings = SyncStrings.english()))
        assertTrue(shouldStackWebDavDialogActions(WEBDAV_DIALOG_LARGE_FONT_SCALE))
        assertFalse(shouldStackWebDavDialogActions(1.0f))
    }

    // -------------------------------------------------------------------------
    // 4. P1-SY3 & W29 Static/UI invariants across :core:sync and Notes/Calendar/Clock
    // -------------------------------------------------------------------------

    @Test
    fun syncUiScreens_reactiveLocaleSubtitleMaxLines6AndSentenceCaseAuditBadge() {
        val syncSetupText = resolveRepoFile("core/sync/src/main/java/team/pharos/sync/ui/SyncSetupScreen.kt").readText(Charsets.UTF_8)
        val auditScreenText = resolveRepoFile("core/sync/src/main/java/team/pharos/sync/ui/NetworkAuditLogScreen.kt").readText(Charsets.UTF_8)
        val conflictSheetText = resolveRepoFile("core/sync/src/main/java/team/pharos/sync/ui/ConflictResolverSheet.kt").readText(Charsets.UTF_8)
        val uiModelsText = resolveRepoFile("core/sync/src/main/java/team/pharos/sync/ui/SyncUiModels.kt").readText(Charsets.UTF_8)

        assertTrue(
            "SyncSetupScreen.kt must key locale resolution on LocalConfiguration.current",
            syncSetupText.contains("LocalConfiguration.current") &&
                syncSetupText.contains("ConfigurationCompat.getLocales(")
        )
        val staleRememberRegex = Regex("""remember\s*\{\s*SyncStrings\.defaultFor\s*\(\s*\)\s*\}""")
        for ((name, text) in listOf(
            "SyncSetupScreen.kt" to syncSetupText,
            "NetworkAuditLogScreen.kt" to auditScreenText,
            "ConflictResolverSheet.kt" to conflictSheetText
        )) {
            assertFalse("$name must not use stale remember { SyncStrings.defaultFor() }", staleRememberRegex.containsMatchIn(text))
        }

        // Verify EVERY PharosListRow call across all 3 screens sets subtitleMaxLines = 6.
        var totalListRows = 0
        for ((name, text) in listOf(
            "SyncSetupScreen.kt" to syncSetupText,
            "NetworkAuditLogScreen.kt" to auditScreenText,
            "ConflictResolverSheet.kt" to conflictSheetText
        )) {
            val calls = extractFunctionCalls(text, "PharosListRow")
            totalListRows += calls.size
            for (call in calls) {
                assertTrue(
                    "Every PharosListRow in $name must set subtitleMaxLines = 6:\n$call",
                    Regex("""subtitleMaxLines\s*=\s*6\b""").containsMatchIn(call)
                )
            }
        }
        assertTrue("Expected PharosListRow calls in SyncSetupScreen.kt", totalListRows >= 6)

        // Verify auditBlockedBadge is sentence case in both SyncStrings and defensive formatter.
        val ruBadge = SyncStrings.russian().auditBlockedBadge
        val enBadge = SyncStrings.english().auditBlockedBadge
        assertEquals("Заблокировано", ruBadge)
        assertEquals("Blocked", enBadge)
        assertFalse("RU auditBlockedBadge must not be ALL CAPS", ruBadge == ruBadge.uppercase(ruLocale))
        assertFalse("EN auditBlockedBadge must not be ALL CAPS", enBadge == enBadge.uppercase(enLocale))
        assertFalse("SyncUiModels.kt must not contain ALL-CAPS ЗАБЛОКИРОВАНО", uiModelsText.contains("\"ЗАБЛОКИРОВАНО\""))
        assertFalse("SyncUiModels.kt must not contain ALL-CAPS BLOCKED badge", uiModelsText.contains("auditBlockedBadge = \"BLOCKED\""))

        assertEquals("Заблокировано", formatAuditBlockedBadge("ЗАБЛОКИРОВАНО", isRussian = true))
        assertEquals("Blocked", formatAuditBlockedBadge("BLOCKED", isRussian = false))
        assertEquals("Blocked", formatAuditBlockedBadge("", isRussian = false))
        assertEquals("Заблокировано", formatAuditBlockedBadge("", isRussian = true))

        // Verify pure-JVM UI helpers across SyncSetupScreen, NetworkAuditLogScreen, ConflictResolverSheet.
        assertEquals(ruLocale, resolveSyncUiLocale(ruLocale, enLocale))
        assertEquals(enLocale, resolveSyncUiLocale(null, enLocale))
        assertEquals("ru", resolveSyncDisplayLocale(enLocale, isRussianStrings = true).language)
        assertEquals("en", resolveSyncDisplayLocale(ruLocale, isRussianStrings = false).language)
        assertEquals("Синхронизация", stripSyncTrailingEllipsis("Синхронизация..."))
        assertEquals("Syncing", stripSyncTrailingEllipsis("Syncing\u2026"))
        assertEquals("Nextcloud и свой сервер", formatSyncProviderTitle("WebDAV", isRussian = true))
        assertEquals("Nextcloud & private server", formatSyncProviderTitle("WebDAV", isRussian = false))
        assertTrue(shouldStackSyncActions(SYNC_LARGE_FONT_SCALE))
        assertFalse(shouldStackSyncActions(1.0f))
        assertTrue(shouldStackAuditHeader(SYNC_LARGE_FONT_SCALE))
        assertTrue(shouldStackConflictMetadata(SYNC_LARGE_FONT_SCALE))
        assertEquals("sync_setup_status", SyncSetupContentTypes.STATUS)
        assertEquals("network_audit_entry", NetworkAuditContentTypes.ENTRY)
        assertEquals("conflict_resolver_item", ConflictSheetContentTypes.CONFLICT_ITEM)

        val configuredState = SyncSetupUiState(
            status = SyncStatus(provider = SyncProviderType.WEBDAV, state = SyncState.SUCCEEDED),
            enabled = true,
            activeProvider = SyncProviderType.WEBDAV,
            connectedAccountLabel = "alice@example.org"
        )
        val subtitle = buildStatusSubtitle(configuredState, "12:30", SyncStrings.english())
        assertNotNull(subtitle)
        assertFalse("Status subtitle must not leak raw WebDAV label: $subtitle", subtitle!!.contains("WebDAV", ignoreCase = true))

        val entry = NetworkAuditEntry(
            timestampMillis = 1_700_000_000_000L,
            method = "GET",
            host = "cloud.example.org",
            sanitizedPath = "/dav/notes.phvault",
            requestBytes = 0L,
            responseBytes = 1024L,
            statusCode = 200,
            durationMs = 42L,
            providerType = "WEBDAV",
            blocked = false
        )
        assertTrue(buildNetworkAuditEntryKey(0, entry).contains("cloud.example.org"))

        val conflict = SyncConflict(
            id = "c1",
            entityId = "e1",
            entityType = "note",
            fieldName = "title",
            localValue = SyncFieldValue(value = "Local title", hlc = "100:0:a"),
            remoteValue = SyncFieldValue(value = "Remote title", hlc = "101:0:b"),
            detectedAtMillis = 1_700_000_000_000L
        )
        assertEquals("Local title", seedConflictCustomText(conflict))
    }

    @Test
    fun legacyJargonRegexScrubbers_retiredFromNotesCalendarAndClock() {
        val retiredFiles = listOf(
            "app-notes/src/main/java/team/pharos/notes/ui/PharosNotesNav.kt",
            "app-calendar/src/main/java/team/pharos/calendar/ui/CalendarNavHelpers.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/PharosClockNav.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockViewModelSupport.kt"
        )

        for (relPath in retiredFiles) {
            val text = resolveRepoFile(relPath).readText(Charsets.UTF_8)
            assertFalse(
                "$relPath must retire LEGACY_JARGON_TERM_REGEX",
                text.contains("LEGACY_JARGON_TERM_REGEX")
            )
            assertFalse(
                "$relPath must retire CLOCK_VM_TECHNICAL_JARGON_REGEX",
                text.contains("CLOCK_VM_TECHNICAL_JARGON_REGEX")
            )
            assertTrue(
                "$relPath must delegate to SyncErrorFormatter",
                text.contains("SyncErrorFormatter.")
            )
        }

        // Verify strict <= 800 LOC target ceiling for Calendar/Clock helper files.
        val boundedFiles = listOf(
            "app-calendar/src/main/java/team/pharos/calendar/ui/CalendarNavHelpers.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/PharosClockNav.kt",
            "app-clock/src/main/java/team/pharos/clock/ui/ClockViewModelSupport.kt"
        )
        for (relPath in boundedFiles) {
            val lineCount = resolveRepoFile(relPath).readLines(Charsets.UTF_8).size
            assertTrue("$relPath exceeds 800 LOC ($lineCount)", lineCount <= 800)
        }
    }

    @Test
    fun wave29CoreSyncFiles_satisfyStaticSecurityInvariants() {
        val syncFiles = listOf(
            "core/sync/src/main/java/team/pharos/sync/model/SyncError.kt",
            "core/sync/src/main/java/team/pharos/sync/providers/GoogleDriveSyncProvider.kt",
            "core/sync/src/main/java/team/pharos/sync/providers/ProtonDriveSafBridge.kt",
            "core/sync/src/main/java/team/pharos/sync/engine/SyncEngine.kt",
            "core/sync/src/main/java/team/pharos/sync/providers/WebDavSyncProvider.kt",
            "core/sync/src/main/java/team/pharos/sync/ui/SyncUiModels.kt",
            "core/sync/src/main/java/team/pharos/sync/ui/WebDavDialog.kt",
            "core/sync/src/main/java/team/pharos/sync/ui/SyncSetupScreen.kt",
            "core/sync/src/main/java/team/pharos/sync/ui/NetworkAuditLogScreen.kt",
            "core/sync/src/main/java/team/pharos/sync/ui/ConflictResolverSheet.kt"
        )
        val logCallRegex = Regex("""\bLog\.[vdiwe]\s*\(""")
        val worldModePrefixRegex = Regex("""\bMODE_WORLD_""")

        for (relPath in syncFiles) {
            val text = resolveRepoFile(relPath).readText(Charsets.UTF_8)
            assertFalse("$relPath must not contain Log.* calls", logCallRegex.containsMatchIn(text))
            assertFalse("$relPath must not contain world-accessible mode flags", worldModePrefixRegex.containsMatchIn(text))
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun assertNaturalSentenceCase(label: String, text: String) {
        assertTrue("$label must not be blank", text.isNotBlank())
        assertEquals("$label must be trimmed", text.trim(), text)
        val firstLetter = text.firstOrNull { it.isLetter() }
        assertNotNull("$label must contain letters: $text", firstLetter)
        assertTrue("$label must start with an uppercase letter: $text", firstLetter!!.isUpperCase())
        assertTrue("$label must contain lowercase letters (not ALL CAPS): $text", text.any { it.isLowerCase() })
    }

    private fun extractFunctionCalls(source: String, functionName: String): List<String> {
        val pattern = Regex("""\b$functionName\s*\(""")
        val results = mutableListOf<String>()
        for (match in pattern.findAll(source)) {
            val openIndex = match.range.last
            var depth = 0
            var closeIndex = -1
            var inString = false
            var escaped = false
            for (i in openIndex until source.length) {
                val ch = source[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (ch == '\\') {
                        escaped = true
                    } else if (ch == '"') {
                        inString = false
                    }
                    continue
                }
                when (ch) {
                    '"' -> inString = true
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) {
                            closeIndex = i
                            break
                        }
                    }
                }
            }
            assertTrue("Unbalanced $functionName(...) call in source", closeIndex > openIndex)
            results.add(source.substring(match.range.first, closeIndex + 1))
        }
        return results
    }

    private fun resolveRepoFile(repoRelPath: String): File {
        var dir: File? = File(".").canonicalFile
        repeat(6) {
            val candidateRoot = dir ?: return@repeat
            val isRepoRoot = File(candidateRoot, "settings.gradle").isFile ||
                File(candidateRoot, "settings.gradle.kts").isFile ||
                File(candidateRoot, "gradlew.bat").isFile
            if (isRepoRoot) {
                val target = File(candidateRoot, repoRelPath)
                assertTrue("Expected path to exist: ${target.path}", target.exists())
                return target
            }
            dir = candidateRoot.parentFile
        }
        fail("Could not locate repository root from ${File(".").canonicalPath}")
        throw IllegalStateException("Unreachable")
    }
}
