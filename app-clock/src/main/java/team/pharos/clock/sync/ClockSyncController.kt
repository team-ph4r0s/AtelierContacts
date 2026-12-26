package team.pharos.clock.sync

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import androidx.room.withTransaction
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
import team.pharos.clock.BuildConfig
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.DismissMode
import team.pharos.clock.data.AlarmEntity
import team.pharos.clock.data.PharosClockDao
import team.pharos.clock.data.PharosClockDatabase
import team.pharos.clock.data.TimerPresetEntity
import team.pharos.clock.data.WorldClockEntity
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
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.providers.ProtonDriveSafBridge
import team.pharos.sync.ui.SyncSetupUiState

/**
 * Immutable snapshot of local clock storage used by [ClockSyncCodec] and
 * [ClockSyncController] for encrypted backups and HLC-based synchronization.
 */
data class ClockSyncSnapshot(
    val alarms: List<AlarmEntity> = emptyList(),
    val worldClocks: List<WorldClockEntity> = emptyList(),
    val timerPresets: List<TimerPresetEntity> = emptyList()
) {
    val totalItemCount: Int
        get() = alarms.size + worldClocks.size + timerPresets.size
}

/**
 * Pure-Kotlin versioned binary codec (`PHCLK1`) for [ClockSyncSnapshot].
 *
 * Uses strict length-prefixed UTF-8 encoding with zero `org.json` dependency so
 * round-trip and validation tests execute directly on the JVM. Output order is
 * canonicalized deterministically for clean sync diffs.
 */
object ClockSyncCodec {
    const val MAGIC_TEXT: String = "PHCLK1"
    const val VERSION: Int = 1
    const val MAX_PAYLOAD_BYTES: Int = 4 * 1024 * 1024

    internal const val HEADER_BYTES: Int = 8
    private const val FLAGS_NONE: Byte = 0x00
    private const val FLAG_FALSE: Byte = 0x00
    private const val FLAG_TRUE: Byte = 0x01

    private const val MAX_ALARMS: Int = 5_000
    private const val MAX_WORLD_CLOCKS: Int = 1_000
    private const val MAX_TIMER_PRESETS: Int = 2_000

    private const val MAX_UID_BYTES: Int = 1_024
    private const val MAX_LABEL_BYTES: Int = 4 * 1024
    private const val MAX_DISMISS_MODE_BYTES: Int = 64
    private const val MAX_RINGTONE_URI_BYTES: Int = 2 * 1024
    private const val MAX_ZONE_ID_BYTES: Int = 256
    private const val MAX_CITY_NAME_BYTES: Int = 1_024
    private const val MAX_SNOOZE_MINUTES: Int = 120
    private const val MAX_GRADUAL_VOLUME_SECONDS: Int = 600

    private const val ENTITY_TYPE_ALARM: String = "alarm"
    private const val ENTITY_TYPE_WORLD_CLOCK: String = "world_clock"
    private const val ENTITY_TYPE_TIMER_PRESET: String = "timer_preset"

