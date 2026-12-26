package team.pharos.notes.ui

import android.content.Context
import android.os.SystemClock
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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import team.pharos.notes.media.RecordedVoiceMemo
import team.pharos.notes.media.VoiceMemoPlayer

private const val AMPLITUDE_BAR_COUNT = 32
private const val AMPLITUDE_POLL_MS = 50L
private const val PLAYBACK_POLL_MS = 60L
private const val MIN_BAR_FRACTION = 0.08f
private const val VOICE_DIR_PREFIX = "attachments/voice/"
private val WaveformHeight = 64.dp
private val PrimaryControlSize = 72.dp
private val StatusDotSize = 8.dp
private val HairlineWidth = 0.5.dp

private enum class VoiceMemoPhase {
    IDLE,
    RECORDING,
    PREVIEW,
}

private class VoiceMemoLifecycleTracker {
    var pendingRelativePath: String? = null
    var savedRelativePath: String? = null
}

/**
 * Modal sheet body for recording, previewing, discarding, and saving a local voice memo.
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
    val recorder = remember(context) { InlineVoiceMemoRecorder(context) }
    val player = remember { VoiceMemoPlayer() }
    val lifecycleTracker = remember { VoiceMemoLifecycleTracker() }

    var phase by remember { mutableStateOf(VoiceMemoPhase.IDLE) }
    var elapsedMillis by remember { mutableLongStateOf(0L) }
    var recordingStartElapsedMs by remember { mutableLongStateOf(0L) }
    var amplitudeBars by remember { mutableStateOf(List(AMPLITUDE_BAR_COUNT) { 0f }) }
    var recordedMemo by remember { mutableStateOf<RecordedVoiceMemo?>(null) }
    var isPlayingPreview by remember { mutableStateOf(false) }
    var playbackPositionMs by remember { mutableIntStateOf(0) }
    var errorResId by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(hasAudioPermission) {
        if (!hasAudioPermission && phase == VoiceMemoPhase.RECORDING) {
            recorder.cancelRecording()
            phase = VoiceMemoPhase.IDLE
            elapsedMillis = 0L
            amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
        }
    }

    LaunchedEffect(phase) {
        if (phase != VoiceMemoPhase.RECORDING) return@LaunchedEffect
        while (true) {
            val sample = recorder.maxAmplitudeNormalized()
            elapsedMillis = (SystemClock.elapsedRealtime() - recordingStartElapsedMs).coerceAtLeast(0L)
            amplitudeBars = amplitudeBars.drop(1) + sample
            delay(AMPLITUDE_POLL_MS)
        }
    }

    LaunchedEffect(isPlayingPreview) {
        if (!isPlayingPreview) return@LaunchedEffect
        while (player.isPlaying()) {
            playbackPositionMs = player.currentPositionMs()
            delay(PLAYBACK_POLL_MS)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            player.release()
            recorder.release()
            val pendingPath = lifecycleTracker.pendingRelativePath
            if (pendingPath != null && pendingPath != lifecycleTracker.savedRelativePath) {
                deleteVoiceFileSafely(context, pendingPath)
            }
        }
    }

    val handleDiscard: () -> Unit = {
        haptics.tick()
        player.stop()
        isPlayingPreview = false
        playbackPositionMs = 0
        recordedMemo?.let { memo ->
            deleteVoiceFileSafely(context, memo.relativePath)
        }
        lifecycleTracker.pendingRelativePath = null
        recordedMemo = null
        elapsedMillis = 0L
        amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
        errorResId = null
        phase = VoiceMemoPhase.IDLE
    }

    val handleDismiss: () -> Unit = {
        player.stop()
        isPlayingPreview = false
        if (phase == VoiceMemoPhase.RECORDING) {
            recorder.cancelRecording()
        }
        val pendingPath = lifecycleTracker.pendingRelativePath
        if (pendingPath != null && pendingPath != lifecycleTracker.savedRelativePath) {
            deleteVoiceFileSafely(context, pendingPath)
            lifecycleTracker.pendingRelativePath = null
        }
        onDismiss()
    }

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
                onClick = handleDismiss,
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
                onRequestAudioPermission = onRequestAudioPermission,
            )
        } else {
            val statusText = when {
                phase == VoiceMemoPhase.RECORDING -> stringResource(R.string.notes_voice_status_recording)
                phase == VoiceMemoPhase.PREVIEW && isPlayingPreview -> stringResource(R.string.notes_voice_status_playing)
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
                    if (phase == VoiceMemoPhase.RECORDING) {
                        Box(
                            modifier = Modifier
                                .size(StatusDotSize)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error),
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
                    phase == VoiceMemoPhase.PREVIEW && isPlayingPreview -> playbackPositionMs.toLong()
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

                val playbackFraction = if (phase == VoiceMemoPhase.PREVIEW && isPlayingPreview) {
                    val total = (recordedMemo?.durationMillis ?: 0L).coerceAtLeast(1L)
                    (playbackPositionMs.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                AmplitudeStrip(
                    bars = amplitudeBars,
                    isRecording = phase == VoiceMemoPhase.RECORDING,
                    playbackFraction = playbackFraction,
                    modifier = Modifier.fillMaxWidth(),
                )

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
                                errorResId = null
                                player.stop()
                                isPlayingPreview = false
                                val result = recorder.startRecording()
                                if (result.isSuccess) {
                                    haptics.confirm()
                                    recordingStartElapsedMs = SystemClock.elapsedRealtime()
                                    elapsedMillis = 0L
                                    amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
                                    phase = VoiceMemoPhase.RECORDING
                                } else {
                                    haptics.warning()
                                    errorResId = R.string.notes_voice_error_start
                                }
                            },
                        )
                        Spacer(modifier = Modifier.height(PharosSpacing.xs))
                        Text(
                            text = stringResource(R.string.notes_voice_tap_to_record),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    VoiceMemoPhase.RECORDING -> {
                        PrimaryRecorderButton(
                            isRecording = true,
                            onClick = {
                                val memo = recorder.stopRecording()
                                if (memo != null) {
                                    haptics.confirm()
                                    recordedMemo = memo
                                    lifecycleTracker.pendingRelativePath = memo.relativePath
                                    elapsedMillis = memo.durationMillis
                                    playbackPositionMs = 0
                                    errorResId = null
                                    phase = VoiceMemoPhase.PREVIEW
                                } else {
                                    haptics.warning()
                                    elapsedMillis = 0L
                                    amplitudeBars = List(AMPLITUDE_BAR_COUNT) { 0f }
                                    errorResId = R.string.notes_voice_error_stop
                                    phase = VoiceMemoPhase.IDLE
                                }
                            },
                        )
                        Spacer(modifier = Modifier.height(PharosSpacing.xs))
                        Text(
                            text = stringResource(R.string.notes_voice_tap_to_stop),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    VoiceMemoPhase.PREVIEW -> {
                        val memo = recordedMemo
                        FilledTonalButton(
                            onClick = {
                                if (memo == null) return@FilledTonalButton
                                errorResId = null
                                if (isPlayingPreview) {
                                    haptics.tick()
                                    player.stop()
                                    isPlayingPreview = false
                                    playbackPositionMs = 0
                                } else {
                                    val file = resolveVoiceFileSafely(context, memo.relativePath)
                                    val started = file != null && player.play(file) {
                                        isPlayingPreview = false
                                        playbackPositionMs = 0
                                    }
                                    if (started) {
                                        haptics.tick()
                                        playbackPositionMs = 0
                                        isPlayingPreview = true
                                    } else {
                                        haptics.warning()
                                        errorResId = R.string.notes_voice_error_playback
                                    }
                                }
                            },
                            shape = RoundedCornerShape(PharosCornerRadius.control),
                            modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                        ) {
                            Icon(
                                imageVector = if (isPlayingPreview) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xs))
                            Text(
                                text = stringResource(
                                    if (isPlayingPreview) {
                                        R.string.notes_voice_preview_stop
                                    } else {
                                        R.string.notes_voice_preview_play
                                    },
                                ),
                            )
                        }

                        Spacer(modifier = Modifier.height(PharosSpacing.md))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                        ) {
                            OutlinedButton(
                                onClick = handleDiscard,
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
                                    val memoToSave = recordedMemo ?: return@Button
                                    haptics.confirm()
                                    player.stop()
                                    isPlayingPreview = false
                                    lifecycleTracker.savedRelativePath = memoToSave.relativePath
                                    onSaveMemo(
                                        memoToSave.relativePath,
                                        memoToSave.sizeBytes,
                                        memoToSave.durationMillis,
                                    )
                                },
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
    if (!relativePath.startsWith(VOICE_DIR_PREFIX)) return null
    return runCatching {
        val voiceRoot = File(context.filesDir, "attachments/voice").canonicalFile
        val target = File(context.filesDir, relativePath).canonicalFile
        if (target.path.startsWith(voiceRoot.path + File.separator)) target else null
    }.getOrNull()
}

private fun deleteVoiceFileSafely(context: Context, relativePath: String) {
    val file = resolveVoiceFileSafely(context, relativePath) ?: return
    runCatching {
        if (file.exists()) {
            file.delete()
        }
    }
}
