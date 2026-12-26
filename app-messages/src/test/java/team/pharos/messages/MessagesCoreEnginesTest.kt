package team.pharos.messages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.messages.core.LinkSafetyInspector
import team.pharos.messages.core.LinkWarningFlag
import team.pharos.messages.core.OtpExtractor
import team.pharos.messages.core.SmsEncoding
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SpamFilterEngine
import team.pharos.messages.core.SpamRule
import team.pharos.messages.core.SpamRuleAction
import team.pharos.messages.core.SpamRuleType
import team.pharos.messages.core.SpamVerdict

class MessagesCoreEnginesTest {

    // -------------------------------------------------------------------------
    // OtpExtractor
    // -------------------------------------------------------------------------

    @Test
    fun otpExtractor_detectsRussianCodesAndHyphenatedFormat() {
        val simple = OtpExtractor.extract("Никому не сообщайте код подтверждения: 482910")
        assertNotNull(simple)
        assertEquals("482910", simple?.code)
        assertEquals("482910", OtpExtractor.extractCode("Никому не сообщайте код подтверждения: 482910"))

        val hyphenated = OtpExtractor.extract("Код для входа в банк: 123-456. Не передавайте третьим лицам.")
        assertNotNull(hyphenated)
        assertEquals("123456", hyphenated?.code)
        assertEquals(
            "123-456",
            "Код для входа в банк: 123-456. Не передавайте третьим лицам."
                .substring(hyphenated!!.startIndex, hyphenated.endIndex),
        )

        assertEquals("7391", OtpExtractor.extractCode("СМС пароль: 7391"))
        assertEquals("90817263", OtpExtractor.extractCode("Одноразовый PIN: 9081-7263"))
        assertEquals("5512", OtpExtractor.extractCode("5512 — ваш код для логин входа"))
        assertEquals("612345", OtpExtractor.extractCode("Код:612345"))
    }

    @Test
    fun otpExtractor_detectsEnglishCodes() {
        assertEquals("829104", OtpExtractor.extractCode("Your verification code is 829104. Do not share."))
        assertEquals("4829", OtpExtractor.extractCode("4829 is your OTP for login."))
        assertEquals("123456", OtpExtractor.extractCode("G-123456 is your 2FA security code"))
        assertEquals("987654", OtpExtractor.extractCode("SMS code: 987-654"))
    }

    @Test
    fun otpExtractor_rejectsDatesTimesPricesMaskedCardsAndPhones() {
        assertNull(OtpExtractor.extract("Заказ оформлен 26.12.2026 в 14:30. Сумма 1500 руб."))
        assertNull(OtpExtractor.extract("Код операции отсутствует. Дата: 2026-12-26, время 14:30."))
        assertNull(OtpExtractor.extract("Покупка 1500 ₽ по карте *1234. Поддержка: +79991234567"))
        assertNull(OtpExtractor.extract("Payment of $1200 processed on card ****5678. Call 8-800-555-35-35"))
        assertNull(OtpExtractor.extract("Вход в банк 26.12.2026 в 14:30. Списание 1500 руб по карте *1234."))
        assertNull(OtpExtractor.extract("Код подтверждения не нужен. Тел: +79991234567 и 8-800-555-35-35"))
        assertNull(OtpExtractor.extract("Банк сообщает: 2026 год стал рекордным, 1200 USD переведено."))
    }

    @Test
    fun otpExtractor_selectsRealCodeAlongsideFalsePositives() {
        val body = "Покупка 1500 руб по карте *1234 от 26.12.2026 14:30. Код подтверждения: 583920. Тел: 8-800-555-35-35"
        assertEquals("583920", OtpExtractor.extractCode(body))
    }

    @Test
    fun otpExtractor_respectsInputLengthBound() {
        val padding = "a".repeat(OtpExtractor.MAX_INPUT_LENGTH + 50)
        assertNull(OtpExtractor.extractCode("$padding Код: 654321"))
        assertEquals("654321", OtpExtractor.extractCode("Код: 654321 $padding"))
    }

    // -------------------------------------------------------------------------
    // SmsSegmentCalculator
    // -------------------------------------------------------------------------

    @Test
    fun segmentCalculator_handlesEmptyAndGsm7Boundaries() {
        val empty = SmsSegmentCalculator.calculate("")
        assertEquals(SmsEncoding.GSM_7, empty.encoding)
        assertEquals(0, empty.charCount)
        assertEquals(0, empty.unitCount)
        assertEquals(0, empty.segments)
        assertEquals(160, empty.remainingInSegment)

        val exact160 = SmsSegmentCalculator.calculate("a".repeat(160))
        assertEquals(SmsEncoding.GSM_7, exact160.encoding)
        assertEquals(160, exact160.unitCount)
        assertEquals(1, exact160.segments)
        assertEquals(0, exact160.remainingInSegment)

        val over161 = SmsSegmentCalculator.calculate("a".repeat(161))
        assertEquals(SmsEncoding.GSM_7, over161.encoding)
        assertEquals(161, over161.unitCount)
        assertEquals(2, over161.segments)
        assertEquals(145, over161.remainingInSegment)

        val exact306 = SmsSegmentCalculator.calculate("a".repeat(306))
        assertEquals(2, exact306.segments)
        assertEquals(0, exact306.remainingInSegment)

        val over307 = SmsSegmentCalculator.calculate("a".repeat(307))
        assertEquals(3, over307.segments)
        assertEquals(152, over307.remainingInSegment)
    }

