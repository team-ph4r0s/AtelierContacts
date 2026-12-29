package team.pharos.files.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.PriorityQueue

/**
 * Pure JVM multi-root containment and filesystem helpers shared by [FilesRepository]
 * and JVM regression tests.
 *
 * All checks inspect symbolic links with `Files.isSymbolicLink` / `LinkOption.NOFOLLOW_LINKS`
 * before canonicalizing or recursing so symlinks inside any allowed root cannot redirect
 * deletes, copies, or searches onto target directories or trigger infinite recursion.
 */
internal object WorkspaceFileOps {
    private const val LOCAL_COPY_BUFFER_BYTES = 64 * 1024
    internal const val DEFAULT_MAX_RECENT_DEPTH = 6
    internal const val DEFAULT_MAX_RECENT_VISITED_DIRS = 1500

    private val RECENT_SKIPPED_DIR_NAMES = setOf(
        ".thumbnails",
        ".trash",
        "lost+found"
    )

    fun isSymbolicLink(file: File): Boolean = try {
        Files.isSymbolicLink(file.toPath())
    } catch (_: InvalidPathException) {
        false
    }

    fun hasParentTraversalSegment(rawPath: String): Boolean {
        if (rawPath.isEmpty()) return false
        return rawPath.split('/', '\\').any { it == ".." }
    }

    fun canonicalizeRoots(roots: Collection<File>): List<File> =
        roots.map { it.canonicalFile }.distinctBy { it.path }

    fun hasSymlinkSegmentInsideRoot(workspaceRoot: File, file: File): Boolean {
        val canonicalRoot = workspaceRoot.canonicalFile
        val rootPath = canonicalRoot.toPath()
        val normalized = try {
            file.toPath().toAbsolutePath().normalize()
        } catch (_: InvalidPathException) {
            return true
        }
        if (Files.isSymbolicLink(normalized)) {
            return true
        }
        if (!normalized.startsWith(rootPath)) {
            var cursor: Path? = normalized
            while (cursor != null) {
                val cursorCanonical = try {
                    cursor.toFile().canonicalFile
                } catch (_: IOException) {
                    null
                }
                if (cursorCanonical == canonicalRoot) {
                    return false
                }
                if (Files.isSymbolicLink(cursor)) {
                    return true
                }
                cursor = cursor.parent
            }
            return false
        }
        val relative = rootPath.relativize(normalized)
        var current = rootPath
        for (i in 0 until relative.nameCount) {
            val segment = relative.getName(i)
            if (segment.toString().isEmpty()) continue
            current = current.resolve(segment)
            if (Files.isSymbolicLink(current)) return true
        }
        return false
    }

    fun resolveAllowedRoot(allowedRoots: Collection<File>, file: File): File =
        resolveContainedPair(allowedRoots, file).first

    fun ensureContained(workspaceRoot: File, file: File): File =
        ensureContained(listOf(workspaceRoot), file)

    fun ensureContained(allowedRoots: Collection<File>, file: File): File =
        resolveContainedPair(allowedRoots, file).second

    fun isProtectedRoot(candidate: File, allowedRoots: Collection<File>): Boolean {
        val canonicalRoots = canonicalizeRoots(allowedRoots)
        if (canonicalRoots.isEmpty()) return false
        val normalized = try {
            candidate.toPath().toAbsolutePath().normalize()
        } catch (_: InvalidPathException) {
            return false
        }
        if (Files.isSymbolicLink(normalized)) {
            return canonicalRoots.any { it.toPath() == normalized }
        }
        val canonicalCandidate = candidate.canonicalFile
        return canonicalRoots.any { root -> isSameOrChildCanonical(canonicalCandidate, root) }
    }

    fun resolveNoFollowContained(workspaceRoot: File, path: String): File =
        resolveNoFollowContained(listOf(workspaceRoot), path)

