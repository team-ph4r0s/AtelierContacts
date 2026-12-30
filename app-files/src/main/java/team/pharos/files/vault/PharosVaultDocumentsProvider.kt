package team.pharos.files.vault

import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.FileAlreadyExistsException
import java.nio.file.NoSuchFileException
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger
import team.pharos.crypto.DirectoryVaultEngine
import team.pharos.crypto.DirectoryVaultKeyHandle
import team.pharos.crypto.VaultNodeEntry
import team.pharos.files.R

/**
 * Android [DocumentsProvider] exposing opt-in sharded directory vaults to the system file picker.
 *
 * Security invariants:
 * - Only vaults with `exposeInDocumentsProvider == true` appear as roots.
 * - Locked vaults never expose filenames, directory listings, sizes, timestamps, or file streams.
 * - All file reads and writes stream directly through [ParcelFileDescriptor.createReliablePipe]
 *   on a bounded daemon executor with zero plaintext temporary files written to disk.
 */
class PharosVaultDocumentsProvider : DocumentsProvider() {

    private data class UnlockedVaultAccess(
        val info: RegisteredVaultInfo,
        val vaultDir: File,
        val handle: DirectoryVaultKeyHandle
    )

    private val registryLock = Any()
    private val createMutationLock = Any()

    @Volatile
    private var cachedRegistry: DirectoryVaultRegistry? = null

    private val streamThreadCounter = AtomicInteger(1)
    private val streamExecutor: ExecutorService = Executors.newFixedThreadPool(
        STREAM_POOL_SIZE,
        ThreadFactory { runnable ->
            Thread(runnable, "pharos-vault-doc-stream-${streamThreadCounter.getAndIncrement()}").apply {
                isDaemon = true
            }
        }
    )

    override fun onCreate(): Boolean {
        VaultSessionManager.setOnRootsChangedListener { ctx ->
            notifyRootsChangedSafely(ctx)
        }
        return true
    }

    override fun shutdown() {
        super.shutdown()
        streamExecutor.shutdownNow()
    }

    override fun queryRoots(projection: Array<String>?): Cursor {
        val ctx = requireProviderContext()
        val cursor = MatrixCursor(resolveRootProjection(projection))
        val exposedVaults = registry(ctx).listVaults().filter { it.exposeInDocumentsProvider }
        for (vault in exposedVaults) {
            val rootDocId = runCatching { VaultDocumentIdCodec.encodeRoot(vault.vaultId) }.getOrNull()
                ?: continue
            val isUnlocked = VaultSessionManager.isUnlocked(vault.vaultId)
            val exposeUnlocked = shouldExposeChildren(vault.exposeInDocumentsProvider, isUnlocked)
            val flags = if (exposeUnlocked) {
                Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_CREATE
            } else {
                Root.FLAG_LOCAL_ONLY
            }
            val summary = if (exposeUnlocked) unlockedSummary(ctx) else lockedMessage(ctx)
            cursor.newRow().apply {
                add(Root.COLUMN_ROOT_ID, vault.vaultId)
                add(Root.COLUMN_DOCUMENT_ID, rootDocId)
                add(Root.COLUMN_TITLE, vault.displayName)
                add(Root.COLUMN_SUMMARY, summary)
                add(Root.COLUMN_FLAGS, flags)
                add(Root.COLUMN_ICON, R.mipmap.ic_launcher)
                add(Root.COLUMN_MIME_TYPES, ALL_MIME_TYPES)
            }
        }
        return cursor
    }

    override fun queryDocument(documentId: String?, projection: Array<String>?): Cursor {
        val ctx = requireProviderContext()
        val ref = decodeDocumentId(documentId)
        val cursor = MatrixCursor(resolveDocumentProjection(projection))
        when (ref) {
            is VaultDocumentRef.Root -> {
                val info = findExposedVault(ctx, ref.vaultId)
                val isUnlocked = VaultSessionManager.isUnlocked(info.vaultId)
                addRootDocumentRow(cursor, info, shouldExposeChildren(info.exposeInDocumentsProvider, isUnlocked))
            }
            is VaultDocumentRef.Directory -> {
                val access = requireUnlockedVault(ctx, ref.vaultId)
                addNodeDocumentRow(cursor, ref.vaultId, findDirectoryEntryOrThrow(access, ref))
            }
            is VaultDocumentRef.FileNode -> {
                val access = requireUnlockedVault(ctx, ref.vaultId)
                addNodeDocumentRow(cursor, ref.vaultId, findFileEntryOrThrow(access, ref))
            }
        }
        return cursor
    }

