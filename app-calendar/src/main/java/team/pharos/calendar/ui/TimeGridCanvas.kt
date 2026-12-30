package team.pharos.calendar.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import team.pharos.calendar.R
import team.pharos.calendar.core.CalendarEvent
import team.pharos.calendar.core.CalendarSource
import team.pharos.calendar.core.ExpandedOccurrence
import team.pharos.calendar.core.PositionedTimeBlock
import team.pharos.calendar.core.TimeGridLayoutEngine
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosTextStyles

@Composable
internal fun TimeGridTimeGutter(
    hourHeightDp: Dp,
    is24Hour: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val formatter = remember(is24Hour, locale) {
        timeGridCachedFormatter(if (is24Hour) "HH:mm" else "h a", locale)
    }
    val labels = remember(formatter) {
        List(TIME_GRID_HOURS_PER_DAY) { hour ->
            if (hour == 0) "" else LocalTime.of(hour, 0).format(formatter)
        }
    }
    val density = LocalDensity.current
    val hourHeightPx = remember(density, hourHeightDp) { with(density) { hourHeightDp.toPx() } }
    val halfLabelHeightPx = remember(density) { with(density) { 8.dp.roundToPx() } }
    val baseCaptionStyle = PharosTextStyles.tabularNumberCaption
    val labelStyle = remember(baseCaptionStyle) {
        baseCaptionStyle.copy(fontSize = 12.sp, lineHeight = 15.sp)
    }
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = remember(onSurfaceVariant) { onSurfaceVariant.copy(alpha = 0.85f) }

    Box(modifier = modifier.background(MaterialTheme.colorScheme.surface)) {
        for (hour in 1 until TIME_GRID_HOURS_PER_DAY) {
            val yOffset = (hour * hourHeightPx).roundToInt() - halfLabelHeightPx
            Text(
                text = labels[hour],
                style = labelStyle,
                color = labelColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, yOffset) }
                    .padding(end = 6.dp)
            )
        }
    }
}

