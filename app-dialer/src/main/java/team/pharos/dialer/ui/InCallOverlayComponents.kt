package team.pharos.dialer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.HeadsetMic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.pharos.common.PhoneNormalizer
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.dialer.R
import team.pharos.dialer.telecom.ActiveCallUi
import team.pharos.dialer.telecom.AudioRoute
import team.pharos.dialer.telecom.CallStatus

private const val TABULAR_NUMBERS = "tnum"
private val DtmfKeyHeight = 60.dp
private val DtmfReadoutHeight = 52.dp
private val HairlineWidth = 0.5.dp
private val RouteIconSize = 22.dp
private val ConferenceActionIconSize = 18.dp
private val RouteDividerIndent = 56.dp
private val WaitingAnswerColor = Color(0xFF0B7550)
private val WaitingDeclineColor = Color(0xFFC62828)
private val WaitingButtonContentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)

@Immutable
private data class DtmfKey(
    val digit: Char,
    val letters: String = ""
)

private val DtmfKeyRows: List<List<DtmfKey>> = listOf(
    listOf(
        DtmfKey('1'),
        DtmfKey('2', "ABC"),
        DtmfKey('3', "DEF")
    ),
    listOf(
        DtmfKey('4', "GHI"),
        DtmfKey('5', "JKL"),
        DtmfKey('6', "MNO")
    ),
    listOf(
        DtmfKey('7', "PQRS"),
        DtmfKey('8', "TUV"),
        DtmfKey('9', "WXYZ")
    ),
    listOf(
        DtmfKey('*'),
        DtmfKey('0', "+"),
        DtmfKey('#')
    )
)

private val OrderedAudioRoutes: List<AudioRoute> = listOf(
    AudioRoute.EARPIECE,
    AudioRoute.SPEAKER,
    AudioRoute.BLUETOOTH,
    AudioRoute.WIRED_HEADSET
)

@Composable
fun InCallDtmfSheetContent(
    onDigitPress: (Char) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    var enteredDigits by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl)
    ) {
        OverlaySheetHeader(
            title = stringResource(R.string.incall_keypad_title),
            onDismiss = onDismiss
        )

        DtmfReadoutWell(enteredDigits = enteredDigits)

        Spacer(modifier = Modifier.height(PharosSpacing.md))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            DtmfKeyRows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    row.forEach { key ->
                        DtmfKeyButton(
                            key = key,
                            onClick = {
                                haptics.dialKey()
                                enteredDigits += key.digit
                                onDigitPress(key.digit)
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun InCallAudioRouteSheetContent(
    current: AudioRoute,
    available: Set<AudioRoute>,
    onSelect: (AudioRoute) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val routes = remember(available, current) {
        val filtered = OrderedAudioRoutes.filter { it in available }
        if (filtered.isNotEmpty()) filtered else listOf(current)
    }
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xl)
    ) {
        OverlaySheetHeader(
            title = stringResource(R.string.incall_audio_route_title),
            onDismiss = onDismiss
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(PharosCornerRadius.surface),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = border
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                routes.forEachIndexed { index, route ->
                    val isSelected = route == current
                    val accentColor = if (isSelected) {
                        PharosTheme.colors.accentInk
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    PharosListRow(
                        title = route.label(),
                        leading = {
                            Icon(
                                imageVector = route.icon(),
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(RouteIconSize)
                            )
                        },
                        trailing = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = PharosTheme.colors.accentInk,
                                    modifier = Modifier.size(RouteIconSize)
                                )
                            }
                        } else {
                            null
                        },
                        titleColor = if (isSelected) PharosTheme.colors.accentInk else Color.Unspecified,
                        onClick = {
                            haptics.tick()
                            onSelect(route)
                            onDismiss()
                        },
                        modifier = Modifier.semantics { selected = isSelected }
                    )

                    if (index < routes.lastIndex) {
                        PharosInsetDivider(startIndent = RouteDividerIndent)
                    }
                }
            }
        }
    }
}

