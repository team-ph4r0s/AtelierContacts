package team.pharos.contacts

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.data.ContactActionsHelper
import team.pharos.contacts.data.ContactSnapshotCodec
import team.pharos.contacts.qr.QrCodeEncoder
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_EMPTY
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_INCOMPLETE_ROW
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_NAME_ROW
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_OVERVIEW
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_PHONE_ROW
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_SECTION_HEADER
import team.pharos.contacts.ui.CONTENT_TYPE_HYGIENE_TOGGLE
import team.pharos.contacts.ui.CONTENT_TYPE_TRASH_BANNER
import team.pharos.contacts.ui.CONTENT_TYPE_TRASH_EMPTY
import team.pharos.contacts.ui.CONTENT_TYPE_TRASH_ITEM
import team.pharos.contacts.ui.CONTENT_TYPE_TRASH_SECTION_HEADER
import team.pharos.contacts.ui.CONTENT_TYPE_UNDO_ITEM
import team.pharos.contacts.ui.CONTENT_TYPE_UNDO_SECTION_HEADER
import team.pharos.contacts.ui.ContactEditorSaveGuard
import team.pharos.contacts.ui.EDITOR_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.EDITOR_SAVE_DEBOUNCE_MS
import team.pharos.contacts.ui.EditorExitAction
import team.pharos.contacts.ui.EditorValidationResult
import team.pharos.contacts.ui.HYGIENE_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.QR_DEFAULT_QUIET_ZONE_MODULES
import team.pharos.contacts.ui.QR_MAX_BITMAP_DIMENSION_PX
import team.pharos.contacts.ui.QR_MAX_PAYLOAD_BYTES
import team.pharos.contacts.ui.QR_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.QrPayloadResult
import team.pharos.contacts.ui.TRASH_MIN_TOUCH_TARGET_DP
import team.pharos.contacts.ui.TRASH_RETENTION_DAYS
import team.pharos.contacts.ui.UndoSnapshotPreview
import team.pharos.contacts.ui.computeQrBitmapDimensionPx
import team.pharos.contacts.ui.evaluateQrPayload
import team.pharos.contacts.ui.extractQrPhoneSubtitle
import team.pharos.contacts.ui.extractTrashPhonePreview
import team.pharos.contacts.ui.extractUndoSnapshotPreview
import team.pharos.contacts.ui.formatEditorPhoneHintLabel
import team.pharos.contacts.ui.formatEditorPhonePreview
import team.pharos.contacts.ui.formatHygienePhoneTransition
import team.pharos.contacts.ui.formatHygienePrimaryPhone
import team.pharos.contacts.ui.formatHygieneTrashSummary
import team.pharos.contacts.ui.formatTrashRetentionLabel
import team.pharos.contacts.ui.formatUndoSnapshotPreviewLine
import team.pharos.contacts.ui.hasUnsavedEditorChanges
import team.pharos.contacts.ui.hygieneIssueItemKey
import team.pharos.contacts.ui.isAddressBookClean
import team.pharos.contacts.ui.resolveEditorExitAction
import team.pharos.contacts.ui.sanitizeQrDisplayText
import team.pharos.contacts.ui.trashDaysRemaining
import team.pharos.contacts.ui.trashListItemKey
import team.pharos.contacts.ui.undoHistoryItemKey
import team.pharos.contacts.ui.validateEditorContactInput
import team.pharos.contacts.widget.WIDGET_MAX_LABEL_LENGTH
import team.pharos.contacts.widget.WIDGET_MAX_PHONE_LENGTH
import team.pharos.contacts.widget.WIDGET_REQUEST_CODE_STRIDE
import team.pharos.contacts.widget.buildWidgetDialUri
import team.pharos.contacts.widget.buildWidgetOpenContactUri
import team.pharos.contacts.widget.extractInitial
import team.pharos.contacts.widget.extractWidgetDisplayInitials
import team.pharos.contacts.widget.formatWidgetPhoneDisplay
import team.pharos.contacts.widget.sanitizeSingleLine
import team.pharos.contacts.widget.widgetRequestCode
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosDeepLinkParser

class ContactsWave17Test {

    // --- 1. Interop & Deep-Link Hardening (ContactActionsHelper & MainActivity) ---

    @Test
    fun contactActionsHelper_stripsControlAndBidiCharsAndCapsTextLength() {
        val dirtySingle = "  \u202EАнна\u0000\u200F\r\n\tПетрова\u0085\uFEFF  "
        val cleanedSingle = ContactActionsHelper.sanitizeInteropText(
            raw = dirtySingle,
            maxChars = ContactActionsHelper.MAX_INTEROP_NAME_LENGTH,
            allowMultiline = false
        )
        assertEquals("Анна Петрова", cleanedSingle)

        val dirtyMulti = "  Первая строка\u202E\r\nВторая\u0007\tстрока\u2066\nТретья\u009F  "
        val cleanedMulti = ContactActionsHelper.sanitizeInteropText(
            raw = dirtyMulti,
            maxChars = ContactActionsHelper.MAX_INTEROP_NOTE_LENGTH,
            allowMultiline = true
        )
        assertEquals("Первая строка\nВторая\tстрока\nТретья", cleanedMulti)

        val longCyrillic = "Б".repeat(500)
        val capped = ContactActionsHelper.sanitizeInteropText(
            raw = longCyrillic,
            maxChars = 40,
            allowMultiline = false
        )
        assertNotNull(capped)
        assertEquals(40, capped!!.length)
        assertNull(ContactActionsHelper.sanitizeInteropText("\u202E\u0000\u200B   ", maxChars = 40))
        assertNull(ContactActionsHelper.sanitizeInteropText("valid", maxChars = 0))
        assertTrue(ContactActionsHelper.isUnsafeInteropChar('\u202E'))
        assertTrue(ContactActionsHelper.isUnsafeInteropChar('\u0000'))
        assertFalse(ContactActionsHelper.isUnsafeInteropChar('Я'))
    }

