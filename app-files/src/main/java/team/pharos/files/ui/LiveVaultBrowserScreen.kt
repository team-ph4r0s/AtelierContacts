package team.pharos.files.ui

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import team.pharos.common.SafFileHelper
import team.pharos.crypto.VaultCipherSuite
import team.pharos.crypto.VaultNodeEntry
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.vault.RegisteredVaultInfo

private val VaultHairlineWidth = 0.5.dp
private val VaultSelectedBorderWidth = 1.dp
private val VaultIconPlateSize = 40.dp
private val VaultEntryIconSize = 20.dp
private val VaultActionIconSize = 18.dp
private val VaultTinyIconSize = 14.dp
private val VaultListBottomPadding = 88.dp
private val VaultLockPillVisualHeight = 36.dp
private const val VAULT_SOFT_TINT_ALPHA = 0.12f
private const val VAULT_DISABLED_ALPHA = 0.55f
private const val VAULT_LARGE_FONT_SCALE = 1.3f
private const val VAULT_ACTION_DEBOUNCE_MS = 350L
private const val VAULT_EMPTY_GRACE_MS = 220L
private const val VAULT_MODE_FADE_IN_MS = 180
private const val VAULT_MODE_FADE_OUT_MS = 120
private const val VAULT_MAX_NODE_NAME_UTF8_BYTES = 255
private const val VAULT_FORMATTER_CACHE_LIMIT = 16
private const val VAULT_TIME_24H = "HH:mm"
private const val VAULT_TIME_12H = "h:mm a"
private const val VAULT_SHORT_DATE = "d MMM"
private const val VAULT_FULL_DATE = "d MMM yyyy"

private val VAULT_AUTO_LOCK_OPTIONS = listOf(1, 5, 15, 30, 0)
private val VAULT_ARCHIVE_EXTENSIONS = setOf("zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz")
private val VAULT_IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "heic", "heif")
private val VAULT_AUDIO_EXTENSIONS = setOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus", "wma")
private val VAULT_VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp")
private val VAULT_CODE_EXTENSIONS = setOf(
    "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "json", "xml",
    "yaml", "yml", "html", "css", "sql", "sh", "toml", "ini", "c", "cpp", "h", "rs", "go"
)
private val VAULT_TEXT_EXTENSIONS = setOf("txt", "md", "csv", "log", "properties", "conf", "cfg", "rtf")

private enum class VaultBrowserContentMode { WAITING, EMPTY, LIST }

private data class VaultNodeVisual(
    val icon: ImageVector,
    val tint: Color,
    val plateColor: Color
)

private data class VaultDateCacheKey(
    val localeTag: String,
    val is24Hour: Boolean
)

