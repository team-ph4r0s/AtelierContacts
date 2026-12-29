package team.pharos.files.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.content.edit
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import team.pharos.common.SafFileHelper
import team.pharos.common.runCatchingCancellable
import team.pharos.crypto.VaultCipherSuite
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileChecksumEngine
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.SafRootBookmark
import team.pharos.files.core.StorageRoot
import team.pharos.files.core.StorageRootType
import team.pharos.files.core.VaultInspectionResult

const val PHAROS_FILES_PREFS_NAME = "pharos_files_prefs"

/**
 * Pure comparator helper for directory listings. Folders always precede files
 * regardless of [sortDir].
 */
fun sortEntries(
    entries: List<FileEntry>,
    sortBy: FileSortBy,
    sortDir: FileSortDir
): List<FileEntry> {
    val fieldComparator = when (sortBy) {
        FileSortBy.NAME -> compareBy<FileEntry> { it.name.lowercase(Locale.ROOT) }
        FileSortBy.SIZE -> compareBy<FileEntry> { it.sizeBytes }
            .thenBy { it.name.lowercase(Locale.ROOT) }
        FileSortBy.MODIFIED -> compareBy<FileEntry> { it.lastModifiedMillis }
            .thenBy { it.name.lowercase(Locale.ROOT) }
        FileSortBy.TYPE -> compareBy<FileEntry> { extensionOf(it.name) }
            .thenBy { it.name.lowercase(Locale.ROOT) }
    }
    val directedComparator = if (sortDir == FileSortDir.DESC) {
        fieldComparator.reversed()
    } else {
        fieldComparator
    }
    return entries.sortedWith(
        compareByDescending<FileEntry> { it.isDirectory }.then(directedComparator)
    )
}

/**
 * Local multi-root file repository for PharosFiles.
 *
 * Every filesystem operation resolves canonical paths and enforces strict
 * per-root containment inside the registered allowed roots (always including
 * [workspaceRoot], plus any granted device storage / SD / OTG directories) so
 * traversal segments and symlinks cannot escape allowed boundaries.
 */
