package team.pharos.clock.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
private const val MILLIS_PER_SECOND = 1000L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val HairlineWidth = 0.5.dp
private val ControlPillHeight = 52.dp
private val ControlIconSize = 20.dp
private val CopyIconSize = 20.dp
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val LapsSurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val LapHighlightAlpha = 0.12f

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
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val safeElapsed = elapsedMillis.coerceAtLeast(0L)
    val orderedLaps = remember(laps) {
        laps.sortedByDescending { lap -> lap.number }
    }
    val hasSpread = remember(laps) {
        if (laps.size < 2) {
            false
        } else {
            val minLap = laps.minOf { it.lapMillis }
            val maxLap = laps.maxOf { it.lapMillis }
            minLap < maxLap
        }
    }
    val fastestMillis = remember(laps, hasSpread) {
        if (hasSpread) laps.minOf { it.lapMillis } else null
    }
    val slowestMillis = remember(laps, hasSpread) {
        if (hasSpread) laps.maxOf { it.lapMillis } else null
    }
    val currentLapMillis = remember(safeElapsed, laps) {
        val lastTotal = laps.maxOfOrNull { it.totalMillis } ?: 0L
        (safeElapsed - lastTotal).coerceAtLeast(0L)
    }

    val clipboardLabel = stringResource(R.string.clock_stopwatch_clipboard_label)
    val copiedMessage = stringResource(R.string.clock_stopwatch_laps_copied)

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = PharosSpacing.screenHorizontal),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xxl))

        Text(
            text = formatStopwatchCentiseconds(safeElapsed),
            style = PharosTextStyles.tabularNumberLarge.copy(
                fontSize = if (isLargeFontScale) 32.sp else 44.sp,
                lineHeight = if (isLargeFontScale) 38.sp else 52.sp,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )

        if (laps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            Text(
                text = stringResource(
                    R.string.clock_stopwatch_current_lap,
                    formatStopwatchCentiseconds(currentLapMillis)
                ),
                style = PharosTextStyles.tabularNumberBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.sm else PharosSpacing.lg))
        }

        Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl))

        val secondaryActionButton: @Composable (Modifier) -> Unit = { buttonModifier ->
            if (!isRunning && safeElapsed > 0L) {
                FilledTonalButton(
                    onClick = onReset,
                    shape = PillShape,
                    contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                    modifier = buttonModifier.defaultMinSize(minHeight = ControlPillHeight)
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
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                FilledTonalButton(
                    onClick = onLap,
                    enabled = isRunning,
                    shape = PillShape,
                    contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                    modifier = buttonModifier.defaultMinSize(minHeight = ControlPillHeight)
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
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        val primaryActionButton: @Composable (Modifier) -> Unit = { buttonModifier ->
            Button(
                onClick = onToggleStartPause,
                shape = PillShape,
                contentPadding = PaddingValues(horizontal = PharosSpacing.md),
                modifier = buttonModifier.defaultMinSize(minHeight = ControlPillHeight)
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
                        safeElapsed > 0L -> stringResource(R.string.clock_stopwatch_action_resume)
                        else -> stringResource(R.string.clock_stopwatch_action_start)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLargeFontScale) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                primaryActionButton(Modifier.fillMaxWidth())
                secondaryActionButton(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                secondaryActionButton(Modifier.weight(1f))
                primaryActionButton(Modifier.weight(1f))
            }
        }

        if (orderedLaps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl))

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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() }
                )
                IconButton(
                    onClick = {
                        val exported = formatLapsForClipboard(orderedLaps.asReversed())
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText(clipboardLabel, exported))
                        haptics.confirm()
                        onCopiedMessage(copiedMessage)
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

            val border = if (!PharosTheme.colors.isDark) {
                BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
            } else {
                null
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
                            key = { _, lap -> lap.number }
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.clock_stopwatch_col_split),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(R.string.clock_stopwatch_col_total),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            maxLines = 1,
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
    val backgroundColor = when {
        isFastest -> PharosTheme.colors.success.copy(alpha = LapHighlightAlpha)
        isSlowest -> PharosTheme.colors.danger.copy(alpha = LapHighlightAlpha)
        else -> Color.Transparent
    }
    val accentColor = when {
        isFastest -> PharosTheme.colors.success
        isSlowest -> PharosTheme.colors.danger
        else -> MaterialTheme.colorScheme.onSurface
    }
    val tagText = when {
        isFastest -> stringResource(R.string.clock_stopwatch_lap_fastest)
        isSlowest -> stringResource(R.string.clock_stopwatch_lap_slowest)
        else -> null
    }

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
                style = PharosTextStyles.tabularNumberBody.copy(
                    fontWeight = if (isFastest || isSlowest) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = accentColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (tagText != null) {
                Text(
                    text = tagText,
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Text(
            text = formatStopwatchCentiseconds(lap.lapMillis),
            style = PharosTextStyles.tabularNumberBody.copy(
                fontWeight = FontWeight.Medium
            ),
            color = accentColor,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        Text(
            text = formatStopwatchCentiseconds(lap.totalMillis),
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

private fun formatStopwatchCentiseconds(millis: Long): String {
    val safeMillis = millis.coerceAtLeast(0L)
    val totalCentiseconds = safeMillis / MILLIS_PER_CENTISECOND
    val centiseconds = totalCentiseconds % CENTISECONDS_PER_SECOND
    val totalSeconds = safeMillis / MILLIS_PER_SECOND
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    val totalMinutes = totalSeconds / SECONDS_PER_MINUTE
    val minutes = totalMinutes % MINUTES_PER_HOUR
    val hours = totalMinutes / MINUTES_PER_HOUR
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d.%02d", hours, minutes, seconds, centiseconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d.%02d", minutes, seconds, centiseconds)
    }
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
