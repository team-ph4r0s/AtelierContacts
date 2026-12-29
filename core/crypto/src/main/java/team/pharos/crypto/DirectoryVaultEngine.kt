package team.pharos.crypto

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.ArrayDeque
import java.util.Base64
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Sharded encrypted directory vault engine.
 *
 * On-disk layout inside `vaultDir`:
 * - `vault.pharos.json`: authenticated vault metadata and PBKDF2-HMAC-SHA256 / AES-256-GCM wrapped
 *   64-byte master key (`contentKey[32] || nameKey[32]`) with AAD binding `vaultId` and
 *   `cipherSuite.id`.
 * - `d/<2-char hex>/<62-char hex>`: sharded flat ciphertext directories keyed by `SHA-256(dirId)`
 *   (root uses `dirId = ""`; subdirectories use random UUID `childDirId` encrypted inside
 *   `<encName>.phd`).
 * - `<encName>.phf`: `PHRK02` encrypted file stream.
 * - `<encName>.phd`: AES-256-GCM encrypted subdirectory pointer (`0x01 || iv(12B) || ct+tag`).
 */
object DirectoryVaultEngine {
    const val CONFIG_FILE_NAME = "vault.pharos.json"
    const val ROOT_DIR_ID = ""

    private const val DATA_DIR_NAME = "d"
    private const val FILE_EXTENSION = ".phf"
    private const val DIR_EXTENSION = ".phd"
    private const val TEMP_SUFFIX = ".tmp"

    private const val DIR_NODE_VERSION: Byte = 0x01
    private const val DIR_NODE_HEADER_BYTES = 1 + CryptoVaultEngine.IV_BYTES
    private const val MIN_DIR_NODE_FILE_BYTES = DIR_NODE_HEADER_BYTES + 1 + CryptoVaultEngine.TAG_BYTES
    private const val MAX_DIR_NODE_FILE_BYTES = 512

    private const val MAX_NAME_UTF8_BYTES = 255
    private const val MAX_DIR_ID_LENGTH = 128
    private const val MAX_DISPLAY_NAME_LENGTH = 255
    private const val SIV_IV_BYTES = 16
    private const val WRAPPED_MASTER_KEY_BYTES =
        DirectoryVaultKeyHandle.MASTER_KEY_BYTES + CryptoVaultEngine.TAG_BYTES

    private const val MAX_TREE_DEPTH = 128
    private const val IO_BUFFER_BYTES = 16 * 1024
    private const val HEADER_PEEK_BYTES = 8

    private const val HMAC_ALGORITHM = "HmacSHA256"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val AES_CTR_TRANSFORMATION = "AES/CTR/NoPadding"

