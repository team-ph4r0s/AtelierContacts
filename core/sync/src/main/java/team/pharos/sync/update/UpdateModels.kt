package team.pharos.sync.update

/**
 * User-configurable interval for scheduled GitHub release checks.
 */
enum class UpdateCheckInterval(val days: Int) {
    DISABLED(0),
    EVERY_7_DAYS(7),
    EVERY_14_DAYS(14),
    EVERY_21_DAYS(21),
    EVERY_30_DAYS(30);

    companion object {
        /**
         * Resolves a persisted day count to a known [UpdateCheckInterval],
         * defaulting to [EVERY_7_DAYS] for unrecognized values.
         */
        fun fromDays(days: Int): UpdateCheckInterval {
            return entries.firstOrNull { it.days == days } ?: EVERY_7_DAYS
        }
    }
}

/**
 * Validated metadata for a downloadable release asset (APK or checksum file).
 */
data class GitHubReleaseAsset(
    val name: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val contentType: String = ""
)

/**
 * Validated and sanitized metadata for a published GitHub release.
 */
data class GitHubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val htmlUrl: String,
    val publishedAtIso: String,
    val sanitizedChangelog: String,
    val assets: List<GitHubReleaseAsset> = emptyList()
)

/**
 * Classified failure reasons returned by the release update checker.
 */
enum class UpdateFailureReason {
    DISABLED_OFFLINE,
    NETWORK_ERROR,
    RATE_LIMITED,
    INVALID_RESPONSE,
    BLOCKED_URL,
    NO_RELEASE
}

/**
 * Outcome of an update check attempt.
 */
sealed interface UpdateCheckOutcome {
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckOutcome
    data class UpToDate(val currentVersion: String, val latestTag: String?) : UpdateCheckOutcome
    data object SkippedInterval : UpdateCheckOutcome
    data object DisabledInOfflineEdition : UpdateCheckOutcome
    data class Failure(val reason: UpdateFailureReason) : UpdateCheckOutcome
}

/**
 * Outcome of fetching a bounded list of recent published GitHub releases.
 */
sealed interface ReleaseListOutcome {
    data class Success(val releases: List<GitHubReleaseInfo>) : ReleaseListOutcome
    data object DisabledInOfflineEdition : ReleaseListOutcome
    data class Failure(val reason: UpdateFailureReason) : ReleaseListOutcome
}
