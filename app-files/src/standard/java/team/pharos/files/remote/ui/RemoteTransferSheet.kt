package team.pharos.files.remote.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.DisposableEffect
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
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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
import team.pharos.files.remote.RemoteStorageClient
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.TofuHostKeyStore

private val ProgressSize = 18.dp
private val ProgressStroke = 2.dp
private val IconSize = 20.dp
private const val PROGRESS_ANIM_DURATION_MS = 120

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
    var profilesLoaded by remember { mutableStateOf(false) }
    var selectedProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var profileMenuExpanded by remember { mutableStateOf(false) }
    var targetDir by remember { mutableStateOf("/") }
    var uploading by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf(false) }
    var pinningHostKey by remember { mutableStateOf(false) }
    var bytesUploaded by remember { mutableLongStateOf(0L) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var hostChallenge by remember { mutableStateOf<HostKeyVerificationResult?>(null) }
    val uploadGeneration = remember { AtomicLong(0L) }
    val activeClientRef = remember { AtomicReference<RemoteStorageClient?>(null) }
    var uploadJob by remember { mutableStateOf<Job?>(null) }

    val fileSize = remember(localFile) {
        if (localFile.exists() && localFile.isFile) localFile.length().coerceAtLeast(0L) else 0L
    }
    val formattedFileSize = remember(fileSize, locale) {
        SafFileHelper.formatFileSize(fileSize, locale)
    }
    val safeFileName = remember(localFile) {
        SafFileHelper.sanitizeFileName(localFile.name, fallback = "upload.bin")
    }
    val selectedProfileDisplay = remember(selectedProfile) {
        selectedProfile?.let { "${it.label} (${protocolShortBadge(it.protocol)})" }.orEmpty()
    }
    val profileDisplayLabels = remember(profiles) {
        profiles.associate { it.id to "${it.label} (${protocolShortBadge(it.protocol)})" }
    }

    LaunchedEffect(connectionStore) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { connectionStore.listProfiles() }.getOrElse { emptyList() }
        }
        profiles = loaded
        profilesLoaded = true
        if (selectedProfile == null && loaded.isNotEmpty()) {
            selectedProfile = loaded.first()
            targetDir = loaded.first().basePath
        }
    }

    fun cancelUpload() {
        if (!uploading) {
            onDismiss()
            return
        }
        if (cancelling) return
        cancelling = true
        uploadGeneration.incrementAndGet()
        val jobToCancel = uploadJob
        uploadJob = null
        val clientToClose = activeClientRef.getAndSet(null)
        jobToCancel?.cancel()
        closeClientAsync(clientToClose)
        uploading = false
        cancelling = false
        bytesUploaded = 0L
        errorMessage = null
        haptics.tick()
        onStatusMessage(if (isRu) "Загрузка отменена" else "Upload cancelled")
    }

    DisposableEffect(Unit) {
        onDispose {
            uploadGeneration.incrementAndGet()
            val jobToCancel = uploadJob
            uploadJob = null
            val clientToClose = activeClientRef.getAndSet(null)
            jobToCancel?.cancel()
            closeClientAsync(clientToClose)
        }
    }

    fun startUpload(profile: RemoteProfile, directory: String) {
        if (uploading || cancelling || pinningHostKey) return
        if (!localFile.exists() || !localFile.isFile) {
            errorMessage = if (isRu) {
                "Файл на устройстве недоступен."
            } else {
                "The selected file is unavailable."
            }
            return
        }
        val remoteTargetPath = try {
            RemotePathSanitizer.join(directory.trim().ifEmpty { "/" }, safeFileName)
        } catch (_: IllegalArgumentException) {
            errorMessage = if (isRu) "Недопустимый путь назначения." else "Invalid destination path."
            return
        }

        val gen = uploadGeneration.incrementAndGet()
        val throttler = TransferProgressThrottler()
        uploading = true
        cancelling = false
        bytesUploaded = 0L
        errorMessage = null

        uploadJob = scope.launch {
            val jobContext = coroutineContext
            try {
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = { client ->
                        if (gen == uploadGeneration.get()) {
                            activeClientRef.set(client)
                        } else {
                            runCatching { client.close() }
                        }
                    },
                    onClientCleared = { client ->
                        if (client != null) {
                            activeClientRef.compareAndSet(client, null)
                        }
                    }
                ) { client ->
                    try {
                        localFile.inputStream().use { input ->
                            client.upload(
                                remotePath = remoteTargetPath,
                                input = input,
                                sizeBytes = fileSize,
                                onProgress = { transferred ->
                                    jobContext.ensureActive()
                                    if (gen == uploadGeneration.get() &&
                                        throttler.shouldReport(transferred, fileSize)
                                    ) {
                                        bytesUploaded = transferred
                                    }
                                }
                            )
                        }
                    } catch (_: SecurityException) {
                        RemoteOpResult.Failure(
                            RemoteErrorCode.PERMISSION_DENIED,
                            if (isRu) "Нет доступа к выбранному файлу." else "Permission denied reading file."
                        )
                    } catch (_: IOException) {
                        RemoteOpResult.Failure(
                            RemoteErrorCode.IO_ERROR,
                            if (isRu) "Не удалось прочитать файл с устройства." else "Could not read the file from this device."
                        )
                    }
                }
                if (gen != uploadGeneration.get()) return@launch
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
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == uploadGeneration.get()) {
                    uploading = false
                    uploadJob = null
                }
            }
        }
    }

    val previewTargetPath = remember(targetDir, safeFileName) {
        runCatching { RemotePathSanitizer.join(targetDir.trim().ifEmpty { "/" }, safeFileName) }
            .getOrNull()
    }
    val previewTargetLabel = remember(previewTargetPath, isRu) {
        previewTargetPath?.let { path ->
            if (isRu) "Путь на сервере: $path" else "Server path: $path"
        }
    }
    val targetFraction = if (uploading && fileSize > 0L) {
        (bytesUploaded.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = PROGRESS_ANIM_DURATION_MS),
        label = "remote_sheet_upload_progress"
    )
    val progressLabel = remember(bytesUploaded, fileSize, formattedFileSize, locale) {
        val uploadedText = SafFileHelper.formatFileSize(bytesUploaded, locale)
        if (fileSize > 0L) {
            val pct = ((bytesUploaded * 100L) / fileSize).coerceIn(0L, 100L)
            "$uploadedText / $formattedFileSize ($pct%)"
        } else {
            uploadedText
        }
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
                    text = if (isRu) "Загрузить в сеть" else "Upload to Network",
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
                        text = formattedFileSize,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!profilesLoaded) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (profiles.isEmpty()) {
                Text(
                    text = if (isRu) {
                        "Нет сохранённых подключений. Сначала добавьте сервер во вкладке «Сеть»."
                    } else {
                        "No saved network connections. Add a server in the Network tab first."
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
                        value = selectedProfileDisplay,
                        onValueChange = {},
                        readOnly = true,
                        enabled = !uploading,
                        label = { Text(if (isRu) "Сервер" else "Server") },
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
                                        text = profileDisplayLabels[profile.id] ?: profile.label,
                                        maxLines = 2,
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

                val activeProfile = selectedProfile
                if (activeProfile != null) {
                    TransportSecurityBadge(
                        protocol = activeProfile.protocol,
                        requireSmbEncryption = activeProfile.requireSmbEncryption,
                        isRu = isRu
                    )
                    if (activeProfile.protocol == RemoteProtocol.FTP) {
                        PlaintextFtpWarningBanner(isRu = isRu)
                    } else if (activeProfile.protocol == RemoteProtocol.SMB && !activeProfile.requireSmbEncryption) {
                        SmbSigningOnlyNoticeBanner(isRu = isRu)
                    }
                }

                val targetDirInvalid = targetDir.isNotBlank() && previewTargetPath == null
                OutlinedTextField(
                    value = targetDir,
                    onValueChange = { targetDir = it.take(MAX_PATH_LENGTH) },
                    label = { Text(if (isRu) "Папка на сервере" else "Folder on server") },
                    placeholder = { Text("/") },
                    isError = targetDirInvalid,
                    supportingText = if (targetDirInvalid) {
                        {
                            Text(
                                text = if (isRu) {
                                    "Недопустимый путь папки на сервере."
                                } else {
                                    "Invalid server folder path."
                                }
                            )
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    enabled = !uploading,
                    modifier = Modifier.fillMaxWidth()
                )

                if (previewTargetLabel != null) {
                    Text(
                        text = previewTargetLabel,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (uploading) {
                Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                    if (fileSize > 0L) {
                        LinearProgressIndicator(
                            progress = { animatedFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        text = progressLabel,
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

            if (profilesLoaded && profiles.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.defaultMinSize(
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
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    TextButton(
                        onClick = { cancelUpload() },
                        enabled = !cancelling,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
                    ) {
                        Text(
                            text = if (uploading) {
                                if (isRu) "Отменить" else "Cancel upload"
                            } else {
                                if (isRu) "Отмена" else "Cancel"
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = {
                            if (uploading || cancelling || pinningHostKey) return@Button
                            val profile = selectedProfile ?: return@Button
                            startUpload(profile, targetDir)
                        },
                        enabled = profilesLoaded && !uploading && !cancelling && !pinningHostKey &&
                            selectedProfile != null && previewTargetPath != null,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(
                                minWidth = PharosSpacing.minTouchTarget,
                                minHeight = PharosSpacing.minTouchTarget
                            )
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
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    val challenge = hostChallenge
    if (challenge != null) {
        TofuPromptDialog(
            verification = challenge,
            onTrustUnknown = { unknown ->
                if (pinningHostKey || uploading) return@TofuPromptDialog
                pinningHostKey = true
                hostChallenge = null
                scope.launch {
                    val pinned = try {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                tofuStore.pin(
                                    host = unknown.host,
                                    port = unknown.port,
                                    algorithm = unknown.algorithm,
                                    fingerprintSha256 = unknown.fingerprintSha256
                                )
                            }
                        }
                    } finally {
                        pinningHostKey = false
                    }
                    pinned.onSuccess {
                        selectedProfile?.let { startUpload(it, targetDir) }
                    }.onFailure {
                        errorMessage = if (isRu) {
                            "Не удалось сохранить ключ сервера."
                        } else {
                            "Could not save server key."
                        }
                    }
                }
            },
            onReplaceMismatch = { mismatch ->
                if (pinningHostKey || uploading) return@TofuPromptDialog
                pinningHostKey = true
                hostChallenge = null
                scope.launch {
                    val replaced = try {
                        withContext(Dispatchers.IO) {
                            runCatching {
                                tofuStore.replacePin(
                                    host = mismatch.host,
                                    port = mismatch.port,
                                    algorithm = mismatch.algorithm,
                                    newFingerprintSha256 = mismatch.actualFingerprint
                                )
                            }
                        }
                    } finally {
                        pinningHostKey = false
                    }
                    replaced.onSuccess {
                        selectedProfile?.let { startUpload(it, targetDir) }
                    }.onFailure {
                        errorMessage = if (isRu) {
                            "Не удалось обновить ключ сервера."
                        } else {
                            "Could not update server key."
                        }
                    }
                }
            },
            onCancel = { hostChallenge = null }
        )
    }
}
