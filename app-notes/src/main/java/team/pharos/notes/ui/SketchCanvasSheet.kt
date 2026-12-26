package team.pharos.notes.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.media.NoteAttachmentHelper

private const val EXPORT_WIDTH_PX = 1200
private const val EXPORT_HEIGHT_PX = 900
private const val CANVAS_ASPECT_RATIO = EXPORT_WIDTH_PX.toFloat() / EXPORT_HEIGHT_PX.toFloat()
private const val PAPER_COLOR_ARGB = 0xFFFFFFFF.toInt()
private const val HIGHLIGHTER_ALPHA = 0x52
private const val HIGHLIGHTER_ALPHA_FLOAT = HIGHLIGHTER_ALPHA / 255f
private const val HIGHLIGHTER_WIDTH_MULTIPLIER = 3.2f
private const val ERASER_WIDTH_MULTIPLIER = 3.0f
private const val MIN_POINT_DELTA_NORM = 0.002f
private val HairlineWidth = 0.5.dp
private val EmptyHintColor = Color(0xFF6B7280)
private val SwatchVisualSize = 26.dp
private val SwatchRingSize = 34.dp

private enum class SketchTool(
    val icon: ImageVector,
    val labelRes: Int,
) {
    PEN(Icons.Rounded.Edit, R.string.notes_sketch_tool_pen),
    HIGHLIGHTER(Icons.Rounded.Brush, R.string.notes_sketch_tool_highlighter),
    ERASER(Icons.Rounded.CleaningServices, R.string.notes_sketch_tool_eraser),
}

private enum class StrokeWidthPreset(
    val baseExportWidthPx: Float,
    val indicatorSize: Dp,
    val labelRes: Int,
) {
    THIN(4f, 6.dp, R.string.notes_sketch_width_thin),
    MEDIUM(8f, 11.dp, R.string.notes_sketch_width_medium),
    THICK(14f, 17.dp, R.string.notes_sketch_width_thick),
}

private data class InkSwatch(
    val colorArgb: Int,
    val labelRes: Int,
)

private val CuratedInkSwatches = listOf(
    InkSwatch(0xFF1A1A1A.toInt(), R.string.notes_sketch_color_black),
    InkSwatch(0xFF9C580C.toInt(), R.string.notes_sketch_color_amber),
    InkSwatch(0xFF1D5BD6.toInt(), R.string.notes_sketch_color_cobalt),
    InkSwatch(0xFF0B7550.toInt(), R.string.notes_sketch_color_emerald),
    InkSwatch(0xFFC0264C.toInt(), R.string.notes_sketch_color_rose),
    InkSwatch(0xFF475569.toInt(), R.string.notes_sketch_color_slate),
)

private data class NormalizedPoint(
    val x: Float,
    val y: Float,
)

private data class SketchStroke(
    val points: List<NormalizedPoint>,
    val tool: SketchTool,
    val colorArgb: Int,
    val baseExportWidthPx: Float,
)

/**
 * Hand-drawing sketch pad sheet content for attaching freehand sketches to a note.
 *
 * Renders on a crisp white 4:3 paper surface in all themes so ink appearance stays
 * identical between live preview and the exported `1200x900` PNG attachment.
 */
