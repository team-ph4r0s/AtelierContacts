package team.pharos.calendar.ui

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import team.pharos.calendar.R
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private const val TABULAR_NUMBERS = "tnum"
private const val MONTHS_IN_YEAR = 12
private const val DAYS_IN_WEEK = 7
private const val MAX_WEEK_ROWS = 6
private const val MIN_YEAR = 1
private const val MAX_YEAR = 9999
private const val WIDE_GRID_COLUMNS = 3
private const val NARROW_GRID_COLUMNS = 2

private const val LEVEL_ZERO_ALPHA = 0.55f
private const val LEVEL_ONE_ALPHA = 0.20f
private const val LEVEL_TWO_THREE_ALPHA = 0.48f
private const val LEVEL_FOUR_PLUS_ALPHA = 0.82f
private const val CELL_CORNER_RATIO = 0.22f

private val NarrowGridThreshold = 310.dp
private val MaxContentWidth = 560.dp
private val CardBorderWidth = 0.5.dp
private val GridGap = 8.dp
private val CellGap = 2.dp
private val MinCellCornerRadius = 1.5.dp
private val TodayBorderWidth = 1.5.dp
private val LegendSwatchSize = 11.dp
private val LegendSwatchCorner = 3.dp
private const val ACTION_DEBOUNCE_MS = 450L

private val MonthCardShape = RoundedCornerShape(PharosCornerRadius.control)
private val LegendSwatchShape = RoundedCornerShape(LegendSwatchCorner)

private data class MonthHeatmapData(
    val yearMonth: YearMonth,
    val dayCounts: List<Int>,
    val totalCount: Int
)

@Composable
fun YearHeatmapScreen(
    year: Int,
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>,
    startOnMonday: Boolean,
    onNavigateYear: (Int) -> Unit,
    onSelectMonth: (YearMonth) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val today = remember { LocalDate.now() }
    val currentYearMonth = remember(today) { YearMonth.from(today) }
    val firstDayOfWeek = if (startOnMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
    var lastNavActionMs by remember { mutableLongStateOf(0L) }

    val months = remember(year, occurrencesByDate) {
        buildYearHeatmapData(year, occurrencesByDate)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        YearHeatmapTopBar(
            year = year,
            onNavigateYear = onNavigateYear,
            onBack = {
                val now = SystemClock.elapsedRealtime()
                if (now - lastNavActionMs < ACTION_DEBOUNCE_MS) return@YearHeatmapTopBar
                lastNavActionMs = now
                onBack()
            }
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
            contentAlignment = Alignment.TopCenter
        ) {
            val columns = if (maxWidth < NarrowGridThreshold) {
                NARROW_GRID_COLUMNS
            } else {
                WIDE_GRID_COLUMNS
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = MaxContentWidth),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                YearHeatmapGrid(
                    months = months,
                    columns = columns,
                    firstDayOfWeek = firstDayOfWeek,
                    today = today,
                    currentYearMonth = currentYearMonth,
                    locale = locale,
                    onSelectMonth = { yearMonth ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastNavActionMs < ACTION_DEBOUNCE_MS) return@YearHeatmapGrid
                        lastNavActionMs = now
                        onSelectMonth(yearMonth)
                    }
                )

                HeatmapLegendRow()
            }
        }
    }
}

@Composable
private fun YearHeatmapTopBar(
    year: Int,
    onNavigateYear: (Int) -> Unit,
    onBack: () -> Unit
) {
    PharosTopBar(
        title = year.toString(),
        onBack = onBack,
        backContentDescription = stringResource(R.string.year_heatmap_back),
        showBottomHairline = true,
        titleContent = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                IconButton(
                    onClick = { onNavigateYear(year - 1) },
                    enabled = year > MIN_YEAR,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.year_heatmap_prev_year),
                        tint = if (year > MIN_YEAR) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        }
                    )
                }

                Text(
                    text = year.toString(),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = PharosSpacing.xs)
                        .semantics { heading() }
                )

                IconButton(
                    onClick = { onNavigateYear(year + 1) },
                    enabled = year < MAX_YEAR,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = stringResource(R.string.year_heatmap_next_year),
                        tint = if (year < MAX_YEAR) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        }
                    )
                }
            }
        }
    )
}

