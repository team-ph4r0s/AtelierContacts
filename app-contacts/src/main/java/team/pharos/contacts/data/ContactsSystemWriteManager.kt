package team.pharos.contacts.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import androidx.core.content.ContextCompat
import java.util.Locale
import team.pharos.common.ContactFieldType
import team.pharos.common.ContactRecord
import team.pharos.common.EmailEntry
import team.pharos.common.PhoneEntry
import team.pharos.common.PhoneNormalizer
import team.pharos.common.PostalAddressEntry
import team.pharos.common.runCatchingCancellable

sealed class WriteResult {
    data class Success(
        val contactId: Long = -1L,
        val skippedCount: Int = 0,
        val failedCount: Int = 0,
        val warning: String? = null
    ) : WriteResult()

    data class Failure(val message: String, val cause: Throwable? = null) : WriteResult()
}

enum class DuplicateImportPolicy {
    SKIP,
    UPDATE
}

data class ImportBatchResult(
    val inserted: Int,
    val skipped: Int,
    val updated: Int = 0,
    val failed: Int = 0,
    val errors: List<String> = emptyList()
)

data class BatchDeleteReport(
    val deleted: Int,
    val skippedReadOnly: Int,
    val failed: Int,
    val errors: List<String> = emptyList()
)

class ContactsSystemWriteManager(
    private val resolver: ContentResolver,
    private val context: Context? = null
) {

    fun hasWriteContactsPermission(): Boolean {
        val ctx = context ?: return true
        return ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.WRITE_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isAccountReadOnly(accountType: String?): Boolean {
        val normalized = accountType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return normalized.isNotEmpty() && normalized in READ_ONLY_ACCOUNT_TYPES
    }

    fun isRawContactReadOnly(rawContactId: Long): Boolean {
        if (rawContactId <= 0L) return false
        return queryRawContactMeta(rawContactId)?.isReadOnly ?: false
    }

    fun isContactReadOnly(contactId: Long): Boolean {
        if (contactId <= 0L) return false
        val rawContacts = queryRawContactsForContact(contactId)
        return rawContacts.isNotEmpty() && rawContacts.all(RawContactMeta::isReadOnly)
    }

    fun createContact(
        contact: ContactRecord,
        accountName: String? = contact.accountName,
        accountType: String? = contact.accountType
    ): WriteResult {
        if (!hasWriteContactsPermission()) {
            return WriteResult.Failure(ERROR_WRITE_PERMISSION_DENIED)
        }
        val rawName = accountName?.trim()?.takeIf { it.isNotEmpty() }
        val rawType = accountType?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedAccountName = if (rawName != null && rawType != null) rawName else null
        val resolvedAccountType = if (rawName != null && rawType != null) rawType else null

        if (isAccountReadOnly(resolvedAccountType)) {
            return WriteResult.Failure("Target account is read-only: $resolvedAccountType")
        }

        val groupRowIds = resolveGroupRowIdsForTitles(
            titles = contact.groups,
            accountName = resolvedAccountName,
            accountType = resolvedAccountType
        )

        val rawContactInsert = ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, resolvedAccountName)
            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, resolvedAccountType)
            .apply {
                if (contact.favorite) {
                    withValue(ContactsContract.RawContacts.STARRED, 1)
                }
            }
            .build()

        val initialDataOps = buildInsertDataOperations(
            contact = contact,
            rawContactId = null,
            groupRowIds = groupRowIds
        )
        val firstBatchCapacity = MAX_OPERATIONS - 1
        val firstDataChunk = initialDataOps.take(firstBatchCapacity)
        val firstBatch = buildList {
            add(rawContactInsert)
            addAll(firstDataChunk)
        }

        val firstResults = applySingleBatch(firstBatch).getOrElse { error ->
            return failureFromError(error, "Failed to create contact")
        }

        val rawContactId = firstResults.firstOrNull()?.uri?.let { uri ->
            runCatchingCancellable { ContentUris.parseId(uri) }.getOrNull()
        }?.takeIf { it > 0L }
            ?: return WriteResult.Failure("Raw contact insert did not return a valid id")

        if (initialDataOps.size > firstBatchCapacity) {
            val overflowOps = buildInsertDataOperations(
                contact = contact,
                rawContactId = rawContactId,
                groupRowIds = groupRowIds
            ).drop(firstBatchCapacity)
            val overflowResult = applyInChunksResult(overflowOps)
            if (overflowResult is WriteResult.Failure) {
                return overflowResult
            }
        }

        val contactId = resolveContactIdFromRaw(rawContactId) ?: rawContactId
        return WriteResult.Success(contactId)
    }

    fun updateContact(
        contact: ContactRecord,
        removePhoto: Boolean = contact.photoUri.isNullOrBlank(),
        syncGroups: Boolean = true
    ): Boolean = updateContactResult(contact, removePhoto = removePhoto, syncGroups = syncGroups) is WriteResult.Success

    fun updateContactResult(
        contact: ContactRecord,
        removePhoto: Boolean = contact.photoUri.isNullOrBlank(),
        syncGroups: Boolean = true
    ): WriteResult {
        if (!hasWriteContactsPermission()) {
            return WriteResult.Failure(ERROR_WRITE_PERMISSION_DENIED)
        }
        val rawContactId = resolveWritableRawContactId(contact)
            ?: return if (contact.id > 0L && isContactReadOnly(contact.id)) {
                WriteResult.Failure("Cannot modify read-only account contact")
            } else {
                WriteResult.Failure("Raw contact not found for contactId=${contact.id}")
            }

        val rawMeta = queryRawContactMeta(rawContactId)
        if (rawMeta?.isReadOnly == true) {
            return WriteResult.Failure("Cannot modify read-only account contact")
        }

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
            addAll(buildSingleValueUpsertOps(contact, rawContactId, removePhoto = removePhoto))
            addAll(buildMultiValueReplaceOps(contact, rawContactId))
            if (syncGroups) {
                addAll(
                    buildGroupSyncOps(
                        rawContactId = rawContactId,
                        desiredGroups = contact.groups,
                        accountName = rawMeta?.accountName ?: contact.accountName,
                        accountType = rawMeta?.accountType ?: contact.accountType
                    )
                )
            }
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
        if (contactId <= 0L || !hasWriteContactsPermission()) return false
        return runCatchingCancellable {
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
        if (contactId <= 0L || !hasWriteContactsPermission()) return false
        val normalized = ringtoneUri?.trim()?.takeIf { it.isNotEmpty() }
        return runCatchingCancellable {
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

    fun deleteContact(contactId: Long): Boolean =
        deleteContactResult(contactId) is WriteResult.Success

    fun deleteContactResult(contactId: Long): WriteResult {
        if (contactId <= 0L) return WriteResult.Failure("Invalid contactId=$contactId")
        if (!hasWriteContactsPermission()) return WriteResult.Failure(ERROR_WRITE_PERMISSION_DENIED)

        val rawContacts = queryRawContactsForContact(contactId)
        if (rawContacts.isEmpty()) {
            return WriteResult.Failure("Contact not found: contactId=$contactId")
        }
        val writableIds = rawContacts.filterNot(RawContactMeta::isReadOnly).map(RawContactMeta::rawContactId)
        val readOnlyCount = rawContacts.size - writableIds.size
        if (writableIds.isEmpty()) {
            return WriteResult.Failure("Cannot delete read-only account contact")
        }

        val deleteOps = writableIds.map { rawId -> deleteRawContactOp(rawId) }
        val deleteResult = applyInChunksResult(deleteOps)
        if (deleteResult is WriteResult.Failure) {
            return deleteResult
        }

        val warning = if (readOnlyCount > 0) {
            "Skipped $readOnlyCount read-only account entry(ies)"
        } else {
            null
        }
        return WriteResult.Success(
            contactId = contactId,
            skippedCount = readOnlyCount,
            warning = warning
        )
    }

    fun deleteContactsWithReport(contactIds: List<Long>): BatchDeleteReport {
        val uniqueIds = contactIds.filter { it > 0L }.distinct()
        if (uniqueIds.isEmpty()) return BatchDeleteReport(0, 0, 0)
        if (!hasWriteContactsPermission()) {
            return BatchDeleteReport(0, 0, uniqueIds.size, listOf(ERROR_WRITE_PERMISSION_DENIED))
        }

        var deleted = 0
        var skippedReadOnly = 0
        var failed = 0
        val errors = ArrayList<String>()

        for (contactId in uniqueIds) {
            val rawContacts = queryRawContactsForContact(contactId)
            if (rawContacts.isEmpty()) {
                failed++
                recordError(errors, "Contact not found: $contactId")
                continue
            }
            val writableIds = rawContacts.filterNot(RawContactMeta::isReadOnly).map(RawContactMeta::rawContactId)
            val readOnlyCount = rawContacts.size - writableIds.size
            if (writableIds.isEmpty()) {
                skippedReadOnly++
                continue
            }
            val result = applyInChunksResult(writableIds.map(::deleteRawContactOp))
            if (result is WriteResult.Success) {
                deleted++
                if (readOnlyCount > 0) skippedReadOnly += readOnlyCount
            } else if (result is WriteResult.Failure) {
                failed++
                recordError(errors, result.message)
            }
        }
        return BatchDeleteReport(deleted, skippedReadOnly, failed, errors)
    }

    fun mergeCluster(merged: ContactRecord, duplicateIdsToRemove: List<Long>): WriteResult {
        if (!hasWriteContactsPermission()) {
            return WriteResult.Failure(ERROR_WRITE_PERMISSION_DENIED)
        }
        val updateResult = updateContactResult(merged, removePhoto = false, syncGroups = true)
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

        val writableRawIds = ArrayList<Long>()
        var skippedReadOnly = 0
        var failed = 0
        val warningParts = ArrayList<String>()

        for (duplicateId in idsToDelete) {
            val rawContacts = queryRawContactsForContact(duplicateId)
            if (rawContacts.isEmpty()) {
                skippedReadOnly++
                continue
            }
            val writable = rawContacts.filterNot(RawContactMeta::isReadOnly)
            if (writable.isEmpty()) {
                skippedReadOnly++
            } else {
                writableRawIds.addAll(writable.map(RawContactMeta::rawContactId))
                val readOnlyInMixed = rawContacts.size - writable.size
                if (readOnlyInMixed > 0) skippedReadOnly += readOnlyInMixed
            }
        }

        if (writableRawIds.isNotEmpty()) {
            val deleteOutcome = applyPerOpWithFallback(writableRawIds.map(::deleteRawContactOp))
            failed += deleteOutcome.failedCount
            if (deleteOutcome.firstError != null) {
                warningParts.add(deleteOutcome.firstError)
            }
        }

        if (skippedReadOnly > 0) {
            warningParts.add("Skipped $skippedReadOnly read-only duplicate(s)")
        }
        if (failed > 0) {
            warningParts.add("Failed to remove $failed duplicate entry(ies)")
        }

        return WriteResult.Success(
            contactId = keeperId,
            skippedCount = skippedReadOnly,
            failedCount = failed,
            warning = warningParts.takeIf { it.isNotEmpty() }?.joinToString("; ")
        )
    }

    fun importContacts(
        contacts: List<ContactRecord>,
        existingContacts: List<ContactRecord> = emptyList(),
        duplicatePolicy: DuplicateImportPolicy = DuplicateImportPolicy.SKIP,
        accountName: String? = null,
        accountType: String? = null
    ): ImportBatchResult {
        if (contacts.isEmpty()) return ImportBatchResult(inserted = 0, skipped = 0)
        if (!hasWriteContactsPermission()) {
            return ImportBatchResult(
                inserted = 0,
                skipped = 0,
                failed = contacts.size,
                errors = listOf(ERROR_WRITE_PERMISSION_DENIED)
            )
        }
        if (isAccountReadOnly(accountType)) {
            return ImportBatchResult(
                inserted = 0,
                skipped = 0,
                failed = contacts.size,
                errors = listOf("Target account is read-only: $accountType")
            )
        }

        val index = if (existingContacts.isNotEmpty()) {
            DedupeIndex.fromContacts(existingContacts)
        } else {
            loadExistingDedupeIndex()
        }

        var inserted = 0
        var skipped = 0
        var updated = 0
        var failed = 0
        val errors = ArrayList<String>()

        for (incoming in contacts) {
            val match = index.findMatch(incoming)
            if (match != null) {
                if (duplicatePolicy == DuplicateImportPolicy.UPDATE && match.record != null && match.record.id > 0L) {
                    val baseRecord = if (match.isPartial) {
                        loadContactForMerge(match.record.id)
                    } else {
                        match.record
                    }
                    if (baseRecord == null) {
                        skipped++
                        continue
                    }
                    val merged = mergeMissingFields(baseRecord, incoming)
                    if (merged == baseRecord) {
                        skipped++
                    } else {
                        when (val result = updateContactResult(merged, removePhoto = false, syncGroups = true)) {
                            is WriteResult.Success -> {
                                updated++
                                index.register(merged, isPartial = false)
                            }
                            is WriteResult.Failure -> {
                                failed++
                                recordError(errors, result.message)
                            }
                        }
                    }
                } else {
                    skipped++
                }
                continue
            }

            when (val result = createContact(incoming, accountName = accountName, accountType = accountType)) {
                is WriteResult.Success -> {
                    inserted++
                    index.register(incoming.copy(id = result.contactId), isPartial = false)
                }
                is WriteResult.Failure -> {
                    failed++
                    recordError(errors, result.message)
                }
            }
        }

        return ImportBatchResult(
            inserted = inserted,
            skipped = skipped,
            updated = updated,
            failed = failed,
            errors = errors
        )
    }

    fun normalizeNumbers(contact: ContactRecord): List<String> =
        contact.phones.mapNotNull(PhoneNormalizer::normalize).distinct()

    fun updateContactPhoto(rawContactId: Long, photoBytes: ByteArray): Boolean {
        if (rawContactId <= 0L || photoBytes.isEmpty() || photoBytes.size > MAX_PHOTO_BYTES) {
            return false
        }
        if (!hasWriteContactsPermission()) return false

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

    fun removeContactPhoto(rawContactId: Long): Boolean {
        if (rawContactId <= 0L || !hasWriteContactsPermission()) return false
        return applyInChunks(listOf(deleteMimeTypeOp(rawContactId, Photo.CONTENT_ITEM_TYPE)))
    }

    private fun buildSingleValueUpsertOps(
        contact: ContactRecord,
        rawContactId: Long,
        removePhoto: Boolean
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
            note.isNotEmpty() && existingNoteId != null -> {
                add(deleteMimeTypeOp(rawContactId, Note.CONTENT_ITEM_TYPE))
                add(
                    ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                        .withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
                        .withValue(ContactsContract.Data.MIMETYPE, Note.CONTENT_ITEM_TYPE)
                        .withValue(Note.NOTE, note)
                        .build()
                )
            }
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

        if (removePhoto) {
            val existingPhotoId = findDataRowId(rawContactId, Photo.CONTENT_ITEM_TYPE)
            if (existingPhotoId != null) {
                add(deleteMimeTypeOp(rawContactId, Photo.CONTENT_ITEM_TYPE))
            }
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
        rawContactId: Long?,
        groupRowIds: List<Long> = emptyList()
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

        groupRowIds.distinct().forEach { groupRowId ->
            add(buildGroupMembershipInsertOp(groupRowId, rawContactId))
        }
    }

    private fun buildPhoneInsertOp(
        entry: PhoneEntry,
        rawContactId: Long?
    ): ContentProviderOperation? {
        val number = entry.number.trim()
        if (number.isEmpty()) return null
        val customLabel = entry.label?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedType = if (customLabel != null && entry.type == ContactFieldType.OTHER) {
            Phone.TYPE_CUSTOM
        } else {
            mapPhoneType(entry.type)
        }
        return newDataInsert(rawContactId, Phone.CONTENT_ITEM_TYPE)
            .withValue(Phone.NUMBER, number)
            .withValue(Phone.TYPE, resolvedType)
            .apply {
                customLabel?.let { withValue(Phone.LABEL, it) }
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
        val customLabel = entry.label?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedType = if (customLabel != null && entry.type == ContactFieldType.OTHER) {
            Email.TYPE_CUSTOM
        } else {
            mapEmailType(entry.type)
        }
        return newDataInsert(rawContactId, Email.CONTENT_ITEM_TYPE)
            .withValue(Email.ADDRESS, address)
            .withValue(Email.TYPE, resolvedType)
            .apply {
                customLabel?.let { withValue(Email.LABEL, it) }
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
        val customLabel = entry.label?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedType = if (customLabel != null && entry.type == ContactFieldType.OTHER) {
            StructuredPostal.TYPE_CUSTOM
        } else {
            mapPostalType(entry.type)
        }
        return newDataInsert(rawContactId, StructuredPostal.CONTENT_ITEM_TYPE)
            .withValue(StructuredPostal.FORMATTED_ADDRESS, formatted)
            .withValue(StructuredPostal.TYPE, resolvedType)
            .apply {
                customLabel?.let { withValue(StructuredPostal.LABEL, it) }
            }
            .build()
    }

    private fun buildGroupMembershipInsertOp(
        groupRowId: Long,
        rawContactId: Long?
    ): ContentProviderOperation =
        newDataInsert(rawContactId, GroupMembership.CONTENT_ITEM_TYPE)
            .withValue(GroupMembership.GROUP_ROW_ID, groupRowId)
            .build()

    private fun buildGroupSyncOps(
        rawContactId: Long,
        desiredGroups: Set<String>,
        accountName: String?,
        accountType: String?
    ): List<ContentProviderOperation> {
        val desiredTitles = desiredGroups
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinctBy { it.lowercase(Locale.ROOT) }
        val desiredLower = desiredTitles.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

        val existing = queryExistingGroupMemberships(rawContactId)
        val existingLower = existing
            .mapNotNull { it.title?.trim()?.takeIf(String::isNotEmpty)?.lowercase(Locale.ROOT) }
            .toSet()

        val ops = ArrayList<ContentProviderOperation>()
        val toAdd = desiredTitles.filter { it.lowercase(Locale.ROOT) !in existingLower }
        if (toAdd.isNotEmpty()) {
            val resolvedIds = resolveGroupRowIdsForTitles(
                titles = toAdd,
                accountName = accountName?.trim()?.takeIf { it.isNotEmpty() },
                accountType = accountType?.trim()?.takeIf { it.isNotEmpty() }
            )
            resolvedIds.forEach { groupRowId ->
                ops.add(buildGroupMembershipInsertOp(groupRowId, rawContactId))
            }
        }

        for (membership in existing) {
            val titleLower = membership.title?.trim()?.takeIf(String::isNotEmpty)?.lowercase(Locale.ROOT)
                ?: continue
            if (titleLower !in desiredLower) {
                ops.add(
                    ContentProviderOperation.newDelete(ContactsContract.Data.CONTENT_URI)
                        .withSelection("${ContactsContract.Data._ID} = ?", arrayOf(membership.dataRowId.toString()))
                        .build()
                )
            }
        }
        return ops
    }

    private fun resolveGroupRowIdsForTitles(
        titles: Collection<String>,
        accountName: String?,
        accountType: String?
    ): List<Long> {
        val cleanTitles = titles.map(String::trim).filter(String::isNotEmpty).distinctBy { it.lowercase(Locale.ROOT) }
        if (cleanTitles.isEmpty()) return emptyList()
        val hasAccount = accountName != null && accountType != null
        val resolvedName = if (hasAccount) accountName else null
        val resolvedType = if (hasAccount) accountType else null
        return cleanTitles.mapNotNull { title ->
            findOrCreateGroupRowId(title, resolvedName, resolvedType)
        }
    }

    private fun findOrCreateGroupRowId(
        title: String,
        accountName: String?,
        accountType: String?
    ): Long? {
        val existingId = runCatchingCancellable {
            val selection = if (accountName != null && accountType != null) {
                "${ContactsContract.Groups.DELETED} = 0 AND ${ContactsContract.Groups.TITLE} = ? AND " +
                    "${ContactsContract.Groups.ACCOUNT_NAME} = ? AND ${ContactsContract.Groups.ACCOUNT_TYPE} = ?"
            } else {
                "${ContactsContract.Groups.DELETED} = 0 AND ${ContactsContract.Groups.TITLE} = ? AND " +
                    "${ContactsContract.Groups.ACCOUNT_NAME} IS NULL AND ${ContactsContract.Groups.ACCOUNT_TYPE} IS NULL"
            }
            val args = if (accountName != null && accountType != null) {
                arrayOf(title, accountName, accountType)
            } else {
                arrayOf(title)
            }
            resolver.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(ContactsContract.Groups._ID),
                selection,
                args,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getLong(0).takeIf { it > 0L } else null
            }
        }.getOrNull()
        if (existingId != null) return existingId

        return runCatchingCancellable {
            val values = ContentValues().apply {
                put(ContactsContract.Groups.TITLE, title)
                put(ContactsContract.Groups.GROUP_VISIBLE, 1)
                if (accountName != null && accountType != null) {
                    put(ContactsContract.Groups.ACCOUNT_NAME, accountName)
                    put(ContactsContract.Groups.ACCOUNT_TYPE, accountType)
                }
            }
            resolver.insert(ContactsContract.Groups.CONTENT_URI, values)
                ?.let(ContentUris::parseId)
                ?.takeIf { it > 0L }
        }.getOrNull()
    }

    private fun queryExistingGroupMemberships(rawContactId: Long): List<ExistingGroupMembership> {
        val rows = runCatchingCancellable {
            val list = ArrayList<Pair<Long, Long>>()
            resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID, GroupMembership.GROUP_ROW_ID),
                "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(rawContactId.toString(), GroupMembership.CONTENT_ITEM_TYPE),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val dataId = cursor.getLong(0)
                    val groupRowId = cursor.getLong(1)
                    if (dataId > 0L && groupRowId > 0L) list.add(dataId to groupRowId)
                }
            }
            list
        }.getOrDefault(emptyList())
        if (rows.isEmpty()) return emptyList()

        val titlesById = HashMap<Long, String>()
        rows.map { it.second }.distinct().chunked(MAX_SQL_IN_PARAMS).forEach { chunk ->
            runCatchingCancellable {
                val placeholders = chunk.joinToString(",") { "?" }
                resolver.query(
                    ContactsContract.Groups.CONTENT_URI,
                    arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE),
                    "${ContactsContract.Groups._ID} IN ($placeholders)",
                    chunk.map(Long::toString).toTypedArray(),
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val title = if (cursor.isNull(1)) null else cursor.getString(1)
                        if (id > 0L && !title.isNullOrBlank()) titlesById[id] = title.trim()
                    }
                }
            }
        }
        return rows.map { (dataId, groupRowId) ->
            ExistingGroupMembership(dataId, groupRowId, titlesById[groupRowId])
        }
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

    private fun deleteRawContactOp(rawContactId: Long): ContentProviderOperation =
        ContentProviderOperation.newDelete(ContactsContract.RawContacts.CONTENT_URI)
            .withSelection(
                "${ContactsContract.RawContacts._ID} = ?",
                arrayOf(rawContactId.toString())
            )
            .build()

    private fun resolveWritableRawContactId(contact: ContactRecord): Long? {
        contact.rawContactId?.takeIf { it > 0L }?.let { return it }
        if (contact.id <= 0L) return null
        val rawContacts = queryRawContactsForContact(contact.id)
        return rawContacts.firstOrNull { !it.isReadOnly }?.rawContactId
            ?: rawContacts.firstOrNull()?.rawContactId
    }

    private fun queryRawContactMeta(rawContactId: Long): RawContactMeta? {
        if (rawContactId <= 0L) return null
        return runCatchingCancellable {
            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                RAW_CONTACT_META_PROJECTION,
                "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(rawContactId.toString()),
                null
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                readRawContactMeta(cursor)
            }
        }.getOrNull()
    }

    private fun queryRawContactsForContact(contactId: Long): List<RawContactMeta> {
        if (contactId <= 0L) return emptyList()
        return runCatchingCancellable {
            val result = ArrayList<RawContactMeta>()
            resolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                RAW_CONTACT_META_PROJECTION,
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(contactId.toString()),
                "${ContactsContract.RawContacts._ID} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    readRawContactMeta(cursor)?.let(result::add)
                }
            }
            result
        }.getOrDefault(emptyList())
    }

    private fun readRawContactMeta(cursor: android.database.Cursor): RawContactMeta? {
        val idIdx = cursor.getColumnIndex(ContactsContract.RawContacts._ID)
        if (idIdx < 0 || cursor.isNull(idIdx)) return null
        val rawId = cursor.getLong(idIdx)
        if (rawId <= 0L) return null
        val nameIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_NAME)
        val typeIdx = cursor.getColumnIndex(ContactsContract.RawContacts.ACCOUNT_TYPE)
        val readOnlyIdx = cursor.getColumnIndex(COL_RAW_CONTACT_IS_READ_ONLY)
        val accName = if (nameIdx >= 0 && !cursor.isNull(nameIdx)) cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() } else null
        val accType = if (typeIdx >= 0 && !cursor.isNull(typeIdx)) cursor.getString(typeIdx)?.trim()?.takeIf { it.isNotEmpty() } else null
        val flagReadOnly = readOnlyIdx >= 0 && !cursor.isNull(readOnlyIdx) && cursor.getInt(readOnlyIdx) == 1
        return RawContactMeta(
            rawContactId = rawId,
            accountName = accName,
            accountType = accType,
            isReadOnly = flagReadOnly || isAccountReadOnly(accType)
        )
    }

    private fun resolveContactIdFromRaw(rawContactId: Long): Long? {
        if (rawContactId <= 0L) return null
        return runCatchingCancellable {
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
        runCatchingCancellable {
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

    private fun loadExistingDedupeIndex(): DedupeIndex {
        val index = DedupeIndex()
        runCatchingCancellable {
            val phonesByContact = HashMap<Long, MutableList<String>>()
            val emailsByContact = HashMap<Long, MutableList<String>>()
            val namesByContact = HashMap<Long, String>()

            resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(
                    ContactsContract.Data.CONTACT_ID,
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.Data.DATA1
                ),
                "${ContactsContract.Data.MIMETYPE} IN (?, ?, ?)",
                arrayOf(Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, StructuredName.CONTENT_ITEM_TYPE),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val cid = if (cursor.isNull(0)) continue else cursor.getLong(0)
                    val mime = if (cursor.isNull(1)) continue else cursor.getString(1)
                    val value = if (cursor.isNull(2)) continue else cursor.getString(2)?.trim().orEmpty()
                    if (cid <= 0L || value.isEmpty()) continue
                    when (mime) {
                        Phone.CONTENT_ITEM_TYPE -> phonesByContact.getOrPut(cid) { ArrayList() }.add(value)
                        Email.CONTENT_ITEM_TYPE -> emailsByContact.getOrPut(cid) { ArrayList() }.add(value)
                        StructuredName.CONTENT_ITEM_TYPE -> namesByContact.putIfAbsent(cid, value)
                    }
                }
            }

            val allIds = phonesByContact.keys + emailsByContact.keys + namesByContact.keys
            for (cid in allIds) {
                index.register(
                    ContactRecord(
                        id = cid,
                        displayName = namesByContact[cid].orEmpty(),
                        phones = phonesByContact[cid].orEmpty(),
                        emails = emailsByContact[cid].orEmpty()
                    ),
                    isPartial = true
                )
            }
        }
        return index
    }

    private fun loadContactForMerge(contactId: Long): ContactRecord? {
        if (contactId <= 0L) return null
        return ContactsRepository(resolver).loadContactByIdSync(contactId)
    }

    private fun mergeMissingFields(existing: ContactRecord, incoming: ContactRecord): ContactRecord =
        mergeContactMissingFields(existing, incoming)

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
    ): Result<Array<ContentProviderResult>> = runCatchingCancellable {
        resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(operations))
    }

    private fun applyInChunksResult(operations: List<ContentProviderOperation>): WriteResult {
        if (operations.isEmpty()) return WriteResult.Success()
        return runCatchingCancellable {
            operations.chunked(MAX_OPERATIONS).forEach { chunk ->
                resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(chunk))
            }
            WriteResult.Success()
        }.getOrElse { error ->
            failureFromError(error, "Failed to apply contacts batch")
        }
    }

    private fun applyPerOpWithFallback(operations: List<ContentProviderOperation>): BatchApplyOutcome {
        var failedCount = 0
        var firstError: String? = null
        operations.chunked(MAX_OPERATIONS).forEach { chunk ->
            val chunkResult = runCatchingCancellable {
                resolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(chunk))
            }
            if (chunkResult.isFailure) {
                chunk.forEach { op ->
                    val single = runCatchingCancellable {
                        resolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(op))
                    }
                    single.exceptionOrNull()?.let { error ->
                        failedCount++
                        if (firstError == null) {
                            firstError = if (error is SecurityException) {
                                ERROR_WRITE_PERMISSION_DENIED
                            } else {
                                "Operation failed"
                            }
                        }
                    }
                }
            }
        }
        return BatchApplyOutcome(failedCount = failedCount, firstError = firstError)
    }

    private fun applyInChunks(operations: List<ContentProviderOperation>): Boolean =
        applyInChunksResult(operations) is WriteResult.Success

    private fun failureFromError(error: Throwable, fallback: String): WriteResult.Failure =
        if (error is SecurityException) {
            WriteResult.Failure(ERROR_WRITE_PERMISSION_DENIED, error)
        } else {
            WriteResult.Failure(fallback, error)
        }

    private fun recordError(errors: MutableList<String>, message: String) {
        if (errors.size < MAX_RECORDED_ERRORS) {
            errors.add(message)
        }
    }

    private data class RawContactMeta(
        val rawContactId: Long,
        val accountName: String?,
        val accountType: String?,
        val isReadOnly: Boolean
    )

    private data class ExistingGroupMembership(
        val dataRowId: Long,
        val groupRowId: Long,
        val title: String?
    )

    private data class BatchApplyOutcome(
        val failedCount: Int,
        val firstError: String?
    )

    private data class DedupeMatch(val record: ContactRecord?, val isPartial: Boolean = false)

    private class DedupeIndex {
        private val byPhone = HashMap<String, DedupeMatch>()
        private val byEmail = HashMap<String, DedupeMatch>()
        private val byNameOnly = HashMap<String, DedupeMatch>()

        fun findMatch(contact: ContactRecord): DedupeMatch? {
            for (phone in contact.effectivePhones()) {
                val key = PhoneNormalizer.canonicalComparisonKey(phone.number) ?: continue
                byPhone[key]?.let { return it }
            }
            for (email in contact.effectiveEmails()) {
                val key = email.address.trim().lowercase(Locale.ROOT)
                if (key.isEmpty()) continue
                byEmail[key]?.let { return it }
            }
            if (contact.effectivePhones().isEmpty() && contact.effectiveEmails().isEmpty()) {
                val nameKey = contact.displayName.trim().lowercase(Locale.ROOT)
                if (nameKey.isNotEmpty()) {
                    byNameOnly[nameKey]?.let { return it }
                }
            }
            return null
        }

        fun register(contact: ContactRecord, isPartial: Boolean = false) {
            val entry = DedupeMatch(contact, isPartial)
            val phones = contact.effectivePhones()
            val emails = contact.effectiveEmails()
            for (phone in phones) {
                val key = PhoneNormalizer.canonicalComparisonKey(phone.number) ?: continue
                if (!isPartial || key !in byPhone) {
                    byPhone[key] = entry
                }
            }
            for (email in emails) {
                val key = email.address.trim().lowercase(Locale.ROOT)
                if (key.isNotEmpty() && (!isPartial || key !in byEmail)) {
                    byEmail[key] = entry
                }
            }
            if (phones.isEmpty() && emails.isEmpty()) {
                val nameKey = contact.displayName.trim().lowercase(Locale.ROOT)
                if (nameKey.isNotEmpty() && (!isPartial || nameKey !in byNameOnly)) {
                    byNameOnly[nameKey] = entry
                }
            }
        }

        companion object {
            fun fromContacts(contacts: List<ContactRecord>): DedupeIndex =
                DedupeIndex().apply { contacts.forEach { register(it, isPartial = false) } }
        }
    }

    companion object {
        private const val MAX_OPERATIONS = 400
        private const val MAX_SQL_IN_PARAMS = 500
        private const val MAX_PHOTO_BYTES = 2 * 1024 * 1024
        private const val MAX_RECORDED_ERRORS = 20
        private const val NO_CONTACT_ID = -1L
        private const val COL_RAW_CONTACT_IS_READ_ONLY = "raw_contact_is_read_only"
        internal const val ERROR_WRITE_PERMISSION_DENIED = "Missing WRITE_CONTACTS permission"

        private val RAW_CONTACT_META_PROJECTION = arrayOf(
            ContactsContract.RawContacts._ID,
            ContactsContract.RawContacts.ACCOUNT_NAME,
            ContactsContract.RawContacts.ACCOUNT_TYPE,
            COL_RAW_CONTACT_IS_READ_ONLY
        )

        private val READ_ONLY_ACCOUNT_TYPES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thoughtcrime.securesms",
            "com.viber.voip",
            "com.skype.raider",
            "com.facebook.auth.login",
            "com.facebook.messenger",
            "com.instagram.android",
            "com.linkedin.android",
            "com.twitter.android.auth.login",
            "com.google.android.apps.tachyon"
        )
    }
}

