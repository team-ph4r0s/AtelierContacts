package team.pharos.messages.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract.PhoneLookup
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import team.pharos.common.PhoneNormalizer
import team.pharos.common.runCatchingCancellable

data class SimInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String
)

data class RawThreadRecord(
    val threadId: Long,
    val address: String,
    val addressKey: String,
    val snippet: String,
    val timestampMillis: Long,
    val messageCount: Int,
    val unreadCount: Int,
    val simSubscriptionId: Int
)

data class RawMessageRecord(
    val id: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val timestampMillis: Long,
    val type: Int,
    val status: Int,
    val isRead: Boolean,
    val simSubscriptionId: Int
)

class SmsRepository(
    context: Context,
    private val dao: PharosMessagesDao? = null
) {
    private val appContext: Context = context.applicationContext ?: context

    fun isDefaultSmsApp(): Boolean = runCatchingCancellable {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = appContext.getSystemService(RoleManager::class.java)
            roleManager?.isRoleHeld(RoleManager.ROLE_SMS) == true
        } else {
            Telephony.Sms.getDefaultSmsPackage(appContext) == appContext.packageName
        }
    }.getOrDefault(false)

    fun hasSmsPermissions(): Boolean =
        hasReadSmsPermission() && hasSendSmsPermission()

    fun hasReadSmsPermission(): Boolean =
        hasPermission(Manifest.permission.READ_SMS)

    fun hasSendSmsPermission(): Boolean =
        hasPermission(Manifest.permission.SEND_SMS)

    fun hasReadContactsPermission(): Boolean =
        hasPermission(Manifest.permission.READ_CONTACTS)

    @SuppressLint("MissingPermission")
    fun getActiveSimSubscriptions(): List<SimInfo> {
        if (!hasPermission(Manifest.permission.READ_PHONE_STATE)) {
            return fallbackSimList()
        }
        val subscriptions = runCatchingCancellable {
            val manager = appContext.getSystemService(SubscriptionManager::class.java)
                ?: return@runCatchingCancellable emptyList()
            val active = manager.activeSubscriptionInfoList.orEmpty()
            active
                .sortedBy { it.simSlotIndex }
                .map { info ->
                    val slot = info.simSlotIndex.coerceAtLeast(0)
                    val displayName = info.displayName?.toString()?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: "SIM ${slot + 1}"
                    val carrierName = info.carrierName?.toString()?.trim().orEmpty()
                    SimInfo(
                        subscriptionId = info.subscriptionId,
                        slotIndex = slot,
                        displayName = displayName,
                        carrierName = carrierName
                    )
                }
        }.getOrDefault(emptyList())

        return subscriptions.ifEmpty { fallbackSimList() }
    }

    suspend fun loadThreads(limit: Int = DEFAULT_THREAD_LIMIT): List<RawThreadRecord> =
        withContext(Dispatchers.IO) {
            if (limit <= 0 || !hasReadSmsPermission()) return@withContext emptyList()
            runCatchingCancellable {
                queryThreads(limit)
            }.getOrDefault(emptyList())
        }

    suspend fun loadMessagesForThread(
        threadId: Long,
        limit: Int = DEFAULT_MESSAGE_LIMIT
    ): List<RawMessageRecord> = withContext(Dispatchers.IO) {
        if (threadId <= 0L || limit <= 0 || !hasReadSmsPermission()) {
            return@withContext emptyList()
        }
        runCatchingCancellable {
            queryMessagesForThread(threadId, limit)
        }.getOrDefault(emptyList())
    }

    suspend fun sendSms(
        recipient: String,
        body: String,
        subscriptionId: Int = DEFAULT_SIM_SUBSCRIPTION_ID
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanRecipient = recipient.trim()
        if (cleanRecipient.isEmpty() || cleanRecipient.length > MAX_ADDRESS_LENGTH) {
            return@withContext Result.failure(IllegalArgumentException("Invalid recipient address"))
        }
        if (body.isBlank() || body.length > MAX_MESSAGE_BODY_LENGTH) {
            return@withContext Result.failure(IllegalArgumentException("Invalid message body"))
        }
        if (!hasSendSmsPermission()) {
            return@withContext Result.failure(SecurityException("SEND_SMS permission not granted"))
        }

        runCatchingCancellable {
            val smsManager = resolveSmsManager(subscriptionId)
            val parts = smsManager.divideMessage(body)
            if (!parts.isNullOrEmpty() && parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanRecipient, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanRecipient, null, body, null, null)
            }
            if (isDefaultSmsApp()) {
                recordSentMessageSafely(cleanRecipient, body, subscriptionId)
            }
        }
    }

    suspend fun markThreadRead(threadId: Long): Int = withContext(Dispatchers.IO) {
        if (threadId <= 0L || !isDefaultSmsApp()) return@withContext 0
        runCatchingCancellable {
            val values = ContentValues().apply {
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
            }
            val selection = "${Telephony.Sms.THREAD_ID} = ? AND ${Telephony.Sms.READ} = 0"
            val selectionArgs = arrayOf(threadId.toString())
            appContext.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                selection,
                selectionArgs
            )
        }.getOrDefault(0)
    }

    suspend fun deleteThread(threadId: Long): Int = withContext(Dispatchers.IO) {
        if (threadId <= 0L || !isDefaultSmsApp()) return@withContext 0
        runCatchingCancellable {
            appContext.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms.THREAD_ID} = ?",
                arrayOf(threadId.toString())
            )
        }.getOrDefault(0)
    }

    suspend fun deleteMessage(messageId: Long): Int = withContext(Dispatchers.IO) {
        if (messageId <= 0L || !isDefaultSmsApp()) return@withContext 0
        runCatchingCancellable {
            appContext.contentResolver.delete(
                Telephony.Sms.CONTENT_URI,
                "${Telephony.Sms._ID} = ?",
                arrayOf(messageId.toString())
            )
        }.getOrDefault(0)
    }

    suspend fun resolveContactName(address: String): String? = withContext(Dispatchers.IO) {
        if (!hasReadContactsPermission()) return@withContext null
        val trimmed = address.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ADDRESS_LENGTH || !trimmed.any(Char::isDigit)) {
            return@withContext null
        }
        runCatchingCancellable {
            val lookupUri = Uri.withAppendedPath(
                PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(trimmed)
            )
            appContext.contentResolver.query(
                lookupUri,
                CONTACT_LOOKUP_PROJECTION,
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(PhoneLookup.DISPLAY_NAME)
                if (nameIdx >= 0 && cursor.moveToFirst()) {
                    cursor.stringOrNull(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    // --- Thread metadata CRUD ---

    fun observeAllThreadMetadata(): Flow<List<ThreadMetadataEntity>> =
        dao?.observeAllThreadMetadata() ?: flowOf(emptyList())

    fun observeThreadMetadata(address: String): Flow<ThreadMetadataEntity?> {
        val key = canonicalAddressKey(address)
        return if (dao != null && key.isNotEmpty()) dao.observeThreadMetadata(key) else flowOf(null)
    }

    suspend fun getAllThreadMetadata(): List<ThreadMetadataEntity> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext emptyList()
        runCatchingCancellable { messagesDao.getAllThreadMetadata() }.getOrDefault(emptyList())
    }

    suspend fun getThreadMetadata(address: String): ThreadMetadataEntity? =
        withContext(Dispatchers.IO) {
            val messagesDao = dao ?: return@withContext null
            val key = canonicalAddressKey(address)
            if (key.isEmpty()) return@withContext null
            runCatchingCancellable { messagesDao.getThreadMetadata(key) }.getOrNull()
        }

    suspend fun setThreadPinned(address: String, isPinned: Boolean): Result<Unit> =
        updateThreadMetadata(address) { current ->
            current.copy(isPinned = isPinned, updatedAtMillis = System.currentTimeMillis())
        }

    suspend fun setThreadArchived(address: String, isArchived: Boolean): Result<Unit> =
        updateThreadMetadata(address) { current ->
            current.copy(isArchived = isArchived, updatedAtMillis = System.currentTimeMillis())
        }

    suspend fun setThreadMuted(address: String, isMuted: Boolean): Result<Unit> =
        updateThreadMetadata(address) { current ->
            current.copy(isMuted = isMuted, updatedAtMillis = System.currentTimeMillis())
        }

    suspend fun upsertThreadMetadata(metadata: ThreadMetadataEntity): Result<Unit> =
        withContext(Dispatchers.IO) {
            val messagesDao = dao ?: return@withContext dbUnavailableFailure()
            val key = canonicalAddressKey(metadata.addressKey)
            if (key.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Invalid address key"))
            }
            runCatchingCancellable {
                messagesDao.upsertThreadMetadata(
                    metadata.copy(addressKey = key, updatedAtMillis = System.currentTimeMillis())
                )
            }
        }

    suspend fun deleteThreadMetadata(address: String): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val key = canonicalAddressKey(address)
        if (key.isEmpty()) return@withContext Result.success(0)
        runCatchingCancellable { messagesDao.deleteThreadMetadata(key) }
    }

    // --- Spam rules CRUD ---

    fun observeSpamRules(): Flow<List<SpamRuleEntity>> =
        dao?.observeSpamRules() ?: flowOf(emptyList())

    suspend fun getAllSpamRules(): List<SpamRuleEntity> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext emptyList()
        runCatchingCancellable { messagesDao.getAllSpamRules() }.getOrDefault(emptyList())
    }

    suspend fun getSpamRule(id: Long): SpamRuleEntity? = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext null
        if (id <= 0L) return@withContext null
        runCatchingCancellable { messagesDao.getSpamRule(id) }.getOrNull()
    }

    suspend fun upsertSpamRule(
        pattern: String,
        matchType: String,
        action: String,
        label: String = "",
        uid: String? = null,
        id: Long = 0L
    ): Result<Long> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val cleanPattern = pattern.trim()
        if (cleanPattern.isEmpty() || cleanPattern.length > MAX_RULE_PATTERN_LENGTH) {
            return@withContext Result.failure(IllegalArgumentException("Invalid spam rule pattern"))
        }
        val normalizedMatchType = normalizeMatchType(matchType)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid match type"))
        val normalizedAction = normalizeRuleAction(action)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid rule action"))
        val resolvedUid = uid?.trim()?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString()
        val cleanLabel = label.trim().take(MAX_RULE_LABEL_LENGTH)

        runCatchingCancellable {
            messagesDao.upsertSpamRule(
                SpamRuleEntity(
                    id = id.coerceAtLeast(0L),
                    uid = resolvedUid,
                    pattern = cleanPattern,
                    matchType = normalizedMatchType,
                    action = normalizedAction,
                    label = cleanLabel,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun upsertSpamRule(rule: SpamRuleEntity): Result<Long> = upsertSpamRule(
        pattern = rule.pattern,
        matchType = rule.matchType,
        action = rule.action,
        label = rule.label,
        uid = rule.uid,
        id = rule.id
    )

    suspend fun deleteSpamRule(id: Long): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        if (id <= 0L) return@withContext Result.success(0)
        runCatchingCancellable { messagesDao.deleteSpamRule(id) }
    }

    suspend fun deleteSpamRuleByUid(uid: String): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val cleanUid = uid.trim()
        if (cleanUid.isEmpty()) return@withContext Result.success(0)
        runCatchingCancellable { messagesDao.deleteSpamRuleByUid(cleanUid) }
    }

    suspend fun clearSpamRules(): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        runCatchingCancellable { messagesDao.clearSpamRules() }
    }

    // --- Quarantined messages CRUD ---

    fun observeQuarantinedMessages(): Flow<List<QuarantinedMessageEntity>> =
        dao?.observeQuarantinedMessages() ?: flowOf(emptyList())

    fun observeQuarantinedCount(): Flow<Int> =
        dao?.observeQuarantinedCount() ?: flowOf(0)

    suspend fun getAllQuarantinedMessages(): List<QuarantinedMessageEntity> =
        withContext(Dispatchers.IO) {
            val messagesDao = dao ?: return@withContext emptyList()
            runCatchingCancellable { messagesDao.getAllQuarantinedMessages() }
                .getOrDefault(emptyList())
        }

    suspend fun saveQuarantinedMessage(
        sender: String,
        body: String,
        receivedAtMillis: Long,
        matchedRuleLabel: String,
        simSubscriptionId: Int = DEFAULT_SIM_SUBSCRIPTION_ID,
        uid: String? = null
    ): Result<Long> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val cleanSender = sender.trim().take(MAX_ADDRESS_LENGTH)
        if (cleanSender.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid sender"))
        }
        val cleanBody = body.take(MAX_MESSAGE_BODY_LENGTH)
        val cleanLabel = matchedRuleLabel.trim().take(MAX_RULE_LABEL_LENGTH)
        val resolvedUid = uid?.trim()?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString()

        runCatchingCancellable {
            messagesDao.upsertQuarantinedMessage(
                QuarantinedMessageEntity(
                    uid = resolvedUid,
                    sender = cleanSender,
                    body = cleanBody,
                    receivedAtMillis = receivedAtMillis,
                    matchedRuleLabel = cleanLabel,
                    simSubscriptionId = simSubscriptionId
                )
            )
        }
    }

    suspend fun upsertQuarantinedMessage(message: QuarantinedMessageEntity): Result<Long> =
        saveQuarantinedMessage(
            sender = message.sender,
            body = message.body,
            receivedAtMillis = message.receivedAtMillis,
            matchedRuleLabel = message.matchedRuleLabel,
            simSubscriptionId = message.simSubscriptionId,
            uid = message.uid
        )

    suspend fun deleteQuarantinedMessage(id: Long): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        if (id <= 0L) return@withContext Result.success(0)
        runCatchingCancellable { messagesDao.deleteQuarantinedMessage(id) }
    }

    suspend fun deleteQuarantinedMessageByUid(uid: String): Result<Int> =
        withContext(Dispatchers.IO) {
            val messagesDao = dao ?: return@withContext dbUnavailableFailure()
            val cleanUid = uid.trim()
            if (cleanUid.isEmpty()) return@withContext Result.success(0)
            runCatchingCancellable { messagesDao.deleteQuarantinedMessageByUid(cleanUid) }
        }

    suspend fun deleteQuarantinedOlderThan(cutoffMillis: Long): Result<Int> =
        withContext(Dispatchers.IO) {
            val messagesDao = dao ?: return@withContext dbUnavailableFailure()
            runCatchingCancellable { messagesDao.deleteQuarantinedOlderThan(cutoffMillis) }
        }

    suspend fun clearQuarantinedMessages(): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        runCatchingCancellable { messagesDao.clearQuarantinedMessages() }
    }

    // --- Message drafts CRUD ---

    fun observeAllDrafts(): Flow<List<MessageDraftEntity>> =
        dao?.observeAllDrafts() ?: flowOf(emptyList())

    fun observeDraft(address: String): Flow<MessageDraftEntity?> {
        val key = canonicalAddressKey(address)
        return if (dao != null && key.isNotEmpty()) dao.observeDraft(key) else flowOf(null)
    }

    suspend fun getDraft(address: String): MessageDraftEntity? = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext null
        val key = canonicalAddressKey(address)
        if (key.isEmpty()) return@withContext null
        runCatchingCancellable { messagesDao.getDraft(key) }.getOrNull()
    }

    suspend fun saveDraft(
        recipient: String,
        body: String,
        simSubscriptionId: Int = DEFAULT_SIM_SUBSCRIPTION_ID
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val cleanRecipient = recipient.trim().take(MAX_ADDRESS_LENGTH)
        val key = canonicalAddressKey(cleanRecipient)
        if (key.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid draft recipient"))
        }
        runCatchingCancellable {
            if (body.isBlank()) {
                messagesDao.deleteDraft(key)
            } else {
                messagesDao.upsertDraft(
                    MessageDraftEntity(
                        addressKey = key,
                        recipient = cleanRecipient,
                        body = body.take(MAX_MESSAGE_BODY_LENGTH),
                        simSubscriptionId = simSubscriptionId,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                )
            }
            Unit
        }
    }

    suspend fun deleteDraft(address: String): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val key = canonicalAddressKey(address)
        if (key.isEmpty()) return@withContext Result.success(0)
        runCatchingCancellable { messagesDao.deleteDraft(key) }
    }

    suspend fun clearDrafts(): Result<Int> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        runCatchingCancellable { messagesDao.clearDrafts() }
    }

    // --- Internal helpers ---

    private suspend fun updateThreadMetadata(
        address: String,
        transform: (ThreadMetadataEntity) -> ThreadMetadataEntity
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val messagesDao = dao ?: return@withContext dbUnavailableFailure()
        val key = canonicalAddressKey(address)
        if (key.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid address"))
        }
        runCatchingCancellable {
            val existing = messagesDao.getThreadMetadata(key)
                ?: ThreadMetadataEntity(addressKey = key)
            messagesDao.upsertThreadMetadata(transform(existing))
        }
    }

    private fun queryThreads(limit: Int): List<RawThreadRecord> {
        val builders = LinkedHashMap<Long, MutableThreadBuilder>()
        var scannedRows = 0

        appContext.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            SMS_THREAD_PROJECTION,
            null,
            null,
            "${Telephony.Sms.DATE} DESC"
        )?.use { cursor ->
            val threadIdIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
            val addressIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
            val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
            val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
            val subIdIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
            if (threadIdIdx < 0) return emptyList()

            while (cursor.moveToNext() && scannedRows < MAX_THREAD_SCAN_ROWS) {
                scannedRows++
                val threadId = cursor.longOrZero(threadIdIdx)
                if (threadId <= 0L) continue

                val address = cursor.stringOrNull(addressIdx)?.trim().orEmpty()
                val body = cursor.stringOrNull(bodyIdx).orEmpty()
                val date = cursor.longOrZero(dateIdx)
                val type = cursor.intOrZero(typeIdx)
                val isRead = if (readIdx >= 0 && !cursor.isNull(readIdx)) {
                    cursor.getInt(readIdx) != 0
                } else {
                    true
                }
                val subId = if (subIdIdx >= 0 && !cursor.isNull(subIdIdx)) {
                    cursor.getInt(subIdIdx)
                } else {
                    DEFAULT_SIM_SUBSCRIPTION_ID
                }

                val existing = builders[threadId]
                if (existing == null) {
                    if (builders.size >= limit) continue
                    builders[threadId] = MutableThreadBuilder(
                        threadId = threadId,
                        address = address,
                        snippet = body,
                        timestampMillis = date,
                        messageCount = 1,
                        unreadCount = if (!isRead && type == Telephony.Sms.MESSAGE_TYPE_INBOX) 1 else 0,
                        simSubscriptionId = subId
                    )
                } else {
                    if (existing.address.isEmpty() && address.isNotEmpty()) {
                        existing.address = address
                    }
                    existing.messageCount++
                    if (!isRead && type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                        existing.unreadCount++
                    }
                }
            }
        }

        return builders.values
            .map { it.build() }
            .sortedByDescending { it.timestampMillis }
    }

    private fun queryMessagesForThread(threadId: Long, limit: Int): List<RawMessageRecord> {
        val records = ArrayList<RawMessageRecord>(minOf(limit, 64))

        appContext.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            SMS_MESSAGE_PROJECTION,
            "${Telephony.Sms.THREAD_ID} = ?",
            arrayOf(threadId.toString()),
            "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
            val threadIdIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
            val addressIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
            val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
            val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
            val readIdx = cursor.getColumnIndex(Telephony.Sms.READ)
            val subIdIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
            if (idIdx < 0) return emptyList()

            while (cursor.moveToNext() && records.size < limit) {
                val isRead = if (readIdx >= 0 && !cursor.isNull(readIdx)) {
                    cursor.getInt(readIdx) != 0
                } else {
                    true
                }
                val subId = if (subIdIdx >= 0 && !cursor.isNull(subIdIdx)) {
                    cursor.getInt(subIdIdx)
                } else {
                    DEFAULT_SIM_SUBSCRIPTION_ID
                }
                records.add(
                    RawMessageRecord(
                        id = cursor.getLong(idIdx),
                        threadId = if (threadIdIdx >= 0) cursor.longOrZero(threadIdIdx) else threadId,
                        address = cursor.stringOrNull(addressIdx)?.trim().orEmpty(),
                        body = cursor.stringOrNull(bodyIdx).orEmpty(),
                        timestampMillis = cursor.longOrZero(dateIdx),
                        type = cursor.intOrZero(typeIdx),
                        status = if (statusIdx >= 0 && !cursor.isNull(statusIdx)) {
                            cursor.getInt(statusIdx)
                        } else {
                            Telephony.Sms.STATUS_NONE
                        },
                        isRead = isRead,
                        simSubscriptionId = subId
                    )
                )
            }
        }

        return records.asReversed()
    }

    private fun resolveSmsManager(subscriptionId: Int): SmsManager {
        val validSubId = when {
            isValidSubscriptionId(subscriptionId) -> subscriptionId
            else -> defaultSmsSubscriptionId()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = appContext.getSystemService(SmsManager::class.java)
            if (base != null) {
                return if (isValidSubscriptionId(validSubId)) {
                    base.createForSubscriptionId(validSubId)
                } else {
                    base
                }
            }
        }
        @Suppress("DEPRECATION")
        return if (isValidSubscriptionId(validSubId)) {
            SmsManager.getSmsManagerForSubscriptionId(validSubId)
        } else {
            SmsManager.getDefault()
        }
    }

    private fun recordSentMessageSafely(
        recipient: String,
        body: String,
        subscriptionId: Int
    ) {
        runCatchingCancellable {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, recipient)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, System.currentTimeMillis())
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT)
                if (isValidSubscriptionId(subscriptionId)) {
                    put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId)
                }
            }
            appContext.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
        }
    }

    private fun fallbackSimList(): List<SimInfo> {
        val defaultSubId = defaultSmsSubscriptionId()
        return listOf(
            SimInfo(
                subscriptionId = defaultSubId,
                slotIndex = 0,
                displayName = "SIM 1",
                carrierName = ""
            )
        )
    }

    private fun defaultSmsSubscriptionId(): Int = runCatchingCancellable {
        val subId = SmsManager.getDefaultSmsSubscriptionId()
        if (isValidSubscriptionId(subId)) subId else DEFAULT_SIM_SUBSCRIPTION_ID
    }.getOrDefault(DEFAULT_SIM_SUBSCRIPTION_ID)

    private fun isValidSubscriptionId(subscriptionId: Int): Boolean =
        subscriptionId >= 0 && subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID

    private fun hasPermission(permission: String): Boolean = runCatchingCancellable {
        ContextCompat.checkSelfPermission(appContext, permission) ==
            PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    private fun <T> dbUnavailableFailure(): Result<T> =
        Result.failure(IllegalStateException("Messages database is not configured"))

    private fun Cursor.stringOrNull(columnIndex: Int): String? =
        if (columnIndex >= 0 && !isNull(columnIndex)) getString(columnIndex) else null

    private fun Cursor.intOrZero(columnIndex: Int): Int =
        if (columnIndex >= 0 && !isNull(columnIndex)) getInt(columnIndex) else 0

    private fun Cursor.longOrZero(columnIndex: Int): Long =
        if (columnIndex >= 0 && !isNull(columnIndex)) getLong(columnIndex) else 0L

    private class MutableThreadBuilder(
        val threadId: Long,
        var address: String,
        val snippet: String,
        val timestampMillis: Long,
        var messageCount: Int,
        var unreadCount: Int,
        val simSubscriptionId: Int
    ) {
        fun build(): RawThreadRecord = RawThreadRecord(
            threadId = threadId,
            address = address,
            addressKey = canonicalAddressKey(address),
            snippet = snippet,
            timestampMillis = timestampMillis,
            messageCount = messageCount,
            unreadCount = unreadCount,
            simSubscriptionId = simSubscriptionId
        )
    }

    companion object {
        const val DEFAULT_SIM_SUBSCRIPTION_ID = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        const val DEFAULT_THREAD_LIMIT = 200
        const val DEFAULT_MESSAGE_LIMIT = 300

        private const val MAX_THREAD_SCAN_ROWS = 4_000
        private const val MAX_ADDRESS_LENGTH = 128
        private const val MAX_MESSAGE_BODY_LENGTH = 4_000
        private const val MAX_RULE_PATTERN_LENGTH = 128
        private const val MAX_RULE_LABEL_LENGTH = 80

        fun canonicalAddressKey(address: String): String {
            val trimmed = address.trim()
            if (trimmed.isEmpty()) return ""
            return PhoneNormalizer.canonicalComparisonKey(trimmed)
                ?: trimmed.lowercase(Locale.ROOT)
        }

        fun normalizeMatchType(matchType: String): String? =
            when (matchType.trim().uppercase(Locale.ROOT)) {
                SpamRuleEntity.MATCH_TYPE_EXACT -> SpamRuleEntity.MATCH_TYPE_EXACT
                SpamRuleEntity.MATCH_TYPE_PREFIX -> SpamRuleEntity.MATCH_TYPE_PREFIX
                SpamRuleEntity.MATCH_TYPE_KEYWORD -> SpamRuleEntity.MATCH_TYPE_KEYWORD
                else -> null
            }

        fun normalizeRuleAction(action: String): String? =
            when (action.trim().uppercase(Locale.ROOT)) {
                SpamRuleEntity.ACTION_BLOCK -> SpamRuleEntity.ACTION_BLOCK
                SpamRuleEntity.ACTION_ALLOW -> SpamRuleEntity.ACTION_ALLOW
                else -> null
            }

        private val SMS_THREAD_PROJECTION = arrayOf(
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.READ,
            Telephony.Sms.SUBSCRIPTION_ID
        )

        private val SMS_MESSAGE_PROJECTION = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.TYPE,
            Telephony.Sms.STATUS,
            Telephony.Sms.READ,
            Telephony.Sms.SUBSCRIPTION_ID
        )

        private val CONTACT_LOOKUP_PROJECTION = arrayOf(
            PhoneLookup.DISPLAY_NAME
        )
    }
}
