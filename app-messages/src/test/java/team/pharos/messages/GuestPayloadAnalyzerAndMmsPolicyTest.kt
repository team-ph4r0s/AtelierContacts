package team.pharos.messages

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.messages.core.MmsAttachmentItem
import team.pharos.messages.core.SmsDirection
import team.pharos.messages.core.SmsMessageItem
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.sandbox.GuestInspectionReport
import team.pharos.messages.sandbox.GuestPayloadAnalyzer
import team.pharos.messages.sandbox.GuestSafetyLevel
import team.pharos.messages.ui.MessagesUiState

class GuestPayloadAnalyzerAndMmsPolicyTest {

    @Test
    fun blocksPeExecutableAndFlagsMimeMismatch() {
        val peBytes = byteArrayOf(0x4D, 0x5A, 0x90.toByte(), 0x00, 0x03, 0x00, 0x00, 0x00)
        val report = GuestPayloadAnalyzer.analyze(
            bytes = peBytes,
            declaredMime = "image/jpeg",
            displayName = "photo.jpg",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
        assertEquals("PE/MZ", report.detectedFormat)
        assertNull(report.sanitizedTextPreview)
        assertTrue(report.warnings.any { it.contains("PE/MZ") })
        assertTrue(report.warnings.any { it.contains("mismatch", ignoreCase = true) })
    }

    @Test
    fun blocksElfExecutable() {
        val elfBytes = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02, 0x01, 0x01, 0x00)
        val report = GuestPayloadAnalyzer.analyze(
            bytes = elfBytes,
            declaredMime = "application/octet-stream",
            displayName = "tool.bin",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
        assertEquals("ELF", report.detectedFormat)
        assertNull(report.sanitizedTextPreview)
    }

    @Test
    fun blocksAllFourMachOMagics() {
        val magics = listOf(
            byteArrayOf(0xFE.toByte(), 0xED.toByte(), 0xFA.toByte(), 0xCE.toByte(), 0x00, 0x00, 0x00, 0x00),
            byteArrayOf(0xFE.toByte(), 0xED.toByte(), 0xFA.toByte(), 0xCF.toByte(), 0x00, 0x00, 0x00, 0x00),
            byteArrayOf(0xCE.toByte(), 0xFA.toByte(), 0xED.toByte(), 0xFE.toByte(), 0x00, 0x00, 0x00, 0x00),
            byteArrayOf(0xCF.toByte(), 0xFA.toByte(), 0xED.toByte(), 0xFE.toByte(), 0x00, 0x00, 0x00, 0x00),
        )
        for (bytes in magics) {
            val report = GuestPayloadAnalyzer.analyze(
                bytes = bytes,
                declaredMime = "application/octet-stream",
                displayName = "sample",
            )
            assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
            assertEquals("Mach-O", report.detectedFormat)
        }
    }

    @Test
    fun blocksDexBytecode() {
        val dexBytes = "dex\n035\u0000payload".toByteArray(Charsets.ISO_8859_1)
        val report = GuestPayloadAnalyzer.analyze(
            bytes = dexBytes,
            declaredMime = "application/octet-stream",
            displayName = "classes.dex",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
        assertEquals("DEX", report.detectedFormat)
    }

    @Test
    fun blocksApkInsideZipByManifestOrClassesDex() {
        val apkWithManifest = createZip(mapOf("AndroidManifest.xml" to "manifest"))
        val report1 = GuestPayloadAnalyzer.analyze(
            bytes = apkWithManifest,
            declaredMime = "application/zip",
            displayName = "update.zip",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report1.level)
        assertEquals("APK", report1.detectedFormat)

        val apkWithDex = createZip(mapOf("classes.dex" to "bytecode"))
        val report2 = GuestPayloadAnalyzer.analyze(
            bytes = apkWithDex,
            declaredMime = "application/octet-stream",
            displayName = "bundle.bin",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report2.level)
        assertEquals("APK", report2.detectedFormat)
    }

    @Test
    fun blocksMacroEnabledOoxmlAndAllowsCleanOoxmlAsUnsupportedUseArca() {
        val macroDoc = createZip(
            mapOf(
                "[Content_Types].xml" to "<Types/>",
                "word/document.xml" to "<w:document/>",
                "word/vbaProject.bin" to "macro",
            )
        )
        val macroReport = GuestPayloadAnalyzer.analyze(
            bytes = macroDoc,
            declaredMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            displayName = "report.docm",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, macroReport.level)
        assertEquals("OOXML-MACRO", macroReport.detectedFormat)

        val macroSheet = createZip(
            mapOf(
                "[Content_Types].xml" to "<Types/>",
                "xl/macrosheets/sheet1.xml" to "<sheet/>",
            )
        )
        val macroSheetReport = GuestPayloadAnalyzer.analyze(
            bytes = macroSheet,
            declaredMime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            displayName = "book.xlsm",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, macroSheetReport.level)

        val cleanDocx = createZip(
            mapOf(
                "[Content_Types].xml" to "<Types/>",
                "word/document.xml" to "<w:document/>",
            )
        )
        val cleanDocxReport = GuestPayloadAnalyzer.analyze(
            bytes = cleanDocx,
            declaredMime = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            displayName = "notes.docx",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, cleanDocxReport.level)
        assertEquals("OOXML", cleanDocxReport.detectedFormat)

        val plainZip = createZip(mapOf("readme.txt" to "hello"))
        val zipReport = GuestPayloadAnalyzer.analyze(
            bytes = plainZip,
            declaredMime = "application/zip",
            displayName = "archive.zip",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, zipReport.level)
        assertEquals("ZIP", zipReport.detectedFormat)
    }

    @Test
    fun blocksPdfWithActiveTriggersAndRoutesCleanPdfToArca() {
        val dangerousTriggers = listOf("/JavaScript", "/JS", "/Launch", "/OpenAction", "/EmbeddedFile")
        for (trigger in dangerousTriggers) {
            val pdfBytes = "%PDF-1.7\n1 0 obj << $trigger (payload) >> endobj\n%%EOF"
                .toByteArray(Charsets.ISO_8859_1)
            val report = GuestPayloadAnalyzer.analyze(
                bytes = pdfBytes,
                declaredMime = "application/pdf",
                displayName = "invoice.pdf",
            )
            assertEquals("Expected BLOCKED_DANGEROUS for $trigger", GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
            assertEquals("PDF", report.detectedFormat)
            assertTrue(report.warnings.any { it.contains(trigger) })
        }

        val cleanPdf = "%PDF-1.7\n1 0 obj << /Type /Catalog /JSON 1 >> endobj\n%%EOF"
            .toByteArray(Charsets.ISO_8859_1)
        val cleanReport = GuestPayloadAnalyzer.analyze(
            bytes = cleanPdf,
            declaredMime = "application/pdf",
            displayName = "statement.pdf",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, cleanReport.level)
        assertEquals("PDF", cleanReport.detectedFormat)
    }

    @Test
    fun blocksHtmlAndSvgWithActiveScriptMarkers() {
        val html = "<!doctype html><html><body><script>alert(1)</script></body></html>"
            .toByteArray(Charsets.UTF_8)
        val htmlReport = GuestPayloadAnalyzer.analyze(
            bytes = html,
            declaredMime = "text/plain",
            displayName = "note.txt",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, htmlReport.level)
        assertNull(htmlReport.sanitizedTextPreview)

        val svg = "<svg xmlns='http://www.w3.org/2000/svg' onload='alert(1)'></svg>"
            .toByteArray(Charsets.UTF_8)
        val svgReport = GuestPayloadAnalyzer.analyze(
            bytes = svg,
            declaredMime = "image/svg+xml",
            displayName = "icon.svg",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, svgReport.level)
        assertEquals("SVG", svgReport.detectedFormat)

        val onerrorPayload = "<img src=x onerror=javascript:alert(1)>".toByteArray(Charsets.UTF_8)
        val onerrorReport = GuestPayloadAnalyzer.analyze(
            bytes = onerrorPayload,
            declaredMime = "text/plain",
            displayName = "snippet.txt",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, onerrorReport.level)
    }

    @Test
    fun blocksBidiAndDoubleExtensionFilenameSpoofing() {
        val safeText = "Hello from sender".toByteArray(Charsets.UTF_8)
        val bidiReport = GuestPayloadAnalyzer.analyze(
            bytes = safeText,
            declaredMime = "text/plain",
            displayName = "invoice\u202Etxt.apk",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, bidiReport.level)
        assertNull(bidiReport.sanitizedTextPreview)
        assertTrue(bidiReport.warnings.any { it.contains("bidirectional", ignoreCase = true) })

        val doubleExtReport = GuestPayloadAnalyzer.analyze(
            bytes = safeText,
            declaredMime = "application/pdf",
            displayName = "invoice.pdf.exe",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, doubleExtReport.level)
        assertTrue(doubleExtReport.warnings.any { it.contains("double extension", ignoreCase = true) })
    }

    @Test
    fun producesTruncatedControlStrippedPlainTextPreview() {
        val strippedDirect = GuestPayloadAnalyzer.sanitizePlainText("Hello\u0000\u0007\u202E\u200B World")
        assertEquals("Hello World", strippedDirect)

        val raw = "Hello\u0007\u202E\u200B World\nLine 2\tOK\r\n" + "A".repeat(20_000)
        val report = GuestPayloadAnalyzer.analyze(
            bytes = raw.toByteArray(Charsets.UTF_8),
            declaredMime = "text/plain",
            displayName = "message.txt",
            ranInIsolatedProcess = true,
        )
        assertEquals(GuestSafetyLevel.SAFE_TEXT, report.level)
        assertEquals("TEXT", report.detectedFormat)
        assertTrue(report.ranInIsolatedProcess)
        val preview = report.sanitizedTextPreview
        assertNotNull(preview)
        assertTrue(preview!!.toByteArray(Charsets.UTF_8).size <= GuestPayloadAnalyzer.MAX_TEXT_PREVIEW_BYTES)
        assertFalse(preview.contains('\u0000'))
        assertFalse(preview.contains('\u0007'))
        assertFalse(preview.contains('\u202E'))
        assertFalse(preview.contains('\u200B'))
        assertTrue(preview.startsWith("Hello World\nLine 2\tOK\r\n"))
        assertTrue(report.warnings.any { it.contains("16 KiB") })
    }

    @Test
    fun identifiesSafeRasterFormatsAndComputesSha256() {
        val pngHeader = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D,
        )
        val pngReport = GuestPayloadAnalyzer.analyze(
            bytes = pngHeader,
            declaredMime = "image/png",
            displayName = "pic.png",
        )
        assertEquals(GuestSafetyLevel.SAFE_RASTER_REENCODED, pngReport.level)
        assertEquals("PNG", pngReport.detectedFormat)
        assertEquals(64, pngReport.sha256Hex.length)

        val emptySha = GuestPayloadAnalyzer.computeSha256Hex(ByteArray(0))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", emptySha)
    }

    @Test
    fun inspectionReportEqualityHandlesByteArrayContents() {
        val first = GuestInspectionReport(
            level = GuestSafetyLevel.SAFE_RASTER_REENCODED,
            detectedFormat = "PNG",
            declaredMime = "image/png",
            sizeBytes = 12L,
            sha256Hex = "abc",
            warnings = emptyList(),
            sanitizedTextPreview = null,
            reencodedPngBytes = byteArrayOf(1, 2, 3),
            ranInIsolatedProcess = true,
        )
        val second = first.copy(reencodedPngBytes = byteArrayOf(1, 2, 3))
        val different = first.copy(reencodedPngBytes = byteArrayOf(1, 2, 4))
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertNotEquals(first, different)
    }

    @Test
    fun defaultUiStateRequiresArcaAndModelsStayBackwardCompatible() {
        val state = MessagesUiState()
        assertTrue(state.openAttachmentsOnlyInArca)
        assertFalse(state.isGuestInspecting)
        assertFalse(state.showArcaRequiredSheet)
        assertFalse(state.arcaUntrustedSignature)
        assertNull(state.guestInspectionReport)

        val legacyMessage = SmsMessageItem(
            id = 1L,
            threadId = 10L,
            address = "+79990001122",
            body = "Hi",
            timestampMillis = 123456L,
            direction = SmsDirection.INCOMING,
        )
        assertFalse(legacyMessage.isMms)
        assertTrue(legacyMessage.attachments.isEmpty())

        val attachment = MmsAttachmentItem(
            partId = 5L,
            messageId = 2L,
            mimeType = "application/pdf",
            fileName = "doc.pdf",
            sizeBytes = 1024L,
        )
        assertEquals(5L, attachment.partId)
    }

    @Test
    fun handoffExtensionAllowlistRejectsDangerousExtensions() {
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("malware.apk", "application/vnd.android.package-archive"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("script.sh", "text/x-shellscript"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("page.html", "text/html"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("vector.svg", "image/svg+xml"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("payload.exe", "application/octet-stream"))
        assertEquals("pdf", SmsRepository.resolveSafeHandoffExtension("invoice.pdf", "application/octet-stream"))
        assertEquals("jpg", SmsRepository.resolveSafeHandoffExtension("noext", "image/jpeg"))
        assertEquals("txt", SmsRepository.resolveSafeHandoffExtension("note\u202E.txt", "text/plain"))
    }

    @Test
    fun blocksCaseInsensitiveVbaMacroNamesAndMultidexApk() {
        val macroVariants = listOf(
            mapOf("[Content_Types].xml" to "<Types/>", "WORD/VBAPROJECT.BIN" to "macro"),
            mapOf("[Content_Types].xml" to "<Types/>", "Xl/MacroSheets/Sheet1.xml" to "<sheet/>"),
            mapOf("[Content_Types].xml" to "<Types/>", "word/vbaData.xml" to "<vba/>"),
            mapOf("scripts/Payload.VBA" to "sub auto_open()"),
        )
        for (entries in macroVariants) {
            val report = GuestPayloadAnalyzer.analyze(
                bytes = createZip(entries),
                declaredMime = "application/zip",
                displayName = "doc.docx",
            )
            assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
            assertEquals("OOXML-MACRO", report.detectedFormat)
        }

        val multidexApk = createZip(mapOf("classes2.dex" to "bytecode"))
        val multidexReport = GuestPayloadAnalyzer.analyze(
            bytes = multidexApk,
            declaredMime = "application/zip",
            displayName = "bundle.zip",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, multidexReport.level)
        assertEquals("APK", multidexReport.detectedFormat)
    }

    @Test
    fun blocksSvgXlinkJavascriptAndActiveHtmlAttributes() {
        val payloads = listOf(
            Triple(
                "<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink'><a xlink:href='javascript:alert(1)'></a></svg>",
                "image/svg+xml",
                "SVG",
            ),
            Triple("<div onclick=\"alert(1)\">click</div>", "text/html", "HTML"),
            Triple("<iframe src='https://example.invalid'></iframe>", "text/plain", "SCRIPT"),
            Triple("<object data='payload'></object>", "text/plain", "SCRIPT"),
            Triple("<embed src='payload'>", "text/plain", "SCRIPT"),
            Triple("< script>alert(1)</script>", "text/plain", "SCRIPT"),
            Triple("vbscript:msgbox(1)", "text/plain", "SCRIPT"),
        )
        for ((content, mime, expectedFormat) in payloads) {
            val report = GuestPayloadAnalyzer.analyze(
                bytes = content.toByteArray(Charsets.UTF_8),
                declaredMime = mime,
                displayName = "sample.txt",
            )
            assertEquals("Expected BLOCKED_DANGEROUS for $content", GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
            assertEquals(expectedFormat, report.detectedFormat)
            assertNull(report.sanitizedTextPreview)
        }
    }

    @Test
    fun flagsNonUtf8BinaryDisguisedAsTextPlain() {
        val invalidUtf8 = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x80.toByte(), 0xC0.toByte(), 0xAF.toByte())
        val report = GuestPayloadAnalyzer.analyze(
            bytes = invalidUtf8,
            declaredMime = "text/plain; charset=utf-8",
            displayName = "notes.txt",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, report.level)
        assertEquals("BINARY", report.detectedFormat)
        assertEquals("text/plain", report.declaredMime)
        assertNull(report.sanitizedTextPreview)
        assertTrue(report.warnings.any { it.contains("mismatch", ignoreCase = true) })
    }

    @Test
    fun flagsEmptyOversizedAndTruncatedPayloadsSafely() {
        val emptyReport = GuestPayloadAnalyzer.analyze(
            bytes = ByteArray(0),
            declaredMime = "text/plain",
            displayName = "empty.txt",
        )
        assertEquals(GuestSafetyLevel.SUSPICIOUS, emptyReport.level)
        assertEquals("EMPTY", emptyReport.detectedFormat)
        assertNull(emptyReport.sanitizedTextPreview)

        val truncatedZip = GuestPayloadAnalyzer.analyze(
            bytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04),
            declaredMime = "application/zip",
            displayName = "cut.zip",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, truncatedZip.level)
        assertEquals("ZIP", truncatedZip.detectedFormat)

        val truncatedPdf = GuestPayloadAnalyzer.analyze(
            bytes = "%PDF-".toByteArray(Charsets.US_ASCII),
            declaredMime = "application/pdf",
            displayName = "cut.pdf",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, truncatedPdf.level)
        assertEquals("PDF", truncatedPdf.detectedFormat)

        val truncatedRiff = GuestPayloadAnalyzer.analyze(
            bytes = "RIFF1234".toByteArray(Charsets.US_ASCII),
            declaredMime = "image/webp",
            displayName = "cut.webp",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, truncatedRiff.level)
        assertEquals("RIFF", truncatedRiff.detectedFormat)

        val oversized = ByteArray(GuestPayloadAnalyzer.MAX_PAYLOAD_BYTES + 1)
        val oversizedReport = GuestPayloadAnalyzer.analyze(
            bytes = oversized,
            declaredMime = "application/octet-stream",
            displayName = "huge.bin",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, oversizedReport.level)
        assertEquals("OVERSIZED", oversizedReport.detectedFormat)
        assertEquals(oversized.size.toLong(), oversizedReport.sizeBytes)
        assertEquals(64, oversizedReport.sha256Hex.length)
        assertNull(oversizedReport.sanitizedTextPreview)
    }

    @Test
    fun handlesZipWithPathTraversalEntryNamesWithoutExtracting() {
        val traversalApk = createZip(
            mapOf(
                "../../etc/passwd" to "root:x:0:0",
                "AndroidManifest.xml" to "<manifest/>",
            )
        )
        val apkReport = GuestPayloadAnalyzer.analyze(
            bytes = traversalApk,
            declaredMime = "application/zip",
            displayName = "pkg.zip",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, apkReport.level)
        assertEquals("APK", apkReport.detectedFormat)

        val traversalZip = createZip(mapOf("../../evil.txt" to "content"))
        val zipReport = GuestPayloadAnalyzer.analyze(
            bytes = traversalZip,
            declaredMime = "application/zip",
            displayName = "archive.zip",
        )
        assertEquals(GuestSafetyLevel.UNSUPPORTED_USE_ARCA, zipReport.level)
        assertEquals("ZIP", zipReport.detectedFormat)
    }

    @Test
    fun verifiesKnownSha256AndAllFourRasterFormatsAndMimeMismatches() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            GuestPayloadAnalyzer.computeSha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )

        val rasters = listOf(
            Triple(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()), "image/jpeg", "JPEG"),
            Triple("GIF87a\u0001\u0000\u0001\u0000".toByteArray(Charsets.ISO_8859_1), "image/gif", "GIF"),
            Triple("GIF89a\u0001\u0000\u0001\u0000".toByteArray(Charsets.ISO_8859_1), "image/gif", "GIF"),
            Triple("RIFF\u0010\u0000\u0000\u0000WEBPVP8 ".toByteArray(Charsets.ISO_8859_1), "image/webp", "WEBP"),
        )
        for ((bytes, mime, format) in rasters) {
            val report = GuestPayloadAnalyzer.analyze(bytes, mime, "pic.${format.lowercase()}")
            assertEquals(GuestSafetyLevel.SAFE_RASTER_REENCODED, report.level)
            assertEquals(format, report.detectedFormat)
        }

        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val wrongImageMime = GuestPayloadAnalyzer.analyze(pngBytes, "image/jpeg", "pic.png")
        assertEquals(GuestSafetyLevel.SUSPICIOUS, wrongImageMime.level)
        assertTrue(wrongImageMime.warnings.any { it.contains("PNG", ignoreCase = true) })

        val gifAsText = GuestPayloadAnalyzer.analyze(
            "GIF89a\u0001\u0000".toByteArray(Charsets.ISO_8859_1),
            "text/plain",
            "note.txt",
        )
        assertEquals(GuestSafetyLevel.SUSPICIOUS, gifAsText.level)
        assertTrue(gifAsText.warnings.any { it.contains("mismatch", ignoreCase = true) })
    }

    @Test
    fun blocksPdfOpenActionAtNonZeroOffsetAndReportsBothWarnings() {
        val prefix = ByteArray(16) { ' '.code.toByte() }
        val pdfBody = "%PDF-1.7\n1 0 obj << /OpenAction 2 0 R >> endobj\n%%EOF"
            .toByteArray(Charsets.ISO_8859_1)
        val report = GuestPayloadAnalyzer.analyze(
            bytes = prefix + pdfBody,
            declaredMime = "application/pdf",
            displayName = "statement.pdf",
        )
        assertEquals(GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
        assertEquals("PDF", report.detectedFormat)
        assertTrue(report.warnings.any { it.contains("offset 16") })
        assertTrue(report.warnings.any { it.contains("/OpenAction") })
    }

    @Test
    fun blocksBidiIsolatesZeroWidthControlsAndDoubleExtensions() {
        val safeText = "hello".toByteArray(Charsets.UTF_8)
        val names = listOf(
            "doc\u2066.txt",
            "doc\u200B.txt",
            "doc\u0007.txt",
            "doc\u0000.txt",
            "report.pdf.docm",
            "image.jpg.svg",
            "notes.txt.html",
        )
        for (name in names) {
            val report = GuestPayloadAnalyzer.analyze(safeText, "text/plain", name)
            assertEquals("Expected BLOCKED_DANGEROUS for $name", GuestSafetyLevel.BLOCKED_DANGEROUS, report.level)
            assertNull(report.sanitizedTextPreview)
        }
    }

    @Test
    fun verifiesSafeHandoffExtensionBlocksDoubleExtensionAndTraversal() {
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("../../evil.apk", "application/octet-stream"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("doc.pdf.apk", "application/octet-stream"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("doc.txt.exe", "application/octet-stream"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("photo.jpg.sh", "application/octet-stream"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("notes.md", "text/markdown"))
        assertEquals("pdf", SmsRepository.resolveSafeHandoffExtension("doc.pdf.apk", "application/pdf"))
        assertEquals("pdf", SmsRepository.resolveSafeHandoffExtension("report.PDF", "application/octet-stream"))
        assertEquals("bin", SmsRepository.resolveSafeHandoffExtension("", "application/octet-stream"))
    }

    private fun createZip(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            for ((name, body) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(body.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
