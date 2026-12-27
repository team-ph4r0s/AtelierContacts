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
import team.pharos.messages.core.SpamFilterEngine
import team.pharos.messages.core.SpamRule
import team.pharos.messages.core.SpamRuleAction
import team.pharos.messages.core.SpamRuleType
import team.pharos.messages.receiver.SmsNotificationHelper

class MessagesWave5HardeningTest {

    @Test
    fun linkInspector_catchesBackslashConfusionNonStandardIpsAndIpv6ZoneId() {
        val backslash = LinkSafetyInspector.inspect("https://evil.xyz\\@bank.com/login").single()
        assertEquals("evil.xyz", backslash.host)
        assertTrue(LinkWarningFlag.USERINFO_SPOOF in backslash.flags)

        val ipSamples = listOf(
            "http://2130706433/",
            "http://0x7f000001/",
            "http://0x7f.0x0.0x0.0x1/",
            "http://0177.0.0.1/",
            "http://127.1/",
            "http://10.0.1/",
            "http://[fe80::1%25eth0]/pay"
        )
        for (sample in ipSamples) {
            val inspected = LinkSafetyInspector.inspect(sample).single()
            assertTrue("Expected IP_HOST for $sample (got ${inspected.flags})", LinkWarningFlag.IP_HOST in inspected.flags)
        }
    }

    @Test
    fun linkInspector_catchesHomoglyphsFullwidthDotsInvisibleCharsAndDangerousSchemes() {
        val confusables = listOf(
            "https://аррӏе.com/login",
            "https://αpple.com/login",
            "https://bank\uFF0Ecom/login",
            "https://bank\u200B.com/login",
            "https://\u202Ebank.com/login"
        )
        for (sample in confusables) {
            val inspected = LinkSafetyInspector.inspect(sample).single()
            assertTrue("Expected MIXED_SCRIPT for $sample", LinkWarningFlag.MIXED_SCRIPT in inspected.flags)
        }

        val dangerous = listOf(
            "javascript:alert(1)",
            "data:text/html,<script>x</script>",
            "intent://scan/#Intent;scheme=zxing;end",
            "file:///etc/hosts",
            "content://sms/inbox",
            "ftp://example.com/archive.zip"
        )
        for (sample in dangerous) {
            val inspected = LinkSafetyInspector.inspect(sample).single()
            assertTrue("Expected DANGEROUS_SCHEME for $sample", LinkWarningFlag.DANGEROUS_SCHEME in inspected.flags)
        }
    }

    @Test
    fun linkInspector_bareShortenerUsesSpanOverlapAndTrailingTrimIsLinear() {
        val results = LinkSafetyInspector.inspect("Ref https://example.com/?next=bit.ly/abc and bit.ly/abc")
        assertEquals(2, results.size)
        assertEquals("example.com", results[0].host)
        assertEquals("bit.ly", results[1].host)
        assertTrue(LinkWarningFlag.SHORTENER in results[1].flags)

        val trailingParens = "https://example.com/" + ")".repeat(4_000)
        val trimmed = LinkSafetyInspector.inspect(trailingParens).single()
        assertEquals("https://example.com/", trimmed.url)
    }

    @Test
    fun sanitizeRecipient_stripsControlBidiZeroWidthC1AndDelimiters() {
        assertEquals("Bank123", SmsNotificationHelper.sanitizeRecipient("Bank\u202E\u200B\u0085/\\?123"))
        assertEquals("+79991234567", SmsNotificationHelper.sanitizeRecipient("  +79991234567\uFEFF  "))
        assertEquals("", SmsNotificationHelper.sanitizeRecipient("\u202E\u200B/\\?<>&;"))
        assertEquals("", SmsNotificationHelper.sanitizeRecipient("\u0000\u0007\u007F"))
    }

    @Test
    fun otpExtractor_fixesOrderIdCommaDecimalBankWordAndSpacedCodes() {
        assertNull(OtpExtractor.extract("Банк сообщает: сумма операции 1500,00 по заказу #12345"))
        assertNull(OtpExtractor.extract("Ваш код для заказа #54321 отменён"))
        assertNull(OtpExtractor.extract("Code for invoice 1500,00 rejected"))

        assertEquals("123456", OtpExtractor.extractCode("Код подтверждения: 123 456"))
        val eight = OtpExtractor.extract("Verification code: 1234 5678")
        assertNotNull(eight)
        assertEquals("12345678", eight?.code)
    }

    @Test
    fun spamFilter_keywordAllowDoesNotBypassExplicitSenderBlock() {
        val rules = listOf(
            SpamRule(id = 1L, type = SpamRuleType.EXACT, pattern = "+79990001122", action = SpamRuleAction.BLOCK),
            SpamRule(id = 2L, type = SpamRuleType.KEYWORD, pattern = "доставка", action = SpamRuleAction.ALLOW)
        )
        val blocked = SpamFilterEngine.evaluate("89990001122", "Срочно доставка выигрыша", rules)
        assertTrue(blocked.isBlocked)
        assertEquals(1L, blocked.matchedRule?.id)

        val keywordRules = listOf(
            SpamRule(id = 10L, type = SpamRuleType.KEYWORD, pattern = "приз", action = SpamRuleAction.BLOCK),
            SpamRule(id = 11L, type = SpamRuleType.KEYWORD, pattern = "доставка", action = SpamRuleAction.ALLOW)
        )
        val allowed = SpamFilterEngine.evaluate("Info", "доставка приз", keywordRules)
        assertTrue(allowed.isAllowed)
        assertFalse(allowed.isBlocked)
    }
}
