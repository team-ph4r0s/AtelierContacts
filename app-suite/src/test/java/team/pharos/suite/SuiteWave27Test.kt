package team.pharos.suite

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import team.pharos.suite.catalog.ARCA_OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.AppEdition
import team.pharos.suite.catalog.GITHUB_ORG
import team.pharos.suite.catalog.InstalledAppStatus
import team.pharos.suite.catalog.OFFICIAL_CERT_SHA256_FORMATTED
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.suite.catalog.localizedHighlights
import team.pharos.suite.catalog.localizedSummary
import team.pharos.suite.ui.CATALOG_LARGE_FONT_SCALE_THRESHOLD
import team.pharos.suite.ui.CATALOG_TABULAR_NUMBERS
import team.pharos.suite.ui.CHANGELOG_ALLOWED_GITHUB_HOST
import team.pharos.suite.ui.CHANGELOG_ALLOWED_GITHUB_ORG
import team.pharos.suite.ui.CHANGELOG_MAX_DISPLAY_CHARS
import team.pharos.suite.ui.CHANGELOG_PREVIEW_MAX_CHARS
import team.pharos.suite.ui.CatalogActionKind
import team.pharos.suite.ui.CatalogFilter
import team.pharos.suite.ui.CatalogPillTone
import team.pharos.suite.ui.ChangelogBlock
import team.pharos.suite.ui.DETAIL_ACTION_DEBOUNCE_MS
import team.pharos.suite.ui.DETAIL_CHANGELOG_MAX_CHARS
import team.pharos.suite.ui.DETAIL_CHANGELOG_PREVIEW_LIMIT
import team.pharos.suite.ui.DetailChangelogBlock
import team.pharos.suite.ui.DetailPrimaryActionKind
import team.pharos.suite.ui.InstallErrorKind
import team.pharos.suite.ui.InstallStage
import team.pharos.suite.ui.SUITE_HELP_TECHNICAL_DETAILS_SECTION_ID
import team.pharos.suite.ui.SUITE_SETTINGS_ALLOWED_HOSTS
import team.pharos.suite.ui.SUITE_SETTINGS_CERT_PAIRS_PER_LINE
import team.pharos.suite.ui.SUITE_SETTINGS_LARGE_FONT_SCALE
import team.pharos.suite.ui.SUITE_SETTINGS_MAX_VISIBLE_AUDIT_ENTRIES
import team.pharos.suite.ui.SUITE_SETTINGS_UPDATE_INTERVAL_OPTIONS
import team.pharos.suite.ui.SuiteAppItemState
import team.pharos.suite.ui.SuiteUiState
import team.pharos.suite.ui.UPDATES_ACTION_DEBOUNCE_MS
import team.pharos.suite.ui.UPDATES_LARGE_FONT_SCALE_THRESHOLD
import team.pharos.suite.ui.UPDATES_SCHEDULE_OPTIONS
import team.pharos.suite.ui.UpdatesSummaryStatusKind
import team.pharos.suite.ui.aggregateChangelogEntries
import team.pharos.suite.ui.buildAppStatusText
import team.pharos.suite.ui.buildCatalogRowPills
import team.pharos.suite.ui.buildCatalogSummaryText
import team.pharos.suite.ui.buildChangelogPreviewSnippet
import team.pharos.suite.ui.buildEnglishSuiteGuideSections
import team.pharos.suite.ui.buildOfflineVerificationNoticeText
import team.pharos.suite.ui.buildRussianSuiteGuideSections
import team.pharos.suite.ui.buildSuiteGuideSections
import team.pharos.suite.ui.buildUpdateQueueSummaryText
import team.pharos.suite.ui.collectPendingUpdateItems
import team.pharos.suite.ui.collectUpToDateInstalledItems
import team.pharos.suite.ui.computeDownloadPercent
import team.pharos.suite.ui.computeDownloadProgressFraction
import team.pharos.suite.ui.detailBuildPipelineSteps
import team.pharos.suite.ui.detailCanOfferUninstallAction
import team.pharos.suite.ui.detailDownloadProgressFraction
import team.pharos.suite.ui.detailEditionDescription
import team.pharos.suite.ui.detailEditionLabel
import team.pharos.suite.ui.detailEditionSwitchNote
import team.pharos.suite.ui.detailExtractIsoDate
import team.pharos.suite.ui.detailFormatFingerprintLines
import team.pharos.suite.ui.detailFormatPublishedDate
import team.pharos.suite.ui.detailFormatSizeBytes
import team.pharos.suite.ui.detailFormatVersionLabel
import team.pharos.suite.ui.detailHeaderSubtitle
import team.pharos.suite.ui.detailInstallErrorBody
import team.pharos.suite.ui.detailInstallErrorTitle
import team.pharos.suite.ui.detailIsAllowedReleaseUrl
import team.pharos.suite.ui.detailIsSwitchingEdition
import team.pharos.suite.ui.detailIsValidPackageId
import team.pharos.suite.ui.detailOfflineUpdatesCalloutBody
import team.pharos.suite.ui.detailOfflineUpdatesCalloutTitle
import team.pharos.suite.ui.detailParseChangelogBlocks
import team.pharos.suite.ui.detailPipelineActiveStepIndex
import team.pharos.suite.ui.detailResolvePrimaryAction
import team.pharos.suite.ui.detailSanitizeChangelogText
import team.pharos.suite.ui.detailSanitizeErrorDetail
import team.pharos.suite.ui.detailShouldRunAction
import team.pharos.suite.ui.detailValidateReleaseUrl
import team.pharos.suite.ui.filterCatalogApps
import team.pharos.suite.ui.formatChangelogApkSizesSummary
import team.pharos.suite.ui.formatChangelogMegabytes
import team.pharos.suite.ui.formatChangelogPublishedDate
import team.pharos.suite.ui.formatChangelogVersionTag
import team.pharos.suite.ui.formatFilterUpdatesLabel
import team.pharos.suite.ui.formatUpdatesActiveStage
import team.pharos.suite.ui.formatUpdatesEditionLabel
import team.pharos.suite.ui.formatUpdatesIntervalLabel
import team.pharos.suite.ui.formatUpdatesLastCheckedTimestamp
import team.pharos.suite.ui.formatUpdatesShortFilterLabel
import team.pharos.suite.ui.formatUpdatesVersionTransition
import team.pharos.suite.ui.isActive
import team.pharos.suite.ui.parseChangelogBlocks
import team.pharos.suite.ui.resolveCatalogActionKind
import team.pharos.suite.ui.resolveReleaseCheckIssue
import team.pharos.suite.ui.resolveUpdatesFormattingLocale
import team.pharos.suite.ui.resolveUpdatesReleaseIssue
import team.pharos.suite.ui.resolveUpdatesSummaryKind
import team.pharos.suite.ui.russianUpdateNoun
import team.pharos.suite.ui.sanitizeChangelogDisplayText
import team.pharos.suite.ui.stripChangelogControlAndBidiChars
import team.pharos.suite.ui.suiteHelpIsRussianLocale
import team.pharos.suite.ui.suiteHelpScreenTitle
import team.pharos.suite.ui.suiteSettingsAuditStatusLabel
import team.pharos.suite.ui.suiteSettingsAuditSummary
import team.pharos.suite.ui.suiteSettingsBuildVersionMeta
import team.pharos.suite.ui.suiteSettingsEditionLabel
import team.pharos.suite.ui.suiteSettingsFormatAuditMetaLine
import team.pharos.suite.ui.suiteSettingsFormatAuditTimestamp
import team.pharos.suite.ui.suiteSettingsFormatByteSize
import team.pharos.suite.ui.suiteSettingsFormatFingerprintLines
import team.pharos.suite.ui.suiteSettingsIntervalLabel
import team.pharos.suite.ui.suiteSettingsIsRussianLocale
import team.pharos.suite.ui.suiteSettingsResolveFormattingLocale
import team.pharos.suite.ui.suiteSettingsSortAuditEntries
import team.pharos.suite.ui.suiteSettingsSupportHost
import team.pharos.suite.ui.suiteSettingsText
import team.pharos.suite.ui.suiteSettingsThemeSelectorColumns
import team.pharos.suite.ui.updatesIsRussianLocale
import team.pharos.suite.ui.updatesShouldRunDebouncedAction
import team.pharos.suite.ui.validateChangelogGitHubUrl
import team.pharos.design.components.PharosGuideSection
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.UpdateCheckInterval
import team.pharos.sync.update.UpdateFailureReason

