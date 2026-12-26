package team.pharos.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.NaturalLanguageEventParser
import team.pharos.calendar.core.ParsedQuickEntry
import team.pharos.calendar.core.QuickEntryChip
import team.pharos.calendar.core.QuickEntryChipKind

class NaturalLanguageEventParserTest {

    // 2026-05-11 is Monday.
    private val anchorDate = LocalDate.of(2026, 5, 11)
    private val anchorTime = LocalTime.of(10, 0)
    private val moscow = ZoneId.of("Europe/Moscow")
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun parse(
        input: String,
        date: LocalDate = anchorDate,
        time: LocalTime = anchorTime
    ): ParsedQuickEntry = NaturalLanguageEventParser.parse(input, date, time)

    private fun assertHasChip(entry: ParsedQuickEntry, kind: QuickEntryChipKind) {
        assertTrue(
            "Expected chip $kind in ${entry.detectedChips} for title='${entry.title}'",
            entry.detectedChips.any { it.kind == kind && it.text.isNotBlank() }
        )
    }

    private fun assertDateResult(
        input: String,
        expectedDate: LocalDate,
        expectedTitle: String,
        date: LocalDate = anchorDate
    ) {
        val parsed = parse(input, date = date)
        assertEquals(expectedDate, parsed.date)
        assertTrue(parsed.hasExplicitDate)
        assertEquals(expectedTitle, parsed.title)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertHasChip(parsed, QuickEntryChipKind.DATE)
    }

