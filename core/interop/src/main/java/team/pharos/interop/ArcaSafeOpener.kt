package team.pharos.interop

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import java.security.MessageDigest
import java.util.Locale

/**
 * Installation and signature-trust status of the Arca viewer app.
 */
sealed interface ArcaInstallStatus {
    data object NotInstalled : ArcaInstallStatus
    data class InstalledOfficial(val versionName: String) : ArcaInstallStatus
    data class InstalledUntrustedSignature(val versionName: String) : ArcaInstallStatus
}

/**
 * Outcome of attempting to open a document URI directly in Arca.
 */
sealed interface ArcaOpenResult {
    data object Opened : ArcaOpenResult
    data object ArcaNotInstalled : ArcaOpenResult
    data object ArcaSignatureUntrusted : ArcaOpenResult
    data object InvalidUri : ArcaOpenResult
    data object LaunchFailed : ArcaOpenResult
}

/**
 * Signature-pinned explicit-intent bridge for handing `content://` URIs to Arca.
 *
 * Fails closed if Arca is missing, multi-signed, or signed by any certificate
 * other than [ARCA_OFFICIAL_CERT_SHA256]. Never invokes `Intent.createChooser`.
 */
object ArcaSafeOpener {
    const val ARCA_PACKAGE_ID = "org.arca.viewer"
    const val ARCA_APP_ID = "arca"
    const val ARCA_OFFICIAL_CERT_SHA256 =
        "3b3b819dea6a02ffdea05ac7ce53df9b2bdf004dac3082c048557383cfaf737e"
    const val ARCA_OFFICIAL_CERT_SHA256_FORMATTED =
        "3B:3B:81:9D:EA:6A:02:FF:DE:A0:5A:C7:CE:53:DF:9B:2B:DF:00:4D:AC:30:82:C0:48:55:73:83:CF:AF:73:7E"
    const val ARCA_GITHUB_RELEASES_URL = "https://github.com/team-ph4r0s/arca/releases"
    const val SUITE_APP_DEEP_LINK_ARCA = "pharos-suite://app/arca"

    private const val DEFAULT_MIME_TYPE = "*/*"
    private const val MAX_MIME_LENGTH = 128
    private const val MAX_RAW_MIME_LENGTH = 512
    private const val MAX_DISPLAY_NAME_LENGTH = 256
    private const val SHA256_ALGORITHM = "SHA-256"

    private val OFFICIAL_CERT_SHA256_BYTES: ByteArray = decodeHexBytes(ARCA_OFFICIAL_CERT_SHA256)

    /**
     * Verifies that exactly one signer digest is present and matches
     * [ARCA_OFFICIAL_CERT_SHA256] in constant time.
     */
    fun verifyOfficialArcaSigner(signerDigestsSha256: List<ByteArray>): Boolean {
        if (signerDigestsSha256.size != 1) return false
        return MessageDigest.isEqual(signerDigestsSha256[0], OFFICIAL_CERT_SHA256_BYTES)
    }

    /**
     * Queries [PackageManager] for [ARCA_PACKAGE_ID] and validates its signing certificate.
     */
    fun inspectArca(context: Context): ArcaInstallStatus {
        val packageInfo = getArcaPackageInfo(context.packageManager)
            ?: return ArcaInstallStatus.NotInstalled
        val versionName = packageInfo.versionName.orEmpty()
        val signatures = extractSingleSignerCertificates(packageInfo)
            ?: return ArcaInstallStatus.InstalledUntrustedSignature(versionName)
        val digests = signatures.map(::sha256Digest)
        return if (verifyOfficialArcaSigner(digests)) {
            ArcaInstallStatus.InstalledOfficial(versionName)
        } else {
            ArcaInstallStatus.InstalledUntrustedSignature(versionName)
        }
    }

