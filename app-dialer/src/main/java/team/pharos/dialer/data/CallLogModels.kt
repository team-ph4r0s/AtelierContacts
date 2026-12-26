package team.pharos.dialer.data

import java.time.Instant
import java.time.ZoneId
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
    private val RU_NSN_FIRST_DIGITS = charArrayOf('3', '4', '6', '7', '8', '9')

    fun defaultDayKey(timestampMillis: Long): Long =
        localDayKey(timestampMillis, ZoneId.systemDefault())

    fun localDayKey(timestampMillis: Long, zoneId: ZoneId): Long =
        Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalDate().toEpochDay()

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
            if (trimmedQuery.isNotEmpty() && !matchesQuery(entry, trimmedQuery, lowercaseQuery, queryDigits, useT9)) {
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
        val base = PhoneNormalizer.stripExtension(trimmed)
        val digits = PhoneNormalizer.searchableDigits(base)
        val canonicalRu = canonicalRuPrefixDigits(base, digits)
        val normalized = PhoneNormalizer.normalize(trimmed)
        if (normalized != null) {
            return if (
                canonicalRu != null &&
                !base.trimStart().startsWith('+') &&
                digits.startsWith('8') &&
                normalized == "+$digits"
            ) {
                "+$canonicalRu"
            } else {
                normalized
            }
        }
        return if (canonicalRu != null) "+$canonicalRu" else trimmed
    }

    internal fun canonicalRuPrefixDigits(
        raw: String,
        digits: String = PhoneNormalizer.searchableDigits(PhoneNormalizer.stripExtension(raw))
    ): String? {
        val trimmed = PhoneNormalizer.stripExtension(raw).trim()
        if (!isSimplePhoneText(trimmed) || digits.length !in 2..11) return null
        val hasLeadingPlus = trimmed.startsWith('+')
        val first = digits[0]
        val second = digits[1]
        if (second !in RU_NSN_FIRST_DIGITS) return null
        return when {
            first == '7' -> digits
            first == '8' && !hasLeadingPlus -> "7${digits.substring(1)}"
            else -> null
        }
    }

    internal fun matchesRuPhonePrefix(
        phone: String,
        rawQuery: String,
        queryDigits: String
    ): Boolean {
        val canonicalQuery = canonicalRuPrefixDigits(rawQuery, queryDigits) ?: return false
        val canonicalPhone = canonicalRuPrefixDigits(phone) ?: return false
        return canonicalPhone.startsWith(canonicalQuery)
    }

    private fun isSimplePhoneText(trimmed: String): Boolean {
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith('*') || trimmed.startsWith('#') || trimmed.contains('*') || trimmed.contains('#')) {
            return false
        }
        return trimmed.all { ch ->
            ch.isDigit() || ch.isWhitespace() || ch == '+' || ch == '-' ||
                ch == '(' || ch == ')' || ch == '.' || ch == '\u00A0'
        }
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
        trimmedQuery: String,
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
            if (matchesRuPhonePrefix(entry.number, trimmedQuery, queryDigits)) return true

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
