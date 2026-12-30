package team.pharos.calendar.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteConstraintException
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.room.withTransaction
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.Period
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.IcsCodec
import team.pharos.calendar.reminder.CalendarReminderScheduler
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable

const val DEFAULT_CALENDAR_COLOR_ARGB: Int = 0xFF0F766E.toInt()
const val BIRTHDAY_CALENDAR_COLOR_ARGB: Int = 0xFFD97706.toInt()
const val BIRTHDAY_CALENDAR_ID: String = "birthday:contacts"

private const val LOCAL_CALENDAR_PREFIX = "local:"
private const val SYSTEM_CALENDAR_PREFIX = "system:"
private const val LOCAL_EVENT_PREFIX = "local:"
private const val SYSTEM_EVENT_PREFIX = "system:"
private const val BIRTHDAY_EVENT_PREFIX = "birthday:"

private const val PREFS_NAME = "pharos_calendar_prefs"
private const val KEY_SYSTEM_VISIBILITY_PREFIX = "system_cal_visible_"
private const val KEY_BIRTHDAYS_VISIBLE = "birthday_cal_visible"

private const val MILLIS_PER_HOUR = 3_600_000L
private const val MILLIS_PER_DAY = 86_400_000L
private const val BIRTHDAY_ANCHOR_YEAR = 2000
private const val FEBRUARY = 2
private const val LEAP_DAY = 29
private const val NON_LEAP_FALLBACK_DAY = 28

private const val DEFAULT_CALENDAR_UID = "pharos-calendar-default"
private const val UID_LOCK_EVENT_PREFIX = "evt:"
private const val UID_LOCK_CALENDAR_PREFIX = "cal:"
private const val UID_LOCK_TEMPLATE_PREFIX = "tpl:"
private const val INVALID_ROW_ID = -1L

private val FULL_ISO_DATE_REGEX = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$")
private val YEARLESS_ISO_DATE_REGEX = Regex("^--(\\d{2})-(\\d{2})$")
private val COMPACT_ISO_DATE_REGEX = Regex("^(\\d{4})(\\d{2})(\\d{2})$")
private val BASIC_DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)
private val BASIC_DATETIME_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT)

object IcsSafExporter {
    /**
     * Serializes [events] to RFC 5545 iCalendar format and writes the payload to [uri] via
     * [SafFileHelper.openTruncatedOutputStream] (`"wt"` mode) so re-exporting to an existing
     * file never leaves trailing stale bytes.
     *
     * Serialization completes before opening or truncating [uri], so serialization or size
     * validation errors leave the existing destination untouched.
     */
    fun export(
        resolver: ContentResolver,
        uri: Uri,
        events: List<CalendarEvent>
    ): Int {
        val payload = IcsCodec.serialize(events)
        SafFileHelper.openTruncatedOutputStream(resolver, uri).use { output ->
            output.write(payload)
            output.flush()
        }
        return events.size
    }
}

class CalendarRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database: PharosCalendarDatabase = PharosCalendarDatabase.getInstance(appContext)
    private val dao: PharosCalendarDao = database.calendarDao()
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val defaultCalendarMutex = Mutex()
    private val uidLockTableGuard = Any()
    private val uidLocks = HashMap<String, RefCountedMutex>()

    private class RefCountedMutex {
        val mutex = Mutex()
        var waiters = 0
    }

    suspend fun loadCalendars(): List<CalendarDescriptor> = withContext(Dispatchers.IO) {
        val result = mutableListOf<CalendarDescriptor>()
        val localCalendars = ensureDefaultLocalCalendar()
        localCalendars.forEach { entity ->
            result += CalendarDescriptor(
                id = formatLocalCalendarId(entity.id),
                name = entity.name,
                colorArgb = entity.colorArgb,
                source = CalendarSource.LOCAL,
                isWritable = true,
                isVisible = entity.isVisible,
                isDefault = entity.isDefault,
                localId = entity.id,
                systemCalendarId = null
            )
        }

        if (hasPermission(Manifest.permission.READ_CALENDAR)) {
            result += querySystemCalendars()
        }

        if (hasPermission(Manifest.permission.READ_CONTACTS)) {
            val isRu = isRussianLocale()
            result += CalendarDescriptor(
                id = BIRTHDAY_CALENDAR_ID,
                name = if (isRu) "Дни рождения" else "Birthdays",
                colorArgb = BIRTHDAY_CALENDAR_COLOR_ARGB,
                source = CalendarSource.BIRTHDAY,
                isWritable = false,
                isVisible = prefs.getBoolean(KEY_BIRTHDAYS_VISIBLE, true),
                isDefault = false,
                localId = null,
                systemCalendarId = null
            )
        }

        result
    }

    suspend fun loadAllEvents(
        includeSystem: Boolean = true,
        includeBirthdays: Boolean = true
    ): List<CalendarEvent> = withContext(Dispatchers.IO) {
        val localCalendars = ensureDefaultLocalCalendar()
        val localColorMap = localCalendars.associate { it.id to it.colorArgb }
        val events = mutableListOf<CalendarEvent>()

        dao.getEvents().forEach { entity ->
            val color = localColorMap[entity.calendarId] ?: DEFAULT_CALENDAR_COLOR_ARGB
            events += entity.toCalendarEvent(colorArgb = color)
        }

        if (includeSystem && hasPermission(Manifest.permission.READ_CALENDAR)) {
            val systemColors = querySystemCalendars().associate { (it.systemCalendarId ?: -1L) to it.colorArgb }
            events += querySystemEvents(systemColors)
        }

        if (includeBirthdays && hasPermission(Manifest.permission.READ_CONTACTS)) {
            events += queryBirthdayEvents()
        }

        events.sortedWith(
            compareBy<CalendarEvent>(
                { it.startEpochMillis },
                { it.title.lowercase(Locale.ROOT) }
            )
        )
    }

    /**
     * Persists [event] idempotently, serialized per event `uid`.
     *
     * Matches an existing row by positive local `id` or by `uid`, updating in place while
     * preserving local `id`. On a cross-instance [SQLiteConstraintException] on `uid`, reloads
     * by `uid` and updates that row instead of creating a duplicate.
     */
    suspend fun saveLocalEvent(event: CalendarEvent): Long = withContext(Dispatchers.IO) {
        val localCalendars = ensureDefaultLocalCalendar()
        val defaultCalendarId = localCalendars.firstOrNull { it.isDefault }?.id
            ?: localCalendars.first().id
        val existingIds = localCalendars.mapTo(HashSet()) { it.id }
        val requestedCalendarId = parseLocalCalendarId(event.calendarId)
        val targetCalendarId = if (requestedCalendarId != null && requestedCalendarId in existingIds) {
            requestedCalendarId
        } else {
            defaultCalendarId
        }
        val existingEventId = parseLocalEventId(event.id)?.takeIf { it > 0L } ?: 0L
        val resolvedUid = resolveEventUid(event.uid, existingEventId)
        val entity = event.toCalendarEventEntity(
            localId = existingEventId,
            localCalendarId = targetCalendarId
        ).copy(uid = resolvedUid)

        val savedId = withUidLock("$UID_LOCK_EVENT_PREFIX$resolvedUid") {
            try {
                persistEventInTransaction(entity, allowInsert = true)
            } catch (constraint: SQLiteConstraintException) {
                val recoveredId = persistEventInTransaction(entity, allowInsert = false)
                if (recoveredId > 0L) recoveredId else throw constraint
            }
        }

        val reminderMinutes = entity.reminderMinutes
        if (reminderMinutes != null && !entity.isCompleted) {
            if (isRecurringSchedule(entity.rrule, entity.rdates)) {
                CalendarReminderScheduler.rescheduleNextRecurringOccurrence(
                    context = appContext,
                    eventId = savedId,
                    firedStartEpochMillis = null
                )
            } else {
                CalendarReminderScheduler.scheduleReminder(
                    context = appContext,
                    eventId = savedId,
                    title = entity.title,
                    location = entity.location,
                    startEpochMillis = entity.startEpochMillis,
                    reminderMinutes = reminderMinutes
                )
            }
        } else {
            dao.deleteSnoozesForEvent(savedId)
            CalendarReminderScheduler.cancelReminder(appContext, savedId)
        }

        savedId
    }

    suspend fun deleteLocalEvent(localId: Long) = withContext(Dispatchers.IO) {
        if (localId <= 0L) return@withContext
        dao.deleteSnoozesForEvent(localId)
        dao.deleteEvent(localId)
        CalendarReminderScheduler.cancelReminder(appContext, localId)
    }

    suspend fun setTaskCompleted(localId: Long, completed: Boolean) = withContext(Dispatchers.IO) {
        if (localId <= 0L) return@withContext
        dao.setEventCompleted(localId, completed)
        if (completed) {
            dao.deleteSnoozesForEvent(localId)
            CalendarReminderScheduler.cancelReminder(appContext, localId)
        } else {
            val event = dao.getEventById(localId)
            val reminderMinutes = event?.reminderMinutes
            if (event != null && reminderMinutes != null) {
                if (isRecurringSchedule(event.rrule, event.rdates)) {
                    CalendarReminderScheduler.rescheduleNextRecurringOccurrence(
                        context = appContext,
                        eventId = event.id,
                        firedStartEpochMillis = null
                    )
                } else {
                    CalendarReminderScheduler.scheduleReminder(
                        context = appContext,
                        eventId = event.id,
                        title = event.title,
                        location = event.location,
                        startEpochMillis = event.startEpochMillis,
                        reminderMinutes = reminderMinutes
                    )
                }
            }
        }
    }

    private fun isRecurringSchedule(rrule: String?, rdates: String): Boolean =
        CalendarReminderScheduler.shouldUseRecurringReschedule(rrule, rdates)

    suspend fun createLocalCalendar(name: String, colorArgb: Int): Long = withContext(Dispatchers.IO) {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "Calendar name must not be blank" }
        val existing = dao.getCalendars()
        saveLocalCalendarInternal(
            LocalCalendarEntity(
                name = trimmedName,
                colorArgb = colorArgb,
                isVisible = true,
                isDefault = existing.isEmpty(),
                isPrivate = true,
                uid = UUID.randomUUID().toString()
            )
        )
    }

    /**
     * Persists [calendar] idempotently, serialized per calendar `uid`, preserving local `id`
     * on duplicate taps or cross-instance [SQLiteConstraintException].
     */
    suspend fun saveLocalCalendar(calendar: LocalCalendarEntity): Long = withContext(Dispatchers.IO) {
        val trimmedName = calendar.name.trim()
        require(trimmedName.isNotEmpty()) { "Calendar name must not be blank" }
        saveLocalCalendarInternal(calendar.copy(name = trimmedName))
    }

    /**
     * Persists [template] idempotently, serialized per template `uid`, preserving local `id`
     * on duplicate taps or cross-instance [SQLiteConstraintException].
     */
    suspend fun saveTemplate(template: EventTemplateEntity): Long = withContext(Dispatchers.IO) {
        val trimmedTitle = template.title.trim()
        require(trimmedTitle.isNotEmpty()) { "Template title must not be blank" }
        val resolvedUid = resolveTemplateUid(template.uid, template.id)
        val normalized = template.copy(
            title = trimmedTitle,
            durationMinutes = template.durationMinutes.coerceAtLeast(1),
            calendarId = template.calendarId.coerceAtLeast(1L),
            reminderMinutes = template.reminderMinutes?.takeIf { it >= 0 },
            uid = resolvedUid
        )
        withUidLock("$UID_LOCK_TEMPLATE_PREFIX$resolvedUid") {
            try {
                persistTemplateInTransaction(normalized, allowInsert = true)
            } catch (constraint: SQLiteConstraintException) {
                val recoveredId = persistTemplateInTransaction(normalized, allowInsert = false)
                if (recoveredId > 0L) recoveredId else throw constraint
            }
        }
    }

    suspend fun deleteTemplate(localId: Long) = withContext(Dispatchers.IO) {
        if (localId <= 0L) return@withContext
        dao.deleteTemplate(localId)
    }

    // Persisted reminder snoozes
    suspend fun upsertSnooze(snooze: PersistedSnoozeEntity) = withContext(Dispatchers.IO) {
        dao.upsertSnooze(snooze)
    }

    suspend fun getAllSnoozes(): List<PersistedSnoozeEntity> = withContext(Dispatchers.IO) {
        dao.getAllSnoozes()
    }

    suspend fun deleteSnooze(eventId: Long, occurrenceStartMillis: Long = 0L): Int =
        withContext(Dispatchers.IO) {
            if (eventId <= 0L) return@withContext 0
            dao.deleteSnooze(eventId, occurrenceStartMillis)
        }

    suspend fun deleteSnoozesForEvent(eventId: Long): Int = withContext(Dispatchers.IO) {
        if (eventId <= 0L) return@withContext 0
        dao.deleteSnoozesForEvent(eventId)
    }

    suspend fun deleteExpiredSnoozes(nowMillis: Long = System.currentTimeMillis()): Int =
        withContext(Dispatchers.IO) {
            dao.deleteExpiredSnoozes(nowMillis)
        }

    suspend fun exportEventsToIcs(uri: Uri, events: List<CalendarEvent>): Result<Int> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                IcsSafExporter.export(appContext.contentResolver, uri, events)
            }
        }

    suspend fun setCalendarVisible(descriptor: CalendarDescriptor, visible: Boolean) =
        withContext(Dispatchers.IO) {
            when (descriptor.source) {
                CalendarSource.LOCAL -> {
                    val localId = descriptor.localId ?: parseLocalCalendarId(descriptor.id) ?: return@withContext
                    dao.setCalendarVisible(localId, visible)
                }
                CalendarSource.SYSTEM -> {
                    val sysId = descriptor.systemCalendarId ?: parseSystemCalendarId(descriptor.id) ?: return@withContext
                    prefs.edit { putBoolean("$KEY_SYSTEM_VISIBILITY_PREFIX$sysId", visible) }
                }
                CalendarSource.BIRTHDAY -> {
                    prefs.edit { putBoolean(KEY_BIRTHDAYS_VISIBLE, visible) }
                }
            }
        }

    private suspend fun ensureDefaultLocalCalendar(): List<LocalCalendarEntity> {
        val current = dao.getCalendars()
        if (current.isNotEmpty()) return current
        return defaultCalendarMutex.withLock {
            val rechecked = dao.getCalendars()
            if (rechecked.isNotEmpty()) return@withLock rechecked
            val defaultName = if (isRussianLocale()) "Личный" else "Personal"
            val defaultCalendar = LocalCalendarEntity(
                name = defaultName,
                colorArgb = DEFAULT_CALENDAR_COLOR_ARGB,
                isVisible = true,
                isDefault = true,
                isPrivate = true,
                uid = DEFAULT_CALENDAR_UID
            )
            withUidLock("$UID_LOCK_CALENDAR_PREFIX$DEFAULT_CALENDAR_UID") {
                try {
                    persistCalendarInTransaction(defaultCalendar, allowInsert = true)
                } catch (constraint: SQLiteConstraintException) {
                    val recoveredId = persistCalendarInTransaction(defaultCalendar, allowInsert = false)
                    if (recoveredId <= 0L) throw constraint
                }
            }
            dao.getCalendars()
        }
    }

    private suspend fun saveLocalCalendarInternal(calendar: LocalCalendarEntity): Long {
        val resolvedUid = resolveCalendarUid(calendar.uid, calendar.id)
        val normalized = calendar.copy(uid = resolvedUid)
        return withUidLock("$UID_LOCK_CALENDAR_PREFIX$resolvedUid") {
            try {
                persistCalendarInTransaction(normalized, allowInsert = true)
            } catch (constraint: SQLiteConstraintException) {
                val recoveredId = persistCalendarInTransaction(normalized, allowInsert = false)
                if (recoveredId > 0L) recoveredId else throw constraint
            }
        }
    }

    private suspend fun resolveEventUid(rawUid: String, localId: Long): String {
        val explicit = rawUid.trim()
        if (explicit.isNotEmpty()) return explicit
        if (localId > 0L) {
            val existingUid = dao.getEventById(localId)?.uid?.trim().orEmpty()
            if (existingUid.isNotEmpty()) return existingUid
        }
        return UUID.randomUUID().toString()
    }

    private suspend fun resolveCalendarUid(rawUid: String, localId: Long): String {
        val explicit = rawUid.trim()
        if (explicit.isNotEmpty()) return explicit
        if (localId > 0L) {
            val existingUid = dao.getCalendarById(localId)?.uid?.trim().orEmpty()
            if (existingUid.isNotEmpty()) return existingUid
        }
        return UUID.randomUUID().toString()
    }

    private suspend fun resolveTemplateUid(rawUid: String, localId: Long): String {
        val explicit = rawUid.trim()
        if (explicit.isNotEmpty()) return explicit
        if (localId > 0L) {
            val existingUid = dao.getTemplateById(localId)?.uid?.trim().orEmpty()
            if (existingUid.isNotEmpty()) return existingUid
        }
        return UUID.randomUUID().toString()
    }

    private suspend fun persistEventInTransaction(
        entity: CalendarEventEntity,
        allowInsert: Boolean
    ): Long = database.withTransaction {
        val existing = if (allowInsert) {
            val existingById = if (entity.id > 0L) dao.getEventById(entity.id) else null
            existingById ?: dao.getEventByUid(entity.uid)
        } else {
            dao.getEventByUid(entity.uid)
        }
        if (existing != null) {
            val updated = entity.copy(id = existing.id)
            dao.updateEvent(updated)
            existing.id
        } else if (allowInsert) {
            dao.insertEvent(entity.copy(id = 0L))
        } else {
            INVALID_ROW_ID
        }
    }

    private suspend fun persistCalendarInTransaction(
        entity: LocalCalendarEntity,
        allowInsert: Boolean
    ): Long = database.withTransaction {
        val existing = if (allowInsert) {
            val existingById = if (entity.id > 0L) dao.getCalendarById(entity.id) else null
            existingById ?: dao.getCalendarByUid(entity.uid)
        } else {
            dao.getCalendarByUid(entity.uid)
        }
        if (existing != null) {
            val updated = entity.copy(id = existing.id)
            dao.updateCalendar(updated)
            existing.id
        } else if (allowInsert) {
            dao.insertCalendar(entity.copy(id = 0L))
        } else {
            INVALID_ROW_ID
        }
    }

    private suspend fun persistTemplateInTransaction(
        entity: EventTemplateEntity,
        allowInsert: Boolean
    ): Long = database.withTransaction {
        val existing = if (allowInsert) {
            val existingById = if (entity.id > 0L) dao.getTemplateById(entity.id) else null
            existingById ?: dao.getTemplateByUid(entity.uid)
        } else {
            dao.getTemplateByUid(entity.uid)
        }
        if (existing != null) {
            val updated = entity.copy(id = existing.id)
            dao.updateTemplate(updated)
            existing.id
        } else if (allowInsert) {
            dao.insertTemplate(entity.copy(id = 0L))
        } else {
            INVALID_ROW_ID
        }
    }

    private suspend fun <T> withUidLock(key: String, block: suspend () -> T): T {
        val entry = synchronized(uidLockTableGuard) {
            uidLocks.getOrPut(key) { RefCountedMutex() }.also { it.waiters++ }
        }
        return try {
            entry.mutex.withLock { block() }
        } finally {
            synchronized(uidLockTableGuard) {
                entry.waiters--
                if (entry.waiters == 0 && uidLocks[key] === entry) {
                    uidLocks.remove(key)
                }
            }
        }
    }

    private fun querySystemCalendars(): List<CalendarDescriptor> {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
            CalendarContract.Calendars.VISIBLE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            CalendarContract.Calendars.IS_PRIMARY
        )
        return try {
            appContext.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.IS_PRIMARY} DESC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val result = mutableListOf<CalendarDescriptor>()
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accountIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
                val visibleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.VISIBLE)
                val accessIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
                val primaryIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.IS_PRIMARY)

                while (cursor.moveToNext()) {
                    val sysId = cursor.getLong(idIdx)
                    val displayName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val accountName = cursor.getString(accountIdx)?.trim().orEmpty()
                    val label = when {
                        displayName.isNotEmpty() -> displayName
                        accountName.isNotEmpty() -> accountName
                        else -> if (isRussianLocale()) "Календарь #$sysId" else "Calendar #$sysId"
                    }
                    val rawColor = cursor.getInt(colorIdx)
                    val color = if (rawColor != 0) rawColor else DEFAULT_CALENDAR_COLOR_ARGB
                    val defaultVisible = cursor.getInt(visibleIdx) != 0
                    val prefKey = "$KEY_SYSTEM_VISIBILITY_PREFIX$sysId"
                    val isVisible = if (prefs.contains(prefKey)) {
                        prefs.getBoolean(prefKey, defaultVisible)
                    } else {
                        defaultVisible
                    }
                    val isWritable = cursor.getInt(accessIdx) >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                    val isPrimary = cursor.getInt(primaryIdx) != 0

                    result += CalendarDescriptor(
                        id = "$SYSTEM_CALENDAR_PREFIX$sysId",
                        name = label,
                        colorArgb = color,
                        source = CalendarSource.SYSTEM,
                        isWritable = isWritable,
                        isVisible = isVisible,
                        isDefault = isPrimary,
                        localId = null,
                        systemCalendarId = sysId
                    )
                }
                result
            }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun querySystemEvents(systemColorMap: Map<Long, Int>): List<CalendarEvent> {
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.CALENDAR_ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.DURATION,
            CalendarContract.Events.EVENT_TIMEZONE,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.EXDATE,
            CalendarContract.Events.RDATE,
            CalendarContract.Events.UID_2445,
            CalendarContract.Events.DISPLAY_COLOR
        )
        val selection = "${CalendarContract.Events.DELETED} != 1"
        return try {
            appContext.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                null,
                "${CalendarContract.Events.DTSTART} ASC"
            )?.use { cursor ->
                val result = mutableListOf<CalendarEvent>()
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events._ID)
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.CALENDAR_ID)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.TITLE)
                val descIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DESCRIPTION)
                val locIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.EVENT_LOCATION)
                val startIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTSTART)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DTEND)
                val durationIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DURATION)
                val tzIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.EVENT_TIMEZONE)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.ALL_DAY)
                val rruleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.RRULE)
                val exdateIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.EXDATE)
                val rdateIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.RDATE)
                val uidIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.UID_2445)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Events.DISPLAY_COLOR)

                val defaultZone = ZoneId.systemDefault().id
                while (cursor.moveToNext()) {
                    if (cursor.isNull(startIdx)) continue
                    val eventId = cursor.getLong(idIdx)
                    val calendarId = cursor.getLong(calIdIdx)
                    val startMillis = cursor.getLong(startIdx)
                    val isAllDay = cursor.getInt(allDayIdx) != 0
                    val endMillis = resolveSystemEventEnd(
                        startMillis = startMillis,
                        rawEndMillis = if (cursor.isNull(endIdx)) null else cursor.getLong(endIdx),
                        durationSpec = cursor.getString(durationIdx),
                        isAllDay = isAllDay
                    )
                    val rawTz = cursor.getString(tzIdx)?.trim().orEmpty()
                    val timeZoneId = when {
                        isAllDay -> "UTC"
                        rawTz.isNotEmpty() -> rawTz
                        else -> defaultZone
                    }
                    val rawUid = cursor.getString(uidIdx)?.trim().orEmpty()
                    val uid = rawUid.ifEmpty { "pharos-system-$eventId" }
                    val rawColor = if (cursor.isNull(colorIdx)) 0 else cursor.getInt(colorIdx)
                    val color = if (rawColor != 0) {
                        rawColor
                    } else {
                        systemColorMap[calendarId] ?: DEFAULT_CALENDAR_COLOR_ARGB
                    }
                    val untitled = if (isRussianLocale()) "Без названия" else "Untitled"

                    result += CalendarEvent(
                        id = "$SYSTEM_EVENT_PREFIX$eventId",
                        uid = uid,
                        calendarId = "$SYSTEM_CALENDAR_PREFIX$calendarId",
                        title = cursor.getString(titleIdx)?.trim().orEmpty().ifEmpty { untitled },
                        description = cursor.getString(descIdx).orEmpty(),
                        location = cursor.getString(locIdx).orEmpty(),
                        startEpochMillis = startMillis,
                        endEpochMillis = endMillis,
                        timeZoneId = timeZoneId,
                        isAllDay = isAllDay,
                        rrule = cursor.getString(rruleIdx)?.trim()?.takeIf { it.isNotEmpty() },
                        exdates = parseRfcDateList(cursor.getString(exdateIdx), timeZoneId),
                        rdates = parseRfcDateList(cursor.getString(rdateIdx), timeZoneId),
                        reminderMinutes = null,
                        isTask = false,
                        isCompleted = false,
                        attendees = emptyList(),
                        linkedNoteId = null,
                        colorArgb = color,
                        source = CalendarSource.SYSTEM
                    )
                }
                result
            }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun queryBirthdayEvents(): List<CalendarEvent> {
        val projection = arrayOf(
            ContactsContract.Data.CONTACT_ID,
            ContactsContract.Data.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Event.START_DATE
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ? AND " +
            "${ContactsContract.CommonDataKinds.Event.TYPE} = ?"
        val selectionArgs = arrayOf(
            ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY.toString()
        )
        val isRu = isRussianLocale()

        return try {
            appContext.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val result = mutableListOf<CalendarEvent>()
                val seenContactIds = HashSet<Long>()
                val idIdx = cursor.getColumnIndexOrThrow(ContactsContract.Data.CONTACT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.Data.DISPLAY_NAME_PRIMARY)
                val dateIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Event.START_DATE)

                while (cursor.moveToNext()) {
                    val contactId = cursor.getLong(idIdx)
                    if (!seenContactIds.add(contactId)) continue
                    val displayName = cursor.getString(nameIdx)?.trim().orEmpty()
                    if (displayName.isEmpty()) continue
                    val parsed = parseBirthdayDate(cursor.getString(dateIdx)) ?: continue
                    val (birthYear, month, day) = parsed
                    val anchorYear = birthYear?.takeIf { it in 1900..2100 } ?: BIRTHDAY_ANCHOR_YEAR
                    val startDate = resolveDateInYear(month, day, anchorYear)
                    val startMillis = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    val endMillis = startDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    val title = if (isRu) "День рождения: $displayName" else "$displayName's birthday"
                    val description = birthYear?.let { year ->
                        if (isRu) "Год рождения: $year" else "Born in $year"
                    }.orEmpty()

                    result += CalendarEvent(
                        id = "$BIRTHDAY_EVENT_PREFIX$contactId",
                        uid = "pharos-birthday-$contactId",
                        calendarId = BIRTHDAY_CALENDAR_ID,
                        title = title,
                        description = description,
                        location = "",
                        startEpochMillis = startMillis,
                        endEpochMillis = endMillis,
                        timeZoneId = "UTC",
                        isAllDay = true,
                        rrule = "FREQ=YEARLY",
                        exdates = emptyList(),
                        rdates = emptyList(),
                        reminderMinutes = null,
                        isTask = false,
                        isCompleted = false,
                        attendees = emptyList(),
                        linkedNoteId = null,
                        colorArgb = BIRTHDAY_CALENDAR_COLOR_ARGB,
                        source = CalendarSource.BIRTHDAY
                    )
                }
                result
            }.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun isRussianLocale(): Boolean = Locale.getDefault().language == "ru"
}

