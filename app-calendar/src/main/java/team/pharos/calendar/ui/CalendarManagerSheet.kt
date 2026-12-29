package team.pharos.calendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarSource
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val CALENDAR_MANAGER_BIRTHDAY_ACCENT_ARGB = 0xFFD97706.toInt()

internal const val CALENDAR_MANAGER_KEY_LOCAL_HEADER = "cal_manager_local_header"
internal const val CALENDAR_MANAGER_KEY_ADD_LOCAL = "cal_manager_add_local"
internal const val CALENDAR_MANAGER_KEY_EXTERNAL_HEADER = "cal_manager_external_header"
internal const val CALENDAR_MANAGER_KEY_SYSTEM_MASTER = "cal_manager_system_master"
internal const val CALENDAR_MANAGER_KEY_SYSTEM_EMPTY = "cal_manager_system_empty"
internal const val CALENDAR_MANAGER_KEY_BIRTHDAYS_MASTER = "cal_manager_birthdays_master"

internal const val CALENDAR_MANAGER_CONTENT_TYPE_SECTION_HEADER = "cal_manager_section_header"
internal const val CALENDAR_MANAGER_CONTENT_TYPE_LOCAL_ROW = "cal_manager_local_row"
internal const val CALENDAR_MANAGER_CONTENT_TYPE_ADD_ROW = "cal_manager_add_row"
internal const val CALENDAR_MANAGER_CONTENT_TYPE_MASTER_TOGGLE = "cal_manager_master_toggle"
internal const val CALENDAR_MANAGER_CONTENT_TYPE_SYSTEM_ROW = "cal_manager_system_row"
internal const val CALENDAR_MANAGER_CONTENT_TYPE_EMPTY_NOTE = "cal_manager_empty_note"

private val CalendarManagerColorDotSize = 14.dp
private val CalendarManagerSmallColorDotSize = 12.dp
private val CalendarManagerLeadingIconSize = 20.dp
private val CalendarManagerActionIconSize = 20.dp
private val CalendarManagerRowTextSpacing = 2.dp
private val CalendarManagerRowDotStartIndent = 42.dp
private val CalendarManagerSystemRowStartIndent =
    PharosSpacing.md + CalendarManagerLeadingIconSize + PharosSpacing.sm
private val CalendarManagerSystemRowDividerIndent =
    CalendarManagerSystemRowStartIndent + CalendarManagerSmallColorDotSize + PharosSpacing.sm
private val CalendarManagerBadgeHorizontalPadding = 8.dp
private val CalendarManagerBadgeVerticalPadding = 2.dp
private val CalendarManagerCardBorderWidth = 0.5.dp

private val CalendarManagerBadgeShape by lazy { RoundedCornerShape(PharosCornerRadius.pill) }
private val CalendarManagerCardSingleShape by lazy { RoundedCornerShape(PharosCornerRadius.surface) }
private val CalendarManagerCardTopShape by lazy {
    RoundedCornerShape(topStart = PharosCornerRadius.surface, topEnd = PharosCornerRadius.surface)
}
private val CalendarManagerCardBottomShape by lazy {
    RoundedCornerShape(bottomStart = PharosCornerRadius.surface, bottomEnd = PharosCornerRadius.surface)
}

internal enum class CalendarManagerCardSlot { SINGLE, FIRST, MIDDLE, LAST }

@Immutable
internal data class CalendarManagerPartition(
    val localCalendars: List<CalendarDescriptor>,
    val systemCalendars: List<CalendarDescriptor>,
    val localRowKeys: List<String>,
    val systemRowKeys: List<String>
)

internal fun calendarManagerBuildRowKeys(
    prefix: String,
    calendars: List<CalendarDescriptor>
): List<String> {
    val seenCounts = HashMap<String, Int>(calendars.size)
    return calendars.map { calendar ->
        val baseKey = "$prefix:${calendar.id}"
        val occurrence = seenCounts[baseKey] ?: 0
        seenCounts[baseKey] = occurrence + 1
        if (occurrence == 0) baseKey else "$baseKey#$occurrence"
    }
}

internal fun calendarManagerPartition(
    calendars: List<CalendarDescriptor>
): CalendarManagerPartition {
    val localCalendars = calendars.filter { it.source == CalendarSource.LOCAL }
    val systemCalendars = calendars.filter { it.source == CalendarSource.SYSTEM }
    return CalendarManagerPartition(
        localCalendars = localCalendars,
        systemCalendars = systemCalendars,
        localRowKeys = calendarManagerBuildRowKeys("cal_local", localCalendars),
        systemRowKeys = calendarManagerBuildRowKeys("cal_system", systemCalendars)
    )
}

