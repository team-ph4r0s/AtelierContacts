package team.pharos.files.vault

import android.annotation.TargetApi
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.edit
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.DirectoryVaultEngine
import team.pharos.crypto.DirectoryVaultKeyHandle
import team.pharos.crypto.KeystoreKeyInvalidatedException
import team.pharos.crypto.KeystoreKeyManager
import team.pharos.crypto.VaultCipherSuite

data class ActiveVaultSession(
    val handle: DirectoryVaultKeyHandle,
    val vaultDir: File,
    val autoLockMinutes: Int,
    val lastActivityMillis: Long
)

/**
 * Process-wide in-memory session holder for unlocked directory vaults.
 *
 * Manages active [DirectoryVaultKeyHandle] instances, idle auto-lock enforcement,
 * screen-off auto-lock, hardware-backed biometric key wrapping, and short-lived
 * Arca handoff staging under `cacheDir/shared/vault_handoff`.
 *
 * Passphrases and raw master keys are never persisted in plaintext.
 */
object VaultSessionManager {
    const val BIOMETRIC_PREFS_NAME = "pharos_dir_vault_biometric_prefs"
    const val SHARED_CACHE_DIR_NAME = "shared"
    const val HANDOFF_SUBDIR_NAME = "vault_handoff"

    private const val LEGACY_HANDOFF_SUBDIR_NAME = "vault_arca_handoff"
    private const val BIOMETRIC_ALIAS_PREFIX = "team.pharos.files.dirvault.bio."
    private const val BIOMETRIC_PREF_KEY_PREFIX = "bio_wrap_"
    private const val BIOMETRIC_AAD_PREFIX = "pharos-dirvault-bio-v1"

    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_SIZE_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
    private const val BIOMETRIC_BLOB_VERSION: Byte = 0x01
    private const val BIOMETRIC_HEADER_BYTES = 2
    private const val EXPECTED_WRAPPED_CIPHERTEXT_BYTES =
        DirectoryVaultKeyHandle.MASTER_KEY_BYTES + GCM_TAG_BYTES
    private const val EXPECTED_BIOMETRIC_BLOB_BYTES =
        BIOMETRIC_HEADER_BYTES + KeystoreKeyManager.GCM_IV_BYTES + EXPECTED_WRAPPED_CIPHERTEXT_BYTES

    private const val MILLIS_PER_MINUTE = 60_000L
    private const val IO_BUFFER_BYTES = 16 * 1024
    private const val MAX_HANDOFF_FILE_BYTES = 512L * 1024L * 1024L
    private const val MAX_SECURE_ZERO_BYTES = 16L * 1024L * 1024L
    private const val MAX_SWEEP_DEPTH = 8
    private const val MAX_EXTENSION_LENGTH = 12
    private const val DEFAULT_SAFE_EXTENSION = "bin"
    private const val HEX_CHARS = "0123456789abcdef"

    private val sessionLock = Any()
    private val biometricKeyLock = Any()
    private val handoffDirLock = Any()

    private val sessions = ConcurrentHashMap<String, ActiveVaultSession>()
    private val handoffFilesByVault = ConcurrentHashMap<String, MutableSet<File>>()
    private val screenOffRegistered = AtomicBoolean(false)

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var onRootsChangedListener: ((Context) -> Unit)? = null

    @Volatile
    internal var nowMillisProvider: () -> Long = { System.currentTimeMillis() }

    private val _unlockedVaultIds = MutableStateFlow<Set<String>>(emptySet())
    val unlockedVaultIds: StateFlow<Set<String>> = _unlockedVaultIds.asStateFlow()