@Composable
internal fun TimeGridColumnsArea(
    partitions: List<TimeGridDayPartition>,
    visibleDates: List<LocalDate>,
    selectedDate: LocalDate,
    today: LocalDate,
    nowMinutes: Int,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    highlightWeekends: Boolean,
    displayZone: ZoneId,
    locale: Locale,
    activeDragState: MutableState<TimeGridActiveDragState?>,
    haptics: PharosHaptics,
    onEventClick: (ExpandedOccurrence) -> Unit,
    onCreateEventAt: (LocalDate, Int) -> Unit,
    onRescheduleEvent: (CalendarEvent, Long, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeDrag = activeDragState.value
    val density = LocalDensity.current
    val isDark = PharosTheme.colors.isDark
    val hairlineColor = PharosTheme.colors.hairline
    val surfaceSubtle = PharosTheme.colors.surfaceSubtle
    val accentSoft = PharosTheme.colors.accentSoft
    val halfHourColor = remember(hairlineColor) { hairlineColor.copy(alpha = 0.55f) }
    val nowColor = MaterialTheme.colorScheme.primary
    val weekendTint = remember(surfaceSubtle, isDark) {
        surfaceSubtle.copy(
            alpha = if (isDark) TIME_GRID_WEEKEND_BG_ALPHA_DARK else TIME_GRID_WEEKEND_BG_ALPHA_LIGHT
        )
    }
    val selectedTint = remember(accentSoft, isDark) {
        accentSoft.copy(
            alpha = if (isDark) TIME_GRID_SELECTED_BG_ALPHA_DARK else TIME_GRID_SELECTED_BG_ALPHA_LIGHT
        )
    }
    val selectedColIndex = remember(visibleDates, selectedDate) {
        visibleDates.indexOf(selectedDate)
    }
    val weekendMask = remember(visibleDates, highlightWeekends) {
        timeGridBuildWeekendMask(visibleDates, highlightWeekends)
    }
    val showHalfHourDashes = hourHeightDp.value >= TIME_GRID_HALF_HOUR_DASH_THRESHOLD_DP
    val halfHourDashEffect = if (showHalfHourDashes) TimeGridHalfHourDashEffect else null

    BoxWithConstraints(modifier = modifier) {
        val columnCount = visibleDates.size.coerceAtLeast(1)
        val columnWidthDp = maxWidth / columnCount
        val columnWidthPx = with(density) { columnWidthDp.toPx() }
        val hourHeightPx = with(density) { hourHeightDp.toPx() }

        val currentDates by rememberUpdatedState(visibleDates)
        val currentColWidthPx by rememberUpdatedState(columnWidthPx)
        val currentHourHeightPx by rememberUpdatedState(hourHeightPx)
        val currentOnCreate by rememberUpdatedState(onCreateEventAt)
        val currentOnReschedule by rememberUpdatedState(onRescheduleEvent)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        if (activeDragState.value != null) return@detectTapGestures
                        val dates = currentDates
                        val colWidth = currentColWidthPx
                        val hourPx = currentHourHeightPx
                        if (dates.isEmpty() || colWidth <= 0f || hourPx <= 0f) return@detectTapGestures
                        val dayIndex = (offset.x / colWidth).toInt().coerceIn(0, dates.lastIndex)
                        val rawMinutes = ((offset.y / hourPx) * 60f)
                            .toInt()
                            .coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY - 1)
                        val snapped = TimeGridLayoutEngine.snapMinutes(
                            rawMinutes,
                            step = TIME_GRID_SNAP_STEP_MINUTES
                        ).coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY - TIME_GRID_SNAP_STEP_MINUTES)
                        currentOnCreate(dates[dayIndex], snapped)
                    }
                }
        ) {
            val width = size.width
            val height = size.height
            val colW = width / columnCount
            val colSize = Size(colW, height)
            val hourPx = hourHeightDp.toPx()
            val halfHourPx = hourPx * 0.5f
            val hairlinePx = TimeGridHairlineWidth.toPx()

            for (idx in 0 until columnCount) {
                val left = idx * colW
                if (idx == selectedColIndex) {
                    drawRect(color = selectedTint, topLeft = Offset(left, 0f), size = colSize)
                } else if ((weekendMask and (1 shl idx)) != 0) {
                    drawRect(color = weekendTint, topLeft = Offset(left, 0f), size = colSize)
                }
                drawLine(
                    color = hairlineColor,
                    start = Offset(left, 0f),
                    end = Offset(left, height),
                    strokeWidth = hairlinePx
                )
            }

            for (hour in 0 until TIME_GRID_HOURS_PER_DAY) {
                val y = hour * hourPx
                drawLine(
                    color = hairlineColor,
                    start = Offset(0f, y),
                    end = Offset(width, y),
                    strokeWidth = hairlinePx
                )
                if (halfHourDashEffect != null) {
                    val halfY = y + halfHourPx
                    drawLine(
                        color = halfHourColor,
                        start = Offset(0f, halfY),
                        end = Offset(width, halfY),
                        strokeWidth = hairlinePx,
                        pathEffect = halfHourDashEffect
                    )
                }
            }
        }

        partitions.forEachIndexed { dayIndex, partition ->
            val dayLeftDp = columnWidthDp * dayIndex

            partition.timedBlocks.forEach { block ->
                key(block.occurrence.instanceKey, block.date) {
                    val isOriginDragging = activeDrag != null &&
                        activeDrag.occurrence.instanceKey == block.occurrence.instanceKey &&
                        activeDrag.originDate == block.date

                    TimeGridEventBlock(
                        block = block,
                        dayLeftDp = dayLeftDp,
                        columnWidthDp = columnWidthDp,
                        hourHeightDp = hourHeightDp,
                        is24Hour = is24Hour,
                        locale = locale,
                        isDraggingOrigin = isOriginDragging,
                        onClick = { onEventClick(block.occurrence) },
                        onStartMoveDrag = {
                            if (activeDragState.value != null) return@TimeGridEventBlock
                            haptics.confirm()
                            activeDragState.value = timeGridBeginDrag(block, TimeGridDragKind.MOVE)
                        },
                        onUpdateMoveDrag = { dx, dy ->
                            val drag = activeDragState.value ?: return@TimeGridEventBlock
                            if (!drag.matchesBlock(block, TimeGridDragKind.MOVE)) return@TimeGridEventBlock
                            val updated = timeGridApplyMoveDrag(
                                drag = drag,
                                dx = dx,
                                dy = dy,
                                dates = currentDates,
                                colWidthPx = currentColWidthPx,
                                hourHeightPx = currentHourHeightPx
                            ) ?: return@TimeGridEventBlock
                            if (updated.currentDate != drag.currentDate ||
                                updated.currentStartMinute != drag.currentStartMinute
                            ) {
                                haptics.dragDetent()
                            }
                            activeDragState.value = updated
                        },
                        onStartResizeDrag = {
                            if (activeDragState.value != null) return@TimeGridEventBlock
                            haptics.tick()
                            activeDragState.value =
                                timeGridBeginDrag(block, TimeGridDragKind.RESIZE_END)
                        },
                        onUpdateResizeDrag = { dy ->
                            val drag = activeDragState.value ?: return@TimeGridEventBlock
                            if (!drag.matchesBlock(block, TimeGridDragKind.RESIZE_END)) {
                                return@TimeGridEventBlock
                            }
                            val updated = timeGridApplyResizeDrag(
                                drag = drag,
                                dy = dy,
                                hourHeightPx = currentHourHeightPx
                            ) ?: return@TimeGridEventBlock
                            if (updated.currentEndMinute != drag.currentEndMinute) {
                                haptics.dragDetent()
                            }
                            activeDragState.value = updated
                        },
                        onFinishDrag = { expectedKind ->
                            val drag = activeDragState.value ?: return@TimeGridEventBlock
                            if (!drag.matchesBlock(block, expectedKind)) return@TimeGridEventBlock
                            activeDragState.value = null
                            val changed = drag.currentDate != drag.originDate ||
                                drag.currentStartMinute != drag.originStartMinute ||
                                drag.currentEndMinute != drag.originEndMinute
                            if (changed) {
                                val (newStartMs, newEndMs) = timeGridComputeRescheduledMillis(
                                    event = drag.occurrence.event,
                                    originDate = drag.originDate,
                                    originStartMinute = drag.originStartMinute,
                                    newDate = drag.currentDate,
                                    newStartMinute = drag.currentStartMinute,
                                    newEndMinute = drag.currentEndMinute,
                                    isResize = drag.kind == TimeGridDragKind.RESIZE_END,
                                    displayZone = displayZone
                                )
                                haptics.confirm()
                                currentOnReschedule(drag.occurrence.event, newStartMs, newEndMs)
                            }
                        },
                        onCancelDrag = { expectedKind ->
                            val drag = activeDragState.value ?: return@TimeGridEventBlock
                            if (drag.matchesBlock(block, expectedKind)) {
                                activeDragState.value = null
                            }
                        }
                    )
                }
            }
        }

        val todayColumnIndex = remember(visibleDates, today) { visibleDates.indexOf(today) }
        if (todayColumnIndex >= 0) {
            TimeGridNowIndicator(
                todayColumnIndex = todayColumnIndex,
                columnWidthDp = columnWidthDp,
                hourHeightDp = hourHeightDp,
                nowMinutes = nowMinutes,
                nowColor = nowColor
            )
        }

        if (activeDrag != null) {
            val targetIdx = visibleDates.indexOf(activeDrag.currentDate)
            if (targetIdx >= 0) {
                TimeGridDragPreviewBlock(
                    dragState = activeDrag,
                    dayLeftDp = columnWidthDp * targetIdx,
                    columnWidthDp = columnWidthDp,
                    hourHeightDp = hourHeightDp,
                    is24Hour = is24Hour,
                    locale = locale
                )
            }
        }
    }
}

