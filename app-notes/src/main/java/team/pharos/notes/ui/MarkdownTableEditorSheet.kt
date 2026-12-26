package team.pharos.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.notes.R
import team.pharos.notes.core.EditableTable
import team.pharos.notes.core.MarkdownTableCodec
import team.pharos.notes.core.TableAlignment

private val TableHairlineWidth = 0.5.dp
private val EditorColumnWidth = 136.dp
private val RowActionColumnWidth = 48.dp
private val GridMaxHeight = 360.dp
private val ColumnActionIconSize = 18.dp
private val InlineActionIconSize = 18.dp

@Composable
fun MarkdownTableEditorSheetContent(
    initialMarkdownTable: String? = null,
    onInsertTable: (markdown: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var table by remember(initialMarkdownTable) {
        mutableStateOf(
            initialMarkdownTable
                ?.let(MarkdownTableCodec::parse)
                ?: MarkdownTableCodec.defaultTable(),
        )
    }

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
            onHeaderChange = { col, value ->
                table = MarkdownTableCodec.updateHeader(table, col, value)
            },
            onCellChange = { row, col, value ->
                table = MarkdownTableCodec.updateCell(table, row, col, value)
            },
            onCycleAlignment = { col ->
                table = MarkdownTableCodec.cycleAlignment(table, col)
            },
            onRemoveColumn = { col ->
                table = MarkdownTableCodec.removeColumn(table, col)
            },
            onRemoveRow = { row ->
                table = MarkdownTableCodec.removeRow(table, row)
            },
        )

        TableStructureActions(
            canAddColumn = canAddColumn,
            onAddRow = { table = MarkdownTableCodec.addRow(table) },
            onAddColumn = { table = MarkdownTableCodec.addColumn(table) },
        )

        TableSheetFooter(
            onDismiss = onDismiss,
            onInsert = { onInsertTable(MarkdownTableCodec.serialize(table)) },
        )
    }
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.notes_table_dimensions, columnCount, rowCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onDismiss) {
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
    onHeaderChange: (col: Int, value: String) -> Unit,
    onCellChange: (row: Int, col: Int, value: String) -> Unit,
    onCycleAlignment: (col: Int) -> Unit,
    onRemoveColumn: (col: Int) -> Unit,
    onRemoveRow: (row: Int) -> Unit,
) {
    val hairline = PharosTheme.colors.hairline
    val horizontalScrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()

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
        headers.forEachIndexed { colIndex, header ->
            val alignment = alignments.getOrElse(colIndex) { TableAlignment.LEFT }
            Column(
                modifier = Modifier
                    .width(EditorColumnWidth)
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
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
            Icon(
                imageVector = alignment.iconVector(),
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(ColumnActionIconSize),
            )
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
        repeat(columnCount) { colIndex ->
            val alignment = alignments.getOrElse(colIndex) { TableAlignment.LEFT }
            val cellValue = row.getOrNull(colIndex).orEmpty()
            Box(
                modifier = Modifier
                    .width(EditorColumnWidth)
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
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
                modifier = Modifier.semantics { contentDescription = removeRowDesc },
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
            .padding(vertical = PharosSpacing.xxs),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.fillMaxWidth()) {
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = onAddRow,
                contentPadding = buttonContentPadding,
                shape = RoundedCornerShape(PharosCornerRadius.control),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(InlineActionIconSize),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = stringResource(R.string.notes_table_add_row),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            OutlinedButton(
                onClick = onAddColumn,
                enabled = canAddColumn,
                contentPadding = buttonContentPadding,
                shape = RoundedCornerShape(PharosCornerRadius.control),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(InlineActionIconSize),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = stringResource(R.string.notes_table_add_column),
                    maxLines = 1,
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
        TextButton(onClick = onDismiss) {
            Text(text = stringResource(R.string.notes_table_cancel))
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Button(
            onClick = onInsert,
            shape = RoundedCornerShape(PharosCornerRadius.control),
        ) {
            Text(
                text = stringResource(R.string.notes_table_insert),
                maxLines = 1,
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
