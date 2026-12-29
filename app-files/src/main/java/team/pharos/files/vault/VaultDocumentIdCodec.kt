package team.pharos.files.vault

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Decoded stateless reference to a node inside a sharded directory vault.
 */
sealed interface VaultDocumentRef {
    val vaultId: String

    data class Root(
        override val vaultId: String
    ) : VaultDocumentRef {
        init {
            VaultDocumentIdCodec.validateVaultId(vaultId)
        }
    }

    data class Directory(
        override val vaultId: String,
        val dirId: String,
        val parentDirId: String,
        val name: String
    ) : VaultDocumentRef {
        init {
            VaultDocumentIdCodec.validateVaultId(vaultId)
            VaultDocumentIdCodec.validateDirId(dirId, allowRoot = false)
            VaultDocumentIdCodec.validateDirId(parentDirId, allowRoot = true)
            VaultDocumentIdCodec.validateName(name)
        }
    }

    data class FileNode(
        override val vaultId: String,
        val parentDirId: String,
        val name: String
    ) : VaultDocumentRef {
        init {
            VaultDocumentIdCodec.validateVaultId(vaultId)
            VaultDocumentIdCodec.validateDirId(parentDirId, allowRoot = true)
            VaultDocumentIdCodec.validateName(name)
        }
    }
}

/**
 * Pure-JVM stateless codec for DocumentsProvider document identifiers backed by sharded vaults.
 *
 * Wire formats:
 * - Root: `"r:<vaultId>"`
 * - Directory: `"d:<vaultId>:<dirId>:<parentDirId>:<urlSafeB64NoPad(name)>"`
 * - File: `"f:<vaultId>:<parentDirId>:<urlSafeB64NoPad(name)>"`
 */
object VaultDocumentIdCodec {
    const val MAX_DOCUMENT_ID_LENGTH = 1024

    private const val MAX_VAULT_ID_LENGTH = 128
    private const val MAX_DIR_ID_LENGTH = 128
    private const val MAX_NAME_UTF8_BYTES = 255
    private const val MAX_ENCODED_NAME_LENGTH = (MAX_NAME_UTF8_BYTES * 4 + 2) / 3

    private const val PREFIX_ROOT = "r"
    private const val PREFIX_DIRECTORY = "d"
    private const val PREFIX_FILE = "f"
    private const val DELIMITER = ':'

    private val urlEncoder: Base64.Encoder = Base64.getUrlEncoder().withoutPadding()
    private val urlDecoder: Base64.Decoder = Base64.getUrlDecoder()

    fun encodeRoot(vaultId: String): String {
        validateVaultId(vaultId)
        val encoded = "$PREFIX_ROOT$DELIMITER$vaultId"
        require(encoded.length <= MAX_DOCUMENT_ID_LENGTH) {
            "Document id exceeds maximum length of $MAX_DOCUMENT_ID_LENGTH"
        }
        return encoded
    }

    fun encodeDirectory(
        vaultId: String,
        dirId: String,
        parentDirId: String,
        name: String
    ): String {
        validateVaultId(vaultId)
        validateDirId(dirId, allowRoot = false)
        validateDirId(parentDirId, allowRoot = true)
        val encodedName = encodeName(name)
        val encoded =
            "$PREFIX_DIRECTORY$DELIMITER$vaultId$DELIMITER$dirId$DELIMITER$parentDirId$DELIMITER$encodedName"
        require(encoded.length <= MAX_DOCUMENT_ID_LENGTH) {
            "Document id exceeds maximum length of $MAX_DOCUMENT_ID_LENGTH"
        }
        return encoded
    }

    fun encodeFile(
        vaultId: String,
        parentDirId: String,
        name: String
    ): String {
        validateVaultId(vaultId)
        validateDirId(parentDirId, allowRoot = true)
        val encodedName = encodeName(name)
        val encoded = "$PREFIX_FILE$DELIMITER$vaultId$DELIMITER$parentDirId$DELIMITER$encodedName"
        require(encoded.length <= MAX_DOCUMENT_ID_LENGTH) {
            "Document id exceeds maximum length of $MAX_DOCUMENT_ID_LENGTH"
        }
        return encoded
    }

    fun decode(documentId: String): VaultDocumentRef {
        require(documentId.isNotBlank()) { "Document id must not be blank" }
        require(documentId.length <= MAX_DOCUMENT_ID_LENGTH) {
            "Document id exceeds maximum length of $MAX_DOCUMENT_ID_LENGTH"
        }
        val parts = documentId.split(DELIMITER)
        return when (parts[0]) {
            PREFIX_ROOT -> decodeRoot(parts)
            PREFIX_DIRECTORY -> decodeDirectory(parts)
            PREFIX_FILE -> decodeFile(parts)
            else -> throw IllegalArgumentException("Unsupported document id prefix")
        }
    }

    private fun decodeRoot(parts: List<String>): VaultDocumentRef.Root {
        require(parts.size == 2) { "Invalid root document id format" }
        val vaultId = parts[1]
        validateVaultId(vaultId)
        return VaultDocumentRef.Root(vaultId = vaultId)
    }

