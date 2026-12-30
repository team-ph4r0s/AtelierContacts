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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle as ComposeTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

internal const val YEAR_HEATMAP_MIN_YEAR = 1
internal const val YEAR_HEATMAP_MAX_YEAR = 9999
internal const val YEAR_HEATMAP_LEVEL_EMPTY = 0
internal const val YEAR_HEATMAP_LEVEL_LOW = 1
internal const val YEAR_HEATMAP_LEVEL_MEDIUM = 2
internal const val YEAR_HEATMAP_LEVEL_HIGH = 3

private const val TABULAR_NUMBERS = "tnum"
private const val MONTHS_IN_YEAR = 12
private const val DAYS_IN_WEEK = 7
private const val MAX_WEEK_ROWS = 6
private const val WIDE_GRID_COLUMNS = 3
private const val NARROW_GRID_COLUMNS = 2
private const val NARROW_GRID_THRESHOLD_DP = 310f
private const val LARGE_FONT_GRID_THRESHOLD_DP = 440f
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val MAX_CONTENT_WIDTH_DP = 560f
private const val GRID_GAP_DP = 8f
private const val CELL_GAP_DP = 2f
private const val MINI_CARD_HORIZONTAL_PADDING_DP = 8f

private const val LEVEL_ZERO_ALPHA = 0.55f
private const val LEVEL_ONE_ALPHA = 0.20f
private const val LEVEL_TWO_THREE_ALPHA = 0.48f
private const val LEVEL_FOUR_PLUS_ALPHA = 0.82f
private const val DISABLED_ICON_ALPHA = 0.38f
private const val CELL_CORNER_RATIO = 0.22f
private const val ACTION_DEBOUNCE_MS = 450L

private val MaxContentWidth = MAX_CONTENT_WIDTH_DP.dp
private val CardBorderWidth = 0.5.dp
private val GridGap = GRID_GAP_DP.dp
private val CellGap = CELL_GAP_DP.dp
private val MiniCardHorizontalPadding = MINI_CARD_HORIZONTAL_PADDING_DP.dp
private val MiniCardVerticalPadding = 10.dp
private val MinCellCornerRadius = 1.5.dp
private val TodayBorderWidth = 1.5.dp
private val LegendSwatchSize = 11.dp
private val LegendSwatchCorner = 3.dp

private val MonthCardShape = RoundedCornerShape(PharosCornerRadius.control)
private val LegendSwatchShape = RoundedCornerShape(LegendSwatchCorner)

@Immutable
internal data class YearMonthHeatmapData(
    val yearMonth: YearMonth,
    val dayLevels: IntArray,
    val totalCount: Int
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is YearMonthHeatmapData) return false
        return yearMonth == other.yearMonth &&
            totalCount == other.totalCount &&
            dayLevels.contentEquals(other.dayLevels)
    }

    override fun hashCode(): Int {
        var result = yearMonth.hashCode()
        result = 31 * result + dayLevels.contentHashCode()
        result = 31 * result + totalCount
        return result
    }
}

@Immutable
private data class YearHeatmapPalette(
    val levelColors: List<Color>,
    val accentColor: Color,
    val strongTodayBorderColor: Color,
    val cardBorder: BorderStroke?,
    val legendBorder: BorderStroke
)

@Immutable
private data class YearHeatmapTextStyles(
    val currentMonthTitle: ComposeTextStyle,
    val normalMonthTitle: ComposeTextStyle,
    val monthCount: ComposeTextStyle,
    val legendLabel: ComposeTextStyle
)

