package team.pharos.suite.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import team.pharos.suite.catalog.InstalledAppInspector
import team.pharos.suite.catalog.SuiteAppEntry
import team.pharos.suite.catalog.SuiteCatalog
import team.pharos.sync.update.GitHubReleaseAsset
import team.pharos.sync.update.GitHubReleaseInfo
import team.pharos.sync.update.GitHubReleaseParser
import team.pharos.sync.update.GitHubReleaseUpdateChecker
import team.pharos.sync.update.ReleaseListOutcome
import team.pharos.sync.update.UpdateCheckOutcome
import team.pharos.sync.update.UpdateFailureReason
import java.io.File
import java.nio.charset.StandardCharsets

data class RepoReleaseSnapshot(
    val repoName: String,
    val latestRelease: GitHubReleaseInfo?,
    val recentReleases: List<GitHubReleaseInfo>,
    val error: UpdateFailureReason? = null,
    val fetchedAtEpochMs: Long = 0L
)

/**
 * Fetches and locally caches sanitized GitHub release metadata for Pharos Suite apps.
 *
 * Uses bounded concurrency against `api.github.com` and stores only non-PII release
 * metadata in app-private storage capped at 512 KiB.
 */
class SuiteUpdateRepository(
    context: Context,
    private val clockMillis: () -> Long = System::currentTimeMillis
) {
    private val appContext: Context = context.applicationContext ?: context
    private val cacheFile: File = File(appContext.filesDir, CACHE_FILE_NAME)
    private val cacheLock = Any()

    fun loadCachedSnapshots(): Map<String, RepoReleaseSnapshot> = synchronized(cacheLock) {
        if (!cacheFile.exists() || !cacheFile.isFile) return emptyMap()
        val fileLength = cacheFile.length()
        if (fileLength <= 0L || fileLength > MAX_CACHE_BYTES) return emptyMap()

        runCatching {
            val raw = cacheFile.readText(StandardCharsets.UTF_8)
            parseCacheJson(raw)
        }.getOrDefault(emptyMap())
    }

    suspend fun refreshAll(): Map<String, RepoReleaseSnapshot> = withContext(Dispatchers.IO) {
        val existingCache = loadCachedSnapshots()
        val semaphore = Semaphore(MAX_CONCURRENT_REQUESTS)
        val refreshedList = coroutineScope {
            SuiteCatalog.ALL_WITH_HUB.map { entry ->
                async {
                    semaphore.withPermit {
                        entry.repoName to fetchSnapshotFor(entry, existingCache[entry.repoName])
                    }
                }
            }.awaitAll()
        }

        val merged = LinkedHashMap<String, RepoReleaseSnapshot>(existingCache)
        for ((repoName, snapshot) in refreshedList) {
            merged[repoName] = snapshot
        }
        saveCachedSnapshots(merged)
        merged
    }

    suspend fun refreshSingle(entry: SuiteAppEntry): RepoReleaseSnapshot = withContext(Dispatchers.IO) {
        val existingCache = loadCachedSnapshots()
        val snapshot = fetchSnapshotFor(entry, existingCache[entry.repoName])
        val updated = LinkedHashMap<String, RepoReleaseSnapshot>(existingCache)
        updated[entry.repoName] = snapshot
        saveCachedSnapshots(updated)
        snapshot
    }

    fun clearCache() {
        synchronized(cacheLock) {
            runCatching {
                if (cacheFile.exists()) {
                    cacheFile.delete()
                }
                val tempFile = tempCacheFile()
                if (tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    private fun fetchSnapshotFor(
        entry: SuiteAppEntry,
        previous: RepoReleaseSnapshot?
    ): RepoReleaseSnapshot {
        val nowMs = clockMillis()
        val installedVersion = runCatching {
            InstalledAppInspector.inspect(appContext, entry).versionName
        }.getOrNull().orEmpty()
        val checker = GitHubReleaseUpdateChecker.create(
            context = appContext,
            repoName = entry.repoName,
            currentVersion = installedVersion.ifBlank { BASELINE_VERSION },
            isOfflineEdition = false
        )

        val latestChecker = GitHubReleaseUpdateChecker.create(
            context = appContext,
            repoName = entry.repoName,
            currentVersion = BASELINE_VERSION,
            isOfflineEdition = false
        )

        var latestRelease: GitHubReleaseInfo? = null
        var latestError: UpdateFailureReason? = null

        when (val outcome = latestChecker.checkForUpdate()) {
            is UpdateCheckOutcome.UpdateAvailable -> {
                latestRelease = outcome.release
            }
            is UpdateCheckOutcome.UpToDate -> {
                latestError = null
            }
            is UpdateCheckOutcome.Failure -> {
                latestError = outcome.reason
            }
            UpdateCheckOutcome.DisabledInOfflineEdition -> {
                latestError = UpdateFailureReason.DISABLED_OFFLINE
            }
            UpdateCheckOutcome.SkippedInterval -> {
                latestError = null
            }
        }

        if (latestError == UpdateFailureReason.RATE_LIMITED ||
            latestError == UpdateFailureReason.BLOCKED_URL ||
            latestError == UpdateFailureReason.DISABLED_OFFLINE
        ) {
            return retainPreviousOnError(entry.repoName, previous, latestError, nowMs)
        }

        var recentReleases: List<GitHubReleaseInfo> = emptyList()
        var listError: UpdateFailureReason? = null

        when (val listOutcome = checker.fetchRecentReleases(limit = RECENT_RELEASES_LIMIT)) {
            is ReleaseListOutcome.Success -> {
                recentReleases = listOutcome.releases
            }
            is ReleaseListOutcome.Failure -> {
                listError = listOutcome.reason
            }
            ReleaseListOutcome.DisabledInOfflineEdition -> {
                listError = UpdateFailureReason.DISABLED_OFFLINE
            }
        }

        val resolvedLatest = latestRelease ?: recentReleases.firstOrNull()
        val combinedHistory = buildHistoryList(resolvedLatest, recentReleases)

        if (resolvedLatest == null && combinedHistory.isEmpty()) {
            val effectiveError = listError ?: latestError
            return if (effectiveError == UpdateFailureReason.NO_RELEASE) {
                RepoReleaseSnapshot(
                    repoName = entry.repoName,
                    latestRelease = null,
                    recentReleases = emptyList(),
                    error = UpdateFailureReason.NO_RELEASE,
                    fetchedAtEpochMs = nowMs
                )
            } else {
                retainPreviousOnError(entry.repoName, previous, effectiveError, nowMs)
            }
        }

        return RepoReleaseSnapshot(
            repoName = entry.repoName,
            latestRelease = resolvedLatest ?: previous?.latestRelease,
            recentReleases = combinedHistory.ifEmpty { previous?.recentReleases.orEmpty() },
            error = if (resolvedLatest != null) null else listError,
            fetchedAtEpochMs = nowMs
        )
    }

    private fun retainPreviousOnError(
        repoName: String,
        previous: RepoReleaseSnapshot?,
        error: UpdateFailureReason?,
        nowMs: Long
    ): RepoReleaseSnapshot {
        return if (previous != null && (previous.latestRelease != null || previous.recentReleases.isNotEmpty())) {
            previous.copy(error = error)
        } else {
            RepoReleaseSnapshot(
                repoName = repoName,
                latestRelease = null,
                recentReleases = emptyList(),
                error = error,
                fetchedAtEpochMs = nowMs
            )
        }
    }

    private fun buildHistoryList(
        latest: GitHubReleaseInfo?,
        recent: List<GitHubReleaseInfo>
    ): List<GitHubReleaseInfo> {
        if (latest == null) return recent.take(RECENT_RELEASES_LIMIT)
        if (recent.any { it.tagName == latest.tagName }) {
            return recent.take(RECENT_RELEASES_LIMIT)
        }
        return (listOf(latest) + recent).take(RECENT_RELEASES_LIMIT)
    }

    private fun saveCachedSnapshots(snapshots: Map<String, RepoReleaseSnapshot>) {
        synchronized(cacheLock) {
            runCatching {
                val serialized = serializeSnapshots(snapshots)
                val bytes = serialized.toByteArray(StandardCharsets.UTF_8)
                if (bytes.size > MAX_CACHE_BYTES) {
                    val compacted = serializeSnapshots(snapshots, includeChangelogs = false)
                    val compactedBytes = compacted.toByteArray(StandardCharsets.UTF_8)
                    if (compactedBytes.size > MAX_CACHE_BYTES) return@runCatching
                    writeAtomically(compactedBytes)
                } else {
                    writeAtomically(bytes)
                }
            }
        }
    }

    private fun writeAtomically(bytes: ByteArray) {
        val parent = cacheFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = tempCacheFile()
        tempFile.writeBytes(bytes)
        if (!tempFile.renameTo(cacheFile)) {
            cacheFile.writeBytes(bytes)
            tempFile.delete()
        }
    }

    private fun tempCacheFile(): File = File(appContext.filesDir, "$CACHE_FILE_NAME.tmp")

    private fun serializeSnapshots(
        snapshots: Map<String, RepoReleaseSnapshot>,
        includeChangelogs: Boolean = true
    ): String {
        val root = JSONObject()
        root.put(KEY_VERSION, CACHE_SCHEMA_VERSION)
        val reposObj = JSONObject()

        for ((repoName, snapshot) in snapshots) {
            val snapObj = JSONObject()
            snapObj.put(KEY_REPO_NAME, repoName)
            snapObj.put(KEY_FETCHED_AT, snapshot.fetchedAtEpochMs)
            snapshot.error?.let { snapObj.put(KEY_ERROR, it.name) }
            snapshot.latestRelease?.let {
                snapObj.put(KEY_LATEST, releaseToJson(it, includeChangelogs))
            }
            val historyArray = JSONArray()
            for (release in snapshot.recentReleases.take(RECENT_RELEASES_LIMIT)) {
                historyArray.put(releaseToJson(release, includeChangelogs))
            }
            snapObj.put(KEY_RECENT, historyArray)
            reposObj.put(repoName, snapObj)
        }

        root.put(KEY_REPOS, reposObj)
        return root.toString()
    }

    private fun releaseToJson(release: GitHubReleaseInfo, includeChangelog: Boolean): JSONObject {
        val obj = JSONObject()
        obj.put(KEY_TAG_NAME, release.tagName)
        obj.put(KEY_VERSION_NAME, release.versionName)
        obj.put(KEY_TITLE, release.title)
        obj.put(KEY_HTML_URL, release.htmlUrl)
        obj.put(KEY_PUBLISHED_AT, release.publishedAtIso)
        obj.put(
            KEY_CHANGELOG,
            if (includeChangelog) release.sanitizedChangelog.take(MAX_CACHED_CHANGELOG_CHARS) else ""
        )
        val assetsArray = JSONArray()
        for (asset in release.assets) {
            val assetObj = JSONObject()
            assetObj.put(KEY_ASSET_NAME, asset.name)
            assetObj.put(KEY_ASSET_SIZE, asset.sizeBytes)
            assetObj.put(KEY_ASSET_URL, asset.downloadUrl)
            assetObj.put(KEY_ASSET_CONTENT_TYPE, asset.contentType)
            assetsArray.put(assetObj)
        }
        obj.put(KEY_ASSETS, assetsArray)
        return obj
    }

    private fun parseCacheJson(raw: String): Map<String, RepoReleaseSnapshot> {
        val root = JSONObject(raw)
        if (root.optInt(KEY_VERSION, -1) != CACHE_SCHEMA_VERSION) {
            return emptyMap()
        }
        val reposObj = root.optJSONObject(KEY_REPOS) ?: return emptyMap()
        val result = LinkedHashMap<String, RepoReleaseSnapshot>()
        val keys = reposObj.keys()
        while (keys.hasNext()) {
            val repoName = keys.next()
            if (SuiteCatalog.byRepoName(repoName) == null) continue
            val snapObj = reposObj.optJSONObject(repoName) ?: continue
            val latest = snapObj.optJSONObject(KEY_LATEST)?.let { jsonToRelease(it, repoName) }
            val recentArray = snapObj.optJSONArray(KEY_RECENT)
            val recent = ArrayList<GitHubReleaseInfo>()
            if (recentArray != null) {
                for (i in 0 until minOf(recentArray.length(), RECENT_RELEASES_LIMIT)) {
                    recentArray.optJSONObject(i)?.let { jsonToRelease(it, repoName) }?.let(recent::add)
                }
            }
            val errorName = snapObj.optString(KEY_ERROR, "")
            val error = if (errorName.isNotBlank()) {
                UpdateFailureReason.entries.firstOrNull { it.name == errorName }
            } else {
                null
            }
            val fetchedAt = snapObj.optLong(KEY_FETCHED_AT, 0L).coerceAtLeast(0L)
            result[repoName] = RepoReleaseSnapshot(
                repoName = repoName,
                latestRelease = latest,
                recentReleases = recent,
                error = error,
                fetchedAtEpochMs = fetchedAt
            )
        }
        return result
    }

    private fun jsonToRelease(obj: JSONObject, repoName: String): GitHubReleaseInfo? {
        val tagName = obj.optString(KEY_TAG_NAME, "").trim()
        val versionName = obj.optString(KEY_VERSION_NAME, "").trim()
        val htmlUrl = obj.optString(KEY_HTML_URL, "").trim()
        if (tagName.isEmpty() ||
            versionName.isEmpty() ||
            !GitHubReleaseParser.isValidReleaseTag(tagName) ||
            !GitHubReleaseParser.isValidReleaseHtmlUrl(htmlUrl, repoName)
        ) {
            return null
        }

        val assetsArray = obj.optJSONArray(KEY_ASSETS)
        val assets = ArrayList<GitHubReleaseAsset>()
        if (assetsArray != null) {
            for (i in 0 until minOf(assetsArray.length(), MAX_CACHED_ASSETS)) {
                val assetObj = assetsArray.optJSONObject(i) ?: continue
                val name = assetObj.optString(KEY_ASSET_NAME, "").trim()
                val downloadUrl = assetObj.optString(KEY_ASSET_URL, "").trim()
                if (name.isEmpty() ||
                    !GitHubReleaseParser.isValidAssetDownloadUrl(downloadUrl, repoName, tagName, name)
                ) {
                    continue
                }
                assets.add(
                    GitHubReleaseAsset(
                        name = name,
                        sizeBytes = assetObj.optLong(KEY_ASSET_SIZE, 0L).coerceAtLeast(0L),
                        downloadUrl = downloadUrl,
                        contentType = assetObj.optString(KEY_ASSET_CONTENT_TYPE, "")
                    )
                )
            }
        }

        return GitHubReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            title = obj.optString(KEY_TITLE, tagName),
            htmlUrl = htmlUrl,
            publishedAtIso = obj.optString(KEY_PUBLISHED_AT, ""),
            sanitizedChangelog = obj.optString(KEY_CHANGELOG, "").take(MAX_CACHED_CHANGELOG_CHARS),
            assets = assets
        )
    }

    companion object {
        const val CACHE_FILE_NAME = "release_cache.json"
        const val MAX_CACHE_BYTES = 512 * 1024
        const val RECENT_RELEASES_LIMIT = 6
        private const val MAX_CONCURRENT_REQUESTS = 3
        private const val MAX_CACHED_ASSETS = 16
        private const val MAX_CACHED_CHANGELOG_CHARS = 4_000
        private const val CACHE_SCHEMA_VERSION = 1
        private const val BASELINE_VERSION = "0.0.0"

        private const val KEY_VERSION = "v"
        private const val KEY_REPOS = "repos"
        private const val KEY_REPO_NAME = "repo"
        private const val KEY_FETCHED_AT = "fetchedAt"
        private const val KEY_ERROR = "error"
        private const val KEY_LATEST = "latest"
        private const val KEY_RECENT = "recent"
        private const val KEY_TAG_NAME = "tag"
        private const val KEY_VERSION_NAME = "ver"
        private const val KEY_TITLE = "title"
        private const val KEY_HTML_URL = "url"
        private const val KEY_PUBLISHED_AT = "published"
        private const val KEY_CHANGELOG = "changelog"
        private const val KEY_ASSETS = "assets"
        private const val KEY_ASSET_NAME = "name"
        private const val KEY_ASSET_SIZE = "size"
        private const val KEY_ASSET_URL = "url"
        private const val KEY_ASSET_CONTENT_TYPE = "type"
    }
}
