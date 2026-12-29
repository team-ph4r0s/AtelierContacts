package team.pharos.dialer

import androidx.lifecycle.Lifecycle
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import team.pharos.common.PhoneNormalizer
import team.pharos.design.components.PharosCalloutTone
import team.pharos.dialer.data.CallRecordingEntity
import team.pharos.dialer.data.RecordingRuleEntity
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.CallRecordingManager
import team.pharos.dialer.recording.PrivilegedTierDetector
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFallbackPolicy
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.RecordingTier
import team.pharos.dialer.recording.RecordingTierAvailability
import team.pharos.dialer.recording.RootCaptureStatus
import team.pharos.dialer.recording.ShizukuBridgeStatus
import team.pharos.dialer.recording.TierCapabilities
import team.pharos.dialer.recording.WaveformSampler
import team.pharos.dialer.recording.describeTierStatusHonest
import team.pharos.dialer.recording.resolveTierAvailability
import team.pharos.dialer.ui.AudioProbeUiState
import team.pharos.dialer.ui.CONTENT_TYPE_RECORDING_LEGAL_NOTICE
import team.pharos.dialer.ui.CONTENT_TYPE_RECORDING_ROW
import team.pharos.dialer.ui.CONTENT_TYPE_RECORDING_RULE_ROW
import team.pharos.dialer.ui.CONTENT_TYPE_RULE_EMPTY_STATE
import team.pharos.dialer.ui.CONTENT_TYPE_RULE_LEGAL_WARNING
import team.pharos.dialer.ui.CONTENT_TYPE_RULE_MODE_SECTION
import team.pharos.dialer.ui.CONTENT_TYPE_RULE_SECTION_HEADER
import team.pharos.dialer.ui.DIAGNOSTIC_DETAILS_DEFAULT_EXPANDED
import team.pharos.dialer.ui.DIAGNOSTIC_DETAILS_TITLE_EN
import team.pharos.dialer.ui.DIAGNOSTIC_DETAILS_TITLE_RU
import team.pharos.dialer.ui.DIAGNOSTIC_SUBTITLE_MAX_LINES
import team.pharos.dialer.ui.KEY_RECORDING_LEGAL_NOTICE
import team.pharos.dialer.ui.ProbeSource
import team.pharos.dialer.ui.ProbeSourceStatus
import team.pharos.dialer.ui.ProbeWinner
import team.pharos.dialer.ui.RECORDINGS_MIN_TOUCH_TARGET_DP
import team.pharos.dialer.ui.RECORDING_PLAYER_MIN_TOUCH_TARGET_DP
import team.pharos.dialer.ui.RECORDING_PLAYER_SCRUBBER_MIN_HEIGHT_DP
import team.pharos.dialer.ui.RECORDING_PLAYER_SPEED_OPTIONS
import team.pharos.dialer.ui.RECORDING_PLAYER_WAVEFORM_BAR_COUNT
import team.pharos.dialer.ui.RECORDING_RULE_MIN_TOUCH_TARGET_DP
import team.pharos.dialer.ui.RECORDING_VAULT_EXPORT_MIN_PASSPHRASE_LENGTH
import team.pharos.dialer.ui.RecordingRuleKind
import team.pharos.dialer.ui.SourceProbeResult
import team.pharos.dialer.ui.audioSourceEnumLabel
import team.pharos.dialer.ui.buildDiagnosticTechItems
import team.pharos.dialer.ui.buildEnglishGuideSections
import team.pharos.dialer.ui.buildFallbackWaveform
import team.pharos.dialer.ui.buildRecordingRuleItemKey
import team.pharos.dialer.ui.buildRecordingVaultExportFileName
import team.pharos.dialer.ui.buildRussianGuideSections
import team.pharos.dialer.ui.buildVaultAudioEntryName
import team.pharos.dialer.ui.codecBitrateSpec
import team.pharos.dialer.ui.computeCumulativeRms
import team.pharos.dialer.ui.computeSeekPreviewMillis
import team.pharos.dialer.ui.diagnosticDetailsSubtitle
import team.pharos.dialer.ui.diagnosticDetailsTitle
import team.pharos.dialer.ui.encodeRecordingVaultManifestJson
import team.pharos.dialer.ui.extractWaveformFromPcm16Bytes
import team.pharos.dialer.ui.extractWaveformFromWavBytes
import team.pharos.dialer.ui.extractWaveformFromWavFile
import team.pharos.dialer.ui.formatAutoRecordModeLabel
import team.pharos.dialer.ui.formatDisplayLabel
import team.pharos.dialer.ui.formatLevel
import team.pharos.dialer.ui.formatPlaybackSpeedValue
import team.pharos.dialer.ui.formatRecordingCodecLabel
import team.pharos.dialer.ui.formatRecordingRuleActionLabel
import team.pharos.dialer.ui.formatRecordingRulePhone
import team.pharos.dialer.ui.formatSampleRate
import team.pharos.dialer.ui.hasMeaningfulWaveform
import team.pharos.dialer.ui.hasUsableSignal
import team.pharos.dialer.ui.isEncryptedContainerHeader
import team.pharos.dialer.ui.isShizukuBridgeBundledInBuild
import team.pharos.dialer.ui.loadWaveformPeaksOffMain
import team.pharos.dialer.ui.nextPlaybackSpeed
import team.pharos.dialer.ui.recordingConsentReviewLabel
import team.pharos.dialer.ui.recordingExportActionLabel
import team.pharos.dialer.ui.resolveEngineTierNote
import team.pharos.dialer.ui.resolvePrimaryProbeSummary
import team.pharos.dialer.ui.resolveRecordingPhoneSubtitle
import team.pharos.dialer.ui.resolveRecordingRuleKind
import team.pharos.dialer.ui.resolveRootTierCardCopy
import team.pharos.dialer.ui.resolveShizukuTierCardCopy
import team.pharos.dialer.ui.resolveTierStatusBadge
import team.pharos.dialer.ui.sanitizeRecordingRuleLabel
import team.pharos.dialer.ui.selectWinningSource
import team.pharos.dialer.ui.shouldReleasePlayerOnLifecycleEvent
import team.pharos.dialer.ui.shouldShowRecordingConsentReminder

@OptIn(ExperimentalCoroutinesApi::class)
class DialerWave19Test {

    // --- 1. P0-D1: PrivilegedTierDetector & CallRecordingManager ---

    @Test
    fun privilegedTierDetector_unbundledShizukuBridgeAlwaysHonestAndNeverClaimsNotRunning() {
        assertFalse(
            "SHIZUKU_BRIDGE_BUNDLED must remain false in this build",
            PrivilegedTierDetector.SHIZUKU_BRIDGE_BUNDLED
        )
        assertFalse(isShizukuBridgeBundledInBuild())

        for (hasShizuku in listOf(false, true)) {
            for (hasRoot in listOf(false, true)) {
                for (shizukuGranted in listOf(false, true)) {
                    for (captureGranted in listOf(false, true)) {
                        val availability = resolveTierAvailability(
                            tier = RecordingTier.TIER_2_SHIZUKU,
                            shizukuBridgeBundled = PrivilegedTierDetector.SHIZUKU_BRIDGE_BUNDLED,
                            hasShizuku = hasShizuku,
                            hasRoot = hasRoot,
                            shizukuPermissionGranted = shizukuGranted,
                            captureAudioOutputGranted = captureGranted
                        )
                        assertEquals(
                            "Unbundled Shizuku must always resolve to BRIDGE_NOT_BUNDLED",
                            RecordingTierAvailability.BRIDGE_NOT_BUNDLED,
                            availability
                        )

                        val ru = describeTierStatusHonest(
                            tier = RecordingTier.TIER_2_SHIZUKU,
                            shizukuBridgeBundled = false,
                            hasShizuku = hasShizuku,
                            hasRoot = hasRoot,
                            isRu = true,
                            shizukuPermissionGranted = shizukuGranted,
                            captureAudioOutputGranted = captureGranted
                        )
                        val en = describeTierStatusHonest(
                            tier = RecordingTier.TIER_2_SHIZUKU,
                            shizukuBridgeBundled = false,
                            hasShizuku = hasShizuku,
                            hasRoot = hasRoot,
                            isRu = false,
                            shizukuPermissionGranted = shizukuGranted,
                            captureAudioOutputGranted = captureGranted
                        )

                        assertTrue("RU status must state not bundled: '$ru'", ru.contains("не встроено в эту сборку", ignoreCase = true))
                        assertTrue("EN status must state not bundled: '$en'", en.contains("not bundled in this build", ignoreCase = true))
                        assertTrue("RU status must reassure Standard recording works: '$ru'", ru.contains("Стандартная запись", ignoreCase = true))
                        assertTrue("EN status must reassure Standard recording works: '$en'", en.contains("Standard recording", ignoreCase = true))

                        assertFalse("RU status must NEVER claim 'служба не запущена': '$ru'", ru.contains("служба не запущена", ignoreCase = true))
                        assertFalse("RU status must NEVER claim 'служба ещё не запущена': '$ru'", ru.contains("служба ещё не запущена", ignoreCase = true))
                        assertFalse("EN status must NEVER claim 'not running': '$en'", en.contains("not running", ignoreCase = true))
                    }
                }
            }
        }
    }

