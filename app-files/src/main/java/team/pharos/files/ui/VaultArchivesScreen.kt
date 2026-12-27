package team.pharos.files.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.FileEntry
import team.pharos.files.core.VaultInspectionResult
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosInteropRouter
import team.pharos.interop.PharosSuiteApp
import team.pharos.interop.PharosSuiteApps

private const val VAULT_EXTENSION = ".phvault"
private const val CIPHER_LABEL_AES = "AES-256-GCM"
private const val MAX_FORMATTER_CACHE_SIZE = 16
private const val ACTION_DEBOUNCE_MS = 350L
private const val EMPTY_STATE_GRACE_MS = 220L
private val SurfaceBorderWidth = 0.5.dp
private val SelectedBorderWidth = 1.dp
private val modifiedDateFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()
private val IconPlateSize = 40.dp
private val IconSize = 20.dp
private val ActionIconSize = 18.dp
private val SpinnerSize = 18.dp
private val InspectListMaxHeight = 320.dp

private enum class UnlockAction { INSPECT, EXTRACT }
private data class UnlockRequest(val entry: FileEntry, val action: UnlockAction)
private data class InspectedVaultState(
    val archiveName: String,
    val entries: List<ArchiveEntryInfo>,
    val ownerApps: List<PharosSuiteApp> = emptyList(),
    val cipherSuite: VaultCipherSuite? = null
)