class FilesRepository(
    context: Context,
    private val prefs: SharedPreferences = context.getSharedPreferences(
        PHAROS_FILES_PREFS_NAME,
        Context.MODE_PRIVATE
    )
) {
    private val appContext: Context = context.applicationContext

    @Volatile
    private var cachedWorkspaceRoot: File? = null
    private val initLock = Any()

    @Volatile
    private var extraAllowedRoots: List<File> = emptyList()
    private val rootsLock = Any()

    val workspaceRoot: File
        get() = ensureWorkspaceInitialized()

    val workspaceRootPath: String
        get() = workspaceRoot.canonicalPath

    fun ensureWorkspaceInitialized(): File {
        cachedWorkspaceRoot?.let { return it }
        synchronized(initLock) {
            cachedWorkspaceRoot?.let { return it }
            val initialized = File(appContext.filesDir, WORKSPACE_DIR_NAME).apply {
                if (!exists() && !mkdirs()) {
                    throw IOException("Cannot initialize workspace directory")
                }
                if (list().isNullOrEmpty()) {
                    STARTER_FOLDERS.forEach { folderName ->
                        File(this, folderName).mkdirs()
                    }
                }
            }.canonicalFile
            cachedWorkspaceRoot = initialized
            return initialized
        }
    }

    fun updateAllowedRoots(roots: Collection<File>) {
        val sandbox = workspaceRoot
        val validated = linkedMapOf<String, File>()
        for (candidate in roots) {
            val canonical = runCatchingCancellable {
                if (candidate.path.isBlank()) return@runCatchingCancellable null
                if (candidate.path.indexOf('\u0000') >= 0) return@runCatchingCancellable null
                if (WorkspaceFileOps.hasParentTraversalSegment(candidate.path)) {
                    return@runCatchingCancellable null
                }
                val resolved = candidate.canonicalFile
                if (resolved.exists() && resolved.isDirectory && !WorkspaceFileOps.isSymbolicLink(resolved)) {
                    resolved
                } else {
                    null
                }
            }.getOrNull() ?: continue
            if (canonical.path != sandbox.path) {
                validated.putIfAbsent(canonical.path, canonical)
            }
        }
        synchronized(rootsLock) {
            extraAllowedRoots = validated.values.toList()
        }
    }

    fun getAllowedRootsSnapshot(): List<File> {
        val sandbox = workspaceRoot
        val extras = extraAllowedRoots
        if (extras.isEmpty()) return listOf(sandbox)
        return buildList(extras.size + 1) {
            add(sandbox)
            for (extra in extras) {
                if (extra.path != sandbox.path) {
                    add(extra)
                }
            }
        }
    }

    fun getReadableRootsSnapshot(): List<File> =
        getAllowedRootsSnapshot().filter { dir ->
            runCatchingCancellable { dir.exists() && dir.isDirectory && dir.canRead() }
                .getOrDefault(false)
        }

    fun resolveAllowedRoot(path: String): File {
        return WorkspaceFileOps.resolveAllowedRoot(getAllowedRootsSnapshot(), File(path))
    }

    fun isWithinAllowedRoots(path: String): Boolean = isFileContained(File(path))

    fun isWithinWorkspace(path: String): Boolean = try {
        WorkspaceFileOps.ensureContained(workspaceRoot, File(path))
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IOException) {
        false
    }

    fun resolveContained(path: String): File {
        return WorkspaceFileOps.ensureContained(getAllowedRootsSnapshot(), File(path))
    }

    fun getEffectiveDefaultRoot(roots: List<StorageRoot>): String =
        resolveEffectiveDefaultRoot(roots, workspaceRootPath)

    fun listRecentFiles(
        startRoots: List<File> = getReadableRootsSnapshot(),
        limit: Int = DEFAULT_MAX_RECENT_RESULTS,
        showHidden: Boolean = false
    ): List<FileEntry> {
        val allowedRoots = getAllowedRootsSnapshot()
        val recentFiles = WorkspaceFileOps.walkRecentRegularFiles(
            allowedRoots = allowedRoots,
            startRoots = startRoots,
            limit = limit,
            showHidden = showHidden,
            maxDepth = MAX_RECENT_DEPTH,
            maxVisitedDirs = MAX_RECENT_VISITED_DIRS
        )
        return recentFiles
            .asSequence()
            .filter { file -> file.exists() && file.isFile }
            .map(::toFileEntry)
            .sortedWith(
                compareByDescending<FileEntry> { it.lastModifiedMillis }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
            )
            .toList()
    }

    fun listDirectory(
        dirPath: String,
        showHidden: Boolean = false,
        sortBy: FileSortBy = FileSortBy.NAME,
        sortDir: FileSortDir = FileSortDir.ASC
    ): List<FileEntry> {
        val roots = getAllowedRootsSnapshot()
        val (owningRoot, directory) = WorkspaceFileOps.resolveContainedPair(roots, File(dirPath))
        if (!directory.exists() || !directory.isDirectory) {
            throw IOException("Directory does not exist")
        }
        val children = directory.listFiles() ?: emptyArray()
        val entries = children
            .asSequence()
            .filter { child -> !WorkspaceFileOps.isSymbolicLink(child) }
            .filter { child -> WorkspaceFileOps.isFileContained(owningRoot, child) }
            .filter { child -> showHidden || !child.name.startsWith('.') }
            .map(::toFileEntry)
            .toList()
        return sortEntries(entries, sortBy, sortDir)
    }

    fun searchRecursive(
        query: String,
        startDirPath: String = workspaceRootPath,
        showHidden: Boolean = false,
        maxResults: Int = DEFAULT_MAX_SEARCH_RESULTS
    ): List<FileEntry> {
        val normalized = query.trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty() || maxResults <= 0) return emptyList()

        val roots = getAllowedRootsSnapshot()
        val (owningRoot, startDir) = WorkspaceFileOps.resolveContainedPair(roots, File(startDirPath))
        if (!startDir.exists() || !startDir.isDirectory) return emptyList()

        val results = mutableListOf<FileEntry>()
        val stack = ArrayDeque<Pair<File, Int>>()
        val visitedDirs = HashSet<String>()
        visitedDirs.add(startDir.canonicalPath)
        stack.addLast(startDir to 0)

        while (stack.isNotEmpty() && results.size < maxResults) {
            val (dir, depth) = stack.removeFirst()
            if (depth > MAX_SEARCH_DEPTH) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (WorkspaceFileOps.isSymbolicLink(child)) continue
                if (!WorkspaceFileOps.isFileContained(owningRoot, child)) continue
                if (!showHidden && child.name.startsWith('.')) continue
                if (child.name.lowercase(Locale.ROOT).contains(normalized)) {
                    results.add(toFileEntry(child))
                    if (results.size >= maxResults) break
                }
                if (child.isDirectory && depth < MAX_SEARCH_DEPTH && visitedDirs.size < MAX_SEARCH_VISITED_DIRS) {
                    val canonicalChild = child.canonicalFile
                    if (visitedDirs.add(canonicalChild.path)) {
                        stack.addLast(canonicalChild to (depth + 1))
                    }
                }
            }
        }
        return sortEntries(results, FileSortBy.NAME, FileSortDir.ASC)
    }

    fun listVaultFiles(showHidden: Boolean = false): List<FileEntry> {
        val results = mutableListOf<FileEntry>()
        val stack = ArrayDeque<Pair<File, Int>>()
        val visitedDirs = HashSet<String>()
        val root = workspaceRoot
        visitedDirs.add(root.canonicalPath)
        stack.addLast(root to 0)

        while (stack.isNotEmpty() && results.size < DEFAULT_MAX_SEARCH_RESULTS) {
            val (dir, depth) = stack.removeFirst()
            if (depth > MAX_SEARCH_DEPTH) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (WorkspaceFileOps.isSymbolicLink(child)) continue
                if (!WorkspaceFileOps.isFileContained(root, child)) continue
                if (!showHidden && child.name.startsWith('.')) continue
                if (child.isDirectory) {
                    if (depth < MAX_SEARCH_DEPTH) {
                        val canonicalChild = child.canonicalFile
                        if (visitedDirs.add(canonicalChild.path)) {
                            stack.addLast(canonicalChild to (depth + 1))
                        }
                    }
                } else if (child.name.lowercase(Locale.ROOT).endsWith(EXT_PHVAULT)) {
                    results.add(toFileEntry(child))
                }
            }
        }
        return sortEntries(results, FileSortBy.MODIFIED, FileSortDir.DESC)
    }

    fun createFolder(parentDirPath: String, folderName: String): FileEntry {
        val roots = getAllowedRootsSnapshot()
        val (owningRoot, parentDir) = WorkspaceFileOps.resolveContainedPair(roots, File(parentDirPath))
        if (!parentDir.isDirectory) {
            throw IOException("Parent path is not a directory")
        }
        val safeName = validateEntryName(folderName)
        val target = WorkspaceFileOps.ensureContained(owningRoot, File(parentDir, safeName))
        if (target.exists()) {
            throw IOException("Folder already exists")
        }
        if (!target.mkdir()) {
            throw IOException("Unable to create folder")
        }
        return toFileEntry(target)
    }

    fun renameEntry(path: String, newName: String): FileEntry {
        val roots = getAllowedRootsSnapshot()
        val (owningRoot, source) = WorkspaceFileOps.resolveContainedPair(roots, File(path))
        if (WorkspaceFileOps.isProtectedRoot(source, roots)) {
            throw SecurityException("Cannot rename storage root")
        }
        if (!source.exists()) {
            throw IOException("Entry does not exist")
        }
        val parentDir = WorkspaceFileOps.ensureContained(
            owningRoot,
            source.parentFile ?: throw SecurityException("Cannot rename storage root")
        )
        val safeName = validateEntryName(newName)
        val target = WorkspaceFileOps.ensureContained(owningRoot, File(parentDir, safeName))
        if (target == source) {
            return toFileEntry(source)
        }
        if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Destination already exists")
        }
        if (!WorkspaceFileOps.moveNoReplace(source, target)) {
            throw IOException("Unable to rename entry")
        }
        return toFileEntry(target)
    }

    fun copyEntries(sourcePaths: List<String>, targetDirPath: String): List<FileEntry> {
        val roots = getAllowedRootsSnapshot()
        val (targetRoot, targetDir) = WorkspaceFileOps.resolveContainedPair(roots, File(targetDirPath))
        if (!targetDir.isDirectory) {
            throw IOException("Target path is not a directory")
        }
        val copied = mutableListOf<FileEntry>()
        for (sourcePath in sourcePaths) {
            val source = WorkspaceFileOps.ensureContained(roots, File(sourcePath))
            if (WorkspaceFileOps.isProtectedRoot(source, roots) || !source.exists()) {
                throw IOException("Invalid source entry")
            }
            if (source.isDirectory && isSameOrDescendant(targetDir, source)) {
                throw IOException("Cannot copy folder into itself")
            }
            val destination = WorkspaceFileOps.ensureContained(
                targetRoot,
                uniqueDestination(targetDir, source.name)
            )
            copyEntryAtomically(roots, targetRoot, source, destination)
            copied.add(toFileEntry(destination))
        }
        return copied
    }

    fun moveEntries(sourcePaths: List<String>, targetDirPath: String): List<FileEntry> {
        val roots = getAllowedRootsSnapshot()
        val (targetRoot, targetDir) = WorkspaceFileOps.resolveContainedPair(roots, File(targetDirPath))
        if (!targetDir.isDirectory) {
            throw IOException("Target path is not a directory")
        }
        val moved = mutableListOf<FileEntry>()
        for (sourcePath in sourcePaths) {
            val source = WorkspaceFileOps.ensureContained(roots, File(sourcePath))
            if (WorkspaceFileOps.isProtectedRoot(source, roots)) {
                throw SecurityException("Cannot move storage root")
            }
            if (!source.exists()) {
                throw IOException("Invalid source entry")
            }
            if (source.parentFile?.canonicalFile == targetDir) {
                moved.add(toFileEntry(source))
                continue
            }
            if (source.isDirectory && isSameOrDescendant(targetDir, source)) {
                throw IOException("Cannot move folder into itself")
            }
            val destination = WorkspaceFileOps.ensureContained(
                targetRoot,
                uniqueDestination(targetDir, source.name)
            )
            if (!WorkspaceFileOps.moveNoReplace(source, destination)) {
                copyEntryAtomically(roots, targetRoot, source, destination)
                if (!WorkspaceFileOps.deleteRecursivelyContained(roots, source)) {
                    throw IOException("Moved copy created, but source could not be removed")
                }
            }
            moved.add(toFileEntry(destination))
        }
        return moved
    }

    fun deleteEntries(paths: List<String>): Int {
        var deletedCount = 0
        val roots = getAllowedRootsSnapshot()
        for (path in paths) {
            val target = WorkspaceFileOps.resolveNoFollowContained(roots, path)
            if (WorkspaceFileOps.isProtectedRoot(target, roots)) {
                throw SecurityException("Cannot delete storage root")
            }
            if (!Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) continue
            if (WorkspaceFileOps.deleteRecursivelyContained(roots, target)) {
                deletedCount++
            }
        }
        return deletedCount
    }

    fun importFromUri(
        uri: Uri,
        targetDirPath: String,
        maxBytes: Long = DEFAULT_MAX_IMPORT_BYTES
    ): FileEntry {
        val targetDir = resolveContained(targetDirPath)
        if (!targetDir.isDirectory) {
            throw IOException("Target path is not a directory")
        }
        val rawName = queryDisplayName(uri) ?: uri.lastPathSegment ?: DEFAULT_IMPORT_NAME
        val safeName = SafFileHelper.sanitizeFileName(rawName, fallback = DEFAULT_IMPORT_NAME)
        val destination = ensureContained(uniqueDestination(targetDir, safeName))
        val tempFile = createTempSibling(destination)
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open selected file")
        var moved = false
        try {
            val copiedBytes = input.use { stream ->
                FileOutputStream(tempFile).use { output ->
                    val written = SafFileHelper.copyWithLimit(stream, output, maxBytes)
                    output.flush()
                    output.fd.sync()
                    written
                }
            }
            if (!tempFile.exists() || tempFile.length() != copiedBytes) {
                throw IOException("Imported file write did not complete")
            }
            if (!WorkspaceFileOps.moveNoReplace(tempFile, destination)) {
                throw IOException("Unable to finalize imported file")
            }
            moved = true
            return toFileEntry(destination)
        } finally {
            if (!moved && tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    fun createArchive(
        sourcePaths: List<String>,
        targetDirPath: String,
        archiveName: String,
        format: ArchiveFormat,
        passphrase: CharArray? = null,
        cipherSuite: VaultCipherSuite = VaultCipherSuite.AES_256_GCM
    ): FileEntry {
        var localSecret: CharArray? = null
        var tempFile: File? = null
        var moved = false
        try {
            localSecret = passphrase?.copyOf()
            passphrase?.fill('\u0000')

            val sources = sourcePaths.map { path ->
                val resolved = resolveContained(path)
                if (!resolved.exists()) {
                    throw IOException("Archive source does not exist")
                }
                resolved
            }
            if (sources.isEmpty()) {
                throw IllegalArgumentException("Select at least one file or folder")
            }

            val targetDir = resolveContained(targetDirPath)
            if (!targetDir.isDirectory) {
                throw IOException("Target path is not a directory")
            }
            val safeFileName = ensureArchiveExtension(archiveName, format)
            val destination = ensureContained(uniqueDestination(targetDir, safeFileName))
            val staging = createTempSibling(destination)
            tempFile = staging

            when (format) {
                ArchiveFormat.ZIP -> ArchiveEngine.createZip(sources, staging)
                ArchiveFormat.TAR -> ArchiveEngine.createTar(sources, staging)
                ArchiveFormat.PHVAULT -> {
                    val secret = localSecret
                        ?: throw IllegalArgumentException("Passphrase is required for .phvault archives")
                    ArchiveEngine.createPhVault(sources, staging, secret, cipherSuite)
                }
            }
            if (!staging.exists() || !staging.isFile) {
                throw IOException("Archive creation did not complete")
            }
            if (!WorkspaceFileOps.moveNoReplace(staging, destination)) {
                throw IOException("Unable to finalize archive")
            }
            moved = true
            return toFileEntry(destination)
        } finally {
            localSecret?.fill('\u0000')
            passphrase?.fill('\u0000')
            if (!moved && tempFile != null && tempFile.exists()) {
                tempFile.delete()
            }
        }
    }

    fun extractArchive(
        archivePath: String,
        destDirPath: String? = null,
        passphrase: CharArray? = null
    ): Int {
        var localSecret: CharArray? = null
        try {
            localSecret = passphrase?.copyOf()
            passphrase?.fill('\u0000')

            val archiveFile = resolveContained(archivePath)
            if (!archiveFile.exists() || !archiveFile.isFile) {
                throw IOException("Archive file does not exist")
            }
            val format = detectArchiveFormat(archiveFile.name)
                ?: throw IllegalArgumentException("Unsupported archive format")
            val destDir = if (destDirPath != null) {
                resolveContained(destDirPath)
            } else {
                val parent = ensureContained(archiveFile.parentFile ?: workspaceRoot)
                val stem = stripArchiveExtension(archiveFile.name).ifBlank { DEFAULT_EXTRACT_DIR }
                ensureContained(uniqueDestination(parent, SafFileHelper.sanitizeFileName(stem, DEFAULT_EXTRACT_DIR)))
            }
            return when (format) {
                ArchiveFormat.ZIP -> ArchiveEngine.extractZip(archiveFile, destDir)
                ArchiveFormat.TAR -> ArchiveEngine.extractTar(archiveFile, destDir)
                ArchiveFormat.PHVAULT -> {
                    val secret = localSecret
                        ?: throw IllegalArgumentException("Passphrase is required for .phvault archives")
                    ArchiveEngine.extractPhVault(archiveFile, destDir, secret)
                }
            }
        } finally {
            localSecret?.fill('\u0000')
            passphrase?.fill('\u0000')
        }
    }

    fun listArchive(
        archivePath: String,
        passphrase: CharArray? = null
    ): List<ArchiveEntryInfo> = inspectArchive(archivePath, passphrase).entries

    fun inspectArchive(
        archivePath: String,
        passphrase: CharArray? = null
    ): VaultInspectionResult {
        var localSecret: CharArray? = null
        try {
            localSecret = passphrase?.copyOf()
            passphrase?.fill('\u0000')

            val archiveFile = resolveContained(archivePath)
            if (!archiveFile.exists() || !archiveFile.isFile) {
                throw IOException("Archive file does not exist")
            }
            val format = detectArchiveFormat(archiveFile.name)
                ?: throw IllegalArgumentException("Unsupported archive format")
            return when (format) {
                ArchiveFormat.ZIP -> VaultInspectionResult(entries = ArchiveEngine.listZip(archiveFile))
                ArchiveFormat.TAR -> VaultInspectionResult(entries = ArchiveEngine.listTar(archiveFile))
                ArchiveFormat.PHVAULT -> {
                    val secret = localSecret
                        ?: throw IllegalArgumentException("Passphrase is required for .phvault archives")
                    ArchiveEngine.inspectPhVault(archiveFile, secret)
                }
            }
        } finally {
            localSecret?.fill('\u0000')
            passphrase?.fill('\u0000')
        }
    }

    fun readTextExcerpt(
        path: String,
        maxChars: Int = DEFAULT_TEXT_EXCERPT_MAX_CHARS
    ): String {
        val safeMaxChars = maxChars.coerceIn(1, DEFAULT_TEXT_EXCERPT_MAX_CHARS)
        val file = resolveContained(path)
        if (!file.exists() || !file.isFile) {
            throw IOException("Target is not a readable file")
        }
        val maxBytes = safeMaxChars * UTF8_MAX_BYTES_PER_CHAR
        val buffer = ByteArray(maxBytes)
        var totalRead = 0
        file.inputStream().use { input ->
            while (totalRead < maxBytes) {
                val read = input.read(buffer, totalRead, maxBytes - totalRead)
                if (read == -1) break
                totalRead += read
            }
        }
        if (totalRead == 0) return ""
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        val decoded = decoder.decode(ByteBuffer.wrap(buffer, 0, totalRead)).toString()
        val trimmedTail = if (totalRead == maxBytes) decoded.trimEnd('\uFFFD') else decoded
        return normalizeExcerpt(trimmedTail, safeMaxChars)
    }

    fun computeChecksums(path: String, isCancelled: () -> Boolean = { false }): ChecksumResult {
        val file = resolveContained(path)
        if (!file.exists() || !file.isFile) {
            throw IOException("Target is not a readable file")
        }
        return FileChecksumEngine.computeChecksums(file, isCancelled)
    }

    fun getShareableUri(path: String): Uri {
        val authority = "${appContext.packageName}.fileprovider"
        return resolveShareableTarget(
            path = path,
            allowedRoots = getAllowedRootsSnapshot(),
            cacheDir = appContext.cacheDir,
            uriResolver = { target -> FileProvider.getUriForFile(appContext, authority, target) }
        )
    }

    fun getSafRoots(): List<SafRootBookmark> {
        val raw = prefs.getString(KEY_SAF_ROOTS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatchingCancellable {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val uri = obj.optString(JSON_URI).trim()
                    val name = obj.optString(JSON_DISPLAY_NAME).trim()
                    val canRead = obj.optBoolean(JSON_CAN_READ, true)
                    val canWrite = obj.optBoolean(JSON_CAN_WRITE, false)
                    if (uri.isNotEmpty()) {
                        add(
                            SafRootBookmark(
                                uriString = uri,
                                displayName = name.ifEmpty { uri },
                                canRead = canRead,
                                canWrite = canWrite
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addSafRoot(uri: Uri, displayName: String? = null): SafRootBookmark {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Verified below against contentResolver.persistedUriPermissions.
            } catch (_: IllegalArgumentException) {
                // Verified below against contentResolver.persistedUriPermissions.
            }
        } catch (_: IllegalArgumentException) {
            // Verified below against contentResolver.persistedUriPermissions.
        }

        val grant = verifyPersistedGrant(uri)
        val resolvedName = displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: queryDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: DEFAULT_SAF_NAME
        val bookmark = SafRootBookmark(
            uriString = uri.toString(),
            displayName = resolvedName,
            canRead = grant.canRead,
            canWrite = grant.canWrite
        )
        val updated = getSafRoots()
            .filterNot { it.uriString == bookmark.uriString } + bookmark
        persistSafRoots(updated)
        return bookmark
    }

    fun removeSafTree(uriString: String): Boolean {
        val trimmed = uriString.trim()
        if (trimmed.isEmpty()) return false
        val current = getSafRoots()
        val updated = current.filterNot { it.uriString == trimmed }
        val removed = updated.size != current.size
        if (removed) {
            persistSafRoots(updated)
        }
        releasePersistedGrant(trimmed)
        return removed
    }

    fun removeSafRoot(uriString: String): Boolean = removeSafTree(uriString)

    fun isOpenFilesOnlyInArca(): Boolean =
        prefs.getBoolean(KEY_OPEN_FILES_ONLY_IN_ARCA, true)

    fun setOpenFilesOnlyInArca(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_OPEN_FILES_ONLY_IN_ARCA, enabled) }
    }

    fun detectArchiveFormat(fileName: String): ArchiveFormat? {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(EXT_PHVAULT) -> ArchiveFormat.PHVAULT
            lower.endsWith(EXT_ZIP) -> ArchiveFormat.ZIP
            lower.endsWith(EXT_TAR) -> ArchiveFormat.TAR
            else -> null
        }
    }

    private fun verifyPersistedGrant(uri: Uri): PersistedGrantState {
        val target = uri.toString()
        val match = runCatchingCancellable {
            appContext.contentResolver.persistedUriPermissions.firstOrNull { permission ->
                permission.uri == uri || permission.uri.toString() == target
            }
        }.getOrNull()
        if (match == null || (!match.isReadPermission && !match.isWritePermission)) {
            throw SecurityException("Persisted folder permission was not granted")
        }
        return PersistedGrantState(
            canRead = match.isReadPermission,
            canWrite = match.isWritePermission
        )
    }

    private fun releasePersistedGrant(uriString: String) {
        val uri = runCatchingCancellable { Uri.parse(uriString) }.getOrNull() ?: return
        val held = runCatchingCancellable {
            appContext.contentResolver.persistedUriPermissions.firstOrNull { permission ->
                permission.uri == uri || permission.uri.toString() == uriString
            }
        }.getOrNull()
        val flags = if (held != null) {
            var heldFlags = 0
            if (held.isReadPermission) heldFlags = heldFlags or Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (held.isWritePermission) heldFlags = heldFlags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            heldFlags
        } else {
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        }
        if (flags == 0) return
        try {
            appContext.contentResolver.releasePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // Permission may already be revoked.
        } catch (_: IllegalArgumentException) {
            // Ignored for non-SAF or invalid URIs.
        }
    }

    private fun persistSafRoots(roots: List<SafRootBookmark>) {
        val array = JSONArray()
        for (root in roots) {
            val obj = JSONObject()
                .put(JSON_URI, root.uriString)
                .put(JSON_DISPLAY_NAME, root.displayName)
                .put(JSON_CAN_READ, root.canRead)
                .put(JSON_CAN_WRITE, root.canWrite)
            array.put(obj)
        }
        prefs.edit { putString(KEY_SAF_ROOTS, array.toString()) }
    }

    private fun ensureContained(file: File): File =
        WorkspaceFileOps.ensureContained(getAllowedRootsSnapshot(), file)

    private fun isFileContained(file: File): Boolean =
        WorkspaceFileOps.isFileContained(getAllowedRootsSnapshot(), file)

    private fun isSameOrDescendant(candidate: File, ancestor: File): Boolean {
        val candidatePath = candidate.canonicalPath
        val ancestorPath = ancestor.canonicalPath
        return candidatePath == ancestorPath ||
            candidatePath.startsWith(ancestorPath + File.separator)
    }

    private fun validateEntryName(rawName: String): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") {
            throw IllegalArgumentException("Invalid file or folder name")
        }
        if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.any { it < ' ' }) {
            throw IllegalArgumentException("Name contains disallowed characters")
        }
        return trimmed
    }

    private fun uniqueDestination(parentDir: File, desiredName: String): File {
        val initial = File(parentDir, desiredName)
        if (!initial.exists()) return initial
        val dotIndex = desiredName.lastIndexOf('.')
        val hasExtension = dotIndex > 0 && dotIndex < desiredName.lastIndex
        val stem = if (hasExtension) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (hasExtension) desiredName.substring(dotIndex) else ""
        for (index in 1..MAX_COLLISION_ATTEMPTS) {
            val candidate = File(parentDir, "$stem ($index)$ext")
            if (!candidate.exists()) return candidate
        }
        throw IOException("Too many files with the same name")
    }

    private fun createTempSibling(destination: File, targetRoot: File? = null): File {
        val roots = if (targetRoot != null) listOf(targetRoot) else getAllowedRootsSnapshot()
        val parent = WorkspaceFileOps.ensureContained(
            roots,
            destination.parentFile ?: workspaceRoot
        )
        return WorkspaceFileOps.ensureContained(
            roots,
            File(parent, "$TEMP_FILE_PREFIX${UUID.randomUUID()}")
        )
    }

    private fun copyEntryAtomically(
        allowedRoots: Collection<File>,
        targetRoot: File,
        source: File,
        destination: File
    ) {
        val safeDestination = WorkspaceFileOps.ensureContained(targetRoot, destination)
        if (source.isDirectory) {
            val stagingDir = createTempSibling(safeDestination, targetRoot)
            var moved = false
            try {
                if (!stagingDir.mkdir()) {
                    throw IOException("Unable to create temporary staging directory")
                }
                copyDirectoryContents(allowedRoots, source, stagingDir)
                if (!WorkspaceFileOps.moveNoReplace(stagingDir, safeDestination)) {
                    throw IOException("Unable to finalize copied directory")
                }
                moved = true
            } finally {
                if (!moved && stagingDir.exists()) {
                    WorkspaceFileOps.deleteRecursivelyContained(allowedRoots, stagingDir)
                }
            }
        } else {
            val tempFile = createTempSibling(safeDestination, targetRoot)
            var moved = false
            try {
                copyFileVerified(source, tempFile)
                if (!WorkspaceFileOps.moveNoReplace(tempFile, safeDestination)) {
                    throw IOException("Unable to finalize copied file")
                }
                moved = true
            } finally {
                if (!moved && tempFile.exists()) {
                    tempFile.delete()
                }
            }
        }
    }

    private fun copyDirectoryContents(
        allowedRoots: Collection<File>,
        sourceDir: File,
        stagingDir: File
    ) {
        WorkspaceFileOps.copyDirectoryContents(allowedRoots, sourceDir, stagingDir)
    }

    private fun copyFileVerified(source: File, destination: File) {
        WorkspaceFileOps.copyFileVerified(source, destination)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatchingCancellable {
        appContext.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() } else null
            } else {
                null
            }
        }
    }.getOrNull()

    private fun ensureArchiveExtension(rawName: String, format: ArchiveFormat): String {
        val ext = when (format) {
            ArchiveFormat.ZIP -> EXT_ZIP
            ArchiveFormat.TAR -> EXT_TAR
            ArchiveFormat.PHVAULT -> EXT_PHVAULT
        }
        val clean = SafFileHelper.sanitizeFileName(rawName, fallback = "archive")
        return if (clean.lowercase(Locale.ROOT).endsWith(ext)) {
            clean
        } else {
            SafFileHelper.sanitizeFileName("$clean$ext", fallback = "archive$ext")
        }
    }

    private fun stripArchiveExtension(fileName: String): String {
        val lower = fileName.lowercase(Locale.ROOT)
        return when {
            lower.endsWith(EXT_PHVAULT) -> fileName.dropLast(EXT_PHVAULT.length)
            lower.endsWith(EXT_ZIP) -> fileName.dropLast(EXT_ZIP.length)
            lower.endsWith(EXT_TAR) -> fileName.dropLast(EXT_TAR.length)
            else -> fileName.substringBeforeLast('.', fileName)
        }
    }

    private fun toFileEntry(file: File): FileEntry {
        val isDir = file.isDirectory
        val childrenCount = if (isDir) {
            file.list()?.size ?: 0
        } else {
            0
        }
        val cipherSuite = if (!isDir && file.name.lowercase(Locale.ROOT).endsWith(EXT_PHVAULT)) {
            ArchiveEngine.detectVaultCipherSuite(file)
        } else {
            null
        }
        return FileEntry(
            path = file.canonicalPath,
            name = file.name,
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else file.length(),
            lastModifiedMillis = file.lastModified(),
            mimeType = if (isDir) MIME_DIRECTORY else guessMimeType(file.name),
            childCount = childrenCount,
            isHidden = file.name.startsWith('.'),
            cipherSuite = cipherSuite
        )
    }

    private fun guessMimeType(fileName: String): String {
        val lower = fileName.lowercase(Locale.ROOT)
        if (lower.endsWith(EXT_PHVAULT)) return MIME_PHVAULT
        if (lower.endsWith(EXT_TAR)) return MIME_TAR
        if (lower.endsWith(EXT_ZIP)) return MIME_ZIP
        val ext = extensionOf(fileName)
        if (ext.isEmpty()) return MIME_OCTET_STREAM
        val fromMap = try {
            MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
        } catch (_: RuntimeException) {
            null
        }
        return fromMap ?: MIME_OCTET_STREAM
    }

    companion object {
        const val WORKSPACE_DIR_NAME = "workspace"
        const val DEFAULT_MAX_SEARCH_RESULTS = 200
        const val DEFAULT_MAX_RECENT_RESULTS = 200
        const val DEFAULT_MAX_IMPORT_BYTES = 128L * 1024L * 1024L
        const val DEFAULT_TEXT_EXCERPT_MAX_CHARS = 256
        const val KEY_OPEN_FILES_ONLY_IN_ARCA = "open_files_only_in_arca"
        const val SHARED_CACHE_DIR_NAME = "shared"
        const val EXT_HANDOFF_DIR_NAME = "ext_handoff"
        const val EXT_HANDOFF_TTL_MILLIS = 15L * 60L * 1000L
        const val DEFAULT_MAX_EXT_HANDOFF_BYTES = 256L * 1024L * 1024L
        const val EXT_HANDOFF_SPACE_HEADROOM_BYTES = 4L * 1024L * 1024L

        private const val UTF8_MAX_BYTES_PER_CHAR = 4
        private const val EXT_HANDOFF_BUFFER_BYTES = 64 * 1024
        private const val MAX_EXT_HANDOFF_SLOT_ATTEMPTS = 16
        private const val MAX_EXT_HANDOFF_SWEEP_DEPTH = 4
        private const val DEFAULT_EXT_HANDOFF_NAME = "shared_file"

        private const val MAX_SEARCH_DEPTH = 12
        private const val MAX_SEARCH_VISITED_DIRS = 5000
        private const val MAX_RECENT_DEPTH = WorkspaceFileOps.DEFAULT_MAX_RECENT_DEPTH
        private const val MAX_RECENT_VISITED_DIRS = WorkspaceFileOps.DEFAULT_MAX_RECENT_VISITED_DIRS
        private const val MAX_COLLISION_ATTEMPTS = 999
        private const val KEY_SAF_ROOTS = "pref_saf_roots"
        private const val JSON_URI = "uri"
        private const val JSON_DISPLAY_NAME = "displayName"
        private const val JSON_CAN_READ = "canRead"
        private const val JSON_CAN_WRITE = "canWrite"
        private const val TEMP_FILE_PREFIX = ".tmp-"
        private const val DEFAULT_IMPORT_NAME = "imported_file"
        private const val DEFAULT_EXTRACT_DIR = "extracted"
        private const val DEFAULT_SAF_NAME = "Folder"

        private const val EXT_ZIP = ".zip"
        private const val EXT_TAR = ".tar"
        private const val EXT_PHVAULT = ".phvault"

        private const val MIME_DIRECTORY = "vnd.android.document/directory"
        private const val MIME_OCTET_STREAM = "application/octet-stream"
        private const val MIME_ZIP = "application/zip"
        private const val MIME_TAR = "application/x-tar"
        private const val MIME_PHVAULT = "application/x-pharos-vault"

        private val STARTER_FOLDERS = listOf("Documents", "Archives", "Vaults")

        internal fun resolveEffectiveDefaultRoot(
            roots: List<StorageRoot>,
            fallbackRootPath: String
        ): String {
            val candidate = roots.firstOrNull { it.type == StorageRootType.INTERNAL && it.isPrimary }
                ?: roots.firstOrNull { it.type == StorageRootType.INTERNAL }
            if (candidate != null && candidate.rootPath.isNotBlank()) {
                val resolved = runCatchingCancellable {
                    val raw = File(candidate.rootPath)
                    if (raw.path.indexOf('\u0000') >= 0 ||
                        WorkspaceFileOps.hasParentTraversalSegment(raw.path)
                    ) {
                        null
                    } else {
                        val canonical = raw.canonicalFile
                        if (canonical.exists() &&
                            canonical.isDirectory &&
                            canonical.canRead() &&
                            !WorkspaceFileOps.isSymbolicLink(canonical)
                        ) {
                            canonical.canonicalPath
                        } else {
                            null
                        }
                    }
                }.getOrNull()
                if (resolved != null) {
                    return resolved
                }
            }
            return fallbackRootPath
        }

        internal fun <T> resolveShareableTarget(
            path: String,
            allowedRoots: Collection<File>,
            cacheDir: File?,
            uriResolver: (File) -> T,
            maxBytes: Long = DEFAULT_MAX_EXT_HANDOFF_BYTES,
            ttlMillis: Long = EXT_HANDOFF_TTL_MILLIS,
            headroomBytes: Long = EXT_HANDOFF_SPACE_HEADROOM_BYTES,
            nowMillis: Long = System.currentTimeMillis(),
            usableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace }
        ): T {
            val file = WorkspaceFileOps.ensureContained(allowedRoots, File(path))
            if (WorkspaceFileOps.isSymbolicLink(file)) {
                throw SecurityException("Symbolic links cannot be shared")
            }
            val filePath = try {
                file.toPath()
            } catch (_: InvalidPathException) {
                throw SecurityException("Invalid file path")
            }
            if (!Files.exists(filePath, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isRegularFile(filePath, LinkOption.NOFOLLOW_LINKS)
            ) {
                throw IOException("Only existing files can be shared")
            }
            return try {
                uriResolver(file)
            } catch (_: IllegalArgumentException) {
                val resolvedCacheDir = cacheDir
                    ?: throw IOException("Application cache directory is unavailable")
                val stagedFile = stageExternalHandoffFile(
                    sourceFile = file,
                    cacheDir = resolvedCacheDir,
                    maxBytes = maxBytes,
                    ttlMillis = ttlMillis,
                    headroomBytes = headroomBytes,
                    nowMillis = nowMillis,
                    usableSpaceProvider = usableSpaceProvider
                )
                try {
                    uriResolver(stagedFile)
                } catch (error: Throwable) {
                    cleanupStagedEntryQuietly(resolvedCacheDir, stagedFile)
                    throw error
                }
            }
        }

        internal fun stageExternalHandoffFile(
            sourceFile: File,
            cacheDir: File,
            maxBytes: Long = DEFAULT_MAX_EXT_HANDOFF_BYTES,
            ttlMillis: Long = EXT_HANDOFF_TTL_MILLIS,
            headroomBytes: Long = EXT_HANDOFF_SPACE_HEADROOM_BYTES,
            nowMillis: Long = System.currentTimeMillis(),
            usableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace }
        ): File {
            require(maxBytes >= 0L) { "maxBytes must be non-negative" }
            require(ttlMillis >= 0L) { "ttlMillis must be non-negative" }
            require(headroomBytes >= 0L) { "headroomBytes must be non-negative" }

            if (WorkspaceFileOps.isSymbolicLink(sourceFile)) {
                throw SecurityException("Symbolic links cannot be shared")
            }
            val sourcePath = try {
                sourceFile.toPath()
            } catch (_: InvalidPathException) {
                throw SecurityException("Invalid source file path")
            }
            if (!Files.exists(sourcePath, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isRegularFile(sourcePath, LinkOption.NOFOLLOW_LINKS)
            ) {
                throw IOException("Only existing files can be shared")
            }

            val canonicalCacheDir = ensureCanonicalDirectoryNoSymlink(cacheDir)
            val sharedDir = ensureContainedChildDirectory(canonicalCacheDir, SHARED_CACHE_DIR_NAME)
            val handoffRoot = ensureContainedChildDirectory(sharedDir, EXT_HANDOFF_DIR_NAME)

            sweepHandoffDirectory(
                rootCanonical = handoffRoot,
                currentDir = handoffRoot,
                maxAgeMillis = ttlMillis,
                nowMillis = nowMillis
            )

            val declaredSize = sourceFile.length().coerceAtLeast(0L)
            if (declaredSize > maxBytes) {
                throw IOException("File exceeds maximum size for sharing")
            }
            val usableSpace = usableSpaceProvider(canonicalCacheDir)
            if (!hasSufficientHandoffSpace(usableSpace, declaredSize, headroomBytes)) {
                throw IOException("Insufficient cache space to prepare file for sharing")
            }
            val availableBudget = (usableSpace - headroomBytes).coerceAtLeast(0L)
            val effectiveCopyLimit = minOf(maxBytes, availableBudget)

            val entryDir = createUniqueHandoffSlotDir(handoffRoot)
            var succeeded = false
            try {
                val sanitizedName = sanitizeHandoffFileName(sourceFile.name)
                val stagedFile = File(entryDir, sanitizedName)
                val stagedPath = stagedFile.toPath()
                if (Files.isSymbolicLink(stagedPath) || stagedFile.canonicalFile.parentFile != entryDir) {
                    throw SecurityException("Staged handoff path escapes staging directory")
                }
                copyFileBoundedNoFollow(
                    sourceFile = sourceFile,
                    stagedFile = stagedFile,
                    maxBytes = maxBytes,
                    effectiveCopyLimit = effectiveCopyLimit
                )
                if (Files.isSymbolicLink(stagedPath)) {
                    throw SecurityException("Staged handoff file cannot be a symbolic link")
                }
                val canonicalStaged = stagedFile.canonicalFile
                if (canonicalStaged.parentFile != entryDir) {
                    throw SecurityException("Staged handoff file escapes staging directory")
                }
                if (nowMillis > 0L) {
                    canonicalStaged.setLastModified(nowMillis)
                    entryDir.setLastModified(nowMillis)
                }
                markStagedFileReadOnly(canonicalStaged)
                succeeded = true
                return canonicalStaged
            } finally {
                if (!succeeded) {
                    cleanupDirectoryQuietly(handoffRoot, entryDir)
                }
            }
        }

        internal fun sweepExternalHandoffCache(
            cacheDir: File,
            maxAgeMillis: Long = EXT_HANDOFF_TTL_MILLIS,
            nowMillis: Long = System.currentTimeMillis()
        ): Int {
            require(maxAgeMillis >= 0L) { "maxAgeMillis must be non-negative" }
            val handoffRoot = resolveExistingHandoffRoot(cacheDir) ?: return 0
            return sweepHandoffDirectory(
                rootCanonical = handoffRoot,
                currentDir = handoffRoot,
                maxAgeMillis = maxAgeMillis,
                nowMillis = nowMillis
            )
        }

        internal fun hasSufficientHandoffSpace(
            usableSpaceBytes: Long,
            requiredBytes: Long,
            headroomBytes: Long = EXT_HANDOFF_SPACE_HEADROOM_BYTES
        ): Boolean {
            if (usableSpaceBytes < 0L || requiredBytes < 0L || headroomBytes < 0L) return false
            if (Long.MAX_VALUE - requiredBytes < headroomBytes) return false
            return usableSpaceBytes >= requiredBytes + headroomBytes
        }

        private fun ensureCanonicalDirectoryNoSymlink(dir: File): File {
            val dirPath = try {
                dir.toPath()
            } catch (_: InvalidPathException) {
                throw SecurityException("Invalid cache directory path")
            }
            if (Files.isSymbolicLink(dirPath)) {
                throw SecurityException("Cache directory cannot be a symbolic link")
            }
            if (!Files.exists(dirPath, LinkOption.NOFOLLOW_LINKS)) {
                if (!dir.mkdirs() && !dir.isDirectory) {
                    throw IOException("Unable to initialize cache directory")
                }
            }
            if (Files.isSymbolicLink(dirPath) || !Files.isDirectory(dirPath, LinkOption.NOFOLLOW_LINKS)) {
                throw SecurityException("Cache directory is invalid")
            }
            return dir.canonicalFile
        }

        private fun ensureContainedChildDirectory(parentCanonical: File, childName: String): File {
            val child = File(parentCanonical, childName)
            val childPath = child.toPath()
            if (Files.isSymbolicLink(childPath)) {
                throw SecurityException("Staging directory cannot be a symbolic link")
            }
            if (!Files.exists(childPath, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    Files.createDirectory(childPath)
                } catch (_: FileAlreadyExistsException) {
                    // Created concurrently; validated below.
                }
            }
            if (Files.isSymbolicLink(childPath) || !Files.isDirectory(childPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Staging path is not a directory")
            }
            val canonicalChild = child.canonicalFile
            if (canonicalChild.parentFile != parentCanonical) {
                throw SecurityException("Staging directory escapes parent directory")
            }
            return canonicalChild
        }

        private fun createUniqueHandoffSlotDir(handoffRoot: File): File {
            for (attempt in 0 until MAX_EXT_HANDOFF_SLOT_ATTEMPTS) {
                val candidate = File(handoffRoot, UUID.randomUUID().toString())
                val candidatePath = candidate.toPath()
                if (Files.isSymbolicLink(candidatePath)) {
                    throw SecurityException("Staging directory cannot be a symbolic link")
                }
                try {
                    Files.createDirectory(candidatePath)
                } catch (_: FileAlreadyExistsException) {
                    continue
                }
                val canonical = candidate.canonicalFile
                if (canonical.parentFile != handoffRoot) {
                    cleanupDirectoryQuietly(handoffRoot, canonical)
                    throw SecurityException("Staging directory escapes handoff root")
                }
                return canonical
            }
            throw IOException("Unable to allocate staging directory")
        }

        private fun sanitizeHandoffFileName(rawName: String): String {
            val sanitized = SafFileHelper.sanitizeFileName(
                raw = rawName,
                fallback = DEFAULT_EXT_HANDOFF_NAME
            )
            if (sanitized.isBlank() ||
                sanitized == "." ||
                sanitized == ".." ||
                sanitized.contains('/') ||
                sanitized.contains('\\') ||
                sanitized.any { it < ' ' }
            ) {
                return DEFAULT_EXT_HANDOFF_NAME
            }
            return sanitized
        }

        private fun copyFileBoundedNoFollow(
            sourceFile: File,
            stagedFile: File,
            maxBytes: Long,
            effectiveCopyLimit: Long
        ) {
            val sourcePath = sourceFile.toPath()
            if (Files.isSymbolicLink(sourcePath) ||
                !Files.isRegularFile(sourcePath, LinkOption.NOFOLLOW_LINKS)
            ) {
                throw SecurityException("Symbolic links cannot be shared")
            }
            val stagedPath = stagedFile.toPath()
            sourceFile.inputStream().use { input ->
                Files.newOutputStream(
                    stagedPath,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE
                ).use { output ->
                    val buffer = ByteArray(EXT_HANDOFF_BUFFER_BYTES)
                    var totalCopied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        val readLong = read.toLong()
                        if (readLong > maxBytes - totalCopied) {
                            throw IOException("File exceeds maximum size for sharing")
                        }
                        if (readLong > effectiveCopyLimit - totalCopied) {
                            throw IOException("Insufficient cache space to prepare file for sharing")
                        }
                        output.write(buffer, 0, read)
                        totalCopied += readLong
                    }
                    output.flush()
                }
            }
        }

        private fun markStagedFileReadOnly(file: File) {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
        }

        private fun resolveExistingHandoffRoot(cacheDir: File): File? {
            val cachePath = try {
                cacheDir.toPath()
            } catch (_: InvalidPathException) {
                return null
            }
            if (Files.isSymbolicLink(cachePath) ||
                !Files.exists(cachePath, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isDirectory(cachePath, LinkOption.NOFOLLOW_LINKS)
            ) {
                return null
            }
            val canonicalCache = try {
                cacheDir.canonicalFile
            } catch (_: IOException) {
                return null
            }
            val sharedDir = resolveExistingContainedChildDir(canonicalCache, SHARED_CACHE_DIR_NAME)
                ?: return null
            return resolveExistingContainedChildDir(sharedDir, EXT_HANDOFF_DIR_NAME)
        }

        private fun resolveExistingContainedChildDir(parentCanonical: File, childName: String): File? {
            val child = File(parentCanonical, childName)
            val childPath = child.toPath()
            if (Files.isSymbolicLink(childPath) ||
                !Files.exists(childPath, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isDirectory(childPath, LinkOption.NOFOLLOW_LINKS)
            ) {
                return null
            }
            val canonicalChild = try {
                child.canonicalFile
            } catch (_: IOException) {
                return null
            }
            return if (canonicalChild.parentFile == parentCanonical) canonicalChild else null
        }

        private fun sweepHandoffDirectory(
            rootCanonical: File,
            currentDir: File,
            maxAgeMillis: Long,
            nowMillis: Long,
            depth: Int = 0
        ): Int {
            val children = currentDir.listFiles() ?: return 0
            var deletedCount = 0
            for (child in children) {
                val childPath = child.toPath()
                if (Files.isSymbolicLink(childPath)) continue
                val canonicalChild = try {
                    child.canonicalFile
                } catch (_: IOException) {
                    continue
                }
                if (canonicalChild == rootCanonical ||
                    !WorkspaceFileOps.isSameOrChildCanonical(rootCanonical, canonicalChild)
                ) {
                    continue
                }
                if (Files.isDirectory(childPath, LinkOption.NOFOLLOW_LINKS)) {
                    val removedInside = if (depth < MAX_EXT_HANDOFF_SWEEP_DEPTH) {
                        sweepHandoffDirectory(
                            rootCanonical = rootCanonical,
                            currentDir = canonicalChild,
                            maxAgeMillis = maxAgeMillis,
                            nowMillis = nowMillis,
                            depth = depth + 1
                        )
                    } else {
                        0
                    }
                    deletedCount += removedInside
                    val remaining = canonicalChild.listFiles()
                    if (remaining != null &&
                        remaining.isEmpty() &&
                        (removedInside > 0 || isHandoffTimestampStale(canonicalChild.lastModified(), maxAgeMillis, nowMillis))
                    ) {
                        if (deleteEntryReadOnlySafe(canonicalChild)) {
                            deletedCount++
                        }
                    }
                } else if (Files.isRegularFile(childPath, LinkOption.NOFOLLOW_LINKS) &&
                    isHandoffTimestampStale(canonicalChild.lastModified(), maxAgeMillis, nowMillis)
                ) {
                    if (deleteEntryReadOnlySafe(canonicalChild)) {
                        deletedCount++
                    }
                }
            }
            return deletedCount
        }

        private fun isHandoffTimestampStale(
            lastModified: Long,
            maxAgeMillis: Long,
            nowMillis: Long
        ): Boolean {
            if (lastModified <= 0L || lastModified > nowMillis) return false
            return (nowMillis - lastModified) >= maxAgeMillis
        }

        private fun deleteEntryReadOnlySafe(target: File): Boolean = try {
            val targetPath = target.toPath()
            if (Files.isSymbolicLink(targetPath)) {
                false
            } else {
                target.setWritable(true, true)
                Files.deleteIfExists(targetPath)
            }
        } catch (_: IOException) {
            target.setWritable(true, true)
            target.delete()
        } catch (_: SecurityException) {
            false
        }

        private fun cleanupStagedEntryQuietly(cacheDir: File, stagedFile: File) {
            try {
                val handoffRoot = resolveExistingHandoffRoot(cacheDir) ?: return
                val slotDir = stagedFile.parentFile ?: return
                if (slotDir.canonicalFile.parentFile == handoffRoot) {
                    cleanupDirectoryQuietly(handoffRoot, slotDir)
                } else {
                    cleanupDirectoryQuietly(handoffRoot, stagedFile)
                }
            } catch (_: IOException) {
                // Best-effort cleanup of staged entry.
            } catch (_: SecurityException) {
                // Best-effort cleanup of staged entry.
            }
        }

        private fun cleanupDirectoryQuietly(rootCanonical: File, target: File, depth: Int = 0) {
            try {
                val targetPath = target.toPath()
                if (Files.isSymbolicLink(targetPath)) return
                val canonicalTarget = target.canonicalFile
                if (canonicalTarget == rootCanonical ||
                    !WorkspaceFileOps.isSameOrChildCanonical(rootCanonical, canonicalTarget)
                ) {
                    return
                }
                if (Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS) &&
                    depth < MAX_EXT_HANDOFF_SWEEP_DEPTH
                ) {
                    for (child in canonicalTarget.listFiles() ?: emptyArray()) {
                        cleanupDirectoryQuietly(rootCanonical, child, depth + 1)
                    }
                }
                deleteEntryReadOnlySafe(canonicalTarget)
            } catch (_: IOException) {
                // Best-effort cleanup of staging directory.
            } catch (_: SecurityException) {
                // Best-effort cleanup of staging directory.
            }
        }
    }
}

