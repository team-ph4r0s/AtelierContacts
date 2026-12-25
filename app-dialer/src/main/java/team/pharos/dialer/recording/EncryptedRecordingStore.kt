package team.pharos.dialer.recording

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.SecureRandom
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.KeystoreKeyManager
import team.pharos.crypto.PharosVaultStream
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.data.PharosDialerDatabase

/**
 * Pure-Kotlin helper delegating to [PharosVaultStream] (`PHAR02`) for streaming
 * encryption and JVM unit test verification.
 */
internal fun encryptStreamBytes(plain: ByteArray, passphrase: CharArray): ByteArray =
    PharosVaultStream.encryptBytes(plain, passphrase)

/**
 * Pure-Kotlin helper delegating to [PharosVaultStream] (`PHAR02`) for streaming
 * decryption and JVM unit test verification.
 */
internal fun decryptStreamBytes(cipher: ByteArray, passphrase: CharArray): ByteArray =
    PharosVaultStream.decryptBytes(cipher, passphrase)

/**
 * Encrypted local vault for completed call recordings.
 *
 * Recordings are sealed as `PHAR02` chunked AES-256-GCM containers under
 * `filesDir/recordings/<uuid>.phrec` using a 32-byte random master key wrapped
 * by Android Keystore (`AES/GCM/NoPadding`). Raw key material is never persisted
 * in plaintext preferences.
 */
