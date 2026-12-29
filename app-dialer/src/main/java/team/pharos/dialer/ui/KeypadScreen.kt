package team.pharos.dialer.ui

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import team.pharos.common.PhoneNormalizer
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.DialerContactInfo
import team.pharos.dialer.data.SpeedDialEntity
import team.pharos.dialer.telecom.SimAccountInfo

internal const val KEYPAD_MIN_TOUCH_TARGET_DP = 48
internal const val KEYPAD_KEY_MIN_HEIGHT_DP = 62
internal const val KEYPAD_CALL_BUTTON_SIZE_DP = 64
internal const val KEYPAD_SPEED_DIAL_CHIP_CONTENT_TYPE = "speed_dial_chip"
internal const val KEYPAD_MATCH_CONTENT_TYPE = "keypad_contact_match"
internal const val KEYPAD_NO_MATCHES_CONTENT_TYPE = "keypad_no_matches_hint"
internal const val KEYPAD_QUICK_ACTIONS_CONTENT_TYPE = "keypad_quick_actions"

private const val KEYPAD_NO_MATCHES_KEY = "keypad_no_matches_hint"
private const val KEYPAD_QUICK_ACTIONS_KEY = "keypad_quick_actions"
private const val DTMF_TONE_VOLUME = 60
private const val DTMF_TONE_DURATION_MS = 65
private const val TABULAR_NUMBERS = "tnum"
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val KEYPAD_ACTION_COOLDOWN_MS = 450L
private const val KEY_PRESSED_SCALE = 0.94f
private const val SCORE_RU_EQUIVALENT_EXACT = 900
private const val SCORE_RU_EQUIVALENT_PREFIX = 450
private const val MAX_RU_PREFIX_BONUS = 30

private val RU_NSN_FIRST_DIGITS = charArrayOf('3', '4', '6', '7', '8', '9')
private val DIAL_HINT_TECH_SUFFIX_REGEX = Regex("""\s*\(\s*[tT]9\s*\)""")
private val DIAL_HINT_TECH_WORD_REGEX = Regex("""\b[tT]9\b""")
private val COLLAPSE_WHITESPACE_REGEX = Regex("""\s{2,}""")

private val KeyHeight = KEYPAD_KEY_MIN_HEIGHT_DP.dp
private val KeySpacingHorizontal = 10.dp
private val KeySpacingVertical = 8.dp
private val KeyShape = RoundedCornerShape(PharosCornerRadius.surface)
private val CallButtonSize = KEYPAD_CALL_BUTTON_SIZE_DP.dp
private val DisplayWellHeight = 60.dp

internal sealed interface KeypadLongPressAction {
    data class AppendChar(val value: Char) : KeypadLongPressAction
    data class TriggerSpeedDial(val slot: Int) : KeypadLongPressAction
}

@Immutable
private data class KeypadKey(
    val primary: Char,
    val latinLetters: String = "",
    val cyrillicLetters: String = "",
    val toneType: Int,
    val speedDialSlot: Int? = null,
    val isVoicemailKey: Boolean = false,
    val longPressAppend: Char? = null
)

private val KeypadRows: List<List<KeypadKey>> = listOf(
    listOf(
        KeypadKey(
            primary = '1',
            toneType = ToneGenerator.TONE_DTMF_1,
            speedDialSlot = 1,
            isVoicemailKey = true
        ),
        KeypadKey(
            primary = '2',
            latinLetters = "ABC",
            cyrillicLetters = "АБВГ",
            toneType = ToneGenerator.TONE_DTMF_2,
            speedDialSlot = 2
        ),
        KeypadKey(
            primary = '3',
            latinLetters = "DEF",
            cyrillicLetters = "ДЕЁЖЗ",
            toneType = ToneGenerator.TONE_DTMF_3,
            speedDialSlot = 3
        )
    ),
    listOf(
        KeypadKey(
            primary = '4',
            latinLetters = "GHI",
            cyrillicLetters = "ИЙКЛ",
            toneType = ToneGenerator.TONE_DTMF_4,
            speedDialSlot = 4
        ),
        KeypadKey(
            primary = '5',
            latinLetters = "JKL",
            cyrillicLetters = "МНОП",
            toneType = ToneGenerator.TONE_DTMF_5,
            speedDialSlot = 5
        ),
        KeypadKey(
            primary = '6',
            latinLetters = "MNO",
            cyrillicLetters = "РСТУ",
            toneType = ToneGenerator.TONE_DTMF_6,
            speedDialSlot = 6
        )
    ),
    listOf(
        KeypadKey(
            primary = '7',
            latinLetters = "PQRS",
            cyrillicLetters = "ФХЦЧ",
            toneType = ToneGenerator.TONE_DTMF_7,
            speedDialSlot = 7
        ),
        KeypadKey(
            primary = '8',
            latinLetters = "TUV",
            cyrillicLetters = "ШЩЪЫ",
            toneType = ToneGenerator.TONE_DTMF_8,
            speedDialSlot = 8
        ),
        KeypadKey(
            primary = '9',
            latinLetters = "WXYZ",
            cyrillicLetters = "ЬЭЮЯ",
            toneType = ToneGenerator.TONE_DTMF_9,
            speedDialSlot = 9
        )
    ),
    listOf(
        KeypadKey(
            primary = '*',
            toneType = ToneGenerator.TONE_DTMF_S
        ),
        KeypadKey(
            primary = '0',
            latinLetters = "+",
            toneType = ToneGenerator.TONE_DTMF_0,
            longPressAppend = '+'
        ),
        KeypadKey(
            primary = '#',
            toneType = ToneGenerator.TONE_DTMF_P
        )
    )
)

