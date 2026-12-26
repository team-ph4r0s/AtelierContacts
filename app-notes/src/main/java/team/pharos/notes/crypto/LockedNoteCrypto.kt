package team.pharos.notes.crypto

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.PharosVaultStream

object LockedNoteCrypto {
    const val MIN_PASSPHRASE_LENGTH = 4

    fun encryptBody(plaintext: String, passphrase: CharArray): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        val passphraseCopy = passphrase.copyOf()
        val plaintextBytes = plaintext.toByteArray(Charsets.UTF_8)
        return try {
            PharosVaultStream.encryptBytes(plaintextBytes, passphraseCopy)
        } finally {
            plaintextBytes.fill(0)
            wipeChars(passphraseCopy)
        }
    }

    fun decryptBody(payload: ByteArray, passphrase: CharArray): String {
        require(payload.isNotEmpty()) { "Encrypted payload is empty" }
        val passphraseCopy = passphrase.copyOf()
        var decryptedBytes = ByteArray(0)
        return try {
            decryptedBytes = PharosVaultStream.decryptBytes(payload, passphraseCopy)
            decodeUtf8Strict(decryptedBytes)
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
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (error: CharacterCodingException) {
            throw DecryptionAuthException("Decrypted note payload is not valid UTF-8", error)
        }
    }
}
