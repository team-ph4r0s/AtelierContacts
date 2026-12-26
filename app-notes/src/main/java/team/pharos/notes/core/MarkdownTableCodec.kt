package team.pharos.notes.core

enum class TableAlignment {
    LEFT,
    CENTER,
    RIGHT,
}

data class EditableTable(
    val headers: List<String>,
    val alignments: List<TableAlignment>,
    val rows: List<List<String>>,
)

object MarkdownTableCodec {
    const val MIN_COLUMNS = 1
    const val MAX_COLUMNS = 8
    const val MIN_ROWS = 1
    const val DEFAULT_COLUMNS = 3
    const val DEFAULT_ROWS = 2

    private val lineSplitRegex = Regex("""\r?\n""")
    private val separatorCellRegex = Regex("""^:?-+:?$""")

    fun defaultTable(cols: Int = DEFAULT_COLUMNS, rows: Int = DEFAULT_ROWS): EditableTable {
        val safeCols = cols.coerceIn(MIN_COLUMNS, MAX_COLUMNS)
        val safeRows = rows.coerceAtLeast(MIN_ROWS)
        return EditableTable(
            headers = List(safeCols) { "" },
            alignments = List(safeCols) { TableAlignment.LEFT },
            rows = List(safeRows) { List(safeCols) { "" } },
        )
    }

    fun parse(markdownTable: String): EditableTable? {
        if (markdownTable.isBlank()) return null

        val trimmedLines = markdownTable
            .split(lineSplitRegex)
            .dropWhile { it.isBlank() }
            .dropLastWhile { it.isBlank() }
        if (trimmedLines.size < 2) return null
        if (trimmedLines.any { it.isBlank() || !it.contains('|') }) return null

        val headers = splitRow(trimmedLines[0])
        val separatorCells = splitRow(trimmedLines[1])
        if (headers.isEmpty() || headers.all { it.isBlank() } || separatorCells.size != headers.size) return null
        if (!separatorCells.all { separatorCellRegex.matches(it) }) return null

        val alignments = separatorCells.map(::parseAlignment)
        val rows = trimmedLines
            .drop(2)
            .map { line -> normalizeRow(splitRow(line), headers.size) }

        return EditableTable(
            headers = headers,
            alignments = alignments,
            rows = rows,
        )
    }

    fun serialize(table: EditableTable): String {
        if (table.headers.isEmpty()) return ""

        val colCount = table.headers.size
        val alignments = normalizeAlignments(table.alignments, colCount)
        val lines = ArrayList<String>(table.rows.size + 2)

        lines.add(formatRow(table.headers.map(::escapeCell)))
        lines.add(formatRow(alignments.map(::formatAlignment)))
        table.rows.forEach { row ->
            lines.add(formatRow(normalizeRow(row, colCount).map(::escapeCell)))
        }

        return lines.joinToString(separator = "\n") { it.trimEnd() }
    }

    fun addRow(table: EditableTable): EditableTable {
        val colCount = table.headers.size
        if (colCount == 0) return table
        val newRow = List(colCount) { "" }
        return table.copy(rows = table.rows + listOf(newRow))
    }

    fun removeRow(table: EditableTable, index: Int): EditableTable {
        if (table.rows.size <= MIN_ROWS || index !in table.rows.indices) return table
        return table.copy(rows = table.rows.filterIndexed { i, _ -> i != index })
    }

    fun addColumn(table: EditableTable, header: String = ""): EditableTable {
        if (table.headers.size >= MAX_COLUMNS) return table
        val colCount = table.headers.size
        val alignments = normalizeAlignments(table.alignments, colCount) + TableAlignment.LEFT
        val updatedRows = table.rows.map { row -> normalizeRow(row, colCount) + "" }
        return table.copy(
            headers = table.headers + header,
            alignments = alignments,
            rows = updatedRows,
        )
    }

    fun removeColumn(table: EditableTable, index: Int): EditableTable {
        if (table.headers.size <= MIN_COLUMNS || index !in table.headers.indices) return table
        val colCount = table.headers.size
        val alignments = normalizeAlignments(table.alignments, colCount)
            .filterIndexed { i, _ -> i != index }
        val updatedRows = table.rows.map { row ->
            normalizeRow(row, colCount).filterIndexed { i, _ -> i != index }
        }
        return table.copy(
            headers = table.headers.filterIndexed { i, _ -> i != index },
            alignments = alignments,
            rows = updatedRows,
        )
    }

    fun updateHeader(table: EditableTable, col: Int, value: String): EditableTable {
        if (col !in table.headers.indices) return table
        val updatedHeaders = table.headers.mapIndexed { i, current ->
            if (i == col) value else current
        }
        return table.copy(headers = updatedHeaders)
    }

