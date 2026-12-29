package team.pharos.calendar.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

enum class TimeGridMode {
    DAY,
    THREE_DAY,
    WORK_WEEK,
    FULL_WEEK
}

data class PositionedTimeBlock(
    val occurrence: ExpandedOccurrence,
    val date: LocalDate,
    val startMinute: Int,
    val endMinute: Int,
    val column: Int,
    val totalColumns: Int
)

object TimeGridLayoutEngine {

    const val MINUTES_PER_DAY = 1440
    const val SNAP_INTERVAL_MINUTES = 15
    const val MIN_VISUAL_DURATION_MINUTES = 15

    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3600L
    private const val MILLIS_PER_MINUTE = 60_000L
    private const val MILLIS_PER_DAY = 86_400_000L
    private const val MAX_EPOCH_SECOND = Long.MAX_VALUE / 1_000L
    private const val MIN_EPOCH_SECOND = Long.MIN_VALUE / 1_000L

    private class RawBlock(
        val occurrence: ExpandedOccurrence,
        val startMinute: Int,
        val endMinute: Int
    )

    private val BLOCK_COMPARATOR = Comparator<RawBlock> { a, b ->
        var cmp = a.startMinute.compareTo(b.startMinute)
        if (cmp != 0) return@Comparator cmp
        cmp = b.endMinute.compareTo(a.endMinute)
        if (cmp != 0) return@Comparator cmp
        cmp = a.occurrence.event.title.compareTo(b.occurrence.event.title)
        if (cmp != 0) return@Comparator cmp
        a.occurrence.instanceKey.compareTo(b.occurrence.instanceKey)
    }

    fun visibleDates(
        anchor: LocalDate,
        mode: TimeGridMode,
        startOnMonday: Boolean
    ): List<LocalDate> = when (mode) {
        TimeGridMode.DAY -> listOf(anchor)
        TimeGridMode.THREE_DAY -> listOf(anchor, anchor.plusDays(1L), anchor.plusDays(2L))
        TimeGridMode.WORK_WEEK -> {
            val monday = if (startOnMonday) {
                weekStart(anchor, startOnMonday = true)
            } else {
                weekStart(anchor, startOnMonday = false).plusDays(1L)
            }
            buildConsecutiveDates(monday, 5)
        }
        TimeGridMode.FULL_WEEK -> {
            val start = weekStart(anchor, startOnMonday)
            buildConsecutiveDates(start, 7)
        }
    }

    fun snapMinutes(minutes: Int, step: Int = SNAP_INTERVAL_MINUTES): Int {
        val clamped = minutes.coerceIn(0, MINUTES_PER_DAY)
        if (step <= 0) return clamped
        val stepLong = step.toLong()
        val clampedLong = clamped.toLong()
        val remainder = clampedLong % stepLong
        val rounded = if (remainder * 2L >= stepLong) {
            clampedLong + (stepLong - remainder)
        } else {
            clampedLong - remainder
        }
        return rounded.coerceIn(0L, MINUTES_PER_DAY.toLong()).toInt()
    }

    fun snapEpochMillis(
        epochMillis: Long,
        zone: ZoneId,
        stepMinutes: Int = SNAP_INTERVAL_MINUTES
    ): Long {
        if (stepMinutes <= 0) return epochMillis
        return try {
            val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
            val stepSeconds = stepMinutes.toLong() * SECONDS_PER_MINUTE
            val localSeconds =
                zdt.hour.toLong() * SECONDS_PER_HOUR +
                    zdt.minute.toLong() * SECONDS_PER_MINUTE +
                    zdt.second.toLong()
            val remainder = localSeconds % stepSeconds
            val snappedSeconds = if (remainder * 2L >= stepSeconds) {
                localSeconds + (stepSeconds - remainder)
            } else {
                localSeconds - remainder
            }
            val snappedMinutes = (snappedSeconds / SECONDS_PER_MINUTE)
                .toInt()
                .coerceIn(0, MINUTES_PER_DAY)
            val targetLocalDateTime = if (snappedMinutes == MINUTES_PER_DAY) {
                zdt.toLocalDate().plusDays(1L).atStartOfDay()
            } else {
                zdt.toLocalDate().atTime(snappedMinutes / 60, snappedMinutes % 60)
            }
            safeToEpochMilli(ZonedDateTime.ofLocal(targetLocalDateTime, zone, zdt.offset).toInstant())
        } catch (_: DateTimeException) {
            epochMillis
        } catch (_: ArithmeticException) {
            epochMillis
        }
    }

