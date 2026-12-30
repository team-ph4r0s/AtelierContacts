package team.pharos.contacts.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import team.pharos.common.ContactRecord
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.contacts.BuildConfig
import team.pharos.crypto.PharosVaultStream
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
import team.pharos.sync.model.SyncErrorFormatter
import team.pharos.sync.model.SyncFailureReason
import team.pharos.sync.model.SyncResult
import team.pharos.sync.network.NetworkAuditEntry
import team.pharos.sync.providers.ProtonDriveSafBridge
import team.pharos.sync.ui.SyncSetupUiState

/**
 * Coordinates local `PHAR02` encrypted vault export/import, SAF folder bridge sync,
 * network audit log access, and [SyncSetupUiState] assembly for PharosContacts.
 *
 * Offline builds (`BuildConfig.FLAVOR == "offline"`) never expose or invoke network
 * sync providers; only local encrypted archives and user-selected SAF folders are allowed.
 */
class ContactsSyncController(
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

    fun exportEncryptedVault(contacts: List<ContactRecord>, passphrase: CharArray): ByteArray {
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            val json = ContactSnapshotCodec.encodeList(contacts)
            plainBytes = json.toByteArray(Charsets.UTF_8)
            PharosVaultStream.encryptBytes(plainBytes, passphraseCopy)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    fun importEncryptedVault(bytes: ByteArray, passphrase: CharArray): List<ContactRecord> {
        var plainBytes = ByteArray(0)
        val passphraseCopy = passphrase.copyOf()
        return try {
            require(bytes.isNotEmpty()) { "Encrypted vault is empty" }
            require(bytes.size.toLong() <= MAX_VAULT_BYTES) {
                "Encrypted vault exceeds maximum allowed size"
            }
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            plainBytes = PharosVaultStream.decryptBytes(bytes, passphraseCopy)
            val json = String(plainBytes, Charsets.UTF_8)
            ContactSnapshotCodec.decodeList(json)
        } finally {
            plainBytes.fill(0)
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    suspend fun exportToSaf(
        uri: Uri,
        contacts: List<ContactRecord>,
        passphrase: CharArray
    ): Result<Int> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var encryptedBytes = ByteArray(0)
        try {
            SafFileHelper.writeBytesAfterPrepare(appContext.contentResolver, uri) {
                encryptedBytes = exportEncryptedVault(contacts, passphraseCopy)
                encryptedBytes
            }
            Result.success(contacts.size)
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
    ): Result<List<ContactRecord>> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        var rawBytes = ByteArray(0)
        try {
            rawBytes = SafFileHelper.readBoundedBytes(appContext.contentResolver, uri, MAX_VAULT_BYTES)
            val contacts = importEncryptedVault(rawBytes, passphraseCopy)
            Result.success(contacts)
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
        syncDao().clearAuditLog()
    }

    fun getSavedProvider(): SyncProviderType? {
        val raw = prefs.getString(KEY_PROVIDER_TYPE, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val parsed = SyncProviderType.entries.firstOrNull { it.name == raw } ?: return null
        if (parsed == SyncProviderType.SYSTEM_LOCAL) return null
        if (isOfflineFlavor && parsed != SyncProviderType.PROTON_DRIVE_BRIDGE) {
            return null
        }
        return parsed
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

        val derivedError = inlineError

        SyncSetupUiState(
            status = SyncStatus(
                provider = statusProvider,
                state = statusState,
                lastSyncEpochMillis = lastSyncMillis.takeIf { it > 0L },
                pendingChanges = pendingChanges.coerceAtLeast(0),
                errorMessage = derivedError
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
            inlineError = derivedError
        )
    }

    suspend fun syncWithSafBridge(
        contacts: List<ContactRecord>,
        passphrase: CharArray
    ): Pair<SyncResult, List<ContactRecord>> = withContext(ioDispatcher) {
        val passphraseCopy = passphrase.copyOf()
        try {
            if (passphraseCopy.isEmpty()) {
                return@withContext SyncResult.Skipped("Sync passphrase is required") to contacts
            }

            val folderUri = getSavedSafFolderUri()
                ?: return@withContext SyncResult.Skipped("Sync folder is not selected") to contacts

            if (!ProtonDriveSafBridge.hasPersistedPermission(appContext, folderUri)) {
                return@withContext SyncResult.Failure(
                    message = STORAGE_ERROR_MESSAGE,
                    requiresReauth = true,
                    reason = SyncFailureReason.STORAGE_ERROR
                ) to contacts
            }

            val deviceId = getOrCreateDeviceId()
            val clock = HybridLogicalClock(deviceId)
            runCatchingCancellable { hlcStore.load(APP_ID) }.getOrNull()?.let { persisted ->
                clock.seed(persisted)
            }

            val localByEntityId = LinkedHashMap<String, ContactRecord>(contacts.size)
            val localEntities = contacts.mapIndexed { index, contact ->
                val baseEntityId = ContactSyncAdapter.resolveStableEntityId(contact, fallbackIndex = index)
                val entityId = ensureUniqueEntityId(baseEntityId, localByEntityId)
                localByEntityId[entityId] = contact
                ContactSyncAdapter.toSyncEntity(
                    contact = contact,
                    hlc = clock.tick().toString(),
                    entityId = entityId
                )
            }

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
                    val mergedContacts = mergedEntities.mapNotNull { entity ->
                        ContactSyncAdapter.fromSyncEntity(
                            entity = entity,
                            fallbackId = 0L,
                            existingLocal = localByEntityId[entity.entityId]
                        )
                    }
                    val now = System.currentTimeMillis()
                    saveLastSyncEpochMillis(now)
                    if (!rawResult.snapshotHash.isNullOrBlank()) {
                        saveLastSnapshotHash(rawResult.snapshotHash)
                    }
                    if (rawResult.conflicts.isNotEmpty()) {
                        runCatchingCancellable {
                            syncDao().upsertConflicts(rawResult.conflicts.map { it.toEntity(APP_ID) })
                        }
                    }
                    persistSafConfigCheckpoint(
                        folderUri = folderUri,
                        lastSyncMillis = now,
                        snapshotHash = rawResult.snapshotHash
                    )
                    rawResult to mergedContacts
                }

                is SyncResult.Failure -> mapSyncFailure(rawResult) to contacts
                is SyncResult.Skipped -> mapSyncSkipped(rawResult) to contacts
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SecurityException) {
            SyncResult.Failure(
                message = "Folder access was removed. Choose the sync folder again.",
                requiresReauth = true,
                reason = SyncFailureReason.STORAGE_ERROR
            ) to contacts
        } catch (_: Exception) {
            SyncResult.Failure(
                message = DEFAULT_SYNC_FAILED_MESSAGE,
                reason = SyncFailureReason.UNKNOWN
            ) to contacts
        } finally {
            passphraseCopy.fill('\u0000')
            passphrase.fill('\u0000')
        }
    }

    private fun ensureUniqueEntityId(
        baseEntityId: String,
        existing: Map<String, ContactRecord>
    ): String {
        if (baseEntityId !in existing) return baseEntityId
        var suffix = 2
        while ("$baseEntityId#$suffix" in existing) {
            suffix++
        }
        return "$baseEntityId#$suffix"
    }

    private fun mapSyncFailure(failure: SyncResult.Failure): SyncResult.Failure {
        val message = when (failure.reason) {
            SyncFailureReason.AUTH_FAILED -> WRONG_PASSPHRASE_MESSAGE
            SyncFailureReason.CORRUPT_SNAPSHOT -> CORRUPT_SNAPSHOT_MESSAGE
            SyncFailureReason.APP_MISMATCH -> APP_MISMATCH_MESSAGE
            SyncFailureReason.UPLOAD_FAILED -> UPLOAD_FAILED_MESSAGE
            SyncFailureReason.REAUTH_REQUIRED -> REAUTH_REQUIRED_MESSAGE
            SyncFailureReason.NETWORK_ERROR -> NETWORK_ERROR_MESSAGE
            SyncFailureReason.STORAGE_ERROR -> STORAGE_ERROR_MESSAGE
            SyncFailureReason.UNKNOWN -> sanitizeUnknownFailureMessage(failure.message)
        }
        return failure.copy(message = message)
    }

    private fun mapSyncSkipped(skipped: SyncResult.Skipped): SyncResult.Skipped {
        val safeReason = sanitizeSkippedReason(skipped.reason)
        return if (safeReason == skipped.reason) skipped else skipped.copy(reason = safeReason)
    }

    private fun sanitizeUnknownFailureMessage(raw: String): String =
        Companion.sanitizeUnknownFailureMessage(raw)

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

    companion object {
        const val APP_ID = "contacts"
        const val MIN_PASSPHRASE_LENGTH = 8
        const val DEFAULT_AUDIT_LIMIT = 200
        const val MAX_AUDIT_LIMIT = 500

        private const val FLAVOR_OFFLINE = "offline"
        private const val MAX_VAULT_BYTES = 64L * 1024L * 1024L
        private const val DEFAULT_INTERVAL_MINUTES = 60

        private const val WRONG_PASSPHRASE_MESSAGE = "Incorrect sync passphrase. Please try again."
        private const val CORRUPT_SNAPSHOT_MESSAGE = "The backup file could not be read or appears damaged."
        private const val APP_MISMATCH_MESSAGE = "This backup belongs to a different app."
        private const val UPLOAD_FAILED_MESSAGE = "Couldn't save your encrypted backup to the sync folder."
        private const val REAUTH_REQUIRED_MESSAGE = "Sign in again to continue syncing."
        private const val NETWORK_ERROR_MESSAGE = "Couldn't reach the sync service. Check your connection and try again."
        private const val STORAGE_ERROR_MESSAGE = "Folder access is missing. Choose the sync folder again."
        private const val DEFAULT_SYNC_FAILED_MESSAGE = "Sync didn't finish. Please try again."
        private const val DEFAULT_SYNC_SKIPPED_MESSAGE = "Sync skipped."
        private val TECHNICAL_JARGON_REGEX = Regex("\\b(SAF|OAuth|E2EE)\\b", RegexOption.IGNORE_CASE)

        internal fun sanitizeUnknownFailureMessage(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() ||
                TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed) ||
                !SyncErrorFormatter.isSafeUserMessage(trimmed)
            ) {
                return DEFAULT_SYNC_FAILED_MESSAGE
            }
            return trimmed
        }

        internal fun sanitizeSkippedReason(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() ||
                TECHNICAL_JARGON_REGEX.containsMatchIn(trimmed) ||
                !SyncErrorFormatter.isSafeUserMessage(trimmed)
            ) {
                return DEFAULT_SYNC_SKIPPED_MESSAGE
            }
            return trimmed
        }

        private const val PREFS_NAME = "pharos_contacts_sync_prefs"
        private const val KEY_PROVIDER_TYPE = "provider_type"
        private const val KEY_SAF_FOLDER_URI = "saf_folder_uri"
        private const val KEY_WIFI_ONLY = "wifi_only"
        private const val KEY_CHARGING_ONLY = "charging_only"
        private const val KEY_LAST_SYNC_MILLIS = "last_sync_millis"
        private const val KEY_LAST_SNAPSHOT_HASH = "last_snapshot_hash"
        private const val KEY_DEVICE_ID = "device_id"
    }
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
