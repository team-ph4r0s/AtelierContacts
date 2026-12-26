package team.pharos.calendar.sync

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
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.data.CalendarEventEntity
import team.pharos.calendar.data.DEFAULT_CALENDAR_COLOR_ARGB
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.calendar.data.LocalCalendarEntity
import team.pharos.calendar.data.PharosCalendarDao
import team.pharos.calendar.data.PharosCalendarDatabase
import team.pharos.calendar.reminder.CalendarReminderScheduler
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
 * Immutable snapshot of local calendar storage used by [CalendarSyncCodec] and
 * [CalendarSyncController] for encrypted backups and HLC-based synchronization.
 */
data class CalendarSyncSnapshot(
    val calendars: List<LocalCalendarEntity> = emptyList(),
    val events: List<CalendarEventEntity> = emptyList(),
    val templates: List<EventTemplateEntity> = emptyList()
) {
    val totalItemCount: Int
        get() = calendars.size + events.size + templates.size
}

/**
 * Pure-Kotlin versioned binary codec (`PHCAL1`) for [CalendarSyncSnapshot].
 *
 * Uses strict length-prefixed UTF-8 encoding with zero `org.json` dependency so
 * round-trip and validation tests execute directly on the JVM. Output order is
 * canonicalized deterministically for clean sync diffs.
 */
object CalendarSyncCodec {
    const val MAGIC_TEXT: String = "PHCAL1"
    const val VERSION: Int = 1
    const val MAX_PAYLOAD_BYTES: Int = 8 * 1024 * 1024

    internal const val HEADER_BYTES: Int = 8
    private const val FLAGS_NONE: Byte = 0x00
    private const val FLAG_FALSE: Byte = 0x00
    private const val FLAG_TRUE: Byte = 0x01

    private const val MAX_CALENDARS: Int = 1_000
    private const val MAX_EVENTS: Int = 50_000
    private const val MAX_TEMPLATES: Int = 5_000

    private const val MAX_NAME_BYTES: Int = 4 * 1024
    private const val MAX_TITLE_BYTES: Int = 8 * 1024
    private const val MAX_LOCATION_BYTES: Int = 8 * 1024
    private const val MAX_DESCRIPTION_BYTES: Int = 256 * 1024
    private const val MAX_UID_BYTES: Int = 1024
    private const val MAX_TIMEZONE_BYTES: Int = 256
    private const val MAX_RRULE_BYTES: Int = 2048
    private const val MAX_DATE_LIST_BYTES: Int = 256 * 1024
    private const val MAX_ATTENDEES_BYTES: Int = 128 * 1024
    private const val MAX_LINKED_ID_BYTES: Int = 1024

    private const val ENTITY_TYPE_CALENDAR: String = "calendar"
    private const val ENTITY_TYPE_EVENT: String = "event"
    private const val ENTITY_TYPE_TEMPLATE: String = "template"

