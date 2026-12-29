package team.pharos.calendar.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ControlPointDuplicate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.humanSummary
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

internal const val EVENT_DETAIL_MINUTES_PER_HOUR = 60
internal const val EVENT_DETAIL_MINUTES_PER_DAY = 1440

private const val EVENT_DETAIL_DATE_PATTERN_SINGLE = "EEE, d MMMM yyyy"
private const val EVENT_DETAIL_DATE_PATTERN_RANGE = "EEE, d MMM yyyy"
private const val EVENT_DETAIL_TIME_PATTERN_24H = "HH:mm"
private const val EVENT_DETAIL_TIME_PATTERN_12H = "h:mm a"
private const val EVENT_DETAIL_MAX_FORMATTER_CACHE_SIZE = 48
private const val EVENT_DETAIL_STACK_FONT_SCALE = 1.5f
private const val EVENT_DETAIL_DANGER_BORDER_ALPHA = 0.45f
private const val EVENT_DETAIL_CARD_ALPHA_DARK = 0.55f
private const val EVENT_DETAIL_CARD_ALPHA_LIGHT = 0.65f

internal val EventDetailPillShape by lazy { RoundedCornerShape(PharosCornerRadius.pill) }
internal val EventDetailControlShape by lazy { RoundedCornerShape(PharosCornerRadius.control) }
internal val EventDetailSurfaceShape by lazy { RoundedCornerShape(PharosCornerRadius.surface) }
internal val EventDetailChipShape by lazy { RoundedCornerShape(PharosCornerRadius.chip) }
internal val EventDetailCardBorderWidth by lazy { 0.5.dp }

private val EventDetailIconSize by lazy { 18.dp }
private val EventDetailActionIconSize by lazy { 18.dp }
private val EventDetailShareSpinnerSize by lazy { 16.dp }
private val EventDetailShareSpinnerStroke by lazy { 2.dp }
private val EventDetailRowDividerIndent by lazy {
    PharosSpacing.md + EventDetailIconSize + PharosSpacing.sm
}
private val EventDetailFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

@Immutable
internal data class EventDetailSchedule(
    val primaryLine: String,
    val secondaryLine: String? = null,
    val useTabularOnPrimary: Boolean = false
)

internal enum class EventDetailReminderUnit {
    NONE,
    AT_START,
    MINUTES,
    HOURS,
    DAYS
}

@Immutable
internal data class EventDetailReminderSpec(
    val unit: EventDetailReminderUnit,
    val amount: Int = 0
)

internal enum class EventDetailPrimaryAction {
    EDIT,
    DUPLICATE,
    OPEN_IN_NOTES,
    DELETE,
    SHARE_ICS
}

internal fun eventDetailPrimaryActions(isLocal: Boolean): List<EventDetailPrimaryAction> =
    if (isLocal) {
        listOf(
            EventDetailPrimaryAction.EDIT,
            EventDetailPrimaryAction.DUPLICATE,
            EventDetailPrimaryAction.OPEN_IN_NOTES,
            EventDetailPrimaryAction.DELETE
        )
    } else {
        listOf(
            EventDetailPrimaryAction.OPEN_IN_NOTES,
            EventDetailPrimaryAction.SHARE_ICS
        )
    }

internal fun eventDetailShouldStackActionsVertically(fontScale: Float): Boolean =
    fontScale >= EVENT_DETAIL_STACK_FONT_SCALE

internal fun eventDetailClassifyReminder(reminderMinutes: Int?): EventDetailReminderSpec = when {
    reminderMinutes == null || reminderMinutes < 0 ->
        EventDetailReminderSpec(EventDetailReminderUnit.NONE)
    reminderMinutes == 0 ->
        EventDetailReminderSpec(EventDetailReminderUnit.AT_START)
    reminderMinutes % EVENT_DETAIL_MINUTES_PER_DAY == 0 ->
        EventDetailReminderSpec(EventDetailReminderUnit.DAYS, reminderMinutes / EVENT_DETAIL_MINUTES_PER_DAY)
    reminderMinutes % EVENT_DETAIL_MINUTES_PER_HOUR == 0 ->
        EventDetailReminderSpec(EventDetailReminderUnit.HOURS, reminderMinutes / EVENT_DETAIL_MINUTES_PER_HOUR)
    else ->
        EventDetailReminderSpec(EventDetailReminderUnit.MINUTES, reminderMinutes)
}

internal fun eventDetailShouldShowReminderRow(
    reminderMinutes: Int?,
    source: CalendarSource
): Boolean {
    val hasReminder = eventDetailClassifyReminder(reminderMinutes).unit != EventDetailReminderUnit.NONE
    return hasReminder || source == CalendarSource.LOCAL
}