    private val MAGIC_BYTES: ByteArray = MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII)
    private val EXT1_MAGIC_BYTES: ByteArray = "EXT1".toByteArray(StandardCharsets.US_ASCII)
    private val VALID_DISMISS_MODES: Set<String> = DismissMode.entries.mapTo(HashSet()) { it.name }

    private val ALARM_COMPARATOR: Comparator<AlarmEntity> = compareBy(
        { it.uid },
        { it.id },
        { it.hour },
        { it.minute },
        { it.label },
        { it.repeatDaysMask },
        { it.updatedAtMillis },
        { it.ringtoneUri.orEmpty() }
    )

    private val WORLD_CLOCK_COMPARATOR: Comparator<WorldClockEntity> = compareBy(
        { it.zoneId },
        { it.sortOrder },
        { it.id },
        { it.displayNameEn },
        { it.displayNameRu }
    )

    private val TIMER_PRESET_COMPARATOR: Comparator<TimerPresetEntity> = compareBy(
        { it.id },
        { it.durationSeconds },
        { it.label },
        { it.uid }
    )

    fun encode(snapshot: ClockSyncSnapshot): ByteArray {
        require(snapshot.alarms.size <= MAX_ALARMS) { "Too many alarms in snapshot" }
        require(snapshot.worldClocks.size <= MAX_WORLD_CLOCKS) { "Too many world clocks in snapshot" }
        require(snapshot.timerPresets.size <= MAX_TIMER_PRESETS) { "Too many timer presets in snapshot" }

        val sortedAlarms = snapshot.alarms.sortedWith(ALARM_COMPARATOR)
        val sortedWorldClocks = snapshot.worldClocks.sortedWith(WORLD_CLOCK_COMPARATOR)
        val sortedPresets = snapshot.timerPresets.sortedWith(TIMER_PRESET_COMPARATOR)

        val estimatedSize = (HEADER_BYTES + 12 +
            sortedAlarms.size * 128 +
            sortedWorldClocks.size * 64 +
            sortedPresets.size * 48).coerceAtMost(MAX_PAYLOAD_BYTES)
        val writer = BoundedBinaryWriter(estimatedSize, MAX_PAYLOAD_BYTES)

        writer.writeRawBytes(MAGIC_BYTES)
        writer.writeByte(VERSION.toByte())
        writer.writeByte(FLAGS_NONE)

        writer.writeInt(sortedAlarms.size)
        for (alarm in sortedAlarms) {
            writeAlarm(writer, alarm)
        }

        writer.writeInt(sortedWorldClocks.size)
        for (city in sortedWorldClocks) {
            writeWorldClock(writer, city)
        }

        writer.writeInt(sortedPresets.size)
        for (preset in sortedPresets) {
            writeTimerPreset(writer, preset)
        }

        if (sortedAlarms.any { it.ringtoneUri != null } || sortedPresets.any { it.uid.isNotBlank() }) {
            writeExtensions(writer, sortedAlarms, sortedPresets)
        }

        return writer.toByteArray()
    }

    fun decode(bytes: ByteArray): ClockSyncSnapshot {
        require(bytes.size <= MAX_PAYLOAD_BYTES) {
            "Clock snapshot exceeds maximum allowed size of $MAX_PAYLOAD_BYTES bytes"
        }
        require(bytes.size >= HEADER_BYTES) { "Clock snapshot is truncated" }

        val reader = BoundedBinaryReader(bytes)
        val magic = reader.readRawBytes(MAGIC_BYTES.size)
        require(magic.contentEquals(MAGIC_BYTES)) { "Invalid clock snapshot header" }

        val version = reader.readByte().toInt() and 0xFF
        require(version == VERSION) { "Unsupported clock snapshot version: $version" }

        val flags = reader.readByte()
        require(flags == FLAGS_NONE) { "Unsupported clock snapshot flags" }

        val alarmCount = reader.readInt()
        require(alarmCount in 0..MAX_ALARMS) { "Invalid alarm count: $alarmCount" }
        val alarms = ArrayList<AlarmEntity>(alarmCount)
        repeat(alarmCount) {
            alarms.add(readAlarm(reader))
        }

        val worldClockCount = reader.readInt()
        require(worldClockCount in 0..MAX_WORLD_CLOCKS) { "Invalid world clock count: $worldClockCount" }
        val worldClocks = ArrayList<WorldClockEntity>(worldClockCount)
        repeat(worldClockCount) {
            worldClocks.add(readWorldClock(reader))
        }

        val presetCount = reader.readInt()
        require(presetCount in 0..MAX_TIMER_PRESETS) { "Invalid timer preset count: $presetCount" }
        val timerPresets = ArrayList<TimerPresetEntity>(presetCount)
        repeat(presetCount) {
            timerPresets.add(readTimerPreset(reader))
        }

        if (reader.remaining() > 0) {
            readExtensions(reader, alarms, timerPresets)
        }

        require(reader.remaining() == 0) { "Unexpected trailing bytes in clock snapshot" }

        return ClockSyncSnapshot(
            alarms = alarms,
            worldClocks = worldClocks,
            timerPresets = timerPresets
        )
    }

    fun toSyncEntities(
        snapshot: ClockSyncSnapshot,
        clock: HybridLogicalClock
    ): List<SyncEntity> {
        val sortedAlarms = snapshot.alarms.sortedWith(ALARM_COMPARATOR)
        val sortedWorldClocks = snapshot.worldClocks.sortedWith(WORLD_CLOCK_COMPARATOR)
        val sortedPresets = snapshot.timerPresets.sortedWith(TIMER_PRESET_COMPARATOR)
        val entities = ArrayList<SyncEntity>(
            sortedAlarms.size + sortedWorldClocks.size + sortedPresets.size
        )

        for (alarm in sortedAlarms) {
            validateAlarm(alarm)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_ALARM:${alarm.uid}",
                    entityType = ENTITY_TYPE_ALARM,
                    fields = mapOf(
                        "id" to SyncFieldValue(alarm.id.toString(), hlc),
                        "uid" to SyncFieldValue(alarm.uid, hlc),
                        "hour" to SyncFieldValue(alarm.hour.toString(), hlc),
                        "minute" to SyncFieldValue(alarm.minute.toString(), hlc),
                        "label" to SyncFieldValue(alarm.label, hlc),
                        "repeatDaysMask" to SyncFieldValue(alarm.repeatDaysMask.toString(), hlc),
                        "isEnabled" to SyncFieldValue(alarm.isEnabled.toString(), hlc),
                        "vibrate" to SyncFieldValue(alarm.vibrate.toString(), hlc),
                        "gradualVolumeSeconds" to SyncFieldValue(alarm.gradualVolumeSeconds.toString(), hlc),
                        "snoozeMinutes" to SyncFieldValue(alarm.snoozeMinutes.toString(), hlc),
                        "dismissMode" to SyncFieldValue(alarm.dismissMode, hlc),
                        "skipNextTriggerEpochMillis" to optionalField(
                            alarm.skipNextTriggerEpochMillis?.toString(),
                            hlc
                        ),
                        "updatedAtMillis" to SyncFieldValue(alarm.updatedAtMillis.toString(), hlc),
                        "ringtoneUri" to optionalField(alarm.ringtoneUri, hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        for (city in sortedWorldClocks) {
            validateWorldClock(city)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_WORLD_CLOCK:${city.zoneId}",
                    entityType = ENTITY_TYPE_WORLD_CLOCK,
                    fields = mapOf(
                        "id" to SyncFieldValue(city.id.toString(), hlc),
                        "zoneId" to SyncFieldValue(city.zoneId, hlc),
                        "displayNameEn" to SyncFieldValue(city.displayNameEn, hlc),
                        "displayNameRu" to SyncFieldValue(city.displayNameRu, hlc),
                        "sortOrder" to SyncFieldValue(city.sortOrder.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        for (preset in sortedPresets) {
            validateTimerPreset(preset)
            val hlc = clock.tick().toString()
            val trimmedUid = preset.uid.trim()
            val entityId = if (trimmedUid.isNotEmpty()) {
                "$ENTITY_TYPE_TIMER_PRESET:$trimmedUid"
            } else {
                "$ENTITY_TYPE_TIMER_PRESET:${preset.id}"
            }
            val fields = buildMap {
                put("id", SyncFieldValue(preset.id.toString(), hlc))
                if (trimmedUid.isNotEmpty()) {
                    put("uid", SyncFieldValue(trimmedUid, hlc))
                }
                put("label", SyncFieldValue(preset.label, hlc))
                put("durationSeconds", SyncFieldValue(preset.durationSeconds.toString(), hlc))
            }
            entities.add(
                SyncEntity(
                    entityId = entityId,
                    entityType = ENTITY_TYPE_TIMER_PRESET,
                    fields = fields,
                    updatedHlc = hlc
                )
            )
        }

        return entities
    }

    fun fromSyncEntities(entities: List<SyncEntity>): ClockSyncSnapshot {
        val alarms = ArrayList<AlarmEntity>()
        val worldClocks = ArrayList<WorldClockEntity>()
        val timerPresets = ArrayList<TimerPresetEntity>()

        for (entity in entities) {
            if (entity.deleted) continue
            when (entity.entityType) {
                ENTITY_TYPE_ALARM -> decodeAlarmEntity(entity)?.let(alarms::add)
                ENTITY_TYPE_WORLD_CLOCK -> decodeWorldClockEntity(entity)?.let(worldClocks::add)
                ENTITY_TYPE_TIMER_PRESET -> decodeTimerPresetEntity(entity)?.let(timerPresets::add)
            }
        }

        return ClockSyncSnapshot(
            alarms = alarms.sortedWith(ALARM_COMPARATOR),
            worldClocks = worldClocks.sortedWith(WORLD_CLOCK_COMPARATOR),
            timerPresets = timerPresets.sortedWith(TIMER_PRESET_COMPARATOR)
        )
    }

    /**
     * Collects stable alarm UIDs marked as tombstoned (`deleted == true`) in [entities]
     * so local database restoration can remove them instead of resurrecting deleted alarms.
     */
    fun extractDeletedAlarmUids(entities: List<SyncEntity>): Set<String> {
        val deletedUids = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_ALARM) continue
            val uid = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_ALARM:") }
                ?.removePrefix("$ENTITY_TYPE_ALARM:")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: entity.readField("uid")?.trim()?.takeIf { it.isNotEmpty() }
            if (uid != null) {
                deletedUids.add(uid)
            }
        }
        return deletedUids
    }

    /**
     * Collects normalized (trimmed, lowercase) zone IDs for tombstoned (`deleted == true`)
     * world clock entities so local restoration removes them instead of resurrecting them.
     */
    fun extractDeletedWorldClockZoneIds(entities: List<SyncEntity>): Set<String> {
        val deletedZones = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_WORLD_CLOCK) continue
            val rawZone = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_WORLD_CLOCK:") }
                ?.removePrefix("$ENTITY_TYPE_WORLD_CLOCK:")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: entity.readField("zoneId")?.trim()?.takeIf { it.isNotEmpty() }
            if (rawZone != null) {
                deletedZones.add(rawZone.lowercase(Locale.ROOT))
            }
        }
        return deletedZones
    }

    /**
     * Collects stable non-numeric UIDs for tombstoned (`deleted == true`) timer presets.
     */
    fun extractDeletedTimerPresetUids(entities: List<SyncEntity>): Set<String> {
        val deletedUids = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_TIMER_PRESET) continue
            val fieldUid = entity.readField("uid")?.trim()?.takeIf { it.isNotEmpty() }
            val entityIdUid = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_TIMER_PRESET:") }
                ?.removePrefix("$ENTITY_TYPE_TIMER_PRESET:")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it.toLongOrNull() == null }
            val resolved = entityIdUid ?: fieldUid
            if (resolved != null) {
                deletedUids.add(resolved)
            }
        }
        return deletedUids
    }

    /**
     * Collects normalized `(durationSeconds, lowercaseLabel)` signatures for tombstoned
     * (`deleted == true`) timer preset entities without matching raw remote primary keys.
     */
    fun extractDeletedTimerPresetSignatures(entities: List<SyncEntity>): Set<Pair<Long, String>> {
        val deletedSignatures = LinkedHashSet<Pair<Long, String>>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_TIMER_PRESET) continue
            val idSuffix = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_TIMER_PRESET:") }
                ?.removePrefix("$ENTITY_TYPE_TIMER_PRESET:")
                ?.trim()
            val fieldId = entity.readField("id")?.trim()
            if (idSuffix != null && idSuffix.toLongOrNull() != null &&
                fieldId != null && fieldId != idSuffix
            ) {
                continue
            }
            val durationSeconds = entity.readField("durationSeconds")?.toLongOrNull()
                ?.takeIf { it > 0L } ?: continue
            val normalizedLabel = entity.readField("label")?.trim()?.lowercase(Locale.ROOT)
                ?: continue
            deletedSignatures.add(durationSeconds to normalizedLabel)
        }
        return deletedSignatures
    }

    private fun writeAlarm(writer: BoundedBinaryWriter, alarm: AlarmEntity) {
        validateAlarm(alarm)
        writer.writeLong(alarm.id)
        writer.writeString(alarm.uid, MAX_UID_BYTES)
        writer.writeInt(alarm.hour)
        writer.writeInt(alarm.minute)
        writer.writeString(alarm.label, MAX_LABEL_BYTES)
        writer.writeInt(alarm.repeatDaysMask)
        writer.writeBoolean(alarm.isEnabled)
        writer.writeBoolean(alarm.vibrate)
        writer.writeInt(alarm.gradualVolumeSeconds)
        writer.writeInt(alarm.snoozeMinutes)
        writer.writeString(alarm.dismissMode, MAX_DISMISS_MODE_BYTES)
        writer.writeNullableLong(alarm.skipNextTriggerEpochMillis)
        writer.writeLong(alarm.updatedAtMillis)
    }

    private fun readAlarm(reader: BoundedBinaryReader): AlarmEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Alarm id must be non-negative" }
        val uid = reader.readString(MAX_UID_BYTES)
        require(uid.isNotBlank()) { "Alarm uid must not be blank" }
        val hour = reader.readInt()
        require(hour in 0..23) { "Alarm hour out of range: $hour" }
        val minute = reader.readInt()
        require(minute in 0..59) { "Alarm minute out of range: $minute" }
        val label = reader.readString(MAX_LABEL_BYTES)
        val repeatDaysMask = reader.readInt()
        require(repeatDaysMask in 0..ALL_DAYS_MASK) { "Invalid repeatDaysMask: $repeatDaysMask" }
        val isEnabled = reader.readBoolean()
        val vibrate = reader.readBoolean()
        val gradualVolumeSeconds = reader.readInt()
        require(gradualVolumeSeconds in 0..MAX_GRADUAL_VOLUME_SECONDS) {
            "Invalid gradualVolumeSeconds: $gradualVolumeSeconds"
        }
        val snoozeMinutes = reader.readInt()
        require(snoozeMinutes in 1..MAX_SNOOZE_MINUTES) { "Invalid snoozeMinutes: $snoozeMinutes" }
        val dismissMode = reader.readString(MAX_DISMISS_MODE_BYTES)
        require(dismissMode in VALID_DISMISS_MODES) { "Invalid dismissMode: $dismissMode" }
        val skipNextTriggerEpochMillis = reader.readNullableLong()
        require(skipNextTriggerEpochMillis == null || skipNextTriggerEpochMillis >= 0L) {
            "Alarm skipNextTriggerEpochMillis must be non-negative"
        }
        val updatedAtMillis = reader.readLong()
        require(updatedAtMillis >= 0L) { "Alarm updatedAtMillis must be non-negative" }

        return AlarmEntity(
            id = id,
            uid = uid,
            hour = hour,
            minute = minute,
            label = label,
            repeatDaysMask = repeatDaysMask,
            isEnabled = isEnabled,
            vibrate = vibrate,
            gradualVolumeSeconds = gradualVolumeSeconds,
            snoozeMinutes = snoozeMinutes,
            dismissMode = dismissMode,
            skipNextTriggerEpochMillis = skipNextTriggerEpochMillis,
            updatedAtMillis = updatedAtMillis
        )
    }

    private fun writeWorldClock(writer: BoundedBinaryWriter, city: WorldClockEntity) {
        validateWorldClock(city)
        writer.writeLong(city.id)
        writer.writeString(city.zoneId, MAX_ZONE_ID_BYTES)
        writer.writeString(city.displayNameEn, MAX_CITY_NAME_BYTES)
        writer.writeString(city.displayNameRu, MAX_CITY_NAME_BYTES)
        writer.writeInt(city.sortOrder)
    }

    private fun readWorldClock(reader: BoundedBinaryReader): WorldClockEntity {
        val id = reader.readLong()
        require(id >= 0L) { "World clock id must be non-negative" }
        val zoneId = reader.readString(MAX_ZONE_ID_BYTES)
        require(zoneId.isNotBlank()) { "World clock zoneId must not be blank" }
        val displayNameEn = reader.readString(MAX_CITY_NAME_BYTES)
        val displayNameRu = reader.readString(MAX_CITY_NAME_BYTES)
        val sortOrder = reader.readInt()
        require(sortOrder >= 0) { "World clock sortOrder must be non-negative" }

        return WorldClockEntity(
            id = id,
            zoneId = zoneId,
            displayNameEn = displayNameEn,
            displayNameRu = displayNameRu,
            sortOrder = sortOrder
        )
    }

    private fun writeTimerPreset(writer: BoundedBinaryWriter, preset: TimerPresetEntity) {
        validateTimerPreset(preset)
        writer.writeLong(preset.id)
        writer.writeString(preset.label, MAX_LABEL_BYTES)
        writer.writeLong(preset.durationSeconds)
    }

    private fun readTimerPreset(reader: BoundedBinaryReader): TimerPresetEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Timer preset id must be non-negative" }
        val label = reader.readString(MAX_LABEL_BYTES)
        val durationSeconds = reader.readLong()
        require(durationSeconds > 0L) { "Timer preset durationSeconds must be positive" }

        return TimerPresetEntity(
            id = id,
            label = label,
            durationSeconds = durationSeconds
        )
    }

    private fun validateAlarm(alarm: AlarmEntity) {
        require(alarm.id >= 0L) { "Alarm id must be non-negative" }
        require(alarm.uid.isNotBlank()) { "Alarm uid must not be blank" }
        require(alarm.hour in 0..23) { "Alarm hour out of range: ${alarm.hour}" }
        require(alarm.minute in 0..59) { "Alarm minute out of range: ${alarm.minute}" }
        require(alarm.repeatDaysMask in 0..ALL_DAYS_MASK) {
            "Invalid repeatDaysMask: ${alarm.repeatDaysMask}"
        }
        require(alarm.gradualVolumeSeconds in 0..MAX_GRADUAL_VOLUME_SECONDS) {
            "Invalid gradualVolumeSeconds: ${alarm.gradualVolumeSeconds}"
        }
        require(alarm.snoozeMinutes in 1..MAX_SNOOZE_MINUTES) {
            "Invalid snoozeMinutes: ${alarm.snoozeMinutes}"
        }
        require(alarm.dismissMode in VALID_DISMISS_MODES) {
            "Invalid dismissMode: ${alarm.dismissMode}"
        }
        require(alarm.skipNextTriggerEpochMillis == null || alarm.skipNextTriggerEpochMillis >= 0L) {
            "Alarm skipNextTriggerEpochMillis must be non-negative"
        }
        require(alarm.updatedAtMillis >= 0L) { "Alarm updatedAtMillis must be non-negative" }
        val ringtoneUri = alarm.ringtoneUri
        if (ringtoneUri != null) {
            require(ringtoneUri.toByteArray(StandardCharsets.UTF_8).size <= MAX_RINGTONE_URI_BYTES) {
                "Alarm ringtoneUri exceeds maximum allowed size"
            }
            require(ringtoneUri.none { it.isISOControl() }) {
                "Alarm ringtoneUri contains disallowed control characters"
            }
        }
    }

    private fun writeExtensions(
        writer: BoundedBinaryWriter,
        sortedAlarms: List<AlarmEntity>,
        sortedPresets: List<TimerPresetEntity>
    ) {
        val ringtoneEntries = ArrayList<Pair<Int, String>>()
        for (index in sortedAlarms.indices) {
            val uri = sortedAlarms[index].ringtoneUri ?: continue
            ringtoneEntries.add(index to uri)
        }
        val presetUidEntries = ArrayList<Pair<Int, String>>()
        for (index in sortedPresets.indices) {
            val uid = sortedPresets[index].uid
            if (uid.isNotBlank()) {
                presetUidEntries.add(index to uid)
            }
        }

        writer.writeRawBytes(EXT1_MAGIC_BYTES)
        writer.writeInt(ringtoneEntries.size)
        for ((index, uri) in ringtoneEntries) {
            writer.writeInt(index)
            writer.writeString(uri, MAX_RINGTONE_URI_BYTES)
        }
        writer.writeInt(presetUidEntries.size)
        for ((index, uid) in presetUidEntries) {
            writer.writeInt(index)
            writer.writeString(uid, MAX_UID_BYTES)
        }
    }

    private fun readExtensions(
        reader: BoundedBinaryReader,
        alarms: MutableList<AlarmEntity>,
        timerPresets: MutableList<TimerPresetEntity>
    ) {
        require(reader.remaining() >= EXT1_MAGIC_BYTES.size) {
            "Unexpected trailing bytes in clock snapshot"
        }
        val extMagic = reader.readRawBytes(EXT1_MAGIC_BYTES.size)
        require(extMagic.contentEquals(EXT1_MAGIC_BYTES)) {
            "Unexpected trailing bytes in clock snapshot"
        }

        val ringtoneCount = reader.readInt()
        require(ringtoneCount in 0..alarms.size) {
            "Invalid alarm ringtone extension count: $ringtoneCount"
        }
        var lastAlarmIndex = -1
        repeat(ringtoneCount) {
            val alarmIndex = reader.readInt()
            require(alarmIndex > lastAlarmIndex && alarmIndex < alarms.size) {
                "Invalid alarm index in extension section"
            }
            val uri = reader.readString(MAX_RINGTONE_URI_BYTES)
            require(uri.none { it.isISOControl() }) {
                "Alarm ringtoneUri contains disallowed control characters"
            }
            alarms[alarmIndex] = alarms[alarmIndex].copy(ringtoneUri = uri)
            lastAlarmIndex = alarmIndex
        }

        val presetUidCount = reader.readInt()
        require(presetUidCount in 0..timerPresets.size) {
            "Invalid timer preset uid extension count: $presetUidCount"
        }
        var lastPresetIndex = -1
        repeat(presetUidCount) {
            val presetIndex = reader.readInt()
            require(presetIndex > lastPresetIndex && presetIndex < timerPresets.size) {
                "Invalid timer preset index in extension section"
            }
            val uid = reader.readString(MAX_UID_BYTES)
            require(uid.isNotBlank()) { "Timer preset uid must not be blank" }
            timerPresets[presetIndex] = timerPresets[presetIndex].copy(uid = uid)
            lastPresetIndex = presetIndex
        }
    }

    private fun validateWorldClock(city: WorldClockEntity) {
        require(city.id >= 0L) { "World clock id must be non-negative" }
        require(city.zoneId.isNotBlank()) { "World clock zoneId must not be blank" }
        require(city.sortOrder >= 0) { "World clock sortOrder must be non-negative" }
    }

    private fun validateTimerPreset(preset: TimerPresetEntity) {
        require(preset.id >= 0L) { "Timer preset id must be non-negative" }
        require(preset.durationSeconds > 0L) { "Timer preset durationSeconds must be positive" }
    }

    private fun optionalField(value: String?, hlc: String): SyncFieldValue =
        if (value == null) {
            SyncFieldValue(value = "", hlc = hlc, deleted = true)
        } else {
            SyncFieldValue(value = value, hlc = hlc, deleted = false)
        }

    private fun SyncEntity.readField(key: String): String? =
        fields[key]?.takeUnless { it.deleted }?.value

    private fun decodeAlarmEntity(entity: SyncEntity): AlarmEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val uid = entity.readField("uid")?.takeIf { it.isNotBlank() } ?: return null
        val hour = entity.readField("hour")?.toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val minute = entity.readField("minute")?.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        val repeatDaysMask = entity.readField("repeatDaysMask")?.toIntOrNull()
            ?.takeIf { it in 0..ALL_DAYS_MASK } ?: 0
        val gradualVolumeSeconds = entity.readField("gradualVolumeSeconds")?.toIntOrNull()
            ?.takeIf { it in 0..MAX_GRADUAL_VOLUME_SECONDS } ?: 30
        val snoozeMinutes = entity.readField("snoozeMinutes")?.toIntOrNull()
            ?.takeIf { it in 1..MAX_SNOOZE_MINUTES } ?: 10
        val dismissMode = entity.readField("dismissMode")
            ?.takeIf { it in VALID_DISMISS_MODES } ?: DismissMode.NONE.name
        val skipNext = entity.readField("skipNextTriggerEpochMillis")?.toLongOrNull()
        if (skipNext != null && skipNext < 0L) return null
        val updatedAtMillis = entity.readField("updatedAtMillis")?.toLongOrNull() ?: 0L
        if (updatedAtMillis < 0L) return null
        val ringtoneUri = entity.readField("ringtoneUri")?.takeIf { candidate ->
            candidate.toByteArray(StandardCharsets.UTF_8).size <= MAX_RINGTONE_URI_BYTES &&
                candidate.none { it.isISOControl() }
        }

        return AlarmEntity(
            id = id,
            uid = uid,
            hour = hour,
            minute = minute,
            label = entity.readField("label").orEmpty(),
            repeatDaysMask = repeatDaysMask,
            isEnabled = entity.readField("isEnabled")?.toBooleanStrictOrNull() ?: true,
            vibrate = entity.readField("vibrate")?.toBooleanStrictOrNull() ?: true,
            gradualVolumeSeconds = gradualVolumeSeconds,
            snoozeMinutes = snoozeMinutes,
            dismissMode = dismissMode,
            skipNextTriggerEpochMillis = skipNext,
            updatedAtMillis = updatedAtMillis,
            ringtoneUri = ringtoneUri
        )
    }

    private fun decodeWorldClockEntity(entity: SyncEntity): WorldClockEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val zoneId = entity.readField("zoneId")?.takeIf { it.isNotBlank() } ?: return null
        val displayNameEn = entity.readField("displayNameEn") ?: return null
        val displayNameRu = entity.readField("displayNameRu") ?: displayNameEn
        val sortOrder = entity.readField("sortOrder")?.toIntOrNull()?.takeIf { it >= 0 } ?: 0

        return WorldClockEntity(
            id = id,
            zoneId = zoneId,
            displayNameEn = displayNameEn,
            displayNameRu = displayNameRu,
            sortOrder = sortOrder
        )
    }

    private fun decodeTimerPresetEntity(entity: SyncEntity): TimerPresetEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val label = entity.readField("label") ?: return null
        val durationSeconds = entity.readField("durationSeconds")?.toLongOrNull()
            ?.takeIf { it > 0L } ?: return null
        val uid = entity.readField("uid")?.trim().orEmpty()

        return TimerPresetEntity(
            id = id,
            label = label,
            durationSeconds = durationSeconds,
            uid = uid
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

        fun writeNullableLong(value: Long?) {
            if (value == null) {
                writeBoolean(false)
            } else {
                writeBoolean(true)
                writeLong(value)
            }
        }

        fun toByteArray(): ByteArray = output.toByteArray()

        private fun ensureCapacity(additionalBytes: Int) {
            require(additionalBytes >= 0 && additionalBytes <= maxBytes - output.size()) {
                "Clock snapshot exceeds maximum allowed size of $maxBytes bytes"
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
            require(length >= 0 && length <= remaining()) { "Clock snapshot is truncated" }
            val slice = input.copyOfRange(pos, pos + length)
            pos += length
            return slice
        }

        fun readByte(): Byte {
            require(remaining() >= 1) { "Clock snapshot is truncated" }
            return input[pos++]
        }

        fun readBoolean(): Boolean = when (readByte()) {
            FLAG_FALSE -> false
            FLAG_TRUE -> true
            else -> throw IllegalArgumentException("Invalid boolean flag in clock snapshot")
        }

        fun readInt(): Int {
            require(remaining() >= Int.SIZE_BYTES) { "Clock snapshot is truncated" }
            val value = ((input[pos].toInt() and 0xFF) shl 24) or
                ((input[pos + 1].toInt() and 0xFF) shl 16) or
                ((input[pos + 2].toInt() and 0xFF) shl 8) or
                (input[pos + 3].toInt() and 0xFF)
            pos += Int.SIZE_BYTES
            return value
        }

        fun readLong(): Long {
            require(remaining() >= Long.SIZE_BYTES) { "Clock snapshot is truncated" }
            var value = 0L
            for (i in 0 until Long.SIZE_BYTES) {
                value = (value shl 8) or (input[pos + i].toLong() and 0xFFL)
            }
            pos += Long.SIZE_BYTES
            return value
        }

        fun readString(maxFieldBytes: Int): String {
            val length = readInt()
            require(length in 0..maxFieldBytes) { "Invalid field length in clock snapshot: $length" }
            require(length <= remaining()) { "Clock snapshot is truncated" }
            val decoded = try {
                utf8Decoder.reset()
                utf8Decoder.decode(ByteBuffer.wrap(input, pos, length)).toString()
            } catch (error: CharacterCodingException) {
                throw IllegalArgumentException("Invalid UTF-8 sequence in clock snapshot", error)
            }
            pos += length
            return decoded
        }

        fun readNullableLong(): Long? =
            if (readBoolean()) readLong() else null
    }
}

