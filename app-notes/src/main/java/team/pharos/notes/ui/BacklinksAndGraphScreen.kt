package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CenterFocusWeak
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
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
import team.pharos.notes.core.MAX_EDGE_RELATION_LABEL_LENGTH
import team.pharos.notes.core.NoteBacklink
import team.pharos.notes.core.NoteEdgeStyle
import team.pharos.notes.core.NoteGraph
import team.pharos.notes.core.NoteGraphEdge
import team.pharos.notes.core.NoteGraphNode
import team.pharos.notes.core.NoteItem
import team.pharos.notes.core.NoteLinkColorMode
import team.pharos.notes.core.NoteLinkColorPreset
import team.pharos.notes.core.NoteLinkColorState
import team.pharos.notes.core.Notebook
import team.pharos.notes.core.WikilinkParser
import team.pharos.notes.core.edgeLookupKeys
import team.pharos.notes.core.findCustomEdgeStyle
import team.pharos.notes.core.normalizeLinkTag
import team.pharos.notes.core.preferredEdgeKey
import team.pharos.notes.core.resolveEdgeStyle
import team.pharos.notes.core.sanitizeRelationLabel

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
private const val FILTERED_OUT_EDGE_ALPHA = 0.14f
private const val ACTIVE_EDGE_ALPHA = 0.90f
private const val HALO_ALPHA = 0.22f
private const val LABEL_BACKDROP_ALPHA = 1f
private const val DOT_GRID_ALPHA = 0.55f
private const val PREVIEW_BUTTON_ICON_SIZE_DP = 18
private const val MAX_LEGEND_TAGS = 12
private const val MAX_LEGEND_NOTEBOOKS = 8

private val HairlineWidth = 0.5.dp
private val GraphCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ControlChipShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ButtonShape = RoundedCornerShape(PharosCornerRadius.control)
private val CompactGraphHeight = 276.dp
private val ExpandedGraphHeight = 360.dp
private val DotGridSpacing = 28.dp
private val NodeLabelMaxWidth = 104.dp
private val EdgeLabelMaxWidth = 120.dp
private val NodeLabelVerticalGap = 6.dp
private val HitPadding = 12.dp
private val MinScreenTouchRadius = 24.dp
private val EdgeHitTolerance = 18.dp
private val LegendDotSize = 8.dp
private val LegendLineWidth = 14.dp
private val LegendLineHeight = 2.dp
private val LinkRowIconPlateSize = 32.dp
private val LinkRowIconSize = 16.dp
private val LinkRowChevronSize = 18.dp
private val LinkRowDividerIndent = 60.dp
private val ArrowHeadLength = 7.dp
private val ArrowHeadHalfWidth = 3.5.dp
private val SwatchSize = 36.dp
private val RowColorDotSize = 14.dp

private data class EditingEdgeTarget(
    val fromNoteId: Long,
    val toNoteId: Long,
    val fromTitle: String,
    val toTitle: String,
    val preferredKey: String,
    val allKeys: List<String>,
    val initialColorArgb: Int,
    val initialLabel: String,
)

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

private data class PreparedGraphEdge(
    val edge: NoteGraphEdge,
    val from: PositionedGraphNode,
    val to: PositionedGraphNode,
    val baseDist: Float,
    val ux: Float,
    val uy: Float,
    val arrowBackDx: Float,
    val arrowBackDy: Float,
    val arrowPerpX: Float,
    val arrowPerpY: Float,
    val filteredOutColor: Color,
    val filterMatchColor: Color,
    val activeColor: Color,
    val dimmedColor: Color,
    val defaultColor: Color,
    val pillAccentColor: Color,
    val pillBorderColor: Color,
    val edgeLabelLayout: TextLayoutResult?,
    val edgeLabelPillSize: Size,
    val edgeLabelCornerRadius: CornerRadius,
)

private data class PreparedGraphNode(
    val positioned: PositionedGraphNode,
    val isSelected: Boolean,
    val isFocus: Boolean,
    val isNeighbor: Boolean,
    val labelLayout: TextLayoutResult?,
)

private data class PreparedGraphGeometry(
    val positionedNodes: List<PositionedGraphNode>,
    val nodeById: Map<Long, PositionedGraphNode>,
    val preparedEdges: List<PreparedGraphEdge>,
)

