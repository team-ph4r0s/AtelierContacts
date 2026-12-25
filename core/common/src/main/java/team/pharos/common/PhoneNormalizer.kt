package team.pharos.common

import java.util.regex.Pattern

object PhoneNormalizer {
    private const val MIN_E164_DIGITS = 7
    private const val MAX_E164_DIGITS = 15
    private const val MIN_SHORT_CODE_DIGITS = 2
    private const val MAX_SHORT_CODE_DIGITS = 6

    private val RU_KZ_REGIONS = setOf("RU", "KZ")
    private val NANP_REGIONS = setOf("US", "CA")
    private val RU_KZ_NSN_PREFIXES = setOf('3', '4', '6', '7', '8', '9')
    private val BY_NSN_PREFIXES = setOf('1', '2', '3', '4')
    private val DE_TWO_DIGIT_AREA_CODES = setOf("30", "40", "69", "89")

    private val ALLOWED_BASE_PUNCTUATION = setOf(
        '+', '(', ')', '-', '.', '/',
        '\u00A0', '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212'
    )

    private data class RegionRule(
        val countryCode: String,
        val trunkPrefix: String?,
        val nsnRange: IntRange
    )

    private val EU_RULES: Map<String, RegionRule> = mapOf(
        "GB" to RegionRule(countryCode = "44", trunkPrefix = "0", nsnRange = 9..10),
        "UK" to RegionRule(countryCode = "44", trunkPrefix = "0", nsnRange = 9..10),
        "DE" to RegionRule(countryCode = "49", trunkPrefix = "0", nsnRange = 6..12),
        "FR" to RegionRule(countryCode = "33", trunkPrefix = "0", nsnRange = 9..9),
        "IT" to RegionRule(countryCode = "39", trunkPrefix = null, nsnRange = 6..11),
        "ES" to RegionRule(countryCode = "34", trunkPrefix = null, nsnRange = 9..9),
        "PL" to RegionRule(countryCode = "48", trunkPrefix = null, nsnRange = 9..9),
        "NL" to RegionRule(countryCode = "31", trunkPrefix = "0", nsnRange = 9..9),
        "CH" to RegionRule(countryCode = "41", trunkPrefix = "0", nsnRange = 9..9),
        "AT" to RegionRule(countryCode = "43", trunkPrefix = "0", nsnRange = 6..13),
        "SE" to RegionRule(countryCode = "46", trunkPrefix = "0", nsnRange = 7..10),
        "NO" to RegionRule(countryCode = "47", trunkPrefix = null, nsnRange = 8..8),
        "FI" to RegionRule(countryCode = "358", trunkPrefix = "0", nsnRange = 6..10)
    )

    private val KNOWN_COUNTRY_CODES: List<String> = listOf(
        "358", "375", "380",
        "31", "33", "34", "39", "41", "43", "44", "46", "47", "48", "49",
        "1", "7"
    )

    private val EXTENSION_PATTERN: Pattern = Pattern.compile(
        """(?:\s*\(\s*(?:ext\.?|extension|доб\.?)\s*[=:]?\s*([0-9]+)\s*\)|(?:\s*(?:ext\.?|extension|доб\.?|(?<=[\d\s])x)\s*[=:]?\s*|[;,]{1,}\s*(?:(?:ext\.?|postd|доб\.?)\s*[=:]?\s*)?|\s*#\s*)([0-9]+))\s*$""",
        Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
    )

