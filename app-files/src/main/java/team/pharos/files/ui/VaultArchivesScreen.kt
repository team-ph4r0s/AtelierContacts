package team.pharos.files.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.launch
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.FileEntry

private const val VAULT_EXTENSION = ".phvault"
private const val CIPHER_SPEC_LABEL = "AES-256-GCM · PHAR02"
private const val KDF_SPEC_LABEL = "PBKDF2-HMAC-SHA256"
private val SurfaceBorderWidth = 0.5.dp
private val IconPlateSize = 40.dp
private val IconSize = 20.dp
private val ActionIconSize = 18.dp
private val SpinnerSize = 18.dp
private val InspectListMaxHeight = 320.dp

private enum class UnlockAction { INSPECT, EXTRACT }
private data class UnlockRequest(val entry: FileEntry, val action: UnlockAction)
private data class InspectedVaultState(val archiveName: String, val entries: List<ArchiveEntryInfo>)

@Composable
fun VaultArchivesScreen(
    vaultFiles: List<FileEntry>,
    workspaceFiles: List<FileEntry>,
    onCreateVault: (sourcePaths: List<String>, archiveName: String, passphrase: CharArray) -> Unit,
    onInspectVault: suspend (entry: FileEntry, passphrase: CharArray) -> Result<List<ArchiveEntryInfo>>,
    onExtractVault: (entry: FileEntry, passphrase: CharArray) -> Unit,
    onShareVault: (FileEntry) -> Unit,
    onDeleteVault: (FileEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var showCreateSheet by remember { mutableStateOf(false) }
    var unlockRequest by remember { mutableStateOf<UnlockRequest?>(null) }
    var isUnlockBusy by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf<String?>(null) }
    var inspectedVault by remember { mutableStateOf<InspectedVaultState?>(null) }
    var pendingDelete by remember { mutableStateOf<FileEntry?>(null) }
    val inspectFailedMessage = stringResource(R.string.files_vault_inspect_failed)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PharosSpacing.screenHorizontal,
            end = PharosSpacing.screenHorizontal,
            top = PharosSpacing.md,
            bottom = PharosSpacing.xxl
        ),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
    ) {
        item(key = "crypto_summary") { VaultCryptoSummaryCard() }

        if (vaultFiles.isEmpty()) {
            item(key = "empty_state") {
                PharosEmptyState(
                    icon = Icons.Rounded.EnhancedEncryption,
                    title = stringResource(R.string.files_vault_empty_title),
                    description = stringResource(R.string.files_vault_empty_desc),
                    actionLabel = stringResource(R.string.files_vault_create_button),
                    onAction = { showCreateSheet = true }
                )
            }
        } else {
            item(key = "create_button") {
                Button(
                    onClick = { showCreateSheet = true },
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(ActionIconSize))
                    Spacer(Modifier.width(PharosSpacing.xs))
                    Text(stringResource(R.string.files_vault_create_button), style = MaterialTheme.typography.labelLarge)
                }
            }
            item(key = "archives_header") {
                PharosSectionHeader(title = stringResource(R.string.files_vault_list_header, vaultFiles.size))
            }
            items(items = vaultFiles, key = { it.path }) { entry ->
                VaultArchiveCard(
                    entry = entry,
                    onInspect = { unlockError = null; unlockRequest = UnlockRequest(entry, UnlockAction.INSPECT) },
                    onExtract = { unlockError = null; unlockRequest = UnlockRequest(entry, UnlockAction.EXTRACT) },
                    onShare = { onShareVault(entry) },
                    onDelete = { pendingDelete = entry }
                )
            }
        }
    }

    if (showCreateSheet) {
        CreateVaultSheet(
            workspaceFiles = workspaceFiles,
            onDismiss = { showCreateSheet = false },
            onCreate = { paths, archiveName, passphrase ->
                showCreateSheet = false
                onCreateVault(paths, archiveName, passphrase)
            }
        )
    }

    val activeUnlock = unlockRequest
    if (activeUnlock != null) {
        VaultUnlockDialog(
            request = activeUnlock,
            isBusy = isUnlockBusy,
            externalError = unlockError,
            onClearError = { unlockError = null },
            onDismiss = { if (!isUnlockBusy) { unlockError = null; unlockRequest = null } },
            onConfirm = { passphrase ->
                if (activeUnlock.action == UnlockAction.EXTRACT) {
                    unlockError = null; unlockRequest = null
                    onExtractVault(activeUnlock.entry, passphrase)
                } else {
                    isUnlockBusy = true; unlockError = null
                    scope.launch {
                        val result = try { onInspectVault(activeUnlock.entry, passphrase) } finally { passphrase.fill('\u0000') }
                        isUnlockBusy = false
                        result.onSuccess { entries ->
                            unlockRequest = null
                            inspectedVault = InspectedVaultState(activeUnlock.entry.name, entries)
                        }.onFailure { unlockError = inspectFailedMessage }
                    }
                }
            }
        )
    }

    inspectedVault?.let { VaultContentsDialog(state = it, onDismiss = { inspectedVault = null }) }
    pendingDelete?.let { target ->
        DeleteVaultConfirmDialog(
            archiveName = target.name,
            onConfirm = { pendingDelete = null; onDeleteVault(target) },
            onDismiss = { pendingDelete = null }
        )
    }
}

