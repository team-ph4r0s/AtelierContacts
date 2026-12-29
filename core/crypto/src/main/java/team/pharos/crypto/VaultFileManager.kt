package team.pharos.crypto

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files

class VaultFileManager(
    private val resolver: ContentResolver,
    private val maxMemoryVaultBytes: Int = MAX_MEMORY_VAULT_BYTES,
    private val stagingDir: File? = null
) {
    init {
        require(maxMemoryVaultBytes > 0) { "maxMemoryVaultBytes must be positive" }
    }

    /**
     * Encrypts [payload] before opening [uri] in truncate mode (`"wt"`), so encryption
     * failures never clobber an existing destination and shorter overwrites leave no stale
     * trailing ciphertext bytes. Wipes [password] in `finally`.
     */
    fun writeEncrypted(uri: Uri, payload: ByteArray, password: CharArray): Boolean {
        var encrypted = ByteArray(0)
        return try {
            encrypted = CryptoVaultEngine.encrypt(payload, password)
            openTruncatedOutputStream(uri).use { output ->
                output.write(encrypted)
                output.flush()
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            password.fill('\u0000')
            encrypted.fill(0)
        }
    }

    fun readEncrypted(uri: Uri, password: CharArray): ByteArray {
        var bytes = ByteArray(0)
        return try {
            bytes = resolver.openInputStream(uri)?.use { input ->
                readBoundedBytes(input, maxMemoryVaultBytes)
            } ?: error("Cannot open vault source")
            CryptoVaultEngine.decryptAny(bytes, password)
        } finally {
            password.fill('\u0000')
            bytes.fill(0)
        }
    }

    /**
     * Encrypts [input] into a temporary file inside an app-private directory before opening [uri]
     * in truncate mode (`"wt"`), preventing partial ciphertext from replacing an existing vault
     * when encryption fails. Deletes the staging file and wipes [password] in `finally`.
     *
     * Callers must supply an app-private directory (for example `context.cacheDir` or a dedicated
     * subdirectory) via the [stagingDir] constructor parameter or [targetStagingDir]. Ambient
     * `java.io.tmpdir` is intentionally never used.
     */
    fun writeEncryptedStream(
        uri: Uri,
        input: InputStream,
        password: CharArray,
        targetStagingDir: File? = stagingDir
    ): Boolean {
        val dir = targetStagingDir ?: run {
            password.fill('\u0000')
            throw IllegalStateException(
                "App-private stagingDir is required for writeEncryptedStream"
            )
        }
        var tempFile: File? = null
        return try {
            if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory) {
                return false
            }
            if (!dir.isDirectory) {
                return false
            }
            val staged = Files.createTempFile(dir.toPath(), "pharos_vault_", ".tmp").toFile()
            tempFile = staged
            staged.outputStream().buffered(READ_BUFFER_BYTES).use { stagedOut ->
                PharosVaultStream.encryptStream(input, stagedOut, password)
            }
            openTruncatedOutputStream(uri).use { output ->
                staged.inputStream().buffered(READ_BUFFER_BYTES).use { stagedIn ->
                    stagedIn.copyTo(output, READ_BUFFER_BYTES)
                }
                output.flush()
            }
            true
        } catch (_: Exception) {
            false
        } finally {
            password.fill('\u0000')
            tempFile?.let { file ->
                try {
                    if (file.exists()) {
                        file.delete()
                    }
                } catch (_: SecurityException) {
                    // Best-effort cleanup of staging file.
                }
            }
        }
    }

    /**
     * Decrypts a vault stream from [uri] into [output].
     *
     * Because chunks are authenticated incrementally as they are read, callers must pass a
     * temporary sink and discard it if [DecryptionAuthException] is thrown or `false` is
     * returned. Uses [PharosVaultStream.decryptStream] with no plaintext size cap by default.
     */
    fun readEncryptedStream(uri: Uri, output: OutputStream, password: CharArray): Boolean {
        return try {
            val input = resolver.openInputStream(uri) ?: return false
            input.use { stream ->
                PharosVaultStream.decryptStream(stream, output, password)
            }
            true
        } catch (error: DecryptionAuthException) {
            throw error
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        } finally {
            password.fill('\u0000')
        }
    }

    private fun openTruncatedOutputStream(uri: Uri): OutputStream {
        val truncated = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
        return truncated
            ?: resolver.openOutputStream(uri, "w")
            ?: throw IOException("Cannot open vault destination")
    }

    private fun readBoundedBytes(input: InputStream, limitBytes: Int): ByteArray {
        val output = WipableByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        try {
            var totalBytes = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) {
                    break
                }
                totalBytes += read
                if (totalBytes > limitBytes) {
                    throw IllegalStateException(
                        "Vault exceeds in-memory limit ($limitBytes bytes); use readEncryptedStream"
                    )
                }
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        } finally {
            buffer.fill(0)
            output.wipe()
        }
    }

    companion object {
        const val MAX_MEMORY_VAULT_BYTES: Int = 64 * 1024 * 1024
        private const val READ_BUFFER_BYTES = 16 * 1024
    }
}