class EncryptedRecordingStore(
    context: Context,
    private val keyManager: KeystoreKeyManager = KeystoreKeyManager(keyAlias = KEYSTORE_ALIAS)
) {
    private val appContext: Context = context.applicationContext ?: context
    private val keyLock = Any()
    private val secureRandom = SecureRandom()

    private val preferences: SharedPreferences by lazy {
        appContext.getSharedPreferences(KEY_PREFS_NAME, Context.MODE_PRIVATE)
    }

    private val recordingsDir: File
        get() = File(appContext.filesDir, RECORDINGS_DIR_NAME)

    suspend fun sealAndSave(
        tempFile: File,
        phoneNumber: String,
        contactName: String,
        direction: String,
        startedAtMillis: Long,
        durationMs: Long,
        format: RecordingFormat,
        tierUsed: RecordingTier,
        waveformPeaks: List<Float>
    ): Result<CallRecordingEntity> = withContext(Dispatchers.IO) {
        var stagingFile: File? = null
        var destFile: File? = null
        try {
            if (!tempFile.exists() || !tempFile.isFile || !tempFile.canRead()) {
                return@withContext Result.failure(
                    FileNotFoundException("Temporary recording file is missing or unreadable")
                )
            }
            if (tempFile.length() <= 0L) {
                return@withContext Result.failure(
                    IllegalStateException("Temporary recording file is empty")
                )
            }

            val dir = ensureDirectory(recordingsDir)
            val id = UUID.randomUUID().toString()
            val staging = File(dir, "$id$RECORDING_EXTENSION$STAGING_SUFFIX").also {
                stagingFile = it
            }
            val target = File(dir, "$id$RECORDING_EXTENSION").also {
                destFile = it
            }

            val passphrase = loadOrCreateMasterKeyPassphrase()
            try {
                BufferedInputStream(FileInputStream(tempFile), IO_BUFFER_BYTES).use { input ->
                    BufferedOutputStream(FileOutputStream(staging), IO_BUFFER_BYTES).use { output ->
                        PharosVaultStream.encryptStream(input, output, passphrase)
                    }
                }
            } finally {
                passphrase.fill('\u0000')
            }

            if (!staging.renameTo(target)) {
                throw IOException("Failed to finalize encrypted recording file")
            }
            stagingFile = null

            val entity = CallRecordingEntity(
                phoneNumber = phoneNumber,
                contactName = contactName,
                direction = direction,
                startedAtMillis = startedAtMillis,
                durationMs = durationMs.coerceAtLeast(0L),
                format = format.name,
                tierUsed = tierUsed.name,
                encryptedFilePath = target.canonicalPath,
                fileSizeBytes = target.length(),
                waveformPeaks = WaveformSampler.encodePeaks(waveformPeaks)
            )
            val insertedId = PharosDialerDatabase.getInstance(appContext)
                .dialerDao()
                .insertRecording(entity)
            Result.success(entity.copy(id = insertedId))
        } catch (cancelled: CancellationException) {
            stagingFile?.let(::wipeTempFile)
            destFile?.let(::wipeTempFile)
            throw cancelled
        } catch (error: Exception) {
            stagingFile?.let(::wipeTempFile)
            destFile?.let(::wipeTempFile)
            Result.failure(error)
        } finally {
            wipeTempFile(tempFile)
        }
    }

    suspend fun decryptToTempFile(
        entity: CallRecordingEntity,
        targetDir: File = File(appContext.cacheDir, DEFAULT_PLAYBACK_DIR_NAME)
    ): Result<File> = withContext(Dispatchers.IO) {
        var outputFile: File? = null
        try {
            val sourceFile = resolveSafeRecordingFile(entity.encryptedFilePath)
                ?: return@withContext Result.failure(
                    SecurityException("Recording path is outside the recordings vault")
                )
            if (!sourceFile.exists() || !sourceFile.isFile || !sourceFile.canRead()) {
                return@withContext Result.failure(
                    FileNotFoundException("Encrypted recording file not found")
                )
            }

            val dir = ensureDirectory(targetDir)
            val extension = resolveFormatExtension(entity.format)
            val target = File(dir, "${UUID.randomUUID()}.$extension").also {
                outputFile = it
            }

            val passphrase = loadMasterKeyPassphrase()
                ?: return@withContext Result.failure(
                    DecryptionAuthException("Recording vault master key is unavailable")
                )
            try {
                BufferedInputStream(FileInputStream(sourceFile), IO_BUFFER_BYTES).use { input ->
                    BufferedOutputStream(FileOutputStream(target), IO_BUFFER_BYTES).use { output ->
                        PharosVaultStream.decryptStream(input, output, passphrase)
                    }
                }
            } finally {
                passphrase.fill('\u0000')
            }

            Result.success(target)
        } catch (cancelled: CancellationException) {
            outputFile?.let(::wipeTempFile)
            throw cancelled
        } catch (error: Exception) {
            outputFile?.let(::wipeTempFile)
            Result.failure(error)
        }
    }

    suspend fun deleteRecording(entity: CallRecordingEntity): Boolean = withContext(Dispatchers.IO) {
        val safeFile = resolveSafeRecordingFile(entity.encryptedFilePath)
        val fileDeleted = if (safeFile != null && safeFile.exists()) {
            wipeAndDelete(safeFile)
        } else {
            false
        }
        val deletedRows = PharosDialerDatabase.getInstance(appContext)
            .dialerDao()
            .deleteRecording(entity.id)
        if (safeFile == null) {
            false
        } else {
            fileDeleted || deletedRows > 0
        }
    }

    suspend fun purgeExpired(retentionDays: Int): Int {
        if (retentionDays <= 0) return 0
        if (retentionDays.toLong() > Long.MAX_VALUE / MILLIS_PER_DAY) return 0

        return withContext(Dispatchers.IO) {
            val cutoffMillis = (System.currentTimeMillis() - retentionDays.toLong() * MILLIS_PER_DAY)
                .coerceAtLeast(0L)
            val dao = PharosDialerDatabase.getInstance(appContext).dialerDao()
            val expired = dao.getRecordingsOlderThan(cutoffMillis)
            if (expired.isEmpty()) return@withContext 0

            var purgedCount = 0
            for (entity in expired) {
                val safeFile = resolveSafeRecordingFile(entity.encryptedFilePath)
                if (safeFile != null && safeFile.exists()) {
                    wipeAndDelete(safeFile)
                }
                val deletedRows = dao.deleteRecording(entity.id)
                if (deletedRows > 0) {
                    purgedCount += 1
                }
            }
            purgedCount
        }
    }

    fun wipeTempFile(file: File?) {
        if (file == null) return
        try {
            if (!file.exists()) return
            if (file.isFile) {
                overwriteLeadingBytesWithZeros(file)
            }
        } catch (_: Exception) {
            // Best-effort overwrite; proceed to delete below.
        } finally {
            try {
                if (file.exists()) {
                    file.delete()
                }
            } catch (_: Exception) {
                // Never throw from wipeTempFile.
            }
        }
    }

    private fun wipeAndDelete(file: File): Boolean {
        wipeTempFile(file)
        return try {
            !file.exists()
        } catch (_: Exception) {
            false
        }
    }

    private fun overwriteLeadingBytesWithZeros(file: File) {
        val targetBytes = file.length().coerceAtMost(MAX_WIPE_BYTES)
        if (targetBytes <= 0L) return

        val zeros = ByteArray(WIPE_BUFFER_BYTES)
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0L)
            var remaining = targetBytes
            while (remaining > 0L) {
                val chunk = remaining.coerceAtMost(zeros.size.toLong()).toInt()
                raf.write(zeros, 0, chunk)
                remaining -= chunk.toLong()
            }
            try {
                raf.fd.sync()
            } catch (_: IOException) {
                // Sync failure should not block deletion.
            }
        }
    }

    private fun loadOrCreateMasterKeyPassphrase(): CharArray = synchronized(keyLock) {
        loadMasterKeyPassphraseLocked() ?: createAndPersistMasterKeyPassphraseLocked()
    }

    private fun loadMasterKeyPassphrase(): CharArray? = synchronized(keyLock) {
        loadMasterKeyPassphraseLocked()
    }

    private fun loadMasterKeyPassphraseLocked(): CharArray? {
        val encoded = preferences.getString(WRAPPED_KEY_PREF, null) ?: return null
        val wrappedBlob = try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (error: IllegalArgumentException) {
            throw DecryptionAuthException("Stored recording master key is malformed", error)
        }

        var rawKey = ByteArray(0)
        return try {
            rawKey = keyManager.decrypt(wrappedBlob, KEY_AAD_BYTES)
            if (rawKey.size != MASTER_KEY_BYTES) {
                throw DecryptionAuthException("Stored recording master key has unexpected length")
            }
            encodeHexChars(rawKey)
        } finally {
            rawKey.fill(0)
            wrappedBlob.fill(0)
        }
    }

    private fun createAndPersistMasterKeyPassphraseLocked(): CharArray {
        val rawKey = ByteArray(MASTER_KEY_BYTES)
        var wrappedBlob = ByteArray(0)
        return try {
            secureRandom.nextBytes(rawKey)
            wrappedBlob = keyManager.encrypt(rawKey, KEY_AAD_BYTES)
            val encoded = Base64.encodeToString(wrappedBlob, Base64.NO_WRAP)
            val committed = preferences.edit()
                .putString(WRAPPED_KEY_PREF, encoded)
                .commit()
            if (!committed) {
                throw IOException("Failed to persist wrapped recording master key")
            }
            encodeHexChars(rawKey)
        } finally {
            rawKey.fill(0)
            wrappedBlob.fill(0)
        }
    }

    private fun resolveSafeRecordingFile(encryptedFilePath: String): File? {
        if (encryptedFilePath.isBlank()) return null
        return try {
            val baseDir = recordingsDir.canonicalFile
            val candidate = File(encryptedFilePath).canonicalFile
            val basePath = baseDir.path
            val requiredPrefix = if (basePath.endsWith(File.separator)) {
                basePath
            } else {
                basePath + File.separator
            }
            if (!candidate.path.startsWith(requiredPrefix)) return null
            if (candidate.parentFile?.canonicalFile != baseDir) return null
            if (!candidate.name.endsWith(RECORDING_EXTENSION)) return null
            candidate
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private fun ensureDirectory(dir: File): File {
        if (dir.exists()) {
            if (!dir.isDirectory) {
                throw IOException("Target path is not a directory: ${dir.name}")
            }
            return dir
        }
        if (!dir.mkdirs() && !dir.isDirectory) {
            throw IOException("Unable to create directory: ${dir.name}")
        }
        return dir
    }

    private fun resolveFormatExtension(rawFormat: String): String {
        val trimmed = rawFormat.trim()
        val matched = RecordingFormat.entries.firstOrNull {
            it.name.equals(trimmed, ignoreCase = true) ||
                it.extension.equals(trimmed, ignoreCase = true)
        }
        return matched?.extension ?: RecordingFormat.M4A.extension
    }

    private fun encodeHexChars(bytes: ByteArray): CharArray {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX_DIGITS[value ushr 4]
            chars[i * 2 + 1] = HEX_DIGITS[value and 0x0F]
        }
        return chars
    }

    companion object {
        const val KEYSTORE_ALIAS = "team.pharos.dialer.recordings.master_key"
        const val RECORDINGS_DIR_NAME = "recordings"
        const val DEFAULT_PLAYBACK_DIR_NAME = "playback"
        const val RECORDING_EXTENSION = ".phrec"

        private const val KEY_PREFS_NAME = "pharos_recording_keys"
        private const val WRAPPED_KEY_PREF = "wrapped_master_key"
        private const val STAGING_SUFFIX = ".tmp"
        private const val MASTER_KEY_BYTES = 32
        private const val IO_BUFFER_BYTES = 64 * 1024
        private const val WIPE_BUFFER_BYTES = 64 * 1024
        private const val MAX_WIPE_BYTES = 1024L * 1024L
        private const val MILLIS_PER_DAY = 86_400_000L
        private val KEY_AAD_BYTES = "team.pharos.dialer.recordings.master_key.v1"
            .toByteArray(Charsets.UTF_8)
        private val HEX_DIGITS = charArrayOf(
            '0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'
        )
    }
}
