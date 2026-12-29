package team.pharos.calendar.ui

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarDescriptor
import team.pharos.calendar.core.NaturalLanguageEventParser
import team.pharos.calendar.core.ParsedQuickEntry
import team.pharos.calendar.core.QuickEntryChip
import team.pharos.calendar.core.QuickEntryChipKind
import team.pharos.calendar.data.EventTemplateEntity
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val QUICK_ENTRY_MINUTES_PER_HOUR = 60
private const val QUICK_ENTRY_MINUTES_PER_DAY = 1440
private const val QUICK_ENTRY_ALPHA_MASK_SHIFT = 24
private const val QUICK_ENTRY_DATE_PATTERN_SAME_YEAR = "EEE, d MMM"
private const val QUICK_ENTRY_DATE_PATTERN_WITH_YEAR = "EEE, d MMM yyyy"
private const val QUICK_ENTRY_TIME_PATTERN_24H = "HH:mm"
private const val QUICK_ENTRY_TIME_PATTERN_12H = "h:mm a"
private const val QUICK_ENTRY_MAX_FORMATTER_CACHE_SIZE = 48

private const val QUICK_ENTRY_CHIP_BG_ALPHA_LIGHT = 0.12f
private const val QUICK_ENTRY_CHIP_BG_ALPHA_DARK = 0.18f
private const val QUICK_ENTRY_CHIP_BORDER_ALPHA_LIGHT = 0.26f
private const val QUICK_ENTRY_CHIP_BORDER_ALPHA_DARK = 0.34f

private val QuickEntryTimeLightTint by lazy { Color(0xFF1D4ED8) }
private val QuickEntryTimeDarkTint by lazy { Color(0xFF93C5FD) }
private val QuickEntryDurationLightTint by lazy { Color(0xFF0E7490) }
private val QuickEntryDurationDarkTint by lazy { Color(0xFF67E8F9) }
private val QuickEntryTaskLightTint by lazy { Color(0xFF6D28D9) }
private val QuickEntryTaskDarkTint by lazy { Color(0xFFC4B5FD) }

private val QuickEntryChipBorderWidth by lazy { 1.dp }
private val QuickEntryCalendarDotSize by lazy { 9.dp }
private val QuickEntryChipIconSize by lazy { 14.dp }
private val QuickEntryTemplateChipMinHeight by lazy { PharosSpacing.minTouchTarget }
private val QuickEntryTemplateDeleteTouchSize by lazy { PharosSpacing.minTouchTarget }
private val QuickEntryTemplateDeleteIconSize by lazy { 14.dp }
private val QuickEntryChipShape by lazy { RoundedCornerShape(PharosCornerRadius.chip) }

private val QuickEntryFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

internal fun quickEntryCachedFormatter(pattern: String, locale: Locale): DateTimeFormatter {
    val key = "$pattern|${locale.toLanguageTag()}"
    QuickEntryFormatterCache[key]?.let { return it }
    if (QuickEntryFormatterCache.size >= QUICK_ENTRY_MAX_FORMATTER_CACHE_SIZE) {
        QuickEntryFormatterCache.clear()
    }
    return QuickEntryFormatterCache.computeIfAbsent(key) {
        DateTimeFormatter.ofPattern(pattern, locale)
    }
}

internal fun quickEntryFormatDateWithCache(
    date: LocalDate,
    anchorYear: Int,
    locale: Locale
): String {
    val pattern = if (date.year == anchorYear) {
        QUICK_ENTRY_DATE_PATTERN_SAME_YEAR
    } else {
        QUICK_ENTRY_DATE_PATTERN_WITH_YEAR
    }
    return date.format(quickEntryCachedFormatter(pattern, locale))
}