    fun updateCell(table: EditableTable, row: Int, col: Int, value: String): EditableTable {
        if (row !in table.rows.indices || col !in table.headers.indices) return table
        val colCount = table.headers.size
        val updatedRows = table.rows.mapIndexed { r, currentRow ->
            if (r != row) {
                currentRow
            } else {
                normalizeRow(currentRow, colCount).mapIndexed { c, cell ->
                    if (c == col) value else cell
                }
            }
        }
        return table.copy(rows = updatedRows)
    }

    fun cycleAlignment(table: EditableTable, col: Int): EditableTable {
        if (col !in table.headers.indices) return table
        val alignments = normalizeAlignments(table.alignments, table.headers.size)
        val updated = alignments.mapIndexed { i, alignment ->
            if (i == col) nextAlignment(alignment) else alignment
        }
        return table.copy(alignments = updated)
    }

    private fun nextAlignment(current: TableAlignment): TableAlignment = when (current) {
        TableAlignment.LEFT -> TableAlignment.CENTER
        TableAlignment.CENTER -> TableAlignment.RIGHT
        TableAlignment.RIGHT -> TableAlignment.LEFT
    }

    internal fun isSeparatorCell(cell: String): Boolean = separatorCellRegex.matches(cell)

    internal fun parseAlignment(separatorCell: String): TableAlignment {
        val startsWithColon = separatorCell.startsWith(':')
        val endsWithColon = separatorCell.endsWith(':')
        return when {
            startsWithColon && endsWithColon -> TableAlignment.CENTER
            endsWithColon -> TableAlignment.RIGHT
            else -> TableAlignment.LEFT
        }
    }

    internal fun formatAlignment(alignment: TableAlignment): String = when (alignment) {
        TableAlignment.LEFT -> "---"
        TableAlignment.CENTER -> ":---:"
        TableAlignment.RIGHT -> "---:"
    }

    private fun formatRow(cells: List<String>): String =
        cells.joinToString(separator = " | ", prefix = "| ", postfix = " |")

    private fun escapeCell(value: String): String {
        val cleaned = value
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
        if (!cleaned.contains('|') && !cleaned.contains('\\')) return cleaned
        val out = StringBuilder(cleaned.length + 4)
        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (ch == '\\') {
                var runEnd = i
                while (runEnd < cleaned.length && cleaned[runEnd] == '\\') {
                    runEnd += 1
                }
                val runLen = runEnd - i
                val nextIsPipe = runEnd < cleaned.length && cleaned[runEnd] == '|'
                if (nextIsPipe || runLen > 1) {
                    repeat(runLen * 2) { out.append('\\') }
                } else {
                    out.append('\\')
                }
                i = runEnd
            } else if (ch == '|') {
                out.append("\\|")
                i += 1
            } else {
                out.append(ch)
                i += 1
            }
        }
        return out.toString()
    }

    internal fun splitRow(line: String): List<String> {
        val trimmed = line.trim()
        val start = if (trimmed.startsWith('|')) 1 else 0
        val end = if (trimmed.endsWith('|') && !isEscaped(trimmed, trimmed.lastIndex)) {
            trimmed.length - 1
        } else {
            trimmed.length
        }
        if (start >= end) return emptyList()

        val cells = ArrayList<String>()
        val current = StringBuilder()
        var index = start
        while (index < end) {
            val ch = trimmed[index]
            if (ch == '\\' && index + 1 < end) {
                val next = trimmed[index + 1]
                if (next == '|' || next == '\\') {
                    current.append(next)
                    index += 2
                    continue
                }
            }
            if (ch == '|') {
                cells.add(current.toString().trim())
                current.setLength(0)
            } else {
                current.append(ch)
            }
            index += 1
        }
        cells.add(current.toString().trim())
        return cells
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var backslashes = 0
        var cursor = index - 1
        while (cursor >= 0 && text[cursor] == '\\') {
            backslashes += 1
            cursor -= 1
        }
        return backslashes % 2 == 1
    }

    private fun normalizeRow(cells: List<String>, targetSize: Int): List<String> {
        if (targetSize <= 0) return emptyList()
        if (cells.size == targetSize) return cells
        if (cells.size > targetSize) return cells.take(targetSize)
        return cells + List(targetSize - cells.size) { "" }
    }

    private fun normalizeAlignments(alignments: List<TableAlignment>, targetSize: Int): List<TableAlignment> {
        if (targetSize <= 0) return emptyList()
        if (alignments.size == targetSize) return alignments
        if (alignments.size > targetSize) return alignments.take(targetSize)
        return alignments + List(targetSize - alignments.size) { TableAlignment.LEFT }
    }
}
