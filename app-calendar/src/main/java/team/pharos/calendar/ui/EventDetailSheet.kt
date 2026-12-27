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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ControlPointDuplicate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalDensity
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
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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
import team.pharos.calendar.core.humanSummary
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.PharosInteropRouter

private const val SHARED_DIR_NAME = "shared"
private const val SHARED_CACHE_MAX_AGE_MS = 5L * 60L * 1000L
private val SharedCacheCleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private const val FALLBACK_ICS_BASE_NAME = "event"
private const val ICS_EXTENSION = ".ics"
private const val ICS_MIME_TYPE = "text/calendar"
private const val MAX_ICS_FILENAME_BASE_LENGTH = 48
private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 1440
private const val GEO_URI_PREFIX = "geo:0,0?q="
private const val ALPHA_MASK_SHIFT = 24
private const val DATE_PATTERN_SINGLE = "EEE, d MMMM yyyy"
private const val DATE_PATTERN_RANGE = "EEE, d MMM yyyy"
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"

private val UNSAFE_FILENAME_REGEX = Regex("[^A-Za-z0-9_-]+")

private val ColorIndicatorWidth = 6.dp
private val ColorIndicatorHeight = 28.dp
private val DetailIconSize = 18.dp
private val BadgeIconSize = 12.dp
private val ActionIconSize = 18.dp
private val TaskIconSize = 22.dp
private val ShareSpinnerSize = 16.dp
private val ShareSpinnerStroke = 2.dp
private val CardBorderWidth = 0.5.dp
private val ActionButtonMinHeight = PharosSpacing.minTouchTarget
private val DetailRowDividerIndent = PharosSpacing.md + DetailIconSize + PharosSpacing.sm
private const val ACTION_DEBOUNCE_MS = 600L
private const val CREATE_NOTE_DEBOUNCE_MS = 750L
private const val MAX_FORMATTER_CACHE_SIZE = 48

private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val DetailFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

private fun cachedDetailFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    DetailFormatterCache[key]?.let { return it }
    if (DetailFormatterCache.size >= MAX_FORMATTER_CACHE_SIZE) {
        DetailFormatterCache.clear()
    }
    return DetailFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

