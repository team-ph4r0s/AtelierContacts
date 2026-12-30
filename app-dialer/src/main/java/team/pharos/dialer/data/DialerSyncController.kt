package team.pharos.dialer.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.dialer.BuildConfig
import team.pharos.sync.SyncProviderType
import team.pharos.sync.SyncState
import team.pharos.sync.SyncStatus
import team.pharos.sync.db.NetworkAuditLogEntity
import team.pharos.sync.db.SyncConflictEntity
import team.pharos.sync.db.SyncDao
import team.pharos.sync.db.SyncDatabase
import team.pharos.sync.db.SyncProviderConfigEntity
import team.pharos.sync.engine.SyncEngine
import team.pharos.sync.hlc.HlcStore
import team.pharos.sync.hlc.HybridLogicalClock
import team.pharos.sync.hlc.SharedPrefsHlcStore
import team.pharos.sync.model.SyncConflict
import team.pharos.sync.model.SyncEntity
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncFieldValue
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.network.PersistentNetworkAudit
import team.pharos.sync.providers.ProtonDriveSafBridge
import team.pharos.sync.ui.SyncSetupUiState

data class DialerBackupPayload(
    val speedDials: List<SpeedDialEntity> = emptyList(),
    val blocklist: List<BlocklistRuleEntity> = emptyList(),
    val recordingRules: List<RecordingRuleEntity> = emptyList()
)

/**
 * Coordinates local `PHAR02` encrypted backup export/import, SAF folder bridge sync,
 * network audit log access, and [SyncSetupUiState] assembly for PharosDialer.
 *
 * Offline builds (`BuildConfig.FLAVOR == "offline"`) never expose or invoke network
 * sync providers; only local encrypted archives and user-selected SAF folders are allowed.
 */
