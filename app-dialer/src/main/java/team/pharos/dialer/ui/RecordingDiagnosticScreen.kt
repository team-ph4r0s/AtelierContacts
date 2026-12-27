package team.pharos.dialer.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodecList
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.common.runCatchingCancellable
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.PrivilegedTierDetector
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFallbackPolicy
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.RecordingSilenceDetector
import team.pharos.dialer.recording.RecordingTier
import team.pharos.dialer.recording.RootCaptureStatus
import team.pharos.dialer.recording.ShizukuBridgeStatus
import team.pharos.dialer.recording.TierCapabilities

private const val PROBE_BYTES_PER_SAMPLE = 2
private const val PROBE_CHUNKS_PER_SECOND = 20
private const val PROBE_MIN_CHUNK_SHORTS = 400
private const val PROBE_TOTAL_DURATION_MS = 10_000L
private const val PROBE_BAR_COUNT = 28
private const val PROBE_UI_EMIT_INTERVAL_MS = 100L
private const val PROBE_POLL_IDLE_DELAY_MS = 15L
private const val PROBE_MIN_RMS_THRESHOLD = 0.012f
private const val PROBE_MIN_PEAK_THRESHOLD = 0.035f
private const val DIAG_ACTION_COOLDOWN_MS = 450L
private const val PROBE_ACTION_COOLDOWN_MS = 350L
private const val MIME_OPUS = "audio/opus"
private const val MIME_AAC = "audio/mp4a-latm"
private const val PCM_MAX_FLOAT = 32_768f
private const val PCM_MAX_DOUBLE = 32_768.0
private const val PCM_MIN_SHORT_ABS = 32_768
private const val DISABLED_SEGMENT_ALPHA = 0.45f
private const val BASELINE_ALPHA = 0.28f
private const val WARNING_CONTAINER_ALPHA = 0.12f
private const val WARNING_BORDER_ALPHA = 0.32f
private const val SUCCESS_CONTAINER_ALPHA = 0.12f
private const val SILENT_TICK_HEIGHT_PX = 3f

private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val PillShape = RoundedCornerShape(PharosCornerRadius.pill)
private val SegmentMinHeight = 40.dp
private val StatusIconSize = 20.dp
private val ButtonIconSize = 18.dp
private val ProbeProgressHeight = 6.dp
private val ProbeBarStripHeight = 28.dp

private val RETENTION_OPTIONS_DAYS = listOf(0, 30, 90, 180)

// Ordered to match RecordingFallbackPolicy.DEFAULT_SOURCE_PRIORITY for mic-capable sources.
private enum class ProbeSource(val audioSource: Int, val durationMs: Long) {
    VOICE_RECOGNITION(RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_RECOGNITION, 3_334L),
    VOICE_COMMUNICATION(RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION, 3_333L),
    MIC(RecordingFallbackPolicy.AUDIO_SOURCE_MIC, 3_333L)
}

private enum class ProbeSourceStatus {
    IDLE,
    TESTING,
    DONE,
    LOW_SIGNAL,
    UNAVAILABLE,
    ERROR,
    CANCELLED
}

@Immutable
private data class SourceProbeResult(
    val source: ProbeSource,
    val status: ProbeSourceStatus = ProbeSourceStatus.IDLE,
    val rms: Float = 0f,
    val peak: Float = 0f,
    val sampleRateHz: Int = 0,
    val totalSamples: Long = 0L,
    val rmsBars: List<Float> = List(PROBE_BAR_COUNT) { 0f },
    val sampledBarCount: Int = 0
)

@Immutable
private data class FormatProbeOutcome(
    val requestedFormat: RecordingFormat,
    val resolvedFormat: RecordingFormat,
    val fallbackApplied: Boolean
)

@Immutable
private data class ProbeWinner(
    val source: ProbeSource,
    val format: RecordingFormat,
    val requestedFormat: RecordingFormat,
    val sampleRateHz: Int,
    val rms: Float,
    val peak: Float,
    val isFallbackSource: Boolean,
    val isFallbackFormat: Boolean,
    val isFallbackSampleRate: Boolean
)

@Immutable
private data class AudioProbeUiState(
    val isRunning: Boolean = false,
    val activeSource: ProbeSource? = null,
    val elapsedMs: Long = 0L,
    val results: Map<ProbeSource, SourceProbeResult> = ProbeSource.entries.associateWith { source ->
        SourceProbeResult(source = source)
    },
    val hasCompletedRun: Boolean = false,
    val formatOutcome: FormatProbeOutcome? = null,
    val winner: ProbeWinner? = null
) {
    val overallProgress: Float
        get() = (elapsedMs.toFloat() / PROBE_TOTAL_DURATION_MS.toFloat()).coerceIn(0f, 1f)

    val remainingSeconds: Float
        get() = ((PROBE_TOTAL_DURATION_MS - elapsedMs).coerceAtLeast(0L) / 1_000f)
}

@Immutable
private data class CapabilityRowUi(
    val icon: ImageVector,
    val tint: Color,
    val title: String,
    val subtitle: String,
    val statusLabel: String,
    val onClick: (() -> Unit)? = null
)

@Immutable
private data class SegmentOption<T>(
    val value: T,
    val label: String,
    val enabled: Boolean = true
)

@Immutable
private data class RadioOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null
)

private fun tryAcquireDiagnosticCooldown(
    lastActionTimeMs: androidx.compose.runtime.MutableLongState,
    cooldownMs: Long
): Boolean {
    val now = SystemClock.elapsedRealtime()
    val last = lastActionTimeMs.longValue
    if (last != 0L && (now - last) in 0L until cooldownMs) {
        return false
    }
    lastActionTimeMs.longValue = now
    return true
}

