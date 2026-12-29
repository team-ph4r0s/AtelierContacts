package team.pharos.files.remote

import java.util.Arrays
import java.util.Locale

const val MAX_HOST_LENGTH = 253
const val MAX_PATH_LENGTH = 1024
const val MAX_ID_LENGTH = 128
const val MAX_LABEL_LENGTH = 128
const val MAX_USERNAME_LENGTH = 256
const val MAX_DOMAIN_LENGTH = 256
const val MAX_SHARE_NAME_LENGTH = 256
const val MAX_ALGORITHM_LENGTH = 64
const val MAX_FINGERPRINT_LENGTH = 128
const val MAX_PUBLIC_KEY_LENGTH = 8192

private const val MIN_PORT = 1
private const val MAX_PORT = 65535
private const val MAX_IPV6_BODY_LENGTH = 45
private const val MAX_DNS_LABEL_LENGTH = 63

enum class RemoteProtocol(
    val defaultPort: Int,
    val isEncryptedByDefault: Boolean
) {
    SFTP(22, true),
    FTPS_EXPLICIT(21, true),
    FTPS_IMPLICIT(990, true),
    FTP(21, false),
    WEBDAV(443, true),
    SMB(445, true)
}

enum class RemoteAuthMode {
    PASSWORD,
    SSH_KEY,
    BEARER_TOKEN,
    GUEST
}

data class RemoteProfile(
    val id: String,
    val label: String,
    val protocol: RemoteProtocol,
    val host: String,
    val port: Int,
    val basePath: String = "/",
    val username: String = "",
    val authMode: RemoteAuthMode = RemoteAuthMode.PASSWORD,
    val sshKeyId: String? = null,
    val domain: String = "",
    val shareName: String = "",
    val allowPlaintextFtp: Boolean = false,
    val requireSmbEncryption: Boolean = true,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L
)

data class RemoteSecret(
    val password: CharArray? = null,
    val token: CharArray? = null,
    val passphrase: CharArray? = null
) : AutoCloseable {
    fun wipe() {
        password?.let { Arrays.fill(it, '\u0000') }
        token?.let { Arrays.fill(it, '\u0000') }
        passphrase?.let { Arrays.fill(it, '\u0000') }
    }

    override fun close() {
        wipe()
    }

    override fun toString(): String = "[REDACTED]"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteSecret) return false
        return charArrayEquals(password, other.password) &&
            charArrayEquals(token, other.token) &&
            charArrayEquals(passphrase, other.passphrase)
    }

    override fun hashCode(): Int {
        var result = Arrays.hashCode(password)
        result = 31 * result + Arrays.hashCode(token)
        result = 31 * result + Arrays.hashCode(passphrase)
        return result
    }

    private fun charArrayEquals(a: CharArray?, b: CharArray?): Boolean = Arrays.equals(a, b)
}

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAtMillis: Long = 0L
)

data class SshKeyMetadata(
    val id: String,
    val label: String,
    val algorithm: String,
    val fingerprintSha256: String,
    val publicKeyOpenSsh: String,
    val createdAtMillis: Long
)

data class TofuHostKeyEntry(
    val hostKeyId: String,
    val host: String,
    val port: Int,
    val algorithm: String,
    val fingerprintSha256: String,
    val trustedAtMillis: Long
)

sealed class HostKeyVerificationResult {
    object Trusted : HostKeyVerificationResult()

    data class Unknown(
        val host: String,
        val port: Int,
        val algorithm: String,
        val fingerprintSha256: String
    ) : HostKeyVerificationResult()

    data class Mismatch(
        val host: String,
        val port: Int,
        val algorithm: String,
        val expectedFingerprint: String,
        val actualFingerprint: String
    ) : HostKeyVerificationResult()
}

