package team.pharos.messages.core

import java.util.Locale

/**
 * Pure-Kotlin, strictly offline URL safety inspector for SMS bodies.
 *
 * Performs zero network calls, zero DNS lookups, and zero prefetching.
 */
object LinkSafetyInspector {
    private const val MAX_INPUT_LENGTH = 8192

    private val SHORTENER_HOSTS: Set<String> = setOf(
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

    private val SCHEME_URL_REGEX = Regex(
        pattern = """(?i)(?:https?|ftp)://[^\s<>"']+""",
    )

    private val DANGEROUS_SCHEME_REGEX = Regex(
        pattern = """(?i)(?<![a-zA-Z0-9_.-])(?:javascript|data|intent|file|content|vbscript):[^\s<>"']+""",
    )

    private val BARE_SHORTENER_REGEX = Regex(
        pattern = """(?i)(?:^|[\s(\[,;:])((?:www\.)?(?:bit\.ly|tinyurl\.com|t\.co|clck\.ru|vk\.cc|goo\.gl|is\.gd|rb\.gy|cutt\.ly)(?:/[^\s<>"']*)?)""",
    )

    private val ALWAYS_TRIM_TRAILING: Set<Char> = setOf('.', ',', ';', ':', '!', '?')

    private val CYRILLIC_LATIN_CONFUSABLES: Set<Char> = setOf(
        'а', 'е', 'о', 'р', 'с', 'у', 'х', 'і', 'ї', 'ј', 'ѕ', 'һ', 'ѵ', 'ԝ', 'ӏ', 'к', 'м', 'т', 'в', 'н',
        'А', 'Е', 'О', 'Р', 'С', 'У', 'Х', 'І', 'Ї', 'Ј', 'Ѕ', 'Һ', 'Ѵ', 'Ԝ', 'Ӏ', 'К', 'М', 'Т', 'В', 'Н',
        '\u0430', '\u0435', '\u043E', '\u0440', '\u0441', '\u0443', '\u0445',
        '\u0456', '\u0458', '\u0455', '\u04BB', '\u04CF', '\u04C0', '\u0501', '\u0475', '\u0461', '\u051D',
    )

    fun inspect(text: String): List<InspectedLink> {
        if (text.isEmpty()) return emptyList()
        val bounded = if (text.length > MAX_INPUT_LENGTH) text.substring(0, MAX_INPUT_LENGTH) else text
        val extracted = LinkedHashSet<String>()
        val schemeSpans = ArrayList<IntRange>()

        for (match in SCHEME_URL_REGEX.findAll(bounded)) {
            val cleaned = trimTrailingPunctuation(match.value)
            if (cleaned.length > 6) {
                extracted.add(cleaned)
                schemeSpans.add(match.range.first until (match.range.first + cleaned.length))
            }
        }

        for (match in DANGEROUS_SCHEME_REGEX.findAll(bounded)) {
            val start = match.range.first
            if (schemeSpans.any { start in it }) continue
            val cleaned = trimTrailingPunctuation(match.value)
            if (cleaned.isNotEmpty()) {
                extracted.add(cleaned)
                schemeSpans.add(start until (start + cleaned.length))
            }
        }

        for (match in BARE_SHORTENER_REGEX.findAll(bounded)) {
            val group = match.groups[1] ?: continue
            val range = group.range
            if (schemeSpans.any { range.first <= it.last && range.last >= it.first }) continue
            val cleaned = trimTrailingPunctuation(group.value)
            if (cleaned.isNotEmpty()) {
                extracted.add(cleaned)
            }
        }

        return extracted.map(::inspectSingleUrl)
    }

    private fun inspectSingleUrl(rawUrl: String): InspectedLink {
        val normalizedMeta = normalizeForInspection(rawUrl)
        val url = normalizedMeta.normalized
        val schemeSeparator = url.indexOf("://")
        val hasSlashScheme = schemeSeparator >= 0

        val colonIdx = url.indexOf(':')
        val scheme = when {
            hasSlashScheme -> url.substring(0, schemeSeparator).lowercase(Locale.ROOT)
            colonIdx > 0 -> {
                val candidate = url.substring(0, colonIdx).lowercase(Locale.ROOT)
                if (candidate in DANGEROUS_SCHEMES) candidate else ""
            }
            else -> ""
        }

        val flags = LinkedHashSet<LinkWarningFlag>()
        if (scheme in DANGEROUS_SCHEMES) {
            flags.add(LinkWarningFlag.DANGEROUS_SCHEME)
            return InspectedLink(
                url = rawUrl,
                host = scheme,
                flags = flags.toSet(),
                isSuspicious = true,
            )
        }

        val afterScheme = if (hasSlashScheme) url.substring(schemeSeparator + 3) else url
        val prePathEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val prePath = if (prePathEnd >= 0) afterScheme.substring(0, prePathEnd) else afterScheme
        val hasBackslashConfusion = '\\' in prePath

        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '\\', '?', '#'))
        val authority = if (authorityEnd >= 0) afterScheme.substring(0, authorityEnd) else afterScheme