    @Test
    fun privilegedTierDetector_availabilityAndEffectiveTierTruthTable() {
        // Tier 1 (Standard)
        assertEquals(
            RecordingTierAvailability.READY,
            resolveTierAvailability(RecordingTier.TIER_1_NATIVE, hasMicPermission = true)
        )
        assertEquals(
            RecordingTierAvailability.PERMISSION_NEEDED,
            resolveTierAvailability(RecordingTier.TIER_1_NATIVE, hasMicPermission = false)
        )
        val tier1Ru = describeTierStatusHonest(RecordingTier.TIER_1_NATIVE, isRu = true, hasMicPermission = true)
        val tier1En = describeTierStatusHonest(RecordingTier.TIER_1_NATIVE, isRu = false, hasMicPermission = true)
        assertTrue(tier1Ru.contains("без Root и Shizuku", ignoreCase = true))
        assertTrue(tier1En.contains("without Root or Shizuku", ignoreCase = true))

        // Tier 2 when bundled (hypothetical build) distinguishes NOT_DETECTED vs PERMISSION_NEEDED vs READY
        assertEquals(
            RecordingTierAvailability.NOT_DETECTED,
            resolveTierAvailability(RecordingTier.TIER_2_SHIZUKU, shizukuBridgeBundled = true, hasShizuku = false)
        )
        assertEquals(
            RecordingTierAvailability.PERMISSION_NEEDED,
            resolveTierAvailability(
                RecordingTier.TIER_2_SHIZUKU,
                shizukuBridgeBundled = true,
                hasShizuku = true,
                shizukuPermissionGranted = false
            )
        )
        assertEquals(
            RecordingTierAvailability.READY,
            resolveTierAvailability(
                RecordingTier.TIER_2_SHIZUKU,
                shizukuBridgeBundled = true,
                hasShizuku = true,
                shizukuPermissionGranted = true
            )
        )

        // Tier 3 (Root)
        assertEquals(
            RecordingTierAvailability.UNAVAILABLE,
            resolveTierAvailability(RecordingTier.TIER_3_ROOT_VOICE_CALL, hasRoot = false, captureAudioOutputGranted = false)
        )
        assertEquals(
            RecordingTierAvailability.PERMISSION_NEEDED,
            resolveTierAvailability(RecordingTier.TIER_3_ROOT_VOICE_CALL, hasRoot = true, captureAudioOutputGranted = false)
        )
        assertEquals(
            RecordingTierAvailability.READY,
            resolveTierAvailability(RecordingTier.TIER_3_ROOT_VOICE_CALL, hasRoot = true, captureAudioOutputGranted = true)
        )

        // Effective tier & capabilities overloads: unbundled Shizuku falls back cleanly to TIER_1_NATIVE
        val shizukuInstalledUnbundled = sampleCapabilities(
            tier2ShizukuInstalled = true,
            tier2ShizukuPermissionGranted = true,
            tier2BridgeBundled = false
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            PrivilegedTierDetector.resolveEffectiveTier(RecordingTier.TIER_2_SHIZUKU, shizukuInstalledUnbundled)
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            PrivilegedTierDetector.resolveBestTier(
                tier2BridgeBundled = false,
                tier2ShizukuInstalled = true,
                tier2ShizukuPermissionGranted = true,
                tier3CaptureAudioOutputGranted = false
            )
        )
        assertEquals(
            RecordingTierAvailability.BRIDGE_NOT_BUNDLED,
            resolveTierAvailability(RecordingTier.TIER_2_SHIZUKU, shizukuInstalledUnbundled)
        )
        assertFalse(
            describeTierStatusHonest(RecordingTier.TIER_2_SHIZUKU, shizukuInstalledUnbundled, isRu = true)
                .contains("служба не запущена", ignoreCase = true)
        )

        // Root capture granted resolves to TIER_3_ROOT_VOICE_CALL
        val rootReady = sampleCapabilities(tier3RootBinaryPresent = true, tier3CaptureAudioOutputGranted = true)
        assertEquals(
            RecordingTier.TIER_3_ROOT_VOICE_CALL,
            PrivilegedTierDetector.resolveEffectiveTier(RecordingTier.TIER_3_ROOT_VOICE_CALL, rootReady)
        )
        assertEquals(
            ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED,
            PrivilegedTierDetector.resolveShizukuStatus(tier2Installed = true, tier2BridgeBundled = false)
        )
        assertEquals(
            ShizukuBridgeStatus.NOT_INSTALLED,
            PrivilegedTierDetector.resolveShizukuStatus(tier2Installed = false, tier2BridgeBundled = false)
        )
        assertEquals(
            RootCaptureStatus.ROOT_BINARY_NO_PERMISSION,
            PrivilegedTierDetector.resolveRootCaptureStatus(tier3CaptureGranted = false, tier3RootPresent = true)
        )
    }

    @Test
    fun callRecordingManager_gracefulStandardFallbackHelpersAndStaticGuard() {
        assertEquals(
            RecordingTier.TIER_3_ROOT_VOICE_CALL,
            CallRecordingManager.resolveActualTierAfterStart(
                requestedTier = RecordingTier.TIER_3_ROOT_VOICE_CALL,
                actualAudioSource = RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_CALL
            )
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            CallRecordingManager.resolveActualTierAfterStart(
                requestedTier = RecordingTier.TIER_3_ROOT_VOICE_CALL,
                actualAudioSource = RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION
            )
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            CallRecordingManager.resolveActualTierAfterStart(
                requestedTier = RecordingTier.TIER_2_SHIZUKU,
                actualAudioSource = RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION,
                shizukuBridgeBundled = false
            )
        )
        assertEquals(
            RecordingTier.TIER_1_NATIVE,
            CallRecordingManager.resolveActualTierAfterStart(
                requestedTier = RecordingTier.TIER_1_NATIVE,
                actualAudioSource = RecordingFallbackPolicy.AUDIO_SOURCE_MIC
            )
        )

        assertTrue(
            CallRecordingManager.shouldFallbackToStandardRecording(
                attemptedTier = RecordingTier.TIER_3_ROOT_VOICE_CALL,
                standardAvailable = true,
                failure = IllegalStateException("VOICE_CALL open failed")
            )
        )
        assertTrue(
            CallRecordingManager.shouldFallbackToStandardRecording(
                attemptedTier = RecordingTier.TIER_2_SHIZUKU,
                standardAvailable = true,
                failure = RuntimeException("bridge unavailable")
            )
        )
        assertFalse(
            CallRecordingManager.shouldFallbackToStandardRecording(
                attemptedTier = RecordingTier.TIER_1_NATIVE,
                standardAvailable = true,
                failure = IllegalStateException("already standard")
            )
        )
        assertFalse(
            CallRecordingManager.shouldFallbackToStandardRecording(
                attemptedTier = RecordingTier.TIER_3_ROOT_VOICE_CALL,
                standardAvailable = false,
                failure = IllegalStateException("no mic permission")
            )
        )
        assertFalse(
            CallRecordingManager.shouldFallbackToStandardRecording(
                attemptedTier = RecordingTier.TIER_3_ROOT_VOICE_CALL,
                standardAvailable = true,
                failure = CancellationException("cancelled")
            )
        )
        assertFalse(
            CallRecordingManager.shouldFallbackToStandardRecording(
                attemptedTier = RecordingTier.TIER_3_ROOT_VOICE_CALL,
                standardAvailable = true,
                failure = SecurityException("mic permission revoked")
            )
        )

        val managerRaw = resolveDialerSource("recording/CallRecordingManager.kt").readText(Charsets.UTF_8)
        val managerSanitized = stripCommentsAndStrings(managerRaw)
        assertTrue(
            "CallRecordingManager must invoke graceful standard fallback helper",
            managerSanitized.contains("shouldFallbackToStandardRecording(") &&
                managerSanitized.contains("resolveActualTierAfterStart(")
        )
        assertNoAndroidLogs("recording/CallRecordingManager.kt", managerSanitized)
    }