class SuiteWave27Test {

    private val enLocale: Locale = Locale.US
    private val ruLocale: Locale = Locale.forLanguageTag("ru-RU")

    // -------------------------------------------------------------------------
    // 1. SuiteCatalog v2.2.0 copy parity, Arca zero-permission isolation & P1-SU1
    // -------------------------------------------------------------------------

    @Test
    fun suiteCatalog_allNineEntriesHaveSymmetricRuEnCopyArcaZeroPermAndZeroTypos() {
        val entries = SuiteCatalog.ALL_WITH_HUB
        assertEquals(9, entries.size)

        val forbiddenJargon = listOf(
            "В standard",
            "SHA-256",
            "SHA-512",
            "E2EE",
            "FTS4",
            "PHAR02",
            "RFC 5545",
            "isolatedProcess",
            "Wasm",
            "GSM-7",
            "UCS-2",
            "T9",
            "Markdown",
            "OCR",
            "дедупликацией",
            "deduplication",
            "..."
        )

        for (entry in entries) {
            assertTrue("summaryEn blank for ${entry.id}", entry.summaryEn.isNotBlank())
            assertTrue("summaryRu blank for ${entry.id}", entry.summaryRu.isNotBlank())
            assertEquals("localizedSummary(false) mismatch for ${entry.id}", entry.summaryEn, entry.localizedSummary(false))
            assertEquals("localizedSummary(true) mismatch for ${entry.id}", entry.summaryRu, entry.localizedSummary(true))

            assertEquals("highlightsEn size for ${entry.id}", 3, entry.highlightsEn.size)
            assertEquals("highlightsRu size for ${entry.id}", 3, entry.highlightsRu.size)
            assertEquals(entry.highlightsEn, entry.localizedHighlights(false))
            assertEquals(entry.highlightsRu, entry.localizedHighlights(true))
            assertTrue(entry.highlightsEn.all { it.isNotBlank() })
            assertTrue(entry.highlightsRu.all { it.isNotBlank() })

            val combined = buildString {
                appendLine(entry.summaryEn)
                appendLine(entry.summaryRu)
                entry.highlightsEn.forEach(::appendLine)
                entry.highlightsRu.forEach(::appendLine)
            }
            assertFalse("Unicode ellipsis in ${entry.id}", combined.contains('\u2026'))
            for (token in forbiddenJargon) {
                assertFalse("Forbidden token '$token' found in catalog entry ${entry.id}", combined.contains(token))
            }
        }

        val arca = SuiteCatalog.ARCA
        val arcaEn = (arca.summaryEn + " " + arca.highlightsEn.joinToString(" ")).lowercase(enLocale)
        val arcaRu = (arca.summaryRu + " " + arca.highlightsRu.joinToString(" ")).lowercase(ruLocale)
        assertTrue("Arca EN must mention zero permissions", arcaEn.contains("zero permissions"))
        assertTrue("Arca EN must mention isolated sandbox/process", arcaEn.contains("isolated"))
        assertTrue("Arca RU must mention без разрешений", arcaRu.contains("без разрешений"))
        assertTrue("Arca RU must mention изолир", arcaRu.contains("изолир"))

        val filesRu = SuiteCatalog.byId("files")!!.highlightsRu.joinToString(" ")
        assertTrue("Files RU should use 'В редакции Standard'", filesRu.contains("В редакции Standard"))
        assertFalse("Files RU must not contain 'В standard'", filesRu.contains("В standard"))

        val notesEn = SuiteCatalog.byId("notes")!!.let { it.summaryEn + " " + it.highlightsEn.joinToString(" ") }
        val notesRu = SuiteCatalog.byId("notes")!!.let { it.summaryRu + " " + it.highlightsRu.joinToString(" ") }
        assertTrue("Notes EN should mention photo text recognition", notesEn.contains("text recognition from photos", ignoreCase = true))
        assertTrue("Notes RU should mention offline photo text recognition", notesRu.contains("распознавание текста с фото без интернета", ignoreCase = true))
        assertTrue("Notes EN should mention widgets", notesEn.contains("widgets", ignoreCase = true))

        val messagesEn = SuiteCatalog.byId("messages")!!.let { it.summaryEn + " " + it.highlightsEn.joinToString(" ") }
        val messagesRu = SuiteCatalog.byId("messages")!!.let { it.summaryRu + " " + it.highlightsRu.joinToString(" ") }
        assertTrue("Messages EN should mention +7/8 duplicate merging", messagesEn.contains("+7/8"))
        assertTrue("Messages RU should mention +7/8 duplicate merging", messagesRu.contains("дублей +7/8"))
    }

    // -------------------------------------------------------------------------
    // 2. CatalogScreen & CatalogAppRow pure-JVM helpers (w27-suite-catalog)
    // -------------------------------------------------------------------------