private fun TimeGridActiveDragState.matchesBlock(
    block: PositionedTimeBlock,
    expectedKind: TimeGridDragKind
): Boolean = kind == expectedKind &&
    occurrence.instanceKey == block.occurrence.instanceKey &&
    originDate == block.date

@Composable
private fun TimeGridNowIndicator(
    todayColumnIndex: Int,
    columnWidthDp: Dp,
    hourHeightDp: Dp,
    nowMinutes: Int,
    nowColor: Color
) {
    val nowOffsetDp = hourHeightDp * (nowMinutes / 60f)
    val nowLeftDp = columnWidthDp * todayColumnIndex
    val dotOffsetX = nowLeftDp - (TimeGridNowIndicatorDotSize / 2)
    val dotOffsetY = nowOffsetDp - (TimeGridNowIndicatorDotSize / 2)
    val lineOffsetY = nowOffsetDp - (TimeGridNowIndicatorLineHeight / 2)

    Box(
        modifier = Modifier
            .offset { IntOffset(nowLeftDp.roundToPx(), lineOffsetY.roundToPx()) }
            .width(columnWidthDp)
            .height(TimeGridNowIndicatorLineHeight)
            .zIndex(3f)
            .background(nowColor)
    )
    Box(
        modifier = Modifier
            .offset { IntOffset(dotOffsetX.roundToPx(), dotOffsetY.roundToPx()) }
            .size(TimeGridNowIndicatorDotSize)
            .zIndex(4f)
            .clip(CircleShape)
            .background(nowColor)
    )
}