    @Test
    fun stringsXml_honestShizukuCopyNoT9NoJargonAndEnRuParity() {
        val enFile = resolveDialerResFile("values/strings.xml")
        val ruFile = resolveDialerResFile("values-ru/strings.xml")
        val enRaw = enFile.readText(Charsets.UTF_8)
        val ruRaw = ruFile.readText(Charsets.UTF_8)
        val enMap = parseStringsXml(enFile)
        val ruMap = parseStringsXml(ruFile)

        assertEquals("EN and RU strings.xml must have 1:1 key parity", enMap.keys, ruMap.keys)

        // P0-D1: Shizuku strings must honestly state bridge is not bundled and Standard works without Root/Shizuku
        val enInstalled = enMap["rec_diag_tier2_installed_no_bridge"].orEmpty()
        val ruInstalled = ruMap["rec_diag_tier2_installed_no_bridge"].orEmpty()
        val enNotInstalled = enMap["rec_diag_tier2_not_installed"].orEmpty()
        val ruNotInstalled = ruMap["rec_diag_tier2_not_installed"].orEmpty()

        assertTrue("EN installed Shizuku string must say not bundled: '$enInstalled'", enInstalled.contains("not bundled in this build", ignoreCase = true))
        assertTrue("EN installed Shizuku string must reassure standard recording: '$enInstalled'", enInstalled.contains("standard recording", ignoreCase = true))
        assertTrue("RU installed Shizuku string must say not bundled: '$ruInstalled'", ruInstalled.contains("не встроен в эту сборку", ignoreCase = true))
        assertTrue("RU installed Shizuku string must reassure standard recording: '$ruInstalled'", ruInstalled.contains("Стандартная запись", ignoreCase = true))

        assertTrue("EN not-installed Shizuku string must say not bundled: '$enNotInstalled'", enNotInstalled.contains("not bundled in this build", ignoreCase = true))
        assertTrue("RU not-installed Shizuku string must say not bundled: '$ruNotInstalled'", ruNotInstalled.contains("не встроен в эту сборку", ignoreCase = true))

        // Must never falsely claim Shizuku service is not running in either locale
        for ((loc, text) in listOf("values/strings.xml" to enRaw, "values-ru/strings.xml" to ruRaw)) {
            assertFalse("$loc must not claim 'служба не запущена'", text.contains("служба не запущена", ignoreCase = true))
            assertFalse("$loc must not claim 'служба ещё не запущена'", text.contains("служба ещё не запущена", ignoreCase = true))
            assertFalse("$loc must not claim 'not running'", text.contains("not running", ignoreCase = true))
            assertNoForbiddenJargon(loc, text)
            assertNoEmojiCodePoints(loc, text)
        }

        // P1-D2: keypad_dial_hint and entire strings.xml must contain zero (T9) / T9
        val enHint = enMap["keypad_dial_hint"].orEmpty()
        val ruHint = ruMap["keypad_dial_hint"].orEmpty()
        assertTrue(enHint.isNotBlank())
        assertTrue(ruHint.isNotBlank())
        assertFalse("EN keypad_dial_hint must not contain T9: '$enHint'", enHint.contains("T9", ignoreCase = true))
        assertFalse("RU keypad_dial_hint must not contain T9: '$ruHint'", ruHint.contains("T9", ignoreCase = true))
        val forbiddenT9 = "(" + "T9" + ")"
        assertFalse("values/strings.xml must not contain $forbiddenT9", enRaw.contains(forbiddenT9, ignoreCase = true))
        assertFalse("values-ru/strings.xml must not contain $forbiddenT9", ruRaw.contains(forbiddenT9, ignoreCase = true))
    }

    // --- 2. P1-D3: RecordingDiagnosticScreen 3-Way Split (<= 800 LOC each) ---

    @Test
    fun recordingDiagnosticSplit_allThreeFilesStrictlyUnder800LocWithCollapsedDetails() {
        val screenFile = resolveDialerSource("ui/RecordingDiagnosticScreen.kt")
        val sectionsFile = resolveDialerSource("ui/RecordingDiagnosticSections.kt")
        val detailsFile = resolveDialerSource("ui/RecordingDiagnosticDetails.kt")

        val screenLines = countLines(screenFile)
        val sectionsLines = countLines(sectionsFile)
        val detailsLines = countLines(detailsFile)

        assertTrue("RecordingDiagnosticScreen.kt must be <= 800 LOC (actual=$screenLines)", screenLines in 1..800)
        assertTrue("RecordingDiagnosticSections.kt must be <= 800 LOC (actual=$sectionsLines)", sectionsLines in 1..800)
        assertTrue("RecordingDiagnosticDetails.kt must be <= 800 LOC (actual=$detailsLines)", detailsLines in 1..800)

        assertFalse("Diagnostic details must be collapsed by default", DIAGNOSTIC_DETAILS_DEFAULT_EXPANDED)
        assertEquals("Diagnostic details", DIAGNOSTIC_DETAILS_TITLE_EN)
        assertEquals("Подробности диагностики", DIAGNOSTIC_DETAILS_TITLE_RU)
        assertEquals("Diagnostic details", diagnosticDetailsTitle(isRu = false))
        assertEquals("Подробности диагностики", diagnosticDetailsTitle(isRu = true))
        assertTrue(diagnosticDetailsSubtitle(expanded = false, isRu = false).isNotBlank())
        assertTrue(diagnosticDetailsSubtitle(expanded = true, isRu = true).isNotBlank())
        assertTrue("Diagnostic subtitle max lines must allow full RU text wrapping", DIAGNOSTIC_SUBTITLE_MAX_LINES >= 6)

        val screenRaw = screenFile.readText(Charsets.UTF_8)
        val screenSanitized = stripCommentsAndStrings(screenRaw)
        assertTrue(
            "RecordingDiagnosticScreen must preserve public composable signature",
            Regex("""(?m)^\s*fun\s+RecordingDiagnosticScreen\s*\(""").containsMatchIn(screenSanitized)
        )
        assertTrue(
            "RecordingDiagnosticScreen must initialize diagnosticDetailsExpanded from DIAGNOSTIC_DETAILS_DEFAULT_EXPANDED",
            screenSanitized.contains("mutableStateOf(DIAGNOSTIC_DETAILS_DEFAULT_EXPANDED)") &&
                screenSanitized.contains("DiagnosticDetailsSection(")
        )
        assertAllLazyCallsHaveKeysAndContentTypes("RecordingDiagnosticScreen.kt", screenSanitized)

        val sectionsRaw = sectionsFile.readText(Charsets.UTF_8)
        val sectionsSanitized = stripCommentsAndStrings(sectionsRaw)
        val sectionsStrings = extractCommentsAndStringLiterals(sectionsRaw)
        assertTrue(
            "RecordingDiagnosticSections must enforce >= 48.dp touch targets",
            sectionsSanitized.contains("PharosSpacing.minTouchTarget")
        )
        assertTrue(
            "RecordingDiagnosticSections must pass DIAGNOSTIC_SUBTITLE_MAX_LINES to PharosListRow",
            sectionsSanitized.contains("subtitleMaxLines = DIAGNOSTIC_SUBTITLE_MAX_LINES")
        )
        assertFalse(
            "RecordingDiagnosticSections primary cards must not contain false Shizuku not-running claims",
            sectionsStrings.contains("служба не запущена", ignoreCase = true) ||
                sectionsStrings.contains("not running", ignoreCase = true)
        )
        for (rawEnum in listOf("CAPTURE_AUDIO_OUTPUT", "VOICE_RECOGNITION", "VOICE_COMMUNICATION", "AUDIO_SOURCE_")) {
            assertFalse(
                "RecordingDiagnosticSections primary UI strings must not leak raw constant '$rawEnum'",
                sectionsStrings.contains(rawEnum)
            )
        }

        val detailsRaw = detailsFile.readText(Charsets.UTF_8)
        val detailsSanitized = stripCommentsAndStrings(detailsRaw)
        assertTrue(
            "DiagnosticDetailsSection must use AnimatedVisibility gated on expanded",
            detailsSanitized.contains("AnimatedVisibility(") &&
                detailsSanitized.contains("visible = expanded") &&
                detailsSanitized.contains("stateDescription =")
        )
    }

