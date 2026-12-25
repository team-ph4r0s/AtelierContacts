package team.pharos.common

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

object SafFileHelper {
    const val DEFAULT_MAX_BYTES: Long = 50L * 1024L * 1024L

    private const val DEFAULT_FALLBACK_NAME = "pharos_export"
    private const val COPY_BUFFER_SIZE = 16 * 1024
    private const val MAX_FILE_NAME_LENGTH = 120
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

    private fun cleanRawName(raw: String): String {
        val filtered = buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch.isWhitespace() -> append(' ')
                    ch.code < 0x20 || ch.code == 0x7F -> Unit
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
