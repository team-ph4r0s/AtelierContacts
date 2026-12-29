package team.pharos.clock.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import team.pharos.clock.R
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.TimerPreset
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.design.tokens.PharosTypography

private const val TIMER_PROGRESS_TICK_ANIM_MS = 110
private const val TIMER_PROGRESS_SETTLE_ANIM_MS = 180

private val TimerProgressSize = 68.dp
private val TimerProgressSizeLarge = 88.dp
private val TimerProgressStroke = 5.dp
private val TimerSmallIconSize = 18.dp
private val TimerActionIconSize = 20.dp
private val TimerOpenIconSize = 16.dp
private val TimerPrimaryButtonPadding = PaddingValues(horizontal = PharosSpacing.md)
private val TimerCompactButtonPadding = PaddingValues(horizontal = PharosSpacing.sm)
private val TimerListContentPadding = PaddingValues(
    start = PharosSpacing.screenHorizontal,
    end = PharosSpacing.screenHorizontal,
    top = PharosSpacing.md,
    bottom = PharosSpacing.xl
)
private val TimerRunningProgressSpec = tween<Float>(TIMER_PROGRESS_TICK_ANIM_MS, easing = LinearEasing)
private val TimerSettlingProgressSpec = tween<Float>(TIMER_PROGRESS_SETTLE_ANIM_MS)

private val TimerChipTextStyle = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = TIMER_TABULAR_NUMBERS)
private val TimerSavedChipTextStyle = PharosTextStyles.tabularNumberBody.copy(fontFeatureSettings = TIMER_TABULAR_NUMBERS)
private val TimerPercentTextStyle = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = TIMER_TABULAR_NUMBERS)
private val TimerCountdownNormalStyle = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TIMER_TABULAR_NUMBERS)
private val TimerCountdownLargeScaleStyle = PharosTypography.displaySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = TIMER_TABULAR_NUMBERS)
private val TimerTotalTextStyle = PharosTextStyles.tabularNumberCaption.copy(fontFeatureSettings = TIMER_TABULAR_NUMBERS)

@Immutable
private data class ActiveTimerStrings(
    val defaultLabel: String,
    val statusFinished: String,
    val statusPaused: String,
    val actionPause: String,
    val actionResume: String,
    val actionReset: String,
    val actionDelete: String,
    val addOneMinute: String
)

internal fun timerHasActiveCountdown(activeTimers: List<ActiveTimer>): Boolean =
    activeTimers.any { it.remainingMillis > 0L }

internal fun timerShouldShowInlineExactAlarmNotice(
    sdkInt: Int,
    canScheduleExactAlarms: Boolean,
    hasActiveTimer: Boolean,
    chromeNotice: ClockPermissionNotice,
    dismissed: Boolean = false
): Boolean = !dismissed &&
    sdkInt >= TIMER_EXACT_ALARM_MIN_SDK &&
    !canScheduleExactAlarms &&
    hasActiveTimer &&
    chromeNotice != ClockPermissionNotice.EXACT_ALARMS_DISABLED

internal fun timerExactAlarmNoticeBody(locale: Locale = Locale.getDefault()): String =
    if (timerIsRussianLocale(locale)) {
        "Без разрешения на точные сигналы система может задержать срабатывание активного таймера при выключенном экране. Откройте настройки, чтобы таймеры звонили вовремя."
    } else {
        "Without exact alarm access, the system may delay an active timer alert while the screen is off. Open settings so timers ring right on time."
    }