@Composable
private fun VaultCardSurface(content: @Composable () -> Unit) {
    val border = if (!PharosTheme.colors.isDark) BorderStroke(SurfaceBorderWidth, PharosTheme.colors.hairline) else null
    Surface(
        modifier = Modifier.fillMaxWidth(),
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

@Composable
private fun VaultCryptoSummaryCard() {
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
                        text = stringResource(R.string.files_vault_summary_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(CIPHER_SPEC_LABEL, style = PharosTextStyles.monoCode, color = PharosTheme.colors.accentInk)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .background(PharosTheme.colors.surfaceSubtle)
                    .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.files_vault_spec_kdf_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(PharosSpacing.xs))
                Text(
                    text = KDF_SPEC_LABEL,
                    style = PharosTextStyles.monoCode,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = stringResource(R.string.files_vault_summary_body),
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
    val modifiedLabel = remember(entry.lastModifiedMillis, dateUnknown) {
        formatModifiedDate(entry.lastModifiedMillis) ?: dateUnknown
    }

    VaultCardSurface {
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.files_vault_item_meta, sizeLabel, modifiedLabel),
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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
        Text(label, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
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
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = imeAction
        ),
        trailingIcon = onToggleVisibility?.let { toggle ->
            {
                IconButton(enabled = enabled, onClick = toggle) {
                    Icon(
                        imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = toggleDesc
                    )
                }
            }
        },
        isError = isError,
        supportingText = supportingText?.let { msg -> { Text(msg) } },
        modifier = Modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateVaultSheet(
    workspaceFiles: List<FileEntry>,
    onDismiss: () -> Unit,
    onCreate: (sourcePaths: List<String>, archiveName: String, passphrase: CharArray) -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
    var archiveName by remember { mutableStateOf("") }
    var passphraseText by remember { mutableStateOf("") }
    var confirmText by remember { mutableStateOf("") }
    var passphraseVisible by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val noSourcesError = stringResource(R.string.files_vault_error_no_sources)
    val nameEmptyError = stringResource(R.string.files_vault_error_name_empty)
    val nameInvalidError = stringResource(R.string.files_vault_error_name_invalid)
    val shortError = stringResource(R.string.files_vault_error_passphrase_short, ArchiveEngine.MIN_PASSPHRASE_LENGTH)
    val mismatchError = stringResource(R.string.files_vault_error_passphrase_mismatch)
    val clearAndDismiss = { passphraseText = ""; confirmText = ""; onDismiss() }

    DisposableEffect(Unit) { onDispose { passphraseText = ""; confirmText = "" } }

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
            item(key = "sheet_header") {
                Text(stringResource(R.string.files_vault_create_title), style = MaterialTheme.typography.titleLarge)
            }
            item(key = "sheet_sources_label") {
                Text(
                    text = stringResource(R.string.files_vault_select_sources_label, selectedPaths.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (workspaceFiles.isEmpty()) {
                item(key = "no_workspace_files") {
                    Text(
                        text = stringResource(R.string.files_vault_no_workspace_files),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = PharosSpacing.sm)
                    )
                }
            } else {
                itemsIndexed(items = workspaceFiles, key = { _, item -> item.path }) { _, file ->
                    val checked = file.path in selectedPaths
                    val meta = if (file.isDirectory) {
                        stringResource(R.string.files_vault_entry_folder_label)
                    } else {
                        Formatter.formatShortFileSize(context, file.sizeBytes.coerceAtLeast(0L))
                    }
                    SelectableSourceRow(file, meta, checked) {
                        selectedPaths = if (checked) selectedPaths - file.path else selectedPaths + file.path
                        errorText = null
                    }
                }
            }
            item(key = "archive_name_field") {
                Spacer(Modifier.height(PharosSpacing.xxs))
                OutlinedTextField(
                    value = archiveName,
                    onValueChange = { archiveName = it; errorText = null },
                    label = { Text(stringResource(R.string.files_vault_archive_name_label)) },
                    placeholder = { Text(stringResource(R.string.files_vault_archive_name_hint)) },
                    supportingText = { Text(stringResource(R.string.files_vault_archive_name_suffix_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                    isError = errorText == nameEmptyError || errorText == nameInvalidError,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item(key = "passphrase_field") {
                PassphraseOutlinedField(
                    value = passphraseText,
                    onValueChange = { passphraseText = it; errorText = null },
                    label = stringResource(R.string.files_vault_passphrase_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Next,
                    isError = errorText == shortError,
                    supportingText = stringResource(
                        R.string.files_vault_passphrase_min_hint,
                        ArchiveEngine.MIN_PASSPHRASE_LENGTH
                    ),
                    onToggleVisibility = { passphraseVisible = !passphraseVisible }
                )
            }
            item(key = "confirm_passphrase_field") {
                PassphraseOutlinedField(
                    value = confirmText,
                    onValueChange = { confirmText = it; errorText = null },
                    label = stringResource(R.string.files_vault_passphrase_confirm_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    isError = errorText == mismatchError
                )
            }
            errorText?.let { msg ->
                item(key = "create_error") {
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = PharosTheme.colors.danger)
                }
            }
            item(key = "create_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm, Alignment.End)
                ) {
                    TextButton(
                        onClick = clearAndDismiss,
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(stringResource(R.string.files_vault_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(
                        onClick = {
                            val trimmed = archiveName.trim()
                            val validation = when {
                                selectedPaths.isEmpty() -> noSourcesError
                                trimmed.isEmpty() -> nameEmptyError
                                !isValidArchiveBaseName(trimmed) -> nameInvalidError
                                passphraseText.length < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                                passphraseText != confirmText -> mismatchError
                                else -> null
                            }
                            if (validation != null) {
                                errorText = validation
                                return@Button
                            }
                            val chars = passphraseText.toCharArray()
                            val paths = selectedPaths.toList()
                            passphraseText = ""
                            confirmText = ""
                            onCreate(paths, ensureVaultExtension(trimmed), chars)
                        },
                        shape = RoundedCornerShape(PharosCornerRadius.control),
                        modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    ) {
                        Text(stringResource(R.string.files_vault_create_confirm), style = MaterialTheme.typography.labelLarge)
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
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(PharosSpacing.xs))
            Text(meta, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Spacer(Modifier.width(PharosSpacing.xs))
        }
    }
}

@Composable
private fun VaultUnlockDialog(
    request: UnlockRequest,
    isBusy: Boolean,
    externalError: String?,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var passphraseText by remember(request) { mutableStateOf("") }
    var passphraseVisible by remember(request) { mutableStateOf(false) }
    var localError by remember(request) { mutableStateOf<String?>(null) }
    val emptyError = stringResource(R.string.files_vault_error_passphrase_empty)
    val shortError = stringResource(R.string.files_vault_error_passphrase_short, ArchiveEngine.MIN_PASSPHRASE_LENGTH)
    val displayError = localError ?: externalError

    DisposableEffect(Unit) { onDispose { passphraseText = "" } }

    AlertDialog(
        onDismissRequest = { if (!isBusy) { passphraseText = ""; onDismiss() } },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(
                    if (request.action == UnlockAction.INSPECT) R.string.files_vault_inspect_title
                    else R.string.files_vault_extract_title
                ),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = request.entry.name,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                PassphraseOutlinedField(
                    value = passphraseText,
                    onValueChange = { passphraseText = it; localError = null; onClearError() },
                    label = stringResource(R.string.files_vault_passphrase_label),
                    visible = passphraseVisible,
                    imeAction = ImeAction.Done,
                    isError = displayError != null,
                    enabled = !isBusy,
                    supportingText = displayError,
                    onToggleVisibility = { passphraseVisible = !passphraseVisible }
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
                    val err = when {
                        passphraseText.isEmpty() -> emptyError
                        passphraseText.length < ArchiveEngine.MIN_PASSPHRASE_LENGTH -> shortError
                        else -> null
                    }
                    if (err != null) { localError = err; return@TextButton }
                    val chars = passphraseText.toCharArray()
                    passphraseText = ""
                    onConfirm(chars)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(
                        if (request.action == UnlockAction.INSPECT) R.string.files_vault_action_inspect
                        else R.string.files_vault_action_extract
                    ),
                    color = PharosTheme.colors.accentInk
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isBusy,
                onClick = { passphraseText = ""; onDismiss() },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.files_vault_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun VaultContentsDialog(state: InspectedVaultState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.files_vault_contents_title), style = MaterialTheme.typography.titleLarge)
                Text(
                    text = state.archiveName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            if (state.entries.isEmpty()) {
                Text(
                    text = stringResource(R.string.files_vault_contents_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = InspectListMaxHeight),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    itemsIndexed(items = state.entries, key = { idx, item -> "${item.name}_$idx" }) { idx, item ->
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
                                Formatter.formatShortFileSize(context, item.sizeBytes.coerceAtLeast(0L))
                            }
                            Text(meta, style = PharosTextStyles.tabularNumberCaption, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        if (idx < state.entries.lastIndex) PharosInsetDivider(startIndent = PharosSpacing.xl)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                Text(stringResource(R.string.files_vault_close), color = PharosTheme.colors.accentInk)
            }
        }
    )
}

@Composable
private fun DeleteVaultConfirmDialog(archiveName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.files_vault_delete_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Text(
                text = stringResource(R.string.files_vault_delete_body, archiveName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                Text(stringResource(R.string.files_vault_action_delete), color = PharosTheme.colors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)) {
                Text(stringResource(R.string.files_vault_cancel), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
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

private fun formatModifiedDate(lastModifiedMillis: Long): String? {
    if (lastModifiedMillis <= 0L) return null
    val dateTime = Instant.ofEpochMilli(lastModifiedMillis).atZone(ZoneId.systemDefault())
    return DateTimeFormatter
        .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withLocale(Locale.getDefault())
        .format(dateTime)
}
