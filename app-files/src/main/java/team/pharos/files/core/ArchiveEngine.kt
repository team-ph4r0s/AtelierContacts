package team.pharos.files.core

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream
import team.pharos.crypto.VaultCipherSuite
import team.pharos.interop.PharosSuiteBackupCodec

object ArchiveEngine {
    const val MAX_ENTRIES = 1000
    const val MAX_UNCOMPRESSED_BYTES = 64L * 1024L * 1024L
    const val MIN_PASSPHRASE_LENGTH = 8

    private const val IO_BUFFER_BYTES = 8 * 1024
    private const val PIPE_BUFFER_BYTES = 64 * 1024
    private const val MAX_VAULT_STREAM_BYTES = MAX_UNCOMPRESSED_BYTES + 16L * 1024L * 1024L
    // Worst-case PHAR03 cascade overhead (+52B/chunk) for 80 MiB at MIN_CHUNK_SIZE (1024B) is ~4.06 MiB; allow 8 MiB headroom.
    private const val MAX_VAULT_FILE_BYTES = MAX_VAULT_STREAM_BYTES + 8L * 1024L * 1024L
    private const val MAX_SUITE_PLAINTEXT_BYTES = 65L * 1024L * 1024L
    private val PHSTE1_MAGIC_BYTES = PharosSuiteBackupCodec.MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
    private const val TAR_BLOCK_SIZE = 512
    private const val MAX_TAR_ARCHIVE_BYTES =
        MAX_UNCOMPRESSED_BYTES + (MAX_ENTRIES + 2L) * TAR_BLOCK_SIZE * 2L
    private const val TAR_NAME_OFFSET = 0
    private const val TAR_NAME_LENGTH = 100
    private const val TAR_MODE_OFFSET = 100
    private const val TAR_MODE_LENGTH = 8
    private const val TAR_UID_OFFSET = 108
    private const val TAR_UID_LENGTH = 8
    private const val TAR_GID_OFFSET = 116
    private const val TAR_GID_LENGTH = 8
    private const val TAR_SIZE_OFFSET = 124
    private const val TAR_SIZE_LENGTH = 12
    private const val TAR_MTIME_OFFSET = 136
    private const val TAR_MTIME_LENGTH = 12
    private const val TAR_CHKSUM_OFFSET = 148
    private const val TAR_CHKSUM_LENGTH = 8
    private const val TAR_TYPEFLAG_OFFSET = 156
    private const val TAR_MAGIC_OFFSET = 257
    private const val TAR_MAGIC = "ustar\u0000"
    private const val TAR_VERSION_OFFSET = 263
    private const val TAR_VERSION = "00"
    private const val TAR_PREFIX_OFFSET = 345
    private const val TAR_PREFIX_LENGTH = 155

    private const val TAR_TYPE_FILE: Byte = '0'.code.toByte()
    private const val TAR_TYPE_FILE_LEGACY: Byte = 0
    private const val TAR_TYPE_HARDLINK: Byte = '1'.code.toByte()
    private const val TAR_TYPE_SYMLINK: Byte = '2'.code.toByte()
    private const val TAR_TYPE_DIR: Byte = '5'.code.toByte()

    private val DRIVE_LETTER_REGEX = Regex("^[A-Za-z]:")

    private data class CollectedEntry(
        val file: File,
        val entryName: String,
        val isDirectory: Boolean
    )

    private data class TarHeader(
        val name: String,
        val sizeBytes: Long,
        val typeFlag: Byte
    )

    /**
     * Resolves [entryName] safely inside [destDir], rejecting traversal, absolute paths,
     * null bytes, backslashes, Windows drive prefixes, and escaping canonical paths.
     */
    fun resolveSafeDestination(destDir: File, entryName: String): File {
        if (entryName.isEmpty() || entryName.contains('\u0000')) {
            throw SecurityException("Unsafe archive entry name")
        }
        if (entryName.contains('\\') || entryName.startsWith("/") || DRIVE_LETTER_REGEX.containsMatchIn(entryName)) {
            throw SecurityException("Unsafe archive entry path")
        }
        val trimmed = entryName.trimEnd('/')
        if (trimmed.isEmpty()) {
            throw SecurityException("Unsafe archive entry path")
        }
        val segments = trimmed.split('/')
        for (segment in segments) {
            if (segment.isEmpty() || segment == "." || segment == "..") {
                throw SecurityException("Unsafe archive entry segment")
            }
        }

        val canonicalDest = destDir.canonicalFile
        val canonicalTarget = File(canonicalDest, trimmed).canonicalFile
        ensureSafeContainedTarget(canonicalDest, canonicalTarget)
        return canonicalTarget
    }

    fun createZip(sources: List<File>, outputZip: File): Int {
        val entries = collectEntries(sources)
        val targetFile = outputZip.canonicalFile
        val parentDir = targetFile.parentFile
            ?: throw IllegalArgumentException("Invalid ZIP output path")
        ensureDirectory(parentDir)
        var tempFile: File? = null
        var succeeded = false
        try {
            val activeTempFile = Files.createTempFile(parentDir.toPath(), ".zip_", ".tmp").toFile()
            tempFile = activeTempFile
            val count = activeTempFile.outputStream().buffered(IO_BUFFER_BYTES).use { rawOut ->
                writeZipToStream(entries, rawOut)
            }
            moveReplacing(activeTempFile, targetFile)
            succeeded = true
            return count
        } finally {
            if (!succeeded) {
                tempFile?.delete()
            }
        }
    }

