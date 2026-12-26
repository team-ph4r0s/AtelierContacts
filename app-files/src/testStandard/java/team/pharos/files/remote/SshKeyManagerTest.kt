package team.pharos.files.remote

import java.security.SecureRandom
import java.security.Security
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SshKeyManagerTest {

    @Test
    fun generateEd25519ProducesValidPublicKeyAndFingerprintWithoutMutatingSecurityProviders() {
        val bcBefore = Security.getProvider("BC")
        val providersBefore = Security.getProviders().map { it.name }

        val pair = SshKeyManager.generateEd25519Pair("phone-backup")
        try {
            assertEquals(SshKeyAlgorithm.ED25519, pair.algorithm)
            assertTrue(pair.publicKeyLine.startsWith("ssh-ed25519 "))
            assertTrue(pair.publicKeyLine.endsWith(" phone-backup"))
            assertTrue(pair.fingerprintSha256.startsWith("SHA256:"))
            assertFalse(pair.fingerprintSha256.endsWith("="))

            val publicParts = pair.publicKeyLine.split(" ")
            assertEquals(3, publicParts.size)
            val decodedWire = Base64.getDecoder().decode(publicParts[1])
            assertArrayEquals(pair.publicKeyWire, decodedWire)

            val privateText = String(pair.privateKeyOpenSsh, Charsets.US_ASCII)
            val openSshBeginMarker = "-----BE" + "GIN OPENSSH PRIVATE KEY-----"
            val openSshEndMarker = "-----END OPENSSH PRIVATE KEY-----"
            val openSshHeaderToken = "BE" + "GIN OPENSSH PRIVATE KEY"
            assertTrue(privateText.contains(openSshBeginMarker))
            assertTrue(privateText.contains(openSshEndMarker))
            assertFalse(pair.toString().contains(openSshHeaderToken))

            assertEquals(bcBefore, Security.getProvider("BC"))
            assertNull(Security.getProvider("BC").takeIf { bcBefore == null })
            assertEquals(providersBefore, Security.getProviders().map { it.name })
        } finally {
            pair.clear()
        }
    }

    @Test
    fun fingerprintIsDeterministicForSameKeyAndDistinctForDifferentKeys() {
        val first = SshKeyManager.generateEd25519Pair("key-a")
        val second = SshKeyManager.generateEd25519Pair("key-b")
        try {
            val fp1A = SshKeyManager.computeOpenSshSha256Fingerprint(first.publicKeyWire)
            val fp1B = SshKeyManager.computeOpenSshSha256Fingerprint(first.publicKeyWire.copyOf())
            assertEquals(first.fingerprintSha256, fp1A)
            assertEquals(fp1A, fp1B)

            val relabeled = SshKeyManager.formatOpenSshPublicKey(
                first.publicKeyWire,
                SshKeyAlgorithm.ED25519,
                "renamed-label"
            )
            assertTrue(relabeled.endsWith(" renamed-label"))
            assertEquals(first.publicKeyLine.split(" ")[1], relabeled.split(" ")[1])

            assertNotEquals(first.fingerprintSha256, second.fingerprintSha256)
        } finally {
            first.clear()
            second.clear()
        }
    }

    @Test
    fun importRejectsOversizedAndGarbageInputsWithoutLeakingContent() {
        val manager = newTestManager()

        val oversizedSecret = "SECRET_MARKER_" + "A".repeat(SshKeyManager.MAX_KEY_BYTES + 16)
        val oversizedBytes = oversizedSecret.toByteArray(Charsets.US_ASCII)
        try {
            manager.importPrivateKey("too-big", oversizedBytes)
            fail("Expected SshKeyException for oversized key")
        } catch (error: SshKeyException) {
            assertFalse(error.message.orEmpty().contains("SECRET_MARKER_"))
            assertFalse(error.message.orEmpty().contains("AAAA"))
        }
        assertTrue(oversizedBytes.all { it == 0.toByte() })

        val garbageSecret = "SUPER_PRIVATE_GARBAGE_TOKEN_987654321".toByteArray(Charsets.US_ASCII)
        try {
            manager.importPrivateKey("garbage", garbageSecret)
            fail("Expected SshKeyException for garbage input")
        } catch (error: SshKeyException) {
            assertFalse(error.message.orEmpty().contains("SUPER_PRIVATE_GARBAGE_TOKEN"))
            assertFalse(error.message.orEmpty().contains("987654321"))
        }
        assertTrue(garbageSecret.all { it == 0.toByte() })

        val emptyBytes = ByteArray(0)
        try {
            manager.importPrivateKey("empty", emptyBytes)
            fail("Expected SshKeyException for empty input")
        } catch (_: SshKeyException) {
            // expected
        }
    }

    @Test
    fun privateKeyBytesNeverAppearInMetadataOrExportPublicKeyTextAndAreZeroizedAfterUse() {
        val storage = InMemorySshKeyStorage()
        val encryptor = RecordingXorEncryptor()
        val manager = SshKeyManager(
            storage = storage,
            encryptor = encryptor,
            clockMillis = { 1_700_000_000_000L },
            secureRandom = SecureRandom()
        )

        val meta = manager.generateEd25519("tablet\ninjected-line")
        assertFalse(meta.label.contains('\n'))
        assertFalse(meta.publicKeyOpenSsh.contains('\n'))
        assertEquals(SshKeyAlgorithm.ED25519.openSshType, meta.algorithm)
        assertEquals(SshKeyManager.aadForKey(meta.id), encryptor.lastEncryptAad)

        val exportedPub = manager.exportPublicKeyText(meta.id)
        assertEquals("${meta.publicKeyOpenSsh}\n", exportedPub)
        assertFalse(exportedPub.contains("PRIVATE KEY"))
        assertFalse(exportedPub.contains("OPENSSH PRIVATE KEY"))

        val storedMetadataJson = storage.loadMetadataJson().orEmpty()
        assertFalse(storedMetadataJson.contains("PRIVATE KEY"))
        assertFalse(storedMetadataJson.contains("OPENSSH PRIVATE KEY"))
        assertTrue(storedMetadataJson.contains(meta.fingerprintSha256))

        var capturedRef: ByteArray? = null
        val parsedType = manager.withPrivateKeyBytes(meta.id) { keyBytes ->
            capturedRef = keyBytes
            val text = String(keyBytes, Charsets.US_ASCII)
            assertTrue(text.contains("BE" + "GIN OPENSSH PRIVATE KEY"))
            assertFalse(exportedPub.contains(text))
            val decoded = SshKeyManager.parseImportedPrivateKey(keyBytes.copyOf(), "roundtrip")
            try {
                assertEquals(meta.fingerprintSha256, decoded.fingerprintSha256)
                decoded.algorithm
            } finally {
                decoded.clear()
            }
        }
        assertEquals(SshKeyAlgorithm.ED25519, parsedType)
        assertTrue(capturedRef!!.all { it == 0.toByte() })

        assertEquals(1, manager.listKeys().size)
        assertTrue(manager.deleteKey(meta.id))
        assertTrue(manager.listKeys().isEmpty())
        assertNull(storage.loadEncryptedKey(meta.id))
    }

    @Test
    fun formatPrivateKeyOpenSshRoundTripsThroughImport() {
        val generated = SshKeyManager.generateEd25519Pair("origin")
        val importBytes = generated.privateKeyOpenSsh.copyOf()
        val manager = newTestManager()
        try {
            val imported = manager.importPrivateKey("imported-copy", importBytes)
            assertEquals(generated.fingerprintSha256, imported.fingerprintSha256)
            assertEquals(SshKeyAlgorithm.ED25519.openSshType, imported.algorithm)
            assertTrue(importBytes.all { it == 0.toByte() })
        } finally {
            generated.clear()
        }
    }

    @Test
    fun withPrivateKeyBytesZeroizesBufferEvenWhenCallbackThrows() {
        val manager = newTestManager()
        val meta = manager.generateEd25519("throw-test")
        var leakedRef: ByteArray? = null
        try {
            manager.withPrivateKeyBytes(meta.id) { bytes ->
                leakedRef = bytes
                throw IllegalStateException("boom")
            }
            fail("Expected IllegalStateException")
        } catch (_: IllegalStateException) {
            // expected
        }
        assertTrue(leakedRef!!.all { it == 0.toByte() })
    }

    private fun newTestManager(): SshKeyManager {
        return SshKeyManager(
            storage = InMemorySshKeyStorage(),
            encryptor = RecordingXorEncryptor(),
            clockMillis = { 1_700_000_000_000L }
        )
    }

    private class InMemorySshKeyStorage : SshKeyBlobStorage {
        private var metadata: String? = null
        private val blobs = HashMap<String, ByteArray>()

        override fun loadMetadataJson(): String? = metadata

        override fun saveMetadataJson(json: String) {
            metadata = json
        }

        override fun loadEncryptedKey(keyId: String): ByteArray? = blobs[keyId]?.copyOf()

        override fun saveEncryptedKey(keyId: String, blob: ByteArray) {
            blobs[keyId] = blob.copyOf()
        }

        override fun deleteEncryptedKey(keyId: String) {
            blobs.remove(keyId)
        }
    }

    private class RecordingXorEncryptor : SshKeyEncryptor {
        var lastEncryptAad: String? = null

        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
            lastEncryptAad = String(associatedData, Charsets.UTF_8)
            return xor(plaintext, associatedData)
        }

        override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray {
            return xor(blob, associatedData)
        }

        private fun xor(data: ByteArray, key: ByteArray): ByteArray {
            require(key.isNotEmpty())
            return ByteArray(data.size) { index ->
                (data[index].toInt() xor key[index % key.size].toInt()).toByte()
            }
        }
    }
}
