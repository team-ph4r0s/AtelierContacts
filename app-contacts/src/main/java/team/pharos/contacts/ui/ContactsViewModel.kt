package team.pharos.contacts.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.DuplicateCluster
import team.pharos.common.DuplicateDetector
import team.pharos.common.IdempotentActionGuard
import team.pharos.common.KeyedActionGuard
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.contacts.R
import team.pharos.contacts.core.VCardParser
import team.pharos.contacts.core.VCardSerializer
import team.pharos.contacts.data.BirthdayCalendarSyncManager
import team.pharos.contacts.data.BlockedNumberEntity
import team.pharos.contacts.data.ContactUndoRepository
import team.pharos.contacts.data.ContactsLoadResult
import team.pharos.contacts.data.ContactsRepository
import team.pharos.contacts.data.ContactsSyncController
import team.pharos.contacts.data.ContactsSystemWriteManager
import team.pharos.contacts.data.PharosContactsDatabase
import team.pharos.contacts.data.SimContactItem
import team.pharos.contacts.data.SimContactsReader
import team.pharos.contacts.data.SimReadResult
import team.pharos.contacts.data.TrashedContactEntity
import team.pharos.contacts.data.UndoOperationLogEntity
import team.pharos.contacts.data.WriteResult
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

internal const val CONTACTS_OBSERVER_DEBOUNCE_MS: Long = 300L

internal fun shouldApplyLoadedSnapshot(
    requestGeneration: Long,
    latestGeneration: Long
): Boolean = requestGeneration > 0L && requestGeneration == latestGeneration

internal fun shouldRegisterContactsObserver(
    hasReadPermission: Boolean,
    isAlreadyRegistered: Boolean,
    isCleared: Boolean = false
): Boolean = hasReadPermission && !isAlreadyRegistered && !isCleared

internal fun sanitizeContactsUiErrorMessage(
    raw: String?,
    fallback: String,
    isRussian: Boolean = Locale.getDefault().language == "ru"
): String {
    val message = raw?.trim().orEmpty()
    if (message.isEmpty() || !SyncErrorFormatter.isSafeUserMessage(message)) return fallback
    if (isRussian && message.none { it in '\u0400'..'\u04FF' || it in '\u0500'..'\u052F' }) {
        return fallback
    }
    return message
}

class ContactsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ContactsRepository(application)
    private val writeManager = ContactsSystemWriteManager(
        resolver = application.contentResolver,
        context = application
    )
    private val database = PharosContactsDatabase.getInstance(application)
    private val dao = database.contactsDao()
    private val undoRepository = ContactUndoRepository(dao)
    val syncController = ContactsSyncController(application)

    private val viewPrefs = application.getSharedPreferences(CONTACTS_PREFS_NAME, Context.MODE_PRIVATE)
    private val initialSortByLastName = viewPrefs.getBoolean(KEY_SORT_BY_LAST_NAME, false)
    private val initialSelectedAccountKey = viewPrefs.getString(KEY_SELECTED_ACCOUNT_KEY, null)
        ?.trim()
        ?.takeIf(String::isNotEmpty)

    private val _uiState = MutableStateFlow(
        ContactsUiState(
            canWriteContacts = hasWriteContactsPermission(),
            activeFilter = if (initialSelectedAccountKey != null) ContactFilter.ACCOUNT else ContactFilter.ALL,
            selectedAccountKey = initialSelectedAccountKey,
            sortByLastName = initialSortByLastName
        )
    )
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

    private val _duplicateClusters = MutableStateFlow<List<DuplicateCluster>>(emptyList())
    val duplicateClusters: StateFlow<List<DuplicateCluster>> = _duplicateClusters.asStateFlow()

    val trashedContacts: StateFlow<List<TrashedContactEntity>> = undoRepository.observeTrash()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val undoHistory: StateFlow<List<UndoOperationLogEntity>> = undoRepository.observeUndoHistory()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    val auditEntries: StateFlow<List<NetworkAuditEntry>> = syncController.observeAuditEntries()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptyList()
        )

    private val _syncSetupState = MutableStateFlow(SyncSetupUiState())
    val syncSetupState: StateFlow<SyncSetupUiState> = _syncSetupState.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _backupStatusMessage = MutableStateFlow<String?>(null)
    val backupStatusMessage: StateFlow<String?> = _backupStatusMessage.asStateFlow()

    private val _simReadResult = MutableStateFlow<SimReadResult?>(null)
    val simReadResult: StateFlow<SimReadResult?> = _simReadResult.asStateFlow()

    private val _isSimLoading = MutableStateFlow(false)
    val isSimLoading: StateFlow<Boolean> = _isSimLoading.asStateFlow()

    private val supportPrefs = application.getSharedPreferences(SUPPORT_PREFS_NAME, Context.MODE_PRIVATE)
    private val _showSupportBanner = MutableStateFlow(false)
    val showSupportBanner: StateFlow<Boolean> = _showSupportBanner.asStateFlow()

    val blockedNumbers: StateFlow<Set<String>> = dao.observeBlockedNumbers()
        .map { entries -> entries.mapTo(HashSet(), BlockedNumberEntity::normalizedNumber) }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptySet()
        )

    private val observerLock = Any()
    private val loadGeneration = AtomicLong(0L)
    @Volatile
    private var isCleared = false
    @Volatile
    private var contactsContentObserver: ContentObserver? = null
    private var observerDebounceJob: Job? = null

    @Volatile
    private var cachedAttentionIds: Set<Long> = emptySet()
    private var refreshJob: Job? = null
    private var filterJob: Job? = null
    private var selectAllJob: Job? = null

    private val saveContactGuard = KeyedActionGuard<Long>()
    private val deleteSelectedGuard = IdempotentActionGuard()
    private val deleteContactGuard = KeyedActionGuard<Long>()
    private val mergeClusterGuard = IdempotentActionGuard()
    private val restoreTrashGuard = KeyedActionGuard<Long>()
    private val undoGuard = IdempotentActionGuard()
    private val toggleFavoriteGuard = KeyedActionGuard<Long>()
    private val simImportGuard = IdempotentActionGuard()
    private val simLoadGuard = IdempotentActionGuard()
    private val backupGuard = IdempotentActionGuard()
    private val safSyncGuard = IdempotentActionGuard()
    private val birthdaySyncGuard = IdempotentActionGuard()

    init {
        undoRepository.observeUndoHistory()
            .map { it.isNotEmpty() }
            .distinctUntilChanged()
            .onEach { hasUndo ->
                _uiState.update { state ->
                    if (state.canUndo == hasUndo) state else state.copy(canUndo = hasUndo)
                }
            }
            .launchIn(viewModelScope)
        purgeExpiredTrashAsync()
        refreshSyncSetupState()
        recordLaunchAndEvaluateSupportBanner()
        ensureContactsObserverRegistered()
    }

    override fun onCleared() {
        isCleared = true
        cancelPendingObserverRefresh()
        refreshJob?.cancel()
        refreshJob = null
        filterJob?.cancel()
        filterJob = null
        selectAllJob?.cancel()
        selectAllJob = null
        unregisterContactsObserver()
        super.onCleared()
    }

    fun ensureContactsObserverRegistered() {
        if (isCleared) return
        if (!hasReadContactsPermission()) {
            cancelPendingObserverRefresh()
            unregisterContactsObserver()
            return
        }
        if (!shouldRegisterContactsObserver(
                hasReadPermission = true,
                isAlreadyRegistered = contactsContentObserver != null,
                isCleared = isCleared
            )
        ) {
            return
        }
        synchronized(observerLock) {
            if (!shouldRegisterContactsObserver(
                    hasReadPermission = hasReadContactsPermission(),
                    isAlreadyRegistered = contactsContentObserver != null,
                    isCleared = isCleared
                )
            ) {
                return
            }
            val handler = Handler(Looper.getMainLooper())
            val observer = object : ContentObserver(handler) {
                override fun onChange(selfChange: Boolean) {
                    scheduleObserverRefresh()
                }

                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    scheduleObserverRefresh()
                }
            }
            try {
                getApplication<Application>().contentResolver.registerContentObserver(
                    ContactsContract.Contacts.CONTENT_URI,
                    true,
                    observer
                )
                contactsContentObserver = observer
            } catch (_: SecurityException) {
                contactsContentObserver = null
            }
        }
    }

    fun selectTab(tab: PharosContactsTab) {
        _uiState.update { state ->
            if (state.activeTab == tab) state else state.copy(activeTab = tab)
        }
    }

    fun onPermissionStatusChanged(
        status: ContactsPermissionStatus,
        hasWritePermission: Boolean = hasWriteContactsPermission()
    ) {
        _uiState.update { state ->
            state.copy(
                permissionStatus = status,
                canWriteContacts = hasWritePermission,
                isLoading = if (status == ContactsPermissionStatus.GRANTED) state.isLoading else false
            )
        }
        if (status == ContactsPermissionStatus.GRANTED) {
            ensureContactsObserverRegistered()
            refreshContacts()
        } else {
            cancelPendingObserverRefresh()
            refreshJob?.cancel()
            refreshJob = null
            loadGeneration.incrementAndGet()
            unregisterContactsObserver()
        }
    }

    fun refreshContacts() {
        cancelPendingObserverRefresh()
        launchContactsLoad(showLoadingIndicator = true)
    }

    private fun scheduleObserverRefresh() {
        if (isCleared) return
        synchronized(observerLock) {
            if (isCleared) return
            observerDebounceJob?.cancel()
            observerDebounceJob = viewModelScope.launch {
                delay(CONTACTS_OBSERVER_DEBOUNCE_MS)
                if (isCleared) return@launch
                if (!hasReadContactsPermission()) {
                    unregisterContactsObserver()
                    return@launch
                }
                launchContactsLoad(showLoadingIndicator = false)
            }
        }
    }

    private fun cancelPendingObserverRefresh() {
        synchronized(observerLock) {
            observerDebounceJob?.cancel()
            observerDebounceJob = null
        }
    }

    private fun unregisterContactsObserver() {
        synchronized(observerLock) {
            val observer = contactsContentObserver ?: return
            contactsContentObserver = null
            runCatching {
                getApplication<Application>().contentResolver.unregisterContentObserver(observer)
            }
        }
    }

    private fun launchContactsLoad(showLoadingIndicator: Boolean) {
        if (isCleared) return
        val requestGeneration = loadGeneration.incrementAndGet()
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            if (showLoadingIndicator) {
                _uiState.update { state ->
                    if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                        state
                    } else {
                        state.copy(isLoading = true, errorMessage = null)
                    }
                }
                runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        undoRepository.purgeExpiredTrash()
                    }
                }
            }
            val writeGranted = hasWriteContactsPermission()
            when (val result = repository.loadAll()) {
                is ContactsLoadResult.Loaded -> {
                    if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                        return@launch
                    }
                    ensureContactsObserverRegistered()
                    val snapshot = _uiState.value
                    val computed = withContext(Dispatchers.Default) {
                        val hasSelectedAccount = snapshot.selectedAccountKey != null &&
                            result.accounts.isNotEmpty() &&
                            result.accounts.none { ContactsSearchFilter.accountKey(it) == snapshot.selectedAccountKey }
                        val effectiveFilter = if (hasSelectedAccount) ContactFilter.ALL else snapshot.activeFilter
                        val effectiveAccountKey = if (hasSelectedAccount) null else snapshot.selectedAccountKey
                        val contacts = result.contacts
                        val validIds = contacts.mapTo(HashSet(contacts.size), ContactRecord::id)
                        val attentionIds = contacts.asSequence()
                            .filter(ContactsSearchFilter::needsAttention)
                            .mapTo(HashSet(), ContactRecord::id)
                        val hygieneAttentionCount = contacts.count(::needsHygieneAttention)
                        val duplicateClusters = DuplicateDetector.findClusters(contacts)
                        val favoritesCount = contacts.count(ContactRecord::favorite)
                        val birthdayCount = contacts.count { !it.birthday.isNullOrBlank() }
                        val sections = ContactsSearchFilter.buildSections(
                            contacts = contacts,
                            query = snapshot.searchQuery,
                            filter = effectiveFilter,
                            selectedGroupTitle = snapshot.selectedGroupTitle,
                            selectedAccountKey = effectiveAccountKey,
                            sortByLastName = snapshot.sortByLastName,
                            attentionIds = attentionIds
                        )
                        val sectionLetters = sections.map(ContactSection::key)
                        val visibleCount = sections.sumOf { it.items.size }
                        ComputedContacts(
                            hasSelectedAccount = hasSelectedAccount,
                            effectiveFilter = effectiveFilter,
                            effectiveAccountKey = effectiveAccountKey,
                            validIds = validIds,
                            attentionIds = attentionIds,
                            hygieneAttentionCount = hygieneAttentionCount,
                            duplicateClusters = duplicateClusters,
                            favoritesCount = favoritesCount,
                            birthdayCount = birthdayCount,
                            sections = sections,
                            sectionLetters = sectionLetters,
                            visibleCount = visibleCount
                        )
                    }
                    if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                        return@launch
                    }
                    var applied = false
                    _uiState.update { state ->
                        applied = false
                        if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                            return@update state
                        }
                        applied = true
                        val nextSelected = if (state.selectedIds.isEmpty()) {
                            emptySet()
                        } else {
                            state.selectedIds.intersect(computed.validIds)
                        }
                        state.copy(
                            isLoading = false,
                            errorMessage = null,
                            permissionStatus = ContactsPermissionStatus.GRANTED,
                            canWriteContacts = writeGranted,
                            activeFilter = if (computed.hasSelectedAccount && state.selectedAccountKey == snapshot.selectedAccountKey) {
                                ContactFilter.ALL
                            } else {
                                state.activeFilter
                            },
                            selectedAccountKey = if (computed.hasSelectedAccount && state.selectedAccountKey == snapshot.selectedAccountKey) {
                                null
                            } else {
                                state.selectedAccountKey
                            },
                            allContacts = result.contacts,
                            groups = result.groups,
                            accounts = result.accounts,
                            sections = computed.sections,
                            sectionLetters = computed.sectionLetters,
                            visibleCount = computed.visibleCount,
                            favoritesCount = computed.favoritesCount,
                            needsAttentionCount = computed.attentionIds.size,
                            hygieneAttentionCount = computed.hygieneAttentionCount,
                            duplicateClusterCount = computed.duplicateClusters.size,
                            birthdayCount = computed.birthdayCount,
                            selectedIds = nextSelected,
                            isMultiSelectActive = nextSelected.isNotEmpty()
                        )
                    }
                    if (!applied) return@launch
                    if (computed.hasSelectedAccount) {
                        viewPrefs.edit { remove(KEY_SELECTED_ACCOUNT_KEY) }
                    }
                    filterJob?.cancel()
                    cachedAttentionIds = computed.attentionIds
                    _duplicateClusters.value = computed.duplicateClusters
                    val latest = _uiState.value
                    if (latest.searchQuery != snapshot.searchQuery ||
                        latest.activeFilter != computed.effectiveFilter ||
                        latest.selectedGroupTitle != snapshot.selectedGroupTitle ||
                        latest.selectedAccountKey != computed.effectiveAccountKey ||
                        latest.sortByLastName != snapshot.sortByLastName
                    ) {
                        recomputeSectionsAsync()
                    }
                }

                ContactsLoadResult.PermissionRequired -> {
                    if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                        return@launch
                    }
                    cancelPendingObserverRefresh()
                    unregisterContactsObserver()
                    _uiState.update { state ->
                        if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                            return@update state
                        }
                        val nextPermission = if (state.permissionStatus == ContactsPermissionStatus.PERMANENTLY_DENIED) {
                            ContactsPermissionStatus.PERMANENTLY_DENIED
                        } else {
                            ContactsPermissionStatus.DENIED_CAN_RETRY
                        }
                        state.copy(
                            isLoading = false,
                            permissionStatus = nextPermission,
                            canWriteContacts = writeGranted,
                            errorMessage = null
                        )
                    }
                }

                is ContactsLoadResult.Error -> {
                    if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                        return@launch
                    }
                    _uiState.update { state ->
                        if (!shouldApplyLoadedSnapshot(requestGeneration, loadGeneration.get())) {
                            return@update state
                        }
                        val shouldShowError = showLoadingIndicator || state.allContacts.isEmpty()
                        state.copy(
                            isLoading = false,
                            canWriteContacts = writeGranted,
                            errorMessage = if (shouldShowError) {
                                sanitizeUiMessage(result.message, fallback = "")
                            } else {
                                state.errorMessage
                            }
                        )
                    }
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        if (_uiState.value.searchQuery == query) return
        _uiState.update { it.copy(searchQuery = query) }
        recomputeSectionsAsync()
    }

    fun selectFilter(
        filter: ContactFilter,
        groupTitle: String? = null,
        accountKey: String? = null
    ) {
        val nextAccountKey = if (filter == ContactFilter.ACCOUNT) {
            accountKey?.trim()?.takeIf(String::isNotEmpty)
        } else {
            null
        }
        val nextFilter = if (filter == ContactFilter.ACCOUNT && nextAccountKey == null) {
            ContactFilter.ALL
        } else {
            filter
        }
        val nextGroupTitle = if (nextFilter == ContactFilter.GROUP) groupTitle else null
        viewPrefs.edit {
            if (nextAccountKey == null) {
                remove(KEY_SELECTED_ACCOUNT_KEY)
            } else {
                putString(KEY_SELECTED_ACCOUNT_KEY, nextAccountKey)
            }
        }
        val current = _uiState.value
        if (current.activeFilter == nextFilter &&
            current.selectedGroupTitle == nextGroupTitle &&
            current.selectedAccountKey == nextAccountKey
        ) {
            return
        }
        _uiState.update { state ->
            state.copy(
                activeFilter = nextFilter,
                selectedGroupTitle = nextGroupTitle,
                selectedAccountKey = nextAccountKey
            )
        }
        recomputeSectionsAsync()
    }

    fun toggleSortByLastName() {
        var nextSort = false
        _uiState.update { state ->
            nextSort = !state.sortByLastName
            state.copy(sortByLastName = nextSort)
        }
        viewPrefs.edit { putBoolean(KEY_SORT_BY_LAST_NAME, nextSort) }
        recomputeSectionsAsync()
    }

    fun toggleSelection(contactId: Long) {
        selectAllJob?.cancel()
        _uiState.update { state ->
            val next = if (contactId in state.selectedIds) {
                state.selectedIds - contactId
            } else {
                state.selectedIds + contactId
            }
            state.copy(
                selectedIds = next,
                isMultiSelectActive = next.isNotEmpty()
            )
        }
    }

    fun selectAllVisible() {
        selectAllJob?.cancel()
        val sectionsSnapshot = _uiState.value.sections
        selectAllJob = viewModelScope.launch {
            val visibleIds = withContext(Dispatchers.Default) {
                sectionsSnapshot.flatMapTo(LinkedHashSet()) { section ->
                    section.items.map { it.contact.id }
                }
            }
            _uiState.update { state ->
                if (state.sections !== sectionsSnapshot) {
                    state
                } else {
                    state.copy(
                        selectedIds = visibleIds,
                        isMultiSelectActive = visibleIds.isNotEmpty()
                    )
                }
            }
        }
    }

    fun clearSelection() {
        selectAllJob?.cancel()
        _uiState.update { state ->
            if (state.selectedIds.isEmpty() && !state.isMultiSelectActive) {
                state
            } else {
                state.copy(
                    selectedIds = emptySet(),
                    isMultiSelectActive = false
                )
            }
        }
    }

    fun toggleFavorite(contact: ContactRecord) {
        viewModelScope.launch {
            toggleFavoriteGuard.runOrSkip(contact.id) {
                val updated = contact.copy(favorite = !contact.favorite)
                val updateFallback = localized("Не удалось обновить контакт", "Failed to update contact")
                val result = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        writeManager.updateContactResult(updated)
                    }
                }.getOrElse { error ->
                    WriteResult.Failure(
                        message = safeErrorMessage(error, updateFallback),
                        cause = error
                    )
                }
                when (result) {
                    is WriteResult.Success -> {
                        runCatchingCancellable {
                            withContext(Dispatchers.IO) {
                                undoRepository.recordUndo(UNDO_FAVORITE, contact)
                            }
                        }
                        val message = getStringRes(R.string.undo_op_favorite)
                        postSnackbar(message, isUndoable = true)
                        refreshContacts()
                    }

                    is WriteResult.Failure -> {
                        postSnackbar(sanitizeUiMessage(result.message, updateFallback), isUndoable = false)
                    }
                }
            }
        }
    }

    fun setSelectedFavorite(favorite: Boolean) {
        val state = _uiState.value
        val contactsSnapshot = state.allContacts
        val selectedIdsSnapshot = state.selectedIds
        if (selectedIdsSnapshot.isEmpty() || contactsSnapshot.isEmpty()) return

        viewModelScope.launch {
            val targets = withContext(Dispatchers.Default) {
                contactsSnapshot.filter { it.id in selectedIdsSnapshot }
            }
            if (targets.isEmpty()) return@launch
            val succeededOriginals = withContext(Dispatchers.IO) {
                val originals = ArrayList<ContactRecord>(targets.size)
                for (contact in targets) {
                    if (contact.favorite == favorite) continue
                    val result = writeManager.updateContactResult(contact.copy(favorite = favorite))
                    if (result is WriteResult.Success) {
                        originals.add(contact)
                    }
                }
                if (originals.isNotEmpty()) {
                    undoRepository.recordUndoBatch(UNDO_FAVORITE, originals)
                }
                originals
            }

            clearSelection()
            val message = if (succeededOriginals.isNotEmpty()) {
                val countLabel = getQuantityStringRes(
                    R.plurals.contacts_count_plural,
                    succeededOriginals.size,
                    succeededOriginals.size
                )
                "${getStringRes(R.string.undo_op_favorite)} ($countLabel)"
            } else {
                localized("Изменений нет", "No changes applied")
            }
            postSnackbar(message, isUndoable = succeededOriginals.isNotEmpty())
            if (succeededOriginals.isNotEmpty()) {
                refreshContacts()
            }
        }
    }

    fun deleteSelectedToTrash() {
        val state = _uiState.value
        val contactsSnapshot = state.allContacts
        val selectedIdsSnapshot = state.selectedIds
        if (selectedIdsSnapshot.isEmpty() || contactsSnapshot.isEmpty()) return

        viewModelScope.launch {
            deleteSelectedGuard.runOrSkip {
                val targets = withContext(Dispatchers.Default) {
                    contactsSnapshot.filter { it.id in selectedIdsSnapshot }
                }
                if (targets.isEmpty()) return@runOrSkip
                val deleted = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val removed = ArrayList<ContactRecord>(targets.size)
                        for (contact in targets) {
                            val trashId = undoRepository.moveToTrash(contact)
                            val ok = writeManager.deleteContact(contact.id)
                            if (ok) {
                                removed.add(contact)
                            } else {
                                dao.deleteTrashedContact(trashId)
                            }
                        }
                        if (removed.isNotEmpty()) {
                            undoRepository.recordUndoBatch(UNDO_DELETE, removed)
                        }
                        removed
                    }
                }.getOrDefault(emptyList())

                clearSelection()
                val message = if (deleted.isNotEmpty()) {
                    if (deleted.size == 1) {
                        getStringRes(R.string.contact_deleted)
                    } else {
                        val countLabel = getQuantityStringRes(
                            R.plurals.contacts_count_plural,
                            deleted.size,
                            deleted.size
                        )
                        "${getStringRes(R.string.contact_deleted)} ($countLabel)"
                    }
                } else {
                    localized("Не удалось удалить контакты", "Failed to delete contacts")
                }
                postSnackbar(message, isUndoable = deleted.isNotEmpty())
                if (deleted.isNotEmpty()) {
                    refreshContacts()
                }
            }
        }
    }

    fun saveContact(
        contact: ContactRecord,
        photoBytes: ByteArray?,
        removePhoto: Boolean = false
    ) {
        val guardKey = if (contact.id > 0L) contact.id else NEW_CONTACT_GUARD_KEY
        val contactsSnapshot = _uiState.value.allContacts
        viewModelScope.launch {
            saveContactGuard.runOrSkip(guardKey) {
                val isCreate = contact.id <= 0L
                val originalSnapshot = if (!isCreate) {
                    withContext(Dispatchers.Default) {
                        contactsSnapshot.firstOrNull { it.id == contact.id } ?: contact
                    }
                } else {
                    null
                }
                val saveFallback = localized("Не удалось сохранить контакт", "Failed to save contact")
                val result = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val writeResult = if (isCreate) {
                            writeManager.createContact(contact)
                        } else {
                            writeManager.updateContactResult(contact)
                        }
                        if (writeResult is WriteResult.Success) {
                            if (originalSnapshot != null) {
                                undoRepository.recordUndo(UNDO_EDIT, originalSnapshot)
                            }
                            val targetContactId = if (writeResult.contactId > 0L) {
                                writeResult.contactId
                            } else {
                                contact.id
                            }
                            val shouldRemovePhoto = removePhoto || (
                                !isCreate &&
                                    (photoBytes == null || photoBytes.isEmpty()) &&
                                    !originalSnapshot?.photoUri.isNullOrBlank() &&
                                    contact.photoUri.isNullOrBlank()
                                )
                            if (photoBytes != null && photoBytes.isNotEmpty()) {
                                val rawContactId = contact.rawContactId?.takeIf { it > 0L }
                                    ?: resolveRawContactId(targetContactId)
                                if (rawContactId != null) {
                                    writeManager.updateContactPhoto(rawContactId, photoBytes)
                                }
                            } else if (shouldRemovePhoto) {
                                val rawContactId = contact.rawContactId?.takeIf { it > 0L }
                                    ?: resolveRawContactId(targetContactId)
                                if (rawContactId != null) {
                                    deleteContactPhoto(rawContactId)
                                }
                            }
                        }
                        writeResult
                    }
                }.getOrElse { error ->
                    WriteResult.Failure(
                        message = safeErrorMessage(error, saveFallback),
                        cause = error
                    )
                }
                when (result) {
                    is WriteResult.Success -> {
                        val savedMsg = getApplication<Application>().getString(R.string.contact_saved)
                        postSnackbar(savedMsg, isUndoable = originalSnapshot != null)
                        refreshContacts()
                    }

                    is WriteResult.Failure -> {
                        postSnackbar(sanitizeUiMessage(result.message, saveFallback), isUndoable = false)
                    }
                }
            }
        }
    }

    fun deleteContactToTrash(contact: ContactRecord) {
        viewModelScope.launch {
            deleteContactGuard.runOrSkip(contact.id) {
                val deleted = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val trashId = undoRepository.moveToTrash(contact)
                        val ok = writeManager.deleteContact(contact.id)
                        if (ok) {
                            undoRepository.recordUndo(UNDO_DELETE, contact)
                            true
                        } else {
                            dao.deleteTrashedContact(trashId)
                            false
                        }
                    }
                }.getOrDefault(false)
                val message = if (deleted) {
                    getApplication<Application>().getString(R.string.contact_deleted)
                } else {
                    localized("Не удалось удалить контакт", "Failed to delete contact")
                }
                postSnackbar(message, isUndoable = deleted)
                if (deleted) {
                    refreshContacts()
                }
            }
        }
    }

    fun toggleBlockContact(contact: ContactRecord) {
        val normalizedPhones = contact.effectivePhones()
            .mapNotNull { entry ->
                PhoneNormalizer.normalize(entry.number) ?: entry.number.trim().takeIf(String::isNotEmpty)
            }
            .distinct()
        if (normalizedPhones.isEmpty()) return

        viewModelScope.launch {
            val nowBlocked = withContext(Dispatchers.IO) {
                val currentlyBlocked = normalizedPhones.any { dao.isNumberBlocked(it) }
                if (currentlyBlocked) {
                    normalizedPhones.forEach { dao.deleteBlockedNumber(it) }
                    false
                } else {
                    val label = contact.displayName.trim()
                    normalizedPhones.forEach { number ->
                        dao.upsertBlockedNumber(
                            BlockedNumberEntity(
                                normalizedNumber = number,
                                label = label
                            )
                        )
                    }
                    true
                }
            }
            val messageRes = if (nowBlocked) R.string.contact_blocked else R.string.contact_unblocked
            val message = getApplication<Application>().getString(messageRes)
            postSnackbar(message, isUndoable = false)
        }
    }

    fun setContactRingtone(contact: ContactRecord, ringtoneUri: String?) {
        if (contact.id <= 0L) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                writeManager.setRingtone(contact.id, ringtoneUri)
            }
            val message = if (updated) {
                getApplication<Application>().getString(R.string.contact_ringtone_updated)
            } else {
                localized("Не удалось обновить мелодию", "Failed to update ringtone")
            }
            postSnackbar(message, isUndoable = false)
            if (updated) {
                refreshContacts()
            }
        }
    }

    fun undoLastAction() {
        viewModelScope.launch {
            undoGuard.runOrSkip {
                var restoredCount = 0
                var totalCount = 0
                val undoResult = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        undoRepository.popLatestUndo { operationType, contacts ->
                            totalCount = contacts.size
                            val remainingTrash = if (operationType == UNDO_DELETE) {
                                dao.getTrash().toMutableList()
                            } else {
                                mutableListOf()
                            }
                            var succeeded = 0
                            for (contact in contacts) {
                                val result = when (operationType) {
                                    UNDO_DELETE -> writeManager.createContact(contact)
                                    UNDO_MERGE -> {
                                        val updated = writeManager.updateContactResult(contact)
                                        if (updated is WriteResult.Success) updated else writeManager.createContact(contact)
                                    }
                                    else -> writeManager.updateContactResult(contact)
                                }
                                if (result is WriteResult.Success) {
                                    succeeded++
                                    if (operationType == UNDO_DELETE && remainingTrash.isNotEmpty()) {
                                        val matchIndex = remainingTrash.indexOfFirst { row ->
                                            contact.id > 0L && row.originalContactId == contact.id
                                        }.takeIf { it >= 0 }
                                            ?: remainingTrash.indexOfFirst { row ->
                                                contact.id <= 0L && row.displayName == contact.displayName
                                            }
                                        if (matchIndex >= 0) {
                                            val matched = remainingTrash.removeAt(matchIndex)
                                            dao.deleteTrashedContact(matched.trashId)
                                        }
                                    }
                                }
                            }
                            restoredCount = succeeded
                            succeeded > 0
                        }
                    }
                }.getOrElse { error -> Result.failure(error) }

                if (undoResult.isFailure && undoResult.exceptionOrNull() is NoSuchElementException) {
                    return@runOrSkip
                }

                val message = if (undoResult.isSuccess && restoredCount > 0) {
                    localized(
                        "Отменено изменений: $restoredCount из $totalCount",
                        "Undone: $restoredCount of $totalCount"
                    )
                } else {
                    localized("Не удалось отменить действие", "Failed to undo action")
                }
                postSnackbar(message, isUndoable = false)
                if (undoResult.isSuccess && restoredCount > 0) {
                    refreshContacts()
                }
            }
        }
    }

    fun applyPhoneFormatFixes(targets: List<ContactRecord>) {
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val appliedOriginals = withContext(Dispatchers.IO) {
                val originals = ArrayList<ContactRecord>(targets.size)
                for (contact in targets) {
                    val phoneEntries = contact.effectivePhones()
                    var changed = false
                    val normalizedEntries = phoneEntries.map { entry ->
                        val normalized = PhoneNormalizer.normalize(entry.number) ?: entry.number
                        if (normalized != entry.number) changed = true
                        entry.copy(number = normalized)
                    }
                    if (!changed) continue
                    val updated = contact.copy(
                        phoneEntries = normalizedEntries,
                        phones = normalizedEntries.map { it.number }
                    )
                    if (writeManager.updateContactResult(updated) is WriteResult.Success) {
                        originals.add(contact)
                    }
                }
                if (originals.isNotEmpty()) {
                    undoRepository.recordUndoBatch(UNDO_CLEANUP, originals)
                }
                originals
            }
            if (appliedOriginals.isNotEmpty()) {
                postSnackbar(getStringRes(R.string.hygiene_applied), isUndoable = true)
                refreshContacts()
            } else {
                postSnackbar(localized("Изменений нет", "No changes applied"))
            }
        }
    }

    fun applyNameSuggestions(targets: List<ContactRecord>) {
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val appliedOriginals = withContext(Dispatchers.IO) {
                val originals = ArrayList<ContactRecord>(targets.size)
                for (contact in targets) {
                    val suggestion = NameAndNoteNormalizer.suggest(contact.displayName)
                    if (suggestion.score <= 0) continue
                    val nextNote = if (
                        suggestion.note.isNotBlank() &&
                        !contact.note.contains(suggestion.note, ignoreCase = true)
                    ) {
                        if (contact.note.isBlank()) {
                            suggestion.note
                        } else {
                            "${contact.note.trim()}\n${suggestion.note}"
                        }
                    } else {
                        contact.note
                    }
                    val updated = contact.copy(
                        displayName = suggestion.cleanName,
                        note = nextNote
                    )
                    if (updated.displayName == contact.displayName && updated.note == contact.note) continue
                    if (writeManager.updateContactResult(updated) is WriteResult.Success) {
                        originals.add(contact)
                    }
                }
                if (originals.isNotEmpty()) {
                    undoRepository.recordUndoBatch(UNDO_CLEANUP, originals)
                }
                originals
            }
            if (appliedOriginals.isNotEmpty()) {
                postSnackbar(getStringRes(R.string.hygiene_applied), isUndoable = true)
                refreshContacts()
            } else {
                postSnackbar(localized("Изменений нет", "No changes applied"))
            }
        }
    }

    fun mergeDuplicateCluster(cluster: DuplicateCluster, mergedContact: ContactRecord) {
        if (cluster.contacts.isEmpty()) return
        val preMergeSnapshots = cluster.contacts.toList()
        viewModelScope.launch {
            mergeClusterGuard.runOrSkip {
                val mergeFallback = localized("Не удалось объединить контакты", "Failed to merge contacts")
                val outcome = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val keeperId = mergedContact.id.takeIf { candidateId ->
                            candidateId > 0L && preMergeSnapshots.any { it.id == candidateId }
                        } ?: preMergeSnapshots.first().id
                        val keeperBase = preMergeSnapshots.firstOrNull { it.id == keeperId }
                            ?: preMergeSnapshots.first()
                        val normalizedMerged = mergedContact.copy(
                            id = keeperId,
                            rawContactId = mergedContact.rawContactId ?: keeperBase.rawContactId
                        )
                        val duplicateIdsToRemove = preMergeSnapshots
                            .map(ContactRecord::id)
                            .filter { it > 0L && it != keeperId }
                            .distinct()
                        val writeResult = writeManager.mergeCluster(normalizedMerged, duplicateIdsToRemove)
                        if (writeResult is WriteResult.Success) {
                            undoRepository.recordUndoBatch(UNDO_MERGE, preMergeSnapshots)
                        }
                        writeResult
                    }
                }.getOrElse { error ->
                    WriteResult.Failure(
                        message = safeErrorMessage(error, mergeFallback),
                        cause = error
                    )
                }
                when (outcome) {
                    is WriteResult.Success -> {
                        postSnackbar(getStringRes(R.string.duplicates_merged), isUndoable = true)
                        refreshContacts()
                    }

                    is WriteResult.Failure -> {
                        postSnackbar(sanitizeUiMessage(outcome.message, mergeFallback))
                    }
                }
            }
        }
    }

    fun restoreTrashedContact(trashId: Long) {
        viewModelScope.launch {
            restoreTrashGuard.runOrSkip(trashId) {
                val restoreFallback = localized("Не удалось восстановить контакт", "Failed to restore contact")
                val result = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        var writeOutcome: WriteResult? = null
                        val restoreResult = undoRepository.restoreFromTrash(trashId) { snapshot ->
                            val writeResult = writeManager.createContact(snapshot)
                            writeOutcome = writeResult
                            writeResult is WriteResult.Success
                        }
                        restoreResult.fold(
                            onSuccess = {
                                writeOutcome ?: WriteResult.Success()
                            },
                            onFailure = { error ->
                                writeOutcome as? WriteResult.Failure ?: WriteResult.Failure(
                                    message = when (error) {
                                        is NoSuchElementException -> localized(
                                            "Запись в корзине не найдена",
                                            "Trash item not found"
                                        )
                                        else -> safeErrorMessage(error, restoreFallback)
                                    },
                                    cause = error
                                )
                            }
                        )
                    }
                }.getOrElse { error ->
                    WriteResult.Failure(
                        message = safeErrorMessage(error, restoreFallback),
                        cause = error
                    )
                }
                when (result) {
                    is WriteResult.Success -> {
                        postSnackbar(getStringRes(R.string.trash_restored), isUndoable = false)
                        refreshContacts()
                    }

                    is WriteResult.Failure -> {
                        postSnackbar(sanitizeUiMessage(result.message, restoreFallback), isUndoable = false)
                    }
                }
            }
        }
    }

    fun purgeTrashItem(trashId: Long) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dao.deleteTrashedContact(trashId)
            }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                dao.clearTrash()
            }
            postSnackbar(getStringRes(R.string.trash_emptied))
        }
    }

    fun exportVCardToUri(uri: Uri) {
        exportContactsToVcf(
            uri = uri,
            contactsSnapshot = _uiState.value.allContacts,
            clearSelectionOnSuccess = false
        )
    }

    fun exportSelectedContactsToVcf(uri: Uri) {
        val state = _uiState.value
        val contactsSnapshot = state.allContacts
        val selectedIdsSnapshot = state.selectedIds
        if (selectedIdsSnapshot.isEmpty() || contactsSnapshot.isEmpty()) {
            postSnackbar(getQuantityStringRes(R.plurals.selected_contacts_count, 0, 0))
            return
        }
        viewModelScope.launch {
            val selectedContacts = withContext(Dispatchers.Default) {
                contactsSnapshot.filter { it.id in selectedIdsSnapshot }
            }
            if (selectedContacts.isEmpty()) {
                postSnackbar(getQuantityStringRes(R.plurals.selected_contacts_count, 0, 0))
                return@launch
            }
            exportContactsToVcf(
                uri = uri,
                contactsSnapshot = selectedContacts,
                clearSelectionOnSuccess = true
            )
        }
    }

    private fun exportContactsToVcf(
        uri: Uri,
        contactsSnapshot: List<ContactRecord>,
        clearSelectionOnSuccess: Boolean
    ) {
        viewModelScope.launch {
            backupGuard.runOrSkip {
                _isBackupBusy.value = true
                val result = try {
                    runCatchingCancellable {
                        withContext(Dispatchers.IO) {
                            val resolver = getApplication<Application>().contentResolver
                            SafFileHelper.writeBytesAfterPrepare(resolver, uri) {
                                VCardSerializer.serialize(contactsSnapshot)
                            }
                            contactsSnapshot.size
                        }
                    }
                } finally {
                    _isBackupBusy.value = false
                }
                result.onSuccess {
                    if (clearSelectionOnSuccess) {
                        clearSelection()
                    }
                    val message = getStringRes(R.string.vcard_exported)
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                }.onFailure { error ->
                    val message = safeErrorMessage(
                        error,
                        localized("Не удалось экспортировать vCard", "Failed to export vCard")
                    )
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                }
            }
        }
    }

    fun importVCardFromUri(uri: Uri) {
        val existingSnapshot = _uiState.value.allContacts
        viewModelScope.launch {
            backupGuard.runOrSkip {
                _isBackupBusy.value = true
                val result = try {
                    runCatchingCancellable {
                        withContext(Dispatchers.IO) {
                            val resolver = getApplication<Application>().contentResolver
                            val inputStream = resolver.openInputStream(uri)
                                ?: throw IOException("Unable to open selected file")
                            val rawBytes = inputStream.use { readBoundedVCardBytes(it) }
                            val parsed = VCardParser.parse(rawBytes)
                            importContactsWithDedupe(parsed, existingSnapshot)
                        }
                    }
                } finally {
                    _isBackupBusy.value = false
                }
                result.onSuccess { summary ->
                    val message = formatImportMessage(getStringRes(R.string.vcard_imported), summary)
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                    if (summary.inserted > 0) {
                        refreshContacts()
                    }
                }.onFailure { error ->
                    val message = safeErrorMessage(
                        error,
                        localized("Не удалось импортировать vCard", "Failed to import vCard")
                    )
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                }
            }
        }
    }

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        val contactsSnapshot = _uiState.value.allContacts
        val job = viewModelScope.launch {
            val executed = backupGuard.runOrSkip {
                _isBackupBusy.value = true
                val result = try {
                    runCatchingCancellable {
                        syncController.exportToSaf(uri, contactsSnapshot, passphraseCopy).getOrThrow()
                    }
                } finally {
                    passphraseCopy.fill('\u0000')
                    _isBackupBusy.value = false
                }
                result.onSuccess {
                    val message = getStringRes(R.string.vault_exported)
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                }.onFailure { error ->
                    val message = safeErrorMessage(
                        error,
                        localized("Не удалось сохранить архив", "Failed to save encrypted backup")
                    )
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        val existingSnapshot = _uiState.value.allContacts
        val job = viewModelScope.launch {
            val executed = backupGuard.runOrSkip {
                _isBackupBusy.value = true
                val result = try {
                    runCatchingCancellable {
                        val contacts = syncController.importFromSaf(uri, passphraseCopy).getOrThrow()
                        withContext(Dispatchers.IO) {
                            importContactsWithDedupe(contacts, existingSnapshot)
                        }
                    }
                } finally {
                    passphraseCopy.fill('\u0000')
                    _isBackupBusy.value = false
                }
                result.onSuccess { summary ->
                    val message = formatImportMessage(getStringRes(R.string.vault_imported), summary)
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                    if (summary.inserted > 0) {
                        refreshContacts()
                    }
                }.onFailure { error ->
                    val message = safeErrorMessage(
                        error,
                        localized("Не удалось импортировать архив", "Failed to import encrypted backup")
                    )
                    _backupStatusMessage.value = message
                    postSnackbar(message)
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun saveSafFolder(uri: Uri?) {
        syncController.saveSafFolderUri(uri)
        refreshSyncSetupState()
        if (uri != null) {
            postSnackbar(getStringRes(R.string.saf_folder_saved))
        }
    }

    fun syncNowWithSaf(passphrase: CharArray?) {
        val passphraseCopy = passphrase?.copyOf()
        passphrase?.fill('\u0000')
        if (passphraseCopy == null || passphraseCopy.isEmpty()) {
            passphraseCopy?.fill('\u0000')
            val errorMsg = getStringRes(R.string.sync_failed)
            postSnackbar(errorMsg)
            refreshSyncSetupState(inlineError = errorMsg)
            return
        }
        if (syncController.getSavedSafFolderUri() == null) {
            passphraseCopy.fill('\u0000')
            val errorMsg = getStringRes(R.string.sync_failed)
            postSnackbar(errorMsg)
            refreshSyncSetupState(inlineError = errorMsg)
            return
        }
        val contactsSnapshot = _uiState.value.allContacts
        val job = viewModelScope.launch {
            val executed = safSyncGuard.runOrSkip {
                _syncSetupState.update { it.copy(isBusy = true, inlineError = null) }
                val outcomeResult = try {
                    runCatchingCancellable {
                        syncController.syncWithSafBridge(contactsSnapshot, passphraseCopy)
                    }
                } finally {
                    passphraseCopy.fill('\u0000')
                }
                val outcome = outcomeResult.getOrElse { error ->
                    _syncSetupState.update { it.copy(isBusy = false) }
                    val message = getStringRes(R.string.sync_failed)
                    postSnackbar(message)
                    refreshSyncSetupState(
                        passphraseConfigured = true,
                        inlineError = safeErrorMessage(error, message)
                    )
                    return@runOrSkip
                }
                val (syncResult, mergedContacts) = outcome
                when (syncResult) {
                    is SyncResult.Success -> {
                        val applySummary = runCatchingCancellable {
                            withContext(Dispatchers.IO) {
                                applyMergedSyncContacts(contactsSnapshot, mergedContacts)
                            }
                        }.getOrElse {
                            ImportSummary()
                        }
                        val baseMessage = getStringRes(R.string.sync_completed)
                        val message = if (
                            applySummary.inserted > 0 ||
                            applySummary.updated > 0 ||
                            applySummary.skippedDuplicates > 0 ||
                            applySummary.failed > 0
                        ) {
                            formatImportMessage(baseMessage, applySummary)
                        } else {
                            baseMessage
                        }
                        postSnackbar(message)
                        refreshSyncSetupState(passphraseConfigured = true, inlineError = null)
                        refreshContacts()
                    }

                    is SyncResult.Skipped -> {
                        val reason = sanitizeUiMessage(
                            syncResult.reason,
                            localized("Синхронизация пропущена", "Sync skipped")
                        )
                        postSnackbar(reason)
                        refreshSyncSetupState(passphraseConfigured = true, inlineError = reason)
                    }

                    is SyncResult.Failure -> {
                        val message = getStringRes(R.string.sync_failed)
                        postSnackbar(message)
                        refreshSyncSetupState(
                            passphraseConfigured = true,
                            inlineError = sanitizeUiMessage(syncResult.message, message)
                        )
                    }
                }
            }
            if (executed == null) {
                passphraseCopy.fill('\u0000')
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun toggleWifiOnly(enabled: Boolean) {
        syncController.setWifiOnly(enabled)
        refreshSyncSetupState()
    }

    fun toggleChargingOnly(enabled: Boolean) {
        syncController.setChargingOnly(enabled)
        refreshSyncSetupState()
    }

    fun disconnectSync() {
        syncController.saveSafFolderUri(null)
        syncController.saveProvider(null)
        refreshSyncSetupState(passphraseConfigured = false, inlineError = null)
    }

    fun clearAuditLog() {
        viewModelScope.launch {
            syncController.clearAuditLog()
        }
    }

    fun refreshSyncSetupState(
        passphraseConfigured: Boolean = _syncSetupState.value.passphraseConfigured,
        inlineError: String? = null
    ) {
        viewModelScope.launch {
            _syncSetupState.value = syncController.buildSyncSetupUiState(
                passphraseConfigured = passphraseConfigured,
                inlineError = inlineError
            )
        }
    }

    fun showOAuthNotConfiguredMessage() {
        postSnackbar(getStringRes(R.string.oauth_not_configured))
    }

    fun loadSimContacts() {
        val existingContacts = _uiState.value.allContacts
        viewModelScope.launch {
            simLoadGuard.runOrSkip {
                _isSimLoading.value = true
                val result = try {
                    runCatchingCancellable {
                        withContext(Dispatchers.IO) {
                            SimContactsReader(getApplication<Application>())
                                .readContacts(existingContacts)
                        }
                    }.getOrElse { error ->
                        SimReadResult.Unavailable(
                            safeErrorMessage(error, getStringRes(R.string.sim_import_unavailable_desc))
                        )
                    }
                } finally {
                    _isSimLoading.value = false
                }
                _simReadResult.value = result
            }
        }
    }

    fun importSimContacts(items: List<SimContactItem>) {
        if (items.isEmpty()) return
        val existingSnapshot = _uiState.value.allContacts
        viewModelScope.launch {
            simImportGuard.runOrSkip {
                val summary = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        val knownKeys = existingSnapshot.mapTo(HashSet(), ::contactDedupKey)
                        val knownPhones = existingSnapshot
                            .flatMap(::normalizedPhonesOf)
                            .toMutableSet()
                        var inserted = 0
                        var skippedDuplicates = 0
                        var failed = 0
                        for (item in items) {
                            val cleanPhone = item.phone.trim()
                            if (cleanPhone.isEmpty()) {
                                failed++
                                continue
                            }
                            val cleanName = item.name.trim()
                            val record = ContactRecord(
                                id = 0L,
                                displayName = cleanName,
                                phones = listOf(cleanPhone),
                                phoneEntries = listOf(
                                    PhoneEntry(
                                        number = cleanPhone,
                                        type = ContactFieldType.MOBILE,
                                        isPrimary = true
                                    )
                                )
                            )
                            val key = contactDedupKey(record)
                            val normPhone = PhoneNormalizer.normalize(cleanPhone) ?: cleanPhone
                            val isDup = key in knownKeys || (cleanName.isEmpty() && normPhone in knownPhones)
                            if (isDup) {
                                skippedDuplicates++
                                continue
                            }
                            if (writeManager.createContact(record) is WriteResult.Success) {
                                inserted++
                                knownKeys.add(key)
                                knownPhones.add(normPhone)
                            } else {
                                failed++
                            }
                        }
                        ImportSummary(
                            inserted = inserted,
                            skippedDuplicates = skippedDuplicates,
                            failed = failed
                        )
                    }
                }.getOrElse {
                    ImportSummary(failed = items.size)
                }
                val baseMessage = getApplication<Application>().getString(
                    R.string.sim_contacts_imported,
                    summary.inserted
                )
                val message = formatImportMessage(
                    baseMessage,
                    summary,
                    includeInsertedCount = false
                )
                postSnackbar(message)
                if (summary.inserted > 0) {
                    refreshContacts()
                }
            }
        }
    }

    fun syncBirthdaysToCalendar() {
        val contactsSnapshot = _uiState.value.allContacts
        val year = LocalDate.now().year
        viewModelScope.launch {
            birthdaySyncGuard.runOrSkip {
                val syncedCount = runCatchingCancellable {
                    withContext(Dispatchers.IO) {
                        BirthdayCalendarSyncManager(
                            resolver = getApplication<Application>().contentResolver,
                            context = getApplication<Application>()
                        ).syncAllBirthdays(contactsSnapshot, year)
                    }
                }.getOrDefault(0)
                val message = if (syncedCount > 0) {
                    getApplication<Application>().getString(R.string.birthdays_synced, syncedCount)
                } else {
                    getStringRes(R.string.birthdays_sync_unavailable)
                }
                postSnackbar(message)
            }
        }
    }

    fun onSupportBannerLater() {
        val now = System.currentTimeMillis()
        supportPrefs.edit { putLong(KEY_SUPPORT_LAST_SHOWN_OR_LATER_MILLIS, now) }
        _showSupportBanner.value = false
    }

    fun onSupportBannerDismissForever() {
        supportPrefs.edit { putBoolean(KEY_SUPPORT_DISMISSED_FOREVER, true) }
        _showSupportBanner.value = false
    }

    private fun recordLaunchAndEvaluateSupportBanner() {
        val nextCount = supportPrefs.getInt(KEY_SUPPORT_LAUNCH_COUNT, 0) + 1
        supportPrefs.edit { putInt(KEY_SUPPORT_LAUNCH_COUNT, nextCount) }
        val dismissedForever = supportPrefs.getBoolean(KEY_SUPPORT_DISMISSED_FOREVER, false)
        val lastShownOrLater = supportPrefs.getLong(KEY_SUPPORT_LAST_SHOWN_OR_LATER_MILLIS, 0L)
        val elapsed = System.currentTimeMillis() - lastShownOrLater
        _showSupportBanner.value = !dismissedForever &&
            nextCount >= MIN_LAUNCHES_FOR_SUPPORT_BANNER &&
            elapsed >= SUPPORT_COOLDOWN_MILLIS
    }

    fun clearSnackbar() {
        _uiState.update { state ->
            if (state.pendingSnackbarMessage == null && !state.snackbarIsUndoable) {
                state
            } else {
                state.copy(pendingSnackbarMessage = null, snackbarIsUndoable = false)
            }
        }
    }

    private fun recomputeSectionsAsync() {
        filterJob?.cancel()
        val snapshot = _uiState.value
        val attentionIds = cachedAttentionIds
        filterJob = viewModelScope.launch {
            val computed = withContext(Dispatchers.Default) {
                val sections = ContactsSearchFilter.buildSections(
                    contacts = snapshot.allContacts,
                    query = snapshot.searchQuery,
                    filter = snapshot.activeFilter,
                    selectedGroupTitle = snapshot.selectedGroupTitle,
                    selectedAccountKey = snapshot.selectedAccountKey,
                    sortByLastName = snapshot.sortByLastName,
                    attentionIds = attentionIds
                )
                ComputedSections(
                    sections = sections,
                    sectionLetters = sections.map(ContactSection::key),
                    visibleCount = sections.sumOf { it.items.size }
                )
            }
            _uiState.update { state ->
                if (state.allContacts !== snapshot.allContacts ||
                    state.searchQuery != snapshot.searchQuery ||
                    state.activeFilter != snapshot.activeFilter ||
                    state.selectedGroupTitle != snapshot.selectedGroupTitle ||
                    state.selectedAccountKey != snapshot.selectedAccountKey ||
                    state.sortByLastName != snapshot.sortByLastName
                ) {
                    state
                } else {
                    state.copy(
                        sections = computed.sections,
                        sectionLetters = computed.sectionLetters,
                        visibleCount = computed.visibleCount
                    )
                }
            }
        }
    }

    private fun purgeExpiredTrashAsync() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatchingCancellable {
                undoRepository.purgeExpiredTrash()
            }
        }
    }

    private fun hasReadContactsPermission(): Boolean =
        runCatching {
            ContextCompat.checkSelfPermission(
                getApplication<Application>(),
                Manifest.permission.READ_CONTACTS
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    private fun hasWriteContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            getApplication<Application>(),
            Manifest.permission.WRITE_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

    private fun deleteContactPhoto(rawContactId: Long): Boolean {
        if (rawContactId <= 0L) return false
        val resolver = getApplication<Application>().contentResolver
        return runCatchingCancellable {
            resolver.delete(
                ContactsContract.Data.CONTENT_URI,
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(rawContactId.toString(), ContactsContract.CommonDataKinds.Photo.CONTENT_ITEM_TYPE)
            ) > 0
        }.getOrDefault(false)
    }

    private fun importContactsWithDedupe(
        candidates: List<ContactRecord>,
        existing: List<ContactRecord>
    ): ImportSummary {
        val knownKeys = existing.mapTo(HashSet(), ::contactDedupKey)
        val knownPhones = existing.flatMap(::normalizedPhonesOf).toMutableSet()
        var inserted = 0
        var skippedDuplicates = 0
        var failed = 0
        for (contact in candidates) {
            if (isContactEmpty(contact)) {
                failed++
                continue
            }
            val phones = normalizedPhonesOf(contact)
            val key = contactDedupKey(contact)
            val isDup = key in knownKeys || (contact.displayName.isBlank() && phones.isNotEmpty() && phones.all { it in knownPhones })
            if (isDup) {
                skippedDuplicates++
                continue
            }
            if (writeManager.createContact(contact) is WriteResult.Success) {
                inserted++
                knownKeys.add(key)
                knownPhones.addAll(phones)
            } else {
                failed++
            }
        }
        return ImportSummary(
            inserted = inserted,
            skippedDuplicates = skippedDuplicates,
            failed = failed
        )
    }

    private fun applyMergedSyncContacts(
        existingContacts: List<ContactRecord>,
        mergedContacts: List<ContactRecord>
    ): ImportSummary {
        if (mergedContacts.isEmpty()) return ImportSummary()
        val existingById = existingContacts.associateBy(ContactRecord::id)
        val knownKeys = existingContacts.mapTo(HashSet(), ::contactDedupKey)
        val knownPhones = existingContacts.flatMap(::normalizedPhonesOf).toMutableSet()
        var inserted = 0
        var updated = 0
        var skippedDuplicates = 0
        var failed = 0

        for (merged in mergedContacts) {
            if (isContactEmpty(merged)) {
                failed++
                continue
            }
            val existing = existingById[merged.id]
            if (existing != null && contactsShareIdentity(existing, merged)) {
                if (!hasSyncedFieldsChanged(existing, merged)) {
                    continue
                }
                val toUpdate = merged.copy(
                    id = existing.id,
                    rawContactId = existing.rawContactId,
                    accountName = existing.accountName,
                    accountType = existing.accountType,
                    photoUri = existing.photoUri,
                    ringtoneUri = existing.ringtoneUri,
                    groups = if (merged.groups.isEmpty()) existing.groups else merged.groups,
                    tags = if (merged.tags.isEmpty()) existing.tags else merged.tags
                )
                if (writeManager.updateContactResult(toUpdate) is WriteResult.Success) {
                    updated++
                    knownKeys.add(contactDedupKey(toUpdate))
                    knownPhones.addAll(normalizedPhonesOf(toUpdate))
                } else {
                    failed++
                }
            } else {
                val phones = normalizedPhonesOf(merged)
                val key = contactDedupKey(merged)
                val isDup = key in knownKeys || (merged.displayName.isBlank() && phones.isNotEmpty() && phones.all { it in knownPhones })
                if (isDup) {
                    skippedDuplicates++
                    continue
                }
                if (writeManager.createContact(merged.copy(id = 0L)) is WriteResult.Success) {
                    inserted++
                    knownKeys.add(key)
                    knownPhones.addAll(phones)
                } else {
                    failed++
                }
            }
        }
        return ImportSummary(
            inserted = inserted,
            updated = updated,
            skippedDuplicates = skippedDuplicates,
            failed = failed
        )
    }

    private fun contactsShareIdentity(existing: ContactRecord, candidate: ContactRecord): Boolean {
        val existingName = existing.displayName.trim().lowercase(Locale.ROOT)
        val candidateName = candidate.displayName.trim().lowercase(Locale.ROOT)
        if (existingName.isNotEmpty() && existingName == candidateName) return true
        val existingPhones = normalizedPhonesOf(existing).toSet()
        val candidatePhones = normalizedPhonesOf(candidate)
        if (existingPhones.isNotEmpty() && candidatePhones.any { it in existingPhones }) return true
        val existingEmails = normalizedEmailsOf(existing).toSet()
        val candidateEmails = normalizedEmailsOf(candidate)
        return existingEmails.isNotEmpty() && candidateEmails.any { it in existingEmails }
    }

    private fun hasSyncedFieldsChanged(existing: ContactRecord, merged: ContactRecord): Boolean {
        if (existing.displayName.trim() != merged.displayName.trim()) return true
        if (normalizedPhonesOf(existing) != normalizedPhonesOf(merged)) return true
        if (normalizedEmailsOf(existing) != normalizedEmailsOf(merged)) return true
        if (existing.note.trim() != merged.note.trim()) return true
        if (existing.organization.trim() != merged.organization.trim()) return true
        if (existing.title.trim() != merged.title.trim()) return true
        if (existing.birthday?.trim().orEmpty() != merged.birthday?.trim().orEmpty()) return true
        if (existing.favorite != merged.favorite) return true
        if (existing.addresses != merged.addresses) return true
        return existing.websites != merged.websites
    }

    private fun needsHygieneAttention(contact: ContactRecord): Boolean {
        val hasPhoneFix = contact.effectivePhones().any { entry ->
            val raw = entry.number
            if (raw.isBlank()) return@any false
            val normalized = PhoneNormalizer.normalize(raw) ?: return@any false
            normalized != raw
        }
        if (hasPhoneFix) return true

        val rawName = contact.displayName
        if (rawName.isNotBlank() && NameAndNoteNormalizer.suggest(rawName).score > 0) {
            return true
        }

        return contact.effectivePhones().none { it.number.isNotBlank() } &&
            contact.effectiveEmails().none { it.address.isNotBlank() }
    }

    private fun isContactEmpty(contact: ContactRecord): Boolean =
        contact.displayName.isBlank() &&
            contact.effectivePhones().none { it.number.isNotBlank() } &&
            contact.effectiveEmails().none { it.address.isNotBlank() }

    private fun normalizedPhonesOf(contact: ContactRecord): List<String> =
        contact.effectivePhones()
            .mapNotNull { entry ->
                PhoneNormalizer.normalize(entry.number) ?: entry.number.trim().takeIf(String::isNotEmpty)
            }
            .distinct()
            .sorted()

    private fun normalizedEmailsOf(contact: ContactRecord): List<String> =
        contact.effectiveEmails()
            .mapNotNull { entry ->
                entry.address.trim().lowercase(Locale.ROOT).takeIf(String::isNotEmpty)
            }
            .distinct()
            .sorted()

    private fun contactDedupKey(contact: ContactRecord): String {
        val normName = contact.displayName.trim().lowercase(Locale.ROOT)
        val phones = normalizedPhonesOf(contact).joinToString(",")
        val emails = normalizedEmailsOf(contact).joinToString(",")
        return "$normName|$phones|$emails"
    }

    private fun formatImportMessage(
        baseTitle: String,
        summary: ImportSummary,
        includeInsertedCount: Boolean = true
    ): String {
        val parts = buildList {
            if (includeInsertedCount) {
                add(
                    getQuantityStringRes(
                        R.plurals.imported_contacts_plural,
                        summary.inserted,
                        summary.inserted
                    )
                )
            }
            if (summary.updated > 0) {
                add(localized("обновлено: ${summary.updated}", "updated: ${summary.updated}"))
            }
            if (summary.skippedDuplicates > 0) {
                add(
                    getQuantityStringRes(
                        R.plurals.skipped_duplicates_plural,
                        summary.skippedDuplicates,
                        summary.skippedDuplicates
                    )
                )
            }
            if (summary.failed > 0) {
                add(localized("пропущено: ${summary.failed}", "skipped: ${summary.failed}"))
            }
        }
        return if (parts.isEmpty()) baseTitle else "$baseTitle (${parts.joinToString(", ")})"
    }

    private fun resolveRawContactId(contactId: Long): Long? {
        if (contactId <= 0L) return null
        val resolver = getApplication<Application>().contentResolver
        return runCatching {
            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(contactId.toString()),
                "${ContactsContract.RawContacts._ID} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } else null
            }
        }.getOrNull()
    }

    private fun readBoundedVCardBytes(stream: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            if (read > VCardParser.MAX_VCARD_BYTES - total) {
                throw IOException("vCard file exceeds maximum allowed size")
            }
            total += read
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun postSnackbar(message: String, isUndoable: Boolean = false) {
        _uiState.update {
            it.copy(
                pendingSnackbarMessage = message,
                snackbarIsUndoable = isUndoable
            )
        }
    }

    private fun getStringRes(resId: Int): String =
        getApplication<Application>().getString(resId)

    private fun getQuantityStringRes(resId: Int, quantity: Int, vararg formatArgs: Any): String =
        getApplication<Application>().resources.getQuantityString(resId, quantity, *formatArgs)

    private fun safeErrorMessage(error: Throwable, fallback: String): String =
        sanitizeUiMessage(error.message, fallback)

    private fun sanitizeUiMessage(raw: String?, fallback: String): String {
        if (raw == ContactsSystemWriteManager.ERROR_WRITE_PERMISSION_DENIED) {
            return localized(
                "Требуется разрешение на изменение контактов",
                "Permission to modify contacts is required"
            )
        }
        return sanitizeContactsUiErrorMessage(
            raw = raw,
            fallback = fallback,
            isRussian = Locale.getDefault().language == "ru"
        )
    }

    private fun localized(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

    private data class ImportSummary(
        val inserted: Int = 0,
        val updated: Int = 0,
        val skippedDuplicates: Int = 0,
        val failed: Int = 0
    )

    private data class ComputedSections(
        val sections: List<ContactSection>,
        val sectionLetters: List<String>,
        val visibleCount: Int
    )

    private data class ComputedContacts(
        val hasSelectedAccount: Boolean,
        val effectiveFilter: ContactFilter,
        val effectiveAccountKey: String?,
        val validIds: Set<Long>,
        val attentionIds: Set<Long>,
        val hygieneAttentionCount: Int,
        val duplicateClusters: List<DuplicateCluster>,
        val favoritesCount: Int,
        val birthdayCount: Int,
        val sections: List<ContactSection>,
        val sectionLetters: List<String>,
        val visibleCount: Int
    )

    private companion object {
        const val UNDO_FAVORITE = "favorite"
        const val UNDO_EDIT = "edit"
        const val UNDO_DELETE = "delete"
        const val UNDO_MERGE = "merge"
        const val UNDO_CLEANUP = "cleanup"
        const val NEW_CONTACT_GUARD_KEY = -1L
        const val IO_BUFFER_BYTES = 8 * 1024
        const val CONTACTS_PREFS_NAME = "pharos_contacts_prefs"
        const val KEY_SORT_BY_LAST_NAME = "sort_by_last_name"
        const val KEY_SELECTED_ACCOUNT_KEY = "selected_account_key"
        const val SUPPORT_PREFS_NAME = "pharos_support_prefs"
        const val KEY_SUPPORT_DISMISSED_FOREVER = "dismissed_forever"
        const val KEY_SUPPORT_LAST_SHOWN_OR_LATER_MILLIS = "last_shown_or_later_millis"
        const val KEY_SUPPORT_LAUNCH_COUNT = "launch_count"
        const val MIN_LAUNCHES_FOR_SUPPORT_BANNER = 5
        const val SUPPORT_COOLDOWN_MILLIS = 30L * 24L * 60L * 60L * 1000L
    }
}
