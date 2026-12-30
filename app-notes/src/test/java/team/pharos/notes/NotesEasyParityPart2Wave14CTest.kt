package team.pharos.notes

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.interop.PharosDeepLink
import team.pharos.notes.core.NoteBadgeCatalog
import team.pharos.notes.core.NoteFontStyle
import team.pharos.notes.core.NotePaperStyle
import team.pharos.notes.ocr.BinaryImage
import team.pharos.notes.ocr.MAX_OCR_IMAGE_DIMENSION_PX
import team.pharos.notes.ocr.OcrGlyphBox
import team.pharos.notes.ocr.OcrLineSpan
import team.pharos.notes.ocr.OcrPreprocessor
import team.pharos.notes.ocr.OfflineOcrEngine
import team.pharos.notes.ui.OcrPrivacyAction
import team.pharos.notes.ui.QUICK_CREATE_CHECKLIST_TEMPLATE
import team.pharos.notes.ui.buildIncomingNoteDraft
import team.pharos.notes.ui.insertOcrTextIntoField
import team.pharos.notes.ui.noteBadgeIconForKey
import team.pharos.notes.ui.parseNumericNoteIdFromUid
import team.pharos.notes.ui.resolveOcrPrivacyAction
import team.pharos.notes.ui.resolvePaperStylePalette
import team.pharos.notes.ui.toFontFamily

class NotesEasyParityPart2Wave14CTest {

    // --- OcrPreprocessor ---

    @Test
    fun ocrPreprocessor_computeSampleSize_returnsSafePowerOfTwoWithinMaxDimension() {
        assertEquals(2048, MAX_OCR_IMAGE_DIMENSION_PX)
        assertEquals(1, OcrPreprocessor.computeSampleSize(0, 0))
        assertEquals(1, OcrPreprocessor.computeSampleSize(-100, 500))
        assertEquals(1, OcrPreprocessor.computeSampleSize(1000, 1000, maxDimension = 0))
        assertEquals(1, OcrPreprocessor.computeSampleSize(800, 600))
        assertEquals(1, OcrPreprocessor.computeSampleSize(2048, 2048))
        assertEquals(2, OcrPreprocessor.computeSampleSize(2049, 1000))
        assertEquals(2, OcrPreprocessor.computeSampleSize(1000, 4096))
        assertEquals(4, OcrPreprocessor.computeSampleSize(4097, 3000))
        assertEquals(4, OcrPreprocessor.computeSampleSize(8192, 2000))
        assertEquals(8, OcrPreprocessor.computeSampleSize(8193, 2000))
        assertEquals(4, OcrPreprocessor.computeSampleSize(1500, 800, maxDimension = 500))

        for (dim in listOf(1, 512, 2048, 2049, 4096, 6000, 16384, 32768)) {
            val sample = OcrPreprocessor.computeSampleSize(dim, 100)
            assertTrue("sampleSize must be >= 1 for dim=$dim", sample >= 1)
            assertEquals("sampleSize must be power of two for dim=$dim", 0, sample and (sample - 1))
            assertTrue("scaled dim must fit <= 2048 for dim=$dim", dim <= MAX_OCR_IMAGE_DIMENSION_PX * sample)
        }
    }

    @Test
    fun ocrPreprocessor_toGrayscaleLuminance_usesBt601AndIgnoresAlpha() {
        assertEquals(0, OcrPreprocessor.toGrayscaleLuminance(IntArray(0)).size)

        val pixels = intArrayOf(
            0xFF000000.toInt(), // black -> 0
            0xFFFFFFFF.toInt(), // white -> 255
            0xFFFF0000.toInt(), // red -> 76
            0xFF00FF00.toInt(), // green -> 150
            0xFF0000FF.toInt(), // blue -> 29
            0xFF808080.toInt(), // mid-gray -> 128
            0x00808080,         // transparent mid-gray -> 128
        )
        val luma = OcrPreprocessor.toGrayscaleLuminance(pixels)
        assertArrayEquals(intArrayOf(0, 255, 76, 150, 29, 128, 128), luma)
    }