@Composable
fun BacklinksAndGraphScreen(
    notes: List<NoteItem>,
    focusNote: NoteItem? = null,
    onOpenNote: (NoteItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    notebooks: List<Notebook> = emptyList(),
    linkColorState: NoteLinkColorState = NoteLinkColorState(),
    onLinkColorModeChange: (NoteLinkColorMode) -> Unit = {},
    onSaveEdgeStyle: (edgeKey: String, colorArgb: Int, relationLabel: String) -> Unit = { _, _, _ -> },
    onResetEdgeStyle: (edgeKeys: List<String>) -> Unit = {},
    onSaveTagColor: (tag: String, colorArgb: Int) -> Unit = { _, _ -> },
    onResetTagColor: (tag: String) -> Unit = {},
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val isRussian = remember(configuration) {
        val locale = configuration.locales.get(0) ?: Locale.getDefault()
        locale.language.equals("ru", ignoreCase = true)
    }
    val untitledLabel = stringResource(R.string.notes_graph_untitled)

    val rawGraph = remember(notes) { WikilinkParser.buildLocalGraph(notes) }
    val eligibleNotesById = remember(notes) {
        notes
            .asSequence()
            .filter { !it.isTrashed && !it.isLocked }
            .associateBy { it.id }
    }
    val notebookColorById = remember(notebooks) {
        notebooks.associate { it.id to it.colorArgb }
    }
    val resolvedFocusId = remember(focusNote?.id, eligibleNotesById) {
        focusNote?.id?.takeIf { it in eligibleNotesById }
    }
    var selectedNoteId by remember(resolvedFocusId) { mutableStateOf(resolvedFocusId) }
    var highlightedPresetColor by remember { mutableStateOf<Int?>(null) }
    var editingEdge by remember { mutableStateOf<EditingEdgeTarget?>(null) }
    var editingTag by remember { mutableStateOf<String?>(null) }

    val activeNote = remember(selectedNoteId, resolvedFocusId, eligibleNotesById) {
        selectedNoteId?.let { eligibleNotesById[it] } ?: resolvedFocusId?.let { eligibleNotesById[it] }
    }
    val activeNoteId = activeNote?.id

    val edgePairsSet = remember(rawGraph.edges) {
        rawGraph.edges.mapTo(HashSet()) { it.fromNoteId to it.toNoteId }
    }

    val graph = remember(
        rawGraph,
        eligibleNotesById,
        notebookColorById,
        linkColorState,
        activeNoteId,
        edgePairsSet,
    ) {
        val styledEdges = rawGraph.edges.map { edge ->
            val fromNote = eligibleNotesById[edge.fromNoteId]
            val toNote = eligibleNotesById[edge.toNoteId]
            val directionColor = when {
                activeNoteId == null -> NoteLinkColorPreset.SLATE.colorArgb
                edge.fromNoteId == activeNoteId && edge.toNoteId == activeNoteId -> 0
                edge.fromNoteId == activeNoteId && (edge.toNoteId to edge.fromNoteId) in edgePairsSet ->
                    NoteLinkColorPreset.TEAL.colorArgb
                edge.toNoteId == activeNoteId && (edge.toNoteId to edge.fromNoteId) in edgePairsSet ->
                    NoteLinkColorPreset.TEAL.colorArgb
                edge.toNoteId == activeNoteId -> NoteLinkColorPreset.COBALT.colorArgb
                edge.fromNoteId == activeNoteId -> NoteLinkColorPreset.AMBER.colorArgb
                else -> 0
            }
            val resolved = resolveEdgeStyle(
                edge = edge,
                sourceTags = fromNote?.tags.orEmpty(),
                targetTags = toNote?.tags.orEmpty(),
                sourceNotebookColor = fromNote?.let { notebookColorById[it.notebookId] } ?: 0,
                customEdgeStyles = linkColorState.edgeStyles,
                tagColors = linkColorState.tagColors,
                mode = linkColorState.mode,
                sourceUid = fromNote?.uid,
                targetUid = toNote?.uid,
                directionColorArgb = directionColor,
            )
            edge.copy(
                colorArgb = resolved.colorArgb,
                relationLabel = resolved.relationLabel,
            )
        }
        rawGraph.copy(edges = styledEdges)
    }

    val edgeByEndpoints = remember(graph.edges) {
        graph.edges.associateBy { it.fromNoteId to it.toNoteId }
    }

    val graphTags = remember(eligibleNotesById, linkColorState.tagColors) {
        buildList {
            val seen = LinkedHashSet<String>()
            for (note in eligibleNotesById.values) {
                for (tag in note.tags) {
                    val norm = normalizeLinkTag(tag)
                    if (norm.isNotEmpty() && seen.add(norm)) add(norm)
                }
            }
            for (tag in linkColorState.tagColors.keys) {
                val norm = normalizeLinkTag(tag)
                if (norm.isNotEmpty() && seen.add(norm)) add(norm)
            }
        }.sorted().take(MAX_LEGEND_TAGS)
    }

    val openEdgePicker: (Long, Long) -> Unit = { fromId, toId ->
        val fromNote = eligibleNotesById[fromId]
        val toNote = eligibleNotesById[toId]
        val custom = findCustomEdgeStyle(
            fromNoteId = fromId,
            toNoteId = toId,
            customEdgeStyles = linkColorState.edgeStyles,
            sourceUid = fromNote?.uid,
            targetUid = toNote?.uid,
        )
        val resolvedEdge = edgeByEndpoints[fromId to toId]
        haptics.tick()
        editingEdge = EditingEdgeTarget(
            fromNoteId = fromId,
            toNoteId = toId,
            fromTitle = fromNote?.title?.trim()?.ifEmpty { untitledLabel } ?: untitledLabel,
            toTitle = toNote?.title?.trim()?.ifEmpty { untitledLabel } ?: untitledLabel,
            preferredKey = preferredEdgeKey(fromId, toId, fromNote?.uid, toNote?.uid),
            allKeys = edgeLookupKeys(fromId, toId, fromNote?.uid, toNote?.uid),
            initialColorArgb = custom?.colorArgb?.takeIf { it != 0 } ?: resolvedEdge?.colorArgb ?: 0,
            initialLabel = custom?.relationLabel ?: resolvedEdge?.relationLabel.orEmpty(),
        )
    }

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
    val isTransformed by remember {
        derivedStateOf {
            kotlin.math.abs(scale - 1f) > GRAPH_EPSILON ||
                hypot(panOffset.x, panOffset.y) > 2f
        }
    }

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

        GraphColorModeAndLegend(
            mode = linkColorState.mode,
            highlightedPresetColor = highlightedPresetColor,
            graphTags = graphTags,
            tagColors = linkColorState.tagColors,
            notebooks = notebooks,
            isRussian = isRussian,
            onSelectMode = { nextMode ->
                haptics.tick()
                highlightedPresetColor = null
                onLinkColorModeChange(nextMode)
            },
            onTogglePresetFilter = { colorArgb ->
                haptics.tick()
                highlightedPresetColor = if (highlightedPresetColor == colorArgb) null else colorArgb
            },
            onTagClick = { tag ->
                haptics.tick()
                editingTag = tag
            },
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
            highlightedPresetColor = highlightedPresetColor,
            mode = linkColorState.mode,
            edgeStyles = linkColorState.edgeStyles,
            scaleProvider = { scale },
            panOffsetProvider = { panOffset },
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
            onEdgeTapped = { tappedEdge ->
                openEdgePicker(tappedEdge.fromNoteId, tappedEdge.toNoteId)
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
                item(key = "selected_preview", contentType = "selected_preview") {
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

                item(key = "incoming_backlinks", contentType = "incoming_backlinks") {
                    IncomingBacklinksSection(
                        backlinks = incomingBacklinks,
                        targetNoteId = activeNote.id,
                        edgeByEndpoints = edgeByEndpoints,
                        isRussian = isRussian,
                        onOpenBacklink = { backlink ->
                            eligibleNotesById[backlink.sourceNoteId]?.let { source ->
                                haptics.tick()
                                onOpenNote(source)
                            }
                        },
                        onEditEdge = { backlink ->
                            openEdgePicker(backlink.sourceNoteId, activeNote.id)
                        },
                    )
                }

                item(key = "outgoing_links", contentType = "outgoing_links") {
                    OutgoingLinksSection(
                        outgoingLinks = outgoingLinks,
                        sourceNoteId = activeNote.id,
                        edgeByEndpoints = edgeByEndpoints,
                        isRussian = isRussian,
                        onOpenLink = { target ->
                            haptics.tick()
                            onOpenNote(target)
                        },
                        onEditEdge = { target ->
                            openEdgePicker(activeNote.id, target.id)
                        },
                    )
                }

                item(key = "bottom_spacer", contentType = "spacer") {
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

    editingEdge?.let { target ->
        LinkColorAndLabelDialog(
            target = target,
            isRussian = isRussian,
            onSave = { colorArgb, relationLabel ->
                onSaveEdgeStyle(target.preferredKey, colorArgb, sanitizeRelationLabel(relationLabel))
                editingEdge = null
            },
            onReset = {
                onResetEdgeStyle(target.allKeys)
                editingEdge = null
            },
            onDismiss = { editingEdge = null },
        )
    }

    editingTag?.let { tag ->
        TagLinkColorDialog(
            tag = tag,
            initialColorArgb = linkColorState.tagColors[tag] ?: 0,
            isRussian = isRussian,
            onSave = { colorArgb ->
                onSaveTagColor(tag, colorArgb)
                editingTag = null
            },
            onReset = {
                onResetTagColor(tag)
                editingTag = null
            },
            onDismiss = { editingTag = null },
        )
    }
}

@Composable
private fun GraphColorModeAndLegend(
    mode: NoteLinkColorMode,
    highlightedPresetColor: Int?,
    graphTags: List<String>,
    tagColors: Map<String, Int>,
    notebooks: List<Notebook>,
    isRussian: Boolean,
    onSelectMode: (NoteLinkColorMode) -> Unit,
    onTogglePresetFilter: (Int) -> Unit,
    onTagClick: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.md,
                bottom = PharosSpacing.xs,
            ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NoteLinkColorMode.entries.forEach { candidate ->
                val isSelected = candidate == mode
                Surface(
                    modifier = Modifier
                        .clip(ControlChipShape)
                        .clickable(role = Role.Tab, onClick = { onSelectMode(candidate) })
                        .semantics { selected = isSelected },
                    shape = ControlChipShape,
                    color = if (isSelected) {
                        PharosTheme.colors.accentSoft
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        width = if (isSelected) 1.dp else HairlineWidth,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            PharosTheme.colors.hairline
                        },
                    ),
                ) {
                    Text(
                        text = candidate.label(isRussian),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isSelected) {
                            PharosTheme.colors.accentInk
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                    )
                }
            }
        }

        when (mode) {
            NoteLinkColorMode.DIRECTION -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                ) {
                    LegendDotPill(
                        colorArgb = NoteLinkColorPreset.COBALT.colorArgb,
                        label = if (isRussian) "Входящие" else "Incoming",
                        isSelected = highlightedPresetColor == NoteLinkColorPreset.COBALT.colorArgb,
                        onClick = { onTogglePresetFilter(NoteLinkColorPreset.COBALT.colorArgb) },
                    )
                    LegendDotPill(
                        colorArgb = NoteLinkColorPreset.AMBER.colorArgb,
                        label = if (isRussian) "Исходящие" else "Outgoing",
                        isSelected = highlightedPresetColor == NoteLinkColorPreset.AMBER.colorArgb,
                        onClick = { onTogglePresetFilter(NoteLinkColorPreset.AMBER.colorArgb) },
                    )
                    LegendDotPill(
                        colorArgb = NoteLinkColorPreset.TEAL.colorArgb,
                        label = if (isRussian) "Взаимные" else "Mutual",
                        isSelected = highlightedPresetColor == NoteLinkColorPreset.TEAL.colorArgb,
                        onClick = { onTogglePresetFilter(NoteLinkColorPreset.TEAL.colorArgb) },
                    )
                }
            }

            NoteLinkColorMode.BY_NOTEBOOK -> {
                val visibleNotebooks = notebooks.take(MAX_LEGEND_NOTEBOOKS)
                if (visibleNotebooks.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                    ) {
                        visibleNotebooks.forEach { notebook ->
                            LegendDotPill(
                                colorArgb = notebook.colorArgb,
                                label = notebook.name,
                                isSelected = highlightedPresetColor == notebook.colorArgb,
                                onClick = { onTogglePresetFilter(notebook.colorArgb) },
                            )
                        }
                    }
                }
            }

            NoteLinkColorMode.CUSTOM_OR_TAG,
            NoteLinkColorMode.BY_TAG,
            -> {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                ) {
                    NoteLinkColorPreset.entries.forEach { preset ->
                        LegendDotPill(
                            colorArgb = preset.colorArgb,
                            label = preset.label(isRussian),
                            isSelected = highlightedPresetColor == preset.colorArgb,
                            onClick = { onTogglePresetFilter(preset.colorArgb) },
                        )
                    }
                }
                if (graphTags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                    ) {
                        graphTags.forEach { tag ->
                            val dotColor = tagColors[tag] ?: 0
                            LegendDotPill(
                                colorArgb = dotColor,
                                label = "#$tag",
                                isSelected = false,
                                onClick = { onTagClick(tag) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDotPill(
    colorArgb: Int,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val dotColor = if (colorArgb != 0) Color(colorArgb) else MaterialTheme.colorScheme.outline
    Surface(
        modifier = Modifier
            .clip(ControlChipShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { selected = isSelected },
        shape = ControlChipShape,
        color = if (isSelected && colorArgb != 0) {
            dotColor.copy(alpha = 0.16f)
        } else {
            PharosTheme.colors.surfaceSubtle.copy(alpha = 0.72f)
        },
        border = BorderStroke(
            width = if (isSelected) 1.dp else HairlineWidth,
            color = if (isSelected) dotColor else PharosTheme.colors.hairline,
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(LegendDotSize)
                    .clip(CircleShape)
                    .then(
                        if (colorArgb != 0) {
                            Modifier.background(dotColor)
                        } else {
                            Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        }
                    ),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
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
                    maxLines = 2,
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
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun InteractiveNoteGraphViewport(
    graph: NoteGraph,
    focusNoteId: Long?,
    selectedNoteId: Long?,
    highlightedPresetColor: Int?,
    mode: NoteLinkColorMode,
    edgeStyles: Map<String, NoteEdgeStyle>,
    scaleProvider: () -> Float,
    panOffsetProvider: () -> Offset,
    showResetButton: Boolean,
    showNoLinksHint: Boolean,
    onTransform: (newScale: Float, newPan: Offset) -> Unit,
    onResetTransform: () -> Unit,
    onNodeSelected: (Long?) -> Unit,
    onEdgeTapped: (NoteGraphEdge) -> Unit,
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

    val hitPaddingPx = remember(density) { with(density) { HitPadding.toPx() } }
    val minTouchRadiusPx = remember(density) { with(density) { MinScreenTouchRadius.toPx() } }
    val edgeHitTolerancePx = remember(density) { with(density) { EdgeHitTolerance.toPx() } }
    val dotGridSpacingPx = remember(density) { with(density) { DotGridSpacing.toPx() } }
    val dotRadiusPx = remember(density) { with(density) { 1.dp.toPx() } }
    val labelGapPx = remember(density) { with(density) { NodeLabelVerticalGap.toPx() } }
    val arrowLengthPx = remember(density) { with(density) { ArrowHeadLength.toPx() } }
    val arrowHalfWidthPx = remember(density) { with(density) { ArrowHeadHalfWidth.toPx() } }
    val edgeWidthPx = remember(density) { with(density) { 1.2.dp.toPx() } }
    val activeEdgeWidthPx = remember(density) { with(density) { 2.dp.toPx() } }
    val nodeStrokeWidthPx = remember(density) { with(density) { 1.5.dp.toPx() } }
    val focusStrokeWidthPx = remember(density) { with(density) { 2.2.dp.toPx() } }
    val edgeLabelPadHPx = remember(density) { with(density) { 5.dp.toPx() } }
    val edgeLabelPadVPx = remember(density) { with(density) { 2.dp.toPx() } }
    val edgeLabelBorderWidthPx = remember(density) { with(density) { 0.75.dp.toPx() } }
    val nodeLabelPadHPx = remember(density) { with(density) { 4.dp.toPx() } }
    val nodeLabelPadVPx = remember(density) { with(density) { 1.5.dp.toPx() } }
    val nodeLabelCornerRadiusPx = remember(density) { with(density) { 4.dp.toPx() } }

    // Hoisted DrawScope allocations — zero object creation inside 120Hz draw frames.
    val reusableArrowPath = remember { Path() }
    val nodeBorderStroke = remember(nodeStrokeWidthPx) { Stroke(width = nodeStrokeWidthPx) }
    val focusBorderStroke = remember(focusStrokeWidthPx) { Stroke(width = focusStrokeWidthPx) }
    val edgeLabelBorderStroke = remember(edgeLabelBorderWidthPx) { Stroke(width = edgeLabelBorderWidthPx) }
    val nodeLabelCornerRadius = remember(nodeLabelCornerRadiusPx) {
        CornerRadius(nodeLabelCornerRadiusPx, nodeLabelCornerRadiusPx)
    }

    val rawSurfaceSubtle = PharosTheme.colors.surfaceSubtle
    val rawBackground = MaterialTheme.colorScheme.background
    val rawHairline = PharosTheme.colors.hairline
    val primaryColor = MaterialTheme.colorScheme.primary
    val accentSoftColor = PharosTheme.colors.accentSoft
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outline
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant

    val bgColor = remember(rawSurfaceSubtle) { rawSurfaceSubtle.copy(alpha = 0.45f) }
    val backdropColor = remember(rawBackground) { rawBackground.copy(alpha = LABEL_BACKDROP_ALPHA) }
    val dotColor = remember(rawHairline) { rawHairline.copy(alpha = DOT_GRID_ALPHA) }
    val edgeLabelBackdropColor = remember(surfaceColor) { surfaceColor.copy(alpha = 0.92f) }
    val haloColor = remember(primaryColor) { primaryColor.copy(alpha = HALO_ALPHA) }

    val labelStyle = MaterialTheme.typography.labelSmall
    val selectedLabelStyle = remember(labelStyle) {
        labelStyle.copy(fontWeight = FontWeight.SemiBold)
    }
    val edgeLabelStyle = remember(labelStyle) {
        labelStyle.copy(fontWeight = FontWeight.Medium)
    }
    val labelMaxWidthPx = remember(density) { with(density) { NodeLabelMaxWidth.roundToPx() } }
    val edgeLabelMaxWidthPx = remember(density) { with(density) { EdgeLabelMaxWidth.roundToPx() } }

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

    val measuredEdgeLabels = remember(graph.edges, edgeLabelStyle, edgeLabelMaxWidthPx, textMeasurer) {
        val constraints = Constraints(maxWidth = edgeLabelMaxWidthPx)
        buildMap {
            for (edge in graph.edges) {
                if (edge.relationLabel.isNotBlank()) {
                    put(
                        edge.fromNoteId to edge.toNoteId,
                        textMeasurer.measure(
                            text = edge.relationLabel,
                            style = edgeLabelStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            constraints = constraints,
                        ),
                    )
                }
            }
        }
    }

    val graphGeometry = remember(
        graph,
        viewportSize,
        mode,
        edgeStyles,
        focusNoteId,
        nodeMetrics,
        arrowLengthPx,
        arrowHalfWidthPx,
        primaryColor,
        outlineColor,
        measuredEdgeLabels,
        edgeLabelPadHPx,
        edgeLabelPadVPx,
    ) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) {
            PreparedGraphGeometry(emptyList(), emptyMap(), emptyList())
        } else {
            val positionedNodes = computeGraphLayout(
                graph = graph,
                focusNoteId = focusNoteId,
                width = viewportSize.width.toFloat(),
                height = viewportSize.height.toFloat(),
                metrics = nodeMetrics,
            )
            val nodeById = HashMap<Long, PositionedGraphNode>(positionedNodes.size)
            for (i in positionedNodes.indices) {
                val p = positionedNodes[i]
                nodeById[p.node.noteId] = p
            }
            val preparedEdges = ArrayList<PreparedGraphEdge>(graph.edges.size)
            for (i in graph.edges.indices) {
                val edge = graph.edges[i]
                val from = nodeById[edge.fromNoteId] ?: continue
                val to = nodeById[edge.toNoteId] ?: continue
                val dx = to.center.x - from.center.x
                val dy = to.center.y - from.center.y
                val baseDist = hypot(dx, dy)
                val ux = if (baseDist > 0.0001f) dx / baseDist else 0f
                val uy = if (baseDist > 0.0001f) dy / baseDist else 0f
                val angle = atan2(uy, ux)
                val cosA = cos(angle).toFloat()
                val sinA = sin(angle).toFloat()
                val hasCustomColor = edge.colorArgb != 0
                val baseEdgeColor = if (hasCustomColor) Color(edge.colorArgb) else null
                val pillAccent = baseEdgeColor ?: primaryColor
                val layout = if (edge.relationLabel.isNotBlank()) {
                    measuredEdgeLabels[edge.fromNoteId to edge.toNoteId]
                } else {
                    null
                }
                val pillSize = if (layout != null) {
                    Size(
                        width = layout.size.width.toFloat() + edgeLabelPadHPx * 2f,
                        height = layout.size.height.toFloat() + edgeLabelPadVPx * 2f,
                    )
                } else {
                    Size.Zero
                }
                val cornerRadius = if (layout != null) {
                    CornerRadius(pillSize.height / 2f, pillSize.height / 2f)
                } else {
                    CornerRadius.Zero
                }
                preparedEdges.add(
                    PreparedGraphEdge(
                        edge = edge,
                        from = from,
                        to = to,
                        baseDist = baseDist,
                        ux = ux,
                        uy = uy,
                        arrowBackDx = cosA * arrowLengthPx,
                        arrowBackDy = sinA * arrowLengthPx,
                        arrowPerpX = -sinA * arrowHalfWidthPx,
                        arrowPerpY = cosA * arrowHalfWidthPx,
                        filteredOutColor = (baseEdgeColor ?: outlineColor).copy(alpha = FILTERED_OUT_EDGE_ALPHA),
                        filterMatchColor = (baseEdgeColor ?: primaryColor).copy(alpha = 0.95f),
                        activeColor = (baseEdgeColor ?: primaryColor).copy(alpha = ACTIVE_EDGE_ALPHA),
                        dimmedColor = (baseEdgeColor ?: outlineColor).copy(
                            alpha = if (hasCustomColor) 0.52f else INACTIVE_EDGE_ALPHA,
                        ),
                        defaultColor = (baseEdgeColor ?: outlineColor).copy(
                            alpha = if (hasCustomColor) 0.84f else 0.72f,
                        ),
                        pillAccentColor = pillAccent,
                        pillBorderColor = pillAccent.copy(alpha = 0.45f),
                        edgeLabelLayout = layout,
                        edgeLabelPillSize = pillSize,
                        edgeLabelCornerRadius = cornerRadius,
                    ),
                )
            }
            PreparedGraphGeometry(positionedNodes, nodeById, preparedEdges)
        }
    }

    val positionedNodes = graphGeometry.positionedNodes
    val nodeById = graphGeometry.nodeById
    val preparedEdges = graphGeometry.preparedEdges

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

    val preparedNodes = remember(
        positionedNodes,
        selectedNoteId,
        focusNoteId,
        neighborIds,
        measuredLabels,
        measuredSelectedLabels,
    ) {
        ArrayList<PreparedGraphNode>(positionedNodes.size).also { out ->
            for (i in positionedNodes.indices) {
                val p = positionedNodes[i]
                val nodeId = p.node.noteId
                val isSelected = nodeId == selectedNoteId
                out.add(
                    PreparedGraphNode(
                        positioned = p,
                        isSelected = isSelected,
                        isFocus = nodeId == focusNoteId,
                        isNeighbor = nodeId in neighborIds,
                        labelLayout = if (isSelected) measuredSelectedLabels[nodeId] else measuredLabels[nodeId],
                    ),
                )
            }
        }
    }

    val currentScaleProvider by rememberUpdatedState(scaleProvider)
    val currentPanProvider by rememberUpdatedState(panOffsetProvider)
    val currentViewport by rememberUpdatedState(viewportSize)
    val currentNodes by rememberUpdatedState(positionedNodes)
    val currentNodeById by rememberUpdatedState(nodeById)
    val currentEdges by rememberUpdatedState(graph.edges)
    val currentOnTransform by rememberUpdatedState(onTransform)
    val currentOnNodeSelected by rememberUpdatedState(onNodeSelected)
    val currentOnEdgeTapped by rememberUpdatedState(onEdgeTapped)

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
                        val prevScale = currentScaleProvider()
                        val newScale = (prevScale * zoom).coerceIn(MIN_GRAPH_SCALE, MAX_GRAPH_SCALE)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val effectiveZoom = if (prevScale > 0f) newScale / prevScale else 1f
                        val centroidRel = centroid - center
                        val rawPan = (currentPanProvider() - centroidRel) * effectiveZoom + centroidRel + pan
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
                        val activeScale = currentScaleProvider()
                        val activePan = currentPanProvider()
                        val graphPoint = center + (tapOffset - center - activePan) / activeScale
                        val hitNode = findHitNode(
                            nodes = currentNodes,
                            graphPoint = graphPoint,
                            scale = activeScale,
                            hitPaddingPx = hitPaddingPx,
                            minScreenTouchRadiusPx = minTouchRadiusPx,
                        )
                        if (hitNode != null) {
                            currentOnNodeSelected(hitNode.node.noteId)
                        } else {
                            val hitEdge = findHitEdge(
                                edges = currentEdges,
                                nodeById = currentNodeById,
                                tapScreenOffset = tapOffset,
                                center = center,
                                scale = activeScale,
                                pan = activePan,
                                tolerancePx = edgeHitTolerancePx,
                            )
                            if (hitEdge != null) {
                                currentOnEdgeTapped(hitEdge)
                            } else {
                                currentOnNodeSelected(null)
                            }
                        }
                    }
                },
        ) {
            if (preparedNodes.isEmpty()) return@Canvas

            val activeScale = scaleProvider()
            val activePan = panOffsetProvider()
            val centerX = size.width / 2f
            val centerY = size.height / 2f

            drawDotGrid(
                spacingPx = dotGridSpacingPx,
                dotRadiusPx = dotRadiusPx,
                dotColor = dotColor,
            )

            // Draw edges behind nodes.
            val hasPresetFilter = highlightedPresetColor != null
            val hasSelection = selectedNoteId != null
            for (i in preparedEdges.indices) {
                val prepared = preparedEdges[i]
                val edge = prepared.edge
                val isHighlighted = hasSelection &&
                    (edge.fromNoteId == selectedNoteId || edge.toNoteId == selectedNoteId)
                val matchesFilter = !hasPresetFilter || edge.colorArgb == highlightedPresetColor
                val edgeColor = when {
                    !matchesFilter -> prepared.filteredOutColor
                    hasPresetFilter -> prepared.filterMatchColor
                    isHighlighted -> prepared.activeColor
                    hasSelection -> prepared.dimmedColor
                    else -> prepared.defaultColor
                }
                val fromCenter = prepared.from.center
                val toCenter = prepared.to.center
                val fromScreenX = centerX + (fromCenter.x - centerX) * activeScale + activePan.x
                val fromScreenY = centerY + (fromCenter.y - centerY) * activeScale + activePan.y
                val toScreenX = centerX + (toCenter.x - centerX) * activeScale + activePan.x
                val toScreenY = centerY + (toCenter.y - centerY) * activeScale + activePan.y
                val strokeWidth = when {
                    hasPresetFilter && matchesFilter -> activeEdgeWidthPx * 1.15f
                    isHighlighted -> activeEdgeWidthPx
                    else -> edgeWidthPx
                }
                drawPreparedDirectedEdge(
                    prepared = prepared,
                    fromScreenX = fromScreenX,
                    fromScreenY = fromScreenY,
                    toScreenX = toScreenX,
                    toScreenY = toScreenY,
                    scale = activeScale,
                    color = edgeColor,
                    strokeWidthPx = strokeWidth,
                    drawArrow = isHighlighted || (hasPresetFilter && matchesFilter),
                    reusableArrowPath = reusableArrowPath,
                )
            }

            // Draw relation labels on selected/active edges (subtle pill at midpoint).
            for (i in preparedEdges.indices) {
                val prepared = preparedEdges[i]
                val layout = prepared.edgeLabelLayout ?: continue
                val edge = prepared.edge
                val isActiveEdge = hasSelection &&
                    (edge.fromNoteId == selectedNoteId || edge.toNoteId == selectedNoteId)
                val matchesFilter = hasPresetFilter && edge.colorArgb == highlightedPresetColor
                if (!isActiveEdge && !matchesFilter) continue
                val fromCenter = prepared.from.center
                val toCenter = prepared.to.center
                val midX = centerX + (((fromCenter.x + toCenter.x) * 0.5f) - centerX) * activeScale + activePan.x
                val midY = centerY + (((fromCenter.y + toCenter.y) * 0.5f) - centerY) * activeScale + activePan.y
                drawEdgeRelationLabel(
                    layoutResult = layout,
                    midX = midX,
                    midY = midY,
                    padHPx = edgeLabelPadHPx,
                    padVPx = edgeLabelPadVPx,
                    pillSize = prepared.edgeLabelPillSize,
                    cornerRadius = prepared.edgeLabelCornerRadius,
                    borderStroke = edgeLabelBorderStroke,
                    textColor = prepared.pillAccentColor,
                    backdropColor = edgeLabelBackdropColor,
                    borderColor = prepared.pillBorderColor,
                )
            }

            // Draw nodes.
            for (i in preparedNodes.indices) {
                val prepared = preparedNodes[i]
                val pos = prepared.positioned.center
                val screenPos = Offset(
                    x = centerX + (pos.x - centerX) * activeScale + activePan.x,
                    y = centerY + (pos.y - centerY) * activeScale + activePan.y,
                )
                val screenRadius = (prepared.positioned.radiusPx * activeScale).coerceAtLeast(8f)

                if (prepared.isSelected) {
                    drawCircle(
                        color = haloColor,
                        radius = screenRadius * 1.55f,
                        center = screenPos,
                    )
                }

                val fillColor = when {
                    prepared.isSelected -> primaryColor
                    prepared.isNeighbor -> accentSoftColor
                    else -> surfaceColor
                }
                val borderColor = when {
                    prepared.isSelected || prepared.isFocus || prepared.isNeighbor -> primaryColor
                    else -> outlineColor
                }
                val borderStroke = if (prepared.isSelected || prepared.isFocus) {
                    focusBorderStroke
                } else {
                    nodeBorderStroke
                }

                drawCircle(
                    color = fillColor,
                    radius = screenRadius,
                    center = screenPos,
                )
                drawCircle(
                    color = borderColor,
                    radius = screenRadius,
                    center = screenPos,
                    style = borderStroke,
                )
            }

            // Draw node labels on top with opaque pill backdrop so edges never show through.
            for (i in preparedNodes.indices) {
                val prepared = preparedNodes[i]
                val layoutResult = prepared.labelLayout ?: continue
                val pos = prepared.positioned.center
                val screenX = centerX + (pos.x - centerX) * activeScale + activePan.x
                val screenY = centerY + (pos.y - centerY) * activeScale + activePan.y
                val screenRadius = (prepared.positioned.radiusPx * activeScale).coerceAtLeast(8f)
                val textColor = when {
                    prepared.isSelected || prepared.isNeighbor -> onSurfaceColor
                    else -> onSurfaceVariantColor
                }
                drawNodeLabel(
                    layoutResult = layoutResult,
                    nodeCenterX = screenX,
                    nodeCenterY = screenY,
                    nodeRadiusPx = screenRadius,
                    gapPx = labelGapPx,
                    padHPx = nodeLabelPadHPx,
                    padVPx = nodeLabelPadVPx,
                    cornerRadius = nodeLabelCornerRadius,
                    textColor = textColor,
                    backdropColor = backdropColor,
                )
            }
        }

        if (showNoLinksHint) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(start = PharosSpacing.sm, end = PharosSpacing.sm, top = PharosSpacing.xs),
                shape = ButtonShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            ) {
                Text(
                    text = stringResource(R.string.notes_graph_no_links_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                    maxLines = 2,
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
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
                maxLines = 2,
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
                            maxLines = 2,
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
                    maxLines = 2,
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
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun IncomingBacklinksSection(
    backlinks: List<NoteBacklink>,
    targetNoteId: Long,
    edgeByEndpoints: Map<Pair<Long, Long>, NoteGraphEdge>,
    isRussian: Boolean,
    onOpenBacklink: (NoteBacklink) -> Unit,
    onEditEdge: (NoteBacklink) -> Unit,
) {
    val untitled = stringResource(R.string.notes_graph_untitled)
    PharosGroupedSection(
        title = stringResource(R.string.notes_graph_incoming_title, backlinks.size),
    ) {
        if (backlinks.isEmpty()) {
            EmptyLinkSectionRow(message = stringResource(R.string.notes_graph_no_incoming))
        } else {
            backlinks.forEachIndexed { index, backlink ->
                val edge = edgeByEndpoints[backlink.sourceNoteId to targetNoteId]
                LinkItemRow(
                    title = backlink.sourceTitle.trim().ifEmpty { untitled },
                    subtitle = backlink.excerpt.takeIf { it.isNotBlank() },
                    isIncoming = true,
                    edgeColorArgb = edge?.colorArgb ?: 0,
                    relationLabel = edge?.relationLabel.orEmpty(),
                    isRussian = isRussian,
                    onClick = { onOpenBacklink(backlink) },
                    onColorClick = { onEditEdge(backlink) },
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
    sourceNoteId: Long,
    edgeByEndpoints: Map<Pair<Long, Long>, NoteGraphEdge>,
    isRussian: Boolean,
    onOpenLink: (NoteItem) -> Unit,
    onEditEdge: (NoteItem) -> Unit,
) {
    val untitled = stringResource(R.string.notes_graph_untitled)
    PharosGroupedSection(
        title = stringResource(R.string.notes_graph_outgoing_title, outgoingLinks.size),
    ) {
        if (outgoingLinks.isEmpty()) {
            EmptyLinkSectionRow(message = stringResource(R.string.notes_graph_no_outgoing))
        } else {
            outgoingLinks.forEachIndexed { index, target ->
                val edge = edgeByEndpoints[sourceNoteId to target.id]
                LinkItemRow(
                    title = target.title.trim().ifEmpty { untitled },
                    subtitle = extractFirstPreviewLine(target.contentMarkdown),
                    isIncoming = false,
                    edgeColorArgb = edge?.colorArgb ?: 0,
                    relationLabel = edge?.relationLabel.orEmpty(),
                    isRussian = isRussian,
                    onClick = { onOpenLink(target) },
                    onColorClick = { onEditEdge(target) },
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
    edgeColorArgb: Int,
    relationLabel: String,
    isRussian: Boolean,
    onClick: () -> Unit,
    onColorClick: () -> Unit,
) {
    val resolvedColor = if (edgeColorArgb != 0) Color(edgeColorArgb) else null
    val iconPlateColor = resolvedColor?.copy(alpha = 0.14f) ?: PharosTheme.colors.accentSoft
    val iconTint = resolvedColor ?: PharosTheme.colors.accentInk
    val colorDotDesc = if (isRussian) "Цвет и подпись связи" else "Link color and label"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(LinkRowIconPlateSize)
                .clip(CircleShape)
                .background(iconPlateColor),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isIncoming) {
                    Icons.AutoMirrored.Rounded.ArrowBack
                } else {
                    Icons.AutoMirrored.Rounded.ArrowForward
                },
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(LinkRowIconSize),
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            FlowRow(
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (relationLabel.isNotBlank()) {
                    Surface(
                        shape = ControlChipShape,
                        color = iconPlateColor,
                    ) {
                        Text(
                            text = relationLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = iconTint,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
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

        Box(
            modifier = Modifier
                .size(PharosSpacing.minTouchTarget)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onColorClick)
                .semantics { contentDescription = colorDotDesc },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(RowColorDotSize)
                    .clip(CircleShape)
                    .then(
                        if (resolvedColor != null) {
                            Modifier.background(resolvedColor)
                        } else {
                            Modifier.border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.outline,
                                shape = CircleShape,
                            )
                        }
                    ),
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(LinkRowChevronSize),
        )
    }
}

@Composable
private fun LinkColorAndLabelDialog(
    target: EditingEdgeTarget,
    isRussian: Boolean,
    onSave: (colorArgb: Int, relationLabel: String) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedColorArgb by remember(target.preferredKey) {
        mutableIntStateOf(target.initialColorArgb)
    }
    var relationLabel by remember(target.preferredKey) {
        mutableStateOf(target.initialLabel)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = if (isRussian) "Цвет и подпись связи" else "Link color & label")
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                Text(
                    text = "${target.fromTitle} → ${target.toTitle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                ColorSwatchGrid(
                    selectedColorArgb = selectedColorArgb,
                    isRussian = isRussian,
                    onSelectColor = { selectedColorArgb = it },
                )

                OutlinedTextField(
                    value = relationLabel,
                    onValueChange = { next ->
                        if (next.length <= MAX_EDGE_RELATION_LABEL_LENGTH) {
                            relationLabel = next
                        }
                    },
                    singleLine = true,
                    label = {
                        Text(text = if (isRussian) "Подпись связи" else "Relation label")
                    },
                    placeholder = {
                        Text(
                            text = if (isRussian) "Например: проект, ссылка" else "e.g. depends on, source",
                        )
                    },
                    supportingText = {
                        Text(
                            text = "${relationLabel.length}/$MAX_EDGE_RELATION_LABEL_LENGTH",
                            style = PharosTextStyles.tabularNumberCaption,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(selectedColorArgb, relationLabel) }) {
                Text(text = if (isRussian) "Сохранить" else "Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                TextButton(onClick = onReset) {
                    Text(text = if (isRussian) "Сброс" else "Reset")
                }
                TextButton(onClick = onDismiss) {
                    Text(text = if (isRussian) "Отмена" else "Cancel")
                }
            }
        },
    )
}

@Composable
private fun TagLinkColorDialog(
    tag: String,
    initialColorArgb: Int,
    isRussian: Boolean,
    onSave: (colorArgb: Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedColorArgb by remember(tag) { mutableIntStateOf(initialColorArgb) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = if (isRussian) "Цвет тега #$tag" else "Tag color #$tag")
        },
        text = {
            ColorSwatchGrid(
                selectedColorArgb = selectedColorArgb,
                isRussian = isRussian,
                onSelectColor = { selectedColorArgb = it },
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(selectedColorArgb) }) {
                Text(text = if (isRussian) "Сохранить" else "Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                TextButton(onClick = onReset) {
                    Text(text = if (isRussian) "Сброс" else "Reset")
                }
                TextButton(onClick = onDismiss) {
                    Text(text = if (isRussian) "Отмена" else "Cancel")
                }
            }
        },
    )
}

@Composable
private fun ColorSwatchGrid(
    selectedColorArgb: Int,
    isRussian: Boolean,
    onSelectColor: (Int) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
    ) {
        NoteLinkColorPreset.entries.forEach { preset ->
            val isSelected = selectedColorArgb == preset.colorArgb
            val swatchColor = Color(preset.colorArgb)
            Surface(
                modifier = Modifier
                    .clip(ControlChipShape)
                    .clickable(role = Role.RadioButton, onClick = { onSelectColor(preset.colorArgb) })
                    .semantics {
                        selected = isSelected
                        contentDescription = preset.label(isRussian)
                    },
                shape = ControlChipShape,
                color = if (isSelected) swatchColor.copy(alpha = 0.16f) else Color.Transparent,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else HairlineWidth,
                    color = if (isSelected) swatchColor else PharosTheme.colors.hairline,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(SwatchSize - 16.dp)
                            .clip(CircleShape)
                            .background(swatchColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        text = preset.label(isRussian),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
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
    dotRadiusPx: Float,
    dotColor: Color,
) {
    if (spacingPx <= 0f) return
    val width = size.width
    val height = size.height
    var x = spacingPx * 0.5f
    while (x < width) {
        var y = spacingPx * 0.5f
        while (y < height) {
            drawCircle(
                color = dotColor,
                radius = dotRadiusPx,
                center = Offset(x, y),
            )
            y += spacingPx
        }
        x += spacingPx
    }
}

private fun DrawScope.drawPreparedDirectedEdge(
    prepared: PreparedGraphEdge,
    fromScreenX: Float,
    fromScreenY: Float,
    toScreenX: Float,
    toScreenY: Float,
    scale: Float,
    color: Color,
    strokeWidthPx: Float,
    drawArrow: Boolean,
    reusableArrowPath: Path,
) {
    val startRadiusPx = prepared.from.radiusPx * scale
    val endRadiusPx = prepared.to.radiusPx * scale
    val screenDist = prepared.baseDist * scale
    if (screenDist <= startRadiusPx + endRadiusPx + 2f) return

    val ux = prepared.ux
    val uy = prepared.uy
    val endInset = endRadiusPx + if (drawArrow) 2f else 0f
    val trimmedStartX = fromScreenX + ux * startRadiusPx
    val trimmedStartY = fromScreenY + uy * startRadiusPx
    val trimmedEndX = toScreenX - ux * endInset
    val trimmedEndY = toScreenY - uy * endInset

    drawLine(
        color = color,
        start = Offset(trimmedStartX, trimmedStartY),
        end = Offset(trimmedEndX, trimmedEndY),
        strokeWidth = strokeWidthPx,
        cap = StrokeCap.Round,
    )

    if (drawArrow) {
        val backX = trimmedEndX - prepared.arrowBackDx
        val backY = trimmedEndY - prepared.arrowBackDy
        reusableArrowPath.reset()
        reusableArrowPath.moveTo(trimmedEndX, trimmedEndY)
        reusableArrowPath.lineTo(backX + prepared.arrowPerpX, backY + prepared.arrowPerpY)
        reusableArrowPath.lineTo(backX - prepared.arrowPerpX, backY - prepared.arrowPerpY)
        reusableArrowPath.close()
        drawPath(path = reusableArrowPath, color = color)
    }
}

private fun DrawScope.drawEdgeRelationLabel(
    layoutResult: TextLayoutResult,
    midX: Float,
    midY: Float,
    padHPx: Float,
    padVPx: Float,
    pillSize: Size,
    cornerRadius: CornerRadius,
    borderStroke: Stroke,
    textColor: Color,
    backdropColor: Color,
    borderColor: Color,
) {
    val pillTopLeftX = midX - pillSize.width * 0.5f
    val pillTopLeftY = midY - pillSize.height * 0.5f
    val pillTopLeft = Offset(pillTopLeftX, pillTopLeftY)
    drawRoundRect(
        color = backdropColor,
        topLeft = pillTopLeft,
        size = pillSize,
        cornerRadius = cornerRadius,
    )
    drawRoundRect(
        color = borderColor,
        topLeft = pillTopLeft,
        size = pillSize,
        cornerRadius = cornerRadius,
        style = borderStroke,
    )
    drawText(
        textLayoutResult = layoutResult,
        color = textColor,
        topLeft = Offset(pillTopLeftX + padHPx, pillTopLeftY + padVPx),
    )
}

private fun DrawScope.drawNodeLabel(
    layoutResult: TextLayoutResult,
    nodeCenterX: Float,
    nodeCenterY: Float,
    nodeRadiusPx: Float,
    gapPx: Float,
    padHPx: Float,
    padVPx: Float,
    cornerRadius: CornerRadius,
    textColor: Color,
    backdropColor: Color,
) {
    val textWidth = layoutResult.size.width.toFloat()
    val textHeight = layoutResult.size.height.toFloat()
    val topLeftX = nodeCenterX - textWidth * 0.5f
    val topLeftY = nodeCenterY + nodeRadiusPx + gapPx
    drawRoundRect(
        color = backdropColor,
        topLeft = Offset(topLeftX - padHPx, topLeftY - padVPx),
        size = Size(textWidth + padHPx * 2f, textHeight + padVPx * 2f),
        cornerRadius = cornerRadius,
    )
    drawText(
        textLayoutResult = layoutResult,
        color = textColor,
        topLeft = Offset(topLeftX, topLeftY),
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

private fun findHitEdge(
    edges: List<NoteGraphEdge>,
    nodeById: Map<Long, PositionedGraphNode>,
    tapScreenOffset: Offset,
    center: Offset,
    scale: Float,
    pan: Offset,
    tolerancePx: Float,
): NoteGraphEdge? {
    var bestEdge: NoteGraphEdge? = null
    var bestDistance = tolerancePx
    for (edge in edges) {
        val from = nodeById[edge.fromNoteId] ?: continue
        val to = nodeById[edge.toNoteId] ?: continue
        val a = center + (from.center - center) * scale + pan
        val b = center + (to.center - center) * scale + pan
        val dist = pointToSegmentDistance(tapScreenOffset, a, b)
        if (dist <= bestDistance) {
            bestDistance = dist
            bestEdge = edge
        }
    }
    return bestEdge
}

private fun pointToSegmentDistance(p: Offset, a: Offset, b: Offset): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val lenSq = dx * dx + dy * dy
    if (lenSq <= 0.0001f) return hypot(p.x - a.x, p.y - a.y)
    val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
    val projX = a.x + t * dx
    val projY = a.y + t * dy
    return hypot(p.x - projX, p.y - projY)
}

private fun extractFirstPreviewLine(markdown: String): String? {
    return markdown
        .lineSequence()
        .map { line -> line.trim().trimStart('#', '>', '-', '*', ' ') }
        .firstOrNull { it.isNotEmpty() }
}
