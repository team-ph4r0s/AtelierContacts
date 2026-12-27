package team.pharos.messages.core

import java.util.Locale

/**
 * Pure-Kotlin extractor for Russian and English SMS verification codes (OTP).
 *
 * Scans at most [MAX_INPUT_LENGTH] characters and rejects common false positives
 * such as dates, times, currency amounts, masked card suffixes, and phone numbers.
 */
object OtpExtractor {
    const val MAX_INPUT_LENGTH: Int = 4096

    private const val MIN_CODE_DIGITS = 4
    private const val MAX_CODE_DIGITS = 8
    private const val MAX_KEYWORD_DISTANCE = 80
    private const val BEFORE_KEYWORD_BONUS = 0
    private const val AFTER_KEYWORD_PENALTY = 12
    private const val HYPHENATED_BONUS = -4
    private const val SIX_DIGIT_BONUS = -2

    private val CANDIDATE_REGEX = Regex(
        pattern = """(?:\d{2}-\d{2}-\d{2}|\d{4}-\d{4}|\d{3}-\d{3}|\d{4} \d{4}|\d{3} \d{3}|\d{2}-\d{2}|\d{4,8})""",
    )

    private val OTP_KEYWORDS: List<String> = listOf(
        "никому не сообщай",
        "никому не называй",
        "do not share",
        "don't share",
        "never share",
        "security code",
        "one-time",
        "one time",
        "подтвержден",
        "подтвержд",
        "подтверд",
        "одноразов",
        "проверочн",
        "авторизац",
        "verification",
        "passcode",
        "password",
        "парол",
        "verify",
        "login",
        "логин",
        "вход",
        "code",
        "код",
        "otp",
        "sms",
        "смс",
        "pin",
        "пин",
        "2fa",
        "2фа",
        "auth",
    )

    private val CURRENCY_SYMBOLS: Set<Char> = setOf('$', '€', '£', '₽', '¥')

    private val CURRENCY_WORDS: List<String> = listOf(
        "руб",
        "rub",
        "rur",
        "usd",
        "eur",
        "gbp",
        "kzt",
        "byn",
        "uah",
        "грн",
        "тг",
        "р",
    )

    private val YEAR_SUFFIX_WORDS: List<String> = listOf("год", "г.", "year")

    private val PHONE_CONTEXT_WORDS: List<String> = listOf(
        "тел:",
        "тел.",
        "tel:",
        "tel.",
        "звоните",
        "call ",
    )

    private data class KeywordSpan(val start: Int, val end: Int)

    private data class ScoredCandidate(
        val match: OtpMatch,
        val score: Int,
    )

    fun extract(body: String): OtpMatch? {
        if (body.isEmpty()) return null
        val bounded = if (body.length > MAX_INPUT_LENGTH) body.substring(0, MAX_INPUT_LENGTH) else body
        val lower = bounded.lowercase(Locale.ROOT)
        val keywords = findKeywordSpans(lower)
        if (keywords.isEmpty()) return null

        var best: ScoredCandidate? = null
        for (regexMatch in CANDIDATE_REGEX.findAll(bounded)) {
            val start = regexMatch.range.first
            val end = regexMatch.range.last + 1
            val raw = regexMatch.value
            val normalized = raw.replace("-", "").replace(" ", "")
            if (normalized.length !in MIN_CODE_DIGITS..MAX_CODE_DIGITS) continue
            if (isFalsePositive(bounded, lower, start, end, normalized)) continue

            val score = scoreCandidate(start, end, normalized, keywords) ?: continue
            val candidate = ScoredCandidate(
                match = OtpMatch(code = normalized, startIndex = start, endIndex = end),
                score = score,
            )
            if (best == null || candidate.score < best.score) {
                best = candidate
            }
        }
        return best?.match
    }

    fun extractCode(body: String): String? = extract(body)?.code

    private fun findKeywordSpans(lower: String): List<KeywordSpan> {
        val spans = ArrayList<KeywordSpan>()
        for (keyword in OTP_KEYWORDS) {
            var fromIndex = 0
            while (fromIndex < lower.length) {
                val found = lower.indexOf(keyword, startIndex = fromIndex)
                if (found < 0) break
                val atWordStart = found == 0 || !lower[found - 1].isLetterOrDigit()
                if (atWordStart) {
                    spans.add(KeywordSpan(start = found, end = found + keyword.length))
                }
                fromIndex = found + keyword.length
            }
        }
        return spans
    }

    private fun isFalsePositive(
        text: String,
        lower: String,
        start: Int,
        end: Int,
        digits: String,
    ): Boolean {
        if (hasDisallowedBoundary(text, start, end)) return true
        if (isMaskedCardSuffix(text, start)) return true
        if (isCurrencyAmount(text, lower, start, end)) return true
        if (isPhoneContext(lower, start)) return true
        if (isLikelyYear(lower, end, digits)) return true
        return false
    }