class DialerSyncController(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val databaseProvider: () -> SyncDatabase = {
        SyncDatabase.getInstance(context.applicationContext)
    },
    private val hlcStore: HlcStore = SharedPrefsHlcStore(context.applicationContext)
) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val isOfflineFlavor: Boolean
        get() = BuildConfig.FLAVOR == FLAVOR_OFFLINE

    val isGoogleDriveOAuthConfigured: Boolean
        get() = !isOfflineFlavor && BuildConfig.PHAROS_GDRIVE_CLIENT_ID.isNotBlank()

    val isYandexDiskOAuthConfigured: Boolean
        get() = !isOfflineFlavor && BuildConfig.PHAROS_YANDEX_CLIENT_ID.isNotBlank()

    fun exportEncryptedBackup(
        speedDials: List<SpeedDialEntity>,
        blocklist: List<BlocklistRuleEntity>,
        recordingRules: List<RecordingRuleEntity>,
        passphrase: CharArray
    ): ByteArray {
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            require(passphraseCopy.isNotEmpty()) {
                localized("Введите парольную фразу", "Passphrase must not be empty")
            }
            val json = encodeRulesSnapshot(speedDials, blocklist, recordingRules)
            plainBytes = json.toByteArray(Charsets.UTF_8)
            require(plainBytes.size.toLong() <= MAX_VAULT_BYTES) {
                localized(
                    "Размер резервной копии превышает допустимый предел",
                    "Backup payload exceeds maximum allowed size"
                )
            }
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun importEncryptedBackup(bytes: ByteArray, passphrase: CharArray): DialerBackupPayload {
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            require(bytes.isNotEmpty()) {
                localized("Файл резервной копии пуст", "Encrypted backup is empty")
            }
            require(bytes.size.toLong() <= MAX_VAULT_BYTES) {
                localized(
                    "Размер резервной копии превышает допустимый предел",
                    "Encrypted backup exceeds maximum allowed size"
                )
            }
            require(passphraseCopy.isNotEmpty()) {
                localized("Введите парольную фразу", "Passphrase must not be empty")
            }
            if (!hasPhar02Header(bytes)) {
                throw DecryptionAuthException(
                    localized(
                        "Неподдерживаемый формат резервной копии",
                        "Unsupported backup format"
                    )
                )
            }
            plainBytes = PharosVaultStream.decryptBytes(bytes, passphraseCopy)
            val json = String(plainBytes, Charsets.UTF_8)
            decodeRulesSnapshot(json)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun exportToSaf(
        uri: Uri,
        speedDials: List<SpeedDialEntity>,
        blocklist: List<BlocklistRuleEntity>,
        recordingRules: List<RecordingRuleEntity>,
        passphrase: CharArray
    ): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var encryptedBytes = ByteArray(0)
        try {
            encryptedBytes = exportEncryptedBackup(
                speedDials = speedDials,
                blocklist = blocklist,
                recordingRules = recordingRules,
                passphrase = passphraseCopy
            )
            val resolver = appContext.contentResolver
            val outputStream = try {
                SafFileHelper.openTruncatedOutputStream(resolver, uri)
            } catch (error: IOException) {
                return@withContext Result.failure(
                    IOException(
                        localized(
                            "Не удалось открыть выбранный файл для записи",
                            "Unable to open destination file"
                        ),
                        error
                    )
                )
            }

            outputStream.use { stream ->
                stream.write(encryptedBytes)
                stream.flush()
            }
            Result.success(speedDials.size + blocklist.size + recordingRules.size)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            encryptedBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun importFromSaf(
        uri: Uri,
        passphrase: CharArray
    ): Result<DialerBackupPayload> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var rawBytes = ByteArray(0)
        try {
            val resolver = appContext.contentResolver
            val inputStream = resolver.openInputStream(uri)
                ?: return@withContext Result.failure(
                    IOException(
                        localized(
                            "Не удалось открыть выбранный файл",
                            "Unable to open selected file"
                        )
                    )
                )

            rawBytes = inputStream.use(::readBoundedBytes)
            val payload = importEncryptedBackup(rawBytes, passphraseCopy)
            Result.success(payload)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        } finally {
            rawBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun observeAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): Flow<List<NetworkAuditEntry>> {
        val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
        return syncDao().observeAuditLog(safeLimit).map { rows ->
            rows.map(NetworkAuditLogEntity::toAuditEntry)
        }
    }

    suspend fun loadAuditEntries(limit: Int = DEFAULT_AUDIT_LIMIT): List<NetworkAuditEntry> =
        withContext(ioDispatcher) {
            val safeLimit = limit.coerceIn(1, MAX_AUDIT_LIMIT)
            syncDao().getRecentAuditLog(safeLimit).map(NetworkAuditLogEntity::toAuditEntry)
        }

    suspend fun clearAuditLog(): Int = withContext(ioDispatcher) {
        PersistentNetworkAudit.getOrCreate(appContext).clear()
        syncDao().clearAuditLog()
    }

    fun getSavedProvider(): SyncProviderType? {
        val raw = prefs.getString(KEY_PROVIDER_TYPE, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return parseAllowedProvider(raw)
    }

    fun saveProvider(provider: SyncProviderType?) {
        val safeProvider = when {
            provider == null || provider == SyncProviderType.SYSTEM_LOCAL -> null
            isOfflineFlavor && provider != SyncProviderType.PROTON_DRIVE_BRIDGE -> null
            else -> provider
        }
        prefs.edit {
            if (safeProvider == null) {
                remove(KEY_PROVIDER_TYPE)
            } else {
                putString(KEY_PROVIDER_TYPE, safeProvider.name)
            }
        }
    }

    fun getSavedSafFolderUri(): Uri? {
        val raw = prefs.getString(KEY_SAF_FOLDER_URI, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveSafFolderUri(uri: Uri?) {
        val previous = getSavedSafFolderUri()
        if (previous != null && previous != uri) {
            runCatching { ProtonDriveSafBridge.releaseFolderPermission(appContext, previous) }
        }

        if (uri == null) {
            prefs.edit {
                remove(KEY_SAF_FOLDER_URI)
                if (getSavedProvider() == SyncProviderType.PROTON_DRIVE_BRIDGE) {
                    remove(KEY_PROVIDER_TYPE)
                }
            }
            return
        }

        runCatching { ProtonDriveSafBridge.persistFolderPermission(appContext, uri) }
        prefs.edit {
            putString(KEY_SAF_FOLDER_URI, uri.toString())
            putString(KEY_PROVIDER_TYPE, SyncProviderType.PROTON_DRIVE_BRIDGE.name)
        }
    }

    fun isWifiOnly(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY, true)

    fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit { putBoolean(KEY_WIFI_ONLY, wifiOnly) }
    }

    fun isChargingOnly(): Boolean = prefs.getBoolean(KEY_CHARGING_ONLY, false)

    fun setChargingOnly(chargingOnly: Boolean) {
        prefs.edit { putBoolean(KEY_CHARGING_ONLY, chargingOnly) }
    }

    fun getLastSyncEpochMillis(): Long = prefs.getLong(KEY_LAST_SYNC_MILLIS, 0L)

    fun saveLastSyncEpochMillis(epochMillis: Long) {
        prefs.edit { putLong(KEY_LAST_SYNC_MILLIS, epochMillis.coerceAtLeast(0L)) }
    }

    fun getLastSnapshotHash(): String? =
        prefs.getString(KEY_LAST_SNAPSHOT_HASH, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun saveLastSnapshotHash(hash: String?) {
        val cleaned = hash?.trim()?.takeIf { it.isNotEmpty() }
        prefs.edit {
            if (cleaned == null) {
                remove(KEY_LAST_SNAPSHOT_HASH)
            } else {
                putString(KEY_LAST_SNAPSHOT_HASH, cleaned)
            }
        }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val created = "pharos-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        prefs.edit { putString(KEY_DEVICE_ID, created) }
        return created
    }

    suspend fun buildSyncSetupUiState(
        passphraseConfigured: Boolean = false,
        pendingChanges: Int = 0,
        isBusy: Boolean = false,
        inlineError: String? = null
    ): SyncSetupUiState = withContext(ioDispatcher) {
        val dao = syncDao()
        val storedConfig = runCatchingCancellable { dao.getProviderConfig(APP_ID) }.getOrNull()
        val conflicts = runCatchingCancellable { dao.countConflicts(APP_ID) }.getOrDefault(0)

        val configuredProvider = getSavedProvider()
            ?: storedConfig
                ?.takeIf { it.enabled }
                ?.let { parseAllowedProvider(it.providerType) }

        val lastSyncMillis = maxOf(getLastSyncEpochMillis(), storedConfig?.lastSyncMillis ?: 0L)
        val lastHash = getLastSnapshotHash() ?: storedConfig?.lastSnapshotHash
        val safUri = getSavedSafFolderUri()

        val statusProvider = configuredProvider ?: SyncProviderType.SYSTEM_LOCAL
        val statusState = when {
            configuredProvider == null -> SyncState.UNCONFIGURED
            isBusy -> SyncState.SYNCING
            !inlineError.isNullOrBlank() -> SyncState.FAILED
            lastSyncMillis > 0L -> SyncState.SUCCEEDED
            else -> SyncState.IDLE
        }

        val remoteEndpoint = when (configuredProvider) {
            SyncProviderType.PROTON_DRIVE_BRIDGE -> safUri?.lastPathSegment
            SyncProviderType.WEBDAV -> storedConfig?.remoteEndpoint
            SyncProviderType.GOOGLE_DRIVE -> null
            SyncProviderType.YANDEX_DISK -> null
            SyncProviderType.SYSTEM_LOCAL, null -> null
        }

        SyncSetupUiState(
            status = SyncStatus(
                provider = statusProvider,
                state = statusState,
                lastSyncEpochMillis = lastSyncMillis.takeIf { it > 0L },
                pendingChanges = pendingChanges.coerceAtLeast(0),
                errorMessage = inlineError
            ),
            enabled = configuredProvider != null,
            activeProvider = configuredProvider,
            remoteEndpoint = remoteEndpoint,
            lastSnapshotHash = lastHash,
            passphraseConfigured = passphraseConfigured,
            autoSyncWifiOnly = isWifiOnly(),
            autoSyncChargingOnly = isChargingOnly(),
            conflictCount = conflicts,
            isBusy = isBusy,
            inlineError = inlineError
        )
    }

    suspend fun syncWithSafBridge(
        speedDials: List<SpeedDialEntity>,
        blocklist: List<BlocklistRuleEntity>,
        recordingRules: List<RecordingRuleEntity>,
        passphrase: CharArray
    ): Pair<SyncResult, DialerBackupPayload> = withContext(ioDispatcher) {
        val localPayload = DialerBackupPayload(
            speedDials = speedDials,
            blocklist = blocklist,
            recordingRules = recordingRules
        )
        val passphraseCopy = passphrase.copyOf()
        try {
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped(
                    localizedPassphraseRequired()
                ) to localPayload
            }

            val folderUri = getSavedSafFolderUri()
                ?: return@withContext SyncResult.Skipped(
                    localizedFolderNotSelected()
                ) to localPayload

            if (!ProtonDriveSafBridge.hasPersistedPermission(appContext, folderUri)) {
                return@withContext SyncResult.Failure(
                    message = localizedStorageError(),
                    requiresReauth = true,
                    reason = SyncFailureReason.STORAGE_ERROR
                ) to localPayload
            }

            val deviceId = getOrCreateDeviceId()
            val clock = HybridLogicalClock(deviceId)
            runCatchingCancellable { hlcStore.load(APP_ID) }.getOrNull()?.let { persisted ->
                clock.seed(persisted)
            }
            val localEntities = toSyncEntities(localPayload, clock)

            val bridge = ProtonDriveSafBridge(
                context = appContext,
                treeUri = folderUri,
                ioDispatcher = ioDispatcher
            )
            val engine = SyncEngine(
                appId = APP_ID,
                deviceId = deviceId,
                clock = clock,
                hlcStore = hlcStore
            )

            val (rawResult, mergedEntities) = engine.synchronize(
                localEntities = localEntities,
                remoteStorage = bridge,
                passphraseProvider = { passphraseCopy.copyOf() }
            )

            when (rawResult) {
                is SyncResult.Success -> {
                    val mergedPayload = fromSyncEntities(mergedEntities)
                    val now = System.currentTimeMillis()
                    saveLastSyncEpochMillis(now)
                    if (!rawResult.snapshotHash.isNullOrBlank()) {
                        saveLastSnapshotHash(rawResult.snapshotHash)
                    }
                    if (rawResult.conflicts.isNotEmpty()) {
                        runCatchingCancellable {
                            syncDao().upsertConflicts(
                                rawResult.conflicts.map { it.toEntity(APP_ID) }
                            )
                        }
                    }
                    persistSafConfigCheckpoint(
                        folderUri = folderUri,
                        lastSyncMillis = now,
                        snapshotHash = rawResult.snapshotHash
                    )
                    rawResult to mergedPayload
                }

                is SyncResult.Failure -> mapSyncFailure(rawResult) to localPayload
                is SyncResult.Skipped -> mapSyncSkipped(rawResult) to localPayload
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = localized(
                    "Доступ к папке отозван. Выберите папку синхронизации снова.",
                    "Folder access was removed. Choose the sync folder again."
                ),
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to localPayload
        } catch (_: Exception) {
            SyncResult.Failure(
                message = localizedDefaultSyncFailure(),
                reason = SyncFailureReason.UNKNOWN
            ) to localPayload
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    private fun mapSyncFailure(failure: SyncResult.Failure): SyncResult.Failure {
        val message = when (failure.reason) {
            SyncFailureReason.AUTH_FAILED -> localized(
                "Неверная парольная фраза. Попробуйте снова.",
                "Incorrect sync passphrase. Please try again."
            )
            SyncFailureReason.CORRUPT_SNAPSHOT -> localized(
                "Файл резервной копии повреждён или нечитаем.",
                "The backup file could not be read or appears damaged."
            )
            SyncFailureReason.APP_MISMATCH -> localized(
                "Эта резервная копия создана другим приложением.",
                "This backup belongs to a different app."
            )
            SyncFailureReason.UPLOAD_FAILED -> localized(
                "Не удалось сохранить резервную копию в папку синхронизации.",
                "Couldn't save your encrypted backup to the sync folder."
            )
            SyncFailureReason.REAUTH_REQUIRED -> localized(
                "Войдите снова, чтобы продолжить синхронизацию.",
                "Sign in again to continue syncing."
            )
            SyncFailureReason.NETWORK_ERROR -> localized(
                "Не удалось связаться с сервисом синхронизации. Проверьте подключение и попробуйте снова.",
                "Couldn't reach the sync service. Check your connection and try again."
            )
            SyncFailureReason.STORAGE_ERROR -> localizedStorageError()
            SyncFailureReason.UNKNOWN -> sanitizeUnknownFailureMessage(failure.message)
        }
        return failure.copy(message = message)
    }

    private fun mapSyncSkipped(skipped: SyncResult.Skipped): SyncResult.Skipped {
        val raw = skipped.reason.trim()
        val lower = raw.lowercase(Locale.ROOT)
        val message = when {
            raw.isEmpty() ||
                TECHNICAL_JARGON_REGEX.containsMatchIn(raw) ||
                !SyncErrorFormatter.isSafeUserMessage(raw) -> localized(
                "Синхронизация пропущена",
                "Sync skipped"
            )
            "passphrase" in lower -> localizedPassphraseRequired()
            "folder" in lower && "not selected" in lower -> localizedFolderNotSelected()
            else -> raw
        }
        return if (message == skipped.reason) skipped else skipped.copy(reason = message)
    }

    private fun sanitizeUnknownFailureMessage(raw: String): String =
        Companion.sanitizeUnknownFailureMessage(raw, isRussian = isRussianLocale())

    private suspend fun persistSafConfigCheckpoint(
        folderUri: Uri,
        lastSyncMillis: Long,
        snapshotHash: String?
    ) {
        runCatchingCancellable {
            val dao = syncDao()
            val existing = dao.getProviderConfig(APP_ID)
            val resolvedHash = snapshotHash?.trim()?.takeIf { it.isNotEmpty() }
                ?: getLastSnapshotHash()
                ?: existing?.lastSnapshotHash
            if (existing != null &&
                existing.providerType == SyncProviderType.PROTON_DRIVE_BRIDGE.name &&
                existing.safTreeUri == folderUri.toString() &&
                existing.enabled
            ) {
                dao.updateSyncCheckpoint(
                    appId = APP_ID,
                    lastSyncMillis = lastSyncMillis,
                    lastSnapshotHash = resolvedHash
                )
            } else {
                dao.upsertProviderConfig(
                    SyncProviderConfigEntity(
                        appId = APP_ID,
                        providerType = SyncProviderType.PROTON_DRIVE_BRIDGE.name,
                        enabled = true,
                        remoteEndpoint = folderUri.lastPathSegment,
                        safTreeUri = folderUri.toString(),
                        autoSyncWifiOnly = isWifiOnly(),
                        autoSyncChargingOnly = isChargingOnly(),
                        intervalMinutes = existing?.intervalMinutes ?: DEFAULT_INTERVAL_MINUTES,
                        lastSyncMillis = lastSyncMillis,
                        lastSnapshotHash = resolvedHash
                    )
                )
            }
        }
    }

    private fun parseAllowedProvider(raw: String): SyncProviderType? {
        val parsed = SyncProviderType.entries.firstOrNull { it.name == raw } ?: return null
        if (parsed == SyncProviderType.SYSTEM_LOCAL) return null
        if (isOfflineFlavor && parsed != SyncProviderType.PROTON_DRIVE_BRIDGE) return null
        return parsed
    }

    private fun syncDao(): SyncDao = databaseProvider().syncDao()

    private fun readBoundedBytes(stream: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_VAULT_BYTES) {
                throw IOException(
                    localized(
                        "Размер резервной копии превышает допустимый предел",
                        "Encrypted backup exceeds maximum allowed size"
                    )
                )
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun localizedPassphraseRequired(): String = localized(
        "Для синхронизации нужна парольная фраза",
        "Sync passphrase is required"
    )

    private fun localizedFolderNotSelected(): String = localized(
        "Папка синхронизации не выбрана",
        "Sync folder is not selected"
    )

    private fun localizedStorageError(): String = localized(
        "Нет доступа к папке. Выберите папку синхронизации снова.",
        "Folder access is missing. Choose the sync folder again."
    )

    private fun localizedDefaultSyncFailure(): String = localized(
        "Не удалось завершить синхронизацию. Попробуйте снова.",
        "Sync didn't finish. Please try again."
    )

    private fun isRussianLocale(): Boolean =
        Locale.getDefault().language == "ru"

    private fun localized(ru: String, en: String): String =
        if (isRussianLocale()) ru else en

    companion object {
        const val APP_ID = "dialer"
        const val MIN_PASSPHRASE_LENGTH = 8
        const val DEFAULT_AUDIT_LIMIT = 200
        const val MAX_AUDIT_LIMIT = 500
        const val MAX_VAULT_BYTES = 16L * 1024L * 1024L
        const val SCHEMA_VERSION = 1

        private const val FLAVOR_OFFLINE = "offline"
        private const val IO_BUFFER_BYTES = 8 * 1024
        private const val DEFAULT_INTERVAL_MINUTES = 60
        private val TECHNICAL_JARGON_REGEX = Regex(
            "\\b(SAF|OAuth|E2EE|HLC|PHAR02|SQLite|Exception|Throwable|IOException)\\b",
            RegexOption.IGNORE_CASE
        )

        internal fun sanitizeUnknownFailureMessage(
            raw: String,
            isRussian: Boolean = Locale.getDefault().language == "ru"
        ): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() ||
                TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed) ||
                !SyncErrorFormatter.isSafeUserMessage(trimmed)
            ) {
                return if (isRussian) {
                    "Не удалось завершить синхронизацию. Попробуйте снова."
                } else {
                    "Sync didn't finish. Please try again."
                }
            }
            return trimmed
        }
        private const val MAX_SNAPSHOT_CHARS = 16 * 1024 * 1024
        private const val MAX_DEPTH = 16
        private const val MAX_RULES_PER_SECTION = 10_000
        private const val HEX_CHARS = "0123456789abcdef"
        private const val UTF8_BOM = '\uFEFF'
        private val PHAR02_MAGIC = "PHAR02".toByteArray(Charsets.US_ASCII)

        private const val ENTITY_TYPE_SPEED_DIAL = "speed_dial"
        private const val ENTITY_TYPE_BLOCKLIST = "blocklist_rule"
        private const val ENTITY_TYPE_RECORDING_RULE = "recording_rule"

        private const val PREFS_NAME = "pharos_dialer_sync_prefs"
        private const val KEY_PROVIDER_TYPE = "provider_type"
        private const val KEY_SAF_FOLDER_URI = "saf_folder_uri"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHARGING_ONLY = "charging_only"
        private const val KEY_LAST_SYNC_MILLIS = "last_sync_millis"
        private const val KEY_LAST_SNAPSHOT_HASH = "last_snapshot_hash"
        private const val KEY_DEVICE_ID = "device_id"

        fun encodeRulesSnapshot(
            speedDials: List<SpeedDialEntity>,
            blocklist: List<BlocklistRuleEntity>,
            recordingRules: List<RecordingRuleEntity>
        ): String {
            require(speedDials.size <= MAX_RULES_PER_SECTION) { "Too many speed dial entries" }
            require(blocklist.size <= MAX_RULES_PER_SECTION) { "Too many blocklist entries" }
            require(recordingRules.size <= MAX_RULES_PER_SECTION) { "Too many recording rule entries" }

            val estimatedSize = 128 +
                speedDials.size * 96 +
                blocklist.size * 160 +
                recordingRules.size * 128
            val sb = StringBuilder(estimatedSize)
            sb.append('{')
            writeKey(sb, "schemaVersion", comma = false)
            sb.append(SCHEMA_VERSION)

            writeKey(sb, "speedDials", comma = true)
            sb.append('[')
            speedDials.forEachIndexed { index, item ->
                if (index > 0) sb.append(',')
                writeSpeedDial(sb, item)
            }
            sb.append(']')

            writeKey(sb, "blocklist", comma = true)
            sb.append('[')
            blocklist.forEachIndexed { index, rule ->
                if (index > 0) sb.append(',')
                writeBlocklistRule(sb, rule)
            }
            sb.append(']')

            writeKey(sb, "recordingRules", comma = true)
            sb.append('[')
            recordingRules.forEachIndexed { index, rule ->
                if (index > 0) sb.append(',')
                writeRecordingRule(sb, rule)
            }
            sb.append(']')

            sb.append('}')
            return sb.toString()
        }

        fun decodeRulesSnapshot(json: String): DialerBackupPayload {
            val cleaned = if (json.isNotEmpty() && json[0] == UTF8_BOM) json.substring(1) else json
            require(cleaned.isNotBlank()) { "Rules snapshot JSON is empty" }
            require(cleaned.length <= MAX_SNAPSHOT_CHARS) {
                "Rules snapshot JSON exceeds maximum allowed length"
            }
            val reader = SnapshotJsonReader(cleaned)
            reader.skipWhitespace()
            val payload = reader.readSnapshot(depth = 1)
            reader.skipWhitespace()
            require(reader.isAtEnd()) { "Unexpected trailing content at position ${reader.pos}" }
            return payload
        }

        private fun hasPhar02Header(bytes: ByteArray): Boolean {
            if (bytes.size < PHAR02_MAGIC.size) return false
            for (index in PHAR02_MAGIC.indices) {
                if (bytes[index] != PHAR02_MAGIC[index]) return false
            }
            return true
        }

        private fun toSyncEntities(
            payload: DialerBackupPayload,
            clock: HybridLogicalClock
        ): List<SyncEntity> {
            val entities = ArrayList<SyncEntity>(
                payload.speedDials.size + payload.blocklist.size + payload.recordingRules.size
            )

            for (entry in payload.speedDials) {
                val hlc = clock.tick().toString()
                entities.add(
                    SyncEntity(
                        entityId = "$ENTITY_TYPE_SPEED_DIAL:${entry.slot}",
                        entityType = ENTITY_TYPE_SPEED_DIAL,
                        fields = mapOf(
                            "slot" to SyncFieldValue(entry.slot.toString(), hlc),
                            "phoneNumber" to SyncFieldValue(entry.phoneNumber, hlc),
                            "displayName" to SyncFieldValue(entry.displayName, hlc)
                        ),
                        updatedHlc = hlc
                    )
                )
            }

            for (rule in payload.blocklist) {
                val hlc = clock.tick().toString()
                val stableId = if (rule.id != 0L) {
                    rule.id.toString()
                } else {
                    "${rule.isAllowlist}:${rule.matchType}:${rule.pattern}"
                }
                entities.add(
                    SyncEntity(
                        entityId = "$ENTITY_TYPE_BLOCKLIST:$stableId",
                        entityType = ENTITY_TYPE_BLOCKLIST,
                        fields = mapOf(
                            "id" to SyncFieldValue(rule.id.toString(), hlc),
                            "pattern" to SyncFieldValue(rule.pattern, hlc),
                            "matchType" to SyncFieldValue(rule.matchType, hlc),
                            "label" to SyncFieldValue(rule.label, hlc),
                            "isAllowlist" to SyncFieldValue(rule.isAllowlist.toString(), hlc),
                            "createdAtMillis" to SyncFieldValue(rule.createdAtMillis.toString(), hlc)
                        ),
                        updatedHlc = hlc
                    )
                )
            }

            for (rule in payload.recordingRules) {
                val hlc = clock.tick().toString()
                val stableId = if (rule.id != 0L) rule.id.toString() else rule.targetNumber
                entities.add(
                    SyncEntity(
                        entityId = "$ENTITY_TYPE_RECORDING_RULE:$stableId",
                        entityType = ENTITY_TYPE_RECORDING_RULE,
                        fields = mapOf(
                            "id" to SyncFieldValue(rule.id.toString(), hlc),
                            "targetNumber" to SyncFieldValue(rule.targetNumber, hlc),
                            "action" to SyncFieldValue(rule.action, hlc),
                            "label" to SyncFieldValue(rule.label, hlc)
                        ),
                        updatedHlc = hlc
                    )
                )
            }

            return entities
        }

        private fun fromSyncEntities(entities: List<SyncEntity>): DialerBackupPayload {
            val speedDials = ArrayList<SpeedDialEntity>()
            val blocklist = ArrayList<BlocklistRuleEntity>()
            val recordingRules = ArrayList<RecordingRuleEntity>()

            for (entity in entities) {
                if (entity.deleted) continue
                when (entity.entityType) {
                    ENTITY_TYPE_SPEED_DIAL -> decodeSpeedDialEntity(entity)?.let(speedDials::add)
                    ENTITY_TYPE_BLOCKLIST -> decodeBlocklistEntity(entity)?.let(blocklist::add)
                    ENTITY_TYPE_RECORDING_RULE -> decodeRecordingRuleEntity(entity)?.let(recordingRules::add)
                }
            }

            return DialerBackupPayload(
                speedDials = speedDials.sortedBy { it.slot },
                blocklist = blocklist.sortedWith(
                    compareByDescending<BlocklistRuleEntity> { it.isAllowlist }
                        .thenByDescending { it.createdAtMillis }
                        .thenByDescending { it.id }
                ),
                recordingRules = recordingRules.sortedWith(
                    compareBy<RecordingRuleEntity> { it.targetNumber }
                        .thenBy { it.id }
                )
            )
        }

        private fun decodeSpeedDialEntity(entity: SyncEntity): SpeedDialEntity? {
            val slot = entity.fieldValue("slot")?.toIntOrNull() ?: return null
            val phoneNumber = entity.fieldValue("phoneNumber") ?: return null
            val displayName = entity.fieldValue("displayName").orEmpty()
            return SpeedDialEntity(
                slot = slot,
                phoneNumber = phoneNumber,
                displayName = displayName
            )
        }

        private fun decodeBlocklistEntity(entity: SyncEntity): BlocklistRuleEntity? {
            val pattern = entity.fieldValue("pattern")?.takeIf { it.isNotBlank() } ?: return null
            val matchType = entity.fieldValue("matchType")?.takeIf { it.isNotBlank() } ?: return null
            return BlocklistRuleEntity(
                id = entity.fieldValue("id")?.toLongOrNull() ?: 0L,
                pattern = pattern,
                matchType = matchType,
                label = entity.fieldValue("label").orEmpty(),
                isAllowlist = entity.fieldValue("isAllowlist")?.toBooleanStrictOrNull() ?: false,
                createdAtMillis = entity.fieldValue("createdAtMillis")?.toLongOrNull() ?: 0L
            )
        }

        private fun decodeRecordingRuleEntity(entity: SyncEntity): RecordingRuleEntity? {
            val targetNumber = entity.fieldValue("targetNumber")?.takeIf { it.isNotBlank() } ?: return null
            val action = entity.fieldValue("action")?.takeIf { it.isNotBlank() } ?: return null
            return RecordingRuleEntity(
                id = entity.fieldValue("id")?.toLongOrNull() ?: 0L,
                targetNumber = targetNumber,
                action = action,
                label = entity.fieldValue("label").orEmpty()
            )
        }

        private fun writeSpeedDial(sb: StringBuilder, item: SpeedDialEntity) {
            sb.append('{')
            writeKey(sb, "slot", comma = false)
            sb.append(item.slot)
            writeStringField(sb, "phoneNumber", item.phoneNumber)
            writeStringField(sb, "displayName", item.displayName)
            sb.append('}')
        }

        private fun writeBlocklistRule(sb: StringBuilder, rule: BlocklistRuleEntity) {
            sb.append('{')
            writeKey(sb, "id", comma = false)
            sb.append(rule.id)
            writeStringField(sb, "pattern", rule.pattern)
            writeStringField(sb, "matchType", rule.matchType)
            writeStringField(sb, "label", rule.label)
            writeKey(sb, "isAllowlist", comma = true)
            sb.append(rule.isAllowlist)
            writeKey(sb, "createdAtMillis", comma = true)
            sb.append(rule.createdAtMillis)
            sb.append('}')
        }

        private fun writeRecordingRule(sb: StringBuilder, rule: RecordingRuleEntity) {
            sb.append('{')
            writeKey(sb, "id", comma = false)
            sb.append(rule.id)
            writeStringField(sb, "targetNumber", rule.targetNumber)
            writeStringField(sb, "action", rule.action)
            writeStringField(sb, "label", rule.label)
            sb.append('}')
        }

        private fun writeKey(sb: StringBuilder, name: String, comma: Boolean) {
            if (comma) sb.append(',')
            writeQuotedString(sb, name)
            sb.append(':')
        }

        private fun writeStringField(sb: StringBuilder, name: String, value: String) {
            writeKey(sb, name, comma = true)
            writeQuotedString(sb, value)
        }

        private fun writeQuotedString(sb: StringBuilder, value: String) {
            sb.append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> if (ch.code < 0x20) {
                        sb.append("\\u00")
                        sb.append(HEX_CHARS[(ch.code ushr 4) and 0x0F])
                        sb.append(HEX_CHARS[ch.code and 0x0F])
                    } else {
                        sb.append(ch)
                    }
                }
            }
            sb.append('"')
        }
    }

    private class SnapshotJsonReader(private val input: String) {
        var pos: Int = 0
            private set

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length && input[pos] in " \t\r\n") {
                pos++
            }
        }

        fun readSnapshot(depth: Int): DialerBackupPayload {
            var speedDials: List<SpeedDialEntity> = emptyList()
            var blocklist: List<BlocklistRuleEntity> = emptyList()
            var recordingRules: List<RecordingRuleEntity> = emptyList()

            readObject(depth) { key ->
                when (key) {
                    "schemaVersion" -> {
                        val version = readLong()
                        require(version in 1L..SCHEMA_VERSION.toLong()) {
                            "Unsupported snapshot schema version: $version"
                        }
                    }
                    "speedDials" -> speedDials = readArray(depth + 1, ::readSpeedDial)
                    "blocklist" -> blocklist = readArray(depth + 1, ::readBlocklistRule)
                    "recordingRules" -> recordingRules = readArray(depth + 1, ::readRecordingRule)
                    else -> skipValue(depth + 1)
                }
            }

            return DialerBackupPayload(
                speedDials = speedDials,
                blocklist = blocklist,
                recordingRules = recordingRules
            )
        }

        private fun readSpeedDial(depth: Int): SpeedDialEntity {
            var slot: Int? = null
            var phoneNumber: String? = null
            var displayName = ""

            readObject(depth) { key ->
                when (key) {
                    "slot" -> slot = readInt()
                    "phoneNumber" -> phoneNumber = readString()
                    "displayName" -> displayName = readString()
                    else -> skipValue(depth + 1)
                }
            }

            return SpeedDialEntity(
                slot = requireNotNull(slot) { "Missing required speed dial field: slot" },
                phoneNumber = requireNotNull(phoneNumber) { "Missing required speed dial field: phoneNumber" },
                displayName = displayName
            )
        }

        private fun readBlocklistRule(depth: Int): BlocklistRuleEntity {
            var id = 0L
            var pattern: String? = null
            var matchType: String? = null
            var label = ""
            var isAllowlist = false
            var createdAtMillis = 0L

            readObject(depth) { key ->
                when (key) {
                    "id" -> id = readLong()
                    "pattern" -> pattern = readString()
                    "matchType" -> matchType = readString()
                    "label" -> label = readString()
                    "isAllowlist" -> isAllowlist = readBoolean()
                    "createdAtMillis" -> createdAtMillis = readLong()
                    else -> skipValue(depth + 1)
                }
            }

            return BlocklistRuleEntity(
                id = id,
                pattern = requireNotNull(pattern) { "Missing required blocklist field: pattern" },
                matchType = requireNotNull(matchType) { "Missing required blocklist field: matchType" },
                label = label,
                isAllowlist = isAllowlist,
                createdAtMillis = createdAtMillis
            )
        }

        private fun readRecordingRule(depth: Int): RecordingRuleEntity {
            var id = 0L
            var targetNumber: String? = null
            var action: String? = null
            var label = ""

            readObject(depth) { key ->
                when (key) {
                    "id" -> id = readLong()
                    "targetNumber" -> targetNumber = readString()
                    "action" -> action = readString()
                    "label" -> label = readString()
                    else -> skipValue(depth + 1)
                }
            }

            return RecordingRuleEntity(
                id = id,
                targetNumber = requireNotNull(targetNumber) {
                    "Missing required recording rule field: targetNumber"
                },
                action = requireNotNull(action) { "Missing required recording rule field: action" },
                label = label
            )
        }

        private fun readObject(depth: Int, onEntry: (String) -> Unit) {
            checkDepth(depth)
            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                onEntry(key)
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> return
                    else -> throw IllegalArgumentException("Expected ',' or '}' at position ${pos - 1}")
                }
            }
        }

        private fun <T> readArray(depth: Int, readItem: (Int) -> T): List<T> {
            checkDepth(depth)
            expect('[')
            skipWhitespace()
            val result = ArrayList<T>()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                require(result.size < MAX_RULES_PER_SECTION) {
                    "Snapshot array exceeds maximum of $MAX_RULES_PER_SECTION entries"
                }
                skipWhitespace()
                result.add(readItem(depth + 1))
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Expected ',' or ']' at position ${pos - 1}")
                }
            }
        }

        private fun readString(): String {
            skipWhitespace()
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> {
                        throw IllegalArgumentException("Unescaped control character at position ${pos - 1}")
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string literal")
        }

        private fun readEscape(): Char {
            require(pos < input.length) { "Unterminated escape sequence" }
            return when (val esc = input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> readUnicodeEscape()
                else -> throw IllegalArgumentException("Invalid escape sequence '\\$esc' at position ${pos - 1}")
            }
        }

        private fun readUnicodeEscape(): Char {
            require(pos + 4 <= input.length) { "Incomplete unicode escape at position $pos" }
            val hex = input.substring(pos, pos + 4)
            pos += 4
            val code = hex.toIntOrNull(16)
                ?: throw IllegalArgumentException("Invalid unicode escape '\\u$hex'")
            return code.toChar()
        }

        private fun readInt(): Int {
            val value = readLong()
            require(value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) {
                "Integer out of range: $value"
            }
            return value.toInt()
        }

        private fun readLong(): Long {
            skipWhitespace()
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            require(pos > start) { "Expected integer at position $start" }
            val token = input.substring(start, pos)
            return token.toLongOrNull()
                ?: throw IllegalArgumentException("Invalid integer '$token' at position $start")
        }

        private fun readBoolean(): Boolean {
            skipWhitespace()
            return when {
                input.startsWith("true", pos) -> {
                    pos += 4
                    true
                }
                input.startsWith("false", pos) -> {
                    pos += 5
                    false
                }
                else -> throw IllegalArgumentException("Expected boolean at position $pos")
            }
        }

        private fun skipValue(depth: Int) {
            checkDepth(depth)
            skipWhitespace()
            require(pos < input.length) { "Unexpected end of JSON" }
            when (input[pos]) {
                '"' -> readString()
                '{' -> readObject(depth) { skipValue(depth + 1) }
                '[' -> readArray(depth) { d -> skipValue(d) }
                't' -> consumeLiteral("true")
                'f' -> consumeLiteral("false")
                'n' -> consumeLiteral("null")
                '-', in '0'..'9' -> skipNumber()
                else -> throw IllegalArgumentException("Unexpected token '${input[pos]}' at position $pos")
            }
        }

        private fun skipNumber() {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            if (pos < input.length && input[pos] == '.') {
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            require(pos > start) { "Invalid number at position $start" }
        }

        private fun consumeLiteral(literal: String) {
            require(input.startsWith(literal, pos)) { "Expected '$literal' at position $pos" }
            pos += literal.length
        }

        private fun expect(expected: Char) {
            require(pos < input.length && input[pos] == expected) {
                val found = if (pos < input.length) "'${input[pos]}'" else "EOF"
                "Expected '$expected' but found $found at position $pos"
            }
            pos++
        }

        private fun peek(expected: Char): Boolean = pos < input.length && input[pos] == expected

        private fun nextChar(): Char {
            require(pos < input.length) { "Unexpected end of JSON" }
            return input[pos++]
        }

        private fun checkDepth(depth: Int) {
            require(depth <= MAX_DEPTH) { "JSON nesting depth exceeds maximum of $MAX_DEPTH" }
        }
    }
}

private fun SyncEntity.fieldValue(name: String): String? {
    val field = fields[name] ?: return null
    return if (field.deleted) null else field.value
}

private fun NetworkAuditLogEntity.toAuditEntry(): NetworkAuditEntry = NetworkAuditEntry(
    timestampMillis = timestampMillis,
    method = method,
    host = host,
    sanitizedPath = sanitizedPath,
    requestBytes = requestBytes,
    responseBytes = responseBytes,
    statusCode = statusCode,
    durationMs = durationMs,
    providerType = providerType,
    blocked = blocked,
    errorNote = errorNote
)

private fun SyncConflict.toEntity(appId: String): SyncConflictEntity = SyncConflictEntity(
    id = id,
    appId = appId,
    entityId = entityId,
    entityType = entityType,
    fieldName = fieldName,
    localValue = localValue.value,
    localHlc = localValue.hlc,
    remoteValue = remoteValue.value,
    remoteHlc = remoteValue.hlc,
    detectedAtMillis = detectedAtMillis
)
