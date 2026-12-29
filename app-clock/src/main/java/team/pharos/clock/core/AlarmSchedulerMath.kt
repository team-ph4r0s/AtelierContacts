package team.pharos.clock.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

const val MON_BIT = 1
const val TUE_BIT = 2
const val WED_BIT = 4
const val THU_BIT = 8
const val FRI_BIT = 16
const val SAT_BIT = 32
const val SUN_BIT = 64
const val WEEKDAYS_MASK = 31
const val WEEKENDS_MASK = SAT_BIT or SUN_BIT
const val ALL_DAYS_MASK = 127

private const val ONE_SHOT_SEARCH_DAYS = 3
private const val REPEATING_SEARCH_DAYS = 14
private const val MIN_HOUR = 0
private const val MAX_HOUR = 23
private const val MIN_MINUTE = 0
private const val MAX_MINUTE = 59
private const val MILLIS_PER_MINUTE = 60_000L
private const val MINUTES_PER_HOUR = 60L
private const val HOURS_PER_DAY = 24L

private val ORDERED_DAYS = listOf(
    MON_BIT to ("Mon" to "Пн"),
    TUE_BIT to ("Tue" to "Вт"),
    WED_BIT to ("Wed" to "Ср"),
    THU_BIT to ("Thu" to "Чт"),
    FRI_BIT to ("Fri" to "Пт"),
    SAT_BIT to ("Sat" to "Сб"),
    SUN_BIT to ("Sun" to "Вс")
)

data class AlarmCountdownParts(
    val days: Int,
    val hours: Int,
    val minutes: Int
) {
    val totalHours: Int
        get() {
            val combined = days.toLong() * HOURS_PER_DAY + hours.toLong()
            return combined.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        }
}

fun dayBitFor(dayOfWeek: DayOfWeek): Int = when (dayOfWeek) {
    DayOfWeek.MONDAY -> MON_BIT
    DayOfWeek.TUESDAY -> TUE_BIT
    DayOfWeek.WEDNESDAY -> WED_BIT
    DayOfWeek.THURSDAY -> THU_BIT
    DayOfWeek.FRIDAY -> FRI_BIT
    DayOfWeek.SATURDAY -> SAT_BIT
    DayOfWeek.SUNDAY -> SUN_BIT
}

fun sanitizeRepeatDaysMask(repeatDaysMask: Int): Int =
    if (repeatDaysMask <= 0) 0 else repeatDaysMask and ALL_DAYS_MASK

fun clampAlarmHour(hour: Int): Int = hour.coerceIn(MIN_HOUR, MAX_HOUR)

fun clampAlarmMinute(minute: Int): Int = minute.coerceIn(MIN_MINUTE, MAX_MINUTE)

fun computeNextTriggerMillis(
    alarm: AlarmItem,
    nowEpochMillis: Long,
    zone: ZoneId
): Long? {
    if (!alarm.isEnabled) return null

    val nowZoned = runCatching {
        Instant.ofEpochMilli(nowEpochMillis).atZone(zone)
    }.getOrNull() ?: return null

    val nowDate: LocalDate = nowZoned.toLocalDate()
    val targetTime = LocalTime.of(clampAlarmHour(alarm.hour), clampAlarmMinute(alarm.minute))
    val mask = sanitizeRepeatDaysMask(alarm.repeatDaysMask)
    val maxDayOffset = if (mask == 0) ONE_SHOT_SEARCH_DAYS else REPEATING_SEARCH_DAYS
    val skipMillis = alarm.skipNextTriggerEpochMillis

    for (dayOffset in 0..maxDayOffset) {
        val candidateDate = runCatching { nowDate.plusDays(dayOffset.toLong()) }.getOrNull()
            ?: return null
        if (mask != 0 && (mask and dayBitFor(candidateDate.dayOfWeek)) == 0) {
            continue
        }
        val candidateMillis = resolveDayTriggerMillis(
            candidateDate = candidateDate,
            targetTime = targetTime,
            zone = zone,
            nowEpochMillis = nowEpochMillis,
            nowZoned = nowZoned,
            isOneShot = mask == 0,
            isSameDay = dayOffset == 0,
            skipMillis = skipMillis
        )
        if (candidateMillis != null) {
            return candidateMillis
        }
    }

    return null
}