    @Test
    fun catalogScreen_filteringSummaryAndIssueResolutionHelpers() {
        val notesUpdate = itemState(SuiteCatalog.byId("notes")!!, isInstalled = true, installedVersion = "2.1.0", releaseVersion = "2.2.0")
        val filesInstalled = itemState(SuiteCatalog.byId("files")!!, isInstalled = true, installedVersion = "2.2.0", releaseVersion = "2.2.0")
        val arcaNotInstalled = itemState(SuiteCatalog.ARCA, isInstalled = false, installedVersion = null, releaseVersion = "0.8.1")
        val allApps = listOf(notesUpdate, filesInstalled, arcaNotInstalled)

        assertEquals(3, filterCatalogApps(allApps, CatalogFilter.ALL, "", enLocale).size)
        assertEquals(2, filterCatalogApps(allApps, CatalogFilter.INSTALLED, "", enLocale).size)
        assertEquals(listOf(notesUpdate), filterCatalogApps(allApps, CatalogFilter.UPDATES, "", enLocale))
        assertEquals(listOf(arcaNotInstalled), filterCatalogApps(allApps, CatalogFilter.ALL, "без разрешений", ruLocale))
        assertEquals(listOf(notesUpdate), filterCatalogApps(allApps, CatalogFilter.INSTALLED, "text recognition", enLocale))
        assertEquals(listOf(notesUpdate), filterCatalogApps(allApps, CatalogFilter.INSTALLED, "текста с фото", ruLocale))

        val rateLimitedUi = SuiteUiState(
            apps = listOf(
                itemState(SuiteCatalog.byId("notes")!!, true, "2.1.0", null, releaseError = UpdateFailureReason.RATE_LIMITED)
            )
        )
        assertEquals(UpdateFailureReason.RATE_LIMITED, resolveReleaseCheckIssue(rateLimitedUi))

        val mixedNetUi = SuiteUiState(
            apps = listOf(
                itemState(SuiteCatalog.byId("notes")!!, true, "2.1.0", null, releaseError = UpdateFailureReason.RATE_LIMITED),
                itemState(SuiteCatalog.byId("files")!!, true, "2.1.0", null, releaseError = UpdateFailureReason.NETWORK_ERROR)
            )
        )
        assertEquals(UpdateFailureReason.NETWORK_ERROR, resolveReleaseCheckIssue(mixedNetUi))
        assertNull(resolveReleaseCheckIssue(SuiteUiState(apps = allApps)))

        val ruNotice = buildOfflineVerificationNoticeText(isRu = true)
        val enNotice = buildOfflineVerificationNoticeText(isRu = false)
        assertTrue(ruNotice.contains("целостность и подпись файла"))
        assertTrue(enNotice.contains("file integrity and signature"))
        assertFalse(ruNotice.contains("SHA-256"))
        assertFalse(enNotice.contains("SHA-256"))

        assertEquals("Updates (3)", formatFilterUpdatesLabel("Updates", 3, enLocale))
        assertEquals("Updates", formatFilterUpdatesLabel("Updates", 0, enLocale))
        assertEquals("Updating: 2 of 4", buildUpdateQueueSummaryText(2, 4, isRu = false, locale = enLocale))
        assertEquals("Обновление: 4 из 4", buildUpdateQueueSummaryText(9, 4, isRu = true, locale = ruLocale))

        assertEquals("обновление", russianUpdateNoun(1))
        assertEquals("обновления", russianUpdateNoun(2))
        assertEquals("обновления", russianUpdateNoun(4))
        assertEquals("обновлений", russianUpdateNoun(5))
        assertEquals("обновлений", russianUpdateNoun(11))
        assertEquals("обновлений", russianUpdateNoun(14))
        assertEquals("обновление", russianUpdateNoun(21))

        assertEquals(
            "Installed 2 of 8 · 1 update",
            buildCatalogSummaryText(2, 8, 1, null, isRu = false, locale = enLocale)
        )
        assertEquals(
            "Установлено 2 из 8 · актуально",
            buildCatalogSummaryText(2, 8, 0, null, isRu = true, locale = ruLocale)
        )
        assertTrue(
            buildCatalogSummaryText(1, 8, 0, UpdateFailureReason.RATE_LIMITED, isRu = false, locale = enLocale)
                .contains("rate limit", ignoreCase = true)
        )
    }

    @Test
    fun catalogAppRow_pillsActionsProgressAndStatusHelpers() {
        assertEquals("tnum", CATALOG_TABULAR_NUMBERS)
        assertEquals(1.3f, CATALOG_LARGE_FONT_SCALE_THRESHOLD, 0.0001f)

        assertTrue(InstallStage.Downloading(10L, 100L).isActive())
        assertTrue(InstallStage.VerifyingSha256.isActive())
        assertTrue(InstallStage.VerifyingSignature.isActive())
        assertTrue(InstallStage.Installing.isActive())
        assertFalse(InstallStage.Idle.isActive())
        assertFalse(InstallStage.Installed.isActive())
        assertFalse(InstallStage.Error(InstallErrorKind.NETWORK_ERROR).isActive())

        assertNull(computeDownloadProgressFraction(50L, 0L))
        assertEquals(0.5f, computeDownloadProgressFraction(50L, 100L)!!, 0.0001f)
        assertEquals(1f, computeDownloadProgressFraction(200L, 100L)!!, 0.0001f)
        assertNull(computeDownloadPercent(50L, 0L))
        assertEquals(50, computeDownloadPercent(50L, 100L))
        assertEquals(100, computeDownloadPercent(200L, 100L))

        val updateItem = itemState(SuiteCatalog.byId("notes")!!, true, "2.1.0", "2.2.0", selectedEdition = AppEdition.OFFLINE)
        assertEquals(CatalogActionKind.UPDATE, resolveCatalogActionKind(updateItem))
        assertEquals("v2.1.0 → v2.2.0", buildAppStatusText(updateItem, isRu = false))
        val updatePills = buildCatalogRowPills(updateItem, isRu = false)
        assertEquals(2, updatePills.size)
        assertEquals("Offline", updatePills[0].label)
        assertEquals(CatalogPillTone.NEUTRAL, updatePills[0].tone)
        assertEquals("Update", updatePills[1].label)
        assertEquals(CatalogPillTone.ACCENT, updatePills[1].tone)

        val mismatchItem = itemState(
            SuiteCatalog.byId("files")!!,
            isInstalled = true,
            installedVersion = "2.1.0",
            releaseVersion = "2.2.0",
            selectedEdition = AppEdition.STANDARD,
            isOfficialSignature = false
        )
        val mismatchPillsRu = buildCatalogRowPills(mismatchItem, isRu = true)
        assertTrue(mismatchPillsRu.any { it.label == "Другая подпись" && it.tone == CatalogPillTone.WARNING })
        assertTrue(buildAppStatusText(mismatchItem, isRu = true).contains("проверьте подпись"))

        val arcaNotInstalled = itemState(SuiteCatalog.ARCA, isInstalled = false, installedVersion = null, releaseVersion = "0.8.1")
        assertEquals(CatalogActionKind.INSTALL, resolveCatalogActionKind(arcaNotInstalled))
        assertEquals("Not installed · v0.8.1", buildAppStatusText(arcaNotInstalled, isRu = false))
        val arcaPills = buildCatalogRowPills(arcaNotInstalled, isRu = true)
        assertEquals(1, arcaPills.size)
        assertEquals("Офлайн · 0 разрешений", arcaPills[0].label)

        val installedUpToDate = itemState(SuiteCatalog.byId("clock")!!, true, "2.2.0", "2.2.0")
        assertEquals(CatalogActionKind.OPEN, resolveCatalogActionKind(installedUpToDate))
        assertEquals("Installed · v2.2.0", buildAppStatusText(installedUpToDate, isRu = false))
    }

    // -------------------------------------------------------------------------
    // 3. AppDetailSheet, AppDetailEditionAndPipeline & SuiteHelpGuideScreen
    // -------------------------------------------------------------------------

