package team.pharos.calendar.core

import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 * Pure-Kotlin RFC 5545 (iCalendar) codec supporting `VEVENT`, `VTODO`, and `VALARM`.
 */
object IcsCodec {
    const val MAX_ICS_BYTES = 4 * 1024 * 1024

    private const val MAX_LINE_BYTES = 75
    private const val CRLF = "\r\n"
    private const val UTF8_BOM_CHAR = '\uFEFF'
    private const val DEFAULT_PROD_ID = "-//Pharos Team//PharosCalendar//EN"
    private const val DEFAULT_CALENDAR_ID = "local:1"
    private const val DEFAULT_TIMED_DURATION_MILLIS = 60L * 60L * 1000L
    private const val DEFAULT_ALL_DAY_DURATION_DAYS = 1L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3600L
    private const val SECONDS_PER_DAY = 86_400L
    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 1440

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val LOCAL_DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val LOCAL_DATE_TIME_SHORT_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm")
    private val UTC_DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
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

        val text = decodeUtf8StrippingBom(bytes)
        val lines = unfoldLines(text)
        val events = ArrayList<CalendarEvent>()
        val seenIds = HashMap<String, Int>()
        val componentStack = ArrayDeque<String>()
        var currentBuilder: EventBuilder? = null
        var inAlarm = false

