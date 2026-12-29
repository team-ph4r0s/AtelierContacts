package team.pharos.calendar.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

internal const val CALENDAR_MANAGER_MAX_NAME_LENGTH = 60
internal const val CALENDAR_MANAGER_ALPHA_MASK_SHIFT = 24
internal const val CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB = 0xFF0F766E.toInt()
private const val CALENDAR_MANAGER_SWATCH_BORDER_ALPHA = 0.14f

internal val CalendarManagerSwatchTouchSize = 48.dp
private val CalendarManagerSwatchCircleSize = 34.dp
private val CalendarManagerSwatchSelectedRingGap = 4.dp
private val CalendarManagerSwatchSelectedRingWidth = 2.dp
private val CalendarManagerSwatchCheckSize = 18.dp
private val CalendarManagerDialogBorderWidth = 0.5.dp
private val CalendarManagerColorDotRingWidth = 1.dp

private val CalendarManagerFieldShape by lazy {
    RoundedCornerShape(PharosCornerRadius.control)
}

@Immutable
internal data class CalendarManagerColorSwatch(
    val argb: Int,
    @param:StringRes @get:StringRes val labelResId: Int
)

internal val CalendarManagerColorPalette: List<CalendarManagerColorSwatch> by lazy {
    listOf(
        CalendarManagerColorSwatch(CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB, R.string.cal_manager_color_teal),
        CalendarManagerColorSwatch(0xFF1D4ED8.toInt(), R.string.cal_manager_color_cobalt),
        CalendarManagerColorSwatch(0xFF047857.toInt(), R.string.cal_manager_color_emerald),
        CalendarManagerColorSwatch(0xFFB45309.toInt(), R.string.cal_manager_color_amber),
        CalendarManagerColorSwatch(0xFFBE123C.toInt(), R.string.cal_manager_color_rose),
        CalendarManagerColorSwatch(0xFF4338CA.toInt(), R.string.cal_manager_color_indigo),
        CalendarManagerColorSwatch(0xFF475569.toInt(), R.string.cal_manager_color_slate),
        CalendarManagerColorSwatch(0xFF7E22CE.toInt(), R.string.cal_manager_color_plum)
    )
}

@Immutable
internal data class CalendarManagerEditorDialogState(
    val editingCalendar: CalendarDescriptor? = null,
    val initialColorArgb: Int = CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB
)

internal fun calendarManagerSanitizeNameInput(raw: String): String =
    raw.filterNot { it == '\r' || it == '\n' || it.isISOControl() }
        .take(CALENDAR_MANAGER_MAX_NAME_LENGTH)

internal fun calendarManagerNormalizeSubmittedName(raw: String): String? =
    calendarManagerSanitizeNameInput(raw).trim().takeIf { it.isNotEmpty() }

internal fun calendarManagerResolveColor(argb: Int, fallback: Color): Color =
    if ((argb ushr CALENDAR_MANAGER_ALPHA_MASK_SHIFT) == 0) fallback else Color(argb)

internal fun calendarManagerResolveInitialEditorColor(
    editingCalendar: CalendarDescriptor?
): Int {
    val existingArgb = editingCalendar?.colorArgb ?: return CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB
    return if ((existingArgb ushr CALENDAR_MANAGER_ALPHA_MASK_SHIFT) == 0) {
        CALENDAR_MANAGER_DEFAULT_COLOR_TEAL_ARGB
    } else {
        existingArgb
    }
}

internal fun calendarManagerFindColorSwatch(colorArgb: Int): CalendarManagerColorSwatch? =
    CalendarManagerColorPalette.firstOrNull { it.argb == colorArgb }

@Composable
internal fun CalendarManagerColorDot(
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
            .border(
                width = CalendarManagerColorDotRingWidth,
                color = PharosTheme.colors.hairline,
                shape = CircleShape
            )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalendarManagerEditorDialog(
    state: CalendarManagerEditorDialogState,
    onDismiss: () -> Unit,
    onSelectColor: () -> Unit,
    onConfirm: (name: String, colorArgb: Int) -> Unit
) {
    val isEditing = state.editingCalendar != null
    var nameInput by remember(state) {
        mutableStateOf(calendarManagerSanitizeNameInput(state.editingCalendar?.name.orEmpty()))
    }
    var selectedColorArgb by remember(state) { mutableIntStateOf(state.initialColorArgb) }
    var isSubmitting by remember(state) { mutableStateOf(false) }

    val normalizedName = calendarManagerNormalizeSubmittedName(nameInput)
    val canConfirm = normalizedName != null && !isSubmitting
    val selectedSwatch = remember(selectedColorArgb) {
        calendarManagerFindColorSwatch(selectedColorArgb)
    }

    val submitIfReady = {
        val validatedName = calendarManagerNormalizeSubmittedName(nameInput)
        if (!isSubmitting && validatedName != null) {
            isSubmitting = true
            onConfirm(validatedName, selectedColorArgb)
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!isSubmitting) {
                onDismiss()
            }
        },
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
                        nameInput = calendarManagerSanitizeNameInput(updated)
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.cal_manager_field_name_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.cal_manager_field_name_placeholder),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = CalendarManagerFieldShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = PharosTheme.colors.hairline
                    ),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submitIfReady() }),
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
                        CalendarManagerColorPalette.forEach { swatch ->
                            CalendarManagerColorSwatchOption(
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
                onClick = submitIfReady,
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
                enabled = !isSubmitting,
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
private fun CalendarManagerColorSwatchOption(
    swatch: CalendarManagerColorSwatch,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val label = stringResource(swatch.labelResId)
    val swatchCd = stringResource(R.string.cal_manager_color_swatch_cd, label)
    val swatchColor = Color(swatch.argb)
    val ringColor = MaterialTheme.colorScheme.onSurface

    Box(
        modifier = Modifier
            .size(CalendarManagerSwatchTouchSize)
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
                .size(
                    if (selected) {
                        CalendarManagerSwatchCircleSize + CalendarManagerSwatchSelectedRingGap * 2
                    } else {
                        CalendarManagerSwatchCircleSize
                    }
                )
                .then(
                    if (selected) {
                        Modifier.border(
                            width = CalendarManagerSwatchSelectedRingWidth,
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
                    .size(CalendarManagerSwatchCircleSize)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(
                        width = CalendarManagerDialogBorderWidth,
                        color = ringColor.copy(alpha = CALENDAR_MANAGER_SWATCH_BORDER_ALPHA),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(CalendarManagerSwatchCheckSize)
                    )
                }
            }
        }
    }
}

@Composable
internal fun CalendarManagerDeleteDialog(
    calendarName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var isConfirming by remember(calendarName) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!isConfirming) {
                onDismiss()
            }
        },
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
                onClick = {
                    if (!isConfirming) {
                        isConfirming = true
                        onConfirm()
                    }
                },
                enabled = !isConfirming,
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
                enabled = !isConfirming,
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
