package team.pharos.dialer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.common.PhoneNormalizer
import team.pharos.design.components.PharosAvatar
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.telecom.ActiveCallUi
import team.pharos.dialer.telecom.AudioRoute
import team.pharos.dialer.telecom.CallStateReducer
import team.pharos.dialer.telecom.CallStatus
import team.pharos.dialer.telecom.CallUiState

private const val TIMER_TICK_MS = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val DISABLED_ALPHA = 0.42f

private val HeroAvatarSize = 88.dp
private val ControlCircleSize = 64.dp
private val PrimaryActionCircleSize = 72.dp
private val ControlIconSize = 26.dp
private val PrimaryActionIconSize = 30.dp
private val ControlSlotMinWidth = 88.dp
private val RecordingDotSize = 8.dp
private val RecordingMeterWidth = 52.dp
private val RecordingMeterHeight = 6.dp

private val AnswerEmeraldColor = Color(0xFF0B7550)
private val HangupDangerColor = Color(0xFFC62828)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InCallScreen(
    state: CallUiState,
    isRecording: Boolean = false,
    recordingElapsedSeconds: Long = 0L,
    recordingLevel: Float = 0f,
    onAnswer: (String) -> Unit,
    onReject: (String) -> Unit,
    onDisconnect: (String) -> Unit,
    onToggleMute: () -> Unit,
    onToggleHold: (String, Boolean) -> Unit,
    onSelectAudioRoute: (AudioRoute) -> Unit,
    onPlayDtmf: (String, Char) -> Unit,
    onSwapCalls: () -> Unit,
    onMergeConference: () -> Unit,
    onToggleRecording: () -> Unit,
    modifier: Modifier = Modifier,
    recordingErrorMessage: String? = null,
    onDismissRecordingError: () -> Unit = {},
    onAnswerWaiting: (String) -> Unit = onAnswer,
    onDeclineWaiting: (String) -> Unit = onReject
) {
    val haptics = rememberPharosHaptics()
    val primaryCall = state.primaryCall
    val waitingCall = state.waitingCall
    val nonWaitingCalls = remember(state.calls, waitingCall?.callId) {
        if (waitingCall == null) {
            state.calls
        } else {
            state.calls.filterNot { it.callId == waitingCall.callId }
        }
    }
    var showDtmfSheet by remember { mutableStateOf(false) }
    var showAudioRouteSheet by remember { mutableStateOf(false) }
    var dismissedErrorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(recordingErrorMessage) {
        dismissedErrorMessage = null
    }
    val visibleRecordingError = recordingErrorMessage?.takeIf { message ->
        message.isNotBlank() && message != dismissedErrorMessage
    }

    LaunchedEffect(primaryCall?.callId, primaryCall?.status) {
        val status = primaryCall?.status
        if (primaryCall == null || status == CallStatus.DISCONNECTED || status == CallStatus.RINGING) {
            showDtmfSheet = false
            showAudioRouteSheet = false
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        if (primaryCall == null) {
            EmptyCallState()
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = PharosSpacing.xl)
                    .padding(top = PharosSpacing.md, bottom = PharosSpacing.xxl),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (waitingCall != null) {
                    InCallWaitingCallBanner(
                        waitingCall = waitingCall,
                        onAnswer = onAnswerWaiting,
                        onDecline = onDeclineWaiting
                    )
                    Spacer(modifier = Modifier.height(PharosSpacing.md))
                }

                if (nonWaitingCalls.size >= 2) {
                    InCallConferenceBar(
                        calls = nonWaitingCalls,
                        onSwap = onSwapCalls,
                        onMerge = onMergeConference
                    )
                    Spacer(modifier = Modifier.height(PharosSpacing.md))
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    CallerHeroSection(
                        call = primaryCall,
                        isRecording = isRecording,
                        recordingElapsedSeconds = recordingElapsedSeconds,
                        recordingLevel = recordingLevel
                    )
                }

                AnimatedVisibility(
                    visible = visibleRecordingError != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    visibleRecordingError?.let { message ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            RecordingErrorBanner(
                                message = message,
                                onDismiss = {
                                    dismissedErrorMessage = message
                                    onDismissRecordingError()
                                }
                            )
                            Spacer(modifier = Modifier.height(PharosSpacing.md))
                        }
                    }
                }

                if (primaryCall.status == CallStatus.RINGING) {
                    IncomingCallActions(
                        onDecline = {
                            haptics.warning()
                            onReject(primaryCall.callId)
                        },
                        onAnswer = {
                            haptics.confirm()
                            onAnswer(primaryCall.callId)
                        }
                    )
                } else {
                    ActiveCallControls(
                        state = state,
                        primaryCall = primaryCall,
                        isRecording = isRecording,
                        onToggleMute = {
                            haptics.tick()
                            onToggleMute()
                        },
                        onOpenKeypad = {
                            haptics.tick()
                            showDtmfSheet = true
                        },
                        onOpenAudioRoute = {
                            haptics.tick()
                            showAudioRouteSheet = true
                        },
                        onToggleHold = {
                            haptics.tick()
                            onToggleHold(
                                primaryCall.callId,
                                primaryCall.status != CallStatus.HOLDING
                            )
                        },
                        onSwapCalls = {
                            haptics.tick()
                            onSwapCalls()
                        },
                        onMergeConference = {
                            haptics.confirm()
                            onMergeConference()
                        },
                        onToggleRecording = {
                            haptics.confirm()
                            dismissedErrorMessage = null
                            onToggleRecording()
                        },
                        onHangup = {
                            haptics.warning()
                            onDisconnect(primaryCall.callId)
                        }
                    )
                }
            }
        }
    }

    if (showDtmfSheet && primaryCall != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showDtmfSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(
                topStart = PharosCornerRadius.sheet,
                topEnd = PharosCornerRadius.sheet
            )
        ) {
            InCallDtmfSheetContent(
                onDigitPress = { digit -> onPlayDtmf(primaryCall.callId, digit) },
                onDismiss = { showDtmfSheet = false }
            )
        }
    }

    if (showAudioRouteSheet && primaryCall != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAudioRouteSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(
                topStart = PharosCornerRadius.sheet,
                topEnd = PharosCornerRadius.sheet
            )
        ) {
            InCallAudioRouteSheetContent(
                current = state.audioRoute,
                available = state.availableRoutes,
                onSelect = onSelectAudioRoute,
                onDismiss = { showAudioRouteSheet = false }
            )
        }
    }
}

