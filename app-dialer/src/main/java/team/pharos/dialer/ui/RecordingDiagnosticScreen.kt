package team.pharos.dialer.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioRecord
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosSpacing
import team.pharos.dialer.R
import team.pharos.dialer.recording.AutoRecordMode
import team.pharos.dialer.recording.PrivilegedTierDetector
import team.pharos.dialer.recording.RecordingConfig
import team.pharos.dialer.recording.RecordingFallbackPolicy
import team.pharos.dialer.recording.RecordingFormat
import team.pharos.dialer.recording.RecordingTier

private const val DIAG_ACTION_COOLDOWN_MS = 450L
private const val PROBE_ACTION_COOLDOWN_MS = 350L

// Ordered to match RecordingFallbackPolicy.DEFAULT_SOURCE_PRIORITY for mic-capable sources.
internal enum class ProbeSource(val audioSource: Int, val durationMs: Long) {
    VOICE_RECOGNITION(RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_RECOGNITION, 3_334L),
    VOICE_COMMUNICATION(RecordingFallbackPolicy.AUDIO_SOURCE_VOICE_COMMUNICATION, 3_333L),
    MIC(RecordingFallbackPolicy.AUDIO_SOURCE_MIC, 3_333L)
}

internal enum class ProbeSourceStatus {
    IDLE, TESTING, DONE, LOW_SIGNAL, UNAVAILABLE, ERROR, CANCELLED
}

