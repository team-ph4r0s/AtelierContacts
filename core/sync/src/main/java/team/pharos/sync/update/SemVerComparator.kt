package team.pharos.sync.update

/**
 * Parsed Semantic Versioning value containing core numbers and optional
 * dot-separated prerelease identifiers. Build metadata is ignored.
 */
data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: List<String> = emptyList()
) : Comparable<SemVer> {

    override fun compareTo(other: SemVer): Int {
        val majorCmp = major.compareTo(other.major)
        if (majorCmp != 0) return majorCmp

        val minorCmp = minor.compareTo(other.minor)
        if (minorCmp != 0) return minorCmp

        val patchCmp = patch.compareTo(other.patch)
        if (patchCmp != 0) return patchCmp

        val thisPre = prerelease
        val otherPre = other.prerelease
        if (thisPre.isEmpty() && otherPre.isEmpty()) return 0
        if (thisPre.isEmpty()) return 1
        if (otherPre.isEmpty()) return -1

        val minSize = minOf(thisPre.size, otherPre.size)
        for (i in 0 until minSize) {
            val cmp = comparePrereleaseIdentifier(thisPre[i], otherPre[i])
            if (cmp != 0) return cmp
        }
        return thisPre.size.compareTo(otherPre.size)
    }

    private companion object {
        fun comparePrereleaseIdentifier(a: String, b: String): Int {
            val aNumeric = isAsciiDigits(a)
            val bNumeric = isAsciiDigits(b)
            return when {
                aNumeric && bNumeric -> compareNumericStrings(a, b)
                aNumeric -> -1
                bNumeric -> 1
                else -> a.compareTo(b)
            }
        }

        fun isAsciiDigits(value: String): Boolean {
            return value.isNotEmpty() && value.all { it in '0'..'9' }
        }

        fun compareNumericStrings(a: String, b: String): Int {
            val normA = a.trimStart('0').ifEmpty { "0" }
            val normB = b.trimStart('0').ifEmpty { "0" }
            val lenCmp = normA.length.compareTo(normB.length)
            if (lenCmp != 0) return lenCmp
            return normA.compareTo(normB)
        }
    }
}

/**
 * Pure-Kotlin Semantic Versioning parser and comparator.
 */
object SemVerComparator {

    private val PRERELEASE_ID_REGEX = Regex("^[0-9A-Za-z-]+$")

    /**
     * Parses a version string into a [SemVer].
     *
     * Strips a single leading `v` or `V`, parses `major.minor.patch`,
     * accepts an optional `-prerelease` suffix, and ignores `+build` metadata.
     * Returns `null` if [raw] is not a valid semantic version.
     */
    fun parseSemVer(raw: String): SemVer? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val withoutPrefix = if (trimmed.startsWith('v') || trimmed.startsWith('V')) {
            trimmed.substring(1)
        } else {
            trimmed
        }
        if (withoutPrefix.isEmpty()) return null

        val withoutBuild = withoutPrefix.substringBefore('+')
        val dashIndex = withoutBuild.indexOf('-')
        val corePart = if (dashIndex >= 0) withoutBuild.substring(0, dashIndex) else withoutBuild
        val prereleasePart = if (dashIndex >= 0) withoutBuild.substring(dashIndex + 1) else null

        val coreSegments = corePart.split('.')
        if (coreSegments.size != 3) return null

        val major = parseNonNegativeInt(coreSegments[0]) ?: return null
        val minor = parseNonNegativeInt(coreSegments[1]) ?: return null
        val patch = parseNonNegativeInt(coreSegments[2]) ?: return null

        val prereleaseIds = if (prereleasePart != null) {
            if (prereleasePart.isEmpty()) return null
            val parts = prereleasePart.split('.')
            if (parts.any { it.isEmpty() || !PRERELEASE_ID_REGEX.matches(it) }) return null
            parts
        } else {
            emptyList()
        }

        return SemVer(
            major = major,
            minor = minor,
            patch = patch,
            prerelease = prereleaseIds
        )
    }

    /**
     * Compares two semantic version strings.
     *
     * Prerelease versions always sort lower than their corresponding stable
     * release, and numeric components compare numerically rather than lexically.
     *
     * @throws IllegalArgumentException if either input is not a valid semantic version.
     */
    fun compareVersions(a: String, b: String): Int {
        val parsedA = parseSemVer(a)
            ?: throw IllegalArgumentException("Invalid semantic version: '$a'")
        val parsedB = parseSemVer(b)
            ?: throw IllegalArgumentException("Invalid semantic version: '$b'")
        return parsedA.compareTo(parsedB)
    }

    /**
     * Returns `true` if [candidate] is strictly newer than [current].
     * Returns `false` if either version string is invalid.
     */
    fun isNewerVersion(candidate: String, current: String): Boolean {
        val parsedCandidate = parseSemVer(candidate) ?: return false
        val parsedCurrent = parseSemVer(current) ?: return false
        return parsedCandidate > parsedCurrent
    }

    /**
     * Returns [tagName] trimmed with a single leading `v` or `V` removed.
     */
    fun stripLeadingV(tagName: String): String {
        val trimmed = tagName.trim()
        return if (trimmed.startsWith('v') || trimmed.startsWith('V')) {
            trimmed.substring(1)
        } else {
            trimmed
        }
    }

    private fun parseNonNegativeInt(segment: String): Int? {
        if (segment.isEmpty() || !segment.all { it in '0'..'9' }) return null
        return segment.toIntOrNull()
    }
}
