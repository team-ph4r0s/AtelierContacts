package team.pharos.calendar.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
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
    val wkst: DayOfWeek = DayOfWeek.MONDAY
)

private const val MAX_INTERVAL = 1000
private const val MAX_COUNT = 10_000
private const val MAX_CANDIDATE_STEPS = 2_000
private const val MAX_RRULE_LENGTH = 512
private const val WINDOW_BUFFER_DAYS = 2L
private const val MIN_MONTH = 1
private const val MAX_MONTH = 12
private const val MIN_MONTH_DAY = -31
private const val MAX_MONTH_DAY = 31
private const val MIN_ORDINAL = -53
private const val MAX_ORDINAL = 53
private const val END_OF_DAY_MILLIS_NANOS = 999_000_000

private val BYDAY_REGEX = Regex("^([+-]?\\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)$", RegexOption.IGNORE_CASE)
private val DATE_ONLY_REGEX = Regex("^\\d{8}$")
private val DATETIME_UTC_REGEX = Regex("^\\d{8}T\\d{6}Z$", RegexOption.IGNORE_CASE)
private val DATETIME_LOCAL_REGEX = Regex("^\\d{8}T\\d{6}$", RegexOption.IGNORE_CASE)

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

fun parseRRule(raw: String?): ParsedRRule? {
    if (raw.isNullOrBlank() || raw.length > MAX_RRULE_LENGTH) return null
    val cleaned = raw.trim().let { text ->
        if (text.startsWith("RRULE:", ignoreCase = true)) text.substring(6).trim() else text
    }
    if (cleaned.isEmpty()) return null

    val parts = mutableMapOf<String, String>()
    for (segment in cleaned.split(';')) {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) continue
        val eqIdx = trimmed.indexOf('=')
        if (eqIdx <= 0 || eqIdx == trimmed.lastIndex) return null
        val key = trimmed.substring(0, eqIdx).trim().uppercase(Locale.ROOT)
        val value = trimmed.substring(eqIdx + 1).trim()
        if (key.isEmpty() || value.isEmpty()) return null
        parts[key] = value
    }

    val freqRaw = parts["FREQ"]?.uppercase(Locale.ROOT) ?: return null
    val freq = runCatching { RRuleFreq.valueOf(freqRaw) }.getOrNull() ?: return null

    val interval = parts["INTERVAL"]?.let { rawInterval ->
        val parsed = rawInterval.toIntOrNull() ?: return null
        if (parsed !in 1..MAX_INTERVAL) return null
        parsed
    } ?: 1

    val count = parts["COUNT"]?.let { rawCount ->
        val parsed = rawCount.toIntOrNull() ?: return null
        if (parsed !in 1..MAX_COUNT) return null
        parsed
    }

    val untilEpochMillis = parts["UNTIL"]?.let { rawUntil ->
        parseUntil(rawUntil) ?: return null
    }

    val byDay = parts["BYDAY"]?.let { rawByDay ->
        parseByDayList(rawByDay) ?: return null
    } ?: emptyList()

    val byMonthDay = parts["BYMONTHDAY"]?.let { rawByMonthDay ->
        parseIntList(rawByMonthDay, MIN_MONTH_DAY, MAX_MONTH_DAY, allowZero = false) ?: return null
    } ?: emptyList()

    val byMonth = parts["BYMONTH"]?.let { rawByMonth ->
        parseIntList(rawByMonth, MIN_MONTH, MAX_MONTH, allowZero = false) ?: return null
    } ?: emptyList()

    val wkst = parts["WKST"]?.let { rawWkst ->
        parseDayCode(rawWkst) ?: return null
    } ?: DayOfWeek.MONDAY

    return ParsedRRule(
        freq = freq,
        interval = interval,
        count = count,
        untilEpochMillis = untilEpochMillis,
        byDay = byDay,
        byMonthDay = byMonthDay,
        byMonth = byMonth,
        wkst = wkst
    )
}