fun CalendarEventEntity.toCalendarEvent(
    colorArgb: Int = DEFAULT_CALENDAR_COLOR_ARGB
): CalendarEvent = CalendarEvent(
    id = "$LOCAL_EVENT_PREFIX$id",
    uid = uid,
    calendarId = formatLocalCalendarId(calendarId),
    title = title,
    description = description,
    location = location,
    startEpochMillis = startEpochMillis,
    endEpochMillis = endEpochMillis,
    timeZoneId = timeZoneId,
    isAllDay = isAllDay,
    rrule = rrule?.trim()?.takeIf { it.isNotEmpty() },
    exdates = parseEpochMillisList(exdates),
    rdates = parseEpochMillisList(rdates),
    reminderMinutes = reminderMinutes,
    isTask = isTask,
    isCompleted = isCompleted,
    attendees = parseAttendeesList(attendees),
    linkedNoteId = linkedNoteId,
    colorArgb = colorArgb,
    source = CalendarSource.LOCAL
)

fun CalendarEvent.toCalendarEventEntity(
    localId: Long = parseLocalEventId(id) ?: 0L,
    localCalendarId: Long = parseLocalCalendarId(calendarId) ?: 1L
): CalendarEventEntity = CalendarEventEntity(
    id = localId.coerceAtLeast(0L),
    uid = uid.trim().ifEmpty { UUID.randomUUID().toString() },
    calendarId = localCalendarId.coerceAtLeast(1L),
    title = title.trim(),
    description = description,
    location = location.trim(),
    startEpochMillis = startEpochMillis,
    endEpochMillis = endEpochMillis.coerceAtLeast(startEpochMillis),
    timeZoneId = timeZoneId.trim().ifEmpty { "UTC" },
    isAllDay = isAllDay,
    rrule = rrule?.trim()?.takeIf { it.isNotEmpty() },
    exdates = formatEpochMillisList(exdates),
    rdates = formatEpochMillisList(rdates),
    reminderMinutes = reminderMinutes?.takeIf { it >= 0 },
    isTask = isTask,
    isCompleted = isCompleted,
    attendees = formatAttendeesList(attendees),
    linkedNoteId = linkedNoteId?.trim()?.takeIf { it.isNotEmpty() },
    systemEventId = null,
    updatedAtMillis = System.currentTimeMillis()
)

