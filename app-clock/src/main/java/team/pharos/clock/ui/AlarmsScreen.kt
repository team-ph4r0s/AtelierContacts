package team.pharos.clock.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import team.pharos.clock.R
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.formatRepeatSummary
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.PharosInteropRouter

private const val DISABLED_ALARM_ALPHA = 0.56f
private const val NEXT_ALARM_REFRESH_MS = 15_000L
private const val MIN_REFRESH_DELAY_MS = 250L
private val LIST_BOTTOM_PADDING = 96.dp

private data class AlarmRowLabels(
    val untitled: String,
    val editAction: String,
    val createCalendarEvent: String,
    val createNote: String,
    val moreActionsCd: String
)

@Composable
fun AlarmsScreen(
    alarms: List<AlarmItem>,
    defaultSnoozeMinutes: Int,
    defaultGradualVolumeSeconds: Int,
    onToggleAlarm: (AlarmItem, Boolean) -> Unit,
    onSaveAlarm: (AlarmItem) -> Unit,
    onDeleteAlarm: (Long) -> Unit,
    onSkipNextAlarm: (AlarmItem) -> Unit,
    onClearSkipNext: (AlarmItem) -> Unit,
    onCreateAlarmClick: () -> Unit,
    modifier: Modifier = Modifier,
    externalEditorAlarm: AlarmItem? = null,
    onDismissExternalEditor: () -> Unit = {},
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val isRu = alarmIsRussianLocale(locale)
    val systemZone = ZoneId.systemDefault()

    val rowLabels = AlarmRowLabels(
        untitled = stringResource(R.string.clock_alarms_untitled),
        editAction = stringResource(R.string.clock_editor_title_edit),
        createCalendarEvent = stringResource(R.string.clock_alarms_create_calendar_event),
        createNote = stringResource(R.string.clock_alarms_create_note),
        moreActionsCd = stringResource(R.string.clock_alarms_more_actions_cd)
    )
    val calendarNotInstalledMessage = stringResource(R.string.clock_alarms_calendar_not_installed)
    val notesNotInstalledMessage = stringResource(R.string.clock_alarms_notes_not_installed)
    val exactAlarmSettingsUnavailableMessage = stringResource(R.string.clock_exact_alarm_settings_unavailable)

    var use24Hour by remember(context) { mutableStateOf(DateFormat.is24HourFormat(context)) }
    var canScheduleExactAlarms by remember(context) { mutableStateOf(resolveCanScheduleExactAlarms(context)) }
    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canScheduleExactAlarms = resolveCanScheduleExactAlarms(context)
                use24Hour = DateFormat.is24HourFormat(context)
                nowEpochMillis = System.currentTimeMillis()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val lastActionAtMs = remember { HashMap<String, Long>() }
    val canRunAction: (String) -> Boolean = remember {
        { actionKey ->
            val now = SystemClock.elapsedRealtime()
            val allowed = alarmShouldRunDebouncedAction(lastActionAtMs[actionKey], now)
            if (allowed) lastActionAtMs[actionKey] = now
            allowed
        }
    }
    fun runDebounced(key: String, haptic: () -> Unit = haptics::tick, block: () -> Unit) {
        if (canRunAction(key)) {
            haptic()
            block()
        }
    }

    val hasEnabledAlarm = remember(alarms) { alarms.any { it.isEnabled } }
    LaunchedEffect(hasEnabledAlarm) {
        nowEpochMillis = System.currentTimeMillis()
        if (!hasEnabledAlarm) return@LaunchedEffect
        while (isActive) {
            val current = System.currentTimeMillis()
            nowEpochMillis = current
            val delayMs = (NEXT_ALARM_REFRESH_MS - (current % NEXT_ALARM_REFRESH_MS))
                .coerceIn(MIN_REFRESH_DELAY_MS, NEXT_ALARM_REFRESH_MS)
            delay(delayMs)
        }
    }

    var editingAlarm by remember { mutableStateOf<AlarmItem?>(null) }
    var challengePreviewMode by remember { mutableStateOf<DismissMode?>(null) }

    LaunchedEffect(externalEditorAlarm) {
        if (externalEditorAlarm != null) {
            editingAlarm = externalEditorAlarm
            onDismissExternalEditor()
        }
    }

    val nextAlarm = remember(alarms, nowEpochMillis, systemZone) {
        computeNextAlarmSummary(alarms, nowEpochMillis, systemZone)
    }

    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val cardBorder = remember(isDark, hairlineColor) {
        if (!isDark) BorderStroke(AlarmHairlineWidth, hairlineColor) else null
    }
    val chipOutlineBorder = remember(hairlineColor) { BorderStroke(AlarmHairlineWidth, hairlineColor) }

    val openCalendarEventForAlarm: (AlarmItem) -> Unit = { alarm ->
        val resolvedLabel = alarm.label.trim().ifEmpty { rowLabels.untitled }
        val epochDay = computeAlarmTargetEpochDay(alarm, nowEpochMillis, systemZone)
        if (!PharosInteropRouter.createCalendarEvent(context, title = resolvedLabel, epochDay = epochDay)) {
            onShowMessage(calendarNotInstalledMessage)
        }
    }
    val openNoteForAlarm: (AlarmItem) -> Unit = { alarm ->
        val resolvedLabel = alarm.label.trim().ifEmpty { rowLabels.untitled }
        val timeText = formatAlarmLocalTime(alarm.hour, alarm.minute, use24Hour, locale)
        val repeatSummary = formatRepeatSummary(alarm.repeatDaysMask, isRu)
        if (!PharosInteropRouter.createNote(context, title = resolvedLabel, body = "$timeText · $repeatSummary", tags = "clock")) {
            onShowMessage(notesNotInstalledMessage)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExactAlarms) {
            ExactAlarmNoticeBanner(
                onAllowClick = {
                    runDebounced("exact_alarm_settings") {
                        openExactAlarmSettings(context, exactAlarmSettingsUnavailableMessage, onShowMessage)
                    }
                },
                modifier = Modifier.padding(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.xs
                )
            )
        }

        if (alarms.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.screenHorizontal),
                contentAlignment = Alignment.Center
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.AlarmOff,
                    title = stringResource(R.string.clock_alarms_empty_title),
                    description = stringResource(R.string.clock_alarms_empty_description),
                    actionLabel = stringResource(R.string.clock_alarms_add_action),
                    onAction = { runDebounced("create_alarm", block = onCreateAlarmClick) }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = LIST_BOTTOM_PADDING
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                item(key = "next_alarm_banner", contentType = "next_alarm_banner") {
                    NextAlarmBanner(
                        summary = nextAlarm,
                        use24Hour = use24Hour,
                        locale = locale,
                        systemZone = systemZone,
                        emptyBannerBorder = cardBorder,
                        onOpenChallengePreview = {
                            runDebounced("open_challenge_preview") {
                                challengePreviewMode = nextAlarm?.alarm?.dismissMode
                                    ?.takeIf { it != DismissMode.NONE }
                                    ?: DismissMode.MATH_EASY
                            }
                        }
                    )
                }

                itemsIndexed(
                    items = alarms,
                    key = { index, alarm -> alarmListItemKey(alarm, index) },
                    contentType = { _, _ -> "alarm_card" }
                ) { index, alarm ->
                    val actionId = alarmListItemKey(alarm, index)
                    AlarmCardRow(
                        alarm = alarm,
                        isRu = isRu,
                        use24Hour = use24Hour,
                        locale = locale,
                        nowEpochMillis = nowEpochMillis,
                        cardBorder = cardBorder,
                        skipChipBorder = chipOutlineBorder,
                        labels = rowLabels,
                        onClick = { runDebounced("edit:$actionId") { editingAlarm = alarm } },
                        onToggle = { enabled -> runDebounced("toggle:$actionId") { onToggleAlarm(alarm, enabled) } },
                        onSkipNext = { runDebounced("skip:$actionId") { onSkipNextAlarm(alarm) } },
                        onClearSkipNext = { runDebounced("skip:$actionId") { onClearSkipNext(alarm) } },
                        onCreateCalendarEvent = { runDebounced("cal:$actionId") { openCalendarEventForAlarm(alarm) } },
                        onCreateNote = { runDebounced("note:$actionId") { openNoteForAlarm(alarm) } }
                    )
                }
            }
        }
    }

    val currentEditor = editingAlarm
    if (currentEditor != null) {
        AlarmEditorSheet(
            initialAlarm = currentEditor,
            defaultSnoozeMinutes = defaultSnoozeMinutes,
            defaultGradualVolumeSeconds = defaultGradualVolumeSeconds,
            use24Hour = use24Hour,
            nowEpochMillis = nowEpochMillis,
            systemZone = systemZone,
            onDismiss = { editingAlarm = null },
            onSave = { saved ->
                runDebounced("save_alarm", haptic = haptics::confirm) {
                    onSaveAlarm(saved)
                    editingAlarm = null
                }
            },
            onDelete = if (currentEditor.id > 0L) {
                {
                    runDebounced("delete_alarm:${currentEditor.id}", haptic = haptics::warning) {
                        onDeleteAlarm(currentEditor.id)
                        editingAlarm = null
                    }
                }
            } else {
                null
            },
            onOpenChallengePreview = { mode ->
                if (canRunAction("open_challenge_preview")) challengePreviewMode = mode
            },
            createCalendarEventLabel = rowLabels.createCalendarEvent,
            createNoteLabel = rowLabels.createNote,
            onCreateCalendarEvent = { draft -> runDebounced("cal:editor") { openCalendarEventForAlarm(draft) } },
            onCreateNote = { draft -> runDebounced("note:editor") { openNoteForAlarm(draft) } },
            onShowMessage = onShowMessage
        )
    }

    val activePreviewMode = challengePreviewMode
    if (activePreviewMode != null) {
        AlarmChallengePreviewDialog(
            initialMode = activePreviewMode,
            onDismiss = { challengePreviewMode = null }
        )
    }
}