    override fun queryChildDocuments(
        parentDocumentId: String?,
        projection: Array<String>?,
        sortOrder: String?
    ): Cursor {
        val ctx = requireProviderContext()
        val ref = decodeDocumentId(parentDocumentId)
        val validParentDocId = requireNotNull(parentDocumentId)
        val cursor = MatrixCursor(resolveDocumentProjection(projection))

        val (access, targetDirId) = when (ref) {
            is VaultDocumentRef.Root -> {
                findExposedVault(ctx, ref.vaultId)
                val unlocked = tryGetUnlockedVault(ctx, ref.vaultId)
                if (unlocked == null) {
                    cursor.extras = Bundle().apply {
                        putString(DocumentsContract.EXTRA_INFO, lockedMessage(ctx))
                    }
                    attachChildNotificationUri(ctx, cursor, validParentDocId)
                    return cursor
                }
                unlocked to DirectoryVaultEngine.ROOT_DIR_ID
            }
            is VaultDocumentRef.Directory -> {
                val unlocked = requireUnlockedVault(ctx, ref.vaultId)
                findDirectoryEntryOrThrow(unlocked, ref)
                unlocked to ref.dirId
            }
            is VaultDocumentRef.FileNode -> {
                throw FileNotFoundException("Document is not a directory")
            }
        }

        for (entry in listDirectoryOrThrow(access, targetDirId)) {
            addNodeDocumentRow(cursor, access.info.vaultId, entry)
        }
        attachChildNotificationUri(ctx, cursor, validParentDocId)
        return cursor
    }

    override fun openDocument(
        documentId: String?,
        mode: String?,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val isRead = when (mode) {
            MODE_READ -> true
            MODE_WRITE, MODE_WRITE_TRUNCATE -> false
            else -> throw UnsupportedOperationException("Unsupported open mode")
        }

        val ctx = requireProviderContext()
        val ref = decodeDocumentId(documentId)
        val fileRef = ref as? VaultDocumentRef.FileNode
            ?: throw FileNotFoundException("Cannot open a directory as a file")
        val access = requireUnlockedVault(ctx, fileRef.vaultId)
        if (signal?.isCanceled == true) {
            throw FileNotFoundException("Operation cancelled")
        }
        return if (isRead) {
            openFileForRead(access, fileRef, signal)
        } else {
            openFileForWrite(ctx, access, fileRef, requireNotNull(documentId), signal)
        }
    }

    override fun createDocument(
        parentDocumentId: String?,
        mimeType: String?,
        displayName: String?
    ): String {
        val ctx = requireProviderContext()
        val parentRef = decodeDocumentId(parentDocumentId)
        val validParentDocId = requireNotNull(parentDocumentId)
        val (vaultId, parentDirId) = when (parentRef) {
            is VaultDocumentRef.Root -> parentRef.vaultId to DirectoryVaultEngine.ROOT_DIR_ID
            is VaultDocumentRef.Directory -> parentRef.vaultId to parentRef.dirId
            is VaultDocumentRef.FileNode -> throw FileNotFoundException("Parent document is not a directory")
        }

        val access = requireUnlockedVault(ctx, vaultId)
        if (parentRef is VaultDocumentRef.Directory) {
            findDirectoryEntryOrThrow(access, parentRef)
        }
        val baseName = sanitizeRequestedName(displayName)
        val isDirectory = mimeType == Document.MIME_TYPE_DIR

        val newDocId = synchronized(createMutationLock) {
            val existingNames = listDirectoryOrThrow(access, parentDirId).mapTo(HashSet()) { it.name }
            val uniqueName = resolveUniqueName(baseName, existingNames, isDirectory = isDirectory)

            try {
                if (isDirectory) {
                    val created = DirectoryVaultEngine.createSubdirectory(
                        access.vaultDir, access.handle, parentDirId, uniqueName
                    )
                    val childDirId = created.childDirId ?: throw FileNotFoundException("Failed to create directory")
                    VaultDocumentIdCodec.encodeDirectory(vaultId, childDirId, parentDirId, created.name)
                } else {
                    val created = DirectoryVaultEngine.writeFileStream(
                        access.vaultDir, access.handle, parentDirId, uniqueName, ByteArrayInputStream(ByteArray(0))
                    )
                    VaultDocumentIdCodec.encodeFile(vaultId, parentDirId, created.name)
                }
            } catch (error: FileNotFoundException) {
                throw error
            } catch (_: Exception) {
                throw FileNotFoundException("Could not create document")
            }
        }

        notifyChildrenChangedSafely(ctx, validParentDocId)
        return newDocId
    }

