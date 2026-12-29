package team.pharos.messages.data

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.ContactsContract.PhoneLookup
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext
import team.pharos.common.PhoneNormalizer
import team.pharos.common.runCatchingCancellable
import team.pharos.messages.core.MmsAttachmentItem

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
    val simSubscriptionId: Int,
    val isMms: Boolean = false,
    val attachments: List<MmsAttachmentItem> = emptyList(),
)

class SmsRepository(
    context: Context,
    private val dao: PharosMessagesDao? = null
) {
    private val appContext: Context = context.applicationContext ?: context
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        runCatchingCancellable { sweepMmsHandoffCache() }
    }

    fun isOpenAttachmentsOnlyInArca(): Boolean =
        prefs.getBoolean(KEY_OPEN_ATTACHMENTS_ONLY_IN_ARCA, true)

    fun setOpenAttachmentsOnlyInArca(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_OPEN_ATTACHMENTS_ONLY_IN_ARCA, enabled) }
    }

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
            queryMessagesForThreads(listOf(threadId), limit)
        }.getOrDefault(emptyList())
    }

    suspend fun loadMessagesForThreads(
        threadIds: Collection<Long>,
        limit: Int = DEFAULT_MESSAGE_LIMIT
    ): List<RawMessageRecord> = withContext(Dispatchers.IO) {
        if (limit <= 0 || !hasReadSmsPermission()) {
            return@withContext emptyList()
        }
        val validIds = threadIds.asSequence().filter { it > 0L }.distinct().toList()
        if (validIds.isEmpty()) return@withContext emptyList()
        runCatchingCancellable {
            queryMessagesForThreads(validIds, limit)
        }.getOrDefault(emptyList())
    }

    suspend fun sendSms(
        recipient: String,
        body: String,
        subscriptionId: Int = DEFAULT_SIM_SUBSCRIPTION_ID
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val recipients = parseSendRecipients(recipient)
        if (recipients.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Invalid recipient address"))
        }
        if (!isValidSendBody(body)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid message body"))
        }
        if (!hasSendSmsPermission()) {
            return@withContext Result.failure(SecurityException("SEND_SMS permission not granted"))
        }

        runCatchingCancellable {
            val smsManager = resolveSmsManager(subscriptionId)
            val parts = smsManager.divideMessage(body)
            val isDefault = isDefaultSmsApp()
            for (target in recipients) {
                val dialTarget = PhoneNormalizer.canonicalDialString(target).ifEmpty { target }
                if (!parts.isNullOrEmpty() && parts.size > 1) {
                    smsManager.sendMultipartTextMessage(dialTarget, null, parts, null, null)
                } else {
                    smsManager.sendTextMessage(dialTarget, null, body, null, null)
                }
                if (isDefault) {
                    recordSentMessageSafely(dialTarget, body, subscriptionId)
                }
            }
        }
    }

    suspend fun markThreadRead(threadId: Long): Int =
        if (threadId <= 0L) 0 else markThreadsRead(listOf(threadId))

    suspend fun markThreadsRead(threadIds: Collection<Long>): Int = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp()) return@withContext 0
        val validIds = threadIds.asSequence().filter { it > 0L }.distinct().toList()
        if (validIds.isEmpty()) return@withContext 0

        var totalUpdated = 0
        for (chunk in validIds.chunked(SQLITE_IN_CLAUSE_CHUNK_SIZE)) {
            val args = Array(chunk.size) { index -> chunk[index].toString() }

            val smsValues = ContentValues().apply {
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.SEEN, 1)
            }
            val smsSelection =
                "${buildThreadIdMatchClause(Telephony.Sms.THREAD_ID, chunk.size)} AND ${Telephony.Sms.READ} = 0"
            totalUpdated += runCatchingCancellable {
                appContext.contentResolver.update(
                    Telephony.Sms.CONTENT_URI,
                    smsValues,
                    smsSelection,
                    args
                )
            }.getOrDefault(0)

            val mmsValues = ContentValues().apply {
                put(Telephony.Mms.READ, 1)
                put(Telephony.Mms.SEEN, 1)
            }
            val mmsSelection =
                "${buildThreadIdMatchClause(Telephony.Mms.THREAD_ID, chunk.size)} AND ${Telephony.Mms.READ} = 0"
            totalUpdated += runCatchingCancellable {
                appContext.contentResolver.update(
                    Telephony.Mms.CONTENT_URI,
                    mmsValues,
                    mmsSelection,
                    args
                )
            }.getOrDefault(0)
        }
        totalUpdated
    }

    suspend fun deleteThread(threadId: Long): Int =
        if (threadId <= 0L) 0 else deleteThreads(listOf(threadId))

    suspend fun deleteThreads(threadIds: Collection<Long>): Int = withContext(Dispatchers.IO) {
        if (!isDefaultSmsApp()) return@withContext 0
        val validIds = threadIds.asSequence().filter { it > 0L }.distinct().toList()
        if (validIds.isEmpty()) return@withContext 0

        var totalDeleted = 0
        for (chunk in validIds.chunked(SQLITE_IN_CLAUSE_CHUNK_SIZE)) {
            val args = Array(chunk.size) { index -> chunk[index].toString() }

            val smsSelection = buildThreadIdMatchClause(Telephony.Sms.THREAD_ID, chunk.size)
            totalDeleted += runCatchingCancellable {
                appContext.contentResolver.delete(
                    Telephony.Sms.CONTENT_URI,
                    smsSelection,
                    args
                )
            }.getOrDefault(0)

            val mmsSelection = buildThreadIdMatchClause(Telephony.Mms.THREAD_ID, chunk.size)
            totalDeleted += runCatchingCancellable {
                appContext.contentResolver.delete(
                    Telephony.Mms.CONTENT_URI,
                    mmsSelection,
                    args
                )
            }.getOrDefault(0)
        }
        totalDeleted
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
        val sanitized = sanitizeMmsDisplayText(address).trim()
        if (sanitized.isEmpty()) return@withContext null
        if (isMultiRecipientAddress(sanitized)) {
            val participants = splitGroupAddresses(sanitized)
            if (participants.isEmpty()) return@withContext null
            val resolvedMap = LinkedHashMap<String, String>(participants.size)
            for (participant in participants) {
                val name = resolveSingleContactName(participant) ?: continue
                val key = canonicalAddressKey(participant)
                if (key.isNotEmpty()) {
                    resolvedMap[key] = name
                }
            }
            if (resolvedMap.isEmpty()) return@withContext null
            return@withContext formatGroupDisplayTitle(sanitized, resolvedMap).takeIf { it.isNotEmpty() }
        }
        resolveSingleContactName(sanitized)
    }

    private fun resolveSingleContactName(rawAddress: String): String? {
        val trimmed = sanitizeMmsDisplayText(rawAddress).trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_ADDRESS_LENGTH || !trimmed.any(Char::isDigit)) {
            return null
        }
        queryContactNameByPhoneLookup(trimmed)?.let { return it }
        val canonical = canonicalAddressKey(trimmed)
        return if (canonical.startsWith('+') && canonical != trimmed) {
            queryContactNameByPhoneLookup(canonical)
        } else {
            null
        }
    }

    suspend fun resolveContactNamesBatch(
        addresses: Collection<String>
    ): Map<String, String> = withContext(Dispatchers.IO) {
        if (addresses.isEmpty() || !hasReadContactsPermission()) {
            return@withContext emptyMap()
        }
        val wantedKeys = HashSet<String>(addresses.size)
        for (address in addresses) {
            for (participant in splitGroupAddresses(address)) {
                if (participant.isEmpty() || participant.length > MAX_ADDRESS_LENGTH || !participant.any(Char::isDigit)) {
                    continue
                }
                val key = canonicalAddressKey(participant)
                if (key.isNotEmpty()) {
                    wantedKeys.add(key)
                }
            }
        }
        if (wantedKeys.isEmpty()) return@withContext emptyMap()

        runCatchingCancellable {
            val resolved = LinkedHashMap<String, String>(wantedKeys.size)
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                CONTACT_BATCH_PROJECTION,
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                if (nameIdx < 0 || numberIdx < 0) return@use

                while (cursor.moveToNext() && resolved.size < wantedKeys.size) {
                    val rawNumber = cursor.stringOrNull(numberIdx)?.trim().orEmpty()
                    if (rawNumber.isEmpty()) continue
                    val key = canonicalAddressKey(rawNumber)
                    if (key.isEmpty() || key !in wantedKeys || key in resolved) continue
                    val displayName = cursor.stringOrNull(nameIdx)?.trim().orEmpty()
                    if (displayName.isEmpty()) continue
                    resolved[key] = displayName
                }
            }
            resolved
        }.getOrDefault(emptyMap())
    }

    fun formatDisplayAddress(address: String): String = Companion.formatDisplayAddress(address)

    // --- MMS handoff staging (zero main-process parsing) ---

    suspend fun stageMmsAttachmentForHandoff(
        partId: Long,
        suggestedName: String,
        mimeType: String,
    ): File? = withContext(Dispatchers.IO) {
        if (partId <= 0L || !hasReadSmsPermission()) return@withContext null
        runCatchingCancellable {
            val handoffDir = ensureMmsHandoffDir() ?: return@runCatchingCancellable null
            val canonicalDir = handoffDir.canonicalFile
            val safeExt = resolveSafeHandoffExtension(suggestedName, mimeType)
            val targetFile = File(canonicalDir, "${UUID.randomUUID()}.$safeExt")
            val canonicalTarget = targetFile.canonicalFile
            if (!isStrictlyInsideDir(canonicalTarget, canonicalDir)) {
                return@runCatchingCancellable null
            }
            if (Files.isSymbolicLink(targetFile.toPath())) {
                return@runCatchingCancellable null
            }

            val partUri = Uri.parse("$MMS_PART_URI_PREFIX/$partId")
            val input = appContext.contentResolver.openInputStream(partUri)
                ?: return@runCatchingCancellable null

            var completed = false
            try {
                input.use { stream ->
                    FileOutputStream(canonicalTarget).use { output ->
                        val buffer = ByteArray(HANDOFF_COPY_BUFFER_BYTES)
                        var totalBytes = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            totalBytes += read.toLong()
                            if (totalBytes > MAX_MMS_HANDOFF_BYTES) {
                                return@runCatchingCancellable null
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                completed = canonicalTarget.isFile
                canonicalTarget.takeIf { completed }
            } finally {
                if (!completed) {
                    runCatchingCancellable { canonicalTarget.delete() }
                }
            }
        }.getOrNull()
    }

    fun sweepMmsHandoffCache(maxAgeMs: Long = DEFAULT_HANDOFF_MAX_AGE_MS) {
        runCatchingCancellable {
            val handoffDir = File(appContext.cacheDir, MMS_HANDOFF_DIR_NAME)
            if (!handoffDir.exists() || Files.isSymbolicLink(handoffDir.toPath())) return@runCatchingCancellable
            val canonicalDir = handoffDir.canonicalFile
            val now = System.currentTimeMillis()
            val entries = canonicalDir.listFiles() ?: return@runCatchingCancellable
            for (entry in entries) {
                if (Files.isSymbolicLink(entry.toPath())) continue
                val canonicalEntry = runCatchingCancellable { entry.canonicalFile }.getOrNull() ?: continue
                if (!isStrictlyInsideDir(canonicalEntry, canonicalDir)) continue
                val ageMs = now - canonicalEntry.lastModified()
                if (maxAgeMs <= 0L || ageMs >= maxAgeMs) {
                    runCatchingCancellable { canonicalEntry.delete() }
                }
            }
        }
    }

    fun getShareableMmsHandoffUri(file: File): Uri? = runCatchingCancellable {
        val handoffDir = File(appContext.cacheDir, MMS_HANDOFF_DIR_NAME)
        if (!handoffDir.exists() || Files.isSymbolicLink(handoffDir.toPath())) return@runCatchingCancellable null
        if (!file.exists() || !file.isFile || Files.isSymbolicLink(file.toPath())) return@runCatchingCancellable null
        val canonicalDir = handoffDir.canonicalFile
        val canonicalFile = file.canonicalFile
        if (!isStrictlyInsideDir(canonicalFile, canonicalDir)) return@runCatchingCancellable null
        FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            canonicalFile,
        )
    }.getOrNull()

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
        queryThreadsFromSimpleConversations(limit)?.let { return it }
        return queryThreadsFallbackSmsAndMms(limit)
    }

    private fun queryThreadsFromSimpleConversations(limit: Int): List<RawThreadRecord>? {
        val rows = ArrayList<SimpleConversationRow>(minOf(limit, 64))
        val seenThreadIds = HashSet<Long>()
        val allRecipientIds = HashSet<Long>()

        val cursor = try {
            appContext.contentResolver.query(
                Uri.parse(CONVERSATIONS_SIMPLE_URI_STRING),
                SIMPLE_CONVERSATION_PROJECTION,
                null,
                null,
                "date DESC"
            )
        } catch (_: SecurityException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: UnsupportedOperationException) {
            return null
        } catch (_: SQLiteException) {
            return null
        } ?: return null

        cursor.use {
            val idIdx = it.getColumnIndex("_id")
            val dateIdx = it.getColumnIndex("date")
            val snippetIdx = it.getColumnIndex("snippet")
            val snippetCsIdx = it.getColumnIndex(COLUMN_SNIPPET_CHARSET)
            val messageCountIdx = it.getColumnIndex("message_count")
            val readIdx = it.getColumnIndex("read")
            val recipientIdsIdx = it.getColumnIndex("recipient_ids")
            if (idIdx < 0 || recipientIdsIdx < 0) return null

            while (it.moveToNext() && rows.size < limit) {
                val threadId = it.longOrZero(idIdx)
                if (threadId <= 0L || threadId in seenThreadIds) continue

                val rawSnippet = it.stringOrNull(snippetIdx).orEmpty()
                val snippetCharset = it.intOrZero(snippetCsIdx)
                val snippet = decodeMmsSnippet(rawSnippet, snippetCharset)
                val messageCount = it.intOrZero(messageCountIdx).coerceAtLeast(0)
                if (isGhostEmptyThread(messageCount, snippet)) continue

                seenThreadIds.add(threadId)
                val timestampMillis = normalizeTimestampMillis(it.longOrZero(dateIdx))
                val isRead = if (readIdx >= 0 && !it.isNull(readIdx)) {
                    it.getInt(readIdx) != 0
                } else {
                    true
                }
                val recipientIds = parseRecipientIds(it.stringOrNull(recipientIdsIdx))
                allRecipientIds.addAll(recipientIds)

                rows.add(
                    SimpleConversationRow(
                        threadId = threadId,
                        timestampMillis = timestampMillis,
                        snippet = snippet,
                        messageCount = messageCount,
                        isRead = isRead,
                        recipientIds = recipientIds,
                    )
                )
            }
        }

        if (rows.isEmpty()) return emptyList()

        val addressByRecipientId = if (allRecipientIds.isEmpty()) {
            emptyMap()
        } else {
            queryCanonicalAddresses(allRecipientIds) ?: return null
        }

        val targetThreadIds = seenThreadIds
        val unreadByThreadId = queryUnreadCountsByThreadId(targetThreadIds)
        val subscriptionIdByThreadId = queryLatestSubscriptionIdsByThreadId(targetThreadIds)

        return rows.map { row ->
            val resolvedAddress = row.recipientIds
                .mapNotNull { recipientId -> addressByRecipientId[recipientId] }
                .distinct()
                .joinToString(", ")
            val queriedUnread = unreadByThreadId[row.threadId] ?: 0
            val unreadCount = if (!row.isRead) maxOf(queriedUnread, 1) else queriedUnread
            val simSubscriptionId = subscriptionIdByThreadId[row.threadId] ?: DEFAULT_SIM_SUBSCRIPTION_ID

            RawThreadRecord(
                threadId = row.threadId,
                address = resolvedAddress,
                addressKey = canonicalAddressKey(resolvedAddress),
                snippet = row.snippet,
                timestampMillis = row.timestampMillis,
                messageCount = row.messageCount,
                unreadCount = unreadCount,
                simSubscriptionId = simSubscriptionId,
            )
        }.sortedWith(
            compareByDescending<RawThreadRecord> { it.timestampMillis }
                .thenByDescending { it.threadId }
        ).take(limit)
    }

    private fun queryCanonicalAddresses(wantedIds: Set<Long>): Map<Long, String>? {
        if (wantedIds.isEmpty()) return emptyMap()
        val cursor = try {
            appContext.contentResolver.query(
                Uri.parse(CANONICAL_ADDRESSES_URI_STRING),
                CANONICAL_ADDRESS_PROJECTION,
                null,
                null,
                null
            )
        } catch (_: SecurityException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: UnsupportedOperationException) {
            return null
        } catch (_: SQLiteException) {
            return null
        } ?: return null

        val resolved = HashMap<Long, String>(wantedIds.size)
        cursor.use {
            val idIdx = it.getColumnIndex("_id")
            val addressIdx = it.getColumnIndex("address")
            if (idIdx < 0 || addressIdx < 0) return null

            while (it.moveToNext() && resolved.size < wantedIds.size) {
                val id = it.longOrZero(idIdx)
                if (id <= 0L || id !in wantedIds) continue
                val rawAddress = it.stringOrNull(addressIdx)?.trim().orEmpty()
                if (rawAddress.isEmpty() || rawAddress == MMS_INSERT_ADDRESS_TOKEN) continue
                val cleanAddress = sanitizeMmsDisplayText(rawAddress).trim().take(MAX_ADDRESS_LENGTH)
                if (cleanAddress.isNotEmpty()) {
                    resolved[id] = cleanAddress
                }
            }
        }
        return resolved
    }

    private fun queryUnreadCountsByThreadId(targetThreadIds: Set<Long>): Map<Long, Int> {
        if (targetThreadIds.isEmpty()) return emptyMap()
        val unreadCounts = HashMap<Long, Int>()

        runCatchingCancellable {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                SMS_UNREAD_ENRICHMENT_PROJECTION,
                "${Telephony.Sms.READ} = 0 AND ${Telephony.Sms.TYPE} = ?",
                arrayOf(Telephony.Sms.MESSAGE_TYPE_INBOX.toString()),
                null
            )?.use { cursor ->
                val threadIdIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                if (threadIdIdx < 0) return@use
                var scanned = 0
                while (cursor.moveToNext() && scanned < MAX_THREAD_SCAN_ROWS) {
                    scanned++
                    val threadId = cursor.longOrZero(threadIdIdx)
                    if (threadId in targetThreadIds) {
                        unreadCounts[threadId] = (unreadCounts[threadId] ?: 0) + 1
                    }
                }
            }
        }

        runCatchingCancellable {
            appContext.contentResolver.query(
                Telephony.Mms.CONTENT_URI,
                MMS_UNREAD_ENRICHMENT_PROJECTION,
                "${Telephony.Mms.READ} = 0 AND ${Telephony.Mms.MESSAGE_BOX} = ?",
                arrayOf(Telephony.Mms.MESSAGE_BOX_INBOX.toString()),
                null
            )?.use { cursor ->
                val threadIdIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
                if (threadIdIdx < 0) return@use
                var scanned = 0
                while (cursor.moveToNext() && scanned < MAX_MMS_THREAD_SCAN_ROWS) {
                    scanned++
                    val threadId = cursor.longOrZero(threadIdIdx)
                    if (threadId in targetThreadIds) {
                        unreadCounts[threadId] = (unreadCounts[threadId] ?: 0) + 1
                    }
                }
            }
        }

        return unreadCounts
    }

    private fun queryLatestSubscriptionIdsByThreadId(targetThreadIds: Set<Long>): Map<Long, Int> {
        if (targetThreadIds.isEmpty()) return emptyMap()
        val subIdByThread = HashMap<Long, Int>(targetThreadIds.size)
        val latestTimestampByThread = HashMap<Long, Long>(targetThreadIds.size)

        runCatchingCancellable {
            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                SMS_SUBSCRIPTION_ENRICHMENT_PROJECTION,
                null,
                null,
                "${Telephony.Sms.DATE} DESC"
            )?.use { cursor ->
                val threadIdIdx = cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                val subIdIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                if (threadIdIdx < 0 || subIdIdx < 0) return@use
                var scanned = 0
                while (cursor.moveToNext() &&
                    scanned < MAX_THREAD_SCAN_ROWS &&
                    subIdByThread.size < targetThreadIds.size
                ) {
                    scanned++
                    val threadId = cursor.longOrZero(threadIdIdx)
                    if (threadId !in targetThreadIds || threadId in subIdByThread) continue
                    val subId = if (!cursor.isNull(subIdIdx)) {
                        cursor.getInt(subIdIdx)
                    } else {
                        DEFAULT_SIM_SUBSCRIPTION_ID
                    }
                    subIdByThread[threadId] = subId
                    latestTimestampByThread[threadId] = normalizeTimestampMillis(cursor.longOrZero(dateIdx))
                }
            }
        }

        runCatchingCancellable {
            appContext.contentResolver.query(
                Telephony.Mms.CONTENT_URI,
                MMS_SUBSCRIPTION_ENRICHMENT_PROJECTION,
                null,
                null,
                "${Telephony.Mms.DATE} DESC"
            )?.use { cursor ->
                val threadIdIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
                val subIdIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)
                val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
                if (threadIdIdx < 0 || subIdIdx < 0) return@use
                val seenMmsThreads = HashSet<Long>()
                var scanned = 0
                while (cursor.moveToNext() &&
                    scanned < MAX_MMS_THREAD_SCAN_ROWS &&
                    seenMmsThreads.size < targetThreadIds.size
                ) {
                    scanned++
                    val threadId = cursor.longOrZero(threadIdIdx)
                    if (threadId !in targetThreadIds || !seenMmsThreads.add(threadId)) continue
                    val subId = if (!cursor.isNull(subIdIdx)) {
                        cursor.getInt(subIdIdx)
                    } else {
                        DEFAULT_SIM_SUBSCRIPTION_ID
                    }
                    val mmsTimestamp = normalizeTimestampMillis(cursor.longOrZero(dateIdx))
                    val existingTimestamp = latestTimestampByThread[threadId]
                    if (existingTimestamp == null || (mmsTimestamp > existingTimestamp && subId >= 0)) {
                        subIdByThread[threadId] = subId
                        latestTimestampByThread[threadId] = mmsTimestamp
                    }
                }
            }
        }

        return subIdByThread
    }

    private fun queryThreadsFallbackSmsAndMms(limit: Int): List<RawThreadRecord> {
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
            if (threadIdIdx < 0) return@use

            while (cursor.moveToNext() && scannedRows < MAX_THREAD_SCAN_ROWS) {
                scannedRows++
                val threadId = cursor.longOrZero(threadIdIdx)
                if (threadId <= 0L) continue

                val address = cursor.stringOrNull(addressIdx)?.trim().orEmpty()
                val body = cursor.stringOrNull(bodyIdx).orEmpty()
                val date = normalizeTimestampMillis(cursor.longOrZero(dateIdx))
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

        runCatchingCancellable {
            mergeMmsIntoThreads(builders, limit)
        }

        return filterGhostThreads(builders.values.map { it.build() })
            .sortedByDescending { it.timestampMillis }
            .take(limit)
    }

    private fun queryMessagesForThreads(
        threadIds: List<Long>,
        limit: Int
    ): List<RawMessageRecord> {
        if (threadIds.isEmpty() || limit <= 0) return emptyList()
        val records = ArrayList<RawMessageRecord>(minOf(limit, 64))

        for (chunk in threadIds.chunked(SQLITE_IN_CLAUSE_CHUNK_SIZE)) {
            val args = Array(chunk.size) { index -> chunk[index].toString() }
            val smsSelection = buildThreadIdMatchClause(Telephony.Sms.THREAD_ID, chunk.size)
            var smsReadCount = 0

            appContext.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                SMS_MESSAGE_PROJECTION,
                smsSelection,
                args,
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
                if (idIdx >= 0) {
                    while (cursor.moveToNext() && smsReadCount < limit) {
                        smsReadCount++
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
                                threadId = if (threadIdIdx >= 0) cursor.longOrZero(threadIdIdx) else chunk.first(),
                                address = cursor.stringOrNull(addressIdx)?.trim().orEmpty(),
                                body = cursor.stringOrNull(bodyIdx).orEmpty(),
                                timestampMillis = normalizeTimestampMillis(cursor.longOrZero(dateIdx)),
                                type = cursor.intOrZero(typeIdx),
                                status = if (statusIdx >= 0 && !cursor.isNull(statusIdx)) {
                                    cursor.getInt(statusIdx)
                                } else {
                                    Telephony.Sms.STATUS_NONE
                                },
                                isRead = isRead,
                                simSubscriptionId = subId,
                                isMms = false,
                                attachments = emptyList(),
                            )
                        )
                    }
                }
            }

            val mmsRecords = runCatchingCancellable {
                queryMmsMessagesForThreadsChunk(chunk, args, limit)
            }.getOrDefault(emptyList())
            if (mmsRecords.isNotEmpty()) {
                records.addAll(mmsRecords)
            }
        }

        val sorted = records.sortedWith(
            compareBy<RawMessageRecord> { it.timestampMillis }
                .thenBy { it.isMms }
                .thenBy { it.id }
        )
        return if (sorted.size > limit) sorted.takeLast(limit) else sorted
    }

    private fun mergeMmsIntoThreads(
        builders: LinkedHashMap<Long, MutableThreadBuilder>,
        limit: Int,
    ) {
        var scannedRows = 0
        appContext.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            MMS_MESSAGE_PROJECTION,
            null,
            null,
            "${Telephony.Mms.DATE} DESC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
            val threadIdIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
            val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
            val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
            val readIdx = cursor.getColumnIndex(Telephony.Mms.READ)
            val subIdIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)
            if (idIdx < 0 || threadIdIdx < 0) return

            while (cursor.moveToNext() && scannedRows < MAX_MMS_THREAD_SCAN_ROWS) {
                scannedRows++
                val mmsId = cursor.longOrZero(idIdx)
                val threadId = cursor.longOrZero(threadIdIdx)
                if (mmsId <= 0L || threadId <= 0L) continue

                val timestampMillis = normalizeMmsTimestampMillis(cursor.longOrZero(dateIdx))
                val msgBox = cursor.intOrZero(boxIdx)
                val isIncoming = msgBox == Telephony.Mms.MESSAGE_BOX_INBOX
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
                    val parsedParts = queryMmsPartsMetadataOnly(mmsId)
                    val address = queryMmsAddress(mmsId, isIncoming)
                    builders[threadId] = MutableThreadBuilder(
                        threadId = threadId,
                        address = address,
                        snippet = buildMmsSnippet(parsedParts.bodyText, parsedParts.attachments),
                        timestampMillis = timestampMillis,
                        messageCount = 1,
                        unreadCount = if (!isRead && isIncoming) 1 else 0,
                        simSubscriptionId = subId,
                    )
                } else {
                    existing.messageCount++
                    if (!isRead && isIncoming) {
                        existing.unreadCount++
                    }
                    if (timestampMillis > existing.timestampMillis) {
                        val parsedParts = queryMmsPartsMetadataOnly(mmsId)
                        existing.snippet = buildMmsSnippet(parsedParts.bodyText, parsedParts.attachments)
                        existing.timestampMillis = timestampMillis
                        if (subId >= 0) {
                            existing.simSubscriptionId = subId
                        }
                    }
                    if (existing.address.isEmpty()) {
                        val address = queryMmsAddress(mmsId, isIncoming)
                        if (address.isNotEmpty()) {
                            existing.address = address
                        }
                    }
                }
            }
        }
    }

    private fun queryMmsMessagesForThreadsChunk(
        threadIds: List<Long>,
        selectionArgs: Array<String>,
        limit: Int
    ): List<RawMessageRecord> {
        val records = ArrayList<RawMessageRecord>()
        val mmsSelection = buildThreadIdMatchClause(Telephony.Mms.THREAD_ID, threadIds.size)
        appContext.contentResolver.query(
            Telephony.Mms.CONTENT_URI,
            MMS_MESSAGE_PROJECTION,
            mmsSelection,
            selectionArgs,
            "${Telephony.Mms.DATE} DESC, ${Telephony.Mms._ID} DESC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(Telephony.Mms._ID)
            val threadIdIdx = cursor.getColumnIndex(Telephony.Mms.THREAD_ID)
            val dateIdx = cursor.getColumnIndex(Telephony.Mms.DATE)
            val boxIdx = cursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX)
            val readIdx = cursor.getColumnIndex(Telephony.Mms.READ)
            val subIdIdx = cursor.getColumnIndex(Telephony.Mms.SUBSCRIPTION_ID)
            if (idIdx < 0) return emptyList()

            while (cursor.moveToNext() && records.size < limit) {
                val mmsId = cursor.longOrZero(idIdx)
                if (mmsId <= 0L) continue
                val msgBox = cursor.intOrZero(boxIdx)
                val isIncoming = msgBox == Telephony.Mms.MESSAGE_BOX_INBOX
                val smsCompatibleType = when (msgBox) {
                    Telephony.Mms.MESSAGE_BOX_INBOX -> Telephony.Sms.MESSAGE_TYPE_INBOX
                    Telephony.Mms.MESSAGE_BOX_SENT -> Telephony.Sms.MESSAGE_TYPE_SENT
                    Telephony.Mms.MESSAGE_BOX_OUTBOX -> Telephony.Sms.MESSAGE_TYPE_OUTBOX
                    Telephony.Mms.MESSAGE_BOX_FAILED -> Telephony.Sms.MESSAGE_TYPE_FAILED
                    else -> Telephony.Sms.MESSAGE_TYPE_SENT
                }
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
                val parsedParts = queryMmsPartsMetadataOnly(mmsId)
                val address = queryMmsAddress(mmsId, isIncoming)
                records.add(
                    RawMessageRecord(
                        id = mmsId,
                        threadId = if (threadIdIdx >= 0) cursor.longOrZero(threadIdIdx) else threadIds.first(),
                        address = address,
                        body = parsedParts.bodyText,
                        timestampMillis = normalizeTimestampMillis(cursor.longOrZero(dateIdx)),
                        type = smsCompatibleType,
                        status = Telephony.Sms.STATUS_NONE,
                        isRead = isRead,
                        simSubscriptionId = subId,
                        isMms = true,
                        attachments = parsedParts.attachments,
                    )
                )
            }
        }
        return records
    }

    private fun queryContactNameByPhoneLookup(queryNumber: String): String? =
        runCatchingCancellable {
            val lookupUri = Uri.withAppendedPath(
                PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(queryNumber)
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

    private fun buildThreadIdMatchClause(column: String, count: Int): String =
        if (count <= 1) {
            "$column = ?"
        } else {
            "$column IN (${List(count) { "?" }.joinToString(",")})"
        }

    private fun parseRecipientIds(raw: String?): List<Long> {
        if (raw.isNullOrBlank()) return emptyList()
        val ids = ArrayList<Long>(2)
        var start = 0
        val length = raw.length
        while (start < length) {
            while (start < length && raw[start].isWhitespace()) start++
            if (start >= length) break
            var end = start
            while (end < length && !raw[end].isWhitespace()) end++
            val parsed = raw.substring(start, end).toLongOrNull()
            if (parsed != null && parsed > 0L) {
                ids.add(parsed)
            }
            start = end
        }
        return ids
    }

    private fun queryMmsPartsMetadataOnly(mmsId: Long): ParsedMmsParts {
        val textSegments = mutableListOf<String>()
        val attachments = mutableListOf<MmsAttachmentItem>()
        runCatchingCancellable {
            appContext.contentResolver.query(
                Uri.parse(MMS_PART_URI_PREFIX),
                MMS_PART_PROJECTION,
                "mid = ?",
                arrayOf(mmsId.toString()),
                "_id ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex("_id")
                val midIdx = cursor.getColumnIndex("mid")
                val ctIdx = cursor.getColumnIndex("ct")
                val nameIdx = cursor.getColumnIndex("name")
                val clIdx = cursor.getColumnIndex("cl")
                val fnIdx = cursor.getColumnIndex("fn")
                val textIdx = cursor.getColumnIndex("text")
                if (idIdx < 0) return@use

                var scannedParts = 0
                while (cursor.moveToNext() && scannedParts < MAX_MMS_PARTS_PER_MESSAGE) {
                    scannedParts++
                    val partId = cursor.longOrZero(idIdx)
                    if (partId <= 0L) continue
                    val messageId = if (midIdx >= 0 && !cursor.isNull(midIdx)) {
                        cursor.longOrZero(midIdx)
                    } else {
                        mmsId
                    }
                    val rawMime = cursor.stringOrNull(ctIdx)?.trim()?.lowercase(Locale.ROOT).orEmpty()
                        .substringBefore(';').trim()
                    if (rawMime == "application/smil") continue

                    if (rawMime == "text/plain") {
                        val rawText = cursor.stringOrNull(textIdx)
                        val bodyPart = readSafeMmsTextPart(partId, rawText)
                        if (bodyPart.isNotEmpty()) {
                            textSegments.add(bodyPart)
                        }
                        continue
                    }

                    val rawName = cursor.stringOrNull(fnIdx)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: cursor.stringOrNull(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: cursor.stringOrNull(clIdx)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "attachment-$partId"
                    val safeName = sanitizeMmsDisplayText(rawName).take(MAX_MMS_FILENAME_LENGTH)
                        .ifEmpty { "attachment-$partId" }
                    val normalizedMime = rawMime.ifEmpty { "application/octet-stream" }

                    attachments.add(
                        MmsAttachmentItem(
                            partId = partId,
                            messageId = messageId,
                            mimeType = normalizedMime,
                            fileName = safeName,
                            sizeBytes = 0L,
                        )
                    )
                }
            }
        }

        val combinedText = sanitizeMmsDisplayText(textSegments.joinToString("\n"))
            .take(MAX_MMS_TEXT_BYTES)
        return ParsedMmsParts(bodyText = combinedText, attachments = attachments)
    }

    private fun readSafeMmsTextPart(partId: Long, inlineText: String?): String {
        if (inlineText != null) {
            return sanitizeMmsDisplayText(inlineText).take(MAX_MMS_TEXT_BYTES)
        }
        return runCatchingCancellable {
            val partUri = Uri.parse("$MMS_PART_URI_PREFIX/$partId")
            appContext.contentResolver.openInputStream(partUri)?.use { input ->
                val out = ByteArrayOutputStream(minOf(MAX_MMS_TEXT_BYTES, 4_096))
                val buffer = ByteArray(4_096)
                var total = 0
                while (total < MAX_MMS_TEXT_BYTES) {
                    val toRead = minOf(buffer.size, MAX_MMS_TEXT_BYTES - total)
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                sanitizeMmsDisplayText(out.toString(Charsets.UTF_8.name()))
            }.orEmpty()
        }.getOrDefault("")
    }

    private fun queryMmsAddress(mmsId: Long, isIncoming: Boolean): String = runCatchingCancellable {
        val preferredType = if (isIncoming) MMS_ADDR_TYPE_FROM else MMS_ADDR_TYPE_TO
        val addrUri = Uri.parse("content://mms/$mmsId/addr")
        var fallback = ""
        appContext.contentResolver.query(
            addrUri,
            MMS_ADDR_PROJECTION,
            null,
            null,
            null,
        )?.use { cursor ->
            val addrIdx = cursor.getColumnIndex("address")
            val typeIdx = cursor.getColumnIndex("type")
            if (addrIdx < 0) return@use
            while (cursor.moveToNext()) {
                val candidate = cursor.stringOrNull(addrIdx)?.trim().orEmpty()
                if (candidate.isEmpty() || candidate == MMS_INSERT_ADDRESS_TOKEN) continue
                val addrType = cursor.intOrZero(typeIdx)
                if (addrType == preferredType) {
                    return@runCatchingCancellable sanitizeMmsDisplayText(candidate).take(MAX_ADDRESS_LENGTH)
                }
                if (fallback.isEmpty()) {
                    fallback = candidate
                }
            }
        }
        sanitizeMmsDisplayText(fallback).take(MAX_ADDRESS_LENGTH)
    }.getOrDefault("")

    private fun ensureMmsHandoffDir(): File? {
        val dir = File(appContext.cacheDir, MMS_HANDOFF_DIR_NAME)
        if (Files.isSymbolicLink(dir.toPath())) return null
        if (!dir.exists() && !dir.mkdirs()) return null
        return if (dir.isDirectory) dir else null
    }

    private fun isStrictlyInsideDir(target: File, dir: File): Boolean {
        val dirPrefix = dir.path.trimEnd(File.separatorChar) + File.separator
        return target.path.startsWith(dirPrefix)
    }

    private fun buildMmsSnippet(bodyText: String, attachments: List<MmsAttachmentItem>): String {
        if (bodyText.isNotBlank()) return bodyText
        return when (attachments.size) {
            0 -> "[MMS]"
            1 -> "[MMS] ${attachments[0].fileName}"
            else -> "[MMS] ${attachments.size} attachments"
        }
    }

    private fun normalizeMmsTimestampMillis(rawDate: Long): Long =
        normalizeTimestampMillis(rawDate)

    private fun normalizeTimestampMillis(rawDate: Long): Long =
        if (rawDate > 0L && rawDate < SECONDS_TIMESTAMP_THRESHOLD) rawDate * 1_000L else rawDate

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

    private data class SimpleConversationRow(
        val threadId: Long,
        val timestampMillis: Long,
        val snippet: String,
        val messageCount: Int,
        val isRead: Boolean,
        val recipientIds: List<Long>,
    )

    private data class ParsedMmsParts(
        val bodyText: String,
        val attachments: List<MmsAttachmentItem>,
    )

    private class MutableThreadBuilder(
        val threadId: Long,
        var address: String,
        var snippet: String,
        var timestampMillis: Long,
        var messageCount: Int,
        var unreadCount: Int,
        var simSubscriptionId: Int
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

        private const val PREFS_NAME = "pharos_messages_prefs"
        private const val KEY_OPEN_ATTACHMENTS_ONLY_IN_ARCA = "open_attachments_only_in_arca"
        private const val MMS_HANDOFF_DIR_NAME = "mms_handoff"
        private const val CONVERSATIONS_SIMPLE_URI_STRING = "content://mms-sms/conversations?simple=true"
        private const val CANONICAL_ADDRESSES_URI_STRING = "content://mms-sms/canonical-addresses"
        private const val COLUMN_SNIPPET_CHARSET = "snippet_cs"
        internal const val MMS_CHARSET_UTF_8 = 106
        private const val SECONDS_TIMESTAMP_THRESHOLD = 10_000_000_000L
        private const val SQLITE_IN_CLAUSE_CHUNK_SIZE = 100
        private const val MMS_PART_URI_PREFIX = "content://mms/part"
        private const val MMS_INSERT_ADDRESS_TOKEN = "insert-address-token"
        private const val MMS_ADDR_TYPE_FROM = 137
        private const val MMS_ADDR_TYPE_TO = 151
        private const val MAX_MMS_THREAD_SCAN_ROWS = 1_000
        private const val MAX_MMS_PARTS_PER_MESSAGE = 64
        private const val MAX_MMS_TEXT_BYTES = 32 * 1024
        private const val MAX_MMS_FILENAME_LENGTH = 160
        private const val MAX_MMS_HANDOFF_BYTES = 32L * 1024L * 1024L
        private const val HANDOFF_COPY_BUFFER_BYTES = 16 * 1024
        const val DEFAULT_HANDOFF_MAX_AGE_MS = 300_000L

        private const val MAX_THREAD_SCAN_ROWS = 4_000
        internal const val MAX_ADDRESS_LENGTH = 128
        internal const val MAX_MESSAGE_BODY_LENGTH = 4_000
        internal const val MAX_MULTI_RECIPIENTS = 10
        private const val MAX_RULE_PATTERN_LENGTH = 128
        private const val MAX_RULE_LABEL_LENGTH = 80

        private val SAFE_HANDOFF_EXTENSIONS = setOf(
            "txt", "pdf", "png", "jpg", "jpeg", "gif", "webp", "bmp",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "odt", "ods", "odp", "csv", "rtf", "zip",
        )

        private val MIME_TO_SAFE_EXTENSION = mapOf(
            "text/plain" to "txt",
            "text/csv" to "csv",
            "application/pdf" to "pdf",
            "image/png" to "png",
            "image/jpeg" to "jpg",
            "image/jpg" to "jpg",
            "image/gif" to "gif",
            "image/webp" to "webp",
            "image/bmp" to "bmp",
            "application/msword" to "doc",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
            "application/vnd.ms-excel" to "xls",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
            "application/vnd.ms-powerpoint" to "ppt",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
            "application/vnd.oasis.opendocument.text" to "odt",
            "application/vnd.oasis.opendocument.spreadsheet" to "ods",
            "application/vnd.oasis.opendocument.presentation" to "odp",
            "application/rtf" to "rtf",
            "application/zip" to "zip",
        )

        fun resolveSafeHandoffExtension(suggestedName: String, mimeType: String): String {
            val normalizedMime = mimeType.trim().lowercase(Locale.ROOT).substringBefore(';').trim()
            val cleanName = sanitizeMmsDisplayText(suggestedName)
                .substringAfterLast('/')
                .substringAfterLast('\\')
            val dot = cleanName.lastIndexOf('.')
            val candidateExt = if (dot in 0 until cleanName.lastIndex) {
                cleanName.substring(dot + 1).lowercase(Locale.ROOT)
            } else {
                ""
            }
            return when {
                candidateExt in SAFE_HANDOFF_EXTENSIONS -> candidateExt
                normalizedMime in MIME_TO_SAFE_EXTENSION -> MIME_TO_SAFE_EXTENSION.getValue(normalizedMime)
                else -> "bin"
            }
        }

        fun sanitizeMmsDisplayText(raw: String): String {
            val builder = StringBuilder(raw.length)
            var i = 0
            while (i < raw.length) {
                val cp = raw.codePointAt(i)
                val isAllowedWhitespace = cp == '\n'.code || cp == '\r'.code || cp == '\t'.code
                val isBidi = cp in 0x202A..0x202E ||
                    cp in 0x2066..0x2069 ||
                    cp == 0x200E ||
                    cp == 0x200F ||
                    cp == 0x061C
                val isZeroWidth = cp in 0x200B..0x200D ||
                    cp == 0x2060 ||
                    cp == 0xFEFF
                val isControl = !isAllowedWhitespace && (cp < 0x20 || cp in 0x7F..0x9F)
                if (!isControl && !isBidi && !isZeroWidth) {
                    builder.appendCodePoint(cp)
                }
                i += Character.charCount(cp)
            }
            return builder.toString()
        }

        private val PHONE_LIKE_PUNCTUATION = setOf(
            '+', '(', ')', '-', '.', '/',
            '\u00A0', '\u2010', '\u2011', '\u2012', '\u2013', '\u2014', '\u2015', '\u2212'
        )

        internal fun decodeMmsSnippet(raw: String, charset: Int): String {
            if (raw.isEmpty() || charset != MMS_CHARSET_UTF_8) return raw
            var hasHighLatin1 = false
            for (i in 0 until raw.length) {
                val code = raw[i].code
                if (code > 0xFF) return raw
                if (code >= 0x80) hasHighLatin1 = true
            }
            if (!hasHighLatin1) return raw

            val latin1Bytes = raw.toByteArray(Charsets.ISO_8859_1)
            val decoded = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(latin1Bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                return raw
            }

            if (decoded.isEmpty() || decoded == raw || decoded.contains('\uFFFD')) return raw
            return if (decoded.toByteArray(Charsets.UTF_8).contentEquals(latin1Bytes)) {
                decoded
            } else {
                raw
            }
        }

        internal fun isGhostEmptyThread(messageCount: Int, snippet: String): Boolean =
            messageCount <= 0 && snippet.isBlank()

        internal fun filterGhostThreads(threads: List<RawThreadRecord>): List<RawThreadRecord> =
            threads.filterNot { isGhostEmptyThread(it.messageCount, it.snippet) }

        internal fun isMultiRecipientAddress(address: String): Boolean =
            address.contains(',') || address.contains(';')

        internal fun splitGroupAddresses(address: String): List<String> {
            val sanitized = sanitizeMmsDisplayText(address).trim()
            if (sanitized.isEmpty()) return emptyList()
            if (!isMultiRecipientAddress(sanitized)) return listOf(sanitized)
            val seenKeys = LinkedHashSet<String>()
            val participants = ArrayList<String>()
            for (rawPart in sanitized.split(',', ';')) {
                val part = rawPart.trim()
                if (part.isEmpty()) continue
                val key = canonicalAddressKey(part).ifEmpty { part.lowercase(Locale.ROOT) }
                if (seenKeys.add(key)) {
                    participants.add(part)
                }
            }
            return participants
        }

        internal fun formatGroupDisplayTitle(
            rawAddress: String,
            contactNamesByKey: Map<String, String> = emptyMap(),
        ): String {
            val participants = splitGroupAddresses(rawAddress)
            if (participants.isEmpty()) return ""
            return participants.joinToString(", ") { participant ->
                val key = canonicalAddressKey(participant)
                val resolvedName = (if (key.isNotEmpty()) contactNamesByKey[key] else null)
                    ?: contactNamesByKey[participant]
                val cleanName = resolvedName?.let { sanitizeMmsDisplayText(it).trim() }?.takeIf { it.isNotEmpty() }
                cleanName ?: formatSingleDisplayAddress(participant)
            }
        }

        fun canonicalAddressKey(address: String): String {
            val trimmed = sanitizeMmsDisplayText(address).trim()
            if (trimmed.isEmpty()) return ""
            return PhoneNormalizer.canonicalComparisonKey(trimmed)
                ?: trimmed.lowercase(Locale.ROOT)
        }

        internal fun isValidSendBody(body: String): Boolean =
            body.isNotBlank() && body.length <= MAX_MESSAGE_BODY_LENGTH

        internal fun parseSendRecipients(rawRecipient: String): List<String> {
            val cleaned = sanitizeMmsDisplayText(rawRecipient).trim()
            if (cleaned.isEmpty()) return emptyList()
            val candidates = if (isMultiRecipientAddress(cleaned)) {
                splitGroupAddresses(cleaned)
            } else {
                listOf(cleaned)
            }
            return candidates
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && it.length <= MAX_ADDRESS_LENGTH && it.any(Char::isLetterOrDigit) }
                .take(MAX_MULTI_RECIPIENTS)
                .toList()
        }

        fun formatDisplayAddress(address: String): String {
            val cleaned = sanitizeMmsDisplayText(address).trim()
            if (cleaned.isEmpty()) return ""
            if (isMultiRecipientAddress(cleaned)) {
                val participants = splitGroupAddresses(cleaned)
                return if (participants.isEmpty()) "" else participants.joinToString(", ") { formatSingleDisplayAddress(it) }
            }
            return formatSingleDisplayAddress(cleaned)
        }

        private fun formatSingleDisplayAddress(cleaned: String): String {
            if (!looksPhoneLike(cleaned)) return cleaned
            return PhoneNormalizer.format(cleaned).trim().ifEmpty { cleaned }
        }

        private fun looksPhoneLike(value: String): Boolean {
            var hasDigit = false
            for (ch in value) {
                when {
                    ch.isDigit() -> hasDigit = true
                    ch.isWhitespace() || ch in PHONE_LIKE_PUNCTUATION -> Unit
                    else -> return false
                }
            }
            return hasDigit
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

        private val SIMPLE_CONVERSATION_PROJECTION = arrayOf(
            "_id",
            "date",
            "snippet",
            COLUMN_SNIPPET_CHARSET,
            "message_count",
            "read",
            "recipient_ids"
        )

        private val CANONICAL_ADDRESS_PROJECTION = arrayOf(
            "_id",
            "address"
        )

        private val SMS_UNREAD_ENRICHMENT_PROJECTION = arrayOf(
            Telephony.Sms.THREAD_ID
        )

        private val MMS_UNREAD_ENRICHMENT_PROJECTION = arrayOf(
            Telephony.Mms.THREAD_ID
        )

        private val SMS_SUBSCRIPTION_ENRICHMENT_PROJECTION = arrayOf(
            Telephony.Sms.THREAD_ID,
            Telephony.Sms.SUBSCRIPTION_ID,
            Telephony.Sms.DATE
        )

        private val MMS_SUBSCRIPTION_ENRICHMENT_PROJECTION = arrayOf(
            Telephony.Mms.THREAD_ID,
            Telephony.Mms.SUBSCRIPTION_ID,
            Telephony.Mms.DATE
        )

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

        private val MMS_MESSAGE_PROJECTION = arrayOf(
            Telephony.Mms._ID,
            Telephony.Mms.THREAD_ID,
            Telephony.Mms.DATE,
            Telephony.Mms.MESSAGE_BOX,
            Telephony.Mms.READ,
            Telephony.Mms.SUBSCRIPTION_ID
        )

        private val MMS_PART_PROJECTION = arrayOf(
            "_id",
            "mid",
            "ct",
            "name",
            "cl",
            "fn",
            "text"
        )

        private val MMS_ADDR_PROJECTION = arrayOf(
            "address",
            "type"
        )

        private val CONTACT_LOOKUP_PROJECTION = arrayOf(
            PhoneLookup.DISPLAY_NAME
        )

        private val CONTACT_BATCH_PROJECTION = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
    }
}
