package team.pharos.dialer.data

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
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

enum class CallStatusBadgeKind {
    BLOCKED,
    SPAM
}

data class CallStatusBadge(
    val kind: CallStatusBadgeKind,
    val label: String
)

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
    private val SIMPLE_PHONE_PUNCTUATION = setOf(
        '+', '-', '(', ')', '.', '/',
        '\u00A0', '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212'
    )
    private const val TEL_URI_PREFIX = "tel:"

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

        val trimmedQuery = sanitizePhoneInput(query)
        val lowercaseQuery = trimmedQuery.lowercase(Locale.ROOT)
        val queryDigits = PhoneNormalizer.searchableDigits(trimmedQuery)
        val useT9 = trimmedQuery.isNotEmpty() && trimmedQuery.all { it in '0'..'9' }

        val grouped = ArrayList<GroupedCallLogItem>(entries.size)
        val seenKeys = HashSet<String>(entries.size)
        var currentPrimary: CallLogEntry? = null
        var currentPhoneKey = ""
        var currentDay = 0L
        var currentIds = ArrayList<Long>()

        fun flushCurrent() {
            val primary = currentPrimary ?: return
            val baseKey = "$currentPhoneKey|${primary.direction.name}|$currentDay|${primary.id}"
            val uniqueKey = if (seenKeys.add(baseKey)) {
                baseKey
            } else {
                var suffix = 1
                var candidate = "$baseKey#$suffix"
                while (!seenKeys.add(candidate)) {
                    suffix++
                    candidate = "$baseKey#$suffix"
                }
                candidate
            }
            grouped.add(
                GroupedCallLogItem(
                    key = uniqueKey,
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

            val entryPhoneKey = canonicalPhoneKey(entry.number)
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

    fun canonicalPhoneKey(number: String): String {
        val cleaned = sanitizePhoneInput(number)
        if (cleaned.isEmpty()) return ""
        val base = PhoneNormalizer.stripExtension(cleaned)
        val digits = PhoneNormalizer.searchableDigits(base)
        val canonicalRu = canonicalRuPrefixDigits(base, digits)
        val normalized = PhoneNormalizer.normalize(cleaned)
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
        return if (canonicalRu != null) "+$canonicalRu" else cleaned
    }

    fun formatDisplayPhone(number: String): String {
        val cleaned = sanitizePhoneInput(number)
        if (cleaned.isEmpty()) return ""
        return PhoneNormalizer.format(cleaned)
    }

    internal fun sanitizePhoneInput(raw: String): String {
        if (raw.isEmpty()) return ""
        val stripped = buildString(raw.length) {
            for (ch in raw) {
                if (Character.getType(ch) != Character.FORMAT.toInt()) {
                    append(ch)
                }
            }
        }.trim()
        if (stripped.isEmpty()) return ""
        if (stripped.length > TEL_URI_PREFIX.length &&
            stripped.startsWith(TEL_URI_PREFIX, ignoreCase = true)
        ) {
            val afterScheme = stripped.substring(TEL_URI_PREFIX.length).trim()
            if (afterScheme.isNotEmpty() &&
                (afterScheme[0].isDigit() || afterScheme[0] == '+' || afterScheme[0] == '*' || afterScheme[0] == '#')
            ) {
                return afterScheme
            }
        }
        return stripped
    }

    internal fun phoneGroupKey(number: String): String = canonicalPhoneKey(number)

    internal fun canonicalRuPrefixDigits(
        raw: String,
        digits: String = PhoneNormalizer.searchableDigits(PhoneNormalizer.stripExtension(sanitizePhoneInput(raw)))
    ): String? {
        val trimmed = PhoneNormalizer.stripExtension(sanitizePhoneInput(raw)).trim()
        if (!isSimplePhoneText(trimmed) || digits.length !in 2..11) return null
        val hasLeadingPlus = trimmed.startsWith('+')
        val first = digits[0]
        val second = digits[1]
        if (second in RU_NSN_FIRST_DIGITS) {
            when {
                first == '7' -> return digits
                first == '8' && !hasLeadingPlus -> return "7${digits.substring(1)}"
            }
        }
        if (
            digits.length == 10 &&
            !hasLeadingPlus &&
            first in RU_NSN_FIRST_DIGITS &&
            !digits.startsWith("810")
        ) {
            return "7$digits"
        }
        return null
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
            ch.isDigit() || ch.isWhitespace() || ch in SIMPLE_PHONE_PUNCTUATION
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
        if (entry.contactName.lowercase(Locale.ROOT).contains(lowercaseQuery)) return true
        if (entry.organization.lowercase(Locale.ROOT).contains(lowercaseQuery)) return true
        if (entry.number.lowercase(Locale.ROOT).contains(lowercaseQuery)) return true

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

object CallLogPresentation {
    private const val MAX_SIM_SLOTS = 4
    private val ZERO_BASED_SIM_REGEX = Regex(
        """(?i)^(?:sim|slot|sub(?:scription)?)(?:[\s_-]*(?:slot|id))?[\s_-]*0$"""
    )
    private val EXPLICIT_SIM_SLOT_REGEX = Regex(
        """(?i)^(?:sim|slot|sub(?:scription)?)(?:[\s_-]*(?:slot|id))?[\s_-]*([1-4])(?=$|[\s·\-:(|])"""
    )
    private val SPAM_MARKER_REGEX = Regex(
        """(?iu)(?:^|[\s:_\-/|(\[])(?:spam|scam|спам|мошенник\p{L}*)(?:$|[\s:_\-/|)\]])"""
    )
    private val BLOCKED_ENUM_MARKER_REGEX = Regex(
        """^BLOCKED(?:_[A-Z0-9]+)*(?:$|[\s:\-|])"""
    )
    private val RAW_ENUM_PREFIX_REGEX = Regex(
        """^(?:SPAM|SCAM|BLOCKED|SUSPECTED_SPAM|POTENTIAL_SPAM|SPAM_LIKELY|SCAM_LIKELY)(?:_[A-Z0-9]+)*(?:\s*[:\-|]\s*|\s*$)"""
    )
    private val STANDALONE_STATUS_LABEL_REGEX = Regex(
        """(?iu)^(?:spam|scam|blocked|suspected spam|potential spam|spam likely|scam likely|спам|возможный спам|подозрение на спам|заблокирован(?:о|ный)?)$"""
    )

    fun resolveSimSlotIndicator(
        rawSimLabel: String?,
        slotNumberByAccountId: Map<String, Int> = emptyMap()
    ): String? {
        val trimmed = rawSimLabel?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        val mappedSlot = slotNumberByAccountId[trimmed]
            ?: slotNumberByAccountId[trimmed.lowercase(Locale.ROOT)]
            ?: slotNumberByAccountId.entries
                .firstOrNull { it.key.equals(trimmed, ignoreCase = true) }
                ?.value
        if (mappedSlot != null && mappedSlot in 1..MAX_SIM_SLOTS) {
            return "SIM $mappedSlot"
        }

        if (ZERO_BASED_SIM_REGEX.matches(trimmed)) {
            return "SIM 1"
        }

        EXPLICIT_SIM_SLOT_REGEX.find(trimmed)?.let { match ->
            val slot = match.groupValues[1].toIntOrNull()
            if (slot != null && slot in 1..MAX_SIM_SLOTS) {
                return "SIM $slot"
            }
        }

        if (trimmed.length == 1 && trimmed[0] in '0'..'4') {
            val slot = if (trimmed[0] == '0') 1 else trimmed[0].digitToInt()
            return "SIM $slot"
        }

        return null
    }

    fun resolveStatusBadge(
        entry: CallLogEntry,
        isRu: Boolean
    ): CallStatusBadge? {
        if (entry.direction == CallDirection.BLOCKED) {
            return CallStatusBadge(
                kind = CallStatusBadgeKind.BLOCKED,
                label = if (isRu) "Заблокирован" else "Blocked"
            )
        }
        if (entry.contactId == null) {
            if (containsSpamMarker(entry.contactName) || containsSpamMarker(entry.organization)) {
                return CallStatusBadge(
                    kind = CallStatusBadgeKind.SPAM,
                    label = if (isRu) "Спам" else "Spam"
                )
            }
            if (startsWithBlockedEnumMarker(entry.contactName) ||
                startsWithBlockedEnumMarker(entry.organization)
            ) {
                return CallStatusBadge(
                    kind = CallStatusBadgeKind.BLOCKED,
                    label = if (isRu) "Заблокирован" else "Blocked"
                )
            }
        }
        return null
    }

    fun sanitizeCallerDisplayName(
        contactName: String,
        contactId: Long?
    ): String {
        val trimmed = contactName.trim()
        if (trimmed.isEmpty()) return ""
        if (contactId != null) return trimmed

        if (STANDALONE_STATUS_LABEL_REGEX.matches(trimmed)) {
            return ""
        }
        val stripped = RAW_ENUM_PREFIX_REGEX.replace(trimmed, "").trim()
        if (stripped.isEmpty() || STANDALONE_STATUS_LABEL_REGEX.matches(stripped)) {
            return ""
        }
        return stripped
    }

    private fun containsSpamMarker(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.isNotEmpty() && SPAM_MARKER_REGEX.containsMatchIn(trimmed)
    }

    private fun startsWithBlockedEnumMarker(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.isNotEmpty() && BLOCKED_ENUM_MARKER_REGEX.containsMatchIn(trimmed)
    }
}
