package team.pharos.calendar.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

enum class QuickEntryChipKind { DATE, TIME, DURATION, REPEAT, LOCATION, TASK, REMINDER }

data class QuickEntryChip(
    val kind: QuickEntryChipKind,
    val text: String
)

data class ParsedQuickEntry(
    val title: String,
    val date: LocalDate,
    val hasExplicitDate: Boolean,
    val startMinutes: Int?,
    val durationMinutes: Int?,
    val isAllDay: Boolean,
    val location: String,
    val rrule: String?,
    val isTask: Boolean,
    val reminderMinutes: Int? = null,
    val detectedChips: List<QuickEntryChip> = emptyList()
)

object NaturalLanguageEventParser {
    const val DEFAULT_TIMED_DURATION_MINUTES = 60
    const val DEFAULT_START_HOUR = 9

    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
    private const val MAX_DURATION_MINUTES = MINUTES_PER_DAY
    private const val MAX_REMINDER_MINUTES = 28 * MINUTES_PER_DAY
    private const val MAX_RELATIVE_DAYS = 3650L
    private const val NOON_MINUTES = 12 * MINUTES_PER_HOUR
    private const val MIDNIGHT_MINUTES = 0
    private const val MAX_INPUT_LENGTH = 512

    private const val WB_START = "(?<![\\p{L}\\p{N}_])"
    private const val WB_END = "(?![\\p{L}\\p{N}_])"
    private const val NUM_BOUNDARY_START = "(?<![\\p{L}\\p{N}_-])"
    private const val NUM_BOUNDARY_END = "(?![\\p{L}\\p{N}_-])"
    private const val DASH_CLASS = "[-–—−]"

    private val TASK_PREFIX_REGEX = Regex(
        "^\\s*(todo|task|задача)\\s*:\\s*",
        RegexOption.IGNORE_CASE
    )
    private val LOCATION_REGEX = Regex(
        "(^|[\\s(\\[])@(?:\"([^\"]+)\"|'([^']+)'|([^\\s,;()\\[\\]]+))"
    )
    private val ALL_DAY_REGEX = Regex(
        "$WB_START(?:(?:на\\s+)?весь\\s+день|all[-\\s]day)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REMINDER_HALF_HOUR_REGEX = Regex(
        "$WB_START(?:напомни(?:ть)?\\s+)?за\\s+полчаса$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REMINDER_RU_REGEX = Regex(
        "$WB_START(?:напомни(?:ть)?\\s+)?за\\s+(\\d+(?:[.,]\\d+)?)\\s*(мин(?:ут[уы]?)?|м|ч(?:ас(?:а|ов)?)?|д(?:ень|ня|ней|н)?)\\.?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REMINDER_EN_REGEX = Regex(
        "$WB_START" + "remind(?:\\s+me)?\\s+(?:in\\s+)?(\\d+(?:[.,]\\d+)?)\\s*(m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days)(?:\\s+before)?$WB_END",
        RegexOption.IGNORE_CASE
    )

    private val REPEAT_PATTERNS: List<Pair<Regex, (MatchResult) -> String>> = listOf(
        Regex("$WB_START(?:every\\s+weekday|по\\s+будням|каждый\\s+будний\\s+день|weekdays)$WB_END", RegexOption.IGNORE_CASE) to
            { "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR" },
        Regex("$WB_START(?:every\\s+weekend|по\\s+выходным|weekends)$WB_END", RegexOption.IGNORE_CASE) to
            { "FREQ=WEEKLY;BYDAY=SA,SU" },
        Regex(
            "$WB_START(?:кажд(?:ый|ую|ое)\\s+|по\\s+)(понедельник(?:ам)?|пн|вторник(?:ам)?|вт|сред(?:у|а|ам)|ср|четверг(?:ам)?|чт|пятниц(?:у|а|ам)|пт|суббот(?:у|а|ам)|сб|воскресень(?:е|я|ям)|вс)$WB_END",
            RegexOption.IGNORE_CASE
        ) to { match ->
            val code = resolveRuWeekday(match.groupValues[1])?.let(::dayCode)
            if (code != null) "FREQ=WEEKLY;BYDAY=$code" else "FREQ=WEEKLY"
        },
        Regex(
            "$WB_START" + "every\\s+(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun)s?$WB_END",
            RegexOption.IGNORE_CASE
        ) to { match ->
            val code = resolveEnWeekday(match.groupValues[1])?.let(::dayCode)
            if (code != null) "FREQ=WEEKLY;BYDAY=$code" else "FREQ=WEEKLY"
        },
        Regex("$WB_START(?:каждый\\s+день|ежедневно|every\\s+day|daily)$WB_END", RegexOption.IGNORE_CASE) to
            { "FREQ=DAILY" },
        Regex("$WB_START(?:каждую\\s+неделю|еженедельно|every\\s+week|weekly)$WB_END", RegexOption.IGNORE_CASE) to
            { "FREQ=WEEKLY" },
        Regex("$WB_START(?:каждый\\s+месяц|ежемесячно|every\\s+month|monthly)$WB_END", RegexOption.IGNORE_CASE) to
            { "FREQ=MONTHLY" },
        Regex("$WB_START(?:каждый\\s+год|ежегодно|every\\s+year|yearly|annually)$WB_END", RegexOption.IGNORE_CASE) to
            { "FREQ=YEARLY" }
    )