private data class VaultCachedDateFormatters(
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

private data class VaultDateFormatters(
    val zone: ZoneId,
    val today: LocalDate,
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

private val vaultDateFormatterCache = ConcurrentHashMap<VaultDateCacheKey, VaultCachedDateFormatters>()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveVaultBrowserScreen(
    vault: RegisteredVaultInfo,
    breadcrumbs: List<Pair<String, String>>,
    entries: List<VaultNodeEntry>,
    isBusy: Boolean,
    isRu: Boolean,
    biometricAvailable: Boolean,
    onNavigateBack: () -> Unit,
    onNavigateBreadcrumb: (dirId: String) -> Unit,
    onOpenFolder: (VaultNodeEntry) -> Unit,
    onOpenFile: (VaultNodeEntry) -> Unit,
    onOpenInArca: (VaultNodeEntry) -> Unit,
    onCreateFolder: (name: String) -> Unit,
    onImportFiles: () -> Unit,
    onRenameNode: (VaultNodeEntry, String) -> Unit,
    onDeleteNode: (VaultNodeEntry) -> Unit,
    onExportDecrypted: (VaultNodeEntry) -> Unit,
    onLockVault: () -> Unit,
    onUpdateVaultSettings: (
        exposeInDocumentsProvider: Boolean?,
        autoLockMinutes: Int?,
        biometricEnabled: Boolean?
    ) -> Unit,
    onChangePassword: (newPassword: CharArray) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val haptics = rememberPharosHaptics()
    val runActionGuarded = rememberVaultBrowserActionGuard()
    val dismissKeyboardConnection = rememberVaultBrowserKeyboardDismissConnection()

    val effectiveLocale = remember(configuration, isRu) {
        val systemLocale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
        when {
            isRu -> Locale.forLanguageTag("ru")
            systemLocale.language.equals("ru", ignoreCase = true) -> Locale.ENGLISH
            else -> systemLocale
        }
    }
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }
    val dateFormatters = remember(effectiveLocale, is24Hour) {
        buildVaultDateFormatters(effectiveLocale, is24Hour)
    }

    val effectiveBreadcrumbs = remember(breadcrumbs, vault.displayName) {
        if (breadcrumbs.isEmpty()) listOf("" to vault.displayName) else breadcrumbs
    }
    val currentDirId = effectiveBreadcrumbs.last().first

    val listState = rememberLazyListState()
    var expandedMenuNodeId by remember { mutableStateOf<String?>(null) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<VaultNodeEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<VaultNodeEntry?>(null) }
    var exportTarget by remember { mutableStateOf<VaultNodeEntry?>(null) }

    val dismissAllLocalOverlays: () -> Unit = {
        expandedMenuNodeId = null
        showCreateSheet = false
        showSettingsSheet = false
        showNewFolderDialog = false
        showChangePasswordDialog = false
        renameTarget = null
        deleteTarget = null
        exportTarget = null
    }

    LaunchedEffect(vault.vaultId) {
        dismissAllLocalOverlays()
    }

    LaunchedEffect(currentDirId) {
        expandedMenuNodeId = null
        listState.scrollToItem(0)
    }

    var showEmptyState by remember(currentDirId) { mutableStateOf(false) }
    LaunchedEffect(currentDirId, entries.isEmpty(), isBusy) {
        if (entries.isNotEmpty() || isBusy) {
            showEmptyState = false
        } else {
            delay(VAULT_EMPTY_GRACE_MS)
            showEmptyState = true
        }
    }

    val contentMode = when {
        entries.isEmpty() && (isBusy || !showEmptyState) -> VaultBrowserContentMode.WAITING
        entries.isEmpty() -> VaultBrowserContentMode.EMPTY
        else -> VaultBrowserContentMode.LIST
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            VaultBrowserHeaderRow(
                vaultName = vault.displayName,
                isRu = isRu,
                onBack = {
                    runActionGuarded {
                        haptics.tick()
                        onNavigateBack()
                    }
                },
                onLock = {
                    runActionGuarded {
                        dismissAllLocalOverlays()
                        haptics.confirm()
                        onLockVault()
                    }
                },
                onOpenSettings = {
                    runActionGuarded {
                        haptics.tick()
                        showSettingsSheet = true
                    }
                }
            )

            HorizontalDivider(thickness = VaultHairlineWidth, color = PharosTheme.colors.hairline)

            VaultBreadcrumbRow(
                breadcrumbs = effectiveBreadcrumbs,
                enabled = !isBusy,
                onSelectBreadcrumb = { dirId ->
                    runActionGuarded {
                        haptics.tick()
                        onNavigateBreadcrumb(dirId)
                    }
                }
            )

            AnimatedVisibility(visible = isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = PharosTheme.colors.surfaceSubtle
                )
            }
            if (!isBusy) {
                HorizontalDivider(thickness = VaultHairlineWidth, color = PharosTheme.colors.hairline)
            }

            AnimatedContent(
                targetState = contentMode,
                transitionSpec = {
                    fadeIn(animationSpec = tween(durationMillis = VAULT_MODE_FADE_IN_MS))
                        .togetherWith(fadeOut(animationSpec = tween(durationMillis = VAULT_MODE_FADE_OUT_MS)))
                },
                label = "vault_browser_content",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { mode ->
                when (mode) {
                    VaultBrowserContentMode.WAITING -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }

                    VaultBrowserContentMode.EMPTY -> {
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
                                title = stringResource(R.string.files_dirvault_browser_empty_title),
                                description = stringResource(R.string.files_dirvault_browser_empty_desc),
                                actionLabel = stringResource(R.string.files_dirvault_add_sheet_title),
                                onAction = {
                                    if (!isBusy) {
                                        runActionGuarded {
                                            haptics.tick()
                                            showCreateSheet = true
                                        }
                                    }
                                }
                            )
                        }
                    }

                    VaultBrowserContentMode.LIST -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(bottom = VaultListBottomPadding),
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(dismissKeyboardConnection)
                        ) {
                            items(
                                items = entries,
                                key = { it.nodeId },
                                contentType = { node ->
                                    if (node.isDirectory) "vault_dir_row" else "vault_file_row"
                                }
                            ) { entry ->
                                Column(modifier = Modifier.animateItem()) {
                                    VaultNodeRow(
                                        entry = entry,
                                        locale = effectiveLocale,
                                        isRu = isRu,
                                        isBusy = isBusy,
                                        dateFormatters = dateFormatters,
                                        menuExpanded = expandedMenuNodeId == entry.nodeId,
                                        onToggleMenu = { expanded ->
                                            expandedMenuNodeId = if (expanded) entry.nodeId else null
                                        },
                                        onClick = {
                                            if (!isBusy) {
                                                runActionGuarded {
                                                    haptics.tick()
                                                    if (entry.isDirectory) {
                                                        onOpenFolder(entry)
                                                    } else {
                                                        onOpenFile(entry)
                                                    }
                                                }
                                            }
                                        },
                                        onOpenInArca = {
                                            expandedMenuNodeId = null
                                            if (!isBusy) {
                                                runActionGuarded {
                                                    haptics.tick()
                                                    onOpenInArca(entry)
                                                }
                                            }
                                        },
                                        onRequestExportDecrypted = {
                                            expandedMenuNodeId = null
                                            if (!isBusy) {
                                                runActionGuarded {
                                                    haptics.tick()
                                                    exportTarget = entry
                                                }
                                            }
                                        },
                                        onRequestRename = {
                                            expandedMenuNodeId = null
                                            if (!isBusy) {
                                                runActionGuarded {
                                                    haptics.tick()
                                                    renameTarget = entry
                                                }
                                            }
                                        },
                                        onRequestDelete = {
                                            expandedMenuNodeId = null
                                            if (!isBusy) {
                                                runActionGuarded {
                                                    haptics.tick()
                                                    deleteTarget = entry
                                                }
                                            }
                                        }
                                    )
                                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = entries.isNotEmpty(),
            enter = fadeIn() + scaleIn(initialScale = 0.88f),
            exit = fadeOut() + scaleOut(targetScale = 0.88f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(PharosSpacing.md)
        ) {
            FloatingActionButton(
                onClick = {
                    if (!isBusy) {
                        runActionGuarded {
                            haptics.tick()
                            showCreateSheet = true
                        }
                    }
                },
                shape = RoundedCornerShape(PharosCornerRadius.surface),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 2.dp,
                    pressedElevation = 4.dp
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.files_dirvault_add_sheet_title)
                )
            }
        }
    }

    if (showCreateSheet) {
        val createSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = createSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            VaultCreateSheetContent(
                onNewFolder = {
                    showCreateSheet = false
                    haptics.tick()
                    showNewFolderDialog = true
                },
                onAddFiles = {
                    showCreateSheet = false
                    haptics.tick()
                    onImportFiles()
                }
            )
        }
    }

    if (showSettingsSheet) {
        val settingsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = settingsSheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            VaultSettingsSheetContent(
                vault = vault,
                isBusy = isBusy,
                isRu = isRu,
                biometricAvailable = biometricAvailable,
                onSelectAutoLockMinutes = { minutes ->
                    if (!isBusy && minutes != vault.autoLockMinutes) {
                        haptics.tick()
                        onUpdateVaultSettings(null, minutes, null)
                    }
                },
                onToggleBiometric = { enabled ->
                    if (!isBusy && biometricAvailable) {
                        haptics.tick()
                        onUpdateVaultSettings(null, null, enabled)
                    }
                },
                onToggleDocumentsProvider = { enabled ->
                    if (!isBusy) {
                        haptics.tick()
                        onUpdateVaultSettings(enabled, null, null)
                    }
                },
                onRequestChangePassword = {
                    showSettingsSheet = false
                    haptics.tick()
                    showChangePasswordDialog = true
                }
            )
        }
    }

    if (showNewFolderDialog) {
        val existingNames = remember(entries) {
            entries.mapTo(HashSet(entries.size)) { it.name }
        }
        VaultNodeNameDialog(
            title = stringResource(R.string.files_dirvault_action_new_folder),
            fieldLabel = vaultText(isRu, "Название папки", "Folder name"),
            confirmLabel = vaultText(isRu, "Создать", "Create"),
            initialValue = "",
            existingNames = existingNames,
            disallowUnchanged = false,
            isBusy = isBusy,
            isRu = isRu,
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                haptics.confirm()
                onCreateFolder(name)
            }
        )
    }

    renameTarget?.let { target ->
        val siblingNames = remember(entries, target.nodeId) {
            entries.asSequence()
                .filter { it.nodeId != target.nodeId }
                .mapTo(HashSet()) { it.name }
        }
        VaultNodeNameDialog(
            title = stringResource(R.string.files_dirvault_action_rename),
            fieldLabel = vaultText(isRu, "Новое имя", "New name"),
            confirmLabel = vaultText(isRu, "Сохранить", "Save"),
            initialValue = target.name,
            existingNames = siblingNames,
            disallowUnchanged = true,
            isBusy = isBusy,
            isRu = isRu,
            onDismiss = { renameTarget = null },
            onConfirm = { nextName ->
                renameTarget = null
                haptics.confirm()
                onRenameNode(target, nextName)
            }
        )
    }

    deleteTarget?.let { target ->
        VaultDeleteNodeDialog(
            entry = target,
            isBusy = isBusy,
            isRu = isRu,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                haptics.warning()
                onDeleteNode(target)
            }
        )
    }

    exportTarget?.let { target ->
        VaultExportDecryptedDialog(
            entry = target,
            isBusy = isBusy,
            isRu = isRu,
            onDismiss = { exportTarget = null },
            onConfirm = {
                exportTarget = null
                haptics.confirm()
                onExportDecrypted(target)
            }
        )
    }

    if (showChangePasswordDialog) {
        VaultChangePasswordDialog(
            isBusy = isBusy,
            isRu = isRu,
            onValidationError = { haptics.warning() },
            onToggleVisibilityHaptic = { haptics.tick() },
            onDismiss = { showChangePasswordDialog = false },
            onConfirm = { newPassword ->
                showChangePasswordDialog = false
                haptics.confirm()
                onChangePassword(newPassword)
            }
        )
    }
}