@Composable
fun KeypadScreen(
    uiState: DialerUiState,
    onAppendDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit,
    onLongPressSpeedDial: (Int) -> Unit,
    onCallClick: (String) -> Unit,
    onSelectSimIndex: (Int) -> Unit,
    onSmsClick: (String) -> Unit,
    onAddContactClick: (String) -> Unit,
    onOpenSpeedDial: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val toneGenerator = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_DTMF, DTMF_TONE_VOLUME) }.getOrNull()
    }
    val lastActionTimeMs = remember { mutableLongStateOf(0L) }
    val latestOnAppendDigit by rememberUpdatedState(onAppendDigit)
    val latestOnBackspace by rememberUpdatedState(onBackspace)
    val latestOnClearInput by rememberUpdatedState(onClearInput)
    val latestOnLongPressSpeedDial by rememberUpdatedState(onLongPressSpeedDial)
    val latestOnCallClick by rememberUpdatedState(onCallClick)
    val latestOnSelectSimIndex by rememberUpdatedState(onSelectSimIndex)
    val latestOnSmsClick by rememberUpdatedState(onSmsClick)
    val latestOnAddContactClick by rememberUpdatedState(onAddContactClick)
    val latestOnOpenSpeedDial by rememberUpdatedState(onOpenSpeedDial)

    val stableOnAppendDigit = remember {
        { digit: Char -> latestOnAppendDigit(digit) }
    }
    val stableOnBackspace = remember {
        { latestOnBackspace() }
    }
    val stableOnClearInput = remember {
        { latestOnClearInput() }
    }
    val guardedOnLongPressSpeedDial = remember(lastActionTimeMs) {
        { slot: Int ->
            if (tryAcquireActionCooldown(lastActionTimeMs, KEYPAD_ACTION_COOLDOWN_MS)) {
                latestOnLongPressSpeedDial(slot)
            }
        }
    }
    val guardedOnCallClick = remember(lastActionTimeMs) {
        { number: String ->
            if (tryAcquireActionCooldown(lastActionTimeMs, KEYPAD_ACTION_COOLDOWN_MS)) {
                latestOnCallClick(number)
            }
        }
    }
    val stableOnSelectSimIndex = remember {
        { index: Int -> latestOnSelectSimIndex(index) }
    }
    val guardedOnSmsClick = remember(lastActionTimeMs) {
        { number: String ->
            if (tryAcquireActionCooldown(lastActionTimeMs, KEYPAD_ACTION_COOLDOWN_MS)) {
                latestOnSmsClick(number)
            }
        }
    }
    val guardedOnAddContactClick = remember(lastActionTimeMs) {
        { number: String ->
            if (tryAcquireActionCooldown(lastActionTimeMs, KEYPAD_ACTION_COOLDOWN_MS)) {
                latestOnAddContactClick(number)
            }
        }
    }
    val guardedOnOpenSpeedDial = remember(lastActionTimeMs) {
        {
            if (tryAcquireActionCooldown(lastActionTimeMs, KEYPAD_ACTION_COOLDOWN_MS)) {
                latestOnOpenSpeedDial()
            }
        }
    }

    DisposableEffect(toneGenerator) {
        onDispose {
            runCatching { toneGenerator?.release() }
        }
    }

    val assignedSpeedDialSlots = remember(uiState.speedDials) {
        uiState.speedDials
            .asSequence()
            .filter { it.slot in 1..9 && it.phoneNumber.isNotBlank() }
            .map { it.slot }
            .toSet()
    }

    val resolvedSuggestions = remember(uiState.dialInput, uiState.t9Matches, uiState.contacts) {
        resolveKeypadSuggestions(
            dialInput = uiState.dialInput,
            t9Matches = uiState.t9Matches,
            contacts = uiState.contacts
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(bottom = PharosSpacing.sm)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (uiState.dialInput.isNotEmpty()) {
                KeypadSuggestionsArea(
                    dialInput = uiState.dialInput,
                    results = resolvedSuggestions,
                    isLoading = uiState.isLoading,
                    haptics = haptics,
                    onCallClick = guardedOnCallClick,
                    onSmsClick = guardedOnSmsClick,
                    onAddContactClick = guardedOnAddContactClick
                )
            } else {
                IdleKeypadHeader(
                    speedDials = uiState.speedDials,
                    onCallClick = guardedOnCallClick,
                    onLongPressSpeedDial = guardedOnLongPressSpeedDial,
                    onOpenSpeedDial = guardedOnOpenSpeedDial
                )
            }
        }

        PharosInsetDivider(startIndent = PharosSpacing.screenHorizontal, endIndent = PharosSpacing.screenHorizontal)

        NumberDisplayWell(
            dialInput = uiState.dialInput,
            onBackspace = stableOnBackspace,
            onClearInput = stableOnClearInput
        )

        Spacer(modifier = Modifier.height(PharosSpacing.xs))

        DialpadGrid(
            assignedSpeedDialSlots = assignedSpeedDialSlots,
            toneGenerator = toneGenerator,
            onAppendDigit = stableOnAppendDigit,
            onLongPressSpeedDial = guardedOnLongPressSpeedDial,
            modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
        )

        Spacer(modifier = Modifier.height(14.dp))

        BottomCallBar(
            dialInput = uiState.dialInput,
            simAccounts = uiState.simAccounts,
            selectedSimIndex = uiState.selectedSimIndex,
            onCallClick = guardedOnCallClick,
            onSelectSimIndex = stableOnSelectSimIndex,
            modifier = Modifier.padding(horizontal = PharosSpacing.screenHorizontal)
        )
    }
}