@Composable
private fun TimeGridEventBlock(
    block: PositionedTimeBlock,
    dayLeftDp: Dp,
    columnWidthDp: Dp,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    locale: Locale,
    isDraggingOrigin: Boolean,
    onClick: () -> Unit,
    onStartMoveDrag: () -> Unit,
    onUpdateMoveDrag: (dx: Float, dy: Float) -> Unit,
    onStartResizeDrag: () -> Unit,
    onUpdateResizeDrag: (dy: Float) -> Unit,
    onFinishDrag: (TimeGridDragKind) -> Unit,
    onCancelDrag: (TimeGridDragKind) -> Unit
) {
    val event = block.occurrence.event
    val isLocalEditable = event.source == CalendarSource.LOCAL
    val isDark = PharosTheme.colors.isDark
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        timeGridResolveEventColor(event.colorArgb, fallbackColor)
    }
    val surfaceBase = MaterialTheme.colorScheme.surface
    val bgColor = remember(accentColor, surfaceBase, isDark) {
        lerp(
            surfaceBase,
            accentColor,
            if (isDark) TIME_GRID_BLOCK_BG_ALPHA_DARK else TIME_GRID_BLOCK_BG_ALPHA_LIGHT
        )
    }
    val borderColor = remember(accentColor, isDark) {
        accentColor.copy(
            alpha = if (isDark) TIME_GRID_BLOCK_BORDER_ALPHA_DARK else TIME_GRID_BLOCK_BORDER_ALPHA_LIGHT
        )
    }
    val inkColor = remember(accentColor, isDark) { timeGridEventInkColor(accentColor, isDark) }

    val totalCols = block.totalColumns.coerceAtLeast(1)
    val colIndex = block.column.coerceIn(0, totalCols - 1)
    val innerAreaWidth = (columnWidthDp - TimeGridEventBlockGap * 2).coerceAtLeast(8.dp)
    val slotWidth = innerAreaWidth / totalCols
    val blockWidth = (slotWidth - TimeGridEventBlockGap).coerceAtLeast(6.dp)
    val blockLeft = dayLeftDp + TimeGridEventBlockGap + (slotWidth * colIndex)

    val startFraction = block.startMinute.coerceIn(0, TimeGridLayoutEngine.MINUTES_PER_DAY) / 60f
    val durationMinutes = (block.endMinute - block.startMinute)
        .coerceAtLeast(TIME_GRID_MIN_EVENT_DURATION_MINUTES)
    val topOffset = hourHeightDp * startFraction
    val blockHeight = (hourHeightDp * (durationMinutes / 60f)).coerceAtLeast(TimeGridMinEventBlockHeight)

    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val trimmedLocation = remember(event.location) { event.location.trim() }
    val timeRangeText = remember(block.startMinute, block.endMinute, is24Hour, locale) {
        timeGridFormatMinuteRange(block.startMinute, block.endMinute, is24Hour, locale)
    }
    val baseA11y = stringResource(R.string.timegrid_event_a11y, titleText, timeRangeText)
    val dragHintA11y = if (isLocalEditable) stringResource(R.string.timegrid_event_a11y_drag_hint) else null
    val resizeA11y = stringResource(R.string.timegrid_resize_handle_a11y)

    val blockAlpha = when {
        isDraggingOrigin -> TIME_GRID_DRAGGING_ORIGIN_ALPHA
        event.isCompleted -> TIME_GRID_COMPLETED_BLOCK_ALPHA
        else -> 1f
    }

    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val titleStyle = remember(baseLabelSmall, event.isCompleted) {
        baseLabelSmall.copy(
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textDecoration = if (event.isCompleted) TextDecoration.LineThrough else TextDecoration.None
        )
    }
    val baseCaption = PharosTextStyles.tabularNumberCaption
    val timeStyle = remember(baseCaption) { baseCaption.copy(fontSize = 12.sp, lineHeight = 14.sp) }
    val locationStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Normal)
    }

    val currentOnStartMove by rememberUpdatedState(onStartMoveDrag)
    val currentOnUpdateMove by rememberUpdatedState(onUpdateMoveDrag)
    val currentOnStartResize by rememberUpdatedState(onStartResizeDrag)
    val currentOnUpdateResize by rememberUpdatedState(onUpdateResizeDrag)
    val currentOnFinish by rememberUpdatedState(onFinishDrag)
    val currentOnCancel by rememberUpdatedState(onCancelDrag)

    Box(
        modifier = Modifier
            .offset { IntOffset(blockLeft.roundToPx(), topOffset.roundToPx()) }
            .width(blockWidth)
            .height(blockHeight)
            .zIndex(if (isDraggingOrigin) 0f else 1f)
            .alpha(blockAlpha)
            .clip(TimeGridEventBlockShape)
            .background(bgColor)
            .border(width = TimeGridHairlineWidth, color = borderColor, shape = TimeGridEventBlockShape)
            .then(
                if (isLocalEditable) {
                    Modifier.pointerInput(block.occurrence.instanceKey, block.date) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { currentOnStartMove() },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                currentOnUpdateMove(dragAmount.x, dragAmount.y)
                            },
                            onDragEnd = { currentOnFinish(TimeGridDragKind.MOVE) },
                            onDragCancel = { currentOnCancel(TimeGridDragKind.MOVE) }
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = if (dragHintA11y != null) "$baseA11y. $dragHintA11y" else baseA11y
            }
    ) {
        Box(
            modifier = Modifier
                .width(TimeGridEventBlockRailWidth)
                .fillMaxHeight()
                .background(accentColor)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = TimeGridEventBlockRailWidth + 4.dp,
                    end = 3.dp,
                    top = 2.dp,
                    bottom = if (isLocalEditable && blockHeight >= TimeGridResizeHandleVisibleHeight) 6.dp else 2.dp
                ),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = titleText,
                style = titleStyle,
                color = inkColor,
                maxLines = if (blockHeight >= TimeGridTwoLineTitleHeight) 2 else 1,
                overflow = TextOverflow.Ellipsis
            )

            if (blockHeight >= TimeGridTimeVisibleBlockHeight) {
                Text(
                    text = timeRangeText,
                    style = timeStyle,
                    color = inkColor.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (blockHeight >= TimeGridLocationVisibleBlockHeight && trimmedLocation.isNotEmpty()) {
                Text(
                    text = trimmedLocation,
                    style = locationStyle,
                    color = inkColor.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLocalEditable && blockHeight >= TimeGridResizeHandleVisibleHeight) {
            val resizeTouchHeight = minOf(
                TimeGridResizeHandleTouchHeight,
                (blockHeight * TIME_GRID_MAX_RESIZE_HANDLE_HEIGHT_FRACTION)
                    .coerceAtLeast(TimeGridMinResizeHandleTouchHeight)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(resizeTouchHeight)
                    .semantics { contentDescription = resizeA11y }
                    .pointerInput(block.occurrence.instanceKey, block.date) {
                        detectVerticalDragGestures(
                            onDragStart = { currentOnStartResize() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                currentOnUpdateResize(dragAmount)
                            },
                            onDragEnd = { currentOnFinish(TimeGridDragKind.RESIZE_END) },
                            onDragCancel = { currentOnCancel(TimeGridDragKind.RESIZE_END) }
                        )
                    },
                contentAlignment = Alignment.BottomCenter
            ) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 2.dp)
                        .width(TimeGridResizeHandlePillWidth)
                        .height(TimeGridResizeHandlePillHeight)
                        .clip(TimeGridPillShape)
                        .background(accentColor.copy(alpha = 0.55f))
                )
            }
        }
    }
}