internal fun calendarManagerCanDeleteLocalCalendar(
    calendar: CalendarDescriptor,
    localCalendarCount: Int
): Boolean = calendar.source == CalendarSource.LOCAL && localCalendarCount > 1 && !calendar.isDefault

internal fun calendarManagerCardSlot(index: Int, totalCount: Int): CalendarManagerCardSlot = when {
    totalCount <= 1 -> CalendarManagerCardSlot.SINGLE
    index <= 0 -> CalendarManagerCardSlot.FIRST
    index >= totalCount - 1 -> CalendarManagerCardSlot.LAST
    else -> CalendarManagerCardSlot.MIDDLE
}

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
    val partition = remember(calendars) { calendarManagerPartition(calendars) }
    val localCalendars = partition.localCalendars
    val systemCalendars = partition.systemCalendars

    var editorState by remember { mutableStateOf<CalendarManagerEditorDialogState?>(null) }
    var calendarPendingDelete by remember { mutableStateOf<CalendarDescriptor?>(null) }

    LaunchedEffect(localCalendars) {
        val editingId = editorState?.editingCalendar?.id
        if (editingId != null && localCalendars.none { it.id == editingId }) {
            editorState = null
        }
        val deleting = calendarPendingDelete
        if (deleting != null) {
            val currentTarget = localCalendars.firstOrNull { it.id == deleting.id }
            if (currentTarget == null || !calendarManagerCanDeleteLocalCalendar(currentTarget, localCalendars.size)) {
                calendarPendingDelete = null
            }
        }
    }

    val localCardRowCount = localCalendars.size + 1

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

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = PaddingValues(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                bottom = PharosSpacing.xl
            )
        ) {
            item(
                key = CALENDAR_MANAGER_KEY_LOCAL_HEADER,
                contentType = CALENDAR_MANAGER_CONTENT_TYPE_SECTION_HEADER
            ) {
                PharosSectionHeader(title = stringResource(R.string.cal_manager_section_local))
            }

            itemsIndexed(
                items = localCalendars,
                key = { index, _ -> partition.localRowKeys[index] },
                contentType = { _, _ -> CALENDAR_MANAGER_CONTENT_TYPE_LOCAL_ROW }
            ) { index, calendar ->
                val canDelete = calendarManagerCanDeleteLocalCalendar(calendar, localCalendars.size)
                CalendarManagerCardRowContainer(slot = calendarManagerCardSlot(index, localCardRowCount)) {
                    CalendarManagerLocalRow(
                        calendar = calendar,
                        canDelete = canDelete,
                        onToggleVisibility = { visible -> onToggleCalendarVisibility(calendar, visible) },
                        onEditClick = {
                            haptics.tick()
                            editorState = CalendarManagerEditorDialogState(
                                editingCalendar = calendar,
                                initialColorArgb = calendarManagerResolveInitialEditorColor(calendar)
                            )
                        },
                        onDeleteClick = {
                            haptics.tick()
                            calendarPendingDelete = calendar
                        }
                    )
                    PharosInsetDivider(startIndent = CalendarManagerRowDotStartIndent)
                }
            }

            item(
                key = CALENDAR_MANAGER_KEY_ADD_LOCAL,
                contentType = CALENDAR_MANAGER_CONTENT_TYPE_ADD_ROW
            ) {
                CalendarManagerCardRowContainer(
                    slot = calendarManagerCardSlot(localCalendars.size, localCardRowCount)
                ) {
                    CalendarManagerAddRow(
                        onClick = {
                            haptics.tick()
                            editorState = CalendarManagerEditorDialogState(
                                editingCalendar = null,
                                initialColorArgb = calendarManagerResolveInitialEditorColor(null)
                            )
                        }
                    )
                }
            }

            item(
                key = CALENDAR_MANAGER_KEY_EXTERNAL_HEADER,
                contentType = CALENDAR_MANAGER_CONTENT_TYPE_SECTION_HEADER
            ) {
                PharosSectionHeader(
                    title = stringResource(R.string.cal_manager_section_external),
                    modifier = Modifier.padding(top = PharosSpacing.md)
                )
            }

            item(
                key = CALENDAR_MANAGER_KEY_SYSTEM_MASTER,
                contentType = CALENDAR_MANAGER_CONTENT_TYPE_MASTER_TOGGLE
            ) {
                CalendarManagerCardRowContainer(slot = CalendarManagerCardSlot.FIRST) {
                    CalendarManagerMasterToggleRow(
                        icon = Icons.Rounded.PhoneAndroid,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        title = stringResource(R.string.cal_manager_system_title),
                        subtitle = stringResource(R.string.cal_manager_system_subtitle),
                        checked = showSystemCalendars,
                        onCheckedChange = onToggleShowSystemCalendars
                    )
                    PharosInsetDivider(startIndent = CalendarManagerSystemRowStartIndent)
                }
            }

            if (showSystemCalendars) {
                if (systemCalendars.isEmpty()) {
                    item(
                        key = CALENDAR_MANAGER_KEY_SYSTEM_EMPTY,
                        contentType = CALENDAR_MANAGER_CONTENT_TYPE_EMPTY_NOTE
                    ) {
                        CalendarManagerCardRowContainer(slot = CalendarManagerCardSlot.MIDDLE) {
                            Text(
                                text = stringResource(R.string.cal_manager_system_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(
                                    start = CalendarManagerSystemRowStartIndent,
                                    end = PharosSpacing.md,
                                    top = PharosSpacing.sm,
                                    bottom = PharosSpacing.sm
                                )
                            )
                            PharosInsetDivider(startIndent = CalendarManagerSystemRowStartIndent)
                        }
                    }
                } else {
                    itemsIndexed(
                        items = systemCalendars,
                        key = { index, _ -> partition.systemRowKeys[index] },
                        contentType = { _, _ -> CALENDAR_MANAGER_CONTENT_TYPE_SYSTEM_ROW }
                    ) { index, calendar ->
                        CalendarManagerCardRowContainer(slot = CalendarManagerCardSlot.MIDDLE) {
                            CalendarManagerSystemRow(
                                calendar = calendar,
                                onToggleVisibility = { visible -> onToggleCalendarVisibility(calendar, visible) }
                            )
                            PharosInsetDivider(
                                startIndent = if (index == systemCalendars.lastIndex) {
                                    CalendarManagerSystemRowStartIndent
                                } else {
                                    CalendarManagerSystemRowDividerIndent
                                }
                            )
                        }
                    }
                }
            }

            item(
                key = CALENDAR_MANAGER_KEY_BIRTHDAYS_MASTER,
                contentType = CALENDAR_MANAGER_CONTENT_TYPE_MASTER_TOGGLE
            ) {
                CalendarManagerCardRowContainer(slot = CalendarManagerCardSlot.LAST) {
                    CalendarManagerMasterToggleRow(
                        icon = Icons.Rounded.Cake,
                        iconTint = Color(CALENDAR_MANAGER_BIRTHDAY_ACCENT_ARGB),
                        title = stringResource(R.string.cal_manager_birthdays_title),
                        subtitle = stringResource(R.string.cal_manager_birthdays_subtitle),
                        checked = showBirthdays,
                        onCheckedChange = onToggleShowBirthdays
                    )
                }
            }
        }
    }

    val activeEditor = editorState
    if (activeEditor != null) {
        CalendarManagerEditorDialog(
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
        CalendarManagerDeleteDialog(
            calendarName = pendingDelete.name,
            onDismiss = { calendarPendingDelete = null },
            onConfirm = {
                if (calendarManagerCanDeleteLocalCalendar(pendingDelete, localCalendars.size)) {
                    onDeleteCalendar(pendingDelete)
                }
                calendarPendingDelete = null
            }
        )
    }
}