    @Test
    fun recordingDiagnosticHelpers_honestTierCardsAndProbeSelection() {
        val capsInstalled = sampleCapabilities(
            tier2ShizukuInstalled = true,
            tier2BridgeBundled = false,
            tier3RootBinaryPresent = false,
            tier3CaptureAudioOutputGranted = false
        )
        val shizukuRu = resolveShizukuTierCardCopy(capsInstalled, isRu = true)
        val shizukuEn = resolveShizukuTierCardCopy(capsInstalled, isRu = false)
        assertEquals("Не встроен", shizukuRu.statusLabel)
        assertEquals("Not bundled", shizukuEn.statusLabel)
        assertTrue(shizukuRu.subtitle.contains("не встроено в эту сборку", ignoreCase = true))
        assertTrue(shizukuEn.subtitle.contains("not bundled in this build", ignoreCase = true))
        assertFalse(shizukuRu.subtitle.contains("служба не запущена", ignoreCase = true))
        assertFalse(shizukuEn.subtitle.contains("not running", ignoreCase = true))

        val rootEn = resolveRootTierCardCopy(capsInstalled, isRu = false)
        assertEquals("Unavailable", rootEn.statusLabel)
        assertTrue(rootEn.subtitle.contains("Standard recording", ignoreCase = true))

        assertEquals("Ready", resolveTierStatusBadge(RecordingTierAvailability.READY, isRu = false))
        assertEquals("Готово", resolveTierStatusBadge(RecordingTierAvailability.READY, isRu = true))
        assertEquals("No grant", resolveTierStatusBadge(RecordingTierAvailability.PERMISSION_NEEDED, isRu = false))

        val engineNoteEn = resolveEngineTierNote(
            preferredTier = RecordingTier.TIER_1_NATIVE,
            effectiveTier = RecordingTier.TIER_1_NATIVE,
            capabilities = capsInstalled,
            effectiveTierLabel = "Standard",
            isRu = false
        )
        assertNotNull(engineNoteEn)
        assertTrue(engineNoteEn!!.contains("not bundled in this build", ignoreCase = true))
        assertTrue(engineNoteEn.contains("Standard recording", ignoreCase = true))

        val summaryOk = resolvePrimaryProbeSummary(
            winner = ProbeWinner(
                source = ProbeSource.VOICE_COMMUNICATION,
                format = RecordingFormat.M4A,
                requestedFormat = RecordingFormat.M4A,
                sampleRateHz = 48_000,
                rms = 0.08f,
                peak = 0.35f,
                isFallbackSource = false,
                isFallbackFormat = false,
                isFallbackSampleRate = false
            ),
            isRu = false
        )
        val summaryQuiet = resolvePrimaryProbeSummary(winner = null, isRu = true)
        assertTrue(summaryOk.title.isNotBlank() && summaryOk.body.isNotBlank())
        assertTrue(summaryQuiet.title.isNotBlank() && summaryQuiet.body.contains("подробностях диагностики", ignoreCase = true))

        assertTrue(audioSourceEnumLabel(RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_CALL).contains("VOICE_CALL"))
        assertTrue(codecBitrateSpec(RecordingFormat.M4A).contains("AAC"))
        assertEquals("0.125", formatLevel(0.125f))
        assertEquals("48000 Hz", formatSampleRate(48_000, isRu = false))
        assertEquals("48000 Гц", formatSampleRate(48_000, isRu = true))
        assertEquals("M4A (AAC)", formatDisplayLabel(RecordingFormat.M4A))

        val techItems = buildDiagnosticTechItems(
            capabilities = capsInstalled,
            config = RecordingConfig(),
            probeState = AudioProbeUiState(),
            isRu = false
        )
        assertTrue(techItems.any { it.value.contains("SHIZUKU_BRIDGE_BUNDLED=false") })

        assertTrue(hasUsableSignal(totalSamples = 1600L, rms = 0.05f, peak = 0.2f))
        assertFalse(hasUsableSignal(totalSamples = 0L, rms = 0.05f, peak = 0.2f))
        assertFalse(hasUsableSignal(totalSamples = 1600L, rms = 0.001f, peak = 0.01f))
        assertEquals(0f, computeCumulativeRms(sumSquares = 100.0, sampleCount = 0L), 0.0001f)
        assertTrue(computeCumulativeRms(sumSquares = 16_384.0 * 16_384.0 * 100.0, sampleCount = 100L) in 0.49f..0.51f)

        val winner = selectWinningSource(
            listOf(
                SourceProbeResult(ProbeSource.VOICE_RECOGNITION, ProbeSourceStatus.LOW_SIGNAL, rms = 0.002f, peak = 0.01f, totalSamples = 1000L),
                SourceProbeResult(ProbeSource.VOICE_COMMUNICATION, ProbeSourceStatus.DONE, rms = 0.08f, peak = 0.30f, totalSamples = 4000L),
                SourceProbeResult(ProbeSource.MIC, ProbeSourceStatus.DONE, rms = 0.14f, peak = 0.50f, totalSamples = 4000L)
            )
        )
        assertEquals(ProbeSource.MIC, winner?.source)
    }

    // --- 3. RecordingPlayerSheet (Off-Main IO Waveform, Lifecycle Release, >= 48.dp Scrubber) ---

    @Test
    fun recordingPlayerSheet_pureHelpersLifecycleSpeedAndWaveformExtraction() = runTest {
        assertTrue("Scrubber height must be >= 48.dp", RECORDING_PLAYER_SCRUBBER_MIN_HEIGHT_DP >= 48)
        assertTrue("Player touch target must be >= 48.dp", RECORDING_PLAYER_MIN_TOUCH_TARGET_DP >= 48)
        assertTrue(RECORDING_PLAYER_SPEED_OPTIONS.containsAll(listOf(1.0f, 1.5f, 2.0f)))

        // Lifecycle release predicate: release on ON_STOP & ON_DESTROY only
        assertTrue(shouldReleasePlayerOnLifecycleEvent(Lifecycle.Event.ON_STOP))
        assertTrue(shouldReleasePlayerOnLifecycleEvent(Lifecycle.Event.ON_DESTROY))
        assertFalse(shouldReleasePlayerOnLifecycleEvent(Lifecycle.Event.ON_CREATE))
        assertFalse(shouldReleasePlayerOnLifecycleEvent(Lifecycle.Event.ON_START))
        assertFalse(shouldReleasePlayerOnLifecycleEvent(Lifecycle.Event.ON_RESUME))
        assertFalse(shouldReleasePlayerOnLifecycleEvent(Lifecycle.Event.ON_PAUSE))

        assertEquals(1.5f, nextPlaybackSpeed(1.0f), 0.001f)
        assertEquals(2.0f, nextPlaybackSpeed(1.5f), 0.001f)
        assertEquals("1", formatPlaybackSpeedValue(1.0f))
        assertEquals("1.5", formatPlaybackSpeedValue(1.5f))
        assertEquals("2", formatPlaybackSpeedValue(2.0f))
        assertEquals("1", formatPlaybackSpeedValue(Float.NaN))

        assertEquals(0L, computeSeekPreviewMillis(-0.5f, 60_000L))
        assertEquals(30_000L, computeSeekPreviewMillis(0.5f, 60_000L))
        assertEquals(60_000L, computeSeekPreviewMillis(1.5f, 60_000L))
        assertEquals(0L, computeSeekPreviewMillis(Float.NaN, 60_000L))
        assertEquals("M4A", formatRecordingCodecLabel("m4a"))
        assertEquals("Opus", formatRecordingCodecLabel("OPUS"))
        assertEquals("WAV", formatRecordingCodecLabel("wav"))

        // Fallback waveform is deterministic and meaningful
        val fallbackA = buildFallbackWaveform(RECORDING_PLAYER_WAVEFORM_BAR_COUNT, seed = 42L)
        val fallbackB = buildFallbackWaveform(RECORDING_PLAYER_WAVEFORM_BAR_COUNT, seed = 42L)
        assertEquals(RECORDING_PLAYER_WAVEFORM_BAR_COUNT, fallbackA.size)
        assertEquals(fallbackA, fallbackB)
        assertTrue(hasMeaningfulWaveform(fallbackA))
        assertTrue(fallbackA.all { it in 0f..1f })

        // Encrypted container header guard
        assertTrue(isEncryptedContainerHeader("PHAR03\u0000\u0001".toByteArray(Charsets.US_ASCII)))
        assertTrue(isEncryptedContainerHeader("PHRK02\u0000\u0001".toByteArray(Charsets.US_ASCII)))
        val wavBytes = buildTestPcm16WavBytes(sampleCount = 4_000, amplitude = 16_000)
        assertFalse(isEncryptedContainerHeader(wavBytes))

        val pcmPeaks = extractWaveformFromPcm16Bytes(wavBytes, dataOffset = 44, dataLength = wavBytes.size - 44, targetBars = 32)
        assertEquals(32, pcmPeaks.size)
        assertTrue(hasMeaningfulWaveform(pcmPeaks))

        val wavPeaks = extractWaveformFromWavBytes(wavBytes, targetBars = 32)
        assertNotNull(wavPeaks)
        assertEquals(32, wavPeaks!!.size)
        assertTrue(hasMeaningfulWaveform(wavPeaks))
        assertNull(extractWaveformFromWavBytes("PHAR03encryptedpayload".toByteArray(Charsets.US_ASCII), targetBars = 32))

        // Streaming WAV file extraction
        val tempWav = File.createTempFile("wave19_test_", ".wav")
        try {
            tempWav.writeBytes(wavBytes)
            val filePeaks = extractWaveformFromWavFile(tempWav, targetBars = 32)
            assertNotNull(filePeaks)
            assertEquals(32, filePeaks!!.size)
            assertTrue(hasMeaningfulWaveform(filePeaks))
        } finally {
            tempWav.delete()
        }
    }