@Composable
fun TimersScreen(
    presets: List<TimerPreset>,
    activeTimers: List<ActiveTimer>,
    onStartTimer: (label: String, durationSeconds: Long) -> Unit,
    onTogglePause: (Long) -> Unit,
    onAddOneMinute: (Long) -> Unit,
    onResetTimer: (Long) -> Unit,
    onRemoveTimer: (Long) -> Unit,
    onSavePreset: (label: String, durationSeconds: Long) -> Unit,
    onDeletePreset: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()

    var showCustomDialog by rememberSaveable { mutableStateOf(false) }
    var hasNotificationPermission by remember(context) { mutableStateOf(hasClockNotificationPermission(context)) }
    var canScheduleExactAlarms by remember(context) { mutableStateOf(hasClockExactAlarmPermission(context)) }
    var exactAlarmNoticeDismissed by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationPermission = hasClockNotificationPermission(context)
                val exactGranted = hasClockExactAlarmPermission(context)
                canScheduleExactAlarms = exactGranted
                if (exactGranted) exactAlarmNoticeDismissed = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val lastActionAtMs = remember { HashMap<String, Long>() }
    val canRunAction: (String, Long) -> Boolean = remember {
        { actionKey, cooldownMs ->
            val now = SystemClock.elapsedRealtime()
            val allowed = timerShouldRunDebouncedAction(lastActionAtMs[actionKey], now, cooldownMs)
            if (allowed) lastActionAtMs[actionKey] = now
            allowed
        }
    }

    val latestStartTimer by rememberUpdatedState(onStartTimer)
    val latestTogglePause by rememberUpdatedState(onTogglePause)
    val latestAddOneMinute by rememberUpdatedState(onAddOneMinute)
    val latestResetTimer by rememberUpdatedState(onResetTimer)
    val latestRemoveTimer by rememberUpdatedState(onRemoveTimer)
    val latestSavePreset by rememberUpdatedState(onSavePreset)
    val latestDeletePreset by rememberUpdatedState(onDeletePreset)

    val openCustomDialog: () -> Unit = remember(haptics) {
        { if (canRunAction("open_custom", TIMER_ACTION_COOLDOWN_MS)) { haptics.tick(); showCustomDialog = true } }
    }
    val debouncedTogglePause: (Long) -> Unit = remember {
        { id -> if (canRunAction("pause:$id", TIMER_TOGGLE_COOLDOWN_MS)) latestTogglePause(id) }
    }
    val debouncedAddOneMinute: (Long) -> Unit = remember {
        { id -> if (canRunAction("add_min:$id", TIMER_ADD_MINUTE_COOLDOWN_MS)) latestAddOneMinute(id) }
    }
    val debouncedResetTimer: (Long) -> Unit = remember {
        { id -> if (canRunAction("reset:$id", TIMER_ACTION_COOLDOWN_MS)) latestResetTimer(id) }
    }
    val debouncedRemoveTimer: (Long) -> Unit = remember {
        { id -> if (canRunAction("remove:$id", TIMER_ACTION_COOLDOWN_MS)) latestRemoveTimer(id) }
    }

    val uniquePresets = remember(presets) { timerDeduplicatePresets(presets) }
    val hasActiveCountdown = remember(activeTimers) { timerHasActiveCountdown(activeTimers) }
    val chromeNotice = resolveClockPermissionNotice(
        activeTab = PharosClockTab.TIMERS,
        clockSubTab = ClockSubTab.ALARMS,
        hasNotificationPermission = hasNotificationPermission,
        canScheduleExactAlarms = canScheduleExactAlarms
    )
    val showInlineExactAlarmNotice = timerShouldShowInlineExactAlarmNotice(
        sdkInt = Build.VERSION.SDK_INT,
        canScheduleExactAlarms = canScheduleExactAlarms,
        hasActiveTimer = hasActiveCountdown,
        chromeNotice = chromeNotice,
        dismissed = exactAlarmNoticeDismissed
    )

    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val dangerColor = PharosTheme.colors.danger
    val cardBorder = remember(isDark, hairlineColor) { if (!isDark) BorderStroke(TimerHairlineWidth, hairlineColor) else null }
    val finishedBadgeBackground = remember(dangerColor) { dangerColor.copy(alpha = 0.12f) }
    val cardStrings = rememberActiveTimerStrings()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = TimerListContentPadding,
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        item(key = "presets_header", contentType = "section_header") {
            PharosSectionHeader(
                title = stringResource(R.string.clock_timers_presets_title),
                actionLabel = stringResource(R.string.clock_timers_custom_action),
                onAction = openCustomDialog
            )
        }
        item(key = "built_in_presets", contentType = "built_in_presets") {
            BuiltInPresetsRow { label, seconds ->
                if (canRunAction("builtin:$seconds", TIMER_ACTION_COOLDOWN_MS)) latestStartTimer(label, seconds)
            }
        }
        if (uniquePresets.isNotEmpty()) {
            item(key = "custom_presets", contentType = "custom_presets") {
                CustomPresetsRow(
                    presets = uniquePresets,
                    cardBorder = cardBorder,
                    onStartPreset = { preset ->
                        if (canRunAction("preset_start:${preset.id}", TIMER_ACTION_COOLDOWN_MS)) {
                            latestStartTimer(
                                timerResolveEffectiveLabel(preset.label, preset.durationSeconds),
                                preset.durationSeconds.coerceAtLeast(1L)
                            )
                        }
                    },
                    onDeletePreset = { presetId ->
                        if (canRunAction("preset_delete:$presetId", TIMER_ACTION_COOLDOWN_MS)) latestDeletePreset(presetId)
                    }
                )
            }
        }
        if (showInlineExactAlarmNotice) {
            item(key = "exact_alarm_notice", contentType = "exact_alarm_notice") {
                ExactAlarmNoticeBanner(
                    locale = locale,
                    onAllowClick = {
                        if (canRunAction("exact_alarm_settings", TIMER_ACTION_COOLDOWN_MS)) {
                            haptics.tick()
                            openTimerExactAlarmSettings(context)
                        }
                    },
                    onDismissClick = { haptics.tick(); exactAlarmNoticeDismissed = true }
                )
            }
        }
        item(key = "active_spacer", contentType = "spacer") { Spacer(modifier = Modifier.height(PharosSpacing.xxs)) }
        if (activeTimers.isEmpty()) {
            item(key = "empty_state", contentType = "empty_state") {
                PharosEmptyState(
                    icon = Icons.Rounded.Timer,
                    title = stringResource(R.string.clock_timers_empty_title),
                    description = stringResource(R.string.clock_timers_empty_desc)
                )
            }
        } else {
            item(key = "active_header", contentType = "section_header") {
                PharosSectionHeader(title = stringResource(R.string.clock_timers_active_title))
            }
            items(items = activeTimers, key = { it.id }, contentType = { "active_timer" }) { timer ->
                ActiveTimerCard(
                    timer = timer,
                    cardBorder = cardBorder,
                    finishedBadgeBackground = finishedBadgeBackground,
                    strings = cardStrings,
                    onTogglePause = debouncedTogglePause,
                    onAddOneMinute = debouncedAddOneMinute,
                    onResetTimer = debouncedResetTimer,
                    onRemoveTimer = debouncedRemoveTimer
                )
            }
        }
    }

    if (showCustomDialog) {
        CustomTimerDialog(
            onDismiss = { showCustomDialog = false },
            onStart = { label, durationSeconds, saveAsPreset ->
                if (canRunAction("custom_start", TIMER_ACTION_COOLDOWN_MS)) {
                    showCustomDialog = false
                    if (saveAsPreset) latestSavePreset(label, durationSeconds)
                    latestStartTimer(label, durationSeconds)
                }
            }
        )
    }
}

