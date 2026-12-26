package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.EditableTable
import team.pharos.notes.core.MarkdownTableCodec
import team.pharos.notes.core.TableAlignment

private val TableHairlineWidth = 0.5.dp
private val EditorColumnWidth = 148.dp
private val RowIndexColumnWidth = 32.dp
private val RowActionColumnWidth = 48.dp
private val GridMaxHeight = 360.dp
private val ColumnActionIconSize = 18.dp
private val InlineActionIconSize = 18.dp

private val EditableTableSaver: Saver<EditableTable, ArrayList<String>> = Saver(
    save = { table ->
        val colCount = table.headers.size
        val encoded = ArrayList<String>(2 + colCount * 2 + table.rows.size * colCount)
        encoded.add(colCount.toString())
        encoded.add(table.rows.size.toString())
        repeat(colCount) { col ->
            encoded.add(table.headers[col])
            encoded.add(table.alignments.getOrElse(col) { TableAlignment.LEFT }.name)
        }
        table.rows.forEach { row ->
            repeat(colCount) { col ->
                encoded.add(row.getOrNull(col).orEmpty())
            }
        }
        encoded
    },
    restore = { saved ->
        runCatching {
            val colCount = saved.getOrNull(0)?.toIntOrNull() ?: return@runCatching null
            val rowCount = saved.getOrNull(1)?.toIntOrNull() ?: return@runCatching null
            if (colCount <= 0 || rowCount < 0) return@runCatching null
            var cursor = 2
            val headers = ArrayList<String>(colCount)
            val alignments = ArrayList<TableAlignment>(colCount)
            repeat(colCount) {
                headers.add(saved.getOrNull(cursor).orEmpty())
                cursor += 1
                val rawAlign = saved.getOrNull(cursor)
                cursor += 1
                alignments.add(
                    TableAlignment.entries.firstOrNull { it.name == rawAlign }
                        ?: TableAlignment.LEFT,
                )
            }
            val rows = ArrayList<List<String>>(rowCount)
            repeat(rowCount) {
                val row = ArrayList<String>(colCount)
                repeat(colCount) {
                    row.add(saved.getOrNull(cursor).orEmpty())
                    cursor += 1
                }
                rows.add(row)
            }
            EditableTable(headers = headers, alignments = alignments, rows = rows)
        }.getOrNull() ?: MarkdownTableCodec.defaultTable()
    },
)

@Composable
fun MarkdownTableEditorSheetContent(
    initialMarkdownTable: String? = null,
    onInsertTable: (markdown: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberPharosHaptics()
    var table by rememberSaveable(initialMarkdownTable, stateSaver = EditableTableSaver) {
        mutableStateOf(
            initialMarkdownTable
                ?.let(MarkdownTableCodec::parse)
                ?: MarkdownTableCodec.defaultTable(),
        )
    }
    var scrollToEndColumnToken by remember { mutableIntStateOf(0) }
    var scrollToBottomRowToken by remember { mutableIntStateOf(0) }

    val canRemoveColumn = table.headers.size > MarkdownTableCodec.MIN_COLUMNS
    val canAddColumn = table.headers.size < MarkdownTableCodec.MAX_COLUMNS
    val canRemoveRow = table.rows.size > MarkdownTableCodec.MIN_ROWS

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = PharosSpacing.md)
            .padding(bottom = PharosSpacing.md),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
    ) {
        TableSheetHeader(
            columnCount = table.headers.size,
            rowCount = table.rows.size,
            onDismiss = onDismiss,
        )

        TableEditableGrid(
            table = table,
            canRemoveColumn = canRemoveColumn,
            canRemoveRow = canRemoveRow,
            scrollToEndColumnToken = scrollToEndColumnToken,
            scrollToBottomRowToken = scrollToBottomRowToken,
            onHeaderChange = { col, value ->
                table = MarkdownTableCodec.updateHeader(table, col, sanitizeSingleLine(value))
            },
            onCellChange = { row, col, value ->
                table = MarkdownTableCodec.updateCell(table, row, col, sanitizeSingleLine(value))
            },
            onCycleAlignment = { col ->
                haptics.tick()
                table = MarkdownTableCodec.cycleAlignment(table, col)
            },
            onRemoveColumn = { col ->
                val updated = MarkdownTableCodec.removeColumn(table, col)
                if (updated !== table) {
                    haptics.warning()
                    table = updated
                }
            },
            onRemoveRow = { row ->
                val updated = MarkdownTableCodec.removeRow(table, row)
                if (updated !== table) {
                    haptics.warning()
                    table = updated
                }
            },
        )

        TableStructureActions(
            canAddColumn = canAddColumn,
            onAddRow = {
                val updated = MarkdownTableCodec.addRow(table)
                if (updated !== table) {
                    haptics.tick()
                    table = updated
                    scrollToBottomRowToken += 1
                }
            },
            onAddColumn = {
                val updated = MarkdownTableCodec.addColumn(table)
                if (updated !== table) {
                    haptics.tick()
                    table = updated
                    scrollToEndColumnToken += 1
                }
            },
        )

        TableSheetFooter(
            onDismiss = onDismiss,
            onInsert = {
                haptics.confirm()
                onInsertTable(MarkdownTableCodec.serialize(table))
            },
        )
    }
}

