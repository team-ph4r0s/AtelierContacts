package team.pharos.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.notes.data.NotesRepository
import team.pharos.notes.media.AmplitudeCaptureBuffer
import team.pharos.notes.media.DEFAULT_WAVEFORM_BAR_COUNT
import team.pharos.notes.media.MIN_WAVEFORM_BAR
import team.pharos.notes.media.RecordedVoiceMemo
import team.pharos.notes.media.VoiceMemoPlayer
import team.pharos.notes.media.VoiceWaveformExtractor
import team.pharos.notes.ui.NotesUiState

class VoiceWaveformAndConsentTest {

    @Test
    fun downsamplePeaksHandlesEmptyInput() {
        val result = VoiceWaveformExtractor.downsamplePeaks(FloatArray(0))
        assertEquals(DEFAULT_WAVEFORM_BAR_COUNT, result.size)
        assertTrue(result.all { it == MIN_WAVEFORM_BAR })
    }

    @Test
    fun downsamplePeaksHandlesAllZeros() {
        val result = VoiceWaveformExtractor.downsamplePeaks(FloatArray(120) { 0f }, barCount = 24)
        assertEquals(24, result.size)
        assertTrue(result.all { it == MIN_WAVEFORM_BAR })
    }

    @Test
    fun downsamplePeaksHandlesSingleSample() {
        val result = VoiceWaveformExtractor.downsamplePeaks(floatArrayOf(0.5f), barCount = 12)
        assertEquals(12, result.size)
        assertTrue(result.all { it == 1.0f })

        val zeroSingle = VoiceWaveformExtractor.downsamplePeaks(floatArrayOf(0f), barCount = 12)
        assertEquals(12, zeroSingle.size)
        assertTrue(zeroSingle.all { it == MIN_WAVEFORM_BAR })
    }

    @Test
    fun downsamplePeaksHandlesInputShorterThanBarCount() {
        val result = VoiceWaveformExtractor.downsamplePeaks(
            rawAmplitudes = floatArrayOf(0f, 0.5f, 1.0f),
            barCount = 9,
        )
        assertEquals(9, result.size)
        assertEquals(MIN_WAVEFORM_BAR, result.first(), 1e-4f)
        assertEquals(1.0f, result.last(), 1e-4f)
        assertTrue(result.all { it in MIN_WAVEFORM_BAR..1.0f })
        assertTrue(result.zipWithNext().all { (a, b) -> b >= a - 1e-4f })
    }

    @Test
    fun downsamplePeaksHandlesInputLargerThanBarCount() {
        val raw = FloatArray(480) { index ->
            if (index in 240 until 260) 1.0f else 0.0f
        }
        val result = VoiceWaveformExtractor.downsamplePeaks(raw, barCount = 48)
        assertEquals(48, result.size)
        assertTrue(result.all { it in MIN_WAVEFORM_BAR..1.0f })
        assertEquals(1.0f, result[24], 1e-4f)
        assertEquals(1.0f, result[25], 1e-4f)
        assertEquals(MIN_WAVEFORM_BAR, result[0], 1e-4f)
        assertEquals(MIN_WAVEFORM_BAR, result[47], 1e-4f)
    }

    @Test
    fun downsamplePeaksSanitizesNonFiniteSamplesAndNegativeValues() {
        val raw = floatArrayOf(
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            -0.5f,
            0.25f,
            Float.NaN,
        )
        val result = VoiceWaveformExtractor.downsamplePeaks(raw, barCount = 6)
        assertEquals(6, result.size)
        assertTrue(result.all { it.isFinite() && it in MIN_WAVEFORM_BAR..1.0f })
        assertEquals(1.0f, result[3], 1e-4f)
        assertEquals(MIN_WAVEFORM_BAR, result[0], 1e-4f)
        assertEquals(MIN_WAVEFORM_BAR, result[1], 1e-4f)
        assertEquals(MIN_WAVEFORM_BAR, result[2], 1e-4f)
    }

    @Test
    fun downsamplePeaksReturnsEmptyListForNonPositiveBarCount() {
        assertTrue(VoiceWaveformExtractor.downsamplePeaks(floatArrayOf(0.5f), barCount = 0).isEmpty())
        assertTrue(VoiceWaveformExtractor.downsamplePeaks(floatArrayOf(0.5f), barCount = -4).isEmpty())
    }

