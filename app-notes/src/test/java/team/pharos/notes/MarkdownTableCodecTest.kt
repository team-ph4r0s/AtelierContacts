package team.pharos.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.core.EditableTable
import team.pharos.notes.core.MarkdownBlock
import team.pharos.notes.core.MarkdownBlockParser
import team.pharos.notes.core.MarkdownTableCodec
import team.pharos.notes.core.TableAlignment

class MarkdownTableCodecTest {

    @Test
    fun defaultTableCreatesThreeByTwoWithLeftAlignments() {
        val table = MarkdownTableCodec.defaultTable()

        assertEquals(3, table.headers.size)
        assertEquals(listOf("", "", ""), table.headers)
        assertEquals(
            listOf(TableAlignment.LEFT, TableAlignment.LEFT, TableAlignment.LEFT),
            table.alignments,
        )
        assertEquals(2, table.rows.size)
        assertTrue(table.rows.all { it == listOf("", "", "") })
    }

    @Test
    fun defaultTableCoercesBoundsToValidRange() {
        val tiny = MarkdownTableCodec.defaultTable(cols = 0, rows = 0)
        assertEquals(MarkdownTableCodec.MIN_COLUMNS, tiny.headers.size)
        assertEquals(MarkdownTableCodec.MIN_ROWS, tiny.rows.size)

        val oversized = MarkdownTableCodec.defaultTable(cols = 20, rows = 2)
        assertEquals(MarkdownTableCodec.MAX_COLUMNS, oversized.headers.size)
        assertEquals(MarkdownTableCodec.MAX_COLUMNS, oversized.alignments.size)
        assertEquals(MarkdownTableCodec.MAX_COLUMNS, oversized.rows.first().size)
    }

