package team.pharos.clock.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.clock.R
import team.pharos.clock.core.TimerPreset
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

internal const val TIMER_SECONDS_PER_MINUTE = 60L
internal const val TIMER_SECONDS_PER_HOUR = 3600L
internal const val TIMER_MILLIS_PER_SECOND = 1000L
internal const val TIMER_MAX_HOURS = 99
internal const val TIMER_MAX_MINUTES_OR_SECONDS = 59
internal const val TIMER_MAX_LABEL_LENGTH = 40
internal const val TIMER_ACTION_COOLDOWN_MS = 450L
internal const val TIMER_TOGGLE_COOLDOWN_MS = 350L
internal const val TIMER_ADD_MINUTE_COOLDOWN_MS = 220L
internal const val TIMER_EXACT_ALARM_MIN_SDK = 31
internal const val TIMER_LARGE_FONT_SCALE_THRESHOLD = 1.3f
internal const val TIMER_TABULAR_NUMBERS = "tnum"

private const val MAX_TIME_DIGITS = 2
private const val MAX_DIALOG_TOTAL_SECONDS =
    TIMER_MAX_HOURS * TIMER_SECONDS_PER_HOUR +
        TIMER_MAX_MINUTES_OR_SECONDS * TIMER_SECONDS_PER_MINUTE +
        TIMER_MAX_MINUTES_OR_SECONDS

internal val TIMER_BUILT_IN_PRESET_SECONDS: List<Long> = listOf(60L, 180L, 300L, 600L, 900L, 1500L)
internal val TIMER_DIALOG_QUICK_PRESET_SECONDS: List<Long> = listOf(60L, 300L, 600L, 900L, 1800L, 3600L)

internal val TimerHairlineWidth = 0.5.dp
internal val TimerChipShape = RoundedCornerShape(PharosCornerRadius.pill)
internal val TimerCardShape = RoundedCornerShape(PharosCornerRadius.surface)
internal val TimerActionButtonShape = RoundedCornerShape(PharosCornerRadius.control)

private val DialogColonStyle = PharosTextStyles.tabularNumberBody.copy(
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = TIMER_TABULAR_NUMBERS
)
private val DurationFieldTextStyle = PharosTextStyles.tabularNumberBody.copy(
    textAlign = TextAlign.Center,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = TIMER_TABULAR_NUMBERS
)
private val QuickChipTextStyle = PharosTextStyles.tabularNumberCaption.copy(
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = TIMER_TABULAR_NUMBERS
)

@Immutable
internal data class TimerDurationParts(
    val hours: String,
    val minutes: String,
    val seconds: String
)

internal enum class TimerDurationValidation {
    VALID,
    ZERO_DURATION
}

internal fun timerIsRussianLocale(locale: Locale = Locale.getDefault()): Boolean =
    locale.language.equals("ru", ignoreCase = true)

internal fun timerShouldRunDebouncedAction(
    lastActionAtMs: Long?,
    nowElapsedMs: Long,
    cooldownMs: Long = TIMER_ACTION_COOLDOWN_MS
): Boolean = lastActionAtMs == null ||
    nowElapsedMs < lastActionAtMs ||
    (nowElapsedMs - lastActionAtMs) >= cooldownMs.coerceAtLeast(0L)

internal fun timerDeduplicatePresets(presets: List<TimerPreset>): List<TimerPreset> =
    presets.distinctBy { preset ->
        preset.label.trim().lowercase(Locale.ROOT) to preset.durationSeconds.coerceAtLeast(1L)
    }

internal fun timerCeilingRemainingSeconds(remainingMillis: Long): Long {
    val safeMillis = remainingMillis.coerceAtLeast(0L)
    return if (safeMillis == 0L) 0L else (safeMillis + TIMER_MILLIS_PER_SECOND - 1L) / TIMER_MILLIS_PER_SECOND
}

