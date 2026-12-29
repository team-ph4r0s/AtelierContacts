package team.pharos.dialer

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.PhoneNormalizer
import team.pharos.dialer.data.CallDirection
import team.pharos.dialer.data.CallLogEntry
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.CallLogGrouper
import team.pharos.dialer.data.CallLogPresentation
import team.pharos.dialer.data.CallStatusBadgeKind
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.data.SpeedDialEntity
import team.pharos.dialer.telecom.SimAccountInfo
import team.pharos.dialer.ui.CONTENT_TYPE_RECENT_CALL_ROW
import team.pharos.dialer.ui.DIALER_OBSERVER_DEBOUNCE_MS
import team.pharos.dialer.ui.KEYPAD_CALL_BUTTON_SIZE_DP
import team.pharos.dialer.ui.KEYPAD_KEY_MIN_HEIGHT_DP
import team.pharos.dialer.ui.KEYPAD_MATCH_CONTENT_TYPE
import team.pharos.dialer.ui.KEYPAD_MIN_TOUCH_TARGET_DP
import team.pharos.dialer.ui.KEYPAD_NO_MATCHES_CONTENT_TYPE
import team.pharos.dialer.ui.KEYPAD_QUICK_ACTIONS_CONTENT_TYPE
import team.pharos.dialer.ui.KEYPAD_SPEED_DIAL_CHIP_CONTENT_TYPE
import team.pharos.dialer.ui.KeypadLongPressAction
import team.pharos.dialer.ui.PharosDialerTab
import team.pharos.dialer.ui.RECENTS_INFO_ACTION_MIN_TOUCH_DP
import team.pharos.dialer.ui.RecentRowTapAction
import team.pharos.dialer.ui.SPEED_DIAL_MIN_TOUCH_TARGET_DP
import team.pharos.dialer.ui.SPEED_DIAL_PICKER_EMPTY_CONTENT_TYPE
import team.pharos.dialer.ui.SPEED_DIAL_PICKER_ITEM_CONTENT_TYPE
import team.pharos.dialer.ui.SPEED_DIAL_SLOT_ROW_MIN_HEIGHT_DP
import team.pharos.dialer.ui.T9ContactResult
import team.pharos.dialer.ui.buildKeypadSuggestionKeys
import team.pharos.dialer.ui.buildSimSlotLookup
import team.pharos.dialer.ui.buildSpeedDialPickerEntries
import team.pharos.dialer.ui.detailsActionContentDescription
import team.pharos.dialer.ui.filterSpeedDialPickerEntries
import team.pharos.dialer.ui.findKeypadPhoneHighlightRanges
import team.pharos.dialer.ui.formatKeypadDisplay
import team.pharos.dialer.ui.formatSpeedDialPhonePreview
import team.pharos.dialer.ui.isRussianLocale
import team.pharos.dialer.ui.matchesKeypadRuPhoneEquivalent
import team.pharos.dialer.ui.normalizeRuKeypadPrefixDigits
import team.pharos.dialer.ui.resolveDefaultDialerPillLabel
import team.pharos.dialer.ui.resolveKeypadLongPressAction
import team.pharos.dialer.ui.resolveKeypadSuggestions
import team.pharos.dialer.ui.resolvePrimaryDialerTitle
import team.pharos.dialer.ui.resolveRecentRowTapAction
import team.pharos.dialer.ui.resolveSimSlotIndicator
import team.pharos.dialer.ui.resolveSpeedDialSlotPresentation
import team.pharos.dialer.ui.sanitizeKeypadDialHint
import team.pharos.dialer.ui.shouldApplyDialerSnapshot
import team.pharos.dialer.ui.shouldRegisterDialerObserver
import team.pharos.dialer.ui.shouldShowDefaultDialerPill
import team.pharos.dialer.ui.speedDialSlotKey

class DialerWave18Test {

    // --- 1. DialerViewModel Live ContentObservers (P1-D1) ---

    @Test
    fun dialerViewModel_debounceConstantAndGenerationGuardTruthTable() {
        assertEquals(300L, DIALER_OBSERVER_DEBOUNCE_MS)

        assertFalse(shouldApplyDialerSnapshot(requestGeneration = 0L, latestGeneration = 0L))
        assertFalse(shouldApplyDialerSnapshot(requestGeneration = -1L, latestGeneration = -1L))
        assertFalse(shouldApplyDialerSnapshot(requestGeneration = 1L, latestGeneration = 2L))
        assertFalse(shouldApplyDialerSnapshot(requestGeneration = 3L, latestGeneration = 2L))
        assertTrue(shouldApplyDialerSnapshot(requestGeneration = 1L, latestGeneration = 1L))
        assertTrue(shouldApplyDialerSnapshot(requestGeneration = 42L, latestGeneration = 42L))
    }

