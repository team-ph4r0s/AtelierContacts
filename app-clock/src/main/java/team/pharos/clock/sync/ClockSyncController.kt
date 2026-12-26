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
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState
import team.pharos.sync.SyncStatus
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.engine.SyncRemoteStorage
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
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
    private const val MAX_ZONE_ID_BYTES: Int = 256
    private const val MAX_CITY_NAME_BYTES: Int = 1_024
    private const val MAX_SNOOZE_MINUTES: Int = 120
    private const val MAX_GRADUAL_VOLUME_SECONDS: Int = 600

    private const val ENTITY_TYPE_ALARM: String = "alarm"
    private const val ENTITY_TYPE_WORLD_CLOCK: String = "world_clock"
    private const val ENTITY_TYPE_TIMER_PRESET: String = "timer_preset"

    private val MAGIC_BYTES: ByteArray = MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII)
    private val VALID_DISMISS_MODES: Set<String> = DismissMode.entries.mapTo(HashSet()) { it.name }

    private val ALARM_COMPARATOR: Comparator<AlarmEntity> = compareBy(
        { it.uid },
        { it.id },
        { it.hour },
        { it.minute },
        { it.label },
        { it.repeatDaysMask },
        { it.updatedAtMillis }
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
        { it.label }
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
                        "updatedAtMillis" to SyncFieldValue(alarm.updatedAtMillis.toString(), hlc)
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
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_TIMER_PRESET:${preset.id}",
                    entityType = ENTITY_TYPE_TIMER_PRESET,
                    fields = mapOf(
                        "id" to SyncFieldValue(preset.id.toString(), hlc),
                        "label" to SyncFieldValue(preset.label, hlc),
                        "durationSeconds" to SyncFieldValue(preset.durationSeconds.toString(), hlc)
                    ),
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
            updatedAtMillis = updatedAtMillis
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

        return TimerPresetEntity(
            id = id,
            label = label,
            durationSeconds = durationSeconds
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
    }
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
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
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
            require(bytes.isNotEmpty()) { "Encrypted vault is empty" }
            require(bytes.size.toLong() <= MAX_VAULT_BYTES) {
                "Encrypted vault exceeds maximum allowed size"
            }
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            if (!hasPhar02Header(bytes)) {
                throw DecryptionAuthException("Unsupported vault format")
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
        try {
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            val snapshot = loadLocalSnapshot()
            plainBytes = ClockSyncCodec.encode(snapshot)
            PharosVaultStream.encryptStream(
                input = ByteArrayInputStream(plainBytes),
                output = outputStream,
                password = passphraseCopy
            )
            Result.success(snapshot.totalItemCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            plainBytes.fill(0)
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
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            val snapshot = decryptVaultStream(inputStream, passphraseCopy)
            val restoredCount = restoreSnapshot(snapshot)
            AlarmScheduler.rescheduleAllEnabled(appContext)
            Result.success(restoredCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun exportToSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            val resolver = appContext.contentResolver
            val outputStream = try {
                resolver.openOutputStream(uri, "wt")
            } catch (_: IllegalArgumentException) {
                resolver.openOutputStream(uri, "w")
            } catch (_: UnsupportedOperationException) {
                resolver.openOutputStream(uri, "w")
            } ?: return@withContext Result.failure(IOException("Unable to open destination file"))

            outputStream.use { stream ->
                exportEncryptedVault(passphraseCopy, stream)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importFromSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            val resolver = appContext.contentResolver
            val inputStream = resolver.openInputStream(uri)
                ?: return@withContext Result.failure(IOException("Unable to open selected file"))

            inputStream.use { stream ->
                importEncryptedVault(passphraseCopy, stream)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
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
                return@withContext SyncResult.Skipped("Sync passphrase is required") to localSnapshot
            }

            val deviceId = getOrCreateDeviceId()
            val clock = HybridLogicalClock(deviceId)
            val localEntities = ClockSyncCodec.toSyncEntities(localSnapshot, clock)
            val engine = SyncEngine(
                appId = APP_ID,
                deviceId = deviceId,
                clock = clock
            )

            val (result, mergedEntities) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = remoteStorage,
                passphraseProvider = { passphraseCopy.copyOf() }
            )

            val mergedSnapshot = ClockSyncCodec.fromSyncEntities(mergedEntities)
            if (result is SyncResult.Success) {
                restoreSnapshot(mergedSnapshot)
                AlarmScheduler.rescheduleAllEnabled(appContext)
                saveLastSyncEpochMillis(System.currentTimeMillis())
            }

            result to mergedSnapshot
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure("Storage access permission was revoked") to localSnapshot
        } catch (_: Exception) {
            SyncResult.Failure("Clock sync failed") to localSnapshot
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
                return@withContext SyncResult.Skipped("Sync passphrase is required") to 0
            }

            val folderUri = getSavedSafFolderUri()
                ?: return@withContext SyncResult.Skipped("Sync folder is not selected") to 0

            if (!ProtonDriveSafBridge.hasPersistedPermission(appContext, folderUri)) {
                return@withContext SyncResult.Failure(
                    message = "Folder access permission is missing. Choose the sync folder again."
                ) to 0
            }

            val bridge = ProtonDriveSafBridge(
                context = appContext,
                treeUri = folderUri,
                ioDispatcher = ioDispatcher
            )
            val (result, merged) = syncSnapshot(bridge, passphraseCopy)
            if (result is SyncResult.Success) {
                persistSafConfigCheckpoint(folderUri = folderUri, lastSyncMillis = getLastSyncEpochMillis())
            }
            result to merged.totalItemCount
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure("Folder access permission was revoked") to 0
        } catch (_: Exception) {
            SyncResult.Failure("Folder sync failed") to 0
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun observeAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): Flow<List<NetworkAuditEntry>> {
        val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
        return syncDao().observeAuditLog(safeLimit).map { rows ->
            rows.map(NetworkAuditLogEntity::toAuditEntry)
        }
    }

    suspend fun loadAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): List<NetworkAuditEntry> =
        withContext(ioDispatcher) {
            val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
            syncDao().getRecentAuditLog(safeLimit).map(NetworkAuditLogEntity::toAuditEntry)
        }

    suspend fun clearAuditLog(): Int = withContext(ioDispatcher) {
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
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveSafFolderUri(uri: Uri?) {
        val previous = getSavedSafFolderUri()
        if (previous != null && previous != uri) {
            runCatching { ProtonDriveSafBridge.releaseFolderPermission(appContext, previous) }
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

        runCatching { ProtonDriveSafBridge.persistFolderPermission(appContext, uri) }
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
        val storedConfig = runCatching { dao.getProviderConfig(APP_ID) }.getOrNull()
        val conflicts = runCatching { dao.countConflicts(APP_ID) }.getOrDefault(0)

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
            SyncProviderType.GOOGLE_DRIVE -> if (isGoogleDriveOAuthConfigured) null else OAUTH_MISSING_LABEL
            SyncProviderType.YANDEX_DISK -> if (isYandexDiskOAuthConfigured) null else OAUTH_MISSING_LABEL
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

    private suspend fun restoreSnapshot(snapshot: ClockSyncSnapshot): Int {
        val db = clockDatabaseProvider()
        val dao = db.clockDao()
        return db.withTransaction {
            var importedCount = 0

            for (alarm in snapshot.alarms) {
                val existing = dao.getAlarmByUid(alarm.uid)
                if (existing != null && existing.updatedAtMillis > alarm.updatedAtMillis) {
                    continue
                }
                val resolvedId = when {
                    existing != null -> existing.id
                    alarm.id > 0L && dao.getAlarmById(alarm.id) == null -> alarm.id
                    else -> 0L
                }
                dao.upsertAlarm(alarm.copy(id = resolvedId))
                importedCount++
            }

            val existingClocksByZone = dao.getWorldClocks().associateByTo(HashMap()) { it.zoneId }
            val occupiedClockIds = existingClocksByZone.values.mapTo(HashSet()) { it.id }
            for (city in snapshot.worldClocks) {
                val existing = existingClocksByZone[city.zoneId]
                val resolvedId = when {
                    existing != null -> existing.id
                    city.id > 0L && city.id !in occupiedClockIds -> city.id
                    else -> 0L
                }
                val savedId = dao.upsertWorldClock(city.copy(id = resolvedId))
                existingClocksByZone[city.zoneId] = city.copy(id = savedId)
                occupiedClockIds.add(savedId)
                importedCount++
            }

            for (preset in snapshot.timerPresets) {
                dao.upsertTimerPreset(preset)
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
            throw DecryptionAuthException("Vault is truncated")
        }
        if (!headerMagic.contentEquals(PHAR02_MAGIC)) {
            throw DecryptionAuthException("Unsupported vault format")
        }

        val combinedInput = SequenceInputStream(
            ByteArrayInputStream(headerMagic),
            BoundedInputStream(inputStream, MAX_VAULT_BYTES - PHAR02_MAGIC.size)
        )
        val plainOutput = BoundedByteArrayOutputStream(ClockSyncCodec.MAX_PAYLOAD_BYTES)
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            PharosVaultStream.decryptStream(combinedInput, plainOutput, passphraseCopy)
            plainBytes = plainOutput.toByteArray()
            ClockSyncCodec.decode(plainBytes)
        } finally {
            plainBytes.fill(0)
            plainOutput.wipe()
            passphraseCopy.fill('\u0000')
        }
    }

    private suspend fun persistSafConfigCheckpoint(folderUri: Uri, lastSyncMillis: Long) {
        runCatching {
            val dao = syncDao()
            val existing = dao.getProviderConfig(APP_ID)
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
                    lastSnapshotHash = getLastSnapshotHash() ?: existing?.lastSnapshotHash
                )
            )
        }
    }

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
                throw IOException("Encrypted vault exceeds maximum allowed size")
            }
        }
    }

    private class BoundedByteArrayOutputStream(private val maxBytes: Int) : ByteArrayOutputStream() {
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
                throw IOException("Decrypted clock snapshot exceeds maximum allowed size")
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
        private const val OAUTH_MISSING_LABEL: String = "OAuth client ID not configured"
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