    private const val VAULT_CONFIG_AAD_PREFIX = "pharos-dirvault-v1"
    private const val DIR_NODE_AAD_PREFIX = "pharos-dirnode-v1"

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
    )
    private val random = SecureRandom()

    private data class WrappedMasterKey(
        val saltBase64: String,
        val nonceBase64: String,
        val wrappedMasterKeyBase64: String
    )

    private class DecodedConfigCrypto(
        val salt: ByteArray,
        val nonce: ByteArray,
        val wrappedMasterKey: ByteArray
    ) {
        fun wipe() {
            salt.fill(0)
            nonce.fill(0)
            wrappedMasterKey.fill(0)
        }
    }

    fun isVaultDirectory(dir: File): Boolean {
        return try {
            readConfig(dir)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun createVault(
        vaultDir: File,
        displayName: String,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM,
        iterations: Int = CryptoVaultEngine.DEFAULT_ITERATIONS
    ): DirectoryVaultConfig {
        val passphraseCopy = passphrase.copyOf()
        val masterKey = ByteArray(DirectoryVaultKeyHandle.MASTER_KEY_BYTES)
        try {
            val trimmedName = displayName.trim()
            require(trimmedName.isNotEmpty() && trimmedName.length <= MAX_DISPLAY_NAME_LENGTH) {
                "Display name must be 1..$MAX_DISPLAY_NAME_LENGTH characters"
            }
            require(trimmedName.none { it.code < 0x20 }) {
                "Display name contains disallowed control characters"
            }
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            validateIterations(iterations)

            val dirPath = vaultDir.toPath()
            ensureNotSymlink(dirPath)
            if (Files.exists(dirPath, LinkOption.NOFOLLOW_LINKS)) {
                if (!Files.isDirectory(dirPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Vault target path is not a directory")
                }
            } else {
                Files.createDirectories(dirPath)
            }
            ensureNotSymlink(dirPath)
            if (!Files.isDirectory(dirPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Vault directory could not be created")
            }

            val vaultReal = dirPath.toRealPath()
            val configPath = vaultReal.resolve(CONFIG_FILE_NAME)
            ensureNotSymlink(configPath)
            if (Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) {
                throw FileAlreadyExistsException(CONFIG_FILE_NAME)
            }

            val vaultId = UUID.randomUUID().toString()
            random.nextBytes(masterKey)
            val wrapped = wrapMasterKey(
                vaultId = vaultId,
                cipherSuite = cipherSuite,
                masterKey = masterKey,
                passphrase = passphraseCopy,
                iterations = iterations
            )
            val config = DirectoryVaultConfig(
                version = DirectoryVaultConfigCodec.CURRENT_VERSION,
                vaultId = vaultId,
                displayName = trimmedName,
                cipherSuite = cipherSuite,
                kdfIterations = iterations,
                saltBase64 = wrapped.saltBase64,
                masterKeyNonceBase64 = wrapped.nonceBase64,
                wrappedMasterKeyBase64 = wrapped.wrappedMasterKeyBase64,
                createdAtMillis = System.currentTimeMillis()
            )

            ensureShardDirExists(vaultReal, ROOT_DIR_ID)
            writeConfigAtomically(vaultReal, config)
            return config
        } finally {
            passphraseCopy.fill('\u0000')
            masterKey.fill(0)
        }
    }

    fun readConfig(vaultDir: File): DirectoryVaultConfig {
        val vaultReal = requireVaultDir(vaultDir)
        return readConfigFromReal(vaultReal)
    }

    private fun readConfigFromReal(vaultReal: Path): DirectoryVaultConfig {
        val configPath = vaultReal.resolve(CONFIG_FILE_NAME)
        ensureNotSymlink(configPath)
        if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) {
            throw NoSuchFileException(CONFIG_FILE_NAME)
        }
        ensureDirectChild(vaultReal, configPath)
        val rawBytes = readBoundedFile(configPath, DirectoryVaultConfigCodec.MAX_CONFIG_BYTES)
        var decoded: DecodedConfigCrypto? = null
        return try {
            val json = decodeStrictUtf8(rawBytes, "Vault config contains invalid UTF-8")
            val config = DirectoryVaultConfigCodec.decode(json)
            decoded = decodeConfigCrypto(config)
            config
        } finally {
            rawBytes.fill(0)
            decoded?.wipe()
        }
    }

    fun unlockVault(vaultDir: File, passphrase: CharArray): DirectoryVaultKeyHandle {
        val passphraseCopy = passphrase.copyOf()
        var decoded: DecodedConfigCrypto? = null
        var wrappingKey = ByteArray(0)
        var aad = ByteArray(0)
        var masterKey = ByteArray(0)
        try {
            val vaultReal = requireVaultDir(vaultDir)
            val config = try {
                readConfigFromReal(vaultReal)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Vault configuration is invalid", error)
            }
            if (passphraseCopy.isEmpty()) {
                throw DecryptionAuthException("Vault authentication failed")
            }
            decoded = try {
                decodeConfigCrypto(config)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Vault configuration is malformed", error)
            }

            wrappingKey = derivePbkdf2Key(passphraseCopy, decoded.salt, config.kdfIterations)
            aad = buildVaultConfigAad(config.vaultId, config.cipherSuite)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(wrappingKey, "AES"),
                GCMParameterSpec(CryptoVaultEngine.TAG_BITS, decoded.nonce)
            )
            cipher.updateAAD(aad)
            masterKey = try {
                cipher.doFinal(decoded.wrappedMasterKey)
            } catch (error: AEADBadTagException) {
                throw DecryptionAuthException("Vault authentication failed", error)
            }
            if (masterKey.size != DirectoryVaultKeyHandle.MASTER_KEY_BYTES) {
                throw DecryptionAuthException("Unwrapped master key has unexpected length")
            }
            return DirectoryVaultKeyHandle(masterKey, config.vaultId, config.cipherSuite)
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (error: SecurityException) {
            throw error
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw DecryptionAuthException("Vault cannot be opened", error)
        } finally {
            passphraseCopy.fill('\u0000')
            decoded?.wipe()
            wrappingKey.fill(0)
            aad.fill(0)
            masterKey.fill(0)
        }
    }

    fun unlockVaultWithRawMasterKey(
        vaultDir: File,
        rawMasterKey: ByteArray
    ): DirectoryVaultKeyHandle {
        require(rawMasterKey.size == DirectoryVaultKeyHandle.MASTER_KEY_BYTES) {
            "Raw master key must be exactly ${DirectoryVaultKeyHandle.MASTER_KEY_BYTES} bytes"
        }
        val config = readConfig(vaultDir)
        return DirectoryVaultKeyHandle(rawMasterKey, config.vaultId, config.cipherSuite)
    }

    fun changePassphrase(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        newPassphrase: CharArray,
        iterations: Int = CryptoVaultEngine.DEFAULT_ITERATIONS
    ): DirectoryVaultConfig {
        val passphraseCopy = newPassphrase.copyOf()
        var masterKey = ByteArray(0)
        try {
            require(passphraseCopy.isNotEmpty()) { "Passphrase must not be empty" }
            validateIterations(iterations)
            masterKey = handle.rawMasterKeyCopy()
            val (vaultReal, existingConfig) = verifyVaultMatchesHandle(vaultDir, handle)

            val wrapped = wrapMasterKey(
                vaultId = existingConfig.vaultId,
                cipherSuite = existingConfig.cipherSuite,
                masterKey = masterKey,
                passphrase = passphraseCopy,
                iterations = iterations
            )
            val updated = existingConfig.copy(
                kdfIterations = iterations,
                saltBase64 = wrapped.saltBase64,
                masterKeyNonceBase64 = wrapped.nonceBase64,
                wrappedMasterKeyBase64 = wrapped.wrappedMasterKeyBase64
            )
            writeConfigAtomically(vaultReal, updated)
            return updated
        } finally {
            passphraseCopy.fill('\u0000')
            masterKey.fill(0)
        }
    }

    fun listDirectory(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        dirId: String = ROOT_DIR_ID
    ): List<VaultNodeEntry> {
        ensureHandleActive(handle)
        validateDirId(dirId, allowRoot = true)
        val (vaultReal, _) = verifyVaultMatchesHandle(vaultDir, handle)
        val shardDir = resolveExistingShardDir(vaultReal, dirId)
        if (shardDir == null) {
            if (dirId.isEmpty()) return emptyList()
            throw NoSuchFileException("Vault directory not found")
        }

        var nameKey = ByteArray(0)
        var contentKey = ByteArray(0)
        try {
            val (copiedContentKey, copiedNameKey) = handle.copySubkeys()
            contentKey = copiedContentKey
            nameKey = copiedNameKey
            val childPaths = Files.newDirectoryStream(shardDir).use { stream ->
                val list = ArrayList<Path>()
                for (path in stream) {
                    list.add(path)
                }
                list
            }

            val entries = ArrayList<VaultNodeEntry>(childPaths.size)
            for (entryPath in childPaths) {
                ensureNotSymlink(entryPath)
                val attrs = Files.readAttributes(
                    entryPath,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS
                )
                if (attrs.isSymbolicLink) {
                    throw SecurityException("Symbolic link path is forbidden")
                }
                val rawName = entryPath.fileName.toString()
                if (rawName.endsWith(TEMP_SUFFIX)) {
                    continue
                }
                ensureDirectChild(shardDir, entryPath)

                when {
                    rawName.endsWith(FILE_EXTENSION) -> {
                        if (!attrs.isRegularFile) {
                            throw IOException("Vault file entry is not a regular file")
                        }
                        val encName = rawName.removeSuffix(FILE_EXTENSION)
                        val plainName = decryptNodeName(nameKey, dirId, encName)
                        entries.add(
                            VaultNodeEntry(
                                nodeId = buildFileNodeId(dirId, encName),
                                parentDirId = dirId,
                                name = plainName,
                                isDirectory = false,
                                sizeBytes = attrs.size(),
                                lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                                childDirId = null
                            )
                        )
                    }
                    rawName.endsWith(DIR_EXTENSION) -> {
                        if (!attrs.isRegularFile) {
                            throw IOException("Vault directory marker is not a regular file")
                        }
                        val encName = rawName.removeSuffix(DIR_EXTENSION)
                        val plainName = decryptNodeName(nameKey, dirId, encName)
                        val childDirId = readDirNodeChildId(
                            phdPath = entryPath,
                            contentKey = contentKey,
                            vaultId = handle.vaultId,
                            parentDirId = dirId,
                            encName = encName
                        )
                        entries.add(
                            VaultNodeEntry(
                                nodeId = childDirId,
                                parentDirId = dirId,
                                name = plainName,
                                isDirectory = true,
                                sizeBytes = 0L,
                                lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                                childDirId = childDirId
                            )
                        )
                    }
                }
            }

            entries.sortWith(
                compareByDescending<VaultNodeEntry> { it.isDirectory }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    .thenBy { it.name }
            )
            return entries
        } finally {
            nameKey.fill(0)
            contentKey.fill(0)
        }
    }

    fun createSubdirectory(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        parentDirId: String,
        name: String
    ): VaultNodeEntry {
        ensureHandleActive(handle)
        validateDirId(parentDirId, allowRoot = true)
        validateNodeName(name)
        val (vaultReal, _) = verifyVaultMatchesHandle(vaultDir, handle)
        val parentShardDir = requireOrCreateParentShardDir(vaultReal, parentDirId)

        var nameKey = ByteArray(0)
        var contentKey = ByteArray(0)
        try {
            val (copiedContentKey, copiedNameKey) = handle.copySubkeys()
            contentKey = copiedContentKey
            nameKey = copiedNameKey
            val encName = encryptNodeName(nameKey, parentDirId, name)
            val phdPath = parentShardDir.resolve(encName + DIR_EXTENSION)
            val phfPath = parentShardDir.resolve(encName + FILE_EXTENSION)
            ensureNotSymlink(phdPath)
            ensureNotSymlink(phfPath)
            if (Files.exists(phdPath, LinkOption.NOFOLLOW_LINKS) ||
                Files.exists(phfPath, LinkOption.NOFOLLOW_LINKS)
            ) {
                throw FileAlreadyExistsException("Vault node already exists")
            }

            val childDirId = UUID.randomUUID().toString()
            val childShardDir = ensureShardDirExists(vaultReal, childDirId)
            try {
                writeDirNodeAtomically(
                    parentShardDir = parentShardDir,
                    targetPhdPath = phdPath,
                    contentKey = contentKey,
                    vaultId = handle.vaultId,
                    parentDirId = parentDirId,
                    encName = encName,
                    childDirId = childDirId
                )
            } catch (error: Throwable) {
                cleanupEmptyShardQuietly(vaultReal, childShardDir)
                throw error
            }

            val attrs = Files.readAttributes(
                phdPath,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            return VaultNodeEntry(
                nodeId = childDirId,
                parentDirId = parentDirId,
                name = name,
                isDirectory = true,
                sizeBytes = 0L,
                lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                childDirId = childDirId
            )
        } finally {
            nameKey.fill(0)
            contentKey.fill(0)
        }
    }

    fun writeFileStream(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        parentDirId: String,
        name: String,
        input: InputStream
    ): VaultNodeEntry {
        ensureHandleActive(handle)
        validateDirId(parentDirId, allowRoot = true)
        validateNodeName(name)
        val (vaultReal, _) = verifyVaultMatchesHandle(vaultDir, handle)
        val parentShardDir = requireOrCreateParentShardDir(vaultReal, parentDirId)

        var nameKey = ByteArray(0)
        var contentKey = ByteArray(0)
        var tempPath: Path? = null
        try {
            val (copiedContentKey, copiedNameKey) = handle.copySubkeys()
            contentKey = copiedContentKey
            nameKey = copiedNameKey
            val encName = encryptNodeName(nameKey, parentDirId, name)
            val phfPath = parentShardDir.resolve(encName + FILE_EXTENSION)
            val phdPath = parentShardDir.resolve(encName + DIR_EXTENSION)
            ensureNotSymlink(phfPath)
            ensureNotSymlink(phdPath)
            if (Files.exists(phdPath, LinkOption.NOFOLLOW_LINKS)) {
                throw FileAlreadyExistsException("A directory with this name already exists")
            }
            if (Files.exists(phfPath, LinkOption.NOFOLLOW_LINKS)) {
                ensureDirectChild(parentShardDir, phfPath)
                if (!Files.isRegularFile(phfPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Target file path is not a regular file")
                }
            }

            val staged = createTempFileInDir(parentShardDir)
            tempPath = staged
            Files.newOutputStream(
                staged,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            ).buffered(IO_BUFFER_BYTES).use { out ->
                PharosVaultStream.encryptStreamWithMasterKey(
                    input = input,
                    output = out,
                    masterKey = contentKey,
                    suite = handle.cipherSuite
                )
                out.flush()
            }

            ensureNotSymlink(staged)
            ensureNotSymlink(phfPath)
            atomicReplaceFile(staged, phfPath)
            tempPath = null

            val attrs = Files.readAttributes(
                phfPath,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            return VaultNodeEntry(
                nodeId = buildFileNodeId(parentDirId, encName),
                parentDirId = parentDirId,
                name = name,
                isDirectory = false,
                sizeBytes = attrs.size(),
                lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                childDirId = null
            )
        } catch (error: Throwable) {
            deleteQuietly(tempPath)
            throw error
        } finally {
            nameKey.fill(0)
            contentKey.fill(0)
        }
    }

    fun readFileStream(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        parentDirId: String,
        name: String,
        output: OutputStream
    ): VaultCipherSuite {
        ensureHandleActive(handle)
        validateDirId(parentDirId, allowRoot = true)
        validateNodeName(name)
        val (vaultReal, _) = verifyVaultMatchesHandle(vaultDir, handle)
        val parentShardDir = resolveExistingShardDir(vaultReal, parentDirId)
            ?: throw NoSuchFileException("Parent directory not found")

        var nameKey = ByteArray(0)
        var contentKey = ByteArray(0)
        try {
            val (copiedContentKey, copiedNameKey) = handle.copySubkeys()
            contentKey = copiedContentKey
            nameKey = copiedNameKey
            val encName = encryptNodeName(nameKey, parentDirId, name)
            val phfPath = parentShardDir.resolve(encName + FILE_EXTENSION)
            ensureNotSymlink(phfPath)
            if (!Files.exists(phfPath, LinkOption.NOFOLLOW_LINKS)) {
                throw NoSuchFileException("Vault file not found")
            }
            ensureDirectChild(parentShardDir, phfPath)
            if (!Files.isRegularFile(phfPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Vault entry is not a regular file")
            }

            BufferedInputStream(Files.newInputStream(phfPath), IO_BUFFER_BYTES).use { bufferedIn ->
                verifyStreamHeaderMatchesSuite(bufferedIn, handle.cipherSuite)
                val actualSuite = PharosVaultStream.decryptStreamWithMasterKey(
                    input = bufferedIn,
                    output = output,
                    masterKey = contentKey
                )
                if (actualSuite != handle.cipherSuite) {
                    throw DecryptionAuthException("Vault file cipher suite mismatch")
                }
                return actualSuite
            }
        } finally {
            nameKey.fill(0)
            contentKey.fill(0)
        }
    }

    fun renameNode(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        parentDirId: String,
        oldName: String,
        newName: String
    ): VaultNodeEntry {
        return moveNode(
            vaultDir = vaultDir,
            handle = handle,
            fromDirId = parentDirId,
            toDirId = parentDirId,
            name = oldName,
            newName = newName
        )
    }

    fun moveNode(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        fromDirId: String,
        toDirId: String,
        name: String,
        newName: String = name
    ): VaultNodeEntry {
        ensureHandleActive(handle)
        validateDirId(fromDirId, allowRoot = true)
        validateDirId(toDirId, allowRoot = true)
        validateNodeName(name)
        validateNodeName(newName)
        val (vaultReal, _) = verifyVaultMatchesHandle(vaultDir, handle)

        val fromShardDir = resolveExistingShardDir(vaultReal, fromDirId)
            ?: throw NoSuchFileException("Source directory not found")
        val toShardDir = requireOrCreateParentShardDir(vaultReal, toDirId)

        var nameKey = ByteArray(0)
        var contentKey = ByteArray(0)
        try {
            val (copiedContentKey, copiedNameKey) = handle.copySubkeys()
            contentKey = copiedContentKey
            nameKey = copiedNameKey
            val oldEncName = encryptNodeName(nameKey, fromDirId, name)
            val oldPhf = fromShardDir.resolve(oldEncName + FILE_EXTENSION)
            val oldPhd = fromShardDir.resolve(oldEncName + DIR_EXTENSION)
            ensureNotSymlink(oldPhf)
            ensureNotSymlink(oldPhd)

            val isFile = Files.exists(oldPhf, LinkOption.NOFOLLOW_LINKS)
            val isDir = Files.exists(oldPhd, LinkOption.NOFOLLOW_LINKS)
            if (isFile && isDir) {
                throw IOException("Corrupt vault: conflicting file and directory nodes")
            }
            if (!isFile && !isDir) {
                throw NoSuchFileException("Source vault node not found")
            }

            if (fromDirId == toDirId && name == newName) {
                return readSingleExistingEntry(
                    shardDir = fromShardDir,
                    dirId = fromDirId,
                    plainName = name,
                    encName = oldEncName,
                    isFile = isFile,
                    oldPhf = oldPhf,
                    oldPhd = oldPhd,
                    contentKey = contentKey,
                    vaultId = handle.vaultId
                )
            }

            val newEncName = encryptNodeName(nameKey, toDirId, newName)
            val newPhf = toShardDir.resolve(newEncName + FILE_EXTENSION)
            val newPhd = toShardDir.resolve(newEncName + DIR_EXTENSION)
            ensureNotSymlink(newPhf)
            ensureNotSymlink(newPhd)
            if (Files.exists(newPhf, LinkOption.NOFOLLOW_LINKS) ||
                Files.exists(newPhd, LinkOption.NOFOLLOW_LINKS)
            ) {
                throw FileAlreadyExistsException("Destination vault node already exists")
            }

            if (isFile) {
                ensureDirectChild(fromShardDir, oldPhf)
                if (!Files.isRegularFile(oldPhf, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Source file entry is not a regular file")
                }
                moveFileWithoutOverwrite(oldPhf, newPhf)
                val attrs = Files.readAttributes(
                    newPhf,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS
                )
                return VaultNodeEntry(
                    nodeId = buildFileNodeId(toDirId, newEncName),
                    parentDirId = toDirId,
                    name = newName,
                    isDirectory = false,
                    sizeBytes = attrs.size(),
                    lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                    childDirId = null
                )
            }

            ensureDirectChild(fromShardDir, oldPhd)
            if (!Files.isRegularFile(oldPhd, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Source directory marker is not a regular file")
            }
            val childDirId = readDirNodeChildId(
                phdPath = oldPhd,
                contentKey = contentKey,
                vaultId = handle.vaultId,
                parentDirId = fromDirId,
                encName = oldEncName
            )
            if (toDirId == childDirId) {
                throw IllegalArgumentException("Cannot move a directory into itself")
            }
            if (isDescendantDirectory(
                    vaultReal = vaultReal,
                    vaultId = handle.vaultId,
                    contentKey = contentKey,
                    ancestorDirId = childDirId,
                    candidateDirId = toDirId
                )
            ) {
                throw IllegalArgumentException("Cannot move a directory into its own descendant")
            }

            writeDirNodeAtomically(
                parentShardDir = toShardDir,
                targetPhdPath = newPhd,
                contentKey = contentKey,
                vaultId = handle.vaultId,
                parentDirId = toDirId,
                encName = newEncName,
                childDirId = childDirId
            )
            try {
                Files.delete(oldPhd)
            } catch (error: Throwable) {
                deleteQuietly(newPhd)
                throw error
            }

            val attrs = Files.readAttributes(
                newPhd,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            return VaultNodeEntry(
                nodeId = childDirId,
                parentDirId = toDirId,
                name = newName,
                isDirectory = true,
                sizeBytes = 0L,
                lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                childDirId = childDirId
            )
        } finally {
            nameKey.fill(0)
            contentKey.fill(0)
        }
    }

    fun deleteNode(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle,
        parentDirId: String,
        name: String
    ): Boolean {
        ensureHandleActive(handle)
        validateDirId(parentDirId, allowRoot = true)
        validateNodeName(name)
        val (vaultReal, _) = verifyVaultMatchesHandle(vaultDir, handle)
        val parentShardDir = resolveExistingShardDir(vaultReal, parentDirId)
            ?: return false

        var nameKey = ByteArray(0)
        var contentKey = ByteArray(0)
        try {
            val (copiedContentKey, copiedNameKey) = handle.copySubkeys()
            contentKey = copiedContentKey
            nameKey = copiedNameKey
            val encName = encryptNodeName(nameKey, parentDirId, name)
            val phfPath = parentShardDir.resolve(encName + FILE_EXTENSION)
            val phdPath = parentShardDir.resolve(encName + DIR_EXTENSION)
            ensureNotSymlink(phfPath)
            ensureNotSymlink(phdPath)

            if (Files.exists(phfPath, LinkOption.NOFOLLOW_LINKS)) {
                ensureDirectChild(parentShardDir, phfPath)
                if (!Files.isRegularFile(phfPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Vault file entry is not a regular file")
                }
                return Files.deleteIfExists(phfPath)
            }

            if (Files.exists(phdPath, LinkOption.NOFOLLOW_LINKS)) {
                ensureDirectChild(parentShardDir, phdPath)
                if (!Files.isRegularFile(phdPath, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Vault directory marker is not a regular file")
                }
                val childDirId = readDirNodeChildId(
                    phdPath = phdPath,
                    contentKey = contentKey,
                    vaultId = handle.vaultId,
                    parentDirId = parentDirId,
                    encName = encName
                )
                deleteDirectoryShardRecursively(
                    vaultReal = vaultReal,
                    vaultId = handle.vaultId,
                    contentKey = contentKey,
                    dirId = childDirId,
                    visited = HashSet(),
                    depth = 0
                )
                return Files.deleteIfExists(phdPath)
            }

            return false
        } finally {
            nameKey.fill(0)
            contentKey.fill(0)
        }
    }

    private fun readSingleExistingEntry(
        shardDir: Path,
        dirId: String,
        plainName: String,
        encName: String,
        isFile: Boolean,
        oldPhf: Path,
        oldPhd: Path,
        contentKey: ByteArray,
        vaultId: String
    ): VaultNodeEntry {
        if (isFile) {
            ensureDirectChild(shardDir, oldPhf)
            val attrs = Files.readAttributes(
                oldPhf,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            if (!attrs.isRegularFile) {
                throw IOException("Vault file entry is not a regular file")
            }
            return VaultNodeEntry(
                nodeId = buildFileNodeId(dirId, encName),
                parentDirId = dirId,
                name = plainName,
                isDirectory = false,
                sizeBytes = attrs.size(),
                lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
                childDirId = null
            )
        }
        ensureDirectChild(shardDir, oldPhd)
        val attrs = Files.readAttributes(
            oldPhd,
            BasicFileAttributes::class.java,
            LinkOption.NOFOLLOW_LINKS
        )
        if (!attrs.isRegularFile) {
            throw IOException("Vault directory marker is not a regular file")
        }
        val childDirId = readDirNodeChildId(
            phdPath = oldPhd,
            contentKey = contentKey,
            vaultId = vaultId,
            parentDirId = dirId,
            encName = encName
        )
        return VaultNodeEntry(
            nodeId = childDirId,
            parentDirId = dirId,
            name = plainName,
            isDirectory = true,
            sizeBytes = 0L,
            lastModifiedMillis = attrs.lastModifiedTime().toMillis(),
            childDirId = childDirId
        )
    }

    private fun isDescendantDirectory(
        vaultReal: Path,
        vaultId: String,
        contentKey: ByteArray,
        ancestorDirId: String,
        candidateDirId: String
    ): Boolean {
        if (candidateDirId.isEmpty()) return false
        val visited = HashSet<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        visited.add(ancestorDirId)
        queue.add(ancestorDirId to 0)

        while (queue.isNotEmpty()) {
            val (currentDirId, depth) = queue.removeFirst()
            if (depth > MAX_TREE_DEPTH) {
                throw IOException("Maximum vault directory depth exceeded")
            }
            val shardDir = resolveExistingShardDir(vaultReal, currentDirId)
                ?: continue
            val children = Files.newDirectoryStream(shardDir).use { stream ->
                val list = ArrayList<Path>()
                for (path in stream) {
                    list.add(path)
                }
                list
            }
            for (child in children) {
                ensureNotSymlink(child)
                val rawName = child.fileName.toString()
                if (!rawName.endsWith(DIR_EXTENSION)) continue
                ensureDirectChild(shardDir, child)
                if (!Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) {
                    throw IOException("Vault directory marker is not a regular file")
                }
                val encName = rawName.removeSuffix(DIR_EXTENSION)
                val subDirId = readDirNodeChildId(
                    phdPath = child,
                    contentKey = contentKey,
                    vaultId = vaultId,
                    parentDirId = currentDirId,
                    encName = encName
                )
                if (subDirId == candidateDirId) {
                    return true
                }
                if (visited.add(subDirId)) {
                    queue.add(subDirId to (depth + 1))
                }
            }
        }
        return false
    }

    private fun deleteDirectoryShardRecursively(
        vaultReal: Path,
        vaultId: String,
        contentKey: ByteArray,
        dirId: String,
        visited: MutableSet<String>,
        depth: Int
    ) {
        require(dirId.isNotEmpty()) { "Refusing to delete root vault shard" }
        if (depth > MAX_TREE_DEPTH) {
            throw IOException("Maximum vault directory depth exceeded")
        }
        if (!visited.add(dirId)) {
            return
        }
        val shardDir = resolveExistingShardDir(vaultReal, dirId) ?: return
        val children = Files.newDirectoryStream(shardDir).use { stream ->
            val list = ArrayList<Path>()
            for (path in stream) {
                list.add(path)
            }
            list
        }
        for (child in children) {
            ensureNotSymlink(child)
            ensureDirectChild(shardDir, child)
            val attrs = Files.readAttributes(
                child,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS
            )
            if (attrs.isSymbolicLink) {
                throw SecurityException("Symbolic link path is forbidden")
            }
            if (!attrs.isRegularFile) {
                throw IOException("Unexpected non-file entry inside vault shard")
            }
            val rawName = child.fileName.toString()
            if (rawName.endsWith(DIR_EXTENSION)) {
                val encName = rawName.removeSuffix(DIR_EXTENSION)
                val subChildDirId = readDirNodeChildId(
                    phdPath = child,
                    contentKey = contentKey,
                    vaultId = vaultId,
                    parentDirId = dirId,
                    encName = encName
                )
                deleteDirectoryShardRecursively(
                    vaultReal = vaultReal,
                    vaultId = vaultId,
                    contentKey = contentKey,
                    dirId = subChildDirId,
                    visited = visited,
                    depth = depth + 1
                )
            }
            Files.deleteIfExists(child)
        }
        Files.deleteIfExists(shardDir)
        cleanupEmptyBucketQuietly(vaultReal, shardDir.parent)
    }

    private fun wrapMasterKey(
        vaultId: String,
        cipherSuite: VaultCipherSuite,
        masterKey: ByteArray,
        passphrase: CharArray,
        iterations: Int
    ): WrappedMasterKey {
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES)
        val nonce = ByteArray(CryptoVaultEngine.IV_BYTES)
        var wrappingKey = ByteArray(0)
        var aad = ByteArray(0)
        var wrappedBytes = ByteArray(0)
        try {
            random.nextBytes(salt)
            random.nextBytes(nonce)
            wrappingKey = derivePbkdf2Key(passphrase, salt, iterations)
            aad = buildVaultConfigAad(vaultId, cipherSuite)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(wrappingKey, "AES"),
                GCMParameterSpec(CryptoVaultEngine.TAG_BITS, nonce)
            )
            cipher.updateAAD(aad)
            wrappedBytes = cipher.doFinal(masterKey)
            val encoder = Base64.getEncoder()
            return WrappedMasterKey(
                saltBase64 = encoder.encodeToString(salt),
                nonceBase64 = encoder.encodeToString(nonce),
                wrappedMasterKeyBase64 = encoder.encodeToString(wrappedBytes)
            )
        } finally {
            salt.fill(0)
            nonce.fill(0)
            wrappingKey.fill(0)
            aad.fill(0)
            wrappedBytes.fill(0)
        }
    }

    private fun decodeConfigCrypto(config: DirectoryVaultConfig): DecodedConfigCrypto {
        val decoder = Base64.getDecoder()
        var salt = ByteArray(0)
        var nonce = ByteArray(0)
        var wrapped = ByteArray(0)
        try {
            salt = decoder.decode(config.saltBase64)
            nonce = decoder.decode(config.masterKeyNonceBase64)
            wrapped = decoder.decode(config.wrappedMasterKeyBase64)
            require(salt.size == CryptoVaultEngine.SALT_BYTES) { "Invalid vault salt length" }
            require(nonce.size == CryptoVaultEngine.IV_BYTES) { "Invalid vault nonce length" }
            require(wrapped.size == WRAPPED_MASTER_KEY_BYTES) {
                "Invalid wrapped master key length"
            }
            return DecodedConfigCrypto(salt, nonce, wrapped)
        } catch (error: Throwable) {
            salt.fill(0)
            nonce.fill(0)
            wrapped.fill(0)
            throw error
        }
    }

    private fun derivePbkdf2Key(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        validateIterations(iterations)
        require(salt.size == CryptoVaultEngine.SALT_BYTES) { "Invalid salt length" }
        val spec = PBEKeySpec(passphrase, salt, iterations, CryptoVaultEngine.KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun buildVaultConfigAad(vaultId: String, cipherSuite: VaultCipherSuite): ByteArray {
        return "$VAULT_CONFIG_AAD_PREFIX|$vaultId|${cipherSuite.id}"
            .toByteArray(StandardCharsets.UTF_8)
    }

    private fun buildDirNodeAad(vaultId: String, parentDirId: String, encName: String): ByteArray {
        return "$DIR_NODE_AAD_PREFIX|$vaultId|$parentDirId|$encName"
            .toByteArray(StandardCharsets.UTF_8)
    }

    private fun encryptNodeName(nameKey: ByteArray, dirId: String, plaintextName: String): String {
        val dirIdBytes = dirId.toByteArray(StandardCharsets.UTF_8)
        val nameBytes = plaintextName.toByteArray(StandardCharsets.UTF_8)
        var macInput = ByteArray(0)
        var macBytes = ByteArray(0)
        var iv = ByteArray(0)
        var ciphertext = ByteArray(0)
        var combined = ByteArray(0)
        try {
            macInput = buildNameMacInput(dirIdBytes, nameBytes)
            macBytes = computeHmacSha256(nameKey, macInput)
            iv = macBytes.copyOfRange(0, SIV_IV_BYTES)

            val cipher = Cipher.getInstance(AES_CTR_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(nameKey, "AES"), IvParameterSpec(iv))
            ciphertext = cipher.doFinal(nameBytes)

            combined = ByteArray(SIV_IV_BYTES + ciphertext.size)
            System.arraycopy(iv, 0, combined, 0, SIV_IV_BYTES)
            System.arraycopy(ciphertext, 0, combined, SIV_IV_BYTES, ciphertext.size)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(combined)
        } finally {
            dirIdBytes.fill(0)
            nameBytes.fill(0)
            macInput.fill(0)
            macBytes.fill(0)
            iv.fill(0)
            ciphertext.fill(0)
            combined.fill(0)
        }
    }

    private fun decryptNodeName(nameKey: ByteArray, dirId: String, encName: String): String {
        if (encName.isEmpty() || !isCanonicalUrlSafeBase64Chars(encName)) {
            throw DecryptionAuthException("Invalid encrypted filename encoding")
        }
        var raw = ByteArray(0)
        var iv = ByteArray(0)
        var ciphertext = ByteArray(0)
        var plainBytes = ByteArray(0)
        var dirIdBytes = ByteArray(0)
        var macInput = ByteArray(0)
        var expectedMac = ByteArray(0)
        var expectedIv = ByteArray(0)
        try {
            raw = try {
                Base64.getUrlDecoder().decode(encName)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Invalid encrypted filename encoding", error)
            }
            if (Base64.getUrlEncoder().withoutPadding().encodeToString(raw) != encName) {
                throw DecryptionAuthException("Non-canonical encrypted filename encoding")
            }
            if (raw.size !in (SIV_IV_BYTES + 1)..(SIV_IV_BYTES + MAX_NAME_UTF8_BYTES)) {
                throw DecryptionAuthException("Encrypted filename length out of bounds")
            }
            iv = raw.copyOfRange(0, SIV_IV_BYTES)
            ciphertext = raw.copyOfRange(SIV_IV_BYTES, raw.size)

            val cipher = Cipher.getInstance(AES_CTR_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(nameKey, "AES"), IvParameterSpec(iv))
            plainBytes = cipher.doFinal(ciphertext)

            dirIdBytes = dirId.toByteArray(StandardCharsets.UTF_8)
            macInput = buildNameMacInput(dirIdBytes, plainBytes)
            expectedMac = computeHmacSha256(nameKey, macInput)
            expectedIv = expectedMac.copyOfRange(0, SIV_IV_BYTES)
            if (!MessageDigest.isEqual(iv, expectedIv)) {
                throw DecryptionAuthException("Filename authentication failed")
            }

            val plainName = decodeStrictUtf8(plainBytes, "Decrypted filename contains invalid UTF-8")
            try {
                validateNodeName(plainName)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Decrypted filename failed validation", error)
            }
            return plainName
        } finally {
            raw.fill(0)
            iv.fill(0)
            ciphertext.fill(0)
            plainBytes.fill(0)
            dirIdBytes.fill(0)
            macInput.fill(0)
            expectedMac.fill(0)
            expectedIv.fill(0)
        }
    }

    private fun buildNameMacInput(dirIdBytes: ByteArray, nameBytes: ByteArray): ByteArray {
        val buffer = ByteBuffer.allocate(
            Int.SIZE_BYTES + dirIdBytes.size + Int.SIZE_BYTES + nameBytes.size
        )
        buffer.putInt(dirIdBytes.size)
        buffer.put(dirIdBytes)
        buffer.putInt(nameBytes.size)
        buffer.put(nameBytes)
        return buffer.array()
    }

    private fun computeHmacSha256(key: ByteArray, input: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key, HMAC_ALGORITHM))
        return mac.doFinal(input)
    }

    private fun writeDirNodeAtomically(
        parentShardDir: Path,
        targetPhdPath: Path,
        contentKey: ByteArray,
        vaultId: String,
        parentDirId: String,
        encName: String,
        childDirId: String
    ) {
        val iv = ByteArray(CryptoVaultEngine.IV_BYTES)
        val plainBytes = childDirId.toByteArray(StandardCharsets.UTF_8)
        var aad = ByteArray(0)
        var ciphertext = ByteArray(0)
        var blob = ByteArray(0)
        var tempPath: Path? = null
        try {
            random.nextBytes(iv)
            aad = buildDirNodeAad(vaultId, parentDirId, encName)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(contentKey, "AES"),
                GCMParameterSpec(CryptoVaultEngine.TAG_BITS, iv)
            )
            cipher.updateAAD(aad)
            ciphertext = cipher.doFinal(plainBytes)

            blob = ByteArray(DIR_NODE_HEADER_BYTES + ciphertext.size)
            blob[0] = DIR_NODE_VERSION
            System.arraycopy(iv, 0, blob, 1, iv.size)
            System.arraycopy(ciphertext, 0, blob, DIR_NODE_HEADER_BYTES, ciphertext.size)

            val staged = createTempFileInDir(parentShardDir)
            tempPath = staged
            Files.newOutputStream(
                staged,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            ).use { out ->
                out.write(blob)
                out.flush()
            }
            moveFileWithoutOverwrite(staged, targetPhdPath)
            tempPath = null
        } catch (error: Throwable) {
            deleteQuietly(tempPath)
            throw error
        } finally {
            iv.fill(0)
            plainBytes.fill(0)
            aad.fill(0)
            ciphertext.fill(0)
            blob.fill(0)
        }
    }

    private fun readDirNodeChildId(
        phdPath: Path,
        contentKey: ByteArray,
        vaultId: String,
        parentDirId: String,
        encName: String
    ): String {
        var raw = ByteArray(0)
        var iv = ByteArray(0)
        var ciphertext = ByteArray(0)
        var aad = ByteArray(0)
        var plainBytes = ByteArray(0)
        try {
            raw = try {
                readBoundedFile(phdPath, MAX_DIR_NODE_FILE_BYTES)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Directory metadata size out of bounds", error)
            }
            if (raw.size < MIN_DIR_NODE_FILE_BYTES) {
                throw DecryptionAuthException("Directory metadata is truncated")
            }
            if (raw[0] != DIR_NODE_VERSION) {
                throw DecryptionAuthException("Unsupported directory metadata version")
            }
            iv = raw.copyOfRange(1, DIR_NODE_HEADER_BYTES)
            ciphertext = raw.copyOfRange(DIR_NODE_HEADER_BYTES, raw.size)
            aad = buildDirNodeAad(vaultId, parentDirId, encName)

            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(contentKey, "AES"),
                GCMParameterSpec(CryptoVaultEngine.TAG_BITS, iv)
            )
            cipher.updateAAD(aad)
            plainBytes = try {
                cipher.doFinal(ciphertext)
            } catch (error: AEADBadTagException) {
                throw DecryptionAuthException("Directory metadata authentication failed", error)
            }

            val childDirId = decodeStrictUtf8(
                plainBytes,
                "Directory metadata contains invalid UTF-8"
            )
            try {
                validateDirId(childDirId, allowRoot = false)
            } catch (error: IllegalArgumentException) {
                throw DecryptionAuthException("Directory metadata contains invalid directory id", error)
            }
            return childDirId
        } finally {
            raw.fill(0)
            iv.fill(0)
            ciphertext.fill(0)
            aad.fill(0)
            plainBytes.fill(0)
        }
    }

    private fun verifyStreamHeaderMatchesSuite(
        bufferedIn: BufferedInputStream,
        expectedSuite: VaultCipherSuite
    ) {
        val peek = ByteArray(HEADER_PEEK_BYTES)
        try {
            bufferedIn.mark(HEADER_PEEK_BYTES)
            val read = readUpTo(bufferedIn, peek, 0, HEADER_PEEK_BYTES)
            bufferedIn.reset()
            if (read < PharosVaultStream.PHRK02_MAGIC.size) {
                throw DecryptionAuthException("Vault file is truncated")
            }
            when {
                CryptoVaultEngine.hasPrefix(peek, PharosVaultStream.PHRK02_MAGIC) -> {
                    if (read < HEADER_PEEK_BYTES || peek[6] != PharosVaultStream.PHRK02_VERSION) {
                        throw DecryptionAuthException("Invalid vault file header")
                    }
                    val suite = VaultCipherSuite.fromId(peek[7])
                        ?: throw DecryptionAuthException("Unsupported vault file cipher suite")
                    if (suite != expectedSuite) {
                        throw DecryptionAuthException("Vault file cipher suite mismatch")
                    }
                }
                CryptoVaultEngine.hasPrefix(peek, PharosVaultStream.PHRK01_MAGIC) -> {
                    if (read < 7 || peek[6] != PharosVaultStream.PHRK01_VERSION) {
                        throw DecryptionAuthException("Invalid vault file header")
                    }
                    if (expectedSuite != VaultCipherSuite.AES_256_GCM) {
                        throw DecryptionAuthException("Vault file cipher suite mismatch")
                    }
                }
                else -> throw DecryptionAuthException("Unsupported vault file format")
            }
        } finally {
            peek.fill(0)
        }
    }

    private fun writeConfigAtomically(vaultReal: Path, config: DirectoryVaultConfig) {
        val configPath = vaultReal.resolve(CONFIG_FILE_NAME)
        ensureNotSymlink(configPath)
        val encodedBytes = DirectoryVaultConfigCodec.encode(config).toByteArray(StandardCharsets.UTF_8)
        var tempPath: Path? = null
        try {
            val staged = createTempFileInDir(vaultReal)
            tempPath = staged
            Files.newOutputStream(
                staged,
                StandardOpenOption.WRITE,
                StandardOpenOption.TRUNCATE_EXISTING
            ).use { out ->
                out.write(encodedBytes)
                out.flush()
            }
            ensureNotSymlink(staged)
            ensureNotSymlink(configPath)
            atomicReplaceFile(staged, configPath)
            tempPath = null
        } catch (error: Throwable) {
            deleteQuietly(tempPath)
            throw error
        } finally {
            encodedBytes.fill(0)
        }
    }

    private fun verifyVaultMatchesHandle(
        vaultDir: File,
        handle: DirectoryVaultKeyHandle
    ): Pair<Path, DirectoryVaultConfig> {
        val vaultReal = requireVaultDir(vaultDir)
        val config = try {
            readConfigFromReal(vaultReal)
        } catch (error: IllegalArgumentException) {
            throw DecryptionAuthException("Vault configuration is invalid", error)
        }
        if (config.vaultId != handle.vaultId || config.cipherSuite != handle.cipherSuite) {
            throw DecryptionAuthException("Vault handle does not match vault configuration")
        }
        return vaultReal to config
    }

    private fun requireVaultDir(vaultDir: File): Path {
        val path = vaultDir.toPath()
        ensureNotSymlink(path)
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            throw NoSuchFileException("Vault directory does not exist")
        }
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Vault path is not a directory")
        }
        return path.toRealPath()
    }

    private fun shardSegments(dirId: String): Pair<String, String> {
        val dirIdBytes = dirId.toByteArray(StandardCharsets.UTF_8)
        var digest = ByteArray(0)
        return try {
            digest = MessageDigest.getInstance("SHA-256").digest(dirIdBytes)
            val hex = toLowerHex(digest)
            hex.substring(0, 2) to hex.substring(2)
        } finally {
            dirIdBytes.fill(0)
            digest.fill(0)
        }
    }

    private fun ensureShardDirExists(vaultReal: Path, dirId: String): Path {
        val (prefix, rest) = shardSegments(dirId)
        val dataDir = ensureSafeSubdir(vaultReal, DATA_DIR_NAME)
        val bucketDir = ensureSafeSubdir(dataDir, prefix)
        return ensureSafeSubdir(bucketDir, rest)
    }

    private fun requireOrCreateParentShardDir(vaultReal: Path, parentDirId: String): Path {
        return if (parentDirId.isEmpty()) {
            ensureShardDirExists(vaultReal, ROOT_DIR_ID)
        } else {
            resolveExistingShardDir(vaultReal, parentDirId)
                ?: throw NoSuchFileException("Parent directory does not exist")
        }
    }

    private fun resolveExistingShardDir(vaultReal: Path, dirId: String): Path? {
        val (prefix, rest) = shardSegments(dirId)
        val dataDir = resolveSafeExistingSubdir(vaultReal, DATA_DIR_NAME) ?: return null
        val bucketDir = resolveSafeExistingSubdir(dataDir, prefix) ?: return null
        return resolveSafeExistingSubdir(bucketDir, rest)
    }

    private fun ensureSafeSubdir(parentReal: Path, segment: String): Path {
        val child = parentReal.resolve(segment)
        ensureNotSymlink(child)
        if (!Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectory(child)
        }
        ensureNotSymlink(child)
        if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Expected vault directory segment")
        }
        val childReal = child.toRealPath()
        if (childReal.parent != parentReal) {
            throw SecurityException("Vault directory segment escapes vault root")
        }
        return childReal
    }

    private fun resolveSafeExistingSubdir(parentReal: Path, segment: String): Path? {
        val child = parentReal.resolve(segment)
        ensureNotSymlink(child)
        if (!Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            return null
        }
        if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Expected vault directory segment")
        }
        val childReal = child.toRealPath()
        if (childReal.parent != parentReal) {
            throw SecurityException("Vault directory segment escapes vault root")
        }
        return childReal
    }

    private fun ensureNotSymlink(path: Path) {
        if (Files.isSymbolicLink(path)) {
            throw SecurityException("Symbolic link path is forbidden")
        }
    }

    private fun ensureDirectChild(parentReal: Path, child: Path) {
        ensureNotSymlink(child)
        val childReal = child.toRealPath()
        if (childReal.parent != parentReal) {
            throw SecurityException("Path escapes vault directory")
        }
    }

    private fun createTempFileInDir(dirReal: Path): Path {
        val candidate = dirReal.resolve(".pharos_${UUID.randomUUID()}$TEMP_SUFFIX")
        ensureNotSymlink(candidate)
        return Files.createFile(candidate)
    }

    private fun atomicReplaceFile(source: Path, target: Path) {
        try {
            Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun moveFileWithoutOverwrite(source: Path, target: Path) {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException("Destination vault node already exists")
        }
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target)
        }
    }

    private fun cleanupEmptyShardQuietly(vaultReal: Path, shardDir: Path) {
        try {
            if (Files.isDirectory(shardDir, LinkOption.NOFOLLOW_LINKS) && isDirectoryEmpty(shardDir)) {
                Files.deleteIfExists(shardDir)
                cleanupEmptyBucketQuietly(vaultReal, shardDir.parent)
            }
        } catch (_: Exception) {
            // Best-effort cleanup of empty shard after failed marker creation.
        }
    }

    private fun cleanupEmptyBucketQuietly(vaultReal: Path, bucketDir: Path?) {
        if (bucketDir == null) return
        try {
            val dataDir = vaultReal.resolve(DATA_DIR_NAME)
            if (bucketDir.parent == dataDir &&
                !Files.isSymbolicLink(bucketDir) &&
                Files.isDirectory(bucketDir, LinkOption.NOFOLLOW_LINKS) &&
                isDirectoryEmpty(bucketDir)
            ) {
                Files.deleteIfExists(bucketDir)
            }
        } catch (_: Exception) {
            // Best-effort cleanup of empty 2-char shard bucket.
        }
    }

    private fun isDirectoryEmpty(dir: Path): Boolean {
        return Files.newDirectoryStream(dir).use { !it.iterator().hasNext() }
    }

    private fun deleteQuietly(path: Path?) {
        if (path == null) return
        try {
            if (!Files.isSymbolicLink(path)) {
                Files.deleteIfExists(path)
            }
        } catch (_: Exception) {
            // Best-effort cleanup of temporary staging file.
        }
    }

    private fun readBoundedFile(path: Path, maxBytes: Int): ByteArray {
        ensureNotSymlink(path)
        val attrs = Files.readAttributes(
            path,
            BasicFileAttributes::class.java,
            LinkOption.NOFOLLOW_LINKS
        )
        if (attrs.isSymbolicLink) {
            throw SecurityException("Symbolic link path is forbidden")
        }
        if (!attrs.isRegularFile) {
            throw IOException("Expected regular file")
        }
        if (attrs.size() > maxBytes.toLong()) {
            throw IllegalArgumentException("File exceeds maximum allowed size")
        }
        val output = WipableByteArrayOutputStream(attrs.size().toInt().coerceIn(0, maxBytes))
        val buffer = ByteArray(minOf(4096, maxBytes))
        try {
            Files.newInputStream(path).use { input ->
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalArgumentException("File exceeds maximum allowed size")
                    }
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray()
        } finally {
            buffer.fill(0)
            output.wipe()
        }
    }

    private fun readUpTo(input: InputStream, buffer: ByteArray, offset: Int, maxLen: Int): Int {
        var total = 0
        while (total < maxLen) {
            val read = input.read(buffer, offset + total, maxLen - total)
            if (read == -1) break
            total += read
        }
        return total
    }

    private fun ensureHandleActive(handle: DirectoryVaultKeyHandle) {
        check(!handle.isWiped) { "Vault key handle has been wiped" }
    }

    private fun validateIterations(iterations: Int) {
        require(
            iterations in DirectoryVaultConfigCodec.MIN_KDF_ITERATIONS..DirectoryVaultConfigCodec.MAX_KDF_ITERATIONS
        ) {
            "Invalid KDF iteration count: $iterations"
        }
    }

    private fun validateNodeName(name: String) {
        require(name.isNotBlank()) { "Node name must not be blank" }
        require(name != "." && name != "..") { "Invalid node name" }
        for (ch in name) {
            require(ch != '/' && ch != '\\' && ch != '\u0000') {
                "Node name contains forbidden character"
            }
        }
        val utf8Bytes = name.toByteArray(StandardCharsets.UTF_8)
        val utf8Size = utf8Bytes.size
        utf8Bytes.fill(0)
        require(utf8Size <= MAX_NAME_UTF8_BYTES) {
            "Node name exceeds maximum length of $MAX_NAME_UTF8_BYTES UTF-8 bytes"
        }
    }

    private fun validateDirId(dirId: String, allowRoot: Boolean) {
        if (dirId.isEmpty()) {
            require(allowRoot) { "Directory id must not be empty" }
            return
        }
        require(dirId.isNotBlank()) { "Directory id must not be blank" }
        require(dirId != "." && dirId != "..") { "Invalid directory id" }
        require(dirId.length <= MAX_DIR_ID_LENGTH) {
            "Directory id exceeds maximum length of $MAX_DIR_ID_LENGTH"
        }
        for (ch in dirId) {
            require(ch.code >= 0x20 && ch != '/' && ch != '\\' && ch != '|') {
                "Directory id contains disallowed character"
            }
        }
    }

    private fun isCanonicalUrlSafeBase64Chars(value: String): Boolean {
        for (ch in value) {
            val valid = (ch in 'A'..'Z') ||
                (ch in 'a'..'z') ||
                (ch in '0'..'9') ||
                ch == '-' ||
                ch == '_'
            if (!valid) return false
        }
        return true
    }

    private fun decodeStrictUtf8(bytes: ByteArray, errorMessage: String): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        var charBuffer: CharBuffer? = null
        return try {
            val decoded = decoder.decode(ByteBuffer.wrap(bytes))
            charBuffer = decoded
            decoded.toString()
        } catch (error: CharacterCodingException) {
            throw DecryptionAuthException(errorMessage, error)
        } finally {
            charBuffer?.let { cb ->
                if (cb.hasArray()) {
                    cb.array().fill('\u0000')
                }
            }
        }
    }

    private fun buildFileNodeId(dirId: String, encName: String): String {
        val inputBytes = "file|$dirId|$encName".toByteArray(StandardCharsets.UTF_8)
        var digest = ByteArray(0)
        return try {
            digest = MessageDigest.getInstance("SHA-256").digest(inputBytes)
            toLowerHex(digest)
        } finally {
            inputBytes.fill(0)
            digest.fill(0)
        }
    }

    private fun toLowerHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        return try {
            for (i in bytes.indices) {
                val value = bytes[i].toInt() and 0xFF
                chars[i * 2] = HEX_CHARS[value ushr 4]
                chars[i * 2 + 1] = HEX_CHARS[value and 0x0F]
            }
            String(chars)
        } finally {
            chars.fill('\u0000')
        }
    }
}
