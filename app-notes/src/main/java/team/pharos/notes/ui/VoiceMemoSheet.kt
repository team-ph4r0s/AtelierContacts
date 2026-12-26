package team.pharos.notes.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.media.InlineVoiceMemoRecorder
import team.pharos.notes.media.NoteAttachmentHelper
import team.pharos.notes.media.RecordedVoiceMemo
import team.pharos.notes.media.VoiceMemoPlayer

private const val AMPLITUDE_BAR_COUNT = 32
private const val AMPLITUDE_POLL_MS = 50L
private const val PLAYBACK_POLL_MS = 60L
private const val ACTION_DEBOUNCE_MS = 350L
private const val MIN_BAR_FRACTION = 0.08f
private const val VOICE_DIR_PREFIX = "attachments/voice/"
private const val ATTACHMENTS_PREFIX = "attachments/"
private val WaveformHeight = 64.dp
private val PrimaryControlSize = 72.dp
private val SecondaryControlSize = 56.dp
private val StatusDotSize = 8.dp
private val HairlineWidth = 0.5.dp

private enum class VoiceMemoPhase {
    IDLE,
    RECORDING,
    RECORDING_PAUSED,
    PREVIEW,
}

private class VoiceMemoLifecycleTracker {
    var pendingRelativePath: String? = null
    var savedRelativePath: String? = null
}

/**
 * Modal sheet body for recording (with pause/resume), previewing (with pause/resume and
 * read-only playback progress slider), discarding, and saving a local voice memo.
 *
 * Preview metadata survives configuration changes via [rememberSaveable], while hardware
 * recorder/player instances are always released on dispose.
 */
