package team.pharos.dialer.data

import android.content.ContentResolver
import android.content.ContentValues
import android.content.SharedPreferences
import android.database.Cursor
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Data
import androidx.core.content.edit
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import team.pharos.common.PhoneNormalizer
import team.pharos.common.runCatchingCancellable

class DialerRepository(
    private val resolver: ContentResolver?,
    private val dao: PharosDialerDao? = null,
    private val prefs: SharedPreferences? = null
) {

    fun getSelectedSimIndex(): Int =
        (prefs?.getInt(KEY_SELECTED_SIM_INDEX, 0) ?: 0).coerceAtLeast(0)

    fun setSelectedSimIndex(index: Int) {
        val safeIndex = index.coerceAtLeast(0)
        prefs?.edit { putInt(KEY_SELECTED_SIM_INDEX, safeIndex) }
    }

    fun observeRecordingRules(): Flow<List<RecordingRuleEntity>> =
        dao?.observeRecordingRules() ?: flowOf(emptyList())

    suspend fun getRecordingRules(): List<RecordingRuleEntity> = withContext(Dispatchers.IO) {
        val dialerDao = dao ?: return@withContext emptyList()
        runCatchingCancellable { dialerDao.getAllRecordingRules() }.getOrDefault(emptyList())
    }

    suspend fun upsertRecordingRule(
        targetNumber: String,
        action: String,
        label: String = "",
        id: Long = 0L
    ): Long? = withContext(Dispatchers.IO) {
        val dialerDao = dao ?: return@withContext null
        val trimmedNumber = targetNumber.trim()
        if (trimmedNumber.isEmpty() || trimmedNumber.length > MAX_RULE_PHONE_LENGTH) {
            return@withContext null
        }
        val normalizedAction = normalizeRecordingRuleAction(action) ?: return@withContext null
        val canonicalNumber = CallLogGrouper.phoneGroupKey(trimmedNumber).ifEmpty { trimmedNumber }
        val cleanLabel = label.trim().take(MAX_RULE_LABEL_LENGTH)

        runCatchingCancellable {
            recordingRuleUpsertMutex.withLock {
                val resolvedId = if (id > 0L) {
                    id
                } else {
                    dialerDao.getAllRecordingRules()
                        .firstOrNull { CallLogGrouper.phoneGroupKey(it.targetNumber) == canonicalNumber }
                        ?.id
                        ?: 0L
                }
                dialerDao.upsertRecordingRule(
                    RecordingRuleEntity(
                        id = resolvedId,
                        targetNumber = canonicalNumber,
                        action = normalizedAction,
                        label = cleanLabel
                    )
                )
            }
        }.getOrNull()
    }

    suspend fun deleteRecordingRule(id: Long): Boolean = withContext(Dispatchers.IO) {
        val dialerDao = dao ?: return@withContext false
        if (id <= 0L) return@withContext false
        runCatchingCancellable { dialerDao.deleteRecordingRule(id) > 0 }.getOrDefault(false)
    }

    suspend fun clearRecordingRules(): Int = withContext(Dispatchers.IO) {
        val dialerDao = dao ?: return@withContext 0
        runCatchingCancellable { dialerDao.clearRecordingRules() }.getOrDefault(0)
    }

    suspend fun loadContactsForDialer(): List<DialerContactInfo> = withContext(Dispatchers.IO) {
        val contentResolver = resolver ?: return@withContext emptyList()
        runCatchingCancellable {
            loadContactsBulk(contentResolver)
        }.getOrDefault(emptyList())
    }

    suspend fun loadCallLog(
        limit: Int = DEFAULT_CALL_LOG_LIMIT,
        recordedNumbersOrTimes: List<CallRecordingEntity>? = null
    ): List<CallLogEntry> = withContext(Dispatchers.IO) {
        val contentResolver = resolver ?: return@withContext emptyList()
        if (limit <= 0) return@withContext emptyList()

        runCatchingCancellable {
            val contactLookup = buildContactLookup(loadContactsSafely(contentResolver))
            val recordingIndex = RecordingMatchIndex.from(recordedNumbersOrTimes)
            queryCallLog(contentResolver, limit, contactLookup, recordingIndex)
        }.getOrDefault(emptyList())
    }

    suspend fun deleteCallLogEntries(ids: List<Long>): Int = withContext(Dispatchers.IO) {
        val contentResolver = resolver ?: return@withContext 0
        val validIds = ids.filter { it > 0L }.distinct()
        if (validIds.isEmpty()) return@withContext 0

        runCatchingCancellable {
            var totalDeleted = 0
            for (chunk in validIds.chunked(MAX_SQL_IN_PARAMS)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val selection = "${CallLog.Calls._ID} IN ($placeholders)"
                val selectionArgs = Array(chunk.size) { index -> chunk[index].toString() }
                totalDeleted += contentResolver.delete(
                    CallLog.Calls.CONTENT_URI,
                    selection,
                    selectionArgs
                )
            }
            totalDeleted
        }.getOrDefault(0)
    }

    suspend fun markMissedCallsRead(): Int =
        markCallLogTypeRead(CallLog.Calls.MISSED_TYPE)

    suspend fun clearUnreadRejected(): Int =
        markCallLogTypeRead(CallLog.Calls.REJECTED_TYPE)

    private suspend fun markCallLogTypeRead(callType: Int): Int = withContext(Dispatchers.IO) {
        val contentResolver = resolver ?: return@withContext 0
        runCatchingCancellable {
            val values = ContentValues().apply {
                put(CallLog.Calls.IS_READ, 1)
                put(CallLog.Calls.NEW, 0)
            }
            val selection =
                "${CallLog.Calls.TYPE} = ? AND (${CallLog.Calls.IS_READ} = 0 OR ${CallLog.Calls.NEW} = 1)"
            val selectionArgs = arrayOf(callType.toString())
            contentResolver.update(
                CallLog.Calls.CONTENT_URI,
                values,
                selection,
                selectionArgs
            )
        }.getOrDefault(0)
    }

    private fun loadContactsSafely(contentResolver: ContentResolver): List<DialerContactInfo> =
        runCatchingCancellable {
            loadContactsBulk(contentResolver)
        }.getOrDefault(emptyList())

    private fun loadContactsBulk(contentResolver: ContentResolver): List<DialerContactInfo> {
        val builders = LinkedHashMap<Long, MutableContactBuilder>()

        contentResolver.query(
            Phone.CONTENT_URI,
            PHONE_PROJECTION,
            null,
            null,
            "${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC"
        )?.use { cursor ->
            val contactIdIdx = cursor.getColumnIndex(Phone.CONTACT_ID)
            val nameIdx = cursor.getColumnIndex(Phone.DISPLAY_NAME_PRIMARY)
            val numberIdx = cursor.getColumnIndex(Phone.NUMBER)
            if (contactIdIdx < 0 || numberIdx < 0) return emptyList()

            while (cursor.moveToNext()) {
                val contactId = cursor.getLong(contactIdIdx)
                if (contactId <= 0L) continue
                val number = cursor.stringOrNull(numberIdx)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: continue
                val displayName = cursor.stringOrNull(nameIdx)?.trim().orEmpty()

                val builder = builders.getOrPut(contactId) {
                    MutableContactBuilder(contactId = contactId, displayName = displayName)
                }
                if (builder.displayName.isEmpty() && displayName.isNotEmpty()) {
                    builder.displayName = displayName
                }
                builder.addPhone(number)
            }
        }

        if (builders.isEmpty()) return emptyList()

        contentResolver.query(
            Data.CONTENT_URI,
            DATA_METADATA_PROJECTION,
            "${Data.MIMETYPE} IN (?, ?)",
            arrayOf(Organization.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE),
            null
        )?.use { cursor ->
            val contactIdIdx = cursor.getColumnIndex(Data.CONTACT_ID)
            val mimeIdx = cursor.getColumnIndex(Data.MIMETYPE)
            val data1Idx = cursor.getColumnIndex(Data.DATA1)
            if (contactIdIdx < 0 || mimeIdx < 0 || data1Idx < 0) return@use

            while (cursor.moveToNext()) {
                val contactId = cursor.getLong(contactIdIdx)
                val builder = builders[contactId] ?: continue
                val value = cursor.stringOrNull(data1Idx)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: continue
                when (cursor.stringOrNull(mimeIdx)) {
                    Organization.CONTENT_ITEM_TYPE -> {
                        if (builder.organization.isEmpty()) {
                            builder.organization = value
                        }
                    }
                    Note.CONTENT_ITEM_TYPE -> {
                        if (builder.note.isEmpty()) {
                            builder.note = value
                        }
                    }
                }
            }
        }

        return builders.values
            .map { it.build() }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName })
    }

    private fun queryCallLog(
        contentResolver: ContentResolver,
        limit: Int,
        contactLookup: ContactPhoneLookup,
        recordingIndex: RecordingMatchIndex
    ): List<CallLogEntry> {
        val entries = ArrayList<CallLogEntry>(minOf(limit, 128))
        val usedRecordingIds = HashSet<Long>()

        contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            CALL_LOG_PROJECTION,
            null,
            null,
            "${CallLog.Calls.DATE} DESC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
            val numberIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
            val cachedNameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
            val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
            val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
            val durationIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
            val isReadIdx = cursor.getColumnIndex(CallLog.Calls.IS_READ)
            val accountIdIdx = cursor.getColumnIndex(CallLog.Calls.PHONE_ACCOUNT_ID)
            if (idIdx < 0) return emptyList()

            while (cursor.moveToNext() && entries.size < limit) {
                val id = cursor.getLong(idIdx)
                val number = cursor.stringOrNull(numberIdx)?.trim().orEmpty()
                val cachedName = cursor.stringOrNull(cachedNameIdx)?.trim().orEmpty()
                val direction = mapDirection(cursor.intOrZero(typeIdx))
                val timestampMillis = cursor.longOrZero(dateIdx)
                val durationSeconds = cursor.longOrZero(durationIdx).coerceAtLeast(0L)
                val isRead = if (isReadIdx >= 0 && !cursor.isNull(isReadIdx)) {
                    cursor.getInt(isReadIdx) != 0
                } else {
                    true
                }
                val simLabel = cursor.stringOrNull(accountIdIdx)?.trim()?.takeIf { it.isNotEmpty() }

                val matchedContact = contactLookup.find(number)
                val matchedRecording = recordingIndex.findBestMatch(
                    number = number,
                    callTimestampMillis = timestampMillis,
                    usedRecordingIds = usedRecordingIds
                )
                if (matchedRecording != null && matchedRecording.id > 0L) {
                    usedRecordingIds.add(matchedRecording.id)
                }

                entries.add(
                    CallLogEntry(
                        id = id,
                        number = number,
                        contactName = matchedContact?.displayName?.takeIf { it.isNotEmpty() }
                            ?: cachedName,
                        contactId = matchedContact?.contactId,
                        direction = direction,
                        timestampMillis = timestampMillis,
                        durationSeconds = durationSeconds,
                        simLabel = simLabel,
                        isRead = isRead,
                        hasRecording = matchedRecording != null,
                        recordingId = matchedRecording?.id,
                        organization = matchedContact?.organization.orEmpty()
                    )
                )
            }
        }
        return entries
    }

    private fun buildContactLookup(contacts: List<DialerContactInfo>): ContactPhoneLookup {
        val byNormalized = HashMap<String, DialerContactInfo>(contacts.size * 2)
        val bySuffix10 = HashMap<String, DialerContactInfo>(contacts.size * 2)

        for (contact in contacts) {
            for (phone in contact.phones) {
                val key = CallLogGrouper.phoneGroupKey(phone)
                if (key.isNotEmpty()) {
                    byNormalized.putIfAbsent(key, contact)
                }
                val suffix = PhoneNormalizer.suffix10(phone)
                if (!suffix.isNullOrEmpty()) {
                    bySuffix10.putIfAbsent(suffix, contact)
                }
            }
        }
        return ContactPhoneLookup(byNormalized = byNormalized, bySuffix10 = bySuffix10)
    }

    private fun mapDirection(callLogType: Int): CallDirection = when (callLogType) {
        CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING
        CallLog.Calls.OUTGOING_TYPE -> CallDirection.OUTGOING
        CallLog.Calls.MISSED_TYPE -> CallDirection.MISSED
        CallLog.Calls.REJECTED_TYPE -> CallDirection.REJECTED
        CallLog.Calls.BLOCKED_TYPE -> CallDirection.BLOCKED
        CallLog.Calls.VOICEMAIL_TYPE -> CallDirection.VOICEMAIL
        else -> CallDirection.UNKNOWN
    }

    private class MutableContactBuilder(
        val contactId: Long,
        var displayName: String,
        var organization: String = "",
        var note: String = ""
    ) {
        private val phones = ArrayList<String>(2)
        private val seenPhoneKeys = HashSet<String>(2)

        fun addPhone(number: String) {
            val key = CallLogGrouper.phoneGroupKey(number)
            if (key.isNotEmpty() && seenPhoneKeys.add(key)) {
                phones.add(number)
            }
        }

        fun build(): DialerContactInfo = DialerContactInfo(
            contactId = contactId,
            displayName = displayName,
            phones = phones.toList(),
            organization = organization,
            note = note
        )
    }

    private class ContactPhoneLookup(
        private val byNormalized: Map<String, DialerContactInfo>,
        private val bySuffix10: Map<String, DialerContactInfo>
    ) {
        fun find(number: String): DialerContactInfo? {
            if (number.isBlank()) return null
            val key = CallLogGrouper.phoneGroupKey(number)
            if (key.isNotEmpty()) {
                byNormalized[key]?.let { return it }
            }
            val suffix = PhoneNormalizer.suffix10(number)
            if (!suffix.isNullOrEmpty()) {
                bySuffix10[suffix]?.let { return it }
            }
            return null
        }
    }

    private class RecordingMatchIndex(
        private val byNormalized: Map<String, List<CallRecordingEntity>>,
        private val bySuffix10: Map<String, List<CallRecordingEntity>>
    ) {
        fun findBestMatch(
            number: String,
            callTimestampMillis: Long,
            usedRecordingIds: Set<Long>
        ): CallRecordingEntity? {
            if (number.isBlank() || (byNormalized.isEmpty() && bySuffix10.isEmpty())) return null

            val key = CallLogGrouper.phoneGroupKey(number)
            val candidates = (if (key.isNotEmpty()) byNormalized[key] else null)
                ?: PhoneNormalizer.suffix10(number)?.let { bySuffix10[it] }
                ?: return null

            var best: CallRecordingEntity? = null
            var bestDelta = Long.MAX_VALUE
            for (candidate in candidates) {
                if (candidate.id > 0L && candidate.id in usedRecordingIds) continue
                val delta = abs(candidate.startedAtMillis - callTimestampMillis)
                if (delta <= RECORDING_MATCH_TOLERANCE_MILLIS && delta < bestDelta) {
                    bestDelta = delta
                    best = candidate
                }
            }
            return best
        }

        companion object {
            private val EMPTY = RecordingMatchIndex(emptyMap(), emptyMap())

            fun from(recordings: List<CallRecordingEntity>?): RecordingMatchIndex {
                if (recordings.isNullOrEmpty()) return EMPTY
                val byNormalized = HashMap<String, MutableList<CallRecordingEntity>>()
                val bySuffix10 = HashMap<String, MutableList<CallRecordingEntity>>()

                for (recording in recordings) {
                    val key = CallLogGrouper.phoneGroupKey(recording.phoneNumber)
                    if (key.isNotEmpty()) {
                        byNormalized.getOrPut(key) { ArrayList(2) }.add(recording)
                    }
                    val suffix = PhoneNormalizer.suffix10(recording.phoneNumber)
                    if (!suffix.isNullOrEmpty()) {
                        bySuffix10.getOrPut(suffix) { ArrayList(2) }.add(recording)
                    }
                }
                return RecordingMatchIndex(byNormalized = byNormalized, bySuffix10 = bySuffix10)
            }
        }
    }

    private fun Cursor.stringOrNull(columnIndex: Int): String? =
        if (columnIndex >= 0 && !isNull(columnIndex)) getString(columnIndex) else null

    private fun Cursor.intOrZero(columnIndex: Int): Int =
        if (columnIndex >= 0 && !isNull(columnIndex)) getInt(columnIndex) else 0

    private fun Cursor.longOrZero(columnIndex: Int): Long =
        if (columnIndex >= 0 && !isNull(columnIndex)) getLong(columnIndex) else 0L

    companion object {
        private val recordingRuleUpsertMutex = Mutex()
        const val DEFAULT_CALL_LOG_LIMIT = 300
        const val RECORDING_MATCH_TOLERANCE_MILLIS = 120_000L
        const val KEY_SELECTED_SIM_INDEX = "selected_sim_index"
        const val RECORDING_RULE_ACTION_ALLOW = "ALLOW"
        const val RECORDING_RULE_ACTION_DENY = "DENY"
        private const val MAX_RULE_PHONE_LENGTH = 64
        private const val MAX_RULE_LABEL_LENGTH = 80
        private const val MAX_SQL_IN_PARAMS = 400

        fun normalizeRecordingRuleAction(action: String): String? =
            when (action.trim().uppercase(Locale.ROOT)) {
                RECORDING_RULE_ACTION_ALLOW -> RECORDING_RULE_ACTION_ALLOW
                RECORDING_RULE_ACTION_DENY -> RECORDING_RULE_ACTION_DENY
                else -> null
            }

        private val PHONE_PROJECTION = arrayOf(
            Phone.CONTACT_ID,
            Phone.DISPLAY_NAME_PRIMARY,
            Phone.NUMBER
        )

        private val DATA_METADATA_PROJECTION = arrayOf(
            Data.CONTACT_ID,
            Data.MIMETYPE,
            Data.DATA1
        )

        private val CALL_LOG_PROJECTION = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.IS_READ,
            CallLog.Calls.PHONE_ACCOUNT_ID
        )
    }
}