    @Test
    fun ocrPreprocessor_normalizeContrast_stretchesDynamicRangeAndGuardsFlatImages() {
        assertEquals(0, OcrPreprocessor.normalizeContrast(IntArray(0)).size)

        val flat = intArrayOf(120, 120, 120, 120, 120)
        val flatOut = OcrPreprocessor.normalizeContrast(flat)
        assertArrayEquals(intArrayOf(120, 120, 120, 120, 120), flatOut)
        assertTrue("normalizeContrast must return a new array", flat !== flatOut)

        val lowContrast = intArrayOf(100, 110, 125, 140, 150)
        val originalCopy = lowContrast.copyOf()
        val stretched = OcrPreprocessor.normalizeContrast(lowContrast)
        assertArrayEquals("input must not be mutated", originalCopy, lowContrast)
        assertEquals(0, stretched.first())
        assertEquals(255, stretched.last())
        assertTrue("mid value should map near 128, got ${stretched[2]}", stretched[2] in 125..130)
        assertTrue(stretched.all { it in 0..255 })
    }

    @Test
    fun ocrPreprocessor_computeOtsuThreshold_separatesBimodalPeaksAndHandlesUniform() {
        assertEquals(128, OcrPreprocessor.computeOtsuThreshold(IntArray(0)))
        assertEquals(77, OcrPreprocessor.computeOtsuThreshold(intArrayOf(77, 77, 77, 77)))

        val bimodal = IntArray(100) { idx -> if (idx < 25) 30 else 230 }
        val threshold = OcrPreprocessor.computeOtsuThreshold(bimodal)
        assertTrue(
            "Expected Otsu threshold strictly between bimodal peaks 30 and 230, got $threshold",
            threshold in 31..229,
        )
    }

