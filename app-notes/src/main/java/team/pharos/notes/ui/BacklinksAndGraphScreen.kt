package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.NoteBacklink
import team.pharos.notes.core.NoteGraph
import team.pharos.notes.core.NoteGraphEdge
import team.pharos.notes.core.NoteGraphNode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.WikilinkParser

private const val MIN_GRAPH_SCALE = 0.6f
private const val MAX_GRAPH_SCALE = 2.5f
private const val GRAPH_EPSILON = 0.01f
private const val TWO_PI = 2.0 * PI
private const val START_ANGLE_RAD = -PI / 2.0
private const val MAX_LINK_BOOST_DEGREE = 8
private const val SINGLE_RING_THRESHOLD = 10
private const val OUTER_SPLIT_THRESHOLD = 16
private const val GLOBAL_HUB_CAP = 6
private const val GLOBAL_DOUBLE_RING_THRESHOLD = 20
private const val INACTIVE_EDGE_ALPHA = 0.35f
private const val ACTIVE_EDGE_ALPHA = 0.85f
private const val HALO_ALPHA = 0.22f
private const val LABEL_BACKDROP_ALPHA = 0.86f
private const val DOT_GRID_ALPHA = 0.55f
private const val PREVIEW_BUTTON_ICON_SIZE_DP = 18

private val HairlineWidth = 0.5.dp
private val GraphCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ControlChipShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ButtonShape = RoundedCornerShape(PharosCornerRadius.control)
private val CompactGraphHeight = 276.dp
private val ExpandedGraphHeight = 360.dp
private val DotGridSpacing = 28.dp
private val NodeLabelMaxWidth = 104.dp
private val NodeLabelVerticalGap = 6.dp
private val HitPadding = 12.dp
private val MinScreenTouchRadius = 24.dp
private val LegendDotSize = 8.dp
private val LegendLineWidth = 14.dp
private val LegendLineHeight = 2.dp
private val LinkRowIconPlateSize = 32.dp
private val LinkRowIconSize = 16.dp
private val LinkRowChevronSize = 18.dp
private val LinkRowDividerIndent = 60.dp
private val ArrowHeadLength = 7.dp
private val ArrowHeadHalfWidth = 3.5.dp

private data class PositionedGraphNode(
    val node: NoteGraphNode,
    val center: Offset,
    val radiusPx: Float,
)

private data class GraphNodeMetrics(
    val baseRadiusPx: Float,
    val linkRadiusStepPx: Float,
    val focusBonusPx: Float,
)

