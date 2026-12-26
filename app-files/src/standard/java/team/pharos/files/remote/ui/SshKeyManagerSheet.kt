package team.pharos.files.remote.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Arrays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.SshKeyAlgorithm
import team.pharos.files.remote.SshKeyException
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.SshKeyMetadata

private val KeyCardBorderWidth = 0.5.dp
private val ActionIconSize = 18.dp
private val SmallProgressSize = 18.dp
private val ProgressStroke = 2.dp
private const val PUB_EXTENSION = ".pub"
private const val MIME_ANY = "*/*"
private const val MIME_TEXT_PLAIN = "text/plain"

/**
 * SSH key management sheet.
 *
 * Security invariant: only OpenSSH `.pub` public keys can be copied or exported.
 * Private key export is intentionally omitted; imported private keys and passphrases
 * are held in transient [CharArray] / [ByteArray] buffers and zeroized in `finally`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SshKeyManagerSheet(
    sshKeyManager: SshKeyManager,
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val isRu = isRussianLocale()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var keys by remember { mutableStateOf<List<SshKeyMetadata>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var generateDialogAlgorithm by remember { mutableStateOf<SshKeyAlgorithm?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingExportKeyId by remember { mutableStateOf<String?>(null) }
    var keyToDelete by remember { mutableStateOf<SshKeyMetadata?>(null) }

    fun reloadKeys() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { sshKeyManager.listKeys() }.getOrElse { emptyList() }
            }
            keys = loaded
        }
    }

    LaunchedEffect(sshKeyManager) {
        reloadKeys()
    }

    val importKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pendingImportUri = uri
        }
    }

    val exportPubLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MIME_TEXT_PLAIN)
    ) { uri ->
        val keyId = pendingExportKeyId
        pendingExportKeyId = null
        if (uri == null || keyId == null) return@rememberLauncherForActivityResult
        busy = true
        errorMessage = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { sshKeyManager.exportPublicKeyToSaf(context, uri, keyId) }
            }
            busy = false
            result.onSuccess {
                haptics.confirm()
                onStatusMessage(
                    if (isRu) "Открытый ключ (.pub) экспортирован" else "Public key (.pub) exported"
                )
            }.onFailure {
                haptics.warning()
                errorMessage = if (isRu) {
                    "Не удалось экспортировать открытый ключ."
                } else {
                    "Failed to export public key."
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PharosSpacing.md)
                .padding(bottom = PharosSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (isRu) "SSH-ключи" else "SSH Keys",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(SmallProgressSize),
                        strokeWidth = ProgressStroke
                    )
                }
            }

            Text(
                text = if (isRu) {
                    "Закрытые ключи зашифрованы в Android Keystore. Экспорт доступен только для открытых ключей (.pub)."
                } else {
                    "Private keys are encrypted in Android Keystore. Only public keys (.pub) can be copied or exported."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Button(
                    onClick = {
                        haptics.tick()
                        generateDialogAlgorithm = SshKeyAlgorithm.ED25519
                    },
                    enabled = !busy,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Создать Ed25519" else "Generate Ed25519",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        haptics.tick()
                        generateDialogAlgorithm = SshKeyAlgorithm.RSA_4096
                    },
                    enabled = !busy,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = if (isRu) "Создать RSA-4096" else "Generate RSA-4096",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        haptics.tick()
                        importKeyLauncher.launch(arrayOf(MIME_ANY))
                    },
                    enabled = !busy,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Импорт ключа" else "Import private key",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (errorMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(PharosCornerRadius.chip),
                    color = PharosTheme.colors.danger.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.padding(PharosSpacing.sm)
                    )
                }
            }

            HorizontalDivider(color = PharosTheme.colors.hairline)

            if (keys.isEmpty()) {
                Text(
                    text = if (isRu) {
                        "Сохранённых ключей пока нет. Создайте Ed25519 (рекомендуется) или импортируйте существующий ключ."
                    } else {
                        "No saved keys yet. Generate an Ed25519 key (recommended) or import an existing key."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = PharosSpacing.md)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)) {
                    keys.forEach { key ->
                        SshKeyRowCard(
                            keyMeta = key,
                            isRu = isRu,
                            enabled = !busy,
                            onCopyPub = {
                                scope.launch {
                                    val pubResult = withContext(Dispatchers.IO) {
                                        runCatching { sshKeyManager.exportPublicKeyText(key.id) }
                                    }
                                    pubResult.onSuccess { pubText ->
                                        copyPublicKeyToClipboard(context, pubText)
                                        haptics.confirm()
                                        onStatusMessage(
                                            if (isRu) "Открытый ключ (.pub) скопирован" else "Public key (.pub) copied"
                                        )
                                    }.onFailure {
                                        haptics.warning()
                                        errorMessage = if (isRu) {
                                            "Не удалось прочитать открытый ключ."
                                        } else {
                                            "Failed to read public key."
                                        }
                                    }
                                }
                            },
                            onExportPub = {
                                haptics.tick()
                                pendingExportKeyId = key.id
                                val baseName = SafFileHelper.sanitizeFileName(key.label, fallback = "pharos_key")
                                exportPubLauncher.launch("$baseName$PUB_EXTENSION")
                            },
                            onDelete = {
                                haptics.tick()
                                keyToDelete = key
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.End)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = if (isRu) "Закрыть" else "Close")
            }
        }
    }

    val algorithmToGenerate = generateDialogAlgorithm
    if (algorithmToGenerate != null) {
        GenerateSshKeyDialog(
            algorithm = algorithmToGenerate,
            isRu = isRu,
            onDismiss = { generateDialogAlgorithm = null },
            onConfirm = { label ->
                generateDialogAlgorithm = null
                busy = true
                errorMessage = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            when (algorithmToGenerate) {
                                SshKeyAlgorithm.ED25519 -> sshKeyManager.generateEd25519(label)
                                SshKeyAlgorithm.RSA_4096 -> sshKeyManager.generateRsa4096(label)
                            }
                        }
                    }
                    busy = false
                    result.onSuccess { created ->
                        haptics.confirm()
                        reloadKeys()
                        onStatusMessage(
                            if (isRu) "Ключ «${created.label}» создан" else "Key '${created.label}' created"
                        )
                    }.onFailure { err ->
                        haptics.warning()
                        errorMessage = if (err is SshKeyException) {
                            err.message
                        } else if (isRu) {
                            "Не удалось создать SSH-ключ."
                        } else {
                            "Failed to generate SSH key."
                        }
                    }
                }
            }
        )
    }

    val importUri = pendingImportUri
    if (importUri != null) {
        ImportSshKeyDialog(
            isRu = isRu,
            onDismiss = { pendingImportUri = null },
            onConfirm = { label, passphraseChars ->
                pendingImportUri = null
                busy = true
                errorMessage = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        var rawBytes: ByteArray? = null
                        try {
                            val bytes = SafFileHelper.readBoundedBytes(
                                context.contentResolver,
                                importUri,
                                SshKeyManager.MAX_KEY_BYTES.toLong()
                            )
                            rawBytes = bytes
                            Result.success(sshKeyManager.importPrivateKey(label, bytes, passphraseChars))
                        } catch (error: Exception) {
                            Result.failure(error)
                        } finally {
                            rawBytes?.fill(0)
                            passphraseChars?.let { Arrays.fill(it, '\u0000') }
                        }
                    }
                    busy = false
                    result.onSuccess { imported ->
                        haptics.confirm()
                        reloadKeys()
                        onStatusMessage(
                            if (isRu) "Ключ «${imported.label}» импортирован" else "Key '${imported.label}' imported"
                        )
                    }.onFailure { err ->
                        haptics.warning()
                        errorMessage = if (err is SshKeyException) {
                            err.message
                        } else if (isRu) {
                            "Не удалось импортировать ключ."
                        } else {
                            "Failed to import private key."
                        }
                    }
                }
            }
        )
    }

    val deleteTarget = keyToDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { keyToDelete = null },
            title = {
                Text(
                    text = if (isRu) "Удалить SSH-ключ?" else "Delete SSH key?",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Text(
                    text = if (isRu) {
                        "Ключ «${deleteTarget.label}» будет удалён безвозвратно. Подключения, использующие его, перестанут работать."
                    } else {
                        "Key '${deleteTarget.label}' will be permanently removed. Connections using it will stop working."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        keyToDelete = null
                        busy = true
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                runCatching { sshKeyManager.deleteKey(deleteTarget.id) }.getOrDefault(false)
                            }
                            busy = false
                            if (deleted) {
                                haptics.warning()
                                reloadKeys()
                                onStatusMessage(
                                    if (isRu) "SSH-ключ удалён" else "SSH key deleted"
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Удалить" else "Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { keyToDelete = null },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Отмена" else "Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SshKeyRowCard(
    keyMeta: SshKeyMetadata,
    isRu: Boolean,
    enabled: Boolean,
    onCopyPub: () -> Unit,
    onExportPub: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(KeyCardBorderWidth, PharosTheme.colors.hairline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = keyMeta.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(PharosTheme.colors.accentSoft)
                        .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs)
                ) {
                    Text(
                        text = keyMeta.algorithm,
                        style = MaterialTheme.typography.labelSmall,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = keyMeta.fingerprintSha256,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                TextButton(
                    onClick = onCopyPub,
                    enabled = enabled,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Копировать .pub" else "Copy .pub",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onExportPub,
                    enabled = enabled,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Экспорт .pub" else "Export .pub",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onDelete,
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Удалить" else "Delete",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun GenerateSshKeyDialog(
    algorithm: SshKeyAlgorithm,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val algoLabel = if (algorithm == SshKeyAlgorithm.ED25519) "Ed25519" else "RSA-4096"
    var label by remember(algorithm) {
        mutableStateOf(if (algorithm == SshKeyAlgorithm.ED25519) "ed25519-key" else "rsa4096-key")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (isRu) "Создать ключ $algoLabel" else "Generate $algoLabel key",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Text(
                    text = if (algorithm == SshKeyAlgorithm.ED25519) {
                        if (isRu) "Рекомендуемый быстрый и современный ключ." else "Recommended fast, modern SSH key."
                    } else {
                        if (isRu) "Для совместимости со старыми серверами." else "For compatibility with legacy servers."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(128) },
                    label = { Text(if (isRu) "Название" else "Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(label.trim().ifEmpty { "ssh-key" }) },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = if (isRu) "Создать" else "Generate")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = if (isRu) "Отмена" else "Cancel")
            }
        }
    )
}

@Composable
private fun ImportSshKeyDialog(
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, CharArray?) -> Unit
) {
    var label by remember { mutableStateOf("imported-key") }
    // Keep passphrase strictly in transient remember CharArray (never rememberSaveable) and wipe on dispose.
    var passphraseBuf by remember { mutableStateOf(CharArray(0)) }
    var passphraseVisible by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            Arrays.fill(passphraseBuf, '\u0000')
        }
    }

    AlertDialog(
        onDismissRequest = {
            Arrays.fill(passphraseBuf, '\u0000')
            passphraseBuf = CharArray(0)
            onDismiss()
        },
        title = {
            Text(
                text = if (isRu) "Импорт закрытого ключа" else "Import private key",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = if (isRu) {
                        "Файл будет проверен и сохранён в зашифрованном виде."
                    } else {
                        "The key file will be validated and stored encrypted in Android Keystore."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(128) },
                    label = { Text(if (isRu) "Название" else "Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = String(passphraseBuf),
                    onValueChange = { next ->
                        Arrays.fill(passphraseBuf, '\u0000')
                        passphraseBuf = next.toCharArray()
                    },
                    label = { Text(if (isRu) "Парольная фраза (необяз.)" else "Passphrase (optional)") },
                    singleLine = true,
                    visualTransformation = if (passphraseVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    ),
                    trailingIcon = {
                        IconButton(
                            onClick = { passphraseVisible = !passphraseVisible },
                            modifier = Modifier.defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                        ) {
                            Icon(
                                imageVector = if (passphraseVisible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (isRu) "Показать или скрыть" else "Toggle visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val copy = if (passphraseBuf.isEmpty()) null else passphraseBuf.copyOf()
                    Arrays.fill(passphraseBuf, '\u0000')
                    passphraseBuf = CharArray(0)
                    onConfirm(label.trim().ifEmpty { "imported-key" }, copy)
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = if (isRu) "Импортировать" else "Import")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    Arrays.fill(passphraseBuf, '\u0000')
                    passphraseBuf = CharArray(0)
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(text = if (isRu) "Отмена" else "Cancel")
            }
        }
    )
}

private fun copyPublicKeyToClipboard(context: Context, publicKeyOpenSsh: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("SSH Public Key", publicKeyOpenSsh))
}
