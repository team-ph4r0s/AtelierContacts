package team.pharos.messages.core

import java.util.Locale
import team.pharos.common.PhoneNormalizer

sealed interface SpamVerdict {
    val matchedRule: SpamRule?

    val isBlocked: Boolean
        get() = this is Blocked

    val isAllowed: Boolean
        get() = this is Allowed

    data object Pass : SpamVerdict {
        override val matchedRule: SpamRule? = null
    }

    data class Allowed(
        override val matchedRule: SpamRule,
    ) : SpamVerdict

    data class Blocked(
        override val matchedRule: SpamRule,
        val reason: String,
    ) : SpamVerdict
}

/**
 * Pure-Kotlin rule-based SMS spam filter.
 *
 * Allow rules always take precedence over block rules regardless of ordering.
 * Phone numbers are normalized across Russian `+7`, `8`, and 10-digit national formats.
 */
object SpamFilterEngine {
    private const val MAX_BODY_LENGTH = 16_384
    private const val RU_COUNTRY_CODE = "7"
    private const val RU_TRUNK_PREFIX = "8"
    private const val RU_NATIONAL_LENGTH = 10
    private const val RU_FULL_LENGTH = 11

    fun evaluate(
        sender: String,
        body: String,
        rules: List<SpamRule>,
    ): SpamVerdict {
        if (rules.isEmpty()) return SpamVerdict.Pass

        val normalizedSender = normalizeAddress(sender)
        val senderLower = sender.trim().lowercase(Locale.ROOT)
        val senderDigits = normalizePhoneDigitsForPrefix(sender)
        val boundedBody = if (body.length > MAX_BODY_LENGTH) body.substring(0, MAX_BODY_LENGTH) else body
        val bodyLower = boundedBody.lowercase(Locale.ROOT)

        val senderAllowMatch = rules.firstOrNull { rule ->
            rule.action == SpamRuleAction.ALLOW &&
                rule.type != SpamRuleType.KEYWORD &&
                matchesRule(rule, normalizedSender, senderLower, senderDigits, bodyLower)
        }
        if (senderAllowMatch != null) {
            return SpamVerdict.Allowed(senderAllowMatch)
        }

        val senderBlockMatch = rules.firstOrNull { rule ->
            rule.action == SpamRuleAction.BLOCK &&
                rule.type != SpamRuleType.KEYWORD &&
                matchesRule(rule, normalizedSender, senderLower, senderDigits, bodyLower)
        }
        if (senderBlockMatch != null) {
            val reason = senderBlockMatch.note.trim().ifEmpty {
                formatMatchReason(senderBlockMatch.type, senderBlockMatch.pattern)
            }
            return SpamVerdict.Blocked(matchedRule = senderBlockMatch, reason = reason)
        }

        val keywordAllowMatch = rules.firstOrNull { rule ->
            rule.action == SpamRuleAction.ALLOW &&
                rule.type == SpamRuleType.KEYWORD &&
                matchesRule(rule, normalizedSender, senderLower, senderDigits, bodyLower)
        }
        if (keywordAllowMatch != null) {
            return SpamVerdict.Allowed(keywordAllowMatch)
        }

        val keywordBlockMatch = rules.firstOrNull { rule ->
            rule.action == SpamRuleAction.BLOCK &&
                rule.type == SpamRuleType.KEYWORD &&
                matchesRule(rule, normalizedSender, senderLower, senderDigits, bodyLower)
        }
        if (keywordBlockMatch != null) {
            val reason = keywordBlockMatch.note.trim().ifEmpty {
                formatMatchReason(keywordBlockMatch.type, keywordBlockMatch.pattern)
            }
            return SpamVerdict.Blocked(matchedRule = keywordBlockMatch, reason = reason)
        }

        return SpamVerdict.Pass
    }

    fun formatRuleTypeLabel(type: SpamRuleType, isRussian: Boolean): String = when (type) {
        SpamRuleType.EXACT -> if (isRussian) "Номер" else "Number"
        SpamRuleType.PREFIX -> if (isRussian) "Начало номера" else "Number prefix"
        SpamRuleType.KEYWORD -> if (isRussian) "Слово" else "Word"
    }

    fun formatMatchReason(
        type: SpamRuleType,
        pattern: String,
        isRussian: Boolean = isRussianDefaultLocale(),
    ): String {
        val label = formatRuleTypeLabel(type, isRussian)
        val cleanPattern = pattern.trim()
        if (cleanPattern.isEmpty()) return label
        val displayPattern = if (type == SpamRuleType.EXACT && isPhoneLike(cleanPattern)) {
            PhoneNormalizer.format(cleanPattern).trim().ifEmpty { cleanPattern }
        } else {
            cleanPattern
        }
        return "$label: $displayPattern"
    }