    @Test
    fun segmentCalculator_countsGsm7ExtendedCharactersAsTwoSeptets() {
        val extended = "^{}\\[~]|€"
        val info = SmsSegmentCalculator.calculate(extended)
        assertEquals(SmsEncoding.GSM_7, info.encoding)
        assertEquals(9, info.charCount)
        assertEquals(18, info.unitCount)
        assertEquals(1, info.segments)
        assertEquals(142, info.remainingInSegment)

        // 159 ASCII chars + 1 euro sign = 161 septets -> 2 segments!
        val boundaryCross = SmsSegmentCalculator.calculate("a".repeat(159) + "€")
        assertEquals(SmsEncoding.GSM_7, boundaryCross.encoding)
        assertEquals(160, boundaryCross.charCount)
        assertEquals(161, boundaryCross.unitCount)
        assertEquals(2, boundaryCross.segments)
        assertEquals(145, boundaryCross.remainingInSegment)
    }

    @Test
    fun segmentCalculator_handlesCyrillicAndEmojiUcs2Boundaries() {
        val exact70 = SmsSegmentCalculator.calculate("Я".repeat(70))
        assertEquals(SmsEncoding.UCS_2, exact70.encoding)
        assertEquals(70, exact70.charCount)
        assertEquals(70, exact70.unitCount)
        assertEquals(1, exact70.segments)
        assertEquals(0, exact70.remainingInSegment)

        val over71 = SmsSegmentCalculator.calculate("Я".repeat(71))
        assertEquals(SmsEncoding.UCS_2, over71.encoding)
        assertEquals(71, over71.unitCount)
        assertEquals(2, over71.segments)
        assertEquals(63, over71.remainingInSegment)

        // Emoji uses a UTF-16 surrogate pair (1 code point, 2 UTF-16 code units).
        val emoji = SmsSegmentCalculator.calculate("Hi 😀")
        assertEquals(SmsEncoding.UCS_2, emoji.encoding)
        assertEquals(4, emoji.charCount)
        assertEquals(5, emoji.unitCount)
        assertEquals(1, emoji.segments)
        assertEquals(65, emoji.remainingInSegment)

        // 69 ASCII + 1 emoji = 71 UTF-16 code units -> 2 UCS-2 segments.
        val emojiCross = SmsSegmentCalculator.calculate("a".repeat(69) + "😀")
        assertEquals(SmsEncoding.UCS_2, emojiCross.encoding)
        assertEquals(70, emojiCross.charCount)
        assertEquals(71, emojiCross.unitCount)
        assertEquals(2, emojiCross.segments)
    }

    // -------------------------------------------------------------------------
    // SpamFilterEngine
    // -------------------------------------------------------------------------

    @Test
    fun spamFilter_normalizesRussianExactNumbers() {
        val blockRule = SpamRule(
            id = 1L,
            type = SpamRuleType.EXACT,
            pattern = "+7 (999) 123-45-67",
            action = SpamRuleAction.BLOCK,
            note = "Known spammer",
        )
        val rules = listOf(blockRule)

        assertTrue(SpamFilterEngine.evaluate("89991234567", "hi", rules).isBlocked)
        assertTrue(SpamFilterEngine.evaluate("8 999 123-45-67", "hi", rules).isBlocked)
        assertTrue(SpamFilterEngine.evaluate("9991234567", "hi", rules).isBlocked)
        assertTrue(SpamFilterEngine.evaluate("79991234567", "hi", rules).isBlocked)
        assertEquals(SpamVerdict.Pass, SpamFilterEngine.evaluate("+79991234568", "hi", rules))
    }

    @Test
    fun spamFilter_allowlistBeatsBlockRulesRegardlessOfOrder() {
        val rules = listOf(
            SpamRule(id = 1L, type = SpamRuleType.KEYWORD, pattern = "кредит", action = SpamRuleAction.BLOCK),
            SpamRule(id = 2L, type = SpamRuleType.PREFIX, pattern = "+7495", action = SpamRuleAction.BLOCK),
            SpamRule(id = 3L, type = SpamRuleType.EXACT, pattern = "8 (495) 500-55-50", action = SpamRuleAction.ALLOW),
        )

        val allowed = SpamFilterEngine.evaluate("+74955005550", "Одобрен кредит", rules)
        assertTrue(allowed is SpamVerdict.Allowed)
        assertTrue(allowed.isAllowed)
        assertEquals(3L, allowed.matchedRule?.id)

        val blocked = SpamFilterEngine.evaluate("84951112233", "hello", rules)
        assertTrue(blocked is SpamVerdict.Blocked)
        assertTrue(blocked.isBlocked)
        assertEquals(2L, blocked.matchedRule?.id)
    }

