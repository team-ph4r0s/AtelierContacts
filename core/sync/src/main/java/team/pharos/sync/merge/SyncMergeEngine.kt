package team.pharos.sync.merge

import java.security.MessageDigest
import java.util.Locale
import team.pharos.sync.hlc.HlcTimestamp
import team.pharos.sync.model.ConflictResolution
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFieldValue

data class MergeOutcome(
    val mergedEntities: List<SyncEntity>,
    val conflicts: List<SyncConflict>,
    val autoMergedCount: Int
)

/**
 * Deterministic field-level LWW-Element-Map CRDT merger for [SyncEntity] snapshots.
 *
 * Properties:
 * - Commutative: `mergeSnapshots(a, b).mergedEntities == mergeSnapshots(b, a).mergedEntities`
 * - Associative: merging in any grouping yields the same entity state
 * - Idempotent: `mergeSnapshots(a, a)` returns `a` unchanged with zero conflicts
 */
object SyncMergeEngine {
    const val DEFAULT_CONCURRENT_WINDOW_MILLIS: Long = 60_000L
    const val ENTITY_TOMBSTONE_FIELD: String = "__entity_deleted__"

    private const val HEX_CHARS = "0123456789abcdef"
    private const val CONFLICT_ID_HEX_LENGTH = 16

    fun mergeSnapshots(
        local: List<SyncEntity>,
        remote: List<SyncEntity>,
        concurrentWindowMillis: Long = DEFAULT_CONCURRENT_WINDOW_MILLIS,
        nowMillis: Long = System.currentTimeMillis()
    ): MergeOutcome {
        require(concurrentWindowMillis >= 0L) { "concurrentWindowMillis must be non-negative" }

        val localById = indexEntities(local)
        val remoteById = indexEntities(remote)
        val allIds = (localById.keys + remoteById.keys).sorted()

        val mergedEntities = ArrayList<SyncEntity>(allIds.size)
        val conflicts = ArrayList<SyncConflict>()
        var autoMergedCount = 0

        for (entityId in allIds) {
            val localEntity = localById[entityId]
            val remoteEntity = remoteById[entityId]
            when {
                localEntity != null && remoteEntity == null -> mergedEntities.add(canonicalizeEntity(localEntity))
                localEntity == null && remoteEntity != null -> mergedEntities.add(canonicalizeEntity(remoteEntity))
                localEntity != null && remoteEntity != null -> {
                    val result = mergeEntityPair(
                        local = localEntity,
                        remote = remoteEntity,
                        concurrentWindowMillis = concurrentWindowMillis,
                        nowMillis = nowMillis
                    )
                    mergedEntities.add(result.entity)
                    conflicts.addAll(result.conflicts)
                    autoMergedCount += result.autoMergedCount
                }
            }
        }

        return MergeOutcome(
            mergedEntities = mergedEntities,
            conflicts = conflicts,
            autoMergedCount = autoMergedCount
        )
    }

    fun resolveConflict(
        entity: SyncEntity,
        conflict: SyncConflict,
        resolution: ConflictResolution,
        resolutionHlc: String,
        customValue: String? = null
    ): SyncEntity {
        require(resolutionHlc.isNotBlank()) { "resolutionHlc must not be blank" }
        require(entity.entityId == conflict.entityId) {
            "Conflict entityId (${conflict.entityId}) does not match entity (${entity.entityId})"
        }

        val nextUpdatedHlc = maxHlc(entity.updatedHlc, resolutionHlc)

        if (conflict.fieldName == ENTITY_TOMBSTONE_FIELD) {
            val resolvedDeleted = resolveTombstoneState(conflict, resolution, customValue)
            return entity.copy(
                deleted = resolvedDeleted,
                updatedHlc = nextUpdatedHlc
            )
        }

        val resolvedField = when (resolution) {
            ConflictResolution.KEEP_LOCAL -> conflict.localValue.copy(hlc = resolutionHlc)
            ConflictResolution.KEEP_REMOTE -> conflict.remoteValue.copy(hlc = resolutionHlc)
            ConflictResolution.MERGE_CUSTOM -> {
                val value = requireNotNull(customValue) {
                    "customValue is required for MERGE_CUSTOM resolution"
                }
                SyncFieldValue(value = value, hlc = resolutionHlc, deleted = false)
            }
        }

        val updatedFields = entity.fields.toMutableMap().apply {
            put(conflict.fieldName, resolvedField)
        }.toSortedMap()

        return entity.copy(
            fields = updatedFields,
            updatedHlc = nextUpdatedHlc
        )
    }

