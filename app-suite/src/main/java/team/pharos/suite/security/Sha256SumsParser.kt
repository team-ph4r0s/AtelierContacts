package team.pharos.suite.security

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Locale

object Sha256SumsParser {
    const val MAX_SUMS_BYTES = 64 * 1024
    private const val SHA256_HEX_LENGTH = 64
    private const val SHA256_BYTE_LENGTH = 32
    private const val HEX_DIGITS = "0123456789abcdef"

    private val LINE_SPLIT_REGEX = Regex("\r\n|\n|\r")
    private val ENTRY_LINE_REGEX = Regex("^([0-9a-fA-F]{64})[ \\t]+\\*?([A-Za-z0-9._-]+)$")
    private val HEX_64_REGEX = Regex("^[0-9a-fA-F]{64}$")

    data class ParseResult(val entries: Map<String, String>)

    fun parse(rawText: String): Map<String, String> {
        if (rawText.length > MAX_SUMS_BYTES) {
            throw IllegalArgumentException("SHA256SUMS exceeds $MAX_SUMS_BYTES bytes")
        }
        val utf8Bytes = rawText.toByteArray(Charsets.UTF_8)
        if (utf8Bytes.size > MAX_SUMS_BYTES) {
            throw IllegalArgumentException("SHA256SUMS exceeds $MAX_SUMS_BYTES bytes")
        }

        val entries = LinkedHashMap<String, String>()
        val lines = LINE_SPLIT_REGEX.split(rawText)
        for ((index, line) in lines.withIndex()) {
            if (line.isBlank()) continue

            val match = ENTRY_LINE_REGEX.matchEntire(line)
                ?: throw IllegalArgumentException("Invalid SHA256SUMS entry on line ${index + 1}")

            val digestHex = match.groupValues[1].lowercase(Locale.ROOT)
            val fileName = match.groupValues[2]
            if (!isSafeFileName(fileName)) {
                throw IllegalArgumentException("Unsafe filename in SHA256SUMS on line ${index + 1}")
            }
            if (fileName in entries) {
                throw IllegalArgumentException("Duplicate filename in SHA256SUMS: $fileName")
            }
            entries[fileName] = digestHex
        }
        return entries.toMap()
    }

    fun parseBytes(rawBytes: ByteArray): Map<String, String> {
        if (rawBytes.size > MAX_SUMS_BYTES) {
            throw IllegalArgumentException("SHA256SUMS exceeds $MAX_SUMS_BYTES bytes")
        }
        val decoded = try {
            Charsets.UTF_8
                .newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(rawBytes))
                .toString()
        } catch (e: CharacterCodingException) {
            throw IllegalArgumentException("SHA256SUMS contains invalid UTF-8", e)
        }
        return parse(decoded)
    }

    fun matchesConstantTime(expectedHex: String, actualBytes: ByteArray): Boolean {
        if (actualBytes.size != SHA256_BYTE_LENGTH) return false
        val expectedBytes = decodeSha256Hex(expectedHex) ?: return false
        return MessageDigest.isEqual(expectedBytes, actualBytes)
    }

    internal fun decodeSha256Hex(hex: String): ByteArray? {
        if (hex.length != SHA256_HEX_LENGTH || !HEX_64_REGEX.matches(hex)) {
            return null
        }
        val out = ByteArray(SHA256_BYTE_LENGTH)
        for (i in 0 until SHA256_BYTE_LENGTH) {
            val hi = hexNibble(hex[i * 2])
            val lo = hexNibble(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    internal fun encodeHexLower(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return String(chars)
    }

    private fun isSafeFileName(fileName: String): Boolean {
        if (fileName.isEmpty() || fileName == ".") return false
        if ('/' in fileName || '\\' in fileName || ".." in fileName) return false
        return true
    }

    private fun hexNibble(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> 10 + (ch - 'a')
        in 'A'..'F' -> 10 + (ch - 'A')
        else -> -1
    }
}
