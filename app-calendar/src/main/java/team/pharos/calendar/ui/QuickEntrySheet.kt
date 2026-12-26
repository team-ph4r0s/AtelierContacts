package team.pharos.calendar.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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

private const val DEFAULT_LOCAL_CALENDAR_ID = "local:1"
private const val DEFAULT_LOCAL_CALENDAR_NUMERIC_ID = 1L
private const val MIN_TEMPLATE_DURATION_MINUTES = 15
private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 1440
private const val ALPHA_MASK_SHIFT = 24
private const val INPUT_MAX_LINES = 2
private const val DATE_PATTERN_SAME_YEAR = "EEE, d MMM"
private const val DATE_PATTERN_WITH_YEAR = "EEE, d MMM yyyy"
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"

private const val CHIP_BG_ALPHA_LIGHT = 0.12f
private const val CHIP_BG_ALPHA_DARK = 0.18f
private const val CHIP_BORDER_ALPHA_LIGHT = 0.26f
private const val CHIP_BORDER_ALPHA_DARK = 0.34f

private val TimeLightTint = Color(0xFF1D4ED8)
private val TimeDarkTint = Color(0xFF93C5FD)
private val DurationLightTint = Color(0xFF0E7490)
private val DurationDarkTint = Color(0xFF67E8F9)
private val TaskLightTint = Color(0xFF6D28D9)
private val TaskDarkTint = Color(0xFFC4B5FD)

private val HairlineBorderWidth = 0.5.dp
private val SelectedBorderWidth = 1.dp
private val CalendarDotSize = 9.dp
private val ChipIconSize = 14.dp
private val ButtonIconSize = 18.dp
private val TemplateChipMinHeight = PharosSpacing.minTouchTarget
private val TemplateDeleteTouchSize = PharosSpacing.minTouchTarget
private val TemplateDeleteIconSize = 14.dp
private val ActionButtonMinHeight = PharosSpacing.minTouchTarget
private const val SUBMIT_DEBOUNCE_MS = 750L
private const val SUBMIT_RESET_DELAY_MS = 1_200L
private const val TEMPLATE_SAVE_DEBOUNCE_MS = 600L
private const val MAX_FORMATTER_CACHE_SIZE = 48

private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val QuickEntryFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

private fun cachedQuickEntryFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    QuickEntryFormatterCache[key]?.let { return it }
    if (QuickEntryFormatterCache.size >= MAX_FORMATTER_CACHE_SIZE) {
        QuickEntryFormatterCache.clear()
    }
    return QuickEntryFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

