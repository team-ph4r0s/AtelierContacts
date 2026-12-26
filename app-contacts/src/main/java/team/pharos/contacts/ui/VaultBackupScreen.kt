package team.pharos.contacts.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import team.pharos.contacts.R
import team.pharos.contacts.data.ContactsSyncController
import team.pharos.design.chrome.PharosScaffold
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing

private val LeadingPlateSize = 40.dp
private val LeadingIconSize = 20.dp
private const val DISABLED_ROW_ALPHA = 0.5f

private enum class VaultPassphraseMode {
    EXPORT,
    IMPORT
}

@Composable
fun VaultBackupScreen(
    contactCount: Int,
    isOfflineFlavor: Boolean,
    isBusy: Boolean,
    statusMessage: String?,
    onBack: () -> Unit,
    onExportVault: (CharArray) -> Unit,
    onImportVault: (CharArray) -> Unit,
    onExportVCard: () -> Unit,
    onImportVCard: () -> Unit,
    onOpenCloudSync: () -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onOpenAuditLog: () -> Unit = {},
    modifier: Modifier = Modifier,
    onOpenPharosFiles: (() -> Unit)? = null
) {
    // Store only the non-secret dialog mode name; passphrases stay strictly in-memory.
    var activeDialogModeName by rememberSaveable { mutableStateOf<String?>(null) }
    val activeDialogMode = activeDialogModeName?.let { saved ->
        VaultPassphraseMode.entries.firstOrNull { it.name == saved }
    }

    PharosScaffold(
        modifier = modifier,
        topBar = {
            PharosTopBar(
                title = stringResource(R.string.vault_screen_title),
                onBack = onBack,
                backContentDescription = stringResource(R.string.detail_back),
                showBottomHairline = true
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = PharosTheme.colors.accentInk
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.xxl
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.md)
            ) {
                if (!statusMessage.isNullOrBlank()) {
                    item(key = "status_message") {
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
                        )
                    }
                }

                item(key = "encrypted_vault") {
                    EncryptedVaultSection(
                        isBusy = isBusy,
                        onExportClick = {
                            if (!isBusy) activeDialogModeName = VaultPassphraseMode.EXPORT.name
                        },
                        onImportClick = {
                            if (!isBusy) activeDialogModeName = VaultPassphraseMode.IMPORT.name
                        }
                    )
                }

                item(key = "vcard_transfer") {
                    VCardTransferSection(
                        contactCount = contactCount,
                        isBusy = isBusy,
                        onExportVCard = onExportVCard,
                        onImportVCard = onImportVCard
                    )
                }

                item(key = "sync_section") {
                    SyncSection(
                        isOfflineFlavor = isOfflineFlavor,
                        isBusy = isBusy,
                        onOpenCloudSync = onOpenCloudSync
                    )
                }

                if (onOpenPharosFiles != null) {
                    item(key = "pharos_files") {
                        VaultPharosFilesSection(
                            isBusy = isBusy,
                            onOpenPharosFiles = onOpenPharosFiles
                        )
                    }
                }
            }
        }
    }

    val dialogMode = activeDialogMode
    if (dialogMode != null) {
        VaultPassphraseDialog(
            mode = dialogMode,
            isBusy = isBusy,
            onDismiss = { activeDialogModeName = null },
            onConfirm = { passphrase ->
                if (isBusy) {
                    passphrase.fill('\u0000')
                    return@VaultPassphraseDialog
                }
                activeDialogModeName = null
                when (dialogMode) {
                    VaultPassphraseMode.EXPORT -> onExportVault(passphrase)
                    VaultPassphraseMode.IMPORT -> onImportVault(passphrase)
                }
            }
        )
    }
}

