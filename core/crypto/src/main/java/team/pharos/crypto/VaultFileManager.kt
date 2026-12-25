package team.pharos.crypto

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class VaultFileManager(
    private val resolver: ContentResolver,
    private val maxMemoryVaultBytes: Int = MAX_MEMORY_VAULT_BYTES
) {
    init {
        require(maxMemoryVaultBytes > 0) { "maxMemoryVaultBytes must be positive" }
    }

    fun writeEncrypted(uri: Uri, payload: ByteArray, password: CharArray): Boolean {
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                output.write(CryptoVaultEngine.encrypt(payload, password))
            } ?: error("Cannot open vault destination")
            true
        } catch (_: Exception) {
            false
        } finally {
            password.fill('\u0000')
        }
    }

    fun readEncrypted(uri: Uri, password: CharArray): ByteArray {
        return try {
            val bytes = resolver.openInputStream(uri)?.use { input ->
                readBoundedBytes(input, maxMemoryVaultBytes)
            } ?: error("Cannot open vault source")
            CryptoVaultEngine.decryptAny(bytes, password)
        } finally {
            password.fill('\u0000')
        }
    }

    fun writeEncryptedStream(uri: Uri, input: InputStream, password: CharArray): Boolean {
        return try {
            resolver.openOutputStream(uri)?.use { output ->
                PharosVaultStream.encryptStream(input, output, password)
            } ?: error("Cannot open vault destination")
            true
        } catch (_: Exception) {
            false
        } finally {
            password.fill('\u0000')
        }
    }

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

    private fun readBoundedBytes(input: InputStream, limitBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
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
    }

    companion object {
        const val MAX_MEMORY_VAULT_BYTES: Int = 64 * 1024 * 1024
        private const val READ_BUFFER_BYTES = 16 * 1024
    }
}