@Composable
fun BacklinksAndGraphScreen(
    notes: List<NoteItem>,
    focusNote: NoteItem? = null,
    onOpenNote: (NoteItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberPharosHaptics()
    val graph = remember(notes) { WikilinkParser.buildLocalGraph(notes) }
    val eligibleNotesById = remember(notes) {
        notes
            .asSequence()
            .filter { !it.isTrashed && !it.isLocked }
            .associateBy { it.id }
    }
    val resolvedFocusId = remember(focusNote?.id, eligibleNotesById) {
        focusNote?.id?.takeIf { it in eligibleNotesById }
    }
    var selectedNoteId by remember(resolvedFocusId) { mutableStateOf(resolvedFocusId) }

    val activeNote = remember(selectedNoteId, resolvedFocusId, eligibleNotesById) {
        selectedNoteId?.let { eligibleNotesById[it] } ?: resolvedFocusId?.let { eligibleNotesById[it] }
    }
    val activeNoteId = activeNote?.id

    val incomingBacklinks = remember(notes, activeNote) {
        activeNote?.let { WikilinkParser.buildBacklinks(notes, it) }.orEmpty()
    }
    val outgoingLinks = remember(notes, activeNote) {
        activeNote?.let { WikilinkParser.buildOutgoingLinks(notes, it) }
            .orEmpty()
            .filter { !it.isTrashed && !it.isLocked }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    val isTransformed = kotlin.math.abs(scale - 1f) > GRAPH_EPSILON ||
        hypot(panOffset.x, panOffset.y) > 2f

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
    ) {
        GraphScreenHeader(
            nodeCount = graph.nodes.size,
            edgeCount = graph.edges.size,
            onClose = onClose,
        )

        PharosInsetDivider(startIndent = 0.dp)

        if (graph.nodes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                PharosEmptyState(
                    icon = Icons.Rounded.Hub,
                    title = stringResource(R.string.notes_graph_empty_title),
                    description = stringResource(R.string.notes_graph_empty_desc),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            return@Column
        }

        val graphModifier = if (activeNote != null) {
            Modifier
                .fillMaxWidth()
                .height(CompactGraphHeight)
        } else {
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .defaultMinSize(minHeight = ExpandedGraphHeight)
        }

        InteractiveNoteGraphViewport(
            graph = graph,
            focusNoteId = resolvedFocusId,
            selectedNoteId = activeNoteId,
            scale = scale,
            panOffset = panOffset,
            showResetButton = isTransformed,
            showNoLinksHint = graph.edges.isEmpty(),
            onTransform = { newScale, newPan ->
                scale = newScale
                panOffset = newPan
            },
            onResetTransform = {
                haptics.tick()
                scale = 1f
                panOffset = Offset.Zero
            },
            onNodeSelected = { tappedId ->
                haptics.tick()
                selectedNoteId = tappedId ?: resolvedFocusId
            },
            modifier = graphModifier,
        )

        PharosInsetDivider(startIndent = 0.dp)

        if (activeNote != null) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    horizontal = PharosSpacing.md,
                    vertical = PharosSpacing.sm,
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                item(key = "selected_preview") {
                    SelectedNodePreviewCard(
                        note = activeNote,
                        incomingCount = incomingBacklinks.size,
                        outgoingCount = outgoingLinks.size,
                        onOpenNote = {
                            haptics.tick()
                            onOpenNote(activeNote)
                        },
                    )
                }

                item(key = "incoming_backlinks") {
                    IncomingBacklinksSection(
                        backlinks = incomingBacklinks,
                        onOpenBacklink = { backlink ->
                            eligibleNotesById[backlink.sourceNoteId]?.let { source ->
                                haptics.tick()
                                onOpenNote(source)
                            }
                        },
                    )
                }

                item(key = "outgoing_links") {
                    OutgoingLinksSection(
                        outgoingLinks = outgoingLinks,
                        onOpenLink = { target ->
                            haptics.tick()
                            onOpenNote(target)
                        },
                    )
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(PharosSpacing.xs))
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.notes_graph_select_prompt),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GraphScreenHeader(
    nodeCount: Int,
    edgeCount: Int,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xs,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.notes_graph_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(PharosSpacing.xxs))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                ) {
                    LegendCountItem(
                        indicator = {
                            Box(
                                modifier = Modifier
                                    .size(LegendDotSize)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        },
                        label = stringResource(R.string.notes_graph_nodes_count, nodeCount),
                    )
                    LegendCountItem(
                        indicator = {
                            Box(
                                modifier = Modifier
                                    .width(LegendLineWidth)
                                    .height(LegendLineHeight)
                                    .clip(ControlChipShape)
                                    .background(MaterialTheme.colorScheme.outline),
                            )
                        },
                        label = stringResource(R.string.notes_graph_links_count, edgeCount),
                    )
                }
            }

            IconButton(
                onClick = onClose,
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.notes_graph_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LegendCountItem(
    indicator: @Composable () -> Unit,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        indicator()
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InteractiveNoteGraphViewport(
    graph: NoteGraph,
    focusNoteId: Long?,
    selectedNoteId: Long?,
    scale: Float,
    panOffset: Offset,
    showResetButton: Boolean,
    showNoLinksHint: Boolean,
    onTransform: (newScale: Float, newPan: Offset) -> Unit,
    onResetTransform: () -> Unit,
    onNodeSelected: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val untitledLabel = stringResource(R.string.notes_graph_untitled)
    val graphCanvasDescription = stringResource(
        R.string.notes_graph_canvas_cd,
        graph.nodes.size,
        graph.edges.size,
    )

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    val nodeMetrics = remember(density) {
        with(density) {
            GraphNodeMetrics(
                baseRadiusPx = 10.dp.toPx(),
                linkRadiusStepPx = 1.4.dp.toPx(),
                focusBonusPx = 4.dp.toPx(),
            )
        }
    }

    val positionedNodes = remember(graph, focusNoteId, viewportSize, nodeMetrics) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) {
            emptyList()
        } else {
            computeGraphLayout(
                graph = graph,
                focusNoteId = focusNoteId,
                width = viewportSize.width.toFloat(),
                height = viewportSize.height.toFloat(),
                metrics = nodeMetrics,
            )
        }
    }

    val nodeById = remember(positionedNodes) {
        positionedNodes.associateBy { it.node.noteId }
    }

    val neighborIds = remember(graph.edges, selectedNoteId) {
        if (selectedNoteId == null) {
            emptySet()
        } else {
            buildSet {
                for (edge in graph.edges) {
                    if (edge.fromNoteId == selectedNoteId) add(edge.toNoteId)
                    if (edge.toNoteId == selectedNoteId) add(edge.fromNoteId)
                }
            }
        }
    }

    val labelStyle = MaterialTheme.typography.labelSmall
    val selectedLabelStyle = remember(labelStyle) {
        labelStyle.copy(fontWeight = FontWeight.SemiBold)
    }
    val labelMaxWidthPx = with(density) { NodeLabelMaxWidth.roundToPx() }
    val measuredLabels = remember(graph.nodes, untitledLabel, labelStyle, labelMaxWidthPx, textMeasurer) {
        val constraints = Constraints(maxWidth = labelMaxWidthPx)
        graph.nodes.associate { node ->
            val text = node.title.trim().ifEmpty { untitledLabel }
            node.noteId to textMeasurer.measure(
                text = text,
                style = labelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = constraints,
            )
        }
    }
    val measuredSelectedLabels = remember(graph.nodes, untitledLabel, selectedLabelStyle, labelMaxWidthPx, textMeasurer) {
        val constraints = Constraints(maxWidth = labelMaxWidthPx)
        graph.nodes.associate { node ->
            val text = node.title.trim().ifEmpty { untitledLabel }
            node.noteId to textMeasurer.measure(
                text = text,
                style = selectedLabelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = constraints,
            )
        }
    }

    val currentScale by rememberUpdatedState(scale)
    val currentPan by rememberUpdatedState(panOffset)
    val currentViewport by rememberUpdatedState(viewportSize)
    val currentNodes by rememberUpdatedState(positionedNodes)
    val currentOnTransform by rememberUpdatedState(onTransform)
    val currentOnNodeSelected by rememberUpdatedState(onNodeSelected)

    val hitPaddingPx = with(density) { HitPadding.toPx() }
    val minTouchRadiusPx = with(density) { MinScreenTouchRadius.toPx() }
    val dotGridSpacingPx = with(density) { DotGridSpacing.toPx() }
    val labelGapPx = with(density) { NodeLabelVerticalGap.toPx() }
    val arrowLengthPx = with(density) { ArrowHeadLength.toPx() }
    val arrowHalfWidthPx = with(density) { ArrowHeadHalfWidth.toPx() }
    val edgeWidthPx = with(density) { 1.2.dp.toPx() }
    val activeEdgeWidthPx = with(density) { 2.dp.toPx() }
    val nodeStrokeWidthPx = with(density) { 1.5.dp.toPx() }
    val focusStrokeWidthPx = with(density) { 2.2.dp.toPx() }

    val bgColor = PharosTheme.colors.surfaceSubtle.copy(alpha = 0.45f)
    val backdropColor = MaterialTheme.colorScheme.background.copy(alpha = LABEL_BACKDROP_ALPHA)
    val dotColor = PharosTheme.colors.hairline.copy(alpha = DOT_GRID_ALPHA)
    val primaryColor = MaterialTheme.colorScheme.primary
    val accentSoftColor = PharosTheme.colors.accentSoft
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outline
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .background(bgColor)
            .clipToBounds()
            .onSizeChanged { viewportSize = it }
            .semantics { contentDescription = graphCanvasDescription },
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val size = currentViewport
                        if (size.width <= 0 || size.height <= 0) return@detectTransformGestures
                        val prevScale = currentScale
                        val newScale = (prevScale * zoom).coerceIn(MIN_GRAPH_SCALE, MAX_GRAPH_SCALE)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val effectiveZoom = if (prevScale > 0f) newScale / prevScale else 1f
                        val centroidRel = centroid - center
                        val rawPan = (currentPan - centroidRel) * effectiveZoom + centroidRel + pan
                        val maxPanX = size.width * newScale * 0.75f
                        val maxPanY = size.height * newScale * 0.75f
                        val clampedPan = Offset(
                            x = rawPan.x.coerceIn(-maxPanX, maxPanX),
                            y = rawPan.y.coerceIn(-maxPanY, maxPanY),
                        )
                        currentOnTransform(newScale, clampedPan)
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { tapOffset ->
                        val size = currentViewport
                        if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val activeScale = currentScale
                        val activePan = currentPan
                        val graphPoint = center + (tapOffset - center - activePan) / activeScale
                        val hitNode = findHitNode(
                            nodes = currentNodes,
                            graphPoint = graphPoint,
                            scale = activeScale,
                            hitPaddingPx = hitPaddingPx,
                            minScreenTouchRadiusPx = minTouchRadiusPx,
                        )
                        currentOnNodeSelected(hitNode?.node?.noteId)
                    }
                },
        ) {
            if (positionedNodes.isEmpty()) return@Canvas

            val center = Offset(size.width / 2f, size.height / 2f)
            fun toScreen(point: Offset): Offset = center + (point - center) * scale + panOffset

            drawDotGrid(
                spacingPx = dotGridSpacingPx,
                dotColor = dotColor,
            )

            // Draw edges behind nodes.
            for (edge in graph.edges) {
                val from = nodeById[edge.fromNoteId] ?: continue
                val to = nodeById[edge.toNoteId] ?: continue
                val isHighlighted = selectedNoteId != null &&
                    (edge.fromNoteId == selectedNoteId || edge.toNoteId == selectedNoteId)
                val edgeColor = when {
                    isHighlighted -> primaryColor.copy(alpha = ACTIVE_EDGE_ALPHA)
                    selectedNoteId != null -> outlineColor.copy(alpha = INACTIVE_EDGE_ALPHA)
                    else -> outlineColor.copy(alpha = 0.72f)
                }
                val fromScreen = toScreen(from.center)
                val toScreenPt = toScreen(to.center)
                drawDirectedEdge(
                    start = fromScreen,
                    end = toScreenPt,
                    startRadiusPx = from.radiusPx * scale,
                    endRadiusPx = to.radiusPx * scale,
                    color = edgeColor,
                    strokeWidthPx = if (isHighlighted) activeEdgeWidthPx else edgeWidthPx,
                    drawArrow = isHighlighted,
                    arrowLengthPx = arrowLengthPx,
                    arrowHalfWidthPx = arrowHalfWidthPx,
                )
            }

            // Draw nodes.
            for (positioned in positionedNodes) {
                val nodeId = positioned.node.noteId
                val isSelected = nodeId == selectedNoteId
                val isFocus = nodeId == focusNoteId
                val isNeighbor = nodeId in neighborIds
                val screenPos = toScreen(positioned.center)
                val screenRadius = (positioned.radiusPx * scale).coerceAtLeast(8f)

                if (isSelected) {
                    drawCircle(
                        color = primaryColor.copy(alpha = HALO_ALPHA),
                        radius = screenRadius * 1.55f,
                        center = screenPos,
                    )
                }

                val fillColor = when {
                    isSelected -> primaryColor
                    isNeighbor -> accentSoftColor
                    else -> surfaceColor
                }
                val borderColor = when {
                    isSelected -> primaryColor
                    isFocus || isNeighbor -> primaryColor
                    else -> outlineColor
                }
                val borderWidth = if (isSelected || isFocus) focusStrokeWidthPx else nodeStrokeWidthPx

                drawCircle(
                    color = fillColor,
                    radius = screenRadius,
                    center = screenPos,
                )
                drawCircle(
                    color = borderColor,
                    radius = screenRadius,
                    center = screenPos,
                    style = Stroke(width = borderWidth),
                )
            }

            // Draw node labels on top with subtle translucent pill backdrop.
            for (positioned in positionedNodes) {
                val nodeId = positioned.node.noteId
                val isSelected = nodeId == selectedNoteId
                val isNeighbor = nodeId in neighborIds
                val layoutResult = if (isSelected) {
                    measuredSelectedLabels[nodeId]
                } else {
                    measuredLabels[nodeId]
                } ?: continue
                val screenPos = toScreen(positioned.center)
                val screenRadius = (positioned.radiusPx * scale).coerceAtLeast(8f)
                val textColor = when {
                    isSelected || isNeighbor -> onSurfaceColor
                    else -> onSurfaceVariantColor
                }
                drawNodeLabel(
                    layoutResult = layoutResult,
                    nodeCenter = screenPos,
                    nodeRadiusPx = screenRadius,
                    gapPx = labelGapPx,
                    textColor = textColor,
                    backdropColor = backdropColor,
                )
            }
        }

        if (showNoLinksHint) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = PharosSpacing.xs),
                shape = ControlChipShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Text(
                    text = stringResource(R.string.notes_graph_no_links_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        ) {
            Text(
                text = stringResource(R.string.notes_graph_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = PharosSpacing.xxs, vertical = PharosSpacing.xxs),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (showResetButton) {
                Surface(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget,
                        )
                        .clip(ControlChipShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.notes_graph_reset_view),
                            onClick = onResetTransform,
                        ),
                    shape = ControlChipShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CenterFocusWeak,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.notes_graph_reset_view),
                            style = MaterialTheme.typography.labelSmall,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedNodePreviewCard(
    note: NoteItem,
    incomingCount: Int,
    outgoingCount: Int,
    onOpenNote: () -> Unit,
) {
    val displayTitle = note.title.trim().ifEmpty { stringResource(R.string.notes_graph_untitled) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = GraphCardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
        ) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
            ) {
                DegreeCountPill(
                    label = stringResource(R.string.notes_graph_incoming_count, incomingCount),
                )
                DegreeCountPill(
                    label = stringResource(R.string.notes_graph_outgoing_count, outgoingCount),
                )
            }

            Button(
                onClick = onOpenNote,
                shape = ButtonShape,
                contentPadding = PaddingValues(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                modifier = Modifier
                    .align(Alignment.End)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.notes_graph_open_note),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(PREVIEW_BUTTON_ICON_SIZE_DP.dp),
                )
            }
        }
    }
}

