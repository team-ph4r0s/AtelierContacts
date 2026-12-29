package team.pharos.messages.sandbox

enum class GuestSafetyLevel {
    SAFE_TEXT,
    SAFE_RASTER_REENCODED,
    SUSPICIOUS,
    BLOCKED_DANGEROUS,
    UNSUPPORTED_USE_ARCA,
}

enum class GuestWarningKind {
    OVERSIZED,
    EMPTY_PAYLOAD,
    EXECUTABLE_BINARY,
    ANDROID_BYTECODE,
    LEGACY_OFFICE_USE_ARCA,
    LEGACY_OFFICE_MACRO,
    BMP_USE_ARCA,
    RIFF_USE_ARCA,
    APK_MANIFEST,
    APK_BYTECODE,
    OOXML_MACRO,
    OFFICE_USE_ARCA,
    ARCHIVE_USE_ARCA,
    ARCHIVE_TOO_MANY_ENTRIES,
    POLYGLOT_ACTIVE_SCRIPT,
    POLYGLOT_APPENDED_ARCHIVE,
    PDF_NONZERO_OFFSET,
    PDF_ACTIVE_TRIGGERS,
    PDF_LARGE_QUICK_SCAN,
    PDF_USE_ARCA,
    ACTIVE_SCRIPT_DETECTED,
    MARKUP_NOT_RENDERED,
    UNKNOWN_BINARY_USE_ARCA,
    XML_RESTRICTED,
    TEXT_TRUNCATED,
    FILENAME_BIDI,
    FILENAME_ZERO_WIDTH,
    FILENAME_CONTROL_CHARS,
    FILENAME_DOUBLE_EXT,
    FILENAME_BIDI_RISKY_EXT,
    MISMATCH_DOC_CONTAINS_EXEC,
    MISMATCH_IMAGE,
    MISMATCH_PDF,
    MISMATCH_TEXT,
    MISMATCH_IMAGE_FORMAT,
    RASTER_REENCODE_FAILED,
    SANDBOX_FILE_MISSING,
    SANDBOX_OPEN_FAILED,
    SANDBOX_TIMEOUT,
    SANDBOX_UNAVAILABLE,
    GENERIC_FALLBACK,
}

data class GuestWarningDescriptor(
    val kind: GuestWarningKind,
    val arg1: String = "",
    val arg2: String = "",
)

private val EXEC_BINARY_REGEX = Regex("""^Executable binary signature detected \((.+)\)$""")
private val ARCHIVE_LIMIT_REGEX = Regex("""^Archive entry inspection stopped at (\d+) entries$""")
private val POLYGLOT_SCRIPT_REGEX = Regex("""^Active script or markup embedded inside (.+) payload \(polyglot\)$""")
private val POLYGLOT_ARCHIVE_REGEX = Regex("""^Appended ZIP/APK container marker detected inside (.+) payload$""")
private val PDF_OFFSET_REGEX = Regex("""^PDF header does not start at byte 0 \(offset (\d+)\)$""")
private val PDF_TRIGGERS_REGEX = Regex("""^PDF contains active or embedded triggers: (.+)$""")
private val ACTIVE_SCRIPT_REGEX = Regex("""^Active script or markup signature detected in (.+) payload$""")
private val MARKUP_PREVIEW_REGEX = Regex("""^(.+) markup is not rendered in guest preview$""")
private val DOUBLE_EXT_REGEX = Regex("""^Suspicious double extension detected \((.+)\)$""")
private val BIDI_RISKY_EXT_REGEX = Regex("""^Bidi override combined with risky extension \((.+)\)$""")
private val MISMATCH_DOC_EXEC_REGEX = Regex("""^MIME/extension mismatch: declared as document/media but contains (.+)$""")
private val MISMATCH_IMAGE_REGEX = Regex("""^MIME/extension mismatch: declared as image but detected (.+)$""")
private val MISMATCH_PDF_REGEX = Regex("""^MIME/extension mismatch: declared as PDF but detected (.+)$""")
private val MISMATCH_TEXT_REGEX = Regex("""^MIME/extension mismatch: declared as plain text but detected (.+)$""")
private val MISMATCH_IMAGE_FMT_REGEX = Regex("""^Declared (.+) MIME does not match detected (.+) magic bytes$""")