@Composable
fun VoiceMemoSheetContent(
    hasAudioPermission: Boolean,
    onRequestAudioPermission: () -> Unit,
    onSaveMemo: (relativePath: String, sizeBytes: Long, durationMillis: Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val isRussian = remember(configuration) {
        val locale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
        locale.language.equals("ru", ignoreCase = true)
    }

    val recorder = remember(context) { InlineVoiceMemoRecorder(context) }
    val player = remember { VoiceMemoPlayer() }
    val lifecycleTracker = remember { VoiceMemoLifecycleTracker() }

    // Survive rotation for finalized preview recordings.
    var savedPreviewPath by rememberSaveable { mutableStateOf<String?>(null) }
    var savedPreviewSizeBytes by rememberSaveable { mutableLongStateOf(0L) }
    var savedPreviewDurationMs by rememberSaveable { mutableLongStateOf(0L) }

    val restoredMemo = remember(savedPreviewPath, savedPreviewSizeBytes, savedPreviewDurationMs, context) {
        val path = savedPreviewPath ?: return@remember null
        val file = resolveVoiceFileSafely(context, path)
        if (file != null && file.isFile && file.length() > 0L) {
            RecordedVoiceMemo(
                relativePath = path,
                sizeBytes = savedPreviewSizeBytes.takeIf { it > 0L } ?: file.length(),
                durationMillis = savedPreviewDurationMs.coerceAtLeast(0L),
            )
        } else {
            null
        }
    }

    var phase by remember {
        mutableStateOf(if (restoredMemo != null) VoiceMemoPhase.PREVIEW else VoiceMemoPhase.IDLE)
    }
    var elapsedMillis by remember { mutableLongStateOf(restoredMemo?.durationMillis ?: 0L) }
    var accumulatedRecordingMs by remember { mutableLongStateOf(0L) }
    var recordingSegmentStartMs by remember { mutableLongStateOf(0L) }
    var amplitudeBars by remember { mutableStateOf(List(AMPLITUDE_BAR_COUNT) { 0f }) }
    var recordedMemo by remember { mutableStateOf(restoredMemo) }
    var isPlayingPreview by remember { mutableStateOf(false) }
    var isPreviewPaused by remember { mutableStateOf(false) }
    var playbackPositionMs by remember { mutableIntStateOf(0) }
    var errorResId by remember { mutableStateOf<Int?>(null) }
    var lastActionElapsedMs by remember { mutableLongStateOf(0L) }
    var saveCommitted by remember { mutableStateOf(false) }

    // Keep saveable fields cleared if a restored file vanished from disk.
    LaunchedEffect(restoredMemo) {
        if (savedPreviewPath != null && restoredMemo == null) {
            savedPreviewPath = null
            savedPreviewSizeBytes = 0L
            savedPreviewDurationMs = 0L
            if (phase == VoiceMemoPhase.PREVIEW) {
                phase = VoiceMemoPhase.IDLE
                elapsedMillis = 0L
            }
        }
        lifecycleTracker.pendingRelativePath = recordedMemo?.relativePath
    }

    val runGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionElapsedMs >= ACTION_DEBOUNCE_MS) {
            lastActionElapsedMs = now
            action()
        }
    }

    LaunchedEffect(hasAudioPermission) {
        if (!hasAudioPermission &&
            (phase == VoiceMemoPhase.RECORDING || phase == VoiceMemoPhase.RECORDING_PAUSED)
        ) {
            recorder.cancelRecording()
            phase = VoiceMemoPhase.IDLE
            elapsedMillis = 0L
            accumulatedRecordingMs = 0L
            recordingSegmentStartMs = 0L
            amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
        }
    }

    LaunchedEffect(phase) {
        if (phase != VoiceMemoPhase.RECORDING) return@LaunchedEffect
        while (true) {
            val sample = recorder.maxAmplitudeNormalized()
            val activeSegment = if (recordingSegmentStartMs > 0L) {
                (SystemClock.elapsedRealtime() - recordingSegmentStartMs).coerceAtLeast(0L)
            } else {
                0L
            }
            elapsedMillis = (accumulatedRecordingMs + activeSegment).coerceAtLeast(0L)
            amplitudeBars = amplitudeBars.drop(1) + sample
            delay(AMPLITUDE_POLL_MS)
        }
    }

    LaunchedEffect(isPlayingPreview) {
        if (!isPlayingPreview) return@LaunchedEffect
        while (isPlayingPreview && player.isPlaying()) {
            playbackPositionMs = player.currentPositionMs()
            delay(PLAYBACK_POLL_MS)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            player.release()
            recorder.release()
            val pendingPath = lifecycleTracker.pendingRelativePath
            if (pendingPath != null &&
                pendingPath != lifecycleTracker.savedRelativePath &&
                !context.isActivityChangingConfigurations()
            ) {
                deleteVoiceFileSafely(context, pendingPath)
            }
        }
    }

    val clearPreviewState: () -> Unit = {
        savedPreviewPath = null
        savedPreviewSizeBytes = 0L
        savedPreviewDurationMs = 0L
        lifecycleTracker.pendingRelativePath = null
        recordedMemo = null
    }

    val handleDiscard: () -> Unit = {
        haptics.tick()
        player.stop()
        isPlayingPreview = false
        isPreviewPaused = false
        playbackPositionMs = 0
        recordedMemo?.let { memo ->
            deleteVoiceFileSafely(context, memo.relativePath)
        }
        clearPreviewState()
        elapsedMillis = 0L
        accumulatedRecordingMs = 0L
        recordingSegmentStartMs = 0L
        amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
        errorResId = null
        saveCommitted = false
        phase = VoiceMemoPhase.IDLE
    }

    val handleDismiss: () -> Unit = {
        player.stop()
        isPlayingPreview = false
        isPreviewPaused = false
        if (phase == VoiceMemoPhase.RECORDING || phase == VoiceMemoPhase.RECORDING_PAUSED) {
            recorder.cancelRecording()
        }
        val pendingPath = lifecycleTracker.pendingRelativePath
        if (pendingPath != null && pendingPath != lifecycleTracker.savedRelativePath) {
            deleteVoiceFileSafely(context, pendingPath)
            clearPreviewState()
        }
        onDismiss()
    }

    val pausedStatusLabel = if (isRussian) "Пауза" else "Paused"
    val pauseRecordCd = if (isRussian) "Поставить запись на паузу" else "Pause recording"
    val resumeRecordCd = if (isRussian) "Продолжить запись" else "Resume recording"
    val pausePreviewLabel = if (isRussian) "Пауза" else "Pause"
    val resumePreviewLabel = if (isRussian) "Продолжить" else "Resume"
    val stopPreviewCd = if (isRussian) "Остановить воспроизведение" else "Stop playback"
    val playbackProgressCd = if (isRussian) "Прогресс воспроизведения" else "Playback progress"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(top = PharosSpacing.xs, bottom = PharosSpacing.lg),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.notes_voice_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            IconButton(
                onClick = { runGuarded(handleDismiss) },
                modifier = Modifier.size(PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.notes_voice_close_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(
            thickness = HairlineWidth,
            color = PharosTheme.colors.hairline,
        )

        Spacer(modifier = Modifier.height(PharosSpacing.lg))

        if (!hasAudioPermission) {
            MicrophonePermissionCard(
                onRequestAudioPermission = { runGuarded(onRequestAudioPermission) },
                onOpenAppSettings = { runGuarded { openAppSettings(context) } },
            )
        } else {
            val statusText = when {
                phase == VoiceMemoPhase.RECORDING -> stringResource(R.string.notes_voice_status_recording)
                phase == VoiceMemoPhase.RECORDING_PAUSED -> pausedStatusLabel
                phase == VoiceMemoPhase.PREVIEW && isPlayingPreview -> {
                    stringResource(R.string.notes_voice_status_playing)
                }
                phase == VoiceMemoPhase.PREVIEW && isPreviewPaused -> pausedStatusLabel
                phase == VoiceMemoPhase.PREVIEW -> stringResource(R.string.notes_voice_status_preview)
                else -> stringResource(R.string.notes_voice_status_ready)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    if (phase == VoiceMemoPhase.RECORDING || phase == VoiceMemoPhase.RECORDING_PAUSED) {
                        Box(
                            modifier = Modifier
                                .size(StatusDotSize)
                                .clip(CircleShape)
                                .background(
                                    if (phase == VoiceMemoPhase.RECORDING) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                ),
                        )
                        Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (phase == VoiceMemoPhase.RECORDING) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }

                Spacer(modifier = Modifier.height(PharosSpacing.xs))

                val displayedMillis = when {
                    phase == VoiceMemoPhase.PREVIEW && (isPlayingPreview || isPreviewPaused) -> {
                        playbackPositionMs.toLong()
                    }
                    phase == VoiceMemoPhase.PREVIEW -> recordedMemo?.durationMillis ?: elapsedMillis
                    else -> elapsedMillis
                }
                Text(
                    text = formatElapsedTenths(displayedMillis),
                    style = PharosTextStyles.tabularNumberLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                val previewMemo = recordedMemo
                if (phase == VoiceMemoPhase.PREVIEW && previewMemo != null) {
                    Spacer(modifier = Modifier.height(PharosSpacing.xxs))
                    val formattedSize = remember(context, previewMemo.sizeBytes) {
                        Formatter.formatShortFileSize(context, previewMemo.sizeBytes)
                    }
                    val formattedDuration = remember(previewMemo.durationMillis) {
                        formatElapsedTenths(previewMemo.durationMillis)
                    }
                    Text(
                        text = stringResource(
                            R.string.notes_voice_meta_summary,
                            formattedDuration,
                            formattedSize,
                        ),
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.height(PharosSpacing.md))

                val totalPreviewDurationMs = if (phase == VoiceMemoPhase.PREVIEW) {
                    maxOf(
                        recordedMemo?.durationMillis ?: 0L,
                        player.durationMs().toLong(),
                    ).coerceAtLeast(1L)
                } else {
                    1L
                }
                val playbackFraction = if (
                    phase == VoiceMemoPhase.PREVIEW && (isPlayingPreview || isPreviewPaused)
                ) {
                    (playbackPositionMs.toFloat() / totalPreviewDurationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                AmplitudeStrip(
                    bars = amplitudeBars,
                    isRecording = phase == VoiceMemoPhase.RECORDING,
                    playbackFraction = playbackFraction,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (phase == VoiceMemoPhase.PREVIEW && previewMemo != null) {
                    Spacer(modifier = Modifier.height(PharosSpacing.sm))
                    // Read-only progress slider: VoiceMemoPlayer exposes play/pause/stop/position
                    // without seekTo(), so enabled = false avoids pretending to scrub.
                    Slider(
                        value = playbackFraction,
                        onValueChange = {},
                        enabled = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = playbackProgressCd },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatElapsedTenths(
                                if (isPlayingPreview || isPreviewPaused) playbackPositionMs.toLong() else 0L,
                            ),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatElapsedTenths(totalPreviewDurationMs),
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                errorResId?.let { resId ->
                    Spacer(modifier = Modifier.height(PharosSpacing.sm))
                    Text(
                        text = stringResource(resId),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Spacer(modifier = Modifier.height(PharosSpacing.xl))

                when (phase) {
                    VoiceMemoPhase.IDLE -> {
                        PrimaryRecorderButton(
                            isRecording = false,
                            onClick = {
                                runGuarded {
                                    errorResId = null
                                    saveCommitted = false
                                    player.stop()
                                    isPlayingPreview = false
                                    isPreviewPaused = false
                                    val result = recorder.startRecording()
                                    if (result.isSuccess) {
                                        haptics.confirm()
                                        accumulatedRecordingMs = 0L
                                        recordingSegmentStartMs = SystemClock.elapsedRealtime()
                                        elapsedMillis = 0L
                                        amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
                                        phase = VoiceMemoPhase.RECORDING
                                    } else {
                                        haptics.warning()
                                        errorResId = R.string.notes_voice_error_start
                                    }
                                }
                            },
                        )
                        Spacer(modifier = Modifier.height(PharosSpacing.xs))
                        Text(
                            text = stringResource(R.string.notes_voice_tap_to_record),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(PharosSpacing.sm))
                        Text(
                            text = stringResource(R.string.notes_voice_legal_reminder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    VoiceMemoPhase.RECORDING,
                    VoiceMemoPhase.RECORDING_PAUSED -> {
                        val isPaused = phase == VoiceMemoPhase.RECORDING_PAUSED
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.lg),
                        ) {
                            FilledTonalIconButton(
                                onClick = {
                                    runGuarded {
                                        errorResId = null
                                        if (isPaused) {
                                            if (recorder.resumeRecording()) {
                                                haptics.tick()
                                                recordingSegmentStartMs = SystemClock.elapsedRealtime()
                                                phase = VoiceMemoPhase.RECORDING
                                            } else {
                                                haptics.warning()
                                                accumulatedRecordingMs = 0L
                                                recordingSegmentStartMs = 0L
                                                elapsedMillis = 0L
                                                amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
                                                errorResId = R.string.notes_voice_error_start
                                                phase = VoiceMemoPhase.IDLE
                                            }
                                        } else {
                                            if (recorder.pauseRecording()) {
                                                haptics.tick()
                                                val segment = if (recordingSegmentStartMs > 0L) {
                                                    (SystemClock.elapsedRealtime() - recordingSegmentStartMs)
                                                        .coerceAtLeast(0L)
                                                } else {
                                                    0L
                                                }
                                                accumulatedRecordingMs += segment
                                                recordingSegmentStartMs = 0L
                                                elapsedMillis = accumulatedRecordingMs
                                                phase = VoiceMemoPhase.RECORDING_PAUSED
                                            } else {
                                                haptics.warning()
                                                accumulatedRecordingMs = 0L
                                                recordingSegmentStartMs = 0L
                                                elapsedMillis = 0L
                                                amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
                                                errorResId = R.string.notes_voice_error_stop
                                                phase = VoiceMemoPhase.IDLE
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .size(SecondaryControlSize)
                                    .semantics {
                                        contentDescription = if (isPaused) resumeRecordCd else pauseRecordCd
                                    },
                            ) {
                                Icon(
                                    imageVector = if (isPaused) Icons.Rounded.Mic else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(26.dp),
                                )
                            }

                            PrimaryRecorderButton(
                                isRecording = true,
                                onClick = {
                                    runGuarded {
                                        val memo = recorder.stopRecording()
                                        accumulatedRecordingMs = 0L
                                        recordingSegmentStartMs = 0L
                                        if (memo != null) {
                                            haptics.confirm()
                                            recordedMemo = memo
                                            savedPreviewPath = memo.relativePath
                                            savedPreviewSizeBytes = memo.sizeBytes
                                            savedPreviewDurationMs = memo.durationMillis
                                            lifecycleTracker.pendingRelativePath = memo.relativePath
                                            elapsedMillis = memo.durationMillis
                                            playbackPositionMs = 0
                                            isPlayingPreview = false
                                            isPreviewPaused = false
                                            saveCommitted = false
                                            errorResId = null
                                            phase = VoiceMemoPhase.PREVIEW
                                        } else {
                                            haptics.warning()
                                            elapsedMillis = 0L
                                            amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
                                            errorResId = R.string.notes_voice_error_stop
                                            phase = VoiceMemoPhase.IDLE
                                        }
                                    }
                                },
                            )
                        }
                        Spacer(modifier = Modifier.height(PharosSpacing.xs))
                        Text(
                            text = if (isPaused) {
                                if (isRussian) "Пауза — продолжите или остановите" else "Paused — resume or stop"
                            } else {
                                stringResource(R.string.notes_voice_tap_to_stop)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    VoiceMemoPhase.PREVIEW -> {
                        val memo = recordedMemo
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    runGuarded {
                                        if (memo == null) return@runGuarded
                                        errorResId = null
                                        if (isPlayingPreview) {
                                            haptics.tick()
                                            player.pause()
                                            playbackPositionMs = player.currentPositionMs()
                                            isPlayingPreview = false
                                            isPreviewPaused = true
                                        } else {
                                            val file = resolveVoiceFileSafely(context, memo.relativePath)
                                            val started = file != null && player.play(file) {
                                                isPlayingPreview = false
                                                isPreviewPaused = false
                                                playbackPositionMs = 0
                                            }
                                            if (started) {
                                                haptics.tick()
                                                if (!isPreviewPaused) {
                                                    playbackPositionMs = 0
                                                }
                                                isPlayingPreview = true
                                                isPreviewPaused = false
                                            } else {
                                                haptics.warning()
                                                isPlayingPreview = false
                                                isPreviewPaused = false
                                                errorResId = R.string.notes_voice_error_playback
                                            }
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(PharosCornerRadius.control),
                                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = if (isPlayingPreview) {
                                        Icons.Rounded.Pause
                                    } else {
                                        Icons.Rounded.PlayArrow
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                                Text(
                                    text = when {
                                        isPlayingPreview -> pausePreviewLabel
                                        isPreviewPaused -> resumePreviewLabel
                                        else -> stringResource(R.string.notes_voice_preview_play)
                                    },
                                )
                            }

                            if (isPlayingPreview || isPreviewPaused) {
                                FilledTonalIconButton(
                                    onClick = {
                                        runGuarded {
                                            haptics.tick()
                                            player.stop()
                                            isPlayingPreview = false
                                            isPreviewPaused = false
                                            playbackPositionMs = 0
                                        }
                                    },
                                    modifier = Modifier
                                        .size(PharosSpacing.minTouchTarget)
                                        .semantics { contentDescription = stopPreviewCd },
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(PharosSpacing.md))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        ) {
                            OutlinedButton(
                                onClick = { runGuarded(handleDiscard) },
                                enabled = !saveCommitted,
                                shape = RoundedCornerShape(PharosCornerRadius.control),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                                Text(text = stringResource(R.string.notes_voice_discard))
                            }

                            Button(
                                onClick = {
                                    runGuarded {
                                        if (saveCommitted) return@runGuarded
                                        val memoToSave = recordedMemo ?: return@runGuarded
                                        saveCommitted = true
                                        haptics.confirm()
                                        player.stop()
                                        isPlayingPreview = false
                                        isPreviewPaused = false
                                        lifecycleTracker.savedRelativePath = memoToSave.relativePath
                                        onSaveMemo(
                                            memoToSave.relativePath,
                                            memoToSave.sizeBytes,
                                            memoToSave.durationMillis,
                                        )
                                    }
                                },
                                enabled = !saveCommitted,
                                shape = RoundedCornerShape(PharosCornerRadius.control),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = PharosSpacing.minTouchTarget),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                                Text(text = stringResource(R.string.notes_voice_save))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MicrophonePermissionCard(
    onRequestAudioPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = PharosTheme.colors.surfaceSubtle,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.lg),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(PharosCornerRadius.control))
                        .background(PharosTheme.colors.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MicOff,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.notes_voice_permission_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            Text(
                text = stringResource(R.string.notes_voice_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(PharosSpacing.md))

            Button(
                onClick = onRequestAudioPermission,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(text = stringResource(R.string.notes_voice_permission_grant))
            }

            Spacer(modifier = Modifier.height(PharosSpacing.xs))

            OutlinedButton(
                onClick = onOpenAppSettings,
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(PharosSpacing.xs))
                Text(text = stringResource(R.string.notes_voice_open_settings))
            }

            Spacer(modifier = Modifier.height(PharosSpacing.sm))

            Text(
                text = stringResource(R.string.notes_voice_legal_reminder),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AmplitudeStrip(
    bars: List<Float>,
    isRecording: Boolean,
    playbackFraction: Float,
    modifier: Modifier = Modifier,
) {
    val waveformCd = stringResource(R.string.notes_voice_waveform_cd)
    val activeColor = MaterialTheme.colorScheme.primary
    val idleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
    val containerColor = PharosTheme.colors.surfaceSubtle
    val borderColor = PharosTheme.colors.hairline

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = containerColor,
        border = BorderStroke(HairlineWidth, borderColor),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(WaveformHeight)
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs)
                .semantics { contentDescription = waveformCd },
        ) {
            val count = AMPLITUDE_BAR_COUNT
            if (count <= 0 || size.width <= 0f || size.height <= 0f) return@Canvas

            val totalSlotWidth = size.width / count.toFloat()
            val barWidth = (totalSlotWidth * 0.56f).coerceAtLeast(2f)
            val centerY = size.height / 2f
            val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
            val playedIndexLimit = (playbackFraction * count).toInt()

            for (index in 0 until count) {
                val sample = bars.getOrElse(index) { 0f }.coerceIn(0f, 1f)
                val normalizedHeight = maxOf(MIN_BAR_FRACTION, sample)
                val barHeight = size.height * normalizedHeight
                val left = index * totalSlotWidth + (totalSlotWidth - barWidth) / 2f
                val top = centerY - barHeight / 2f
                val color: Color = when {
                    isRecording && sample > 0f -> activeColor
                    playbackFraction > 0f && index <= playedIndexLimit -> activeColor
                    else -> idleColor
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x = left, y = top),
                    size = Size(width = barWidth, height = barHeight),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun PrimaryRecorderButton(
    isRecording: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (isRecording) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    val contentColor = if (isRecording) {
        MaterialTheme.colorScheme.onError
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val labelCd = stringResource(
        if (isRecording) R.string.notes_voice_stop_cd else R.string.notes_voice_record_cd,
    )

    Button(
        onClick = onClick,
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            contentColor = contentColor,
        ),
        modifier = modifier
            .size(PrimaryControlSize)
            .semantics { contentDescription = labelCd },
    ) {
        Icon(
            imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
            contentDescription = null,
            modifier = Modifier.size(30.dp),
        )
    }
}

private fun formatElapsedTenths(durationMillis: Long): String {
    val clamped = durationMillis.coerceAtLeast(0L)
    val totalTenths = clamped / 100L
    val tenths = totalTenths % 10L
    val totalSeconds = totalTenths / 10L
    val seconds = totalSeconds % 60L
    val minutes = totalSeconds / 60L
    return String.format(Locale.ROOT, "%02d:%02d.%d", minutes, seconds, tenths)
}

private fun resolveVoiceFileSafely(context: Context, relativePath: String): File? {
    val trimmed = relativePath.trim()
    if (!trimmed.startsWith(VOICE_DIR_PREFIX)) return null
    val helperRelative = trimmed.removePrefix(ATTACHMENTS_PREFIX)
    return NoteAttachmentHelper.resolveContainedFile(context, helperRelative)
}

private fun deleteVoiceFileSafely(context: Context, relativePath: String) {
    val file = resolveVoiceFileSafely(context, relativePath) ?: return
    runCatching {
        if (file.exists()) {
            file.delete()
        }
    }
}

private fun openAppSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // Ignored when no settings handler is available on the device.
    } catch (_: SecurityException) {
        // Ignored if restricted by device policy.
    }
}

private fun Context.isActivityChangingConfigurations(): Boolean {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) {
            return current.isChangingConfigurations
        }
        current = current.baseContext
    }
    return false
}