@Composable
private fun CalendarManagerHeader(onDismiss: () -> Unit) {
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
private fun CalendarManagerCardRowContainer(
    slot: CalendarManagerCardSlot,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = PharosTheme.colors
    val shape = when (slot) {
        CalendarManagerCardSlot.SINGLE -> CalendarManagerCardSingleShape
        CalendarManagerCardSlot.FIRST -> CalendarManagerCardTopShape
        CalendarManagerCardSlot.MIDDLE -> RectangleShape
        CalendarManagerCardSlot.LAST -> CalendarManagerCardBottomShape
    }
    val borderModifier = if (!colors.isDark) {
        Modifier.calendarManagerCardBorder(
            slot = slot,
            cornerRadius = PharosCornerRadius.surface,
            borderWidth = CalendarManagerCardBorderWidth,
            borderColor = colors.hairline
        )
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .then(borderModifier),
        content = content
    )
}

private fun Modifier.calendarManagerCardBorder(
    slot: CalendarManagerCardSlot,
    cornerRadius: Dp,
    borderWidth: Dp,
    borderColor: Color
): Modifier = drawWithContent {
    drawContent()
    val strokePx = borderWidth.toPx()
    val w = size.width
    val h = size.height
    if (strokePx <= 0f || w <= strokePx || h <= strokePx) return@drawWithContent
    val half = strokePx / 2f
    val r = cornerRadius.toPx().coerceAtMost(minOf(w, h) / 2f)
    val innerR = (r - half).coerceAtLeast(0f)
    val arcDiam = innerR * 2f
    val arcSize = Size(arcDiam, arcDiam)
    val stroke = Stroke(width = strokePx)

    when (slot) {
        CalendarManagerCardSlot.SINGLE -> drawRoundRect(
            color = borderColor,
            topLeft = Offset(half, half),
            size = Size(w - strokePx, h - strokePx),
            cornerRadius = CornerRadius(innerR, innerR),
            style = stroke
        )
        CalendarManagerCardSlot.FIRST -> {
            drawLine(borderColor, Offset(half, r), Offset(half, h), strokePx)
            if (arcDiam > 0f) drawArc(borderColor, 180f, 90f, false, Offset(half, half), arcSize, style = stroke)
            drawLine(borderColor, Offset(r, half), Offset(w - r, half), strokePx)
            if (arcDiam > 0f) {
                drawArc(borderColor, 270f, 90f, false, Offset(w - half - arcDiam, half), arcSize, style = stroke)
            }
            drawLine(borderColor, Offset(w - half, r), Offset(w - half, h), strokePx)
        }
        CalendarManagerCardSlot.MIDDLE -> {
            drawLine(borderColor, Offset(half, 0f), Offset(half, h), strokePx)
            drawLine(borderColor, Offset(w - half, 0f), Offset(w - half, h), strokePx)
        }
        CalendarManagerCardSlot.LAST -> {
            drawLine(borderColor, Offset(half, 0f), Offset(half, h - r), strokePx)
            if (arcDiam > 0f) {
                drawArc(borderColor, 90f, 90f, false, Offset(half, h - half - arcDiam), arcSize, style = stroke)
            }
            drawLine(borderColor, Offset(r, h - half), Offset(w - r, h - half), strokePx)
            if (arcDiam > 0f) {
                drawArc(
                    borderColor, 0f, 90f, false,
                    Offset(w - half - arcDiam, h - half - arcDiam), arcSize, style = stroke
                )
            }
            drawLine(borderColor, Offset(w - half, 0f), Offset(w - half, h - r), strokePx)
        }
    }
}

@Composable
private fun CalendarManagerLocalRow(
    calendar: CalendarDescriptor,
    canDelete: Boolean,
    onToggleVisibility: (Boolean) -> Unit,
    onEditClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val dotColor = calendarManagerResolveColor(calendar.colorArgb, MaterialTheme.colorScheme.primary)
    val visibilityCd = stringResource(R.string.cal_manager_visibility_cd, calendar.name)
    val editCd = stringResource(R.string.cal_manager_edit_cd, calendar.name)
    val deleteCd = stringResource(R.string.cal_manager_delete_cd, calendar.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(start = PharosSpacing.md, end = PharosSpacing.sm, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CalendarManagerColorDot(color = dotColor, size = CalendarManagerColorDotSize)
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
                CalendarManagerDefaultBadge()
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
                modifier = Modifier.size(CalendarManagerActionIconSize)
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
                    modifier = Modifier.size(CalendarManagerActionIconSize)
                )
            }
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xxs))

        Switch(
            checked = calendar.isVisible,
            onCheckedChange = onToggleVisibility,
            modifier = Modifier
                .defaultMinSize(minWidth = PharosSpacing.minTouchTarget, minHeight = PharosSpacing.minTouchTarget)
                .semantics { contentDescription = visibilityCd }
        )
    }
}

