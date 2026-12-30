package team.pharos.files.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import team.pharos.common.SafFileHelper
import team.pharos.design.theme.PharosTheme
import team.pharos.files.R
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.StorageRoot

private const val SOFT_TINT_ALPHA = 0.12f
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val SHORT_DATE_PATTERN = "d MMM"
private const val FULL_DATE_PATTERN = "d MMM yyyy"
private const val FULL_DATE_TIME_24H = "d MMM yyyy, HH:mm"
private const val FULL_DATE_TIME_12H = "d MMM yyyy, h:mm a"
private const val MAX_FORMATTER_CACHE_SIZE = 16
private const val ACTION_DEBOUNCE_MS = 350L

private val ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz")
private val EXTRACTABLE_EXTENSIONS = setOf("zip", "tar", "phvault")
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "heic", "heif")
private val AUDIO_EXTENSIONS = setOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus", "wma")
private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp")
private val CODE_EXTENSIONS = setOf(
    "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "json", "xml",
    "yaml", "yml", "html", "css", "sql", "sh", "toml", "ini", "c", "cpp", "h", "rs", "go"
)
private val TEXT_EXTENSIONS = setOf("txt", "md", "csv", "log", "properties", "conf", "cfg", "rtf")
private val PHAROS_OPENABLE_EXTENSIONS = setOf("md", "txt", "vcf", "ics")

internal data class BreadcrumbSegment(
    val label: String,
    val path: String
)

private data class DateFormatterCacheKey(
    val localeTag: String,
    val is24Hour: Boolean
)

private data class CachedDateFormatters(
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter,
    val fullDateTimeFormatter: DateTimeFormatter
)

private val dateFormatterCache = ConcurrentHashMap<DateFormatterCacheKey, CachedDateFormatters>()

internal data class FileDateFormatters(
    val zone: ZoneId,
    val today: LocalDate,
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter,
    val fullDateTimeFormatter: DateTimeFormatter
)

internal data class EntryVisual(
    val icon: ImageVector,
    val tint: Color,
    val plateColor: Color
)

@Composable
internal fun sortByLabel(sortBy: FileSortBy): String = stringResource(
    when (sortBy) {
        FileSortBy.NAME -> R.string.files_sort_name
        FileSortBy.SIZE -> R.string.files_sort_size
        FileSortBy.MODIFIED -> R.string.files_sort_modified
        FileSortBy.TYPE -> R.string.files_sort_type
    }
)

@Composable
internal fun rememberActionGuard(cooldownMs: Long = ACTION_DEBOUNCE_MS): (action: () -> Unit) -> Unit {
    val lastTriggerNanos = remember { longArrayOf(0L) }
    val cooldownNanos = cooldownMs * 1_000_000L
    return remember(cooldownNanos) {
        { action ->
            val now = System.nanoTime()
            val prev = lastTriggerNanos[0]
            if (prev == 0L || now - prev >= cooldownNanos) {
                lastTriggerNanos[0] = now
                action()
            }
        }
    }
}

@Composable
internal fun rememberKeyboardDismissOnScrollConnection(): NestedScrollConnection {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    return remember(keyboardController, focusManager) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    focusManager.clearFocus(force = false)
                    keyboardController?.hide()
                }
                return Offset.Zero
            }
        }
    }
}

@Composable
internal fun formatEntryPrimaryMeta(entry: FileEntry, locale: Locale): String =
    if (entry.isDirectory) {
        if (entry.childCount <= 0) {
            stringResource(R.string.files_folder_empty)
        } else {
            stringResource(R.string.files_folder_items_count, entry.childCount)
        }
    } else {
        remember(entry.sizeBytes, locale) {
            SafFileHelper.formatFileSize(entry.sizeBytes, locale)
        }
    }

@Composable
internal fun formatEntrySubtitle(
    entry: FileEntry,
    locale: Locale,
    dateFormatters: FileDateFormatters
): String {
    val primary = formatEntryPrimaryMeta(entry, locale)
    val date = remember(entry.lastModifiedMillis, dateFormatters) {
        formatCompactDate(entry.lastModifiedMillis, dateFormatters)
    }
    val hiddenLabel = if (entry.isHidden) stringResource(R.string.files_hidden_label) else null
    return remember(primary, date, hiddenLabel) {
        if (hiddenLabel != null) {
            "$primary · $date · $hiddenLabel"
        } else {
            "$primary · $date"
        }
    }
}

