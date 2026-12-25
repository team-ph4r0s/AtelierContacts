package team.pharos.dialer

import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.RecordingRuleEvaluator
import team.pharos.dialer.recording.SimpleRecordingRule
import team.pharos.dialer.recording.WaveformSampler
import team.pharos.dialer.recording.decryptStreamBytes
import team.pharos.dialer.recording.encryptStreamBytes

class RecordingEngineAndRulesTest {

    // region RecordingRuleEvaluator

    @Test
    fun shouldAutoRecord_offAlwaysReturnsFalseEvenWithAllowRule() {
        val rules = listOf(SimpleRecordingRule(targetNumber = "+79991234567", allow = true))
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.OFF,
                phoneNumber = "+79991234567",
                isKnownContact = false,
                rules = rules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.OFF,
                phoneNumber = "8 (999) 123-45-67",
                isKnownContact = true,
                rules = rules
            )
        )
    }

    @Test
    fun shouldAutoRecord_allCallsRecordsUnlessNormalizedRuDenyMatches() {
        val denyRules = listOf(SimpleRecordingRule(targetNumber = "8 (999) 123-45-67", allow = false))
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALL_CALLS,
                phoneNumber = "+79990001122",
                isKnownContact = true,
                rules = denyRules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALL_CALLS,
                phoneNumber = "+79991234567",
                isKnownContact = false,
                rules = denyRules
            )
        )
    }

    @Test
    fun shouldAutoRecord_unknownOnlyRespectsContactStatusAndRuleOverrides() {
        val rules = listOf(
            SimpleRecordingRule(targetNumber = "+79991112233", allow = true),
            SimpleRecordingRule(targetNumber = "8 (999) 444-55-66", allow = false)
        )

        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.UNKNOWN_ONLY,
                phoneNumber = "+79990000001",
                isKnownContact = true,
                rules = rules
            )
        )
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.UNKNOWN_ONLY,
                phoneNumber = "8 (999) 111-22-33",
                isKnownContact = true,
                rules = rules
            )
        )
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.UNKNOWN_ONLY,
                phoneNumber = "+79990000002",
                isKnownContact = false,
                rules = rules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.UNKNOWN_ONLY,
                phoneNumber = "+79994445566",
                isKnownContact = false,
                rules = rules
            )
        )
    }

    @Test
    fun shouldAutoRecord_allowlistOnlyMatchesOnlyAllowedNumbers() {
        val rules = listOf(SimpleRecordingRule(targetNumber = "8 (999) 123-45-67", allow = true))
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALLOWLIST_ONLY,
                phoneNumber = "+79991234567",
                isKnownContact = true,
                rules = rules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALLOWLIST_ONLY,
                phoneNumber = "+79997654321",
                isKnownContact = false,
                rules = rules
            )
        )
    }

    @Test
    fun shouldAutoRecord_exceptDenylistRecordsUnlessDenied() {
        val rules = listOf(SimpleRecordingRule(targetNumber = "+74950001122", allow = false))
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.EXCEPT_DENYLIST,
                phoneNumber = "+74950009988",
                isKnownContact = true,
                rules = rules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.EXCEPT_DENYLIST,
                phoneNumber = "8 (495) 000-11-22",
                isKnownContact = false,
                rules = rules
            )
        )
    }

    @Test
    fun shouldAutoRecord_denyOverridesAllowOnExactConflict() {
        val conflictingRules = listOf(
            SimpleRecordingRule(targetNumber = "+79991234567", allow = true),
            SimpleRecordingRule(targetNumber = "8 (999) 123-45-67", allow = false)
        )
        for (mode in listOf(
            AutoRecordMode.ALL_CALLS,
            AutoRecordMode.UNKNOWN_ONLY,
            AutoRecordMode.ALLOWLIST_ONLY,
            AutoRecordMode.EXCEPT_DENYLIST
        )) {
            assertFalse(
                "Expected deny precedence for mode $mode",
                RecordingRuleEvaluator.shouldAutoRecord(
                    mode = mode,
                    phoneNumber = "+79991234567",
                    isKnownContact = false,
                    rules = conflictingRules
                )
            )
        }
    }

    // endregion

    // region WaveformSampler

    @Test
    fun waveformDownsample_emptyInputReturns64Zeros() {
        val result = WaveformSampler.downsample(emptyList())
        assertEquals(64, result.size)
        assertTrue(result.all { it == 0f })
    }

    @Test
    fun waveformDownsample_singleSampleHoldsConstantClampedValue() {
        val normal = WaveformSampler.downsample(listOf(0.42f))
        assertEquals(64, normal.size)
        assertTrue(normal.all { abs(it - 0.42f) < 1e-6f })

        val high = WaveformSampler.downsample(listOf(1.75f))
        assertEquals(64, high.size)
        assertTrue(high.all { it == 1f })

        val low = WaveformSampler.downsample(listOf(-0.5f))
        assertEquals(64, low.size)
        assertTrue(low.all { it == 0f })

        val nan = WaveformSampler.downsample(listOf(Float.NaN))
        assertEquals(64, nan.size)
        assertTrue(nan.all { it == 0f })
    }

    @Test
    fun waveformDownsample_200SamplesPreservesMaxSpikeInPeakBucket() {
        val samples = MutableList(200) { 0.1f }
        samples[100] = 0.95f

        val result = WaveformSampler.downsample(samples)
        assertEquals(64, result.size)
        assertEquals(0.95f, result.maxOrNull() ?: 0f, 1e-6f)
        // Bucket 32 covers indices [floor(32*200/64), floor(33*200/64)) = [100, 103).
        assertEquals(0.95f, result[32], 1e-6f)
        assertEquals(0.1f, result[31], 1e-6f)
        assertEquals(0.1f, result[33], 1e-6f)
    }

    @Test
    fun waveformDownsample_upsampling8SamplesProducesSmooth64Bars() {
        val raw = listOf(0f, 0.25f, 0.5f, 1f, 0.5f, 0.25f, 0.1f, 0f)
        val result = WaveformSampler.downsample(raw)

        assertEquals(64, result.size)
        assertEquals(0f, result.first(), 1e-6f)
        assertEquals(0f, result.last(), 1e-6f)
        assertTrue(result.all { it in 0f..1f })
        assertTrue((result.maxOrNull() ?: 0f) > 0.9f)

        val maxAdjacentDelta = result.zipWithNext { a, b -> abs(b - a) }.maxOrNull() ?: 1f
        assertTrue("Expected smooth interpolation, got delta $maxAdjacentDelta", maxAdjacentDelta < 0.1f)
    }

    @Test
    fun waveformPeaks_encodeDecodeRoundTripAndMalformedSafety() {
        val original = List(64) { index -> index / 63f }
        val encoded = WaveformSampler.encodePeaks(original)
        val decoded = WaveformSampler.decodePeaks(encoded)

        assertEquals(64, decoded.size)
        for (i in original.indices) {
            assertEquals("Mismatch at index $i", original[i], decoded[i], 0.01f)
        }

        assertEquals("", WaveformSampler.encodePeaks(emptyList()))

        val malformedSamples = listOf(
            "",
            "   ",
            "abc,def,???",
            "-50, 150, NaN, 50, , 200"
        )
        for (raw in malformedSamples) {
            val safe = WaveformSampler.decodePeaks(raw)
            assertEquals("Expected 64 bars for '$raw'", 64, safe.size)
            assertTrue(
                "Expected all bars in 0f..1f for '$raw'",
                safe.all { it.isFinite() && it in 0f..1f }
            )
        }
    }

    // endregion

    // region PHAR02 Stream Encryption

    @Test
    fun streamEncryption_roundTripEmptyAndMultiKiBSyntheticAudio() {
        val passphrase = "test-recording-passphrase-v2"

        val emptyPlain = ByteArray(0)
        val emptyCipher = encryptStreamBytes(emptyPlain, passphrase.toCharArray())
        assertPhar02Header(emptyCipher)
        val emptyDecrypted = decryptStreamBytes(emptyCipher, passphrase.toCharArray())
        assertArrayEquals(emptyPlain, emptyDecrypted)

        val audioSize = 140 * 1024 + 37 // Spans multiple 64 KiB PHAR02 chunks
        val syntheticAudio = ByteArray(audioSize) { index ->
            ((index * 31 + 17) and 0xFF).toByte()
        }
        val audioCipher = encryptStreamBytes(syntheticAudio, passphrase.toCharArray())
        assertPhar02Header(audioCipher)
        val audioDecrypted = decryptStreamBytes(audioCipher, passphrase.toCharArray())
        assertArrayEquals(syntheticAudio, audioDecrypted)
    }

    @Test(expected = DecryptionAuthException::class)
    fun streamDecryption_wrongPassphraseThrows() {
        val plaintext = ByteArray(4 * 1024) { index -> (index and 0xFF).toByte() }
        val ciphertext = encryptStreamBytes(plaintext, "correct-passphrase".toCharArray())
        decryptStreamBytes(ciphertext, "wrong-passphrase".toCharArray())
    }

    @Test(expected = DecryptionAuthException::class)
    fun streamDecryption_singleByteTamperedCiphertextThrows() {
        val plaintext = ByteArray(4 * 1024) { index -> ((index * 7) and 0xFF).toByte() }
        val ciphertext = encryptStreamBytes(plaintext, "tamper-check-passphrase".toCharArray())
        val tampered = ciphertext.copyOf()
        tampered[tampered.size - 5] = (tampered[tampered.size - 5].toInt() xor 0x01).toByte()
        decryptStreamBytes(tampered, "tamper-check-passphrase".toCharArray())
    }

    private fun assertPhar02Header(envelope: ByteArray) {
        val expectedMagic = "PHAR02".toByteArray(Charsets.US_ASCII)
        assertTrue("Envelope too short for PHAR02 header", envelope.size > expectedMagic.size)
        assertArrayEquals(expectedMagic, envelope.copyOfRange(0, expectedMagic.size))
    }

    // endregion
}