internal fun quickEntryFormatTimeRange(
    startMinutes: Int?,
    durationMinutes: Int,
    use24Hour: Boolean,
    locale: Locale
): Pair<String, String> {
    val safeDuration = durationMinutes.coerceAtLeast(1)
    val startMin = (startMinutes ?: (NaturalLanguageEventParser.DEFAULT_START_HOUR * QUICK_ENTRY_MINUTES_PER_HOUR))
        .coerceIn(0, QUICK_ENTRY_MINUTES_PER_DAY - 1)
    val endMinRaw = startMin + safeDuration
    val dayOffset = endMinRaw / QUICK_ENTRY_MINUTES_PER_DAY
    val endMin = endMinRaw % QUICK_ENTRY_MINUTES_PER_DAY
    val timeFormatter = quickEntryCachedFormatter(
        if (use24Hour) QUICK_ENTRY_TIME_PATTERN_24H else QUICK_ENTRY_TIME_PATTERN_12H,
        locale
    )
    val startText = LocalTime.of(startMin / QUICK_ENTRY_MINUTES_PER_HOUR, startMin % QUICK_ENTRY_MINUTES_PER_HOUR)
        .format(timeFormatter)
    val endBaseText = LocalTime.of(endMin / QUICK_ENTRY_MINUTES_PER_HOUR, endMin % QUICK_ENTRY_MINUTES_PER_HOUR)
        .format(timeFormatter)
    val endText = if (dayOffset > 0) {
        val daySuffix = if (locale.language.equals("ru", ignoreCase = true)) "+$dayOffset д" else "+${dayOffset}d"
        "$endBaseText ($daySuffix)"
    } else {
        endBaseText
    }
    return startText to endText
}

internal fun quickEntryApplyTemplateOverrides(
    parsed: ParsedQuickEntry,
    template: EventTemplateEntity?
): ParsedQuickEntry {
    if (template == null) return parsed
    val detectedKinds = parsed.detectedChips.mapTo(HashSet()) { it.kind }
    val hasDuration = QuickEntryChipKind.DURATION in detectedKinds
    val hasTime = QuickEntryChipKind.TIME in detectedKinds
    val hasLocation = QuickEntryChipKind.LOCATION in detectedKinds || parsed.location.isNotBlank()
    val hasReminder = QuickEntryChipKind.REMINDER in detectedKinds

    val resolvedIsAllDay = if (hasTime || hasDuration) parsed.isAllDay else template.isAllDay
    return parsed.copy(
        durationMinutes = if (hasDuration) parsed.durationMinutes else template.durationMinutes,
        isAllDay = resolvedIsAllDay,
        location = if (hasLocation) parsed.location else template.location,
        reminderMinutes = if (hasReminder) parsed.reminderMinutes else template.reminderMinutes?.takeIf { it >= 0 }
    )
}

internal fun Int?.quickEntryToComposeColorOr(fallback: Color): Color {
    val raw = this ?: return fallback
    return if ((raw ushr QUICK_ENTRY_ALPHA_MASK_SHIFT) == 0) fallback else Color(raw)
}

@Immutable
internal data class QuickEntrySummaryPreview(
    val titleLine: String,
    val scheduleLine: String
)

@Immutable
private data class QuickEntryChipVisualStyle(
    val containerColor: Color,
    val borderColor: Color,
    val contentColor: Color,
    val icon: ImageVector
)