    fun normalize(raw: String, defaultRegion: String = "RU"): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || isUssdOrMmiCode(trimmed)) return null

        val base = stripExtension(trimmed)
        if (!isValidBaseSyntax(base)) return null

        val digits = base.filter(Char::isDigit)
        if (digits.length !in MIN_E164_DIGITS..MAX_E164_DIGITS) return null

        if (base.trimStart().startsWith('+')) {
            return if (digits.startsWith('0')) null else "+$digits"
        }

        val region = defaultRegion.trim().uppercase()
        normalizeInternationalPrefix(digits, region)?.let { return it }

        val regional = when {
            region in RU_KZ_REGIONS -> normalizeRuKz(digits)
            region == "BY" -> normalizeBy(digits)
            region == "UA" -> normalizeUa(digits)
            region in NANP_REGIONS -> normalizeNanp(digits)
            region in EU_RULES -> normalizeEu(digits, EU_RULES.getValue(region))
            else -> null
        }
        return regional ?: if (!digits.startsWith('0')) "+$digits" else null
    }

    fun suffix10(raw: String): String? = normalize(raw)?.takeLast(10)

    fun searchableDigits(raw: String): String = raw.filter(Char::isDigit)

    fun stripExtension(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || isUssdOrMmiCode(trimmed)) return trimmed
        val match = matchExtension(trimmed) ?: return trimmed
        return trimmed.substring(0, match.start).trimEnd()
    }

    fun extractExtension(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || isUssdOrMmiCode(trimmed)) return null
        return matchExtension(trimmed)?.extension
    }

    fun isShortOrServiceCode(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (isUssdOrMmiCode(trimmed)) return true
        if (trimmed.startsWith('+')) return false

        val base = stripExtension(trimmed)
        if (!isValidBaseSyntax(base)) return false
        val digits = base.filter(Char::isDigit)
        return digits.length in MIN_SHORT_CODE_DIGITS..MAX_SHORT_CODE_DIGITS
    }

    fun canonicalDialString(raw: String, defaultRegion: String = "RU"): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (isUssdOrMmiCode(trimmed)) return trimmed.filterNot { it.isWhitespace() || it == '\u00A0' }

        val base = stripExtension(trimmed)
        if (isShortOrServiceCode(trimmed)) return base.filter(Char::isDigit)

        val normalized = normalize(trimmed, defaultRegion)
        if (normalized != null) {
            val extension = extractExtension(trimmed)
            return if (extension != null) "$normalized,$extension" else normalized
        }

        val digits = base.filter(Char::isDigit)
        return if (digits.isNotEmpty()) trimmed else ""
    }

    fun canonicalComparisonKey(raw: String, defaultRegion: String = "RU"): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || isUssdOrMmiCode(trimmed)) return null
        normalize(trimmed, defaultRegion)?.let { return it }

        val base = stripExtension(trimmed)
        if (!isValidBaseSyntax(base)) return null
        val digits = base.filter(Char::isDigit)
        return if (digits.length >= 10) digits.takeLast(10) else null
    }

    fun format(raw: String, defaultRegion: String = "RU"): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (isShortOrServiceCode(trimmed)) return trimmed

        val normalized = normalize(trimmed, defaultRegion) ?: return trimmed
        val formatted = formatE164(normalized)
        val extension = extractExtension(trimmed)
        return if (extension != null) "$formatted ext. $extension" else formatted
    }

    private data class ExtensionMatch(val start: Int, val extension: String)

    private fun matchExtension(trimmed: String): ExtensionMatch? {
        val matcher = EXTENSION_PATTERN.matcher(trimmed)
        if (!matcher.find()) return null
        val prefix = trimmed.substring(0, matcher.start())
        if (prefix.count(Char::isDigit) < MIN_SHORT_CODE_DIGITS) return null
        val ext = matcher.group(1) ?: matcher.group(2) ?: return null
        return ExtensionMatch(start = matcher.start(), extension = ext)
    }

    private fun isUssdOrMmiCode(trimmed: String): Boolean {
        if (trimmed.startsWith('*') || trimmed.startsWith('#')) return true
        if (trimmed.contains('*')) return true
        return trimmed.endsWith('#') && !trimmed.startsWith('+')
    }

    private fun isValidBaseSyntax(base: String): Boolean {
        if (base.isEmpty()) return false
        val trimmedStart = base.trimStart()
        val plusCount = base.count { it == '+' }
        if (plusCount > 1 || (plusCount == 1 && !trimmedStart.startsWith('+'))) return false
        return base.all { it.isDigit() || it.isWhitespace() || it in ALLOWED_BASE_PUNCTUATION }
    }

    private fun normalizeInternationalPrefix(digits: String, region: String): String? {
        if (digits.startsWith("00") && digits.length >= 9) {
            val rest = digits.drop(2)
            return if (rest.length in MIN_E164_DIGITS..MAX_E164_DIGITS && !rest.startsWith('0')) "+$rest" else null
        }
        if (region in RU_KZ_REGIONS && digits.startsWith("810") && digits.length >= 12) {
            val rest = digits.drop(3)
            return if (rest.length in MIN_E164_DIGITS..MAX_E164_DIGITS && !rest.startsWith('0')) "+$rest" else null
        }
        return null
    }

    private fun normalizeRuKz(digits: String): String? = when {
        digits.length == 11 && digits.startsWith('8') -> "+7${digits.drop(1)}"
        digits.length == 11 && digits.startsWith('7') -> "+$digits"
        digits.length == 10 && digits.first() in RU_KZ_NSN_PREFIXES -> "+7$digits"
        else -> null
    }

    private fun normalizeBy(digits: String): String? = when {
        digits.length == 11 && digits.startsWith("80") -> "+375${digits.drop(2)}"
        digits.length == 12 && digits.startsWith("375") -> "+$digits"
        digits.length == 9 && digits.first() in BY_NSN_PREFIXES -> "+375$digits"
        else -> null
    }

    private fun normalizeUa(digits: String): String? = when {
        digits.length == 10 && digits.startsWith('0') -> "+380${digits.drop(1)}"
        digits.length == 12 && digits.startsWith("380") -> "+$digits"
        digits.length == 9 && digits.first() in '3'..'9' -> "+380$digits"
        else -> null
    }

    private fun normalizeNanp(digits: String): String? = when {
        digits.length == 11 && digits.startsWith('1') -> "+$digits"
        digits.length == 10 && digits.first() in '2'..'9' -> "+1$digits"
        else -> null
    }

    private fun normalizeEu(digits: String, rule: RegionRule): String? {
        if (digits.startsWith(rule.countryCode)) {
            val nsn = digits.drop(rule.countryCode.length)
            if (nsn.length in rule.nsnRange) return "+$digits"
        }
        val trunk = rule.trunkPrefix
        if (trunk != null && digits.startsWith(trunk)) {
            val nsn = digits.drop(trunk.length)
            if (nsn.length in rule.nsnRange && !nsn.startsWith('0')) return "+${rule.countryCode}$nsn"
        }
        if (digits.length in rule.nsnRange && (trunk == null || !digits.startsWith('0'))) {
            return "+${rule.countryCode}$digits"
        }
        return null
    }

    private fun formatE164(e164: String): String {
        val digits = e164.drop(1)
        val cc = KNOWN_COUNTRY_CODES.firstOrNull { digits.startsWith(it) }
            ?: return "+${groupBySize(digits, 3)}"
        val nsn = digits.drop(cc.length)
        return when (cc) {
            "7" -> if (nsn.length == 10) {
                "+7 (${nsn.substring(0, 3)}) ${nsn.substring(3, 6)}-${nsn.substring(6, 8)}-${nsn.substring(8, 10)}"
            } else {
                "+7 ${groupBySize(nsn, 3)}"
            }
            "1" -> if (nsn.length == 10) {
                "+1 (${nsn.substring(0, 3)}) ${nsn.substring(3, 6)}-${nsn.substring(6, 10)}"
            } else {
                "+1 ${groupBySize(nsn, 3)}"
            }
            "375", "380" -> if (nsn.length == 9) {
                "+$cc (${nsn.substring(0, 2)}) ${nsn.substring(2, 5)}-${nsn.substring(5, 7)}-${nsn.substring(7, 9)}"
            } else {
                "+$cc ${groupBySize(nsn, 3)}"
            }
            "44" -> formatUk(nsn)
            "49" -> formatDe(nsn)
            "33" -> if (nsn.length == 9) {
                "+33 ${nsn.substring(0, 1)} ${nsn.substring(1, 3)} ${nsn.substring(3, 5)} ${nsn.substring(5, 7)} ${nsn.substring(7, 9)}"
            } else {
                "+33 ${groupBySize(nsn, 2)}"
            }
            "34", "48" -> if (nsn.length == 9) {
                "+$cc ${groupBySize(nsn, 3)}"
            } else {
                "+$cc ${groupBySize(nsn, 3)}"
            }
            "41" -> if (nsn.length == 9) {
                "+41 ${nsn.substring(0, 2)} ${nsn.substring(2, 5)} ${nsn.substring(5, 7)} ${nsn.substring(7, 9)}"
            } else {
                "+41 ${groupBySize(nsn, 3)}"
            }
            "47" -> if (nsn.length == 8) {
                "+47 ${groupBySize(nsn, 2)}"
            } else {
                "+47 ${groupBySize(nsn, 2)}"
            }
            else -> "+$cc ${groupBySize(nsn, 3)}"
        }
    }

    private fun formatUk(nsn: String): String = when {
        nsn.length == 10 && nsn.startsWith("20") ->
            "+44 20 ${nsn.substring(2, 6)} ${nsn.substring(6, 10)}"
        nsn.length == 10 && nsn.startsWith("7") ->
            "+44 ${nsn.substring(0, 4)} ${nsn.substring(4, 10)}"
        nsn.length == 10 ->
            "+44 ${nsn.substring(0, 2)} ${nsn.substring(2, 6)} ${nsn.substring(6, 10)}"
        else -> "+44 ${groupBySize(nsn, 3)}"
    }

    private fun formatDe(nsn: String): String = when {
        nsn.length >= 6 && DE_TWO_DIGIT_AREA_CODES.any { nsn.startsWith(it) } ->
            "+49 ${nsn.substring(0, 2)} ${nsn.substring(2)}"
        nsn.length >= 10 && nsn.startsWith("1") ->
            "+49 ${nsn.substring(0, 3)} ${nsn.substring(3)}"
        else -> "+49 ${groupBySize(nsn, 3)}"
    }

    private fun groupBySize(digits: String, size: Int): String =
        digits.chunked(size).joinToString(" ")
}
