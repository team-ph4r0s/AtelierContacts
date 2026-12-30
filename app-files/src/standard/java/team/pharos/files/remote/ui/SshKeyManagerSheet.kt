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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.SshKeyAlgorithm
import team.pharos.files.remote.SshKeyException
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.SshKeyMetadata

private val KeyCardBorderWidth = 0.5.dp
private val ActionIconSize = 18.dp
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
    val appContext = context.applicationContext ?: context
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val isRu = isRussianLocale()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var keys by remember { mutableStateOf<List<SshKeyMetadata>>(emptyList()) }
    var keysLoaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var activeStatusLabel by remember { mutableStateOf<String?>(null) }
    var copyingKeyId by remember { mutableStateOf<String?>(null) }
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
            keys = loaded.distinctBy { it.id }
            keysLoaded = true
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
        if (uri == null || keyId == null || busy) return@rememberLauncherForActivityResult
        busy = true
        activeStatusLabel = if (isRu) "Экспорт открытого ключа…" else "Exporting public key…"
        errorMessage = null
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) {
                    runCatching { sshKeyManager.exportPublicKeyToSaf(appContext, uri, keyId) }
                }
            } finally {
                busy = false
                activeStatusLabel = null
            }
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
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = PharosSpacing.md,
                end = PharosSpacing.md,
                bottom = PharosSpacing.lg
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            item(key = "ssh_header", contentType = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Text(
                        text = if (isRu) {
                            "Закрытые ключи хранятся в зашифрованном хранилище устройства. Скопировать или экспортировать можно только открытый ключ (.pub)."
                        } else {
                            "Private keys are stored encrypted on this device. Only public keys (.pub) can be copied or exported."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (busy) {
                item(key = "ssh_busy_indicator", contentType = "progress") {
                    Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        val status = activeStatusLabel
                        if (!status.isNullOrBlank()) {
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            item(key = "ssh_actions", contentType = "actions") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Button(
                        onClick = {
                            if (busy) return@Button
                            haptics.tick()
                            generateDialogAlgorithm = SshKeyAlgorithm.ED25519
                        },
                        enabled = !busy,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = if (isRu) "Создать Ed25519" else "Generate Ed25519",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            haptics.tick()
                            generateDialogAlgorithm = SshKeyAlgorithm.RSA_4096
                        },
                        enabled = !busy,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Text(
                            text = if (isRu) "Создать RSA-4096" else "Generate RSA-4096",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            if (busy) return@OutlinedButton
                            haptics.tick()
                            importKeyLauncher.launch(arrayOf(MIME_ANY))
                        },
                        enabled = !busy,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(ActionIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = if (isRu) "Импорт ключа" else "Import private key",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (errorMessage != null) {
                item(key = "ssh_error", contentType = "error") {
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
            }

            item(key = "ssh_divider", contentType = "divider") {
                HorizontalDivider(color = PharosTheme.colors.hairline)
            }

            if (!keysLoaded) {
                item(key = "ssh_loading", contentType = "loading") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else if (keys.isEmpty()) {
                item(key = "ssh_empty", contentType = "empty") {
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
                }
            } else {
                items(
                    items = keys,
                    key = { it.id },
                    contentType = { "ssh_key" }
                ) { key ->
                    SshKeyRowCard(
                        keyMeta = key,
                        isRu = isRu,
                        enabled = !busy && copyingKeyId == null,
                        onCopyPub = {
                            if (busy || copyingKeyId != null) return@SshKeyRowCard
                            copyingKeyId = key.id
                            scope.launch {
                                try {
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
                                } finally {
                                    copyingKeyId = null
                                }
                            }
                        },
                        onExportPub = {
                            if (busy) return@SshKeyRowCard
                            haptics.tick()
                            pendingExportKeyId = key.id
                            val baseName = SafFileHelper.sanitizeFileName(key.label, fallback = "pharos_key")
                            exportPubLauncher.launch("$baseName$PUB_EXTENSION")
                        },
                        onDelete = {
                            if (busy) return@SshKeyRowCard
                            haptics.tick()
                            keyToDelete = key
                        }
                    )
                }
            }

            item(key = "ssh_footer", contentType = "footer") {
                Box(modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                    ) {
                        Text(
                            text = if (isRu) "Закрыть" else "Close",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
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
                if (busy) return@GenerateSshKeyDialog
                generateDialogAlgorithm = null
                busy = true
                activeStatusLabel = if (algorithmToGenerate == SshKeyAlgorithm.ED25519) {
                    if (isRu) "Создание ключа Ed25519…" else "Generating Ed25519 key…"
                } else {
                    if (isRu) "Создание ключа RSA-4096…" else "Generating RSA-4096 key…"
                }
                errorMessage = null
                scope.launch {
                    val result = try {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                when (algorithmToGenerate) {
                                    SshKeyAlgorithm.ED25519 -> sshKeyManager.generateEd25519(label)
                                    SshKeyAlgorithm.RSA_4096 -> sshKeyManager.generateRsa4096(label)
                                }
                            }
                        }
                    } finally {
                        busy = false
                        activeStatusLabel = null
                    }
                    result.onSuccess { created ->
                        haptics.confirm()
                        reloadKeys()
                        onStatusMessage(
                            if (isRu) "Ключ «${created.label}» создан" else "Key '${created.label}' created"
                        )
                    }.onFailure { err ->
                        haptics.warning()
                        val fallback = if (isRu) {
                            "Не удалось создать SSH-ключ."
                        } else {
                            "Failed to generate SSH key."
                        }
                        errorMessage = localizedSshKeyErrorMessage(err, isRu, fallback)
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
                if (busy) {
                    passphraseChars?.let { Arrays.fill(it, '\u0000') }
                    return@ImportSshKeyDialog
                }
                pendingImportUri = null
                busy = true
                activeStatusLabel = if (isRu) "Импорт закрытого ключа…" else "Importing private key…"
                errorMessage = null
                scope.launch {
                    val result = try {
                        withContext(Dispatchers.IO) {
                            var rawBytes: ByteArray? = null
                            try {
                                val bytes = SafFileHelper.readBoundedBytes(
                                    appContext.contentResolver,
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
                    } finally {
                        busy = false
                        activeStatusLabel = null
                    }
                    result.onSuccess { imported ->
                        haptics.confirm()
                        reloadKeys()
                        onStatusMessage(
                            if (isRu) "Ключ «${imported.label}» импортирован" else "Key '${imported.label}' imported"
                        )
                    }.onFailure { err ->
                        haptics.warning()
                        val fallback = if (isRu) {
                            "Не удалось импортировать ключ."
                        } else {
                            "Failed to import private key."
                        }
                        errorMessage = localizedSshKeyErrorMessage(err, isRu, fallback)
                    }
                }.invokeOnCompletion {
                    passphraseChars?.let { Arrays.fill(it, '\u0000') }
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
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = if (isRu) {
                            "Ключ «${deleteTarget.label}» будет удалён безвозвратно. Подключения, использующие его, перестанут работать."
                        } else {
                            "Key '${deleteTarget.label}' will be permanently removed. Connections using it will stop working."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (busy) return@Button
                        keyToDelete = null
                        busy = true
                        activeStatusLabel = if (isRu) "Удаление SSH-ключа…" else "Deleting SSH key…"
                        scope.launch {
                            val deleted = try {
                                withContext(Dispatchers.IO) {
                                    runCatching { sshKeyManager.deleteKey(deleteTarget.id) }.getOrDefault(false)
                                }
                            } finally {
                                busy = false
                                activeStatusLabel = null
                            }
                            if (deleted) {
                                haptics.warning()
                                reloadKeys()
                                onStatusMessage(
                                    if (isRu) "SSH-ключ удалён" else "SSH key deleted"
                                )
                            } else {
                                haptics.warning()
                                errorMessage = if (isRu) {
                                    "Не удалось удалить SSH-ключ."
                                } else {
                                    "Could not delete SSH key."
                                }
                            }
                        }
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = if (isRu) "Удалить" else "Delete",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { keyToDelete = null },
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Text(
                        text = if (isRu) "Отмена" else "Cancel",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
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
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            SelectionContainer {
                Text(
                    text = keyMeta.fingerprintSha256,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                TextButton(
                    onClick = onCopyPub,
                    enabled = enabled,
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Копировать .pub" else "Copy .pub",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onExportPub,
                    enabled = enabled,
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Экспорт .pub" else "Export .pub",
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onDelete,
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(ActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Text(
                        text = if (isRu) "Удалить" else "Delete",
                        maxLines = 2,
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
    var submitted by remember(algorithm) { mutableStateOf(false) }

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
                        if (isRu) "Для совместимости со старыми серверами." else "For compatibility with older servers."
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
                onClick = {
                    if (submitted) return@Button
                    submitted = true
                    onConfirm(label.trim().ifEmpty { "ssh-key" })
                },
                enabled = !submitted,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = if (isRu) "Создать" else "Generate",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = if (isRu) "Отмена" else "Cancel",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
    val passphraseState = remember { mutableStateOf(CharArray(0)) }
    var passphraseBuf by passphraseState
    var passphraseVisible by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    DisposableEffect(passphraseState) {
        onDispose {
            Arrays.fill(passphraseState.value, '\u0000')
            passphraseState.value = CharArray(0)
        }
    }

    AlertDialog(
        onDismissRequest = {
            Arrays.fill(passphraseBuf, '\u0000')
            passphraseBuf = CharArray(0)
            passphraseVisible = false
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
            PharosPrivacyShield(enabled = true)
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
                        "The key file will be validated and stored encrypted on this device."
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
                    label = { Text(if (isRu) "Парольная фраза" else "Passphrase") },
                    placeholder = { Text(if (isRu) "Необязательно" else "Optional") },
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
                                contentDescription = if (passphraseVisible) {
                                    if (isRu) "Скрыть" else "Hide"
                                } else {
                                    if (isRu) "Показать" else "Show"
                                }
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
                    if (submitted) return@Button
                    submitted = true
                    val copy = if (passphraseBuf.isEmpty()) null else passphraseBuf.copyOf()
                    Arrays.fill(passphraseBuf, '\u0000')
                    passphraseBuf = CharArray(0)
                    passphraseVisible = false
                    onConfirm(label.trim().ifEmpty { "imported-key" }, copy)
                },
                enabled = !submitted,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = if (isRu) "Импортировать" else "Import",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    Arrays.fill(passphraseBuf, '\u0000')
                    passphraseBuf = CharArray(0)
                    passphraseVisible = false
                    onDismiss()
                },
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = if (isRu) "Отмена" else "Cancel",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private fun localizedSshKeyErrorMessage(
    err: Throwable,
    isRu: Boolean,
    fallback: String
): String {
    if (err !is SshKeyException) return fallback
    val lower = err.message?.lowercase(Locale.ROOT).orEmpty()
    return when {
        "limit reached" in lower -> if (isRu) {
            "Достигнут лимит сохранённых ключей."
        } else {
            "Maximum number of saved SSH keys reached."
        }

        "is empty" in lower || "payload is empty" in lower -> if (isRu) {
            "Выбранный файл ключа пуст."
        } else {
            "The selected key file is empty."
        }

        "exceeds maximum size" in lower -> if (isRu) {
            "Файл ключа слишком большой."
        } else {
            "The key file is too large."
        }

        "passphrase required" in lower -> if (isRu) {
            "Для этого зашифрованного ключа требуется парольная фраза."
        } else {
            "A passphrase is required for this encrypted key."
        }

        "failed to decrypt" in lower -> if (isRu) {
            "Не удалось расшифровать ключ. Проверьте парольную фразу."
        } else {
            "Could not decrypt the key. Check the passphrase and try again."
        }

        "not supported for import" in lower -> if (isRu) {
            "Этот формат шифрования ключа не поддерживается. Сохраните ключ в PKCS#8 или без пароля."
        } else {
            "This encrypted key format is not supported. Convert it to PKCS#8 or import an unencrypted key."
        }

        "at least" in lower -> if (isRu) {
            "Ключ RSA должен быть не короче 2048 бит."
        } else {
            "RSA keys must be at least 2048 bits."
        }

        "unsupported" in lower -> if (isRu) {
            "Этот тип или формат SSH-ключа не поддерживается. Поддерживаются Ed25519 и RSA."
        } else {
            "This SSH key type or format is not supported. Use Ed25519 or RSA."
        }

        "pem or openssh" in lower ||
            "encoding" in lower ||
            "malformed" in lower ||
            "invalid" in lower ||
            "truncated" in lower ||
            "unexpected" in lower ||
            "overflowing" in lower ||
            "safe limit" in lower -> if (isRu) {
            "Файл не похож на корректный закрытый SSH-ключ."
        } else {
            "The file does not look like a valid SSH private key."
        }

        else -> fallback
    }
}

private fun copyPublicKeyToClipboard(context: Context, publicKeyOpenSsh: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("SSH Public Key", publicKeyOpenSsh))
}