    @Test
    fun appDetailSheet_actionsSanitizationAndReleaseUrlValidation() {
        assertEquals(500L, DETAIL_ACTION_DEBOUNCE_MS)
        assertEquals(10, DETAIL_CHANGELOG_PREVIEW_LIMIT)
        assertEquals(8000, DETAIL_CHANGELOG_MAX_CHARS)

        assertTrue(detailShouldRunAction(null, 100L))
        assertFalse(detailShouldRunAction(100L, 599L))
        assertTrue(detailShouldRunAction(100L, 600L))
        assertTrue(detailShouldRunAction(500L, 100L))

        val installedOffline = itemState(
            SuiteCatalog.byId("contacts")!!,
            isInstalled = true,
            installedVersion = "2.2.0",
            releaseVersion = "2.2.0",
            selectedEdition = AppEdition.STANDARD,
            detectedEdition = AppEdition.OFFLINE
        )
        assertTrue(detailIsSwitchingEdition(installedOffline, AppEdition.STANDARD))
        assertFalse(detailIsSwitchingEdition(installedOffline, AppEdition.OFFLINE))
        assertEquals(DetailPrimaryActionKind.SWITCH_EDITION, detailResolvePrimaryAction(installedOffline, AppEdition.STANDARD))
        assertEquals(DetailPrimaryActionKind.OPEN, detailResolvePrimaryAction(installedOffline, AppEdition.OFFLINE))
        assertTrue(detailCanOfferUninstallAction(installedOffline))

        val hubInstalled = itemState(SuiteCatalog.HUB, isInstalled = true, installedVersion = "2.2.0", releaseVersion = "2.2.0")
        assertFalse(detailCanOfferUninstallAction(hubInstalled))
        assertEquals("Pharos app catalog & updater", detailHeaderSubtitle(hubInstalled, isRu = false))
        assertEquals("Только офлайн · 0 разрешений", detailHeaderSubtitle(itemState(SuiteCatalog.ARCA, false, null, "0.8.1"), isRu = true))

        assertTrue(detailIsValidPackageId("team.pharos.contacts"))
        assertTrue(detailIsValidPackageId("org.arca.viewer"))
        assertFalse(detailIsValidPackageId("invalid"))
        assertFalse(detailIsValidPackageId("../team.pharos.contacts"))

        assertEquals("—", detailFormatVersionLabel("   "))
        assertEquals("v2.2.0", detailFormatVersionLabel("2.2.0"))
        assertEquals("v2.2.0", detailFormatVersionLabel("v2.2.0"))
        assertEquals("0 KB", detailFormatSizeBytes(0L, isRu = false, locale = enLocale))
        assertEquals("0 КБ", detailFormatSizeBytes(0L, isRu = true, locale = ruLocale))
        assertEquals("2.00 MB", detailFormatSizeBytes(2L * 1024L * 1024L, isRu = false, locale = enLocale))
        assertEquals("512 КБ", detailFormatSizeBytes(512L * 1024L, isRu = true, locale = ruLocale))

        assertEquals("2026-12-29", detailExtractIsoDate("2026-12-29T18:00:00Z"))
        assertTrue(detailFormatPublishedDate("2026-12-29T18:00:00Z", enLocale).contains("2026"))

        val sanitized = detailSanitizeChangelogText("## Release\r\n- Fix\u202E\u0000\uFEFF item\tnow")
        assertFalse(sanitized.contains('\u202E'))
        assertFalse(sanitized.contains('\u0000'))
        assertFalse(sanitized.contains('\uFEFF'))
        val blocks = detailParseChangelogBlocks(sanitized)
        assertEquals(2, blocks.size)
        assertEquals(DetailChangelogBlock.Heading(2, "Release"), blocks[0])
        assertEquals(DetailChangelogBlock.Bullet("Fix item now"), blocks[1])

        val validReleaseUrl = "https://github.com/$GITHUB_ORG/PharosNotes/releases/tag/v2.2.0"
        assertTrue(detailIsAllowedReleaseUrl(validReleaseUrl))
        assertFalse(detailIsAllowedReleaseUrl("http://github.com/$GITHUB_ORG/PharosNotes/releases"))
        assertFalse(detailIsAllowedReleaseUrl("https://evil.example/$GITHUB_ORG/PharosNotes/releases"))
        assertFalse(detailIsAllowedReleaseUrl("https://github.com/$GITHUB_ORG/PharosNotes/../other"))
        assertFalse(detailIsAllowedReleaseUrl("https://github.com/$GITHUB_ORG/PharosNotes/%2e%2e/other"))
        assertFalse(detailIsAllowedReleaseUrl("https://user@github.com/$GITHUB_ORG/PharosNotes/releases"))
        assertEquals(validReleaseUrl, detailValidateReleaseUrl(validReleaseUrl, SuiteCatalog.HUB.releasesUrl()))
        assertEquals(
            SuiteCatalog.HUB.releasesUrl(),
            detailValidateReleaseUrl("javascript:alert(1)", SuiteCatalog.HUB.releasesUrl())
        )
        assertEquals(
            "https://github.com/$GITHUB_ORG",
            detailValidateReleaseUrl("https://evil.example/a", "https://evil.example/b")
        )
    }

    @Test
    fun appDetailEditionAndPipeline_copyNotesStepsAndErrorSanitization() {
        assertEquals("Offline", detailEditionLabel(AppEdition.OFFLINE))
        assertEquals("Standard", detailEditionLabel(AppEdition.STANDARD))
        assertTrue(detailEditionDescription(AppEdition.OFFLINE, isRu = false).contains("No internet", ignoreCase = true))
        assertTrue(detailEditionDescription(AppEdition.STANDARD, isRu = true).contains("синхронизац", ignoreCase = true))

        assertTrue(detailOfflineUpdatesCalloutTitle(isRu = false).contains("Offline"))
        assertTrue(detailOfflineUpdatesCalloutTitle(isRu = true).contains("Офлайн"))
        val calloutEn = detailOfflineUpdatesCalloutBody(isRu = false)
        val calloutRu = detailOfflineUpdatesCalloutBody(isRu = true)
        assertTrue(calloutEn.contains("file integrity and signature"))
        assertTrue(calloutRu.contains("целостность и подпись файла"))
        assertFalse(calloutEn.contains("SHA-256"))
        assertFalse(calloutRu.contains("SHA-256"))
        assertTrue(detailEditionSwitchNote(isRu = false).contains("local data"))
        assertTrue(detailEditionSwitchNote(isRu = true).contains("локальных данных"))

        val fpLines = detailFormatFingerprintLines(OFFICIAL_CERT_SHA256_FORMATTED).lines()
        assertEquals(4, fpLines.size)

        assertEquals(0, detailPipelineActiveStepIndex(InstallStage.Downloading(10L, 20L)))
        assertEquals(1, detailPipelineActiveStepIndex(InstallStage.VerifyingSha256))
        assertEquals(2, detailPipelineActiveStepIndex(InstallStage.VerifyingSignature))
        assertEquals(3, detailPipelineActiveStepIndex(InstallStage.Installing))
        assertNull(detailDownloadProgressFraction(10L, 0L))
        assertEquals(0.25f, detailDownloadProgressFraction(25L, 100L)!!, 0.0001f)

        val stepsEn = detailBuildPipelineSteps(InstallStage.Downloading(1024L * 1024L, 2L * 1024L * 1024L), false, enLocale)
        assertEquals(4, stepsEn.size)
        assertTrue(stepsEn[0].contains("1.00 MB / 2.00 MB"))
        assertTrue(stepsEn.none { it.contains("SHA-256") })
        val stepsRu = detailBuildPipelineSteps(InstallStage.VerifyingSha256, true, ruLocale)
        assertEquals(4, stepsRu.size)
        assertTrue(stepsRu.none { it.contains("SHA-256") })

        for (kind in InstallErrorKind.entries) {
            val titleEn = detailInstallErrorTitle(kind, isRu = false)
            val titleRu = detailInstallErrorTitle(kind, isRu = true)
            val bodyEn = detailInstallErrorBody(kind, "", isRu = false)
            val bodyRu = detailInstallErrorBody(kind, "", isRu = true)
            assertTrue(titleEn.isNotBlank() && titleRu.isNotBlank())
            assertTrue(bodyEn.isNotBlank() && bodyRu.isNotBlank())
            assertFalse("Raw SHA-256 leaked in error $kind", (titleEn + titleRu + bodyEn + bodyRu).contains("SHA-256"))
        }

        assertEquals("", detailSanitizeErrorDetail("/data/user/0/team.pharos.suite/cache/app.apk"))
        assertEquals("", detailSanitizeErrorDetail("C:\\Users\\example\\secret.apk"))
        assertEquals("", detailSanitizeErrorDetail("java.io.IOException: failed"))
        assertEquals("Package conflict", detailSanitizeErrorDetail("  Package\n\tconflict\u202E "))
    }

