package team.pharos.contacts.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import team.pharos.common.NameAndNoteNormalizer
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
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
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.ui.SyncSetupUiState

class ContactsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ContactsRepository(application.contentResolver)
    private val writeManager = ContactsSystemWriteManager(application.contentResolver)
    private val database = PharosContactsDatabase.getInstance(application)
    private val dao = database.contactsDao()
    private val undoRepository = ContactUndoRepository(dao)
    val syncController = ContactsSyncController(application)

    private val _uiState = MutableStateFlow(ContactsUiState())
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
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = emptySet()
        )

    @Volatile
    private var cachedAttentionIds: Set<Long> = emptySet()
    private var refreshJob: Job? = null
    private var filterJob: Job? = null

    init {
        undoRepository.observeUndoHistory()
            .onEach { history ->
                _uiState.update { it.copy(canUndo = history.isNotEmpty()) }
            }
            .launchIn(viewModelScope)
        refreshSyncSetupState()
        recordLaunchAndEvaluateSupportBanner()
    }

    fun selectTab(tab: PharosContactsTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun onPermissionStatusChanged(status: ContactsPermissionStatus) {
        _uiState.update { state ->
            state.copy(
                permissionStatus = status,
                isLoading = if (status == ContactsPermissionStatus.GRANTED) state.isLoading else false
            )
        }
        if (status == ContactsPermissionStatus.GRANTED) {
            refreshContacts()
        }
    }

    fun refreshContacts() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val result = repository.loadAll()) {
                is ContactsLoadResult.Loaded -> {
                    val snapshot = _uiState.value
                    val computed = withContext(Dispatchers.Default) {
                        val contacts = result.contacts
                        val attentionIds = contacts.asSequence()
                            .filter(ContactsSearchFilter::needsAttention)
                            .mapTo(HashSet(), ContactRecord::id)
                        val duplicateClusters = DuplicateDetector.findClusters(contacts)
                        val favoritesCount = contacts.count(ContactRecord::favorite)
                        val birthdayCount = contacts.count { !it.birthday.isNullOrBlank() }
                        val sections = ContactsSearchFilter.buildSections(
                            contacts = contacts,
                            query = snapshot.searchQuery,
                            filter = snapshot.activeFilter,
                            selectedGroupTitle = snapshot.selectedGroupTitle,
                            selectedAccountKey = snapshot.selectedAccountKey,
                            sortByLastName = snapshot.sortByLastName,
                            attentionIds = attentionIds
                        )
                        ComputedContacts(
                            attentionIds = attentionIds,
                            duplicateClusters = duplicateClusters,
                            favoritesCount = favoritesCount,
                            birthdayCount = birthdayCount,
                            sections = sections
                        )
                    }
                    cachedAttentionIds = computed.attentionIds
                    _duplicateClusters.value = computed.duplicateClusters
                    val validIds = result.contacts.mapTo(HashSet(), ContactRecord::id)
                    _uiState.update { state ->
                        val nextSelected = state.selectedIds.intersect(validIds)
                        state.copy(
                            isLoading = false,
                            errorMessage = null,
                            permissionStatus = ContactsPermissionStatus.GRANTED,
                            allContacts = result.contacts,
                            groups = result.groups,
                            accounts = result.accounts,
                            sections = computed.sections,
                            sectionLetters = computed.sections.map(ContactSection::key),
                            visibleCount = computed.sections.sumOf { it.items.size },
                            favoritesCount = computed.favoritesCount,
                            needsAttentionCount = computed.attentionIds.size,
                            duplicateClusterCount = computed.duplicateClusters.size,
                            birthdayCount = computed.birthdayCount,
                            selectedIds = nextSelected,
                            isMultiSelectActive = nextSelected.isNotEmpty()
                        )
                    }
                    val latest = _uiState.value
                    if (latest.searchQuery != snapshot.searchQuery ||
                        latest.activeFilter != snapshot.activeFilter ||
                        latest.selectedGroupTitle != snapshot.selectedGroupTitle ||
                        latest.selectedAccountKey != snapshot.selectedAccountKey ||
                        latest.sortByLastName != snapshot.sortByLastName
                    ) {
                        recomputeSectionsAsync()
                    }
                }

                ContactsLoadResult.PermissionRequired -> {
                    _uiState.update { state ->
                        val nextPermission = if (state.permissionStatus == ContactsPermissionStatus.PERMANENTLY_DENIED) {
                            ContactsPermissionStatus.PERMANENTLY_DENIED
                        } else {
                            ContactsPermissionStatus.DENIED_CAN_RETRY
                        }
                        state.copy(
                            isLoading = false,
                            permissionStatus = nextPermission,
                            errorMessage = null
                        )
                    }
                }

                is ContactsLoadResult.Error -> {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        recomputeSectionsAsync()
    }

    fun selectFilter(
        filter: ContactFilter,
        groupTitle: String? = null,
        accountKey: String? = null
    ) {
        _uiState.update { state ->
            state.copy(
                activeFilter = filter,
                selectedGroupTitle = if (filter == ContactFilter.GROUP) groupTitle else null,
                selectedAccountKey = if (filter == ContactFilter.ACCOUNT) accountKey else null
            )
        }
        recomputeSectionsAsync()
    }

    fun toggleSortByLastName() {
        _uiState.update { it.copy(sortByLastName = !it.sortByLastName) }
        recomputeSectionsAsync()
    }

    fun toggleSelection(contactId: Long) {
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
        _uiState.update { state ->
            val visibleIds = state.sections.flatMapTo(LinkedHashSet()) { section ->
                section.items.map { it.contact.id }
            }
            state.copy(
                selectedIds = visibleIds,
                isMultiSelectActive = visibleIds.isNotEmpty()
            )
        }
    }

    fun clearSelection() {
        _uiState.update { state ->
            state.copy(
                selectedIds = emptySet(),
                isMultiSelectActive = false
            )
        }
    }

    fun toggleFavorite(contact: ContactRecord) {
        viewModelScope.launch {
            val updated = contact.copy(favorite = !contact.favorite)
            val result = withContext(Dispatchers.IO) {
                writeManager.updateContactResult(updated)
            }
            when (result) {
                is WriteResult.Success -> {
                    withContext(Dispatchers.IO) {
                        undoRepository.recordUndo(UNDO_FAVORITE, contact)
                    }
                    val message = if (updated.favorite) {
                        localized("Добавлено в избранное", "Added to favorites")
                    } else {
                        localized("Убрано из избранного", "Removed from favorites")
                    }
                    _uiState.update { it.copy(pendingSnackbarMessage = message) }
                    refreshContacts()
                }

                is WriteResult.Failure -> {
                    _uiState.update { it.copy(pendingSnackbarMessage = result.message) }
                }
            }
        }
    }

    fun setSelectedFavorite(favorite: Boolean) {
        val state = _uiState.value
        val targets = state.allContacts.filter { it.id in state.selectedIds }
        if (targets.isEmpty()) return

        viewModelScope.launch {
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
                if (favorite) {
                    localized(
                        "В избранное: ${succeededOriginals.size}",
                        "Added to favorites: ${succeededOriginals.size}"
                    )
                } else {
                    localized(
                        "Убрано из избранного: ${succeededOriginals.size}",
                        "Removed from favorites: ${succeededOriginals.size}"
                    )
                }
            } else {
                localized("Изменений нет", "No changes applied")
            }
            _uiState.update { it.copy(pendingSnackbarMessage = message) }
            if (succeededOriginals.isNotEmpty()) {
                refreshContacts()
            }
        }
    }

    fun deleteSelectedToTrash() {
        val state = _uiState.value
        val targets = state.allContacts.filter { it.id in state.selectedIds }
        if (targets.isEmpty()) return

        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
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

            clearSelection()
            val message = if (deleted.isNotEmpty()) {
                localized(
                    "Перемещено в корзину: ${deleted.size}",
                    "Moved to trash: ${deleted.size}"
                )
            } else {
                localized("Не удалось удалить контакты", "Failed to delete contacts")
            }
            _uiState.update { it.copy(pendingSnackbarMessage = message) }
            if (deleted.isNotEmpty()) {
                refreshContacts()
            }
        }
    }

    fun saveContact(contact: ContactRecord, photoBytes: ByteArray?) {
        viewModelScope.launch {
            val isCreate = contact.id <= 0L
            val originalSnapshot = if (!isCreate) {
                _uiState.value.allContacts.firstOrNull { it.id == contact.id } ?: contact
            } else {
                null
            }
            val result = withContext(Dispatchers.IO) {
                val writeResult = if (isCreate) {
                    writeManager.createContact(contact)
                } else {
                    writeManager.updateContactResult(contact)
                }
                if (writeResult is WriteResult.Success) {
                    if (originalSnapshot != null) {
                        undoRepository.recordUndo(UNDO_EDIT, originalSnapshot)
                    }
                    if (photoBytes != null && photoBytes.isNotEmpty()) {
                        val targetContactId = if (writeResult.contactId > 0L) {
                            writeResult.contactId
                        } else {
                            contact.id
                        }
                        val rawContactId = contact.rawContactId?.takeIf { it > 0L }
                            ?: resolveRawContactId(targetContactId)
                        if (rawContactId != null) {
                            writeManager.updateContactPhoto(rawContactId, photoBytes)
                        }
                    }
                }
                writeResult
            }
            when (result) {
                is WriteResult.Success -> {
                    val savedMsg = getApplication<Application>().getString(R.string.contact_saved)
                    _uiState.update { it.copy(pendingSnackbarMessage = savedMsg) }
                    refreshContacts()
                }

                is WriteResult.Failure -> {
                    _uiState.update { it.copy(pendingSnackbarMessage = result.message) }
                }
            }
        }
    }

    fun deleteContactToTrash(contact: ContactRecord) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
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
            val message = if (deleted) {
                getApplication<Application>().getString(R.string.contact_deleted)
            } else {
                localized("Не удалось удалить контакт", "Failed to delete contact")
            }
            _uiState.update { it.copy(pendingSnackbarMessage = message) }
            if (deleted) {
                refreshContacts()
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
            _uiState.update { it.copy(pendingSnackbarMessage = message) }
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
            _uiState.update { it.copy(pendingSnackbarMessage = message) }
            if (updated) {
                refreshContacts()
            }
        }
    }

    fun undoLastAction() {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val entry = undoRepository.popLatestUndo() ?: return@withContext null
                val (operationType, contacts) = entry
                var restoredCount = 0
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
                        restoredCount++
                    }
                }
                restoredCount to contacts.size
            } ?: return@launch

            val (restoredCount, totalCount) = outcome
            val message = if (restoredCount > 0) {
                localized(
                    "Отменено изменений: $restoredCount из $totalCount",
                    "Undone: $restoredCount of $totalCount"
                )
            } else {
                localized("Не удалось отменить действие", "Failed to undo action")
            }
            _uiState.update { it.copy(pendingSnackbarMessage = message) }
            if (restoredCount > 0) {
                refreshContacts()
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
                postSnackbar(getStringRes(R.string.hygiene_applied))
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
                postSnackbar(getStringRes(R.string.hygiene_applied))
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
            val outcome = withContext(Dispatchers.IO) {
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
            when (outcome) {
                is WriteResult.Success -> {
                    postSnackbar(getStringRes(R.string.duplicates_merged))
                    refreshContacts()
                }

                is WriteResult.Failure -> {
                    postSnackbar(outcome.message)
                }
            }
        }
    }

    fun restoreTrashedContact(trashId: Long) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                val snapshot = undoRepository.restoreFromTrash(trashId)
                    ?: return@withContext WriteResult.Failure(
                        localized("Запись в корзине не найдена", "Trash item not found")
                    )
                val writeResult = writeManager.createContact(snapshot)
                if (writeResult is WriteResult.Failure) {
                    undoRepository.moveToTrash(snapshot)
                }
                writeResult
            }
            when (result) {
                is WriteResult.Success -> {
                    postSnackbar(getStringRes(R.string.trash_restored))
                    refreshContacts()
                }

                is WriteResult.Failure -> {
                    postSnackbar(result.message)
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
        if (_isBackupBusy.value) return
        val contactsSnapshot = _uiState.value.allContacts
        viewModelScope.launch {
            _isBackupBusy.value = true
            val result = try {
                withContext(Dispatchers.IO) {
                    val bytes = VCardSerializer.serialize(contactsSnapshot)
                    val resolver = getApplication<Application>().contentResolver
                    val outputStream = try {
                        resolver.openOutputStream(uri, "wt")
                    } catch (_: IllegalArgumentException) {
                        resolver.openOutputStream(uri, "w")
                    } catch (_: UnsupportedOperationException) {
                        resolver.openOutputStream(uri, "w")
                    } ?: return@withContext Result.failure(IOException("Unable to open destination file"))
                    outputStream.use { stream ->
                        stream.write(bytes)
                        stream.flush()
                    }
                    Result.success(contactsSnapshot.size)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            } finally {
                _isBackupBusy.value = false
            }
            result.onSuccess {
                val message = getStringRes(R.string.vcard_exported)
                _backupStatusMessage.value = message
                postSnackbar(message)
            }.onFailure { error ->
                val message = error.message ?: localized("Не удалось экспортировать vCard", "Failed to export vCard")
                _backupStatusMessage.value = message
                postSnackbar(message)
            }
        }
    }

    fun importVCardFromUri(uri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            val result = try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val inputStream = resolver.openInputStream(uri)
                        ?: return@withContext Result.failure(IOException("Unable to open selected file"))
                    val rawBytes = inputStream.use { readBoundedVCardBytes(it) }
                    val parsed = VCardParser.parse(rawBytes)
                    var inserted = 0
                    for (contact in parsed) {
                        if (writeManager.createContact(contact) is WriteResult.Success) {
                            inserted++
                        }
                    }
                    Result.success(inserted)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            } finally {
                _isBackupBusy.value = false
            }
            result.onSuccess {
                val message = getStringRes(R.string.vcard_imported)
                _backupStatusMessage.value = message
                postSnackbar(message)
                refreshContacts()
            }.onFailure { error ->
                val message = error.message ?: localized("Не удалось импортировать vCard", "Failed to import vCard")
                _backupStatusMessage.value = message
                postSnackbar(message)
            }
        }
    }

    fun exportVaultToUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (_isBackupBusy.value) {
            passphraseCopy.fill('\u0000')
            return
        }
        val contactsSnapshot = _uiState.value.allContacts
        val job = viewModelScope.launch {
            _isBackupBusy.value = true
            val result = try {
                syncController.exportToSaf(uri, contactsSnapshot, passphraseCopy)
            } finally {
                passphraseCopy.fill('\u0000')
                _isBackupBusy.value = false
            }
            result.onSuccess {
                val message = getStringRes(R.string.vault_exported)
                _backupStatusMessage.value = message
                postSnackbar(message)
            }.onFailure { error ->
                val message = error.message ?: localized("Не удалось сохранить архив", "Failed to save encrypted backup")
                _backupStatusMessage.value = message
                postSnackbar(message)
            }
        }
        job.invokeOnCompletion { passphraseCopy.fill('\u0000') }
    }

    fun importVaultFromUri(uri: Uri, passphrase: CharArray) {
        val passphraseCopy = passphrase.copyOf()
        passphrase.fill('\u0000')
        if (_isBackupBusy.value) {
            passphraseCopy.fill('\u0000')
            return
        }
        val job = viewModelScope.launch {
            _isBackupBusy.value = true
            val result = try {
                val importedResult = syncController.importFromSaf(uri, passphraseCopy)
                importedResult.mapCatching { contacts ->
                    withContext(Dispatchers.IO) {
                        var inserted = 0
                        for (contact in contacts) {
                            if (writeManager.createContact(contact) is WriteResult.Success) {
                                inserted++
                            }
                        }
                        inserted
                    }
                }
            } finally {
                passphraseCopy.fill('\u0000')
                _isBackupBusy.value = false
            }
            result.onSuccess {
                val message = getStringRes(R.string.vault_imported)
                _backupStatusMessage.value = message
                postSnackbar(message)
                refreshContacts()
            }.onFailure { error ->
                val message = error.message ?: localized("Не удалось импортировать архив", "Failed to import encrypted backup")
                _backupStatusMessage.value = message
                postSnackbar(message)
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
            _syncSetupState.update { it.copy(isBusy = true, inlineError = null) }
            val outcome = try {
                syncController.syncWithSafBridge(contactsSnapshot, passphraseCopy)
            } finally {
                passphraseCopy.fill('\u0000')
            }
            val (syncResult, _) = outcome
            when (syncResult) {
                is SyncResult.Success -> {
                    val message = getStringRes(R.string.sync_completed)
                    postSnackbar(message)
                    refreshSyncSetupState(passphraseConfigured = true, inlineError = null)
                    refreshContacts()
                }

                is SyncResult.Skipped -> {
                    postSnackbar(syncResult.reason)
                    refreshSyncSetupState(passphraseConfigured = true, inlineError = syncResult.reason)
                }

                is SyncResult.Failure -> {
                    val message = getStringRes(R.string.sync_failed)
                    postSnackbar(message)
                    refreshSyncSetupState(passphraseConfigured = true, inlineError = syncResult.message)
                }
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
        if (_isSimLoading.value) return
        val existingContacts = _uiState.value.allContacts
        viewModelScope.launch {
            _isSimLoading.value = true
            val result = try {
                SimContactsReader(getApplication<Application>().contentResolver)
                    .readContacts(existingContacts)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                SimReadResult.Unavailable(error.message.orEmpty())
            } finally {
                _isSimLoading.value = false
            }
            _simReadResult.value = result
        }
    }

    fun importSimContacts(items: List<SimContactItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val importedCount = withContext(Dispatchers.IO) {
                var inserted = 0
                for (item in items) {
                    val cleanPhone = item.phone.trim()
                    if (cleanPhone.isEmpty()) continue
                    val record = ContactRecord(
                        id = 0L,
                        displayName = item.name.trim(),
                        phones = listOf(cleanPhone),
                        phoneEntries = listOf(
                            PhoneEntry(
                                number = cleanPhone,
                                type = ContactFieldType.MOBILE,
                                isPrimary = true
                            )
                        )
                    )
                    if (writeManager.createContact(record) is WriteResult.Success) {
                        inserted++
                    }
                }
                inserted
            }
            val message = getApplication<Application>().getString(
                R.string.sim_contacts_imported,
                importedCount
            )
            postSnackbar(message)
            if (importedCount > 0) {
                refreshContacts()
            }
        }
    }

    fun syncBirthdaysToCalendar() {
        val contactsSnapshot = _uiState.value.allContacts
        val year = LocalDate.now().year
        viewModelScope.launch {
            val syncedCount = withContext(Dispatchers.IO) {
                BirthdayCalendarSyncManager(getApplication<Application>().contentResolver)
                    .syncAllBirthdays(contactsSnapshot, year)
            }
            val message = if (syncedCount > 0) {
                getApplication<Application>().getString(R.string.birthdays_synced, syncedCount)
            } else {
                getStringRes(R.string.birthdays_sync_unavailable)
            }
            postSnackbar(message)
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
        _uiState.update { it.copy(pendingSnackbarMessage = null) }
    }

    private fun recomputeSectionsAsync() {
        filterJob?.cancel()
        val snapshot = _uiState.value
        val attentionIds = cachedAttentionIds
        filterJob = viewModelScope.launch {
            val sections = withContext(Dispatchers.Default) {
                ContactsSearchFilter.buildSections(
                    contacts = snapshot.allContacts,
                    query = snapshot.searchQuery,
                    filter = snapshot.activeFilter,
                    selectedGroupTitle = snapshot.selectedGroupTitle,
                    selectedAccountKey = snapshot.selectedAccountKey,
                    sortByLastName = snapshot.sortByLastName,
                    attentionIds = attentionIds
                )
            }
            _uiState.update { state ->
                state.copy(
                    sections = sections,
                    sectionLetters = sections.map(ContactSection::key),
                    visibleCount = sections.sumOf { it.items.size }
                )
            }
        }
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
            total += read
            if (total > MAX_VCARD_BYTES) {
                throw IOException("vCard file exceeds maximum allowed size")
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun postSnackbar(message: String) {
        _uiState.update { it.copy(pendingSnackbarMessage = message) }
    }

    private fun getStringRes(resId: Int): String =
        getApplication<Application>().getString(resId)

    private fun localized(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

    private data class ComputedContacts(
        val attentionIds: Set<Long>,
        val duplicateClusters: List<DuplicateCluster>,
        val favoritesCount: Int,
        val birthdayCount: Int,
        val sections: List<ContactSection>
    )

    private companion object {
        const val UNDO_FAVORITE = "favorite"
        const val UNDO_EDIT = "edit"
        const val UNDO_DELETE = "delete"
        const val UNDO_MERGE = "merge"
        const val UNDO_CLEANUP = "cleanup"
        const val MAX_VCARD_BYTES = 4 * 1024 * 1024
        const val IO_BUFFER_BYTES = 8 * 1024
        const val SUPPORT_PREFS_NAME = "pharos_support_prefs"
        const val KEY_SUPPORT_DISMISSED_FOREVER = "dismissed_forever"
        const val KEY_SUPPORT_LAST_SHOWN_OR_LATER_MILLIS = "last_shown_or_later_millis"
        const val KEY_SUPPORT_LAUNCH_COUNT = "launch_count"
        const val MIN_LAUNCHES_FOR_SUPPORT_BANNER = 5
        const val SUPPORT_COOLDOWN_MILLIS = 30L * 24L * 60L * 60L * 1000L
    }
}
