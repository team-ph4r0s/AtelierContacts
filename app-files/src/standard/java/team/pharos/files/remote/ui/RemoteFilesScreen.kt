package team.pharos.files.remote.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.files.remote.HostKeyVerificationResult
import team.pharos.files.remote.RemoteAuditAdapter
import team.pharos.files.remote.RemoteAuthMode
import team.pharos.files.remote.RemoteClientFactory
import team.pharos.files.remote.RemoteConnectionStore
import team.pharos.files.remote.RemoteEntry
import team.pharos.files.remote.RemoteErrorCode
import team.pharos.files.remote.RemoteOpResult
import team.pharos.files.remote.RemotePathSanitizer
import team.pharos.files.remote.RemoteProfile
import team.pharos.files.remote.RemoteProtocol
import team.pharos.files.remote.RemoteSecret
import team.pharos.files.remote.RemoteSecretResult
import team.pharos.files.remote.RemoteStorageClient
import team.pharos.files.remote.SshKeyManager
import team.pharos.files.remote.TofuHostKeyStore

private val IconPlateSize = 40.dp
private val FileIconSize = 20.dp
private val SmallIconSize = 18.dp
private val RowSlotSpacing = 14.dp
private val RowVerticalPadding = 10.dp
private val ListBottomPadding = 88.dp
private const val MIME_ANY = "*/*"
private const val MAX_NAME_LENGTH = 120
private const val PROGRESS_ANIM_DURATION_MS = 120
private const val PROGRESS_THROTTLE_INTERVAL_NS = 80_000_000L
private const val PROGRESS_THROTTLE_BYTE_DELTA = 64L * 1024L

@Volatile
private var cachedDateFormatterState: CachedDateFormatter? = null

private class CachedDateFormatter(
    val locale: Locale,
    val zoneId: ZoneId,
    val formatter: DateTimeFormatter
)

private fun getCachedDateFormatter(locale: Locale, zoneId: ZoneId): DateTimeFormatter {
    val current = cachedDateFormatterState
    if (current != null && current.locale == locale && current.zoneId == zoneId) {
        return current.formatter
    }
    return DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale)
        .withZone(zoneId)
        .also { created ->
            cachedDateFormatterState = CachedDateFormatter(locale, zoneId, created)
        }
}

internal class TransferProgressThrottler(
    private val minIntervalNs: Long = PROGRESS_THROTTLE_INTERVAL_NS,
    private val minByteDelta: Long = PROGRESS_THROTTLE_BYTE_DELTA
) {
    private var lastUpdateNs = 0L
    private var lastReportedBytes = -1L

    fun shouldReport(transferredBytes: Long, totalBytes: Long): Boolean {
        if (transferredBytes <= 0L) {
            return false
        }
        val nowNs = System.nanoTime()
        if (totalBytes > 0L && transferredBytes >= totalBytes) {
            lastReportedBytes = transferredBytes
            lastUpdateNs = nowNs
            return true
        }
        val elapsedNs = nowNs - lastUpdateNs
        val delta = transferredBytes - lastReportedBytes
        val percentStep = if (totalBytes > 0L) (totalBytes / 100L).coerceAtLeast(1L) else Long.MAX_VALUE
        if (lastReportedBytes < 0L || elapsedNs >= minIntervalNs || delta >= minByteDelta || delta >= percentStep) {
            lastReportedBytes = transferredBytes
            lastUpdateNs = nowNs
            return true
        }
        return false
    }
}

internal fun closeClientAsync(client: RemoteStorageClient?) {
    if (client == null) return
    Dispatchers.IO.dispatch(
        EmptyCoroutineContext,
        Runnable {
            try {
                client.close()
            } catch (_: Throwable) {
                // Best-effort close on cancellation or dispose.
            }
        }
    )
}

/**
 * Executes [operation] against a freshly created [RemoteStorageClient] on [Dispatchers.IO].
 * Guarantees both `client.close()` and `secret.wipe()` execute in `finally`, and closes
 * any in-flight client off the cancelling thread if the coroutine is cancelled.
 */
