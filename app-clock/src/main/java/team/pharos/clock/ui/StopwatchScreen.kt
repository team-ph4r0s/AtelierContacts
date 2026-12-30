package team.pharos.clock.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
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
private const val CENTISECONDS_PER_HOUR = CENTISECONDS_PER_SECOND * SECONDS_PER_MINUTE * MINUTES_PER_HOUR
private const val LAP_COOLDOWN_MS = 250L
private const val RESET_COOLDOWN_MS = 500L
private const val TOGGLE_COOLDOWN_MS = 300L
private const val COPY_COOLDOWN_MS = 500L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val TABULAR_NUMBERS = "tnum"
private const val CURRENT_LAP_PLACEHOLDER = "%1\$s"
private const val STOPWATCH_LAP_CONTENT_TYPE = "stopwatch_lap"
private const val LAP_HIGHLIGHT_ALPHA = 0.10f

private val HairlineWidth = 0.5.dp
private val ControlPillHeight = 52.dp
private val ControlIconSize = 20.dp
private val CopyIconSize = 20.dp
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val LapsSurfaceShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ControlButtonPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs)

private fun stopwatchReadoutStyle(fontSizeSp: Int, lineHeightSp: Int): TextStyle =
    PharosTextStyles.tabularNumberLarge.copy(
        fontSize = fontSizeSp.sp,
        lineHeight = lineHeightSp.sp,
        fontWeight = FontWeight.Bold,
        fontFeatureSettings = TABULAR_NUMBERS
    )

private val StopwatchReadoutNormalStyle = stopwatchReadoutStyle(44, 52)
private val StopwatchReadoutNormalHoursStyle = stopwatchReadoutStyle(36, 44)
private val StopwatchReadoutLargeStyle = stopwatchReadoutStyle(32, 38)
private val StopwatchReadoutLargeHoursStyle = stopwatchReadoutStyle(26, 32)
private val LapNumberHighlightStyle = PharosTextStyles.tabularNumberBody.copy(
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = TABULAR_NUMBERS
)
private val LapSplitStyle = PharosTextStyles.tabularNumberBody.copy(
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = TABULAR_NUMBERS
)

@Immutable
internal data class StopwatchLapRowModel(
    val stableKey: Long,
    val number: Int,
    val lapMillis: Long,
    val totalMillis: Long,
    val splitText: String,
    val totalText: String,
    val isFastest: Boolean,
    val isSlowest: Boolean
)

@Immutable
internal data class StopwatchLapStats(
    val rows: List<StopwatchLapRowModel>,
    val fastestMillis: Long?,
    val slowestMillis: Long?,
    val lastTotalMillis: Long
)

internal fun stopwatchShouldRunDebouncedAction(
    lastTimestampMs: Long?,
    nowElapsedMs: Long,
    cooldownMs: Long
): Boolean {
    if (lastTimestampMs == null || nowElapsedMs < lastTimestampMs) return true
    return (nowElapsedMs - lastTimestampMs) >= cooldownMs.coerceAtLeast(0L)
}

internal fun computeStopwatchCurrentLapMillis(
    elapsedMillis: Long,
    lastLapTotalMillis: Long
): Long = (elapsedMillis.coerceAtLeast(0L) - lastLapTotalMillis.coerceAtLeast(0L)).coerceAtLeast(0L)

