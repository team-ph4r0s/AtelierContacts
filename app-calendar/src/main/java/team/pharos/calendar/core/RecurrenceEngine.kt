package team.pharos.calendar.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.zone.ZoneRules
import java.util.Locale

enum class RRuleFreq {
    DAILY,
    WEEKLY,
    MONTHLY,
    YEARLY
}

data class RRuleWeekday(
    val ordinal: Int?,
    val dayOfWeek: DayOfWeek
)

data class ParsedRRule(
    val freq: RRuleFreq,
    val interval: Int = 1,
    val count: Int? = null,
    val untilEpochMillis: Long? = null,
    val byDay: List<RRuleWeekday> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val wkst: DayOfWeek = DayOfWeek.MONDAY,
    val bySetPos: List<Int> = emptyList(),
    val untilLocalDate: LocalDate? = null,
    val untilLocalDateTime: LocalDateTime? = null
)

internal const val RRULE_MAX_INTERVAL = 1_000
internal const val RRULE_MAX_COUNT = 10_000
internal const val RRULE_MAX_CANDIDATE_STEPS = 2_000
internal const val RRULE_MAX_COUNT_CANDIDATE_STEPS = RRULE_MAX_COUNT
internal const val RRULE_MAX_TOTAL_CANDIDATES = 20_000
internal const val RRULE_MAX_OCCURRENCES_PER_EVENT = RRULE_MAX_COUNT
internal const val RRULE_MAX_CONSECUTIVE_EMPTY_PERIODS = 3_000
internal const val RRULE_MAX_LENGTH = 512
internal const val RRULE_MAX_BY_MONTH_ENTRIES = 12
internal const val RRULE_MAX_BY_MONTH_DAY_ENTRIES = 62
internal const val RRULE_MAX_BY_DAY_ENTRIES = 64
internal const val RRULE_MAX_BY_SET_POS_ENTRIES = 64
internal const val RRULE_MIN_UNTIL_YEAR = 1900
internal const val RRULE_MAX_UNTIL_YEAR = 2200

private const val MAX_RRULE_CACHE_SIZE = 256
private const val MAX_EXDATES_RDATES = 5_000
private const val MAX_ALL_DAY_DURATION_DAYS = 3_660L
private const val MAX_EVENT_SPAN_DAYS = 3_660L
private const val WINDOW_BUFFER_DAYS = 2L
private const val MIN_MONTH = 1
private const val MAX_MONTH = 12
private const val MIN_MONTH_DAY = -31
private const val MAX_MONTH_DAY = 31
private const val MIN_ORDINAL = -53
private const val MAX_ORDINAL = 53
private const val MIN_SET_POS = -366
private const val MAX_SET_POS = 366
private const val END_OF_DAY_MILLIS_NANOS = 999_000_000
private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_DAY = 86_400L
private const val MILLIS_PER_DAY = 86_400_000L
private const val NANOS_PER_MILLI = 1_000_000L
private const val MIN_SUPPORTED_YEAR = 1
private const val MAX_SUPPORTED_YEAR = 9999

private val MIN_SUPPORTED_DATE: LocalDate = LocalDate.of(MIN_SUPPORTED_YEAR, 1, 1)
private val MAX_SUPPORTED_DATE: LocalDate = LocalDate.of(MAX_SUPPORTED_YEAR, 12, 31)
private val MIN_SUPPORTED_EPOCH_MILLIS: Long =
    MIN_SUPPORTED_DATE.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
private val MAX_SUPPORTED_EPOCH_MILLIS: Long =
    MAX_SUPPORTED_DATE.atTime(23, 59, 59, END_OF_DAY_MILLIS_NANOS).toInstant(ZoneOffset.UTC).toEpochMilli()

private val MIN_UNTIL_DATE: LocalDate = LocalDate.of(RRULE_MIN_UNTIL_YEAR, 1, 1)
private val MAX_UNTIL_DATE: LocalDate = LocalDate.of(RRULE_MAX_UNTIL_YEAR, 12, 31)
private val MIN_UNTIL_DATETIME: LocalDateTime = LocalDateTime.of(RRULE_MIN_UNTIL_YEAR, 1, 1, 0, 0, 0)
private val MAX_UNTIL_DATETIME: LocalDateTime = LocalDateTime.of(RRULE_MAX_UNTIL_YEAR, 12, 31, 23, 59, 59)
private val MIN_UNTIL_EPOCH_MILLIS: Long = MIN_UNTIL_DATETIME.toInstant(ZoneOffset.UTC).toEpochMilli()
private val MAX_UNTIL_EPOCH_MILLIS: Long = MAX_UNTIL_DATETIME.toInstant(ZoneOffset.UTC).toEpochMilli()

private val BASIC_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)
private val BASIC_DATETIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)
private val SUMMARY_DATE_RU: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)
private val SUMMARY_DATE_EN: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

private val WEEKDAYS_SET = setOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY
)
private val WEEKENDS_SET = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

private const val KEY_BIT_FREQ = 1 shl 0
private const val KEY_BIT_INTERVAL = 1 shl 1
private const val KEY_BIT_COUNT = 1 shl 2
private const val KEY_BIT_UNTIL = 1 shl 3
private const val KEY_BIT_BYDAY = 1 shl 4
private const val KEY_BIT_BYMONTHDAY = 1 shl 5
private const val KEY_BIT_BYMONTH = 1 shl 6
private const val KEY_BIT_BYSETPOS = 1 shl 7
private const val KEY_BIT_WKST = 1 shl 8

private val rruleParseCache = object : LinkedHashMap<String, ParsedRRule>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ParsedRRule>?): Boolean {
        return size > MAX_RRULE_CACHE_SIZE
    }
}

private val LOCAL_DATE_COMPARATOR = Comparator<LocalDate> { a, b -> a.compareTo(b) }

private val OCCURRENCE_COMPARATOR = Comparator<ExpandedOccurrence> { a, b ->
    var cmp = a.displayDate.compareTo(b.displayDate)
    if (cmp != 0) return@Comparator cmp
    if (a.isAllDay != b.isAllDay) return@Comparator if (a.isAllDay) -1 else 1
    cmp = a.startEpochMillis.compareTo(b.startEpochMillis)
    if (cmp != 0) return@Comparator cmp
    a.event.title.lowercase(Locale.ROOT).compareTo(b.event.title.lowercase(Locale.ROOT))
}

fun parseRRule(raw: String?): ParsedRRule? {
    if (raw.isNullOrBlank() || raw.length > RRULE_MAX_LENGTH) return null
    synchronized(rruleParseCache) {
        rruleParseCache[raw]?.let { return it }
    }

    val parsed = parseRRuleUncached(raw) ?: return null
    synchronized(rruleParseCache) {
        rruleParseCache[raw] = parsed
    }
    return parsed
}

private fun parseRRuleUncached(raw: String): ParsedRRule? {
    var start = skipWhitespaceForward(raw, 0, raw.length)
    val end = skipWhitespaceBackward(raw, start, raw.length)
    if (start >= end) return null

    if (end - start >= 6 && raw.regionMatches(start, "RRULE:", 0, 6, ignoreCase = true)) {
        start = skipWhitespaceForward(raw, start + 6, end)
    }
    if (start >= end) return null

    var seenKeys = 0
    var freq: RRuleFreq? = null
    var interval = 1
    var count: Int? = null
    var untilParsed: ParsedUntilSpec? = null
    var byDay: List<RRuleWeekday> = emptyList()
    var byMonthDay: List<Int> = emptyList()
    var byMonth: List<Int> = emptyList()
    var bySetPos: List<Int> = emptyList()
    var wkst: DayOfWeek = DayOfWeek.MONDAY

    var pos = start
    while (pos <= end) {
        var semi = raw.indexOf(';', pos)
        if (semi < 0 || semi > end) semi = end

        val segStart = skipWhitespaceForward(raw, pos, semi)
        val segEnd = skipWhitespaceBackward(raw, segStart, semi)
        if (segStart < segEnd) {
            val eqIdx = indexOfCharInRange(raw, '=', segStart, segEnd)
            if (eqIdx <= segStart || eqIdx >= segEnd - 1) return null

            val keyStart = segStart
            val keyEnd = skipWhitespaceBackward(raw, keyStart, eqIdx)
            val valStart = skipWhitespaceForward(raw, eqIdx + 1, segEnd)
            val valEnd = segEnd
            if (keyStart >= keyEnd || valStart >= valEnd) return null

            val keyLen = keyEnd - keyStart
            when {
                keyLen == 4 && raw.regionMatches(keyStart, "FREQ", 0, 4, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_FREQ) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_FREQ
                    freq = parseFreqRange(raw, valStart, valEnd) ?: return null
                }
                keyLen == 8 && raw.regionMatches(keyStart, "INTERVAL", 0, 8, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_INTERVAL) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_INTERVAL
                    val parsed = parseIntRange(raw, valStart, valEnd) ?: return null
                    if (parsed !in 1..RRULE_MAX_INTERVAL) return null
                    interval = parsed
                }
                keyLen == 5 && raw.regionMatches(keyStart, "COUNT", 0, 5, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_COUNT) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_COUNT
                    val parsed = parseIntRange(raw, valStart, valEnd) ?: return null
                    if (parsed !in 1..RRULE_MAX_COUNT) return null
                    count = parsed
                }
                keyLen == 5 && raw.regionMatches(keyStart, "UNTIL", 0, 5, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_UNTIL) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_UNTIL
                    untilParsed = parseUntilSpecRange(raw, valStart, valEnd) ?: return null
                }
                keyLen == 5 && raw.regionMatches(keyStart, "BYDAY", 0, 5, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_BYDAY) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_BYDAY
                    byDay = parseByDayListRange(raw, valStart, valEnd, RRULE_MAX_BY_DAY_ENTRIES) ?: return null
                }
                keyLen == 10 && raw.regionMatches(keyStart, "BYMONTHDAY", 0, 10, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_BYMONTHDAY) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_BYMONTHDAY
                    byMonthDay = parseIntListRange(
                        raw = raw,
                        start = valStart,
                        end = valEnd,
                        min = MIN_MONTH_DAY,
                        max = MAX_MONTH_DAY,
                        allowZero = false,
                        maxEntries = RRULE_MAX_BY_MONTH_DAY_ENTRIES
                    ) ?: return null
                }
                keyLen == 7 && raw.regionMatches(keyStart, "BYMONTH", 0, 7, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_BYMONTH) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_BYMONTH
                    byMonth = parseIntListRange(
                        raw = raw,
                        start = valStart,
                        end = valEnd,
                        min = MIN_MONTH,
                        max = MAX_MONTH,
                        allowZero = false,
                        maxEntries = RRULE_MAX_BY_MONTH_ENTRIES
                    ) ?: return null
                }
                keyLen == 8 && raw.regionMatches(keyStart, "BYSETPOS", 0, 8, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_BYSETPOS) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_BYSETPOS
                    bySetPos = parseIntListRange(
                        raw = raw,
                        start = valStart,
                        end = valEnd,
                        min = MIN_SET_POS,
                        max = MAX_SET_POS,
                        allowZero = false,
                        maxEntries = RRULE_MAX_BY_SET_POS_ENTRIES
                    ) ?: return null
                }
                keyLen == 4 && raw.regionMatches(keyStart, "WKST", 0, 4, ignoreCase = true) -> {
                    if ((seenKeys and KEY_BIT_WKST) != 0) return null
                    seenKeys = seenKeys or KEY_BIT_WKST
                    wkst = parseDayCodeRange(raw, valStart, valEnd) ?: return null
                }
            }
        }

        if (semi >= end) break
        pos = semi + 1
    }

    val resolvedFreq = freq ?: return null
    return ParsedRRule(
        freq = resolvedFreq,
        interval = interval,
        count = count,
        untilEpochMillis = untilParsed?.epochMillis,
        byDay = byDay,
        byMonthDay = byMonthDay,
        byMonth = byMonth,
        wkst = wkst,
        bySetPos = bySetPos,
        untilLocalDate = untilParsed?.localDate,
        untilLocalDateTime = untilParsed?.localDateTime
    )
}

