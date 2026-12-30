package team.pharos.files.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.text.format.DateFormat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.core.FileEntry
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType
import team.pharos.files.data.classifyRecentFilter

enum class RecentDateBucket {
    TODAY,
    YESTERDAY,
    THIS_WEEK,
    EARLIER
}

data class RecentFileGroup(
    val bucket: RecentDateBucket,
    val entries: List<FileEntry>
)

/**
 * Groups recent entries into chronological calendar buckets using [LocalDate] boundaries in [zone]:
 * - [RecentDateBucket.TODAY]: on or after [nowMillis]'s local date
 * - [RecentDateBucket.YESTERDAY]: exactly 1 calendar day before today
 * - [RecentDateBucket.THIS_WEEK]: 2..6 calendar days before today (rolling 7-day window)
 * - [RecentDateBucket.EARLIER]: 7 or more calendar days before today, or non-positive timestamps
 *
 * Entries inside each bucket are sorted newest-first; empty buckets are omitted.
 */
fun groupRecentFilesByBucket(
    entries: List<FileEntry>,
    nowMillis: Long,
    zone: ZoneId = ZoneId.systemDefault()
): List<RecentFileGroup> {
    if (entries.isEmpty()) return emptyList()

    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val yesterday = today.minusDays(1L)
    val weekCutoffExclusive = today.minusDays(7L)

    val buckets = linkedMapOf<RecentDateBucket, MutableList<FileEntry>>()
    for (entry in entries) {
        val bucket = resolveDateBucket(
            lastModifiedMillis = entry.lastModifiedMillis,
            today = today,
            yesterday = yesterday,
            weekCutoffExclusive = weekCutoffExclusive,
            zone = zone
        )
        buckets.getOrPut(bucket) { mutableListOf() }.add(entry)
    }

    val entryComparator = compareByDescending<FileEntry> { it.lastModifiedMillis }
        .thenBy { it.name.lowercase(Locale.ROOT) }
        .thenBy { it.path }

    return RecentDateBucket.entries.mapNotNull { bucket ->
        val groupEntries = buckets[bucket]
        if (groupEntries.isNullOrEmpty()) {
            null
        } else {
            RecentFileGroup(bucket = bucket, entries = groupEntries.sortedWith(entryComparator))
        }
    }
}

/**
 * Filters recent file entries by [RecentMediaFilter] using [classifyRecentFilter].
 */
fun filterRecentFiles(
    entries: List<FileEntry>,
    filter: RecentMediaFilter
): List<FileEntry> {
    if (filter == RecentMediaFilter.ALL) return entries.toList()
    return entries.filter { entry ->
        !entry.isDirectory && classifyRecentFilter(entry.name, entry.mimeType) == filter
    }
}

internal fun shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca: Boolean): Boolean =
    !openFilesOnlyInArca

private fun resolveDateBucket(
    lastModifiedMillis: Long,
    today: LocalDate,
    yesterday: LocalDate,
    weekCutoffExclusive: LocalDate,
    zone: ZoneId
): RecentDateBucket {
    if (lastModifiedMillis <= 0L) return RecentDateBucket.EARLIER
    val entryDate = Instant.ofEpochMilli(lastModifiedMillis).atZone(zone).toLocalDate()
    return when {
        !entryDate.isBefore(today) -> RecentDateBucket.TODAY
        entryDate == yesterday -> RecentDateBucket.YESTERDAY
        entryDate.isAfter(weekCutoffExclusive) -> RecentDateBucket.THIS_WEEK
        else -> RecentDateBucket.EARLIER
    }
}

private val HubHairlineWidth = 0.5.dp
private val HubSelectedBorderWidth = 1.dp
private val HubBottomPadding = 96.dp
private val HubIconPlateSize = 40.dp
private val HubCategoryPlateSize = 36.dp
private val HubThumbSize = 44.dp
private val HubIconSize = 20.dp
private val HubSmallIconSize = 18.dp
private val HubStorageBarHeight = 8.dp
private val HubChipVisualHeight = 36.dp
private val HubCategoryMinHeight = 56.dp
private val HubRecentRowMinHeight = 60.dp

private const val HUB_SOFT_TINT_ALPHA = 0.12f
private const val HUB_STORAGE_WARNING_THRESHOLD = 0.80f
private const val HUB_STORAGE_DANGER_THRESHOLD = 0.92f
private const val HUB_BAR_ANIM_MS = 280
private const val HUB_TIME_24H = "HH:mm"
private const val HUB_TIME_12H = "h:mm a"
private const val HUB_SHORT_DATE = "d MMM"
private const val HUB_FULL_DATE = "d MMM yyyy"
private const val HUB_FORMATTER_CACHE_LIMIT = 12

private const val THUMB_MAX_DIM_PX = 128
private const val THUMB_MAX_DECODED_PIXELS = 256L * 256L
private const val THUMB_MAX_SAMPLE_SIZE = 256
private const val THUMB_MAX_SOURCE_BYTES = 50L * 1024L * 1024L