    /**
     * Builds an explicit `ACTION_SEND` intent targeting [ARCA_PACKAGE_ID] for a `content://` URI.
     *
     * Returns `null` for any non-`content` scheme or blank authority.
     */
    fun buildArcaSendIntent(
        contentUri: Uri?,
        mimeType: String?,
        displayName: String?
    ): Intent? {
        if (contentUri == null) return null
        if (!isValidArcaContentUri(contentUri.scheme, contentUri.authority, contentUri.toString())) {
            return null
        }

        val safeMime = sanitizeMimeType(mimeType)
        val safeLabel = sanitizeDisplayName(displayName)
        return Intent(Intent.ACTION_SEND).apply {
            setPackage(ARCA_PACKAGE_ID)
            type = safeMime
            putExtra(Intent.EXTRA_STREAM, contentUri)
            clipData = ClipData.newRawUri(safeLabel, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Verifies Arca is installed with the official signing certificate before sending [contentUri].
     */
    fun openInArca(
        context: Context,
        contentUri: Uri?,
        mimeType: String?,
        displayName: String? = null
    ): ArcaOpenResult {
        when (inspectArca(context)) {
            ArcaInstallStatus.NotInstalled -> return ArcaOpenResult.ArcaNotInstalled
            is ArcaInstallStatus.InstalledUntrustedSignature -> {
                return ArcaOpenResult.ArcaSignatureUntrusted
            }
            is ArcaInstallStatus.InstalledOfficial -> Unit
        }

        val intent = buildArcaSendIntent(contentUri, mimeType, displayName)
            ?: return ArcaOpenResult.InvalidUri
        return try {
            context.startActivity(intent)
            ArcaOpenResult.Opened
        } catch (_: ActivityNotFoundException) {
            ArcaOpenResult.LaunchFailed
        } catch (_: SecurityException) {
            ArcaOpenResult.LaunchFailed
        }
    }

    /**
     * Opens Arca's page in Pharos Suite if installed, falling back to [ARCA_GITHUB_RELEASES_URL].
     */
    fun openInstallArcaInSuite(context: Context): Boolean {
        val suiteIntent = Intent(Intent.ACTION_VIEW, Uri.parse(SUITE_APP_DEEP_LINK_ARCA))
            .setPackage(PharosSuiteApps.SUITE.packageId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStartActivity(context, suiteIntent)) {
            return true
        }

        val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(ARCA_GITHUB_RELEASES_URL))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return tryStartActivity(context, browserIntent)
    }

    private val VALID_MIME_TYPE_REGEX = Regex("^[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+$")

    internal fun isValidArcaContentUri(
        scheme: String?,
        authority: String?,
        rawUri: String?
    ): Boolean {
        if (scheme == null || !PharosDeepLinkParser.isAscii(scheme)) return false
        if (!"content".equals(scheme, ignoreCase = true)) return false
        if (authority.isNullOrBlank() || authority != authority.trim()) return false
        if (PharosDeepLinkParser.hasLoneSurrogate(authority)) return false
        if (authority.any { ch ->
                ch.isWhitespace() ||
                    PharosDeepLinkParser.isUnsafeControlOrBidiChar(ch) ||
                    ch == '@' ||
                    ch == '/' ||
                    ch == '\\' ||
                    ch == '?' ||
                    ch == '#'
            }
        ) {
            return false
        }
        if (rawUri.isNullOrBlank()) return false
        if (rawUri.contains('#')) return false
        if (PharosDeepLinkParser.hasLoneSurrogate(rawUri)) return false
        if (rawUri.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)) return false
        return true
    }

    internal fun sanitizeMimeType(mimeType: String?): String {
        if (mimeType.isNullOrEmpty() || mimeType.length > MAX_RAW_MIME_LENGTH) return DEFAULT_MIME_TYPE
        if (PharosDeepLinkParser.hasLoneSurrogate(mimeType)) return DEFAULT_MIME_TYPE
        if (mimeType.any(PharosDeepLinkParser::isUnsafeControlOrBidiChar)) return DEFAULT_MIME_TYPE
        val baseMime = mimeType.substringBefore(';').trim()
        if (baseMime.isEmpty() || baseMime.length > MAX_MIME_LENGTH) return DEFAULT_MIME_TYPE
        return if (VALID_MIME_TYPE_REGEX.matches(baseMime)) {
            baseMime.lowercase(Locale.ROOT)
        } else {
            DEFAULT_MIME_TYPE
        }
    }

    internal fun sanitizeDisplayName(displayName: String?): String? {
        if (displayName.isNullOrEmpty()) return null
        val cleaned = PharosDeepLinkParser.stripControlChars(displayName).trim()
        if (cleaned.isEmpty()) return null
        return truncateSafely(cleaned, MAX_DISPLAY_NAME_LENGTH).trimEnd().takeIf { it.isNotEmpty() }
    }

    internal fun decodeHexBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex string must have even length" }
        return ByteArray(hex.length / 2) { index ->
            val hi = hexDigit(hex[index * 2])
            val lo = hexDigit(hex[index * 2 + 1])
            ((hi shl 4) or lo).toByte()
        }
    }

    @SuppressLint("PackageManagerGetSignatures")
    private fun getArcaPackageInfo(packageManager: PackageManager): PackageInfo? {
        return try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    packageManager.getPackageInfo(
                        ARCA_PACKAGE_ID,
                        PackageManager.PackageInfoFlags.of(
                            PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                        )
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(
                        ARCA_PACKAGE_ID,
                        PackageManager.GET_SIGNING_CERTIFICATES
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(ARCA_PACKAGE_ID, PackageManager.GET_SIGNATURES)
                }
            }
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    private fun extractSingleSignerCertificates(packageInfo: PackageInfo): Array<Signature>? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) return null
            val single = signingInfo.apkContentsSigners?.singleOrNull() ?: return null
            arrayOf(single)
        } else {
            @Suppress("DEPRECATION")
            val single = packageInfo.signatures?.singleOrNull() ?: return null
            arrayOf(single)
        }
    }

    private fun sha256Digest(signature: Signature): ByteArray =
        MessageDigest.getInstance(SHA256_ALGORITHM).digest(signature.toByteArray())

    private fun tryStartActivity(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun hexDigit(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> throw IllegalArgumentException("Invalid hex character: $ch")
    }

    private fun truncateSafely(input: String, maxChars: Int): String {
        if (input.length <= maxChars) return input
        val end = if (maxChars > 0 && Character.isHighSurrogate(input[maxChars - 1])) {
            maxChars - 1
        } else {
            maxChars
        }
        return input.substring(0, end)
    }
}