@Composable
fun SketchCanvasSheetContent(
    onSaveSketch: (relativePath: String, sizeBytes: Long) -> Unit,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()

    var strokes by remember { mutableStateOf<List<SketchStroke>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<SketchStroke>>(emptyList()) }
    var activeStroke by remember { mutableStateOf<SketchStroke?>(null) }

    var activeTool by remember { mutableStateOf(SketchTool.PEN) }
    var selectedColorArgb by remember { mutableIntStateOf(CuratedInkSwatches.first().colorArgb) }
    var selectedWidth by remember { mutableStateOf(StrokeWidthPreset.MEDIUM) }

    var isSaving by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }

    val latestTool by rememberUpdatedState(activeTool)
    val latestColorArgb by rememberUpdatedState(selectedColorArgb)
    val latestWidth by rememberUpdatedState(selectedWidth)
    val latestIsSaving by rememberUpdatedState(isSaving)

    val saveErrorText = stringResource(R.string.notes_sketch_save_error)
    val canvasDescription = stringResource(R.string.notes_sketch_canvas_description)
    val hasContent = strokes.isNotEmpty() || activeStroke != null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.md),
    ) {
        SketchHeaderBar(
            canSave = strokes.isNotEmpty() && !isSaving,
            isSaving = isSaving,
            onDismiss = onDismiss,
            onSave = {
                if (isSaving || strokes.isEmpty()) return@SketchHeaderBar
                val snapshot = strokes
                isSaving = true
                scope.launch {
                    var rendered: Bitmap? = null
                    try {
                        rendered = withContext(Dispatchers.Default) {
                            renderSketchBitmap(snapshot)
                        }
                        val result = NoteAttachmentHelper.saveSketchBitmap(context, rendered)
                        result.onSuccess { saved ->
                            haptics.confirm()
                            onSaveSketch(saved.relativePath, saved.sizeBytes)
                        }.onFailure {
                            haptics.warning()
                            onError(saveErrorText)
                        }
                    } finally {
                        rendered?.recycle()
                        isSaving = false
                    }
                }
            },
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        SketchToolAndHistoryRow(
            activeTool = activeTool,
            canUndo = strokes.isNotEmpty() && !isSaving,
            canRedo = redoStack.isNotEmpty() && !isSaving,
            canClear = strokes.isNotEmpty() && !isSaving,
            onSelectTool = { tool ->
                if (activeTool != tool) {
                    activeTool = tool
                    haptics.tick()
                }
            },
            onUndo = {
                val last = strokes.lastOrNull() ?: return@SketchToolAndHistoryRow
                strokes = strokes.dropLast(1)
                redoStack = redoStack + last
                haptics.tick()
            },
            onRedo = {
                val restored = redoStack.lastOrNull() ?: return@SketchToolAndHistoryRow
                redoStack = redoStack.dropLast(1)
                strokes = strokes + restored
                haptics.tick()
            },
            onClear = {
                if (strokes.isNotEmpty()) {
                    showClearDialog = true
                }
            },
        )

        Spacer(modifier = Modifier.height(PharosSpacing.sm))

        val paperShape = RoundedCornerShape(PharosCornerRadius.surface)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(CANVAS_ASPECT_RATIO)
                .clip(paperShape)
                .background(Color.White)
                .border(HairlineWidth, MaterialTheme.colorScheme.outlineVariant, paperShape)
                .semantics { contentDescription = canvasDescription }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        if (latestIsSaving) return@awaitEachGesture
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val canvasWidth = size.width.toFloat().coerceAtLeast(1f)
                        val canvasHeight = size.height.toFloat().coerceAtLeast(1f)
                        down.consume()

                        var currentStroke = SketchStroke(
                            points = listOf(down.position.toNormalized(canvasWidth, canvasHeight)),
                            tool = latestTool,
                            colorArgb = latestColorArgb,
                            baseExportWidthPx = latestWidth.baseExportWidthPx,
                        )
                        activeStroke = currentStroke
                        var releasedCleanly = false

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    releasedCleanly = true
                                    break
                                }
                                change.consume()
                                val nextPoint = change.position.toNormalized(canvasWidth, canvasHeight)
                                val lastPoint = currentStroke.points.last()
                                if (distanceBetween(lastPoint, nextPoint) >= MIN_POINT_DELTA_NORM) {
                                    currentStroke = currentStroke.copy(
                                        points = currentStroke.points + nextPoint
                                    )
                                    activeStroke = currentStroke
                                }
                            }
                        } finally {
                            if (releasedCleanly && currentStroke.points.isNotEmpty()) {
                                strokes = strokes + currentStroke
                                redoStack = emptyList()
                            }
                            activeStroke = null
                        }
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(color = Color.White)
                strokes.forEach { stroke -> drawSketchStroke(stroke) }
                activeStroke?.let { stroke -> drawSketchStroke(stroke) }
            }

            if (!hasContent) {
                Text(
                    text = stringResource(R.string.notes_sketch_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = EmptyHintColor,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = PharosSpacing.md),
                )
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.sm))

        SketchPaletteAndWidthBar(
            selectedColorArgb = selectedColorArgb,
            isEraserActive = activeTool == SketchTool.ERASER,
            selectedWidth = selectedWidth,
            onSelectColor = { colorArgb ->
                selectedColorArgb = colorArgb
                if (activeTool == SketchTool.ERASER) {
                    activeTool = SketchTool.PEN
                }
                haptics.tick()
            },
            onSelectWidth = { preset ->
                if (selectedWidth != preset) {
                    selectedWidth = preset
                    haptics.tick()
                }
            },
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(text = stringResource(R.string.notes_sketch_clear_title)) },
            text = { Text(text = stringResource(R.string.notes_sketch_clear_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        strokes = emptyList()
                        redoStack = emptyList()
                        activeStroke = null
                        haptics.confirm()
                    },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                ) {
                    Text(
                        text = stringResource(R.string.notes_sketch_clear_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearDialog = false },
                    modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                ) {
                    Text(text = stringResource(R.string.notes_sketch_cancel))
                }
            },
        )
    }
}