fun formatRRule(rule: ParsedRRule): String {
    val parts = mutableListOf<String>()
    parts += "FREQ=${rule.freq.name}"
    val safeInterval = rule.interval.coerceIn(1, MAX_INTERVAL)
    if (safeInterval != 1) {
        parts += "INTERVAL=$safeInterval"
    }
    rule.count?.let { count ->
        parts += "COUNT=${count.coerceIn(1, MAX_COUNT)}"
    }
    rule.untilEpochMillis?.let { until ->
        parts += "UNTIL=${formatUntilUtc(until)}"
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
        rule.untilEpochMillis != null -> {
            val date = Instant.ofEpochMilli(rule.untilEpochMillis).atZone(ZoneOffset.UTC).toLocalDate()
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

    val eventZone = resolveZone(event.timeZoneId, displayZone)
    val windowStartInstant = windowStartDate.atStartOfDay(displayZone).toInstant().toEpochMilli()
    val windowEndExclusiveInstant = windowEndDate.plusDays(1).atStartOfDay(displayZone).toInstant().toEpochMilli()

    val exdateSet = event.exdates.toHashSet()
    val exdateLocalDates = if (event.isAllDay) {
        event.exdates.mapTo(HashSet()) { Instant.ofEpochMilli(it).atZone(eventZone).toLocalDate() }
    } else {
        emptySet()
    }

    val durationMillis = if (event.isAllDay) 0L else (event.endEpochMillis - event.startEpochMillis).coerceAtLeast(0L)
    val allDayDurationDays = if (event.isAllDay) computeAllDayDurationDays(event, eventZone) else 1L

    val rawStarts = linkedSetOf<Long>()
    val rule = parseRRule(event.rrule)
    if (rule == null) {
        rawStarts += event.startEpochMillis
    } else {
        rawStarts += generateRuleStartMillis(
            event = event,
            rule = rule,
            eventZone = eventZone,
            windowStartDate = windowStartDate,
            windowEndDate = windowEndDate
        )
    }
    for (rdate in event.rdates) {
        rawStarts += rdate
    }

    val sortedStarts = rawStarts.sorted()
    val result = mutableListOf<ExpandedOccurrence>()
    val emittedKeys = HashSet<String>()

    for (occStart in sortedStarts) {
        if (event.isAllDay) {
            val occDate = Instant.ofEpochMilli(occStart).atZone(eventZone).toLocalDate()
            if (occStart in exdateSet || occDate in exdateLocalDates) continue
            sliceAllDayOccurrence(
                event = event,
                startDate = occDate,
                durationDays = allDayDurationDays,
                eventZone = eventZone,
                windowStartDate = windowStartDate,
                windowEndDate = windowEndDate,
                emittedKeys = emittedKeys,
                out = result
            )
        } else {
            if (occStart in exdateSet) continue
            val occEnd = occStart + durationMillis
            if (!overlapsWindow(occStart, occEnd, windowStartInstant, windowEndExclusiveInstant)) continue
            sliceTimedOccurrence(
                event = event,
                occStart = occStart,
                occEnd = occEnd,
                displayZone = displayZone,
                windowStartDate = windowStartDate,
                windowEndDate = windowEndDate,
                emittedKeys = emittedKeys,
                out = result
            )
        }
    }

    return result
}

fun expandAll(
    events: List<CalendarEvent>,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate,
    displayZone: ZoneId = ZoneId.systemDefault()
): List<ExpandedOccurrence> {
    if (events.isEmpty() || windowEndDate.isBefore(windowStartDate)) return emptyList()
    return events
        .flatMap { expandEvent(it, windowStartDate, windowEndDate, displayZone) }
        .sortedWith(
            compareBy<ExpandedOccurrence>(
                { it.displayDate },
                { !it.isAllDay },
                { it.startEpochMillis },
                { it.event.title.lowercase(Locale.ROOT) }
            )
        )
}

private fun resolveZone(timeZoneId: String, fallback: ZoneId): ZoneId {
    val trimmed = timeZoneId.trim()
    if (trimmed.isEmpty()) return fallback
    return runCatching { ZoneId.of(trimmed) }.getOrDefault(fallback)
}

private fun computeAllDayDurationDays(event: CalendarEvent, eventZone: ZoneId): Long {
    if (event.endEpochMillis <= event.startEpochMillis) return 1L
    val startDate = Instant.ofEpochMilli(event.startEpochMillis).atZone(eventZone).toLocalDate()
    val endZdt = Instant.ofEpochMilli(event.endEpochMillis).atZone(eventZone)
    val between = ChronoUnit.DAYS.between(startDate, endZdt.toLocalDate())
    val inclusive = if (endZdt.toLocalTime() != LocalTime.MIDNIGHT) between + 1L else between
    return inclusive.coerceAtLeast(1L)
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
    emittedKeys: MutableSet<String>,
    out: MutableList<ExpandedOccurrence>
) {
    val lastDate = startDate.plusDays(durationDays - 1L)
    if (lastDate.isBefore(windowStartDate) || startDate.isAfter(windowEndDate)) return

    val occStart = startDate.atStartOfDay(eventZone).toInstant().toEpochMilli()
    val occEnd = startDate.plusDays(durationDays).atStartOfDay(eventZone).toInstant().toEpochMilli()
    val isMultiDay = durationDays > 1L

    val sliceStart = if (startDate.isAfter(windowStartDate)) startDate else windowStartDate
    val sliceEnd = if (lastDate.isBefore(windowEndDate)) lastDate else windowEndDate

    var current = sliceStart
    while (!current.isAfter(sliceEnd)) {
        val key = "${event.id}@$occStart:$current"
        if (emittedKeys.add(key)) {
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
    emittedKeys: MutableSet<String>,
    out: MutableList<ExpandedOccurrence>
) {
    val firstDate = Instant.ofEpochMilli(occStart).atZone(displayZone).toLocalDate()
    val lastDate = if (occEnd <= occStart) {
        firstDate
    } else {
        Instant.ofEpochMilli(occEnd - 1L).atZone(displayZone).toLocalDate()
    }
    if (lastDate.isBefore(windowStartDate) || firstDate.isAfter(windowEndDate)) return

    val isMultiDay = lastDate.isAfter(firstDate)
    val sliceStart = if (firstDate.isAfter(windowStartDate)) firstDate else windowStartDate
    val sliceEnd = if (lastDate.isBefore(windowEndDate)) lastDate else windowEndDate

    var current = sliceStart
    while (!current.isAfter(sliceEnd)) {
        val key = "${event.id}@$occStart:$current"
        if (emittedKeys.add(key)) {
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
        current = current.plusDays(1L)
    }
}

private fun generateRuleStartMillis(
    event: CalendarEvent,
    rule: ParsedRRule,
    eventZone: ZoneId,
    windowStartDate: LocalDate,
    windowEndDate: LocalDate
): List<Long> {
    val baseZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(eventZone)
    val baseDate = baseZdt.toLocalDate()
    val baseTime = if (event.isAllDay) LocalTime.MIDNIGHT else baseZdt.toLocalTime()
    val upperLimitDate = windowEndDate.plusDays(WINDOW_BUFFER_DAYS)
    val untilLimit = rule.untilEpochMillis

    val results = mutableListOf<Long>()
    val seenDates = HashSet<LocalDate>()

    var generatedCount = 0
    val includeBase = !event.startEpochMillis.let { untilLimit != null && it > untilLimit }
    if (includeBase) {
        results += event.startEpochMillis
        seenDates += baseDate
        generatedCount = 1
    }
    if (rule.count != null && generatedCount >= rule.count) return results
    if (baseDate.isAfter(upperLimitDate)) return results

    val eventSpanDays = if (event.isAllDay) {
        computeAllDayDurationDays(event, eventZone)
    } else {
        val durationMillis = (event.endEpochMillis - event.startEpochMillis).coerceAtLeast(0L)
        (durationMillis / 86_400_000L) + 1L
    }
    val fastForwardTarget = windowStartDate.minusDays(eventSpanDays + WINDOW_BUFFER_DAYS)
    val canFastForward = rule.count == null && fastForwardTarget.isAfter(baseDate)
    val startPeriod = if (canFastForward) {
        computeFastForwardPeriods(rule.freq, rule.interval, rule.wkst, baseDate, fastForwardTarget)
    } else {
        0L
    }

    var steps = 0
    var period = startPeriod
    val byDaySet = rule.byDay.mapTo(HashSet()) { it.dayOfWeek }
    val byMonthSet = rule.byMonth.toHashSet()
    val byMonthDaySet = rule.byMonthDay.toHashSet()

    while (steps < MAX_CANDIDATE_STEPS) {
        steps++
        val candidateDates = candidateDatesForPeriod(
            freq = rule.freq,
            interval = rule.interval,
            periodIndex = period,
            baseDate = baseDate,
            rule = rule,
            byDaySet = byDaySet,
            byMonthSet = byMonthSet,
            byMonthDaySet = byMonthDaySet
        )
        period++

        val periodFloor = periodStartDate(rule.freq, rule.interval, period - 1L, baseDate, rule.wkst)
        if (periodFloor.isAfter(upperLimitDate)) break

        for (candidateDate in candidateDates) {
            if (candidateDate.isBefore(baseDate)) continue
            if (candidateDate.isAfter(upperLimitDate)) return results
            if (!seenDates.add(candidateDate)) continue

            val candidateStartMillis = toOccurrenceStartMillis(candidateDate, baseTime, eventZone)
            if (untilLimit != null && candidateStartMillis > untilLimit) return results

            results += candidateStartMillis
            generatedCount++
            if (rule.count != null && generatedCount >= rule.count) return results
        }
    }

    return results
}

private fun toOccurrenceStartMillis(date: LocalDate, time: LocalTime, zone: ZoneId): Long {
    return ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli()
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

private fun periodStartDate(
    freq: RRuleFreq,
    interval: Int,
    periodIndex: Long,
    baseDate: LocalDate,
    wkst: DayOfWeek
): LocalDate {
    val offset = periodIndex * interval.toLong()
    return when (freq) {
        RRuleFreq.DAILY -> baseDate.plusDays(offset)
        RRuleFreq.WEEKLY -> weekStart(baseDate, wkst).plusWeeks(offset)
        RRuleFreq.MONTHLY -> YearMonth.from(baseDate).plusMonths(offset).atDay(1)
        RRuleFreq.YEARLY -> LocalDate.of((baseDate.year + offset).coerceIn(Year.MIN_VALUE.toLong(), Year.MAX_VALUE.toLong()).toInt(), 1, 1)
    }
}

private fun candidateDatesForPeriod(
    freq: RRuleFreq,
    interval: Int,
    periodIndex: Long,
    baseDate: LocalDate,
    rule: ParsedRRule,
    byDaySet: Set<DayOfWeek>,
    byMonthSet: Set<Int>,
    byMonthDaySet: Set<Int>
): List<LocalDate> {
    val offset = periodIndex * interval.toLong()
    return when (freq) {
        RRuleFreq.DAILY -> {
            val d = baseDate.plusDays(offset)
            if (!matchesMonthFilter(d, byMonthSet)) return emptyList()
            if (!matchesMonthDayFilter(d, byMonthDaySet)) return emptyList()
            if (byDaySet.isNotEmpty() && d.dayOfWeek !in byDaySet) return emptyList()
            listOf(d)
        }
        RRuleFreq.WEEKLY -> {
            val startOfWeek = weekStart(baseDate, rule.wkst).plusWeeks(offset)
            val targetDays = if (rule.byDay.isNotEmpty()) {
                rule.byDay.mapTo(HashSet()) { it.dayOfWeek }
            } else {
                setOf(baseDate.dayOfWeek)
            }
            (0L..6L)
                .map { startOfWeek.plusDays(it) }
                .filter { d ->
                    d.dayOfWeek in targetDays &&
                        matchesMonthFilter(d, byMonthSet) &&
                        matchesMonthDayFilter(d, byMonthDaySet)
                }
        }
        RRuleFreq.MONTHLY -> {
            val ym = YearMonth.from(baseDate).plusMonths(offset)
            if (byMonthSet.isNotEmpty() && ym.monthValue !in byMonthSet) return emptyList()
            resolveMonthCandidates(ym, baseDate.dayOfMonth, rule.byDay, rule.byMonthDay, allowLeapFallback = false)
        }
        RRuleFreq.YEARLY -> {
            val yearLong = baseDate.year.toLong() + offset
            if (yearLong !in Year.MIN_VALUE.toLong()..Year.MAX_VALUE.toLong()) return emptyList()
            resolveYearCandidates(yearLong.toInt(), baseDate, rule.byMonth, rule.byDay, rule.byMonthDay)
        }
    }
}

private fun resolveYearCandidates(
    year: Int,
    baseDate: LocalDate,
    byMonth: List<Int>,
    byDay: List<RRuleWeekday>,
    byMonthDay: List<Int>
): List<LocalDate> {
    if (byMonth.isEmpty() && byMonthDay.isEmpty() && byDay.isNotEmpty()) {
        val fromByDay = resolveYearByDay(year, byDay)
        return fromByDay.distinct().sorted()
    }
    val months = if (byMonth.isNotEmpty()) byMonth.distinct().sorted() else listOf(baseDate.monthValue)
    val isLeapBirthdayBase = baseDate.monthValue == 2 && baseDate.dayOfMonth == 29 && byDay.isEmpty() && byMonthDay.isEmpty()
    val dates = mutableListOf<LocalDate>()
    for (month in months) {
        val ym = YearMonth.of(year, month)
        dates += resolveMonthCandidates(
            ym = ym,
            fallbackDay = baseDate.dayOfMonth,
            byDay = byDay,
            byMonthDay = byMonthDay,
            allowLeapFallback = isLeapBirthdayBase && month == 2
        )
    }
    return dates.distinct().sorted()
}

private fun resolveYearByDay(year: Int, byDay: List<RRuleWeekday>): List<LocalDate> {
    val firstDay = LocalDate.of(year, 1, 1)
    val lastDay = LocalDate.of(year, 12, 31)
    val out = mutableListOf<LocalDate>()
    for (spec in byDay) {
        val ord = spec.ordinal
        if (ord == null) {
            var d = firstDay
            while (d.dayOfWeek != spec.dayOfWeek) d = d.plusDays(1)
            while (!d.isAfter(lastDay)) {
                out += d
                d = d.plusWeeks(1)
            }
        } else if (ord > 0) {
            var d = firstDay
            while (d.dayOfWeek != spec.dayOfWeek) d = d.plusDays(1)
            val candidate = d.plusWeeks((ord - 1).toLong())
            if (candidate.year == year) out += candidate
        } else {
            var d = lastDay
            while (d.dayOfWeek != spec.dayOfWeek) d = d.minusDays(1)
            val candidate = d.minusWeeks((-ord - 1).toLong())
            if (candidate.year == year) out += candidate
        }
    }
    return out
}

private fun resolveMonthCandidates(
    ym: YearMonth,
    fallbackDay: Int,
    byDay: List<RRuleWeekday>,
    byMonthDay: List<Int>,
    allowLeapFallback: Boolean
): List<LocalDate> {
    val hasByDay = byDay.isNotEmpty()
    val hasByMonthDay = byMonthDay.isNotEmpty()

    if (!hasByDay && !hasByMonthDay) {
        val len = ym.lengthOfMonth()
        return when {
            fallbackDay in 1..len -> listOf(ym.atDay(fallbackDay))
            allowLeapFallback && fallbackDay == 29 && ym.month == Month.FEBRUARY -> listOf(ym.atDay(28))
            else -> emptyList()
        }
    }

    val daySet = if (hasByDay) resolveMonthByDay(ym, byDay) else emptySet()
    val monthDaySet = if (hasByMonthDay) resolveMonthByMonthDay(ym, byMonthDay) else emptySet()

    val combined = when {
        hasByDay && hasByMonthDay -> daySet.intersect(monthDaySet)
        hasByDay -> daySet
        else -> monthDaySet
    }
    return combined.sorted()
}

private fun resolveMonthByDay(ym: YearMonth, byDay: List<RRuleWeekday>): Set<LocalDate> {
    val first = ym.atDay(1)
    val last = ym.atEndOfMonth()
    val out = HashSet<LocalDate>()
    for (spec in byDay) {
        val ord = spec.ordinal
        if (ord == null) {
            var d = first
            while (d.dayOfWeek != spec.dayOfWeek) d = d.plusDays(1)
            while (!d.isAfter(last)) {
                out += d
                d = d.plusWeeks(1)
            }
        } else if (ord > 0) {
            var d = first
            while (d.dayOfWeek != spec.dayOfWeek) d = d.plusDays(1)
            val candidate = d.plusWeeks((ord - 1).toLong())
            if (YearMonth.from(candidate) == ym) out += candidate
        } else {
            var d = last
            while (d.dayOfWeek != spec.dayOfWeek) d = d.minusDays(1)
            val candidate = d.minusWeeks((-ord - 1).toLong())
            if (YearMonth.from(candidate) == ym) out += candidate
        }
    }
    return out
}

private fun resolveMonthByMonthDay(ym: YearMonth, byMonthDay: List<Int>): Set<LocalDate> {
    val len = ym.lengthOfMonth()
    val out = HashSet<LocalDate>()
    for (day in byMonthDay) {
        val resolved = if (day > 0) day else len + 1 + day
        if (resolved in 1..len) {
            out += ym.atDay(resolved)
        }
    }
    return out
}

private fun matchesMonthFilter(date: LocalDate, byMonthSet: Set<Int>): Boolean {
    return byMonthSet.isEmpty() || date.monthValue in byMonthSet
}

private fun matchesMonthDayFilter(date: LocalDate, byMonthDaySet: Set<Int>): Boolean {
    if (byMonthDaySet.isEmpty()) return true
    val len = date.lengthOfMonth()
    val dom = date.dayOfMonth
    val negDom = dom - len - 1
    return dom in byMonthDaySet || negDom in byMonthDaySet
}

private fun weekStart(date: LocalDate, wkst: DayOfWeek): LocalDate {
    val diff = (date.dayOfWeek.value - wkst.value + 7) % 7
    return date.minusDays(diff.toLong())
}

private fun parseByDayList(raw: String): List<RRuleWeekday>? {
    val tokens = raw.split(',')
    if (tokens.isEmpty()) return null
    val result = mutableListOf<RRuleWeekday>()
    for (token in tokens) {
        val trimmed = token.trim()
        val match = BYDAY_REGEX.matchEntire(trimmed) ?: return null
        val ordStr = match.groupValues[1]
        val ordinal = if (ordStr.isEmpty()) {
            null
        } else {
            val parsed = ordStr.toIntOrNull() ?: return null
            if (parsed == 0 || parsed !in MIN_ORDINAL..MAX_ORDINAL) return null
            parsed
        }
        val dayOfWeek = parseDayCode(match.groupValues[2]) ?: return null
        result += RRuleWeekday(ordinal, dayOfWeek)
    }
    return result
}

private fun parseIntList(raw: String, min: Int, max: Int, allowZero: Boolean): List<Int>? {
    val tokens = raw.split(',')
    if (tokens.isEmpty()) return null
    val result = mutableListOf<Int>()
    for (token in tokens) {
        val parsed = token.trim().toIntOrNull() ?: return null
        if (parsed !in min..max) return null
        if (!allowZero && parsed == 0) return null
        result += parsed
    }
    return result
}

private fun parseUntil(raw: String): Long? {
    val trimmed = raw.trim()
    return runCatching {
        when {
            DATE_ONLY_REGEX.matches(trimmed) -> {
                LocalDate.parse(trimmed, BASIC_DATE_FORMAT)
                    .atTime(23, 59, 59, END_OF_DAY_MILLIS_NANOS)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
            DATETIME_UTC_REGEX.matches(trimmed) -> {
                LocalDateTime.parse(trimmed.dropLast(1).uppercase(Locale.ROOT), BASIC_DATETIME_FORMAT)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
            DATETIME_LOCAL_REGEX.matches(trimmed) -> {
                LocalDateTime.parse(trimmed.uppercase(Locale.ROOT), BASIC_DATETIME_FORMAT)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
            else -> null
        }
    }.getOrNull()
}

private fun formatUntilUtc(epochMillis: Long): String {
    val ldt = Instant.ofEpochMilli(epochMillis).atZone(ZoneOffset.UTC).toLocalDateTime()
    return ldt.format(BASIC_DATETIME_FORMAT) + "Z"
}

private fun parseDayCode(code: String): DayOfWeek? = when (code.trim().uppercase(Locale.ROOT)) {
    "MO" -> DayOfWeek.MONDAY
    "TU" -> DayOfWeek.TUESDAY
    "WE" -> DayOfWeek.WEDNESDAY
    "TH" -> DayOfWeek.THURSDAY
    "FR" -> DayOfWeek.FRIDAY
    "SA" -> DayOfWeek.SATURDAY
    "SU" -> DayOfWeek.SUNDAY
    else -> null
}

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