@Composable
private fun EmptyCallState() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = stringResource(R.string.incall_status_ended),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CallerHeroSection(
    call: ActiveCallUi,
    isRecording: Boolean,
    recordingElapsedSeconds: Long,
    recordingLevel: Float
) {
    val unknownCaller = stringResource(R.string.recents_unknown)
    val conferenceLabel = stringResource(R.string.incall_status_conference)
    val formattedNumber = remember(call.number) {
        if (call.number.isBlank()) "" else PhoneNormalizer.format(call.number)
    }
    val headline = when {
        call.isConference && call.displayName.isBlank() -> conferenceLabel
        call.displayName.isNotBlank() -> call.displayName
        formattedNumber.isNotBlank() -> formattedNumber
        else -> unknownCaller
    }
    val showNumberSubtitle = formattedNumber.isNotBlank() && headline != formattedNumber
    val elapsedSeconds = rememberCallElapsedSeconds(
        connectedAtMillis = call.connectedAtMillis,
        isActive = call.status == CallStatus.ACTIVE
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedVisibility(
            visible = isRecording,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RecordingIndicatorPill(
                    elapsedSeconds = recordingElapsedSeconds,
                    level = recordingLevel
                )
                Spacer(modifier = Modifier.height(PharosSpacing.lg))
            }
        }

        PharosAvatar(
            name = headline,
            size = HeroAvatarSize
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xl))

        Text(
            text = headline,
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )

        if (showNumberSubtitle) {
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            Text(
                text = formattedNumber,
                style = PharosTextStyles.tabularNumberBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!call.simLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(PharosSpacing.sm))
            SimBadge(label = call.simLabel)
        }

        Spacer(modifier = Modifier.height(PharosSpacing.md))

        val statusText = when (call.status) {
            CallStatus.ACTIVE -> formatCallDuration(elapsedSeconds)
            CallStatus.RINGING -> stringResource(R.string.incall_status_incoming)
            CallStatus.DIALING -> stringResource(R.string.incall_status_dialing)
            CallStatus.CONNECTING, CallStatus.IDLE -> stringResource(R.string.incall_status_connecting)
            CallStatus.HOLDING -> stringResource(R.string.call_status_holding)
            CallStatus.DISCONNECTING -> stringResource(R.string.incall_status_ending)
            CallStatus.DISCONNECTED -> stringResource(R.string.incall_status_ended)
        }

        Text(
            text = statusText,
            style = PharosTextStyles.tabularNumberBody.copy(
                fontWeight = if (call.status == CallStatus.ACTIVE) FontWeight.Medium else FontWeight.Normal
            ),
            color = if (call.status == CallStatus.HOLDING) {
                PharosTheme.colors.warning
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}

@Composable
private fun RecordingErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.md, end = PharosSpacing.xxs, top = PharosSpacing.xxs, bottom = PharosSpacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.action_close),
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
private fun SimBadge(label: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(PharosTheme.colors.surfaceSubtle)
            .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
    ) {
        Icon(
            imageVector = Icons.Rounded.SimCard,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RecordingIndicatorPill(
    elapsedSeconds: Long,
    level: Float
) {
    val clampedLevel = level.coerceIn(0f, 1f)
    val description = stringResource(R.string.incall_recording_active)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(MaterialTheme.colorScheme.errorContainer)
            .semantics { contentDescription = description }
            .padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Box(
            modifier = Modifier
                .size(RecordingDotSize)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.error)
        )
        Text(
            text = formatCallDuration(elapsedSeconds),
            style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onErrorContainer,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .width(RecordingMeterWidth)
                .height(RecordingMeterHeight)
                .clip(RoundedCornerShape(PharosCornerRadius.pill))
                .background(MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.16f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clampedLevel)
                    .clip(RoundedCornerShape(PharosCornerRadius.pill))
                    .background(MaterialTheme.colorScheme.error)
            )
        }
    }
}