internal fun isImpossibleRRule(rule: ParsedRRule): Boolean {
    if (rule.byMonth.isNotEmpty() && rule.byMonthDay.isNotEmpty()) {
        var anyPairPossible = false
        for (i in rule.byMonth.indices) {
            val maxLen = maxMonthLength(rule.byMonth[i])
            if (maxLen <= 0) continue
            for (j in rule.byMonthDay.indices) {
                val day = rule.byMonthDay[j]
                val absDay = if (day >= 0) day else -day
                if (absDay in 1..maxLen) {
                    anyPairPossible = true
                    break
                }
            }
            if (anyPairPossible) break
        }
        if (!anyPairPossible) return true
    }

    if (rule.byDay.isNotEmpty() &&
        (rule.freq == RRuleFreq.MONTHLY || (rule.freq == RRuleFreq.YEARLY && rule.byMonth.isNotEmpty()))
    ) {
        var anyMonthlyWeekdayPossible = false
        for (i in rule.byDay.indices) {
            val ord = rule.byDay[i].ordinal
            if (ord == null || (ord in -5..5 && ord != 0)) {
                anyMonthlyWeekdayPossible = true
                break
            }
        }
        if (!anyMonthlyWeekdayPossible) return true
    }

    if (rule.bySetPos.isNotEmpty()) {
        val maxPeriodCandidates = when (rule.freq) {
            RRuleFreq.DAILY -> 1
            RRuleFreq.WEEKLY -> 7
            RRuleFreq.MONTHLY -> 31
            RRuleFreq.YEARLY -> 366
        }
        var anySetPosPossible = false
        for (i in rule.bySetPos.indices) {
            val pos = rule.bySetPos[i]
            val absPos = if (pos >= 0) pos else -pos
            if (absPos in 1..maxPeriodCandidates) {
                anySetPosPossible = true
                break
            }
        }
        if (!anySetPosPossible) return true
    }

    return false
}

internal fun resolveOccurrenceStartMillis(
    date: LocalDate,
    time: LocalTime,
    zone: ZoneId,
    preferredOffset: ZoneOffset? = null
): Long = toOccurrenceStartMillisSlow(date, time, zone, zone.rules, preferredOffset)

fun formatRRule(rule: ParsedRRule): String {
    val parts = ArrayList<String>(8)
    parts += "FREQ=${rule.freq.name}"
    val safeInterval = rule.interval.coerceIn(1, RRULE_MAX_INTERVAL)
    if (safeInterval != 1) {
        parts += "INTERVAL=$safeInterval"
    }
    rule.count?.let { count ->
        parts += "COUNT=${count.coerceIn(1, RRULE_MAX_COUNT)}"
    }
    when {
        rule.untilLocalDate != null -> {
            val clamped = clampUntilDate(rule.untilLocalDate)
            parts += "UNTIL=${clamped.format(BASIC_DATE_FORMAT)}"
        }
        rule.untilLocalDateTime != null -> {
            val clamped = clampUntilDateTime(rule.untilLocalDateTime)
            parts += "UNTIL=${clamped.format(BASIC_DATETIME_FORMAT)}"
        }
        rule.untilEpochMillis != null -> {
            parts += "UNTIL=${formatUntilUtc(rule.untilEpochMillis)}"
        }
    }
    if (rule.byMonth.isNotEmpty()) {
        parts += "BYMONTH=${rule.byMonth.joinToString(",")}"
    }
    if (rule.byMonthDay.isNotEmpty()) {
        parts += "BYMONTHDAY=${rule.byMonthDay.joinToString(",")}"
    }
    if (rule.byDay.isNotEmpty()) {
        parts += "BYDAY=${rule.byDay.joinToString(",") { formatRRuleWeekday(it) }}"
    }
    if (rule.bySetPos.isNotEmpty()) {
        parts += "BYSETPOS=${rule.bySetPos.joinToString(",")}"
    }
    if (rule.wkst != DayOfWeek.MONDAY) {
        parts += "WKST=${dayCode(rule.wkst)}"
    }
    return parts.joinToString(";")
}

fun humanSummary(raw: String?, isRu: Boolean): String {
    val rule = parseRRule(raw) ?: return ""
    val base = if (isRu) summaryBaseRu(rule) else summaryBaseEn(rule)
    val limit = when {
        rule.count != null -> if (isRu) ", ${rule.count} ${pluralRuTimes(rule.count)}" else ", ${rule.count} time${if (rule.count == 1) "" else "s"}"
        rule.untilLocalDate != null -> {
            if (isRu) ", до ${rule.untilLocalDate.format(SUMMARY_DATE_RU)}" else ", until ${rule.untilLocalDate.format(SUMMARY_DATE_EN)}"
        }
        rule.untilLocalDateTime != null -> {
            val date = rule.untilLocalDateTime.toLocalDate()
            if (isRu) ", до ${date.format(SUMMARY_DATE_RU)}" else ", until ${date.format(SUMMARY_DATE_EN)}"
        }
        rule.untilEpochMillis != null -> {
            val clamped = rule.untilEpochMillis.coerceIn(MIN_UNTIL_EPOCH_MILLIS, MAX_UNTIL_EPOCH_MILLIS)
            val date = Instant.ofEpochMilli(clamped).atZone(ZoneOffset.UTC).toLocalDate()
            if (isRu) ", до ${date.format(SUMMARY_DATE_RU)}" else ", until ${date.format(SUMMARY_DATE_EN)}"
        }
        else -> ""
    }
    return base + limit
}

fun expandEvent(
    event: CalendarEvent,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    displayZone: ZoneId = ZoneId.systemDefault()
): List<ExpandedOccurrence> {
    if (windowEndDate.isBefore(windowStartDate)) return emptyList()
    val clampedStart = clampSupportedDate(windowStartDate)
    val clampedEnd = clampSupportedDate(windowEndDate)
    if (clampedEnd.isBefore(clampedStart)) return emptyList()

    val windowStartInstant = safeDateStartMillis(clampedStart, displayZone) ?: return emptyList()
    val windowEndExclusiveInstant = if (clampedEnd == MAX_SUPPORTED_DATE) {
        MAX_SUPPORTED_EPOCH_MILLIS
    } else {
        safeDateStartMillis(clampedEnd.plusDays(1L), displayZone) ?: MAX_SUPPORTED_EPOCH_MILLIS
    }

    val result = ArrayList<ExpandedOccurrence>(4)
    expandEventInto(
        event = event,
        windowStartDate = clampedStart,
        windowEndDate = clampedEnd,
        displayZone = displayZone,
        windowStartInstant = windowStartInstant,
        windowEndExclusiveInstant = windowEndExclusiveInstant,
        out = result
    )
    return result
}

fun expandAll(
    events: List<CalendarEvent>,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    displayZone: ZoneId = ZoneId.systemDefault()
): List<ExpandedOccurrence> {
    if (events.isEmpty() || windowEndDate.isBefore(windowStartDate)) return emptyList()
    val clampedStart = clampSupportedDate(windowStartDate)
    val clampedEnd = clampSupportedDate(windowEndDate)
    if (clampedEnd.isBefore(clampedStart)) return emptyList()

    val windowStartInstant = safeDateStartMillis(clampedStart, displayZone) ?: return emptyList()
    val windowEndExclusiveInstant = if (clampedEnd == MAX_SUPPORTED_DATE) {
        MAX_SUPPORTED_EPOCH_MILLIS
    } else {
        safeDateStartMillis(clampedEnd.plusDays(1L), displayZone) ?: MAX_SUPPORTED_EPOCH_MILLIS
    }

    val result = ArrayList<ExpandedOccurrence>(events.size)
    for (i in events.indices) {
        expandEventInto(
            event = events[i],
            windowStartDate = clampedStart,
            windowEndDate = clampedEnd,
            displayZone = displayZone,
            windowStartInstant = windowStartInstant,
            windowEndExclusiveInstant = windowEndExclusiveInstant,
            out = result
        )
    }
    if (result.size > 1) {
        result.sortWith(OCCURRENCE_COMPARATOR)
    }
    return result
}

