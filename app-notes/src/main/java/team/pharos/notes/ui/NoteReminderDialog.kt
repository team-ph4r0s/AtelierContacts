package team.pharos.notes.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.reminder.NoteReminderPreset
import team.pharos.notes.reminder.NoteReminderScheduler

private val ReminderHairlineWidth = 0.5.dp
private const val REMINDER_TIME_24H_PATTERN = "HH:mm"
private const val REMINDER_TIME_12H_PATTERN = "h:mm a"
private const val REMINDER_SHORT_DATE_PATTERN = "d MMM"
private const val REMINDER_FULL_DATE_PATTERN = "d MMM yyyy"
private const val DEFAULT_CUSTOM_LEAD_MILLIS = 60L * 60_000L
private const val CHECKLIST_DRAG_SWAP_RATIO = 0.65f

private val EditorChecklistLineRegex =
    Regex("""^[ \t]*(?:[-*+][ \t]+)?\[([ xX])](?:[ \t]+(.*)|[ \t]*)$""")
private val EditorFenceOpenRegex =
    Regex("""^[ \t]*(`{3,}|~{3,}).*$""")

internal fun formatReminderCompactLabel(
    context: Context,
    triggerAtMillis: Long,
    locale: Locale = Locale.getDefault(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    if (triggerAtMillis <= 0L) return ""
    val use24Hour = DateFormat.is24HourFormat(context)
    val timePattern = if (use24Hour) REMINDER_TIME_24H_PATTERN else REMINDER_TIME_12H_PATTERN
    val timeFormatter = DateTimeFormatter.ofPattern(timePattern, locale)
    val target = Instant.ofEpochMilli(triggerAtMillis).atZone(zoneId)
    val today = LocalDate.now(zoneId)
    val date = target.toLocalDate()
    val timeText = timeFormatter.format(target)
    return when {
        date == today -> timeText
        date.year == today.year -> {
            val dateText = DateTimeFormatter.ofPattern(REMINDER_SHORT_DATE_PATTERN, locale).format(date)
            "$dateText, $timeText"
        }
        else -> {
            val dateText = DateTimeFormatter.ofPattern(REMINDER_FULL_DATE_PATTERN, locale).format(date)
            "$dateText, $timeText"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteReminderDialog(
    currentReminderAtMillis: Long?,
    onScheduleReminder: (Long) -> Unit,
    onClearReminder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val zoneId = remember { ZoneId.systemDefault() }
    val use24Hour = remember(context, configuration) { DateFormat.is24HourFormat(context) }

    val nowMillis = remember { System.currentTimeMillis() }
    val activeReminderMillis = currentReminderAtMillis?.takeIf { it > nowMillis }

    val preset1hMillis = remember(nowMillis, zoneId) {
        NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.IN_1_HOUR, nowMillis, zoneId)
    }
    val presetEveningMillis = remember(nowMillis, zoneId) {
        NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.THIS_EVENING_19, nowMillis, zoneId)
    }
    val presetTomorrowMillis = remember(nowMillis, zoneId) {
        NoteReminderScheduler.computePresetTriggerMillis(NoteReminderPreset.TOMORROW_MORNING_9, nowMillis, zoneId)
    }

    var pendingTriggerMillis by remember { mutableStateOf<Long?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    val initialCustomZoned = remember(activeReminderMillis, nowMillis, zoneId) {
        val seedMillis = activeReminderMillis ?: (nowMillis + DEFAULT_CUSTOM_LEAD_MILLIS)
        Instant.ofEpochMilli(seedMillis).atZone(zoneId)
    }
    var pickedDate by remember { mutableStateOf(initialCustomZoned.toLocalDate()) }
    var pickedTime by remember { mutableStateOf(initialCustomZoned.toLocalTime().withSecond(0).withNano(0)) }
    var inlineErrorRes by remember { mutableStateOf<Int?>(null) }
    var showPermissionNotice by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val pending = pendingTriggerMillis
        pendingTriggerMillis = null
        if (pending != null) {
            if (granted) {
                showPermissionNotice = false
                onScheduleReminder(pending)
            } else {
                haptics.warning()
                showPermissionNotice = true
            }
        }
    }

    fun requestSchedule(triggerAtMillis: Long) {
        if (triggerAtMillis <= System.currentTimeMillis()) {
            haptics.warning()
            inlineErrorRes = R.string.notes_reminder_past_time_error
            return
        }
        inlineErrorRes = null
        val needsRuntimePermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        if (needsRuntimePermission) {
            pendingTriggerMillis = triggerAtMillis
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            showPermissionNotice = false
            onScheduleReminder(triggerAtMillis)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.notes_reminder_dialog_title),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            ) {
                if (activeReminderMillis != null) {
                    val formattedCurrent = remember(activeReminderMillis, locale, use24Hour, zoneId) {
                        formatReminderCompactLabel(context, activeReminderMillis, locale, zoneId)
                    }
                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        color = PharosTheme.colors.accentSoft,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = PharosTheme.colors.accentInk,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.notes_reminder_current_label, formattedCurrent),
                                style = MaterialTheme.typography.labelLarge,
                                color = PharosTheme.colors.accentInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                ReminderOptionRow(
                    icon = Icons.Rounded.Schedule,
                    label = stringResource(R.string.notes_reminder_preset_1h),
                    trailingHint = formatReminderCompactLabel(context, preset1hMillis, locale, zoneId),
                    onClick = {
                        haptics.tick()
                        val fresh = NoteReminderScheduler.computePresetTriggerMillis(
                            NoteReminderPreset.IN_1_HOUR,
                            System.currentTimeMillis(),
                            zoneId,
                        )
                        requestSchedule(fresh)
                    },
                )
                ReminderOptionRow(
                    icon = Icons.Rounded.Schedule,
                    label = stringResource(R.string.notes_reminder_preset_evening),
                    trailingHint = formatReminderCompactLabel(context, presetEveningMillis, locale, zoneId),
                    onClick = {
                        haptics.tick()
                        val fresh = NoteReminderScheduler.computePresetTriggerMillis(
                            NoteReminderPreset.THIS_EVENING_19,
                            System.currentTimeMillis(),
                            zoneId,
                        )
                        requestSchedule(fresh)
                    },
                )
                ReminderOptionRow(
                    icon = Icons.Rounded.Schedule,
                    label = stringResource(R.string.notes_reminder_preset_tomorrow),
                    trailingHint = formatReminderCompactLabel(context, presetTomorrowMillis, locale, zoneId),
                    onClick = {
                        haptics.tick()
                        val fresh = NoteReminderScheduler.computePresetTriggerMillis(
                            NoteReminderPreset.TOMORROW_MORNING_9,
                            System.currentTimeMillis(),
                            zoneId,
                        )
                        requestSchedule(fresh)
                    },
                )

                HorizontalDivider(thickness = ReminderHairlineWidth, color = PharosTheme.colors.hairline)

                ReminderOptionRow(
                    icon = Icons.Rounded.Event,
                    label = stringResource(R.string.notes_reminder_pick_custom),
                    trailingHint = null,
                    onClick = {
                        haptics.tick()
                        inlineErrorRes = null
                        showDatePicker = true
                    },
                )

                inlineErrorRes?.let { errorRes ->
                    Text(
                        text = stringResource(errorRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.padding(top = PharosSpacing.xxs),
                    )
                }

                if (showPermissionNotice) {
                    Text(
                        text = stringResource(R.string.notes_reminder_permission_needed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = PharosSpacing.xxs),
                    )
                }
            }
        },
        confirmButton = {
            if (currentReminderAtMillis != null) {
                TextButton(
                    onClick = {
                        haptics.tick()
                        onClearReminder()
                    },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_reminder_clear),
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_editor_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        dismissButton = if (currentReminderAtMillis != null) {
            {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_editor_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            null
        },
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = pickedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosenDate = datePickerState.selectedDateMillis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        } ?: pickedDate
                        pickedDate = chosenDate
                        showDatePicker = false
                        showTimePicker = true
                    },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_reminder_confirm),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_editor_cancel),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        ) {
            DatePicker(state = datePickerState, showModeToggle = true)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = pickedTime.hour,
            initialMinute = pickedTime.minute,
            is24Hour = use24Hour,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = {
                Text(
                    text = stringResource(R.string.notes_reminder_pick_time_title),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosenTime = LocalTime.of(timePickerState.hour, timePickerState.minute)
                        pickedTime = chosenTime
                        showTimePicker = false
                        val triggerMillis = pickedDate
                            .atTime(chosenTime)
                            .atZone(zoneId)
                            .toInstant()
                            .toEpochMilli()
                        requestSchedule(triggerMillis)
                    },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_reminder_confirm),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTimePicker = false },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_editor_cancel),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            },
        )
    }
}

