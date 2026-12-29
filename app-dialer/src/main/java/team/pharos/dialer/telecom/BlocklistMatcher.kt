package team.pharos.dialer.telecom

import java.util.Locale
import team.pharos.common.PhoneNormalizer

enum class BlockMatchType {
    EXACT,
    PREFIX,
    MASK
}

data class BlockRule(
    val id: Long,
    val pattern: String,
    val matchType: BlockMatchType,
    val label: String = "",
    val isAllowlist: Boolean = false
)

data class BlockDecision(
    val blocked: Boolean,
    val matchedRule: BlockRule? = null,
    val reason: String = ""
)

object BlocklistMatcher {
    const val MAX_PATTERN_LENGTH = 64
    private const val MAX_INCOMING_LENGTH = 128

    val EMERGENCY_SHORT_CODES: Set<String> = setOf(
        "112", "911", "101", "102", "103", "104", "999", "000", "110", "119", "118"
    )

    private val HIDDEN_MARKERS = setOf(
        "private",
        "unknown",
        "restricted",
        "anonymous",
        "hidden",
        "unavailable",
        "withheld"
    )

    private val FORMATTING_CHARS = setOf(
        ' ', '\t', '(', ')', '-', '.', '/',
        '\u00A0', '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212'
    )

    fun evaluate(
        incomingNumber: String?,
        rules: List<BlockRule>,
        blockHiddenNumbers: Boolean = false
    ): BlockDecision {
        val trimmed = incomingNumber?.trim().orEmpty()
        if (isEmergencyNumber(trimmed)) {
            return BlockDecision(blocked = false, reason = "emergency")
        }
        if (isHiddenNumber(trimmed)) {
            return BlockDecision(
                blocked = blockHiddenNumbers,
                reason = if (blockHiddenNumbers) "hidden" else ""
            )
        }

        if (trimmed.length > MAX_INCOMING_LENGTH || rules.isEmpty()) {
            return BlockDecision(blocked = false)
        }

        val candidate = PreparedNumber.from(trimmed)
        val validRules = rules.filter { isValidPattern(it.pattern) }

        val allowedMatch = validRules
            .asSequence()
            .filter { it.isAllowlist }
            .firstOrNull { matchesRule(candidate, it) }
        if (allowedMatch != null) {
            return BlockDecision(
                blocked = false,
                matchedRule = allowedMatch,
                reason = "allowlist"
            )
        }

        val blockedMatch = validRules
            .asSequence()
            .filter { !it.isAllowlist }
            .firstOrNull { matchesRule(candidate, it) }
        if (blockedMatch != null) {
            return BlockDecision(
                blocked = true,
                matchedRule = blockedMatch,
                reason = "blocklist:${blockedMatch.matchType.name.lowercase(Locale.ROOT)}"
            )
        }

        return BlockDecision(blocked = false)
    }