internal fun timerComputeProgress(remainingMillis: Long, totalMillis: Long): Float {
    val safeTotal = totalMillis.coerceAtLeast(0L)
    if (safeTotal <= 0L) return 0f
    return (remainingMillis.coerceAtLeast(0L).toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
}

internal fun timerComputePercent(remainingMillis: Long, totalMillis: Long): Int =
    (timerComputeProgress(remainingMillis, totalMillis) * 100f).toInt().coerceIn(0, 100)

internal fun timerFormatCountdownFromSeconds(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / TIMER_SECONDS_PER_HOUR
    val minutes = ((safe % TIMER_SECONDS_PER_HOUR) / TIMER_SECONDS_PER_MINUTE).toInt()
    val seconds = (safe % TIMER_SECONDS_PER_MINUTE).toInt()
    return buildString(if (hours >= 100L) 10 else 8) {
        if (hours < 10L) append('0')
        append(hours)
        append(':')
        append(('0'.code + minutes / 10).toChar())
        append(('0'.code + minutes % 10).toChar())
        append(':')
        append(('0'.code + seconds / 10).toChar())
        append(('0'.code + seconds % 10).toChar())
    }
}

internal fun timerFormatCountdownHms(millis: Long): String =
    timerFormatCountdownFromSeconds(timerCeilingRemainingSeconds(millis))

internal fun timerFormatCompactDurationFallback(durationSeconds: Long): String {
    val safe = durationSeconds.coerceAtLeast(0L)
    val hours = safe / TIMER_SECONDS_PER_HOUR
    val minutes = ((safe % TIMER_SECONDS_PER_HOUR) / TIMER_SECONDS_PER_MINUTE).toInt()
    val seconds = (safe % TIMER_SECONDS_PER_MINUTE).toInt()
    return buildString(8) {
        if (hours > 0L) {
            append(hours)
            append(':')
        }
        append(('0'.code + minutes / 10).toChar())
        append(('0'.code + minutes % 10).toChar())
        append(':')
        append(('0'.code + seconds / 10).toChar())
        append(('0'.code + seconds % 10).toChar())
    }
}

internal fun timerSanitizeNumericPart(raw: String, maxValue: Int): String {
    val digitsOnly = raw.filter(Char::isDigit).take(MAX_TIME_DIGITS)
    if (digitsOnly.isEmpty()) return ""
    val parsed = digitsOnly.toIntOrNull() ?: return ""
    val safeMax = maxValue.coerceAtLeast(0)
    return if (parsed > safeMax) safeMax.toString() else digitsOnly
}

internal fun timerSanitizeLabel(raw: String): String =
    buildString(raw.length.coerceAtMost(TIMER_MAX_LABEL_LENGTH)) {
        for (ch in raw) {
            if (length >= TIMER_MAX_LABEL_LENGTH) break
            when {
                ch == '\n' || ch == '\r' || ch == '\t' -> append(' ')
                !ch.isISOControl() -> append(ch)
            }
        }
    }

internal fun timerComputeTotalSeconds(
    hoursInput: String,
    minutesInput: String,
    secondsInput: String
): Long {
    val hours = hoursInput.toIntOrNull()?.coerceIn(0, TIMER_MAX_HOURS) ?: 0
    val minutes = minutesInput.toIntOrNull()?.coerceIn(0, TIMER_MAX_MINUTES_OR_SECONDS) ?: 0
    val seconds = secondsInput.toIntOrNull()?.coerceIn(0, TIMER_MAX_MINUTES_OR_SECONDS) ?: 0
    return hours * TIMER_SECONDS_PER_HOUR + minutes * TIMER_SECONDS_PER_MINUTE + seconds
}

internal fun timerValidateCustomDuration(
    hoursInput: String,
    minutesInput: String,
    secondsInput: String
): TimerDurationValidation = if (timerComputeTotalSeconds(hoursInput, minutesInput, secondsInput) > 0L) {
    TimerDurationValidation.VALID
} else {
    TimerDurationValidation.ZERO_DURATION
}

internal fun timerSplitDurationParts(durationSeconds: Long): TimerDurationParts {
    val clamped = durationSeconds.coerceIn(0L, MAX_DIALOG_TOTAL_SECONDS)
    val hours = (clamped / TIMER_SECONDS_PER_HOUR).toInt()
    val minutes = ((clamped % TIMER_SECONDS_PER_HOUR) / TIMER_SECONDS_PER_MINUTE).toInt()
    val seconds = (clamped % TIMER_SECONDS_PER_MINUTE).toInt()
    return TimerDurationParts(formatTwoDigits(hours), formatTwoDigits(minutes), formatTwoDigits(seconds))
}

internal fun timerResolveEffectiveLabel(rawLabel: String, totalSeconds: Long): String =
    timerSanitizeLabel(rawLabel).trim().ifBlank {
        timerFormatCompactDurationFallback(totalSeconds.coerceAtLeast(1L))
    }

internal fun timerFormatQuickPresetChipLabel(
    durationSeconds: Long,
    locale: Locale = Locale.getDefault()
): String {
    val safe = durationSeconds.coerceAtLeast(1L)
    val hours = safe / TIMER_SECONDS_PER_HOUR
    val minutes = ((safe % TIMER_SECONDS_PER_HOUR) / TIMER_SECONDS_PER_MINUTE).toInt()
    val seconds = (safe % TIMER_SECONDS_PER_MINUTE).toInt()
    val isRu = timerIsRussianLocale(locale)
    return when {
        hours > 0L && minutes == 0 && seconds == 0 -> if (isRu) "$hours ч" else "$hours h"
        hours == 0L && seconds == 0 -> if (isRu) "$minutes мин" else "$minutes min"
        else -> timerFormatCompactDurationFallback(safe)
    }
}

private fun formatTwoDigits(value: Int): String {
    val safe = value.coerceIn(0, 99)
    return buildString(2) {
        append(('0'.code + safe / 10).toChar())
        append(('0'.code + safe % 10).toChar())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomTimerDialog(
    onDismiss: () -> Unit,
    onStart: (label: String, durationSeconds: Long, saveAsPreset: Boolean) -> Unit
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val isLargeFontScale = LocalDensity.current.fontScale >= TIMER_LARGE_FONT_SCALE_THRESHOLD
    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val unselectedChipBorder = remember(isDark, hairlineColor) {
        if (!isDark) BorderStroke(TimerHairlineWidth, hairlineColor) else null
    }

    var labelInput by rememberSaveable { mutableStateOf("") }
    var hoursInput by rememberSaveable { mutableStateOf("00") }
    var minutesInput by rememberSaveable { mutableStateOf("05") }
    var secondsInput by rememberSaveable { mutableStateOf("00") }
    var saveAsPreset by rememberSaveable { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    val totalSeconds = timerComputeTotalSeconds(hoursInput, minutesInput, secondsInput)
    val isValid = timerValidateCustomDuration(hoursInput, minutesInput, secondsInput) == TimerDurationValidation.VALID
    val hoursLabel = stringResource(R.string.clock_timers_unit_hours)
    val minutesLabel = stringResource(R.string.clock_timers_unit_minutes)
    val secondsLabel = stringResource(R.string.clock_timers_unit_seconds)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.clock_timers_custom_dialog_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    TIMER_DIALOG_QUICK_PRESET_SECONDS.forEach { presetSeconds ->
                        key(presetSeconds) {
                            val isSelected = totalSeconds == presetSeconds
                            val chipLabel = remember(presetSeconds, locale) {
                                timerFormatQuickPresetChipLabel(presetSeconds, locale)
                            }
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = PharosSpacing.minTouchTarget)
                                    .clip(TimerChipShape)
                                    .semantics { selected = isSelected }
                                    .clickable(role = Role.Button) {
                                        haptics.tick()
                                        val parts = timerSplitDurationParts(presetSeconds)
                                        hoursInput = parts.hours
                                        minutesInput = parts.minutes
                                        secondsInput = parts.seconds
                                    },
                                shape = TimerChipShape,
                                color = if (isSelected) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle,
                                border = if (isSelected) null else unselectedChipBorder,
                                tonalElevation = 0.dp,
                                shadowElevation = 0.dp
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = chipLabel,
                                        style = QuickChipTextStyle,
                                        color = if (isSelected) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (isLargeFontScale) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        DurationPartField(hoursInput, hoursLabel, { hoursInput = timerSanitizeNumericPart(it, TIMER_MAX_HOURS) }, Modifier.fillMaxWidth())
                        DurationPartField(minutesInput, minutesLabel, { minutesInput = timerSanitizeNumericPart(it, TIMER_MAX_MINUTES_OR_SECONDS) }, Modifier.fillMaxWidth())
                        DurationPartField(secondsInput, secondsLabel, { secondsInput = timerSanitizeNumericPart(it, TIMER_MAX_MINUTES_OR_SECONDS) }, Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DurationPartField(hoursInput, hoursLabel, { hoursInput = timerSanitizeNumericPart(it, TIMER_MAX_HOURS) }, Modifier.weight(1f))
                        Text(":", style = DialogColonStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DurationPartField(minutesInput, minutesLabel, { minutesInput = timerSanitizeNumericPart(it, TIMER_MAX_MINUTES_OR_SECONDS) }, Modifier.weight(1f))
                        Text(":", style = DialogColonStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DurationPartField(secondsInput, secondsLabel, { secondsInput = timerSanitizeNumericPart(it, TIMER_MAX_MINUTES_OR_SECONDS) }, Modifier.weight(1f))
                    }
                }

                if (!isValid) {
                    Text(
                        text = stringResource(R.string.clock_timers_duration_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = timerSanitizeLabel(it) },
                    label = {
                        Text(
                            text = stringResource(R.string.clock_timers_label_hint),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = false,
                    maxLines = 2,
                    shape = TimerActionButtonShape,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clip(TimerActionButtonShape)
                        .toggleable(
                            value = saveAsPreset,
                            role = Role.Checkbox,
                            onValueChange = { checked ->
                                haptics.tick()
                                saveAsPreset = checked
                            }
                        )
                        .padding(horizontal = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = saveAsPreset, onCheckedChange = null)
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(R.string.clock_timers_save_as_preset),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid && !submitted,
                shape = TimerActionButtonShape,
                modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget),
                onClick = {
                    if (!submitted && isValid) {
                        submitted = true
                        onStart(timerResolveEffectiveLabel(labelInput, totalSeconds), totalSeconds, saveAsPreset)
                    }
                }
            ) {
                Text(
                    text = stringResource(R.string.clock_timers_action_start),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                modifier = Modifier.defaultMinSize(PharosSpacing.minTouchTarget, PharosSpacing.minTouchTarget),
                onClick = onDismiss
            ) {
                Text(
                    text = stringResource(R.string.clock_timers_action_cancel),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
        label = { Text(text = label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        singleLine = true,
        textStyle = DurationFieldTextStyle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = TimerActionButtonShape,
        modifier = modifier
    )
}