@Composable
private fun SketchHeaderBar(
    canSave: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.listRowMinHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onDismiss,
            enabled = !isSaving,
            modifier = Modifier.size(PharosSpacing.minTouchTarget),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.notes_sketch_close),
            )
        }
        Text(
            text = stringResource(R.string.notes_sketch_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PharosSpacing.xs),
        )
        Button(
            onClick = onSave,
            enabled = canSave,
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            contentPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
        ) {
            if (isSaving) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.notes_sketch_save),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SketchToolAndHistoryRow(
    activeTool: SketchTool,
    canUndo: Boolean,
    canRedo: Boolean,
    canClear: Boolean,
    onSelectTool: (SketchTool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(PharosCornerRadius.control),
            border = BorderStroke(HairlineWidth, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .selectableGroup()
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SketchTool.entries.forEach { tool ->
                    val selected = tool == activeTool
                    val label = stringResource(tool.labelRes)
                    Box(
                        modifier = Modifier
                            .size(PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                            )
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelectTool(tool) },
                            )
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = tool.icon,
                            contentDescription = null,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onUndo,
                enabled = canUndo,
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Undo,
                    contentDescription = stringResource(R.string.notes_sketch_undo),
                )
            }
            IconButton(
                onClick = onRedo,
                enabled = canRedo,
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Redo,
                    contentDescription = stringResource(R.string.notes_sketch_redo),
                )
            }
            IconButton(
                onClick = onClear,
                enabled = canClear,
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.notes_sketch_clear),
                )
            }
        }
    }
}

@Composable
private fun SketchPaletteAndWidthBar(
    selectedColorArgb: Int,
    isEraserActive: Boolean,
    selectedWidth: StrokeWidthPreset,
    onSelectColor: (Int) -> Unit,
    onSelectWidth: (StrokeWidthPreset) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        border = BorderStroke(HairlineWidth, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .alpha(if (isEraserActive) 0.45f else 1f),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CuratedInkSwatches.forEach { swatch ->
                    val selected = !isEraserActive && swatch.colorArgb == selectedColorArgb
                    val label = stringResource(swatch.labelRes)
                    Box(
                        modifier = Modifier
                            .size(PharosSpacing.minTouchTarget)
                            .clip(CircleShape)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelectColor(swatch.colorArgb) },
                            )
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(SwatchRingSize)
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            width = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = CircleShape,
                                        )
                                    } else {
                                        Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(SwatchVisualSize)
                                    .clip(CircleShape)
                                    .background(Color(swatch.colorArgb))
                                    .border(
                                        width = HairlineWidth,
                                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StrokeWidthPreset.entries.forEach { preset ->
                    val selected = preset == selectedWidth
                    val label = stringResource(preset.labelRes)
                    val dotColor = if (isEraserActive) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        Color(selectedColorArgb)
                    }
                    Box(
                        modifier = Modifier
                            .size(width = 64.dp, height = PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        width = HairlineWidth,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(PharosCornerRadius.chip),
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelectWidth(preset) },
                            )
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(preset.indicatorSize)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(
                                    width = HairlineWidth,
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                                    shape = CircleShape,
                                ),
                        )
                    }
                }
            }
        }
    }
}

private fun Offset.toNormalized(canvasWidth: Float, canvasHeight: Float): NormalizedPoint =
    NormalizedPoint(
        x = (x / canvasWidth).coerceIn(0f, 1f),
        y = (y / canvasHeight).coerceIn(0f, 1f),
    )