@Composable
private fun EncryptedVaultSection(
    isBusy: Boolean,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    PharosGroupedSection(
        title = stringResource(R.string.vault_section_encrypted),
        footer = stringResource(R.string.vault_section_encrypted_footer)
    ) {
        PharosListRow(
            title = stringResource(R.string.vault_export_title),
            subtitle = stringResource(R.string.vault_export_subtitle),
            leading = {
                ActionIconPlate(
                    icon = Icons.Rounded.EnhancedEncryption,
                    containerColor = extended.accentSoft,
                    tint = extended.accentInk
                )
            },
            trailing = { ChevronIcon() },
            onClick = if (isBusy) null else onExportClick,
            modifier = Modifier.alpha(rowAlpha)
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = stringResource(R.string.vault_import_title),
            subtitle = stringResource(R.string.vault_import_subtitle),
            leading = {
                ActionIconPlate(
                    icon = Icons.Rounded.LockOpen,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { ChevronIcon() },
            onClick = if (isBusy) null else onImportClick,
            modifier = Modifier.alpha(rowAlpha)
        )
    }
}

@Composable
private fun VCardTransferSection(
    contactCount: Int,
    isBusy: Boolean,
    onExportVCard: () -> Unit,
    onImportVCard: () -> Unit
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    PharosGroupedSection(title = stringResource(R.string.vault_section_vcard)) {
        PharosListRow(
            title = stringResource(R.string.vault_vcard_export_title),
            subtitle = stringResource(R.string.vault_vcard_export_subtitle, contactCount),
            leading = {
                ActionIconPlate(
                    icon = Icons.Rounded.FileUpload,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { ChevronIcon() },
            onClick = if (isBusy) null else onExportVCard,
            modifier = Modifier.alpha(rowAlpha)
        )
        PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
        PharosListRow(
            title = stringResource(R.string.vault_vcard_import_title),
            subtitle = stringResource(R.string.vault_vcard_import_subtitle),
            leading = {
                ActionIconPlate(
                    icon = Icons.Rounded.FileDownload,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { ChevronIcon() },
            onClick = if (isBusy) null else onImportVCard,
            modifier = Modifier.alpha(rowAlpha)
        )
    }
}

@Composable
private fun SyncSection(
    isOfflineFlavor: Boolean,
    isBusy: Boolean,
    onOpenCloudSync: () -> Unit
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    PharosGroupedSection(title = stringResource(R.string.vault_section_sync)) {
        if (isOfflineFlavor) {
            PharosListRow(
                title = stringResource(R.string.vault_offline_sync_title),
                subtitle = stringResource(R.string.vault_offline_sync_subtitle),
                leading = {
                    ActionIconPlate(
                        icon = Icons.Rounded.WifiOff,
                        containerColor = extended.surfaceSubtle,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                singleLineTitle = false
            )
        } else {
            PharosListRow(
                title = stringResource(R.string.vault_cloud_sync_title),
                subtitle = stringResource(R.string.vault_cloud_sync_subtitle),
                leading = {
                    ActionIconPlate(
                        icon = Icons.Rounded.CloudSync,
                        containerColor = extended.accentSoft,
                        tint = extended.accentInk
                    )
                },
                trailing = { ChevronIcon() },
                onClick = if (isBusy) null else onOpenCloudSync,
                modifier = Modifier.alpha(rowAlpha)
            )
        }
    }
}

@Composable
private fun VaultPharosFilesSection(
    isBusy: Boolean,
    onOpenPharosFiles: () -> Unit
) {
    val extended = PharosTheme.colors
    val rowAlpha = if (isBusy) DISABLED_ROW_ALPHA else 1f

    PharosGroupedSection {
        PharosListRow(
            title = stringResource(R.string.transfer_open_files_title),
            subtitle = stringResource(R.string.transfer_open_files_subtitle),
            leading = {
                ActionIconPlate(
                    icon = Icons.Rounded.FolderOpen,
                    containerColor = extended.surfaceSubtle,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            trailing = { ChevronIcon() },
            onClick = if (isBusy) null else onOpenPharosFiles,
            modifier = Modifier.alpha(rowAlpha)
        )
    }
}

@Composable
private fun VaultPassphraseDialog(
    mode: VaultPassphraseMode,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    // Keep passphrases strictly in-memory; never persist them in Bundle.
    var passphraseText by remember(mode) { mutableStateOf("") }
    var confirmText by remember(mode) { mutableStateOf("") }
    var passphraseVisible by remember(mode) { mutableStateOf(false) }
    var errorText by remember(mode) { mutableStateOf<String?>(null) }

    val minLengthError = stringResource(
        R.string.vault_passphrase_error_min_length,
        ContactsSyncController.MIN_PASSPHRASE_LENGTH
    )
    val mismatchError = stringResource(R.string.vault_passphrase_error_mismatch)
    val emptyError = stringResource(R.string.vault_passphrase_error_empty)

    DisposableEffect(mode) {
        onDispose {
            passphraseText = ""
            confirmText = ""
        }
    }

    val visualTransformation = if (passphraseVisible) {
        VisualTransformation.None
    } else {
        PasswordVisualTransformation()
    }
    val visibilityDescription = if (passphraseVisible) {
        stringResource(R.string.vault_passphrase_hide)
    } else {
        stringResource(R.string.vault_passphrase_show)
    }
    val visibilityIcon = if (passphraseVisible) {
        Icons.Rounded.VisibilityOff
    } else {
        Icons.Rounded.Visibility
    }

    AlertDialog(
        onDismissRequest = {
            passphraseText = ""
            confirmText = ""
            onDismiss()
        },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (mode == VaultPassphraseMode.EXPORT) {
                    stringResource(R.string.vault_dialog_export_title)
                } else {
                    stringResource(R.string.vault_dialog_import_title)
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
                Text(
                    text = if (mode == VaultPassphraseMode.EXPORT) {
                        stringResource(
                            R.string.vault_dialog_export_desc,
                            ContactsSyncController.MIN_PASSPHRASE_LENGTH
                        )
                    } else {
                        stringResource(R.string.vault_dialog_import_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = passphraseText,
                    onValueChange = { updated ->
                        passphraseText = updated
                        errorText = null
                    },
                    label = { Text(stringResource(R.string.vault_passphrase_label)) },
                    singleLine = true,
                    visualTransformation = visualTransformation,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = if (mode == VaultPassphraseMode.EXPORT) {
                            ImeAction.Next
                        } else {
                            ImeAction.Done
                        }
                    ),
                    trailingIcon = {
                        IconButton(onClick = { passphraseVisible = !passphraseVisible }) {
                            Icon(
                                imageVector = visibilityIcon,
                                contentDescription = visibilityDescription
                            )
                        }
                    },
                    isError = errorText != null,
                    supportingText = {
                        val hint = errorText ?: if (mode == VaultPassphraseMode.EXPORT) {
                            stringResource(
                                R.string.vault_passphrase_min_hint,
                                ContactsSyncController.MIN_PASSPHRASE_LENGTH
                            )
                        } else {
                            null
                        }
                        if (hint != null) {
                            Text(text = hint)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (mode == VaultPassphraseMode.EXPORT) {
                    OutlinedTextField(
                        value = confirmText,
                        onValueChange = { updated ->
                            confirmText = updated
                            errorText = null
                        },
                        label = { Text(stringResource(R.string.vault_passphrase_confirm_label)) },
                        singleLine = true,
                        visualTransformation = visualTransformation,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        isError = errorText == mismatchError,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isBusy,
                onClick = {
                    val validationError = when (mode) {
                        VaultPassphraseMode.EXPORT -> when {
                            passphraseText.length < ContactsSyncController.MIN_PASSPHRASE_LENGTH -> minLengthError
                            passphraseText != confirmText -> mismatchError
                            else -> null
                        }
                        VaultPassphraseMode.IMPORT -> {
                            if (passphraseText.isEmpty()) emptyError else null
                        }
                    }

                    if (validationError != null) {
                        errorText = validationError
                        return@TextButton
                    }

                    val chars = passphraseText.toCharArray()
                    passphraseText = ""
                    confirmText = ""
                    onConfirm(chars)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (mode == VaultPassphraseMode.EXPORT) {
                        stringResource(R.string.vault_dialog_export_action)
                    } else {
                        stringResource(R.string.vault_dialog_import_action)
                    },
                    color = PharosTheme.colors.accentInk
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    passphraseText = ""
                    confirmText = ""
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
private fun ActionIconPlate(
    icon: ImageVector,
    containerColor: Color,
    tint: Color
) {
    Box(
        modifier = Modifier
            .size(LeadingPlateSize)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(LeadingIconSize)
        )
    }
}

@Composable
private fun ChevronIcon() {
    Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}
