package team.pharos.messages.sync

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState
import team.pharos.sync.SyncStatus
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncConflictEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.hlc.SharedPrefsHlcStore
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.providers.ProtonDriveSafBridge
import team.pharos.sync.ui.SyncSetupUiState

/**
 * Immutable backup representation of a single SMS message.
 */
data class MessageBackupRecord(
    val uid: String,
    val address: String,
    val body: String,
    val timestampMillis: Long,
    val isOutgoing: Boolean,
    val isRead: Boolean = true,
    val simSlot: Int = -1
)

/**
 * Immutable backup representation of a user-defined message filter rule.
 */
data class SpamRuleBackupRecord(
    val uid: String,
    val pattern: String,
    val matchType: String,
    val action: String,
    val label: String = "",
    val createdAtMillis: Long = 0L
)

/**
 * Immutable backup representation of per-conversation metadata.
 */
data class ThreadMetaBackupRecord(
    val addressKey: String,
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val isMuted: Boolean = false,
    val updatedAtMillis: Long = 0L
)

/**
 * Immutable snapshot of local messages, filter rules, and conversation metadata
 * used by [MessagesSyncCodec] and [MessagesSyncController].
 */
data class MessagesBackupPayload(
    val messages: List<MessageBackupRecord> = emptyList(),
    val spamRules: List<SpamRuleBackupRecord> = emptyList(),
    val threadMeta: List<ThreadMetaBackupRecord> = emptyList()
) {
    val totalItemCount: Int
        get() = messages.size + spamRules.size + threadMeta.size
}

/**
 * Identifiers marked as deleted during sync merge so local storage removes them
 * instead of resurrecting deleted items.
 */
data class DeletedMessagesTombstones(
    val messageUids: Set<String> = emptySet(),
    val spamRuleUids: Set<String> = emptySet(),
    val threadAddressKeys: Set<String> = emptySet()
) {
    val isEmpty: Boolean
        get() = messageUids.isEmpty() && spamRuleUids.isEmpty() && threadAddressKeys.isEmpty()
}

/**
 * Pure-Kotlin versioned binary codec (`PHMSG1`) for [MessagesBackupPayload].
 *
 * Uses strict length-prefixed UTF-8 encoding with zero `org.json` dependency so
 * round-trip and validation tests execute directly on the JVM. Output order is
 * canonicalized deterministically for clean sync diffs.
 */
object MessagesSyncCodec {
    const val MAGIC_TEXT: String = "PHMSG1"
    const val VERSION: Int = 1
    const val MAX_PAYLOAD_BYTES: Int = 16 * 1024 * 1024

    internal const val HEADER_BYTES: Int = 8
    internal const val MAX_MESSAGES: Int = 50_000
    internal const val MAX_SPAM_RULES: Int = 5_000
    internal const val MAX_THREAD_META: Int = 10_000
    internal const val MAX_UID_BYTES: Int = 1_024
    internal const val MAX_ADDRESS_BYTES: Int = 512
    internal const val MAX_BODY_BYTES: Int = 64 * 1024
    internal const val MAX_PATTERN_BYTES: Int = 1_024
    internal const val MAX_RULE_ENUM_BYTES: Int = 64
    internal const val MAX_LABEL_BYTES: Int = 1_024
    internal const val MAX_SIM_SLOT: Int = 15

    const val ENTITY_TYPE_MESSAGE: String = "message"
    const val ENTITY_TYPE_SPAM_RULE: String = "spam_rule"
    const val ENTITY_TYPE_THREAD_META: String = "thread_meta"

    private const val FLAGS_NONE: Byte = 0x00
    private const val FLAG_FALSE: Byte = 0x00
    private const val FLAG_TRUE: Byte = 0x01

