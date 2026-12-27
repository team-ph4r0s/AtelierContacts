package team.pharos.files.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.FileTab
import team.pharos.files.core.SafRootBookmark

private val HairlineWidth = 0.5.dp
private val SelectedBorderWidth = 1.5.dp
private val IconPlateSize = 40.dp
private val GridIconPlateSize = 44.dp
private val FileIconSize = 20.dp
private val SmallIconSize = 16.dp
private val TinyIconSize = 14.dp
private val ListBottomPadding = 88.dp
private val TabPillHeight = 36.dp
private val BookmarkChipHeight = 32.dp
private val SpinnerSize = 18.dp
private const val MAX_FILE_NAME_LENGTH = 120
private const val HIDDEN_ITEM_ALPHA = 0.68f
private const val SOFT_TINT_ALPHA = 0.12f
private const val TIME_PATTERN_24H = "HH:mm"
private const val TIME_PATTERN_12H = "h:mm a"
private const val SHORT_DATE_PATTERN = "d MMM"
private const val FULL_DATE_PATTERN = "d MMM yyyy"
private const val FULL_DATE_TIME_24H = "d MMM yyyy, HH:mm"
private const val FULL_DATE_TIME_12H = "d MMM yyyy, h:mm a"
private const val MAX_FORMATTER_CACHE_SIZE = 16
private const val ACTION_DEBOUNCE_MS = 350L
private const val EMPTY_STATE_GRACE_MS = 220L
private const val FOLDER_TRANSITION_MS = 180
private const val VIEW_MODE_FADE_IN_MS = 180
private const val VIEW_MODE_FADE_OUT_MS = 120
private val FolderSlideOffset = 10.dp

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