@Composable
private fun DegreeCountPill(
    label: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(ControlChipShape)
            .background(PharosTheme.colors.accentSoft)
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = PharosTheme.colors.accentInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IncomingBacklinksSection(
    backlinks: List<NoteBacklink>,
    onOpenBacklink: (NoteBacklink) -> Unit,
) {
    val untitled = stringResource(R.string.notes_graph_untitled)
    PharosGroupedSection(
        title = stringResource(R.string.notes_graph_incoming_title, backlinks.size),
    ) {
        if (backlinks.isEmpty()) {
            EmptyLinkSectionRow(message = stringResource(R.string.notes_graph_no_incoming))
        } else {
            backlinks.forEachIndexed { index, backlink ->
                LinkItemRow(
                    title = backlink.sourceTitle.trim().ifEmpty { untitled },
                    subtitle = backlink.excerpt.takeIf { it.isNotBlank() },
                    isIncoming = true,
                    onClick = { onOpenBacklink(backlink) },
                )
                if (index < backlinks.lastIndex) {
                    PharosInsetDivider(startIndent = LinkRowDividerIndent)
                }
            }
        }
    }
}

@Composable
private fun OutgoingLinksSection(
    outgoingLinks: List<NoteItem>,
    onOpenLink: (NoteItem) -> Unit,
) {
    val untitled = stringResource(R.string.notes_graph_untitled)
    PharosGroupedSection(
        title = stringResource(R.string.notes_graph_outgoing_title, outgoingLinks.size),
    ) {
        if (outgoingLinks.isEmpty()) {
            EmptyLinkSectionRow(message = stringResource(R.string.notes_graph_no_outgoing))
        } else {
            outgoingLinks.forEachIndexed { index, target ->
                LinkItemRow(
                    title = target.title.trim().ifEmpty { untitled },
                    subtitle = extractFirstPreviewLine(target.contentMarkdown),
                    isIncoming = false,
                    onClick = { onOpenLink(target) },
                )
                if (index < outgoingLinks.lastIndex) {
                    PharosInsetDivider(startIndent = LinkRowDividerIndent)
                }
            }
        }
    }
}

@Composable
private fun LinkItemRow(
    title: String,
    subtitle: String?,
    isIncoming: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(LinkRowIconPlateSize)
                .clip(CircleShape)
                .background(PharosTheme.colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isIncoming) {
                    Icons.AutoMirrored.Rounded.ArrowBack
                } else {
                    Icons.AutoMirrored.Rounded.ArrowForward
                },
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(LinkRowIconSize),
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(LinkRowChevronSize),
        )
    }
}

