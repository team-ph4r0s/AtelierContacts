package team.pharos.contacts.data

import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry

sealed class WriteResult {
    data class Success(val contactId: Long = -1L) : WriteResult()
    data class Failure(val message: String, val cause: Throwable? = null) : WriteResult()
}

class ContactsSystemWriteManager(private val resolver: ContentResolver) {

    fun createContact(
        contact: ContactRecord,
        accountName: String? = contact.accountName,
        accountType: String? = contact.accountType
    ): WriteResult {
        val rawName = accountName?.trim()?.takeIf { it.isNotEmpty() }
        val rawType = accountType?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedAccountName = if (rawName != null && rawType != null) rawName else null
        val resolvedAccountType = if (rawName != null && rawType != null) rawType else null

        val rawContactInsert = ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, resolvedAccountName)
            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, resolvedAccountType)
            .apply {
                if (contact.favorite) {
                    withValue(ContactsContract.RawContacts.STARRED, 1)
                }
            }
            .build()

        val initialDataOps = buildInsertDataOperations(contact = contact, rawContactId = null)
        val firstBatchCapacity = MAX_OPERATIONS - 1
        val firstDataChunk = initialDataOps.take(firstBatchCapacity)
        val firstBatch = buildList {
            add(rawContactInsert)
            addAll(firstDataChunk)
        }

        val firstResults = applySingleBatch(firstBatch).getOrElse { error ->
            return WriteResult.Failure(
                message = error.message ?: "Failed to create contact",
                cause = error
            )
        }

        val rawContactId = firstResults.firstOrNull()?.uri?.let { uri ->
            runCatching { ContentUris.parseId(uri) }.getOrNull()
        }?.takeIf { it > 0L }
            ?: return WriteResult.Failure("Raw contact insert did not return a valid id")

        if (initialDataOps.size > firstBatchCapacity) {
            val overflowOps = buildInsertDataOperations(contact = contact, rawContactId = rawContactId)
                .drop(firstBatchCapacity)
            val overflowResult = applyInChunksResult(overflowOps)
            if (overflowResult is WriteResult.Failure) {
                return overflowResult
            }
        }

        val contactId = resolveContactIdFromRaw(rawContactId) ?: rawContactId
        return WriteResult.Success(contactId)
    }

    fun updateContact(contact: ContactRecord): Boolean =
        updateContactResult(contact) is WriteResult.Success

    fun updateContactResult(contact: ContactRecord): WriteResult {
        val rawContactId = resolveRawContactId(contact)
            ?: return WriteResult.Failure("Raw contact not found for contactId=${contact.id}")

        val operations = buildList {
            add(
                ContentProviderOperation.newUpdate(ContactsContract.RawContacts.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.RawContacts._ID} = ?",
                        arrayOf(rawContactId.toString())
                    )
                    .withValue(ContactsContract.RawContacts.STARRED, if (contact.favorite) 1 else 0)
                    .build()
            )
            addAll(buildSingleValueUpsertOps(contact, rawContactId))
            addAll(buildMultiValueReplaceOps(contact, rawContactId))
        }

        val batchResult = applyInChunksResult(operations)
        if (batchResult is WriteResult.Failure) {
            return batchResult
        }

        val resolvedContactId = contact.id.takeIf { it > 0L }
            ?: resolveContactIdFromRaw(rawContactId)
            ?: NO_CONTACT_ID
        return WriteResult.Success(resolvedContactId)
    }

    fun setStarred(contactId: Long, starred: Boolean): Boolean {
        if (contactId <= 0L) return false
        return runCatching {
            val values = ContentValues().apply {
                put(ContactsContract.Contacts.STARRED, if (starred) 1 else 0)
            }
            val updated = resolver.update(
                ContactsContract.Contacts.CONTENT_URI,
                values,
                "${ContactsContract.Contacts._ID} = ?",
                arrayOf(contactId.toString())
            )
            updated > 0
        }.getOrDefault(false)
    }

    fun setRingtone(contactId: Long, ringtoneUri: String?): Boolean {
        if (contactId <= 0L) return false
        val normalized = ringtoneUri?.trim()?.takeIf { it.isNotEmpty() }
        return runCatching {
            val values = ContentValues().apply {
                if (normalized == null) {
                    putNull(ContactsContract.Contacts.CUSTOM_RINGTONE)
                } else {
                    put(ContactsContract.Contacts.CUSTOM_RINGTONE, normalized)
                }
            }
            val updated = resolver.update(
                ContactsContract.Contacts.CONTENT_URI,
                values,
                "${ContactsContract.Contacts._ID} = ?",
                arrayOf(contactId.toString())
            )
            updated > 0
        }.getOrDefault(false)
    }

    fun deleteContact(contactId: Long): Boolean {
        if (contactId <= 0L) return false
        return runCatching {
            val deleted = resolver.delete(
                ContactsContract.RawContacts.CONTENT_URI,
                "${ContactsContract.RawContacts.CONTACT_ID} = ?",
                arrayOf(contactId.toString())
            )
            deleted > 0
        }.getOrDefault(false)
    }

    fun mergeCluster(merged: ContactRecord, duplicateIdsToRemove: List<Long>): WriteResult {
        val updateResult = updateContactResult(merged)
        if (updateResult is WriteResult.Failure) {
            return updateResult
        }

        val keeperId = (updateResult as WriteResult.Success).contactId
        val idsToDelete = duplicateIdsToRemove
            .asSequence()
            .filter { it > 0L && it != merged.id && it != keeperId }
            .distinct()
            .toList()

        if (idsToDelete.isEmpty()) {
            return WriteResult.Success(keeperId)
        }

        val deleteOps = idsToDelete.map { duplicateId ->
            ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
                .withSelection(
                    "${ContactsContract.RawContacts.CONTACT_ID} = ?",
                    arrayOf(duplicateId.toString())
                )
                .build()
        }

        val deleteResult = applyInChunksResult(deleteOps)
        if (deleteResult is WriteResult.Failure) {
            return deleteResult
        }

        return WriteResult.Success(keeperId)
    }

    fun normalizeNumbers(contact: ContactRecord): List<String> =
        contact.phones.mapNotNull(PhoneNormalizer::normalize).distinct()

    fun updateContactPhoto(rawContactId: Long, photoBytes: ByteArray): Boolean {
        if (rawContactId <= 0L || photoBytes.isEmpty() || photoBytes.size > MAX_PHOTO_BYTES) {
            return false
        }

        val existingPhotoId = findDataRowId(rawContactId, Photo.CONTENT_ITEM_TYPE)
        val operation = if (existingPhotoId != null) {
            ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(existingPhotoId.toString()))
                .withValue(Photo.PHOTO, photoBytes)
                .build()
        } else {
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                .withValue(ContactsContract.Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
                .withValue(Photo.PHOTO, photoBytes)
                .withValue(ContactsContract.Data.IS_PRIMARY, 1)
                .withValue(ContactsContract.Data.IS_SUPER_PRIMARY, 1)
                .build()
        }

        return applyInChunks(listOf(operation))
    }

    private fun buildSingleValueUpsertOps(
        contact: ContactRecord,
        rawContactId: Long
    ): List<ContentProviderOperation> = buildList {
        val displayName = contact.displayName.trim()
        val existingNameId = findDataRowId(rawContactId, StructuredName.CONTENT_ITEM_TYPE)
        if (existingNameId != null) {
            add(
                ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(existingNameId.toString()))
                    .withValue(StructuredName.DISPLAY_NAME, displayName)
                    .build()
            )
        } else if (displayName.isNotEmpty()) {
            add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(ContactsContract.Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, displayName)
                    .build()
            )
        }

        val note = contact.note.trim()
        val existingNoteId = findDataRowId(rawContactId, Note.CONTENT_ITEM_TYPE)
        when {
            note.isNotEmpty() && existingNoteId != null -> add(
                ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(existingNoteId.toString()))
                    .withValue(Note.NOTE, note)
                    .build()
            )
            note.isNotEmpty() -> add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(ContactsContract.Data.MIMETYPE, Note.CONTENT_ITEM_TYPE)
                    .withValue(Note.NOTE, note)
                    .build()
            )
            existingNoteId != null -> add(deleteMimeTypeOp(rawContactId, Note.CONTENT_ITEM_TYPE))
        }

        val org = contact.organization.trim()
        val title = contact.title.trim()
        val hasOrg = org.isNotEmpty() || title.isNotEmpty()
        val existingOrgId = findDataRowId(rawContactId, Organization.CONTENT_ITEM_TYPE)
        when {
            hasOrg && existingOrgId != null -> add(
                ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(existingOrgId.toString()))
                    .withValue(Organization.COMPANY, org)
                    .withValue(Organization.TITLE, title)
                    .withValue(Organization.TYPE, Organization.TYPE_WORK)
                    .build()
            )
            hasOrg -> add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                    .withValue(ContactsContract.Data.MIMETYPE, Organization.CONTENT_ITEM_TYPE)
                    .withValue(Organization.COMPANY, org)
                    .withValue(Organization.TITLE, title)
                    .withValue(Organization.TYPE, Organization.TYPE_WORK)
                    .build()
            )
            existingOrgId != null -> add(deleteMimeTypeOp(rawContactId, Organization.CONTENT_ITEM_TYPE))
        }
    }

    private fun buildMultiValueReplaceOps(
        contact: ContactRecord,
        rawContactId: Long
    ): List<ContentProviderOperation> = buildList {
        add(deleteMimeTypeOp(rawContactId, Phone.CONTENT_ITEM_TYPE))
        contact.effectivePhones().forEach { entry ->
            buildPhoneInsertOp(entry, rawContactId)?.let(::add)
        }

        add(deleteMimeTypeOp(rawContactId, Email.CONTENT_ITEM_TYPE))
        contact.effectiveEmails().forEach { entry ->
            buildEmailInsertOp(entry, rawContactId)?.let(::add)
        }

        add(deleteMimeTypeOp(rawContactId, StructuredPostal.CONTENT_ITEM_TYPE))
        contact.addresses.forEach { entry ->
            buildPostalInsertOp(entry, rawContactId)?.let(::add)
        }

        add(deleteMimeTypeOp(rawContactId, Website.CONTENT_ITEM_TYPE))
        contact.websites.forEach { url ->
            buildWebsiteInsertOp(url, rawContactId)?.let(::add)
        }

        add(
            ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                .withSelection(
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND " +
                        "${ContactsContract.Data.MIMETYPE} = ? AND " +
                        "${Event.TYPE} = ?",
                    arrayOf(
                        rawContactId.toString(),
                        Event.CONTENT_ITEM_TYPE,
                        Event.TYPE_BIRTHDAY.toString()
                    )
                )
                .build()
        )
        buildBirthdayInsertOp(contact.birthday, rawContactId)?.let(::add)
    }

    private fun buildInsertDataOperations(
        contact: ContactRecord,
        rawContactId: Long?
    ): List<ContentProviderOperation> = buildList {
        val displayName = contact.displayName.trim()
        if (displayName.isNotEmpty()) {
            add(
                newDataInsert(rawContactId, StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(StructuredName.DISPLAY_NAME, displayName)
                    .build()
            )
        }

        contact.effectivePhones().forEach { entry ->
            buildPhoneInsertOp(entry, rawContactId)?.let(::add)
        }

        contact.effectiveEmails().forEach { entry ->
            buildEmailInsertOp(entry, rawContactId)?.let(::add)
        }

        val note = contact.note.trim()
        if (note.isNotEmpty()) {
            add(
                newDataInsert(rawContactId, Note.CONTENT_ITEM_TYPE)
                    .withValue(Note.NOTE, note)
                    .build()
            )
        }

        val org = contact.organization.trim()
        val title = contact.title.trim()
        if (org.isNotEmpty() || title.isNotEmpty()) {
            add(
                newDataInsert(rawContactId, Organization.CONTENT_ITEM_TYPE)
                    .withValue(Organization.COMPANY, org)
                    .withValue(Organization.TITLE, title)
                    .withValue(Organization.TYPE, Organization.TYPE_WORK)
                    .build()
            )
        }

        buildBirthdayInsertOp(contact.birthday, rawContactId)?.let(::add)

        contact.addresses.forEach { entry ->
            buildPostalInsertOp(entry, rawContactId)?.let(::add)
        }

        contact.websites.forEach { url ->
            buildWebsiteInsertOp(url, rawContactId)?.let(::add)
        }
    }

    private fun buildPhoneInsertOp(
        entry: PhoneEntry,
        rawContactId: Long?
    ): ContentProviderOperation? {
        val number = entry.number.trim()
        if (number.isEmpty()) return null
        return newDataInsert(rawContactId, Phone.CONTENT_ITEM_TYPE)
            .withValue(Phone.NUMBER, number)
            .withValue(Phone.TYPE, mapPhoneType(entry.type))
            .apply {
                entry.label?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    withValue(Phone.LABEL, it)
                }
                if (entry.isPrimary) {
                    withValue(ContactsContract.Data.IS_PRIMARY, 1)
                }
            }
            .build()
    }

    private fun buildEmailInsertOp(
        entry: EmailEntry,
        rawContactId: Long?
    ): ContentProviderOperation? {
        val address = entry.address.trim()
        if (address.isEmpty()) return null
        return newDataInsert(rawContactId, Email.CONTENT_ITEM_TYPE)
            .withValue(Email.ADDRESS, address)
            .withValue(Email.TYPE, mapEmailType(entry.type))
            .apply {
                entry.label?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    withValue(Email.LABEL, it)
                }
                if (entry.isPrimary) {
                    withValue(ContactsContract.Data.IS_PRIMARY, 1)
                }
            }
            .build()
    }

    private fun buildPostalInsertOp(
        entry: PostalAddressEntry,
        rawContactId: Long?
    ): ContentProviderOperation? {
        val formatted = entry.formatted.trim()
        if (formatted.isEmpty()) return null
        return newDataInsert(rawContactId, StructuredPostal.CONTENT_ITEM_TYPE)
            .withValue(StructuredPostal.FORMATTED_ADDRESS, formatted)
            .withValue(StructuredPostal.TYPE, mapPostalType(entry.type))
            .apply {
                entry.label?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    withValue(StructuredPostal.LABEL, it)
                }
            }
            .build()
    }

    private fun buildWebsiteInsertOp(
        url: String,
        rawContactId: Long?
    ): ContentProviderOperation? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        return newDataInsert(rawContactId, Website.CONTENT_ITEM_TYPE)
            .withValue(Website.URL, trimmed)
            .withValue(Website.TYPE, Website.TYPE_OTHER)
            .build()
    }

    private fun buildBirthdayInsertOp(
        birthday: String?,
        rawContactId: Long?
    ): ContentProviderOperation? {
        val trimmed = birthday?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return newDataInsert(rawContactId, Event.CONTENT_ITEM_TYPE)
            .withValue(Event.START_DATE, trimmed)
            .withValue(Event.TYPE, Event.TYPE_BIRTHDAY)
            .build()
    }

    private fun newDataInsert(
        rawContactId: Long?,
        mimeType: String
    ): ContentProviderOperation.Builder =
        ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
            .apply {
                if (rawContactId == null) {
                    withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                } else {
                    withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                }
            }
            .withValue(ContactsContract.Data.MIMETYPE, mimeType)

    private fun deleteMimeTypeOp(
        rawContactId: Long,
        mimeType: String
    ): ContentProviderOperation =
        ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
            .withSelection(
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(rawContactId.toString(), mimeType)
            )
            .build()

    private fun resolveRawContactId(contact: ContactRecord): Long? {
        contact.rawContactId?.takeIf { it > 0L }?.let { return it }
        if (contact.id <= 0L) return null
        return runCatching {
            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(contact.id.toString()),
                "${ContactsContract.RawContacts._ID} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } else null
            }
        }.getOrNull()
    }

    private fun resolveContactIdFromRaw(rawContactId: Long): Long? {
        if (rawContactId <= 0L) return null
        return runCatching {
            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts.CONTACT_ID),
                "${ContactsContract.RawContacts._ID} = ?",
                arrayOf(rawContactId.toString()),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    cursor.getLong(0).takeIf { it > 0L }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun findDataRowId(rawContactId: Long, mimeType: String): Long? =
        runCatching {
            resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID),
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(rawContactId.toString(), mimeType),
                "${ContactsContract.Data._ID} ASC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } else null
            }
        }.getOrNull()

    private fun mapPhoneType(type: ContactFieldType): Int = when (type) {
        ContactFieldType.MOBILE -> Phone.TYPE_MOBILE
        ContactFieldType.HOME -> Phone.TYPE_HOME
        ContactFieldType.WORK -> Phone.TYPE_WORK
        ContactFieldType.MAIN -> Phone.TYPE_MAIN
        ContactFieldType.OTHER -> Phone.TYPE_OTHER
    }

    private fun mapEmailType(type: ContactFieldType): Int = when (type) {
        ContactFieldType.MOBILE -> Email.TYPE_MOBILE
        ContactFieldType.HOME -> Email.TYPE_HOME
        ContactFieldType.WORK -> Email.TYPE_WORK
        ContactFieldType.MAIN, ContactFieldType.OTHER -> Email.TYPE_OTHER
    }

    private fun mapPostalType(type: ContactFieldType): Int = when (type) {
        ContactFieldType.HOME -> StructuredPostal.TYPE_HOME
        ContactFieldType.WORK -> StructuredPostal.TYPE_WORK
        ContactFieldType.MOBILE, ContactFieldType.MAIN, ContactFieldType.OTHER ->
            StructuredPostal.TYPE_OTHER
    }

    private fun applySingleBatch(
        operations: List<ContentProviderOperation>
    ): Result<Array<ContentProviderResult>> = runCatching {
        resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(operations))
    }

    private fun applyInChunksResult(operations: List<ContentProviderOperation>): WriteResult {
        if (operations.isEmpty()) return WriteResult.Success()
        return runCatching {
            operations.chunked(MAX_OPERATIONS).forEach { chunk ->
                resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(chunk))
            }
            WriteResult.Success()
        }.getOrElse { error ->
            WriteResult.Failure(
                message = error.message ?: "Failed to apply contacts batch",
                cause = error
            )
        }
    }

    private fun applyInChunks(operations: List<ContentProviderOperation>): Boolean =
        applyInChunksResult(operations) is WriteResult.Success

    private companion object {
        const val MAX_OPERATIONS = 400
        const val MAX_PHOTO_BYTES = 2 * 1024 * 1024
        const val NO_CONTACT_ID = -1L
    }
}
