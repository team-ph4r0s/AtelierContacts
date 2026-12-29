package team.pharos.interop

import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

const val UNIFIED_SCHEME = "pharos"
const val MAX_URI_LENGTH = 512
const val MAX_PARAM_LENGTH = 256

sealed interface PharosDeepLink {
    val app: PharosSuiteApp

    data class OpenContact(val contactLookupOrId: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.CONTACTS
    }

    data class CreateContact(val phone: String? = null, val name: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.CONTACTS
    }

    data class DialNumber(val phone: String) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.DIALER
    }

    data class OpenRecordings(val filterPhone: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.DIALER
    }

    data class OpenCalendarDate(val epochDay: Long? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.CALENDAR
    }

    data class CreateCalendarEvent(val title: String? = null, val epochDay: Long? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.CALENDAR
    }

    data class OpenNote(val noteUid: String? = null, val title: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.NOTES
    }

    data class CreateNote(
        val title: String? = null,
        val body: String? = null,
        val tags: String? = null,
        val label: String? = null,
        val contactRef: String? = null
    ) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.NOTES
    }

    data class OpenClockTab(val tab: String = "alarms") : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.CLOCK
    }

    data class OpenFilesPath(val relativePath: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.FILES
    }

    data class OpenSmsThread(val phoneOrThreadId: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.MESSAGES
    }

    data class ComposeSms(val phone: String? = null, val body: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.MESSAGES
    }

    data class OpenSuiteApp(val appId: String? = null) : PharosDeepLink {
        override val app: PharosSuiteApp = PharosSuiteApps.SUITE
    }
}

data class DeepLinkEvent<out T : PharosDeepLink>(
    val id: Long,
    val link: T
) {
    companion object {
        private val seq = AtomicLong(0L)

        fun <T : PharosDeepLink> next(link: T): DeepLinkEvent<T> =
            DeepLinkEvent(seq.incrementAndGet(), link)
    }
}

object PharosDeepLinkParser {
    private const val UTF8 = "UTF-8"
    private const val SCHEME_SEPARATOR = "://"
    private const val APP_SCHEME_PREFIX = "pharos-"
    private const val DEFAULT_CLOCK_TAB = "alarms"
    private const val MAX_PATH_SEGMENT_LENGTH = 120
    private const val MAX_QUERY_PARAMS = 32
    private val SUITE_APP_ID_REGEX = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
    private val WINDOWS_RESERVED_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    private data class ResolvedRoute(
        val app: PharosSuiteApp,
        val action: String,
        val pathArg: String? = null
    )

    fun toUnifiedUri(link: PharosDeepLink): String {
        val (path, query) = encodeTarget(link, forAppUri = false)
        val uri = "$UNIFIED_SCHEME://${link.app.id}/$path$query"
        require(uri.length <= MAX_URI_LENGTH) {
            "Deep link URI exceeds max length $MAX_URI_LENGTH"
        }
        return uri
    }

    fun toAppUri(link: PharosDeepLink): String {
        val (path, query) = encodeTarget(link, forAppUri = true)
        val uri = "${link.app.deepLinkScheme}://$path$query"
        require(uri.length <= MAX_URI_LENGTH) {
            "Deep link URI exceeds max length $MAX_URI_LENGTH"
        }
        return uri
    }

    fun parse(rawUri: String?): PharosDeepLink? {
        if (rawUri.isNullOrBlank() || rawUri.length > MAX_URI_LENGTH) return null
        if (hasControlChars(rawUri) || hasLoneSurrogate(rawUri) || rawUri.contains('#')) return null

        val schemeSepIdx = rawUri.indexOf(SCHEME_SEPARATOR)
        if (schemeSepIdx <= 0) return null

        val rawScheme = rawUri.substring(0, schemeSepIdx)
        if (!isAsciiScheme(rawScheme)) return null
        val scheme = rawScheme.lowercase(Locale.ROOT)
        val remainder = rawUri.substring(schemeSepIdx + SCHEME_SEPARATOR.length)
        val querySepIdx = remainder.indexOf('?')
        val authorityAndPath = if (querySepIdx >= 0) remainder.substring(0, querySepIdx) else remainder
        val rawQuery = if (querySepIdx >= 0) remainder.substring(querySepIdx + 1) else null

        val route = resolveRoute(scheme, authorityAndPath) ?: return null
        val params = parseQuery(rawQuery) ?: return null

        return buildLink(route, params)
    }

