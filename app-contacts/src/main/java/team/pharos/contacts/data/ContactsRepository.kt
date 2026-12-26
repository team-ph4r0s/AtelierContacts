package team.pharos.contacts.data

import android.content.ContentResolver
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import team.pharos.common.ContactAccountInfo
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactGroupInfo
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry
import team.pharos.common.runCatchingCancellable

sealed class ContactsLoadResult {
    data class Loaded(
        val contacts: List<ContactRecord>,
        val groups: List<ContactGroupInfo>,
        val accounts: List<ContactAccountInfo>
    ) : ContactsLoadResult()

    data object PermissionRequired : ContactsLoadResult()

    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : ContactsLoadResult()
}

class ContactsRepository(
    private val resolver: ContentResolver?,
    private val unnamedContactLabel: String = defaultUnnamedContactLabel()
) {

    suspend fun loadAll(): ContactsLoadResult = withContext(Dispatchers.IO) {
        val contentResolver = resolver
            ?: return@withContext ContactsLoadResult.Error("ContentResolver is unavailable")

        runCatchingCancellable {
            val builders = queryContacts(contentResolver, contactId = null)
            val groups = queryGroups(contentResolver, groupIds = null)
            val groupTitlesById = HashMap<Long, String>(groups.size)
            for (group in groups) {
                groupTitlesById[group.id] = group.title
            }

            if (builders.isNotEmpty()) {
                queryDataBulk(contentResolver, builders, groupTitlesById, contactId = null)
            }

            val accountCounts = LinkedHashMap<Pair<String, String>, Int>()
            val contacts = ArrayList<ContactRecord>(builders.size)
            for (builder in builders.values) {
                for (accountKey in builder.accountPairs) {
                    accountCounts[accountKey] = (accountCounts[accountKey] ?: 0) + 1
                }
                contacts.add(builder.build())
            }

            val accounts = accountCounts.entries
                .map { (key, count) ->
                    ContactAccountInfo(name = key.first, type = key.second, contactCount = count)
                }
                .sortedWith(compareBy({ it.type }, { it.name }))

            ContactsLoadResult.Loaded(
                contacts = contacts,
                groups = groups,
                accounts = accounts
            )
        }.getOrElse { error ->
            if (error is SecurityException) {
                ContactsLoadResult.PermissionRequired
            } else {
                ContactsLoadResult.Error(
                    message = error.message?.takeIf { it.isNotBlank() } ?: "Failed to load contacts",
                    cause = error
                )
            }
        }
    }

    suspend fun loadContacts(): List<ContactRecord> = when (val result = loadAll()) {
        is ContactsLoadResult.Loaded -> result.contacts
        ContactsLoadResult.PermissionRequired,
        is ContactsLoadResult.Error -> emptyList()
    }

    suspend fun loadContactById(contactId: Long): ContactRecord? = withContext(Dispatchers.IO) {
        loadContactByIdSync(contactId)
    }

    fun loadContactByIdSync(contactId: Long): ContactRecord? {
        if (contactId <= 0L) return null
        val contentResolver = resolver ?: return null

        return runCatchingCancellable {
            val builders = queryContacts(contentResolver, contactId = contactId)
            val builder = builders[contactId] ?: return@runCatchingCancellable null
            val rawGroupIds = queryDataBulk(
                resolver = contentResolver,
                builders = builders,
                groupTitlesById = emptyMap(),
                contactId = contactId
            )
            if (rawGroupIds.isNotEmpty()) {
                val groups = queryGroups(contentResolver, groupIds = rawGroupIds)
                for (group in groups) {
                    builder.addGroup(group.title)
                }
            }
            builder.build()
        }.getOrNull()
    }

    private fun queryContacts(
        resolver: ContentResolver,
        contactId: Long?
    ): LinkedHashMap<Long, MutableContactBuilder> {
        val result = LinkedHashMap<Long, MutableContactBuilder>()
        val selection = if (contactId != null) "${Contacts._ID} = ?" else null
        val selectionArgs = if (contactId != null) arrayOf(contactId.toString()) else null
        val sortOrder = if (contactId == null) {
            "${Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC"
        } else {
            null
        }

        resolver.query(
            Contacts.CONTENT_URI,
            CONTACTS_PROJECTION,
            selection,
            selectionArgs,
            sortOrder
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Contacts._ID)
            val lookupIdx = cursor.getColumnIndex(Contacts.LOOKUP_KEY)
            val nameIdx = cursor.getColumnIndex(Contacts.DISPLAY_NAME_PRIMARY)
            val starredIdx = cursor.getColumnIndex(Contacts.STARRED)
            val photoIdx = cursor.getColumnIndex(Contacts.PHOTO_THUMBNAIL_URI)
            val photoUriIdx = cursor.getColumnIndex(Contacts.PHOTO_URI)
            val ringtoneIdx = cursor.getColumnIndex(Contacts.CUSTOM_RINGTONE)
            if (idIdx < 0) return result

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                if (id <= 0L) continue
                val displayName = cursor.stringOrNull(nameIdx)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: unnamedContactLabel
                val photoUri = cursor.stringOrNull(photoIdx)?.takeIf { it.isNotEmpty() }
                    ?: cursor.stringOrNull(photoUriIdx)?.takeIf { it.isNotEmpty() }
                result[id] = MutableContactBuilder(
                    id = id,
                    displayName = displayName,
                    lookupKey = cursor.stringOrNull(lookupIdx)?.takeIf { it.isNotEmpty() },
                    favorite = cursor.intOrZero(starredIdx) == 1,
                    photoUri = photoUri,
                    ringtoneUri = cursor.stringOrNull(ringtoneIdx)?.takeIf { it.isNotEmpty() }
                )
            }
        }
        return result
    }

    private fun queryGroups(
        resolver: ContentResolver,
        groupIds: Set<Long>?
    ): List<ContactGroupInfo> {
        if (groupIds != null && groupIds.isEmpty()) return emptyList()

        val result = ArrayList<ContactGroupInfo>()
        val groupIdList = groupIds?.toList()
        val useIdFilter = groupIdList != null && groupIdList.size <= MAX_SQL_IN_PARAMS
        val selection = if (useIdFilter) {
            val placeholders = groupIdList!!.joinToString(",") { "?" }
            "${Groups.DELETED} = ? AND ${Groups._ID} IN ($placeholders)"
        } else {
            "${Groups.DELETED} = ?"
        }
        val selectionArgs = if (useIdFilter) {
            Array(1 + groupIdList!!.size) { index ->
                if (index == 0) "0" else groupIdList[index - 1].toString()
            }
        } else {
            arrayOf("0")
        }

        resolver.query(
            Groups.CONTENT_URI,
            GROUPS_PROJECTION,
            selection,
            selectionArgs,
            "${Groups.TITLE} COLLATE LOCALIZED ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Groups._ID)
            val titleIdx = cursor.getColumnIndex(Groups.TITLE)
            val accountNameIdx = cursor.getColumnIndex(Groups.ACCOUNT_NAME)
            val accountTypeIdx = cursor.getColumnIndex(Groups.ACCOUNT_TYPE)
            if (idIdx < 0 || titleIdx < 0) return result

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                if (groupIds != null && !useIdFilter && id !in groupIds) continue
                val title = cursor.stringOrNull(titleIdx)?.trim().orEmpty()
                if (title.isEmpty()) continue
                result.add(
                    ContactGroupInfo(
                        id = id,
                        title = title,
                        accountName = cursor.stringOrNull(accountNameIdx)?.takeIf { it.isNotBlank() },
                        accountType = cursor.stringOrNull(accountTypeIdx)?.takeIf { it.isNotBlank() }
                    )
                )
            }
        }
        return result
    }

    private fun queryDataBulk(
        resolver: ContentResolver,
        builders: Map<Long, MutableContactBuilder>,
        groupTitlesById: Map<Long, String>,
        contactId: Long?
    ): Set<Long> {
        val collectedGroupIds = LinkedHashSet<Long>()
        val selection = if (contactId != null) {
            "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} IN ($MIME_PLACEHOLDERS)"
        } else {
            "${Data.MIMETYPE} IN ($MIME_PLACEHOLDERS)"
        }
        val selectionArgs = if (contactId != null) {
            Array(1 + SUPPORTED_MIME_TYPES.size) { index ->
                if (index == 0) contactId.toString() else SUPPORTED_MIME_TYPES[index - 1]
            }
        } else {
            SUPPORTED_MIME_TYPES
        }

        resolver.query(
            Data.CONTENT_URI,
            DATA_PROJECTION,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val columns = DataColumnIndices.from(cursor)
            if (columns.contactId < 0 || columns.mimeType < 0) return collectedGroupIds

            while (cursor.moveToNext()) {
                val cid = cursor.getLong(columns.contactId)
                val builder = builders[cid] ?: continue
                val mimeType = cursor.stringOrNull(columns.mimeType) ?: continue

                applyAccountMetadata(builder, cursor, columns)

                val data1 = cursor.stringOrNull(columns.data1)
                val data2 = cursor.intOrZero(columns.data2)
                val data3 = cursor.stringOrNull(columns.data3)?.trim()?.takeIf { it.isNotEmpty() }
                val data4 = cursor.stringOrNull(columns.data4)
                val isPrimary = cursor.intOrZero(columns.isSuperPrimary) == 1 ||
                    cursor.intOrZero(columns.isPrimary) == 1

                when (mimeType) {
                    Phone.CONTENT_ITEM_TYPE -> {
                        val raw = data1?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        val normalized = PhoneNormalizer.normalize(raw) ?: raw
                        builder.addPhone(
                            number = normalized,
                            type = mapPhoneType(data2),
                            label = data3,
                            isPrimary = isPrimary
                        )
                    }

                    Email.CONTENT_ITEM_TYPE -> {
                        val address = data1?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        builder.addEmail(
                            address = address,
                            type = mapEmailType(data2),
                            label = data3,
                            isPrimary = isPrimary
                        )
                    }

                    Note.CONTENT_ITEM_TYPE -> {
                        val noteText = data1?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        builder.addNote(noteText)
                    }

                    Organization.CONTENT_ITEM_TYPE -> {
                        builder.applyOrganization(
                            company = data1?.trim().orEmpty(),
                            jobTitle = data4?.trim().orEmpty()
                        )
                    }

                    Event.CONTENT_ITEM_TYPE -> {
                        if (data2 == Event.TYPE_BIRTHDAY) {
                            val date = data1?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                            builder.setBirthdayIfAbsent(date)
                        }
                    }

                    StructuredPostal.CONTENT_ITEM_TYPE -> {
                        val formatted = data1?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        builder.addAddress(
                            PostalAddressEntry(
                                formatted = formatted,
                                type = mapPostalType(data2),
                                label = data3
                            )
                        )
                    }

                    Website.CONTENT_ITEM_TYPE -> {
                        val url = data1?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                        builder.addWebsite(url)
                    }

                    GroupMembership.CONTENT_ITEM_TYPE -> {
                        val groupId = data1?.trim()?.toLongOrNull() ?: continue
                        val title = groupTitlesById[groupId]
                        if (title != null) {
                            builder.addGroup(title)
                        } else if (contactId != null) {
                            collectedGroupIds.add(groupId)
                        }
                    }
                }
            }
        }
        return collectedGroupIds
    }

    private fun applyAccountMetadata(
        builder: MutableContactBuilder,
        cursor: android.database.Cursor,
        columns: DataColumnIndices
    ) {
        if (builder.rawContactId == null && columns.rawContactId >= 0 && !cursor.isNull(columns.rawContactId)) {
            val rawId = cursor.getLong(columns.rawContactId)
            if (rawId > 0L) builder.rawContactId = rawId
        }
        val accName = cursor.stringOrNull(columns.accountName)?.trim()?.takeIf { it.isNotEmpty() }
        val accType = cursor.stringOrNull(columns.accountType)?.trim()?.takeIf { it.isNotEmpty() }
        if (accName != null && accType != null) {
            builder.addAccount(accName, accType)
        }
    }

    private fun mapPhoneType(androidType: Int): ContactFieldType = when (androidType) {
        Phone.TYPE_MOBILE -> ContactFieldType.MOBILE
        Phone.TYPE_HOME -> ContactFieldType.HOME
        Phone.TYPE_WORK, Phone.TYPE_WORK_MOBILE, Phone.TYPE_COMPANY_MAIN -> ContactFieldType.WORK
        Phone.TYPE_MAIN -> ContactFieldType.MAIN
        else -> ContactFieldType.OTHER
    }

    private fun mapEmailType(androidType: Int): ContactFieldType = when (androidType) {
        Email.TYPE_MOBILE -> ContactFieldType.MOBILE
        Email.TYPE_HOME -> ContactFieldType.HOME
        Email.TYPE_WORK -> ContactFieldType.WORK
        else -> ContactFieldType.OTHER
    }

    private fun mapPostalType(androidType: Int): ContactFieldType = when (androidType) {
        StructuredPostal.TYPE_HOME -> ContactFieldType.HOME
        StructuredPostal.TYPE_WORK -> ContactFieldType.WORK
        else -> ContactFieldType.OTHER
    }

    private fun android.database.Cursor.stringOrNull(columnIndex: Int): String? =
        if (columnIndex >= 0 && !isNull(columnIndex)) getString(columnIndex) else null

    private fun android.database.Cursor.intOrZero(columnIndex: Int): Int =
        if (columnIndex >= 0 && !isNull(columnIndex)) getInt(columnIndex) else 0

    private data class DataColumnIndices(
        val contactId: Int,
        val rawContactId: Int,
        val mimeType: Int,
        val isPrimary: Int,
        val isSuperPrimary: Int,
        val data1: Int,
        val data2: Int,
        val data3: Int,
        val data4: Int,
        val accountName: Int,
        val accountType: Int
    ) {
        companion object {
            fun from(cursor: android.database.Cursor): DataColumnIndices = DataColumnIndices(
                contactId = cursor.getColumnIndex(Data.CONTACT_ID),
                rawContactId = cursor.getColumnIndex(Data.RAW_CONTACT_ID),
                mimeType = cursor.getColumnIndex(Data.MIMETYPE),
                isPrimary = cursor.getColumnIndex(Data.IS_PRIMARY),
                isSuperPrimary = cursor.getColumnIndex(Data.IS_SUPER_PRIMARY),
                data1 = cursor.getColumnIndex(Data.DATA1),
                data2 = cursor.getColumnIndex(Data.DATA2),
                data3 = cursor.getColumnIndex(Data.DATA3),
                data4 = cursor.getColumnIndex(Data.DATA4),
                accountName = cursor.getColumnIndex(RawContacts.ACCOUNT_NAME),
                accountType = cursor.getColumnIndex(RawContacts.ACCOUNT_TYPE)
            )
        }
    }

    private class MutableContactBuilder(
        val id: Long,
        val displayName: String,
        val lookupKey: String?,
        val favorite: Boolean,
        val photoUri: String?,
        val ringtoneUri: String?
    ) {
        var rawContactId: Long? = null
        var accountName: String? = null
        var accountType: String? = null
        val accountPairs = LinkedHashSet<Pair<String, String>>()

        private val phones = LinkedHashSet<String>()
        private val phoneEntries = LinkedHashMap<PhoneKey, PhoneEntry>()
        private val emails = LinkedHashSet<String>()
        private val emailEntries = LinkedHashMap<EmailKey, EmailEntry>()
        private val notes = LinkedHashSet<String>()
        private var organization: String = ""
        private var title: String = ""
        private var birthday: String? = null
        private val addresses = LinkedHashSet<PostalAddressEntry>()
        private val websites = LinkedHashSet<String>()
        private val groups = LinkedHashSet<String>()

        fun addAccount(name: String, type: String) {
            if (accountName == null) {
                accountName = name
                accountType = type
            }
            accountPairs.add(name to type)
        }

        fun addPhone(number: String, type: ContactFieldType, label: String?, isPrimary: Boolean) {
            phones.add(number)
            val key = PhoneKey(number, type, label)
            val existing = phoneEntries[key]
            if (existing == null || (isPrimary && !existing.isPrimary)) {
                phoneEntries[key] = PhoneEntry(
                    number = number,
                    type = type,
                    label = label,
                    isPrimary = isPrimary || (existing?.isPrimary == true)
                )
            }
        }

        fun addEmail(address: String, type: ContactFieldType, label: String?, isPrimary: Boolean) {
            emails.add(address)
            val key = EmailKey(address, type, label)
            val existing = emailEntries[key]
            if (existing == null || (isPrimary && !existing.isPrimary)) {
                emailEntries[key] = EmailEntry(
                    address = address,
                    type = type,
                    label = label,
                    isPrimary = isPrimary || (existing?.isPrimary == true)
                )
            }
        }

        fun addNote(noteText: String) {
            notes.add(noteText)
        }

        fun applyOrganization(company: String, jobTitle: String) {
            if (organization.isEmpty() && company.isNotEmpty()) {
                organization = company
            }
            if (title.isEmpty() && jobTitle.isNotEmpty()) {
                title = jobTitle
            }
        }

        fun setBirthdayIfAbsent(date: String) {
            if (birthday == null) birthday = date
        }

        fun addAddress(entry: PostalAddressEntry) {
            addresses.add(entry)
        }

        fun addWebsite(url: String) {
            websites.add(url)
        }

        fun addGroup(groupTitle: String) {
            if (groupTitle.isNotBlank()) groups.add(groupTitle)
        }

        fun build(): ContactRecord = ContactRecord(
            id = id,
            displayName = displayName,
            phones = phones.toList(),
            emails = emails.toList(),
            note = notes.joinToString("\n"),
            organization = organization,
            title = title,
            birthday = birthday,
            favorite = favorite,
            rawContactId = rawContactId,
            lookupKey = lookupKey,
            accountName = accountName,
            accountType = accountType,
            photoUri = photoUri,
            ringtoneUri = ringtoneUri,
            addresses = addresses.toList(),
            websites = websites.toList(),
            groups = groups.toSet(),
            phoneEntries = phoneEntries.values.toList(),
            emailEntries = emailEntries.values.toList()
        )
    }

    private data class PhoneKey(val number: String, val type: ContactFieldType, val label: String?)
    private data class EmailKey(val address: String, val type: ContactFieldType, val label: String?)

    private companion object {
        const val MAX_SQL_IN_PARAMS = 500

        fun defaultUnnamedContactLabel(): String =
            if (Locale.getDefault().language.equals("ru", ignoreCase = true)) "Без имени" else "Unnamed contact"

        val CONTACTS_PROJECTION = arrayOf(
            Contacts._ID,
            Contacts.LOOKUP_KEY,
            Contacts.DISPLAY_NAME_PRIMARY,
            Contacts.STARRED,
            Contacts.PHOTO_THUMBNAIL_URI,
            Contacts.PHOTO_URI,
            Contacts.CUSTOM_RINGTONE
        )

        val GROUPS_PROJECTION = arrayOf(
            Groups._ID,
            Groups.TITLE,
            Groups.ACCOUNT_NAME,
            Groups.ACCOUNT_TYPE
        )

        val DATA_PROJECTION = arrayOf(
            Data.CONTACT_ID,
            Data.RAW_CONTACT_ID,
            Data.MIMETYPE,
            Data.IS_PRIMARY,
            Data.IS_SUPER_PRIMARY,
            Data.DATA1,
            Data.DATA2,
            Data.DATA3,
            Data.DATA4,
            RawContacts.ACCOUNT_NAME,
            RawContacts.ACCOUNT_TYPE
        )

        val SUPPORTED_MIME_TYPES = arrayOf(
            Phone.CONTENT_ITEM_TYPE,
            Email.CONTENT_ITEM_TYPE,
            Note.CONTENT_ITEM_TYPE,
            Organization.CONTENT_ITEM_TYPE,
            Event.CONTENT_ITEM_TYPE,
            StructuredPostal.CONTENT_ITEM_TYPE,
            Website.CONTENT_ITEM_TYPE,
            GroupMembership.CONTENT_ITEM_TYPE
        )

        val MIME_PLACEHOLDERS = SUPPORTED_MIME_TYPES.joinToString(",") { "?" }
    }
}