    fun resolveNoFollowContained(allowedRoots: Collection<File>, path: String): File {
        validateRawPathInput(path)
        val canonicalRoots = canonicalizeRoots(allowedRoots)
        if (canonicalRoots.isEmpty()) {
            throw SecurityException("No allowed storage roots registered")
        }
        val rawPath = toNormalizedPath(File(path))
        canonicalRoots.firstOrNull { it.toPath() == rawPath }?.let { return it }

        val parentPath = rawPath.parent ?: throw SecurityException("Path escapes allowed roots")
        val parentFile = parentPath.toFile()
        val safeParent = ensureContained(canonicalRoots, parentFile)
        val name = rawPath.fileName?.toString()
            ?: throw SecurityException("Path escapes allowed roots")
        if (name.isEmpty() || name == "." || name == "..") {
            return safeParent
        }
        val candidate = File(safeParent, name)
        if (Files.isSymbolicLink(candidate.toPath())) {
            return candidate
        }
        return ensureContained(canonicalRoots, candidate)
    }

    fun isFileContained(workspaceRoot: File, file: File): Boolean =
        isFileContained(listOf(workspaceRoot), file)

    fun isFileContained(allowedRoots: Collection<File>, file: File): Boolean = try {
        ensureContained(allowedRoots, file)
        true
    } catch (_: SecurityException) {
        false
    } catch (_: IOException) {
        false
    }

    fun deleteRecursivelyContained(
        workspaceRoot: File,
        target: File,
        visitedDirs: MutableSet<String> = HashSet()
    ): Boolean = deleteRecursivelyContained(listOf(workspaceRoot), target, visitedDirs)

    fun deleteRecursivelyContained(
        allowedRoots: Collection<File>,
        target: File,
        visitedDirs: MutableSet<String> = HashSet()
    ): Boolean {
        val canonicalRoots = canonicalizeRoots(allowedRoots)
        val candidate = resolveNoFollowContained(canonicalRoots, target.path)
        if (isProtectedRoot(candidate, canonicalRoots)) {
            throw SecurityException("Cannot delete storage root")
        }
        if (Files.isSymbolicLink(candidate.toPath())) {
            // Unlink only the symbolic link entry itself; never follow or recurse into its target.
            return candidate.delete()
        }
        val (owningRoot, safeTarget) = resolveContainedPair(canonicalRoots, candidate)
        if (isProtectedRoot(safeTarget, canonicalRoots)) {
            throw SecurityException("Cannot delete storage root")
        }
        if (safeTarget.isDirectory) {
            if (!visitedDirs.add(safeTarget.path)) {
                return false
            }
            val children = safeTarget.listFiles() ?: emptyArray()
            for (child in children) {
                if (Files.isSymbolicLink(child.toPath())) {
                    child.delete()
                } else if (isFileContained(owningRoot, child)) {
                    deleteRecursivelyContained(canonicalRoots, child, visitedDirs)
                }
            }
        }
        return safeTarget.delete()
    }

    fun copyDirectoryContents(
        workspaceRoot: File,
        sourceDir: File,
        stagingDir: File,
        visitedDirs: MutableSet<String> = HashSet()
    ) {
        copyDirectoryContents(listOf(workspaceRoot), sourceDir, stagingDir, visitedDirs)
    }

    fun copyDirectoryContents(
        allowedRoots: Collection<File>,
        sourceDir: File,
        stagingDir: File,
        visitedDirs: MutableSet<String> = HashSet()
    ) {
        val canonicalRoots = canonicalizeRoots(allowedRoots)
        val (sourceRoot, canonicalSource) = resolveContainedPair(canonicalRoots, sourceDir)
        val (destRoot, canonicalStaging) = resolveContainedPair(canonicalRoots, stagingDir)
        copyDirectoryContentsBetweenRoots(
            sourceRoot = sourceRoot,
            destRoot = destRoot,
            sourceDir = canonicalSource,
            stagingDir = canonicalStaging,
            visitedDirs = visitedDirs
        )
    }

    private fun copyDirectoryContentsBetweenRoots(
        sourceRoot: File,
        destRoot: File,
        sourceDir: File,
        stagingDir: File,
        visitedDirs: MutableSet<String>
    ) {
        val canonicalSource = ensureContained(sourceRoot, sourceDir)
        if (!visitedDirs.add(canonicalSource.path)) return
        val children = canonicalSource.listFiles() ?: emptyArray()
        for (child in children) {
            if (Files.isSymbolicLink(child.toPath())) continue
            if (!isFileContained(sourceRoot, child)) continue
            val childDest = ensureContained(destRoot, File(stagingDir, child.name))
            if (child.isDirectory) {
                if (!childDest.exists() && !childDest.mkdirs()) {
                    throw IOException("Unable to create destination directory")
                }
                copyDirectoryContentsBetweenRoots(
                    sourceRoot = sourceRoot,
                    destRoot = destRoot,
                    sourceDir = child,
                    stagingDir = childDest,
                    visitedDirs = visitedDirs
                )
            } else {
                copyFileVerified(child, childDest)
            }
        }
    }

