package team.pharos.messages.core

enum class SmsDirection {
    INCOMING,
    OUTGOING,
}

enum class SmsDeliveryStatus {
    NONE,
    SENDING,
    SENT,
    DELIVERED,
    FAILED,
}

enum class SmsCategory {
    ALL,
    PERSONAL,
    OTP,
    ARCHIVED,
}

enum class SpamRuleType {
    EXACT,
    PREFIX,
    KEYWORD,
}

enum class SpamRuleAction {
    BLOCK,
    ALLOW,
}

enum class SmsEncoding {
    GSM_7,
    UCS_2,
}

enum class LinkWarningFlag {
    PUNYCODE,
    IP_HOST,
    SHORTENER,
    HTTP_INSECURE,
    MIXED_SCRIPT,
    USERINFO_SPOOF,
    DANGEROUS_SCHEME,
}

/**
 * Extracted one-time verification code.
 *
 * [code] holds normalized digits only (for example `"123456"` when matched from `"123-456"`).
 * [startIndex] is inclusive and [endIndex] is exclusive within the original message body.
 */
data class OtpMatch(
    val code: String,
    val startIndex: Int,
    val endIndex: Int,
)

/**
 * SMS encoding and multipart segmentation metrics.
 *
 * [charCount] counts Unicode code points, while [unitCount] counts GSM-7 septets
 * (extended characters consume 2 septets) or UTF-16 code units for UCS-2.
 */
data class SmsSegmentInfo(
    val encoding: SmsEncoding,
    val charCount: Int,
    val unitCount: Int,
    val segments: Int,
    val remainingInSegment: Int,
)

data class InspectedLink(
    val url: String,
    val host: String,
    val flags: Set<LinkWarningFlag>,
    val isSuspicious: Boolean,
)

data class SmsThreadSummary(
    val threadId: Long,
    val address: String,
    val displayName: String? = null,
    val snippet: String = "",
    val timestampMillis: Long = 0L,
    val unreadCount: Int = 0,
    val messageCount: Int = 0,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isMuted: Boolean = false,
    val lastOtpCode: String? = null,
    val subscriptionId: Int? = null,
    val mergedThreadIds: List<Long> = emptyList(),
) {
    val allThreadIds: List<Long>
        get() = if (mergedThreadIds.isNotEmpty()) mergedThreadIds else listOf(threadId)
}

private sealed class ThreadGroupKey {
    data class Canonical(val key: String) : ThreadGroupKey()
    data class Separate(val threadId: Long, val fallbackIndex: Int) : ThreadGroupKey()
}

private val THREAD_SUMMARY_NEWEST_FIRST: Comparator<SmsThreadSummary> =
    compareByDescending<SmsThreadSummary> { it.timestampMillis }
        .thenByDescending { it.threadId }

/**
 * Merges duplicate conversation threads that resolve to the same non-blank canonical address key
 * (for example `+79991234567` and `89991234567`), returning threads ordered newest-first.
 */
fun mergeDuplicateThreads(
    threads: List<SmsThreadSummary>,
    canonicalKeyOf: (String) -> String,
): List<SmsThreadSummary> {
    if (threads.isEmpty()) return emptyList()

    val grouped = LinkedHashMap<ThreadGroupKey, MutableList<SmsThreadSummary>>(threads.size)
    threads.forEachIndexed { index, thread ->
        val key = groupKeyFor(thread, index, canonicalKeyOf)
        grouped.getOrPut(key) { ArrayList(2) }.add(thread)
    }

    return grouped.values
        .map { group -> mergeThreadGroup(group) }
        .sortedWith(THREAD_SUMMARY_NEWEST_FIRST)
}

private fun groupKeyFor(
    thread: SmsThreadSummary,
    index: Int,
    canonicalKeyOf: (String) -> String,
): ThreadGroupKey {
    val address = thread.address
    if (address.isBlank() || address.contains(',') || address.contains(';')) {
        return ThreadGroupKey.Separate(
            threadId = thread.threadId,
            fallbackIndex = if (thread.threadId > 0L) -1 else index,
        )
    }
    val canonicalKey = canonicalKeyOf(address).trim()
    if (canonicalKey.isEmpty()) {
        return ThreadGroupKey.Separate(
            threadId = thread.threadId,
            fallbackIndex = if (thread.threadId > 0L) -1 else index,
        )
    }
    return ThreadGroupKey.Canonical(canonicalKey)
}

private fun mergeThreadGroup(group: List<SmsThreadSummary>): SmsThreadSummary {
    if (group.size == 1) return group[0]

    val sortedGroup = group.sortedWith(THREAD_SUMMARY_NEWEST_FIRST)
    val newest = sortedGroup.first()
    val preferredDisplayName = sortedGroup.firstNotNullOfOrNull { thread ->
        thread.displayName?.takeIf { it.isNotBlank() }
    }
    val preferredAddress = sortedGroup
        .asSequence()
        .map { it.address }
        .filter { it.isNotBlank() }
        .maxByOrNull { it.trim().length }
        ?: newest.address
    val totalUnread = sortedGroup
        .sumOf { it.unreadCount.coerceAtLeast(0).toLong() }
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
    val totalMessages = sortedGroup
        .sumOf { it.messageCount.coerceAtLeast(0).toLong() }
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
    val mergedIds = sortedGroup
        .flatMap { it.allThreadIds }
        .filter { it > 0L }
        .distinct()

    return newest.copy(
        address = preferredAddress,
        displayName = preferredDisplayName,
        unreadCount = totalUnread,
        messageCount = totalMessages,
        isPinned = sortedGroup.any { it.isPinned },
        isArchived = sortedGroup.all { it.isArchived },
        isMuted = sortedGroup.any { it.isMuted },
        mergedThreadIds = mergedIds,
    )
}

data class MmsAttachmentItem(
    val partId: Long,
    val messageId: Long,
    val mimeType: String,
    val fileName: String,
    val sizeBytes: Long,
)

data class SmsMessageItem(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val timestampMillis: Long,
    val direction: SmsDirection,
    val deliveryStatus: SmsDeliveryStatus = SmsDeliveryStatus.NONE,
    val isRead: Boolean = true,
    val subscriptionId: Int? = null,
    val otpMatch: OtpMatch? = null,
    val inspectedLinks: List<InspectedLink> = emptyList(),
    val isMms: Boolean = false,
    val attachments: List<MmsAttachmentItem> = emptyList(),
)

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String = "",
    val number: String = "",
    val isDefault: Boolean = false,
)

data class SpamRule(
    val id: Long = 0L,
    val type: SpamRuleType,
    val pattern: String,
    val action: SpamRuleAction = SpamRuleAction.BLOCK,
    val note: String = "",
    val createdAtMillis: Long = 0L,
)

data class QuarantinedSms(
    val id: Long = 0L,
    val sender: String,
    val body: String,
    val timestampMillis: Long,
    val reason: String,
    val matchedRuleId: Long? = null,
    val subscriptionId: Int? = null,
)