@Composable
internal fun QuickEntryParsedPreviewChip(
    chip: QuickEntryChip
) {
    val style = resolveQuickEntryChipVisualStyle(chip.kind)
    Surface(
        shape = QuickEntryChipShape,
        color = style.containerColor,
        border = BorderStroke(QuickEntryChipBorderWidth, style.borderColor),
        modifier = Modifier.semantics(mergeDescendants = true) {}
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
                modifier = Modifier.size(QuickEntryChipIconSize)
            )
            Text(
                text = chip.text,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = PharosTextStyles.tabularNumberCaption.fontFeatureSettings
                ),
                color = style.contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickEntryCalendarSelectorStrip(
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
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            calendars.forEach { calendar ->
                val isSelected = calendar.id == selectedCalendarId
                val dotColor = calendar.colorArgb.quickEntryToComposeColorOr(fallbackColor)
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(calendar) },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(QuickEntryCalendarDotSize)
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    shape = QuickEntryChipShape,
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = PharosTheme.colors.hairline,
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                        borderWidth = QuickEntryChipBorderWidth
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickEntryTemplatesStrip(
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = PharosSpacing.xxs)
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            templates.forEach { template ->
                QuickEntryTemplateChip(
                    template = template,
                    isSelected = template.id == appliedTemplateId,
                    onClick = { onApplyTemplate(template) },
                    onDeleteRequest = { onRequestDeleteTemplate(template) }
                )
            }
            QuickEntrySaveAsTemplateChip(
                enabled = canSaveTemplate,
                onClick = onSaveCurrentAsTemplate
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickEntryTemplateChip(
    template: EventTemplateEntity,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    val deleteCd = stringResource(R.string.quick_entry_delete_template_cd, template.title)
    val containerColor = if (isSelected) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    } else {
        PharosTheme.colors.hairline
    }
    val contentColor = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurface
    val durationLabel = quickEntryFormatDurationLabel(template.durationMinutes, template.isAllDay)

    Surface(
        shape = QuickEntryChipShape,
        color = containerColor,
        border = BorderStroke(QuickEntryChipBorderWidth, borderColor),
        modifier = Modifier
            .heightIn(min = QuickEntryTemplateChipMinHeight)
            .clip(QuickEntryChipShape)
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(vertical = PharosSpacing.xxs)
            )
            if (durationLabel.isNotEmpty()) {
                Text(
                    text = durationLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(QuickEntryTemplateDeleteTouchSize)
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
                    modifier = Modifier.size(QuickEntryTemplateDeleteIconSize)
                )
            }
        }
    }
}

@Composable
private fun QuickEntrySaveAsTemplateChip(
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
        shape = QuickEntryChipShape,
        color = Color.Transparent,
        border = BorderStroke(QuickEntryChipBorderWidth, borderColor),
        modifier = Modifier.heightIn(min = QuickEntryTemplateChipMinHeight)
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
                modifier = Modifier.size(QuickEntryChipIconSize + 2.dp)
            )
            Text(
                text = stringResource(R.string.quick_entry_save_template),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun QuickEntryDeleteTemplateConfirmDialog(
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

@Composable
private fun resolveQuickEntryChipVisualStyle(kind: QuickEntryChipKind): QuickEntryChipVisualStyle {
    val isDark = PharosTheme.colors.isDark
    val bgAlpha = if (isDark) QUICK_ENTRY_CHIP_BG_ALPHA_DARK else QUICK_ENTRY_CHIP_BG_ALPHA_LIGHT
    val borderAlpha = if (isDark) QUICK_ENTRY_CHIP_BORDER_ALPHA_DARK else QUICK_ENTRY_CHIP_BORDER_ALPHA_LIGHT

    return when (kind) {
        QuickEntryChipKind.DATE -> QuickEntryChipVisualStyle(
            containerColor = PharosTheme.colors.accentSoft,
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = borderAlpha),
            contentColor = PharosTheme.colors.accentInk,
            icon = Icons.Rounded.CalendarToday
        )
        QuickEntryChipKind.TIME -> {
            val tint = if (isDark) QuickEntryTimeDarkTint else QuickEntryTimeLightTint
            QuickEntryChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.Schedule
            )
        }
        QuickEntryChipKind.DURATION -> {
            val tint = if (isDark) QuickEntryDurationDarkTint else QuickEntryDurationLightTint
            QuickEntryChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.Timelapse
            )
        }
        QuickEntryChipKind.REPEAT -> {
            val tint = PharosTheme.colors.warning
            QuickEntryChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.Repeat
            )
        }
        QuickEntryChipKind.LOCATION -> {
            val tint = PharosTheme.colors.success
            QuickEntryChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.LocationOn
            )
        }
        QuickEntryChipKind.TASK -> {
            val tint = if (isDark) QuickEntryTaskDarkTint else QuickEntryTaskLightTint
            QuickEntryChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.TaskAlt
            )
        }
        QuickEntryChipKind.REMINDER -> {
            val tint = PharosTheme.colors.danger
            QuickEntryChipVisualStyle(
                containerColor = tint.copy(alpha = bgAlpha),
                borderColor = tint.copy(alpha = borderAlpha),
                contentColor = tint,
                icon = Icons.Rounded.NotificationsNone
            )
        }
    }
}

