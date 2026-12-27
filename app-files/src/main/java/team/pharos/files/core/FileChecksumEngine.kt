package team.pharos.files.core

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException

object FileChecksumEngine {
    private const val BUFFER_BYTES = 8 * 1024
    private const val ALGORITHM_SHA_256 = "SHA-256"
    private const val ALGORITHM_SHA_512 = "SHA-512"
    private const val HEX_CHARS = "0123456789abcdef"

    fun computeChecksums(file: File, isCancelled: () -> Boolean = { false }): ChecksumResult {
        require(file.exists() && file.isFile) { "Checksum target must be an existing regular file" }
        checkCancellation(isCancelled)
        val sha256Digest = MessageDigest.getInstance(ALGORITHM_SHA_256)
        val sha512Digest = MessageDigest.getInstance(ALGORITHM_SHA_512)
        val buffer = ByteArray(BUFFER_BYTES)
        var bytesProcessed = 0L

        file.inputStream().buffered(BUFFER_BYTES).use { input ->
            while (true) {
                checkCancellation(isCancelled)
                val read = input.read(buffer, 0, buffer.size)
                if (read == -1) break
                sha256Digest.update(buffer, 0, read)
                sha512Digest.update(buffer, 0, read)
                bytesProcessed += read
            }
        }

        return ChecksumResult(
            sha256 = sha256Digest.digest().toHexLower(),
            sha512 = sha512Digest.digest().toHexLower(),
            bytesProcessed = bytesProcessed
        )
    }

    fun computeSha256(input: InputStream, isCancelled: () -> Boolean = { false }): String =
        computeDigest(input, ALGORITHM_SHA_256, isCancelled)

    fun computeSha512(input: InputStream, isCancelled: () -> Boolean = { false }): String =
        computeDigest(input, ALGORITHM_SHA_512, isCancelled)

    private fun computeDigest(
        input: InputStream,
        algorithm: String,
        isCancelled: () -> Boolean
    ): String {
        checkCancellation(isCancelled)
        val digest = MessageDigest.getInstance(algorithm)
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            checkCancellation(isCancelled)
            val read = input.read(buffer, 0, buffer.size)
            if (read == -1) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().toHexLower()
    }

    private fun checkCancellation(isCancelled: () -> Boolean) {
        if (Thread.currentThread().isInterrupted || isCancelled()) {
            throw CancellationException("Checksum calculation cancelled")
        }
    }

    private fun ByteArray.toHexLower(): String {
        val chars = CharArray(size * 2)
        for (index in indices) {
            val value = this[index].toInt() and 0xFF
            chars[index * 2] = HEX_CHARS[value ushr 4]
            chars[index * 2 + 1] = HEX_CHARS[value and 0x0F]
        }
        return String(chars)
    }
}
