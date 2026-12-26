package team.pharos.files.remote

import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TofuHostKeyStoreTest {

    private val keyA = "ssh-ed25519-public-key-material-alpha".toByteArray(Charsets.UTF_8)
    private val keyB = "ssh-ed25519-public-key-material-beta".toByteArray(Charsets.UTF_8)

    private fun expectedFingerprint(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    @Test
    fun unknownHostReturnsUnknownWithComputedSha256Fingerprint() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val expected = expectedFingerprint(keyA)

        val result = store.verify("nas.example.com", 22, "ssh-ed25519", keyA)
        assertEquals(
            HostKeyVerificationResult.Unknown(
                host = "nas.example.com",
                port = 22,
                algorithm = "ssh-ed25519",
                fingerprintSha256 = expected
            ),
            result
        )
        assertFalse(expected.contains('='))
        assertTrue(store.listAll().isEmpty())
    }

    @Test
    fun pinThenVerifySameHostPortAndKeyReturnsTrusted() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)

        val pinned = store.pin("nas.example.com", 22, "ssh-ed25519", fpA, nowMillis = 1_700_000_000_000L)
        assertEquals("nas.example.com:22", pinned.hostKeyId)
        assertEquals(fpA, pinned.fingerprintSha256)
        assertEquals(1_700_000_000_000L, pinned.trustedAtMillis)

        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verify("nas.example.com", 22, "ssh-ed25519", keyA)
        )
        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verifyFingerprint("nas.example.com", 22, "ssh-ed25519", fpA)
        )
    }

    @Test
    fun hostNormalizationAndPortIsolationWorkIndependently() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)
        val fpB = TofuHostKeyStore.computeSha256Fingerprint(keyB)

        store.pin("  FILES.Example.COM  ", 22, "ssh-ed25519", fpA, nowMillis = 100L)
        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verify("files.example.com", 22, "ssh-ed25519", keyA)
        )

        assertTrue(store.verify("files.example.com", 2222, "ssh-ed25519", keyB) is HostKeyVerificationResult.Unknown)
        store.pin("files.example.com", 2222, "ssh-ed25519", fpB, nowMillis = 200L)

        assertEquals(HostKeyVerificationResult.Trusted, store.verify("FILES.EXAMPLE.COM", 22, "ssh-ed25519", keyA))
        assertEquals(HostKeyVerificationResult.Trusted, store.verify("files.example.com", 2222, "ssh-ed25519", keyB))
        assertEquals(2, store.listAll().size)

        store.pin("[2001:DB8::1]", 22, "ssh-ed25519", fpA, nowMillis = 300L)
        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verify("[2001:db8::1]", 22, "ssh-ed25519", keyA)
        )
    }

    @Test
    fun changedKeyBytesTriggersHardMismatchAndPinRefusesSilentOverwrite() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)
        val fpB = TofuHostKeyStore.computeSha256Fingerprint(keyB)

        store.pin("sftp.internal", 22, "ssh-ed25519", fpA, nowMillis = 10L)

        val mismatch = store.verify("sftp.internal", 22, "ssh-ed25519", keyB)
        assertEquals(
            HostKeyVerificationResult.Mismatch(
                host = "sftp.internal",
                port = 22,
                algorithm = "ssh-ed25519",
                expectedFingerprint = fpA,
                actualFingerprint = fpB
            ),
            mismatch
        )

        try {
            store.pin("sftp.internal", 22, "ssh-ed25519", fpB, nowMillis = 20L)
            fail("Expected IllegalStateException when pin attempts to overwrite a different key")
        } catch (_: IllegalStateException) {
            // expected
        }

        // Original pin must remain intact after blocked attempt
        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verify("sftp.internal", 22, "ssh-ed25519", keyA)
        )
        assertEquals(1, store.listAll().size)
        assertEquals(fpA, store.listAll().single().fingerprintSha256)
    }

    @Test
    fun changedAlgorithmTriggersMismatchAndPinRefusesOverwrite() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)

        store.pin("sftp.internal", 22, "ssh-ed25519", fpA, nowMillis = 10L)

        val mismatch = store.verify("sftp.internal", 22, "ssh-rsa", keyA)
        assertEquals(
            HostKeyVerificationResult.Mismatch(
                host = "sftp.internal",
                port = 22,
                algorithm = "ssh-rsa",
                expectedFingerprint = fpA,
                actualFingerprint = fpA
            ),
            mismatch
        )

        try {
            store.pin("sftp.internal", 22, "ssh-rsa", fpA, nowMillis = 20L)
            fail("Expected IllegalStateException when pin attempts to change algorithm")
        } catch (_: IllegalStateException) {
            // expected
        }

        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verify("sftp.internal", 22, "ssh-ed25519", keyA)
        )
    }

    @Test
    fun rePinningExactSameKeyIsIdempotent() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)

        val first = store.pin("host.local", 22, "ssh-ed25519", fpA, nowMillis = 100L)
        val second = store.pin("HOST.LOCAL", 22, "ssh-ed25519", fpA, nowMillis = 999L)

        assertEquals(first, second)
        assertEquals(100L, second.trustedAtMillis)
    }

    @Test
    fun replacePinRemoveAndClearAllManageLifecycleCleanly() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)
        val fpB = TofuHostKeyStore.computeSha256Fingerprint(keyB)

        store.pin("host.one", 22, "ssh-ed25519", fpA, nowMillis = 10L)
        store.pin("host.two", 2222, "ssh-rsa", fpA, nowMillis = 20L)

        val replaced = store.replacePin("host.one", 22, "ecdsa-sha2-nistp256", fpB, nowMillis = 30L)
        assertEquals("ecdsa-sha2-nistp256", replaced.algorithm)
        assertEquals(fpB, replaced.fingerprintSha256)
        assertEquals(30L, replaced.trustedAtMillis)

        assertEquals(
            HostKeyVerificationResult.Trusted,
            store.verify("host.one", 22, "ecdsa-sha2-nistp256", keyB)
        )
        assertTrue(store.verify("host.one", 22, "ssh-ed25519", keyA) is HostKeyVerificationResult.Mismatch)

        assertTrue(store.remove("HOST.ONE", 22))
        assertFalse(store.remove("host.one", 22))
        assertTrue(store.verify("host.one", 22, "ecdsa-sha2-nistp256", keyB) is HostKeyVerificationResult.Unknown)
        assertEquals(1, store.listAll().size)

        store.clearAll()
        assertTrue(store.listAll().isEmpty())
        assertTrue(store.verify("host.two", 2222, "ssh-rsa", keyA) is HostKeyVerificationResult.Unknown)
    }

    @Test
    fun persistenceRoundTripsViaRemoteJsonCodec() {
        val backend = InMemoryBackend()
        val storeA = TofuHostKeyStore(backend)
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)
        val fpB = TofuHostKeyStore.computeSha256Fingerprint(keyB)

        storeA.pin("alpha.example.com", 22, "ssh-ed25519", fpA, nowMillis = 1_000L)
        storeA.pin("beta.example.com", 2022, "ssh-rsa", fpB, nowMillis = 2_000L)

        val rawJson = backend.getString(TofuHostKeyStore.STORAGE_KEY)
        assertNotNull(rawJson)
        val decoded = RemoteJsonCodec.decodeHostKeys(rawJson!!)
        assertEquals(2, decoded.size)

        val storeB = TofuHostKeyStore(backend)
        assertEquals(decoded, storeB.listAll())
        assertEquals(
            HostKeyVerificationResult.Trusted,
            storeB.verify("alpha.example.com", 22, "ssh-ed25519", keyA)
        )
        assertEquals(
            HostKeyVerificationResult.Trusted,
            storeB.verify("beta.example.com", 2022, "ssh-rsa", keyB)
        )
        assertTrue(
            storeB.verify("alpha.example.com", 22, "ssh-ed25519", keyB) is HostKeyVerificationResult.Mismatch
        )
    }

    @Test
    fun corruptedPersistenceFailsClosed() {
        val backend = InMemoryBackend()
        backend.putString(TofuHostKeyStore.STORAGE_KEY, "{not-valid-json")
        val store = TofuHostKeyStore(backend)

        try {
            store.verify("nas.example.com", 22, "ssh-ed25519", keyA)
            fail("Expected IllegalArgumentException on corrupted host key store JSON")
        } catch (_: IllegalArgumentException) {
            // expected fail-closed behavior
        }
    }

    @Test
    fun rejectsInvalidInputs() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val fpA = TofuHostKeyStore.computeSha256Fingerprint(keyA)

        assertThrowsIllegalArgument { TofuHostKeyStore.computeSha256Fingerprint(ByteArray(0)) }
        assertThrowsIllegalArgument { store.verify("nas.example.com", 0, "ssh-ed25519", keyA) }
        assertThrowsIllegalArgument { store.verify("nas.example.com", 70000, "ssh-ed25519", keyA) }
        assertThrowsIllegalArgument { store.verify("bad host", 22, "ssh-ed25519", keyA) }
        assertThrowsIllegalArgument { store.verify("nas.example.com", 22, "   ", keyA) }
        assertThrowsIllegalArgument { store.verifyFingerprint("nas.example.com", 22, "ssh-ed25519", "MD5:aa:bb") }
        assertThrowsIllegalArgument { store.pin("nas.example.com", 22, "ssh-ed25519", fpA, nowMillis = -1L) }
    }

    @Test
    fun concurrentPinsAndVerificationsRemainConsistent() {
        val store = TofuHostKeyStore(InMemoryBackend())
        val threadCount = 8
        val executor = Executors.newFixedThreadPool(threadCount)
        val latch = CountDownLatch(1)
        val errors = AtomicInteger(0)

        try {
            val futures = (0 until threadCount).map { idx ->
                val host = "host-$idx.example.com"
                val key = "key-material-$idx".toByteArray(Charsets.UTF_8)
                val fp = TofuHostKeyStore.computeSha256Fingerprint(key)
                executor.submit {
                    try {
                        latch.await()
                        store.pin(host, 22, "ssh-ed25519", fp, nowMillis = idx.toLong())
                        val res = store.verify(host, 22, "ssh-ed25519", key)
                        if (res != HostKeyVerificationResult.Trusted) {
                            errors.incrementAndGet()
                        }
                    } catch (_: Throwable) {
                        errors.incrementAndGet()
                    }
                }
            }
            latch.countDown()
            futures.forEach { it.get() }
        } finally {
            executor.shutdownNow()
        }

        assertEquals(0, errors.get())
        assertEquals(threadCount, store.listAll().size)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