internal suspend fun <T> executeWithRemoteClient(
    profile: RemoteProfile,
    connectionStore: RemoteConnectionStore,
    sshKeyManager: SshKeyManager,
    tofuStore: TofuHostKeyStore,
    auditAdapter: RemoteAuditAdapter,
    onClientCreated: ((RemoteStorageClient) -> Unit)? = null,
    onClientCleared: ((RemoteStorageClient?) -> Unit)? = null,
    operation: (RemoteStorageClient) -> RemoteOpResult<T>
): RemoteOpResult<T> = withContext(Dispatchers.IO) {
    var secret: RemoteSecret? = null
    var client: RemoteStorageClient? = null
    var cancelHandle: DisposableHandle? = null
    try {
        if (profile.authMode != RemoteAuthMode.GUEST) {
            when (val secretResult = connectionStore.getSecret(profile.id)) {
                is RemoteSecretResult.Success -> secret = secretResult.secret
                is RemoteSecretResult.NotFound -> secret = null
                is RemoteSecretResult.KeyInvalidated -> {
                    return@withContext RemoteOpResult.Failure(
                        RemoteErrorCode.AUTH_FAILED,
                        secretResult.message
                    )
                }
                is RemoteSecretResult.CorruptedOrTampered -> {
                    return@withContext RemoteOpResult.Failure(
                        RemoteErrorCode.AUTH_FAILED,
                        secretResult.message
                    )
                }
            }
        }

        currentCoroutineContext().ensureActive()
        val created = RemoteClientFactory.create(
            profile = profile,
            secret = secret,
            sshKeyManager = sshKeyManager,
            tofuStore = tofuStore,
            auditAdapter = auditAdapter
        )
        client = created
        onClientCreated?.invoke(created)
        cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                closeClientAsync(created)
            }
        }
        currentCoroutineContext().ensureActive()
        operation(created)
    } finally {
        cancelHandle?.dispose()
        onClientCleared?.invoke(client)
        try {
            client?.close()
        } catch (_: Throwable) {
            // Best-effort close.
        }
        secret?.wipe()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemoteFilesScreen(
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    val scope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()
    val isRu = isRussianLocale()
    val configuration = LocalConfiguration.current
    val locale = ConfigurationCompat.getLocales(configuration).get(0) ?: Locale.getDefault()
    val zoneId = remember(configuration) { ZoneId.systemDefault() }
    val dateFormatter = remember(locale, zoneId) {
        getCachedDateFormatter(locale, zoneId)
    }

    val connectionStore = remember(appContext) { RemoteConnectionStore(appContext) }
    val sshKeyManager = remember(appContext) { SshKeyManager(appContext) }
    val tofuStore = remember(appContext) { TofuHostKeyStore.fromContext(appContext) }
    val auditAdapter = remember(appContext) { RemoteAuditAdapter.create(appContext) }

    var profiles by remember { mutableStateOf<List<RemoteProfile>>(emptyList()) }
    var profilesLoaded by remember { mutableStateOf(false) }
    var activeProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var connectingProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var currentPath by remember { mutableStateOf("/") }
    var entries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isDeletingProfile by remember { mutableStateOf(false) }
    var pinningHostKey by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var transferStatus by remember { mutableStateOf<String?>(null) }
    var transferBytes by remember { mutableLongStateOf(0L) }
    var transferTotalBytes by remember { mutableLongStateOf(-1L) }

    val operationGeneration = remember { AtomicLong(0L) }
    val activeClientRef = remember { AtomicReference<RemoteStorageClient?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    var showSshKeysSheet by remember { mutableStateOf(false) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var profileToDelete by remember { mutableStateOf<RemoteProfile?>(null) }

    var showNewFolderDialog by remember { mutableStateOf(false) }
    var entryToRename by remember { mutableStateOf<RemoteEntry?>(null) }
    var entryToDelete by remember { mutableStateOf<RemoteEntry?>(null) }
    var pendingDownloadEntry by remember { mutableStateOf<RemoteEntry?>(null) }

    var pendingChallenge by remember { mutableStateOf<HostKeyVerificationResult?>(null) }
    var pendingRetryAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun cancelActiveOperation() {
        operationGeneration.incrementAndGet()
        val jobToCancel = activeJob
        activeJob = null
        val clientToClose = activeClientRef.getAndSet(null)
        isLoading = false
        isRefreshing = false
        connectingProfile = null
        transferStatus = null
        transferBytes = 0L
        transferTotalBytes = -1L
        jobToCancel?.cancel()
        closeClientAsync(clientToClose)
    }

    DisposableEffect(Unit) {
        onDispose {
            operationGeneration.incrementAndGet()
            val jobToCancel = activeJob
            activeJob = null
            val clientToClose = activeClientRef.getAndSet(null)
            jobToCancel?.cancel()
            closeClientAsync(clientToClose)
        }
    }

    fun startOperationGeneration(): Long {
        val gen = operationGeneration.incrementAndGet()
        activeJob = null
        return gen
    }

    fun bindClientCallbacks(gen: Long): Pair<(RemoteStorageClient) -> Unit, (RemoteStorageClient?) -> Unit> {
        val onCreated: (RemoteStorageClient) -> Unit = { client ->
            if (gen == operationGeneration.get()) {
                activeClientRef.set(client)
            } else {
                runCatching { client.close() }
            }
        }
        val onCleared: (RemoteStorageClient?) -> Unit = { client ->
            if (client != null) {
                activeClientRef.compareAndSet(client, null)
            }
        }
        return onCreated to onCleared
    }

    fun reloadProfiles() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { connectionStore.listProfiles() }.getOrElse { emptyList() }
            }
            profiles = loaded
            profilesLoaded = true
        }
    }

    LaunchedEffect(connectionStore) {
        reloadProfiles()
    }

    fun handleHostKeyChallenge(
        verification: HostKeyVerificationResult,
        retryAction: () -> Unit
    ) {
        haptics.warning()
        pendingRetryAction = retryAction
        pendingChallenge = verification
    }

    fun listDirectory(
        profile: RemoteProfile,
        targetPath: String,
        pullRefresh: Boolean = false
    ) {
        if (isLoading || isRefreshing) return
        val safePath = runCatching { RemotePathSanitizer.normalize(targetPath) }.getOrDefault("/")
        val gen = startOperationGeneration()
        val (onCreated, onCleared) = bindClientCallbacks(gen)
        if (pullRefresh) {
            isRefreshing = true
        } else {
            isLoading = true
        }
        if (activeProfile == null) {
            connectingProfile = profile
        }
        errorMessage = null
        transferStatus = if (activeProfile == null) {
            if (isRu) "Подключение к «${profile.label}»…" else "Connecting to '${profile.label}'…"
        } else {
            null
        }
        transferBytes = 0L
        transferTotalBytes = -1L
        activeJob = scope.launch {
            try {
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = onCreated,
                    onClientCleared = onCleared
                ) { client ->
                    client.list(safePath)
                }
                if (gen != operationGeneration.get()) return@launch
                isLoading = false
                isRefreshing = false
                connectingProfile = null
                transferStatus = null
                when (result) {
                    is RemoteOpResult.Success -> {
                        activeProfile = profile
                        currentPath = safePath
                        entries = result.value
                            .distinctBy { it.path }
                            .sortedWith(
                                compareByDescending<RemoteEntry> { it.isDirectory }
                                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                            )
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        handleHostKeyChallenge(result.verification) {
                            listDirectory(profile, safePath, pullRefresh = false)
                        }
                    }

                    is RemoteOpResult.Failure -> {
                        activeProfile = profile
                        haptics.warning()
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == operationGeneration.get()) {
                    isLoading = false
                    isRefreshing = false
                    connectingProfile = null
                    transferStatus = null
                    activeJob = null
                }
            }
        }
    }

    fun runUploadUri(profile: RemoteProfile, dirPath: String, uri: Uri) {
        if (isLoading || isRefreshing) return
        val gen = startOperationGeneration()
        val (onCreated, onCleared) = bindClientCallbacks(gen)
        val throttler = TransferProgressThrottler()
        isLoading = true
        errorMessage = null
        transferBytes = 0L
        transferTotalBytes = -1L
        transferStatus = if (isRu) "Загрузка файла…" else "Uploading file…"
        activeJob = scope.launch {
            val jobContext = coroutineContext
            try {
                val (displayName, resolvedSize) = withContext(Dispatchers.IO) {
                    resolveUploadMetadata(appContext, uri)
                }
                if (gen != operationGeneration.get()) return@launch
                transferTotalBytes = resolvedSize
                val safeName = SafFileHelper.sanitizeFileName(displayName, fallback = "upload.bin")
                val targetPath = try {
                    RemotePathSanitizer.join(dirPath, safeName)
                } catch (_: IllegalArgumentException) {
                    isLoading = false
                    transferStatus = null
                    transferBytes = 0L
                    transferTotalBytes = -1L
                    errorMessage = if (isRu) "Недопустимое имя файла." else "Invalid file name."
                    return@launch
                }
                transferStatus = if (isRu) "Загрузка «$safeName»…" else "Uploading '$safeName'…"
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = onCreated,
                    onClientCleared = onCleared
                ) { client ->
                    try {
                        val stream = appContext.contentResolver.openInputStream(uri)
                            ?: return@executeWithRemoteClient RemoteOpResult.Failure(
                                RemoteErrorCode.IO_ERROR,
                                if (isRu) "Не удалось открыть выбранный файл." else "Unable to open selected file."
                            )
                        stream.use { input ->
                            client.upload(
                                remotePath = targetPath,
                                input = input,
                                sizeBytes = resolvedSize,
                                onProgress = { transferred ->
                                    jobContext.ensureActive()
                                    if (gen == operationGeneration.get() &&
                                        throttler.shouldReport(transferred, resolvedSize)
                                    ) {
                                        transferBytes = transferred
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
                            if (isRu) "Ошибка чтения файла." else "Failed to read selected file."
                        )
                    }
                }
                if (gen != operationGeneration.get()) return@launch
                isLoading = false
                transferStatus = null
                transferBytes = 0L
                transferTotalBytes = -1L
                when (result) {
                    is RemoteOpResult.Success -> {
                        haptics.confirm()
                        onStatusMessage(
                            if (isRu) {
                                "Файл «$safeName» загружен на «${profile.label}»"
                            } else {
                                "Uploaded '$safeName' to '${profile.label}'"
                            }
                        )
                        listDirectory(profile, dirPath)
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        handleHostKeyChallenge(result.verification) {
                            runUploadUri(profile, dirPath, uri)
                        }
                    }

                    is RemoteOpResult.Failure -> {
                        haptics.warning()
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == operationGeneration.get()) {
                    isLoading = false
                    transferStatus = null
                    transferBytes = 0L
                    transferTotalBytes = -1L
                    activeJob = null
                }
            }
        }
    }

    fun runDownloadToUri(profile: RemoteProfile, entry: RemoteEntry, uri: Uri) {
        if (isLoading || isRefreshing) return
        val gen = startOperationGeneration()
        val (onCreated, onCleared) = bindClientCallbacks(gen)
        val throttler = TransferProgressThrottler()
        val expectedSize = entry.sizeBytes.takeIf { it > 0L } ?: -1L
        isLoading = true
        errorMessage = null
        transferBytes = 0L
        transferTotalBytes = expectedSize
        transferStatus = if (isRu) "Скачивание «${entry.name}»…" else "Downloading '${entry.name}'…"
        activeJob = scope.launch {
            val jobContext = coroutineContext
            try {
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = onCreated,
                    onClientCleared = onCleared
                ) { client ->
                    try {
                        SafFileHelper.openTruncatedOutputStream(appContext.contentResolver, uri).use { out ->
                            client.download(
                                remotePath = entry.path,
                                output = out,
                                onProgress = { transferred ->
                                    jobContext.ensureActive()
                                    if (gen == operationGeneration.get() &&
                                        throttler.shouldReport(transferred, expectedSize)
                                    ) {
                                        transferBytes = transferred
                                    }
                                }
                            )
                        }
                    } catch (_: SecurityException) {
                        RemoteOpResult.Failure(
                            RemoteErrorCode.PERMISSION_DENIED,
                            if (isRu) "Нет доступа для сохранения файла." else "Permission denied writing file."
                        )
                    } catch (_: IOException) {
                        RemoteOpResult.Failure(
                            RemoteErrorCode.IO_ERROR,
                            if (isRu) "Не удалось сохранить файл." else "Failed to write destination file."
                        )
                    }
                }
                if (gen != operationGeneration.get()) return@launch
                isLoading = false
                transferStatus = null
                transferBytes = 0L
                transferTotalBytes = -1L
                when (result) {
                    is RemoteOpResult.Success -> {
                        haptics.confirm()
                        onStatusMessage(
                            if (isRu) {
                                "Файл «${entry.name}» сохранён на устройство"
                            } else {
                                "Saved '${entry.name}' to device"
                            }
                        )
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        handleHostKeyChallenge(result.verification) {
                            runDownloadToUri(profile, entry, uri)
                        }
                    }

                    is RemoteOpResult.Failure -> {
                        haptics.warning()
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == operationGeneration.get()) {
                    isLoading = false
                    transferStatus = null
                    transferBytes = 0L
                    transferTotalBytes = -1L
                    activeJob = null
                }
            }
        }
    }

    fun runMkdir(profile: RemoteProfile, dirPath: String, folderName: String) {
        if (isLoading || isRefreshing) return
        val targetPath = try {
            RemotePathSanitizer.join(dirPath, folderName)
        } catch (_: IllegalArgumentException) {
            errorMessage = if (isRu) "Недопустимое имя папки." else "Invalid folder name."
            return
        }
        val gen = startOperationGeneration()
        val (onCreated, onCleared) = bindClientCallbacks(gen)
        isLoading = true
        errorMessage = null
        transferBytes = 0L
        transferTotalBytes = -1L
        activeJob = scope.launch {
            try {
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = onCreated,
                    onClientCleared = onCleared
                ) { client ->
                    client.mkdir(targetPath)
                }
                if (gen != operationGeneration.get()) return@launch
                isLoading = false
                when (result) {
                    is RemoteOpResult.Success -> {
                        haptics.confirm()
                        onStatusMessage(if (isRu) "Папка создана" else "Folder created")
                        listDirectory(profile, dirPath)
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        handleHostKeyChallenge(result.verification) {
                            runMkdir(profile, dirPath, folderName)
                        }
                    }

                    is RemoteOpResult.Failure -> {
                        haptics.warning()
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == operationGeneration.get()) {
                    isLoading = false
                    activeJob = null
                }
            }
        }
    }

    fun runRename(profile: RemoteProfile, entry: RemoteEntry, newName: String) {
        if (isLoading || isRefreshing) return
        val parentDir = runCatching { RemotePathSanitizer.parent(entry.path) }.getOrDefault(currentPath)
        val destinationPath = try {
            RemotePathSanitizer.join(parentDir, newName)
        } catch (_: IllegalArgumentException) {
            errorMessage = if (isRu) "Недопустимое имя." else "Invalid name."
            return
        }
        val gen = startOperationGeneration()
        val (onCreated, onCleared) = bindClientCallbacks(gen)
        isLoading = true
        errorMessage = null
        transferBytes = 0L
        transferTotalBytes = -1L
        activeJob = scope.launch {
            try {
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = onCreated,
                    onClientCleared = onCleared
                ) { client ->
                    client.rename(entry.path, destinationPath)
                }
                if (gen != operationGeneration.get()) return@launch
                isLoading = false
                when (result) {
                    is RemoteOpResult.Success -> {
                        haptics.confirm()
                        onStatusMessage(if (isRu) "Переименовано" else "Renamed")
                        listDirectory(profile, currentPath)
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        handleHostKeyChallenge(result.verification) {
                            runRename(profile, entry, newName)
                        }
                    }

                    is RemoteOpResult.Failure -> {
                        haptics.warning()
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == operationGeneration.get()) {
                    isLoading = false
                    activeJob = null
                }
            }
        }
    }

    fun runDelete(profile: RemoteProfile, entry: RemoteEntry) {
        if (isLoading || isRefreshing) return
        val gen = startOperationGeneration()
        val (onCreated, onCleared) = bindClientCallbacks(gen)
        isLoading = true
        errorMessage = null
        transferBytes = 0L
        transferTotalBytes = -1L
        activeJob = scope.launch {
            try {
                val result = executeWithRemoteClient(
                    profile = profile,
                    connectionStore = connectionStore,
                    sshKeyManager = sshKeyManager,
                    tofuStore = tofuStore,
                    auditAdapter = auditAdapter,
                    onClientCreated = onCreated,
                    onClientCleared = onCleared
                ) { client ->
                    client.delete(entry.path, entry.isDirectory)
                }
                if (gen != operationGeneration.get()) return@launch
                isLoading = false
                when (result) {
                    is RemoteOpResult.Success -> {
                        haptics.warning()
                        onStatusMessage(if (isRu) "Удалено" else "Deleted")
                        listDirectory(profile, currentPath)
                    }

                    is RemoteOpResult.HostKeyChallenge -> {
                        handleHostKeyChallenge(result.verification) {
                            runDelete(profile, entry)
                        }
                    }

                    is RemoteOpResult.Failure -> {
                        haptics.warning()
                        errorMessage = localizedRemoteErrorMessage(result.code, isRu)
                    }
                }
            } finally {
                if (gen == operationGeneration.get()) {
                    isLoading = false
                    activeJob = null
                }
            }
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val profile = activeProfile ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            runUploadUri(profile, currentPath, uri)
        }
    }

    val downloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MIME_ANY)
    ) { uri ->
        val profile = activeProfile
        val entry = pendingDownloadEntry
        pendingDownloadEntry = null
        if (uri != null && profile != null && entry != null) {
            runDownloadToUri(profile, entry, uri)
        }
    }

    BackHandler(enabled = activeProfile != null || connectingProfile != null) {
        if (connectingProfile != null) {
            cancelActiveOperation()
            return@BackHandler
        }
        val profile = activeProfile ?: return@BackHandler
        if (isLoading || isRefreshing) {
            cancelActiveOperation()
            return@BackHandler
        }
        if (currentPath != "/" && currentPath != profile.basePath) {
            val parent = runCatching { RemotePathSanitizer.parent(currentPath) }.getOrDefault("/")
            listDirectory(profile, parent)
        } else {
            cancelActiveOperation()
            activeProfile = null
            entries = emptyList()
            errorMessage = null
        }
    }

    val connectedProfile = activeProfile
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = PharosSpacing.screenHorizontal)
    ) {
        if (connectedProfile == null) {
            RemoteProfilesListView(
                profiles = profiles,
                profilesLoaded = profilesLoaded,
                connectingProfile = connectingProfile,
                isBusy = isLoading || isRefreshing || isDeletingProfile,
                isRu = isRu,
                onAddConnection = {
                    if (isLoading || isRefreshing || isDeletingProfile) return@RemoteProfilesListView
                    haptics.tick()
                    editingProfile = null
                    showEditorSheet = true
                },
                onOpenSshKeys = {
                    haptics.tick()
                    showSshKeysSheet = true
                },
                onConnectProfile = { profile ->
                    if (isLoading || isRefreshing || isDeletingProfile) return@RemoteProfilesListView
                    haptics.tick()
                    entries = emptyList()
                    errorMessage = null
                    listDirectory(profile, profile.basePath)
                },
                onCancelConnect = {
                    haptics.tick()
                    cancelActiveOperation()
                },
                onEditProfile = { profile ->
                    if (isLoading || isRefreshing || isDeletingProfile) return@RemoteProfilesListView
                    haptics.tick()
                    editingProfile = profile
                    showEditorSheet = true
                },
                onDeleteProfile = { profile ->
                    if (isLoading || isRefreshing || isDeletingProfile) return@RemoteProfilesListView
                    haptics.tick()
                    profileToDelete = profile
                }
            )
        } else {
            RemoteBrowserView(
                profile = connectedProfile,
                currentPath = currentPath,
                entries = entries,
                isLoading = isLoading,
                isRefreshing = isRefreshing,
                transferStatus = transferStatus,
                transferBytes = transferBytes,
                transferTotalBytes = transferTotalBytes,
                errorMessage = errorMessage,
                isRu = isRu,
                locale = locale,
                dateFormatter = dateFormatter,
                onDisconnect = {
                    haptics.tick()
                    cancelActiveOperation()
                    activeProfile = null
                    entries = emptyList()
                    errorMessage = null
                },
                onCancelOperation = {
                    haptics.tick()
                    cancelActiveOperation()
                    onStatusMessage(if (isRu) "Операция отменена" else "Operation cancelled")
                },
                onNavigateUp = {
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    val parent = runCatching { RemotePathSanitizer.parent(currentPath) }.getOrDefault("/")
                    listDirectory(connectedProfile, parent)
                },
                onRefresh = {
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    listDirectory(connectedProfile, currentPath, pullRefresh = true)
                },
                onOpenDirectory = { dir ->
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    listDirectory(connectedProfile, dir.path)
                },
                onNewFolder = {
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    showNewFolderDialog = true
                },
                onUploadFile = {
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    uploadLauncher.launch(arrayOf(MIME_ANY))
                },
                onDownloadFile = { fileEntry ->
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    pendingDownloadEntry = fileEntry
                    downloadLauncher.launch(SafFileHelper.sanitizeFileName(fileEntry.name))
                },
                onRenameEntry = { entry ->
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    entryToRename = entry
                },
                onDeleteEntry = { entry ->
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    haptics.tick()
                    entryToDelete = entry
                },
                onRetry = {
                    if (isLoading || isRefreshing) return@RemoteBrowserView
                    listDirectory(connectedProfile, currentPath)
                }
            )
        }
    }

    if (showSshKeysSheet) {
        SshKeyManagerSheet(
            sshKeyManager = sshKeyManager,
            onDismiss = { showSshKeysSheet = false },
            onStatusMessage = onStatusMessage
        )
    }

    if (showEditorSheet) {
        RemoteConnectionEditorSheet(
            existingProfile = editingProfile,
            connectionStore = connectionStore,
            sshKeyManager = sshKeyManager,
            tofuStore = tofuStore,
            auditAdapter = auditAdapter,
            onSaved = { saved ->
                showEditorSheet = false
                editingProfile = null
                reloadProfiles()
                if (activeProfile?.id == saved.id) {
                    activeProfile = saved
                }
            },
            onDismiss = {
                showEditorSheet = false
                editingProfile = null
            },
            onStatusMessage = onStatusMessage
        )
    }

    val deleteProfileTarget = profileToDelete
    if (deleteProfileTarget != null) {
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = {
                Text(
                    text = if (isRu) "Удалить подключение?" else "Delete connection?",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = if (isRu) {
                            "Подключение «${deleteProfileTarget.label}» и сохранённые данные для входа будут удалены. Файлы на сервере не затронуты."
                        } else {
                            "Connection '${deleteProfileTarget.label}' and its saved login details will be removed. Files on the server are not affected."
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isDeletingProfile) return@Button
                        isDeletingProfile = true
                        profileToDelete = null
                        scope.launch {
                            try {
                                val deleteResult = withContext(Dispatchers.IO) {
                                    runCatching { connectionStore.deleteProfile(deleteProfileTarget.id) }
                                }
                                deleteResult.onSuccess {
                                    haptics.warning()
                                    reloadProfiles()
                                    onStatusMessage(
                                        if (isRu) "Подключение удалено" else "Connection removed"
                                    )
                                }.onFailure {
                                    haptics.warning()
                                    onStatusMessage(
                                        if (isRu) "Не удалось удалить подключение" else "Could not remove connection"
                                    )
                                }
                            } finally {
                                isDeletingProfile = false
                            }
                        }
                    },
                    enabled = !isDeletingProfile,
                    colors = ButtonDefaults.buttonColors(containerColor = PharosTheme.colors.danger),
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
                    onClick = { profileToDelete = null },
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

    if (showNewFolderDialog && connectedProfile != null) {
        RemoteNameInputDialog(
            title = if (isRu) "Новая папка" else "New folder",
            label = if (isRu) "Имя папки" else "Folder name",
            initialValue = "",
            confirmLabel = if (isRu) "Создать" else "Create",
            isRu = isRu,
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name ->
                showNewFolderDialog = false
                runMkdir(connectedProfile, currentPath, name)
            }
        )
    }

    val renameTarget = entryToRename
    if (renameTarget != null && connectedProfile != null) {
        RemoteNameInputDialog(
            title = if (isRu) "Переименовать" else "Rename",
            label = if (isRu) "Новое имя" else "New name",
            initialValue = renameTarget.name,
            confirmLabel = if (isRu) "Сохранить" else "Rename",
            isRu = isRu,
            onDismiss = { entryToRename = null },
            onConfirm = { newName ->
                entryToRename = null
                runRename(connectedProfile, renameTarget, newName)
            }
        )
    }

    val deleteEntryTarget = entryToDelete
    if (deleteEntryTarget != null && connectedProfile != null) {
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = {
                Text(
                    text = if (deleteEntryTarget.isDirectory) {
                        if (isRu) "Удалить папку?" else "Delete folder?"
                    } else {
                        if (isRu) "Удалить файл?" else "Delete file?"
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = if (deleteEntryTarget.isDirectory) {
                            if (isRu) {
                                "Папка «${deleteEntryTarget.name}» будет безвозвратно удалена с сервера «${connectedProfile.label}»."
                            } else {
                                "Folder '${deleteEntryTarget.name}' will be permanently deleted from '${connectedProfile.label}'."
                            }
                        } else {
                            if (isRu) {
                                "Файл «${deleteEntryTarget.name}» будет безвозвратно удалён с сервера «${connectedProfile.label}»."
                            } else {
                                "File '${deleteEntryTarget.name}' will be permanently deleted from '${connectedProfile.label}'."
                            }
                        }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isLoading || isRefreshing) return@Button
                        entryToDelete = null
                        runDelete(connectedProfile, deleteEntryTarget)
                    },
                    enabled = !isLoading && !isRefreshing,
                    colors = ButtonDefaults.buttonColors(containerColor = PharosTheme.colors.danger),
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
                    onClick = { entryToDelete = null },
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

    val challenge = pendingChallenge
    if (challenge != null) {
        TofuPromptDialog(
            verification = challenge,
            onTrustUnknown = { unknown ->
                if (pinningHostKey) return@TofuPromptDialog
                pinningHostKey = true
                val retry = pendingRetryAction
                pendingChallenge = null
                pendingRetryAction = null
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
                        retry?.invoke()
                    }.onFailure {
                        val msg = if (isRu) {
                            "Не удалось сохранить ключ сервера."
                        } else {
                            "Could not save server key."
                        }
                        errorMessage = msg
                        if (activeProfile == null) {
                            onStatusMessage(msg)
                        }
                    }
                }
            },
            onReplaceMismatch = { mismatch ->
                if (pinningHostKey) return@TofuPromptDialog
                pinningHostKey = true
                val retry = pendingRetryAction
                pendingChallenge = null
                pendingRetryAction = null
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
                        retry?.invoke()
                    }.onFailure {
                        val msg = if (isRu) {
                            "Не удалось обновить ключ сервера."
                        } else {
                            "Could not update server key."
                        }
                        errorMessage = msg
                        if (activeProfile == null) {
                            onStatusMessage(msg)
                        }
                    }
                }
            },
            onCancel = {
                pendingChallenge = null
                pendingRetryAction = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteProfilesListView(
    profiles: List<RemoteProfile>,
    profilesLoaded: Boolean,
    connectingProfile: RemoteProfile?,
    isBusy: Boolean,
    isRu: Boolean,
    onAddConnection: () -> Unit,
    onOpenSshKeys: () -> Unit,
    onConnectProfile: (RemoteProfile) -> Unit,
    onCancelConnect: () -> Unit,
    onEditProfile: (RemoteProfile) -> Unit,
    onDeleteProfile: (RemoteProfile) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = PharosSpacing.sm, bottom = ListBottomPadding),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
    ) {
        if (!profilesLoaded) {
            item(key = "remote_profiles_loading", contentType = "loading") {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        } else if (profiles.isNotEmpty()) {
            item(key = "remote_profiles_actions", contentType = "actions") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Button(
                        onClick = onAddConnection,
                        enabled = !isBusy,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = if (isRu) "Добавить сервер" else "Add server",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenSshKeys,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = if (isRu) "SSH-ключи" else "SSH Keys",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (connectingProfile != null) {
            item(key = "remote_connecting_banner", contentType = "connecting_banner") {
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
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                        ) {
                            Text(
                                text = if (isRu) {
                                    "Подключение к «${connectingProfile.label}»…"
                                } else {
                                    "Connecting to '${connectingProfile.label}'…"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onCancelConnect,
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
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        if (profilesLoaded && profiles.isEmpty()) {
            item(key = "remote_profiles_empty", contentType = "empty") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.Cloud,
                        title = if (isRu) "Нет сетевых подключений" else "No network connections",
                        description = if (isRu) {
                            "Добавьте сервер SFTP, FTPS, WebDAV или SMB для просмотра и обмена файлами."
                        } else {
                            "Add an SFTP, FTPS, WebDAV, or SMB server to browse and transfer files."
                        },
                        actionLabel = if (isRu) "Добавить сервер" else "Add server",
                        onAction = onAddConnection
                    )
                    OutlinedButton(
                        onClick = onOpenSshKeys,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(SmallIconSize)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                        Text(
                            text = if (isRu) "SSH-ключи" else "SSH Keys",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        } else if (profilesLoaded) {
            item(key = "remote_profiles_section", contentType = "profiles_section") {
                PharosGroupedSection(
                    title = if (isRu) "Подключения" else "Connections"
                ) {
                    profiles.forEachIndexed { index, profile ->
                        key(profile.id) {
                            RemoteProfileRow(
                                profile = profile,
                                enabled = !isBusy,
                                isRu = isRu,
                                onConnect = { onConnectProfile(profile) },
                                onEdit = { onEditProfile(profile) },
                                onDelete = { onDeleteProfile(profile) }
                            )
                        }
                        if (index < profiles.lastIndex) {
                            PharosInsetDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteProfileRow(
    profile: RemoteProfile,
    enabled: Boolean,
    isRu: Boolean,
    onConnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val isUnencrypted = profile.protocol == RemoteProtocol.FTP ||
        (profile.protocol == RemoteProtocol.SMB && !profile.requireSmbEncryption)
    val accentColor = if (isUnencrypted) PharosTheme.colors.warning else MaterialTheme.colorScheme.primary
    val subtitle = remember(profile.host, profile.port) {
        "${profile.host}:${profile.port}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(enabled = enabled, role = Role.Button, onClick = onConnect)
            .padding(horizontal = PharosSpacing.md, vertical = RowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(IconPlateSize)
                .clip(RoundedCornerShape(PharosCornerRadius.control))
                .background(accentColor.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isUnencrypted) Icons.Rounded.LockOpen else Icons.Rounded.Dns,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(FileIconSize)
            )
        }

        Spacer(modifier = Modifier.width(RowSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            Text(
                text = profile.label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            TransportSecurityBadge(
                protocol = profile.protocol,
                requireSmbEncryption = profile.requireSmbEncryption,
                isRu = isRu
            )
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xs))

        Box(contentAlignment = Alignment.Center) {
            IconButton(
                onClick = { if (enabled) menuExpanded = true },
                enabled = enabled,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = if (isRu) "Действия" else "Actions"
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(if (isRu) "Подключиться" else "Connect") },
                    enabled = enabled,
                    onClick = {
                        menuExpanded = false
                        onConnect()
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (isRu) "Изменить" else "Edit") },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    enabled = enabled,
                    onClick = {
                        menuExpanded = false
                        onEdit()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isRu) "Удалить" else "Delete",
                            color = PharosTheme.colors.danger
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = PharosTheme.colors.danger
                        )
                    },
                    enabled = enabled,
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RemoteBrowserView(
    profile: RemoteProfile,
    currentPath: String,
    entries: List<RemoteEntry>,
    isLoading: Boolean,
    isRefreshing: Boolean,
    transferStatus: String?,
    transferBytes: Long,
    transferTotalBytes: Long,
    errorMessage: String?,
    isRu: Boolean,
    locale: Locale,
    dateFormatter: DateTimeFormatter,
    onDisconnect: () -> Unit,
    onCancelOperation: () -> Unit,
    onNavigateUp: () -> Unit,
    onRefresh: () -> Unit,
    onOpenDirectory: (RemoteEntry) -> Unit,
    onNewFolder: () -> Unit,
    onUploadFile: () -> Unit,
    onDownloadFile: (RemoteEntry) -> Unit,
    onRenameEntry: (RemoteEntry) -> Unit,
    onDeleteEntry: (RemoteEntry) -> Unit,
    onRetry: () -> Unit
) {
    val isBusy = isLoading || isRefreshing
    val headerSubtitle = remember(profile.host, profile.port) {
        "${profile.host}:${profile.port}"
    }
    val hasDeterminateProgress = isLoading && transferTotalBytes > 0L
    val targetFraction = if (hasDeterminateProgress) {
        (transferBytes.toFloat() / transferTotalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = PROGRESS_ANIM_DURATION_MS),
        label = "remote_transfer_progress"
    )
    val transferSizeLabel = remember(transferBytes, transferTotalBytes, locale) {
        when {
            transferTotalBytes > 0L -> {
                val done = SafFileHelper.formatFileSize(transferBytes, locale)
                val total = SafFileHelper.formatFileSize(transferTotalBytes, locale)
                val pct = ((transferBytes * 100L) / transferTotalBytes).coerceIn(0L, 100L)
                "$done / $total ($pct%)"
            }
            transferBytes > 0L -> SafFileHelper.formatFileSize(transferBytes, locale)
            else -> null
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Spacer(modifier = Modifier.height(PharosSpacing.xxs))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDisconnect,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = if (isRu) "Назад к списку серверов" else "Back to servers"
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = profile.label,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = headerSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TransportSecurityBadge(
                    protocol = profile.protocol,
                    requireSmbEncryption = profile.requireSmbEncryption,
                    isRu = isRu
                )
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isBusy,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = if (isRu) "Обновить" else "Refresh"
                )
            }
        }

        if (profile.protocol == RemoteProtocol.FTP) {
            PlaintextFtpWarningBanner(isRu = isRu)
        } else if (profile.protocol == RemoteProtocol.SMB && !profile.requireSmbEncryption) {
            SmbSigningOnlyNoticeBanner(isRu = isRu)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(PharosCornerRadius.chip),
            color = PharosTheme.colors.surfaceSubtle,
            border = BorderStroke(0.5.dp, PharosTheme.colors.hairline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .padding(horizontal = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onNavigateUp,
                    enabled = currentPath != "/" && !isBusy,
                    modifier = Modifier.defaultMinSize(
                        minWidth = PharosSpacing.minTouchTarget,
                        minHeight = PharosSpacing.minTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = if (isRu) "Уровень вверх" else "Up one level"
                    )
                }
                Text(
                    text = currentPath,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            OutlinedButton(
                onClick = onNewFolder,
                enabled = !isBusy,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.CreateNewFolder,
                    contentDescription = null,
                    modifier = Modifier.size(SmallIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = if (isRu) "Новая папка" else "New folder",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onUploadFile,
                enabled = !isBusy,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Outlined.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(SmallIconSize)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = if (isRu) "Загрузить файл" else "Upload file",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (isLoading) {
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)) {
                if (hasDeterminateProgress) {
                    LinearProgressIndicator(
                        progress = { animatedFraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = transferStatus ?: if (isRu) "Выполнение операции…" else "Working…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (transferSizeLabel != null) {
                            Text(
                                text = transferSizeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(
                        onClick = onCancelOperation,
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
            }
        } else if (transferStatus != null) {
            Text(
                text = transferStatus,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (errorMessage != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = PharosTheme.colors.danger.copy(alpha = 0.12f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(PharosSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRetry,
                        enabled = !isBusy,
                        modifier = Modifier.defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                    ) {
                        Text(
                            text = if (isRu) "Повтор" else "Retry",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (entries.isEmpty() && !isLoading && errorMessage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    PharosEmptyState(
                        icon = Icons.Rounded.Folder,
                        title = if (isRu) "Папка пуста" else "Folder is empty",
                        description = if (isRu) {
                            "Загрузите файл или создайте новую папку."
                        } else {
                            "Upload a file or create a new folder."
                        }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = ListBottomPadding)
                ) {
                    items(
                        items = entries,
                        key = { it.path },
                        contentType = { if (it.isDirectory) "remote_dir" else "remote_file" }
                    ) { entry ->
                        RemoteEntryRow(
                            entry = entry,
                            enabled = !isBusy,
                            isRu = isRu,
                            locale = locale,
                            dateFormatter = dateFormatter,
                            onTap = {
                                if (entry.isDirectory) {
                                    onOpenDirectory(entry)
                                } else {
                                    onDownloadFile(entry)
                                }
                            },
                            onDownload = { onDownloadFile(entry) },
                            onRename = { onRenameEntry(entry) },
                            onDelete = { onDeleteEntry(entry) }
                        )
                        PharosInsetDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteEntryRow(
    entry: RemoteEntry,
    enabled: Boolean,
    isRu: Boolean,
    locale: Locale,
    dateFormatter: DateTimeFormatter,
    onTap: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val subtitle = remember(entry.isDirectory, entry.sizeBytes, entry.modifiedAtMillis, isRu, locale, dateFormatter) {
        buildString {
            if (entry.isDirectory) {
                append(if (isRu) "Папка" else "Folder")
            } else {
                append(SafFileHelper.formatFileSize(entry.sizeBytes, locale))
            }
            if (entry.modifiedAtMillis > 0L) {
                val formattedDate = runCatching {
                    dateFormatter.format(Instant.ofEpochMilli(entry.modifiedAtMillis))
                }.getOrNull()
                if (!formattedDate.isNullOrBlank()) {
                    append(" • ")
                    append(formattedDate)
                }
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(enabled = enabled, role = Role.Button, onClick = onTap)
            .padding(horizontal = PharosSpacing.xxs, vertical = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(IconPlateSize)
                .clip(RoundedCornerShape(PharosCornerRadius.control))
                .background(
                    if (entry.isDirectory) {
                        PharosTheme.colors.accentSoft
                    } else {
                        PharosTheme.colors.surfaceSubtle
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (entry.isDirectory) {
                    Icons.Rounded.Folder
                } else {
                    Icons.AutoMirrored.Rounded.InsertDriveFile
                },
                contentDescription = null,
                tint = if (entry.isDirectory) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(FileIconSize)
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box {
            IconButton(
                onClick = { if (enabled) menuExpanded = true },
                enabled = enabled,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = if (isRu) "Действия" else "Actions"
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                if (!entry.isDirectory) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = if (isRu) "Скачать на устройство" else "Download to device",
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.FileDownload, contentDescription = null) },
                        enabled = enabled,
                        onClick = {
                            menuExpanded = false
                            onDownload()
                        }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isRu) "Переименовать" else "Rename",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                    enabled = enabled,
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (isRu) "Удалить" else "Delete",
                            color = PharosTheme.colors.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.DeleteOutline,
                            contentDescription = null,
                            tint = PharosTheme.colors.danger
                        )
                    },
                    enabled = enabled,
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun RemoteNameInputDialog(
    title: String,
    label: String,
    initialValue: String,
    confirmLabel: String,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val valueState = remember(initialValue) { mutableStateOf(initialValue) }
    var value by valueState
    var submitted by remember(initialValue) { mutableStateOf(false) }
    val trimmed = value.trim()
    val valid = trimmed.isNotEmpty() && SafFileHelper.isValidEntryName(trimmed, MAX_NAME_LENGTH)

    DisposableEffect(valueState) {
        onDispose { valueState.value = "" }
    }

    AlertDialog(
        onDismissRequest = {
            valueState.value = ""
            onDismiss()
        },
        title = {
            Text(
                text = title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(MAX_NAME_LENGTH) },
                    label = { Text(label) },
                    singleLine = true,
                    isError = value.isNotEmpty() && !valid,
                    modifier = Modifier.fillMaxWidth()
                )
                if (value.isNotEmpty() && !valid) {
                    Text(
                        text = if (isRu) {
                            "Недопустимое имя файла или папки."
                        } else {
                            "Invalid file or folder name."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.danger
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (submitted || !valid) return@Button
                    submitted = true
                    val submittedName = trimmed
                    valueState.value = ""
                    onConfirm(submittedName)
                },
                enabled = valid && !submitted,
                modifier = Modifier.defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
            ) {
                Text(
                    text = confirmLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    valueState.value = ""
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

private fun resolveUploadMetadata(context: Context, uri: Uri): Pair<String, Long> {
    var displayName: String? = null
    var sizeBytes = -1L
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0) {
                    displayName = cursor.getString(nameIdx)
                }
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                    sizeBytes = cursor.getLong(sizeIdx).takeIf { it >= 0L } ?: -1L
                }
            }
        }
    }
    val safeName = displayName?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')
        ?: "upload.bin"
    return safeName to sizeBytes
}

internal fun localizedRemoteErrorMessage(code: RemoteErrorCode, isRu: Boolean): String = when (code) {
    RemoteErrorCode.AUTH_FAILED -> if (isRu) {
        "Не удалось войти. Проверьте логин, пароль или ключ."
    } else {
        "Sign-in failed. Check your login, password, or key."
    }

    RemoteErrorCode.HOST_KEY_UNKNOWN -> if (isRu) {
        "Ключ сервера ещё не подтверждён. Повторите подключение и проверьте отпечаток."
    } else {
        "This server's key has not been verified yet. Reconnect to check its fingerprint."
    }

    RemoteErrorCode.HOST_KEY_MISMATCH -> if (isRu) {
        "Ключ сервера изменился — соединение остановлено для вашей защиты."
    } else {
        "The server's key changed — connection stopped for your protection."
    }

    RemoteErrorCode.PLAINTEXT_BLOCKED -> if (isRu) {
        "Незашифрованное подключение отключено в настройках профиля."
    } else {
        "Unencrypted connection is turned off in this profile's settings."
    }

    RemoteErrorCode.TLS_ERROR -> if (isRu) {
        "Не удалось установить защищённое соединение. Проверьте сертификат или шифрование сервера."
    } else {
        "Could not establish a secure connection. Check the server's certificate or encryption settings."
    }

    RemoteErrorCode.CONNECTION_FAILED -> if (isRu) {
        "Не удалось подключиться к серверу. Проверьте адрес, порт и интернет."
    } else {
        "Could not reach the server. Check the address, port, and network connection."
    }

    RemoteErrorCode.TIMEOUT -> if (isRu) {
        "Сервер не отвечает. Проверьте сеть и попробуйте ещё раз."
    } else {
        "The server did not respond in time. Check your connection and try again."
    }

    RemoteErrorCode.NOT_FOUND -> if (isRu) {
        "Файл или папка на сервере не найдены."
    } else {
        "File or folder was not found on the server."
    }

    RemoteErrorCode.PERMISSION_DENIED -> if (isRu) {
        "Нет прав для выполнения этого действия."
    } else {
        "You don't have permission for this action."
    }

    RemoteErrorCode.INVALID_PATH -> if (isRu) {
        "Указан недопустимый путь."
    } else {
        "The specified path is invalid."
    }

    RemoteErrorCode.UNSUPPORTED -> if (isRu) {
        "Сервер не поддерживает это действие."
    } else {
        "This server does not support that action."
    }

    RemoteErrorCode.SIZE_LIMIT_EXCEEDED -> if (isRu) {
        "Файл слишком большой для передачи."
    } else {
        "This file is too large to transfer."
    }

    RemoteErrorCode.IO_ERROR -> if (isRu) {
        "Ошибка при передаче данных. Попробуйте ещё раз."
    } else {
        "Transfer failed. Please try again."
    }
}