    private val _sessionChanges = MutableStateFlow(0L)
    val sessionChanges: StateFlow<Long> = _sessionChanges.asStateFlow()

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) return
            val appCtx = (context?.applicationContext ?: context) ?: appContextRef
            val hadSessions = wipeAllSessionsInMemory()
            if (appCtx == null) return

            val pendingResult = try {
                goAsync()
            } catch (_: Throwable) {
                null
            }
            if (pendingResult == null) {
                sweepStaleHandoffCacheQuietly(appCtx)
                if (hadSessions) notifyRootsChanged(appCtx)
                return
            }

            val cleanupThread = Thread(
                {
                    try {
                        sweepStaleHandoffCacheQuietly(appCtx)
                        if (hadSessions) notifyRootsChanged(appCtx)
                    } finally {
                        runCatching { pendingResult.finish() }
                    }
                },
                "pharos-vault-screenoff-sweep"
            ).apply { isDaemon = true }
            try {
                cleanupThread.start()
            } catch (_: Throwable) {
                runCatching { pendingResult.finish() }
            }
        }
    }

    fun unlockWithPassphrase(
        context: Context,
        info: RegisteredVaultInfo,
        passphrase: CharArray
    ): DirectoryVaultKeyHandle {
        val passphraseCopy = passphrase.copyOf()
        var pendingHandle: DirectoryVaultKeyHandle? = null
        try {
            require(info.vaultId.isNotBlank()) { "Vault id must not be blank" }
            require(info.path.isNotBlank()) { "Vault path must not be blank" }
            val vaultDir = validateVaultDirectory(File(info.path))
            val unlocked = DirectoryVaultEngine.unlockVault(vaultDir, passphraseCopy)
            pendingHandle = unlocked
            verifyHandleMatchesInfo(unlocked, info)
            registerUnlockedSession(context, info, vaultDir, unlocked)
            pendingHandle = null
            return unlocked
        } finally {
            passphraseCopy.fill('\u0000')
            pendingHandle?.wipe()
        }
    }

    fun getActiveHandle(vaultId: String): DirectoryVaultKeyHandle? =
        inspectActiveSession(vaultId, touchActivity = true)

    fun isUnlocked(vaultId: String): Boolean =
        inspectActiveSession(vaultId, touchActivity = false) != null

    fun touch(vaultId: String) {
        inspectActiveSession(vaultId, touchActivity = true)
    }

    fun lockVault(context: Context? = null, vaultId: String) {
        if (vaultId.isBlank()) return
        val effectiveContext = resolveEffectiveContext(context)
        var removedSession = false
        synchronized(sessionLock) {
            val removed = sessions.remove(vaultId)
            if (removed != null) {
                removed.handle.wipe()
                publishSessionStateLocked()
                removedSession = true
            }
        }
        cleanupAfterSingleVaultLock(effectiveContext, vaultId, notifyRoots = removedSession)
        if (!removedSession && effectiveContext != null) {
            notifyDocumentsProviderRootsChanged(effectiveContext)
        }
    }

    fun lockAll(context: Context? = null) {
        val effectiveContext = resolveEffectiveContext(context)
        val hadSessions = wipeAllSessionsInMemory()
        if (effectiveContext != null) {
            sweepStaleHandoffCacheQuietly(effectiveContext)
            if (hadSessions) {
                notifyRootsChanged(effectiveContext)
            } else {
                notifyDocumentsProviderRootsChanged(effectiveContext)
            }
        }
    }

    fun setOnRootsChangedListener(listener: ((Context) -> Unit)?) {
        onRootsChangedListener = listener
    }

    fun notifyDocumentsProviderRootsChanged(context: Context) {
        runCatching {
            val appCtx = context.applicationContext ?: context
            val rootsUri = DocumentsContract.buildRootsUri("${appCtx.packageName}.vault.documents")
            appCtx.contentResolver.notifyChange(rootsUri, null)
        }
    }

    fun updateActiveSessionAutoLock(
        vaultId: String,
        autoLockMinutes: Int,
        context: Context? = null
    ) {
        if (vaultId.isBlank()) return
        val clamped = clampAutoLockMinutes(autoLockMinutes)
        val effectiveContext = resolveEffectiveContext(context)
        var expired = false
        var updated = false
        synchronized(sessionLock) {
            val session = sessions[vaultId]
            if (session != null) {
                val now = nowMillisProvider()
                if (session.handle.isWiped || isSessionExpired(session.lastActivityMillis, clamped, now)) {
                    sessions.remove(vaultId)
                    session.handle.wipe()
                    publishSessionStateLocked()
                    expired = true
                } else {
                    sessions[vaultId] = session.copy(autoLockMinutes = clamped)
                    publishSessionStateLocked()
                    updated = true
                }
            } else {
                _sessionChanges.update { it + 1L }
            }
        }
        if (expired) {
            cleanupAfterSingleVaultLock(effectiveContext, vaultId, notifyRoots = true)
        } else if (updated && effectiveContext != null) {
            notifyRootsChanged(effectiveContext)
        }
    }

    fun notifyVaultConfigChanged(context: Context? = null) {
        val effectiveContext = resolveEffectiveContext(context)
        _sessionChanges.update { it + 1L }
        if (effectiveContext != null) notifyRootsChanged(effectiveContext)
    }

    fun sweepExpiredSessions(context: Context? = null): Int {
        val effectiveContext = resolveEffectiveContext(context)
        val expiredIds = ArrayList<String>()
        synchronized(sessionLock) {
            val now = nowMillisProvider()
            val iterator = sessions.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val session = entry.value
                if (session.handle.isWiped ||
                    isSessionExpired(session.lastActivityMillis, session.autoLockMinutes, now)
                ) {
                    iterator.remove()
                    session.handle.wipe()
                    expiredIds.add(entry.key)
                }
            }
            if (expiredIds.isNotEmpty()) publishSessionStateLocked()
        }
        if (expiredIds.isNotEmpty()) {
            for (vaultId in expiredIds) {
                sweepHandoffFilesForVaultQuietly(effectiveContext, vaultId)
            }
            if (effectiveContext != null) notifyRootsChanged(effectiveContext)
        }
        return expiredIds.size
    }

    fun sweepStaleHandoffCache(context: Context) {
        val appCtx = context.applicationContext ?: context
        handoffFilesByVault.clear()
        val cacheReal = resolveRealCacheDir(appCtx) ?: return
        resolveContainedChildDir(cacheReal, SHARED_CACHE_DIR_NAME)?.let { sharedReal ->
            sweepContainedSubdir(sharedReal, HANDOFF_SUBDIR_NAME)
            sweepContainedSubdir(sharedReal, LEGACY_HANDOFF_SUBDIR_NAME)
        }
        sweepContainedSubdir(cacheReal, LEGACY_HANDOFF_SUBDIR_NAME)
    }

    fun stageFileForArcaHandoff(
        context: Context,
        info: RegisteredVaultInfo,
        parentDirId: String,
        fileName: String
    ): File {
        require(info.vaultId.isNotBlank()) { "Vault id must not be blank" }
        require(info.path.isNotBlank()) { "Vault path must not be blank" }
        require(fileName.isNotBlank()) { "File name must not be blank" }

        val appCtx = context.applicationContext ?: context
        appContextRef = appCtx
        val handle = getActiveHandle(info.vaultId)
            ?: throw IllegalStateException("Vault is locked")
        if (handle.vaultId != info.vaultId) {
            throw IllegalStateException("Active vault handle does not match requested vault")
        }

        val vaultDir = validateVaultDirectory(File(info.path))
        val handoffDirReal = ensureHandoffDirectory(appCtx)
        val safeExtension = extractSafeExtension(fileName)
        val stagedPath = handoffDirReal.resolve("${UUID.randomUUID()}.$safeExtension")
        if (stagedPath.parent != handoffDirReal) {
            throw SecurityException("Staged handoff file escapes handoff directory")
        }
        ensureNotSymlink(stagedPath)

        var succeeded = false
        try {
            Files.newOutputStream(
                stagedPath,
                StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE
            ).use { rawOut ->
                BufferedOutputStream(rawOut, IO_BUFFER_BYTES).use { bufferedOut ->
                    val boundedOut = BoundedOutputStream(bufferedOut, MAX_HANDOFF_FILE_BYTES)
                    DirectoryVaultEngine.readFileStream(
                        vaultDir = vaultDir,
                        handle = handle,
                        parentDirId = parentDirId,
                        name = fileName,
                        output = boundedOut
                    )
                    boundedOut.flush()
                }
            }

            ensureNotSymlink(stagedPath)
            val realStagedPath = stagedPath.toRealPath()
            if (!realStagedPath.startsWith(handoffDirReal) || realStagedPath == handoffDirReal) {
                throw SecurityException("Staged handoff file resolved outside handoff directory")
            }
            val stagedFile = realStagedPath.toFile()
            trackHandoffFile(info.vaultId, stagedFile)

            if (!isUnlocked(info.vaultId)) {
                untrackHandoffFile(info.vaultId, stagedFile)
                secureOverwriteAndDelete(realStagedPath, handoffDirReal)
                throw IllegalStateException("Vault was locked during file handoff staging")
            }
            succeeded = true
            return stagedFile
        } finally {
            if (!succeeded) {
                runCatching { secureOverwriteAndDelete(stagedPath, handoffDirReal) }
            }
        }
    }

    fun getHandoffContentUri(context: Context, stagedFile: File): Uri {
        val appCtx = context.applicationContext ?: context
        val handoffDirReal = resolveExistingHandoffDir(appCtx)
            ?: throw IOException("Vault handoff directory does not exist")
        val targetPath = try {
            stagedFile.toPath()
        } catch (_: InvalidPathException) {
            throw SecurityException("Invalid staged handoff path")
        }
        ensureNotSymlink(targetPath)
        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isRegularFile(targetPath, LinkOption.NOFOLLOW_LINKS)
        ) {
            throw IOException("Staged handoff file does not exist")
        }
        val realTarget = targetPath.toRealPath()
        if (!realTarget.startsWith(handoffDirReal) || realTarget == handoffDirReal) {
            throw SecurityException("Staged file is outside vault handoff directory")
        }
        return FileProvider.getUriForFile(
            appCtx,
            "${appCtx.packageName}.fileprovider",
            realTarget.toFile()
        )
    }

    fun prepareBiometricWrapCipher(vaultId: String): Cipher? {
        if (vaultId.isBlank() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val alias = biometricKeyAlias(vaultId)
        return synchronized(biometricKeyLock) {
            tryInitExistingEncryptCipherLocked(alias)?.let { return@synchronized it }
            deleteKeystoreAliasQuietly(alias)
            val freshKey = generateBiometricKeyLocked(alias) ?: return@synchronized null
            try {
                Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.ENCRYPT_MODE, freshKey)
                }
            } catch (_: Exception) {
                deleteKeystoreAliasQuietly(alias)
                null
            }
        }
    }

    fun saveBiometricWrappedKey(
        context: Context,
        info: RegisteredVaultInfo,
        handle: DirectoryVaultKeyHandle,
        authenticatedCipher: Cipher
    ): Boolean {
        if (info.vaultId.isBlank() || handle.isWiped) return false
        if (handle.vaultId != info.vaultId || handle.cipherSuite != info.cipherSuite) return false

        val iv = authenticatedCipher.iv ?: return false
        if (iv.size != KeystoreKeyManager.GCM_IV_BYTES) return false

        var rawMasterKey = ByteArray(0)
        var aad = ByteArray(0)
        var ciphertext = ByteArray(0)
        var blob = ByteArray(0)
        return try {
            rawMasterKey = handle.rawMasterKeyCopy()
            aad = buildBiometricAad(info.vaultId, info.cipherSuite)
            authenticatedCipher.updateAAD(aad)
            ciphertext = authenticatedCipher.doFinal(rawMasterKey)
            if (ciphertext.size != EXPECTED_WRAPPED_CIPHERTEXT_BYTES) return false
            blob = encodeBiometricBlob(iv, ciphertext)
            val encoded = Base64.getEncoder().encodeToString(blob)
            biometricPrefs(context).edit {
                putString(biometricPrefKey(info.vaultId), encoded)
            }
            true
        } catch (error: Exception) {
            if (isPermanentKeyInvalidation(error)) {
                clearBiometricKey(context, info.vaultId)
            }
            false
        } finally {
            rawMasterKey.fill(0)
            aad.fill(0)
            ciphertext.fill(0)
            blob.fill(0)
        }
    }

    fun prepareBiometricUnwrapCipher(context: Context, vaultId: String): Cipher? {
        if (vaultId.isBlank() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val encoded = readBiometricPref(context, vaultId) ?: return null
        val decoded = decodeStoredBiometricBlob(encoded) ?: run {
            clearBiometricKey(context, vaultId)
            return null
        }
        val (iv, ciphertext) = decoded
        val alias = biometricKeyAlias(vaultId)
        return try {
            synchronized(biometricKeyLock) {
                val key = loadExistingKeyLocked(alias)
                if (key == null) {
                    removeBiometricPrefsEntry(context, vaultId)
                    return@synchronized null
                }
                Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                }
            }
        } catch (error: Exception) {
            if (isPermanentKeyInvalidation(error)) {
                clearBiometricKey(context, vaultId)
            }
            null
        } finally {
            iv.fill(0)
            ciphertext.fill(0)
        }
    }

    fun unlockWithBiometricCipher(
        context: Context,
        info: RegisteredVaultInfo,
        authenticatedCipher: Cipher
    ): DirectoryVaultKeyHandle {
        require(info.vaultId.isNotBlank()) { "Vault id must not be blank" }
        require(info.path.isNotBlank()) { "Vault path must not be blank" }

        val encoded = readBiometricPref(context, info.vaultId)
            ?: throw DecryptionAuthException("Biometric unlock is not configured for this vault")
        val decoded = decodeStoredBiometricBlob(encoded) ?: run {
            clearBiometricKey(context, info.vaultId)
            throw DecryptionAuthException("Stored biometric payload is malformed")
        }
        val (iv, ciphertext) = decoded
        var aad = ByteArray(0)
        var rawMasterKey = ByteArray(0)
        var pendingHandle: DirectoryVaultKeyHandle? = null
        try {
            val cipherIv = authenticatedCipher.iv
            if (cipherIv != null && !MessageDigest.isEqual(cipherIv, iv)) {
                throw DecryptionAuthException("Biometric cipher parameters do not match stored key")
            }
            aad = buildBiometricAad(info.vaultId, info.cipherSuite)
            authenticatedCipher.updateAAD(aad)
            rawMasterKey = unwrapBiometricCiphertext(context, info.vaultId, authenticatedCipher, ciphertext)
            if (rawMasterKey.size != DirectoryVaultKeyHandle.MASTER_KEY_BYTES) {
                throw DecryptionAuthException("Unwrapped biometric master key has unexpected length")
            }
            val vaultDir = validateVaultDirectory(File(info.path))
            val unlocked = DirectoryVaultEngine.unlockVaultWithRawMasterKey(vaultDir, rawMasterKey)
            pendingHandle = unlocked
            verifyHandleMatchesInfo(unlocked, info)
            registerUnlockedSession(context, info, vaultDir, unlocked)
            pendingHandle = null
            return unlocked
        } finally {
            iv.fill(0)
            ciphertext.fill(0)
            aad.fill(0)
            rawMasterKey.fill(0)
            pendingHandle?.wipe()
        }
    }

    fun clearBiometricKey(context: Context, vaultId: String) {
        if (vaultId.isBlank()) return
        removeBiometricPrefsEntry(context, vaultId)
        val alias = biometricKeyAlias(vaultId)
        synchronized(biometricKeyLock) {
            deleteKeystoreAliasQuietly(alias)
        }
    }

    fun hasBiometricWrappedKey(context: Context, vaultId: String): Boolean {
        if (vaultId.isBlank() || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        val encoded = readBiometricPref(context, vaultId) ?: return false
        val decoded = decodeStoredBiometricBlob(encoded) ?: return false
        decoded.first.fill(0)
        decoded.second.fill(0)

        val alias = biometricKeyAlias(vaultId)
        return synchronized(biometricKeyLock) {
            try {
                KeystoreKeyManager(keyAlias = alias).hasKey()
            } catch (_: Exception) {
                false
            }
        }
    }

    internal fun isSessionExpired(
        lastActivityMillis: Long,
        autoLockMinutes: Int,
        nowMillis: Long
    ): Boolean {
        if (autoLockMinutes <= 0) return false
        if (nowMillis < lastActivityMillis) return false
        val timeoutMillis = autoLockMinutes.toLong() * MILLIS_PER_MINUTE
        if (lastActivityMillis > Long.MAX_VALUE - timeoutMillis) return false
        return nowMillis >= lastActivityMillis + timeoutMillis
    }

    internal fun extractSafeExtension(fileName: String): String {
        val lastDot = fileName.lastIndexOf('.')
        if (lastDot <= 0 || lastDot >= fileName.length - 1) return DEFAULT_SAFE_EXTENSION
        val candidate = fileName.substring(lastDot + 1)
        if (candidate.isEmpty() || candidate.length > MAX_EXTENSION_LENGTH) return DEFAULT_SAFE_EXTENSION
        for (ch in candidate) {
            val isAsciiAlnum = (ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9')
            if (!isAsciiAlnum) return DEFAULT_SAFE_EXTENSION
        }
        return candidate.lowercase(Locale.ROOT)
    }

    internal fun encodeBiometricBlob(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        require(iv.size == KeystoreKeyManager.GCM_IV_BYTES) { "Invalid GCM IV length" }
        require(ciphertext.size == EXPECTED_WRAPPED_CIPHERTEXT_BYTES) {
            "Invalid biometric ciphertext length"
        }
        val output = ByteArray(EXPECTED_BIOMETRIC_BLOB_BYTES)
        output[0] = BIOMETRIC_BLOB_VERSION
        output[1] = iv.size.toByte()
        System.arraycopy(iv, 0, output, BIOMETRIC_HEADER_BYTES, iv.size)
        System.arraycopy(ciphertext, 0, output, BIOMETRIC_HEADER_BYTES + iv.size, ciphertext.size)
        return output
    }

    internal fun decodeBiometricBlob(blob: ByteArray): Pair<ByteArray, ByteArray>? {
        if (blob.size != EXPECTED_BIOMETRIC_BLOB_BYTES) return null
        if (blob[0] != BIOMETRIC_BLOB_VERSION) return null
        val ivLen = blob[1].toInt() and 0xFF
        if (ivLen != KeystoreKeyManager.GCM_IV_BYTES) return null
        val iv = blob.copyOfRange(BIOMETRIC_HEADER_BYTES, BIOMETRIC_HEADER_BYTES + ivLen)
        val ciphertext = blob.copyOfRange(BIOMETRIC_HEADER_BYTES + ivLen, blob.size)
        return iv to ciphertext
    }

    internal fun biometricKeyAlias(vaultId: String): String =
        BIOMETRIC_ALIAS_PREFIX + sha256Hex(vaultId)

    internal fun registerActiveSessionForTest(
        vaultId: String,
        handle: DirectoryVaultKeyHandle,
        vaultDir: File,
        autoLockMinutes: Int = DirectoryVaultRegistry.DEFAULT_AUTO_LOCK_MINUTES,
        lastActivityMillis: Long = nowMillisProvider()
    ) {
        require(vaultId.isNotBlank()) { "Vault id must not be blank" }
        synchronized(sessionLock) {
            putSessionLocked(vaultId, handle, vaultDir, autoLockMinutes, lastActivityMillis)
        }
    }

    internal fun resetForTest() {
        wipeAllSessionsInMemory()
        appContextRef = null
        onRootsChangedListener = null
        nowMillisProvider = { System.currentTimeMillis() }
        screenOffRegistered.set(false)
        handoffFilesByVault.clear()
    }

    private fun inspectActiveSession(
        vaultId: String,
        touchActivity: Boolean
    ): DirectoryVaultKeyHandle? {
        if (vaultId.isBlank()) return null
        var expired = false
        var activeHandle: DirectoryVaultKeyHandle? = null
        synchronized(sessionLock) {
            val session = sessions[vaultId] ?: return null
            val now = nowMillisProvider()
            if (session.handle.isWiped ||
                isSessionExpired(session.lastActivityMillis, session.autoLockMinutes, now)
            ) {
                sessions.remove(vaultId)
                session.handle.wipe()
                publishSessionStateLocked()
                expired = true
            } else {
                if (touchActivity) {
                    sessions[vaultId] = session.copy(lastActivityMillis = now)
                }
                activeHandle = session.handle
            }
        }
        if (expired) {
            cleanupAfterSingleVaultLock(appContextRef, vaultId, notifyRoots = true)
        }
        return activeHandle
    }

    private fun registerUnlockedSession(
        context: Context,
        info: RegisteredVaultInfo,
        vaultDir: File,
        handle: DirectoryVaultKeyHandle
    ) {
        val appCtx = context.applicationContext ?: context
        appContextRef = appCtx
        ensureScreenOffReceiverRegistered(appCtx)
        synchronized(sessionLock) {
            putSessionLocked(info.vaultId, handle, vaultDir, info.autoLockMinutes, nowMillisProvider())
        }
        notifyRootsChanged(appCtx)
    }

    private fun putSessionLocked(
        vaultId: String,
        handle: DirectoryVaultKeyHandle,
        vaultDir: File,
        autoLockMinutes: Int,
        lastActivityMillis: Long
    ) {
        val previous = sessions.put(
            vaultId,
            ActiveVaultSession(
                handle = handle,
                vaultDir = vaultDir,
                autoLockMinutes = clampAutoLockMinutes(autoLockMinutes),
                lastActivityMillis = lastActivityMillis
            )
        )
        if (previous != null && previous.handle !== handle) {
            previous.handle.wipe()
        }
        publishSessionStateLocked()
    }

    private fun wipeAllSessionsInMemory(): Boolean {
        val hadSessions: Boolean
        synchronized(sessionLock) {
            hadSessions = sessions.isNotEmpty()
            val handlesToWipe = ArrayList<DirectoryVaultKeyHandle>(sessions.values.map { it.handle })
            sessions.clear()
            for (handle in handlesToWipe) {
                runCatching { handle.wipe() }
            }
            if (hadSessions) publishSessionStateLocked()
        }
        handoffFilesByVault.clear()
        return hadSessions
    }

    private fun publishSessionStateLocked() {
        _unlockedVaultIds.value = sessions.keys.toSet()
        _sessionChanges.update { it + 1L }
    }

    private fun cleanupAfterSingleVaultLock(
        context: Context?,
        vaultId: String,
        notifyRoots: Boolean
    ) {
        sweepHandoffFilesForVaultQuietly(context, vaultId)
        if (notifyRoots && context != null) notifyRootsChanged(context)
    }

    private fun resolveEffectiveContext(context: Context?): Context? {
        val provided = context?.applicationContext ?: context
        if (provided != null) {
            appContextRef = provided
            return provided
        }
        return appContextRef
    }

    private fun notifyRootsChanged(context: Context) {
        notifyDocumentsProviderRootsChanged(context)
        val listener = onRootsChangedListener ?: return
        runCatching { listener.invoke(context) }
    }

    private fun verifyHandleMatchesInfo(handle: DirectoryVaultKeyHandle, info: RegisteredVaultInfo) {
        if (handle.vaultId != info.vaultId) {
            throw DecryptionAuthException("Vault identity mismatch")
        }
        if (handle.cipherSuite != info.cipherSuite) {
            throw DecryptionAuthException("Vault cipher suite mismatch")
        }
    }

    private fun ensureScreenOffReceiverRegistered(appContext: Context) {
        if (!screenOffRegistered.compareAndSet(false, true)) return
        try {
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.registerReceiver(
                    appContext,
                    screenOffReceiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED
                )
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(screenOffReceiver, filter)
            }
        } catch (_: Exception) {
            screenOffRegistered.set(false)
        }
    }

    private fun trackHandoffFile(vaultId: String, file: File) {
        handoffFilesByVault.computeIfAbsent(vaultId) { ConcurrentHashMap.newKeySet() }.add(file)
    }

    private fun untrackHandoffFile(vaultId: String, file: File) {
        handoffFilesByVault[vaultId]?.remove(file)
    }

    private fun sweepHandoffFilesForVaultQuietly(context: Context?, vaultId: String) {
        val tracked = handoffFilesByVault.remove(vaultId) ?: return
        if (context == null) return
        val handoffDirReal = runCatching { resolveExistingHandoffDir(context) }.getOrNull() ?: return
        for (file in tracked) {
            runCatching { secureOverwriteAndDelete(file.toPath(), handoffDirReal) }
        }
    }

    private fun sweepStaleHandoffCacheQuietly(context: Context) {
        runCatching { sweepStaleHandoffCache(context) }
    }

    private fun ensureHandoffDirectory(appContext: Context): Path {
        val cacheDir = appContext.cacheDir
            ?: throw IOException("Application cache directory is unavailable")
        synchronized(handoffDirLock) {
            val cachePath = cacheDir.toPath()
            ensureNotSymlink(cachePath)
            if (!Files.exists(cachePath, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectories(cachePath)
            }
            ensureNotSymlink(cachePath)
            if (!Files.isDirectory(cachePath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Application cache path is not a directory")
            }
            val cacheReal = cachePath.toRealPath()
            val sharedReal = ensureChildDirectory(cacheReal, SHARED_CACHE_DIR_NAME)
            return ensureChildDirectory(sharedReal, HANDOFF_SUBDIR_NAME)
        }
    }

    private fun ensureChildDirectory(parentReal: Path, childName: String): Path {
        val childPath = parentReal.resolve(childName)
        ensureNotSymlink(childPath)
        if (!Files.exists(childPath, LinkOption.NOFOLLOW_LINKS)) {
            try {
                Files.createDirectory(childPath)
            } catch (_: FileAlreadyExistsException) {
                // Created concurrently; re-validated below.
            }
        }
        ensureNotSymlink(childPath)
        if (!Files.isDirectory(childPath, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Cache subdirectory path is not a directory")
        }
        val childReal = childPath.toRealPath()
        if (!childReal.startsWith(parentReal) || childReal == parentReal) {
            throw SecurityException("Cache subdirectory escapes expected parent directory")
        }
        return childReal
    }

    private fun resolveRealCacheDir(appContext: Context): Path? {
        val cacheDir = appContext.cacheDir ?: return null
        val cachePath = cacheDir.toPath()
        if (Files.isSymbolicLink(cachePath) || !Files.isDirectory(cachePath, LinkOption.NOFOLLOW_LINKS)) {
            return null
        }
        return try {
            cachePath.toRealPath()
        } catch (_: IOException) {
            null
        }
    }

    private fun resolveContainedChildDir(parentReal: Path, childName: String): Path? {
        val childPath = parentReal.resolve(childName)
        if (Files.isSymbolicLink(childPath) || !Files.isDirectory(childPath, LinkOption.NOFOLLOW_LINKS)) {
            return null
        }
        val childReal = try {
            childPath.toRealPath()
        } catch (_: IOException) {
            return null
        }
        return if (childReal.startsWith(parentReal) && childReal != parentReal) childReal else null
    }

    private fun resolveExistingHandoffDir(appContext: Context): Path? {
        val cacheReal = resolveRealCacheDir(appContext) ?: return null
        val sharedReal = resolveContainedChildDir(cacheReal, SHARED_CACHE_DIR_NAME) ?: return null
        return resolveContainedChildDir(sharedReal, HANDOFF_SUBDIR_NAME)
    }

    private fun sweepContainedSubdir(parentReal: Path, childName: String) {
        val targetPath = parentReal.resolve(childName)
        if (Files.isSymbolicLink(targetPath)) {
            runCatching { Files.deleteIfExists(targetPath) }
            return
        }
        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            runCatching { secureOverwriteAndDelete(targetPath, parentReal) }
            return
        }
        val targetReal = resolveContainedChildDir(parentReal, childName) ?: return
        sweepDirectoryContents(targetReal, targetReal, depth = 0, visited = HashSet())
    }

    private fun sweepDirectoryContents(
        rootReal: Path,
        currentReal: Path,
        depth: Int,
        visited: MutableSet<Path>
    ) {
        if (depth > MAX_SWEEP_DEPTH || !visited.add(currentReal)) return
        val children = try {
            Files.newDirectoryStream(currentReal).use { stream -> stream.toList() }
        } catch (_: IOException) {
            return
        }
        for (child in children) {
            if (Files.isSymbolicLink(child)) {
                runCatching { Files.deleteIfExists(child) }
                continue
            }
            if (Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                val childReal = try {
                    child.toRealPath()
                } catch (_: IOException) {
                    null
                }
                if (childReal != null && childReal.startsWith(rootReal) && childReal != rootReal) {
                    sweepDirectoryContents(rootReal, childReal, depth + 1, visited)
                    runCatching { Files.deleteIfExists(childReal) }
                }
            } else {
                runCatching { secureOverwriteAndDelete(child, rootReal) }
            }
        }
    }

    private fun secureOverwriteAndDelete(targetPath: Path, expectedRootReal: Path) {
        if (Files.isSymbolicLink(targetPath)) {
            Files.deleteIfExists(targetPath)
            return
        }
        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) return
        val realTarget = targetPath.toRealPath()
        if (!realTarget.startsWith(expectedRootReal) || realTarget == expectedRootReal) {
            throw SecurityException("Target escapes expected handoff directory")
        }
        if (Files.isRegularFile(realTarget, LinkOption.NOFOLLOW_LINKS)) {
            overwriteFileBoundedWithZeros(realTarget)
        }
        Files.deleteIfExists(realTarget)
    }

    private fun overwriteFileBoundedWithZeros(realFile: Path) {
        try {
            FileChannel.open(realFile, StandardOpenOption.WRITE).use { channel ->
                val bytesToZero = minOf(channel.size(), MAX_SECURE_ZERO_BYTES)
                if (bytesToZero > 0L) {
                    val zeroChunk = ByteArray(IO_BUFFER_BYTES)
                    var remaining = bytesToZero
                    channel.position(0L)
                    while (remaining > 0L) {
                        val toWrite = minOf(remaining, zeroChunk.size.toLong()).toInt()
                        val buffer = ByteBuffer.wrap(zeroChunk, 0, toWrite)
                        while (buffer.hasRemaining()) {
                            if (channel.write(buffer) <= 0) break
                        }
                        remaining -= toWrite.toLong()
                    }
                }
                channel.truncate(0L)
                channel.force(false)
            }
        } catch (_: IOException) {
            // Proceed to unlink the file even if zero-overwrite failed.
        }
    }

    private fun unwrapBiometricCiphertext(
        context: Context,
        vaultId: String,
        authenticatedCipher: Cipher,
        ciphertext: ByteArray
    ): ByteArray {
        return try {
            authenticatedCipher.doFinal(ciphertext)
        } catch (error: AEADBadTagException) {
            throw DecryptionAuthException("Biometric vault authentication failed", error)
        } catch (error: Exception) {
            if (isPermanentKeyInvalidation(error)) {
                clearBiometricKey(context, vaultId)
                throw KeystoreKeyInvalidatedException("Biometric key has been invalidated", error)
            }
            if (error is GeneralSecurityException ||
                error is ProviderException ||
                error is IllegalStateException
            ) {
                throw DecryptionAuthException("Biometric vault unlock failed", error)
            }
            throw error
        }
    }

    private fun isPermanentKeyInvalidation(error: Throwable): Boolean =
        error is KeyPermanentlyInvalidatedException || error is UnrecoverableKeyException

    private fun tryInitExistingEncryptCipherLocked(alias: String): Cipher? {
        val existingKey = try {
            loadExistingKeyLocked(alias)
        } catch (_: Exception) {
            return null
        } ?: return null
        return try {
            Cipher.getInstance(AES_GCM_TRANSFORMATION).apply {
                init(Cipher.ENCRYPT_MODE, existingKey)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadExistingKeyLocked(alias: String): SecretKey? {
        val keyStore = KeyStore.getInstance(KeystoreKeyManager.KEYSTORE_PROVIDER).apply {
            load(null)
        }
        if (!keyStore.containsAlias(alias)) return null
        return keyStore.getKey(alias, null) as? SecretKey
    }

    private fun generateBiometricKeyLocked(alias: String): SecretKey? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            generateBiometricKeyWithStrongBoxLocked(alias)?.let { return it }
        }
        return try {
            generateBiometricKeyWithSpec(buildBiometricKeySpec(alias, useStrongBox = false))
        } catch (_: Exception) {
            null
        }
    }

    @TargetApi(Build.VERSION_CODES.P)
    private fun generateBiometricKeyWithStrongBoxLocked(alias: String): SecretKey? {
        return try {
            generateBiometricKeyWithSpec(buildBiometricKeySpec(alias, useStrongBox = true))
        } catch (_: StrongBoxUnavailableException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun generateBiometricKeyWithSpec(spec: KeyGenParameterSpec): SecretKey {
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KeystoreKeyManager.KEYSTORE_PROVIDER
        )
        generator.init(spec)
        return generator.generateKey()
    }

    private fun buildBiometricKeySpec(alias: String, useStrongBox: Boolean): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(KEY_SIZE_BITS)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            applyStrongBiometricAuthApi30(builder)
        }
        if (useStrongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            applyStrongBoxApi28(builder)
        }
        return builder.build()
    }

    @TargetApi(Build.VERSION_CODES.R)
    private fun applyStrongBiometricAuthApi30(builder: KeyGenParameterSpec.Builder) {
        builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
    }

    @TargetApi(Build.VERSION_CODES.P)
    private fun applyStrongBoxApi28(builder: KeyGenParameterSpec.Builder) {
        builder.setIsStrongBoxBacked(true)
    }

    private fun deleteKeystoreAliasQuietly(alias: String) {
        runCatching { KeystoreKeyManager(keyAlias = alias).deleteKey() }
    }

    private fun biometricPrefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext ?: context
        return appCtx.getSharedPreferences(BIOMETRIC_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun readBiometricPref(context: Context, vaultId: String): String? = try {
        biometricPrefs(context).getString(biometricPrefKey(vaultId), null)
    } catch (_: Exception) {
        null
    }

    private fun decodeStoredBiometricBlob(encoded: String): Pair<ByteArray, ByteArray>? {
        val blob = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        return try {
            decodeBiometricBlob(blob)
        } finally {
            blob.fill(0)
        }
    }

    private fun removeBiometricPrefsEntry(context: Context, vaultId: String) {
        runCatching {
            biometricPrefs(context).edit { remove(biometricPrefKey(vaultId)) }
        }
    }

    private fun biometricPrefKey(vaultId: String): String =
        BIOMETRIC_PREF_KEY_PREFIX + sha256Hex(vaultId)

    private fun buildBiometricAad(vaultId: String, cipherSuite: VaultCipherSuite): ByteArray =
        "$BIOMETRIC_AAD_PREFIX|$vaultId|${cipherSuite.id}".toByteArray(StandardCharsets.UTF_8)

    private fun validateVaultDirectory(vaultDir: File): File {
        val rawPathStr = vaultDir.path
        if (rawPathStr.isBlank() || rawPathStr.indexOf('\u0000') >= 0) {
            throw SecurityException("Vault path is invalid")
        }
        if (rawPathStr.split('/', '\\').any { it == ".." }) {
            throw SecurityException("Vault path traversal is not allowed")
        }
        val normalized = try {
            vaultDir.toPath().toAbsolutePath().normalize()
        } catch (_: InvalidPathException) {
            throw SecurityException("Invalid vault path")
        }
        ensureNotSymlink(normalized)
        if (!Files.exists(normalized, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)
        ) {
            throw IOException("Vault directory does not exist")
        }
        val realDir = normalized.toRealPath()
        ensureNotSymlink(realDir)
        return realDir.toFile()
    }

    private fun ensureNotSymlink(path: Path) {
        if (Files.isSymbolicLink(path)) {
            throw SecurityException("Symbolic link path is forbidden")
        }
    }

    private fun clampAutoLockMinutes(minutes: Int): Int = minutes.coerceIn(
        DirectoryVaultRegistry.MIN_AUTO_LOCK_MINUTES,
        DirectoryVaultRegistry.MAX_AUTO_LOCK_MINUTES
    )

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
        val out = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val b = digest[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[b ushr 4]
            out[i * 2 + 1] = HEX_CHARS[b and 0x0F]
        }
        return String(out)
    }

    private class BoundedOutputStream(
        private val delegate: OutputStream,
        private val maxBytes: Long
    ) : OutputStream() {
        private var writtenBytes: Long = 0L

        override fun write(b: Int) {
            if (writtenBytes >= maxBytes) {
                throw SecurityException("Staged handoff file exceeds maximum allowed size")
            }
            delegate.write(b)
            writtenBytes += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (off < 0 || len < 0 || off > b.size - len) {
                throw IndexOutOfBoundsException()
            }
            if (len == 0) return
            if (len.toLong() > maxBytes - writtenBytes) {
                throw SecurityException("Staged handoff file exceeds maximum allowed size")
            }
            delegate.write(b, off, len)
            writtenBytes += len.toLong()
        }

        override fun flush() = delegate.flush()
        override fun close() = delegate.close()
    }
}
