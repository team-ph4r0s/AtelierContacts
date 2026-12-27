package team.pharos.sync.oauth

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Pure-Kotlin RFC 7636 PKCE and OAuth CSRF state helpers.
 *
 * Uses [java.util.Base64.getUrlEncoder] (available on API 26+ and standard JVM)
 * so unit tests run locally without Android framework stubs.
 */
object PkceUtils {
    private const val DEFAULT_VERIFIER_BYTES = 32
    private const val MIN_VERIFIER_BYTES = 32
    private const val MAX_VERIFIER_BYTES = 96
    private const val MIN_VERIFIER_LENGTH = 43
    private const val MAX_VERIFIER_LENGTH = 128
    private const val STATE_BYTES = 16

    private val secureRandom = SecureRandom()
    private val urlEncoder = Base64.getUrlEncoder().withoutPadding()
    private val VERIFIER_CHARSET_REGEX = Regex("^[A-Za-z0-9\\-._~]+$")

    /**
     * Generates a cryptographically random RFC 7636 `code_verifier` encoded as
     * unpadded Base64url.
     *
     * [byteLength] must be in 32..96 so the encoded verifier stays within the
     * RFC 7636 length bounds of 43..128 characters.
     */
    fun generateCodeVerifier(byteLength: Int = DEFAULT_VERIFIER_BYTES): String {
        require(byteLength in MIN_VERIFIER_BYTES..MAX_VERIFIER_BYTES) {
            "PKCE verifier byte length must be between $MIN_VERIFIER_BYTES and $MAX_VERIFIER_BYTES"
        }
        val bytes = ByteArray(byteLength)
        return try {
            secureRandom.nextBytes(bytes)
            urlEncoder.encodeToString(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    /**
     * Computes the RFC 7636 S256 `code_challenge` as
     * `BASE64URL-ENCODE(SHA256(ASCII(verifier)))` without padding.
     */
    fun generateCodeChallenge(verifier: String): String {
        require(verifier.length in MIN_VERIFIER_LENGTH..MAX_VERIFIER_LENGTH) {
            "PKCE verifier length must be between $MIN_VERIFIER_LENGTH and $MAX_VERIFIER_LENGTH"
        }
        require(VERIFIER_CHARSET_REGEX.matches(verifier)) {
            "PKCE verifier contains characters outside RFC 7636 unreserved set"
        }
        val verifierBytes = verifier.toByteArray(StandardCharsets.US_ASCII)
        val digest = try {
            MessageDigest.getInstance("SHA-256").digest(verifierBytes)
        } finally {
            verifierBytes.fill(0)
        }
        return urlEncoder.encodeToString(digest)
    }

    /**
     * Generates a 128-bit cryptographically random OAuth `state` parameter
     * for CSRF protection.
     */
    fun generateState(): String {
        val bytes = ByteArray(STATE_BYTES)
        return try {
            secureRandom.nextBytes(bytes)
            urlEncoder.encodeToString(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    /**
     * Compares two strings in constant time with respect to their content via
     * [MessageDigest.isEqual].
     */
    fun constantTimeEquals(a: String, b: String): Boolean {
        val aBytes = a.toByteArray(StandardCharsets.UTF_8)
        val bBytes = b.toByteArray(StandardCharsets.UTF_8)
        return try {
            MessageDigest.isEqual(aBytes, bBytes)
        } finally {
            aBytes.fill(0)
            bBytes.fill(0)
        }
    }
}
