package team.pharos.notes.ui

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.security.PharosPrivacyShield
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.notes.R
import team.pharos.notes.core.NoteAttachment
import team.pharos.notes.media.DEFAULT_WAVEFORM_BAR_COUNT
import team.pharos.notes.media.MIN_WAVEFORM_BAR
import team.pharos.notes.media.VoiceMemoPlayer
import team.pharos.notes.media.VoiceWaveformExtractor

private val HairlineWidth = 0.5.dp
private val ActiveBorderWidth = 1.dp
private val PlayButtonSize = 48.dp
private val ScrubberHeight = 48.dp
private val WaveformDrawVerticalPadding = 8.dp
private val WaveformDrawHorizontalPadding = 2.dp
private val PlayheadWidth = 2.dp
private val PlayheadDragWidth = 3.dp
private val PlayheadThumbRadius = 3.5.dp
private val SpeedChipMinWidth = 48.dp
private val SpeedPillVisualMinWidth = 44.dp
private val SpeedPillVisualMinHeight = 30.dp
private val SpeedPillActiveBorderWidth = 1.dp
private val DeleteTouchSize = 48.dp
private val WarningIconSize = 24.dp
private const val BAR_WIDTH_FRACTION = 0.58f
private const val MIN_BAR_WIDTH_PX = 2f
private const val PLAYHEAD_ALPHA = 0.92f
private const val UNPLAYED_BAR_ALPHA = 0.72f
private const val ACTIVE_CARD_ALPHA = 0.38f
private const val SPEED_STEP_EPSILON = 0.05f

internal fun nextVoicePlaybackSpeed(current: Float): Float {
    val speeds = VoiceMemoPlayer.SUPPORTED_PLAYBACK_SPEEDS
    val currentIndex = speeds.indexOfFirst { kotlin.math.abs(it - current) < SPEED_STEP_EPSILON }
    return if (currentIndex < 0) {
        VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED
    } else {
        speeds[(currentIndex + 1) % speeds.size]
    }
}

@Composable
internal fun voiceSpeedLabel(speed: Float): String = when {
    kotlin.math.abs(speed - 1.5f) < SPEED_STEP_EPSILON -> stringResource(R.string.notes_voice_speed_1_5x)
    kotlin.math.abs(speed - 2.0f) < SPEED_STEP_EPSILON -> stringResource(R.string.notes_voice_speed_2x)
    else -> stringResource(R.string.notes_voice_speed_1x)
}