internal fun computeStopwatchLapStats(laps: List<StopwatchLap>): StopwatchLapStats {
    if (laps.isEmpty()) {
        return StopwatchLapStats(emptyList(), fastestMillis = null, slowestMillis = null, lastTotalMillis = 0L)
    }

    var alreadyDescending = true
    for (i in 1 until laps.size) {
        if (laps[i - 1].number < laps[i].number) {
            alreadyDescending = false
            break
        }
    }
    val ordered = if (alreadyDescending) laps else laps.sortedByDescending { it.number }

    var minLap = Long.MAX_VALUE
    var maxLap = Long.MIN_VALUE
    var lastTotal = 0L
    for (lap in ordered) {
        val safeLap = lap.lapMillis.coerceAtLeast(0L)
        val safeTotal = lap.totalMillis.coerceAtLeast(0L)
        if (safeLap < minLap) minLap = safeLap
        if (safeLap > maxLap) maxLap = safeLap
        if (safeTotal > lastTotal) lastTotal = safeTotal
    }

    val hasSpread = ordered.size >= 2 && minLap < maxLap
    val fastest = if (hasSpread) minLap else null
    val slowest = if (hasSpread) maxLap else null

    val rows = ArrayList<StopwatchLapRowModel>(ordered.size)
    var previousPositiveNumber = Int.MIN_VALUE
    var nextSyntheticKey = -1L
    for (lap in ordered) {
        val safeLap = lap.lapMillis.coerceAtLeast(0L)
        val safeTotal = lap.totalMillis.coerceAtLeast(0L)
        val stableKey = if (lap.number > 0 && lap.number != previousPositiveNumber) {
            previousPositiveNumber = lap.number
            lap.number.toLong()
        } else {
            nextSyntheticKey--
        }
        rows.add(
            StopwatchLapRowModel(
                stableKey = stableKey,
                number = lap.number,
                lapMillis = safeLap,
                totalMillis = safeTotal,
                splitText = formatStopwatchCentiseconds(safeLap),
                totalText = formatStopwatchCentiseconds(safeTotal),
                isFastest = fastest != null && safeLap == fastest,
                isSlowest = slowest != null && safeLap == slowest
            )
        )
    }

    return StopwatchLapStats(rows, fastest, slowest, lastTotal)
}

internal fun formatStopwatchCentiseconds(millis: Long): String =
    formatStopwatchFromCentiseconds(millis.coerceAtLeast(0L) / MILLIS_PER_CENTISECOND)

internal fun formatStopwatchFromCentiseconds(totalCentiseconds: Long): String {
    val safeCentiseconds = totalCentiseconds.coerceAtLeast(0L)
    val centiseconds = (safeCentiseconds % CENTISECONDS_PER_SECOND).toInt()
    val totalSeconds = safeCentiseconds / CENTISECONDS_PER_SECOND
    val seconds = (totalSeconds % SECONDS_PER_MINUTE).toInt()
    val totalMinutes = totalSeconds / SECONDS_PER_MINUTE
    val minutes = (totalMinutes % MINUTES_PER_HOUR).toInt()
    val hours = totalMinutes / MINUTES_PER_HOUR
    if (hours == 0L) {
        val chars = CharArray(8)
        chars[0] = ('0'.code + minutes / 10).toChar()
        chars[1] = ('0'.code + minutes % 10).toChar()
        chars[2] = ':'
        chars[3] = ('0'.code + seconds / 10).toChar()
        chars[4] = ('0'.code + seconds % 10).toChar()
        chars[5] = '.'
        chars[6] = ('0'.code + centiseconds / 10).toChar()
        chars[7] = ('0'.code + centiseconds % 10).toChar()
        return String(chars)
    }
    return buildString(12) {
        append(hours)
        append(':')
        appendTwoDigits(minutes)
        append(':')
        appendTwoDigits(seconds)
        append('.')
        appendTwoDigits(centiseconds)
    }
}

internal fun splitStopwatchCurrentLapTemplate(template: String): Pair<String, String>? {
    val placeholderIndex = template.indexOf(CURRENT_LAP_PLACEHOLDER)
    return if (placeholderIndex >= 0) {
        template.substring(0, placeholderIndex) to template.substring(placeholderIndex + CURRENT_LAP_PLACEHOLDER.length)
    } else {
        null
    }
}

internal fun formatStopwatchCurrentLapText(
    template: String,
    currentLapCentiseconds: Long,
    locale: Locale = Locale.getDefault()
): String = formatStopwatchCurrentLapFromParts(
    template = template,
    templateParts = splitStopwatchCurrentLapTemplate(template),
    currentLapCentiseconds = currentLapCentiseconds,
    locale = locale
)

internal fun formatStopwatchLapsForClipboard(orderedRows: List<StopwatchLapRowModel>): String {
    if (orderedRows.isEmpty()) return ""
    return buildString(orderedRows.size * 28) {
        for (i in orderedRows.lastIndex downTo 0) {
            val row = orderedRows[i]
            if (isNotEmpty()) append('\n')
            append('#').append(row.number).append("  ").append(row.splitText).append("  (").append(row.totalText).append(')')
        }
    }
}

