package team.pharos.calendar.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.os.ConfigurationCompat
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.calendar.BuildConfig
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.IcsCodec
import team.pharos.common.SafFileHelper
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.interop.PharosInteropRouter

private const val EVENT_DETAIL_SHARED_DIR_NAME = "shared"
private const val EVENT_DETAIL_SHARED_CACHE_MAX_AGE_MS = 5L * 60L * 1000L
private const val EVENT_DETAIL_FALLBACK_ICS_BASE_NAME = "event"
private const val EVENT_DETAIL_ICS_EXTENSION = ".ics"
private const val EVENT_DETAIL_ICS_MIME_TYPE = "text/calendar"
private const val EVENT_DETAIL_MAX_ICS_FILENAME_BASE_LENGTH = 48
private const val EVENT_DETAIL_GEO_URI_PREFIX = "geo:0,0?q="
private const val EVENT_DETAIL_ALPHA_MASK_SHIFT = 24
private const val EVENT_DETAIL_ACTION_DEBOUNCE_MS = 600L
private const val EVENT_DETAIL_INTEROP_DEBOUNCE_MS = 750L

private val EventDetailSharedCacheCleanupScope by lazy {
    CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
private val EventDetailUnsafeFilenameRegex = Regex("[^A-Za-z0-9_-]+")
private val EventDetailColorIndicatorWidth by lazy { 6.dp }
private val EventDetailColorIndicatorHeight by lazy { 28.dp }
private val EventDetailBadgeDotSize by lazy { 7.dp }
private val EventDetailBadgeIconSize by lazy { 12.dp }
private val EventDetailTaskIconSize by lazy { 22.dp }

private class EventDetailActionThrottle {
    private var lastActionMs = 0L
    private var lastCreateNoteMs = 0L
    private var lastInteropMs = 0L
    private var lastShareMs = 0L
    private var lastMapsMs = 0L

    fun allowAction(): Boolean = check(lastActionMs, EVENT_DETAIL_ACTION_DEBOUNCE_MS) { lastActionMs = it }
    fun markAction() { lastActionMs = SystemClock.elapsedRealtime() }
    fun allowCreateNote(): Boolean = check(lastCreateNoteMs, EVENT_DETAIL_INTEROP_DEBOUNCE_MS) { lastCreateNoteMs = it }
    fun allowInterop(): Boolean = check(lastInteropMs, EVENT_DETAIL_INTEROP_DEBOUNCE_MS) { lastInteropMs = it }
    fun allowShare(): Boolean = check(lastShareMs, EVENT_DETAIL_ACTION_DEBOUNCE_MS) { lastShareMs = it }
    fun allowMaps(): Boolean = check(lastMapsMs, EVENT_DETAIL_ACTION_DEBOUNCE_MS) { lastMapsMs = it }

    private inline fun check(lastMs: Long, windowMs: Long, update: (Long) -> Unit): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastMs < windowMs) return false
        update(now)
        return true
    }
}