@Composable
private fun ReminderOptionRow(
    icon: ImageVector,
    label: String,
    trailingHint: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!trailingHint.isNullOrEmpty()) {
            Text(
                text = trailingHint,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private data class EditorChecklistEntry(
    val text: String,
    val checked: Boolean,
)

private fun extractEditorChecklistEntries(markdown: String): List<EditorChecklistEntry> {
    if (markdown.isEmpty()) return emptyList()
    val entries = ArrayList<EditorChecklistEntry>()
    var activeFenceChar: Char? = null
    var activeFenceLen = 0
    for (line in markdown.lineSequence()) {
        if (activeFenceChar != null) {
            val trimmed = line.trimStart(' ', '\t')
            var count = 0
            while (count < trimmed.length && trimmed[count] == activeFenceChar) {
                count++
            }
            if (count >= activeFenceLen && trimmed.substring(count).all { it == ' ' || it == '\t' }) {
                activeFenceChar = null
                activeFenceLen = 0
            }
            continue
        }
        val fenceMatch = EditorFenceOpenRegex.matchEntire(line)
        if (fenceMatch != null) {
            val marker = fenceMatch.groupValues[1]
            activeFenceChar = marker[0]
            activeFenceLen = marker.length
            continue
        }
        val match = EditorChecklistLineRegex.matchEntire(line) ?: continue
        val marker = match.groupValues[1]
        val text = match.groupValues[2].trim()
        entries.add(
            EditorChecklistEntry(
                text = text,
                checked = marker == "x" || marker == "X",
            ),
        )
    }
    return entries
}

@Composable
internal fun EditorChecklistReorderSection(
    bodyText: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onMoveChecklistItem: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = remember(bodyText) { extractEditorChecklistEntries(bodyText) }
    if (entries.size < 2) return

    val haptics = rememberPharosHaptics()
    val latestCount by rememberUpdatedState(entries.size)
    val latestOnMove by rememberUpdatedState(onMoveChecklistItem)
    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val cardShape = RoundedCornerShape(PharosCornerRadius.control)
    val hairlineBorder = BorderStroke(ReminderHairlineWidth, PharosTheme.colors.hairline)

    Surface(
        shape = cardShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = hairlineBorder,
        modifier = modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xs),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(cardShape)
                    .clickable(role = Role.Button, onClick = onToggleExpanded)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            ) {
                Icon(
                    imageVector = Icons.Rounded.SwapVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.notes_editor_checklist_reorder),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = entries.size.toString(),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.notes_editor_checklist_reorder_done else R.string.notes_editor_checklist_reorder,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (expanded) {
                HorizontalDivider(thickness = ReminderHairlineWidth, color = PharosTheme.colors.hairline)
                val dragHandleDesc = stringResource(R.string.notes_list_drag_handle_cd)
                val moveUpDesc = stringResource(R.string.notes_editor_checklist_move_up)
                val moveDownDesc = stringResource(R.string.notes_editor_checklist_move_down)

                Column(modifier = Modifier.fillMaxWidth()) {
                    entries.forEachIndexed { index, entry ->
                        var rowHeightPx by remember { mutableFloatStateOf(0f) }
                        val isDragged = draggedIndex == index
                        val rowBg = if (isDragged) PharosTheme.colors.accentSoft else Color.Transparent

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragged) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragged) dragOffsetY else 0f
                                }
                                .background(rowBg)
                                .onSizeChanged { rowHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                                .heightIn(min = PharosSpacing.minTouchTarget)
                                .padding(end = PharosSpacing.xxs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(PharosSpacing.minTouchTarget)
                                    .pointerInput(Unit) {
                                        var activeIndex = index
                                        detectVerticalDragGestures(
                                            onDragStart = {
                                                activeIndex = index
                                                draggedIndex = activeIndex
                                                dragOffsetY = 0f
                                                haptics.tick()
                                            },
                                            onDragEnd = {
                                                draggedIndex = null
                                                dragOffsetY = 0f
                                            },
                                            onDragCancel = {
                                                draggedIndex = null
                                                dragOffsetY = 0f
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                val stepPx = rowHeightPx.coerceAtLeast(48f)
                                                val threshold = stepPx * CHECKLIST_DRAG_SWAP_RATIO
                                                dragOffsetY += dragAmount
                                                val maxIndex = latestCount - 1
                                                if (dragOffsetY > threshold && activeIndex < maxIndex) {
                                                    val nextIndex = activeIndex + 1
                                                    latestOnMove(activeIndex, nextIndex)
                                                    activeIndex = nextIndex
                                                    draggedIndex = activeIndex
                                                    dragOffsetY -= stepPx
                                                } else if (dragOffsetY < -threshold && activeIndex > 0) {
                                                    val nextIndex = activeIndex - 1
                                                    latestOnMove(activeIndex, nextIndex)
                                                    activeIndex = nextIndex
                                                    draggedIndex = activeIndex
                                                    dragOffsetY += stepPx
                                                }
                                            },
                                        )
                                    }
                                    .semantics { contentDescription = dragHandleDesc },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DragHandle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Icon(
                                imageVector = if (entry.checked) Icons.Rounded.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                contentDescription = null,
                                tint = if (entry.checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xs))
                            Text(
                                text = entry.text.ifEmpty { stringResource(R.string.notes_list_untitled) },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDecoration = if (entry.checked) TextDecoration.LineThrough else TextDecoration.None,
                                ),
                                color = if (entry.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { latestOnMove(index, index - 1) },
                                enabled = index > 0,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = moveUpDesc,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = { latestOnMove(index, index + 1) },
                                enabled = index < entries.lastIndex,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = moveDownDesc,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (index < entries.lastIndex) {
                            HorizontalDivider(
                                thickness = ReminderHairlineWidth,
                                color = PharosTheme.colors.hairline,
                                modifier = Modifier.padding(horizontal = PharosSpacing.sm),
                            )
                        }
                    }
                }
            }
        }
    }
}