private fun distanceBetween(a: NormalizedPoint, b: NormalizedPoint): Float =
    hypot(b.x - a.x, b.y - a.y)

private fun effectiveStrokeWidthPx(stroke: SketchStroke, canvasWidthPx: Float): Float {
    val scale = canvasWidthPx / EXPORT_WIDTH_PX.toFloat()
    val multiplier = when (stroke.tool) {
        SketchTool.PEN -> 1f
        SketchTool.HIGHLIGHTER -> HIGHLIGHTER_WIDTH_MULTIPLIER
        SketchTool.ERASER -> ERASER_WIDTH_MULTIPLIER
    }
    return stroke.baseExportWidthPx * multiplier * scale
}

private fun DrawScope.drawSketchStroke(stroke: SketchStroke) {
    if (stroke.points.isEmpty()) return
    val strokeWidth = effectiveStrokeWidthPx(stroke, size.width)
    val composeColor = when (stroke.tool) {
        SketchTool.PEN -> Color(stroke.colorArgb)
        SketchTool.HIGHLIGHTER -> Color(stroke.colorArgb).copy(alpha = HIGHLIGHTER_ALPHA_FLOAT)
        SketchTool.ERASER -> Color(PAPER_COLOR_ARGB)
    }

    if (stroke.points.size == 1) {
        val p = stroke.points.first()
        drawCircle(
            color = composeColor,
            radius = strokeWidth / 2f,
            center = Offset(p.x * size.width, p.y * size.height),
        )
        return
    }

    val path = Path().apply {
        val first = stroke.points.first()
        moveTo(first.x * size.width, first.y * size.height)
        for (i in 1 until stroke.points.lastIndex) {
            val current = stroke.points[i]
            val next = stroke.points[i + 1]
            val cx = current.x * size.width
            val cy = current.y * size.height
            val mx = (cx + next.x * size.width) / 2f
            val my = (cy + next.y * size.height) / 2f
            quadraticTo(cx, cy, mx, my)
        }
        val last = stroke.points.last()
        lineTo(last.x * size.width, last.y * size.height)
    }

    drawPath(
        path = path,
        color = composeColor,
        style = Stroke(
            width = strokeWidth,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

private fun renderSketchBitmap(strokes: List<SketchStroke>): Bitmap {
    val bitmap = Bitmap.createBitmap(EXPORT_WIDTH_PX, EXPORT_HEIGHT_PX, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    canvas.drawColor(PAPER_COLOR_ARGB)

    val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    val w = EXPORT_WIDTH_PX.toFloat()
    val h = EXPORT_HEIGHT_PX.toFloat()

    strokes.forEach { stroke ->
        if (stroke.points.isEmpty()) return@forEach
        val strokeWidth = effectiveStrokeWidthPx(stroke, w)
        paint.color = when (stroke.tool) {
            SketchTool.PEN -> stroke.colorArgb
            SketchTool.HIGHLIGHTER -> {
                (stroke.colorArgb and 0x00FFFFFF) or (HIGHLIGHTER_ALPHA shl 24)
            }
            SketchTool.ERASER -> PAPER_COLOR_ARGB
        }

        if (stroke.points.size == 1) {
            paint.style = AndroidPaint.Style.FILL
            val p = stroke.points.first()
            canvas.drawCircle(p.x * w, p.y * h, strokeWidth / 2f, paint)
        } else {
            paint.style = AndroidPaint.Style.STROKE
            paint.strokeWidth = strokeWidth
            val path = AndroidPath().apply {
                val first = stroke.points.first()
                moveTo(first.x * w, first.y * h)
                for (i in 1 until stroke.points.lastIndex) {
                    val current = stroke.points[i]
                    val next = stroke.points[i + 1]
                    val cx = current.x * w
                    val cy = current.y * h
                    val mx = (cx + next.x * w) / 2f
                    val my = (cy + next.y * h) / 2f
                    quadTo(cx, cy, mx, my)
                }
                val last = stroke.points.last()
                lineTo(last.x * w, last.y * h)
            }
            canvas.drawPath(path, paint)
        }
    }

    return bitmap
}