private data class PersistedGrantState(
    val canRead: Boolean,
    val canWrite: Boolean
)

private fun extensionOf(fileName: String): String {
    val dotIndex = fileName.lastIndexOf('.')
    return if (dotIndex > 0 && dotIndex < fileName.lastIndex) {
        fileName.substring(dotIndex + 1).lowercase(Locale.ROOT)
    } else {
        ""
    }
}

private fun normalizeExcerpt(raw: String, maxChars: Int): String {
    val normalized = buildString(raw.length.coerceAtMost(maxChars)) {
        var lastWasSpace = true
        for (ch in raw) {
            if (length >= maxChars) break
            val mapped = when {
                ch == '\r' || ch == '\n' || ch == '\t' -> ' '
                ch in '\u0000'..'\u001F' || ch == '\u007F' -> continue
                ch.isWhitespace() -> ' '
                else -> ch
            }
            if (mapped == ' ') {
                if (!lastWasSpace) {
                    append(' ')
                    lastWasSpace = true
                }
            } else {
                append(mapped)
                lastWasSpace = false
            }
        }
    }.trimEnd()
    if (normalized.isEmpty()) return ""
    return if (Character.isHighSurrogate(normalized.last())) {
        normalized.dropLast(1).trimEnd()
    } else {
        normalized
    }
}
