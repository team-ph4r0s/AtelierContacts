package team.pharos.clock.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AlarmOff
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import team.pharos.clock.R
import team.pharos.clock.alarm.AlarmScheduler
import team.pharos.clock.core.ALL_DAYS_MASK
import team.pharos.clock.core.AlarmItem
import team.pharos.clock.core.DismissMode
import team.pharos.clock.core.FRI_BIT
import team.pharos.clock.core.MON_BIT
import team.pharos.clock.core.SAT_BIT
import team.pharos.clock.core.SUN_BIT
import team.pharos.clock.core.THU_BIT
import team.pharos.clock.core.TUE_BIT
import team.pharos.clock.core.WED_BIT
import team.pharos.clock.core.WEEKDAYS_MASK
import team.pharos.clock.core.computeNextTriggerMillis
import team.pharos.clock.core.formatRemainingUntil
import team.pharos.clock.core.formatRepeatSummary
import team.pharos.clock.core.generateMathChallenge
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.PharosInteropRouter

private val SNOOZE_OPTIONS_MINUTES = listOf(5, 10, 15, 20, 30)
private val GRADUAL_VOLUME_OPTIONS_SECONDS = listOf(0, 15, 30, 60)
private val DAY_BITS_ORDER = listOf(
    MON_BIT,
    TUE_BIT,
    WED_BIT,
    THU_BIT,
    FRI_BIT,
    SAT_BIT,
    SUN_BIT
)
private const val DISABLED_ALARM_ALPHA = 0.56f
private const val NEXT_ALARM_REFRESH_MS = 15_000L
private const val ACTION_COOLDOWN_MS = 450L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val TABULAR_NUMBERS = "tnum"
private val LIST_BOTTOM_PADDING = 96.dp
private val BORDER_WIDTH = 0.5.dp
private val BADGE_ICON_SIZE = 14.dp
private val FORMAT_24H_BY_LOCALE = ConcurrentHashMap<Locale, DateTimeFormatter>()
private val FORMAT_12H_BY_LOCALE = ConcurrentHashMap<Locale, DateTimeFormatter>()