@Immutable
private data class MonthDisplayLabels(
    val shortNames: List<String>,
    val fullNames: List<String>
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
    val safeYear = yearHeatmapClampYear(year)
    val configuration = LocalConfiguration.current
    val fontScale = LocalDensity.current.fontScale
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val today = remember(safeYear) { LocalDate.now() }
    val currentYearMonth = remember(today) { YearMonth.from(today) }
    val firstDayOfWeek = if (startOnMonday) DayOfWeek.MONDAY else DayOfWeek.SUNDAY

    var lastNavActionMs by remember { mutableLongStateOf(-ACTION_DEBOUNCE_MS) }
    val latestOnBack by rememberUpdatedState(onBack)
    val latestOnSelectMonth by rememberUpdatedState(onSelectMonth)
    val debouncedBack = remember {
        {
            val now = SystemClock.elapsedRealtime()
            if (now - lastNavActionMs >= ACTION_DEBOUNCE_MS) {
                lastNavActionMs = now
                latestOnBack()
            }
        }
    }
    val debouncedSelectMonth = remember {
        { yearMonth: YearMonth ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastNavActionMs >= ACTION_DEBOUNCE_MS) {
                lastNavActionMs = now
                latestOnSelectMonth(yearMonth)
            }
        }
    }

    val months = remember(safeYear, occurrencesByDate) {
        buildYearHeatmapData(safeYear, occurrencesByDate)
    }
    val monthLabels = remember(locale) {
        MonthDisplayLabels(
            shortNames = Month.entries.map { month ->
                yearHeatmapFormatMonthLabel(month, TextStyle.SHORT_STANDALONE, locale)
            },
            fullNames = Month.entries.map { month ->
                yearHeatmapFormatMonthLabel(month, TextStyle.FULL_STANDALONE, locale)
            }
        )
    }

    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val surfaceSubtle = PharosTheme.colors.surfaceSubtle
    val accentColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val palette = remember(isDark, hairlineColor, surfaceSubtle, accentColor, onSurfaceColor) {
        val hairlineBorder = BorderStroke(CardBorderWidth, hairlineColor)
        YearHeatmapPalette(
            levelColors = listOf(
                surfaceSubtle.copy(alpha = LEVEL_ZERO_ALPHA),
                accentColor.copy(alpha = LEVEL_ONE_ALPHA),
                accentColor.copy(alpha = LEVEL_TWO_THREE_ALPHA),
                accentColor.copy(alpha = LEVEL_FOUR_PLUS_ALPHA)
            ),
            accentColor = accentColor,
            strongTodayBorderColor = onSurfaceColor,
            cardBorder = if (!isDark) hairlineBorder else null,
            legendBorder = hairlineBorder
        )
    }

    val labelLarge = MaterialTheme.typography.labelLarge
    val labelMedium = MaterialTheme.typography.labelMedium
    val labelSmall = MaterialTheme.typography.labelSmall
    val textStyles = remember(labelLarge, labelMedium, labelSmall) {
        YearHeatmapTextStyles(
            currentMonthTitle = labelLarge.copy(fontWeight = FontWeight.SemiBold),
            normalMonthTitle = labelLarge.copy(fontWeight = FontWeight.Medium),
            monthCount = labelSmall.copy(fontFeatureSettings = TABULAR_NUMBERS),
            legendLabel = labelMedium.copy(fontFeatureSettings = TABULAR_NUMBERS)
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        YearHeatmapTopBar(
            year = safeYear,
            onNavigateYear = onNavigateYear,
            onBack = debouncedBack
        )

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.md),
            contentAlignment = Alignment.TopCenter
        ) {
            val columns = yearHeatmapColumnCount(maxWidth.value, fontScale)
            val gridHeight = yearHeatmapGridHeightDp(maxWidth.value, columns).dp

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = MaxContentWidth),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                YearHeatmapGrid(
                    months = months,
                    monthLabels = monthLabels,
                    columns = columns,
                    gridHeight = gridHeight,
                    firstDayOfWeek = firstDayOfWeek,
                    today = today,
                    currentYearMonth = currentYearMonth,
                    palette = palette,
                    textStyles = textStyles,
                    onSelectMonth = debouncedSelectMonth
                )

                HeatmapLegendRow(
                    palette = palette,
                    labelStyle = textStyles.legendLabel
                )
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
    val titleLarge = MaterialTheme.typography.titleLarge
    val tabularTitleStyle = remember(titleLarge) {
        titleLarge.copy(fontFeatureSettings = TABULAR_NUMBERS)
    }
    val canGoPrev = year > YEAR_HEATMAP_MIN_YEAR
    val canGoNext = year < YEAR_HEATMAP_MAX_YEAR
    val enabledTint = MaterialTheme.colorScheme.onSurface
    val disabledTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_ICON_ALPHA)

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
                    onClick = { onNavigateYear(yearHeatmapClampYear(year - 1)) },
                    enabled = canGoPrev,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.year_heatmap_prev_year),
                        tint = if (canGoPrev) enabledTint else disabledTint
                    )
                }

                Text(
                    text = year.toString(),
                    style = tabularTitleStyle,
                    color = enabledTint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = PharosSpacing.xs)
                        .semantics { heading() }
                )

                IconButton(
                    onClick = { onNavigateYear(yearHeatmapClampYear(year + 1)) },
                    enabled = canGoNext,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.year_heatmap_next_year),
                        tint = if (canGoNext) enabledTint else disabledTint
                    )
                }
            }
        }
    )
}

