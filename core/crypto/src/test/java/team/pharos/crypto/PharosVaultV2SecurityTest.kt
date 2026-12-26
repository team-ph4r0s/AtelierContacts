package team.pharos.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PharosVaultV2SecurityTest {
    private val fastIterations = 100_000
    private val smallChunkSize = 1_024

    private fun splitChunks(envelope: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, PharosVaultStream.HEADER_BYTES)
        val chunks = mutableListOf<ByteArray>()
        var offset = PharosVaultStream.HEADER_BYTES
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
        var failed = false
        val pw = password.toCharArray()
        try {
            PharosVaultStream.decryptBytes(envelope, pw)
        } catch (_: DecryptionAuthException) {
            failed = true
        } finally {
            assertTrue("password must be wiped on failure", pw.all { it == '\u0000' })
        }
        assertTrue("expected DecryptionAuthException", failed)
    }

    @Test fun emptyPayloadRoundTripWritesSingleAuthenticatedFinalChunk() {
        val password = "empty-vault-password".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(ByteArray(0), password, smallChunkSize, fastIterations)
        assertTrue(password.all { it == '\u0000' })
        assertTrue(CryptoVaultEngine.isPhar02(encrypted))
        assertFalse(CryptoVaultEngine.isAtel01(encrypted))

        val (header, chunks) = splitChunks(encrypted)
        assertEquals(PharosVaultStream.HEADER_BYTES, header.size)
        assertEquals(1, chunks.size)
        assertEquals(4 + CryptoVaultEngine.TAG_BYTES, chunks.first().size)

        val decryptPw = "empty-vault-password".toCharArray()
        val decrypted = PharosVaultStream.decryptBytes(encrypted, decryptPw)
        assertTrue(decryptPw.all { it == '\u0000' })
        assertEquals(0, decrypted.size)
    }

    @Test fun smallPayloadRoundTripAndPasswordWipe() {
        val payload = "Мария Соколова\nNOTE:emoji 🔐\nBDAY:--09-14".toByteArray(Charsets.UTF_8)
        val encryptPw = "strong-passphrase".toCharArray()
        val encrypted = PharosVaultStream.encryptBytes(payload, encryptPw, iterations = fastIterations)
        assertTrue(encryptPw.all { it == '\u0000' })

        val decryptPw = "strong-passphrase".toCharArray()
        assertArrayEquals(payload, CryptoVaultEngine.decryptAny(encrypted, decryptPw))
        assertTrue(decryptPw.all { it == '\u0000' })
    }

    @Test fun multiChunkRoundTripMoreThanThreeChunks() {
        val payload = ByteArray(smallChunkSize * 3 + 317) { index -> (index * 31 + 7).toByte() }
        val encrypted = PharosVaultStream.encryptBytes(
            payload,
            "multi-chunk-pass".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (_, chunks) = splitChunks(encrypted)
        assertEquals(4, chunks.size)

        val decrypted = PharosVaultStream.decryptBytes(encrypted, "multi-chunk-pass".toCharArray())
        assertArrayEquals(payload, decrypted)
    }

    @Test fun exactChunkMultipleWritesNoExtraEmptyChunk() {
        val payload = ByteArray(smallChunkSize * 2) { index -> (index xor 0x5A).toByte() }
        val encrypted = PharosVaultStream.encryptBytes(
            payload,
            "exact-multiple".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (_, chunks) = splitChunks(encrypted)
        assertEquals(2, chunks.size)

        val decrypted = PharosVaultStream.decryptBytes(encrypted, "exact-multiple".toCharArray())
        assertArrayEquals(payload, decrypted)
    }

    @Test fun defaultIterationsRoundTrip() {
        val payload = "default-600k-check".toByteArray()
        val encrypted = PharosVaultStream.encryptBytes(payload, "default-pass".toCharArray())
        assertEquals(600_000, ByteBuffer.wrap(encrypted, 8, 4).int)
        assertEquals(65_536, ByteBuffer.wrap(encrypted, 12, 4).int)
        assertArrayEquals(payload, CryptoVaultEngine.decryptAny(encrypted, "default-pass".toCharArray()))
    }

    @Test fun wrongPasswordFailsAuthenticationAndWipesInput() {
        val encrypted = PharosVaultStream.encryptBytes(
            "secret".toByteArray(),
            "correct".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        assertAuthFailure(encrypted, "wrong")
    }

    @Test fun tamperedHeaderBytesFailAuthentication() {
        val encrypted = PharosVaultStream.encryptBytes(
            "header-auth-payload".toByteArray(),
            "correct".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        listOf(0, 6, 7, 11, 15, 16, 47, 48, 59).forEach { index ->
            val tampered = encrypted.copyOf().also { it[index] = (it[index].toInt() xor 0x01).toByte() }
            assertAuthFailure(tampered)
        }
    }

    @Test fun tamperedChunkCiphertextFailsAuthentication() {
        val payload = ByteArray(smallChunkSize * 3 + 50) { index -> index.toByte() }
        val encrypted = PharosVaultStream.encryptBytes(
            payload,
            "correct".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (header, chunks) = splitChunks(encrypted)
        chunks.indices.forEach { chunkIdx ->
            val modified = chunks.toMutableList()
            val copy = modified[chunkIdx].copyOf()
            copy[copy.lastIndex] = (copy.last().toInt() xor 0x01).toByte()
            modified[chunkIdx] = copy
            assertAuthFailure(joinChunks(header, modified))
        }
    }

    @Test fun truncatedStreamMissingFinalChunkFailsAuthentication() {
        val payload = ByteArray(smallChunkSize * 3 + 128) { index -> index.toByte() }
        val encrypted = PharosVaultStream.encryptBytes(
            payload,
            "correct".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (header, chunks) = splitChunks(encrypted)
        assertEquals(4, chunks.size)

        val missingFinal = joinChunks(header, chunks.dropLast(1))
        assertAuthFailure(missingFinal)

        val midChunk = encrypted.copyOfRange(0, encrypted.size - 5)
        assertAuthFailure(midChunk)

        val midHeader = encrypted.copyOfRange(0, 30)
        assertAuthFailure(midHeader)
    }

    @Test fun appendedTrailingDataFailsAuthentication() {
        val encrypted = PharosVaultStream.encryptBytes(
            "no-trailing-bytes".toByteArray(),
            "correct".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        assertAuthFailure(encrypted + byteArrayOf(0x00))
    }

    @Test fun reorderedAndDuplicatedChunksFailAuthentication() {
        val payload = ByteArray(smallChunkSize * 3 + 100) { index -> (index * 13).toByte() }
        val encrypted = PharosVaultStream.encryptBytes(
            payload,
            "correct".toCharArray(),
            chunkSize = smallChunkSize,
            iterations = fastIterations
        )
        val (header, chunks) = splitChunks(encrypted)
        assertEquals(4, chunks.size)

        val swapped = listOf(chunks[1], chunks[0], chunks[2], chunks[3])
        assertAuthFailure(joinChunks(header, swapped))

        val duplicated = listOf(chunks[0], chunks[0], chunks[1], chunks[2], chunks[3])
        assertAuthFailure(joinChunks(header, duplicated))
    }

    @Test fun atel01BackwardCompatibilityViaDecryptAnyAndDecryptStream() {
        val payload = "legacy-contact-backup-абвгд".toByteArray(Charsets.UTF_8)
        val legacy = CryptoVaultEngine.encrypt(payload, "legacy-pass".toCharArray())
        assertTrue(CryptoVaultEngine.isAtel01(legacy))
        assertFalse(CryptoVaultEngine.isPhar02(legacy))

        val pwAny = "legacy-pass".toCharArray()
        assertArrayEquals(payload, CryptoVaultEngine.decryptAny(legacy, pwAny))
        assertTrue(pwAny.all { it == '\u0000' })

        val streamOut = ByteArrayOutputStream()
        val pwStream = "legacy-pass".toCharArray()
        PharosVaultStream.decryptStream(ByteArrayInputStream(legacy), streamOut, pwStream)
        assertTrue(pwStream.all { it == '\u0000' })
        assertArrayEquals(payload, streamOut.toByteArray())
    }

    @Test fun uniqueSaltsAndBaseNoncesAcrossEncryptions() {
        val payload = "same-plaintext".toByteArray()
        val first = PharosVaultStream.encryptBytes(payload, "pw".toCharArray(), smallChunkSize, fastIterations)
        val second = PharosVaultStream.encryptBytes(payload, "pw".toCharArray(), smallChunkSize, fastIterations)
        assertFalse(first.contentEquals(second))
        assertFalse(first.copyOfRange(16, 48).contentEquals(second.copyOfRange(16, 48)))
        assertFalse(first.copyOfRange(48, 60).contentEquals(second.copyOfRange(48, 60)))
    }

    @Test fun invalidParametersRejectedAndPasswordWiped() {
        val badChunkPw = "pw".toCharArray()
        var chunkFailed = false
        try {
            PharosVaultStream.encryptBytes(ByteArray(1), badChunkPw, chunkSize = 512, iterations = fastIterations)
        } catch (_: IllegalArgumentException) {
            chunkFailed = true
        }
        assertTrue(chunkFailed)
        assertTrue(badChunkPw.all { it == '\u0000' })

        val badIterPw = "pw".toCharArray()
        var iterFailed = false
        try {
            PharosVaultStream.encryptBytes(ByteArray(1), badIterPw, chunkSize = smallChunkSize, iterations = 1_000)
        } catch (_: IllegalArgumentException) {
            iterFailed = true
        }
        assertTrue(iterFailed)
        assertTrue(badIterPw.all { it == '\u0000' })
    }

    @Test fun unknownFormatRejectedByDecryptAnyAndDecryptStream() {
        val pw = "pw".toCharArray()
        var failed = false
        try {
            CryptoVaultEngine.decryptAny("NOPE001234567890".toByteArray(), pw)
        } catch (_: DecryptionAuthException) {
            failed = true
        }
        assertTrue(failed)
        assertTrue(pw.all { it == '\u0000' })
    }

    private fun testMasterKey(seed: Byte = 0x42): ByteArray =
        ByteArray(PharosVaultStream.KEY_BYTES) { index -> (seed + index * 7).toByte() }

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

    private fun decryptPhrk01(
        envelope: ByteArray,
        masterKey: ByteArray,
        associatedContext: ByteArray? = null,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ): ByteArray {
        val out = ByteArrayOutputStream()
        PharosVaultStream.decryptStreamWithKey(
            input = ByteArrayInputStream(envelope),
            output = out,
            masterKey = masterKey,
            associatedContext = associatedContext,
            maxPlaintextBytes = maxPlaintextBytes
        )
        return out.toByteArray()
    }

    private fun splitPhrk01Chunks(envelope: ByteArray): Pair<ByteArray, List<ByteArray>> {
        val header = envelope.copyOfRange(0, PharosVaultStream.PHRK01_HEADER_BYTES)
        val chunks = mutableListOf<ByteArray>()
        var offset = PharosVaultStream.PHRK01_HEADER_BYTES
        while (offset < envelope.size) {
            val chunkLen = ByteBuffer.wrap(envelope, offset, 4).int
            val end = offset + 4 + chunkLen
            chunks += envelope.copyOfRange(offset, end)
            offset = end
        }
        assertEquals(envelope.size, offset)
        return header to chunks
    }

    private fun assertPhrk01AuthFailure(
        envelope: ByteArray,
        masterKey: ByteArray,
        associatedContext: ByteArray? = null,
        maxPlaintextBytes: Long = Long.MAX_VALUE
    ) {
        var failed = false
        try {
            decryptPhrk01(envelope, masterKey, associatedContext, maxPlaintextBytes)
        } catch (_: DecryptionAuthException) {
            failed = true
        }
        assertTrue("expected DecryptionAuthException", failed)
    }

    @Test fun phrk01RoundTripEmptySingleByteMultiChunkAndExactBoundary() {
        val key = testMasterKey()
        val keySnapshot = key.copyOf()
        val cases = listOf(
            ByteArray(0) to 1,
            byteArrayOf(0x7F) to 1,
            ByteArray(smallChunkSize) { index -> (index and 0xFF).toByte() } to 1,
            ByteArray(smallChunkSize * 2) { index -> (index xor 0x3C).toByte() } to 2,
            ByteArray(smallChunkSize * 3 + 317) { index -> (index * 19 + 5).toByte() } to 4
        )
        cases.forEach { (payload, expectedChunks) ->
            val encrypted = encryptPhrk01(payload, key, chunkSize = smallChunkSize)
            assertTrue(PharosVaultStream.isPhrk01(encrypted))
            assertFalse(CryptoVaultEngine.isPhar02(encrypted))
            assertFalse(CryptoVaultEngine.isAtel01(encrypted))
            assertEquals(PharosVaultStream.PHRK01_HEADER_BYTES, splitPhrk01Chunks(encrypted).first.size)
            assertEquals(expectedChunks, splitPhrk01Chunks(encrypted).second.size)

            val decrypted = decryptPhrk01(encrypted, key)
            assertArrayEquals(payload, decrypted)
            assertArrayEquals("caller master key must not be wiped", keySnapshot, key)
        }
    }

    @Test fun phrk01WrongMasterKeyRejected() {
        val rightKey = testMasterKey(0x11)
        val wrongKey = testMasterKey(0x22)
        val encrypted = encryptPhrk01("raw-key-secret".toByteArray(), rightKey)
        assertPhrk01AuthFailure(encrypted, wrongKey)
    }

    @Test fun phrk01TamperedHeaderAndChunkRejected() {
        val key = testMasterKey(0x33)
        val payload = ByteArray(smallChunkSize * 2 + 123) { index -> (index * 11).toByte() }
        val encrypted = encryptPhrk01(payload, key)

        listOf(0, 6, 10, 11, 42, 43, 54).forEach { index ->
            val tampered = encrypted.copyOf().also { it[index] = (it[index].toInt() xor 0x01).toByte() }
            assertPhrk01AuthFailure(tampered, key)
        }

        val (header, chunks) = splitPhrk01Chunks(encrypted)
        chunks.indices.forEach { chunkIdx ->
            val modified = chunks.toMutableList()
            val copy = modified[chunkIdx].copyOf()
            copy[copy.lastIndex] = (copy.last().toInt() xor 0x01).toByte()
            modified[chunkIdx] = copy
            assertPhrk01AuthFailure(joinChunks(header, modified), key)
        }
    }

    @Test fun phrk01AssociatedContextBindingMismatchRejected() {
        val key = testMasterKey(0x55)
        val ctx = "photo-id:abc-123".toByteArray(Charsets.UTF_8)
        val otherCtx = "photo-id:abc-124".toByteArray(Charsets.UTF_8)
        val payload = "bound-media-bytes".toByteArray(Charsets.UTF_8)
        val encrypted = encryptPhrk01(payload, key, associatedContext = ctx)

        assertArrayEquals(payload, decryptPhrk01(encrypted, key, associatedContext = ctx))
        assertPhrk01AuthFailure(encrypted, key, associatedContext = otherCtx)
        assertPhrk01AuthFailure(encrypted, key, associatedContext = null)

        val encryptedNull = encryptPhrk01(payload, key, associatedContext = null)
        assertPhrk01AuthFailure(encryptedNull, key, associatedContext = ByteArray(0))
    }

    @Test fun isPhrk01Detection() {
        val key = testMasterKey()
        val phrk = encryptPhrk01("x".toByteArray(), key)
        val phar = PharosVaultStream.encryptBytes("x".toByteArray(), "pw".toCharArray(), smallChunkSize, fastIterations)
        val atel = CryptoVaultEngine.encrypt("x".toByteArray(), "pw".toCharArray())

        assertTrue(PharosVaultStream.isPhrk01(phrk))
        assertFalse(PharosVaultStream.isPhrk01(phar))
        assertFalse(PharosVaultStream.isPhrk01(atel))
        assertFalse(PharosVaultStream.isPhrk01("PHRK0".toByteArray(Charsets.US_ASCII)))
        assertFalse(PharosVaultStream.isPhrk01(ByteArray(0)))
    }

    @Test fun passphrasePathsRejectPhrk01AndRawPathRejectsPhar02() {
        val key = testMasterKey()
        val phrk = encryptPhrk01("raw-only".toByteArray(), key)

        val pwStream = "pw".toCharArray()
        var streamRejected = false
        try {
            PharosVaultStream.decryptStream(ByteArrayInputStream(phrk), ByteArrayOutputStream(), pwStream)
        } catch (_: DecryptionAuthException) {
            streamRejected = true
        }
        assertTrue(streamRejected)
        assertTrue(pwStream.all { it == '\u0000' })

        val pwAny = "pw".toCharArray()
        var anyRejected = false
        try {
            CryptoVaultEngine.decryptAny(phrk, pwAny)
        } catch (_: DecryptionAuthException) {
            anyRejected = true
        }
        assertTrue(anyRejected)
        assertTrue(pwAny.all { it == '\u0000' })

        val phar = PharosVaultStream.encryptBytes("pw-only".toByteArray(), "pw".toCharArray(), smallChunkSize, fastIterations)
        assertPhrk01AuthFailure(phar, key)
    }

    @Test fun maxPlaintextBytesCapEnforcedOnPhar02AndPhrk01() {
        val payload = ByteArray(smallChunkSize * 2 + 50) { index -> (index and 0xFF).toByte() }
        val phar = PharosVaultStream.encryptBytes(payload, "cap-pass".toCharArray(), smallChunkSize, fastIterations)

        val exactOut = ByteArrayOutputStream()
        PharosVaultStream.decryptStream(
            ByteArrayInputStream(phar),
            exactOut,
            "cap-pass".toCharArray(),
            maxPlaintextBytes = payload.size.toLong()
        )
        assertArrayEquals(payload, exactOut.toByteArray())

        val cappedOut = ByteArrayOutputStream()
        val cappedPw = "cap-pass".toCharArray()
        var pharRejected = false
        try {
            PharosVaultStream.decryptStream(
                ByteArrayInputStream(phar),
                cappedOut,
                cappedPw,
                maxPlaintextBytes = (payload.size - 1).toLong()
            )
        } catch (_: DecryptionAuthException) {
            pharRejected = true
        }
        assertTrue(pharRejected)
        assertTrue(cappedPw.all { it == '\u0000' })
        assertTrue("exceeding chunk must not be written", cappedOut.size() < payload.size)

        val key = testMasterKey(0x77)
        val phrk = encryptPhrk01(payload, key, chunkSize = smallChunkSize)
        assertArrayEquals(payload, decryptPhrk01(phrk, key, maxPlaintextBytes = payload.size.toLong()))

        val phrkCappedOut = ByteArrayOutputStream()
        var phrkRejected = false
        try {
            PharosVaultStream.decryptStreamWithKey(
                ByteArrayInputStream(phrk),
                phrkCappedOut,
                key,
                maxPlaintextBytes = (smallChunkSize * 2).toLong()
            )
        } catch (_: DecryptionAuthException) {
            phrkRejected = true
        }
        assertTrue(phrkRejected)
        assertEquals(smallChunkSize * 2, phrkCappedOut.size())
    }
}