    @Test
    fun dialerViewModel_shouldRegisterObserverTruthTable() {
        assertTrue(shouldRegisterDialerObserver(hasPermission = true, isAlreadyRegistered = false))
        assertTrue(
            shouldRegisterDialerObserver(
                hasPermission = true,
                isAlreadyRegistered = false,
                isCleared = false
            )
        )
        assertFalse(
            shouldRegisterDialerObserver(
                hasPermission = true,
                isAlreadyRegistered = true,
                isCleared = false
            )
        )
        assertFalse(
            shouldRegisterDialerObserver(
                hasPermission = false,
                isAlreadyRegistered = false,
                isCleared = false
            )
        )
        assertFalse(
            shouldRegisterDialerObserver(
                hasPermission = false,
                isAlreadyRegistered = true,
                isCleared = false
            )
        )
        assertFalse(
            shouldRegisterDialerObserver(
                hasPermission = true,
                isAlreadyRegistered = false,
                isCleared = true
            )
        )
        assertFalse(
            shouldRegisterDialerObserver(
                hasPermission = true,
                isAlreadyRegistered = true,
                isCleared = true
            )
        )
        assertFalse(
            shouldRegisterDialerObserver(
                hasPermission = false,
                isAlreadyRegistered = false,
                isCleared = true
            )
        )
    }