@Composable
private fun rememberActiveTimerStrings(): ActiveTimerStrings {
    val defaultLabel = stringResource(R.string.clock_timers_default_label)
    val statusFinished = stringResource(R.string.clock_timers_status_finished)
    val statusPaused = stringResource(R.string.clock_timers_status_paused)
    val actionPause = stringResource(R.string.clock_timers_action_pause)
    val actionResume = stringResource(R.string.clock_timers_action_resume)
    val actionReset = stringResource(R.string.clock_timers_action_reset)
    val actionDelete = stringResource(R.string.clock_timers_action_delete)
    val addOneMinute = stringResource(R.string.clock_timers_add_one_minute)
    return remember(defaultLabel, statusFinished, statusPaused, actionPause, actionResume, actionReset, actionDelete, addOneMinute) {
        ActiveTimerStrings(defaultLabel, statusFinished, statusPaused, actionPause, actionResume, actionReset, actionDelete, addOneMinute)
    }
}

@Composable
private fun ExactAlarmNoticeBanner(
    locale: Locale,
    onAllowClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = PharosTheme.colors.isDark
    val warningColor = PharosTheme.colors.warning
    val isLargeFontScale = LocalDensity.current.fontScale >= TIMER_LARGE_FONT_SCALE_THRESHOLD
    val containerColor = remember(warningColor, isDark) { warningColor.copy(alpha = if (isDark) 0.16f else 0.10f) }
    val border = remember(warningColor) { BorderStroke(TimerHairlineWidth, warningColor.copy(alpha = 0.45f)) }
    val bodyText = remember(locale) { timerExactAlarmNoticeBody(locale) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = TimerCardShape,
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Icon(Icons.Rounded.NotificationsActive, null, tint = warningColor, modifier = Modifier.size(TimerActionIconSize))
                Text(
                    text = stringResource(R.string.clock_exact_alarm_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismissClick, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.clock_action_close), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(bodyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = if (isLargeFontScale) Alignment.Center else Alignment.CenterEnd
            ) {
                Button(
                    onClick = onAllowClick,
                    shape = TimerActionButtonShape,
                    modifier = (if (isLargeFontScale) Modifier.fillMaxWidth() else Modifier)
                        .defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
                ) {
                    Text(stringResource(R.string.clock_exact_alarm_banner_action), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(TimerOpenIconSize))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuiltInPresetsRow(onStartPreset: (label: String, durationSeconds: Long) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        TIMER_BUILT_IN_PRESET_SECONDS.forEach { seconds ->
            val chipLabel = stringResource(R.string.clock_timers_preset_minutes_short, (seconds / TIMER_SECONDS_PER_MINUTE).toInt())
            val startCd = stringResource(R.string.clock_timers_start_preset_cd, chipLabel)
            Surface(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(TimerChipShape)
                    .semantics { contentDescription = startCd }
                    .clickable(role = Role.Button) { onStartPreset(chipLabel, seconds) },
                shape = TimerChipShape,
                color = PharosTheme.colors.accentSoft,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Box(modifier = Modifier.padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs), contentAlignment = Alignment.Center) {
                    Text(chipLabel, style = TimerChipTextStyle, color = PharosTheme.colors.accentInk, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomPresetsRow(
    presets: List<TimerPreset>,
    cardBorder: BorderStroke?,
    onStartPreset: (TimerPreset) -> Unit,
    onDeletePreset: (Long) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        presets.forEach { preset ->
            key(preset.id) {
                val durationText = formatCompactDuration(preset.durationSeconds)
                val displayTitle = preset.label.trim().ifBlank { durationText }
                val chipText = if (preset.label.isBlank()) durationText
                else stringResource(R.string.clock_timers_saved_preset_format, displayTitle, durationText)
                val startCd = stringResource(R.string.clock_timers_start_preset_cd, chipText)
                val deleteCd = stringResource(R.string.clock_timers_delete_preset_cd, displayTitle)
                Surface(
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    shape = TimerChipShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = cardBorder,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .heightIn(min = PharosSpacing.minTouchTarget)
                                .clip(TimerChipShape)
                                .semantics { contentDescription = startCd }
                                .clickable(role = Role.Button) { onStartPreset(preset) }
                                .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(chipText, style = TimerSavedChipTextStyle, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onDeletePreset(preset.id) }, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
                            Icon(Icons.Rounded.Close, deleteCd, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(TimerSmallIconSize))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveTimerCard(
    timer: ActiveTimer,
    cardBorder: BorderStroke?,
    finishedBadgeBackground: Color,
    strings: ActiveTimerStrings,
    onTogglePause: (Long) -> Unit,
    onAddOneMinute: (Long) -> Unit,
    onResetTimer: (Long) -> Unit,
    onRemoveTimer: (Long) -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= TIMER_LARGE_FONT_SCALE_THRESHOLD
    val ringSize = if (isLargeFontScale) TimerProgressSizeLarge else TimerProgressSize
    val safeRemaining = timer.remainingMillis.coerceAtLeast(0L)
    val safeTotal = timer.totalMillis.coerceAtLeast(0L)
    val isFinished = safeRemaining == 0L
    val rawProgress = timerComputeProgress(safeRemaining, safeTotal)
    val percent = timerComputePercent(safeRemaining, safeTotal)

    val animatedProgressState = animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = if (timer.isRunning) TimerRunningProgressSpec else TimerSettlingProgressSpec,
        label = "timer_progress"
    )
    val progressProvider: () -> Float = remember(animatedProgressState) { { animatedProgressState.value } }
    val progressColor = if (isFinished) PharosTheme.colors.danger else MaterialTheme.colorScheme.primary
    val remainingDisplaySeconds = timerCeilingRemainingSeconds(safeRemaining)
    val totalDisplaySeconds = timerCeilingRemainingSeconds(safeTotal)
    val formattedRemaining = remember(remainingDisplaySeconds) { timerFormatCountdownFromSeconds(remainingDisplaySeconds) }
    val formattedTotal = remember(totalDisplaySeconds) { timerFormatCountdownFromSeconds(totalDisplaySeconds) }
    val displayLabel = timer.label.trim().ifBlank { strings.defaultLabel }
    val countdownColor = if (isFinished) PharosTheme.colors.danger else MaterialTheme.colorScheme.onSurface

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = TimerCardShape,
        color = MaterialTheme.colorScheme.surface,
        border = cardBorder,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(displayLabel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (isFinished) {
                    StatusBadge(strings.statusFinished, finishedBadgeBackground, PharosTheme.colors.danger)
                } else if (!timer.isRunning) {
                    StatusBadge(strings.statusPaused, PharosTheme.colors.surfaceSubtle, MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (isLargeFontScale) {
                Column(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md)
                    ) {
                        TimerProgressRing(progressProvider, percent, ringSize, progressColor)
                        TimerTotalLabel(formattedTotal, Modifier.weight(1f))
                    }
                    Text(formattedRemaining, style = TimerCountdownLargeScaleStyle, color = countdownColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md)
                ) {
                    TimerProgressRing(progressProvider, percent, ringSize, progressColor)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(formattedRemaining, style = TimerCountdownNormalStyle, color = countdownColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TimerTotalLabel(formattedTotal)
                    }
                }
            }

            TimerCardActions(
                timerId = timer.id,
                isRunning = timer.isRunning,
                isFinished = isFinished,
                isLargeFontScale = isLargeFontScale,
                strings = strings,
                onTogglePause = onTogglePause,
                onAddOneMinute = onAddOneMinute,
                onResetTimer = onResetTimer,
                onRemoveTimer = onRemoveTimer
            )
        }
    }
}

@Composable
private fun TimerTotalLabel(formattedTotal: String, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.clock_timers_total_label, formattedTotal),
        style = TimerTotalTextStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun TimerProgressRing(progressProvider: () -> Float, percent: Int, ringSize: Dp, progressColor: Color) {
    Box(modifier = Modifier.size(ringSize).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = progressProvider,
            modifier = Modifier.fillMaxSize(),
            color = progressColor,
            trackColor = PharosTheme.colors.surfaceSubtle,
            strokeWidth = TimerProgressStroke,
            strokeCap = StrokeCap.Round
        )
        Text(
            text = stringResource(R.string.clock_timers_percent_format, percent),
            style = TimerPercentTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TimerCardActions(
    timerId: Long,
    isRunning: Boolean,
    isFinished: Boolean,
    isLargeFontScale: Boolean,
    strings: ActiveTimerStrings,
    onTogglePause: (Long) -> Unit,
    onAddOneMinute: (Long) -> Unit,
    onResetTimer: (Long) -> Unit,
    onRemoveTimer: (Long) -> Unit
) {
    val primaryIcon = when {
        isFinished -> Icons.Rounded.Replay
        isRunning -> Icons.Rounded.Pause
        else -> Icons.Rounded.PlayArrow
    }
    val primaryLabel = when {
        isFinished -> strings.actionReset
        isRunning -> strings.actionPause
        else -> strings.actionResume
    }
    val primaryAction: @Composable (Modifier) -> Unit = { buttonModifier ->
        Button(
            onClick = { if (isFinished) onResetTimer(timerId) else onTogglePause(timerId) },
            shape = TimerActionButtonShape,
            contentPadding = TimerPrimaryButtonPadding,
            modifier = buttonModifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
        ) {
            Icon(primaryIcon, null, modifier = Modifier.size(TimerSmallIconSize))
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            Text(primaryLabel, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    val addMinuteAction: @Composable (Modifier) -> Unit = { buttonModifier ->
        FilledTonalButton(
            onClick = { onAddOneMinute(timerId) },
            shape = TimerActionButtonShape,
            contentPadding = TimerCompactButtonPadding,
            modifier = buttonModifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget)
        ) {
            Text(strings.addOneMinute, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
    val resetIconAction: @Composable () -> Unit = {
        IconButton(onClick = { onResetTimer(timerId) }, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
            Icon(Icons.Rounded.Replay, strings.actionReset, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(TimerActionIconSize))
        }
    }
    val deleteIconAction: @Composable () -> Unit = {
        IconButton(onClick = { onRemoveTimer(timerId) }, modifier = Modifier.size(PharosSpacing.minTouchTarget)) {
            Icon(Icons.Outlined.DeleteOutline, strings.actionDelete, tint = PharosTheme.colors.danger, modifier = Modifier.size(TimerActionIconSize))
        }
    }

    if (isLargeFontScale) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            primaryAction(Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                addMinuteAction(Modifier.weight(1f))
                if (!isFinished) resetIconAction()
                deleteIconAction()
            }
        }
    } else {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            addMinuteAction(Modifier)
            primaryAction(Modifier.weight(1f))
            if (!isFinished) resetIconAction()
            deleteIconAction()
        }
    }
}

@Composable
private fun StatusBadge(label: String, containerColor: Color, contentColor: Color) {
    Surface(shape = TimerChipShape, color = containerColor, tonalElevation = 0.dp, shadowElevation = 0.dp) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
        )
    }
}

@Composable
private fun formatCompactDuration(durationSeconds: Long): String {
    val safe = durationSeconds.coerceAtLeast(0L)
    val hours = safe / TIMER_SECONDS_PER_HOUR
    val minutes = ((safe % TIMER_SECONDS_PER_HOUR) / TIMER_SECONDS_PER_MINUTE).toInt()
    val seconds = (safe % TIMER_SECONDS_PER_MINUTE).toInt()
    return when {
        hours > 0L -> timerFormatCompactDurationFallback(safe)
        seconds == 0 -> stringResource(R.string.clock_timers_preset_minutes_short, minutes)
        else -> buildString(5) {
            append(minutes)
            append(':')
            append(('0'.code + seconds / 10).toChar())
            append(('0'.code + seconds % 10).toChar())
        }
    }
}

private fun openTimerExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val packageUri = "package:${context.packageName}".toUri()
    val exactIntent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
    val launched = try {
        context.startActivity(exactIntent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
    if (!launched) {
        runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)) }
    }
}