@Composable
private fun VaultBrowserHeaderRow(
    vaultName: String,
    isRu: Boolean,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val isLargeFont = LocalDensity.current.fontScale >= VAULT_LARGE_FONT_SCALE
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val useCompactLockButton = isLargeFont ||
        screenWidthDp < 360 ||
        (isRu && screenWidthDp < 390)
    val lockLabel = stringResource(R.string.files_dirvault_action_lock)
    val settingsCd = stringResource(R.string.files_dirvault_settings_cd)
    val backCd = vaultText(isRu, "Назад", "Back")
    val pillBorder = if (!PharosTheme.colors.isDark) {
        BorderStroke(VaultHairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(horizontal = PharosSpacing.xxs, vertical = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = backCd,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        Text(
            text = vaultName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PharosSpacing.xxs)
                .semantics { heading() }
        )

        if (useCompactLockButton) {
            IconButton(
                onClick = onLock,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = lockLabel,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .heightIn(min = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .clickable(role = Role.Button, onClick = onLock)
                    .padding(horizontal = PharosSpacing.xxs),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(PharosCornerRadius.pill),
                    color = PharosTheme.colors.surfaceSubtle,
                    border = pillBorder,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    modifier = Modifier.heightIn(min = VaultLockPillVisualHeight)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = PharosTheme.colors.accentInk,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = lockLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = settingsCd,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(VaultEntryIconSize)
            )
        }
    }
}

@Composable
private fun VaultBreadcrumbRow(
    breadcrumbs: List<Pair<String, String>>,
    enabled: Boolean,
    onSelectBreadcrumb: (dirId: String) -> Unit
) {
    val rowState = rememberLazyListState()
    LaunchedEffect(breadcrumbs.size, breadcrumbs.lastOrNull()?.first) {
        if (breadcrumbs.isNotEmpty()) {
            rowState.animateScrollToItem(breadcrumbs.lastIndex)
        }
    }

    LazyRow(
        state = rowState,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(horizontal = PharosSpacing.sm),
        modifier = Modifier.fillMaxWidth()
    ) {
        itemsIndexed(
            items = breadcrumbs,
            key = { index, (dirId, _) -> "vault_bc_${index}_$dirId" },
            contentType = { _, _ -> "vault_breadcrumb" }
        ) { index, (dirId, label) ->
            val isLast = index == breadcrumbs.lastIndex
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.animateItem()
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 44.dp, minHeight = PharosSpacing.minTouchTarget)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .clickable(
                            enabled = enabled && !isLast,
                            role = Role.Button,
                            onClick = { onSelectBreadcrumb(dirId) }
                        )
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isLast) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (!isLast) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(VaultTinyIconSize)
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultNodeRow(
    entry: VaultNodeEntry,
    locale: Locale,
    isRu: Boolean,
    isBusy: Boolean,
    dateFormatters: VaultDateFormatters,
    menuExpanded: Boolean,
    onToggleMenu: (Boolean) -> Unit,
    onClick: () -> Unit,
    onOpenInArca: () -> Unit,
    onRequestExportDecrypted: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val visual = resolveVaultNodeVisual(entry)
    val metaText = remember(entry.isDirectory, entry.sizeBytes, entry.lastModifiedMillis, locale, isRu, dateFormatters) {
        formatVaultNodeMeta(entry, locale, isRu, dateFormatters)
    }
    val moreCd = vaultText(isRu, "Действия для ${entry.name}", "Actions for ${entry.name}")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isBusy, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(VaultIconPlateSize)
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .background(visual.plateColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = visual.icon,
                contentDescription = null,
                tint = visual.tint,
                modifier = Modifier.size(VaultEntryIconSize)
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.sm))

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
                text = metaText,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { onToggleMenu(true) },
                enabled = !isBusy,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = moreCd,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { onToggleMenu(false) }
            ) {
                if (!entry.isDirectory) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = vaultText(isRu, "Открыть в Arca", "Open in Arca"),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(VaultActionIconSize)
                            )
                        },
                        onClick = onOpenInArca
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.files_dirvault_action_export_decrypted),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(VaultActionIconSize)
                            )
                        },
                        onClick = onRequestExportDecrypted
                    )
                    HorizontalDivider(
                        thickness = VaultHairlineWidth,
                        color = PharosTheme.colors.hairline,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.files_dirvault_action_rename),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(VaultActionIconSize)
                        )
                    },
                    onClick = onRequestRename
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.files_dirvault_action_delete),
                            color = PharosTheme.colors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = PharosTheme.colors.danger,
                            modifier = Modifier.size(VaultActionIconSize)
                        )
                    },
                    onClick = onRequestDelete
                )
            }
        }
    }
}