    private val DURATION_COMPOUND_RU_REGEX = Regex(
        "$WB_START(?:на\\s+)?(\\d+)\\s*ч(?:ас(?:а|ов)?)?\\.?\\s+(\\d+)\\s*мин(?:ут[уы]?)?\\.?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_COMPOUND_EN_REGEX = Regex(
        "$WB_START(?:for\\s+)?(\\d+)\\s*(?:h|hr|hrs|hour|hours)\\s+(\\d+)\\s*(?:m|min|mins|minute|minutes)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_HALF_HOUR_RU_REGEX = Regex(
        "$WB_START(?:на\\s+)?полчаса$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_HALF_HOUR_EN_REGEX = Regex(
        "$WB_START(?:for\\s+)?(?:half\\s+an\\s+hour|a\\s+half\\s+hour)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_RU_REGEX = Regex(
        "$WB_START(?:на\\s+)?(\\d+(?:[.,]\\d+)?)\\s*(мин(?:ут[уы]?)?|м|ч(?:ас(?:а|ов)?)?)\\.?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_EN_REGEX = Regex(
        "$WB_START(?:for\\s+)?(\\d+(?:[.,]\\d+)?)\\s*(m|min|mins|minute|minutes|h|hr|hrs|hour|hours)$WB_END",
        RegexOption.IGNORE_CASE
    )

