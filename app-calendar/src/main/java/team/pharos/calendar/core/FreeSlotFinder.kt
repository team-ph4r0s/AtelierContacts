package team.pharos.calendar.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object FreeSlotFinder {

    const val MIN_DURATION_MINUTES = 15
    const val DEFAULT_WORK_START_HOUR = 9
    const val DEFAULT_WORK_END_HOUR = 18
    const val DEFAULT_MAX_RESULTS = 12

    private const val SNAP_INTERVAL_MINUTES = 15
    private const val MIN_HOUR = 0
    private const val MAX_START_HOUR = 23
    private const val MAX_END_HOUR = 24
    private const val MAX_DAYS_TO_SEARCH = 365
    private const val MILLIS_PER_MINUTE = 60_000L

    private data class TimeInterval(
        val startMillis: Long,
        val endMillis: Long
    )

    fun findSlots(
        occurrences: List<ExpandedOccurrence>,
        startDate: LocalDate,
        daysToSearch: Int,
        durationMinutes: Int,
        workStartHour: Int = DEFAULT_WORK_START_HOUR,
        workEndHour: Int = DEFAULT_WORK_END_HOUR,
        zone: ZoneId = ZoneId.systemDefault(),
        nowEpochMillis: Long = System.currentTimeMillis(),
        maxResults: Int = DEFAULT_MAX_RESULTS
    ): List<FreeTimeSlot> {
        if (maxResults <= 0) return emptyList()

        val safeDays = daysToSearch.coerceIn(1, MAX_DAYS_TO_SEARCH)
        val safeDurationMinutes = durationMinutes.coerceAtLeast(MIN_DURATION_MINUTES)
        val requiredMillis = safeDurationMinutes.toLong() * MILLIS_PER_MINUTE
        val safeStartHour = workStartHour.coerceIn(MIN_HOUR, MAX_START_HOUR)
        val safeEndHour = workEndHour.coerceIn(safeStartHour + 1, MAX_END_HOUR)

        val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
        val busyOccurrences = occurrences.filter(::isBusyOccurrence)
        val results = ArrayList<FreeTimeSlot>(minOf(maxResults, safeDays * 2))

        for (dayOffset in 0 until safeDays) {
            if (results.size >= maxResults) break

            val date = startDate.plusDays(dayOffset.toLong())
            val rawWindowStart = hourEpochMillis(date, safeStartHour, zone)
            val windowEnd = hourEpochMillis(date, safeEndHour, zone)
            val windowStart = if (date == today) {
                maxOf(rawWindowStart, ceilToQuarterHour(nowEpochMillis, zone))
            } else {
                rawWindowStart
            }

            if (windowEnd - windowStart < requiredMillis) continue

            val mergedBusy = mergeIntervals(
                clipBusyIntervals(busyOccurrences, windowStart, windowEnd)
            )
            collectGaps(
                date = date,
                windowStart = windowStart,
                windowEnd = windowEnd,
                busyIntervals = mergedBusy,
                requiredMillis = requiredMillis,
                maxResults = maxResults,
                output = results
            )
        }

        return results
    }

    private fun isBusyOccurrence(occurrence: ExpandedOccurrence): Boolean {
        if (occurrence.isAllDay || occurrence.event.isAllDay) return false
        if (occurrence.event.isTask && occurrence.event.isCompleted) return false
        return occurrence.endEpochMillis > occurrence.startEpochMillis
    }

    private fun clipBusyIntervals(
        occurrences: List<ExpandedOccurrence>,
        windowStart: Long,
        windowEnd: Long
    ): List<TimeInterval> {
        val clipped = ArrayList<TimeInterval>(occurrences.size)
        for (occurrence in occurrences) {
            val start = maxOf(occurrence.startEpochMillis, windowStart)
            val end = minOf(occurrence.endEpochMillis, windowEnd)
            if (end > start) {
                clipped.add(TimeInterval(startMillis = start, endMillis = end))
            }
        }
        return clipped
    }

    private fun mergeIntervals(intervals: List<TimeInterval>): List<TimeInterval> {
        if (intervals.size <= 1) return intervals

        val sorted = intervals.sortedWith(
            compareBy<TimeInterval> { it.startMillis }.thenBy { it.endMillis }
        )
        val merged = ArrayList<TimeInterval>(sorted.size)
        var current = sorted.first()

        for (index in 1 until sorted.size) {
            val next = sorted[index]
            if (next.startMillis <= current.endMillis) {
                current = current.copy(endMillis = maxOf(current.endMillis, next.endMillis))
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    private fun collectGaps(
        date: LocalDate,
        windowStart: Long,
        windowEnd: Long,
        busyIntervals: List<TimeInterval>,
        requiredMillis: Long,
        maxResults: Int,
        output: MutableList<FreeTimeSlot>
    ) {
        var cursor = windowStart
        for (busy in busyIntervals) {
            if (output.size >= maxResults) return
            if (busy.startMillis > cursor) {
                appendSlotIfLongEnough(
                    date = date,
                    startMillis = cursor,
                    endMillis = busy.startMillis,
                    requiredMillis = requiredMillis,
                    output = output
                )
            }
            cursor = maxOf(cursor, busy.endMillis)
        }
        if (output.size < maxResults && windowEnd > cursor) {
            appendSlotIfLongEnough(
                date = date,
                startMillis = cursor,
                endMillis = windowEnd,
                requiredMillis = requiredMillis,
                output = output
            )
        }
    }

    private fun appendSlotIfLongEnough(
        date: LocalDate,
        startMillis: Long,
        endMillis: Long,
        requiredMillis: Long,
        output: MutableList<FreeTimeSlot>
    ) {
        val gapMillis = endMillis - startMillis
        if (gapMillis < requiredMillis) return
        output.add(
            FreeTimeSlot(
                date = date,
                startEpochMillis = startMillis,
                endEpochMillis = endMillis,
                durationMinutes = (gapMillis / MILLIS_PER_MINUTE).toInt()
            )
        )
    }

    private fun hourEpochMillis(date: LocalDate, hour: Int, zone: ZoneId): Long {
        return if (hour >= MAX_END_HOUR) {
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        } else {
            date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        }
    }

    private fun ceilToQuarterHour(epochMillis: Long, zone: ZoneId): Long {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
        val truncatedMinutes = (zdt.minute / SNAP_INTERVAL_MINUTES) * SNAP_INTERVAL_MINUTES
        val floorZdt = zdt.withMinute(truncatedMinutes).withSecond(0).withNano(0)
        val floorMillis = floorZdt.toInstant().toEpochMilli()
        return if (floorMillis == epochMillis) {
            floorMillis
        } else {
            floorZdt.plusMinutes(SNAP_INTERVAL_MINUTES.toLong()).toInstant().toEpochMilli()
        }
    }
}