private val THUMBNAIL_EXTENSIONS = setOf(
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "ico"
)
private val SKIP_THUMBNAIL_EXTENSIONS = setOf(
    "svg", "raw", "dng", "cr2", "nef", "arw", "tif", "tiff"
)
private val EXIF_EXTENSIONS = setOf("jpg", "jpeg", "webp", "heic", "heif")
private val CODE_EXTENSIONS = setOf(
    "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "json", "xml",
    "yaml", "yml", "html", "css", "sql", "sh", "toml", "ini", "c", "cpp", "h", "rs", "go"
)

private data class HubCategoryItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val iconTint: Color,
    val plateColor: Color,
    val onClick: () -> Unit
)

private data class RecentVisualStyle(
    val icon: ImageVector,
    val tint: Color,
    val plateColor: Color
)

private data class HubFormatterKey(val localeTag: String, val is24Hour: Boolean)

private data class HubDateFormatters(
    val time: DateTimeFormatter,
    val sameYear: DateTimeFormatter,
    val otherYear: DateTimeFormatter
)

private object HubFormatterStore {
    private val cache = ConcurrentHashMap<HubFormatterKey, HubDateFormatters>()

    fun get(locale: Locale, is24Hour: Boolean): HubDateFormatters {
        val key = HubFormatterKey(locale.toLanguageTag(), is24Hour)
        return cache[key] ?: run {
            val created = HubDateFormatters(
                time = DateTimeFormatter.ofPattern(if (is24Hour) HUB_TIME_24H else HUB_TIME_12H, locale),
                sameYear = DateTimeFormatter.ofPattern(HUB_SHORT_DATE, locale),
                otherYear = DateTimeFormatter.ofPattern(HUB_FULL_DATE, locale)
            )
            if (cache.size >= HUB_FORMATTER_CACHE_LIMIT) cache.clear()
            cache.putIfAbsent(key, created) ?: created
        }
    }
}

private object RecentThumbnailCache {
    private const val MAX_CACHE_ENTRIES = 48
    private const val MAX_FAILED_KEYS = 64

    private val lock = Any()
    private var generation = 0L
    private val bitmaps = object : LinkedHashMap<String, ImageBitmap>(MAX_CACHE_ENTRIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }
    private val failed = object : LinkedHashMap<String, Boolean>(MAX_FAILED_KEYS + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
            size > MAX_FAILED_KEYS
    }

    fun keyFor(entry: FileEntry): String = "${entry.path}:${entry.lastModifiedMillis}:${entry.sizeBytes}"

    fun getCached(key: String): ImageBitmap? = synchronized(lock) { bitmaps[key] }

    fun clear() {
        synchronized(lock) {
            generation++
            bitmaps.clear()
            failed.clear()
        }
    }

    suspend fun load(entry: FileEntry, openFilesOnlyInArca: Boolean): ImageBitmap? {
        if (!shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)) return null
        val key = keyFor(entry)
        val loadGeneration = synchronized(lock) {
            bitmaps[key]?.let { return it }
            if (failed.containsKey(key)) return null
            generation
        }