        val hasUserinfo = '@' in authority
        val hostAndPort = if (hasUserinfo) authority.substringAfterLast('@') else authority
        val host = extractHost(hostAndPort).lowercase(Locale.ROOT).trimEnd('.')

        if (scheme == "http") {
            flags.add(LinkWarningFlag.HTTP_INSECURE)
        }
        if (hasUserinfo || hasBackslashConfusion) {
            flags.add(LinkWarningFlag.USERINFO_SPOOF)
        }
        if (hasPunycodeLabel(host)) {
            flags.add(LinkWarningFlag.PUNYCODE)
        }
        if (isIpLiteral(host)) {
            flags.add(LinkWarningFlag.IP_HOST)
        }
        if (isShortenerHost(host)) {
            flags.add(LinkWarningFlag.SHORTENER)
        }
        if (normalizedMeta.hadConfusableOrInvisible || hasMixedScriptLabel(host)) {
            flags.add(LinkWarningFlag.MIXED_SCRIPT)
        }

        val immutableFlags = flags.toSet()
        return InspectedLink(
            url = rawUrl,
            host = host,
            flags = immutableFlags,
            isSuspicious = immutableFlags.isNotEmpty(),
        )
    }

    private data class NormalizedInspectionInput(
        val normalized: String,
        val hadConfusableOrInvisible: Boolean,
    )

    private fun normalizeForInspection(raw: String): NormalizedInspectionInput {
        var flagged = false
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                isInvisibleOrBidiChar(ch) -> flagged = true
                ch == '\u3002' || ch == '\uFF0E' || ch == '\uFF61' -> {
                    flagged = true
                    sb.append('.')
                }
                ch in '\uFF01'..'\uFF5E' -> {
                    flagged = true
                    sb.append((ch.code - 0xFEE0).toChar())
                }
                else -> sb.append(ch)
            }
        }
        return NormalizedInspectionInput(sb.toString(), flagged)
    }

    private fun isInvisibleOrBidiChar(ch: Char): Boolean =
        ch in '\u200B'..'\u200F' ||
            ch == '\u061C' ||
            ch in '\u202A'..'\u202E' ||
            ch in '\u2066'..'\u2069' ||
            ch == '\uFEFF'

    private fun extractHost(hostAndPort: String): String {
        if (hostAndPort.startsWith('[')) {
            val closingBracket = hostAndPort.indexOf(']')
            if (closingBracket > 1) {
                return hostAndPort.substring(1, closingBracket)
            }
        }
        val colonCount = hostAndPort.count { it == ':' }
        if (colonCount == 1) {
            return hostAndPort.substringBefore(':')
        }
        return hostAndPort
    }

    private fun hasPunycodeLabel(host: String): Boolean {
        if (host.isEmpty()) return false
        return host.split('.').any { label -> label.startsWith("xn--") }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.isEmpty()) return false
        return isIpv4Literal(host) || isIpv6Literal(host)
    }

    private fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.isEmpty() || parts.size > 4) return false
        val parsed = ArrayList<Long>(parts.size)
        for (part in parts) {
            val value = parseIpv4Component(part) ?: return false
            parsed.add(value)
        }
        for (i in 0 until parsed.lastIndex) {
            if (parsed[i] !in 0L..255L) return false
        }
        val remainingBytes = 5 - parsed.size
        val maxLast = (1L shl (8 * remainingBytes)) - 1L
        return parsed.last() in 0L..maxLast
    }

    private fun parseIpv4Component(part: String): Long? {
        if (part.isEmpty()) return null
        if (part.startsWith("0x", ignoreCase = true)) {
            val hex = part.substring(2)
            if (hex.isEmpty() || hex.length > 8) return null
            if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            return hex.toLongOrNull(16)
        }
        if (part.length > 1 && part.startsWith('0')) {
            if (part.length > 12) return null
            if (!part.all { it in '0'..'7' }) return null
            return part.toLongOrNull(8)
        }
        if (part.length > 10 || !part.all(Char::isDigit)) return null
        return part.toLongOrNull(10)
    }

    private fun isIpv6Literal(host: String): Boolean {
        val withoutZone = host.substringBefore('%')
        if (withoutZone.count { it == ':' } < 2) return false
        return withoutZone.all { ch ->
            ch == ':' || ch == '.' || ch in '0'..'9' || ch in 'a'..'f'
        }
    }

    private fun isShortenerHost(host: String): Boolean {
        val canonical = host.removePrefix("www.")
        return canonical in SHORTENER_HOSTS
    }

    private fun hasMixedScriptLabel(host: String): Boolean {
        if (host.isEmpty()) return false
        val labels = host.split('.')
        val tld = labels.lastOrNull().orEmpty()
        val hasAsciiLatinTld = labels.size >= 2 && tld.isNotEmpty() && tld.all { it in 'a'..'z' }
        for ((index, label) in labels.withIndex()) {
            var hasLatin = false
            var hasCyrillic = false
            var hasOtherConfusableScript = false
            var allCyrillicConfusable = true
            var letterCount = 0
            for (ch in label) {
                if (ch.isLetter()) letterCount++
                when {
                    isLatinLetter(ch) -> hasLatin = true
                    isCyrillicLetter(ch) -> {
                        hasCyrillic = true
                        if (ch !in CYRILLIC_LATIN_CONFUSABLES) {
                            allCyrillicConfusable = false
                        }
                    }
                    isOtherConfusableScript(ch) -> hasOtherConfusableScript = true
                }
            }
            val scriptCount = (if (hasLatin) 1 else 0) +
                (if (hasCyrillic) 1 else 0) +
                (if (hasOtherConfusableScript) 1 else 0)
            if (scriptCount >= 2) return true
            if (hasAsciiLatinTld && index < labels.lastIndex && letterCount > 0) {
                if (hasOtherConfusableScript) return true
                if (hasCyrillic && allCyrillicConfusable) return true
            }
        }
        return false
    }

    private fun isLatinLetter(ch: Char): Boolean =
        ch in 'a'..'z' || ch in 'A'..'Z' || ch in '\u00C0'..'\u024F'

    private fun isCyrillicLetter(ch: Char): Boolean =
        ch in '\u0400'..'\u04FF' ||
            ch in '\u0500'..'\u052F' ||
            ch in '\u2DE0'..'\u2DFF' ||
            ch in '\uA640'..'\uA69F'

    private fun isOtherConfusableScript(ch: Char): Boolean =
        ch in '\u0370'..'\u03FF' || // Greek
            ch in '\u0530'..'\u058F' || // Armenian
            ch in '\u13A0'..'\u13FF' // Cherokee

    private fun trimTrailingPunctuation(raw: String): String {
        var openParen = 0
        var closeParen = 0
        var openBracket = 0
        var closeBracket = 0
        var openBrace = 0
        var closeBrace = 0
        for (ch in raw) {
            when (ch) {
                '(' -> openParen++
                ')' -> closeParen++
                '[' -> openBracket++
                ']' -> closeBracket++
                '{' -> openBrace++
                '}' -> closeBrace++
            }
        }
        var end = raw.length
        while (end > 0) {
            val ch = raw[end - 1]
            val shouldTrim = when (ch) {
                in ALWAYS_TRIM_TRAILING -> true
                ')' -> if (closeParen > openParen) {
                    closeParen--
                    true
                } else false
                ']' -> if (closeBracket > openBracket) {
                    closeBracket--
                    true
                } else false
                '}' -> if (closeBrace > openBrace) {
                    closeBrace--
                    true
                } else false
                else -> false
            }
            if (!shouldTrim) break
            end--
        }
        return raw.substring(0, end)
    }

    private val DANGEROUS_SCHEMES: Set<String> = setOf(
        "javascript",
        "data",
        "intent",
        "file",
        "content",
        "vbscript",
        "ftp",
    )
}
