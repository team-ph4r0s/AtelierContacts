package team.pharos.messages.sandbox

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Pure JVM payload classifier used inside the isolated sandbox service.
 *
 * Inspects magic bytes, archive entry names (without decompressing entries),
 * active document/script markers, filename spoofing, and MIME/extension consistency.
 * Produces a bounded, control-stripped UTF-8 preview only for genuinely plain text.
 */
object GuestPayloadAnalyzer {

    const val MAX_PAYLOAD_BYTES: Int = 16 * 1024 * 1024
    const val MAX_TEXT_PREVIEW_BYTES: Int = 16 * 1024
    private const val MAX_ZIP_ENTRIES_SCANNED: Int = 256
    private const val MAX_SIGNATURE_SCAN_BYTES: Int = 1024 * 1024
    private const val PDF_HEADER_SEARCH_LIMIT: Int = 1024
    private const val BINARY_SAMPLE_LIMIT: Int = 64 * 1024
    private const val MAX_CONTROL_CHAR_RATIO: Double = 0.05

    private val MAGIC_PE = byteArrayOf(0x4D, 0x5A)
    private val MAGIC_ELF = byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
    private val MAGIC_MACHO_32_BE = byteArrayOf(0xFE.toByte(), 0xED.toByte(), 0xFA.toByte(), 0xCE.toByte())
    private val MAGIC_MACHO_64_BE = byteArrayOf(0xFE.toByte(), 0xED.toByte(), 0xFA.toByte(), 0xCF.toByte())
    private val MAGIC_MACHO_32_LE = byteArrayOf(0xCE.toByte(), 0xFA.toByte(), 0xED.toByte(), 0xFE.toByte())
    private val MAGIC_MACHO_64_LE = byteArrayOf(0xCF.toByte(), 0xFA.toByte(), 0xED.toByte(), 0xFE.toByte())
    private val MAGIC_DEX = byteArrayOf(0x64, 0x65, 0x78, 0x0A)
    private val MAGIC_ZIP_LOCAL = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val MAGIC_ZIP_EMPTY = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
    private val MAGIC_ZIP_SPANNED = byteArrayOf(0x50, 0x4B, 0x07, 0x08)
    private val MAGIC_PDF = "%PDF-".toByteArray(Charsets.US_ASCII)
    private val MAGIC_OLE = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
    )
    private val MAGIC_PNG = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    private val MAGIC_JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val MAGIC_GIF87 = "GIF87a".toByteArray(Charsets.US_ASCII)
    private val MAGIC_GIF89 = "GIF89a".toByteArray(Charsets.US_ASCII)
    private val MAGIC_RIFF = "RIFF".toByteArray(Charsets.US_ASCII)
    private val MAGIC_WEBP = "WEBP".toByteArray(Charsets.US_ASCII)
    private val MAGIC_BMP = byteArrayOf(0x42, 0x4D)

    private val PDF_ACTIVE_TRIGGER_REGEX = Regex(
        """/(?:JavaScript|JS|Launch|OpenAction|EmbeddedFile|AA|AcroForm|XFA|URI|SubmitForm|RichMedia|GoToR|GoToE)(?![A-Za-z0-9])""",
    )
    private val PDF_HEX_ESCAPE_REGEX = Regex("""#([0-9A-Fa-f]{2})""")
    private val ACTIVE_MARKUP_REGEX = Regex(
        """(?:<\s*script\b|\bon(?:load|error|click|mouseover|mouseenter|pointerover|focus|submit|toggle|animationstart|animationend|transitionend)\s*=|\bjavascript\s*:|\bvbscript\s*:|\bdata\s*:\s*(?:text/html|image/svg\+xml)|<\s*(?:iframe|object|embed|foreignObject|animate|set|base)\b|<\s*meta\b[^>]*http-equiv\s*=\s*["']?refresh)""",
        RegexOption.IGNORE_CASE,
    )
    private val DEX_ENTRY_REGEX = Regex("""classes\d*\.dex""", RegexOption.IGNORE_CASE)
    private val UTF16_VBA_MARKER = "VBA".toByteArray(Charsets.UTF_16LE)
    private val UTF16_VBA_PROJECT_MARKER = "_VBA_PROJECT".toByteArray(Charsets.UTF_16LE)
    private val HTML_OR_SVG_REGEX = Regex(
        """(?:<!\s*doctype\s+html\b|<\s*html\b|<\s*svg\b|<\s*head\b|<\s*body\b)""",
        RegexOption.IGNORE_CASE,
    )
    private val XML_DECLARATION_REGEX = Regex(
        """^\s*<\?xml\b""",
        RegexOption.IGNORE_CASE,
    )
    private val JS_CODE_HINT_REGEX = Regex(
        """(?:\bfunction\s+[A-Za-z_$][\w$]*\s*\(|\bdocument\.(?:write|cookie|createElement)\b|\bwindow\.(?:location|open)\b|\beval\s*\()""",
        RegexOption.IGNORE_CASE,
    )

    private val DANGEROUS_EXTENSIONS = setOf(
        "apk", "aab", "dex", "exe", "dll", "sys", "bat", "cmd", "ps1", "psm1",
        "sh", "bash", "js", "mjs", "jse", "vbs", "vbe", "wsf", "hta", "scr",
        "com", "msi", "msp", "jar", "so", "elf", "macho", "lnk", "pif",
        "docm", "xlsm", "pptm", "dotm", "xltm", "potm", "svg", "svgz",
        "html", "htm", "xhtml",
    )

    private val DECOY_EXTENSIONS = setOf(
        "txt", "pdf", "jpg", "jpeg", "png", "gif", "webp", "bmp",
        "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "rtf", "mp3", "mp4",
    )

    private val SAFE_RASTER_FORMATS = setOf("PNG", "JPEG", "GIF", "WEBP")
    private val EXECUTABLE_FORMATS = setOf("PE/MZ", "ELF", "Mach-O", "DEX")

    fun analyze(
        bytes: ByteArray,
        declaredMime: String,
        displayName: String,
        ranInIsolatedProcess: Boolean = false,
    ): GuestInspectionReport {
        val normalizedMime = declaredMime.trim().lowercase(Locale.ROOT).substringBefore(';').trim()
        val sha256Hex = computeSha256Hex(bytes)
        val warnings = mutableListOf<String>()

        if (bytes.size > MAX_PAYLOAD_BYTES) {
            warnings.add("Payload exceeds 16 MiB guest sandbox limit")
            return GuestInspectionReport(
                level = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
                detectedFormat = "OVERSIZED",
                declaredMime = normalizedMime,
                sizeBytes = bytes.size.toLong(),
                sha256Hex = sha256Hex,
                warnings = warnings,
                sanitizedTextPreview = null,
                reencodedPngBytes = null,
                ranInIsolatedProcess = ranInIsolatedProcess,
            )
        }

        val nameSpoofFlags = inspectFilename(displayName)
        warnings.addAll(nameSpoofFlags)
        val hasDangerousNameSpoof = nameSpoofFlags.isNotEmpty()

        val formatResult = detectFormatAndRisk(bytes, normalizedMime, displayName)
        warnings.addAll(formatResult.warnings)

        val mismatchWarnings = checkMimeAndExtensionConsistency(
            detectedFormat = formatResult.format,
            declaredMime = normalizedMime,
            displayName = displayName,
        )
        warnings.addAll(mismatchWarnings)

        val finalLevel = resolveVerdict(
            baseLevel = formatResult.baseLevel,
            detectedFormat = formatResult.format,
            hasDangerousNameSpoof = hasDangerousNameSpoof,
            hasMismatch = mismatchWarnings.isNotEmpty(),
        )

        val sanitizedPreview = if (finalLevel == GuestSafetyLevel.SAFE_TEXT) {
            formatResult.sanitizedTextPreview
        } else {
            null
        }

        return GuestInspectionReport(
            level = finalLevel,
            detectedFormat = formatResult.format,
            declaredMime = normalizedMime,
            sizeBytes = bytes.size.toLong(),
            sha256Hex = sha256Hex,
            warnings = warnings.distinct(),
            sanitizedTextPreview = sanitizedPreview,
            reencodedPngBytes = null,
            ranInIsolatedProcess = ranInIsolatedProcess,
        )
    }

    fun sanitizePlainText(raw: String, maxBytes: Int = MAX_TEXT_PREVIEW_BYTES): String {
        val builder = StringBuilder(minOf(raw.length, maxBytes))
        var byteCount = 0
        var i = 0
        while (i < raw.length) {
            val codePoint = raw.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            if (!isDisallowedControlOrInvisible(codePoint)) {
                val utf8Len = utf8ByteLength(codePoint)
                if (byteCount + utf8Len > maxBytes) {
                    break
                }
                builder.appendCodePoint(codePoint)
                byteCount += utf8Len
            }
            i += charCount
        }
        return builder.toString()
    }

    fun computeSha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = CharArray(digest.size * 2)
        val alphabet = "0123456789abcdef"
        for (idx in digest.indices) {
            val v = digest[idx].toInt() and 0xFF
            hex[idx * 2] = alphabet[v ushr 4]
            hex[idx * 2 + 1] = alphabet[v and 0x0F]
        }
        return String(hex)
    }

    private fun detectFormatAndRisk(
        bytes: ByteArray,
        normalizedMime: String,
        displayName: String,
    ): FormatInspection {
        if (bytes.isEmpty()) {
            return FormatInspection(
                format = "EMPTY",
                baseLevel = GuestSafetyLevel.SUSPICIOUS,
                warnings = listOf("Attachment payload is empty"),
            )
        }

        // 1. Executables
        when {
            startsWith(bytes, MAGIC_PE) -> return FormatInspection(
                format = "PE/MZ",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = listOf("Executable binary signature detected (PE/MZ)"),
            )
            startsWith(bytes, MAGIC_ELF) -> return FormatInspection(
                format = "ELF",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = listOf("Executable binary signature detected (ELF)"),
            )
            isMachO(bytes) -> return FormatInspection(
                format = "Mach-O",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = listOf("Executable binary signature detected (Mach-O)"),
            )
            startsWith(bytes, MAGIC_DEX) -> return FormatInspection(
                format = "DEX",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = listOf("Android Dalvik executable signature detected (DEX)"),
            )
        }

        // 2. ZIP / APK / OOXML
        if (startsWith(bytes, MAGIC_ZIP_LOCAL) ||
            startsWith(bytes, MAGIC_ZIP_EMPTY) ||
            startsWith(bytes, MAGIC_ZIP_SPANNED)
        ) {
            return inspectZipContainer(bytes)
        }

        // 3. PDF
        val pdfOffset = indexOf(bytes, MAGIC_PDF, PDF_HEADER_SEARCH_LIMIT)
        if (pdfOffset >= 0) {
            return inspectPdf(bytes, pdfOffset)
        }

        // 4. Legacy OLE Office document
        if (startsWith(bytes, MAGIC_OLE)) {
            val warnings = mutableListOf("Legacy Office document cannot be rendered safely in guest preview; open in Arca")
            val scanLimit = minOf(bytes.size, MAX_SIGNATURE_SCAN_BYTES)
            val ascii = String(bytes, 0, scanLimit, Charsets.ISO_8859_1)
            val hasAsciiMacro = ascii.contains("VBA", ignoreCase = false) && ascii.contains("Macros", ignoreCase = true)
            val hasUtf16Macro = indexOf(bytes, UTF16_VBA_PROJECT_MARKER, scanLimit) >= 0 ||
                (indexOf(bytes, UTF16_VBA_MARKER, scanLimit) >= 0 && ascii.contains("_VBA_PROJECT", ignoreCase = true))
            if (hasAsciiMacro || hasUtf16Macro) {
                warnings.add("Possible macro stream detected in legacy Office document")
                return FormatInspection(
                    format = "OLE-MACRO",
                    baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                    warnings = warnings,
                )
            }
            return FormatInspection(
                format = "OLE",
                baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
                warnings = warnings,
            )
        }

        // 5. Raster images (with polyglot scan before allowing stripped re-encode)
        when {
            startsWith(bytes, MAGIC_PNG) -> return inspectRasterPolyglot(bytes, "PNG")
            startsWith(bytes, MAGIC_JPEG) -> return inspectRasterPolyglot(bytes, "JPEG")
            startsWith(bytes, MAGIC_GIF87) || startsWith(bytes, MAGIC_GIF89) -> return inspectRasterPolyglot(bytes, "GIF")
            isWebp(bytes) -> return inspectRasterPolyglot(bytes, "WEBP")
            startsWith(bytes, MAGIC_BMP) -> return FormatInspection(
                format = "BMP",
                baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
                warnings = listOf("BMP raster format is not re-encoded in guest preview; open in Arca"),
            )
            startsWith(bytes, MAGIC_RIFF) -> return FormatInspection(
                format = "RIFF",
                baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
                warnings = listOf("RIFF container cannot be previewed safely in guest mode; open in Arca"),
            )
        }

        // 6. Text / markup / active script detection
        return inspectTextOrUnknown(bytes, normalizedMime, displayName)
    }

    private fun inspectZipContainer(bytes: ByteArray): FormatInspection {
        var entryCount = 0
        var hasAndroidManifest = false
        var hasClassesDex = false
        var hasMacro = false
        var hasOoxmlContentTypes = false
        var hasOoxmlFolders = false

        var parseStoppedEarly = false
        val parseOutcome = runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && entryCount < MAX_ZIP_ENTRIES_SCANNED) {
                    entryCount++
                    val name = entry.name.replace('\\', '/')
                    val lower = name.lowercase(Locale.ROOT)
                    if (lower == "androidmanifest.xml" || lower.endsWith("/androidmanifest.xml")) {
                        hasAndroidManifest = true
                    }
                    if (lower.matches(Regex("""(?:.*/)?classes\d*\.dex"""))) {
                        hasClassesDex = true
                    }
                    if (lower.contains("vbaproject.bin") ||
                        lower.contains("macrosheets") ||
                        lower.contains("vbadata.xml") ||
                        lower.endsWith(".vba")
                    ) {
                        hasMacro = true
                    }
                    if (lower == "[content_types].xml") {
                        hasOoxmlContentTypes = true
                    }
                    if (lower.startsWith("word/") || lower.startsWith("xl/") || lower.startsWith("ppt/")) {
                        hasOoxmlFolders = true
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
                if (entry != null) {
                    parseStoppedEarly = true
                }
            }
        }

        // Fallback name scan whenever parsing produced no entries, stopped early, or threw.
        if (entryCount == 0 || parseStoppedEarly || parseOutcome.isFailure) {
            val scanLimit = minOf(bytes.size, MAX_SIGNATURE_SCAN_BYTES)
            val rawLower = String(bytes, 0, scanLimit, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
            if (rawLower.contains("androidmanifest.xml")) hasAndroidManifest = true
            if (DEX_ENTRY_REGEX.containsMatchIn(rawLower)) hasClassesDex = true
            if (rawLower.contains("vbaproject.bin") ||
                rawLower.contains("macrosheets") ||
                rawLower.contains("vbadata.xml") ||
                rawLower.contains(".vba")
            ) {
                hasMacro = true
            }
            if (rawLower.contains("[content_types].xml")) hasOoxmlContentTypes = true
            if (rawLower.contains("word/") || rawLower.contains("xl/") || rawLower.contains("ppt/")) {
                hasOoxmlFolders = true
            }
        }

        if (hasAndroidManifest || hasClassesDex) {
            val warnings = mutableListOf<String>()
            if (hasAndroidManifest) warnings.add("APK package marker detected (AndroidManifest.xml)")
            if (hasClassesDex) warnings.add("APK bytecode marker detected (classes.dex)")
            return FormatInspection(
                format = "APK",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = warnings,
            )
        }

        if (hasMacro) {
            return FormatInspection(
                format = "OOXML-MACRO",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = listOf("Macro-enabled Office archive detected (VBA/macrosheets)"),
            )
        }

        if (hasOoxmlContentTypes && hasOoxmlFolders) {
            return FormatInspection(
                format = "OOXML",
                baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
                warnings = listOf("Office documents require Arca for isolated viewing"),
            )
        }

        val warnings = mutableListOf("Archive files require Arca for isolated viewing")
        if (parseStoppedEarly || entryCount >= MAX_ZIP_ENTRIES_SCANNED) {
            warnings.add("Archive entry inspection stopped at $MAX_ZIP_ENTRIES_SCANNED entries")
            return FormatInspection(
                format = "ZIP",
                baseLevel = GuestSafetyLevel.SUSPICIOUS,
                warnings = warnings,
            )
        }
        return FormatInspection(
            format = "ZIP",
            baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
            warnings = warnings,
        )
    }

    private fun inspectRasterPolyglot(bytes: ByteArray, format: String): FormatInspection {
        val scanLimit = minOf(bytes.size, MAX_SIGNATURE_SCAN_BYTES)
        val ascii = String(bytes, 0, scanLimit, Charsets.ISO_8859_1)
        val warnings = mutableListOf<String>()
        if (ACTIVE_MARKUP_REGEX.containsMatchIn(ascii)) {
            warnings.add("Active script or markup embedded inside $format payload (polyglot)")
            return FormatInspection(
                format = "$format-POLYGLOT",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = warnings,
            )
        }
        if (indexOf(bytes, MAGIC_ZIP_EMPTY, scanLimit) >= 0) {
            warnings.add("Appended ZIP/APK container marker detected inside $format payload")
            return FormatInspection(
                format = "$format-POLYGLOT",
                baseLevel = GuestSafetyLevel.SUSPICIOUS,
                warnings = warnings,
            )
        }
        return FormatInspection(
            format = format,
            baseLevel = GuestSafetyLevel.SAFE_RASTER_REENCODED,
        )
    }

    private fun decodePdfNameHexEscapes(ascii: String): String {
        if ('#' !in ascii) return ascii
        return PDF_HEX_ESCAPE_REGEX.replace(ascii) { match ->
            val byteVal = match.groupValues[1].toIntOrNull(16)
            if (byteVal != null && byteVal in 0x20..0x7E) byteVal.toChar().toString() else match.value
        }
    }

    private fun inspectPdf(bytes: ByteArray, headerOffset: Int): FormatInspection {
        val warnings = mutableListOf<String>()
        if (headerOffset > 0) {
            warnings.add("PDF header does not start at byte 0 (offset $headerOffset)")
        }
        val scanLimit = minOf(bytes.size, MAX_SIGNATURE_SCAN_BYTES)
        val ascii = decodePdfNameHexEscapes(String(bytes, 0, scanLimit, Charsets.ISO_8859_1))
        val triggers = PDF_ACTIVE_TRIGGER_REGEX.findAll(ascii)
            .map { it.value }
            .distinct()
            .sorted()
            .toList()

        if (triggers.isNotEmpty()) {
            warnings.add("PDF contains active or embedded triggers: ${triggers.joinToString(", ")}")
            return FormatInspection(
                format = "PDF",
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = warnings,
            )
        }
        if (bytes.size > MAX_SIGNATURE_SCAN_BYTES) {
            warnings.add("PDF exceeds 1 MiB quick-scan window; open in Arca for full inspection")
        }

        warnings.add("PDF documents require Arca for isolated viewing")
        return FormatInspection(
            format = "PDF",
            baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
            warnings = warnings,
        )
    }

    private fun inspectTextOrUnknown(
        bytes: ByteArray,
        normalizedMime: String,
        displayName: String,
    ): FormatInspection {
        val decoded = decodeStrictUtf8OrNull(bytes)
        val sampleText = decoded ?: run {
            val scanLimit = minOf(bytes.size, BINARY_SAMPLE_LIMIT)
            String(bytes, 0, scanLimit, Charsets.ISO_8859_1)
        }

        val hasActiveMarkup = ACTIVE_MARKUP_REGEX.containsMatchIn(sampleText)
        val hasHtmlOrSvg = HTML_OR_SVG_REGEX.containsMatchIn(sampleText)
        val hasJsHints = JS_CODE_HINT_REGEX.containsMatchIn(sampleText)
        val hasXmlDecl = XML_DECLARATION_REGEX.containsMatchIn(sampleText)
        val declaredExt = extractFinalExtension(displayName)

        if (hasActiveMarkup || (hasJsHints && (normalizedMime.contains("javascript") || declaredExt == "js" || declaredExt == "mjs"))) {
            val format = when {
                sampleText.contains("<svg", ignoreCase = true) || normalizedMime == "image/svg+xml" -> "SVG"
                hasHtmlOrSvg || normalizedMime == "text/html" -> "HTML"
                else -> "SCRIPT"
            }
            return FormatInspection(
                format = format,
                baseLevel = GuestSafetyLevel.BLOCKED_DANGEROUS,
                warnings = listOf("Active script or markup signature detected in $format payload"),
            )
        }

        if (hasHtmlOrSvg || normalizedMime == "image/svg+xml" || normalizedMime == "text/html" ||
            declaredExt in setOf("html", "htm", "xhtml", "svg", "svgz")
        ) {
            val format = if (sampleText.contains("<svg", ignoreCase = true) || normalizedMime == "image/svg+xml" || declaredExt.startsWith("svg")) {
                "SVG"
            } else {
                "HTML"
            }
            return FormatInspection(
                format = format,
                baseLevel = GuestSafetyLevel.SUSPICIOUS,
                warnings = listOf("$format markup is not rendered in guest preview"),
            )
        }

        if (decoded == null || isLikelyBinary(bytes)) {
            return FormatInspection(
                format = "BINARY",
                baseLevel = GuestSafetyLevel.UNSUPPORTED_USE_ARCA,
                warnings = listOf("Unknown binary format cannot be previewed safely; open in Arca"),
            )
        }

        if (hasXmlDecl || normalizedMime == "application/xml" || normalizedMime == "text/xml") {
            return FormatInspection(
                format = "XML",
                baseLevel = GuestSafetyLevel.SUSPICIOUS,
                warnings = listOf("XML markup is restricted in guest preview"),
            )
        }

        val sanitized = sanitizePlainText(decoded, MAX_TEXT_PREVIEW_BYTES)
        val warnings = mutableListOf<String>()
        if (decoded.toByteArray(Charsets.UTF_8).size > MAX_TEXT_PREVIEW_BYTES) {
            warnings.add("Text preview truncated to 16 KiB")
        }
        return FormatInspection(
            format = "TEXT",
            baseLevel = GuestSafetyLevel.SAFE_TEXT,
            warnings = warnings,
            sanitizedTextPreview = sanitized,
        )
    }

    private fun inspectFilename(displayName: String): List<String> {
        if (displayName.isBlank()) return emptyList()
        val warnings = mutableListOf<String>()

        var hasBidi = false
        var hasZeroWidth = false
        var hasControl = false
        val stripped = StringBuilder(displayName.length)

        var i = 0
        while (i < displayName.length) {
            val cp = displayName.codePointAt(i)
            when {
                isBidiChar(cp) -> hasBidi = true
                isZeroWidthChar(cp) -> hasZeroWidth = true
                cp <= 0x1F || cp in 0x7F..0x9F -> hasControl = true
                else -> stripped.appendCodePoint(cp)
            }
            i += Character.charCount(cp)
        }

        if (hasBidi) {
            warnings.add("Filename contains bidirectional override characters (possible spoofing)")
        }
        if (hasZeroWidth) {
            warnings.add("Filename contains invisible zero-width characters")
        }
        if (hasControl) {
            warnings.add("Filename contains control characters")
        }

        val cleanName = stripped.toString().substringAfterLast('/').substringAfterLast('\\')
        val segments = cleanName.split('.').filter { it.isNotBlank() }
        if (segments.size >= 3) {
            val finalExt = segments.last().lowercase(Locale.ROOT)
            val prevExt = segments[segments.size - 2].lowercase(Locale.ROOT)
            if (finalExt in DANGEROUS_EXTENSIONS && prevExt in DECOY_EXTENSIONS) {
                warnings.add("Suspicious double extension detected (.$prevExt.$finalExt)")
            }
        } else if (hasBidi && segments.size >= 2) {
            val finalExt = segments.last().lowercase(Locale.ROOT)
            if (finalExt in DANGEROUS_EXTENSIONS) {
                warnings.add("Bidi override combined with risky extension (.$finalExt)")
            }
        }

        return warnings
    }

    private fun checkMimeAndExtensionConsistency(
        detectedFormat: String,
        declaredMime: String,
        displayName: String,
    ): List<String> {
        val warnings = mutableListOf<String>()
        val ext = extractFinalExtension(displayName)

        val claimsImage = declaredMime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")
        val claimsText = declaredMime == "text/plain" || ext == "txt"
        val claimsPdf = declaredMime == "application/pdf" || ext == "pdf"
        val claimsOffice = ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx")

        if (detectedFormat in EXECUTABLE_FORMATS || detectedFormat == "APK") {
            if (claimsImage || claimsText || claimsPdf || claimsOffice) {
                warnings.add("MIME/extension mismatch: declared as document/media but contains $detectedFormat")
            }
            return warnings
        }

        if (claimsImage && detectedFormat !in SAFE_RASTER_FORMATS && detectedFormat != "BMP" && detectedFormat != "SVG") {
            warnings.add("MIME/extension mismatch: declared as image but detected $detectedFormat")
        } else if (claimsPdf && detectedFormat != "PDF") {
            warnings.add("MIME/extension mismatch: declared as PDF but detected $detectedFormat")
        } else if (claimsText && detectedFormat != "TEXT" && detectedFormat != "EMPTY") {
            warnings.add("MIME/extension mismatch: declared as plain text but detected $detectedFormat")
        } else if (claimsImage && detectedFormat in SAFE_RASTER_FORMATS) {
            if (declaredMime == "image/png" && detectedFormat != "PNG") {
                warnings.add("Declared PNG MIME does not match detected $detectedFormat magic bytes")
            } else if ((declaredMime == "image/jpeg" || declaredMime == "image/jpg") && detectedFormat != "JPEG") {
                warnings.add("Declared JPEG MIME does not match detected $detectedFormat magic bytes")
            } else if (declaredMime == "image/gif" && detectedFormat != "GIF") {
                warnings.add("Declared GIF MIME does not match detected $detectedFormat magic bytes")
            } else if (declaredMime == "image/webp" && detectedFormat != "WEBP") {
                warnings.add("Declared WebP MIME does not match detected $detectedFormat magic bytes")
            }
        }

        return warnings
    }

    private fun resolveVerdict(
        baseLevel: GuestSafetyLevel,
        detectedFormat: String,
        hasDangerousNameSpoof: Boolean,
        hasMismatch: Boolean,
    ): GuestSafetyLevel {
        if (baseLevel == GuestSafetyLevel.BLOCKED_DANGEROUS) {
            return GuestSafetyLevel.BLOCKED_DANGEROUS
        }
        if (hasDangerousNameSpoof) {
            return GuestSafetyLevel.BLOCKED_DANGEROUS
        }
        if (detectedFormat in EXECUTABLE_FORMATS || detectedFormat == "APK" || detectedFormat == "OOXML-MACRO") {
            return GuestSafetyLevel.BLOCKED_DANGEROUS
        }
        if (hasMismatch && (baseLevel == GuestSafetyLevel.SAFE_TEXT || baseLevel == GuestSafetyLevel.SAFE_RASTER_REENCODED)) {
            return GuestSafetyLevel.SUSPICIOUS
        }
        return baseLevel
    }

    private fun decodeStrictUtf8OrNull(bytes: ByteArray): String? = runCatching {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrNull()

    private fun isLikelyBinary(bytes: ByteArray): Boolean {
        val sampleSize = minOf(bytes.size, BINARY_SAMPLE_LIMIT)
        if (sampleSize == 0) return true
        var controlCount = 0
        for (i in 0 until sampleSize) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true
            if (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D) {
                controlCount++
            }
        }
        return controlCount.toDouble() / sampleSize.toDouble() > MAX_CONTROL_CHAR_RATIO
    }

    private fun extractFinalExtension(displayName: String): String {
        val clean = displayName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filterNot { isBidiChar(it.code) || isZeroWidthChar(it.code) }
            .trim()
        val dot = clean.lastIndexOf('.')
        if (dot < 0 || dot == clean.lastIndex) return ""
        return clean.substring(dot + 1).lowercase(Locale.ROOT)
    }

    private fun isMachO(bytes: ByteArray): Boolean =
        startsWith(bytes, MAGIC_MACHO_32_BE) ||
            startsWith(bytes, MAGIC_MACHO_64_BE) ||
            startsWith(bytes, MAGIC_MACHO_32_LE) ||
            startsWith(bytes, MAGIC_MACHO_64_LE)

    private fun isWebp(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return startsWith(bytes, MAGIC_RIFF) &&
            bytes[8] == MAGIC_WEBP[0] &&
            bytes[9] == MAGIC_WEBP[1] &&
            bytes[10] == MAGIC_WEBP[2] &&
            bytes[11] == MAGIC_WEBP[3]
    }

    private fun startsWith(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, maxOffset: Int): Int {
        val limit = minOf(haystack.size - needle.size, maxOffset)
        if (limit < 0) return -1
        for (offset in 0..limit) {
            var match = true
            for (j in needle.indices) {
                if (haystack[offset + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match) return offset
        }
        return -1
    }

    private fun isBidiChar(codePoint: Int): Boolean =
        codePoint in 0x202A..0x202E ||
            codePoint in 0x2066..0x2069 ||
            codePoint == 0x200E ||
            codePoint == 0x200F ||
            codePoint == 0x061C

    private fun isZeroWidthChar(codePoint: Int): Boolean =
        codePoint in 0x200B..0x200D ||
            codePoint == 0x2060 ||
            codePoint == 0xFEFF

    private fun isDisallowedControlOrInvisible(codePoint: Int): Boolean {
        if (codePoint == '\n'.code || codePoint == '\r'.code || codePoint == '\t'.code) {
            return false
        }
        return codePoint < 0x20 ||
            codePoint in 0x7F..0x9F ||
            isBidiChar(codePoint) ||
            isZeroWidthChar(codePoint)
    }

    private fun utf8ByteLength(codePoint: Int): Int = when {
        codePoint <= 0x7F -> 1
        codePoint <= 0x7FF -> 2
        codePoint <= 0xFFFF -> 3
        else -> 4
    }

    private data class FormatInspection(
        val format: String,
        val baseLevel: GuestSafetyLevel,
        val warnings: List<String> = emptyList(),
        val sanitizedTextPreview: String? = null,
    )
}