internal fun classifyGuestWarning(rawWarning: String): GuestWarningDescriptor {
    val trimmed = rawWarning.trim()
    when (trimmed) {
        "Payload exceeds 16 MiB guest sandbox limit",
        "Attachment exceeds 16 MiB guest sandbox limit; open in Arca",
        -> return GuestWarningDescriptor(GuestWarningKind.OVERSIZED)
        "Attachment payload is empty" -> return GuestWarningDescriptor(GuestWarningKind.EMPTY_PAYLOAD)
        "Android Dalvik executable signature detected (DEX)" ->
            return GuestWarningDescriptor(GuestWarningKind.ANDROID_BYTECODE)
        "Legacy Office document cannot be rendered safely in guest preview; open in Arca" ->
            return GuestWarningDescriptor(GuestWarningKind.LEGACY_OFFICE_USE_ARCA)
        "Possible macro stream detected in legacy Office document" ->
            return GuestWarningDescriptor(GuestWarningKind.LEGACY_OFFICE_MACRO)
        "BMP raster format is not re-encoded in guest preview; open in Arca" ->
            return GuestWarningDescriptor(GuestWarningKind.BMP_USE_ARCA)
        "RIFF container cannot be previewed safely in guest mode; open in Arca" ->
            return GuestWarningDescriptor(GuestWarningKind.RIFF_USE_ARCA)
        "APK package marker detected (AndroidManifest.xml)" ->
            return GuestWarningDescriptor(GuestWarningKind.APK_MANIFEST)
        "APK bytecode marker detected (classes.dex)" ->
            return GuestWarningDescriptor(GuestWarningKind.APK_BYTECODE)
        "Macro-enabled Office archive detected (VBA/macrosheets)" ->
            return GuestWarningDescriptor(GuestWarningKind.OOXML_MACRO)
        "Office documents require Arca for isolated viewing" ->
            return GuestWarningDescriptor(GuestWarningKind.OFFICE_USE_ARCA)
        "Archive files require Arca for isolated viewing" ->
            return GuestWarningDescriptor(GuestWarningKind.ARCHIVE_USE_ARCA)
        "PDF exceeds 1 MiB quick-scan window; open in Arca for full inspection" ->
            return GuestWarningDescriptor(GuestWarningKind.PDF_LARGE_QUICK_SCAN)
        "PDF documents require Arca for isolated viewing" ->
            return GuestWarningDescriptor(GuestWarningKind.PDF_USE_ARCA)
        "Unknown binary format cannot be previewed safely; open in Arca" ->
            return GuestWarningDescriptor(GuestWarningKind.UNKNOWN_BINARY_USE_ARCA)
        "XML markup is restricted in guest preview" ->
            return GuestWarningDescriptor(GuestWarningKind.XML_RESTRICTED)
        "Text preview truncated to 16 KiB" ->
            return GuestWarningDescriptor(GuestWarningKind.TEXT_TRUNCATED)
        "Filename contains bidirectional override characters (possible spoofing)" ->
            return GuestWarningDescriptor(GuestWarningKind.FILENAME_BIDI)
        "Filename contains invisible zero-width characters" ->
            return GuestWarningDescriptor(GuestWarningKind.FILENAME_ZERO_WIDTH)
        "Filename contains control characters" ->
            return GuestWarningDescriptor(GuestWarningKind.FILENAME_CONTROL_CHARS)
        "Raster preview could not be safely re-encoded" ->
            return GuestWarningDescriptor(GuestWarningKind.RASTER_REENCODE_FAILED)
        "Staged attachment file is missing or invalid",
        "Attachment descriptor missing",
        -> return GuestWarningDescriptor(GuestWarningKind.SANDBOX_FILE_MISSING)
        "Unable to open staged attachment for isolated inspection" ->
            return GuestWarningDescriptor(GuestWarningKind.SANDBOX_OPEN_FAILED)
        "Isolated sandbox inspection timed out" ->
            return GuestWarningDescriptor(GuestWarningKind.SANDBOX_TIMEOUT)
        "Sandbox service binder was null",
        "Failed to send attachment to sandbox",
        "Sandbox process terminated during inspection",
        "Sandbox binding died",
        "Failed to bind isolated sandbox service",
        "Sandbox returned an empty report",
        "Sandbox inspection failed safely",
        -> return GuestWarningDescriptor(GuestWarningKind.SANDBOX_UNAVAILABLE)
    }

    EXEC_BINARY_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.EXECUTABLE_BINARY, arg1 = it.groupValues[1])
    }
    ARCHIVE_LIMIT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.ARCHIVE_TOO_MANY_ENTRIES, arg1 = it.groupValues[1])
    }
    POLYGLOT_SCRIPT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.POLYGLOT_ACTIVE_SCRIPT, arg1 = it.groupValues[1])
    }
    POLYGLOT_ARCHIVE_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.POLYGLOT_APPENDED_ARCHIVE, arg1 = it.groupValues[1])
    }
    PDF_OFFSET_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.PDF_NONZERO_OFFSET, arg1 = it.groupValues[1])
    }
    PDF_TRIGGERS_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.PDF_ACTIVE_TRIGGERS, arg1 = it.groupValues[1])
    }
    ACTIVE_SCRIPT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.ACTIVE_SCRIPT_DETECTED, arg1 = it.groupValues[1])
    }
    MARKUP_PREVIEW_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.MARKUP_NOT_RENDERED, arg1 = it.groupValues[1])
    }
    DOUBLE_EXT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.FILENAME_DOUBLE_EXT, arg1 = it.groupValues[1])
    }
    BIDI_RISKY_EXT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.FILENAME_BIDI_RISKY_EXT, arg1 = it.groupValues[1])
    }
    MISMATCH_DOC_EXEC_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.MISMATCH_DOC_CONTAINS_EXEC, arg1 = it.groupValues[1])
    }
    MISMATCH_IMAGE_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.MISMATCH_IMAGE, arg1 = it.groupValues[1])
    }
    MISMATCH_PDF_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.MISMATCH_PDF, arg1 = it.groupValues[1])
    }
    MISMATCH_TEXT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(GuestWarningKind.MISMATCH_TEXT, arg1 = it.groupValues[1])
    }
    MISMATCH_IMAGE_FMT_REGEX.matchEntire(trimmed)?.let {
        return GuestWarningDescriptor(
            GuestWarningKind.MISMATCH_IMAGE_FORMAT,
            arg1 = it.groupValues[1],
            arg2 = it.groupValues[2],
        )
    }

    return GuestWarningDescriptor(GuestWarningKind.GENERIC_FALLBACK)
}