    private val MAGIC_BYTES: ByteArray = MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII)

    private val CALENDAR_COMPARATOR: Comparator<LocalCalendarEntity> = compareBy(
        { it.id },
        { it.name },
        { it.colorArgb },
        { it.isVisible },
        { it.isDefault },
        { it.isPrivate }
    )

    private val EVENT_COMPARATOR: Comparator<CalendarEventEntity> = compareBy(
        { it.uid },
        { it.id },
        { it.calendarId },
        { it.startEpochMillis },
        { it.endEpochMillis },
        { it.title },
        { it.updatedAtMillis }
    )

    private val TEMPLATE_COMPARATOR: Comparator<EventTemplateEntity> = compareBy(
        { it.id },
        { it.title },
        { it.calendarId },
        { it.durationMinutes },
        { it.location },
        { it.description },
        { it.reminderMinutes ?: -1 },
        { it.isAllDay }
    )

    fun encode(snapshot: CalendarSyncSnapshot): ByteArray {
        require(snapshot.calendars.size <= MAX_CALENDARS) { "Too many calendars in snapshot" }
        require(snapshot.events.size <= MAX_EVENTS) { "Too many events in snapshot" }
        require(snapshot.templates.size <= MAX_TEMPLATES) { "Too many templates in snapshot" }

        val sortedCalendars = snapshot.calendars.sortedWith(CALENDAR_COMPARATOR)
        val sortedEvents = snapshot.events.sortedWith(EVENT_COMPARATOR)
        val sortedTemplates = snapshot.templates.sortedWith(TEMPLATE_COMPARATOR)

        val estimatedSize = (HEADER_BYTES + 12 +
            sortedCalendars.size * 48 +
            sortedEvents.size * 192 +
            sortedTemplates.size * 96).coerceAtMost(MAX_PAYLOAD_BYTES)
        val writer = BoundedBinaryWriter(estimatedSize, MAX_PAYLOAD_BYTES)

        writer.writeRawBytes(MAGIC_BYTES)
        writer.writeByte(VERSION.toByte())
        writer.writeByte(FLAGS_NONE)

        writer.writeInt(sortedCalendars.size)
        for (calendar in sortedCalendars) {
            writeCalendar(writer, calendar)
        }

        writer.writeInt(sortedEvents.size)
        for (event in sortedEvents) {
            writeEvent(writer, event)
        }

        writer.writeInt(sortedTemplates.size)
        for (template in sortedTemplates) {
            writeTemplate(writer, template)
        }

        return writer.toByteArray()
    }

    fun decode(bytes: ByteArray): CalendarSyncSnapshot {
        require(bytes.size <= MAX_PAYLOAD_BYTES) {
            "Calendar snapshot exceeds maximum allowed size of $MAX_PAYLOAD_BYTES bytes"
        }
        require(bytes.size >= HEADER_BYTES) { "Calendar snapshot is truncated" }

        val reader = BoundedBinaryReader(bytes)
        val magic = reader.readRawBytes(MAGIC_BYTES.size)
        require(magic.contentEquals(MAGIC_BYTES)) { "Invalid calendar snapshot header" }

        val version = reader.readByte().toInt() and 0xFF
        require(version == VERSION) { "Unsupported calendar snapshot version: $version" }

        val flags = reader.readByte()
        require(flags == FLAGS_NONE) { "Unsupported calendar snapshot flags" }

        val calendarCount = reader.readInt()
        require(calendarCount in 0..MAX_CALENDARS) { "Invalid calendar count: $calendarCount" }
        val calendars = ArrayList<LocalCalendarEntity>(calendarCount)
        repeat(calendarCount) {
            calendars.add(readCalendar(reader))
        }

        val eventCount = reader.readInt()
        require(eventCount in 0..MAX_EVENTS) { "Invalid event count: $eventCount" }
        val events = ArrayList<CalendarEventEntity>(eventCount)
        repeat(eventCount) {
            events.add(readEvent(reader))
        }

        val templateCount = reader.readInt()
        require(templateCount in 0..MAX_TEMPLATES) { "Invalid template count: $templateCount" }
        val templates = ArrayList<EventTemplateEntity>(templateCount)
        repeat(templateCount) {
            templates.add(readTemplate(reader))
        }

        require(reader.remaining() == 0) { "Unexpected trailing bytes in calendar snapshot" }

        return CalendarSyncSnapshot(
            calendars = calendars,
            events = events,
            templates = templates
        )
    }

    fun toSyncEntities(
        snapshot: CalendarSyncSnapshot,
        clock: HybridLogicalClock
    ): List<SyncEntity> {
        val sortedCalendars = snapshot.calendars.sortedWith(CALENDAR_COMPARATOR)
        val sortedEvents = snapshot.events.sortedWith(EVENT_COMPARATOR)
        val sortedTemplates = snapshot.templates.sortedWith(TEMPLATE_COMPARATOR)
        val entities = ArrayList<SyncEntity>(
            sortedCalendars.size + sortedEvents.size + sortedTemplates.size
        )

        for (calendar in sortedCalendars) {
            validateCalendar(calendar)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_CALENDAR:${calendar.id}",
                    entityType = ENTITY_TYPE_CALENDAR,
                    fields = mapOf(
                        "id" to SyncFieldValue(calendar.id.toString(), hlc),
                        "name" to SyncFieldValue(calendar.name, hlc),
                        "colorArgb" to SyncFieldValue(calendar.colorArgb.toString(), hlc),
                        "isVisible" to SyncFieldValue(calendar.isVisible.toString(), hlc),
                        "isDefault" to SyncFieldValue(calendar.isDefault.toString(), hlc),
                        "isPrivate" to SyncFieldValue(calendar.isPrivate.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        for (event in sortedEvents) {
            validateEvent(event)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_EVENT:${event.uid}",
                    entityType = ENTITY_TYPE_EVENT,
                    fields = mapOf(
                        "id" to SyncFieldValue(event.id.toString(), hlc),
                        "uid" to SyncFieldValue(event.uid, hlc),
                        "calendarId" to SyncFieldValue(event.calendarId.toString(), hlc),
                        "title" to SyncFieldValue(event.title, hlc),
                        "description" to SyncFieldValue(event.description, hlc),
                        "location" to SyncFieldValue(event.location, hlc),
                        "startEpochMillis" to SyncFieldValue(event.startEpochMillis.toString(), hlc),
                        "endEpochMillis" to SyncFieldValue(event.endEpochMillis.toString(), hlc),
                        "timeZoneId" to SyncFieldValue(event.timeZoneId, hlc),
                        "isAllDay" to SyncFieldValue(event.isAllDay.toString(), hlc),
                        "rrule" to optionalField(event.rrule, hlc),
                        "exdates" to SyncFieldValue(event.exdates, hlc),
                        "rdates" to SyncFieldValue(event.rdates, hlc),
                        "reminderMinutes" to optionalField(event.reminderMinutes?.toString(), hlc),
                        "isTask" to SyncFieldValue(event.isTask.toString(), hlc),
                        "isCompleted" to SyncFieldValue(event.isCompleted.toString(), hlc),
                        "attendees" to SyncFieldValue(event.attendees, hlc),
                        "linkedNoteId" to optionalField(event.linkedNoteId, hlc),
                        "systemEventId" to optionalField(event.systemEventId?.toString(), hlc),
                        "updatedAtMillis" to SyncFieldValue(event.updatedAtMillis.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        for (template in sortedTemplates) {
            validateTemplate(template)
            val hlc = clock.tick().toString()
            entities.add(
                SyncEntity(
                    entityId = "$ENTITY_TYPE_TEMPLATE:${template.id}",
                    entityType = ENTITY_TYPE_TEMPLATE,
                    fields = mapOf(
                        "id" to SyncFieldValue(template.id.toString(), hlc),
                        "title" to SyncFieldValue(template.title, hlc),
                        "durationMinutes" to SyncFieldValue(template.durationMinutes.toString(), hlc),
                        "calendarId" to SyncFieldValue(template.calendarId.toString(), hlc),
                        "location" to SyncFieldValue(template.location, hlc),
                        "description" to SyncFieldValue(template.description, hlc),
                        "reminderMinutes" to optionalField(template.reminderMinutes?.toString(), hlc),
                        "isAllDay" to SyncFieldValue(template.isAllDay.toString(), hlc)
                    ),
                    updatedHlc = hlc
                )
            )
        }

        return entities
    }

    fun fromSyncEntities(entities: List<SyncEntity>): CalendarSyncSnapshot {
        val calendars = ArrayList<LocalCalendarEntity>()
        val events = ArrayList<CalendarEventEntity>()
        val templates = ArrayList<EventTemplateEntity>()

        for (entity in entities) {
            if (entity.deleted) continue
            when (entity.entityType) {
                ENTITY_TYPE_CALENDAR -> decodeCalendarEntity(entity)?.let(calendars::add)
                ENTITY_TYPE_EVENT -> decodeEventEntity(entity)?.let(events::add)
                ENTITY_TYPE_TEMPLATE -> decodeTemplateEntity(entity)?.let(templates::add)
            }
        }

        return CalendarSyncSnapshot(
            calendars = calendars.sortedWith(CALENDAR_COMPARATOR),
            events = events.sortedWith(EVENT_COMPARATOR),
            templates = templates.sortedWith(TEMPLATE_COMPARATOR)
        )
    }

    /**
     * Collects stable event UIDs marked as tombstoned (`deleted == true`) in [entities]
     * so local database restoration can remove them instead of resurrecting deleted events.
     */
    fun extractDeletedEventUids(entities: List<SyncEntity>): Set<String> {
        val deletedUids = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_EVENT) continue
            val uid = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_EVENT:") }
                ?.removePrefix("$ENTITY_TYPE_EVENT:")
                ?.takeIf { it.isNotBlank() }
                ?: entity.readField("uid")?.takeIf { it.isNotBlank() }
            if (uid != null) {
                deletedUids.add(uid)
            }
        }
        return deletedUids
    }

    /**
     * Collects normalized calendar names for tombstoned (`deleted == true`) calendar entities
     * without matching raw remote auto-generated primary keys against local rows.
     */
    fun extractDeletedCalendarNames(entities: List<SyncEntity>): Set<String> {
        val deletedNames = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_CALENDAR) continue
            val idSuffix = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_CALENDAR:") }
                ?.removePrefix("$ENTITY_TYPE_CALENDAR:")
            val fieldId = entity.readField("id")
            if (fieldId != null && idSuffix != null && fieldId != idSuffix) continue
            val normalizedName = entity.readField("name")?.trim()?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
            if (normalizedName != null) {
                deletedNames.add(normalizedName)
            }
        }
        return deletedNames
    }

    /**
     * Collects normalized template titles for tombstoned (`deleted == true`) template entities
     * without matching raw remote auto-generated primary keys against local rows.
     */
    fun extractDeletedTemplateTitles(entities: List<SyncEntity>): Set<String> {
        val deletedTitles = LinkedHashSet<String>()
        for (entity in entities) {
            if (!entity.deleted || entity.entityType != ENTITY_TYPE_TEMPLATE) continue
            val idSuffix = entity.entityId
                .takeIf { it.startsWith("$ENTITY_TYPE_TEMPLATE:") }
                ?.removePrefix("$ENTITY_TYPE_TEMPLATE:")
            val fieldId = entity.readField("id")
            if (fieldId != null && idSuffix != null && fieldId != idSuffix) continue
            val normalizedTitle = entity.readField("title")?.trim()?.lowercase(Locale.ROOT)
                ?.takeIf { it.isNotEmpty() }
            if (normalizedTitle != null) {
                deletedTitles.add(normalizedTitle)
            }
        }
        return deletedTitles
    }

    private fun writeCalendar(writer: BoundedBinaryWriter, calendar: LocalCalendarEntity) {
        validateCalendar(calendar)
        writer.writeLong(calendar.id)
        writer.writeString(calendar.name, MAX_NAME_BYTES)
        writer.writeInt(calendar.colorArgb)
        writer.writeBoolean(calendar.isVisible)
        writer.writeBoolean(calendar.isDefault)
        writer.writeBoolean(calendar.isPrivate)
    }

    private fun readCalendar(reader: BoundedBinaryReader): LocalCalendarEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Calendar id must be non-negative" }
        val name = reader.readString(MAX_NAME_BYTES)
        val colorArgb = reader.readInt()
        val isVisible = reader.readBoolean()
        val isDefault = reader.readBoolean()
        val isPrivate = reader.readBoolean()
        return LocalCalendarEntity(
            id = id,
            name = name,
            colorArgb = colorArgb,
            isVisible = isVisible,
            isDefault = isDefault,
            isPrivate = isPrivate
        )
    }

    private fun writeEvent(writer: BoundedBinaryWriter, event: CalendarEventEntity) {
        validateEvent(event)
        writer.writeLong(event.id)
        writer.writeString(event.uid, MAX_UID_BYTES)
        writer.writeLong(event.calendarId)
        writer.writeString(event.title, MAX_TITLE_BYTES)
        writer.writeString(event.description, MAX_DESCRIPTION_BYTES)
        writer.writeString(event.location, MAX_LOCATION_BYTES)
        writer.writeLong(event.startEpochMillis)
        writer.writeLong(event.endEpochMillis)
        writer.writeString(event.timeZoneId, MAX_TIMEZONE_BYTES)
        writer.writeBoolean(event.isAllDay)
        writer.writeNullableString(event.rrule, MAX_RRULE_BYTES)
        writer.writeString(event.exdates, MAX_DATE_LIST_BYTES)
        writer.writeString(event.rdates, MAX_DATE_LIST_BYTES)
        writer.writeNullableInt(event.reminderMinutes)
        writer.writeBoolean(event.isTask)
        writer.writeBoolean(event.isCompleted)
        writer.writeString(event.attendees, MAX_ATTENDEES_BYTES)
        writer.writeNullableString(event.linkedNoteId, MAX_LINKED_ID_BYTES)
        writer.writeNullableLong(event.systemEventId)
        writer.writeLong(event.updatedAtMillis)
    }

    private fun readEvent(reader: BoundedBinaryReader): CalendarEventEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Event id must be non-negative" }
        val uid = reader.readString(MAX_UID_BYTES)
        require(uid.isNotBlank()) { "Event uid must not be blank" }
        val calendarId = reader.readLong()
        require(calendarId > 0L) { "Event calendarId must be positive" }
        val title = reader.readString(MAX_TITLE_BYTES)
        val description = reader.readString(MAX_DESCRIPTION_BYTES)
        val location = reader.readString(MAX_LOCATION_BYTES)
        val startEpochMillis = reader.readLong()
        val endEpochMillis = reader.readLong()
        require(endEpochMillis >= startEpochMillis) { "Event endEpochMillis precedes startEpochMillis" }
        val timeZoneId = reader.readString(MAX_TIMEZONE_BYTES)
        require(timeZoneId.isNotBlank()) { "Event timeZoneId must not be blank" }
        val isAllDay = reader.readBoolean()
        val rrule = reader.readNullableString(MAX_RRULE_BYTES)
        val exdates = reader.readString(MAX_DATE_LIST_BYTES)
        val rdates = reader.readString(MAX_DATE_LIST_BYTES)
        val reminderMinutes = reader.readNullableInt()
        require(reminderMinutes == null || reminderMinutes >= 0) { "Event reminderMinutes must be non-negative" }
        val isTask = reader.readBoolean()
        val isCompleted = reader.readBoolean()
        val attendees = reader.readString(MAX_ATTENDEES_BYTES)
        val linkedNoteId = reader.readNullableString(MAX_LINKED_ID_BYTES)
        val systemEventId = reader.readNullableLong()
        require(systemEventId == null || systemEventId >= 0L) { "Event systemEventId must be non-negative" }
        val updatedAtMillis = reader.readLong()
        require(updatedAtMillis >= 0L) { "Event updatedAtMillis must be non-negative" }

        return CalendarEventEntity(
            id = id,
            uid = uid,
            calendarId = calendarId,
            title = title,
            description = description,
            location = location,
            startEpochMillis = startEpochMillis,
            endEpochMillis = endEpochMillis,
            timeZoneId = timeZoneId,
            isAllDay = isAllDay,
            rrule = rrule,
            exdates = exdates,
            rdates = rdates,
            reminderMinutes = reminderMinutes,
            isTask = isTask,
            isCompleted = isCompleted,
            attendees = attendees,
            linkedNoteId = linkedNoteId,
            systemEventId = systemEventId,
            updatedAtMillis = updatedAtMillis
        )
    }

    private fun writeTemplate(writer: BoundedBinaryWriter, template: EventTemplateEntity) {
        validateTemplate(template)
        writer.writeLong(template.id)
        writer.writeString(template.title, MAX_TITLE_BYTES)
        writer.writeInt(template.durationMinutes)
        writer.writeLong(template.calendarId)
        writer.writeString(template.location, MAX_LOCATION_BYTES)
        writer.writeString(template.description, MAX_DESCRIPTION_BYTES)
        writer.writeNullableInt(template.reminderMinutes)
        writer.writeBoolean(template.isAllDay)
    }

    private fun readTemplate(reader: BoundedBinaryReader): EventTemplateEntity {
        val id = reader.readLong()
        require(id >= 0L) { "Template id must be non-negative" }
        val title = reader.readString(MAX_TITLE_BYTES)
        val durationMinutes = reader.readInt()
        require(durationMinutes > 0) { "Template durationMinutes must be positive" }
        val calendarId = reader.readLong()
        require(calendarId > 0L) { "Template calendarId must be positive" }
        val location = reader.readString(MAX_LOCATION_BYTES)
        val description = reader.readString(MAX_DESCRIPTION_BYTES)
        val reminderMinutes = reader.readNullableInt()
        require(reminderMinutes == null || reminderMinutes >= 0) { "Template reminderMinutes must be non-negative" }
        val isAllDay = reader.readBoolean()

        return EventTemplateEntity(
            id = id,
            title = title,
            durationMinutes = durationMinutes,
            calendarId = calendarId,
            location = location,
            description = description,
            reminderMinutes = reminderMinutes,
            isAllDay = isAllDay
        )
    }

    private fun validateCalendar(calendar: LocalCalendarEntity) {
        require(calendar.id >= 0L) { "Calendar id must be non-negative" }
    }

    private fun validateEvent(event: CalendarEventEntity) {
        require(event.id >= 0L) { "Event id must be non-negative" }
        require(event.uid.isNotBlank()) { "Event uid must not be blank" }
        require(event.calendarId > 0L) { "Event calendarId must be positive" }
        require(event.endEpochMillis >= event.startEpochMillis) { "Event endEpochMillis precedes startEpochMillis" }
        require(event.timeZoneId.isNotBlank()) { "Event timeZoneId must not be blank" }
        require(event.reminderMinutes == null || event.reminderMinutes >= 0) {
            "Event reminderMinutes must be non-negative"
        }
        require(event.systemEventId == null || event.systemEventId >= 0L) {
            "Event systemEventId must be non-negative"
        }
        require(event.updatedAtMillis >= 0L) { "Event updatedAtMillis must be non-negative" }
    }

    private fun validateTemplate(template: EventTemplateEntity) {
        require(template.id >= 0L) { "Template id must be non-negative" }
        require(template.durationMinutes > 0) { "Template durationMinutes must be positive" }
        require(template.calendarId > 0L) { "Template calendarId must be positive" }
        require(template.reminderMinutes == null || template.reminderMinutes >= 0) {
            "Template reminderMinutes must be non-negative"
        }
    }

    private fun optionalField(value: String?, hlc: String): SyncFieldValue =
        if (value == null) {
            SyncFieldValue(value = "", hlc = hlc, deleted = true)
        } else {
            SyncFieldValue(value = value, hlc = hlc, deleted = false)
        }

    private fun SyncEntity.readField(key: String): String? =
        fields[key]?.takeUnless { it.deleted }?.value

    private fun decodeCalendarEntity(entity: SyncEntity): LocalCalendarEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val name = entity.readField("name") ?: return null
        val colorArgb = entity.readField("colorArgb")?.toIntOrNull() ?: DEFAULT_CALENDAR_COLOR_ARGB
        val isVisible = entity.readField("isVisible")?.toBooleanStrictOrNull() ?: true
        val isDefault = entity.readField("isDefault")?.toBooleanStrictOrNull() ?: false
        val isPrivate = entity.readField("isPrivate")?.toBooleanStrictOrNull() ?: true
        return LocalCalendarEntity(
            id = id,
            name = name,
            colorArgb = colorArgb,
            isVisible = isVisible,
            isDefault = isDefault,
            isPrivate = isPrivate
        )
    }

    private fun decodeEventEntity(entity: SyncEntity): CalendarEventEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val uid = entity.readField("uid")?.takeIf { it.isNotBlank() } ?: return null
        val calendarId = entity.readField("calendarId")?.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val title = entity.readField("title") ?: return null
        val startEpochMillis = entity.readField("startEpochMillis")?.toLongOrNull() ?: return null
        val endEpochMillis = entity.readField("endEpochMillis")?.toLongOrNull() ?: return null
        if (endEpochMillis < startEpochMillis) return null
        val timeZoneId = entity.readField("timeZoneId")?.takeIf { it.isNotBlank() } ?: "UTC"
        val reminderMinutes = entity.readField("reminderMinutes")?.toIntOrNull()
        if (reminderMinutes != null && reminderMinutes < 0) return null
        val systemEventId = entity.readField("systemEventId")?.toLongOrNull()
        if (systemEventId != null && systemEventId < 0L) return null
        val updatedAtMillis = entity.readField("updatedAtMillis")?.toLongOrNull() ?: 0L
        if (updatedAtMillis < 0L) return null

        return CalendarEventEntity(
            id = id,
            uid = uid,
            calendarId = calendarId,
            title = title,
            description = entity.readField("description").orEmpty(),
            location = entity.readField("location").orEmpty(),
            startEpochMillis = startEpochMillis,
            endEpochMillis = endEpochMillis,
            timeZoneId = timeZoneId,
            isAllDay = entity.readField("isAllDay")?.toBooleanStrictOrNull() ?: false,
            rrule = entity.readField("rrule"),
            exdates = entity.readField("exdates").orEmpty(),
            rdates = entity.readField("rdates").orEmpty(),
            reminderMinutes = reminderMinutes,
            isTask = entity.readField("isTask")?.toBooleanStrictOrNull() ?: false,
            isCompleted = entity.readField("isCompleted")?.toBooleanStrictOrNull() ?: false,
            attendees = entity.readField("attendees").orEmpty(),
            linkedNoteId = entity.readField("linkedNoteId"),
            systemEventId = systemEventId,
            updatedAtMillis = updatedAtMillis
        )
    }

    private fun decodeTemplateEntity(entity: SyncEntity): EventTemplateEntity? {
        val id = entity.readField("id")?.toLongOrNull()?.takeIf { it >= 0L } ?: return null
        val title = entity.readField("title") ?: return null
        val durationMinutes = entity.readField("durationMinutes")?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val calendarId = entity.readField("calendarId")?.toLongOrNull()?.takeIf { it > 0L } ?: return null
        val reminderMinutes = entity.readField("reminderMinutes")?.toIntOrNull()
        if (reminderMinutes != null && reminderMinutes < 0) return null

        return EventTemplateEntity(
            id = id,
            title = title,
            durationMinutes = durationMinutes,
            calendarId = calendarId,
            location = entity.readField("location").orEmpty(),
            description = entity.readField("description").orEmpty(),
            reminderMinutes = reminderMinutes,
            isAllDay = entity.readField("isAllDay")?.toBooleanStrictOrNull() ?: false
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

        fun writeNullableString(value: String?, maxFieldBytes: Int) {
            if (value == null) {
                writeBoolean(false)
            } else {
                writeBoolean(true)
                writeString(value, maxFieldBytes)
            }
        }

        fun writeNullableInt(value: Int?) {
            if (value == null) {
                writeBoolean(false)
            } else {
                writeBoolean(true)
                writeInt(value)
            }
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
                "Calendar snapshot exceeds maximum allowed size of $maxBytes bytes"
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
            require(length >= 0 && length <= remaining()) { "Calendar snapshot is truncated" }
            val slice = input.copyOfRange(pos, pos + length)
            pos += length
            return slice
        }

        fun readByte(): Byte {
            require(remaining() >= 1) { "Calendar snapshot is truncated" }
            return input[pos++]
        }

        fun readBoolean(): Boolean = when (readByte()) {
            FLAG_FALSE -> false
            FLAG_TRUE -> true
            else -> throw IllegalArgumentException("Invalid boolean flag in calendar snapshot")
        }

        fun readInt(): Int {
            require(remaining() >= Int.SIZE_BYTES) { "Calendar snapshot is truncated" }
            val value = ((input[pos].toInt() and 0xFF) shl 24) or
                ((input[pos + 1].toInt() and 0xFF) shl 16) or
                ((input[pos + 2].toInt() and 0xFF) shl 8) or
                (input[pos + 3].toInt() and 0xFF)
            pos += Int.SIZE_BYTES
            return value
        }

        fun readLong(): Long {
            require(remaining() >= Long.SIZE_BYTES) { "Calendar snapshot is truncated" }
            var value = 0L
            for (i in 0 until Long.SIZE_BYTES) {
                value = (value shl 8) or (input[pos + i].toLong() and 0xFFL)
            }
            pos += Long.SIZE_BYTES
            return value
        }

        fun readString(maxFieldBytes: Int): String {
            val length = readInt()
            require(length in 0..maxFieldBytes) { "Invalid field length in calendar snapshot: $length" }
            require(length <= remaining()) { "Calendar snapshot is truncated" }
            val decoded = try {
                utf8Decoder.reset()
                utf8Decoder.decode(ByteBuffer.wrap(input, pos, length)).toString()
            } catch (error: CharacterCodingException) {
                throw IllegalArgumentException("Invalid UTF-8 sequence in calendar snapshot", error)
            }
            pos += length
            return decoded
        }

        fun readNullableString(maxFieldBytes: Int): String? =
            if (readBoolean()) readString(maxFieldBytes) else null

        fun readNullableInt(): Int? =
            if (readBoolean()) readInt() else null

        fun readNullableLong(): Long? =
            if (readBoolean()) readLong() else null
    }
}