@Composable
private fun YearHeatmapGrid(
    months: List<MonthHeatmapData>,
    columns: Int,
    firstDayOfWeek: DayOfWeek,
    today: LocalDate,
    currentYearMonth: YearMonth,
    locale: Locale,
    onSelectMonth: (YearMonth) -> Unit
) {
    val rows = remember(months, columns) { months.chunked(columns) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GridGap)
    ) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(GridGap)
            ) {
                rowItems.forEach { monthData ->
                    MiniMonthCard(
                        data = monthData,
                        firstDayOfWeek = firstDayOfWeek,
                        today = today,
                        isCurrentMonth = monthData.yearMonth == currentYearMonth,
                        locale = locale,
                        onClick = { onSelectMonth(monthData.yearMonth) },
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun MiniMonthCard(
    data: MonthHeatmapData,
    firstDayOfWeek: DayOfWeek,
    today: LocalDate,
    isCurrentMonth: Boolean,
    locale: Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = PharosTheme.colors.isDark
    val accentColor = MaterialTheme.colorScheme.primary
    val emptyColor = PharosTheme.colors.surfaceSubtle.copy(alpha = LEVEL_ZERO_ALPHA)
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val border = if (!isDark) {
        BorderStroke(CardBorderWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    val shortTitle = remember(data.yearMonth.month, locale) {
        formatMonthLabel(data.yearMonth.month, TextStyle.SHORT_STANDALONE, locale)
    }
    val fullTitle = remember(data.yearMonth.month, locale) {
        formatMonthLabel(data.yearMonth.month, TextStyle.FULL_STANDALONE, locale)
    }
    val summary = if (data.totalCount > 0) {
        stringResource(R.string.year_heatmap_month_summary, fullTitle, data.yearMonth.year, data.totalCount)
    } else {
        stringResource(R.string.year_heatmap_month_empty, fullTitle, data.yearMonth.year)
    }

    Surface(
        modifier = modifier
            .clip(MonthCardShape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = summary },
        shape = MonthCardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs + 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = shortTitle,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isCurrentMonth) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isCurrentMonth) accentColor else onSurfaceColor,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (data.totalCount > 0) {
                    Text(
                        text = data.totalCount.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFeatureSettings = TABULAR_NUMBERS
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = PharosSpacing.xxs)
                    )
                }
            }

            MiniMonthGridCanvas(
                data = data,
                firstDayOfWeek = firstDayOfWeek,
                today = today,
                accentColor = accentColor,
                emptyColor = emptyColor,
                strongTodayBorderColor = onSurfaceColor
            )
        }
    }
}