internal fun eventDetailFormatRecurrenceSummary(
    rrule: String?,
    isRu: Boolean,
    locale: Locale
): String {
    val raw = rrule?.trim()?.takeIf { it.isNotEmpty() } ?: return ""
    return humanSummary(raw, isRu).trim().eventDetailTitleCaseFirst(locale)
}

internal fun eventDetailCleanAttendees(attendees: List<String>): List<String> =
    attendees.map { it.trim() }.filter { it.isNotEmpty() }

@Composable
internal fun eventDetailFormatReminderLabel(reminderSpec: EventDetailReminderSpec): String =
    when (reminderSpec.unit) {
        EventDetailReminderUnit.NONE -> stringResource(R.string.event_detail_reminder_none)
        EventDetailReminderUnit.AT_START -> stringResource(R.string.event_detail_reminder_at_start)
        EventDetailReminderUnit.DAYS -> stringResource(R.string.event_detail_reminder_days, reminderSpec.amount)
        EventDetailReminderUnit.HOURS -> stringResource(R.string.event_detail_reminder_hours, reminderSpec.amount)
        EventDetailReminderUnit.MINUTES -> stringResource(R.string.event_detail_reminder_minutes, reminderSpec.amount)
    }

internal fun eventDetailFormatSchedule(
    occurrence: ExpandedOccurrence,
    displayZone: ZoneId,
    locale: Locale,
    use24Hour: Boolean,
    allDayLabel: String
): EventDetailSchedule {
    val singleDateFormatter = eventDetailCachedFormatter(EVENT_DETAIL_DATE_PATTERN_SINGLE, locale)
    val rangeDateFormatter = eventDetailCachedFormatter(EVENT_DETAIL_DATE_PATTERN_RANGE, locale)

    if (occurrence.isAllDay) {
        val eventZone = eventDetailResolveZoneId(occurrence.event.timeZoneId, displayZone)
        val startDate = Instant.ofEpochMilli(occurrence.startEpochMillis)
            .atZone(eventZone)
            .toLocalDate()
        val endDate = if (occurrence.endEpochMillis > occurrence.startEpochMillis) {
            val endZdt = Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(eventZone)
            if (endZdt.toLocalTime() == LocalTime.MIDNIGHT) endZdt.toLocalDate().minusDays(1L)
            else endZdt.toLocalDate()
        } else {
            startDate
        }
        val dateText = if (occurrence.isMultiDay || endDate.isAfter(startDate)) {
            val startText = startDate.format(rangeDateFormatter).eventDetailTitleCaseFirst(locale)
            val endText = endDate.format(rangeDateFormatter).eventDetailTitleCaseFirst(locale)
            "$startText – $endText"
        } else {
            startDate.format(singleDateFormatter).eventDetailTitleCaseFirst(locale)
        }
        return EventDetailSchedule(
            primaryLine = dateText,
            secondaryLine = allDayLabel,
            useTabularOnPrimary = false
        )
    }

    val timePattern = if (use24Hour) EVENT_DETAIL_TIME_PATTERN_24H else EVENT_DETAIL_TIME_PATTERN_12H
    val timeFormatter = eventDetailCachedFormatter(timePattern, locale)
    val startZdt = Instant.ofEpochMilli(occurrence.startEpochMillis).atZone(displayZone)
    val hasEnd = occurrence.endEpochMillis > occurrence.startEpochMillis
    val endZdt = Instant.ofEpochMilli(occurrence.endEpochMillis).atZone(displayZone)
    val spansMultipleDays = hasEnd && (
        occurrence.isMultiDay || endZdt.toLocalDate().isAfter(startZdt.toLocalDate())
        )

    return if (spansMultipleDays) {
        val startDateText = startZdt.format(rangeDateFormatter).eventDetailTitleCaseFirst(locale)
        val endDateText = endZdt.format(rangeDateFormatter).eventDetailTitleCaseFirst(locale)
        val startTimeText = startZdt.format(timeFormatter)
        val endTimeText = endZdt.format(timeFormatter)
        EventDetailSchedule(
            primaryLine = "$startDateText · $startTimeText",
            secondaryLine = "– $endDateText · $endTimeText",
            useTabularOnPrimary = true
        )
    } else {
        val dateText = startZdt.format(singleDateFormatter).eventDetailTitleCaseFirst(locale)
        val startTimeText = startZdt.format(timeFormatter)
        val timeRange = if (hasEnd) "$startTimeText – ${endZdt.format(timeFormatter)}" else startTimeText
        EventDetailSchedule(
            primaryLine = dateText,
            secondaryLine = timeRange,
            useTabularOnPrimary = false
        )
    }
}