fun formatLocalCalendarId(localId: Long): String = "$LOCAL_CALENDAR_PREFIX$localId"

fun parseLocalCalendarId(calendarId: String): Long? {
    val trimmed = calendarId.trim()
    val raw = if (trimmed.startsWith(LOCAL_CALENDAR_PREFIX)) {
        trimmed.removePrefix(LOCAL_CALENDAR_PREFIX)
    } else {
        trimmed
    }
    return raw.toLongOrNull()?.takeIf { it > 0L }
}

fun parseSystemCalendarId(calendarId: String): Long? =
    calendarId.trim()
        .takeIf { it.startsWith(SYSTEM_CALENDAR_PREFIX) }
        ?.removePrefix(SYSTEM_CALENDAR_PREFIX)
        ?.toLongOrNull()
        ?.takeIf { it > 0L }

fun parseLocalEventId(eventId: String): Long? {
    val trimmed = eventId.trim()
    val raw = if (trimmed.startsWith(LOCAL_EVENT_PREFIX)) {
        trimmed.removePrefix(LOCAL_EVENT_PREFIX)
    } else {
        trimmed
    }
    return raw.toLongOrNull()?.takeIf { it > 0L }
}

private fun parseEpochMillisList(raw: String): List<Long> {
    if (raw.isBlank()) return emptyList()
    return raw.split(',')
        .mapNotNull { it.trim().toLongOrNull() }
}