    fun partitionAllDay(occurrences: List<ExpandedOccurrence>): List<ExpandedOccurrence> {
        if (occurrences.isEmpty()) return emptyList()
        var seen: HashSet<String>? = null
        var result: ArrayList<ExpandedOccurrence>? = null
        for (i in occurrences.indices) {
            val occ = occurrences[i]
            if (!occ.isAllDay) continue
            val activeSeen = seen ?: HashSet<String>(minOf(occurrences.size, 8)).also { seen = it }
            val activeResult = result ?: ArrayList<ExpandedOccurrence>(minOf(occurrences.size, 8)).also { result = it }
            if (activeSeen.add(occ.instanceKey)) {
                activeResult.add(occ)
            }
        }
        return result ?: emptyList()
    }

    fun layoutDay(
        date: LocalDate,
        occurrences: List<ExpandedOccurrence>,
        zone: ZoneId,
        minVisualMinutes: Int = MIN_VISUAL_DURATION_MINUTES
    ): List<PositionedTimeBlock> {
        if (occurrences.isEmpty()) return emptyList()

        val dayStartZdt: ZonedDateTime
        val dayEndZdt: ZonedDateTime
        val dayStartInstant: Instant
        val dayEndInstant: Instant
        val dayStartMillis: Long
        val dayEndMillis: Long
        try {
            dayStartZdt = date.atStartOfDay(zone)
            dayEndZdt = date.plusDays(1L).atStartOfDay(zone)
            dayStartInstant = dayStartZdt.toInstant()
            dayEndInstant = dayEndZdt.toInstant()
            dayStartMillis = dayStartInstant.toEpochMilli()
            dayEndMillis = dayEndInstant.toEpochMilli()
        } catch (_: DateTimeException) {
            return emptyList()
        } catch (_: ArithmeticException) {
            return emptyList()
        }

        if (dayEndMillis <= dayStartMillis) return emptyList()

        val effectiveMinVisual = minVisualMinutes.coerceIn(1, MINUTES_PER_DAY)
        val isFastLinearDay = isStandardLinearDay(
            dayStartZdt = dayStartZdt,
            dayStartInstant = dayStartInstant,
            dayEndInstant = dayEndInstant,
            dayDurationMillis = dayEndMillis - dayStartMillis,
            zone = zone
        )

        val blocks = ArrayList<RawBlock>(occurrences.size)
        for (i in occurrences.indices) {
            val occ = occurrences[i]
            if (occ.isAllDay) continue
            val raw = clipToDay(
                occurrence = occ,
                dayStartMillis = dayStartMillis,
                dayEndMillis = dayEndMillis,
                zone = zone,
                minVisualMinutes = effectiveMinVisual,
                isFastLinearDay = isFastLinearDay
            )
            if (raw != null) {
                blocks.add(raw)
            }
        }

        val blockCount = blocks.size
        if (blockCount == 0) return emptyList()
        if (blockCount == 1) {
            val only = blocks[0]
            return listOf(
                PositionedTimeBlock(
                    occurrence = only.occurrence,
                    date = date,
                    startMinute = only.startMinute,
                    endMinute = only.endMinute,
                    column = 0,
                    totalColumns = 1
                )
            )
        }

        blocks.sortWith(BLOCK_COMPARATOR)

        val result = ArrayList<PositionedTimeBlock>(blockCount)
        var clusterStart = 0
        var clusterMaxEnd = blocks[0].endMinute
        for (i in 1 until blockCount) {
            val block = blocks[i]
            if (block.startMinute >= clusterMaxEnd) {
                assignClusterSlice(date, blocks, clusterStart, i, result)
                clusterStart = i
                clusterMaxEnd = block.endMinute
            } else if (block.endMinute > clusterMaxEnd) {
                clusterMaxEnd = block.endMinute
            }
        }
        assignClusterSlice(date, blocks, clusterStart, blockCount, result)
        return result
    }

    internal fun dayLengthMinutes(date: LocalDate, zone: ZoneId): Int {
        return try {
            val startMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
            val endMillis = date.plusDays(1L).atStartOfDay(zone).toInstant().toEpochMilli()
            if (endMillis <= startMillis) {
                0
            } else {
                ((endMillis - startMillis) / MILLIS_PER_MINUTE).toInt()
            }
        } catch (_: DateTimeException) {
            MINUTES_PER_DAY
        } catch (_: ArithmeticException) {
            MINUTES_PER_DAY
        }
    }

