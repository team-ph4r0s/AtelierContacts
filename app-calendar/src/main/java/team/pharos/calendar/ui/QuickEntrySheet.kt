package team.pharos.calendar.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.NaturalLanguageEventParser
import team.pharos.calendar.core.ParsedQuickEntry
import team.pharos.calendar.core.QuickEntryChip
import team.pharos.calendar.core.QuickEntryChipKind
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

internal const val QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_ID = "local:1"
internal const val QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_NUMERIC_ID = 1L
internal const val QUICK_ENTRY_MIN_TEMPLATE_DURATION_MINUTES = 15
internal const val QUICK_ENTRY_SUBMIT_DEBOUNCE_MS = 750L
internal const val QUICK_ENTRY_SUBMIT_RESET_DELAY_MS = 1_200L
internal const val QUICK_ENTRY_TEMPLATE_SAVE_DEBOUNCE_MS = 600L

private const val QUICK_ENTRY_INPUT_MAX_LINES = 3

private val QuickEntryHairlineBorderWidth by lazy { 0.5.dp }
private val QuickEntrySelectedBorderWidth by lazy { 1.dp }
private val QuickEntrySummaryDotSize by lazy { 9.dp }
private val QuickEntryButtonIconSize by lazy { 18.dp }
private val QuickEntryToggleIconSize by lazy { 16.dp }
private val QuickEntryActionButtonMinHeight by lazy { PharosSpacing.minTouchTarget }
private val QuickEntryControlShape by lazy { RoundedCornerShape(PharosCornerRadius.control) }
private val QuickEntryBannerShape by lazy { RoundedCornerShape(PharosCornerRadius.chip) }

internal fun quickEntryCapInput(raw: String): String =
    if (raw.length > NaturalLanguageEventParser.MAX_INPUT_LENGTH) {
        raw.substring(0, NaturalLanguageEventParser.MAX_INPUT_LENGTH)
    } else {
        raw
    }

internal fun quickEntryCanTriggerAction(
    nowMs: Long,
    lastActionMs: Long,
    debounceMs: Long,
    isBusy: Boolean = false,
    enabled: Boolean = true
): Boolean {
    if (!enabled || isBusy) return false
    if (lastActionMs == Long.MIN_VALUE) return true
    return nowMs - lastActionMs >= debounceMs
}

internal fun quickEntryResolveDefaultCalendarId(writableCalendars: List<CalendarDescriptor>): String =
    writableCalendars.firstOrNull { it.isDefault }?.id
        ?: writableCalendars.firstOrNull()?.id
        ?: QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_ID

internal fun quickEntryApplyTypeOverride(
    parsed: ParsedQuickEntry,
    typeOverride: Boolean?,
    taskChipLabel: String
): ParsedQuickEntry {
    if (typeOverride == null || typeOverride == parsed.isTask) return parsed
    val updatedChips = if (typeOverride) {
        val hasTaskChip = parsed.detectedChips.any { it.kind == QuickEntryChipKind.TASK }
        if (hasTaskChip) {
            parsed.detectedChips
        } else {
            listOf(QuickEntryChip(QuickEntryChipKind.TASK, taskChipLabel)) + parsed.detectedChips
        }
    } else {
        parsed.detectedChips.filterNot { it.kind == QuickEntryChipKind.TASK }
    }
    return parsed.copy(
        isTask = typeOverride,
        detectedChips = updatedChips
    )
}

internal fun quickEntryBuildCalendarEvent(
    parsed: ParsedQuickEntry,
    effectiveParsed: ParsedQuickEntry,
    appliedTemplate: EventTemplateEntity?,
    selectedCalendar: CalendarDescriptor?,
    fallbackCalendarId: String,
    displayZone: ZoneId,
    defaultReminderMinutes: Int
): CalendarEvent {
    val targetCalendarId = selectedCalendar?.id ?: fallbackCalendarId
    val hasExplicitReminder = parsed.detectedChips.any { it.kind == QuickEntryChipKind.REMINDER }
    val safeDefaultReminder = defaultReminderMinutes.takeIf { it >= 0 }
    val baseEvent = NaturalLanguageEventParser.toCalendarEvent(
        parsed = effectiveParsed,
        calendarId = targetCalendarId,
        zone = displayZone,
        defaultReminderMinutes = safeDefaultReminder
    )
    return baseEvent.copy(
        description = appliedTemplate?.description?.takeIf { it.isNotBlank() } ?: baseEvent.description,
        reminderMinutes = if (appliedTemplate != null && !hasExplicitReminder) {
            appliedTemplate.reminderMinutes?.takeIf { it >= 0 }
        } else {
            baseEvent.reminderMinutes
        },
        colorArgb = selectedCalendar?.colorArgb ?: baseEvent.colorArgb
    )
}