/**
 * Coordinates local `PHAR02` encrypted vault export/import, SAF folder bridge sync,
 * provider-agnostic [SyncEngine] sync, network audit log access, and [SyncSetupUiState]
 * assembly for PharosCalendar.
 *
 * Offline builds (`BuildConfig.FLAVOR == "offline"`) never expose or invoke network
 * sync providers; only local encrypted archives and user-selected SAF folders are allowed.
 */
class CalendarSyncController(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val calendarDatabaseProvider: () -> PharosCalendarDatabase = {
        PharosCalendarDatabase.getInstance(context.applicationContext)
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

    fun exportEncryptedBytes(snapshot: CalendarSyncSnapshot, passphrase: CharArray): ByteArray {
        val passphraseCopy = passphrase.copyOf()
        var plainBytes = ByteArray(0)
        return try {
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            plainBytes = CalendarSyncCodec.encode(snapshot)
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun importEncryptedBytes(bytes: ByteArray, passphrase: CharArray): CalendarSyncSnapshot {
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
            CalendarSyncCodec.decode(plainBytes)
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
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val snapshot = loadLocalSnapshot()
            plainBytes = CalendarSyncCodec.encode(snapshot)
            PharosVaultStream.encryptStream(
                input = ByteArrayInputStream(plainBytes),
                output = outputStream,
                password = passphraseCopy
            )
            plainBytes.fill(0)
            Result.success(snapshot.totalItemCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(localizeVaultError(error, isExport = true))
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
            require(passphraseCopy.isNotEmpty()) { localizedPassphraseRequired() }
            val snapshot = decryptVaultStream(inputStream, passphraseCopy)
            val restoredCount = restoreSnapshot(snapshot)
            CalendarReminderScheduler.rescheduleAllUpcomingNow(appContext)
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
        val encryptedOutput = BoundedByteArrayOutputStream(MAX_VAULT_BYTES.toInt())
        var encryptedBytes = ByteArray(0)
        try {
            val exportedCount = exportEncryptedVault(passphraseCopy, encryptedOutput).getOrElse { error ->
                val safeError = if (error is Exception) {
                    localizeVaultError(error, isExport = true)
                } else {
                    IOException(localizedVaultSaveFailure())
                }
                return@withContext Result.failure(safeError)
            }
            encryptedBytes = encryptedOutput.toByteArray()
            encryptedOutput.wipe()

            val outputStream = SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri)
            outputStream.use { stream ->
                stream.write(encryptedBytes)
                stream.flush()
            }
            Result.success(exportedCount)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(localizeVaultError(error, isExport = true))
        } finally {
            encryptedBytes.fill(0)
            encryptedOutput.wipe()
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importFromSaf(uri: Uri, passphrase: CharArray): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            val resolver = appContext.contentResolver
            val inputStream = resolver.openInputStream(uri)
                ?: return@withContext Result.failure(
                    IOException(localizedUnableToOpenFileError())
                )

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
    ): Pair<SyncResult, CalendarSyncSnapshot> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var localSnapshot = CalendarSyncSnapshot()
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
            val localEntities = CalendarSyncCodec.toSyncEntities(localSnapshot, clock)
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
                    val deletedEventUids = CalendarSyncCodec.extractDeletedEventUids(mergedEntities)
                    val deletedCalendarNames = CalendarSyncCodec.extractDeletedCalendarNames(mergedEntities)
                    val deletedTemplateTitles = CalendarSyncCodec.extractDeletedTemplateTitles(mergedEntities)
                    val mergedSnapshot = CalendarSyncCodec.fromSyncEntities(mergedEntities)
                    restoreSnapshot(
                        snapshot = mergedSnapshot,
                        deletedEventUids = deletedEventUids,
                        deletedCalendarNames = deletedCalendarNames,
                        deletedTemplateTitles = deletedTemplateTitles
                    )
                    CalendarReminderScheduler.rescheduleAllUpcomingNow(appContext)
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
        runCatching { PersistentNetworkAudit.getOrCreate(appContext) }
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

    private suspend fun loadLocalSnapshot(): CalendarSyncSnapshot {
        val dao = calendarDao()
        return CalendarSyncSnapshot(
            calendars = dao.getCalendars(),
            events = dao.getEvents(),
            templates = dao.getTemplates()
        )
    }

    private suspend fun restoreSnapshot(
        snapshot: CalendarSyncSnapshot,
        deletedEventUids: Set<String> = emptySet(),
        deletedCalendarNames: Set<String> = emptySet(),
        deletedTemplateTitles: Set<String> = emptySet()
    ): Int {
        val db = calendarDatabaseProvider()
        val dao = db.calendarDao()
        return db.withTransaction {
            val existingCalendars = dao.getCalendars().toMutableList()
            if (deletedCalendarNames.isNotEmpty()) {
                val iterator = existingCalendars.iterator()
                while (iterator.hasNext() && existingCalendars.size > 1) {
                    val localCalendar = iterator.next()
                    val normalizedLocalName = localCalendar.name.trim().lowercase(Locale.ROOT)
                    if (!localCalendar.isDefault && normalizedLocalName in deletedCalendarNames) {
                        dao.deleteEventsForCalendar(localCalendar.id)
                        dao.deleteCalendar(localCalendar.id)
                        iterator.remove()
                    }
                }
            }

            val claimedLocalCalendarIds = HashSet<Long>(existingCalendars.size)
            val calendarIdMap = HashMap<Long, Long>(snapshot.calendars.size)
            var importedCount = 0

            val activeIncomingCalendars = snapshot.calendars.filter {
                it.name.trim().lowercase(Locale.ROOT) !in deletedCalendarNames
            }
            for (calendar in activeIncomingCalendars) {
                val normalizedName = calendar.name.trim()
                val matchedLocal = existingCalendars.firstOrNull { candidate ->
                    candidate.id !in claimedLocalCalendarIds &&
                        candidate.name.trim().equals(normalizedName, ignoreCase = true)
                } ?: if (calendar.isDefault) {
                    existingCalendars.firstOrNull { candidate ->
                        candidate.id !in claimedLocalCalendarIds && candidate.isDefault
                    }
                } else {
                    null
                }

                val savedId = if (matchedLocal != null) {
                    val resolvedUid = calendar.uid.trim().ifEmpty {
                        matchedLocal.uid.trim().ifEmpty { "cal-${UUID.randomUUID()}@pharos.local" }
                    }
                    val updatedCalendar = calendar.copy(
                        id = matchedLocal.id,
                        isDefault = matchedLocal.isDefault || calendar.isDefault,
                        uid = resolvedUid
                    )
                    if (updatedCalendar != matchedLocal) {
                        dao.updateCalendar(updatedCalendar)
                    }
                    val idx = existingCalendars.indexOfFirst { it.id == matchedLocal.id }
                    if (idx >= 0) existingCalendars[idx] = updatedCalendar
                    matchedLocal.id
                } else {
                    val uniqueUid = calendar.uid.trim().ifEmpty { "cal-${UUID.randomUUID()}@pharos.local" }
                    val toInsert = calendar.copy(id = 0L, uid = uniqueUid)
                    val insertedId = dao.upsertCalendar(toInsert)
                    existingCalendars.add(toInsert.copy(id = insertedId))
                    insertedId
                }

                claimedLocalCalendarIds.add(savedId)
                if (calendar.id > 0L) {
                    calendarIdMap[calendar.id] = savedId
                }
                importedCount++
            }

            val existingEventsByUid = HashMap<String, CalendarEventEntity>()
            for (localEvent in dao.getEvents()) {
                val current = existingEventsByUid[localEvent.uid]
                if (current == null || localEvent.id < current.id) {
                    existingEventsByUid[localEvent.uid] = localEvent
                }
            }

            if (deletedEventUids.isNotEmpty()) {
                for (deletedUid in deletedEventUids) {
                    val localToDelete = existingEventsByUid.remove(deletedUid) ?: continue
                    dao.deleteEvent(localToDelete.id)
                }
            }

            val activeIncomingEvents = snapshot.events.filter {
                it.uid.isNotBlank() && it.uid !in deletedEventUids
            }
            val activeIncomingTemplates = snapshot.templates.filter {
                it.title.trim().lowercase(Locale.ROOT) !in deletedTemplateTitles
            }

            if (existingCalendars.isEmpty() &&
                (activeIncomingEvents.isNotEmpty() || activeIncomingTemplates.isNotEmpty())
            ) {
                val defaultName = localized("Личный", "Personal")
                val defaultCalendar = LocalCalendarEntity(
                    id = 0L,
                    name = defaultName,
                    colorArgb = DEFAULT_CALENDAR_COLOR_ARGB,
                    isVisible = true,
                    isDefault = true,
                    isPrivate = true,
                    uid = "cal-${UUID.randomUUID()}@pharos.local"
                )
                val defaultId = dao.upsertCalendar(defaultCalendar)
                existingCalendars.add(defaultCalendar.copy(id = defaultId))
            }

            val knownCalendarIds = existingCalendars.mapTo(HashSet()) { it.id }
            val fallbackCalendarId = existingCalendars.firstOrNull { it.isDefault }?.id
                ?: existingCalendars.firstOrNull()?.id
                ?: 1L

            for (event in activeIncomingEvents) {
                val targetCalendarId = calendarIdMap[event.calendarId]
                    ?: event.calendarId.takeIf { it in knownCalendarIds }
                    ?: fallbackCalendarId
                val safeEndEpochMillis = event.endEpochMillis.coerceAtLeast(event.startEpochMillis)
                val existing = existingEventsByUid[event.uid]
                if (existing != null) {
                    if (existing.updatedAtMillis > event.updatedAtMillis) {
                        continue
                    }
                    val updated = event.copy(
                        id = existing.id,
                        calendarId = targetCalendarId,
                        endEpochMillis = safeEndEpochMillis
                    )
                    dao.updateEvent(updated)
                    existingEventsByUid[event.uid] = updated
                } else {
                    val toInsert = event.copy(
                        id = 0L,
                        calendarId = targetCalendarId,
                        endEpochMillis = safeEndEpochMillis
                    )
                    val insertedId = dao.upsertEvent(toInsert)
                    existingEventsByUid[event.uid] = toInsert.copy(id = insertedId)
                }
                importedCount++
            }

            val existingTemplates = dao.getTemplates().toMutableList()
            if (deletedTemplateTitles.isNotEmpty()) {
                val iterator = existingTemplates.iterator()
                while (iterator.hasNext()) {
                    val localTemplate = iterator.next()
                    val normalizedLocalTitle = localTemplate.title.trim().lowercase(Locale.ROOT)
                    if (normalizedLocalTitle in deletedTemplateTitles) {
                        dao.deleteTemplate(localTemplate.id)
                        iterator.remove()
                    }
                }
            }

            val claimedLocalTemplateIds = HashSet<Long>(existingTemplates.size)
            for (template in activeIncomingTemplates) {
                val targetCalendarId = calendarIdMap[template.calendarId]
                    ?: template.calendarId.takeIf { it in knownCalendarIds }
                    ?: fallbackCalendarId
                val normalizedTitle = template.title.trim()
                val matchedLocal = existingTemplates.firstOrNull { candidate ->
                    candidate.id !in claimedLocalTemplateIds &&
                        candidate.title.trim().equals(normalizedTitle, ignoreCase = true) &&
                        candidate.calendarId == targetCalendarId &&
                        candidate.durationMinutes == template.durationMinutes &&
                        candidate.isAllDay == template.isAllDay
                } ?: existingTemplates.firstOrNull { candidate ->
                    candidate.id !in claimedLocalTemplateIds &&
                        candidate.title.trim().equals(normalizedTitle, ignoreCase = true) &&
                        candidate.calendarId == targetCalendarId
                }

                val savedId = if (matchedLocal != null) {
                    val resolvedUid = template.uid.trim().ifEmpty {
                        matchedLocal.uid.trim().ifEmpty { "tpl-${UUID.randomUUID()}@pharos.local" }
                    }
                    val updatedTemplate = template.copy(
                        id = matchedLocal.id,
                        calendarId = targetCalendarId,
                        uid = resolvedUid
                    )
                    if (updatedTemplate != matchedLocal) {
                        dao.updateTemplate(updatedTemplate)
                    }
                    val idx = existingTemplates.indexOfFirst { it.id == matchedLocal.id }
                    if (idx >= 0) existingTemplates[idx] = updatedTemplate
                    matchedLocal.id
                } else {
                    val uniqueUid = template.uid.trim().ifEmpty { "tpl-${UUID.randomUUID()}@pharos.local" }
                    val toInsert = template.copy(
                        id = 0L,
                        calendarId = targetCalendarId,
                        uid = uniqueUid
                    )
                    val insertedId = dao.upsertTemplate(toInsert)
                    existingTemplates.add(toInsert.copy(id = insertedId))
                    insertedId
                }

                claimedLocalTemplateIds.add(savedId)
                importedCount++
            }

            importedCount
        }
    }

    private fun decryptVaultStream(
        inputStream: InputStream,
        passphrase: CharArray
    ): CalendarSyncSnapshot {
        val headerMagic = ByteArray(PHAR02_MAGIC.size)
        if (!readExact(inputStream, headerMagic)) {
            throw DecryptionAuthException(localizedIncompleteBackupError())
        }
        if (!headerMagic.contentEquals(PHAR02_MAGIC)) {
            throw DecryptionAuthException(localizedUnsupportedFormatError())
        }

        val combinedInput = SequenceInputStream(
            ByteArrayInputStream(headerMagic),
            BoundedInputStream(inputStream, MAX_VAULT_BYTES - PHAR02_MAGIC.size)
        )
        val plainOutput = BoundedByteArrayOutputStream(CalendarSyncCodec.MAX_PAYLOAD_BYTES)
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            PharosVaultStream.decryptStream(combinedInput, plainOutput, passphraseCopy)
            plainBytes = plainOutput.toByteArray()
            CalendarSyncCodec.decode(plainBytes)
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
            SyncFailureReason.UNKNOWN -> sanitizeUnknownFailureMessage(failure.message)
        }
        return failure.copy(message = message)
    }

    private fun mapSyncSkipped(skipped: SyncResult.Skipped): SyncResult.Skipped {
        val raw = skipped.reason.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val message = when {
            raw.isEmpty() || TECHNICAL_JARGON_REGEX.containsMatchIn(raw) -> localized(
                "Синхронизация пропущена",
                "Sync skipped"
            )
            "passphrase" in lower -> localizedPassphraseRequired()
            "folder" in lower && "not selected" in lower -> localizedFolderNotSelected()
            else -> raw
        }
        return if (message == skipped.reason) skipped else skipped.copy(reason = message)
    }

    private fun sanitizeUnknownFailureMessage(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed)) {
            return localizedDefaultSyncFailure()
        }
        return trimmed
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

    private fun localizedPassphraseRequired(): String =
        localizedPassphraseRequired(isRussianLocale())

    private fun localizedFolderNotSelected(): String = localized(
        "Папка синхронизации не выбрана",
        "Sync folder is not selected"
    )

    private fun localizedStorageError(): String = localized(
        "Нет доступа к папке. Выберите папку синхронизации снова.",
        "Folder access is missing. Choose the sync folder again."
    )

    private fun localizedFolderRevokedError(): String =
        localizedFolderRevokedError(isRussianLocale())

    private fun localizedDefaultSyncFailure(): String = localized(
        "Не удалось завершить синхронизацию. Попробуйте снова.",
        "Sync didn't finish. Please try again."
    )

    private fun localized(ru: String, en: String): String =
        localized(isRussianLocale(), ru, en)

    private fun parseAllowedProvider(raw: String): SyncProviderType? {
        val parsed = SyncProviderType.entries.firstOrNull { it.name == raw } ?: return null
        if (parsed == SyncProviderType.SYSTEM_LOCAL) return null
        if (isOfflineFlavor() && parsed != SyncProviderType.PROTON_DRIVE_BRIDGE) return null
        return parsed
    }

    private fun calendarDao(): PharosCalendarDao = calendarDatabaseProvider().calendarDao()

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
                throw IOException(localizedSizeExceededError())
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
                throw IOException(localizedSizeExceededError())
            }
        }
    }

    companion object {
        const val APP_ID: String = "calendar"
        const val MIN_PASSPHRASE_LENGTH: Int = 8
        const val DEFAULT_AUDIT_LIMIT: Int = 200
        const val MAX_AUDIT_LIMIT: Int = 500
        const val MAX_VAULT_BYTES: Long = 16L * 1024L * 1024L

        private const val FLAVOR_OFFLINE: String = "offline"
        private const val DEFAULT_INTERVAL_MINUTES: Int = 60
        private val TECHNICAL_JARGON_REGEX = Regex(
            "\\b(SAF|OAuth|E2EE|HLC|PBKDF2|PHAR02|SQLite|Exception|Throwable|IOException)\\b",
            RegexOption.IGNORE_CASE
        )
        private val PHAR02_MAGIC: ByteArray = "PHAR02".toByteArray(Charsets.US_ASCII)

        private const val PREFS_NAME: String = "pharos_calendar_sync_prefs"
        private const val KEY_PROVIDER_TYPE: String = "provider_type"
        private const val KEY_SAF_FOLDER_URI: String = "saf_folder_uri"
        private const val KEY_WIFI_ONLY: String = "wifi_only"
        private const val KEY_CHARGING_ONLY: String = "charging_only"
        private const val KEY_LAST_SYNC_MILLIS: String = "last_sync_millis"
        private const val KEY_LAST_SNAPSHOT_HASH: String = "last_snapshot_hash"
        private const val KEY_DEVICE_ID: String = "device_id"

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
                error is DecryptionAuthException -> localizedVaultOpenFailure(isRussian)
                error is SecurityException -> localizedFolderRevokedError(isRussian)
                isExport -> localizedVaultSaveFailure(isRussian)
                else -> localizedVaultRestoreFailure(isRussian)
            }
            return IOException(safeMessage)
        }

        private fun knownSafeVaultMessages(isRussian: Boolean): Set<String> = setOf(
            localizedPassphraseRequired(isRussian),
            localizedEmptyBackupError(isRussian),
            localizedSizeExceededError(isRussian),
            localizedUnsupportedFormatError(isRussian),
            localizedIncompleteBackupError(isRussian),
            localizedUnableToOpenFileError(isRussian),
            localizedFolderRevokedError(isRussian),
            localizedVaultOpenFailure(isRussian),
            localizedVaultSaveFailure(isRussian),
            localizedVaultRestoreFailure(isRussian)
        )

        private fun localizedPassphraseRequired(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Для синхронизации нужна парольная фраза",
                "Sync passphrase is required"
            )

        private fun localizedFolderRevokedError(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Доступ к папке отозван. Выберите папку синхронизации снова.",
                "Folder access was removed. Choose the sync folder again."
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

        private fun localizedVaultOpenFailure(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Не удалось открыть резервную копию. Проверьте парольную фразу и файл.",
                "Couldn't open the backup. Check your passphrase and file."
            )

        private fun localizedVaultSaveFailure(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Не удалось сохранить резервную копию.",
                "Couldn't save the backup file."
            )

        private fun localizedVaultRestoreFailure(isRussian: Boolean = isRussianLocale()): String =
            localized(
                isRussian,
                "Не удалось восстановить данные из резервной копии.",
                "Couldn't restore data from the backup file."
            )

        private fun isRussianLocale(): Boolean =
            Locale.getDefault().language == "ru"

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
