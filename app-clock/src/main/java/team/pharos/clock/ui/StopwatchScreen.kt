package team.pharos.clock.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import team.pharos.clock.R
import team.pharos.clock.core.StopwatchLap
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private const val MILLIS_PER_CENTISECOND = 10L
private const val CENTISECONDS_PER_SECOND = 100L
private const val SECONDS_PER_MINUTE = 60L
private const val MINUTES_PER_HOUR = 60L
private const val LAP_COOLDOWN_MS = 250L
private const val RESET_COOLDOWN_MS = 500L
private const val TOGGLE_COOLDOWN_MS = 300L
private const val COPY_COOLDOWN_MS = 500L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val TABULAR_NUMBERS = "tnum"

private data class LapStats(
    val orderedLaps: List<StopwatchLap>,
    val fastestMillis: Long?,
    val slowestMillis: Long?,
    val lastTotalMillis: Long
)

private val HairlineWidth = 0.5.dp
private val ControlPillHeight = 52.dp
private val ControlIconSize = 20.dp
private val CopyIconSize = 20.dp
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val LapsSurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val LapHighlightAlpha = 0.12f
private const val CURRENT_LAP_PLACEHOLDER = "%1\$s"

private val StopwatchReadoutNormalStyle = PharosTextStyles.tabularNumberLarge.copy(
    fontSize = 44.sp,
    lineHeight = 52.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = TABULAR_NUMBERS
)
private val StopwatchReadoutLargeStyle = PharosTextStyles.tabularNumberLarge.copy(
    fontSize = 32.sp,
    lineHeight = 38.sp,
    fontWeight = FontWeight.Bold,
    fontFeatureSettings = TABULAR_NUMBERS
)
private val LapNumberHighlightStyle = PharosTextStyles.tabularNumberBody.copy(
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = TABULAR_NUMBERS
)
private val LapSplitStyle = PharosTextStyles.tabularNumberBody.copy(
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = TABULAR_NUMBERS
)

@Composable
fun StopwatchScreen(
    elapsedMillis: Long,
    isRunning: Boolean,
    laps: List<StopwatchLap>,
    onToggleStartPause: () -> Unit,
    onReset: () -> Unit,
    onLap: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val safeElapsed = elapsedMillis.coerceAtLeast(0L)
    val hasElapsed = safeElapsed > 0L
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
    val lapStats = remember(laps) {
        if (laps.isEmpty()) {
            LapStats(
                orderedLaps = emptyList(),
                fastestMillis = null,
                slowestMillis = null,
                lastTotalMillis = 0L
            )
        } else {
            val ordered = laps.sortedByDescending { lap -> lap.number }
            var minLap = Long.MAX_VALUE
            var maxLap = Long.MIN_VALUE
            var lastTotal = 0L
            for (lap in laps) {
                if (lap.lapMillis < minLap) minLap = lap.lapMillis
                if (lap.lapMillis > maxLap) maxLap = lap.lapMillis
                if (lap.totalMillis > lastTotal) lastTotal = lap.totalMillis
            }
            val hasSpread = laps.size >= 2 && minLap < maxLap
            LapStats(
                orderedLaps = ordered,
                fastestMillis = if (hasSpread) minLap else null,
                slowestMillis = if (hasSpread) maxLap else null,
                lastTotalMillis = lastTotal
            )
        }
    }
    val orderedLaps = lapStats.orderedLaps

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = PharosSpacing.screenHorizontal),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xxl))

        StopwatchReadout(
            elapsedMillis = safeElapsed,
            isLargeFontScale = isLargeFontScale
        )

        if (orderedLaps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            CurrentLapReadout(
                elapsedMillis = safeElapsed,
                lastTotalMillis = lapStats.lastTotalMillis
            )
        } else {
            Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.sm else PharosSpacing.lg))
        }

        Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl))

        StopwatchControls(
            isRunning = isRunning,
            hasElapsed = hasElapsed,
            isLargeFontScale = isLargeFontScale,
            canRunAction = canRunAction,
            onToggleStartPause = onToggleStartPause,
            onReset = onReset,
            onLap = onLap
        )

        if (orderedLaps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl))
            StopwatchLapsSection(
                orderedLaps = orderedLaps,
                fastestMillis = lapStats.fastestMillis,
                slowestMillis = lapStats.slowestMillis,
                canRunAction = canRunAction,
                onCopiedMessage = onCopiedMessage,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }
    }
}

@Composable
private fun StopwatchReadout(
    elapsedMillis: Long,
    isLargeFontScale: Boolean
) {
    val centiseconds = elapsedMillis / MILLIS_PER_CENTISECOND
    val formatted = remember(centiseconds) { formatStopwatchFromCentiseconds(centiseconds) }
    Text(
        text = formatted,
        style = if (isLargeFontScale) StopwatchReadoutLargeStyle else StopwatchReadoutNormalStyle,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer()
    )
}