    private val MAGIC_BYTES: ByteArray = MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII)

    private val MESSAGE_COMPARATOR: Comparator<MessageBackupRecord> = compareBy(
        { it.uid },
        { it.timestampMillis },
        { it.address },
        { it.isOutgoing },
        { it.isRead },
        { it.simSlot },
        { it.body }
    )

    private val SPAM_RULE_COMPARATOR: Comparator<SpamRuleBackupRecord> = compareBy(
        { it.uid },
        { it.pattern },
        { it.matchType },
        { it.action },
        { it.label },
        { it.createdAtMillis }
    )

    private val THREAD_META_COMPARATOR: Comparator<ThreadMetaBackupRecord> = compareBy(
        { it.addressKey },
        { it.isPinned },
        { it.isArchived },
        { it.isMuted },
        { it.updatedAtMillis }
    )

    fun encode(payload: MessagesBackupPayload): ByteArray {
        require(payload.messages.size <= MAX_MESSAGES) { "Too many messages in snapshot" }
        require(payload.spamRules.size <= MAX_SPAM_RULES) { "Too many filter rules in snapshot" }
        require(payload.threadMeta.size <= MAX_THREAD_META) { "Too many thread entries in snapshot" }

        val sortedMessages = payload.messages.sortedWith(MESSAGE_COMPARATOR)
        val sortedRules = payload.spamRules.sortedWith(SPAM_RULE_COMPARATOR)
        val sortedThreads = payload.threadMeta.sortedWith(THREAD_META_COMPARATOR)

        val estimatedSize = (HEADER_BYTES + 12 +
            sortedMessages.size * 128 +
            sortedRules.size * 96 +
            sortedThreads.size * 48).coerceAtMost(MAX_PAYLOAD_BYTES)
        val writer = BoundedBinaryWriter(estimatedSize, MAX_PAYLOAD_BYTES)

        writer.writeRawBytes(MAGIC_BYTES)
        writer.writeByte(VERSION.toByte())
        writer.writeByte(FLAGS_NONE)

        writer.writeInt(sortedMessages.size)
        for (message in sortedMessages) {
            writeMessage(writer, message)
        }

        writer.writeInt(sortedRules.size)
        for (rule in sortedRules) {
            writeSpamRule(writer, rule)
        }

        writer.writeInt(sortedThreads.size)
        for (meta in sortedThreads) {
            writeThreadMeta(writer, meta)
        }

        return writer.toByteArray()
    }

    fun decode(bytes: ByteArray): MessagesBackupPayload {
        require(bytes.size <= MAX_PAYLOAD_BYTES) {
            "Messages snapshot exceeds maximum allowed size of $MAX_PAYLOAD_BYTES bytes"
        }
        require(bytes.size >= HEADER_BYTES) { "Messages snapshot is truncated" }

        val reader = BoundedBinaryReader(bytes)
        val magic = reader.readRawBytes(MAGIC_BYTES.size)
        require(magic.contentEquals(MAGIC_BYTES)) { "Invalid messages snapshot header" }

        val version = reader.readByte().toInt() and 0xFF
        require(version == VERSION) { "Unsupported messages snapshot version: $version" }

        val flags = reader.readByte()
        require(flags == FLAGS_NONE) { "Unsupported messages snapshot flags" }

        val messageCount = reader.readInt()
        require(messageCount in 0..MAX_MESSAGES) { "Invalid message count: $messageCount" }
        val messages = ArrayList<MessageBackupRecord>(messageCount)
        repeat(messageCount) {
            messages.add(readMessage(reader))
        }

        val ruleCount = reader.readInt()
        require(ruleCount in 0..MAX_SPAM_RULES) { "Invalid filter rule count: $ruleCount" }
        val rules = ArrayList<SpamRuleBackupRecord>(ruleCount)
        repeat(ruleCount) {
            rules.add(readSpamRule(reader))
        }

        val threadCount = reader.readInt()
        require(threadCount in 0..MAX_THREAD_META) { "Invalid thread metadata count: $threadCount" }
        val threads = ArrayList<ThreadMetaBackupRecord>(threadCount)
        repeat(threadCount) {
            threads.add(readThreadMeta(reader))
        }

        require(reader.remaining() == 0) { "Unexpected trailing bytes in messages snapshot" }

        return MessagesBackupPayload(
            messages = messages,
            spamRules = rules,
            threadMeta = threads
        )
    }

    fun toSyncEntities(
        payload: MessagesBackupPayload,
        clock: HybridLogicalClock
    ): List<SyncEntity> {
        val sortedMessages = payload.messages.sortedWith(MESSAGE_COMPARATOR)
        val sortedRules = payload.spamRules.sortedWith(SPAM_RULE_COMPARATOR)
        val sortedThreads = payload.threadMeta.sortedWith(THREAD_META_COMPARATOR)
        val entities = ArrayList<SyncEntity>(
            sortedMessages.size + sortedRules.size + sortedThreads.size
        )

        for (message in sortedMessages) {
            validateMessage(message)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_MESSAGE:${message.uid}",
                    entityType = ENTITY_TYPE_MESSAGE,
                    fields = mapOf(
                        "uid" to SyncFieldValue(message.uid, hlc),
                        "address" to SyncFieldValue(message.address, hlc),
                        "body" to SyncFieldValue(message.body, hlc),
                        "timestampMillis" to SyncFieldValue(message.timestampMillis.toString(), hlc),
                        "isOutgoing" to SyncFieldValue(message.isOutgoing.toString(), hlc),
                        "isRead" to SyncFieldValue(message.isRead.toString(), hlc),
                        "simSlot" to SyncFieldValue(message.simSlot.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        for (rule in sortedRules) {
            validateSpamRule(rule)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_SPAM_RULE:${rule.uid}",
                    entityType = ENTITY_TYPE_SPAM_RULE,
                    fields = mapOf(
                        "uid" to SyncFieldValue(rule.uid, hlc),
                        "pattern" to SyncFieldValue(rule.pattern, hlc),
                        "matchType" to SyncFieldValue(rule.matchType, hlc),
                        "action" to SyncFieldValue(rule.action, hlc),
                        "label" to SyncFieldValue(rule.label, hlc),
                        "createdAtMillis" to SyncFieldValue(rule.createdAtMillis.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        for (meta in sortedThreads) {
            validateThreadMeta(meta)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_THREAD_META:${normalizeAddressKey(meta.addressKey)}",
                    entityType = ENTITY_TYPE_THREAD_META,
                    fields = mapOf(
                        "addressKey" to SyncFieldValue(meta.addressKey, hlc),
                        "isPinned" to SyncFieldValue(meta.isPinned.toString(), hlc),
                        "isArchived" to SyncFieldValue(meta.isArchived.toString(), hlc),
                        "isMuted" to SyncFieldValue(meta.isMuted.toString(), hlc),
                        "updatedAtMillis" to SyncFieldValue(meta.updatedAtMillis.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        return entities
    }

    fun fromSyncEntities(entities: List<SyncEntity>): MessagesBackupPayload {
        val messages = ArrayList<MessageBackupRecord>()
        val rules = ArrayList<SpamRuleBackupRecord>()
        val threads = ArrayList<ThreadMetaBackupRecord>()

        for (entity in entities) {
            if (entity.deleted) continue
            when (entity.entityType) {
                ENTITY_TYPE_MESSAGE -> decodeMessageEntity(entity)?.let(messages::add)
                ENTITY_TYPE_SPAM_RULE -> decodeSpamRuleEntity(entity)?.let(rules::add)
                ENTITY_TYPE_THREAD_META -> decodeThreadMetaEntity(entity)?.let(threads::add)
            }
        }

        return MessagesBackupPayload(
            messages = messages.sortedWith(MESSAGE_COMPARATOR),
            spamRules = rules.sortedWith(SPAM_RULE_COMPARATOR),
            threadMeta = threads.sortedWith(THREAD_META_COMPARATOR)
        )
    }

    fun extractTombstones(entities: List<SyncEntity>): DeletedMessagesTombstones =
        DeletedMessagesTombstones(
            messageUids = extractDeletedMessageUids(entities),
            spamRuleUids = extractDeletedSpamRuleUids(entities),
            threadAddressKeys = extractDeletedThreadAddressKeys(entities)
        )

    fun extractDeletedMessageUids(entities: List<SyncEntity>): Set<String> =
        extractDeletedKeys(entities, ENTITY_TYPE_MESSAGE, fieldName = "uid", lowercase = false)

    fun extractDeletedSpamRuleUids(entities: List<SyncEntity>): Set<String> =
        extractDeletedKeys(entities, ENTITY_TYPE_SPAM_RULE, fieldName = "uid", lowercase = false)

    fun extractDeletedThreadAddressKeys(entities: List<SyncEntity>): Set<String> =
        extractDeletedKeys(
            entities,
            ENTITY_TYPE_THREAD_META,
            fieldName = "addressKey",
            lowercase = true
        )

    private fun extractDeletedKeys(
        entities: List<SyncEntity>,
        entityType: String,
        fieldName: String,
        lowercase: Boolean
    ): Set<String> {
        val prefix = "$entityType:"
        val deleted = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != entityType) continue
            val rawKey = entity.entityId
                .takeIf { it.startsWith(prefix) }
                ?.removePrefix(prefix)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: entity.readField(fieldName)?.trim()?.takeIf { it.isNotEmpty() }
                ?: continue
            deleted.add(if (lowercase) rawKey.lowercase(Locale.ROOT) else rawKey)
        }
        return deleted
    }

    private fun writeMessage(writer: BoundedBinaryWriter, message: MessageBackupRecord) {
        validateMessage(message)
        writer.writeString(message.uid, MAX_UID_BYTES)
        writer.writeString(message.address, MAX_ADDRESS_BYTES)
        writer.writeString(message.body, MAX_BODY_BYTES)
        writer.writeLong(message.timestampMillis)
        writer.writeBoolean(message.isOutgoing)
        writer.writeBoolean(message.isRead)
        writer.writeInt(message.simSlot)
    }

    private fun readMessage(reader: BoundedBinaryReader): MessageBackupRecord {
        val uid = reader.readString(MAX_UID_BYTES)
        require(uid.isNotBlank()) { "Message uid must not be blank" }
        val address = reader.readString(MAX_ADDRESS_BYTES)
        val body = reader.readString(MAX_BODY_BYTES)
        val timestampMillis = reader.readLong()
        require(timestampMillis >= 0L) { "Message timestampMillis must be non-negative" }
        val isOutgoing = reader.readBoolean()
        val isRead = reader.readBoolean()
        val simSlot = reader.readInt()
        require(simSlot in -1..MAX_SIM_SLOT) { "Message simSlot out of range: $simSlot" }

        return MessageBackupRecord(
            uid = uid,
            address = address,
            body = body,
            timestampMillis = timestampMillis,
            isOutgoing = isOutgoing,
            isRead = isRead,
            simSlot = simSlot
        )
    }

    private fun writeSpamRule(writer: BoundedBinaryWriter, rule: SpamRuleBackupRecord) {
        validateSpamRule(rule)
        writer.writeString(rule.uid, MAX_UID_BYTES)
        writer.writeString(rule.pattern, MAX_PATTERN_BYTES)
        writer.writeString(rule.matchType, MAX_RULE_ENUM_BYTES)
        writer.writeString(rule.action, MAX_RULE_ENUM_BYTES)
        writer.writeString(rule.label, MAX_LABEL_BYTES)
        writer.writeLong(rule.createdAtMillis)
    }

    private fun readSpamRule(reader: BoundedBinaryReader): SpamRuleBackupRecord {
        val uid = reader.readString(MAX_UID_BYTES)
        require(uid.isNotBlank()) { "Filter rule uid must not be blank" }
        val pattern = reader.readString(MAX_PATTERN_BYTES)
        require(pattern.isNotBlank()) { "Filter rule pattern must not be blank" }
        val matchType = reader.readString(MAX_RULE_ENUM_BYTES)
        require(matchType.isNotBlank()) { "Filter rule matchType must not be blank" }
        val action = reader.readString(MAX_RULE_ENUM_BYTES)
        require(action.isNotBlank()) { "Filter rule action must not be blank" }
        val label = reader.readString(MAX_LABEL_BYTES)
        val createdAtMillis = reader.readLong()
        require(createdAtMillis >= 0L) { "Filter rule createdAtMillis must be non-negative" }

        return SpamRuleBackupRecord(
            uid = uid,
            pattern = pattern,
            matchType = matchType,
            action = action,
            label = label,
            createdAtMillis = createdAtMillis
        )
    }

    private fun writeThreadMeta(writer: BoundedBinaryWriter, meta: ThreadMetaBackupRecord) {
        validateThreadMeta(meta)
        writer.writeString(meta.addressKey, MAX_ADDRESS_BYTES)
        writer.writeBoolean(meta.isPinned)
        writer.writeBoolean(meta.isArchived)
        writer.writeBoolean(meta.isMuted)
        writer.writeLong(meta.updatedAtMillis)
    }

    private fun readThreadMeta(reader: BoundedBinaryReader): ThreadMetaBackupRecord {
        val addressKey = reader.readString(MAX_ADDRESS_BYTES)
        require(addressKey.isNotBlank()) { "Thread addressKey must not be blank" }
        val isPinned = reader.readBoolean()
        val isArchived = reader.readBoolean()
        val isMuted = reader.readBoolean()
        val updatedAtMillis = reader.readLong()
        require(updatedAtMillis >= 0L) { "Thread updatedAtMillis must be non-negative" }

        return ThreadMetaBackupRecord(
            addressKey = addressKey,
            isPinned = isPinned,
            isArchived = isArchived,
            isMuted = isMuted,
            updatedAtMillis = updatedAtMillis
        )
    }

    private fun validateMessage(message: MessageBackupRecord) {
        require(message.uid.isNotBlank()) { "Message uid must not be blank" }
        require(message.timestampMillis >= 0L) { "Message timestampMillis must be non-negative" }
        require(message.simSlot in -1..MAX_SIM_SLOT) {
            "Message simSlot out of range: ${message.simSlot}"
        }
        requireUtf8Size(message.uid, MAX_UID_BYTES, "Message uid")
        requireUtf8Size(message.address, MAX_ADDRESS_BYTES, "Message address")
        requireUtf8Size(message.body, MAX_BODY_BYTES, "Message body")
    }

    private fun validateSpamRule(rule: SpamRuleBackupRecord) {
        require(rule.uid.isNotBlank()) { "Filter rule uid must not be blank" }
        require(rule.pattern.isNotBlank()) { "Filter rule pattern must not be blank" }
        require(rule.matchType.isNotBlank()) { "Filter rule matchType must not be blank" }
        require(rule.action.isNotBlank()) { "Filter rule action must not be blank" }
        require(rule.createdAtMillis >= 0L) { "Filter rule createdAtMillis must be non-negative" }
        requireUtf8Size(rule.uid, MAX_UID_BYTES, "Filter rule uid")
        requireUtf8Size(rule.pattern, MAX_PATTERN_BYTES, "Filter rule pattern")
        requireUtf8Size(rule.matchType, MAX_RULE_ENUM_BYTES, "Filter rule matchType")
        requireUtf8Size(rule.action, MAX_RULE_ENUM_BYTES, "Filter rule action")
        requireUtf8Size(rule.label, MAX_LABEL_BYTES, "Filter rule label")
    }

    private fun validateThreadMeta(meta: ThreadMetaBackupRecord) {
        require(meta.addressKey.isNotBlank()) { "Thread addressKey must not be blank" }
        require(meta.updatedAtMillis >= 0L) { "Thread updatedAtMillis must be non-negative" }
        requireUtf8Size(meta.addressKey, MAX_ADDRESS_BYTES, "Thread addressKey")
    }

    private fun requireUtf8Size(value: String, maxBytes: Int, fieldName: String) {
        require(value.toByteArray(StandardCharsets.UTF_8).size <= maxBytes) {
            "$fieldName exceeds maximum allowed size of $maxBytes bytes"
        }
    }

    private fun normalizeAddressKey(raw: String): String =
        raw.trim().lowercase(Locale.ROOT)

    private fun SyncEntity.readField(key: String): String? =
        fields[key]?.takeUnless { it.deleted }?.value

    private fun decodeMessageEntity(entity: SyncEntity): MessageBackupRecord? {
        val uid = entity.readField("uid")?.takeIf { it.isNotBlank() } ?: return null
        val address = entity.readField("address") ?: return null
        val body = entity.readField("body") ?: return null
        val timestampMillis = entity.readField("timestampMillis")?.toLongOrNull()
            ?.takeIf { it >= 0L } ?: return null
        val isOutgoing = entity.readField("isOutgoing")?.toBooleanStrictOrNull() ?: return null
        val isRead = entity.readField("isRead")?.toBooleanStrictOrNull() ?: true
        val simSlot = entity.readField("simSlot")?.toIntOrNull()
            ?.takeIf { it in -1..MAX_SIM_SLOT } ?: -1

        if (uid.toByteArray(StandardCharsets.UTF_8).size > MAX_UID_BYTES ||
            address.toByteArray(StandardCharsets.UTF_8).size > MAX_ADDRESS_BYTES ||
            body.toByteArray(StandardCharsets.UTF_8).size > MAX_BODY_BYTES
        ) {
            return null
        }

        return MessageBackupRecord(
            uid = uid,
            address = address,
            body = body,
            timestampMillis = timestampMillis,
            isOutgoing = isOutgoing,
            isRead = isRead,
            simSlot = simSlot
        )
    }

    private fun decodeSpamRuleEntity(entity: SyncEntity): SpamRuleBackupRecord? {
        val uid = entity.readField("uid")?.takeIf { it.isNotBlank() } ?: return null
        val pattern = entity.readField("pattern")?.takeIf { it.isNotBlank() } ?: return null
        val matchType = entity.readField("matchType")?.takeIf { it.isNotBlank() } ?: return null
        val action = entity.readField("action")?.takeIf { it.isNotBlank() } ?: return null
        val label = entity.readField("label").orEmpty()
        val createdAtMillis = entity.readField("createdAtMillis")?.toLongOrNull() ?: 0L
        if (createdAtMillis < 0L) return null

        if (uid.toByteArray(StandardCharsets.UTF_8).size > MAX_UID_BYTES ||
            pattern.toByteArray(StandardCharsets.UTF_8).size > MAX_PATTERN_BYTES ||
            matchType.toByteArray(StandardCharsets.UTF_8).size > MAX_RULE_ENUM_BYTES ||
            action.toByteArray(StandardCharsets.UTF_8).size > MAX_RULE_ENUM_BYTES ||
            label.toByteArray(StandardCharsets.UTF_8).size > MAX_LABEL_BYTES
        ) {
            return null
        }

        return SpamRuleBackupRecord(
            uid = uid,
            pattern = pattern,
            matchType = matchType,
            action = action,
            label = label,
            createdAtMillis = createdAtMillis
        )
    }

    private fun decodeThreadMetaEntity(entity: SyncEntity): ThreadMetaBackupRecord? {
        val addressKey = entity.readField("addressKey")?.takeIf { it.isNotBlank() } ?: return null
        val isPinned = entity.readField("isPinned")?.toBooleanStrictOrNull() ?: false
        val isArchived = entity.readField("isArchived")?.toBooleanStrictOrNull() ?: false
        val isMuted = entity.readField("isMuted")?.toBooleanStrictOrNull() ?: false
        val updatedAtMillis = entity.readField("updatedAtMillis")?.toLongOrNull() ?: 0L
        if (updatedAtMillis < 0L) return null
        if (addressKey.toByteArray(StandardCharsets.UTF_8).size > MAX_ADDRESS_BYTES) return null

        return ThreadMetaBackupRecord(
            addressKey = addressKey,
            isPinned = isPinned,
            isArchived = isArchived,
            isMuted = isMuted,
            updatedAtMillis = updatedAtMillis
        )
    }

    private class BoundedBinaryWriter(initialCapacity: Int, private val maxBytes: Int) {
        private val output = ByteArrayOutputStream(initialCapacity)
        private val scratch = ByteArray(Long.SIZE_BYTES)

        fun writeRawBytes(bytes: ByteArray) {
            ensureCapacity(bytes.size)
            output.write(bytes)
        }

        fun writeByte(value: Byte) {
            ensureCapacity(1)
            output.write(value.toInt() and 0xFF)
        }

        fun writeBoolean(value: Boolean) {
            writeByte(if (value) FLAG_TRUE else FLAG_FALSE)
        }

        fun writeInt(value: Int) {
            ensureCapacity(Int.SIZE_BYTES)
            scratch[0] = ((value ushr 24) and 0xFF).toByte()
            scratch[1] = ((value ushr 16) and 0xFF).toByte()
            scratch[2] = ((value ushr 8) and 0xFF).toByte()
            scratch[3] = (value and 0xFF).toByte()
            output.write(scratch, 0, Int.SIZE_BYTES)
        }

        fun writeLong(value: Long) {
            ensureCapacity(Long.SIZE_BYTES)
            for (i in 0 until Long.SIZE_BYTES) {
                val shift = (Long.SIZE_BYTES - 1 - i) * 8
                scratch[i] = ((value ushr shift) and 0xFFL).toByte()
            }
            output.write(scratch, 0, Long.SIZE_BYTES)
        }

        fun writeString(value: String, maxFieldBytes: Int) {
            val utf8 = value.toByteArray(StandardCharsets.UTF_8)
            require(utf8.size <= maxFieldBytes) {
                "Field exceeds maximum allowed size of $maxFieldBytes bytes"
            }
            writeInt(utf8.size)
            writeRawBytes(utf8)
        }

        fun toByteArray(): ByteArray = output.toByteArray()

        private fun ensureCapacity(additionalBytes: Int) {
            require(additionalBytes >= 0 && additionalBytes <= maxBytes - output.size()) {
                "Messages snapshot exceeds maximum allowed size of $maxBytes bytes"
            }
        }
    }

    private class BoundedBinaryReader(private val input: ByteArray) {
        private var pos: Int = 0
        private val utf8Decoder = StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)

        fun remaining(): Int = input.size - pos

        fun readRawBytes(length: Int): ByteArray {
            require(length >= 0 && length <= remaining()) { "Messages snapshot is truncated" }
            val slice = input.copyOfRange(pos, pos + length)
            pos += length
            return slice
        }

        fun readByte(): Byte {
            require(remaining() >= 1) { "Messages snapshot is truncated" }
            return input[pos++]
        }

        fun readBoolean(): Boolean = when (readByte()) {
            FLAG_FALSE -> false
            FLAG_TRUE -> true
            else -> throw IllegalArgumentException("Invalid boolean flag in messages snapshot")
        }

        fun readInt(): Int {
            require(remaining() >= Int.SIZE_BYTES) { "Messages snapshot is truncated" }
            val value = ((input[pos].toInt() and 0xFF) shl 24) or
                ((input[pos + 1].toInt() and 0xFF) shl 16) or
                ((input[pos + 2].toInt() and 0xFF) shl 8) or
                (input[pos + 3].toInt() and 0xFF)
            pos += Int.SIZE_BYTES
            return value
        }

        fun readLong(): Long {
            require(remaining() >= Long.SIZE_BYTES) { "Messages snapshot is truncated" }
            var value = 0L
            for (i in 0 until Long.SIZE_BYTES) {
                value = (value shl 8) or (input[pos + i].toLong() and 0xFFL)
            }
            pos += Long.SIZE_BYTES
            return value
        }

        fun readString(maxFieldBytes: Int): String {
            val length = readInt()
            require(length in 0..maxFieldBytes) {
                "Invalid field length in messages snapshot: $length"
            }
            require(length <= remaining()) { "Messages snapshot is truncated" }
            val decoded = try {
                utf8Decoder.reset()
                utf8Decoder.decode(ByteBuffer.wrap(input, pos, length)).toString()
            } catch (error: CharacterCodingException) {
                throw IllegalArgumentException("Invalid UTF-8 sequence in messages snapshot", error)
            }
            pos += length
            return decoded
        }
    }
}

/**
 * Coordinates local encrypted vault export/import, user-selected folder bridge sync,
 * provider-agnostic [SyncEngine] sync, network audit log access, and [SyncSetupUiState]
 * assembly for PharosMessages.
 *
 * Self-contained with respect to message storage so callers supply local load/apply
 * delegates without coupling this controller to a specific database schema.
 */
class MessagesSyncController(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val syncDatabaseProvider: () -> SyncDatabase = {
        SyncDatabase.getInstance(context.applicationContext)
    },
    private val hlcStore: HlcStore = SharedPrefsHlcStore(context.applicationContext),
    private val loadLocalPayload: suspend () -> MessagesBackupPayload = { MessagesBackupPayload() },
    private val applyMergedPayload: suspend (MessagesBackupPayload, DeletedMessagesTombstones) -> Int =
        { payload, _ -> payload.totalItemCount },
    private val isOfflineBuild: Boolean = false,
    private val googleDriveClientId: String = "",
    private val yandexDiskClientId: String = ""
) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isOfflineFlavor(): Boolean = isOfflineBuild

    val isGoogleDriveOAuthConfigured: Boolean
        get() = !isOfflineFlavor() && googleDriveClientId.isNotBlank()

    val isYandexDiskOAuthConfigured: Boolean
        get() = !isOfflineFlavor() && yandexDiskClientId.isNotBlank()

    fun exportEncryptedBytes(payload: MessagesBackupPayload, passphrase: CharArray): ByteArray {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            plainBytes = MessagesSyncCodec.encode(payload)
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun importEncryptedBytes(bytes: ByteArray, passphrase: CharArray): MessagesBackupPayload {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            require(bytes.isNotEmpty()) { localizedEmptyBackupError() }
            require(bytes.size.toLong() <= MAX_VAULT_BYTES) { localizedSizeExceededError() }
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            if (!hasPhar02Header(bytes)) {
                throw DecryptionAuthException(localizedUnsupportedFormatError())
            }
            plainBytes = PharosVaultStream.decryptBytes(bytes, passphraseCopy)
            MessagesSyncCodec.decode(plainBytes)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun exportEncryptedVault(
        passphrase: CharArray,
        outputStream: OutputStream
    ): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        var encryptedBytes = ByteArray(0)
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val payload = loadLocalPayload()
            plainBytes = MessagesSyncCodec.encode(payload)
            encryptedBytes = PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
            plainBytes.fill(0)
            outputStream.write(encryptedBytes)
            outputStream.flush()
            Result.success(payload.totalItemCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(localizeVaultError(error, isExport = true))
        } finally {
            plainBytes.fill(0)
            encryptedBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importEncryptedVault(
        passphrase: CharArray,
        inputStream: InputStream
    ): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val payload = decryptVaultStream(inputStream, passphraseCopy)
            val restoredCount = applyMergedPayload(payload, DeletedMessagesTombstones())
            Result.success(restoredCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(localizeVaultError(error, isExport = false))
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    /**
     * Encrypts the full messages snapshot in memory first and only then opens and
     * truncates [uri], so encryption failures never overwrite an existing backup file.
     */
    suspend fun exportToSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        var encryptedBytes = ByteArray(0)
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val payload = loadLocalPayload()
            plainBytes = MessagesSyncCodec.encode(payload)
            encryptedBytes = PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
            plainBytes.fill(0)

            val outputStream = SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri)
            outputStream.use { stream ->
                stream.write(encryptedBytes)
                stream.flush()
            }
            Result.success(payload.totalItemCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(localizeVaultError(error, isExport = true))
        } finally {
            plainBytes.fill(0)
            encryptedBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importFromSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val resolver = appContext.contentResolver
            val inputStream = resolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException(localizedUnableToOpenFileError()))

            inputStream.use { stream ->
                importEncryptedVault(passphraseCopy, stream)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(localizeVaultError(error, isExport = false))
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun syncPayload(
        remoteStorage: SyncRemoteStorage,
        passphrase: CharArray
    ): Pair<SyncResult, MessagesBackupPayload> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var localPayload = MessagesBackupPayload()
        try {
            localPayload = loadLocalPayload()
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped(
                    localizedPassphraseRequired()
                ) to localPayload
            }

            val deviceId = getOrCreateDeviceId()
            val clock = HybridLogicalClock(deviceId)
            runCatchingCancellable { hlcStore.load(APP_ID) }.getOrNull()?.let { persisted ->
                clock.seed(persisted)
            }
            val localEntities = MessagesSyncCodec.toSyncEntities(localPayload, clock)
            val engine = SyncEngine(
                appId = APP_ID,
                deviceId = deviceId,
                clock = clock,
                hlcStore = hlcStore
            )

            val (rawResult, mergedEntities) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = remoteStorage,
                passphraseProvider = { passphraseCopy.copyOf() }
            )

            when (rawResult) {
                is SyncResult.Success -> {
                    val tombstones = MessagesSyncCodec.extractTombstones(mergedEntities)
                    val mergedPayload = MessagesSyncCodec.fromSyncEntities(mergedEntities)
                    applyMergedPayload(mergedPayload, tombstones)
                    saveLastSyncEpochMillis(System.currentTimeMillis())
                    if (!rawResult.snapshotHash.isNullOrBlank()) {
                        saveLastSnapshotHash(rawResult.snapshotHash)
                    }
                    if (rawResult.conflicts.isNotEmpty()) {
                        runCatchingCancellable {
                            syncDao().upsertConflicts(
                                rawResult.conflicts.map { it.toEntity(APP_ID) }
                            )
                        }
                    }
                    rawResult to mergedPayload
                }

                is SyncResult.Failure -> mapSyncFailure(rawResult) to localPayload
                is SyncResult.Skipped -> mapSyncSkipped(rawResult) to localPayload
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = localizedFolderRevokedError(),
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to localPayload
        } catch (_: Exception) {
            SyncResult.Failure(
                message = localizedDefaultSyncFailure(),
                reason = SyncFailureReason.UNKNOWN
            ) to localPayload
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun syncWithProvider(
        remoteStorage: SyncRemoteStorage,
        passphrase: CharArray
    ): Pair<SyncResult, Int> {
        val passphraseCopy = passphrase.copyOf()
        return try {
            val (result, merged) = syncPayload(remoteStorage, passphraseCopy)
            result to merged.totalItemCount
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun syncWithSafBridge(passphrase: CharArray): Pair<SyncResult, Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped(localizedPassphraseRequired()) to 0
            }

            val folderUri = getSavedSafFolderUri()
                ?: return@withContext SyncResult.Skipped(localizedFolderNotSelected()) to 0

            if (!ProtonDriveSafBridge.hasPersistedPermission(appContext, folderUri)) {
                return@withContext SyncResult.Failure(
                    message = localizedStorageError(),
                    requiresReauth = true,
                    reason = SyncFailureReason.STORAGE_ERROR
                ) to 0
            }

            val bridge = ProtonDriveSafBridge(
                context = appContext,
                treeUri = folderUri,
                ioDispatcher = ioDispatcher
            )
            val (result, merged) = syncPayload(bridge, passphraseCopy)
            if (result is SyncResult.Success) {
                persistSafConfigCheckpoint(
                    folderUri = folderUri,
                    lastSyncMillis = getLastSyncEpochMillis(),
                    snapshotHash = result.snapshotHash
                )
            }
            result to merged.totalItemCount
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = localizedFolderRevokedError(),
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to 0
        } catch (_: Exception) {
            SyncResult.Failure(
                message = localizedDefaultSyncFailure(),
                reason = SyncFailureReason.UNKNOWN
            ) to 0
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun observeAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): Flow<List<NetworkAuditEntry>> {
        runCatchingCancellable { PersistentNetworkAudit.getOrCreate(appContext) }
        val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
        return syncDao().observeAuditLog(safeLimit).map { rows ->
            rows.map(NetworkAuditLogEntity::toAuditEntry)
        }
    }

    suspend fun loadAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): List<NetworkAuditEntry> =
        withContext(ioDispatcher) {
            runCatchingCancellable { PersistentNetworkAudit.getOrCreate(appContext) }
            val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
            syncDao().getRecentAuditLog(safeLimit).map(NetworkAuditLogEntity::toAuditEntry)
        }

    suspend fun clearAuditLog(): Int = withContext(ioDispatcher) {
        PersistentNetworkAudit.getOrCreate(appContext).clear()
        syncDao().clearAuditLog()
    }

    fun getSavedProvider(): SyncProviderType? {
        val raw = prefs.getString(KEY_PROVIDER_TYPE, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return parseAllowedProvider(raw)
    }

    fun saveProvider(provider: SyncProviderType?) {
        val safeProvider = when {
            provider == null || provider == SyncProviderType.SYSTEM_LOCAL -> null
            isOfflineFlavor() && provider != SyncProviderType.PROTON_DRIVE_BRIDGE -> null
            else -> provider
        }
        prefs.edit {
            if (safeProvider == null) {
                remove(KEY_PROVIDER_TYPE)
            } else {
                putString(KEY_PROVIDER_TYPE, safeProvider.name)
            }
        }
    }

    fun getSavedSafFolderUri(): Uri? {
        val raw = prefs.getString(KEY_SAF_FOLDER_URI, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatchingCancellable { Uri.parse(raw) }.getOrNull()
    }

    fun saveSafFolderUri(uri: Uri?) {
        val previous = getSavedSafFolderUri()
        if (previous != null && previous != uri) {
            runCatchingCancellable { ProtonDriveSafBridge.releaseFolderPermission(appContext, previous) }
        }

        if (uri == null) {
            prefs.edit {
                remove(KEY_SAF_FOLDER_URI)
                if (getSavedProvider() == SyncProviderType.PROTON_DRIVE_BRIDGE) {
                    remove(KEY_PROVIDER_TYPE)
                }
            }
            return
        }

        runCatchingCancellable { ProtonDriveSafBridge.persistFolderPermission(appContext, uri) }
        prefs.edit {
            putString(KEY_SAF_FOLDER_URI, uri.toString())
            putString(KEY_PROVIDER_TYPE, SyncProviderType.PROTON_DRIVE_BRIDGE.name)
        }
    }

    fun isWifiOnly(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY, true)

    fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit { putBoolean(KEY_WIFI_ONLY, wifiOnly) }
    }

    fun isChargingOnly(): Boolean = prefs.getBoolean(KEY_CHARGING_ONLY, false)

    fun setChargingOnly(chargingOnly: Boolean) {
        prefs.edit { putBoolean(KEY_CHARGING_ONLY, chargingOnly) }
    }

    fun getLastSyncEpochMillis(): Long = prefs.getLong(KEY_LAST_SYNC_MILLIS, 0L)

    fun saveLastSyncEpochMillis(epochMillis: Long) {
        prefs.edit { putLong(KEY_LAST_SYNC_MILLIS, epochMillis.coerceAtLeast(0L)) }
    }

    fun getLastSnapshotHash(): String? =
        prefs.getString(KEY_LAST_SNAPSHOT_HASH, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveLastSnapshotHash(hash: String?) {
        val cleaned = hash?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit {
            if (cleaned == null) {
                remove(KEY_LAST_SNAPSHOT_HASH)
            } else {
                putString(KEY_LAST_SNAPSHOT_HASH, cleaned)
            }
        }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val created = "pharos-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        prefs.edit { putString(KEY_DEVICE_ID, created) }
        return created
    }

    suspend fun buildSyncSetupUiState(
        passphraseConfigured: Boolean = false,
        pendingChanges: Int = 0,
        isBusy: Boolean = false,
        inlineError: String? = null
    ): SyncSetupUiState = withContext(ioDispatcher) {
        val dao = syncDao()
        val storedConfig = runCatchingCancellable { dao.getProviderConfig(APP_ID) }.getOrNull()
        val conflicts = runCatchingCancellable { dao.countConflicts(APP_ID) }.getOrDefault(0)

        val configuredProvider = getSavedProvider()
            ?: storedConfig
                ?.takeIf { it.enabled }
                ?.let { parseAllowedProvider(it.providerType) }

        val lastSyncMillis = maxOf(getLastSyncEpochMillis(), storedConfig?.lastSyncMillis ?: 0L)
        val lastHash = getLastSnapshotHash() ?: storedConfig?.lastSnapshotHash
        val safUri = getSavedSafFolderUri()

        val statusProvider = configuredProvider ?: SyncProviderType.SYSTEM_LOCAL
        val statusState = when {
            configuredProvider == null -> SyncState.UNCONFIGURED
            isBusy -> SyncState.SYNCING
            !inlineError.isNullOrBlank() -> SyncState.FAILED
            lastSyncMillis > 0L -> SyncState.SUCCEEDED
            else -> SyncState.IDLE
        }

        val remoteEndpoint = when (configuredProvider) {
            SyncProviderType.PROTON_DRIVE_BRIDGE -> safUri?.lastPathSegment
            SyncProviderType.WEBDAV -> storedConfig?.remoteEndpoint
            SyncProviderType.GOOGLE_DRIVE -> null
            SyncProviderType.YANDEX_DISK -> null
            SyncProviderType.SYSTEM_LOCAL, null -> null
        }

        SyncSetupUiState(
            status = SyncStatus(
                provider = statusProvider,
                state = statusState,
                lastSyncEpochMillis = lastSyncMillis.takeIf { it > 0L },
                pendingChanges = pendingChanges.coerceAtLeast(0),
                errorMessage = inlineError
            ),
            enabled = configuredProvider != null,
            activeProvider = configuredProvider,
            remoteEndpoint = remoteEndpoint,
            lastSnapshotHash = lastHash,
            passphraseConfigured = passphraseConfigured,
            autoSyncWifiOnly = isWifiOnly(),
            autoSyncChargingOnly = isChargingOnly(),
            conflictCount = conflicts,
            isBusy = isBusy,
            inlineError = inlineError
        )
    }

    private fun decryptVaultStream(
        inputStream: InputStream,
        passphrase: CharArray
    ): MessagesBackupPayload {
        val headerMagic = ByteArray(PHAR02_MAGIC.size)
        if (!readExact(inputStream, headerMagic)) {
            throw DecryptionAuthException(localizedIncompleteBackupError())
        }
        if (!headerMagic.contentEquals(PHAR02_MAGIC)) {
            throw DecryptionAuthException(localizedUnsupportedFormatError())
        }

        val boundedInput = BoundedInputStream(inputStream, MAX_VAULT_BYTES - PHAR02_MAGIC.size)
        val combinedInput = SequenceInputStream(
            ByteArrayInputStream(headerMagic),
            boundedInput
        )
        val plainOutput = BoundedByteArrayOutputStream(MessagesSyncCodec.MAX_PAYLOAD_BYTES)
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            PharosVaultStream.decryptStream(
                input = combinedInput,
                output = plainOutput,
                password = passphraseCopy,
                maxPlaintextBytes = MessagesSyncCodec.MAX_PAYLOAD_BYTES.toLong()
            )
            plainBytes = plainOutput.toByteArray()
            MessagesSyncCodec.decode(plainBytes)
        } catch (error: DecryptionAuthException) {
            if (boundedInput.limitExceeded || plainOutput.limitExceeded) {
                throw IOException(localizedSizeExceededError(), error)
            }
            throw error
        } finally {
            plainBytes.fill(0)
            plainOutput.wipe()
            passphraseCopy.fill('\u0000')
        }
    }

    private suspend fun persistSafConfigCheckpoint(
        folderUri: Uri,
        lastSyncMillis: Long,
        snapshotHash: String? = null
    ) {
        runCatchingCancellable {
            val dao = syncDao()
            val existing = dao.getProviderConfig(APP_ID)
            val resolvedHash = snapshotHash?.trim()?.takeIf { it.isNotEmpty() }
                ?: getLastSnapshotHash()
                ?: existing?.lastSnapshotHash
            if (existing != null &&
                existing.providerType == SyncProviderType.PROTON_DRIVE_BRIDGE.name &&
                existing.safTreeUri == folderUri.toString() &&
                existing.enabled
            ) {
                dao.updateSyncCheckpoint(
                    appId = APP_ID,
                    lastSyncMillis = lastSyncMillis,
                    lastSnapshotHash = resolvedHash
                )
            } else {
                dao.upsertProviderConfig(
                    SyncProviderConfigEntity(
                        appId = APP_ID,
                        providerType = SyncProviderType.PROTON_DRIVE_BRIDGE.name,
                        enabled = true,
                        remoteEndpoint = folderUri.lastPathSegment,
                        safTreeUri = folderUri.toString(),
                        autoSyncWifiOnly = isWifiOnly(),
                        autoSyncChargingOnly = isChargingOnly(),
                        intervalMinutes = existing?.intervalMinutes ?: DEFAULT_INTERVAL_MINUTES,
                        lastSyncMillis = lastSyncMillis,
                        lastSnapshotHash = resolvedHash
                    )
                )
            }
        }
    }

    private fun parseAllowedProvider(raw: String): SyncProviderType? {
        val parsed = SyncProviderType.entries.firstOrNull { it.name == raw } ?: return null
        if (parsed == SyncProviderType.SYSTEM_LOCAL) return null
        if (isOfflineFlavor() && parsed != SyncProviderType.PROTON_DRIVE_BRIDGE) return null
        return parsed
    }

    private fun syncDao(): SyncDao = syncDatabaseProvider().syncDao()

    private class BoundedInputStream(
        private val delegate: InputStream,
        private val maxBytes: Long
    ) : InputStream() {
        private var readBytes: Long = 0L
        var limitExceeded: Boolean = false
            private set

        override fun read(): Int {
            val value = delegate.read()
            if (value >= 0) {
                account(1L)
            }
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) {
                account(count.toLong())
            }
            return count
        }

        private fun account(delta: Long) {
            readBytes += delta
            if (readBytes > maxBytes) {
                limitExceeded = true
                throw IOException(localizedSizeExceededError())
            }
        }
    }

    private class BoundedByteArrayOutputStream(private val maxBytes: Int) : ByteArrayOutputStream() {
        var limitExceeded: Boolean = false
            private set

        override fun write(b: Int) {
            ensureRoom(1)
            super.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            ensureRoom(len)
            super.write(b, off, len)
        }

        fun wipe() {
            buf.fill(0)
            reset()
        }

        private fun ensureRoom(additional: Int) {
            if (additional < 0 || additional > maxBytes - count) {
                limitExceeded = true
                throw IOException(localizedSizeExceededError())
            }
        }
    }

    companion object {
        const val APP_ID: String = "pharos-messages"
        const val MIN_PASSPHRASE_LENGTH: Int = 8
        const val DEFAULT_AUDIT_LIMIT: Int = 200
        const val MAX_AUDIT_LIMIT: Int = 500
        const val MAX_VAULT_BYTES: Long = 32L * 1024L * 1024L

        private const val DEFAULT_INTERVAL_MINUTES: Int = 60
        private val TECHNICAL_JARGON_REGEX = Regex(
            "\\b(SAF|OAuth|E2EE|HLC|PBKDF2|PHAR02|PHMSG1|SQLite|Exception|Throwable|IOException)\\b",
            RegexOption.IGNORE_CASE
        )
        private val PHAR02_MAGIC: ByteArray = "PHAR02".toByteArray(Charsets.US_ASCII)

        private const val PREFS_NAME: String = "pharos_messages_sync_prefs"
        private const val KEY_PROVIDER_TYPE: String = "provider_type"
        private const val KEY_SAF_FOLDER_URI: String = "saf_folder_uri"
        private const val KEY_WIFI_ONLY: String = "wifi_only"
        private const val KEY_CHARGING_ONLY: String = "charging_only"
        private const val KEY_LAST_SYNC_MILLIS: String = "last_sync_millis"
        private const val KEY_LAST_SNAPSHOT_HASH: String = "last_snapshot_hash"
        private const val KEY_DEVICE_ID: String = "device_id"

        internal fun mapSyncFailure(
            failure: SyncResult.Failure,
            isRussian: Boolean = isRussianLocale()
        ): SyncResult.Failure {
            val message = when (failure.reason) {
                SyncFailureReason.AUTH_FAILED -> localized(
                    isRussian,
                    "Неверная парольная фраза. Попробуйте снова.",
                    "Incorrect sync passphrase. Please try again."
                )
                SyncFailureReason.CORRUPT_SNAPSHOT -> localized(
                    isRussian,
                    "Файл резервной копии повреждён или нечитаем.",
                    "The backup file could not be read or appears damaged."
                )
                SyncFailureReason.APP_MISMATCH -> localized(
                    isRussian,
                    "Эта резервная копия создана другим приложением.",
                    "This backup belongs to a different app."
                )
                SyncFailureReason.UPLOAD_FAILED -> localized(
                    isRussian,
                    "Не удалось сохранить резервную копию в папку синхронизации.",
                    "Couldn't save your encrypted backup to the sync folder."
                )
                SyncFailureReason.REAUTH_REQUIRED -> localized(
                    isRussian,
                    "Войдите снова, чтобы продолжить синхронизацию.",
                    "Sign in again to continue syncing."
                )
                SyncFailureReason.NETWORK_ERROR -> localized(
                    isRussian,
                    "Не удалось связаться с сервисом синхронизации. Проверьте подключение и попробуйте снова.",
                    "Couldn't reach the sync service. Check your connection and try again."
                )
                SyncFailureReason.STORAGE_ERROR -> localizedStorageError(isRussian)
                SyncFailureReason.UNKNOWN -> sanitizeUnknownFailureMessage(failure.message, isRussian)
            }
            return failure.copy(message = message)
        }

        internal fun mapSyncSkipped(
            skipped: SyncResult.Skipped,
            isRussian: Boolean = isRussianLocale()
        ): SyncResult.Skipped {
            val raw = skipped.reason.trim()
            val lower = raw.lowercase(Locale.ROOT)
            val message = when {
                raw.isEmpty() ||
                    TECHNICAL_JARGON_REGEX.containsMatchIn(raw) ||
                    !SyncErrorFormatter.isSafeUserMessage(raw) -> localized(
                    isRussian,
                    "Синхронизация пропущена",
                    "Sync skipped"
                )
                "passphrase" in lower -> localizedPassphraseRequired(isRussian)
                "folder" in lower && "not selected" in lower -> localizedFolderNotSelected(isRussian)
                else -> raw
            }
            return if (message == skipped.reason) skipped else skipped.copy(reason = message)
        }

        internal fun localizeVaultError(
            error: Exception,
            isExport: Boolean,
            isRussian: Boolean = isRussianLocale()
        ): Exception {
            val raw = error.message?.trim().orEmpty()
            if (raw.isNotEmpty() &&
                raw in knownSafeVaultMessages(isRussian) &&
                (error is DecryptionAuthException || error is IllegalArgumentException || error is IOException)
            ) {
                return error
            }
            val safeMessage = when {
                error is DecryptionAuthException -> localized(
                    isRussian,
                    "Не удалось открыть резервную копию. Проверьте парольную фразу и файл.",
                    "Couldn't open the backup. Check your passphrase and file."
                )
                error is SecurityException -> localizedFolderRevokedError(isRussian)
                isExport -> localized(
                    isRussian,
                    "Не удалось сохранить резервную копию.",
                    "Couldn't save the backup file."
                )
                else -> localized(
                    isRussian,
                    "Не удалось восстановить данные из резервной копии.",
                    "Couldn't restore data from the backup file."
                )
            }
            return IOException(safeMessage)
        }

        private fun knownSafeVaultMessages(isRussian: Boolean): Set<String> = setOf(
            localizedPassphraseRequired(isRussian),
            localizedEmptyBackupError(isRussian),
            localizedSizeExceededError(isRussian),
            localizedUnsupportedFormatError(isRussian),
            localizedIncompleteBackupError(isRussian),
            localizedUnableToOpenFileError(isRussian)
        )

        private fun localizedEmptyBackupError(isRussian: Boolean = isRussianLocale()): String =
            localized(isRussian, "Файл резервной копии пуст", "Backup file is empty")

        private fun localizedSizeExceededError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Размер резервной копии превышает допустимый предел",
                "Backup file exceeds maximum allowed size"
            )

        private fun localizedUnsupportedFormatError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Неподдерживаемый формат резервной копии",
                "Unsupported backup format"
            )

        private fun localizedIncompleteBackupError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Файл резервной копии повреждён или неполный",
                "Backup file is incomplete or damaged"
            )

        private fun localizedUnableToOpenFileError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Не удалось открыть выбранный файл",
                "Unable to open selected file"
            )

        private fun sanitizeUnknownFailureMessage(raw: String, isRussian: Boolean): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() ||
                TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed) ||
                !SyncErrorFormatter.isSafeUserMessage(trimmed)
            ) {
                return localizedDefaultSyncFailure(isRussian)
            }
            return trimmed
        }

        private fun localizedPassphraseRequired(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Для синхронизации нужна парольная фраза",
                "Sync passphrase is required"
            )

        private fun localizedFolderNotSelected(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Папка синхронизации не выбрана",
                "Sync folder is not selected"
            )

        private fun localizedStorageError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Нет доступа к папке. Выберите папку синхронизации снова.",
                "Folder access is missing. Choose the sync folder again."
            )

        private fun localizedFolderRevokedError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Доступ к папке отозван. Выберите папку синхронизации снова.",
                "Folder access was removed. Choose the sync folder again."
            )

        private fun localizedDefaultSyncFailure(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Не удалось завершить синхронизацию. Попробуйте снова.",
                "Sync didn't finish. Please try again."
            )

        private fun isRussianLocale(): Boolean =
            Locale.getDefault().language == "ru"

        private fun localized(ru: String, en: String): String =
            localized(isRussianLocale(), ru, en)

        private fun localized(isRussian: Boolean, ru: String, en: String): String =
            if (isRussian) ru else en

        private fun hasPhar02Header(bytes: ByteArray): Boolean {
            if (bytes.size < PHAR02_MAGIC.size) return false
            for (index in PHAR02_MAGIC.indices) {
                if (bytes[index] != PHAR02_MAGIC[index]) return false
            }
            return true
        }

        private fun readExact(input: InputStream, target: ByteArray): Boolean {
            var offset = 0
            while (offset < target.size) {
                val read = input.read(target, offset, target.size - offset)
                if (read < 0) return false
                offset += read
            }
            return true
        }
    }
}

private fun NetworkAuditLogEntity.toAuditEntry(): NetworkAuditEntry = NetworkAuditEntry(
    timestampMillis = timestampMillis,
    method = method,
    host = host,
    sanitizedPath = sanitizedPath,
    requestBytes = requestBytes,
    responseBytes = responseBytes,
    statusCode = statusCode,
    durationMs = durationMs,
    providerType = providerType,
    blocked = blocked,
    errorNote = errorNote
)

private fun SyncConflict.toEntity(appId: String): SyncConflictEntity = SyncConflictEntity(
    id = id,
    appId = appId,
    entityId = entityId,
    entityType = entityType,
    fieldName = fieldName,
    localValue = localValue.value,
    localHlc = localValue.hlc,
    remoteValue = remoteValue.value,
    remoteHlc = remoteValue.hlc,
    detectedAtMillis = detectedAtMillis
)