    @Test
    fun recordingPlayerSheet_loadWaveformPeaksOffMainUsesDispatcherFallsBackSafelyAndRespectsCancellation() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val decoderCalls = AtomicInteger(0)

        // 1. Valid encoded peaks return without invoking file decoder
        val encoded = WaveformSampler.encodePeaks(List(32) { idx -> 0.2f + (idx % 5) * 0.12f })
        val decodedResult = loadWaveformPeaksOffMain(
            encodedPeaks = encoded,
            decryptedFile = null,
            barCount = 32,
            fallbackSeed = 7L,
            fileDecoder = { _, _ ->
                decoderCalls.incrementAndGet()
                null
            },
            dispatcher = testDispatcher
        )
        assertEquals(32, decodedResult.size)
        assertTrue(hasMeaningfulWaveform(decodedResult))
        assertEquals(0, decoderCalls.get())

        // 2. Blank encoded peaks fall through to fileDecoder on provided dispatcher
        val dummyFile = File.createTempFile("wave19_dummy_", ".wav")
        try {
            val extracted = loadWaveformPeaksOffMain(
                encodedPeaks = "",
                decryptedFile = dummyFile,
                barCount = 16,
                fallbackSeed = 9L,
                fileDecoder = { _, count ->
                    decoderCalls.incrementAndGet()
                    List(count) { 0.42f }
                },
                dispatcher = testDispatcher
            )
            assertEquals(1, decoderCalls.get())
            assertEquals(16, extracted.size)
            assertTrue(extracted.all { it in 0.40f..0.44f })

            // 3. Decoder throwing non-cancellation exception falls back safely to deterministic waveform
            val fallbackOnError = loadWaveformPeaksOffMain(
                encodedPeaks = "",
                decryptedFile = dummyFile,
                barCount = 16,
                fallbackSeed = 11L,
                fileDecoder = { _, _ -> throw IllegalStateException("corrupt encrypted stream") },
                dispatcher = testDispatcher
            )
            assertEquals(buildFallbackWaveform(16, 11L), fallbackOnError)
        } finally {
            dummyFile.delete()
        }

        // 4. CancellationException propagates rather than being swallowed by fallback
        val started = AtomicBoolean(false)
        val caughtCancellation = AtomicBoolean(false)
        val tempCancelFile = File.createTempFile("wave19_cancel_", ".wav")
        try {
            val job = async(testDispatcher) {
                try {
                    loadWaveformPeaksOffMain(
                        encodedPeaks = "",
                        decryptedFile = tempCancelFile,
                        barCount = 16,
                        fileDecoder = { _, _ ->
                            started.set(true)
                            delay(60_000L)
                            List(16) { 0.5f }
                        },
                        dispatcher = testDispatcher
                    )
                } catch (ce: CancellationException) {
                    caughtCancellation.set(true)
                    throw ce
                }
            }
            testScheduler.runCurrent()
            assertTrue("Decoder should have started before cancellation", started.get())
            job.cancelAndJoin()
            assertTrue("CancellationException must not be swallowed", caughtCancellation.get())
        } finally {
            tempCancelFile.delete()
        }

