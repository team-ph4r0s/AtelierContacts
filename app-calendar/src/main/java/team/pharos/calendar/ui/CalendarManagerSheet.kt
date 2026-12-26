package team.pharos.calendar.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarSource
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val MAX_CALENDAR_NAME_LENGTH = 60
private const val ALPHA_MASK_SHIFT = 24
private const val DEFAULT_COLOR_TEAL_ARGB = 0xFF0F766E.toInt()
private const val BIRTHDAY_ACCENT_ARGB = 0xFFD97706.toInt()
private const val BADGE_BG_ALPHA = 0.14f

private val ColorDotSize = 14.dp
private val ColorDotRingWidth = 1.dp
private val SmallColorDotSize = 12.dp
private val LeadingIconSize = 20.dp
private val ActionIconSize = 20.dp
private val SwatchTouchSize = 48.dp
private val SwatchCircleSize = 34.dp
private val SwatchSelectedRingGap = 4.dp
private val SwatchSelectedRingWidth = 2.dp
private val SwatchCheckSize = 18.dp
private val RowTextSpacing = 2.dp
private val RowDotStartIndent = 42.dp
private val SystemRowStartIndent = PharosSpacing.md + LeadingIconSize + PharosSpacing.sm
private val SystemRowDividerIndent = SystemRowStartIndent + SmallColorDotSize + PharosSpacing.sm
private val BadgeHorizontalPadding = 8.dp
private val BadgeVerticalPadding = 2.dp
private val DialogBorderWidth = 0.5.dp

@Immutable
private data class CalendarColorSwatch(
    val argb: Int,
    @StringRes val labelResId: Int
)

private val CALENDAR_COLOR_PALETTE: List<CalendarColorSwatch> = listOf(
    CalendarColorSwatch(DEFAULT_COLOR_TEAL_ARGB, R.string.cal_manager_color_teal),
    CalendarColorSwatch(0xFF1D4ED8.toInt(), R.string.cal_manager_color_cobalt),
    CalendarColorSwatch(0xFF047857.toInt(), R.string.cal_manager_color_emerald),
    CalendarColorSwatch(0xFFB45309.toInt(), R.string.cal_manager_color_amber),
    CalendarColorSwatch(0xFFBE123C.toInt(), R.string.cal_manager_color_rose),
    CalendarColorSwatch(0xFF4338CA.toInt(), R.string.cal_manager_color_indigo),
    CalendarColorSwatch(0xFF475569.toInt(), R.string.cal_manager_color_slate),
    CalendarColorSwatch(0xFF7E22CE.toInt(), R.string.cal_manager_color_plum)
)

@Immutable
private data class CalendarEditorDialogState(
    val editingCalendar: CalendarDescriptor? = null,
    val initialColorArgb: Int = DEFAULT_COLOR_TEAL_ARGB
)