    @Test
    fun ocrPreprocessor_binarizeWithOtsu_handlesLightModeAndDarkModeInversion() {
        val empty = OcrPreprocessor.binarizeWithOtsu(IntArray(0), 0, 0)
        assertTrue(empty.isEmpty)

        val uniform = OcrPreprocessor.binarizeWithOtsu(IntArray(16) { 200 }, 4, 4)
        assertTrue("uniform image must produce zero ink pixels", uniform.pixels.none { it })

        // Light-mode page: 8x8 white background (245), 2x4 dark ink stroke (20)
        val width = 8
        val height = 8
        val lightGray = IntArray(width * height) { 245 }
        val darkGray = IntArray(width * height) { 20 }
        val inkCoords = mutableListOf<Pair<Int, Int>>()
        for (y in 2..5) {
            for (x in 3..4) {
                lightGray[y * width + x] = 20
                darkGray[y * width + x] = 240
                inkCoords.add(x to y)
            }
        }

        val lightBinary = OcrPreprocessor.binarizeWithOtsu(lightGray, width, height)
        val darkBinary = OcrPreprocessor.binarizeWithOtsu(darkGray, width, height)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val expectedInk = (x to y) in inkCoords
                assertEquals(
                    "Light-mode mismatch at ($x, $y)",
                    expectedInk,
                    lightBinary.isInk(x, y),
                )
                assertEquals(
                    "Dark-mode inverted mismatch at ($x, $y)",
                    expectedInk,
                    darkBinary.isInk(x, y),
                )
            }
        }

        try {
            OcrPreprocessor.binarizeWithOtsu(IntArray(5), 2, 2)
            fail("Expected IllegalArgumentException for mismatched buffer length")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun ocrPreprocessor_removeIsolatedSpecks_dropsSinglePixelsAndKeepsConnectedStrokes() {
        val width = 9
        val height = 7
        val src = BooleanArray(width * height)
        // Isolated single-pixel specks
        src[0 * width + 0] = true
        src[1 * width + 7] = true
        src[6 * width + 8] = true
        // Connected horizontal stroke
        src[3 * width + 2] = true
        src[3 * width + 3] = true
        src[3 * width + 4] = true
        // Diagonally connected pair (8-neighbors)
        src[5 * width + 1] = true
        src[6 * width + 2] = true

        val input = BinaryImage(width, height, src)
        val inputCopy = src.copyOf()
        val cleaned = OcrPreprocessor.removeIsolatedSpecks(input)

        assertArrayEquals("Input BinaryImage pixels must not be mutated", inputCopy, input.pixels)
        assertFalse(cleaned.isInk(0, 0))
        assertFalse(cleaned.isInk(7, 1))
        assertFalse(cleaned.isInk(8, 6))
        assertTrue(cleaned.isInk(2, 3))
        assertTrue(cleaned.isInk(3, 3))
        assertTrue(cleaned.isInk(4, 3))
        assertTrue(cleaned.isInk(1, 5))
        assertTrue(cleaned.isInk(2, 6))

        val emptyCleaned = OcrPreprocessor.removeIsolatedSpecks(BinaryImage(0, 0, BooleanArray(0)))
        assertTrue(emptyCleaned.isEmpty)
    }

    // --- OfflineOcrEngine ---

    @Test
    fun offlineOcrEngine_detectTextLines_splitsMultipleLinesAndMergesDiacriticAboveLine() {
        assertTrue(OfflineOcrEngine.detectTextLines(BinaryImage(0, 0, BooleanArray(0))).isEmpty())
        assertTrue(OfflineOcrEngine.detectTextLines(BinaryImage(10, 10, BooleanArray(100))).isEmpty())

        // Two distinct lines: rows 2..7 and rows 12..19
        val width = 20
        val height = 24
        val twoLinePixels = BooleanArray(width * height)
        fillRect(twoLinePixels, width, left = 2, top = 2, right = 16, bottom = 7)
        fillRect(twoLinePixels, width, left = 3, top = 12, right = 15, bottom = 19)
        val lines = OfflineOcrEngine.detectTextLines(BinaryImage(width, height, twoLinePixels))
        assertEquals(listOf(OcrLineSpan(2, 7), OcrLineSpan(12, 19)), lines)

        // Diacritic dots on rows 2..3 immediately above a tall 14px line on rows 5..18
        val diacriticHeight = 24
        val diacriticPixels = BooleanArray(width * diacriticHeight)
        fillRect(diacriticPixels, width, left = 6, top = 2, right = 7, bottom = 3)
        fillRect(diacriticPixels, width, left = 2, top = 5, right = 16, bottom = 18)
        val mergedLines = OfflineOcrEngine.detectTextLines(
            BinaryImage(width, diacriticHeight, diacriticPixels),
        )
        assertEquals(listOf(OcrLineSpan(2, 18)), mergedLines)
    }

    @Test
    fun offlineOcrEngine_segmentGlyphBoxes_tightlyCropsGlyphsAndFiltersSinglePixelNoise() {
        val width = 30
        val height = 14
        val pixels = BooleanArray(width * height)
        // Glyph 1: x=2..5, y=3..10
        fillRect(pixels, width, left = 2, top = 3, right = 5, bottom = 10)
        // Isolated 1-pixel noise column at x=9, y=6 (below minInkPixels=2)
        pixels[6 * width + 9] = true
        // Glyph 2 (shorter lowercase-like box): x=12..15, y=5..10
        fillRect(pixels, width, left = 12, top = 5, right = 15, bottom = 10)
        // Glyph 3 (punctuation-like): x=22..23, y=9..10
        fillRect(pixels, width, left = 22, top = 9, right = 23, bottom = 10)

        val image = BinaryImage(width, height, pixels)
        val boxes = OfflineOcrEngine.segmentGlyphBoxes(image, OcrLineSpan(top = 1, bottom = 12))
        assertEquals(
            listOf(
                OcrGlyphBox(left = 2, right = 5, top = 3, bottom = 10),
                OcrGlyphBox(left = 12, right = 15, top = 5, bottom = 10),
                OcrGlyphBox(left = 22, right = 23, top = 9, bottom = 10),
            ),
            boxes,
        )

        assertTrue(OfflineOcrEngine.segmentGlyphBoxes(image, OcrLineSpan(10, 5)).isEmpty())
        assertTrue(OfflineOcrEngine.segmentGlyphBoxes(image, OcrLineSpan(20, 25)).isEmpty())
    }

    @Test
    fun offlineOcrEngine_normalizeGlyphBitmap_preservesAspectRatioCentersAndBoundsValues() {
        // Empty / invalid target dimensions
        assertEquals(
            0,
            OfflineOcrEngine.normalizeGlyphBitmap(
                BinaryImage(4, 4, BooleanArray(16) { true }),
                OcrGlyphBox(0, 3, 0, 3),
                targetW = 0,
                targetH = 24,
            ).size,
        )

        // Wide horizontal bar 16x4 inside 20x10 image -> centered vertically in 16x24
        val wideW = 20
        val wideH = 10
        val widePixels = BooleanArray(wideW * wideH)
        fillRect(widePixels, wideW, left = 2, top = 3, right = 17, bottom = 6)
        val wideImage = BinaryImage(wideW, wideH, widePixels)
        val wideNorm = OfflineOcrEngine.normalizeGlyphBitmap(
            wideImage,
            OcrGlyphBox(left = 2, right = 17, top = 3, bottom = 6),
        )
        assertEquals(16 * 24, wideNorm.size)
        assertTrue(wideNorm.all { it.isFinite() && it in 0f..1f })
        // Top and bottom padding rows must be 0f; middle rows must be ~1f
        assertEquals(0f, wideNorm[0], 1e-5f)
        assertEquals(0f, wideNorm[23 * 16 + 8], 1e-5f)
        assertEquals(1f, wideNorm[12 * 16 + 8], 1e-4f)

        // Exact 16:24 full ink box -> every cell is 1f
        val fullImage = BinaryImage(16, 24, BooleanArray(16 * 24) { true })
        val fullNorm = OfflineOcrEngine.normalizeGlyphBitmap(fullImage, OcrGlyphBox(0, 15, 0, 23))
        assertEquals(16 * 24, fullNorm.size)
        assertTrue(fullNorm.all { it >= 0.999f })

        // Out-of-bounds box -> zero-filled vector
        val oob = OfflineOcrEngine.normalizeGlyphBitmap(fullImage, OcrGlyphBox(30, 40, 0, 10))
        assertEquals(16 * 24, oob.size)
        assertTrue(oob.all { it == 0f })
    }

    @Test
    fun offlineOcrEngine_cosineOrNormalizedCorrelation_isAccurateAndZeroNormSafe() {
        val v1 = floatArrayOf(1f, 2f, 3f, 4f)
        val v2 = floatArrayOf(2f, 4f, 6f, 8f)
        val neg = floatArrayOf(-1f, -2f, -3f, -4f)
        val orthoA = floatArrayOf(1f, 0f, 0f, 0f)
        val orthoB = floatArrayOf(0f, 1f, 0f, 0f)
        val zeros = FloatArray(4)

        assertEquals(1f, OfflineOcrEngine.cosineOrNormalizedCorrelation(v1, v2), 1e-5f)
        assertEquals(-1f, OfflineOcrEngine.cosineOrNormalizedCorrelation(v1, neg), 1e-5f)
        assertEquals(0f, OfflineOcrEngine.cosineOrNormalizedCorrelation(orthoA, orthoB), 1e-5f)

        // Zero-norm, empty, mismatched, and non-finite inputs must safely return 0f
        assertEquals(0f, OfflineOcrEngine.cosineOrNormalizedCorrelation(zeros, v1), 1e-5f)
        assertEquals(0f, OfflineOcrEngine.cosineOrNormalizedCorrelation(v1, zeros), 1e-5f)
        assertEquals(0f, OfflineOcrEngine.cosineOrNormalizedCorrelation(zeros, zeros), 1e-5f)
        assertEquals(0f, OfflineOcrEngine.cosineOrNormalizedCorrelation(FloatArray(0), FloatArray(0)), 1e-5f)
        assertEquals(0f, OfflineOcrEngine.cosineOrNormalizedCorrelation(v1, floatArrayOf(1f, 2f)), 1e-5f)
        assertEquals(
            0f,
            OfflineOcrEngine.cosineOrNormalizedCorrelation(floatArrayOf(Float.NaN, 1f), floatArrayOf(1f, 1f)),
            1e-5f,
        )
        assertEquals(
            0f,
            OfflineOcrEngine.cosineOrNormalizedCorrelation(
                floatArrayOf(Float.POSITIVE_INFINITY, 1f),
                floatArrayOf(1f, 1f),
            ),
            1e-5f,
        )
    }

    @Test
    fun offlineOcrEngine_matchGlyphTemplate_selectsBestMatchAndEnforcesMinScore() {
        val templateA = 'A' to floatArrayOf(1f, 0f, 0f, 0f)
        val templateB = 'B' to floatArrayOf(0f, 1f, 0f, 0f)
        val templateCyrillic = 'Ж' to floatArrayOf(0f, 0f, 1f, 0f)
        val templates = listOf(templateA, templateB, templateCyrillic)

        assertEquals('B', OfflineOcrEngine.matchGlyphTemplate(floatArrayOf(0.1f, 0.98f, 0f, 0f), templates))
        assertEquals('Ж', OfflineOcrEngine.matchGlyphTemplate(floatArrayOf(0f, 0.1f, 0.99f, 0f), templates))

        // Below threshold -> null
        val weakGlyph = floatArrayOf(0f, 0f, 0f, 1f)
        assertNull(OfflineOcrEngine.matchGlyphTemplate(weakGlyph, templates, minScore = 0.45f))

        // Edge cases -> null
        assertNull(OfflineOcrEngine.matchGlyphTemplate(FloatArray(4), templates))
        assertNull(OfflineOcrEngine.matchGlyphTemplate(FloatArray(0), templates))
        assertNull(OfflineOcrEngine.matchGlyphTemplate(floatArrayOf(1f, 0f, 0f, 0f), emptyList()))
    }

    @Test
    fun offlineOcrEngine_estimateWordSpaceThreshold_separatesIntraWordAndInterWordGaps() {
        assertEquals(0, OfflineOcrEngine.estimateWordSpaceThreshold(emptyList()))
        assertTrue(
            OfflineOcrEngine.estimateWordSpaceThreshold(
                listOf(OcrGlyphBox(0, 9, 0, 14)),
            ) > 0,
        )

        // Two words ("HI" + "OK") with 10px wide glyphs, 2px intra-word gaps, 14px inter-word gap
        val wordBoxes = listOf(
            OcrGlyphBox(0, 9, 0, 14),
            OcrGlyphBox(12, 21, 0, 14),  // gap = 2
            OcrGlyphBox(24, 33, 0, 14),  // gap = 2
            OcrGlyphBox(48, 57, 0, 14),  // gap = 14 (word space)
            OcrGlyphBox(60, 69, 0, 14),  // gap = 2
        )
        val threshold = OfflineOcrEngine.estimateWordSpaceThreshold(wordBoxes)
        assertTrue("Expected threshold between 3 and 14, got $threshold", threshold in 3..14)

        // Unsorted order must yield identical threshold
        assertEquals(threshold, OfflineOcrEngine.estimateWordSpaceThreshold(wordBoxes.reversed()))
    }

    @Test
    fun offlineOcrEngine_cleanupRecognizedText_normalizesWhitespaceBlankLinesAndStripsControlChars() {
        assertEquals("", OfflineOcrEngine.cleanupRecognizedText(""))
        assertEquals("", OfflineOcrEngine.cleanupRecognizedText("   \t\r\n  \u202E  "))

        val dirty = "  \uFEFFHello\t\t  world  \r\n" +
            "\u0000\u0007Привет   мир\u202E!\u007F   \r" +
            "   \n\n\n" +
            "Line\u2066 Three\u2028Line Four  \n\n"
        val expected = "Hello world\nПривет мир!\n\nLine Three\nLine Four"
        assertEquals(expected, OfflineOcrEngine.cleanupRecognizedText(dirty))
    }

    // --- NotePaperCanvas / NoteStyleSheet ---

    @Test
    fun notePaperCanvas_resolvePaperStylePalette_coversAllSixStylesInLightAndDark() {
        assertEquals(6, NotePaperStyle.entries.size)
        for (style in NotePaperStyle.entries) {
            val light = resolvePaperStylePalette(style, isDark = false)
            val dark = resolvePaperStylePalette(style, isDark = true)

            assertFalse("Expected isDark=false for $style", light.isDark)
            assertTrue("Expected isDark=true for $style", dark.isDark)
            assertNotEquals("Light and dark palettes must differ for $style", light, dark)

            if (style == NotePaperStyle.PLAIN) {
                assertEquals(0f, light.spacingDp, 0f)
                assertEquals(0f, light.lineWidthDp, 0f)
                assertEquals(0, light.lineArgb ushr 24)
                assertEquals(0f, dark.spacingDp, 0f)
                assertEquals(0f, dark.lineWidthDp, 0f)
                assertEquals(0, dark.lineArgb ushr 24)
            } else {
                assertTrue("Expected positive spacingDp for light $style", light.spacingDp > 0f)
                assertTrue("Expected positive lineWidthDp for light $style", light.lineWidthDp > 0f)
                assertTrue("Expected visible line alpha for light $style", (light.lineArgb ushr 24) > 0)
                assertTrue("Expected positive spacingDp for dark $style", dark.spacingDp > 0f)
                assertTrue("Expected positive lineWidthDp for dark $style", dark.lineWidthDp > 0f)
                assertTrue("Expected visible line alpha for dark $style", (dark.lineArgb ushr 24) > 0)
            }
        }

        assertEquals(FontFamily.SansSerif, NoteFontStyle.DEFAULT.toFontFamily())
        assertEquals(FontFamily.Serif, NoteFontStyle.SERIF.toFontFamily())
        assertEquals(FontFamily.Monospace, NoteFontStyle.MONO.toFontFamily())
        assertEquals(FontFamily.SansSerif, NoteFontStyle.ROUNDED.toFontFamily())
    }

    @Test
    fun notePaperCanvas_noteBadgeIconForKey_mapsAllTwelveCatalogKeysUniquely() {
        val keys = NoteBadgeCatalog.keys
        assertEquals(12, keys.size)

        val resolvedIcons = keys.map { key ->
            val icon = noteBadgeIconForKey(key)
            assertNotNull("Missing vector icon for badge key '$key'", icon)
            assertEquals(
                "Case-insensitive normalization must resolve identical icon for '$key'",
                icon,
                noteBadgeIconForKey("  ${key.uppercase()}  "),
            )
            icon!!
        }

        assertEquals(
            "All 12 badge keys must map to 12 unique ImageVector instances",
            12,
            resolvedIcons.toSet().size,
        )
        assertEquals(
            "All 12 badge keys must have 12 unique vector icon names",
            12,
            resolvedIcons.map { it.name }.toSet().size,
        )
        assertNull(noteBadgeIconForKey(""))
        assertNull(noteBadgeIconForKey("   "))
        assertNull(noteBadgeIconForKey("nonexistent_badge"))
    }

    // --- OcrImportSheet & NoteAppearanceBindings ---

    @Test
    fun ocrImportSheet_resolveOcrPrivacyAction_blocksSilentDecodeWhenArcaOnlyActive() {
        // Full 2x2 truth table
        assertEquals(
            OcrPrivacyAction.REQUIRE_ARCA_CONFIRMATION,
            resolveOcrPrivacyAction(openAttachmentsOnlyInArca = true, userConfirmedForSession = false),
        )
        assertEquals(
            OcrPrivacyAction.PROCEED_PICKER,
            resolveOcrPrivacyAction(openAttachmentsOnlyInArca = true, userConfirmedForSession = true),
        )
        assertEquals(
            OcrPrivacyAction.PROCEED_PICKER,
            resolveOcrPrivacyAction(openAttachmentsOnlyInArca = false, userConfirmedForSession = false),
        )
        assertEquals(
            OcrPrivacyAction.PROCEED_PICKER,
            resolveOcrPrivacyAction(openAttachmentsOnlyInArca = false, userConfirmedForSession = true),
        )
    }

    @Test
    fun noteAppearanceBindings_insertOcrTextIntoField_insertsCleanlyAndSkipsBlank() {
        assertNull(insertOcrTextIntoField(TextFieldValue("Hello"), "   \n\t  "))

        val intoEmpty = insertOcrTextIntoField(TextFieldValue("", TextRange(0)), "  Scanned text  ")
        assertNotNull(intoEmpty)
        assertEquals("Scanned text", intoEmpty!!.text)
        assertEquals(TextRange(12), intoEmpty.selection)

        val appended = insertOcrTextIntoField(TextFieldValue("Header", TextRange(6)), "OCR line")
        assertNotNull(appended)
        assertEquals("Header\n\nOCR line", appended!!.text)
        assertEquals(TextRange("Header\n\nOCR line".length), appended.selection)
    }

    // --- Deep Links (MainActivity & PharosNotesNav) ---

    @Test
    fun deepLinks_parseSafeNoteDeepLinkAndParseNumericNoteIdFromUid_handleWidgetsAndRemindersSafely() {
        assertEquals("id:", NUMERIC_ID_UID_PREFIX)
        assertEquals("- [ ] ", CHECKLIST_DEEP_LINK_BODY)
        assertEquals("- [ ] ", QUICK_CREATE_CHECKLIST_TEMPLATE)

        // Valid numeric open deep links
        assertEquals(
            PharosDeepLink.OpenNote(noteUid = "id:42", title = null),
            parseSafeNoteDeepLink("pharos://notes/open?id=42"),
        )
        assertEquals(
            PharosDeepLink.OpenNote(noteUid = "id:42", title = null),
            parseSafeNoteDeepLink("pharos-notes://open?id=42"),
        )
        assertEquals(
            PharosDeepLink.OpenNote(noteUid = "id:${Long.MAX_VALUE}", title = null),
            parseSafeNoteDeepLink("pharos://notes/open?id=${Long.MAX_VALUE}"),
        )

        // Invalid numeric open deep links strictly rejected
        for (badUri in listOf(
            "pharos://notes/open?id=0",
            "pharos://notes/open?id=-5",
            "pharos://notes/open?id=abc",
            "pharos://notes/open?id=042",
            "pharos://notes/open?id=",
            "pharos://notes/open?id=99999999999999999999",
            "pharos://notes/open?id=42&id=43",
        )) {
            assertNull("Expected null for invalid open URI: $badUri", parseSafeNoteDeepLink(badUri))
        }

        // Quick-create modes
        val checklistLink = parseSafeNoteDeepLink("pharos://notes/new?mode=checklist")
        assertEquals(PharosDeepLink.CreateNote(body = "- [ ] "), checklistLink)

        val checklistDraft = buildIncomingNoteDraft(
            checklistLink as PharosDeepLink.CreateNote,
            isRussian = false,
        )
        assertEquals("- [ ] ", checklistDraft.body)

        val noteLink = parseSafeNoteDeepLink("pharos://notes/new?mode=note")
        assertEquals(PharosDeepLink.CreateNote(body = null), noteLink)

        assertNull(parseSafeNoteDeepLink("pharos://notes/new?mode=invalid"))

        // Existing UID/title/body deep links remain intact
        assertEquals(
            PharosDeepLink.OpenNote(noteUid = "note-uuid-7", title = "Meeting"),
            parseSafeNoteDeepLink("pharos://notes/open?uid=note-uuid-7&title=Meeting"),
        )
        assertEquals(
            PharosDeepLink.CreateNote(title = "Grocery", body = "Milk"),
            parseSafeNoteDeepLink("pharos://notes/new?title=Grocery&body=Milk"),
        )

        // parseNumericNoteIdFromUid
        assertEquals(42L, parseNumericNoteIdFromUid("id:42"))
        assertEquals(Long.MAX_VALUE, parseNumericNoteIdFromUid("id:${Long.MAX_VALUE}"))
        for (badUid in listOf(
            null,
            "",
            "id:",
            "id:0",
            "id:-5",
            "id:042",
            "id:abc",
            "id:99999999999999999999",
            "uid:42",
            "42",
        )) {
            assertNull("Expected null for invalid UID: $badUid", parseNumericNoteIdFromUid(badUid))
        }
    }

    // --- Static Guards ---

    @Test
    fun staticGuards_ocrPackageHasZeroForbiddenDependenciesNetworkOrLogCalls() {
        val ocrDir = resolveExistingFile(
            "src/main/java/team/pharos/notes/ocr",
            "app-notes/src/main/java/team/pharos/notes/ocr",
        )
        assertTrue("OCR directory must exist", ocrDir.isDirectory)
        val ocrFiles = ocrDir.listFiles { file -> file.isFile && file.extension == "kt" }?.sortedBy { it.name }.orEmpty()
        assertTrue("Expected at least 2 OCR source files", ocrFiles.size >= 2)
        assertTrue(ocrFiles.any { it.name == "OcrPreprocessor.kt" })
        assertTrue(ocrFiles.any { it.name == "OfflineOcrEngine.kt" })

        val forbiddenImportTokens = listOf(
            "com.google.android.gms",
            "com.google.mlkit",
            "com.google.firebase",
            "com.google.android.play",
            "io.sentry",
            "com.mixpanel",
            "com.amplitude",
            "java.net.",
            "javax.net.",
            "okhttp3",
            "retrofit2",
            "io.ktor",
            "android.webkit",
            "android.util.Log",
        )
        val forbiddenUsageRegex = Regex(
            """\b(HttpURLConnection|HttpsURLConnection|OkHttpClient|Retrofit|Firebase|MlKit|TextRecognition|GoogleApiAvailability|Log\.[vdiwe])\b""",
        )

        for (file in ocrFiles) {
            val content = file.readText(Charsets.UTF_8)
            for (token in forbiddenImportTokens) {
                assertFalse(
                    "Forbidden token '$token' found in ${file.name}",
                    content.contains(token, ignoreCase = true),
                )
            }
            val match = forbiddenUsageRegex.find(content)
            assertNull(
                "Forbidden runtime API '${match?.value}' found in ${file.name}",
                match,
            )
            assertFalse("Emoji found in ${file.name}", containsEmoji(content))
        }
    }

    @Test
    fun staticGuards_editorAndWave14CFilesRespect800LocCeilingAndContainZeroEmojis() {
        val editorScreenFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteEditorScreen.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteEditorScreen.kt",
        )
        val editorChromeFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteEditorChrome.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteEditorChrome.kt",
        )
        val appearanceBindingsFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteAppearanceBindings.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteAppearanceBindings.kt",
        )
        val paperCanvasFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotePaperCanvas.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotePaperCanvas.kt",
        )
        val styleSheetFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NoteStyleSheet.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NoteStyleSheet.kt",
        )
        val ocrSheetFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/OcrImportSheet.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/OcrImportSheet.kt",
        )

        val notesListScreenFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesListScreen.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesListScreen.kt",
        )
        val notesListHelpersFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesListHelpers.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesListHelpers.kt",
        )
        val notesListBarsFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesListBars.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesListBars.kt",
        )
        val notesListCardsFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesListCards.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesListCards.kt",
        )
        val notesListCardPartsFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesListCardParts.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesListCardParts.kt",
        )
        val notesListContentFile = resolveExistingFile(
            "src/main/java/team/pharos/notes/ui/NotesListContent.kt",
            "app-notes/src/main/java/team/pharos/notes/ui/NotesListContent.kt",
        )

        val boundedFiles = listOf(
            editorScreenFile,
            editorChromeFile,
            appearanceBindingsFile,
            paperCanvasFile,
            styleSheetFile,
            ocrSheetFile,
            notesListScreenFile,
            notesListHelpersFile,
            notesListBarsFile,
            notesListCardsFile,
            notesListCardPartsFile,
            notesListContentFile,
        )
        for (file in boundedFiles) {
            val lineCount = file.readLines(Charsets.UTF_8).size
            assertTrue("${file.name} exceeds 800 LOC ceiling ($lineCount)", lineCount <= 800)
        }

        val ocrSheetText = ocrSheetFile.readText(Charsets.UTF_8)
        assertTrue(
            "OcrImportSheet.kt must gate decoding through resolveOcrPrivacyAction",
            ocrSheetText.contains("resolveOcrPrivacyAction("),
        )
        assertFalse(
            "OcrImportSheet.kt must not log recognized text via android.util.Log",
            ocrSheetText.contains("android.util.Log"),
        )

        val zeroEmojiFiles = boundedFiles + listOf(
            resolveExistingFile(
                "src/main/java/team/pharos/notes/ui/NotesHelpGuideScreen.kt",
                "app-notes/src/main/java/team/pharos/notes/ui/NotesHelpGuideScreen.kt",
            ),
            resolveExistingFile(
                "src/main/java/team/pharos/notes/MainActivity.kt",
                "app-notes/src/main/java/team/pharos/notes/MainActivity.kt",
            ),
            resolveExistingFile(
                "src/main/java/team/pharos/notes/ui/PharosNotesNav.kt",
                "app-notes/src/main/java/team/pharos/notes/ui/PharosNotesNav.kt",
            ),
            resolveExistingFile(
                "src/main/res/values/strings.xml",
                "app-notes/src/main/res/values/strings.xml",
            ),
            resolveExistingFile(
                "src/main/res/values-ru/strings.xml",
                "app-notes/src/main/res/values-ru/strings.xml",
            ),
        )
        for (file in zeroEmojiFiles) {
            val content = file.readText(Charsets.UTF_8)
            assertFalse("Emoji character found in ${file.name}", containsEmoji(content))
        }
    }

    // --- Helpers ---

    private fun fillRect(
        pixels: BooleanArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) {
        for (y in top..bottom) {
            val rowOffset = y * width
            for (x in left..right) {
                pixels[rowOffset + x] = true
            }
        }
    }

    private fun containsEmoji(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isEmojiRange = cp in 0x1F000..0x1FAFF ||
                cp in 0x2600..0x27BF ||
                cp == 0xFE0F ||
                cp == 0x200D
            if (isEmojiRange) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun resolveExistingFile(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of the expected paths exist: ${candidates.joinToString()}")
}
