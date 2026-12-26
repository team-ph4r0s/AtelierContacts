package team.pharos.files.remote

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.sync.network.NetworkAuditLogger

class RemoteAuditAdapterTest {

    @Test
    fun recordAlwaysWritesRootPathEvenWhenHostOrOperationContainsSensitivePaths() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 1_700_000_000_000L })

        adapter.record(
            host = "sftp://alice:s3cr3t@NAS.EXAMPLE.COM:22/private/tax_2026.pdf?token=secret#frag",
            protocol = RemoteProtocol.SFTP,
            operation = "DOWNLOAD /private/tax_2026.pdf?token=secret",
            bytesTransferred = 4096L,
            statusCode = 200,
            durationMs = 150L,
            blocked = false,
            errorNote = null
        )

        val entry = logger.entries().single()
        assertEquals("/", entry.sanitizedPath)
        assertEquals("nas.example.com", entry.host)
        assertEquals("UNKNOWN", entry.method)
        assertEquals("SFTP", entry.providerType)
        assertEquals(1_700_000_000_000L, entry.timestampMillis)

        val serialized = entry.toString()
        assertFalse(serialized.contains("tax_2026"))
        assertFalse(serialized.contains("private"))
        assertFalse(serialized.contains("token"))
        assertFalse(serialized.contains("secret"))
        assertFalse(serialized.contains("s3cr3t"))
        assertFalse(serialized.contains("alice"))
    }

    @Test
    fun sanitizeHostForAuditStripsCredentialsPathsQueriesFragmentsControlCharsAndWhitespace() {
        assertEquals(
            "nas.example.com",
            RemoteAuditAdapter.sanitizeHostForAudit(
                "  sftp://alice:p4ssw0rd@NAS.EXAMPLE.COM:2222/private/tax_2026.pdf?token=xyz#section  "
            )
        )
        assertEquals(
            "192.168.1.42",
            RemoteAuditAdapter.sanitizeHostForAudit("user:pass@192.168.1.42:445/share/secret")
        )
        assertEquals(
            "2001:db8::1",
            RemoteAuditAdapter.sanitizeHostForAudit("sftp://bob:pw@[2001:DB8::1]:22/home/bob?k=v")
        )
        assertEquals(
            "2001:db8::1",
            RemoteAuditAdapter.sanitizeHostForAudit("2001:DB8::1")
        )
        assertEquals(
            "nas.local",
            RemoteAuditAdapter.sanitizeHostForAudit("  na\u0000s.local\t\u001F\u007F ")
        )
        assertEquals(
            "host.example",
            RemoteAuditAdapter.sanitizeHostForAudit("host.example\r\nX-Injected: s3cr3t")
        )
        assertEquals(
            "host.example",
            RemoteAuditAdapter.sanitizeHostForAudit("user:pw@host.example/dir?email=alice@other.example")
        )
        assertEquals(
            "host.example",
            RemoteAuditAdapter.sanitizeHostForAudit("host.example\\share\\secret.txt")
        )
    }

    @Test
    fun sanitizeHostForAuditRejectsMissingOrPathOnlyInputsAndCapsLength() {
        assertEquals(RemoteAuditAdapter.INVALID_HOST, RemoteAuditAdapter.sanitizeHostForAudit(""))
        assertEquals(RemoteAuditAdapter.INVALID_HOST, RemoteAuditAdapter.sanitizeHostForAudit("   \r\n\t "))
        assertEquals(RemoteAuditAdapter.INVALID_HOST, RemoteAuditAdapter.sanitizeHostForAudit("alice:s3cr3t@"))
        assertEquals(RemoteAuditAdapter.INVALID_HOST, RemoteAuditAdapter.sanitizeHostForAudit("/private/tax_2026.pdf"))
        assertEquals(RemoteAuditAdapter.INVALID_HOST, RemoteAuditAdapter.sanitizeHostForAudit("...---"))

        val oversized = "a".repeat(200) + ".example.com"
        val sanitized = RemoteAuditAdapter.sanitizeHostForAudit(oversized)
        assertEquals(RemoteAuditAdapter.MAX_AUDIT_HOST_LENGTH, sanitized.length)
        assertTrue(sanitized.all { it == 'a' })
    }

    @Test
    fun sanitizeErrorNoteNeverLeaksExceptionMessages() {
        val ioFailure = IOException("login failed for alice:s3cr3t at /home/alice/id_ed25519")
        val note = RemoteAuditAdapter.sanitizeErrorNote(ioFailure)
        assertEquals("IOException", note)
        assertFalse(note.orEmpty().contains("alice"))
        assertFalse(note.orEmpty().contains("s3cr3t"))
        assertFalse(note.orEmpty().contains("id_ed25519"))
        assertFalse(note.orEmpty().contains("/home"))

        assertEquals(
            "TIMEOUT",
            RemoteAuditAdapter.sanitizeErrorNote(SocketTimeoutException("timeout contacting alice@10.0.0.9"))
        )
        assertEquals(
            "TLS_ERROR",
            RemoteAuditAdapter.sanitizeErrorNote(SSLHandshakeException("cert error on secret.internal"))
        )
        assertEquals(
            "CONNECTION_REFUSED",
            RemoteAuditAdapter.sanitizeErrorNote(ConnectException("refused at /10.0.0.5:22"))
        )
        assertEquals(
            "UNKNOWN_HOST",
            RemoteAuditAdapter.sanitizeErrorNote(UnknownHostException("secret-nas.corp.local"))
        )
        assertEquals(
            "AUTH_FAILED",
            RemoteAuditAdapter.sanitizeErrorNote(AccessDeniedException("/home/alice/id_ed25519"))
        )
        assertEquals(
            "SECURITY_ERROR",
            RemoteAuditAdapter.sanitizeErrorNote(SecurityException("blocked token=xyz"))
        )
        assertEquals(
            "IO_ERROR",
            RemoteAuditAdapter.sanitizeErrorNote(object : IOException("secret message") {})
        )
        assertNull(RemoteAuditAdapter.sanitizeErrorNote(null))
    }

    @Test
    fun sanitizeErrorCodeAllowsSafeTokensAndDropsFreeFormSecrets() {
        assertEquals("AUTH_FAILED", RemoteAuditAdapter.sanitizeErrorCode("AUTH_FAILED"))
        assertEquals("HOST_KEY_MISMATCH", RemoteAuditAdapter.sanitizeErrorCode("HOST_KEY_MISMATCH"))
        assertEquals("TIMEOUT", RemoteAuditAdapter.sanitizeErrorCode("timeout"))
        assertEquals("TLS_ERROR", RemoteAuditAdapter.sanitizeErrorCode("TLS_ERROR"))
        assertEquals("PLAINTEXT_BLOCKED", RemoteAuditAdapter.sanitizeErrorCode("PLAINTEXT_BLOCKED"))
        assertEquals("IOException", RemoteAuditAdapter.sanitizeErrorCode("IOException"))

        assertNull(RemoteAuditAdapter.sanitizeErrorCode("login failed for alice:s3cr3t at /home/alice/id_ed25519"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("Bearer eyJhbGciOiJIUzI1NiJ9"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("Basic dXNlcjpwYXNz"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("BasicAuthException"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("s3cr3t"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("password=secret"))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("A".repeat(64)))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode("   "))
        assertNull(RemoteAuditAdapter.sanitizeErrorCode(null))
    }

    @Test
    fun recordTracksBytesStatusDurationAndBlockedFlagAccurately() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 42L })

        adapter.record(
            host = "files.example.org",
            protocol = RemoteProtocol.WEBDAV,
            operation = "UPLOAD",
            bytesTransferred = 12_345L,
            statusCode = 201,
            durationMs = 890L,
            blocked = false,
            errorNote = null
        )
        adapter.record(
            host = "ftp.example.org",
            protocol = RemoteProtocol.FTP,
            operation = "DOWNLOAD",
            bytesTransferred = 0L,
            statusCode = 0,
            durationMs = 3L,
            blocked = true,
            errorNote = "PLAINTEXT_BLOCKED"
        )
        adapter.record(
            host = "smb.example.org",
            protocol = RemoteProtocol.SMB,
            operation = "DOWNLOAD",
            bytesTransferred = 8_192L,
            statusCode = 401,
            durationMs = 215L,
            blocked = false,
            errorNote = "login failed for alice:s3cr3t at /home/alice/id_ed25519"
        )

        val entries = logger.entries()
        assertEquals(3, entries.size)

        val upload = entries[0]
        assertEquals("/", upload.sanitizedPath)
        assertEquals("UPLOAD", upload.method)
        assertEquals("WEBDAV", upload.providerType)
        assertEquals(12_345L, upload.requestBytes)
        assertEquals(0L, upload.responseBytes)
        assertEquals(201, upload.statusCode)
        assertEquals(890L, upload.durationMs)
        assertFalse(upload.blocked)
        assertNull(upload.errorNote)

        val blocked = entries[1]
        assertEquals("/", blocked.sanitizedPath)
        assertEquals("DOWNLOAD", blocked.method)
        assertEquals("FTP", blocked.providerType)
        assertEquals(0L, blocked.requestBytes)
        assertEquals(0L, blocked.responseBytes)
        assertEquals(0, blocked.statusCode)
        assertEquals(3L, blocked.durationMs)
        assertTrue(blocked.blocked)
        assertEquals("PLAINTEXT_BLOCKED", blocked.errorNote)

        val failedDownload = entries[2]
        assertEquals("/", failedDownload.sanitizedPath)
        assertEquals("DOWNLOAD", failedDownload.method)
        assertEquals("SMB", failedDownload.providerType)
        assertEquals(0L, failedDownload.requestBytes)
        assertEquals(8_192L, failedDownload.responseBytes)
        assertEquals(401, failedDownload.statusCode)
        assertEquals(215L, failedDownload.durationMs)
        assertFalse(failedDownload.blocked)
        assertNull(failedDownload.errorNote)
    }

    @Test
    fun recordClampsNegativeBytesAndDurationToZero() {
        val logger = NetworkAuditLogger()
        val adapter = RemoteAuditAdapter(logger, clock = { 100L })

        adapter.record(
            host = "nas.local",
            protocol = RemoteProtocol.SFTP,
            operation = "DOWNLOAD",
            bytesTransferred = -50L,
            statusCode = 500,
            durationMs = -10L,
            blocked = false,
            errorNote = "HOST_KEY_MISMATCH"
        )

        val entry = logger.entries().single()
        assertEquals("/", entry.sanitizedPath)
        assertEquals(0L, entry.requestBytes)
        assertEquals(0L, entry.responseBytes)
        assertEquals(0L, entry.durationMs)
        assertEquals(500, entry.statusCode)
        assertEquals("HOST_KEY_MISMATCH", entry.errorNote)
    }
}