@Composable
fun CalendarManagerSheetContent(
    calendars: List<CalendarDescriptor>,
    showBirthdays: Boolean,
    showSystemCalendars: Boolean,
    onToggleCalendarVisibility: (CalendarDescriptor, Boolean) -> Unit,
    onToggleShowBirthdays: (Boolean) -> Unit,
    onToggleShowSystemCalendars: (Boolean) -> Unit,
    onCreateCalendar: (name: String, colorArgb: Int) -> Unit,
    onUpdateCalendar: (calendar: CalendarDescriptor, name: String, colorArgb: Int) -> Unit,
    onDeleteCalendar: (CalendarDescriptor) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()

    val localCalendars = remember(calendars) {
        calendars.filter { it.source == CalendarSource.LOCAL }
    }
    val systemCalendars = remember(calendars) {
        calendars.filter { it.source == CalendarSource.SYSTEM }
    }

    var editorState by remember { mutableStateOf<CalendarEditorDialogState?>(null) }
    var calendarPendingDelete by remember { mutableStateOf<CalendarDescriptor?>(null) }

    LaunchedEffect(localCalendars) {
        val editingId = editorState?.editingCalendar?.id
        if (editingId != null && localCalendars.none { it.id == editingId }) {
            editorState = null
        }
        val deletingId = calendarPendingDelete?.id
        if (deletingId != null && localCalendars.none { it.id == deletingId }) {
            calendarPendingDelete = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        CalendarManagerHeader(
            onDismiss = {
                haptics.tick()
                onDismiss()
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    bottom = PharosSpacing.xl
                ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            LocalCalendarsSection(
                calendars = localCalendars,
                onToggleVisibility = onToggleCalendarVisibility,
                onEditClick = { calendar ->
                    haptics.tick()
                    editorState = CalendarEditorDialogState(
                        editingCalendar = calendar,
                        initialColorArgb = calendar.colorArgb
                    )
                },
                onDeleteClick = { calendar ->
                    haptics.tick()
                    calendarPendingDelete = calendar
                },
                onCreateClick = {
                    haptics.tick()
                    editorState = CalendarEditorDialogState(
                        editingCalendar = null,
                        initialColorArgb = CALENDAR_COLOR_PALETTE.first().argb
                    )
                }
            )

            ExternalCalendarsSection(
                systemCalendars = systemCalendars,
                showSystemCalendars = showSystemCalendars,
                showBirthdays = showBirthdays,
                onToggleShowSystemCalendars = onToggleShowSystemCalendars,
                onToggleCalendarVisibility = onToggleCalendarVisibility,
                onToggleShowBirthdays = onToggleShowBirthdays
            )
        }
    }

    val activeEditor = editorState
    if (activeEditor != null) {
        CalendarEditorDialog(
            state = activeEditor,
            onDismiss = { editorState = null },
            onSelectColor = { haptics.tick() },
            onConfirm = { trimmedName, colorArgb ->
                val target = activeEditor.editingCalendar
                if (target == null) {
                    onCreateCalendar(trimmedName, colorArgb)
                } else {
                    onUpdateCalendar(target, trimmedName, colorArgb)
                }
                editorState = null
            }
        )
    }

    val pendingDelete = calendarPendingDelete
    if (pendingDelete != null) {
        DeleteCalendarConfirmDialog(
            calendarName = pendingDelete.name,
            onDismiss = { calendarPendingDelete = null },
            onConfirm = {
                onDeleteCalendar(pendingDelete)
                calendarPendingDelete = null
            }
        )
    }
}

@Composable
private fun CalendarManagerHeader(
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.xs,
                top = PharosSpacing.xxs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = stringResource(R.string.cal_manager_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
        )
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
private fun LocalCalendarsSection(
    calendars: List<CalendarDescriptor>,
    onToggleVisibility: (CalendarDescriptor, Boolean) -> Unit,
    onEditClick: (CalendarDescriptor) -> Unit,
    onDeleteClick: (CalendarDescriptor) -> Unit,
    onCreateClick: () -> Unit
) {
    val canDeleteAny = calendars.size > 1

    PharosGroupedSection(
        title = stringResource(R.string.cal_manager_section_local)
    ) {
        calendars.forEach { calendar ->
            val canDelete = canDeleteAny && !calendar.isDefault
            LocalCalendarRow(
                calendar = calendar,
                canDelete = canDelete,
                onToggleVisibility = { visible -> onToggleVisibility(calendar, visible) },
                onEditClick = { onEditClick(calendar) },
                onDeleteClick = { onDeleteClick(calendar) }
            )
            PharosInsetDivider(startIndent = RowDotStartIndent)
        }
        AddCalendarRow(onClick = onCreateClick)
    }
}

@Composable
private fun LocalCalendarRow(
    calendar: CalendarDescriptor,
    canDelete: Boolean,
    onToggleVisibility: (Boolean) -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val dotColor = resolveCalendarColor(calendar.colorArgb, MaterialTheme.colorScheme.primary)
    val visibilityCd = stringResource(R.string.cal_manager_visibility_cd, calendar.name)
    val editCd = stringResource(R.string.cal_manager_edit_cd, calendar.name)
    val deleteCd = stringResource(R.string.cal_manager_delete_cd, calendar.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.sm,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CalendarColorDot(
            color = dotColor,
            size = ColorDotSize
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = calendar.name,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (calendar.isDefault) {
                DefaultCalendarBadge()
            }
        }

        IconButton(
            onClick = onEditClick,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = editCd,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(ActionIconSize)
            )
        }

        if (canDelete) {
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = deleteCd,
                    tint = PharosTheme.colors.danger,
                    modifier = Modifier.size(ActionIconSize)
                )
            }
        }

        Switch(
            checked = calendar.isVisible,
            onCheckedChange = onToggleVisibility,
            modifier = Modifier.semantics { contentDescription = visibilityCd }
        )
    }
}

