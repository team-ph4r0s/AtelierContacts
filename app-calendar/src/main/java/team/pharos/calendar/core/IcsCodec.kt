package team.pharos.calendar.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Pure-Kotlin RFC 5545 (iCalendar) codec supporting `VEVENT`, `VTODO`, and `VALARM`.
 */
object IcsCodec {
    const val MAX_ICS_BYTES = 4 * 1024 * 1024
    const val MAX_EVENTS = 5_000
    const val MAX_LINES = 100_000
    const val MAX_UNFOLDED_LINE_CHARS = 64 * 1024
    const val MAX_LINE_BYTES = 75
    const val MAX_NESTING_DEPTH = 32

    private const val MAX_PARAMS_PER_LINE = 64
    private const val MAX_EXDATES_PER_EVENT = 1_000
    private const val MAX_RDATES_PER_EVENT = 1_000
    private const val MAX_ATTENDEES_PER_EVENT = 500
    private const val BYTE_CR: Byte = 0x0D
    private const val BYTE_LF: Byte = 0x0A
    private const val BYTE_SPACE: Byte = 0x20
    private const val BYTE_TAB: Byte = 0x09
    private const val DETERMINISTIC_UID_HEX_LEN = 32
    private const val HEX_CHARS = "0123456789abcdef"
    private const val CRLF = "\r\n"
    private const val UTF8_BOM_CHAR = '\uFEFF'
    private const val DEFAULT_PROD_ID = "-//Pharos Team//PharosCalendar//EN"
    private const val DEFAULT_CALENDAR_ID = "local:1"
    private const val DEFAULT_TIMED_DURATION_MILLIS = 60L * 60L * 1000L
    private const val DEFAULT_ALL_DAY_DURATION_DAYS = 1L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3600L
    private const val SECONDS_PER_DAY = 86_400L
    private const val MILLIS_PER_DAY = SECONDS_PER_DAY * 1_000L
    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 1440