@Composable
private fun TimeGridDragPreviewBlock(
    dragState: TimeGridActiveDragState,
    dayLeftDp: Dp,
    columnWidthDp: Dp,
    hourHeightDp: Dp,
    is24Hour: Boolean,
    locale: Locale
) {
    val event = dragState.occurrence.event
    val fallbackColor = MaterialTheme.colorScheme.primary
    val accentColor = remember(event.colorArgb, fallbackColor) {
        timeGridResolveEventColor(event.colorArgb, fallbackColor)
    }
    val untitledLabel = stringResource(R.string.calendar_untitled_event)
    val titleText = remember(event.title, untitledLabel) {
        event.title.trim().ifEmpty { untitledLabel }
    }
    val timeRangeText = remember(
        dragState.currentStartMinute,
        dragState.currentEndMinute,
        is24Hour,
        locale
    ) {
        timeGridFormatMinuteRange(dragState.currentStartMinute, dragState.currentEndMinute, is24Hour, locale)
    }
    val deltaMinutes = if (dragState.kind == TimeGridDragKind.RESIZE_END) {
        dragState.currentEndMinute - dragState.originEndMinute
    } else {
        dragState.currentStartMinute - dragState.originStartMinute
    }
    val deltaText = timeGridFormatSignedDeltaLabel(deltaMinutes)

    val topOffset = hourHeightDp * (dragState.currentStartMinute / 60f)
    val duration = (dragState.currentEndMinute - dragState.currentStartMinute)
        .coerceAtLeast(TIME_GRID_MIN_EVENT_DURATION_MINUTES)
    val previewHeight = (hourHeightDp * (duration / 60f)).coerceAtLeast(TimeGridMinEventBlockHeight)
    val previewWidth = (columnWidthDp - TimeGridEventBlockGap * 2).coerceAtLeast(12.dp)
    val previewLeft = dayLeftDp + TimeGridEventBlockGap

    val baseLabelSmall = MaterialTheme.typography.labelSmall
    val previewTitleStyle = remember(baseLabelSmall) {
        baseLabelSmall.copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    val baseCaption = PharosTextStyles.tabularNumberCaption
    val previewTimeStyle = remember(baseCaption) {
        baseCaption.copy(fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
    }
    val badgeStyle = remember(baseCaption) {
        baseCaption.copy(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
    }

    Surface(
        modifier = Modifier
            .offset { IntOffset(previewLeft.roundToPx(), topOffset.roundToPx()) }
            .width(previewWidth)
            .height(previewHeight)
            .zIndex(5f),
        shape = TimeGridEventBlockShape,
        color = accentColor.copy(alpha = 0.92f),
        shadowElevation = TimeGridPreviewElevation
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .border(width = 1.5.dp, color = Color.White.copy(alpha = 0.85f), shape = TimeGridEventBlockShape)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = titleText,
                style = previewTitleStyle,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (previewHeight >= TimeGridTimeVisibleBlockHeight) {
                Text(
                    text = if (deltaText != null) "$timeRangeText ($deltaText)" else timeRangeText,
                    style = previewTimeStyle,
                    color = Color.White.copy(alpha = 0.92f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    if (deltaText != null) {
        val badgeOffsetY = if (dragState.currentStartMinute < 30) {
            topOffset + previewHeight + 2.dp
        } else {
            topOffset - 24.dp
        }
        Surface(
            modifier = Modifier
                .offset { IntOffset(previewLeft.roundToPx(), badgeOffsetY.roundToPx()) }
                .zIndex(6f),
            shape = TimeGridPillShape,
            color = MaterialTheme.colorScheme.inverseSurface,
            shadowElevation = 2.dp
        ) {
            Text(
                text = "$timeRangeText · $deltaText",
                style = badgeStyle,
                color = MaterialTheme.colorScheme.inverseOnSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun timeGridFormatSignedDeltaLabel(deltaMinutes: Int): String? {
    if (deltaMinutes == 0) return null
    val sign = if (deltaMinutes > 0) "+" else "−"
    val absMinutes = abs(deltaMinutes)
    val hours = absMinutes / 60
    val mins = absMinutes % 60
    return when {
        hours == 0 -> stringResource(R.string.timegrid_delta_minutes, sign, mins)
        mins == 0 -> stringResource(R.string.timegrid_delta_hours, sign, hours)
        else -> stringResource(R.string.timegrid_delta_hours_minutes, sign, hours, mins)
    }
}