        for (line in lines) {
            val property = parseContentLine(line) ?: continue
            when (property.name) {
                "BEGIN" -> {
                    val component = property.value.trim().uppercase()
                    componentStack.addLast(component)
                    if (currentBuilder == null && (component == "VEVENT" || component == "VTODO")) {
                        currentBuilder = EventBuilder(isTask = component == "VTODO")
                    } else if (currentBuilder != null && component == "VALARM") {
                        inAlarm = true
                    }
                }

                "END" -> {
                    val component = property.value.trim().uppercase()
                    if (component == "VALARM" && inAlarm) {
                        inAlarm = false
                    } else if (
                        currentBuilder != null &&
                        (component == "VEVENT" || component == "VTODO") &&
                        currentBuilder.matchesComponent(component)
                    ) {
                        currentBuilder.build(defaultCalendarId, defaultZone, seenIds)?.let(events::add)
                        currentBuilder = null
                        inAlarm = false
                    }
                    popComponent(componentStack, component)
                }

                else -> {
                    val builder = currentBuilder ?: continue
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

        return events
    }

    fun serialize(
        events: List<CalendarEvent>,
        prodId: String = DEFAULT_PROD_ID
    ): ByteArray {
        val output = StringBuilder()
        var totalBytes = 0

        fun emitLine(rawLine: String) {
            val folded = foldLine(rawLine)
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
        val component = if (event.isTask) "VTODO" else "VEVENT"
        val zone = resolveZoneId(event.timeZoneId, ZoneOffset.UTC)
        val isUtc = isUtcZone(zone)
        val uid = event.uid.ifBlank { "pharos-${UUID.randomUUID()}" }

        emitLine("BEGIN:$component")
        emitLine("UID:${escapeText(sanitizeSingleLine(uid))}")
        emitLine("DTSTAMP:${formatUtc(event.startEpochMillis)}")

        if (event.isAllDay) {
            val startDate = Instant.ofEpochMilli(event.startEpochMillis).atZone(zone).toLocalDate()
            val candidateEndDate = Instant.ofEpochMilli(event.endEpochMillis).atZone(zone).toLocalDate()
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

    private fun decodeUtf8StrippingBom(bytes: ByteArray): String {
        val hasBomBytes = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        val decoded = if (hasBomBytes) {
            String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        } else {
            String(bytes, StandardCharsets.UTF_8)
        }
        return if (decoded.startsWith(UTF8_BOM_CHAR)) decoded.substring(1) else decoded
    }

    private fun unfoldLines(text: String): List<String> {
        val lines = ArrayList<String>()
        val current = StringBuilder()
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
                    lines.add(current.toString())
                    current.setLength(0)
                }
                index = nextIndex
            } else {
                current.append(ch)
                index++
            }
        }
        if (current.isNotEmpty()) {
            lines.add(current.toString())
        }
        return lines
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
        val headerParts = splitRespectingQuotes(header, ';')
        val name = headerParts.firstOrNull()?.trim()?.uppercase().orEmpty()
        if (name.isEmpty()) return null

        val params = LinkedHashMap<String, String>()
        for (i in 1 until headerParts.size) {
            val rawParam = headerParts[i]
            val eqIndex = rawParam.indexOf('=')
            if (eqIndex <= 0) continue
            val paramName = rawParam.substring(0, eqIndex).trim().uppercase()
            val paramValue = rawParam.substring(eqIndex + 1).trim().trim('"')
            if (paramName.isNotEmpty()) {
                params[paramName] = paramValue
            }
        }
        return IcsProperty(name = name, params = params, value = value)
    }

    private fun splitRespectingQuotes(input: String, delimiter: Char): List<String> {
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
            val zone = params["TZID"]?.let { resolveZoneId(it, defaultZone) } ?: defaultZone
            return ParsedDateTime(
                epochMillis = date.atStartOfDay(zone).toInstant().toEpochMilli(),
                zoneId = zone.id,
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
                isAllDay -> Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().format(DATE_FORMAT)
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

    private fun resolveZoneId(rawZoneId: String, fallback: ZoneId): ZoneId {
        val cleaned = sanitizeSingleLine(rawZoneId).trim().trim('"')
        if (cleaned.isEmpty()) return fallback
        return try {
            ZoneId.of(cleaned)
        } catch (_: Exception) {
            fallback
        }
    }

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

    private fun unescapeText(raw: String): String {
        val result = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                when (next) {
                    '\\' -> result.append('\\')
                    'n', 'N' -> result.append('\n')
                    ',' -> result.append(',')
                    ';' -> result.append(';')
                    else -> {
                        result.append('\\')
                        if (!isDisallowedControlChar(next, allowNewline = true)) {
                            result.append(next)
                        }
                    }
                }
                i += 2
            } else {
                if (!isDisallowedControlChar(ch, allowNewline = true)) {
                    result.append(ch)
                }
                i++
            }
        }
        return result.toString()
    }

    private fun escapeText(raw: String): String {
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
                }
                ch == '\n' -> result.append("\\n")
                ch == '\\' -> result.append("\\\\")
                ch == ';' -> result.append("\\;")
                ch == ',' -> result.append("\\,")
                !isDisallowedControlChar(ch, allowNewline = false) -> result.append(ch)
            }
            i++
        }
        return result.toString()
    }

    private fun sanitizeSingleLine(raw: String): String {
        val result = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch == '\r' || ch == '\n' -> result.append(' ')
                !isDisallowedControlChar(ch, allowNewline = false) -> result.append(ch)
            }
        }
        return result.toString().trim()
    }

    private fun sanitizeParamValue(raw: String): String =
        sanitizeSingleLine(raw).replace("\"", "").replace(";", "").replace(":", "")

    private fun isDisallowedControlChar(ch: Char, allowNewline: Boolean): Boolean {
        val code = ch.code
        if (code == '\t'.code) return false
        if (allowNewline && code == '\n'.code) return false
        return code in 0x00..0x1F || code == 0x7F
    }

    private fun foldLine(line: String): String {
        val output = StringBuilder(line.length + 16)
        var lineBytes = 0
        var index = 0
        while (index < line.length) {
            val codePoint = Character.codePointAt(line, index)
            val charCount = Character.charCount(codePoint)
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
        private var rrule: String? = null
        private val exdates = ArrayList<Long>()
        private val rdates = ArrayList<Long>()
        private val attendees = ArrayList<String>()
        private var reminderMinutes: Int? = null
        private var isCompleted: Boolean = false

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
                "RRULE" -> rrule = sanitizeSingleLine(property.value).ifEmpty { null }
                "EXDATE" -> appendDateList(exdates, property, defaultZone)
                "RDATE" -> appendDateList(rdates, property, defaultZone)
                "ATTENDEE" -> {
                    val address = stripMailto(sanitizeSingleLine(unescapeText(property.value)))
                    if (address.isNotEmpty()) {
                        attendees.add(address)
                    }
                }
                "STATUS" -> {
                    if (isTask && property.value.trim().equals("COMPLETED", ignoreCase = true)) {
                        isCompleted = true
                    }
                }
            }
        }

        private fun appendDateList(
            target: MutableList<Long>,
            property: IcsProperty,
            defaultZone: ZoneId
        ) {
            val fallbackZone = dtStart?.zoneId?.let { resolveZoneId(it, defaultZone) } ?: defaultZone
            val items = property.value.split(',')
            for (item in items) {
                val startToken = item.substringBefore('/').trim()
                parseTemporal(startToken, property.params, fallbackZone)?.let { parsed ->
                    target.add(parsed.epochMillis)
                }
            }
        }

        fun build(
            defaultCalendarId: String,
            defaultZone: ZoneId,
            seenIds: MutableMap<String, Int>
        ): CalendarEvent? {
            val start = dtStart ?: due ?: return null
            val resolvedEnd = resolveEndMillis(start, defaultZone)
            val resolvedUid = uid?.takeIf { it.isNotBlank() } ?: "pharos-${UUID.randomUUID()}"
            val occurrence = seenIds.getOrDefault(resolvedUid, 0)
            seenIds[resolvedUid] = occurrence + 1
            val resolvedId = if (occurrence == 0) resolvedUid else "$resolvedUid#$occurrence"

            return CalendarEvent(
                id = resolvedId,
                uid = resolvedUid,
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