@Composable
private fun EmptyLinkSectionRow(message: String) {
    Text(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.md),
    )
}

private fun DrawScope.drawDotGrid(
    spacingPx: Float,
    dotColor: Color,
) {
    if (spacingPx <= 0f) return
    val dotRadius = 1.dp.toPx()
    var x = spacingPx / 2f
    while (x < size.width) {
        var y = spacingPx / 2f
        while (y < size.height) {
            drawCircle(
                color = dotColor,
                radius = dotRadius,
                center = Offset(x, y),
            )
            y += spacingPx
        }
        x += spacingPx
    }
}

private fun DrawScope.drawDirectedEdge(
    start: Offset,
    end: Offset,
    startRadiusPx: Float,
    endRadiusPx: Float,
    color: Color,
    strokeWidthPx: Float,
    drawArrow: Boolean,
    arrowLengthPx: Float,
    arrowHalfWidthPx: Float,
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val dist = hypot(dx, dy)
    if (dist <= startRadiusPx + endRadiusPx + 2f) return

    val ux = dx / dist
    val uy = dy / dist
    val trimmedStart = Offset(start.x + ux * startRadiusPx, start.y + uy * startRadiusPx)
    val trimmedEnd = Offset(end.x - ux * (endRadiusPx + if (drawArrow) 2f else 0f), end.y - uy * (endRadiusPx + if (drawArrow) 2f else 0f))

    drawLine(
        color = color,
        start = trimmedStart,
        end = trimmedEnd,
        strokeWidth = strokeWidthPx,
        cap = StrokeCap.Round,
    )

    if (drawArrow) {
        val angle = atan2(uy, ux)
        val backX = trimmedEnd.x - cos(angle) * arrowLengthPx
        val backY = trimmedEnd.y - sin(angle) * arrowLengthPx
        val perpX = -sin(angle) * arrowHalfWidthPx
        val perpY = cos(angle) * arrowHalfWidthPx
        val arrowPath = Path().apply {
            moveTo(trimmedEnd.x, trimmedEnd.y)
            lineTo(backX + perpX, backY + perpY)
            lineTo(backX - perpX, backY - perpY)
            close()
        }
        drawPath(path = arrowPath, color = color)
    }
}

