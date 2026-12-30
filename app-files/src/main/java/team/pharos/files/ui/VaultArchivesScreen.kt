package team.pharos.files.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import team.pharos.crypto.VaultCipherSuite
import team.pharos.crypto.VaultNodeEntry
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.FileEntry
import team.pharos.files.core.VaultInspectionResult
import team.pharos.files.vault.RegisteredVaultInfo
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosInteropRouter
import team.pharos.interop.PharosSuiteApp
import team.pharos.interop.PharosSuiteApps

private const val VAULT_EXTENSION = ".phvault"
private const val MAX_FORMATTER_CACHE_SIZE = 16
private const val ACTION_DEBOUNCE_MS = 350L
private const val EMPTY_STATE_GRACE_MS = 220L
private const val TRANSITION_FADE_IN_MS = 180
private const val TRANSITION_FADE_OUT_MS = 120
private const val MAX_VAULT_DISPLAY_NAME_LENGTH = 120
private val SurfaceBorderWidth = 0.5.dp
private val SelectedBorderWidth = 1.dp
private val modifiedDateFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()
private val IconPlateSize = 40.dp
private val IconSize = 20.dp
private val ActionIconSize = 18.dp
private val SpinnerSize = 18.dp
private val InspectListMaxHeight = 320.dp

private enum class LegacyUnlockAction { INSPECT, EXTRACT }
private data class LegacyUnlockRequest(val entry: FileEntry, val action: LegacyUnlockAction)
private data class InspectedVaultState(
    val archiveName: String,
    val entries: List<ArchiveEntryInfo>,
    val ownerApps: List<PharosSuiteApp> = emptyList(),
    val cipherSuite: VaultCipherSuite? = null
)