    fun humanizeMatchReason(
        rawReason: String,
        isRussian: Boolean = isRussianDefaultLocale(),
    ): String {
        val trimmed = rawReason.trim()
        if (trimmed.isEmpty()) return ""
        val colonIndex = trimmed.indexOf(':')
        if (colonIndex <= 0) {
            val bareType = parseReasonPrefixType(trimmed) ?: return trimmed
            return formatRuleTypeLabel(bareType, isRussian)
        }
        val prefix = trimmed.substring(0, colonIndex).trim()
        val value = trimmed.substring(colonIndex + 1).trim()
        val matchedType = parseReasonPrefixType(prefix) ?: return trimmed
        return formatMatchReason(matchedType, value, isRussian)
    }

    private fun parseReasonPrefixType(prefix: String): SpamRuleType? =
        when (prefix.trim().lowercase(Locale.ROOT)) {
            "exact", "number", "номер" -> SpamRuleType.EXACT
            "prefix", "number prefix", "начало номера" -> SpamRuleType.PREFIX
            "keyword", "word", "слово" -> SpamRuleType.KEYWORD
            else -> null
        }

    private fun isRussianDefaultLocale(): Boolean =
        Locale.getDefault().language.equals("ru", ignoreCase = true)

    /**
     * Normalizes phone numbers (including RU `+7`, `8`, and 10-digit national formats)
     * and lowercases alphanumeric sender IDs.
     */
    fun normalizeAddress(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (!isPhoneLike(trimmed)) {
            return trimmed.lowercase(Locale.ROOT)
        }

        val digits = extractDigits(trimmed)
        if (digits.isEmpty()) return trimmed.lowercase(Locale.ROOT)

        return when {
            digits.length == RU_FULL_LENGTH &&
                (digits.startsWith(RU_COUNTRY_CODE) || digits.startsWith(RU_TRUNK_PREFIX)) -> {
                "+$RU_COUNTRY_CODE${digits.substring(1)}"
            }
            digits.length == RU_NATIONAL_LENGTH && !trimmed.startsWith("+") -> {
                "+$RU_COUNTRY_CODE$digits"
            }
            trimmed.startsWith("+") -> "+$digits"
            else -> digits
        }
    }

    private fun matchesRule(
        rule: SpamRule,
        normalizedSender: String,
        senderLower: String,
        senderDigits: String,
        bodyLower: String,
    ): Boolean {
        val pattern = rule.pattern.trim()
        if (pattern.isEmpty()) return false

        return when (rule.type) {
            SpamRuleType.EXACT -> normalizeAddress(pattern) == normalizedSender
            SpamRuleType.PREFIX -> matchesPrefix(pattern, senderLower, senderDigits)
            SpamRuleType.KEYWORD -> bodyLower.contains(pattern.lowercase(Locale.ROOT))
        }
    }

    private fun matchesPrefix(
        rawPattern: String,
        senderLower: String,
        senderDigits: String,
    ): Boolean {
        val patternLower = rawPattern.lowercase(Locale.ROOT)
        if (senderLower.startsWith(patternLower)) return true

        if (!isPhoneLike(rawPattern) || senderDigits.isEmpty()) return false
        val patternDigits = extractDigits(rawPattern)
        if (patternDigits.isEmpty()) return false

        if (senderDigits.startsWith(patternDigits)) return true

        // Handle RU trunk prefix equivalence such as "+7999" vs "8999" or "8999" vs "+7999".
        val normalizedPattern = normalizePrefixDigits(rawPattern, patternDigits)
        return normalizedPattern.isNotEmpty() && senderDigits.startsWith(normalizedPattern)
    }

    private fun normalizePhoneDigitsForPrefix(raw: String): String {
        if (!isPhoneLike(raw)) return ""
        val digits = extractDigits(raw)
        if (digits.isEmpty()) return ""
        return when {
            digits.length == RU_FULL_LENGTH && digits.startsWith(RU_TRUNK_PREFIX) -> {
                RU_COUNTRY_CODE + digits.substring(1)
            }
            digits.length == RU_NATIONAL_LENGTH && !raw.trim().startsWith("+") -> {
                RU_COUNTRY_CODE + digits
            }
            else -> digits
        }
    }

    private fun normalizePrefixDigits(rawPattern: String, digits: String): String {
        val trimmed = rawPattern.trim()
        return when {
            digits.startsWith(RU_TRUNK_PREFIX) && digits.length >= 4 -> {
                RU_COUNTRY_CODE + digits.substring(1)
            }
            digits.length == RU_NATIONAL_LENGTH && !trimmed.startsWith("+") -> {
                RU_COUNTRY_CODE + digits
            }
            else -> digits
        }
    }

    private fun isPhoneLike(value: String): Boolean {
        var hasDigit = false
        for (ch in value) {
            when {
                ch.isDigit() -> hasDigit = true
                ch == '+' || ch == '-' || ch == '(' || ch == ')' || ch == '.' || ch.isWhitespace() -> Unit
                else -> return false
            }
        }
        return hasDigit
    }

    private fun extractDigits(value: String): String = buildString(value.length) {
        for (ch in value) {
            if (ch.isDigit()) append(ch)
        }
    }
}