private fun formatStopwatchCurrentLapFromParts(
    template: String,
    templateParts: Pair<String, String>?,
    currentLapCentiseconds: Long,
    locale: Locale = Locale.getDefault()
): String {
    val duration = formatStopwatchFromCentiseconds(currentLapCentiseconds)
    return if (templateParts != null) {
        buildString(templateParts.first.length + duration.length + templateParts.second.length) {
            append(templateParts.first).append(duration).append(templateParts.second)
        }
    } else {
        String.format(locale, template, duration)
    }
}

private fun StringBuilder.appendTwoDigits(value: Int) {
    if (value < 10) append('0')
    append(value)
}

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
    val lastActionAtMs = remember { HashMap<String, Long>(4) }
    val canRunAction: (String, Long) -> Boolean = remember {
        { actionKey, cooldownMs ->
            val now = SystemClock.elapsedRealtime()
            if (stopwatchShouldRunDebouncedAction(lastActionAtMs[actionKey], now, cooldownMs)) {
                lastActionAtMs[actionKey] = now
                true
            } else {
                false
            }
        }
    }
    val lapStats = remember(laps) { computeStopwatchLapStats(laps) }
    val hasLaps = lapStats.rows.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = PharosSpacing.screenHorizontal),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xxl))

        StopwatchReadout(elapsedMillis = safeElapsed, isLargeFontScale = isLargeFontScale)

        if (hasLaps) {
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            CurrentLapReadout(elapsedMillis = safeElapsed, lastTotalMillis = lapStats.lastTotalMillis)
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

        if (hasLaps) {
            Spacer(modifier = Modifier.height(if (isLargeFontScale) PharosSpacing.md else PharosSpacing.xl))
            StopwatchLapsSection(
                lapStats = lapStats,
                isLargeFontScale = isLargeFontScale,
                canRunAction = canRunAction,
                onCopiedMessage = onCopiedMessage,
                modifier = Modifier.fillMaxWidth().weight(1f)
            )
        }
    }
}

@Composable
private fun StopwatchReadout(elapsedMillis: Long, isLargeFontScale: Boolean) {
    val centiseconds = elapsedMillis / MILLIS_PER_CENTISECOND
    val hasHours = centiseconds >= CENTISECONDS_PER_HOUR
    val formatted = remember(centiseconds) { formatStopwatchFromCentiseconds(centiseconds) }
    val style = when {
        isLargeFontScale && hasHours -> StopwatchReadoutLargeHoursStyle
        isLargeFontScale -> StopwatchReadoutLargeStyle
        hasHours -> StopwatchReadoutNormalHoursStyle
        else -> StopwatchReadoutNormalStyle
    }
    Text(
        text = formatted,
        style = style,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().graphicsLayer()
    )
}

