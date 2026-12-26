package team.pharos.files.remote

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.crypto.KeystoreKeyInvalidatedException

class RemoteConnectionStoreTest {

    @Test
    fun payloadRoundTripPreservesUnicodeNullsAndEmptyFields() {
        val secret = RemoteSecret(
            password = "p@ss-Кириллица-🔐".toCharArray(),
            token = CharArray(0),
            passphrase = null
        )

        val encoded = encodeSecretPayload(secret)
        assertEquals(SECRET_PAYLOAD_VERSION, encoded[0])
        assertEquals(SECRET_FIELD_COUNT, encoded[1])

        decodeSecretPayload(encoded).use { decoded ->
            assertArrayEquals(secret.password, decoded.password)
            assertArrayEquals(CharArray(0), decoded.token)
            assertNull(decoded.passphrase)
        }
        secret.wipe()
    }

    @Test
    fun payloadRoundTripHandlesAllNullSecret() {
        val secret = RemoteSecret()
        val encoded = encodeSecretPayload(secret)
        decodeSecretPayload(encoded).use { decoded ->
            assertNull(decoded.password)
            assertNull(decoded.token)
            assertNull(decoded.passphrase)
        }
    }

    @Test
    fun payloadRejectsOversizedFieldAndTotalLimits() {
        val oversizedField = RemoteSecret(password = CharArray(MAX_SECRET_FIELD_BYTES + 1) { 'a' })
        assertThrowsIllegalArgument { encodeSecretPayload(oversizedField) }

        val oversizedUtf8 = RemoteSecret(password = CharArray(MAX_SECRET_FIELD_BYTES / 2 + 1) { 'Ж' })
        // Each Cyrillic char encodes to 2 UTF-8 bytes, exceeding MAX_SECRET_FIELD_BYTES.
        assertThrowsIllegalArgument { encodeSecretPayload(oversizedUtf8) }

        val oversizedTotal = ByteArray(MAX_SECRET_PAYLOAD_BYTES + 1)
        assertThrowsIllegalArgument { decodeSecretPayload(oversizedTotal) }
    }

    @Test
    fun payloadRejectsMalformedHeadersTruncationNegativeLengthsAndTrailingBytes() {
        assertThrowsIllegalArgument { decodeSecretPayload(ByteArray(0)) }
        assertThrowsIllegalArgument { decodeSecretPayload(ByteArray(13)) }

        val valid = encodeSecretPayload(
            RemoteSecret(password = "abc".toCharArray(), token = "xyz".toCharArray())
        )

        val badVersion = valid.copyOf().apply { this[0] = 0x02 }
        assertThrowsIllegalArgument { decodeSecretPayload(badVersion) }

        val badFieldCount = valid.copyOf().apply { this[1] = 0x02 }
        assertThrowsIllegalArgument { decodeSecretPayload(badFieldCount) }

        val truncated = valid.copyOfRange(0, valid.size - 1)
        assertThrowsIllegalArgument { decodeSecretPayload(truncated) }

        val trailing = valid + byteArrayOf(0x00)
        assertThrowsIllegalArgument { decodeSecretPayload(trailing) }

        val negativeLen = valid.copyOf()
        ByteBuffer.wrap(negativeLen).putInt(2, -2)
        assertThrowsIllegalArgument { decodeSecretPayload(negativeLen) }

        val claimedHugeLen = valid.copyOf()
        ByteBuffer.wrap(claimedHugeLen).putInt(2, MAX_SECRET_FIELD_BYTES + 1)
        assertThrowsIllegalArgument { decodeSecretPayload(claimedHugeLen) }
    }