    private data class EntityMergeResult(
        val entity: SyncEntity,
        val conflicts: List<SyncConflict>,
        val autoMergedCount: Int
    )

    private data class FieldMergeResult(
        val value: SyncFieldValue,
        val conflict: SyncConflict?,
        val autoMerged: Boolean
    )

    private data class TombstoneMergeResult(
        val deleted: Boolean,
        val conflict: SyncConflict?,
        val autoMerged: Boolean
    )

    private fun indexEntities(entities: List<SyncEntity>): Map<String, SyncEntity> {
        val indexed = LinkedHashMap<String, SyncEntity>(entities.size)
        for (entity in entities) {
            val existing = indexed[entity.entityId]
            indexed[entity.entityId] = if (existing == null) {
                canonicalizeEntity(entity)
            } else {
                mergeEntityPair(
                    local = existing,
                    remote = entity,
                    concurrentWindowMillis = 0L,
                    nowMillis = 0L,
                    emitConflicts = false
                ).entity
            }
        }
        return indexed
    }

    private fun canonicalizeEntity(entity: SyncEntity): SyncEntity {
        return entity.copy(fields = entity.fields.toSortedMap())
    }

    private fun mergeEntityPair(
        local: SyncEntity,
        remote: SyncEntity,
        concurrentWindowMillis: Long,
        nowMillis: Long,
        emitConflicts: Boolean = true
    ): EntityMergeResult {
        val entityType = pickEntityType(local, remote)
        val fieldNames = (local.fields.keys + remote.fields.keys).sorted()
        val mergedFields = LinkedHashMap<String, SyncFieldValue>(fieldNames.size)
        val conflicts = ArrayList<SyncConflict>()
        var autoMergedCount = 0

        for (fieldName in fieldNames) {
            val localField = local.fields[fieldName]
            val remoteField = remote.fields[fieldName]
            when {
                localField != null && remoteField == null -> {
                    mergedFields[fieldName] = localField
                    autoMergedCount++
                }
                localField == null && remoteField != null -> {
                    mergedFields[fieldName] = remoteField
                    autoMergedCount++
                }
                localField != null && remoteField != null -> {
                    val result = mergeFieldPair(
                        entityId = local.entityId,
                        entityType = entityType,
                        fieldName = fieldName,
                        localField = localField,
                        remoteField = remoteField,
                        concurrentWindowMillis = concurrentWindowMillis,
                        nowMillis = nowMillis,
                        emitConflicts = emitConflicts
                    )
                    mergedFields[fieldName] = result.value
                    if (result.conflict != null) {
                        conflicts.add(result.conflict)
                    } else if (result.autoMerged) {
                        autoMergedCount++
                    }
                }
            }
        }

        val tombstoneResult = mergeTombstoneState(
            local = local,
            remote = remote,
            entityType = entityType,
            concurrentWindowMillis = concurrentWindowMillis,
            nowMillis = nowMillis,
            emitConflicts = emitConflicts
        )
        if (tombstoneResult.conflict != null) {
            conflicts.add(tombstoneResult.conflict)
        } else if (tombstoneResult.autoMerged) {
            autoMergedCount++
        }

        val latestHlc = computeLatestEntityHlc(local.updatedHlc, remote.updatedHlc, mergedFields.values)

        return EntityMergeResult(
            entity = SyncEntity(
                entityId = local.entityId,
                entityType = entityType,
                fields = mergedFields,
                updatedHlc = latestHlc,
                deleted = tombstoneResult.deleted
            ),
            conflicts = conflicts,
            autoMergedCount = autoMergedCount
        )
    }