@Composable
private fun VaultCreateSheetContent(
    onNewFolder: () -> Unit,
    onAddFiles: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = PharosSpacing.xl)
    ) {
        Text(
            text = stringResource(R.string.files_dirvault_add_sheet_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs)
                .semantics { heading() }
        )
        PharosListRow(
            title = stringResource(R.string.files_dirvault_action_new_folder),
            leading = {
                Icon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            },
            onClick = onNewFolder
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = stringResource(R.string.files_dirvault_action_add_files),
            leading = {
                Icon(
                    imageVector = Icons.Outlined.UploadFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            },
            onClick = onAddFiles
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultSettingsSheetContent(
    vault: RegisteredVaultInfo,
    isBusy: Boolean,
    isRu: Boolean,
    biometricAvailable: Boolean,
    onSelectAutoLockMinutes: (Int) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onToggleDocumentsProvider: (Boolean) -> Unit,
    onRequestChangePassword: () -> Unit
) {
    val cipherLabel = vaultCipherTitle(vault.cipherSuite)
    val biometricEnabled = biometricAvailable && !isBusy

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(bottom = PharosSpacing.xl)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.files_dirvault_settings_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            Text(
                text = "${vault.displayName} · $cipherLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.sm))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.files_dirvault_autolock_label),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                VAULT_AUTO_LOCK_OPTIONS.forEach { minutes ->
                    val isSelected = vault.autoLockMinutes == minutes
                    val chipLabel = autoLockOptionLabel(minutes)
                    val containerColor = if (isSelected) {
                        PharosTheme.colors.accentSoft
                    } else {
                        PharosTheme.colors.surfaceSubtle
                    }
                    val contentColor = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val border = if (isSelected) {
                        BorderStroke(VaultSelectedBorderWidth, PharosTheme.colors.accentInk)
                    } else if (!PharosTheme.colors.isDark) {
                        BorderStroke(VaultHairlineWidth, PharosTheme.colors.hairline)
                    } else {
                        null
                    }

                    Surface(
                        shape = RoundedCornerShape(PharosCornerRadius.chip),
                        color = containerColor,
                        border = border,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .selectable(
                                selected = isSelected,
                                enabled = !isBusy,
                                role = Role.RadioButton,
                                onClick = { onSelectAutoLockMinutes(minutes) }
                            )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = chipLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = contentColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(PharosSpacing.md))
        HorizontalDivider(thickness = VaultHairlineWidth, color = PharosTheme.colors.hairline)

        PharosListRow(
            title = stringResource(R.string.files_dirvault_biometric_toggle_title),
            subtitle = stringResource(
                if (biometricAvailable) {
                    R.string.files_dirvault_biometric_toggle_desc
                } else {
                    R.string.files_dirvault_biometric_unavailable_desc
                }
            ),
            subtitleMaxLines = 4,
            leading = {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    tint = if (biometricAvailable) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            },
            trailing = {
                Switch(
                    checked = biometricAvailable && vault.biometricEnabled,
                    onCheckedChange = onToggleBiometric,
                    enabled = biometricEnabled
                )
            },
            onClick = if (biometricEnabled) {
                { onToggleBiometric(!vault.biometricEnabled) }
            } else {
                null
            },
            modifier = Modifier.alpha(if (biometricAvailable) 1f else VAULT_DISABLED_ALPHA)
        )

        PharosInsetDivider(startIndent = PharosSpacing.md)

        PharosListRow(
            title = stringResource(R.string.files_dirvault_mount_toggle_title),
            subtitle = stringResource(R.string.files_dirvault_mount_toggle_desc),
            subtitleMaxLines = 4,
            leading = {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            },
            trailing = {
                Switch(
                    checked = vault.exposeInDocumentsProvider,
                    onCheckedChange = onToggleDocumentsProvider,
                    enabled = !isBusy
                )
            },
            onClick = if (!isBusy) {
                { onToggleDocumentsProvider(!vault.exposeInDocumentsProvider) }
            } else {
                null
            }
        )

        HorizontalDivider(thickness = VaultHairlineWidth, color = PharosTheme.colors.hairline)

        PharosListRow(
            title = stringResource(R.string.files_dirvault_change_password_action),
            subtitle = vaultText(
                isRu,
                "Обновить пароль доступа к сейфу без перешифрования файлов",
                "Update the vault password without re-encrypting files"
            ),
            subtitleMaxLines = 4,
            leading = {
                Icon(
                    imageVector = Icons.Rounded.EnhancedEncryption,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            },
            trailing = {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(VaultEntryIconSize)
                )
            },
            onClick = if (!isBusy) onRequestChangePassword else null
        )
    }
}

@Composable
private fun VaultNodeNameDialog(
    title: String,
    fieldLabel: String,
    confirmLabel: String,
    initialValue: String,
    existingNames: Set<String>,
    disallowUnchanged: Boolean,
    isBusy: Boolean,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    var submitted by remember(initialValue) { mutableStateOf(false) }

    val trimmed = value.trim()
    val errorMessage = remember(value, trimmed, existingNames, isRu) {
        validateVaultNodeNameInput(value, trimmed, existingNames, isRu)
    }
    val displayedError = if (value.isNotEmpty()) errorMessage else null
    val showError = displayedError != null
    val canConfirm = !isBusy && !submitted && trimmed.isNotEmpty() && errorMessage == null &&
        (!disallowUnchanged || trimmed != initialValue)

    val submitIfValid = {
        if (canConfirm) {
            submitted = true
            onConfirm(trimmed)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy && !submitted) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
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
                    supportingText = displayedError?.let { msg ->
                        {
                            Text(
                                text = msg,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submitIfValid() }),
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
                    text = vaultText(isRu, "Отмена", "Cancel"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = submitIfValid,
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
private fun VaultDeleteNodeDialog(
    entry: VaultNodeEntry,
    isBusy: Boolean,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var submitted by remember(entry.nodeId) { mutableStateOf(false) }
    val bodyText = if (entry.isDirectory) {
        vaultText(
            isRu,
            "Папка и все файлы внутри неё будут безвозвратно удалены из сейфа.",
            "This folder and all files inside it will be permanently deleted from the vault."
        )
    } else {
        stringResource(R.string.files_dirvault_delete_node_body)
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy && !submitted) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.files_dirvault_delete_node_title, entry.name),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    text = vaultText(isRu, "Отмена", "Cancel"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    text = stringResource(R.string.files_dirvault_action_delete),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun VaultExportDecryptedDialog(
    entry: VaultNodeEntry,
    isBusy: Boolean,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var submitted by remember(entry.nodeId) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isBusy && !submitted) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = PharosTheme.colors.warning
            )
        },
        title = {
            Text(
                text = stringResource(R.string.files_dirvault_export_warning_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.files_dirvault_export_warning_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = vaultText(
                        isRu,
                        "Любое приложение с доступом к выбранной папке сможет прочитать эту копию. Оригинал внутри сейфа останется зашифрованным.",
                        "Any app with access to the chosen folder can read the exported copy. The original inside the vault stays encrypted."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    text = vaultText(isRu, "Отмена", "Cancel"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                colors = ButtonDefaults.textButtonColors(contentColor = PharosTheme.colors.warning),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dirvault_export_confirm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun VaultChangePasswordDialog(
    isBusy: Boolean,
    isRu: Boolean,
    onValidationError: () -> Unit,
    onToggleVisibilityHaptic: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val newPasswordState = remember { mutableStateOf(CharArray(0)) }
    val confirmPasswordState = remember { mutableStateOf(CharArray(0)) }
    var passwordVisible by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val emptyError = stringResource(R.string.files_dirvault_error_password_empty)
    val shortError = stringResource(
        R.string.files_dirvault_error_password_short,
        ArchiveEngine.MIN_PASSPHRASE_LENGTH
    )
    val mismatchError = stringResource(R.string.files_dirvault_error_password_mismatch)
    val minHint = vaultText(
        isRu,
        "Минимум ${ArchiveEngine.MIN_PASSPHRASE_LENGTH} символов",
        "At least ${ArchiveEngine.MIN_PASSPHRASE_LENGTH} characters"
    )

    val clearSecrets: () -> Unit = {
        newPasswordState.value.fill('\u0000')
        confirmPasswordState.value.fill('\u0000')
        newPasswordState.value = CharArray(0)
        confirmPasswordState.value = CharArray(0)
        passwordVisible = false
        errorText = null
    }

    val dismissSafely: () -> Unit = {
        if (!isBusy && !submitted) {
            clearSecrets()
            onDismiss()
        }
    }

    DisposableEffect(newPasswordState, confirmPasswordState) {
        onDispose {
            newPasswordState.value.fill('\u0000')
            confirmPasswordState.value.fill('\u0000')
            newPasswordState.value = CharArray(0)
            confirmPasswordState.value = CharArray(0)
        }
    }

    val submitIfValid = {
        if (!isBusy && !submitted) {
            val newChars = newPasswordState.value
            val confirmChars = confirmPasswordState.value
            val validation = when {
                newChars.isEmpty() -> emptyError
                newChars.size < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                !newChars.contentEquals(confirmChars) -> mismatchError
                else -> null
            }
            if (validation != null) {
                errorText = validation
                onValidationError()
            } else {
                submitted = true
                val secretCopy = newChars.copyOf()
                clearSecrets()
                onConfirm(secretCopy)
            }
        }
    }

    AlertDialog(
        onDismissRequest = dismissSafely,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.files_dirvault_change_password_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                VaultPasswordOutlinedField(
                    value = String(newPasswordState.value),
                    onValueChange = { next ->
                        newPasswordState.value.fill('\u0000')
                        newPasswordState.value = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_dirvault_change_password_new_label),
                    visible = passwordVisible,
                    isRu = isRu,
                    enabled = !isBusy && !submitted,
                    isError = errorText == emptyError || errorText == shortError,
                    supportingText = if (errorText == emptyError || errorText == shortError) {
                        errorText
                    } else {
                        minHint
                    },
                    imeAction = ImeAction.Next,
                    onToggleVisibility = {
                        onToggleVisibilityHaptic()
                        passwordVisible = !passwordVisible
                    }
                )
                VaultPasswordOutlinedField(
                    value = String(confirmPasswordState.value),
                    onValueChange = { next ->
                        confirmPasswordState.value.fill('\u0000')
                        confirmPasswordState.value = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_dirvault_change_password_confirm_label),
                    visible = passwordVisible,
                    isRu = isRu,
                    enabled = !isBusy && !submitted,
                    isError = errorText == mismatchError,
                    supportingText = if (errorText == mismatchError) errorText else null,
                    imeAction = ImeAction.Done,
                    onDone = submitIfValid
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = dismissSafely,
                enabled = !isBusy && !submitted,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = vaultText(isRu, "Отмена", "Cancel"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = submitIfValid,
                enabled = !isBusy && !submitted,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dirvault_change_password_save),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun VaultPasswordOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    isRu: Boolean,
    enabled: Boolean,
    isError: Boolean,
    supportingText: String?,
    imeAction: ImeAction,
    onToggleVisibility: (() -> Unit)? = null,
    onDone: (() -> Unit)? = null
) {
    val toggleCd = if (visible) {
        vaultText(isRu, "Скрыть пароль", "Hide password")
    } else {
        vaultText(isRu, "Показать пароль", "Show password")
    }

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
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = imeAction
        ),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        trailingIcon = onToggleVisibility?.let { toggle ->
            {
                IconButton(
                    onClick = toggle,
                    enabled = enabled,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = toggleCd,
                        modifier = Modifier.size(VaultEntryIconSize)
                    )
                }
            }
        },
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
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun vaultCipherTitle(cipherSuite: VaultCipherSuite): String = when (cipherSuite) {
    VaultCipherSuite.AES_256_GCM -> stringResource(R.string.files_dirvault_cipher_aes_title)
    VaultCipherSuite.KUZNYECHIK_256 -> stringResource(R.string.files_dirvault_cipher_kuznyechik_title)
    VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> stringResource(R.string.files_dirvault_cipher_cascade_title)
}

@Composable
private fun autoLockOptionLabel(minutes: Int): String = when (minutes) {
    1 -> stringResource(R.string.files_dirvault_autolock_1m)
    5 -> stringResource(R.string.files_dirvault_autolock_5m)
    15 -> stringResource(R.string.files_dirvault_autolock_15m)
    30 -> stringResource(R.string.files_dirvault_autolock_30m)
    else -> stringResource(R.string.files_dirvault_autolock_manual)
}

@Composable
private fun resolveVaultNodeVisual(entry: VaultNodeEntry): VaultNodeVisual {
    val colors = PharosTheme.colors
    if (entry.isDirectory) {
        return VaultNodeVisual(
            icon = Icons.Rounded.Folder,
            tint = colors.accentInk,
            plateColor = colors.accentSoft
        )
    }
    return when (vaultExtensionOf(entry.name)) {
        "phvault" -> VaultNodeVisual(
            icon = Icons.Rounded.Lock,
            tint = colors.warning,
            plateColor = colors.warning.copy(alpha = VAULT_SOFT_TINT_ALPHA)
        )
        in VAULT_ARCHIVE_EXTENSIONS -> VaultNodeVisual(
            icon = Icons.Rounded.FolderZip,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        in VAULT_IMAGE_EXTENSIONS -> VaultNodeVisual(
            icon = Icons.Rounded.Image,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        in VAULT_AUDIO_EXTENSIONS -> VaultNodeVisual(
            icon = Icons.Rounded.AudioFile,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        in VAULT_VIDEO_EXTENSIONS -> VaultNodeVisual(
            icon = Icons.Rounded.VideoFile,
            tint = colors.accentInk,
            plateColor = colors.surfaceSubtle
        )
        "pdf" -> VaultNodeVisual(
            icon = Icons.Rounded.PictureAsPdf,
            tint = colors.danger,
            plateColor = colors.danger.copy(alpha = VAULT_SOFT_TINT_ALPHA)
        )
        in VAULT_CODE_EXTENSIONS -> VaultNodeVisual(
            icon = Icons.Rounded.Code,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            plateColor = colors.surfaceSubtle
        )
        in VAULT_TEXT_EXTENSIONS -> VaultNodeVisual(
            icon = Icons.Rounded.Description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            plateColor = colors.surfaceSubtle
        )
        else -> VaultNodeVisual(
            icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            plateColor = colors.surfaceSubtle
        )
    }
}

private fun formatVaultNodeMeta(
    entry: VaultNodeEntry,
    locale: Locale,
    isRu: Boolean,
    formatters: VaultDateFormatters
): String {
    val primary = if (entry.isDirectory) {
        vaultText(isRu, "Папка", "Folder")
    } else {
        SafFileHelper.formatFileSize(entry.sizeBytes.coerceAtLeast(0L), locale)
    }
    val dateLabel = formatVaultCompactDate(entry.lastModifiedMillis, formatters)
    return if (dateLabel != null) "$primary · $dateLabel" else primary
}

private fun validateVaultNodeNameInput(
    raw: String,
    trimmed: String,
    existingNames: Set<String>,
    isRu: Boolean
): String? {
    if (trimmed.isEmpty()) {
        return vaultText(isRu, "Введите название", "Enter a name")
    }
    if (trimmed == "." || trimmed == "..") {
        return vaultText(isRu, "Недопустимое название", "Invalid name")
    }
    val hasForbiddenChar = raw.any { ch ->
        ch == '/' || ch == '\\' || ch == '\u0000' || ch.code < 0x20 || ch.code == 0x7F
    }
    if (hasForbiddenChar) {
        return vaultText(isRu, "Не используйте символы / и \\", "Do not use / or \\")
    }
    if (trimmed.toByteArray(StandardCharsets.UTF_8).size > VAULT_MAX_NODE_NAME_UTF8_BYTES) {
        return vaultText(isRu, "Слишком длинное название", "Name is too long")
    }
    if (trimmed in existingNames) {
        return vaultText(
            isRu,
            "Элемент с таким именем уже существует",
            "An item with this name already exists"
        )
    }
    return null
}

private fun buildVaultDateFormatters(locale: Locale, is24Hour: Boolean): VaultDateFormatters {
    val zone = ZoneId.systemDefault()
    val key = VaultDateCacheKey(localeTag = locale.toLanguageTag(), is24Hour = is24Hour)
    val cached = vaultDateFormatterCache[key] ?: run {
        val created = VaultCachedDateFormatters(
            timeFormatter = DateTimeFormatter.ofPattern(
                if (is24Hour) VAULT_TIME_24H else VAULT_TIME_12H,
                locale
            ),
            sameYearFormatter = DateTimeFormatter.ofPattern(VAULT_SHORT_DATE, locale),
            otherYearFormatter = DateTimeFormatter.ofPattern(VAULT_FULL_DATE, locale)
        )
        if (vaultDateFormatterCache.size >= VAULT_FORMATTER_CACHE_LIMIT) {
            vaultDateFormatterCache.clear()
        }
        vaultDateFormatterCache.putIfAbsent(key, created) ?: created
    }
    return VaultDateFormatters(
        zone = zone,
        today = LocalDate.now(zone),
        timeFormatter = cached.timeFormatter,
        sameYearFormatter = cached.sameYearFormatter,
        otherYearFormatter = cached.otherYearFormatter
    )
}

private fun formatVaultCompactDate(epochMillis: Long, formatters: VaultDateFormatters): String? {
    if (epochMillis <= 0L) return null
    val dateTime = Instant.ofEpochMilli(epochMillis).atZone(formatters.zone)
    val date = dateTime.toLocalDate()
    return when {
        date == formatters.today -> formatters.timeFormatter.format(dateTime)
        date.year == formatters.today.year -> formatters.sameYearFormatter.format(dateTime)
        else -> formatters.otherYearFormatter.format(dateTime)
    }
}

private fun vaultExtensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || dot == name.lastIndex) return ""
    return name.substring(dot + 1).lowercase(Locale.ROOT)
}

private fun vaultText(isRu: Boolean, ru: String, en: String): String = if (isRu) ru else en

@Composable
private fun rememberVaultBrowserActionGuard(
    cooldownMs: Long = VAULT_ACTION_DEBOUNCE_MS
): (action: () -> Unit) -> Unit {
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
private fun rememberVaultBrowserKeyboardDismissConnection(): NestedScrollConnection {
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