    private fun encodeTarget(link: PharosDeepLink, forAppUri: Boolean): Pair<String, String> = when (link) {
        is PharosDeepLink.OpenContact -> "open" to buildQuery("id" to link.contactLookupOrId)
        is PharosDeepLink.CreateContact -> "new" to buildQuery("phone" to link.phone, "name" to link.name)
        is PharosDeepLink.DialNumber -> {
            require(sanitizeDialablePhone(link.phone) != null) {
                "Deep link phone must contain dialable characters"
            }
            "dial" to buildQuery("phone" to link.phone)
        }
        is PharosDeepLink.OpenRecordings -> "recordings" to buildQuery("phone" to link.filterPhone)
        is PharosDeepLink.OpenCalendarDate -> "date" to buildQuery("day" to link.epochDay?.toString())
        is PharosDeepLink.CreateCalendarEvent -> "new" to buildQuery(
            "title" to link.title,
            "day" to link.epochDay?.toString()
        )
        is PharosDeepLink.OpenNote -> "open" to buildQuery("uid" to link.noteUid, "title" to link.title)
        is PharosDeepLink.CreateNote -> "new" to buildQuery(
            "title" to link.title,
            "body" to link.body,
            "tags" to link.tags?.takeIf { it.isNotBlank() },
            "label" to link.label?.takeIf { it.isNotBlank() },
            "contactRef" to link.contactRef?.takeIf { it.isNotBlank() }
        )
        is PharosDeepLink.OpenClockTab -> "tab" to buildQuery("name" to link.tab)
        is PharosDeepLink.OpenFilesPath -> {
            val path = link.relativePath
            if (path != null) {
                require(isSafeRelativePath(path)) {
                    "Deep link relativePath is not a safe relative path"
                }
            }
            "browse" to buildQuery("path" to path)
        }
        is PharosDeepLink.OpenSmsThread -> "thread" to buildQuery("target" to link.phoneOrThreadId)
        is PharosDeepLink.ComposeSms -> "compose" to buildQuery("phone" to link.phone, "body" to link.body)
        is PharosDeepLink.OpenSuiteApp -> {
            val id = link.appId
            if (id != null) {
                require(isSafeSuiteAppId(id)) {
                    "Deep link Suite appId is invalid"
                }
            }
            if (forAppUri) {
                val path = if (id != null) "app/$id" else "app"
                path to ""
            } else {
                "app" to buildQuery("id" to id)
            }
        }
    }

    private fun buildQuery(vararg entries: Pair<String, String?>): String {
        val encoded = entries.mapNotNull { (key, value) ->
            if (value == null) {
                null
            } else {
                "${encode(key)}=${encode(value)}"
            }
        }
        return if (encoded.isEmpty()) "" else "?${encoded.joinToString("&")}"
    }

    // Emit RFC 3986 percent-encoding for spaces so literal '+' stays unambiguous.
    private fun encode(value: String): String {
        require(value.length <= MAX_PARAM_LENGTH) {
            "Deep link parameter exceeds max length $MAX_PARAM_LENGTH"
        }
        require(!hasControlChars(value)) {
            "Deep link parameter contains unsafe control or bidi characters"
        }
        require(!hasLoneSurrogate(value)) {
            "Deep link parameter contains unpaired UTF-16 surrogate"
        }
        return URLEncoder.encode(value, UTF8).replace("+", "%20")
    }