@Composable
internal fun quickEntryBuildPreviewChips(
    parsed: ParsedQuickEntry,
    effectiveParsed: ParsedQuickEntry,
    appliedTemplate: EventTemplateEntity?
): List<QuickEntryChip> {
    val existingKinds = remember(parsed.detectedChips) {
        parsed.detectedChips.mapTo(mutableSetOf()) { it.kind }
    }
    val needDuration = !effectiveParsed.isAllDay && QuickEntryChipKind.DURATION !in existingKinds
    val durationLabel = if (needDuration) {
        quickEntryFormatDurationLabel(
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
        quickEntryFormatReminderLabel(effectiveParsed.reminderMinutes)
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
internal fun quickEntryFormatSummaryPreview(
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
    val dateLabel = quickEntryFormatRelativeDateLabel(parsed.date, anchorDate, today, locale)
    val whenPart = if (parsed.isAllDay) {
        stringResource(R.string.quick_entry_summary_pair, dateLabel, stringResource(R.string.calendar_all_day))
    } else {
        val resolvedDuration = remember(parsed.durationMinutes) {
            (parsed.durationMinutes ?: NaturalLanguageEventParser.DEFAULT_TIMED_DURATION_MINUTES)
                .coerceAtLeast(1)
        }
        val formattedTimes = remember(parsed.startMinutes, resolvedDuration, use24Hour, locale) {
            quickEntryFormatTimeRange(parsed.startMinutes, resolvedDuration, use24Hour, locale)
        }
        val rangeText = stringResource(R.string.quick_entry_time_range, formattedTimes.first, formattedTimes.second)
        val durationLabel = quickEntryFormatDurationLabel(resolvedDuration, isAllDay = false)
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
private fun quickEntryFormatRelativeDateLabel(
    date: LocalDate,
    anchorDate: LocalDate,
    today: LocalDate,
    locale: Locale
): String = when (date) {
    today -> stringResource(R.string.agenda_today)
    today.plusDays(1) -> stringResource(R.string.agenda_tomorrow)
    today.minusDays(1) -> stringResource(R.string.agenda_yesterday)
    else -> remember(date, anchorDate.year, locale) {
        quickEntryFormatDateWithCache(date, anchorDate.year, locale)
    }
}

@Composable
private fun quickEntryFormatDurationLabel(
    durationMinutes: Int,
    isAllDay: Boolean
): String {
    if (isAllDay) return stringResource(R.string.calendar_all_day)
    val safeMinutes = durationMinutes.coerceAtLeast(0)
    if (safeMinutes == 0) return ""
    val hours = safeMinutes / QUICK_ENTRY_MINUTES_PER_HOUR
    val remMinutes = safeMinutes % QUICK_ENTRY_MINUTES_PER_HOUR
    return when {
        hours > 0 && remMinutes > 0 -> stringResource(R.string.quick_entry_duration_hours_minutes, hours, remMinutes)
        hours > 0 -> stringResource(R.string.quick_entry_duration_hours, hours)
        else -> stringResource(R.string.quick_entry_duration_minutes, remMinutes)
    }
}

@Composable
private fun quickEntryFormatReminderLabel(minutes: Int?): String {
    if (minutes == null) return stringResource(R.string.event_detail_reminder_none)
    return when {
        minutes <= 0 -> stringResource(R.string.event_detail_reminder_at_start)
        minutes % QUICK_ENTRY_MINUTES_PER_DAY == 0 ->
            stringResource(R.string.event_detail_reminder_days, minutes / QUICK_ENTRY_MINUTES_PER_DAY)
        minutes % QUICK_ENTRY_MINUTES_PER_HOUR == 0 ->
            stringResource(R.string.event_detail_reminder_hours, minutes / QUICK_ENTRY_MINUTES_PER_HOUR)
        else -> stringResource(R.string.event_detail_reminder_minutes, minutes)
    }
}