fun validateHost(host: String): String {
    require(host.isNotEmpty()) { "Host must not be empty" }
    require(host.length <= MAX_HOST_LENGTH) { "Host exceeds max length of $MAX_HOST_LENGTH" }
    requireNoControlChars(host, "Host")
    require(host.none { it.isWhitespace() }) { "Host must not contain whitespace" }
    require(!host.contains("://")) { "Host must not include a URI scheme" }
    require(host.none { it == '/' || it == '\\' || it == '?' || it == '#' || it == '@' || it == '%' }) {
        "Host contains forbidden URI delimiter"
    }

    if (host.startsWith('[')) {
        return validateBracketedIpv6(host)
    }

    require(!host.contains(':') && !host.contains('[') && !host.contains(']')) {
        "Host must not include a port or unmatched brackets; bracket IPv6 literals"
    }
    require(!host.startsWith('.') && !host.endsWith('.')) {
        "Host must not start or end with a dot"
    }

    val labels = host.split('.')
    var allDigits = true
    for (label in labels) {
        require(label.isNotEmpty()) { "Host must not contain empty labels" }
        require(label.length <= MAX_DNS_LABEL_LENGTH) { "Host label exceeds $MAX_DNS_LABEL_LENGTH chars" }
        require(!label.startsWith('-') && !label.endsWith('-')) {
            "Host label must not start or end with '-'"
        }
        for (ch in label) {
            val isAlphaNumOrDash = (ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') || ch == '-'
            require(isAlphaNumOrDash) { "Host contains invalid character" }
            if (ch !in '0'..'9') {
                allDigits = false
            }
        }
    }

    if (allDigits && labels.size == 4) {
        for (octet in labels) {
            val value = octet.toIntOrNull()
            require(value != null && value in 0..255) { "IPv4 octet out of range 0..255" }
        }
    }

    return host
}

private fun validateBracketedIpv6(host: String): String {
    require(host.endsWith(']')) { "IPv6 host literal must end with ']'" }
    val body = host.substring(1, host.length - 1)
    require(body.isNotEmpty() && body.length <= MAX_IPV6_BODY_LENGTH) { "IPv6 host literal length is invalid" }
    require(body.contains(':')) { "Bracketed host literal must be an IPv6 address" }
    for (ch in body) {
        val valid = (ch in '0'..'9') || (ch in 'a'..'f') || (ch in 'A'..'F') || ch == ':' || ch == '.'
        require(valid) { "IPv6 host literal contains invalid character" }
    }
    return host
}

fun validatePort(port: Int): Int {
    require(port in MIN_PORT..MAX_PORT) { "Port must be in range $MIN_PORT..$MAX_PORT" }
    return port
}

fun validateBasePath(basePath: String): String {
    requireNoControlChars(basePath, "Base path")
    require(basePath.length <= MAX_PATH_LENGTH) { "Base path exceeds max length of $MAX_PATH_LENGTH" }
    require(!basePath.contains('\\')) { "Base path must not contain backslashes" }

    if (basePath.isEmpty()) {
        return "/"
    }

    require(basePath.startsWith('/')) { "Base path must start with '/'" }

    val lower = basePath.lowercase(Locale.ROOT)
    require(!containsEncodedDotDot(lower)) { "Base path must not contain encoded traversal segments" }

    val segments = basePath.split('/')
    for (segment in segments) {
        require(segment != "..") { "Base path must not contain '..' traversal segments" }
    }

    return basePath
}

private fun containsEncodedDotDot(lowerPath: String): Boolean {
    return lowerPath.contains("/%2e%2e/") ||
        lowerPath.endsWith("/%2e%2e") ||
        lowerPath.contains("/.%2e/") ||
        lowerPath.endsWith("/.%2e") ||
        lowerPath.contains("/%2e./") ||
        lowerPath.endsWith("/%2e.")
}

fun validateProfile(profile: RemoteProfile): RemoteProfile {
    validateIdentifier(profile.id, "Profile id")
    validateTextField(profile.label, "Profile label", MAX_LABEL_LENGTH, allowEmpty = false)
    val validHost = validateHost(profile.host)
    val validPort = validatePort(profile.port)
    val validPath = validateBasePath(profile.basePath)
    validateTextField(profile.username, "Username", MAX_USERNAME_LENGTH, allowEmpty = true)
    validateTextField(profile.domain, "Domain", MAX_DOMAIN_LENGTH, allowEmpty = true)
    validateShareName(profile.shareName)
    require(profile.createdAtMillis >= 0L) { "createdAtMillis must be non-negative" }
    require(profile.updatedAtMillis >= 0L) { "updatedAtMillis must be non-negative" }

    if (profile.sshKeyId != null) {
        validateIdentifier(profile.sshKeyId, "SSH key id")
    }

    if (profile.protocol == RemoteProtocol.FTP) {
        require(profile.allowPlaintextFtp) {
            "Plaintext FTP requires explicit allowPlaintextFtp=true opt-in"
        }
    }

    if (profile.authMode == RemoteAuthMode.SSH_KEY) {
        require(profile.protocol == RemoteProtocol.SFTP) {
            "SSH_KEY auth mode is only supported for SFTP"
        }
        require(!profile.sshKeyId.isNullOrBlank()) {
            "SSH_KEY auth mode requires a non-blank sshKeyId"
        }
    }

    return profile.copy(
        host = validHost,
        port = validPort,
        basePath = validPath
    )
}

fun validateSshKeyMetadata(key: SshKeyMetadata): SshKeyMetadata {
    validateIdentifier(key.id, "SSH key id")
    validateTextField(key.label, "SSH key label", MAX_LABEL_LENGTH, allowEmpty = false)
    validateTextField(key.algorithm, "SSH key algorithm", MAX_ALGORITHM_LENGTH, allowEmpty = false)
    validateTextField(key.fingerprintSha256, "SSH key fingerprint", MAX_FINGERPRINT_LENGTH, allowEmpty = false)
    validateTextField(key.publicKeyOpenSsh, "OpenSSH public key", MAX_PUBLIC_KEY_LENGTH, allowEmpty = false)
    require(key.createdAtMillis >= 0L) { "createdAtMillis must be non-negative" }
    return key
}

fun validateTofuHostKeyEntry(entry: TofuHostKeyEntry): TofuHostKeyEntry {
    validateIdentifier(entry.hostKeyId, "Host key id")
    val validHost = validateHost(entry.host)
    val validPort = validatePort(entry.port)
    validateTextField(entry.algorithm, "Host key algorithm", MAX_ALGORITHM_LENGTH, allowEmpty = false)
    validateTextField(entry.fingerprintSha256, "Host key fingerprint", MAX_FINGERPRINT_LENGTH, allowEmpty = false)
    require(entry.trustedAtMillis >= 0L) { "trustedAtMillis must be non-negative" }
    return entry.copy(host = validHost, port = validPort)
}

private fun validateIdentifier(value: String, fieldName: String) {
    require(value.isNotEmpty()) { "$fieldName must not be empty" }
    require(value.length <= MAX_ID_LENGTH) { "$fieldName exceeds max length of $MAX_ID_LENGTH" }
    requireNoControlChars(value, fieldName)
    require(value.none { it.isWhitespace() }) { "$fieldName must not contain whitespace" }
}

private fun validateTextField(value: String, fieldName: String, maxLength: Int, allowEmpty: Boolean) {
    requireNoControlChars(value, fieldName)
    if (!allowEmpty) {
        require(value.isNotBlank()) { "$fieldName must not be blank" }
    }
    require(value.length <= maxLength) { "$fieldName exceeds max length of $maxLength" }
}

private fun validateShareName(shareName: String) {
    validateTextField(shareName, "SMB share name", MAX_SHARE_NAME_LENGTH, allowEmpty = true)
    require(!shareName.contains('/') && !shareName.contains('\\')) {
        "SMB share name must not contain path separators"
    }
    require(shareName != "." && shareName != "..") {
        "SMB share name must not be a traversal segment"
    }
}

private fun requireNoControlChars(value: String, fieldName: String) {
    for (ch in value) {
        require(ch.code >= 0x20 && ch.code != 0x7F) {
            "$fieldName must not contain control characters"
        }
    }
}
