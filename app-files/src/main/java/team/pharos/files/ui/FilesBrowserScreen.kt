package team.pharos.files.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.R
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.RecentMediaFilter
import team.pharos.files.core.StorageAccessStatus
import team.pharos.files.core.StorageRoot
import team.pharos.files.data.TrashEntry

private val HairlineWidth = 0.5.dp
private val ListBottomPadding = 88.dp
private val TabCloseTouchTargetSize = 44.dp
private const val EMPTY_STATE_GRACE_MS = 220L
private const val FOLDER_TRANSITION_MS = 180
private const val VIEW_MODE_FADE_IN_MS = 180
private const val VIEW_MODE_FADE_OUT_MS = 120
private val FolderSlideOffset = 10.dp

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
    onCreateArchive: (paths: List<String>, name: String, format: ArchiveFormat, passphrase: CharArray?) -> Unit,
    onExtractArchive: (entry: FileEntry, passphrase: CharArray?) -> Unit,
    onComputeChecksums: suspend (FileEntry) -> Result<ChecksumResult>,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    onUploadToRemote: ((FileEntry) -> Unit)? = null,
    onOpenInPharosApp: ((FileEntry) -> Unit)? = null,
    onOpenInArca: ((FileEntry) -> Unit)? = null,
    onToggleShowHidden: () -> Unit = {},
    onCopyEntries: (sourcePaths: List<String>, targetDirPath: String) -> Unit = { _, _ -> },
    onMoveEntries: (sourcePaths: List<String>, targetDirPath: String) -> Unit = { _, _ -> },
    showRecentsAtRoot: Boolean = true,
    onShowRecentsChange: (Boolean) -> Unit = {},
    onRequestAllFilesAccess: () -> Unit = {},
    onDismissAllFilesOnboarding: () -> Unit = {},
    onSelectStorageRoot: (StorageRoot) -> Unit = {},
    onSelectRecentFilter: (RecentMediaFilter) -> Unit = {},
    onOpenCategory: (RecentMediaFilter) -> Unit = {},
    onOpenDownloads: (() -> Unit)? = null,
    onOpenTrash: () -> Unit = {},
    onCloseTrash: () -> Unit = {},
    onOpenVault: () -> Unit = {},
    onOpenNetwork: () -> Unit = {},
    showNetworkCategory: Boolean = true,
    onOpenDrawer: () -> Unit = {},
    onCancelTransfer: (String) -> Unit = {},
    onDismissTransfer: (String) -> Unit = {},
    onRestoreTrash: (TrashEntry) -> Unit = {},
    onDeleteTrashPermanently: (TrashEntry) -> Unit = {},
    onEmptyTrash: () -> Unit = {},
    onMoveToTrash: ((List<String>) -> Unit)? = null,
    onOpenQuickPreview: (FileEntry?) -> Unit = {},
    onDismissQuickPreview: () -> Unit = {},
    onShareEntries: ((List<FileEntry>) -> Unit)? = null
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val haptics = rememberPharosHaptics()
    val runActionGuarded = rememberActionGuard()
    val dismissKeyboardConnection = rememberKeyboardDismissOnScrollConnection()

    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val isRu = locale.language.equals("ru", ignoreCase = true)
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val dateFormatters = remember(locale, is24Hour) { buildDateFormatters(locale, is24Hour) }

    val selectedEntries = remember(uiState.currentEntries, uiState.selectedPaths) {
        uiState.currentEntries.filter { it.path in uiState.selectedPaths }
    }
    val isSelectionMode = uiState.selectedPaths.isNotEmpty()
    val activeRoot = remember(
        uiState.storageRoots,
        uiState.activeRootId,
        uiState.currentDirectoryPath
    ) {
        resolveBrowserStorageRoot(
            storageRoots = uiState.storageRoots,
            activeRootId = uiState.activeRootId,
            currentDirectoryPath = uiState.currentDirectoryPath
        )
    }
    val effectiveRootPath = activeRoot?.rootPath?.takeIf { it.isNotBlank() }
        ?: uiState.workspaceRootPath
    val fallbackRootLabel = stringResource(R.string.files_breadcrumb_root)
    val effectiveRootLabel = activeRoot?.label?.takeIf { it.isNotBlank() } ?: fallbackRootLabel
    val canNavigateUp = remember(effectiveRootPath, uiState.currentDirectoryPath) {
        canNavigateUpFrom(effectiveRootPath, uiState.currentDirectoryPath)
    }
    val isAtRoot = !canNavigateUp
    val showingRecentsHub = !uiState.showTrashView &&
        isAtRoot &&
        showRecentsAtRoot &&
        !isSelectionMode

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

    val overlayState = remember { FilesBrowserOverlayState() }
    var pendingTransferEncoded by rememberSaveable { mutableStateOf("") }
    var pendingTransferIsMove by rememberSaveable { mutableStateOf(false) }
    val pendingTransferPaths = remember(pendingTransferEncoded) {
        if (pendingTransferEncoded.isEmpty()) {
            emptyList()
        } else {
            pendingTransferEncoded.split('\u0000').filter { it.isNotEmpty() }
        }
    }

    val openEntryAction: (FileEntry) -> Unit = { entry ->
        val previewKind = if (entry.isDirectory) {
            QuickPreviewKind.UNSUPPORTED
        } else {
            classifyQuickPreviewKind(entry.name, entry.mimeType)
        }
        when {
            entry.isDirectory -> runActionGuarded {
                onShowRecentsChange(false)
                onNavigateTo(entry.path)
            }
            previewKind == QuickPreviewKind.TEXT || previewKind == QuickPreviewKind.IMAGE -> {
                runActionGuarded {
                    haptics.tick()
                    onOpenQuickPreview(entry)
                }
            }
            uiState.openFilesOnlyInArca &&
                !isEncryptedVault(entry.name) &&
                onOpenInArca != null -> {
                runActionGuarded {
                    haptics.tick()
                    onOpenInArca(entry)
                }
            }
            else -> runActionGuarded { overlayState.sheetEntry = entry }
        }
    }

    val startPendingTransfer: (List<String>, Boolean) -> Unit = { paths, isMove ->
        val validPaths = paths.filter { it.isNotEmpty() }
        if (validPaths.isNotEmpty()) {
            pendingTransferEncoded = validPaths.joinToString("\u0000")
            pendingTransferIsMove = isMove
            onClearSelection()
            onShowRecentsChange(false)
            onShowMessage(
                if (isMove) {
                    if (isRu) {
                        "Откройте папку и нажмите «Вставить сюда»"
                    } else {
                        "Open destination folder and tap Paste here"
                    }
                } else {
                    if (isRu) {
                        "Готово к вставке — откройте папку назначения"
                    } else {
                        "Ready to paste — open destination folder"
                    }
                }
            )
        }
    }

    val downloadsAccessHint = stringResource(R.string.files_downloads_all_access_hint)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (uiState.showTrashView) {
            FilesTrashScreen(
                entries = uiState.trashEntries,
                isRu = isRu,
                onRestore = onRestoreTrash,
                onDeletePermanently = onDeleteTrashPermanently,
                onEmptyTrash = onEmptyTrash,
                onBack = onCloseTrash,
                bannerContent = {
                    AnimatedVisibility(visible = uiState.transferTasks.isNotEmpty()) {
                        FilesTransferBanner(
                            tasks = uiState.transferTasks,
                            isRu = isRu,
                            onCancelTask = onCancelTransfer,
                            onDismissTask = onDismissTransfer
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(visible = uiState.transferTasks.isNotEmpty()) {
                    FilesTransferBanner(
                        tasks = uiState.transferTasks,
                        isRu = isRu,
                        onCancelTask = onCancelTransfer,
                        onDismissTask = onDismissTransfer
                    )
                }

                if (isAtRoot && !isSelectionMode) {
                    RootModeSwitchBar(
                        showRecents = showRecentsAtRoot,
                        isRu = isRu,
                        onSelectRecents = {
                            if (!showRecentsAtRoot) {
                                haptics.tick()
                                onShowRecentsChange(true)
                            }
                        },
                        onSelectFolders = {
                            if (showRecentsAtRoot) {
                                haptics.tick()
                                onShowRecentsChange(false)
                            }
                        }
                    )
                    HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)
                }

                if (showingRecentsHub) {
                    FilesRecentsHub(
                        storageAccessStatus = uiState.storageAccessStatus,
                        allFilesOnboardingDismissed = uiState.allFilesOnboardingDismissed,
                        storageRoots = uiState.storageRoots,
                        activeRootId = uiState.activeRootId,
                        recentFiles = uiState.recentFiles,
                        recentFilter = uiState.recentFilter,
                        isRu = isRu,
                        onRequestAllFilesAccess = onRequestAllFilesAccess,
                        onDismissOnboarding = onDismissAllFilesOnboarding,
                        onSelectRoot = { root ->
                            onShowRecentsChange(false)
                            onSelectStorageRoot(root)
                        },
                        onFilterSelect = onSelectRecentFilter,
                        onEntryClick = openEntryAction,
                        onOpenCategory = onOpenCategory,
                        onOpenTrash = onOpenTrash,
                        onOpenVault = onOpenVault,
                        onOpenNetwork = onOpenNetwork,
                        onOpenDownloads = {
                            when {
                                onOpenDownloads != null -> onOpenDownloads()
                                uiState.storageAccessStatus == StorageAccessStatus.SAF_OR_SANDBOX_ONLY -> {
                                    onShowMessage(downloadsAccessHint)
                                }
                                else -> onOpenCategory(RecentMediaFilter.ALL)
                            }
                        },
                        showNetworkCategory = showNetworkCategory,
                        openFilesOnlyInArca = uiState.openFilesOnlyInArca,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    )
                } else {
                    InlineTabsAndBreadcrumbBar(
                        tabs = uiState.tabs,
                        activeTabIndex = uiState.activeTabIndex,
                        rootPath = effectiveRootPath,
                        rootLabel = effectiveRootLabel,
                        currentDirectoryPath = uiState.currentDirectoryPath,
                        canNavigateUp = canNavigateUp,
                        onSwitchTab = { index ->
                            runActionGuarded {
                                haptics.tick()
                                onSwitchTab(index)
                            }
                        },
                        onCloseTab = { index ->
                            runActionGuarded {
                                haptics.tick()
                                onCloseTab(index)
                            }
                        },
                        onNavigateUp = { runActionGuarded { onNavigateUp() } },
                        onNavigateTo = { path -> runActionGuarded { onNavigateTo(path) } },
                        onOpenDrawer = onOpenDrawer,
                        tabCloseTouchTargetSize = TabCloseTouchTargetSize
                    )

                    HorizontalDivider(thickness = HairlineWidth, color = PharosTheme.colors.hairline)

                    AnimatedContent(
                        targetState = isSelectionMode,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "browser_toolbar_mode"
                    ) { selecting ->
                        if (selecting) {
                            SelectionModeTopStrip(
                                isAllSelected = uiState.isAllSelected,
                                isRu = isRu,
                                onToggleSelectAll = {
                                    haptics.tick()
                                    if (uiState.isAllSelected) {
                                        onClearSelection()
                                    } else {
                                        uiState.currentEntries
                                            .filter { it.path !in uiState.selectedPaths }
                                            .forEach { onToggleSelection(it.path) }
                                    }
                                }
                            )
                        } else {
                            BrowserToolbar(
                                useGridView = uiState.useGridView,
                                showHiddenFiles = uiState.showHiddenFiles,
                                sortBy = uiState.sortBy,
                                sortDir = uiState.sortDir,
                                isBusy = uiState.isBusy,
                                isRu = isRu,
                                onToggleGridView = {
                                    haptics.tick()
                                    onToggleGridView()
                                },
                                onSortChange = { by, dir ->
                                    haptics.tick()
                                    onSortChange(by, dir)
                                },
                                onToggleShowHidden = {
                                    haptics.tick()
                                    onToggleShowHidden()
                                },
                                onAddTab = {
                                    runActionGuarded {
                                        haptics.tick()
                                        onAddTab()
                                    }
                                },
                                onRefresh = { runActionGuarded { onRefresh() } }
                            )
                        }
                    }

                    AnimatedVisibility(visible = pendingTransferPaths.isNotEmpty()) {
                        PendingTransferBar(
                            itemCount = pendingTransferPaths.size,
                            isMove = pendingTransferIsMove,
                            isBusy = uiState.isBusy,
                            isRu = isRu,
                            onPasteHere = {
                                val targetDir = uiState.currentDirectoryPath
                                val sources = pendingTransferPaths
                                if (!uiState.isBusy && targetDir.isNotBlank() && sources.isNotEmpty()) {
                                    runActionGuarded {
                                        haptics.confirm()
                                        val moveMode = pendingTransferIsMove
                                        pendingTransferEncoded = ""
                                        if (moveMode) {
                                            onMoveEntries(sources, targetDir)
                                        } else {
                                            onCopyEntries(sources, targetDir)
                                        }
                                    }
                                }
                            },
                            onCancel = {
                                haptics.tick()
                                pendingTransferEncoded = ""
                            }
                        )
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
                                        description = stringResource(R.string.files_empty_description)
                                    )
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
                                                } else {
                                                    openEntryAction(entry)
                                                }
                                            },
                                            onLongClick = {
                                                haptics.tick()
                                                onToggleSelection(entry.path)
                                            },
                                            onMoreClick = { runActionGuarded { overlayState.sheetEntry = entry } }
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
                                                    } else {
                                                        openEntryAction(entry)
                                                    }
                                                },
                                                onLongClick = {
                                                    haptics.tick()
                                                    onToggleSelection(entry.path)
                                                },
                                                onMoreClick = { runActionGuarded { overlayState.sheetEntry = entry } }
                                            )
                                            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    BrowserMultiSelectActionBarHost(
                        isSelectionMode = isSelectionMode,
                        selectedCount = uiState.selectedPaths.size,
                        selectedEntries = selectedEntries,
                        isBusy = uiState.isBusy,
                        isRu = isRu,
                        overlayState = overlayState,
                        runActionGuarded = runActionGuarded,
                        startPendingTransfer = startPendingTransfer,
                        onOpenVault = onOpenVault,
                        onShareEntry = onShareEntry,
                        onShareEntries = onShareEntries,
                        onShowMessage = onShowMessage,
                        onClearSelection = onClearSelection
                    )
                }
            }
        }

        BrowserCreateImportFab(
            visible = !isSelectionMode && !uiState.showTrashView && !showingRecentsHub,
            isBusy = uiState.isBusy,
            isRu = isRu,
            runActionGuarded = runActionGuarded,
            onOpenCreateSheet = { overlayState.showCreateSheet = true },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(PharosSpacing.md)
        )
    }

    uiState.previewEntry?.let { previewTarget ->
        FilesQuickPreviewSheet(
            entry = previewTarget,
            isRu = isRu,
            openFilesOnlyInArca = uiState.openFilesOnlyInArca,
            onOpenInArca = { target ->
                onDismissQuickPreview()
                onOpenInArca?.invoke(target)
            },
            onShare = { target ->
                onDismissQuickPreview()
                onShareEntry(target)
            },
            onDismiss = onDismissQuickPreview
        )
    }

    FilesBrowserOverlays(
        overlayState = overlayState,
        uiState = uiState,
        effectiveRootPath = effectiveRootPath,
        locale = locale,
        isRu = isRu,
        dateFormatters = dateFormatters,
        runActionGuarded = runActionGuarded,
        startPendingTransfer = startPendingTransfer,
        onShowRecentsChange = onShowRecentsChange,
        onNavigateTo = onNavigateTo,
        onCreateFolder = onCreateFolder,
        onRenameEntry = onRenameEntry,
        onDeleteEntries = onDeleteEntries,
        onMoveToTrash = onMoveToTrash,
        onShareEntry = onShareEntry,
        onImportFile = onImportFile,
        onCreateArchive = onCreateArchive,
        onExtractArchive = onExtractArchive,
        onComputeChecksums = onComputeChecksums,
        onShowMessage = onShowMessage,
        onUploadToRemote = onUploadToRemote,
        onOpenInPharosApp = onOpenInPharosApp,
        onOpenInArca = onOpenInArca
    )
}