@Immutable
private data class ChipVisualStyle(
    val containerColor: Color,
    val borderColor: Color,
    val contentColor: Color,
    val icon: ImageVector
)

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

    val focusRequester = remember { FocusRequester() }
    var inputValue by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var appliedTemplateId by rememberSaveable { mutableStateOf<Long?>(null) }
    var templateToDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }
    var lastSubmitMs by remember { mutableLongStateOf(0L) }
    var lastTemplateSaveMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isSubmitting) {
        if (isSubmitting) {
            delay(SUBMIT_RESET_DELAY_MS)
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
        writableCalendars.firstOrNull { it.isDefault }?.id
            ?: writableCalendars.firstOrNull()?.id
            ?: DEFAULT_LOCAL_CALENDAR_ID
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
    val effectiveParsed = remember(parsed, appliedTemplate) {
        applyTemplateOverrides(parsed, appliedTemplate)
    }

    val previewChips = buildPreviewChips(
        parsed = parsed,
        effectiveParsed = effectiveParsed,
        appliedTemplate = appliedTemplate
    )

    val canSave = rawText.isNotBlank()
    val resolvedTitle = effectiveParsed.title.trim()
    val canSaveTemplate = resolvedTitle.isNotEmpty()

    val buildCalendarEvent: () -> CalendarEvent = {
        val targetCalendarId = selectedCalendar?.id ?: defaultCalendarId
        val hasExplicitReminder = parsed.detectedChips.any { it.kind == QuickEntryChipKind.REMINDER }
        val baseEvent = NaturalLanguageEventParser.toCalendarEvent(
            effectiveParsed,
            targetCalendarId,
            displayZone,
            defaultReminderMinutes
        )
        val template = appliedTemplate
        baseEvent.copy(
            description = template?.description?.takeIf { it.isNotBlank() } ?: baseEvent.description,
            reminderMinutes = if (template != null && !hasExplicitReminder) {
                template.reminderMinutes
            } else {
                baseEvent.reminderMinutes
            },
            colorArgb = selectedCalendar?.colorArgb ?: baseEvent.colorArgb
        )
    }

    val submitQuickEntry = {
        val now = SystemClock.elapsedRealtime()
        if (canSave && !isSubmitting && now - lastSubmitMs >= SUBMIT_DEBOUNCE_MS) {
            lastSubmitMs = now
            isSubmitting = true
            onSaveEvent(buildCalendarEvent())
        }
    }

    val summaryPreview = formatSummaryPreview(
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

        OutlinedTextField(
            value = inputValue,
            onValueChange = { updated ->
                inputValue = updated
                if (updated.text.isBlank()) {
                    appliedTemplateId = null
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            placeholder = {
                Text(
                    text = stringResource(R.string.quick_entry_input_placeholder),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                if (rawText.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            haptics.tick()
                            inputValue = TextFieldValue("")
                            appliedTemplateId = null
                        },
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
            maxLines = INPUT_MAX_LINES,
            textStyle = MaterialTheme.typography.bodyLarge,
            shape = ControlShape,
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
                onDone = { submitQuickEntry() }
            )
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
                            ParsedPreviewChip(chip = chip)
                        }
                    }
                }

                SummaryBanner(
                    titleLine = summaryPreview.titleLine,
                    scheduleLine = summaryPreview.scheduleLine,
                    accentColor = selectedCalendar?.colorArgb.toComposeColorOr(MaterialTheme.colorScheme.primary)
                )
            }
        }

        if (writableCalendars.size > 1) {
            CalendarSelectorStrip(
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

        TemplatesStrip(
            templates = templates,
            appliedTemplateId = appliedTemplate?.id,
            canSaveTemplate = canSaveTemplate,
            onApplyTemplate = { template ->
                haptics.tick()
                if (appliedTemplateId == template.id) {
                    appliedTemplateId = null
                } else {
                    appliedTemplateId = template.id
                    val nextText = template.title.trim()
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
                if (canSaveTemplate && now - lastTemplateSaveMs >= TEMPLATE_SAVE_DEBOUNCE_MS) {
                    lastTemplateSaveMs = now
                    haptics.tick()
                    val numericCalendarId = selectedCalendar?.localId ?: DEFAULT_LOCAL_CALENDAR_NUMERIC_ID
                    onSaveTemplate(
                        EventTemplateEntity(
                            title = resolvedTitle,
                            durationMinutes = (effectiveParsed.durationMinutes
                                ?: NaturalLanguageEventParser.DEFAULT_TIMED_DURATION_MINUTES)
                                .coerceAtLeast(MIN_TEMPLATE_DURATION_MINUTES),
                            calendarId = numericCalendarId,
                            location = effectiveParsed.location.trim(),
                            description = appliedTemplate?.description.orEmpty().trim(),
                            reminderMinutes = effectiveParsed.reminderMinutes,
                            isAllDay = effectiveParsed.isAllDay
                        )
                    )
                }
            }
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        QuickEntryActionRow(
            canSave = canSave && !isSubmitting,
            isBusy = isSubmitting,
            onMoreOptions = {
                val now = SystemClock.elapsedRealtime()
                if (!isSubmitting && now - lastSubmitMs >= SUBMIT_DEBOUNCE_MS) {
                    lastSubmitMs = now
                    isSubmitting = true
                    onOpenFullEditor(buildCalendarEvent())
                }
            },
            onAdd = submitQuickEntry
        )
    }

    templateToDelete?.let { pending ->
        DeleteTemplateConfirmDialog(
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
            maxLines = 1,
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
private fun ParsedPreviewChip(
    chip: QuickEntryChip
) {
    val style = resolveChipVisualStyle(chip.kind)
    Surface(
        shape = ChipShape,
        color = style.containerColor,
        border = BorderStroke(SelectedBorderWidth, style.borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs + 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Icon(
                imageVector = style.icon,
                contentDescription = null,
                tint = style.contentColor,
                modifier = Modifier.size(ChipIconSize)
            )
            Text(
                text = chip.text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = PharosTextStyles.tabularNumberCaption.fontFeatureSettings
                ),
                color = style.contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Immutable
private data class QuickEntrySummaryPreview(
    val titleLine: String,
    val scheduleLine: String
)

@Composable
private fun SummaryBanner(
    titleLine: String,
    scheduleLine: String,
    accentColor: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ChipShape,
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineBorderWidth, PharosTheme.colors.hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(CalendarDotSize)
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
private fun CalendarSelectorStrip(
    calendars: List<CalendarDescriptor>,
    selectedCalendarId: String?,
    onSelect: (CalendarDescriptor) -> Unit
) {
    val fallbackColor = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Text(
            text = stringResource(R.string.editor_section_calendar),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            contentPadding = PaddingValues(horizontal = 0.dp)
        ) {
            items(
                items = calendars,
                key = { it.id },
                contentType = { "calendar_chip" }
            ) { calendar ->
                val isSelected = calendar.id == selectedCalendarId
                val dotColor = calendar.colorArgb.toComposeColorOr(fallbackColor)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(calendar) },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(CalendarDotSize)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    },
                    label = {
                        Text(
                            text = calendar.name,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    shape = ChipShape,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = PharosTheme.colors.hairline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        borderWidth = SelectedBorderWidth
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = PharosTheme.colors.surfaceSubtle,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = PharosTheme.colors.accentSoft,
                        selectedLabelColor = PharosTheme.colors.accentInk
                    )
                )
            }
        }
    }
}

@Composable
private fun TemplatesStrip(
    templates: List<EventTemplateEntity>,
    appliedTemplateId: Long?,
    canSaveTemplate: Boolean,
    onApplyTemplate: (EventTemplateEntity) -> Unit,
    onRequestDeleteTemplate: (EventTemplateEntity) -> Unit,
    onSaveCurrentAsTemplate: () -> Unit
) {
    if (templates.isEmpty() && !canSaveTemplate) return

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        if (templates.isNotEmpty()) {
            Text(
                text = stringResource(R.string.quick_entry_templates_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
            )
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(
                items = templates,
                key = { it.id },
                contentType = { "template_chip" }
            ) { template ->
                TemplateChip(
                    template = template,
                    isSelected = template.id == appliedTemplateId,
                    onClick = { onApplyTemplate(template) },
                    onDeleteRequest = { onRequestDeleteTemplate(template) }
                )
            }
            item(
                key = "save_as_template",
                contentType = "save_as_template_chip"
            ) {
                SaveAsTemplateChip(
                    enabled = canSaveTemplate,
                    onClick = onSaveCurrentAsTemplate
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TemplateChip(
    template: EventTemplateEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    val deleteCd = stringResource(R.string.quick_entry_delete_template_cd, template.title)
    val containerColor = if (isSelected) {
        PharosTheme.colors.accentSoft
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    } else {
        PharosTheme.colors.hairline
    }
    val contentColor = if (isSelected) {
        PharosTheme.colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val durationLabel = formatDurationLabel(template.durationMinutes, template.isAllDay)

    Surface(
        shape = ChipShape,
        color = containerColor,
        border = BorderStroke(SelectedBorderWidth, borderColor),
        modifier = Modifier
            .heightIn(min = TemplateChipMinHeight)
            .clip(ChipShape)
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onDeleteRequest
            )
    ) {
        Row(
            modifier = Modifier.padding(start = PharosSpacing.sm, end = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = template.title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (durationLabel.isNotEmpty()) {
                Text(
                    text = durationLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(TemplateDeleteTouchSize)
                    .clip(CircleShape)
                    .clickable(
                        role = Role.Button,
                        onClick = onDeleteRequest
                    )
                    .semantics { contentDescription = deleteCd },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = null,
                    tint = contentColor.copy(alpha = 0.7f),
                    modifier = Modifier.size(TemplateDeleteIconSize)
                )
            }
        }
    }
}

@Composable
private fun SaveAsTemplateChip(
    enabled: Boolean,
    onClick: () -> Unit
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    }
    val borderColor = if (enabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
    } else {
        PharosTheme.colors.hairline
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = ChipShape,
        color = Color.Transparent,
        border = BorderStroke(SelectedBorderWidth, borderColor),
        modifier = Modifier.heightIn(min = TemplateChipMinHeight)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Icon(
                imageVector = Icons.Rounded.BookmarkAdd,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(ChipIconSize + 2.dp)
            )
            Text(
                text = stringResource(R.string.quick_entry_save_template),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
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
            shape = ControlShape,
            border = BorderStroke(SelectedBorderWidth, MaterialTheme.colorScheme.outline),
            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = ActionButtonMinHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                modifier = Modifier.size(ButtonIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.quick_entry_more_options),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = onAdd,
            enabled = canSave,
            shape = ControlShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(horizontal = PharosSpacing.lg),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = ActionButtonMinHeight)
        ) {
            Text(
                text = stringResource(R.string.quick_entry_action_add),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DeleteTemplateConfirmDialog(
    templateTitle: String,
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
                text = stringResource(R.string.quick_entry_delete_template_title),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Text(
                text = stringResource(R.string.quick_entry_delete_template_message, templateTitle),
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (confirmTriggered) return@TextButton
                    confirmTriggered = true
                    onConfirm()
                },
                enabled = !confirmTriggered,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = PharosTheme.colors.danger
                ),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.event_detail_delete_confirm),
                    maxLines = 1,
                    softWrap = false,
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
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.event_detail_cancel),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun resolveChipVisualStyle(kind: QuickEntryChipKind): ChipVisualStyle {
    val isDark = PharosTheme.colors.isDark
    val bgAlpha = if (isDark) CHIP_BG_ALPHA_DARK else CHIP_BG_ALPHA_LIGHT
    val borderAlpha = if (isDark) CHIP_BORDER_ALPHA_DARK else CHIP_BORDER_ALPHA_LIGHT

    return when (kind) {
        QuickEntryChipKind.DATE -> ChipVisualStyle(
            containerColor = PharosTheme.colors.accentSoft,
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = borderAlpha),
            contentColor = PharosTheme.colors.accentInk,
            icon = Icons.Rounded.CalendarToday
        )

        QuickEntryChipKind.TIME -> {
            val tint = if (isDark) TimeDarkTint else TimeLightTint
            ChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.Schedule
            )
        }

        QuickEntryChipKind.DURATION -> {
            val tint = if (isDark) DurationDarkTint else DurationLightTint
            ChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.Timelapse
            )
        }

        QuickEntryChipKind.REPEAT -> {
            val tint = PharosTheme.colors.warning
            ChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.Repeat
            )
        }

        QuickEntryChipKind.LOCATION -> {
            val tint = PharosTheme.colors.success
            ChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.LocationOn
            )
        }

        QuickEntryChipKind.TASK -> {
            val tint = if (isDark) TaskDarkTint else TaskLightTint
            ChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.TaskAlt
            )
        }

        QuickEntryChipKind.REMINDER -> {
            val tint = PharosTheme.colors.danger
            ChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.NotificationsNone
            )
        }
    }
}

@Composable
private fun buildPreviewChips(
    parsed: ParsedQuickEntry,
    effectiveParsed: ParsedQuickEntry,
    appliedTemplate: EventTemplateEntity?
): List<QuickEntryChip> {
    val existingKinds = remember(parsed.detectedChips) {
        parsed.detectedChips.mapTo(mutableSetOf()) { it.kind }
    }
    val needDuration = !effectiveParsed.isAllDay && QuickEntryChipKind.DURATION !in existingKinds
    val durationLabel = if (needDuration) {
        formatDurationLabel(
            durationMinutes = effectiveParsed.durationMinutes
                ?: NaturalLanguageEventParser.DEFAULT_TIMED_DURATION_MINUTES,
            isAllDay = false
        )
    } else {
        ""
    }
    val needReminder = appliedTemplate != null &&
        QuickEntryChipKind.REMINDER !in existingKinds &&
        effectiveParsed.reminderMinutes != null
    val reminderLabel = if (needReminder) {
        formatReminderLabel(effectiveParsed.reminderMinutes)
    } else {
        ""
    }

    return remember(parsed.detectedChips, effectiveParsed.location, appliedTemplate, existingKinds, durationLabel, reminderLabel) {
        val result = parsed.detectedChips.toMutableList()
        if (durationLabel.isNotEmpty()) {
            result += QuickEntryChip(QuickEntryChipKind.DURATION, durationLabel)
        }
        if (appliedTemplate != null) {
            if (QuickEntryChipKind.LOCATION !in existingKinds && effectiveParsed.location.isNotBlank()) {
                result += QuickEntryChip(QuickEntryChipKind.LOCATION, effectiveParsed.location.trim())
            }
            if (needReminder && reminderLabel.isNotEmpty()) {
                result += QuickEntryChip(QuickEntryChipKind.REMINDER, reminderLabel)
            }
        }
        result
    }
}

@Composable
private fun formatSummaryPreview(
    parsed: ParsedQuickEntry,
    anchorDate: LocalDate,
    today: LocalDate,
    locale: Locale,
    use24Hour: Boolean
): QuickEntrySummaryPreview {
    val untitledLabel = stringResource(R.string.agenda_event_untitled)
    val taskLabel = stringResource(R.string.editor_type_task)
    val titleText = remember(parsed.title, untitledLabel) {
        parsed.title.trim().ifEmpty { untitledLabel }
    }
    val titleWithKind = if (parsed.isTask) {
        stringResource(R.string.quick_entry_summary_pair, taskLabel, titleText)
    } else {
        titleText
    }
    val dateLabel = formatRelativeDateLabel(parsed.date, anchorDate, today, locale)
    val whenPart = if (parsed.isAllDay) {
        stringResource(R.string.quick_entry_summary_pair, dateLabel, stringResource(R.string.calendar_all_day))
    } else {
        val resolvedDuration = remember(parsed.durationMinutes) {
            (parsed.durationMinutes ?: NaturalLanguageEventParser.DEFAULT_TIMED_DURATION_MINUTES)
                .coerceAtLeast(1)
        }
        val formattedTimes = remember(parsed.startMinutes, resolvedDuration, use24Hour, locale) {
            val startMin = (parsed.startMinutes ?: (NaturalLanguageEventParser.DEFAULT_START_HOUR * MINUTES_PER_HOUR))
                .coerceIn(0, MINUTES_PER_DAY - 1)
            val endMinRaw = startMin + resolvedDuration
            val dayOffset = endMinRaw / MINUTES_PER_DAY
            val endMin = endMinRaw % MINUTES_PER_DAY
            val timeFormatter = cachedQuickEntryFormatter(
                if (use24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H,
                locale
            )
            val startText = LocalTime.of(startMin / MINUTES_PER_HOUR, startMin % MINUTES_PER_HOUR)
                .format(timeFormatter)
            val endBaseText = LocalTime.of(endMin / MINUTES_PER_HOUR, endMin % MINUTES_PER_HOUR)
                .format(timeFormatter)
            val endText = if (dayOffset > 0) "$endBaseText (+${dayOffset}d)" else endBaseText
            startText to endText
        }
        val rangeText = stringResource(R.string.quick_entry_time_range, formattedTimes.first, formattedTimes.second)
        val durationLabel = formatDurationLabel(resolvedDuration, isAllDay = false)
        val rangeWithDuration = if (durationLabel.isNotEmpty()) {
            stringResource(R.string.quick_entry_summary_pair, rangeText, durationLabel)
        } else {
            rangeText
        }
        stringResource(R.string.quick_entry_summary_pair, dateLabel, rangeWithDuration)
    }
    return remember(titleWithKind, whenPart) {
        QuickEntrySummaryPreview(
            titleLine = titleWithKind,
            scheduleLine = whenPart
        )
    }
}

@Composable
private fun formatRelativeDateLabel(
    date: LocalDate,
    anchorDate: LocalDate,
    today: LocalDate,
    locale: Locale
): String = when (date) {
    today -> stringResource(R.string.agenda_today)
    today.plusDays(1) -> stringResource(R.string.agenda_tomorrow)
    today.minusDays(1) -> stringResource(R.string.agenda_yesterday)
    else -> remember(date, anchorDate.year, locale) {
        val pattern = if (date.year == anchorDate.year) DATE_PATTERN_SAME_YEAR else DATE_PATTERN_WITH_YEAR
        date.format(cachedQuickEntryFormatter(pattern, locale))
    }
}

@Composable
private fun formatDurationLabel(
    durationMinutes: Int,
    isAllDay: Boolean
): String {
    if (isAllDay) return stringResource(R.string.calendar_all_day)
    val safeMinutes = durationMinutes.coerceAtLeast(0)
    if (safeMinutes == 0) return ""
    val hours = safeMinutes / MINUTES_PER_HOUR
    val remMinutes = safeMinutes % MINUTES_PER_HOUR
    return when {
        hours > 0 && remMinutes > 0 -> stringResource(R.string.quick_entry_duration_hours_minutes, hours, remMinutes)
        hours > 0 -> stringResource(R.string.quick_entry_duration_hours, hours)
        else -> stringResource(R.string.quick_entry_duration_minutes, remMinutes)
    }
}

@Composable
private fun formatReminderLabel(minutes: Int?): String {
    if (minutes == null) return stringResource(R.string.event_detail_reminder_none)
    return when {
        minutes <= 0 -> stringResource(R.string.event_detail_reminder_at_start)
        minutes % MINUTES_PER_DAY == 0 -> stringResource(R.string.event_detail_reminder_days, minutes / MINUTES_PER_DAY)
        minutes % MINUTES_PER_HOUR == 0 -> stringResource(R.string.event_detail_reminder_hours, minutes / MINUTES_PER_HOUR)
        else -> stringResource(R.string.event_detail_reminder_minutes, minutes)
    }
}

private fun applyTemplateOverrides(
    parsed: ParsedQuickEntry,
    template: EventTemplateEntity?
): ParsedQuickEntry {
    if (template == null) return parsed
    val detectedKinds = parsed.detectedChips.map { it.kind }.toSet()
    val hasDuration = QuickEntryChipKind.DURATION in detectedKinds
    val hasTime = QuickEntryChipKind.TIME in detectedKinds
    val hasLocation = QuickEntryChipKind.LOCATION in detectedKinds || parsed.location.isNotBlank()
    val hasReminder = QuickEntryChipKind.REMINDER in detectedKinds

    return parsed.copy(
        durationMinutes = if (hasDuration) parsed.durationMinutes else template.durationMinutes,
        isAllDay = if (hasTime) parsed.isAllDay else (parsed.isAllDay || template.isAllDay),
        location = if (hasLocation) parsed.location else template.location,
        reminderMinutes = if (hasReminder) parsed.reminderMinutes else template.reminderMinutes
    )
}

private fun Int?.toComposeColorOr(fallback: Color): Color {
    val raw = this ?: return fallback
    return if ((raw ushr ALPHA_MASK_SHIFT) == 0) fallback else Color(raw)
}
