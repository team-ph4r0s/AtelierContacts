package team.pharos.files.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RemoteJsonCodecTest {
    @Test
    fun profilesRoundTripCoversAllProtocolsAndUnicodeLabels() {
        val profiles = listOf(
            RemoteProfile(
                id = "prof-sftp",
                label = "Офис SFTP \"Основной\" \\ архив",
                protocol = RemoteProtocol.SFTP,
                host = "sftp.example.com",
                port = RemoteProtocol.SFTP.defaultPort,
                basePath = "/Данные/Резерв",
                username = "alice",
                authMode = RemoteAuthMode.SSH_KEY,
                sshKeyId = "key-ed25519-1",
                createdAtMillis = 1_700_000_000_000L,
                updatedAtMillis = 1_700_000_001_000L
            ),
            RemoteProfile(
                id = "prof-ftps-exp",
                label = "FTPS Explicit — 日本語",
                protocol = RemoteProtocol.FTPS_EXPLICIT,
                host = "192.168.1.25",
                port = RemoteProtocol.FTPS_EXPLICIT.defaultPort,
                basePath = "/uploads",
                username = "bob",
                authMode = RemoteAuthMode.PASSWORD,
                createdAtMillis = 100L,
                updatedAtMillis = 200L
            ),
            RemoteProfile(
                id = "prof-ftps-imp",
                label = "FTPS Implicit",
                protocol = RemoteProtocol.FTPS_IMPLICIT,
                host = "ftps.internal",
                port = RemoteProtocol.FTPS_IMPLICIT.defaultPort,
                basePath = "/",
                username = "carol",
                authMode = RemoteAuthMode.PASSWORD
            ),
            RemoteProfile(
                id = "prof-ftp-plain",
                label = "Legacy FTP (explicit opt-in)",
                protocol = RemoteProtocol.FTP,
                host = "legacy.lan",
                port = RemoteProtocol.FTP.defaultPort,
                basePath = "/pub",
                username = "anon",
                authMode = RemoteAuthMode.GUEST,
                allowPlaintextFtp = true
            ),
            RemoteProfile(
                id = "prof-webdav",
                label = "WebDAV Cloud",
                protocol = RemoteProtocol.WEBDAV,
                host = "[2001:db8::1]",
                port = RemoteProtocol.WEBDAV.defaultPort,
                basePath = "/remote.php/dav/files/dana",
                username = "dana",
                authMode = RemoteAuthMode.BEARER_TOKEN
            ),
            RemoteProfile(
                id = "prof-smb",
                label = "Home NAS SMB",
                protocol = RemoteProtocol.SMB,
                host = "nas.local",
                port = RemoteProtocol.SMB.defaultPort,
                basePath = "/Backups",
                username = "eve",
                authMode = RemoteAuthMode.PASSWORD,
                domain = "WORKGROUP",
                shareName = "vault-share",
                requireSmbEncryption = true
            )
        )

        val encoded = RemoteJsonCodec.encodeProfiles(profiles)
        val decoded = RemoteJsonCodec.decodeProfiles(encoded)
        assertEquals(profiles, decoded)
    }

    @Test
    fun protocolDefaultsMatchExpectedSecurityPosture() {
        assertEquals(22, RemoteProtocol.SFTP.defaultPort)
        assertTrue(RemoteProtocol.SFTP.isEncryptedByDefault)
        assertEquals(21, RemoteProtocol.FTPS_EXPLICIT.defaultPort)
        assertTrue(RemoteProtocol.FTPS_EXPLICIT.isEncryptedByDefault)
        assertEquals(990, RemoteProtocol.FTPS_IMPLICIT.defaultPort)
        assertTrue(RemoteProtocol.FTPS_IMPLICIT.isEncryptedByDefault)
        assertEquals(21, RemoteProtocol.FTP.defaultPort)
        assertFalse(RemoteProtocol.FTP.isEncryptedByDefault)
        assertEquals(443, RemoteProtocol.WEBDAV.defaultPort)
        assertTrue(RemoteProtocol.WEBDAV.isEncryptedByDefault)
        assertEquals(445, RemoteProtocol.SMB.defaultPort)
        assertTrue(RemoteProtocol.SMB.isEncryptedByDefault)
    }

    @Test
    fun sshKeysRoundTripPreservesFieldsAndEscapes() {
        val keys = listOf(
            SshKeyMetadata(
                id = "key-1",
                label = "Ключ \"Ноутбук\" \\ 2026",
                algorithm = "ssh-ed25519",
                fingerprintSha256 = "SHA256:47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU",
                publicKeyOpenSsh = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIMockPublicKeyMaterialForUnitTest user@host",
                createdAtMillis = 1_710_000_000_000L
            )
        )
        val decoded = RemoteJsonCodec.decodeSshKeys(RemoteJsonCodec.encodeSshKeys(keys))
        assertEquals(keys, decoded)
    }

    @Test
    fun hostKeysRoundTripAndVerificationSealedTypes() {
        val entries = listOf(
            TofuHostKeyEntry(
                hostKeyId = "hk-1",
                host = "git.example.com",
                port = 22,
                algorithm = "ssh-ed25519",
                fingerprintSha256 = "SHA256:abc123",
                trustedAtMillis = 1_720_000_000_000L
            ),
            TofuHostKeyEntry(
                hostKeyId = "hk-2",
                host = "[::1]",
                port = 2222,
                algorithm = "ecdsa-sha2-nistp256",
                fingerprintSha256 = "SHA256:def456",
                trustedAtMillis = 1_720_000_005_000L
            )
        )
        val decoded = RemoteJsonCodec.decodeHostKeys(RemoteJsonCodec.encodeHostKeys(entries))
        assertEquals(entries, decoded)

        val trusted: HostKeyVerificationResult = HostKeyVerificationResult.Trusted
        val unknown = HostKeyVerificationResult.Unknown("h", 22, "ssh-ed25519", "fp1")
        val mismatch = HostKeyVerificationResult.Mismatch("h", 22, "ssh-ed25519", "fp1", "fp2")
        assertTrue(trusted is HostKeyVerificationResult.Trusted)
        assertEquals("fp1", unknown.fingerprintSha256)
        assertEquals("fp2", mismatch.actualFingerprint)
    }

    @Test
    fun decodeHandlesUnicodeAndControlEscapes() {
        val raw = """
            [{
              "id": "p-esc",
              "label": "\u041f\u0440\u0438\u0432\u0435\u0442 \"A\" \\ B",
              "protocol": "SFTP",
              "host": "esc.example.com",
              "port": 22,
              "basePath": "/a/b"
            }]
        """.trimIndent()
        val decoded = RemoteJsonCodec.decodeProfiles(raw)
        assertEquals(1, decoded.size)
        assertEquals("Привет \"A\" \\ B", decoded[0].label)
        assertEquals(RemoteAuthMode.PASSWORD, decoded[0].authMode)
        assertNull(decoded[0].sshKeyId)
        assertFalse(decoded[0].allowPlaintextFtp)
        assertTrue(decoded[0].requireSmbEncryption)
    }

    @Test
    fun remoteSecretRedactsToStringAndWipesArrays() {
        val secret = RemoteSecret(
            password = "pass".toCharArray(),
            token = "tok".toCharArray(),
            passphrase = "phr".toCharArray()
        )
        assertEquals("[REDACTED]", secret.toString())
        assertFalse(secret.toString().contains("pass"))
        assertFalse(secret.toString().contains("tok"))
        assertFalse(secret.toString().contains("phr"))

        secret.wipe()
        assertArrayEquals(CharArray(4) { '\u0000' }, secret.password)
        assertArrayEquals(CharArray(3) { '\u0000' }, secret.token)
        assertArrayEquals(CharArray(3) { '\u0000' }, secret.passphrase)
    }

    @Test
    fun remoteSecretSupportsCloseAndValueEquality() {
        val password = "pw".toCharArray()
        val secretA = RemoteSecret(password = password)
        val secretB = RemoteSecret(password = "pw".toCharArray())
        assertEquals(secretA, secretB)
        assertEquals(secretA.hashCode(), secretB.hashCode())
        secretA.use {
            assertEquals("[REDACTED]", it.toString())
        }
        assertArrayEquals(CharArray(2) { '\u0000' }, password)
    }

    @Test
    fun validateHostAcceptsValidAndRejectsUnsafeInputs() {
        assertEquals("example.com", validateHost("example.com"))
        assertEquals("192.168.0.1", validateHost("192.168.0.1"))
        assertEquals("[::1]", validateHost("[::1]"))
        assertEquals("[2001:db8::1]", validateHost("[2001:db8::1]"))

        val invalidHosts = listOf(
            "",
            "example.com\r\nInjected: 1",
            "example.com\n",
            "example.com\u0000",
            "https://example.com",
            "sftp://example.com",
            "user@example.com",
            "example.com/path",
            "example.com?a=1",
            "example.com#frag",
            "example.com:22",
            "example .com",
            ".example.com",
            "example.com.",
            "a..b.com",
            "-bad.com",
            "bad-.com",
            "999.1.1.1",
            "[not-ipv6]",
            "[::1",
            "a".repeat(MAX_HOST_LENGTH + 1)
        )
        for (bad in invalidHosts) {
            assertThrowsIllegalArgument("Expected reject for host '$bad'") {
                validateHost(bad)
            }
        }
    }

    @Test
    fun validatePortChecksBounds() {
        assertEquals(1, validatePort(1))
        assertEquals(22, validatePort(22))
        assertEquals(65535, validatePort(65535))

        assertThrowsIllegalArgument { validatePort(0) }
        assertThrowsIllegalArgument { validatePort(-1) }
        assertThrowsIllegalArgument { validatePort(65536) }
    }

    @Test
    fun validateBasePathRejectsTraversalAndControlChars() {
        assertEquals("/", validateBasePath(""))
        assertEquals("/", validateBasePath("/"))
        assertEquals("/Документы/Отчёты", validateBasePath("/Документы/Отчёты"))

        val invalidPaths = listOf(
            "relative/path",
            "/..",
            "/a/../b",
            "/a/..",
            "/a/%2e%2e/b",
            "/a/%2E%2E",
            "/a/.%2e/b",
            "/a\\b",
            "/a\r\nb",
            "/a\u0000b",
            "/" + "x".repeat(MAX_PATH_LENGTH)
        )
        for (bad in invalidPaths) {
            assertThrowsIllegalArgument("Expected reject for basePath '$bad'") {
                validateBasePath(bad)
            }
        }
    }

    @Test
    fun plaintextFtpRequiresExplicitOptIn() {
        val disallowed = RemoteProfile(
            id = "ftp-no",
            label = "Unsafe FTP",
            protocol = RemoteProtocol.FTP,
            host = "ftp.example.com",
            port = 21,
            allowPlaintextFtp = false
        )
        assertThrowsIllegalArgument { validateProfile(disallowed) }
        assertThrowsIllegalArgument { RemoteJsonCodec.encodeProfiles(listOf(disallowed)) }

        val allowed = disallowed.copy(allowPlaintextFtp = true)
        assertEquals(allowed, validateProfile(allowed))
    }

    @Test
    fun sshKeyAuthModeRequiresSftpAndKeyId() {
        val missingKey = RemoteProfile(
            id = "sftp-no-key",
            label = "SFTP missing key",
            protocol = RemoteProtocol.SFTP,
            host = "sftp.example.com",
            port = 22,
            authMode = RemoteAuthMode.SSH_KEY,
            sshKeyId = null
        )
        assertThrowsIllegalArgument { validateProfile(missingKey) }

        val wrongProtocol = missingKey.copy(
            protocol = RemoteProtocol.WEBDAV,
            port = 443,
            sshKeyId = "key-1"
        )
        assertThrowsIllegalArgument { validateProfile(wrongProtocol) }
    }

    @Test
    fun decodeRejectsForbiddenSecretFieldsAndUnknownFields() {
        val withPassword = """
            [{"id":"p1","label":"L","protocol":"SFTP","host":"h.com","port":22,"password":"nope"}]
        """.trimIndent()
        assertThrowsIllegalArgument { RemoteJsonCodec.decodeProfiles(withPassword) }

        val withUnknown = """
            [{"id":"p1","label":"L","protocol":"SFTP","host":"h.com","port":22,"extra":"x"}]
        """.trimIndent()
        assertThrowsIllegalArgument { RemoteJsonCodec.decodeProfiles(withUnknown) }
    }

    @Test
    fun decodeRejectsMalformedAndOversizedJson() {
        val malformedInputs = listOf(
            "",
            "{}",
            "[",
            "[{}]",
            """[{"id":"a","id":"b","label":"L","protocol":"SFTP","host":"h.com","port":22}]""",
            """[{"id":"a","label":"bad\nraw","protocol":"SFTP","host":"h.com","port":22}]""",
            "[{\"id\":\"a\",\"label\":\"bad\nraw\",\"protocol\":\"SFTP\",\"host\":\"h.com\",\"port\":22}]",
            """[{"id":"a","label":"bad\u12","protocol":"SFTP","host":"h.com","port":22}]""",
            """[{"id":"a","label":"L","protocol":"SFTP","host":"h.com","port":022}]""",
            """[{"id":"a","label":"L","protocol":"SFTP","host":"h.com","port":22,}]""",
            """[] trailing""",
            "[" + " ".repeat(RemoteJsonCodec.MAX_JSON_CHARS) + "]"
        )
        for (raw in malformedInputs) {
            assertThrowsIllegalArgument("Expected reject for malformed input length=${raw.length}") {
                RemoteJsonCodec.decodeProfiles(raw)
            }
        }
    }

    @Test
    fun codecEnforcesListCountLimits() {
        val tooManyProfiles = (0..RemoteJsonCodec.MAX_PROFILES).map { i ->
            RemoteProfile(
                id = "p-$i",
                label = "Profile $i",
                protocol = RemoteProtocol.SFTP,
                host = "h$i.example.com",
                port = 22
            )
        }
        assertThrowsIllegalArgument { RemoteJsonCodec.encodeProfiles(tooManyProfiles) }

        val tooManyKeys = (0..RemoteJsonCodec.MAX_KEYS).map { i ->
            SshKeyMetadata(
                id = "k-$i",
                label = "Key $i",
                algorithm = "ssh-ed25519",
                fingerprintSha256 = "SHA256:fp$i",
                publicKeyOpenSsh = "ssh-ed25519 AAAA key$i",
                createdAtMillis = i.toLong()
            )
        }
        assertThrowsIllegalArgument { RemoteJsonCodec.encodeSshKeys(tooManyKeys) }

        val tooManyHostKeys = (0..RemoteJsonCodec.MAX_HOST_KEYS).map { i ->
            TofuHostKeyEntry(
                hostKeyId = "hk-$i",
                host = "h$i.example.com",
                port = 22,
                algorithm = "ssh-ed25519",
                fingerprintSha256 = "SHA256:fp$i",
                trustedAtMillis = i.toLong()
            )
        }
        assertThrowsIllegalArgument { RemoteJsonCodec.encodeHostKeys(tooManyHostKeys) }
    }

    @Test
    fun decodeRejectsEmptyControlAndDuplicateProfileIds() {
        val dupIds = """
            [
              {"id":"dup","label":"One","protocol":"SFTP","host":"a.com","port":22},
              {"id":"dup","label":"Two","protocol":"SFTP","host":"b.com","port":22}
            ]
        """.trimIndent()
        assertThrowsIllegalArgument { RemoteJsonCodec.decodeProfiles(dupIds) }

        val badProtocol = """
            [{"id":"p1","label":"One","protocol":"TELNET","host":"a.com","port":23}]
        """.trimIndent()
        assertThrowsIllegalArgument { RemoteJsonCodec.decodeProfiles(badProtocol) }

        val emptyList = RemoteJsonCodec.decodeProfiles("[]")
        assertTrue(emptyList.isEmpty())
    }

    private fun assertThrowsIllegalArgument(
        message: String = "Expected IllegalArgumentException",
        block: () -> Unit
    ) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