        // 5. Default Dispatchers.IO runs off the calling thread
        val callerThreadName = Thread.currentThread().name
        val workerThreadName = AtomicReference<String>("")
        val tempIoFile = File.createTempFile("wave19_io_", ".wav")
        try {
            runBlocking {
                val peaks = loadWaveformPeaksOffMain(
                    encodedPeaks = "",
                    decryptedFile = tempIoFile,
                    barCount = 16,
                    fileDecoder = { _, count ->
                        workerThreadName.set(Thread.currentThread().name)
                        List(count) { 0.35f }
                    },
                    dispatcher = Dispatchers.IO
                )
                assertEquals(16, peaks.size)
            }
            assertNotEquals("Waveform extraction on Dispatchers.IO must not block caller thread", callerThreadName, workerThreadName.get())
        } finally {
            tempIoFile.delete()
        }
    }

    @Test
    fun recordingPlayerRecordingsAndRules_staticGuardsAndHelpers() {
        // RecordingPlayerSheet static guard
        val playerRaw = resolveDialerSource("ui/RecordingPlayerSheet.kt").readText(Charsets.UTF_8)
        val playerSanitized = stripCommentsAndStrings(playerRaw)
        assertTrue(
            "loadWaveformPeaksOffMain must default to Dispatchers.IO and switch context",
            playerSanitized.contains("dispatcher: CoroutineDispatcher = Dispatchers.IO") &&
                playerSanitized.contains("withContext(dispatcher)")
        )
        assertTrue(
            "RecordingPlayerSheet must observe lifecycle ON_STOP/ON_DESTROY and release MediaPlayer on dispose",
            playerSanitized.contains("LifecycleEventObserver") &&
                playerSanitized.contains("shouldReleasePlayerOnLifecycleEvent(event)") &&
                playerSanitized.contains("releasePlayer(playerToRelease)") &&
                playerSanitized.contains("onDispose") &&
                playerSanitized.contains("releasePlayer(activePlayerRef.getAndSet(null))")
        )
        val scrubberBody = extractFunctionBody(playerSanitized, "WaveformScrubber")
        assertNotNull("RecordingPlayerSheet must define WaveformScrubber", scrubberBody)
        assertTrue(
            "WaveformScrubber must enforce >= 48.dp touch target",
            scrubberBody!!.contains("PharosSpacing.minTouchTarget") &&
                scrubberBody.contains("height(WaveformHeight)")
        )
        assertTrue(
            "RecordingPlayerSheet must preserve public RecordingPlayerSheetContent signature",
            Regex("""(?m)^\s*fun\s+RecordingPlayerSheetContent\s*\(""").containsMatchIn(playerSanitized)
        )

        // RecordingsScreen helpers + static guard
        assertTrue(shouldShowRecordingConsentReminder(legalConsentAcknowledged = false))
        assertFalse(shouldShowRecordingConsentReminder(legalConsentAcknowledged = true))
        assertTrue(RECORDINGS_MIN_TOUCH_TARGET_DP >= 48)
        assertTrue(RECORDING_VAULT_EXPORT_MIN_PASSPHRASE_LENGTH >= 8)
        assertTrue(KEY_RECORDING_LEGAL_NOTICE.isNotBlank())
        assertTrue(CONTENT_TYPE_RECORDING_LEGAL_NOTICE.isNotBlank())
        assertTrue(CONTENT_TYPE_RECORDING_ROW.isNotBlank())
        assertTrue(recordingExportActionLabel(isRu = true).isNotBlank())
        assertTrue(recordingExportActionLabel(isRu = false).isNotBlank())
        assertTrue(recordingConsentReviewLabel(isRu = true).isNotBlank())
        assertTrue(recordingConsentReviewLabel(isRu = false).isNotBlank())

        val sampleRec = sampleRecording(id = 12L, phoneNumber = "+79991234567", contactName = "Анна Смирнова", note = "Note \"quoted\"\nline2")
        assertEquals(PhoneNormalizer.format("+79991234567"), resolveRecordingPhoneSubtitle(sampleRec))
        assertNull(resolveRecordingPhoneSubtitle(sampleRec.copy(contactName = "")))
        assertNull(resolveRecordingPhoneSubtitle(sampleRec.copy(contactName = PhoneNormalizer.format("+79991234567"))))

        val exportFileName = buildRecordingVaultExportFileName(nowMillis = 1_760_000_000_000L)
        assertTrue(exportFileName.startsWith("pharos_recordings_vault") && exportFileName.endsWith(".phvault"))
        assertEquals("001_recording_12.m4a", buildVaultAudioEntryName(sampleRec, index = 0))
        val manifestJson = encodeRecordingVaultManifestJson(listOf(sampleRec))
        assertTrue(manifestJson.contains("\"schemaVersion\":1"))
        assertTrue(manifestJson.contains("\"count\":1"))
        assertTrue(manifestJson.contains("Note \\\"quoted\\\"\\nline2"))

        val recordingsRaw = resolveDialerSource("ui/RecordingsScreen.kt").readText(Charsets.UTF_8)
        val recordingsSanitized = stripCommentsAndStrings(recordingsRaw)
        assertAllLazyCallsHaveKeysAndContentTypes("RecordingsScreen.kt", recordingsSanitized)
        assertTrue(
            "RecordingsScreen must preserve public RecordingsScreen signature",
            Regex("""(?m)^\s*fun\s+RecordingsScreen\s*\(""").containsMatchIn(recordingsSanitized)
        )
        assertTrue(
            "RecordingsScreen must include consent reminder, PhoneNormalizer formatting, and encrypted vault export",
            recordingsSanitized.contains("shouldShowRecordingConsentReminder(") &&
                recordingsSanitized.contains("PhoneNormalizer.format(") &&
                recordingsSanitized.contains("PharosVaultStream.encryptStream(") &&
                recordingsSanitized.contains("Dispatchers.IO")
        )

        // RecordingRulesScreen helpers + static guard
        assertTrue(RECORDING_RULE_MIN_TOUCH_TARGET_DP >= 48)
        assertTrue(CONTENT_TYPE_RULE_LEGAL_WARNING.isNotBlank())
        assertTrue(CONTENT_TYPE_RULE_MODE_SECTION.isNotBlank())
        assertTrue(CONTENT_TYPE_RULE_EMPTY_STATE.isNotBlank())
        assertTrue(CONTENT_TYPE_RULE_SECTION_HEADER.isNotBlank())
        assertTrue(CONTENT_TYPE_RECORDING_RULE_ROW.isNotBlank())
        assertEquals(RecordingRuleKind.ALLOW, resolveRecordingRuleKind("ALLOW"))
        assertEquals(RecordingRuleKind.DENY, resolveRecordingRuleKind("DENY"))
        assertEquals("Записывать", formatRecordingRuleActionLabel(RecordingRuleKind.ALLOW, isRu = true))
        assertEquals("Exclude", formatRecordingRuleActionLabel(RecordingRuleKind.DENY, isRu = false))
        for (mode in AutoRecordMode.entries) {
            val ruLabel = formatAutoRecordModeLabel(mode, isRu = true)
            val enLabel = formatAutoRecordModeLabel(mode, isRu = false)
            assertTrue(ruLabel.isNotBlank() && enLabel.isNotBlank())
            assertFalse("RU label must not leak raw enum '${mode.name}': $ruLabel", ruLabel.contains(mode.name))
            assertFalse("EN label must not leak raw enum '${mode.name}': $enLabel", enLabel.contains(mode.name))
        }
        assertEquals("Офис", sanitizeRecordingRuleLabel("ALLOWLIST_ONLY: Офис"))
        assertEquals("Клиент", sanitizeRecordingRuleLabel("DENY - Клиент"))
        assertEquals("", sanitizeRecordingRuleLabel("BLOCKED"))
        assertEquals(PhoneNormalizer.format("+79991234567"), formatRecordingRulePhone("+79991234567"))
        val key1 = buildRecordingRuleItemKey(RecordingRuleEntity(id = 5L, targetNumber = "+79991112233", action = "ALLOW"))
        val key2 = buildRecordingRuleItemKey(RecordingRuleEntity(id = 0L, targetNumber = "+79991112233", action = "ALLOW"), index = 0)
        assertNotEquals(key1, key2)

        val rulesRaw = resolveDialerSource("ui/RecordingRulesScreen.kt").readText(Charsets.UTF_8)
        val rulesSanitized = stripCommentsAndStrings(rulesRaw)
        assertAllLazyCallsHaveKeysAndContentTypes("RecordingRulesScreen.kt", rulesSanitized)
        assertTrue(
            "RecordingRulesScreen must preserve public RecordingRulesScreen signature",
            Regex("""(?m)^\s*fun\s+RecordingRulesScreen\s*\(""").containsMatchIn(rulesSanitized)
        )
        assertTrue(
            "RecordingRulesScreen must enforce >= 48.dp touch targets and maxLines = 2",
            rulesSanitized.contains("PharosSpacing.minTouchTarget") &&
                Regex("""maxLines\s*=\s*2""").findAll(rulesSanitized).count() >= 4
        )
    }

    // --- 4. P2-D1: DialerSettingsScreen & DialerHelpGuideScreen ---

    @Test
    fun dialerSettingsScreen_allPharosListRowsEnforceSubtitleMaxLines6AndTouchTargets() {
        val settingsRaw = resolveDialerSource("ui/DialerSettingsScreen.kt").readText(Charsets.UTF_8)
        val settingsSanitized = stripCommentsAndStrings(settingsRaw)

        val listRowCalls = findNamedCalls(settingsSanitized, "PharosListRow")
        assertTrue("DialerSettingsScreen must contain PharosListRow entries", listRowCalls.size >= 10)
        for (call in listRowCalls) {
            assertTrue(
                "PharosListRow at line ${call.lineNumber} must set subtitleMaxLines = 6",
                Regex("""\bsubtitleMaxLines\s*=\s*6\b""").containsMatchIn(call.args)
            )
        }

        val themeSelectorBody = extractFunctionBody(settingsSanitized, "ThemeModeSegmentedSelector")
        assertNotNull(themeSelectorBody)
        assertTrue(
            "ThemeModeSegmentedSelector must enforce >= 48.dp height and maxLines = 2",
            themeSelectorBody!!.contains("PharosSpacing.minTouchTarget") &&
                themeSelectorBody.contains("maxLines = 2")
        )
    }

    @Test
    fun dialerHelpGuideScreen_legalWarningHonestTierGuidanceAndZeroJargon() {
        val enSections = buildEnglishGuideSections()
        val ruSections = buildRussianGuideSections()
        assertEquals("EN and RU help guide must have matching section IDs", enSections.map { it.id }, ruSections.map { it.id })

        val enRecSection = enSections.firstOrNull { it.id == "call_recording" }
        val ruRecSection = ruSections.firstOrNull { it.id == "call_recording" }
        assertNotNull("EN help guide must contain call_recording section", enRecSection)
        assertNotNull("RU help guide must contain call_recording section", ruRecSection)

        val enRecCaution = enRecSection!!.items.mapNotNull { it.callout }.firstOrNull { it.tone == PharosCalloutTone.CAUTION }
        val ruRecCaution = ruRecSection!!.items.mapNotNull { it.callout }.firstOrNull { it.tone == PharosCalloutTone.CAUTION }
        assertNotNull("EN call_recording section must include CAUTION legal warning", enRecCaution)
        assertNotNull("RU call_recording section must include CAUTION legal warning", ruRecCaution)
        assertTrue(enRecCaution!!.body.contains("illegal", ignoreCase = true) && enRecCaution.body.contains("own risk", ignoreCase = true))
        assertTrue(ruRecCaution!!.body.contains("законом", ignoreCase = true) && ruRecCaution.body.contains("риск", ignoreCase = true))

        val enAllText = flattenGuideText(enSections)
        val ruAllText = flattenGuideText(ruSections)

        // Must cover Standard, Shizuku (not bundled), Root, why you may not need them, +7/8 grouping, spam, encrypted vault
        assertTrue(enAllText.contains("Standard", ignoreCase = true))
        assertTrue(enAllText.contains("Shizuku bridge is not bundled in this build", ignoreCase = true))
        assertTrue(enAllText.contains("Root", ignoreCase = true))
        assertTrue(enRecSection.items.any { it.id == "why_no_shizuku_or_root" })
        assertTrue(enAllText.contains("+7") && enAllText.contains("Encrypted recordings vault", ignoreCase = true))
        assertTrue(enAllText.contains("Spam", ignoreCase = true) && enAllText.contains("blocklist", ignoreCase = true))

        assertTrue(ruAllText.contains("Стандарт", ignoreCase = true))
        assertTrue(ruAllText.contains("Мост Shizuku не встроен в эту сборку", ignoreCase = true))
        assertTrue(ruAllText.contains("Root", ignoreCase = true))
        assertTrue(ruRecSection.items.any { it.id == "why_no_shizuku_or_root" })
        assertTrue(ruAllText.contains("+7") && ruAllText.contains("Зашифрованное хранилище", ignoreCase = true))
        assertTrue(ruAllText.contains("спам", ignoreCase = true) && ruAllText.contains("чёрный список", ignoreCase = true))

        assertNoForbiddenJargon("DialerHelpGuideScreen(EN)", enAllText)
        assertNoForbiddenJargon("DialerHelpGuideScreen(RU)", ruAllText)
        assertFalse("EN help guide must not mention T9", Regex("""\bT9\b""", RegexOption.IGNORE_CASE).containsMatchIn(enAllText))
        assertFalse("RU help guide must not mention T9", Regex("""\bT9\b""", RegexOption.IGNORE_CASE).containsMatchIn(ruAllText))
        for (rawApi in listOf("ROLE_DIALER", "VOICE_RECOGNITION", "VOICE_COMMUNICATION", "ALLOWLIST_ONLY", "EXCEPT_DENYLIST")) {
            assertFalse("EN help guide must not leak raw enum/API '$rawApi'", enAllText.contains(rawApi))
            assertFalse("RU help guide must not leak raw enum/API '$rawApi'", ruAllText.contains(rawApi))
        }
    }

    // --- 5. Wave 19 Hygiene & Security Static Guard ---

    @Test
    fun wave19Files_zeroEmojisZeroLogsZeroWorldModesZeroJargon() {
        val files = listOf(
            "recording/PrivilegedTierDetector.kt",
            "recording/CallRecordingManager.kt",
            "ui/RecordingDiagnosticScreen.kt",
            "ui/RecordingDiagnosticSections.kt",
            "ui/RecordingDiagnosticDetails.kt",
            "ui/RecordingPlayerSheet.kt",
            "ui/RecordingsScreen.kt",
            "ui/RecordingRulesScreen.kt",
            "ui/DialerSettingsScreen.kt",
            "ui/DialerHelpGuideScreen.kt"
        )
        for (rel in files) {
            val raw = resolveDialerSource(rel).readText(Charsets.UTF_8)
            val sanitized = stripCommentsAndStrings(raw)
            val stringsAndComments = extractCommentsAndStringLiterals(raw)

            assertNoEmojiCodePoints(rel, raw)
            assertNoAndroidLogs(rel, sanitized)
            assertNoWorldReadableModes(rel, sanitized)
            assertNoForbiddenJargon(rel, stringsAndComments)
        }
    }

    // --- Helpers ---

    private fun sampleCapabilities(
        tier1NativeAvailable: Boolean = true,
        tier2ShizukuInstalled: Boolean = false,
        tier2ShizukuPermissionGranted: Boolean = false,
        tier3CaptureAudioOutputGranted: Boolean = false,
        tier3RootBinaryPresent: Boolean = false,
        tier2BridgeBundled: Boolean = false
    ): TierCapabilities = TierCapabilities(
        tier1NativeAvailable = tier1NativeAvailable,
        tier2ShizukuInstalled = tier2ShizukuInstalled,
        tier2ShizukuPermissionGranted = tier2ShizukuPermissionGranted,
        tier3CaptureAudioOutputGranted = tier3CaptureAudioOutputGranted,
        tier3RootBinaryPresent = tier3RootBinaryPresent,
        bestAvailableTier = PrivilegedTierDetector.resolveBestTier(
            tier2BridgeBundled = tier2BridgeBundled,
            tier2ShizukuInstalled = tier2ShizukuInstalled,
            tier2ShizukuPermissionGranted = tier2ShizukuPermissionGranted,
            tier3CaptureAudioOutputGranted = tier3CaptureAudioOutputGranted
        ),
        detailSummary = "test-summary",
        tier2BridgeBundled = tier2BridgeBundled
    )

    private fun sampleRecording(
        id: Long,
        phoneNumber: String,
        contactName: String = "",
        direction: String = "INCOMING",
        format: String = "M4A",
        note: String = ""
    ): CallRecordingEntity = CallRecordingEntity(
        id = id,
        phoneNumber = phoneNumber,
        contactName = contactName,
        direction = direction,
        startedAtMillis = 1_760_000_000_000L,
        durationMs = 45_000L,
        format = format,
        tierUsed = RecordingTier.TIER_1_NATIVE.name,
        encryptedFilePath = "/tmp/test_rec_$id.enc",
        fileSizeBytes = 128_000L,
        waveformPeaks = "",
        note = note,
        isStarred = false
    )

    private fun buildTestPcm16WavBytes(sampleCount: Int, amplitude: Int, sampleRateHz: Int = 16_000): ByteArray {
        val dataSize = sampleCount * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeLeInt(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun writeLeShort(v: Short) = out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v).array())

        writeAscii("RIFF")
        writeLeInt(36 + dataSize)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeLeInt(16)
        writeLeShort(1) // PCM
        writeLeShort(1) // mono
        writeLeInt(sampleRateHz)
        writeLeInt(sampleRateHz * 2)
        writeLeShort(2)
        writeLeShort(16)
        writeAscii("data")
        writeLeInt(dataSize)
        for (i in 0 until sampleCount) {
            val sample = (sin(2.0 * PI * 440.0 * i / sampleRateHz) * amplitude).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            writeLeShort(sample)
        }
        return out.toByteArray()
    }

    private fun flattenGuideText(sections: List<team.pharos.design.components.PharosGuideSection>): String = buildString {
        for (section in sections) {
            appendLine(section.title)
            appendLine(section.summary)
            for (item in section.items) {
                appendLine(item.title)
                appendLine(item.body)
                item.keywords.forEach { appendLine(it) }
                item.table?.let { table ->
                    table.headers.forEach { appendLine(it) }
                    table.rows.forEach { row -> row.forEach { appendLine(it) } }
                    table.caption?.let { appendLine(it) }
                }
                item.callout?.let { callout ->
                    appendLine(callout.title)
                    appendLine(callout.body)
                }
            }
        }
    }

    private fun parseStringsXml(file: File): Map<String, String> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>(nodes.length)
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val name = node.attributes?.getNamedItem("name")?.nodeValue ?: continue
            map[name] = node.textContent.orEmpty()
        }
        return map
    }

    private fun countLines(file: File): Int = file.readLines(Charsets.UTF_8).size

    private fun resolveDialerSource(relativeUnderPackage: String): File {
        val candidates = listOf(
            File("src/main/java/team/pharos/dialer/$relativeUnderPackage"),
            File("app-dialer/src/main/java/team/pharos/dialer/$relativeUnderPackage")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected source paths exist: ${candidates.joinToString()}")
    }

    private fun resolveDialerResFile(relativeUnderRes: String): File {
        val candidates = listOf(
            File("src/main/res/$relativeUnderRes"),
            File("app-dialer/src/main/res/$relativeUnderRes")
        )
        return candidates.firstOrNull(File::exists)
            ?: error("None of the expected resource paths exist: ${candidates.joinToString()}")
    }

    private fun extractFunctionBody(source: String, functionName: String): String? {
        val matcher = Regex("""\bfun\s+$functionName\s*\(""")
        val match = matcher.find(source) ?: return null
        val openParen = match.range.last
        val closeParen = findMatchingDelimiter(source, openParen, '(', ')')
        if (closeParen < 0) return null
        val openBrace = source.indexOf('{', closeParen + 1)
        if (openBrace < 0) return null
        val closeBrace = findMatchingDelimiter(source, openBrace, '{', '}')
        if (closeBrace < 0) return null
        return source.substring(openBrace + 1, closeBrace)
    }

    private data class NamedCall(val lineNumber: Int, val args: String)

    private fun findNamedCalls(sanitized: String, name: String): List<NamedCall> {
        val matcher = Regex("""(?<!\.)\b$name\s*\(""")
        val out = mutableListOf<NamedCall>()
        for (match in matcher.findAll(sanitized)) {
            val openParen = match.range.last
            val closeParen = findMatchingDelimiter(sanitized, openParen, '(', ')')
            val args = if (closeParen > openParen) sanitized.substring(openParen + 1, closeParen) else ""
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            out.add(NamedCall(lineNumber = lineNumber, args = args))
        }
        return out
    }

    private fun assertNoForbiddenJargon(location: String, text: String) {
        val forbiddenTokens = listOf(
            "Safe Rust",
            "Wasm",
            "HKDF",
            "EtM",
            "PHAR02",
            "AEAD",
            "E2EE",
            "isolatedProcess",
            "(" + "T9" + ")"
        )
        for (token in forbiddenTokens) {
            assertFalse(
                "$location must not contain technical jargon '$token'",
                text.contains(token, ignoreCase = false)
            )
        }
    }

    private fun assertNoAndroidLogs(name: String, sanitized: String) {
        assertFalse(
            "$name must not emit android.util.Log calls",
            Regex("""\bLog\.(v|d|i|w|e|wtf)\s*\(""").containsMatchIn(sanitized)
        )
    }

    private fun assertNoWorldReadableModes(name: String, sanitized: String) {
        val worldReadable = "MODE_WORLD_" + "READABLE"
        val worldWriteable = "MODE_WORLD_" + "WRITEABLE"
        assertFalse(
            "$name must not use world-accessible file modes",
            sanitized.contains(worldReadable) || sanitized.contains(worldWriteable)
        )
    }

    private fun assertNoEmojiCodePoints(location: String, text: String) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val isEmojiRange = cp in 0x1F300..0x1FAFF || cp in 0x2600..0x27BF
            assertFalse(
                "$location must not contain emoji code point U+${cp.toString(16).uppercase()}",
                isEmojiRange
            )
            i += Character.charCount(cp)
        }
    }

    private fun assertAllLazyCallsHaveKeysAndContentTypes(screenName: String, sanitized: String) {
        val calls = findLazyDslCalls(sanitized)
        assertTrue("$screenName must define LazyColumn/LazyRow entries", calls.isNotEmpty())
        for (call in calls) {
            assertTrue(
                "$screenName.${call.name} at line ${call.lineNumber} must specify explicit key =",
                call.hasExplicitKey
            )
            assertTrue(
                "$screenName.${call.name} at line ${call.lineNumber} must specify explicit contentType =",
                call.hasExplicitContentType
            )
        }
    }

    private fun findMatchingDelimiter(text: String, openIndex: Int, openChar: Char, closeChar: Char): Int {
        var depth = 0
        for (i in openIndex until text.length) {
            when (text[i]) {
                openChar -> depth++
                closeChar -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private data class LazyDslCall(
        val name: String,
        val lineNumber: Int,
        val hasExplicitKey: Boolean,
        val hasExplicitContentType: Boolean
    )

    private fun findLazyDslCalls(sanitized: String): List<LazyDslCall> {
        val matcher = Regex("""(?<!\.)\b(item|items|itemsIndexed|stickyHeader)\s*\(""")
        val calls = mutableListOf<LazyDslCall>()
        for (match in matcher.findAll(sanitized)) {
            val name = match.groupValues[1]
            val openParen = match.range.last
            val closeParen = findMatchingDelimiter(sanitized, openParen, '(', ')')
            val args = if (closeParen > openParen) sanitized.substring(openParen + 1, closeParen) else ""
            val lineNumber = sanitized.substring(0, match.range.first).count { it == '\n' } + 1
            calls.add(
                LazyDslCall(
                    name = name,
                    lineNumber = lineNumber,
                    hasExplicitKey = hasTopLevelNamedArgument(args, "key"),
                    hasExplicitContentType = hasTopLevelNamedArgument(args, "contentType")
                )
            )
        }
        return calls
    }

    private fun hasTopLevelNamedArgument(args: String, argName: String): Boolean {
        var parenDepth = 0
        var braceDepth = 0
        var bracketDepth = 0
        var i = 0
        while (i < args.length) {
            val ch = args[i]
            when (ch) {
                '(' -> parenDepth++
                ')' -> if (parenDepth > 0) parenDepth--
                '{' -> braceDepth++
                '}' -> if (braceDepth > 0) braceDepth--
                '[' -> bracketDepth++
                ']' -> if (bracketDepth > 0) bracketDepth--
                else -> if (parenDepth == 0 && braceDepth == 0 && bracketDepth == 0 && ch == argName[0]) {
                    val prevOk = i == 0 || !isIdentPart(args[i - 1])
                    if (prevOk && args.startsWith(argName, i)) {
                        val afterName = i + argName.length
                        val nextOk = afterName >= args.length || !isIdentPart(args[afterName])
                        if (nextOk) {
                            var j = afterName
                            while (j < args.length && args[j].isWhitespace()) j++
                            if (j < args.length && args[j] == '=' &&
                                (j + 1 >= args.length || args[j + 1] != '=')
                            ) {
                                return true
                            }
                        }
                    }
                }
            }
            i++
        }
        return false
    }

    private fun isIdentPart(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    private fun extractCommentsAndStringLiterals(source: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(source[i])
                        i++
                    }
                    out.append('\n')
                }
                ch == '/' && next == '*' -> {
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            i += 2
                        } else {
                            out.append(cur)
                            i++
                        }
                    }
                    out.append('\n')
                }
                source.startsWith("\"\"\"", i) -> {
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(source[i])
                        i++
                    }
                    if (i < source.length) i += 3
                    out.append('\n')
                }
                ch == '"' -> {
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append(source[i]).append(source[i + 1])
                            i += 2
                        } else {
                            out.append(source[i])
                            i++
                        }
                    }
                    if (i < source.length) i++
                    out.append('\n')
                }
                else -> i++
            }
        }
        return out.toString()
    }

    private fun stripCommentsAndStrings(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                ch == '/' && next == '/' -> {
                    out.append("  ")
                    i += 2
                    while (i < source.length && source[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                }
                ch == '/' && next == '*' -> {
                    out.append("  ")
                    i += 2
                    var depth = 1
                    while (i < source.length && depth > 0) {
                        val cur = source[i]
                        val peek = if (i + 1 < source.length) source[i + 1] else '\u0000'
                        if (cur == '/' && peek == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (cur == '*' && peek == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (cur == '\n') '\n' else ' ')
                            i++
                        }
                    }
                }
                source.startsWith("\"\"\"", i) -> {
                    out.append("   ")
                    i += 3
                    while (i < source.length && !source.startsWith("\"\"\"", i)) {
                        out.append(if (source[i] == '\n') '\n' else ' ')
                        i++
                    }
                    if (i < source.length) {
                        out.append("   ")
                        i += 3
                    }
                }
                ch == '"' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (source[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }
                ch == '\'' -> {
                    out.append(' ')
                    i++
                    while (i < source.length && source[i] != '\'') {
                        if (source[i] == '\\' && i + 1 < source.length) {
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(' ')
                            i++
                        }
                    }
                    if (i < source.length) {
                        out.append(' ')
                        i++
                    }
                }
                else -> {
                    out.append(ch)
                    i++
                }
            }
        }
        return out.toString()
    }
}