@Composable
private fun CurrentLapReadout(elapsedMillis: Long, lastTotalMillis: Long) {
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    val template = stringResource(R.string.clock_stopwatch_current_lap)
    val templateParts = remember(template) { splitStopwatchCurrentLapTemplate(template) }
    val currentLapCentiseconds =
        computeStopwatchCurrentLapMillis(elapsedMillis, lastTotalMillis) / MILLIS_PER_CENTISECOND
    val formatted = remember(currentLapCentiseconds, template, templateParts, locale) {
        formatStopwatchCurrentLapFromParts(template, templateParts, currentLapCentiseconds, locale)
    }
    Text(
        text = formatted,
        style = PharosTextStyles.tabularNumberBody,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().graphicsLayer()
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
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
            PrimaryActionButton(isRunning, hasElapsed, canRunAction, onToggleStartPause, Modifier.fillMaxWidth())
            SecondaryActionButton(isRunning, hasElapsed, canRunAction, onReset, onLap, Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SecondaryActionButton(isRunning, hasElapsed, canRunAction, onReset, onLap, Modifier.weight(1f))
            PrimaryActionButton(isRunning, hasElapsed, canRunAction, onToggleStartPause, Modifier.weight(1f))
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
    val showReset = !isRunning && hasElapsed
    FilledTonalButton(
        onClick = {
            if (showReset) {
                if (canRunAction("reset", RESET_COOLDOWN_MS)) onReset()
            } else if (canRunAction("lap", LAP_COOLDOWN_MS)) {
                onLap()
            }
        },
        enabled = showReset || isRunning,
        shape = PillShape,
        contentPadding = ControlButtonPadding,
        modifier = modifier.defaultMinSize(PharosSpacing.minTouchTarget, ControlPillHeight)
    ) {
        Icon(
            imageVector = if (showReset) Icons.Rounded.Replay else Icons.Rounded.Flag,
            contentDescription = null,
            modifier = Modifier.size(ControlIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = stringResource(
                if (showReset) R.string.clock_stopwatch_action_reset else R.string.clock_stopwatch_action_lap
            ),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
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
        onClick = { if (canRunAction("toggle", TOGGLE_COOLDOWN_MS)) onToggleStartPause() },
        shape = PillShape,
        contentPadding = ControlButtonPadding,
        modifier = modifier.defaultMinSize(PharosSpacing.minTouchTarget, ControlPillHeight)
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
    lapStats: StopwatchLapStats,
    isLargeFontScale: Boolean,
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
    val orderedRows = lapStats.rows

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
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            IconButton(
                onClick = {
                    if (canRunAction("copy", COPY_COOLDOWN_MS)) {
                        val exported = formatStopwatchLapsForClipboard(orderedRows)
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val copied = clipboard != null && runCatching {
                            clipboard.setPrimaryClip(ClipData.newPlainText(clipboardLabel, exported))
                        }.isSuccess
                        if (copied) {
                            haptics.confirm()
                            onCopiedMessage(copiedMessage)
                        }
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
            modifier = Modifier.fillMaxWidth().weight(1f).padding(bottom = PharosSpacing.md),
            shape = LapsSurfaceShape,
            color = MaterialTheme.colorScheme.surface,
            border = border,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                LapsHeaderRow(isLargeFontScale = isLargeFontScale)
                PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(
                        items = orderedRows,
                        key = { _, row -> row.stableKey },
                        contentType = { _, _ -> STOPWATCH_LAP_CONTENT_TYPE }
                    ) { index, row ->
                        LapRow(row = row, isLargeFontScale = isLargeFontScale)
                        if (index < orderedRows.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LapsHeaderRow(isLargeFontScale: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        if (!isLargeFontScale) {
            LapsHeaderCell(stringResource(R.string.clock_stopwatch_col_lap), alignEnd = false)
        }
        LapsHeaderCell(stringResource(R.string.clock_stopwatch_col_split), alignEnd = !isLargeFontScale)
        LapsHeaderCell(stringResource(R.string.clock_stopwatch_col_total), alignEnd = true)
    }
}

@Composable
private fun RowScope.LapsHeaderCell(text: String, alignEnd: Boolean) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = if (alignEnd) TextAlign.End else TextAlign.Start,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f)
    )
}

@Composable
private fun LapRow(row: StopwatchLapRowModel, isLargeFontScale: Boolean) {
    val successColor = PharosTheme.colors.success
    val dangerColor = PharosTheme.colors.danger
    val backgroundColor = remember(row.isFastest, row.isSlowest, successColor, dangerColor) {
        when {
            row.isFastest -> successColor.copy(alpha = LAP_HIGHLIGHT_ALPHA)
            row.isSlowest -> dangerColor.copy(alpha = LAP_HIGHLIGHT_ALPHA)
            else -> Color.Transparent
        }
    }
    val accentColor = when {
        row.isFastest -> successColor
        row.isSlowest -> dangerColor
        else -> MaterialTheme.colorScheme.onSurface
    }
    val tagText = when {
        row.isFastest -> stringResource(R.string.clock_stopwatch_lap_fastest)
        row.isSlowest -> stringResource(R.string.clock_stopwatch_lap_slowest)
        else -> null
    }
    val lapNumberText = stringResource(R.string.clock_stopwatch_lap_number, row.number)
    val lapNumberStyle = if (row.isFastest || row.isSlowest) LapNumberHighlightStyle else PharosTextStyles.tabularNumberBody
    val rowModifier = Modifier
        .fillMaxWidth()
        .background(backgroundColor)
        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
        .semantics(mergeDescendants = true) {}
        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)

    if (isLargeFontScale) {
        Column(modifier = rowModifier, verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = lapNumberText,
                    style = lapNumberStyle,
                    color = accentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (tagText != null) {
                    Text(
                        text = tagText,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor,
                        textAlign = TextAlign.End,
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
                Text(
                    text = row.splitText,
                    style = LapSplitStyle,
                    color = accentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = row.totalText,
                    style = PharosTextStyles.tabularNumberBody,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    } else {
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = lapNumberText,
                    style = lapNumberStyle,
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
                text = row.splitText,
                style = LapSplitStyle,
                color = accentColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = row.totalText,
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
}