private fun expandEventInto(
    event: CalendarEvent,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    displayZone: ZoneId,
    windowStartInstant: Long,
    windowEndExclusiveInstant: Long,
    out: MutableList<ExpandedOccurrence>
) {
    if (event.startEpochMillis !in MIN_SUPPORTED_EPOCH_MILLIS..MAX_SUPPORTED_EPOCH_MILLIS) return

    val eventZone = resolveZone(event.timeZoneId, displayZone)
    val durationMillis = if (event.isAllDay) 0L else safeDurationMillis(event.startEpochMillis, event.endEpochMillis)
    val allDayDurationDays = if (event.isAllDay) computeAllDayDurationDays(event, eventZone) else 1L
    val maxOutSize = out.size + RRULE_MAX_OCCURRENCES_PER_EVENT

    val hasExdates = event.exdates.isNotEmpty()
    val exdateMatcher = if (hasExdates) {
        val baseLocalTime = Instant.ofEpochMilli(event.startEpochMillis).atZone(eventZone).toLocalTime()
        val baseUtcTime = Instant.ofEpochMilli(event.startEpochMillis).atZone(ZoneOffset.UTC).toLocalTime()
        buildExdateMatcher(
            exdates = event.exdates,
            eventZone = eventZone,
            isAllDay = event.isAllDay,
            baseLocalTime = baseLocalTime,
            baseUtcTime = baseUtcTime
        )
    } else {
        null
    }

    val rule = parseRRule(event.rrule)
    val hasRdates = event.rdates.isNotEmpty()

    // Fast path for non-recurring events without RDATEs.
    if (rule == null && !hasRdates) {
        emitSingleOccurrence(
            event = event,
            occStart = event.startEpochMillis,
            durationMillis = durationMillis,
            allDayDurationDays = allDayDurationDays,
            eventZone = eventZone,
            displayZone = displayZone,
            windowStartDate = windowStartDate,
            windowEndDate = windowEndDate,
            windowStartInstant = windowStartInstant,
            windowEndExclusiveInstant = windowEndExclusiveInstant,
            exdateMatcher = exdateMatcher,
            isRDateOnly = false,
            emittedKeys = null,
            maxOutSize = maxOutSize,
            out = out
        )
        return
    }

    val ruleStarts = if (rule == null) {
        listOf(event.startEpochMillis)
    } else {
        generateRuleStartMillis(
            event = event,
            rule = rule,
            eventZone = eventZone,
            windowStartDate = windowStartDate,
            windowEndDate = windowEndDate,
            durationMillis = durationMillis,
            allDayDurationDays = allDayDurationDays
        )
    }

    val emittedKeys = HashSet<String>(minOf(ruleStarts.size + event.rdates.size, 64).coerceAtLeast(8))

    if (!hasRdates) {
        for (i in ruleStarts.indices) {
            if (out.size >= maxOutSize) break
            emitSingleOccurrence(
                event = event,
                occStart = ruleStarts[i],
                durationMillis = durationMillis,
                allDayDurationDays = allDayDurationDays,
                eventZone = eventZone,
                displayZone = displayZone,
                windowStartDate = windowStartDate,
                windowEndDate = windowEndDate,
                windowStartInstant = windowStartInstant,
                windowEndExclusiveInstant = windowEndExclusiveInstant,
                exdateMatcher = exdateMatcher,
                isRDateOnly = false,
                emittedKeys = emittedKeys,
                maxOutSize = maxOutSize,
                out = out
            )
        }
        return
    }

    val rdateLimit = minOf(event.rdates.size, MAX_EXDATES_RDATES)
    val ruleStartSet = HashSet<Long>(ruleStarts.size * 2 + 1)
    val mergedStarts = ArrayList<Long>(ruleStarts.size + rdateLimit)
    for (i in ruleStarts.indices) {
        val ts = ruleStarts[i]
        if (ruleStartSet.add(ts)) {
            mergedStarts.add(ts)
        }
    }
    val seenMerged = HashSet<Long>(ruleStartSet)
    for (i in 0 until rdateLimit) {
        val rdate = event.rdates[i]
        if (rdate in MIN_SUPPORTED_EPOCH_MILLIS..MAX_SUPPORTED_EPOCH_MILLIS && seenMerged.add(rdate)) {
            mergedStarts.add(rdate)
        }
    }
    if (mergedStarts.size > 1) {
        mergedStarts.sort()
    }

    for (i in mergedStarts.indices) {
        if (out.size >= maxOutSize) break
        val occStart = mergedStarts[i]
        val isRDateOnly = occStart !in ruleStartSet
        emitSingleOccurrence(
            event = event,
            occStart = occStart,
            durationMillis = durationMillis,
            allDayDurationDays = allDayDurationDays,
            eventZone = eventZone,
            displayZone = displayZone,
            windowStartDate = windowStartDate,
            windowEndDate = windowEndDate,
            windowStartInstant = windowStartInstant,
            windowEndExclusiveInstant = windowEndExclusiveInstant,
            exdateMatcher = exdateMatcher,
            isRDateOnly = isRDateOnly,
            emittedKeys = emittedKeys,
            maxOutSize = maxOutSize,
            out = out
        )
    }
}

private fun emitSingleOccurrence(
    event: CalendarEvent,
    occStart: Long,
    durationMillis: Long,
    allDayDurationDays: Long,
    eventZone: ZoneId,
    displayZone: ZoneId,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    windowStartInstant: Long,
    windowEndExclusiveInstant: Long,
    exdateMatcher: ExdateMatcher?,
    isRDateOnly: Boolean,
    emittedKeys: MutableSet<String>?,
    maxOutSize: Int,
    out: MutableList<ExpandedOccurrence>
) {
    if (event.isAllDay) {
        val occDate = resolveAllDayOccurrenceDate(occStart, eventZone)
        if (exdateMatcher != null && exdateMatcher.isExcludedAllDay(occStart, occDate)) return
        sliceAllDayOccurrence(
            event = event,
            startDate = occDate,
            durationDays = allDayDurationDays,
            eventZone = eventZone,
            windowStartDate = windowStartDate,
            windowEndDate = windowEndDate,
            emittedKeys = emittedKeys,
            maxOutSize = maxOutSize,
            out = out
        )
    } else {
        if (exdateMatcher != null && exdateMatcher.isExcludedTimed(occStart, eventZone, isRDateOnly)) return
        val occEnd = safeAddMillis(occStart, durationMillis)
        if (!overlapsWindow(occStart, occEnd, windowStartInstant, windowEndExclusiveInstant)) return
        sliceTimedOccurrence(
            event = event,
            occStart = occStart,
            occEnd = occEnd,
            displayZone = displayZone,
            windowStartDate = windowStartDate,
            windowEndDate = windowEndDate,
            emittedKeys = emittedKeys,
            maxOutSize = maxOutSize,
            out = out
        )
    }
}

private fun resolveZone(timeZoneId: String, fallback: ZoneId): ZoneId {
    return IcsCodec.resolveZoneId(timeZoneId, fallback)
}

private class ExdateMatcher(
    private val exactMillis: Set<Long>,
    private val exactSeconds: Set<Long>,
    private val localDates: Set<LocalDate>,
    private val dateOnlyLocalDates: Set<LocalDate>,
    private val dateOnlyUtcDates: Set<LocalDate>
) {
    fun isExcludedAllDay(occStart: Long, occDate: LocalDate): Boolean {
        if (occStart in exactMillis) return true
        if (Math.floorDiv(occStart, MILLIS_PER_SECOND) in exactSeconds) return true
        return occDate in localDates
    }

    fun isExcludedTimed(occStart: Long, eventZone: ZoneId, isFromRDateOnly: Boolean): Boolean {
        if (occStart in exactMillis) return true
        if (Math.floorDiv(occStart, MILLIS_PER_SECOND) in exactSeconds) return true
        if (isFromRDateOnly) return false
        if (dateOnlyLocalDates.isNotEmpty()) {
            val occDate = Instant.ofEpochMilli(occStart).atZone(eventZone).toLocalDate()
            if (occDate in dateOnlyLocalDates) return true
        }
        if (dateOnlyUtcDates.isNotEmpty()) {
            val occUtcDate = Instant.ofEpochMilli(occStart).atZone(ZoneOffset.UTC).toLocalDate()
            if (occUtcDate in dateOnlyUtcDates) return true
        }
        return false
    }
}

private fun buildExdateMatcher(
    exdates: List<Long>,
    eventZone: ZoneId,
    isAllDay: Boolean,
    baseLocalTime: LocalTime,
    baseUtcTime: LocalTime
): ExdateMatcher {
    val limit = minOf(exdates.size, MAX_EXDATES_RDATES)
    val exactMillis = HashSet<Long>(limit)
    val exactSeconds = HashSet<Long>(limit)
    val localDatesSet = if (isAllDay) HashSet<LocalDate>(limit) else null
    var dateOnlyLocalDates: HashSet<LocalDate>? = null
    var dateOnlyUtcDates: HashSet<LocalDate>? = null

    for (i in 0 until limit) {
        val ex = exdates[i]
        if (ex !in MIN_SUPPORTED_EPOCH_MILLIS..MAX_SUPPORTED_EPOCH_MILLIS) continue
        exactMillis += ex
        exactSeconds += Math.floorDiv(ex, MILLIS_PER_SECOND)
        if (localDatesSet != null) {
            localDatesSet += resolveAllDayOccurrenceDate(ex, eventZone)
        } else {
            val zdtLocal = Instant.ofEpochMilli(ex).atZone(eventZone)
            if (zdtLocal.toLocalTime() == LocalTime.MIDNIGHT && baseLocalTime != LocalTime.MIDNIGHT) {
                if (dateOnlyLocalDates == null) dateOnlyLocalDates = HashSet()
                dateOnlyLocalDates += zdtLocal.toLocalDate()
            }
            if (baseUtcTime != LocalTime.MIDNIGHT && Math.floorMod(ex, MILLIS_PER_DAY) == 0L) {
                val utcDate = Instant.ofEpochMilli(ex).atZone(ZoneOffset.UTC).toLocalDate()
                if (dateOnlyUtcDates == null) dateOnlyUtcDates = HashSet()
                dateOnlyUtcDates += utcDate
            }
        }
    }
    return ExdateMatcher(
        exactMillis = exactMillis,
        exactSeconds = exactSeconds,
        localDates = localDatesSet ?: emptySet(),
        dateOnlyLocalDates = dateOnlyLocalDates ?: emptySet(),
        dateOnlyUtcDates = dateOnlyUtcDates ?: emptySet()
    )
}

private fun computeAllDayDurationDays(event: CalendarEvent, eventZone: ZoneId): Long {
    if (event.endEpochMillis <= event.startEpochMillis) return 1L
    if (event.endEpochMillis !in MIN_SUPPORTED_EPOCH_MILLIS..MAX_SUPPORTED_EPOCH_MILLIS) {
        return MAX_ALL_DAY_DURATION_DAYS
    }
    val useUtc = eventZone == ZoneOffset.UTC ||
        (Math.floorMod(event.startEpochMillis, MILLIS_PER_DAY) == 0L &&
            Math.floorMod(event.endEpochMillis, MILLIS_PER_DAY) == 0L)
    val effectiveZone = if (useUtc) ZoneOffset.UTC else eventZone
    val startDate = Instant.ofEpochMilli(event.startEpochMillis).atZone(effectiveZone).toLocalDate()
    val endZdt = Instant.ofEpochMilli(event.endEpochMillis).atZone(effectiveZone)
    val between = ChronoUnit.DAYS.between(startDate, endZdt.toLocalDate())
    val inclusive = if (endZdt.toLocalTime() != LocalTime.MIDNIGHT) between + 1L else between
    return inclusive.coerceIn(1L, MAX_ALL_DAY_DURATION_DAYS)
}

private fun overlapsWindow(
    occStart: Long,
    occEnd: Long,
    windowStart: Long,
    windowEndExclusive: Long
): Boolean {
    return if (occEnd > occStart) {
        occStart < windowEndExclusive && occEnd > windowStart
    } else {
        occStart in windowStart until windowEndExclusive
    }
}