@Composable
fun EventDetailSheetContent(
    occurrence: ExpandedOccurrence,
    calendarName: String?,
    onToggleTask: (CalendarEvent) -> Unit,
    onEdit: (CalendarEvent) -> Unit,
    onDuplicate: (CalendarEvent) -> Unit,
    onDelete: (CalendarEvent) -> Unit,
    onDismiss: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val displayZone = remember { ZoneId.systemDefault() }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }

    val event = occurrence.event
    val isLocal = event.source == CalendarSource.LOCAL
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        if (eventDetailHasOpaqueAlpha(event.colorArgb)) Color(event.colorArgb) else fallbackColor
    }

    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val sourceLabel = stringResource(eventDetailSourceLabelResId(event.source))
    val badgeLabel = remember(calendarName, sourceLabel) {
        calendarName?.trim()?.takeIf { it.isNotEmpty() } ?: sourceLabel
    }
    val allDayLabel = stringResource(R.string.calendar_all_day)
    val copiedMessage = stringResource(R.string.snackbar_copied)
    val locationLabel = stringResource(R.string.event_detail_location)
    val noMapsMessage = stringResource(R.string.event_detail_no_maps_app)
    val shareChooserTitle = stringResource(R.string.event_detail_share_chooser)
    val shareFailedMessage = stringResource(R.string.event_detail_share_failed)
    val createNoteLabel = stringResource(R.string.event_detail_create_note)
    val notesNotInstalledMessage = stringResource(R.string.event_detail_notes_not_installed)
    val sendViaMessagesLabel = stringResource(R.string.event_detail_send_via_messages)
    val messagesNotInstalledMessage = stringResource(R.string.event_detail_messages_not_installed)
    val openClockAlarmsLabel = stringResource(R.string.event_detail_open_clock_alarms)
    val clockNotInstalledMessage = stringResource(R.string.event_detail_clock_not_installed)

    val schedule = remember(occurrence, displayZone, locale, use24Hour, allDayLabel) {
        eventDetailFormatSchedule(occurrence, displayZone, locale, use24Hour, allDayLabel)
    }
    val recurrenceSummary = remember(event.rrule, isRu, locale) {
        eventDetailFormatRecurrenceSummary(event.rrule, isRu, locale)
    }
    val reminderSpec = remember(event.reminderMinutes) {
        eventDetailClassifyReminder(event.reminderMinutes)
    }
    val reminderLabel = eventDetailFormatReminderLabel(reminderSpec)
    val hasReminder = reminderSpec.unit != EventDetailReminderUnit.NONE
    val showReminderRow = eventDetailShouldShowReminderRow(event.reminderMinutes, event.source)
    val trimmedLocation = remember(event.location) { event.location.trim() }
    val cleanAttendees = remember(event.attendees) { eventDetailCleanAttendees(event.attendees) }
    val trimmedDescription = remember(event.description) { event.description.trim() }

    var showDeleteConfirm by remember(occurrence.instanceKey) { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    val throttle = remember { EventDetailActionThrottle() }

    val appContextForCleanup = remember(context) { context.applicationContext ?: context }
    DisposableEffect(appContextForCleanup) {
        onDispose { scheduleEventDetailIcsCacheCleanup(appContextForCleanup, delayMs = 0L) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.xs, bottom = PharosSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        EventDetailHeader(
            title = titleText,
            accentColor = accentColor,
            badgeLabel = badgeLabel,
            isReadOnly = !isLocal,
            isCompletedTask = event.isTask && event.isCompleted,
            onDismiss = onDismiss
        )

        if (event.isTask) {
            EventDetailTaskCompletionRow(
                isCompleted = event.isCompleted,
                isWritable = isLocal,
                onToggle = { if (throttle.allowAction()) onToggleTask(event) }
            )
        }

        EventDetailCard(
            schedule = schedule,
            recurrenceSummary = recurrenceSummary,
            showReminderRow = showReminderRow,
            reminderLabel = reminderLabel,
            hasReminder = hasReminder,
            location = trimmedLocation,
            attendees = cleanAttendees,
            description = trimmedDescription,
            onCopyLocation = {
                haptics.tick()
                copyEventDetailTextToClipboard(context, locationLabel, trimmedLocation, copiedMessage, onShowMessage)
            },
            onOpenLocation = {
                if (!throttle.allowMaps()) return@EventDetailCard
                haptics.tick()
                openEventDetailLocationInMaps(context, trimmedLocation, noMapsMessage, onShowMessage)
            }
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        EventDetailActionBar(
            isLocal = isLocal,
            isSharing = isSharing,
            createNoteLabel = createNoteLabel,
            sendViaMessagesLabel = sendViaMessagesLabel,
            openClockAlarmsLabel = openClockAlarmsLabel,
            onCreateNote = {
                if (!throttle.allowCreateNote()) return@EventDetailActionBar
                haptics.tick()
                val noteBody = eventDetailBuildNoteBody(schedule, trimmedLocation, trimmedDescription)
                val opened = PharosInteropRouter.createNote(
                    context,
                    title = titleText,
                    body = noteBody,
                    tags = "event",
                    label = "Event",
                    contactRef = null
                )
                if (!opened) onShowMessage(notesNotInstalledMessage)
            },
            onSendViaMessages = {
                if (!throttle.allowInterop()) return@EventDetailActionBar
                haptics.tick()
                val summaryText = eventDetailBuildShareSummary(titleText, schedule, trimmedLocation, trimmedDescription)
                if (!PharosInteropRouter.composeSms(context, body = summaryText)) {
                    onShowMessage(messagesNotInstalledMessage)
                }
            },
            onOpenClockAlarms = {
                if (!throttle.allowInterop()) return@EventDetailActionBar
                haptics.tick()
                if (!PharosInteropRouter.openClockTab(context, "alarms")) {
                    onShowMessage(clockNotInstalledMessage)
                }
            },
            onShare = {
                if (isSharing || !throttle.allowShare()) return@EventDetailActionBar
                haptics.tick()
                isSharing = true
                val appContext = context.applicationContext ?: context
                scope.launch {
                    var targetFile: File? = null
                    var shared = false
                    try {
                        writeEventDetailIcsForShare(appContext, event).fold(
                            onSuccess = { prepared ->
                                targetFile = prepared.file
                                shared = launchEventDetailIcsShareChooser(
                                    context = context,
                                    uri = prepared.uri,
                                    subject = titleText,
                                    chooserTitle = shareChooserTitle,
                                    errorMessage = shareFailedMessage,
                                    onShowMessage = onShowMessage
                                )
                            },
                            onFailure = { onShowMessage(shareFailedMessage) }
                        )
                    } finally {
                        isSharing = false
                        if (!shared) {
                            targetFile?.let { file ->
                                withContext(NonCancellable + Dispatchers.IO) {
                                    runCatching { file.delete() }
                                }
                            }
                        } else {
                            scheduleEventDetailIcsCacheCleanup(appContext, EVENT_DETAIL_SHARED_CACHE_MAX_AGE_MS)
                        }
                    }
                }
            },
            onEdit = { if (throttle.allowAction()) onEdit(event) },
            onDuplicate = { if (throttle.allowAction()) onDuplicate(event) },
            onDeleteClick = {
                if (showDeleteConfirm) return@EventDetailActionBar
                haptics.tick()
                showDeleteConfirm = true
            }
        )
    }

    if (showDeleteConfirm) {
        EventDetailDeleteConfirmDialog(
            title = titleText,
            onConfirm = {
                throttle.markAction()
                showDeleteConfirm = false
                onDelete(event)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun EventDetailHeader(
    title: String,
    accentColor: Color,
    badgeLabel: String,
    isReadOnly: Boolean,
    isCompletedTask: Boolean,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .width(EventDetailColorIndicatorWidth)
                .height(EventDetailColorIndicatorHeight)
                .clip(EventDetailPillShape)
                .background(accentColor)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (isCompletedTask) TextDecoration.LineThrough else TextDecoration.None
                ),
                color = if (isCompletedTask) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.semantics { heading() }
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                EventDetailMetadataBadge(label = badgeLabel, dotColor = accentColor)
                if (isReadOnly) {
                    EventDetailMetadataBadge(
                        label = stringResource(R.string.event_detail_read_only),
                        icon = Icons.Rounded.Lock
                    )
                }
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EventDetailMetadataBadge(
    label: String,
    dotColor: Color? = null,
    icon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .clip(EventDetailPillShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .border(EventDetailCardBorderWidth, PharosTheme.colors.hairline, EventDetailPillShape)
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(EventDetailBadgeDotSize)
                    .clip(EventDetailPillShape)
                    .background(dotColor)
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EventDetailBadgeIconSize)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun EventDetailTaskCompletionRow(
    isCompleted: Boolean,
    isWritable: Boolean,
    onToggle: () -> Unit
) {
    val label = stringResource(
        if (isCompleted) R.string.event_detail_task_done else R.string.event_detail_task_open
    )
    val containerColor = if (isCompleted) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
    val border = if (isCompleted) null else BorderStroke(EventDetailCardBorderWidth, PharosTheme.colors.hairline)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(EventDetailControlShape)
            .toggleable(
                value = isCompleted,
                enabled = isWritable,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            ),
        shape = EventDetailControlShape,
        color = containerColor,
        border = border,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Icon(
                imageVector = if (isCompleted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isCompleted) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(EventDetailTaskIconSize)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (isCompleted) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun EventDetailDeleteConfirmDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmTriggered by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!confirmTriggered) onDismiss() },
        title = {
            Text(
                text = stringResource(R.string.event_detail_delete_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = stringResource(R.string.event_detail_delete_message, title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    if (confirmTriggered) return@Button
                    confirmTriggered = true
                    onConfirm()
                },
                enabled = !confirmTriggered,
                shape = EventDetailControlShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.event_detail_delete_confirm),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!confirmTriggered) onDismiss() },
                enabled = !confirmTriggered,
                shape = EventDetailControlShape,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.event_detail_cancel),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

internal fun eventDetailHasOpaqueAlpha(colorArgb: Int): Boolean =
    (colorArgb ushr EVENT_DETAIL_ALPHA_MASK_SHIFT) != 0

internal fun eventDetailSourceLabelResId(source: CalendarSource): Int = when (source) {
    CalendarSource.LOCAL -> R.string.event_detail_source_local
    CalendarSource.SYSTEM -> R.string.event_detail_source_system
    CalendarSource.BIRTHDAY -> R.string.event_detail_source_birthday
}

internal fun eventDetailBuildNoteBody(
    schedule: EventDetailSchedule,
    location: String,
    description: String
): String = buildList {
    add(schedule.primaryLine)
    schedule.secondaryLine?.takeIf { it.isNotBlank() }?.let(::add)
    if (location.isNotEmpty()) add(location)
    if (description.isNotEmpty()) add(description)
}.joinToString("\n")

internal fun eventDetailBuildShareSummary(
    title: String,
    schedule: EventDetailSchedule,
    location: String,
    description: String
): String = buildList {
    add(title)
    add(schedule.primaryLine)
    schedule.secondaryLine?.takeIf { it.isNotBlank() }?.let(::add)
    if (location.isNotEmpty()) add(location)
    if (description.isNotEmpty()) add(description)
}.joinToString("\n")

internal fun eventDetailSanitizeIcsFileName(rawTitle: String): String {
    val sanitized = rawTitle
        .replace(EventDetailUnsafeFilenameRegex, "_")
        .trim('_', '-')
        .take(EVENT_DETAIL_MAX_ICS_FILENAME_BASE_LENGTH)
        .trim('_', '-')
    val base = sanitized.ifEmpty { EVENT_DETAIL_FALLBACK_ICS_BASE_NAME }
    return "$base$EVENT_DETAIL_ICS_EXTENSION"
}

private fun scheduleEventDetailIcsCacheCleanup(
    appContext: Context,
    delayMs: Long
) {
    val clampedDelayMs = delayMs.coerceAtLeast(0L)
    EventDetailSharedCacheCleanupScope.launch {
        if (clampedDelayMs > 0L) delay(clampedDelayMs)
        runCatching {
            val sharedDir = File(appContext.cacheDir, EVENT_DETAIL_SHARED_DIR_NAME)
            SafFileHelper.cleanupSharedCache(sharedDir, EVENT_DETAIL_SHARED_CACHE_MAX_AGE_MS)
        }
    }
}

private data class PreparedEventDetailIcsShare(
    val file: File,
    val uri: Uri
)

private suspend fun writeEventDetailIcsForShare(
    context: Context,
    event: CalendarEvent
): Result<PreparedEventDetailIcsShare> = withContext(Dispatchers.IO) {
    var targetFile: File? = null
    var prepared = false
    try {
        val payload = IcsCodec.serialize(listOf(event))
        val sharedDir = File(context.cacheDir, EVENT_DETAIL_SHARED_DIR_NAME)
        if (!sharedDir.exists() && !sharedDir.mkdirs() && !sharedDir.isDirectory) {
            return@withContext Result.failure(IOException("Unable to create shared cache directory"))
        }
        runCatching {
            SafFileHelper.cleanupSharedCache(sharedDir, EVENT_DETAIL_SHARED_CACHE_MAX_AGE_MS)
        }
        val canonicalDir = sharedDir.canonicalFile
        val resolvedTarget = File(canonicalDir, eventDetailSanitizeIcsFileName(event.title)).canonicalFile
        val expectedPrefix = canonicalDir.path + File.separator
        if (!resolvedTarget.path.startsWith(expectedPrefix)) {
            return@withContext Result.failure(SecurityException("Resolved ICS path escapes shared directory"))
        }
        targetFile = resolvedTarget
        resolvedTarget.writeBytes(payload)
        val authority = "${BuildConfig.APPLICATION_ID}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, resolvedTarget)
        prepared = true
        Result.success(PreparedEventDetailIcsShare(file = resolvedTarget, uri = uri))
    } catch (ce: CancellationException) {
        throw ce
    } catch (ex: Exception) {
        Result.failure(ex)
    } finally {
        if (!prepared) {
            targetFile?.let { file -> runCatching { file.delete() } }
        }
    }
}

private fun launchEventDetailIcsShareChooser(
    context: Context,
    uri: Uri,
    subject: String,
    chooserTitle: String,
    errorMessage: String,
    onShowMessage: (String) -> Unit
): Boolean {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = EVENT_DETAIL_ICS_MIME_TYPE
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        clipData = ClipData.newRawUri(subject, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return runCatching {
        context.startActivity(chooser)
    }.onFailure {
        onShowMessage(errorMessage)
    }.isSuccess
}

private fun copyEventDetailTextToClipboard(
    context: Context,
    label: String,
    text: String,
    copiedMessage: String,
    onShowMessage: (String) -> Unit
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    if (clipboard != null) {
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        onShowMessage(copiedMessage)
    }
}

private fun openEventDetailLocationInMaps(
    context: Context,
    location: String,
    errorMessage: String,
    onShowMessage: (String) -> Unit
) {
    val geoUri = Uri.parse("$EVENT_DETAIL_GEO_URI_PREFIX${Uri.encode(location)}")
    val intent = Intent(Intent.ACTION_VIEW, geoUri)
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        onShowMessage(errorMessage)
    }
}