private fun DrawScope.drawNodeLabel(
    layoutResult: TextLayoutResult,
    nodeCenter: Offset,
    nodeRadiusPx: Float,
    gapPx: Float,
    textColor: Color,
    backdropColor: Color,
) {
    val textWidth = layoutResult.size.width.toFloat()
    val textHeight = layoutResult.size.height.toFloat()
    val topLeft = Offset(
        x = nodeCenter.x - textWidth / 2f,
        y = nodeCenter.y + nodeRadiusPx + gapPx,
    )
    val padH = 4.dp.toPx()
    val padV = 1.5.dp.toPx()
    drawRoundRect(
        color = backdropColor,
        topLeft = Offset(topLeft.x - padH, topLeft.y - padV),
        size = Size(textWidth + padH * 2f, textHeight + padV * 2f),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
    )
    drawText(
        textLayoutResult = layoutResult,
        color = textColor,
        topLeft = topLeft,
    )
}

private fun computeGraphLayout(
    graph: NoteGraph,
    focusNoteId: Long?,
    width: Float,
    height: Float,
    metrics: GraphNodeMetrics,
): List<PositionedGraphNode> {
    if (graph.nodes.isEmpty()) return emptyList()
    val center = Offset(width / 2f, height / 2f)
    val baseRadius = (min(width, height) * 0.36f).coerceAtLeast(36f)
    val nodeOrder = compareByDescending<NoteGraphNode> { it.linkCount }
        .thenBy { it.title.trim().lowercase(Locale.ROOT) }
        .thenBy { it.noteId }

    val sortedNodes = graph.nodes.sortedWith(nodeOrder)

    fun radiusFor(node: NoteGraphNode, isFocused: Boolean): Float {
        val linkBoost = node.linkCount.coerceIn(0, MAX_LINK_BOOST_DEGREE) * metrics.linkRadiusStepPx
        val focusBonus = if (isFocused) metrics.focusBonusPx else 0f
        return metrics.baseRadiusPx + linkBoost + focusBonus
    }

    if (sortedNodes.size == 1) {
        val single = sortedNodes.first()
        return listOf(PositionedGraphNode(single, center, radiusFor(single, single.noteId == focusNoteId)))
    }

    val focusNode = focusNoteId?.let { id -> sortedNodes.firstOrNull { it.noteId == id } }
    if (focusNode != null) {
        return layoutAroundFocus(
            focusNode = focusNode,
            allNodes = sortedNodes,
            edges = graph.edges,
            center = center,
            baseRadius = baseRadius,
            radiusFor = ::radiusFor,
        )
    }

    return layoutGlobalRings(
        sortedNodes = sortedNodes,
        center = center,
        baseRadius = baseRadius,
        radiusFor = ::radiusFor,
    )
}