data class GuestInspectionReport(
    val level: GuestSafetyLevel,
    val detectedFormat: String,
    val declaredMime: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val warnings: List<String>,
    val sanitizedTextPreview: String?,
    val reencodedPngBytes: ByteArray?,
    val ranInIsolatedProcess: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as GuestInspectionReport
        return level == other.level &&
            detectedFormat == other.detectedFormat &&
            declaredMime == other.declaredMime &&
            sizeBytes == other.sizeBytes &&
            sha256Hex == other.sha256Hex &&
            warnings == other.warnings &&
            sanitizedTextPreview == other.sanitizedTextPreview &&
            (reencodedPngBytes?.contentEquals(other.reencodedPngBytes) ?: (other.reencodedPngBytes == null)) &&
            ranInIsolatedProcess == other.ranInIsolatedProcess
    }

    override fun hashCode(): Int {
        var result = level.hashCode()
        result = 31 * result + detectedFormat.hashCode()
        result = 31 * result + declaredMime.hashCode()
        result = 31 * result + sizeBytes.hashCode()
        result = 31 * result + sha256Hex.hashCode()
        result = 31 * result + warnings.hashCode()
        result = 31 * result + (sanitizedTextPreview?.hashCode() ?: 0)
        result = 31 * result + (reencodedPngBytes?.contentHashCode() ?: 0)
        result = 31 * result + ranInIsolatedProcess.hashCode()
        return result
    }
}