internal fun eventDetailResolveZoneId(rawZoneId: String, fallback: ZoneId): ZoneId {
    val trimmed = rawZoneId.trim()
    if (trimmed.isEmpty()) return fallback
    return runCatching { ZoneId.of(trimmed) }.getOrDefault(fallback)
}

private fun eventDetailCachedFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    EventDetailFormatterCache[key]?.let { return it }
    if (EventDetailFormatterCache.size >= EVENT_DETAIL_MAX_FORMATTER_CACHE_SIZE) {
        EventDetailFormatterCache.clear()
    }
    return EventDetailFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

private fun String.eventDetailTitleCaseFirst(locale: Locale): String = replaceFirstChar { ch ->
    if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
}

@Composable
internal fun EventDetailCard(
    schedule: EventDetailSchedule,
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
    val cardAlpha = if (PharosTheme.colors.isDark) {
        EVENT_DETAIL_CARD_ALPHA_DARK
    } else {
        EVENT_DETAIL_CARD_ALPHA_LIGHT
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = EventDetailSurfaceShape,
        color = PharosTheme.colors.surfaceSubtle.copy(alpha = cardAlpha),
        border = BorderStroke(EventDetailCardBorderWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            EventDetailIconRow(
                icon = Icons.Rounded.Schedule,
                iconContentDescription = stringResource(R.string.event_detail_when)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = schedule.primaryLine,
                        style = if (schedule.useTabularOnPrimary) {
                            PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium)
                        } else {
                            MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!schedule.secondaryLine.isNullOrBlank()) {
                        Text(
                            text = schedule.secondaryLine,
                            style = PharosTextStyles.tabularNumberBody,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (recurrenceSummary.isNotBlank()) {
                PharosInsetDivider(startIndent = EventDetailRowDividerIndent)
                EventDetailIconRow(
                    icon = Icons.Rounded.Repeat,
                    iconContentDescription = stringResource(R.string.event_detail_recurrence)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EventDetailSectionLabel(stringResource(R.string.event_detail_recurrence))
                        Text(
                            text = recurrenceSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (showReminderRow) {
                PharosInsetDivider(startIndent = EventDetailRowDividerIndent)
                EventDetailIconRow(
                    icon = Icons.Rounded.Notifications,
                    iconContentDescription = stringResource(R.string.event_detail_reminder)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        EventDetailSectionLabel(stringResource(R.string.event_detail_reminder))
                        Text(
                            text = reminderLabel,
                            style = PharosTextStyles.tabularNumberBody,
                            color = if (hasReminder) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (location.isNotEmpty()) {
                PharosInsetDivider(startIndent = EventDetailRowDividerIndent)
                EventDetailLocationRow(
                    location = location,
                    onCopy = onCopyLocation,
                    onOpenInMaps = onOpenLocation
                )
            }

            if (attendees.isNotEmpty()) {
                PharosInsetDivider(startIndent = EventDetailRowDividerIndent)
                EventDetailAttendeesRow(attendees = attendees)
            }

            if (description.isNotEmpty()) {
                PharosInsetDivider(startIndent = EventDetailRowDividerIndent)
                EventDetailIconRow(
                    icon = Icons.Rounded.Description,
                    iconContentDescription = stringResource(R.string.event_detail_notes)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                        EventDetailSectionLabel(stringResource(R.string.event_detail_notes))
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
private fun EventDetailSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun EventDetailIconRow(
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
                .size(EventDetailIconSize)
        )
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
        trailing?.invoke()
    }
}

@Composable
private fun EventDetailLocationRow(
    location: String,
    onCopy: () -> Unit,
    onOpenInMaps: () -> Unit
) {
    EventDetailIconRow(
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
                        modifier = Modifier.size(EventDetailIconSize)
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
                        modifier = Modifier.size(EventDetailIconSize)
                    )
                }
            }
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            EventDetailSectionLabel(stringResource(R.string.event_detail_location))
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
private fun EventDetailAttendeesRow(attendees: List<String>) {
    EventDetailIconRow(
        icon = Icons.Rounded.Group,
        iconContentDescription = stringResource(R.string.event_detail_attendees)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            EventDetailSectionLabel(stringResource(R.string.event_detail_attendees))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                attendees.forEach { attendee ->
                    Box(
                        modifier = Modifier
                            .clip(EventDetailChipShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(
                                width = EventDetailCardBorderWidth,
                                color = PharosTheme.colors.hairline,
                                shape = EventDetailChipShape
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
internal fun EventDetailActionBar(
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
    val stackVertically = eventDetailShouldStackActionsVertically(LocalDensity.current.fontScale)
    val editLabel = stringResource(R.string.event_detail_edit)
    val duplicateLabel = stringResource(R.string.event_detail_duplicate)
    val deleteLabel = stringResource(R.string.event_detail_delete)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        if (isLocal) {
            EventDetailActionPair(
                stackVertically = stackVertically,
                first = { itemModifier ->
                    Button(
                        onClick = onEdit,
                        shape = EventDetailControlShape,
                        contentPadding = buttonPadding,
                        modifier = itemModifier.heightIn(min = PharosSpacing.minTouchTarget)
                    ) {
                        EventDetailActionButtonLabel(Icons.Rounded.Edit, editLabel)
                    }
                },
                second = { itemModifier ->
                    EventDetailOutlinedActionButton(
                        icon = Icons.Rounded.ControlPointDuplicate,
                        label = duplicateLabel,
                        contentPadding = buttonPadding,
                        onClick = onDuplicate,
                        modifier = itemModifier
                    )
                }
            )
            EventDetailActionPair(
                stackVertically = stackVertically,
                first = { itemModifier ->
                    EventDetailOutlinedActionButton(
                        icon = Icons.Rounded.Description,
                        label = createNoteLabel,
                        contentPadding = buttonPadding,
                        onClick = onCreateNote,
                        modifier = itemModifier
                    )
                },
                second = { itemModifier ->
                    EventDetailOutlinedActionButton(
                        icon = Icons.Rounded.DeleteOutline,
                        label = deleteLabel,
                        contentPadding = buttonPadding,
                        onClick = onDeleteClick,
                        isDanger = true,
                        modifier = itemModifier
                    )
                }
            )
            PharosInsetDivider()
            EventDetailShareActionButton(
                isSharing = isSharing,
                contentPadding = buttonPadding,
                onClick = onShare,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            EventDetailActionPair(
                stackVertically = stackVertically,
                first = { itemModifier ->
                    EventDetailOutlinedActionButton(
                        icon = Icons.Rounded.Description,
                        label = createNoteLabel,
                        contentPadding = buttonPadding,
                        onClick = onCreateNote,
                        modifier = itemModifier
                    )
                },
                second = { itemModifier ->
                    EventDetailShareActionButton(
                        isSharing = isSharing,
                        contentPadding = buttonPadding,
                        onClick = onShare,
                        modifier = itemModifier
                    )
                }
            )
            PharosInsetDivider()
        }

        EventDetailOutlinedActionButton(
            icon = Icons.Rounded.Sms,
            label = sendViaMessagesLabel,
            contentPadding = buttonPadding,
            onClick = onSendViaMessages,
            modifier = Modifier.fillMaxWidth()
        )
        EventDetailOutlinedActionButton(
            icon = Icons.Rounded.Alarm,
            label = openClockAlarmsLabel,
            contentPadding = buttonPadding,
            onClick = onOpenClockAlarms,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun EventDetailActionPair(
    stackVertically: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    if (stackVertically) {
        first(Modifier.fillMaxWidth())
        second(Modifier.fillMaxWidth())
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    }
}

@Composable
private fun EventDetailOutlinedActionButton(
    icon: ImageVector,
    label: String,
    contentPadding: PaddingValues,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDanger: Boolean = false
) {
    val buttonModifier = modifier.heightIn(min = PharosSpacing.minTouchTarget)
    if (isDanger) {
        OutlinedButton(
            onClick = onClick,
            shape = EventDetailControlShape,
            border = BorderStroke(
                width = 1.dp,
                color = PharosTheme.colors.danger.copy(alpha = EVENT_DETAIL_DANGER_BORDER_ALPHA)
            ),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = PharosTheme.colors.danger),
            contentPadding = contentPadding,
            modifier = buttonModifier
        ) {
            EventDetailActionButtonLabel(icon = icon, label = label)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = EventDetailControlShape,
            contentPadding = contentPadding,
            modifier = buttonModifier
        ) {
            EventDetailActionButtonLabel(icon = icon, label = label)
        }
    }
}

@Composable
private fun EventDetailActionButtonLabel(icon: ImageVector, label: String) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        modifier = Modifier.size(EventDetailActionIconSize)
    )
    Spacer(modifier = Modifier.width(PharosSpacing.xs))
    Text(
        text = label,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun EventDetailShareActionButton(
    isSharing: Boolean,
    contentPadding: PaddingValues,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = !isSharing,
        shape = EventDetailControlShape,
        contentPadding = contentPadding,
        modifier = modifier.heightIn(min = PharosSpacing.minTouchTarget)
    ) {
        if (isSharing) {
            CircularProgressIndicator(
                modifier = Modifier.size(EventDetailShareSpinnerSize),
                strokeWidth = EventDetailShareSpinnerStroke,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Share,
                contentDescription = null,
                modifier = Modifier.size(EventDetailActionIconSize)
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
}
