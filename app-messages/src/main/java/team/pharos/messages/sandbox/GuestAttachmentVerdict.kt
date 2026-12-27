package team.pharos.messages.sandbox

enum class GuestSafetyLevel {
    SAFE_TEXT,
    SAFE_RASTER_REENCODED,
    SUSPICIOUS,
    BLOCKED_DANGEROUS,
    UNSUPPORTED_USE_ARCA,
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
