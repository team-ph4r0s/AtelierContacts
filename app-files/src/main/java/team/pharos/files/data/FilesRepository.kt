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
import java.io.IOException
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import team.pharos.common.SafFileHelper
import team.pharos.files.core.ArchiveEngine
import team.pharos.files.core.ArchiveEntryInfo
import team.pharos.files.core.ArchiveFormat
import team.pharos.files.core.ChecksumResult
import team.pharos.files.core.FileChecksumEngine
import team.pharos.files.core.FileEntry
import team.pharos.files.core.FileSortBy
import team.pharos.files.core.FileSortDir
import team.pharos.files.core.SafRootBookmark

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
 * Local sandbox workspace repository for PharosFiles.
 *
 * Every workspace operation resolves canonical paths and enforces strict
 * containment inside [workspaceRoot] so traversal segments and symlinks
 * cannot escape the app sandbox. No invasive broad-storage permission is used.
 */
class FilesRepository(
    context: Context,
    private val prefs: SharedPreferences = context.getSharedPreferences(
        PHAROS_FILES_PREFS_NAME,
        Context.MODE_PRIVATE
    )
) {
    private val appContext: Context = context.applicationContext

    val workspaceRoot: File = File(appContext.filesDir, WORKSPACE_DIR_NAME).apply {
        if (!exists() && !mkdirs()) {
            throw IOException("Cannot initialize workspace directory")
        }
        if (list().isNullOrEmpty()) {
            STARTER_FOLDERS.forEach { folderName ->
                File(this, folderName).mkdirs()
            }
        }
    }.canonicalFile

    val workspaceRootPath: String
        get() = workspaceRoot.canonicalPath

    fun resolveContained(path: String): File {
        val candidate = File(path).canonicalFile
        return ensureContained(candidate)
    }

    fun listDirectory(
        dirPath: String,
        showHidden: Boolean = false,
        sortBy: FileSortBy = FileSortBy.NAME,
        sortDir: FileSortDir = FileSortDir.ASC
    ): List<FileEntry> {
        val directory = resolveContained(dirPath)
        if (!directory.exists() || !directory.isDirectory) {
            throw IOException("Directory does not exist")
        }
        val children = directory.listFiles() ?: emptyArray()
        val entries = children
            .asSequence()
            .filter { child -> isFileContained(child) }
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

        val startDir = resolveContained(startDirPath)
        if (!startDir.exists() || !startDir.isDirectory) return emptyList()

        val results = mutableListOf<FileEntry>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(startDir to 0)

        while (stack.isNotEmpty() && results.size < maxResults) {
            val (dir, depth) = stack.removeFirst()
            if (depth > MAX_SEARCH_DEPTH) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (!isFileContained(child)) continue
                if (!showHidden && child.name.startsWith('.')) continue
                if (child.name.lowercase(Locale.ROOT).contains(normalized)) {
                    results.add(toFileEntry(child))
                    if (results.size >= maxResults) break
                }
                if (child.isDirectory && depth < MAX_SEARCH_DEPTH) {
                    stack.addLast(child.canonicalFile to (depth + 1))
                }
            }
        }
        return sortEntries(results, FileSortBy.NAME, FileSortDir.ASC)
    }

    fun listVaultFiles(showHidden: Boolean = false): List<FileEntry> {
        val results = mutableListOf<FileEntry>()
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.addLast(workspaceRoot to 0)

        while (stack.isNotEmpty() && results.size < DEFAULT_MAX_SEARCH_RESULTS) {
            val (dir, depth) = stack.removeFirst()
            if (depth > MAX_SEARCH_DEPTH) continue
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (!isFileContained(child)) continue
                if (!showHidden && child.name.startsWith('.')) continue
                if (child.isDirectory) {
                    if (depth < MAX_SEARCH_DEPTH) {
                        stack.addLast(child.canonicalFile to (depth + 1))
                    }
                } else if (child.name.lowercase(Locale.ROOT).endsWith(EXT_PHVAULT)) {
                    results.add(toFileEntry(child))
                }
            }
        }
        return sortEntries(results, FileSortBy.MODIFIED, FileSortDir.DESC)
    }

    fun createFolder(parentDirPath: String, folderName: String): FileEntry {
        val parentDir = resolveContained(parentDirPath)
        if (!parentDir.isDirectory) {
            throw IOException("Parent path is not a directory")
        }
        val safeName = validateEntryName(folderName)
        val target = ensureContained(File(parentDir, safeName))
        if (target.exists()) {
            throw IOException("Folder already exists")
        }
        if (!target.mkdir()) {
            throw IOException("Unable to create folder")
        }
        return toFileEntry(target)
    }

    fun renameEntry(path: String, newName: String): FileEntry {
        val source = resolveContained(path)
        if (source == workspaceRoot) {
            throw SecurityException("Cannot rename workspace root")
        }
        if (!source.exists()) {
            throw IOException("Entry does not exist")
        }
        val parentDir = ensureContained(source.parentFile ?: workspaceRoot)
        val safeName = validateEntryName(newName)
        val target = ensureContained(File(parentDir, safeName))
        if (target == source) {
            return toFileEntry(source)
        }
        if (target.exists()) {
            throw IOException("Destination already exists")
        }
        if (!source.renameTo(target)) {
            throw IOException("Unable to rename entry")
        }
        return toFileEntry(target)
    }

    fun copyEntries(sourcePaths: List<String>, targetDirPath: String): List<FileEntry> {
        val targetDir = resolveContained(targetDirPath)
        if (!targetDir.isDirectory) {
            throw IOException("Target path is not a directory")
        }
        val copied = mutableListOf<FileEntry>()
        for (sourcePath in sourcePaths) {
            val source = resolveContained(sourcePath)
            if (source == workspaceRoot || !source.exists()) {
                throw IOException("Invalid source entry")
            }
            if (source.isDirectory && isSameOrDescendant(targetDir, source)) {
                throw IOException("Cannot copy folder into itself")
            }
            val destination = ensureContained(uniqueDestination(targetDir, source.name))
            copyRecursivelyContained(source, destination)
            copied.add(toFileEntry(destination))
        }
        return copied
    }

    fun moveEntries(sourcePaths: List<String>, targetDirPath: String): List<FileEntry> {
        val targetDir = resolveContained(targetDirPath)
        if (!targetDir.isDirectory) {
            throw IOException("Target path is not a directory")
        }
        val moved = mutableListOf<FileEntry>()
        for (sourcePath in sourcePaths) {
            val source = resolveContained(sourcePath)
            if (source == workspaceRoot || !source.exists()) {
                throw IOException("Invalid source entry")
            }
            if (source.parentFile?.canonicalFile == targetDir) {
                moved.add(toFileEntry(source))
                continue
            }
            if (source.isDirectory && isSameOrDescendant(targetDir, source)) {
                throw IOException("Cannot move folder into itself")
            }
            val destination = ensureContained(uniqueDestination(targetDir, source.name))
            if (!source.renameTo(destination)) {
                copyRecursivelyContained(source, destination)
                if (!deleteRecursivelyContained(source)) {
                    throw IOException("Moved copy created, but source could not be removed")
                }
            }
            moved.add(toFileEntry(destination))
        }
        return moved
    }

    fun deleteEntries(paths: List<String>): Int {
        var deletedCount = 0
        for (path in paths) {
            val target = resolveContained(path)
            if (target == workspaceRoot) {
                throw SecurityException("Cannot delete workspace root")
            }
            if (!target.exists()) continue
            if (deleteRecursivelyContained(target)) {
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
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open selected file")
        var succeeded = false
        try {
            input.use { stream ->
                destination.outputStream().use { output ->
                    SafFileHelper.copyWithLimit(stream, output, maxBytes)
                }
            }
            succeeded = true
            return toFileEntry(destination)
        } finally {
            if (!succeeded && destination.exists()) {
                destination.delete()
            }
        }
    }

    fun createArchive(
        sourcePaths: List<String>,
        targetDirPath: String,
        archiveName: String,
        format: ArchiveFormat,
        passphrase: CharArray? = null
    ): FileEntry {
        var localSecret: CharArray? = null
        var outputFile: File? = null
        var succeeded = false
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
            outputFile = destination

            when (format) {
                ArchiveFormat.ZIP -> ArchiveEngine.createZip(sources, destination)
                ArchiveFormat.TAR -> ArchiveEngine.createTar(sources, destination)
                ArchiveFormat.PHVAULT -> {
                    val secret = localSecret
                        ?: throw IllegalArgumentException("Passphrase is required for .phvault archives")
                    ArchiveEngine.createPhVault(sources, destination, secret)
                }
            }
            succeeded = true
            return toFileEntry(destination)
        } finally {
            localSecret?.fill('\u0000')
            passphrase?.fill('\u0000')
            if (!succeeded && outputFile != null && outputFile.exists()) {
                outputFile.delete()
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
            if (!destDir.exists() && !destDir.mkdirs()) {
                throw IOException("Unable to create extraction directory")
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
    ): List<ArchiveEntryInfo> {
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
                ArchiveFormat.ZIP -> ArchiveEngine.listZip(archiveFile)
                ArchiveFormat.TAR -> ArchiveEngine.listTar(archiveFile)
                ArchiveFormat.PHVAULT -> {
                    val secret = localSecret
                        ?: throw IllegalArgumentException("Passphrase is required for .phvault archives")
                    ArchiveEngine.listPhVault(archiveFile, secret)
                }
            }
        } finally {
            localSecret?.fill('\u0000')
            passphrase?.fill('\u0000')
        }
    }

    fun computeChecksums(path: String): ChecksumResult {
        val file = resolveContained(path)
        if (!file.exists() || !file.isFile) {
            throw IOException("Target is not a readable file")
        }
        return FileChecksumEngine.computeChecksums(file)
    }

    fun getShareableUri(path: String): Uri {
        val file = resolveContained(path)
        if (!file.exists() || !file.isFile) {
            throw IOException("Only existing files can be shared")
        }
        val authority = "${appContext.packageName}.fileprovider"
        return FileProvider.getUriForFile(appContext, authority, file)
    }

    fun getSafRoots(): List<SafRootBookmark> {
        val raw = prefs.getString(KEY_SAF_ROOTS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val uri = obj.optString(JSON_URI).trim()
                    val name = obj.optString(JSON_DISPLAY_NAME).trim()
                    if (uri.isNotEmpty()) {
                        add(SafRootBookmark(uriString = uri, displayName = name.ifEmpty { uri }))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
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
                // Provider may not grant persistable permission; bookmark is still kept locally.
            } catch (_: IllegalArgumentException) {
                // Ignored for non-SAF URIs.
            }
        } catch (_: IllegalArgumentException) {
            // Ignored for non-SAF URIs.
        }

        val resolvedName = displayName?.trim()?.takeIf { it.isNotEmpty() }
            ?: queryDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: DEFAULT_SAF_NAME
        val bookmark = SafRootBookmark(uriString = uri.toString(), displayName = resolvedName)
        val updated = getSafRoots()
            .filterNot { it.uriString == bookmark.uriString } + bookmark
        persistSafRoots(updated)
        return bookmark
    }

    fun removeSafRoot(uriString: String): Boolean {
        val current = getSafRoots()
        val updated = current.filterNot { it.uriString == uriString }
        if (updated.size == current.size) return false
        persistSafRoots(updated)
        try {
            val uri = Uri.parse(uriString)
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            appContext.contentResolver.releasePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // Permission may already be revoked.
        } catch (_: IllegalArgumentException) {
            // Ignored.
        }
        return true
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

    private fun persistSafRoots(roots: List<SafRootBookmark>) {
        val array = JSONArray()
        for (root in roots) {
            val obj = JSONObject()
                .put(JSON_URI, root.uriString)
                .put(JSON_DISPLAY_NAME, root.displayName)
            array.put(obj)
        }
        prefs.edit { putString(KEY_SAF_ROOTS, array.toString()) }
    }

    private fun ensureContained(file: File): File {
        val canonicalRoot = workspaceRoot.canonicalFile
        val canonicalTarget = file.canonicalFile
        val rootPath = canonicalRoot.path
        val targetPath = canonicalTarget.path
        val contained = targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)
        if (!contained) {
            throw SecurityException("Path escapes workspace root")
        }
        return canonicalTarget
    }

    private fun isFileContained(file: File): Boolean = try {
        ensureContained(file)
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IOException) {
        false
    }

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

    private fun copyRecursivelyContained(source: File, destination: File) {
        if (source.isDirectory) {
            if (!destination.exists() && !destination.mkdirs()) {
                throw IOException("Unable to create destination directory")
            }
            val children = source.listFiles() ?: emptyArray()
            for (child in children) {
                if (!isFileContained(child)) continue
                val childDest = ensureContained(File(destination, child.name))
                copyRecursivelyContained(child, childDest)
            }
        } else {
            source.inputStream().use { input ->
                destination.outputStream().use { output ->
                    SafFileHelper.copyWithLimit(input, output, DEFAULT_MAX_IMPORT_BYTES)
                }
            }
        }
    }

    private fun deleteRecursivelyContained(target: File): Boolean {
        val safeTarget = ensureContained(target)
        if (safeTarget.isDirectory) {
            val children = safeTarget.listFiles() ?: emptyArray()
            for (child in children) {
                if (isFileContained(child)) {
                    deleteRecursivelyContained(child)
                }
            }
        }
        return safeTarget.delete()
    }

    private fun queryDisplayName(uri: Uri): String? = try {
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
    } catch (_: Exception) {
        null
    }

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
        return FileEntry(
            path = file.canonicalPath,
            name = file.name,
            isDirectory = isDir,
            sizeBytes = if (isDir) 0L else file.length(),
            lastModifiedMillis = file.lastModified(),
            mimeType = if (isDir) MIME_DIRECTORY else guessMimeType(file.name),
            childCount = childrenCount,
            isHidden = file.name.startsWith('.')
        )
    }

    private fun guessMimeType(fileName: String): String {
        val lower = fileName.lowercase(Locale.ROOT)
        if (lower.endsWith(EXT_PHVAULT)) return MIME_PHVAULT
        if (lower.endsWith(EXT_TAR)) return MIME_TAR
        if (lower.endsWith(EXT_ZIP)) return MIME_ZIP
        val ext = extensionOf(fileName)
        if (ext.isEmpty()) return MIME_OCTET_STREAM
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: MIME_OCTET_STREAM
    }

    companion object {
        const val WORKSPACE_DIR_NAME = "workspace"
        const val DEFAULT_MAX_SEARCH_RESULTS = 200
        const val DEFAULT_MAX_IMPORT_BYTES = 128L * 1024L * 1024L

        private const val MAX_SEARCH_DEPTH = 12
        private const val MAX_COLLISION_ATTEMPTS = 999
        private const val KEY_SAF_ROOTS = "pref_saf_roots"
        private const val JSON_URI = "uri"
        private const val JSON_DISPLAY_NAME = "displayName"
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
    }
}

private fun extensionOf(fileName: String): String {
    val dotIndex = fileName.lastIndexOf('.')
    return if (dotIndex > 0 && dotIndex < fileName.lastIndex) {
        fileName.substring(dotIndex + 1).lowercase(Locale.ROOT)
    } else {
        ""
    }
}
