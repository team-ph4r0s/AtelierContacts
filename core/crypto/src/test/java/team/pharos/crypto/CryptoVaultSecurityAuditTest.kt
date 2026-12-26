package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Security regression audit tests for [CryptoVaultEngine] (`ATEL01`) and
 * [PharosVaultStream] (`PHAR02` / `PHRK01`).
 */
class CryptoVaultSecurityAuditTest {
    private val fastIterations = CryptoVaultEngine.MIN_ITERATIONS
    private val smallChunkSize = PharosVaultStream.MIN_CHUNK_SIZE

    private fun splitPhar02Chunks(envelope: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, PharosVaultStream.HEADER_BYTES)
        val chunks = mutableListOf<ByteArray>()
        var offset = PharosVaultStream.HEADER_BYTES
        while (offset < envelope.size) {
            val chunkLen = ByteBuffer.wrap(envelope, offset, Int.SIZE_BYTES).int
            val end = offset + Int.SIZE_BYTES + chunkLen
            chunks += envelope.copyOfRange(offset, end)
            offset = end
        }
        assertEquals(envelope.size, offset)
        return header to chunks
    }

    private fun splitPhrk01Chunks(envelope: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, PharosVaultStream.PHRK01_HEADER_BYTES)
        val chunks = mutableListOf<ByteArray>()
        var offset = PharosVaultStream.PHRK01_HEADER_BYTES
        while (offset < envelope.size) {
            val chunkLen = ByteBuffer.wrap(envelope, offset, Int.SIZE_BYTES).int
            val end = offset + Int.SIZE_BYTES + chunkLen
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

    private fun flipBit(bytes: ByteArray, index: Int, mask: Int = 0x01): ByteArray =
        bytes.copyOf().also { it[index] = (it[index].toInt() xor mask).toByte() }

    private fun assertPhar02Rejected(
        envelope: ByteArray,
        password: String = "audit-passphrase",
        label: String
    ) {
        val pw = password.toCharArray()
        var thrown = false
        try {
            PharosVaultStream.decryptBytes(envelope, pw)
        } catch (_: DecryptionAuthException) {
            thrown = true
        } finally {
            assertTrue("$label: caller passphrase must be wiped", pw.all { it == '\u0000' })
        }
        assertTrue("$label: expected DecryptionAuthException", thrown)
    }

    private fun assertAtel01Rejected(
        envelope: ByteArray,
        password: String = "audit-passphrase",
        label: String
    ) {
        val pw = password.toCharArray()
        var thrown = false
        try {
            CryptoVaultEngine.decrypt(envelope, pw)
        } catch (_: DecryptionAuthException) {
            thrown = true
        } finally {
            assertTrue("$label: caller passphrase must be wiped", pw.all { it == '\u0000' })
        }
        assertTrue("$label: expected DecryptionAuthException", thrown)
    }

    private fun assertPhrk01Rejected(
        envelope: ByteArray,
        masterKey: ByteArray,
        associatedContext: ByteArray? = null,
        label: String
    ) {
        val keySnapshot = masterKey.copyOf()
        val out = ByteArrayOutputStream()
        var thrown = false
        try {
            PharosVaultStream.decryptStreamWithKey(
                input = ByteArrayInputStream(envelope),
                output = out,
                masterKey = masterKey,
                associatedContext = associatedContext
            )
        } catch (_: DecryptionAuthException) {
            thrown = true
        } finally {
            assertArrayEquals("$label: caller masterKey must remain intact", keySnapshot, masterKey)
        }
        assertTrue("$label: expected DecryptionAuthException", thrown)
    }

    private fun deterministicPayload(size: Int, seed: Int = 0x5A): ByteArray =
        ByteArray(size) { i -> ((i * 37 + seed) xor (i ushr 8)).toByte() }

    private fun testMasterKey(seed: Byte = 0x33): ByteArray =
        ByteArray(PharosVaultStream.KEY_BYTES) { i -> (seed + i * 13).toByte() }

    private fun encryptPhrk01(
        payload: ByteArray,
        masterKey: ByteArray,
        chunkSize: Int = smallChunkSize,
        associatedContext: ByteArray? = null
    ): ByteArray {
        val out = ByteArrayOutputStream()
        PharosVaultStream.encryptStreamWithKey(
            input = ByteArrayInputStream(payload),
            output = out,
            masterKey = masterKey,
            chunkSize = chunkSize,
            associatedContext = associatedContext
        )
        return out.toByteArray()
    }

    private fun ByteArray.toHexKey(): String {
        val chars = "0123456789abcdef"
        val sb = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            sb.append(chars[v ushr 4])
            sb.append(chars[v and 0x0F])
        }
        return sb.toString()
    }

    @Test
    fun fresh12ByteNonceAnd32ByteSaltUniqueAcross100Phar02Encryptions() {
        val plaintext = "identical-plaintext-for-nonce-uniqueness-audit".toByteArray(Charsets.UTF_8)
        val salts = HashSet<String>(100)
        val nonces = HashSet<String>(100)
        val envelopes = HashSet<String>(100)

        repeat(100) {
            val encrypted = PharosVaultStream.encryptBytes(
                plaintext = plaintext,
                password = "identical-passphrase".toCharArray(),
                chunkSize = smallChunkSize,
                iterations = fastIterations
            )
            val salt = encrypted.copyOfRange(16, 48)
            val baseNonce = encrypted.copyOfRange(48, 60)
            assertEquals(CryptoVaultEngine.SALT_BYTES, salt.size)
            assertEquals(CryptoVaultEngine.IV_BYTES, baseNonce.size)
            assertEquals(32, salt.size)
            assertEquals(12, baseNonce.size)
            salts.add(salt.toHexKey())
            nonces.add(baseNonce.toHexKey())
            envelopes.add(encrypted.toHexKey())
        }

        assertEquals("all 100 PHAR02 salts must be unique", 100, salts.size)
        assertEquals("all 100 PHAR02 base nonces must be unique", 100, nonces.size)
        assertEquals("all 100 PHAR02 ciphertexts must be unique", 100, envelopes.size)
    }

    @Test
    fun fresh12ByteIvAnd32ByteSaltUniqueAcrossConsecutiveAtel01Encryptions() {
        val plaintext = "identical-atel01-audit-payload".toByteArray(Charsets.UTF_8)
        val salts = HashSet<String>(5)
        val ivs = HashSet<String>(5)
        val envelopes = HashSet<String>(5)

        repeat(5) {
            val encrypted = CryptoVaultEngine.encrypt(plaintext, "identical-passphrase".toCharArray())
            val salt = encrypted.copyOfRange(11, 43)
            val iv = encrypted.copyOfRange(43, 55)
            assertEquals(32, salt.size)
            assertEquals(12, iv.size)
            salts.add(salt.toHexKey())
            ivs.add(iv.toHexKey())
            envelopes.add(encrypted.toHexKey())
        }

        assertEquals("all ATEL01 salts must be unique", 5, salts.size)
        assertEquals("all ATEL01 IVs must be unique", 5, ivs.size)
        assertEquals("all ATEL01 envelopes must be unique", 5, envelopes.size)
    }

    @Test
    fun singleBitFlipInAtel01FieldsAndTagRejectsWithDecryptionAuthException() {
        val payload = "sensitive-atel01-contact-record".toByteArray(Charsets.UTF_8)
        val encrypted = CryptoVaultEngine.encrypt(payload, "audit-passphrase".toCharArray())
        val tagStart = encrypted.size - CryptoVaultEngine.TAG_BYTES

        val offsetsToFlip = listOf(
            0 to "magic[0]",
            5 to "magic[5]",
            6 to "kdfId",
            7 to "iterations[0]",
            10 to "iterations[3]",
            11 to "salt[0]",
            26 to "salt[15]",
            42 to "salt[31]",
            43 to "nonce[0]",
            48 to "nonce[5]",
            54 to "nonce[11]",
            CryptoVaultEngine.HEADER_BYTES to "ciphertext[0]",
            CryptoVaultEngine.HEADER_BYTES + payload.size / 2 to "ciphertext[mid]",
            tagStart - 1 to "ciphertext[last]",
            tagStart to "tag[0]",
            tagStart + 7 to "tag[7]",
            encrypted.lastIndex to "tag[last]"
        )

        for ((offset, label) in offsetsToFlip) {
            assertAtel01Rejected(flipBit(encrypted, offset), label = "ATEL01 $label")
        }
    }

    @Test
    fun singleBitFlipInPhar02SingleChunkNeverEmitsPartialPlaintext() {
        val payload = deterministicPayload(512, seed = 0x21)
        val encrypted = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = "audit-passphrase".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val chunkBodyStart = PharosVaultStream.HEADER_BYTES + Int.SIZE_BYTES
        val tagStart = encrypted.size - CryptoVaultEngine.TAG_BYTES

        val offsetsToFlip = listOf(
            0 to "magic[0]",
            5 to "magic[5]",
            6 to "version",
            7 to "kdfId",
            8 to "iterations[0]",
            11 to "iterations[3]",
            12 to "chunkSize[0]",
            15 to "chunkSize[3]",
            16 to "salt[0]",
            31 to "salt[15]",
            47 to "salt[31]",
            48 to "baseNonce[0]",
            53 to "baseNonce[5]",
            59 to "baseNonce[11]",
            PharosVaultStream.HEADER_BYTES to "chunkLen[0]",
            PharosVaultStream.HEADER_BYTES + 3 to "chunkLen[3]",
            chunkBodyStart to "ciphertext[0]",
            chunkBodyStart + payload.size / 2 to "ciphertext[mid]",
            tagStart - 1 to "ciphertext[last]",
            tagStart to "finalTag[0]",
            tagStart + 8 to "finalTag[8]",
            encrypted.lastIndex to "finalTag[last]"
        )

        for ((offset, label) in offsetsToFlip) {
            val tampered = flipBit(encrypted, offset)
            assertPhar02Rejected(tampered, label = "PHAR02 bytes $label")

            val out = ByteArrayOutputStream()
            val pw = "audit-passphrase".toCharArray()
            var thrown = false
            try {
                PharosVaultStream.decryptStream(ByteArrayInputStream(tampered), out, pw)
            } catch (_: DecryptionAuthException) {
                thrown = true
            } finally {
                assertTrue("PHAR02 stream $label: passphrase must be wiped", pw.all { it == '\u0000' })
            }
            assertTrue("PHAR02 stream $label: expected DecryptionAuthException", thrown)
            assertEquals("PHAR02 stream $label: must emit zero unauthenticated bytes", 0, out.size())
        }
    }

    @Test
    fun singleBitFlipInMultiChunkFinalTagRejectsWithoutEmittingFinalChunkPlaintext() {
        val payload = deterministicPayload(smallChunkSize * 2 + 333, seed = 0x77)
        val encrypted = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = "audit-passphrase".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (header, chunks) = splitPhar02Chunks(encrypted)
        assertEquals(3, chunks.size)

        val finalChunk = chunks.last()
        val finalTagStart = finalChunk.size - CryptoVaultEngine.TAG_BYTES
        for (tagOffset in finalTagStart until finalChunk.size) {
            val modified = chunks.toMutableList()
            modified[modified.lastIndex] = flipBit(finalChunk, tagOffset)
            val tampered = joinChunks(header, modified)

            assertPhar02Rejected(tampered, label = "finalTag byte ${tagOffset - finalTagStart}")

            val streamOut = ByteArrayOutputStream()
            val pw = "audit-passphrase".toCharArray()
            var thrown = false
            try {
                PharosVaultStream.decryptStream(ByteArrayInputStream(tampered), streamOut, pw)
            } catch (_: DecryptionAuthException) {
                thrown = true
            } finally {
                assertTrue(pw.all { it == '\u0000' })
            }
            assertTrue(thrown)
            assertEquals(
                "unauthenticated final chunk must emit zero bytes",
                smallChunkSize * 2,
                streamOut.size()
            )
        }
    }

    @Test
    fun truncatedAndTrailingBytesRejectedForAtel01AndPhar02() {
        val payload = deterministicPayload(smallChunkSize + 175, seed = 0x44)
        val atel = CryptoVaultEngine.encrypt(payload, "audit-passphrase".toCharArray())
        val phar = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = "audit-passphrase".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )

        val atelBadSizes = listOf(
            0,
            CryptoVaultEngine.MAGIC.size,
            CryptoVaultEngine.HEADER_BYTES - 1,
            CryptoVaultEngine.HEADER_BYTES,
            CryptoVaultEngine.HEADER_BYTES + CryptoVaultEngine.TAG_BYTES - 1,
            atel.size - CryptoVaultEngine.TAG_BYTES,
            atel.size - 1
        )
        for (size in atelBadSizes) {
            assertAtel01Rejected(atel.copyOfRange(0, size), label = "ATEL01 truncated to $size")
        }
        assertAtel01Rejected(atel + byteArrayOf(0x00), label = "ATEL01 +1 trailing byte")
        assertAtel01Rejected(atel + ByteArray(16) { it.toByte() }, label = "ATEL01 +16 trailing bytes")

        val pharBadSizes = listOf(
            0,
            PharosVaultStream.MAGIC.size - 1,
            PharosVaultStream.MAGIC.size,
            PharosVaultStream.HEADER_BYTES - 1,
            PharosVaultStream.HEADER_BYTES,
            PharosVaultStream.HEADER_BYTES + 1,
            PharosVaultStream.HEADER_BYTES + 3,
            phar.size - CryptoVaultEngine.TAG_BYTES,
            phar.size - 1
        )
        for (size in pharBadSizes) {
            assertPhar02Rejected(phar.copyOfRange(0, size), label = "PHAR02 truncated to $size")
        }

        val (pharHeader, pharChunks) = splitPhar02Chunks(phar)
        val otherPhar = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = "audit-passphrase".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (_, otherChunks) = splitPhar02Chunks(otherPhar)

        assertPhar02Rejected(phar + byteArrayOf(0x00), label = "PHAR02 +1 trailing byte")
        assertPhar02Rejected(phar + ByteArray(32) { 0x41 }, label = "PHAR02 +32 trailing bytes")
        assertPhar02Rejected(
            joinChunks(pharHeader, pharChunks + listOf(otherChunks.last())),
            label = "PHAR02 +trailing foreign chunk"
        )

        val badLengths = listOf(
            -1,
            0,
            CryptoVaultEngine.TAG_BYTES - 1,
            smallChunkSize + CryptoVaultEngine.TAG_BYTES + 1,
            Int.MAX_VALUE
        )
        for (badLen in badLengths) {
            val crafted = ByteArrayOutputStream()
            crafted.write(pharHeader)
            crafted.write(ByteBuffer.allocate(4).putInt(badLen).array())
            crafted.write(ByteArray(32))
            assertPhar02Rejected(crafted.toByteArray(), label = "PHAR02 bad chunkLen=$badLen")
        }
    }

    @Test
    fun chunkReorderingSwappingTruncationDuplicationAndCrossVaultSplicingRejected() {
        val payload = deterministicPayload(smallChunkSize * 3 + 257, seed = 0x19)
        val vaultA = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = "shared-passphrase".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val vaultB = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = "shared-passphrase".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (headerA, chunksA) = splitPhar02Chunks(vaultA)
        val (_, chunksB) = splitPhar02Chunks(vaultB)
        assertEquals(4, chunksA.size)
        assertEquals(4, chunksB.size)

        val attacks = listOf(
            "swap [0,1]" to listOf(chunksA[1], chunksA[0], chunksA[2], chunksA[3]),
            "swap [2,3] final" to listOf(chunksA[0], chunksA[1], chunksA[3], chunksA[2]),
            "reverse all" to chunksA.reversed(),
            "drop first" to listOf(chunksA[1], chunksA[2], chunksA[3]),
            "drop middle" to listOf(chunksA[0], chunksA[2], chunksA[3]),
            "drop final" to chunksA.dropLast(1),
            "duplicate first" to listOf(chunksA[0], chunksA[0], chunksA[1], chunksA[2], chunksA[3]),
            "duplicate middle" to listOf(chunksA[0], chunksA[1], chunksA[1], chunksA[2], chunksA[3]),
            "splice chunk from vaultB" to listOf(chunksA[0], chunksB[1], chunksA[2], chunksA[3]),
            "splice final from vaultB" to listOf(chunksA[0], chunksA[1], chunksA[2], chunksB[3])
        )
        for ((label, tamperedChunks) in attacks) {
            assertPhar02Rejected(
                envelope = joinChunks(headerA, tamperedChunks),
                password = "shared-passphrase",
                label = "PHAR02 $label"
            )
        }

        val key = testMasterKey()
        val phrkA = encryptPhrk01(payload, key, associatedContext = "ctx-a".toByteArray())
        val phrkB = encryptPhrk01(payload, key, associatedContext = "ctx-b".toByteArray())
        val (phrkHeaderA, phrkChunksA) = splitPhrk01Chunks(phrkA)
        val (_, phrkChunksB) = splitPhrk01Chunks(phrkB)

        assertPhrk01Rejected(
            envelope = joinChunks(phrkHeaderA, listOf(phrkChunksA[1], phrkChunksA[0], phrkChunksA[2], phrkChunksA[3])),
            masterKey = key,
            associatedContext = "ctx-a".toByteArray(),
            label = "PHRK01 swap [0,1]"
        )
        assertPhrk01Rejected(
            envelope = joinChunks(phrkHeaderA, listOf(phrkChunksA[0], phrkChunksB[1], phrkChunksA[2], phrkChunksA[3])),
            masterKey = key,
            associatedContext = "ctx-a".toByteArray(),
            label = "PHRK01 cross-context splice"
        )
        assertPhrk01Rejected(
            envelope = joinChunks(phrkHeaderA, phrkChunksA.dropLast(1)),
            masterKey = key,
            associatedContext = "ctx-a".toByteArray(),
            label = "PHRK01 truncated final chunk"
        )
    }

    @Test
    fun wrongPassphraseRejectedAcrossVariantsAndFormats() {
        val payload = "secret-vault-audit-content".toByteArray(Charsets.UTF_8)
        val correct = "Correct-Passphrase-🔐"
        val atel = CryptoVaultEngine.encrypt(payload, correct.toCharArray())
        val phar = PharosVaultStream.encryptBytes(
            plaintext = payload,
            password = correct.toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )

        val wrongVariants = listOf(
            "correct-passphrase-🔐",
            "Correct-Passphrase-🔐 ",
            " Correct-Passphrase-🔐",
            "Correct-Passphrase-!",
            ""
        )
        for (wrong in wrongVariants) {
            assertAtel01Rejected(atel, password = wrong, label = "ATEL01 wrong='$wrong'")
            assertPhar02Rejected(phar, password = wrong, label = "PHAR02 wrong='$wrong'")

            val pwAny = wrong.toCharArray()
            var anyFailed = false
            try {
                CryptoVaultEngine.decryptAny(phar, pwAny)
            } catch (_: DecryptionAuthException) {
                anyFailed = true
            } finally {
                assertTrue(pwAny.all { it == '\u0000' })
            }
            assertTrue(anyFailed)
        }
    }

    @Test
    fun largeBoundaryPayloadsRoundTripByteForByte() {
        val chunk = PharosVaultStream.DEFAULT_CHUNK_SIZE
        val boundarySizes = listOf(
            chunk - 1,
            chunk,
            chunk + 1,
            chunk * 4,
            chunk * 4 + 1
        )
        val expectedChunkCounts = listOf(1, 1, 2, 4, 5)

        boundarySizes.zip(expectedChunkCounts).forEachIndexed { idx, (size, expectedChunks) ->
            val payload = deterministicPayload(size, seed = 0x10 + idx)
            val encrypted = PharosVaultStream.encryptBytes(
                plaintext = payload,
                password = "large-boundary-pass".toCharArray(),
                chunkSize = chunk,
                iterations = fastIterations
            )
            val (_, chunks) = splitPhar02Chunks(encrypted)
            assertEquals("chunk count for size=$size", expectedChunks, chunks.size)

            val decrypted = PharosVaultStream.decryptBytes(encrypted, "large-boundary-pass".toCharArray())
            assertArrayEquals("round-trip mismatch for size=$size", payload, decrypted)
        }
    }

    @Test
    fun passphraseAndMasterKeyWipingContractsHoldOnSuccessAndFailure() {
        val payload = "wipe-contract-check".toByteArray(Charsets.UTF_8)

        // Passphrase APIs wipe caller CharArray in-place (both success and failure).
        val atelEncPw = "wipe-me".toCharArray()
        val atel = CryptoVaultEngine.encrypt(payload, atelEncPw)
        assertTrue("ATEL01 encrypt wipes caller CharArray", atelEncPw.all { it == '\u0000' })

        val atelDecPw = "wipe-me".toCharArray()
        assertArrayEquals(payload, CryptoVaultEngine.decrypt(atel, atelDecPw))
        assertTrue("ATEL01 decrypt wipes caller CharArray", atelDecPw.all { it == '\u0000' })

        val pharEncPw = "wipe-me".toCharArray()
        val phar = PharosVaultStream.encryptBytes(payload, pharEncPw, smallChunkSize, fastIterations)
        assertTrue("PHAR02 encrypt wipes caller CharArray", pharEncPw.all { it == '\u0000' })

        val pharDecPw = "wipe-me".toCharArray()
        assertArrayEquals(payload, PharosVaultStream.decryptBytes(phar, pharDecPw))
        assertTrue("PHAR02 decrypt wipes caller CharArray", pharDecPw.all { it == '\u0000' })

        val negLimitPw = "wipe-me".toCharArray()
        var negRejected = false
        try {
            PharosVaultStream.decryptStream(
                ByteArrayInputStream(phar),
                ByteArrayOutputStream(),
                negLimitPw,
                maxPlaintextBytes = -1L
            )
        } catch (_: DecryptionAuthException) {
            negRejected = true
        }
        assertTrue(negRejected)
        assertTrue("decryptStream wipes caller CharArray on negative limit", negLimitPw.all { it == '\u0000' })

        val unknownPw = "wipe-me".toCharArray()
        var unknownRejected = false
        try {
            CryptoVaultEngine.decryptAny("BADHDR12345".toByteArray(), unknownPw)
        } catch (_: DecryptionAuthException) {
            unknownRejected = true
        }
        assertTrue(unknownRejected)
        assertTrue("decryptAny wipes caller CharArray on unknown format", unknownPw.all { it == '\u0000' })

        // Empty passphrase is accepted for round-trip and rejected for mismatch.
        val emptyEncrypted = PharosVaultStream.encryptBytes(payload, CharArray(0), smallChunkSize, fastIterations)
        assertArrayEquals(payload, PharosVaultStream.decryptBytes(emptyEncrypted, CharArray(0)))
        assertPhar02Rejected(emptyEncrypted, password = "x", label = "PHAR02 empty vs non-empty")

        // Raw master-key APIs copy internally and preserve caller ByteArray on both success and failure.
        val masterKey = testMasterKey(0x61)
        val masterKeyCopy = masterKey.copyOf()
        val phrk = encryptPhrk01(payload, masterKey)
        assertArrayEquals("encryptStreamWithKey preserves caller masterKey", masterKeyCopy, masterKey)

        val phrkOut = ByteArrayOutputStream()
        PharosVaultStream.decryptStreamWithKey(ByteArrayInputStream(phrk), phrkOut, masterKey)
        assertArrayEquals(payload, phrkOut.toByteArray())
        assertArrayEquals("decryptStreamWithKey preserves caller masterKey", masterKeyCopy, masterKey)

        assertPhrk01Rejected(
            envelope = flipBit(phrk, phrk.lastIndex),
            masterKey = masterKey,
            label = "PHRK01 tampered preserves caller masterKey"
        )
        assertFalse(masterKey.all { it == 0.toByte() })
    }
}