    override fun renameDocument(documentId: String?, displayName: String?): String {
        val ctx = requireProviderContext()
        val ref = decodeDocumentId(documentId)
        val validDocId = requireNotNull(documentId)
        val access = requireUnlockedVault(ctx, ref.vaultId)

        val (parentDirId, newDocId) = when (ref) {
            is VaultDocumentRef.Root -> throw UnsupportedOperationException("Cannot rename vault root")
            is VaultDocumentRef.Directory -> {
                val newName = sanitizeRequestedName(displayName)
                findDirectoryEntryOrThrow(access, ref)
                val renamed = renameNodeOrThrow(access, ref.parentDirId, ref.name, newName)
                val childDirId = renamed.childDirId ?: ref.dirId
                ref.parentDirId to VaultDocumentIdCodec.encodeDirectory(
                    ref.vaultId, childDirId, renamed.parentDirId, renamed.name
                )
            }
            is VaultDocumentRef.FileNode -> {
                val newName = sanitizeRequestedName(displayName)
                findFileEntryOrThrow(access, ref)
                val renamed = renameNodeOrThrow(access, ref.parentDirId, ref.name, newName)
                ref.parentDirId to VaultDocumentIdCodec.encodeFile(
                    ref.vaultId, renamed.parentDirId, renamed.name
                )
            }
        }

        notifyParentChildrenChanged(ctx, access, parentDirId, validDocId, additionalDocumentId = newDocId)
        return newDocId
    }

    override fun deleteDocument(documentId: String?) {
        deleteDocumentInternal(documentId = documentId, explicitParentDocumentId = null)
    }

    override fun removeDocument(documentId: String?, parentDocumentId: String?) {
        deleteDocumentInternal(documentId = documentId, explicitParentDocumentId = parentDocumentId)
    }

    override fun isChildDocument(parentDocumentId: String?, documentId: String?): Boolean {
        val ctx = context ?: return false
        if (parentDocumentId.isNullOrBlank() || documentId.isNullOrBlank()) return false
        val parentRef = runCatching { VaultDocumentIdCodec.decode(parentDocumentId) }.getOrNull() ?: return false
        val childRef = runCatching { VaultDocumentIdCodec.decode(documentId) }.getOrNull() ?: return false
        if (parentRef.vaultId != childRef.vaultId) return false
        if (parentRef == childRef) {
            val info = registry(ctx).findVault(parentRef.vaultId) ?: return false
            return if (parentRef is VaultDocumentRef.Root) {
                info.exposeInDocumentsProvider
            } else {
                info.exposeInDocumentsProvider && VaultSessionManager.isUnlocked(info.vaultId)
            }
        }
        val access = tryGetUnlockedVault(ctx, parentRef.vaultId) ?: return false
        val targetParentDirId = when (childRef) {
            is VaultDocumentRef.Root -> return false
            is VaultDocumentRef.Directory -> childRef.parentDirId
            is VaultDocumentRef.FileNode -> childRef.parentDirId
        }
        val ancestorDirId = when (parentRef) {
            is VaultDocumentRef.Root -> DirectoryVaultEngine.ROOT_DIR_ID
            is VaultDocumentRef.Directory -> parentRef.dirId
            is VaultDocumentRef.FileNode -> return false
        }
        if (targetParentDirId == ancestorDirId) return true
        return findSubdirectoryInTree(access, ancestorDirId, targetParentDirId) != null
    }

    private fun deleteDocumentInternal(documentId: String?, explicitParentDocumentId: String?) {
        val ctx = requireProviderContext()
        val ref = decodeDocumentId(documentId)
        val validDocId = requireNotNull(documentId)
        val access = requireUnlockedVault(ctx, ref.vaultId)

        val (parentDirId, targetName) = when (ref) {
            is VaultDocumentRef.Root -> throw UnsupportedOperationException("Cannot delete vault root")
            is VaultDocumentRef.Directory -> {
                if (explicitParentDocumentId != null) validateParentMatchesRef(explicitParentDocumentId, ref)
                ref.parentDirId to findDirectoryEntryOrThrow(access, ref).name
            }
            is VaultDocumentRef.FileNode -> {
                if (explicitParentDocumentId != null) validateParentMatchesRef(explicitParentDocumentId, ref)
                ref.parentDirId to findFileEntryOrThrow(access, ref).name
            }
        }
        deleteNodeOrThrow(access, parentDirId, targetName)
        if (explicitParentDocumentId != null) {
            notifyChildrenChangedSafely(ctx, explicitParentDocumentId)
        } else {
            notifyParentChildrenChanged(ctx, access, parentDirId, validDocId)
        }
    }

