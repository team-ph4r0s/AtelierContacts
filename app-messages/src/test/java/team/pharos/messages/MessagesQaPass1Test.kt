package team.pharos.messages

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import team.pharos.messages.data.SmsRepository

class MessagesQaPass1Test {

    @Test
    fun isValidSendBody_rejectsBlankWhitespaceAndOverLimitBodies() {
        assertFalse(SmsRepository.isValidSendBody(""))
        assertFalse(SmsRepository.isValidSendBody(" "))
        assertFalse(SmsRepository.isValidSendBody("   \t\r\n  "))
        assertFalse(SmsRepository.isValidSendBody("\u2003\u2002\u3000"))

        val maxLen = SmsRepository.MAX_MESSAGE_BODY_LENGTH
        assertEquals(4_000, maxLen)
        assertTrue(SmsRepository.isValidSendBody("a"))
        assertTrue(SmsRepository.isValidSendBody("Привет"))
        assertTrue(SmsRepository.isValidSendBody("  valid text  "))
        assertTrue(SmsRepository.isValidSendBody("x".repeat(maxLen)))
        assertTrue(SmsRepository.isValidSendBody("Я".repeat(maxLen)))
        assertFalse(SmsRepository.isValidSendBody("x".repeat(maxLen + 1)))
        assertFalse(SmsRepository.isValidSendBody("Я".repeat(maxLen + 1)))
    }

    @Test
    fun parseSendRecipients_handlesMultiRecipientDedupSanitizationAndBounds() {
        // Blank, control-only, bidi-only, and punctuation-only inputs yield empty list.
        assertTrue(SmsRepository.parseSendRecipients("").isEmpty())
        assertTrue(SmsRepository.parseSendRecipients("   , ;  ").isEmpty())
        assertTrue(SmsRepository.parseSendRecipients("\u200B\u202E\u2066\u0000").isEmpty())
        assertTrue(SmsRepository.parseSendRecipients("---, +++ ; ()").isEmpty())

        // Single valid phone and alphanumeric sender IDs.
        assertEquals(listOf("+79991234567"), SmsRepository.parseSendRecipients("  +79991234567  "))
        assertEquals(listOf("PharosBank"), SmsRepository.parseSendRecipients("PharosBank"))

        // Multi-recipient comma/semicolon splitting with canonical phone deduplication.
        val deduped = SmsRepository.parseSendRecipients(
            "+79991234567, 8 (999) 123-45-67; +79990001122, , --- ; +79990001133"
        )
        assertEquals(listOf("+79991234567", "+79990001122", "+79990001133"), deduped)

        // Overlong address (> MAX_ADDRESS_LENGTH = 128) is filtered out while valid peers stay.
        val exactMaxAddr = "1".repeat(SmsRepository.MAX_ADDRESS_LENGTH)
        val overMaxAddr = "1".repeat(SmsRepository.MAX_ADDRESS_LENGTH + 1)
        assertEquals(listOf(exactMaxAddr), SmsRepository.parseSendRecipients(exactMaxAddr))
        assertTrue(SmsRepository.parseSendRecipients(overMaxAddr).isEmpty())
        assertEquals(
            listOf("+79991234567"),
            SmsRepository.parseSendRecipients("$overMaxAddr, +79991234567")
        )

        // Recipient list is capped at MAX_MULTI_RECIPIENTS (10).
        val fifteenRecipients = (1..15).joinToString(", ") { idx ->
            "+799900000${idx.toString().padStart(2, '0')}"
        }
        val parsed = SmsRepository.parseSendRecipients(fifteenRecipients)
        assertEquals(SmsRepository.MAX_MULTI_RECIPIENTS, parsed.size)
        assertEquals(10, parsed.size)
        assertEquals("+79990000001", parsed.first())
        assertEquals("+79990000010", parsed.last())
    }

    @Test
    fun formatDisplayAddressAndGroupTitle_sanitizeInvisibleAndControlInputs() {
        assertEquals("", SmsRepository.formatDisplayAddress(""))
        assertEquals("", SmsRepository.formatDisplayAddress("   \t\n "))
        assertEquals("", SmsRepository.formatDisplayAddress("\u200B\u200E\u202E\u2066\u2069"))
        assertEquals("", SmsRepository.formatDisplayAddress("\u0000\u0007\u001F"))

        val formattedSingle = SmsRepository.formatDisplayAddress("+79991234567")
        assertTrue("Expected formatted phone number, got '$formattedSingle'", formattedSingle.contains("999"))

        val keyA = SmsRepository.canonicalAddressKey("+79991234567")
        val groupTitle = SmsRepository.formatGroupDisplayTitle(
            rawAddress = "+79991234567, +79990001122",
            contactNamesByKey = mapOf(keyA to "Анна\u202E Смирнова")
        )
        assertTrue(groupTitle.contains("Анна Смирнова"))
        assertFalse("Bidi override must be stripped from group title", groupTitle.contains('\u202E'))
        assertTrue(groupTitle.contains(", "))
    }