private fun sanitizeSingleLine(input: String): String =
    if (!input.contains('\r') && !input.contains('\n')) {
        input
    } else {
        input.replace('\r', ' ').replace('\n', ' ')
    }

@Composable
private fun TableSheetHeader(
    columnCount: Int,
    rowCount: Int,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.notes_table_sheet_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.notes_table_dimensions, columnCount, rowCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(PharosSpacing.minTouchTarget),
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.notes_table_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TableEditableGrid(
    table: EditableTable,
    canRemoveColumn: Boolean,
    canRemoveRow: Boolean,
    scrollToEndColumnToken: Int,
    scrollToBottomRowToken: Int,
    onHeaderChange: (col: Int, value: String) -> Unit,
    onCellChange: (row: Int, col: Int, value: String) -> Unit,
    onCycleAlignment: (col: Int) -> Unit,
    onRemoveColumn: (col: Int) -> Unit,
    onRemoveRow: (row: Int) -> Unit,
) {
    val hairline = PharosTheme.colors.hairline
    val horizontalScrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()

    LaunchedEffect(scrollToEndColumnToken) {
        if (scrollToEndColumnToken > 0) {
            horizontalScrollState.animateScrollTo(horizontalScrollState.maxValue)
        }
    }
    LaunchedEffect(scrollToBottomRowToken) {
        if (scrollToBottomRowToken > 0) {
            verticalScrollState.animateScrollTo(verticalScrollState.maxValue)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = GridMaxHeight),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(TableHairlineWidth, hairline),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(verticalScrollState)
                .horizontalScroll(horizontalScrollState),
        ) {
            TableHeaderRow(
                headers = table.headers,
                alignments = table.alignments,
                canRemoveColumn = canRemoveColumn,
                onHeaderChange = onHeaderChange,
                onCycleAlignment = onCycleAlignment,
                onRemoveColumn = onRemoveColumn,
            )

            table.rows.forEachIndexed { rowIndex, row ->
                HorizontalDivider(thickness = TableHairlineWidth, color = hairline)
                TableBodyRow(
                    rowIndex = rowIndex,
                    row = row,
                    columnCount = table.headers.size,
                    alignments = table.alignments,
                    canRemoveRow = canRemoveRow,
                    onCellChange = onCellChange,
                    onRemoveRow = onRemoveRow,
                )
            }
        }
    }
}

@Composable
private fun TableHeaderRow(
    headers: List<String>,
    alignments: List<TableAlignment>,
    canRemoveColumn: Boolean,
    onHeaderChange: (col: Int, value: String) -> Unit,
    onCycleAlignment: (col: Int) -> Unit,
    onRemoveColumn: (col: Int) -> Unit,
) {
    val hairline = PharosTheme.colors.hairline
    Row(
        modifier = Modifier
            .height(IntrinsicSize.Min)
            .background(PharosTheme.colors.surfaceSubtle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(RowIndexColumnWidth)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "#",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            modifier = Modifier
                .width(TableHairlineWidth)
                .fillMaxHeight()
                .background(hairline),
        )
        headers.forEachIndexed { colIndex, header ->
            val alignment = alignments.getOrElse(colIndex) { TableAlignment.LEFT }
            Column(
                modifier = Modifier
                    .width(EditorColumnWidth)
                    .padding(horizontal = PharosSpacing.xxs, vertical = PharosSpacing.xxs),
            ) {
                TableColumnControlStrip(
                    colIndex = colIndex,
                    alignment = alignment,
                    canRemoveColumn = canRemoveColumn,
                    onCycleAlignment = { onCycleAlignment(colIndex) },
                    onRemoveColumn = { onRemoveColumn(colIndex) },
                )
                TableCellField(
                    value = header,
                    placeholder = stringResource(R.string.notes_table_header_placeholder, colIndex + 1),
                    alignment = alignment,
                    isHeader = true,
                    onValueChange = { onHeaderChange(colIndex, it) },
                )
            }
            Box(
                modifier = Modifier
                    .width(TableHairlineWidth)
                    .fillMaxHeight()
                    .background(hairline),
            )
        }
        Spacer(modifier = Modifier.width(RowActionColumnWidth))
    }
}

@Composable
private fun TableColumnControlStrip(
    colIndex: Int,
    alignment: TableAlignment,
    canRemoveColumn: Boolean,
    onCycleAlignment: () -> Unit,
    onRemoveColumn: () -> Unit,
) {
    val alignmentLabel = stringResource(alignment.labelRes())
    val alignDescription = stringResource(
        R.string.notes_table_cycle_alignment_desc,
        colIndex + 1,
        alignmentLabel,
    )
    val removeDescription = stringResource(
        R.string.notes_table_remove_column_desc,
        colIndex + 1,
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onCycleAlignment,
            modifier = Modifier
                .size(PharosSpacing.minTouchTarget)
                .semantics { contentDescription = alignDescription },
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(PharosTheme.colors.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = alignment.iconVector(),
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(ColumnActionIconSize),
                )
            }
        }
        IconButton(
            onClick = onRemoveColumn,
            enabled = canRemoveColumn,
            modifier = Modifier
                .size(PharosSpacing.minTouchTarget)
                .semantics { contentDescription = removeDescription },
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = if (canRemoveColumn) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
                modifier = Modifier.size(ColumnActionIconSize),
            )
        }
    }
}