@Immutable
private data class FormattedSchedule(
    val primaryLine: String,
    val secondaryLine: String? = null,
    val useTabularOnPrimary: Boolean = false
)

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
        if ((event.colorArgb ushr ALPHA_MASK_SHIFT) == 0) fallbackColor else Color(event.colorArgb)
    }

    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val sourceLabel = stringResource(sourceLabelResId(event.source))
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
        formatEventSchedule(occurrence, displayZone, locale, use24Hour, allDayLabel)
    }
    val recurrenceSummary = remember(event.rrule, isRu) {
        event.rrule?.takeIf { it.isNotBlank() }?.let { humanSummary(it, isRu) }.orEmpty()
    }
    val reminderLabel = formatReminderMinutes(event.reminderMinutes)
    val showReminderRow = event.reminderMinutes != null || event.source != CalendarSource.BIRTHDAY
    val trimmedLocation = remember(event.location) { event.location.trim() }
    val cleanAttendees = remember(event.attendees) {
        event.attendees.map { it.trim() }.filter { it.isNotEmpty() }
    }
    val trimmedDescription = remember(event.description) { event.description.trim() }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var lastActionMs by remember { mutableLongStateOf(0L) }
    var lastCreateNoteMs by remember { mutableLongStateOf(0L) }
    var lastInteropActionMs by remember { mutableLongStateOf(0L) }
    var lastShareMs by remember { mutableLongStateOf(0L) }
    var lastMapsOpenMs by remember { mutableLongStateOf(0L) }

    val appContextForCleanup = remember(context) { context.applicationContext ?: context }
    DisposableEffect(appContextForCleanup) {
        onDispose {
            scheduleIcsSharedCacheCleanup(appContextForCleanup, delayMs = 0L)
        }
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
            TaskCompletionRow(
                isCompleted = event.isCompleted,
                isWritable = isLocal,
                onToggle = {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastActionMs < ACTION_DEBOUNCE_MS) return@TaskCompletionRow
                    lastActionMs = now
                    onToggleTask(event)
                }
            )
        }

        EventDetailCard(
            schedule = schedule,
            recurrenceSummary = recurrenceSummary,
            showReminderRow = showReminderRow,
            reminderLabel = reminderLabel,
            hasReminder = event.reminderMinutes != null,
            location = trimmedLocation,
            attendees = cleanAttendees,
            description = trimmedDescription,
            onCopyLocation = {
                haptics.tick()
                copyTextToClipboard(
                    context = context,
                    label = locationLabel,
                    text = trimmedLocation,
                    copiedMessage = copiedMessage,
                    onShowMessage = onShowMessage
                )
            },
            onOpenLocation = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastMapsOpenMs < ACTION_DEBOUNCE_MS) return@EventDetailCard
                lastMapsOpenMs = now
                haptics.tick()
                openLocationInMaps(
                    context = context,
                    location = trimmedLocation,
                    errorMessage = noMapsMessage,
                    onShowMessage = onShowMessage
                )
            }
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        EventActionBar(
            isLocal = isLocal,
            isSharing = isSharing,
            createNoteLabel = createNoteLabel,
            sendViaMessagesLabel = sendViaMessagesLabel,
            openClockAlarmsLabel = openClockAlarmsLabel,
            onCreateNote = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastCreateNoteMs < CREATE_NOTE_DEBOUNCE_MS) return@EventActionBar
                lastCreateNoteMs = now
                haptics.tick()
                val noteBody = buildList {
                    add(schedule.primaryLine)
                    schedule.secondaryLine?.takeIf { it.isNotBlank() }?.let(::add)
                    if (trimmedLocation.isNotEmpty()) add(trimmedLocation)
                    if (trimmedDescription.isNotEmpty()) add(trimmedDescription)
                }.joinToString("\n")
                val opened = PharosInteropRouter.createNote(
                    context,
                    title = titleText,
                    body = noteBody,
                    tags = "event",
                    label = "Event",
                    contactRef = null
                )
                if (!opened) {
                    onShowMessage(notesNotInstalledMessage)
                }
            },
            onSendViaMessages = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastInteropActionMs < CREATE_NOTE_DEBOUNCE_MS) return@EventActionBar
                lastInteropActionMs = now
                haptics.tick()
                val summaryText = buildList {
                    add(titleText)
                    add(schedule.primaryLine)
                    schedule.secondaryLine?.takeIf { it.isNotBlank() }?.let(::add)
                    if (trimmedLocation.isNotEmpty()) add(trimmedLocation)
                    if (trimmedDescription.isNotEmpty()) add(trimmedDescription)
                }.joinToString("\n")
                val opened = PharosInteropRouter.composeSms(context, body = summaryText)
                if (!opened) {
                    onShowMessage(messagesNotInstalledMessage)
                }
            },
            onOpenClockAlarms = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastInteropActionMs < CREATE_NOTE_DEBOUNCE_MS) return@EventActionBar
                lastInteropActionMs = now
                haptics.tick()
                val opened = PharosInteropRouter.openClockTab(context, "alarms")
                if (!opened) {
                    onShowMessage(clockNotInstalledMessage)
                }
            },
            onShare = {
                val now = SystemClock.elapsedRealtime()
                if (isSharing || now - lastShareMs < ACTION_DEBOUNCE_MS) return@EventActionBar
                lastShareMs = now
                haptics.tick()
                isSharing = true
                val appContext = context.applicationContext ?: context
                scope.launch {
                    var targetFile: File? = null
                    var shared = false
                    try {
                        val result = writeEventIcsForShare(appContext, event)
                        result.fold(
                            onSuccess = { prepared ->
                                targetFile = prepared.file
                                shared = launchIcsShareChooser(
                                    context = context,
                                    uri = prepared.uri,
                                    subject = titleText,
                                    chooserTitle = shareChooserTitle,
                                    errorMessage = shareFailedMessage,
                                    onShowMessage = onShowMessage
                                )
                            },
                            onFailure = {
                                onShowMessage(shareFailedMessage)
                            }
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
                            scheduleIcsSharedCacheCleanup(
                                appContext = appContext,
                                delayMs = SHARED_CACHE_MAX_AGE_MS
                            )
                        }
                    }
                }
            },
            onEdit = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastActionMs < ACTION_DEBOUNCE_MS) return@EventActionBar
                lastActionMs = now
                onEdit(event)
            },
            onDuplicate = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastActionMs < ACTION_DEBOUNCE_MS) return@EventActionBar
                lastActionMs = now
                onDuplicate(event)
            },
            onDeleteClick = {
                if (showDeleteConfirm) return@EventActionBar
                haptics.tick()
                showDeleteConfirm = true
            }
        )
    }

    if (showDeleteConfirm) {
        DeleteEventConfirmDialog(
            title = titleText,
            onConfirm = {
                lastActionMs = SystemClock.elapsedRealtime()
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
                .width(ColorIndicatorWidth)
                .height(ColorIndicatorHeight)
                .clip(PillShape)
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
                MetadataBadge(
                    label = badgeLabel,
                    dotColor = accentColor
                )
                if (isReadOnly) {
                    MetadataBadge(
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
private fun MetadataBadge(
    label: String,
    dotColor: Color? = null,
    icon: ImageVector? = null
) {
    Row(
        modifier = Modifier
            .clip(PillShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .border(
                width = CardBorderWidth,
                color = PharosTheme.colors.hairline,
                shape = PillShape
            )
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dotColor != null) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(PillShape)
                    .background(dotColor)
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(BadgeIconSize)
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
private fun TaskCompletionRow(
    isCompleted: Boolean,
    isWritable: Boolean,
    onToggle: () -> Unit
) {
    val label = stringResource(
        if (isCompleted) R.string.event_detail_task_done else R.string.event_detail_task_open
    )
    val containerColor = if (isCompleted) {
        PharosTheme.colors.accentSoft
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    val border = if (isCompleted) {
        null
    } else {
        BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(ControlShape)
            .toggleable(
                value = isCompleted,
                enabled = isWritable,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            ),
        shape = ControlShape,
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
                imageVector = if (isCompleted) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.RadioButtonUnchecked
                },
                contentDescription = null,
                tint = if (isCompleted) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(TaskIconSize)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.Medium
                ),
                color = if (isCompleted) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun EventDetailCard(
    schedule: FormattedSchedule,
    recurrenceSummary: String,
    showReminderRow: Boolean,
    reminderLabel: String,
    hasReminder: Boolean,
    location: String,
    attendees: List<String>,
    description: String,
    onCopyLocation: () -> Unit,
    onOpenLocation: () -> Unit
) {
    val border = BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SurfaceShape,
        color = PharosTheme.colors.surfaceSubtle.copy(
            alpha = if (PharosTheme.colors.isDark) 0.55f else 0.65f
        ),
        border = border,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DetailIconRow(
                icon = Icons.Rounded.Schedule,
                iconContentDescription = stringResource(R.string.event_detail_when)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = schedule.primaryLine,
                        style = if (schedule.useTabularOnPrimary) {
                            PharosTextStyles.tabularNumberBody.copy(
                                fontWeight = FontWeight.Medium
                            )
                        } else {
                            MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Medium
                            )
                        },
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!schedule.secondaryLine.isNullOrBlank()) {
                        Text(
                            text = schedule.secondaryLine,
                            style = PharosTextStyles.tabularNumberBody,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (recurrenceSummary.isNotBlank()) {
                PharosInsetDivider(startIndent = DetailRowDividerIndent)
                DetailIconRow(
                    icon = Icons.Rounded.Repeat,
                    iconContentDescription = stringResource(R.string.event_detail_recurrence)
                ) {
                    Text(
                        text = recurrenceSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (showReminderRow) {
                PharosInsetDivider(startIndent = DetailRowDividerIndent)
                DetailIconRow(
                    icon = Icons.Rounded.Notifications,
                    iconContentDescription = stringResource(R.string.event_detail_reminder)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.event_detail_reminder),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = reminderLabel,
                            style = PharosTextStyles.tabularNumberBody,
                            color = if (hasReminder) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            if (location.isNotEmpty()) {
                PharosInsetDivider(startIndent = DetailRowDividerIndent)
                LocationDetailRow(
                    location = location,
                    onCopy = onCopyLocation,
                    onOpenInMaps = onOpenLocation
                )
            }

            if (attendees.isNotEmpty()) {
                PharosInsetDivider(startIndent = DetailRowDividerIndent)
                AttendeesDetailRow(attendees = attendees)
            }

            if (description.isNotEmpty()) {
                PharosInsetDivider(startIndent = DetailRowDividerIndent)
                DetailIconRow(
                    icon = Icons.Rounded.Description,
                    iconContentDescription = stringResource(R.string.event_detail_notes)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                        Text(
                            text = stringResource(R.string.event_detail_notes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SelectionContainer {
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailIconRow(
    icon: ImageVector,
    iconContentDescription: String?,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = if (trailing != null) PharosSpacing.xxs else PharosSpacing.md,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = iconContentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(DetailIconSize)
        )
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
        trailing?.invoke()
    }
}

@Composable
private fun LocationDetailRow(
    location: String,
    onCopy: () -> Unit,
    onOpenInMaps: () -> Unit
) {
    DetailIconRow(
        icon = Icons.Rounded.LocationOn,
        iconContentDescription = stringResource(R.string.event_detail_location),
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.event_detail_copy_location),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(DetailIconSize)
                    )
                }
                IconButton(
                    onClick = onOpenInMaps,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = stringResource(R.string.event_detail_open_maps),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(DetailIconSize)
                    )
                }
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.event_detail_location),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SelectionContainer {
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
private fun AttendeesDetailRow(attendees: List<String>) {
    DetailIconRow(
        icon = Icons.Rounded.Group,
        iconContentDescription = stringResource(R.string.event_detail_attendees)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            Text(
                text = stringResource(R.string.event_detail_attendees),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                attendees.forEach { attendee ->
                    Box(
                        modifier = Modifier
                            .clip(ChipShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(
                                width = CardBorderWidth,
                                color = PharosTheme.colors.hairline,
                                shape = ChipShape
                            )
                            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
                    ) {
                        Text(
                            text = attendee,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EventActionBar(
    isLocal: Boolean,
    isSharing: Boolean,
    createNoteLabel: String,
    sendViaMessagesLabel: String,
    openClockAlarmsLabel: String,
    onCreateNote: () -> Unit,
    onSendViaMessages: () -> Unit,
    onOpenClockAlarms: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val buttonPadding = PaddingValues(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
    val stackVertically = LocalDensity.current.fontScale >= 1.5f

    val interopButton: @Composable (ImageVector, String, () -> Unit) -> Unit = { icon, label, onClick ->
        OutlinedButton(
            onClick = onClick,
            shape = ControlShape,
            contentPadding = buttonPadding,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = ActionButtonMinHeight)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(ActionIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = label,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (!isLocal) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            OutlinedButton(
                onClick = onShare,
                enabled = !isSharing,
                shape = ControlShape,
                contentPadding = buttonPadding,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = ActionButtonMinHeight)
            ) {
                ShareButtonContent(isSharing = isSharing)
            }
            interopButton(Icons.Rounded.Description, createNoteLabel, onCreateNote)
            interopButton(Icons.Rounded.Sms, sendViaMessagesLabel, onSendViaMessages)
            interopButton(Icons.Rounded.Alarm, openClockAlarmsLabel, onOpenClockAlarms)
        }
        return
    }

    val editButton: @Composable (Modifier) -> Unit = { btnModifier ->
        Button(
            onClick = onEdit,
            shape = ControlShape,
            contentPadding = buttonPadding,
            modifier = btnModifier.heightIn(min = ActionButtonMinHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = null,
                modifier = Modifier.size(ActionIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.event_detail_edit),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    val shareButton: @Composable (Modifier) -> Unit = { btnModifier ->
        OutlinedButton(
            onClick = onShare,
            enabled = !isSharing,
            shape = ControlShape,
            contentPadding = buttonPadding,
            modifier = btnModifier.heightIn(min = ActionButtonMinHeight)
        ) {
            ShareButtonContent(isSharing = isSharing)
        }
    }

    val duplicateButton: @Composable (Modifier) -> Unit = { btnModifier ->
        OutlinedButton(
            onClick = onDuplicate,
            shape = ControlShape,
            contentPadding = buttonPadding,
            modifier = btnModifier.heightIn(min = ActionButtonMinHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.ControlPointDuplicate,
                contentDescription = null,
                modifier = Modifier.size(ActionIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.event_detail_duplicate),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    val deleteButton: @Composable (Modifier) -> Unit = { btnModifier ->
        OutlinedButton(
            onClick = onDeleteClick,
            shape = ControlShape,
            border = BorderStroke(
                width = 1.dp,
                color = PharosTheme.colors.danger.copy(alpha = 0.45f)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = PharosTheme.colors.danger
            ),
            contentPadding = buttonPadding,
            modifier = btnModifier.heightIn(min = ActionButtonMinHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = null,
                modifier = Modifier.size(ActionIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.event_detail_delete),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        if (stackVertically) {
            editButton(Modifier.fillMaxWidth())
            shareButton(Modifier.fillMaxWidth())
            duplicateButton(Modifier.fillMaxWidth())
            deleteButton(Modifier.fillMaxWidth())
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                editButton(Modifier.weight(1f))
                shareButton(Modifier.weight(1f))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                duplicateButton(Modifier.weight(1f))
                deleteButton(Modifier.weight(1f))
            }
        }
        interopButton(Icons.Rounded.Description, createNoteLabel, onCreateNote)
        interopButton(Icons.Rounded.Sms, sendViaMessagesLabel, onSendViaMessages)
        interopButton(Icons.Rounded.Alarm, openClockAlarmsLabel, onOpenClockAlarms)
    }
}

@Composable
private fun ShareButtonContent(isSharing: Boolean) {
    if (isSharing) {
        CircularProgressIndicator(
            modifier = Modifier.size(ShareSpinnerSize),
            strokeWidth = ShareSpinnerStroke,
            color = MaterialTheme.colorScheme.primary
        )
    } else {
        Icon(
            imageVector = Icons.Rounded.Share,
            contentDescription = null,
            modifier = Modifier.size(ActionIconSize)
        )
    }
    Spacer(modifier = Modifier.width(PharosSpacing.xs))
    Text(
        text = stringResource(R.string.event_detail_share_ics),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun DeleteEventConfirmDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmTriggered by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!confirmTriggered) onDismiss()
        },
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
                shape = ControlShape,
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
                onClick = {
                    if (!confirmTriggered) onDismiss()
                },
                enabled = !confirmTriggered,
                shape = ControlShape,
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

private fun sourceLabelResId(source: CalendarSource): Int = when (source) {
    CalendarSource.LOCAL -> R.string.event_detail_source_local
    CalendarSource.SYSTEM -> R.string.event_detail_source_system
    CalendarSource.BIRTHDAY -> R.string.event_detail_source_birthday
}

@Composable
private fun formatReminderMinutes(reminderMinutes: Int?): String = when {
    reminderMinutes == null -> stringResource(R.string.event_detail_reminder_none)
    reminderMinutes <= 0 -> stringResource(R.string.event_detail_reminder_at_start)
    reminderMinutes % MINUTES_PER_DAY == 0 -> stringResource(
        R.string.event_detail_reminder_days,
        reminderMinutes / MINUTES_PER_DAY
    )
    reminderMinutes % MINUTES_PER_HOUR == 0 -> stringResource(
        R.string.event_detail_reminder_hours,
        reminderMinutes / MINUTES_PER_HOUR
    )
    else -> stringResource(R.string.event_detail_reminder_minutes, reminderMinutes)
}

private fun formatEventSchedule(
    occurrence: ExpandedOccurrence,
    displayZone: ZoneId,
    locale: Locale,
    use24Hour: Boolean,
    allDayLabel: String
): FormattedSchedule {
    val singleDateFormatter = cachedDetailFormatter(DATE_PATTERN_SINGLE, locale)
    val rangeDateFormatter = cachedDetailFormatter(DATE_PATTERN_RANGE, locale)

    if (occurrence.isAllDay) {
        val eventZone = resolveZoneId(occurrence.event.timeZoneId, displayZone)
        val startDate = Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(eventZone).toLocalDate()
        val endDate = if (occurrence.endEpochMillis > occurrence.startEpochMillis) {
            val endZdt = Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(eventZone)
            if (endZdt.toLocalTime() == LocalTime.MIDNIGHT) {
                endZdt.toLocalDate().minusDays(1L)
            } else {
                endZdt.toLocalDate()
            }
        } else {
            startDate
        }
        val dateText = if (occurrence.isMultiDay || endDate.isAfter(startDate)) {
            val startText = startDate.format(rangeDateFormatter).titleCaseFirst(locale)
            val endText = endDate.format(rangeDateFormatter).titleCaseFirst(locale)
            "$startText – $endText"
        } else {
            startDate.format(singleDateFormatter).titleCaseFirst(locale)
        }
        return FormattedSchedule(
            primaryLine = dateText,
            secondaryLine = allDayLabel,
            useTabularOnPrimary = false
        )
    }

    val timePattern = if (use24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H
    val timeFormatter = cachedDetailFormatter(timePattern, locale)
    val startZdt = Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(displayZone)
    val hasEnd = occurrence.endEpochMillis > occurrence.startEpochMillis
    val endZdt = Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(displayZone)
    val spansMultipleDays = hasEnd && (
        occurrence.isMultiDay || endZdt.toLocalDate().isAfter(startZdt.toLocalDate())
        )

    return if (spansMultipleDays) {
        val startDateText = startZdt.format(rangeDateFormatter).titleCaseFirst(locale)
        val endDateText = endZdt.format(rangeDateFormatter).titleCaseFirst(locale)
        val startTimeText = startZdt.format(timeFormatter)
        val endTimeText = endZdt.format(timeFormatter)
        FormattedSchedule(
            primaryLine = "$startDateText · $startTimeText",
            secondaryLine = "– $endDateText · $endTimeText",
            useTabularOnPrimary = true
        )
    } else {
        val dateText = startZdt.format(singleDateFormatter).titleCaseFirst(locale)
        val startTimeText = startZdt.format(timeFormatter)
        val timeRange = if (hasEnd) {
            "$startTimeText – ${endZdt.format(timeFormatter)}"
        } else {
            startTimeText
        }
        FormattedSchedule(
            primaryLine = dateText,
            secondaryLine = timeRange,
            useTabularOnPrimary = false
        )
    }
}

private fun resolveZoneId(rawZoneId: String, fallback: ZoneId): ZoneId {
    val trimmed = rawZoneId.trim()
    if (trimmed.isEmpty()) return fallback
    return runCatching { ZoneId.of(trimmed) }.getOrDefault(fallback)
}

private fun String.titleCaseFirst(locale: Locale): String = replaceFirstChar { ch ->
    if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
}

private fun scheduleIcsSharedCacheCleanup(
    appContext: Context,
    delayMs: Long
) {
    val clampedDelayMs = delayMs.coerceAtLeast(0L)
    SharedCacheCleanupScope.launch {
        if (clampedDelayMs > 0L) {
            delay(clampedDelayMs)
        }
        runCatching {
            val sharedDir = File(appContext.cacheDir, SHARED_DIR_NAME)
            SafFileHelper.cleanupSharedCache(sharedDir, SHARED_CACHE_MAX_AGE_MS)
        }
    }
}

private data class PreparedIcsShare(
    val file: File,
    val uri: Uri
)

private suspend fun writeEventIcsForShare(
    context: Context,
    event: CalendarEvent
): Result<PreparedIcsShare> = withContext(Dispatchers.IO) {
    var targetFile: File? = null
    var prepared = false
    try {
        val payload = IcsCodec.serialize(listOf(event))
        val sharedDir = File(context.cacheDir, SHARED_DIR_NAME)
        if (!sharedDir.exists() && !sharedDir.mkdirs() && !sharedDir.isDirectory) {
            return@withContext Result.failure(IOException("Unable to create shared cache directory"))
        }
        runCatching {
            SafFileHelper.cleanupSharedCache(sharedDir, SHARED_CACHE_MAX_AGE_MS)
        }
        val canonicalDir = sharedDir.canonicalFile
        val resolvedTarget = File(canonicalDir, sanitizeIcsFileName(event.title)).canonicalFile
        val expectedPrefix = canonicalDir.path + File.separator
        if (!resolvedTarget.path.startsWith(expectedPrefix)) {
            return@withContext Result.failure(SecurityException("Resolved ICS path escapes shared directory"))
        }
        targetFile = resolvedTarget
        resolvedTarget.writeBytes(payload)
        val authority = "${BuildConfig.APPLICATION_ID}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, resolvedTarget)
        prepared = true
        Result.success(PreparedIcsShare(file = resolvedTarget, uri = uri))
    } catch (ce: CancellationException) {
        throw ce
    } catch (ex: Exception) {
        Result.failure(ex)
    } finally {
        if (!prepared) {
            targetFile?.let { file ->
                runCatching { file.delete() }
            }
        }
    }
}

private fun sanitizeIcsFileName(rawTitle: String): String {
    val sanitized = rawTitle
        .replace(UNSAFE_FILENAME_REGEX, "_")
        .trim('_', '-')
        .take(MAX_ICS_FILENAME_BASE_LENGTH)
        .trim('_', '-')
    val base = sanitized.ifEmpty { FALLBACK_ICS_BASE_NAME }
    return "$base$ICS_EXTENSION"
}

private fun launchIcsShareChooser(
    context: Context,
    uri: Uri,
    subject: String,
    chooserTitle: String,
    errorMessage: String,
    onShowMessage: (String) -> Unit
): Boolean {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = ICS_MIME_TYPE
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

private fun copyTextToClipboard(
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

private fun openLocationInMaps(
    context: Context,
    location: String,
    errorMessage: String,
    onShowMessage: (String) -> Unit
) {
    val geoUri = Uri.parse("$GEO_URI_PREFIX${Uri.encode(location)}")
    val intent = Intent(Intent.ACTION_VIEW, geoUri)
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        onShowMessage(errorMessage)
    }
}
