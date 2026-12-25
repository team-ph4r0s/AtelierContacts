package team.pharos.common

enum class ContactFieldType { MOBILE, HOME, WORK, MAIN, OTHER }

data class PhoneEntry(
    val number: String,
    val type: ContactFieldType = ContactFieldType.MOBILE,
    val label: String? = null,
    val isPrimary: Boolean = false
)

data class EmailEntry(
    val address: String,
    val type: ContactFieldType = ContactFieldType.HOME,
    val label: String? = null,
    val isPrimary: Boolean = false
)

data class PostalAddressEntry(
    val formatted: String,
    val type: ContactFieldType = ContactFieldType.HOME,
    val label: String? = null
)

data class ContactGroupInfo(
    val id: Long,
    val title: String,
    val accountName: String? = null,
    val accountType: String? = null
)

data class ContactAccountInfo(
    val name: String,
    val type: String,
    val contactCount: Int = 0
)

enum class DuplicateReason { EXACT_PHONE, PHONE_SUFFIX, EXACT_EMAIL, SIMILAR_NAME }

data class ContactRecord(
    val id: Long,
    val displayName: String,
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val note: String = "",
    val organization: String = "",
    val title: String = "",
    val birthday: String? = null,
    val favorite: Boolean = false,
    val tags: Set<String> = emptySet(),
    val rawContactId: Long? = null,
    val lookupKey: String? = null,
    val accountName: String? = null,
    val accountType: String? = null,
    val photoUri: String? = null,
    val ringtoneUri: String? = null,
    val addresses: List<PostalAddressEntry> = emptyList(),
    val websites: List<String> = emptyList(),
    val groups: Set<String> = emptySet(),
    val phoneEntries: List<PhoneEntry> = emptyList(),
    val emailEntries: List<EmailEntry> = emptyList()
) {
    fun effectivePhones(): List<PhoneEntry> = phoneEntries.ifEmpty { phones.map { PhoneEntry(it) } }

    fun effectiveEmails(): List<EmailEntry> = emailEntries.ifEmpty { emails.map { EmailEntry(it) } }
}

data class ContactSuggestion(val cleanName: String, val note: String, val score: Int)

data class DuplicateCluster(
    val contacts: List<ContactRecord>,
    val key: String,
    val reason: DuplicateReason = DuplicateReason.EXACT_PHONE
)