    internal fun isDstTransitionDay(date: LocalDate, zone: ZoneId): Boolean {
        val rules = zone.rules
        if (rules.isFixedOffset) return false
        return try {
            val startZdt = date.atStartOfDay(zone)
            val endZdt = date.plusDays(1L).atStartOfDay(zone)
            val startInstant = startZdt.toInstant()
            val endInstant = endZdt.toInstant()
            val durationMillis = endInstant.toEpochMilli() - startInstant.toEpochMilli()
            !isStandardLinearDay(startZdt, startInstant, endInstant, durationMillis, zone)
        } catch (_: DateTimeException) {
            false
        } catch (_: ArithmeticException) {
            false
        }
    }

    private fun isStandardLinearDay(
        dayStartZdt: ZonedDateTime,
        dayStartInstant: Instant,
        dayEndInstant: Instant,
        dayDurationMillis: Long,
        zone: ZoneId
    ): Boolean {
        if (dayDurationMillis != MILLIS_PER_DAY) return false
        if (dayStartZdt.toLocalTime() != LocalTime.MIDNIGHT) return false
        val rules = zone.rules
        if (rules.isFixedOffset) return true
        val next = rules.nextTransition(dayStartInstant)
        return next == null || !next.instant.isBefore(dayEndInstant)
    }

    private fun buildConsecutiveDates(start: LocalDate, count: Int): List<LocalDate> {
        val out = ArrayList<LocalDate>(count)
        var current = start
        for (i in 0 until count) {
            out.add(current)
            if (i + 1 < count) {
                current = current.plusDays(1L)
            }
        }
        return out
    }