@Composable
fun VaultArchivesScreen(
    vaultFiles: List<FileEntry>,
    workspaceFiles: List<FileEntry> = emptyList(),
    onCreateVault: (
        sourcePaths: List<String>,
        archiveName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite
    ) -> Unit = { _, _, passphrase, _ -> passphrase.fill('\u0000') },
    onInspectVault: suspend (entry: FileEntry, passphrase: CharArray) -> Result<List<ArchiveEntryInfo>>,
    onExtractVault: (entry: FileEntry, passphrase: CharArray) -> Unit,
    onShareVault: (FileEntry) -> Unit,
    onDeleteVault: (FileEntry) -> Unit,
    modifier: Modifier = Modifier,
    registeredVaults: List<RegisteredVaultInfo> = emptyList(),
    unlockedVaultIds: Set<String> = emptySet(),
    activeVaultId: String? = null,
    activeVaultBreadcrumbs: List<Pair<String, String>> = emptyList(),
    activeVaultEntries: List<VaultNodeEntry> = emptyList(),
    isBusy: Boolean = false,
    biometricAvailable: Boolean = false,
    requestedPasswordUnlockVaultId: String? = null,
    onConsumePasswordUnlockRequest: () -> Unit = {},
    onCreateDirectoryVault: (
        displayName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite
    ) -> Unit = { _, passphrase, _ -> passphrase.fill('\u0000') },
    onUnlockDirectoryVault: (
        vaultId: String,
        passphrase: CharArray,
        onResult: (Boolean) -> Unit
    ) -> Unit = { _, passphrase, onResult ->
        passphrase.fill('\u0000')
        onResult(false)
    },
    onUnlockDirectoryVaultWithBiometric: (RegisteredVaultInfo) -> Unit = {},
    onOpenUnlockedVault: (String) -> Unit = {},
    onLockDirectoryVault: (String) -> Unit = {},
    onLockAllVaults: () -> Unit = {},
    onUnregisterVault: (vaultId: String, deleteFiles: Boolean) -> Unit = { _, _ -> },
    onNavigateVaultBack: () -> Unit = {},
    onNavigateVaultBreadcrumb: (String) -> Unit = {},
    onOpenVaultFolder: (VaultNodeEntry) -> Unit = {},
    onOpenVaultFile: (VaultNodeEntry) -> Unit = {},
    onOpenVaultFileInArca: (VaultNodeEntry) -> Unit = {},
    onCreateVaultSubfolder: (String) -> Unit = {},
    onImportFilesToActiveVault: () -> Unit = {},
    onRenameVaultNode: (VaultNodeEntry, String) -> Unit = { _, _ -> },
    onDeleteVaultNode: (VaultNodeEntry) -> Unit = {},
    onExportVaultFileDecrypted: (VaultNodeEntry) -> Unit = {},
    onUpdateVaultSettings: (
        vaultId: String,
        exposeInDocumentsProvider: Boolean?,
        autoLockMinutes: Int?,
        biometricEnabled: Boolean?
    ) -> Unit = { _, _, _, _ -> },
    onChangeVaultPassword: (vaultId: String, newPassphrase: CharArray) -> Unit = { _, passphrase ->
        passphrase.fill('\u0000')
    },
    onMigrateLegacyPhvault: (
        entry: FileEntry,
        passphrase: CharArray,
        targetVaultName: String,
        cipherSuite: VaultCipherSuite,
        onResult: (Boolean) -> Unit
    ) -> Unit = { _, passphrase, _, _, onResult ->
        passphrase.fill('\u0000')
        onResult(false)
    },
    onInspectVaultMetadata: (suspend (entry: FileEntry, passphrase: CharArray) -> Result<VaultInspectionResult>)? = null,
    onShowMessage: (String) -> Unit = {}
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val isRu = locale.language.equals("ru", ignoreCase = true)
    val activeVault = remember(activeVaultId, unlockedVaultIds, registeredVaults) {
        activeVaultId
            ?.takeIf { it in unlockedVaultIds }
            ?.let { id -> registeredVaults.firstOrNull { it.vaultId == id } }
    }

    AnimatedContent(
        targetState = activeVault,
        contentKey = { it?.vaultId ?: "__vault_list__" },
        transitionSpec = {
            fadeIn(animationSpec = tween(durationMillis = TRANSITION_FADE_IN_MS))
                .togetherWith(fadeOut(animationSpec = tween(durationMillis = TRANSITION_FADE_OUT_MS)))
        },
        label = "vault_tab_content",
        modifier = modifier.fillMaxSize()
    ) { openedVault ->
        if (openedVault != null) {
            LiveVaultBrowserScreen(
                vault = openedVault,
                breadcrumbs = activeVaultBreadcrumbs,
                entries = activeVaultEntries,
                isBusy = isBusy,
                isRu = isRu,
                biometricAvailable = biometricAvailable,
                onNavigateBack = onNavigateVaultBack,
                onNavigateBreadcrumb = onNavigateVaultBreadcrumb,
                onOpenFolder = onOpenVaultFolder,
                onOpenFile = onOpenVaultFile,
                onOpenInArca = onOpenVaultFileInArca,
                onCreateFolder = onCreateVaultSubfolder,
                onImportFiles = onImportFilesToActiveVault,
                onRenameNode = onRenameVaultNode,
                onDeleteNode = onDeleteVaultNode,
                onExportDecrypted = onExportVaultFileDecrypted,
                onLockVault = { onLockDirectoryVault(openedVault.vaultId) },
                onUpdateVaultSettings = { expose, autoLock, bio ->
                    onUpdateVaultSettings(openedVault.vaultId, expose, autoLock, bio)
                },
                onChangePassword = { newPassword ->
                    onChangeVaultPassword(openedVault.vaultId, newPassword)
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            VaultListContent(
                registeredVaults = registeredVaults,
                unlockedVaultIds = unlockedVaultIds,
                vaultFiles = vaultFiles,
                isBusy = isBusy,
                locale = locale,
                isRu = isRu,
                biometricAvailable = biometricAvailable,
                requestedPasswordUnlockVaultId = requestedPasswordUnlockVaultId,
                onConsumePasswordUnlockRequest = onConsumePasswordUnlockRequest,
                onCreateDirectoryVault = onCreateDirectoryVault,
                onUnlockDirectoryVault = onUnlockDirectoryVault,
                onUnlockDirectoryVaultWithBiometric = onUnlockDirectoryVaultWithBiometric,
                onOpenUnlockedVault = onOpenUnlockedVault,
                onLockDirectoryVault = onLockDirectoryVault,
                onLockAllVaults = onLockAllVaults,
                onUnregisterVault = onUnregisterVault,
                onMigrateLegacyPhvault = onMigrateLegacyPhvault,
                onInspectVault = onInspectVault,
                onExtractVault = onExtractVault,
                onShareVault = onShareVault,
                onDeleteVault = onDeleteVault,
                onInspectVaultMetadata = onInspectVaultMetadata,
                onShowMessage = onShowMessage,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun VaultListContent(
    registeredVaults: List<RegisteredVaultInfo>,
    unlockedVaultIds: Set<String>,
    vaultFiles: List<FileEntry>,
    isBusy: Boolean,
    locale: Locale,
    isRu: Boolean,
    biometricAvailable: Boolean,
    requestedPasswordUnlockVaultId: String?,
    onConsumePasswordUnlockRequest: () -> Unit,
    onCreateDirectoryVault: (String, CharArray, VaultCipherSuite) -> Unit,
    onUnlockDirectoryVault: (String, CharArray, (Boolean) -> Unit) -> Unit,
    onUnlockDirectoryVaultWithBiometric: (RegisteredVaultInfo) -> Unit,
    onOpenUnlockedVault: (String) -> Unit,
    onLockDirectoryVault: (String) -> Unit,
    onLockAllVaults: () -> Unit,
    onUnregisterVault: (String, Boolean) -> Unit,
    onMigrateLegacyPhvault: (FileEntry, CharArray, String, VaultCipherSuite, (Boolean) -> Unit) -> Unit,
    onInspectVault: suspend (FileEntry, CharArray) -> Result<List<ArchiveEntryInfo>>,
    onExtractVault: (FileEntry, CharArray) -> Unit,
    onShareVault: (FileEntry) -> Unit,
    onDeleteVault: (FileEntry) -> Unit,
    onInspectVaultMetadata: (suspend (FileEntry, CharArray) -> Result<VaultInspectionResult>)?,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val runActionGuarded = rememberVaultActionGuard()
    val dismissKeyboardConnection = rememberVaultKeyboardDismissConnection()
    val listState = rememberLazyListState()

    var showCreateVaultSheet by remember { mutableStateOf(false) }
    var passwordUnlockTarget by remember { mutableStateOf<RegisteredVaultInfo?>(null) }
    var isDirUnlockBusy by remember { mutableStateOf(false) }
    var dirUnlockError by remember { mutableStateOf<String?>(null) }
    var pendingDeleteDirVault by remember { mutableStateOf<RegisteredVaultInfo?>(null) }
    var expandedVaultMenuId by remember { mutableStateOf<String?>(null) }

    var legacySectionExpanded by rememberSaveable { mutableStateOf(false) }
    var migrateTarget by remember { mutableStateOf<FileEntry?>(null) }
    var isMigrateBusy by remember { mutableStateOf(false) }
    var legacyUnlockRequest by remember { mutableStateOf<LegacyUnlockRequest?>(null) }
    var isLegacyUnlockBusy by remember { mutableStateOf(false) }
    var legacyUnlockError by remember { mutableStateOf<String?>(null) }
    var inspectedVault by remember { mutableStateOf<InspectedVaultState?>(null) }
    var pendingDeleteLegacy by remember { mutableStateOf<FileEntry?>(null) }

    val dirUnlockFailedMessage = stringResource(R.string.files_dirvault_unlock_failed)
    val inspectFailedMessage = stringResource(R.string.files_vault_inspect_failed)

    LaunchedEffect(requestedPasswordUnlockVaultId, registeredVaults) {
        val requestedId = requestedPasswordUnlockVaultId ?: return@LaunchedEffect
        val target = registeredVaults.firstOrNull { it.vaultId == requestedId }
        if (target != null) {
            dirUnlockError = null
            isDirUnlockBusy = false
            passwordUnlockTarget = target
        }
        onConsumePasswordUnlockRequest()
    }

    var showEmptyState by remember { mutableStateOf(false) }
    LaunchedEffect(registeredVaults.isEmpty(), isBusy) {
        if (registeredVaults.isNotEmpty() || isBusy) {
            showEmptyState = false
        } else {
            delay(EMPTY_STATE_GRACE_MS)
            showEmptyState = true
        }
    }

    val hasAnyUnlocked = remember(registeredVaults, unlockedVaultIds) {
        registeredVaults.any { it.vaultId in unlockedVaultIds }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedVisibility(visible = isBusy) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = PharosTheme.colors.surfaceSubtle
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(dismissKeyboardConnection),
            contentPadding = PaddingValues(top = PharosSpacing.xs, bottom = PharosSpacing.xxl)
        ) {
            if (registeredVaults.isNotEmpty()) {
                item(key = "dirvaults_header", contentType = "section_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PharosSpacing.screenHorizontal,
                                end = PharosSpacing.xs,
                                top = PharosSpacing.xs,
                                bottom = PharosSpacing.xxs
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stringResource(R.string.files_dirvault_section_title)} (${registeredVaults.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { heading() }
                        )
                        if (hasAnyUnlocked) {
                            TextButton(
                                onClick = {
                                    runActionGuarded {
                                        haptics.confirm()
                                        onLockAllVaults()
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = PharosTheme.colors.accentInk,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                                Spacer(Modifier.width(PharosSpacing.xxs))
                                Text(
                                    text = stringResource(R.string.files_dirvault_action_lock_all),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = PharosTheme.colors.accentInk,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (registeredVaults.isEmpty()) {
                if (showEmptyState) {
                    item(key = "dirvaults_empty", contentType = "empty_state") {
                        PharosEmptyState(
                            icon = Icons.Rounded.EnhancedEncryption,
                            title = stringResource(R.string.files_dirvault_empty_title),
                            description = stringResource(R.string.files_dirvault_empty_desc),
                            actionLabel = stringResource(R.string.files_dirvault_create_button),
                            modifier = Modifier
                                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm)
                                .animateItem(),
                            onAction = {
                                runActionGuarded {
                                    haptics.tick()
                                    showCreateVaultSheet = true
                                }
                            }
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = registeredVaults,
                    key = { _, vault -> "dirvault_${vault.vaultId}" },
                    contentType = { _, _ -> "dirvault_row" }
                ) { index, vault ->
                    val isUnlocked = vault.vaultId in unlockedVaultIds
                    val canUseBiometric = !isUnlocked && vault.biometricEnabled && biometricAvailable
                    Column(modifier = Modifier.animateItem()) {
                        DirectoryVaultRow(
                            vault = vault,
                            isUnlocked = isUnlocked,
                            canUseBiometric = canUseBiometric,
                            menuExpanded = expandedVaultMenuId == vault.vaultId,
                            onToggleMenu = { expanded ->
                                expandedVaultMenuId = if (expanded) vault.vaultId else null
                            },
                            onRowClick = {
                                runActionGuarded {
                                    haptics.tick()
                                    when {
                                        isUnlocked -> onOpenUnlockedVault(vault.vaultId)
                                        canUseBiometric -> onUnlockDirectoryVaultWithBiometric(vault)
                                        else -> {
                                            dirUnlockError = null
                                            isDirUnlockBusy = false
                                            passwordUnlockTarget = vault
                                        }
                                    }
                                }
                            },
                            onUnlockWithPassword = {
                                runActionGuarded {
                                    haptics.tick()
                                    dirUnlockError = null
                                    isDirUnlockBusy = false
                                    passwordUnlockTarget = vault
                                }
                            },
                            onUnlockWithBiometric = {
                                runActionGuarded {
                                    haptics.tick()
                                    onUnlockDirectoryVaultWithBiometric(vault)
                                }
                            },
                            onOpenUnlocked = {
                                runActionGuarded {
                                    haptics.tick()
                                    onOpenUnlockedVault(vault.vaultId)
                                }
                            },
                            onLock = {
                                runActionGuarded {
                                    haptics.confirm()
                                    onLockDirectoryVault(vault.vaultId)
                                }
                            },
                            onDelete = {
                                expandedVaultMenuId = null
                                runActionGuarded {
                                    haptics.tick()
                                    pendingDeleteDirVault = vault
                                }
                            }
                        )
                        if (index < registeredVaults.lastIndex) {
                            PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                        }
                    }
                }

                item(key = "dirvault_create_cta", contentType = "create_button") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                horizontal = PharosSpacing.screenHorizontal,
                                vertical = PharosSpacing.md
                            )
                            .animateItem()
                    ) {
                        Button(
                            onClick = {
                                runActionGuarded {
                                    haptics.tick()
                                    showCreateVaultSheet = true
                                }
                            },
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(ActionIconSize)
                            )
                            Spacer(Modifier.width(PharosSpacing.xs))
                            Text(
                                text = stringResource(R.string.files_dirvault_create_button),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item(key = "legacy_divider", contentType = "divider") {
                Spacer(Modifier.height(PharosSpacing.sm))
                PharosInsetDivider(
                    startIndent = PharosSpacing.screenHorizontal,
                    endIndent = PharosSpacing.screenHorizontal
                )
            }

            item(key = "legacy_section_toggle", contentType = "legacy_header") {
                val baseTitle = stringResource(R.string.files_dirvault_legacy_section_title)
                val headerLabel = if (vaultFiles.isEmpty()) {
                    "$baseTitle ($VAULT_EXTENSION)"
                } else {
                    "$baseTitle ($VAULT_EXTENSION) · ${vaultFiles.size}"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            haptics.tick()
                            legacySectionExpanded = !legacySectionExpanded
                        }
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .padding(
                            horizontal = PharosSpacing.screenHorizontal,
                            vertical = PharosSpacing.sm
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() }
                    )
                    Icon(
                        imageVector = if (legacySectionExpanded) {
                            Icons.Rounded.ExpandLess
                        } else {
                            Icons.Rounded.ExpandMore
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(IconSize)
                    )
                }
            }

            if (legacySectionExpanded) {
                item(key = "legacy_section_desc", contentType = "legacy_desc") {
                    Text(
                        text = stringResource(R.string.files_dirvault_legacy_section_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = PharosSpacing.screenHorizontal,
                                end = PharosSpacing.screenHorizontal,
                                bottom = PharosSpacing.xs
                            )
                    )
                }

                if (vaultFiles.isEmpty()) {
                    item(key = "legacy_empty_note", contentType = "legacy_empty") {
                        Text(
                            text = if (isRu) {
                                "Старые архивы .phvault не найдены."
                            } else {
                                "No legacy .phvault archives found."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = PharosSpacing.screenHorizontal,
                                    vertical = PharosSpacing.sm
                                )
                        )
                    }
                } else {
                    itemsIndexed(
                        items = vaultFiles,
                        key = { _, entry -> "legacy_${entry.path}" },
                        contentType = { _, _ -> "legacy_archive_row" }
                    ) { index, entry ->
                        Column(modifier = Modifier.animateItem()) {
                            LegacyArchiveRow(
                                entry = entry,
                                locale = locale,
                                onMigrate = {
                                    runActionGuarded {
                                        haptics.tick()
                                        isMigrateBusy = false
                                        migrateTarget = entry
                                    }
                                },
                                onInspect = {
                                    runActionGuarded {
                                        haptics.tick()
                                        legacyUnlockError = null
                                        legacyUnlockRequest = LegacyUnlockRequest(entry, LegacyUnlockAction.INSPECT)
                                    }
                                },
                                onExtract = {
                                    runActionGuarded {
                                        haptics.tick()
                                        legacyUnlockError = null
                                        legacyUnlockRequest = LegacyUnlockRequest(entry, LegacyUnlockAction.EXTRACT)
                                    }
                                },
                                onShare = {
                                    runActionGuarded {
                                        haptics.tick()
                                        onShareVault(entry)
                                    }
                                },
                                onDelete = {
                                    runActionGuarded {
                                        haptics.tick()
                                        pendingDeleteLegacy = entry
                                    }
                                }
                            )
                            if (index < vaultFiles.lastIndex) {
                                PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateVaultSheet) {
        CreateDirectoryVaultSheet(
            onValidationError = { haptics.warning() },
            onSelectionTick = { haptics.tick() },
            onDismiss = { showCreateVaultSheet = false },
            onCreate = { displayName, passphrase, cipherSuite ->
                showCreateVaultSheet = false
                haptics.confirm()
                onCreateDirectoryVault(displayName, passphrase, cipherSuite)
            }
        )
    }

    val activeDirUnlock = passwordUnlockTarget
    if (activeDirUnlock != null) {
        DirectoryVaultUnlockDialog(
            vault = activeDirUnlock,
            isBusy = isDirUnlockBusy,
            externalError = dirUnlockError,
            canUseBiometric = activeDirUnlock.biometricEnabled && biometricAvailable,
            onValidationError = { haptics.warning() },
            onTogglePassphraseVisibility = { haptics.tick() },
            onClearError = { dirUnlockError = null },
            onUseBiometric = {
                if (!isDirUnlockBusy) {
                    val target = activeDirUnlock
                    passwordUnlockTarget = null
                    dirUnlockError = null
                    haptics.tick()
                    onUnlockDirectoryVaultWithBiometric(target)
                }
            },
            onDismiss = {
                if (!isDirUnlockBusy) {
                    dirUnlockError = null
                    passwordUnlockTarget = null
                }
            },
            onConfirm = { passphrase ->
                haptics.confirm()
                isDirUnlockBusy = true
                dirUnlockError = null
                onUnlockDirectoryVault(activeDirUnlock.vaultId, passphrase) { success ->
                    isDirUnlockBusy = false
                    if (success) {
                        passwordUnlockTarget = null
                        dirUnlockError = null
                    } else {
                        haptics.warning()
                        dirUnlockError = dirUnlockFailedMessage
                    }
                }
            }
        )
    }

    pendingDeleteDirVault?.let { target ->
        DeleteDirectoryVaultDialog(
            vault = target,
            onConfirm = { deleteFiles ->
                pendingDeleteDirVault = null
                haptics.warning()
                onUnregisterVault(target.vaultId, deleteFiles)
            },
            onDismiss = { pendingDeleteDirVault = null }
        )
    }

    migrateTarget?.let { legacyEntry ->
        MigrateLegacyVaultDialog(
            entry = legacyEntry,
            isBusy = isMigrateBusy,
            onValidationError = { haptics.warning() },
            onSelectionTick = { haptics.tick() },
            onDismiss = { if (!isMigrateBusy) migrateTarget = null },
            onConfirm = { passphrase, targetName, cipherSuite ->
                haptics.confirm()
                isMigrateBusy = true
                onMigrateLegacyPhvault(legacyEntry, passphrase, targetName, cipherSuite) { success ->
                    isMigrateBusy = false
                    if (success) {
                        migrateTarget = null
                    } else {
                        haptics.warning()
                    }
                }
            }
        )
    }

    val activeLegacyUnlock = legacyUnlockRequest
    if (activeLegacyUnlock != null) {
        LegacyVaultUnlockDialog(
            request = activeLegacyUnlock,
            isBusy = isLegacyUnlockBusy,
            externalError = legacyUnlockError,
            onValidationError = { haptics.warning() },
            onTogglePassphraseVisibility = { haptics.tick() },
            onClearError = { legacyUnlockError = null },
            onDismiss = {
                if (!isLegacyUnlockBusy) {
                    legacyUnlockError = null
                    legacyUnlockRequest = null
                }
            },
            onConfirm = { passphrase ->
                if (activeLegacyUnlock.action == LegacyUnlockAction.EXTRACT) {
                    legacyUnlockError = null
                    legacyUnlockRequest = null
                    haptics.confirm()
                    onExtractVault(activeLegacyUnlock.entry, passphrase)
                } else {
                    haptics.confirm()
                    isLegacyUnlockBusy = true
                    legacyUnlockError = null
                    scope.launch {
                        val result = try {
                            if (onInspectVaultMetadata != null) {
                                onInspectVaultMetadata(activeLegacyUnlock.entry, passphrase)
                            } else {
                                onInspectVault(activeLegacyUnlock.entry, passphrase).map { entries ->
                                    VaultInspectionResult(entries = entries)
                                }
                            }
                        } finally {
                            passphrase.fill('\u0000')
                        }
                        isLegacyUnlockBusy = false
                        result.onSuccess { inspection ->
                            legacyUnlockRequest = null
                            val ownerApps = resolveVaultOwnerApps(
                                archiveName = activeLegacyUnlock.entry.name,
                                entries = inspection.entries,
                                explicitOwnerAppIds = inspection.ownerAppIds
                            )
                            inspectedVault = InspectedVaultState(
                                archiveName = activeLegacyUnlock.entry.name,
                                entries = inspection.entries,
                                ownerApps = ownerApps,
                                cipherSuite = inspection.cipherSuite ?: activeLegacyUnlock.entry.cipherSuite
                            )
                        }.onFailure {
                            haptics.warning()
                            legacyUnlockError = inspectFailedMessage
                        }
                    }.invokeOnCompletion {
                        passphrase.fill('\u0000')
                    }
                }
            }
        )
    }

    inspectedVault?.let { inspected ->
        VaultContentsDialog(
            state = inspected,
            onOpenApp = { app ->
                haptics.tick()
                if (openPharosSuiteApp(context, app)) {
                    inspectedVault = null
                } else {
                    onShowMessage(context.getString(R.string.files_interop_app_unavailable, app.displayName))
                }
            },
            onDismiss = { inspectedVault = null }
        )
    }

    pendingDeleteLegacy?.let { target ->
        DeleteVaultConfirmDialog(
            archiveName = target.name,
            onConfirm = {
                pendingDeleteLegacy = null
                haptics.warning()
                onDeleteVault(target)
            },
            onDismiss = { pendingDeleteLegacy = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DirectoryVaultRow(
    vault: RegisteredVaultInfo,
    isUnlocked: Boolean,
    canUseBiometric: Boolean,
    menuExpanded: Boolean,
    onToggleMenu: (Boolean) -> Unit,
    onRowClick: () -> Unit,
    onUnlockWithPassword: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onOpenUnlocked: () -> Unit,
    onLock: () -> Unit,
    onDelete: () -> Unit
) {
    val cipherLabel = directoryVaultCipherLabel(vault.cipherSuite)
    val stateLabel = if (isUnlocked) {
        stringResource(R.string.files_dirvault_state_unlocked)
    } else {
        stringResource(R.string.files_dirvault_state_locked)
    }
    val plateColor = if (isUnlocked) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
    val iconTint = if (isUnlocked) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onRowClick)
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.xs,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.xxs
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(IconPlateSize)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(plateColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isUnlocked) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(IconSize)
                )
            }
            Spacer(Modifier.width(PharosSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = vault.displayName,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = cipherLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (isUnlocked) FontWeight.Medium else FontWeight.Normal
                        ),
                        color = if (isUnlocked) {
                            PharosTheme.colors.accentInk
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (canUseBiometric) {
                IconButton(
                    onClick = onUnlockWithBiometric,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fingerprint,
                        contentDescription = stringResource(R.string.files_dirvault_unlock_biometric_cd),
                        tint = PharosTheme.colors.accentInk
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { onToggleMenu(true) },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.files_action_more_cd, vault.displayName),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { onToggleMenu(false) }
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.files_dirvault_delete_vault_action),
                                color = PharosTheme.colors.danger
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = PharosTheme.colors.danger
                            )
                        },
                        onClick = onDelete
                    )
                }
            }
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.xl + PharosSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            if (isUnlocked) {
                VaultActionTextButton(
                    icon = Icons.Rounded.LockOpen,
                    label = stringResource(R.string.files_dirvault_action_browse),
                    onClick = onOpenUnlocked
                )
                VaultActionTextButton(
                    icon = Icons.Rounded.Lock,
                    label = stringResource(R.string.files_dirvault_action_lock),
                    onClick = onLock
                )
            } else {
                VaultActionTextButton(
                    icon = Icons.Rounded.LockOpen,
                    label = stringResource(R.string.files_dirvault_action_unlock),
                    onClick = onUnlockWithPassword
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LegacyArchiveRow(
    entry: FileEntry,
    locale: Locale,
    onMigrate: () -> Unit,
    onInspect: () -> Unit,
    onExtract: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val sizeLabel = remember(context, entry.sizeBytes) {
        Formatter.formatShortFileSize(context, entry.sizeBytes.coerceAtLeast(0L))
    }
    val dateUnknown = stringResource(R.string.files_vault_date_unknown)
    val modifiedLabel = remember(entry.lastModifiedMillis, locale, dateUnknown) {
        formatModifiedDate(entry.lastModifiedMillis, locale) ?: dateUnknown
    }
    val cipherLabel = entry.cipherSuite?.let { directoryVaultCipherLabel(it) }
    val baseMeta = stringResource(R.string.files_vault_item_meta, sizeLabel, modifiedLabel)
    val fullMeta = if (cipherLabel != null) "$baseMeta · $cipherLabel" else baseMeta

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = PharosSpacing.sm,
                bottom = PharosSpacing.xxs
            )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(IconPlateSize)
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .background(PharosTheme.colors.surfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.EnhancedEncryption,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(IconSize)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = fullMeta,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.xl + PharosSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            VaultActionTextButton(
                icon = Icons.Rounded.EnhancedEncryption,
                label = stringResource(R.string.files_dirvault_migrate_action),
                onClick = onMigrate
            )
            VaultActionTextButton(
                icon = Icons.Outlined.Visibility,
                label = stringResource(R.string.files_vault_action_inspect),
                onClick = onInspect
            )
            VaultActionTextButton(
                icon = Icons.Rounded.LockOpen,
                label = stringResource(R.string.files_vault_action_extract),
                onClick = onExtract
            )
            VaultActionTextButton(
                icon = Icons.Outlined.Share,
                label = stringResource(R.string.files_vault_action_share),
                onClick = onShare
            )
            VaultActionTextButton(
                icon = Icons.Outlined.DeleteOutline,
                label = stringResource(R.string.files_vault_action_delete),
                onClick = onDelete,
                isDestructive = true
            )
        }
    }
}

@Composable
private fun VaultActionTextButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false
) {
    val tint = if (isDestructive) PharosTheme.colors.danger else PharosTheme.colors.accentInk
    TextButton(
        onClick = onClick,
        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(ActionIconSize))
        Spacer(Modifier.width(PharosSpacing.xxs))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = tint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PassphraseOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    imeAction: ImeAction,
    isError: Boolean,
    enabled: Boolean = true,
    supportingText: String? = null,
    onToggleVisibility: (() -> Unit)? = null
) {
    val toggleDesc = stringResource(
        if (visible) R.string.files_vault_hide_passphrase else R.string.files_vault_show_passphrase
    )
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
        trailingIcon = onToggleVisibility?.let { toggle ->
            {
                IconButton(
                    enabled = enabled,
                    onClick = toggle,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = toggleDesc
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CreateDirectoryVaultSheet(
    onValidationError: () -> Unit,
    onSelectionTick: () -> Unit,
    onDismiss: () -> Unit,
    onCreate: (
        displayName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var vaultName by remember { mutableStateOf("") }
    var selectedCipherSuite by remember { mutableStateOf(VaultCipherSuite.AES_256_GCM) }
    var passphraseChars by remember { mutableStateOf(CharArray(0)) }
    var confirmChars by remember { mutableStateOf(CharArray(0)) }
    var passphraseVisible by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val nameEmptyError = stringResource(R.string.files_dirvault_error_name_empty)
    val passwordEmptyError = stringResource(R.string.files_dirvault_error_password_empty)
    val shortError = stringResource(
        R.string.files_dirvault_error_password_short,
        ArchiveEngine.MIN_PASSPHRASE_LENGTH
    )
    val mismatchError = stringResource(R.string.files_dirvault_error_password_mismatch)

    val clearSecrets: () -> Unit = {
        passphraseChars.fill('\u0000')
        confirmChars.fill('\u0000')
        passphraseChars = CharArray(0)
        confirmChars = CharArray(0)
        passphraseVisible = false
        errorText = null
    }
    val clearAndDismiss: () -> Unit = {
        clearSecrets()
        onDismiss()
    }

    DisposableEffect(Unit) { onDispose { clearSecrets() } }

    ModalBottomSheet(
        onDismissRequest = clearAndDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        PharosPrivacyShield(enabled = true)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
            contentPadding = PaddingValues(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                bottom = PharosSpacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            item(key = "create_dirvault_header", contentType = "sheet_header") {
                Text(
                    text = stringResource(R.string.files_dirvault_create_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            item(key = "create_dirvault_name", contentType = "text_field") {
                OutlinedTextField(
                    value = vaultName,
                    onValueChange = { next ->
                        vaultName = next.take(MAX_VAULT_DISPLAY_NAME_LENGTH)
                        errorText = null
                    },
                    enabled = !submitted,
                    label = {
                        Text(
                            text = stringResource(R.string.files_dirvault_name_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.files_dirvault_name_hint),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    ),
                    isError = errorText == nameEmptyError,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "create_dirvault_cipher", contentType = "cipher_selector") {
                Spacer(Modifier.height(PharosSpacing.xxs))
                DirectoryVaultCipherSelector(
                    selected = selectedCipherSuite,
                    enabled = !submitted,
                    onSelect = { suite ->
                        if (!submitted && suite != selectedCipherSuite) {
                            onSelectionTick()
                            selectedCipherSuite = suite
                        }
                    }
                )
            }
            item(key = "create_dirvault_passphrase", contentType = "passphrase_field") {
                PassphraseOutlinedField(
                    value = String(passphraseChars),
                    onValueChange = { next ->
                        passphraseChars.fill('\u0000')
                        passphraseChars = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_dirvault_password_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Next,
                    enabled = !submitted,
                    isError = errorText == passwordEmptyError || errorText == shortError,
                    supportingText = stringResource(
                        R.string.files_vault_passphrase_min_hint,
                        ArchiveEngine.MIN_PASSPHRASE_LENGTH
                    ),
                    onToggleVisibility = {
                        onSelectionTick()
                        passphraseVisible = !passphraseVisible
                    }
                )
            }
            item(key = "create_dirvault_confirm", contentType = "passphrase_field") {
                PassphraseOutlinedField(
                    value = String(confirmChars),
                    onValueChange = { next ->
                        confirmChars.fill('\u0000')
                        confirmChars = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_dirvault_password_confirm_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    enabled = !submitted,
                    isError = errorText == mismatchError
                )
            }
            errorText?.let { msg ->
                item(key = "create_dirvault_error", contentType = "error_message") {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            item(key = "create_dirvault_actions", contentType = "sheet_actions") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.End)
                ) {
                    TextButton(
                        onClick = clearAndDismiss,
                        enabled = !submitted,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.files_vault_cancel),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        enabled = !submitted,
                        onClick = {
                            if (submitted) return@Button
                            val trimmed = vaultName.trim()
                            val validation = when {
                                trimmed.isEmpty() -> nameEmptyError
                                passphraseChars.isEmpty() -> passwordEmptyError
                                passphraseChars.size < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                                !passphraseChars.contentEquals(confirmChars) -> mismatchError
                                else -> null
                            }
                            if (validation != null) {
                                errorText = validation
                                onValidationError()
                                return@Button
                            }
                            submitted = true
                            val chars = passphraseChars.copyOf()
                            clearSecrets()
                            onCreate(trimmed, chars, selectedCipherSuite)
                        },
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.files_dirvault_create_confirm),
                            style = MaterialTheme.typography.labelLarge,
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
private fun DirectoryVaultUnlockDialog(
    vault: RegisteredVaultInfo,
    isBusy: Boolean,
    externalError: String?,
    canUseBiometric: Boolean,
    onValidationError: () -> Unit,
    onTogglePassphraseVisibility: () -> Unit,
    onClearError: () -> Unit,
    onUseBiometric: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val passphraseState = remember(vault.vaultId) { mutableStateOf(CharArray(0)) }
    var passphraseChars by passphraseState
    var passphraseVisible by remember(vault.vaultId) { mutableStateOf(false) }
    var localError by remember(vault.vaultId) { mutableStateOf<String?>(null) }
    var submitted by remember(vault.vaultId) { mutableStateOf(false) }
    val emptyError = stringResource(R.string.files_dirvault_error_password_empty)
    val displayError = localError ?: externalError

    val clearSecret: () -> Unit = {
        passphraseState.value.fill('\u0000')
        passphraseState.value = CharArray(0)
        passphraseVisible = false
        localError = null
    }

    LaunchedEffect(isBusy, externalError) {
        if (!isBusy && externalError != null) {
            submitted = false
        }
    }

    DisposableEffect(passphraseState) {
        onDispose {
            passphraseState.value.fill('\u0000')
            passphraseState.value = CharArray(0)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) { clearSecret(); onDismiss() } },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.files_dirvault_unlock_title),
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
                Text(
                    text = vault.displayName,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                PassphraseOutlinedField(
                    value = String(passphraseChars),
                    onValueChange = { next ->
                        passphraseChars.fill('\u0000')
                        passphraseChars = next.toCharArray()
                        localError = null
                        onClearError()
                    },
                    label = stringResource(R.string.files_dirvault_password_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    isError = displayError != null,
                    enabled = !isBusy && !submitted,
                    supportingText = displayError,
                    onToggleVisibility = {
                        onTogglePassphraseVisibility()
                        passphraseVisible = !passphraseVisible
                    }
                )
                if (canUseBiometric && !isBusy) {
                    OutlinedButton(
                        onClick = {
                            clearSecret()
                            onUseBiometric()
                        },
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(Modifier.width(PharosSpacing.xs))
                        Text(
                            text = stringResource(R.string.files_dirvault_unlock_biometric_cd),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(SpinnerSize),
                            strokeWidth = 2.dp,
                            color = PharosTheme.colors.accentInk
                        )
                        Text(
                            text = stringResource(R.string.files_dirvault_action_unlock),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy && !submitted,
                onClick = {
                    if (isBusy || submitted) return@TextButton
                    if (passphraseChars.isEmpty()) {
                        localError = emptyError
                        onValidationError()
                        return@TextButton
                    }
                    submitted = true
                    val chars = passphraseChars.copyOf()
                    clearSecret()
                    onConfirm(chars)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dirvault_action_unlock),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isBusy,
                onClick = { clearSecret(); onDismiss() },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun DeleteDirectoryVaultDialog(
    vault: RegisteredVaultInfo,
    onConfirm: (deleteFiles: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var deleteFiles by remember(vault.vaultId) { mutableStateOf(true) }
    var submitted by remember(vault.vaultId) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!submitted) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.files_dirvault_delete_vault_title, vault.displayName),
                style = MaterialTheme.typography.titleLarge,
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
                    text = stringResource(R.string.files_dirvault_delete_vault_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(PharosCornerRadius.control))
                        .clickable(role = Role.Checkbox, enabled = !submitted) {
                            deleteFiles = !deleteFiles
                        }
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = deleteFiles,
                        onCheckedChange = null,
                        enabled = !submitted
                    )
                    Spacer(Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(R.string.files_dirvault_delete_vault_files_checkbox),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitted,
                onClick = {
                    if (submitted) return@TextButton
                    submitted = true
                    onConfirm(deleteFiles)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dirvault_delete_vault_confirm),
                    color = PharosTheme.colors.danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !submitted,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun MigrateLegacyVaultDialog(
    entry: FileEntry,
    isBusy: Boolean,
    onValidationError: () -> Unit,
    onSelectionTick: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CharArray, String, VaultCipherSuite) -> Unit
) {
    val defaultName = remember(entry.name) {
        val stem = entry.name.removeSuffix(VAULT_EXTENSION)
            .removeSuffix(VAULT_EXTENSION.uppercase(Locale.ROOT))
            .trim()
        stem.ifEmpty { entry.name }.take(MAX_VAULT_DISPLAY_NAME_LENGTH)
    }
    var targetVaultName by remember(entry.path) { mutableStateOf(defaultName) }
    var selectedCipher by remember(entry.path) {
        mutableStateOf(entry.cipherSuite ?: VaultCipherSuite.AES_256_GCM)
    }
    val passphraseState = remember(entry.path) { mutableStateOf(CharArray(0)) }
    var passphraseChars by passphraseState
    var passphraseVisible by remember(entry.path) { mutableStateOf(false) }
    var errorText by remember(entry.path) { mutableStateOf<String?>(null) }

    val nameEmptyError = stringResource(R.string.files_dirvault_error_name_empty)
    val passwordEmptyError = stringResource(R.string.files_dirvault_error_password_empty)
    val shortError = stringResource(
        R.string.files_dirvault_error_password_short,
        ArchiveEngine.MIN_PASSPHRASE_LENGTH
    )

    val clearSecret: () -> Unit = {
        passphraseState.value.fill('\u0000')
        passphraseState.value = CharArray(0)
        passphraseVisible = false
        errorText = null
    }

    DisposableEffect(passphraseState) {
        onDispose {
            passphraseState.value.fill('\u0000')
            passphraseState.value = CharArray(0)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) { clearSecret(); onDismiss() } },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.files_dirvault_migrate_title),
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
                Text(
                    text = stringResource(R.string.files_dirvault_migrate_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = targetVaultName,
                    onValueChange = { next ->
                        targetVaultName = next.take(MAX_VAULT_DISPLAY_NAME_LENGTH)
                        errorText = null
                    },
                    enabled = !isBusy,
                    label = {
                        Text(
                            text = stringResource(R.string.files_dirvault_name_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    ),
                    isError = errorText == nameEmptyError,
                    modifier = Modifier.fillMaxWidth()
                )
                DirectoryVaultCipherSelector(
                    selected = selectedCipher,
                    enabled = !isBusy,
                    onSelect = { suite ->
                        if (!isBusy && suite != selectedCipher) {
                            onSelectionTick()
                            selectedCipher = suite
                        }
                    }
                )
                PassphraseOutlinedField(
                    value = String(passphraseChars),
                    onValueChange = { next ->
                        passphraseChars.fill('\u0000')
                        passphraseChars = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_dirvault_password_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    isError = errorText == passwordEmptyError || errorText == shortError,
                    enabled = !isBusy,
                    supportingText = errorText,
                    onToggleVisibility = {
                        onSelectionTick()
                        passphraseVisible = !passphraseVisible
                    }
                )
                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(SpinnerSize),
                            strokeWidth = 2.dp,
                            color = PharosTheme.colors.accentInk
                        )
                        Text(
                            text = stringResource(R.string.files_dirvault_migrate_confirm),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy,
                onClick = {
                    val trimmed = targetVaultName.trim()
                    val validation = when {
                        trimmed.isEmpty() -> nameEmptyError
                        passphraseChars.isEmpty() -> passwordEmptyError
                        passphraseChars.size < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                        else -> null
                    }
                    if (validation != null) {
                        errorText = validation
                        onValidationError()
                        return@TextButton
                    }
                    val chars = passphraseChars.copyOf()
                    clearSecret()
                    onConfirm(chars, trimmed, selectedCipher)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_dirvault_migrate_confirm),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isBusy,
                onClick = { clearSecret(); onDismiss() },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun LegacyVaultUnlockDialog(
    request: LegacyUnlockRequest,
    isBusy: Boolean,
    externalError: String?,
    onValidationError: () -> Unit,
    onTogglePassphraseVisibility: () -> Unit,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    val passphraseState = remember(request) { mutableStateOf(CharArray(0)) }
    var passphraseChars by passphraseState
    var passphraseVisible by remember(request) { mutableStateOf(false) }
    var localError by remember(request) { mutableStateOf<String?>(null) }
    var submitted by remember(request) { mutableStateOf(false) }
    val emptyError = stringResource(R.string.files_dirvault_error_password_empty)
    val shortError = stringResource(
        R.string.files_dirvault_error_password_short,
        ArchiveEngine.MIN_PASSPHRASE_LENGTH
    )
    val displayError = localError ?: externalError

    val clearSecret: () -> Unit = {
        passphraseState.value.fill('\u0000')
        passphraseState.value = CharArray(0)
        passphraseVisible = false
        localError = null
    }

    LaunchedEffect(isBusy, externalError) {
        if (!isBusy && externalError != null) {
            submitted = false
        }
    }

    DisposableEffect(passphraseState) {
        onDispose {
            passphraseState.value.fill('\u0000')
            passphraseState.value = CharArray(0)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) { clearSecret(); onDismiss() } },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(
                    if (request.action == LegacyUnlockAction.INSPECT) R.string.files_vault_inspect_title
                    else R.string.files_vault_extract_title
                ),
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
                Text(
                    text = request.entry.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                PassphraseOutlinedField(
                    value = String(passphraseChars),
                    onValueChange = { next ->
                        passphraseChars.fill('\u0000')
                        passphraseChars = next.toCharArray()
                        localError = null
                        onClearError()
                    },
                    label = stringResource(R.string.files_dirvault_password_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    isError = displayError != null,
                    enabled = !isBusy && !submitted,
                    supportingText = displayError,
                    onToggleVisibility = {
                        onTogglePassphraseVisibility()
                        passphraseVisible = !passphraseVisible
                    }
                )
                if (isBusy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(SpinnerSize),
                            strokeWidth = 2.dp,
                            color = PharosTheme.colors.accentInk
                        )
                        Text(
                            text = stringResource(R.string.files_vault_inspect_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy && !submitted,
                onClick = {
                    if (isBusy || submitted) return@TextButton
                    val err = when {
                        passphraseChars.isEmpty() -> emptyError
                        passphraseChars.size < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                        else -> null
                    }
                    if (err != null) {
                        localError = err
                        onValidationError()
                        return@TextButton
                    }
                    submitted = true
                    val chars = passphraseChars.copyOf()
                    clearSecret()
                    onConfirm(chars)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(
                        if (request.action == LegacyUnlockAction.INSPECT) R.string.files_vault_action_inspect
                        else R.string.files_vault_action_extract
                    ),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isBusy,
                onClick = { clearSecret(); onDismiss() },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultContentsDialog(
    state: InspectedVaultState,
    onOpenApp: (PharosSuiteApp) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val singleOwnerApp = state.ownerApps.singleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.files_vault_contents_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = state.archiveName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.cipherSuite != null || singleOwnerApp != null) {
                    Spacer(Modifier.height(PharosSpacing.xxs))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        state.cipherSuite?.let { suite ->
                            val badgeLabel = directoryVaultCipherLabel(suite)
                            val cipherDesc = stringResource(R.string.files_vault_cipher_meta_label, badgeLabel)
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.semantics { contentDescription = cipherDesc }
                            )
                        }
                        if (singleOwnerApp != null) {
                            Text(
                                text = stringResource(R.string.files_vault_owner_label, singleOwnerApp.displayName),
                                style = MaterialTheme.typography.labelMedium,
                                color = PharosTheme.colors.accentInk,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                if (state.entries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.files_vault_contents_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val dismissKeyboardConnection = rememberVaultKeyboardDismissConnection()
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = InspectListMaxHeight)
                            .nestedScroll(dismissKeyboardConnection),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        itemsIndexed(
                            items = state.entries,
                            key = { idx, item -> "${item.name}_$idx" },
                            contentType = { _, item -> if (item.isDirectory) "archive_dir_entry" else "archive_file_entry" }
                        ) { idx, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = PharosSpacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                            ) {
                                Icon(
                                    imageVector = if (item.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                val meta = if (item.isDirectory) {
                                    stringResource(R.string.files_vault_entry_folder_label)
                                } else {
                                    remember(context, item.sizeBytes) {
                                        Formatter.formatShortFileSize(context, item.sizeBytes.coerceAtLeast(0L))
                                    }
                                }
                                Text(
                                    text = meta,
                                    style = PharosTextStyles.tabularNumberCaption,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (idx < state.entries.lastIndex) PharosInsetDivider(startIndent = PharosSpacing.xl)
                        }
                    }
                }
                if (state.ownerApps.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        state.ownerApps.forEach { app ->
                            OutlinedButton(
                                onClick = { onOpenApp(app) },
                                shape = RoundedCornerShape(PharosCornerRadius.control),
                                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(ActionIconSize)
                                )
                                Spacer(Modifier.width(PharosSpacing.xs))
                                Text(
                                    text = stringResource(R.string.files_vault_open_in_app, app.displayName),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                Text(
                    text = stringResource(R.string.files_vault_close),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun DeleteVaultConfirmDialog(archiveName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var submitted by remember(archiveName) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!submitted) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.files_vault_delete_title),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.files_vault_delete_body, archiveName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitted,
                onClick = {
                    if (submitted) return@TextButton
                    submitted = true
                    onConfirm()
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_action_delete),
                    color = PharosTheme.colors.danger,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !submitted,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.files_vault_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun directoryVaultCipherLabel(cipherSuite: VaultCipherSuite): String = when (cipherSuite) {
    VaultCipherSuite.AES_256_GCM -> stringResource(R.string.files_dirvault_cipher_aes_title)
    VaultCipherSuite.KUZNYECHIK_256 -> stringResource(R.string.files_dirvault_cipher_kuznyechik_title)
    VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> stringResource(R.string.files_dirvault_cipher_cascade_title)
}

@Composable
private fun DirectoryVaultCipherSelector(
    selected: VaultCipherSuite,
    enabled: Boolean,
    onSelect: (VaultCipherSuite) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        Triple(
            VaultCipherSuite.AES_256_GCM,
            stringResource(R.string.files_dirvault_cipher_aes_title),
            stringResource(R.string.files_dirvault_cipher_aes_subtitle)
        ),
        Triple(
            VaultCipherSuite.KUZNYECHIK_256,
            stringResource(R.string.files_dirvault_cipher_kuznyechik_title),
            stringResource(R.string.files_dirvault_cipher_kuznyechik_subtitle)
        ),
        Triple(
            VaultCipherSuite.CASCADE_AES_KUZNYECHIK,
            stringResource(R.string.files_dirvault_cipher_cascade_title),
            stringResource(R.string.files_dirvault_cipher_cascade_subtitle)
        )
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = stringResource(R.string.files_dirvault_cipher_section_label),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        options.forEach { (suite, title, subtitle) ->
            val isSelected = suite == selected
            val containerColor = when {
                isSelected -> PharosTheme.colors.accentSoft
                PharosTheme.colors.isDark -> PharosTheme.colors.surfaceSubtle
                else -> MaterialTheme.colorScheme.surface
            }
            val border = if (isSelected) {
                BorderStroke(SelectedBorderWidth, PharosTheme.colors.accentInk)
            } else {
                BorderStroke(SurfaceBorderWidth, PharosTheme.colors.hairline)
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PharosCornerRadius.control))
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelect(suite) }
                    ),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                color = containerColor,
                border = border,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null,
                        enabled = enabled,
                        colors = RadioButtonDefaults.colors(
                            selectedColor = PharosTheme.colors.accentInk,
                            unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

private val SIBLING_PHAROS_APPS: List<PharosSuiteApp> =
    PharosSuiteApps.all.filterNot { it.id == PharosSuiteApps.FILES.id }

private val APP_TOKEN_REGEXES: Map<String, Regex> = SIBLING_PHAROS_APPS.associate { app ->
    app.id to Regex("(^|[^a-z0-9])${Regex.escape(app.id)}([^a-z0-9]|$)")
}

private fun resolveVaultOwnerApps(
    archiveName: String,
    entries: List<ArchiveEntryInfo>,
    explicitOwnerAppIds: List<String>
): List<PharosSuiteApp> {
    if (explicitOwnerAppIds.isNotEmpty()) {
        val explicitApps = explicitOwnerAppIds
            .mapNotNull { id -> PharosSuiteApps.byId(id.trim().lowercase(Locale.ROOT)) }
            .filterNot { it.id == PharosSuiteApps.FILES.id }
            .distinctBy { it.id }
        if (explicitApps.isNotEmpty()) return explicitApps
    }
    val baseName = archiveName
        .lowercase(Locale.ROOT)
        .removeSuffix(VAULT_EXTENSION)
    val archiveNameMatches = SIBLING_PHAROS_APPS.filter { app ->
        APP_TOKEN_REGEXES[app.id]?.containsMatchIn(baseName) == true
    }
    if (archiveNameMatches.size == 1) return archiveNameMatches

    val entryMatches = LinkedHashSet<PharosSuiteApp>()
    for (entry in entries) {
        val normalized = entry.name.lowercase(Locale.ROOT)
        for (app in SIBLING_PHAROS_APPS) {
            if (APP_TOKEN_REGEXES[app.id]?.containsMatchIn(normalized) == true) {
                entryMatches.add(app)
            }
        }
    }
    return if (entryMatches.size == 1) entryMatches.toList() else emptyList()
}

private fun openPharosSuiteApp(context: Context, app: PharosSuiteApp): Boolean {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageId)?.apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (launchIntent != null) {
        val launched = try {
            context.startActivity(launchIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (launched) return true
    }
    val fallbackLink = defaultDeepLinkForApp(app) ?: return false
    return PharosInteropRouter.open(context, fallbackLink)
}

private fun defaultDeepLinkForApp(app: PharosSuiteApp): PharosDeepLink? = when (app.id) {
    PharosSuiteApps.CONTACTS.id -> PharosDeepLink.OpenContact()
    PharosSuiteApps.DIALER.id -> PharosDeepLink.OpenRecordings()
    PharosSuiteApps.CALENDAR.id -> PharosDeepLink.OpenCalendarDate()
    PharosSuiteApps.NOTES.id -> PharosDeepLink.OpenNote()
    PharosSuiteApps.CLOCK.id -> PharosDeepLink.OpenClockTab()
    PharosSuiteApps.MESSAGES.id -> PharosDeepLink.OpenSmsThread()
    else -> null
}

@Composable
private fun rememberVaultActionGuard(cooldownMs: Long = ACTION_DEBOUNCE_MS): (action: () -> Unit) -> Unit {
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
private fun rememberVaultKeyboardDismissConnection(): NestedScrollConnection {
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

private fun formatModifiedDate(lastModifiedMillis: Long, locale: Locale): String? {
    if (lastModifiedMillis <= 0L) return null
    val key = locale.toLanguageTag()
    val formatter = modifiedDateFormatterCache[key] ?: run {
        val created = DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(locale)
        if (modifiedDateFormatterCache.size >= MAX_FORMATTER_CACHE_SIZE) {
            modifiedDateFormatterCache.clear()
        }
        modifiedDateFormatterCache.putIfAbsent(key, created) ?: created
    }
    val dateTime = Instant.ofEpochMilli(lastModifiedMillis).atZone(ZoneId.systemDefault())
    return formatter.format(dateTime)
}
