package team.pharos.common

import java.time.DateTimeException
import java.time.LocalDate
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

object DateTimeFormatters {
    private const val MILLIS_PER_SECOND = 1000L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3600L
    private const val LEAP_REFERENCE_YEAR = 2000
    private const val FEBRUARY = 2
    private const val LEAP_DAY = 29
    private const val NON_LEAP_FALLBACK_DAY = 28

    private val MONTH_DAY_REGEX = Regex("^--(\\d{2})-(\\d{2})$")
    private val FULL_DATE_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")

    fun formatRelativeDay(
        date: LocalDate,
        today: LocalDate,
        locale: Locale = Locale.getDefault()
    ): String {
        val isRussian = locale.language.equals("ru", ignoreCase = true)
        return when (date) {
            today -> if (isRussian) "Сегодня" else "Today"
            today.minusDays(1) -> if (isRussian) "Вчера" else "Yesterday"
            today.plusDays(1) -> if (isRussian) "Завтра" else "Tomorrow"
            else -> {
                val pattern = if (date.year == today.year) "d MMMM" else "d MMMM yyyy"
                DateTimeFormatter.ofPattern(pattern, locale).format(date)
            }
        }
    }

    fun formatDuration(durationMillis: Long): String {
        val totalSeconds = durationMillis.coerceAtLeast(0L) / MILLIS_PER_SECOND
        val hours = totalSeconds / SECONDS_PER_HOUR
        val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
        val seconds = totalSeconds % SECONDS_PER_MINUTE
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    fun formatBirthday(
        birthdayIso: String?,
        locale: Locale = Locale.getDefault()
    ): String? {
        val parsed = parseBirthday(birthdayIso) ?: return null
        val displayDate = if (parsed.year != null) {
            LocalDate.of(parsed.year, parsed.monthDay.month, parsed.monthDay.dayOfMonth)
        } else {
            LocalDate.of(LEAP_REFERENCE_YEAR, parsed.monthDay.month, parsed.monthDay.dayOfMonth)
        }
        val pattern = if (parsed.year != null) "d MMMM yyyy" else "d MMMM"
        return DateTimeFormatter.ofPattern(pattern, locale).format(displayDate)
    }

    fun daysUntilBirthday(
        birthdayIso: String?,
        today: LocalDate = LocalDate.now()
    ): Int? {
        val parsed = parseBirthday(birthdayIso) ?: return null
        val next = nextBirthdayDate(parsed.monthDay, today)
        return ChronoUnit.DAYS.between(today, next).toInt()
    }

    fun ageOnNextBirthday(
        birthdayIso: String?,
        today: LocalDate = LocalDate.now()
    ): Int? {
        val parsed = parseBirthday(birthdayIso) ?: return null
        val birthYear = parsed.year ?: return null
        val birthDate = LocalDate.of(birthYear, parsed.monthDay.month, parsed.monthDay.dayOfMonth)
        if (birthDate.isAfter(today)) return null
        val next = nextBirthdayDate(parsed.monthDay, today)
        val age = next.year - birthYear
        return if (age >= 0) age else null
    }

    private data class ParsedBirthday(
        val year: Int?,
        val monthDay: MonthDay
    )

    private fun parseBirthday(birthdayIso: String?): ParsedBirthday? {
        val value = birthdayIso?.trim().orEmpty()
        if (value.isEmpty()) return null

        MONTH_DAY_REGEX.matchEntire(value)?.let { match ->
            val month = match.groupValues[1].toIntOrNull() ?: return null
            val day = match.groupValues[2].toIntOrNull() ?: return null
            return try {
                ParsedBirthday(year = null, monthDay = MonthDay.of(month, day))
            } catch (_: DateTimeException) {
                null
            }
        }

        FULL_DATE_REGEX.matchEntire(value)?.let { match ->
            val year = match.groupValues[1].toIntOrNull() ?: return null
            val month = match.groupValues[2].toIntOrNull() ?: return null
            val day = match.groupValues[3].toIntOrNull() ?: return null
            return try {
                val date = LocalDate.of(year, month, day)
                ParsedBirthday(year = date.year, monthDay = MonthDay.from(date))
            } catch (_: DateTimeException) {
                null
            }
        }

        return null
    }

    private fun nextBirthdayDate(monthDay: MonthDay, today: LocalDate): LocalDate {
        val candidate = resolveMonthDayInYear(monthDay, today.year)
        return if (candidate.isBefore(today)) {
            resolveMonthDayInYear(monthDay, today.year + 1)
        } else {
            candidate
        }
    }

    private fun resolveMonthDayInYear(monthDay: MonthDay, year: Int): LocalDate {
        if (monthDay.monthValue == FEBRUARY && monthDay.dayOfMonth == LEAP_DAY) {
            val day = if (java.time.Year.isLeap(year.toLong())) LEAP_DAY else NON_LEAP_FALLBACK_DAY
            return LocalDate.of(year, FEBRUARY, day)
        }
        return monthDay.atYear(year)
    }
}