@Composable
private fun YearHeatmapGrid(
    months: List<YearMonthHeatmapData>,
    monthLabels: MonthDisplayLabels,
    columns: Int,
    gridHeight: Dp,
    firstDayOfWeek: DayOfWeek,
    today: LocalDate,
    currentYearMonth: YearMonth,
    palette: YearHeatmapPalette,
    textStyles: YearHeatmapTextStyles,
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
                    key(monthData.yearMonth) {
                        val monthIndex = monthData.yearMonth.monthValue - 1
                        val isCurrentMonth = monthData.yearMonth == currentYearMonth
                        val todayDayOfMonth = if (isCurrentMonth) today.dayOfMonth else -1
                        val onCardClick = remember(monthData.yearMonth, onSelectMonth) {
                            { onSelectMonth(monthData.yearMonth) }
                        }
                        MiniMonthCard(
                            data = monthData,
                            shortTitle = monthLabels.shortNames[monthIndex],
                            fullTitle = monthLabels.fullNames[monthIndex],
                            firstDayOfWeek = firstDayOfWeek,
                            todayDayOfMonth = todayDayOfMonth,
                            isCurrentMonth = isCurrentMonth,
                            gridHeight = gridHeight,
                            palette = palette,
                            textStyles = textStyles,
                            onClick = onCardClick,
                            modifier = Modifier.weight(1f)
                        )
                    }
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
    data: YearMonthHeatmapData,
    shortTitle: String,
    fullTitle: String,
    firstDayOfWeek: DayOfWeek,
    todayDayOfMonth: Int,
    isCurrentMonth: Boolean,
    gridHeight: Dp,
    palette: YearHeatmapPalette,
    textStyles: YearHeatmapTextStyles,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val summary = if (data.totalCount > 0) {
        pluralStringResource(
            R.plurals.year_heatmap_month_summary,
            data.totalCount,
            fullTitle,
            data.yearMonth.year,
            data.totalCount
        )
    } else {
        stringResource(R.string.year_heatmap_month_empty, fullTitle, data.yearMonth.year)
    }

    Surface(
        modifier = modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .clip(MonthCardShape)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = summary },
        shape = MonthCardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = palette.cardBorder
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MiniCardHorizontalPadding, vertical = MiniCardVerticalPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = shortTitle,
                    style = if (isCurrentMonth) textStyles.currentMonthTitle else textStyles.normalMonthTitle,
                    color = if (isCurrentMonth) palette.accentColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (data.totalCount > 0) {
                    Text(
                        text = data.totalCount.toString(),
                        style = textStyles.monthCount,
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
                todayDayOfMonth = todayDayOfMonth,
                gridHeight = gridHeight,
                palette = palette
            )
        }
    }
}