private data class BreadcrumbSegment(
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

private enum class BrowserViewMode { WAITING, EMPTY, GRID, LIST }

private data class FileDateFormatters(
    val zone: ZoneId,
    val today: LocalDate,
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter,
    val fullDateTimeFormatter: DateTimeFormatter
)

private data class EntryVisual(
    val icon: ImageVector,
    val tint: Color,
    val plateColor: Color
)

private sealed interface ChecksumState {
    data object Idle : ChecksumState
    data object Loading : ChecksumState
    data class Ready(val result: ChecksumResult) : ChecksumState
    data class Failed(val message: String?) : ChecksumState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesBrowserScreen(
    uiState: FilesUiState,
    onSwitchTab: (Int) -> Unit,
    onAddTab: () -> Unit,
    onCloseTab: (Int) -> Unit,
    onNavigateTo: (String) -> Unit,
    onNavigateUp: () -> Unit,
    onRefresh: () -> Unit,
    onToggleGridView: () -> Unit,
    onSortChange: (FileSortBy, FileSortDir) -> Unit,
    onToggleSelection: (String) -> Unit,
    onClearSelection: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (FileEntry, String) -> Unit,
    onDeleteEntries: (List<FileEntry>) -> Unit,
    onShareEntry: (FileEntry) -> Unit,
    onImportFile: () -> Unit,
    onAddSafFolder: () -> Unit,
    onOpenSafFolder: (SafRootBookmark) -> Unit,
    onCreateArchive: (paths: List<String>, name: String, format: ArchiveFormat, passphrase: CharArray?) -> Unit,
    onExtractArchive: (entry: FileEntry, passphrase: CharArray?) -> Unit,
    onComputeChecksums: suspend (FileEntry) -> Result<ChecksumResult>,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onUploadToRemote: ((FileEntry) -> Unit)? = null,
    onOpenInPharosApp: ((FileEntry) -> Unit)? = null,
    onOpenInArca: ((FileEntry) -> Unit)? = null
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val haptics = rememberPharosHaptics()
    val scope = rememberCoroutineScope()
    val runActionGuarded = rememberActionGuard()
    val dismissKeyboardConnection = rememberKeyboardDismissOnScrollConnection()

    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val isRu = locale.language == "ru"
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val dateFormatters = remember(locale, is24Hour) { buildDateFormatters(locale, is24Hour) }

    val selectedEntries = remember(uiState.currentEntries, uiState.selectedPaths) {
        uiState.currentEntries.filter { it.path in uiState.selectedPaths }
    }
    val isSelectionMode = uiState.selectedPaths.isNotEmpty()
    val canNavigateUp = remember(uiState.workspaceRootPath, uiState.currentDirectoryPath) {
        canNavigateUpFrom(uiState.workspaceRootPath, uiState.currentDirectoryPath)
    }

    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val folderAlpha = remember { Animatable(1f) }
    val folderOffsetPx = remember { Animatable(0f) }
    val currentDepth = remember(uiState.currentDirectoryPath) {
        normalizePath(uiState.currentDirectoryPath).count { it == '/' }
    }
    val lastNavState = remember { arrayOf<Any?>(null, currentDepth) }

    LaunchedEffect(uiState.currentDirectoryPath) {
        val prevPath = lastNavState[0] as? String
        val prevDepth = lastNavState[1] as Int
        lastNavState[0] = uiState.currentDirectoryPath
        lastNavState[1] = currentDepth
        if (prevPath != null && prevPath != uiState.currentDirectoryPath) {
            listState.scrollToItem(0)
            gridState.scrollToItem(0)
            val direction = if (currentDepth >= prevDepth) 1f else -1f
            val slidePx = with(density) { FolderSlideOffset.toPx() } * direction
            folderAlpha.snapTo(0.4f)
            folderOffsetPx.snapTo(slidePx)
            launch {
                folderAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = FOLDER_TRANSITION_MS, easing = FastOutSlowInEasing)
                )
            }
            launch {
                folderOffsetPx.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = FOLDER_TRANSITION_MS, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    var showEmptyState by remember(uiState.currentDirectoryPath) { mutableStateOf(false) }
    LaunchedEffect(uiState.currentDirectoryPath, uiState.currentEntries.isEmpty(), uiState.isBusy) {
        if (uiState.currentEntries.isNotEmpty() || uiState.isBusy) {
            showEmptyState = false
        } else {
            delay(EMPTY_STATE_GRACE_MS)
            showEmptyState = true
        }
    }

    val viewMode = when {
        uiState.currentEntries.isEmpty() && (uiState.isBusy || !showEmptyState) -> BrowserViewMode.WAITING
        uiState.currentEntries.isEmpty() -> BrowserViewMode.EMPTY
        uiState.useGridView -> BrowserViewMode.GRID
        else -> BrowserViewMode.LIST
    }

    var sheetEntry by remember { mutableStateOf<FileEntry?>(null) }
    var sheetActionDispatched by remember(sheetEntry?.path) { mutableStateOf(false) }
    var checksumState by remember(sheetEntry?.path) { mutableStateOf<ChecksumState>(ChecksumState.Idle) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var deleteTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var archiveTargets by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var extractVaultTarget by remember { mutableStateOf<FileEntry?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (uiState.tabs.isNotEmpty()) {
            BrowserTabStrip(
                tabs = uiState.tabs,
                activeTabIndex = uiState.activeTabIndex,
                onSwitchTab = { index ->
                    runActionGuarded {
                        haptics.tick()
                        onSwitchTab(index)
                    }
                },
                onAddTab = {
                    runActionGuarded {
                        haptics.tick()
                        onAddTab()
                    }
                },
                onCloseTab = { index ->
                    runActionGuarded {
                        haptics.tick()
                        onCloseTab(index)
                    }
                }
            )
            HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)
        }

        BreadcrumbBar(
            workspaceRootPath = uiState.workspaceRootPath,
            currentDirectoryPath = uiState.currentDirectoryPath,
            canNavigateUp = canNavigateUp,
            onNavigateUp = { runActionGuarded { onNavigateUp() } },
            onNavigateTo = { path -> runActionGuarded { onNavigateTo(path) } }
        )

        SafBookmarksRow(
            safRoots = uiState.safRoots,
            onOpenSafFolder = onOpenSafFolder,
            onAddSafFolder = onAddSafFolder
        )

        HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)

        AnimatedContent(
            targetState = isSelectionMode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "browser_toolbar_mode"
        ) { selecting ->
            if (selecting) {
                SelectionActionBar(
                    selectedCount = uiState.selectedPaths.size,
                    isAllSelected = uiState.isAllSelected,
                    isBusy = uiState.isBusy,
                    isRu = isRu,
                    onClearSelection = {
                        haptics.tick()
                        onClearSelection()
                    },
                    onToggleSelectAll = {
                        haptics.tick()
                        if (uiState.isAllSelected) {
                            onClearSelection()
                        } else {
                            uiState.currentEntries
                                .filter { it.path !in uiState.selectedPaths }
                                .forEach { onToggleSelection(it.path) }
                        }
                    },
                    onArchiveSelected = {
                        if (!uiState.isBusy && selectedEntries.isNotEmpty()) {
                            runActionGuarded {
                                haptics.tick()
                                archiveTargets = selectedEntries
                            }
                        }
                    },
                    onDeleteSelected = {
                        if (!uiState.isBusy && selectedEntries.isNotEmpty()) {
                            runActionGuarded {
                                haptics.tick()
                                deleteTargets = selectedEntries
                            }
                        }
                    }
                )
            } else {
                BrowserToolbar(
                    useGridView = uiState.useGridView,
                    sortBy = uiState.sortBy,
                    sortDir = uiState.sortDir,
                    isBusy = uiState.isBusy,
                    onToggleGridView = {
                        haptics.tick()
                        onToggleGridView()
                    },
                    onSortChange = { by, dir ->
                        haptics.tick()
                        onSortChange(by, dir)
                    },
                    onRefresh = { runActionGuarded { onRefresh() } },
                    onNewFolder = { if (!uiState.isBusy) runActionGuarded { showNewFolderDialog = true } },
                    onImportFile = { if (!uiState.isBusy) runActionGuarded { onImportFile() } }
                )
            }
        }

        AnimatedVisibility(visible = uiState.isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = PharosTheme.colors.surfaceSubtle
            )
        }
        if (!uiState.isBusy) {
            HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)
        }

        AnimatedContent(
            targetState = viewMode,
            transitionSpec = {
                fadeIn(animationSpec = tween(durationMillis = VIEW_MODE_FADE_IN_MS))
                    .togetherWith(fadeOut(animationSpec = tween(durationMillis = VIEW_MODE_FADE_OUT_MS)))
            },
            label = "browser_entries_mode",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { mode ->
            when (mode) {
                BrowserViewMode.WAITING -> {
                    Box(modifier = Modifier.fillMaxSize())
                }

                BrowserViewMode.EMPTY -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(dismissKeyboardConnection)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        PharosEmptyState(
                            icon = Icons.Outlined.FolderOpen,
                            title = stringResource(R.string.files_empty_title),
                            description = stringResource(R.string.files_empty_description),
                            actionLabel = stringResource(R.string.files_import_file),
                            onAction = { if (!uiState.isBusy) runActionGuarded { onImportFile() } }
                        )
                        TextButton(
                            onClick = { if (!uiState.isBusy) runActionGuarded { showNewFolderDialog = true } },
                            enabled = !uiState.isBusy,
                            modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xs))
                            Text(
                                text = stringResource(R.string.files_new_folder),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }

                BrowserViewMode.GRID -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.sm,
                            bottom = ListBottomPadding
                        ),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(dismissKeyboardConnection)
                            .graphicsLayer {
                                alpha = folderAlpha.value
                                translationX = folderOffsetPx.value
                            }
                    ) {
                        gridItems(
                            items = uiState.currentEntries,
                            key = { it.path },
                            contentType = { entry -> if (entry.isDirectory) "folder_grid" else "file_grid" }
                        ) { entry ->
                            val isSelected = entry.path in uiState.selectedPaths
                            FileGridCard(
                                entry = entry,
                                isSelected = isSelected,
                                isSelectionMode = isSelectionMode,
                                locale = locale,
                                dateFormatters = dateFormatters,
                                modifier = Modifier.animateItem(),
                                onClick = {
                                    if (isSelectionMode) {
                                        haptics.tick()
                                        onToggleSelection(entry.path)
                                    } else if (entry.isDirectory) {
                                        runActionGuarded { onNavigateTo(entry.path) }
                                    } else if (
                                        uiState.openFilesOnlyInArca &&
                                        !isEncryptedVault(entry.name) &&
                                        onOpenInArca != null
                                    ) {
                                        runActionGuarded {
                                            haptics.tick()
                                            onOpenInArca(entry)
                                        }
                                    } else {
                                        runActionGuarded { sheetEntry = entry }
                                    }
                                },
                                onLongClick = {
                                    haptics.tick()
                                    onToggleSelection(entry.path)
                                },
                                onMoreClick = { runActionGuarded { sheetEntry = entry } }
                            )
                        }
                    }
                }

                BrowserViewMode.LIST -> {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = ListBottomPadding),
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(dismissKeyboardConnection)
                            .graphicsLayer {
                                alpha = folderAlpha.value
                                translationX = folderOffsetPx.value
                            }
                    ) {
                        items(
                            items = uiState.currentEntries,
                            key = { it.path },
                            contentType = { entry -> if (entry.isDirectory) "folder_row" else "file_row" }
                        ) { entry ->
                            val isSelected = entry.path in uiState.selectedPaths
                            Column(modifier = Modifier.animateItem()) {
                                FileListRow(
                                    entry = entry,
                                    isSelected = isSelected,
                                    isSelectionMode = isSelectionMode,
                                    locale = locale,
                                    dateFormatters = dateFormatters,
                                    onClick = {
                                        if (isSelectionMode) {
                                            haptics.tick()
                                            onToggleSelection(entry.path)
                                        } else if (entry.isDirectory) {
                                            runActionGuarded { onNavigateTo(entry.path) }
                                        } else if (
                                            uiState.openFilesOnlyInArca &&
                                            !isEncryptedVault(entry.name) &&
                                            onOpenInArca != null
                                        ) {
                                            runActionGuarded {
                                                haptics.tick()
                                                onOpenInArca(entry)
                                            }
                                        } else {
                                            runActionGuarded { sheetEntry = entry }
                                        }
                                    },
                                    onLongClick = {
                                        haptics.tick()
                                        onToggleSelection(entry.path)
                                    },
                                    onMoreClick = { runActionGuarded { sheetEntry = entry } }
                                )
                                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                            }
                        }
                    }
                }
            }
        }
    }

    sheetEntry?.let { entry ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { sheetEntry = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            FilePropertiesSheetContent(
                entry = entry,
                workspaceRootPath = uiState.workspaceRootPath,
                locale = locale,
                isRu = isRu,
                dateFormatters = dateFormatters,
                checksumState = checksumState,
                onOpenFolder = {
                    if (sheetActionDispatched) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    sheetEntry = null
                    onNavigateTo(entry.path)
                },
                onShare = {
                    if (sheetActionDispatched) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    sheetEntry = null
                    onShareEntry(entry)
                },
                onOpenInArca = if (!entry.isDirectory && !isEncryptedVault(entry.name) && onOpenInArca != null) {
                    {
                        if (!sheetActionDispatched) {
                            sheetActionDispatched = true
                            sheetEntry = null
                            haptics.tick()
                            onOpenInArca(entry)
                        }
                    }
                } else {
                    null
                },
                onOpenInPharosApp = if (!entry.isDirectory && onOpenInPharosApp != null && isPharosOpenableExtension(entry.name)) {
                    {
                        if (!sheetActionDispatched) {
                            sheetActionDispatched = true
                            sheetEntry = null
                            haptics.tick()
                            onOpenInPharosApp(entry)
                        }
                    }
                } else {
                    null
                },
                onUploadToRemote = if (!entry.isDirectory && onUploadToRemote != null) {
                    {
                        if (!sheetActionDispatched && !uiState.isBusy) {
                            sheetActionDispatched = true
                            sheetEntry = null
                            haptics.tick()
                            onUploadToRemote(entry)
                        }
                    }
                } else {
                    null
                },
                onRename = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    sheetEntry = null
                    renameTarget = entry
                },
                onArchive = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    sheetEntry = null
                    archiveTargets = listOf(entry)
                },
                onExtract = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    sheetEntry = null
                    if (isEncryptedVault(entry.name)) {
                        extractVaultTarget = entry
                    } else {
                        onExtractArchive(entry, null)
                    }
                },
                onComputeChecksums = {
                    if (checksumState is ChecksumState.Loading) return@FilePropertiesSheetContent
                    val requestedPath = entry.path
                    checksumState = ChecksumState.Loading
                    scope.launch {
                        val result = onComputeChecksums(entry)
                        if (sheetEntry?.path == requestedPath) {
                            checksumState = result.fold(
                                onSuccess = { ChecksumState.Ready(it) },
                                onFailure = { ChecksumState.Failed(it.localizedMessage) }
                            )
                        }
                    }
                },
                onCopyChecksum = { label, digest ->
                    runActionGuarded {
                        copyToClipboard(context, label, digest)
                        haptics.tick()
                        onShowMessage(context.getString(R.string.files_checksum_copied, label))
                    }
                },
                onDelete = {
                    if (sheetActionDispatched || uiState.isBusy) return@FilePropertiesSheetContent
                    sheetActionDispatched = true
                    sheetEntry = null
                    deleteTargets = listOf(entry)
                }
            )
        }
    }

    if (showNewFolderDialog) {
        NameEntryDialog(
            title = stringResource(R.string.files_dialog_new_folder_title),
            fieldLabel = stringResource(R.string.files_dialog_folder_name_label),
            confirmLabel = stringResource(R.string.files_dialog_create),
            initialValue = "",
            disallowUnchanged = false,
            isBusy = uiState.isBusy,
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                haptics.confirm()
                onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        NameEntryDialog(
            title = stringResource(R.string.files_dialog_rename_title),
            fieldLabel = stringResource(R.string.files_dialog_name_label),
            confirmLabel = stringResource(R.string.files_dialog_save),
            initialValue = target.name,
            disallowUnchanged = true,
            isBusy = uiState.isBusy,
            onDismiss = { renameTarget = null },
            onConfirm = { nextName ->
                renameTarget = null
                haptics.confirm()
                onRenameEntry(target, nextName)
            }
        )
    }

    if (deleteTargets.isNotEmpty()) {
        DeleteConfirmDialog(
            entries = deleteTargets,
            isBusy = uiState.isBusy,
            onDismiss = { deleteTargets = emptyList() },
            onConfirm = {
                val confirmed = deleteTargets
                if (confirmed.isEmpty()) return@DeleteConfirmDialog
                deleteTargets = emptyList()
                haptics.warning()
                onDeleteEntries(confirmed)
            }
        )
    }

    if (archiveTargets.isNotEmpty()) {
        CreateArchiveDialog(
            entries = archiveTargets,
            isBusy = uiState.isBusy,
            onValidationError = { haptics.warning() },
            onTogglePassphraseVisibility = { haptics.tick() },
            onDismiss = { archiveTargets = emptyList() },
            onConfirm = { name, format, passphrase ->
                val paths = archiveTargets.map { it.path }
                if (paths.isEmpty()) {
                    passphrase?.fill('\u0000')
                    archiveTargets = emptyList()
                    return@CreateArchiveDialog
                }
                archiveTargets = emptyList()
                haptics.confirm()
                onCreateArchive(paths, name, format, passphrase)
            }
        )
    }

    extractVaultTarget?.let { target ->
        ExtractVaultPassphraseDialog(
            entry = target,
            isBusy = uiState.isBusy,
            onTogglePassphraseVisibility = { haptics.tick() },
            onDismiss = { extractVaultTarget = null },
            onConfirm = { passphrase ->
                extractVaultTarget = null
                haptics.confirm()
                onExtractArchive(target, passphrase)
            }
        )
    }
}