private data class NextAlarmSummary(
    val alarm: AlarmItem,
    val triggerEpochMillis: Long,
    val hoursRemaining: Int,
    val minutesRemaining: Int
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
    externalEditorAlarm: AlarmItem? = null,
    onDismissExternalEditor: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val locale = remember(configuration) { Locale.getDefault() }
    val systemZone = remember(configuration) { ZoneId.systemDefault() }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val use24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    val untitledAlarmLabel = stringResource(R.string.clock_alarms_untitled)
    val createCalendarEventLabel = stringResource(R.string.clock_alarms_create_calendar_event)
    val createNoteLabel = stringResource(R.string.clock_alarms_create_note)
    val calendarNotInstalledMessage = stringResource(R.string.clock_alarms_calendar_not_installed)
    val notesNotInstalledMessage = stringResource(R.string.clock_alarms_notes_not_installed)
    val exactAlarmSettingsUnavailableMessage = stringResource(R.string.clock_exact_alarm_settings_unavailable)

    var canScheduleExactAlarms by remember(context) {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                AlarmScheduler.canScheduleExactAlarms(context)
        )
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canScheduleExactAlarms = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    AlarmScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val lastActionAtMs = remember { HashMap<String, Long>() }
    val canRunAction: (String) -> Boolean = remember {
        { actionKey ->
            val now = SystemClock.elapsedRealtime()
            val last = lastActionAtMs[actionKey]
            if (last == null || now - last >= ACTION_COOLDOWN_MS) {
                lastActionAtMs[actionKey] = now
                true
            } else {
                false
            }
        }
    }

    var nowEpochMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowEpochMillis = System.currentTimeMillis()
            delay(NEXT_ALARM_REFRESH_MS)
        }
    }

    var editingAlarm by remember { mutableStateOf<AlarmItem?>(null) }
    var showMathTester by remember { mutableStateOf(false) }

    LaunchedEffect(externalEditorAlarm) {
        if (externalEditorAlarm != null) {
            editingAlarm = externalEditorAlarm
            onDismissExternalEditor()
        }
    }

    val nextAlarm = remember(alarms, nowEpochMillis, systemZone) {
        alarms.asSequence()
            .filter { it.isEnabled }
            .mapNotNull { alarm ->
                val trigger = computeNextTriggerMillis(alarm, nowEpochMillis, systemZone)
                    ?: return@mapNotNull null
                val (hours, minutes) = formatRemainingUntil(trigger, nowEpochMillis)
                NextAlarmSummary(alarm, trigger, hours, minutes)
            }
            .minByOrNull { it.triggerEpochMillis }
    }

    val openCalendarEventForAlarm: (AlarmItem) -> Unit = { alarm ->
        val resolvedLabel = alarm.label.trim().ifEmpty { untitledAlarmLabel }
        val epochDay = alarmTargetEpochDay(alarm, nowEpochMillis, systemZone)
        val opened = PharosInteropRouter.createCalendarEvent(
            context,
            title = resolvedLabel,
            epochDay = epochDay
        )
        if (!opened) {
            onShowMessage(calendarNotInstalledMessage)
        }
    }
    val openNoteForAlarm: (AlarmItem) -> Unit = { alarm ->
        val resolvedLabel = alarm.label.trim().ifEmpty { untitledAlarmLabel }
        val timeText = formatLocalTime(
            LocalTime.of(alarm.hour.coerceIn(0, 23), alarm.minute.coerceIn(0, 59)),
            use24Hour,
            locale
        )
        val repeatSummary = formatRepeatSummary(alarm.repeatDaysMask, isRu)
        val opened = PharosInteropRouter.createNote(
            context,
            title = resolvedLabel,
            body = "$timeText · $repeatSummary",
            tags = "clock"
        )
        if (!opened) {
            onShowMessage(notesNotInstalledMessage)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !canScheduleExactAlarms) {
            ExactAlarmNoticeBanner(
                onAllowClick = {
                    if (canRunAction("exact_alarm_settings")) {
                        haptics.tick()
                        openExactAlarmSettings(
                            context = context,
                            unavailableMessage = exactAlarmSettingsUnavailableMessage,
                            onShowMessage = onShowMessage
                        )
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
                    onAction = {
                        if (canRunAction("create_alarm")) {
                            haptics.tick()
                            onCreateAlarmClick()
                        }
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = LIST_BOTTOM_PADDING
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                item(
                    key = "next_alarm_banner",
                    contentType = "next_alarm_banner"
                ) {
                    NextAlarmBanner(
                        summary = nextAlarm,
                        use24Hour = use24Hour,
                        locale = locale,
                        systemZone = systemZone,
                        onOpenMathTester = {
                            if (canRunAction("open_math_tester")) {
                                haptics.tick()
                                showMathTester = true
                            }
                        }
                    )
                }

                item(
                    key = "alarms_list_surface",
                    contentType = "alarms_list_surface"
                ) {
                    val isDark = PharosTheme.colors.isDark
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(PharosCornerRadius.surface),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        border = if (!isDark) BorderStroke(BORDER_WIDTH, PharosTheme.colors.hairline) else null
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            alarms.forEachIndexed { index, alarm ->
                                val alarmKey = if (alarm.id > 0L) "id:${alarm.id}" else "uid:${alarm.uid}"
                                key(if (alarm.id > 0L) alarm.id else alarm.uid.ifBlank { "idx_$index" }) {
                                    AlarmRow(
                                        alarm = alarm,
                                        isRu = isRu,
                                        use24Hour = use24Hour,
                                        locale = locale,
                                        nowEpochMillis = nowEpochMillis,
                                        onClick = {
                                            if (canRunAction("edit:$alarmKey")) {
                                                haptics.tick()
                                                editingAlarm = alarm
                                            }
                                        },
                                        onToggle = { enabled ->
                                            if (canRunAction("toggle:$alarmKey")) {
                                                haptics.tick()
                                                onToggleAlarm(alarm, enabled)
                                            }
                                        },
                                        onSkipNext = {
                                            if (canRunAction("skip:$alarmKey")) {
                                                haptics.tick()
                                                onSkipNextAlarm(alarm)
                                            }
                                        },
                                        onClearSkipNext = {
                                            if (canRunAction("skip:$alarmKey")) {
                                                haptics.tick()
                                                onClearSkipNext(alarm)
                                            }
                                        },
                                        createCalendarEventLabel = createCalendarEventLabel,
                                        createNoteLabel = createNoteLabel,
                                        onCreateCalendarEvent = {
                                            if (canRunAction("cal:$alarmKey")) {
                                                haptics.tick()
                                                openCalendarEventForAlarm(alarm)
                                            }
                                        },
                                        onCreateNote = {
                                            if (canRunAction("note:$alarmKey")) {
                                                haptics.tick()
                                                openNoteForAlarm(alarm)
                                            }
                                        }
                                    )
                                }
                                if (index < alarms.lastIndex) {
                                    PharosInsetDivider(startIndent = PharosSpacing.md)
                                }
                            }
                        }
                    }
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
            onDismiss = { editingAlarm = null },
            onSave = { saved ->
                if (canRunAction("save_alarm")) {
                    haptics.confirm()
                    onSaveAlarm(saved)
                    editingAlarm = null
                }
            },
            onDelete = if (currentEditor.id > 0L) {
                {
                    if (canRunAction("delete_alarm:${currentEditor.id}")) {
                        haptics.warning()
                        onDeleteAlarm(currentEditor.id)
                        editingAlarm = null
                    }
                }
            } else {
                null
            },
            onOpenMathTester = {
                showMathTester = true
            },
            createCalendarEventLabel = createCalendarEventLabel,
            createNoteLabel = createNoteLabel,
            onCreateCalendarEvent = { draft ->
                if (canRunAction("cal:editor")) {
                    haptics.tick()
                    openCalendarEventForAlarm(draft)
                }
            },
            onCreateNote = { draft ->
                if (canRunAction("note:editor")) {
                    haptics.tick()
                    openNoteForAlarm(draft)
                }
            }
        )
    }

    if (showMathTester) {
        MathChallengeTesterDialog(
            onDismiss = { showMathTester = false }
        )
    }
}

@Composable
private fun NextAlarmBanner(
    summary: NextAlarmSummary?,
    use24Hour: Boolean,
    locale: Locale,
    systemZone: ZoneId,
    onOpenMathTester: () -> Unit
) {
    val isDark = PharosTheme.colors.isDark
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val formattedTriggerTime = remember(summary?.triggerEpochMillis, use24Hour, locale, systemZone) {
        summary?.let { next ->
            val triggerZoned = Instant.ofEpochMilli(next.triggerEpochMillis).atZone(systemZone)
            formatLocalTime(triggerZoned.toLocalTime(), use24Hour, locale)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = if (summary != null) PharosTheme.colors.accentSoft else MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = if (!isDark && summary == null) BorderStroke(BORDER_WIDTH, PharosTheme.colors.hairline) else null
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
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (summary != null && formattedTriggerTime != null) {
                        val remainingLabel = formatRemainingText(
                            hours = summary.hoursRemaining,
                            minutes = summary.minutesRemaining
                        )
                        Text(
                            text = stringResource(R.string.clock_alarms_next_title, formattedTriggerTime),
                            style = PharosTextStyles.tabularNumberBody.copy(
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = TABULAR_NUMBERS
                            ),
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = remainingLabel,
                            style = PharosTextStyles.tabularNumberCaption.copy(
                                fontFeatureSettings = TABULAR_NUMBERS
                            ),
                            color = PharosTheme.colors.accentInk.copy(alpha = 0.85f),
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
                onClick = onOpenMathTester,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Calculate,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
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
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                summaryRowContent(Modifier.fillMaxWidth())
                testMathButton()
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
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
private fun ExactAlarmNoticeBanner(
    onAllowClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = PharosTheme.colors.isDark
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = PharosTheme.colors.warning.copy(alpha = if (isDark) 0.16f else 0.10f),
        border = BorderStroke(BORDER_WIDTH, PharosTheme.colors.warning.copy(alpha = 0.45f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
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
                    tint = PharosTheme.colors.warning,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.clock_exact_alarm_banner_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.clock_exact_alarm_banner_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Button(
                onClick = onAllowClick,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier
                    .align(Alignment.End)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.clock_exact_alarm_banner_action),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmRow(
    alarm: AlarmItem,
    isRu: Boolean,
    use24Hour: Boolean,
    locale: Locale,
    nowEpochMillis: Long,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onSkipNext: () -> Unit,
    onClearSkipNext: () -> Unit,
    createCalendarEventLabel: String,
    createNoteLabel: String,
    onCreateCalendarEvent: () -> Unit,
    onCreateNote: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val contentAlpha = if (alarm.isEnabled) 1f else DISABLED_ALARM_ALPHA
    val timeText = remember(alarm.hour, alarm.minute, use24Hour, locale) {
        formatLocalTime(LocalTime.of(alarm.hour.coerceIn(0, 23), alarm.minute.coerceIn(0, 59)), use24Hour, locale)
    }
    val repeatSummary = remember(alarm.repeatDaysMask, isRu) {
        formatRepeatSummary(alarm.repeatDaysMask, isRu)
    }
    val isSkipped = alarm.isEnabled &&
        alarm.skipNextTriggerEpochMillis != null &&
        alarm.skipNextTriggerEpochMillis > nowEpochMillis
    val switchDesc = stringResource(R.string.clock_alarms_toggle_cd, timeText)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .alpha(contentAlpha),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = timeText,
                    style = PharosTextStyles.tabularNumberLarge.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                val labelText = alarm.label.ifBlank { stringResource(R.string.clock_alarms_untitled) }
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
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

            Switch(
                checked = alarm.isEnabled,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = switchDesc }
            )

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.clock_alarms_more_actions_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    DropdownMenuItem(
                        text = { Text(createCalendarEventLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onCreateCalendarEvent()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(createNoteLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onCreateNote()
                        }
                    )
                }
            }
        }

        val hasBadges = alarm.gradualVolumeSeconds > 0 ||
            alarm.dismissMode != DismissMode.NONE ||
            alarm.isEnabled

        if (hasBadges) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                if (alarm.gradualVolumeSeconds > 0) {
                    AlarmMetaBadge(
                        icon = Icons.Rounded.GraphicEq,
                        text = stringResource(R.string.clock_alarms_badge_ramp, alarm.gradualVolumeSeconds),
                        highlighted = false
                    )
                }
                if (alarm.dismissMode != DismissMode.NONE) {
                    AlarmMetaBadge(
                        icon = if (alarm.dismissMode == DismissMode.SHAKE) {
                            Icons.Rounded.Vibration
                        } else {
                            Icons.Rounded.Calculate
                        },
                        text = dismissModeLabel(alarm.dismissMode),
                        highlighted = false
                    )
                }
                if (isSkipped) {
                    AlarmSkipChip(
                        label = stringResource(R.string.clock_alarms_skipped_undo),
                        isSkipped = true,
                        onClick = onClearSkipNext
                    )
                } else if (alarm.isEnabled) {
                    AlarmSkipChip(
                        label = stringResource(R.string.clock_alarms_skip_next),
                        isSkipped = false,
                        onClick = onSkipNext
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmMetaBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    highlighted: Boolean
) {
    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.chip),
        color = if (highlighted) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlighted) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(BADGE_ICON_SIZE)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlighted) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AlarmSkipChip(
    label: String,
    isSkipped: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.chip),
            color = if (isSkipped) PharosTheme.colors.accentSoft else MaterialTheme.colorScheme.surface,
            border = if (!isSkipped) BorderStroke(BORDER_WIDTH, PharosTheme.colors.hairline) else null
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsPaused,
                    contentDescription = null,
                    tint = if (isSkipped) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(BADGE_ICON_SIZE)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSkipped) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSkipped) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AlarmEditorSheet(
    initialAlarm: AlarmItem,
    defaultSnoozeMinutes: Int,
    defaultGradualVolumeSeconds: Int,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
    onSave: (AlarmItem) -> Unit,
    onDelete: (() -> Unit)?,
    onOpenMathTester: () -> Unit,
    createCalendarEventLabel: String,
    createNoteLabel: String,
    onCreateCalendarEvent: (AlarmItem) -> Unit,
    onCreateNote: (AlarmItem) -> Unit
) {
    val haptics = rememberPharosHaptics()
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val timePickerState = rememberTimePickerState(
        initialHour = initialAlarm.hour.coerceIn(0, 23),
        initialMinute = initialAlarm.minute.coerceIn(0, 59),
        is24Hour = use24Hour
    )
    var label by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(initialAlarm.label) }
    var repeatDaysMask by remember(initialAlarm.id, initialAlarm.uid) { mutableIntStateOf(initialAlarm.repeatDaysMask) }
    var snoozeMinutes by remember(initialAlarm.id, initialAlarm.uid) {
        mutableIntStateOf(
            if (initialAlarm.id > 0L) initialAlarm.snoozeMinutes else defaultSnoozeMinutes
        )
    }
    var gradualVolumeSeconds by remember(initialAlarm.id, initialAlarm.uid) {
        mutableIntStateOf(
            if (initialAlarm.id > 0L) initialAlarm.gradualVolumeSeconds else defaultGradualVolumeSeconds
        )
    }
    var dismissMode by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(initialAlarm.dismissMode) }
    var vibrate by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(initialAlarm.vibrate) }
    var actionCommitted by remember(initialAlarm.id, initialAlarm.uid) { mutableStateOf(false) }

    val dayLabels = listOf(
        stringResource(R.string.clock_day_mon_short),
        stringResource(R.string.clock_day_tue_short),
        stringResource(R.string.clock_day_wed_short),
        stringResource(R.string.clock_day_thu_short),
        stringResource(R.string.clock_day_fri_short),
        stringResource(R.string.clock_day_sat_short),
        stringResource(R.string.clock_day_sun_short)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(bottom = PharosSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(
                        if (initialAlarm.id > 0L) R.string.clock_editor_title_edit
                        else R.string.clock_editor_title_new
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clock_action_close),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                TimePicker(state = timePickerState)
            }

            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.clock_editor_label)) },
                placeholder = { Text(stringResource(R.string.clock_editor_label_placeholder)) },
                singleLine = false,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(PharosCornerRadius.control)
            )

            // Repeat days
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Text(
                    text = stringResource(R.string.clock_editor_repeat),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    DAY_BITS_ORDER.forEachIndexed { index, bit ->
                        val selected = (repeatDaysMask and bit) != 0
                        Box(
                            modifier = Modifier
                                .size(PharosSpacing.minTouchTarget)
                                .clip(CircleShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else PharosTheme.colors.surfaceSubtle
                                )
                                .clickable(role = Role.Checkbox) {
                                    haptics.tick()
                                    repeatDaysMask = repeatDaysMask xor bit
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = dayLabels[index],
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    PresetDayChip(
                        label = stringResource(R.string.clock_editor_repeat_once),
                        selected = repeatDaysMask == 0,
                        onClick = {
                            haptics.tick()
                            repeatDaysMask = 0
                        }
                    )
                    PresetDayChip(
                        label = stringResource(R.string.clock_editor_repeat_weekdays),
                        selected = repeatDaysMask == WEEKDAYS_MASK,
                        onClick = {
                            haptics.tick()
                            repeatDaysMask = WEEKDAYS_MASK
                        }
                    )
                    PresetDayChip(
                        label = stringResource(R.string.clock_editor_repeat_everyday),
                        selected = repeatDaysMask == ALL_DAYS_MASK,
                        onClick = {
                            haptics.tick()
                            repeatDaysMask = ALL_DAYS_MASK
                        }
                    )
                }
            }

            // Snooze minutes
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Text(
                    text = stringResource(R.string.clock_editor_snooze),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    SNOOZE_OPTIONS_MINUTES.forEach { minutes ->
                        FilterChip(
                            selected = snoozeMinutes == minutes,
                            onClick = {
                                haptics.tick()
                                snoozeMinutes = minutes
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.clock_minutes_short, minutes),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = pharosFilterChipColors()
                        )
                    }
                }
            }

            // Gradual volume ramp
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                Text(
                    text = stringResource(R.string.clock_editor_gradual_volume),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    GRADUAL_VOLUME_OPTIONS_SECONDS.forEach { seconds ->
                        val chipLabel = if (seconds == 0) {
                            stringResource(R.string.clock_option_off)
                        } else {
                            stringResource(R.string.clock_seconds_short, seconds)
                        }
                        FilterChip(
                            selected = gradualVolumeSeconds == seconds,
                            onClick = {
                                haptics.tick()
                                gradualVolumeSeconds = seconds
                            },
                            label = {
                                Text(
                                    text = chipLabel,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = pharosFilterChipColors()
                        )
                    }
                }
            }

            // Dismiss challenge
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                val mathTesterAction: @Composable () -> Unit = {
                    TextButton(
                        onClick = {
                            haptics.tick()
                            onOpenMathTester()
                        },
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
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
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        Text(
                            text = stringResource(R.string.clock_editor_dismiss_mode),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        mathTesterAction()
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        Text(
                            text = stringResource(R.string.clock_editor_dismiss_mode),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        mathTesterAction()
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    DismissMode.entries.forEach { mode ->
                        FilterChip(
                            selected = dismissMode == mode,
                            onClick = {
                                haptics.tick()
                                dismissMode = mode
                            },
                            label = {
                                Text(
                                    text = dismissModeLabel(mode),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = pharosFilterChipColors()
                        )
                    }
                }
            }

            // Vibrate toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clickable(role = Role.Switch) {
                        haptics.tick()
                        vibrate = !vibrate
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.clock_editor_vibrate),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = vibrate,
                    onCheckedChange = { enabled ->
                        haptics.tick()
                        vibrate = enabled
                    }
                )
            }

            val buildDraftAlarm: () -> AlarmItem = {
                val isExistingAlarm = initialAlarm.id > 0L
                val scheduleChanged = initialAlarm.hour != timePickerState.hour ||
                    initialAlarm.minute != timePickerState.minute ||
                    initialAlarm.repeatDaysMask != repeatDaysMask
                initialAlarm.copy(
                    uid = initialAlarm.uid.ifBlank { UUID.randomUUID().toString() },
                    hour = timePickerState.hour,
                    minute = timePickerState.minute,
                    label = label.trim(),
                    repeatDaysMask = repeatDaysMask,
                    isEnabled = if (isExistingAlarm) initialAlarm.isEnabled else true,
                    vibrate = vibrate,
                    gradualVolumeSeconds = gradualVolumeSeconds,
                    snoozeMinutes = snoozeMinutes,
                    dismissMode = dismissMode,
                    skipNextTriggerEpochMillis = if (scheduleChanged) null else initialAlarm.skipNextTriggerEpochMillis
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedButton(
                    onClick = { onCreateCalendarEvent(buildDraftAlarm()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                    shape = RoundedCornerShape(PharosCornerRadius.control)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = createCalendarEventLabel,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { onCreateNote(buildDraftAlarm()) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                    shape = RoundedCornerShape(PharosCornerRadius.control)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = createNoteLabel,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            val commitSave: () -> Unit = {
                if (!actionCommitted) {
                    actionCommitted = true
                    onSave(buildDraftAlarm())
                }
            }
            val commitDelete: (() -> Unit)? = if (onDelete != null) {
                {
                    if (!actionCommitted) {
                        actionCommitted = true
                        onDelete()
                    }
                }
            } else {
                null
            }

            if (isLargeFontScale) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Button(
                        onClick = commitSave,
                        enabled = !actionCommitted,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                        shape = RoundedCornerShape(PharosCornerRadius.control)
                    ) {
                        Text(
                            text = stringResource(R.string.clock_action_save),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (commitDelete != null) {
                        OutlinedButton(
                            onClick = commitDelete,
                            enabled = !actionCommitted,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = PharosTheme.colors.danger
                            ),
                            border = BorderStroke(1.dp, PharosTheme.colors.danger.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.clock_action_delete),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    if (commitDelete != null) {
                        OutlinedButton(
                            onClick = commitDelete,
                            enabled = !actionCommitted,
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = PharosTheme.colors.danger
                            ),
                            border = BorderStroke(1.dp, PharosTheme.colors.danger.copy(alpha = 0.5f))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.clock_action_delete),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Button(
                        onClick = commitSave,
                        enabled = !actionCommitted,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                        shape = RoundedCornerShape(PharosCornerRadius.control)
                    ) {
                        Text(
                            text = stringResource(R.string.clock_action_save),
                            textAlign = TextAlign.Center,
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
private fun PresetDayChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = pharosFilterChipColors()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MathChallengeTesterDialog(
    onDismiss: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    var mode by remember { mutableStateOf(DismissMode.MATH_EASY) }
    var seed by remember { mutableLongStateOf(System.nanoTime()) }
    val challenge = remember(mode, seed) {
        generateMathChallenge(mode, seed)
    }
    var answerText by remember(mode, seed) { mutableStateOf("") }
    var feedbackState by remember(mode, seed) { mutableStateOf<MathFeedback>(MathFeedback.NONE) }

    val checkAnswer = {
        val parsed = answerText.trim().toIntOrNull()
        if (parsed != null && parsed == challenge.answer) {
            haptics.confirm()
            feedbackState = MathFeedback.CORRECT
        } else {
            haptics.warning()
            feedbackState = MathFeedback.INCORRECT
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.clock_math_tester_title),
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
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    listOf(
                        DismissMode.MATH_EASY,
                        DismissMode.MATH_MEDIUM,
                        DismissMode.MATH_HARD
                    ).forEach { difficulty ->
                        FilterChip(
                            selected = mode == difficulty,
                            onClick = {
                                haptics.tick()
                                mode = difficulty
                            },
                            label = {
                                Text(
                                    text = dismissModeLabel(difficulty),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = pharosFilterChipColors()
                        )
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    color = PharosTheme.colors.surfaceSubtle
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        Text(
                            text = challenge.prompt,
                            style = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                haptics.tick()
                                seed = System.nanoTime()
                            },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.clock_math_tester_new),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = answerText,
                    onValueChange = { next ->
                        answerText = next.filter { it.isDigit() || it == '-' }
                        if (feedbackState != MathFeedback.NONE) {
                            feedbackState = MathFeedback.NONE
                        }
                    },
                    label = { Text(stringResource(R.string.clock_math_tester_answer_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { checkAnswer() }),
                    isError = feedbackState == MathFeedback.INCORRECT,
                    supportingText = when (feedbackState) {
                        MathFeedback.CORRECT -> {
                            {
                                Text(
                                    text = stringResource(R.string.clock_math_tester_correct),
                                    color = PharosTheme.colors.success
                                )
                            }
                        }
                        MathFeedback.INCORRECT -> {
                            {
                                Text(
                                    text = stringResource(R.string.clock_math_tester_incorrect),
                                    color = PharosTheme.colors.danger
                                )
                            }
                        }
                        MathFeedback.NONE -> null
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = checkAnswer,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = stringResource(R.string.clock_math_tester_check))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = stringResource(R.string.clock_action_close))
            }
        }
    )
}

private enum class MathFeedback {
    NONE,
    CORRECT,
    INCORRECT
}

@Composable
private fun pharosFilterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = PharosTheme.colors.accentSoft,
    selectedLabelColor = PharosTheme.colors.accentInk
)

@Composable
private fun dismissModeLabel(mode: DismissMode): String = when (mode) {
    DismissMode.NONE -> stringResource(R.string.clock_dismiss_none)
    DismissMode.MATH_EASY -> stringResource(R.string.clock_dismiss_math_easy)
    DismissMode.MATH_MEDIUM -> stringResource(R.string.clock_dismiss_math_medium)
    DismissMode.MATH_HARD -> stringResource(R.string.clock_dismiss_math_hard)
    DismissMode.SHAKE -> stringResource(R.string.clock_dismiss_shake)
}

@Composable
private fun formatRemainingText(hours: Int, minutes: Int): String = when {
    hours > 0 && minutes > 0 -> stringResource(R.string.clock_alarms_in_hours_minutes, hours, minutes)
    hours > 0 -> stringResource(R.string.clock_alarms_in_hours, hours)
    minutes > 0 -> stringResource(R.string.clock_alarms_in_minutes, minutes)
    else -> stringResource(R.string.clock_alarms_in_less_than_minute)
}

private fun cachedAlarmFormatter(
    cache: ConcurrentHashMap<Locale, DateTimeFormatter>,
    pattern: String,
    locale: Locale
): DateTimeFormatter {
    cache[locale]?.let { return it }
    val created = DateTimeFormatter.ofPattern(pattern, locale)
    return cache.putIfAbsent(locale, created) ?: created
}

private fun formatLocalTime(
    time: LocalTime,
    use24Hour: Boolean,
    locale: Locale = Locale.getDefault()
): String {
    val formatter = if (use24Hour) {
        cachedAlarmFormatter(FORMAT_24H_BY_LOCALE, "HH:mm", locale)
    } else {
        cachedAlarmFormatter(FORMAT_12H_BY_LOCALE, "h:mm a", locale)
    }
    return formatter.format(time)
}

private fun alarmTargetEpochDay(
    alarm: AlarmItem,
    nowEpochMillis: Long,
    zone: ZoneId
): Long {
    val nextTrigger = computeNextTriggerMillis(
        alarm = alarm.copy(isEnabled = true),
        nowEpochMillis = nowEpochMillis,
        zone = zone
    )
    return if (nextTrigger != null) {
        Instant.ofEpochMilli(nextTrigger).atZone(zone).toLocalDate().toEpochDay()
    } else {
        Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate().toEpochDay()
    }
}

private fun openExactAlarmSettings(
    context: Context,
    unavailableMessage: String,
    onShowMessage: (String) -> Unit
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onShowMessage(unavailableMessage)
    } catch (_: SecurityException) {
        onShowMessage(unavailableMessage)
    }
}