@Composable
private fun CurrentLapReadout(
    elapsedMillis: Long,
    lastTotalMillis: Long
) {
    val template = stringResource(R.string.clock_stopwatch_current_lap)
    val templateParts = remember(template) {
        val placeholderIndex = template.indexOf(CURRENT_LAP_PLACEHOLDER)
        if (placeholderIndex >= 0) {
            template.substring(0, placeholderIndex) to
                template.substring(placeholderIndex + CURRENT_LAP_PLACEHOLDER.length)
        } else {
            null
        }
    }
    val currentLapCentiseconds = (elapsedMillis - lastTotalMillis).coerceAtLeast(0L) / MILLIS_PER_CENTISECOND
    val formatted = remember(currentLapCentiseconds, template, templateParts) {
        val duration = formatStopwatchFromCentiseconds(currentLapCentiseconds)
        if (templateParts != null) {
            buildString(templateParts.first.length + duration.length + templateParts.second.length) {
                append(templateParts.first)
                append(duration)
                append(templateParts.second)
            }
        } else {
            String.format(Locale.getDefault(), template, duration)
        }
    }
    Text(
        text = formatted,
        style = PharosTextStyles.tabularNumberBody,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer()
    )
}

@Composable
private fun StopwatchControls(
    isRunning: Boolean,
    hasElapsed: Boolean,
    isLargeFontScale: Boolean,
    canRunAction: (String, Long) -> Boolean,
    onToggleStartPause: () -> Unit,
    onReset: () -> Unit,
    onLap: () -> Unit
) {
    if (isLargeFontScale) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            PrimaryActionButton(
                isRunning = isRunning,
                hasElapsed = hasElapsed,
                canRunAction = canRunAction,
                onToggleStartPause = onToggleStartPause,
                modifier = Modifier.fillMaxWidth()
            )
            SecondaryActionButton(
                isRunning = isRunning,
                hasElapsed = hasElapsed,
                canRunAction = canRunAction,
                onReset = onReset,
                onLap = onLap,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SecondaryActionButton(
                isRunning = isRunning,
                hasElapsed = hasElapsed,
                canRunAction = canRunAction,
                onReset = onReset,
                onLap = onLap,
                modifier = Modifier.weight(1f)
            )
            PrimaryActionButton(
                isRunning = isRunning,
                hasElapsed = hasElapsed,
                canRunAction = canRunAction,
                onToggleStartPause = onToggleStartPause,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SecondaryActionButton(
    isRunning: Boolean,
    hasElapsed: Boolean,
    canRunAction: (String, Long) -> Boolean,
    onReset: () -> Unit,
    onLap: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isRunning && hasElapsed) {
        FilledTonalButton(
            onClick = {
                if (canRunAction("reset", RESET_COOLDOWN_MS)) {
                    onReset()
                }
            },
            shape = PillShape,
            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
            modifier = modifier.defaultMinSize(minHeight = ControlPillHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.Replay,
                contentDescription = null,
                modifier = Modifier.size(ControlIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.clock_stopwatch_action_reset),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        FilledTonalButton(
            onClick = {
                if (canRunAction("lap", LAP_COOLDOWN_MS)) {
                    onLap()
                }
            },
            enabled = isRunning,
            shape = PillShape,
            contentPadding = PaddingValues(horizontal = PharosSpacing.md),
            modifier = modifier.defaultMinSize(minHeight = ControlPillHeight)
        ) {
            Icon(
                imageVector = Icons.Rounded.Flag,
                contentDescription = null,
                modifier = Modifier.size(ControlIconSize)
            )
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = stringResource(R.string.clock_stopwatch_action_lap),
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PrimaryActionButton(
    isRunning: Boolean,
    hasElapsed: Boolean,
    canRunAction: (String, Long) -> Boolean,
    onToggleStartPause: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = {
            if (canRunAction("toggle", TOGGLE_COOLDOWN_MS)) {
                onToggleStartPause()
            }
        },
        shape = PillShape,
        contentPadding = PaddingValues(horizontal = PharosSpacing.md),
        modifier = modifier.defaultMinSize(minHeight = ControlPillHeight)
    ) {
        Icon(
            imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(ControlIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = when {
                isRunning -> stringResource(R.string.clock_stopwatch_action_pause)
                hasElapsed -> stringResource(R.string.clock_stopwatch_action_resume)
                else -> stringResource(R.string.clock_stopwatch_action_start)
            },
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StopwatchLapsSection(
    orderedLaps: List<StopwatchLap>,
    fastestMillis: Long?,
    slowestMillis: Long?,
    canRunAction: (String, Long) -> Boolean,
    onCopiedMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val clipboardLabel = stringResource(R.string.clock_stopwatch_clipboard_label)
    val copiedMessage = stringResource(R.string.clock_stopwatch_laps_copied)
    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val border = remember(isDark, hairlineColor) {
        if (!isDark) BorderStroke(HairlineWidth, hairlineColor) else null
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(start = PharosSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.clock_stopwatch_laps_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            IconButton(
                onClick = {
                    if (canRunAction("copy", COPY_COOLDOWN_MS)) {
                        val exported = formatLapsForClipboard(orderedLaps.asReversed())
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText(clipboardLabel, exported))
                        haptics.confirm()
                        onCopiedMessage(copiedMessage)
                    }
                },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(R.string.clock_stopwatch_copy_laps_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(CopyIconSize)
                )
            }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(bottom = PharosSpacing.md),
            shape = LapsSurfaceShape,
            color = MaterialTheme.colorScheme.surface,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                LapsHeaderRow()
                PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                LazyColumn(
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = orderedLaps,
                        key = { _, lap -> lap.number },
                        contentType = { _, _ -> "stopwatch_lap" }
                    ) { index, lap ->
                        val isFastest = fastestMillis != null && lap.lapMillis == fastestMillis
                        val isSlowest = slowestMillis != null && lap.lapMillis == slowestMillis

                        LapRow(
                            lap = lap,
                            isFastest = isFastest,
                            isSlowest = isSlowest
                        )

                        if (index < orderedLaps.lastIndex) {
                            PharosInsetDivider(
                                startIndent = PharosSpacing.md,
                                endIndent = PharosSpacing.md
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LapsHeaderRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = stringResource(R.string.clock_stopwatch_col_lap),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.clock_stopwatch_col_split),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.clock_stopwatch_col_total),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LapRow(
    lap: StopwatchLap,
    isFastest: Boolean,
    isSlowest: Boolean
) {
    val successColor = PharosTheme.colors.success
    val dangerColor = PharosTheme.colors.danger
    val backgroundColor = remember(isFastest, isSlowest, successColor, dangerColor) {
        when {
            isFastest -> successColor.copy(alpha = LapHighlightAlpha)
            isSlowest -> dangerColor.copy(alpha = LapHighlightAlpha)
            else -> Color.Transparent
        }
    }
    val accentColor = when {
        isFastest -> successColor
        isSlowest -> dangerColor
        else -> MaterialTheme.colorScheme.onSurface
    }
    val tagText = when {
        isFastest -> stringResource(R.string.clock_stopwatch_lap_fastest)
        isSlowest -> stringResource(R.string.clock_stopwatch_lap_slowest)
        else -> null
    }

    val splitText = remember(lap.lapMillis) { formatStopwatchCentiseconds(lap.lapMillis) }
    val totalText = remember(lap.totalMillis) { formatStopwatchCentiseconds(lap.totalMillis) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(backgroundColor)
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.clock_stopwatch_lap_number, lap.number),
                style = if (isFastest || isSlowest) LapNumberHighlightStyle else PharosTextStyles.tabularNumberBody,
                color = accentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (tagText != null) {
                Text(
                    text = tagText,
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Text(
            text = splitText,
            style = LapSplitStyle,
            color = accentColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Text(
            text = totalText,
            style = PharosTextStyles.tabularNumberBody,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun formatStopwatchCentiseconds(millis: Long): String =
    formatStopwatchFromCentiseconds(millis.coerceAtLeast(0L) / MILLIS_PER_CENTISECOND)

private fun formatStopwatchFromCentiseconds(totalCentiseconds: Long): String {
    val safeCentiseconds = totalCentiseconds.coerceAtLeast(0L)
    val centiseconds = (safeCentiseconds % CENTISECONDS_PER_SECOND).toInt()
    val totalSeconds = safeCentiseconds / CENTISECONDS_PER_SECOND
    val seconds = (totalSeconds % SECONDS_PER_MINUTE).toInt()
    val totalMinutes = totalSeconds / SECONDS_PER_MINUTE
    val minutes = (totalMinutes % MINUTES_PER_HOUR).toInt()
    val hours = totalMinutes / MINUTES_PER_HOUR
    return buildString(if (hours > 0L) 12 else 8) {
        if (hours > 0L) {
            append(hours)
            append(':')
        }
        appendTwoDigits(minutes)
        append(':')
        appendTwoDigits(seconds)
        append('.')
        appendTwoDigits(centiseconds)
    }
}

private fun StringBuilder.appendTwoDigits(value: Int) {
    if (value < 10) append('0')
    append(value)
}

private fun formatLapsForClipboard(chronologicalLaps: List<StopwatchLap>): String =
    chronologicalLaps.joinToString(separator = "\n") { lap ->
        String.format(
            Locale.ROOT,
            "#%d  %s  (%s)",
            lap.number,
            formatStopwatchCentiseconds(lap.lapMillis),
            formatStopwatchCentiseconds(lap.totalMillis)
        )
    }
