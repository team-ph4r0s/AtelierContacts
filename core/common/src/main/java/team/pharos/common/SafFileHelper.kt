package team.pharos.common

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object SafFileHelper {
    const val DEFAULT_MAX_BYTES: Long = 50L * 1024L * 1024L
    const val MAX_FILE_NAME_LENGTH: Int = 120

    private const val DEFAULT_FALLBACK_NAME = "pharos_export"
    private const val COPY_BUFFER_SIZE = 16 * 1024
    private const val MAX_EXTENSION_LENGTH = 16
    private const val BYTES_PER_UNIT = 1024.0
    private const val RESERVED_NAME_PREFIX = "_"

    private val RESERVED_CHARS = charArrayOf('<', '>', ':', '"', '|', '?', '*', '/', '\\')
    private val WHITESPACE_RUN_REGEX = Regex("\\s+")
    private val TIMESTAMP_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)

    private val WINDOWS_RESERVED_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    )

    private val UNITS_EN = arrayOf("B", "KB", "MB", "GB")
    private val UNITS_RU = arrayOf("Б", "КБ", "МБ", "ГБ")

    fun sanitizeFileName(raw: String, fallback: String = DEFAULT_FALLBACK_NAME): String {
        val cleaned = cleanRawName(raw)
        val candidate = if (cleaned.isEmpty()) {
            cleanRawName(fallback).ifEmpty { DEFAULT_FALLBACK_NAME }
        } else {
            cleaned
        }
        val safeLength = truncatePreservingExtension(candidate, MAX_FILE_NAME_LENGTH)
        val guarded = guardReservedName(safeLength)
        return truncatePreservingExtension(guarded, MAX_FILE_NAME_LENGTH).ifEmpty { DEFAULT_FALLBACK_NAME }
    }

    fun copyWithLimit(
        input: InputStream,
        output: OutputStream,
        maxBytes: Long = DEFAULT_MAX_BYTES
    ): Long {
        require(maxBytes >= 0L) { "maxBytes must be non-negative, was $maxBytes" }
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        var totalBytes = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            if (read.toLong() > maxBytes - totalBytes) {
                throw IllegalArgumentException("Stream exceeds maximum allowed size of $maxBytes bytes")
            }
            output.write(buffer, 0, read)
            totalBytes += read.toLong()
        }
        return totalBytes
    }

    fun buildTimestampedFileName(
        prefix: String,
        extension: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val timestamp = TIMESTAMP_FORMATTER.format(Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC))
        val cleanExtension = cleanExtension(extension)
        val suffix = if (cleanExtension.isEmpty()) "_$timestamp" else "_$timestamp.$cleanExtension"
        val maxPrefixLength = (MAX_FILE_NAME_LENGTH - suffix.length).coerceAtLeast(1)
        val safePrefix = sanitizeFileName(prefix).take(maxPrefixLength).trimEnd(' ', '.')
            .ifEmpty { DEFAULT_FALLBACK_NAME.take(maxPrefixLength) }
        return sanitizeFileName("$safePrefix$suffix")
    }

    fun formatFileSize(bytes: Long, locale: Locale = Locale.getDefault()): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        val units = if (locale.language.equals("ru", ignoreCase = true)) UNITS_RU else UNITS_EN
        if (safeBytes < BYTES_PER_UNIT.toLong()) {
            return "$safeBytes ${units[0]}"
        }
        var value = safeBytes.toDouble()
        var unitIndex = 0
        while (value >= BYTES_PER_UNIT && unitIndex < units.lastIndex) {
            value /= BYTES_PER_UNIT
            unitIndex++
        }
        return String.format(locale, "%.1f %s", value, units[unitIndex])
    }

    fun readBoundedBytes(resolver: ContentResolver, uri: Uri, maxBytes: Long): ByteArray {
        require(maxBytes >= 0L) { "maxBytes must be non-negative, was $maxBytes" }
        require(maxBytes <= Int.MAX_VALUE.toLong()) { "maxBytes exceeds ByteArray limit: $maxBytes" }
        val stream = resolver.openInputStream(uri)
            ?: throw IOException("Unable to open input stream for URI")
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            copyWithLimit(input, output, maxBytes)
            output.toByteArray()
        }
    }

    /**
     * Opens an [OutputStream] for [uri] in truncate mode (`"wt"`), falling back to `"w"` only
     * if `"wt"` returns `null` or throws [IllegalArgumentException] or
     * [UnsupportedOperationException]. Throws [IOException] if no stream can be opened.
     */
    fun openTruncatedOutputStream(resolver: ContentResolver, uri: Uri): OutputStream {
        val truncated = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
        return truncated
            ?: resolver.openOutputStream(uri, "w")
            ?: throw IOException("Unable to open output stream for URI")
    }

    /**
     * Runs [prepare] to produce the payload before opening or truncating [uri], so failures
     * during preparation never clobber existing destination content. Returns bytes written.
     */
    inline fun writeBytesAfterPrepare(
        resolver: ContentResolver,
        uri: Uri,
        prepare: () -> ByteArray
    ): Long {
        val bytes = prepare()
        return openTruncatedOutputStream(resolver, uri).use { output ->
            output.write(bytes)
            output.flush()
            bytes.size.toLong()
        }
    }

    /**
     * Validates a single file or archive entry name and returns it unchanged if safe.
     * Throws [IllegalArgumentException] when [raw] violates path, control, reserved-name,
     * trailing-character, or [maxLength] constraints.
     */
    fun validateEntryName(raw: String, maxLength: Int = MAX_FILE_NAME_LENGTH): String {
        val violation = entryNameViolation(raw, maxLength)
        require(violation == null) { violation ?: "Invalid entry name" }
        return raw
    }

    /**
     * Returns `true` if [raw] satisfies all constraints enforced by [validateEntryName].
     */
    fun isValidEntryName(raw: String, maxLength: Int = MAX_FILE_NAME_LENGTH): Boolean =
        entryNameViolation(raw, maxLength) == null

    /**
     * Deletes stale files and empty subdirectories inside [cacheDir] without deleting
     * [cacheDir] itself. Enforces canonical-root containment, skips symlinks, and continues
     * past individual delete failures. Returns the number of deleted entries.
     */
    fun cleanupSharedCache(
        cacheDir: File,
        maxAgeMs: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): Int {
        require(maxAgeMs >= 0L) { "maxAgeMs must be non-negative, was $maxAgeMs" }
        if (!cacheDir.exists() || !cacheDir.isDirectory) return 0
        val rootPath = try {
            cacheDir.canonicalFile.toPath()
        } catch (_: IOException) {
            return 0
        }
        return cleanupDirectory(cacheDir, rootPath, maxAgeMs, nowMillis)
    }

    private fun cleanupDirectory(
        dir: File,
        rootPath: Path,
        maxAgeMs: Long,
        nowMillis: Long
    ): Int {
        val children = dir.listFiles() ?: return 0
        var deleted = 0
        for (child in children) {
            val childPath = child.toPath()
            if (Files.isSymbolicLink(childPath)) continue
            if (!isContainedInRoot(child, rootPath)) continue

            if (child.isDirectory) {
                deleted += cleanupDirectory(child, rootPath, maxAgeMs, nowMillis)
                val remaining = child.listFiles()
                if (remaining != null && remaining.isEmpty() && deleteQuietly(child)) {
                    deleted++
                }
            } else if (child.isFile && isStale(child.lastModified(), maxAgeMs, nowMillis)) {
                if (deleteQuietly(child)) {
                    deleted++
                }
            }
        }
        return deleted
    }

    private fun isContainedInRoot(entry: File, rootPath: Path): Boolean {
        return try {
            entry.canonicalFile.toPath().startsWith(rootPath)
        } catch (_: IOException) {
            false
        }
    }

    private fun isStale(lastModified: Long, maxAgeMs: Long, nowMillis: Long): Boolean {
        if (lastModified < 0L || lastModified > nowMillis) return false
        return (nowMillis - lastModified) >= maxAgeMs
    }

    private fun deleteQuietly(target: File): Boolean {
        return try {
            target.delete()
        } catch (_: SecurityException) {
            false
        }
    }

    private fun entryNameViolation(raw: String, maxLength: Int): String? {
        if (maxLength <= 0) return "maxLength must be positive, was $maxLength"
        if (raw.isBlank()) return "Entry name must not be blank"
        if (raw == "." || raw == "..") return "Entry name must not be '.' or '..'"
        if (raw.length > maxLength) return "Entry name exceeds maximum length of $maxLength"
        if (raw.endsWith(' ') || raw.endsWith('.')) {
            return "Entry name must not end with a space or '.'"
        }
        for (ch in raw) {
            if (isControlOrBidiChar(ch)) {
                return "Entry name contains disallowed control or bidi character"
            }
            if (ch in RESERVED_CHARS) {
                return "Entry name contains disallowed character '$ch'"
            }
        }
        val baseName = raw.substringBefore('.').trim().uppercase(Locale.ROOT)
        if (baseName in WINDOWS_RESERVED_NAMES) {
            return "Entry name uses reserved Windows name '$baseName'"
        }
        return null
    }

    private fun isControlOrBidiChar(ch: Char): Boolean {
        val code = ch.code
        return code < 0x20 ||
            code == 0x7F ||
            code in 0x80..0x9F ||
            code in 0x202A..0x202E ||
            code in 0x2066..0x2069 ||
            code == 0x200E ||
            code == 0x200F
    }

    private fun cleanRawName(raw: String): String {
        val filtered = buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch.isWhitespace() -> append(' ')
                    isControlOrBidiChar(ch) -> Unit
                    ch in RESERVED_CHARS -> Unit
                    else -> append(ch)
                }
            }
        }
        var withoutTraversal = filtered
        while (withoutTraversal.contains("..")) {
            withoutTraversal = withoutTraversal.replace("..", "")
        }
        return withoutTraversal
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim(' ', '.')
    }

    private fun cleanExtension(extension: String): String =
        buildString(extension.length) {
            for (ch in extension.trim().trimStart('.')) {
                val isAllowed = ch.isLetterOrDigit() || ch == '_' || ch == '-'
                if (isAllowed) append(ch.lowercaseChar())
            }
        }.take(MAX_EXTENSION_LENGTH)

    private fun truncatePreservingExtension(name: String, maxLength: Int): String {
        if (name.length <= maxLength) return name
        val dotIndex = name.lastIndexOf('.')
        val hasValidExtension = dotIndex > 0 && name.length - dotIndex - 1 in 1..MAX_EXTENSION_LENGTH
        if (!hasValidExtension) {
            return name.take(maxLength).trimEnd(' ', '.')
        }
        val extension = name.substring(dotIndex)
        val baseMaxLength = (maxLength - extension.length).coerceAtLeast(1)
        val base = name.substring(0, dotIndex).take(baseMaxLength).trimEnd(' ', '.')
        return "$base$extension"
    }

    private fun guardReservedName(name: String): String {
        val baseName = name.substringBefore('.').trim().uppercase(Locale.ROOT)
        return if (baseName in WINDOWS_RESERVED_NAMES) {
            "$RESERVED_NAME_PREFIX$name"
        } else {
            name
        }
    }
}