    @Test
    fun positionMsForFractionClampsAndHandlesEdgeCases() {
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(0f, 10_000L))
        assertEquals(5_000, VoiceWaveformExtractor.positionMsForFraction(0.5f, 10_000L))
        assertEquals(10_000, VoiceWaveformExtractor.positionMsForFraction(1f, 10_000L))
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(-0.5f, 10_000L))
        assertEquals(10_000, VoiceWaveformExtractor.positionMsForFraction(1.8f, 10_000L))
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(Float.NaN, 10_000L))
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(Float.POSITIVE_INFINITY, 10_000L))
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(Float.NEGATIVE_INFINITY, 10_000L))
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(0.5f, 0L))
        assertEquals(0, VoiceWaveformExtractor.positionMsForFraction(0.5f, -5_000L))
        assertEquals(Int.MAX_VALUE, VoiceWaveformExtractor.positionMsForFraction(1f, Long.MAX_VALUE))
    }

    @Test
    fun fractionForPositionMsClampsAndHandlesEdgeCases() {
        assertEquals(0f, VoiceWaveformExtractor.fractionForPositionMs(0, 10_000L), 1e-5f)
        assertEquals(0.5f, VoiceWaveformExtractor.fractionForPositionMs(5_000, 10_000L), 1e-5f)
        assertEquals(1f, VoiceWaveformExtractor.fractionForPositionMs(10_000, 10_000L), 1e-5f)
        assertEquals(0f, VoiceWaveformExtractor.fractionForPositionMs(-250, 10_000L), 1e-5f)
        assertEquals(1f, VoiceWaveformExtractor.fractionForPositionMs(25_000, 10_000L), 1e-5f)
        assertEquals(0f, VoiceWaveformExtractor.fractionForPositionMs(5_000, 0L), 1e-5f)
        assertEquals(0f, VoiceWaveformExtractor.fractionForPositionMs(5_000, -10_000L), 1e-5f)
    }

    @Test
    fun formatDurationMmSsFormatsExpectedValues() {
        assertEquals("00:00", VoiceWaveformExtractor.formatDurationMmSs(0L))
        assertEquals("00:05", VoiceWaveformExtractor.formatDurationMmSs(5_000L))
        assertEquals("01:05", VoiceWaveformExtractor.formatDurationMmSs(65_000L))
        assertEquals("61:01", VoiceWaveformExtractor.formatDurationMmSs(3_661_000L))
        assertEquals("00:00", VoiceWaveformExtractor.formatDurationMmSs(-5_000L))
    }

    @Test
    fun fallbackEnvelopeIsDeterministicExactLengthAndBounded() {
        val first = VoiceWaveformExtractor.fallbackEnvelope("memo-alpha.m4a", barCount = 48)
        val second = VoiceWaveformExtractor.fallbackEnvelope("memo-alpha.m4a", barCount = 48)
        val other = VoiceWaveformExtractor.fallbackEnvelope("memo-beta.m4a", barCount = 48)

        assertEquals(48, first.size)
        assertEquals(first, second)
        assertTrue(first != other)
        assertTrue(first.all { it.isFinite() && it in 0.15f..0.78f })
        assertTrue(VoiceWaveformExtractor.fallbackEnvelope("empty", barCount = 0).isEmpty())
    }

    @Test
    fun recordedVoiceMemoDefaultsToEmptyWaveformBarsForBackwardsCompatibility() {
        val legacy = RecordedVoiceMemo(
            relativePath = "attachments/voice/test.m4a",
            sizeBytes = 2048L,
            durationMillis = 4200L,
        )
        assertTrue(legacy.waveformBars.isEmpty())

        val bars = List(DEFAULT_WAVEFORM_BAR_COUNT) { 0.5f }
        val withWaveform = legacy.copy(waveformBars = bars)
        assertEquals(DEFAULT_WAVEFORM_BAR_COUNT, withWaveform.waveformBars.size)
    }

    @Test
    fun amplitudeCaptureBufferCompactsAndSanitizesSamples() {
        val buffer = AmplitudeCaptureBuffer(capacity = 8)
        buffer.record(Float.NaN)
        buffer.record(Float.POSITIVE_INFINITY)
        for (i in 1..10) {
            buffer.record(i / 10f)
        }
        val snapshot = buffer.snapshot()
        assertTrue(snapshot.size in 4..8)
        assertTrue(snapshot.all { it.isFinite() && it in 0f..1f })
        buffer.clear()
        assertEquals(0, buffer.snapshot().size)
    }

    @Test
    fun legalConsentDefaultsAndSupportedSpeedsAreStable() {
        assertFalse(NotesUiState().voiceRecordingLegalConsentAcknowledged)
        assertEquals(
            "voice_recording_legal_consent_acknowledged",
            NotesRepository.KEY_VOICE_RECORDING_LEGAL_CONSENT,
        )
        assertEquals(listOf(1.0f, 1.5f, 2.0f), VoiceMemoPlayer.SUPPORTED_PLAYBACK_SPEEDS)
    }

    @Test
    fun downsamplePeaksHandlesExtremeMagnitudesAndSingleBar() {
        val extreme = floatArrayOf(Float.MAX_VALUE, -Float.MAX_VALUE, 1.0f, 0.0f)
        val extremeResult = VoiceWaveformExtractor.downsamplePeaks(extreme, barCount = 4)
        assertEquals(4, extremeResult.size)
        assertTrue(extremeResult.all { it.isFinite() && it in MIN_WAVEFORM_BAR..1.0f })

        val subnormal = floatArrayOf(Float.MIN_VALUE, Float.MIN_VALUE, Float.MIN_VALUE)
        val subnormalResult = VoiceWaveformExtractor.downsamplePeaks(subnormal, barCount = 3)
        assertEquals(3, subnormalResult.size)
        assertTrue(subnormalResult.all { it.isFinite() && it in MIN_WAVEFORM_BAR..1.0f })

        val singleBar = VoiceWaveformExtractor.downsamplePeaks(floatArrayOf(0.2f, 0.8f, 0.4f), barCount = 1)
        assertEquals(1, singleBar.size)
        assertEquals(1.0f, singleBar.first(), 1e-4f)
    }

    @Test
    fun durationFormattingAndPositionMappingHandleLargeBoundaries() {
        assertEquals("999999:55", VoiceWaveformExtractor.formatDurationMmSs(Long.MAX_VALUE))
        assertEquals(
            Int.MAX_VALUE,
            VoiceWaveformExtractor.positionMsForFraction(0.5f, 5_000_000_000L),
        )
        assertEquals(
            0,
            VoiceWaveformExtractor.positionMsForFraction(-Float.MIN_VALUE, 10_000L),
        )
        assertEquals(
            0f,
            VoiceWaveformExtractor.fractionForPositionMs(Int.MAX_VALUE, 0L),
            1e-5f,
        )
        val tinyFraction = VoiceWaveformExtractor.fractionForPositionMs(Int.MAX_VALUE, Long.MAX_VALUE)
        assertTrue(tinyFraction.isFinite() && tinyFraction in 0f..1f)
    }

    @Test
    fun fallbackEnvelopeHandlesSingleBarAndNegativeBarCount() {
        val single = VoiceWaveformExtractor.fallbackEnvelope("single-memo", barCount = 1)
        assertEquals(1, single.size)
        assertTrue(single.first().isFinite() && single.first() in 0.15f..0.78f)
        assertTrue(VoiceWaveformExtractor.fallbackEnvelope("neg-memo", barCount = -3).isEmpty())
    }

    @Test
    fun amplitudeCaptureBufferClampsRejectsNonFiniteAndBoundsRepeatedCompaction() {
        val buffer = AmplitudeCaptureBuffer(capacity = 8)
        buffer.record(Float.NaN)
        buffer.record(Float.POSITIVE_INFINITY)
        buffer.record(Float.NEGATIVE_INFINITY)
        assertEquals(0, buffer.snapshot().size)

        buffer.record(-0.25f)
        buffer.record(2.5f)
        val clamped = buffer.snapshot()
        assertEquals(2, clamped.size)
        assertEquals(0f, clamped[0], 1e-5f)
        assertEquals(1f, clamped[1], 1e-5f)

        for (i in 0 until 100) {
            buffer.record((i % 10) / 10f)
        }
        val compacted = buffer.snapshot()
        assertTrue(compacted.size in 4..8)
        assertTrue(compacted.all { it.isFinite() && it in 0f..1f })
    }

    @Test
    fun voiceMemoPlayerValidatesSpeedAndIdleLifecycleSafely() {
        val player = VoiceMemoPlayer()
        assertEquals(VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED, player.playbackSpeed(), 1e-5f)
        assertFalse(player.isPlaying())
        assertFalse(player.isPaused())
        assertFalse(player.seekTo(1_000))
        assertEquals(0, player.currentPositionMs())
        assertEquals(0, player.durationMs())

        assertFalse(player.setPlaybackSpeed(0f))
        assertFalse(player.setPlaybackSpeed(-1.5f))
        assertFalse(player.setPlaybackSpeed(0.5f))
        assertFalse(player.setPlaybackSpeed(3.0f))
        assertFalse(player.setPlaybackSpeed(Float.NaN))
        assertFalse(player.setPlaybackSpeed(Float.POSITIVE_INFINITY))
        assertEquals(VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED, player.playbackSpeed(), 1e-5f)

        assertTrue(player.setPlaybackSpeed(1.5f))
        assertEquals(1.5f, player.playbackSpeed(), 1e-5f)
        assertTrue(player.setPlaybackSpeed(2.0f))
        assertEquals(2.0f, player.playbackSpeed(), 1e-5f)

        player.pause()
        assertFalse(player.isPaused())
        player.stop()
        assertEquals(VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED, player.playbackSpeed(), 1e-5f)
        player.release()
    }
}
