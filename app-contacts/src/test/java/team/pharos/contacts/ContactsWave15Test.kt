package team.pharos.contacts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.ui.ALPHABET_RAIL_TOUCH_WIDTH_DP
import team.pharos.contacts.ui.CONTACTS_OBSERVER_DEBOUNCE_MS
import team.pharos.contacts.ui.CONTENT_TYPE_CONTACT_ROW
import team.pharos.contacts.ui.CONTENT_TYPE_CONTACT_SWIPEABLE
import team.pharos.contacts.ui.CONTENT_TYPE_SECTION_HEADER
import team.pharos.contacts.ui.ContactDetailQuickAction
import team.pharos.contacts.ui.ContactDetailQuickActionState
import team.pharos.contacts.ui.ContactFilter
import team.pharos.contacts.ui.ContactSection
import team.pharos.contacts.ui.ContactsHighlightRange
import team.pharos.contacts.ui.ContactsPermissionStatus
import team.pharos.contacts.ui.ContactsSearchFilter
import team.pharos.contacts.ui.DETAIL_ACTION_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.FilteredContactItem
import team.pharos.contacts.ui.MIN_LETTERS_FOR_RAIL
import team.pharos.contacts.ui.PharosContactsTab
import team.pharos.contacts.ui.buildAlphabetIndexMap
import team.pharos.contacts.ui.buildDetailQuickActionStates
import team.pharos.contacts.ui.buildDisplayedRailLabels
import team.pharos.contacts.ui.contactListItemKey
import team.pharos.contacts.ui.contactRowContentType
import team.pharos.contacts.ui.formatDetailPhoneNumber
import team.pharos.contacts.ui.isContactsEmptyStateCtaVisible
import team.pharos.contacts.ui.mapPhoneHighlightRangesToFormatted
import team.pharos.contacts.ui.resolveFastScrollLetter
import team.pharos.contacts.ui.resolveFastScrollSectionIndex
import team.pharos.contacts.ui.resolveSectionLetterForListIndex
import team.pharos.contacts.ui.shouldApplyLoadedSnapshot
import team.pharos.contacts.ui.shouldRegisterContactsObserver
import team.pharos.contacts.ui.shouldShowContactsFab

class ContactsWave15Test {

    // --- ContactsViewModel (P0-C1) ---

    @Test
    fun contactsViewModel_debounceConstantAndGenerationGuard() {
        assertEquals(300L, CONTACTS_OBSERVER_DEBOUNCE_MS)

        assertFalse(shouldApplyLoadedSnapshot(requestGeneration = 0L, latestGeneration = 0L))
        assertFalse(shouldApplyLoadedSnapshot(requestGeneration = -1L, latestGeneration = -1L))
        assertFalse(shouldApplyLoadedSnapshot(requestGeneration = 1L, latestGeneration = 2L))
        assertFalse(shouldApplyLoadedSnapshot(requestGeneration = 3L, latestGeneration = 2L))
        assertTrue(shouldApplyLoadedSnapshot(requestGeneration = 1L, latestGeneration = 1L))
        assertTrue(shouldApplyLoadedSnapshot(requestGeneration = Long.MAX_VALUE, latestGeneration = Long.MAX_VALUE))
    }

    @Test
    fun contactsViewModel_shouldRegisterContactsObserver_truthTable() {
        val booleans = listOf(false, true)
        for (hasRead in booleans) {
            for (alreadyRegistered in booleans) {
                for (isCleared in booleans) {
                    val expected = hasRead && !alreadyRegistered && !isCleared
                    assertEquals(
                        "hasRead=$hasRead, alreadyRegistered=$alreadyRegistered, isCleared=$isCleared",
                        expected,
                        shouldRegisterContactsObserver(
                            hasReadPermission = hasRead,
                            isAlreadyRegistered = alreadyRegistered,
                            isCleared = isCleared
                        )
                    )
                }
            }
        }
        assertTrue(shouldRegisterContactsObserver(hasReadPermission = true, isAlreadyRegistered = false))
    }

