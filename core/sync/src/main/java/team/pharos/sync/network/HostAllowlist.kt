package team.pharos.sync.network

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

class HostNotAllowedException(message: String) : SecurityException(message)

class SyncConsentRequiredException(message: String) : SecurityException(message)

/**
 * Strict outbound host and transport scheme allowlist for Pharos sync providers.
 *
 * Only documented HTTPS hosts for configured cloud providers (plus explicitly
 * registered user WebDAV hosts) are permitted. Plaintext HTTP is rejected unless
 * [allowInsecureLocalLan] is explicitly enabled and the target is a private
 * RFC 1918 or loopback address.
 */
class HostAllowlist(
    val allowInsecureLocalLan: Boolean = false,
    initialCustomWebDavHosts: Set<String> = emptySet()
) {
    private val customWebDavHostsRef = AtomicReference<Set<String>>(
        initialCustomWebDavHosts.mapTo(LinkedHashSet()) { normalizeCustomHost(it) }.toSet()
    )

    fun allowCustomWebDavHost(host: String) {
        val normalized = normalizeCustomHost(host)
        while (true) {
            val current = customWebDavHostsRef.get()
            if (normalized in current) return
            val updated = LinkedHashSet(current).apply { add(normalized) }.toSet()
            if (customWebDavHostsRef.compareAndSet(current, updated)) return
        }
    }

    fun removeCustomWebDavHost(host: String) {
        val normalized = normalizeCustomHost(host)
        while (true) {
            val current = customWebDavHostsRef.get()
            if (normalized !in current) return
            val updated = LinkedHashSet(current).apply { remove(normalized) }.toSet()
            if (customWebDavHostsRef.compareAndSet(current, updated)) return
        }
    }

    fun clearCustomWebDavHosts() {
        customWebDavHostsRef.set(emptySet())
    }

    fun customWebDavHosts(): Set<String> = customWebDavHostsRef.get()

    fun isAllowed(url: String, providerType: String? = null): Boolean {
        val uri = parseStrictUri(url) ?: return false
        if (uri.rawUserInfo != null) return false

        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (!isValidHostSyntax(host)) return false

        val hostPermitted = isHostPermitted(host, providerType)
        if (!hostPermitted) return false

        return when (scheme) {
            SCHEME_HTTPS -> true
            SCHEME_HTTP -> allowInsecureLocalLan && isPrivateOrLoopbackHost(host)
            else -> false
        }
    }

    fun requireAllowed(url: String, providerType: String? = null): URI {
        val uri = parseStrictUri(url)
            ?: throw HostNotAllowedException("Malformed outbound URL")
        if (uri.rawUserInfo != null) {
            throw HostNotAllowedException("URL userinfo is not allowed")
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
            ?: throw HostNotAllowedException("Missing URL scheme")
        val host = uri.host?.lowercase(Locale.ROOT)
            ?: throw HostNotAllowedException("Missing URL host")
        if (!isValidHostSyntax(host)) {
            throw HostNotAllowedException("Invalid outbound host")
        }
        if (!isHostPermitted(host, providerType)) {
            throw HostNotAllowedException(
                "Host '$host' is not allowlisted for provider ${providerType ?: "SYNC"}"
            )
        }
        when (scheme) {
            SCHEME_HTTPS -> return uri
            SCHEME_HTTP -> {
                if (allowInsecureLocalLan && isPrivateOrLoopbackHost(host)) {
                    return uri
                }
                throw HostNotAllowedException(
                    "Plaintext HTTP is rejected for host '$host'"
                )
            }
            else -> throw HostNotAllowedException("Unsupported URL scheme '$scheme'")
        }
    }

    private fun isHostPermitted(host: String, providerType: String?): Boolean {
        if (host in DEFAULT_ALLOWED_HOSTS) return true
        if (host in customWebDavHostsRef.get()) return true

        val normalizedProvider = providerType?.trim()?.uppercase(Locale.ROOT)
        if (normalizedProvider == PROVIDER_YANDEX_DISK && isYandexDynamicTransferHost(host)) {
            return true
        }
        return false
    }

    private fun isYandexDynamicTransferHost(host: String): Boolean {
        return YANDEX_DYNAMIC_SUFFIXES.any { suffix ->
            host.length > suffix.length && host.endsWith(suffix)
        }
    }

    companion object {
        private const val SCHEME_HTTPS = "https"
        private const val SCHEME_HTTP = "http"
        private const val PROVIDER_YANDEX_DISK = "YANDEX_DISK"

        val DEFAULT_ALLOWED_HOSTS: Set<String> = setOf(
            // Google OAuth & Drive
            "accounts.google.com",
            "oauth2.googleapis.com",
            "www.googleapis.com",
            // Yandex OAuth & Disk
            "oauth.yandex.com",
            "oauth.yandex.ru",
            "cloud-api.yandex.net",
            "uploader.disk.yandex.net",
            "downloader.disk.yandex.net",
            "downloader.disk.yandex.ru",
            "webdav.yandex.ru"
        )

        private val YANDEX_DYNAMIC_SUFFIXES: List<String> = listOf(
            ".disk.yandex.net",
            ".storage.yandex.net"
        )

        private val HOST_CHAR_REGEX = Regex("^[a-z0-9.-]+$")

        private fun parseStrictUri(url: String): URI? {
            if (url.isBlank()) return null
            return try {
                URI(url)
            } catch (_: URISyntaxException) {
                null
            }
        }

        private fun normalizeCustomHost(rawHost: String): String {
            val trimmed = rawHost.trim().lowercase(Locale.ROOT)
            require(trimmed.isNotEmpty()) { "Custom WebDAV host must not be blank" }
            require("://" !in trimmed && '/' !in trimmed && '@' !in trimmed) {
                "Custom WebDAV host must be a bare hostname or IP without scheme, userinfo, or path"
            }
            require('?' !in trimmed && '#' !in trimmed && '*' !in trimmed) {
                "Custom WebDAV host must not contain query, fragment, or wildcard characters"
            }

            val hostOnly = stripValidatedPort(trimmed)
            require(isValidHostSyntax(hostOnly)) {
                "Invalid custom WebDAV host syntax"
            }
            return hostOnly
        }

        private fun stripValidatedPort(hostAndMaybePort: String): String {
            val colonIndex = hostAndMaybePort.indexOf(':')
            if (colonIndex < 0) return hostAndMaybePort
            require(hostAndMaybePort.indexOf(':', colonIndex + 1) < 0) {
                "Unsupported host/port format"
            }
            val hostPart = hostAndMaybePort.substring(0, colonIndex)
            val portPart = hostAndMaybePort.substring(colonIndex + 1)
            val port = portPart.toIntOrNull()
            require(port != null && port in 1..65535) {
                "Invalid port in custom WebDAV host"
            }
            return hostPart
        }

        private fun isValidHostSyntax(host: String): Boolean {
            if (host.isEmpty() || host.length > 253) return false
            if (!HOST_CHAR_REGEX.matches(host)) return false
            if (host.startsWith('.') || host.endsWith('.') || ".." in host) return false

            val labels = host.split('.')
            return labels.all { label ->
                label.isNotEmpty() &&
                    label.length <= 63 &&
                    !label.startsWith('-') &&
                    !label.endsWith('-')
            }
        }

        fun isPrivateOrLoopbackHost(rawHost: String): Boolean {
            val host = rawHost.trim().lowercase(Locale.ROOT)
            if (host == "localhost") return true

            val octets = parseStrictIpv4(host) ?: return false
            val (first, second, third, fourth) = octets
            return when {
                first == 127 && second == 0 && third == 0 && fourth == 1 -> true
                first == 10 -> true
                first == 192 && second == 168 -> true
                first == 172 && second in 16..31 -> true
                else -> false
            }
        }

        private fun parseStrictIpv4(host: String): List<Int>? {
            val parts = host.split('.')
            if (parts.size != 4) return null

            val values = ArrayList<Int>(4)
            for (part in parts) {
                if (part.isEmpty() || part.length > 3) return null
                if (!part.all { it in '0'..'9' }) return null
                if (part.length > 1 && part.startsWith('0')) return null
                val number = part.toIntOrNull() ?: return null
                if (number !in 0..255) return null
                values.add(number)
            }
            return values
        }
    }
}