    @Test
    fun spamFilter_supportsPrefixAndKeywordCaseInsensitiveMatchingAndIgnoresBlankPatterns() {
        val rules = listOf(
            SpamRule(id = 10L, type = SpamRuleType.KEYWORD, pattern = "   ", action = SpamRuleAction.BLOCK),
            SpamRule(id = 11L, type = SpamRuleType.PREFIX, pattern = "ADV_", action = SpamRuleAction.BLOCK),
            SpamRule(id = 12L, type = SpamRuleType.PREFIX, pattern = "8999", action = SpamRuleAction.BLOCK),
            SpamRule(id = 13L, type = SpamRuleType.KEYWORD, pattern = "  ВыИгрыш  ", action = SpamRuleAction.BLOCK),
        )

        assertEquals(SpamVerdict.Pass, SpamFilterEngine.evaluate("Friend", "Обычное сообщение", rules))
        assertEquals(11L, SpamFilterEngine.evaluate("adv_promo", "test", rules).matchedRule?.id)
        assertEquals(12L, SpamFilterEngine.evaluate("+79990001122", "test", rules).matchedRule?.id)
        assertEquals(13L, SpamFilterEngine.evaluate("Unknown", "Ваш выигрыш готов!", rules).matchedRule?.id)
    }

    // -------------------------------------------------------------------------
    // LinkSafetyInspector
    // -------------------------------------------------------------------------

    @Test
    fun linkInspector_flagsAllSixRiskCategories() {
        val text = buildString {
            append("Clean https://pharos.team/docs. ")
            append("Puny https://xn--80ak6aa92e.com/login, ")
            append("IP http://192.168.1.10:8080/pay?a=1! ")
            append("Short https://clck.ru/abc123) ")
            append("Mixed https://аррle.com/verify ")
            append("Spoof https://bank.ru@evil.example/auth ")
            append("IPv6 http://[2001:db8::1]/status")
        }

        val results = LinkSafetyInspector.inspect(text)
        assertEquals(7, results.size)

        val clean = results.first { it.host == "pharos.team" }
        assertFalse(clean.isSuspicious)
        assertTrue(clean.flags.isEmpty())

        val puny = results.first { it.host == "xn--80ak6aa92e.com" }
        assertTrue(puny.isSuspicious)
        assertEquals(setOf(LinkWarningFlag.PUNYCODE), puny.flags)

        val ipv4 = results.first { it.host == "192.168.1.10" }
        assertEquals(setOf(LinkWarningFlag.HTTP_INSECURE, LinkWarningFlag.IP_HOST), ipv4.flags)

        val shortener = results.first { it.host == "clck.ru" }
        assertEquals(setOf(LinkWarningFlag.SHORTENER), shortener.flags)

        val mixed = results.first { it.host.contains("le.com") }
        assertEquals(setOf(LinkWarningFlag.MIXED_SCRIPT), mixed.flags)

        val spoof = results.first { it.host == "evil.example" }
        assertEquals(setOf(LinkWarningFlag.USERINFO_SPOOF), spoof.flags)

        val ipv6 = results.first { it.host == "2001:db8::1" }
        assertEquals(setOf(LinkWarningFlag.HTTP_INSECURE, LinkWarningFlag.IP_HOST), ipv6.flags)
    }

    @Test
    fun linkInspector_detectsBareShortenersAndDoesNotFlagPureCyrillicOrCrossLabelDomains() {
        val bare = LinkSafetyInspector.inspect("Перейдите по bit.ly/3xYz!")
        assertEquals(1, bare.size)
        assertEquals("bit.ly", bare[0].host)
        assertEquals(setOf(LinkWarningFlag.SHORTENER), bare[0].flags)

        val legitimate = LinkSafetyInspector.inspect("Сайт https://почта.рф и https://почта.com mail@example.com")
        assertEquals(2, legitimate.size)
        assertTrue(legitimate.all { !it.isSuspicious })
    }

    @Test
    fun linkInspector_recognizesAllConfiguredShorteners() {
        val hosts = listOf(
            "bit.ly",
            "tinyurl.com",
            "t.co",
            "clck.ru",
            "vk.cc",
            "goo.gl",
            "is.gd",
            "rb.gy",
            "cutt.ly",
        )
        for (host in hosts) {
            val inspected = LinkSafetyInspector.inspect("https://www.$host/x")
            assertEquals(1, inspected.size)
            assertTrue("Expected SHORTENER for $host", LinkWarningFlag.SHORTENER in inspected[0].flags)
        }
    }
}