internal fun mergeContactMissingFields(existing: ContactRecord, incoming: ContactRecord): ContactRecord {
    fun phoneKey(raw: String): String =
        PhoneNormalizer.canonicalComparisonKey(raw)
            ?: raw.filterNot(Char::isWhitespace)

    val existingPhoneKeys = existing.effectivePhones()
        .map { phoneKey(it.number) }
        .filter(String::isNotEmpty)
        .toHashSet()
    val addedPhones = incoming.effectivePhones().filter { entry ->
        val key = phoneKey(entry.number)
        key.isNotEmpty() && existingPhoneKeys.add(key)
    }
    val existingEmailKeys = existing.effectiveEmails()
        .map { it.address.trim().lowercase(Locale.ROOT) }
        .filter(String::isNotEmpty)
        .toHashSet()
    val addedEmails = incoming.effectiveEmails().filter { entry ->
        val key = entry.address.trim().lowercase(Locale.ROOT)
        key.isNotEmpty() && existingEmailKeys.add(key)
    }
    val existingNote = existing.note.trim()
    val incomingNote = incoming.note.trim()
    val mergedNote = when {
        existingNote.isEmpty() -> incomingNote
        incomingNote.isEmpty() || existingNote == incomingNote || existingNote.contains(incomingNote) -> existingNote
        incomingNote.contains(existingNote) -> incomingNote
        else -> "$existingNote\n$incomingNote"
    }
    val mergedGroups = existing.groups + incoming.groups.map(String::trim).filter(String::isNotEmpty)
    val mergedWebsites = (existing.websites + incoming.websites.map(String::trim).filter(String::isNotEmpty)).distinct()
    val mergedAddresses = (existing.addresses + incoming.addresses).distinctBy { it.formatted.trim().lowercase(Locale.ROOT) }
    val mergedPhoneEntries = existing.effectivePhones() + addedPhones
    val mergedEmailEntries = existing.effectiveEmails() + addedEmails
    return existing.copy(
        displayName = existing.displayName.ifBlank { incoming.displayName.trim() },
        phones = mergedPhoneEntries.map(PhoneEntry::number),
        emails = mergedEmailEntries.map(EmailEntry::address),
        phoneEntries = mergedPhoneEntries,
        emailEntries = mergedEmailEntries,
        organization = existing.organization.ifBlank { incoming.organization.trim() },
        title = existing.title.ifBlank { incoming.title.trim() },
        birthday = existing.birthday?.takeIf(String::isNotBlank) ?: incoming.birthday?.trim()?.takeIf(String::isNotBlank),
        note = mergedNote,
        favorite = existing.favorite || incoming.favorite,
        addresses = mergedAddresses,
        websites = mergedWebsites,
        groups = mergedGroups
    )
}
