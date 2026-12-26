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
        pattern = """(?i)https?://[^\s<>"']+""",
    )

    private val BARE_SHORTENER_REGEX = Regex(
        pattern = """(?i)(?:^|[\s(\[,;:])((?:www\.)?(?:bit\.ly|tinyurl\.com|t\.co|clck\.ru|vk\.cc|goo\.gl|is\.gd|rb\.gy|cutt\.ly)(?:/[^\s<>"']*)?)""",
    )

    private val ALWAYS_TRIM_TRAILING: Set<Char> = setOf('.', ',', ';', ':', '!', '?')

    fun inspect(text: String): List<InspectedLink> {
        if (text.isEmpty()) return emptyList()
        val bounded = if (text.length > MAX_INPUT_LENGTH) text.substring(0, MAX_INPUT_LENGTH) else text
        val extracted = LinkedHashSet<String>()

        for (match in SCHEME_URL_REGEX.findAll(bounded)) {
            val cleaned = trimTrailingPunctuation(match.value)
            if (cleaned.length > 7) {
                extracted.add(cleaned)
            }
        }

        for (match in BARE_SHORTENER_REGEX.findAll(bounded)) {
            val group = match.groups[1] ?: continue
            val start = group.range.first
            // Avoid double-matching the host segment inside an already captured http(s):// URL.
            if (start >= 3 && bounded.substring(start - 3, start) == "://") continue
            val cleaned = trimTrailingPunctuation(group.value)
            if (cleaned.isNotEmpty() && extracted.none { it.contains(cleaned, ignoreCase = true) }) {
                extracted.add(cleaned)
            }
        }

        return extracted.map(::inspectSingleUrl)
    }

    private fun inspectSingleUrl(url: String): InspectedLink {
        val schemeSeparator = url.indexOf("://")
        val hasScheme = schemeSeparator >= 0
        val scheme = if (hasScheme) url.substring(0, schemeSeparator).lowercase(Locale.ROOT) else ""
        val afterScheme = if (hasScheme) url.substring(schemeSeparator + 3) else url

        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#'))
        val authority = if (authorityEnd >= 0) afterScheme.substring(0, authorityEnd) else afterScheme

        val hasUserinfo = '@' in authority
        val hostAndPort = if (hasUserinfo) authority.substringAfterLast('@') else authority
        val host = extractHost(hostAndPort).lowercase(Locale.ROOT).trimEnd('.')

        val flags = LinkedHashSet<LinkWarningFlag>()
        if (scheme == "http") {
            flags.add(LinkWarningFlag.HTTP_INSECURE)
        }
        if (hasUserinfo) {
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
        if (hasMixedScriptLabel(host)) {
            flags.add(LinkWarningFlag.MIXED_SCRIPT)
        }

        val immutableFlags = flags.toSet()
        return InspectedLink(
            url = url,
            host = host,
            flags = immutableFlags,
            isSuspicious = immutableFlags.isNotEmpty(),
        )
    }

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
        if (parts.size != 4) return false
        return parts.all { octet ->
            if (octet.isEmpty() || octet.length > 3) return@all false
            if (!octet.all(Char::isDigit)) return@all false
            val value = octet.toIntOrNull() ?: return@all false
            value in 0..255
        }
    }

    private fun isIpv6Literal(host: String): Boolean {
        if (host.count { it == ':' } < 2) return false
        return host.all { ch ->
            ch == ':' || ch == '.' || ch in '0'..'9' || ch in 'a'..'f'
        }
    }

    private fun isShortenerHost(host: String): Boolean {
        val canonical = host.removePrefix("www.")
        return canonical in SHORTENER_HOSTS
    }

    private fun hasMixedScriptLabel(host: String): Boolean {
        if (host.isEmpty()) return false
        for (label in host.split('.')) {
            var hasLatin = false
            var hasCyrillic = false
            for (ch in label) {
                if (isLatinLetter(ch)) hasLatin = true
                if (isCyrillicLetter(ch)) hasCyrillic = true
                if (hasLatin && hasCyrillic) return true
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

    private fun trimTrailingPunctuation(raw: String): String {
        var end = raw.length
        while (end > 0) {
            val ch = raw[end - 1]
            val current = raw.substring(0, end)
            val shouldTrim = when (ch) {
                in ALWAYS_TRIM_TRAILING -> true
                ')' -> current.count { it == ')' } > current.count { it == '(' }
                ']' -> current.count { it == ']' } > current.count { it == '[' }
                '}' -> current.count { it == '}' } > current.count { it == '{' }
                else -> false
            }
            if (!shouldTrim) break
            end--
        }
        return raw.substring(0, end)
    }
}
