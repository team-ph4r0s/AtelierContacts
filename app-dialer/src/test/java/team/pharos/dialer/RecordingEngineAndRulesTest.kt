package team.pharos.dialer

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.crypto.DecryptionAuthException
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.PrivilegedTierDetector
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFallbackPolicy
import team.pharos.dialer.recording.RecordingFileValidator
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.RecordingRuleEvaluator
import team.pharos.dialer.recording.RecordingSilenceDetector
import team.pharos.dialer.recording.RecordingTier
import team.pharos.dialer.recording.RecordingValidationResult
import team.pharos.dialer.recording.RootCaptureStatus
import team.pharos.dialer.recording.ShizukuBridgeStatus
import team.pharos.dialer.recording.SilenceWatchdogState
import team.pharos.dialer.recording.SimpleRecordingRule
import team.pharos.dialer.recording.TierCapabilities
import team.pharos.dialer.recording.WaveformSampler
import team.pharos.dialer.recording.decryptStreamBytes
import team.pharos.dialer.recording.encryptStreamBytes

class RecordingEngineAndRulesTest {

    // region RecordingConfig

    @Test
    fun recordingConfig_legalConsentDefaultsToFalseAndCopiesCleanly() {
        val defaults = RecordingConfig()
        assertFalse(defaults.legalConsentAcknowledged)
        assertEquals(AutoRecordMode.OFF, defaults.autoRecordMode)

        val acknowledged = defaults.copy(
            legalConsentAcknowledged = true,
            autoRecordMode = AutoRecordMode.ALL_CALLS
        )
        assertTrue(acknowledged.legalConsentAcknowledged)
        assertEquals(AutoRecordMode.ALL_CALLS, acknowledged.autoRecordMode)
        assertEquals(defaults.preferredFormat, acknowledged.preferredFormat)
        assertEquals(defaults.preferredTier, acknowledged.preferredTier)
        assertEquals(defaults.retentionDays, acknowledged.retentionDays)
    }

    // endregion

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

