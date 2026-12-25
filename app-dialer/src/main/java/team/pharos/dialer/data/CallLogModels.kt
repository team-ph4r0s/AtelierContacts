package team.pharos.dialer.data

import team.pharos.common.PhoneNormalizer
import team.pharos.common.T9Matcher

enum class CallDirection {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,
    BLOCKED,
    VOICEMAIL,
    UNKNOWN
}

enum class CallLogFilter {
    ALL,
    MISSED,
    INCOMING,
    OUTGOING,
    RECORDED
}

data class DialerContactInfo(
    val contactId: Long,
    val displayName: String,
    val phones: List<String>,
    val organization: String = "",
    val note: String = ""
)

data class CallLogEntry(
    val id: Long,
    val number: String,
    val contactName: String,
    val contactId: Long?,
    val direction: CallDirection,
    val timestampMillis: Long,
    val durationSeconds: Long,
    val simLabel: String? = null,
    val isRead: Boolean = true,
    val hasRecording: Boolean = false,
    val recordingId: Long? = null,
    val organization: String = ""
)

data class GroupedCallLogItem(
    val key: String,
    val primary: CallLogEntry,
    val count: Int,
    val entryIds: List<Long>
)

object CallLogGrouper {
    private const val MILLIS_PER_DAY = 86_400_000L

    fun defaultDayKey(timestampMillis: Long): Long =
        Math.floorDiv(timestampMillis, MILLIS_PER_DAY)

    fun group(
        entries: List<CallLogEntry>,
        filter: CallLogFilter = CallLogFilter.ALL,
        query: String = "",
        dayKey: (Long) -> Long = ::defaultDayKey
    ): List<GroupedCallLogItem> {
        if (entries.isEmpty()) return emptyList()

        val trimmedQuery = query.trim()
        val lowercaseQuery = trimmedQuery.lowercase()
        val queryDigits = PhoneNormalizer.searchableDigits(trimmedQuery)
        val useT9 = trimmedQuery.isNotEmpty() && trimmedQuery.all { it in '0'..'9' }

        val grouped = ArrayList<GroupedCallLogItem>(entries.size)
        var currentPrimary: CallLogEntry? = null
        var currentPhoneKey = ""
        var currentDay = 0L
        var currentIds = ArrayList<Long>()

        fun flushCurrent() {
            val primary = currentPrimary ?: return
            val key = "$currentPhoneKey|${primary.direction.name}|$currentDay|${primary.id}"
            grouped.add(
                GroupedCallLogItem(
                    key = key,
                    primary = primary,
                    count = currentIds.size,
                    entryIds = currentIds.toList()
                )
            )
            currentPrimary = null
            currentIds = ArrayList()
        }

        for (entry in entries) {
            if (!matchesFilter(entry, filter)) continue
            if (trimmedQuery.isNotEmpty() && !matchesQuery(entry, lowercaseQuery, queryDigits, useT9)) {
                continue
            }

            val entryPhoneKey = phoneGroupKey(entry.number)
            val entryDay = dayKey(entry.timestampMillis)
            val primary = currentPrimary

            if (
                primary != null &&
                entryPhoneKey == currentPhoneKey &&
                entry.direction == primary.direction &&
                entryDay == currentDay
            ) {
                currentIds.add(entry.id)
            } else {
                flushCurrent()
                currentPrimary = entry
                currentPhoneKey = entryPhoneKey
                currentDay = entryDay
                currentIds.add(entry.id)
            }
        }

        flushCurrent()
        return grouped
    }

    internal fun phoneGroupKey(number: String): String {
        val trimmed = number.trim()
        if (trimmed.isEmpty()) return ""
        return PhoneNormalizer.normalize(trimmed) ?: trimmed
    }

    private fun matchesFilter(entry: CallLogEntry, filter: CallLogFilter): Boolean = when (filter) {
        CallLogFilter.ALL -> true
        CallLogFilter.MISSED ->
            entry.direction == CallDirection.MISSED || entry.direction == CallDirection.REJECTED
        CallLogFilter.INCOMING -> entry.direction == CallDirection.INCOMING
        CallLogFilter.OUTGOING -> entry.direction == CallDirection.OUTGOING
        CallLogFilter.RECORDED -> entry.hasRecording
    }

    private fun matchesQuery(
        entry: CallLogEntry,
        lowercaseQuery: String,
        queryDigits: String,
        useT9: Boolean
    ): Boolean {
        if (entry.contactName.lowercase().contains(lowercaseQuery)) return true
        if (entry.organization.lowercase().contains(lowercaseQuery)) return true
        if (entry.number.lowercase().contains(lowercaseQuery)) return true

        if (queryDigits.isNotEmpty()) {
            val numberDigits = PhoneNormalizer.searchableDigits(entry.number)
            if (numberDigits.contains(queryDigits)) return true

            if (useT9) {
                val t9 = T9Matcher.match(
                    digitQuery = queryDigits,
                    displayName = entry.contactName,
                    phones = listOf(entry.number),
                    organization = entry.organization
                )
                if (t9.matched) return true
            }
        }
        return false
    }
}