    private fun mergeFieldPair(
        entityId: String,
        entityType: String,
        fieldName: String,
        localField: SyncFieldValue,
        remoteField: SyncFieldValue,
        concurrentWindowMillis: Long,
        nowMillis: Long,
        emitConflicts: Boolean
    ): FieldMergeResult {
        if (localField == remoteField) {
            return FieldMergeResult(value = localField, conflict = null, autoMerged = false)
        }

        val winner = if (compareFieldValues(localField, remoteField) >= 0) localField else remoteField
        val sameSemanticValue = localField.value == remoteField.value &&
            localField.deleted == remoteField.deleted

        if (sameSemanticValue) {
            return FieldMergeResult(value = winner, conflict = null, autoMerged = true)
        }

        val concurrent = isConcurrent(localField.hlc, remoteField.hlc, concurrentWindowMillis)
        if (concurrent && emitConflicts) {
            val conflict = SyncConflict(
                id = buildConflictId(entityId, fieldName, localField, remoteField),
                entityId = entityId,
                entityType = entityType,
                fieldName = fieldName,
                localValue = localField,
                remoteValue = remoteField,
                detectedAtMillis = nowMillis
            )
            return FieldMergeResult(value = winner, conflict = conflict, autoMerged = false)
        }

        return FieldMergeResult(value = winner, conflict = null, autoMerged = true)
    }

    private fun mergeTombstoneState(
        local: SyncEntity,
        remote: SyncEntity,
        entityType: String,
        concurrentWindowMillis: Long,
        nowMillis: Long,
        emitConflicts: Boolean
    ): TombstoneMergeResult {
        if (local.deleted == remote.deleted) {
            return TombstoneMergeResult(deleted = local.deleted, conflict = null, autoMerged = false)
        }

        val localEffectiveHlc = effectiveEntityHlc(local)
        val remoteEffectiveHlc = effectiveEntityHlc(remote)
        val localToken = SyncFieldValue(
            value = local.deleted.toString(),
            hlc = localEffectiveHlc,
            deleted = local.deleted
        )
        val remoteToken = SyncFieldValue(
            value = remote.deleted.toString(),
            hlc = remoteEffectiveHlc,
            deleted = remote.deleted
        )

        val deletedWins = if (local.deleted) {
            compareFieldValues(localToken, remoteToken) >= 0
        } else {
            compareFieldValues(remoteToken, localToken) >= 0
        }

        val concurrent = isConcurrent(localEffectiveHlc, remoteEffectiveHlc, concurrentWindowMillis)
        if (concurrent && emitConflicts) {
            val conflict = SyncConflict(
                id = buildConflictId(local.entityId, ENTITY_TOMBSTONE_FIELD, localToken, remoteToken),
                entityId = local.entityId,
                entityType = entityType,
                fieldName = ENTITY_TOMBSTONE_FIELD,
                localValue = localToken,
                remoteValue = remoteToken,
                detectedAtMillis = nowMillis
            )
            return TombstoneMergeResult(deleted = deletedWins, conflict = conflict, autoMerged = false)
        }

        return TombstoneMergeResult(deleted = deletedWins, conflict = null, autoMerged = true)
    }

    private fun resolveTombstoneState(
        conflict: SyncConflict,
        resolution: ConflictResolution,
        customValue: String?
    ): Boolean {
        return when (resolution) {
            ConflictResolution.KEEP_LOCAL -> conflict.localValue.deleted
            ConflictResolution.KEEP_REMOTE -> conflict.remoteValue.deleted
            ConflictResolution.MERGE_CUSTOM -> {
                val raw = requireNotNull(customValue) {
                    "customValue is required for MERGE_CUSTOM tombstone resolution"
                }.trim().lowercase(Locale.ROOT)
                when (raw) {
                    "true" -> true
                    "false" -> false
                    else -> throw IllegalArgumentException(
                        "customValue for tombstone conflict must be 'true' or 'false'"
                    )
                }
            }
        }
    }