private fun sliceAllDayOccurrence(
    event: CalendarEvent,
    startDate: LocalDate,
    durationDays: Long,
    eventZone: ZoneId,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    emittedKeys: MutableSet<String>?,
    maxOutSize: Int,
    out: MutableList<ExpandedOccurrence>
) {
    val safeDuration = durationDays.coerceIn(1L, MAX_ALL_DAY_DURATION_DAYS)
    val lastDate = safePlusDays(startDate, safeDuration - 1L)
    if (lastDate.isBefore(windowStartDate) || startDate.isAfter(windowEndDate)) return

    val occStart = safeDateStartMillis(startDate, eventZone) ?: return
    val endDate = safePlusDays(startDate, safeDuration)
    val occEnd = if (endDate == startDate) {
        MAX_SUPPORTED_EPOCH_MILLIS
    } else {
        safeDateStartMillis(endDate, eventZone) ?: MAX_SUPPORTED_EPOCH_MILLIS
    }
    val isMultiDay = safeDuration > 1L

    val sliceStart = if (startDate.isAfter(windowStartDate)) startDate else windowStartDate
    val sliceEnd = if (lastDate.isBefore(windowEndDate)) lastDate else windowEndDate

    var current = sliceStart
    while (!current.isAfter(sliceEnd) && out.size < maxOutSize) {
        val key = "${event.id}@$occStart:$current"
        if (emittedKeys == null || emittedKeys.add(key)) {
            out += ExpandedOccurrence(
                event = event,
                instanceKey = key,
                startEpochMillis = occStart,
                endEpochMillis = occEnd,
                displayDate = current,
                isAllDay = true,
                isMultiDay = isMultiDay,
                isContinuation = current.isAfter(startDate)
            )
        }
        if (current == MAX_SUPPORTED_DATE) break
        current = current.plusDays(1L)
    }
}

private fun sliceTimedOccurrence(
    event: CalendarEvent,
    occStart: Long,
    occEnd: Long,
    displayZone: ZoneId,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    emittedKeys: MutableSet<String>?,
    maxOutSize: Int,
    out: MutableList<ExpandedOccurrence>
) {
    val firstDate = Instant.ofEpochMilli(occStart).atZone(displayZone).toLocalDate()
    val lastDate = if (occEnd <= occStart) {
        firstDate
    } else {
        val clampedEndMinusOne = (occEnd - 1L).coerceIn(MIN_SUPPORTED_EPOCH_MILLIS, MAX_SUPPORTED_EPOCH_MILLIS)
        Instant.ofEpochMilli(clampedEndMinusOne).atZone(displayZone).toLocalDate()
    }
    if (lastDate.isBefore(windowStartDate) || firstDate.isAfter(windowEndDate)) return

    val isMultiDay = lastDate.isAfter(firstDate)
    val sliceStart = if (firstDate.isAfter(windowStartDate)) firstDate else windowStartDate
    val sliceEnd = if (lastDate.isBefore(windowEndDate)) lastDate else windowEndDate

    var current = sliceStart
    while (!current.isAfter(sliceEnd) && out.size < maxOutSize) {
        val key = "${event.id}@$occStart:$current"
        if (emittedKeys == null || emittedKeys.add(key)) {
            out += ExpandedOccurrence(
                event = event,
                instanceKey = key,
                startEpochMillis = occStart,
                endEpochMillis = occEnd,
                displayDate = current,
                isAllDay = false,
                isMultiDay = isMultiDay,
                isContinuation = current.isAfter(firstDate)
            )
        }
        if (current == MAX_SUPPORTED_DATE) break
        current = current.plusDays(1L)
    }
}

private class ZoneOffsetWindowCache(
    private val zone: ZoneId
) {
    private val rules: ZoneRules = zone.rules
    private val isFixed: Boolean = rules.isFixedOffset
    private val fixedOffsetSeconds: Int = if (isFixed) rules.getOffset(Instant.EPOCH).totalSeconds else 0

    private var cachedStartDate: LocalDate? = null
    private var cachedEndDate: LocalDate? = null
    private var cachedOffsetSeconds: Int = 0

    fun toStartMillis(date: LocalDate, time: LocalTime, preferredOffset: ZoneOffset?): Long {
        if (isFixed) {
            return epochMillisFromFixedOffset(date, time, fixedOffsetSeconds)
        }
        val start = cachedStartDate
        val end = cachedEndDate
        if (start != null && end != null && !date.isBefore(start) && !date.isAfter(end)) {
            return epochMillisFromFixedOffset(date, time, cachedOffsetSeconds)
        }
        val millis = toOccurrenceStartMillisSlow(date, time, zone, rules, preferredOffset)
        updateWindowCache(date, millis)
        return millis
    }

    private fun updateWindowCache(date: LocalDate, millis: Long) {
        val instant = Instant.ofEpochMilli(millis)
        val prev = rules.previousTransition(instant)
        val next = rules.nextTransition(instant)
        val safeStart = if (prev == null) {
            MIN_SUPPORTED_DATE
        } else {
            val prevBefore = prev.dateTimeBefore.toLocalDate()
            val prevAfter = prev.dateTimeAfter.toLocalDate()
            safePlusDays(if (prevAfter.isAfter(prevBefore)) prevAfter else prevBefore, 1L)
        }
        val safeEnd = if (next == null) {
            MAX_SUPPORTED_DATE
        } else {
            val nextBefore = next.dateTimeBefore.toLocalDate()
            val nextAfter = next.dateTimeAfter.toLocalDate()
            safeMinusDays(if (nextBefore.isBefore(nextAfter)) nextBefore else nextAfter, 1L)
        }
        if (!date.isBefore(safeStart) && !date.isAfter(safeEnd)) {
            cachedStartDate = safeStart
            cachedEndDate = safeEnd
            cachedOffsetSeconds = rules.getOffset(instant).totalSeconds
        }
    }

    private fun epochMillisFromFixedOffset(date: LocalDate, time: LocalTime, offsetSeconds: Int): Long {
        val epochSec = date.toEpochDay() * SECONDS_PER_DAY + time.toSecondOfDay().toLong() - offsetSeconds.toLong()
        return epochSec * MILLIS_PER_SECOND + (time.nano / NANOS_PER_MILLI)
    }
}

