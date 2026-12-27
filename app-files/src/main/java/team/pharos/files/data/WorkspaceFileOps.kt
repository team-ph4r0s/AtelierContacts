package team.pharos.files.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/**
 * Pure JVM workspace containment and filesystem helpers shared by [FilesRepository]
 * and JVM regression tests.
 *
 * All checks inspect symbolic links with `Files.isSymbolicLink` / `LinkOption.NOFOLLOW_LINKS`
 * before canonicalizing or recursing so symlinks inside the workspace cannot redirect
 * deletes, copies, or searches onto target directories or trigger infinite recursion.
 */
internal object WorkspaceFileOps {
    private const val LOCAL_COPY_BUFFER_BYTES = 64 * 1024

    fun isSymbolicLink(file: File): Boolean = Files.isSymbolicLink(file.toPath())

    fun hasSymlinkSegmentInsideRoot(workspaceRoot: File, file: File): Boolean {
        val rootPath = workspaceRoot.canonicalFile.toPath()
        val normalized = file.toPath().toAbsolutePath().normalize()
        if (!normalized.startsWith(rootPath)) {
            return Files.isSymbolicLink(normalized)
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

    fun ensureContained(workspaceRoot: File, file: File): File {
        val canonicalRoot = workspaceRoot.canonicalFile
        if (hasSymlinkSegmentInsideRoot(canonicalRoot, file)) {
            throw SecurityException("Symbolic links are not allowed")
        }
        val canonicalTarget = file.canonicalFile
        val rootPath = canonicalRoot.path
        val targetPath = canonicalTarget.path
        val contained = targetPath == rootPath || targetPath.startsWith(rootPath + File.separator)
        if (!contained) {
            throw SecurityException("Path escapes workspace root")
        }
        return canonicalTarget
    }

    fun resolveNoFollowContained(workspaceRoot: File, path: String): File {
        val canonicalRoot = workspaceRoot.canonicalFile
        val rawPath = File(path).toPath().toAbsolutePath().normalize()
        if (rawPath == canonicalRoot.toPath()) {
            return canonicalRoot
        }
        val parentPath = rawPath.parent ?: throw SecurityException("Path escapes workspace root")
        val parentFile = parentPath.toFile()
        if (hasSymlinkSegmentInsideRoot(canonicalRoot, parentFile)) {
            throw SecurityException("Symbolic links are not allowed")
        }
        val safeParent = ensureContained(canonicalRoot, parentFile)
        val name = rawPath.fileName?.toString()
            ?: throw SecurityException("Path escapes workspace root")
        if (name.isEmpty() || name == "." || name == "..") {
            return safeParent
        }
        val candidate = File(safeParent, name)
        if (Files.isSymbolicLink(candidate.toPath())) {
            return candidate
        }
        return ensureContained(canonicalRoot, candidate)
    }

    fun isFileContained(workspaceRoot: File, file: File): Boolean = try {
        ensureContained(workspaceRoot, file)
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
    ): Boolean {
        val canonicalRoot = workspaceRoot.canonicalFile
        val candidate = resolveNoFollowContained(canonicalRoot, target.path)
        if (candidate == canonicalRoot) {
            throw SecurityException("Cannot delete workspace root")
        }
        if (Files.isSymbolicLink(candidate.toPath())) {
            // Unlink only the symbolic link entry itself; never follow or recurse into its target.
            return candidate.delete()
        }
        val safeTarget = ensureContained(canonicalRoot, candidate)
        if (safeTarget == canonicalRoot) {
            throw SecurityException("Cannot delete workspace root")
        }
        if (safeTarget.isDirectory) {
            if (!visitedDirs.add(safeTarget.path)) {
                return false
            }
            val children = safeTarget.listFiles() ?: emptyArray()
            for (child in children) {
                if (Files.isSymbolicLink(child.toPath())) {
                    child.delete()
                } else if (isFileContained(canonicalRoot, child)) {
                    deleteRecursivelyContained(canonicalRoot, child, visitedDirs)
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
        val canonicalSource = ensureContained(workspaceRoot, sourceDir)
        if (!visitedDirs.add(canonicalSource.path)) return
        val children = canonicalSource.listFiles() ?: emptyArray()
        for (child in children) {
            if (Files.isSymbolicLink(child.toPath())) continue
            if (!isFileContained(workspaceRoot, child)) continue
            val childDest = ensureContained(workspaceRoot, File(stagingDir, child.name))
            if (child.isDirectory) {
                if (!childDest.exists() && !childDest.mkdirs()) {
                    throw IOException("Unable to create destination directory")
                }
                copyDirectoryContents(workspaceRoot, child, childDest, visitedDirs)
            } else {
                copyFileVerified(child, childDest)
            }
        }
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