    private fun hasDisallowedBoundary(text: String, start: Int, end: Int): Boolean {
        val prev = if (start > 0) text[start - 1] else null
        val next = if (end < text.length) text[end] else null
        if (prev != null && (prev.isDigit() || prev == '+' || prev == '#')) return true
        if (next != null && next.isDigit()) return true

        // Part of a longer hyphenated or spaced numeric chain such as 8-800-555-35-35 or 999 123 456 78.
        if (prev == '-' && start >= 2 && text[start - 2].isDigit()) return true
        if (next == '-' && end + 1 < text.length && text[end + 1].isDigit()) return true
        if (prev == ' ' && start >= 2 && text[start - 2].isDigit() && text.substring(start, end).contains(' ')) return true
        if (next == ' ' && end + 1 < text.length && text[end + 1].isDigit() && text.substring(start, end).contains(' ')) return true

        // Dates or decimal numbers such as 26.12.2026, 26/12/2026, 1500.00, 1500,00.
        if ((prev == '.' || prev == '/' || prev == ',') && start >= 2 && text[start - 2].isDigit()) return true
        if ((next == '.' || next == '/' || next == ',') && end + 1 < text.length && text[end + 1].isDigit()) return true

        // Times such as 14:30 or 09:05:12 (still allows "Код:1234").
        if (prev == ':' && start >= 2 && text[start - 2].isDigit()) return true
        if (next == ':' && end + 1 < text.length && text[end + 1].isDigit()) return true

        // Phone area code fragment such as (495) 1234567.
        if (prev == ')' || (prev != null && prev.isWhitespace() && hasClosingParenAreaCode(text, start))) {
            return true
        }
        return false
    }

    private fun hasClosingParenAreaCode(text: String, start: Int): Boolean {
        var idx = start - 1
        while (idx >= 0 && text[idx].isWhitespace()) idx--
        if (idx < 0 || text[idx] != ')') return false
        val close = idx
        idx--
        var digitCount = 0
        while (idx >= 0 && text[idx].isDigit()) {
            digitCount++
            idx--
        }
        return digitCount in 3..5 && idx >= 0 && text[idx] == '(' && close - idx >= 4
    }

    private fun isMaskedCardSuffix(text: String, start: Int): Boolean {
        var idx = start - 1
        if (idx >= 0 && (text[idx] == '*' || text[idx] == '•')) return true
        while (idx >= 0 && text[idx] == ' ') idx--
        if (idx >= 0 && (text[idx] == '*' || text[idx] == '•')) {
            val prevBeforeMask = if (idx > 0) text[idx - 1] else null
            return prevBeforeMask == '*' || prevBeforeMask == '•' || prevBeforeMask == null ||
                prevBeforeMask.isWhitespace() || prevBeforeMask.isLetter()
        }
        return false
    }

    private fun isCurrencyAmount(
        text: String,
        lower: String,
        start: Int,
        end: Int,
    ): Boolean {
        var before = start - 1
        while (before >= 0 && text[before].isWhitespace()) before--
        if (before >= 0 && text[before] in CURRENCY_SYMBOLS) return true

        var after = end
        while (after < text.length && text[after].isWhitespace()) after++
        if (after >= text.length) return false
        if (text[after] in CURRENCY_SYMBOLS) return true

        for (word in CURRENCY_WORDS) {
            if (!lower.startsWith(word, startIndex = after)) continue
            val wordEnd = after + word.length
            val endsCleanly = wordEnd >= lower.length || !lower[wordEnd].isLetter()
            if (endsCleanly) return true
        }
        return false
    }

    private fun isPhoneContext(lower: String, start: Int): Boolean {
        val windowStart = (start - 16).coerceAtLeast(0)
        val prefix = lower.substring(windowStart, start)
        return PHONE_CONTEXT_WORDS.any { token ->
            val idx = prefix.lastIndexOf(token)
            idx >= 0 && prefix.substring(idx + token.length).all { it.isWhitespace() || it == '+' || it == '-' }
        }
    }

    private fun isLikelyYear(lower: String, end: Int, digits: String): Boolean {
        if (digits.length != 4) return false
        if (!digits.startsWith("19") && !digits.startsWith("20")) return false
        var after = end
        while (after < lower.length && lower[after].isWhitespace()) after++
        return YEAR_SUFFIX_WORDS.any { lower.startsWith(it, startIndex = after) }
    }

    private fun scoreCandidate(
        start: Int,
        end: Int,
        normalized: String,
        keywords: List<KeywordSpan>,
    ): Int? {
        var bestDistanceScore: Int? = null
        for (keyword in keywords) {
            val distance = when {
                keyword.end <= start -> start - keyword.end
                keyword.start >= end -> keyword.start - end
                else -> 0
            }
            if (distance > MAX_KEYWORD_DISTANCE) continue
            val directionPenalty = if (keyword.end <= start) BEFORE_KEYWORD_BONUS else AFTER_KEYWORD_PENALTY
            val total = distance + directionPenalty
            if (bestDistanceScore == null || total < bestDistanceScore) {
                bestDistanceScore = total
            }
        }
        if (bestDistanceScore == null) return null

        val hasHyphenBonus = if (end - start > normalized.length) HYPHENATED_BONUS else 0
        val lengthBonus = if (normalized.length == 6) SIX_DIGIT_BONUS else 0
        return bestDistanceScore + hasHyphenBonus + lengthBonus
    }
}
