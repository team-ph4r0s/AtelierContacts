package team.pharos.dialer.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.dialer.R
import team.pharos.dialer.data.BlocklistCodec
import team.pharos.dialer.data.BlocklistRuleEntity
import team.pharos.dialer.data.CallDirection
import team.pharos.dialer.data.CallLogEntry
import team.pharos.dialer.data.CallLogFilter
import team.pharos.dialer.data.CallLogGrouper
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.data.DialerBackupPayload
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.data.DialerRepository
import team.pharos.dialer.data.DialerSyncController
import team.pharos.dialer.data.GroupedCallLogItem
import team.pharos.dialer.data.PharosDialerDatabase
import team.pharos.dialer.data.RecordingRuleEntity
import team.pharos.dialer.data.SpeedDialEntity
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.EncryptedRecordingStore
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule
import team.pharos.dialer.telecom.BlocklistMatcher
import team.pharos.dialer.telecom.DefaultDialerHelper
import team.pharos.dialer.telecom.PharosCallScreeningService
import team.pharos.dialer.telecom.SimAccountInfo
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

internal const val DIALER_OBSERVER_DEBOUNCE_MS: Long = 300L

internal fun shouldApplyDialerSnapshot(
    requestGeneration: Long,
    latestGeneration: Long
): Boolean = requestGeneration > 0L && requestGeneration == latestGeneration

internal fun shouldRegisterDialerObserver(
    hasPermission: Boolean,
    isAlreadyRegistered: Boolean,
    isCleared: Boolean = false
): Boolean = hasPermission && !isAlreadyRegistered && !isCleared

class DialerViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val dao = PharosDialerDatabase.getInstance(appContext).dialerDao()
    private val prefs = appContext.getSharedPreferences(
        PharosCallScreeningService.PREFS_NAME,
        Context.MODE_PRIVATE
    )
    private val repository = DialerRepository(appContext.contentResolver, dao, prefs)
    private val recordingManager = CallRecordingManager.getInstance(application)
    private val recordingStore = EncryptedRecordingStore(application)
    val syncController = DialerSyncController(application)
    private val supportPrefs = appContext.getSharedPreferences(
        SUPPORT_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val placeCallGuard = IdempotentActionGuard()
    private val lastCallLaunchedAtNs = AtomicLong(0L)
    private val blocklistMutationGuard = KeyedActionGuard<String>()
    private val deleteCallLogGuard = KeyedActionGuard<String>()
    private val clearRejectedGuard = IdempotentActionGuard()
    private val toggleRecordingStarGuard = KeyedActionGuard<Long>()
    private val syncGuard = IdempotentActionGuard()
    private val recordingConfigGuard = IdempotentActionGuard()
    private val purgeExpiredGuard = IdempotentActionGuard()
    private val pendingPurgeAfterCurrent = AtomicBoolean(false)
    private val recordingRuleGuard = KeyedActionGuard<String>()
    private val callLogUpdateGeneration = AtomicLong(0L)
    private val loadGeneration = AtomicLong(0L)
    private val observerLock = Any()

    @Volatile
    private var isCleared = false
    @Volatile
    private var callLogContentObserver: ContentObserver? = null
    @Volatile
    private var contactsContentObserver: ContentObserver? = null
    private var observerDebounceJob: Job? = null

    private val _uiState = MutableStateFlow(
        DialerUiState(
            selectedSimIndex = repository.getSelectedSimIndex(),
            hasContactsPermission = hasPermission(Manifest.permission.READ_CONTACTS),
            hasCallLogPermission = hasPermission(Manifest.permission.READ_CALL_LOG)
        )
    )
    val uiState: StateFlow<DialerUiState> = _uiState.asStateFlow()

    private val _blocklistRules = MutableStateFlow<List<BlocklistRuleEntity>>(emptyList())
    val blocklistRules: StateFlow<List<BlocklistRuleEntity>> = _blocklistRules.asStateFlow()

    private val _recordingRules = MutableStateFlow<List<RecordingRuleEntity>>(emptyList())
    val recordingRules: StateFlow<List<RecordingRuleEntity>> = _recordingRules.asStateFlow()

    private val _blockHiddenNumbers = MutableStateFlow(
        prefs.getBoolean(PharosCallScreeningService.KEY_BLOCK_HIDDEN_NUMBERS, false)
    )
    val blockHiddenNumbers: StateFlow<Boolean> = _blockHiddenNumbers.asStateFlow()

    private val _recordings = MutableStateFlow<List<CallRecordingEntity>>(emptyList())
    val recordings: StateFlow<List<CallRecordingEntity>> = _recordings.asStateFlow()

    val recordingConfig: StateFlow<RecordingConfig> = recordingManager.config

    private val _auditEntries = MutableStateFlow<List<NetworkAuditEntry>>(emptyList())
    val auditEntries: StateFlow<List<NetworkAuditEntry>> = _auditEntries.asStateFlow()

    private val _syncSetupState = MutableStateFlow(SyncSetupUiState())
    val syncSetupState: StateFlow<SyncSetupUiState> = _syncSetupState.asStateFlow()

    private val _showSupportBanner = MutableStateFlow(false)
    val showSupportBanner: StateFlow<Boolean> = _showSupportBanner.asStateFlow()

    @Volatile
    private var latestRecordings: List<CallRecordingEntity> = emptyList()
    @Volatile
    private var sessionPassphraseConfigured: Boolean = false
    private var refreshJob: Job? = null
    private var t9Job: Job? = null
    private var callLogGroupJob: Job? = null
    private var recordingsReloadJob: Job? = null
    private var purgeExpiredJob: Job? = null

    init {
        recordLaunchAndEvaluateSupportBanner()
        observeSpeedDials()
        observeRecordings()
        observeBlocklistRules()
        observeRecordingRules()
        observeAuditEntries()
        refreshSyncSetupState()
        ensureObserversRegistered()
        refreshAll()
    }

    override fun onCleared() {
        isCleared = true
        loadGeneration.incrementAndGet()
        cancelPendingObserverRefresh()
        refreshJob?.cancel()
        refreshJob = null
        t9Job?.cancel()
        t9Job = null
        callLogGroupJob?.cancel()
        callLogGroupJob = null
        recordingsReloadJob?.cancel()
        recordingsReloadJob = null
        purgeExpiredJob?.cancel()
        purgeExpiredJob = null
        unregisterCallLogObserver()
        unregisterContactsObserver()
        super.onCleared()
    }

    fun ensureObserversRegistered() {
        if (isCleared) return
        val hasCallLog = hasPermission(Manifest.permission.READ_CALL_LOG)
        val hasContacts = hasPermission(Manifest.permission.READ_CONTACTS)

        if (!hasCallLog && callLogContentObserver != null) {
            unregisterCallLogObserver()
        }
        if (!hasContacts && contactsContentObserver != null) {
            unregisterContactsObserver()
        }
        if (!hasCallLog && !hasContacts) {
            cancelPendingObserverRefresh()
            return
        }

        val needsCallLog = shouldRegisterDialerObserver(
            hasPermission = hasCallLog,
            isAlreadyRegistered = callLogContentObserver != null,
            isCleared = isCleared
        )
        val needsContacts = shouldRegisterDialerObserver(
            hasPermission = hasContacts,
            isAlreadyRegistered = contactsContentObserver != null,
            isCleared = isCleared
        )
        if (!needsCallLog && !needsContacts) {
            return
        }

        synchronized(observerLock) {
            if (isCleared) return
            val resolver = appContext.contentResolver
            val handler = Handler(Looper.getMainLooper())

            val liveHasCallLog = hasPermission(Manifest.permission.READ_CALL_LOG)
            if (!liveHasCallLog) {
                unregisterCallLogObserverLocked()
            } else if (shouldRegisterDialerObserver(
                    hasPermission = true,
                    isAlreadyRegistered = callLogContentObserver != null,
                    isCleared = isCleared
                )
            ) {
                val observer = createContentObserver(handler)
                try {
                    resolver.registerContentObserver(
                        CallLog.Calls.CONTENT_URI,
                        true,
                        observer
                    )
                    callLogContentObserver = observer
                } catch (_: SecurityException) {
                    callLogContentObserver = null
                }
            }

            val liveHasContacts = hasPermission(Manifest.permission.READ_CONTACTS)
            if (!liveHasContacts) {
                unregisterContactsObserverLocked()
            } else if (shouldRegisterDialerObserver(
                    hasPermission = true,
                    isAlreadyRegistered = contactsContentObserver != null,
                    isCleared = isCleared
                )
            ) {
                val observer = createContentObserver(handler)
                try {
                    resolver.registerContentObserver(
                        ContactsContract.Contacts.CONTENT_URI,
                        true,
                        observer
                    )
                    contactsContentObserver = observer
                } catch (_: SecurityException) {
                    contactsContentObserver = null
                }
            }

            if (!liveHasCallLog && !liveHasContacts) {
                cancelPendingObserverRefreshLocked()
            }
        }
    }

    fun selectTab(tab: PharosDialerTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun setRecordingsFilterPhone(phone: String?) {
        val normalized = phone?.trim()?.takeIf { it.isNotEmpty() }
        _uiState.update { it.copy(recordingsFilterPhone = normalized) }
    }

    fun clearRecordingsFilterPhone() {
        _uiState.update { it.copy(recordingsFilterPhone = null) }
    }

    fun updatePermissions(hasContacts: Boolean, hasCallLog: Boolean) {
        val current = _uiState.value
        val changed = current.hasContactsPermission != hasContacts ||
            current.hasCallLogPermission != hasCallLog
        _uiState.update {
            it.copy(
                hasContactsPermission = hasContacts,
                hasCallLogPermission = hasCallLog
            )
        }
        ensureObserversRegistered()
        if (changed) {
            refreshAll()
        }
    }

    fun refreshAll() {
        cancelPendingObserverRefresh()
        launchDialerLoad(showLoadingIndicator = true)
    }

    private fun createContentObserver(handler: Handler): ContentObserver =
        object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                scheduleObserverRefresh()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                scheduleObserverRefresh()
            }
        }

    private fun scheduleObserverRefresh() {
        if (isCleared) return
        synchronized(observerLock) {
            if (isCleared) return
            observerDebounceJob?.cancel()
            observerDebounceJob = viewModelScope.launch {
                delay(DIALER_OBSERVER_DEBOUNCE_MS)
                if (isCleared) return@launch
                val hasCallLog = hasPermission(Manifest.permission.READ_CALL_LOG)
                val hasContacts = hasPermission(Manifest.permission.READ_CONTACTS)
                if (!hasCallLog) {
                    unregisterCallLogObserver()
                }
                if (!hasContacts) {
                    unregisterContactsObserver()
                }
                if (!hasCallLog && !hasContacts) {
                    return@launch
                }
                launchDialerLoad(showLoadingIndicator = false)
            }
        }
    }

    private fun cancelPendingObserverRefresh() {
        synchronized(observerLock) {
            cancelPendingObserverRefreshLocked()
        }
    }

    private fun cancelPendingObserverRefreshLocked() {
        observerDebounceJob?.cancel()
        observerDebounceJob = null
    }

    private fun unregisterCallLogObserver() {
        synchronized(observerLock) {
            unregisterCallLogObserverLocked()
        }
    }

    private fun unregisterContactsObserver() {
        synchronized(observerLock) {
            unregisterContactsObserverLocked()
        }
    }

    private fun unregisterCallLogObserverLocked() {
        val observer = callLogContentObserver ?: return
        callLogContentObserver = null
        runCatching {
            appContext.contentResolver.unregisterContentObserver(observer)
        }
    }

    private fun unregisterContactsObserverLocked() {
        val observer = contactsContentObserver ?: return
        contactsContentObserver = null
        runCatching {
            appContext.contentResolver.unregisterContentObserver(observer)
        }
    }

    private fun launchDialerLoad(showLoadingIndicator: Boolean) {
        if (isCleared) return
        val requestGeneration = loadGeneration.incrementAndGet()
        recordingsReloadJob?.cancel()
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (showLoadingIndicator) {
                _uiState.update { state ->
                    if (!shouldApplyDialerSnapshot(requestGeneration, loadGeneration.get())) {
                        state
                    } else {
                        state.copy(isLoading = true)
                    }
                }
            }

            val hasContacts = hasPermission(Manifest.permission.READ_CONTACTS)
            val hasCallLog = hasPermission(Manifest.permission.READ_CALL_LOG)
            val isDefault = withContext(Dispatchers.Default) {
                DefaultDialerHelper.isDefaultDialer(appContext)
            }
            val simAccounts = withContext(Dispatchers.Default) {
                DefaultDialerHelper.listSimAccounts(appContext)
            }
            val contacts = if (hasContacts) {
                repository.loadContactsForDialer()
            } else {
                emptyList()
            }
            val callLog = if (hasCallLog) {
                repository.loadCallLog(recordedNumbersOrTimes = latestRecordings)
            } else {
                emptyList()
            }

            if (isCleared || !isActive ||
                !shouldApplyDialerSnapshot(requestGeneration, loadGeneration.get())
            ) {
                return@launch
            }

            ensureObserversRegistered()

            val latestState = _uiState.value
            val latestInput = latestState.dialInput
            val latestFilter = latestState.callLogFilter
            val latestQuery = latestState.callLogQuery
            val (grouped, missedCount, rejectedCount, t9Matches) = withContext(Dispatchers.Default) {
                Quadruple(
                    groupCallLogWithLocalZone(
                        entries = callLog,
                        filter = latestFilter,
                        query = latestQuery
                    ),
                    countUnreadMissed(callLog),
                    countUnreadRejected(callLog),
                    if (latestInput.isBlank()) {
                        emptyList()
                    } else {
                        DialerT9Engine.matchContacts(latestInput, contacts)
                    }
                )
            }

            if (isCleared || !isActive ||
                !shouldApplyDialerSnapshot(requestGeneration, loadGeneration.get())
            ) {
                return@launch
            }

            var applied = false
            var needsRegroup = false
            var needsT9 = false
            var latestDialInputAfterUpdate = ""
            _uiState.update { state ->
                applied = false
                if (isCleared || !shouldApplyDialerSnapshot(requestGeneration, loadGeneration.get())) {
                    return@update state
                }
                applied = true
                val regroup = state.callLogFilter != latestFilter ||
                    state.callLogQuery != latestQuery
                val recomputeT9 = state.dialInput != latestInput
                needsRegroup = regroup
                needsT9 = recomputeT9
                latestDialInputAfterUpdate = state.dialInput
                val boundedSimIndex = if (simAccounts.isEmpty()) {
                    0
                } else {
                    val candidate = if (state.simAccounts.isEmpty()) {
                        repository.getSelectedSimIndex()
                    } else {
                        state.selectedSimIndex
                    }
                    candidate.coerceIn(0, simAccounts.lastIndex)
                }
                state.copy(
                    isDefaultDialer = isDefault,
                    hasContactsPermission = hasContacts,
                    hasCallLogPermission = hasCallLog,
                    simAccounts = simAccounts,
                    selectedSimIndex = boundedSimIndex,
                    contacts = contacts,
                    callLog = callLog,
                    groupedCallLog = if (regroup) state.groupedCallLog else grouped,
                    missedCount = missedCount,
                    unreadRejectedCount = rejectedCount,
                    t9Matches = if (recomputeT9) state.t9Matches else t9Matches,
                    isLoading = false
                )
            }
            if (!applied) return@launch
            if (needsRegroup) {
                scheduleCallLogGrouping()
            } else {
                callLogGroupJob?.cancel()
            }
            if (needsT9) {
                scheduleT9Match(latestDialInputAfterUpdate, contacts)
            }
        }
    }

    fun setDialInput(value: String) {
        val bounded = value.take(MAX_DIAL_INPUT_LENGTH)
        updateDialInput(bounded)
    }

    fun appendDigit(ch: Char) {
        val current = _uiState.value.dialInput
        if (current.length >= MAX_DIAL_INPUT_LENGTH) return
        updateDialInput(current + ch)
    }

    fun backspaceDigit() {
        val current = _uiState.value.dialInput
        if (current.isEmpty()) return
        updateDialInput(current.dropLast(1))
    }

    fun clearDialInput() {
        t9Job?.cancel()
        _uiState.update {
            it.copy(
                dialInput = "",
                t9Matches = emptyList()
            )
        }
    }

    fun selectSimIndex(index: Int) {
        val state = _uiState.value
        val bounded = if (state.simAccounts.isEmpty()) {
            0
        } else {
            index.coerceIn(0, state.simAccounts.lastIndex)
        }
        repository.setSelectedSimIndex(bounded)
        _uiState.update { it.copy(selectedSimIndex = bounded) }
    }

    fun selectCallLogFilter(filter: CallLogFilter) {
        _uiState.update { it.copy(callLogFilter = filter) }
        scheduleCallLogGrouping()
    }

    fun onCallLogQueryChange(query: String) {
        val bounded = query.take(MAX_QUERY_LENGTH)
        _uiState.update { it.copy(callLogQuery = bounded) }
        scheduleCallLogGrouping()
    }

    fun placeCall(rawNumber: String, simOverride: SimAccountInfo? = null) {
        val number = rawNumber.trim()
        if (number.isEmpty()) {
            postSnackbar(localized("Введите номер телефона", "Enter a phone number"))
            return
        }
        placeCallGuard.runOrSkip {
            val nowNs = System.nanoTime()
            val lastNs = lastCallLaunchedAtNs.get()
            if (lastNs != 0L && (nowNs - lastNs) in 0L until PLACE_CALL_DEBOUNCE_NS) {
                return@runOrSkip
            }
            val state = _uiState.value
            val selectedSim = simOverride ?: state.simAccounts.getOrNull(state.selectedSimIndex)
            val launched = DefaultDialerHelper.placeCall(
                context = appContext,
                rawNumber = number,
                phoneAccountHandle = selectedSim?.handle
            )
            if (launched) {
                lastCallLaunchedAtNs.set(nowNs)
            } else {
                postSnackbar(localized("Не удалось совершить вызов", "Unable to place call"))
            }
        }
    }

    fun triggerSpeedDial(slot: Int) {
        if (slot !in MIN_SPEED_DIAL_SLOT..MAX_SPEED_DIAL_SLOT) return
        val cached = _uiState.value.speedDials.firstOrNull { it.slot == slot }
        if (cached != null && cached.phoneNumber.isNotBlank()) {
            placeCall(cached.phoneNumber)
            return
        }
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) { dao.getSpeedDial(slot) }
            if (stored != null && stored.phoneNumber.isNotBlank()) {
                placeCall(stored.phoneNumber)
            } else {
                postSnackbar(
                    localized(
                        "Быстрый набор $slot не назначен",
                        "Speed dial $slot is not assigned"
                    )
                )
            }
        }
    }

    fun saveSpeedDial(slot: Int, phoneNumber: String, displayName: String) {
        if (slot !in MIN_SPEED_DIAL_SLOT..MAX_SPEED_DIAL_SLOT) return
        val trimmedNumber = phoneNumber.trim()
        if (trimmedNumber.isEmpty() || trimmedNumber.length > MAX_PHONE_LENGTH) {
            postSnackbar(localized("Некорректный номер телефона", "Invalid phone number"))
            return
        }
        val trimmedName = displayName.trim().take(MAX_LABEL_LENGTH)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dao.upsertSpeedDial(
                    SpeedDialEntity(
                        slot = slot,
                        phoneNumber = trimmedNumber,
                        displayName = trimmedName
                    )
                )
            }
            postSnackbar(
                localized(
                    "Быстрый набор $slot сохранён",
                    "Speed dial $slot saved"
                )
            )
        }
    }

    fun clearSpeedDial(slot: Int) {
        if (slot !in MIN_SPEED_DIAL_SLOT..MAX_SPEED_DIAL_SLOT) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dao.deleteSpeedDial(slot)
            }
        }
    }

    fun blockNumber(rawNumber: String, label: String = "") {
        val trimmed = rawNumber.trim()
        if (!BlocklistMatcher.isValidPattern(trimmed)) {
            postSnackbar(
                localized("Некорректный номер для блокировки", "Invalid number to block")
            )
            return
        }
        val pattern = CallLogGrouper.phoneGroupKey(trimmed).ifEmpty { trimmed }
        val cleanLabel = label.trim().take(MAX_LABEL_LENGTH)
        val guardKey = "false:${BlockMatchType.EXACT.name}:$pattern"
        viewModelScope.launch {
            blocklistMutationGuard.runOrSkip(guardKey) {
                val added = withContext(Dispatchers.IO) {
                    val existing = dao.getAllBlocklistRules()
                    val alreadyBlocked = existing.any { rule ->
                        !rule.isAllowlist &&
                            rule.matchType == BlockMatchType.EXACT.name &&
                            CallLogGrouper.phoneGroupKey(rule.pattern).ifEmpty { rule.pattern } == pattern
                    }
                    if (alreadyBlocked) {
                        false
                    } else {
                        dao.upsertBlocklistRule(
                            BlocklistRuleEntity(
                                pattern = pattern,
                                matchType = BlockMatchType.EXACT.name,
                                label = cleanLabel,
                                isAllowlist = false,
                                createdAtMillis = System.currentTimeMillis()
                            )
                        )
                        true
                    }
                }
                postSnackbar(
                    if (added) {
                        appContext.getString(R.string.number_blocked_message)
                    } else {
                        localized("Номер уже в чёрном списке", "Number is already blocked")
                    }
                )
            }
        }
    }

    fun setBlockHiddenNumbers(enabled: Boolean) {
        prefs.edit { putBoolean(PharosCallScreeningService.KEY_BLOCK_HIDDEN_NUMBERS, enabled) }
        _blockHiddenNumbers.value = enabled
    }

    fun addBlocklistRule(
        pattern: String,
        matchType: BlockMatchType,
        label: String,
        isAllowlist: Boolean
    ) {
        val trimmed = pattern.trim()
        if (!BlocklistMatcher.isValidPattern(trimmed)) {
            postSnackbar(localized("Некорректный шаблон правила", "Invalid rule pattern"))
            return
        }
        val storedPattern = if (matchType == BlockMatchType.EXACT) {
            CallLogGrouper.phoneGroupKey(trimmed).ifEmpty { trimmed }
        } else {
            trimmed
        }
        val cleanLabel = label.trim().take(MAX_LABEL_LENGTH)
        val guardKey = "$isAllowlist:${matchType.name}:$storedPattern"
        viewModelScope.launch {
            blocklistMutationGuard.runOrSkip(guardKey) {
                val added = withContext(Dispatchers.IO) {
                    val existing = dao.getAllBlocklistRules()
                    val duplicate = existing.any { rule ->
                        rule.isAllowlist == isAllowlist &&
                            rule.matchType == matchType.name &&
                            (
                                if (matchType == BlockMatchType.EXACT) {
                                    CallLogGrouper.phoneGroupKey(rule.pattern).ifEmpty { rule.pattern }
                                } else {
                                    rule.pattern
                                }
                            ) == storedPattern
                    }
                    if (duplicate) {
                        false
                    } else {
                        dao.upsertBlocklistRule(
                            BlocklistRuleEntity(
                                pattern = storedPattern,
                                matchType = matchType.name,
                                label = cleanLabel,
                                isAllowlist = isAllowlist,
                                createdAtMillis = System.currentTimeMillis()
                            )
                        )
                        true
                    }
                }
                if (!added) {
                    postSnackbar(
                        localized("Такое правило уже существует", "Rule already exists")
                    )
                }
            }
        }
    }

    fun deleteBlocklistRule(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dao.deleteBlocklistRule(id)
            }
        }
    }

    fun exportBlocklistToUri(uri: Uri) {
        viewModelScope.launch {
            val succeeded = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val rules = dao.getAllBlocklistRules().mapNotNull { entity ->
                        val type = BlockMatchType.entries.firstOrNull {
                            it.name.equals(entity.matchType, ignoreCase = true)
                        } ?: return@mapNotNull null
                        BlockRule(
                            id = entity.id,
                            pattern = entity.pattern,
                            matchType = type,
                            label = entity.label,
                            isAllowlist = entity.isAllowlist
                        )
                    }
                    val payloadBytes = BlocklistCodec.encodeJson(rules).toByteArray(Charsets.UTF_8)
                    SafFileHelper.writeBytesAfterPrepare(appContext.contentResolver, uri) {
                        payloadBytes
                    }
                    true
                }.getOrDefault(false)
            }
            postSnackbar(
                if (succeeded) {
                    appContext.getString(R.string.blocklist_exported)
                } else {
                    localized(
                        "Не удалось экспортировать правила",
                        "Could not export blocklist rules"
                    )
                }
            )
        }
    }

    fun importBlocklistFromUri(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatchingCancellable {
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: return@runCatchingCancellable ImportResult.ERROR
                    val bytes = stream.use { readBoundedBytes(it, BlocklistCodec.MAX_PAYLOAD_BYTES) }
                        ?: return@runCatchingCancellable ImportResult.TOO_LARGE
                    val raw = bytes.toString(Charsets.UTF_8)
                    val trimmed = raw.removePrefix("\uFEFF").trimStart()
                    val parsed = if (trimmed.startsWith('[')) {
                        BlocklistCodec.decodeJson(raw)
                    } else {
                        BlocklistCodec.decodePlainLines(raw)
                    }
                    if (parsed.isEmpty()) {
                        return@runCatchingCancellable ImportResult.EMPTY
                    }
                    val existingKeys = dao.getAllBlocklistRules()
                        .map { Triple(it.isAllowlist, it.matchType, it.pattern) }
                        .toMutableSet()
                    val now = System.currentTimeMillis()
                    for (rule in parsed) {
                        if (!BlocklistMatcher.isValidPattern(rule.pattern)) continue
                        val key = Triple(rule.isAllowlist, rule.matchType.name, rule.pattern)
                        if (existingKeys.add(key)) {
                            dao.upsertBlocklistRule(
                                BlocklistRuleEntity(
                                    pattern = rule.pattern,
                                    matchType = rule.matchType.name,
                                    label = rule.label.take(MAX_LABEL_LENGTH),
                                    isAllowlist = rule.isAllowlist,
                                    createdAtMillis = now
                                )
                            )
                        }
                    }
                    ImportResult.SUCCESS
                }.getOrDefault(ImportResult.ERROR)
            }
            postSnackbar(
                when (result) {
                    ImportResult.SUCCESS -> appContext.getString(R.string.blocklist_imported)
                    ImportResult.TOO_LARGE -> localized(
                        "Файл слишком большой (макс. 1 МБ)",
                        "File is too large (max 1 MiB)"
                    )
                    ImportResult.EMPTY -> localized(
                        "Не найдено корректных правил",
                        "No valid rules found"
                    )
                    ImportResult.ERROR -> localized(
                        "Не удалось импортировать правила",
                        "Could not import blocklist rules"
                    )
                }
            )
        }
    }

    fun deleteCallLogGroup(entryIds: List<Long>) {
        if (entryIds.isEmpty()) return
        val idsToRemove = entryIds.filter { it > 0L }.distinct()
        if (idsToRemove.isEmpty()) return
        val guardKey = idsToRemove.sorted().joinToString(",")

        viewModelScope.launch {
            deleteCallLogGuard.runOrSkip(guardKey) {
                val deleted = repository.deleteCallLogEntries(idsToRemove)
                if (deleted > 0) {
                    val idSet = idsToRemove.toSet()
                    updateCallLogOffMain { entries ->
                        entries.filterNot { it.id in idSet }
                    }
                } else {
                    postSnackbar(
                        localized(
                            "Не удалось удалить запись из журнала",
                            "Could not delete call log entry"
                        )
                    )
                }
            }
        }
    }

    fun markMissedRead() {
        if (!_uiState.value.hasCallLogPermission) return
        viewModelScope.launch {
            repository.markMissedCallsRead()
            updateCallLogOffMain { entries ->
                entries.map { entry ->
                    if (entry.direction == CallDirection.MISSED && !entry.isRead) {
                        entry.copy(isRead = true)
                    } else {
                        entry
                    }
                }
            }
        }
    }

    fun clearUnreadRejected() {
        if (!_uiState.value.hasCallLogPermission) return
        viewModelScope.launch {
            clearRejectedGuard.runOrSkip {
                repository.clearUnreadRejected()
                updateCallLogOffMain { entries ->
                    entries.map { entry ->
                        if (entry.direction == CallDirection.REJECTED && !entry.isRead) {
                            entry.copy(isRead = true)
                        } else {
                            entry
                        }
                    }
                }
            }
        }
    }

    fun saveRecordingRule(
        targetNumber: String,
        action: String,
        label: String = "",
        id: Long = 0L
    ) {
        val trimmed = targetNumber.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_PHONE_LENGTH) {
            postSnackbar(localized("Некорректный номер телефона", "Invalid phone number"))
            return
        }
        val normalizedAction = DialerRepository.normalizeRecordingRuleAction(action)
        if (normalizedAction == null) {
            postSnackbar(localized("Некорректное действие правила", "Invalid rule action"))
            return
        }
        val canonicalKey = CallLogGrouper.phoneGroupKey(trimmed).ifEmpty { trimmed }
        val guardKey = if (id > 0L) "id:$id" else "num:$canonicalKey"
        viewModelScope.launch {
            recordingRuleGuard.runOrSkip(guardKey) {
                val savedId = repository.upsertRecordingRule(
                    targetNumber = trimmed,
                    action = normalizedAction,
                    label = label,
                    id = id
                )
                if (savedId == null) {
                    postSnackbar(
                        localized(
                            "Не удалось сохранить правило записи",
                            "Could not save recording rule"
                        )
                    )
                }
            }
        }
    }

    fun deleteRecordingRule(id: Long) {
        if (id <= 0L) return
        viewModelScope.launch {
            recordingRuleGuard.runOrSkip("id:$id") {
                repository.deleteRecordingRule(id)
            }
        }
    }

    fun clearRecordingRules() {
        viewModelScope.launch {
            recordingRuleGuard.runOrSkip("clear_all") {
                repository.clearRecordingRules()
            }
        }
    }

    fun updateRecordingConfig(next: RecordingConfig) {
        recordingConfigGuard.runOrSkip {
            recordingManager.updateConfig(next)
        } ?: return
        if (next.retentionDays <= 0) {
            pendingPurgeAfterCurrent.set(false)
            purgeExpiredJob?.cancel()
            return
        }
        if (purgeExpiredGuard.isRunning && purgeExpiredJob?.isActive == true) {
            pendingPurgeAfterCurrent.set(true)
            return
        }
        purgeExpiredJob = viewModelScope.launch(Dispatchers.IO) {
            val executed = purgeExpiredGuard.runOrSkip {
                do {
                    pendingPurgeAfterCurrent.set(false)
                    val effectiveRetention = recordingManager.config.value.retentionDays
                    if (effectiveRetention > 0) {
                        runCatchingCancellable { recordingStore.purgeExpired(effectiveRetention) }
                    }
                } while (pendingPurgeAfterCurrent.get() && isActive)
            }
            if (executed == null) {
                pendingPurgeAfterCurrent.set(true)
            }
        }
    }

    fun toggleRecordingStar(recording: CallRecordingEntity) {
        if (recording.id <= 0L) return
        val nextStarred = !recording.isStarred
        viewModelScope.launch(Dispatchers.IO) {
            toggleRecordingStarGuard.runOrSkip(recording.id) {
                runCatchingCancellable { dao.setRecordingStarred(recording.id, nextStarred) }
            }
        }
    }

    fun saveRecordingNote(recordingId: Long, note: String) {
        if (recordingId <= 0L) return
        val trimmedNote = note.trim().take(MAX_RECORDING_NOTE_LENGTH)
        viewModelScope.launch(Dispatchers.IO) {
            runCatchingCancellable { dao.updateRecordingNote(recordingId, trimmedNote) }
                .onSuccess {
                    postSnackbar(appContext.getString(R.string.recording_note_saved))
                }
        }
    }

    fun deleteRecording(recording: CallRecordingEntity) {
        if (recording.id <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatchingCancellable { recordingStore.deleteRecording(recording) }
                .onSuccess {
                    postSnackbar(appContext.getString(R.string.recording_deleted))
                }
        }
    }

    fun onSupportBannerLater() {
        val nextAllowed = System.currentTimeMillis() + SUPPORT_COOLDOWN_MS
        supportPrefs.edit { putLong(KEY_SUPPORT_LATER_UNTIL_MS, nextAllowed) }
        _showSupportBanner.value = false
    }

    fun onSupportBannerDismissForever() {
        supportPrefs.edit { putBoolean(KEY_SUPPORT_DISMISSED_FOREVER, true) }
        _showSupportBanner.value = false
    }

    fun saveSafFolder(uri: Uri?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                syncController.saveSafFolderUri(uri)
            }
            if (uri != null) {
                postSnackbar(appContext.getString(R.string.saf_folder_saved))
            }
            refreshSyncSetupState()
        }
    }

    fun setSessionPassphraseConfigured(configured: Boolean) {
        sessionPassphraseConfigured = configured
        refreshSyncSetupState()
    }

    fun syncNowWithSaf(passphrase: CharArray?) {
        val passphraseCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        if (passphraseCopy == null || passphraseCopy.isEmpty()) {
            val message = appContext.getString(R.string.sync_failed)
            refreshSyncSetupState(inlineError = message)
            postSnackbar(message)
            return
        }
        if (syncGuard.isRunning) {
            passphraseCopy.fill('\u0000')
            return
        }
        sessionPassphraseConfigured = true
        viewModelScope.launch {
            val executed = syncGuard.runOrSkip {
                _syncSetupState.update { it.copy(isBusy = true, inlineError = null) }
                try {
                    val (speedDials, blocklist, recordingRules) = withContext(Dispatchers.IO) {
                        Triple(
                            dao.getSpeedDials(),
                            dao.getAllBlocklistRules(),
                            dao.getAllRecordingRules()
                        )
                    }
                    val (result, mergedPayload) = syncController.syncWithSafBridge(
                        speedDials = speedDials,
                        blocklist = blocklist,
                        recordingRules = recordingRules,
                        passphrase = passphraseCopy
                    )
                    when (result) {
                        is SyncResult.Success -> {
                            applyMergedBackupPayload(mergedPayload)
                            val message = if (result.conflicts.isNotEmpty()) {
                                localized(
                                    "Синхронизация завершена (конфликтов: ${result.conflicts.size})",
                                    "Sync completed (${result.conflicts.size} conflicts to review)"
                                )
                            } else {
                                appContext.getString(R.string.sync_completed)
                            }
                            postSnackbar(message)
                            _syncSetupState.value = syncController.buildSyncSetupUiState(
                                passphraseConfigured = sessionPassphraseConfigured,
                                isBusy = false,
                                inlineError = null
                            )
                        }
                        is SyncResult.Skipped -> {
                            val rawReason = result.reason.trim()
                            val message = if (rawReason.isNotEmpty() && SyncErrorFormatter.isSafeUserMessage(rawReason)) {
                                rawReason
                            } else {
                                localized("Синхронизация пропущена", "Sync skipped")
                            }
                            _syncSetupState.value = syncController.buildSyncSetupUiState(
                                passphraseConfigured = sessionPassphraseConfigured,
                                isBusy = false,
                                inlineError = message
                            )
                            postSnackbar(message)
                        }
                        is SyncResult.Failure -> {
                            val rawMessage = result.message.trim()
                            val message = if (rawMessage.isNotEmpty() && SyncErrorFormatter.isSafeUserMessage(rawMessage)) {
                                rawMessage
                            } else {
                                appContext.getString(R.string.sync_failed)
                            }
                            _syncSetupState.value = syncController.buildSyncSetupUiState(
                                passphraseConfigured = sessionPassphraseConfigured,
                                isBusy = false,
                                inlineError = message
                            )
                            postSnackbar(message)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    val message = appContext.getString(R.string.sync_failed)
                    _syncSetupState.value = syncController.buildSyncSetupUiState(
                        passphraseConfigured = sessionPassphraseConfigured,
                        isBusy = false,
                        inlineError = message
                    )
                    postSnackbar(message)
                } finally {
                    passphraseCopy.fill('\u0000')
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
    }

    fun toggleWifiOnly(wifiOnly: Boolean) {
        syncController.setWifiOnly(wifiOnly)
        refreshSyncSetupState()
    }

    fun toggleChargingOnly(chargingOnly: Boolean) {
        syncController.setChargingOnly(chargingOnly)
        refreshSyncSetupState()
    }

    fun disconnectSync() {
        sessionPassphraseConfigured = false
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                syncController.saveSafFolderUri(null)
                syncController.saveProvider(null)
            }
            refreshSyncSetupState()
        }
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            runCatchingCancellable { syncController.clearAuditLog() }
        }
    }

    fun refreshSyncSetupState(inlineError: String? = null) {
        viewModelScope.launch {
            _syncSetupState.value = syncController.buildSyncSetupUiState(
                passphraseConfigured = sessionPassphraseConfigured,
                isBusy = syncGuard.isRunning,
                inlineError = inlineError
            )
        }
    }

    fun showOAuthNotConfiguredMessage() {
        postSnackbar(appContext.getString(R.string.oauth_not_configured))
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(pendingSnackbarMessage = null) }
    }

    private fun observeSpeedDials() {
        viewModelScope.launch {
            dao.observeSpeedDials().collect { speedDials ->
                _uiState.update { it.copy(speedDials = speedDials) }
            }
        }
    }

    private fun observeRecordings() {
        viewModelScope.launch {
            dao.observeRecordings().collect { recordings ->
                latestRecordings = recordings
                _recordings.value = recordings
                _uiState.update { it.copy(recordingsCount = recordings.size) }
                if (_uiState.value.hasCallLogPermission) {
                    reloadCallLogForRecordings(recordings)
                }
            }
        }
    }

    private fun observeBlocklistRules() {
        viewModelScope.launch {
            dao.observeBlocklistRules().collect { rules ->
                _blocklistRules.value = rules
            }
        }
    }

    private fun observeRecordingRules() {
        viewModelScope.launch {
            repository.observeRecordingRules().collect { rules ->
                _recordingRules.value = rules
            }
        }
    }

    private fun observeAuditEntries() {
        viewModelScope.launch {
            syncController.observeAuditEntries().collect { entries ->
                _auditEntries.value = entries
            }
        }
    }

    private fun recordLaunchAndEvaluateSupportBanner() {
        val now = System.currentTimeMillis()
        val storedFirstLaunch = supportPrefs.getLong(KEY_SUPPORT_FIRST_LAUNCH_MS, 0L)
        val firstLaunch = if (storedFirstLaunch > 0L) storedFirstLaunch else now
        val launchCount = supportPrefs.getInt(KEY_SUPPORT_LAUNCH_COUNT, 0) + 1
        supportPrefs.edit {
            if (storedFirstLaunch <= 0L) {
                putLong(KEY_SUPPORT_FIRST_LAUNCH_MS, firstLaunch)
            }
            putInt(KEY_SUPPORT_LAUNCH_COUNT, launchCount)
        }
        val dismissedForever = supportPrefs.getBoolean(KEY_SUPPORT_DISMISSED_FOREVER, false)
        val laterUntil = supportPrefs.getLong(KEY_SUPPORT_LATER_UNTIL_MS, 0L)
        val elapsed = (now - firstLaunch).coerceAtLeast(0L)
        _showSupportBanner.value = !dismissedForever &&
            launchCount >= SUPPORT_MIN_LAUNCHES &&
            elapsed >= SUPPORT_COOLDOWN_MS &&
            now >= laterUntil
    }

    private suspend fun applyMergedBackupPayload(payload: DialerBackupPayload) {
        withContext(Dispatchers.IO) {
            for (entry in payload.speedDials) {
                if (entry.slot in MIN_SPEED_DIAL_SLOT..MAX_SPEED_DIAL_SLOT &&
                    entry.phoneNumber.isNotBlank()
                ) {
                    dao.upsertSpeedDial(entry)
                }
            }

            val existingBlockKeys = dao.getAllBlocklistRules()
                .map { Triple(it.isAllowlist, it.matchType, it.pattern) }
                .toMutableSet()
            for (rule in payload.blocklist) {
                val key = Triple(rule.isAllowlist, rule.matchType, rule.pattern)
                if (rule.id > 0L) {
                    dao.upsertBlocklistRule(rule)
                    existingBlockKeys.add(key)
                } else if (existingBlockKeys.add(key)) {
                    dao.upsertBlocklistRule(rule)
                }
            }

            val existingRecordingKeys = dao.getAllRecordingRules()
                .map { Pair(it.targetNumber, it.action) }
                .toMutableSet()
            for (rule in payload.recordingRules) {
                val key = Pair(rule.targetNumber, rule.action)
                if (rule.id > 0L) {
                    dao.upsertRecordingRule(rule)
                    existingRecordingKeys.add(key)
                } else if (existingRecordingKeys.add(key)) {
                    dao.upsertRecordingRule(rule)
                }
            }
        }
    }

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(IMPORT_BUFFER_BYTES)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private enum class ImportResult {
        SUCCESS,
        TOO_LARGE,
        EMPTY,
        ERROR
    }

    private fun reloadCallLogForRecordings(recordings: List<CallRecordingEntity>) {
        if (isCleared) return
        val startLoadGeneration = loadGeneration.get()
        val callLogGeneration = callLogUpdateGeneration.incrementAndGet()
        recordingsReloadJob?.cancel()
        recordingsReloadJob = viewModelScope.launch {
            if (!hasPermission(Manifest.permission.READ_CALL_LOG)) return@launch
            val callLog = repository.loadCallLog(recordedNumbersOrTimes = recordings)
            if (isCleared || !isActive ||
                loadGeneration.get() != startLoadGeneration ||
                callLogUpdateGeneration.get() != callLogGeneration
            ) {
                return@launch
            }
            val state = _uiState.value
            val latestFilter = state.callLogFilter
            val latestQuery = state.callLogQuery
            val (grouped, missedCount, rejectedCount) = withContext(Dispatchers.Default) {
                Triple(
                    groupCallLogWithLocalZone(
                        entries = callLog,
                        filter = latestFilter,
                        query = latestQuery
                    ),
                    countUnreadMissed(callLog),
                    countUnreadRejected(callLog)
                )
            }
            if (isCleared || !isActive ||
                loadGeneration.get() != startLoadGeneration ||
                callLogUpdateGeneration.get() != callLogGeneration
            ) {
                return@launch
            }
            var applied = false
            var needsRegroup = false
            _uiState.update { current ->
                applied = false
                if (isCleared ||
                    loadGeneration.get() != startLoadGeneration ||
                    callLogUpdateGeneration.get() != callLogGeneration
                ) {
                    return@update current
                }
                applied = true
                val regroup = current.callLogFilter != latestFilter ||
                    current.callLogQuery != latestQuery
                needsRegroup = regroup
                current.copy(
                    callLog = callLog,
                    groupedCallLog = if (regroup) current.groupedCallLog else grouped,
                    missedCount = missedCount,
                    unreadRejectedCount = rejectedCount
                )
            }
            if (!applied) return@launch
            if (needsRegroup) {
                scheduleCallLogGrouping()
            } else {
                callLogGroupJob?.cancel()
            }
        }
    }

    private fun scheduleCallLogGrouping() {
        callLogGroupJob?.cancel()
        val snapshot = _uiState.value
        val entries = snapshot.callLog
        val filter = snapshot.callLogFilter
        val query = snapshot.callLogQuery
        if (entries.isEmpty()) {
            _uiState.update { state ->
                if (state.callLog === entries &&
                    state.callLogFilter == filter &&
                    state.callLogQuery == query
                ) {
                    state.copy(groupedCallLog = emptyList())
                } else {
                    state
                }
            }
            return
        }
        callLogGroupJob = viewModelScope.launch {
            val grouped = withContext(Dispatchers.Default) {
                groupCallLogWithLocalZone(
                    entries = entries,
                    filter = filter,
                    query = query
                )
            }
            if (!isActive) return@launch
            _uiState.update { state ->
                if (state.callLog === entries &&
                    state.callLogFilter == filter &&
                    state.callLogQuery == query
                ) {
                    state.copy(groupedCallLog = grouped)
                } else {
                    state
                }
            }
        }
    }

    private suspend fun updateCallLogOffMain(
        transform: (List<CallLogEntry>) -> List<CallLogEntry>
    ) {
        callLogGroupJob?.cancel()
        val generation = callLogUpdateGeneration.incrementAndGet()
        repeat(MAX_CALL_LOG_TRANSFORM_ATTEMPTS) {
            val snapshot = _uiState.value
            val computed = withContext(Dispatchers.Default) {
                val updatedLog = transform(snapshot.callLog)
                CallLogComputed(
                    entries = updatedLog,
                    grouped = groupCallLogWithLocalZone(
                        entries = updatedLog,
                        filter = snapshot.callLogFilter,
                        query = snapshot.callLogQuery
                    ),
                    missedCount = countUnreadMissed(updatedLog),
                    unreadRejectedCount = countUnreadRejected(updatedLog)
                )
            }
            if (callLogUpdateGeneration.get() != generation) return
            var committed = false
            var needsRegroup = false
            _uiState.update { state ->
                if (state.callLog === snapshot.callLog) {
                    committed = true
                    val regroup = state.callLogFilter != snapshot.callLogFilter ||
                        state.callLogQuery != snapshot.callLogQuery
                    needsRegroup = regroup
                    state.copy(
                        callLog = computed.entries,
                        groupedCallLog = if (regroup) state.groupedCallLog else computed.grouped,
                        missedCount = computed.missedCount,
                        unreadRejectedCount = computed.unreadRejectedCount
                    )
                } else {
                    committed = false
                    needsRegroup = false
                    state
                }
            }
            if (committed) {
                if (needsRegroup) {
                    scheduleCallLogGrouping()
                }
                return
            }
        }
        scheduleCallLogGrouping()
    }

    private fun groupCallLogWithLocalZone(
        entries: List<CallLogEntry>,
        filter: CallLogFilter,
        query: String
    ): List<GroupedCallLogItem> {
        val zoneId = ZoneId.systemDefault()
        return CallLogGrouper.group(
            entries = entries,
            filter = filter,
            query = query,
            dayKey = { timestampMillis -> CallLogGrouper.localDayKey(timestampMillis, zoneId) }
        )
    }

    private fun updateDialInput(nextInput: String) {
        t9Job?.cancel()
        val contactsSnapshot = _uiState.value.contacts
        if (nextInput.isBlank() || contactsSnapshot.isEmpty()) {
            _uiState.update {
                it.copy(
                    dialInput = nextInput,
                    t9Matches = emptyList()
                )
            }
            return
        }

        _uiState.update { it.copy(dialInput = nextInput) }
        scheduleT9Match(nextInput, contactsSnapshot)
    }

    private fun scheduleT9Match(nextInput: String, contactsSnapshot: List<DialerContactInfo>) {
        t9Job?.cancel()
        if (nextInput.isBlank() || contactsSnapshot.isEmpty()) {
            _uiState.update { state ->
                if (state.dialInput == nextInput) {
                    state.copy(t9Matches = emptyList())
                } else {
                    state
                }
            }
            return
        }

        t9Job = viewModelScope.launch {
            val matches = withContext(Dispatchers.Default) {
                DialerT9Engine.matchContacts(nextInput, contactsSnapshot)
            }
            if (!isActive) return@launch
            _uiState.update { state ->
                if (state.dialInput == nextInput && state.contacts === contactsSnapshot) {
                    state.copy(t9Matches = matches)
                } else {
                    state
                }
            }
        }
    }

    private fun postSnackbar(message: String) {
        _uiState.update { it.copy(pendingSnackbarMessage = message) }
    }

    private fun hasPermission(permission: String): Boolean =
        runCatching {
            ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    private data class CallLogComputed(
        val entries: List<CallLogEntry>,
        val grouped: List<GroupedCallLogItem>,
        val missedCount: Int,
        val unreadRejectedCount: Int
    )

    private data class Quadruple<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )

    private fun countUnreadMissed(entries: List<CallLogEntry>): Int =
        entries.count { it.direction == CallDirection.MISSED && !it.isRead }

    private fun countUnreadRejected(entries: List<CallLogEntry>): Int =
        entries.count { it.direction == CallDirection.REJECTED && !it.isRead }

    private fun isRussianLocale(): Boolean =
        Locale.getDefault().language == "ru"

    private fun localized(ru: String, en: String): String =
        if (isRussianLocale()) ru else en

    companion object {
        const val MAX_DIAL_INPUT_LENGTH = 32
        private const val PLACE_CALL_DEBOUNCE_NS = 800_000_000L
        private const val MAX_QUERY_LENGTH = 64
        private const val MAX_PHONE_LENGTH = 64
        private const val MAX_LABEL_LENGTH = 80
        private const val MAX_RECORDING_NOTE_LENGTH = 500
        private const val MIN_SPEED_DIAL_SLOT = 1
        private const val MAX_SPEED_DIAL_SLOT = 9
        private const val MAX_CALL_LOG_TRANSFORM_ATTEMPTS = 2
        private const val IMPORT_BUFFER_BYTES = 8 * 1024
        private const val SUPPORT_PREFS_NAME = "pharos_dialer_support_prefs"
        private const val KEY_SUPPORT_FIRST_LAUNCH_MS = "first_launch_ms"
        private const val KEY_SUPPORT_LAUNCH_COUNT = "launch_count"
        private const val KEY_SUPPORT_DISMISSED_FOREVER = "dismissed_forever"
        private const val KEY_SUPPORT_LATER_UNTIL_MS = "later_until_ms"
        private const val SUPPORT_MIN_LAUNCHES = 5
        private const val SUPPORT_COOLDOWN_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