    private fun validateParentMatchesRef(parentDocumentId: String, childRef: VaultDocumentRef) {
        val parentRef = decodeDocumentId(parentDocumentId)
        if (parentRef.vaultId != childRef.vaultId) {
            throw FileNotFoundException("Parent vault mismatch")
        }
        val expectedParentDirId = when (parentRef) {
            is VaultDocumentRef.Root -> DirectoryVaultEngine.ROOT_DIR_ID
            is VaultDocumentRef.Directory -> parentRef.dirId
            is VaultDocumentRef.FileNode -> throw FileNotFoundException("Parent document is not a directory")
        }
        val actualParentDirId = when (childRef) {
            is VaultDocumentRef.Root -> throw FileNotFoundException("Root has no parent document")
            is VaultDocumentRef.Directory -> childRef.parentDirId
            is VaultDocumentRef.FileNode -> childRef.parentDirId
        }
        if (actualParentDirId != expectedParentDirId) {
            throw FileNotFoundException("Document does not belong to specified parent")
        }
    }

    private fun openFileForRead(
        access: UnlockedVaultAccess,
        fileRef: VaultDocumentRef.FileNode,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        findFileEntryOrThrow(access, fileRef)
        val pipe = createPipeOrThrow()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        signal?.setOnCancelListener { runCatching { writeEnd.closeWithError("Operation cancelled") } }

        val task = Runnable {
            val rawOut = ParcelFileDescriptor.AutoCloseOutputStream(writeEnd)
            val guardedOut = VaultPipeOutputStream(rawOut, access.handle, signal)
            try {
                DirectoryVaultEngine.readFileStream(
                    access.vaultDir, access.handle, fileRef.parentDirId, fileRef.name, guardedOut
                )
                guardedOut.flush()
            } catch (error: Throwable) {
                runCatching { writeEnd.closeWithError(sanitizePipeErrorMessage(error)) }
            } finally {
                signal?.setOnCancelListener(null)
                runCatching { rawOut.close() }
            }
        }
        if (!submitStreamTask(task)) {
            signal?.setOnCancelListener(null)
            closeQuietly(readEnd)
            closeQuietly(writeEnd)
            throw FileNotFoundException("Vault stream executor is unavailable")
        }
        return readEnd
    }

    private fun openFileForWrite(
        ctx: Context,
        access: UnlockedVaultAccess,
        fileRef: VaultDocumentRef.FileNode,
        documentId: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        findFileEntryOrThrow(access, fileRef)
        val pipe = createPipeOrThrow()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        signal?.setOnCancelListener { runCatching { readEnd.closeWithError("Operation cancelled") } }

        val task = Runnable {
            val rawIn = ParcelFileDescriptor.AutoCloseInputStream(readEnd)
            val checkedIn = ReliablePipeInputStream(rawIn, readEnd, access.handle, signal)
            try {
                DirectoryVaultEngine.writeFileStream(
                    access.vaultDir, access.handle, fileRef.parentDirId, fileRef.name, checkedIn
                )
                notifyParentChildrenChanged(ctx, access, fileRef.parentDirId, documentId)
            } catch (error: Throwable) {
                runCatching { readEnd.closeWithError(sanitizePipeErrorMessage(error)) }
            } finally {
                signal?.setOnCancelListener(null)
                runCatching { rawIn.close() }
            }
        }
        if (!submitStreamTask(task)) {
            signal?.setOnCancelListener(null)
            closeQuietly(readEnd)
            closeQuietly(writeEnd)
            throw FileNotFoundException("Vault stream executor is unavailable")
        }
        return writeEnd
    }

    private fun createPipeOrThrow(): Array<ParcelFileDescriptor> = try {
        ParcelFileDescriptor.createReliablePipe()
    } catch (_: IOException) {
        throw FileNotFoundException("Failed to create stream pipe")
    }

    private fun submitStreamTask(task: Runnable): Boolean = try {
        streamExecutor.execute(task)
        true
    } catch (_: RejectedExecutionException) {
        false
    }