private fun generateRuleStartMillis(
    event: CalendarEvent,
    rule: ParsedRRule,
    eventZone: ZoneId,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    durationMillis: Long,
    allDayDurationDays: Long
): List<Long> {
    val effectiveZone = if (event.isAllDay &&
        (eventZone == ZoneOffset.UTC || Math.floorMod(event.startEpochMillis, MILLIS_PER_DAY) == 0L)
    ) {
        ZoneOffset.UTC
    } else {
        eventZone
    }

    val baseZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(effectiveZone)
    val baseDate = baseZdt.toLocalDate()
    val baseTime = if (event.isAllDay) LocalTime.MIDNIGHT else baseZdt.toLocalTime()
    val preferredOffset = if (event.isAllDay) null else baseZdt.offset
    val upperLimitDate = safePlusDays(windowEndDate, WINDOW_BUFFER_DAYS)

    val untilUtcDate = if (rule.untilLocalDate == null && rule.untilLocalDateTime == null && rule.untilEpochMillis != null) {
        Instant.ofEpochMilli(rule.untilEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
    } else {
        null
    }
    val untilUpperDate = rule.untilLocalDate
        ?: rule.untilLocalDateTime?.toLocalDate()
        ?: rule.untilEpochMillis?.let {
            safePlusDays(Instant.ofEpochMilli(it).atZone(effectiveZone).toLocalDate(), 1L)
        }
    val effectiveUpperLimitDate = if (untilUpperDate != null && untilUpperDate.isBefore(upperLimitDate)) {
        untilUpperDate
    } else {
        upperLimitDate
    }

    val eventSpanDays = if (event.isAllDay) {
        allDayDurationDays
    } else {
        ((durationMillis / MILLIS_PER_DAY) + 1L).coerceAtMost(MAX_EVENT_SPAN_DAYS)
    }
    val lowerWindowDate = safeMinusDays(windowStartDate, eventSpanDays + WINDOW_BUFFER_DAYS)

    val results = ArrayList<Long>(16)
    var generatedCount = 0
    val shouldForceIncludeBase = rule.bySetPos.isEmpty()
    val includeBase = shouldForceIncludeBase &&
        !isAfterUntil(baseDate, baseTime, event.startEpochMillis, rule, effectiveZone, preferredOffset)
    if (includeBase) {
        if (!baseDate.isBefore(lowerWindowDate)) {
            results.add(event.startEpochMillis)
        }
        generatedCount = 1
    }
    if (rule.count != null && generatedCount >= rule.count) return results
    if (baseDate.isAfter(effectiveUpperLimitDate)) return results
    if (isImpossibleRRule(rule)) return results

    val isSimpleFixedPeriodRule = (rule.freq == RRuleFreq.DAILY || rule.freq == RRuleFreq.WEEKLY) &&
        rule.byDay.isEmpty() &&
        rule.byMonthDay.isEmpty() &&
        rule.byMonth.isEmpty() &&
        rule.bySetPos.isEmpty()
    val canFastForward = lowerWindowDate.isAfter(baseDate) &&
        (rule.count == null || isSimpleFixedPeriodRule)
    val startPeriod = if (canFastForward) {
        computeFastForwardPeriods(rule.freq, rule.interval, rule.wkst, baseDate, lowerWindowDate)
    } else {
        0L
    }

    if (canFastForward && rule.count != null && startPeriod > 0L) {
        if (startPeriod >= rule.count.toLong()) {
            return results
        }
        // Simple DAILY/WEEKLY rules emit exactly one occurrence per period starting at period 0.
        generatedCount = startPeriod.toInt()
    }

    val byDayMask = buildByDayMask(rule.byDay)
    val byMonthMask = buildByMonthMask(rule.byMonth)
    val posMonthDayMask = buildPosMonthDayMask(rule.byMonthDay)
    val negMonthDayMask = buildNegMonthDayMask(rule.byMonthDay)
    val baseWeekStart = if (rule.freq == RRuleFreq.WEEKLY) weekStart(baseDate, rule.wkst) else baseDate
    val baseYearMonth = if (rule.freq == RRuleFreq.MONTHLY) YearMonth.from(baseDate) else null
    val sortedUniqueMonths = if (rule.freq == RRuleFreq.YEARLY) {
        buildSortedUniqueMonths(rule.byMonth, baseDate.monthValue)
    } else {
        EMPTY_INT_ARRAY
    }
    val offsetCache = ZoneOffsetWindowCache(effectiveZone)
    val candidatesBuffer = ArrayList<LocalDate>(if (rule.freq == RRuleFreq.YEARLY) 32 else 8)

    var steps = 0
    var consecutiveEmptyPeriods = 0
    var evaluatedCandidates = 0
    var period = startPeriod
    val stepLimit = if (rule.count != null) RRULE_MAX_COUNT_CANDIDATE_STEPS else RRULE_MAX_CANDIDATE_STEPS

    while (steps < stepLimit &&
        consecutiveEmptyPeriods < RRULE_MAX_CONSECUTIVE_EMPTY_PERIODS &&
        evaluatedCandidates < RRULE_MAX_TOTAL_CANDIDATES &&
        results.size < RRULE_MAX_OCCURRENCES_PER_EVENT
    ) {
        val periodFloor = safePeriodStartDate(rule.freq, rule.interval, period, baseDate, baseWeekStart, baseYearMonth)
            ?: break
        if (periodFloor.isAfter(effectiveUpperLimitDate)) break

        steps++
        candidatesBuffer.clear()
        fillCandidatesForPeriod(
            freq = rule.freq,
            interval = rule.interval,
            periodIndex = period,
            baseDate = baseDate,
            baseWeekStart = baseWeekStart,
            baseYearMonth = baseYearMonth,
            sortedUniqueMonths = sortedUniqueMonths,
            rule = rule,
            byDayMask = byDayMask,
            byMonthMask = byMonthMask,
            posMonthDayMask = posMonthDayMask,
            negMonthDayMask = negMonthDayMask,
            out = candidatesBuffer
        )
        period++

        if (candidatesBuffer.isEmpty()) {
            consecutiveEmptyPeriods++
            continue
        }

        var producedInPeriod = false
        for (i in candidatesBuffer.indices) {
            if (evaluatedCandidates >= RRULE_MAX_TOTAL_CANDIDATES || results.size >= RRULE_MAX_OCCURRENCES_PER_EVENT) {
                return results
            }
            val candidateDate = candidatesBuffer[i]
            if (candidateDate.isBefore(baseDate)) continue
            if (candidateDate.isAfter(effectiveUpperLimitDate)) return results
            if (includeBase && candidateDate == baseDate) continue

            evaluatedCandidates++

            val inWindow = !candidateDate.isBefore(lowerWindowDate)
            if (!inWindow) {
                val afterUntilPreWindow = isAfterUntilPreWindow(
                    candidateDate = candidateDate,
                    candidateTime = baseTime,
                    rule = rule,
                    untilUtcDate = untilUtcDate,
                    preferredOffset = preferredOffset,
                    offsetCache = offsetCache
                )
                if (afterUntilPreWindow) return results
                producedInPeriod = true
                generatedCount++
                if (rule.count != null && generatedCount >= rule.count) return results
                continue
            }

            val candidateStartMillis = offsetCache.toStartMillis(candidateDate, baseTime, preferredOffset)
            if (isAfterUntil(candidateDate, baseTime, candidateStartMillis, rule, effectiveZone, preferredOffset)) {
                return results
            }

            producedInPeriod = true
            results.add(candidateStartMillis)
            generatedCount++
            if (rule.count != null && generatedCount >= rule.count) return results
        }

        if (producedInPeriod) {
            consecutiveEmptyPeriods = 0
        } else {
            consecutiveEmptyPeriods++
        }
    }

    return results
}

private fun isAfterUntilPreWindow(
    candidateDate: LocalDate,
    candidateTime: LocalTime,
    rule: ParsedRRule,
    untilUtcDate: LocalDate?,
    preferredOffset: ZoneOffset?,
    offsetCache: ZoneOffsetWindowCache
): Boolean {
    rule.untilLocalDate?.let { untilDate ->
        return candidateDate.isAfter(untilDate)
    }
    rule.untilLocalDateTime?.let { untilLdt ->
        val dateCmp = candidateDate.compareTo(untilLdt.toLocalDate())
        if (dateCmp > 0) return true
        if (dateCmp < 0) return false
        val timeCmp = candidateTime.compareTo(untilLdt.toLocalTime())
        if (timeCmp > 0) return true
        if (timeCmp < 0) return false
        val candidateMillis = offsetCache.toStartMillis(candidateDate, candidateTime, preferredOffset)
        val untilMillis = offsetCache.toStartMillis(untilLdt.toLocalDate(), untilLdt.toLocalTime(), preferredOffset)
        return Math.floorDiv(candidateMillis, MILLIS_PER_SECOND) > Math.floorDiv(untilMillis, MILLIS_PER_SECOND)
    }
    val untilEpoch = rule.untilEpochMillis ?: return false
    if (untilUtcDate != null) {
        if (safePlusDays(candidateDate, 2L).isBefore(untilUtcDate)) return false
        if (safeMinusDays(candidateDate, 2L).isAfter(untilUtcDate)) return true
    }
    val candidateMillis = offsetCache.toStartMillis(candidateDate, candidateTime, preferredOffset)
    return Math.floorDiv(candidateMillis, MILLIS_PER_SECOND) > Math.floorDiv(untilEpoch, MILLIS_PER_SECOND)
}

private fun resolveAllDayOccurrenceDate(epochMillis: Long, eventZone: ZoneId): LocalDate {
    return if (eventZone == ZoneOffset.UTC || Math.floorMod(epochMillis, MILLIS_PER_DAY) == 0L) {
        Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC).toLocalDate()
    } else {
        Instant.ofEpochMilli(epochMillis).atZone(eventZone).toLocalDate()
    }
}

private fun isAfterUntil(
    candidateDate: LocalDate,
    candidateTime: LocalTime,
    candidateStartMillis: Long,
    rule: ParsedRRule,
    eventZone: ZoneId,
    preferredOffset: ZoneOffset?
): Boolean {
    rule.untilLocalDate?.let { untilDate ->
        return candidateDate.isAfter(untilDate)
    }
    rule.untilLocalDateTime?.let { untilLdt ->
        val dateCmp = candidateDate.compareTo(untilLdt.toLocalDate())
        if (dateCmp > 0) return true
        if (dateCmp < 0) return false
        val timeCmp = candidateTime.compareTo(untilLdt.toLocalTime())
        if (timeCmp > 0) return true
        if (timeCmp < 0) return false
        val untilMillis = toOccurrenceStartMillisSlow(
            date = untilLdt.toLocalDate(),
            time = untilLdt.toLocalTime(),
            zone = eventZone,
            rules = eventZone.rules,
            preferredOffset = preferredOffset
        )
        return Math.floorDiv(candidateStartMillis, MILLIS_PER_SECOND) > Math.floorDiv(untilMillis, MILLIS_PER_SECOND)
    }
    val untilEpoch = rule.untilEpochMillis ?: return false
    return Math.floorDiv(candidateStartMillis, MILLIS_PER_SECOND) > Math.floorDiv(untilEpoch, MILLIS_PER_SECOND)
}

private fun toOccurrenceStartMillisSlow(
    date: LocalDate,
    time: LocalTime,
    zone: ZoneId,
    rules: ZoneRules,
    preferredOffset: ZoneOffset? = null
): Long {
    val ldt = LocalDateTime.of(date, time)
    val validOffsets = rules.getValidOffsets(ldt)
    val zdt = when {
        validOffsets.size == 1 -> ZonedDateTime.ofLocal(ldt, zone, validOffsets[0])
        validOffsets.isEmpty() -> {
            // Spring-forward gap: deterministically advance by the transition gap length.
            val transition = rules.getTransition(ldt)
            val gap = transition?.duration ?: Duration.ZERO
            val shifted = ldt.plus(gap)
            val afterOffset = transition?.offsetAfter ?: rules.getOffset(shifted)
            ZonedDateTime.ofLocal(shifted, zone, afterOffset)
        }
        else -> {
            // Fall-back overlap: preserve the event's original offset if valid, else pick earlier offset.
            val chosen = if (preferredOffset != null && preferredOffset in validOffsets) {
                preferredOffset
            } else {
                validOffsets[0]
            }
            ZonedDateTime.ofLocal(ldt, zone, chosen)
        }
    }
    return zdt.toInstant().toEpochMilli()
}

private fun computeFastForwardPeriods(
    freq: RRuleFreq,
    interval: Int,
    wkst: DayOfWeek,
    baseDate: LocalDate,
    targetDate: LocalDate
): Long {
    val safeInterval = interval.coerceAtLeast(1).toLong()
    val diff = when (freq) {
        RRuleFreq.DAILY -> ChronoUnit.DAYS.between(baseDate, targetDate)
        RRuleFreq.WEEKLY -> ChronoUnit.WEEKS.between(
            weekStart(baseDate, wkst),
            weekStart(targetDate, wkst)
        )
        RRuleFreq.MONTHLY -> ChronoUnit.MONTHS.between(
            YearMonth.from(baseDate),
            YearMonth.from(targetDate)
        )
        RRuleFreq.YEARLY -> (targetDate.year - baseDate.year).toLong()
    }
    return (diff / safeInterval).coerceAtLeast(0L)
}