    private fun weekStart(anchor: LocalDate, startOnMonday: Boolean): LocalDate {
        val firstDay = if (startOnMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
        return anchor.with(TemporalAdjusters.previousOrSame(firstDay))
    }

    private fun clipToDay(
        occurrence: ExpandedOccurrence,
        dayStartMillis: Long,
        dayEndMillis: Long,
        zone: ZoneId,
        minVisualMinutes: Int,
        isFastLinearDay: Boolean
    ): RawBlock? {
        val occStart = occurrence.startEpochMillis
        val occEnd = occurrence.endEpochMillis

        if (occEnd <= occStart) {
            if (occStart < dayStartMillis || occStart >= dayEndMillis) return null
            val startMin = minuteOfDayFast(occStart, dayStartMillis, zone, isFastLinearDay)
                .coerceIn(0, MINUTES_PER_DAY - 1)
            val endMin = (startMin + minVisualMinutes).coerceAtMost(MINUTES_PER_DAY)
            return RawBlock(occurrence, startMin, endMin)
        }

        val clippedStart = if (occStart > dayStartMillis) occStart else dayStartMillis
        val clippedEnd = if (occEnd < dayEndMillis) occEnd else dayEndMillis
        if (clippedEnd <= clippedStart) return null

        val startMin = if (occStart < dayStartMillis) {
            0
        } else {
            minuteOfDayFast(clippedStart, dayStartMillis, zone, isFastLinearDay)
                .coerceIn(0, MINUTES_PER_DAY - 1)
        }

        val rawEndMin = if (clippedEnd >= dayEndMillis) {
            MINUTES_PER_DAY
        } else {
            val wallEnd = minuteOfDayFast(clippedEnd, dayStartMillis, zone, isFastLinearDay)
                .coerceIn(0, MINUTES_PER_DAY)
            if (wallEnd > startMin) {
                wallEnd
            } else {
                val durationMinutes = ((clippedEnd - clippedStart) / MILLIS_PER_MINUTE)
                    .toInt()
                    .coerceAtLeast(1)
                (startMin + durationMinutes).coerceAtMost(MINUTES_PER_DAY)
            }
        }

        val visualEndMin = maxOf(rawEndMin, startMin + minVisualMinutes)
            .coerceAtMost(MINUTES_PER_DAY)
        return RawBlock(occurrence, startMin, visualEndMin)
    }

    private fun minuteOfDayFast(
        epochMillis: Long,
        dayStartMillis: Long,
        zone: ZoneId,
        isFastLinearDay: Boolean
    ): Int {
        if (isFastLinearDay) {
            return ((epochMillis - dayStartMillis) / MILLIS_PER_MINUTE).toInt()
        }
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
        return zdt.hour * 60 + zdt.minute
    }

    private fun assignClusterSlice(
        date: LocalDate,
        blocks: ArrayList<RawBlock>,
        startIdx: Int,
        endIdx: Int,
        out: ArrayList<PositionedTimeBlock>
    ) {
        val count = endIdx - startIdx
        if (count <= 0) return
        if (count == 1) {
            val block = blocks[startIdx]
            out.add(
                PositionedTimeBlock(
                    occurrence = block.occurrence,
                    date = date,
                    startMinute = block.startMinute,
                    endMinute = block.endMinute,
                    column = 0,
                    totalColumns = 1
                )
            )
            return
        }

        val assignedCols = IntArray(count)
        // Min-heap of active lanes ordered by endMinute ascending: (endMinute << 32) | column.
        val busyHeap = LongArray(count)
        var busySize = 0
        // Min-heap of currently available column indices so we always pick the leftmost free lane.
        val freeCols = IntArray(count)
        var freeSize = 0
        var totalColumns = 0

        for (i in 0 until count) {
            val block = blocks[startIdx + i]
            val startMin = block.startMinute
            while (busySize > 0 && (busyHeap[0] ushr 32).toInt() <= startMin) {
                val freedCol = busyHeap[0].toInt()
                busySize--
                if (busySize > 0) {
                    siftDownLong(busyHeap, busySize, busyHeap[busySize])
                }
                siftUpInt(freeCols, freeSize, freedCol)
                freeSize++
            }

            val column = if (freeSize > 0) {
                val minCol = freeCols[0]
                freeSize--
                if (freeSize > 0) {
                    siftDownInt(freeCols, freeSize, freeCols[freeSize])
                }
                minCol
            } else {
                totalColumns++
            }

            assignedCols[i] = column
            val entry = (block.endMinute.toLong() shl 32) or (column.toLong() and 0xFFFF_FFFFL)
            siftUpLong(busyHeap, busySize, entry)
            busySize++
        }

        val safeTotalColumns = totalColumns.coerceAtLeast(1)
        for (i in 0 until count) {
            val block = blocks[startIdx + i]
            out.add(
                PositionedTimeBlock(
                    occurrence = block.occurrence,
                    date = date,
                    startMinute = block.startMinute,
                    endMinute = block.endMinute,
                    column = assignedCols[i],
                    totalColumns = safeTotalColumns
                )
            )
        }
    }

    private fun siftUpLong(heap: LongArray, index: Int, value: Long) {
        var pos = index
        while (pos > 0) {
            val parent = (pos - 1) ushr 1
            val parentVal = heap[parent]
            if (parentVal <= value) break
            heap[pos] = parentVal
            pos = parent
        }
        heap[pos] = value
    }

    private fun siftDownLong(heap: LongArray, size: Int, value: Long) {
        var pos = 0
        val half = size ushr 1
        while (pos < half) {
            var child = (pos shl 1) + 1
            var childVal = heap[child]
            val right = child + 1
            if (right < size && heap[right] < childVal) {
                child = right
                childVal = heap[right]
            }
            if (value <= childVal) break
            heap[pos] = childVal
            pos = child
        }
        heap[pos] = value
    }

    private fun siftUpInt(heap: IntArray, index: Int, value: Int) {
        var pos = index
        while (pos > 0) {
            val parent = (pos - 1) ushr 1
            val parentVal = heap[parent]
            if (parentVal <= value) break
            heap[pos] = parentVal
            pos = parent
        }
        heap[pos] = value
    }

    private fun siftDownInt(heap: IntArray, size: Int, value: Int) {
        var pos = 0
        val half = size ushr 1
        while (pos < half) {
            var child = (pos shl 1) + 1
            var childVal = heap[child]
            val right = child + 1
            if (right < size && heap[right] < childVal) {
                child = right
                childVal = heap[right]
            }
            if (value <= childVal) break
            heap[pos] = childVal
            pos = child
        }
        heap[pos] = value
    }

    private fun safeToEpochMilli(instant: Instant): Long {
        val sec = instant.epochSecond
        if (sec > MAX_EPOCH_SECOND) return Long.MAX_VALUE
        if (sec < MIN_EPOCH_SECOND) return Long.MIN_VALUE
        return try {
            instant.toEpochMilli()
        } catch (_: ArithmeticException) {
            if (sec >= 0L) Long.MAX_VALUE else Long.MIN_VALUE
        }
    }
}