@Composable
private fun MiniMonthGridCanvas(
    data: MonthHeatmapData,
    firstDayOfWeek: DayOfWeek,
    today: LocalDate,
    accentColor: Color,
    emptyColor: Color,
    strongTodayBorderColor: Color
) {
    val leadingEmptyCells = remember(data.yearMonth, firstDayOfWeek) {
        val firstDay = data.yearMonth.atDay(1).dayOfWeek
        (firstDay.value - firstDayOfWeek.value + DAYS_IN_WEEK) % DAYS_IN_WEEK
    }
    val todayDayOfMonth = if (today.year == data.yearMonth.year && today.month == data.yearMonth.month) {
        today.dayOfMonth
    } else {
        -1
    }

    val levelOneColor = remember(accentColor) { accentColor.copy(alpha = LEVEL_ONE_ALPHA) }
    val levelTwoThreeColor = remember(accentColor) { accentColor.copy(alpha = LEVEL_TWO_THREE_ALPHA) }
    val levelFourPlusColor = remember(accentColor) { accentColor.copy(alpha = LEVEL_FOUR_PLUS_ALPHA) }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cellSize = ((maxWidth - CellGap * (DAYS_IN_WEEK - 1)) / DAYS_IN_WEEK)
            .coerceAtLeast(1.dp)
        val gridHeight = cellSize * MAX_WEEK_ROWS + CellGap * (MAX_WEEK_ROWS - 1)

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(gridHeight)
        ) {
            val gapPx = CellGap.toPx()
            val cellSizePx = (size.width - gapPx * (DAYS_IN_WEEK - 1)) / DAYS_IN_WEEK
            val cornerPx = (cellSizePx * CELL_CORNER_RATIO).coerceAtLeast(MinCellCornerRadius.toPx())
            val cornerRadius = CornerRadius(cornerPx, cornerPx)
            val strokePx = TodayBorderWidth.toPx()
            val halfStroke = strokePx / 2f

            for (day in 1..data.dayCounts.size) {
                val index = leadingEmptyCells + (day - 1)
                val col = index % DAYS_IN_WEEK
                val row = index / DAYS_IN_WEEK
                val left = col * (cellSizePx + gapPx)
                val top = row * (cellSizePx + gapPx)
                val count = data.dayCounts[day - 1]
                val cellColor = when {
                    count <= 0 -> emptyColor
                    count == 1 -> levelOneColor
                    count in 2..3 -> levelTwoThreeColor
                    else -> levelFourPlusColor
                }

                drawRoundRect(
                    color = cellColor,
                    topLeft = Offset(left, top),
                    size = Size(cellSizePx, cellSizePx),
                    cornerRadius = cornerRadius
                )

                if (day == todayDayOfMonth && cellSizePx > strokePx) {
                    val borderColor = if (count >= 2) strongTodayBorderColor else accentColor
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(left + halfStroke, top + halfStroke),
                        size = Size(cellSizePx - strokePx, cellSizePx - strokePx),
                        cornerRadius = cornerRadius,
                        style = Stroke(width = strokePx)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapLegendRow() {
    val accentColor = MaterialTheme.colorScheme.primary
    val emptyColor = PharosTheme.colors.surfaceSubtle.copy(alpha = LEVEL_ZERO_ALPHA)
    val legendDescription = stringResource(R.string.year_heatmap_legend_description)

    val label0 = stringResource(R.string.year_heatmap_legend_0)
    val label1 = stringResource(R.string.year_heatmap_legend_1)
    val label23 = stringResource(R.string.year_heatmap_legend_2_3)
    val label4Plus = stringResource(R.string.year_heatmap_legend_4_plus)
    val items = remember(accentColor, emptyColor, label0, label1, label23, label4Plus) {
        listOf(
            emptyColor to label0,
            accentColor.copy(alpha = LEVEL_ONE_ALPHA) to label1,
            accentColor.copy(alpha = LEVEL_TWO_THREE_ALPHA) to label23,
            accentColor.copy(alpha = LEVEL_FOUR_PLUS_ALPHA) to label4Plus
        )
    }

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = PharosSpacing.xxs, bottom = PharosSpacing.sm)
            .semantics(mergeDescendants = true) {
                contentDescription = legendDescription
            },
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        items.forEach { (swatchColor, label) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(LegendSwatchSize)
                        .clip(LegendSwatchShape)
                        .background(swatchColor)
                        .border(
                            width = CardBorderWidth,
                            color = PharosTheme.colors.hairline,
                            shape = LegendSwatchShape
                        )
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun buildYearHeatmapData(
    year: Int,
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>
): List<MonthHeatmapData> = List(MONTHS_IN_YEAR) { index ->
    val yearMonth = YearMonth.of(year, index + 1)
    val days = yearMonth.lengthOfMonth()
    var total = 0
    val counts = List(days) { dayIndex ->
        val count = occurrencesByDate[yearMonth.atDay(dayIndex + 1)]?.size ?: 0
        total += count
        count
    }
    MonthHeatmapData(
        yearMonth = yearMonth,
        dayCounts = counts,
        totalCount = total
    )
}

private fun formatMonthLabel(month: Month, style: TextStyle, locale: Locale): String =
    month.getDisplayName(style, locale).replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
