package team.pharos.clock.ui

import android.os.SystemClock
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.clock.R
import team.pharos.clock.core.ActiveTimer
import team.pharos.clock.core.TimerPreset
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
private const val MILLIS_PER_SECOND = 1000L
private const val MAX_HOURS = 99
private const val MAX_MINUTES_OR_SECONDS = 59
private const val MAX_LABEL_LENGTH = 40
private const val MAX_TIME_DIGITS = 2
private const val PROGRESS_ANIM_DURATION_MS = 160
private const val ACTION_COOLDOWN_MS = 500L
private const val TOGGLE_COOLDOWN_MS = 400L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val TABULAR_NUMBERS = "tnum"

private val BUILT_IN_PRESET_SECONDS: List<Long> = listOf(60L, 180L, 300L, 600L, 900L, 1500L)

private val HairlineWidth = 0.5.dp
private val TimerProgressSize = 68.dp
private val TimerProgressSizeLarge = 96.dp
private val TimerProgressStroke = 5.dp
private val SmallIconSize = 18.dp
private val ActionIconSize = 20.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.pill)
private val CardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ActionButtonShape = RoundedCornerShape(PharosCornerRadius.control)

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
    val haptics = rememberPharosHaptics()
    var showCustomDialog by rememberSaveable { mutableStateOf(false) }
    val lastActionAtMs = remember { HashMap<String, Long>() }
    val canRunAction: (String, Long) -> Boolean = remember {
        { actionKey, cooldownMs ->
            val now = SystemClock.elapsedRealtime()
            val last = lastActionAtMs[actionKey]
            if (last == null || now - last >= cooldownMs) {
                lastActionAtMs[actionKey] = now
                true
            } else {
                false
            }
        }
    }
    val uniquePresets = remember(presets) {
        presets.distinctBy { preset ->
            preset.label.trim().lowercase(Locale.ROOT) to preset.durationSeconds.coerceAtLeast(1L)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PharosSpacing.screenHorizontal,
            end = PharosSpacing.screenHorizontal,
            top = PharosSpacing.md,
            bottom = PharosSpacing.xl
        ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        item(
            key = "presets_header",
            contentType = "section_header"
        ) {
            PharosSectionHeader(
                title = stringResource(R.string.clock_timers_presets_title),
                actionLabel = stringResource(R.string.clock_timers_custom_action),
                onAction = {
                    if (canRunAction("open_custom", ACTION_COOLDOWN_MS)) {
                        haptics.tick()
                        showCustomDialog = true
                    }
                }
            )
        }

        item(
            key = "built_in_presets",
            contentType = "built_in_presets"
        ) {
            BuiltInPresetsRow(
                onStartPreset = { label, seconds ->
                    if (canRunAction("builtin:$seconds", ACTION_COOLDOWN_MS)) {
                        onStartTimer(label, seconds)
                    }
                }
            )
        }

        if (uniquePresets.isNotEmpty()) {
            item(
                key = "custom_presets",
                contentType = "custom_presets"
            ) {
                CustomPresetsRow(
                    presets = uniquePresets,
                    onStartPreset = { preset ->
                        if (canRunAction("preset_start:${preset.id}", ACTION_COOLDOWN_MS)) {
                            val label = preset.label.trim().ifBlank {
                                formatCompactDurationFallback(preset.durationSeconds)
                            }
                            onStartTimer(label, preset.durationSeconds.coerceAtLeast(1L))
                        }
                    },
                    onDeletePreset = { presetId ->
                        if (canRunAction("preset_delete:$presetId", ACTION_COOLDOWN_MS)) {
                            onDeletePreset(presetId)
                        }
                    }
                )
            }
        }

        item(
            key = "active_spacer",
            contentType = "spacer"
        ) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
        }

        if (activeTimers.isEmpty()) {
            item(
                key = "empty_state",
                contentType = "empty_state"
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.Timer,
                    title = stringResource(R.string.clock_timers_empty_title),
                    description = stringResource(R.string.clock_timers_empty_desc)
                )
            }
        } else {
            item(
                key = "active_header",
                contentType = "section_header"
            ) {
                PharosSectionHeader(
                    title = stringResource(R.string.clock_timers_active_title)
                )
            }

            items(
                items = activeTimers,
                key = { timer -> timer.id },
                contentType = { "active_timer" }
            ) { timer ->
                ActiveTimerCard(
                    timer = timer,
                    onTogglePause = {
                        if (canRunAction("pause:${timer.id}", TOGGLE_COOLDOWN_MS)) {
                            onTogglePause(timer.id)
                        }
                    },
                    onAddOneMinute = { onAddOneMinute(timer.id) },
                    onResetTimer = {
                        if (canRunAction("reset:${timer.id}", ACTION_COOLDOWN_MS)) {
                            onResetTimer(timer.id)
                        }
                    },
                    onRemoveTimer = {
                        if (canRunAction("remove:${timer.id}", ACTION_COOLDOWN_MS)) {
                            onRemoveTimer(timer.id)
                        }
                    }
                )
            }
        }
    }

    if (showCustomDialog) {
        CustomTimerDialog(
            onDismiss = { showCustomDialog = false },
            onStart = { label, durationSeconds, saveAsPreset ->
                if (canRunAction("custom_start", ACTION_COOLDOWN_MS)) {
                    showCustomDialog = false
                    if (saveAsPreset) {
                        onSavePreset(label, durationSeconds)
                    }
                    onStartTimer(label, durationSeconds)
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BuiltInPresetsRow(
    onStartPreset: (label: String, durationSeconds: Long) -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        BUILT_IN_PRESET_SECONDS.forEach { seconds ->
            val minutes = (seconds / SECONDS_PER_MINUTE).toInt()
            val chipLabel = stringResource(R.string.clock_timers_preset_minutes_short, minutes)
            val startCd = stringResource(R.string.clock_timers_start_preset_cd, chipLabel)

            Surface(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .semantics { contentDescription = startCd }
                    .clickable(role = Role.Button) {
                        onStartPreset(chipLabel, seconds)
                    },
                shape = ChipShape,
                color = PharosTheme.colors.accentSoft,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Box(
                    modifier = Modifier.padding(
                        horizontal = PharosSpacing.md,
                        vertical = PharosSpacing.xs
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = chipLabel,
                        style = PharosTextStyles.tabularNumberBody.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = PharosTheme.colors.accentInk,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomPresetsRow(
    presets: List<TimerPreset>,
    onStartPreset: (TimerPreset) -> Unit,
    onDeletePreset: (Long) -> Unit
) {
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        presets.forEach { preset ->
            key(preset.id) {
                val durationText = formatCompactDuration(preset.durationSeconds)
                val displayTitle = preset.label.trim().ifBlank { durationText }
                val chipText = if (preset.label.isBlank()) {
                    durationText
                } else {
                    stringResource(R.string.clock_timers_saved_preset_format, displayTitle, durationText)
                }
                val startCd = stringResource(R.string.clock_timers_start_preset_cd, chipText)
                val deleteCd = stringResource(R.string.clock_timers_delete_preset_cd, displayTitle)

                Surface(
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                    shape = ChipShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = border,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .heightIn(min = PharosSpacing.minTouchTarget)
                                .semantics { contentDescription = startCd }
                                .clickable(role = Role.Button) { onStartPreset(preset) }
                                .padding(
                                    start = PharosSpacing.md,
                                    end = PharosSpacing.xxs,
                                    top = PharosSpacing.xs,
                                    bottom = PharosSpacing.xs
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = chipText,
                                style = PharosTextStyles.tabularNumberBody.copy(
                                    fontFeatureSettings = TABULAR_NUMBERS
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onDeletePreset(preset.id) },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = deleteCd,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(SmallIconSize)
                            )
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
    onTogglePause: () -> Unit,
    onAddOneMinute: () -> Unit,
    onResetTimer: () -> Unit,
    onRemoveTimer: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val ringSize = if (isLargeFontScale) TimerProgressSizeLarge else TimerProgressSize
    val safeRemaining = timer.remainingMillis.coerceAtLeast(0L)
    val safeTotal = timer.totalMillis.coerceAtLeast(0L)
    val isFinished = safeRemaining == 0L
    val rawProgress = if (safeTotal > 0L) {
        (safeRemaining.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = rawProgress,
        animationSpec = tween(durationMillis = PROGRESS_ANIM_DURATION_MS),
        label = "timer_progress"
    )
    val progressColor = if (isFinished) {
        PharosTheme.colors.danger
    } else {
        MaterialTheme.colorScheme.primary
    }
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }
    val formattedRemaining = remember(safeRemaining) { formatCountdownHms(safeRemaining) }
    val formattedTotal = remember(safeTotal) { formatCountdownHms(safeTotal) }
    val displayLabel = timer.label.trim().ifBlank {
        stringResource(R.string.clock_timers_default_label)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = displayLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (isFinished) {
                    StatusBadge(
                        label = stringResource(R.string.clock_timers_status_finished),
                        containerColor = PharosTheme.colors.danger.copy(alpha = 0.12f),
                        contentColor = PharosTheme.colors.danger
                    )
                } else if (!timer.isRunning) {
                    StatusBadge(
                        label = stringResource(R.string.clock_timers_status_paused),
                        containerColor = PharosTheme.colors.surfaceSubtle,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                Box(
                    modifier = Modifier.size(ringSize),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxSize(),
                        color = progressColor,
                        trackColor = PharosTheme.colors.surfaceSubtle,
                        strokeWidth = TimerProgressStroke,
                        strokeCap = StrokeCap.Round
                    )
                    Text(
                        text = stringResource(
                            R.string.clock_timers_percent_format,
                            (rawProgress * 100f).toInt()
                        ),
                        style = PharosTextStyles.tabularNumberCaption.copy(
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = TABULAR_NUMBERS
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = formattedRemaining,
                        style = PharosTextStyles.tabularNumberLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = TABULAR_NUMBERS
                        ),
                        color = if (isFinished) {
                            PharosTheme.colors.danger
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(
                            R.string.clock_timers_total_label,
                            formattedTotal
                        ),
                        style = PharosTextStyles.tabularNumberCaption.copy(
                            fontFeatureSettings = TABULAR_NUMBERS
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isLargeFontScale) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    if (isFinished) {
                        Button(
                            onClick = onResetTimer,
                            shape = ActionButtonShape,
                            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(SmallIconSize)
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                            Text(
                                text = stringResource(R.string.clock_timers_action_reset),
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = onTogglePause,
                            shape = ActionButtonShape,
                            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (timer.isRunning) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                modifier = Modifier.size(SmallIconSize)
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                            Text(
                                text = if (timer.isRunning) {
                                    stringResource(R.string.clock_timers_action_pause)
                                } else {
                                    stringResource(R.string.clock_timers_action_resume)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        FilledTonalButton(
                            onClick = onAddOneMinute,
                            shape = ActionButtonShape,
                            contentPadding = PaddingValues(horizontal = PharosSpacing.sm),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Text(
                                text = stringResource(R.string.clock_timers_add_one_minute),
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!isFinished) {
                            IconButton(
                                onClick = onResetTimer,
                                modifier = Modifier.size(PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay,
                                    contentDescription = stringResource(R.string.clock_timers_action_reset),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                            }
                        }

                        IconButton(
                            onClick = onRemoveTimer,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.clock_timers_action_delete),
                                tint = PharosTheme.colors.danger,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    FilledTonalButton(
                        onClick = onAddOneMinute,
                        shape = ActionButtonShape,
                        contentPadding = PaddingValues(horizontal = PharosSpacing.sm),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.clock_timers_add_one_minute),
                            style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isFinished) {
                        Button(
                            onClick = onResetTimer,
                            shape = ActionButtonShape,
                            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(SmallIconSize)
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                            Text(
                                text = stringResource(R.string.clock_timers_action_reset),
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = onTogglePause,
                            shape = ActionButtonShape,
                            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = if (timer.isRunning) {
                                    Icons.Rounded.Pause
                                } else {
                                    Icons.Rounded.PlayArrow
                                },
                                contentDescription = null,
                                modifier = Modifier.size(SmallIconSize)
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                            Text(
                                text = if (timer.isRunning) {
                                    stringResource(R.string.clock_timers_action_pause)
                                } else {
                                    stringResource(R.string.clock_timers_action_resume)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        IconButton(
                            onClick = onResetTimer,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = stringResource(R.string.clock_timers_action_reset),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(ActionIconSize)
                            )
                        }
                    }

                    IconButton(
                        onClick = onRemoveTimer,
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.clock_timers_action_delete),
                            tint = PharosTheme.colors.danger,
                            modifier = Modifier.size(ActionIconSize)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        shape = ChipShape,
        color = containerColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
        )
    }
}

@Composable
private fun CustomTimerDialog(
    onDismiss: () -> Unit,
    onStart: (label: String, durationSeconds: Long, saveAsPreset: Boolean) -> Unit
) {
    val haptics = rememberPharosHaptics()
    var labelInput by rememberSaveable { mutableStateOf("") }
    var hoursInput by rememberSaveable { mutableStateOf("00") }
    var minutesInput by rememberSaveable { mutableStateOf("05") }
    var secondsInput by rememberSaveable { mutableStateOf("00") }
    var saveAsPreset by rememberSaveable { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    val hours = hoursInput.toIntOrNull()?.coerceIn(0, MAX_HOURS) ?: 0
    val minutes = minutesInput.toIntOrNull()?.coerceIn(0, MAX_MINUTES_OR_SECONDS) ?: 0
    val seconds = secondsInput.toIntOrNull()?.coerceIn(0, MAX_MINUTES_OR_SECONDS) ?: 0
    val totalSeconds = hours * SECONDS_PER_HOUR + minutes * SECONDS_PER_MINUTE + seconds
    val isValid = totalSeconds > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.clock_timers_custom_dialog_title),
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DurationPartField(
                        value = hoursInput,
                        label = stringResource(R.string.clock_timers_unit_hours),
                        onValueChange = { raw ->
                            hoursInput = sanitizeNumericPart(raw, MAX_HOURS)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = ":",
                        style = PharosTextStyles.tabularNumberBody.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DurationPartField(
                        value = minutesInput,
                        label = stringResource(R.string.clock_timers_unit_minutes),
                        onValueChange = { raw ->
                            minutesInput = sanitizeNumericPart(raw, MAX_MINUTES_OR_SECONDS)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = ":",
                        style = PharosTextStyles.tabularNumberBody.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DurationPartField(
                        value = secondsInput,
                        label = stringResource(R.string.clock_timers_unit_seconds),
                        onValueChange = { raw ->
                            secondsInput = sanitizeNumericPart(raw, MAX_MINUTES_OR_SECONDS)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!isValid) {
                    Text(
                        text = stringResource(R.string.clock_timers_duration_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger
                    )
                }

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { next ->
                        labelInput = next.take(MAX_LABEL_LENGTH)
                    },
                    label = { Text(text = stringResource(R.string.clock_timers_label_hint)) },
                    singleLine = false,
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clickable(role = Role.Checkbox) {
                            haptics.tick()
                            saveAsPreset = !saveAsPreset
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = saveAsPreset,
                        onCheckedChange = { checked ->
                            haptics.tick()
                            saveAsPreset = checked
                        }
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(R.string.clock_timers_save_as_preset),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isValid && !submitted,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                onClick = {
                    if (!submitted) {
                        submitted = true
                        val resolvedLabel = labelInput.trim().ifBlank {
                            formatCompactDurationFallback(totalSeconds)
                        }
                        onStart(resolvedLabel, totalSeconds, saveAsPreset)
                    }
                }
            ) {
                Text(text = stringResource(R.string.clock_timers_action_start))
            }
        },
        dismissButton = {
            TextButton(
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                onClick = onDismiss
            ) {
                Text(text = stringResource(R.string.clock_timers_action_cancel))
            }
        }
    )
}

@Composable
private fun DurationPartField(
    value: String,
    label: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(
                text = label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        textStyle = PharosTextStyles.tabularNumberBody.copy(
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.SemiBold
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

private fun sanitizeNumericPart(raw: String, maxValue: Int): String {
    val digitsOnly = raw.filter(Char::isDigit).take(MAX_TIME_DIGITS)
    if (digitsOnly.isEmpty()) return ""
    val parsed = digitsOnly.toIntOrNull() ?: return ""
    return if (parsed > maxValue) maxValue.toString() else digitsOnly
}

private fun formatCountdownHms(millis: Long): String {
    val safeMillis = millis.coerceAtLeast(0L)
    val totalSeconds = if (safeMillis == 0L) {
        0L
    } else {
        (safeMillis + MILLIS_PER_SECOND - 1L) / MILLIS_PER_SECOND
    }
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
}

@Composable
private fun formatCompactDuration(durationSeconds: Long): String {
    val safe = durationSeconds.coerceAtLeast(0L)
    val hours = safe / SECONDS_PER_HOUR
    val minutes = (safe % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = safe % SECONDS_PER_MINUTE
    return when {
        hours > 0L -> String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        seconds == 0L -> stringResource(
            R.string.clock_timers_preset_minutes_short,
            minutes.toInt()
        )
        else -> String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

private fun formatCompactDurationFallback(durationSeconds: Long): String {
    val safe = durationSeconds.coerceAtLeast(0L)
    val hours = safe / SECONDS_PER_HOUR
    val minutes = (safe % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = safe % SECONDS_PER_MINUTE
    return when {
        hours > 0L -> String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        else -> String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}