    private fun decodeDirectory(parts: List<String>): VaultDocumentRef.Directory {
        require(parts.size == 5) { "Invalid directory document id format" }
        val vaultId = parts[1]
        val dirId = parts[2]
        val parentDirId = parts[3]
        validateVaultId(vaultId)
        validateDirId(dirId, allowRoot = false)
        validateDirId(parentDirId, allowRoot = true)
        val name = decodeName(parts[4])
        return VaultDocumentRef.Directory(
            vaultId = vaultId,
            dirId = dirId,
            parentDirId = parentDirId,
            name = name
        )
    }

    private fun decodeFile(parts: List<String>): VaultDocumentRef.FileNode {
        require(parts.size == 4) { "Invalid file document id format" }
        val vaultId = parts[1]
        val parentDirId = parts[2]
        validateVaultId(vaultId)
        validateDirId(parentDirId, allowRoot = true)
        val name = decodeName(parts[3])
        return VaultDocumentRef.FileNode(
            vaultId = vaultId,
            parentDirId = parentDirId,
            name = name
        )
    }

    private fun encodeName(name: String): String {
        val utf8Bytes = validateAndEncodeNameBytes(name)
        return try {
            urlEncoder.encodeToString(utf8Bytes)
        } finally {
            utf8Bytes.fill(0)
        }
    }

    private fun decodeName(encodedName: String): String {
        require(encodedName.isNotEmpty()) { "Encoded name segment must not be empty" }
        require(encodedName.length <= MAX_ENCODED_NAME_LENGTH) {
            "Encoded name segment exceeds maximum length"
        }
        require(isCanonicalUrlSafeBase64Chars(encodedName)) {
            "Encoded name segment contains invalid Base64 characters"
        }
        val decodedBytes = try {
            urlDecoder.decode(encodedName)
        } catch (error: IllegalArgumentException) {
            throw IllegalArgumentException("Malformed Base64 name segment", error)
        }
        return try {
            require(decodedBytes.isNotEmpty() && decodedBytes.size <= MAX_NAME_UTF8_BYTES) {
                "Decoded name exceeds allowed UTF-8 byte length"
            }
            require(urlEncoder.encodeToString(decodedBytes) == encodedName) {
                "Encoded name segment is not canonical URL-safe Base64"
            }
            val name = decodeStrictUtf8(decodedBytes)
            validateNameChars(name)
            name
        } finally {
            decodedBytes.fill(0)
        }
    }

    internal fun validateVaultId(vaultId: String) {
        require(vaultId.isNotBlank()) { "Vault id must not be blank" }
        require(vaultId.length <= MAX_VAULT_ID_LENGTH) {
            "Vault id exceeds maximum length of $MAX_VAULT_ID_LENGTH"
        }
        require(vaultId != "." && vaultId != "..") { "Invalid vault id" }
        for (ch in vaultId) {
            require(
                !ch.isISOControl() &&
                    ch != DELIMITER &&
                    ch != '/' &&
                    ch != '\\' &&
                    ch != '|'
            ) {
                "Vault id contains disallowed character"
            }
        }
    }

    internal fun validateDirId(dirId: String, allowRoot: Boolean) {
        if (dirId.isEmpty()) {
            require(allowRoot) { "Directory id must not be empty" }
            return
        }
        require(dirId.isNotBlank()) { "Directory id must not be blank" }
        require(dirId.length <= MAX_DIR_ID_LENGTH) {
            "Directory id exceeds maximum length of $MAX_DIR_ID_LENGTH"
        }
        require(dirId != "." && dirId != "..") { "Invalid directory id" }
        for (ch in dirId) {
            require(
                !ch.isISOControl() &&
                    ch != DELIMITER &&
                    ch != '/' &&
                    ch != '\\' &&
                    ch != '|'
            ) {
                "Directory id contains disallowed character"
            }
        }
    }

    internal fun validateName(name: String) {
        val utf8Bytes = validateAndEncodeNameBytes(name)
        utf8Bytes.fill(0)
    }

    private fun validateAndEncodeNameBytes(name: String): ByteArray {
        validateNameChars(name)
        val utf8Bytes = encodeStrictUtf8(name)
        if (utf8Bytes.size > MAX_NAME_UTF8_BYTES) {
            utf8Bytes.fill(0)
            throw IllegalArgumentException(
                "Node name exceeds maximum length of $MAX_NAME_UTF8_BYTES UTF-8 bytes"
            )
        }
        return utf8Bytes
    }

    private fun validateNameChars(name: String) {
        require(name.isNotBlank()) { "Node name must not be blank" }
        require(name != "." && name != "..") { "Invalid node name" }
        for (ch in name) {
            require(ch != '/' && ch != '\\' && ch != '\u0000') {
                "Node name contains disallowed character"
            }
        }
    }

    private fun isCanonicalUrlSafeBase64Chars(value: String): Boolean {
        for (ch in value) {
            val valid = (ch in 'A'..'Z') ||
                (ch in 'a'..'z') ||
                (ch in '0'..'9') ||
                ch == '-' ||
                ch == '_'
            if (!valid) return false
        }
        return true
    }

    private fun encodeStrictUtf8(value: String): ByteArray {
        val encoder = StandardCharsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val buffer = try {
            encoder.encode(CharBuffer.wrap(value))
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("Node name contains invalid Unicode sequence", error)
        }
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        if (buffer.hasArray()) {
            buffer.array().fill(0)
        }
        return bytes
    }

    private fun decodeStrictUtf8(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (error: CharacterCodingException) {
            throw IllegalArgumentException("Invalid UTF-8 in name segment", error)
        }
    }
}
