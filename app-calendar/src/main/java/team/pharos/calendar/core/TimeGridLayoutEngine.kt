package team.pharos.calendar.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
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

    private data class RawBlock(
        val occurrence: ExpandedOccurrence,
        val startMinute: Int,
        val endMinute: Int
    )

    private val BLOCK_COMPARATOR = compareBy<RawBlock>(
        { it.startMinute },
        { -it.endMinute },
        { it.occurrence.event.title },
        { it.occurrence.instanceKey }
    )

    fun visibleDates(
        anchor: LocalDate,
        mode: TimeGridMode,
        startOnMonday: Boolean
    ): List<LocalDate> = when (mode) {
        TimeGridMode.DAY -> listOf(anchor)
        TimeGridMode.THREE_DAY -> (0L..2L).map(anchor::plusDays)
        TimeGridMode.WORK_WEEK -> {
            val monday = if (startOnMonday) {
                weekStart(anchor, startOnMonday = true)
            } else {
                weekStart(anchor, startOnMonday = false).plusDays(1)
            }
            (0L..4L).map(monday::plusDays)
        }
        TimeGridMode.FULL_WEEK -> {
            val start = weekStart(anchor, startOnMonday)
            (0L..6L).map(start::plusDays)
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
            zdt.toLocalDate().plusDays(1).atStartOfDay()
        } else {
            zdt.toLocalDate().atTime(snappedMinutes / 60, snappedMinutes % 60)
        }
        return ZonedDateTime.ofLocal(targetLocalDateTime, zone, zdt.offset)
            .toInstant()
            .toEpochMilli()
    }

    fun partitionAllDay(occurrences: List<ExpandedOccurrence>): List<ExpandedOccurrence> =
        occurrences
            .filter { it.isAllDay }
            .distinctBy { it.instanceKey }

    fun layoutDay(
        date: LocalDate,
        occurrences: List<ExpandedOccurrence>,
        zone: ZoneId,
        minVisualMinutes: Int = MIN_VISUAL_DURATION_MINUTES
    ): List<PositionedTimeBlock> {
        val effectiveMinVisual = minVisualMinutes.coerceIn(1, MINUTES_PER_DAY)
        val dayStartMillis = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMillis = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val sortedBlocks = occurrences
            .asSequence()
            .filterNot { it.isAllDay }
            .mapNotNull { occ ->
                clipToDay(occ, dayStartMillis, dayEndMillis, zone, effectiveMinVisual)
            }
            .sortedWith(BLOCK_COMPARATOR)
            .toList()

        return clusterBlocks(sortedBlocks).flatMap { cluster ->
            assignClusterColumns(date, cluster)
        }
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
        minVisualMinutes: Int
    ): RawBlock? {
        val occStart = occurrence.startEpochMillis
        val occEnd = occurrence.endEpochMillis

        if (occEnd <= occStart) {
            if (occStart < dayStartMillis || occStart >= dayEndMillis) return null
            val startMin = if (occStart <= dayStartMillis) 0 else minuteOfDay(occStart, zone)
                .coerceIn(0, MINUTES_PER_DAY - 1)
            val endMin = (startMin + minVisualMinutes).coerceAtMost(MINUTES_PER_DAY)
            return RawBlock(occurrence, startMin, endMin)
        }

        val clippedStart = maxOf(occStart, dayStartMillis)
        val clippedEnd = minOf(occEnd, dayEndMillis)
        if (clippedEnd <= clippedStart) return null

        val startMin = if (clippedStart <= dayStartMillis) {
            0
        } else {
            minuteOfDay(clippedStart, zone).coerceIn(0, MINUTES_PER_DAY - 1)
        }

        val rawEndMin = if (clippedEnd >= dayEndMillis) {
            MINUTES_PER_DAY
        } else {
            val wallEnd = minuteOfDay(clippedEnd, zone)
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

    private fun minuteOfDay(epochMillis: Long, zone: ZoneId): Int {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zone)
        return zdt.hour * 60 + zdt.minute
    }

    private fun clusterBlocks(sortedBlocks: List<RawBlock>): List<List<RawBlock>> {
        if (sortedBlocks.isEmpty()) return emptyList()
        val clusters = mutableListOf<List<RawBlock>>()
        var current = mutableListOf<RawBlock>()
        var clusterMaxEnd = -1

        for (block in sortedBlocks) {
            if (current.isNotEmpty() && block.startMinute >= clusterMaxEnd) {
                clusters.add(current.toList())
                current = mutableListOf()
                clusterMaxEnd = -1
            }
            current.add(block)
            clusterMaxEnd = maxOf(clusterMaxEnd, block.endMinute)
        }
        if (current.isNotEmpty()) {
            clusters.add(current.toList())
        }
        return clusters
    }

    private fun assignClusterColumns(
        date: LocalDate,
        cluster: List<RawBlock>
    ): List<PositionedTimeBlock> {
        val laneEnds = mutableListOf<Int>()
        val assigned = cluster.map { block ->
            val reusableLane = laneEnds.indexOfFirst { it <= block.startMinute }
            val column = if (reusableLane >= 0) {
                laneEnds[reusableLane] = block.endMinute
                reusableLane
            } else {
                laneEnds.add(block.endMinute)
                laneEnds.lastIndex
            }
            block to column
        }
        val totalColumns = laneEnds.size
        return assigned.map { (block, column) ->
            PositionedTimeBlock(
                occurrence = block.occurrence,
                date = date,
                startMinute = block.startMinute,
                endMinute = block.endMinute,
                column = column,
                totalColumns = totalColumns
            )
        }
    }
}