    @Test
    fun parseAndSerializeRoundTripWithAllAlignments() {
        val markdown = listOf(
            "| Item | Status | Count |",
            "| :--- | :---: | ---: |",
            "| Alpha | Ready | 12 |",
            "| Beta | Draft | 3 |",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        parsed!!

        assertEquals(listOf("Item", "Status", "Count"), parsed.headers)
        assertEquals(
            listOf(TableAlignment.LEFT, TableAlignment.CENTER, TableAlignment.RIGHT),
            parsed.alignments,
        )
        assertEquals(
            listOf(
                listOf("Alpha", "Ready", "12"),
                listOf("Beta", "Draft", "3"),
            ),
            parsed.rows,
        )

        val serialized = MarkdownTableCodec.serialize(parsed)
        val expected = listOf(
            "| Item | Status | Count |",
            "| --- | :---: | ---: |",
            "| Alpha | Ready | 12 |",
            "| Beta | Draft | 3 |",
        ).joinToString("\n")
        assertEquals(expected, serialized)
        assertEquals(parsed, MarkdownTableCodec.parse(serialized))
    }

    @Test
    fun parseAcceptsShortAndExplicitAlignmentMarkers() {
        val markdown = listOf(
            "| A | B | C | D |",
            "| - | :- | :-: | -: |",
            "| 1 | 2 | 3 | 4 |",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        assertEquals(
            listOf(
                TableAlignment.LEFT,
                TableAlignment.LEFT,
                TableAlignment.CENTER,
                TableAlignment.RIGHT,
            ),
            parsed!!.alignments,
        )
    }

    @Test
    fun parseHandlesTableWithoutOuterPipes() {
        val markdown = listOf(
            "Name | Role",
            "--- | ---: ",
            "Alex | Lead",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        assertEquals(listOf("Name", "Role"), parsed!!.headers)
        assertEquals(listOf(TableAlignment.LEFT, TableAlignment.RIGHT), parsed.alignments)
        assertEquals(listOf(listOf("Alex", "Lead")), parsed.rows)
    }

    @Test
    fun parseAndSerializeHandleEscapedPipes() {
        val markdown = listOf(
            """| Rule \| Case | Expression |""",
            """| --- | --- |""",
            """| Either | a \| b \| c |""",
            """| Trailing | end \| |""",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        parsed!!

        assertEquals(listOf("Rule | Case", "Expression"), parsed.headers)
        assertEquals(
            listOf(
                listOf("Either", "a | b | c"),
                listOf("Trailing", "end |"),
            ),
            parsed.rows,
        )

        val serialized = MarkdownTableCodec.serialize(parsed)
        assertEquals(markdown, serialized)
        assertEquals(parsed, MarkdownTableCodec.parse(serialized))
    }

    @Test
    fun serializeEscapesLiteralPipesAndNormalizesLineBreaksAndWhitespace() {
        val table = EditableTable(
            headers = listOf("  Key|Id  ", "Note\nText"),
            alignments = listOf(TableAlignment.LEFT, TableAlignment.RIGHT),
            rows = listOf(listOf("v1 | v2   ", "line1\r\nline2  ")),
        )

        val serialized = MarkdownTableCodec.serialize(table)
        val expected = listOf(
            """| Key\|Id | Note Text |""",
            """| --- | ---: |""",
            """| v1 \| v2 | line1  line2 |""",
        ).joinToString("\n")
        assertEquals(expected, serialized)
    }

    @Test
    fun parseAndSerializeRoundTripWithCyrillicCells() {
        val markdown = listOf(
            "| Задача | Статус | Приоритет |",
            "| --- | :---: | ---: |",
            "| Подготовить заметку | Готово | 1 |",
            "| Проверить резервную копию | В работе | 2 |",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        assertEquals(
            listOf("Задача", "Статус", "Приоритет"),
            parsed!!.headers,
        )
        assertEquals(
            listOf(
                listOf("Подготовить заметку", "Готово", "1"),
                listOf("Проверить резервную копию", "В работе", "2"),
            ),
            parsed.rows,
        )
        assertEquals(markdown, MarkdownTableCodec.serialize(parsed))
    }

    @Test
    fun parseNormalizesShortAndLongRowsToHeaderCount() {
        val markdown = listOf(
            "| One | Two | Three |",
            "| --- | --- | --- |",
            "| Only |",
            "| A | B | C | Extra | Dropped |",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        assertEquals(
            listOf(
                listOf("Only", "", ""),
                listOf("A", "B", "C"),
            ),
            parsed!!.rows,
        )
    }

    @Test
    fun parseHandlesHeaderOnlyTable() {
        val markdown = "| Col A | Col B |\n| --- | :---: |"
        val parsed = MarkdownTableCodec.parse(markdown)

        assertNotNull(parsed)
        assertEquals(listOf("Col A", "Col B"), parsed!!.headers)
        assertTrue(parsed.rows.isEmpty())
        assertEquals(markdown, MarkdownTableCodec.serialize(parsed))
    }

    @Test
    fun parseHandlesSurroundingBlankLinesAndCrlf() {
        val markdown = "\r\n\r\n| A | B |\r\n| --- | --- |\r\n| 1 | 2 |\r\n\r\n"
        val parsed = MarkdownTableCodec.parse(markdown)

        assertNotNull(parsed)
        assertEquals(listOf("A", "B"), parsed!!.headers)
        assertEquals(listOf(listOf("1", "2")), parsed.rows)
    }

    @Test
    fun parseReturnsNullForInvalidInputs() {
        val invalidInputs = listOf(
            "",
            "   \n\t\n  ",
            "Just a paragraph without pipes",
            "| Only | Header |",
            "| A | B |\n| not-a-sep | --- |",
            "| A | B |\n| --- |",
            "| A | B |\n| --- | --- |\n\n| 1 | 2 |",
            "| A | B |\n| --- | --- |\nplain text line",
            "| |\n| --- |",
        )

        invalidInputs.forEach { input ->
            assertNull("Expected null for input: <$input>", MarkdownTableCodec.parse(input))
        }
    }

    @Test
    fun addRowAppendsEmptyRowImmutably() {
        val original = MarkdownTableCodec.defaultTable(cols = 2, rows = 1)
        val updated = MarkdownTableCodec.addRow(original)

        assertEquals(1, original.rows.size)
        assertEquals(2, updated.rows.size)
        assertEquals(listOf("", ""), updated.rows[1])
    }

    @Test
    fun removeRowRemovesTargetAndKeepsAtLeastOneRow() {
        val table = EditableTable(
            headers = listOf("A", "B"),
            alignments = listOf(TableAlignment.LEFT, TableAlignment.LEFT),
            rows = listOf(listOf("r1c1", "r1c2"), listOf("r2c1", "r2c2")),
        )

        val afterFirstRemoval = MarkdownTableCodec.removeRow(table, 0)
        assertEquals(2, table.rows.size)
        assertEquals(listOf(listOf("r2c1", "r2c2")), afterFirstRemoval.rows)

        val afterSecondRemoval = MarkdownTableCodec.removeRow(afterFirstRemoval, 0)
        assertSame(afterFirstRemoval, afterSecondRemoval)
        assertEquals(1, afterSecondRemoval.rows.size)
    }

    @Test
    fun removeRowIgnoresOutOfBoundsIndex() {
        val table = MarkdownTableCodec.defaultTable(cols = 2, rows = 2)

        assertSame(table, MarkdownTableCodec.removeRow(table, -1))
        assertSame(table, MarkdownTableCodec.removeRow(table, 2))
    }

    @Test
    fun addColumnAppendsColumnImmutablyAndCapsAtEight() {
        var table = MarkdownTableCodec.defaultTable(cols = 1, rows = 2)
        val initial = table

        table = MarkdownTableCodec.addColumn(table, header = "Second")
        assertEquals(1, initial.headers.size)
        assertEquals(listOf("", "Second"), table.headers)
        assertEquals(listOf(TableAlignment.LEFT, TableAlignment.LEFT), table.alignments)
        assertTrue(table.rows.all { it.size == 2 })

        while (table.headers.size < MarkdownTableCodec.MAX_COLUMNS) {
            table = MarkdownTableCodec.addColumn(table, header = "C${table.headers.size + 1}")
        }
        assertEquals(MarkdownTableCodec.MAX_COLUMNS, table.headers.size)

        val capped = MarkdownTableCodec.addColumn(table, header = "Overflow")
        assertSame(table, capped)
        assertEquals(MarkdownTableCodec.MAX_COLUMNS, capped.headers.size)
    }

    @Test
    fun removeColumnRemovesColumnEverywhereAndKeepsAtLeastOneColumn() {
        val table = EditableTable(
            headers = listOf("A", "B"),
            alignments = listOf(TableAlignment.LEFT, TableAlignment.RIGHT),
            rows = listOf(listOf("1", "2"), listOf("3", "4")),
        )

        val updated = MarkdownTableCodec.removeColumn(table, 0)
        assertEquals(2, table.headers.size)
        assertEquals(listOf("B"), updated.headers)
        assertEquals(listOf(TableAlignment.RIGHT), updated.alignments)
        assertEquals(listOf(listOf("2"), listOf("4")), updated.rows)

        val unchanged = MarkdownTableCodec.removeColumn(updated, 0)
        assertSame(updated, unchanged)
        assertEquals(1, unchanged.headers.size)
    }

    @Test
    fun updateHeaderAndUpdateCellAreImmutableAndGuardBounds() {
        val table = MarkdownTableCodec.defaultTable(cols = 2, rows = 2)

        val withHeader = MarkdownTableCodec.updateHeader(table, 1, "Status")
        assertEquals("", table.headers[1])
        assertEquals("Status", withHeader.headers[1])
        assertSame(table, MarkdownTableCodec.updateHeader(table, -1, "Bad"))
        assertSame(table, MarkdownTableCodec.updateHeader(table, 5, "Bad"))

        val withCell = MarkdownTableCodec.updateCell(withHeader, 1, 0, "Done")
        assertEquals("", withHeader.rows[1][0])
        assertEquals("Done", withCell.rows[1][0])
        assertSame(withHeader, MarkdownTableCodec.updateCell(withHeader, 3, 0, "Bad"))
        assertSame(withHeader, MarkdownTableCodec.updateCell(withHeader, 0, 4, "Bad"))
    }

    @Test
    fun cycleAlignmentLoopsLeftCenterRightLeft() {
        val start = MarkdownTableCodec.defaultTable(cols = 2, rows = 1)
        val center = MarkdownTableCodec.cycleAlignment(start, 0)
        val right = MarkdownTableCodec.cycleAlignment(center, 0)
        val leftAgain = MarkdownTableCodec.cycleAlignment(right, 0)

        assertEquals(TableAlignment.LEFT, start.alignments[0])
        assertEquals(TableAlignment.CENTER, center.alignments[0])
        assertEquals(TableAlignment.RIGHT, right.alignments[0])
        assertEquals(TableAlignment.LEFT, leftAgain.alignments[0])
        assertEquals(TableAlignment.LEFT, right.alignments[1])
        assertSame(start, MarkdownTableCodec.cycleAlignment(start, 9))
    }

    @Test
    fun serializedTableHasNoTrailingWhitespaceAndParsesWithMarkdownBlockParser() {
        val table = EditableTable(
            headers = listOf("Name", "Value"),
            alignments = listOf(TableAlignment.LEFT, TableAlignment.RIGHT),
            rows = listOf(listOf("One", "10"), listOf("Two | Three", "20")),
        )

        val markdown = MarkdownTableCodec.serialize(table)
        assertTrue(markdown.lines().all { it == it.trimEnd() })

        val blocks = MarkdownBlockParser.parseBlocks(markdown)
        assertEquals(1, blocks.size)
        val block = blocks.single() as MarkdownBlock.Table
        assertEquals(listOf("Name", "Value"), block.headers)
        assertEquals(listOf(listOf("One", "10"), listOf("Two | Three", "20")), block.rows)
    }

    @Test
    fun serializeEmptyHeadersReturnsEmptyString() {
        val empty = EditableTable(
            headers = emptyList(),
            alignments = emptyList(),
            rows = emptyList(),
        )
        assertEquals("", MarkdownTableCodec.serialize(empty))
    }

    @Test
    fun parseAndSerializeHandlePipeAndBackslashPipeEscaping() {
        val table = EditableTable(
            headers = listOf("Plain", "Escaped", "DoubleSlash"),
            alignments = listOf(TableAlignment.LEFT, TableAlignment.LEFT, TableAlignment.LEFT),
            rows = listOf(
                listOf("a|b", """a\|b""", """a\\|b"""),
            ),
        )

        val serialized = MarkdownTableCodec.serialize(table)
        val expected = listOf(
            "| Plain | Escaped | DoubleSlash |",
            "| --- | --- | --- |",
            """| a\|b | a\\\|b | a\\\\\|b |""",
        ).joinToString("\n")
        assertEquals(expected, serialized)

        val reparsed = MarkdownTableCodec.parse(serialized)
        assertEquals(table, reparsed)

        val rawEscaped = listOf(
            "| A | B |",
            "| --- | --- |",
            """| a\|b | end \| |""",
        ).joinToString("\n")
        val parsedRawEscaped = MarkdownTableCodec.parse(rawEscaped)
        assertNotNull(parsedRawEscaped)
        assertEquals(listOf(listOf("a|b", "end |")), parsedRawEscaped!!.rows)

        val rawDoubleSlashPipe = listOf(
            "| A | B |",
            "| --- | --- |",
            """| a\\|b |""",
        ).joinToString("\n")
        val parsedDoubleSlash = MarkdownTableCodec.parse(rawDoubleSlashPipe)
        assertNotNull(parsedDoubleSlash)
        assertEquals(listOf(listOf("a\\", "b")), parsedDoubleSlash!!.rows)
    }

    @Test
    fun parseAndSerializeRoundTripAllFourAlignmentMarkers() {
        val markdown = listOf(
            "| LeftColon | Center | Right | Default |",
            "| :--- | :---: | ---: | --- |",
            "| 1 | 2 | 3 | 4 |",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        assertEquals(
            listOf(
                TableAlignment.LEFT,
                TableAlignment.CENTER,
                TableAlignment.RIGHT,
                TableAlignment.LEFT,
            ),
            parsed!!.alignments,
        )

        val serialized = MarkdownTableCodec.serialize(parsed)
        val expected = listOf(
            "| LeftColon | Center | Right | Default |",
            "| --- | :---: | ---: | --- |",
            "| 1 | 2 | 3 | 4 |",
        ).joinToString("\n")
        assertEquals(expected, serialized)
        assertEquals(parsed, MarkdownTableCodec.parse(serialized))
    }

    @Test
    fun parseAndSerializeHandleJaggedAndEmptyRowsWithoutCrashing() {
        val markdown = listOf(
            "| Col1 | Col2 | Col3 |",
            "| --- | --- | --- |",
            "| | |",
            "| only |",
            "| a | b | c | d | e |",
        ).joinToString("\n")

        val parsed = MarkdownTableCodec.parse(markdown)
        assertNotNull(parsed)
        assertEquals(
            listOf(
                listOf("", "", ""),
                listOf("only", "", ""),
                listOf("a", "b", "c"),
            ),
            parsed!!.rows,
        )

        val jagged = EditableTable(
            headers = listOf("H1", "H2", "H3"),
            alignments = listOf(TableAlignment.CENTER),
            rows = listOf(
                emptyList(),
                listOf("solo"),
                listOf("1", "2", "3", "4"),
            ),
        )
        val serialized = MarkdownTableCodec.serialize(jagged)
        val expected = listOf(
            "| H1 | H2 | H3 |",
            "| :---: | --- | --- |",
            "|  |  |  |",
            "| solo |  |  |",
            "| 1 | 2 | 3 |",
        ).joinToString("\n")
        assertEquals(expected, serialized)

        val reparsed = MarkdownTableCodec.parse(serialized)
        assertNotNull(reparsed)
        assertEquals(
            listOf(
                listOf("", "", ""),
                listOf("solo", "", ""),
                listOf("1", "2", "3"),
            ),
            reparsed!!.rows,
        )
    }
}