@Composable
private fun IdleKeypadHeader(
    speedDials: List<SpeedDialEntity>,
    onCallClick: (String) -> Unit,
    onLongPressSpeedDial: (Int) -> Unit,
    onOpenSpeedDial: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }
    val rawDialHint = stringResource(R.string.keypad_dial_hint)
    val dialHint = remember(rawDialHint, isRu) {
        sanitizeKeypadDialHint(rawHint = rawDialHint, isRu = isRu)
    }
    val assigned = remember(speedDials) {
        speedDials
            .filter { it.slot in 1..9 && it.phoneNumber.isNotBlank() }
            .distinctBy { it.slot }
            .sortedBy { it.slot }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = PharosSpacing.sm),
        verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (assigned.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = PharosSpacing.screenHorizontal),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                items(
                    items = assigned,
                    key = { "speed_dial_chip_${it.slot}" },
                    contentType = { KEYPAD_SPEED_DIAL_CHIP_CONTENT_TYPE }
                ) { entry ->
                    SpeedDialChip(
                        entry = entry,
                        onCallClick = onCallClick,
                        onLongPressSpeedDial = onLongPressSpeedDial
                    )
                }
            }
            Spacer(modifier = Modifier.height(PharosSpacing.xs))
        }

        TextButton(
            onClick = onOpenSpeedDial,
            modifier = Modifier.defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.keypad_speed_dial),
                style = MaterialTheme.typography.labelLarge,
                color = PharosTheme.colors.accentInk,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (assigned.isEmpty()) {
            Text(
                text = dialHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(
                    horizontal = PharosSpacing.xl,
                    vertical = PharosSpacing.xxs
                )
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialChip(
    entry: SpeedDialEntity,
    onCallClick: (String) -> Unit,
    onLongPressSpeedDial: (Int) -> Unit
) {
    val label = remember(entry.displayName, entry.phoneNumber) {
        entry.displayName.trim().ifEmpty { PhoneNormalizer.format(entry.phoneNumber) }
    }
    val onClick = remember(onCallClick, entry.phoneNumber) {
        { onCallClick(entry.phoneNumber) }
    }
    val onLongClick = remember(onLongPressSpeedDial, entry.slot) {
        { onLongPressSpeedDial(entry.slot) }
    }
    val slotLabel = stringResource(R.string.speed_dial_slot_label, entry.slot)
    val callLabel = stringResource(R.string.action_call)
    val speedDialLabel = stringResource(R.string.keypad_speed_dial)
    Row(
        modifier = Modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .widthIn(max = 180.dp)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(PharosTheme.colors.surfaceSubtle)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = callLabel,
                onLongClickLabel = speedDialLabel,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .semantics { contentDescription = "$slotLabel: $label" }
            .padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(PharosTheme.colors.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = entry.slot.toString(),
                style = PharosTextStyles.tabularNumberCaption.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 1
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun KeypadSuggestionsArea(
    dialInput: String,
    results: List<T9ContactResult>,
    isLoading: Boolean,
    haptics: PharosHaptics,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit,
    onAddContactClick: (String) -> Unit
) {
    val itemKeys = remember(results) {
        buildKeypadSuggestionKeys(results)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = PharosSpacing.xxs)
    ) {
        itemsIndexed(
            items = results,
            key = { index, _ -> itemKeys[index] },
            contentType = { _, _ -> KEYPAD_MATCH_CONTENT_TYPE }
        ) { index, result ->
            KeypadSuggestionRow(
                result = result,
                dialInput = dialInput,
                onCallClick = onCallClick
            )
            if (index < results.lastIndex) {
                PharosInsetDivider()
            }
        }

        if (results.isEmpty() && !isLoading) {
            item(key = KEYPAD_NO_MATCHES_KEY, contentType = KEYPAD_NO_MATCHES_CONTENT_TYPE) {
                Text(
                    text = stringResource(R.string.keypad_no_matches),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.sm)
                )
            }
        }

        item(key = KEYPAD_QUICK_ACTIONS_KEY, contentType = KEYPAD_QUICK_ACTIONS_CONTENT_TYPE) {
            QuickDialActionsRow(
                dialInput = dialInput,
                haptics = haptics,
                onAddContactClick = onAddContactClick,
                onSmsClick = onSmsClick
            )
        }
    }
}

@Composable
private fun KeypadSuggestionRow(
    result: T9ContactResult,
    dialInput: String,
    onCallClick: (String) -> Unit
) {
    val colors = PharosTheme.colors
    val callLabel = stringResource(R.string.action_call)
    val displayName = result.contact.displayName
    val highlightedName = remember(displayName, result.highlightRanges, colors.accentSoft, colors.accentInk) {
        buildHighlightedText(
            text = displayName,
            ranges = result.highlightRanges,
            highlightBg = colors.accentSoft,
            highlightFg = colors.accentInk
        )
    }
    val formattedPhone = remember(result.matchedPhone) {
        PhoneNormalizer.format(result.matchedPhone)
    }
    val highlightedPhone = remember(
        formattedPhone,
        dialInput,
        result.highlightRanges,
        colors.accentSoft,
        colors.accentInk
    ) {
        if (result.highlightRanges.isNotEmpty()) {
            AnnotatedString(formattedPhone)
        } else {
            val phoneRanges = findKeypadPhoneHighlightRanges(formattedPhone, dialInput)
            buildHighlightedText(
                text = formattedPhone,
                ranges = phoneRanges,
                highlightBg = colors.accentSoft,
                highlightFg = colors.accentInk
            )
        }
    }
    val onClick = remember(onCallClick, result.matchedPhone) {
        { onCallClick(result.matchedPhone) }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .clickable(
                role = Role.Button,
                onClickLabel = callLabel,
                onClick = onClick
            )
            .padding(horizontal = PharosSpacing.md, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PharosAvatar(
            name = displayName.ifBlank { result.matchedPhone },
            size = 40.dp
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = highlightedName,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = highlightedPhone,
                style = PharosTextStyles.tabularNumberBody,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(PharosSpacing.xs))
        Icon(
            imageVector = Icons.Rounded.Call,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun QuickDialActionsRow(
    dialInput: String,
    haptics: PharosHaptics,
    onAddContactClick: (String) -> Unit,
    onSmsClick: (String) -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val onAddClick = remember(dialInput, haptics, onAddContactClick) {
        {
            haptics.tick()
            onAddContactClick(dialInput)
        }
    }
    val onMessageClick = remember(dialInput, haptics, onSmsClick) {
        {
            haptics.tick()
            onSmsClick(dialInput)
        }
    }
    if (isLargeFontScale) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            QuickActionPill(
                icon = Icons.Rounded.PersonAdd,
                label = stringResource(R.string.action_add_contact),
                onClick = onAddClick,
                modifier = Modifier.fillMaxWidth()
            )
            QuickActionPill(
                icon = Icons.Rounded.Sms,
                label = stringResource(R.string.action_message),
                onClick = onMessageClick,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            QuickActionPill(
                icon = Icons.Rounded.PersonAdd,
                label = stringResource(R.string.action_add_contact),
                onClick = onAddClick,
                modifier = Modifier.weight(1f)
            )
            QuickActionPill(
                icon = Icons.Rounded.Sms,
                label = stringResource(R.string.action_message),
                onClick = onMessageClick,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = PharosSpacing.minTouchTarget
            )
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .background(PharosTheme.colors.surfaceSubtle)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = PharosSpacing.sm, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PharosTheme.colors.accentInk,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NumberDisplayWell(
    dialInput: String,
    onBackspace: () -> Unit,
    onClearInput: () -> Unit
) {
    val formatted = remember(dialInput) {
        formatKeypadDisplay(dialInput)
    }
    val displayFontSize = remember(formatted.length) {
        dialDisplayFontSize(formatted.length)
    }
    val backspaceLabel = stringResource(R.string.keypad_backspace)
    val clearLabel = stringResource(R.string.keypad_clear)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = DisplayWellHeight)
            .padding(horizontal = PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(modifier = Modifier.size(PharosSpacing.minTouchTarget))

        Text(
            text = formatted,
            style = PharosTextStyles.tabularNumberBody.copy(
                fontSize = displayFontSize,
                lineHeight = displayFontSize * 1.15f,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PharosSpacing.xxs)
        )

        if (dialInput.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(PharosSpacing.minTouchTarget)
                    .clip(CircleShape)
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = backspaceLabel,
                        onLongClickLabel = clearLabel,
                        onClick = onBackspace,
                        onLongClick = onClearInput
                    )
                    .semantics { contentDescription = backspaceLabel },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        } else {
            Spacer(modifier = Modifier.size(PharosSpacing.minTouchTarget))
        }
    }
}

@Composable
private fun DialpadGrid(
    assignedSpeedDialSlots: Set<Int>,
    toneGenerator: ToneGenerator?,
    onAppendDigit: (Char) -> Unit,
    onLongPressSpeedDial: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }
    val speedDialLabel = stringResource(R.string.keypad_speed_dial)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(KeySpacingVertical)
    ) {
        KeypadRows.forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KeySpacingHorizontal)
            ) {
                row.forEach { key ->
                    val hasSpeedDial = key.speedDialSlot != null && key.speedDialSlot in assignedSpeedDialSlots
                    val onClick = remember(key, toneGenerator, onAppendDigit) {
                        {
                            runCatching { toneGenerator?.startTone(key.toneType, DTMF_TONE_DURATION_MS) }
                            onAppendDigit(key.primary)
                        }
                    }
                    val onLongClick = remember(key, onAppendDigit, onLongPressSpeedDial) {
                        when (val action = resolveKeypadLongPressAction(key.primary)) {
                            is KeypadLongPressAction.AppendChar -> {
                                { onAppendDigit(action.value) }
                            }
                            is KeypadLongPressAction.TriggerSpeedDial -> {
                                { onLongPressSpeedDial(action.slot) }
                            }
                            null -> null
                        }
                    }
                    DialpadKeyButton(
                        key = key,
                        hasSpeedDial = hasSpeedDial,
                        isRu = isRu,
                        speedDialLabel = speedDialLabel,
                        onClick = onClick,
                        onLongClick = onLongClick,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DialpadKeyButton(
    key: KeypadKey,
    hasSpeedDial: Boolean,
    isRu: Boolean,
    speedDialLabel: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val labelDescription = remember(key, hasSpeedDial, isRu, speedDialLabel) {
        buildKeypadKeyContentDescription(
            key = key,
            hasSpeedDial = hasSpeedDial,
            isRu = isRu,
            speedDialLabel = speedDialLabel
        )
    }
    val longClickLabel = remember(key, isRu, speedDialLabel) {
        when (resolveKeypadLongPressAction(key.primary)) {
            is KeypadLongPressAction.AppendChar -> if (isRu) "Плюс" else "Plus"
            is KeypadLongPressAction.TriggerSpeedDial -> speedDialLabel
            null -> null
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) KEY_PRESSED_SCALE else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "keypad_key_scale"
    )

    Box(
        modifier = modifier
            .defaultMinSize(
                minWidth = PharosSpacing.minTouchTarget,
                minHeight = KeyHeight
            )
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(KeyShape)
            .background(PharosTheme.colors.surfaceSubtle)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.Button,
                onLongClickLabel = longClickLabel,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .semantics { contentDescription = labelDescription }
    ) {
        if (hasSpeedDial) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 10.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val density = LocalDensity.current
            val primaryScale = (density.fontScale.coerceAtMost(1.3f) / density.fontScale)
            val subScale = (density.fontScale.coerceAtMost(1.25f) / density.fontScale)
            Text(
                text = key.primary.toString(),
                style = MaterialTheme.typography.headlineMedium.copy(
                    fontSize = (24f * primaryScale).sp,
                    lineHeight = (26f * primaryScale).sp,
                    fontWeight = FontWeight.Medium,
                    fontFeatureSettings = TABULAR_NUMBERS
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false
            )

            when {
                key.isVoicemailKey -> {
                    Icon(
                        imageVector = Icons.Rounded.Voicemail,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(14.dp)
                    )
                }
                key.latinLetters.isNotEmpty() && key.cyrillicLetters.isNotEmpty() -> {
                    Text(
                        text = key.latinLetters,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = (9.5f * subScale).sp,
                            lineHeight = (11f * subScale).sp,
                            letterSpacing = 0.6.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = key.cyrillicLetters,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = (9f * subScale).sp,
                            lineHeight = (10.5f * subScale).sp,
                            letterSpacing = 0.4.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                key.latinLetters.isNotEmpty() -> {
                    Text(
                        text = key.latinLetters,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = (12f * subScale).sp,
                            lineHeight = (14f * subScale).sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomCallBar(
    dialInput: String,
    simAccounts: List<SimAccountInfo>,
    selectedSimIndex: Int,
    onCallClick: (String) -> Unit,
    onSelectSimIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val callLabel = stringResource(R.string.action_call)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (simAccounts.size > 1) {
                SimSelectorChip(
                    simAccounts = simAccounts,
                    selectedSimIndex = selectedSimIndex,
                    onSelectSimIndex = onSelectSimIndex
                )
            }
        }

        val latestDialInput by rememberUpdatedState(dialInput)
        val onCallPressed = remember(onCallClick) {
            { onCallClick(latestDialInput) }
        }
        Surface(
            onClick = onCallPressed,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .size(CallButtonSize)
                .semantics { contentDescription = callLabel }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SimSelectorChip(
    simAccounts: List<SimAccountInfo>,
    selectedSimIndex: Int,
    onSelectSimIndex: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        Locale.getDefault().language.equals("ru", ignoreCase = true)
    }
    val safeIndex = selectedSimIndex.coerceIn(0, simAccounts.lastIndex)
    val activeSim = simAccounts[safeIndex]
    val displaySimName = remember(activeSim.label, safeIndex) {
        activeSim.label.removePrefix("SIM").trim().ifEmpty { (safeIndex + 1).toString() }
    }
    val chipText = stringResource(R.string.keypad_sim_label, displaySimName)
    val simChipContentDescription = remember(isRu, chipText) {
        if (isRu) "Выбор SIM: $chipText" else "Select SIM: $chipText"
    }

    Box {
        Row(
            modifier = Modifier
                .defaultMinSize(
                    minWidth = PharosSpacing.minTouchTarget,
                    minHeight = PharosSpacing.minTouchTarget
                )
                .clip(RoundedCornerShape(PharosCornerRadius.pill))
                .background(PharosTheme.colors.accentSoft)
                .clickable(
                    role = Role.Button,
                    onClick = { expanded = true }
                )
                .semantics { contentDescription = simChipContentDescription }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.SimCard,
                contentDescription = null,
                tint = PharosTheme.colors.accentInk,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = chipText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = PharosTheme.colors.accentInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            simAccounts.forEachIndexed { index, account ->
                val isSelected = index == safeIndex
                val accountName = account.label.removePrefix("SIM").trim().ifEmpty { (index + 1).toString() }
                DropdownMenuItem(
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget),
                    text = {
                        Text(
                            text = stringResource(R.string.keypad_sim_label, accountName),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectSimIndex(index)
                    }
                )
            }
        }
    }
}

internal fun sanitizeKeypadDialHint(rawHint: String, isRu: Boolean = false): String {
    val cleaned = rawHint
        .replace(DIAL_HINT_TECH_SUFFIX_REGEX, "")
        .replace(DIAL_HINT_TECH_WORD_REGEX, "")
        .replace(COLLAPSE_WHITESPACE_REGEX, " ")
        .trim()
        .trimEnd(',', '.', ';', ':')
        .trim()
    if (cleaned.isNotEmpty()) return cleaned
    return if (isRu) "Введите номер или имя" else "Enter a number or name"
}

internal fun resolveKeypadLongPressAction(primary: Char): KeypadLongPressAction? = when (primary) {
    '0' -> KeypadLongPressAction.AppendChar('+')
    in '1'..'9' -> KeypadLongPressAction.TriggerSpeedDial(primary - '0')
    else -> null
}

internal fun formatKeypadDisplay(dialInput: String): String {
    val trimmed = dialInput.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith('*') || trimmed.startsWith('#') || trimmed.contains('*') || trimmed.contains('#')) {
        return trimmed
    }
    val digits = PhoneNormalizer.searchableDigits(trimmed)
    val isPartialRuTrunk = !trimmed.startsWith('+') &&
        digits.startsWith('8') &&
        !digits.startsWith("810") &&
        digits.length in 7..10
    if (isPartialRuTrunk) {
        return trimmed
    }
    return PhoneNormalizer.format(trimmed)
}

internal fun normalizeRuKeypadPrefixDigits(raw: String): String? {
    val trimmed = PhoneNormalizer.stripExtension(raw).trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith('*') || trimmed.startsWith('#') || trimmed.contains('*') || trimmed.contains('#')) {
        return null
    }
    if (trimmed.any(Char::isLetter)) return null
    val hasLeadingPlus = trimmed.startsWith('+')
    val digits = PhoneNormalizer.searchableDigits(trimmed)
    if (digits.isEmpty()) return null
    if (!hasLeadingPlus && digits.startsWith("810")) return null
    return when {
        hasLeadingPlus && digits == "7" -> "7"
        digits.length == 10 && !hasLeadingPlus && digits[0] in RU_NSN_FIRST_DIGITS && digits[0] != '8' ->
            "7$digits"
        digits.length in 2..11 && digits[0] == '7' && digits[1] in RU_NSN_FIRST_DIGITS ->
            digits
        digits.length in 2..11 && digits[0] == '8' && !hasLeadingPlus && digits[1] in RU_NSN_FIRST_DIGITS ->
            "7${digits.substring(1)}"
        else -> null
    }
}

internal fun matchesKeypadRuPhoneEquivalent(phone: String, query: String): Boolean {
    val trimmedQuery = query.trim()
    if (trimmedQuery.isEmpty() || phone.isBlank() || trimmedQuery.any(Char::isLetter)) return false
    val canonicalQuery = normalizeRuKeypadPrefixDigits(trimmedQuery)
    val canonicalPhone = normalizeRuKeypadPrefixDigits(phone)
    if (canonicalQuery != null && canonicalPhone != null && canonicalPhone.startsWith(canonicalQuery)) {
        return true
    }
    val queryDigits = PhoneNormalizer.searchableDigits(trimmedQuery)
    if (queryDigits.isEmpty()) return false
    if (trimmedQuery.startsWith('+')) {
        val normalizedPhone = PhoneNormalizer.normalize(phone)
        val compactQuery = "+$queryDigits"
        return normalizedPhone != null && normalizedPhone.startsWith(compactQuery)
    }
    val phoneDigits = PhoneNormalizer.searchableDigits(phone)
    return phoneDigits.contains(queryDigits)
}

internal fun resolveKeypadSuggestions(
    dialInput: String,
    t9Matches: List<T9ContactResult>,
    contacts: List<DialerContactInfo>,
    limit: Int = DialerT9Engine.DEFAULT_LIMIT
): List<T9ContactResult> {
    if (dialInput.isBlank() || limit <= 0) return emptyList()
    val trimmed = dialInput.trim()
    val boundedBase = if (t9Matches.size <= limit) t9Matches else t9Matches.take(limit)
    val canonicalQuery = normalizeRuKeypadPrefixDigits(trimmed)
    if (canonicalQuery == null || boundedBase.size >= limit || contacts.isEmpty()) {
        return boundedBase
    }

    val existingContactIds = HashSet<Long>(boundedBase.size)
    for (item in boundedBase) {
        existingContactIds.add(item.contact.contactId)
    }

    val supplemental = ArrayList<T9ContactResult>()
    for (contact in contacts) {
        if (contact.contactId in existingContactIds) continue
        var bestPhone = ""
        var bestScore = 0
        for (phone in contact.phones) {
            val canonicalPhone = normalizeRuKeypadPrefixDigits(phone) ?: continue
            if (!canonicalPhone.startsWith(canonicalQuery)) continue
            val score = if (canonicalQuery.length == canonicalPhone.length) {
                SCORE_RU_EQUIVALENT_EXACT
            } else {
                val bonus = minOf(
                    MAX_RU_PREFIX_BONUS,
                    (canonicalQuery.length * MAX_RU_PREFIX_BONUS) / canonicalPhone.length
                )
                SCORE_RU_EQUIVALENT_PREFIX + bonus
            }
            if (score > bestScore) {
                bestScore = score
                bestPhone = phone
            }
        }
        if (bestScore > 0) {
            supplemental.add(
                T9ContactResult(
                    contact = contact,
                    matchedPhone = bestPhone,
                    score = bestScore,
                    highlightRanges = emptyList()
                )
            )
        }
    }

    if (supplemental.isEmpty()) return boundedBase
    supplemental.sortWith(
        compareByDescending<T9ContactResult> { it.score }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.contact.displayName }
    )
    return (boundedBase + supplemental).take(limit)
}

internal fun buildKeypadSuggestionKeys(results: List<T9ContactResult>): List<String> {
    if (results.isEmpty()) return emptyList()
    val seen = HashMap<String, Int>(results.size)
    return results.map { item ->
        val base = "keypad_${item.contact.contactId}_${item.matchedPhone}"
        val occurrence = seen.getOrDefault(base, 0)
        seen[base] = occurrence + 1
        if (occurrence == 0) base else "${base}_dup$occurrence"
    }
}

internal fun findKeypadPhoneHighlightRanges(
    formattedPhone: String,
    dialInput: String
): List<IntRange> {
    if (formattedPhone.isEmpty() || dialInput.isBlank()) return emptyList()
    val trimmedInput = dialInput.trim()
    val queryDigits = PhoneNormalizer.searchableDigits(trimmedInput)
    if (queryDigits.isEmpty()) return emptyList()

    val digitPositions = ArrayList<Int>(formattedPhone.length)
    val phoneDigitsBuilder = StringBuilder(formattedPhone.length)
    for (index in formattedPhone.indices) {
        val ch = formattedPhone[index]
        if (ch in '0'..'9') {
            digitPositions.add(index)
            phoneDigitsBuilder.append(ch)
        }
    }
    if (digitPositions.isEmpty()) return emptyList()
    val phoneDigits = phoneDigitsBuilder.toString()

    val canonicalQuery = normalizeRuKeypadPrefixDigits(trimmedInput)
    val canonicalPhone = normalizeRuKeypadPrefixDigits(formattedPhone)
    if (canonicalQuery != null && canonicalPhone != null && canonicalPhone.startsWith(canonicalQuery)) {
        val syntheticLeadingSeven = phoneDigits.length == 10 &&
            canonicalPhone.length == 11 &&
            phoneDigits[0] != '7' &&
            phoneDigits[0] != '8'
        val matchedDigitsCount = if (syntheticLeadingSeven) {
            (canonicalQuery.length - 1).coerceIn(0, digitPositions.size)
        } else {
            canonicalQuery.length.coerceAtMost(digitPositions.size)
        }
        if (matchedDigitsCount > 0) {
            val includePlus = !syntheticLeadingSeven &&
                digitPositions[0] == 1 &&
                formattedPhone[0] == '+'
            return buildContiguousHighlightRanges(
                digitPositions = digitPositions,
                startDigitIndex = 0,
                count = matchedDigitsCount,
                includeLeadingPlus = includePlus
            )
        }
    }

    if (trimmedInput.startsWith('+')) {
        if (!formattedPhone.trimStart().startsWith('+') || !phoneDigits.startsWith(queryDigits)) {
            return emptyList()
        }
        val includePlus = digitPositions[0] > 0 && formattedPhone[digitPositions[0] - 1] == '+'
        return buildContiguousHighlightRanges(
            digitPositions = digitPositions,
            startDigitIndex = 0,
            count = queryDigits.length,
            includeLeadingPlus = includePlus
        )
    }

    val startIndex = phoneDigits.indexOf(queryDigits)
    if (startIndex < 0) return emptyList()
    return buildContiguousHighlightRanges(
        digitPositions = digitPositions,
        startDigitIndex = startIndex,
        count = queryDigits.length,
        includeLeadingPlus = false
    )
}

private fun buildContiguousHighlightRanges(
    digitPositions: List<Int>,
    startDigitIndex: Int,
    count: Int,
    includeLeadingPlus: Boolean
): List<IntRange> {
    if (count <= 0 || startDigitIndex < 0 || startDigitIndex + count > digitPositions.size) {
        return emptyList()
    }
    val ranges = ArrayList<IntRange>(4)
    val firstPos = digitPositions[startDigitIndex]
    var runStart = if (includeLeadingPlus && startDigitIndex == 0 && firstPos > 0) {
        firstPos - 1
    } else {
        firstPos
    }
    var runEnd = firstPos
    for (offset in 1 until count) {
        val pos = digitPositions[startDigitIndex + offset]
        if (pos == runEnd + 1) {
            runEnd = pos
        } else {
            ranges.add(runStart..runEnd)
            runStart = pos
            runEnd = pos
        }
    }
    ranges.add(runStart..runEnd)
    return ranges
}

private fun tryAcquireActionCooldown(
    lastActionTimeMs: MutableLongState,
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

private fun buildKeypadKeyContentDescription(
    key: KeypadKey,
    hasSpeedDial: Boolean,
    isRu: Boolean,
    speedDialLabel: String
): String = buildString {
    append(key.primary)
    when {
        key.isVoicemailKey -> append(if (isRu) ", голосовая почта" else ", voicemail")
        key.longPressAppend == '+' -> append(if (isRu) ", плюс" else ", plus")
        key.primary == '*' -> append(if (isRu) ", звёздочка" else ", star")
        key.primary == '#' -> append(if (isRu) ", решётка" else ", hash")
        else -> {
            if (key.latinLetters.isNotEmpty()) {
                append(", ")
                append(key.latinLetters)
            }
            if (key.cyrillicLetters.isNotEmpty()) {
                append(", ")
                append(key.cyrillicLetters)
            }
        }
    }
    if (hasSpeedDial) {
        append(", ")
        append(speedDialLabel)
    }
}

private fun dialDisplayFontSize(length: Int): TextUnit = when {
    length <= 12 -> 32.sp
    length <= 15 -> 28.sp
    length <= 18 -> 24.sp
    else -> 20.sp
}

private fun buildHighlightedText(
    text: String,
    ranges: List<IntRange>,
    highlightBg: Color,
    highlightFg: Color
): AnnotatedString {
    if (text.isEmpty() || ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        val style = SpanStyle(
            background = highlightBg,
            color = highlightFg,
            fontWeight = FontWeight.SemiBold
        )
        for (range in ranges) {
            val start = range.first.coerceAtLeast(0)
            val endExclusive = (range.last + 1).coerceAtMost(text.length)
            if (start < endExclusive) {
                addStyle(style = style, start = start, end = endExclusive)
            }
        }
    }
}