@Composable
private fun NextAlarmBanner(
    summary: NextAlarmSummary?,
    use24Hour: Boolean,
    locale: Locale,
    systemZone: ZoneId,
    emptyBannerBorder: BorderStroke?,
    onOpenChallengePreview: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= ALARM_LARGE_FONT_SCALE_THRESHOLD
    val formattedTriggerTime = remember(summary?.triggerEpochMillis, use24Hour, locale, systemZone) {
        summary?.let { next ->
            val t = Instant.ofEpochMilli(next.triggerEpochMillis).atZone(systemZone).toLocalTime()
            formatAlarmLocalTime(t.hour, t.minute, use24Hour, locale)
        }
    }
    val remainingBannerText = remember(summary?.hoursRemaining, summary?.minutesRemaining, locale) {
        summary?.let { formatAlarmRingsInBanner(it.hoursRemaining, it.minutesRemaining, locale) }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AlarmSurfaceShape,
        color = if (summary != null) PharosTheme.colors.accentSoft else MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = if (summary == null) emptyBannerBorder else null
    ) {
        val summaryRowContent: @Composable (Modifier) -> Unit = { rowModifier ->
            Row(
                modifier = rowModifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(
                    imageVector = if (summary != null) Icons.Rounded.Alarm else Icons.Rounded.AlarmOff,
                    contentDescription = null,
                    tint = if (summary != null) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (summary != null && formattedTriggerTime != null && remainingBannerText != null) {
                        Text(
                            text = stringResource(R.string.clock_alarms_next_title, formattedTriggerTime),
                            style = PharosTextStyles.tabularNumberBody.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = ALARM_TABULAR_NUMBERS
                            ),
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = remainingBannerText,
                            style = PharosTextStyles.tabularNumberCaption.copy(fontFeatureSettings = ALARM_TABULAR_NUMBERS),
                            color = PharosTheme.colors.accentInk.copy(alpha = 0.88f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.clock_alarms_next_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val testMathButton: @Composable () -> Unit = {
            TextButton(
                onClick = onOpenChallengePreview,
                modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
            ) {
                Icon(Icons.Rounded.Calculate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.clock_alarms_test_math),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLargeFontScale) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                summaryRowContent(Modifier.fillMaxWidth())
                testMathButton()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                summaryRowContent(Modifier.weight(1f))
                testMathButton()
            }
        }
    }
}

@Composable
private fun ExactAlarmNoticeBanner(onAllowClick: () -> Unit, modifier: Modifier = Modifier) {
    val isDark = PharosTheme.colors.isDark
    val warningColor = PharosTheme.colors.warning
    val warningBorder = remember(warningColor) { BorderStroke(AlarmHairlineWidth, warningColor.copy(alpha = 0.45f)) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AlarmSurfaceShape,
        color = warningColor.copy(alpha = if (isDark) 0.16f else 0.10f),
        border = warningBorder,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    tint = warningColor,
                    modifier = Modifier.padding(top = 2.dp).size(20.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.clock_exact_alarm_banner_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.clock_exact_alarm_banner_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Button(
                onClick = onAllowClick,
                shape = AlarmControlShape,
                modifier = Modifier
                    .align(Alignment.End)
                    .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.clock_exact_alarm_banner_action),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmCardRow(
    alarm: AlarmItem,
    isRu: Boolean,
    use24Hour: Boolean,
    locale: Locale,
    nowEpochMillis: Long,
    cardBorder: BorderStroke?,
    skipChipBorder: BorderStroke,
    labels: AlarmRowLabels,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkipNext: () -> Unit,
    onClearSkipNext: () -> Unit,
    onCreateCalendarEvent: () -> Unit,
    onCreateNote: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isLargeFontScale = LocalDensity.current.fontScale >= ALARM_LARGE_FONT_SCALE_THRESHOLD
    val contentAlpha = if (alarm.isEnabled) 1f else DISABLED_ALARM_ALPHA
    val timeText = remember(alarm.hour, alarm.minute, use24Hour, locale) {
        formatAlarmLocalTime(alarm.hour, alarm.minute, use24Hour, locale)
    }
    val repeatSummary = remember(alarm.repeatDaysMask, isRu) { formatRepeatSummary(alarm.repeatDaysMask, isRu) }
    val labelText = alarm.label.trim().ifBlank { labels.untitled }
    val isSkipped = alarm.isEnabled &&
        alarm.skipNextTriggerEpochMillis != null &&
        alarm.skipNextTriggerEpochMillis > nowEpochMillis
    val switchDesc = stringResource(R.string.clock_alarms_toggle_cd, timeText)

    val quickToggleControl: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
                .clip(AlarmControlShape)
                .semantics { contentDescription = switchDesc }
                .toggleable(value = alarm.isEnabled, role = Role.Switch, onValueChange = onToggle),
            contentAlignment = Alignment.Center
        ) {
            Switch(checked = alarm.isEnabled, onCheckedChange = null)
        }
    }

    val overflowActionControl: @Composable () -> Unit = {
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                Icon(Icons.Rounded.MoreVert, contentDescription = labels.moreActionsCd, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                DropdownMenuItem(
                    text = { Text(labels.createCalendarEvent, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onCreateCalendarEvent()
                    }
                )
                DropdownMenuItem(
                    text = { Text(labels.createNote, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Notes, contentDescription = null) },
                    onClick = {
                        menuExpanded = false
                        onCreateNote()
                    }
                )
            }
        }
    }

    val detailsColumn: @Composable (Modifier) -> Unit = { columnModifier ->
        Column(modifier = columnModifier.alpha(contentAlpha), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = timeText,
                style = PharosTextStyles.tabularNumberLarge.copy(
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = ALARM_TABULAR_NUMBERS
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = repeatSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = AlarmSurfaceShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = cardBorder
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AlarmSurfaceShape)
                .clickable(role = Role.Button, onClickLabel = labels.editAction, onClick = onClick)
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            if (isLargeFontScale) {
                detailsColumn(Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.End
                ) {
                    quickToggleControl()
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    overflowActionControl()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    detailsColumn(Modifier.weight(1f))
                    quickToggleControl()
                    overflowActionControl()
                }
            }

            if (alarm.gradualVolumeSeconds > 0 || alarm.dismissMode != DismissMode.NONE || alarm.isEnabled) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    if (alarm.gradualVolumeSeconds > 0) {
                        AlarmMetaBadge(
                            icon = Icons.Rounded.GraphicEq,
                            text = stringResource(R.string.clock_alarms_badge_ramp, alarm.gradualVolumeSeconds)
                        )
                    }
                    if (alarm.dismissMode != DismissMode.NONE) {
                        AlarmMetaBadge(
                            icon = if (alarm.dismissMode == DismissMode.SHAKE) Icons.Rounded.Vibration else Icons.Rounded.Calculate,
                            text = alarmDismissModeLabel(alarm.dismissMode)
                        )
                    }
                    if (isSkipped) {
                        AlarmSkipChip(stringResource(R.string.clock_alarms_skipped_undo), true, skipChipBorder, onClearSkipNext)
                    } else if (alarm.isEnabled) {
                        AlarmSkipChip(stringResource(R.string.clock_alarms_skip_next), false, skipChipBorder, onSkipNext)
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmMetaBadge(icon: ImageVector, text: String) {
    Surface(shape = AlarmChipShape, color = PharosTheme.colors.surfaceSubtle) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AlarmBadgeIconSize))
            Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AlarmSkipChip(label: String, isSkipped: Boolean, outlineBorder: BorderStroke, onClick: () -> Unit) {
    val contentColor = if (isSkipped) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
            .clip(AlarmChipShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = AlarmChipShape,
            color = if (isSkipped) PharosTheme.colors.accentSoft else MaterialTheme.colorScheme.surface,
            border = if (!isSkipped) outlineBorder else null
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.NotificationsPaused, contentDescription = null, tint = contentColor, modifier = Modifier.size(AlarmBadgeIconSize))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (isSkipped) FontWeight.SemiBold else FontWeight.Medium),
                    color = contentColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun resolveCanScheduleExactAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        runCatching { AlarmScheduler.canScheduleExactAlarms(context) }.getOrDefault(false)

private fun openExactAlarmSettings(context: Context, unavailableMessage: String, onShowMessage: (String) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
        data = "package:${context.packageName}".toUri()
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onShowMessage(unavailableMessage)
    } catch (_: SecurityException) {
        onShowMessage(unavailableMessage)
    }
}