/**
 * Coordinates local `PHAR02` encrypted vault export/import, SAF folder bridge sync,
 * provider-agnostic [SyncEngine] sync, network audit log access, and [SyncSetupUiState]
 * assembly for PharosClock.
 *
 * Offline builds (`BuildConfig.FLAVOR == "offline"`) never expose or invoke network
 * sync providers; only local encrypted archives and user-selected SAF folders are allowed.
 */
class ClockSyncController(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockDatabaseProvider: () -> PharosClockDatabase = {
        PharosClockDatabase.getInstance(context.applicationContext)
    },
    private val syncDatabaseProvider: () -> SyncDatabase = {
        SyncDatabase.getInstance(context.applicationContext)
    },
    private val hlcStore: HlcStore = SharedPrefsHlcStore(context.applicationContext)
) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isOfflineFlavor(): Boolean = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val isGoogleDriveOAuthConfigured: Boolean
        get() = !isOfflineFlavor() && BuildConfig.PHAROS_GDRIVE_CLIENT_ID.isNotBlank()

    val isYandexDiskOAuthConfigured: Boolean
        get() = !isOfflineFlavor() && BuildConfig.PHAROS_YANDEX_CLIENT_ID.isNotBlank()

    fun exportEncryptedBytes(snapshot: ClockSyncSnapshot, passphrase: CharArray): ByteArray {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            plainBytes = ClockSyncCodec.encode(snapshot)
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun importEncryptedBytes(bytes: ByteArray, passphrase: CharArray): ClockSyncSnapshot {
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
            ClockSyncCodec.decode(plainBytes)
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
            val snapshot = loadLocalSnapshot()
            plainBytes = ClockSyncCodec.encode(snapshot)
            encryptedBytes = PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
            plainBytes.fill(0)
            outputStream.write(encryptedBytes)
            outputStream.flush()
            Result.success(snapshot.totalItemCount)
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
            val snapshot = decryptVaultStream(inputStream, passphraseCopy)
            val restoredCount = restoreSnapshot(snapshot)
            runCatchingCancellable { AlarmScheduler.rescheduleAllEnabled(appContext) }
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

    suspend fun exportToSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        var encryptedBytes = ByteArray(0)
        try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val snapshot = loadLocalSnapshot()
            plainBytes = ClockSyncCodec.encode(snapshot)
            encryptedBytes = PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
            plainBytes.fill(0)

            val outputStream = SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri)
            outputStream.use { stream ->
                stream.write(encryptedBytes)
                stream.flush()
            }
            Result.success(snapshot.totalItemCount)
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

    suspend fun syncSnapshot(
        remoteStorage: SyncRemoteStorage,
        passphrase: CharArray
    ): Pair<SyncResult, ClockSyncSnapshot> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var localSnapshot = ClockSyncSnapshot()
        try {
            localSnapshot = loadLocalSnapshot()
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped(
                    localizedPassphraseRequired()
                ) to localSnapshot
            }

            val deviceId = getOrCreateDeviceId()
            val clock = HybridLogicalClock(deviceId)
            runCatchingCancellable { hlcStore.load(APP_ID) }.getOrNull()?.let { persisted ->
                clock.seed(persisted)
            }
            val localEntities = ClockSyncCodec.toSyncEntities(localSnapshot, clock)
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
                    val deletedAlarmUids = ClockSyncCodec.extractDeletedAlarmUids(mergedEntities)
                    val deletedWorldClockZoneIds =
                        ClockSyncCodec.extractDeletedWorldClockZoneIds(mergedEntities)
                    val deletedTimerPresetUids =
                        ClockSyncCodec.extractDeletedTimerPresetUids(mergedEntities)
                    val deletedTimerPresetSignatures =
                        ClockSyncCodec.extractDeletedTimerPresetSignatures(mergedEntities)
                    val mergedSnapshot = ClockSyncCodec.fromSyncEntities(mergedEntities)
                    restoreSnapshot(
                        snapshot = mergedSnapshot,
                        deletedAlarmUids = deletedAlarmUids,
                        deletedWorldClockZoneIds = deletedWorldClockZoneIds,
                        deletedTimerPresetUids = deletedTimerPresetUids,
                        deletedTimerPresetSignatures = deletedTimerPresetSignatures
                    )
                    runCatchingCancellable { AlarmScheduler.rescheduleAllEnabled(appContext) }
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
                    rawResult to mergedSnapshot
                }

                is SyncResult.Failure -> mapSyncFailure(rawResult) to localSnapshot
                is SyncResult.Skipped -> mapSyncSkipped(rawResult) to localSnapshot
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = localizedFolderRevokedError(),
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to localSnapshot
        } catch (_: Exception) {
            SyncResult.Failure(
                message = localizedDefaultSyncFailure(),
                reason = SyncFailureReason.UNKNOWN
            ) to localSnapshot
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
            val (result, merged) = syncSnapshot(remoteStorage, passphraseCopy)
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
            val (result, merged) = syncSnapshot(bridge, passphraseCopy)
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

    private suspend fun loadLocalSnapshot(): ClockSyncSnapshot {
        val dao = clockDao()
        return ClockSyncSnapshot(
            alarms = dao.getAlarms(),
            worldClocks = dao.getWorldClocks(),
            timerPresets = dao.getTimerPresets()
        )
    }

    private suspend fun restoreSnapshot(
        snapshot: ClockSyncSnapshot,
        deletedAlarmUids: Set<String> = emptySet(),
        deletedWorldClockZoneIds: Set<String> = emptySet(),
        deletedTimerPresetUids: Set<String> = emptySet(),
        deletedTimerPresetSignatures: Set<Pair<Long, String>> = emptySet()
    ): Int {
        val db = clockDatabaseProvider()
        val dao = db.clockDao()
        return db.withTransaction {
            var importedCount = 0

            val existingAlarmsByUid = HashMap<String, AlarmEntity>()
            for (localAlarm in dao.getAlarms()) {
                val current = existingAlarmsByUid[localAlarm.uid]
                if (current == null || localAlarm.id < current.id) {
                    existingAlarmsByUid[localAlarm.uid] = localAlarm
                }
            }

            if (deletedAlarmUids.isNotEmpty()) {
                for (deletedUid in deletedAlarmUids) {
                    val localToDelete = existingAlarmsByUid.remove(deletedUid) ?: continue
                    dao.deleteAlarmById(localToDelete.id)
                }
            }

            val activeIncomingAlarms = snapshot.alarms.filter {
                it.uid.isNotBlank() && it.uid !in deletedAlarmUids
            }
            for (alarm in activeIncomingAlarms) {
                val existing = existingAlarmsByUid[alarm.uid]
                if (existing != null) {
                    if (existing.updatedAtMillis > alarm.updatedAtMillis) {
                        continue
                    }
                    val updated = alarm.copy(id = existing.id)
                    if (updated != existing) {
                        dao.updateAlarm(updated)
                    }
                    existingAlarmsByUid[alarm.uid] = updated
                } else {
                    val toInsert = alarm.copy(id = 0L)
                    val insertedId = dao.upsertAlarm(toInsert)
                    existingAlarmsByUid[alarm.uid] = toInsert.copy(id = insertedId)
                }
                importedCount++
            }

            val existingClocksByZone = HashMap<String, WorldClockEntity>()
            for (localClock in dao.getWorldClocks()) {
                val key = normalizeZoneKey(localClock.zoneId)
                val current = existingClocksByZone[key]
                if (current == null || localClock.id < current.id) {
                    existingClocksByZone[key] = localClock
                }
            }

            if (deletedWorldClockZoneIds.isNotEmpty()) {
                for (deletedZone in deletedWorldClockZoneIds) {
                    val localToDelete = existingClocksByZone.remove(deletedZone) ?: continue
                    dao.deleteWorldClockById(localToDelete.id)
                }
            }

            val activeIncomingClocks = snapshot.worldClocks.filter {
                val trimmed = it.zoneId.trim()
                trimmed.isNotEmpty() && normalizeZoneKey(trimmed) !in deletedWorldClockZoneIds
            }
            for (city in activeIncomingClocks) {
                val key = normalizeZoneKey(city.zoneId)
                val existing = existingClocksByZone[key]
                if (existing != null) {
                    val updated = city.copy(id = existing.id, zoneId = existing.zoneId)
                    if (updated != existing) {
                        dao.updateWorldClock(updated)
                    }
                    existingClocksByZone[key] = updated
                } else {
                    val toInsert = city.copy(id = 0L, zoneId = city.zoneId.trim())
                    val insertedId = dao.upsertWorldClock(toInsert)
                    existingClocksByZone[key] = toInsert.copy(id = insertedId)
                }
                importedCount++
            }

            val existingPresets = dao.getTimerPresets().toMutableList()
            if (deletedTimerPresetUids.isNotEmpty() || deletedTimerPresetSignatures.isNotEmpty()) {
                val iterator = existingPresets.iterator()
                while (iterator.hasNext()) {
                    val localPreset = iterator.next()
                    val localUid = localPreset.uid.trim()
                    val signature = localPreset.durationSeconds to normalizeLabelKey(localPreset.label)
                    val isTombstoned = (localUid.isNotEmpty() && localUid in deletedTimerPresetUids) ||
                        signature in deletedTimerPresetSignatures
                    if (isTombstoned) {
                        dao.deleteTimerPresetById(localPreset.id)
                        iterator.remove()
                    }
                }
            }

            val activeIncomingPresets = snapshot.timerPresets.filter { preset ->
                val incomingUid = preset.uid.trim()
                val signature = preset.durationSeconds to normalizeLabelKey(preset.label)
                (incomingUid.isEmpty() || incomingUid !in deletedTimerPresetUids) &&
                    signature !in deletedTimerPresetSignatures
            }
            val claimedLocalPresetIds = HashSet<Long>(existingPresets.size)
            val usedPresetUids = existingPresets.mapNotNullTo(HashSet()) { preset ->
                preset.uid.trim().takeIf { it.isNotEmpty() }
            }

            for (preset in activeIncomingPresets) {
                val incomingUid = preset.uid.trim()
                val normalizedLabel = preset.label.trim()
                val matchedLocal = if (incomingUid.isNotEmpty()) {
                    existingPresets.firstOrNull { candidate ->
                        candidate.id !in claimedLocalPresetIds &&
                            candidate.uid.trim() == incomingUid
                    }
                } else {
                    null
                } ?: existingPresets.firstOrNull { candidate ->
                    candidate.id !in claimedLocalPresetIds &&
                        candidate.durationSeconds == preset.durationSeconds &&
                        candidate.label.trim().equals(normalizedLabel, ignoreCase = true)
                }

                val savedId = if (matchedLocal != null) {
                    val resolvedUid = matchedLocal.uid.trim().ifEmpty {
                        allocateUniquePresetUid(incomingUid, usedPresetUids)
                    }
                    val updatedPreset = preset.copy(
                        id = matchedLocal.id,
                        uid = resolvedUid
                    )
                    if (updatedPreset != matchedLocal) {
                        dao.updateTimerPreset(updatedPreset)
                    }
                    val idx = existingPresets.indexOfFirst { it.id == matchedLocal.id }
                    if (idx >= 0) existingPresets[idx] = updatedPreset
                    usedPresetUids.add(resolvedUid)
                    matchedLocal.id
                } else {
                    val uniqueUid = allocateUniquePresetUid(incomingUid, usedPresetUids)
                    val toInsert = preset.copy(
                        id = 0L,
                        uid = uniqueUid
                    )
                    val insertedId = dao.upsertTimerPreset(toInsert)
                    usedPresetUids.add(uniqueUid)
                    existingPresets.add(toInsert.copy(id = insertedId))
                    insertedId
                }

                claimedLocalPresetIds.add(savedId)
                importedCount++
            }

            importedCount
        }
    }

    private fun decryptVaultStream(
        inputStream: InputStream,
        passphrase: CharArray
    ): ClockSyncSnapshot {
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
        val plainOutput = BoundedByteArrayOutputStream(ClockSyncCodec.MAX_PAYLOAD_BYTES)
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            PharosVaultStream.decryptStream(
                input = combinedInput,
                output = plainOutput,
                password = passphraseCopy,
                maxPlaintextBytes = ClockSyncCodec.MAX_PAYLOAD_BYTES.toLong()
            )
            plainBytes = plainOutput.toByteArray()
            ClockSyncCodec.decode(plainBytes)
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

    private fun mapSyncFailure(failure: SyncResult.Failure): SyncResult.Failure {
        val message = when (failure.reason) {
            SyncFailureReason.AUTH_FAILED -> localized(
                "Неверная парольная фраза. Попробуйте снова.",
                "Incorrect sync passphrase. Please try again."
            )
            SyncFailureReason.CORRUPT_SNAPSHOT -> localized(
                "Файл резервной копии повреждён или нечитаем.",
                "The backup file could not be read or appears damaged."
            )
            SyncFailureReason.APP_MISMATCH -> localized(
                "Эта резервная копия создана другим приложением.",
                "This backup belongs to a different app."
            )
            SyncFailureReason.UPLOAD_FAILED -> localized(
                "Не удалось сохранить резервную копию в папку синхронизации.",
                "Couldn't save your encrypted backup to the sync folder."
            )
            SyncFailureReason.REAUTH_REQUIRED -> localized(
                "Войдите снова, чтобы продолжить синхронизацию.",
                "Sign in again to continue syncing."
            )
            SyncFailureReason.NETWORK_ERROR -> localized(
                "Не удалось связаться с сервисом синхронизации. Проверьте подключение и попробуйте снова.",
                "Couldn't reach the sync service. Check your connection and try again."
            )
            SyncFailureReason.STORAGE_ERROR -> localizedStorageError()
            SyncFailureReason.UNKNOWN -> localizedDefaultSyncFailure()
        }
        return failure.copy(message = message)
    }

    private fun mapSyncSkipped(skipped: SyncResult.Skipped): SyncResult.Skipped {
        val raw = skipped.reason.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val message = when {
            raw in knownSafeVaultMessages(isRussianLocale()) -> raw
            "passphrase" in lower -> localizedPassphraseRequired()
            "folder" in lower && "not selected" in lower -> localizedFolderNotSelected()
            else -> localized(
                "Синхронизация пропущена",
                "Sync skipped"
            )
        }
        return if (message == skipped.reason) skipped else skipped.copy(reason = message)
    }

    private fun localizeVaultError(error: Exception, isExport: Boolean): Exception {
        val isRussian = isRussianLocale()
        val raw = error.message?.trim().orEmpty()
        if (raw.isNotEmpty() &&
            raw in knownSafeVaultMessages(isRussian) &&
            (error is DecryptionAuthException || error is IllegalArgumentException || error is IOException)
        ) {
            return when (error) {
                is DecryptionAuthException -> DecryptionAuthException(raw)
                is IllegalArgumentException -> IllegalArgumentException(raw)
                else -> IOException(raw)
            }
        }
        return when {
            error is DecryptionAuthException -> DecryptionAuthException(
                localized(
                    isRussian,
                    "Не удалось открыть резервную копию. Проверьте парольную фразу и файл.",
                    "Couldn't open the backup. Check your passphrase and file."
                )
            )
            error is SecurityException -> IOException(localizedFolderRevokedError(isRussian))
            isExport -> IOException(
                localized(
                    isRussian,
                    "Не удалось сохранить резервную копию.",
                    "Couldn't save the backup file."
                )
            )
            else -> IOException(
                localized(
                    isRussian,
                    "Не удалось восстановить данные из резервной копии.",
                    "Couldn't restore data from the backup file."
                )
            )
        }
    }

    private fun knownSafeVaultMessages(isRussian: Boolean): Set<String> = setOf(
        localizedPassphraseRequired(isRussian),
        localizedEmptyBackupError(isRussian),
        localizedSizeExceededError(isRussian),
        localizedUnsupportedFormatError(isRussian),
        localizedIncompleteBackupError(isRussian),
        localizedUnableToOpenFileError(isRussian)
    )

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

    private fun allocateUniquePresetUid(
        preferredUid: String,
        usedUids: MutableSet<String>
    ): String {
        val trimmed = preferredUid.trim()
        if (trimmed.isNotEmpty() && trimmed !in usedUids) {
            return trimmed
        }
        var candidate: String
        do {
            candidate = "tp-${UUID.randomUUID()}@pharos.local"
        } while (candidate in usedUids)
        return candidate
    }

    private fun normalizeZoneKey(zoneId: String): String =
        zoneId.trim().lowercase(Locale.ROOT)

    private fun normalizeLabelKey(label: String): String =
        label.trim().lowercase(Locale.ROOT)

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

    private fun localizedPassphraseRequired(isRussian: Boolean = isRussianLocale()): String = localized(
        isRussian,
        "Для синхронизации нужна парольная фраза",
        "Sync passphrase is required"
    )

    private fun localizedFolderNotSelected(isRussian: Boolean = isRussianLocale()): String = localized(
        isRussian,
        "Папка синхронизации не выбрана",
        "Sync folder is not selected"
    )

    private fun localizedStorageError(isRussian: Boolean = isRussianLocale()): String = localized(
        isRussian,
        "Нет доступа к папке. Выберите папку синхронизации снова.",
        "Folder access is missing. Choose the sync folder again."
    )

    private fun localizedFolderRevokedError(isRussian: Boolean = isRussianLocale()): String = localized(
        isRussian,
        "Доступ к папке отозван. Выберите папку синхронизации снова.",
        "Folder access was removed. Choose the sync folder again."
    )

    private fun localizedDefaultSyncFailure(isRussian: Boolean = isRussianLocale()): String = localized(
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

    private fun parseAllowedProvider(raw: String): SyncProviderType? {
        val parsed = SyncProviderType.entries.firstOrNull { it.name == raw } ?: return null
        if (parsed == SyncProviderType.SYSTEM_LOCAL) return null
        if (isOfflineFlavor() && parsed != SyncProviderType.PROTON_DRIVE_BRIDGE) return null
        return parsed
    }

    private fun clockDao(): PharosClockDao = clockDatabaseProvider().clockDao()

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
                throw IOException(
                    if (Locale.getDefault().language == "ru") {
                        "Размер резервной копии превышает допустимый предел"
                    } else {
                        "Backup file exceeds maximum allowed size"
                    }
                )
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
                throw IOException(
                    if (Locale.getDefault().language == "ru") {
                        "Размер резервной копии превышает допустимый предел"
                    } else {
                        "Backup file exceeds maximum allowed size"
                    }
                )
            }
        }
    }

    companion object {
        const val APP_ID: String = "clock"
        const val MIN_PASSPHRASE_LENGTH: Int = 8
        const val DEFAULT_AUDIT_LIMIT: Int = 200
        const val MAX_AUDIT_LIMIT: Int = 500
        const val MAX_VAULT_BYTES: Long = 16L * 1024L * 1024L

        private const val FLAVOR_OFFLINE: String = "offline"
        private const val DEFAULT_INTERVAL_MINUTES: Int = 60
        private val PHAR02_MAGIC: ByteArray = "PHAR02".toByteArray(Charsets.US_ASCII)

        private const val PREFS_NAME: String = "pharos_clock_sync_prefs"
        private const val KEY_PROVIDER_TYPE: String = "provider_type"
        private const val KEY_SAF_FOLDER_URI: String = "saf_folder_uri"
        private const val KEY_WIFI_ONLY: String = "wifi_only"
        private const val KEY_CHARGING_ONLY: String = "charging_only"
        private const val KEY_LAST_SYNC_MILLIS: String = "last_sync_millis"
        private const val KEY_LAST_SNAPSHOT_HASH: String = "last_snapshot_hash"
        private const val KEY_DEVICE_ID: String = "device_id"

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