    private val DATE_ISO_REGEX = Regex(
        "$NUM_BOUNDARY_START(\\d{4})-(\\d{1,2})-(\\d{1,2})$NUM_BOUNDARY_END"
    )
    private val DATE_DOT_REGEX = Regex(
        "$WB_START(?:(?:на|в)\\s+)?(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{2,4}))?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val RU_MONTH_NAMES =
        "января|январь|январе|янв\\.?|февраля|февраль|феврале|фев\\.?|марта|март|марте|мар\\.?|апреля|апрель|апреле|апр\\.?|мая|май|мае|июня|июнь|июне|июн\\.?|июля|июль|июле|июл\\.?|августа|август|августе|авг\\.?|сентября|сентябрь|сентябре|сент\\.?|сен\\.?|октября|октябрь|октябре|окт\\.?|ноября|ноябрь|ноябре|нояб\\.?|ноя\\.?|декабря|декабрь|декабре|дек\\.?"
    private val DATE_RU_MONTH_REGEX = Regex(
        "$WB_START(?:(?:на)\\s+)?(\\d{1,2})\\s+($RU_MONTH_NAMES)(?:\\s+(\\d{4}))?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val EN_MONTH_NAMES =
        "january|jan\\.?|february|feb\\.?|march|mar\\.?|april|apr\\.?|may|june|jun\\.?|july|jul\\.?|august|aug\\.?|september|sept\\.?|sep\\.?|october|oct\\.?|november|nov\\.?|december|dec\\.?"
    private val DATE_EN_MONTH_FIRST_REGEX = Regex(
        "$WB_START(?:on\\s+)?($EN_MONTH_NAMES)\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DATE_EN_DAY_FIRST_REGEX = Regex(
        "$WB_START(?:on\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?($EN_MONTH_NAMES)(?:,?\\s+(\\d{4}))?$WB_END",
        RegexOption.IGNORE_CASE
    )

    private val REL_IN_DAYS_RU_REGEX = Regex(
        "$WB_START" + "через\\s+(\\d+)\\s*(?:дн(?:я|ей)?\\.?|день|д\\.?)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REL_NEXT_WEEK_RU_REGEX = Regex(
        "$WB_START" + "через\\s+неделю$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REL_DAY_AFTER_TOMORROW_RU_REGEX = Regex(
        "$WB_START" + "послезавтра$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REL_TOMORROW_RU_REGEX = Regex("$WB_START" + "завтра$WB_END", RegexOption.IGNORE_CASE)
    private val REL_TODAY_RU_REGEX = Regex("$WB_START" + "сегодня$WB_END", RegexOption.IGNORE_CASE)
    private val REL_IN_DAYS_EN_REGEX = Regex(
        "$WB_START" + "in\\s+(\\d+)\\s+days?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REL_NEXT_WEEK_EN_REGEX = Regex(
        "$WB_START" + "next\\s+week$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REL_DAY_AFTER_TOMORROW_EN_REGEX = Regex(
        "$WB_START" + "day\\s+after\\s+tomorrow$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REL_TOMORROW_EN_REGEX = Regex("$WB_START" + "tomorrow$WB_END", RegexOption.IGNORE_CASE)
    private val REL_TODAY_EN_REGEX = Regex("$WB_START" + "today$WB_END", RegexOption.IGNORE_CASE)

    private val WEEKDAY_RU_REGEX = Regex(
        "$WB_START(?:(?:в|во)\\s+)?(?:(следующ(?:ий|ую|ее)|след\\.?)\\s+)?(понедельник|пн|вторник|вт|среду|среда|ср|четверг|чт|пятницу|пятница|пт|субботу|суббота|сб|воскресенье|вс)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val WEEKDAY_EN_REGEX = Regex(
        "$WB_START(?:on\\s+)?(?:(next)\\s+)?(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun)$WB_END",
        RegexOption.IGNORE_CASE
    )

    private val TIME_RANGE_WORDS_RU_REGEX = Regex(
        "$WB_START" + "с\\s+(\\d{1,2})(?::(\\d{2}))?\\s*до\\s+(\\d{1,2})(?::(\\d{2}))?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val TIME_RANGE_WORDS_EN_REGEX = Regex(
        "$WB_START" + "from\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\s+to\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val TIME_RANGE_DASH_REGEX = Regex(
        "$NUM_BOUNDARY_START(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\s*$DASH_CLASS\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?$NUM_BOUNDARY_END",
        RegexOption.IGNORE_CASE
    )

    private val TIME_NOON_REGEX = Regex("$WB_START(?:(?:в|at)\\s+)?(?:полдень|noon)$WB_END", RegexOption.IGNORE_CASE)
    private val TIME_MIDNIGHT_REGEX = Regex("$WB_START(?:(?:в|at)\\s+)?(?:полночь|midnight)$WB_END", RegexOption.IGNORE_CASE)
    private val TIME_COLON_REGEX = Regex(
        "$WB_START(?:(?:в|at)\\s+)?(\\d{1,2}):(\\d{2})(?:\\s*(am|pm))?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val TIME_MERIDIEM_REGEX = Regex(
        "$WB_START(?:(?:в|at)\\s+)?(\\d{1,2})\\s*(am|pm)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val TIME_PREFIXED_HOUR_REGEX = Regex(
        "$WB_START(?:в|at)\\s+(\\d{1,2})$WB_END",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val EDGE_PUNCTUATION = charArrayOf('-', '–', '—', ',', ';', ':')

    fun parse(
        input: String,
        anchorDate: LocalDate = LocalDate.now(),
        @Suppress("UNUSED_PARAMETER") anchorTime: LocalTime = LocalTime.now()
    ): ParsedQuickEntry {
        val originalTrimmed = input.take(MAX_INPUT_LENGTH).trim()
        if (originalTrimmed.isEmpty()) {
            return ParsedQuickEntry(
                title = "",
                date = anchorDate,
                hasExplicitDate = false,
                startMinutes = null,
                durationMinutes = null,
                isAllDay = true,
                location = "",
                rrule = null,
                isTask = false
            )
        }

        val chips = mutableListOf<QuickEntryChip>()
        val taskRes = extractTaskPrefix(originalTrimmed)
        val isTask = taskRes.value == true
        if (isTask) chips += QuickEntryChip(QuickEntryChipKind.TASK, taskRes.matchedText ?: "Task")

        val locRes = extractLocation(taskRes.remaining)
        val location = locRes.value.orEmpty()

        val remRes = extractReminder(locRes.remaining)
        val reminderMinutes = remRes.value

        val repRes = extractRecurrence(remRes.remaining)
        val rrule = repRes.value

        val allDayRes = extractAllDayFlag(repRes.remaining)
        val explicitAllDay = allDayRes.value == true

        val durRes = extractDuration(allDayRes.remaining)
        val dateRes = extractDate(durRes.remaining, anchorDate)
        val timeRes = extractTime(dateRes.remaining)

        val resolvedDate = dateRes.value ?: resolveDateFromRRule(rrule, anchorDate) ?: anchorDate
        val hasExplicitDate = dateRes.value != null
        val startMinutes = if (explicitAllDay) null else timeRes.value?.startMinutes
        val durationMinutes = if (explicitAllDay) null else (timeRes.value?.durationMinutes ?: durRes.value)
        val isAllDay = explicitAllDay || (startMinutes == null && durationMinutes == null)

        appendChips(chips, dateRes, timeRes, durRes, repRes, location, remRes)

        val cleanedTitle = cleanTitle(timeRes.remaining).ifEmpty { originalTrimmed }
        return ParsedQuickEntry(
            title = cleanedTitle,
            date = resolvedDate,
            hasExplicitDate = hasExplicitDate,
            startMinutes = startMinutes,
            durationMinutes = durationMinutes,
            isAllDay = isAllDay,
            location = location,
            rrule = rrule,
            isTask = isTask,
            reminderMinutes = reminderMinutes,
            detectedChips = chips
        )
    }

    fun toCalendarEvent(
        parsed: ParsedQuickEntry,
        calendarId: String,
        zone: ZoneId,
        defaultReminderMinutes: Int?
    ): CalendarEvent {
        val startMillis: Long
        val endMillis: Long
        val timeZoneId: String
        if (parsed.isAllDay) {
            startMillis = parsed.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            endMillis = parsed.date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            timeZoneId = "UTC"
        } else {
            val startMin = (parsed.startMinutes ?: (DEFAULT_START_HOUR * MINUTES_PER_HOUR))
                .coerceIn(0, MINUTES_PER_DAY - 1)
            val durationMin = (parsed.durationMinutes ?: DEFAULT_TIMED_DURATION_MINUTES).coerceAtLeast(1)
            val startZdt = parsed.date.atTime(startMin / MINUTES_PER_HOUR, startMin % MINUTES_PER_HOUR).atZone(zone)
            val endZdt = startZdt.plusMinutes(durationMin.toLong())
            startMillis = startZdt.toInstant().toEpochMilli()
            endMillis = endZdt.toInstant().toEpochMilli()
            timeZoneId = zone.id
        }
        return CalendarEvent(
            id = "",
            uid = "${UUID.randomUUID()}@pharos.local",
            calendarId = calendarId,
            title = parsed.title,
            location = parsed.location,
            startEpochMillis = startMillis,
            endEpochMillis = endMillis,
            timeZoneId = timeZoneId,
            isAllDay = parsed.isAllDay,
            rrule = parsed.rrule,
            reminderMinutes = parsed.reminderMinutes ?: defaultReminderMinutes,
            isTask = parsed.isTask,
            source = CalendarSource.LOCAL
        )
    }

    private data class ExtractResult<T>(
        val value: T?,
        val matchedText: String?,
        val remaining: String
    )

    private data class TimeResult(
        val startMinutes: Int,
        val durationMinutes: Int?,
        val displayLabel: String
    )

    private fun extractTaskPrefix(text: String): ExtractResult<Boolean> {
        val match = TASK_PREFIX_REGEX.find(text) ?: return ExtractResult(false, null, text)
        val label = match.groupValues[1]
        val remaining = text.removeRange(match.range)
        return ExtractResult(true, label, remaining)
    }

    private fun extractLocation(text: String): ExtractResult<String> {
        val match = LOCATION_REGEX.find(text) ?: return ExtractResult(null, null, text)
        val leading = match.groupValues[1]
        val rawLocation = match.groupValues[2].ifEmpty {
            match.groupValues[3].ifEmpty { match.groupValues[4] }
        }
        val cleaned = if (match.groupValues[2].isEmpty() && match.groupValues[3].isEmpty()) {
            rawLocation.trimEnd('.', ',', ';', ':', '!', '?')
        } else {
            rawLocation.trim()
        }
        if (cleaned.isEmpty()) return ExtractResult(null, null, text)
        val remaining = text.replaceRange(match.range, "$leading ")
        return ExtractResult(cleaned, cleaned, remaining)
    }

    private fun extractReminder(text: String): ExtractResult<Int> {
        REMINDER_HALF_HOUR_REGEX.find(text)?.let { match ->
            return ExtractResult(30, match.value.trim(), text.replaceRange(match.range, " "))
        }
        REMINDER_RU_REGEX.find(text)?.let { match ->
            val minutes = computeUnitMinutes(match.groupValues[1], match.groupValues[2])
            if (minutes != null && minutes in 1..MAX_REMINDER_MINUTES) {
                return ExtractResult(minutes, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        REMINDER_EN_REGEX.find(text)?.let { match ->
            val minutes = computeUnitMinutes(match.groupValues[1], match.groupValues[2])
            if (minutes != null && minutes in 1..MAX_REMINDER_MINUTES) {
                return ExtractResult(minutes, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        return ExtractResult(null, null, text)
    }

    private fun extractRecurrence(text: String): ExtractResult<String> {
        for ((regex, builder) in REPEAT_PATTERNS) {
            val match = regex.find(text) ?: continue
            val rrule = builder(match)
            return ExtractResult(rrule, match.value.trim(), text.replaceRange(match.range, " "))
        }
        return ExtractResult(null, null, text)
    }

    private fun extractAllDayFlag(text: String): ExtractResult<Boolean> {
        val match = ALL_DAY_REGEX.find(text) ?: return ExtractResult(false, null, text)
        return ExtractResult(true, match.value.trim(), text.replaceRange(match.range, " "))
    }

    private fun extractDuration(text: String): ExtractResult<Int> {
        val compound = DURATION_COMPOUND_RU_REGEX.find(text) ?: DURATION_COMPOUND_EN_REGEX.find(text)
        if (compound != null) {
            val hours = compound.groupValues[1].toIntOrNull()
            val mins = compound.groupValues[2].toIntOrNull()
            val total = if (hours != null && mins != null) hours * MINUTES_PER_HOUR + mins else null
            if (total != null && total in 1..MAX_DURATION_MINUTES) {
                return ExtractResult(total, compound.value.trim(), text.replaceRange(compound.range, " "))
            }
        }
        val halfHour = DURATION_HALF_HOUR_RU_REGEX.find(text) ?: DURATION_HALF_HOUR_EN_REGEX.find(text)
        if (halfHour != null) {
            return ExtractResult(30, halfHour.value.trim(), text.replaceRange(halfHour.range, " "))
        }
        for (regex in listOf(DURATION_RU_REGEX, DURATION_EN_REGEX)) {
            val match = regex.find(text) ?: continue
            val minutes = computeUnitMinutes(match.groupValues[1], match.groupValues[2])
            if (minutes != null && minutes in 1..MAX_DURATION_MINUTES) {
                return ExtractResult(minutes, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        return ExtractResult(null, null, text)
    }

    private fun extractDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate> {
        return extractNumericDate(text, anchorDate)
            ?: extractNamedMonthDate(text, anchorDate)
            ?: extractRelativeDate(text, anchorDate)
            ?: extractWeekdayDate(text, anchorDate)
            ?: ExtractResult(null, null, text)
    }

    private fun extractNumericDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? {
        for (match in DATE_ISO_REGEX.findAll(text)) {
            val date = safeLocalDate(
                match.groupValues[1].toIntOrNull(),
                match.groupValues[2].toIntOrNull(),
                match.groupValues[3].toIntOrNull()
            )
            if (date != null) {
                return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        for (match in DATE_DOT_REGEX.findAll(text)) {
            val dayStr = match.groupValues[1]
            val monthStr = match.groupValues[2]
            val rawYearStr = match.groupValues[3]
            if (rawYearStr.isEmpty() && (dayStr.length < 2 || monthStr.length < 2)) continue
            val day = dayStr.toIntOrNull()
            val month = monthStr.toIntOrNull()
            val rawYear = rawYearStr.takeIf { it.isNotEmpty() }?.toIntOrNull()
            val year = rawYear?.let { if (it < 100) 2000 + it else it }
            val date = resolveDateWithOptionalYear(year, month, day, anchorDate)
            if (date != null) {
                return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        return null
    }

    private fun extractNamedMonthDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? {
        DATE_RU_MONTH_REGEX.find(text)?.let { match ->
            val day = match.groupValues[1].toIntOrNull()
            val month = resolveRuMonth(match.groupValues[2])
            val year = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
            val date = resolveDateWithOptionalYear(year, month, day, anchorDate)
            if (date != null) {
                return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        DATE_EN_MONTH_FIRST_REGEX.find(text)?.let { match ->
            val month = resolveEnMonth(match.groupValues[1])
            val day = match.groupValues[2].toIntOrNull()
            val year = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
            val date = resolveDateWithOptionalYear(year, month, day, anchorDate)
            if (date != null) {
                return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        DATE_EN_DAY_FIRST_REGEX.find(text)?.let { match ->
            val day = match.groupValues[1].toIntOrNull()
            val month = resolveEnMonth(match.groupValues[2])
            val year = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull()
            val date = resolveDateWithOptionalYear(year, month, day, anchorDate)
            if (date != null) {
                return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        return null
    }

    private fun extractRelativeDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? {
        val fixedOffsets: List<Pair<Regex, Long>> = listOf(
            REL_DAY_AFTER_TOMORROW_RU_REGEX to 2L,
            REL_DAY_AFTER_TOMORROW_EN_REGEX to 2L,
            REL_NEXT_WEEK_RU_REGEX to 7L,
            REL_NEXT_WEEK_EN_REGEX to 7L,
            REL_TOMORROW_RU_REGEX to 1L,
            REL_TOMORROW_EN_REGEX to 1L,
            REL_TODAY_RU_REGEX to 0L,
            REL_TODAY_EN_REGEX to 0L
        )
        for ((regex, offset) in fixedOffsets) {
            val match = regex.find(text) ?: continue
            return ExtractResult(anchorDate.plusDays(offset), match.value.trim(), text.replaceRange(match.range, " "))
        }
        for (regex in listOf(REL_IN_DAYS_RU_REGEX, REL_IN_DAYS_EN_REGEX)) {
            val match = regex.find(text) ?: continue
            val days = match.groupValues[1].toLongOrNull() ?: continue
            if (days in 0L..MAX_RELATIVE_DAYS) {
                return ExtractResult(anchorDate.plusDays(days), match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        return null
    }

    private fun extractWeekdayDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? {
        WEEKDAY_RU_REGEX.find(text)?.let { match ->
            val isNext = match.groupValues[1].isNotEmpty()
            val weekday = resolveRuWeekday(match.groupValues[2]) ?: return@let
            return ExtractResult(nextWeekday(anchorDate, weekday, isNext), match.value.trim(), text.replaceRange(match.range, " "))
        }
        WEEKDAY_EN_REGEX.find(text)?.let { match ->
            val isNext = match.groupValues[1].isNotEmpty()
            val weekday = resolveEnWeekday(match.groupValues[2]) ?: return@let
            return ExtractResult(nextWeekday(anchorDate, weekday, isNext), match.value.trim(), text.replaceRange(match.range, " "))
        }
        return null
    }

    private fun extractTime(text: String): ExtractResult<TimeResult> {
        return extractTimeRange(text)
            ?: extractSingleTime(text)
            ?: ExtractResult(null, null, text)
    }

    private fun extractTimeRange(text: String): ExtractResult<TimeResult>? {
        TIME_RANGE_WORDS_RU_REGEX.find(text)?.let { match ->
            val res = buildRangeResult(
                match.groupValues[1], match.groupValues[2], "",
                match.groupValues[3], match.groupValues[4], ""
            )
            if (res != null) return ExtractResult(res, res.displayLabel, text.replaceRange(match.range, " "))
        }
        for (regex in listOf(TIME_RANGE_WORDS_EN_REGEX, TIME_RANGE_DASH_REGEX)) {
            val match = regex.find(text) ?: continue
            val res = buildRangeResult(
                match.groupValues[1], match.groupValues[2], match.groupValues[3],
                match.groupValues[4], match.groupValues[5], match.groupValues[6]
            )
            if (res != null) return ExtractResult(res, res.displayLabel, text.replaceRange(match.range, " "))
        }
        return null
    }

    private fun buildRangeResult(
        sHourStr: String,
        sMinStr: String,
        sMeridiem: String,
        eHourStr: String,
        eMinStr: String,
        eMeridiem: String
    ): TimeResult? {
        val rawStartHour = sHourStr.toIntOrNull() ?: return null
        val rawEndHour = eHourStr.toIntOrNull() ?: return null
        val startMinPart = if (sMinStr.isEmpty()) 0 else (sMinStr.toIntOrNull() ?: return null)
        val endMinPart = if (eMinStr.isEmpty()) 0 else (eMinStr.toIntOrNull() ?: return null)
        if (startMinPart !in 0..59 || endMinPart !in 0..59) return null

        val effectiveStartMeridiem = sMeridiem.ifEmpty {
            if (eMeridiem.isNotEmpty() && rawStartHour in 1..12 && rawStartHour <= rawEndHour) eMeridiem else ""
        }
        val startHour = normalizeHour(rawStartHour, effectiveStartMeridiem) ?: return null
        val endHour = normalizeHour(rawEndHour, eMeridiem) ?: return null
        val startTotal = startHour * MINUTES_PER_HOUR + startMinPart
        val endTotal = endHour * MINUTES_PER_HOUR + endMinPart
        val duration = when {
            endTotal > startTotal -> endTotal - startTotal
            endTotal < startTotal -> (MINUTES_PER_DAY - startTotal) + endTotal
            else -> DEFAULT_TIMED_DURATION_MINUTES
        }
        return TimeResult(startTotal, duration, "${formatMinutes(startTotal)}–${formatMinutes(endTotal)}")
    }

    private fun extractSingleTime(text: String): ExtractResult<TimeResult>? {
        TIME_NOON_REGEX.find(text)?.let { match ->
            return ExtractResult(
                TimeResult(NOON_MINUTES, null, formatMinutes(NOON_MINUTES)),
                formatMinutes(NOON_MINUTES),
                text.replaceRange(match.range, " ")
            )
        }
        TIME_MIDNIGHT_REGEX.find(text)?.let { match ->
            return ExtractResult(
                TimeResult(MIDNIGHT_MINUTES, null, formatMinutes(MIDNIGHT_MINUTES)),
                formatMinutes(MIDNIGHT_MINUTES),
                text.replaceRange(match.range, " ")
            )
        }
        TIME_COLON_REGEX.find(text)?.let { match ->
            val hour = normalizeHour(match.groupValues[1].toIntOrNull() ?: return@let, match.groupValues[3]) ?: return@let
            val minute = match.groupValues[2].toIntOrNull() ?: return@let
            if (minute !in 0..59) return@let
            val total = hour * MINUTES_PER_HOUR + minute
            return ExtractResult(TimeResult(total, null, formatMinutes(total)), formatMinutes(total), text.replaceRange(match.range, " "))
        }
        TIME_MERIDIEM_REGEX.find(text)?.let { match ->
            val hour = normalizeHour(match.groupValues[1].toIntOrNull() ?: return@let, match.groupValues[2]) ?: return@let
            val total = hour * MINUTES_PER_HOUR
            return ExtractResult(TimeResult(total, null, formatMinutes(total)), formatMinutes(total), text.replaceRange(match.range, " "))
        }
        TIME_PREFIXED_HOUR_REGEX.find(text)?.let { match ->
            val hour = normalizeHour(match.groupValues[1].toIntOrNull() ?: return@let, "") ?: return@let
            val total = hour * MINUTES_PER_HOUR
            return ExtractResult(TimeResult(total, null, formatMinutes(total)), formatMinutes(total), text.replaceRange(match.range, " "))
        }
        return null
    }

    private fun normalizeHour(rawHour: Int, meridiem: String): Int? {
        return when (meridiem.lowercase(Locale.ROOT)) {
            "am" -> when {
                rawHour == 12 -> 0
                rawHour in 1..11 -> rawHour
                else -> null
            }
            "pm" -> when {
                rawHour == 12 -> 12
                rawHour in 1..11 -> rawHour + 12
                else -> null
            }
            else -> if (rawHour in 0..23) rawHour else null
        }
    }

    private fun computeUnitMinutes(rawNumber: String, rawUnit: String): Int? {
        val value = rawNumber.replace(',', '.').toDoubleOrNull() ?: return null
        if (value <= 0.0) return null
        val unit = rawUnit.lowercase(Locale.ROOT).trimEnd('.')
        val factor = when {
            unit.startsWith("д") || unit.startsWith("d") -> MINUTES_PER_DAY
            unit.startsWith("ч") || unit.startsWith("h") -> MINUTES_PER_HOUR
            unit.startsWith("м") || unit.startsWith("m") -> 1
            else -> return null
        }
        return (value * factor).roundToInt().takeIf { it > 0 }
    }

    private fun resolveDateWithOptionalYear(
        year: Int?,
        month: Int?,
        day: Int?,
        anchorDate: LocalDate
    ): LocalDate? {
        if (month == null || day == null || month !in 1..12 || day !in 1..31) return null
        if (year != null) return safeLocalDate(year, month, day)
        val candidate = safeLocalDate(anchorDate.year, month, day)
        if (candidate != null && !candidate.isBefore(anchorDate)) return candidate
        for (offset in 1..4) {
            val next = safeLocalDate(anchorDate.year + offset, month, day)
            if (next != null) return next
        }
        return null
    }

    private fun safeLocalDate(year: Int?, month: Int?, day: Int?): LocalDate? {
        if (year == null || month == null || day == null) return null
        if (year !in 1..9999 || month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    private fun nextWeekday(anchorDate: LocalDate, target: DayOfWeek, forceNextWeek: Boolean): LocalDate {
        val daysAhead = (target.value - anchorDate.dayOfWeek.value + 7) % 7
        val total = if (forceNextWeek) daysAhead + 7 else daysAhead
        return anchorDate.plusDays(total.toLong())
    }

    private fun resolveDateFromRRule(rrule: String?, anchorDate: LocalDate): LocalDate? {
        val rule = parseRRule(rrule) ?: return null
        if (rule.freq != RRuleFreq.WEEKLY || rule.byDay.isEmpty()) return null
        val allowed = rule.byDay.mapTo(HashSet()) { it.dayOfWeek }
        for (offset in 0L..6L) {
            val candidate = anchorDate.plusDays(offset)
            if (candidate.dayOfWeek in allowed) return candidate
        }
        return null
    }

    private fun resolveRuWeekday(token: String): DayOfWeek? = when (token.lowercase(Locale.ROOT)) {
        "пн", "понедельник", "понедельникам" -> DayOfWeek.MONDAY
        "вт", "вторник", "вторникам" -> DayOfWeek.TUESDAY
        "ср", "среда", "среду", "средам" -> DayOfWeek.WEDNESDAY
        "чт", "четверг", "четвергам" -> DayOfWeek.THURSDAY
        "пт", "пятница", "пятницу", "пятницам" -> DayOfWeek.FRIDAY
        "сб", "суббота", "субботу", "субботам" -> DayOfWeek.SATURDAY
        "вс", "воскресенье", "воскресенья", "воскресеньям" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun resolveEnWeekday(token: String): DayOfWeek? = when (token.lowercase(Locale.ROOT)) {
        "mon", "monday" -> DayOfWeek.MONDAY
        "tue", "tues", "tuesday" -> DayOfWeek.TUESDAY
        "wed", "wednesday" -> DayOfWeek.WEDNESDAY
        "thu", "thur", "thurs", "thursday" -> DayOfWeek.THURSDAY
        "fri", "friday" -> DayOfWeek.FRIDAY
        "sat", "saturday" -> DayOfWeek.SATURDAY
        "sun", "sunday" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun resolveRuMonth(token: String): Int? {
        val key = token.lowercase(Locale.ROOT).trimEnd('.')
        return when {
            key.startsWith("янв") -> 1
            key.startsWith("фев") -> 2
            key.startsWith("мар") -> 3
            key.startsWith("апр") -> 4
            key.startsWith("ма") -> 5
            key.startsWith("июн") -> 6
            key.startsWith("июл") -> 7
            key.startsWith("авг") -> 8
            key.startsWith("сен") -> 9
            key.startsWith("окт") -> 10
            key.startsWith("ноя") -> 11
            key.startsWith("дек") -> 12
            else -> null
        }
    }

    private fun resolveEnMonth(token: String): Int? {
        val key = token.lowercase(Locale.ROOT).trimEnd('.')
        return when {
            key.startsWith("jan") -> 1
            key.startsWith("feb") -> 2
            key.startsWith("mar") -> 3
            key.startsWith("apr") -> 4
            key == "may" -> 5
            key.startsWith("jun") -> 6
            key.startsWith("jul") -> 7
            key.startsWith("aug") -> 8
            key.startsWith("sep") -> 9
            key.startsWith("oct") -> 10
            key.startsWith("nov") -> 11
            key.startsWith("dec") -> 12
            else -> null
        }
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

    private fun formatMinutes(totalMinutes: Int): String {
        val normalized = ((totalMinutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val h = normalized / MINUTES_PER_HOUR
        val m = normalized % MINUTES_PER_HOUR
        return String.format(Locale.ROOT, "%02d:%02d", h, m)
    }

    private fun appendChips(
        chips: MutableList<QuickEntryChip>,
        dateRes: ExtractResult<LocalDate>,
        timeRes: ExtractResult<TimeResult>,
        durRes: ExtractResult<Int>,
        repRes: ExtractResult<String>,
        location: String,
        remRes: ExtractResult<Int>
    ) {
        dateRes.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.DATE, it) }
        timeRes.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.TIME, it) }
        durRes.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.DURATION, it) }
        repRes.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.REPEAT, it) }
        if (location.isNotEmpty()) chips += QuickEntryChip(QuickEntryChipKind.LOCATION, location)
        remRes.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.REMINDER, it) }
    }

    private fun cleanTitle(raw: String): String {
        var result = raw.replace(MULTI_SPACE_REGEX, " ").trim()
        while (result.isNotEmpty() && (result.first() in EDGE_PUNCTUATION || result.last() in EDGE_PUNCTUATION)) {
            result = result.trim(*EDGE_PUNCTUATION).trim()
        }
        return result
    }
}