private fun layoutAroundFocus(
    focusNode: NoteGraphNode,
    allNodes: List<NoteGraphNode>,
    edges: List<NoteGraphEdge>,
    center: Offset,
    baseRadius: Float,
    radiusFor: (NoteGraphNode, Boolean) -> Float,
): List<PositionedGraphNode> {
    val neighborIds = buildSet {
        for (edge in edges) {
            if (edge.fromNoteId == focusNode.noteId) add(edge.toNoteId)
            if (edge.toNoteId == focusNode.noteId) add(edge.fromNoteId)
        }
    }
    val neighbors = allNodes.filter { it.noteId in neighborIds }
    val others = allNodes.filter { it.noteId != focusNode.noteId && it.noteId !in neighborIds }

    val result = ArrayList<PositionedGraphNode>(allNodes.size)
    result.add(PositionedGraphNode(focusNode, center, radiusFor(focusNode, true)))

    val neighborRadius = if (others.isEmpty()) baseRadius * 0.86f else baseRadius * 0.56f
    result.addAll(placeOnRing(neighbors, center, neighborRadius, START_ANGLE_RAD) { radiusFor(it, false) })

    if (others.size <= OUTER_SPLIT_THRESHOLD) {
        val angleOffset = if (others.isNotEmpty()) START_ANGLE_RAD + PI / others.size else START_ANGLE_RAD
        result.addAll(placeOnRing(others, center, baseRadius * 1.04f, angleOffset) { radiusFor(it, false) })
    } else {
        val split = (others.size + 1) / 2
        val innerOuter = others.subList(0, split)
        val farOuter = others.subList(split, others.size)
        result.addAll(placeOnRing(innerOuter, center, baseRadius * 0.96f, START_ANGLE_RAD + 0.18) { radiusFor(it, false) })
        result.addAll(placeOnRing(farOuter, center, baseRadius * 1.28f, START_ANGLE_RAD + PI / farOuter.size) { radiusFor(it, false) })
    }

    return result
}

