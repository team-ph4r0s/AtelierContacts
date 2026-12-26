package team.pharos.contacts.ui

import androidx.compose.runtime.Immutable
import team.pharos.common.ContactAccountInfo
import team.pharos.common.ContactGroupInfo
import team.pharos.common.ContactRecord

enum class PharosContactsTab { CONTACTS, HYGIENE, BIRTHDAYS, SETTINGS }

enum class ContactsPermissionStatus {
    NOT_REQUESTED,
    GRANTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED
}

enum class ContactFilter { ALL, FAVORITES, NEEDS_ATTENTION, GROUP, ACCOUNT }

@Immutable
data class ContactsHighlightRange(
    val start: Int,
    val endExclusive: Int
)

@Immutable
data class FilteredContactItem(
    val contact: ContactRecord,
    val primaryPhone: String?,
    val sectionKey: String,
    val nameMatches: List<ContactsHighlightRange> = emptyList(),
    val phoneMatches: List<ContactsHighlightRange> = emptyList(),
    val needsAttention: Boolean = false
)

@Immutable
data class ContactSection(
    val key: String,
    val items: List<FilteredContactItem>
)

@Immutable
data class ContactsUiState(
    val activeTab: PharosContactsTab = PharosContactsTab.CONTACTS,
    val permissionStatus: ContactsPermissionStatus = ContactsPermissionStatus.NOT_REQUESTED,
    val canWriteContacts: Boolean = true,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val allContacts: List<ContactRecord> = emptyList(),
    val groups: List<ContactGroupInfo> = emptyList(),
    val accounts: List<ContactAccountInfo> = emptyList(),
    val searchQuery: String = "",
    val activeFilter: ContactFilter = ContactFilter.ALL,
    val selectedGroupTitle: String? = null,
    val selectedAccountKey: String? = null,
    val sections: List<ContactSection> = emptyList(),
    val sectionLetters: List<String> = emptyList(),
    val visibleCount: Int = 0,
    val favoritesCount: Int = 0,
    val needsAttentionCount: Int = 0,
    val hygieneAttentionCount: Int = 0,
    val duplicateClusterCount: Int = 0,
    val birthdayCount: Int = 0,
    val selectedIds: Set<Long> = emptySet(),
    val isMultiSelectActive: Boolean = false,
    val pendingSnackbarMessage: String? = null,
    val snackbarIsUndoable: Boolean = false,
    val canUndo: Boolean = false,
    val sortByLastName: Boolean = false
) {
    val isReadOnly: Boolean
        get() = permissionStatus == ContactsPermissionStatus.GRANTED && !canWriteContacts
}