    internal fun resolveContainedPair(allowedRoots: Collection<File>, file: File): Pair<File, File> {
        validateRawPathInput(file.path)
        val canonicalRoots = canonicalizeRoots(allowedRoots)
        if (canonicalRoots.isEmpty()) {
            throw SecurityException("No allowed storage roots registered")
        }
        val normalized = toNormalizedPath(file)
        if (Files.isSymbolicLink(normalized)) {
            throw SecurityException("Symbolic links are not allowed")
        }
        for (root in canonicalRoots) {
            if (normalized.startsWith(root.toPath()) && hasSymlinkSegmentInsideRoot(root, file)) {
                throw SecurityException("Symbolic links are not allowed")
            }
        }
        val canonicalTarget = file.canonicalFile
        val owningRoot = canonicalRoots
            .filter { root -> isSameOrChildCanonical(root, canonicalTarget) }
            .maxByOrNull { it.path.length }
            ?: throw SecurityException("Path escapes allowed roots")
        if (hasSymlinkSegmentInsideRoot(owningRoot, file)) {
            throw SecurityException("Symbolic links are not allowed")
        }
        return owningRoot to canonicalTarget
    }

    private fun validateRawPathInput(rawPath: String) {
        if (rawPath.isBlank()) {
            throw SecurityException("Path escapes allowed roots")
        }
        if (rawPath.indexOf('\u0000') >= 0) {
            throw SecurityException("Invalid path")
        }
        if (hasParentTraversalSegment(rawPath)) {
            throw SecurityException("Path traversal is not allowed")
        }
    }

    private fun toNormalizedPath(file: File): Path = try {
        file.toPath().toAbsolutePath().normalize()
    } catch (_: InvalidPathException) {
        throw SecurityException("Invalid path")
    }

    internal fun isSameOrChildCanonical(root: File, candidate: File): Boolean {
        val rootPath = root.path
        val candidatePath = candidate.path
        if (candidatePath == rootPath) return true
        val prefix = if (rootPath.endsWith(File.separator)) rootPath else rootPath + File.separator
        return candidatePath.startsWith(prefix)
    }

    fun walkRecentRegularFiles(
        allowedRoots: Collection<File>,
        startRoots: List<File>,
        limit: Int,
        showHidden: Boolean = false,
        maxDepth: Int = DEFAULT_MAX_RECENT_DEPTH,
        maxVisitedDirs: Int = DEFAULT_MAX_RECENT_VISITED_DIRS
    ): List<File> {
        if (limit <= 0 || maxDepth < 0 || maxVisitedDirs <= 0) return emptyList()
        val canonicalRoots = canonicalizeRoots(allowedRoots)
        if (canonicalRoots.isEmpty()) return emptyList()

        val visitedDirs = HashSet<String>()
        val topFiles = PriorityQueue<Pair<File, Long>>(
            limit.coerceAtMost(256) + 1,
            compareBy<Pair<File, Long>> { it.second }
                .thenByDescending { it.first.name.lowercase(Locale.ROOT) }
        )

        for (rawStart in startRoots) {
            if (visitedDirs.size >= maxVisitedDirs) break
            val (owningRoot, startDir) = try {
                resolveContainedPair(canonicalRoots, rawStart)
            } catch (_: SecurityException) {
                continue
            } catch (_: IOException) {
                continue
            }
            if (!startDir.exists() || !startDir.isDirectory || !startDir.canRead()) continue
            if (!visitedDirs.add(startDir.path)) continue

            val queue = ArrayDeque<Pair<File, Int>>()
            queue.addLast(startDir to 0)

            while (queue.isNotEmpty()) {
                val (dir, depth) = queue.removeFirst()
                val children = dir.listFiles() ?: continue
                for (child in children) {
                    if (isSymbolicLink(child)) continue
                    if (!isFileContained(owningRoot, child)) continue
                    val name = child.name
                    if (child.isDirectory) {
                        if (shouldSkipRecentDirectory(dir, child)) continue
                        if (!showHidden && name.startsWith('.')) continue
                        if (depth < maxDepth && visitedDirs.size < maxVisitedDirs) {
                            val canonicalChild = try {
                                child.canonicalFile
                            } catch (_: IOException) {
                                continue
                            }
                            if (visitedDirs.add(canonicalChild.path)) {
                                queue.addLast(canonicalChild to (depth + 1))
                            }
                        }
                    } else if (child.isFile) {
                        if (!showHidden && name.startsWith('.')) continue
                        val modified = child.lastModified()
                        if (topFiles.size < limit) {
                            topFiles.add(child to modified)
                        } else {
                            val oldest = topFiles.peek()
                            if (oldest != null &&
                                (modified > oldest.second ||
                                    (modified == oldest.second &&
                                        name.lowercase(Locale.ROOT) < oldest.first.name.lowercase(Locale.ROOT)))
                            ) {
                                topFiles.poll()
                                topFiles.add(child to modified)
                            }
                        }
                    }
                }
            }
        }

        val collected = ArrayList<Pair<File, Long>>(topFiles.size)
        while (topFiles.isNotEmpty()) {
            topFiles.poll()?.let { collected.add(it) }
        }
        collected.sortWith(
            compareByDescending<Pair<File, Long>> { it.second }
                .thenBy { it.first.name.lowercase(Locale.ROOT) }
        )
        return collected.map { it.first }
    }