@Composable
fun InCallConferenceBar(
    calls: List<ActiveCallUi>,
    onSwap: () -> Unit,
    onMerge: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (calls.size < 2) return

    val haptics = rememberPharosHaptics()

    val primaryCall = calls.firstOrNull { it.status == CallStatus.ACTIVE } ?: calls.first()
    val secondaryCall = calls.firstOrNull { it.status == CallStatus.HOLDING }
        ?: calls.firstOrNull { it.callId != primaryCall.callId && it.status != CallStatus.RINGING }
        ?: calls.firstOrNull { it.callId != primaryCall.callId }
        ?: return
    val canMerge = calls.any { it.status == CallStatus.ACTIVE } &&
        calls.any { it.status == CallStatus.HOLDING }
    val secondaryName = secondaryCall.displayName.trim()
        .ifEmpty { secondaryCall.number.trim() }
        .ifEmpty { stringResource(R.string.recents_unknown) }
    val secondaryStatus = if (secondaryCall.status == CallStatus.HOLDING) {
        stringResource(R.string.call_status_holding)
    } else {
        stringResource(R.string.incall_conference_other_call)
    }
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PharosListRow(
                title = secondaryName,
                subtitle = secondaryStatus,
                leading = {
                    Icon(
                        imageVector = if (secondaryCall.status == CallStatus.HOLDING) {
                            Icons.Rounded.Pause
                        } else {
                            Icons.Rounded.Call
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(RouteIconSize)
                    )
                }
            )

            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConferenceActionButton(
                    icon = Icons.Rounded.SwapCalls,
                    label = stringResource(R.string.incall_action_swap),
                    enabled = true,
                    onClick = {
                        haptics.tick()
                        onSwap()
                    },
                    modifier = Modifier.weight(1f)
                )
                ConferenceActionButton(
                    icon = Icons.AutoMirrored.Rounded.CallMerge,
                    label = stringResource(R.string.incall_action_merge),
                    enabled = canMerge,
                    onClick = {
                        haptics.confirm()
                        onMerge()
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
fun InCallWaitingCallBanner(
    waitingCall: ActiveCallUi,
    onAnswer: (String) -> Unit,
    onDecline: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val unknownCaller = stringResource(R.string.recents_unknown)
    val incomingLabel = stringResource(R.string.incall_status_incoming)
    val formattedNumber = remember(waitingCall.number) {
        if (waitingCall.number.isBlank()) "" else PhoneNormalizer.format(waitingCall.number)
    }
    val callerTitle = when {
        waitingCall.displayName.isNotBlank() -> waitingCall.displayName
        formattedNumber.isNotBlank() -> formattedNumber
        else -> unknownCaller
    }
    val subtitle = buildString {
        append(incomingLabel)
        if (formattedNumber.isNotBlank() && callerTitle != formattedNumber) {
            append(" · ")
            append(formattedNumber)
        } else if (!waitingCall.simLabel.isNullOrBlank()) {
            append(" · ")
            append(waitingCall.simLabel)
        }
    }
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PharosListRow(
                title = callerTitle,
                subtitle = subtitle,
                leading = {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = WaitingAnswerColor,
                        modifier = Modifier.size(RouteIconSize)
                    )
                }
            )

            PharosInsetDivider(startIndent = PharosSpacing.md, endIndent = PharosSpacing.md)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        haptics.warning()
                        onDecline(waitingCall.callId)
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WaitingDeclineColor,
                        contentColor = Color.White
                    ),
                    contentPadding = WaitingButtonContentPadding,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CallEnd,
                        contentDescription = null,
                        modifier = Modifier.size(ConferenceActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(R.string.incall_action_decline),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = {
                        haptics.confirm()
                        onAnswer(waitingCall.callId)
                    },
                    shape = RoundedCornerShape(PharosCornerRadius.pill),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WaitingAnswerColor,
                        contentColor = Color.White
                    ),
                    contentPadding = WaitingButtonContentPadding,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(
                            minWidth = PharosSpacing.minTouchTarget,
                            minHeight = PharosSpacing.minTouchTarget
                        )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        modifier = Modifier.size(ConferenceActionIconSize)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = stringResource(R.string.incall_action_answer),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun OverlaySheetHeader(
    title: String,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = PharosSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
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
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DtmfReadoutWell(enteredDigits: String) {
    val isEmpty = enteredDigits.isEmpty()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = DtmfReadoutHeight)
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isEmpty) stringResource(R.string.incall_dtmf_hint) else enteredDigits,
            style = if (isEmpty) {
                MaterialTheme.typography.bodyMedium
            } else {
                MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = TABULAR_NUMBERS,
                    fontWeight = FontWeight.Medium
                )
            },
            color = if (isEmpty) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis
        )
    }
}

@Composable
private fun DtmfKeyButton(
    key: DtmfKey,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = DtmfKeyHeight)
            .clip(RoundedCornerShape(PharosCornerRadius.surface))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(PharosCornerRadius.surface),
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = PharosSpacing.xxs),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = key.digit.toString(),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFeatureSettings = TABULAR_NUMBERS,
                    fontWeight = FontWeight.Medium
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            if (key.letters.isNotEmpty()) {
                Text(
                    text = key.letters,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ConferenceActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = if (enabled) {
        PharosTheme.colors.accentInk
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }

    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(ConferenceActionIconSize)
        )
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AudioRoute.label(): String = when (this) {
    AudioRoute.EARPIECE -> stringResource(R.string.incall_audio_earpiece)
    AudioRoute.SPEAKER -> stringResource(R.string.incall_audio_speaker)
    AudioRoute.BLUETOOTH -> stringResource(R.string.incall_audio_bluetooth)
    AudioRoute.WIRED_HEADSET -> stringResource(R.string.incall_audio_wired_headset)
}

private fun AudioRoute.icon(): ImageVector = when (this) {
    AudioRoute.EARPIECE -> Icons.Rounded.PhoneInTalk
    AudioRoute.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
    AudioRoute.BLUETOOTH -> Icons.Rounded.BluetoothAudio
    AudioRoute.WIRED_HEADSET -> Icons.Rounded.HeadsetMic
}
