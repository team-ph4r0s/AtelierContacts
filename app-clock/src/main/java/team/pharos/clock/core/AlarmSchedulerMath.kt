package team.pharos.clock.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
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

private const val ONE_SHOT_SEARCH_DAYS = 2
private const val REPEATING_SEARCH_DAYS = 14
private const val MILLIS_PER_MINUTE = 60_000L
private const val MINUTES_PER_HOUR = 60L

private val ORDERED_DAYS = listOf(
    MON_BIT to ("Mon" to "Пн"),
    TUE_BIT to ("Tue" to "Вт"),
    WED_BIT to ("Wed" to "Ср"),
    THU_BIT to ("Thu" to "Чт"),
    FRI_BIT to ("Fri" to "Пт"),
    SAT_BIT to ("Sat" to "Сб"),
    SUN_BIT to ("Sun" to "Вс")
)

fun dayBitFor(dayOfWeek: DayOfWeek): Int = when (dayOfWeek) {
    DayOfWeek.MONDAY -> MON_BIT
    DayOfWeek.TUESDAY -> TUE_BIT
    DayOfWeek.WEDNESDAY -> WED_BIT
    DayOfWeek.THURSDAY -> THU_BIT
    DayOfWeek.FRIDAY -> FRI_BIT
    DayOfWeek.SATURDAY -> SAT_BIT
    DayOfWeek.SUNDAY -> SUN_BIT
}

fun computeNextTriggerMillis(
    alarm: AlarmItem,
    nowEpochMillis: Long,
    zone: ZoneId
): Long? {
    if (!alarm.isEnabled) return null

    val nowDate: LocalDate = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
    val targetTime = LocalTime.of(alarm.hour.coerceIn(0, 23), alarm.minute.coerceIn(0, 59))
    val mask = alarm.repeatDaysMask and ALL_DAYS_MASK
    val maxDayOffset = if (mask == 0) ONE_SHOT_SEARCH_DAYS else REPEATING_SEARCH_DAYS
    val skipMillis = alarm.skipNextTriggerEpochMillis

    for (dayOffset in 0..maxDayOffset) {
        val candidateDate = nowDate.plusDays(dayOffset.toLong())
        if (mask != 0 && (mask and dayBitFor(candidateDate.dayOfWeek)) == 0) {
            continue
        }
        val candidateMillis = ZonedDateTime.of(candidateDate, targetTime, zone)
            .toInstant()
            .toEpochMilli()
        if (candidateMillis <= nowEpochMillis) {
            continue
        }
        if (skipMillis != null && candidateMillis == skipMillis) {
            continue
        }
        return candidateMillis
    }

    return null
}

fun formatRemainingUntil(triggerEpochMillis: Long, nowEpochMillis: Long): Pair<Int, Int> {
    val deltaMillis = (triggerEpochMillis - nowEpochMillis).coerceAtLeast(0L)
    val totalMinutes = deltaMillis / MILLIS_PER_MINUTE
    val hours = (totalMinutes / MINUTES_PER_HOUR).toInt()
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
    val mask = repeatDaysMask and ALL_DAYS_MASK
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