@Composable
fun VaultArchivesScreen(
    vaultFiles: List<FileEntry>,
    workspaceFiles: List<FileEntry>,
    onCreateVault: (
        sourcePaths: List<String>,
        archiveName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite
    ) -> Unit,
    onInspectVault: suspend (entry: FileEntry, passphrase: CharArray) -> Result<List<ArchiveEntryInfo>>,
    onExtractVault: (entry: FileEntry, passphrase: CharArray) -> Unit,
    onShareVault: (FileEntry) -> Unit,
    onDeleteVault: (FileEntry) -> Unit,
    modifier: Modifier = Modifier,
    onInspectVaultMetadata: (suspend (entry: FileEntry, passphrase: CharArray) -> Result<VaultInspectionResult>)? = null,
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val runActionGuarded = rememberVaultActionGuard()
    val dismissKeyboardConnection = rememberVaultKeyboardDismissConnection()
    val listState = rememberLazyListState()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    }
    val isRu = locale.language == "ru"
    var showCreateSheet by remember { mutableStateOf(false) }
    var unlockRequest by remember { mutableStateOf<UnlockRequest?>(null) }
    var isUnlockBusy by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf<String?>(null) }
    var inspectedVault by remember { mutableStateOf<InspectedVaultState?>(null) }
    var pendingDelete by remember { mutableStateOf<FileEntry?>(null) }
    val inspectFailedMessage = stringResource(R.string.files_vault_inspect_failed)

    var showEmptyState by remember { mutableStateOf(false) }
    LaunchedEffect(vaultFiles.isEmpty()) {
        if (vaultFiles.isNotEmpty()) {
            showEmptyState = false
        } else {
            delay(EMPTY_STATE_GRACE_MS)
            showEmptyState = true
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(dismissKeyboardConnection),
        contentPadding = PaddingValues(
            start = PharosSpacing.screenHorizontal,
            end = PharosSpacing.screenHorizontal,
            top = PharosSpacing.md,
            bottom = PharosSpacing.xxl
        ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        item(key = "vault_summary", contentType = "vault_summary") { VaultSummaryCard(isRu = isRu) }

        if (vaultFiles.isEmpty()) {
            if (showEmptyState) {
                item(key = "empty_state", contentType = "vault_empty_state") {
                    PharosEmptyState(
                        icon = Icons.Rounded.EnhancedEncryption,
                        title = stringResource(R.string.files_vault_empty_title),
                        description = stringResource(R.string.files_vault_empty_desc),
                        actionLabel = stringResource(R.string.files_vault_create_button),
                        modifier = Modifier.animateItem(),
                        onAction = {
                            runActionGuarded {
                                haptics.tick()
                                showCreateSheet = true
                            }
                        }
                    )
                }
            }
        } else {
            item(key = "create_button", contentType = "vault_create_button") {
                Button(
                    onClick = {
                        runActionGuarded {
                            haptics.tick()
                            showCreateSheet = true
                        }
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .animateItem()
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(ActionIconSize))
                    Spacer(Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(R.string.files_vault_create_button),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            item(key = "archives_header", contentType = "vault_section_header") {
                PharosSectionHeader(
                    title = stringResource(R.string.files_vault_list_header, vaultFiles.size),
                    modifier = Modifier.animateItem()
                )
            }
            items(
                items = vaultFiles,
                key = { it.path },
                contentType = { "vault_archive_card" }
            ) { entry ->
                VaultArchiveCard(
                    entry = entry,
                    locale = locale,
                    modifier = Modifier.animateItem(),
                    onInspect = {
                        runActionGuarded {
                            haptics.tick()
                            unlockError = null
                            unlockRequest = UnlockRequest(entry, UnlockAction.INSPECT)
                        }
                    },
                    onExtract = {
                        runActionGuarded {
                            haptics.tick()
                            unlockError = null
                            unlockRequest = UnlockRequest(entry, UnlockAction.EXTRACT)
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
                            pendingDelete = entry
                        }
                    }
                )
            }
        }
    }

    if (showCreateSheet) {
        CreateVaultSheet(
            workspaceFiles = workspaceFiles,
            onValidationError = { haptics.warning() },
            onToggleSelectionHaptic = { haptics.tick() },
            onDismiss = { showCreateSheet = false },
            onCreate = { paths, archiveName, passphrase, cipherSuite ->
                if (paths.isEmpty()) {
                    passphrase.fill('\u0000')
                    showCreateSheet = false
                    return@CreateVaultSheet
                }
                showCreateSheet = false
                haptics.confirm()
                onCreateVault(paths, archiveName, passphrase, cipherSuite)
            }
        )
    }

    val activeUnlock = unlockRequest
    if (activeUnlock != null) {
        VaultUnlockDialog(
            request = activeUnlock,
            isBusy = isUnlockBusy,
            externalError = unlockError,
            onValidationError = { haptics.warning() },
            onTogglePassphraseVisibility = { haptics.tick() },
            onClearError = { unlockError = null },
            onDismiss = { if (!isUnlockBusy) { unlockError = null; unlockRequest = null } },
            onConfirm = { passphrase ->
                if (activeUnlock.action == UnlockAction.EXTRACT) {
                    unlockError = null; unlockRequest = null
                    haptics.confirm()
                    onExtractVault(activeUnlock.entry, passphrase)
                } else {
                    haptics.confirm()
                    isUnlockBusy = true; unlockError = null
                    scope.launch {
                        val result = try {
                            if (onInspectVaultMetadata != null) {
                                onInspectVaultMetadata(activeUnlock.entry, passphrase)
                            } else {
                                onInspectVault(activeUnlock.entry, passphrase).map { entries ->
                                    VaultInspectionResult(entries = entries)
                                }
                            }
                        } finally {
                            passphrase.fill('\u0000')
                        }
                        isUnlockBusy = false
                        result.onSuccess { inspection ->
                            unlockRequest = null
                            val ownerApps = resolveVaultOwnerApps(
                                archiveName = activeUnlock.entry.name,
                                entries = inspection.entries,
                                explicitOwnerAppIds = inspection.ownerAppIds
                            )
                            inspectedVault = InspectedVaultState(
                                archiveName = activeUnlock.entry.name,
                                entries = inspection.entries,
                                ownerApps = ownerApps,
                                cipherSuite = inspection.cipherSuite ?: activeUnlock.entry.cipherSuite
                            )
                        }.onFailure {
                            haptics.warning()
                            unlockError = inspectFailedMessage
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
    pendingDelete?.let { target ->
        DeleteVaultConfirmDialog(
            archiveName = target.name,
            onConfirm = {
                pendingDelete = null
                haptics.warning()
                onDeleteVault(target)
            },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun VaultCardSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val border = if (!PharosTheme.colors.isDark) BorderStroke(SurfaceBorderWidth, PharosTheme.colors.hairline) else null
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border,
        content = content
    )
}

@Composable
private fun LeadingIconPlate(icon: ImageVector, containerColor: Color) {
    Box(
        modifier = Modifier.size(IconPlateSize).clip(CircleShape).background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = PharosTheme.colors.accentInk, modifier = Modifier.size(IconSize))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultSummaryCard(isRu: Boolean) {
    val title = if (isRu) "Защищённые архивы" else "Protected archives"
    val subtitle = if (isRu) "Архив с защитой паролем" else "Password-protected archive"
    val accessLabel = if (isRu) "Доступ" else "Access"
    val accessValue = if (isRu) "Только по паролю" else "Password required"
    val body = if (isRu) {
        "Сохраняйте важные файлы в отдельном архиве с паролем. Все данные остаются на вашем устройстве."
    } else {
        "Keep important files in a separate archive protected with a password. Everything stays on your device."
    }

    VaultCardSurface {
        Column(
            modifier = Modifier.fillMaxWidth().padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                LeadingIconPlate(Icons.Rounded.Lock, PharosTheme.colors.accentSoft)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(PharosTheme.colors.surfaceSubtle)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = accessLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = PharosSpacing.xs)
                )
                Text(
                    text = accessValue,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultArchiveCard(
    entry: FileEntry,
    locale: Locale,
    onInspect: () -> Unit,
    onExtract: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sizeLabel = remember(context, entry.sizeBytes) {
        Formatter.formatShortFileSize(context, entry.sizeBytes.coerceAtLeast(0L))
    }
    val dateUnknown = stringResource(R.string.files_vault_date_unknown)
    val modifiedLabel = remember(entry.lastModifiedMillis, locale, dateUnknown) {
        formatModifiedDate(entry.lastModifiedMillis, locale) ?: dateUnknown
    }

    VaultCardSurface(modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                LeadingIconPlate(Icons.Rounded.EnhancedEncryption, PharosTheme.colors.surfaceSubtle)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.files_vault_item_meta, sizeLabel, modifiedLabel),
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    entry.cipherSuite?.let { suite ->
                        Spacer(Modifier.height(PharosSpacing.xxs))
                        VaultCipherBadge(cipherSuite = suite)
                    }
                }
            }
            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                VaultActionTextButton(Icons.Outlined.Visibility, stringResource(R.string.files_vault_action_inspect), onInspect)
                VaultActionTextButton(Icons.Rounded.LockOpen, stringResource(R.string.files_vault_action_extract), onExtract)
                VaultActionTextButton(Icons.Outlined.Share, stringResource(R.string.files_vault_action_share), onShare)
                VaultActionTextButton(
                    Icons.Outlined.DeleteOutline,
                    stringResource(R.string.files_vault_action_delete),
                    onDelete,
                    isDestructive = true
                )
            }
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
private fun CreateVaultSheet(
    workspaceFiles: List<FileEntry>,
    onValidationError: () -> Unit,
    onToggleSelectionHaptic: () -> Unit,
    onDismiss: () -> Unit,
    onCreate: (
        sourcePaths: List<String>,
        archiveName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite
    ) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
    var archiveName by remember { mutableStateOf("") }
    var selectedCipherSuite by remember { mutableStateOf(VaultCipherSuite.AES_256_GCM) }
    var passphraseChars by remember { mutableStateOf(CharArray(0)) }
    var confirmChars by remember { mutableStateOf(CharArray(0)) }
    var passphraseVisible by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val noSourcesError = stringResource(R.string.files_vault_error_no_sources)
    val nameEmptyError = stringResource(R.string.files_vault_error_name_empty)
    val nameInvalidError = stringResource(R.string.files_vault_error_name_invalid)
    val shortError = stringResource(R.string.files_vault_error_passphrase_short, ArchiveEngine.MIN_PASSPHRASE_LENGTH)
    val mismatchError = stringResource(R.string.files_vault_error_passphrase_mismatch)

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
        LazyColumn(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().imePadding(),
            contentPadding = PaddingValues(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                bottom = PharosSpacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            item(key = "sheet_header", contentType = "sheet_header") {
                Text(
                    text = stringResource(R.string.files_vault_create_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            item(key = "sheet_sources_label", contentType = "sheet_label") {
                Text(
                    text = stringResource(R.string.files_vault_select_sources_label, selectedPaths.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (workspaceFiles.isEmpty()) {
                item(key = "no_workspace_files", contentType = "sheet_empty") {
                    Text(
                        text = stringResource(R.string.files_vault_no_workspace_files),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = PharosSpacing.sm)
                    )
                }
            } else {
                itemsIndexed(
                    items = workspaceFiles,
                    key = { _, item -> item.path },
                    contentType = { _, item -> if (item.isDirectory) "source_folder" else "source_file" }
                ) { _, file ->
                    val checked = file.path in selectedPaths
                    val meta = if (file.isDirectory) {
                        stringResource(R.string.files_vault_entry_folder_label)
                    } else {
                        remember(context, file.sizeBytes) {
                            Formatter.formatShortFileSize(context, file.sizeBytes.coerceAtLeast(0L))
                        }
                    }
                    SelectableSourceRow(
                        entry = file,
                        meta = meta,
                        checked = checked,
                        modifier = Modifier.animateItem(),
                        onToggle = {
                            if (!submitted) {
                                onToggleSelectionHaptic()
                                selectedPaths = if (checked) selectedPaths - file.path else selectedPaths + file.path
                                errorText = null
                            }
                        }
                    )
                }
            }
            item(key = "archive_name_field", contentType = "text_field") {
                Spacer(Modifier.height(PharosSpacing.xxs))
                OutlinedTextField(
                    value = archiveName,
                    onValueChange = { archiveName = it; errorText = null },
                    enabled = !submitted,
                    label = {
                        Text(
                            text = stringResource(R.string.files_vault_archive_name_label),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.files_vault_archive_name_hint),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    supportingText = {
                        Text(
                            text = stringResource(R.string.files_vault_archive_name_suffix_hint),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    isError = errorText == nameEmptyError || errorText == nameInvalidError,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "cipher_suite_selector", contentType = "cipher_suite_selector") {
                Spacer(Modifier.height(PharosSpacing.xxs))
                CipherSuiteSelector(
                    selected = selectedCipherSuite,
                    enabled = !submitted,
                    onSelect = { suite ->
                        if (!submitted && suite != selectedCipherSuite) {
                            onToggleSelectionHaptic()
                            selectedCipherSuite = suite
                        }
                    }
                )
            }
            item(key = "passphrase_field", contentType = "passphrase_field") {
                PassphraseOutlinedField(
                    value = String(passphraseChars),
                    onValueChange = { next ->
                        passphraseChars.fill('\u0000')
                        passphraseChars = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_vault_passphrase_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Next,
                    enabled = !submitted,
                    isError = errorText == shortError,
                    supportingText = stringResource(
                        R.string.files_vault_passphrase_min_hint,
                        ArchiveEngine.MIN_PASSPHRASE_LENGTH
                    ),
                    onToggleVisibility = {
                        onToggleSelectionHaptic()
                        passphraseVisible = !passphraseVisible
                    }
                )
            }
            item(key = "confirm_passphrase_field", contentType = "passphrase_field") {
                PassphraseOutlinedField(
                    value = String(confirmChars),
                    onValueChange = { next ->
                        confirmChars.fill('\u0000')
                        confirmChars = next.toCharArray()
                        errorText = null
                    },
                    label = stringResource(R.string.files_vault_passphrase_confirm_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    enabled = !submitted,
                    isError = errorText == mismatchError
                )
            }
            errorText?.let { msg ->
                item(key = "create_error", contentType = "error_message") {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            item(key = "create_actions", contentType = "sheet_actions") {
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
                            val trimmed = archiveName.trim()
                            val validation = when {
                                selectedPaths.isEmpty() -> noSourcesError
                                trimmed.isEmpty() -> nameEmptyError
                                !isValidArchiveBaseName(trimmed) -> nameInvalidError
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
                            val paths = selectedPaths.toList()
                            clearSecrets()
                            onCreate(paths, ensureVaultExtension(trimmed), chars, selectedCipherSuite)
                        },
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.files_vault_create_confirm),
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
private fun SelectableSourceRow(
    entry: FileEntry,
    meta: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .clickable(role = Role.Checkbox, onClick = onToggle),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = if (checked) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            Spacer(Modifier.width(PharosSpacing.xs))
            Icon(
                imageVector = if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                contentDescription = null,
                tint = if (checked) PharosTheme.colors.accentInk else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(IconSize)
            )
            Spacer(Modifier.width(PharosSpacing.xs))
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(PharosSpacing.xs))
            Text(
                text = meta,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(PharosSpacing.xs))
        }
    }
}

@Composable
private fun VaultUnlockDialog(
    request: UnlockRequest,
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
    val emptyError = stringResource(R.string.files_vault_error_passphrase_empty)
    val shortError = stringResource(R.string.files_vault_error_passphrase_short, ArchiveEngine.MIN_PASSPHRASE_LENGTH)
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
                    if (request.action == UnlockAction.INSPECT) R.string.files_vault_inspect_title
                    else R.string.files_vault_extract_title
                ),
                style = MaterialTheme.typography.titleLarge,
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
                    label = stringResource(R.string.files_vault_passphrase_label),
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
                        if (request.action == UnlockAction.INSPECT) R.string.files_vault_action_inspect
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
                            val badgeLabel = cipherSuiteBadgeLabel(suite)
                            val cipherDesc = stringResource(R.string.files_vault_cipher_meta_label, badgeLabel)
                            VaultCipherBadge(
                                cipherSuite = suite,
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
private fun cipherSuiteBadgeLabel(cipherSuite: VaultCipherSuite): String = when (cipherSuite) {
    VaultCipherSuite.AES_256_GCM -> CIPHER_LABEL_AES
    VaultCipherSuite.KUZNYECHIK_256 -> stringResource(R.string.files_vault_cipher_kuznyechik_badge)
    VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> stringResource(R.string.files_vault_cipher_cascade_badge)
}

@Composable
private fun VaultCipherBadge(
    cipherSuite: VaultCipherSuite,
    modifier: Modifier = Modifier
) {
    val isCascade = cipherSuite == VaultCipherSuite.CASCADE_AES_KUZNYECHIK
    val containerColor = if (isCascade) PharosTheme.colors.accentSoft else PharosTheme.colors.surfaceSubtle
    val contentColor = when (cipherSuite) {
        VaultCipherSuite.AES_256_GCM -> MaterialTheme.colorScheme.onSurfaceVariant
        VaultCipherSuite.KUZNYECHIK_256 -> MaterialTheme.colorScheme.onSurface
        VaultCipherSuite.CASCADE_AES_KUZNYECHIK -> PharosTheme.colors.accentInk
    }
    val borderColor = if (isCascade) {
        PharosTheme.colors.accentInk.copy(alpha = 0.25f)
    } else {
        PharosTheme.colors.hairline
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(PharosCornerRadius.chip),
        color = containerColor,
        border = BorderStroke(SurfaceBorderWidth, borderColor),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Text(
            text = cipherSuiteBadgeLabel(cipherSuite),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
        )
    }
}

@Composable
private fun CipherSuiteSelector(
    selected: VaultCipherSuite,
    enabled: Boolean,
    onSelect: (VaultCipherSuite) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        Triple(
            VaultCipherSuite.AES_256_GCM,
            CIPHER_LABEL_AES,
            stringResource(R.string.files_vault_cipher_aes_subtitle)
        ),
        Triple(
            VaultCipherSuite.KUZNYECHIK_256,
            stringResource(R.string.files_vault_cipher_kuznyechik_title),
            stringResource(R.string.files_vault_cipher_kuznyechik_subtitle)
        ),
        Triple(
            VaultCipherSuite.CASCADE_AES_KUZNYECHIK,
            stringResource(R.string.files_vault_cipher_cascade_title, CIPHER_LABEL_AES),
            stringResource(R.string.files_vault_cipher_cascade_subtitle, CIPHER_LABEL_AES)
        )
    )
    Column(
        modifier = modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Text(
            text = stringResource(R.string.files_vault_cipher_section_label),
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

private fun isValidArchiveBaseName(rawName: String): Boolean =
    rawName.isNotBlank() &&
        rawName != "." &&
        rawName != ".." &&
        !rawName.contains('/') &&
        !rawName.contains('\\') &&
        !rawName.contains('\u0000')

private fun ensureVaultExtension(name: String): String =
    if (name.lowercase(Locale.ROOT).endsWith(VAULT_EXTENSION)) name else name + VAULT_EXTENSION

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