@Immutable
internal data class SourceProbeResult(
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
internal data class FormatProbeOutcome(
    val requestedFormat: RecordingFormat,
    val resolvedFormat: RecordingFormat,
    val fallbackApplied: Boolean
)

@Immutable
internal data class ProbeWinner(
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
internal data class AudioProbeUiState(
    val isRunning: Boolean = false,
    val activeSource: ProbeSource? = null,
    val elapsedMs: Long = 0L,
    val results: Map<ProbeSource, SourceProbeResult> = ProbeSource.entries.associateWith { SourceProbeResult(source = it) },
    val hasCompletedRun: Boolean = false,
    val formatOutcome: FormatProbeOutcome? = null,
    val winner: ProbeWinner? = null
) {
    val overallProgress: Float
        get() = (elapsedMs.toFloat() / PROBE_TOTAL_DURATION_MS.toFloat()).coerceIn(0f, 1f)

    val remainingSeconds: Float
        get() = ((PROBE_TOTAL_DURATION_MS - elapsedMs).coerceAtLeast(0L) / 1_000f)
}

private fun tryAcquireDiagnosticCooldown(
    lastActionTimeMs: MutableLongState,
    cooldownMs: Long
): Boolean {
    val now = SystemClock.elapsedRealtime()
    val last = lastActionTimeMs.longValue
    if (last != 0L && (now - last) in 0L until cooldownMs) return false
    lastActionTimeMs.longValue = now
    return true
}

private fun isDiagnosticRussianLocale(context: Context): Boolean {
    val locale: Locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        context.resources.configuration.locales.get(0) ?: Locale.getDefault()
    } else {
        @Suppress("DEPRECATION")
        context.resources.configuration.locale ?: Locale.getDefault()
    }
    return locale.language.equals("ru", ignoreCase = true)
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
    val isRu = remember(context) { isDiagnosticRussianLocale(context) }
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
    var diagnosticDetailsExpanded by rememberSaveable {
        mutableStateOf(DIAGNOSTIC_DETAILS_DEFAULT_EXPANDED)
    }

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
                coroutineScope.launch(Dispatchers.IO) { recorderGuard.stopActiveIfCancelled() }
                probeState = probeState.copy(
                    isRunning = false,
                    activeSource = null,
                    results = probeState.results.mapValues { (_, r) ->
                        if (r.status == ProbeSourceStatus.TESTING) r.copy(status = ProbeSourceStatus.CANCELLED) else r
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
                val preferredFormatSnapshot = latestPreferredFormat
                probeState = AudioProbeUiState(
                    isRunning = true,
                    activeSource = ProbeSource.entries.first(),
                    elapsedMs = 0L,
                    results = ProbeSource.entries.associateWith { SourceProbeResult(source = it) },
                    hasCompletedRun = false,
                    formatOutcome = null,
                    winner = null
                )
                val job = coroutineScope.launch {
                    withContext(Dispatchers.IO) { recorderGuard.stopActiveIfCancelled() }
                    previousJob?.cancelAndJoin()
                    if (!currentCoroutineContext().isActive || runCounter.get() != runId) return@launch
                    runFullAudioProbe(
                        context = context.applicationContext,
                        runId = runId,
                        preferredFormat = preferredFormatSnapshot,
                        recorderGuard = recorderGuard,
                        isCurrentRun = { runCounter.get() == runId },
                        onStateUpdate = { next -> if (runCounter.get() == runId) probeState = next }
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
                if (!latestConfig.legalConsentAcknowledged) pendingProbeAfterConsent = true
                else startProbeExecution()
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

    val guardedOnStartProbe = remember(haptics, proceedWithProbePermissionOrStart, lastProbeStartTimeMs) {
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
    val stableOnToggleDetails = remember(haptics) {
        {
            haptics.tick()
            diagnosticDetailsExpanded = !diagnosticDetailsExpanded
        }
    }

    DisposableEffect(lifecycleOwner, context, stopProbe) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    capabilities = PrivilegedTierDetector.detect(context)
                    if (capabilities.tier1NativeAvailable) permissionDeniedForProbe = false
                }
                Lifecycle.Event.ON_STOP -> {
                    if (probeJobRef.get()?.isActive == true) stopProbe()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
            item(key = "diagnostic_details", contentType = "diagnostic_details") {
                DiagnosticDetailsSection(
                    config = config,
                    capabilities = capabilities,
                    probeState = probeState,
                    isRu = isRu,
                    expanded = diagnosticDetailsExpanded,
                    onToggleExpanded = stableOnToggleDetails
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
                    latestConfig.copy(legalConsentAcknowledged = true, autoRecordMode = modePendingConsent)
                )
            },
            onDismiss = { pendingAutoRecordMode = null }
        )
    } else if (pendingProbeAfterConsent) {
        RecordingLegalWarningDialog(
            requireConsent = true,
            onConfirm = {
                pendingProbeAfterConsent = false
                haptics.confirm()
                latestOnUpdateConfig(latestConfig.copy(legalConsentAcknowledged = true))
                proceedWithProbePermissionOrStart()
            },
            onDismiss = { pendingProbeAfterConsent = false }
        )
    } else if (showLegalInfoDialog) {
        RecordingLegalWarningDialog(
            requireConsent = !config.legalConsentAcknowledged,
            onConfirm = {
                showLegalInfoDialog = false
                haptics.confirm()
                latestOnUpdateConfig(latestConfig.copy(legalConsentAcknowledged = true))
            },
            onDismiss = { showLegalInfoDialog = false }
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
            .clip(DiagControlShape)
            .clickable(role = Role.Button, onClick = onClick),
        shape = DiagControlShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, PharosTheme.colors.warning.copy(alpha = DIAG_WARNING_BORDER_ALPHA)),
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
                    .clip(DiagChipShape)
                    .background(PharosTheme.colors.warning.copy(alpha = DIAG_WARNING_CONTAINER_ALPHA)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = PharosTheme.colors.warning,
                    modifier = Modifier.size(DiagStatusIconSize)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = stringResource(R.string.rec_legal_warning_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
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
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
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
                    shape = DiagControlShape,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.rec_legal_confirm),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        dismissButton = if (requireConsent) {
            {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.rec_legal_cancel),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            null
        }
    )
}

internal class ProbeRecorderGuard {
    private val lock = Any()
    private var currentRunId: Long = 0L
    private var cancelledUpToRunId: Long = 0L
    private var guardedRecord: GuardedRecord? = null

    private class GuardedRecord(val runId: Long, val record: AudioRecord, var released: Boolean = false)

    fun beginRun(runId: Long) = synchronized(lock) {
        if (runId > currentRunId) {
            cancelledUpToRunId = maxOf(cancelledUpToRunId, currentRunId)
            currentRunId = runId
        }
    }

    fun requestCancelCurrent() = synchronized(lock) {
        cancelledUpToRunId = maxOf(cancelledUpToRunId, currentRunId)
    }

    fun isCancelled(runId: Long): Boolean = synchronized(lock) { runId <= cancelledUpToRunId }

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

    fun stopActiveIfCancelled() = synchronized(lock) {
        val active = guardedRecord ?: return
        if (!active.released && active.runId <= cancelledUpToRunId) stopRecordQuietly(active.record)
    }

    fun detachAndRelease(record: AudioRecord) = synchronized(lock) {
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

    fun releaseUnattached(record: AudioRecord) = releaseRecordQuietly(record)

    private fun stopRecordQuietly(record: AudioRecord) {
        runCatching {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
        }
    }

    private fun releaseRecordQuietly(record: AudioRecord) {
        stopRecordQuietly(record)
        runCatching { record.release() }
    }
}