    private val WINDOWS_1251_CHARSET: Charset = Charset.forName("windows-1251")
    private val WINDOWS_TO_IANA_TZ: Map<String, String> = mapOf(
        "russian standard time" to "Europe/Moscow",
        "russia time zone 1" to "Europe/Kaliningrad",
        "russia time zone 2" to "Europe/Moscow",
        "russia time zone 3" to "Europe/Samara",
        "russia time zone 4" to "Asia/Yekaterinburg",
        "russia time zone 5" to "Asia/Novosibirsk",
        "russia time zone 6" to "Asia/Krasnoyarsk",
        "russia time zone 7" to "Asia/Irkutsk",
        "russia time zone 8" to "Asia/Yakutsk",
        "russia time zone 9" to "Asia/Vladivostok",
        "russia time zone 10" to "Asia/Srednekolymsk",
        "russia time zone 11" to "Asia/Kamchatka",
        "kaliningrad standard time" to "Europe/Kaliningrad",
        "volgograd standard time" to "Europe/Volgograd",
        "saratov standard time" to "Europe/Saratov",
        "astrakhan standard time" to "Europe/Astrakhan",
        "ekaterinburg standard time" to "Asia/Yekaterinburg",
        "omsk standard time" to "Asia/Omsk",
        "n. central asia standard time" to "Asia/Novosibirsk",
        "north asia standard time" to "Asia/Krasnoyarsk",
        "north asia east standard time" to "Asia/Irkutsk",
        "yakutsk standard time" to "Asia/Yakutsk",
        "vladivostok standard time" to "Asia/Vladivostok",
        "fle standard time" to "Europe/Kyiv",
        "belarus standard time" to "Europe/Minsk",
        "west asia standard time" to "Asia/Tashkent",
        "central asia standard time" to "Asia/Almaty",
        "georgian standard time" to "Asia/Tbilisi",
        "caucasus standard time" to "Asia/Yerevan",
        "azerbaijan standard time" to "Asia/Baku",
        "central european standard time" to "Europe/Berlin",
        "central europe standard time" to "Europe/Budapest",
        "w. europe standard time" to "Europe/Berlin",
        "romance standard time" to "Europe/Paris",
        "e. europe standard time" to "Europe/Chisinau",
        "gtb standard time" to "Europe/Bucharest",
        "turkey standard time" to "Europe/Istanbul",
        "israel standard time" to "Asia/Jerusalem",
        "arabian standard time" to "Asia/Dubai",
        "gmt standard time" to "Europe/London",
        "greenwich standard time" to "UTC",
        "utc" to "UTC",
        "coordinated universal time" to "UTC",
        "eastern standard time" to "America/New_York",
        "central standard time" to "America/Chicago",
        "mountain standard time" to "America/Denver",
        "pacific standard time" to "America/Los_Angeles",
        "atlantic standard time" to "America/Halifax",
        "sa eastern standard time" to "America/Sao_Paulo",
        "india standard time" to "Asia/Kolkata",
        "china standard time" to "Asia/Shanghai",
        "singapore standard time" to "Asia/Singapore",
        "tokyo standard time" to "Asia/Tokyo",
        "korea standard time" to "Asia/Seoul",
        "aus eastern standard time" to "Australia/Sydney",
        "new zealand standard time" to "Pacific/Auckland"
    )

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)
    private val LOCAL_DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)
    private val LOCAL_DATE_TIME_SHORT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm", Locale.ROOT)
    private val UTC_DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT)
    private val ISO_DURATION_REGEX = Regex(
        pattern = "^([+-]?)P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$",
        option = RegexOption.IGNORE_CASE
    )

    fun parse(
        bytes: ByteArray,
        defaultCalendarId: String = DEFAULT_CALENDAR_ID,
        defaultZone: ZoneId = ZoneId.systemDefault()
    ): List<CalendarEvent> {
        require(bytes.size <= MAX_ICS_BYTES) {
            "ICS payload exceeds maximum allowed size of $MAX_ICS_BYTES bytes"
        }
        if (bytes.isEmpty()) {
            return emptyList()
        }

        val unfoldedBytes = unfoldRawBytes(bytes)
        val text = decodeIcsBytes(unfoldedBytes)
        val parsedComponents = ArrayList<ParsedComponent>()
        val componentStack = ArrayDeque<String>()
        var currentBuilder: EventBuilder? = null
        var inAlarm = false
        var componentCount = 0

        forEachUnfoldedLine(text) { line ->
            val property = parseContentLine(line) ?: return@forEachUnfoldedLine
            when (property.name) {
                "BEGIN" -> {
                    val component = sanitizeSingleLine(property.value).uppercase(Locale.ROOT)
                    if (component.isEmpty()) return@forEachUnfoldedLine
                    require(componentStack.size < MAX_NESTING_DEPTH) {
                        "ICS component nesting exceeds maximum allowed depth ($MAX_NESTING_DEPTH)"
                    }
                    componentStack.addLast(component)
                    if (currentBuilder == null && (component == "VEVENT" || component == "VTODO")) {
                        require(componentCount < MAX_EVENTS) {
                            "ICS payload exceeds maximum allowed event count ($MAX_EVENTS)"
                        }
                        componentCount++
                        currentBuilder = EventBuilder(isTask = component == "VTODO")
                    } else if (currentBuilder != null && component == "VALARM") {
                        inAlarm = true
                    }
                }

                "END" -> {
                    val component = sanitizeSingleLine(property.value).uppercase(Locale.ROOT)
                    if (component.isEmpty()) return@forEachUnfoldedLine
                    val activeBuilder = currentBuilder
                    if (component == "VALARM" && inAlarm) {
                        inAlarm = false
                    } else if (
                        activeBuilder != null &&
                        (component == "VEVENT" || component == "VTODO") &&
                        activeBuilder.matchesComponent(component)
                    ) {
                        activeBuilder.build(defaultCalendarId, defaultZone)?.let(parsedComponents::add)
                        currentBuilder = null
                        inAlarm = false
                    }
                    popComponent(componentStack, component)
                }

                else -> {
                    val builder = currentBuilder ?: return@forEachUnfoldedLine
                    val activeComponent = componentStack.lastOrNull()
                    if (inAlarm && activeComponent == "VALARM") {
                        if (property.name == "TRIGGER") {
                            builder.recordTrigger(parseTriggerMinutes(property.value, property.params))
                        }
                    } else if (activeComponent == builder.componentName) {
                        builder.applyProperty(property, defaultZone)
                    }
                }
            }
        }

        return reconcileComponents(parsedComponents)
    }

    private fun reconcileComponents(components: List<ParsedComponent>): List<CalendarEvent> {
        if (components.isEmpty()) return emptyList()

        val exceptionExdatesByBaseUid = HashMap<String, LinkedHashSet<Long>>()
        for (item in components) {
            val recIdMillis = item.recurrenceIdMillis ?: continue
            exceptionExdatesByBaseUid.getOrPut(item.baseUid) { LinkedHashSet() }.add(recIdMillis)
        }

        val events = ArrayList<CalendarEvent>(components.size)
        val seenIds = HashMap<String, Int>()
        for (item in components) {
            if (item.isCancelled) continue

            val recIdMillis = item.recurrenceIdMillis
            val resolvedUid = if (recIdMillis != null) {
                "${item.baseUid}#rec-$recIdMillis"
            } else {
                item.baseUid
            }
            val occurrence = seenIds.getOrDefault(resolvedUid, 0)
            seenIds[resolvedUid] = occurrence + 1
            val resolvedId = if (occurrence == 0) resolvedUid else "$resolvedUid#$occurrence"

            val mergedExdates = if (recIdMillis == null) {
                val extra = exceptionExdatesByBaseUid[item.baseUid]
                if (extra != null && extra.isNotEmpty()) {
                    val combined = LinkedHashSet<Long>(item.event.exdates.size + extra.size)
                    combined.addAll(item.event.exdates)
                    combined.addAll(extra)
                    combined.toList()
                } else {
                    item.event.exdates
                }
            } else {
                item.event.exdates
            }

            events += item.event.copy(
                id = resolvedId,
                uid = resolvedUid,
                exdates = mergedExdates
            )
        }
        return events
    }

    fun serialize(
        events: List<CalendarEvent>,
        prodId: String = DEFAULT_PROD_ID
    ): ByteArray {
        require(events.size <= MAX_EVENTS) {
            "Serialized ICS payload exceeds maximum allowed event count ($MAX_EVENTS)"
        }
        val output = StringBuilder()
        var totalBytes = 0

        fun emitLine(rawLine: String) {
            val safeLine = stripLineBreaksAndControls(rawLine)
            val folded = foldLine(safeLine)
            val lineBytes = folded.toByteArray(StandardCharsets.UTF_8).size + CRLF.length
            totalBytes += lineBytes
            require(totalBytes <= MAX_ICS_BYTES) {
                "Serialized ICS payload exceeds maximum allowed size of $MAX_ICS_BYTES bytes"
            }
            output.append(folded).append(CRLF)
        }

        emitLine("BEGIN:VCALENDAR")
        emitLine("VERSION:2.0")
        emitLine("PRODID:${sanitizeSingleLine(prodId.ifBlank { DEFAULT_PROD_ID })}")
        emitLine("CALSCALE:GREGORIAN")

        for (event in events) {
            emitComponent(event, ::emitLine)
        }

        emitLine("END:VCALENDAR")
        return output.toString().toByteArray(StandardCharsets.UTF_8)
    }

    private fun emitComponent(event: CalendarEvent, emitLine: (String) -> Unit) {
        require(
            event.title.length <= MAX_ICS_BYTES &&
                event.description.length <= MAX_ICS_BYTES &&
                event.location.length <= MAX_ICS_BYTES
        ) {
            "Serialized ICS payload exceeds maximum allowed size of $MAX_ICS_BYTES bytes"
        }
        val component = if (event.isTask) "VTODO" else "VEVENT"
        val zone = resolveZoneId(event.timeZoneId, ZoneOffset.UTC)
        val isUtc = isUtcZone(zone)
        val uid = event.uid.ifBlank {
            deterministicUid(event.title, event.startEpochMillis, event.endEpochMillis, event.rrule)
        }

        emitLine("BEGIN:$component")
        emitLine("UID:${escapeText(sanitizeSingleLine(uid))}")
        emitLine("DTSTAMP:${formatUtc(event.startEpochMillis)}")

        if (event.isAllDay) {
            val startDate = allDayLocalDate(event.startEpochMillis, zone)
            val candidateEndDate = allDayLocalDate(event.endEpochMillis, zone)
            val endDate = if (candidateEndDate.isAfter(startDate)) {
                candidateEndDate
            } else {
                startDate.plusDays(DEFAULT_ALL_DAY_DURATION_DAYS)
            }
            emitLine("DTSTART;VALUE=DATE:${startDate.format(DATE_FORMAT)}")
            val endProp = if (event.isTask) "DUE" else "DTEND"
            emitLine("$endProp;VALUE=DATE:${endDate.format(DATE_FORMAT)}")
        } else {
            val safeEndMillis = event.endEpochMillis.coerceAtLeast(event.startEpochMillis)
            emitLine(formatDateTimeLine("DTSTART", event.startEpochMillis, zone, isUtc))
            val endProp = if (event.isTask) "DUE" else "DTEND"
            emitLine(formatDateTimeLine(endProp, safeEndMillis, zone, isUtc))
        }

        emitLine("SUMMARY:${escapeText(event.title)}")
        if (event.description.isNotEmpty()) {
            emitLine("DESCRIPTION:${escapeText(event.description)}")
        }
        if (event.location.isNotEmpty()) {
            emitLine("LOCATION:${escapeText(event.location)}")
        }
        if (event.isTask) {
            emitLine("STATUS:${if (event.isCompleted) "COMPLETED" else "NEEDS-ACTION"}")
        }
        event.rrule?.takeIf { it.isNotBlank() }?.let { rrule ->
            emitLine("RRULE:${sanitizeSingleLine(rrule)}")
        }
        if (event.exdates.isNotEmpty()) {
            emitLine(formatDateListLine("EXDATE", event.exdates, zone, isUtc, event.isAllDay))
        }
        if (event.rdates.isNotEmpty()) {
            emitLine(formatDateListLine("RDATE", event.rdates, zone, isUtc, event.isAllDay))
        }
        for (attendee in event.attendees) {
            val cleaned = stripMailto(sanitizeSingleLine(attendee))
            if (cleaned.isNotEmpty()) {
                emitLine("ATTENDEE:mailto:$cleaned")
            }
        }
        event.reminderMinutes?.let { minutes ->
            val safeMinutes = minutes.coerceAtLeast(0)
            emitLine("BEGIN:VALARM")
            emitLine("ACTION:DISPLAY")
            emitLine("DESCRIPTION:${escapeText(event.title.ifBlank { "Reminder" })}")
            emitLine("TRIGGER:${formatTriggerDuration(safeMinutes)}")
            emitLine("END:VALARM")
        }
        emitLine("END:$component")
    }

    /**
     * Decodes raw ICS bytes strictly as UTF-8 first (stripping any UTF-8 BOM),
     * falling back to Windows-1251 if malformed UTF-8 byte sequences are encountered.
     */
    fun decodeIcsBytes(bytes: ByteArray): String {
        require(bytes.size <= MAX_ICS_BYTES) {
            "ICS payload exceeds maximum allowed size of $MAX_ICS_BYTES bytes"
        }
        if (bytes.isEmpty()) return ""
        val hasBomBytes = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        val offset = if (hasBomBytes) 3 else 0
        val length = bytes.size - offset

        val decoded = try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, offset, length, WINDOWS_1251_CHARSET)
        }
        return if (decoded.startsWith(UTF8_BOM_CHAR)) decoded.substring(1) else decoded
    }

    /**
     * Unfolds RFC 5545 line continuations (`CRLF`/`LF`/`CR` followed by `SPACE` or `HTAB`) at
     * the byte level before charset decoding so improperly folded multi-byte UTF-8 sequences
     * are restored cleanly instead of corrupting into fallback encoding.
     */
    internal fun unfoldRawBytes(bytes: ByteArray): ByteArray {
        require(bytes.size <= MAX_ICS_BYTES) {
            "ICS payload exceeds maximum allowed size of $MAX_ICS_BYTES bytes"
        }
        if (bytes.isEmpty()) return bytes

        var hasFold = false
        var scan = 0
        while (scan < bytes.size) {
            val b = bytes[scan]
            if (b == BYTE_CR || b == BYTE_LF) {
                val next = if (b == BYTE_CR && scan + 1 < bytes.size && bytes[scan + 1] == BYTE_LF) {
                    scan + 2
                } else {
                    scan + 1
                }
                if (next < bytes.size && (bytes[next] == BYTE_SPACE || bytes[next] == BYTE_TAB)) {
                    hasFold = true
                    break
                }
                scan = next
            } else {
                scan++
            }
        }
        if (!hasFold) return bytes

        val out = ByteArray(bytes.size)
        var outLen = 0
        var i = 0
        while (i < bytes.size) {
            val b = bytes[i]
            if (b == BYTE_CR || b == BYTE_LF) {
                val next = if (b == BYTE_CR && i + 1 < bytes.size && bytes[i + 1] == BYTE_LF) {
                    i + 2
                } else {
                    i + 1
                }
                if (next < bytes.size && (bytes[next] == BYTE_SPACE || bytes[next] == BYTE_TAB)) {
                    i = next + 1
                    continue
                }
                out[outLen++] = b
                if (next == i + 2) {
                    out[outLen++] = BYTE_LF
                }
                i = next
            } else {
                out[outLen++] = b
                i++
            }
        }
        return if (outLen == out.size) out else out.copyOf(outLen)
    }

    internal fun unfoldLines(text: String): List<String> {
        val lines = ArrayList<String>()
        forEachUnfoldedLine(text) { line ->
            lines.add(line)
        }
        return lines
    }

    private inline fun forEachUnfoldedLine(text: String, onLine: (String) -> Unit) {
        val current = StringBuilder()
        var lineCount = 0
        var index = 0
        val length = text.length

        while (index < length) {
            val ch = text[index]
            if (ch == '\r' || ch == '\n') {
                val nextIndex = if (ch == '\r' && index + 1 < length && text[index + 1] == '\n') {
                    index + 2
                } else {
                    index + 1
                }
                if (nextIndex < length && (text[nextIndex] == ' ' || text[nextIndex] == '\t')) {
                    index = nextIndex + 1
                    continue
                }
                if (current.isNotEmpty()) {
                    require(lineCount < MAX_LINES) {
                        "ICS payload exceeds maximum allowed line count ($MAX_LINES)"
                    }
                    lineCount++
                    onLine(current.toString())
                    current.setLength(0)
                }
                index = nextIndex
            } else {
                require(current.length < MAX_UNFOLDED_LINE_CHARS) {
                    "ICS folded line exceeds maximum allowed length ($MAX_UNFOLDED_LINE_CHARS chars)"
                }
                current.append(ch)
                index++
            }
        }
        if (current.isNotEmpty()) {
            require(lineCount < MAX_LINES) {
                "ICS payload exceeds maximum allowed line count ($MAX_LINES)"
            }
            onLine(current.toString())
        }
    }

    private fun parseContentLine(line: String): IcsProperty? {
        var inQuotes = false
        var colonIndex = -1
        for (i in line.indices) {
            val ch = line[i]
            if (ch == '"') {
                inQuotes = !inQuotes
            } else if (ch == ':' && !inQuotes) {
                colonIndex = i
                break
            }
        }
        if (colonIndex <= 0) return null

        val header = line.substring(0, colonIndex)
        val value = line.substring(colonIndex + 1)
        val headerParts = splitRespectingQuotes(header, ';', maxParts = MAX_PARAMS_PER_LINE + 1)
        val name = sanitizeSingleLine(headerParts.firstOrNull().orEmpty()).uppercase(Locale.ROOT)
        if (name.isEmpty()) return null

        val params = LinkedHashMap<String, String>()
        for (i in 1 until headerParts.size) {
            val rawParam = headerParts[i]
            val eqIndex = rawParam.indexOf('=')
            if (eqIndex <= 0) continue
            val paramName = sanitizeSingleLine(rawParam.substring(0, eqIndex)).uppercase(Locale.ROOT)
            val paramValue = sanitizeSingleLine(rawParam.substring(eqIndex + 1)).trim('"')
            if (paramName.isNotEmpty()) {
                params[paramName] = paramValue
            }
        }
        return IcsProperty(name = name, params = params, value = value)
    }

    private fun splitRespectingQuotes(
        input: String,
        delimiter: Char,
        maxParts: Int = MAX_PARAMS_PER_LINE + 1
    ): List<String> {
        val parts = ArrayList<String>()
        val current = StringBuilder()
        var inQuotes = false
        for (ch in input) {
            when {
                ch == '"' -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                ch == delimiter && !inQuotes -> {
                    parts.add(current.toString())
                    current.setLength(0)
                    if (parts.size >= maxParts) {
                        return parts
                    }
                }
                else -> current.append(ch)
            }
        }
        parts.add(current.toString())
        return parts
    }

    private fun popComponent(stack: ArrayDeque<String>, name: String) {
        if (stack.isEmpty()) return
        if (stack.last() == name) {
            stack.removeLast()
            return
        }
        val matchIndex = stack.lastIndexOf(name)
        if (matchIndex >= 0) {
            while (stack.size > matchIndex) {
                stack.removeLast()
            }
        }
    }

    private fun parseTemporal(
        rawValue: String,
        params: Map<String, String>,
        defaultZone: ZoneId
    ): ParsedDateTime? {
        val cleaned = sanitizeSingleLine(rawValue).trim()
        if (cleaned.isEmpty()) return null

        val isDateOnly = params["VALUE"].equals("DATE", ignoreCase = true) ||
            (cleaned.length == 8 && cleaned.all { it.isDigit() })

        if (isDateOnly) {
            val date = try {
                LocalDate.parse(cleaned.take(8), DATE_FORMAT)
            } catch (_: DateTimeParseException) {
                return null
            }
            return ParsedDateTime(
                epochMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                zoneId = "UTC",
                isAllDay = true
            )
        }

        if (cleaned.endsWith('Z') || cleaned.endsWith('z')) {
            val localDateTime = parseLocalDateTime(cleaned.dropLast(1)) ?: return null
            return ParsedDateTime(
                epochMillis = localDateTime.toInstant(ZoneOffset.UTC).toEpochMilli(),
                zoneId = "UTC",
                isAllDay = false
            )
        }

        val localDateTime = parseLocalDateTime(cleaned) ?: return null
        val zone = params["TZID"]?.let { resolveZoneId(it, defaultZone) } ?: defaultZone
        return ParsedDateTime(
            epochMillis = localDateTime.atZone(zone).toInstant().toEpochMilli(),
            zoneId = zone.id,
            isAllDay = false
        )
    }

    private fun parseLocalDateTime(value: String): LocalDateTime? = try {
        when (value.length) {
            15 -> LocalDateTime.parse(value, LOCAL_DATE_TIME_FORMAT)
            13 -> LocalDateTime.parse(value, LOCAL_DATE_TIME_SHORT_FORMAT)
            else -> null
        }
    } catch (_: DateTimeParseException) {
        null
    }

    private fun parseDurationMillis(rawValue: String): Long? {
        val seconds = parseDurationSecondsSigned(rawValue) ?: return null
        return try {
            Math.multiplyExact(seconds, 1000L)
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun parseTriggerMinutes(rawValue: String, params: Map<String, String>): Int? {
        val valueType = params["VALUE"]
        if (valueType != null && !valueType.equals("DURATION", ignoreCase = true)) {
            return null
        }
        val signedSeconds = parseDurationSecondsSigned(rawValue) ?: return null
        if (signedSeconds > 0L) {
            // Positive trigger occurs after the reference time rather than as a lead reminder.
            return null
        }
        val absoluteSeconds = if (signedSeconds == Long.MIN_VALUE) return null else kotlin.math.abs(signedSeconds)
        val minutes = if (absoluteSeconds == 0L) {
            0L
        } else {
            (absoluteSeconds + SECONDS_PER_MINUTE - 1L) / SECONDS_PER_MINUTE
        }
        return minutes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun parseDurationSecondsSigned(rawValue: String): Long? {
        val cleaned = sanitizeSingleLine(rawValue).trim()
        val match = ISO_DURATION_REGEX.matchEntire(cleaned) ?: return null
        val sign = if (match.groupValues[1] == "-") -1L else 1L
        val weeks = match.groupValues[2].ifEmpty { "0" }.toLongOrNull() ?: return null
        val days = match.groupValues[3].ifEmpty { "0" }.toLongOrNull() ?: return null
        val hours = match.groupValues[4].ifEmpty { "0" }.toLongOrNull() ?: return null
        val minutes = match.groupValues[5].ifEmpty { "0" }.toLongOrNull() ?: return null
        val seconds = match.groupValues[6].ifEmpty { "0" }.toLongOrNull() ?: return null

        val hasAnyComponent = match.groupValues.drop(2).any { it.isNotEmpty() }
        if (!hasAnyComponent) return null

        return try {
            var total = seconds
            total = Math.addExact(total, Math.multiplyExact(minutes, SECONDS_PER_MINUTE))
            total = Math.addExact(total, Math.multiplyExact(hours, SECONDS_PER_HOUR))
            total = Math.addExact(total, Math.multiplyExact(days, SECONDS_PER_DAY))
            total = Math.addExact(total, Math.multiplyExact(weeks, 7L * SECONDS_PER_DAY))
            Math.multiplyExact(total, sign)
        } catch (_: ArithmeticException) {
            null
        }
    }

    private fun formatDateTimeLine(
        propertyName: String,
        epochMillis: Long,
        zone: ZoneId,
        isUtc: Boolean
    ): String = if (isUtc) {
        "$propertyName:${formatUtc(epochMillis)}"
    } else {
        "$propertyName;TZID=${sanitizeParamValue(zone.id)}:${formatLocal(epochMillis, zone)}"
    }

    private fun formatDateListLine(
        propertyName: String,
        timestamps: List<Long>,
        zone: ZoneId,
        isUtc: Boolean,
        isAllDay: Boolean
    ): String {
        val formattedValues = timestamps.joinToString(",") { millis ->
            when {
                isAllDay -> allDayLocalDate(millis, zone).format(DATE_FORMAT)
                isUtc -> formatUtc(millis)
                else -> formatLocal(millis, zone)
            }
        }
        return when {
            isAllDay -> "$propertyName;VALUE=DATE:$formattedValues"
            isUtc -> "$propertyName:$formattedValues"
            else -> "$propertyName;TZID=${sanitizeParamValue(zone.id)}:$formattedValues"
        }
    }

    private fun formatUtc(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atOffset(ZoneOffset.UTC).format(UTC_DATE_TIME_FORMAT)

    private fun formatLocal(epochMillis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDateTime().format(LOCAL_DATE_TIME_FORMAT)

    private fun formatTriggerDuration(minutes: Int): String = when {
        minutes == 0 -> "PT0M"
        minutes % MINUTES_PER_DAY == 0 -> "-P${minutes / MINUTES_PER_DAY}D"
        minutes % MINUTES_PER_HOUR == 0 -> "-PT${minutes / MINUTES_PER_HOUR}H"
        else -> "-PT${minutes}M"
    }

    internal fun resolveZoneId(rawZoneId: String, fallback: ZoneId): ZoneId {
        val cleaned = sanitizeSingleLine(rawZoneId).trim().trim('"')
        if (cleaned.isEmpty()) return fallback
        if (cleaned.equals("Z", ignoreCase = true) || cleaned.equals("UTC", ignoreCase = true)) {
            return tryZoneId("UTC") ?: ZoneOffset.UTC
        }
        WINDOWS_TO_IANA_TZ[cleaned.lowercase(Locale.ROOT)]?.let { mapped ->
            tryZoneId(mapped)?.let { return it }
        }
        tryZoneId(cleaned)?.let { return it }
        return fallback
    }

    private fun tryZoneId(id: String): ZoneId? = try {
        ZoneId.of(id)
    } catch (_: Exception) {
        if (id == "Europe/Kyiv") {
            try {
                ZoneId.of("Europe/Kiev")
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
    }

    private fun allDayLocalDate(epochMillis: Long, eventZone: ZoneId): LocalDate {
        return if (isUtcZone(eventZone) || Math.floorMod(epochMillis, MILLIS_PER_DAY) == 0L) {
            Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC).toLocalDate()
        } else {
            Instant.ofEpochMilli(epochMillis).atZone(eventZone).toLocalDate()
        }
    }

    private fun deterministicUid(
        summary: String,
        dtStartEpochMillis: Long,
        dtEndEpochMillis: Long,
        rrule: String?
    ): String {
        val normalizedSummary = summary.trim().lowercase(Locale.ROOT)
        val normalizedRRule = rrule?.trim()?.uppercase(Locale.ROOT).orEmpty()
        val canonical = "$normalizedSummary|$dtStartEpochMillis|$dtEndEpochMillis|$normalizedRRule"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(StandardCharsets.UTF_8))
        val hex = buildString(DETERMINISTIC_UID_HEX_LEN) {
            for (i in 0 until DETERMINISTIC_UID_HEX_LEN / 2) {
                val byte = digest[i].toInt() and 0xFF
                append(HEX_CHARS[byte ushr 4])
                append(HEX_CHARS[byte and 0x0F])
            }
        }
        return "pharos-$hex"
    }

    private fun stripLineBreaksAndControls(raw: String): String =
        stripControlAndBidiChars(raw, allowNewline = false)

    private fun isUtcZone(zone: ZoneId): Boolean =
        zone == ZoneOffset.UTC || zone.id.equals("UTC", ignoreCase = true) || zone.id.equals("Z", ignoreCase = true)

    private fun stripMailto(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.startsWith("mailto:", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
    }

    internal fun unescapeText(raw: String): String {
        if (raw.isEmpty()) return ""
        val result = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                when (raw[i + 1]) {
                    '\\' -> {
                        result.append('\\')
                        i += 2
                        continue
                    }
                    'n', 'N' -> {
                        result.append('\n')
                        i += 2
                        continue
                    }
                    ',' -> {
                        result.append(',')
                        i += 2
                        continue
                    }
                    ';' -> {
                        result.append(';')
                        i += 2
                        continue
                    }
                    else -> {
                        result.append('\\')
                        i++
                        continue
                    }
                }
            }
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    result.append(ch).append(raw[i + 1])
                    i += 2
                } else {
                    i++
                }
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                i++
                continue
            }
            if (!isDisallowedControlOrBidiChar(ch, allowNewline = true)) {
                result.append(ch)
            }
            i++
        }
        return result.toString()
    }

    internal fun escapeText(raw: String): String {
        if (raw.isEmpty()) return ""
        val result = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when {
                ch == '\r' -> {
                    result.append("\\n")
                    if (i + 1 < raw.length && raw[i + 1] == '\n') {
                        i++
                    }
                    i++
                }
                ch == '\n' -> {
                    result.append("\\n")
                    i++
                }
                ch == '\\' -> {
                    result.append("\\\\")
                    i++
                }
                ch == ';' -> {
                    result.append("\\;")
                    i++
                }
                ch == ',' -> {
                    result.append("\\,")
                    i++
                }
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                        result.append(ch).append(raw[i + 1])
                        i += 2
                    } else {
                        i++
                    }
                }
                Character.isLowSurrogate(ch) -> {
                    i++
                }
                !isDisallowedControlOrBidiChar(ch, allowNewline = false) -> {
                    result.append(ch)
                    i++
                }
                else -> {
                    i++
                }
            }
        }
        return result.toString()
    }

    internal fun stripControlAndBidiChars(raw: String, allowNewline: Boolean = false): String {
        if (raw.isEmpty()) return ""
        val result = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    result.append(ch).append(raw[i + 1])
                    i += 2
                } else {
                    i++
                }
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                i++
                continue
            }
            if (!isDisallowedControlOrBidiChar(ch, allowNewline = allowNewline)) {
                result.append(ch)
            }
            i++
        }
        return result.toString()
    }

    private fun sanitizeSingleLine(raw: String): String {
        if (raw.isEmpty()) return ""
        val result = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            when {
                ch == '\r' || ch == '\n' -> {
                    result.append(' ')
                    i++
                }
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                        result.append(ch).append(raw[i + 1])
                        i += 2
                    } else {
                        i++
                    }
                }
                Character.isLowSurrogate(ch) -> {
                    i++
                }
                !isDisallowedControlOrBidiChar(ch, allowNewline = false) -> {
                    result.append(ch)
                    i++
                }
                else -> {
                    i++
                }
            }
        }
        return result.toString().trim()
    }

    private fun sanitizeParamValue(raw: String): String =
        sanitizeSingleLine(raw).replace("\"", "").replace(";", "").replace(":", "")

    internal fun isBidiControlChar(ch: Char): Boolean {
        val code = ch.code
        return code == 0x061C ||
            code == 0x200E ||
            code == 0x200F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069
    }

    private fun isDisallowedControlOrBidiChar(ch: Char, allowNewline: Boolean): Boolean {
        val code = ch.code
        if (code == '\t'.code) return false
        if (allowNewline && code == '\n'.code) return false
        return code in 0x00..0x1F ||
            code in 0x7F..0x9F ||
            code == 0xFEFF ||
            isBidiControlChar(ch)
    }

    internal fun foldLine(line: String): String {
        val output = StringBuilder(line.length + 16)
        var lineBytes = 0
        var index = 0
        while (index < line.length) {
            val first = line[index]
            val codePoint: Int
            val charCount: Int
            if (Character.isHighSurrogate(first)) {
                if (index + 1 < line.length && Character.isLowSurrogate(line[index + 1])) {
                    codePoint = Character.toCodePoint(first, line[index + 1])
                    charCount = 2
                } else {
                    index++
                    continue
                }
            } else if (Character.isLowSurrogate(first)) {
                index++
                continue
            } else {
                codePoint = first.code
                charCount = 1
            }
            val codePointBytes = utf8ByteLength(codePoint)
            if (lineBytes > 0 && lineBytes + codePointBytes > MAX_LINE_BYTES) {
                output.append(CRLF).append(' ')
                lineBytes = 1
            }
            output.append(line, index, index + charCount)
            lineBytes += codePointBytes
            index += charCount
        }
        return output.toString()
    }

    private fun utf8ByteLength(codePoint: Int): Int = when {
        codePoint <= 0x7F -> 1
        codePoint <= 0x7FF -> 2
        codePoint <= 0xFFFF -> 3
        else -> 4
    }

    private data class IcsProperty(
        val name: String,
        val params: Map<String, String>,
        val value: String
    )

    private data class ParsedDateTime(
        val epochMillis: Long,
        val zoneId: String,
        val isAllDay: Boolean
    )

    private data class ParsedComponent(
        val event: CalendarEvent,
        val baseUid: String,
        val recurrenceIdMillis: Long?,
        val isCancelled: Boolean
    )

    private class EventBuilder(private val isTask: Boolean) {
        val componentName: String = if (isTask) "VTODO" else "VEVENT"

        private var uid: String? = null
        private var summary: String = ""
        private var description: String = ""
        private var location: String = ""
        private var dtStart: ParsedDateTime? = null
        private var dtEnd: ParsedDateTime? = null
        private var due: ParsedDateTime? = null
        private var durationMillis: Long? = null
        private var recurrenceId: ParsedDateTime? = null
        private var rrule: String? = null
        private val exdates = ArrayList<Long>()
        private val rdates = ArrayList<Long>()
        private val attendees = ArrayList<String>()
        private var reminderMinutes: Int? = null
        private var isCompleted: Boolean = false
        private var isCancelled: Boolean = false

        fun matchesComponent(name: String): Boolean = name == componentName

        fun recordTrigger(minutes: Int?) {
            if (minutes != null && reminderMinutes == null) {
                reminderMinutes = minutes
            }
        }

        fun applyProperty(property: IcsProperty, defaultZone: ZoneId) {
            when (property.name) {
                "UID" -> uid = sanitizeSingleLine(unescapeText(property.value))
                "SUMMARY" -> summary = unescapeText(property.value)
                "DESCRIPTION" -> description = unescapeText(property.value)
                "LOCATION" -> location = unescapeText(property.value)
                "DTSTART" -> dtStart = parseTemporal(property.value, property.params, defaultZone)
                "DTEND" -> dtEnd = parseTemporal(property.value, property.params, defaultZone)
                "DUE" -> due = parseTemporal(property.value, property.params, defaultZone)
                "DURATION" -> durationMillis = parseDurationMillis(property.value)
                "RECURRENCE-ID" -> recurrenceId = parseTemporal(property.value, property.params, defaultZone)
                "RRULE" -> rrule = sanitizeSingleLine(property.value).ifEmpty { null }
                "EXDATE" -> appendDateList(exdates, MAX_EXDATES_PER_EVENT, property, defaultZone)
                "RDATE" -> appendDateList(rdates, MAX_RDATES_PER_EVENT, property, defaultZone)
                "ATTENDEE" -> {
                    if (attendees.size < MAX_ATTENDEES_PER_EVENT) {
                        val address = stripMailto(sanitizeSingleLine(unescapeText(property.value)))
                        if (address.isNotEmpty()) {
                            attendees.add(address)
                        }
                    }
                }
                "STATUS" -> {
                    val normalized = sanitizeSingleLine(property.value).uppercase(Locale.ROOT)
                    if (normalized == "CANCELLED" || normalized == "CANCELED") {
                        isCancelled = true
                    } else if (isTask && normalized == "COMPLETED") {
                        isCompleted = true
                    }
                }
            }
        }

        private fun appendDateList(
            target: MutableList<Long>,
            maxEntries: Int,
            property: IcsProperty,
            defaultZone: ZoneId
        ) {
            if (target.size >= maxEntries) return
            val fallbackZone = dtStart?.zoneId?.let { resolveZoneId(it, defaultZone) } ?: defaultZone
            val raw = property.value
            var start = 0
            while (start <= raw.length && target.size < maxEntries) {
                val comma = raw.indexOf(',', start)
                val end = if (comma >= 0) comma else raw.length
                val token = raw.substring(start, end)
                val slash = token.indexOf('/')
                val startToken = (if (slash >= 0) token.substring(0, slash) else token).trim()
                if (startToken.isNotEmpty()) {
                    parseTemporal(startToken, property.params, fallbackZone)?.let { parsed ->
                        target.add(parsed.epochMillis)
                    }
                }
                if (comma < 0) break
                start = comma + 1
            }
        }

        fun build(
            defaultCalendarId: String,
            defaultZone: ZoneId
        ): ParsedComponent? {
            val start = dtStart ?: due ?: recurrenceId ?: return null
            val resolvedEnd = resolveEndMillis(start, defaultZone)
            val baseUid = uid?.takeIf { it.isNotBlank() } ?: deterministicUid(
                summary = summary,
                dtStartEpochMillis = recurrenceId?.epochMillis ?: start.epochMillis,
                dtEndEpochMillis = resolvedEnd,
                rrule = rrule
            )

            val event = CalendarEvent(
                id = baseUid,
                uid = baseUid,
                calendarId = defaultCalendarId,
                title = summary,
                description = description,
                location = location,
                startEpochMillis = start.epochMillis,
                endEpochMillis = resolvedEnd,
                timeZoneId = start.zoneId,
                isAllDay = start.isAllDay,
                rrule = rrule,
                exdates = exdates.toList(),
                rdates = rdates.toList(),
                reminderMinutes = reminderMinutes,
                isTask = isTask,
                isCompleted = isCompleted,
                attendees = attendees.toList(),
                source = CalendarSource.LOCAL
            )
            return ParsedComponent(
                event = event,
                baseUid = baseUid,
                recurrenceIdMillis = recurrenceId?.epochMillis,
                isCancelled = isCancelled
            )
        }

        private fun resolveEndMillis(start: ParsedDateTime, defaultZone: ZoneId): Long {
            val explicitEnd = if (isTask) due ?: dtEnd else dtEnd ?: due
            if (explicitEnd != null) {
                if (explicitEnd.epochMillis > start.epochMillis) return explicitEnd.epochMillis
                if (explicitEnd.epochMillis == start.epochMillis && !start.isAllDay) return explicitEnd.epochMillis
            }
            val duration = durationMillis
            if (duration != null && duration >= 0L) {
                return try {
                    Math.addExact(start.epochMillis, duration)
                } catch (_: ArithmeticException) {
                    defaultEndMillis(start, defaultZone)
                }
            }
            return defaultEndMillis(start, defaultZone)
        }

        private fun defaultEndMillis(start: ParsedDateTime, defaultZone: ZoneId): Long =
            if (start.isAllDay) {
                val zone = resolveZoneId(start.zoneId, defaultZone)
                Instant.ofEpochMilli(start.epochMillis)
                    .atZone(zone)
                    .toLocalDate()
                    .plusDays(DEFAULT_ALL_DAY_DURATION_DAYS)
                    .atStartOfDay(zone)
                    .toInstant()
                    .toEpochMilli()
            } else {
                start.epochMillis + DEFAULT_TIMED_DURATION_MILLIS
            }
    }
}