private fun formatEpochMillisList(values: List<Long>): String =
    if (values.isEmpty()) "" else values.distinct().sorted().joinToString(",")

private fun parseAttendeesList(raw: String): List<String> {
    if (raw.isBlank()) return emptyList()
    return raw.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toList()
}

private fun formatAttendeesList(attendees: List<String>): String =
    attendees.asSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")

private fun resolveSystemEventEnd(
    startMillis: Long,
    rawEndMillis: Long?,
    durationSpec: String?,
    isAllDay: Boolean
): Long {
    if (rawEndMillis != null && rawEndMillis > startMillis) return rawEndMillis
    val parsedDuration = parseIsoDurationMillis(durationSpec)
    if (parsedDuration != null && parsedDuration > 0L) return startMillis + parsedDuration
    return startMillis + if (isAllDay) MILLIS_PER_DAY else MILLIS_PER_HOUR
}

private fun parseIsoDurationMillis(raw: String?): Long? {
    val spec = raw?.trim().orEmpty()
    if (spec.isEmpty()) return null
    return try {
        when {
            spec.startsWith("PT", ignoreCase = true) -> Duration.parse(spec).toMillis()
            spec.contains('T', ignoreCase = true) -> {
                val tIndex = spec.indexOf('T', ignoreCase = true)
                val periodPart = spec.substring(0, tIndex)
                val timePart = "P" + spec.substring(tIndex)
                Period.parse(periodPart).days * MILLIS_PER_DAY + Duration.parse(timePart).toMillis()
            }
            else -> Period.parse(spec).let { period ->
                (period.days + period.months * 30L + period.years * 365L) * MILLIS_PER_DAY
            }
        }
    } catch (_: DateTimeParseException) {
        null
    }
}