@Composable
private fun IncomingCallActions(
    onDecline: () -> Unit,
    onAnswer: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 320.dp)
            .padding(bottom = PharosSpacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        PrimaryCircularAction(
            icon = Icons.Rounded.CallEnd,
            label = stringResource(R.string.incall_action_decline),
            containerColor = HangupDangerColor,
            onClick = onDecline
        )
        PrimaryCircularAction(
            icon = Icons.Rounded.Call,
            label = stringResource(R.string.incall_action_answer),
            containerColor = AnswerEmeraldColor,
            onClick = onAnswer
        )
    }
}

@Composable
private fun ActiveCallControls(
    state: CallUiState,
    primaryCall: ActiveCallUi,
    isRecording: Boolean,
    onToggleMute: () -> Unit,
    onOpenKeypad: () -> Unit,
    onOpenAudioRoute: () -> Unit,
    onToggleHold: () -> Unit,
    onSwapCalls: () -> Unit,
    onMergeConference: () -> Unit,
    onToggleRecording: () -> Unit,
    onHangup: () -> Unit
) {
    val canMerge = remember(state) { CallStateReducer.canMergeConference(state) }
    val hasMultipleCalls = state.calls.size >= 2
    val isHolding = primaryCall.status == CallStatus.HOLDING
    val isCallEnding = primaryCall.status == CallStatus.DISCONNECTING ||
        primaryCall.status == CallStatus.DISCONNECTED
    val canHoldToggle = !isCallEnding && (primaryCall.canHold || isHolding)

    val audioLabel = when (state.audioRoute) {
        AudioRoute.SPEAKER -> stringResource(R.string.incall_audio_speaker)
        AudioRoute.BLUETOOTH -> stringResource(R.string.incall_audio_bluetooth)
        AudioRoute.WIRED_HEADSET -> stringResource(R.string.incall_audio_wired_headset)
        AudioRoute.EARPIECE -> stringResource(R.string.incall_action_audio)
    }
    val audioIcon = when (state.audioRoute) {
        AudioRoute.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
        AudioRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
        AudioRoute.WIRED_HEADSET -> Icons.Rounded.HeadsetMic
        AudioRoute.EARPIECE -> Icons.AutoMirrored.Rounded.VolumeUp
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 360.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            CallControlButton(
                icon = if (state.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                label = stringResource(R.string.incall_action_mute),
                isSelected = state.isMuted,
                enabled = !isCallEnding,
                onClick = onToggleMute,
                modifier = Modifier.weight(1f)
            )
            CallControlButton(
                icon = Icons.Rounded.Dialpad,
                label = stringResource(R.string.incall_action_keypad),
                isSelected = false,
                enabled = !isCallEnding,
                onClick = onOpenKeypad,
                modifier = Modifier.weight(1f)
            )
            CallControlButton(
                icon = audioIcon,
                label = audioLabel,
                isSelected = state.audioRoute != AudioRoute.EARPIECE,
                enabled = !isCallEnding,
                onClick = onOpenAudioRoute,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xl))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            CallControlButton(
                icon = if (isHolding) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                label = stringResource(
                    if (isHolding) R.string.incall_action_resume else R.string.incall_action_hold
                ),
                isSelected = isHolding,
                enabled = canHoldToggle,
                onClick = onToggleHold,
                modifier = Modifier.weight(1f)
            )
            if (hasMultipleCalls && !canMerge) {
                CallControlButton(
                    icon = Icons.Rounded.SwapCalls,
                    label = stringResource(R.string.incall_action_swap),
                    isSelected = false,
                    enabled = !isCallEnding,
                    onClick = onSwapCalls,
                    modifier = Modifier.weight(1f)
                )
            } else {
                CallControlButton(
                    icon = Icons.AutoMirrored.Rounded.CallMerge,
                    label = stringResource(R.string.incall_action_merge),
                    isSelected = false,
                    enabled = !isCallEnding && canMerge,
                    onClick = onMergeConference,
                    modifier = Modifier.weight(1f)
                )
            }
            CallControlButton(
                icon = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord,
                label = stringResource(
                    if (isRecording) {
                        R.string.incall_action_stop_recording
                    } else {
                        R.string.incall_action_record
                    }
                ),
                isSelected = isRecording,
                isDestructiveAccent = isRecording,
                enabled = primaryCall.status == CallStatus.ACTIVE,
                onClick = onToggleRecording,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(PharosSpacing.xxl))

        PrimaryCircularAction(
            icon = Icons.Rounded.CallEnd,
            label = stringResource(R.string.incall_action_end_call),
            containerColor = HangupDangerColor,
            showLabel = false,
            onClick = onHangup
        )
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructiveAccent: Boolean = false
) {
    val containerColor = when {
        isSelected && isDestructiveAccent -> MaterialTheme.colorScheme.errorContainer
        isSelected -> MaterialTheme.colorScheme.primaryContainer
        else -> PharosTheme.colors.surfaceSubtle
    }
    val contentColor = when {
        isSelected && isDestructiveAccent -> MaterialTheme.colorScheme.error
        isSelected -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = modifier
            .widthIn(min = ControlSlotMinWidth)
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(ControlCircleSize)
                .clip(CircleShape)
                .background(containerColor)
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(ControlIconSize)
            )
        }
        Spacer(modifier = Modifier.height(PharosSpacing.xs))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PrimaryCircularAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    onClick: () -> Unit,
    showLabel: Boolean = true
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(PrimaryActionCircleSize)
                .clip(CircleShape)
                .background(containerColor)
                .clickable(
                    role = Role.Button,
                    onClick = onClick
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(PrimaryActionIconSize)
            )
        }
        if (showLabel) {
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun rememberCallElapsedSeconds(
    connectedAtMillis: Long?,
    isActive: Boolean
): Long {
    var elapsedSeconds by remember(connectedAtMillis) {
        mutableLongStateOf(computeElapsedSeconds(connectedAtMillis))
    }

    LaunchedEffect(connectedAtMillis, isActive) {
        if (!isActive || connectedAtMillis == null || connectedAtMillis <= 0L) {
            elapsedSeconds = computeElapsedSeconds(connectedAtMillis)
            return@LaunchedEffect
        }
        while (true) {
            elapsedSeconds = computeElapsedSeconds(connectedAtMillis)
            delay(TIMER_TICK_MS)
        }
    }

    return elapsedSeconds
}

private fun computeElapsedSeconds(connectedAtMillis: Long?): Long {
    if (connectedAtMillis == null || connectedAtMillis <= 0L) return 0L
    return ((System.currentTimeMillis() - connectedAtMillis) / TIMER_TICK_MS).coerceAtLeast(0L)
}

internal fun formatCallDuration(elapsedSeconds: Long): String {
    val safeSeconds = elapsedSeconds.coerceAtLeast(0L)
    val hours = safeSeconds / SECONDS_PER_HOUR
    val minutes = (safeSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = safeSeconds % SECONDS_PER_MINUTE
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
