package team.pharos.contacts.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.ContactRecord
import team.pharos.common.DuplicateDetector
import team.pharos.contacts.data.ContactUndoRepository
import team.pharos.contacts.data.ContactsLoadResult
import team.pharos.contacts.data.ContactsRepository
import team.pharos.contacts.data.ContactsSystemWriteManager
import team.pharos.contacts.data.PharosContactsDatabase
import team.pharos.contacts.data.WriteResult

class ContactsViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = ContactsRepository(application.contentResolver)
    private val writeManager = ContactsSystemWriteManager(application.contentResolver)
    private val database = PharosContactsDatabase.getInstance(application)
    private val dao = database.contactsDao()
    private val undoRepository = ContactUndoRepository(dao)

    private val _uiState = MutableStateFlow(ContactsUiState())
    val uiState: StateFlow<ContactsUiState> = _uiState.asStateFlow()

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
                        val duplicateCount = DuplicateDetector.findClusters(contacts).size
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
                            duplicateClusterCount = duplicateCount,
                            favoritesCount = favoritesCount,
                            birthdayCount = birthdayCount,
                            sections = sections
                        )
                    }
                    cachedAttentionIds = computed.attentionIds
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
                            duplicateClusterCount = computed.duplicateClusterCount,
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

    fun undoLastAction() {
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val entry = undoRepository.popLatestUndo() ?: return@withContext null
                val (operationType, contacts) = entry
                var restoredCount = 0
                for (contact in contacts) {
                    val result = if (operationType == UNDO_DELETE) {
                        writeManager.createContact(contact)
                    } else {
                        writeManager.updateContactResult(contact)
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

    private fun localized(ru: String, en: String): String =
        if (Locale.getDefault().language == "ru") ru else en

    private data class ComputedContacts(
        val attentionIds: Set<Long>,
        val duplicateClusterCount: Int,
        val favoritesCount: Int,
        val birthdayCount: Int,
        val sections: List<ContactSection>
    )

    private companion object {
        const val UNDO_FAVORITE = "favorite"
        const val UNDO_DELETE = "delete"
    }
}