    @Test
    fun contactsViewModel_staticGuardsForContentObserverLifecycleAndNoPiiLogs() {
        val source = resolveSourceFile("ui/ContactsViewModel.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)

        assertTrue(
            "ContactsViewModel must expose public ensureContactsObserverRegistered()",
            Regex("""(?<!private\s)(?<!internal\s)\bfun\s+ensureContactsObserverRegistered\s*\(\s*\)""")
                .containsMatchIn(sanitized)
        )
        assertTrue(
            "ContactsViewModel must register ContentObserver on ContactsContract.Contacts.CONTENT_URI",
            sanitized.contains("ContactsContract.Contacts.CONTENT_URI") &&
                sanitized.contains("registerContentObserver")
        )
        assertTrue(
            "ContactsViewModel must catch SecurityException when registering observer",
            sanitized.contains("SecurityException")
        )
        assertTrue(
            "ContactsViewModel must guard loads with AtomicLong loadGeneration",
            sanitized.contains("AtomicLong") && sanitized.contains("shouldApplyLoadedSnapshot")
        )
        assertTrue(
            "ContactsViewModel must debounce observer reloads with CONTACTS_OBSERVER_DEBOUNCE_MS",
            sanitized.contains("delay(CONTACTS_OBSERVER_DEBOUNCE_MS)")
        )

        val onClearedBlock = extractFunctionBody(sanitized, "onCleared")
        assertNotNull("ContactsViewModel must override onCleared()", onClearedBlock)
        assertTrue(
            "onCleared() must unregister contacts observer",
            onClearedBlock!!.contains("unregisterContactsObserver()") ||
                onClearedBlock.contains("unregisterContentObserver")
        )
        assertTrue(
            "onCleared() must cancel pending observer debounce",
            onClearedBlock.contains("cancelPendingObserverRefresh()") ||
                onClearedBlock.contains("observerDebounceJob")
        )
        assertTrue(
            "ContactsViewModel must call unregisterContentObserver",
            sanitized.contains("unregisterContentObserver")
        )
        assertFalse(
            "ContactsViewModel must not emit android.util.Log calls",
            Regex("""\bLog\.(v|d|i|w|e|wtf)\s*\(""").containsMatchIn(sanitized)
        )
    }

    // --- ContactsSearchFilter (P1-C1) ---

    @Test
    fun searchFilter_t9MatchesLatinNamesWordsInitialsAndOrganization() {
        val alice = ContactRecord(
            id = 1L,
            displayName = "Alice Brown",
            organization = "Northwind",
            phones = listOf("+15550001111")
        )
        val bob = ContactRecord(
            id = 2L,
            displayName = "Robert Smith",
            organization = "SignalLab",
            phones = listOf("+15550002222")
        )

        // Alice -> 25423; Brown -> 27696; AB initials -> 22; Signal -> 744625
        assertTrue(ContactsSearchFilter.matchesQuery(alice, "25423"))
        assertFalse(ContactsSearchFilter.matchesQuery(bob, "25423"))

        assertTrue(ContactsSearchFilter.matchesQuery(alice, "27696"))
        assertFalse(ContactsSearchFilter.matchesQuery(bob, "27696"))

        assertTrue(ContactsSearchFilter.matchesQuery(alice, "22"))
        assertTrue(ContactsSearchFilter.matchesQuery(bob, "744625"))

        val nameRanges = ContactsSearchFilter.findTextMatchRanges("Alice Brown", "25423")
        assertEquals(listOf(0..4), nameRanges)

        val wordRanges = ContactsSearchFilter.findTextMatchRanges("Alice Brown", "27696")
        assertEquals(listOf(6..10), wordRanges)

        val initialsRanges = ContactsSearchFilter.findTextMatchRanges("Alice Brown", "22")
        assertEquals(listOf(0..0, 6..6), initialsRanges)
    }

    @Test
    fun searchFilter_t9MatchesCyrillicNamesWordsInitialsAndOrganization() {
        val ivan = ContactRecord(
            id = 10L,
            displayName = "Иван Петров",
            organization = "Фобос",
            phones = listOf("+79010000001")
        )
        val olga = ContactRecord(
            id = 11L,
            displayName = "Ольга Сидорова",
            organization = "Маяк",
            phones = listOf("+79010000002")
        )

        // Иван -> 4225; Петров -> 536652; ИП initials -> 45; Фобос -> 75256
        assertTrue(ContactsSearchFilter.matchesQuery(ivan, "4225"))
        assertFalse(ContactsSearchFilter.matchesQuery(olga, "4225"))

        assertTrue(ContactsSearchFilter.matchesQuery(ivan, "536652"))
        assertFalse(ContactsSearchFilter.matchesQuery(olga, "536652"))

        assertTrue(ContactsSearchFilter.matchesQuery(ivan, "45"))
        assertTrue(ContactsSearchFilter.matchesQuery(ivan, "75256"))
        assertFalse(ContactsSearchFilter.matchesQuery(olga, "75256"))

        val cyrRanges = ContactsSearchFilter.findTextMatchRanges("Иван Петров", "4225")
        assertEquals(listOf(0..3), cyrRanges)
        assertEquals("Иван", "Иван Петров".substring(cyrRanges.single()))

        val sections = ContactsSearchFilter.buildSections(
            contacts = listOf(ivan, olga),
            query = "4225",
            filter = ContactFilter.ALL
        )
        val items = sections.flatMap { it.items }
        assertEquals(listOf(10L), items.map { it.contact.id })
        assertEquals(listOf(ContactsHighlightRange(0, 4)), items.single().nameMatches)
    }

    @Test
    fun searchFilter_ruPlusSevenAndEightEquivalenceAndAnchoring() {
        assertEquals("79991234567", ContactsSearchFilter.normalizePhoneSearchDigits("8 (999) 123-45-67"))
        assertEquals("79991234567", ContactsSearchFilter.normalizePhoneSearchDigits("+7 999 123-45-67"))
        assertEquals("7999", ContactsSearchFilter.normalizePhoneSearchDigits("8999"))
        assertEquals("799", ContactsSearchFilter.normalizePhoneSearchDigits("+799"))
        assertEquals("810491234567", ContactsSearchFilter.normalizePhoneSearchDigits("810 49 123 4567"))
        assertEquals("89991234567", ContactsSearchFilter.normalizePhoneSearchDigits("+8 999 123-45-67"))
        assertEquals("", ContactsSearchFilter.normalizePhoneSearchDigits(null))
        assertEquals("", ContactsSearchFilter.normalizePhoneSearchDigits("   "))

        val plusSevenContact = ContactRecord(
            id = 1L,
            displayName = "Alpha",
            phones = listOf("+7 999 123-45-67")
        )
        val eightContact = ContactRecord(
            id = 2L,
            displayName = "Beta",
            phones = listOf("8 (999) 123-45-67")
        )
        val localTenDigitContact = ContactRecord(
            id = 3L,
            displayName = "Gamma",
            phones = listOf("999 123-45-67")
        )
        val usContact = ContactRecord(
            id = 4L,
            displayName = "Delta",
            phones = listOf("+1 555 799-1234")
        )
        val intl810Contact = ContactRecord(
            id = 5L,
            displayName = "Epsilon",
            phones = listOf("810491234567")
        )
        val spbContact = ContactRecord(
            id = 6L,
            displayName = "Zeta",
            phones = listOf("+7 (812) 123-45-67")
        )

        // 8999 matches +7 999 ..., 8 (999) ..., and 999 ...
        assertTrue(ContactsSearchFilter.matchesQuery(plusSevenContact, "8999"))
        assertTrue(ContactsSearchFilter.matchesQuery(eightContact, "8999"))
        assertTrue(ContactsSearchFilter.matchesQuery(localTenDigitContact, "8999"))

        // +799 matches +7 999 ..., 8 (999) ..., and 999 ..., but NOT US +1 555 799-... or 810...
        assertTrue(ContactsSearchFilter.matchesQuery(plusSevenContact, "+799"))
        assertTrue(ContactsSearchFilter.matchesQuery(eightContact, "+799"))
        assertTrue(ContactsSearchFilter.matchesQuery(localTenDigitContact, "+799"))
        assertFalse(ContactsSearchFilter.matchesQuery(usContact, "+799"))
        assertFalse(ContactsSearchFilter.matchesQuery(intl810Contact, "+710"))

        // Explicit +899 must NOT match Russian 8 (999)...
        assertFalse(ContactsSearchFilter.matchesQuery(eightContact, "+899"))
        assertFalse(ContactsSearchFilter.matchesQuery(plusSevenContact, "+899"))

        // Substring 999123 matches all three RU formats
        assertTrue(ContactsSearchFilter.matchesQuery(plusSevenContact, "999123"))
        assertTrue(ContactsSearchFilter.matchesQuery(eightContact, "999123"))
        assertTrue(ContactsSearchFilter.matchesQuery(localTenDigitContact, "999123"))

        // Exact raw substring 812 matches area code inside +7 (812) ...
        assertTrue(ContactsSearchFilter.matchesQuery(spbContact, "812"))
    }

    @Test
    fun searchFilter_findDigitAndTextMatchRanges_boundsAndFormatting() {
        val r1 = ContactsSearchFilter.findDigitMatchRanges("+7 999 123-45-67", "8999")
        assertEquals(listOf(1..5), r1)
        assertEquals("7 999", "+7 999 123-45-67".substring(r1.single()))

        val r2 = ContactsSearchFilter.findDigitMatchRanges("8 (999) 123-45-67", "+799")
        assertEquals(listOf(0..4), r2)
        assertEquals("8 (99", "8 (999) 123-45-67".substring(r2.single()))

        val r3 = ContactsSearchFilter.findDigitMatchRanges("8 (999) 123-45-67", "999123")
        assertEquals(listOf(3..10), r3)
        assertEquals("999) 123", "8 (999) 123-45-67".substring(r3.single()))

        val r4 = ContactsSearchFilter.findDigitMatchRanges("999 123-45-67", "+7999")
        assertEquals(listOf(0..2), r4)
        assertEquals("999", "999 123-45-67".substring(r4.single()))

        val r5 = ContactsSearchFilter.findDigitMatchRanges("+7 (812) 123-45-67", "812")
        assertEquals(listOf(4..6), r5)
        assertEquals("812", "+7 (812) 123-45-67".substring(r5.single()))

        // Direct text highlighting
        val textDirect = ContactsSearchFilter.findTextMatchRanges("Мария Смирнова", "смир")
        assertEquals(listOf(6..9), textDirect)
        assertEquals("Смир", "Мария Смирнова".substring(textDirect.single()))

        // Null / empty / blank safety
        assertTrue(ContactsSearchFilter.findDigitMatchRanges(null, "999").isEmpty())
        assertTrue(ContactsSearchFilter.findDigitMatchRanges("", "999").isEmpty())
        assertTrue(ContactsSearchFilter.findDigitMatchRanges("+79991234567", null).isEmpty())
        assertTrue(ContactsSearchFilter.findDigitMatchRanges("+79991234567", "   ").isEmpty())
        assertTrue(ContactsSearchFilter.findTextMatchRanges(null, "abc").isEmpty())
        assertTrue(ContactsSearchFilter.findTextMatchRanges("", "abc").isEmpty())
        assertTrue(ContactsSearchFilter.findTextMatchRanges("Alice", null).isEmpty())
        assertTrue(ContactsSearchFilter.findTextMatchRanges("Alice", "   ").isEmpty())
        assertTrue(ContactsSearchFilter.findMatchRanges("Alice", "   ").isEmpty())

        val contact = ContactRecord(id = 99L, displayName = "Alice", phones = listOf("+79991234567"))
        assertTrue(ContactsSearchFilter.matchesQuery(contact, ""))
        assertTrue(ContactsSearchFilter.matchesQuery(contact, "   \t  "))
    }

    @Test
    fun searchFilter_isRegexSafeAndRegexFree() {
        val hostileQueries = listOf(
            "(.*)+[a-z]\\d+$^?",
            "[unclosed",
            "(a+)+$",
            "\\Q\\E++*?",
            "((("
        )
        val contact = ContactRecord(
            id = 77L,
            displayName = "Alice [unclosed] (test)",
            phones = listOf("+7 999 123-45-67")
        )

        for (query in hostileQueries) {
            ContactsSearchFilter.matchesQuery(contact, query)
            ContactsSearchFilter.findTextMatchRanges(contact.displayName, query)
            ContactsSearchFilter.findDigitMatchRanges("+7 999 123-45-67", query)
            ContactsSearchFilter.findMatchRanges(contact.displayName, query)
        }
        assertTrue(ContactsSearchFilter.matchesQuery(contact, "[unclosed"))
        assertEquals(listOf(6..14), ContactsSearchFilter.findTextMatchRanges(contact.displayName, "[unclosed"))

        val filterSource = stripCommentsAndStrings(
            resolveSourceFile("ui/ContactsSearchFilter.kt").readText(Charsets.UTF_8)
        )
        assertFalse(
            "ContactsSearchFilter must avoid Regex allocations in search loops",
            Regex("""\b(Regex|toRegex|Pattern\.compile)\b""").containsMatchIn(filterSource)
        )
    }

    @Test
    fun searchFilter_scalesCleanlyAcross1200Contacts() {
        val contacts = List(1200) { idx ->
            ContactRecord(
                id = idx.toLong() + 1L,
                displayName = if (idx == 888) "Иван Петров" else "Contact $idx",
                phones = listOf("+7 999 ${100 + (idx % 900)}-${10 + (idx % 90)}-${10 + (idx % 80)}")
            )
        }

        val t9Sections = ContactsSearchFilter.buildSections(
            contacts = contacts,
            query = "4225",
            filter = ContactFilter.ALL
        )
        assertEquals(listOf(889L), t9Sections.flatMap { it.items }.map { it.contact.id })

        val ruSections = ContactsSearchFilter.buildSections(
            contacts = contacts,
            query = "8999988",
            filter = ContactFilter.ALL
        )
        assertTrue(ruSections.flatMap { it.items }.any { it.contact.id == 889L })
    }

    // --- ContactsListScreen & ContactDetailScreen ---

    @Test
    fun contactsList_fastScrollIndexHelpersAndRailSampling() {
        assertTrue(ALPHABET_RAIL_TOUCH_WIDTH_DP >= 48)
        assertTrue(MIN_LETTERS_FOR_RAIL >= 1)

        assertTrue(buildAlphabetIndexMap(emptyList()).isEmpty())

        val sections = listOf(
            ContactSection(key = "А", items = listOf(sampleFilteredItem(1L, "А"), sampleFilteredItem(2L, "А"))),
            ContactSection(key = "Б", items = listOf(sampleFilteredItem(3L, "Б"))),
            ContactSection(key = "В", items = listOf(sampleFilteredItem(4L, "В"), sampleFilteredItem(5L, "В"), sampleFilteredItem(6L, "В"))),
            ContactSection(key = "A", items = listOf(sampleFilteredItem(7L, "A")))
        )
        val indexMap = buildAlphabetIndexMap(sections)
        // А: header 0, items 1,2 -> next 3; Б: header 3, item 4 -> next 5; В: header 5, items 6,7,8 -> next 9; A: header 9
        assertEquals(mapOf("А" to 0, "Б" to 3, "В" to 5, "A" to 9), indexMap)

        val letters = listOf("А", "Б", "В", "A")
        assertNull(resolveFastScrollLetter(10f, 0, letters))
        assertNull(resolveFastScrollLetter(Float.NaN, 400, letters))
        assertNull(resolveFastScrollLetter(Float.POSITIVE_INFINITY, 400, letters))
        assertNull(resolveFastScrollLetter(10f, 400, emptyList()))

        assertEquals("А", resolveFastScrollLetter(-50f, 400, letters))
        assertEquals("А", resolveFastScrollLetter(0f, 400, letters))
        assertEquals("Б", resolveFastScrollLetter(150f, 400, letters))
        assertEquals("В", resolveFastScrollLetter(250f, 400, letters))
        assertEquals("A", resolveFastScrollLetter(400f, 400, letters))
        assertEquals("A", resolveFastScrollLetter(999f, 400, letters))

        assertEquals(0, resolveFastScrollSectionIndex(10f, 400, letters, indexMap))
        assertEquals(3, resolveFastScrollSectionIndex(150f, 400, letters, indexMap))
        assertEquals(5, resolveFastScrollSectionIndex(250f, 400, letters, indexMap))
        assertEquals(9, resolveFastScrollSectionIndex(390f, 400, letters, indexMap))
        assertNull(resolveFastScrollSectionIndex(10f, 0, letters, indexMap))

        assertNull(resolveSectionLetterForListIndex(-1, indexMap))
        assertNull(resolveSectionLetterForListIndex(0, emptyMap()))
        assertEquals("А", resolveSectionLetterForListIndex(0, indexMap))
        assertEquals("А", resolveSectionLetterForListIndex(2, indexMap))
        assertEquals("Б", resolveSectionLetterForListIndex(3, indexMap))
        assertEquals("Б", resolveSectionLetterForListIndex(4, indexMap))
        assertEquals("В", resolveSectionLetterForListIndex(5, indexMap))
        assertEquals("В", resolveSectionLetterForListIndex(8, indexMap))
        assertEquals("A", resolveSectionLetterForListIndex(9, indexMap))
        assertEquals("A", resolveSectionLetterForListIndex(15, indexMap))

        assertTrue(buildDisplayedRailLabels(emptyList(), 10).isEmpty())
        assertTrue(buildDisplayedRailLabels(letters, 0).isEmpty())
        assertEquals(letters, buildDisplayedRailLabels(letters, 10))
        assertEquals(listOf("А"), buildDisplayedRailLabels(letters, 1))

        val bilingualLetters = (0 until 58).map { "L$it" }
        val sampled = buildDisplayedRailLabels(bilingualLetters, 24)
        assertEquals(24, sampled.size)
        assertEquals("L0", sampled.first())
        assertEquals("L57", sampled.last())
    }

    @Test
    fun contactsList_itemKeyContentTypeAndPhoneHighlightMapping() {
        assertEquals("contact_42", contactListItemKey("А", 42L, 0))
        assertEquals("contact_А_idx_3", contactListItemKey("А", 0L, 3))
        assertEquals("contact_#_idx_1", contactListItemKey("#", -5L, 1))

        assertEquals(CONTENT_TYPE_CONTACT_SWIPEABLE, contactRowContentType(false, "+79991234567"))
        assertEquals(CONTENT_TYPE_CONTACT_ROW, contactRowContentType(true, "+79991234567"))
        assertEquals(CONTENT_TYPE_CONTACT_ROW, contactRowContentType(false, null))
        assertEquals(CONTENT_TYPE_CONTACT_ROW, contactRowContentType(false, "   "))
        assertEquals("section_header", CONTENT_TYPE_SECTION_HEADER)

        // 11-digit raw phone -> formatted +7 (999) 123-45-67
        val rawRu = "8 (999) 123-45-67"
        val formattedRu = PhoneNormalizer.format(rawRu)
        assertEquals("+7 (999) 123-45-67", formattedRu)
        val rawMatches = ContactsSearchFilter.findMatchRanges(rawRu, "8999")
        val mapped = mapPhoneHighlightRangesToFormatted(rawRu, formattedRu, rawMatches)
        assertEquals(1, mapped.size)
        assertEquals("7 (999", formattedRu.substring(mapped.single().start, mapped.single().endExclusive))

        // 10-digit local phone -> formatted +7 (999) 123-45-67 (digitShift = +1)
        val rawLocal = "9991234567"
        val formattedLocal = PhoneNormalizer.format(rawLocal)
        assertEquals("+7 (999) 123-45-67", formattedLocal)
        val localMapped = mapPhoneHighlightRangesToFormatted(
            rawPhone = rawLocal,
            formattedPhone = formattedLocal,
            rawMatches = listOf(ContactsHighlightRange(0, 3))
        )
        assertEquals(1, localMapped.size)
        assertEquals("999", formattedLocal.substring(localMapped.single().start, localMapped.single().endExclusive))

        assertTrue(mapPhoneHighlightRangesToFormatted("", formattedRu, rawMatches).isEmpty())
        assertTrue(mapPhoneHighlightRangesToFormatted(rawRu, formattedRu, emptyList()).isEmpty())
    }

    @Test
    fun contactDetail_quickActionsAndPhoneFormatter() {
        assertTrue(DETAIL_ACTION_MIN_TOUCH_TARGET_DP >= 48)

        assertEquals(
            listOf(
                ContactDetailQuickActionState(ContactDetailQuickAction.CALL, enabled = true),
                ContactDetailQuickActionState(ContactDetailQuickAction.SMS, enabled = true),
                ContactDetailQuickActionState(ContactDetailQuickAction.NOTE, enabled = true),
                ContactDetailQuickActionState(ContactDetailQuickAction.QR, enabled = true)
            ),
            buildDetailQuickActionStates(hasPhone = true)
        )
        assertEquals(
            listOf(
                ContactDetailQuickActionState(ContactDetailQuickAction.CALL, enabled = false),
                ContactDetailQuickActionState(ContactDetailQuickAction.SMS, enabled = false),
                ContactDetailQuickActionState(ContactDetailQuickAction.NOTE, enabled = true),
                ContactDetailQuickActionState(ContactDetailQuickAction.QR, enabled = true)
            ),
            buildDetailQuickActionStates(hasPhone = false)
        )

        assertEquals("+7 (999) 123-45-67", formatDetailPhoneNumber("89991234567"))
        assertEquals("+7 (999) 123-45-67", formatDetailPhoneNumber("+79991234567"))
        assertEquals("900", formatDetailPhoneNumber("900"))
        assertEquals("", formatDetailPhoneNumber("   "))
    }

    @Test
    fun contactsListAndDetail_staticGuardsForLazyKeysContentTypeTouchTargetsAndActions() {
        val listSource = resolveSourceFile("ui/ContactsListScreen.kt").readText(Charsets.UTF_8)
        val listSanitized = stripCommentsAndStrings(listSource)

        val lazyCalls = findLazyDslCalls(listSanitized)
        assertTrue("ContactsListScreen must define LazyColumn entries", lazyCalls.isNotEmpty())
        for (call in lazyCalls) {
            assertTrue(
                "ContactsListScreen.${call.name} at line ${call.lineNumber} must specify explicit key =",
                call.hasExplicitKey
            )
            assertTrue(
                "ContactsListScreen.${call.name} at line ${call.lineNumber} must specify explicit contentType =",
                call.hasExplicitContentType
            )
        }
        assertTrue(
            "ContactsListScreen must memoize buildAlphabetIndexMap via remember(...)",
            Regex("""remember\s*\([^)]*\)\s*\{\s*buildAlphabetIndexMap\s*\(""").containsMatchIn(listSanitized)
        )
        assertTrue(
            "ContactsListScreen must format phones via PhoneNormalizer.format",
            listSanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "ContactsListScreen must enforce minTouchTarget on action buttons",
            listSanitized.contains("PharosSpacing.minTouchTarget") &&
                listSanitized.contains("AlphabetRailTouchWidth")
        )

        val detailSource = resolveSourceFile("ui/ContactDetailScreen.kt").readText(Charsets.UTF_8)
        val detailSanitized = stripCommentsAndStrings(detailSource)

        assertTrue(
            "ContactDetailScreen must wire Call, SMS, Note, and QR quick actions",
            detailSanitized.contains("ContactDetailQuickAction.CALL") &&
                detailSanitized.contains("ContactDetailQuickAction.SMS") &&
                detailSanitized.contains("ContactDetailQuickAction.NOTE") &&
                detailSanitized.contains("ContactDetailQuickAction.QR")
        )
        assertTrue(
            "ContactDetailScreen must enforce >= 48.dp touch target via PharosSpacing.minTouchTarget",
            detailSanitized.contains("minWidth = PharosSpacing.minTouchTarget") &&
                detailSanitized.contains("minHeight = QuickActionMinHeight")
        )
        assertTrue(
            "ContactDetailScreen must format phone numbers via PhoneNormalizer.format",
            detailSanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "ContactDetailScreen quick actions must expose accessible contentDescription",
            detailSanitized.contains("contentDescription = actionContentDescription")
        )
    }

    // --- PharosContactsNav (P1-C3) ---

    @Test
    fun pharosContactsNav_shouldShowContactsFab_exhaustiveTruthTable() {
        for (tab in PharosContactsTab.entries) {
            for (permission in ContactsPermissionStatus.entries) {
                for (multiSelect in listOf(false, true)) {
                    for (count in listOf(0, 1, 25)) {
                        for (isLoading in listOf(false, true)) {
                            for (hasError in listOf(false, true)) {
                                val expectedEmptyCta = tab == PharosContactsTab.CONTACTS &&
                                    permission == ContactsPermissionStatus.GRANTED &&
                                    !isLoading &&
                                    !hasError &&
                                    count <= 0
                                assertEquals(
                                    "emptyCta tab=$tab perm=$permission count=$count loading=$isLoading err=$hasError",
                                    expectedEmptyCta,
                                    isContactsEmptyStateCtaVisible(
                                        selectedTab = tab,
                                        permissionStatus = permission,
                                        totalContactsCount = count,
                                        isLoading = isLoading,
                                        hasError = hasError
                                    )
                                )

                                val expectedFab = tab == PharosContactsTab.CONTACTS &&
                                    permission == ContactsPermissionStatus.GRANTED &&
                                    !multiSelect &&
                                    !hasError &&
                                    count > 0
                                assertEquals(
                                    "showFab tab=$tab perm=$permission multi=$multiSelect count=$count loading=$isLoading err=$hasError",
                                    expectedFab,
                                    shouldShowContactsFab(
                                        selectedTab = tab,
                                        permissionStatus = permission,
                                        isMultiSelectActive = multiSelect,
                                        totalContactsCount = count,
                                        isLoading = isLoading,
                                        hasError = hasError
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // Key regression assertions:
        // Empty-state CTA visible -> FAB hidden (no duplicate CTA)
        assertFalse(
            shouldShowContactsFab(
                selectedTab = PharosContactsTab.CONTACTS,
                permissionStatus = ContactsPermissionStatus.GRANTED,
                isMultiSelectActive = false,
                totalContactsCount = 0,
                isLoading = false,
                hasError = false
            )
        )
        // Populated list during live refresh -> FAB stays visible
        assertTrue(
            shouldShowContactsFab(
                selectedTab = PharosContactsTab.CONTACTS,
                permissionStatus = ContactsPermissionStatus.GRANTED,
                isMultiSelectActive = false,
                totalContactsCount = 12,
                isLoading = true,
                hasError = false
            )
        )
    }

    @Test
    fun pharosContactsNav_staticGuardsForTopBarTitleFabAndOnResumeObserver() {
        val source = resolveSourceFile("ui/PharosContactsNav.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)

        val topBarBody = extractFunctionBody(source, "PharosContactsTopBar")
        assertNotNull("PharosContactsNav must define PharosContactsTopBar", topBarBody)
        assertFalse(
            "PharosContactsTopBar must not hardcode \"PharosContacts\" brand title",
            topBarBody!!.contains("\"PharosContacts\"")
        )
        assertFalse(
            "PharosContactsTopBar must not reference R.string.app_name as primary top-bar title",
            topBarBody.contains("R.string.app_name")
        )
        assertTrue(
            "PharosContactsTopBar must use localized R.string.tab_contacts for primary Contacts header",
            topBarBody.contains("stringResource(R.string.tab_contacts)")
        )

        assertTrue(
            "PharosContactsNav must gate FloatingActionButton with shouldShowContactsFab",
            sanitized.contains("shouldShowContactsFab(") &&
                Regex("""floatingActionButton\s*=\s*\{\s*if\s*\(\s*showContactsFab\s*\)""")
                    .containsMatchIn(sanitized)
        )

        val onResumePattern = Regex(
            """Lifecycle\.Event\.ON_RESUME\s*\)\s*\{[^}]*viewModel\.ensureContactsObserverRegistered\s*\(\s*\)""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        assertTrue(
            "PharosContactsNav ON_RESUME observer must call viewModel.ensureContactsObserverRegistered()",
            onResumePattern.containsMatchIn(sanitized)
        )
    }

    // --- Helpers ---

    private fun sampleFilteredItem(id: Long, sectionKey: String): FilteredContactItem =
        FilteredContactItem(
            contact = ContactRecord(id = id, displayName = "Name $id", phones = listOf("+7999000000$id")),
            primaryPhone = "+7999000000$id",
            sectionKey = sectionKey
        )

    private fun resolveSourceFile(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/contacts/$relativeUnderPackage"),
            File("app-contacts/src/main/java/team/pharos/contacts/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
    }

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
