package team.pharos.messages.ui

import androidx.compose.runtime.Immutable
import team.pharos.interop.ArcaInstallStatus
import team.pharos.messages.core.SimSlotInfo
import team.pharos.messages.core.SmsCategory
import team.pharos.messages.core.SmsMessageItem
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SmsSegmentInfo
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.data.QuarantinedMessageEntity
import team.pharos.messages.data.SpamRuleEntity
import team.pharos.messages.sandbox.GuestInspectionReport
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

enum class MessagesTab {
    CONVERSATIONS,
    BLOCKED,
    SETTINGS,
}

@Immutable
data class MessageContactSuggestion(
    val displayName: String,
    val phoneNumber: String,
)

@Immutable
data class MessagesUiState(
    val isLoading: Boolean = false,
    val isDefaultSmsApp: Boolean = false,
    val hasReadSmsPermission: Boolean = false,
    val hasSendSmsPermission: Boolean = false,
    val hasReadContactsPermission: Boolean = false,
    val selectedCategory: SmsCategory = SmsCategory.ALL,
    val searchQuery: String = "",
    val threads: List<SmsThreadSummary> = emptyList(),
    val filteredThreads: List<SmsThreadSummary> = emptyList(),
    val selectedThreadIds: Set<Long> = emptySet(),
    val activeThreadId: Long? = null,
    val activeThreadAddress: String = "",
    val activeThreadDisplayName: String? = null,
    val activeMessages: List<SmsMessageItem> = emptyList(),
    val activeComposerText: String = "",
    val activeSegmentInfo: SmsSegmentInfo = SmsSegmentCalculator.calculate(""),
    val simSlots: List<SimSlotInfo> = emptyList(),
    val selectedSubscriptionId: Int = -1,
    val spamRules: List<SpamRuleEntity> = emptyList(),
    val quarantinedMessages: List<QuarantinedMessageEntity> = emptyList(),
    val contactSuggestions: List<MessageContactSuggestion> = emptyList(),
    val flagSecureEnabled: Boolean = true,
    val lockScreenRedactionEnabled: Boolean = true,
    val syncSetupState: SyncSetupUiState? = null,
    val auditEntries: List<NetworkAuditEntry> = emptyList(),
    val isBusy: Boolean = false,
    val noticeMessage: String? = null,
    val errorMessage: String? = null,
    val pendingSendResultThreadId: Long? = null,
    val openAttachmentsOnlyInArca: Boolean = true,
    val arcaStatus: ArcaInstallStatus = ArcaInstallStatus.NotInstalled,
    val guestInspectionReport: GuestInspectionReport? = null,
    val isGuestInspecting: Boolean = false,
    val showArcaRequiredSheet: Boolean = false,
    val arcaUntrustedSignature: Boolean = false,
    val quarantinedSenderNames: Map<String, String> = emptyMap(),
)