private fun resolveDayTriggerMillis(
    candidateDate: LocalDate,
    targetTime: LocalTime,
    zone: ZoneId,
    nowEpochMillis: Long,
    nowZoned: ZonedDateTime,
    isOneShot: Boolean,
    isSameDay: Boolean,
    skipMillis: Long?
): Long? {
    val localDateTime = LocalDateTime.of(candidateDate, targetTime)
    val rules = zone.rules
    val validOffsets = rules.getValidOffsets(localDateTime)

    val primaryZoned = when {
        validOffsets.isEmpty() -> {
            // DST spring-forward gap: advance by the transition duration into the post-gap offset.
            val transition = rules.getTransition(localDateTime)
            if (transition != null) {
                val shifted = runCatching { localDateTime.plus(transition.duration) }.getOrNull()
                    ?: return null
                ZonedDateTime.ofLocal(shifted, zone, transition.offsetAfter)
            } else {
                ZonedDateTime.of(localDateTime, zone)
            }
        }
        else -> {
            // Normal wall time or DST fall-back overlap: prefer the earlier offset first.
            ZonedDateTime.ofLocal(localDateTime, zone, validOffsets.first())
        }
    }

    val primaryMillis = runCatching { primaryZoned.toInstant().toEpochMilli() }.getOrNull()
        ?: return null
    if (primaryMillis > nowEpochMillis) {
        return if (skipMillis != null && primaryMillis == skipMillis) null else primaryMillis
    }

    // During a DST fall-back overlap, if the device is already in the later offset on the same
    // calendar day and this is a one-shot alarm, honor the upcoming wall-clock occurrence instead
    // of jumping 24+ hours ahead. Repeating alarms fire once per calendar day to avoid duplicates.
    if (isOneShot && isSameDay && validOffsets.size > 1) {
        val laterOffset = validOffsets.last()
        if (nowZoned.offset == laterOffset) {
            val laterZoned = ZonedDateTime.ofLocal(localDateTime, zone, laterOffset)
            val laterMillis = runCatching { laterZoned.toInstant().toEpochMilli() }.getOrNull()
                ?: return null
            if (laterMillis > nowEpochMillis && (skipMillis == null || laterMillis != skipMillis)) {
                return laterMillis
            }
        }
    }

    return null
}

internal fun safeDeltaMillis(triggerEpochMillis: Long, nowEpochMillis: Long): Long {
    if (triggerEpochMillis <= nowEpochMillis) return 0L
    val diff = triggerEpochMillis - nowEpochMillis
    return if (diff < 0L) Long.MAX_VALUE else diff
}

fun computeCountdownParts(
    triggerEpochMillis: Long,
    nowEpochMillis: Long
): AlarmCountdownParts {
    val deltaMillis = safeDeltaMillis(triggerEpochMillis, nowEpochMillis)
    val totalMinutes = deltaMillis / MILLIS_PER_MINUTE
    val totalHours = totalMinutes / MINUTES_PER_HOUR
    val days = (totalHours / HOURS_PER_DAY).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val hours = (totalHours % HOURS_PER_DAY).toInt()
    val minutes = (totalMinutes % MINUTES_PER_HOUR).toInt()
    return AlarmCountdownParts(days = days, hours = hours, minutes = minutes)
}

fun formatRemainingUntil(triggerEpochMillis: Long, nowEpochMillis: Long): Pair<Int, Int> {
    val deltaMillis = safeDeltaMillis(triggerEpochMillis, nowEpochMillis)
    val totalMinutes = deltaMillis / MILLIS_PER_MINUTE
    val hours = (totalMinutes / MINUTES_PER_HOUR).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    val minutes = (totalMinutes % MINUTES_PER_HOUR).toInt()
    return hours to minutes
}

fun generateMathChallenge(mode: DismissMode, seed: Long): MathChallenge {
    val rng = Random(seed)
    return when (mode) {
        DismissMode.MATH_MEDIUM -> {
            val a = rng.nextInt(3, 13)
            val b = rng.nextInt(3, 13)
            val c = rng.nextInt(5, 30)
            MathChallenge(
                prompt = "$a × $b + $c",
                answer = a * b + c
            )
        }
        DismissMode.MATH_HARD -> {
            val a = rng.nextInt(8, 16)
            val b = rng.nextInt(6, 13)
            val c = rng.nextInt(2, 10)
            val d = rng.nextInt(2, 6)
            MathChallenge(
                prompt = "$a × $b - $c × $d",
                answer = a * b - c * d
            )
        }
        DismissMode.MATH_EASY,
        DismissMode.NONE,
        DismissMode.SHAKE -> {
            val a = rng.nextInt(5, 30)
            val b = rng.nextInt(5, 30)
            MathChallenge(
                prompt = "$a + $b",
                answer = a + b
            )
        }
    }
}

fun formatRepeatSummary(repeatDaysMask: Int, isRu: Boolean): String {
    val mask = sanitizeRepeatDaysMask(repeatDaysMask)
    return when (mask) {
        0 -> if (isRu) "Один раз" else "Once"
        ALL_DAYS_MASK -> if (isRu) "Ежедневно" else "Daily"
        WEEKDAYS_MASK -> if (isRu) "По будням" else "Weekdays"
        WEEKENDS_MASK -> if (isRu) "По выходным" else "Weekends"
        else -> ORDERED_DAYS
            .filter { (bit, _) -> (mask and bit) != 0 }
            .joinToString(separator = ", ") { (_, labels) ->
                if (isRu) labels.second else labels.first
            }
    }
}