    private fun assertTimeResult(
        input: String,
        expectedStartMinutes: Int,
        expectedTitle: String
    ) {
        val parsed = parse(input)
        assertEquals(expectedStartMinutes, parsed.startMinutes)
        assertFalse(parsed.isAllDay)
        assertEquals(expectedTitle, parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
    }

    private fun assertRangeResult(
        input: String,
        expectedStartMinutes: Int,
        expectedDurationMinutes: Int,
        expectedTitle: String
    ) {
        val parsed = parse(input)
        assertEquals(expectedStartMinutes, parsed.startMinutes)
        assertEquals(expectedDurationMinutes, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)
        assertEquals(expectedTitle, parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
    }

    private fun assertDurationResult(
        input: String,
        expectedDurationMinutes: Int,
        expectedTitle: String
    ) {
        val parsed = parse(input)
        assertEquals(expectedDurationMinutes, parsed.durationMinutes)
        assertEquals(expectedTitle, parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.DURATION)
    }

    private fun assertRepeatResult(
        input: String,
        expectedRRule: String,
        expectedTitle: String
    ) {
        val parsed = parse(input)
        assertEquals(expectedRRule, parsed.rrule)
        assertEquals(expectedTitle, parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.REPEAT)
    }

    // --- Russian relative days ---

    @Test
    fun ruRelativeToday() = assertDateResult("Встреча сегодня", anchorDate, "Встреча")

    @Test
    fun ruRelativeTomorrow() = assertDateResult("Созвон завтра", anchorDate.plusDays(1), "Созвон")

    @Test
    fun ruRelativeDayAfterTomorrow() =
        assertDateResult("Обед послезавтра", anchorDate.plusDays(2), "Обед")

    @Test
    fun ruRelativeInOneDay() =
        assertDateResult("Дедлайн через 1 день", anchorDate.plusDays(1), "Дедлайн")

    @Test
    fun ruRelativeInThreeDays() =
        assertDateResult("Отчёт через 3 дня", anchorDate.plusDays(3), "Отчёт")

    @Test
    fun ruRelativeInFiveDays() =
        assertDateResult("Проверка через 5 дней", anchorDate.plusDays(5), "Проверка")

    @Test
    fun ruRelativeInFourteenDays() =
        assertDateResult("Релиз через 14 дней", anchorDate.plusDays(14), "Релиз")

    @Test
    fun ruRelativeInOneWeek() =
        assertDateResult("Синк через неделю", anchorDate.plusDays(7), "Синк")

    @Test
    fun ruRelativeInThreeDaysAbbreviated() =
        assertDateResult("Аудит через 3 дн.", anchorDate.plusDays(3), "Аудит")

    @Test
    fun ruRelativeTomorrowUppercase() =
        assertDateResult("Демо ЗАВТРА", anchorDate.plusDays(1), "Демо")

    // --- English relative days ---

    @Test
    fun enRelativeToday() = assertDateResult("Standup today", anchorDate, "Standup")

    @Test
    fun enRelativeTomorrow() = assertDateResult("Dentist tomorrow", anchorDate.plusDays(1), "Dentist")

    @Test
    fun enRelativeDayAfterTomorrow() =
        assertDateResult("Flight day after tomorrow", anchorDate.plusDays(2), "Flight")

    @Test
    fun enRelativeInOneDay() =
        assertDateResult("Follow up in 1 day", anchorDate.plusDays(1), "Follow up")

    @Test
    fun enRelativeInFiveDays() =
        assertDateResult("Invoice in 5 days", anchorDate.plusDays(5), "Invoice")

    @Test
    fun enRelativeInTenDays() =
        assertDateResult("Launch in 10 days", anchorDate.plusDays(10), "Launch")

    @Test
    fun enRelativeNextWeek() =
        assertDateResult("Planning next week", anchorDate.plusDays(7), "Planning")

    @Test
    fun enRelativeInThirtyDays() =
        assertDateResult("Retro in 30 days", anchorDate.plusDays(30), "Retro")

    @Test
    fun enRelativeTomorrowMixedCase() =
        assertDateResult("Gym Tomorrow", anchorDate.plusDays(1), "Gym")

    @Test
    fun enRelativeDayInMiddleOfPhrase() =
        assertDateResult("Send tomorrow summary", anchorDate.plusDays(1), "Send summary")

    // --- Russian weekdays ---

    @Test
    fun ruWeekdaySameDayMonday() =
        assertDateResult("Планёрка понедельник", LocalDate.of(2026, 5, 11), "Планёрка")

    @Test
    fun ruWeekdayFutureTuesday() =
        assertDateResult("Тренировка вторник", LocalDate.of(2026, 5, 12), "Тренировка")

    @Test
    fun ruWeekdayFutureWednesdayWithPreposition() =
        assertDateResult("Ужин в среду", LocalDate.of(2026, 5, 13), "Ужин")

    @Test
    fun ruWeekdayFutureThursdayWithPreposition() =
        assertDateResult("Звонок в четверг", LocalDate.of(2026, 5, 14), "Звонок")

    @Test
    fun ruWeekdayFutureFridayWithPreposition() =
        assertDateResult("Отчёт в пятницу", LocalDate.of(2026, 5, 15), "Отчёт")

    @Test
    fun ruWeekdayFutureSaturday() =
        assertDateResult("Прогулка в субботу", LocalDate.of(2026, 5, 16), "Прогулка")

    @Test
    fun ruWeekdayFutureSunday() =
        assertDateResult("Кино в воскресенье", LocalDate.of(2026, 5, 17), "Кино")

    @Test
    fun ruWeekdayWrappedPastDayFromWednesday() =
        assertDateResult(
            input = "Созвон в понедельник",
            expectedDate = LocalDate.of(2026, 5, 18),
            expectedTitle = "Созвон",
            date = LocalDate.of(2026, 5, 13)
        )

    @Test
    fun ruWeekdayNextMonday() =
        assertDateResult("Релиз следующий понедельник", LocalDate.of(2026, 5, 18), "Релиз")

    @Test
    fun ruWeekdayNextTuesday() =
        assertDateResult("Встреча следующий вторник", LocalDate.of(2026, 5, 19), "Встреча")

    @Test
    fun ruWeekdayNextFriday() =
        assertDateResult("Демо в следующую пятницу", LocalDate.of(2026, 5, 22), "Демо")

    // --- English weekdays ---

    @Test
    fun enWeekdaySameDayMonday() =
        assertDateResult("Kickoff monday", LocalDate.of(2026, 5, 11), "Kickoff")

    @Test
    fun enWeekdayFutureTuesday() =
        assertDateResult("Sync tuesday", LocalDate.of(2026, 5, 12), "Sync")

    @Test
    fun enWeekdayFutureWednesdayWithOn() =
        assertDateResult("Dinner on wednesday", LocalDate.of(2026, 5, 13), "Dinner")

    @Test
    fun enWeekdayShortThu() =
        assertDateResult("Review thu", LocalDate.of(2026, 5, 14), "Review")

    @Test
    fun enWeekdayFutureFriday() =
        assertDateResult("Demo friday", LocalDate.of(2026, 5, 15), "Demo")

    @Test
    fun enWeekdayShortSat() =
        assertDateResult("Hike sat", LocalDate.of(2026, 5, 16), "Hike")

    @Test
    fun enWeekdayFutureSunday() =
        assertDateResult("Brunch sunday", LocalDate.of(2026, 5, 17), "Brunch")

    @Test
    fun enWeekdayWrappedPastDayFromWednesday() =
        assertDateResult(
            input = "Standup monday",
            expectedDate = LocalDate.of(2026, 5, 18),
            expectedTitle = "Standup",
            date = LocalDate.of(2026, 5, 13)
        )

    @Test
    fun enWeekdayNextMonday() =
        assertDateResult("Sprint next monday", LocalDate.of(2026, 5, 18), "Sprint")

    @Test
    fun enWeekdayNextTuesday() =
        assertDateResult("Dentist next tuesday", LocalDate.of(2026, 5, 19), "Dentist")

    @Test
    fun enWeekdayNextFriShort() =
        assertDateResult("Party next fri", LocalDate.of(2026, 5, 22), "Party")

    // --- Explicit dates ---

    @Test
    fun explicitDateRuDayMonth() =
        assertDateResult("Поездка 15 мая", LocalDate.of(2026, 5, 15), "Поездка")

    @Test
    fun explicitDateRuPastRollsToNextYear() =
        assertDateResult("Каникулы 3 января", LocalDate.of(2027, 1, 3), "Каникулы")

    @Test
    fun explicitDateRuAbbreviatedMonthWithDot() =
        assertDateResult("Отчёт 20 дек.", LocalDate.of(2026, 12, 20), "Отчёт")

    @Test
    fun explicitDateRuWithYear() =
        assertDateResult("Конференция 10 мая 2027", LocalDate.of(2027, 5, 10), "Конференция")

    @Test
    fun explicitDateEnMonthDay() =
        assertDateResult("Conference May 15", LocalDate.of(2026, 5, 15), "Conference")

    @Test
    fun explicitDateEnDayMonth() =
        assertDateResult("Conference 15 May", LocalDate.of(2026, 5, 15), "Conference")

    @Test
    fun explicitDateEnAbbreviatedMonth() =
        assertDateResult("Summit Dec 3", LocalDate.of(2026, 12, 3), "Summit")

    @Test
    fun explicitDateEnMonthDayCommaYear() =
        assertDateResult("Kickoff Jan 10, 2027", LocalDate.of(2027, 1, 10), "Kickoff")

    @Test
    fun explicitDateNumericDayMonth() =
        assertDateResult("Релиз 15.05", LocalDate.of(2026, 5, 15), "Релиз")

    @Test
    fun explicitDateNumericPastDayMonthRollsYear() =
        assertDateResult("Налог 03.01", LocalDate.of(2027, 1, 3), "Налог")

    @Test
    fun explicitDateNumericDayMonthYear() =
        assertDateResult("Продление 15.05.2027", LocalDate.of(2027, 5, 15), "Продление")

    @Test
    fun explicitDateIsoFormat() =
        assertDateResult("Release 2027-05-15", LocalDate.of(2027, 5, 15), "Release")

    @Test
    fun explicitDateInvalidFallsBackSafely() {
        val parsed = parse("Проверка 32.13")
        assertEquals(anchorDate, parsed.date)
        assertFalse(parsed.hasExplicitDate)
        assertTrue(parsed.isAllDay)
        assertTrue(parsed.title.contains("32.13"))
    }

    @Test
    fun explicitDateInvalidNonLeapDayFallsBackSafely() {
        val parsed = parse("Event 29.02.2026")
        assertEquals(anchorDate, parsed.date)
        assertFalse(parsed.hasExplicitDate)
        assertTrue(parsed.isAllDay)
    }

    @Test
    fun explicitDateValidLeapDayAccepted() =
        assertDateResult("Leap check 29.02.2028", LocalDate.of(2028, 2, 29), "Leap check")

    // --- Single times ---

    @Test
    fun singleTimeRu24HourWithColon() = assertTimeResult("Звонок в 14:30", 14 * 60 + 30, "Звонок")

    @Test
    fun singleTimeRuLeadingZero() = assertTimeResult("Стендап в 09:05", 9 * 60 + 5, "Стендап")

    @Test
    fun singleTimeRuBareHour() = assertTimeResult("Завтрак в 9", 9 * 60, "Завтрак")

    @Test
    fun singleTimeBare24Hour() = assertTimeResult("Sync 14:00", 14 * 60, "Sync")

    @Test
    fun singleTimeEnAtWithMinutesPm() = assertTimeResult("Call at 2:30pm", 14 * 60 + 30, "Call")

    @Test
    fun singleTimeEnAtHourAm() = assertTimeResult("Coffee at 9am", 9 * 60, "Coffee")

    @Test
    fun singleTimeEnTwelveAmIsMidnight() = assertTimeResult("Deploy at 12am", 0, "Deploy")

    @Test
    fun singleTimeEnTwelvePmIsNoon() = assertTimeResult("Lunch at 12pm", 12 * 60, "Lunch")

    @Test
    fun singleTimeEnBarePm() = assertTimeResult("Dinner 7pm", 19 * 60, "Dinner")

    @Test
    fun singleTimeEnNoon() = assertTimeResult("Lunch noon", 12 * 60, "Lunch")

    @Test
    fun singleTimeRuNoon() = assertTimeResult("Обед полдень", 12 * 60, "Обед")

    @Test
    fun singleTimeEnMidnight() = assertTimeResult("Backup midnight", 0, "Backup")

    @Test
    fun singleTimeRuMidnight() = assertTimeResult("Бэкап полночь", 0, "Бэкап")

    // --- Time ranges ---

    @Test
    fun timeRangeHyphen24Hour() = assertRangeResult("Воркшоп 10:00-12:00", 600, 120, "Воркшоп")

    @Test
    fun timeRangeEnDash24Hour() = assertRangeResult("Сессия 14:30–15:45", 870, 75, "Сессия")

    @Test
    fun timeRangeRuFromToWithMinutes() =
        assertRangeResult("Встреча с 10:00 до 11:30", 600, 90, "Встреча")

    @Test
    fun timeRangeRuFromToBareHours() =
        assertRangeResult("Лекция с 9 до 11", 540, 120, "Лекция")

    @Test
    fun timeRangeEnFromToAmPm() =
        assertRangeResult("Workshop from 2pm to 3:30pm", 840, 90, "Workshop")

    @Test
    fun timeRangeEnHyphenAmPm() =
        assertRangeResult("Interview 9am-10:30am", 540, 90, "Interview")

    @Test
    fun timeRangeMidnightRollover() =
        assertRangeResult("Release 23:00-01:00", 23 * 60, 120, "Release")

    @Test
    fun timeRangeEndingAtMidnight() =
        assertRangeResult("Concert 22:30-00:00", 22 * 60 + 30, 90, "Concert")

    // --- Durations ---

    @Test
    fun durationRuShortMinutes() = assertDurationResult("Звонок на 45 мин", 45, "Звонок")

    @Test
    fun durationRuFullMinutes() = assertDurationResult("Перерыв на 30 минут", 30, "Перерыв")

    @Test
    fun durationRuShortHours() = assertDurationResult("Лекция на 2 ч", 120, "Лекция")

    @Test
    fun durationRuFullHours() = assertDurationResult("Воркшоп на 2 часа", 120, "Воркшоп")

    @Test
    fun durationRuDecimalHoursDot() = assertDurationResult("Тренировка на 1.5 часа", 90, "Тренировка")

    @Test
    fun durationRuDecimalHoursComma() = assertDurationResult("Встреча на 1,5 ч", 90, "Встреча")

    @Test
    fun durationRuHalfHour() = assertDurationResult("Прогулка на полчаса", 30, "Прогулка")

    @Test
    fun durationEnShortMinutes() = assertDurationResult("Sync for 45m", 45, "Sync")

    @Test
    fun durationEnShortHours() = assertDurationResult("Workshop for 2h", 120, "Workshop")

    @Test
    fun durationEnDecimalHours() = assertDurationResult("Study for 1.5 hours", 90, "Study")

    @Test
    fun durationEnHalfAnHour() = assertDurationResult("Walk for half an hour", 30, "Walk")

    @Test
    fun durationEnCompoundHoursMinutes() = assertDurationResult("Movie 1h 30m", 90, "Movie")

    // --- Recurrence ---

    @Test
    fun recurrenceRuEveryDay() =
        assertRepeatResult("Зарядка каждый день", "FREQ=DAILY", "Зарядка")

    @Test
    fun recurrenceRuDailyWord() =
        assertRepeatResult("Бэкап ежедневно", "FREQ=DAILY", "Бэкап")

    @Test
    fun recurrenceRuWeekdays() =
        assertRepeatResult("Стендап по будням", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "Стендап")

    @Test
    fun recurrenceRuEveryWeek() =
        assertRepeatResult("Ретро каждую неделю", "FREQ=WEEKLY", "Ретро")

    @Test
    fun recurrenceRuEveryMonth() =
        assertRepeatResult("Аренда каждый месяц", "FREQ=MONTHLY", "Аренда")

    @Test
    fun recurrenceRuEveryYear() =
        assertRepeatResult("Страховка каждый год", "FREQ=YEARLY", "Страховка")

    @Test
    fun recurrenceRuEveryFriday() =
        assertRepeatResult("Отчёт каждую пятницу", "FREQ=WEEKLY;BYDAY=FR", "Отчёт")

    @Test
    fun recurrenceEnEveryDay() =
        assertRepeatResult("Stretch every day", "FREQ=DAILY", "Stretch")

    @Test
    fun recurrenceEnWeekdays() =
        assertRepeatResult("Standup weekdays", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "Standup")

    @Test
    fun recurrenceEnEveryMonday() =
        assertRepeatResult("Sync every monday", "FREQ=WEEKLY;BYDAY=MO", "Sync")

    @Test
    fun recurrenceEnWeekly() =
        assertRepeatResult("Review weekly", "FREQ=WEEKLY", "Review")

    @Test
    fun recurrenceEnMonthly() =
        assertRepeatResult("Billing monthly", "FREQ=MONTHLY", "Billing")

    @Test
    fun recurrenceEnYearly() =
        assertRepeatResult("Renewal yearly", "FREQ=YEARLY", "Renewal")

    // --- Locations & email preservation ---

    @Test
    fun locationRuSingleWord() {
        val parsed = parse("Синк @Офис")
        assertEquals("Офис", parsed.location)
        assertEquals("Синк", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun locationEnSingleWord() {
        val parsed = parse("Standup @Zoom")
        assertEquals("Zoom", parsed.location)
        assertEquals("Standup", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun locationQuotedRuWithSpaces() {
        val parsed = parse("Ужин @\"Кафе Пушкин\"")
        assertEquals("Кафе Пушкин", parsed.location)
        assertEquals("Ужин", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun locationQuotedEnSingleQuotes() {
        val parsed = parse("Demo @'Room 402'")
        assertEquals("Room 402", parsed.location)
        assertEquals("Demo", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun emailIsNotStrippedAsLocation() {
        val parsed = parse("Написать ivan@example.com")
        assertTrue(parsed.location.isNullOrEmpty())
        assertTrue(parsed.title.contains("ivan@example.com"))
        assertFalse(parsed.detectedChips.any { it.kind == QuickEntryChipKind.LOCATION })
    }

    @Test
    fun emailPreservedAlongsideRealLocation() {
        val parsed = parse("Встреча с ivan@example.com @Офис")
        assertEquals("Офис", parsed.location)
        assertTrue(parsed.title.contains("ivan@example.com"))
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    // --- Task prefixes ---

    @Test
    fun taskPrefixEnTodo() {
        val parsed = parse("todo: Buy milk")
        assertTrue(parsed.isTask)
        assertEquals("Buy milk", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.TASK)
    }

    @Test
    fun taskPrefixEnTaskWithDate() {
        val parsed = parse("task: Review PR tomorrow")
        assertTrue(parsed.isTask)
        assertEquals(anchorDate.plusDays(1), parsed.date)
        assertEquals("Review PR", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.TASK)
        assertHasChip(parsed, QuickEntryChipKind.DATE)
    }

    @Test
    fun taskPrefixRu() {
        val parsed = parse("задача: Купить хлеб")
        assertTrue(parsed.isTask)
        assertEquals("Купить хлеб", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.TASK)
    }

    @Test
    fun taskPrefixCaseInsensitive() {
        val parsed = parse("TODO: Write docs")
        assertTrue(parsed.isTask)
        assertEquals("Write docs", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.TASK)
    }

    @Test
    fun taskWordWithoutPrefixIsRegularEvent() {
        val parsed = parse("Plan task tomorrow")
        assertFalse(parsed.isTask)
        assertEquals(anchorDate.plusDays(1), parsed.date)
        assertTrue(parsed.title.contains("task"))
    }

    // --- Combined complex phrases (RU & EN) ---

    @Test
    fun complexRuMeetingWithDateTimeDurationLocation() {
        val parsed = parse("Встреча с командой завтра в 14:30 на 45 мин @Офис")
        assertEquals("Встреча с командой", parsed.title)
        assertEquals(anchorDate.plusDays(1), parsed.date)
        assertTrue(parsed.hasExplicitDate)
        assertEquals(14 * 60 + 30, parsed.startMinutes)
        assertEquals(45, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)
        assertEquals("Офис", parsed.location)
        assertFalse(parsed.isTask)
        assertHasChip(parsed, QuickEntryChipKind.DATE)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
        assertHasChip(parsed, QuickEntryChipKind.DURATION)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun complexEnDentistNextTueWithTimeDurationLocation() {
        val parsed = parse("Dentist next Tue at 9:30am for 1h @Clinic")
        assertEquals("Dentist", parsed.title)
        assertEquals(LocalDate.of(2026, 5, 19), parsed.date)
        assertTrue(parsed.hasExplicitDate)
        assertEquals(9 * 60 + 30, parsed.startMinutes)
        assertEquals(60, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)
        assertEquals("Clinic", parsed.location)
        assertFalse(parsed.isTask)
        assertHasChip(parsed, QuickEntryChipKind.DATE)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
        assertHasChip(parsed, QuickEntryChipKind.DURATION)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun complexRuTaskWithWeekdayAndTime() {
        val parsed = parse("задача: Отправить отчёт в пятницу в 17:00")
        assertTrue(parsed.isTask)
        assertEquals("Отправить отчёт", parsed.title)
        assertEquals(LocalDate.of(2026, 5, 15), parsed.date)
        assertTrue(parsed.hasExplicitDate)
        assertEquals(17 * 60, parsed.startMinutes)
        assertFalse(parsed.isAllDay)
        assertHasChip(parsed, QuickEntryChipKind.TASK)
        assertHasChip(parsed, QuickEntryChipKind.DATE)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
    }

    @Test
    fun complexRuRecurringWeekdaysRangeLocation() {
        val parsed = parse("Стендап по будням с 10:00 до 10:15 @Zoom")
        assertEquals("Стендап", parsed.title)
        assertEquals("FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", parsed.rrule)
        assertEquals(10 * 60, parsed.startMinutes)
        assertEquals(15, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)
        assertEquals("Zoom", parsed.location)
        assertHasChip(parsed, QuickEntryChipKind.REPEAT)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun complexEnRecurringTaskWithQuotedLocation() {
        val parsed = parse("todo: Team sync every monday at 9am for 30m @\"Room A\"")
        assertTrue(parsed.isTask)
        assertEquals("Team sync", parsed.title)
        assertEquals("FREQ=WEEKLY;BYDAY=MO", parsed.rrule)
        assertEquals(9 * 60, parsed.startMinutes)
        assertEquals(30, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)
        assertEquals("Room A", parsed.location)
        assertHasChip(parsed, QuickEntryChipKind.TASK)
        assertHasChip(parsed, QuickEntryChipKind.REPEAT)
        assertHasChip(parsed, QuickEntryChipKind.TIME)
        assertHasChip(parsed, QuickEntryChipKind.DURATION)
        assertHasChip(parsed, QuickEntryChipKind.LOCATION)
    }

    @Test
    fun complexRuAllDayFutureYearWithLocation() {
        val parsed = parse("Конференция 15.05.2027 @Москва")
        assertEquals("Конференция", parsed.title)
        assertEquals(LocalDate.of(2027, 5, 15), parsed.date)
        assertTrue(parsed.hasExplicitDate)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertEquals("Москва", parsed.location)
    }

    // --- Non-time bare numbers, all-day fallback, empty/whitespace, title cleanup ---

    @Test
    fun bareYearPreservedInTitle() {
        val parsed = parse("Отчёт 2026")
        assertEquals("Отчёт 2026", parsed.title)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertFalse(parsed.hasExplicitDate)
        assertEquals(anchorDate, parsed.date)
    }

    @Test
    fun bareSprintNumberPreservedWithDateAndTime() {
        val parsed = parse("Sprint 12 review tomorrow at 11:00")
        assertEquals("Sprint 12 review", parsed.title)
        assertEquals(anchorDate.plusDays(1), parsed.date)
        assertEquals(11 * 60, parsed.startMinutes)
        assertFalse(parsed.isAllDay)
    }

    @Test
    fun bareRoomNumberPreservedWithTime() {
        val parsed = parse("Room 404 meeting at 15:00")
        assertEquals("Room 404 meeting", parsed.title)
        assertEquals(15 * 60, parsed.startMinutes)
        assertFalse(parsed.isAllDay)
    }

    @Test
    fun bareOrderNumberPreservedAsAllDay() {
        val parsed = parse("Order 12345")
        assertEquals("Order 12345", parsed.title)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
    }

    @Test
    fun allDayFallbackWithDateOnly() {
        val parsed = parse("Отпуск завтра")
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertEquals(anchorDate.plusDays(1), parsed.date)
        assertEquals("Отпуск", parsed.title)
    }

    @Test
    fun allDayFallbackWithPlainTitleOnly() {
        val parsed = parse("Купить кофе")
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertFalse(parsed.hasExplicitDate)
        assertEquals(anchorDate, parsed.date)
        assertEquals("Купить кофе", parsed.title)
        assertTrue(parsed.detectedChips.isEmpty())
    }

    @Test
    fun emptyInputHandledSafely() {
        val parsed = parse("")
        assertEquals("", parsed.title)
        assertEquals(anchorDate, parsed.date)
        assertFalse(parsed.hasExplicitDate)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertTrue(parsed.detectedChips.isEmpty())
    }

    @Test
    fun whitespaceOnlyInputHandledSafely() {
        val parsed = parse("   \t  ")
        assertEquals("", parsed.title)
        assertEquals(anchorDate, parsed.date)
        assertFalse(parsed.hasExplicitDate)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
        assertTrue(parsed.detectedChips.isEmpty())
    }

    @Test
    fun titleCleanupCollapsesSpacesAndTrimsEdgePunctuation() {
        val parsed = parse("  Встреча   ,  завтра  ,  в 14:00  ")
        assertEquals("Встреча", parsed.title)
        assertEquals(anchorDate.plusDays(1), parsed.date)
        assertEquals(14 * 60, parsed.startMinutes)
    }

    @Test
    fun locationOnlyWithTitleRemainsAllDay() {
        val parsed = parse("Обед @Кафе")
        assertEquals("Обед", parsed.title)
        assertEquals("Кафе", parsed.location)
        assertTrue(parsed.isAllDay)
        assertNull(parsed.startMinutes)
    }

    @Test
    fun reminderRuMinutes() {
        val parsed = parse("Звонок завтра в 15:00 напомни за 15 мин")
        assertEquals(15, parsed.reminderMinutes)
        assertEquals("Звонок", parsed.title)
        assertEquals(15 * 60, parsed.startMinutes)
        assertHasChip(parsed, QuickEntryChipKind.REMINDER)
    }

    @Test
    fun reminderRuHalfHour() {
        val parsed = parse("Встреча в 12:00 за полчаса")
        assertEquals(30, parsed.reminderMinutes)
        assertEquals("Встреча", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.REMINDER)
    }

    @Test
    fun reminderEnHoursBefore() {
        val parsed = parse("Flight tomorrow at 8am remind me 2h before")
        assertEquals(120, parsed.reminderMinutes)
        assertEquals("Flight", parsed.title)
        assertHasChip(parsed, QuickEntryChipKind.REMINDER)
    }

    @Test
    fun explicitAllDayFlagOverridesTime() {
        val parsedRu = parse("Конференция завтра весь день в 10:00")
        assertTrue(parsedRu.isAllDay)
        assertNull(parsedRu.startMinutes)
        assertNull(parsedRu.durationMinutes)
        assertEquals("Конференция", parsedRu.title)

        val parsedEn = parse("Hackathon tomorrow 10:00 all-day")
        assertTrue(parsedEn.isAllDay)
        assertNull(parsedEn.startMinutes)
        assertNull(parsedEn.durationMinutes)
        assertEquals("Hackathon", parsedEn.title)
    }

    @Test
    fun oversizedInputIsTruncatedSafely() {
        val longTitle = "A".repeat(700)
        val parsed = parse(longTitle)
        assertTrue(parsed.title.length <= 512)
        assertEquals(anchorDate, parsed.date)
        assertTrue(parsed.isAllDay)
    }

    // --- toCalendarEvent round-trip ---

    @Test
    fun toCalendarEventTimedInMoscowZone() {
        val parsed = parse("Встреча с командой завтра в 14:30 на 45 мин @Офис")
        val event = NaturalLanguageEventParser.toCalendarEvent(
            parsed = parsed,
            calendarId = "local:1",
            zone = moscow,
            defaultReminderMinutes = 15
        )
        val expectedStart = ZonedDateTime.of(2026, 5, 12, 14, 30, 0, 0, moscow).toInstant().toEpochMilli()
        val expectedEnd = expectedStart + 45L * 60_000L

        assertEquals("", event.id)
        assertTrue(event.uid.isNotBlank())
        assertEquals("local:1", event.calendarId)
        assertEquals("Встреча с командой", event.title)
        assertEquals("Офис", event.location)
        assertEquals(expectedStart, event.startEpochMillis)
        assertEquals(expectedEnd, event.endEpochMillis)
        assertEquals("Europe/Moscow", event.timeZoneId)
        assertFalse(event.isAllDay)
        assertFalse(event.isTask)
        assertEquals(15, event.reminderMinutes)
        assertEquals(CalendarSource.LOCAL, event.source)
    }

    @Test
    fun toCalendarEventAllDayUsesExclusiveUtcMidnight() {
        val parsed = parse("Конференция 15.05.2027 @Москва")
        val event = NaturalLanguageEventParser.toCalendarEvent(
            parsed = parsed,
            calendarId = "local:2",
            zone = moscow,
            defaultReminderMinutes = 30
        )
        val expectedStart = LocalDate.of(2027, 5, 15).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val expectedEnd = LocalDate.of(2027, 5, 16).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        assertTrue(event.isAllDay)
        assertEquals("UTC", event.timeZoneId)
        assertEquals(expectedStart, event.startEpochMillis)
        assertEquals(expectedEnd, event.endEpochMillis)
        assertEquals("Москва", event.location)
        assertEquals(30, event.reminderMinutes)
        assertEquals(CalendarSource.LOCAL, event.source)
    }

    @Test
    fun toCalendarEventPreservesDstSummerOffsetInBerlin() {
        val entry = ParsedQuickEntry(
            title = "Summer briefing",
            date = LocalDate.of(2026, 3, 29), // DST spring-forward date in Europe/Berlin
            hasExplicitDate = true,
            startMinutes = 14 * 60,
            durationMinutes = 60,
            isAllDay = false,
            location = "",
            rrule = null,
            isTask = false,
            reminderMinutes = null,
            detectedChips = emptyList()
        )
        val event = NaturalLanguageEventParser.toCalendarEvent(entry, "local:1", berlin, null)
        val startZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(berlin)
        val endZdt = Instant.ofEpochMilli(event.endEpochMillis).atZone(berlin)

        assertEquals("Europe/Berlin", event.timeZoneId)
        assertEquals(LocalDate.of(2026, 3, 29), startZdt.toLocalDate())
        assertEquals(LocalTime.of(14, 0), startZdt.toLocalTime())
        assertEquals(LocalTime.of(15, 0), endZdt.toLocalTime())
        assertEquals(ZoneOffset.ofHours(2), startZdt.offset)
    }

    @Test
    fun toCalendarEventPreservesDstFallBackOffsetInBerlin() {
        val entry = ParsedQuickEntry(
            title = "Autumn sync",
            date = LocalDate.of(2026, 10, 25), // DST fall-back date in Europe/Berlin
            hasExplicitDate = true,
            startMinutes = 14 * 60,
            durationMinutes = 45,
            isAllDay = false,
            location = "",
            rrule = null,
            isTask = false,
            reminderMinutes = null,
            detectedChips = emptyList()
        )
        val event = NaturalLanguageEventParser.toCalendarEvent(entry, "local:1", berlin, null)
        val startZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(berlin)
        val endZdt = Instant.ofEpochMilli(event.endEpochMillis).atZone(berlin)

        assertEquals("Europe/Berlin", event.timeZoneId)
        assertEquals(LocalTime.of(14, 0), startZdt.toLocalTime())
        assertEquals(LocalTime.of(14, 45), endZdt.toLocalTime())
        assertEquals(ZoneOffset.ofHours(1), startZdt.offset)
    }

    @Test
    fun toCalendarEventUsesWinterOffsetInBerlin() {
        val entry = ParsedQuickEntry(
            title = "Winter review",
            date = LocalDate.of(2026, 1, 15),
            hasExplicitDate = true,
            startMinutes = 10 * 60,
            durationMinutes = 30,
            isAllDay = false,
            location = "",
            rrule = null,
            isTask = false,
            reminderMinutes = null,
            detectedChips = emptyList()
        )
        val event = NaturalLanguageEventParser.toCalendarEvent(entry, "local:1", berlin, null)
        val startZdt = Instant.ofEpochMilli(event.startEpochMillis).atZone(berlin)

        assertEquals(ZoneOffset.ofHours(1), startZdt.offset)
        assertEquals(LocalTime.of(10, 0), startZdt.toLocalTime())
    }

    @Test
    fun toCalendarEventParsedReminderOverridesDefault() {
        val entry = ParsedQuickEntry(
            title = "Flight",
            date = LocalDate.of(2026, 6, 1),
            hasExplicitDate = true,
            startMinutes = 8 * 60,
            durationMinutes = 120,
            isAllDay = false,
            location = "SVO",
            rrule = null,
            isTask = false,
            reminderMinutes = 60,
            detectedChips = listOf(QuickEntryChip(QuickEntryChipKind.REMINDER, "60m"))
        )
        val event = NaturalLanguageEventParser.toCalendarEvent(entry, "local:1", moscow, defaultReminderMinutes = 15)

        assertEquals(60, event.reminderMinutes)
        assertEquals("SVO", event.location)
    }

    @Test
    fun toCalendarEventFallsBackToDefaultOrNullReminder() {
        val entry = parse("Call tomorrow at 10:00")
        val withDefault = NaturalLanguageEventParser.toCalendarEvent(entry, "local:1", moscow, defaultReminderMinutes = 20)
        val withoutDefault = NaturalLanguageEventParser.toCalendarEvent(entry, "local:1", moscow, defaultReminderMinutes = null)

        assertEquals(20, withDefault.reminderMinutes)
        assertNull(withoutDefault.reminderMinutes)
    }

    @Test
    fun toCalendarEventGeneratesUniqueUidsAndPreservesRecurrenceAndTask() {
        val parsed = parse("todo: Team sync every monday at 9am for 30m @Zoom")
        val first = NaturalLanguageEventParser.toCalendarEvent(parsed, "local:1", moscow, null)
        val second = NaturalLanguageEventParser.toCalendarEvent(parsed, "local:1", moscow, null)

        assertNotNull(first.uid)
        assertNotNull(second.uid)
        assertTrue(first.uid.isNotBlank())
        assertTrue(second.uid.isNotBlank())
        assertNotEquals(first.uid, second.uid)
        assertEquals(CalendarSource.LOCAL, first.source)
        assertEquals("FREQ=WEEKLY;BYDAY=MO", first.rrule)
        assertTrue(first.isTask)
        assertEquals("Zoom", first.location)
    }

    @Test
    fun toCalendarEventMidnightRolloverEndsNextDay() {
        val parsed = parse("Release tomorrow 23:00-01:00")
        val event = NaturalLanguageEventParser.toCalendarEvent(parsed, "local:1", moscow, null)
        val expectedStart = LocalDateTime.of(2026, 5, 12, 23, 0).atZone(moscow).toInstant().toEpochMilli()
        val expectedEnd = LocalDateTime.of(2026, 5, 13, 1, 0).atZone(moscow).toInstant().toEpochMilli()

        assertEquals(expectedStart, event.startEpochMillis)
        assertEquals(expectedEnd, event.endEpochMillis)
        assertFalse(event.isAllDay)
    }

    @Test
    fun toCalendarEventRuOvernightWordRangeWrapsToNextDay() {
        val parsed = parse("Ночной деплой завтра с 23:00 до 01:30")
        assertEquals("Ночной деплой", parsed.title)
        assertEquals(23 * 60, parsed.startMinutes)
        assertEquals(150, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)

        val event = NaturalLanguageEventParser.toCalendarEvent(parsed, "local:1", moscow, null)
        val expectedStart = LocalDateTime.of(2026, 5, 12, 23, 0).atZone(moscow).toInstant().toEpochMilli()
        val expectedEnd = LocalDateTime.of(2026, 5, 13, 1, 30).atZone(moscow).toInstant().toEpochMilli()

        assertEquals(expectedStart, event.startEpochMillis)
        assertEquals(expectedEnd, event.endEpochMillis)
        assertFalse(event.isAllDay)
    }

    @Test
    fun toCalendarEventEnOvernightAmPmRangeWrapsToNextDay() {
        val parsed = parse("On-call tomorrow from 11pm to 1:30am")
        assertEquals("On-call", parsed.title)
        assertEquals(23 * 60, parsed.startMinutes)
        assertEquals(150, parsed.durationMinutes)
        assertFalse(parsed.isAllDay)

        val event = NaturalLanguageEventParser.toCalendarEvent(parsed, "local:1", moscow, null)
        val expectedStart = LocalDateTime.of(2026, 5, 12, 23, 0).atZone(moscow).toInstant().toEpochMilli()
        val expectedEnd = LocalDateTime.of(2026, 5, 13, 1, 30).atZone(moscow).toInstant().toEpochMilli()

        assertEquals(expectedStart, event.startEpochMillis)
        assertEquals(expectedEnd, event.endEpochMillis)
        assertFalse(event.isAllDay)
    }

    @Test
    fun timeRangeIdenticalStartAndEndUsesDefaultDuration() =
        assertRangeResult(
            "Sync 10:00-10:00",
            10 * 60,
            NaturalLanguageEventParser.DEFAULT_TIMED_DURATION_MINUTES,
            "Sync"
        )
}
