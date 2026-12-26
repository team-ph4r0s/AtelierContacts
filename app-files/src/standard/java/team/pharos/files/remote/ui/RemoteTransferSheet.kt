package team.pharos.files.remote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.HostKeyVerificationResult
import team.pharos.files.remote.MAX_PATH_LENGTH
import team.pharos.files.remote.RemoteAuditAdapter
import team.pharos.files.remote.RemoteConnectionStore
import team.pharos.files.remote.RemoteErrorCode
import team.pharos.files.remote.RemoteOpResult
import team.pharos.files.remote.RemotePathSanitizer
import team.pharos.files.remote.RemoteProfile
import team.pharos.files.remote.RemoteProtocol
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.TofuHostKeyStore

private val ProgressSize = 18.dp
private val ProgressStroke = 2.dp
private val IconSize = 20.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteTransferSheet(
    localFile: File,
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val isRu = isRussianLocale()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val connectionStore = remember(appContext) { RemoteConnectionStore(appContext) }
    val sshKeyManager = remember(appContext) { SshKeyManager(appContext) }
    val tofuStore = remember(appContext) { TofuHostKeyStore.fromContext(appContext) }
    val auditAdapter = remember(appContext) { RemoteAuditAdapter.create(appContext) }

    var profiles by remember { mutableStateOf<List<RemoteProfile>>(emptyList()) }
    var selectedProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var profileMenuExpanded by remember { mutableStateOf(false) }
    var targetDir by remember { mutableStateOf("/") }
    var uploading by remember { mutableStateOf(false) }
    var bytesUploaded by remember { mutableLongStateOf(0L) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hostChallenge by remember { mutableStateOf<HostKeyVerificationResult?>(null) }

    val fileSize = remember(localFile) {
        if (localFile.exists() && localFile.isFile) localFile.length().coerceAtLeast(0L) else 0L
    }
    val safeFileName = remember(localFile) {
        SafFileHelper.sanitizeFileName(localFile.name, fallback = "upload.bin")
    }

    LaunchedEffect(connectionStore) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { connectionStore.listProfiles() }.getOrElse { emptyList() }
        }
        profiles = loaded
        if (selectedProfile == null && loaded.isNotEmpty()) {
            selectedProfile = loaded.first()
            targetDir = loaded.first().basePath
        }
    }

    fun startUpload(profile: RemoteProfile, directory: String) {
        if (!localFile.exists() || !localFile.isFile) {
            errorMessage = if (isRu) {
                "Локальный файл недоступен."
            } else {
                "Local file is unavailable."
            }
            return
        }
        val remoteTargetPath = try {
            RemotePathSanitizer.join(directory.trim().ifEmpty { "/" }, safeFileName)
        } catch (error: IllegalArgumentException) {
            errorMessage = error.message
            return
        }

        uploading = true
        bytesUploaded = 0L
        errorMessage = null

        scope.launch {
            val result = executeWithRemoteClient(
                profile = profile,
                connectionStore = connectionStore,
                sshKeyManager = sshKeyManager,
                tofuStore = tofuStore,
                auditAdapter = auditAdapter
            ) { client ->
                try {
                    localFile.inputStream().use { input ->
                        client.upload(
                            remotePath = remoteTargetPath,
                            input = input,
                            sizeBytes = fileSize,
                            onProgress = { transferred ->
                                bytesUploaded = transferred
                            }
                        )
                    }
                } catch (_: IOException) {
                    RemoteOpResult.Failure(
                        RemoteErrorCode.IO_ERROR,
                        if (isRu) "Ошибка чтения локального файла." else "Failed to read local file."
                    )
                }
            }
            uploading = false
            when (result) {
                is RemoteOpResult.Success -> {
                    haptics.confirm()
                    onStatusMessage(
                        if (isRu) {
                            "Загружено на «${profile.label}»: $safeFileName"
                        } else {
                            "Uploaded to '${profile.label}': $safeFileName"
                        }
                    )
                    onDismiss()
                }

                is RemoteOpResult.HostKeyChallenge -> {
                    haptics.warning()
                    hostChallenge = result.verification
                }

                is RemoteOpResult.Failure -> {
                    haptics.warning()
                    errorMessage = result.message
                }
            }
        }
    }

    val previewTargetPath = remember(targetDir, safeFileName) {
        runCatching { RemotePathSanitizer.join(targetDir.trim().ifEmpty { "/" }, safeFileName) }
            .getOrNull()
    }

    ModalBottomSheet(
        onDismissRequest = { if (!uploading) onDismiss() },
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
                    imageVector = Icons.Outlined.UploadFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(IconSize)
                )
                Text(
                    text = if (isRu) "Загрузить на сервер" else "Upload to Remote",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(PharosCornerRadius.control),
                color = PharosTheme.colors.surfaceSubtle,
                border = BorderStroke(0.5.dp, PharosTheme.colors.hairline)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PharosSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = localFile.name,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = SafFileHelper.formatFileSize(fileSize, locale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (profiles.isEmpty()) {
                Text(
                    text = if (isRu) {
                        "Нет сохранённых подключений. Сначала добавьте сервер во вкладке «Удалённо»."
                    } else {
                        "No saved remote connections. Add a server in the Remote tab first."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                ExposedDropdownMenuBox(
                    expanded = profileMenuExpanded,
                    onExpandedChange = { if (!uploading) profileMenuExpanded = it }
                ) {
                    OutlinedTextField(
                        value = selectedProfile?.let {
                            "${it.label} (${protocolShortBadge(it.protocol)})"
                        } ?: "",
                        onValueChange = {},
                        readOnly = true,
                        enabled = !uploading,
                        label = { Text(if (isRu) "Сервер" else "Remote server") },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = profileMenuExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = profileMenuExpanded,
                        onDismissRequest = { profileMenuExpanded = false }
                    ) {
                        profiles.forEach { profile ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "${profile.label} (${protocolShortBadge(profile.protocol)})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                onClick = {
                                    selectedProfile = profile
                                    targetDir = profile.basePath
                                    profileMenuExpanded = false
                                    errorMessage = null
                                }
                            )
                        }
                    }
                }

                if (selectedProfile?.protocol == RemoteProtocol.FTP) {
                    PlaintextFtpWarningBanner(isRu = isRu)
                }

                OutlinedTextField(
                    value = targetDir,
                    onValueChange = { targetDir = it.take(MAX_PATH_LENGTH) },
                    label = { Text(if (isRu) "Целевая папка" else "Target directory") },
                    placeholder = { Text("/") },
                    singleLine = true,
                    enabled = !uploading,
                    modifier = Modifier.fillMaxWidth()
                )

                if (previewTargetPath != null) {
                    Text(
                        text = if (isRu) "Путь: $previewTargetPath" else "Destination: $previewTargetPath",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (uploading) {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                    if (fileSize > 0L) {
                        val fraction = (bytesUploaded.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        text = if (fileSize > 0L) {
                            "${SafFileHelper.formatFileSize(bytesUploaded, locale)} / " +
                                SafFileHelper.formatFileSize(fileSize, locale)
                        } else {
                            SafFileHelper.formatFileSize(bytesUploaded, locale)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

            Spacer(modifier = Modifier.height(PharosSpacing.xxs))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !uploading,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(text = if (isRu) "Отмена" else "Cancel")
                }

                Button(
                    onClick = {
                        val profile = selectedProfile ?: return@Button
                        startUpload(profile, targetDir)
                    },
                    enabled = !uploading && selectedProfile != null && previewTargetPath != null,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    if (uploading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(ProgressSize),
                            strokeWidth = ProgressStroke,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    }
                    Text(
                        text = if (isRu) "Загрузить" else "Upload",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    val challenge = hostChallenge
    if (challenge != null) {
        TofuPromptDialog(
            verification = challenge,
            onTrustUnknown = { unknown ->
                hostChallenge = null
                scope.launch {
                    val pinned = withContext(Dispatchers.IO) {
                        runCatching {
                            tofuStore.pin(
                                host = unknown.host,
                                port = unknown.port,
                                algorithm = unknown.algorithm,
                                fingerprintSha256 = unknown.fingerprintSha256
                            )
                        }
                    }
                    pinned.onSuccess {
                        selectedProfile?.let { startUpload(it, targetDir) }
                    }.onFailure { err ->
                        errorMessage = err.message
                    }
                }
            },
            onReplaceMismatch = { mismatch ->
                hostChallenge = null
                scope.launch {
                    val replaced = withContext(Dispatchers.IO) {
                        runCatching {
                            tofuStore.replacePin(
                                host = mismatch.host,
                                port = mismatch.port,
                                algorithm = mismatch.algorithm,
                                newFingerprintSha256 = mismatch.actualFingerprint
                            )
                        }
                    }
                    replaced.onSuccess {
                        selectedProfile?.let { startUpload(it, targetDir) }
                    }.onFailure { err ->
                        errorMessage = err.message
                    }
                }
            },
            onCancel = { hostChallenge = null }
        )
    }
}
