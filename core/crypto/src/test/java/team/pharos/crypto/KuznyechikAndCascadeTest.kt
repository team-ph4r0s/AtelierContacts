package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KuznyechikAndCascadeTest {
    private val fastIterations = 100_000
    private val smallChunkSize = 1_024

    private fun hex(value: String): ByteArray {
        val clean = value.replace(" ", "")
        require(clean.length % 2 == 0)
        return ByteArray(clean.length / 2) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private fun splitChunks(envelope: ByteArray, headerSize: Int): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, headerSize)
        val chunks = mutableListOf<ByteArray>()
        var offset = headerSize
        while (offset < envelope.size) {
            val chunkLen = ByteBuffer.wrap(envelope, offset, 4).int
            val end = offset + 4 + chunkLen
            chunks += envelope.copyOfRange(offset, end)
            offset = end
        }
        assertEquals(envelope.size, offset)
        return header to chunks
    }

    private fun joinChunks(header: ByteArray, chunks: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(header)
        chunks.forEach(out::write)
        return out.toByteArray()
    }

    private fun assertAuthFailure(envelope: ByteArray, password: String = "correct") {
        val pw = password.toCharArray()
        var failed = false
        try {
            PharosVaultStream.decryptBytes(envelope, pw)
        } catch (_: DecryptionAuthException) {
            failed = true
        } finally {
            assertTrue("password must be wiped on failure", pw.all { it == '\u0000' })
        }
        assertTrue("expected DecryptionAuthException", failed)
    }

    @Test fun rfc7801RoundKeysEncryptDecryptAndWipe() {
        val key = hex("8899aabbccddeeff0011223344556677fedcba98765432100123456789abcdef")
        val keyCopy = key.copyOf()
        val plaintext = hex("1122334455667700ffeeddccbbaa9988")
        val expectedCiphertext = hex("7f679d90bebc24305a468d42b9d4edcd")
        val expectedRoundKeys = listOf(
            "8899aabbccddeeff0011223344556677",
            "fedcba98765432100123456789abcdef",
            "db31485315694343228d6aef8cc78c44",
            "3d4553d8e9cfec6815ebadc40a9ffd04",
            "57646468c44a5e28d3e59246f429f1ac",
            "bd079435165c6432b532e82834da581b",
            "51e640757e8745de705727265a0098b1",
            "5a7925017b9fdd3ed72a91a22286f984",
            "bb44e25378c73123a5f32f73cdb6e517",
            "72e9dd7416bcf45b755dbaa88e4a4043"
        ).map(::hex)

        val engine = KuznyechikEngine(key)
        assertArrayEquals("caller master key must not be mutated", keyCopy, key)

        expectedRoundKeys.forEachIndexed { idx, expected ->
            assertArrayEquals("K_${idx + 1} mismatch", expected, engine.roundKey(idx + 1))
        }

        val ct = ByteArray(KuznyechikEngine.BLOCK_BYTES)
        engine.encryptBlock(plaintext, 0, ct, 0)
        assertArrayEquals(expectedCiphertext, ct)

        val dec = ByteArray(KuznyechikEngine.BLOCK_BYTES)
        engine.decryptBlock(ct, 0, dec, 0)
        assertArrayEquals(plaintext, dec)

        // Verify linear transform vector from RFC 7801 Section 5.2.
        val lInput = hex("64a59400000000000000000000000000")
        val lExpected = hex("d456584dd0e3e84cc3166e4b7fa2890d")
        KuznyechikEngine.lTransform(lInput)
        assertArrayEquals(lExpected, lInput)
        KuznyechikEngine.lInvTransform(lInput)
        assertArrayEquals(hex("64a59400000000000000000000000000"), lInput)

        // CTR round-trip including non-block-aligned length and in-place operation.
        val nonce = ByteArray(KuznyechikEngine.NONCE_BYTES) { (it + 1).toByte() }
        val sample = ByteArray(53) { (it * 17 + 3).toByte() }
        val ctrOut = ByteArray(sample.size)
        engine.ctrCrypt(nonce, sample, 0, sample.size, ctrOut, 0)
        assertFalse(sample.contentEquals(ctrOut))
        engine.ctrCrypt(nonce, ctrOut, 0, ctrOut.size, ctrOut, 0)
        assertArrayEquals(sample, ctrOut)

        // Wipe prevents further use.
        engine.wipe()
        var wipedRejected = false
        try {
            engine.encryptBlock(plaintext, 0, ct, 0)
        } catch (_: IllegalStateException) {
            wipedRejected = true
        }
        assertTrue("encryptBlock must fail after wipe()", wipedRejected)
    }

    @Test fun roundTripAllSuitesAcrossBoundarySizes() {
        val sizes = listOf(0, 1, 15, 16, 17, smallChunkSize, smallChunkSize + 1, smallChunkSize * 3 + 19)
        VaultCipherSuite.values().forEach { suite ->
            sizes.forEach { size ->
                val payload = ByteArray(size) { index -> (index * 29 + suite.id.toInt()).toByte() }
                val encPw = "suite-passphrase-$suite".toCharArray()
                val encrypted = PharosVaultStream.encryptBytes(
                    plaintext = payload,
                    password = encPw,
                    chunkSize = smallChunkSize,
                    iterations = fastIterations,
                    cipherSuite = suite
                )
                assertTrue("encrypt password must be wiped", encPw.all { it == '\u0000' })

                if (suite == VaultCipherSuite.AES_256_GCM) {
                    assertTrue(CryptoVaultEngine.isPhar02(encrypted))
                    assertFalse(CryptoVaultEngine.isPhar03(encrypted))
                } else {
                    assertTrue(CryptoVaultEngine.isPhar03(encrypted))
                    assertFalse(CryptoVaultEngine.isPhar02(encrypted))
                    assertEquals(suite, VaultCipherSuite.fromId(encrypted[8]))
                }

                val decPw = "suite-passphrase-$suite".toCharArray()
                val decrypted = PharosVaultStream.decryptBytes(encrypted, decPw)
                assertTrue("decrypt password must be wiped", decPw.all { it == '\u0000' })
                assertArrayEquals("mismatch for $suite size=$size", payload, decrypted)

                // Also verify CryptoVaultEngine.decryptAny dispatches seamlessly.
                val anyPw = "suite-passphrase-$suite".toCharArray()
                assertArrayEquals(payload, CryptoVaultEngine.decryptAny(encrypted, anyPw))
                assertTrue("decryptAny password must be wiped", anyPw.all { it == '\u0000' })
            }
        }
    }

    @Test fun phar03AesGcmVariantReadable() {
        val payload = "phar03-aes-gcm-compat".toByteArray(Charsets.UTF_8)
        val password = "aes-v3-pass".toCharArray()
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES) { 0x21 }
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES) { 0x43 }
        val header = PharosVaultStream.buildPhar03Header(
            VaultCipherSuite.AES_256_GCM,
            fastIterations,
            smallChunkSize,
            salt,
            baseNonce
        )
        val keyBytes = CryptoVaultEngine.deriveKeyPbkdf2(password.copyOf(), salt, fastIterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(CryptoVaultEngine.TAG_BITS, PharosVaultStream.deriveChunkNonce(baseNonce, 0L))
        )
        cipher.updateAAD(PharosVaultStream.buildChunkAad(header, 0L, isFinal = true))
        val ct = cipher.doFinal(payload)

        val envelope = ByteArrayOutputStream().apply {
            write(header)
            write(ByteBuffer.allocate(4).putInt(ct.size).array())
            write(ct)
        }.toByteArray()

        assertEquals(VaultCipherSuite.AES_256_GCM, PharosVaultStream.inspectCipherSuite(envelope))
        assertArrayEquals(payload, PharosVaultStream.decryptBytes(envelope, password))
        assertTrue(password.all { it == '\u0000' })
    }

    @Test fun tamperMagicDowngradeHeaderAndWrongPassphraseRejected() {
        val payload = ByteArray(smallChunkSize * 2 + 123) { (it * 7).toByte() }
        val kuzEnvelope = PharosVaultStream.encryptBytes(
            payload,
            "correct".toCharArray(),
            smallChunkSize,
            fastIterations,
            VaultCipherSuite.KUZNYECHIK_256
        )
        val cascadeEnvelope = PharosVaultStream.encryptBytes(
            payload,
            "correct".toCharArray(),
            smallChunkSize,
            fastIterations,
            VaultCipherSuite.CASCADE_AES_KUZNYECHIK
        )

        // Wrong passphrase.
        assertAuthFailure(kuzEnvelope, "wrong")
        assertAuthFailure(cascadeEnvelope, "wrong")

        // Magic flip.
        assertAuthFailure(kuzEnvelope.copyOf().also { it[5] = '2'.code.toByte() })
        assertAuthFailure(cascadeEnvelope.copyOf().also { it[5] = '2'.code.toByte() })

        // Cipher suite downgrade / swap attacks.
        assertAuthFailure(kuzEnvelope.copyOf().also { it[8] = VaultCipherSuite.AES_256_GCM.id })
        assertAuthFailure(cascadeEnvelope.copyOf().also { it[8] = VaultCipherSuite.AES_256_GCM.id })
        assertAuthFailure(cascadeEnvelope.copyOf().also { it[8] = VaultCipherSuite.KUZNYECHIK_256.id })
        // Unknown suite id.
        assertAuthFailure(kuzEnvelope.copyOf().also { it[8] = 0x7F })

        // Header byte flips across version, kdf, iterations, chunkSize, salt, baseNonce.
        listOf(6, 7, 12, 16, 17, 48, 49, 60).forEach { idx ->
            assertAuthFailure(kuzEnvelope.copyOf().also { it[idx] = (it[idx].toInt() xor 0x01).toByte() })
            assertAuthFailure(cascadeEnvelope.copyOf().also { it[idx] = (it[idx].toInt() xor 0x01).toByte() })
        }
    }

    @Test fun chunkSwapTruncationTrailingAndTagBitflipsRejected() {
        val payload = ByteArray(smallChunkSize * 3 + 77) { (it * 13 + 1).toByte() }
        listOf(VaultCipherSuite.KUZNYECHIK_256, VaultCipherSuite.CASCADE_AES_KUZNYECHIK).forEach { suite ->
            val envelope = PharosVaultStream.encryptBytes(
                payload,
                "correct".toCharArray(),
                smallChunkSize,
                fastIterations,
                suite
            )
            val (header, chunks) = splitChunks(envelope, PharosVaultStream.PHAR03_HEADER_BYTES)
            assertEquals(4, chunks.size)

            // Chunk swap / reorder.
            assertAuthFailure(joinChunks(header, listOf(chunks[1], chunks[0], chunks[2], chunks[3])))
            // Missing final chunk.
            assertAuthFailure(joinChunks(header, chunks.dropLast(1)))
            // Mid-chunk truncation.
            assertAuthFailure(envelope.copyOfRange(0, envelope.size - 5))
            // Trailing byte.
            assertAuthFailure(envelope + byteArrayOf(0x01))
            // Outer tag / final MAC bitflip on every chunk.
            chunks.indices.forEach { chunkIdx ->
                val modified = chunks.toMutableList()
                val copy = modified[chunkIdx].copyOf()
                copy[copy.lastIndex] = (copy.last().toInt() xor 0x01).toByte()
                modified[chunkIdx] = copy
                assertAuthFailure(joinChunks(header, modified))
            }
        }
    }

    @Test fun cascadeInnerMacBitflipRejectedBeforeInnerCtr() {
        val payload = "inner-mac-tamper-check".toByteArray(Charsets.UTF_8)
        val password = "cascade-pass".toCharArray()
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES) { 0x55 }
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES) { 0x66 }
        val header = PharosVaultStream.buildPhar03Header(
            VaultCipherSuite.CASCADE_AES_KUZNYECHIK,
            fastIterations,
            smallChunkSize,
            salt,
            baseNonce
        )
        val pbkdf2 = CryptoVaultEngine.deriveKeyPbkdf2(password.copyOf(), salt, fastIterations)
        val prk = HkdfSha256.extract(salt, pbkdf2)
        val kInnerKuz = HkdfSha256.expand(prk, "pharos-v3-cascade-kuz-enc".toByteArray(Charsets.US_ASCII), 32)
        val kInnerMac = HkdfSha256.expand(prk, "pharos-v3-cascade-kuz-mac".toByteArray(Charsets.US_ASCII), 32)
        val kOuterAes = HkdfSha256.expand(prk, "pharos-v3-cascade-aes-gcm".toByteArray(Charsets.US_ASCII), 32)
        val innerBaseNonce = HkdfSha256.expand(prk, "pharos-v3-cascade-inner-nonce".toByteArray(Charsets.US_ASCII), 12)

        val innerNonce = PharosVaultStream.deriveChunkNonce(innerBaseNonce, 0L)
        val innerPayload = ByteArray(payload.size + PharosVaultStream.KUZNYECHIK_MAC_BYTES)
        val kuz = KuznyechikEngine(kInnerKuz)
        kuz.ctrCrypt(innerNonce, payload, 0, payload.size, innerPayload, 0)
        kuz.wipe()

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(kInnerMac, "HmacSHA256"))
        mac.update(header)
        mac.update("inner".toByteArray(Charsets.US_ASCII))
        mac.update(ByteBuffer.allocate(9).putLong(0L).put(0x01).array())
        mac.update(innerNonce)
        mac.update(ByteBuffer.allocate(4).putInt(payload.size).array())
        mac.update(innerPayload, 0, payload.size)
        val innerTag = mac.doFinal()
        // Flip one bit inside the inner HMAC before wrapping in a valid outer AES-256-GCM layer.
        innerTag[innerTag.lastIndex] = (innerTag.last().toInt() xor 0x01).toByte()
        System.arraycopy(innerTag, 0, innerPayload, payload.size, innerTag.size)

        val outerNonce = PharosVaultStream.deriveChunkNonce(baseNonce, 0L)
        val outerAad = ByteBuffer.allocate(header.size + 5 + 9)
            .put(header)
            .put("outer".toByteArray(Charsets.US_ASCII))
            .putLong(0L)
            .put(0x01)
            .array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kOuterAes, "AES"), GCMParameterSpec(128, outerNonce))
        cipher.updateAAD(outerAad)
        val outerCt = cipher.doFinal(innerPayload)

        val forged = ByteArrayOutputStream().apply {
            write(header)
            write(ByteBuffer.allocate(4).putInt(outerCt.size).array())
            write(outerCt)
        }.toByteArray()

        assertAuthFailure(forged, "cascade-pass")
    }

    @Test fun inspectCipherSuiteOnBytesStreamAndFile() {
        val payload = "inspect-suite".toByteArray(Charsets.UTF_8)
        val atel = CryptoVaultEngine.encrypt(payload, "pw".toCharArray())
        val phar02 = PharosVaultStream.encryptBytes(
            payload, "pw".toCharArray(), smallChunkSize, fastIterations, VaultCipherSuite.AES_256_GCM
        )
        val kuz = PharosVaultStream.encryptBytes(
            payload, "pw".toCharArray(), smallChunkSize, fastIterations, VaultCipherSuite.KUZNYECHIK_256
        )
        val cascade = PharosVaultStream.encryptBytes(
            payload, "pw".toCharArray(), smallChunkSize, fastIterations, VaultCipherSuite.CASCADE_AES_KUZNYECHIK
        )

        val cases = listOf(
            atel to VaultCipherSuite.AES_256_GCM,
            phar02 to VaultCipherSuite.AES_256_GCM,
            kuz to VaultCipherSuite.KUZNYECHIK_256,
            cascade to VaultCipherSuite.CASCADE_AES_KUZNYECHIK
        )
        cases.forEach { (bytes, expected) ->
            assertEquals(expected, PharosVaultStream.inspectCipherSuite(bytes))
            assertEquals(expected, PharosVaultStream.inspectCipherSuite(ByteArrayInputStream(bytes)))
            val tmp = File.createTempFile("pharos-suite-test-", ".bin")
            try {
                tmp.writeBytes(bytes)
                assertEquals(expected, PharosVaultStream.inspectCipherSuite(tmp))
            } finally {
                tmp.delete()
            }
        }

        // Garbage, short, and unknown suite inputs return null.
        assertNull(PharosVaultStream.inspectCipherSuite(ByteArray(0)))
        assertNull(PharosVaultStream.inspectCipherSuite("PHAR".toByteArray(Charsets.US_ASCII)))
        assertNull(PharosVaultStream.inspectCipherSuite("PHAR03".toByteArray(Charsets.US_ASCII)))
        assertNull(PharosVaultStream.inspectCipherSuite("GARBAGE123456".toByteArray(Charsets.US_ASCII)))
        assertNull(PharosVaultStream.inspectCipherSuite(kuz.copyOf().also { it[8] = 0x7F }))
        assertNull(PharosVaultStream.inspectCipherSuite(File("does-not-exist-pharos-suite.bin")))
    }

    @Test fun inspectCipherSuiteRejectsPhrk01TruncatedAndMalformedHeaders() {
        val payload = "inspect-adversarial".toByteArray(Charsets.UTF_8)
        val masterKey = ByteArray(PharosVaultStream.KEY_BYTES) { (it + 5).toByte() }
        val phrkOut = ByteArrayOutputStream()
        PharosVaultStream.encryptStreamWithKey(
            ByteArrayInputStream(payload),
            phrkOut,
            masterKey,
            chunkSize = smallChunkSize
        )
        assertNull(PharosVaultStream.inspectCipherSuite(phrkOut.toByteArray()))

        val atel = CryptoVaultEngine.encrypt(payload, "pw".toCharArray())
        val phar02 = PharosVaultStream.encryptBytes(
            payload, "pw".toCharArray(), smallChunkSize, fastIterations, VaultCipherSuite.AES_256_GCM
        )
        val cascade = PharosVaultStream.encryptBytes(
            payload, "pw".toCharArray(), smallChunkSize, fastIterations, VaultCipherSuite.CASCADE_AES_KUZNYECHIK
        )

        // Truncated headers must return null.
        assertNull(PharosVaultStream.inspectCipherSuite(cascade.copyOfRange(0, 9)))
        assertNull(PharosVaultStream.inspectCipherSuite(cascade.copyOfRange(0, PharosVaultStream.PHAR03_HEADER_BYTES - 1)))
        assertNull(PharosVaultStream.inspectCipherSuite(phar02.copyOfRange(0, 6)))
        assertNull(PharosVaultStream.inspectCipherSuite(phar02.copyOfRange(0, PharosVaultStream.HEADER_BYTES - 1)))
        assertNull(PharosVaultStream.inspectCipherSuite(atel.copyOfRange(0, 6)))
        assertNull(PharosVaultStream.inspectCipherSuite(atel.copyOfRange(0, CryptoVaultEngine.HEADER_BYTES - 1)))

        // Malformed KDF id, iterations, and chunkSize must return null.
        assertNull(PharosVaultStream.inspectCipherSuite(cascade.copyOf().also { it[7] = 0x02 }))
        assertNull(PharosVaultStream.inspectCipherSuite(cascade.copyOf().also {
            ByteBuffer.wrap(it, 9, 4).putInt(1_000)
        }))
        assertNull(PharosVaultStream.inspectCipherSuite(cascade.copyOf().also {
            ByteBuffer.wrap(it, 13, 4).putInt(512)
        }))
        assertNull(PharosVaultStream.inspectCipherSuite(phar02.copyOf().also { it[7] = 0x02 }))
        assertNull(PharosVaultStream.inspectCipherSuite(phar02.copyOf().also {
            ByteBuffer.wrap(it, 8, 4).putInt(1_000)
        }))
        assertNull(PharosVaultStream.inspectCipherSuite(phar02.copyOf().also {
            ByteBuffer.wrap(it, 12, 4).putInt(512)
        }))
        assertNull(PharosVaultStream.inspectCipherSuite(atel.copyOf().also { it[6] = 0x02 }))
        assertNull(PharosVaultStream.inspectCipherSuite(atel.copyOf().also {
            ByteBuffer.wrap(it, 7, 4).putInt(1_000)
        }))
    }

    @Test fun phar03DowngradedToPhar02MagicAndVersionRejected() {
        val payload = ByteArray(smallChunkSize + 33) { (it * 5 + 3).toByte() }
        listOf(VaultCipherSuite.KUZNYECHIK_256, VaultCipherSuite.CASCADE_AES_KUZNYECHIK).forEach { suite ->
            val envelope = PharosVaultStream.encryptBytes(
                payload,
                "correct".toCharArray(),
                smallChunkSize,
                fastIterations,
                suite
            )
            // Magic changed to PHAR02 while version remains 0x03.
            val magicOnly = envelope.copyOf().also { it[5] = '2'.code.toByte() }
            assertNull(PharosVaultStream.inspectCipherSuite(magicOnly))
            assertAuthFailure(magicOnly, "correct")

            // Both magic changed to PHAR02 and version downgraded to 0x02.
            val magicAndVersion = magicOnly.copyOf().also { it[6] = PharosVaultStream.VERSION }
            assertAuthFailure(magicAndVersion, "correct")
            val anyPw = "correct".toCharArray()
            var anyFailed = false
            try {
                CryptoVaultEngine.decryptAny(magicAndVersion, anyPw)
            } catch (_: DecryptionAuthException) {
                anyFailed = true
            } finally {
                assertTrue(anyPw.all { it == '\u0000' })
            }
            assertTrue("decryptAny must reject downgraded $suite", anyFailed)
        }
    }

    @Test fun ctrCounterOverflowAndOverlappingSliceGuards() {
        val key = hex("8899aabbccddeeff0011223344556677fedcba98765432100123456789abcdef")
        val nonce = ByteArray(KuznyechikEngine.NONCE_BYTES) { (it + 3).toByte() }
        val engine = KuznyechikEngine(key)
        try {
            // Exact upper boundary 0xFFFFFFFF succeeds for 16 bytes, overflows for 17 bytes.
            val oneBlock = ByteArray(KuznyechikEngine.BLOCK_BYTES) { it.toByte() }
            val outOne = ByteArray(oneBlock.size)
            engine.ctrCryptFromCounter(nonce, 0xFFFFFFFFL, oneBlock, 0, oneBlock.size, outOne, 0)
            assertFalse(oneBlock.contentEquals(outOne))
            val decOne = ByteArray(oneBlock.size)
            engine.ctrCryptFromCounter(nonce, 0xFFFFFFFFL, outOne, 0, outOne.size, decOne, 0)
            assertArrayEquals(oneBlock, decOne)

            val seventeen = ByteArray(KuznyechikEngine.BLOCK_BYTES + 1)
            var overflowed = false
            try {
                engine.ctrCryptFromCounter(nonce, 0xFFFFFFFFL, seventeen, 0, seventeen.size, ByteArray(seventeen.size), 0)
            } catch (_: IllegalStateException) {
                overflowed = true
            }
            assertTrue("counter 0xFFFFFFFF with 17 bytes must overflow", overflowed)

            // 0xFFFFFFFE succeeds for 32 bytes, overflows for 33 bytes.
            val thirtyTwo = ByteArray(KuznyechikEngine.BLOCK_BYTES * 2) { (it + 7).toByte() }
            engine.ctrCryptFromCounter(nonce, 0xFFFFFFFEL, thirtyTwo, 0, thirtyTwo.size, ByteArray(thirtyTwo.size), 0)
            var overflowedTwo = false
            try {
                engine.ctrCryptFromCounter(
                    nonce,
                    0xFFFFFFFEL,
                    ByteArray(33),
                    0,
                    33,
                    ByteArray(33),
                    0
                )
            } catch (_: IllegalStateException) {
                overflowedTwo = true
            }
            assertTrue("counter 0xFFFFFFFE with 33 bytes must overflow", overflowedTwo)

            // Out-of-range initial counters rejected.
            listOf(0L, -1L, 0x1_0000_0000L).forEach { badCounter ->
                var rejected = false
                try {
                    engine.ctrCryptFromCounter(nonce, badCounter, oneBlock, 0, oneBlock.size, outOne, 0)
                } catch (_: IllegalArgumentException) {
                    rejected = true
                }
                assertTrue("initialCounter=$badCounter must be rejected", rejected)
            }

            // Forward-overlapping slice rejected; backward-overlapping slice matches reference.
            val overlap = ByteArray(24) { (it * 11 + 1).toByte() }
            val refOut = ByteArray(16)
            engine.ctrCrypt(nonce, overlap, 0, 16, refOut, 0)
            var forwardRejected = false
            try {
                engine.ctrCrypt(nonce, overlap, 0, 16, overlap, 1)
            } catch (_: IllegalArgumentException) {
                forwardRejected = true
            }
            assertTrue("forward overlapping slice must be rejected", forwardRejected)

            val backOverlap = ByteArray(24) { (it * 11 + 1).toByte() }
            val backRef = ByteArray(16)
            engine.ctrCrypt(nonce, backOverlap, 1, 16, backRef, 0)
            engine.ctrCrypt(nonce, backOverlap, 1, 16, backOverlap, 0)
            assertArrayEquals(backRef, backOverlap.copyOfRange(0, 16))
        } finally {
            engine.wipe()
        }
    }

    @Test fun phar03RejectsEmptyNonFinalChunkAndBadChunkLengths() {
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES) { 0x31 }
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES) { 0x42 }
        val password = "empty-v3-pass".toCharArray()
        val pbkdf2 = CryptoVaultEngine.deriveKeyPbkdf2(password.copyOf(), salt, fastIterations)
        val prk = HkdfSha256.extract(salt, pbkdf2)

        // KUZNYECHIK_256 with forged valid-MAC empty non-final chunk.
        val kuzHeader = PharosVaultStream.buildPhar03Header(
            VaultCipherSuite.KUZNYECHIK_256,
            fastIterations,
            smallChunkSize,
            salt,
            baseNonce
        )
        val kKuz = HkdfSha256.expand(prk, "pharos-v3-kuz-ctr-enc".toByteArray(Charsets.US_ASCII), 32)
        val kMac = HkdfSha256.expand(prk, "pharos-v3-kuz-ctr-mac".toByteArray(Charsets.US_ASCII), 32)
        val kuzMac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(kMac, "HmacSHA256")) }
        val kuzNonce0 = PharosVaultStream.deriveChunkNonce(baseNonce, 0L)
        kuzMac.update(kuzHeader)
        kuzMac.update(ByteBuffer.allocate(9).putLong(0L).put(0x00).array())
        kuzMac.update(kuzNonce0)
        kuzMac.update(ByteBuffer.allocate(4).putInt(0).array())
        val kuzTag0 = kuzMac.doFinal()

        val kuzNonce1 = PharosVaultStream.deriveChunkNonce(baseNonce, 1L)
        val tailPlain = "tail".toByteArray(Charsets.UTF_8)
        val tailCt = ByteArray(tailPlain.size)
        KuznyechikEngine(kKuz).also {
            it.ctrCrypt(kuzNonce1, tailPlain, 0, tailPlain.size, tailCt, 0)
            it.wipe()
        }
        kuzMac.reset()
        kuzMac.update(kuzHeader)
        kuzMac.update(ByteBuffer.allocate(9).putLong(1L).put(0x01).array())
        kuzMac.update(kuzNonce1)
        kuzMac.update(ByteBuffer.allocate(4).putInt(tailCt.size).array())
        kuzMac.update(tailCt)
        val kuzTag1 = kuzMac.doFinal()

        val forgedKuz = ByteArrayOutputStream().apply {
            write(kuzHeader)
            write(ByteBuffer.allocate(4).putInt(kuzTag0.size).array())
            write(kuzTag0)
            write(ByteBuffer.allocate(4).putInt(tailCt.size + kuzTag1.size).array())
            write(tailCt)
            write(kuzTag1)
        }.toByteArray()
        var kuzRejected = false
        try {
            PharosVaultStream.decryptBytes(forgedKuz, password.copyOf())
        } catch (error: DecryptionAuthException) {
            kuzRejected = error.message?.contains("Empty non-final", ignoreCase = true) == true
        }
        assertTrue("KUZNYECHIK_256 must reject empty non-final chunk", kuzRejected)

        // Malformed chunk lengths rejected for both PHAR03 suites.
        val cascadeHeader = PharosVaultStream.buildPhar03Header(
            VaultCipherSuite.CASCADE_AES_KUZNYECHIK,
            fastIterations,
            smallChunkSize,
            salt,
            baseNonce
        )
        listOf(
            kuzHeader to listOf(-1, 0, PharosVaultStream.KUZNYECHIK_MAC_BYTES - 1, smallChunkSize + PharosVaultStream.KUZNYECHIK_MAC_BYTES + 1, Int.MAX_VALUE),
            cascadeHeader to listOf(-1, 0, PharosVaultStream.KUZNYECHIK_MAC_BYTES + CryptoVaultEngine.TAG_BYTES - 1, smallChunkSize + PharosVaultStream.KUZNYECHIK_MAC_BYTES + CryptoVaultEngine.TAG_BYTES + 1, Int.MAX_VALUE)
        ).forEach { (hdr, lengths) ->
            lengths.forEach { badLen ->
                val crafted = ByteArrayOutputStream().apply {
                    write(hdr)
                    write(ByteBuffer.allocate(4).putInt(badLen).array())
                    write(ByteArray(32))
                }.toByteArray()
                assertAuthFailure(crafted, "empty-v3-pass")
            }
        }
    }

    @Test fun hkdfDomainSeparationProducesIndependentKeysAndNonces() {
        val salt = ByteArray(CryptoVaultEngine.SALT_BYTES) { (it * 3 + 1).toByte() }
        val baseNonce = ByteArray(CryptoVaultEngine.IV_BYTES) { (it + 9).toByte() }
        val pbkdf2 = CryptoVaultEngine.deriveKeyPbkdf2("domain-sep".toCharArray(), salt, fastIterations)
        val prk = HkdfSha256.extract(salt, pbkdf2)

        val derivedKeys = listOf(
            HkdfSha256.expand(prk, "pharos-v3-kuz-ctr-enc".toByteArray(Charsets.US_ASCII), 32),
            HkdfSha256.expand(prk, "pharos-v3-kuz-ctr-mac".toByteArray(Charsets.US_ASCII), 32),
            HkdfSha256.expand(prk, "pharos-v3-cascade-kuz-enc".toByteArray(Charsets.US_ASCII), 32),
            HkdfSha256.expand(prk, "pharos-v3-cascade-kuz-mac".toByteArray(Charsets.US_ASCII), 32),
            HkdfSha256.expand(prk, "pharos-v3-cascade-aes-gcm".toByteArray(Charsets.US_ASCII), 32)
        )
        for (i in derivedKeys.indices) {
            assertFalse("derived key $i must differ from PBKDF2 key", derivedKeys[i].contentEquals(pbkdf2))
            for (j in i + 1 until derivedKeys.size) {
                assertFalse("derived keys $i and $j must be distinct", derivedKeys[i].contentEquals(derivedKeys[j]))
            }
        }
        val innerBaseNonce = HkdfSha256.expand(prk, "pharos-v3-cascade-inner-nonce".toByteArray(Charsets.US_ASCII), 12)
        assertFalse("innerBaseNonce must differ from outer baseNonce", innerBaseNonce.contentEquals(baseNonce))
    }
}
