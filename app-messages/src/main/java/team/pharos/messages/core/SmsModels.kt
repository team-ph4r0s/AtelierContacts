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
)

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