@Composable
private fun MiniMonthGridCanvas(
    data: YearMonthHeatmapData,
    firstDayOfWeek: DayOfWeek,
    todayDayOfMonth: Int,
    gridHeight: Dp,
    palette: YearHeatmapPalette
) {
    val leadingEmptyCells = remember(data.yearMonth, firstDayOfWeek) {
        yearHeatmapLeadingEmptyCells(data.yearMonth, firstDayOfWeek)
    }
    val density = LocalDensity.current
    val todayStrokePx = with(density) { TodayBorderWidth.toPx() }
    val todayStroke = remember(todayStrokePx) { Stroke(width = todayStrokePx) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(gridHeight)
    ) {
        val gapPx = CellGap.toPx()
        val cellSizePx = minOf(
            (size.width - gapPx * (DAYS_IN_WEEK - 1)) / DAYS_IN_WEEK,
            (size.height - gapPx * (MAX_WEEK_ROWS - 1)) / MAX_WEEK_ROWS
        ).coerceAtLeast(1f)
        val cornerPx = (cellSizePx * CELL_CORNER_RATIO).coerceAtLeast(MinCellCornerRadius.toPx())
        val cornerRadius = CornerRadius(cornerPx, cornerPx)
        val cellRectSize = Size(cellSizePx, cellSizePx)
        val strokePx = todayStroke.width
        val halfStroke = strokePx / 2f
        val todayRectSize = if (cellSizePx > strokePx) {
            Size(cellSizePx - strokePx, cellSizePx - strokePx)
        } else {
            Size.Zero
        }
        val levels = data.dayLevels
        val levelColors = palette.levelColors
        val maxColorIndex = levelColors.lastIndex
        val stepPx = cellSizePx + gapPx

        for (dayIndex in levels.indices) {
            val gridIndex = leadingEmptyCells + dayIndex
            val col = gridIndex % DAYS_IN_WEEK
            val row = gridIndex / DAYS_IN_WEEK
            val left = col * stepPx
            val top = row * stepPx
            val level = levels[dayIndex].coerceIn(0, maxColorIndex)

            drawRoundRect(
                color = levelColors[level],
                topLeft = Offset(left, top),
                size = cellRectSize,
                cornerRadius = cornerRadius
            )

            if (dayIndex + 1 == todayDayOfMonth && cellSizePx > strokePx) {
                val borderColor = if (level >= YEAR_HEATMAP_LEVEL_MEDIUM) {
                    palette.strongTodayBorderColor
                } else {
                    palette.accentColor
                }
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(left + halfStroke, top + halfStroke),
                    size = todayRectSize,
                    cornerRadius = cornerRadius,
                    style = todayStroke
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeatmapLegendRow(
    palette: YearHeatmapPalette,
    labelStyle: ComposeTextStyle
) {
    val legendDescription = stringResource(R.string.year_heatmap_legend_description)
    val label0 = stringResource(R.string.year_heatmap_legend_0)
    val label1 = stringResource(R.string.year_heatmap_legend_1)
    val label23 = stringResource(R.string.year_heatmap_legend_2_3)
    val label4Plus = stringResource(R.string.year_heatmap_legend_4_plus)
    val labels = remember(label0, label1, label23, label4Plus) {
        listOf(label0, label1, label23, label4Plus)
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
        labels.forEachIndexed { index, label ->
            val swatchColor = palette.levelColors[index.coerceIn(0, palette.levelColors.lastIndex)]
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(LegendSwatchSize)
                        .clip(LegendSwatchShape)
                        .background(swatchColor)
                        .border(border = palette.legendBorder, shape = LegendSwatchShape)
                )
                Text(
                    text = label,
                    style = labelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

internal fun yearHeatmapClampYear(year: Int): Int =
    year.coerceIn(YEAR_HEATMAP_MIN_YEAR, YEAR_HEATMAP_MAX_YEAR)

internal fun yearHeatmapIntensityLevel(eventCount: Int): Int = when {
    eventCount <= 0 -> YEAR_HEATMAP_LEVEL_EMPTY
    eventCount == 1 -> YEAR_HEATMAP_LEVEL_LOW
    eventCount in 2..3 -> YEAR_HEATMAP_LEVEL_MEDIUM
    else -> YEAR_HEATMAP_LEVEL_HIGH
}

internal fun yearHeatmapLeadingEmptyCells(
    yearMonth: YearMonth,
    firstDayOfWeek: DayOfWeek
): Int {
    val firstDay = yearMonth.atDay(1).dayOfWeek
    return (firstDay.value - firstDayOfWeek.value + DAYS_IN_WEEK) % DAYS_IN_WEEK
}

internal fun yearHeatmapColumnCount(availableWidthDp: Float, fontScale: Float): Int {
    val safeWidth = if (availableWidthDp.isFinite()) availableWidthDp else NARROW_GRID_THRESHOLD_DP
    val safeFontScale = if (fontScale.isFinite() && fontScale > 0f) fontScale else 1f
    val threshold = if (safeFontScale >= LARGE_FONT_SCALE_THRESHOLD) {
        LARGE_FONT_GRID_THRESHOLD_DP
    } else {
        NARROW_GRID_THRESHOLD_DP
    }
    return if (safeWidth < threshold) NARROW_GRID_COLUMNS else WIDE_GRID_COLUMNS
}

internal fun yearHeatmapGridHeightDp(availableWidthDp: Float, columns: Int): Float {
    val safeColumns = columns.coerceAtLeast(1)
    val safeAvailable = if (availableWidthDp.isFinite()) {
        availableWidthDp.coerceAtLeast(1f)
    } else {
        NARROW_GRID_THRESHOLD_DP
    }
    val contentWidth = minOf(safeAvailable, MAX_CONTENT_WIDTH_DP)
    val cardWidth = ((contentWidth - GRID_GAP_DP * (safeColumns - 1)) / safeColumns).coerceAtLeast(1f)
    val canvasWidth = (cardWidth - MINI_CARD_HORIZONTAL_PADDING_DP * 2f).coerceAtLeast(1f)
    val cellSize = ((canvasWidth - CELL_GAP_DP * (DAYS_IN_WEEK - 1)) / DAYS_IN_WEEK).coerceAtLeast(1f)
    return cellSize * MAX_WEEK_ROWS + CELL_GAP_DP * (MAX_WEEK_ROWS - 1)
}

internal fun buildYearHeatmapData(
    year: Int,
    occurrencesByDate: Map<LocalDate, List<ExpandedOccurrence>>
): List<YearMonthHeatmapData> {
    val safeYear = yearHeatmapClampYear(year)
    val yearMonths = Array(MONTHS_IN_YEAR) { index -> YearMonth.of(safeYear, index + 1) }
    val monthLevels = Array(MONTHS_IN_YEAR) { index -> IntArray(yearMonths[index].lengthOfMonth()) }
    val monthTotals = IntArray(MONTHS_IN_YEAR)

    if (occurrencesByDate.isNotEmpty()) {
        for ((date, occurrences) in occurrencesByDate) {
            if (date.year != safeYear || occurrences.isEmpty()) continue
            val monthIndex = date.monthValue - 1
            val dayIndex = date.dayOfMonth - 1
            val levels = monthLevels[monthIndex]
            if (dayIndex in levels.indices) {
                val count = occurrences.size
                levels[dayIndex] = yearHeatmapIntensityLevel(count)
                monthTotals[monthIndex] += count
            }
        }
    }

    return List(MONTHS_IN_YEAR) { index ->
        YearMonthHeatmapData(
            yearMonth = yearMonths[index],
            dayLevels = monthLevels[index],
            totalCount = monthTotals[index]
        )
    }
}

internal fun yearHeatmapFormatMonthLabel(month: Month, style: TextStyle, locale: Locale): String =
    month.getDisplayName(style, locale).replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