@Composable
private fun CalendarManagerDefaultBadge() {
    Surface(
        shape = CalendarManagerBadgeShape,
        color = PharosTheme.colors.accentSoft
    ) {
        Text(
            text = stringResource(R.string.cal_manager_default_badge),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = PharosTheme.colors.accentInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(
                horizontal = CalendarManagerBadgeHorizontalPadding,
                vertical = CalendarManagerBadgeVerticalPadding
            )
        )
    }
}

@Composable
private fun CalendarManagerAddRow(onClick: () -> Unit) {
    val accentInk = PharosTheme.colors.accentInk
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            tint = accentInk,
            modifier = Modifier.size(CalendarManagerLeadingIconSize)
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
private fun CalendarManagerMasterToggleRow(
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
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(start = PharosSpacing.md, end = PharosSpacing.sm, top = PharosSpacing.sm, bottom = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(CalendarManagerLeadingIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(CalendarManagerRowTextSpacing)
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
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun CalendarManagerSystemRow(
    calendar: CalendarDescriptor,
    onToggleVisibility: (Boolean) -> Unit
) {
    val dotColor = calendarManagerResolveColor(calendar.colorArgb, MaterialTheme.colorScheme.primary)
    val visibilityCd = stringResource(R.string.cal_manager_visibility_cd, calendar.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .toggleable(value = calendar.isVisible, role = Role.Switch, onValueChange = onToggleVisibility)
            .padding(
                start = CalendarManagerSystemRowStartIndent,
                end = PharosSpacing.sm,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CalendarManagerColorDot(color = dotColor, size = CalendarManagerSmallColorDotSize)
        Spacer(modifier = Modifier.width(PharosSpacing.sm))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(CalendarManagerRowTextSpacing)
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