    @Test
    fun shouldAutoRecord_handlesBlankNullAndFormattedRuVariants() {
        val allowRules = listOf(SimpleRecordingRule(targetNumber = "999-123-45-67", allow = true))
        val denyRules = listOf(SimpleRecordingRule(targetNumber = "+7 (999) 123-45-67", allow = false))

        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALLOWLIST_ONLY,
                phoneNumber = "8 999 123 45 67",
                isKnownContact = false,
                rules = allowRules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALLOWLIST_ONLY,
                phoneNumber = null,
                isKnownContact = false,
                rules = allowRules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.ALLOWLIST_ONLY,
                phoneNumber = "   ",
                isKnownContact = true,
                rules = allowRules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.EXCEPT_DENYLIST,
                phoneNumber = "8-999-123-45-67",
                isKnownContact = true,
                rules = denyRules
            )
        )
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.EXCEPT_DENYLIST,
                phoneNumber = "",
                isKnownContact = false,
                rules = denyRules
            )
        )
        assertTrue(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.UNKNOWN_ONLY,
                phoneNumber = null,
                isKnownContact = false,
                rules = denyRules
            )
        )
        assertFalse(
            RecordingRuleEvaluator.shouldAutoRecord(
                mode = AutoRecordMode.UNKNOWN_ONLY,
                phoneNumber = null,
                isKnownContact = true,
                rules = allowRules
            )
        )
    }

    // endregion

    // region RecordingFileValidator

    @Test
    fun fileValidator_rejectsEmpty44ByteAndTruncatedWavHeaders() {
        val emptyHeader = buildWavHeader(dataBytes = 0L, sampleRateHz = 16_000)
        assertEquals(44, emptyHeader.size)

        val emptyResult = RecordingFileValidator.validateHeaderBytes(
            header = emptyHeader,
            fileLength = emptyHeader.size.toLong(),
            format = RecordingFormat.WAV,
            durationMs = 5_000L
        )
        assertTrue("Expected empty 44B WAV to be invalid", emptyResult is RecordingValidationResult.Invalid)

        val truncatedResult = RecordingFileValidator.validateHeaderBytes(
            header = emptyHeader.copyOf(20),
            fileLength = 2_000L,
            format = RecordingFormat.WAV,
            durationMs = 5_000L
        )
        assertTrue("Expected truncated WAV header to be invalid", truncatedResult is RecordingValidationResult.Invalid)

        val badMagic = emptyHeader.copyOf().also { it[0] = 'X'.code.toByte() }
        val badMagicResult = RecordingFileValidator.validateHeaderBytes(
            header = badMagic,
            fileLength = 4_000L,
            format = RecordingFormat.WAV,
            durationMs = 5_000L
        )
        assertTrue("Expected invalid WAV magic to be invalid", badMagicResult is RecordingValidationResult.Invalid)

        val zeroDeclaredDataResult = RecordingFileValidator.validateHeaderBytes(
            header = buildWavHeader(dataBytes = 0L, sampleRateHz = 8_000),
            fileLength = 4_000L,
            format = RecordingFormat.WAV,
            durationMs = 5_000L
        )
        assertTrue(
            "Expected WAV with zero declared data chunk to be invalid",
            zeroDeclaredDataResult is RecordingValidationResult.Invalid
        )
    }

    @Test
    fun fileValidator_acceptsValidWavM4aOpusAndRejectsShortOrEmptyFiles() {
        val payloadSize = RecordingFileValidator.MIN_WAV_PAYLOAD_BYTES
        val wavHeader = buildWavHeader(dataBytes = payloadSize, sampleRateHz = 8_000)
        val validWav = RecordingFileValidator.validateHeaderBytes(
            header = wavHeader,
            fileLength = RecordingFileValidator.WAV_HEADER_SIZE + payloadSize,
            format = RecordingFormat.WAV,
            durationMs = RecordingFileValidator.MIN_DURATION_MS
        )
        assertEquals(
            RecordingValidationResult.Valid(
                sizeBytes = RecordingFileValidator.WAV_HEADER_SIZE + payloadSize,
                payloadBytes = payloadSize
            ),
            validWav
        )

        val tooShortDuration = RecordingFileValidator.validateHeaderBytes(
            header = wavHeader,
            fileLength = RecordingFileValidator.WAV_HEADER_SIZE + payloadSize,
            format = RecordingFormat.WAV,
            durationMs = RecordingFileValidator.MIN_DURATION_MS - 1L
        )
        assertTrue(tooShortDuration is RecordingValidationResult.Invalid)

        val validM4aHeader = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        assertTrue(
            RecordingFileValidator.validateHeaderBytes(
                header = validM4aHeader,
                fileLength = RecordingFileValidator.MIN_M4A_SIZE_BYTES,
                format = RecordingFormat.M4A,
                durationMs = 1_000L
            ) is RecordingValidationResult.Valid
        )
        assertTrue(
            RecordingFileValidator.validateHeaderBytes(
                header = validM4aHeader,
                fileLength = RecordingFileValidator.MIN_M4A_SIZE_BYTES - 1L,
                format = RecordingFormat.M4A,
                durationMs = 1_000L
            ) is RecordingValidationResult.Invalid
        )

        val validOpusHeader = "OggS\u0000\u0002".toByteArray(Charsets.US_ASCII)
        assertTrue(
            RecordingFileValidator.validateHeaderBytes(
                header = validOpusHeader,
                fileLength = RecordingFileValidator.MIN_OPUS_SIZE_BYTES,
                format = RecordingFormat.OPUS,
                durationMs = 1_000L
            ) is RecordingValidationResult.Valid
        )
        assertTrue(
            RecordingFileValidator.validateHeaderBytes(
                header = "XXXX".toByteArray(Charsets.US_ASCII),
                fileLength = 1_024L,
                format = RecordingFormat.OPUS,
                durationMs = 1_000L
            ) is RecordingValidationResult.Invalid
        )

        val tempWav = File.createTempFile("pharos_empty_wav_test_", ".wav")
        try {
            tempWav.writeBytes(buildWavHeader(dataBytes = 0L, sampleRateHz = 16_000))
            assertTrue(
                RecordingFileValidator.validate(tempWav, RecordingFormat.WAV, 2_000L)
                    is RecordingValidationResult.Invalid
            )
            assertTrue(
                RecordingFileValidator.validate(File(tempWav.parentFile, "missing_${tempWav.name}"), RecordingFormat.WAV, 2_000L)
                    is RecordingValidationResult.Invalid
            )
        } finally {
            tempWav.delete()
        }
    }

    // endregion

    // region RecordingFallbackPolicy & SilenceDetector & Tier Resolution

    @Test
    fun fallbackPolicy_preservesAudioSourceFormatAndSampleRateOrder() {
        val standardChain = RecordingFallbackPolicy.buildAudioSourceFallbackChain(
            preferredSource = RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_RECOGNITION,
            isPrivilegedVoiceCall = false
        )
        assertEquals(
            listOf(
                RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_RECOGNITION,
                RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION,
                RecordingFallbackPolicy.AUDIO_SOURCE_MIC,
                RecordingFallbackPolicy.AUDIO_SOURCE_DEFAULT
            ),
            standardChain
        )

        val privilegedChain = RecordingFallbackPolicy.buildAudioSourceFallbackChain(
            preferredSource = RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION,
            isPrivilegedVoiceCall = true
        )
        assertEquals(RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_CALL, privilegedChain.first())
        assertEquals(standardChain, privilegedChain.drop(1))
        assertEquals(privilegedChain.size, privilegedChain.distinct().size)

        assertEquals(
            listOf(RecordingFormat.OPUS, RecordingFormat.M4A, RecordingFormat.WAV),
            RecordingFallbackPolicy.buildFormatFallbackChain(
                preferred = RecordingFormat.OPUS,
                sdkInt = RecordingFallbackPolicy.ANDROID_API_Q,
                opusSupported = true
            )
        )
        assertEquals(
            listOf(RecordingFormat.M4A, RecordingFormat.WAV),
            RecordingFallbackPolicy.buildFormatFallbackChain(
                preferred = RecordingFormat.OPUS,
                sdkInt = RecordingFallbackPolicy.ANDROID_API_Q - 1,
                opusSupported = true
            )
        )
        assertEquals(
            listOf(RecordingFormat.M4A, RecordingFormat.WAV),
            RecordingFallbackPolicy.buildFormatFallbackChain(
                preferred = RecordingFormat.OPUS,
                sdkInt = RecordingFallbackPolicy.ANDROID_API_Q + 5,
                opusSupported = false
            )
        )
        assertEquals(
            listOf(RecordingFormat.M4A, RecordingFormat.WAV),
            RecordingFallbackPolicy.buildFormatFallbackChain(
                preferred = RecordingFormat.M4A,
                sdkInt = 35
            )
        )
        assertEquals(
            listOf(RecordingFormat.WAV),
            RecordingFallbackPolicy.buildFormatFallbackChain(
                preferred = RecordingFormat.WAV,
                sdkInt = 35
            )
        )

        val supportedRates = RecordingFallbackPolicy.selectSupportedSampleRates { rate ->
            when (rate) {
                48_000 -> -2
                44_100 -> 4096
                16_000 -> throw IllegalStateException("unsupported")
                8_000 -> 1024
                else -> 0
            }
        }
        assertEquals(listOf(44_100, 8_000), supportedRates)
    }

    @Test
    fun silenceDetector_computesRmsAndTriggersWarningAfterSustainedSilence() {
        assertEquals(0f, RecordingSilenceDetector.computePcm16RmsNormalized(ShortArray(16), 16), 1e-6f)
        val fullScale = ShortArray(8) { Short.MAX_VALUE }
        assertTrue(RecordingSilenceDetector.computePcm16RmsNormalized(fullScale, fullScale.size) > 0.99f)

        var window = emptyList<Float>()
        window = RecordingSilenceDetector.pushWindowSample(window, Float.NaN, maxSize = 3)
        window = RecordingSilenceDetector.pushWindowSample(window, -0.5f, maxSize = 3)
        window = RecordingSilenceDetector.pushWindowSample(window, 1.5f, maxSize = 3)
        assertEquals(listOf(0f, 0f, 1f), window)
        window = RecordingSilenceDetector.pushWindowSample(window, 0.5f, maxSize = 3)
        assertEquals(listOf(0f, 1f, 0.5f), window)

        var watchdog = SilenceWatchdogState()
        watchdog = RecordingSilenceDetector.update(watchdog, level = 0.001f, timestampMs = 1_000L)
        assertFalse(watchdog.isSilenceWarningActive)
        watchdog = RecordingSilenceDetector.update(watchdog, level = 0.001f, timestampMs = 5_999L)
        assertFalse(watchdog.isSilenceWarningActive)
        watchdog = RecordingSilenceDetector.update(watchdog, level = 0.001f, timestampMs = 6_000L)
        assertTrue(watchdog.isSilenceWarningActive)
        assertTrue(watchdog.warningEverTriggered)

        watchdog = RecordingSilenceDetector.update(watchdog, level = 0.1f, timestampMs = 6_500L)
        assertFalse(watchdog.isSilenceWarningActive)
        assertTrue(watchdog.hasEverHeardAudio)
        assertTrue(watchdog.warningEverTriggered)
    }

    @Test
    fun privilegedTierDetector_resolvesFallbacksAndStatusesSafely() {
        assertEquals(
            ShizukuBridgeStatus.NOT_INSTALLED,
            PrivilegedTierDetector.resolveShizukuStatus(tier2Installed = false, tier2BridgeBundled = false)
        )
        assertEquals(
            ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED,
            PrivilegedTierDetector.resolveShizukuStatus(tier2Installed = true, tier2BridgeBundled = false)
        )
        assertEquals(
            RootCaptureStatus.CAPTURE_PERMISSION_GRANTED,
            PrivilegedTierDetector.resolveRootCaptureStatus(tier3CaptureGranted = true, tier3RootPresent = false)
        )
        assertEquals(
            RootCaptureStatus.ROOT_BINARY_NO_PERMISSION,
            PrivilegedTierDetector.resolveRootCaptureStatus(tier3CaptureGranted = false, tier3RootPresent = true)
        )
        assertEquals(
            RootCaptureStatus.UNAVAILABLE,
            PrivilegedTierDetector.resolveRootCaptureStatus(tier3CaptureGranted = false, tier3RootPresent = false)
        )

        val unprivileged = TierCapabilities(
            tier1NativeAvailable = true,
            tier2ShizukuInstalled = true,
            tier2ShizukuPermissionGranted = false,
            tier3CaptureAudioOutputGranted = false,
            tier3RootBinaryPresent = true,
            bestAvailableTier = RecordingTier.TIER_1_NATIVE,
            detailSummary = "test",
            tier2BridgeBundled = false
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            PrivilegedTierDetector.resolveEffectiveTier(RecordingTier.TIER_2_SHIZUKU, unprivileged)
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            PrivilegedTierDetector.resolveEffectiveTier(RecordingTier.TIER_3_ROOT_VOICE_CALL, unprivileged)
        )

        val rooted = unprivileged.copy(
            tier3CaptureAudioOutputGranted = true,
            bestAvailableTier = RecordingTier.TIER_3_ROOT_VOICE_CALL
        )
        assertEquals(
            RecordingTier.TIER_3_ROOT_VOICE_CALL,
            PrivilegedTierDetector.resolveEffectiveTier(RecordingTier.TIER_3_ROOT_VOICE_CALL, rooted)
        )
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

    private fun buildWavHeader(dataBytes: Long, sampleRateHz: Int): ByteArray {
        val byteRate = sampleRateHz * 1 * 2
        return ByteBuffer.allocate(RecordingFileValidator.WAV_HEADER_SIZE.toInt())
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                put('R'.code.toByte())
                put('I'.code.toByte())
                put('F'.code.toByte())
                put('F'.code.toByte())
                putInt((36L + dataBytes).toInt())
                put('W'.code.toByte())
                put('A'.code.toByte())
                put('V'.code.toByte())
                put('E'.code.toByte())
                put('f'.code.toByte())
                put('m'.code.toByte())
                put('t'.code.toByte())
                put(' '.code.toByte())
                putInt(16)
                putShort(1.toShort())
                putShort(1.toShort())
                putInt(sampleRateHz)
                putInt(byteRate)
                putShort(2.toShort())
                putShort(16.toShort())
                put('d'.code.toByte())
                put('a'.code.toByte())
                put('t'.code.toByte())
                put('a'.code.toByte())
                putInt(dataBytes.toInt())
            }
            .array()
    }

    // endregion
}