    fun isEmergencyNumber(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_INCOMING_LENGTH) return false
        val compact = stripFormatting(trimmed)
        if (compact.isEmpty() || !compact.all(Char::isDigit)) return false
        return compact in EMERGENCY_SHORT_CODES
    }

    fun matchesEmergencyNumber(pattern: String, matchType: BlockMatchType): Boolean {
        val trimmed = pattern.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_PATTERN_LENGTH) return false
        return EMERGENCY_SHORT_CODES.any { code ->
            val candidate = PreparedNumber.from(code)
            matchesRule(
                incoming = candidate,
                rule = BlockRule(id = 0L, pattern = trimmed, matchType = matchType)
            )
        }
    }

    internal fun isValidPattern(pattern: String): Boolean {
        val trimmed = pattern.trim()
        return trimmed.isNotEmpty() && trimmed.length <= MAX_PATTERN_LENGTH
    }

    private fun isHiddenNumber(trimmed: String): Boolean =
        trimmed.isEmpty() || trimmed.lowercase(Locale.ROOT) in HIDDEN_MARKERS

    private fun matchesRule(incoming: PreparedNumber, rule: BlockRule): Boolean {
        val pattern = rule.pattern.trim()
        if (!isValidPattern(pattern)) return false
        return when (rule.matchType) {
            BlockMatchType.EXACT -> matchesExact(incoming, pattern)
            BlockMatchType.PREFIX -> matchesPrefix(incoming, pattern)
            BlockMatchType.MASK -> matchesMask(incoming, pattern)
        }
    }

    private fun matchesExact(incoming: PreparedNumber, pattern: String): Boolean {
        val patternNormalized = PhoneNormalizer.normalize(pattern)
        if (incoming.normalized != null && patternNormalized != null) {
            return incoming.normalized == patternNormalized
        }
        val patternDigits = PhoneNormalizer.searchableDigits(pattern)
        return incoming.digits.isNotEmpty() &&
            patternDigits.isNotEmpty() &&
            incoming.digits == patternDigits
    }

    private fun matchesPrefix(incoming: PreparedNumber, pattern: String): Boolean {
        val compact = stripFormatting(pattern)
        val patternNormalized = PhoneNormalizer.normalize(pattern)
        val patternDigits = PhoneNormalizer.searchableDigits(pattern)
        if (patternDigits.isEmpty()) return false

        if (patternNormalized != null && incoming.normalized != null) {
            if (incoming.normalized.startsWith(patternNormalized)) return true
        }

        if (compact.startsWith('+') && incoming.normalized != null) {
            if (incoming.normalized.startsWith("+$patternDigits")) return true
        }

        if (incoming.digits.startsWith(patternDigits)) return true

        if (incoming.normalizedDigits != null && incoming.normalizedDigits.startsWith(patternDigits)) {
            return true
        }

        if (isRuTrunkPrefixCandidate(compact, patternDigits) && incoming.normalized != null) {
            val ruNormalizedPrefix = "+7${patternDigits.drop(1)}"
            if (incoming.normalized.startsWith(ruNormalizedPrefix)) return true
        }

        return false
    }

    private fun matchesMask(incoming: PreparedNumber, pattern: String): Boolean {
        if (wildcardMatches(incoming.raw, pattern)) return true

        val compactPattern = stripFormatting(pattern)
        if (compactPattern.isEmpty()) return false

        if (incoming.normalized != null && wildcardMatches(incoming.normalized, compactPattern)) {
            return true
        }

        if (!compactPattern.startsWith('+')) {
            if (incoming.digits.isNotEmpty() && wildcardMatches(incoming.digits, compactPattern)) {
                return true
            }
            if (incoming.normalizedDigits != null && wildcardMatches(incoming.normalizedDigits, compactPattern)) {
                return true
            }
            if (isRuTrunkMaskCandidate(compactPattern) && incoming.normalized != null) {
                val ruPattern = "+7${compactPattern.drop(1)}"
                if (wildcardMatches(incoming.normalized, ruPattern)) return true
            }
        }

        return false
    }

    private fun isRuTrunkPrefixCandidate(compact: String, digits: String): Boolean =
        !compact.startsWith('+') &&
            digits.length in 2..11 &&
            digits.startsWith('8') &&
            !digits.startsWith("810")

    private fun isRuTrunkMaskCandidate(compactPattern: String): Boolean =
        compactPattern.length >= 2 &&
            compactPattern.startsWith('8') &&
            !compactPattern.startsWith("810") &&
            compactPattern.all { it.isDigit() || it == '*' || it == '?' }

    private fun stripFormatting(value: String): String =
        buildString(value.length) {
            for (ch in value) {
                if (ch !in FORMATTING_CHARS) append(ch)
            }
        }

    private fun collapseWildcards(pattern: String): String =
        buildString(pattern.length) {
            var prevStar = false
            for (ch in pattern) {
                if (ch == '*') {
                    if (!prevStar) {
                        append(ch)
                        prevStar = true
                    }
                } else {
                    append(ch)
                    prevStar = false
                }
            }
        }

    /**
     * Iterative anchored wildcard matcher supporting '*' (any sequence) and '?' (single char).
     * All other characters are compared literally to avoid regex injection and ReDoS.
     */
    private fun wildcardMatches(text: String, rawPattern: String): Boolean {
        val pattern = collapseWildcards(rawPattern)
        var textIndex = 0
        var patternIndex = 0
        var starIndex = -1
        var matchIndex = 0

        while (textIndex < text.length) {
            when {
                patternIndex < pattern.length &&
                    (pattern[patternIndex] == '?' ||
                        pattern[patternIndex].equals(text[textIndex], ignoreCase = true)) -> {
                    textIndex++
                    patternIndex++
                }
                patternIndex < pattern.length && pattern[patternIndex] == '*' -> {
                    starIndex = patternIndex
                    matchIndex = textIndex
                    patternIndex++
                }
                starIndex != -1 -> {
                    patternIndex = starIndex + 1
                    matchIndex++
                    textIndex = matchIndex
                }
                else -> return false
            }
        }

        while (patternIndex < pattern.length && pattern[patternIndex] == '*') {
            patternIndex++
        }
        return patternIndex == pattern.length
    }

    private data class PreparedNumber(
        val raw: String,
        val normalized: String?,
        val digits: String,
        val normalizedDigits: String?
    ) {
        companion object {
            fun from(trimmed: String): PreparedNumber {
                val normalized = PhoneNormalizer.normalize(trimmed)
                return PreparedNumber(
                    raw = trimmed,
                    normalized = normalized,
                    digits = PhoneNormalizer.searchableDigits(trimmed),
                    normalizedDigits = normalized?.removePrefix("+")
                )
            }
        }
    }
}