internal fun quickEntryBuildTemplateEntity(
    effectiveParsed: ParsedQuickEntry,
    appliedTemplate: EventTemplateEntity?,
    selectedCalendar: CalendarDescriptor?
): EventTemplateEntity? {
    val resolvedTitle = effectiveParsed.title.trim()
    if (resolvedTitle.isEmpty()) return null
    val numericCalendarId = selectedCalendar?.localId ?: QUICK_ENTRY_DEFAULT_LOCAL_CALENDAR_NUMERIC_ID
    return EventTemplateEntity(
        title = resolvedTitle,
        durationMinutes = (effectiveParsed.durationMinutes
            ?: NaturalLanguageEventParser.DEFAULT_TIMED_DURATION_MINUTES)
            .coerceAtLeast(QUICK_ENTRY_MIN_TEMPLATE_DURATION_MINUTES),
        calendarId = numericCalendarId,
        location = effectiveParsed.location.trim(),
        description = appliedTemplate?.description.orEmpty().trim(),
        reminderMinutes = effectiveParsed.reminderMinutes?.takeIf { it >= 0 },
        isAllDay = effectiveParsed.isAllDay
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickEntrySheetContent(
    anchorDate: LocalDate,
    templates: List<EventTemplateEntity>,
    calendars: List<CalendarDescriptor>,
    defaultReminderMinutes: Int,
    onSaveEvent: (CalendarEvent) -> Unit,
    onOpenFullEditor: (prefill: CalendarEvent) -> Unit,
    onSaveTemplate: (EventTemplateEntity) -> Unit,
    onDeleteTemplate: (EventTemplateEntity) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val use24Hour = remember(context, configuration) { DateFormat.is24HourFormat(context) }
    val displayZone = remember { ZoneId.systemDefault() }
    val haptics = rememberPharosHaptics()
    val today = remember(displayZone) { LocalDate.now(displayZone) }
    val anchorTime = remember(anchorDate) { LocalTime.now() }
    val taskTypeLabel = stringResource(R.string.editor_type_task)

    val focusRequester = remember { FocusRequester() }
    var inputValue by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var explicitTaskOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var appliedTemplateId by rememberSaveable { mutableStateOf<Long?>(null) }
    var templateToDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var lastSubmitMs by remember { mutableLongStateOf(Long.MIN_VALUE) }
    var lastTemplateSaveMs by remember { mutableLongStateOf(Long.MIN_VALUE) }

    LaunchedEffect(isSubmitting) {
        if (isSubmitting) {
            delay(QUICK_ENTRY_SUBMIT_RESET_DELAY_MS)
            isSubmitting = false
        }
    }

    val appliedTemplate = remember(templates, appliedTemplateId) {
        templates.firstOrNull { it.id == appliedTemplateId }
    }
    val templateToDelete = remember(templates, templateToDeleteId) {
        templates.firstOrNull { it.id == templateToDeleteId }
    }

    val writableCalendars = remember(calendars) {
        calendars.filter { it.source == CalendarSource.LOCAL && it.isWritable }
    }
    val defaultCalendarId = remember(writableCalendars) {
        quickEntryResolveDefaultCalendarId(writableCalendars)
    }
    var selectedCalendarId by rememberSaveable { mutableStateOf(defaultCalendarId) }

    LaunchedEffect(writableCalendars, defaultCalendarId) {
        if (writableCalendars.isNotEmpty() && writableCalendars.none { it.id == selectedCalendarId }) {
            selectedCalendarId = defaultCalendarId
        } else if (selectedCalendarId.isBlank()) {
            selectedCalendarId = defaultCalendarId
        }
    }

    val selectedCalendar = remember(writableCalendars, selectedCalendarId) {
        writableCalendars.firstOrNull { it.id == selectedCalendarId }
            ?: writableCalendars.firstOrNull()
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }

    val rawText = inputValue.text
    val parsed = remember(rawText, anchorDate, anchorTime) {
        NaturalLanguageEventParser.parse(rawText, anchorDate, anchorTime)
    }
    val typedParsed = remember(parsed, explicitTaskOverride, taskTypeLabel) {
        quickEntryApplyTypeOverride(parsed, explicitTaskOverride, taskTypeLabel)
    }
    val effectiveParsed = remember(typedParsed, appliedTemplate) {
        quickEntryApplyTemplateOverrides(typedParsed, appliedTemplate)
    }

    val previewChips = quickEntryBuildPreviewChips(
        parsed = typedParsed,
        effectiveParsed = effectiveParsed,
        appliedTemplate = appliedTemplate
    )

    val canSave = rawText.isNotBlank()
    val canSaveTemplate = effectiveParsed.title.trim().isNotEmpty()

    val buildCalendarEvent: () -> CalendarEvent = {
        quickEntryBuildCalendarEvent(
            parsed = typedParsed,
            effectiveParsed = effectiveParsed,
            appliedTemplate = appliedTemplate,
            selectedCalendar = selectedCalendar,
            fallbackCalendarId = defaultCalendarId,
            displayZone = displayZone,
            defaultReminderMinutes = defaultReminderMinutes
        )
    }

    val submitQuickEntry = {
        val now = SystemClock.elapsedRealtime()
        if (quickEntryCanTriggerAction(now, lastSubmitMs, QUICK_ENTRY_SUBMIT_DEBOUNCE_MS, isSubmitting, canSave)) {
            lastSubmitMs = now
            isSubmitting = true
            onSaveEvent(buildCalendarEvent())
        }
    }

    val summaryPreview = quickEntryFormatSummaryPreview(
        parsed = effectiveParsed,
        anchorDate = anchorDate,
        today = today,
        locale = locale,
        use24Hour = use24Hour
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.xxs, bottom = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        QuickEntryHeader(onDismiss = onDismiss)

        QuickEntryTypeToggleRow(
            isTask = effectiveParsed.isTask,
            onSelectTask = { targetIsTask ->
                if (effectiveParsed.isTask != targetIsTask) {
                    haptics.tick()
                    explicitTaskOverride = if (parsed.isTask == targetIsTask) null else targetIsTask
                }
            }
        )

        QuickEntryInputField(
            value = inputValue,
            focusRequester = focusRequester,
            onValueChange = { updated ->
                val cappedText = quickEntryCapInput(updated.text)
                val safeSelection = TextRange(
                    updated.selection.start.coerceIn(0, cappedText.length),
                    updated.selection.end.coerceIn(0, cappedText.length)
                )
                inputValue = updated.copy(text = cappedText, selection = safeSelection)
                if (cappedText.isBlank()) {
                    appliedTemplateId = null
                }
            },
            onClear = {
                haptics.tick()
                inputValue = TextFieldValue("")
                appliedTemplateId = null
                explicitTaskOverride = null
            },
            onDone = submitQuickEntry
        )

        AnimatedVisibility(
            visible = rawText.isBlank(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Text(
                text = stringResource(R.string.quick_entry_syntax_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
            )
        }

        AnimatedVisibility(
            visible = rawText.isNotBlank(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                if (previewChips.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        previewChips.forEach { chip ->
                            QuickEntryParsedPreviewChip(chip = chip)
                        }
                    }
                }

                QuickEntrySummaryBanner(
                    titleLine = summaryPreview.titleLine,
                    scheduleLine = summaryPreview.scheduleLine,
                    accentColor = selectedCalendar?.colorArgb
                        .quickEntryToComposeColorOr(MaterialTheme.colorScheme.primary)
                )
            }
        }

        if (writableCalendars.size > 1) {
            QuickEntryCalendarSelectorStrip(
                calendars = writableCalendars,
                selectedCalendarId = selectedCalendar?.id,
                onSelect = { calendar ->
                    if (calendar.id != selectedCalendarId) {
                        haptics.tick()
                        selectedCalendarId = calendar.id
                    }
                }
            )
        }

        QuickEntryTemplatesStrip(
            templates = templates,
            appliedTemplateId = appliedTemplate?.id,
            canSaveTemplate = canSaveTemplate,
            onApplyTemplate = { template ->
                haptics.tick()
                if (appliedTemplateId == template.id) {
                    appliedTemplateId = null
                } else {
                    appliedTemplateId = template.id
                    val nextText = quickEntryCapInput(template.title.trim())
                    inputValue = TextFieldValue(
                        text = nextText,
                        selection = TextRange(nextText.length)
                    )
                    writableCalendars.firstOrNull { it.localId == template.calendarId }?.let { matched ->
                        selectedCalendarId = matched.id
                    }
                }
            },
            onRequestDeleteTemplate = { template ->
                haptics.tick()
                templateToDeleteId = template.id
            },
            onSaveCurrentAsTemplate = {
                val now = SystemClock.elapsedRealtime()
                if (quickEntryCanTriggerAction(now, lastTemplateSaveMs, QUICK_ENTRY_TEMPLATE_SAVE_DEBOUNCE_MS, enabled = canSaveTemplate)) {
                    val entity = quickEntryBuildTemplateEntity(effectiveParsed, appliedTemplate, selectedCalendar)
                    if (entity != null) {
                        lastTemplateSaveMs = now
                        haptics.tick()
                        onSaveTemplate(entity)
                    }
                }
            }
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        QuickEntryActionRow(
            canSave = canSave && !isSubmitting,
            isBusy = isSubmitting,
            onMoreOptions = {
                val now = SystemClock.elapsedRealtime()
                if (quickEntryCanTriggerAction(now, lastSubmitMs, QUICK_ENTRY_SUBMIT_DEBOUNCE_MS, isSubmitting)) {
                    lastSubmitMs = now
                    isSubmitting = true
                    onOpenFullEditor(buildCalendarEvent())
                }
            },
            onAdd = submitQuickEntry
        )
    }

    templateToDelete?.let { pending ->
        QuickEntryDeleteTemplateConfirmDialog(
            templateTitle = pending.title,
            onConfirm = {
                haptics.warning()
                if (appliedTemplateId == pending.id) {
                    appliedTemplateId = null
                }
                templateToDeleteId = null
                onDeleteTemplate(pending)
            },
            onDismiss = { templateToDeleteId = null }
        )
    }
}

@Composable
private fun QuickEntryHeader(
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = stringResource(R.string.quick_entry_title),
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
private fun QuickEntryTypeToggleRow(
    isTask: Boolean,
    onSelectTask: (Boolean) -> Unit
) {
    val segmentColors = SegmentedButtonDefaults.colors(
        activeContainerColor = PharosTheme.colors.accentSoft,
        activeContentColor = PharosTheme.colors.accentInk
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = !isTask,
            onClick = { onSelectTask(false) },
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = segmentColors,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Event,
                    contentDescription = null,
                    modifier = Modifier.size(QuickEntryToggleIconSize)
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.editor_type_event),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )
        SegmentedButton(
            selected = isTask,
            onClick = { onSelectTask(true) },
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = segmentColors,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.TaskAlt,
                    contentDescription = null,
                    modifier = Modifier.size(QuickEntryToggleIconSize)
                )
            },
            label = {
                Text(
                    text = stringResource(R.string.editor_type_task),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        )
    }
}

@Composable
private fun QuickEntryInputField(
    value: TextFieldValue,
    focusRequester: FocusRequester,
    onValueChange: (TextFieldValue) -> Unit,
    onClear: () -> Unit,
    onDone: () -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        placeholder = {
            Text(
                text = stringResource(R.string.quick_entry_input_placeholder),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        trailingIcon = {
            if (value.text.isNotEmpty()) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.quick_entry_clear_input_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        minLines = 1,
        maxLines = QUICK_ENTRY_INPUT_MAX_LINES,
        textStyle = MaterialTheme.typography.bodyLarge,
        shape = QuickEntryControlShape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            focusedContainerColor = PharosTheme.colors.surfaceSubtle.copy(alpha = 0.45f),
            unfocusedContainerColor = PharosTheme.colors.surfaceSubtle.copy(alpha = 0.35f)
        ),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = ImeAction.Done
        ),
        keyboardActions = KeyboardActions(
            onDone = { onDone() }
        )
    )
}

@Composable
private fun QuickEntrySummaryBanner(
    titleLine: String,
    scheduleLine: String,
    accentColor: Color
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
        shape = QuickEntryBannerShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(QuickEntryHairlineBorderWidth, PharosTheme.colors.hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(QuickEntrySummaryDotSize)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = titleLine,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = scheduleLine,
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QuickEntryActionRow(
    canSave: Boolean,
    isBusy: Boolean,
    onMoreOptions: () -> Unit,
    onAdd: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onMoreOptions,
            enabled = !isBusy,
            shape = QuickEntryControlShape,
            border = BorderStroke(QuickEntrySelectedBorderWidth, MaterialTheme.colorScheme.outline),
            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = QuickEntryActionButtonMinHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                modifier = Modifier.size(QuickEntryButtonIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.quick_entry_more_options),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = onAdd,
            enabled = canSave,
            shape = QuickEntryControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(horizontal = PharosSpacing.lg),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = QuickEntryActionButtonMinHeight)
        ) {
            Text(
                text = stringResource(R.string.quick_entry_action_add),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
