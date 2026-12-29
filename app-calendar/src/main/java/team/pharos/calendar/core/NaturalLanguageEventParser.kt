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
    const val MAX_INPUT_LENGTH = 512

    private const val MINUTES_PER_HOUR = 60
    private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
    private const val MAX_DURATION_MINUTES = MINUTES_PER_DAY
    private const val MAX_REMINDER_MINUTES = 28 * MINUTES_PER_DAY
    private const val MAX_RELATIVE_DAYS = 3650L
    private const val NOON_MINUTES = 12 * MINUTES_PER_HOUR
    private const val MIDNIGHT_MINUTES = 0

    private const val WB_START = "(?<![\\p{L}\\p{N}_])"
    private const val WB_END = "(?![\\p{L}\\p{N}_])"
    private const val NUM_BOUNDARY_START = "(?<![\\p{L}\\p{N}_-])"
    private const val NUM_BOUNDARY_END = "(?![\\p{L}\\p{N}_-])"
    private const val DASH_CLASS = "[-–—−]"

    private val TASK_PREFIX_REGEX = Regex("^\\s*(todo|task|задача)\\s*:\\s*", RegexOption.IGNORE_CASE)
    private val LOCATION_REGEX = Regex(
        "(^|[\\s(\\[])@(?:\"([^\"\\r\\n]{1,200})\"|'([^'\\r\\n]{1,200})'|([^\\s,;()\\[\\]]{1,200}))"
    )
    private val ALL_DAY_REGEX = Regex(
        "$WB_START(?:(?:на\\s+)?(?:весь|целый)\\s+день|all(?:[-]|\\s+)day)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REMINDER_HALF_HOUR_REGEX = Regex(
        "$WB_START(?:(?:напомни(?:ть)?\\s+)?за\\s+полчаса|remind(?:\\s+me)?\\s+(?:in\\s+)?half\\s+an\\s+hour(?:\\s+before)?)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REMINDER_RU_REGEX = Regex(
        "$WB_START(?:напомни(?:ть)?\\s+)?за\\s+(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(мин(?:ут[ауы]?)?|м|ч(?:ас(?:а|ов)?)?|д(?:ень|ня|ней|н)?)\\.?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val REMINDER_EN_REGEX = Regex(
        "$WB_START" + "remind(?:\\s+me)?\\s+(?:in\\s+)?(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days)(?:\\s+before)?$WB_END",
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
            resolveRuWeekday(match.groupValues[1])?.let { "FREQ=WEEKLY;BYDAY=${dayCode(it)}" } ?: "FREQ=WEEKLY"
        },
        Regex(
            "$WB_START" + "every\\s+(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun)s?$WB_END",
            RegexOption.IGNORE_CASE
        ) to { match ->
            resolveEnWeekday(match.groupValues[1])?.let { "FREQ=WEEKLY;BYDAY=${dayCode(it)}" } ?: "FREQ=WEEKLY"
        },
        Regex("$WB_START(?:каждый\\s+день|ежедневно|every\\s+day|daily)$WB_END", RegexOption.IGNORE_CASE) to { "FREQ=DAILY" },
        Regex("$WB_START(?:каждую\\s+неделю|еженедельно|every\\s+week|weekly)$WB_END", RegexOption.IGNORE_CASE) to { "FREQ=WEEKLY" },
        Regex("$WB_START(?:каждый\\s+месяц|ежемесячно|every\\s+month|monthly)$WB_END", RegexOption.IGNORE_CASE) to { "FREQ=MONTHLY" },
        Regex("$WB_START(?:каждый\\s+год|ежегодно|every\\s+year|yearly|annually)$WB_END", RegexOption.IGNORE_CASE) to { "FREQ=YEARLY" }
    )

    private val DURATION_COMPOUND_RU_REGEX = Regex(
        "$WB_START(?:на\\s+)?(\\d{1,3})\\s*ч(?:ас(?:а|ов)?)?\\.?\\s*(\\d{1,3})\\s*(?:мин(?:ут[ауы]?)?|м)\\.?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_COMPOUND_EN_REGEX = Regex(
        "$WB_START(?:for\\s+)?(\\d{1,3})\\s*(?:h|hr|hrs|hour|hours)\\s*(\\d{1,3})\\s*(?:m|min|mins|minute|minutes)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_HOUR_AND_HALF_RU_REGEX = Regex("$WB_START(?:на\\s+)?полтора\\s+часа$WB_END", RegexOption.IGNORE_CASE)
    private val DURATION_HALF_HOUR_RU_REGEX = Regex("$WB_START(?:на\\s+)?полчаса$WB_END", RegexOption.IGNORE_CASE)
    private val DURATION_HALF_HOUR_EN_REGEX = Regex(
        "$WB_START(?:for\\s+)?(?:half\\s+an\\s+hour|a\\s+half\\s+hour)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_RU_REGEX = Regex(
        "$WB_START(на\\s+)?(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(мин(?:ут[ауы]?)?|м|ч(?:ас(?:а|ов)?)?)\\.?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val DURATION_EN_REGEX = Regex(
        "$WB_START(?:for\\s+)?(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(m|min|mins|minute|minutes|h|hr|hrs|hour|hours)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val RU_TIME_PREPOSITION_SUFFIX_REGEX = Regex("(?:^|[^\\p{L}\\p{N}_])(?:в|во)\\s+$", RegexOption.IGNORE_CASE)

    private val DATE_ISO_REGEX = Regex("$NUM_BOUNDARY_START(\\d{4})-(\\d{1,2})-(\\d{1,2})$NUM_BOUNDARY_END")
    private val DATE_DOT_REGEX = Regex(
        "$WB_START(?:(?:на|в)\\s+)?(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{2,4}))?$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val RU_MONTH_NAMES =
        "января|январь|январе|янв\\.?|февраля|февраль|феврале|фев\\.?|марта|март|марте|мар\\.?|апреля|апрель|апреле|апр\\.?|мая|май|мае|июня|июнь|июне|июн\\.?|июля|июль|июле|июл\\.?|августа|август|августе|авг\\.?|сентября|сентябрь|сентябре|сент\\.?|сен\\.?|октября|октябрь|октябре|окт\\.?|ноября|ноябрь|ноябре|нояб\\.?|ноя\\.?|декабря|декабрь|декабре|дек\\.?"
    private val DATE_RU_MONTH_REGEX = Regex(
        "$WB_START(?:(?:на)\\s+)?(\\d{1,2})\\s+($RU_MONTH_NAMES)(?:\\s+(\\d{4})(?:\\s*(?:г\\.|года))?)?$WB_END",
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

    private val REL_IN_WEEKS_RU_REGEX = Regex("$WB_START" + "через\\s+(\\d{1,3})\\s*(?:недел[иьюя]|нед\\.?)$WB_END", RegexOption.IGNORE_CASE)
    private val REL_IN_WEEKS_EN_REGEX = Regex("$WB_START" + "in\\s+(\\d{1,3})\\s+weeks?$WB_END", RegexOption.IGNORE_CASE)
    private val REL_IN_DAYS_RU_REGEX = Regex("$WB_START" + "через\\s+(\\d{1,4})\\s*(?:дн(?:я|ей)?\\.?|день|д\\.?)$WB_END", RegexOption.IGNORE_CASE)
    private val REL_IN_DAYS_EN_REGEX = Regex("$WB_START" + "in\\s+(\\d{1,4})\\s+days?$WB_END", RegexOption.IGNORE_CASE)
    private val REL_NEXT_WEEK_RU_REGEX = Regex("$WB_START(?:через\\s+неделю|(?:на\\s+)?следующ(?:ей|ую)\\s+недел[ею])$WB_END", RegexOption.IGNORE_CASE)
    private val REL_DAY_AFTER_TOMORROW_RU_REGEX = Regex("$WB_START" + "послезавтра$WB_END", RegexOption.IGNORE_CASE)
    private val REL_TOMORROW_RU_REGEX = Regex("$WB_START" + "завтра$WB_END", RegexOption.IGNORE_CASE)
    private val REL_TODAY_RU_REGEX = Regex("$WB_START" + "сегодня$WB_END", RegexOption.IGNORE_CASE)
    private val REL_NEXT_WEEK_EN_REGEX = Regex("$WB_START" + "next\\s+week$WB_END", RegexOption.IGNORE_CASE)
    private val REL_DAY_AFTER_TOMORROW_EN_REGEX = Regex("$WB_START" + "day\\s+after\\s+tomorrow$WB_END", RegexOption.IGNORE_CASE)
    private val REL_TOMORROW_EN_REGEX = Regex("$WB_START" + "tomorrow$WB_END", RegexOption.IGNORE_CASE)
    private val REL_TODAY_EN_REGEX = Regex("$WB_START" + "today$WB_END", RegexOption.IGNORE_CASE)

    private val WEEKDAY_RU_REGEX = Regex(
        "$WB_START(?:(?:в|во)\\s+)?(?:(?:эт(?:от|у|о)\\s+)|(следующ(?:ий|ую|ее)|след\\.?)\\s+)?(понедельник|пн|вторник|вт|среду|среда|ср|четверг|чт|пятницу|пятница|пт|субботу|суббота|сб|воскресенье|вс)$WB_END",
        RegexOption.IGNORE_CASE
    )
    private val WEEKDAY_EN_REGEX = Regex(
        "$WB_START(?:on\\s+)?(?:(?:this\\s+)|(next)\\s+)?(monday|mon|tuesday|tues|tue|wednesday|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun)$WB_END",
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
        "(?:$WB_START(?:в|at)\\s+|$NUM_BOUNDARY_START)(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\s*$DASH_CLASS\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?$NUM_BOUNDARY_END",
        RegexOption.IGNORE_CASE
    )

    private val TIME_NOON_REGEX = Regex("$WB_START(?:(?:в|at)\\s+)?(?:полдень|noon)$WB_END", RegexOption.IGNORE_CASE)
    private val TIME_MIDNIGHT_REGEX = Regex("$WB_START(?:(?:в|at)\\s+)?(?:полночь|midnight)$WB_END", RegexOption.IGNORE_CASE)
    private val TIME_COLON_REGEX = Regex("$WB_START(?:(?:в|at)\\s+)?(\\d{1,2}):(\\d{2})(?:\\s*(am|pm))?$WB_END", RegexOption.IGNORE_CASE)
    private val TIME_MERIDIEM_REGEX = Regex("$WB_START(?:(?:в|at)\\s+)?(\\d{1,2})\\s*(am|pm)$WB_END", RegexOption.IGNORE_CASE)
    private val TIME_PREFIXED_HOUR_REGEX = Regex(
        "$WB_START(?:в|во|at)\\s+(\\d{1,2})(?:\\s*ч(?:ас(?:а|ов)?)?\\.?)?(?:\\s+(утра|дня|вечера|ночи))?$WB_END",
        RegexOption.IGNORE_CASE
    )

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val EDGE_PUNCTUATION = charArrayOf('-', '–', '—', ',', ';', ':')
    private val DAY_CODES = arrayOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
    private val RU_MONTH_PREFIXES = listOf("янв", "фев", "мар", "апр", "ма", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
    private val EN_MONTH_PREFIXES = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    fun parse(
        input: String?,
        anchorDate: LocalDate = LocalDate.now(),
        @Suppress("UNUSED_PARAMETER") anchorTime: LocalTime = LocalTime.now()
    ): ParsedQuickEntry {
        val originalTrimmed = sanitizeInput(input)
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
        val repRes = extractRecurrence(remRes.remaining)
        val rrule = repRes.value
        val allDayRes = extractAllDayFlag(repRes.remaining)
        val explicitAllDay = allDayRes.value == true
        val durRes = extractDuration(allDayRes.remaining)
        val dateRes = extractDate(durRes.remaining, anchorDate)
        val timeRes = extractTime(dateRes.remaining)

        val resolvedDate = dateRes.value ?: resolveDateFromRRule(rrule, anchorDate) ?: anchorDate
        val startMinutes = if (explicitAllDay) null else timeRes.value?.startMinutes
        val durationMinutes = if (explicitAllDay) null else (timeRes.value?.durationMinutes ?: durRes.value)
        val isAllDay = explicitAllDay || (startMinutes == null && durationMinutes == null)

        appendChips(
            chips = chips,
            dateRes = dateRes,
            timeRes = if (explicitAllDay) null else timeRes,
            durRes = if (explicitAllDay) null else durRes,
            repRes = repRes,
            location = location,
            remRes = remRes
        )

        return ParsedQuickEntry(
            title = cleanTitle(timeRes.remaining).ifEmpty { originalTrimmed },
            date = resolvedDate,
            hasExplicitDate = dateRes.value != null,
            startMinutes = startMinutes,
            durationMinutes = durationMinutes,
            isAllDay = isAllDay,
            location = location,
            rrule = rrule,
            isTask = isTask,
            reminderMinutes = remRes.value,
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
            val durationMin = (parsed.durationMinutes ?: DEFAULT_TIMED_DURATION_MINUTES)
                .coerceIn(1, MAX_DURATION_MINUTES)
            val startZdt = parsed.date.atTime(startMin / MINUTES_PER_HOUR, startMin % MINUTES_PER_HOUR).atZone(zone)
            startMillis = startZdt.toInstant().toEpochMilli()
            endMillis = startZdt.plusMinutes(durationMin.toLong()).toInstant().toEpochMilli()
            timeZoneId = zone.id
        }
        val resolvedReminder = (parsed.reminderMinutes ?: defaultReminderMinutes)?.takeIf { it >= 0 }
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
            reminderMinutes = resolvedReminder,
            isTask = parsed.isTask,
            source = CalendarSource.LOCAL
        )
    }

    private fun sanitizeInput(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        val limit = minOf(input.length, MAX_INPUT_LENGTH)
        val out = StringBuilder(limit)
        for (i in 0 until limit) {
            val ch = input[i]
            when {
                ch == '\t' || ch == '\n' || ch == '\r' || ch == '\u00A0' -> out.append(' ')
                ch < ' ' || ch == '\u007F' || ch in '\u0080'..'\u009F' -> Unit
                ch in '\u200B'..'\u200F' || ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069' || ch == '\uFEFF' -> Unit
                else -> out.append(ch)
            }
        }
        return out.toString().trim()
    }

    private data class ExtractResult<T>(val value: T?, val matchedText: String?, val remaining: String)
    private data class TimeResult(val startMinutes: Int, val durationMinutes: Int?, val displayLabel: String)

    private fun extractTaskPrefix(text: String): ExtractResult<Boolean> {
        val match = TASK_PREFIX_REGEX.find(text) ?: return ExtractResult(false, null, text)
        return ExtractResult(true, match.groupValues[1], text.removeRange(match.range))
    }

    private fun extractLocation(text: String): ExtractResult<String> {
        for (match in LOCATION_REGEX.findAll(text)) {
            val leading = match.groupValues[1]
            val rawLocation = match.groupValues[2].ifEmpty {
                match.groupValues[3].ifEmpty { match.groupValues[4] }
            }
            val cleaned = if (match.groupValues[2].isEmpty() && match.groupValues[3].isEmpty()) {
                rawLocation.trimEnd('.', ',', ';', ':', '!', '?')
            } else {
                rawLocation.trim()
            }
            if (cleaned.isNotEmpty()) {
                return ExtractResult(cleaned, cleaned, text.replaceRange(match.range, "$leading "))
            }
        }
        return ExtractResult(null, null, text)
    }

    private fun extractReminder(text: String): ExtractResult<Int> {
        REMINDER_HALF_HOUR_REGEX.find(text)?.let { match ->
            return ExtractResult(30, match.value.trim(), text.replaceRange(match.range, " "))
        }
        for (regex in listOf(REMINDER_RU_REGEX, REMINDER_EN_REGEX)) {
            for (match in regex.findAll(text)) {
                val minutes = computeUnitMinutes(match.groupValues[1], match.groupValues[2])
                if (minutes != null && minutes in 1..MAX_REMINDER_MINUTES) {
                    return ExtractResult(minutes, match.value.trim(), text.replaceRange(match.range, " "))
                }
            }
        }
        return ExtractResult(null, null, text)
    }

    private fun extractRecurrence(text: String): ExtractResult<String> {
        for ((regex, builder) in REPEAT_PATTERNS) {
            val match = regex.find(text) ?: continue
            return ExtractResult(builder(match), match.value.trim(), text.replaceRange(match.range, " "))
        }
        return ExtractResult(null, null, text)
    }

    private fun extractAllDayFlag(text: String): ExtractResult<Boolean> {
        val match = ALL_DAY_REGEX.find(text) ?: return ExtractResult(false, null, text)
        return ExtractResult(true, match.value.trim(), text.replaceRange(match.range, " "))
    }

    private fun extractDuration(text: String): ExtractResult<Int> {
        for (regex in listOf(DURATION_COMPOUND_RU_REGEX, DURATION_COMPOUND_EN_REGEX)) {
            for (match in regex.findAll(text)) {
                val hours = match.groupValues[1].toIntOrNull()
                val mins = match.groupValues[2].toIntOrNull()
                val total = if (hours != null && mins != null) hours * MINUTES_PER_HOUR + mins else null
                if (total != null && total in 1..MAX_DURATION_MINUTES) {
                    return ExtractResult(total, match.value.trim(), text.replaceRange(match.range, " "))
                }
            }
        }
        DURATION_HOUR_AND_HALF_RU_REGEX.find(text)?.let { match ->
            return ExtractResult(90, match.value.trim(), text.replaceRange(match.range, " "))
        }
        (DURATION_HALF_HOUR_RU_REGEX.find(text) ?: DURATION_HALF_HOUR_EN_REGEX.find(text))?.let { match ->
            return ExtractResult(30, match.value.trim(), text.replaceRange(match.range, " "))
        }
        for (match in DURATION_RU_REGEX.findAll(text)) {
            val hasNaPrefix = match.groupValues[1].isNotEmpty()
            val unitToken = match.groupValues[3]
            if (!hasNaPrefix && unitToken.lowercase(Locale.ROOT).startsWith("ч")) {
                if (RU_TIME_PREPOSITION_SUFFIX_REGEX.containsMatchIn(text.substring(0, match.range.first))) continue
            }
            val minutes = computeUnitMinutes(match.groupValues[2], unitToken)
            if (minutes != null && minutes in 1..MAX_DURATION_MINUTES) {
                return ExtractResult(minutes, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        for (match in DURATION_EN_REGEX.findAll(text)) {
            val minutes = computeUnitMinutes(match.groupValues[1], match.groupValues[2])
            if (minutes != null && minutes in 1..MAX_DURATION_MINUTES) {
                return ExtractResult(minutes, match.value.trim(), text.replaceRange(match.range, " "))
            }
        }
        return ExtractResult(null, null, text)
    }

    private fun extractDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate> =
        extractNumericDate(text, anchorDate)
            ?: extractNamedMonthDate(text, anchorDate)
            ?: extractRelativeDate(text, anchorDate)
            ?: extractWeekdayDate(text, anchorDate)
            ?: ExtractResult(null, null, text)

    private fun extractNumericDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? {
        for (match in DATE_ISO_REGEX.findAll(text)) {
            val date = safeLocalDate(
                match.groupValues[1].toIntOrNull(),
                match.groupValues[2].toIntOrNull(),
                match.groupValues[3].toIntOrNull()
            )
            if (date != null) return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
        }
        for (match in DATE_DOT_REGEX.findAll(text)) {
            val dayStr = match.groupValues[1]
            val monthStr = match.groupValues[2]
            val rawYearStr = match.groupValues[3]
            if (rawYearStr.isEmpty() && (dayStr.length < 2 || monthStr.length < 2)) continue
            val rawYear = rawYearStr.takeIf { it.isNotEmpty() }?.toIntOrNull()
            val year = rawYear?.let { if (it < 100) 2000 + it else it }
            val date = resolveDateWithOptionalYear(year, monthStr.toIntOrNull(), dayStr.toIntOrNull(), anchorDate)
            if (date != null) return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
        }
        return null
    }

    private fun extractNamedMonthDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? =
        matchNamedMonthDate(text, DATE_RU_MONTH_REGEX, anchorDate, dayGroup = 1, monthGroup = 2, yearGroup = 3, ::resolveRuMonth)
            ?: matchNamedMonthDate(text, DATE_EN_MONTH_FIRST_REGEX, anchorDate, dayGroup = 2, monthGroup = 1, yearGroup = 3, ::resolveEnMonth)
            ?: matchNamedMonthDate(text, DATE_EN_DAY_FIRST_REGEX, anchorDate, dayGroup = 1, monthGroup = 2, yearGroup = 3, ::resolveEnMonth)

    private fun matchNamedMonthDate(
        text: String,
        regex: Regex,
        anchorDate: LocalDate,
        dayGroup: Int,
        monthGroup: Int,
        yearGroup: Int,
        monthResolver: (String) -> Int?
    ): ExtractResult<LocalDate>? {
        for (match in regex.findAll(text)) {
            val day = match.groupValues[dayGroup].toIntOrNull()
            val month = monthResolver(match.groupValues[monthGroup])
            val year = match.groupValues[yearGroup].takeIf { it.isNotEmpty() }?.toIntOrNull()
            val date = resolveDateWithOptionalYear(year, month, day, anchorDate)
            if (date != null) return ExtractResult(date, match.value.trim(), text.replaceRange(match.range, " "))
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
        val countedOffsets = listOf(
            REL_IN_WEEKS_RU_REGEX to 7L,
            REL_IN_WEEKS_EN_REGEX to 7L,
            REL_IN_DAYS_RU_REGEX to 1L,
            REL_IN_DAYS_EN_REGEX to 1L
        )
        for ((regex, multiplier) in countedOffsets) {
            for (match in regex.findAll(text)) {
                val count = match.groupValues[1].toLongOrNull() ?: continue
                val days = count * multiplier
                if (days in 0L..MAX_RELATIVE_DAYS) {
                    return ExtractResult(anchorDate.plusDays(days), match.value.trim(), text.replaceRange(match.range, " "))
                }
            }
        }
        return null
    }

    private fun extractWeekdayDate(text: String, anchorDate: LocalDate): ExtractResult<LocalDate>? {
        WEEKDAY_RU_REGEX.find(text)?.let { match ->
            val weekday = resolveRuWeekday(match.groupValues[2]) ?: return@let
            return ExtractResult(nextWeekday(anchorDate, weekday, match.groupValues[1].isNotEmpty()), match.value.trim(), text.replaceRange(match.range, " "))
        }
        WEEKDAY_EN_REGEX.find(text)?.let { match ->
            val weekday = resolveEnWeekday(match.groupValues[2]) ?: return@let
            return ExtractResult(nextWeekday(anchorDate, weekday, match.groupValues[1].isNotEmpty()), match.value.trim(), text.replaceRange(match.range, " "))
        }
        return null
    }

    private fun extractTime(text: String): ExtractResult<TimeResult> =
        extractTimeRange(text) ?: extractSingleTime(text) ?: ExtractResult(null, null, text)

    private fun extractTimeRange(text: String): ExtractResult<TimeResult>? {
        for (match in TIME_RANGE_WORDS_RU_REGEX.findAll(text)) {
            val res = buildRangeResult(match.groupValues[1], match.groupValues[2], "", match.groupValues[3], match.groupValues[4], "")
            if (res != null) return ExtractResult(res, res.displayLabel, text.replaceRange(match.range, " "))
        }
        for (regex in listOf(TIME_RANGE_WORDS_EN_REGEX, TIME_RANGE_DASH_REGEX)) {
            for (match in regex.findAll(text)) {
                val res = buildRangeResult(
                    match.groupValues[1], match.groupValues[2], match.groupValues[3],
                    match.groupValues[4], match.groupValues[5], match.groupValues[6]
                )
                if (res != null) return ExtractResult(res, res.displayLabel, text.replaceRange(match.range, " "))
            }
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
        for ((regex, minutes) in listOf(TIME_NOON_REGEX to NOON_MINUTES, TIME_MIDNIGHT_REGEX to MIDNIGHT_MINUTES)) {
            val match = regex.find(text) ?: continue
            val label = formatMinutes(minutes)
            return ExtractResult(TimeResult(minutes, null, label), label, text.replaceRange(match.range, " "))
        }
        for (match in TIME_COLON_REGEX.findAll(text)) {
            val hour = normalizeHour(match.groupValues[1].toIntOrNull() ?: continue, match.groupValues[3]) ?: continue
            val minute = match.groupValues[2].toIntOrNull() ?: continue
            if (minute !in 0..59) continue
            val total = hour * MINUTES_PER_HOUR + minute
            return ExtractResult(TimeResult(total, null, formatMinutes(total)), formatMinutes(total), text.replaceRange(match.range, " "))
        }
        for (match in TIME_MERIDIEM_REGEX.findAll(text)) {
            val hour = normalizeHour(match.groupValues[1].toIntOrNull() ?: continue, match.groupValues[2]) ?: continue
            val total = hour * MINUTES_PER_HOUR
            return ExtractResult(TimeResult(total, null, formatMinutes(total)), formatMinutes(total), text.replaceRange(match.range, " "))
        }
        for (match in TIME_PREFIXED_HOUR_REGEX.findAll(text)) {
            val rawHour = match.groupValues[1].toIntOrNull() ?: continue
            val hour = normalizeRuDayPartHour(rawHour, match.groupValues[2]) ?: continue
            val total = hour * MINUTES_PER_HOUR
            return ExtractResult(TimeResult(total, null, formatMinutes(total)), formatMinutes(total), text.replaceRange(match.range, " "))
        }
        return null
    }

    private fun normalizeHour(rawHour: Int, meridiem: String): Int? = when (meridiem.lowercase(Locale.ROOT)) {
        "am" -> if (rawHour == 12) 0 else if (rawHour in 1..11) rawHour else null
        "pm" -> if (rawHour == 12) 12 else if (rawHour in 1..11) rawHour + 12 else null
        else -> if (rawHour in 0..23) rawHour else null
    }

    private fun normalizeRuDayPartHour(rawHour: Int, dayPart: String): Int? = when (dayPart.lowercase(Locale.ROOT)) {
        "" -> if (rawHour in 0..23) rawHour else null
        "утра" -> if (rawHour == 12) 0 else if (rawHour in 1..11) rawHour else null
        "дня" -> when (rawHour) {
            12 -> 12
            in 1..6 -> rawHour + 12
            in 13..18 -> rawHour
            else -> null
        }
        "вечера" -> when (rawHour) {
            in 1..11 -> rawHour + 12
            in 12..23 -> rawHour
            else -> null
        }
        "ночи" -> when (rawHour) {
            12 -> 0
            in 0..5, in 22..23 -> rawHour
            else -> null
        }
        else -> if (rawHour in 0..23) rawHour else null
    }

    private fun computeUnitMinutes(rawNumber: String, rawUnit: String): Int? {
        val value = rawNumber.replace(',', '.').toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0) return null
        val unit = rawUnit.lowercase(Locale.ROOT).trimEnd('.')
        val factor = when {
            unit.startsWith("д") || unit.startsWith("d") -> MINUTES_PER_DAY
            unit.startsWith("ч") || unit.startsWith("h") -> MINUTES_PER_HOUR
            unit.startsWith("м") || unit.startsWith("m") -> 1
            else -> return null
        }
        val rawMinutes = value * factor
        if (!rawMinutes.isFinite() || rawMinutes > Int.MAX_VALUE) return null
        return rawMinutes.roundToInt().takeIf { it > 0 }
    }

    private fun resolveDateWithOptionalYear(year: Int?, month: Int?, day: Int?, anchorDate: LocalDate): LocalDate? {
        if (month == null || day == null || month !in 1..12 || day !in 1..31) return null
        if (year != null) return safeLocalDate(year, month, day)
        val candidate = safeLocalDate(anchorDate.year, month, day)
        if (candidate != null && !candidate.isBefore(anchorDate)) return candidate
        for (offset in 1..4) {
            safeLocalDate(anchorDate.year + offset, month, day)?.let { return it }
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
        return anchorDate.plusDays((if (forceNextWeek) daysAhead + 7 else daysAhead).toLong())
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
        val idx = RU_MONTH_PREFIXES.indexOfFirst { key.startsWith(it) }
        return if (idx >= 0) idx + 1 else null
    }

    private fun resolveEnMonth(token: String): Int? {
        val key = token.lowercase(Locale.ROOT).trimEnd('.')
        val idx = EN_MONTH_PREFIXES.indexOfFirst { if (it == "may") key == "may" else key.startsWith(it) }
        return if (idx >= 0) idx + 1 else null
    }

    private fun dayCode(day: DayOfWeek): String = DAY_CODES[day.value - 1]

    private fun formatMinutes(totalMinutes: Int): String {
        val normalized = ((totalMinutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return String.format(Locale.ROOT, "%02d:%02d", normalized / MINUTES_PER_HOUR, normalized % MINUTES_PER_HOUR)
    }

    private fun appendChips(
        chips: MutableList<QuickEntryChip>,
        dateRes: ExtractResult<LocalDate>,
        timeRes: ExtractResult<TimeResult>?,
        durRes: ExtractResult<Int>?,
        repRes: ExtractResult<String>,
        location: String,
        remRes: ExtractResult<Int>
    ) {
        dateRes.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.DATE, it) }
        timeRes?.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.TIME, it) }
        durRes?.matchedText?.let { chips += QuickEntryChip(QuickEntryChipKind.DURATION, it) }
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