@Composable
internal fun resolveEntryVisual(entry: FileEntry): EntryVisual {
    val colors = PharosTheme.colors
    if (entry.isDirectory) {
        return EntryVisual(
            icon = Icons.Rounded.Folder,
            tint = colors.accentInk,
            plateColor = colors.accentSoft
        )
    }
    val ext = extensionOf(entry.name)
    val mime = entry.mimeType.lowercase(Locale.ROOT)
    return when {
        ext == "phvault" -> EntryVisual(
            icon = Icons.Rounded.Lock,
            tint = colors.warning,
            plateColor = colors.warning.copy(alpha = SOFT_TINT_ALPHA)
        )
        ext in ARCHIVE_EXTENSIONS -> EntryVisual(
            icon = Icons.Rounded.FolderZip,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        mime.startsWith("image/") || ext in IMAGE_EXTENSIONS -> EntryVisual(
            icon = Icons.Rounded.Image,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        mime.startsWith("audio/") || ext in AUDIO_EXTENSIONS -> EntryVisual(
            icon = Icons.Rounded.AudioFile,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        mime.startsWith("video/") || ext in VIDEO_EXTENSIONS -> EntryVisual(
            icon = Icons.Rounded.VideoFile,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        mime == "application/pdf" || ext == "pdf" -> EntryVisual(
            icon = Icons.Rounded.PictureAsPdf,
            tint = colors.danger,
            plateColor = colors.danger.copy(alpha = SOFT_TINT_ALPHA)
        )
        ext in CODE_EXTENSIONS -> EntryVisual(
            icon = Icons.Rounded.Code,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            plateColor = colors.surfaceSubtle
        )
        mime.startsWith("text/") || ext in TEXT_EXTENSIONS -> EntryVisual(
            icon = Icons.Rounded.Description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            plateColor = colors.surfaceSubtle
        )
        else -> EntryVisual(
            icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            plateColor = colors.surfaceSubtle
        )
    }
}

internal fun buildDateFormatters(locale: Locale, is24Hour: Boolean): FileDateFormatters {
    val zone = ZoneId.systemDefault()
    val key = DateFormatterCacheKey(
        localeTag = locale.toLanguageTag(),
        is24Hour = is24Hour
    )
    val cached = dateFormatterCache[key] ?: run {
        val created = CachedDateFormatters(
            timeFormatter = DateTimeFormatter.ofPattern(
                if (is24Hour) TIME_PATTERN_24H else TIME_PATTERN_12H,
                locale
            ),
            sameYearFormatter = DateTimeFormatter.ofPattern(SHORT_DATE_PATTERN, locale),
            otherYearFormatter = DateTimeFormatter.ofPattern(FULL_DATE_PATTERN, locale),
            fullDateTimeFormatter = DateTimeFormatter.ofPattern(
                if (is24Hour) FULL_DATE_TIME_24H else FULL_DATE_TIME_12H,
                locale
            )
        )
        if (dateFormatterCache.size >= MAX_FORMATTER_CACHE_SIZE) {
            dateFormatterCache.clear()
        }
        dateFormatterCache.putIfAbsent(key, created) ?: created
    }
    return FileDateFormatters(
        zone = zone,
        today = LocalDate.now(zone),
        timeFormatter = cached.timeFormatter,
        sameYearFormatter = cached.sameYearFormatter,
        otherYearFormatter = cached.otherYearFormatter,
        fullDateTimeFormatter = cached.fullDateTimeFormatter
    )
}

internal fun formatCompactDate(epochMillis: Long, formatters: FileDateFormatters): String {
    if (epochMillis <= 0L) return "—"
    val dateTime = Instant.ofEpochMilli(epochMillis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    return when {
        date == formatters.today -> formatters.timeFormatter.format(dateTime)
        date.year == formatters.today.year -> formatters.sameYearFormatter.format(dateTime)
        else -> formatters.otherYearFormatter.format(dateTime)
    }
}

internal fun formatFullDateTime(epochMillis: Long, formatters: FileDateFormatters): String {
    if (epochMillis <= 0L) return "—"
    return formatters.fullDateTimeFormatter.format(
        Instant.ofEpochMilli(epochMillis).atZone(formatters.zone)
    )
}

internal fun resolveBrowserStorageRoot(
    storageRoots: List<StorageRoot>,
    activeRootId: String,
    currentDirectoryPath: String
): StorageRoot? {
    val normalizedDir = normalizePath(currentDirectoryPath)
    if (normalizedDir.isNotEmpty()) {
        val byPath = storageRoots
            .asSequence()
            .filter { it.rootPath.isNotBlank() }
            .filter { root ->
                val normalizedRoot = normalizePath(root.rootPath)
                normalizedDir == normalizedRoot || normalizedDir.startsWith("$normalizedRoot/")
            }
            .maxByOrNull { normalizePath(it.rootPath).length }
        if (byPath != null) return byPath
    }
    return storageRoots.firstOrNull { it.id == activeRootId }
        ?: storageRoots.firstOrNull()
}

internal fun normalizePath(raw: String): String =
    raw.replace('\\', '/').trimEnd('/').ifEmpty { if (raw.startsWith('/')) "/" else "" }

internal fun canNavigateUpFrom(workspaceRootPath: String, currentDirectoryPath: String): Boolean {
    val root = normalizePath(workspaceRootPath)
    val current = normalizePath(currentDirectoryPath)
    if (current.isEmpty()) return false
    if (root.isNotEmpty() && current == root) return false
    return current != "/"
}

internal fun buildBreadcrumbSegments(
    workspaceRootPath: String,
    currentDirectoryPath: String,
    rootLabel: String
): List<BreadcrumbSegment> {
    val root = normalizePath(workspaceRootPath)
    val current = normalizePath(currentDirectoryPath)
    if (root.isEmpty() && current.isEmpty()) {
        return listOf(BreadcrumbSegment(label = rootLabel, path = ""))
    }
    if (root.isNotEmpty() && (current.isEmpty() || current == root)) {
        return listOf(BreadcrumbSegment(label = rootLabel, path = root))
    }
    if (root.isNotEmpty() && current.startsWith("$root/")) {
        val segments = mutableListOf(BreadcrumbSegment(label = rootLabel, path = root))
        val relative = current.removePrefix("$root/")
        var cumulative = root
        relative.split('/').filter { it.isNotEmpty() }.forEach { part ->
            cumulative = "$cumulative/$part"
            segments.add(BreadcrumbSegment(label = part, path = cumulative))
        }
        return segments
    }
    val parts = current.split('/').filter { it.isNotEmpty() }
    val segments = mutableListOf<BreadcrumbSegment>()
    var cumulative = ""
    parts.forEach { part ->
        cumulative = if (cumulative.isEmpty() && !current.startsWith('/')) part else "$cumulative/$part"
        segments.add(BreadcrumbSegment(label = part, path = cumulative))
    }
    return segments.ifEmpty { listOf(BreadcrumbSegment(label = rootLabel, path = root.ifEmpty { current })) }
}

internal fun formatRelativeParent(entryPath: String, workspaceRootPath: String): String {
    val normalizedEntry = normalizePath(entryPath)
    val parent = normalizedEntry.substringBeforeLast('/', missingDelimiterValue = "")
    val root = normalizePath(workspaceRootPath)
    return when {
        parent.isEmpty() -> ""
        root.isNotEmpty() && parent == root -> "/"
        root.isNotEmpty() && parent.startsWith("$root/") -> "/" + parent.removePrefix("$root/")
        else -> parent
    }
}

internal fun extensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || dot == name.lastIndex) return ""
    return name.substring(dot + 1).lowercase(Locale.ROOT)
}

internal fun isEncryptedVault(name: String): Boolean = extensionOf(name) == "phvault"

internal fun isExtractableArchive(name: String): Boolean = extensionOf(name) in EXTRACTABLE_EXTENSIONS

internal fun isPharosOpenableExtension(name: String): Boolean =
    extensionOf(name) in PHAROS_OPENABLE_EXTENSIONS

internal fun resolvePharosOpenAction(name: String): Pair<ImageVector, Int>? = when (extensionOf(name)) {
    "md", "txt" -> Icons.Rounded.Description to R.string.files_action_open_in_notes
    "vcf" -> Icons.Outlined.Person to R.string.files_action_open_in_contacts
    "ics" -> Icons.Outlined.Event to R.string.files_action_open_in_calendar
    else -> null
}

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