    @Test
    fun compilerLintAndKeyedListGuards_holdAcrossMessagesSources() {
        val detailSrc = readMessagesSource("ui/ConversationDetailScreen.kt")
        val conversationsSrc = readMessagesSource("ui/ConversationsScreen.kt")
        val sandboxSrc = readMessagesSource("sandbox/GuestAttachmentSandboxService.kt")
        val mainActivitySrc = readMessagesSource("MainActivity.kt")

        assertFalse(
            "Redundant showDateHeader && currentDate != null warning must stay removed",
            detailSrc.contains("showDateHeader && currentDate != null")
        )
        assertTrue(
            "ConversationDetailScreen must separate sms/mms keys to prevent ID collisions",
            detailSrc.contains("val kind = if (message.isMms) \"mms\" else \"sms\"")
        )
        assertTrue(
            "ConversationDetailScreen must deduplicate LazyColumn keys",
            detailSrc.contains("val stableKey = if (seenCount == 0) baseKey else")
        )
        assertTrue(
            "ConversationsScreen must deduplicate LazyColumn thread keys",
            conversationsSrc.contains("val keyedThreads = remember(threads)")
        )
        assertFalse(
            "GuestAttachmentSandboxService must not reference deprecated BitmapFactory.Options.inDither",
            sandboxSrc.contains("inDither")
        )
        assertTrue(
            "MainActivity MAX_BODY_LENGTH must stay aligned to 4_000",
            mainActivitySrc.contains("MAX_BODY_LENGTH = 4_000")
        )
    }

    @Test
    fun a11yTouchTargetsAndRussianAntiTruncationGuards_holdAcrossPrimaryScreens() {
        val detailSrc = readMessagesSource("ui/ConversationDetailScreen.kt")
        val conversationsSrc = readMessagesSource("ui/ConversationsScreen.kt")
        val newMessageSrc = readMessagesSource("ui/NewMessageScreen.kt")
        val blockedSrc = readMessagesSource("ui/BlockedMessagesScreen.kt")
        val dialogsSrc = readMessagesSource("ui/ArcaAndGuestDialogs.kt")

        // Touch target >= 44.dp constants & minTouchTarget usage.
        assertTrue(detailSrc.contains("CompactChipMinHeight = 44.dp"))
        assertTrue(detailSrc.contains("detail_sim_selector_cd"))
        assertTrue(detailSrc.contains("role = Role.Button"))
        assertTrue(detailSrc.contains("FlowRow("))

        assertTrue(conversationsSrc.contains("OtpChipHeight = 44.dp"))
        assertTrue(conversationsSrc.contains("FilterChipMinHeight = 44.dp"))
        assertTrue(conversationsSrc.contains("BackHandler(enabled = isSelectionMode)"))
        assertTrue(conversationsSrc.contains("semanticsSelected = isSelected"))

        assertTrue(newMessageSrc.contains("SimChipMinHeight = 44.dp"))
        assertTrue(newMessageSrc.contains("SendButtonSize = 48.dp"))
        assertTrue(newMessageSrc.contains(".selectableGroup()"))
        assertTrue(newMessageSrc.contains("role = Role.RadioButton"))
        assertTrue(newMessageSrc.contains("SmsRepository.isValidSendBody("))
        assertTrue(newMessageSrc.contains("SmsRepository.parseSendRecipients("))

        assertTrue(blockedSrc.contains("PharosSpacing.minTouchTarget"))
        assertTrue(blockedSrc.contains("contentType = { \"spam_rule\" }"))
        assertTrue(blockedSrc.contains("contentType = { \"quarantined_message\" }"))

        assertTrue(dialogsSrc.contains("FlowRow("))
        assertTrue(dialogsSrc.contains("maxLines = 2"))
        assertTrue(dialogsSrc.contains("PharosSpacing.minTouchTarget"))
    }

    @Test
    fun stringsXml_noPrimaryJargonAndExactEnRuParityForQaPass1() {
        val enEntries = parseStringsXml(resolveModuleFile("src/main/res/values/strings.xml"))
        val ruEntries = parseStringsXml(resolveModuleFile("src/main/res/values-ru/strings.xml"))

        assertEquals("EN and RU string keys must match exactly", enEntries.keys, ruEntries.keys)
        assertTrue("Expected detail_sim_selector_cd key", enEntries.containsKey("detail_sim_selector_cd"))

        val forbiddenJargon = listOf(
            Regex("""VISIBILITY_PRIVATE""", RegexOption.IGNORE_CASE),
            Regex("""isolatedProcess""", RegexOption.IGNORE_CASE),
            Regex("""org\.arca\.viewer""", RegexOption.IGNORE_CASE),
            Regex("""\bE2EE\b""", RegexOption.IGNORE_CASE),
            Regex("""AES-256-GCM""", RegexOption.IGNORE_CASE)
        )

        val violations = mutableListOf<String>()
        for ((locale, map) in listOf("EN" to enEntries, "RU" to ruEntries)) {
            for ((key, text) in map) {
                if (key.startsWith("help_tech_") || key.contains("_technical_")) continue
                for (regex in forbiddenJargon) {
                    if (regex.containsMatchIn(text)) {
                        violations.add("$locale:$key matched ${regex.pattern}")
                    }
                }
            }
        }
        assertTrue(
            "Forbidden technical jargon in primary strings.xml: $violations",
            violations.isEmpty()
        )
    }

    private fun readMessagesSource(relPath: String): String =
        resolveModuleFile("src/main/java/team/pharos/messages/$relPath").readText(Charsets.UTF_8)

    private fun resolveModuleFile(relPath: String): File {
        val candidates = listOf(File(relPath), File("app-messages/$relPath"))
        return candidates.firstOrNull(File::exists)
            ?: error("Could not resolve $relPath from ${File(".").absolutePath}")
    }

    private fun parseStringsXml(file: File): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val result = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name")
            if (name.isNotBlank()) {
                result[name] = el.textContent.orEmpty()
            }
        }
        return result
    }
}