    private fun addRootDocumentRow(
        cursor: MatrixCursor,
        info: RegisteredVaultInfo,
        exposeUnlocked: Boolean
    ) {
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, VaultDocumentIdCodec.encodeRoot(info.vaultId))
            add(Document.COLUMN_MIME_TYPE, Document.MIME_TYPE_DIR)
            add(Document.COLUMN_DISPLAY_NAME, info.displayName)
            add(Document.COLUMN_LAST_MODIFIED, if (exposeUnlocked) info.createdAtMillis else null)
            add(Document.COLUMN_FLAGS, if (exposeUnlocked) Document.FLAG_DIR_SUPPORTS_CREATE else 0)
            add(Document.COLUMN_SIZE, null)
        }
    }

    private fun addNodeDocumentRow(cursor: MatrixCursor, vaultId: String, entry: VaultNodeEntry) {
        val docId = runCatching {
            if (entry.isDirectory) {
                val childDirId = entry.childDirId ?: return
                VaultDocumentIdCodec.encodeDirectory(vaultId, childDirId, entry.parentDirId, entry.name)
            } else {
                VaultDocumentIdCodec.encodeFile(vaultId, entry.parentDirId, entry.name)
            }
        }.getOrNull() ?: return

        val mimeType = if (entry.isDirectory) Document.MIME_TYPE_DIR else inferMimeType(entry.name)
        val flags = if (entry.isDirectory) {
            Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        } else {
            Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME
        }
        cursor.newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, docId)
            add(Document.COLUMN_MIME_TYPE, mimeType)
            add(Document.COLUMN_DISPLAY_NAME, entry.name)
            add(Document.COLUMN_LAST_MODIFIED, entry.lastModifiedMillis)
            add(Document.COLUMN_FLAGS, flags)
            add(Document.COLUMN_SIZE, if (entry.isDirectory) null else entry.sizeBytes)
        }
    }

    private fun findDirectoryEntryOrThrow(
        access: UnlockedVaultAccess,
        ref: VaultDocumentRef.Directory
    ): VaultNodeEntry = listDirectoryOrThrow(access, ref.parentDirId).firstOrNull {
        it.isDirectory && it.name == ref.name && it.childDirId == ref.dirId
    } ?: throw FileNotFoundException("Directory not found")

    private fun findFileEntryOrThrow(
        access: UnlockedVaultAccess,
        ref: VaultDocumentRef.FileNode
    ): VaultNodeEntry = listDirectoryOrThrow(access, ref.parentDirId).firstOrNull {
        !it.isDirectory && it.name == ref.name
    } ?: throw FileNotFoundException("File not found")

    private fun listDirectoryOrThrow(access: UnlockedVaultAccess, dirId: String): List<VaultNodeEntry> = try {
        DirectoryVaultEngine.listDirectory(access.vaultDir, access.handle, dirId)
    } catch (_: IllegalStateException) {
        throw FileNotFoundException("Vault is locked")
    } catch (_: NoSuchFileException) {
        throw FileNotFoundException("Directory not found")
    } catch (_: Exception) {
        throw FileNotFoundException("Could not list directory")
    }

    private fun renameNodeOrThrow(
        access: UnlockedVaultAccess,
        parentDirId: String,
        oldName: String,
        newName: String
    ): VaultNodeEntry = try {
        DirectoryVaultEngine.renameNode(access.vaultDir, access.handle, parentDirId, oldName, newName)
    } catch (_: IllegalStateException) {
        throw FileNotFoundException("Vault is locked")
    } catch (_: FileAlreadyExistsException) {
        throw FileNotFoundException("Destination name already exists")
    } catch (_: Exception) {
        throw FileNotFoundException("Could not rename document")
    }

    private fun deleteNodeOrThrow(access: UnlockedVaultAccess, parentDirId: String, name: String) {
        val deleted = try {
            DirectoryVaultEngine.deleteNode(access.vaultDir, access.handle, parentDirId, name)
        } catch (_: IllegalStateException) {
            throw FileNotFoundException("Vault is locked")
        } catch (_: Exception) {
            throw FileNotFoundException("Could not delete document")
        }
        if (!deleted) {
            throw FileNotFoundException("Document not found")
        }
    }

    private fun findSubdirectoryInTree(
        access: UnlockedVaultAccess,
        startDirId: String,
        targetDirId: String
    ): Pair<String, VaultNodeEntry>? {
        if (access.handle.isWiped) return null
        val visited = HashSet<String>().apply { add(startDirId) }
        val queue = ArrayDeque<String>().apply { add(startDirId) }
        var scanned = 0
        while (queue.isNotEmpty() && scanned < MAX_DIR_LOOKUP_NODES) {
            val currentDirId = queue.removeFirst()
            scanned += 1
            val entries = try {
                DirectoryVaultEngine.listDirectory(access.vaultDir, access.handle, currentDirId)
            } catch (_: Exception) {
                return null
            }
            for (entry in entries) {
                if (!entry.isDirectory) continue
                val childDirId = entry.childDirId ?: continue
                if (childDirId == targetDirId) return currentDirId to entry
                if (visited.add(childDirId)) queue.add(childDirId)
            }
        }
        return null
    }

    private fun resolveParentDocumentId(access: UnlockedVaultAccess, parentDirId: String): String? {
        if (parentDirId == DirectoryVaultEngine.ROOT_DIR_ID) {
            return VaultDocumentIdCodec.encodeRoot(access.info.vaultId)
        }
        val (grandParentDirId, entry) = findSubdirectoryInTree(
            access = access,
            startDirId = DirectoryVaultEngine.ROOT_DIR_ID,
            targetDirId = parentDirId
        ) ?: return null
        val childDirId = entry.childDirId ?: return null
        return runCatching {
            VaultDocumentIdCodec.encodeDirectory(access.info.vaultId, childDirId, grandParentDirId, entry.name)
        }.getOrNull()
    }

    private fun decodeDocumentId(documentId: String?): VaultDocumentRef {
        if (documentId.isNullOrBlank()) throw FileNotFoundException("Document not found")
        return try {
            VaultDocumentIdCodec.decode(documentId)
        } catch (_: IllegalArgumentException) {
            throw FileNotFoundException("Document not found")
        }
    }

    private fun findExposedVault(ctx: Context, vaultId: String): RegisteredVaultInfo {
        val info = registry(ctx).findVault(vaultId) ?: throw FileNotFoundException("Vault not found")
        if (!info.exposeInDocumentsProvider) throw FileNotFoundException("Vault is locked")
        return info
    }

    private fun tryGetUnlockedVault(ctx: Context, vaultId: String): UnlockedVaultAccess? {
        val info = registry(ctx).findVault(vaultId) ?: return null
        if (!info.exposeInDocumentsProvider) return null
        val handle = VaultSessionManager.getActiveHandle(info.vaultId) ?: return null
        val isActive = !handle.isWiped && handle.vaultId == info.vaultId
        if (!shouldExposeChildren(info.exposeInDocumentsProvider, isActive)) return null
        val vaultDir = File(info.path)
        if (!vaultDir.exists() || !vaultDir.isDirectory) return null
        return UnlockedVaultAccess(info, vaultDir, handle)
    }

    private fun requireUnlockedVault(ctx: Context, vaultId: String): UnlockedVaultAccess {
        val info = findExposedVault(ctx, vaultId)
        val handle = VaultSessionManager.getActiveHandle(info.vaultId)
        val isActive = handle != null && !handle.isWiped && handle.vaultId == info.vaultId
        if (!shouldExposeChildren(info.exposeInDocumentsProvider, isActive) || handle == null) {
            throw FileNotFoundException("Vault is locked")
        }
        val vaultDir = File(info.path)
        if (!vaultDir.exists() || !vaultDir.isDirectory) {
            throw FileNotFoundException("Vault directory is unavailable")
        }
        return UnlockedVaultAccess(info, vaultDir, handle)
    }

    private fun requireProviderContext(): Context =
        context ?: throw FileNotFoundException("DocumentsProvider context is unavailable")

    private fun registry(ctx: Context): DirectoryVaultRegistry {
        cachedRegistry?.let { return it }
        return synchronized(registryLock) {
            cachedRegistry ?: DirectoryVaultRegistry(ctx.applicationContext ?: ctx).also {
                cachedRegistry = it
            }
        }
    }

    private fun sanitizeRequestedName(displayName: String?): String {
        val trimmed = displayName?.trim() ?: throw FileNotFoundException("Invalid document name")
        try {
            VaultDocumentIdCodec.validateName(trimmed)
        } catch (_: IllegalArgumentException) {
            throw FileNotFoundException("Invalid document name")
        }
        return trimmed
    }

    private fun resolveUniqueName(
        baseName: String,
        existingNames: Set<String>,
        isDirectory: Boolean
    ): String {
        if (baseName !in existingNames) return baseName
        val dotIndex = if (isDirectory) -1 else baseName.lastIndexOf('.')
        val hasExtension = dotIndex > 0 && dotIndex < baseName.length - 1
        val stem = if (hasExtension) baseName.substring(0, dotIndex) else baseName
        val ext = if (hasExtension) baseName.substring(dotIndex) else ""

        for (index in 1..MAX_UNIQUE_NAME_ATTEMPTS) {
            val numberedSuffix = " ($index)"
            val suffixWithExt = "$numberedSuffix$ext"
            val candidate = if (suffixWithExt.toByteArray(StandardCharsets.UTF_8).size < MAX_NAME_UTF8_BYTES - 1) {
                fitUtf8Name(stem, suffixWithExt)
            } else {
                fitUtf8Name(baseName, numberedSuffix)
            }
            if (candidate !in existingNames && runCatching { VaultDocumentIdCodec.validateName(candidate) }.isSuccess) {
                return candidate
            }
        }
        throw FileNotFoundException("Could not allocate unique document name")
    }

    private fun fitUtf8Name(stem: String, suffix: String): String {
        val suffixBytes = suffix.toByteArray(StandardCharsets.UTF_8).size
        val maxStemBytes = (MAX_NAME_UTF8_BYTES - suffixBytes).coerceAtLeast(1)
        if (stem.toByteArray(StandardCharsets.UTF_8).size <= maxStemBytes) {
            return stem + suffix
        }
        val builder = StringBuilder()
        var usedBytes = 0
        var i = 0
        while (i < stem.length) {
            val cp = stem.codePointAt(i)
            val charCount = Character.charCount(cp)
            val piece = stem.substring(i, i + charCount)
            val pieceBytes = piece.toByteArray(StandardCharsets.UTF_8).size
            if (usedBytes + pieceBytes > maxStemBytes) break
            builder.append(piece)
            usedBytes += pieceBytes
            i += charCount
        }
        return builder.toString().ifBlank { "file" } + suffix
    }

    private fun inferMimeType(fileName: String): String {
        val dotIndex = fileName.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= fileName.length - 1) return DEFAULT_MIME_TYPE
        val extension = fileName.substring(dotIndex + 1).lowercase(Locale.ROOT)
        if (extension.isEmpty()) return DEFAULT_MIME_TYPE
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: DEFAULT_MIME_TYPE
    }

    private fun resolveRootProjection(projection: Array<String>?): Array<String> =
        if (projection.isNullOrEmpty()) DEFAULT_ROOT_PROJECTION else projection

    private fun resolveDocumentProjection(projection: Array<String>?): Array<String> =
        if (projection.isNullOrEmpty()) DEFAULT_DOCUMENT_PROJECTION else projection

    private fun isRussianLocale(ctx: Context): Boolean {
        val locales = ctx.resources?.configuration?.locales
        val primary = if (locales != null && !locales.isEmpty) locales[0] else Locale.getDefault()
        return primary?.language.equals("ru", ignoreCase = true)
    }

    private fun unlockedSummary(ctx: Context): String =
        if (isRussianLocale(ctx)) SUMMARY_UNLOCKED_RU else SUMMARY_UNLOCKED_EN

    private fun lockedMessage(ctx: Context): String =
        if (isRussianLocale(ctx)) SUMMARY_LOCKED_RU else SUMMARY_LOCKED_EN

    private fun attachChildNotificationUri(ctx: Context, cursor: MatrixCursor, parentDocumentId: String) {
        val appCtx = ctx.applicationContext ?: ctx
        runCatching {
            cursor.setNotificationUri(
                appCtx.contentResolver,
                DocumentsContract.buildChildDocumentsUri(authority(appCtx), parentDocumentId)
            )
        }
    }

    private fun notifyChildrenChangedSafely(ctx: Context, parentDocumentId: String) {
        val appCtx = ctx.applicationContext ?: ctx
        runCatching {
            appCtx.contentResolver?.notifyChange(
                DocumentsContract.buildChildDocumentsUri(authority(appCtx), parentDocumentId),
                null
            )
        }
    }

    private fun notifyParentChildrenChanged(
        ctx: Context,
        access: UnlockedVaultAccess,
        parentDirId: String,
        documentId: String,
        additionalDocumentId: String? = null
    ) {
        val appCtx = ctx.applicationContext ?: ctx
        runCatching {
            appCtx.contentResolver?.notifyChange(
                DocumentsContract.buildDocumentUri(authority(appCtx), documentId),
                null
            )
        }
        if (!additionalDocumentId.isNullOrBlank() && additionalDocumentId != documentId) {
            runCatching {
                appCtx.contentResolver?.notifyChange(
                    DocumentsContract.buildDocumentUri(authority(appCtx), additionalDocumentId),
                    null
                )
            }
        }
        val parentDocId = runCatching { resolveParentDocumentId(access, parentDirId) }.getOrNull()
        if (parentDocId != null) {
            notifyChildrenChangedSafely(appCtx, parentDocId)
        } else {
            runCatching { notifyChildrenChangedSafely(appCtx, VaultDocumentIdCodec.encodeRoot(access.info.vaultId)) }
        }
    }

    private fun sanitizePipeErrorMessage(error: Throwable): String = when (error) {
        is FileNotFoundException, is NoSuchFileException -> "Vault file not found"
        is SecurityException -> "Access denied"
        is IllegalStateException -> "Vault is locked"
        else -> "Vault stream failed"
    }

    private fun closeQuietly(pfd: ParcelFileDescriptor) {
        runCatching { pfd.close() }
    }

    private class VaultPipeOutputStream(
        private val delegate: OutputStream,
        private val handle: DirectoryVaultKeyHandle,
        private val signal: CancellationSignal?
    ) : OutputStream() {
        override fun write(b: Int) {
            ensureActive()
            delegate.write(b)
        }

        override fun write(b: ByteArray) {
            ensureActive()
            delegate.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            ensureActive()
            delegate.write(b, off, len)
        }

        override fun flush() {
            ensureActive()
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }

        private fun ensureActive() {
            if (handle.isWiped) throw IllegalStateException("Vault is locked")
            if (signal?.isCanceled == true) throw IOException("Operation cancelled")
        }
    }

    private class ReliablePipeInputStream(
        private val delegate: InputStream,
        private val readEnd: ParcelFileDescriptor,
        private val handle: DirectoryVaultKeyHandle,
        private val signal: CancellationSignal?
    ) : InputStream() {
        private var eofChecked = false

        override fun read(): Int {
            ensureActive()
            val value = delegate.read()
            if (value == -1) verifyPeerAtEof()
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            ensureActive()
            val count = delegate.read(b, off, len)
            if (count == -1) verifyPeerAtEof()
            return count
        }

        override fun close() {
            delegate.close()
        }

        private fun ensureActive() {
            if (handle.isWiped) throw IllegalStateException("Vault is locked")
            if (signal?.isCanceled == true) throw IOException("Operation cancelled")
        }

        private fun verifyPeerAtEof() {
            if (eofChecked) return
            eofChecked = true
            ensureActive()
            readEnd.checkError()
        }
    }

    companion object {
        private const val AUTHORITY_SUFFIX = ".vault.documents"
        private const val STREAM_POOL_SIZE = 4
        private const val MAX_UNIQUE_NAME_ATTEMPTS = 100
        private const val MAX_DIR_LOOKUP_NODES = 512
        private const val MAX_NAME_UTF8_BYTES = 255
        private const val MODE_READ = "r"
        private const val MODE_WRITE = "w"
        private const val MODE_WRITE_TRUNCATE = "wt"
        private const val DEFAULT_MIME_TYPE = "application/octet-stream"
        private const val ALL_MIME_TYPES = "*/*"

        private const val SUMMARY_UNLOCKED_EN = "Unlocked"
        private const val SUMMARY_UNLOCKED_RU = "Открыт"
        private const val SUMMARY_LOCKED_EN = "Locked — unlock in PharosFiles"
        private const val SUMMARY_LOCKED_RU = "Заблокирован — откройте в PharosFiles"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID,
            Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE,
            Root.COLUMN_SUMMARY,
            Root.COLUMN_FLAGS,
            Root.COLUMN_ICON,
            Root.COLUMN_MIME_TYPES
        )

        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS,
            Document.COLUMN_SIZE
        )

        fun authority(context: Context): String = "${context.packageName}$AUTHORITY_SUFFIX"

        private fun notifyRootsChangedSafely(ctx: Context) {
            val appCtx = ctx.applicationContext ?: ctx
            runCatching {
                appCtx.contentResolver?.notifyChange(DocumentsContract.buildRootsUri(authority(appCtx)), null)
            }
        }

        internal fun shouldExposeChildren(
            exposeInDocumentsProvider: Boolean,
            isUnlocked: Boolean
        ): Boolean = exposeInDocumentsProvider && isUnlocked
    }
}