private fun layoutGlobalRings(
    sortedNodes: List<NoteGraphNode>,
    center: Offset,
    baseRadius: Float,
    radiusFor: (NoteGraphNode, Boolean) -> Float,
): List<PositionedGraphNode> {
    if (sortedNodes.size <= SINGLE_RING_THRESHOLD) {
        return placeOnRing(sortedNodes, center, baseRadius * 0.86f, START_ANGLE_RAD) { radiusFor(it, false) }
    }

    val hasHubs = sortedNodes.any { it.linkCount > 0 }
    val hubCount = if (hasHubs) min(GLOBAL_HUB_CAP, maxOf(1, sortedNodes.size / 3)) else 1
    val innerNodes = sortedNodes.subList(0, hubCount)
    val remainingNodes = sortedNodes.subList(hubCount, sortedNodes.size)

    val result = ArrayList<PositionedGraphNode>(sortedNodes.size)
    if (innerNodes.size == 1) {
        val hub = innerNodes.first()
        result.add(PositionedGraphNode(hub, center, radiusFor(hub, false)))
    } else {
        result.addAll(placeOnRing(innerNodes, center, baseRadius * 0.48f, START_ANGLE_RAD) { radiusFor(it, false) })
    }

    if (remainingNodes.size <= GLOBAL_DOUBLE_RING_THRESHOLD) {
        val angleOffset = START_ANGLE_RAD + PI / remainingNodes.size
        result.addAll(placeOnRing(remainingNodes, center, baseRadius * 0.96f, angleOffset) { radiusFor(it, false) })
    } else {
        val split = remainingNodes.size / 2
        val midRing = remainingNodes.subList(0, split)
        val outerRing = remainingNodes.subList(split, remainingNodes.size)
        result.addAll(placeOnRing(midRing, center, baseRadius * 0.88f, START_ANGLE_RAD + 0.16) { radiusFor(it, false) })
        result.addAll(placeOnRing(outerRing, center, baseRadius * 1.24f, START_ANGLE_RAD + PI / outerRing.size) { radiusFor(it, false) })
    }

    return result
}

