package team.pharos.files.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.common.SafFileHelper
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.files.R
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.FileEntry

private val SpinnerSize = 18.dp
private const val MAX_FILE_NAME_LENGTH = 120

@Composable
internal fun MultiSelectionPropertiesDialog(
    entries: List<FileEntry>,
    locale: Locale,
    isRu: Boolean,
    onDismiss: () -> Unit
) {
    val folderCount = remember(entries) { entries.count { it.isDirectory } }
    val fileCount = entries.size - folderCount
    val totalFileBytes = remember(entries) {
        entries.asSequence()
            .filterNot { it.isDirectory }
            .sumOf { it.sizeBytes.coerceAtLeast(0L) }
    }
    val formattedSize = remember(totalFileBytes, locale) {
        SafFileHelper.formatFileSize(totalFileBytes, locale)
    }
    val breakdownText = remember(fileCount, folderCount, isRu) {
        if (isRu) {
            "Файлов: $fileCount · Папок: $folderCount"
        } else {
            "Files: $fileCount · Folders: $folderCount"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isRu) "Свойства (${entries.size})" else "Properties (${entries.size})",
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
                    text = breakdownText,
                    style = PharosTextStyles.tabularNumberBody,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (fileCount > 0) {
                    Text(
                        text = if (isRu) {
                            "Размер файлов: $formattedSize"
                        } else {
                            "Total file size: $formattedSize"
                        },
                        style = PharosTextStyles.tabularNumberBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (isRu) {
                        "Для вычисления контрольных сумм SHA-256 и SHA-512 выберите один файл."
                    } else {
                        "Select a single file to compute SHA-256 and SHA-512 checksums."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Закрыть" else "Close",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
internal fun NameEntryDialog(
    title: String,
    fieldLabel: String,
    confirmLabel: String,
    initialValue: String,
    disallowUnchanged: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    existingNames: Set<String> = emptySet(),
    isRu: Boolean = false,
    isBusy: Boolean = false
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }
    var submitted by remember(initialValue) { mutableStateOf(false) }
    val trimmed = value.trim()
    val hasInvalidChars = value.contains('/') || value.contains('\\') || value.length > MAX_FILE_NAME_LENGTH
    val isReservedDot = trimmed == "." || trimmed == ".."
    val isDuplicate = trimmed.isNotEmpty() && trimmed in existingNames
    val invalidError = stringResource(R.string.files_dialog_name_invalid)
    val duplicateError = if (isRu) {
        "Элемент с таким именем уже существует"
    } else {
        "An item with this name already exists"
    }
    val errorText = when {
        value.isEmpty() -> null
        trimmed.isEmpty() || hasInvalidChars || isReservedDot -> invalidError
        isDuplicate -> duplicateError
        else -> null
    }
    val showError = errorText != null
    val canConfirm = !isBusy && !submitted && trimmed.isNotEmpty() && !hasInvalidChars && !isReservedDot &&
        !isDuplicate && (!disallowUnchanged || trimmed != initialValue)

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
                    supportingText = errorText?.let { msg ->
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
internal fun DeleteConfirmDialog(
    entries: List<FileEntry>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    isBusy: Boolean = false
) {
    var submitted by remember(entries) { mutableStateOf(false) }
    val title = if (entries.size == 1) {
        stringResource(R.string.files_trash_move_single_confirm_title, entries.first().name)
    } else {
        stringResource(R.string.files_trash_move_multi_confirm_title, entries.size)
    }
    val body = stringResource(R.string.files_trash_move_confirm_body)
    val confirmLabel = stringResource(R.string.files_trash_move_to_trash)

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
                Text(text = body)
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
                    text = confirmLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
internal fun CreateArchiveDialog(
    entries: List<FileEntry>,
    isBusy: Boolean,
    onValidationError: () -> Unit,
    onTogglePassphraseVisibility: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (name: String, format: ArchiveFormat, passphrase: CharArray?) -> Unit,
    initialFormat: ArchiveFormat = ArchiveFormat.ZIP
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
    var format by remember(initialFormat) { mutableStateOf(initialFormat) }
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
            PharosPrivacyShield(enabled = needsPassphrase)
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
internal fun ExtractVaultPassphraseDialog(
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
            PharosPrivacyShield(enabled = true)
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
