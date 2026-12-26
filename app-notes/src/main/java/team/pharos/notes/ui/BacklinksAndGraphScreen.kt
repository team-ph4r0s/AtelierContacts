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
private const val LABEL_BACKDROP_ALPHA = 0.86f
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

                item(key = "outgoing_links") {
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
                maxLines = 1,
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
    highlightedPresetColor: Int?,
    scale: Float,
    panOffset: Offset,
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

    val edgeLabelStyle = remember(labelStyle) {
        labelStyle.copy(fontWeight = FontWeight.Medium)
    }
    val edgeLabelMaxWidthPx = with(density) { EdgeLabelMaxWidth.roundToPx() }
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

    val currentScale by rememberUpdatedState(scale)
    val currentPan by rememberUpdatedState(panOffset)
    val currentViewport by rememberUpdatedState(viewportSize)
    val currentNodes by rememberUpdatedState(positionedNodes)
    val currentNodeById by rememberUpdatedState(nodeById)
    val currentEdges by rememberUpdatedState(graph.edges)
    val currentOnTransform by rememberUpdatedState(onTransform)
    val currentOnNodeSelected by rememberUpdatedState(onNodeSelected)
    val currentOnEdgeTapped by rememberUpdatedState(onEdgeTapped)

    val hitPaddingPx = with(density) { HitPadding.toPx() }
    val minTouchRadiusPx = with(density) { MinScreenTouchRadius.toPx() }
    val edgeHitTolerancePx = with(density) { EdgeHitTolerance.toPx() }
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
                val matchesFilter = highlightedPresetColor == null ||
                    edge.colorArgb == highlightedPresetColor
                val baseEdgeColor = if (edge.colorArgb != 0) Color(edge.colorArgb) else null
                val edgeColor = when {
                    !matchesFilter -> (baseEdgeColor ?: outlineColor).copy(alpha = FILTERED_OUT_EDGE_ALPHA)
                    highlightedPresetColor != null -> (baseEdgeColor ?: primaryColor).copy(alpha = 0.95f)
                    isHighlighted -> (baseEdgeColor ?: primaryColor).copy(alpha = ACTIVE_EDGE_ALPHA)
                    selectedNoteId != null -> (baseEdgeColor ?: outlineColor).copy(
                        alpha = if (baseEdgeColor != null) 0.52f else INACTIVE_EDGE_ALPHA,
                    )
                    else -> (baseEdgeColor ?: outlineColor).copy(
                        alpha = if (baseEdgeColor != null) 0.84f else 0.72f,
                    )
                }
                val fromScreen = toScreen(from.center)
                val toScreenPt = toScreen(to.center)
                val strokeWidth = when {
                    highlightedPresetColor != null && matchesFilter -> activeEdgeWidthPx * 1.15f
                    isHighlighted -> activeEdgeWidthPx
                    else -> edgeWidthPx
                }
                drawDirectedEdge(
                    start = fromScreen,
                    end = toScreenPt,
                    startRadiusPx = from.radiusPx * scale,
                    endRadiusPx = to.radiusPx * scale,
                    color = edgeColor,
                    strokeWidthPx = strokeWidth,
                    drawArrow = isHighlighted || (highlightedPresetColor != null && matchesFilter),
                    arrowLengthPx = arrowLengthPx,
                    arrowHalfWidthPx = arrowHalfWidthPx,
                )
            }

            // Draw relation labels on selected/active edges (subtle pill at midpoint).
            for (edge in graph.edges) {
                if (edge.relationLabel.isBlank()) continue
                val isActiveEdge = selectedNoteId != null &&
                    (edge.fromNoteId == selectedNoteId || edge.toNoteId == selectedNoteId)
                val matchesFilter = highlightedPresetColor != null &&
                    edge.colorArgb == highlightedPresetColor
                if (!isActiveEdge && !matchesFilter) continue
                val from = nodeById[edge.fromNoteId] ?: continue
                val to = nodeById[edge.toNoteId] ?: continue
                val layout = measuredEdgeLabels[edge.fromNoteId to edge.toNoteId] ?: continue
                val mid = (toScreen(from.center) + toScreen(to.center)) / 2f
                val pillAccent = if (edge.colorArgb != 0) Color(edge.colorArgb) else primaryColor
                drawEdgeRelationLabel(
                    layoutResult = layout,
                    midpoint = mid,
                    textColor = pillAccent,
                    backdropColor = surfaceColor.copy(alpha = 0.92f),
                    borderColor = pillAccent.copy(alpha = 0.45f),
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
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
                            maxLines = 1,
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
                        maxLines = 1,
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

private fun DrawScope.drawEdgeRelationLabel(
    layoutResult: TextLayoutResult,
    midpoint: Offset,
    textColor: Color,
    backdropColor: Color,
    borderColor: Color,
) {
    val textWidth = layoutResult.size.width.toFloat()
    val textHeight = layoutResult.size.height.toFloat()
    val padH = 5.dp.toPx()
    val padV = 2.dp.toPx()
    val pillTopLeft = Offset(
        x = midpoint.x - textWidth / 2f - padH,
        y = midpoint.y - textHeight / 2f - padV,
    )
    val pillSize = Size(textWidth + padH * 2f, textHeight + padV * 2f)
    val radius = CornerRadius(pillSize.height / 2f, pillSize.height / 2f)
    drawRoundRect(
        color = backdropColor,
        topLeft = pillTopLeft,
        size = pillSize,
        cornerRadius = radius,
    )
    drawRoundRect(
        color = borderColor,
        topLeft = pillTopLeft,
        size = pillSize,
        cornerRadius = radius,
        style = Stroke(width = 0.75.dp.toPx()),
    )
    drawText(
        textLayoutResult = layoutResult,
        color = textColor,
        topLeft = Offset(pillTopLeft.x + padH, pillTopLeft.y + padV),
    )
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