        val decoded = withContext(Dispatchers.IO) { decodeSafeThumbnail(entry.path) }
        synchronized(lock) {
            if (generation != loadGeneration) return null
            if (decoded != null) {
                bitmaps[key] = decoded
                failed.remove(key)
            } else {
                failed[key] = true
            }
        }
        return decoded
    }

    private fun decodeSafeThumbnail(path: String): ImageBitmap? {
        return try {
            val file = File(path)
            if (!file.exists() || !file.isFile || !file.canRead()) return null
            if (Files.isSymbolicLink(file.toPath())) return null
            val sizeBytes = file.length()
            if (sizeBytes <= 0L || sizeBytes > THUMB_MAX_SOURCE_BYTES) return null

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val rawWidth = bounds.outWidth
            val rawHeight = bounds.outHeight
            if (rawWidth <= 0 || rawHeight <= 0) return null

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = computeInSampleSize(rawWidth, rawHeight, THUMB_MAX_DIM_PX)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = BitmapFactory.decodeFile(path, decodeOptions) ?: return null
            val scaled = scaleDownIfNeeded(decoded, THUMB_MAX_DIM_PX)
            val oriented = applyExifOrientationIfNeeded(path, scaled)
            oriented.asImageBitmap()
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun computeInSampleSize(rawWidth: Int, rawHeight: Int, maxDimPx: Int): Int {
        var sample = 1
        if (rawWidth > maxDimPx || rawHeight > maxDimPx) {
            val halfW = rawWidth / 2
            val halfH = rawHeight / 2
            while ((halfW / sample) >= maxDimPx && (halfH / sample) >= maxDimPx) {
                sample *= 2
            }
        }
        while (
            (rawWidth.toLong() / sample) * (rawHeight.toLong() / sample) > THUMB_MAX_DECODED_PIXELS &&
            sample < THUMB_MAX_SAMPLE_SIZE
        ) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxDimPx: Int): Bitmap {
        val width = source.width
        val height = source.height
        if (width <= maxDimPx && height <= maxDimPx) return source
        val scale = maxDimPx.toFloat() / maxOf(width, height).toFloat()
        val targetWidth = (width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
        if (scaled !== source) source.recycle()
        return scaled
    }

    private fun applyExifOrientationIfNeeded(path: String, source: Bitmap): Bitmap {
        if (extractExtension(path) !in EXIF_EXTENSIONS) return source
        val orientation = try {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            return source
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return source
        }
        val rotated = try {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } catch (_: OutOfMemoryError) {
            return source
        } catch (_: Exception) {
            return source
        }
        if (rotated !== source) source.recycle()
        return rotated
    }
}

@Composable
fun FilesRecentsHub(
    storageAccessStatus: StorageAccessStatus,
    allFilesOnboardingDismissed: Boolean,
    storageRoots: List<StorageRoot>,
    activeRootId: String,
    recentFiles: List<FileEntry>,
    recentFilter: RecentMediaFilter,
    isRu: Boolean,
    onRequestAllFilesAccess: () -> Unit,
    onDismissOnboarding: () -> Unit,
    onSelectRoot: (StorageRoot) -> Unit,
    onFilterSelect: (RecentMediaFilter) -> Unit,
    onEntryClick: (FileEntry) -> Unit,
    onOpenCategory: (RecentMediaFilter) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenNetwork: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenDownloads: (() -> Unit)? = null,
    showNetworkCategory: Boolean = true,
    openFilesOnlyInArca: Boolean = true
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val listState = rememberLazyListState()
    val allowInProcessThumbnails = shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)

    LaunchedEffect(allowInProcessThumbnails) {
        if (!allowInProcessThumbnails) {
            RecentThumbnailCache.clear()
        }
    }

    val locale = remember(configuration, isRu) {
        val configLocale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
        val configIsRu = configLocale.language.equals("ru", ignoreCase = true)
        when {
            isRu && configIsRu -> configLocale
            isRu -> Locale.forLanguageTag("ru")
            !isRu && !configIsRu -> configLocale
            else -> Locale.US
        }
    }
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val formatters = remember(locale, is24Hour) { HubFormatterStore.get(locale, is24Hour) }
    val zoneId = remember { ZoneId.systemDefault() }
    val bucketNowMillis = remember(recentFiles, recentFilter) { System.currentTimeMillis() }
    val currentYear = remember(bucketNowMillis, zoneId) {
        Instant.ofEpochMilli(bucketNowMillis).atZone(zoneId).year
    }

    val showOnboardingCard = storageAccessStatus == StorageAccessStatus.SAF_OR_SANDBOX_ONLY &&
        !allFilesOnboardingDismissed
    val primaryStorageRoot = remember(storageRoots, activeRootId) {
        selectPrimaryStorageRoot(storageRoots, activeRootId)
    }
    val filteredRecents = remember(recentFiles, recentFilter) {
        filterRecentFiles(recentFiles, recentFilter)
    }
    val groupedRecents = remember(filteredRecents, bucketNowMillis, zoneId) {
        groupRecentFilesByBucket(filteredRecents, bucketNowMillis, zoneId)
    }
    val categoryRows = buildQuickCategories(
        isRu = isRu,
        showNetworkCategory = showNetworkCategory,
        onOpenDownloads = {
            haptics.tick()
            onOpenDownloads?.invoke() ?: onOpenCategory(RecentMediaFilter.ALL)
        },
        onOpenCategory = { filter ->
            haptics.tick()
            onOpenCategory(filter)
        },
        onOpenTrash = { haptics.tick(); onOpenTrash() },
        onOpenVault = { haptics.tick(); onOpenVault() },
        onOpenNetwork = { haptics.tick(); onOpenNetwork() }
    ).chunked(2)

    val colors = PharosTheme.colors
    val cardBorder = remember(colors.isDark, colors.hairline) {
        if (!colors.isDark) BorderStroke(HubHairlineWidth, colors.hairline) else null
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = PharosSpacing.sm, bottom = HubBottomPadding),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (showOnboardingCard) {
            item(key = "all_files_onboarding", contentType = "onboarding") {
                AllFilesAccessOnboardingCard(
                    isRu = isRu,
                    border = cardBorder,
                    onRequestAccess = { haptics.tick(); onRequestAllFilesAccess() },
                    onDismiss = { haptics.tick(); onDismissOnboarding() },
                    modifier = Modifier.padding(
                        horizontal = PharosSpacing.screenHorizontal,
                        vertical = PharosSpacing.xxs
                    )
                )
                Spacer(modifier = Modifier.height(PharosSpacing.sm))
            }
        }

        if (primaryStorageRoot != null) {
            item(key = "storage_capacity", contentType = "storage") {
                StorageCapacitySection(
                    displayedRoot = primaryStorageRoot,
                    storageRoots = storageRoots,
                    activeRootId = activeRootId,
                    locale = locale,
                    isRu = isRu,
                    border = cardBorder,
                    onSelectRoot = { root -> haptics.tick(); onSelectRoot(root) }
                )
                Spacer(modifier = Modifier.height(PharosSpacing.md))
            }
        }

        item(key = "categories_header", contentType = "section_header") {
            HubSectionTitle(
                title = hubText(isRu, "Категории", "Categories"),
                modifier = Modifier.padding(
                    horizontal = PharosSpacing.screenHorizontal,
                    vertical = PharosSpacing.xs
                )
            )
        }

        itemsIndexed(
            items = categoryRows,
            key = { index, row -> "cat_row_${index}_${row.first().id}" },
            contentType = { _, _ -> "category_row" }
        ) { rowIndex, rowItems ->
            QuickCategoryRow(
                items = rowItems,
                border = cardBorder,
                modifier = Modifier.padding(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    bottom = if (rowIndex < categoryRows.lastIndex) PharosSpacing.xs else PharosSpacing.md
                )
            )
        }

        item(key = "recents_header", contentType = "section_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = PharosSpacing.screenHorizontal,
                        end = PharosSpacing.screenHorizontal,
                        top = PharosSpacing.xxs,
                        bottom = PharosSpacing.xxs
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HubSectionTitle(title = hubText(isRu, "Недавние", "Recents"))
                if (filteredRecents.isNotEmpty()) {
                    Text(
                        text = filteredRecents.size.toString(),
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item(key = "recents_filter_chips", contentType = "filter_chips") {
            RecentFilterChipStrip(
                selectedFilter = recentFilter,
                isRu = isRu,
                onSelect = { filter -> haptics.tick(); onFilterSelect(filter) }
            )
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
        }

        if (groupedRecents.isEmpty()) {
            item(key = "recents_empty", contentType = "recents_empty") {
                RecentsEmptyCard(
                    hasAnyRecentFiles = recentFiles.isNotEmpty(),
                    recentFilter = recentFilter,
                    isRu = isRu,
                    border = cardBorder,
                    onResetFilter = { haptics.tick(); onFilterSelect(RecentMediaFilter.ALL) },
                    modifier = Modifier.padding(
                        horizontal = PharosSpacing.screenHorizontal,
                        vertical = PharosSpacing.xs
                    )
                )
            }
        } else {
            groupedRecents.forEachIndexed { groupIndex, group ->
                item(key = "bucket_header_${group.bucket.name}", contentType = "bucket_header") {
                    Text(
                        text = bucketLabel(group.bucket, isRu),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PharosSpacing.screenHorizontal + PharosSpacing.xxs,
                                end = PharosSpacing.screenHorizontal,
                                top = if (groupIndex == 0) PharosSpacing.xs else PharosSpacing.md,
                                bottom = PharosSpacing.xs
                            )
                            .semantics { heading() }
                    )
                }

                itemsIndexed(
                    items = group.entries,
                    key = { _, entry -> "${group.bucket.name}:${entry.path}" },
                    contentType = { _, entry ->
                        if (allowInProcessThumbnails && isThumbnailCandidate(entry)) "recent_image" else "recent_file"
                    }
                ) { entryIndex, entry ->
                    val isLast = entryIndex == group.entries.lastIndex
                    RecentFileRowItem(
                        entry = entry,
                        bucket = group.bucket,
                        locale = locale,
                        formatters = formatters,
                        zoneId = zoneId,
                        currentYear = currentYear,
                        shape = groupedRowShape(isFirst = entryIndex == 0, isLast = isLast),
                        showDivider = !isLast,
                        openFilesOnlyInArca = openFilesOnlyInArca,
                        onClick = { haptics.tick(); onEntryClick(entry) },
                        modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AllFilesAccessOnboardingCard(
    isRu: Boolean,
    border: BorderStroke?,
    onRequestAccess: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = PharosTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Box(
                    modifier = Modifier
                        .size(HubIconPlateSize)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = colors.accentInk,
                        modifier = Modifier.size(HubIconSize)
                    )
                }
                Text(
                    text = hubText(isRu, "Показывать все файлы телефона", "Show all phone files"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = hubText(
                    isRu,
                    "Открывайте память телефона, SD-карты и USB-накопители прямо в PharosFiles. Без этого разрешения останутся доступны память приложения и выбор отдельных папок.",
                    "Browse phone storage, SD cards, and USB drives directly in PharosFiles. Without this permission, you can still use app storage or pick folders manually."
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Button(
                    onClick = onRequestAccess,
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = hubText(isRu, "Разрешить доступ", "Allow access"),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = hubText(isRu, "Позже", "Not now"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageCapacitySection(
    displayedRoot: StorageRoot,
    storageRoots: List<StorageRoot>,
    activeRootId: String,
    locale: Locale,
    isRu: Boolean,
    border: BorderStroke?,
    onSelectRoot: (StorageRoot) -> Unit
) {
    val colors = PharosTheme.colors
    val targetFraction = displayedRoot.usedFraction.coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = HUB_BAR_ANIM_MS, easing = FastOutSlowInEasing),
        label = "storage_bar_fraction"
    )
    val barColor = when {
        targetFraction >= HUB_STORAGE_DANGER_THRESHOLD -> colors.danger
        targetFraction >= HUB_STORAGE_WARNING_THRESHOLD -> colors.warning
        else -> MaterialTheme.colorScheme.primary
    }
    val hasCapacity = displayedRoot.totalBytes > 0L
    val usedText = remember(displayedRoot.usedBytes, locale) { SafFileHelper.formatFileSize(displayedRoot.usedBytes, locale) }
    val freeText = remember(displayedRoot.freeBytes, locale) { SafFileHelper.formatFileSize(displayedRoot.freeBytes, locale) }
    val totalText = remember(displayedRoot.totalBytes, locale) { SafFileHelper.formatFileSize(displayedRoot.totalBytes, locale) }
    val barDescription = if (hasCapacity) {
        hubText(isRu, "${displayedRoot.label}: свободно $freeText из $totalText", "${displayedRoot.label}: $freeText free of $totalText")
    } else {
        displayedRoot.label
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.screenHorizontal),
            shape = RoundedCornerShape(PharosCornerRadius.surface),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = border
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onSelectRoot(displayedRoot) }
                    .padding(PharosSpacing.md),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    Box(
                        modifier = Modifier
                            .size(HubCategoryPlateSize)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .background(colors.accentSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = storageRootIcon(displayedRoot.type),
                            contentDescription = null,
                            tint = colors.accentInk,
                            modifier = Modifier.size(HubIconSize)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = displayedRoot.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (hasCapacity) {
                                hubText(isRu, "Свободно $freeText из $totalText", "$freeText free of $totalText")
                            } else {
                                hubText(isRu, "Объём памяти недоступен", "Storage size unavailable")
                            },
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(HubIconSize)
                    )
                }

                if (hasCapacity) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(HubStorageBarHeight)
                            .clip(RoundedCornerShape(PharosCornerRadius.pill))
                            .background(colors.surfaceSubtle)
                            .semantics { contentDescription = barDescription }
                    ) {
                        if (animatedFraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedFraction.coerceAtLeast(0.02f))
                                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                                    .background(barColor)
                            )
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = hubText(isRu, "Занято $usedText", "$usedText used"),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = hubText(isRu, "Всего $totalText", "$totalText total"),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (storageRoots.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                items(
                    items = storageRoots,
                    key = { root -> "root_chip_${root.id}" },
                    contentType = { "root_chip" }
                ) { root ->
                    val chipFreeText = remember(root.freeBytes, root.totalBytes, locale) {
                        if (root.totalBytes > 0L) SafFileHelper.formatFileSize(root.freeBytes, locale) else null
                    }
                    HubSelectablePillChip(
                        label = if (chipFreeText != null) "${root.label} · $chipFreeText" else root.label,
                        selected = root.id == activeRootId,
                        icon = storageRootIcon(root.type),
                        onClick = { onSelectRoot(root) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HubSelectablePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null
) {
    val colors = PharosTheme.colors
    val containerColor = if (selected) colors.accentSoft else MaterialTheme.colorScheme.surface
    val contentColor = if (selected) colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else colors.hairline
    val borderWidth = if (selected) HubSelectedBorderWidth else HubHairlineWidth

    Box(
        modifier = Modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            color = containerColor,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(borderWidth, borderColor)
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = HubChipVisualHeight)
                    .padding(horizontal = if (icon != null) PharosSpacing.sm else 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(HubSmallIconSize)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QuickCategoryRow(
    items: List<HubCategoryItem>,
    border: BorderStroke?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        for (item in items) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = border
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = HubCategoryMinHeight)
                        .clickable(role = Role.Button, onClick = item.onClick)
                        .padding(horizontal = PharosSpacing.sm, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(HubCategoryPlateSize)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .background(item.plateColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = item.iconTint,
                            modifier = Modifier.size(HubIconSize)
                        )
                    }
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        if (items.size == 1) Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun RecentFilterChipStrip(
    selectedFilter: RecentMediaFilter,
    isRu: Boolean,
    onSelect: (RecentMediaFilter) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        items(
            items = RecentMediaFilter.entries,
            key = { "recent_filter_${it.name}" },
            contentType = { "recent_filter_chip" }
        ) { filter ->
            HubSelectablePillChip(
                label = recentFilterLabel(filter, isRu),
                selected = filter == selectedFilter,
                onClick = { onSelect(filter) }
            )
        }
    }
}

@Composable
private fun RecentsEmptyCard(
    hasAnyRecentFiles: Boolean,
    recentFilter: RecentMediaFilter,
    isRu: Boolean,
    border: BorderStroke?,
    onResetFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFilteredEmpty = hasAnyRecentFiles && recentFilter != RecentMediaFilter.ALL
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.lg, vertical = PharosSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(PharosTheme.colors.surfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
            Text(
                text = if (isFilteredEmpty) {
                    hubText(isRu, "Нет файлов в категории", "No files in this category")
                } else {
                    hubText(isRu, "Недавних файлов нет", "No recent files")
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (isFilteredEmpty) {
                    hubText(isRu, "В этой категории пока нет недавних файлов.", "No recent files in this category.")
                } else {
                    hubText(isRu, "Новые и недавно изменённые файлы появятся здесь.", "New and recently modified files will appear here.")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (isFilteredEmpty) {
                TextButton(
                    onClick = onResetFilter,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = hubText(isRu, "Показать все", "Show all"), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun RecentFileRowItem(
    entry: FileEntry,
    bucket: RecentDateBucket,
    locale: Locale,
    formatters: HubDateFormatters,
    zoneId: ZoneId,
    currentYear: Int,
    shape: RoundedCornerShape,
    showDivider: Boolean,
    openFilesOnlyInArca: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sizeText = remember(entry.sizeBytes, locale) { SafFileHelper.formatFileSize(entry.sizeBytes, locale) }
    val dateText = remember(entry.lastModifiedMillis, bucket, formatters, zoneId, currentYear) {
        formatRecentTimestamp(entry.lastModifiedMillis, bucket, formatters, zoneId, currentYear)
    }
    val parentFolder = remember(entry.path) { extractDisplayParentName(entry.path) }
    val subtitle = remember(sizeText, dateText, parentFolder) {
        if (parentFolder != null) "$sizeText · $dateText · $parentFolder" else "$sizeText · $dateText"
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = HubRecentRowMinHeight)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = PharosSpacing.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RecentEntryLeading(
                    entry = entry,
                    openFilesOnlyInArca = openFilesOnlyInArca
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (showDivider) PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        }
    }
}

@Composable
private fun RecentEntryLeading(
    entry: FileEntry,
    openFilesOnlyInArca: Boolean
) {
    val visual = resolveRecentVisual(entry)
    val allowInProcessThumbnail = shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)
    val canPreviewImage = remember(entry.path, entry.name, entry.mimeType, entry.isDirectory, allowInProcessThumbnail) {
        allowInProcessThumbnail && isThumbnailCandidate(entry)
    }
    val thumbShape = RoundedCornerShape(PharosCornerRadius.chip)
    val hairline = PharosTheme.colors.hairline

    if (!canPreviewImage) {
        Box(
            modifier = Modifier
                .size(HubThumbSize)
                .clip(thumbShape)
                .background(visual.plateColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = visual.icon,
                contentDescription = null,
                tint = visual.tint,
                modifier = Modifier.size(HubIconSize)
            )
        }
        return
    }

    val cacheKey = remember(entry.path, entry.lastModifiedMillis, entry.sizeBytes) {
        RecentThumbnailCache.keyFor(entry)
    }
    val cachedThumb = remember(cacheKey, openFilesOnlyInArca) {
        if (shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)) {
            RecentThumbnailCache.getCached(cacheKey)
        } else {
            null
        }
    }
    val thumbnail by produceState(initialValue = cachedThumb, key1 = cacheKey, key2 = openFilesOnlyInArca) {
        if (value == null && shouldDecodeRecentThumbnailInProcess(openFilesOnlyInArca)) {
            value = RecentThumbnailCache.load(entry, openFilesOnlyInArca)
        }
    }

    Box(
        modifier = Modifier
            .size(HubThumbSize)
            .clip(thumbShape)
            .background(visual.plateColor)
            .border(HubHairlineWidth, hairline, thumbShape),
        contentAlignment = Alignment.Center
    ) {
        val loaded = thumbnail
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = visual.icon,
                contentDescription = null,
                tint = visual.tint,
                modifier = Modifier.size(HubIconSize)
            )
        }
    }
}

@Composable
private fun HubSectionTitle(title: String, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.titleSmall
    val headingStyle = remember(style) { style.copy(fontWeight = FontWeight.Medium) }
    Text(
        text = title,
        style = headingStyle,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.semantics { heading() }
    )
}

@Composable
private fun buildQuickCategories(
    isRu: Boolean,
    showNetworkCategory: Boolean,
    onOpenDownloads: () -> Unit,
    onOpenCategory: (RecentMediaFilter) -> Unit,
    onOpenTrash: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenNetwork: () -> Unit
): List<HubCategoryItem> {
    val colors = PharosTheme.colors
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    return buildList(10) {
        add(HubCategoryItem("downloads", hubText(isRu, "Загрузки", "Downloads"), Icons.Rounded.Download, colors.accentInk, colors.accentSoft, onOpenDownloads))
        add(HubCategoryItem("images", hubText(isRu, "Фото", "Photos"), Icons.Rounded.Image, colors.accentInk, colors.surfaceSubtle) { onOpenCategory(RecentMediaFilter.IMAGES) })
        add(HubCategoryItem("videos", hubText(isRu, "Видео", "Videos"), Icons.Rounded.VideoFile, colors.accentInk, colors.surfaceSubtle) { onOpenCategory(RecentMediaFilter.VIDEOS) })
        add(HubCategoryItem("audio", hubText(isRu, "Аудио", "Audio"), Icons.Rounded.AudioFile, colors.accentInk, colors.surfaceSubtle) { onOpenCategory(RecentMediaFilter.AUDIO) })
        add(HubCategoryItem("documents", hubText(isRu, "Документы", "Documents"), Icons.Rounded.Description, neutral, colors.surfaceSubtle) { onOpenCategory(RecentMediaFilter.DOCUMENTS) })
        add(HubCategoryItem("archives", hubText(isRu, "Архивы", "Archives"), Icons.Rounded.FolderZip, neutral, colors.surfaceSubtle) { onOpenCategory(RecentMediaFilter.ARCHIVES) })
        add(HubCategoryItem("apk", "APK", Icons.Rounded.Android, colors.success, colors.success.copy(alpha = HUB_SOFT_TINT_ALPHA)) { onOpenCategory(RecentMediaFilter.APK) })
        add(HubCategoryItem("trash", hubText(isRu, "Корзина", "Trash"), Icons.Outlined.DeleteOutline, neutral, colors.surfaceSubtle, onOpenTrash))
        add(HubCategoryItem("vault", hubText(isRu, "Хранилище", "Vault"), Icons.Rounded.Lock, colors.warning, colors.warning.copy(alpha = HUB_SOFT_TINT_ALPHA), onOpenVault))
        if (showNetworkCategory) {
            add(HubCategoryItem("network", hubText(isRu, "Сеть", "Network"), Icons.Rounded.Cloud, colors.accentInk, colors.accentSoft, onOpenNetwork))
        }
    }
}

@Composable
private fun resolveRecentVisual(entry: FileEntry): RecentVisualStyle {
    val colors = PharosTheme.colors
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    if (entry.isDirectory) return RecentVisualStyle(Icons.Rounded.Folder, colors.accentInk, colors.accentSoft)

    val ext = extractExtension(entry.name)
    val mime = entry.mimeType.lowercase(Locale.ROOT)
    if (ext == "phvault") return RecentVisualStyle(Icons.Rounded.Lock, colors.warning, colors.warning.copy(alpha = HUB_SOFT_TINT_ALPHA))
    if (ext == "pdf" || mime == "application/pdf") return RecentVisualStyle(Icons.Rounded.PictureAsPdf, colors.danger, colors.danger.copy(alpha = HUB_SOFT_TINT_ALPHA))

    return when (classifyRecentFilter(entry.name, entry.mimeType)) {
        RecentMediaFilter.IMAGES -> RecentVisualStyle(Icons.Rounded.Image, colors.accentInk, colors.surfaceSubtle)
        RecentMediaFilter.VIDEOS -> RecentVisualStyle(Icons.Rounded.VideoFile, colors.accentInk, colors.surfaceSubtle)
        RecentMediaFilter.AUDIO -> RecentVisualStyle(Icons.Rounded.AudioFile, colors.accentInk, colors.surfaceSubtle)
        RecentMediaFilter.ARCHIVES -> RecentVisualStyle(Icons.Rounded.FolderZip, colors.accentInk, colors.surfaceSubtle)
        RecentMediaFilter.APK -> RecentVisualStyle(Icons.Rounded.Android, colors.success, colors.success.copy(alpha = HUB_SOFT_TINT_ALPHA))
        RecentMediaFilter.DOCUMENTS -> RecentVisualStyle(if (ext in CODE_EXTENSIONS) Icons.Rounded.Code else Icons.Rounded.Description, neutral, colors.surfaceSubtle)
        RecentMediaFilter.ALL -> RecentVisualStyle(Icons.AutoMirrored.Rounded.InsertDriveFile, neutral, colors.surfaceSubtle)
    }
}

private fun selectPrimaryStorageRoot(storageRoots: List<StorageRoot>, activeRootId: String): StorageRoot? {
    if (storageRoots.isEmpty()) return null
    val active = storageRoots.firstOrNull { it.id == activeRootId }
    if (active != null && isLocalVolumeType(active.type)) return active
    return storageRoots.firstOrNull { it.type == StorageRootType.INTERNAL }
        ?: storageRoots.firstOrNull { it.isPrimary }
        ?: storageRoots.first()
}

private fun isLocalVolumeType(type: StorageRootType): Boolean = when (type) {
    StorageRootType.INTERNAL,
    StorageRootType.SD_CARD,
    StorageRootType.OTG,
    StorageRootType.SANDBOX -> true
    StorageRootType.SAF,
    StorageRootType.VAULT,
    StorageRootType.REMOTE -> false
}

private fun storageRootIcon(type: StorageRootType): ImageVector = when (type) {
    StorageRootType.INTERNAL -> Icons.Rounded.Smartphone
    StorageRootType.SD_CARD -> Icons.Rounded.SdCard
    StorageRootType.OTG -> Icons.Rounded.Usb
    StorageRootType.SANDBOX -> Icons.Rounded.Folder
    StorageRootType.SAF -> Icons.Outlined.FolderOpen
    StorageRootType.VAULT -> Icons.Rounded.Lock
    StorageRootType.REMOTE -> Icons.Rounded.Cloud
}

private fun groupedRowShape(isFirst: Boolean, isLast: Boolean): RoundedCornerShape {
    val radius = PharosCornerRadius.surface
    return when {
        isFirst && isLast -> RoundedCornerShape(radius)
        isFirst -> RoundedCornerShape(topStart = radius, topEnd = radius)
        isLast -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
        else -> RoundedCornerShape(0.dp)
    }
}

private fun recentFilterLabel(filter: RecentMediaFilter, isRu: Boolean): String = when (filter) {
    RecentMediaFilter.ALL -> hubText(isRu, "Все", "All")
    RecentMediaFilter.IMAGES -> hubText(isRu, "Фото", "Photos")
    RecentMediaFilter.VIDEOS -> hubText(isRu, "Видео", "Videos")
    RecentMediaFilter.AUDIO -> hubText(isRu, "Аудио", "Audio")
    RecentMediaFilter.DOCUMENTS -> hubText(isRu, "Документы", "Documents")
    RecentMediaFilter.ARCHIVES -> hubText(isRu, "Архивы", "Archives")
    RecentMediaFilter.APK -> "APK"
}

private fun bucketLabel(bucket: RecentDateBucket, isRu: Boolean): String = when (bucket) {
    RecentDateBucket.TODAY -> hubText(isRu, "Сегодня", "Today")
    RecentDateBucket.YESTERDAY -> hubText(isRu, "Вчера", "Yesterday")
    RecentDateBucket.THIS_WEEK -> hubText(isRu, "На этой неделе", "This week")
    RecentDateBucket.EARLIER -> hubText(isRu, "Ранее", "Earlier")
}

private fun formatRecentTimestamp(
    epochMillis: Long,
    bucket: RecentDateBucket,
    formatters: HubDateFormatters,
    zoneId: ZoneId,
    currentYear: Int
): String {
    if (epochMillis <= 0L) return "—"
    val dateTime = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    return when (bucket) {
        RecentDateBucket.TODAY,
        RecentDateBucket.YESTERDAY -> formatters.time.format(dateTime)
        RecentDateBucket.THIS_WEEK -> formatters.sameYear.format(dateTime)
        RecentDateBucket.EARLIER -> {
            if (dateTime.year == currentYear) formatters.sameYear.format(dateTime)
            else formatters.otherYear.format(dateTime)
        }
    }
}

private fun isThumbnailCandidate(entry: FileEntry): Boolean {
    if (entry.isDirectory || entry.path.isBlank()) return false
    val mime = entry.mimeType.trim().lowercase(Locale.ROOT).substringBefore(';')
    if (mime == "image/svg+xml") return false
    val ext = extractExtension(entry.name)
    if (ext in SKIP_THUMBNAIL_EXTENSIONS) return false
    return ext in THUMBNAIL_EXTENSIONS || mime.startsWith("image/")
}

private fun extractExtension(nameOrPath: String): String {
    val trimmed = nameOrPath.trim()
    if (trimmed.isEmpty()) return ""
    val slash = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    val base = if (slash >= 0) trimmed.substring(slash + 1) else trimmed
    val dot = base.lastIndexOf('.')
    if (dot <= 0 || dot >= base.lastIndex) return ""
    return base.substring(dot + 1).lowercase(Locale.ROOT)
}

private fun extractDisplayParentName(path: String): String? {
    val normalized = path.replace('\\', '/').trimEnd('/')
    val parent = normalized.substringBeforeLast('/', missingDelimiterValue = "")
    if (parent.isEmpty()) return null
    val folderName = parent.substringAfterLast('/')
    if (
        folderName.isBlank() ||
        folderName == "0" ||
        folderName.equals("emulated", ignoreCase = true) ||
        folderName.equals("storage", ignoreCase = true) ||
        folderName.equals("workspace", ignoreCase = true)
    ) {
        return null
    }
    return folderName
}

private fun hubText(isRu: Boolean, ru: String, en: String): String =
    if (isRu) ru else en