@Composable
fun RecordingDiagnosticScreen(
    config: RecordingConfig,
    onUpdateConfig: (RecordingConfig) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val haptics = rememberPharosHaptics()

    var capabilities by remember(context) { mutableStateOf(PrivilegedTierDetector.detect(context)) }
    val isRu = remember(context) { isRussianLocale(context) }
    val latestConfig by rememberUpdatedState(config)
    val latestOnUpdateConfig by rememberUpdatedState(onUpdateConfig)
    val latestOnBack by rememberUpdatedState(onBack)
    val latestPreferredFormat by rememberUpdatedState(config.preferredFormat)
    var probeState by remember { mutableStateOf(AudioProbeUiState()) }
    var permissionDeniedForProbe by remember { mutableStateOf(false) }
    var pendingProbeAfterPermission by remember { mutableStateOf(false) }
    var showLegalInfoDialog by remember { mutableStateOf(false) }
    var pendingAutoRecordMode by remember { mutableStateOf<AutoRecordMode?>(null) }
    var pendingProbeAfterConsent by remember { mutableStateOf(false) }
    val probeJobRef = remember { AtomicReference<Job?>(null) }
    val runCounter = remember { AtomicLong(0L) }
    val recorderGuard = remember { ProbeRecorderGuard() }
    val lastActionTimeMs = remember { mutableLongStateOf(0L) }
    val lastProbeStartTimeMs = remember { mutableLongStateOf(0L) }
    val lastProbeStopTimeMs = remember { mutableLongStateOf(0L) }

    val stopProbe = remember(recorderGuard, coroutineScope, runCounter, probeJobRef) {
        {
            if (probeState.isRunning || probeJobRef.get()?.isActive == true) {
                runCounter.incrementAndGet()
                recorderGuard.requestCancelCurrent()
                probeJobRef.getAndSet(null)?.cancel()
                coroutineScope.launch(Dispatchers.IO) {
                    recorderGuard.stopActiveIfCancelled()
                }
                probeState = probeState.copy(
                    isRunning = false,
                    activeSource = null,
                    results = probeState.results.mapValues { (_, result) ->
                        if (result.status == ProbeSourceStatus.TESTING) {
                            result.copy(status = ProbeSourceStatus.CANCELLED)
                        } else {
                            result
                        }
                    }
                )
            }
        }
    }

    val startProbeExecution = remember(context, coroutineScope, recorderGuard, runCounter, probeJobRef) {
        {
            if (!probeState.isRunning) {
                val runId = runCounter.incrementAndGet()
                recorderGuard.beginRun(runId)
                val previousJob = probeJobRef.get()
                previousJob?.cancel()
                permissionDeniedForProbe = false
                val initialResults = ProbeSource.entries.associateWith { source ->
                    SourceProbeResult(source = source)
                }
                val preferredFormatSnapshot = latestPreferredFormat
                probeState = AudioProbeUiState(
                    isRunning = true,
                    activeSource = ProbeSource.entries.first(),
                    elapsedMs = 0L,
                    results = initialResults,
                    hasCompletedRun = false,
                    formatOutcome = null,
                    winner = null
                )
                val job = coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        recorderGuard.stopActiveIfCancelled()
                    }
                    previousJob?.cancelAndJoin()
                    if (!currentCoroutineContext().isActive || runCounter.get() != runId) {
                        return@launch
                    }
                    runFullAudioProbe(
                        context = context.applicationContext,
                        runId = runId,
                        preferredFormat = preferredFormatSnapshot,
                        recorderGuard = recorderGuard,
                        isCurrentRun = { runCounter.get() == runId },
                        onStateUpdate = { next ->
                            if (runCounter.get() == runId) {
                                probeState = next
                            }
                        }
                    )
                }
                probeJobRef.set(job)
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        capabilities = PrivilegedTierDetector.detect(context)
        val shouldStart = pendingProbeAfterPermission
        pendingProbeAfterPermission = false
        if (granted) {
            permissionDeniedForProbe = false
            if (shouldStart) {
                if (!latestConfig.legalConsentAcknowledged) {
                    pendingProbeAfterConsent = true
                } else {
                    startProbeExecution()
                }
            }
        } else if (shouldStart) {
            permissionDeniedForProbe = true
        }
    }

    val proceedWithProbePermissionOrStart = remember(context, micPermissionLauncher, startProbeExecution) {
        {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                startProbeExecution()
            } else {
                pendingProbeAfterPermission = true
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val requestOrStartProbe = remember(haptics, proceedWithProbePermissionOrStart, lastProbeStartTimeMs) {
        {
            if (!probeState.isRunning && tryAcquireDiagnosticCooldown(lastProbeStartTimeMs, PROBE_ACTION_COOLDOWN_MS)) {
                if (!latestConfig.legalConsentAcknowledged) {
                    haptics.warning()
                    pendingProbeAfterConsent = true
                } else {
                    haptics.confirm()
                    proceedWithProbePermissionOrStart()
                }
            }
        }
    }

    val guardedOnStartProbe = requestOrStartProbe
    val guardedOnStopProbe = remember(haptics, stopProbe, lastProbeStopTimeMs) {
        {
            if (probeState.isRunning && tryAcquireDiagnosticCooldown(lastProbeStopTimeMs, PROBE_ACTION_COOLDOWN_MS)) {
                haptics.tick()
                stopProbe()
            }
        }
    }
    val guardedOnRequestMicPermission = remember(haptics, micPermissionLauncher, lastActionTimeMs) {
        {
            if (tryAcquireDiagnosticCooldown(lastActionTimeMs, DIAG_ACTION_COOLDOWN_MS)) {
                haptics.tick()
                pendingProbeAfterPermission = false
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
    val guardedOnBack = remember(haptics, lastActionTimeMs) {
        {
            if (tryAcquireDiagnosticCooldown(lastActionTimeMs, DIAG_ACTION_COOLDOWN_MS)) {
                haptics.tick()
                latestOnBack()
            }
        }
    }
    val stableOnSelectTier = remember(haptics) {
        { tier: RecordingTier ->
            val current = latestConfig
            if (current.preferredTier != tier) {
                haptics.tick()
                latestOnUpdateConfig(current.copy(preferredTier = tier))
            }
        }
    }
    val stableOnSelectFormat = remember(haptics) {
        { format: RecordingFormat ->
            val current = latestConfig
            if (current.preferredFormat != format) {
                haptics.tick()
                latestOnUpdateConfig(current.copy(preferredFormat = format))
            }
        }
    }
    val stableOnToggleSpeakerphone = remember(haptics) {
        { enabled: Boolean ->
            val current = latestConfig
            if (current.speakerphoneAssist != enabled) {
                haptics.tick()
                latestOnUpdateConfig(current.copy(speakerphoneAssist = enabled))
            }
        }
    }
    val stableOnToggleComplianceTone = remember(haptics) {
        { enabled: Boolean ->
            val current = latestConfig
            if (current.playComplianceTone != enabled) {
                haptics.tick()
                latestOnUpdateConfig(current.copy(playComplianceTone = enabled))
            }
        }
    }
    val stableOnSelectMode = remember(haptics) {
        { mode: AutoRecordMode ->
            val current = latestConfig
            if (current.autoRecordMode != mode) {
                if (mode != AutoRecordMode.OFF && !current.legalConsentAcknowledged) {
                    haptics.warning()
                    pendingAutoRecordMode = mode
                } else {
                    haptics.tick()
                    latestOnUpdateConfig(current.copy(autoRecordMode = mode))
                }
            }
        }
    }
    val stableOnSelectDays = remember(haptics) {
        { days: Int ->
            val current = latestConfig
            if (current.retentionDays != days) {
                haptics.tick()
                latestOnUpdateConfig(current.copy(retentionDays = days))
            }
        }
    }

    DisposableEffect(lifecycleOwner, context, stopProbe) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    capabilities = PrivilegedTierDetector.detect(context)
                    if (capabilities.tier1NativeAvailable) {
                        permissionDeniedForProbe = false
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (probeJobRef.get()?.isActive == true) {
                        stopProbe()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCounter.incrementAndGet()
            recorderGuard.requestCancelCurrent()
            probeJobRef.getAndSet(null)?.cancel()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            PharosTopBar(
                title = stringResource(R.string.rec_diag_title),
                onBack = guardedOnBack,
                backContentDescription = stringResource(R.string.rec_diag_back)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = innerPadding.calculateTopPadding() + PharosSpacing.xs,
                bottom = innerPadding.calculateBottomPadding() + PharosSpacing.xl
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
        ) {
            item(key = "legal_warning", contentType = "legal_warning") {
                RecordingLegalWarningCard(
                    onClick = {
                        haptics.tick()
                        showLegalInfoDialog = true
                    }
                )
            }

            item(key = "capabilities", contentType = "capabilities") {
                CapabilitiesSection(
                    capabilities = capabilities,
                    isRu = isRu,
                    onRequestMicPermission = guardedOnRequestMicPermission
                )
            }

            item(key = "audio_probe", contentType = "audio_probe") {
                AudioSourceProbeSection(
                    probeState = probeState,
                    isRu = isRu,
                    permissionDenied = permissionDeniedForProbe,
                    onStartProbe = guardedOnStartProbe,
                    onStopProbe = guardedOnStopProbe
                )
            }

            item(key = "engine_and_format", contentType = "engine_and_format") {
                EngineAndFormatSection(
                    config = config,
                    capabilities = capabilities,
                    isRu = isRu,
                    onSelectTier = stableOnSelectTier,
                    onSelectFormat = stableOnSelectFormat
                )
            }

            item(key = "capture_options", contentType = "capture_options") {
                CaptureOptionsSection(
                    config = config,
                    onToggleSpeakerphone = stableOnToggleSpeakerphone,
                    onToggleComplianceTone = stableOnToggleComplianceTone
                )
            }

            item(key = "auto_record_mode", contentType = "auto_record_mode") {
                AutoRecordModeSection(
                    selectedMode = config.autoRecordMode,
                    onSelectMode = stableOnSelectMode
                )
            }

            item(key = "retention", contentType = "retention") {
                RetentionSection(
                    selectedDays = config.retentionDays,
                    onSelectDays = stableOnSelectDays
                )
            }
        }
    }

    val modePendingConsent = pendingAutoRecordMode
    if (modePendingConsent != null) {
        RecordingLegalWarningDialog(
            requireConsent = true,
            onConfirm = {
                pendingAutoRecordMode = null
                haptics.confirm()
                latestOnUpdateConfig(
                    latestConfig.copy(
                        legalConsentAcknowledged = true,
                        autoRecordMode = modePendingConsent
                    )
                )
            },
            onDismiss = {
                pendingAutoRecordMode = null
            }
        )
    } else if (pendingProbeAfterConsent) {
        RecordingLegalWarningDialog(
            requireConsent = true,
            onConfirm = {
                pendingProbeAfterConsent = false
                haptics.confirm()
                latestOnUpdateConfig(
                    latestConfig.copy(legalConsentAcknowledged = true)
                )
                proceedWithProbePermissionOrStart()
            },
            onDismiss = {
                pendingProbeAfterConsent = false
            }
        )
    } else if (showLegalInfoDialog) {
        RecordingLegalWarningDialog(
            requireConsent = !config.legalConsentAcknowledged,
            onConfirm = {
                showLegalInfoDialog = false
                haptics.confirm()
                latestOnUpdateConfig(
                    latestConfig.copy(legalConsentAcknowledged = true)
                )
            },
            onDismiss = {
                showLegalInfoDialog = false
            }
        )
    }
}

@Composable
internal fun RecordingLegalWarningCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clip(ControlShape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, PharosTheme.colors.warning.copy(alpha = WARNING_BORDER_ALPHA)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(ChipShape)
                    .background(PharosTheme.colors.warning.copy(alpha = WARNING_CONTAINER_ALPHA)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = PharosTheme.colors.warning,
                    modifier = Modifier.size(StatusIconSize)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = stringResource(R.string.rec_legal_warning_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.rec_legal_warning_summary),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun RecordingLegalWarningDialog(
    requireConsent: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = PharosTheme.colors.warning,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.rec_legal_warning_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            PharosPrivacyShield(enabled = true)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.rec_legal_warning_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            if (requireConsent) {
                Button(
                    onClick = onConfirm,
                    shape = ControlShape,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(stringResource(R.string.rec_legal_confirm))
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(stringResource(R.string.action_close))
                }
            }
        },
        dismissButton = if (requireConsent) {
            {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(stringResource(R.string.rec_legal_cancel))
                }
            }
        } else {
            null
        }
    )
}

@Composable
private fun CapabilitiesSection(
    capabilities: TierCapabilities,
    isRu: Boolean,
    onRequestMicPermission: () -> Unit
) {
    val tier2Ready = capabilities.tier2BridgeBundled &&
        capabilities.tier2ShizukuInstalled &&
        capabilities.tier2ShizukuPermissionGranted
    val tier2InstalledNoBridge = capabilities.shizukuStatus == ShizukuBridgeStatus.INSTALLED_BRIDGE_NOT_BUNDLED
    val rootGranted = capabilities.rootCaptureStatus == RootCaptureStatus.CAPTURE_PERMISSION_GRANTED
    val rootBinaryPresent = capabilities.rootCaptureStatus == RootCaptureStatus.ROOT_BINARY_NO_PERMISSION

    val rows = listOf(
        CapabilityRowUi(
            icon = if (capabilities.tier1NativeAvailable) {
                Icons.Rounded.CheckCircleOutline
            } else {
                Icons.Rounded.MicOff
            },
            tint = if (capabilities.tier1NativeAvailable) {
                PharosTheme.colors.success
            } else {
                PharosTheme.colors.warning
            },
            title = stringResource(R.string.rec_diag_tier1_title),
            subtitle = stringResource(
                if (capabilities.tier1NativeAvailable) {
                    R.string.rec_diag_tier1_ready
                } else {
                    R.string.rec_diag_tier1_permission_needed
                }
            ),
            statusLabel = stringResource(
                if (capabilities.tier1NativeAvailable) {
                    R.string.rec_diag_status_ready
                } else {
                    R.string.rec_diag_status_permission
                }
            ),
            onClick = if (!capabilities.tier1NativeAvailable) onRequestMicPermission else null
        ),
        CapabilityRowUi(
            icon = when {
                tier2Ready -> Icons.Rounded.CheckCircleOutline
                tier2InstalledNoBridge -> Icons.Rounded.WarningAmber
                else -> Icons.Rounded.ErrorOutline
            },
            tint = when {
                tier2Ready -> PharosTheme.colors.success
                tier2InstalledNoBridge -> PharosTheme.colors.warning
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            title = stringResource(R.string.rec_diag_tier2_title),
            subtitle = when {
                tier2Ready -> stringResource(R.string.rec_diag_tier2_authorized)
                tier2InstalledNoBridge -> if (isRu) {
                    "Служба не запущена. Запись без root работает."
                } else {
                    "Service not running. Non-root recording works."
                }
                else -> if (isRu) {
                    "Необязательный помощник. Запись без root работает."
                } else {
                    "Optional helper. Non-root recording works."
                }
            },
            statusLabel = when {
                tier2Ready -> stringResource(R.string.rec_diag_status_ready)
                tier2InstalledNoBridge -> if (isRu) "Нет моста" else "No bridge"
                else -> stringResource(R.string.rec_diag_status_unavailable)
            }
        ),
        CapabilityRowUi(
            icon = when {
                rootGranted -> Icons.Rounded.CheckCircleOutline
                rootBinaryPresent -> Icons.Rounded.WarningAmber
                else -> Icons.Rounded.ErrorOutline
            },
            tint = when {
                rootGranted -> PharosTheme.colors.success
                rootBinaryPresent -> PharosTheme.colors.warning
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
            title = stringResource(R.string.rec_diag_tier3_title),
            subtitle = stringResource(
                when {
                    rootGranted -> R.string.rec_diag_tier3_granted
                    rootBinaryPresent -> R.string.rec_diag_tier3_su_present_no_grant
                    else -> R.string.rec_diag_tier3_unavailable
                }
            ),
            statusLabel = stringResource(
                when {
                    rootGranted -> R.string.rec_diag_status_ready
                    rootBinaryPresent -> R.string.rec_diag_status_no_grant
                    else -> R.string.rec_diag_status_unavailable
                }
            )
        )
    )

    PharosGroupedSection(
        title = stringResource(R.string.rec_diag_section_capabilities),
        footer = stringResource(R.string.rec_diag_capabilities_footer)
    ) {
        rows.forEachIndexed { index, row ->
            PharosListRow(
                title = row.title,
                subtitle = row.subtitle,
                meta = row.statusLabel,
                leading = {
                    Icon(
                        imageVector = row.icon,
                        contentDescription = null,
                        tint = row.tint,
                        modifier = Modifier.size(StatusIconSize)
                    )
                },
                onClick = row.onClick
            )
            if (index < rows.lastIndex) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
            }
        }
    }
}

@Composable
private fun AudioSourceProbeSection(
    probeState: AudioProbeUiState,
    isRu: Boolean,
    permissionDenied: Boolean,
    onStartProbe: () -> Unit,
    onStopProbe: () -> Unit
) {
    PharosGroupedSection(
        title = stringResource(R.string.rec_diag_section_probe),
        footer = stringResource(R.string.rec_diag_probe_footer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Text(
                text = stringResource(R.string.rec_diag_probe_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            IdleVsInCallLimitationNotice(isRu = isRu)

            if (probeState.isRunning) {
                val activeLabel = probeState.activeSource?.let { sourceLabel(it) }.orEmpty()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.rec_diag_probe_active_source, activeLabel),
                            style = MaterialTheme.typography.labelLarge,
                            color = PharosTheme.colors.accentInk,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                        Text(
                            text = stringResource(
                                R.string.rec_diag_probe_remaining,
                                probeState.remainingSeconds
                            ),
                            style = PharosTextStyles.tabularNumberCaption.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    LinearProgressIndicator(
                        progress = { probeState.overallProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(ProbeProgressHeight)
                            .clip(PillShape),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = PharosTheme.colors.surfaceSubtle,
                        strokeCap = StrokeCap.Round
                    )
                    Text(
                        text = stringResource(R.string.rec_diag_probe_hint_speak),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (permissionDenied) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MicOff,
                        contentDescription = null,
                        tint = PharosTheme.colors.warning,
                        modifier = Modifier.size(ButtonIconSize)
                    )
                    Text(
                        text = stringResource(R.string.rec_diag_probe_permission_denied),
                        style = MaterialTheme.typography.bodySmall,
                        color = PharosTheme.colors.warning
                    )
                }
            }

            if (probeState.isRunning) {
                OutlinedButton(
                    onClick = onStopProbe,
                    shape = ControlShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(text = stringResource(R.string.rec_diag_probe_stop))
                }
            } else {
                Button(
                    onClick = onStartProbe,
                    shape = ControlShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(text = stringResource(R.string.rec_diag_probe_run))
                }
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        if (probeState.hasCompletedRun && !probeState.isRunning) {
            ProbeOutcomeSummaryCard(
                winner = probeState.winner,
                formatOutcome = probeState.formatOutcome,
                isRu = isRu
            )
            PharosInsetDivider(startIndent = PharosSpacing.md)
        }

        ProbeSource.entries.forEachIndexed { index, source ->
            val result = probeState.results[source] ?: SourceProbeResult(source = source)
            ProbeSourceRow(result = result, isRu = isRu)
            if (index < ProbeSource.entries.lastIndex) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
            }
        }
    }
}

@Composable
private fun IdleVsInCallLimitationNotice(isRu: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ControlShape)
            .background(PharosTheme.colors.warning.copy(alpha = WARNING_CONTAINER_ALPHA))
            .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = PharosTheme.colors.warning,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(ButtonIconSize)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (isRu) {
                    "Тест микрофона в простое — не запись линии вызова"
                } else {
                    "Idle microphone test is not call-line capture"
                },
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isRu) {
                    "Эта проверка измеряет только вход микрофона вне звонка. Во время вызова Android и прошивки OEM часто глушат удалённый канал без CAPTURE_AUDIO_OUTPUT — убедитесь коротким тестовым звонком."
                } else {
                    "This check measures idle microphone input only. During an active call, Android and OEM firmware often mute the far-end path without CAPTURE_AUDIO_OUTPUT — verify with a short test call."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProbeOutcomeSummaryCard(
    winner: ProbeWinner?,
    formatOutcome: FormatProbeOutcome?,
    isRu: Boolean
) {
    val containerColor = if (winner != null) {
        PharosTheme.colors.success.copy(alpha = SUCCESS_CONTAINER_ALPHA)
    } else {
        PharosTheme.colors.warning.copy(alpha = WARNING_CONTAINER_ALPHA)
    }
    val accentTint = if (winner != null) {
        PharosTheme.colors.success
    } else {
        PharosTheme.colors.warning
    }
    val icon = if (winner != null) {
        Icons.Rounded.CheckCircleOutline
    } else {
        Icons.Rounded.WarningAmber
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm)
            .clip(ControlShape)
            .background(containerColor)
            .padding(PharosSpacing.sm)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentTint,
                modifier = Modifier.size(ButtonIconSize)
            )
            Text(
                text = if (winner != null) {
                    if (isRu) "Выбранная конфигурация (тест в простое)" else "Winning fallback config (idle test)"
                } else {
                    if (isRu) "Рабочий сигнал не обнаружен" else "No usable signal detected"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (winner != null) {
            val sourceText = sourceLabel(winner.source) + if (winner.isFallbackSource) {
                if (isRu) " (резервный)" else " (fallback)"
            } else {
                ""
            }
            val formatText = formatDisplayLabel(winner.format) + if (winner.isFallbackFormat) {
                if (isRu) {
                    " (вместо ${formatDisplayLabel(winner.requestedFormat)})"
                } else {
                    " (fallback from ${formatDisplayLabel(winner.requestedFormat)})"
                }
            } else {
                ""
            }
            val sampleRateText = remember(winner.sampleRateHz, winner.isFallbackSampleRate, isRu) {
                formatSampleRate(winner.sampleRateHz, isRu) + if (winner.isFallbackSampleRate) {
                    if (isRu) " (резервная)" else " (fallback)"
                } else {
                    ""
                }
            }
            val winnerRmsText = remember(winner.rms) { formatLevel(winner.rms) }
            val winnerPeakText = remember(winner.peak) { formatLevel(winner.peak) }
            Text(
                text = if (isRu) "Источник: $sourceText" else "Source: $sourceText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isRu) "Кодек/формат: $formatText" else "Codec/format: $formatText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (isRu) "Частота дискретизации: $sampleRateText" else "Sample rate: $sampleRateText",
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    R.string.rec_diag_probe_metrics,
                    winnerRmsText,
                    winnerPeakText
                ),
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val rmsThresholdText = remember { formatLevel(PROBE_MIN_RMS_THRESHOLD) }
            val peakThresholdText = remember { formatLevel(PROBE_MIN_PEAK_THRESHOLD) }
            Text(
                text = if (isRu) {
                    "Ни один источник не превысил порог сигнала (RMS ≥ $rmsThresholdText, пик ≥ $peakThresholdText). Говорите громче рядом с микрофоном и повторите проверку."
                } else {
                    "No source exceeded the signal threshold (RMS ≥ $rmsThresholdText, Peak ≥ $peakThresholdText). Speak closer to the microphone and retry."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (formatOutcome != null) {
                val codecText = formatDisplayLabel(formatOutcome.resolvedFormat) + if (formatOutcome.fallbackApplied) {
                    if (isRu) {
                        " (вместо ${formatDisplayLabel(formatOutcome.requestedFormat)})"
                    } else {
                        " (fallback from ${formatDisplayLabel(formatOutcome.requestedFormat)})"
                    }
                } else {
                    ""
                }
                Text(
                    text = if (isRu) "Цепочка кодеков: $codecText" else "Codec fallback: $codecText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ProbeSourceRow(
    result: SourceProbeResult,
    isRu: Boolean
) {
    val isSilent = result.totalSamples == 0L || result.peak <= 0f
    val statusText = when (result.status) {
        ProbeSourceStatus.IDLE -> stringResource(R.string.rec_diag_probe_status_idle)
        ProbeSourceStatus.TESTING -> stringResource(R.string.rec_diag_probe_status_testing)
        ProbeSourceStatus.DONE -> stringResource(R.string.rec_diag_probe_status_done)
        ProbeSourceStatus.LOW_SIGNAL -> if (isSilent) {
            stringResource(R.string.rec_diag_probe_status_silent)
        } else if (isRu) {
            "Шум/тихо"
        } else {
            "Noise floor"
        }
        ProbeSourceStatus.UNAVAILABLE -> stringResource(R.string.rec_diag_probe_status_unavailable)
        ProbeSourceStatus.ERROR -> stringResource(R.string.rec_diag_probe_status_error)
        ProbeSourceStatus.CANCELLED -> stringResource(R.string.rec_diag_probe_status_cancelled)
    }

    val statusColor = when (result.status) {
        ProbeSourceStatus.TESTING -> PharosTheme.colors.accentInk
        ProbeSourceStatus.DONE -> PharosTheme.colors.success
        ProbeSourceStatus.LOW_SIGNAL -> PharosTheme.colors.warning
        ProbeSourceStatus.UNAVAILABLE,
        ProbeSourceStatus.ERROR -> PharosTheme.colors.danger
        ProbeSourceStatus.IDLE,
        ProbeSourceStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val barColor = when (result.status) {
        ProbeSourceStatus.TESTING -> MaterialTheme.colorScheme.primary
        ProbeSourceStatus.DONE -> PharosTheme.colors.success
        ProbeSourceStatus.LOW_SIGNAL -> PharosTheme.colors.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val formattedRate = remember(result.sampleRateHz, isRu) {
        if (result.sampleRateHz > 0) formatSampleRate(result.sampleRateHz, isRu) else ""
    }
    val rateSuffix = if (formattedRate.isNotEmpty()) " · $formattedRate" else ""
    val rmsText = remember(result.rms) { formatLevel(result.rms) }
    val peakText = remember(result.peak) { formatLevel(result.peak) }
    val floorThresholdText = remember { formatLevel(PROBE_MIN_RMS_THRESHOLD) }
    val metricsText = when {
        result.totalSamples > 0L -> {
            val base = stringResource(
                R.string.rec_diag_probe_metrics,
                rmsText,
                peakText
            )
            val floorNote = if (result.status == ProbeSourceStatus.LOW_SIGNAL) {
                if (isRu) " · ниже порога $floorThresholdText"
                else " · below $floorThresholdText floor"
            } else {
                ""
            }
            base + rateSuffix + floorNote
        }
        result.status == ProbeSourceStatus.LOW_SIGNAL ->
            stringResource(R.string.rec_diag_probe_no_samples) + rateSuffix
        result.status == ProbeSourceStatus.TESTING && formattedRate.isNotEmpty() ->
            formattedRate
        else ->
            stringResource(R.string.rec_diag_probe_no_signal_yet)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (result.status == ProbeSourceStatus.TESTING) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(ButtonIconSize)
                )
                Text(
                    text = sourceLabel(result.source),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (result.status == ProbeSourceStatus.TESTING) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        }
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(PharosSpacing.xs))
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = statusColor,
                maxLines = 1,
                softWrap = false
            )
        }

        MeasuredRmsBarStrip(
            bars = result.rmsBars,
            sampledCount = result.sampledBarCount,
            activeColor = barColor,
            baselineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = BASELINE_ALPHA),
            modifier = Modifier
                .fillMaxWidth()
                .height(ProbeBarStripHeight)
        )

        Text(
            text = metricsText,
            style = PharosTextStyles.tabularNumberCaption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MeasuredRmsBarStrip(
    bars: List<Float>,
    sampledCount: Int,
    activeColor: Color,
    baselineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val count = PROBE_BAR_COUNT
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f || count <= 0) return@Canvas

        val slotWidth = width / count
        val gap = (slotWidth * 0.3f).coerceAtLeast(2f)
        val barWidth = (slotWidth - gap).coerceAtLeast(2f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (i in 0 until count) {
            val left = i * slotWidth + (slotWidth - barWidth) / 2f
            val isSampled = i < sampledCount
            val measured = if (isSampled && i < bars.size) bars[i].coerceIn(0f, 1f) else 0f
            val barHeight = if (isSampled) {
                (measured * height).coerceAtLeast(SILENT_TICK_HEIGHT_PX).coerceAtMost(height)
            } else {
                SILENT_TICK_HEIGHT_PX
            }
            val top = height - barHeight
            drawRoundRect(
                color = if (isSampled) activeColor else baselineColor,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = radius
            )
        }
    }
}

@Composable
private fun EngineAndFormatSection(
    config: RecordingConfig,
    capabilities: TierCapabilities,
    isRu: Boolean,
    onSelectTier: (RecordingTier) -> Unit,
    onSelectFormat: (RecordingFormat) -> Unit
) {
    val tier2Supported = capabilities.tier2BridgeBundled &&
        capabilities.tier2ShizukuInstalled &&
        capabilities.tier2ShizukuPermissionGranted
    val tier3Supported = capabilities.tier3CaptureAudioOutputGranted
    val effectiveTier = remember(config.preferredTier, capabilities) {
        PrivilegedTierDetector.resolveEffectiveTier(config.preferredTier, capabilities)
    }

    val tierOptions = listOf(
        SegmentOption(
            value = RecordingTier.TIER_1_NATIVE,
            label = stringResource(R.string.rec_diag_tier_short_1),
            enabled = true
        ),
        SegmentOption(
            value = RecordingTier.TIER_2_SHIZUKU,
            label = stringResource(R.string.rec_diag_tier_short_2),
            enabled = tier2Supported
        ),
        SegmentOption(
            value = RecordingTier.TIER_3_ROOT_VOICE_CALL,
            label = stringResource(R.string.rec_diag_tier_short_3),
            enabled = tier3Supported
        )
    )

    val formatOptions = listOf(
        SegmentOption(
            value = RecordingFormat.M4A,
            label = stringResource(R.string.rec_diag_format_m4a),
            enabled = true
        ),
        SegmentOption(
            value = RecordingFormat.OPUS,
            label = stringResource(R.string.rec_diag_format_opus),
            enabled = true
        ),
        SegmentOption(
            value = RecordingFormat.WAV,
            label = stringResource(R.string.rec_diag_format_wav),
            enabled = true
        )
    )

    val tierNote = if (config.preferredTier != effectiveTier) {
        stringResource(R.string.rec_diag_tier_fallback_note, tierShortLabel(effectiveTier))
    } else if (!tier2Supported || !tier3Supported) {
        if (isRu) {
            "Служба Shizuku сейчас недоступна; обычная запись без root продолжает работать через микрофон."
        } else {
            "Shizuku service is currently unavailable; standard non-root recording continues to work via microphone."
        }
    } else {
        null
    }

    val formatHint = when (config.preferredFormat) {
        RecordingFormat.M4A -> stringResource(R.string.rec_diag_format_hint_m4a)
        RecordingFormat.OPUS -> stringResource(R.string.rec_diag_format_hint_opus)
        RecordingFormat.WAV -> stringResource(R.string.rec_diag_format_hint_wav)
    }

    val showOpusFallbackNote = config.preferredFormat == RecordingFormat.OPUS &&
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_engine)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.rec_diag_preferred_tier_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            SegmentedSelectorRow(
                options = tierOptions,
                selected = effectiveTier,
                onSelect = onSelectTier
            )
            if (tierNote != null) {
                Text(
                    text = tierNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (config.preferredTier != effectiveTier) {
                        PharosTheme.colors.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.md)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Text(
                text = stringResource(R.string.rec_diag_format_label),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            SegmentedSelectorRow(
                options = formatOptions,
                selected = config.preferredFormat,
                onSelect = onSelectFormat
            )
            Text(
                text = formatHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (showOpusFallbackNote) {
                Text(
                    text = stringResource(R.string.rec_diag_format_opus_fallback_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = PharosTheme.colors.warning
                )
            }
        }
    }
}

@Composable
private fun CaptureOptionsSection(
    config: RecordingConfig,
    onToggleSpeakerphone: (Boolean) -> Unit,
    onToggleComplianceTone: (Boolean) -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_capture)) {
        PharosListRow(
            title = stringResource(R.string.rec_diag_speakerphone_title),
            subtitle = stringResource(R.string.rec_diag_speakerphone_desc),
            trailing = {
                Switch(
                    checked = config.speakerphoneAssist,
                    onCheckedChange = onToggleSpeakerphone
                )
            },
            onClick = { onToggleSpeakerphone(!config.speakerphoneAssist) }
        )
        PharosInsetDivider(startIndent = PharosSpacing.md)
        PharosListRow(
            title = stringResource(R.string.rec_diag_compliance_tone_title),
            subtitle = stringResource(R.string.rec_diag_compliance_tone_desc),
            trailing = {
                Switch(
                    checked = config.playComplianceTone,
                    onCheckedChange = onToggleComplianceTone
                )
            },
            onClick = { onToggleComplianceTone(!config.playComplianceTone) }
        )
    }
}

@Composable
private fun AutoRecordModeSection(
    selectedMode: AutoRecordMode,
    onSelectMode: (AutoRecordMode) -> Unit
) {
    val options = listOf(
        RadioOption(
            value = AutoRecordMode.OFF,
            title = stringResource(R.string.rec_diag_auto_off),
            subtitle = stringResource(R.string.rec_diag_auto_off_desc)
        ),
        RadioOption(
            value = AutoRecordMode.ALL_CALLS,
            title = stringResource(R.string.rec_diag_auto_all),
            subtitle = stringResource(R.string.rec_diag_auto_all_desc)
        ),
        RadioOption(
            value = AutoRecordMode.UNKNOWN_ONLY,
            title = stringResource(R.string.rec_diag_auto_unknown),
            subtitle = stringResource(R.string.rec_diag_auto_unknown_desc)
        ),
        RadioOption(
            value = AutoRecordMode.ALLOWLIST_ONLY,
            title = stringResource(R.string.rec_diag_auto_allowlist),
            subtitle = stringResource(R.string.rec_diag_auto_allowlist_desc)
        ),
        RadioOption(
            value = AutoRecordMode.EXCEPT_DENYLIST,
            title = stringResource(R.string.rec_diag_auto_except_denylist),
            subtitle = stringResource(R.string.rec_diag_auto_except_denylist_desc)
        )
    )

    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_auto_record)) {
        RadioOptionList(
            options = options,
            selected = selectedMode,
            onSelect = onSelectMode
        )
    }
}

@Composable
private fun RetentionSection(
    selectedDays: Int,
    onSelectDays: (Int) -> Unit
) {
    val options = RETENTION_OPTIONS_DAYS.map { days ->
        val label = when (days) {
            0 -> stringResource(R.string.rec_diag_retention_forever)
            30 -> stringResource(R.string.rec_diag_retention_30_days)
            90 -> stringResource(R.string.rec_diag_retention_90_days)
            else -> stringResource(R.string.rec_diag_retention_180_days)
        }
        RadioOption(value = days, title = label)
    }

    PharosGroupedSection(title = stringResource(R.string.rec_diag_section_retention)) {
        RadioOptionList(
            options = options,
            selected = selectedDays,
            onSelect = onSelectDays
        )
    }
}

@Composable
private fun <T> SegmentedSelectorRow(
    options: List<SegmentOption<T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .clip(ControlShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEach { option ->
            val isSelected = option.value == selected && option.enabled
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = SegmentMinHeight)
                    .clip(ChipShape)
                    .background(
                        if (isSelected) {
                            PharosTheme.colors.accentSoft
                        } else {
                            Color.Transparent
                        }
                    )
                    .alpha(if (option.enabled) 1f else DISABLED_SEGMENT_ALPHA)
                    .selectable(
                        selected = isSelected,
                        enabled = option.enabled,
                        role = Role.RadioButton,
                        onClick = {
                            if (!isSelected) {
                                onSelect(option.value)
                            }
                        }
                    )
                    .padding(horizontal = PharosSpacing.xxs, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun <T> RadioOptionList(
    options: List<RadioOption<T>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Column(modifier = Modifier.selectableGroup()) {
        options.forEachIndexed { index, option ->
            val isSelected = option.value == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = {
                            if (!isSelected) {
                                onSelect(option.value)
                            }
                        }
                    )
                    .padding(horizontal = PharosSpacing.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = option.title,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!option.subtitle.isNullOrBlank()) {
                        Text(
                            text = option.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                RadioButton(
                    selected = isSelected,
                    onClick = null
                )
            }
            if (index < options.lastIndex) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
            }
        }
    }
}

@Composable
private fun sourceLabel(source: ProbeSource): String = when (source) {
    ProbeSource.VOICE_COMMUNICATION -> stringResource(R.string.rec_diag_source_voice_comm)
    ProbeSource.VOICE_RECOGNITION -> stringResource(R.string.rec_diag_source_voice_rec)
    ProbeSource.MIC -> stringResource(R.string.rec_diag_source_mic)
}

@Composable
private fun tierShortLabel(tier: RecordingTier): String = when (tier) {
    RecordingTier.TIER_1_NATIVE -> stringResource(R.string.rec_diag_tier_short_1)
    RecordingTier.TIER_2_SHIZUKU -> stringResource(R.string.rec_diag_tier_short_2)
    RecordingTier.TIER_3_ROOT_VOICE_CALL -> stringResource(R.string.rec_diag_tier_short_3)
}

private fun formatLevel(value: Float): String =
    String.format(Locale.ROOT, "%.3f", value.coerceIn(0f, 1f))

private fun formatSampleRate(sampleRateHz: Int, isRu: Boolean): String =
    if (isRu) "$sampleRateHz Гц" else "$sampleRateHz Hz"

private fun formatDisplayLabel(format: RecordingFormat): String = when (format) {
    RecordingFormat.OPUS -> "Opus (OGG)"
    RecordingFormat.M4A -> "M4A (AAC)"
    RecordingFormat.WAV -> "WAV (PCM)"
}

private fun isRussianLocale(context: Context): Boolean {
    val locale: Locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        context.resources.configuration.locales.get(0) ?: Locale.getDefault()
    } else {
        @Suppress("DEPRECATION")
        context.resources.configuration.locale ?: Locale.getDefault()
    }
    return locale.language.equals("ru", ignoreCase = true)
}

private fun hasUsableSignal(
    totalSamples: Long,
    rms: Float,
    peak: Float
): Boolean {
    val minRms = maxOf(PROBE_MIN_RMS_THRESHOLD, RecordingSilenceDetector.DEFAULT_SILENCE_THRESHOLD)
    return totalSamples > 0L &&
        rms.isFinite() &&
        peak.isFinite() &&
        rms >= minRms &&
        peak >= PROBE_MIN_PEAK_THRESHOLD
}

private fun isEncoderAvailable(mimeType: String, minApi: Int): Boolean = runCatching {
    if (Build.VERSION.SDK_INT < minApi) return@runCatching false
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
        info.isEncoder && info.supportedTypes.any { type ->
            type.equals(mimeType, ignoreCase = true)
        }
    }
}.getOrDefault(false)

private fun resolveFormatProbeOutcome(preferredFormat: RecordingFormat): FormatProbeOutcome {
    val opusSupported = isEncoderAvailable(MIME_OPUS, minApi = Build.VERSION_CODES.Q)
    val aacSupported = isEncoderAvailable(MIME_AAC, minApi = Build.VERSION_CODES.BASE)
    val chain = RecordingFallbackPolicy.buildFormatFallbackChain(
        preferred = preferredFormat,
        sdkInt = Build.VERSION.SDK_INT,
        opusSupported = opusSupported
    )
    val resolved = chain.firstOrNull { candidate ->
        when (candidate) {
            RecordingFormat.OPUS -> opusSupported
            RecordingFormat.M4A -> aacSupported
            RecordingFormat.WAV -> true
        }
    } ?: RecordingFormat.WAV
    return FormatProbeOutcome(
        requestedFormat = preferredFormat,
        resolvedFormat = resolved,
        fallbackApplied = resolved != preferredFormat
    )
}

private fun selectWinningSource(results: Collection<SourceProbeResult>): SourceProbeResult? =
    results
        .filter { result ->
            result.status == ProbeSourceStatus.DONE &&
                hasUsableSignal(result.totalSamples, result.rms, result.peak)
        }
        .maxWithOrNull(
            compareBy<SourceProbeResult> { it.rms }
                .thenBy { it.peak }
                .thenByDescending { ProbeSource.entries.indexOf(it.source) }
        )

private class ProbeRecorderGuard {
    private val lock = Any()
    private var currentRunId: Long = 0L
    private var cancelledUpToRunId: Long = 0L
    private var guardedRecord: GuardedRecord? = null

    private class GuardedRecord(
        val runId: Long,
        val record: AudioRecord,
        var released: Boolean = false
    )

    fun beginRun(runId: Long) {
        synchronized(lock) {
            if (runId > currentRunId) {
                cancelledUpToRunId = maxOf(cancelledUpToRunId, currentRunId)
                currentRunId = runId
            }
        }
    }

    fun requestCancelCurrent() {
        synchronized(lock) {
            cancelledUpToRunId = maxOf(cancelledUpToRunId, currentRunId)
        }
    }

    fun isCancelled(runId: Long): Boolean = synchronized(lock) {
        runId <= cancelledUpToRunId
    }

    fun attach(runId: Long, record: AudioRecord): AudioRecord? {
        val accepted = synchronized(lock) {
            if (runId <= cancelledUpToRunId) {
                false
            } else {
                guardedRecord = GuardedRecord(runId = runId, record = record)
                true
            }
        }
        if (!accepted) {
            releaseRecordQuietly(record)
            return null
        }
        return record
    }

    fun stopActiveIfCancelled() {
        synchronized(lock) {
            val active = guardedRecord ?: return
            if (!active.released && active.runId <= cancelledUpToRunId) {
                stopRecordQuietly(active.record)
            }
        }
    }

    fun detachAndRelease(record: AudioRecord) {
        synchronized(lock) {
            val active = guardedRecord
            if (active != null && active.record === record) {
                if (!active.released) {
                    active.released = true
                    stopRecordQuietly(active.record)
                    runCatching { active.record.release() }
                }
                guardedRecord = null
            }
        }
    }

    fun releaseUnattached(record: AudioRecord) {
        releaseRecordQuietly(record)
    }

    private fun stopRecordQuietly(record: AudioRecord) {
        runCatching {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        }
    }

    private fun releaseRecordQuietly(record: AudioRecord) {
        stopRecordQuietly(record)
        runCatching { record.release() }
    }
}

private suspend fun runFullAudioProbe(
    context: Context,
    runId: Long,
    preferredFormat: RecordingFormat,
    recorderGuard: ProbeRecorderGuard,
    isCurrentRun: () -> Boolean,
    onStateUpdate: (AudioProbeUiState) -> Unit
) {
    val resultsMap = ProbeSource.entries.associateWith { source ->
        SourceProbeResult(source = source)
    }.toMutableMap()
    val probeStartMs = SystemClock.elapsedRealtime()
    val supportedRates = withContext(Dispatchers.IO) {
        RecordingFallbackPolicy.selectSupportedSampleRates(
            candidates = RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY
        ) { candidateRate ->
            AudioRecord.getMinBufferSize(
                candidateRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        }
    }
    val formatOutcome = withContext(Dispatchers.IO) {
        resolveFormatProbeOutcome(preferredFormat)
    }

    try {
        for (source in ProbeSource.entries) {
            if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) break

            val elapsedBefore = (SystemClock.elapsedRealtime() - probeStartMs)
                .coerceIn(0L, PROBE_TOTAL_DURATION_MS)
            resultsMap[source] = SourceProbeResult(
                source = source,
                status = ProbeSourceStatus.TESTING
            )
            if (isCurrentRun()) {
                onStateUpdate(
                    AudioProbeUiState(
                        isRunning = true,
                        activeSource = source,
                        elapsedMs = elapsedBefore,
                        results = resultsMap.toMap()
                    )
                )
            }

            val sourceResult = withContext(Dispatchers.IO) {
                measureAudioSource(
                    context = context,
                    source = source,
                    runId = runId,
                    supportedSampleRates = supportedRates,
                    recorderGuard = recorderGuard,
                    onProgress = { partial ->
                        if (isCurrentRun()) {
                            val totalElapsed = (SystemClock.elapsedRealtime() - probeStartMs)
                                .coerceIn(0L, PROBE_TOTAL_DURATION_MS)
                            resultsMap[source] = partial
                            onStateUpdate(
                                AudioProbeUiState(
                                    isRunning = true,
                                    activeSource = source,
                                    elapsedMs = totalElapsed,
                                    results = resultsMap.toMap()
                                )
                            )
                        }
                    }
                )
            }

            resultsMap[source] = sourceResult
            val elapsedAfter = (SystemClock.elapsedRealtime() - probeStartMs)
                .coerceIn(0L, PROBE_TOTAL_DURATION_MS)
            if (isCurrentRun()) {
                onStateUpdate(
                    AudioProbeUiState(
                        isRunning = true,
                        activeSource = source,
                        elapsedMs = elapsedAfter,
                        results = resultsMap.toMap()
                    )
                )
            }
        }

        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
            throw CancellationException("Audio probe cancelled")
        }

        val finalElapsed = (SystemClock.elapsedRealtime() - probeStartMs)
            .coerceIn(0L, PROBE_TOTAL_DURATION_MS)
        val winningSourceResult = selectWinningSource(resultsMap.values)
        val topPrioritySource = ProbeSource.entries.first()
        val topPriorityRate = RecordingFallbackPolicy.SAMPLE_RATE_PRIORITY.first()
        val winner = winningSourceResult?.let { result ->
            ProbeWinner(
                source = result.source,
                format = formatOutcome.resolvedFormat,
                requestedFormat = formatOutcome.requestedFormat,
                sampleRateHz = result.sampleRateHz,
                rms = result.rms,
                peak = result.peak,
                isFallbackSource = result.source != topPrioritySource,
                isFallbackFormat = formatOutcome.fallbackApplied,
                isFallbackSampleRate = result.sampleRateHz != topPriorityRate
            )
        }
        if (isCurrentRun()) {
            onStateUpdate(
                AudioProbeUiState(
                    isRunning = false,
                    activeSource = null,
                    elapsedMs = finalElapsed,
                    results = resultsMap.toMap(),
                    hasCompletedRun = true,
                    formatOutcome = formatOutcome,
                    winner = winner
                )
            )
        }
    } catch (ce: CancellationException) {
        if (isCurrentRun()) {
            val cancelledElapsed = (SystemClock.elapsedRealtime() - probeStartMs)
                .coerceIn(0L, PROBE_TOTAL_DURATION_MS)
            val cancelledMap = resultsMap.mapValues { (_, result) ->
                if (result.status == ProbeSourceStatus.TESTING) {
                    result.copy(status = ProbeSourceStatus.CANCELLED)
                } else {
                    result
                }
            }
            onStateUpdate(
                AudioProbeUiState(
                    isRunning = false,
                    activeSource = null,
                    elapsedMs = cancelledElapsed,
                    results = cancelledMap,
                    hasCompletedRun = false,
                    formatOutcome = null,
                    winner = null
                )
            )
        }
        throw ce
    }
}

@SuppressLint("MissingPermission")
private suspend fun measureAudioSource(
    context: Context,
    source: ProbeSource,
    runId: Long,
    supportedSampleRates: List<Int>,
    recorderGuard: ProbeRecorderGuard,
    onProgress: suspend (SourceProbeResult) -> Unit
): SourceProbeResult {
    val hasPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
    if (!hasPermission) {
        return SourceProbeResult(source = source, status = ProbeSourceStatus.UNAVAILABLE)
    }

    if (supportedSampleRates.isEmpty()) {
        return SourceProbeResult(source = source, status = ProbeSourceStatus.UNAVAILABLE)
    }

    var audioRecord: AudioRecord? = null
    var actualSampleRateHz = 0
    for (candidateRate in supportedSampleRates) {
        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
            return SourceProbeResult(source = source, status = ProbeSourceStatus.CANCELLED)
        }

        val minBufferBytes = AudioRecord.getMinBufferSize(
            candidateRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) continue

        val minTargetBytes = (candidateRate / 5) * PROBE_BYTES_PER_SAMPLE
        val rawBufferBytes = maxOf(minBufferBytes * 2, minTargetBytes)
        val alignedBufferBytes = if (rawBufferBytes % 2 == 0) rawBufferBytes else rawBufferBytes + 1

        val candidate = runCatchingCancellable {
            AudioRecord(
                source.audioSource,
                candidateRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                alignedBufferBytes
            )
        }.getOrNull() ?: continue

        if (candidate.state != AudioRecord.STATE_INITIALIZED) {
            recorderGuard.releaseUnattached(candidate)
            continue
        }

        val attached = recorderGuard.attach(runId, candidate)
            ?: return SourceProbeResult(source = source, status = ProbeSourceStatus.CANCELLED)

        val started = runCatchingCancellable {
            attached.startRecording()
            attached.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrDefault(false)

        if (!started) {
            recorderGuard.detachAndRelease(attached)
            continue
        }

        audioRecord = attached
        actualSampleRateHz = attached.sampleRate.takeIf { it > 0 } ?: candidateRate
        break
    }

    val activeRecord = audioRecord
        ?: return SourceProbeResult(source = source, status = ProbeSourceStatus.UNAVAILABLE)

    val chunkShorts = (actualSampleRateHz / PROBE_CHUNKS_PER_SECOND)
        .coerceAtLeast(PROBE_MIN_CHUNK_SHORTS)
    val shortBuffer = ShortArray(chunkShorts)
    val barPeaks = FloatArray(PROBE_BAR_COUNT)
    var sampledBarCount = 0
    var totalSamples = 0L
    var totalSumSquares = 0.0
    var overallPeak = 0f
    var encounteredReadError = false

    try {
        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
            return SourceProbeResult(
                source = source,
                status = ProbeSourceStatus.CANCELLED,
                sampleRateHz = actualSampleRateHz
            )
        }

        val startMs = SystemClock.elapsedRealtime()
        var lastEmitMs = startMs

        while (currentCoroutineContext().isActive && !recorderGuard.isCancelled(runId)) {
            val elapsedMs = SystemClock.elapsedRealtime() - startMs
            if (elapsedMs >= source.durationMs) break

            val readCount = activeRecord.read(
                shortBuffer,
                0,
                shortBuffer.size,
                AudioRecord.READ_NON_BLOCKING
            )

            if (readCount < 0) {
                encounteredReadError = true
                break
            }

            if (readCount == 0) {
                delay(PROBE_POLL_IDLE_DELAY_MS)
            } else {
                var chunkSumSquares = 0.0
                for (i in 0 until readCount) {
                    val sample = shortBuffer[i].toInt()
                    val absSample = if (sample == Short.MIN_VALUE.toInt()) {
                        PCM_MIN_SHORT_ABS
                    } else {
                        abs(sample)
                    }
                    val normalized = absSample / PCM_MAX_FLOAT
                    if (normalized > overallPeak) {
                        overallPeak = normalized
                    }
                    val sampleDouble = sample.toDouble()
                    chunkSumSquares += sampleDouble * sampleDouble
                }

                totalSamples += readCount.toLong()
                totalSumSquares += chunkSumSquares

                val chunkRms = (sqrt(chunkSumSquares / readCount) / PCM_MAX_DOUBLE)
                    .toFloat()
                    .coerceIn(0f, 1f)
                val bucketIndex = ((elapsedMs * PROBE_BAR_COUNT) / source.durationMs)
                    .toInt()
                    .coerceIn(0, PROBE_BAR_COUNT - 1)
                if (chunkRms > barPeaks[bucketIndex]) {
                    barPeaks[bucketIndex] = chunkRms
                }
                if (bucketIndex + 1 > sampledBarCount) {
                    sampledBarCount = bucketIndex + 1
                }
            }

            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastEmitMs >= PROBE_UI_EMIT_INTERVAL_MS) {
                lastEmitMs = nowMs
                val currentRms = computeCumulativeRms(totalSumSquares, totalSamples)
                val snapshot = SourceProbeResult(
                    source = source,
                    status = ProbeSourceStatus.TESTING,
                    rms = currentRms,
                    peak = overallPeak.coerceIn(0f, 1f),
                    sampleRateHz = actualSampleRateHz,
                    totalSamples = totalSamples,
                    rmsBars = barPeaks.toList(),
                    sampledBarCount = sampledBarCount
                )
                withContext(Dispatchers.Main) {
                    onProgress(snapshot)
                }
            }
        }

        if (!currentCoroutineContext().isActive || recorderGuard.isCancelled(runId)) {
            return SourceProbeResult(
                source = source,
                status = ProbeSourceStatus.CANCELLED,
                rms = computeCumulativeRms(totalSumSquares, totalSamples),
                peak = overallPeak.coerceIn(0f, 1f),
                sampleRateHz = actualSampleRateHz,
                totalSamples = totalSamples,
                rmsBars = barPeaks.toList(),
                sampledBarCount = sampledBarCount
            )
        }

        val finalRms = computeCumulativeRms(totalSumSquares, totalSamples)
        val finalPeak = overallPeak.coerceIn(0f, 1f)
        val finalStatus = when {
            encounteredReadError -> ProbeSourceStatus.ERROR
            hasUsableSignal(totalSamples, finalRms, finalPeak) -> ProbeSourceStatus.DONE
            else -> ProbeSourceStatus.LOW_SIGNAL
        }
        return SourceProbeResult(
            source = source,
            status = finalStatus,
            rms = finalRms,
            peak = finalPeak,
            sampleRateHz = actualSampleRateHz,
            totalSamples = totalSamples,
            rmsBars = barPeaks.toList(),
            sampledBarCount = sampledBarCount
        )
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        return SourceProbeResult(
            source = source,
            status = ProbeSourceStatus.ERROR,
            rms = computeCumulativeRms(totalSumSquares, totalSamples),
            peak = overallPeak.coerceIn(0f, 1f),
            sampleRateHz = actualSampleRateHz,
            totalSamples = totalSamples,
            rmsBars = barPeaks.toList(),
            sampledBarCount = sampledBarCount
        )
    } finally {
        recorderGuard.detachAndRelease(activeRecord)
    }
}

private fun computeCumulativeRms(sumSquares: Double, sampleCount: Long): Float {
    if (sampleCount <= 0L) return 0f
    return (sqrt(sumSquares / sampleCount) / PCM_MAX_DOUBLE)
        .toFloat()
        .coerceIn(0f, 1f)
}