@Composable
fun InteractiveWaveformScrubber(
    bars: List<Float>,
    progressFraction: Float,
    durationMs: Long,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showPlayhead: Boolean = true,
    onScrubStart: () -> Unit = {},
    onScrubEnd: () -> Unit = {},
    onScrubPreviewFraction: (Float?) -> Unit = {},
) {
    val haptics = rememberPharosHaptics()
    val scrubberCd = stringResource(R.string.notes_voice_scrubber_cd)
    val playedColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = UNPLAYED_BAR_ALPHA)
    val playheadColor = MaterialTheme.colorScheme.primary.copy(alpha = PLAYHEAD_ALPHA)

    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val clampedExternal = progressFraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val displayFraction = dragFraction ?: clampedExternal

    val safeBars = remember(bars) {
        normalizeDisplayBars(bars, DEFAULT_WAVEFORM_BAR_COUNT)
    }

    val currentOnSeek by rememberUpdatedState(onSeekFraction)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubEnd by rememberUpdatedState(onScrubEnd)
    val currentOnScrubPreview by rememberUpdatedState(onScrubPreviewFraction)

    LaunchedEffect(enabled) {
        if (!enabled && dragFraction != null) {
            dragFraction = null
            currentOnScrubPreview(null)
            currentOnScrubEnd()
        }
    }

    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val currentDisplayPosMs = VoiceWaveformExtractor.positionMsForFraction(displayFraction, safeDurationMs)
    val stateDesc = stringResource(
        R.string.notes_voice_scrubber_state,
        VoiceWaveformExtractor.formatDurationMmSs(currentDisplayPosMs.toLong()),
        VoiceWaveformExtractor.formatDurationMmSs(safeDurationMs),
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = PharosSpacing.minTouchTarget)
            .height(ScrubberHeight)
            .clip(RoundedCornerShape(PharosCornerRadius.chip))
            .semantics {
                contentDescription = scrubberCd
                stateDescription = stateDesc
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = displayFraction,
                    range = 0f..1f,
                )
                if (enabled) {
                    setProgress { targetValue ->
                        val clamped = targetValue.coerceIn(0f, 1f)
                        currentOnSeek(clamped)
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val insetPx = WaveformDrawHorizontalPadding.toPx()
                detectTapGestures { offset ->
                    val usableWidth = (size.width.toFloat() - insetPx * 2f).coerceAtLeast(0f)
                    if (usableWidth > 0f) {
                        val fraction = ((offset.x - insetPx) / usableWidth).coerceIn(0f, 1f)
                        haptics.tick()
                        currentOnSeek(fraction)
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val insetPx = WaveformDrawHorizontalPadding.toPx()
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        val usableWidth = (size.width.toFloat() - insetPx * 2f).coerceAtLeast(0f)
                        if (usableWidth > 0f) {
                            val fraction = ((offset.x - insetPx) / usableWidth).coerceIn(0f, 1f)
                            dragFraction = fraction
                            currentOnScrubPreview(fraction)
                            haptics.tick()
                            currentOnScrubStart()
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val usableWidth = (size.width.toFloat() - insetPx * 2f).coerceAtLeast(0f)
                        if (usableWidth > 0f) {
                            val fraction = ((change.position.x - insetPx) / usableWidth).coerceIn(0f, 1f)
                            dragFraction = fraction
                            currentOnScrubPreview(fraction)
                        }
                    },
                    onDragEnd = {
                        val finalFraction = dragFraction
                        dragFraction = null
                        currentOnScrubPreview(null)
                        if (finalFraction != null) {
                            haptics.tick()
                            currentOnSeek(finalFraction)
                        }
                        currentOnScrubEnd()
                    },
                    onDragCancel = {
                        dragFraction = null
                        currentOnScrubPreview(null)
                        currentOnScrubEnd()
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(ScrubberHeight - WaveformDrawVerticalPadding * 2)
                .padding(horizontal = WaveformDrawHorizontalPadding),
        ) {
            val count = safeBars.size
            if (count <= 0 || size.width <= 0f || size.height <= 0f) return@Canvas

            val slotWidth = size.width / count.toFloat()
            val barWidth = (slotWidth * BAR_WIDTH_FRACTION).coerceAtLeast(MIN_BAR_WIDTH_PX)
            val cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            val centerY = size.height / 2f
            val playheadX = (displayFraction * size.width).coerceIn(0f, size.width)
            val isDragging = dragFraction != null

            for (index in 0 until count) {
                val sample = safeBars[index]
                val barHeight = (size.height * sample).coerceAtLeast(barWidth)
                val left = index * slotWidth + (slotWidth - barWidth) / 2f
                val barCenterX = left + barWidth / 2f
                val top = centerY - barHeight / 2f
                val isPlayed = displayFraction > 0f && barCenterX <= playheadX

                drawRoundRect(
                    color = if (isPlayed) playedColor else unplayedColor,
                    topLeft = Offset(x = left, y = top),
                    size = Size(width = barWidth, height = barHeight),
                    cornerRadius = cornerRadius,
                )
            }

            if (isDragging || (showPlayhead && displayFraction > 0f)) {
                val markerWidthPx = if (isDragging) PlayheadDragWidth.toPx() else PlayheadWidth.toPx()
                val markerLeft = (playheadX - markerWidthPx / 2f)
                    .coerceIn(0f, (size.width - markerWidthPx).coerceAtLeast(0f))
                drawRoundRect(
                    color = playheadColor,
                    topLeft = Offset(x = markerLeft, y = 0f),
                    size = Size(width = markerWidthPx, height = size.height),
                    cornerRadius = CornerRadius(markerWidthPx / 2f, markerWidthPx / 2f),
                )
                if (isDragging) {
                    val thumbRadiusPx = PlayheadThumbRadius.toPx()
                    val thumbCenterX = playheadX.coerceIn(
                        thumbRadiusPx,
                        (size.width - thumbRadiusPx).coerceAtLeast(thumbRadiusPx),
                    )
                    drawCircle(
                        color = playedColor,
                        radius = thumbRadiusPx,
                        center = Offset(x = thumbCenterX, y = centerY),
                    )
                }
            }
        }
    }
}

@Composable
fun VoiceMemoPlayerCard(
    attachment: NoteAttachment,
    waveformBars: List<Float>,
    isActive: Boolean,
    isPlaying: Boolean,
    positionMs: Int,
    durationMs: Long,
    playbackSpeed: Float,
    onPlayPause: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onCycleSpeed: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }

    val safeDurationMs = durationMs.coerceAtLeast(attachment.durationMillis ?: 0L).coerceAtLeast(0L)
    val safePositionMs = if (isActive) positionMs.coerceIn(0, safeDurationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()) else 0
    var scrubbingFraction by remember(attachment.id, attachment.relativePath) { mutableStateOf<Float?>(null) }
    val displayedPositionMs = scrubbingFraction?.let { fraction ->
        VoiceWaveformExtractor.positionMsForFraction(fraction, safeDurationMs)
    } ?: safePositionMs
    val progressFraction = if (isActive && safeDurationMs > 0L) {
        VoiceWaveformExtractor.fractionForPositionMs(safePositionMs, safeDurationMs)
    } else {
        0f
    }

    val sizeLabel = remember(context, attachment.sizeBytes) {
        Formatter.formatShortFileSize(context, attachment.sizeBytes.coerceAtLeast(0L))
    }
    val dateLabel = remember(attachment.createdAtMillis, locale) {
        if (attachment.createdAtMillis > 0L) {
            runCatching {
                val zone = ZoneId.systemDefault()
                val date = Instant.ofEpochMilli(attachment.createdAtMillis).atZone(zone).toLocalDate()
                val pattern = if (date.year == LocalDate.now(zone).year) "d MMM" else "d MMM yyyy"
                DateTimeFormatter.ofPattern(pattern, locale).format(date)
            }.getOrNull()
        } else {
            null
        }
    }
    val metaLabel = remember(dateLabel, sizeLabel) {
        if (!dateLabel.isNullOrBlank()) "$dateLabel · $sizeLabel" else sizeLabel
    }

    val speedText = voiceSpeedLabel(playbackSpeed)
    val playPauseCd = stringResource(
        if (isPlaying) R.string.notes_voice_pause_cd else R.string.notes_voice_play_cd,
    )
    val speedCd = stringResource(R.string.notes_voice_speed_cd, speedText)
    val deleteCd = stringResource(R.string.notes_voice_delete_cd)

    val cardColor = if (isActive) {
        PharosTheme.colors.accentSoft.copy(alpha = ACTIVE_CARD_ALPHA)
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    val borderStroke = if (isActive) {
        BorderStroke(ActiveBorderWidth, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    } else {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = cardColor,
        border = borderStroke,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PharosSpacing.sm,
                    end = PharosSpacing.xxs,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.xs,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledIconButton(
                onClick = onPlayPause,
                enabled = enabled,
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .size(PlayButtonSize)
                    .semantics { contentDescription = playPauseCd },
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                )
            }

            Spacer(modifier = Modifier.width(PharosSpacing.sm))

            Column(
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.notes_voice_card_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = metaLabel,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )
                }

                InteractiveWaveformScrubber(
                    bars = waveformBars,
                    progressFraction = progressFraction,
                    durationMs = safeDurationMs,
                    onSeekFraction = onSeekFraction,
                    enabled = enabled,
                    showPlayhead = isActive,
                    onScrubPreviewFraction = { scrubbingFraction = it },
                    modifier = Modifier.padding(end = PharosSpacing.xs),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val elapsedText = VoiceWaveformExtractor.formatDurationMmSs(displayedPositionMs.toLong())
                    val totalText = VoiceWaveformExtractor.formatDurationMmSs(safeDurationMs)
                    Text(
                        text = "$elapsedText / $totalText",
                        style = PharosTextStyles.tabularNumberCaption,
                        color = if (isActive || scrubbingFraction != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    VoiceSpeedChip(
                        speed = playbackSpeed,
                        contentDesc = speedCd,
                        enabled = enabled,
                        onClick = onCycleSpeed,
                    )

                    IconButton(
                        onClick = onRequestDelete,
                        enabled = enabled,
                        modifier = Modifier
                            .size(DeleteTouchSize)
                            .semantics { contentDescription = deleteCd },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VoiceSpeedChip(
    speed: Float,
    contentDesc: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val label = voiceSpeedLabel(speed)
    val isBoosted = kotlin.math.abs(speed - VoiceMemoPlayer.DEFAULT_PLAYBACK_SPEED) >= SPEED_STEP_EPSILON
    val pillShape = RoundedCornerShape(PharosCornerRadius.pill)
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        isBoosted -> PharosTheme.colors.accentInk
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = SpeedChipMinWidth, minHeight = PharosSpacing.minTouchTarget)
            .clip(pillShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = contentDesc },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = pillShape,
            color = if (isBoosted && enabled) {
                PharosTheme.colors.accentSoft
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = BorderStroke(
                width = if (isBoosted && enabled) SpeedPillActiveBorderWidth else HairlineWidth,
                color = if (isBoosted && enabled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    PharosTheme.colors.hairline
                },
            ),
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = SpeedPillVisualMinWidth, minHeight = SpeedPillVisualMinHeight)
                    .padding(horizontal = PharosSpacing.xs, vertical = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = PharosTextStyles.tabularNumberCaption.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun VoiceRecordingLegalDisclaimerDialog(
    onAcknowledge: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            PharosPrivacyShield(enabled = true)
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = PharosTheme.colors.warning,
                modifier = Modifier.size(WarningIconSize),
            )
        },
        title = {
            Text(
                text = stringResource(R.string.notes_voice_legal_dialog_title),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_body_laws),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_body_local),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_body_risk),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAcknowledge,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_confirm),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_cancel),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

@Composable
internal fun VoiceRecordingLegalNoticeDialog(
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = PharosTheme.colors.warning,
                modifier = Modifier.size(WarningIconSize),
            )
        },
        title = {
            Text(
                text = stringResource(R.string.notes_voice_settings_title),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
            ) {
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_body_laws),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_body_local),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.notes_voice_legal_dialog_body_risk),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
            ) {
                Text(
                    text = stringResource(R.string.notes_action_close),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

private fun normalizeDisplayBars(
    rawBars: List<Float>,
    targetCount: Int,
): List<Float> {
    if (targetCount <= 0) return emptyList()
    if (rawBars.isEmpty()) return List(targetCount) { MIN_WAVEFORM_BAR }
    if (rawBars.size == targetCount) {
        return rawBars.map { value ->
            if (value.isFinite()) value.coerceIn(MIN_WAVEFORM_BAR, 1f) else MIN_WAVEFORM_BAR
        }
    }
    val floats = FloatArray(rawBars.size) { index ->
        val value = rawBars[index]
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
    }
    return VoiceWaveformExtractor.downsamplePeaks(floats, targetCount)
}
