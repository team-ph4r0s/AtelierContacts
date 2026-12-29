package team.pharos.files.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID

/**
 * Metadata for an item stored in the local recoverable Trash bin.
 */
data class TrashEntry(
    val id: String,
    val originalPath: String,
    val originalName: String,
    val trashedAtMillis: Long,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val expiresAtMillis: Long,
    val rootPath: String
)

/**
 * Thread-safe, pure-JVM local recoverable Trash manager with strict canonical
 * containment, symbolic-link rejection, and atomic UTF-8 manifest persistence.
 */
class FilesTrashManager private constructor(
    private val trashBaseDir: File,
    private val retentionMillis: Long,
    private val usableSpaceProvider: (File) -> Long,
    private val directMoveAttempt: (File, File) -> Boolean
) {
    constructor(
        trashBaseDir: File,
        retentionMillis: Long = DEFAULT_RETENTION_MILLIS
    ) : this(
        trashBaseDir = trashBaseDir,
        retentionMillis = retentionMillis,
        usableSpaceProvider = { dir -> dir.usableSpace },
        directMoveAttempt = { source, dest -> WorkspaceFileOps.moveNoReplace(source, dest) }
    )

    init {
        require(retentionMillis >= 0L) { "Retention duration must not be negative" }
    }

    private val lock = Any()

    fun moveToTrash(
        source: File,
        allowedRoots: Collection<File>,
        nowMillis: Long = System.currentTimeMillis()
    ): TrashEntry = synchronized(lock) {
        val canonicalRoots = WorkspaceFileOps.canonicalizeRoots(allowedRoots)
        val (owningRoot, canonicalSource) = WorkspaceFileOps.resolveContainedPair(canonicalRoots, source)
        if (WorkspaceFileOps.isProtectedRoot(canonicalSource, canonicalRoots)) {
            throw SecurityException("Cannot move storage root to trash")
        }
        if (!pathExistsNoFollow(canonicalSource)) {
            throw IOException("Source does not exist")
        }
        if (WorkspaceFileOps.isSymbolicLink(canonicalSource)) {
            throw SecurityException("Symbolic links cannot be moved to trash")
        }

        val dirs = ensureTrashLayout(createIfMissing = true)
            ?: throw IOException("Unable to initialize trash storage")
        if (overlapsDirectory(canonicalSource, dirs.baseDir)) {
            throw SecurityException("Cannot move trash directory into trash")
        }

        val isDirectory = canonicalSource.isDirectory
        val sizeMeasurement = measureSourceSizeNoSymlinks(owningRoot, canonicalSource)
        val sizeBytes = sizeMeasurement.totalBytes

        val existingEntries = readManifestEntries(dirs)
        val id = allocateUniqueId(dirs.payloadDir, existingEntries)
        val payloadTarget = resolvePayloadFile(dirs, id)

        moveIntoTrashPayload(
            canonicalRoots = canonicalRoots,
            owningRoot = owningRoot,
            canonicalSource = canonicalSource,
            dirs = dirs,
            payloadTarget = payloadTarget,
            sizeMeasurement = sizeMeasurement
        )

        val entry = TrashEntry(
            id = id,
            originalPath = canonicalSource.path,
            originalName = canonicalSource.name,
            trashedAtMillis = nowMillis,
            sizeBytes = sizeBytes,
            isDirectory = isDirectory,
            expiresAtMillis = addRetentionSafe(nowMillis, retentionMillis),
            rootPath = owningRoot.path
        )

        try {
            writeManifestEntries(dirs, existingEntries + entry)
        } catch (e: IOException) {
            rollbackTrashedPayload(payloadTarget, canonicalSource)
            throw e
        }
        entry
    }

    fun listTrash(
        @Suppress("UNUSED_PARAMETER") nowMillis: Long = System.currentTimeMillis()
    ): List<TrashEntry> = synchronized(lock) {
        val dirs = ensureTrashLayout(createIfMissing = false) ?: return@synchronized emptyList()
        val entries = readManifestEntries(dirs)
        if (entries.isEmpty()) return@synchronized emptyList()

        entries
            .asSequence()
            .filter { isValidTrashId(it.id) }
            .filter { entry ->
                val payload = File(dirs.payloadDir, entry.id)
                !WorkspaceFileOps.isSymbolicLink(payload) &&
                    pathExistsNoFollow(payload) &&
                    isDirectChildCanonical(dirs.payloadDir, payload)
            }
            .sortedWith(
                compareByDescending<TrashEntry> { it.trashedAtMillis }
                    .thenBy { it.originalName.lowercase(Locale.ROOT) }
                    .thenBy { it.id }
            )
            .toList()
    }

    fun restoreFromTrash(
        id: String,
        allowedRoots: Collection<File>,
        fallbackRestoreDir: File
    ): File {
        validateTrashId(id)
        val canonicalRoots = WorkspaceFileOps.canonicalizeRoots(allowedRoots)
        if (canonicalRoots.isEmpty()) {
            throw SecurityException("No allowed storage roots registered")
        }
        validateRawPathInput(fallbackRestoreDir.path)
        if (WorkspaceFileOps.isSymbolicLink(fallbackRestoreDir)) {
            throw SecurityException("Fallback restore directory cannot be a symbolic link")
        }

        return synchronized(lock) {
            val dirs = ensureTrashLayout(createIfMissing = false)
                ?: throw IOException("Trash entry not found")
            val entries = readManifestEntries(dirs)
            val entry = entries.firstOrNull { it.id == id }
                ?: throw IOException("Trash entry not found")
            val safeName = validateEntryName(entry.originalName)
            val payload = resolvePayloadFile(dirs, id)
            if (!pathExistsNoFollow(payload)) {
                throw IOException("Trash payload is missing")
            }
            if (payload.isDirectory) {
                measureSourceSizeNoSymlinks(dirs.payloadDir, payload)
            }

            val destinationDir = tryResolveOriginalParent(entry.originalPath, canonicalRoots, dirs.baseDir)
                ?: resolveFallbackDir(fallbackRestoreDir, canonicalRoots, dirs.baseDir)
            val destination = uniqueDestination(destinationDir, safeName, payload.isDirectory)
            if (WorkspaceFileOps.isSymbolicLink(destination) ||
                !isDirectChildCanonical(destinationDir, destination)
            ) {
                throw SecurityException("Restore destination escapes target directory")
            }

            moveFromTrashPayload(dirs, payload, destinationDir, destination)
            writeManifestEntries(dirs, entries.filterNot { it.id == id })
            destination.canonicalFile
        }
    }

    fun deletePermanently(id: String): Boolean {
        validateTrashId(id)
        return synchronized(lock) {
            val dirs = ensureTrashLayout(createIfMissing = false) ?: return@synchronized false
            val entries = readManifestEntries(dirs)
            val hasMetadata = entries.any { it.id == id }
            val payload = resolvePayloadFile(dirs, id)
            val hasPayload = pathExistsNoFollow(payload)
            if (!hasMetadata && !hasPayload) return@synchronized false
            if (hasPayload && !deletePayloadEntrySafely(dirs.payloadDir, payload)) {
                throw IOException("Unable to permanently delete trash entry")
            }
            if (hasMetadata) {
                writeManifestEntries(dirs, entries.filterNot { it.id == id })
            }
            true
        }
    }

    fun emptyTrash(): Int = synchronized(lock) {
        val dirs = ensureTrashLayout(createIfMissing = false) ?: return@synchronized 0
        val entries = readManifestEntries(dirs)
        var deletedCount = 0
        val remaining = mutableListOf<TrashEntry>()
        val trackedIds = HashSet<String>(entries.size)

        for (entry in entries) {
            if (!isValidTrashId(entry.id)) continue
            trackedIds.add(entry.id)
            val payload = resolvePayloadFile(dirs, entry.id)
            if (!pathExistsNoFollow(payload)) continue
            if (deletePayloadEntrySafely(dirs.payloadDir, payload)) {
                deletedCount++
            } else {
                remaining.add(entry)
            }
        }

        if (remaining.isEmpty() && dirs.payloadDir.exists() && dirs.payloadDir.isDirectory) {
            for (child in dirs.payloadDir.listFiles() ?: emptyArray()) {
                if (child.name in trackedIds) continue
                if (WorkspaceFileOps.isSymbolicLink(child)) {
                    throw SecurityException("Symbolic links are not allowed in trash")
                }
                deletePayloadEntrySafely(dirs.payloadDir, child)
            }
        }

        if (entries.isNotEmpty() || dirs.manifestFile.exists()) {
            writeManifestEntries(dirs, remaining)
        }
        deletedCount
    }

    fun purgeExpired(nowMillis: Long = System.currentTimeMillis()): Int = synchronized(lock) {
        val dirs = ensureTrashLayout(createIfMissing = false) ?: return@synchronized 0
        val entries = readManifestEntries(dirs)
        if (entries.isEmpty()) return@synchronized 0

        val kept = ArrayList<TrashEntry>(entries.size)
        var purgedCount = 0
        var manifestChanged = false

        for (entry in entries) {
            if (!isValidTrashId(entry.id)) {
                manifestChanged = true
                continue
            }
            if (entry.expiresAtMillis > nowMillis) {
                kept.add(entry)
                continue
            }
            val payload = resolvePayloadFile(dirs, entry.id)
            if (!pathExistsNoFollow(payload)) {
                manifestChanged = true
                continue
            }
            if (deletePayloadEntrySafely(dirs.payloadDir, payload)) {
                purgedCount++
                manifestChanged = true
            } else {
                kept.add(entry)
            }
        }

        if (manifestChanged) {
            writeManifestEntries(dirs, kept)
        }
        purgedCount
    }

    private fun ensureTrashLayout(createIfMissing: Boolean): TrashDirs? {
        validateRawPathInput(trashBaseDir.path)
        if (WorkspaceFileOps.isSymbolicLink(trashBaseDir)) {
            throw SecurityException("Trash directory cannot be a symbolic link")
        }
        if (!pathExistsNoFollow(trashBaseDir)) {
            if (!createIfMissing) return null
            if (!trashBaseDir.mkdirs() && !trashBaseDir.isDirectory) {
                throw IOException("Unable to create trash directory")
            }
        }
        if (WorkspaceFileOps.isSymbolicLink(trashBaseDir) || !trashBaseDir.isDirectory) {
            throw SecurityException("Trash directory is invalid")
        }

        val canonicalBase = trashBaseDir.canonicalFile
        val payloadDir = File(canonicalBase, TRASH_PAYLOAD_DIR)
        if (WorkspaceFileOps.isSymbolicLink(payloadDir)) {
            throw SecurityException("Trash payload directory cannot be a symbolic link")
        }
        if (!pathExistsNoFollow(payloadDir)) {
            if (createIfMissing && !payloadDir.mkdirs() && !payloadDir.isDirectory) {
                throw IOException("Unable to create trash payload directory")
            }
        } else if (!payloadDir.isDirectory) {
            throw IOException("Trash payload path is not a directory")
        }
        val canonicalPayload = payloadDir.canonicalFile
        if (!isDirectChildCanonical(canonicalBase, canonicalPayload)) {
            throw SecurityException("Trash payload directory escapes trash root")
        }

        val manifestFile = File(canonicalBase, TRASH_META_FILE)
        if (WorkspaceFileOps.isSymbolicLink(manifestFile)) {
            throw SecurityException("Trash manifest cannot be a symbolic link")
        }
        if (pathExistsNoFollow(manifestFile) && manifestFile.isDirectory) {
            throw IOException("Trash manifest path is a directory")
        }
        return TrashDirs(canonicalBase, canonicalPayload, manifestFile)
    }

    private fun resolvePayloadFile(dirs: TrashDirs, id: String): File {
        validateTrashId(id)
        val candidate = File(dirs.payloadDir, id)
        if (WorkspaceFileOps.isSymbolicLink(candidate)) {
            throw SecurityException("Symbolic links are not allowed in trash")
        }
        if (WorkspaceFileOps.hasSymlinkSegmentInsideRoot(dirs.payloadDir, candidate) ||
            !isDirectChildCanonical(dirs.payloadDir, candidate)
        ) {
            throw SecurityException("Trash payload escapes payload directory")
        }
        return candidate.canonicalFile
    }

    private fun allocateUniqueId(payloadDir: File, existingEntries: List<TrashEntry>): String {
        val usedIds = existingEntries.mapTo(HashSet(existingEntries.size)) { it.id }
        repeat(MAX_ID_ATTEMPTS) {
            val candidate = UUID.randomUUID().toString()
            if (candidate !in usedIds && !pathExistsNoFollow(File(payloadDir, candidate))) {
                return candidate
            }
        }
        throw IOException("Unable to allocate unique trash identifier")
    }

    private fun moveIntoTrashPayload(
        canonicalRoots: List<File>,
        owningRoot: File,
        canonicalSource: File,
        dirs: TrashDirs,
        payloadTarget: File,
        sizeMeasurement: SourceSizeMeasurement
    ) {
        if (directMoveAttempt(canonicalSource, payloadTarget)) return
        if (sizeMeasurement.truncated) {
            throw IOException("Item is too large to move to trash across storage volumes")
        }
        ensureCrossVolumeTrashSpace(
            trashDir = dirs.payloadDir,
            requiredBytes = sizeMeasurement.totalBytes,
            usableSpaceProvider = usableSpaceProvider
        )
        val staging = createStagingTarget(dirs.payloadDir)
        var finalized = false
        var sourceRemoved = false
        try {
            stageCopyEntry(owningRoot, dirs.payloadDir, canonicalSource, staging)
            if (!WorkspaceFileOps.moveNoReplace(staging, payloadTarget)) {
                throw IOException("Unable to finalize trash payload")
            }
            finalized = true
            if (!WorkspaceFileOps.deleteRecursivelyContained(canonicalRoots, canonicalSource)) {
                throw IOException("Unable to remove source after copying to trash")
            }
            sourceRemoved = true
        } finally {
            if (!finalized && pathExistsNoFollow(staging)) {
                cleanupQuietly(dirs.payloadDir, staging)
            } else if (finalized && !sourceRemoved && pathExistsNoFollow(payloadTarget)) {
                cleanupQuietly(dirs.payloadDir, payloadTarget)
            }
        }
    }

    private fun moveFromTrashPayload(
        dirs: TrashDirs,
        payload: File,
        destinationDir: File,
        destination: File
    ) {
        if (WorkspaceFileOps.moveNoReplace(payload, destination)) return
        val staging = createStagingTarget(destinationDir)
        var finalized = false
        try {
            stageCopyEntry(dirs.payloadDir, destinationDir, payload, staging)
            if (!WorkspaceFileOps.moveNoReplace(staging, destination)) {
                throw IOException("Unable to finalize restored entry")
            }
            finalized = true
            if (!deletePayloadEntrySafely(dirs.payloadDir, payload)) {
                throw IOException("Restored copy created, but trash payload could not be removed")
            }
        } finally {
            if (!finalized && pathExistsNoFollow(staging)) {
                cleanupQuietly(destinationDir, staging)
            }
        }
    }

    private fun createStagingTarget(parentCanonical: File): File {
        val staging = File(parentCanonical, "$TRASH_STAGING_PREFIX${UUID.randomUUID()}")
        if (WorkspaceFileOps.isSymbolicLink(staging) || !isDirectChildCanonical(parentCanonical, staging)) {
            throw SecurityException("Invalid staging path")
        }
        return staging
    }

    private fun stageCopyEntry(sourceRoot: File, destRoot: File, source: File, staging: File) {
        if (source.isDirectory) {
            if (!staging.mkdir()) {
                throw IOException("Unable to create staging directory")
            }
            copyDirectoryVerified(sourceRoot, destRoot, source, staging)
        } else {
            WorkspaceFileOps.copyFileVerified(source, staging)
        }
    }

    private fun rollbackTrashedPayload(payloadTarget: File, originalSource: File) {
        try {
            if (pathExistsNoFollow(payloadTarget) && !pathExistsNoFollow(originalSource)) {
                WorkspaceFileOps.moveNoReplace(payloadTarget, originalSource)
            }
        } catch (_: IOException) {
            // Preserve payload in trash directory if rollback move fails.
        } catch (_: SecurityException) {
            // Preserve payload in trash directory if rollback validation fails.
        }
    }

    private fun tryResolveOriginalParent(
        originalPath: String,
        canonicalRoots: List<File>,
        trashBaseCanonical: File
    ): File? {
        if (originalPath.isBlank() ||
            originalPath.indexOf('\u0000') >= 0 ||
            WorkspaceFileOps.hasParentTraversalSegment(originalPath)
        ) {
            return null
        }
        val rawParent = File(originalPath).parentFile ?: return null
        val (owningRoot, canonicalParent) = try {
            WorkspaceFileOps.resolveContainedPair(canonicalRoots, rawParent)
        } catch (_: SecurityException) {
            return null
        } catch (_: IOException) {
            return null
        }
        if (overlapsDirectory(canonicalParent, trashBaseCanonical) ||
            !owningRoot.exists() ||
            !owningRoot.isDirectory ||
            WorkspaceFileOps.isSymbolicLink(owningRoot)
        ) {
            return null
        }
        if (pathExistsNoFollow(canonicalParent)) {
            return if (!WorkspaceFileOps.isSymbolicLink(canonicalParent) &&
                canonicalParent.isDirectory &&
                isDirectoryWritable(canonicalParent)
            ) {
                canonicalParent
            } else {
                null
            }
        }
        if (!canSafelyCreateDirectoryUnderRoot(owningRoot, canonicalParent)) return null
        if (!canonicalParent.mkdirs() && !canonicalParent.isDirectory) return null
        if (WorkspaceFileOps.isSymbolicLink(canonicalParent) ||
            WorkspaceFileOps.hasSymlinkSegmentInsideRoot(owningRoot, canonicalParent) ||
            !canonicalParent.isDirectory
        ) {
            return null
        }
        return if (isDirectoryWritable(canonicalParent)) canonicalParent else null
    }

    private fun resolveFallbackDir(
        fallbackRestoreDir: File,
        canonicalRoots: List<File>,
        trashBaseCanonical: File
    ): File {
        validateRawPathInput(fallbackRestoreDir.path)
        if (WorkspaceFileOps.isSymbolicLink(fallbackRestoreDir)) {
            throw SecurityException("Fallback restore directory cannot be a symbolic link")
        }
        val normalized = try {
            fallbackRestoreDir.toPath().toAbsolutePath().normalize()
        } catch (_: InvalidPathException) {
            throw SecurityException("Invalid fallback restore directory")
        }
        for (root in canonicalRoots) {
            if (normalized.startsWith(root.toPath()) &&
                WorkspaceFileOps.hasSymlinkSegmentInsideRoot(root, fallbackRestoreDir)
            ) {
                throw SecurityException("Fallback restore directory contains a symbolic link")
            }
        }
        val canonicalFallback = fallbackRestoreDir.canonicalFile
        if (overlapsDirectory(canonicalFallback, trashBaseCanonical)) {
            throw SecurityException("Fallback restore directory cannot overlap trash directory")
        }
        if (!pathExistsNoFollow(canonicalFallback) &&
            !canonicalFallback.mkdirs() &&
            !canonicalFallback.isDirectory
        ) {
            throw IOException("Unable to create fallback restore directory")
        }
        if (WorkspaceFileOps.isSymbolicLink(canonicalFallback) || !canonicalFallback.isDirectory) {
            throw IOException("Fallback restore path is not a directory")
        }
        if (!isDirectoryWritable(canonicalFallback)) {
            throw IOException("Fallback restore directory is not writable")
        }
        return canonicalFallback
    }

    private fun canSafelyCreateDirectoryUnderRoot(owningRoot: File, targetDir: File): Boolean {
        var cursor: File? = targetDir
        while (cursor != null && cursor != owningRoot) {
            if (pathExistsNoFollow(cursor)) {
                return !WorkspaceFileOps.isSymbolicLink(cursor) &&
                    cursor.isDirectory &&
                    isDirectoryWritable(cursor)
            }
            cursor = cursor.parentFile
        }
        return owningRoot.exists() &&
            owningRoot.isDirectory &&
            !WorkspaceFileOps.isSymbolicLink(owningRoot) &&
            isDirectoryWritable(owningRoot)
    }

    private fun copyDirectoryVerified(
        sourceRoot: File,
        destRoot: File,
        sourceDir: File,
        destDir: File,
        visitedDirs: MutableSet<String> = HashSet()
    ) {
        val canonicalSource = WorkspaceFileOps.ensureContained(sourceRoot, sourceDir)
        val canonicalDest = WorkspaceFileOps.ensureContained(destRoot, destDir)
        if (!visitedDirs.add(canonicalSource.path)) return
        for (child in canonicalSource.listFiles() ?: emptyArray()) {
            if (WorkspaceFileOps.isSymbolicLink(child)) {
                throw SecurityException("Symbolic links cannot be copied")
            }
            val safeChild = WorkspaceFileOps.ensureContained(sourceRoot, child)
            val childDest = WorkspaceFileOps.ensureContained(destRoot, File(canonicalDest, safeChild.name))
            if (safeChild.isDirectory) {
                if (!childDest.exists() && !childDest.mkdir()) {
                    throw IOException("Unable to create destination directory")
                }
                copyDirectoryVerified(sourceRoot, destRoot, safeChild, childDest, visitedDirs)
            } else {
                WorkspaceFileOps.copyFileVerified(safeChild, childDest)
            }
        }
    }

    private fun deletePayloadEntrySafely(
        canonicalPayloadDir: File,
        target: File,
        visitedDirs: MutableSet<String> = HashSet()
    ): Boolean {
        if (WorkspaceFileOps.isSymbolicLink(target)) {
            throw SecurityException("Symbolic links are not allowed in trash")
        }
        val canonicalTarget = target.canonicalFile
        if (canonicalTarget == canonicalPayloadDir ||
            !WorkspaceFileOps.isSameOrChildCanonical(canonicalPayloadDir, canonicalTarget)
        ) {
            throw SecurityException("Target escapes trash payload directory")
        }
        if (WorkspaceFileOps.hasSymlinkSegmentInsideRoot(canonicalPayloadDir, target)) {
            throw SecurityException("Symbolic links are not allowed in trash")
        }
        if (!pathExistsNoFollow(canonicalTarget)) return true
        if (canonicalTarget.isDirectory) {
            if (!visitedDirs.add(canonicalTarget.path)) return false
            for (child in canonicalTarget.listFiles() ?: emptyArray()) {
                if (WorkspaceFileOps.isSymbolicLink(child)) {
                    throw SecurityException("Symbolic links are not allowed in trash")
                }
                deletePayloadEntrySafely(canonicalPayloadDir, child, visitedDirs)
            }
        }
        return try {
            Files.deleteIfExists(canonicalTarget.toPath())
            !pathExistsNoFollow(canonicalTarget)
        } catch (_: IOException) {
            canonicalTarget.delete() && !pathExistsNoFollow(canonicalTarget)
        }
    }

    private fun cleanupQuietly(rootDir: File, target: File) {
        try {
            deletePayloadEntrySafely(rootDir, target)
        } catch (_: IOException) {
            // Best-effort cleanup of failed staging artifact.
        } catch (_: SecurityException) {
            // Best-effort cleanup of failed staging artifact.
        }
    }

    private fun readManifestEntries(dirs: TrashDirs): List<TrashEntry> {
        if (!pathExistsNoFollow(dirs.manifestFile)) return emptyList()
        if (WorkspaceFileOps.isSymbolicLink(dirs.manifestFile)) {
            throw SecurityException("Trash manifest cannot be a symbolic link")
        }
        val raw = try {
            dirs.manifestFile.readText(Charsets.UTF_8)
        } catch (_: IOException) {
            return emptyList()
        }
        if (raw.isEmpty()) return emptyList()
        val deduped = LinkedHashMap<String, TrashEntry>()
        for (rawLine in raw.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.isEmpty() || line == MANIFEST_HEADER) continue
            val entry = decodeEntry(line) ?: continue
            deduped[entry.id] = entry
        }
        return deduped.values.toList()
    }

    private fun writeManifestEntries(dirs: TrashDirs, entries: List<TrashEntry>) {
        if (WorkspaceFileOps.isSymbolicLink(dirs.manifestFile)) {
            throw SecurityException("Trash manifest cannot be a symbolic link")
        }
        val payload = buildString {
            append(MANIFEST_HEADER).append('\n')
            for (entry in entries) {
                append(encodeEntry(entry)).append('\n')
            }
        }.toByteArray(Charsets.UTF_8)

        val tempFile = File(dirs.baseDir, "$TRASH_META_TMP_PREFIX${UUID.randomUUID()}")
        if (WorkspaceFileOps.isSymbolicLink(tempFile) || !isDirectChildCanonical(dirs.baseDir, tempFile)) {
            throw SecurityException("Invalid manifest temp file path")
        }
        var replaced = false
        try {
            FileOutputStream(tempFile).use { output ->
                output.write(payload)
                output.flush()
                output.fd.sync()
            }
            moveReplaceAtomic(tempFile, dirs.manifestFile)
            replaced = true
        } finally {
            if (!replaced && pathExistsNoFollow(tempFile)) {
                tempFile.delete()
            }
        }
    }

    private fun moveReplaceAtomic(source: File, destination: File) {
        if (WorkspaceFileOps.isSymbolicLink(destination)) {
            throw SecurityException("Destination cannot be a symbolic link")
        }
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (_: UnsupportedOperationException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun uniqueDestination(parentDir: File, desiredName: String, isDirectory: Boolean): File {
        val initial = File(parentDir, desiredName)
        if (!pathExistsNoFollow(initial)) return initial
        val dotIndex = if (isDirectory) -1 else desiredName.lastIndexOf('.')
        val hasExtension = dotIndex > 0 && dotIndex < desiredName.lastIndex
        val stem = if (hasExtension) desiredName.substring(0, dotIndex) else desiredName
        val ext = if (hasExtension) desiredName.substring(dotIndex) else ""
        for (index in 1..MAX_COLLISION_ATTEMPTS) {
            val candidate = File(parentDir, "$stem ($index)$ext")
            if (!pathExistsNoFollow(candidate)) return candidate
        }
        throw IOException("Too many entries with the same name")
    }

    private fun validateTrashId(id: String) {
        if (!isValidTrashId(id)) {
            throw IllegalArgumentException("Invalid trash entry id")
        }
    }

    private fun validateEntryName(rawName: String): String {
        if (rawName.isEmpty() || rawName == "." || rawName == "..") {
            throw SecurityException("Invalid entry name in trash manifest")
        }
        if (rawName.contains('/') || rawName.contains('\\') || rawName.any { it < ' ' }) {
            throw SecurityException("Entry name contains disallowed characters")
        }
        return rawName
    }

    private fun validateRawPathInput(rawPath: String) {
        if (rawPath.isBlank()) throw SecurityException("Path cannot be blank")
        if (rawPath.indexOf('\u0000') >= 0) throw SecurityException("Invalid path")
        if (WorkspaceFileOps.hasParentTraversalSegment(rawPath)) {
            throw SecurityException("Path traversal is not allowed")
        }
    }

    private fun overlapsDirectory(firstCanonical: File, secondCanonical: File): Boolean =
        WorkspaceFileOps.isSameOrChildCanonical(firstCanonical, secondCanonical) ||
            WorkspaceFileOps.isSameOrChildCanonical(secondCanonical, firstCanonical)

    private fun isDirectChildCanonical(parentCanonical: File, candidate: File): Boolean = try {
        candidate.canonicalFile.parentFile == parentCanonical
    } catch (_: IOException) {
        false
    }

    private fun pathExistsNoFollow(file: File): Boolean = try {
        Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)
    } catch (_: InvalidPathException) {
        false
    }

    private fun isDirectoryWritable(dir: File): Boolean = try {
        Files.isWritable(dir.toPath())
    } catch (_: InvalidPathException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun addRetentionSafe(nowMillis: Long, retention: Long): Long =
        if (nowMillis > 0L && Long.MAX_VALUE - nowMillis < retention) Long.MAX_VALUE else nowMillis + retention

    private data class TrashDirs(
        val baseDir: File,
        val payloadDir: File,
        val manifestFile: File
    )

    private data class SourceSizeMeasurement(
        val totalBytes: Long,
        val truncated: Boolean
    )

    companion object {
        const val DEFAULT_RETENTION_MILLIS: Long = 30L * 24L * 60L * 60L * 1000L
        const val CROSS_VOLUME_SPACE_RESERVE_BYTES: Long = 4L * 1024L * 1024L

        private const val TRASH_PAYLOAD_DIR = "payload"
        private const val TRASH_META_FILE = "manifest.tsv"
        private const val TRASH_META_TMP_PREFIX = ".manifest.tmp-"
        private const val TRASH_STAGING_PREFIX = ".staging-"
        private const val MANIFEST_HEADER = "PHAROS_TRASH_V1"
        private const val MANIFEST_COLUMN_COUNT = 8
        private const val MAX_COLLISION_ATTEMPTS = 999
        private const val MAX_ID_ATTEMPTS = 16
        private const val MAX_WALK_DEPTH = 64
        private const val MAX_WALK_ENTRIES = 100_000
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$")

        internal fun createForTest(
            trashBaseDir: File,
            retentionMillis: Long = DEFAULT_RETENTION_MILLIS,
            usableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace },
            directMoveAttempt: (File, File) -> Boolean = { source, dest ->
                WorkspaceFileOps.moveNoReplace(source, dest)
            }
        ): FilesTrashManager = FilesTrashManager(
            trashBaseDir = trashBaseDir,
            retentionMillis = retentionMillis,
            usableSpaceProvider = usableSpaceProvider,
            directMoveAttempt = directMoveAttempt
        )

        internal fun hasSufficientCrossVolumeSpace(
            usableSpaceBytes: Long,
            requiredBytes: Long,
            reserveBytes: Long = CROSS_VOLUME_SPACE_RESERVE_BYTES
        ): Boolean {
            if (usableSpaceBytes < 0L || requiredBytes < 0L || reserveBytes < 0L) return false
            if (Long.MAX_VALUE - requiredBytes < reserveBytes) return false
            return usableSpaceBytes >= requiredBytes + reserveBytes
        }

        internal fun ensureCrossVolumeTrashSpace(
            trashDir: File,
            requiredBytes: Long,
            reserveBytes: Long = CROSS_VOLUME_SPACE_RESERVE_BYTES,
            usableSpaceProvider: (File) -> Long = { dir -> dir.usableSpace }
        ) {
            val usableSpace = usableSpaceProvider(trashDir)
            if (!hasSufficientCrossVolumeSpace(usableSpace, requiredBytes, reserveBytes)) {
                throw IOException("Insufficient storage space to move item to trash")
            }
        }

        internal fun computeSourceSizeBytes(
            owningRoot: File,
            source: File,
            maxEntries: Int = MAX_WALK_ENTRIES,
            maxDepth: Int = MAX_WALK_DEPTH
        ): Long {
            val canonicalRoot = owningRoot.canonicalFile
            val canonicalSource = WorkspaceFileOps.ensureContained(canonicalRoot, source)
            return measureSourceSizeNoSymlinks(
                owningRoot = canonicalRoot,
                canonicalSource = canonicalSource,
                maxEntries = maxEntries,
                maxDepth = maxDepth
            ).totalBytes
        }

        private fun measureSourceSizeNoSymlinks(
            owningRoot: File,
            canonicalSource: File,
            maxEntries: Int = MAX_WALK_ENTRIES,
            maxDepth: Int = MAX_WALK_DEPTH
        ): SourceSizeMeasurement {
            require(maxEntries >= 0) { "maxEntries must not be negative" }
            require(maxDepth >= 0) { "maxDepth must not be negative" }
            if (WorkspaceFileOps.isSymbolicLink(canonicalSource)) {
                throw SecurityException("Symbolic links are not allowed")
            }
            if (!canonicalSource.isDirectory) {
                return SourceSizeMeasurement(
                    totalBytes = canonicalSource.length().coerceAtLeast(0L),
                    truncated = false
                )
            }
            var totalBytes = 0L
            var visitedEntries = 0
            var truncated = false
            val visitedDirs = HashSet<String>()
            val queue = ArrayDeque<Pair<File, Int>>()
            visitedDirs.add(canonicalSource.path)
            queue.addLast(canonicalSource to 0)

            while (queue.isNotEmpty()) {
                val (dir, depth) = queue.removeFirst()
                for (child in dir.listFiles() ?: continue) {
                    if (WorkspaceFileOps.isSymbolicLink(child)) {
                        throw SecurityException("Symbolic links are not allowed")
                    }
                    if (!WorkspaceFileOps.isFileContained(owningRoot, child)) {
                        throw SecurityException("Path escapes allowed roots")
                    }
                    visitedEntries++
                    if (visitedEntries > maxEntries) {
                        return SourceSizeMeasurement(totalBytes = totalBytes, truncated = true)
                    }
                    if (child.isDirectory) {
                        if (depth < maxDepth) {
                            val canonicalChild = child.canonicalFile
                            if (visitedDirs.add(canonicalChild.path)) {
                                queue.addLast(canonicalChild to (depth + 1))
                            }
                        } else {
                            truncated = true
                        }
                    } else if (child.isFile) {
                        val fileLen = child.length().coerceAtLeast(0L)
                        totalBytes = if (Long.MAX_VALUE - fileLen < totalBytes) {
                            Long.MAX_VALUE
                        } else {
                            totalBytes + fileLen
                        }
                    }
                }
            }
            return SourceSizeMeasurement(totalBytes = totalBytes, truncated = truncated)
        }

        private fun isValidTrashId(id: String): Boolean =
            id.isNotEmpty() && SAFE_ID_REGEX.matches(id)

        private fun encodeEntry(entry: TrashEntry): String = buildString {
            append(entry.id).append('\t')
            append(escapeField(entry.originalPath)).append('\t')
            append(escapeField(entry.originalName)).append('\t')
            append(entry.trashedAtMillis).append('\t')
            append(entry.sizeBytes).append('\t')
            append(if (entry.isDirectory) "1" else "0").append('\t')
            append(entry.expiresAtMillis).append('\t')
            append(escapeField(entry.rootPath))
        }

        private fun decodeEntry(line: String): TrashEntry? {
            val parts = line.split('\t')
            if (parts.size != MANIFEST_COLUMN_COUNT) return null
            val id = parts[0]
            if (!isValidTrashId(id)) return null
            val originalPath = unescapeField(parts[1]) ?: return null
            val originalName = unescapeField(parts[2]) ?: return null
            val trashedAtMillis = parts[3].toLongOrNull() ?: return null
            val sizeBytes = parts[4].toLongOrNull()?.takeIf { it >= 0L } ?: return null
            val isDirectory = when (parts[5]) {
                "1", "true" -> true
                "0", "false" -> false
                else -> return null
            }
            val expiresAtMillis = parts[6].toLongOrNull() ?: return null
            val rootPath = unescapeField(parts[7]) ?: return null
            if (originalPath.isBlank() || originalName.isBlank()) return null
            return TrashEntry(
                id = id,
                originalPath = originalPath,
                originalName = originalName,
                trashedAtMillis = trashedAtMillis,
                sizeBytes = sizeBytes,
                isDirectory = isDirectory,
                expiresAtMillis = expiresAtMillis,
                rootPath = rootPath
            )
        }

        private fun escapeField(raw: String): String = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(ch)
                }
            }
        }

        private fun unescapeField(encoded: String): String? {
            val out = StringBuilder(encoded.length)
            var i = 0
            while (i < encoded.length) {
                val ch = encoded[i]
                if (ch != '\\') {
                    out.append(ch)
                    i++
                    continue
                }
                if (i + 1 >= encoded.length) return null
                when (encoded[i + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    else -> return null
                }
                i += 2
            }
            return out.toString()
        }
    }
}