    @Test
    fun suiteHelpGuide_isolatesRawApiAndCryptoConstantsIntoCollapsedTechnicalDetails() {
        assertTrue(suiteHelpIsRussianLocale(ruLocale))
        assertFalse(suiteHelpIsRussianLocale(enLocale))
        assertEquals("Справка и руководство", suiteHelpScreenTitle(true))
        assertEquals("Help & guide", suiteHelpScreenTitle(false))

        val enSections = buildSuiteGuideSections(isRu = false)
        val ruSections = buildSuiteGuideSections(isRu = true)
        assertEquals(buildEnglishSuiteGuideSections(), enSections)
        assertEquals(buildRussianSuiteGuideSections(), ruSections)
        assertEquals("EN/RU guide section IDs must match 1:1", enSections.map { it.id }, ruSections.map { it.id })
        for (i in enSections.indices) {
            assertEquals(
                "EN/RU item IDs mismatch in section ${enSections[i].id}",
                enSections[i].items.map { it.id },
                ruSections[i].items.map { it.id }
            )
        }

        val rawApiCryptoTokens = listOf(
            "SHA-256",
            "SHA256SUMS.txt",
            "APK Signing Scheme",
            "GitHub Releases",
            "PackageInstaller",
            "FLAG_IMMUTABLE",
            "FLAG_SECURE",
            "REQUEST_INSTALL_PACKAGES",
            "POST_NOTIFICATIONS",
            "android.permission.INTERNET",
            "allowBackup",
            "usesCleartextTraffic",
            "sha256sum",
            "apksigner",
            "org.arca.viewer",
            "E2EE"
        )
        val expectedTechnicalTokens = listOf(
            "SHA-256",
            "SHA256SUMS.txt",
            "APK Signing Scheme",
            "GitHub Releases",
            "PackageInstaller",
            "FLAG_IMMUTABLE",
            "FLAG_SECURE",
            "REQUEST_INSTALL_PACKAGES",
            "POST_NOTIFICATIONS",
            "android.permission.INTERNET",
            "allowBackup",
            "usesCleartextTraffic",
            "sha256sum",
            "apksigner",
            "org.arca.viewer",
            OFFICIAL_CERT_SHA256_FORMATTED,
            ARCA_OFFICIAL_CERT_SHA256_FORMATTED
        )

        for ((lang, sections) in listOf("EN" to enSections, "RU" to ruSections)) {
            val techSections = sections.filter { it.id == SUITE_HELP_TECHNICAL_DETAILS_SECTION_ID }
            assertEquals("$lang must have exactly one technical_details section", 1, techSections.size)
            val techSection = techSections.single()
            assertFalse("$lang technical_details must start collapsed", techSection.initiallyExpanded)

            val techBlob = flattenGuideSectionText(techSection)
            for (token in expectedTechnicalTokens) {
                assertTrue("$lang technical_details must document $token", techBlob.contains(token))
            }

            val primarySections = sections.filter { it.id != SUITE_HELP_TECHNICAL_DETAILS_SECTION_ID }
            assertEquals("$lang should have 5 primary sections", 5, primarySections.size)
            for (section in primarySections) {
                val blob = flattenGuideSectionText(section)
                assertFalse("$lang/${section.id} must not contain '...'", blob.contains("..."))
                assertFalse("$lang/${section.id} must not contain Unicode ellipsis", blob.contains('\u2026'))
                for (token in rawApiCryptoTokens) {
                    assertFalse(
                        "$lang primary section '${section.id}' leaked raw token '$token'",
                        blob.contains(token)
                    )
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. UpdatesAndChangelogScreen & UpdatesChangelogSheets (w27-suite-updates)
    // -------------------------------------------------------------------------

    @Test
    fun updatesScreen_scheduleDebounceStatusAndFormattingHelpers() {
        assertEquals(600L, UPDATES_ACTION_DEBOUNCE_MS)
        assertEquals(1.3f, UPDATES_LARGE_FONT_SCALE_THRESHOLD, 0.0001f)
        assertEquals(5, UPDATES_SCHEDULE_OPTIONS.size)

        assertTrue(updatesIsRussianLocale(ruLocale))
        assertFalse(updatesIsRussianLocale(enLocale))
        assertEquals("ru", resolveUpdatesFormattingLocale(isRu = true, systemLocale = enLocale).language)
        assertEquals("en", resolveUpdatesFormattingLocale(isRu = false, systemLocale = ruLocale).language)

        assertTrue(updatesShouldRunDebouncedAction(100L, -1L))
        assertFalse(updatesShouldRunDebouncedAction(699L, 100L))
        assertTrue(updatesShouldRunDebouncedAction(700L, 100L))
        assertTrue(updatesShouldRunDebouncedAction(50L, 500L))

        val hubUpdate = itemState(SuiteCatalog.HUB, isInstalled = true, installedVersion = "2.1.0", releaseVersion = "2.2.0")
        val notesUpToDate = itemState(SuiteCatalog.byId("notes")!!, isInstalled = true, installedVersion = "2.2.0", releaseVersion = "2.2.0")
        val filesUpdate = itemState(SuiteCatalog.byId("files")!!, isInstalled = true, installedVersion = "2.1.0", releaseVersion = "2.2.0")
        val stateWithUpdates = SuiteUiState(apps = listOf(notesUpToDate, filesUpdate), hubState = hubUpdate)

        assertEquals(listOf(hubUpdate, filesUpdate), collectPendingUpdateItems(stateWithUpdates))
        assertEquals(listOf(notesUpToDate), collectUpToDateInstalledItems(stateWithUpdates))
        assertEquals(UpdatesSummaryStatusKind.UPDATES_AVAILABLE, resolveUpdatesSummaryKind(stateWithUpdates, null))
        assertEquals(
            UpdatesSummaryStatusKind.REFRESHING,
            resolveUpdatesSummaryKind(stateWithUpdates.copy(isRefreshing = true), null)
        )
        assertEquals(
            UpdatesSummaryStatusKind.NO_APPS_INSTALLED,
            resolveUpdatesSummaryKind(SuiteUiState(), null)
        )

        val feedErrorState = SuiteUiState(
            apps = listOf(
                itemState(SuiteCatalog.byId("notes")!!, true, "2.1.0", null, releaseError = UpdateFailureReason.BLOCKED_URL)
            )
        )
        val issue = resolveUpdatesReleaseIssue(feedErrorState)
        assertEquals(UpdateFailureReason.INVALID_RESPONSE, issue)
        assertEquals(UpdatesSummaryStatusKind.FEED_ERROR, resolveUpdatesSummaryKind(feedErrorState, issue))

        assertEquals("7 days", formatUpdatesIntervalLabel(UpdateCheckInterval.EVERY_7_DAYS, false))
        assertEquals("21 день", formatUpdatesIntervalLabel(UpdateCheckInterval.EVERY_21_DAYS, true))
        assertEquals("Вручную", formatUpdatesIntervalLabel(UpdateCheckInterval.DISABLED, true))

        assertEquals("Downloading: 50%", formatUpdatesActiveStage(InstallStage.Downloading(50L, 100L), false))
        assertEquals("Проверка целостности файла", formatUpdatesActiveStage(InstallStage.VerifyingSha256, true))
        assertEquals("Verifying file integrity", formatUpdatesActiveStage(InstallStage.VerifyingSha256, false))
        assertFalse(formatUpdatesActiveStage(InstallStage.VerifyingSha256, false)!!.contains("SHA-256"))
        assertNull(formatUpdatesActiveStage(InstallStage.Idle, false))

        assertEquals("v2.1.0 → v2.2.0", formatUpdatesVersionTransition("2.1.0", "v2.2.0"))
        assertEquals("Офлайн", formatUpdatesEditionLabel(AppEdition.OFFLINE, true))
        assertEquals("Standard", formatUpdatesEditionLabel(AppEdition.STANDARD, false))
        assertNull(formatUpdatesLastCheckedTimestamp(0L, enLocale, ZoneOffset.UTC))
        assertNotNull(formatUpdatesLastCheckedTimestamp(Instant.parse("2026-12-29T12:00:00Z").toEpochMilli(), enLocale, ZoneOffset.UTC))
        assertEquals("Suite", formatUpdatesShortFilterLabel(SuiteCatalog.HUB))
        assertEquals("Notes", formatUpdatesShortFilterLabel(SuiteCatalog.byId("notes")!!))
    }

    @Test
    fun updatesChangelogSheets_urlAllowlistControlBidiAndLocalPathSanitization() {
        assertEquals(8_000, CHANGELOG_MAX_DISPLAY_CHARS)
        assertEquals(180, CHANGELOG_PREVIEW_MAX_CHARS)
        assertEquals("github.com", CHANGELOG_ALLOWED_GITHUB_HOST)
        assertEquals(GITHUB_ORG, CHANGELOG_ALLOWED_GITHUB_ORG)

        val stripped = stripChangelogControlAndBidiChars("Line1\r\nLine2\u202E\u200B\u061C\uFEFF\u0007\u2028Line3")
        assertEquals("Line1\nLine2\nLine3", stripped)

        val validUrl = "https://github.com/$GITHUB_ORG/PharosSuite/releases/tag/v2.2.0"
        assertEquals(validUrl, validateChangelogGitHubUrl("  $validUrl  "))
        assertNull(validateChangelogGitHubUrl("http://github.com/$GITHUB_ORG/PharosSuite/releases/tag/v2.2.0"))
        assertNull(validateChangelogGitHubUrl("https://github.com/other-org/PharosSuite/releases/tag/v2.2.0"))
        assertNull(validateChangelogGitHubUrl("https://github.com/$GITHUB_ORG/PharosSuite/releases?token=secret"))
        assertNull(validateChangelogGitHubUrl("https://github.com/$GITHUB_ORG/PharosSuite/releases#frag"))
        assertNull(validateChangelogGitHubUrl("https://github.com:443/$GITHUB_ORG/PharosSuite/releases"))
        assertNull(validateChangelogGitHubUrl("https://github.com/$GITHUB_ORG/PharosSuite/releases/../evil"))
        assertNull(validateChangelogGitHubUrl("https://github.com/$GITHUB_ORG/PharosSuite/%2e%2e/evil"))
        assertNull(validateChangelogGitHubUrl("javascript:alert(1)"))

        val dirtyChangelog = """
            ## What's New
            - Verified release $validUrl
            - Blocked tracker https://evil.example/track?id=1 and file:///etc/passwd
            - Leak C:\Users\example\secret.txt and \\server\share\private.txt
            - Unix /Users/example/keys.pem /data/data/team.pharos.suite/db ~/private/notes.md
            1. Clean ordered item with **bold** and `code`
        """.trimIndent()

        val cleanText = sanitizeChangelogDisplayText(dirtyChangelog)
        assertTrue("Safe GitHub release URL should remain", cleanText.contains(validUrl))
        assertFalse("External URL must be stripped", cleanText.contains("evil.example"))
        assertFalse("file:// URI must be stripped", cleanText.contains("file://"))
        assertFalse("Windows path must be stripped", cleanText.contains("C:\\Users"))
        assertFalse("UNC path must be stripped", cleanText.contains("\\\\server"))
        assertFalse("macOS user path must be stripped", cleanText.contains("/Users/example"))
        assertFalse("Android data path must be stripped", cleanText.contains("/data/data/"))
        assertFalse("Home path must be stripped", cleanText.contains("~/private"))

        val blocks = parseChangelogBlocks(dirtyChangelog)
        assertTrue(blocks.first() is ChangelogBlock.Heading)
        assertTrue(blocks.any { it is ChangelogBlock.Bullet && it.marker == "•" })
        assertTrue(blocks.any { it is ChangelogBlock.Bullet && it.marker == "1." })

        val preview = buildChangelogPreviewSnippet("## Heading\n- **Fast** update `v2.2.0`")
        assertEquals("Fast update v2.2.0", preview)

        assertEquals("v2.2.0", formatChangelogVersionTag("2.2.0\u202E"))
        assertEquals("", formatChangelogVersionTag("   "))
        assertTrue(formatChangelogPublishedDate("2026-12-29T10:00:00Z", isRu = false, systemLocale = enLocale).contains("2026"))

        val notesEntry = SuiteCatalog.byId("notes")!!
        val release = GitHubReleaseInfo(
            tagName = "v2.2.0",
            versionName = "2.2.0",
            title = "Pharos Notes 2.2.0",
            htmlUrl = "https://github.com/$GITHUB_ORG/PharosNotes/releases/tag/v2.2.0",
            publishedAtIso = "2026-12-29T10:00:00Z",
            sanitizedChangelog = "Release notes",
            assets = listOf(
                GitHubReleaseAsset("app-notes-offline-release.apk", 5L * 1024L * 1024L, "https://github.com/$GITHUB_ORG/PharosNotes/releases/download/v2.2.0/app-notes-offline-release.apk"),
                GitHubReleaseAsset("app-notes-standard-release.apk", 6L * 1024L * 1024L, "https://github.com/$GITHUB_ORG/PharosNotes/releases/download/v2.2.0/app-notes-standard-release.apk")
            )
        )
        assertEquals(
            "Offline: 5.0 MB · Standard: 6.0 MB",
            formatChangelogApkSizesSummary(notesEntry, release, isRu = false, systemLocale = enLocale)
        )
        assertEquals("5.0 MB", formatChangelogMegabytes(5L * 1024L * 1024L, isRu = false, systemLocale = enLocale))

        val olderRelease = release.copy(tagName = "v2.1.0", versionName = "2.1.0", publishedAtIso = "2026-12-01T10:00:00Z")
        val uiForAggregate = SuiteUiState(
            apps = listOf(
                itemState(notesEntry, true, "2.1.0", "2.2.0").copy(recentReleases = listOf(olderRelease, release, release))
            ),
            selectedChangelogAppId = "notes"
        )
        val aggregated = aggregateChangelogEntries(uiForAggregate)
        assertEquals(2, aggregated.size)
        assertEquals("notes:v2.2.0", aggregated[0].key)
        assertEquals("notes:v2.1.0", aggregated[1].key)
    }

    // -------------------------------------------------------------------------
    // 5. SuiteSettingsScreen & SuiteSettingsSections (w27-suite-settings)
    // -------------------------------------------------------------------------

    @Test
    fun suiteSettings_scheduleEditionFormattingAndAuditHelpers() {
        assertEquals(1.3f, SUITE_SETTINGS_LARGE_FONT_SCALE, 0.0001f)
        assertEquals(5, SUITE_SETTINGS_UPDATE_INTERVAL_OPTIONS.size)
        assertEquals(50, SUITE_SETTINGS_MAX_VISIBLE_AUDIT_ENTRIES)
        assertEquals(8, SUITE_SETTINGS_CERT_PAIRS_PER_LINE)
        assertTrue(SUITE_SETTINGS_ALLOWED_HOSTS.contains("api.github.com"))
        assertTrue(SUITE_SETTINGS_ALLOWED_HOSTS.contains("github.com"))

        assertTrue(suiteSettingsIsRussianLocale(ruLocale))
        assertFalse(suiteSettingsIsRussianLocale(enLocale))
        assertEquals("ru", suiteSettingsResolveFormattingLocale(true, enLocale).language)
        assertEquals("en", suiteSettingsResolveFormattingLocale(false, ruLocale).language)
        assertEquals("Да", suiteSettingsText(true, "Да", "Yes"))
        assertEquals("Yes", suiteSettingsText(false, "Да", "Yes"))

        assertEquals(4, suiteSettingsThemeSelectorColumns(1.0f))
        assertEquals(2, suiteSettingsThemeSelectorColumns(1.3f))
        assertEquals(4, suiteSettingsThemeSelectorColumns(Float.NaN))

        assertEquals("Раз в 7 дней", suiteSettingsIntervalLabel(UpdateCheckInterval.EVERY_7_DAYS, isRu = true))
        assertEquals("Every 14 days", suiteSettingsIntervalLabel(UpdateCheckInterval.EVERY_14_DAYS, isRu = false))
        assertEquals("Раз в 21 день", suiteSettingsIntervalLabel(UpdateCheckInterval.EVERY_21_DAYS, isRu = true))
        assertEquals("Выключено", suiteSettingsIntervalLabel(UpdateCheckInterval.DISABLED, isRu = true))
        assertEquals("Off", suiteSettingsIntervalLabel(UpdateCheckInterval.DISABLED, isRu = false))

        assertEquals("Офлайн", suiteSettingsEditionLabel(AppEdition.OFFLINE, isRu = true))
        assertEquals("Standard", suiteSettingsEditionLabel(AppEdition.STANDARD, isRu = false))
        assertEquals("lava.top", suiteSettingsSupportHost("https://app.lava.top/pharos"))
        assertEquals("lava.top", suiteSettingsSupportHost("not a valid uri"))
        assertEquals("2.2.0 · Standard", suiteSettingsBuildVersionMeta(" 2.2.0 ", " Standard "))

        assertEquals("0 B", suiteSettingsFormatByteSize(-10L, enLocale))
        assertEquals("512 Б", suiteSettingsFormatByteSize(512L, ruLocale))
        assertEquals("2.0 KB", suiteSettingsFormatByteSize(2048L, enLocale))
        assertEquals("3.0 MB", suiteSettingsFormatByteSize(3L * 1024L * 1024L, enLocale))
        assertEquals("1.00 GB", suiteSettingsFormatByteSize(1024L * 1024L * 1024L, enLocale))

        val fpLines = suiteSettingsFormatFingerprintLines(OFFICIAL_CERT_SHA256_FORMATTED).lines()
        assertEquals(4, fpLines.size)

        val e1 = auditEntry(timestampMillis = 1_700_000_000_000L, statusCode = 200, blocked = false)
        val e2 = auditEntry(timestampMillis = 1_700_000_050_000L, statusCode = 0, blocked = true)
        val e3 = auditEntry(timestampMillis = 1_700_000_010_000L, statusCode = 0, blocked = false)
        val sorted = suiteSettingsSortAuditEntries(listOf(e1, e2, e3))
        assertEquals(listOf(e2, e3, e1), sorted)

        assertEquals("0 entries", suiteSettingsAuditSummary(0, 0, isRu = false))
        assertEquals("0 записей", suiteSettingsAuditSummary(0, 0, isRu = true))
        assertEquals("3 · blocked: 1", suiteSettingsAuditSummary(3, 1, isRu = false))
        assertEquals("3 · заблок.: 1", suiteSettingsAuditSummary(3, 1, isRu = true))
        assertEquals("4", suiteSettingsAuditSummary(4, 0, isRu = false))

        assertEquals("200", suiteSettingsAuditStatusLabel(e1, isRu = false))
        assertEquals("Blocked", suiteSettingsAuditStatusLabel(e2, isRu = false))
        assertEquals("Заблок.", suiteSettingsAuditStatusLabel(e2, isRu = true))
        assertEquals("Ошибка", suiteSettingsAuditStatusLabel(e3, isRu = true))

        assertEquals("—", suiteSettingsFormatAuditTimestamp(0L, enLocale, ZoneOffset.UTC))
        assertEquals(
            "12/29 12:34:56",
            suiteSettingsFormatAuditTimestamp(Instant.parse("2026-12-29T12:34:56Z").toEpochMilli(), enLocale, ZoneOffset.UTC)
        )
        assertEquals(
            "29.12 12:34:56",
            suiteSettingsFormatAuditTimestamp(Instant.parse("2026-12-29T12:34:56Z").toEpochMilli(), ruLocale, ZoneOffset.UTC)
        )
        assertEquals(
            "12/29 12:34:56 · 2.0 KB · 42 ms",
            suiteSettingsFormatAuditMetaLine("12/29 12:34:56", "2.0 KB", 42L, isRu = false)
        )
        assertEquals(
            "29.12 12:34:56 · 2,0 КБ",
            suiteSettingsFormatAuditMetaLine("29.12 12:34:56", "2,0 КБ", 0L, isRu = true)
        )
    }

    // -------------------------------------------------------------------------
    // 6. Static compliance gates across all W27 files & EN/RU strings.xml
    // -------------------------------------------------------------------------

    @Test
    fun suiteSettingsAndDetailAndUpdates_enforceSubtitleMaxLines6AndZeroSingleLineTruncation() {
        val settingsScreen = resolveSourceFile("app-suite/src/main/java/team/pharos/suite/ui/SuiteSettingsScreen.kt")
            .readText(Charsets.UTF_8)
        val settingsSections = resolveSourceFile("app-suite/src/main/java/team/pharos/suite/ui/SuiteSettingsSections.kt")
            .readText(Charsets.UTF_8)
        val detailSheet = resolveSourceFile("app-suite/src/main/java/team/pharos/suite/ui/AppDetailSheet.kt")
            .readText(Charsets.UTF_8)
        val detailEdition = resolveSourceFile("app-suite/src/main/java/team/pharos/suite/ui/AppDetailEditionAndPipeline.kt")
            .readText(Charsets.UTF_8)
        val updatesScreen = resolveSourceFile("app-suite/src/main/java/team/pharos/suite/ui/UpdatesAndChangelogScreen.kt")
            .readText(Charsets.UTF_8)

        val rowChecks = listOf(
            "SuiteSettingsScreen.kt" to settingsScreen,
            "SuiteSettingsSections.kt" to settingsSections,
            "AppDetailSheet.kt" to detailSheet,
            "AppDetailEditionAndPipeline.kt" to detailEdition,
            "UpdatesAndChangelogScreen.kt" to updatesScreen
        )
        for ((name, source) in rowChecks) {
            val rowCalls = extractFunctionCalls(source, Regex("""\bPharosListRow\s*\("""))
            assertTrue("Expected at least 1 PharosListRow call in $name", rowCalls.isNotEmpty())
            for (call in rowCalls) {
                assertTrue(
                    "Every PharosListRow in $name must specify subtitleMaxLines = 6: $call",
                    Regex("""\bsubtitleMaxLines\s*=\s*6\b""").containsMatchIn(call)
                )
            }
            assertFalse("$name must not contain maxLines = 1", Regex("""\bmaxLines\s*=\s*1\b""").containsMatchIn(source))
            assertFalse("$name must not contain softWrap = false", Regex("""\bsoftWrap\s*=\s*false\b""").containsMatchIn(source))
            assertFalse("$name must not use deprecated ChevronRight", source.contains("ChevronRight"))
        }

        assertTrue(
            "SuiteSettingsScreen.kt toggle rows must use Role.Switch + null Switch callback",
            settingsScreen.contains("role = Role.Switch") && settingsScreen.contains("onCheckedChange = null")
        )
        assertTrue(
            "SuiteSettingsScreen.kt must use AutoMirrored NavigateNext",
            settingsScreen.contains("Icons.AutoMirrored.Rounded.NavigateNext")
        )
    }

    @Test
    fun stringsXmlEnAndRu_haveStrictOneToOneParityMatchingPlaceholdersAndZeroEllipsis() {
        val enStrings = parseAndroidStringsXml(resolveSourceFile("app-suite/src/main/res/values/strings.xml"))
        val ruStrings = parseAndroidStringsXml(resolveSourceFile("app-suite/src/main/res/values-ru/strings.xml"))

        assertTrue("Expected at least 80 strings in app-suite EN strings.xml", enStrings.size >= 80)
        assertEquals("EN and RU strings.xml keys must match 1:1", enStrings.keys, ruStrings.keys)

        val formatSpecifierRegex = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")
        for ((key, enVal) in enStrings) {
            val ruVal = ruStrings.getValue(key)
            assertFalse("EN string '$key' must not contain '...'", enVal.contains("..."))
            assertFalse("RU string '$key' must not contain '...'", ruVal.contains("..."))
            assertFalse("EN string '$key' must not contain Unicode ellipsis", enVal.contains('\u2026'))
            assertFalse("RU string '$key' must not contain Unicode ellipsis", ruVal.contains('\u2026'))
            assertFalse("EN string '$key' must not expose raw SHA-256", enVal.contains("SHA-256"))
            assertFalse("RU string '$key' must not expose raw SHA-256", ruVal.contains("SHA-256"))
            assertFalse("EN string '$key' must not expose raw E2EE", enVal.contains("E2EE"))
            assertFalse("RU string '$key' must not expose raw E2EE", ruVal.contains("E2EE"))

            val enSpecs = formatSpecifierRegex.findAll(enVal).map { it.value }.sorted().toList()
            val ruSpecs = formatSpecifierRegex.findAll(ruVal).map { it.value }.sorted().toList()
            assertEquals("Format specifiers mismatch for string key '$key'", enSpecs, ruSpecs)
        }
    }

    @Test
    fun wave27TargetKotlinFiles_areStrictlyWithin800LocAndSecurityCompliant() {
        val targetFiles = listOf(
            "app-suite/src/main/java/team/pharos/suite/catalog/SuiteCatalog.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/CatalogScreen.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/CatalogAppRow.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/AppDetailSheet.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/AppDetailEditionAndPipeline.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/SuiteHelpGuideScreen.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/UpdatesAndChangelogScreen.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/UpdatesChangelogSheets.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/SuiteSettingsScreen.kt",
            "app-suite/src/main/java/team/pharos/suite/ui/SuiteSettingsSections.kt"
        )
        val logCallRegex = Regex("""\bLog\.[vdiwe]\s*\(""")
        val worldModeRegex = Regex("""\bMODE_WORLD_""")

        for (relPath in targetFiles) {
            val file = resolveSourceFile(relPath)
            val lines = file.readLines(Charsets.UTF_8)
            assertTrue("$relPath exceeds 800 LOC (${lines.size})", lines.size <= 800)
            val text = lines.joinToString("\n")
            assertFalse("$relPath must not contain Log.* calls", logCallRegex.containsMatchIn(text))
            assertFalse("$relPath must not contain MODE_WORLD_*", worldModeRegex.containsMatchIn(text))
            assertFalse("$relPath must not contain FLAG_MUTABLE", text.contains("FLAG_MUTABLE"))
            assertFalse("$relPath must not contain USE_EXACT_ALARM", text.contains("USE_EXACT_ALARM"))
            assertFalse("$relPath must not contain 'В standard' typo", text.contains("В standard"))
            assertFalse("$relPath must not contain maxLines = 1", Regex("""\bmaxLines\s*=\s*1\b""").containsMatchIn(text))
            assertFalse("$relPath must not contain softWrap = false", Regex("""\bsoftWrap\s*=\s*false\b""").containsMatchIn(text))
        }
    }

    private fun itemState(
        entry: SuiteAppEntry,
        isInstalled: Boolean,
        installedVersion: String?,
        releaseVersion: String?,
        selectedEdition: AppEdition = if (entry.supportsOfflineEdition) AppEdition.OFFLINE else AppEdition.STANDARD,
        detectedEdition: AppEdition? = if (isInstalled) selectedEdition else null,
        isOfficialSignature: Boolean = isInstalled,
        releaseError: UpdateFailureReason? = null
    ): SuiteAppItemState {
        val status = InstalledAppStatus(
            packageId = entry.packageId,
            isInstalled = isInstalled,
            versionName = installedVersion,
            versionCode = if (isInstalled) 10L else 0L,
            detectedEdition = detectedEdition,
            isOfficialSignature = isOfficialSignature,
            signerSha256Hex = if (isInstalled) "0".repeat(64) else null
        )
        val release = releaseVersion?.let { version ->
            GitHubReleaseInfo(
                tagName = if (version.startsWith("v")) version else "v$version",
                versionName = version,
                title = "${entry.displayName} $version",
                htmlUrl = "${entry.releasesUrl()}/tag/v$version",
                publishedAtIso = "2026-12-29T00:00:00Z",
                sanitizedChangelog = "Release notes",
                assets = emptyList()
            )
        }
        return SuiteAppItemState(
            entry = entry,
            installed = status,
            latestRelease = release,
            recentReleases = listOfNotNull(release),
            selectedEdition = selectedEdition,
            releaseError = releaseError
        )
    }

    private fun auditEntry(
        timestampMillis: Long,
        statusCode: Int,
        blocked: Boolean
    ): NetworkAuditEntry = NetworkAuditEntry(
        timestampMillis = timestampMillis,
        method = "GET",
        host = "api.github.com",
        sanitizedPath = "/repos/$GITHUB_ORG/PharosSuite/releases/latest",
        requestBytes = 0L,
        responseBytes = 2048L,
        statusCode = statusCode,
        durationMs = 42L,
        providerType = "github",
        blocked = blocked
    )

    private fun flattenGuideSectionText(section: PharosGuideSection): String = buildString {
        appendLine(section.title)
        section.summary?.let(::appendLine)
        for (item in section.items) {
            appendLine(item.title)
            appendLine(item.body)
            item.keywords.forEach(::appendLine)
            item.table?.let { table ->
                table.headers.forEach(::appendLine)
                table.rows.forEach { row -> row.forEach(::appendLine) }
                table.caption?.let(::appendLine)
            }
            item.callout?.let { callout ->
                callout.title?.let(::appendLine)
                appendLine(callout.body)
            }
            item.codeExamples.forEach { ex ->
                appendLine(ex.code)
                ex.label?.let(::appendLine)
                ex.caption?.let(::appendLine)
            }
        }
    }

    private fun extractFunctionCalls(source: String, startPattern: Regex): List<String> {
        val result = mutableListOf<String>()
        for (match in startPattern.findAll(source)) {
            val openIndex = match.range.last
            var depth = 0
            var closeIndex = -1
            for (i in openIndex until source.length) {
                when (source[i]) {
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
            assertTrue("Unbalanced parentheses for call starting at ${match.range.first}", closeIndex > openIndex)
            result.add(source.substring(match.range.first, closeIndex + 1))
        }
        return result
    }

    private fun parseAndroidStringsXml(file: File): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>(nodes.length)
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            assertTrue("Blank string name in ${file.name}", name.isNotBlank())
            assertFalse("Duplicate string key '$name' in ${file.name}", map.containsKey(name))
            map[name] = element.textContent
        }
        return map
    }

    private fun resolveSourceFile(repoRelPath: String): File {
        val moduleRelPath = repoRelPath.removePrefix("app-suite/")
        val candidates = listOf(
            File(moduleRelPath),
            File(repoRelPath),
            File("..", repoRelPath)
        )
        val found = candidates.firstOrNull { it.isFile }
        assertNotNull("Could not locate $repoRelPath from working dir ${File(".").absolutePath}", found)
        return found!!
    }
}