@Composable
private fun BrowserTabStrip(
    tabs: List<FileTab>,
    activeTabIndex: Int,
    onSwitchTab: (Int) -> Unit,
    onAddTab: () -> Unit,
    onCloseTab: (Int) -> Unit
) {
    val canClose = tabs.size > 1
    val listState = rememberLazyListState()
    LaunchedEffect(activeTabIndex, tabs.size) {
        if (activeTabIndex in tabs.indices) {
            listState.animateScrollToItem(activeTabIndex)
        }
    }

    LazyRow(
        state = listState,
        contentPadding = PaddingValues(
            horizontal = PharosSpacing.screenHorizontal,
            vertical = PharosSpacing.xs
        ),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(
            items = tabs,
            key = { _, tab -> tab.id },
            contentType = { _, _ -> "tab_pill" }
        ) { index, tab ->
            val isActive = index == activeTabIndex
            val closeCd = stringResource(R.string.files_tab_close_cd, tab.title)
            val containerColor = if (isActive) {
                PharosTheme.colors.accentSoft
            } else {
                PharosTheme.colors.surfaceSubtle
            }
            val contentColor = if (isActive) {
                PharosTheme.colors.accentInk
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            val border = if (!isActive && !PharosTheme.colors.isDark) {
                BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
            } else {
                null
            }

            Box(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .semantics { selected = isActive }
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .clickable(role = Role.Tab) { onSwitchTab(index) },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.pill),
                    color = containerColor,
                    contentColor = contentColor,
                    border = border,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.heightIn(min = TabPillHeight)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(
                            start = PharosSpacing.sm,
                            end = if (canClose) PharosSpacing.xxs else PharosSpacing.sm
                        )
                    ) {
                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                        if (canClose) {
                            Spacer(modifier = Modifier.width(2.dp))
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClick = { onCloseTab(index) }
                                    )
                                    .semantics { contentDescription = closeCd },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    modifier = Modifier.size(TinyIconSize)
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "add_tab_button", contentType = "add_tab_button") {
            val addTabCd = stringResource(R.string.files_tab_add_cd)
            Box(
                modifier = Modifier
                    .size(PharosSpacing.minTouchTarget)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onAddTab)
                    .semantics { contentDescription = addTabCd },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = PharosTheme.colors.surfaceSubtle,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.size(TabPillHeight)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BreadcrumbBar(
    workspaceRootPath: String,
    currentDirectoryPath: String,
    canNavigateUp: Boolean,
    onNavigateUp: () -> Unit,
    onNavigateTo: (String) -> Unit
) {
    val rootLabel = stringResource(R.string.files_breadcrumb_root)
    val segments = remember(workspaceRootPath, currentDirectoryPath, rootLabel) {
        buildBreadcrumbSegments(workspaceRootPath, currentDirectoryPath, rootLabel)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(segments.size, currentDirectoryPath) {
        if (segments.isNotEmpty()) {
            listState.animateScrollToItem(segments.lastIndex)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onNavigateUp,
            enabled = canNavigateUp,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = stringResource(R.string.files_navigate_up_cd),
                tint = if (canNavigateUp) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                },
                modifier = Modifier.size(18.dp)
            )
        }

        LazyRow(
            state = listState,
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(end = PharosSpacing.sm),
            modifier = Modifier.weight(1f)
        ) {
            itemsIndexed(
                items = segments,
                key = { idx, seg -> "${idx}_${seg.path}" },
                contentType = { _, _ -> "breadcrumb_segment" }
            ) { index, segment ->
                val isLast = index == segments.lastIndex
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.animateItem()
                ) {
                    Text(
                        text = segment.label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isLast) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .heightIn(min = PharosSpacing.minTouchTarget)
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .clickable(enabled = !isLast) { onNavigateTo(segment.path) }
                            .padding(horizontal = 6.dp, vertical = 12.dp)
                    )
                    if (!isLast) {
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(TinyIconSize)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SafBookmarksRow(
    safRoots: List<SafRootBookmark>,
    onOpenSafFolder: (SafRootBookmark) -> Unit,
    onAddSafFolder: () -> Unit
) {
    val addCd = stringResource(R.string.files_saf_add_folder_cd)
    LazyRow(
        contentPadding = PaddingValues(
            start = PharosSpacing.screenHorizontal,
            end = PharosSpacing.screenHorizontal,
            bottom = PharosSpacing.xs
        ),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        items(
            items = safRoots,
            key = { it.uriString },
            contentType = { "saf_bookmark" }
        ) { bookmark ->
            Box(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(role = Role.Button) { onOpenSafFolder(bookmark) },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = PharosTheme.colors.surfaceSubtle,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = if (!PharosTheme.colors.isDark) {
                        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
                    } else {
                        null
                    },
                    modifier = Modifier.heightIn(min = BookmarkChipHeight)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = PharosSpacing.xs)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = bookmark.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        item(key = "add_saf_folder", contentType = "add_saf_folder") {
            Box(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(role = Role.Button, onClick = onAddSafFolder)
                    .semantics { contentDescription = addCd },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = Color.Transparent,
                    contentColor = PharosTheme.colors.accentInk,
                    border = BorderStroke(HairlineWidth, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.heightIn(min = BookmarkChipHeight)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = PharosSpacing.xs)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.files_saf_add_folder),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserToolbar(
    useGridView: Boolean,
    sortBy: FileSortBy,
    sortDir: FileSortDir,
    isBusy: Boolean,
    onToggleGridView: () -> Unit,
    onSortChange: (FileSortBy, FileSortDir) -> Unit,
    onRefresh: () -> Unit,
    onNewFolder: () -> Unit,
    onImportFile: () -> Unit
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .padding(horizontal = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggleGridView) {
                Icon(
                    imageVector = if (useGridView) Icons.Rounded.ViewAgenda else Icons.Rounded.GridView,
                    contentDescription = stringResource(
                        if (useGridView) R.string.files_view_list_cd else R.string.files_view_grid_cd
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box(modifier = Modifier.weight(1f, fill = false)) {
                val sortCd = stringResource(R.string.files_sort_cd)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .clickable(role = Role.Button) { sortMenuExpanded = true }
                        .semantics { contentDescription = sortCd }
                        .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = sortByLabel(sortBy),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Icon(
                        imageVector = if (sortDir == FileSortDir.ASC) {
                            Icons.Rounded.ArrowUpward
                        } else {
                            Icons.Rounded.ArrowDownward
                        },
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(TinyIconSize)
                    )
                }

                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false }
                ) {
                    FileSortBy.entries.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = sortByLabel(option),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = if (option == sortBy) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSortChange(option, sortDir)
                            }
                        )
                    }
                    HorizontalDivider(
                        thickness = HairlineWidth,
                        color = PharosTheme.colors.hairline,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                    FileSortDir.entries.forEach { dir ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(
                                        if (dir == FileSortDir.ASC) R.string.files_sort_asc else R.string.files_sort_desc
                                    ),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = if (dir == sortDir) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSortChange(sortBy, dir)
                            }
                        )
                    }
                }
            }
        }

        IconButton(onClick = onRefresh, enabled = !isBusy) {
            Icon(
                imageVector = Icons.Rounded.Refresh,
                contentDescription = stringResource(R.string.files_refresh_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(onClick = onNewFolder, enabled = !isBusy) {
            Icon(
                imageVector = Icons.Outlined.CreateNewFolder,
                contentDescription = stringResource(R.string.files_new_folder),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(onClick = onImportFile, enabled = !isBusy) {
            Icon(
                imageVector = Icons.Outlined.UploadFile,
                contentDescription = stringResource(R.string.files_import_file),
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    isAllSelected: Boolean,
    isBusy: Boolean,
    isRu: Boolean,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onArchiveSelected: () -> Unit,
    onDeleteSelected: () -> Unit
) {
    val selectAllCd = if (isAllSelected) {
        stringResource(R.string.files_selection_clear_cd)
    } else if (isRu) {
        "Выбрать все"
    } else {
        "Select all"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PharosTheme.colors.accentSoft)
            .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = PharosSpacing.minTouchTarget),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClearSelection,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.files_selection_clear_cd),
                    tint = PharosTheme.colors.accentInk
                )
            }

            Text(
                text = stringResource(R.string.files_selected_count, selectedCount),
                style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            IconButton(
                onClick = onToggleSelectAll,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SelectAll,
                    contentDescription = selectAllCd,
                    tint = PharosTheme.colors.accentInk
                )
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End)
        ) {
            TextButton(
                onClick = onArchiveSelected,
                enabled = !isBusy,
                colors = ButtonDefaults.textButtonColors(contentColor = PharosTheme.colors.accentInk),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Archive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.files_action_archive),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TextButton(
                onClick = onDeleteSelected,
                enabled = !isBusy,
                colors = ButtonDefaults.textButtonColors(contentColor = PharosTheme.colors.danger),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.files_action_delete),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    entry: FileEntry,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    locale: Locale,
    dateFormatters: FileDateFormatters,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val visual = resolveEntryVisual(entry)
    val metaText = formatEntrySubtitle(entry, locale, dateFormatters)
    val rowBg = if (isSelected) PharosTheme.colors.accentSoft.copy(alpha = 0.55f) else Color.Transparent
    val contentAlpha = if (entry.isHidden && !isSelected) HIDDEN_ITEM_ALPHA else 1f
    val moreCd = stringResource(R.string.files_action_more_cd, entry.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .semantics { selected = isSelected }
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(IconPlateSize)
                .alpha(contentAlpha)
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .background(visual.plateColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = visual.icon,
                contentDescription = null,
                tint = visual.tint,
                modifier = Modifier.size(FileIconSize)
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

        Column(
            modifier = Modifier
                .weight(1f)
                .alpha(contentAlpha),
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
                text = metaText,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (isSelectionMode) {
            Box(
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSelected) {
                        Icons.Rounded.CheckCircle
                    } else {
                        Icons.Rounded.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
            }
        } else {
            IconButton(onClick = onMoreClick) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = moreCd,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    entry: FileEntry,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    locale: Locale,
    dateFormatters: FileDateFormatters,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = resolveEntryVisual(entry)
    val sizeOrCount = formatEntryPrimaryMeta(entry, locale)
    val dateLabel = remember(entry.lastModifiedMillis, dateFormatters) {
        formatCompactDate(entry.lastModifiedMillis, dateFormatters)
    }
    val metaLine = remember(sizeOrCount, dateLabel) { "$sizeOrCount · $dateLabel" }
    val contentAlpha = if (entry.isHidden && !isSelected) HIDDEN_ITEM_ALPHA else 1f
    val border = when {
        isSelected -> BorderStroke(SelectedBorderWidth, MaterialTheme.colorScheme.primary)
        !PharosTheme.colors.isDark -> BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
        else -> null
    }
    val containerColor = if (isSelected) {
        PharosTheme.colors.accentSoft.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val moreCd = stringResource(R.string.files_action_more_cd, entry.name)

    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = containerColor,
        border = border,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .semantics { selected = isSelected }
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.sm, end = PharosSpacing.xxs, top = PharosSpacing.sm, bottom = PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(GridIconPlateSize)
                        .alpha(contentAlpha)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(visual.plateColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = null,
                        tint = visual.tint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                if (isSelectionMode) {
                    Box(
                        modifier = Modifier.size(PharosSpacing.minTouchTarget),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSelected) {
                                Icons.Rounded.CheckCircle
                            } else {
                                Icons.Rounded.RadioButtonUnchecked
                            },
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(PharosSpacing.minTouchTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onMoreClick)
                            .semantics { contentDescription = moreCd },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(end = PharosSpacing.xs)
                    .alpha(contentAlpha)
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = metaLine,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(end = PharosSpacing.xs)
                    .alpha(contentAlpha)
            )
        }
    }
}

@Composable
private fun FilePropertiesSheetContent(
    entry: FileEntry,
    workspaceRootPath: String,
    locale: Locale,
    isRu: Boolean,
    dateFormatters: FileDateFormatters,
    checksumState: ChecksumState,
    onOpenFolder: () -> Unit,
    onShare: () -> Unit,
    onOpenInArca: (() -> Unit)?,
    onOpenInPharosApp: (() -> Unit)?,
    onUploadToRemote: (() -> Unit)?,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onExtract: () -> Unit,
    onComputeChecksums: () -> Unit,
    onCopyChecksum: (label: String, value: String) -> Unit,
    onDelete: () -> Unit
) {
    val visual = resolveEntryVisual(entry)
    val canExtract = !entry.isDirectory && isExtractableArchive(entry.name)
    val formattedSize = remember(entry.sizeBytes, locale) {
        SafFileHelper.formatFileSize(entry.sizeBytes, locale)
    }
    val primaryMeta = formatEntryPrimaryMeta(entry, locale)
    val fullModifiedDate = remember(entry.lastModifiedMillis, dateFormatters) {
        formatFullDateTime(entry.lastModifiedMillis, dateFormatters)
    }
    val exactBytes = remember(entry.sizeBytes, locale) {
        NumberFormat.getIntegerInstance(locale).format(entry.sizeBytes.coerceAtLeast(0L))
    }
    val typeLabel = if (entry.isDirectory) {
        stringResource(R.string.files_detail_type_folder)
    } else if (isEncryptedVault(entry.name)) {
        stringResource(R.string.files_encrypted_badge)
    } else {
        remember(entry.name, entry.mimeType) {
            entry.mimeType.ifBlank { extensionOf(entry.name).uppercase(Locale.ROOT) }.ifBlank { "—" }
        }
    }
    val relativeLocation = remember(entry.path, workspaceRootPath) {
        formatRelativeParent(entry.path, workspaceRootPath)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(visual.plateColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = null,
                    tint = visual.tint,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.sm))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                val hiddenLabel = if (entry.isHidden) stringResource(R.string.files_hidden_label) else null
                val badge = remember(primaryMeta, hiddenLabel) {
                    if (hiddenLabel != null) "$primaryMeta · $hiddenLabel" else primaryMeta
                }
                Text(
                    text = badge,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        PharosGroupedSection(title = stringResource(R.string.files_sheet_details_title)) {
            PharosListRow(
                title = stringResource(R.string.files_detail_type),
                subtitle = typeLabel
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
            if (entry.isDirectory) {
                PharosListRow(
                    title = stringResource(R.string.files_detail_size),
                    subtitle = primaryMeta
                )
            } else {
                PharosListRow(
                    title = stringResource(R.string.files_detail_size),
                    subtitle = stringResource(R.string.files_detail_size_bytes, formattedSize, exactBytes)
                )
            }
            PharosInsetDivider(startIndent = PharosSpacing.md)
            PharosListRow(
                title = stringResource(R.string.files_detail_modified),
                subtitle = fullModifiedDate
            )
            if (relativeLocation.isNotBlank()) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
                PharosListRow(
                    title = stringResource(R.string.files_detail_path),
                    subtitle = relativeLocation
                )
            }
        }

        if (!entry.isDirectory) {
            ChecksumSection(
                checksumState = checksumState,
                locale = locale,
                onCompute = onComputeChecksums,
                onCopy = onCopyChecksum
            )
        }

        PharosGroupedSection(title = stringResource(R.string.files_sheet_actions_title)) {
            if (entry.isDirectory) {
                SheetActionRow(
                    icon = Icons.Outlined.FolderOpen,
                    label = stringResource(R.string.files_action_open),
                    onClick = onOpenFolder
                )
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            } else {
                if (onOpenInArca != null) {
                    SheetActionRow(
                        icon = Icons.Rounded.Shield,
                        label = stringResource(R.string.files_action_open_in_arca),
                        subtitle = stringResource(R.string.files_arca_action_open_subtitle),
                        tint = PharosTheme.colors.accentInk,
                        onClick = onOpenInArca
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
                if (onOpenInPharosApp != null) {
                    val pharosAction = resolvePharosOpenAction(entry.name)
                    if (pharosAction != null) {
                        SheetActionRow(
                            icon = pharosAction.first,
                            label = stringResource(pharosAction.second),
                            tint = PharosTheme.colors.accentInk,
                            onClick = onOpenInPharosApp
                        )
                        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                    }
                }
                SheetActionRow(
                    icon = Icons.Rounded.Share,
                    label = stringResource(R.string.files_action_share),
                    onClick = onShare
                )
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                if (onUploadToRemote != null) {
                    SheetActionRow(
                        icon = Icons.Outlined.CloudUpload,
                        label = if (isRu) "Загрузить на сервер" else "Upload to remote",
                        onClick = onUploadToRemote
                    )
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
            }

            if (canExtract) {
                SheetActionRow(
                    icon = Icons.Rounded.Unarchive,
                    label = stringResource(R.string.files_action_extract),
                    onClick = onExtract
                )
                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
            }

            SheetActionRow(
                icon = Icons.Outlined.Edit,
                label = stringResource(R.string.files_action_rename),
                onClick = onRename
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

            SheetActionRow(
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.files_action_archive),
                onClick = onArchive
            )
            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)

            SheetActionRow(
                icon = Icons.Outlined.DeleteOutline,
                label = stringResource(R.string.files_action_delete),
                tint = PharosTheme.colors.danger,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun ChecksumSection(
    checksumState: ChecksumState,
    locale: Locale,
    onCompute: () -> Unit,
    onCopy: (label: String, value: String) -> Unit
) {
    val sha256Label = stringResource(R.string.files_checksum_sha256)
    val sha512Label = stringResource(R.string.files_checksum_sha512)

    PharosGroupedSection(title = stringResource(R.string.files_checksum_title)) {
        when (checksumState) {
            is ChecksumState.Idle -> {
                SheetActionRow(
                    icon = Icons.Rounded.Fingerprint,
                    label = stringResource(R.string.files_checksum_compute),
                    onClick = onCompute
                )
            }

            is ChecksumState.Loading -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = stringResource(R.string.files_checksum_computing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            is ChecksumState.Ready -> {
                val formattedProcessed = remember(checksumState.result.bytesProcessed, locale) {
                    SafFileHelper.formatFileSize(checksumState.result.bytesProcessed, locale)
                }
                val processedLabel = stringResource(
                    R.string.files_checksum_bytes_processed,
                    formattedProcessed
                )
                ChecksumDigestRow(
                    label = sha256Label,
                    digest = checksumState.result.sha256,
                    onCopy = { onCopy(sha256Label, checksumState.result.sha256) }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                ChecksumDigestRow(
                    label = sha512Label,
                    digest = checksumState.result.sha512,
                    onCopy = { onCopy(sha512Label, checksumState.result.sha512) }
                )
                PharosInsetDivider(startIndent = PharosSpacing.md)
                Text(
                    text = processedLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs)
                )
            }

            is ChecksumState.Failed -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = checksumState.message?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.files_checksum_error),
                        style = MaterialTheme.typography.bodyMedium,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onCompute,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.files_checksum_retry),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChecksumDigestRow(
    label: String,
    digest: String,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xs, bottom = PharosSpacing.xs),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = digest,
                style = PharosTextStyles.monoCode,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        IconButton(onClick = onCopy) {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.files_checksum_copy_cd, label),
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    PharosListRow(
        title = label,
        subtitle = subtitle,
        titleColor = tint,
        leading = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
private fun NameEntryDialog(
    title: String,
    fieldLabel: String,
    confirmLabel: String,
    initialValue: String,
    disallowUnchanged: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    isBusy: Boolean = false
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    var submitted by remember(initialValue) { mutableStateOf(false) }
    val trimmed = value.trim()
    val hasInvalidChars = value.contains('/') || value.contains('\\') || value.length > MAX_FILE_NAME_LENGTH
    val isReservedDot = trimmed == "." || trimmed == ".."
    val showError = value.isNotEmpty() && (trimmed.isEmpty() || hasInvalidChars || isReservedDot)
    val canConfirm = !isBusy && !submitted && trimmed.isNotEmpty() && !hasInvalidChars && !isReservedDot &&
        (!disallowUnchanged || trimmed != initialValue)

    AlertDialog(
        onDismissRequest = { if (!isBusy && !submitted) onDismiss() },
        title = {
            Text(
                text = title,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    enabled = !isBusy && !submitted,
                    label = {
                        Text(
                            text = fieldLabel,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    isError = showError,
                    supportingText = if (showError) {
                        { Text(text = stringResource(R.string.files_dialog_name_invalid)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy && !submitted,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isBusy || submitted || !canConfirm) return@TextButton
                    submitted = true
                    onConfirm(trimmed)
                },
                enabled = canConfirm,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = confirmLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun DeleteConfirmDialog(
    entries: List<FileEntry>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    isBusy: Boolean = false
) {
    var submitted by remember(entries) { mutableStateOf(false) }
    val title = if (entries.size == 1) {
        stringResource(R.string.files_dialog_delete_single_title, entries.first().name)
    } else {
        stringResource(R.string.files_dialog_delete_title, entries.size)
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy && !submitted) onDismiss() },
        title = {
            Text(
                text = title,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(text = stringResource(R.string.files_dialog_delete_body))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy && !submitted,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isBusy || submitted) return@TextButton
                    submitted = true
                    onConfirm()
                },
                enabled = !isBusy && !submitted,
                colors = ButtonDefaults.textButtonColors(contentColor = PharosTheme.colors.danger),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_action_delete),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun CreateArchiveDialog(
    entries: List<FileEntry>,
    isBusy: Boolean,
    onValidationError: () -> Unit,
    onTogglePassphraseVisibility: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (name: String, format: ArchiveFormat, passphrase: CharArray?) -> Unit
) {
    val defaultBase = if (entries.size == 1) {
        val first = entries.first()
        if (first.isDirectory) {
            first.name
        } else {
            first.name.substringBeforeLast('.').ifBlank { first.name }
        }
    } else {
        stringResource(R.string.files_dialog_archive_default_name)
    }
    var archiveName by remember(defaultBase) { mutableStateOf(defaultBase) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var passphraseChars by remember { mutableStateOf(CharArray(0)) }
    var confirmChars by remember { mutableStateOf(CharArray(0)) }
    var showPassphrase by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val shortError = stringResource(
        R.string.files_vault_error_passphrase_short,
        ArchiveEngine.MIN_PASSPHRASE_LENGTH
    )
    val mismatchError = stringResource(R.string.files_vault_error_passphrase_mismatch)
    val invalidNameError = stringResource(R.string.files_dialog_name_invalid)

    val clearSecrets: () -> Unit = {
        passphraseChars.fill('\u0000')
        confirmChars.fill('\u0000')
        passphraseChars = CharArray(0)
        confirmChars = CharArray(0)
    }

    DisposableEffect(Unit) {
        onDispose {
            clearSecrets()
        }
    }

    val trimmedName = archiveName.trim()
    val hasInvalidName = archiveName.contains('/') || archiveName.contains('\\') ||
        archiveName.length > MAX_FILE_NAME_LENGTH || trimmedName == "." || trimmedName == ".."
    val needsPassphrase = format == ArchiveFormat.PHVAULT
    val passphraseTooShort = needsPassphrase && passphraseChars.isNotEmpty() &&
        passphraseChars.size < ArchiveEngine.MIN_PASSPHRASE_LENGTH
    val passphraseMismatch = needsPassphrase && confirmChars.isNotEmpty() &&
        !passphraseChars.contentEquals(confirmChars)
    val canAttemptConfirm = !isBusy && !submitted && trimmedName.isNotEmpty() && !hasInvalidName

    val dismissSafely: () -> Unit = {
        if (!isBusy) {
            clearSecrets()
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = dismissSafely,
        title = {
            Text(
                text = stringResource(R.string.files_dialog_archive_title),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_archive_selected_count, entries.size),
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                OutlinedTextField(
                    value = archiveName,
                    onValueChange = {
                        archiveName = it
                        validationError = null
                    },
                    enabled = !isBusy && !submitted,
                    label = {
                        Text(
                            text = stringResource(R.string.files_dialog_archive_name_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = if (needsPassphrase) ImeAction.Next else ImeAction.Done
                    ),
                    isError = archiveName.isNotEmpty() && (trimmedName.isEmpty() || hasInvalidName),
                    supportingText = if (archiveName.isNotEmpty() && (trimmedName.isEmpty() || hasInvalidName)) {
                        { Text(text = invalidNameError) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.files_dialog_archive_format_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .clip(RoundedCornerShape(PharosCornerRadius.control))
                            .background(PharosTheme.colors.surfaceSubtle)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        ArchiveFormat.entries.forEach { option ->
                            val isSelected = option == format
                            val label = when (option) {
                                ArchiveFormat.ZIP -> ".zip"
                                ArchiveFormat.TAR -> ".tar"
                                ArchiveFormat.PHVAULT -> ".phvault"
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = PharosSpacing.minTouchTarget)
                                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                                    .background(
                                        if (isSelected) PharosTheme.colors.accentSoft else Color.Transparent
                                    )
                                    .selectable(
                                        selected = isSelected,
                                        enabled = !isBusy && !submitted,
                                        role = Role.RadioButton,
                                        onClick = {
                                            if (option != ArchiveFormat.PHVAULT) {
                                                clearSecrets()
                                            }
                                            validationError = null
                                            format = option
                                        }
                                    )
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) {
                                        PharosTheme.colors.accentInk
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (needsPassphrase) {
                    PassphraseField(
                        value = String(passphraseChars),
                        onValueChange = { next ->
                            passphraseChars.fill('\u0000')
                            passphraseChars = next.toCharArray()
                            validationError = null
                        },
                        label = stringResource(R.string.files_dialog_archive_passphrase_label),
                        visible = showPassphrase,
                        enabled = !isBusy && !submitted,
                        isError = passphraseTooShort || validationError == shortError,
                        supportingText = if (passphraseTooShort || validationError == shortError) {
                            shortError
                        } else {
                            stringResource(
                                R.string.files_vault_passphrase_min_hint,
                                ArchiveEngine.MIN_PASSPHRASE_LENGTH
                            )
                        },
                        imeAction = ImeAction.Next,
                        onToggleVisible = {
                            onTogglePassphraseVisibility()
                            showPassphrase = !showPassphrase
                        }
                    )

                    PassphraseField(
                        value = String(confirmChars),
                        onValueChange = { next ->
                            confirmChars.fill('\u0000')
                            confirmChars = next.toCharArray()
                            validationError = null
                        },
                        label = stringResource(R.string.files_vault_passphrase_confirm_label),
                        visible = showPassphrase,
                        enabled = !isBusy && !submitted,
                        isError = passphraseMismatch || validationError == mismatchError,
                        supportingText = if (passphraseMismatch || validationError == mismatchError) {
                            mismatchError
                        } else {
                            null
                        },
                        imeAction = ImeAction.Done,
                        onToggleVisible = {
                            onTogglePassphraseVisibility()
                            showPassphrase = !showPassphrase
                        }
                    )
                } else {
                    Text(
                        text = stringResource(R.string.files_dialog_archive_unencrypted_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(SpinnerSize),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(R.string.files_dialog_archive_confirm),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = dismissSafely,
                enabled = !isBusy,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isBusy || submitted) return@TextButton
                    val error = when {
                        trimmedName.isEmpty() || hasInvalidName -> invalidNameError
                        needsPassphrase && passphraseChars.size < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                        needsPassphrase && !passphraseChars.contentEquals(confirmChars) -> mismatchError
                        else -> null
                    }
                    if (error != null) {
                        validationError = error
                        onValidationError()
                        return@TextButton
                    }
                    submitted = true
                    val secret = if (needsPassphrase) passphraseChars.copyOf() else null
                    clearSecrets()
                    onConfirm(trimmedName, format, secret)
                },
                enabled = canAttemptConfirm,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_archive_confirm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun ExtractVaultPassphraseDialog(
    entry: FileEntry,
    isBusy: Boolean,
    onTogglePassphraseVisibility: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphraseChars by remember { mutableStateOf(CharArray(0)) }
    var visible by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    val clearSecret: () -> Unit = {
        passphraseChars.fill('\u0000')
        passphraseChars = CharArray(0)
    }

    DisposableEffect(Unit) {
        onDispose {
            clearSecret()
        }
    }

    val dismissSafely: () -> Unit = {
        if (!isBusy) {
            clearSecret()
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = dismissSafely,
        title = {
            Text(
                text = stringResource(R.string.files_dialog_extract_vault_title),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_extract_vault_body, entry.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PassphraseField(
                    value = String(passphraseChars),
                    onValueChange = { next ->
                        passphraseChars.fill('\u0000')
                        passphraseChars = next.toCharArray()
                    },
                    label = stringResource(R.string.files_dialog_passphrase_label),
                    visible = visible,
                    enabled = !isBusy && !submitted,
                    imeAction = ImeAction.Done,
                    onToggleVisible = {
                        onTogglePassphraseVisibility()
                        visible = !visible
                    }
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = dismissSafely,
                enabled = !isBusy,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isBusy || submitted || passphraseChars.isEmpty()) return@TextButton
                    submitted = true
                    val secret = passphraseChars.copyOf()
                    clearSecret()
                    onConfirm(secret)
                },
                enabled = !isBusy && !submitted && passphraseChars.isNotEmpty(),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dialog_extract_confirm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun PassphraseField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onToggleVisible: () -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        label = {
            Text(
                text = label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        isError = isError,
        supportingText = supportingText?.let { msg ->
            {
                Text(
                    text = msg,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = imeAction
        ),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(
                onClick = onToggleVisible,
                enabled = enabled,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = stringResource(
                        if (visible) R.string.files_dialog_passphrase_hide_cd else R.string.files_dialog_passphrase_show_cd
                    ),
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun sortByLabel(sortBy: FileSortBy): String = stringResource(
    when (sortBy) {
        FileSortBy.NAME -> R.string.files_sort_name
        FileSortBy.SIZE -> R.string.files_sort_size
        FileSortBy.MODIFIED -> R.string.files_sort_modified
        FileSortBy.TYPE -> R.string.files_sort_type
    }
)

@Composable
private fun rememberActionGuard(cooldownMs: Long = ACTION_DEBOUNCE_MS): (action: () -> Unit) -> Unit {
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
private fun rememberKeyboardDismissOnScrollConnection(): NestedScrollConnection {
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
private fun formatEntryPrimaryMeta(entry: FileEntry, locale: Locale): String =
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
private fun formatEntrySubtitle(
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
private fun resolveEntryVisual(entry: FileEntry): EntryVisual {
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

private fun buildDateFormatters(locale: Locale, is24Hour: Boolean): FileDateFormatters {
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

private fun formatCompactDate(epochMillis: Long, formatters: FileDateFormatters): String {
    if (epochMillis <= 0L) return "—"
    val dateTime = Instant.ofEpochMilli(epochMillis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    return when {
        date == formatters.today -> formatters.timeFormatter.format(dateTime)
        date.year == formatters.today.year -> formatters.sameYearFormatter.format(dateTime)
        else -> formatters.otherYearFormatter.format(dateTime)
    }
}

private fun formatFullDateTime(epochMillis: Long, formatters: FileDateFormatters): String {
    if (epochMillis <= 0L) return "—"
    return formatters.fullDateTimeFormatter.format(
        Instant.ofEpochMilli(epochMillis).atZone(formatters.zone)
    )
}

private fun normalizePath(raw: String): String =
    raw.replace('\\', '/').trimEnd('/').ifEmpty { if (raw.startsWith('/')) "/" else "" }

private fun canNavigateUpFrom(workspaceRootPath: String, currentDirectoryPath: String): Boolean {
    val root = normalizePath(workspaceRootPath)
    val current = normalizePath(currentDirectoryPath)
    if (current.isEmpty()) return false
    if (root.isNotEmpty() && current == root) return false
    return current != "/"
}

private fun buildBreadcrumbSegments(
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

private fun formatRelativeParent(entryPath: String, workspaceRootPath: String): String {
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

private fun extensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || dot == name.lastIndex) return ""
    return name.substring(dot + 1).lowercase(Locale.ROOT)
}

private fun isEncryptedVault(name: String): Boolean = extensionOf(name) == "phvault"

private fun isExtractableArchive(name: String): Boolean = extensionOf(name) in EXTRACTABLE_EXTENSIONS

private fun isPharosOpenableExtension(name: String): Boolean =
    extensionOf(name) in PHAROS_OPENABLE_EXTENSIONS

private fun resolvePharosOpenAction(name: String): Pair<ImageVector, Int>? = when (extensionOf(name)) {
    "md", "txt" -> Icons.Rounded.Description to R.string.files_action_open_in_notes
    "vcf" -> Icons.Outlined.Person to R.string.files_action_open_in_contacts
    "ics" -> Icons.Outlined.Event to R.string.files_action_open_in_calendar
    else -> null
}

private val PHAROS_OPENABLE_EXTENSIONS = setOf("md", "txt", "vcf", "ics")

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
