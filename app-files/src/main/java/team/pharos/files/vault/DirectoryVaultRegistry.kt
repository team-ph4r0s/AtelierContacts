package team.pharos.files.vault

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipInputStream
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.DirectoryVaultConfig
import team.pharos.crypto.DirectoryVaultEngine
import team.pharos.crypto.DirectoryVaultKeyHandle
import team.pharos.crypto.PharosVaultStream
import team.pharos.crypto.VaultCipherSuite
import team.pharos.crypto.VaultNodeEntry
import team.pharos.files.core.ArchiveEngine
import team.pharos.interop.PharosSuiteBackupCodec

data class RegisteredVaultInfo(
    val vaultId: String,
    val displayName: String,
    val path: String,
    val cipherSuite: VaultCipherSuite,
    val exposeInDocumentsProvider: Boolean = false,
    val autoLockMinutes: Int = 5,
    val biometricEnabled: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Registry of Cryptomator-style sharded directory vaults and streaming migrator
 * from legacy `.phvault` archives.
 *
 * Only non-sensitive vault metadata is stored in private [SharedPreferences]
 * (`pharos_dir_vaults_prefs`). Passphrases and master keys are never persisted.
 */
class DirectoryVaultRegistry @JvmOverloads constructor(
    context: Context,
    private val prefs: SharedPreferences = (context.applicationContext ?: context).getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )
) {
    private val appContext: Context = context.applicationContext ?: context
    private val initLock = Any()
    private val prefsLock = Any()

    @Volatile
    private var cachedVaultsRoot: File? = null

    fun defaultVaultsRoot(): File {
        cachedVaultsRoot?.let { cached ->
            if (!isSymbolicLink(cached) && cached.exists() && cached.isDirectory) {
                return cached
            }
        }
        synchronized(initLock) {
            cachedVaultsRoot?.let { cached ->
                if (!isSymbolicLink(cached) && cached.exists() && cached.isDirectory) {
                    return cached
                }
            }
            val filesDir = appContext.filesDir
                ?: throw IOException("Application files directory is unavailable")
            val canonicalFilesDir = filesDir.canonicalFile
            val rawVaultsDir = File(canonicalFilesDir, DEFAULT_VAULTS_DIR_NAME)
            val rawPath = rawVaultsDir.toPath()
            ensureNotSymlink(rawPath)
            if (!Files.exists(rawPath, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectories(rawPath)
            }
            ensureNotSymlink(rawPath)
            if (!Files.isDirectory(rawPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Vaults root path is not a directory")
            }
            val resolved = rawPath.toRealPath().toFile()
            cachedVaultsRoot = resolved
            return resolved
        }
    }

    fun listVaults(): List<RegisteredVaultInfo> {
        val stored = synchronized(prefsLock) { readStoredVaultsLocked() }
        return stored
            .asSequence()
            .filter(::isValidExistingVault)
            .sortedWith(
                compareByDescending<RegisteredVaultInfo> { it.createdAtMillis }
                    .thenBy { it.displayName.lowercase(Locale.ROOT) }
                    .thenBy { it.vaultId }
            )
            .toList()
    }

    fun findVault(vaultId: String): RegisteredVaultInfo? {
        if (vaultId.isBlank()) return null
        val candidate = synchronized(prefsLock) {
            readStoredVaultsLocked().firstOrNull { it.vaultId == vaultId }
        } ?: return null
        return candidate.takeIf(::isValidExistingVault)
    }

    fun registerVault(
        config: DirectoryVaultConfig,
        vaultDir: File,
        exposeInDocumentsProvider: Boolean = false,
        autoLockMinutes: Int = DEFAULT_AUTO_LOCK_MINUTES,
        biometricEnabled: Boolean = false
    ): RegisteredVaultInfo {
        require(config.vaultId.isNotBlank()) { "Vault id must not be blank" }
        require(config.displayName.isNotBlank()) { "Display name must not be blank" }
        validateAutoLockMinutes(autoLockMinutes)

        val canonicalDir = validateExistingVaultDirectory(vaultDir)
        val onDiskConfig = DirectoryVaultEngine.readConfig(canonicalDir)
        require(onDiskConfig.vaultId == config.vaultId) {
            "Vault directory configuration does not match vaultId"
        }

        val createdAt = if (config.createdAtMillis > 0L) {
            config.createdAtMillis
        } else {
            System.currentTimeMillis()
        }
        val info = RegisteredVaultInfo(
            vaultId = config.vaultId,
            displayName = config.displayName,
            path = canonicalDir.path,
            cipherSuite = config.cipherSuite,
            exposeInDocumentsProvider = exposeInDocumentsProvider,
            autoLockMinutes = autoLockMinutes,
            biometricEnabled = biometricEnabled,
            createdAtMillis = createdAt
        )

        synchronized(prefsLock) {
            val current = readStoredVaultsLocked()
            val filtered = current.filterNot { existing ->
                existing.vaultId == info.vaultId ||
                    canonicalPathOrNull(existing.path) == info.path
            }
            if (filtered.size >= MAX_REGISTERED_VAULTS) {
                throw IllegalStateException("Maximum number of registered vaults exceeded")
            }
            persistVaultsLocked(filtered + info)
        }
        return info
    }

    fun updateVaultSettings(
        vaultId: String,
        exposeInDocumentsProvider: Boolean? = null,
        autoLockMinutes: Int? = null,
        biometricEnabled: Boolean? = null
    ): RegisteredVaultInfo? {
        if (vaultId.isBlank()) return null
        if (autoLockMinutes != null) {
            validateAutoLockMinutes(autoLockMinutes)
        }
        synchronized(prefsLock) {
            val current = readStoredVaultsLocked()
            val index = current.indexOfFirst { it.vaultId == vaultId }
            if (index < 0) return null
            val existing = current[index]
            val updated = existing.copy(
                exposeInDocumentsProvider = exposeInDocumentsProvider ?: existing.exposeInDocumentsProvider,
                autoLockMinutes = autoLockMinutes ?: existing.autoLockMinutes,
                biometricEnabled = biometricEnabled ?: existing.biometricEnabled
            )
            val next = current.mapIndexed { idx, item -> if (idx == index) updated else item }
            persistVaultsLocked(next)
            return updated
        }
    }

    fun unregisterVault(vaultId: String, deleteFiles: Boolean = false): Boolean {
        if (vaultId.isBlank()) return false
        synchronized(prefsLock) {
            val current = readStoredVaultsLocked()
            val target = current.firstOrNull { it.vaultId == vaultId } ?: return false
            if (deleteFiles) {
                deleteVaultDirectorySafely(target)
            }
            val updated = current.filterNot { it.vaultId == vaultId }
            persistVaultsLocked(updated)
            return true
        }
    }

    fun importExistingVault(vaultDir: File): RegisteredVaultInfo {
        val canonicalDir = validateExistingVaultDirectory(vaultDir)
        val config = DirectoryVaultEngine.readConfig(canonicalDir)
        val existing = synchronized(prefsLock) {
            readStoredVaultsLocked().firstOrNull { it.vaultId == config.vaultId }
        }
        return registerVault(
            config = config,
            vaultDir = canonicalDir,
            exposeInDocumentsProvider = existing?.exposeInDocumentsProvider ?: false,
            autoLockMinutes = existing?.autoLockMinutes ?: DEFAULT_AUTO_LOCK_MINUTES,
            biometricEnabled = existing?.biometricEnabled ?: false
        )
    }

    fun importLegacyPhvaultToDirectoryVault(
        legacyArchive: File,
        passphrase: CharArray,
        targetVaultDir: File,
        handle: DirectoryVaultKeyHandle
    ): Int {
        val passwordCopy = passphrase.copyOf()
        var vaultIn: InputStream? = null
        var pipedIn: PipedInputStream? = null
        var pipedOut: PipedOutputStream? = null
        var decryptThread: Thread? = null
        val decryptError = AtomicReference<Throwable?>()
        var consumerError: Throwable? = null
        val createdFileNodes = ArrayList<Pair<String, String>>()
        val createdDirNodes = ArrayList<Pair<String, String>>()
        var canonicalTargetVault: File? = null

        try {
            check(!handle.isWiped) { "Vault key handle has been wiped" }
            require(passwordCopy.isNotEmpty()) { "Passphrase must not be empty" }

            val canonicalArchive = validateLegacyArchiveFile(legacyArchive)
            val resolvedTargetVault = validateTargetVaultForHandle(targetVaultDir, handle)
            canonicalTargetVault = resolvedTargetVault

            val activeVaultIn = canonicalArchive.inputStream().buffered(IO_BUFFER_BYTES)
            vaultIn = activeVaultIn
            val activePipedIn = PipedInputStream(PIPE_BUFFER_BYTES)
            pipedIn = activePipedIn
            val activePipedOut = PipedOutputStream(activePipedIn)
            pipedOut = activePipedOut

            val activeDecryptThread = startLegacyDecryptThread(
                vaultIn = activeVaultIn,
                pipedOut = activePipedOut,
                passwordCopy = passwordCopy,
                decryptError = decryptError
            )
            decryptThread = activeDecryptThread

            var importedFileCount = 0
            try {
                val buffered = BufferedInputStream(activePipedIn, IO_BUFFER_BYTES)
                validateLegacyPayloadHeader(buffered)
                importedFileCount = streamZipIntoDirectoryVault(
                    buffered = buffered,
                    targetVaultDir = resolvedTargetVault,
                    handle = handle,
                    createdFileNodes = createdFileNodes,
                    createdDirNodes = createdDirNodes
                )
                drainRemainingStream(buffered)
            } catch (error: Throwable) {
                consumerError = error
            } finally {
                closeQuietly(activePipedIn)
                if (consumerError != null) {
                    activeDecryptThread.interrupt()
                }
                activeDecryptThread.join()
                passwordCopy.fill('\u0000')
            }

            val resolvedError = resolveDecryptPipeError(decryptError.get(), consumerError)
            if (resolvedError != null) {
                rollbackImportedNodes(resolvedTargetVault, handle, createdFileNodes, createdDirNodes)
                throw resolvedError
            }
            return importedFileCount
        } catch (error: Throwable) {
            val rollbackTarget = canonicalTargetVault
            if (rollbackTarget != null && (createdFileNodes.isNotEmpty() || createdDirNodes.isNotEmpty())) {
                rollbackImportedNodes(rollbackTarget, handle, createdFileNodes, createdDirNodes)
            }
            throw error
        } finally {
            passwordCopy.fill('\u0000')
            if (decryptThread == null) {
                pipedOut?.let(::closeQuietly)
                pipedIn?.let(::closeQuietly)
                vaultIn?.let(::closeQuietly)
            }
        }
    }

    private fun validateLegacyArchiveFile(legacyArchive: File): File {
        validateRawPath(legacyArchive.path)
        val rawPath = toNormalizedPath(legacyArchive)
        ensureNotSymlink(rawPath)
        if (!Files.exists(rawPath, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isRegularFile(rawPath, LinkOption.NOFOLLOW_LINKS)
        ) {
            throw IOException("Legacy vault archive does not exist")
        }
        val canonicalArchive = legacyArchive.canonicalFile
        ensureNotSymlink(canonicalArchive.toPath())
        if (canonicalArchive.length() > MAX_LEGACY_VAULT_FILE_BYTES) {
            throw SecurityException("Legacy vault archive exceeds maximum allowed size")
        }
        return canonicalArchive
    }

    private fun validateTargetVaultForHandle(
        targetVaultDir: File,
        handle: DirectoryVaultKeyHandle
    ): File {
        val canonicalTarget = validateExistingVaultDirectory(targetVaultDir)
        val config = DirectoryVaultEngine.readConfig(canonicalTarget)
        require(config.vaultId == handle.vaultId) {
            "Key handle does not match target vault"
        }
        require(config.cipherSuite == handle.cipherSuite) {
            "Key handle cipher suite does not match target vault"
        }
        return canonicalTarget
    }

    private fun startLegacyDecryptThread(
        vaultIn: InputStream,
        pipedOut: PipedOutputStream,
        passwordCopy: CharArray,
        decryptError: AtomicReference<Throwable?>
    ): Thread = Thread(
        {
            try {
                vaultIn.use { input ->
                    PharosVaultStream.decryptStream(
                        input = input,
                        output = pipedOut,
                        password = passwordCopy,
                        maxPlaintextBytes = MAX_LEGACY_VAULT_STREAM_BYTES
                    )
                }
            } catch (error: Throwable) {
                decryptError.set(error)
            } finally {
                passwordCopy.fill('\u0000')
                closeQuietly(pipedOut)
            }
        },
        "pharos-legacy-vault-import"
    ).apply {
        isDaemon = true
        start()
    }

    private fun validateLegacyPayloadHeader(buffered: BufferedInputStream) {
        val peekLen = maxOf(PHSTE1_MAGIC_BYTES.size, ZIP_MAGIC_BYTES)
        buffered.mark(peekLen + 2)
        val header = ByteArray(peekLen)
        try {
            val read = readExactBytes(buffered, header)
            buffered.reset()
            if (read == 0) {
                throw IOException("Legacy vault stream is empty")
            }
            if (read >= PHSTE1_MAGIC_BYTES.size &&
                hasPrefix(header, PHSTE1_MAGIC_BYTES)
            ) {
                throw IllegalArgumentException(
                    "Suite backup vault (PHSTE1) cannot be imported into a directory vault"
                )
            }
            if (read < ZIP_MAGIC_BYTES ||
                (!hasPrefix(header, ZIP_LOCAL_FILE_MAGIC) && !hasPrefix(header, ZIP_EMPTY_ARCHIVE_MAGIC))
            ) {
                throw IllegalArgumentException("Legacy vault payload is not a valid ZIP archive")
            }
        } finally {
            header.fill(0)
        }
    }

    private fun streamZipIntoDirectoryVault(
        buffered: BufferedInputStream,
        targetVaultDir: File,
        handle: DirectoryVaultKeyHandle,
        createdFileNodes: MutableList<Pair<String, String>>,
        createdDirNodes: MutableList<Pair<String, String>>
    ): Int {
        val dirIdByPath = HashMap<String, String>()
        dirIdByPath[""] = DirectoryVaultEngine.ROOT_DIR_ID
        val existingChildrenCache = HashMap<String, MutableMap<String, VaultNodeEntry>>()

        var entryCount = 0
        var importedFileCount = 0
        var cumulativeUncompressedBytes = 0L

        ZipInputStream(NonClosingInputStream(buffered), StandardCharsets.UTF_8).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount += 1
                if (entryCount > MAX_IMPORT_ENTRIES) {
                    throw SecurityException("Legacy archive exceeds maximum entry count")
                }

                val parsed = parseSafeArchiveEntryPath(entry.name, entry.isDirectory)
                if (parsed.isDirectory) {
                    ensureVaultDirectoryChain(
                        targetVaultDir = targetVaultDir,
                        handle = handle,
                        segments = parsed.segments,
                        dirIdByPath = dirIdByPath,
                        existingChildrenCache = existingChildrenCache,
                        createdDirNodes = createdDirNodes
                    )
                } else {
                    if (entry.size > MAX_IMPORT_ENTRY_BYTES) {
                        throw SecurityException("Legacy archive entry exceeds maximum allowed size")
                    }
                    val parentSegments = parsed.segments.dropLast(1)
                    val fileName = parsed.segments.last()
                    val parentDirId = ensureVaultDirectoryChain(
                        targetVaultDir = targetVaultDir,
                        handle = handle,
                        segments = parentSegments,
                        dirIdByPath = dirIdByPath,
                        existingChildrenCache = existingChildrenCache,
                        createdDirNodes = createdDirNodes
                    )
                    val parentChildren = loadOrCacheChildren(
                        targetVaultDir = targetVaultDir,
                        handle = handle,
                        dirId = parentDirId,
                        cache = existingChildrenCache
                    )
                    val existing = parentChildren[fileName]
                    if (existing != null && existing.isDirectory) {
                        throw IOException("Legacy archive file conflicts with existing vault directory")
                    }

                    val remainingBudget = (MAX_IMPORT_TOTAL_BYTES - cumulativeUncompressedBytes).coerceAtLeast(0L)
                    val boundedStream = NonClosingBoundedInputStream(
                        delegate = zip,
                        maxEntryBytes = MAX_IMPORT_ENTRY_BYTES,
                        maxRemainingTotalBytes = remainingBudget
                    )
                    val written = DirectoryVaultEngine.writeFileStream(
                        vaultDir = targetVaultDir,
                        handle = handle,
                        parentDirId = parentDirId,
                        name = fileName,
                        input = boundedStream
                    )
                    cumulativeUncompressedBytes += boundedStream.bytesRead
                    parentChildren[fileName] = written
                    if (existing == null) {
                        createdFileNodes.add(parentDirId to fileName)
                    }
                    importedFileCount += 1
                }
                zip.closeEntry()
            }
        }
        return importedFileCount
    }

    private fun ensureVaultDirectoryChain(
        targetVaultDir: File,
        handle: DirectoryVaultKeyHandle,
        segments: List<String>,
        dirIdByPath: MutableMap<String, String>,
        existingChildrenCache: MutableMap<String, MutableMap<String, VaultNodeEntry>>,
        createdDirNodes: MutableList<Pair<String, String>>
    ): String {
        var currentDirId = DirectoryVaultEngine.ROOT_DIR_ID
        var currentPath = ""
        for (segment in segments) {
            val nextPath = if (currentPath.isEmpty()) segment else "$currentPath/$segment"
            val cachedDirId = dirIdByPath[nextPath]
            if (cachedDirId != null) {
                currentDirId = cachedDirId
                currentPath = nextPath
                continue
            }
            val children = loadOrCacheChildren(
                targetVaultDir = targetVaultDir,
                handle = handle,
                dirId = currentDirId,
                cache = existingChildrenCache
            )
            val existing = children[segment]
            val childDirId = if (existing != null) {
                if (!existing.isDirectory) {
                    throw IOException("Legacy archive directory conflicts with existing vault file")
                }
                existing.childDirId ?: throw IOException("Corrupt vault directory entry")
            } else {
                val created = DirectoryVaultEngine.createSubdirectory(
                    vaultDir = targetVaultDir,
                    handle = handle,
                    parentDirId = currentDirId,
                    name = segment
                )
                val createdId = created.childDirId
                    ?: throw IOException("Created subdirectory missing identifier")
                children[segment] = created
                existingChildrenCache[createdId] = HashMap()
                createdDirNodes.add(currentDirId to segment)
                createdId
            }
            dirIdByPath[nextPath] = childDirId
            currentDirId = childDirId
            currentPath = nextPath
        }
        return currentDirId
    }

    private fun loadOrCacheChildren(
        targetVaultDir: File,
        handle: DirectoryVaultKeyHandle,
        dirId: String,
        cache: MutableMap<String, MutableMap<String, VaultNodeEntry>>
    ): MutableMap<String, VaultNodeEntry> {
        cache[dirId]?.let { return it }
        val entries = DirectoryVaultEngine.listDirectory(targetVaultDir, handle, dirId)
        val mapped = HashMap<String, VaultNodeEntry>(entries.size)
        for (entry in entries) {
            mapped[entry.name] = entry
        }
        cache[dirId] = mapped
        return mapped
    }

    private fun drainRemainingStream(input: InputStream) {
        val discard = ByteArray(IO_BUFFER_BYTES)
        var totalDrained = 0L
        try {
            while (true) {
                val read = input.read(discard)
                if (read == -1) break
                totalDrained += read.toLong()
                if (totalDrained > MAX_LEGACY_VAULT_STREAM_BYTES) {
                    throw SecurityException("Legacy archive trailing data exceeds allowed size")
                }
            }
        } finally {
            discard.fill(0)
        }
    }

    private fun rollbackImportedNodes(
        targetVaultDir: File,
        handle: DirectoryVaultKeyHandle,
        createdFileNodes: MutableList<Pair<String, String>>,
        createdDirNodes: MutableList<Pair<String, String>>
    ) {
        if (handle.isWiped) return
        for (index in createdFileNodes.lastIndex downTo 0) {
            val (parentDirId, name) = createdFileNodes[index]
            try {
                DirectoryVaultEngine.deleteNode(targetVaultDir, handle, parentDirId, name)
            } catch (_: Exception) {
                // Best-effort cleanup of partially imported files on failure.
            }
        }
        createdFileNodes.clear()
        for (index in createdDirNodes.lastIndex downTo 0) {
            val (parentDirId, name) = createdDirNodes[index]
            try {
                DirectoryVaultEngine.deleteNode(targetVaultDir, handle, parentDirId, name)
            } catch (_: Exception) {
                // Best-effort cleanup of partially imported directories on failure.
            }
        }
        createdDirNodes.clear()
    }

    private fun isValidExistingVault(info: RegisteredVaultInfo): Boolean {
        return try {
            val canonicalDir = validateExistingVaultDirectory(File(info.path))
            val onDiskConfig = DirectoryVaultEngine.readConfig(canonicalDir)
            onDiskConfig.vaultId == info.vaultId
        } catch (_: Exception) {
            false
        }
    }

    private fun validateExistingVaultDirectory(vaultDir: File): File {
        validateRawPath(vaultDir.path)
        val rawPath = toNormalizedPath(vaultDir)
        ensureNotSymlink(rawPath)
        ensureNoSymlinkInsideAppFiles(vaultDir)
        if (!Files.exists(rawPath, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isDirectory(rawPath, LinkOption.NOFOLLOW_LINKS)
        ) {
            throw IOException("Vault directory does not exist")
        }
        val canonicalDir = rawPath.toRealPath().toFile()
        ensureNotSymlink(canonicalDir.toPath())
        return canonicalDir
    }

    private fun deleteVaultDirectorySafely(entry: RegisteredVaultInfo) {
        validateRawPath(entry.path)
        val rawFile = File(entry.path)
        val rawPath = toNormalizedPath(rawFile)
        ensureNotSymlink(rawPath)
        ensureNoSymlinkInsideAppFiles(rawFile)
        if (!Files.exists(rawPath, LinkOption.NOFOLLOW_LINKS)) {
            return
        }
        if (!Files.isDirectory(rawPath, LinkOption.NOFOLLOW_LINKS)) {
            throw SecurityException("Vault path is not a directory")
        }
        val realPath = rawPath.toRealPath()
        if (rawPath != realPath) {
            throw SecurityException("Vault path resolves through a symbolic link")
        }
        val canonicalDir = realPath.toFile()
        ensureNotSymlink(realPath)
        if (isProtectedDirectory(canonicalDir)) {
            throw SecurityException("Refusing to delete protected directory")
        }
        val configPath = realPath.resolve(DirectoryVaultEngine.CONFIG_FILE_NAME)
        ensureNotSymlink(configPath)
        if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS) ||
            !Files.isRegularFile(configPath, LinkOption.NOFOLLOW_LINKS)
        ) {
            throw SecurityException("Target directory is not a valid vault directory")
        }
        val onDiskConfig = try {
            DirectoryVaultEngine.readConfig(canonicalDir)
        } catch (error: Exception) {
            throw SecurityException("Unable to verify vault identity before deletion", error)
        }
        if (onDiskConfig.vaultId != entry.vaultId) {
            throw SecurityException("Vault identity mismatch; refusing recursive deletion")
        }

        deleteDirectoryTreeSafely(
            canonicalVaultRoot = canonicalDir,
            target = canonicalDir,
            visitedDirs = HashSet()
        )
        if (Files.exists(realPath, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Failed to remove vault directory")
        }
    }

    private fun deleteDirectoryTreeSafely(
        canonicalVaultRoot: File,
        target: File,
        visitedDirs: MutableSet<String>
    ) {
        val targetPath = target.toPath()
        if (Files.isSymbolicLink(targetPath)) {
            Files.deleteIfExists(targetPath)
            return
        }
        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            return
        }
        val realTargetPath = targetPath.toRealPath()
        val canonicalTarget = realTargetPath.toFile()
        if (!isSameOrChildCanonical(canonicalVaultRoot, canonicalTarget)) {
            throw SecurityException("Path escapes vault directory during deletion")
        }
        if (Files.isDirectory(realTargetPath, LinkOption.NOFOLLOW_LINKS)) {
            if (!visitedDirs.add(canonicalTarget.path)) {
                return
            }
            val children = Files.newDirectoryStream(realTargetPath).use { stream ->
                val list = ArrayList<Path>()
                for (child in stream) {
                    list.add(child)
                }
                list
            }
            for (childPath in children) {
                if (Files.isSymbolicLink(childPath)) {
                    Files.deleteIfExists(childPath)
                } else {
                    deleteDirectoryTreeSafely(
                        canonicalVaultRoot = canonicalVaultRoot,
                        target = childPath.toFile(),
                        visitedDirs = visitedDirs
                    )
                }
            }
        }
        Files.deleteIfExists(realTargetPath)
    }

    private fun isProtectedDirectory(canonicalDir: File): Boolean {
        if (canonicalDir.parentFile == null) return true
        val protectedDirs = ArrayList<File>(4)
        val filesDir = resolveRealOrCanonical(try { appContext.filesDir } catch (_: Exception) { null })
        if (filesDir != null) {
            protectedDirs.add(filesDir)
            resolveRealOrCanonical(File(filesDir, DEFAULT_VAULTS_DIR_NAME))?.let(protectedDirs::add)
            resolveRealOrCanonical(File(filesDir, WORKSPACE_DIR_NAME))?.let(protectedDirs::add)
        }
        resolveRealOrCanonical(try { appContext.cacheDir } catch (_: Exception) { null })?.let(protectedDirs::add)
        return protectedDirs.any { protected ->
            isSameOrChildCanonical(canonicalDir, protected)
        }
    }

    private fun resolveRealOrCanonical(file: File?): File? {
        if (file == null) return null
        return try {
            val path = file.toPath()
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                path.toRealPath().toFile()
            } else {
                file.canonicalFile
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureNoSymlinkInsideAppFiles(candidate: File) {
        val filesDir = try {
            appContext.filesDir?.canonicalFile
        } catch (_: Exception) {
            null
        } ?: return
        val rootPath = filesDir.toPath()
        val normalized = toNormalizedPath(candidate)
        if (!normalized.startsWith(rootPath)) return
        val relative = rootPath.relativize(normalized)
        var current = rootPath
        for (i in 0 until relative.nameCount) {
            val segment = relative.getName(i)
            if (segment.toString().isEmpty()) continue
            current = current.resolve(segment)
            ensureNotSymlink(current)
        }
    }

    private fun readStoredVaultsLocked(): List<RegisteredVaultInfo> {
        val raw = prefs.getString(KEY_REGISTERED_VAULTS, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return VaultRegistryJsonCodec.decodeList(raw)
    }

    private fun persistVaultsLocked(vaults: List<RegisteredVaultInfo>) {
        val encoded = VaultRegistryJsonCodec.encodeList(vaults)
        prefs.edit { putString(KEY_REGISTERED_VAULTS, encoded) }
    }

    private fun validateAutoLockMinutes(minutes: Int) {
        require(minutes in MIN_AUTO_LOCK_MINUTES..MAX_AUTO_LOCK_MINUTES) {
            "Auto-lock timeout must be between $MIN_AUTO_LOCK_MINUTES and $MAX_AUTO_LOCK_MINUTES minutes"
        }
    }

    private fun validateRawPath(rawPath: String) {
        if (rawPath.isBlank()) {
            throw SecurityException("Vault path must not be blank")
        }
        if (rawPath.indexOf('\u0000') >= 0) {
            throw SecurityException("Vault path contains invalid null character")
        }
        if (hasParentTraversalSegment(rawPath)) {
            throw SecurityException("Path traversal segment is not allowed")
        }
    }

    private fun toNormalizedPath(file: File): Path = try {
        file.toPath().toAbsolutePath().normalize()
    } catch (_: InvalidPathException) {
        throw SecurityException("Invalid file path")
    }

    private fun ensureNotSymlink(path: Path) {
        if (Files.isSymbolicLink(path)) {
            throw SecurityException("Symbolic link path is forbidden")
        }
    }

    private fun isSymbolicLink(file: File): Boolean = try {
        Files.isSymbolicLink(file.toPath())
    } catch (_: InvalidPathException) {
        true
    }

    private fun canonicalPathOrNull(rawPath: String): String? = try {
        if (rawPath.isBlank() || rawPath.indexOf('\u0000') >= 0 || hasParentTraversalSegment(rawPath)) {
            null
        } else {
            File(rawPath).canonicalPath
        }
    } catch (_: Exception) {
        null
    }

    private fun hasParentTraversalSegment(rawPath: String): Boolean {
        if (rawPath.isEmpty()) return false
        return rawPath.split('/', '\\').any { it == ".." }
    }

    private fun isSameOrChildCanonical(root: File, candidate: File): Boolean {
        val rootPath = root.path
        val candidatePath = candidate.path
        if (candidatePath == rootPath) return true
        val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
        return candidatePath.startsWith(prefix)
    }

    private data class ParsedArchiveEntryPath(
        val segments: List<String>,
        val isDirectory: Boolean
    )

    private fun parseSafeArchiveEntryPath(
        rawEntryName: String,
        entryFlaggedDirectory: Boolean
    ): ParsedArchiveEntryPath {
        if (rawEntryName.isEmpty() || rawEntryName.indexOf('\u0000') >= 0) {
            throw SecurityException("Unsafe archive entry name")
        }
        if (rawEntryName.contains('\\') ||
            rawEntryName.startsWith("/") ||
            DRIVE_LETTER_REGEX.containsMatchIn(rawEntryName)
        ) {
            throw SecurityException("Unsafe archive entry path")
        }
        val isDirectory = entryFlaggedDirectory || rawEntryName.endsWith("/")
        val trimmed = rawEntryName.trimEnd('/')
        if (trimmed.isEmpty()) {
            throw SecurityException("Unsafe archive entry path")
        }
        val segments = trimmed.split('/')
        if (segments.size > MAX_IMPORT_NESTING_DEPTH) {
            throw SecurityException("Archive directory nesting exceeds maximum depth")
        }
        for (segment in segments) {
            if (segment.isBlank() || segment == "." || segment == "..") {
                throw SecurityException("Unsafe archive entry segment")
            }
            if (segment.any { it.code < 0x20 || it.code == 0x7F }) {
                throw SecurityException("Archive entry contains control character")
            }
            if (segment.toByteArray(StandardCharsets.UTF_8).size > MAX_SEGMENT_UTF8_BYTES) {
                throw SecurityException("Archive entry name exceeds maximum length")
            }
        }
        return ParsedArchiveEntryPath(segments = segments, isDirectory = isDirectory)
    }

    private class NonClosingInputStream(
        private val delegate: InputStream
    ) : InputStream() {
        override fun read(): Int = delegate.read()

        override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)

        override fun close() {
            // Keep underlying stream open so trailing bytes can be drained after ZIP EOF.
        }
    }

    private class NonClosingBoundedInputStream(
        private val delegate: InputStream,
        private val maxEntryBytes: Long,
        private val maxRemainingTotalBytes: Long
    ) : InputStream() {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val single = delegate.read()
            if (single == -1) return -1
            recordBytes(1L)
            return single
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || off > b.size - len) {
                throw IndexOutOfBoundsException()
            }
            if (len == 0) return 0
            val allowedRemaining = minOf(maxEntryBytes - bytesRead, maxRemainingTotalBytes - bytesRead)
            val maxReadNow = if (allowedRemaining >= Int.MAX_VALUE.toLong()) {
                len
            } else {
                minOf(len.toLong(), allowedRemaining + 1L).toInt().coerceAtLeast(1)
            }
            val count = delegate.read(b, off, maxReadNow)
            if (count == -1) return -1
            recordBytes(count.toLong())
            return count
        }

        override fun close() {
            // Leave underlying ZipInputStream open for subsequent entries.
        }

        private fun recordBytes(count: Long) {
            if (count <= 0L) return
            if (count > maxEntryBytes - bytesRead) {
                throw SecurityException("Legacy archive entry exceeds maximum allowed size")
            }
            if (count > maxRemainingTotalBytes - bytesRead) {
                throw SecurityException("Legacy archive exceeds maximum uncompressed size limit")
            }
            bytesRead += count
        }
    }

    private fun readExactBytes(input: InputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val read = input.read(target, total, target.size - total)
            if (read == -1) return total
            total += read
        }
        return total
    }

    private fun hasPrefix(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    private fun resolveDecryptPipeError(decryptError: Throwable?, consumerError: Throwable?): Throwable? {
        if (consumerError == null) return decryptError
        if (decryptError is DecryptionAuthException && !isPipeClosedError(decryptError)) {
            return decryptError
        }
        if (decryptError != null && !isPipeClosedError(decryptError) && consumerError is IOException) {
            return decryptError
        }
        return consumerError
    }

    private fun isPipeClosedError(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is InterruptedIOException) return true
            val message = current.message
            if (current is IOException && message != null &&
                (message.contains("Pipe closed", ignoreCase = true) ||
                    message.contains("Read end dead", ignoreCase = true) ||
                    message.contains("Pipe broken", ignoreCase = true))
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    private fun closeQuietly(stream: AutoCloseable) {
        try {
            stream.close()
        } catch (_: Exception) {
            // Stream already closed or aborted.
        }
    }

    companion object {
        const val PREFS_NAME = "pharos_dir_vaults_prefs"
        const val DEFAULT_VAULTS_DIR_NAME = "vaults"
        const val DEFAULT_AUTO_LOCK_MINUTES = 5
        const val MIN_AUTO_LOCK_MINUTES = 0
        const val MAX_AUTO_LOCK_MINUTES = 24 * 60
        const val MAX_REGISTERED_VAULTS = 256
        const val MAX_IMPORT_ENTRIES = ArchiveEngine.MAX_ENTRIES
        const val MAX_IMPORT_ENTRY_BYTES = ArchiveEngine.MAX_UNCOMPRESSED_BYTES
        const val MAX_IMPORT_TOTAL_BYTES = ArchiveEngine.MAX_UNCOMPRESSED_BYTES

        private const val KEY_REGISTERED_VAULTS = "registered_vaults_json"
        private const val WORKSPACE_DIR_NAME = "workspace"
        private const val IO_BUFFER_BYTES = 8 * 1024
        private const val PIPE_BUFFER_BYTES = 64 * 1024
        private const val MAX_LEGACY_VAULT_STREAM_BYTES = MAX_IMPORT_TOTAL_BYTES + 16L * 1024L * 1024L
        private const val MAX_LEGACY_VAULT_FILE_BYTES = MAX_LEGACY_VAULT_STREAM_BYTES + 8L * 1024L * 1024L
        private const val MAX_IMPORT_NESTING_DEPTH = 32
        private const val MAX_SEGMENT_UTF8_BYTES = 255
        private const val ZIP_MAGIC_BYTES = 4

        private val PHSTE1_MAGIC_BYTES = PharosSuiteBackupCodec.MAGIC_TEXT.toByteArray(StandardCharsets.US_ASCII)
        private val ZIP_LOCAL_FILE_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val ZIP_EMPTY_ARCHIVE_MAGIC = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
        private val DRIVE_LETTER_REGEX = Regex("^[A-Za-z]:")
    }
}

private object VaultRegistryJsonCodec {
    private const val MAX_JSON_BYTES = 256 * 1024
    private const val HEX_CHARS = "0123456789abcdef"

    private const val FIELD_VAULT_ID = "vaultId"
    private const val FIELD_DISPLAY_NAME = "displayName"
    private const val FIELD_PATH = "path"
    private const val FIELD_CIPHER_SUITE = "cipherSuite"
    private const val FIELD_EXPOSE_IN_DOCUMENTS_PROVIDER = "exposeInDocumentsProvider"
    private const val FIELD_AUTO_LOCK_MINUTES = "autoLockMinutes"
    private const val FIELD_BIOMETRIC_ENABLED = "biometricEnabled"
    private const val FIELD_CREATED_AT_MILLIS = "createdAtMillis"

    fun encodeList(vaults: List<RegisteredVaultInfo>): String {
        val sb = StringBuilder(vaults.size * 192 + 4)
        sb.append('[')
        for (index in vaults.indices) {
            if (index > 0) sb.append(',')
            appendVaultObject(sb, vaults[index])
        }
        sb.append(']')
        return sb.toString()
    }

    fun decodeList(json: String): List<RegisteredVaultInfo> {
        if (json.isBlank()) return emptyList()
        if (json.length > MAX_JSON_BYTES || json.toByteArray(StandardCharsets.UTF_8).size > MAX_JSON_BYTES) {
            return emptyList()
        }
        return try {
            val reader = RegistryJsonReader(json)
            val parsed = reader.readVaultArray()
            reader.skipWhitespace()
            if (!reader.isAtEnd()) emptyList() else parsed
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun appendVaultObject(sb: StringBuilder, item: RegisteredVaultInfo) {
        sb.append('{')
        appendStringField(sb, FIELD_VAULT_ID, item.vaultId, comma = false)
        appendStringField(sb, FIELD_DISPLAY_NAME, item.displayName, comma = true)
        appendStringField(sb, FIELD_PATH, item.path, comma = true)
        appendStringField(sb, FIELD_CIPHER_SUITE, item.cipherSuite.name, comma = true)
        appendBooleanField(sb, FIELD_EXPOSE_IN_DOCUMENTS_PROVIDER, item.exposeInDocumentsProvider, comma = true)
        appendIntField(sb, FIELD_AUTO_LOCK_MINUTES, item.autoLockMinutes, comma = true)
        appendBooleanField(sb, FIELD_BIOMETRIC_ENABLED, item.biometricEnabled, comma = true)
        appendLongField(sb, FIELD_CREATED_AT_MILLIS, item.createdAtMillis, comma = true)
        sb.append('}')
    }

    private fun appendStringField(sb: StringBuilder, name: String, value: String, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':')
        appendQuotedString(sb, value)
    }

    private fun appendBooleanField(sb: StringBuilder, name: String, value: Boolean, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':').append(if (value) "true" else "false")
    }

    private fun appendIntField(sb: StringBuilder, name: String, value: Int, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':').append(value)
    }

    private fun appendLongField(sb: StringBuilder, name: String, value: Long, comma: Boolean) {
        if (comma) sb.append(',')
        appendQuotedString(sb, name)
        sb.append(':').append(value)
    }

    private fun appendQuotedString(sb: StringBuilder, value: String) {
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

    private class RegistryJsonReader(private val input: String) {
        private var pos: Int = 0

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length) {
                when (input[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }

        fun readVaultArray(): List<RegisteredVaultInfo> {
            val result = ArrayList<RegisteredVaultInfo>()
            skipWhitespace()
            expect('[')
            skipWhitespace()
            if (peek(']')) {
                pos++
                return result
            }
            while (true) {
                skipWhitespace()
                val item = readVaultObject()
                if (item != null && result.size < DirectoryVaultRegistry.MAX_REGISTERED_VAULTS) {
                    result.add(item)
                }
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    ']' -> return result
                    else -> throw IllegalArgumentException("Malformed JSON array")
                }
            }
        }

        private fun readVaultObject(): RegisteredVaultInfo? {
            var vaultId: String? = null
            var displayName: String? = null
            var path: String? = null
            var cipherSuiteName: String? = null
            var exposeInDocs = false
            var autoLockMinutes = DirectoryVaultRegistry.DEFAULT_AUTO_LOCK_MINUTES.toLong()
            var biometricEnabled = false
            var createdAtMillis = 0L

            expect('{')
            skipWhitespace()
            if (peek('}')) {
                pos++
                return null
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                when (key) {
                    FIELD_VAULT_ID -> vaultId = readString()
                    FIELD_DISPLAY_NAME -> displayName = readString()
                    FIELD_PATH -> path = readString()
                    FIELD_CIPHER_SUITE -> cipherSuiteName = readString()
                    FIELD_EXPOSE_IN_DOCUMENTS_PROVIDER -> exposeInDocs = readBoolean()
                    FIELD_AUTO_LOCK_MINUTES -> autoLockMinutes = readLong()
                    FIELD_BIOMETRIC_ENABLED -> biometricEnabled = readBoolean()
                    FIELD_CREATED_AT_MILLIS -> createdAtMillis = readLong()
                    else -> skipValue(depth = 0)
                }
                skipWhitespace()
                when (nextChar()) {
                    ',' -> skipWhitespace()
                    '}' -> break
                    else -> throw IllegalArgumentException("Malformed JSON object")
                }
            }

            val id = vaultId?.takeIf { it.isNotBlank() } ?: return null
            val name = displayName?.takeIf { it.isNotBlank() } ?: return null
            val vaultPath = path?.takeIf { it.isNotBlank() } ?: return null
            val suite = VaultCipherSuite.values().firstOrNull { it.name == cipherSuiteName } ?: return null
            val clampedAutoLock = autoLockMinutes.coerceIn(
                DirectoryVaultRegistry.MIN_AUTO_LOCK_MINUTES.toLong(),
                DirectoryVaultRegistry.MAX_AUTO_LOCK_MINUTES.toLong()
            ).toInt()
            val safeCreatedAt = createdAtMillis.coerceAtLeast(0L)
            return RegisteredVaultInfo(
                vaultId = id,
                displayName = name,
                path = vaultPath,
                cipherSuite = suite,
                exposeInDocumentsProvider = exposeInDocs,
                autoLockMinutes = clampedAutoLock,
                biometricEnabled = biometricEnabled,
                createdAtMillis = safeCreatedAt
            )
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(readEscape())
                    ch.code < 0x20 -> throw IllegalArgumentException("Unescaped control character")
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string literal")
        }

        private fun readEscape(): Char {
            if (pos >= input.length) throw IllegalArgumentException("Unterminated escape")
            return when (input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> readUnicodeEscape()
                else -> throw IllegalArgumentException("Invalid escape sequence")
            }
        }

        private fun readUnicodeEscape(): Char {
            if (pos + 4 > input.length) throw IllegalArgumentException("Incomplete unicode escape")
            var code = 0
            for (i in 0 until 4) {
                val ch = input[pos + i]
                val nibble = when (ch) {
                    in '0'..'9' -> ch - '0'
                    in 'a'..'f' -> ch - 'a' + 10
                    in 'A'..'F' -> ch - 'A' + 10
                    else -> throw IllegalArgumentException("Invalid unicode escape")
                }
                code = (code shl 4) or nibble
            }
            pos += 4
            return code.toChar()
        }

        private fun readBoolean(): Boolean {
            return when {
                input.startsWith("true", pos) -> {
                    pos += 4
                    true
                }
                input.startsWith("false", pos) -> {
                    pos += 5
                    false
                }
                else -> throw IllegalArgumentException("Expected boolean")
            }
        }

        private fun readLong(): Long {
            val start = pos
            if (pos < input.length && input[pos] == '-') pos++
            val digitsStart = pos
            while (pos < input.length && input[pos] in '0'..'9') {
                pos++
            }
            if (pos == digitsStart) throw IllegalArgumentException("Expected integer")
            return input.substring(start, pos).toLong()
        }

        private fun skipValue(depth: Int) {
            if (depth > 8) throw IllegalArgumentException("JSON nesting too deep")
            skipWhitespace()
            if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
            when (input[pos]) {
                '"' -> readString()
                '{' -> {
                    pos++
                    skipWhitespace()
                    if (peek('}')) {
                        pos++
                        return
                    }
                    while (true) {
                        skipWhitespace()
                        readString()
                        skipWhitespace()
                        expect(':')
                        skipValue(depth + 1)
                        skipWhitespace()
                        when (nextChar()) {
                            ',' -> continue
                            '}' -> return
                            else -> throw IllegalArgumentException("Malformed skipped object")
                        }
                    }
                }
                '[' -> {
                    pos++
                    skipWhitespace()
                    if (peek(']')) {
                        pos++
                        return
                    }
                    while (true) {
                        skipValue(depth + 1)
                        skipWhitespace()
                        when (nextChar()) {
                            ',' -> continue
                            ']' -> return
                            else -> throw IllegalArgumentException("Malformed skipped array")
                        }
                    }
                }
                't' -> readBoolean()
                'f' -> readBoolean()
                'n' -> {
                    if (!input.startsWith("null", pos)) throw IllegalArgumentException("Invalid literal")
                    pos += 4
                }
                else -> {
                    if (input[pos] == '-') pos++
                    val digitStart = pos
                    while (pos < input.length && input[pos] in '0'..'9') pos++
                    if (pos == digitStart) throw IllegalArgumentException("Invalid number")
                    if (pos < input.length && input[pos] == '.') {
                        pos++
                        while (pos < input.length && input[pos] in '0'..'9') pos++
                    }
                    if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                        pos++
                        if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                        while (pos < input.length && input[pos] in '0'..'9') pos++
                    }
                }
            }
        }

        private fun expect(expected: Char) {
            if (pos >= input.length || input[pos] != expected) {
                throw IllegalArgumentException("Unexpected token")
            }
            pos++
        }

        private fun peek(expected: Char): Boolean = pos < input.length && input[pos] == expected

        private fun nextChar(): Char {
            if (pos >= input.length) throw IllegalArgumentException("Unexpected end of JSON")
            return input[pos++]
        }
    }
}