    private fun pickEntityType(local: SyncEntity, remote: SyncEntity): String {
        if (local.entityType == remote.entityType) return local.entityType
        val hlcCmp = compareHlcStrings(local.updatedHlc, remote.updatedHlc)
        if (hlcCmp != 0) return if (hlcCmp > 0) local.entityType else remote.entityType
        return if (local.entityType >= remote.entityType) local.entityType else remote.entityType
    }

    private fun effectiveEntityHlc(entity: SyncEntity): String {
        var latest = entity.updatedHlc
        for (field in entity.fields.values) {
            latest = maxHlc(latest, field.hlc)
        }
        return latest
    }

    private fun computeLatestEntityHlc(
        localUpdatedHlc: String,
        remoteUpdatedHlc: String,
        fields: Collection<SyncFieldValue>
    ): String {
        var latest = maxHlc(localUpdatedHlc, remoteUpdatedHlc)
        for (field in fields) {
            latest = maxHlc(latest, field.hlc)
        }
        return latest
    }

    private fun maxHlc(a: String, b: String): String {
        return if (compareHlcStrings(a, b) >= 0) a else b
    }

    private fun compareFieldValues(a: SyncFieldValue, b: SyncFieldValue): Int {
        val hlcCmp = compareHlcStrings(a.hlc, b.hlc)
        if (hlcCmp != 0) return hlcCmp

        val valueCmp = a.value.compareTo(b.value)
        if (valueCmp != 0) return valueCmp

        return a.deleted.compareTo(b.deleted)
    }

    private fun compareHlcStrings(a: String, b: String): Int {
        if (a == b) return 0
        val parsedA = HlcTimestamp.parse(a)
        val parsedB = HlcTimestamp.parse(b)
        return when {
            parsedA != null && parsedB != null -> parsedA.compareTo(parsedB)
            parsedA != null -> 1
            parsedB != null -> -1
            else -> a.compareTo(b)
        }
    }

    private fun isConcurrent(
        hlcA: String,
        hlcB: String,
        concurrentWindowMillis: Long
    ): Boolean {
        val parsedA = HlcTimestamp.parse(hlcA)
        val parsedB = HlcTimestamp.parse(hlcB)
        if (parsedA == null || parsedB == null) {
            return true
        }
        if (parsedA.nodeId == parsedB.nodeId) {
            return false
        }
        val high = maxOf(parsedA.physicalMillis, parsedB.physicalMillis)
        val low = minOf(parsedA.physicalMillis, parsedB.physicalMillis)
        val diff = high - low
        if (diff < 0L) {
            return false
        }
        return diff <= concurrentWindowMillis
    }

    private fun buildConflictId(
        entityId: String,
        fieldName: String,
        a: SyncFieldValue,
        b: SyncFieldValue
    ): String {
        val (first, second) = if (compareFieldValues(a, b) <= 0) a to b else b to a
        val digestInput = buildString {
            append(entityId)
            append('\u0000')
            append(fieldName)
            append('\u0000')
            append(first.hlc)
            append('\u0000')
            append(first.deleted)
            append('\u0000')
            append(first.value)
            append('\u0000')
            append(second.hlc)
            append('\u0000')
            append(second.deleted)
            append('\u0000')
            append(second.value)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(digestInput.toByteArray(Charsets.UTF_8))
        val out = StringBuilder(CONFLICT_ID_HEX_LENGTH)
        for (i in 0 until CONFLICT_ID_HEX_LENGTH / 2) {
            val byte = digest[i].toInt() and 0xFF
            out.append(HEX_CHARS[byte ushr 4])
            out.append(HEX_CHARS[byte and 0x0F])
        }
        return "conflict-$out"
    }
}
