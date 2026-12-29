package team.pharos.contacts

import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.DuplicateCluster
import team.pharos.common.DuplicateDetector
import team.pharos.common.DuplicateReason
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry
import team.pharos.contacts.data.BirthdayBucket
import team.pharos.contacts.data.BirthdaysHelper
import team.pharos.contacts.ui.BIRTHDAYS_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.BIRTHDAY_MONTHS_THRESHOLD_DAYS
import team.pharos.contacts.ui.BIRTHDAY_UPCOMING_MAX_DAYS
import team.pharos.contacts.ui.BirthdayCountdown
import team.pharos.contacts.ui.BirthdayCountdownKind
import team.pharos.contacts.ui.BirthdayDisplayGroup
import team.pharos.contacts.ui.BirthdayQuickAction
import team.pharos.contacts.ui.BirthdayQuickActionState
import team.pharos.contacts.ui.CONTENT_TYPE_BIRTHDAY_GROUP_HEADER
import team.pharos.contacts.ui.CONTENT_TYPE_BIRTHDAY_ROW
import team.pharos.contacts.ui.CONTENT_TYPE_BIRTHDAY_SYNC_ACTION
import team.pharos.contacts.ui.CONTENT_TYPE_DUPLICATE_CLUSTER
import team.pharos.contacts.ui.CONTENT_TYPE_DUPLICATE_SAFETY_NOTE
import team.pharos.contacts.ui.CONTENT_TYPE_SIM_CONTACT_ROW
import team.pharos.contacts.ui.DUPLICATES_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.TransferHubSection
import team.pharos.contacts.ui.birthdayCalendarEventBoundsUtc
import team.pharos.contacts.ui.birthdayDisplayGroupFor
import team.pharos.contacts.ui.birthdayRowItemKey
import team.pharos.contacts.ui.buildBirthdayQuickActionStates
import team.pharos.contacts.ui.buildDuplicateMergeSummary
import team.pharos.contacts.ui.buildDuplicateSourcePreviews
import team.pharos.contacts.ui.buildEncryptedBackupFooter
import team.pharos.contacts.ui.buildEnglishGuideSections
import team.pharos.contacts.ui.buildRussianGuideSections
import team.pharos.contacts.ui.buildTransferSyncSubtitle
import team.pharos.contacts.ui.classifyBirthdayCountdown
import team.pharos.contacts.ui.collectUniqueMergeNames
import team.pharos.contacts.ui.duplicateClusterItemKey
import team.pharos.contacts.ui.formatBirthdayPrimaryPhone
import team.pharos.contacts.ui.formatSimPhoneNumber
import team.pharos.contacts.ui.formatSimSummary
import team.pharos.contacts.ui.groupUpcomingBirthdays
import team.pharos.contacts.ui.sanitizeSimUnavailableReason
import team.pharos.contacts.ui.shouldUseSideBySideMergePreview
import team.pharos.design.components.PharosGuideSection

class ContactsWave16Test {

    // --- P1-C2: Unified Transfer Hub & Retired Duplicate VaultBackupScreen Route ---

    @Test
    fun pharosContactsNav_retiresVaultBackupScreenAndRoutesAllTransferEntriesToTransferHub() {
        val navFile = resolveSourceFile("ui/PharosContactsNav.kt")
        val navSource = navFile.readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(navSource)
        val uiDir = requireNotNull(navFile.parentFile)
        val packageRoot = requireNotNull(uiDir.parentFile)

        assertFalse(
            "PharosContactsNav must not open or reference VaultBackupScreen directly",
            navSource.contains("VaultBackupScreen") || sanitized.contains("VaultBackupScreen")
        )
        assertFalse(
            "PharosContactsNav must not keep showVaultBackup state flag",
            sanitized.contains("showVaultBackup")
        )
        assertFalse(
            "Retired VaultBackupScreen.kt file must be deleted from ui/",
            File(uiDir, "VaultBackupScreen.kt").exists()
        )
        val refs = packageRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText(Charsets.UTF_8).contains("VaultBackupScreen") }
            .map { it.relativeTo(packageRoot).path }
            .toList()
        assertTrue(
            "No production source file may reference retired VaultBackupScreen: $refs",
            refs.isEmpty()
        )