    fun listZip(zipFile: File): List<ArchiveEntryInfo> {
        val results = mutableListOf<ArchiveEntryInfo>()
        ZipFile(zipFile, Charsets.UTF_8).use { zip ->
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                if (results.size >= MAX_ENTRIES) {
                    throw SecurityException("Archive exceeds maximum entry count")
                }
                val entry = enumeration.nextElement()
                results.add(
                    ArchiveEntryInfo(
                        name = entry.name,
                        sizeBytes = if (entry.isDirectory) 0L else entry.size.coerceAtLeast(0L),
                        isDirectory = entry.isDirectory
                    )
                )
            }
        }
        return results.toList()
    }

    fun extractZip(zipFile: File, destDir: File): Int {
        val canonicalDest = destDir.canonicalFile
        var stagingDir: File? = null
        return try {
            val entryCount = zipFile.inputStream().buffered(IO_BUFFER_BYTES).use { rawIn ->
                extractZipStreamStaged(rawIn, canonicalDest) {
                    stagingDir ?: createStagingDirectory(canonicalDest).also { stagingDir = it }
                }
            }
            val activeStaging = stagingDir
            if (activeStaging != null) {
                moveStagingIntoDestination(activeStaging, canonicalDest)
            }
            entryCount
        } finally {
            stagingDir?.let { deleteRecursivelyQuietly(it) }
        }
    }

    fun createTar(sources: List<File>, outputTar: File): Int {
        val entries = collectEntries(sources)
        val targetFile = outputTar.canonicalFile
        val parentDir = targetFile.parentFile
            ?: throw IllegalArgumentException("Invalid TAR output path")
        ensureDirectory(parentDir)
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var totalBytes = 0L
        var tempFile: File? = null
        var succeeded = false

        try {
            val activeTempFile = Files.createTempFile(parentDir.toPath(), ".tar_", ".tmp").toFile()
            tempFile = activeTempFile
            activeTempFile.outputStream().buffered(IO_BUFFER_BYTES).use { output ->
                for (item in entries) {
                    val entrySize = if (item.isDirectory) 0L else item.file.length()
                    totalBytes = checkCumulativeSize(totalBytes, entrySize)
                    val header = encodeTarHeader(
                        entryName = item.entryName,
                        sizeBytes = entrySize,
                        lastModifiedMillis = item.file.lastModified(),
                        isDirectory = item.isDirectory
                    )
                    output.write(header)
                    if (!item.isDirectory) {
                        ensureSafeNotSymlink(item.file)
                        var writtenForEntry = 0L
                        item.file.inputStream().buffered(IO_BUFFER_BYTES).use { input ->
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                writtenForEntry += read
                                if (writtenForEntry > entrySize) {
                                    throw IllegalStateException("File grew while creating TAR archive")
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                        if (writtenForEntry != entrySize) {
                            throw IllegalStateException("File shrank while creating TAR archive")
                        }
                        writeTarPadding(output, entrySize)
                    }
                }
                val endMarker = ByteArray(TAR_BLOCK_SIZE * 2)
                output.write(endMarker)
                output.flush()
            }
            moveReplacing(activeTempFile, targetFile)
            succeeded = true
            return entries.size
        } finally {
            if (!succeeded) {
                tempFile?.delete()
            }
        }
    }

    fun listTar(tarFile: File): List<ArchiveEntryInfo> {
        val results = mutableListOf<ArchiveEntryInfo>()
        var totalPayloadBytes = 0L
        var totalArchiveBytes = 0L
        tarFile.inputStream().buffered(IO_BUFFER_BYTES).use { input ->
            while (true) {
                totalArchiveBytes = checkTarArchiveBytes(totalArchiveBytes, TAR_BLOCK_SIZE.toLong())
                val header = readNextTarHeader(input) ?: break
                if (results.size >= MAX_ENTRIES) {
                    throw SecurityException("Archive exceeds maximum entry count")
                }
                val isDir = validateTarEntryType(header.typeFlag)
                if (isDir && header.sizeBytes != 0L) {
                    throw IllegalArgumentException("Invalid TAR directory entry size")
                }
                val entrySize = if (isDir) 0L else header.sizeBytes
                if (!isDir) {
                    totalPayloadBytes = checkCumulativeSize(totalPayloadBytes, entrySize)
                }
                results.add(
                    ArchiveEntryInfo(
                        name = header.name,
                        sizeBytes = entrySize,
                        isDirectory = isDir
                    )
                )
                if (!isDir && entrySize > 0L) {
                    val skipCount = entrySize + tarPaddingSize(entrySize)
                    totalArchiveBytes = checkTarArchiveBytes(totalArchiveBytes, skipCount)
                    skipFully(input, skipCount)
                }
            }
        }
        return results.toList()
    }

    fun extractTar(tarFile: File, destDir: File): Int {
        val canonicalDest = destDir.canonicalFile
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var stagingDir: File? = null
        var entryCount = 0
        var totalBytes = 0L
        var totalArchiveBytes = 0L

        return try {
            tarFile.inputStream().buffered(IO_BUFFER_BYTES).use { input ->
                while (true) {
                    totalArchiveBytes = checkTarArchiveBytes(totalArchiveBytes, TAR_BLOCK_SIZE.toLong())
                    val header = readNextTarHeader(input) ?: break
                    entryCount += 1
                    if (entryCount > MAX_ENTRIES) {
                        throw SecurityException("Archive exceeds maximum entry count")
                    }
                    val isDirectory = validateTarEntryType(header.typeFlag)
                    if (isDirectory && header.sizeBytes != 0L) {
                        throw IllegalArgumentException("Invalid TAR directory entry size")
                    }

                    resolveSafeDestination(canonicalDest, header.name)
                    ensureNoSymlinkSegments(canonicalDest, header.name)
                    val activeStaging = stagingDir ?: createStagingDirectory(canonicalDest).also { stagingDir = it }
                    val stagedTarget = resolveSafeDestination(activeStaging, header.name)
                    if (isDirectory) {
                        ensureDirectory(stagedTarget)
                    } else {
                        totalBytes = checkCumulativeSize(totalBytes, header.sizeBytes)
                        val padding = tarPaddingSize(header.sizeBytes)
                        totalArchiveBytes = checkTarArchiveBytes(totalArchiveBytes, header.sizeBytes + padding)
                        extractTarFileEntry(input, stagedTarget, header.sizeBytes, buffer)
                        if (padding > 0L) {
                            skipFully(input, padding)
                        }
                    }
                }
            }
            val activeStaging = stagingDir
            if (activeStaging != null) {
                moveStagingIntoDestination(activeStaging, canonicalDest)
            }
            entryCount
        } finally {
            stagingDir?.let { deleteRecursivelyQuietly(it) }
        }
    }

    private fun validateTarEntryType(typeFlag: Byte): Boolean {
        if (typeFlag == TAR_TYPE_SYMLINK || typeFlag == TAR_TYPE_HARDLINK) {
            throw SecurityException("TAR archive contains forbidden link entry")
        }
        val isRegularFile = typeFlag == TAR_TYPE_FILE || typeFlag == TAR_TYPE_FILE_LEGACY
        val isDirectory = typeFlag == TAR_TYPE_DIR
        if (!isRegularFile && !isDirectory) {
            throw SecurityException("Unsupported TAR entry type: $typeFlag")
        }
        return isDirectory
    }

    fun createPhVault(
        sources: List<File>,
        outputVault: File,
        passphrase: CharArray,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM
    ): Int {
        requireValidPassphrase(passphrase)
        val entries = collectEntries(sources)
        if (isSymbolicLink(outputVault)) {
            throw SecurityException("Refusing to overwrite symbolic link")
        }
        val targetFile = outputVault.canonicalFile
        val parentDir = targetFile.parentFile
            ?: throw IllegalArgumentException("Invalid vault output path")
        ensureDirectory(parentDir)
        val passwordCopy = passphrase.copyOf()
        var tempFile: File? = null
        var pipedIn: PipedInputStream? = null
        var pipedOut: PipedOutputStream? = null
        var producerThread: Thread? = null
        val entryCount = AtomicInteger(0)
        val producerError = AtomicReference<Throwable?>()
        var consumerError: Throwable? = null
        var succeeded = false

        try {
            val activeTempFile = Files.createTempFile(parentDir.toPath(), ".phvault_", ".tmp").toFile()
            tempFile = activeTempFile
            val activePipedIn = PipedInputStream(PIPE_BUFFER_BYTES)
            pipedIn = activePipedIn
            val activePipedOut = PipedOutputStream(activePipedIn)
            pipedOut = activePipedOut

            val activeProducer = Thread(
                {
                    try {
                        entryCount.set(writeZipToStream(entries, activePipedOut))
                    } catch (error: Throwable) {
                        producerError.set(error)
                    } finally {
                        closeQuietly(activePipedOut)
                    }
                },
                "pharos-vault-zip-producer"
            ).apply {
                isDaemon = true
                start()
            }
            producerThread = activeProducer

            try {
                activeTempFile.outputStream().buffered(IO_BUFFER_BYTES).use { vaultOut ->
                    PharosVaultStream.encryptStream(
                        input = activePipedIn,
                        output = vaultOut,
                        password = passwordCopy,
                        cipherSuite = cipherSuite
                    )
                }
            } catch (error: Throwable) {
                consumerError = error
            } finally {
                passwordCopy.fill('\u0000')
                closeQuietly(activePipedIn)
                if (consumerError != null) {
                    activeProducer.interrupt()
                }
                activeProducer.join()
            }

            val resolvedError = resolveCreatePipeError(producerError.get(), consumerError)
            if (resolvedError != null) {
                throw resolvedError
            }
            moveReplacing(activeTempFile, targetFile)
            succeeded = true
            return entryCount.get()
        } finally {
            passwordCopy.fill('\u0000')
            if (producerThread == null) {
                pipedOut?.let { closeQuietly(it) }
                pipedIn?.let { closeQuietly(it) }
            }
            if (!succeeded) {
                tempFile?.delete()
            }
        }
    }

    /**
     * Reads only the vault header to detect the [VaultCipherSuite] without decrypting.
     * Returns `null` for missing, unreadable, symbolic-link, non-file, or unrecognized inputs.
     */
    fun detectVaultCipherSuite(vaultFile: File): VaultCipherSuite? {
        return try {
            if (isSymbolicLink(vaultFile) || !vaultFile.isFile || !vaultFile.canRead()) {
                return null
            }
            PharosVaultStream.inspectCipherSuite(vaultFile)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun listPhVault(vaultFile: File, passphrase: CharArray): List<ArchiveEntryInfo> {
        return inspectPhVault(vaultFile, passphrase).entries
    }

    fun inspectPhVault(vaultFile: File, passphrase: CharArray): VaultInspectionResult {
        requireValidPassphrase(passphrase)
        if (isSymbolicLink(vaultFile)) {
            throw SecurityException("Refusing to read symbolic link")
        }
        requireVaultFileWithinLimit(vaultFile)
        val detectedCipherSuite = detectVaultCipherSuite(vaultFile)
        val passwordCopy = passphrase.copyOf()
        var vaultIn: InputStream? = null
        var pipedIn: PipedInputStream? = null
        var pipedOut: PipedOutputStream? = null
        var decryptThread: Thread? = null
        val decryptError = AtomicReference<Throwable?>()
        var consumerError: Throwable? = null
        var results = VaultInspectionResult(entries = emptyList(), cipherSuite = detectedCipherSuite)

        try {
            val activeVaultIn = vaultFile.inputStream().buffered(IO_BUFFER_BYTES)
            vaultIn = activeVaultIn
            val activePipedIn = PipedInputStream(PIPE_BUFFER_BYTES)
            pipedIn = activePipedIn
            val activePipedOut = PipedOutputStream(activePipedIn)
            pipedOut = activePipedOut
            val activeDecryptThread = startDecryptThread(activeVaultIn, activePipedOut, passwordCopy, decryptError)
            decryptThread = activeDecryptThread

            try {
                val buffered = BufferedInputStream(activePipedIn, IO_BUFFER_BYTES)
                results = inspectDecryptedVaultStream(buffered).copy(cipherSuite = detectedCipherSuite)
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
                throw resolvedError
            }
            return results
        } finally {
            if (decryptThread == null) {
                passwordCopy.fill('\u0000')
                pipedOut?.let { closeQuietly(it) }
                pipedIn?.let { closeQuietly(it) }
                vaultIn?.let { closeQuietly(it) }
            }
        }
    }

    fun extractPhVault(vaultFile: File, destDir: File, passphrase: CharArray): Int {
        requireValidPassphrase(passphrase)
        if (isSymbolicLink(vaultFile)) {
            throw SecurityException("Refusing to read symbolic link")
        }
        requireVaultFileWithinLimit(vaultFile)
        val passwordCopy = passphrase.copyOf()
        var vaultIn: InputStream? = null
        var pipedIn: PipedInputStream? = null
        var pipedOut: PipedOutputStream? = null
        var decryptThread: Thread? = null
        val decryptError = AtomicReference<Throwable?>()
        var consumerError: Throwable? = null
        var stagingDir: File? = null
        var entryCount = 0

        try {
            val activeVaultIn = vaultFile.inputStream().buffered(IO_BUFFER_BYTES)
            vaultIn = activeVaultIn
            val canonicalDest = destDir.canonicalFile
            val activePipedIn = PipedInputStream(PIPE_BUFFER_BYTES)
            pipedIn = activePipedIn
            val activePipedOut = PipedOutputStream(activePipedIn)
            pipedOut = activePipedOut
            val activeDecryptThread = startDecryptThread(activeVaultIn, activePipedOut, passwordCopy, decryptError)
            decryptThread = activeDecryptThread

            try {
                val buffered = BufferedInputStream(activePipedIn, IO_BUFFER_BYTES)
                rejectSuiteBackupStream(buffered)
                entryCount = extractZipStreamStaged(buffered, canonicalDest) {
                    stagingDir ?: createStagingDirectory(canonicalDest).also { stagingDir = it }
                }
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
                throw resolvedError
            }
            val activeStaging = stagingDir
            if (activeStaging != null) {
                moveStagingIntoDestination(activeStaging, canonicalDest)
            }
            return entryCount
        } finally {
            if (decryptThread == null) {
                passwordCopy.fill('\u0000')
                pipedOut?.let { closeQuietly(it) }
                pipedIn?.let { closeQuietly(it) }
                vaultIn?.let { closeQuietly(it) }
            }
            stagingDir?.let { deleteRecursivelyQuietly(it) }
        }
    }

    private fun requireValidPassphrase(passphrase: CharArray) {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
    }

    private fun requireVaultFileWithinLimit(vaultFile: File) {
        val length = vaultFile.length()
        if (length > MAX_VAULT_FILE_BYTES) {
            throw SecurityException("Vault file exceeds maximum allowed size")
        }
    }

    private fun rejectSuiteBackupStream(buffered: BufferedInputStream) {
        buffered.mark(PHSTE1_MAGIC_BYTES.size + 2)
        val header = ByteArray(PHSTE1_MAGIC_BYTES.size)
        try {
            val read = readExactBytes(buffered, header)
            buffered.reset()
            if (read == PHSTE1_MAGIC_BYTES.size && header.contentEquals(PHSTE1_MAGIC_BYTES)) {
                throw IllegalArgumentException(
                    "Suite backup vault (PHSTE1) cannot be extracted as a file archive; use suite restore"
                )
            }
        } finally {
            header.fill(0)
        }
    }

    private fun writeZipToStream(entries: List<CollectedEntry>, rawOut: OutputStream): Int {
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var totalBytes = 0L
        ZipOutputStream(rawOut, Charsets.UTF_8).use { zip ->
            for (item in entries) {
                val entry = ZipEntry(item.entryName).apply {
                    time = item.file.lastModified().coerceAtLeast(0L)
                }
                zip.putNextEntry(entry)
                if (!item.isDirectory) {
                    ensureSafeNotSymlink(item.file)
                    item.file.inputStream().buffered(IO_BUFFER_BYTES).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            totalBytes = checkCumulativeSize(totalBytes, read.toLong())
                            zip.write(buffer, 0, read)
                        }
                    }
                }
                zip.closeEntry()
            }
            zip.finish()
        }
        return entries.size
    }

    private class WipeableByteArrayOutputStream : ByteArrayOutputStream() {
        override fun write(b: Int) {
            ensureZeroedCapacity(count.toLong() + 1L)
            buf[count] = b.toByte()
            count += 1
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (off < 0 || off > b.size || len < 0 || len > b.size - off) {
                throw IndexOutOfBoundsException()
            }
            if (len == 0) return
            ensureZeroedCapacity(count.toLong() + len.toLong())
            System.arraycopy(b, off, buf, count, len)
            count += len
        }

        private fun ensureZeroedCapacity(minCapacity: Long) {
            require(minCapacity <= Int.MAX_VALUE.toLong()) { "Buffer exceeds supported size" }
            val target = minCapacity.toInt()
            if (target <= buf.size) return
            val doubled = buf.size.toLong() * 2L
            val newSize = maxOf(doubled, minCapacity).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val next = ByteArray(newSize)
            System.arraycopy(buf, 0, next, 0, count)
            buf.fill(0)
            buf = next
        }

        fun wipe() {
            buf.fill(0)
            reset()
        }
    }

    private fun inspectDecryptedVaultStream(buffered: BufferedInputStream): VaultInspectionResult {
        buffered.mark(PHSTE1_MAGIC_BYTES.size + 2)
        val header = ByteArray(PHSTE1_MAGIC_BYTES.size)
        return try {
            val read = readExactBytes(buffered, header)
            buffered.reset()
            if (read == PHSTE1_MAGIC_BYTES.size && header.contentEquals(PHSTE1_MAGIC_BYTES)) {
                inspectSuiteBackupStream(buffered)
            } else {
                VaultInspectionResult(entries = listZipStream(buffered))
            }
        } finally {
            header.fill(0)
        }
    }

    private fun inspectSuiteBackupStream(input: InputStream): VaultInspectionResult {
        val output = WipeableByteArrayOutputStream()
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var plainBytes = ByteArray(0)
        var backupModules: List<team.pharos.interop.SuiteModuleSnapshot> = emptyList()
        return try {
            var totalRead = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                totalRead += read.toLong()
                if (totalRead > MAX_SUITE_PLAINTEXT_BYTES) {
                    throw SecurityException("Suite backup exceeds maximum allowed size")
                }
                output.write(buffer, 0, read)
            }
            plainBytes = output.toByteArray()
            output.wipe()
            val backup = PharosSuiteBackupCodec.decodePlain(plainBytes)
            backupModules = backup.modules
            val entries = backupModules.map { module ->
                ArchiveEntryInfo(
                    name = "${module.appId} (v${module.schemaVersion})",
                    sizeBytes = module.payload.size.toLong(),
                    isDirectory = false
                )
            }
            VaultInspectionResult(
                entries = entries,
                ownerAppIds = backupModules.map { it.appId }
            )
        } finally {
            buffer.fill(0)
            output.wipe()
            plainBytes.fill(0)
            for (module in backupModules) {
                module.payload.fill(0)
            }
        }
    }

    private fun listZipStream(input: InputStream): List<ArchiveEntryInfo> {
        val results = mutableListOf<ArchiveEntryInfo>()
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var totalBytes = 0L
        try {
            ZipInputStream(input, Charsets.UTF_8).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (results.size >= MAX_ENTRIES) {
                        throw SecurityException("Archive exceeds maximum entry count")
                    }
                    val sizeBytes = if (entry.isDirectory) {
                        0L
                    } else {
                        var counted = 0L
                        while (true) {
                            val read = zip.read(buffer)
                            if (read == -1) break
                            totalBytes = checkCumulativeSize(totalBytes, read.toLong())
                            counted += read
                        }
                        counted
                    }
                    results.add(ArchiveEntryInfo(name = entry.name, sizeBytes = sizeBytes, isDirectory = entry.isDirectory))
                    zip.closeEntry()
                }
            }
        } finally {
            buffer.fill(0)
        }
        return results.toList()
    }

    private fun extractZipStreamStaged(
        input: InputStream,
        canonicalDest: File,
        stagingProvider: () -> File
    ): Int {
        val buffer = ByteArray(IO_BUFFER_BYTES)
        var entryCount = 0
        var totalBytes = 0L

        try {
            ZipInputStream(input, Charsets.UTF_8).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount += 1
                    if (entryCount > MAX_ENTRIES) {
                        throw SecurityException("Archive exceeds maximum entry count")
                    }
                    resolveSafeDestination(canonicalDest, entry.name)
                    ensureNoSymlinkSegments(canonicalDest, entry.name)
                    val stagingDir = stagingProvider()
                    val stagedTarget = resolveSafeDestination(stagingDir, entry.name)
                    if (entry.isDirectory) {
                        ensureDirectory(stagedTarget)
                    } else {
                        totalBytes = extractZipFileEntry(zip, stagedTarget, buffer, totalBytes)
                    }
                    zip.closeEntry()
                }
            }
        } finally {
            buffer.fill(0)
        }
        return entryCount
    }

    private fun extractZipFileEntry(
        zip: ZipInputStream,
        target: File,
        buffer: ByteArray,
        currentTotalBytes: Long
    ): Long {
        ensureParentDir(target)
        var totalBytes = currentTotalBytes
        var succeeded = false
        try {
            target.outputStream().buffered(IO_BUFFER_BYTES).use { output ->
                while (true) {
                    val read = zip.read(buffer)
                    if (read == -1) break
                    totalBytes = checkCumulativeSize(totalBytes, read.toLong())
                    output.write(buffer, 0, read)
                }
            }
            succeeded = true
            return totalBytes
        } finally {
            if (!succeeded) {
                target.delete()
            }
        }
    }

    private fun extractTarFileEntry(
        input: InputStream,
        target: File,
        sizeBytes: Long,
        buffer: ByteArray
    ) {
        ensureParentDir(target)
        var succeeded = false
        try {
            target.outputStream().buffered(IO_BUFFER_BYTES).use { output ->
                var remaining = sizeBytes
                while (remaining > 0L) {
                    val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                    val read = input.read(buffer, 0, toRead)
                    if (read == -1) {
                        throw IllegalArgumentException("TAR archive is truncated")
                    }
                    output.write(buffer, 0, read)
                    remaining -= read
                }
            }
            succeeded = true
        } finally {
            if (!succeeded) {
                target.delete()
            }
        }
    }

    private fun collectEntries(sources: List<File>): List<CollectedEntry> {
        val entries = mutableListOf<CollectedEntry>()
        val visitedDirs = mutableSetOf<String>()
        for (source in sources) {
            if (isSymbolicLink(source)) {
                throw SecurityException("Refusing to archive symbolic link: ${source.name}")
            }
            val sourcePath = source.toPath()
            require(Files.exists(sourcePath, LinkOption.NOFOLLOW_LINKS)) {
                "Source path does not exist: ${source.name}"
            }
            val rootCanonical = source.canonicalFile
            collectRecursive(source, source.name, rootCanonical, visitedDirs, entries)
        }
        return entries.toList()
    }

    private fun collectRecursive(
        file: File,
        relativeName: String,
        rootCanonical: File,
        visitedDirs: MutableSet<String>,
        out: MutableList<CollectedEntry>
    ) {
        if (isSymbolicLink(file)) {
            return
        }
        val canonicalFile = file.canonicalFile
        if (!isSameOrDescendant(canonicalFile, rootCanonical)) {
            return
        }
        if (out.size >= MAX_ENTRIES) {
            throw SecurityException("Archive exceeds maximum entry count")
        }
        val cleanName = relativeName.replace('\\', '/').trim('/')
        require(cleanName.isNotEmpty()) { "Invalid source entry name" }
        val path = file.toPath()
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            if (!visitedDirs.add(canonicalFile.path)) {
                return
            }
            out.add(CollectedEntry(file = canonicalFile, entryName = "$cleanName/", isDirectory = true))
            val children = canonicalFile.listFiles()?.sortedBy { it.name } ?: emptyList()
            for (child in children) {
                collectRecursive(child, "$cleanName/${child.name}", rootCanonical, visitedDirs, out)
            }
        } else if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            out.add(CollectedEntry(file = canonicalFile, entryName = cleanName, isDirectory = false))
        }
    }

    private fun encodeTarHeader(
        entryName: String,
        sizeBytes: Long,
        lastModifiedMillis: Long,
        isDirectory: Boolean
    ): ByteArray {
        val (prefix, name) = splitUstarPath(entryName)
        val header = ByteArray(TAR_BLOCK_SIZE)
        writeAscii(header, TAR_NAME_OFFSET, TAR_NAME_LENGTH, name)
        writeAscii(header, TAR_MODE_OFFSET, TAR_MODE_LENGTH, if (isDirectory) "0000755\u0000" else "0000644\u0000")
        writeAscii(header, TAR_UID_OFFSET, TAR_UID_LENGTH, "0000000\u0000")
        writeAscii(header, TAR_GID_OFFSET, TAR_GID_LENGTH, "0000000\u0000")
        writeOctal(header, TAR_SIZE_OFFSET, TAR_SIZE_LENGTH, if (isDirectory) 0L else sizeBytes)
        writeOctal(header, TAR_MTIME_OFFSET, TAR_MTIME_LENGTH, (lastModifiedMillis / 1000L).coerceAtLeast(0L))
        for (index in TAR_CHKSUM_OFFSET until TAR_CHKSUM_OFFSET + TAR_CHKSUM_LENGTH) {
            header[index] = ' '.code.toByte()
        }
        header[TAR_TYPEFLAG_OFFSET] = if (isDirectory) TAR_TYPE_DIR else TAR_TYPE_FILE
        writeAscii(header, TAR_MAGIC_OFFSET, TAR_MAGIC.length, TAR_MAGIC)
        writeAscii(header, TAR_VERSION_OFFSET, TAR_VERSION.length, TAR_VERSION)
        if (prefix.isNotEmpty()) {
            writeAscii(header, TAR_PREFIX_OFFSET, TAR_PREFIX_LENGTH, prefix)
        }
        val checksum = computeTarChecksum(header)
        val checksumStr = checksum.toString(8).padStart(6, '0') + "\u0000 "
        writeAscii(header, TAR_CHKSUM_OFFSET, TAR_CHKSUM_LENGTH, checksumStr)
        return header
    }

    private fun splitUstarPath(entryName: String): Pair<String, String> {
        val bytes = entryName.toByteArray(Charsets.UTF_8)
        if (bytes.size <= TAR_NAME_LENGTH) {
            return "" to entryName
        }
        var splitIndex = entryName.lastIndexOf('/')
        while (splitIndex > 0) {
            val prefix = entryName.substring(0, splitIndex)
            val name = entryName.substring(splitIndex + 1)
            val prefixLen = prefix.toByteArray(Charsets.UTF_8).size
            val nameLen = name.toByteArray(Charsets.UTF_8).size
            if (nameLen in 1..TAR_NAME_LENGTH && prefixLen <= TAR_PREFIX_LENGTH) {
                return prefix to name
            }
            splitIndex = entryName.lastIndexOf('/', splitIndex - 1)
        }
        throw IllegalArgumentException("TAR entry path exceeds POSIX ustar length limit")
    }

    private fun readNextTarHeader(input: InputStream): TarHeader? {
        val header = ByteArray(TAR_BLOCK_SIZE)
        val read = readExactBytes(input, header)
        if (read == 0) return null
        if (read < TAR_BLOCK_SIZE) {
            throw IllegalArgumentException("TAR archive header is truncated")
        }
        if (header.all { it == 0.toByte() }) {
            return null
        }

        val expectedChecksum = parseOctal(header, TAR_CHKSUM_OFFSET, TAR_CHKSUM_LENGTH)
        val headerForCheck = header.copyOf()
        for (index in TAR_CHKSUM_OFFSET until TAR_CHKSUM_OFFSET + TAR_CHKSUM_LENGTH) {
            headerForCheck[index] = ' '.code.toByte()
        }
        val actualChecksum = computeTarChecksum(headerForCheck)
        if (expectedChecksum != actualChecksum) {
            throw IllegalArgumentException("Invalid TAR header checksum")
        }

        val name = readUtf8Field(header, TAR_NAME_OFFSET, TAR_NAME_LENGTH)
        val prefix = readUtf8Field(header, TAR_PREFIX_OFFSET, TAR_PREFIX_LENGTH)
        val fullName = if (prefix.isNotEmpty()) "$prefix/$name" else name
        val sizeBytes = parseOctal(header, TAR_SIZE_OFFSET, TAR_SIZE_LENGTH)
        if (sizeBytes < 0L) {
            throw IllegalArgumentException("Invalid TAR entry size")
        }
        if (sizeBytes > MAX_UNCOMPRESSED_BYTES) {
            throw SecurityException("Archive exceeds maximum uncompressed size limit")
        }
        val typeFlag = header[TAR_TYPEFLAG_OFFSET]
        return TarHeader(name = fullName, sizeBytes = sizeBytes, typeFlag = typeFlag)
    }

    private fun computeTarChecksum(header: ByteArray): Long {
        var sum = 0L
        for (byte in header) {
            sum += (byte.toInt() and 0xFF).toLong()
        }
        return sum
    }

    private fun writeAscii(buffer: ByteArray, offset: Int, maxLength: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxLength) { "TAR header field exceeds $maxLength bytes" }
        System.arraycopy(bytes, 0, buffer, offset, bytes.size)
    }

    private fun writeOctal(buffer: ByteArray, offset: Int, fieldLength: Int, value: Long) {
        require(value >= 0L) { "TAR octal field must be non-negative" }
        val encoded = value.toString(8).padStart(fieldLength - 1, '0')
        require(encoded.length <= fieldLength - 1) { "TAR octal value overflows field" }
        writeAscii(buffer, offset, fieldLength, "$encoded\u0000")
    }

    private fun parseOctal(buffer: ByteArray, offset: Int, length: Int): Long {
        val end = offset + length
        var index = offset
        while (index < end && (buffer[index] == ' '.code.toByte() || buffer[index] == 0.toByte())) {
            index += 1
        }
        if (index == end) return 0L
        var result = 0L
        while (index < end) {
            val current = buffer[index]
            if (current == 0.toByte() || current == ' '.code.toByte()) break
            if (current < '0'.code.toByte() || current > '7'.code.toByte()) {
                throw IllegalArgumentException("Malformed octal field in TAR header")
            }
            result = (result shl 3) + (current - '0'.code.toByte())
            if (result < 0L) {
                throw IllegalArgumentException("TAR octal field overflow")
            }
            index += 1
        }
        return result
    }

    private fun readUtf8Field(buffer: ByteArray, offset: Int, length: Int): String {
        var end = offset
        val limit = offset + length
        while (end < limit && buffer[end] != 0.toByte()) {
            end += 1
        }
        return String(buffer, offset, end - offset, Charsets.UTF_8)
    }

    private fun writeTarPadding(output: OutputStream, entrySize: Long) {
        val padding = tarPaddingSize(entrySize).toInt()
        if (padding > 0) {
            output.write(ByteArray(padding))
        }
    }

    private fun tarPaddingSize(entrySize: Long): Long {
        val remainder = entrySize % TAR_BLOCK_SIZE
        return if (remainder == 0L) 0L else TAR_BLOCK_SIZE - remainder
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

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val discard = ByteArray(IO_BUFFER_BYTES)
        while (remaining > 0L) {
            val toRead = minOf(discard.size.toLong(), remaining).toInt()
            val read = input.read(discard, 0, toRead)
            if (read == -1) {
                throw IllegalArgumentException("TAR archive is truncated")
            }
            remaining -= read
        }
    }

    private fun checkCumulativeSize(currentTotal: Long, addition: Long): Long {
        if (addition < 0L || addition > MAX_UNCOMPRESSED_BYTES - currentTotal) {
            throw SecurityException("Archive exceeds maximum uncompressed size limit")
        }
        return currentTotal + addition
    }

    private fun checkTarArchiveBytes(currentTotal: Long, addition: Long): Long {
        if (addition < 0L || addition > MAX_TAR_ARCHIVE_BYTES - currentTotal) {
            throw SecurityException("TAR archive exceeds maximum allowed size")
        }
        return currentTotal + addition
    }

    private fun startDecryptThread(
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
                        maxPlaintextBytes = MAX_VAULT_STREAM_BYTES
                    )
                }
            } catch (error: Throwable) {
                decryptError.set(error)
            } finally {
                passwordCopy.fill('\u0000')
                closeQuietly(pipedOut)
            }
        },
        "pharos-vault-decrypt"
    ).apply {
        isDaemon = true
        start()
    }

    private fun resolveCreatePipeError(producerError: Throwable?, consumerError: Throwable?): Throwable? {
        if (producerError != null && !isPipeClosedError(producerError)) {
            return producerError
        }
        return consumerError ?: producerError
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

    private fun createStagingDirectory(canonicalDest: File): File {
        var candidateParent = canonicalDest.parentFile
        while (candidateParent != null && !candidateParent.exists()) {
            candidateParent = candidateParent.parentFile
        }
        val baseDir = candidateParent
            ?: throw IllegalStateException("Cannot determine staging directory parent")
        return Files.createTempDirectory(baseDir.toPath(), ".pharos_extract_").toFile()
    }

    private fun moveStagingIntoDestination(stagingDir: File, canonicalDest: File) {
        if (canonicalDest.exists() && !canonicalDest.isDirectory) {
            throw IOException("Extraction destination is not a directory")
        }
        verifyNoStagingConflicts(stagingDir, canonicalDest)
        ensureDirectory(canonicalDest)
        val stack = ArrayDeque<Pair<File, File>>()
        stack.addLast(stagingDir to canonicalDest)
        while (stack.isNotEmpty()) {
            val (srcDir, dstDir) = stack.removeFirst()
            val children = srcDir.listFiles() ?: continue
            for (child in children) {
                val rawTarget = File(dstDir, child.name)
                ensureSafeNotSymlink(rawTarget)
                val target = rawTarget.canonicalFile
                ensureSafeContainedTarget(canonicalDest, target)
                if (child.isDirectory) {
                    ensureDirectory(target)
                    stack.addLast(child to target)
                } else {
                    ensureParentDir(target)
                    moveReplacing(child, target)
                }
            }
        }
    }

    private fun verifyNoStagingConflicts(stagingDir: File, canonicalDest: File) {
        if (!canonicalDest.exists()) return
        val stack = ArrayDeque<Pair<File, File>>()
        stack.addLast(stagingDir to canonicalDest)
        while (stack.isNotEmpty()) {
            val (srcDir, dstDir) = stack.removeFirst()
            val children = srcDir.listFiles() ?: continue
            for (child in children) {
                val rawTarget = File(dstDir, child.name)
                ensureSafeNotSymlink(rawTarget)
                val target = rawTarget.canonicalFile
                ensureSafeContainedTarget(canonicalDest, target)
                if (target.exists()) {
                    if (child.isDirectory && !target.isDirectory) {
                        throw IOException("Archive directory conflicts with existing file")
                    }
                    if (!child.isDirectory && target.isDirectory) {
                        throw IOException("Archive file conflicts with existing directory")
                    }
                }
                if (child.isDirectory && target.isDirectory) {
                    stack.addLast(child to target)
                }
            }
        }
    }

    private fun moveReplacing(source: File, target: File) {
        try {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun deleteRecursivelyQuietly(target: File) {
        try {
            if (!isSymbolicLink(target) && target.isDirectory) {
                val children = target.listFiles() ?: emptyArray()
                for (child in children) {
                    deleteRecursivelyQuietly(child)
                }
            }
            target.delete()
        } catch (_: Exception) {
            // Best-effort cleanup of temporary staging files.
        }
    }

    private fun isSymbolicLink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    private fun ensureSafeNotSymlink(file: File) {
        if (isSymbolicLink(file)) {
            throw SecurityException("Symbolic link path is forbidden")
        }
    }

    private fun ensureNoSymlinkSegments(canonicalDest: File, entryName: String) {
        val trimmed = entryName.trimEnd('/')
        var current = canonicalDest
        for (segment in trimmed.split('/')) {
            current = File(current, segment)
            ensureSafeNotSymlink(current)
        }
    }

    private fun ensureSafeContainedTarget(canonicalDest: File, canonicalTarget: File) {
        val destPrefix = if (canonicalDest.path.endsWith(File.separator)) {
            canonicalDest.path
        } else {
            canonicalDest.path + File.separator
        }
        if (!canonicalTarget.path.startsWith(destPrefix)) {
            throw SecurityException("Archive entry escapes destination directory")
        }
    }

    private fun isSameOrDescendant(candidate: File, root: File): Boolean {
        if (candidate.path == root.path) return true
        val prefix = if (root.path.endsWith(File.separator)) root.path else root.path + File.separator
        return candidate.path.startsWith(prefix)
    }

    private fun closeQuietly(stream: AutoCloseable) {
        try {
            stream.close()
        } catch (_: Exception) {
            // Already closed or failed while aborting.
        }
    }

    private fun ensureParentDir(file: File) {
        val parent = file.parentFile ?: return
        ensureDirectory(parent)
    }

    private fun ensureDirectory(dir: File) {
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("Failed to create directory: ${dir.name}")
        }
    }
}