@Composable
private fun TableBodyRow(
    rowIndex: Int,
    row: List<String>,
    columnCount: Int,
    alignments: List<TableAlignment>,
    canRemoveRow: Boolean,
    onCellChange: (row: Int, col: Int, value: String) -> Unit,
    onRemoveRow: (row: Int) -> Unit,
) {
    val hairline = PharosTheme.colors.hairline
    val removeRowDesc = stringResource(R.string.notes_table_remove_row_desc, rowIndex + 1)

    Row(
        modifier = Modifier.height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(RowIndexColumnWidth)
                .fillMaxHeight()
                .background(PharosTheme.colors.surfaceSubtle),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = (rowIndex + 1).toString(),
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            modifier = Modifier
                .width(TableHairlineWidth)
                .fillMaxHeight()
                .background(hairline),
        )
        repeat(columnCount) { colIndex ->
            val alignment = alignments.getOrElse(colIndex) { TableAlignment.LEFT }
            val cellValue = row.getOrNull(colIndex).orEmpty()
            Box(
                modifier = Modifier
                    .width(EditorColumnWidth)
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .padding(horizontal = PharosSpacing.xs),
                contentAlignment = Alignment.CenterStart,
            ) {
                TableCellField(
                    value = cellValue,
                    placeholder = stringResource(R.string.notes_table_cell_placeholder),
                    alignment = alignment,
                    isHeader = false,
                    onValueChange = { onCellChange(rowIndex, colIndex, it) },
                )
            }
            Box(
                modifier = Modifier
                    .width(TableHairlineWidth)
                    .fillMaxHeight()
                    .background(hairline),
            )
        }
        Box(
            modifier = Modifier.width(RowActionColumnWidth),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(
                onClick = { onRemoveRow(rowIndex) },
                enabled = canRemoveRow,
                modifier = Modifier
                    .size(PharosSpacing.minTouchTarget)
                    .semantics { contentDescription = removeRowDesc },
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null,
                    tint = if (canRemoveRow) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                    },
                    modifier = Modifier.size(InlineActionIconSize),
                )
            }
        }
    }
}

@Composable
private fun TableCellField(
    value: String,
    placeholder: String,
    alignment: TableAlignment,
    isHeader: Boolean,
    onValueChange: (String) -> Unit,
) {
    val textAlign = alignment.toTextAlign()
    val baseStyle = if (isHeader) {
        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    } else {
        MaterialTheme.typography.bodyMedium
    }
    val textStyle = baseStyle.copy(
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = textAlign,
    )

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = textStyle,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.xxs, vertical = PharosSpacing.xs),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = baseStyle.copy(textAlign = textAlign),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
private fun TableStructureActions(
    canAddColumn: Boolean,
    onAddRow: () -> Unit,
    onAddColumn: () -> Unit,
) {
    val buttonContentPadding = PaddingValues(
        horizontal = PharosSpacing.sm,
        vertical = PharosSpacing.xs,
    )

    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onAddRow,
                contentPadding = buttonContentPadding,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(InlineActionIconSize),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = stringResource(R.string.notes_table_add_row),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = onAddColumn,
                enabled = canAddColumn,
                contentPadding = buttonContentPadding,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(InlineActionIconSize),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = stringResource(R.string.notes_table_add_column),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (!canAddColumn) {
            Text(
                text = stringResource(
                    R.string.notes_table_max_columns_hint,
                    MarkdownTableCodec.MAX_COLUMNS,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TableSheetFooter(
    onDismiss: () -> Unit,
    onInsert: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
        ) {
            Text(text = stringResource(R.string.notes_table_cancel))
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Button(
            onClick = onInsert,
            shape = RoundedCornerShape(PharosCornerRadius.control),
            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
        ) {
            Text(
                text = stringResource(R.string.notes_table_insert),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun TableAlignment.toTextAlign(): TextAlign = when (this) {
    TableAlignment.LEFT -> TextAlign.Start
    TableAlignment.CENTER -> TextAlign.Center
    TableAlignment.RIGHT -> TextAlign.End
}

private fun TableAlignment.iconVector(): ImageVector = when (this) {
    TableAlignment.LEFT -> Icons.AutoMirrored.Rounded.FormatAlignLeft
    TableAlignment.CENTER -> Icons.Rounded.FormatAlignCenter
    TableAlignment.RIGHT -> Icons.AutoMirrored.Rounded.FormatAlignRight
}

private fun TableAlignment.labelRes(): Int = when (this) {
    TableAlignment.LEFT -> R.string.notes_table_align_left
    TableAlignment.CENTER -> R.string.notes_table_align_center
    TableAlignment.RIGHT -> R.string.notes_table_align_right
}