    @Test
    fun contactActionsHelper_validatesPhonesEmailsWebsitesAndBuildsSafeUris() {
        assertEquals("+79005550101", ContactActionsHelper.sanitizeInteropPhone("\u202E+7 (900) 555-01-01\u0000"))
        assertEquals("+79005550101", ContactActionsHelper.sanitizeInteropPhone("+7 900 555-01-01 доб. 204"))
        assertEquals("+79005550101", ContactActionsHelper.sanitizeInteropPhone("+7 900 555-01-01 ext. 88"))
        assertEquals("tel:+79005550101", ContactActionsHelper.buildSafeCallUri("+7 (900) 555-01-01"))
        assertEquals("smsto:+79005550101", ContactActionsHelper.buildSafeSmsUri("+7 (900) 555-01-01"))

        // Reject MMI/USSD, DTMF pauses, embedded schemes, misplaced plus, and oversized numbers.
        assertNull(ContactActionsHelper.sanitizeInteropPhone("*100#"))
        assertNull(ContactActionsHelper.sanitizeInteropPhone("+79005550101;123"))
        assertNull(ContactActionsHelper.sanitizeInteropPhone("+79005550101,123"))
        assertNull(ContactActionsHelper.sanitizeInteropPhone("tel:+79005550101"))
        assertNull(ContactActionsHelper.sanitizeInteropPhone("7900+5550101"))
        assertNull(ContactActionsHelper.sanitizeInteropPhone("1".repeat(ContactActionsHelper.MAX_INTEROP_PHONE_LENGTH + 1)))
        assertNull(ContactActionsHelper.buildSafeCallUri("*#06#"))
        assertNull(ContactActionsHelper.buildSafeSmsUri("abc"))

        // Email sanitization and Cyrillic EAI mailto encoding.
        assertEquals("user@example.test", ContactActionsHelper.sanitizeInteropEmail(" \u202Euser@example.test\u0000 "))
        assertEquals("mailto:user@example.test", ContactActionsHelper.buildSafeMailtoUri("user@example.test"))
        val cyrillicMailto = ContactActionsHelper.buildSafeMailtoUri("почта@пример.рф")
        assertNotNull(cyrillicMailto)
        assertTrue(cyrillicMailto!!.startsWith("mailto:"))
        assertTrue(cyrillicMailto.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH)
        assertTrue(cyrillicMailto.contains("%D0%"))

        // Reject email header/URI injection.
        assertNull(ContactActionsHelper.sanitizeInteropEmail("user@example.test?subject=evil"))
        assertNull(ContactActionsHelper.sanitizeInteropEmail("user@example.test&cc=a@b.test"))
        assertNull(ContactActionsHelper.sanitizeInteropEmail("user@example.test#frag"))
        assertNull(ContactActionsHelper.sanitizeInteropEmail("a,b@example.test"))
        assertNull(ContactActionsHelper.sanitizeInteropEmail("bad-domain@localhost"))
        assertNull(ContactActionsHelper.sanitizeInteropEmail(".leading@example.test"))

        // Website URL validation and Cyrillic IDN support.
        assertEquals("https://example.test", ContactActionsHelper.sanitizeSafeWebUrl("example.test"))
        assertEquals("https://example.test:8443/profile", ContactActionsHelper.sanitizeSafeWebUrl("example.test:8443/profile"))
        assertEquals("http://example.test/page", ContactActionsHelper.sanitizeSafeWebUrl("http://example.test/page"))
        val idnUrl = ContactActionsHelper.sanitizeSafeWebUrl("пример.рф/контакты")
        assertNotNull(idnUrl)
        assertTrue(idnUrl!!.startsWith("https://xn--"))

        // Reject dangerous schemes, userinfo, backslashes, invalid ports, and control/bidi chars.
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("javascript:alert(1)"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("file:///etc/passwd"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("intent://contacts/#Intent;end"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("//example.test"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("https://user:pass@example.test"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("https://example.test\\evil"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("https://example.test:99999"))
        assertNull(ContactActionsHelper.sanitizeSafeWebUrl("https://example.test/\u202Epath"))
    }

    @Test
    fun contactActionsHelper_enforcesUriCapAndPreservesCyrillicAcrossSuiteInterop() {
        val longCyrillicAddress = "Москва, улица Тверская, дом 12, корпус 3, " + "квартира ".repeat(40)
        val geoUri = ContactActionsHelper.buildSafeGeoUri(longCyrillicAddress)
        assertNotNull(geoUri)
        assertTrue(geoUri!!.startsWith("geo:0,0?q="))
        assertTrue(
            "geo URI must stay within MAX_INTEROP_URI_LENGTH (${ContactActionsHelper.MAX_INTEROP_URI_LENGTH})",
            geoUri.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH
        )
        assertFalse(geoUri.contains('\n'))

        val dialUri = ContactActionsHelper.buildSafeDialDeepLinkUri("+7 (900) 555-01-01")
        assertNotNull(dialUri)
        assertTrue(dialUri!!.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH)
        val parsedDial = PharosDeepLinkParser.parse(dialUri) as? PharosDeepLink.DialNumber
        assertEquals("+79005550101", parsedDial?.phone)

        val recordingsUri = ContactActionsHelper.buildSafeOpenRecordingsDeepLinkUri("+7 900 555-01-02")
        assertNotNull(recordingsUri)
        assertTrue(recordingsUri!!.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH)
        val parsedRec = PharosDeepLinkParser.parse(recordingsUri) as? PharosDeepLink.OpenRecordings
        assertEquals("+79005550102", parsedRec?.filterPhone)

        val smsThreadUri = ContactActionsHelper.buildSafeSmsThreadDeepLinkUri("+7 900 555-01-03")
        assertNotNull(smsThreadUri)
        assertTrue(smsThreadUri!!.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH)
        val parsedThread = PharosDeepLinkParser.parse(smsThreadUri) as? PharosDeepLink.OpenSmsThread
        assertEquals("+79005550103", parsedThread?.phoneOrThreadId)

        val composeSmsUri = ContactActionsHelper.buildSafeComposeSmsDeepLinkUri(
            phone = "+7 900 555-01-04",
            body = "Привет!\u202E " + "Созвонимся вечером. ".repeat(30)
        )
        assertNotNull(composeSmsUri)
        assertTrue(
            "ComposeSms URI must not exceed 512 chars (was ${composeSmsUri!!.length})",
            composeSmsUri.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH
        )
        val parsedSms = PharosDeepLinkParser.parse(composeSmsUri) as? PharosDeepLink.ComposeSms
        assertNotNull("ComposeSms URI must round-trip via PharosDeepLinkParser", parsedSms)
        assertEquals("+79005550104", parsedSms!!.phone)
        assertTrue(parsedSms.body!!.startsWith("Привет! Созвонимся"))
        assertFalse(parsedSms.body!!.contains('\u202E'))

        val noteUri = ContactActionsHelper.buildSafeCreateNoteDeepLinkUri(
            title = "Встреча с Анной\u202E",
            body = "Обсудить планы проекта. ".repeat(40),
            tags = "работа,контакты",
            label = "Важно",
            contactRef = "contact_42"
        )
        assertNotNull(noteUri)
        assertTrue(
            "CreateNote URI must not exceed 512 chars (was ${noteUri!!.length})",
            noteUri.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH
        )
        val parsedNote = PharosDeepLinkParser.parse(noteUri) as? PharosDeepLink.CreateNote
        assertNotNull("CreateNote URI must round-trip via PharosDeepLinkParser", parsedNote)
        assertEquals("Встреча с Анной", parsedNote!!.title)
        assertEquals("contact_42", parsedNote.contactRef)
        assertEquals("Важно", parsedNote.label)
        assertEquals("работа,контакты", parsedNote.tags)
        assertTrue(parsedNote.body.orEmpty().contains("Обсудить"))

        val calUri = ContactActionsHelper.buildSafeCreateCalendarEventDeepLinkUri(
            title = "День рождения: Иван Соколов\u0000 " + "Подарок ".repeat(30),
            epochDay = 20_500L
        )
        assertNotNull(calUri)
        assertTrue(
            "CreateCalendarEvent URI must not exceed 512 chars (was ${calUri!!.length})",
            calUri.length <= ContactActionsHelper.MAX_INTEROP_URI_LENGTH
        )
        val parsedCal = PharosDeepLinkParser.parse(calUri) as? PharosDeepLink.CreateCalendarEvent
        assertNotNull("CreateCalendarEvent URI must round-trip via PharosDeepLinkParser", parsedCal)
        assertEquals(20_500L, parsedCal!!.epochDay)
        assertTrue(parsedCal.title!!.startsWith("День рождения: Иван Соколов"))

        // Filename sanitization strips bidi/control and avoids Windows reserved names.
        assertEquals("_CON", ContactActionsHelper.sanitizeFileName("\u202ECON\u0000", "fallback"))
        assertEquals("Анна_Петрова", ContactActionsHelper.sanitizeFileName("Анна/Петрова\u202E", "contact"))
    }

    @Test
    fun mainActivity_deepLinkParserEnforcesSchemeCapCyrillicAndSanitization() {
        assertEquals(512, MAX_INCOMING_CONTACTS_URI_LENGTH)
        assertEquals("Анна Петрова", sanitizeContactDeepLinkExtra(" \u202EАнна\r\n\tПетрова\u0000 "))
        assertEquals(12, sanitizeContactDeepLinkExtra("А".repeat(50), maxLength = 12)?.length)
        assertNull(sanitizeContactDeepLinkExtra("\u202E\u0000   "))

        // Valid contacts URIs including unified and app-specific schemes + Cyrillic UTF-8 params.
        val openUnified = parseSafeContactsDeepLink("pharos://contacts/open?id=42") as? PharosDeepLink.OpenContact
        assertEquals("42", openUnified?.contactLookupOrId)

        val openAppScheme = parseSafeContactsDeepLink("pharos-contacts://open?id=lookup_77") as? PharosDeepLink.OpenContact
        assertEquals("lookup_77", openAppScheme?.contactLookupOrId)

        val encodedCyrillicName = ContactActionsHelper.encodeUriComponentRfc3986("Иван Соколов")
        val encodedPhone = ContactActionsHelper.encodeUriComponentRfc3986("+7 900 555-01-05")
        val createLink = parseSafeContactsDeepLink(
            "pharos://contacts/new?phone=$encodedPhone&name=$encodedCyrillicName"
        ) as? PharosDeepLink.CreateContact
        assertNotNull(createLink)
        assertEquals("+7 900 555-01-05", createLink!!.phone)
        assertEquals("Иван Соколов", createLink.name)

        // Round-trip generated unified URI with Cyrillic name through parseSafeContactsDeepLink.
        val generatedCreateUri = PharosDeepLinkParser.toUnifiedUri(
            PharosDeepLink.CreateContact(phone = "+79005550106", name = "Мария Смирнова")
        )
        val parsedGenerated = parseSafeContactsDeepLink(generatedCreateUri) as? PharosDeepLink.CreateContact
        assertEquals("+79005550106", parsedGenerated?.phone)
        assertEquals("Мария Смирнова", parsedGenerated?.name)

        // Reject invalid schemes, cross-app links, fragments, oversized URIs, control/bidi, and traversal.
        assertNull(parseSafeContactsDeepLink(null))
        assertNull(parseSafeContactsDeepLink("   "))
        assertNull(parseSafeContactsDeepLink("https://example.test/contacts/open?id=1"))
        assertNull(parseSafeContactsDeepLink("tel:+79005550101"))
        assertNull(parseSafeContactsDeepLink("javascript:alert(1)"))
        assertNull(parseSafeContactsDeepLink("pharos://dialer/dial?phone=%2B79005550101"))
        assertNull(parseSafeContactsDeepLink("pharos://notes/new?title=hello"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=42#fragment"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=42\u202E"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=42\u0000"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=" + "a".repeat(MAX_INCOMING_CONTACTS_URI_LENGTH)))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=..%2Fsecret"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=a%2Fb"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/open?id=has%20space"))
        assertNull(parseSafeContactsDeepLink("pharos://contacts/new?phone=*100%23"))

        // If CreateContact has valid Cyrillic name and invalid phone, invalid phone is dropped while name survives.
        val partialCreate = sanitizeContactsDeepLink(
            PharosDeepLink.CreateContact(phone = "*100#", name = "\u202EОльга")
        ) as? PharosDeepLink.CreateContact
        assertNotNull(partialCreate)
        assertNull(partialCreate!!.phone)
        assertEquals("Ольга", partialCreate.name)

        // Widget contact ID parsing.
        assertEquals("99", parseWidgetContactId(99L)?.contactLookupOrId)
        assertNull(parseWidgetContactId(0L))
        assertNull(parseWidgetContactId(-5L))
    }

    @Test
    fun mainActivity_consumedIntentGuardPreventsDuplicateEditorsOnRedelivery() {
        val guard = IncomingContactsIntentGuard(dedupWindowMs = CONTACTS_INTENT_DEDUP_WINDOW_MS)
        val createLink = PharosDeepLink.CreateContact(phone = "+79005550101", name = "Иван")
        val otherLink = PharosDeepLink.OpenContact(contactLookupOrId = "77")

        val fp1 = buildContactsDeepLinkFingerprint(createLink)
        val fp2 = buildContactsDeepLinkFingerprint(otherLink)
        assertEquals(64, fp1.length)
        assertNotEquals(fp1, fp2)

        // Launch from history is rejected and marks launch consumed.
        val historyGuard = IncomingContactsIntentGuard()
        assertFalse(
            historyGuard.shouldAcceptLaunchIntent(
                hasSavedInstanceState = false,
                isLaunchedFromHistory = true,
                link = createLink,
                nowElapsedMs = 1_000L
            )
        )
        assertTrue(historyGuard.launchIntentConsumed)

        // Recreation with savedInstanceState rejects launch intent re-delivery.
        val recreatedGuard = IncomingContactsIntentGuard()
        assertFalse(
            recreatedGuard.shouldAcceptLaunchIntent(
                hasSavedInstanceState = true,
                isLaunchedFromHistory = false,
                link = createLink,
                nowElapsedMs = 1_000L
            )
        )
        assertTrue(recreatedGuard.launchIntentConsumed)

        // Fresh launch accepts once, then rejects second launch attempt.
        assertTrue(
            guard.shouldAcceptLaunchIntent(
                hasSavedInstanceState = false,
                isLaunchedFromHistory = false,
                link = createLink,
                nowElapsedMs = 10_000L
            )
        )
        assertTrue(guard.launchIntentConsumed)
        assertFalse(
            guard.shouldAcceptLaunchIntent(
                hasSavedInstanceState = false,
                isLaunchedFromHistory = false,
                link = createLink,
                nowElapsedMs = 10_100L
            )
        )

        // Duplicate onNewIntent within dedup window is suppressed.
        assertFalse(
            guard.shouldAcceptNewIntent(
                isLaunchedFromHistory = false,
                link = createLink,
                nowElapsedMs = 10_000L + CONTACTS_INTENT_DEDUP_WINDOW_MS - 1L
            )
        )
        // Duplicate matching currently pending link is suppressed even after dedup window.
        assertFalse(
            guard.shouldAcceptNewIntent(
                isLaunchedFromHistory = false,
                link = createLink,
                nowElapsedMs = 20_000L,
                pendingLink = createLink
            )
        )
        // Same link after dedup window with no pending duplicate is accepted.
        assertTrue(
            guard.shouldAcceptNewIntent(
                isLaunchedFromHistory = false,
                link = createLink,
                nowElapsedMs = 10_000L + CONTACTS_INTENT_DEDUP_WINDOW_MS
            )
        )
        // Distinct link is accepted immediately; history newIntent is always rejected.
        assertTrue(
            guard.shouldAcceptNewIntent(
                isLaunchedFromHistory = false,
                link = otherLink,
                nowElapsedMs = 10_000L + CONTACTS_INTENT_DEDUP_WINDOW_MS + 10L
            )
        )
        assertFalse(
            guard.shouldAcceptNewIntent(
                isLaunchedFromHistory = true,
                link = otherLink,
                nowElapsedMs = 50_000L
            )
        )

        // State restoration preserves consumed flag and dedup fingerprint across activity recreation.
        val restored = IncomingContactsIntentGuard()
        restored.restore(
            launchIntentConsumed = guard.launchIntentConsumed,
            lastFingerprint = guard.lastFingerprint,
            lastConsumedElapsedMs = guard.lastConsumedElapsedMs
        )
        assertTrue(restored.launchIntentConsumed)
        assertFalse(
            restored.shouldAcceptNewIntent(
                isLaunchedFromHistory = false,
                link = otherLink,
                nowElapsedMs = guard.lastConsumedElapsedMs + 100L
            )
        )
    }

    @Test
    fun interopAndMainActivity_staticHardeningGuards() {
        val actionsSource = resolveSourceFile("data/ContactActionsHelper.kt").readText(Charsets.UTF_8)
        val actionsSanitized = stripCommentsAndStrings(actionsSource)
        assertTrue(
            "ContactActionsHelper must catch ActivityNotFoundException cleanly",
            actionsSanitized.contains("ActivityNotFoundException")
        )
        assertTrue(
            "ContactActionsHelper must catch SecurityException cleanly",
            actionsSanitized.contains("SecurityException")
        )
        assertTrue(
            "ContactActionsHelper must route through PharosInteropRouter.open with safe fallback",
            actionsSanitized.contains("PharosInteropRouter.open") &&
                actionsSanitized.contains("startIntentSafely")
        )
        assertNoAndroidLogs("ContactActionsHelper", actionsSanitized)
        assertNoWorldReadableModes("ContactActionsHelper", actionsSanitized)

        val activitySource = resolveSourceFile("MainActivity.kt").readText(Charsets.UTF_8)
        val activitySanitized = stripCommentsAndStrings(activitySource)
        assertTrue(
            "MainActivity must check FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY",
            activitySanitized.contains("FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY")
        )
        assertTrue(
            "MainActivity must override onSaveInstanceState to persist consumed-intent guard state",
            activitySanitized.contains("override fun onSaveInstanceState(") &&
                activitySanitized.contains("STATE_LAUNCH_INTENT_CONSUMED")
        )
        assertTrue(
            "MainActivity must clear handled intents to prevent re-delivery",
            activitySanitized.contains("clearHandledIntent(") &&
                activitySanitized.contains("setIntent(Intent(Intent.ACTION_MAIN))")
        )
        assertNoAndroidLogs("MainActivity", activitySanitized)
    }

    // --- 2. Contact Editor Polish (ContactEditorScreen) ---

    @Test
    fun contactEditor_doubleSaveGuardBlocksRapidTapsAndInFlightReentry() {
        var nowMs = 1_000L
        val guard = ContactEditorSaveGuard(
            debounceMs = EDITOR_SAVE_DEBOUNCE_MS,
            clockMs = { nowMs }
        )

        assertFalse(guard.isSubmitting)
        assertTrue("First save tap must acquire guard", guard.tryAcquire())
        assertTrue(guard.isSubmitting)
        assertFalse("Second tap while in flight must be rejected", guard.tryAcquire())

        guard.release()
        assertFalse(guard.isSubmitting)

        nowMs += EDITOR_SAVE_DEBOUNCE_MS - 1L
        assertFalse("Rapid tap inside debounce window must be rejected", guard.tryAcquire())

        nowMs += 1L
        assertTrue("Tap once debounce window elapses must succeed", guard.tryAcquire())
        assertTrue(guard.isSubmitting)

        guard.reset()
        assertFalse(guard.isSubmitting)
        assertTrue("Tap immediately after reset must succeed", guard.tryAcquire())
    }

    @Test
    fun contactEditor_pureValidationExitPhonePreviewAndDirtyStateHelpers() {
        assertEquals(48, EDITOR_MIN_TOUCH_TARGET_DP)
        assertEquals(800L, EDITOR_SAVE_DEBOUNCE_MS)

        // Validation: blank contact rejected, any identity field accepted.
        assertEquals(
            EditorValidationResult.MISSING_IDENTITY,
            validateEditorContactInput("   ", listOf("", "  "), listOf(""))
        )
        assertEquals(
            EditorValidationResult.VALID,
            validateEditorContactInput("Анна", emptyList(), emptyList())
        )
        assertEquals(
            EditorValidationResult.VALID,
            validateEditorContactInput("", listOf("+79005550101"), emptyList())
        )
        assertEquals(
            EditorValidationResult.VALID,
            validateEditorContactInput("", emptyList(), listOf("user@example.test"))
        )

        // Exit action resolution.
        assertEquals(EditorExitAction.IGNORE_IN_FLIGHT, resolveEditorExitAction(isDirty = true, isSubmitting = true))
        assertEquals(EditorExitAction.IGNORE_IN_FLIGHT, resolveEditorExitAction(isDirty = false, isSubmitting = true))
        assertEquals(EditorExitAction.CONFIRM_DISCARD, resolveEditorExitAction(isDirty = true, isSubmitting = false))
        assertEquals(EditorExitAction.CLOSE_IMMEDIATELY, resolveEditorExitAction(isDirty = false, isSubmitting = false))

        // Live phone formatting preview uses PhoneNormalizer.format without mutating raw input.
        val expectedFormatted = PhoneNormalizer.format("89005550101", "RU").trim()
        assertEquals(expectedFormatted, formatEditorPhonePreview("89005550101"))
        assertNull("Already formatted input should not duplicate preview", formatEditorPhonePreview(expectedFormatted))
        assertNull(formatEditorPhonePreview(""))
        assertNull(formatEditorPhonePreview("112"))
        assertNull(formatEditorPhonePreview("*100#"))

        assertEquals("Формат: $expectedFormatted", formatEditorPhoneHintLabel(expectedFormatted, isRussian = true))
        assertEquals("Formatted: $expectedFormatted", formatEditorPhoneHintLabel(expectedFormatted, isRussian = false))
        assertEquals("", formatEditorPhoneHintLabel("   ", isRussian = true))

        // Unsaved changes detection.
        assertFalse(
            hasUnsavedEditorChanges(
                initialContact = null,
                displayName = "",
                organization = "",
                jobTitle = "",
                birthday = null,
                note = "",
                favorite = false,
                phones = emptyList(),
                emails = emptyList(),
                addresses = emptyList(),
                websites = emptyList(),
                groups = emptyList(),
                draftGroup = "",
                hasPendingPhoto = false,
                photoRemoved = true // no initial photo exists
            )
        )
        assertTrue(
            hasUnsavedEditorChanges(
                initialContact = null,
                displayName = "",
                organization = "",
                jobTitle = "",
                birthday = null,
                note = "",
                favorite = false,
                phones = emptyList(),
                emails = emptyList(),
                addresses = emptyList(),
                websites = emptyList(),
                groups = emptyList(),
                draftGroup = "Семья"
            )
        )
        val existing = sampleContact(id = 10L, name = "Анна Петрова", phone = "+79005550101")
            .copy(photoUri = "content://contacts/photo/10", groups = setOf("Work", "Family"))
        assertFalse(
            hasUnsavedEditorChanges(
                initialContact = existing,
                displayName = existing.displayName,
                organization = existing.organization,
                jobTitle = existing.title,
                birthday = existing.birthday,
                note = existing.note,
                favorite = existing.favorite,
                phones = existing.effectivePhones(),
                emails = existing.effectiveEmails(),
                addresses = existing.addresses,
                websites = existing.websites,
                groups = listOf("family", "WORK")
            )
        )
        assertTrue(
            hasUnsavedEditorChanges(
                initialContact = existing,
                displayName = existing.displayName,
                organization = existing.organization,
                jobTitle = existing.title,
                birthday = existing.birthday,
                note = existing.note,
                favorite = existing.favorite,
                phones = existing.effectivePhones(),
                emails = existing.effectiveEmails(),
                addresses = existing.addresses,
                websites = existing.websites,
                groups = existing.groups.toList(),
                photoRemoved = true
            )
        )
    }

    @Test
    fun contactEditorScreen_staticGuardsTouchTargetsPhoneFormatAndDiscardDialog() {
        val source = resolveSourceFile("ui/ContactEditorScreen.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)

        assertTrue(
            "ContactEditorScreen must enforce >= 48.dp touch targets via PharosSpacing.minTouchTarget",
            EDITOR_MIN_TOUCH_TARGET_DP >= 48 &&
                sanitized.contains("PharosSpacing.minTouchTarget") &&
                sanitized.contains("defaultMinSize(")
        )
        assertTrue(
            "ContactEditorScreen must format phone previews using PhoneNormalizer.format",
            sanitized.contains("PhoneNormalizer.format(") &&
                sanitized.contains("formatEditorPhonePreview(")
        )
        assertTrue(
            "ContactEditorScreen must confirm discard via AlertDialog and BackHandler",
            sanitized.contains("AlertDialog(") &&
                sanitized.contains("BackHandler(") &&
                sanitized.contains("R.string.editor_discard_title") &&
                sanitized.contains("R.string.editor_discard_confirm") &&
                sanitized.contains("R.string.editor_keep_editing")
        )
        assertTrue(
            "ContactEditorScreen must wire ContactEditorSaveGuard in attemptSave",
            sanitized.contains("ContactEditorSaveGuard()") &&
                sanitized.contains("saveGuard.tryAcquire()")
        )
        assertTrue(
            "ContactEditorScreen must show inline validation feedback for blank contacts",
            sanitized.contains("EditorValidationBanner(") &&
                sanitized.contains("R.string.editor_validation_empty")
        )
        assertTrue(
            "ContactEditorScreen must use RU-safe maxLines = 2 wrapping",
            Regex("""\bmaxLines\s*=\s*2\b""").findAll(sanitized).count() >= 10
        )
        assertFalse(
            "ContactEditorScreen must not contain vCard jargon",
            source.contains("vcard", ignoreCase = true)
        )
        assertNoAndroidLogs("ContactEditorScreen", sanitized)
        assertNoForbiddenJargon("ContactEditorScreen.kt", source)
        assertNoEmojiCodePoints("ContactEditorScreen.kt", source)
    }

    // --- 3. Hygiene & Trash/Undo Polish ---

    @Test
    fun hygieneScreen_pureHelpersAndStaticGuards() {
        assertEquals(48, HYGIENE_MIN_TOUCH_TARGET_DP)
        assertEquals("hygiene_phone_42", hygieneIssueItemKey("phone", 42L, 0))
        assertEquals("hygiene_phone_idx_3", hygieneIssueItemKey("phone", 0L, 3))
        assertEquals("hygiene_issue_idx_1", hygieneIssueItemKey("   ", -1L, 1))

        val formattedTarget = PhoneNormalizer.format("+79005550101")
        val transition = formatHygienePhoneTransition("89005550101", "+79005550101")
        assertTrue(transition.startsWith("89005550101"))
        assertTrue(transition.contains("\u2192"))
        assertTrue(transition.endsWith(formattedTarget))
        assertEquals(formattedTarget, formatHygienePhoneTransition("", "+79005550101"))
        assertEquals("89005550101", formatHygienePhoneTransition("89005550101", ""))

        val contactWithPrimary = ContactRecord(
            id = 5L,
            displayName = "",
            phones = listOf("89005550101", "+79005550109"),
            phoneEntries = listOf(
                PhoneEntry("89005550101", ContactFieldType.HOME, isPrimary = false),
                PhoneEntry("+79005550109", ContactFieldType.MOBILE, isPrimary = true)
            )
        )
        assertEquals(PhoneNormalizer.format("+79005550109"), formatHygienePrimaryPhone(contactWithPrimary))
        assertNull(formatHygienePrimaryPhone(ContactRecord(id = 6L, displayName = "Empty")))

        assertTrue(formatHygieneTrashSummary(0, 0, isRussian = true).contains("30"))
        assertTrue(formatHygieneTrashSummary(0, 0, isRussian = false).contains("30"))
        assertEquals("В корзине: 2 · В истории: 5", formatHygieneTrashSummary(2, 5, isRussian = true))
        assertEquals("In trash: 2 · Undo history: 5", formatHygieneTrashSummary(2, 5, isRussian = false))
        assertTrue(formatHygieneTrashSummary(-3, -1, isRussian = false).contains("30"))

        assertTrue(isAddressBookClean(0, 0))
        assertTrue(isAddressBookClean(-1, 0))
        assertFalse(isAddressBookClean(1, 0))
        assertFalse(isAddressBookClean(0, 2))

        assertEquals(
            7,
            setOf(
                CONTENT_TYPE_HYGIENE_EMPTY,
                CONTENT_TYPE_HYGIENE_OVERVIEW,
                CONTENT_TYPE_HYGIENE_SECTION_HEADER,
                CONTENT_TYPE_HYGIENE_PHONE_ROW,
                CONTENT_TYPE_HYGIENE_NAME_ROW,
                CONTENT_TYPE_HYGIENE_INCOMPLETE_ROW,
                CONTENT_TYPE_HYGIENE_TOGGLE
            ).size
        )

        val source = resolveSourceFile("ui/HygieneScreen.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)
        assertAllLazyCallsHaveKeysAndContentTypes("HygieneScreen", sanitized)
        assertTrue("HygieneScreen must use PhoneNormalizer.format", sanitized.contains("PhoneNormalizer.format("))
        assertTrue("HygieneScreen must render PharosEmptyState when clean", sanitized.contains("PharosEmptyState("))
        assertTrue(
            "HygieneScreen must enforce >= 48.dp touch targets",
            HYGIENE_MIN_TOUCH_TARGET_DP >= 48 && sanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "HygieneScreen must use maxLines = 2 on labels/buttons",
            Regex("""\bmaxLines\s*=\s*2\b""").findAll(sanitized).count() >= 8
        )
        assertNoAndroidLogs("HygieneScreen", sanitized)
        assertNoForbiddenJargon("HygieneScreen.kt", source)
        assertNoEmojiCodePoints("HygieneScreen.kt", source)
    }

    @Test
    fun trashAndUndoScreen_pureHelpersAndStaticGuards() {
        assertEquals(48, TRASH_MIN_TOUCH_TARGET_DP)
        assertEquals(30, TRASH_RETENTION_DAYS)

        val dayMs = 86_400_000L
        val base = 1_700_000_000_000L
        assertEquals(30, trashDaysRemaining(base, base))
        assertEquals(30, trashDaysRemaining(base + dayMs, base))
        assertEquals(25, trashDaysRemaining(base, base + 5L * dayMs))
        assertEquals(1, trashDaysRemaining(base, base + 29L * dayMs))
        assertEquals(0, trashDaysRemaining(base, base + 30L * dayMs))
        assertEquals(0, trashDaysRemaining(base, base + 45L * dayMs))
        assertEquals(0, trashDaysRemaining(base, base, retentionDays = 0))

        // RU and EN retention labels + pluralization.
        assertEquals("Удалится скоро", formatTrashRetentionLabel(0, isRussian = true))
        assertEquals("Ещё 1 день", formatTrashRetentionLabel(1, isRussian = true))
        assertEquals("Ещё 2 дня", formatTrashRetentionLabel(2, isRussian = true))
        assertEquals("Ещё 5 дней", formatTrashRetentionLabel(5, isRussian = true))
        assertEquals("Ещё 11 дней", formatTrashRetentionLabel(11, isRussian = true))
        assertEquals("Ещё 21 день", formatTrashRetentionLabel(21, isRussian = true))
        assertEquals("Ещё 22 дня", formatTrashRetentionLabel(22, isRussian = true))
        assertEquals("Ещё 25 дней", formatTrashRetentionLabel(25, isRussian = true))
        assertEquals("Expiring soon", formatTrashRetentionLabel(0, isRussian = false))
        assertEquals("1 day left", formatTrashRetentionLabel(1, isRussian = false))
        assertEquals("14 days left", formatTrashRetentionLabel(14, isRussian = false))

        // Keys.
        assertEquals("trash_7", trashListItemKey(7L, 0))
        assertEquals("trash_idx_4", trashListItemKey(0L, 4))
        assertEquals("undo_19", undoHistoryItemKey(19L, 2))
        assertEquals("undo_idx_2", undoHistoryItemKey(-1L, 2))

        // Snapshot decoding & formatted phone previews via ContactSnapshotCodec + PhoneNormalizer.format.
        val first = sampleContact(id = 1L, name = "Анна Петрова", phone = "+79005550111")
        val second = sampleContact(id = 2L, name = "Иван Соколов", phone = "+79005550122")
        val singleJson = ContactSnapshotCodec.encode(first)
        val listJson = ContactSnapshotCodec.encodeList(listOf(first, second))
        val expectedPhone = PhoneNormalizer.format("+79005550111")

        assertEquals(expectedPhone, extractTrashPhonePreview(singleJson))
        assertNull(extractTrashPhonePreview(""))
        assertNull(extractTrashPhonePreview("{not valid json"))

        val singlePreview = extractUndoSnapshotPreview(singleJson)
        assertNotNull(singlePreview)
        assertEquals(1, singlePreview!!.contactCount)
        assertEquals("Анна Петрова", singlePreview.primaryName)
        assertEquals(expectedPhone, singlePreview.primaryPhone)
        assertEquals(
            "Анна Петрова · $expectedPhone",
            formatUndoSnapshotPreviewLine(singlePreview, "Unnamed", isRussian = false)
        )

        val listPreview = extractUndoSnapshotPreview(listJson)
        assertNotNull(listPreview)
        assertEquals(2, listPreview!!.contactCount)
        assertEquals("Анна Петрова и ещё 1", formatUndoSnapshotPreviewLine(listPreview, "Без имени", isRussian = true))
        assertEquals("Анна Петрова +1 more", formatUndoSnapshotPreviewLine(listPreview, "Unnamed", isRussian = false))
        assertEquals(
            "Unnamed",
            formatUndoSnapshotPreviewLine(UndoSnapshotPreview(1, null, null), "Unnamed", isRussian = false)
        )
        assertEquals(
            "",
            formatUndoSnapshotPreviewLine(UndoSnapshotPreview(0, "Ignored", null), "Unnamed", isRussian = false)
        )
        assertNull(extractUndoSnapshotPreview("invalid"))

        assertEquals(
            6,
            setOf(
                CONTENT_TYPE_TRASH_BANNER,
                CONTENT_TYPE_TRASH_SECTION_HEADER,
                CONTENT_TYPE_TRASH_EMPTY,
                CONTENT_TYPE_TRASH_ITEM,
                CONTENT_TYPE_UNDO_SECTION_HEADER,
                CONTENT_TYPE_UNDO_ITEM
            ).size
        )

        val source = resolveSourceFile("ui/TrashAndUndoScreen.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)
        assertAllLazyCallsHaveKeysAndContentTypes("TrashAndUndoScreen", sanitized)
        assertTrue(
            "TrashAndUndoScreen must format phone previews with PhoneNormalizer.format",
            sanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "TrashAndUndoScreen must show confirmation AlertDialogs before permanent delete and empty trash",
            Regex("""\bAlertDialog\s*\(""").findAll(sanitized).count() >= 2 &&
                sanitized.contains("R.string.trash_empty_confirm_title") &&
                sanitized.contains("onEmptyTrash()") &&
                sanitized.contains("pendingPurgeTrashId") &&
                sanitized.contains("onPurgeTrashItem(")
        )
        assertTrue(
            "TrashAndUndoScreen must enforce >= 48.dp touch targets",
            TRASH_MIN_TOUCH_TARGET_DP >= 48 && sanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "TrashAndUndoScreen must include 30-day retention reassurance banner",
            sanitized.contains("TrashRetentionReassuranceBanner(") &&
                sanitized.contains("TRASH_RETENTION_DAYS")
        )
        assertNoAndroidLogs("TrashAndUndoScreen", sanitized)
        assertNoForbiddenJargon("TrashAndUndoScreen.kt", source)
        assertNoEmojiCodePoints("TrashAndUndoScreen.kt", source)
    }

    // --- 4. QR Contact Sheet & Home Widgets Polish ---

    @Test
    fun qrContactSheet_pureHelpersAndStaticGuards() {
        assertEquals(48, QR_MIN_TOUCH_TARGET_DP)
        assertEquals(4, QR_DEFAULT_QUIET_ZONE_MODULES)
        assertEquals(QrCodeEncoder.MAX_BYTE_CAPACITY, QR_MAX_PAYLOAD_BYTES)
        assertEquals(4096, QR_MAX_BITMAP_DIMENSION_PX)

        assertEquals(QrPayloadResult.Empty, evaluateQrPayload("   "))

        val validPayload = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Анна Петрова\r\nTEL;TYPE=CELL:+79005550101\r\nEND:VCARD\r\n"
        val ready = evaluateQrPayload(validPayload) as? QrPayloadResult.Ready
        assertNotNull("Compact Cyrillic contact payload must encode cleanly", ready)
        assertEquals(validPayload.toByteArray(Charsets.UTF_8).size, ready!!.utf8ByteCount)
        assertTrue(ready.matrix.size >= 21)

        val oversizedPayload = "BEGIN:VCARD\r\nFN:" + "Я".repeat(QR_MAX_PAYLOAD_BYTES) + "\r\nEND:VCARD"
        val tooLarge = evaluateQrPayload(oversizedPayload) as? QrPayloadResult.TooLarge
        assertNotNull("Oversized payload must return TooLarge instead of throwing", tooLarge)
        assertTrue(tooLarge!!.utf8ByteCount > QR_MAX_PAYLOAD_BYTES)
        assertEquals(QR_MAX_PAYLOAD_BYTES, tooLarge.maxBytes)

        assertEquals((21 + 4 * 2) * 12, computeQrBitmapDimensionPx(matrixSize = 21, moduleSizePx = 12, quietZoneModules = 4))
        assertThrowsIllegalArgument { computeQrBitmapDimensionPx(matrixSize = 0) }
        assertThrowsIllegalArgument { computeQrBitmapDimensionPx(matrixSize = 21, moduleSizePx = 0) }
        assertThrowsIllegalArgument { computeQrBitmapDimensionPx(matrixSize = 21, quietZoneModules = -1) }
        assertThrowsIllegalArgument { computeQrBitmapDimensionPx(matrixSize = 500, moduleSizePx = 12) }

        val expectedPhone = PhoneNormalizer.format("+79005550101")
        assertEquals(expectedPhone, extractQrPhoneSubtitle(payload = "", explicitPhone = "\u202E+79005550101\u0000"))
        assertEquals(expectedPhone, extractQrPhoneSubtitle(payload = validPayload))
        val foldedPayload = "BEGIN:VCARD\r\nitem1.TEL;VALUE=URI:tel:+7900\r\n 5550101\r\nEND:VCARD"
        assertEquals(expectedPhone, extractQrPhoneSubtitle(payload = foldedPayload))
        assertNull(extractQrPhoneSubtitle(payload = "BEGIN:VCARD\r\nFN:No Phone\r\nEND:VCARD"))
        assertEquals("Анна Петрова", sanitizeQrDisplayText(" \u202EАнна\r\n\tПетрова\u200B\u0000 "))

        val source = resolveSourceFile("ui/QrContactSheet.kt").readText(Charsets.UTF_8)
        val sanitized = stripCommentsAndStrings(source)
        assertTrue(
            "QrContactSheet must render pure black modules on pure white surface with quiet zone",
            sanitized.contains("Color.White") &&
                sanitized.contains("Color.Black") &&
                sanitized.contains("QR_DEFAULT_QUIET_ZONE_MODULES")
        )
        assertTrue(
            "QrContactSheet must format phone subtitle using PhoneNormalizer.format",
            sanitized.contains("PhoneNormalizer.format(")
        )
        assertTrue(
            "QrContactSheet must handle oversized payload via R.string.qr_payload_too_large",
            sanitized.contains("R.string.qr_payload_too_large") &&
                sanitized.contains("evaluateQrPayload(")
        )
        assertTrue(
            "QrContactSheet must enforce >= 48.dp touch targets and maxLines = 2",
            QR_MIN_TOUCH_TARGET_DP >= 48 &&
                sanitized.contains("PharosSpacing.minTouchTarget") &&
                Regex("""\bmaxLines\s*=\s*2\b""").findAll(sanitized).count() >= 5
        )
        val commentsAndStrings = extractCommentsAndStringLiterals(source)
        assertFalse(
            "QrContactSheet comments and UI string literals must not contain vCard jargon",
            commentsAndStrings.contains("vcard", ignoreCase = true)
        )
        assertNoAndroidLogs("QrContactSheet", sanitized)
        assertNoForbiddenJargon("QrContactSheet.kt", source)
        assertNoEmojiCodePoints("QrContactSheet.kt", source)

        // Verify EN & RU strings.xml contain zero 'vCard' jargon in user-visible UI text.
        val enStrings = parseXmlStrings(resolveResFile("values/strings.xml").readText(Charsets.UTF_8))
        val ruStrings = parseXmlStrings(resolveResFile("values-ru/strings.xml").readText(Charsets.UTF_8))
        for ((key, value) in enStrings) {
            assertFalse("EN string '$key' must not contain vCard jargon: $value", value.contains("vcard", ignoreCase = true))
        }
        for ((key, value) in ruStrings) {
            assertFalse("RU string '$key' must not contain vCard jargon: $value", value.contains("vcard", ignoreCase = true))
        }
    }

    @Test
    fun homeWidgets_pureHelpersAndSecurityStaticGuards() {
        assertEquals(80, WIDGET_MAX_LABEL_LENGTH)
        assertEquals(100, WIDGET_REQUEST_CODE_STRIDE)
        assertEquals(32, WIDGET_MAX_PHONE_LENGTH)

        assertEquals("pharos://contacts/open?id=42", buildWidgetOpenContactUri(42L))
        assertNull(buildWidgetOpenContactUri(null))
        assertNull(buildWidgetOpenContactUri(0L))
        assertNull(buildWidgetOpenContactUri(-10L))

        val rc0 = widgetRequestCode(appWidgetId = 15, slot = 0)
        val rc1 = widgetRequestCode(appWidgetId = 15, slot = 1)
        val rcOther = widgetRequestCode(appWidgetId = 16, slot = 0)
        assertNotEquals(rc0, rc1)
        assertNotEquals(rc0, rcOther)
        assertTrue(widgetRequestCode(appWidgetId = -1, slot = 999) >= 0)

        assertEquals("АИ", extractWidgetDisplayInitials("Анна Иванова", maxChars = 2))
        assertEquals("А", extractInitial("Анна Иванова"))
        assertEquals("A", extractWidgetDisplayInitials("Alex", maxChars = 2))
        assertEquals("?", extractWidgetDisplayInitials(" \u202E---\u0000 ", maxChars = 2))
        assertEquals("?", extractInitial("\u200B\r\n"))

        val longClean = sanitizeSingleLine("  \u202EИван\r\n" + "А".repeat(120))
        assertEquals(WIDGET_MAX_LABEL_LENGTH, longClean.length)
        assertFalse(longClean.contains('\u202E'))
        assertFalse(longClean.contains('\n'))

        // Surrogate pair boundary must not leave a dangling high surrogate.
        val surrogateBoundary = "A".repeat(WIDGET_MAX_LABEL_LENGTH - 1) + "\uD834\uDD1E"
        val truncatedSurrogate = sanitizeSingleLine(surrogateBoundary)
        assertEquals(WIDGET_MAX_LABEL_LENGTH - 1, truncatedSurrogate.length)
        assertFalse(Character.isHighSurrogate(truncatedSurrogate.last()))

        val expectedPhone = PhoneNormalizer.format("+79005550101")
        assertEquals(expectedPhone, formatWidgetPhoneDisplay("\u202E+79005550101\u0000"))
        assertEquals("", formatWidgetPhoneDisplay("  \u202E\u0000 "))

        assertEquals("tel:+79005550101", buildWidgetDialUri("+7 (900) 555-01-01"))
        assertEquals("tel:+79005550101", buildWidgetDialUri("+7 900 555-01-01 доб. 12"))
        assertNull(buildWidgetDialUri("*100#"))
        assertNull(buildWidgetDialUri("+79005550101;123"))
        assertNull(buildWidgetDialUri("+79005550101,123"))
        assertNull(buildWidgetDialUri("not-a-phone"))
        assertNull(buildWidgetDialUri("1".repeat(WIDGET_MAX_PHONE_LENGTH + 1)))

        val widgetFiles = listOf(
            "FavoritesWidgetProvider" to "widget/FavoritesWidgetProvider.kt",
            "QuickContactWidgetProvider" to "widget/QuickContactWidgetProvider.kt"
        )
        for ((name, relPath) in widgetFiles) {
            val source = resolveSourceFile(relPath).readText(Charsets.UTF_8)
            val sanitized = stripCommentsAndStrings(source)

            val forbiddenMutableFlag = "FLAG_" + "MUTABLE"
            assertFalse(
                "$name must have zero mutable PendingIntent flag references",
                source.contains(forbiddenMutableFlag)
            )
            assertTrue(
                "$name must enforce PendingIntent.FLAG_IMMUTABLE",
                sanitized.contains("PendingIntent.FLAG_IMMUTABLE")
            )
            val pendingIntentCalls = findCallArgumentBlocks(sanitized, "getActivity") +
                findCallArgumentBlocks(sanitized, "getBroadcast") +
                findCallArgumentBlocks(sanitized, "getService")
            assertTrue("$name must construct PendingIntents", pendingIntentCalls.isNotEmpty())
            for (call in pendingIntentCalls) {
                assertTrue(
                    "$name PendingIntent at line ${call.lineNumber} must include PendingIntent.FLAG_IMMUTABLE",
                    call.args.contains("FLAG_IMMUTABLE")
                )
            }
            assertTrue(
                "$name must handle SecurityException explicitly",
                sanitized.contains("SecurityException")
            )
            assertTrue(
                "$name must check READ_CONTACTS permission before querying",
                sanitized.contains("hasReadContactsPermission(")
            )
            assertTrue(
                "$name must use goAsync() and finish pendingResult safely",
                sanitized.contains("goAsync()") && sanitized.contains("pendingResult?.finish()")
            )
            assertNoAndroidLogs(name, sanitized)
            assertNoWorldReadableModes(name, sanitized)
            assertNoForbiddenJargon("$name.kt", source)
            assertNoEmojiCodePoints("$name.kt", source)
        }
    }

    // --- Helpers ---

    private fun sampleContact(id: Long, name: String, phone: String): ContactRecord = ContactRecord(
        id = id,
        displayName = name,
        phones = listOf(phone),
        phoneEntries = listOf(PhoneEntry(phone, ContactFieldType.MOBILE, isPrimary = true))
    )

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("Expected IllegalArgumentException", threw)
    }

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
        val matcher = Regex("""\b$functionName\s*\(""")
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