    // Strict RFC 3986 percent-decoder: preserves literal '+' (e.g. phone numbers like +79991234567)
    // while decoding %2B -> '+' and %20 -> ' '.
    private fun decode(value: String): String? {
        if (hasLoneSurrogate(value)) return null
        if (!value.contains('%')) return value
        val out = ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%') {
                if (i + 2 >= value.length) return null
                val hi = hexValue(value[i + 1])
                val lo = hexValue(value[i + 2])
                if (hi < 0 || lo < 0) return null
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                val nextPct = value.indexOf('%', i).let { if (it < 0) value.length else it }
                out.write(value.substring(i, nextPct).toByteArray(Charsets.UTF_8))
                i = nextPct
            }
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray()))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    private fun hexValue(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    private fun resolveRoute(scheme: String, authorityAndPath: String): ResolvedRoute? {
        if (authorityAndPath.isEmpty() || !isPrintableAsciiNoSpace(authorityAndPath)) return null
        return when {
            scheme == UNIFIED_SCHEME -> {
                val slashIdx = authorityAndPath.indexOf('/')
                if (slashIdx <= 0) return null
                val appId = authorityAndPath.substring(0, slashIdx).lowercase(Locale.ROOT)
                val app = PharosSuiteApps.byIdWithHub(appId) ?: return null
                val rawPath = authorityAndPath.substring(slashIdx + 1).trimEnd('/')
                resolveAppPath(app, rawPath)
            }
            scheme.startsWith(APP_SCHEME_PREFIX) -> {
                val app = PharosSuiteApps.byScheme(scheme) ?: return null
                val rawPath = authorityAndPath.trimEnd('/')
                resolveAppPath(app, rawPath)
            }
            else -> null
        }
    }

    private fun resolveAppPath(app: PharosSuiteApp, rawPath: String): ResolvedRoute? {
        if (rawPath.isEmpty()) return null
        if (app.id == PharosSuiteApps.SUITE.id) {
            val slashIdx = rawPath.indexOf('/')
            if (slashIdx < 0) {
                return ResolvedRoute(app = app, action = rawPath.lowercase(Locale.ROOT))
            }
            val action = rawPath.substring(0, slashIdx).lowercase(Locale.ROOT)
            val arg = rawPath.substring(slashIdx + 1)
            if (action.isEmpty() || arg.isEmpty() || arg.contains('/')) return null
            return ResolvedRoute(app = app, action = action, pathArg = arg.lowercase(Locale.ROOT))
        }
        if (rawPath.contains('/')) return null
        return ResolvedRoute(app = app, action = rawPath.lowercase(Locale.ROOT))
    }

    private fun parseQuery(rawQuery: String?): Map<String, String>? {
        if (rawQuery.isNullOrEmpty()) return emptyMap()
        val parsed = linkedMapOf<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            if (parsed.size >= MAX_QUERY_PARAMS) return null
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) return null
            val rawKey = pair.substring(0, eqIdx)
            val rawValue = pair.substring(eqIdx + 1)
            val key = decode(rawKey) ?: return null
            val value = decode(rawValue) ?: return null
            if (key.isBlank() || key.length > MAX_PARAM_LENGTH || value.length > MAX_PARAM_LENGTH) return null
            if (hasControlChars(key) || hasControlChars(value)) return null
            if (parsed.containsKey(key)) return null
            parsed[key] = value
        }
        return parsed.toMap()
    }

    private fun buildLink(route: ResolvedRoute, params: Map<String, String>): PharosDeepLink? {
        val path = route.action
        return when (route.app.id) {
            PharosSuiteApps.CONTACTS.id -> when (path) {
                "open" -> PharosDeepLink.OpenContact(contactLookupOrId = params.optional("id"))
                "new" -> PharosDeepLink.CreateContact(
                    phone = params.optional("phone"),
                    name = params.optional("name")
                )
                else -> null
            }
            PharosSuiteApps.DIALER.id -> when (path) {
                "dial" -> {
                    val phone = sanitizeDialablePhone(params.optional("phone")) ?: return null
                    PharosDeepLink.DialNumber(phone = phone)
                }
                "recordings" -> PharosDeepLink.OpenRecordings(filterPhone = params.optional("phone"))
                else -> null
            }
            PharosSuiteApps.CALENDAR.id -> when (path) {
                "date" -> {
                    val epochDay = parseOptionalEpochDay(params["day"]) ?: return null
                    PharosDeepLink.OpenCalendarDate(epochDay = epochDay.value)
                }
                "new" -> {
                    val epochDay = parseOptionalEpochDay(params["day"]) ?: return null
                    PharosDeepLink.CreateCalendarEvent(
                        title = params.optional("title"),
                        epochDay = epochDay.value
                    )
                }
                else -> null
            }
            PharosSuiteApps.NOTES.id -> when (path) {
                "open" -> PharosDeepLink.OpenNote(
                    noteUid = params.optional("uid"),
                    title = params.optional("title")
                )
                "new" -> PharosDeepLink.CreateNote(
                    title = params.optional("title"),
                    body = params.optional("body"),
                    tags = sanitizeOptionalParam(params["tags"]),
                    label = sanitizeOptionalParam(params["label"]),
                    contactRef = sanitizeOptionalParam(params["contactRef"])
                )
                else -> null
            }
            PharosSuiteApps.CLOCK.id -> when (path) {
                "tab" -> PharosDeepLink.OpenClockTab(
                    tab = params["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_CLOCK_TAB
                )
                else -> null
            }
            PharosSuiteApps.FILES.id -> when (path) {
                "browse" -> {
                    val relativePath = params.optional("path")
                    if (relativePath != null && !isSafeRelativePath(relativePath)) return null
                    PharosDeepLink.OpenFilesPath(relativePath = relativePath)
                }
                else -> null
            }
            PharosSuiteApps.MESSAGES.id -> when (path) {
                "thread" -> PharosDeepLink.OpenSmsThread(phoneOrThreadId = params.optional("target"))
                "compose" -> PharosDeepLink.ComposeSms(
                    phone = params.optional("phone"),
                    body = params.optional("body")
                )
                else -> null
            }
            PharosSuiteApps.SUITE.id -> when (path) {
                "app" -> {
                    val queryId = params.optional("id")
                    if (route.pathArg != null && queryId != null) return null
                    val resolvedId = route.pathArg ?: queryId
                    if (resolvedId != null && !isSafeSuiteAppId(resolvedId)) return null
                    PharosDeepLink.OpenSuiteApp(appId = resolvedId)
                }
                else -> null
            }
            else -> null
        }
    }

    private fun Map<String, String>.optional(key: String): String? = this[key]?.takeIf { it.isNotEmpty() }

    private fun sanitizeOptionalParam(raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        val cleaned = stripControlChars(raw).trim()
        if (cleaned.isEmpty() || cleaned.length > MAX_PARAM_LENGTH) return null
        return cleaned
    }

    internal fun sanitizeBoundedParam(raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        val cleaned = stripControlChars(raw).trim()
        return clampBoundedParam(cleaned)
    }

    internal fun sanitizeDialablePhone(raw: String?): String? {
        if (raw.isNullOrEmpty()) return null
        val cleaned = buildString(raw.length) {
            var i = 0
            while (i < raw.length) {
                val ch = raw[i]
                when {
                    Character.isHighSurrogate(ch) -> {
                        if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                            append(ch)
                            append(raw[i + 1])
                            i += 2
                        } else {
                            i += 1
                        }
                    }
                    Character.isLowSurrogate(ch) -> i += 1
                    !isUnsafeControlOrBidiChar(ch) && !isDialControlChar(ch) -> {
                        append(ch)
                        i += 1
                    }
                    else -> i += 1
                }
            }
        }.trim()
        return clampBoundedParam(cleaned)
    }

    private fun clampBoundedParam(cleaned: String): String? {
        if (cleaned.isEmpty()) return null
        if (cleaned.length <= MAX_PARAM_LENGTH) return cleaned
        val end = if (Character.isHighSurrogate(cleaned[MAX_PARAM_LENGTH - 1])) {
            MAX_PARAM_LENGTH - 1
        } else {
            MAX_PARAM_LENGTH
        }
        return cleaned.substring(0, end).trimEnd().takeIf { it.isNotEmpty() }
    }

    internal fun stripControlChars(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            when {
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                        append(ch)
                        append(text[i + 1])
                        i += 2
                    } else {
                        i += 1
                    }
                }
                Character.isLowSurrogate(ch) -> i += 1
                !isUnsafeControlOrBidiChar(ch) -> {
                    append(ch)
                    i += 1
                }
                else -> i += 1
            }
        }
    }

    fun isUnsafeControlOrBidiChar(ch: Char): Boolean =
        ch.isISOControl() ||
            ch == '\u061C' ||
            ch in '\u200B'..'\u200F' ||
            ch in '\u2028'..'\u202E' ||
            ch in '\u2066'..'\u2069' ||
            ch == '\uFEFF'

    internal fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return true
                i += 2
            } else if (Character.isLowSurrogate(ch)) {
                return true
            } else {
                i += 1
            }
        }
        return false
    }

    internal fun isAscii(text: String): Boolean = text.all { it.code in 0x00..0x7F }

    internal fun isSafeSuiteAppId(appId: String): Boolean = SUITE_APP_ID_REGEX.matches(appId)

    private fun isAsciiScheme(scheme: String): Boolean {
        if (scheme.isEmpty()) return false
        val first = scheme[0]
        if (first !in 'a'..'z' && first !in 'A'..'Z') return false
        return scheme.all { ch ->
            ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '+' || ch == '-' || ch == '.'
        }
    }

    private fun isPrintableAsciiNoSpace(text: String): Boolean =
        text.all { it.code in 0x21..0x7E }

    private fun isDialControlChar(ch: Char): Boolean =
        ch == '*' || ch == '#' || ch == ',' || ch == ';'

    private data class OptionalLong(val value: Long?)

    private fun parseOptionalEpochDay(raw: String?): OptionalLong? {
        if (raw.isNullOrEmpty()) return OptionalLong(null)
        val parsed = raw.toLongOrNull() ?: return null
        return OptionalLong(parsed)
    }

    // Literal '?' inside a decoded segment is permitted because parse() splits the query string first.
    internal fun isSafeRelativePath(path: String): Boolean {
        if (path.isEmpty() || path.length > MAX_PARAM_LENGTH) return false
        if (hasControlChars(path) || hasLoneSurrogate(path)) return false
        if (path.startsWith('/') || path.startsWith('\\')) return false
        if (path.contains('\\') || path.contains(':')) return false
        for (segment in path.split('/')) {
            if (segment.isEmpty() || segment.isBlank() || segment.length > MAX_PATH_SEGMENT_LENGTH) return false
            if (segment == "." || segment == "..") return false
            if (segment.last().isWhitespace() || segment.endsWith('.')) return false
            val dotIdx = segment.indexOf('.')
            val baseName = if (dotIdx >= 0) segment.substring(0, dotIdx) else segment
            if (baseName.trimEnd().uppercase(Locale.ROOT) in WINDOWS_RESERVED_NAMES) return false
        }
        return true
    }

    private fun hasControlChars(text: String): Boolean =
        text.any(::isUnsafeControlOrBidiChar)
}