    @Test
    fun dialerViewModel_staticGuard_registersBothObserversWithDebounceGenerationAndOnClearedCleanup() {
        val raw = resolveDialerSource("ui/DialerViewModel.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(raw)

        assertTrue(
            "DialerViewModel must expose public ensureObserversRegistered()",
            Regex("""(?m)^\s*fun\s+ensureObserversRegistered\s*\(\s*\)""").containsMatchIn(sanitized)
        )
        assertTrue(
            "DialerViewModel must observe CallLog.Calls.CONTENT_URI",
            sanitized.contains("CallLog.Calls.CONTENT_URI")
        )
        assertTrue(
            "DialerViewModel must observe ContactsContract.Contacts.CONTENT_URI",
            sanitized.contains("ContactsContract.Contacts.CONTENT_URI")
        )
        assertTrue(
            "DialerViewModel must gate call-log observer on READ_CALL_LOG",
            sanitized.contains("Manifest.permission.READ_CALL_LOG")
        )
        assertTrue(
            "DialerViewModel must gate contacts observer on READ_CONTACTS",
            sanitized.contains("Manifest.permission.READ_CONTACTS")
        )

        val registerCalls = Regex("""registerContentObserver\s*\(""").findAll(sanitized).count()
        assertTrue(
            "DialerViewModel must register both CallLog and Contacts ContentObservers (found $registerCalls)",
            registerCalls >= 2
        )
        val securityCatches = Regex("""catch\s*\([^)]*SecurityException""").findAll(sanitized).count()
        assertTrue(
            "DialerViewModel must catch SecurityException on both ContentObserver registrations",
            securityCatches >= 2
        )
        assertTrue(
            "DialerViewModel must debounce observer updates using DIALER_OBSERVER_DEBOUNCE_MS",
            sanitized.contains("delay(DIALER_OBSERVER_DEBOUNCE_MS)")
        )
        assertTrue(
            "Observer refresh must trigger silent reload without loading flicker",
            sanitized.contains("launchDialerLoad(showLoadingIndicator = false)")
        )
        assertTrue(
            "DialerViewModel must guard loads with a monotonic AtomicLong generation",
            sanitized.contains("loadGeneration = AtomicLong(") &&
                sanitized.contains("shouldApplyDialerSnapshot(")
        )

        val onClearedBody = extractFunctionBody(sanitized, "onCleared")
        assertNotNull("DialerViewModel must override onCleared()", onClearedBody)
        assertTrue(
            "onCleared() must mark isCleared = true",
            onClearedBody!!.contains("isCleared = true")
        )
        assertTrue(
            "onCleared() must advance loadGeneration to invalidate in-flight loads",
            onClearedBody.contains("loadGeneration.incrementAndGet()")
        )
        assertTrue(
            "onCleared() must cancel pending observer debounce refresh",
            onClearedBody.contains("cancelPendingObserverRefresh()")
        )
        assertTrue(
            "onCleared() must unregister both call-log and contacts observers",
            onClearedBody.contains("unregisterCallLogObserver()") &&
                onClearedBody.contains("unregisterContactsObserver()")
        )
        assertTrue(
            "DialerViewModel must call unregisterContentObserver on cleanup",
            Regex("""unregisterContentObserver\s*\(""").findAll(sanitized).count() >= 2
        )
    }

    // --- 2. CallLogModels & RecentsScreen (P2-D1) ---

    @Test
    fun callLogGrouper_canonicalizesRussianPlus7And8VariantsAndPreservesInternational() {
        val expected = "+79991234567"
        val variants = listOf(
            "+7 999 123-45-67",
            "8 (999) 123-45-67",
            "89991234567",
            "9991234567",
            "tel:+79991234567",
            "TEL:8 999 123 45 67",
            "\u202E8\u2014999\u2013123\u221245\u201067\u202C",
            "8 (999) 123-45-67 доб. 102"
        )
        for (sample in variants) {
            assertEquals("Expected canonical key for '$sample'", expected, CallLogGrouper.canonicalPhoneKey(sample))
            assertEquals("phoneGroupKey must match canonicalPhoneKey for '$sample'", expected, CallLogGrouper.phoneGroupKey(sample))
        }

        // Landline 10-digit RU NSN starting with 812 / 495 should canonicalize to +7.
        assertEquals("+78121234567", CallLogGrouper.canonicalPhoneKey("8121234567"))
        assertEquals("+74951234567", CallLogGrouper.canonicalPhoneKey("8 (495) 123-45-67"))

        // International numbers (+8..., 810..., +1...) and USSD/short codes must not be rewritten to +7.
        assertFalse(CallLogGrouper.canonicalPhoneKey("+8801712345678").startsWith("+7"))
        assertFalse(CallLogGrouper.canonicalPhoneKey("810442079460000").startsWith("+7"))
        assertEquals("+14155550101", CallLogGrouper.canonicalPhoneKey("+1 (415) 555-0101"))
        assertEquals("*100#", CallLogGrouper.canonicalPhoneKey("*100#"))
        assertEquals("", CallLogGrouper.canonicalPhoneKey("  \u202E\u200F  "))
    }

    @Test
    fun callLogGrouper_groupsPlus7And8ConsecutiveCallsAndGuaranteesUniqueKeys() {
        val day1Morning = Instant.parse("2026-12-20T09:00:00Z").toEpochMilli()
        val day1Noon = Instant.parse("2026-12-20T12:30:00Z").toEpochMilli()
        val day1Evening = Instant.parse("2026-12-20T18:45:00Z").toEpochMilli()
        val day2Morning = Instant.parse("2026-12-21T08:15:00Z").toEpochMilli()
        val utcDay: (Long) -> Long = { ts -> CallLogGrouper.localDayKey(ts, ZoneOffset.UTC) }

        val entries = listOf(
            sampleCallEntry(id = 10L, number = "+7 (999) 123-45-67", direction = CallDirection.INCOMING, timestampMillis = day1Evening),
            sampleCallEntry(id = 9L, number = "8 999 123-45-67", direction = CallDirection.INCOMING, timestampMillis = day1Noon),
            sampleCallEntry(id = 8L, number = "9991234567", direction = CallDirection.INCOMING, timestampMillis = day1Morning),
            // Different direction splits group.
            sampleCallEntry(id = 7L, number = "89991234567", direction = CallDirection.MISSED, timestampMillis = day1Morning - 60_000L),
            // Different day splits group.
            sampleCallEntry(id = 6L, number = "+79991234567", direction = CallDirection.MISSED, timestampMillis = day2Morning)
        )

        val grouped = CallLogGrouper.group(entries, filter = CallLogFilter.ALL, dayKey = utcDay)
        assertEquals(3, grouped.size)
        assertEquals(3, grouped[0].count)
        assertEquals(listOf(10L, 9L, 8L), grouped[0].entryIds)
        assertEquals(1, grouped[1].count)
        assertEquals(1, grouped[2].count)
        assertEquals(grouped.size, grouped.map { it.key }.distinct().size)

        // Russian +7 <-> 8 search equivalence on grouped log.
        val foundByTrunk = CallLogGrouper.group(entries, query = "8999", dayKey = utcDay)
        assertEquals(3, foundByTrunk.size)
        val foundByPlus7 = CallLogGrouper.group(entries, query = "+7999", dayKey = utcDay)
        assertEquals(3, foundByPlus7.size)

        // Duplicate entry IDs across separated runs must still receive distinct LazyColumn keys.
        val dupIdEntries = listOf(
            sampleCallEntry(id = 1L, number = "+79990001122", direction = CallDirection.OUTGOING, timestampMillis = day1Evening),
            sampleCallEntry(id = 2L, number = "+79990003344", direction = CallDirection.OUTGOING, timestampMillis = day1Noon),
            sampleCallEntry(id = 1L, number = "8 (999) 000-11-22", direction = CallDirection.OUTGOING, timestampMillis = day1Morning)
        )
        val dupGrouped = CallLogGrouper.group(dupIdEntries, dayKey = utcDay)
        assertEquals(3, dupGrouped.size)
        assertEquals(3, dupGrouped.map { it.key }.distinct().size)
    }

    @Test
    fun callLogGrouper_formatDisplayPhoneDelegatesToPhoneNormalizerAndSanitizesWrappers() {
        assertEquals(
            PhoneNormalizer.format("+79991234567"),
            CallLogGrouper.formatDisplayPhone("tel:+79991234567")
        )
        assertEquals(
            PhoneNormalizer.format("89991234567"),
            CallLogGrouper.formatDisplayPhone("\u202E89991234567\u202C")
        )
        assertEquals("", CallLogGrouper.formatDisplayPhone("   "))
    }

    @Test
    fun callLogPresentation_simSlotSpamBadgesAndDisplayNameSanitization() {
        val simAccounts = listOf(
            SimAccountInfo(id = "sub_alpha", label = "Operator A", subInfoIndex = 0, handle = null),
            SimAccountInfo(id = "sub_beta", label = "Operator B", subInfoIndex = 1, handle = null)
        )
        val lookup = buildSimSlotLookup(simAccounts)
        assertEquals(1, lookup["sub_alpha"])
        assertEquals(2, lookup["sub_beta"])

        assertEquals("SIM 1", resolveSimSlotIndicator("sub_alpha", simAccounts))
        assertEquals("SIM 2", resolveSimSlotIndicator("SUB_BETA", simAccounts))
        assertEquals("SIM 1", CallLogPresentation.resolveSimSlotIndicator("SIM 1"))
        assertEquals("SIM 2", CallLogPresentation.resolveSimSlotIndicator("slot_2"))
        assertEquals("SIM 1", CallLogPresentation.resolveSimSlotIndicator("sim_0"))
        assertEquals("SIM 1", CallLogPresentation.resolveSimSlotIndicator("0"))
        assertEquals("SIM 2", CallLogPresentation.resolveSimSlotIndicator("2"))

        // Suppress noisy/opaque system identifiers.
        assertNull(CallLogPresentation.resolveSimSlotIndicator(null))
        assertNull(CallLogPresentation.resolveSimSlotIndicator("   "))
        assertNull(CallLogPresentation.resolveSimSlotIndicator("89701011234567890123"))
        assertNull(CallLogPresentation.resolveSimSlotIndicator("com.android.phone/TelephonyConnectionService"))
        assertNull(CallLogPresentation.resolveSimSlotIndicator("550e8400-e29b-41d4-a716-446655440000"))

        // Status badges: human sentence case, never raw uppercase enum prefixes.
        val blockedEntry = sampleCallEntry(id = 1L, number = "+79001112233", direction = CallDirection.BLOCKED)
        val blockedRu = CallLogPresentation.resolveStatusBadge(blockedEntry, isRu = true)
        val blockedEn = CallLogPresentation.resolveStatusBadge(blockedEntry, isRu = false)
        assertEquals(CallStatusBadgeKind.BLOCKED, blockedRu?.kind)
        assertEquals("Заблокирован", blockedRu?.label)
        assertEquals("Blocked", blockedEn?.label)

        val spamUnsaved = sampleCallEntry(
            id = 2L,
            number = "+79001112234",
            contactName = "SUSPECTED_SPAM: Телемаркетинг",
            contactId = null,
            direction = CallDirection.INCOMING
        )
        val spamRu = CallLogPresentation.resolveStatusBadge(spamUnsaved, isRu = true)
        val spamEn = CallLogPresentation.resolveStatusBadge(spamUnsaved, isRu = false)
        assertEquals(CallStatusBadgeKind.SPAM, spamRu?.kind)
        assertEquals("Спам", spamRu?.label)
        assertEquals("Spam", spamEn?.label)

        val enumBlockedUnsaved = sampleCallEntry(
            id = 3L,
            number = "+79001112235",
            contactName = "BLOCKED_NUMBER: Unknown",
            contactId = null,
            direction = CallDirection.REJECTED
        )
        assertEquals(
            CallStatusBadgeKind.BLOCKED,
            CallLogPresentation.resolveStatusBadge(enumBlockedUnsaved, isRu = false)?.kind
        )

        // Saved contacts with normal direction should not get a false spam badge or name stripping.
        val savedContact = sampleCallEntry(
            id = 4L,
            number = "+79001112236",
            contactName = "SPAM: Security Test Contact",
            contactId = 99L,
            direction = CallDirection.INCOMING
        )
        assertNull(CallLogPresentation.resolveStatusBadge(savedContact, isRu = false))
        assertEquals(
            "SPAM: Security Test Contact",
            CallLogPresentation.sanitizeCallerDisplayName(savedContact.contactName, savedContact.contactId)
        )

        // Unsaved caller name sanitization removes raw uppercase enum prefixes and standalone labels.
        assertEquals(
            "Телемаркетинг",
            CallLogPresentation.sanitizeCallerDisplayName("SUSPECTED_SPAM: Телемаркетинг", contactId = null)
        )
        assertEquals(
            "",
            CallLogPresentation.sanitizeCallerDisplayName("SPAM", contactId = null)
        )
        assertEquals(
            "",
            CallLogPresentation.sanitizeCallerDisplayName("BLOCKED_AUTO", contactId = null)
        )
    }

    @Test
    fun recentsScreen_tapActionAndConstantsAndStaticGuards() {
        assertEquals(RecentRowTapAction.CALL, resolveRecentRowTapAction("+79991234567"))
        assertEquals(RecentRowTapAction.DETAILS, resolveRecentRowTapAction(""))
        assertEquals(RecentRowTapAction.DETAILS, resolveRecentRowTapAction("   "))
        assertTrue(CONTENT_TYPE_RECENT_CALL_ROW.isNotBlank())
        assertTrue(RECENTS_INFO_ACTION_MIN_TOUCH_DP >= 48)
        assertTrue(detailsActionContentDescription(isRu = true).isNotBlank())
        assertTrue(detailsActionContentDescription(isRu = false).isNotBlank())
        assertNotEquals(
            detailsActionContentDescription(isRu = true),
            detailsActionContentDescription(isRu = false)
        )

        val raw = resolveDialerSource("ui/RecentsScreen.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(raw)

        assertAllLazyCallsHaveKeysAndContentTypes("RecentsScreen.kt", sanitized)
        assertTrue(
            "RecentsScreen must separate primary row tap from trailing Info IconButton",
            sanitized.contains("Icons.Rounded.Info") &&
                sanitized.contains("resolveRecentRowTapAction(") &&
                sanitized.contains("onRowDetailsClick")
        )
        assertTrue(
            "RecentsScreen row and trailing Info action must enforce >= 48.dp touch targets",
            sanitized.contains("CallRowMinHeight = 64.dp") &&
                sanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "RecentsScreen must render SIM slot indicator, status badge, and PhoneNormalizer formatting",
            sanitized.contains("SimSlotIndicatorPill") &&
                sanitized.contains("CallStatusBadgePill") &&
                sanitized.contains("CallLogGrouper.formatDisplayPhone")
        )
        assertTrue(
            "RecentsScreen must constrain names and subtitles with maxLines = 2",
            Regex("""maxLines\s*=\s*2""").findAll(sanitized).count() >= 4
        )
    }

    // --- 3. KeypadScreen & SpeedDialSheet ---

    @Test
    fun keypadScreen_hintSanitizationLongPressFormattingAndRuMatching() {
        assertTrue(KEYPAD_MIN_TOUCH_TARGET_DP >= 48)
        assertTrue(KEYPAD_KEY_MIN_HEIGHT_DP >= 48)
        assertTrue(KEYPAD_CALL_BUTTON_SIZE_DP >= 48)
        assertTrue(KEYPAD_SPEED_DIAL_CHIP_CONTENT_TYPE.isNotBlank())
        assertTrue(KEYPAD_MATCH_CONTENT_TYPE.isNotBlank())
        assertTrue(KEYPAD_NO_MATCHES_CONTENT_TYPE.isNotBlank())
        assertTrue(KEYPAD_QUICK_ACTIONS_CONTENT_TYPE.isNotBlank())

        val techTag = "(" + "T9" + ")"
        val cleanedRu = sanitizeKeypadDialHint("Введите номер или имя $techTag", isRu = true)
        assertEquals("Введите номер или имя", cleanedRu)
        assertFalse(cleanedRu.contains(techTag))
        assertFalse(cleanedRu.contains("T9", ignoreCase = true))

        val cleanedEn = sanitizeKeypadDialHint("Enter number or name $techTag", isRu = false)
        assertEquals("Enter number or name", cleanedEn)
        assertFalse(cleanedEn.contains("T9", ignoreCase = true))

        assertEquals("Введите номер или имя", sanitizeKeypadDialHint("  $techTag  ", isRu = true))
        assertEquals("Enter a number or name", sanitizeKeypadDialHint("T9", isRu = false))

        // Long press actions: 0 -> '+', 1..9 -> speed dial slot, * / # -> null.
        assertEquals(KeypadLongPressAction.AppendChar('+'), resolveKeypadLongPressAction('0'))
        for (slot in 1..9) {
            assertEquals(
                KeypadLongPressAction.TriggerSpeedDial(slot),
                resolveKeypadLongPressAction(('0'.code + slot).toChar())
            )
        }
        assertNull(resolveKeypadLongPressAction('*'))
        assertNull(resolveKeypadLongPressAction('#'))

        // Formatting backed by PhoneNormalizer.format; USSD/MMI & partial 8... trunk preserved cleanly.
        assertEquals("", formatKeypadDisplay("   "))
        assertEquals("*100#", formatKeypadDisplay("*100#"))
        assertEquals("*#06#", formatKeypadDisplay("*#06#"))
        assertEquals("89991234", formatKeypadDisplay("89991234"))
        assertEquals(PhoneNormalizer.format("+79991234567"), formatKeypadDisplay("+79991234567"))
        assertEquals(PhoneNormalizer.format("89991234567"), formatKeypadDisplay("89991234567"))
        assertEquals(PhoneNormalizer.format("+14155550101"), formatKeypadDisplay("+14155550101"))

        // Russian +7 <-> 8 prefix equivalence & guards.
        assertEquals("7999", normalizeRuKeypadPrefixDigits("+7 999"))
        assertEquals("7999", normalizeRuKeypadPrefixDigits("8 (999)"))
        assertEquals("79991234567", normalizeRuKeypadPrefixDigits("9991234567"))
        assertNull(normalizeRuKeypadPrefixDigits("81044207946"))
        assertNull(normalizeRuKeypadPrefixDigits("*100#"))
        assertNull(normalizeRuKeypadPrefixDigits("Анна"))

        assertTrue(matchesKeypadRuPhoneEquivalent("+7 (999) 123-45-67", "8999"))
        assertTrue(matchesKeypadRuPhoneEquivalent("8 (999) 123-45-67", "+7999"))
        assertFalse(matchesKeypadRuPhoneEquivalent("+7 (495) 123-45-67", "8999"))

        // Suggestions augmentation without duplicating existing IDs + unique keys.
        val anna = DialerContactInfo(contactId = 1L, displayName = "Анна Смирнова", phones = listOf("+7 999 111-22-33"))
        val boris = DialerContactInfo(contactId = 2L, displayName = "Борис Орлов", phones = listOf("8 (999) 111-22-44"))
        val baseMatches = listOf(T9ContactResult(contact = anna, matchedPhone = "+7 999 111-22-33", score = 950))
        val merged = resolveKeypadSuggestions(
            dialInput = "8999111",
            t9Matches = baseMatches,
            contacts = listOf(anna, boris),
            limit = 10
        )
        assertEquals(2, merged.size)
        assertEquals(listOf(1L, 2L), merged.map { it.contact.contactId })

        val duplicateResults = listOf(
            T9ContactResult(contact = anna, matchedPhone = "+79991112233", score = 900),
            T9ContactResult(contact = anna, matchedPhone = "+79991112233", score = 800)
        )
        val keys = buildKeypadSuggestionKeys(duplicateResults)
        assertEquals(2, keys.distinct().size)

        // Highlight ranges for +7 <-> 8 match remain valid within string bounds.
        val formattedRu = PhoneNormalizer.format("+79991112233")
        val ranges = findKeypadPhoneHighlightRanges(formattedRu, "8999")
        assertTrue("Expected highlight ranges for Russian +7 <-> 8 prefix", ranges.isNotEmpty())
        for (range in ranges) {
            assertTrue(range.first >= 0 && range.last < formattedRu.length && range.first <= range.last)
        }
    }

    @Test
    fun speedDialSheet_presentationPreviewPickerKeysAndRuSearch() {
        assertTrue(SPEED_DIAL_MIN_TOUCH_TARGET_DP >= 48)
        assertTrue(SPEED_DIAL_SLOT_ROW_MIN_HEIGHT_DP >= 48)
        assertTrue(SPEED_DIAL_PICKER_ITEM_CONTENT_TYPE.isNotBlank())
        assertTrue(SPEED_DIAL_PICKER_EMPTY_CONTENT_TYPE.isNotBlank())
        assertEquals(9, (1..9).map(::speedDialSlotKey).distinct().size)

        val emptyPresentation = resolveSpeedDialSlotPresentation(
            slot = 2,
            entry = null,
            emptySlotTitle = "Не назначен",
            emptySlotHint = "Нажмите, чтобы назначить"
        )
        assertFalse(emptyPresentation.isAssigned)
        assertEquals("Не назначен", emptyPresentation.title)
        assertEquals("Нажмите, чтобы назначить", emptyPresentation.subtitle)

        val expectedFormatted = PhoneNormalizer.format("+79995550101")
        val namedPresentation = resolveSpeedDialSlotPresentation(
            slot = 3,
            entry = SpeedDialEntity(slot = 3, phoneNumber = "+79995550101", displayName = "Ирина Волкова"),
            emptySlotTitle = "Empty",
            emptySlotHint = "Tap to assign"
        )
        assertTrue(namedPresentation.isAssigned)
        assertEquals("Ирина Волкова", namedPresentation.title)
        assertEquals(expectedFormatted, namedPresentation.subtitle)

        val phoneOnlyPresentation = resolveSpeedDialSlotPresentation(
            slot = 4,
            entry = SpeedDialEntity(slot = 4, phoneNumber = "+79995550101", displayName = ""),
            emptySlotTitle = "Empty",
            emptySlotHint = "Tap to assign"
        )
        assertTrue(phoneOnlyPresentation.isAssigned)
        assertEquals(expectedFormatted, phoneOnlyPresentation.title)
        assertNull(phoneOnlyPresentation.subtitle)

        assertNull(formatSpeedDialPhonePreview(""))
        assertEquals(expectedFormatted, formatSpeedDialPhonePreview("+79995550101"))

        val contacts = listOf(
            DialerContactInfo(contactId = 10L, displayName = "Ирина Волкова", phones = listOf("+79995550101", "+79995550101")),
            DialerContactInfo(contactId = 11L, displayName = "Павел Морозов", phones = listOf("8 (495) 222-33-44"))
        )
        val entries = buildSpeedDialPickerEntries(contacts)
        assertEquals(3, entries.size)
        assertEquals(3, entries.map { it.key }.distinct().size)
        assertEquals(expectedFormatted, entries[0].formattedPhone)

        val filteredByRuTrunk = filterSpeedDialPickerEntries(entries, "8999555")
        assertEquals(2, filteredByRuTrunk.size)
        val filteredByName = filterSpeedDialPickerEntries(entries, "морозов")
        assertEquals(1, filteredByName.size)
        assertEquals("Павел Морозов", filteredByName.first().displayName)
    }

    @Test
    fun keypadAndSpeedDial_staticGuards_noT9LiteralTouchTargetsLazyKeysAndPhoneNormalizer() {
        val keypadRaw = resolveDialerSource("ui/KeypadScreen.kt").readText(Charsets.UTF_8)
        val keypadSanitized = stripCommentsAndStrings(keypadRaw)
        val speedDialRaw = resolveDialerSource("ui/SpeedDialSheet.kt").readText(Charsets.UTF_8)
        val speedDialSanitized = stripCommentsAndStrings(speedDialRaw)

        val forbiddenT9Hint = "(" + "T9" + ")"
        assertFalse(
            "KeypadScreen.kt must not contain hardcoded $forbiddenT9Hint hint",
            keypadRaw.contains(forbiddenT9Hint, ignoreCase = true)
        )
        assertFalse(
            "SpeedDialSheet.kt must not contain hardcoded $forbiddenT9Hint hint",
            speedDialRaw.contains(forbiddenT9Hint, ignoreCase = true)
        )

        assertAllLazyCallsHaveKeysAndContentTypes("KeypadScreen.kt", keypadSanitized)
        assertAllLazyCallsHaveKeysAndContentTypes("SpeedDialSheet.kt", speedDialSanitized)

        assertTrue(
            "KeypadScreen must format numbers via PhoneNormalizer.format",
            keypadSanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "SpeedDialSheet must format numbers via PhoneNormalizer.format",
            speedDialSanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "KeypadScreen must use PharosSpacing.minTouchTarget (>= 48.dp)",
            keypadSanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "SpeedDialSheet must use PharosSpacing.minTouchTarget (>= 48.dp)",
            speedDialSanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "SpeedDialSheet must use stable slot keys",
            speedDialSanitized.contains("key(speedDialSlotKey(slot))")
        )
    }

    // --- 4. PharosDialerNav (P1-D2 & ON_RESUME observer wiring) ---

    @Test
    fun pharosDialerNav_defaultDialerPillTruthTableAndLocalizedTitles() {
        for (tab in PharosDialerTab.entries) {
            val expectedWhenNotDefault = (tab == PharosDialerTab.KEYPAD)
            assertEquals(
                "shouldShowDefaultDialerPill(false, $tab) mismatch",
                expectedWhenNotDefault,
                shouldShowDefaultDialerPill(isDefaultDialer = false, selectedTab = tab)
            )
            assertFalse(
                "Pill must NEVER show when already default dialer (tab=$tab)",
                shouldShowDefaultDialerPill(isDefaultDialer = true, selectedTab = tab)
            )
        }
        assertTrue(shouldShowDefaultDialerPill(isDefaultDialer = false))
        assertFalse(shouldShowDefaultDialerPill(isDefaultDialer = true))

        assertEquals("Телефон", resolvePrimaryDialerTitle(isRussian = true))
        assertEquals("Phone", resolvePrimaryDialerTitle(isRussian = false))
        assertFalse(resolvePrimaryDialerTitle(true).contains("PharosDialer", ignoreCase = true))
        assertFalse(resolvePrimaryDialerTitle(false).contains("PharosDialer", ignoreCase = true))

        assertEquals("Сделать основным", resolveDefaultDialerPillLabel(isRussian = true))
        assertEquals("Set as default", resolveDefaultDialerPillLabel(isRussian = false))

        assertTrue(isRussianLocale(Locale.forLanguageTag("ru")))
        assertTrue(isRussianLocale(Locale.forLanguageTag("ru-RU")))
        assertFalse(isRussianLocale(Locale.US))
        assertFalse(isRussianLocale(Locale.ENGLISH))
        assertFalse(isRussianLocale(Locale.GERMAN))
    }

    @Test
    fun pharosDialerNav_staticGuard_noHardcodedBrandTopBarTitleAndOnResumeRegistersObservers() {
        val raw = resolveDialerSource("ui/PharosDialerNav.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(raw)

        val topBarBody = extractFunctionBody(sanitized, "DialerTopBar")
        assertNotNull("PharosDialerNav must define DialerTopBar", topBarBody)
        assertTrue(
            "DialerTopBar must resolve primary title via resolvePrimaryDialerTitle",
            topBarBody!!.contains("resolvePrimaryDialerTitle(")
        )
        assertFalse(
            "DialerTopBar must NOT render R.string.app_name as primary top-bar title",
            topBarBody.contains("R.string.app_name")
        )
        assertTrue(
            "DialerTopBar must gate pill strictly via shouldShowDefaultDialerPill",
            topBarBody.contains("shouldShowDefaultDialerPill(")
        )

        val topBarRaw = extractFunctionBody(raw, "DialerTopBar") ?: ""
        val topBarStringsAndComments = extractCommentsAndStringLiterals(topBarRaw)
        assertFalse(
            "DialerTopBar must NOT hardcode PharosDialer as top-bar title",
            topBarStringsAndComments.contains("PharosDialer")
        )
        assertFalse(
            "PharosDialerNav must NOT render a redundant 'По умолчанию' badge in top bar",
            topBarStringsAndComments.contains("По умолчанию")
        )

        val onResumePattern = Regex(
            """Lifecycle\.Event\.ON_RESUME\s*->\s*\{[\s\S]*?viewModel\.ensureObserversRegistered\(\)[\s\S]*?\}"""
        )
        assertTrue(
            "PharosDialerNav ON_RESUME handler must call viewModel.ensureObserversRegistered()",
            onResumePattern.containsMatchIn(sanitized)
        )
        assertTrue(
            "PharosDialerNav must call viewModel.ensureObserversRegistered() on permission grant as well",
            Regex("""viewModel\.ensureObserversRegistered\s*\(\s*\)""").findAll(sanitized).count() >= 3
        )

        val chipBody = extractFunctionBody(sanitized, "SetDefaultDialerChip")
        assertNotNull("PharosDialerNav must define SetDefaultDialerChip", chipBody)
        assertTrue(
            "SetDefaultDialerChip must enforce >= 48.dp touch target",
            chipBody!!.contains("PharosSpacing.minTouchTarget")
        )
    }

    // --- 5. Wave 18 Hygiene & Security Static Guard ---

    @Test
    fun wave18Files_zeroEmojisZeroLogsZeroWorldModesZeroJargon() {
        val files = listOf(
            "data/CallLogModels.kt",
            "ui/DialerViewModel.kt",
            "ui/RecentsScreen.kt",
            "ui/KeypadScreen.kt",
            "ui/SpeedDialSheet.kt",
            "ui/PharosDialerNav.kt"
        )
        for (rel in files) {
            val raw = resolveDialerSource(rel).readText(Charsets.UTF_8)
            val sanitized = stripCommentsAndStrings(raw)
            val stringsAndComments = extractCommentsAndStringLiterals(raw)

            assertNoEmojiCodePoints(rel, raw)
            assertNoAndroidLogs(rel, sanitized)
            assertNoWorldReadableModes(rel, sanitized)
            assertNoForbiddenJargon(rel, stringsAndComments)
        }
    }

    // --- Helpers ---

    private fun sampleCallEntry(
        id: Long,
        number: String,
        contactName: String = "",
        contactId: Long? = null,
        direction: CallDirection = CallDirection.INCOMING,
        timestampMillis: Long = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli(),
        durationSeconds: Long = 45L,
        simLabel: String? = null,
        organization: String = ""
    ): CallLogEntry = CallLogEntry(
        id = id,
        number = number,
        contactName = contactName,
        contactId = contactId,
        direction = direction,
        timestampMillis = timestampMillis,
        durationSeconds = durationSeconds,
        simLabel = simLabel,
        organization = organization
    )

    private fun resolveDialerSource(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/dialer/$relativeUnderPackage"),
            File("app-dialer/src/main/java/team/pharos/dialer/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected source paths exist: ${candidates.joinToString()}")
    }

    private fun extractFunctionBody(source: String, functionName: String): String? {
        val matcher = Regex("""\bfun\s+$functionName\s*\(""")
        val match = matcher.find(source) ?: return null
        val openParen = match.range.last
        val closeParen = findMatchingDelimiter(source, openParen, '(', ')')
        if (closeParen < 0) return null
        val openBrace = source.indexOf('{', closeParen + 1)
        if (openBrace < 0) return null
        val closeBrace = findMatchingDelimiter(source, openBrace, '{', '}')
        if (closeBrace < 0) return null
        return source.substring(openBrace + 1, closeBrace)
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
            "(" + "T9" + ")"
        )
        for (token in forbiddenTokens) {
            assertFalse(
                "$location must not contain technical jargon '$token'",
                text.contains(token, ignoreCase = false)
            )
        }
    }

    private fun assertNoAndroidLogs(name: String, sanitized: String) {
        assertFalse(
            "$name must not emit android.util.Log calls",
            Regex("""\bLog\.(v|d|i|w|e|wtf)\s*\(""").containsMatchIn(sanitized)
        )
    }

    private fun assertNoWorldReadableModes(name: String, sanitized: String) {
        val worldReadable = "MODE_WORLD_" + "READABLE"
        val worldWriteable = "MODE_WORLD_" + "WRITEABLE"
        assertFalse(
            "$name must not use world-accessible file modes",
            sanitized.contains(worldReadable) || sanitized.contains(worldWriteable)
        )
    }

    private fun assertNoEmojiCodePoints(location: String, text: String) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isEmojiRange = cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
            assertFalse(
                "$location must not contain emoji code point U+${cp.toString(16).uppercase()}",
                isEmojiRange
            )
            i += Character.charCount(cp)
        }
    }

    private fun assertAllLazyCallsHaveKeysAndContentTypes(screenName: String, sanitized: String) {
        val calls = findLazyDslCalls(sanitized)
        assertTrue("$screenName must define LazyColumn/LazyRow entries", calls.isNotEmpty())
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

    private fun extractCommentsAndStringLiterals(source: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(source[i])
                        i++
                    }
                    out.append('\n')
                }

                ch == '/' && next == '*' -> {
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            i += 2
                        } else {
                            out.append(cur)
                            i++
                        }
                    }
                    out.append('\n')
                }

                source.startsWith("\"\"\"", i) -> {
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(source[i])
                        i++
                    }
                    if (i < source.length) i += 3
                    out.append('\n')
                }

                ch == '"' -> {
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append(source[i]).append(source[i + 1])
                            i += 2
                        } else {
                            out.append(source[i])
                            i++
                        }
                    }
                    if (i < source.length) i++
                    out.append('\n')
                }

                else -> i++
            }
        }
        return out.toString()
    }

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