private fun parseRfcDateList(raw: String?, timeZoneId: String): List<Long> {
    if (raw.isNullOrBlank()) return emptyList()
    val fallbackZone = runCatchingCancellable { ZoneId.of(timeZoneId) }.getOrDefault(ZoneOffset.UTC)
    val result = mutableListOf<Long>()
    for (entry in raw.split(',')) {
        val token = entry.trim().substringAfterLast(';')
        if (token.isEmpty()) continue
        val millis = parseRfcToken(token, fallbackZone)
        if (millis != null) {
            result += millis
        }
    }
    return result
}

private fun parseRfcToken(token: String, zone: ZoneId): Long? = try {
    when {
        token.length == 8 && token.all { it.isDigit() } -> {
            LocalDate.parse(token, BASIC_DATE_FORMATTER)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        token.endsWith("Z", ignoreCase = true) && token.length == 16 -> {
            LocalDateTime.parse(token.dropLast(1).uppercase(Locale.ROOT), BASIC_DATETIME_FORMATTER)
                .toInstant(ZoneOffset.UTC)
                .toEpochMilli()
        }
        token.length == 15 && token[8].equals('T', ignoreCase = true) -> {
            LocalDateTime.parse(token.uppercase(Locale.ROOT), BASIC_DATETIME_FORMATTER)
                .atZone(zone)
                .toInstant()
                .toEpochMilli()
        }
        else -> Instant.parse(token).toEpochMilli()
    }
} catch (_: DateTimeParseException) {
    null
} catch (_: DateTimeException) {
    null
}

private fun parseBirthdayDate(raw: String?): Triple<Int?, Int, Int>? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null

    YEARLESS_ISO_DATE_REGEX.matchEntire(value)?.let { match ->
        val month = match.groupValues[1].toIntOrNull() ?: return null
        val day = match.groupValues[2].toIntOrNull() ?: return null
        return try {
            val md = MonthDay.of(month, day)
            Triple(null, md.monthValue, md.dayOfMonth)
        } catch (_: DateTimeException) {
            null
        }
    }

    val fullMatch = FULL_ISO_DATE_REGEX.matchEntire(value)
        ?: COMPACT_ISO_DATE_REGEX.matchEntire(value)
        ?: return null
    val year = fullMatch.groupValues[1].toIntOrNull() ?: return null
    val month = fullMatch.groupValues[2].toIntOrNull() ?: return null
    val day = fullMatch.groupValues[3].toIntOrNull() ?: return null
    if (year < 1) return null
    return try {
        val date = LocalDate.of(year, month, day)
        Triple(date.year, date.monthValue, date.dayOfMonth)
    } catch (_: DateTimeException) {
        null
    }
}

private fun resolveDateInYear(month: Int, day: Int, year: Int): LocalDate {
    if (month == FEBRUARY && day == LEAP_DAY && !java.time.Year.isLeap(year.toLong())) {
        return LocalDate.of(year, FEBRUARY, NON_LEAP_FALLBACK_DAY)
    }
    return LocalDate.of(year, month, day)
}