    @Test
    fun payloadRejectsInvalidUtf8AndUnpairedSurrogate() {
        val invalidSurrogate = RemoteSecret(password = charArrayOf('\uD800'))
        assertThrowsIllegalArgument { encodeSecretPayload(invalidSurrogate) }

        val invalidUtf8Payload = ByteBuffer.allocate(2 + 4 + 2 + 4 + 4)
            .put(SECRET_PAYLOAD_VERSION)
            .put(SECRET_FIELD_COUNT)
            .putInt(2)
            .put(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            .putInt(-1)
            .putInt(-1)
            .array()
        assertThrowsIllegalArgument { decodeSecretPayload(invalidUtf8Payload) }
    }

    @Test
    fun secretAadBindsExactPrefixAndProfileId() {
        val aad = buildSecretAad("srv-01")
        assertEquals(
            "pharos-remote-secret:v1:srv-01",
            String(aad, Charsets.UTF_8)
        )
        assertThrowsIllegalArgument { buildSecretAad("") }
        assertThrowsIllegalArgument { buildSecretAad("bad id") }
        assertThrowsIllegalArgument { buildSecretAad("bad\nid") }
        assertThrowsIllegalArgument { buildSecretAad("a".repeat(MAX_ID_LENGTH + 1)) }
    }

    @Test
    fun storeRoundTripsProfileAndEncryptedSecretWithoutPlaintextOnDisk() {
        val backing = InMemoryKeyValueStore()
        val cipher = JcaAesGcmCipher()
        val store = RemoteConnectionStore(backing, cipher)
        val profile = sampleProfile(id = "sftp-home", label = "Home NAS")
        val rawPassword = "correct horse battery staple 🔐"
        val secret = RemoteSecret(
            password = rawPassword.toCharArray(),
            token = "tok-123".toCharArray(),
            passphrase = "pp-456".toCharArray()
        )

        val saveResult = store.saveProfile(profile, secret)
        assertTrue(saveResult is RemoteSaveResult.Success)
        assertEquals(listOf(profile), store.listProfiles())

        // Verify neither profile JSON nor encrypted secret entry contains plaintext secrets.
        val allStoredValues = backing.snapshotValues()
        for (value in allStoredValues) {
            assertFalse(value.contains(rawPassword))
            assertFalse(value.contains("tok-123"))
            assertFalse(value.contains("pp-456"))
        }

        // Verify intermediate plaintext and AAD buffers passed to cipher were zeroized.
        assertTrue(cipher.lastPlaintextBuffer?.all { it == 0.toByte() } == true)
        assertTrue(cipher.lastAadBuffer?.all { it == 0.toByte() } == true)

        val secretResult = store.getSecret("sftp-home")
        assertTrue(secretResult is RemoteSecretResult.Success)
        val success = secretResult as RemoteSecretResult.Success
        assertFalse(success.toString().contains(rawPassword))
        success.secret.use { loaded ->
            assertEquals(rawPassword, String(loaded.password!!))
            assertEquals("tok-123", String(loaded.token!!))
            assertEquals("pp-456", String(loaded.passphrase!!))
        }
        secret.wipe()
    }

    @Test
    fun aesGcmRejectsCiphertextCopiedBetweenProfilesAndTamperedBlobs() {
        val backing = InMemoryKeyValueStore()
        val cipher = JcaAesGcmCipher()
        val store = RemoteConnectionStore(backing, cipher)

        val profileA = sampleProfile(id = "profile-a", label = "Alpha")
        val profileB = sampleProfile(id = "profile-b", label = "Beta")
        assertTrue(
            store.saveProfile(profileA, RemoteSecret(password = "secret-a".toCharArray()))
                is RemoteSaveResult.Success
        )
        assertTrue(
            store.saveProfile(profileB, RemoteSecret(password = "secret-b".toCharArray()))
                is RemoteSaveResult.Success
        )

        // Copy profile A's encrypted blob into profile B's slot -> AAD mismatch must reject.
        val blobA = backing.getString(secretStorageKey("profile-a"))!!
        backing.applyBatch(puts = mapOf(secretStorageKey("profile-b") to blobA))
        assertTrue(store.getSecret("profile-b") is RemoteSecretResult.CorruptedOrTampered)

        // Flip a byte in profile A's decoded ciphertext+tag -> GCM tag must reject.
        val rawBlobA = Base64.getDecoder().decode(blobA)
        rawBlobA[rawBlobA.lastIndex] = (rawBlobA[rawBlobA.lastIndex].toInt() xor 0x01).toByte()
        backing.applyBatch(
            puts = mapOf(
                secretStorageKey("profile-a") to Base64.getEncoder().encodeToString(rawBlobA)
            )
        )
        assertTrue(store.getSecret("profile-a") is RemoteSecretResult.CorruptedOrTampered)

        // Corrupt Base64 text must reject without crashing.
        backing.applyBatch(puts = mapOf(secretStorageKey("profile-a") to "!!!not-base64!!!"))
        assertTrue(store.getSecret("profile-a") is RemoteSecretResult.CorruptedOrTampered)
    }

    @Test
    fun saveProfileWithoutSecretPreservesExistingEncryptedSecret() {
        val backing = InMemoryKeyValueStore()
        val store = RemoteConnectionStore(backing, JcaAesGcmCipher())
        val original = sampleProfile(id = "p1", label = "Original")
        assertTrue(
            store.saveProfile(original, RemoteSecret(password = "keep-me".toCharArray()))
                is RemoteSaveResult.Success
        )

        val renamed = original.copy(label = "Renamed")
        assertTrue(store.saveProfile(renamed, secret = null) is RemoteSaveResult.Success)
        assertEquals("Renamed", store.listProfiles().single().label)

        val result = store.getSecret("p1") as RemoteSecretResult.Success
        result.secret.use { loaded ->
            assertEquals("keep-me", String(loaded.password!!))
        }
    }

    @Test
    fun keyInvalidatedExceptionSurfacesTypedResultWithoutLeakingOrOverwriting() {
        val backing = InMemoryKeyValueStore()
        val cipher = JcaAesGcmCipher()
        val store = RemoteConnectionStore(backing, cipher)
        val profile = sampleProfile(id = "p-inv", label = "Server")
        assertTrue(
            store.saveProfile(profile, RemoteSecret(password = "pw".toCharArray()))
                is RemoteSaveResult.Success
        )

        cipher.invalidated = true
        val readResult = store.getSecret("p-inv")
        assertTrue(readResult is RemoteSecretResult.KeyInvalidated)
        assertFalse((readResult as RemoteSecretResult.KeyInvalidated).message.contains("pw"))

        val updated = profile.copy(label = "ShouldNotPersist")
        val saveResult = store.saveProfile(updated, RemoteSecret(password = "new-pw".toCharArray()))
        assertTrue(saveResult is RemoteSaveResult.KeyInvalidated)
        assertEquals("Server", store.listProfiles().single().label)
    }

    @Test
    fun deleteProfileAndClearAllRemoveBothMetadataAndSecrets() {
        val backing = InMemoryKeyValueStore()
        val store = RemoteConnectionStore(backing, JcaAesGcmCipher())
        val p1 = sampleProfile(id = "one", label = "One")
        val p2 = sampleProfile(id = "two", label = "Two")

        store.saveProfile(p1, RemoteSecret(password = "s1".toCharArray()))
        store.saveProfile(p2, RemoteSecret(password = "s2".toCharArray()))

        store.deleteProfile("one")
        assertEquals(listOf(p2), store.listProfiles())
        assertTrue(store.getSecret("one") is RemoteSecretResult.NotFound)
        assertNull(backing.getString(secretStorageKey("one")))
        assertTrue(store.getSecret("two") is RemoteSecretResult.Success)

        store.clearAll()
        assertTrue(store.listProfiles().isEmpty())
        assertTrue(store.getSecret("two") is RemoteSecretResult.NotFound)
        assertTrue(backing.snapshotValues().isEmpty())
    }

    @Test
    fun remoteSecretWipeZeroizesAllBuffers() {
        val pw = "secret".toCharArray()
        val tok = "token".toCharArray()
        val pp = "phrase".toCharArray()
        val secret = RemoteSecret(password = pw, token = tok, passphrase = pp)
        assertEquals("[REDACTED]", secret.toString())
        secret.close()
        assertTrue(pw.all { it == '\u0000' })
        assertTrue(tok.all { it == '\u0000' })
        assertTrue(pp.all { it == '\u0000' })
    }

    @Test
    fun invalidProfileSaveIsRejectedWithoutMutatingStore() {
        val backing = InMemoryKeyValueStore()
        val store = RemoteConnectionStore(backing, JcaAesGcmCipher())
        val insecureFtp = sampleProfile(
            id = "ftp-bad",
            label = "Insecure FTP"
        ).copy(protocol = RemoteProtocol.FTP, port = 21, allowPlaintextFtp = false)

        val result = store.saveProfile(insecureFtp, RemoteSecret(password = "pw".toCharArray()))
        assertTrue(result is RemoteSaveResult.Error)
        assertTrue(store.listProfiles().isEmpty())
        assertTrue(backing.snapshotValues().isEmpty())
    }

    private fun sampleProfile(id: String, label: String): RemoteProfile {
        return RemoteProfile(
            id = id,
            label = label,
            protocol = RemoteProtocol.SFTP,
            host = "files.example.org",
            port = 22,
            basePath = "/home/user",
            username = "alice",
            authMode = RemoteAuthMode.PASSWORD,
            createdAtMillis = 100L,
            updatedAtMillis = 200L
        )
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    private class InMemoryKeyValueStore : RemoteKeyValueStore {
        private val entries = LinkedHashMap<String, String>()

        override fun getString(key: String): String? = entries[key]

        override fun applyBatch(
            puts: Map<String, String>,
            removes: Set<String>,
            clearAll: Boolean
        ): Boolean {
            if (clearAll) {
                entries.clear()
            }
            for (key in removes) {
                entries.remove(key)
            }
            entries.putAll(puts)
            return true
        }

        fun snapshotValues(): List<String> = entries.values.toList()
    }

    private class JcaAesGcmCipher : RemoteSecretCipher {
        private val random = SecureRandom()
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply {
            init(256)
        }.generateKey()

        var invalidated: Boolean = false
        var lastPlaintextBuffer: ByteArray? = null
        var lastAadBuffer: ByteArray? = null

        override fun encrypt(plaintext: ByteArray, associatedData: ByteArray): ByteArray {
            if (invalidated) {
                throw KeystoreKeyInvalidatedException("Simulated key invalidation")
            }
            lastPlaintextBuffer = plaintext
            lastAadBuffer = associatedData

            val iv = ByteArray(GCM_IV_BYTES)
            random.nextBytes(iv)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            val ciphertext = cipher.doFinal(plaintext)
            return ByteBuffer.allocate(2 + iv.size + ciphertext.size)
                .put(0x01.toByte())
                .put(iv.size.toByte())
                .put(iv)
                .put(ciphertext)
                .array()
        }

        override fun decrypt(blob: ByteArray, associatedData: ByteArray): ByteArray {
            if (invalidated) {
                throw KeystoreKeyInvalidatedException("Simulated key invalidation")
            }
            lastAadBuffer = associatedData
            if (blob.size <= 2 + GCM_IV_BYTES + GCM_TAG_BYTES || blob[0] != 0x01.toByte()) {
                throw DecryptionAuthException("Malformed test blob")
            }
            val ivLen = blob[1].toInt() and 0xFF
            if (ivLen != GCM_IV_BYTES) {
                throw DecryptionAuthException("Invalid IV length")
            }
            val iv = blob.copyOfRange(2, 2 + ivLen)
            val ciphertext = blob.copyOfRange(2 + ivLen, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            if (associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            return try {
                cipher.doFinal(ciphertext)
            } catch (error: AEADBadTagException) {
                throw DecryptionAuthException("Authentication failed", error)
            }
        }

        companion object {
            private const val TRANSFORMATION = "AES/GCM/NoPadding"
            private const val GCM_IV_BYTES = 12
            private const val GCM_TAG_BITS = 128
            private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
        }
    }
}