    private fun shouldSkipRecentDirectory(parentDir: File, childDir: File): Boolean {
        val childLower = childDir.name.lowercase(Locale.ROOT)
        if (childLower in RECENT_SKIPPED_DIR_NAMES || childLower.startsWith(".trash-")) {
            return true
        }
        if (parentDir.name.equals("Android", ignoreCase = true) &&
            (childLower == "data" || childLower == "obb")
        ) {
            return true
        }
        return false
    }

    fun copyFileVerified(source: File, destination: File) {
        if (Files.isSymbolicLink(source.toPath())) {
            throw SecurityException("Symbolic links cannot be copied")
        }
        if (Files.exists(destination.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Destination already exists")
        }
        val expectedSize = source.length()
        val usableSpace = destination.parentFile?.usableSpace ?: 0L
        if (usableSpace > 0L && expectedSize > usableSpace) {
            throw IOException("Insufficient storage space")
        }
        val copiedBytes = source.inputStream().use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(LOCAL_COPY_BUFFER_BYTES)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    total += read
                }
                output.flush()
                output.fd.sync()
                total
            }
        }
        if (!destination.exists() || destination.length() != copiedBytes) {
            throw IOException("File copy verification failed")
        }
    }

    /**
     * Moves [source] to [destination] without overwriting an existing entry.
     *
     * Never falls back to [File.renameTo], which atomically replaces an existing
     * regular file on POSIX/Android and creates a TOCTOU overwrite vulnerability.
     */
    fun moveNoReplace(source: File, destination: File): Boolean {
        val destPath = destination.toPath()
        if (Files.exists(destPath, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Destination already exists")
        }
        return try {
            Files.move(
                source.toPath(),
                destPath,
                StandardCopyOption.ATOMIC_MOVE
            )
            true
        } catch (_: FileAlreadyExistsException) {
            throw IOException("Destination already exists")
        } catch (_: AtomicMoveNotSupportedException) {
            moveWithoutOverwriteFallback(source, destination)
        } catch (_: UnsupportedOperationException) {
            moveWithoutOverwriteFallback(source, destination)
        } catch (_: IOException) {
            if (Files.exists(destPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Destination already exists")
            }
            false
        }
    }

    private fun moveWithoutOverwriteFallback(source: File, destination: File): Boolean {
        val destPath = destination.toPath()
        if (Files.exists(destPath, LinkOption.NOFOLLOW_LINKS)) {
            throw IOException("Destination already exists")
        }
        return try {
            Files.move(source.toPath(), destPath)
            true
        } catch (_: FileAlreadyExistsException) {
            throw IOException("Destination already exists")
        } catch (_: UnsupportedOperationException) {
            if (Files.exists(destPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Destination already exists")
            }
            false
        } catch (_: IOException) {
            if (Files.exists(destPath, LinkOption.NOFOLLOW_LINKS)) {
                throw IOException("Destination already exists")
            }
            false
        }
    }
}
