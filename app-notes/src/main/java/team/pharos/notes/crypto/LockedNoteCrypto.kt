package team.pharos.notes.crypto

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import team.pharos.crypto.CryptoVaultEngine
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.KeystoreKeyInvalidatedException
import team.pharos.crypto.PharosVaultStream

object LockedNoteCrypto {
    const val MIN_PASSPHRASE_LENGTH = 4

    /**
     * Encrypts [plaintext] into an authenticated `PHAR02` (AES-256-GCM) vault container.
     *
     * Copies [passphrase] internally so the caller's array is never mutated; temporary
     * plaintext bytes and the internal passphrase copy are zeroized in `finally`.
     * Throws [IllegalArgumentException] for empty, blank, zeroed, or too-short passphrases
     * and [KeystoreKeyInvalidatedException] if a backing keystore key is invalidated.
     */
    fun encryptBody(plaintext: String, passphrase: CharArray): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        require(passphrase.any { it != '\u0000' && !it.isWhitespace() }) {
            "Passphrase must not be blank or cleared"
        }
        val passphraseCopy = passphrase.copyOf()
        val plaintextBytes = plaintext.toByteArray(Charsets.UTF_8)
        return try {
            val encrypted = PharosVaultStream.encryptBytes(plaintextBytes, passphraseCopy)
            if (encrypted.isEmpty() || !CryptoVaultEngine.isPhar02(encrypted)) {
                throw IllegalStateException("Encryption did not produce a valid AEAD container")
            }
            encrypted
        } catch (error: KeystoreKeyInvalidatedException) {
            throw KeystoreKeyInvalidatedException(
                "Device encryption key was invalidated. Existing locked note data was preserved; re-authenticate or restore from backup.",
                error,
            )
        } finally {
            plaintextBytes.fill(0)
            wipeChars(passphraseCopy)
        }
    }

    /**
     * Decrypts an authenticated `PHAR02` or legacy `ATEL01` note payload.
     *
     * Strictly rejects empty payloads, unrecognized/unauthenticated headers (no plaintext
     * fallback), and empty/cleared passphrases. Zeroizes the internal passphrase copy and
     * temporary decrypted byte/char buffers in `finally`.
     */
    fun decryptBody(payload: ByteArray, passphrase: CharArray): String {
        require(payload.isNotEmpty()) { "Encrypted payload is empty" }
        require(passphrase.isNotEmpty() && passphrase.any { it != '\u0000' }) {
            "Passphrase must not be empty or cleared"
        }
        if (!CryptoVaultEngine.isPhar02(payload) && !CryptoVaultEngine.isAtel01(payload)) {
            throw DecryptionAuthException("Unsupported or unauthenticated note payload format")
        }
        val passphraseCopy = passphrase.copyOf()
        var decryptedBytes = ByteArray(0)
        return try {
            decryptedBytes = PharosVaultStream.decryptBytes(payload, passphraseCopy)
            decodeUtf8Strict(decryptedBytes)
        } catch (error: KeystoreKeyInvalidatedException) {
            throw KeystoreKeyInvalidatedException(
                "Device encryption key was invalidated. Locked note data could not be decrypted and was not modified.",
                error,
            )
        } catch (error: DecryptionAuthException) {
            throw error
        } finally {
            decryptedBytes.fill(0)
            wipeChars(passphraseCopy)
        }
    }

    fun wipeChars(chars: CharArray) {
        chars.fill('\u0000')
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        var decoded: CharBuffer? = null
        return try {
            decoded = decoder.decode(ByteBuffer.wrap(bytes))
            decoded.toString()
        } catch (error: CharacterCodingException) {
            throw DecryptionAuthException("Decrypted note payload is not valid UTF-8", error)
        } finally {
            val buffer = decoded
            if (buffer != null && buffer.hasArray()) {
                wipeChars(buffer.array())
            }
        }
    }
}
