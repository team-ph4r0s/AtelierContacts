package team.pharos.messages.ui

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.PhoneNormalizer
import team.pharos.common.runCatchingCancellable
import team.pharos.interop.ArcaInstallStatus
import team.pharos.interop.ArcaOpenResult
import team.pharos.interop.ArcaSafeOpener
import team.pharos.messages.BuildConfig
import team.pharos.messages.core.LinkSafetyInspector
import team.pharos.messages.core.MmsAttachmentItem
import team.pharos.messages.core.OtpExtractor
import team.pharos.messages.core.SimSlotInfo
import team.pharos.messages.core.SmsCategory
import team.pharos.messages.core.SmsDeliveryStatus
import team.pharos.messages.core.SmsDirection
import team.pharos.messages.core.SmsMessageItem
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.core.mergeDuplicateThreads
import team.pharos.messages.data.PharosMessagesDatabase
import team.pharos.messages.data.QuarantinedMessageEntity
import team.pharos.messages.data.RawMessageRecord
import team.pharos.messages.data.SimInfo
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.data.SpamRuleEntity
import team.pharos.messages.data.ThreadMetadataEntity
import team.pharos.messages.receiver.MessagesChangeBus
import team.pharos.messages.sandbox.GuestAttachmentInspector
import team.pharos.messages.sync.DeletedMessagesTombstones
import team.pharos.messages.sync.MessageBackupRecord
import team.pharos.messages.sync.MessagesBackupPayload
import team.pharos.messages.sync.MessagesSyncController
import team.pharos.messages.sync.SpamRuleBackupRecord
import team.pharos.messages.sync.ThreadMetaBackupRecord
import team.pharos.sync.SyncProviderType
import team.pharos.sync.model.SyncErrorCode
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncResult

class MessagesViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dao = PharosMessagesDatabase.getInstance(appContext).messagesDao()
    private val repository = SmsRepository(appContext, dao)

    val syncController = MessagesSyncController(
        context = appContext,
        loadLocalPayload = { buildLocalBackupPayload() },
        applyMergedPayload = { payload, tombstones -> applyMergedBackupPayload(payload, tombstones) },
        isOfflineBuild = BuildConfig.FLAVOR == FLAVOR_OFFLINE,
        googleDriveClientId = BuildConfig.PHAROS_GDRIVE_CLIENT_ID,
        yandexDiskClientId = BuildConfig.PHAROS_YANDEX_CLIENT_ID,
    )

    private val sendGuard = IdempotentActionGuard()
    private val transferGuard = IdempotentActionGuard()
    private val quarantineRestoreGuard = KeyedActionGuard<Long>()
    private val attachmentOpenGuard = IdempotentActionGuard()

    private val contactCacheLock = Any()
    private val observerLock = Any()
    private val contactNameCache = LinkedHashMap<String, String>()
    @Volatile
    private var metadataByAddressKey: Map<String, ThreadMetadataEntity> = emptyMap()

    private var refreshJob: Job? = null
    private var liveRefreshJob: Job? = null
    private var filterJob: Job? = null
    private var contactSuggestionsJob: Job? = null
    private var smsContentObserver: ContentObserver? = null
    private var contactsContentObserver: ContentObserver? = null
    @Volatile
    private var activeThreadIds: List<Long> = emptyList()
    private val threadsLoadGeneration = AtomicLong(0L)
    private val filterGeneration = AtomicLong(0L)
    private val contactSuggestionsGeneration = AtomicLong(0L)

    private val _uiState = MutableStateFlow(
        MessagesUiState(
            flagSecureEnabled = prefs.getBoolean(KEY_FLAG_SECURE, true),
            lockScreenRedactionEnabled = true,
            openAttachmentsOnlyInArca = repository.isOpenAttachmentsOnlyInArca(),
        )
    )
    val uiState: StateFlow<MessagesUiState> = _uiState.asStateFlow()

    init {
        observeRoomStreams()
        observeLiveChanges()
        refreshEnvironmentAndThreads()
        refreshSyncSetupState()
        refreshArcaStatus()
    }

    override fun onCleared() {
        refreshJob?.cancel()
        liveRefreshJob?.cancel()
        filterJob?.cancel()
        contactSuggestionsJob?.cancel()
        synchronized(observerLock) {
            runCatching {
                smsContentObserver?.let { appContext.contentResolver.unregisterContentObserver(it) }
            }
            runCatching {
                contactsContentObserver?.let { appContext.contentResolver.unregisterContentObserver(it) }
            }
            smsContentObserver = null
            contactsContentObserver = null
        }
        super.onCleared()
    }

    fun refreshEnvironmentAndThreads() {
        refreshJob?.cancel()
        liveRefreshJob?.cancel()
        liveRefreshJob = null
        val loadGeneration = threadsLoadGeneration.incrementAndGet()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }

            val envSnapshot = withContext(Dispatchers.IO) {
                val isDefaultSms = repository.isDefaultSmsApp()
                val hasReadSms = repository.hasReadSmsPermission()
                val hasSendSms = repository.hasSendSmsPermission()
                val hasReadContacts = repository.hasReadContactsPermission()

                if (!hasReadContacts) {
                    clearContactNameCache()
                }

                val simSlots = loadSimSlots()
                val metadataList = repository.getAllThreadMetadata()
                val metadataMap = metadataList.associateBy { it.addressKey }

                EnvironmentRefreshSnapshot(
                    isDefaultSms = isDefaultSms,
                    hasReadSms = hasReadSms,
                    hasSendSms = hasSendSms,
                    hasReadContacts = hasReadContacts,
                    simSlots = simSlots,
                    metadataMap = metadataMap,
                )
            }

            if (envSnapshot.hasReadSms || envSnapshot.hasReadContacts) {
                ensureContentObserversRegistered()
            }

            metadataByAddressKey = envSnapshot.metadataMap

            val quarantinedSnapshot = _uiState.value.quarantinedMessages
            val resolvedQuarantineNames = if (envSnapshot.hasReadContacts && quarantinedSnapshot.isNotEmpty()) {
                repository.resolveContactNamesBatch(quarantinedSnapshot.map { it.sender })
            } else {
                emptyMap()
            }

            val enrichedThreads = if (envSnapshot.hasReadSms) {
                loadEnrichedThreads(envSnapshot.metadataMap, envSnapshot.hasReadContacts)
            } else {
                emptyList()
            }

            val querySnapshot = _uiState.value
            val targetCategory = querySnapshot.selectedCategory
            val targetQuery = querySnapshot.searchQuery
            val computedFiltered = withContext(Dispatchers.Default) {
                val activeIds = enrichedThreads.mapTo(HashSet(enrichedThreads.size)) { it.threadId }
                val filtered = filterAndSortThreads(
                    threads = enrichedThreads,
                    category = targetCategory,
                    query = targetQuery,
                )
                activeIds to filtered
            }
            val activeIds = computedFiltered.first
            val filteredThreads = computedFiltered.second

            val resolvedSubId = resolveSelectedSubscriptionId(
                envSnapshot.simSlots,
                _uiState.value.selectedSubscriptionId
            )

            val activeSnapshot = _uiState.value
            val matchedActive = if (activeSnapshot.activeThreadId != null ||
                activeSnapshot.activeThreadAddress.isNotBlank()
            ) {
                findThreadSummary(
                    threadId = activeSnapshot.activeThreadId,
                    address = activeSnapshot.activeThreadAddress,
                    threads = enrichedThreads,
                )
            } else {
                null
            }

            var appliedThreads = false
            var needsRefilter = false
            _uiState.update { state ->
                appliedThreads = false
                needsRefilter = false
                val isLatestThreadsLoad = threadsLoadGeneration.get() == loadGeneration
                if (!isLatestThreadsLoad) {
                    return@update state.copy(
                        isLoading = false,
                        isDefaultSmsApp = envSnapshot.isDefaultSms,
                        hasReadSmsPermission = envSnapshot.hasReadSms,
                        hasSendSmsPermission = envSnapshot.hasSendSms,
                        hasReadContactsPermission = envSnapshot.hasReadContacts,
                        simSlots = envSnapshot.simSlots,
                        selectedSubscriptionId = resolvedSubId,
                        quarantinedSenderNames = if (envSnapshot.hasReadContacts) {
                            resolvedQuarantineNames.ifEmpty { state.quarantinedSenderNames }
                        } else {
                            emptyMap()
                        },
                    )
                }
                appliedThreads = true
                val filtersUnchanged = state.selectedCategory == targetCategory &&
                    state.searchQuery == targetQuery
                if (!filtersUnchanged) {
                    needsRefilter = true
                }
                val activeUnchanged = state.activeThreadId == activeSnapshot.activeThreadId &&
                    state.activeThreadAddress == activeSnapshot.activeThreadAddress
                val syncedActiveId = if (activeUnchanged && matchedActive != null) {
                    matchedActive.threadId
                } else {
                    state.activeThreadId
                }
                val syncedActiveDisplayName = when {
                    !envSnapshot.hasReadContacts -> null
                    activeUnchanged && matchedActive != null -> matchedActive.displayName
                    else -> state.activeThreadDisplayName
                }
                state.copy(
                    isLoading = false,
                    isDefaultSmsApp = envSnapshot.isDefaultSms,
                    hasReadSmsPermission = envSnapshot.hasReadSms,
                    hasSendSmsPermission = envSnapshot.hasSendSms,
                    hasReadContactsPermission = envSnapshot.hasReadContacts,
                    simSlots = envSnapshot.simSlots,
                    selectedSubscriptionId = resolvedSubId,
                    threads = enrichedThreads,
                    filteredThreads = if (filtersUnchanged) filteredThreads else state.filteredThreads,
                    selectedThreadIds = state.selectedThreadIds.intersect(activeIds),
                    activeThreadId = syncedActiveId,
                    activeThreadDisplayName = syncedActiveDisplayName,
                    quarantinedSenderNames = resolvedQuarantineNames,
                )
            }
            if (appliedThreads) {
                if (matchedActive != null) {
                    activeThreadIds = matchedActive.allThreadIds
                }
                if (needsRefilter) {
                    scheduleFilterAndSort(debounced = false)
                } else {
                    cancelPendingFilterAndAdvanceGeneration()
                }
            }

            val activeThreadId = _uiState.value.activeThreadId
            if (activeThreadId != null && envSnapshot.hasReadSms) {
                refreshActiveThreadMessages(activeThreadId)
            }
        }
    }

    fun selectCategory(category: SmsCategory) {
        _uiState.update { state ->
            if (state.selectedCategory == category) {
                state
            } else {
                state.copy(selectedCategory = category)
            }
        }
        scheduleFilterAndSort(debounced = false)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { state ->
            if (state.searchQuery == query) {
                state
            } else {
                state.copy(searchQuery = query)
            }
        }
        scheduleFilterAndSort(debounced = query.isNotBlank())
    }

    fun toggleThreadSelection(threadId: Long) {
        _uiState.update { state ->
            val updated = if (threadId in state.selectedThreadIds) {
                state.selectedThreadIds - threadId
            } else {
                state.selectedThreadIds + threadId
            }
            state.copy(selectedThreadIds = updated)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedThreadIds = emptySet()) }
    }

    fun pinSelectedThreads(pinned: Boolean) {
        updateSelectedThreadsMetadata(
            action = { address -> repository.setThreadPinned(address, pinned) },
            notice = if (pinned) {
                localized("Диалоги закреплены", "Conversations pinned")
            } else {
                localized("Диалоги откреплены", "Conversations unpinned")
            },
        )
    }

    fun archiveSelectedThreads(archived: Boolean) {
        updateSelectedThreadsMetadata(
            action = { address -> repository.setThreadArchived(address, archived) },
            notice = if (archived) {
                localized("Диалоги перемещены в архив", "Conversations archived")
            } else {
                localized("Диалоги возвращены из архива", "Conversations unarchived")
            },
        )
    }

    fun muteSelectedThreads(muted: Boolean) {
        updateSelectedThreadsMetadata(
            action = { address -> repository.setThreadMuted(address, muted) },
            notice = if (muted) {
                localized("Уведомления отключены", "Notifications muted")
            } else {
                localized("Уведомления включены", "Notifications unmuted")
            },
        )
    }

    fun markThreadRead(threadId: Long) {
        if (threadId <= 0L || !repository.isDefaultSmsApp()) return
        val targetIds = resolveThreadIdsFor(threadId)
        if (targetIds.isEmpty()) return
        viewModelScope.launch {
            val updated = repository.markThreadsRead(targetIds)
            if (updated > 0) {
                refreshThreadsOnly()
            }
        }
    }

    fun markSelectedRead() {
        val snapshot = _uiState.value
        val selectedIds = snapshot.selectedThreadIds
        if (selectedIds.isEmpty()) return
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(
                    noticeMessage = localized(
                        "Назначьте приложение SMS по умолчанию, чтобы отмечать прочитанными",
                        "Set as default SMS app to mark conversations as read",
                    ),
                    selectedThreadIds = emptySet(),
                )
            }
            return
        }
        val targetIds = collectAllThreadIds(selectedIds, snapshot.threads)
        viewModelScope.launch {
            val updated = repository.markThreadsRead(targetIds)
            _uiState.update {
                it.copy(
                    selectedThreadIds = emptySet(),
                    noticeMessage = if (updated > 0) {
                        localized("Отмечено как прочитанное", "Marked as read")
                    } else {
                        null
                    },
                )
            }
            refreshEnvironmentAndThreads()
        }
    }

    fun deleteSelectedThreads() {
        val snapshot = _uiState.value
        val selectedIds = snapshot.selectedThreadIds
        if (selectedIds.isEmpty()) return
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(
                    noticeMessage = localized(
                        "Назначьте приложение SMS по умолчанию, чтобы удалять диалоги",
                        "Set as default SMS app to delete conversations",
                    ),
                    selectedThreadIds = emptySet(),
                )
            }
            return
        }
        val targetIds = collectAllThreadIds(selectedIds, snapshot.threads)
        val targetIdSet = targetIds.toHashSet()
        viewModelScope.launch {
            val deletedRows = repository.deleteThreads(targetIds)
            var clearedActive = false
            _uiState.update { state ->
                val clearActive = state.activeThreadId != null &&
                    (state.activeThreadId in selectedIds || state.activeThreadId in targetIdSet)
                if (clearActive) {
                    clearedActive = true
                }
                state.copy(
                    selectedThreadIds = emptySet(),
                    activeThreadId = if (clearActive) null else state.activeThreadId,
                    activeThreadAddress = if (clearActive) "" else state.activeThreadAddress,
                    activeThreadDisplayName = if (clearActive) null else state.activeThreadDisplayName,
                    activeMessages = if (clearActive) emptyList() else state.activeMessages,
                    noticeMessage = if (deletedRows > 0) {
                        localized("Выбранные диалоги удалены", "Selected conversations deleted")
                    } else {
                        null
                    },
                )
            }
            if (clearedActive) {
                activeThreadIds = emptyList()
            }
            refreshEnvironmentAndThreads()
        }
    }

    fun openThread(threadId: Long, address: String, displayName: String? = null) {
        val cleanAddress = address.trim()
        val matchedSummary = findThreadSummary(
            threadId = threadId.takeIf { it > 0L },
            address = cleanAddress,
        )
        val resolvedPrimaryId = matchedSummary?.threadId ?: threadId.takeIf { it > 0L }
        val resolvedThreadIds = resolveThreadIdsFor(
            threadId = resolvedPrimaryId ?: threadId,
            address = cleanAddress,
        )
        val targetAddress = matchedSummary?.address?.takeIf { it.isNotBlank() }
            ?: if (cleanAddress.isNotEmpty()) {
                repository.formatDisplayAddress(cleanAddress)
            } else {
                ""
            }
        val initialDisplayName = displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: matchedSummary?.displayName?.trim()?.takeIf { it.isNotEmpty() }

        activeThreadIds = resolvedThreadIds
        _uiState.update {
            it.copy(
                activeThreadId = resolvedPrimaryId,
                activeThreadAddress = targetAddress,
                activeThreadDisplayName = initialDisplayName,
                activeMessages = emptyList(),
                activeComposerText = "",
                activeSegmentInfo = SmsSegmentCalculator.calculate(""),
                pendingSendResultThreadId = null,
            )
        }
        viewModelScope.launch {
            val resolvedName = initialDisplayName ?: if (repository.hasReadContactsPermission() && targetAddress.isNotEmpty()) {
                resolveCachedContactName(targetAddress)
            } else {
                null
            }
            val draft = if (targetAddress.isNotEmpty()) repository.getDraft(targetAddress) else null
            if (draft != null && _uiState.value.activeThreadAddress == targetAddress) {
                _uiState.update { state ->
                    val nextSubId = if (draft.simSubscriptionId >= 0 &&
                        state.simSlots.any { slot -> slot.subscriptionId == draft.simSubscriptionId }
                    ) {
                        draft.simSubscriptionId
                    } else {
                        state.selectedSubscriptionId
                    }
                    state.copy(
                        activeThreadDisplayName = resolvedName,
                        activeComposerText = draft.body,
                        activeSegmentInfo = SmsSegmentCalculator.calculate(draft.body),
                        selectedSubscriptionId = nextSubId,
                    )
                }
            } else if (_uiState.value.activeThreadAddress == targetAddress) {
                _uiState.update { it.copy(activeThreadDisplayName = resolvedName) }
            }

            val primaryId = resolvedPrimaryId ?: resolvedThreadIds.firstOrNull()
            if (primaryId != null && resolvedThreadIds.isNotEmpty() && repository.hasReadSmsPermission()) {
                refreshActiveThreadMessages(primaryId)
                if (repository.isDefaultSmsApp()) {
                    val marked = repository.markThreadsRead(resolvedThreadIds)
                    if (marked > 0) {
                        refreshThreadsOnly()
                    }
                }
            }
        }
    }

    fun closeActiveThread() {
        val address = _uiState.value.activeThreadAddress
        val body = _uiState.value.activeComposerText
        if (address.isNotBlank()) {
            saveDraft(address, body)
        }
        activeThreadIds = emptyList()
        _uiState.update {
            it.copy(
                activeThreadId = null,
                activeThreadAddress = "",
                activeThreadDisplayName = null,
                activeMessages = emptyList(),
                activeComposerText = "",
                activeSegmentInfo = SmsSegmentCalculator.calculate(""),
                pendingSendResultThreadId = null,
            )
        }
    }

    fun updateComposerText(text: String) {
        val bounded = text.take(SmsRepository.MAX_MESSAGE_BODY_LENGTH)
        val segmentInfo = SmsSegmentCalculator.calculate(bounded)
        _uiState.update {
            it.copy(
                activeComposerText = bounded,
                activeSegmentInfo = segmentInfo,
            )
        }
    }

    fun selectSim(subscriptionId: Int) {
        _uiState.update { it.copy(selectedSubscriptionId = subscriptionId) }
    }

    fun sendActiveMessage() {
        val snapshot = _uiState.value
        val recipient = snapshot.activeThreadAddress.trim()
        val body = snapshot.activeComposerText
        if (SmsRepository.parseSendRecipients(recipient).isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = localized("Укажите получателя", "Enter a recipient"))
            }
            return
        }
        if (body.isBlank()) return
        if (!SmsRepository.isValidSendBody(body)) {
            _uiState.update {
                it.copy(errorMessage = localized("Сообщение слишком длинное", "Message is too long"))
            }
            return
        }

        viewModelScope.launch {
            sendGuard.runOrSkip {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                val subId = snapshot.selectedSubscriptionId
                val sendRecipient = normalizeSendRecipient(recipient)
                val result = repository.sendSms(sendRecipient, body, subId)
                result.onSuccess {
                    repository.deleteDraft(recipient)
                    val resolvedThreadId = resolveOrFindThreadId(snapshot.activeThreadId, sendRecipient)
                    if (resolvedThreadId != null && resolvedThreadId !in activeThreadIds) {
                        activeThreadIds = (activeThreadIds + resolvedThreadId).distinct()
                    }
                    _uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            activeComposerText = "",
                            activeSegmentInfo = SmsSegmentCalculator.calculate(""),
                            activeThreadId = resolvedThreadId ?: state.activeThreadId,
                            pendingSendResultThreadId = resolvedThreadId,
                        )
                    }
                    refreshThreadsOnly()
                    val activeId = _uiState.value.activeThreadId ?: resolvedThreadId
                    if (activeId != null && repository.hasReadSmsPermission()) {
                        refreshActiveThreadMessages(activeId)
                    }
                }.onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = safeErrorMessage(
                                error = error,
                                fallback = localized("Не удалось отправить сообщение", "Failed to send message"),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun retryMessage(message: SmsMessageItem) {
        val recipient = message.address.trim().ifEmpty { _uiState.value.activeThreadAddress.trim() }
        val body = message.body
        if (SmsRepository.parseSendRecipients(recipient).isEmpty() ||
            !SmsRepository.isValidSendBody(body)
        ) {
            return
        }

        viewModelScope.launch {
            sendGuard.runOrSkip {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                val subId = message.subscriptionId ?: _uiState.value.selectedSubscriptionId
                val sendRecipient = normalizeSendRecipient(recipient)
                val result = repository.sendSms(sendRecipient, body, subId)
                result.onSuccess {
                    if (message.id > 0L && repository.isDefaultSmsApp()) {
                        repository.deleteMessage(message.id)
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            noticeMessage = localized("Сообщение отправлено повторно", "Message resent"),
                        )
                    }
                    refreshThreadsOnly()
                    val activeThreadId = _uiState.value.activeThreadId ?: message.threadId.takeIf { it > 0L }
                    if (activeThreadId != null && repository.hasReadSmsPermission()) {
                        refreshActiveThreadMessages(activeThreadId)
                    }
                }.onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = safeErrorMessage(
                                error = error,
                                fallback = localized("Не удалось повторить отправку", "Failed to retry message"),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun sendNewMessage(
        recipient: String,
        body: String,
        onSuccess: (Long?, String) -> Unit,
    ) {
        val cleanRecipient = recipient.trim()
        if (SmsRepository.parseSendRecipients(cleanRecipient).isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = localized("Укажите получателя", "Enter a recipient"))
            }
            return
        }
        if (body.isBlank()) {
            _uiState.update {
                it.copy(errorMessage = localized("Введите текст сообщения", "Enter a message"))
            }
            return
        }
        if (!SmsRepository.isValidSendBody(body)) {
            _uiState.update {
                it.copy(errorMessage = localized("Сообщение слишком длинное", "Message is too long"))
            }
            return
        }

        viewModelScope.launch {
            sendGuard.runOrSkip {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                val subId = _uiState.value.selectedSubscriptionId
                val sendRecipient = normalizeSendRecipient(cleanRecipient)
                val result = repository.sendSms(sendRecipient, body, subId)
                result.onSuccess {
                    repository.deleteDraft(cleanRecipient)
                    val loadGeneration = threadsLoadGeneration.incrementAndGet()
                    val refreshedThreads = if (repository.hasReadSmsPermission()) {
                        loadEnrichedThreads(metadataByAddressKey, repository.hasReadContactsPermission())
                    } else {
                        _uiState.value.threads
                    }
                    val matchedThreadId = withContext(Dispatchers.Default) {
                        val targetKey = SmsRepository.canonicalAddressKey(cleanRecipient)
                        refreshedThreads
                            .firstOrNull { SmsRepository.canonicalAddressKey(it.address) == targetKey }
                            ?.threadId
                    } ?: resolveOrFindThreadId(null, sendRecipient)

                    val querySnapshot = _uiState.value
                    val targetCategory = querySnapshot.selectedCategory
                    val targetQuery = querySnapshot.searchQuery
                    val computedFiltered = withContext(Dispatchers.Default) {
                        filterAndSortThreads(
                            threads = refreshedThreads,
                            category = targetCategory,
                            query = targetQuery,
                        )
                    }

                    var appliedThreads = false
                    var needsRefilter = false
                    _uiState.update { state ->
                        appliedThreads = false
                        needsRefilter = false
                        if (threadsLoadGeneration.get() != loadGeneration) {
                            return@update state.copy(
                                isBusy = false,
                                pendingSendResultThreadId = matchedThreadId,
                            )
                        }
                        appliedThreads = true
                        val filtersUnchanged = state.selectedCategory == targetCategory &&
                            state.searchQuery == targetQuery
                        if (!filtersUnchanged) {
                            needsRefilter = true
                        }
                        state.copy(
                            isBusy = false,
                            threads = refreshedThreads,
                            filteredThreads = if (filtersUnchanged) computedFiltered else state.filteredThreads,
                            pendingSendResultThreadId = matchedThreadId,
                        )
                    }
                    if (appliedThreads) {
                        if (needsRefilter) {
                            scheduleFilterAndSort(debounced = false)
                        } else {
                            cancelPendingFilterAndAdvanceGeneration()
                        }
                    }
                    onSuccess(matchedThreadId, cleanRecipient)
                }.onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = safeErrorMessage(
                                error = error,
                                fallback = localized("Не удалось отправить сообщение", "Failed to send message"),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun saveDraft(recipient: String, body: String) {
        val cleanRecipient = recipient.trim()
        if (cleanRecipient.isEmpty()) return
        val subId = _uiState.value.selectedSubscriptionId
        viewModelScope.launch {
            repository.saveDraft(cleanRecipient, body, subId)
        }
    }

    fun loadDraft(recipient: String, onLoaded: (String, Int) -> Unit) {
        val cleanRecipient = recipient.trim()
        if (cleanRecipient.isEmpty()) return
        viewModelScope.launch {
            val draft = repository.getDraft(cleanRecipient)
            if (draft != null) {
                onLoaded(draft.body, draft.simSubscriptionId)
            }
        }
    }

    fun loadContactSuggestions(query: String) {
        contactSuggestionsJob?.cancel()
        val generation = contactSuggestionsGeneration.incrementAndGet()
        if (!repository.hasReadContactsPermission()) {
            clearContactNameCache()
            _uiState.update { it.copy(contactSuggestions = emptyList()) }
            return
        }
        val cleanQuery = query.trim()
        contactSuggestionsJob = viewModelScope.launch {
            if (cleanQuery.isNotEmpty()) {
                delay(SEARCH_DEBOUNCE_MS)
            }
            val suggestions = withContext(Dispatchers.IO) {
                queryContactSuggestions(cleanQuery)
            }
            if (contactSuggestionsGeneration.get() == generation) {
                _uiState.update { it.copy(contactSuggestions = suggestions) }
            }
        }
    }

    fun setThreadPinned(address: String, pinned: Boolean) {
        viewModelScope.launch {
            repository.setThreadPinned(address, pinned).onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось обновить диалог", "Failed to update conversation"),
                        )
                    )
                }
            }
        }
    }

    fun setThreadArchived(address: String, archived: Boolean) {
        viewModelScope.launch {
            repository.setThreadArchived(address, archived).onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось обновить диалог", "Failed to update conversation"),
                        )
                    )
                }
            }
        }
    }

    fun setThreadMuted(address: String, muted: Boolean) {
        viewModelScope.launch {
            repository.setThreadMuted(address, muted).onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось обновить диалог", "Failed to update conversation"),
                        )
                    )
                }
            }
        }
    }

    fun deleteThread(threadId: Long) {
        if (threadId <= 0L) return
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(
                    noticeMessage = localized(
                        "Назначьте приложение SMS по умолчанию, чтобы удалять диалоги",
                        "Set as default SMS app to delete conversations",
                    )
                )
            }
            return
        }
        val snapshot = _uiState.value
        val mergedIds = LinkedHashSet<Long>()
        resolveThreadIdsFor(threadId = threadId, threads = snapshot.threads).filterTo(mergedIds) { it > 0L }
        if (snapshot.activeThreadId == threadId || threadId in activeThreadIds) {
            activeThreadIds.filterTo(mergedIds) { it > 0L }
        }
        val targetIds = mergedIds.toList()
        val targetIdSet = mergedIds.toSet()
        viewModelScope.launch {
            val deleted = repository.deleteThreads(targetIds)
            var clearedActive = false
            _uiState.update { state ->
                val clearActive = state.activeThreadId != null &&
                    (state.activeThreadId == threadId || state.activeThreadId in targetIdSet)
                if (clearActive) {
                    clearedActive = true
                }
                state.copy(
                    activeThreadId = if (clearActive) null else state.activeThreadId,
                    activeThreadAddress = if (clearActive) "" else state.activeThreadAddress,
                    activeThreadDisplayName = if (clearActive) null else state.activeThreadDisplayName,
                    activeMessages = if (clearActive) emptyList() else state.activeMessages,
                    selectedThreadIds = state.selectedThreadIds - targetIdSet,
                    noticeMessage = if (deleted > 0) {
                        localized("Диалог удалён", "Conversation deleted")
                    } else {
                        null
                    },
                )
            }
            if (clearedActive) {
                activeThreadIds = emptyList()
            }
            refreshThreadsOnly()
        }
    }

    fun blockSender(address: String, label: String = "") {
        val cleanAddress = address.trim()
        if (cleanAddress.isEmpty()) return
        saveSpamRule(
            pattern = cleanAddress,
            matchType = SpamRuleEntity.MATCH_TYPE_EXACT,
            action = SpamRuleEntity.ACTION_BLOCK,
            label = label.trim(),
        )
    }

    fun saveSpamRule(
        id: Long = 0L,
        uid: String? = null,
        pattern: String,
        matchType: String,
        action: String,
        label: String,
    ) {
        viewModelScope.launch {
            repository.upsertSpamRule(
                pattern = pattern,
                matchType = matchType,
                action = action,
                label = label,
                uid = uid,
                id = id,
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        noticeMessage = localized("Правило фильтра сохранено", "Filter rule saved"),
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось сохранить правило", "Failed to save filter rule"),
                        )
                    )
                }
            }
        }
    }

    fun deleteSpamRule(id: Long) {
        viewModelScope.launch {
            repository.deleteSpamRule(id).onSuccess {
                _uiState.update {
                    it.copy(
                        noticeMessage = localized("Правило удалено", "Filter rule removed"),
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось удалить правило", "Failed to remove filter rule"),
                        )
                    )
                }
            }
        }
    }

    fun restoreQuarantinedMessage(item: QuarantinedMessageEntity) {
        if (!repository.isDefaultSmsApp()) {
            _uiState.update {
                it.copy(
                    noticeMessage = localized(
                        "Назначьте приложение SMS по умолчанию, чтобы восстанавливать сообщения во входящие",
                        "Set as default SMS app to restore messages to the inbox",
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            quarantineRestoreGuard.runOrSkip(item.id) {
                val insertedUri = withContext(Dispatchers.IO) {
                    runCatchingCancellable {
                        val values = ContentValues().apply {
                            put(Telephony.Sms.ADDRESS, item.sender)
                            put(Telephony.Sms.BODY, item.body)
                            put(Telephony.Sms.DATE, item.receivedAtMillis)
                            put(Telephony.Sms.DATE_SENT, item.receivedAtMillis)
                            put(Telephony.Sms.READ, 1)
                            put(Telephony.Sms.SEEN, 1)
                            put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
                            if (item.simSubscriptionId >= 0) {
                                put(Telephony.Sms.SUBSCRIPTION_ID, item.simSubscriptionId)
                            }
                        }
                        appContext.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
                    }.getOrNull()
                }
                if (insertedUri == null) {
                    _uiState.update {
                        it.copy(
                            errorMessage = localized(
                                "Не удалось восстановить сообщение во входящие",
                                "Couldn't restore message to the inbox",
                            )
                        )
                    }
                    return@runOrSkip
                }
                repository.deleteQuarantinedMessage(item.id)
                _uiState.update {
                    it.copy(
                        noticeMessage = localized(
                            "Сообщение восстановлено во входящие",
                            "Message restored to inbox",
                        )
                    )
                }
                refreshThreadsOnly()
            }
        }
    }

    fun deleteQuarantinedMessage(id: Long) {
        viewModelScope.launch {
            repository.deleteQuarantinedMessage(id).onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось удалить сообщение", "Failed to delete message"),
                        )
                    )
                }
            }
        }
    }

    fun clearQuarantinedMessages() {
        viewModelScope.launch {
            repository.clearQuarantinedMessages().onSuccess {
                _uiState.update {
                    it.copy(
                        noticeMessage = localized("Карантин очищен", "Quarantine cleared"),
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось очистить карантин", "Failed to clear quarantine"),
                        )
                    )
                }
            }
        }
    }

    fun setFlagSecureEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_FLAG_SECURE, enabled) }
        _uiState.update { it.copy(flagSecureEnabled = enabled) }
    }

    fun setOpenAttachmentsOnlyInArca(enabled: Boolean) {
        repository.setOpenAttachmentsOnlyInArca(enabled)
        _uiState.update { it.copy(openAttachmentsOnlyInArca = enabled) }
    }

    fun refreshArcaStatus() {
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                ArcaSafeOpener.inspectArca(appContext)
            }
            _uiState.update { it.copy(arcaStatus = status) }
        }
    }

    fun openMmsAttachment(item: MmsAttachmentItem) {
        if (item.partId <= 0L) return
        viewModelScope.launch {
            attachmentOpenGuard.runOrSkip {
                if (_uiState.value.openAttachmentsOnlyInArca) {
                    openAttachmentViaArcaInternal(item)
                } else {
                    inspectAttachmentInGuestSandboxInternal(item)
                }
            }
        }
    }

    fun openMmsAttachmentInArca(item: MmsAttachmentItem) {
        if (item.partId <= 0L) return
        viewModelScope.launch {
            attachmentOpenGuard.runOrSkip {
                openAttachmentViaArcaInternal(item)
            }
        }
    }

    fun openInstallArcaInSuite() {
        val opened = ArcaSafeOpener.openInstallArcaInSuite(appContext)
        if (!opened) {
            _uiState.update {
                it.copy(
                    errorMessage = localized(
                        "Не удалось открыть страницу установки Arca",
                        "Couldn't open the Arca install page",
                    )
                )
            }
        }
    }

    fun dismissGuestReport() {
        _uiState.update { it.copy(guestInspectionReport = null, isGuestInspecting = false) }
    }

    fun dismissArcaRequiredSheet() {
        _uiState.update {
            it.copy(showArcaRequiredSheet = false, arcaUntrustedSignature = false)
        }
    }

    private suspend fun openAttachmentViaArcaInternal(item: MmsAttachmentItem) {
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        val preflightArcaStatus = withContext(Dispatchers.IO) {
            ArcaSafeOpener.inspectArca(appContext)
        }
        when (preflightArcaStatus) {
            ArcaInstallStatus.NotInstalled -> {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        arcaStatus = preflightArcaStatus,
                        showArcaRequiredSheet = true,
                        arcaUntrustedSignature = false,
                    )
                }
                return
            }
            is ArcaInstallStatus.InstalledUntrustedSignature -> {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        arcaStatus = preflightArcaStatus,
                        showArcaRequiredSheet = true,
                        arcaUntrustedSignature = true,
                    )
                }
                return
            }
            is ArcaInstallStatus.InstalledOfficial -> {
                _uiState.update { it.copy(arcaStatus = preflightArcaStatus) }
            }
        }

        val stagedFile = repository.stageMmsAttachmentForHandoff(
            partId = item.partId,
            suggestedName = item.fileName,
            mimeType = item.mimeType,
        )
        if (stagedFile == null) {
            _uiState.update {
                it.copy(
                    isBusy = false,
                    errorMessage = localized(
                        "Не удалось подготовить вложение для открытия",
                        "Couldn't prepare attachment for opening",
                    ),
                )
            }
            return
        }

        val shareUri = repository.getShareableMmsHandoffUri(stagedFile)
        if (shareUri == null) {
            runCatchingCancellable { stagedFile.delete() }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    errorMessage = localized(
                        "Не удалось создать защищённую ссылку на вложение",
                        "Couldn't create a protected attachment link",
                    ),
                )
            }
            return
        }

        val arcaResult = withContext(Dispatchers.IO) {
            ArcaSafeOpener.openInArca(
                context = appContext,
                contentUri = shareUri,
                mimeType = item.mimeType,
                displayName = item.fileName,
            )
        }

        when (arcaResult) {
            is ArcaOpenResult.Opened -> {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        guestInspectionReport = null,
                        showArcaRequiredSheet = false,
                        arcaUntrustedSignature = false,
                    )
                }
            }
            is ArcaOpenResult.ArcaNotInstalled -> {
                runCatchingCancellable { stagedFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        showArcaRequiredSheet = true,
                        arcaUntrustedSignature = false,
                    )
                }
            }
            is ArcaOpenResult.ArcaSignatureUntrusted -> {
                runCatchingCancellable { stagedFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        showArcaRequiredSheet = true,
                        arcaUntrustedSignature = true,
                    )
                }
            }
            is ArcaOpenResult.InvalidUri,
            is ArcaOpenResult.LaunchFailed -> {
                runCatchingCancellable { stagedFile.delete() }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = localized(
                            "Не удалось открыть вложение в Arca",
                            "Couldn't open attachment in Arca",
                        ),
                    )
                }
            }
        }

        withContext(Dispatchers.IO) {
            repository.sweepMmsHandoffCache()
        }
    }

    private suspend fun inspectAttachmentInGuestSandboxInternal(item: MmsAttachmentItem) {
        _uiState.update {
            it.copy(
                isGuestInspecting = true,
                guestInspectionReport = null,
                errorMessage = null,
            )
        }
        val stagedFile = repository.stageMmsAttachmentForHandoff(
            partId = item.partId,
            suggestedName = item.fileName,
            mimeType = item.mimeType,
        )
        if (stagedFile == null) {
            _uiState.update {
                it.copy(
                    isGuestInspecting = false,
                    errorMessage = localized(
                        "Не удалось подготовить вложение для проверки",
                        "Couldn't prepare attachment for inspection",
                    ),
                )
            }
            return
        }

        val report = GuestAttachmentInspector.inspect(
            context = appContext,
            stagedFile = stagedFile,
            declaredMime = item.mimeType,
            displayName = item.fileName,
        )
        _uiState.update {
            it.copy(
                isGuestInspecting = false,
                guestInspectionReport = report,
            )
        }
        withContext(Dispatchers.IO) {
            repository.sweepMmsHandoffCache()
        }
    }

    fun exportEncryptedBackup(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        val job = viewModelScope.launch {
            val executed = transferGuard.runOrSkip {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                try {
                    syncController.exportToSaf(uri, passphraseCopy)
                        .onSuccess { count ->
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    noticeMessage = localized(
                                        "Резервная копия сохранена ($count)",
                                        "Encrypted backup saved ($count)",
                                    ),
                                )
                            }
                        }
                        .onFailure { error ->
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = safeErrorMessage(
                                        error = error,
                                        fallback = localized(
                                            "Не удалось сохранить резервную копию",
                                            "Couldn't save encrypted backup",
                                        ),
                                    ),
                                )
                            }
                        }
                } finally {
                    passphraseCopy.fill('\u0000')
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun importEncryptedBackup(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        val job = viewModelScope.launch {
            val executed = transferGuard.runOrSkip {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                try {
                    syncController.importFromSaf(uri, passphraseCopy)
                        .onSuccess { count ->
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    noticeMessage = localized(
                                        "Восстановлено записей: $count",
                                        "Restored items: $count",
                                    ),
                                )
                            }
                            refreshEnvironmentAndThreads()
                        }
                        .onFailure { error ->
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = safeErrorMessage(
                                        error = error,
                                        fallback = localized(
                                            "Не удалось восстановить резервную копию",
                                            "Couldn't restore encrypted backup",
                                        ),
                                    ),
                                )
                            }
                        }
                } finally {
                    passphraseCopy.fill('\u0000')
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun syncNow(provider: SyncProviderType, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        val job = viewModelScope.launch {
            val executed = transferGuard.runOrSkip {
                _uiState.update { it.copy(isBusy = true, errorMessage = null) }
                try {
                    if (provider != SyncProviderType.PROTON_DRIVE_BRIDGE) {
                        val message = SyncErrorFormatter.format(
                            code = SyncErrorCode.CLOUD_NOT_CONFIGURED,
                            isOfflineFlavor = syncController.isOfflineFlavor(),
                        )
                        _uiState.update { it.copy(isBusy = false, errorMessage = message) }
                        refreshSyncSetupState(inlineError = message)
                        return@runOrSkip
                    }

                    val (result, itemCount) = syncController.syncWithSafBridge(passphraseCopy)
                    when (result) {
                        is SyncResult.Success -> {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    noticeMessage = localized(
                                        "Синхронизация завершена ($itemCount)",
                                        "Sync complete ($itemCount)",
                                    ),
                                )
                            }
                            refreshSyncSetupState()
                            refreshEnvironmentAndThreads()
                        }
                        is SyncResult.Skipped -> {
                            val notice = sanitizeUiMessage(
                                raw = result.reason,
                                fallback = localized("Синхронизация пропущена", "Sync skipped"),
                            )
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    noticeMessage = notice,
                                )
                            }
                            refreshSyncSetupState()
                        }
                        is SyncResult.Failure -> {
                            val formatted = SyncErrorFormatter.formatSyncMessage(
                                raw = result.message,
                                isOfflineFlavor = syncController.isOfflineFlavor(),
                            )
                            val message = sanitizeUiMessage(
                                raw = formatted,
                                fallback = localized(
                                    "Не удалось завершить синхронизацию. Попробуйте снова.",
                                    "Sync didn't finish. Please try again.",
                                ),
                            )
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    errorMessage = message,
                                )
                            }
                            refreshSyncSetupState(inlineError = message)
                        }
                    }
                } finally {
                    passphraseCopy.fill('\u0000')
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            runCatchingCancellable {
                syncController.clearAuditLog()
            }.onSuccess {
                _uiState.update {
                    it.copy(
                        noticeMessage = localized("Журнал сети очищен", "Network log cleared"),
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        errorMessage = safeErrorMessage(
                            error = error,
                            fallback = localized("Не удалось очистить журнал", "Failed to clear log"),
                        )
                    )
                }
            }
        }
    }

    fun clearNotice() {
        _uiState.update { it.copy(noticeMessage = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    // --- Internal observers & loaders ---

    private fun observeLiveChanges() {
        ensureContentObserversRegistered()
        viewModelScope.launch {
            MessagesChangeBus.changes.collect {
                scheduleLiveRefresh(clearContactCache = false)
            }
        }
    }

    private fun ensureContentObserversRegistered() {
        val canReadSms = repository.hasReadSmsPermission()
        val canReadContacts = repository.hasReadContactsPermission()
        if (!canReadSms && !canReadContacts) return

        synchronized(observerLock) {
            val resolver = appContext.contentResolver
            val handler = Handler(Looper.getMainLooper())

            if (canReadSms && smsContentObserver == null) {
                val smsObserver = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        scheduleLiveRefresh(clearContactCache = false)
                    }

                    override fun onChange(selfChange: Boolean, uri: Uri?) {
                        scheduleLiveRefresh(clearContactCache = false)
                    }
                }
                var smsRegistered = false
                runCatching {
                    resolver.registerContentObserver(Uri.parse(MMS_SMS_CONTENT_URI_STRING), true, smsObserver)
                    smsRegistered = true
                }
                runCatching {
                    resolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, smsObserver)
                    smsRegistered = true
                }
                if (smsRegistered) {
                    smsContentObserver = smsObserver
                }
            }

            if (canReadContacts && contactsContentObserver == null) {
                val contactsObserver = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        scheduleLiveRefresh(clearContactCache = true)
                    }

                    override fun onChange(selfChange: Boolean, uri: Uri?) {
                        scheduleLiveRefresh(clearContactCache = true)
                    }
                }
                runCatching {
                    resolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, contactsObserver)
                    contactsContentObserver = contactsObserver
                }
            }
        }
    }

    private fun scheduleLiveRefresh(clearContactCache: Boolean) {
        if (clearContactCache) {
            clearContactNameCache()
        }
        liveRefreshJob?.cancel()
        liveRefreshJob = viewModelScope.launch {
            delay(LIVE_REFRESH_DEBOUNCE_MS)
            if (!repository.hasReadSmsPermission()) return@launch
            refreshThreadsOnly()
            val activeId = _uiState.value.activeThreadId
            if (activeId != null) {
                refreshActiveThreadMessages(activeId)
            }
        }
    }

    private fun observeRoomStreams() {
        viewModelScope.launch {
            repository.observeSpamRules()
                .catch { emit(emptyList()) }
                .collect { rules ->
                    _uiState.update { it.copy(spamRules = rules) }
                }
        }

        viewModelScope.launch {
            repository.observeQuarantinedMessages()
                .catch { emit(emptyList()) }
                .collectLatest { quarantined ->
                    val resolvedNames = if (quarantined.isNotEmpty() && repository.hasReadContactsPermission()) {
                        repository.resolveContactNamesBatch(quarantined.map { it.sender })
                    } else {
                        emptyMap()
                    }
                    _uiState.update {
                        it.copy(
                            quarantinedMessages = quarantined,
                            quarantinedSenderNames = resolvedNames,
                        )
                    }
                }
        }

        viewModelScope.launch {
            repository.observeAllThreadMetadata()
                .catch { emit(emptyList()) }
                .collectLatest { metadataList ->
                    val newMetadataMap = withContext(Dispatchers.Default) {
                        metadataList.associateBy { it.addressKey }
                    }
                    metadataByAddressKey = newMetadataMap
                    applyMetadataUpdate(newMetadataMap)
                }
        }

        viewModelScope.launch {
            syncController.observeAuditEntries()
                .catch { emit(emptyList()) }
                .collect { entries ->
                    _uiState.update { it.copy(auditEntries = entries) }
                }
        }
    }

    private fun refreshSyncSetupState(inlineError: String? = null) {
        viewModelScope.launch {
            val setupState = runCatchingCancellable {
                syncController.buildSyncSetupUiState(
                    isBusy = _uiState.value.isBusy,
                    inlineError = inlineError,
                )
            }.getOrNull()
            if (setupState != null) {
                _uiState.update { it.copy(syncSetupState = setupState) }
            }
        }
    }

    private fun cancelPendingFilterAndAdvanceGeneration() {
        filterJob?.cancel()
        filterGeneration.incrementAndGet()
    }

    private fun scheduleFilterAndSort(debounced: Boolean) {
        filterJob?.cancel()
        val generation = filterGeneration.incrementAndGet()
        filterJob = viewModelScope.launch {
            if (debounced) {
                delay(SEARCH_DEBOUNCE_MS)
            }
            val snapshot = _uiState.value
            val computed = withContext(Dispatchers.Default) {
                filterAndSortThreads(
                    threads = snapshot.threads,
                    category = snapshot.selectedCategory,
                    query = snapshot.searchQuery,
                )
            }
            if (filterGeneration.get() != generation) return@launch
            _uiState.update { state ->
                if (filterGeneration.get() == generation &&
                    state.threads === snapshot.threads &&
                    state.selectedCategory == snapshot.selectedCategory &&
                    state.searchQuery == snapshot.searchQuery
                ) {
                    state.copy(filteredThreads = computed)
                } else {
                    state
                }
            }
        }
    }

    private suspend fun applyMetadataUpdate(metadataMap: Map<String, ThreadMetadataEntity>) {
        while (true) {
            val snapshotThreads = _uiState.value.threads
            if (snapshotThreads.isEmpty()) return
            val updatedThreads = withContext(Dispatchers.Default) {
                snapshotThreads.map { thread ->
                    val meta = metadataMap[SmsRepository.canonicalAddressKey(thread.address)]
                    thread.copy(
                        isPinned = meta?.isPinned ?: false,
                        isArchived = meta?.isArchived ?: false,
                        isMuted = meta?.isMuted ?: false,
                    )
                }
            }
            var applied = false
            _uiState.update { state ->
                if (state.threads === snapshotThreads) {
                    applied = true
                    state.copy(threads = updatedThreads)
                } else {
                    state
                }
            }
            if (applied) {
                scheduleFilterAndSort(debounced = false)
                return
            }
        }
    }

    private suspend fun refreshThreadsOnly() {
        if (!repository.hasReadSmsPermission()) return
        val loadGeneration = threadsLoadGeneration.incrementAndGet()
        val canReadContacts = repository.hasReadContactsPermission()
        val enriched = loadEnrichedThreads(metadataByAddressKey, canReadContacts)
        if (threadsLoadGeneration.get() != loadGeneration) return

        val querySnapshot = _uiState.value
        val targetCategory = querySnapshot.selectedCategory
        val targetQuery = querySnapshot.searchQuery
        val computedFiltered = withContext(Dispatchers.Default) {
            val activeIds = enriched.mapTo(HashSet(enriched.size)) { it.threadId }
            val filtered = filterAndSortThreads(
                threads = enriched,
                category = targetCategory,
                query = targetQuery,
            )
            activeIds to filtered
        }
        if (threadsLoadGeneration.get() != loadGeneration) return
        val activeIds = computedFiltered.first
        val filteredThreads = computedFiltered.second

        val activeSnapshot = _uiState.value
        val matchedActive = if (activeSnapshot.activeThreadId != null ||
            activeSnapshot.activeThreadAddress.isNotBlank()
        ) {
            findThreadSummary(
                threadId = activeSnapshot.activeThreadId,
                address = activeSnapshot.activeThreadAddress,
                threads = enriched,
            )
        } else {
            null
        }

        var applied = false
        var needsRefilter = false
        _uiState.update { state ->
            applied = false
            needsRefilter = false
            if (threadsLoadGeneration.get() != loadGeneration) {
                return@update state
            }
            applied = true
            val filtersUnchanged = state.selectedCategory == targetCategory &&
                state.searchQuery == targetQuery
            if (!filtersUnchanged) {
                needsRefilter = true
            }
            val activeUnchanged = state.activeThreadId == activeSnapshot.activeThreadId &&
                state.activeThreadAddress == activeSnapshot.activeThreadAddress
            val syncedActiveId = if (activeUnchanged && matchedActive != null) {
                matchedActive.threadId
            } else {
                state.activeThreadId
            }
            val syncedActiveDisplayName = when {
                !canReadContacts -> null
                activeUnchanged && matchedActive != null -> matchedActive.displayName
                else -> state.activeThreadDisplayName
            }
            state.copy(
                isLoading = false,
                hasReadContactsPermission = canReadContacts,
                threads = enriched,
                filteredThreads = if (filtersUnchanged) filteredThreads else state.filteredThreads,
                selectedThreadIds = state.selectedThreadIds.intersect(activeIds),
                activeThreadId = syncedActiveId,
                activeThreadDisplayName = syncedActiveDisplayName,
            )
        }
        if (!applied) return
        if (matchedActive != null) {
            activeThreadIds = matchedActive.allThreadIds
        }
        if (needsRefilter) {
            scheduleFilterAndSort(debounced = false)
        } else {
            cancelPendingFilterAndAdvanceGeneration()
        }
    }

    private suspend fun refreshActiveThreadMessages(threadId: Long) {
        val currentState = _uiState.value
        val idsToLoad = LinkedHashSet<Long>()
        if (currentState.activeThreadId == threadId || threadId in activeThreadIds) {
            activeThreadIds.filterTo(idsToLoad) { it > 0L }
        }
        resolveThreadIdsFor(
            threadId = threadId,
            address = currentState.activeThreadAddress,
            threads = currentState.threads,
        ).filterTo(idsToLoad) { it > 0L }
        if (idsToLoad.isEmpty()) return

        val orderedIds = idsToLoad.toList()
        if (currentState.activeThreadId == threadId) {
            activeThreadIds = orderedIds
        }
        val rawMessages = repository.loadMessagesForThreads(orderedIds)
        val mapped = withContext(Dispatchers.Default) {
            rawMessages.map { it.toUiItem() }
        }
        val latestActiveId = _uiState.value.activeThreadId
        if (latestActiveId == threadId || (latestActiveId != null && latestActiveId in idsToLoad)) {
            _uiState.update { it.copy(activeMessages = mapped) }
        }
    }

    private suspend fun loadEnrichedThreads(
        metadataMap: Map<String, ThreadMetadataEntity>,
        canReadContacts: Boolean,
    ): List<SmsThreadSummary> {
        val rawThreads = repository.loadThreads()
        if (rawThreads.isEmpty()) return emptyList()

        val batchNames = if (canReadContacts) {
            val resolved = repository.resolveContactNamesBatch(rawThreads.map { it.address })
            synchronized(contactCacheLock) {
                for (raw in rawThreads) {
                    val participants = SmsRepository.splitGroupAddresses(raw.address)
                    if (participants.isEmpty()) continue
                    for (participant in participants) {
                        val key = SmsRepository.canonicalAddressKey(participant)
                        if (key.isEmpty()) continue
                        val cleanName = resolved[key]?.trim().orEmpty()
                        if (cleanName.isNotEmpty()) {
                            putContactCacheLocked(key, cleanName)
                        } else {
                            contactNameCache.remove(key)
                        }
                    }
                }
            }
            resolved
        } else {
            clearContactNameCache()
            emptyMap()
        }

        return withContext(Dispatchers.Default) {
            val summaries = rawThreads.map { raw ->
                currentCoroutineContext().ensureActive()
                val key = raw.addressKey.ifBlank { SmsRepository.canonicalAddressKey(raw.address) }
                val meta = metadataMap[key]
                val formattedAddress = repository.formatDisplayAddress(raw.address)
                val displayName = if (!canReadContacts) {
                    null
                } else if (SmsRepository.isMultiRecipientAddress(raw.address)) {
                    val groupTitle = SmsRepository.formatGroupDisplayTitle(raw.address, batchNames)
                    groupTitle.takeIf { it.isNotEmpty() && !it.equals(formattedAddress, ignoreCase = true) }
                } else if (key.isNotEmpty()) {
                    batchNames[key]?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                SmsThreadSummary(
                    threadId = raw.threadId,
                    address = formattedAddress,
                    displayName = displayName,
                    snippet = raw.snippet,
                    timestampMillis = raw.timestampMillis,
                    unreadCount = raw.unreadCount,
                    messageCount = raw.messageCount,
                    isPinned = meta?.isPinned ?: false,
                    isArchived = meta?.isArchived ?: false,
                    isMuted = meta?.isMuted ?: false,
                    lastOtpCode = OtpExtractor.extractCode(raw.snippet),
                    subscriptionId = raw.simSubscriptionId.takeIf { it >= 0 },
                )
            }
            mergeDuplicateThreads(summaries, SmsRepository::canonicalAddressKey)
        }
    }

    private suspend fun resolveCachedContactName(address: String): String? {
        if (!repository.hasReadContactsPermission()) {
            clearContactNameCache()
            return null
        }
        if (SmsRepository.isMultiRecipientAddress(address)) {
            val participants = SmsRepository.splitGroupAddresses(address)
            if (participants.isEmpty()) return null
            val resolvedMap = LinkedHashMap<String, String>(participants.size)
            for (participant in participants) {
                val name = resolveCachedSingleContactName(participant) ?: continue
                val key = SmsRepository.canonicalAddressKey(participant)
                if (key.isNotEmpty()) {
                    resolvedMap[key] = name
                }
            }
            if (resolvedMap.isEmpty()) return null
            val formattedAddress = repository.formatDisplayAddress(address)
            val groupTitle = SmsRepository.formatGroupDisplayTitle(address, resolvedMap)
            return groupTitle.takeIf { it.isNotEmpty() && !it.equals(formattedAddress, ignoreCase = true) }
        }
        return resolveCachedSingleContactName(address)
    }

    private suspend fun resolveCachedSingleContactName(address: String): String? {
        val key = SmsRepository.canonicalAddressKey(address)
        if (key.isEmpty()) return null
        synchronized(contactCacheLock) {
            contactNameCache[key]?.takeIf { it.isNotBlank() }
        }?.let { cached ->
            return cached
        }
        val resolved = repository.resolveContactName(address)?.trim().orEmpty()
        synchronized(contactCacheLock) {
            if (resolved.isNotEmpty()) {
                putContactCacheLocked(key, resolved)
            } else {
                contactNameCache.remove(key)
            }
        }
        return resolved.takeIf { it.isNotEmpty() }
    }

    private fun clearContactNameCache() {
        synchronized(contactCacheLock) {
            contactNameCache.clear()
        }
    }

    private fun putContactCacheLocked(key: String, name: String) {
        if (key.isEmpty() || name.isEmpty()) return
        if (key !in contactNameCache && contactNameCache.size >= MAX_CONTACT_CACHE_SIZE) {
            val oldestKey = contactNameCache.entries.firstOrNull()?.key
            if (oldestKey != null) contactNameCache.remove(oldestKey)
        }
        contactNameCache[key] = name
    }

    private fun findThreadSummary(
        threadId: Long?,
        address: String = "",
        threads: List<SmsThreadSummary> = _uiState.value.threads,
    ): SmsThreadSummary? {
        if (threadId != null && threadId > 0L) {
            threads.firstOrNull { it.threadId == threadId || threadId in it.allThreadIds }
                ?.let { return it }
        }
        val trimmedAddress = address.trim()
        if (trimmedAddress.isNotEmpty() && !trimmedAddress.contains(',') && !trimmedAddress.contains(';')) {
            val key = SmsRepository.canonicalAddressKey(trimmedAddress)
            if (key.isNotEmpty()) {
                threads.firstOrNull { thread ->
                    !thread.address.contains(',') &&
                        !thread.address.contains(';') &&
                        SmsRepository.canonicalAddressKey(thread.address) == key
                }?.let { return it }
            }
        }
        return null
    }

    private fun resolveThreadIdsFor(
        threadId: Long,
        address: String = "",
        threads: List<SmsThreadSummary> = _uiState.value.threads,
    ): List<Long> {
        val matched = findThreadSummary(
            threadId = threadId.takeIf { it > 0L },
            address = address,
            threads = threads,
        )
        val ids = LinkedHashSet<Long>()
        matched?.allThreadIds?.filterTo(ids) { it > 0L }
        if (threadId > 0L) {
            ids.add(threadId)
        }
        return ids.toList()
    }

    private fun collectAllThreadIds(
        selectedIds: Collection<Long>,
        threads: List<SmsThreadSummary>,
    ): List<Long> {
        val ids = LinkedHashSet<Long>()
        for (threadId in selectedIds) {
            resolveThreadIdsFor(threadId = threadId, threads = threads).filterTo(ids) { it > 0L }
        }
        return ids.toList()
    }

    private fun normalizeSendRecipient(recipient: String): String {
        val trimmed = recipient.trim()
        if (trimmed.isEmpty() || trimmed.contains(',') || trimmed.contains(';')) return trimmed
        return PhoneNormalizer.canonicalDialString(trimmed).ifEmpty { trimmed }
    }

    private fun loadSimSlots(): List<SimSlotInfo> {
        val defaultSubId = runCatchingCancellable {
            SmsManager.getDefaultSmsSubscriptionId()
        }.getOrDefault(-1)
        val rawSims = repository.getActiveSimSubscriptions()
        return rawSims.mapIndexed { index, info -> info.toSlotInfo(defaultSubId, index == 0) }
    }

    private fun resolveSelectedSubscriptionId(slots: List<SimSlotInfo>, current: Int): Int {
        if (current >= 0 && slots.any { it.subscriptionId == current }) {
            return current
        }
        return slots.firstOrNull { it.isDefault }?.subscriptionId
            ?: slots.firstOrNull()?.subscriptionId
            ?: -1
    }

    private fun updateSelectedThreadsMetadata(
        action: suspend (String) -> Result<Unit>,
        notice: String,
    ) {
        val snapshot = _uiState.value
        val selectedIds = snapshot.selectedThreadIds
        if (selectedIds.isEmpty()) return
        val threads = snapshot.threads
        viewModelScope.launch {
            val addresses = withContext(Dispatchers.Default) {
                threads
                    .filter { it.threadId in selectedIds && it.address.isNotBlank() }
                    .map { it.address }
            }
            if (addresses.isEmpty()) {
                clearSelection()
                return@launch
            }
            var failures = 0
            for (address in addresses) {
                if (action(address).isFailure) failures++
            }
            _uiState.update {
                it.copy(
                    selectedThreadIds = emptySet(),
                    noticeMessage = if (failures == 0) notice else null,
                    errorMessage = if (failures > 0) {
                        localized("Не удалось обновить часть диалогов", "Failed to update some conversations")
                    } else {
                        null
                    },
                )
            }
        }
    }

    private suspend fun resolveOrFindThreadId(currentThreadId: Long?, recipient: String): Long? {
        if (currentThreadId != null && currentThreadId > 0L) return currentThreadId
        if (repository.isDefaultSmsApp()) {
            val created = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    Telephony.Threads.getOrCreateThreadId(appContext, recipient)
                }.getOrNull()
            }
            if (created != null && created > 0L) return created
        }
        val threads = _uiState.value.threads
        return withContext(Dispatchers.Default) {
            val key = SmsRepository.canonicalAddressKey(recipient)
            if (key.isEmpty()) return@withContext null
            threads
                .firstOrNull { SmsRepository.canonicalAddressKey(it.address) == key }
                ?.threadId
        }
    }

    private suspend fun queryContactSuggestions(query: String): List<MessageContactSuggestion> {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val selection: String?
        val selectionArgs: Array<String>?
        if (query.isEmpty()) {
            selection = null
            selectionArgs = null
        } else {
            val escaped = escapeLikePattern(query)
            val pattern = "%$escaped%"
            selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? ESCAPE '\\' OR " +
                "${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ? ESCAPE '\\'"
            selectionArgs = arrayOf(pattern, pattern)
        }

        val results = ArrayList<MessageContactSuggestion>(MAX_CONTACT_SUGGESTIONS)
        val seenKeys = HashSet<String>()

        runCatchingCancellable {
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (numberIdx < 0) return@use

                while (cursor.moveToNext() && results.size < MAX_CONTACT_SUGGESTIONS) {
                    currentCoroutineContext().ensureActive()
                    val number = cursor.getString(numberIdx)?.trim().orEmpty()
                    if (number.isEmpty()) continue
                    val dedupeKey = SmsRepository.canonicalAddressKey(number)
                    if (dedupeKey.isEmpty() || !seenKeys.add(dedupeKey)) continue
                    val displayName = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        cursor.getString(nameIdx)?.trim().orEmpty()
                    } else {
                        ""
                    }
                    results.add(
                        MessageContactSuggestion(
                            displayName = displayName.ifEmpty { number },
                            phoneNumber = number,
                        )
                    )
                }
            }
        }
        return results
    }

    private suspend fun buildLocalBackupPayload(): MessagesBackupPayload {
        val rules = repository.getAllSpamRules().map { rule ->
            SpamRuleBackupRecord(
                uid = rule.uid,
                pattern = rule.pattern,
                matchType = rule.matchType,
                action = rule.action,
                label = rule.label,
                createdAtMillis = rule.createdAtMillis,
            )
        }
        val threadMeta = repository.getAllThreadMetadata().map { meta ->
            ThreadMetaBackupRecord(
                addressKey = meta.addressKey,
                isPinned = meta.isPinned,
                isArchived = meta.isArchived,
                isMuted = meta.isMuted,
                updatedAtMillis = meta.updatedAtMillis,
            )
        }
        val messages = if (repository.hasReadSmsPermission()) {
            val loaded = ArrayList<MessageBackupRecord>()
            val threads = repository.loadThreads(limit = SmsRepository.DEFAULT_THREAD_LIMIT)
            for (thread in threads) {
                if (loaded.size >= MAX_BACKUP_MESSAGES) break
                val threadMessages = repository.loadMessagesForThread(thread.threadId)
                for (msg in threadMessages) {
                    if (loaded.size >= MAX_BACKUP_MESSAGES) break
                    if (msg.isMms) continue
                    val isOutgoing = msg.type != Telephony.Sms.MESSAGE_TYPE_INBOX
                    loaded.add(
                        MessageBackupRecord(
                            uid = computeMessageUid(msg.address, msg.body, msg.timestampMillis, isOutgoing),
                            address = msg.address,
                            body = msg.body,
                            timestampMillis = msg.timestampMillis,
                            isOutgoing = isOutgoing,
                            isRead = msg.isRead,
                            simSlot = msg.simSubscriptionId.coerceIn(-1, MAX_BACKUP_SIM_SLOT),
                        )
                    )
                }
            }
            loaded
        } else {
            emptyList()
        }
        return MessagesBackupPayload(
            messages = messages,
            spamRules = rules,
            threadMeta = threadMeta,
        )
    }

    private suspend fun applyMergedBackupPayload(
        payload: MessagesBackupPayload,
        tombstones: DeletedMessagesTombstones,
    ): Int {
        var applied = 0
        for (ruleUid in tombstones.spamRuleUids) {
            repository.deleteSpamRuleByUid(ruleUid)
        }
        for (addressKey in tombstones.threadAddressKeys) {
            repository.deleteThreadMetadata(addressKey)
        }

        for (rule in payload.spamRules) {
            val cleanUid = rule.uid.trim()
            if (cleanUid.isEmpty() || cleanUid in tombstones.spamRuleUids) continue
            val cleanPattern = rule.pattern.trim()
            val normalizedMatchType = SmsRepository.normalizeMatchType(rule.matchType) ?: continue
            val normalizedAction = SmsRepository.normalizeRuleAction(rule.action) ?: continue
            if (cleanPattern.isEmpty() || cleanPattern.length > MAX_BACKUP_RULE_PATTERN_LENGTH) continue
            val cleanLabel = rule.label.trim().take(MAX_BACKUP_RULE_LABEL_LENGTH)
            val saved = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val existing = dao.getSpamRuleByUid(cleanUid)
                    dao.upsertSpamRule(
                        SpamRuleEntity(
                            id = existing?.id ?: 0L,
                            uid = cleanUid,
                            pattern = cleanPattern,
                            matchType = normalizedMatchType,
                            action = normalizedAction,
                            label = cleanLabel,
                            createdAtMillis = rule.createdAtMillis.coerceAtLeast(0L),
                        )
                    )
                }
            }
            if (saved.isSuccess) applied++
        }

        for (meta in payload.threadMeta) {
            val key = SmsRepository.canonicalAddressKey(meta.addressKey)
            if (key.isEmpty() || key in tombstones.threadAddressKeys) continue
            val preservedUpdatedAt = meta.updatedAtMillis.coerceAtLeast(0L)
            val saved = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val existing = dao.getThreadMetadata(key)
                    if (existing == null || preservedUpdatedAt >= existing.updatedAtMillis) {
                        dao.upsertThreadMetadata(
                            ThreadMetadataEntity(
                                addressKey = key,
                                isPinned = meta.isPinned,
                                isArchived = meta.isArchived,
                                isMuted = meta.isMuted,
                                updatedAtMillis = preservedUpdatedAt,
                            )
                        )
                        true
                    } else {
                        false
                    }
                }
            }
            if (saved.getOrDefault(false)) applied++
        }

        if (repository.isDefaultSmsApp() && payload.messages.isNotEmpty()) {
            applied += restoreBackupMessages(payload.messages, tombstones.messageUids)
        }
        return applied
    }

    private suspend fun restoreBackupMessages(
        messages: List<MessageBackupRecord>,
        deletedUids: Set<String>,
    ): Int = withContext(Dispatchers.IO) {
        val existingUids = HashSet<String>()
        if (repository.hasReadSmsPermission()) {
            runCatchingCancellable {
                val projection = arrayOf(
                    Telephony.Sms.ADDRESS,
                    Telephony.Sms.BODY,
                    Telephony.Sms.DATE,
                    Telephony.Sms.TYPE,
                )
                appContext.contentResolver.query(
                    Telephony.Sms.CONTENT_URI,
                    projection,
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val addressIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                    val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                    val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                    val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                    while (cursor.moveToNext()) {
                        val address = if (addressIdx >= 0) cursor.getString(addressIdx).orEmpty() else ""
                        val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                        val date = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                        val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                        existingUids.add(
                            computeMessageUid(
                                address = address,
                                body = body,
                                timestampMillis = date,
                                isOutgoing = type != Telephony.Sms.MESSAGE_TYPE_INBOX,
                            )
                        )
                    }
                }
            }
        }

        val subIdBySlot = runCatchingCancellable {
            repository.getActiveSimSubscriptions()
                .associate { it.slotIndex to it.subscriptionId }
        }.getOrDefault(emptyMap())

        var inserted = 0
        for (record in messages) {
            if (record.uid in deletedUids || record.uid in existingUids) continue
            val ok = runCatchingCancellable {
                val targetUri = if (record.isOutgoing) {
                    Telephony.Sms.Sent.CONTENT_URI
                } else {
                    Telephony.Sms.Inbox.CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, record.address)
                    put(Telephony.Sms.BODY, record.body)
                    put(Telephony.Sms.DATE, record.timestampMillis)
                    put(Telephony.Sms.DATE_SENT, record.timestampMillis)
                    put(Telephony.Sms.READ, if (record.isRead) 1 else 0)
                    put(Telephony.Sms.SEEN, 1)
                    put(
                        Telephony.Sms.TYPE,
                        if (record.isOutgoing) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_INBOX,
                    )
                    val mappedSubId = if (record.simSlot >= 0) subIdBySlot[record.simSlot] else null
                    if (mappedSubId != null && mappedSubId >= 0) {
                        put(Telephony.Sms.SUBSCRIPTION_ID, mappedSubId)
                    }
                }
                appContext.contentResolver.insert(targetUri, values) != null
            }.getOrDefault(false)
            if (ok) {
                existingUids.add(record.uid)
                inserted++
            }
        }
        inserted
    }

    private fun SimInfo.toSlotInfo(defaultSubId: Int, isFallbackDefault: Boolean): SimSlotInfo =
        SimSlotInfo(
            subscriptionId = subscriptionId,
            slotIndex = slotIndex,
            displayName = displayName,
            carrierName = carrierName,
            isDefault = if (defaultSubId >= 0) subscriptionId == defaultSubId else isFallbackDefault,
        )

    private fun RawMessageRecord.toUiItem(): SmsMessageItem {
        val direction = if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
            SmsDirection.INCOMING
        } else {
            SmsDirection.OUTGOING
        }
        val deliveryStatus = when (type) {
            Telephony.Sms.MESSAGE_TYPE_FAILED -> SmsDeliveryStatus.FAILED
            Telephony.Sms.MESSAGE_TYPE_OUTBOX,
            Telephony.Sms.MESSAGE_TYPE_QUEUED -> SmsDeliveryStatus.SENDING
            Telephony.Sms.MESSAGE_TYPE_SENT -> when (status) {
                Telephony.Sms.STATUS_COMPLETE -> SmsDeliveryStatus.DELIVERED
                Telephony.Sms.STATUS_FAILED -> SmsDeliveryStatus.FAILED
                Telephony.Sms.STATUS_PENDING -> SmsDeliveryStatus.SENDING
                else -> SmsDeliveryStatus.SENT
            }
            else -> SmsDeliveryStatus.NONE
        }
        return SmsMessageItem(
            id = id,
            threadId = threadId,
            address = address,
            body = body,
            timestampMillis = timestampMillis,
            direction = direction,
            deliveryStatus = deliveryStatus,
            isRead = isRead,
            subscriptionId = simSubscriptionId.takeIf { it >= 0 },
            otpMatch = OtpExtractor.extract(body),
            inspectedLinks = LinkSafetyInspector.inspect(body),
            isMms = isMms,
            attachments = attachments,
        )
    }

    private fun safeErrorMessage(error: Throwable, fallback: String): String =
        sanitizeUiMessage(error.message, fallback)

    private fun sanitizeUiMessage(raw: String?, fallback: String): String {
        val message = raw?.trim().orEmpty()
        if (message.isEmpty() || !SyncErrorFormatter.isSafeUserMessage(message)) return fallback
        if (isRussianLocale() && message.none { it in '\u0400'..'\u04FF' || it in '\u0500'..'\u052F' }) {
            return fallback
        }
        return message
    }

    private fun isRussianLocale(): Boolean =
        Locale.getDefault().language == "ru"

    private fun localized(ru: String, en: String): String =
        if (isRussianLocale()) ru else en

    private data class EnvironmentRefreshSnapshot(
        val isDefaultSms: Boolean,
        val hasReadSms: Boolean,
        val hasSendSms: Boolean,
        val hasReadContacts: Boolean,
        val simSlots: List<SimSlotInfo>,
        val metadataMap: Map<String, ThreadMetadataEntity>,
    )

    companion object {
        private const val PREFS_NAME = "pharos_messages_prefs"
        private const val KEY_FLAG_SECURE = "pref_flag_secure"
        private const val FLAVOR_OFFLINE = "offline"
        private const val MMS_SMS_CONTENT_URI_STRING = "content://mms-sms/"
        private const val LIVE_REFRESH_DEBOUNCE_MS = 300L
        private const val SEARCH_DEBOUNCE_MS = 200L
        private const val MAX_CONTACT_SUGGESTIONS = 20
        private const val MAX_CONTACT_CACHE_SIZE = 500
        private const val MAX_BACKUP_MESSAGES = 5_000
        private const val MAX_BACKUP_SIM_SLOT = 15
        private const val MAX_BACKUP_RULE_PATTERN_LENGTH = 128
        private const val MAX_BACKUP_RULE_LABEL_LENGTH = 80

        private fun filterAndSortThreads(
            threads: List<SmsThreadSummary>,
            category: SmsCategory,
            query: String,
        ): List<SmsThreadSummary> {
            val byCategory = when (category) {
                SmsCategory.ARCHIVED -> threads.filter { it.isArchived }
                SmsCategory.ALL -> threads.filter { !it.isArchived }
                SmsCategory.OTP -> threads.filter { !it.isArchived && it.lastOtpCode != null }
                SmsCategory.PERSONAL -> threads.filter { !it.isArchived && it.lastOtpCode == null }
            }
            val normalizedQuery = query.trim().lowercase(Locale.ROOT)
            val matched = if (normalizedQuery.isEmpty()) {
                byCategory
            } else {
                val isNumericQuery = normalizedQuery.none { it.isLetter() }
                val queryDigits = if (isNumericQuery) PhoneNormalizer.searchableDigits(normalizedQuery) else ""
                val queryAltRuDigits = when {
                    queryDigits.startsWith("8") && queryDigits.length >= 2 -> "7${queryDigits.drop(1)}"
                    queryDigits.startsWith("7") && queryDigits.length >= 2 -> "8${queryDigits.drop(1)}"
                    else -> ""
                }
                val queryCanonical = if (isNumericQuery) {
                    PhoneNormalizer.canonicalComparisonKey(normalizedQuery)
                } else {
                    null
                }
                byCategory.filter { thread ->
                    thread.displayName?.lowercase(Locale.ROOT)?.contains(normalizedQuery) == true ||
                        thread.address.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                        thread.snippet.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                        thread.lastOtpCode?.contains(normalizedQuery) == true ||
                        (queryDigits.isNotEmpty() && matchesPhoneSearch(
                            address = thread.address,
                            queryDigits = queryDigits,
                            queryAltRuDigits = queryAltRuDigits,
                            queryCanonical = queryCanonical,
                        ))
                }
            }
            return matched.sortedWith(
                compareByDescending<SmsThreadSummary> { it.isPinned }
                    .thenByDescending { it.timestampMillis }
                    .thenByDescending { it.threadId }
            )
        }

        private fun matchesPhoneSearch(
            address: String,
            queryDigits: String,
            queryAltRuDigits: String,
            queryCanonical: String?,
        ): Boolean {
            val addressDigits = PhoneNormalizer.searchableDigits(address)
            if (addressDigits.isEmpty()) return false
            if (addressDigits.contains(queryDigits)) return true
            if (queryAltRuDigits.isNotEmpty() && addressDigits.contains(queryAltRuDigits)) return true
            return queryCanonical != null && SmsRepository.canonicalAddressKey(address) == queryCanonical
        }

        private fun escapeLikePattern(raw: String): String =
            raw.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")

        private fun computeMessageUid(
            address: String,
            body: String,
            timestampMillis: Long,
            isOutgoing: Boolean,
        ): String {
            val canonical = SmsRepository.canonicalAddressKey(address)
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("$timestampMillis|$isOutgoing|$canonical|$body".toByteArray(Charsets.UTF_8))
            val hex = digest.digest().take(12).joinToString("") { "%02x".format(it) }
            return "sms-$timestampMillis-$hex"
        }
    }
}
