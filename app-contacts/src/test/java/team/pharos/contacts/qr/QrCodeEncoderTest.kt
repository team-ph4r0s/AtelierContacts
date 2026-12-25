package team.pharos.contacts.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeEncoderTest {

    @Test
    fun shortAsciiEncodesAsVersion1() {
        val matrix = QrCodeEncoder.encode("BEGIN:VCARD")
        assertEquals(1, matrix.version)
        assertEquals(21, matrix.size)
    }

    @Test
    fun finderPatternsAndSeparatorsAreValidOnVersion1AndVersion5Plus() {
        val samples = listOf(
            QrCodeEncoder.encode("BEGIN:VCARD"),
            QrCodeEncoder.encode("A".repeat(80))
        )
        for (matrix in samples) {
            assertTrue(matrix.version >= 1)
            val s = matrix.size
            assertFinderPattern(matrix, originX = 0, originY = 0)
            assertFinderPattern(matrix, originX = s - 7, originY = 0)
            assertFinderPattern(matrix, originX = 0, originY = s - 7)
        }
        assertTrue(samples[1].version >= 5)
    }

    @Test
    fun timingPatternsAlternateOnRowAndColumn6() {
        val samples = listOf(
            QrCodeEncoder.encode("BEGIN:VCARD"),
            QrCodeEncoder.encode("B".repeat(80)),
            QrCodeEncoder.encode("C".repeat(210))
        )
        for (matrix in samples) {
            for (i in 8 until matrix.size - 8) {
                val expectedDark = i % 2 == 0
                assertEquals(
                    "Row 6 mismatch at x=$i (v${matrix.version})",
                    expectedDark,
                    matrix.isDark(i, 6)
                )
                assertEquals(
                    "Col 6 mismatch at y=$i (v${matrix.version})",
                    expectedDark,
                    matrix.isDark(6, i)
                )
            }
        }
    }

    @Test
    fun darkModuleIsAlwaysSetAcrossVersions() {
        val lengths = listOf(5, 20, 75, 115, 200, 412)
        for (len in lengths) {
            val matrix = QrCodeEncoder.encode("X".repeat(len))
            assertTrue(
                "Dark module missing for v${matrix.version}",
                matrix.isDark(8, 4 * matrix.version + 9)
            )
        }
    }

    @Test
    fun cyrillicVCardEncodesCleanlyAndDeterministically() {
        val vCard = "BEGIN:VCARD\nVERSION:3.0\nFN:Иван Петров\nTEL:+79991234567\nEND:VCARD"
        val first = QrCodeEncoder.encode(vCard)
        val second = QrCodeEncoder.encode(vCard)

        assertEquals(first, second)
        assertTrue(first.version in 1..15)
        assertEquals(17 + 4 * first.version, first.size)
        assertTrue(first.isDark(8, 4 * first.version + 9))
        assertFormatInfoConsistentAndValid(first)
    }

    @Test
    fun version10PlusContainsExactVersionInfoAndFormatInfo() {
        val payload = "BEGIN:VCARD\nVERSION:3.0\nFN:Example Contact\nNOTE:" + "M".repeat(250) + "\nEND:VCARD"
        val byteLen = payload.toByteArray(Charsets.UTF_8).size
        assertTrue("Expected ~300 byte payload, got $byteLen", byteLen in 290..330)

        val matrix = QrCodeEncoder.encode(payload)
        assertTrue("Expected version >= 10, got ${matrix.version}", matrix.version >= 10)
        assertVersionInfoMatches(matrix)
        assertFormatInfoConsistentAndValid(matrix)
    }

    @Test
    fun maxCapacity412BytesEncodesAsVersion15() {
        val matrix = QrCodeEncoder.encode("Z".repeat(QrCodeEncoder.MAX_BYTE_CAPACITY))
        assertEquals(15, matrix.version)
        assertEquals(77, matrix.size)
        assertVersionInfoMatches(matrix)
        assertFormatInfoConsistentAndValid(matrix)
    }

    @Test
    fun alignmentPatternsMatchExpectedCentersOnVersion2AndVersion15() {
        val v2 = QrCodeEncoder.encode("Y".repeat(20))
        assertEquals(2, v2.version)
        assertAlignmentPattern(v2, centerX = 18, centerY = 18)

        val v15 = QrCodeEncoder.encode("Y".repeat(412))
        assertEquals(15, v15.version)
        val centers = intArrayOf(6, 26, 48, 70)
        for (cy in centers) {
            for (cx in centers) {
                val overlapsFinder = (cx <= 8 && cy <= 8) ||
                    (cx >= v15.size - 9 && cy <= 8) ||
                    (cx <= 8 && cy >= v15.size - 9)
                if (!overlapsFinder) {
                    assertAlignmentPattern(v15, cx, cy)
                }
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyPayloadThrowsIllegalArgumentException() {
        QrCodeEncoder.encode("")
    }

    @Test(expected = IllegalArgumentException::class)
    fun payloadOver412AsciiBytesThrowsIllegalArgumentException() {
        QrCodeEncoder.encode("A".repeat(QrCodeEncoder.MAX_BYTE_CAPACITY + 1))
    }

    @Test(expected = IllegalArgumentException::class)
    fun payloadOver412Utf8BytesThrowsIllegalArgumentException() {
        // Each Cyrillic character encodes to 2 UTF-8 bytes -> 207 chars = 414 bytes.
        QrCodeEncoder.encode("Я".repeat(207))
    }

    private fun assertFinderPattern(matrix: QrMatrix, originX: Int, originY: Int) {
        val s = matrix.size
        for (dy in -1..7) {
            for (dx in -1..7) {
                val x = originX + dx
                val y = originY + dy
                if (x !in 0 until s || y !in 0 until s) continue
                val inPattern = dx in 0..6 && dy in 0..6
                val isBorder = dx == 0 || dx == 6 || dy == 0 || dy == 6
                val isCenter = dx in 2..4 && dy in 2..4
                val expectedDark = inPattern && (isBorder || isCenter)
                assertEquals(
                    "Finder mismatch at ($x,$y) for origin ($originX,$originY) v${matrix.version}",
                    expectedDark,
                    matrix.isDark(x, y)
                )
            }
        }
    }

    private fun assertAlignmentPattern(matrix: QrMatrix, centerX: Int, centerY: Int) {
        for (dy in -2..2) {
            for (dx in -2..2) {
                val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                val expectedDark = dist != 1
                assertEquals(
                    "Alignment mismatch at (${centerX + dx},${centerY + dy}) v${matrix.version}",
                    expectedDark,
                    matrix.isDark(centerX + dx, centerY + dy)
                )
            }
        }
    }

    private fun assertVersionInfoMatches(matrix: QrMatrix) {
        val expectedBits = QrCodeEncoder.computeVersionBits(matrix.version)
        val s = matrix.size
        for (i in 0 until 18) {
            val expectedDark = ((expectedBits ushr i) and 1) == 1
            val a = s - 11 + (i % 3)
            val b = i / 3
            assertEquals(
                "Bottom-left version info mismatch at bit $i (v${matrix.version})",
                expectedDark,
                matrix.isDark(b, a)
            )
            assertEquals(
                "Top-right version info mismatch at bit $i (v${matrix.version})",
                expectedDark,
                matrix.isDark(a, b)
            )
        }
    }

    private fun assertFormatInfoConsistentAndValid(matrix: QrMatrix) {
        val validFormats = (0..7).map { QrCodeEncoder.computeFormatBits(it) }.toSet()
        val s = matrix.size

        var copy1 = 0
        for (i in 0..5) {
            if (matrix.isDark(i, 8)) copy1 = copy1 or (1 shl (14 - i))
        }
        if (matrix.isDark(7, 8)) copy1 = copy1 or (1 shl 8)
        if (matrix.isDark(8, 8)) copy1 = copy1 or (1 shl 7)
        if (matrix.isDark(8, 7)) copy1 = copy1 or (1 shl 6)
        for (i in 0..5) {
            if (matrix.isDark(8, 5 - i)) copy1 = copy1 or (1 shl (5 - i))
        }

        var copy2 = 0
        for (i in 0..6) {
            if (matrix.isDark(8, s - 1 - i)) copy2 = copy2 or (1 shl (14 - i))
        }
        for (i in 0..7) {
            if (matrix.isDark(s - 8 + i, 8)) copy2 = copy2 or (1 shl (7 - i))
        }

        assertEquals("Format info copies differ", copy1, copy2)
        assertTrue("Format info 0x${copy1.toString(16)} is not valid Level M", copy1 in validFormats)
        assertFalse("Empty matrix should not occur", matrix.size == 0)
    }
}