        assertTrue(
            "PharosContactsNav must define shared openTransferHub action opening showTransferHub",
            Regex("""val\s+openTransferHub\s*:\s*\(\)\s*->\s*Unit\s*=\s*\{[^}]*showTransferHub\s*=\s*true""", setOf(RegexOption.DOT_MATCHES_ALL))
                .containsMatchIn(sanitized)
        )
        assertTrue(
            "PharosContactsNav must route SIM import, backup/sync, and transfer hub callbacks to openTransferHub",
            sanitized.contains("onOpenTransferHub = openTransferHub") &&
                sanitized.contains("onOpenBackupSync = openTransferHub") &&
                sanitized.contains("onOpenSimImport = openTransferHub")
        )
        val overlayHeader = Regex("""PharosOverlayHost\s*\(\s*visible\s*=\s*showTransferHub\s*\)\s*\{""")
            .find(sanitized)
        assertNotNull(
            "PharosContactsNav must host TransferHubScreen inside PharosOverlayHost(visible = showTransferHub)",
            overlayHeader
        )
        val overlayOpenBrace = overlayHeader!!.range.last
        val overlayCloseBrace = findMatchingDelimiter(sanitized, overlayOpenBrace, '{', '}')
        assertTrue(
            "PharosOverlayHost(visible = showTransferHub) must have balanced braces",
            overlayCloseBrace > overlayOpenBrace
        )
        val transferHubOverlayBody = sanitized.substring(overlayOpenBrace, overlayCloseBrace + 1)
        assertTrue(
            "PharosOverlayHost(visible = showTransferHub) must render TransferHubScreen",
            transferHubOverlayBody.contains("TransferHubScreen(")
        )
        assertTrue(
            "TransferHubScreen call in PharosContactsNav must wire SIM, .vcf, encrypted backup, and sync callbacks",
            transferHubOverlayBody.contains("onImportSim =") &&
                transferHubOverlayBody.contains("onImportVcf =") &&
                transferHubOverlayBody.contains("onExportVcf =") &&
                transferHubOverlayBody.contains("onExportVault =") &&
                transferHubOverlayBody.contains("onRestoreVault =") &&
                transferHubOverlayBody.contains("onOpenSyncSetup =")
        )
        assertTrue(
            "PharosContactsNav must preserve W15 fixes (tab_contacts, shouldShowContactsFab, ensureContactsObserverRegistered)",
            navSource.contains("stringResource(R.string.tab_contacts)") &&
                sanitized.contains("shouldShowContactsFab(") &&
                sanitized.contains("viewModel.ensureContactsObserverRegistered()")
        )
    }

    @Test
    fun transferHub_exposesAllFourSectionsAndPureHelpers() {
        val sections = TransferHubSection.entries
        assertEquals(
            listOf(
                TransferHubSection.SIM_IMPORT,
                TransferHubSection.CONTACTS_FILE_VCF,
                TransferHubSection.ENCRYPTED_BACKUP,
                TransferHubSection.CLOUD_SYNC
            ),
            sections
        )
        assertEquals(
            setOf("sim_import", "contacts_file_vcf", "encrypted_backup", "cloud_sync"),
            sections.map(TransferHubSection::lazyKey).toSet()
        )

        val enFooter = buildEncryptedBackupFooter(baseFooter = "Encrypted locally.", isRussian = false)
        assertTrue(enFooter.startsWith("Encrypted locally. "))
        assertTrue(enFooter.contains(".phvault"))
        assertTrue(enFooter.contains("AES-256"))
        assertTrue(enFooter.contains("GOST Kuznyechik"))
        assertTrue(enFooter.contains("Cascade"))
        assertNoForbiddenJargon("buildEncryptedBackupFooter(en)", enFooter)

        val ruFooterBlankBase = buildEncryptedBackupFooter(baseFooter = "   ", isRussian = true)
        assertTrue(ruFooterBlankBase.contains(".phvault"))
        assertTrue(ruFooterBlankBase.contains("AES-256"))
        assertTrue(ruFooterBlankBase.contains("ГОСТ Кузнечик"))
        assertNoForbiddenJargon("buildEncryptedBackupFooter(ru)", ruFooterBlankBase)

        assertEquals(
            "Offline only",
            buildTransferSyncSubtitle(
                syncStatusSummary = "Ignored in offline",
                isOfflineEdition = true,
                offlineSubtitle = "  Offline only  ",
                isRussian = false
            )
        )

        val standardEn = buildTransferSyncSubtitle(
            syncStatusSummary = "Folder · Synced",
            isOfflineEdition = false,
            offlineSubtitle = "Offline only",
            isRussian = false
        )
        assertTrue(standardEn.startsWith("Folder · Synced\n"))
        assertTrue(standardEn.contains("Google Drive"))
        assertTrue(standardEn.contains("Yandex Disk"))
        assertTrue(standardEn.contains("Proton Drive"))
        assertTrue(standardEn.contains("WebDAV"))

        val standardRuDefault = buildTransferSyncSubtitle(
            syncStatusSummary = "   ",
            isOfflineEdition = false,
            offlineSubtitle = "Офлайн",
            isRussian = true
        )
        assertFalse(standardRuDefault.contains("\n"))
        assertTrue(standardRuDefault.contains("Google Диск"))
        assertTrue(standardRuDefault.contains("Яндекс Диск"))
        assertTrue(standardRuDefault.contains("Proton Drive"))
    }

    @Test
    fun simImportSheet_pureHelpersFormatPhonesSanitizeErrorsAndSummarize() {
        assertEquals("sim_contact_row", CONTENT_TYPE_SIM_CONTACT_ROW)

        assertEquals("+7 (999) 123-45-67", formatSimPhoneNumber("89991234567"))
        assertEquals("+7 (999) 123-45-67", formatSimPhoneNumber("+7 999 123-45-67"))
        assertEquals("", formatSimPhoneNumber("   "))

        val fallback = "SIM directory unavailable."
        assertEquals(fallback, sanitizeSimUnavailableReason("", fallback))
        assertEquals(fallback, sanitizeSimUnavailableReason("   ", fallback))
        assertEquals(
            fallback,
            sanitizeSimUnavailableReason("java.lang.SecurityException: Permission Denial reading content://icc/adn", fallback)
        )
        assertEquals(
            fallback,
            sanitizeSimUnavailableReason("android.os.RemoteException while querying SIM", fallback)
        )
        assertEquals(
            "SIM card is locked with PIN.",
            sanitizeSimUnavailableReason("  SIM card is locked with PIN.  ", fallback)
        )

        assertEquals("3 new · 2 saved · 1 duplicate skipped", formatSimSummary(3, 2, 1, isRussian = false))
        assertEquals("4 new · 3 duplicates skipped", formatSimSummary(4, 0, 3, isRussian = false))
        assertEquals("0 new", formatSimSummary(-2, -1, -5, isRussian = false))

        assertEquals("Новых: 3 · Уже есть: 2 · Дубликатов пропущено: 1", formatSimSummary(3, 2, 1, isRussian = true))
        assertEquals("Новых: 5", formatSimSummary(5, 0, 0, isRussian = true))
    }

    @Test
    fun transferHubSimImportAndSettings_staticGuardsForSubtitleMaxLinesTouchTargetsAndLazyKeys() {
        val hubSource = resolveSourceFile("ui/TransferHubScreen.kt").readText(Charsets.UTF_8)
        val hubSanitized = stripCommentsAndStrings(hubSource)

        val hubRows = findCallArgumentBlocks(hubSanitized, "PharosListRow")
        assertTrue("TransferHubScreen must render PharosListRow entries", hubRows.size >= 7)
        for (row in hubRows) {
            assertTrue(
                "TransferHubScreen PharosListRow at line ${row.lineNumber} must set subtitleMaxLines = 6",
                hasSubtitleMaxLinesSix(row.args)
            )
        }
        assertTrue(
            "TransferHubScreen must reference all 4 TransferHubSection values",
            hubSanitized.contains("TransferHubSection.SIM_IMPORT") &&
                hubSanitized.contains("TransferHubSection.CONTACTS_FILE_VCF") &&
                hubSanitized.contains("TransferHubSection.ENCRYPTED_BACKUP") &&
                hubSanitized.contains("TransferHubSection.CLOUD_SYNC")
        )
        assertAllLazyCallsHaveKeysAndContentTypes("TransferHubScreen", hubSanitized)
        assertTrue(
            "TransferHubScreen must enforce >= 48.dp touch target via PharosSpacing.minTouchTarget",
            hubSanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertNoAndroidLogs("TransferHubScreen", hubSanitized)
        assertNoForbiddenJargon("TransferHubScreen.kt", hubSource)

        val simSource = resolveSourceFile("ui/SimImportSheet.kt").readText(Charsets.UTF_8)
        val simSanitized = stripCommentsAndStrings(simSource)
        assertAllLazyCallsHaveKeysAndContentTypes("SimImportSheet", simSanitized)
        assertTrue(
            "SimImportSheet must format phone numbers via PhoneNormalizer.format",
            simSanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "SimImportSheet must enforce >= 48.dp targets and 6-line descriptions",
            simSanitized.contains("PharosSpacing.minTouchTarget") &&
                simSanitized.contains("PharosSpacing.listRowMinHeight") &&
                simSanitized.contains("INFO_DESCRIPTION_MAX_LINES = 6")
        )
        assertNoAndroidLogs("SimImportSheet", simSanitized)
        assertNoForbiddenJargon("SimImportSheet.kt", simSource)

        val settingsSource = resolveSourceFile("ui/ContactsSettingsScreen.kt").readText(Charsets.UTF_8)
        val settingsSanitized = stripCommentsAndStrings(settingsSource)

        val settingsRows = findCallArgumentBlocks(settingsSanitized, "PharosListRow")
        assertTrue("ContactsSettingsScreen must render PharosListRow entries", settingsRows.size >= 9)
        for (row in settingsRows) {
            assertTrue(
                "ContactsSettingsScreen PharosListRow at line ${row.lineNumber} must set subtitleMaxLines = 6",
                hasSubtitleMaxLinesSix(row.args)
            )
        }
        val dataPrivacyBody = extractFunctionBody(settingsSource, "DataAndPrivacySection")
        assertNotNull("ContactsSettingsScreen must define DataAndPrivacySection", dataPrivacyBody)
        assertTrue(
            "DataAndPrivacySection must expose the single consolidated Transfer Hub row",
            dataPrivacyBody!!.contains("R.string.settings_transfer_hub") &&
                dataPrivacyBody.contains("R.string.settings_transfer_hub_desc")
        )
        assertFalse(
            "DataAndPrivacySection must not render separate duplicate backup/SIM rows",
            dataPrivacyBody.contains("R.string.settings_backup_sync") ||
                dataPrivacyBody.contains("R.string.settings_sim_import")
        )
        assertTrue(
            "ContactsSettingsScreen must enforce PharosSpacing.minTouchTarget",
            settingsSanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertNoAndroidLogs("ContactsSettingsScreen", settingsSanitized)
        assertNoForbiddenJargon("ContactsSettingsScreen.kt", settingsSource)
    }

    // --- P2-C1: Copy, .vcf Wording & Help Guide ---

    @Test
    fun stringsXml_ruAndEnUseNaturalContactsFileVcfWordingAndZeroJargon() {
        val ruRaw = resolveResFile("values-ru/strings.xml").readText(Charsets.UTF_8)
        val enRaw = resolveResFile("values/strings.xml").readText(Charsets.UTF_8)

        val ruStrings = parseXmlStrings(ruRaw)
        val enStrings = parseXmlStrings(enRaw)

        assertTrue("values-ru/strings.xml must define strings", ruStrings.isNotEmpty())
        assertEquals("EN and RU strings.xml must maintain exact 1:1 key parity", enStrings.keys, ruStrings.keys)

        val ruValuesJoined = ruStrings.values.joinToString("\n")
        assertTrue(
            "values-ru/strings.xml must contain natural \"файл контактов (.vcf)\" wording",
            ruValuesJoined.contains("файл контактов (.vcf)")
        )
        assertTrue(
            "contacts_empty_desc (RU) must use \"файл контактов (.vcf)\"",
            ruStrings["contacts_empty_desc"].orEmpty().contains("файл контактов (.vcf)")
        )
        assertTrue(
            "detail_share_vcard (RU) must use \"файл контактов (.vcf)\"",
            ruStrings["detail_share_vcard"].orEmpty().contains("файл контактов (.vcf)")
        )
        assertTrue(
            "settings_transfer_hub_desc (RU) must use \"файл контактов (.vcf)\"",
            ruStrings["settings_transfer_hub_desc"].orEmpty().contains("файл контактов (.vcf)")
        )

        val enValuesJoined = enStrings.values.joinToString("\n")
        assertTrue(
            "values/strings.xml must contain natural \"contacts file (.vcf)\" wording",
            enValuesJoined.contains("contacts file (.vcf)")
        )

        for ((key, value) in ruStrings) {
            assertFalse(
                "RU string '$key' must not use awkward \"файл vCard\" or \"vCard\" wording: $value",
                value.contains("vCard", ignoreCase = true)
            )
            assertNoForbiddenJargon("values-ru/strings.xml:$key", value)
        }
        for ((key, value) in enStrings) {
            assertFalse(
                "EN string '$key' must not use awkward \"vCard\" wording: $value",
                value.contains("vCard", ignoreCase = true)
            )
            assertNoForbiddenJargon("values/strings.xml:$key", value)
        }
    }

    @Test
    fun contactsHelpGuide_enAndRuSectionsCoverTransferHubSmartSearchDupesBirthdaysAndPrivacy() {
        val enSections = buildEnglishGuideSections()
        val ruSections = buildRussianGuideSections()

        val expectedIds = listOf("getting_started", "cleanup_trash_undo", "birthdays", "transfer_hub", "privacy")
        assertEquals(expectedIds, enSections.map(PharosGuideSection::id))
        assertEquals(expectedIds, ruSections.map(PharosGuideSection::id))

        for (i in enSections.indices) {
            assertEquals(
                "Item IDs must match between EN and RU for section ${enSections[i].id}",
                enSections[i].items.map { it.id },
                ruSections[i].items.map { it.id }
            )
        }

        val enCorpus = flattenGuideText(enSections)
        assertTrue(enCorpus.contains("+7") && enCorpus.contains("8"))
        assertTrue(enCorpus.contains("SIM") && enCorpus.contains(".vcf") && enCorpus.contains(".phvault"))
        assertTrue(enCorpus.contains("Google Drive") && enCorpus.contains("Yandex Disk") && enCorpus.contains("Proton Drive"))
        assertTrue(enCorpus.contains("Arca") && enCorpus.contains("PharosFiles"))
        assertTrue(enCorpus.contains("Undo") && enCorpus.contains("Today") && enCorpus.contains("Upcoming") && enCorpus.contains("Later"))
        assertFalse("EN help guide must not use vCard jargon", enCorpus.contains("vCard", ignoreCase = true))
        assertNoForbiddenJargon("ContactsHelpGuideScreen(EN)", enCorpus)

        val ruCorpus = flattenGuideText(ruSections)
        assertTrue(ruCorpus.contains("+7") && ruCorpus.contains("8"))
        assertTrue(ruCorpus.contains("SIM") && ruCorpus.contains("файл контактов (.vcf)") && ruCorpus.contains(".phvault"))
        assertTrue(ruCorpus.contains("Google") && ruCorpus.contains("Яндекс") && ruCorpus.contains("Proton Drive"))
        assertTrue(ruCorpus.contains("Arca") && ruCorpus.contains("PharosFiles"))
        assertTrue(ruCorpus.contains("Сегодня") && ruCorpus.contains("Ближайшие") && ruCorpus.contains("Позже"))
        assertFalse("RU help guide must not use vCard jargon", ruCorpus.contains("vCard", ignoreCase = true))
        assertNoForbiddenJargon("ContactsHelpGuideScreen(RU)", ruCorpus)
    }

    // --- DuplicatesScreen: Pure-JVM Helpers & Static Guards ---

    @Test
    fun duplicatesScreen_pureHelpersPreviewSummaryKeysAndSideBySideLayout() {
        assertTrue(DUPLICATES_MIN_TOUCH_TARGET_DP >= 48)
        assertEquals("duplicate_safety_note", CONTENT_TYPE_DUPLICATE_SAFETY_NOTE)
        assertEquals("duplicate_cluster", CONTENT_TYPE_DUPLICATE_CLUSTER)

        val contactA = ContactRecord(
            id = 20L,
            displayName = "Ivan Petrov",
            phones = listOf("89991234567"),
            emails = listOf("Ivan@Example.org"),
            organization = "Northwind",
            birthday = "1990-05-15"
        )
        val contactB = ContactRecord(
            id = 5L,
            displayName = "Ivan P.",
            phoneEntries = listOf(
                PhoneEntry("+7 999 123-45-67", ContactFieldType.MOBILE, isPrimary = true),
                PhoneEntry("+7 495 555-01-02", ContactFieldType.WORK)
            ),
            emailEntries = listOf(
                EmailEntry("ivan@example.org", ContactFieldType.HOME),
                EmailEntry("work@example.org", ContactFieldType.WORK)
            ),
            addresses = listOf(PostalAddressEntry("Main St 1", ContactFieldType.HOME)),
            websites = listOf("https://example.org"),
            groups = setOf("Work"),
            note = "Project lead"
        )
        val cluster = DuplicateCluster(
            contacts = listOf(contactA, contactB),
            key = "+79991234567",
            reason = DuplicateReason.EXACT_PHONE
        )

        // Sorted & deduplicated positive IDs produce a deterministic key
        assertEquals("dup_EXACT_PHONE_5_20", duplicateClusterItemKey(cluster, index = 0))

        val unsavedCluster = DuplicateCluster(
            contacts = listOf(ContactRecord(id = 0L, displayName = "Anon")),
            key = "   ",
            reason = DuplicateReason.SIMILAR_NAME
        )
        assertEquals("dup_SIMILAR_NAME_empty_idx_4", duplicateClusterItemKey(unsavedCluster, index = 4))

        assertEquals(
            listOf("Ivan Petrov", "Ivan P."),
            collectUniqueMergeNames(
                contacts = listOf(contactA, contactB, ContactRecord(id = 99L, displayName = "   ")),
                preferredName = "  Ivan Petrov  "
            )
        )

        val previews = buildDuplicateSourcePreviews(
            contacts = listOf(contactA, contactB, ContactRecord(id = 30L, displayName = "   ")),
            unnamedFallback = "Unnamed"
        )
        assertEquals(3, previews.size)
        assertEquals("Ivan Petrov", previews[0].displayName)
        assertEquals(listOf("+7 (999) 123-45-67"), previews[0].phones)
        assertEquals(listOf("Ivan@Example.org"), previews[0].emails)
        assertTrue(previews[0].hasExtraFields)

        assertEquals(listOf("+7 (999) 123-45-67", "+7 (495) 555-01-02"), previews[1].phones)
        assertEquals(listOf("ivan@example.org", "work@example.org"), previews[1].emails)
        assertTrue(previews[1].hasExtraFields)

        assertEquals("Unnamed", previews[2].displayName)
        assertFalse(previews[2].hasExtraFields)

        val merged = DuplicateDetector.merge(cluster, canonicalName = "Ivan Petrov")
        val summary = buildDuplicateMergeSummary(cluster, merged, unnamedFallback = "Unnamed")
        assertEquals(2, summary.sourceCount)
        assertEquals("Ivan Petrov", summary.keptName)
        assertEquals(listOf("+7 (999) 123-45-67", "+7 (495) 555-01-02"), summary.keptPhones)
        assertEquals(2, summary.keptEmails.size)
        assertEquals(3, summary.totalSourcePhones)
        assertEquals(3, summary.totalSourceEmails)
        assertEquals(6, summary.preservedExtraFieldCount)

        // Side-by-side vs stacked layout threshold checks
        assertTrue(shouldUseSideBySideMergePreview(sourceCount = 2, availableWidthDp = 340, fontScale = 1.0f))
        assertTrue(shouldUseSideBySideMergePreview(sourceCount = 2, availableWidthDp = 412, fontScale = 1.25f))
        assertFalse(shouldUseSideBySideMergePreview(sourceCount = 1, availableWidthDp = 412, fontScale = 1.0f))
        assertFalse(shouldUseSideBySideMergePreview(sourceCount = 3, availableWidthDp = 412, fontScale = 1.0f))
        assertFalse(shouldUseSideBySideMergePreview(sourceCount = 2, availableWidthDp = 339, fontScale = 1.0f))
        assertFalse(shouldUseSideBySideMergePreview(sourceCount = 2, availableWidthDp = 412, fontScale = 1.3f))
    }

    @Test
    fun duplicatesScreen_staticGuardsForLazyKeysTouchTargetsPhoneFormattingAndUndoNote() {
        val source = resolveSourceFile("ui/DuplicatesScreen.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)

        assertAllLazyCallsHaveKeysAndContentTypes("DuplicatesScreen", sanitized)
        assertTrue(
            "DuplicatesScreen must format phones via PhoneNormalizer.format",
            sanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "DuplicatesScreen must enforce >= 48.dp touch targets",
            sanitized.contains("PharosSpacing.minTouchTarget") &&
                sanitized.contains("PharosSpacing.listRowMinHeight")
        )
        assertTrue(
            "DuplicatesScreen must show source comparison and Undo/Trash snapshot reassurance",
            sanitized.contains("SourceContactsComparisonSection(") &&
                sanitized.contains("MergeSnapshotReassuranceCard(") &&
                source.contains("R.string.duplicates_undo_hint") &&
                source.contains("R.string.trash_title") &&
                source.contains("R.string.action_undo")
        )
        assertTrue(
            "DuplicatesScreen must use maxLines = 2 on labels and buttons",
            sanitized.contains("maxLines = 2")
        )
        assertNoAndroidLogs("DuplicatesScreen", sanitized)
        assertNoForbiddenJargon("DuplicatesScreen.kt", source)
    }

    // --- BirthdaysScreen: Pure-JVM Helpers & Static Guards ---

    @Test
    fun birthdaysScreen_pureHelpersGroupingCountdownQuickActionsKeysAndUtcBounds() {
        assertTrue(BIRTHDAYS_MIN_TOUCH_TARGET_DP >= 48)
        assertEquals(30, BIRTHDAY_UPCOMING_MAX_DAYS)
        assertEquals(60, BIRTHDAY_MONTHS_THRESHOLD_DAYS)
        assertEquals("birthday_sync_action", CONTENT_TYPE_BIRTHDAY_SYNC_ACTION)
        assertEquals("birthday_group_header", CONTENT_TYPE_BIRTHDAY_GROUP_HEADER)
        assertEquals("birthday_row", CONTENT_TYPE_BIRTHDAY_ROW)

        assertEquals(BirthdayDisplayGroup.TODAY, birthdayDisplayGroupFor(-1))
        assertEquals(BirthdayDisplayGroup.TODAY, birthdayDisplayGroupFor(0))
        assertEquals(BirthdayDisplayGroup.UPCOMING, birthdayDisplayGroupFor(1))
        assertEquals(BirthdayDisplayGroup.UPCOMING, birthdayDisplayGroupFor(30))
        assertEquals(BirthdayDisplayGroup.LATER, birthdayDisplayGroupFor(31))
        assertEquals(BirthdayDisplayGroup.LATER, birthdayDisplayGroupFor(365))

        assertEquals(BirthdayDisplayGroup.TODAY, birthdayDisplayGroupFor(BirthdayBucket.TODAY))
        assertEquals(BirthdayDisplayGroup.UPCOMING, birthdayDisplayGroupFor(BirthdayBucket.THIS_WEEK))
        assertEquals(BirthdayDisplayGroup.UPCOMING, birthdayDisplayGroupFor(BirthdayBucket.THIS_MONTH))
        assertEquals(BirthdayDisplayGroup.LATER, birthdayDisplayGroupFor(BirthdayBucket.LATER))

        assertTrue(groupUpcomingBirthdays(emptyList()).isEmpty())

        val today = LocalDate.of(2026, 4, 10)
        val contacts = listOf(
            ContactRecord(id = 1L, displayName = "Today Person", birthday = "1990-04-10", phones = listOf("89990001122")),
            ContactRecord(id = 2L, displayName = "Tomorrow Person", birthday = "1992-04-11"),
            ContactRecord(id = 3L, displayName = "Day 30 Person", birthday = "1991-05-10"),
            ContactRecord(id = 4L, displayName = "Later Person", birthday = "1988-08-20")
        )
        val upcoming = BirthdaysHelper.computeUpcoming(contacts, today)
        val grouped = groupUpcomingBirthdays(upcoming)
        assertEquals(
            listOf(BirthdayDisplayGroup.TODAY, BirthdayDisplayGroup.UPCOMING, BirthdayDisplayGroup.LATER),
            grouped.map { it.group }
        )
        assertEquals(listOf(1L), grouped[0].items.map { it.contact.id })
        assertEquals(listOf(2L, 3L), grouped[1].items.map { it.contact.id })
        assertEquals(listOf(4L), grouped[2].items.map { it.contact.id })

        // Omitting empty groups
        val onlyLater = groupUpcomingBirthdays(upcoming.filter { it.daysUntil > 30 })
        assertEquals(listOf(BirthdayDisplayGroup.LATER), onlyLater.map { it.group })

        assertEquals(BirthdayCountdown(BirthdayCountdownKind.TODAY, 0), classifyBirthdayCountdown(-3))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.TODAY, 0), classifyBirthdayCountdown(0))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.TOMORROW, 1), classifyBirthdayCountdown(1))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.DAYS, 2), classifyBirthdayCountdown(2))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.DAYS, 59), classifyBirthdayCountdown(59))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.MONTHS, 2), classifyBirthdayCountdown(60))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.MONTHS, 4), classifyBirthdayCountdown(120))
        assertEquals(BirthdayCountdown(BirthdayCountdownKind.MONTHS, 12), classifyBirthdayCountdown(365))

        assertEquals(
            listOf(
                BirthdayQuickActionState(BirthdayQuickAction.CALL, enabled = true),
                BirthdayQuickActionState(BirthdayQuickAction.SMS, enabled = true),
                BirthdayQuickActionState(BirthdayQuickAction.OPEN_CONTACT, enabled = true),
                BirthdayQuickActionState(BirthdayQuickAction.ADD_TO_CALENDAR, enabled = true)
            ),
            buildBirthdayQuickActionStates(hasPhone = true)
        )
        assertEquals(
            listOf(
                BirthdayQuickActionState(BirthdayQuickAction.CALL, enabled = false),
                BirthdayQuickActionState(BirthdayQuickAction.SMS, enabled = false),
                BirthdayQuickActionState(BirthdayQuickAction.OPEN_CONTACT, enabled = true),
                BirthdayQuickActionState(BirthdayQuickAction.ADD_TO_CALENDAR, enabled = true)
            ),
            buildBirthdayQuickActionStates(hasPhone = false)
        )

        assertEquals("birthday_TODAY_77", birthdayRowItemKey(BirthdayDisplayGroup.TODAY, 77L, 0))
        assertEquals("birthday_UPCOMING_idx_2", birthdayRowItemKey(BirthdayDisplayGroup.UPCOMING, 0L, 2))

        val primaryPhoneContact = ContactRecord(
            id = 10L,
            displayName = "Anna",
            phoneEntries = listOf(
                PhoneEntry("84951112233", ContactFieldType.WORK, isPrimary = false),
                PhoneEntry("89991234567", ContactFieldType.MOBILE, isPrimary = true)
            )
        )
        assertEquals("+7 (999) 123-45-67", formatBirthdayPrimaryPhone(primaryPhoneContact))
        assertEquals(
            PhoneNormalizer.format("+74951112233"),
            formatBirthdayPrimaryPhone(ContactRecord(id = 11L, displayName = "Boris", phones = listOf("+74951112233")))
        )
        assertNull(formatBirthdayPrimaryPhone(ContactRecord(id = 12L, displayName = "NoPhone")))

        val leapDate = LocalDate.of(2028, 2, 29)
        val (startUtc, endUtc) = birthdayCalendarEventBoundsUtc(leapDate)
        assertEquals(leapDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), startUtc)
        assertEquals(LocalDate.of(2028, 3, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), endUtc)
        assertEquals(86_400_000L, endUtc - startUtc)
    }

    @Test
    fun birthdaysScreen_staticGuardsForLazyKeysTouchTargetsPhoneFormattingAndQuickActions() {
        val source = resolveSourceFile("ui/BirthdaysScreen.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)

        assertAllLazyCallsHaveKeysAndContentTypes("BirthdaysScreen", sanitized)
        assertTrue(
            "BirthdaysScreen must format phones via PhoneNormalizer.format",
            sanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "BirthdaysScreen quick actions must enforce >= 48.dp width and height via PharosSpacing.minTouchTarget",
            sanitized.contains("minWidth = PharosSpacing.minTouchTarget") &&
                sanitized.contains("minHeight = PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "BirthdaysScreen must wire all 4 quick actions with accessible contentDescription",
            sanitized.contains("BirthdayQuickAction.CALL") &&
                sanitized.contains("BirthdayQuickAction.SMS") &&
                sanitized.contains("BirthdayQuickAction.OPEN_CONTACT") &&
                sanitized.contains("BirthdayQuickAction.ADD_TO_CALENDAR") &&
                sanitized.contains("contentDescription = actionContentDescription")
        )
        assertTrue(
            "BirthdaysScreen must use calm PharosEmptyState without a duplicate FAB",
            sanitized.contains("PharosEmptyState(") && !sanitized.contains("FloatingActionButton")
        )
        assertNoAndroidLogs("BirthdaysScreen", sanitized)
        assertNoForbiddenJargon("BirthdaysScreen.kt", source)
    }

    // --- Helpers ---

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/contacts/$relativeUnderPackage"),
            File("app-contacts/src/main/java/team/pharos/contacts/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected source paths exist: ${candidates.joinToString()}")
    }

    private fun resolveResFile(relativeUnderRes: String): File {
        val candidates = listOf(
            File("src/main/res/$relativeUnderRes"),
            File("app-contacts/src/main/res/$relativeUnderRes")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected resource paths exist: ${candidates.joinToString()}")
    }

    private fun parseXmlStrings(xml: String): Map<String, String> {
        val withoutComments = xml.replace(Regex("""<!--[\s\S]*?-->"""), "")
        val matcher = Regex("""<string\s+name="([^"]+)"[^>]*>([\s\S]*?)</string>""")
        val result = LinkedHashMap<String, String>()
        for (match in matcher.findAll(withoutComments)) {
            result[match.groupValues[1]] = match.groupValues[2]
        }
        return result
    }

    private fun flattenGuideText(sections: List<PharosGuideSection>): String = buildString {
        sections.forEach { section ->
            appendLine(section.title)
            appendLine(section.summary)
            section.items.forEach { item ->
                appendLine(item.title)
                appendLine(item.body)
                item.callout?.let { callout ->
                    appendLine(callout.title)
                    appendLine(callout.body)
                }
                item.table?.let { table ->
                    appendLine(table.headers.joinToString(" "))
                    table.rows.forEach { row -> appendLine(row.joinToString(" ")) }
                    table.caption?.let(::appendLine)
                }
            }
        }
    }

    private fun assertNoForbiddenJargon(location: String, text: String) {
        val forbiddenTokens = listOf(
            "Safe Rust",
            "Wasm",
            "HKDF",
            "EtM",
            "PHAR02",
            "AEAD",
            "E2EE",
            "isolatedProcess",
            "(T9)"
        )
        for (token in forbiddenTokens) {
            assertFalse(
                "$location must not contain technical jargon '$token'",
                text.contains(token, ignoreCase = false)
            )
        }
    }

    private fun assertNoAndroidLogs(screenName: String, sanitized: String) {
        assertFalse(
            "$screenName must not emit android.util.Log calls",
            Regex("""\bLog\.(v|d|i|w|e|wtf)\s*\(""").containsMatchIn(sanitized)
        )
    }

    private fun assertAllLazyCallsHaveKeysAndContentTypes(screenName: String, sanitized: String) {
        val calls = findLazyDslCalls(sanitized)
        assertTrue("$screenName must define LazyColumn entries", calls.isNotEmpty())
        for (call in calls) {
            assertTrue(
                "$screenName.${call.name} at line ${call.lineNumber} must specify explicit key =",
                call.hasExplicitKey
            )
            assertTrue(
                "$screenName.${call.name} at line ${call.lineNumber} must specify explicit contentType =",
                call.hasExplicitContentType
            )
        }
    }

    private data class CallArgumentBlock(
        val lineNumber: Int,
        val args: String
    )

    private fun findCallArgumentBlocks(sanitized: String, functionName: String): List<CallArgumentBlock> {
        val matcher = Regex("""(?<!\.)\b$functionName\s*\(""")
        val blocks = mutableListOf<CallArgumentBlock>()
        for (match in matcher.findAll(sanitized)) {
            val openParen = match.range.last
            val closeParen = findMatchingDelimiter(sanitized, openParen, '(', ')')
            val args = if (closeParen > openParen) {
                sanitized.substring(openParen + 1, closeParen)
            } else {
                ""
            }
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            blocks.add(CallArgumentBlock(lineNumber = lineNumber, args = args))
        }
        return blocks
    }

    private fun hasSubtitleMaxLinesSix(args: String): Boolean =
        hasTopLevelNamedArgument(args, "subtitleMaxLines") &&
            Regex("""\bsubtitleMaxLines\s*=\s*6\b""").containsMatchIn(args)

    private fun extractFunctionBody(source: String, functionName: String): String? {
        val match = Regex("""\bfun\s+$functionName\s*\(""").find(source) ?: return null
        val openParen = match.range.last
        val closeParen = findMatchingDelimiter(source, openParen, '(', ')')
        if (closeParen < 0) return null
        val openBrace = source.indexOf('{', closeParen)
        if (openBrace < 0) return null
        val closeBrace = findMatchingDelimiter(source, openBrace, '{', '}')
        if (closeBrace < 0) return null
        return source.substring(openBrace, closeBrace + 1)
    }

    private fun findMatchingDelimiter(text: String, openIndex: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private data class LazyDslCall(
        val name: String,
        val lineNumber: Int,
        val hasExplicitKey: Boolean,
        val hasExplicitContentType: Boolean
    )

    private fun findLazyDslCalls(sanitized: String): List<LazyDslCall> {
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|stickyHeader)\s*\(""")
        val calls = mutableListOf<LazyDslCall>()
        for (match in matcher.findAll(sanitized)) {
            val name = match.groupValues[1]
            val openParen = match.range.last
            val closeParen = findMatchingDelimiter(sanitized, openParen, '(', ')')
            val args = if (closeParen > openParen) {
                sanitized.substring(openParen + 1, closeParen)
            } else {
                ""
            }
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            calls.add(
                LazyDslCall(
                    name = name,
                    lineNumber = lineNumber,
                    hasExplicitKey = hasTopLevelNamedArgument(args, "key"),
                    hasExplicitContentType = hasTopLevelNamedArgument(args, "contentType")
                )
            )
        }
        return calls
    }

    private fun hasTopLevelNamedArgument(args: String, argName: String): Boolean {
        var parenDepth = 0
        var braceDepth = 0
        var bracketDepth = 0
        var i = 0
        while (i < args.length) {
            val ch = args[i]
            when (ch) {
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                '{' -> braceDepth++
                '}' -> if (braceDepth > 0) braceDepth--
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                else -> if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0 && ch == argName[0]) {
                    val prevOk = i == 0 || !isIdentPart(args[i - 1])
                    if (prevOk && args.startsWith(argName, i)) {
                        val afterName = i + argName.length
                        val nextOk = afterName >= args.length || !isIdentPart(args[afterName])
                        if (nextOk) {
                            var j = afterName
                            while (j < args.length && args[j].isWhitespace()) j++
                            if (j < args.length && args[j] == '=' &&
                                (j + 1 >= args.length || args[j + 1] != '=')
                            ) {
                                return true
                            }
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }

                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (cur == '\n') '\n' else ' ')
                            i++
                        }
                    }
                }

                source.startsWith("\"\"\"", i) -> {
                    out.append("   ")
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(if (source[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < source.length) {
                        out.append("   ")
                        i += 3
                    }
                }

                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (source[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }

                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
