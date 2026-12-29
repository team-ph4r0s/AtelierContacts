package team.pharos.messages

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import team.pharos.common.PhoneNormalizer
import team.pharos.messages.core.SpamFilterEngine
import team.pharos.messages.core.SpamRule
import team.pharos.messages.core.SpamRuleAction
import team.pharos.messages.core.SpamRuleType
import team.pharos.messages.data.RawThreadRecord
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.receiver.SmsNotificationHelper
import team.pharos.messages.sandbox.GuestWarningKind
import team.pharos.messages.sandbox.classifyGuestWarning

class MessagesA2RegressionTest {

    @Test
    fun decodeMmsSnippet_decodesUtf8Latin1MangledCyrillicWithoutMojibake() {
        val original = "Привет"
        val mangled = String(original.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertFalse("Precondition: mangled text should not already equal Cyrillic", mangled == original)

        val decoded = SmsRepository.decodeMmsSnippet(mangled, SmsRepository.MMS_CHARSET_UTF_8)
        assertEquals(original, decoded)

        val longerOriginal = "Привет, встреча в 18:30 у метро!"
        val longerMangled = String(longerOriginal.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(
            longerOriginal,
            SmsRepository.decodeMmsSnippet(longerMangled, SmsRepository.MMS_CHARSET_UTF_8)
        )
    }

    @Test
    fun decodeMmsSnippet_preservesAlreadyDecodedCyrillicPlainAsciiAndNonUtf8Charsets() {
        assertEquals(
            "Привет",
            SmsRepository.decodeMmsSnippet("Привет", SmsRepository.MMS_CHARSET_UTF_8)
        )
        assertEquals(
            "Hello world 123!",
            SmsRepository.decodeMmsSnippet("Hello world 123!", SmsRepository.MMS_CHARSET_UTF_8)
        )
        assertEquals(
            "",
            SmsRepository.decodeMmsSnippet("", SmsRepository.MMS_CHARSET_UTF_8)
        )

        val mangled = String("Привет".toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(
            "Non-UTF-8 charset (0) must leave snippet untouched",
            mangled,
            SmsRepository.decodeMmsSnippet(mangled, 0)
        )
        assertEquals(
            "ISO-8859-1 charset (4) must leave snippet untouched",
            mangled,
            SmsRepository.decodeMmsSnippet(mangled, 4)
        )

        val genuineLatin1 = "Caf\u00E9 cr\u00E8me"
        assertEquals(
            "Genuine Latin-1 bytes that are invalid UTF-8 must not be corrupted",
            genuineLatin1,
            SmsRepository.decodeMmsSnippet(genuineLatin1, SmsRepository.MMS_CHARSET_UTF_8)
        )
    }

    @Test
    fun smsRepositorySource_queriesSnippetCharsetAndDecodesMmsSnippets() {
        val source = resolveMessagesFile(
            "src/main/java/team/pharos/messages/data/SmsRepository.kt",
            "app-messages/src/main/java/team/pharos/messages/data/SmsRepository.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "SmsRepository must declare snippet_cs column constant",
            source.contains("\"snippet_cs\"")
        )
        assertTrue(
            "SIMPLE_CONVERSATION_PROJECTION must include COLUMN_SNIPPET_CHARSET",
            Regex("""SIMPLE_CONVERSATION_PROJECTION\s*=\s*arrayOf\([^)]*COLUMN_SNIPPET_CHARSET""", RegexOption.DOT_MATCHES_ALL)
                .containsMatchIn(source)
        )
        assertTrue(
            "SmsRepository must invoke decodeMmsSnippet when reading conversation rows",
            source.contains("decodeMmsSnippet(")
        )
        assertTrue(
            "SmsRepository must filter ghost empty threads via isGhostEmptyThread",
            source.contains("isGhostEmptyThread(")
        )
    }

    @Test
    fun ghostEmptyThreadFiltering_dropsZeroMessageBlankSnippetThreadsOnly() {
        assertTrue(SmsRepository.isGhostEmptyThread(0, ""))
        assertTrue(SmsRepository.isGhostEmptyThread(0, "   \t\n "))
        assertTrue(SmsRepository.isGhostEmptyThread(-1, ""))
        assertFalse(SmsRepository.isGhostEmptyThread(1, ""))
        assertFalse(SmsRepository.isGhostEmptyThread(0, "Привет"))

        val validSms = sampleThread(threadId = 1L, messageCount = 3, snippet = "Привет")
        val ghostBlank = sampleThread(threadId = 2L, messageCount = 0, snippet = "")
        val ghostWhitespace = sampleThread(threadId = 3L, messageCount = 0, snippet = "  \n\t ")
        val attachmentOnlyMms = sampleThread(threadId = 4L, messageCount = 1, snippet = "")
        val snippetOnlyDraft = sampleThread(threadId = 5L, messageCount = 0, snippet = "Фото")

        val filtered = SmsRepository.filterGhostThreads(
            listOf(validSms, ghostBlank, ghostWhitespace, attachmentOnlyMms, snippetOnlyDraft)
        )
        assertEquals(listOf(1L, 4L, 5L), filtered.map { it.threadId })
    }

    @Test
    fun quarantineMatchLabels_areHumanizedWithZeroRawEnumPrefixes() {
        assertEquals("Номер", SpamFilterEngine.formatRuleTypeLabel(SpamRuleType.EXACT, isRussian = true))
        assertEquals("Начало номера", SpamFilterEngine.formatRuleTypeLabel(SpamRuleType.PREFIX, isRussian = true))
        assertEquals("Слово", SpamFilterEngine.formatRuleTypeLabel(SpamRuleType.KEYWORD, isRussian = true))

        assertEquals("Number", SpamFilterEngine.formatRuleTypeLabel(SpamRuleType.EXACT, isRussian = false))
        assertEquals("Number prefix", SpamFilterEngine.formatRuleTypeLabel(SpamRuleType.PREFIX, isRussian = false))
        assertEquals("Word", SpamFilterEngine.formatRuleTypeLabel(SpamRuleType.KEYWORD, isRussian = false))

        val formattedPhone = PhoneNormalizer.format("+79991234567").trim()
        assertEquals(
            "Номер: $formattedPhone",
            SpamFilterEngine.formatMatchReason(SpamRuleType.EXACT, "+79991234567", isRussian = true)
        )
        assertEquals(
            "Number: $formattedPhone",
            SpamFilterEngine.formatMatchReason(SpamRuleType.EXACT, "+79991234567", isRussian = false)
        )
        assertEquals(
            "Начало номера: +7999",
            SpamFilterEngine.formatMatchReason(SpamRuleType.PREFIX, "+7999", isRussian = true)
        )
        assertEquals(
            "Word: promo",
            SpamFilterEngine.formatMatchReason(SpamRuleType.KEYWORD, "promo", isRussian = false)
        )

        val legacySamples = listOf(
            "EXACT:+79991234567" to Pair("Номер: $formattedPhone", "Number: $formattedPhone"),
            "PREFIX:8800" to Pair("Начало номера: 8800", "Number prefix: 8800"),
            "KEYWORD:кредит" to Pair("Слово: кредит", "Word: кредит"),
            "EXACT" to Pair("Номер", "Number"),
            "PREFIX" to Pair("Начало номера", "Number prefix"),
            "KEYWORD" to Pair("Слово", "Word"),
        )
        for ((raw, expected) in legacySamples) {
            val ru = SpamFilterEngine.humanizeMatchReason(raw, isRussian = true)
            val en = SpamFilterEngine.humanizeMatchReason(raw, isRussian = false)
            assertEquals(expected.first, ru)
            assertEquals(expected.second, en)
            assertNoRawRulePrefix(ru)
            assertNoRawRulePrefix(en)
        }

        assertEquals(
            "Навязчивая реклама",
            SpamFilterEngine.humanizeMatchReason("Навязчивая реклама", isRussian = true)
        )

        val rules = listOf(
            SpamRule(id = 1L, type = SpamRuleType.EXACT, pattern = "+79991234567", action = SpamRuleAction.BLOCK),
            SpamRule(id = 2L, type = SpamRuleType.PREFIX, pattern = "+7800", action = SpamRuleAction.BLOCK),
            SpamRule(id = 3L, type = SpamRuleType.KEYWORD, pattern = "кредит", action = SpamRuleAction.BLOCK),
        )
        val exactVerdict = SpamFilterEngine.evaluate("+79991234567", "Привет", rules)
        assertTrue(exactVerdict is team.pharos.messages.core.SpamVerdict.Blocked)
        assertNoRawRulePrefix((exactVerdict as team.pharos.messages.core.SpamVerdict.Blocked).reason)

        val prefixVerdict = SpamFilterEngine.evaluate("+78005553535", "Привет", rules)
        assertTrue(prefixVerdict is team.pharos.messages.core.SpamVerdict.Blocked)
        assertNoRawRulePrefix((prefixVerdict as team.pharos.messages.core.SpamVerdict.Blocked).reason)

        val keywordVerdict = SpamFilterEngine.evaluate("+79001112233", "Выгодный кредит сегодня", rules)
        assertTrue(keywordVerdict is team.pharos.messages.core.SpamVerdict.Blocked)
        assertNoRawRulePrefix((keywordVerdict as team.pharos.messages.core.SpamVerdict.Blocked).reason)

        val blockedScreenSource = resolveMessagesFile(
            "src/main/java/team/pharos/messages/ui/BlockedMessagesScreen.kt",
            "app-messages/src/main/java/team/pharos/messages/ui/BlockedMessagesScreen.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(
            "BlockedMessagesScreen.kt must humanize stored match reasons via SpamFilterEngine.humanizeMatchReason",
            blockedScreenSource.contains("SpamFilterEngine.humanizeMatchReason(")
        )
        val rawPrefixLiterals = Regex("""["'](?:EXACT|PREFIX|KEYWORD):""")
            .findAll(blockedScreenSource)
            .map { it.value }
            .toList()
        assertTrue(
            "BlockedMessagesScreen.kt must not contain raw EXACT:/PREFIX:/KEYWORD: UI literals: $rawPrefixLiterals",
            rawPrefixLiterals.isEmpty()
        )
    }

    @Test
    fun guestSandboxWarnings_areClassifiedAndLocalizedWithoutHardcodedEnglishInDialogs() {
        assertEquals(
            GuestWarningKind.OVERSIZED,
            classifyGuestWarning("Payload exceeds 16 MiB guest sandbox limit").kind
        )
        assertEquals(
            GuestWarningKind.APK_MANIFEST,
            classifyGuestWarning("APK package marker detected (AndroidManifest.xml)").kind
        )
        val execDescriptor = classifyGuestWarning("Executable binary signature detected (ELF)")
        assertEquals(GuestWarningKind.EXECUTABLE_BINARY, execDescriptor.kind)
        assertEquals("ELF", execDescriptor.arg1)

        val pdfOffsetDescriptor = classifyGuestWarning("PDF header does not start at byte 0 (offset 128)")
        assertEquals(GuestWarningKind.PDF_NONZERO_OFFSET, pdfOffsetDescriptor.kind)
        assertEquals("128", pdfOffsetDescriptor.arg1)

        val mismatchDescriptor = classifyGuestWarning("Declared image/png MIME does not match detected JPEG magic bytes")
        assertEquals(GuestWarningKind.MISMATCH_IMAGE_FORMAT, mismatchDescriptor.kind)
        assertEquals("image/png", mismatchDescriptor.arg1)
        assertEquals("JPEG", mismatchDescriptor.arg2)

        assertEquals(
            GuestWarningKind.GENERIC_FALLBACK,
            classifyGuestWarning("Unexpected sandbox diagnostic line").kind
        )

        val dialogsSource = resolveMessagesFile(
            "src/main/java/team/pharos/messages/ui/ArcaAndGuestDialogs.kt",
            "app-messages/src/main/java/team/pharos/messages/ui/ArcaAndGuestDialogs.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "ArcaAndGuestDialogs.kt must localize warnings via localizedGuestWarning(...)",
            dialogsSource.contains("text = localizedGuestWarning(warningText)")
        )
        assertFalse(
            "ArcaAndGuestDialogs.kt must not display raw English warningText directly",
            Regex("""Text\s*\(\s*text\s*=\s*warningText\b""").containsMatchIn(dialogsSource)
        )

        val stringLiterals = Regex(""""([^"\\]|\\.)*"""")
            .findAll(dialogsSource)
            .map { it.value }
            .toList()
        val forbiddenEnglishDialogPhrases = listOf(
            "Payload exceeds",
            "guest sandbox limit",
            "open in Arca",
            "isolated viewing",
            "isolatedProcess",
            "executable signature",
            "Sandbox service binder",
            "Isolated sandbox inspection timed out",
            "Raster preview could not be safely re-encoded",
            "cannot be previewed safely",
        )
        val foundHardcoded = stringLiterals.filter { literal ->
            forbiddenEnglishDialogPhrases.any { phrase -> literal.contains(phrase, ignoreCase = true) } ||
                Regex("""[A-Za-z]{3,}\s+[A-Za-z]{3,}""").containsMatchIn(literal)
        }
        assertTrue(
            "ArcaAndGuestDialogs.kt must not contain hardcoded English-only sandbox warnings or jargon: $foundHardcoded",
            foundHardcoded.isEmpty()
        )

        val enStrings = extractStringMap(
            resolveMessagesFile(
                "src/main/res/values/strings.xml",
                "app-messages/src/main/res/values/strings.xml"
            )
        )
        val ruStrings = extractStringMap(
            resolveMessagesFile(
                "src/main/res/values-ru/strings.xml",
                "app-messages/src/main/res/values-ru/strings.xml"
            )
        )

        val mappedKinds = Regex("""GuestWarningKind\.([A-Z0-9_]+)\s*->\s*R\.string\.(guest_warning_[a-z0-9_]+)""")
            .findAll(dialogsSource)
            .associate { it.groupValues[1] to it.groupValues[2] }

        for (kind in GuestWarningKind.entries) {
            val resKey = mappedKinds[kind.name]
            assertTrue(
                "ArcaAndGuestDialogs.kt must map GuestWarningKind.${kind.name} to an R.string.guest_warning_* key",
                resKey != null
            )
            val enValue = enStrings[resKey]
            val ruValue = ruStrings[resKey]
            assertTrue("Missing EN string for $resKey", !enValue.isNullOrBlank())
            assertTrue("Missing RU string for $resKey", !ruValue.isNullOrBlank())
            assertTrue(
                "RU string $resKey must be translated into Russian, got: '$ruValue'",
                ruValue!!.any { it in '\u0400'..'\u04FF' }
            )
            assertFalse(
                "EN string $resKey must not expose isolatedProcess jargon",
                enValue!!.contains("isolatedProcess", ignoreCase = true)
            )
            assertFalse(
                "RU string $resKey must not expose isolatedProcess jargon",
                ruValue.contains("isolatedProcess", ignoreCase = true)
            )
        }
    }

    @Test
    fun groupMmsParticipants_areSplitDeduplicatedResolvedAndFormattedCleanly() {
        assertFalse(SmsRepository.isMultiRecipientAddress("+79991234567"))
        assertTrue(SmsRepository.isMultiRecipientAddress("+79991234567, +79990001122"))
        assertTrue(SmsRepository.isMultiRecipientAddress("+79991234567; +79990001122"))

        val split = SmsRepository.splitGroupAddresses(
            " +79991112233, 8 (999) 111-22-33 ; +79994445566 , , BankAlert "
        )
        assertEquals(listOf("+79991112233", "+79994445566", "BankAlert"), split)

        val aliceKey = SmsRepository.canonicalAddressKey("+79991112233")
        val bobFormatted = PhoneNormalizer.format("+79994445566").trim()
        val resolvedGroupTitle = SmsRepository.formatGroupDisplayTitle(
            rawAddress = "+79991112233, +79994445566; BankAlert",
            contactNamesByKey = mapOf(aliceKey to "Алиса")
        )
        assertEquals("Алиса, $bobFormatted, BankAlert", resolvedGroupTitle)

        val formattedGroupRaw = SmsRepository.formatDisplayAddress("+79991112233; 8 (999) 111-22-33, +79994445566")
        val aliceFormatted = PhoneNormalizer.format("+79991112233").trim()
        assertEquals("$aliceFormatted, $bobFormatted", formattedGroupRaw)
    }

    @Test
    fun incomingNotificationTitle_prefersContactNameOrFormattedNumberAndKeepsLockScreenPrivate() {
        assertEquals(
            "Иван Петров",
            SmsNotificationHelper.resolveNotificationTitle(
                sender = "+79991234567",
                contactDisplayName = "  Иван\u202E Петров  ",
                isRussian = true
            )
        )
        val formatted = PhoneNormalizer.format("+79991234567").trim()
        assertEquals(
            formatted,
            SmsNotificationHelper.resolveNotificationTitle(
                sender = "+79991234567",
                contactDisplayName = null,
                isRussian = true
            )
        )
        assertEquals(
            "Сообщение",
            SmsNotificationHelper.resolveNotificationTitle(
                sender = "",
                contactDisplayName = "   ",
                isRussian = true
            )
        )
        assertEquals(
            "Message",
            SmsNotificationHelper.resolveNotificationTitle(
                sender = "",
                contactDisplayName = null,
                isRussian = false
            )
        )

        val helperSource = resolveMessagesFile(
            "src/main/java/team/pharos/messages/receiver/SmsNotificationHelper.kt",
            "app-messages/src/main/java/team/pharos/messages/receiver/SmsNotificationHelper.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(helperSource.contains("NotificationCompat.VISIBILITY_PRIVATE"))
        assertTrue(helperSource.contains("setPublicVersion(buildPublicRedactedNotification("))
    }

    @Test
    fun messagesViewModel_registersObserversOnRefreshAndGuardsThreadLoadsMonotonically() {
        val vmSource = resolveMessagesFile(
            "src/main/java/team/pharos/messages/ui/MessagesViewModel.kt",
            "app-messages/src/main/java/team/pharos/messages/ui/MessagesViewModel.kt"
        ).readText(Charsets.UTF_8)

        assertTrue(
            "MessagesViewModel must maintain a monotonic AtomicLong threadsLoadGeneration guard",
            Regex("""private\s+val\s+threadsLoadGeneration\s*=\s*AtomicLong\s*\(\s*0L\s*\)""")
                .containsMatchIn(vmSource)
        )

        val refreshBody = extractFunctionBody(vmSource, "fun refreshEnvironmentAndThreads()")
        assertTrue(
            "refreshEnvironmentAndThreads() must cancel any stale liveRefreshJob",
            refreshBody.contains("liveRefreshJob?.cancel()")
        )
        assertTrue(
            "refreshEnvironmentAndThreads() must increment threadsLoadGeneration",
            refreshBody.contains("threadsLoadGeneration.incrementAndGet()")
        )
        assertTrue(
            "refreshEnvironmentAndThreads() must compare threadsLoadGeneration.get() before applying threads",
            refreshBody.contains("threadsLoadGeneration.get() == loadGeneration")
        )
        assertTrue(
            "refreshEnvironmentAndThreads() must call ensureContentObserversRegistered() when SMS or contacts permission is granted",
            refreshBody.contains("ensureContentObserversRegistered()")
        )

        val observerBody = extractFunctionBody(vmSource, "private fun ensureContentObserversRegistered()")
        assertTrue(
            "ensureContentObserversRegistered() must guard registration under observerLock",
            observerBody.contains("synchronized(observerLock)")
        )
        assertTrue(
            "ensureContentObserversRegistered() must be idempotent for smsContentObserver",
            observerBody.contains("smsContentObserver == null")
        )
        assertTrue(
            "ensureContentObserversRegistered() must be idempotent for contactsContentObserver",
            observerBody.contains("contactsContentObserver == null")
        )

        val liveRefreshBody = extractFunctionBody(vmSource, "private suspend fun refreshThreadsOnly()")
        assertTrue(
            "refreshThreadsOnly() must increment threadsLoadGeneration",
            liveRefreshBody.contains("threadsLoadGeneration.incrementAndGet()")
        )
        assertTrue(
            "refreshThreadsOnly() must abort stale thread updates when threadsLoadGeneration advances",
            liveRefreshBody.contains("threadsLoadGeneration.get() != loadGeneration")
        )
    }

    private fun sampleThread(
        threadId: Long,
        messageCount: Int,
        snippet: String,
    ): RawThreadRecord = RawThreadRecord(
        threadId = threadId,
        address = "+7999000000$threadId",
        addressKey = "7999000000$threadId",
        snippet = snippet,
        timestampMillis = 1_700_000_000_000L + threadId,
        messageCount = messageCount,
        unreadCount = 0,
        simSubscriptionId = -1,
    )

    private fun assertNoRawRulePrefix(label: String) {
        assertFalse("Unexpected raw EXACT: prefix in '$label'", label.contains("EXACT:", ignoreCase = false))
        assertFalse("Unexpected raw PREFIX: prefix in '$label'", label.contains("PREFIX:", ignoreCase = false))
        assertFalse("Unexpected raw KEYWORD: prefix in '$label'", label.contains("KEYWORD:", ignoreCase = false))
    }

    private fun extractFunctionBody(source: String, signaturePrefix: String): String {
        val start = source.indexOf(signaturePrefix)
        assertTrue("Expected function signature '$signaturePrefix' not found", start >= 0)
        val openBrace = source.indexOf('{', start)
        assertTrue("Expected opening brace for '$signaturePrefix'", openBrace >= 0)
        var depth = 0
        var i = openBrace
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return source.substring(openBrace, i + 1)
                    }
                }
            }
            i++
        }
        error("Unbalanced braces while extracting '$signaturePrefix'")
    }

    private fun resolveMessagesFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")

    private fun extractStringMap(xmlFile: File): Map<String, String> {
        val document = parseXml(xmlFile)
        val nodes = document.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) {
                map[name] = element.textContent.orEmpty()
            }
        }
        return map
    }

    private fun parseXml(file: File): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        return factory.newDocumentBuilder().parse(file)
    }
}