private fun placeOnRing(
    nodes: List<NoteGraphNode>,
    center: Offset,
    ringRadius: Float,
    startAngleRad: Double,
    radiusProvider: (NoteGraphNode) -> Float,
): List<PositionedGraphNode> {
    if (nodes.isEmpty()) return emptyList()
    val step = TWO_PI / nodes.size
    return nodes.mapIndexed { index, node ->
        val angle = startAngleRad + step * index
        val pos = Offset(
            x = center.x + (cos(angle) * ringRadius).toFloat(),
            y = center.y + (sin(angle) * ringRadius).toFloat(),
        )
        PositionedGraphNode(node, pos, radiusProvider(node))
    }
}

private fun findHitNode(
    nodes: List<PositionedGraphNode>,
    graphPoint: Offset,
    scale: Float,
    hitPaddingPx: Float,
    minScreenTouchRadiusPx: Float,
): PositionedGraphNode? {
    val safeScale = scale.coerceAtLeast(MIN_GRAPH_SCALE)
    val minGraphTouchRadius = minScreenTouchRadiusPx / safeScale
    var bestMatch: PositionedGraphNode? = null
    var bestDistance = Float.MAX_VALUE

    for (positioned in nodes) {
        val distance = hypot(
            graphPoint.x - positioned.center.x,
            graphPoint.y - positioned.center.y,
        )
        val hitRadius = maxOf(positioned.radiusPx + hitPaddingPx / safeScale, minGraphTouchRadius)
        if (distance <= hitRadius && distance < bestDistance) {
            bestDistance = distance
            bestMatch = positioned
        }
    }

    return bestMatch
}

private fun extractFirstPreviewLine(markdown: String): String? {
    return markdown
        .lineSequence()
        .map { line -> line.trim().trimStart('#', '>', '-', '*', ' ') }
        .firstOrNull { it.isNotEmpty() }
}