private fun safePeriodStartDate(
    freq: RRuleFreq,
    interval: Int,
    periodIndex: Long,
    baseDate: LocalDate,
    baseWeekStart: LocalDate,
    baseYearMonth: YearMonth?
): LocalDate? {
    val safeInterval = interval.coerceAtLeast(1).toLong()
    if (periodIndex > Long.MAX_VALUE / safeInterval) return null
    val offset = periodIndex * safeInterval
    return try {
        val date = when (freq) {
            RRuleFreq.DAILY -> baseDate.plusDays(offset)
            RRuleFreq.WEEKLY -> baseWeekStart.plusWeeks(offset)
            RRuleFreq.MONTHLY -> (baseYearMonth ?: YearMonth.from(baseDate)).plusMonths(offset).atDay(1)
            RRuleFreq.YEARLY -> {
                val targetYear = baseDate.year.toLong() + offset
                if (targetYear !in MIN_SUPPORTED_YEAR.toLong()..MAX_SUPPORTED_YEAR.toLong()) return null
                LocalDate.of(targetYear.toInt(), 1, 1)
            }
        }
        if (date.year !in MIN_SUPPORTED_YEAR..MAX_SUPPORTED_YEAR) null else date
    } catch (_: DateTimeException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

private fun fillCandidatesForPeriod(
    freq: RRuleFreq,
    interval: Int,
    periodIndex: Long,
    baseDate: LocalDate,
    baseWeekStart: LocalDate,
    baseYearMonth: YearMonth?,
    sortedUniqueMonths: IntArray,
    rule: ParsedRRule,
    byDayMask: Int,
    byMonthMask: Int,
    posMonthDayMask: Int,
    negMonthDayMask: Int,
    out: ArrayList<LocalDate>
) {
    val offset = periodIndex * interval.coerceAtLeast(1).toLong()
    when (freq) {
        RRuleFreq.DAILY -> {
            val d = baseDate.plusDays(offset)
            if (byMonthMask != 0 && (byMonthMask and (1 shl d.monthValue)) == 0) return
            if (!matchesMonthDayMask(d, posMonthDayMask, negMonthDayMask)) return
            if (byDayMask != 0 && (byDayMask and (1 shl d.dayOfWeek.value)) == 0) return
            out.add(d)
        }
        RRuleFreq.WEEKLY -> {
            val startOfWeek = baseWeekStart.plusWeeks(offset)
            val targetDayMask = if (byDayMask != 0) byDayMask else (1 shl baseDate.dayOfWeek.value)
            val startDowIdx = startOfWeek.dayOfWeek.value - 1
            for (dayOffset in 0..6) {
                val dowValue = ((startDowIdx + dayOffset) % 7) + 1
                if ((targetDayMask and (1 shl dowValue)) == 0) continue
                val d = if (dayOffset == 0) startOfWeek else startOfWeek.plusDays(dayOffset.toLong())
                if (byMonthMask != 0 && (byMonthMask and (1 shl d.monthValue)) == 0) continue
                if (!matchesMonthDayMask(d, posMonthDayMask, negMonthDayMask)) continue
                out.add(d)
            }
        }
        RRuleFreq.MONTHLY -> {
            val ym = (baseYearMonth ?: YearMonth.from(baseDate)).plusMonths(offset)
            if (byMonthMask != 0 && (byMonthMask and (1 shl ym.monthValue)) == 0) return
            resolveMonthCandidatesInto(
                ym = ym,
                fallbackDay = baseDate.dayOfMonth,
                byDay = rule.byDay,
                byMonthDay = rule.byMonthDay,
                allowLeapFallback = false,
                out = out
            )
        }
        RRuleFreq.YEARLY -> {
            val yearLong = baseDate.year.toLong() + offset
            if (yearLong !in MIN_SUPPORTED_YEAR.toLong()..MAX_SUPPORTED_YEAR.toLong()) return
            resolveYearCandidatesInto(
                year = yearLong.toInt(),
                baseDate = baseDate,
                sortedUniqueMonths = sortedUniqueMonths,
                hasExplicitByMonth = rule.byMonth.isNotEmpty(),
                byDay = rule.byDay,
                byMonthDay = rule.byMonthDay,
                out = out
            )
        }
    }
    if (rule.bySetPos.isNotEmpty() && out.isNotEmpty()) {
        applyBySetPosInPlace(out, rule.bySetPos)
    }
}

private fun applyBySetPosInPlace(candidates: ArrayList<LocalDate>, bySetPos: List<Int>) {
    deduplicateSortedSliceInPlace(candidates, 0)
    val size = candidates.size
    if (size == 0) return
    val selected = HashSet<LocalDate>(bySetPos.size)
    for (i in bySetPos.indices) {
        val pos = bySetPos[i]
        val index = if (pos > 0) pos - 1 else size + pos
        if (index in 0 until size) {
            selected.add(candidates[index])
        }
    }
    candidates.clear()
    if (selected.isEmpty()) return
    candidates.addAll(selected)
    if (candidates.size > 1) {
        candidates.sortWith(LOCAL_DATE_COMPARATOR)
    }
}

private fun deduplicateSortedSliceInPlace(list: ArrayList<LocalDate>, startIdx: Int) {
    val size = list.size
    if (size - startIdx <= 1) return
    if (startIdx == 0) {
        list.sortWith(LOCAL_DATE_COMPARATOR)
    } else {
        list.subList(startIdx, size).sortWith(LOCAL_DATE_COMPARATOR)
    }
    var writeIdx = startIdx + 1
    var prev = list[startIdx]
    for (readIdx in startIdx + 1 until size) {
        val cur = list[readIdx]
        if (cur != prev) {
            if (writeIdx != readIdx) {
                list[writeIdx] = cur
            }
            prev = cur
            writeIdx++
        }
    }
    while (list.size > writeIdx) {
        list.removeAt(list.size - 1)
    }
}

private fun resolveYearCandidatesInto(
    year: Int,
    baseDate: LocalDate,
    sortedUniqueMonths: IntArray,
    hasExplicitByMonth: Boolean,
    byDay: List<RRuleWeekday>,
    byMonthDay: List<Int>,
    out: ArrayList<LocalDate>
) {
    if (!hasExplicitByMonth && byMonthDay.isEmpty() && byDay.isNotEmpty()) {
        resolveYearByDayInto(year, byDay, out)
        deduplicateSortedSliceInPlace(out, 0)
        return
    }
    val isLeapBirthdayBase = baseDate.monthValue == 2 &&
        baseDate.dayOfMonth == 29 &&
        byDay.isEmpty() &&
        byMonthDay.isEmpty()
    for (i in sortedUniqueMonths.indices) {
        val month = sortedUniqueMonths[i]
        val ym = YearMonth.of(year, month)
        resolveMonthCandidatesInto(
            ym = ym,
            fallbackDay = baseDate.dayOfMonth,
            byDay = byDay,
            byMonthDay = byMonthDay,
            allowLeapFallback = isLeapBirthdayBase && month == 2,
            out = out
        )
    }
    deduplicateSortedSliceInPlace(out, 0)
}

private fun resolveYearByDayInto(year: Int, byDay: List<RRuleWeekday>, out: ArrayList<LocalDate>) {
    val firstDay = LocalDate.of(year, 1, 1)
    val lastDay = LocalDate.of(year, 12, 31)
    val firstDowValue = firstDay.dayOfWeek.value
    val lastDowValue = lastDay.dayOfWeek.value
    for (i in byDay.indices) {
        val spec = byDay[i]
        val targetDow = spec.dayOfWeek.value
        val ord = spec.ordinal
        if (ord == null) {
            val shift = (targetDow - firstDowValue + 7) % 7
            var d = if (shift == 0) firstDay else firstDay.plusDays(shift.toLong())
            while (!d.isAfter(lastDay)) {
                out.add(d)
                d = d.plusWeeks(1L)
            }
        } else if (ord > 0) {
            val shift = (targetDow - firstDowValue + 7) % 7
            val firstMatch = if (shift == 0) firstDay else firstDay.plusDays(shift.toLong())
            val candidate = if (ord == 1) firstMatch else firstMatch.plusWeeks((ord - 1).toLong())
            if (candidate.year == year) out.add(candidate)
        } else {
            val shift = (lastDowValue - targetDow + 7) % 7
            val lastMatch = if (shift == 0) lastDay else lastDay.minusDays(shift.toLong())
            val candidate = if (ord == -1) lastMatch else lastMatch.minusWeeks((-ord - 1).toLong())
            if (candidate.year == year) out.add(candidate)
        }
    }
}

private fun resolveMonthCandidatesInto(
    ym: YearMonth,
    fallbackDay: Int,
    byDay: List<RRuleWeekday>,
    byMonthDay: List<Int>,
    allowLeapFallback: Boolean,
    out: ArrayList<LocalDate>
) {
    val hasByDay = byDay.isNotEmpty()
    val hasByMonthDay = byMonthDay.isNotEmpty()

    if (!hasByDay && !hasByMonthDay) {
        val len = ym.lengthOfMonth()
        when {
            fallbackDay in 1..len -> out.add(ym.atDay(fallbackDay))
            allowLeapFallback && fallbackDay == 29 && ym.month == Month.FEBRUARY -> out.add(ym.atDay(28))
        }
        return
    }

    val startIdx = out.size
    if (hasByDay && hasByMonthDay) {
        val daySet = resolveMonthByDay(ym, byDay)
        val len = ym.lengthOfMonth()
        for (i in byMonthDay.indices) {
            val day = byMonthDay[i]
            val resolved = if (day > 0) day else len + 1 + day
            if (resolved in 1..len) {
                val candidate = ym.atDay(resolved)
                if (candidate in daySet) {
                    out.add(candidate)
                }
            }
        }
    } else if (hasByDay) {
        resolveMonthByDayInto(ym, byDay, out)
    } else {
        val len = ym.lengthOfMonth()
        for (i in byMonthDay.indices) {
            val day = byMonthDay[i]
            val resolved = if (day > 0) day else len + 1 + day
            if (resolved in 1..len) {
                out.add(ym.atDay(resolved))
            }
        }
    }

    deduplicateSortedSliceInPlace(out, startIdx)
}

private fun resolveMonthByDay(ym: YearMonth, byDay: List<RRuleWeekday>): Set<LocalDate> {
    val tmp = ArrayList<LocalDate>(byDay.size * 5)
    resolveMonthByDayInto(ym, byDay, tmp)
    return if (tmp.isEmpty()) emptySet() else tmp.toHashSet()
}

private fun resolveMonthByDayInto(ym: YearMonth, byDay: List<RRuleWeekday>, out: ArrayList<LocalDate>) {
    val year = ym.year
    val monthValue = ym.monthValue
    val first = ym.atDay(1)
    val last = ym.atEndOfMonth()
    val firstDowValue = first.dayOfWeek.value
    val lastDowValue = last.dayOfWeek.value
    for (i in byDay.indices) {
        val spec = byDay[i]
        val targetDow = spec.dayOfWeek.value
        val ord = spec.ordinal
        if (ord == null) {
            val shift = (targetDow - firstDowValue + 7) % 7
            var d = if (shift == 0) first else first.plusDays(shift.toLong())
            while (!d.isAfter(last)) {
                out.add(d)
                d = d.plusWeeks(1L)
            }
        } else if (ord > 0) {
            if (ord > 5) continue
            val shift = (targetDow - firstDowValue + 7) % 7
            val firstMatch = if (shift == 0) first else first.plusDays(shift.toLong())
            val candidate = if (ord == 1) firstMatch else firstMatch.plusWeeks((ord - 1).toLong())
            if (candidate.year == year && candidate.monthValue == monthValue) out.add(candidate)
        } else {
            if (ord < -5) continue
            val shift = (lastDowValue - targetDow + 7) % 7
            val lastMatch = if (shift == 0) last else last.minusDays(shift.toLong())
            val candidate = if (ord == -1) lastMatch else lastMatch.minusWeeks((-ord - 1).toLong())
            if (candidate.year == year && candidate.monthValue == monthValue) out.add(candidate)
        }
    }
}

private val EMPTY_INT_ARRAY = IntArray(0)

private fun buildByDayMask(byDay: List<RRuleWeekday>): Int {
    var mask = 0
    for (i in byDay.indices) {
        mask = mask or (1 shl byDay[i].dayOfWeek.value)
    }
    return mask
}

private fun buildByMonthMask(byMonth: List<Int>): Int {
    var mask = 0
    for (i in byMonth.indices) {
        val m = byMonth[i]
        if (m in MIN_MONTH..MAX_MONTH) {
            mask = mask or (1 shl m)
        }
    }
    return mask
}

private fun buildPosMonthDayMask(byMonthDay: List<Int>): Int {
    var mask = 0
    for (i in byMonthDay.indices) {
        val d = byMonthDay[i]
        if (d in 1..MAX_MONTH_DAY) {
            mask = mask or (1 shl (d - 1))
        }
    }
    return mask
}

private fun buildNegMonthDayMask(byMonthDay: List<Int>): Int {
    var mask = 0
    for (i in byMonthDay.indices) {
        val d = byMonthDay[i]
        if (d in MIN_MONTH_DAY..-1) {
            mask = mask or (1 shl (-d - 1))
        }
    }
    return mask
}

private fun matchesMonthDayMask(date: LocalDate, posMask: Int, negMask: Int): Boolean {
    if (posMask == 0 && negMask == 0) return true
    val dom = date.dayOfMonth
    if (posMask != 0 && (posMask and (1 shl (dom - 1))) != 0) return true
    if (negMask != 0) {
        val negIndex = date.lengthOfMonth() - dom
        if (negIndex in 0..30 && (negMask and (1 shl negIndex)) != 0) return true
    }
    return false
}

private fun buildSortedUniqueMonths(byMonth: List<Int>, fallbackMonth: Int): IntArray {
    if (byMonth.isEmpty()) return intArrayOf(fallbackMonth)
    val mask = buildByMonthMask(byMonth)
    if (mask == 0) return EMPTY_INT_ARRAY
    var count = 0
    for (m in MIN_MONTH..MAX_MONTH) {
        if ((mask and (1 shl m)) != 0) count++
    }
    val out = IntArray(count)
    var idx = 0
    for (m in MIN_MONTH..MAX_MONTH) {
        if ((mask and (1 shl m)) != 0) {
            out[idx++] = m
        }
    }
    return out
}

private fun maxMonthLength(month: Int): Int = when (month) {
    2 -> 29
    4, 6, 9, 11 -> 30
    1, 3, 5, 7, 8, 10, 12 -> 31
    else -> 0
}

private fun weekStart(date: LocalDate, wkst: DayOfWeek): LocalDate {
    val diff = (date.dayOfWeek.value - wkst.value + 7) % 7
    return if (diff == 0) date else date.minusDays(diff.toLong())
}

private fun clampSupportedDate(date: LocalDate): LocalDate = when {
    date.isBefore(MIN_SUPPORTED_DATE) -> MIN_SUPPORTED_DATE
    date.isAfter(MAX_SUPPORTED_DATE) -> MAX_SUPPORTED_DATE
    else -> date
}

private fun clampUntilDate(date: LocalDate): LocalDate = when {
    date.isBefore(MIN_UNTIL_DATE) -> MIN_UNTIL_DATE
    date.isAfter(MAX_UNTIL_DATE) -> MAX_UNTIL_DATE
    else -> date
}

private fun clampUntilDateTime(ldt: LocalDateTime): LocalDateTime = when {
    ldt.isBefore(MIN_UNTIL_DATETIME) -> MIN_UNTIL_DATETIME
    ldt.isAfter(MAX_UNTIL_DATETIME) -> MAX_UNTIL_DATETIME
    else -> ldt
}

private fun safePlusDays(date: LocalDate, days: Long): LocalDate {
    if (days <= 0L) return date
    val maxRem = ChronoUnit.DAYS.between(date, MAX_SUPPORTED_DATE)
    return if (days >= maxRem) MAX_SUPPORTED_DATE else date.plusDays(days)
}

private fun safeMinusDays(date: LocalDate, days: Long): LocalDate {
    if (days <= 0L) return date
    val maxRem = ChronoUnit.DAYS.between(MIN_SUPPORTED_DATE, date)
    return if (days >= maxRem) MIN_SUPPORTED_DATE else date.minusDays(days)
}

private fun safeDateStartMillis(date: LocalDate, zone: ZoneId): Long? {
    return try {
        date.atStartOfDay(zone).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

private fun safeDurationMillis(startMillis: Long, endMillis: Long): Long {
    if (endMillis <= startMillis) return 0L
    val diff = endMillis - startMillis
    return if (diff < 0L) Long.MAX_VALUE else diff
}

private fun safeAddMillis(base: Long, delta: Long): Long {
    if (delta <= 0L) return base
    val sum = base + delta
    return if (sum < base) Long.MAX_VALUE else sum
}

private fun skipWhitespaceForward(s: String, start: Int, end: Int): Int {
    var i = start
    while (i < end && s[i] <= ' ') i++
    return i
}

private fun skipWhitespaceBackward(s: String, start: Int, end: Int): Int {
    var i = end
    while (i > start && s[i - 1] <= ' ') i--
    return i
}

private fun indexOfCharInRange(s: String, ch: Char, start: Int, end: Int): Int {
    for (i in start until end) {
        if (s[i] == ch) return i
    }
    return -1
}

private fun parseFreqRange(s: String, start: Int, end: Int): RRuleFreq? {
    val len = end - start
    return when {
        len == 5 && s.regionMatches(start, "DAILY", 0, 5, ignoreCase = true) -> RRuleFreq.DAILY
        len == 6 && s.regionMatches(start, "WEEKLY", 0, 6, ignoreCase = true) -> RRuleFreq.WEEKLY
        len == 7 && s.regionMatches(start, "MONTHLY", 0, 7, ignoreCase = true) -> RRuleFreq.MONTHLY
        len == 6 && s.regionMatches(start, "YEARLY", 0, 6, ignoreCase = true) -> RRuleFreq.YEARLY
        else -> null
    }
}

private fun parseIntRange(s: String, start: Int, end: Int): Int? {
    if (start >= end) return null
    var i = start
    var negative = false
    when (s[i]) {
        '-' -> {
            negative = true
            i++
        }
        '+' -> i++
    }
    if (i >= end) return null
    var acc = 0L
    while (i < end) {
        val digit = s[i] - '0'
        if (digit !in 0..9) return null
        acc = acc * 10L + digit.toLong()
        if (acc > Int.MAX_VALUE.toLong() + 1L) return null
        i++
    }
    val signed = if (negative) -acc else acc
    if (signed !in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) return null
    return signed.toInt()
}

private fun parseByDayListRange(raw: String, start: Int, end: Int, maxEntries: Int): List<RRuleWeekday>? {
    if (start >= end) return null
    val result = ArrayList<RRuleWeekday>(4)
    var pos = start
    while (true) {
        var comma = indexOfCharInRange(raw, ',', pos, end)
        if (comma < 0) comma = end

        if (result.size >= maxEntries) return null
        val wd = parseByDayTokenRange(raw, pos, comma) ?: return null
        result.add(wd)

        if (comma >= end) break
        pos = comma + 1
    }
    return if (result.isEmpty()) null else result
}

private fun parseByDayTokenRange(raw: String, start: Int, end: Int): RRuleWeekday? {
    val s = skipWhitespaceForward(raw, start, end)
    val e = skipWhitespaceBackward(raw, s, end)
    val len = e - s
    if (len < 2 || len > 5) return null

    val dayOfWeek = parseDayCodeRange(raw, e - 2, e) ?: return null
    if (len == 2) {
        return RRuleWeekday(ordinal = null, dayOfWeek = dayOfWeek)
    }

    val ordEnd = e - 2
    var i = s
    var negative = false
    when (raw[i]) {
        '-' -> {
            negative = true
            i++
        }
        '+' -> i++
    }
    val digitCount = ordEnd - i
    if (digitCount !in 1..2) return null
    var acc = 0
    while (i < ordEnd) {
        val digit = raw[i] - '0'
        if (digit !in 0..9) return null
        acc = acc * 10 + digit
        i++
    }
    val ordinal = if (negative) -acc else acc
    if (ordinal == 0 || ordinal !in MIN_ORDINAL..MAX_ORDINAL) return null
    return RRuleWeekday(ordinal = ordinal, dayOfWeek = dayOfWeek)
}

private fun parseIntListRange(
    raw: String,
    start: Int,
    end: Int,
    min: Int,
    max: Int,
    allowZero: Boolean,
    maxEntries: Int
): List<Int>? {
    if (start >= end) return null
    val result = ArrayList<Int>(4)
    var pos = start
    while (true) {
        var comma = indexOfCharInRange(raw, ',', pos, end)
        if (comma < 0) comma = end

        if (result.size >= maxEntries) return null
        val s = skipWhitespaceForward(raw, pos, comma)
        val e = skipWhitespaceBackward(raw, s, comma)
        val parsed = parseIntRange(raw, s, e) ?: return null
        if (parsed !in min..max) return null
        if (!allowZero && parsed == 0) return null
        result.add(parsed)

        if (comma >= end) break
        pos = comma + 1
    }
    return if (result.isEmpty()) null else result
}

private data class ParsedUntilSpec(
    val epochMillis: Long,
    val localDate: LocalDate? = null,
    val localDateTime: LocalDateTime? = null
)

private fun parseUntilSpecRange(raw: String, start: Int, end: Int): ParsedUntilSpec? {
    val s = skipWhitespaceForward(raw, start, end)
    val e = skipWhitespaceBackward(raw, s, end)
    val len = e - s
    if (len != 8 && len != 15 && len != 16) return null

    val year = parseUnsignedDigits(raw, s, 4) ?: return null
    val month = parseUnsignedDigits(raw, s + 4, 2) ?: return null
    val day = parseUnsignedDigits(raw, s + 6, 2) ?: return null

    return try {
        if (len == 8) {
            val date = clampUntilDate(LocalDate.of(year, month, day))
            ParsedUntilSpec(
                epochMillis = date
                    .atTime(23, 59, 59, END_OF_DAY_MILLIS_NANOS)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli(),
                localDate = date
            )
        } else {
            val sep = raw[s + 8]
            if (sep != 'T' && sep != 't') return null
            val hour = parseUnsignedDigits(raw, s + 9, 2) ?: return null
            val minute = parseUnsignedDigits(raw, s + 11, 2) ?: return null
            val second = parseUnsignedDigits(raw, s + 13, 2) ?: return null
            val ldt = clampUntilDateTime(LocalDateTime.of(year, month, day, hour, minute, second))
            val epoch = ldt.toInstant(ZoneOffset.UTC).toEpochMilli()
            if (len == 16) {
                val z = raw[s + 15]
                if (z != 'Z' && z != 'z') return null
                ParsedUntilSpec(epochMillis = epoch)
            } else {
                ParsedUntilSpec(epochMillis = epoch, localDateTime = ldt)
            }
        }
    } catch (_: DateTimeException) {
        null
    }
}

private fun parseUnsignedDigits(s: String, start: Int, count: Int): Int? {
    var acc = 0
    for (i in start until start + count) {
        val digit = s[i] - '0'
        if (digit !in 0..9) return null
        acc = acc * 10 + digit
    }
    return acc
}

private fun formatUntilUtc(epochMillis: Long): String {
    val clamped = epochMillis.coerceIn(MIN_UNTIL_EPOCH_MILLIS, MAX_UNTIL_EPOCH_MILLIS)
    val ldt = Instant.ofEpochMilli(clamped).atZone(ZoneOffset.UTC).toLocalDateTime()
    return ldt.format(BASIC_DATETIME_FORMAT) + "Z"
}

private fun parseDayCodeRange(s: String, start: Int, end: Int): DayOfWeek? {
    if (end - start != 2) return null
    val c0 = asciiUpper(s[start])
    val c1 = asciiUpper(s[start + 1])
    return when {
        c0 == 'M' && c1 == 'O' -> DayOfWeek.MONDAY
        c0 == 'T' && c1 == 'U' -> DayOfWeek.TUESDAY
        c0 == 'W' && c1 == 'E' -> DayOfWeek.WEDNESDAY
        c0 == 'T' && c1 == 'H' -> DayOfWeek.THURSDAY
        c0 == 'F' && c1 == 'R' -> DayOfWeek.FRIDAY
        c0 == 'S' && c1 == 'A' -> DayOfWeek.SATURDAY
        c0 == 'S' && c1 == 'U' -> DayOfWeek.SUNDAY
        else -> null
    }
}

private fun asciiUpper(ch: Char): Char = if (ch in 'a'..'z') (ch.code - 32).toChar() else ch

private fun dayCode(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "MO"
    DayOfWeek.TUESDAY -> "TU"
    DayOfWeek.WEDNESDAY -> "WE"
    DayOfWeek.THURSDAY -> "TH"
    DayOfWeek.FRIDAY -> "FR"
    DayOfWeek.SATURDAY -> "SA"
    DayOfWeek.SUNDAY -> "SU"
}

private fun formatRRuleWeekday(wd: RRuleWeekday): String {
    return if (wd.ordinal != null) "${wd.ordinal}${dayCode(wd.dayOfWeek)}" else dayCode(wd.dayOfWeek)
}

private fun summaryBaseRu(rule: ParsedRRule): String = when (rule.freq) {
    RRuleFreq.DAILY -> {
        if (rule.interval == 1) "Каждый день"
        else "Каждые ${rule.interval} ${pluralRu(rule.interval, "день", "дня", "дней")}"
    }
    RRuleFreq.WEEKLY -> summaryWeeklyRu(rule)
    RRuleFreq.MONTHLY -> summaryMonthlyRu(rule)
    RRuleFreq.YEARLY -> {
        val head = if (rule.interval == 1) "Каждый год"
        else "Каждые ${rule.interval} ${pluralRu(rule.interval, "год", "года", "лет")}"
        if (rule.byMonth.isNotEmpty()) {
            "$head (${rule.byMonth.joinToString(", ") { monthShortRu(it) }})"
        } else {
            head
        }
    }
}

private fun summaryWeeklyRu(rule: ParsedRRule): String {
    val days = rule.byDay.map { it.dayOfWeek }.distinct()
    val daySet = days.toSet()
    if (rule.interval == 1 && daySet == WEEKDAYS_SET) return "По будням"
    if (rule.interval == 1 && daySet == WEEKENDS_SET) return "По выходным"
    val dayList = days.joinToString(", ") { dayShortRu(it) }
    return when {
        rule.interval == 1 && days.isEmpty() -> "Каждую неделю"
        rule.interval == 1 -> "По $dayList"
        days.isEmpty() -> "Каждые ${rule.interval} ${pluralRu(rule.interval, "неделю", "недели", "недель")}"
        else -> "Каждые ${rule.interval} ${pluralRu(rule.interval, "неделю", "недели", "недель")} ($dayList)"
    }
}

private fun summaryMonthlyRu(rule: ParsedRRule): String {
    val head = if (rule.interval == 1) "Каждый месяц"
    else "Каждые ${rule.interval} ${pluralRu(rule.interval, "месяц", "месяца", "месяцев")}"
    return when {
        rule.byDay.isNotEmpty() -> {
            val detail = rule.byDay.joinToString(", ") { formatOrdinalDayRu(it) }
            "$head ($detail)"
        }
        rule.byMonthDay.isNotEmpty() -> {
            val detail = if (rule.byMonthDay.size == 1 && rule.byMonthDay[0] == -1) {
                "последний день"
            } else {
                rule.byMonthDay.joinToString(", ") { if (it == -1) "посл. день" else "$it число" }
            }
            "$head ($detail)"
        }
        else -> head
    }
}

private fun summaryBaseEn(rule: ParsedRRule): String = when (rule.freq) {
    RRuleFreq.DAILY -> if (rule.interval == 1) "Every day" else "Every ${rule.interval} days"
    RRuleFreq.WEEKLY -> summaryWeeklyEn(rule)
    RRuleFreq.MONTHLY -> summaryMonthlyEn(rule)
    RRuleFreq.YEARLY -> {
        val head = if (rule.interval == 1) "Every year" else "Every ${rule.interval} years"
        if (rule.byMonth.isNotEmpty()) {
            "$head (${rule.byMonth.joinToString(", ") { monthShortEn(it) }})"
        } else {
            head
        }
    }
}

private fun summaryWeeklyEn(rule: ParsedRRule): String {
    val days = rule.byDay.map { it.dayOfWeek }.distinct()
    val daySet = days.toSet()
    if (rule.interval == 1 && daySet == WEEKDAYS_SET) return "Weekdays"
    if (rule.interval == 1 && daySet == WEEKENDS_SET) return "Weekends"
    val dayList = days.joinToString(", ") { dayShortEn(it) }
    return when {
        rule.interval == 1 && days.isEmpty() -> "Every week"
        rule.interval == 1 -> "Every $dayList"
        days.isEmpty() -> "Every ${rule.interval} weeks"
        else -> "Every ${rule.interval} weeks ($dayList)"
    }
}

private fun summaryMonthlyEn(rule: ParsedRRule): String {
    val head = if (rule.interval == 1) "Every month" else "Every ${rule.interval} months"
    return when {
        rule.byDay.isNotEmpty() -> {
            val detail = rule.byDay.joinToString(", ") { formatOrdinalDayEn(it) }
            "$head ($detail)"
        }
        rule.byMonthDay.isNotEmpty() -> {
            val detail = if (rule.byMonthDay.size == 1 && rule.byMonthDay[0] == -1) {
                "last day"
            } else {
                rule.byMonthDay.joinToString(", ") { if (it == -1) "last day" else "day $it" }
            }
            "$head ($detail)"
        }
        else -> head
    }
}

private fun formatOrdinalDayRu(wd: RRuleWeekday): String {
    val name = dayFullRu(wd.dayOfWeek)
    val ord = wd.ordinal ?: return name
    val prefix = when (wd.dayOfWeek) {
        DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY -> when (ord) {
            -1 -> "последняя"
            1 -> "1-я"
            2 -> "2-я"
            3 -> "3-я"
            4 -> "4-я"
            5 -> "5-я"
            else -> "$ord-я"
        }
        DayOfWeek.SUNDAY -> when (ord) {
            -1 -> "последнее"
            1 -> "1-е"
            2 -> "2-е"
            3 -> "3-е"
            4 -> "4-е"
            5 -> "5-е"
            else -> "$ord-е"
        }
        else -> when (ord) {
            -1 -> "последний"
            1 -> "1-й"
            2 -> "2-й"
            3 -> "3-й"
            4 -> "4-й"
            5 -> "5-й"
            else -> "$ord-й"
        }
    }
    return "$prefix $name"
}

private fun formatOrdinalDayEn(wd: RRuleWeekday): String {
    val name = dayFullEn(wd.dayOfWeek)
    val ord = wd.ordinal ?: return name
    val prefix = when (ord) {
        -1 -> "last"
        else -> "${ord}${ordinalSuffixEn(ord)}"
    }
    return "$prefix $name"
}

private fun ordinalSuffixEn(n: Int): String {
    val abs = kotlin.math.abs(n)
    val mod100 = abs % 100
    if (mod100 in 11..13) return "th"
    return when (abs % 10) {
        1 -> "st"
        2 -> "nd"
        3 -> "rd"
        else -> "th"
    }
}

private fun pluralRu(n: Int, one: String, few: String, many: String): String {
    val abs = kotlin.math.abs(n)
    val mod100 = abs % 100
    if (mod100 in 11..14) return many
    return when (abs % 10) {
        1 -> one
        2, 3, 4 -> few
        else -> many
    }
}

private fun pluralRuTimes(n: Int): String = pluralRu(n, "раз", "раза", "раз")

private fun dayShortRu(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "пн"
    DayOfWeek.TUESDAY -> "вт"
    DayOfWeek.WEDNESDAY -> "ср"
    DayOfWeek.THURSDAY -> "чт"
    DayOfWeek.FRIDAY -> "пт"
    DayOfWeek.SATURDAY -> "сб"
    DayOfWeek.SUNDAY -> "вс"
}

private fun dayFullRu(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "понедельник"
    DayOfWeek.TUESDAY -> "вторник"
    DayOfWeek.WEDNESDAY -> "среда"
    DayOfWeek.THURSDAY -> "четверг"
    DayOfWeek.FRIDAY -> "пятница"
    DayOfWeek.SATURDAY -> "суббота"
    DayOfWeek.SUNDAY -> "воскресенье"
}

private fun dayShortEn(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Mon"
    DayOfWeek.TUESDAY -> "Tue"
    DayOfWeek.WEDNESDAY -> "Wed"
    DayOfWeek.THURSDAY -> "Thu"
    DayOfWeek.FRIDAY -> "Fri"
    DayOfWeek.SATURDAY -> "Sat"
    DayOfWeek.SUNDAY -> "Sun"
}

private fun dayFullEn(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Monday"
    DayOfWeek.TUESDAY -> "Tuesday"
    DayOfWeek.WEDNESDAY -> "Wednesday"
    DayOfWeek.THURSDAY -> "Thursday"
    DayOfWeek.FRIDAY -> "Friday"
    DayOfWeek.SATURDAY -> "Saturday"
    DayOfWeek.SUNDAY -> "Sunday"
}

private fun monthShortRu(month: Int): String = when (month) {
    1 -> "янв"
    2 -> "фев"
    3 -> "мар"
    4 -> "апр"
    5 -> "май"
    6 -> "июн"
    7 -> "июл"
    8 -> "авг"
    9 -> "сен"
    10 -> "окт"
    11 -> "ноя"
    12 -> "дек"
    else -> month.toString()
}

private fun monthShortEn(month: Int): String = when (month) {
    1 -> "Jan"
    2 -> "Feb"
    3 -> "Mar"
    4 -> "Apr"
    5 -> "May"
    6 -> "Jun"
    7 -> "Jul"
    8 -> "Aug"
    9 -> "Sep"
    10 -> "Oct"
    11 -> "Nov"
    12 -> "Dec"
    else -> month.toString()
}