@Composable
private fun DefaultCalendarBadge() {
    val badgeBg = PharosTheme.colors.accentSoft
    val badgeFg = PharosTheme.colors.accentInk

    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.pill),
        color = badgeBg
    ) {
        Text(
            text = stringResource(R.string.cal_manager_default_badge),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = badgeFg,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = BadgeHorizontalPadding,
                vertical = BadgeVerticalPadding
            )
        )
    }
}

@Composable
private fun AddCalendarRow(
    onClick: () -> Unit
) {
    val accentInk = PharosTheme.colors.accentInk
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(
                horizontal = PharosSpacing.md,
                vertical = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = accentInk,
            modifier = Modifier.size(LeadingIconSize)
        )
        Text(
            text = stringResource(R.string.cal_manager_new_calendar),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = accentInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ExternalCalendarsSection(
    systemCalendars: List<CalendarDescriptor>,
    showSystemCalendars: Boolean,
    showBirthdays: Boolean,
    onToggleShowSystemCalendars: (Boolean) -> Unit,
    onToggleCalendarVisibility: (CalendarDescriptor, Boolean) -> Unit,
    onToggleShowBirthdays: (Boolean) -> Unit
) {
    PharosGroupedSection(
        title = stringResource(R.string.cal_manager_section_external)
    ) {
        MasterToggleRow(
            icon = Icons.Rounded.PhoneAndroid,
            iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
            title = stringResource(R.string.cal_manager_system_title),
            subtitle = stringResource(R.string.cal_manager_system_subtitle),
            checked = showSystemCalendars,
            onCheckedChange = onToggleShowSystemCalendars
        )

        AnimatedVisibility(
            visible = showSystemCalendars,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (systemCalendars.isEmpty()) {
                    PharosInsetDivider(startIndent = SystemRowStartIndent)
                    Text(
                        text = stringResource(R.string.cal_manager_system_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(
                            start = SystemRowStartIndent,
                            end = PharosSpacing.md,
                            top = PharosSpacing.sm,
                            bottom = PharosSpacing.sm
                        )
                    )
                } else {
                    systemCalendars.forEachIndexed { index, calendar ->
                        PharosInsetDivider(
                            startIndent = if (index == 0) SystemRowStartIndent else SystemRowDividerIndent
                        )
                        SystemCalendarRow(
                            calendar = calendar,
                            onToggleVisibility = { visible ->
                                onToggleCalendarVisibility(calendar, visible)
                            }
                        )
                    }
                }
            }
        }

        PharosInsetDivider(startIndent = SystemRowStartIndent)

        MasterToggleRow(
            icon = Icons.Rounded.Cake,
            iconTint = Color(BIRTHDAY_ACCENT_ARGB),
            title = stringResource(R.string.cal_manager_birthdays_title),
            subtitle = stringResource(R.string.cal_manager_birthdays_subtitle),
            checked = showBirthdays,
            onCheckedChange = onToggleShowBirthdays
        )
    }
}

@Composable
private fun MasterToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.sm,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.sm
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(LeadingIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(RowTextSpacing)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Switch(
            checked = checked,
            onCheckedChange = null
        )
    }
}

@Composable
private fun SystemCalendarRow(
    calendar: CalendarDescriptor,
    onToggleVisibility: (Boolean) -> Unit
) {
    val dotColor = resolveCalendarColor(calendar.colorArgb, MaterialTheme.colorScheme.primary)
    val visibilityCd = stringResource(R.string.cal_manager_visibility_cd, calendar.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .toggleable(
                value = calendar.isVisible,
                role = Role.Switch,
                onValueChange = onToggleVisibility
            )
            .padding(
                start = SystemRowStartIndent,
                end = PharosSpacing.sm,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CalendarColorDot(
            color = dotColor,
            size = SmallColorDotSize
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(RowTextSpacing)
        ) {
            Text(
                text = calendar.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!calendar.isWritable) {
                Text(
                    text = stringResource(R.string.event_detail_read_only),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Switch(
            checked = calendar.isVisible,
            onCheckedChange = null,
            modifier = Modifier.semantics { contentDescription = visibilityCd }
        )
    }
}

@Composable
private fun CalendarColorDot(
    color: Color,
    size: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .border(
                width = ColorDotRingWidth,
                color = PharosTheme.colors.hairline,
                shape = CircleShape
            )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalendarEditorDialog(
    state: CalendarEditorDialogState,
    onDismiss: () -> Unit,
    onSelectColor: () -> Unit,
    onConfirm: (name: String, colorArgb: Int) -> Unit
) {
    val isEditing = state.editingCalendar != null
    var nameInput by remember(state) { mutableStateOf(state.editingCalendar?.name.orEmpty()) }
    var selectedColorArgb by remember(state) { mutableIntStateOf(state.initialColorArgb) }

    val trimmedName = nameInput.trim()
    val canConfirm = trimmedName.isNotEmpty()
    val selectedSwatch = remember(selectedColorArgb) {
        CALENDAR_COLOR_PALETTE.firstOrNull { it.argb == selectedColorArgb }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (isEditing) {
                        R.string.cal_manager_dialog_edit_title
                    } else {
                        R.string.cal_manager_dialog_create_title
                    }
                ),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { updated ->
                        nameInput = updated.take(MAX_CALENDAR_NAME_LENGTH)
                    },
                    label = { Text(stringResource(R.string.cal_manager_field_name_label)) },
                    placeholder = { Text(stringResource(R.string.cal_manager_field_name_placeholder)) },
                    singleLine = true,
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = PharosTheme.colors.hairline
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (canConfirm) {
                                onConfirm(trimmedName, selectedColorArgb)
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        Text(
                            text = stringResource(R.string.cal_manager_field_color_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (selectedSwatch != null) {
                            Text(
                                text = stringResource(selectedSwatch.labelResId),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        CALENDAR_COLOR_PALETTE.forEach { swatch ->
                            ColorSwatchOption(
                                swatch = swatch,
                                selected = selectedColorArgb == swatch.argb,
                                onSelect = {
                                    if (selectedColorArgb != swatch.argb) {
                                        onSelectColor()
                                        selectedColorArgb = swatch.argb
                                    }
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(trimmedName, selectedColorArgb) },
                enabled = canConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(
                        if (isEditing) {
                            R.string.editor_action_save
                        } else {
                            R.string.cal_manager_action_create
                        }
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.editor_action_cancel),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun ColorSwatchOption(
    swatch: CalendarColorSwatch,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val label = stringResource(swatch.labelResId)
    val swatchCd = stringResource(R.string.cal_manager_color_swatch_cd, label)
    val swatchColor = Color(swatch.argb)
    val ringColor = MaterialTheme.colorScheme.onSurface

    Box(
        modifier = Modifier
            .size(SwatchTouchSize)
            .clip(CircleShape)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onSelect
            )
            .semantics { contentDescription = swatchCd },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(if (selected) SwatchCircleSize + SwatchSelectedRingGap * 2 else SwatchCircleSize)
                .then(
                    if (selected) {
                        Modifier.border(
                            width = SwatchSelectedRingWidth,
                            color = ringColor,
                            shape = CircleShape
                        )
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(SwatchCircleSize)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        width = DialogBorderWidth,
                        color = ringColor.copy(alpha = BADGE_BG_ALPHA),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(SwatchCheckSize)
                    )
                }
            }
        }
    }
}

@Composable
private fun DeleteCalendarConfirmDialog(
    calendarName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.cal_manager_delete_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = stringResource(R.string.cal_manager_delete_message, calendarName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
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
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.editor_action_cancel),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private fun resolveCalendarColor(argb: Int, fallback: Color): Color =
    if ((argb ushr ALPHA_MASK_SHIFT) == 0) fallback else Color(argb)
