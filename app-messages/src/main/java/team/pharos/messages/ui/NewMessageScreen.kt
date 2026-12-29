package team.pharos.messages.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.messages.core.SimSlotInfo
import team.pharos.messages.core.SmsEncoding
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SmsSegmentInfo
import team.pharos.messages.data.SmsRepository

private const val MAX_RECIPIENT_LENGTH = SmsRepository.MAX_ADDRESS_LENGTH
private const val MAX_MESSAGE_BODY_LENGTH = SmsRepository.MAX_MESSAGE_BODY_LENGTH
private const val DRAFT_LOAD_DEBOUNCE_MS = 280L
private const val DRAFT_SAVE_DEBOUNCE_MS = 320L
private const val ACTION_COOLDOWN_MS = 600L
private const val SEND_PENDING_TIMEOUT_MS = 800L
private const val NOTICE_BG_ALPHA = 0.10f
private const val NOTICE_BORDER_ALPHA = 0.24f
private const val HAIRLINE_BORDER_WIDTH = 0.5f

private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val SurfaceCardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.pill)
private val ComposerShape = RoundedCornerShape(PharosCornerRadius.sheet)
private val SuggestionAvatarSize = 38.dp
private val SuggestionsMaxHeight = 280.dp
private val SimIconSize = 16.dp
private val SimChipMinHeight = 44.dp
private val NoticeIconSize = 18.dp
private val SendSpinnerSize = 20.dp
private val SendButtonSize = 48.dp

/**
 * Full-screen composer for starting a new SMS conversation.
 *
 * Provides local contact suggestions, automatic draft restore/save without overwriting
 * pre-filled content, dual-SIM selection, and live GSM-7/UCS-2 segment metrics.
 */
@Composable
fun NewMessageScreen(
    uiState: MessagesUiState,
    initialPhone: String = "",
    initialBody: String = "",
    onBack: () -> Unit,
    onQueryContacts: (String) -> Unit,
    onSaveDraft: (String, String) -> Unit,
    onLoadDraft: (String, (String, Int) -> Unit) -> Unit,
    onSelectSim: (Int) -> Unit,
    onSend: (recipient: String, body: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isRu = remember(configuration) {
        val locale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0]
        }
        locale.language.equals("ru", ignoreCase = true)
    }

    var recipient by rememberSaveable(initialPhone) {
        mutableStateOf(initialPhone.take(MAX_RECIPIENT_LENGTH))
    }
    var body by rememberSaveable(initialBody) {
        mutableStateOf(initialBody.take(MAX_MESSAGE_BODY_LENGTH))
    }
    var hasPreservedInitialBody by rememberSaveable(initialBody) {
        mutableStateOf(initialBody.isNotBlank())
    }
    var hasUserEditedBody by rememberSaveable(initialBody) { mutableStateOf(false) }
    var lastDraftLoadedRecipient by rememberSaveable { mutableStateOf("") }
    var suppressSuggestions by rememberSaveable { mutableStateOf(false) }
    var sendPending by remember { mutableStateOf(false) }
    var lastSendClickAt by remember { mutableLongStateOf(0L) }
    var lastBackClickAt by remember { mutableLongStateOf(0L) }
    var lastSelectSuggestionAt by remember { mutableLongStateOf(0L) }
    var lastPersistedDraftKey by remember { mutableStateOf("") }

    val segmentInfo = remember(body) { SmsSegmentCalculator.calculate(body) }
    val trimmedRecipient = remember(recipient) { recipient.trim() }
    val hasValidRecipient = remember(trimmedRecipient) {
        SmsRepository.parseSendRecipients(trimmedRecipient).isNotEmpty()
    }
    val isBusyOrSending = uiState.isBusy || sendPending
    val canSend = hasValidRecipient &&
        SmsRepository.isValidSendBody(body) &&
        uiState.hasSendSmsPermission &&
        !isBusyOrSending

    val latestRecipient by rememberUpdatedState(trimmedRecipient)
    val latestBody by rememberUpdatedState(body)
    val latestHasPreservedInitial by rememberUpdatedState(hasPreservedInitialBody)
    val latestHasUserEditedBody by rememberUpdatedState(hasUserEditedBody)
    val latestSimSlots by rememberUpdatedState(uiState.simSlots)
    val latestIsBusyOrSending by rememberUpdatedState(isBusyOrSending)
    val latestOnSaveDraft by rememberUpdatedState(onSaveDraft)
    val latestOnSelectSim by rememberUpdatedState(onSelectSim)

    val persistDraftIfSafe: (String, String) -> Unit = { target, content ->
        val cleanTarget = target.trim()
        if (cleanTarget.isNotEmpty() &&
            !latestIsBusyOrSending &&
            (content.isNotBlank() || latestHasUserEditedBody)
        ) {
            val draftKey = "$cleanTarget\u0000$content"
            if (draftKey != lastPersistedDraftKey) {
                lastPersistedDraftKey = draftKey
                latestOnSaveDraft(cleanTarget, content)
            }
        }
    }

    val handleBack: () -> Unit = {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackClickAt >= ACTION_COOLDOWN_MS) {
            lastBackClickAt = now
            haptics.tick()
            focusManager.clearFocus()
            keyboardController?.hide()
            persistDraftIfSafe(trimmedRecipient, body)
            onBack()
        }
    }

    val handleSend: () -> Unit = {
        val now = SystemClock.elapsedRealtime()
        if (canSend && now - lastSendClickAt >= ACTION_COOLDOWN_MS) {
            lastSendClickAt = now
            sendPending = true
            haptics.confirm()
            focusManager.clearFocus()
            keyboardController?.hide()
            onSend(trimmedRecipient, body)
        }
    }

    BackHandler(onBack = handleBack)

    LaunchedEffect(sendPending, uiState.isBusy) {
        if (sendPending && !uiState.isBusy) {
            delay(SEND_PENDING_TIMEOUT_MS)
            sendPending = false
        }
    }

    // Debounced auto-save so typing does not spam Room writes on every keystroke.
    LaunchedEffect(trimmedRecipient, body, hasUserEditedBody, isBusyOrSending) {
        if (trimmedRecipient.isEmpty() || isBusyOrSending) return@LaunchedEffect
        if (body.isBlank() && !hasUserEditedBody) return@LaunchedEffect
        delay(DRAFT_SAVE_DEBOUNCE_MS)
        persistDraftIfSafe(trimmedRecipient, body)
    }

    // Flush unsaved draft when leaving the screen without sending.
    DisposableEffect(Unit) {
        onDispose {
            persistDraftIfSafe(latestRecipient, latestBody)
        }
    }

    // Restore saved draft when a valid recipient is present, never clobbering initialBody or a newer recipient.
    LaunchedEffect(trimmedRecipient) {
        val targetRecipient = trimmedRecipient
        if (!isLikelyValidRecipient(targetRecipient)) return@LaunchedEffect
        if (targetRecipient.equals(lastDraftLoadedRecipient, ignoreCase = true)) {
            return@LaunchedEffect
        }
        if (latestHasPreservedInitial && latestBody.isNotBlank()) {
            lastDraftLoadedRecipient = targetRecipient
            return@LaunchedEffect
        }
        delay(DRAFT_LOAD_DEBOUNCE_MS)
        if (!latestRecipient.equals(targetRecipient, ignoreCase = true)) return@LaunchedEffect
        lastDraftLoadedRecipient = targetRecipient
        onLoadDraft(targetRecipient) { draftBody, draftSimId ->
            if (!latestRecipient.equals(targetRecipient, ignoreCase = true)) return@onLoadDraft
            if (latestIsBusyOrSending) return@onLoadDraft
            if (!latestHasPreservedInitial &&
                !latestHasUserEditedBody &&
                latestBody.isBlank() &&
                draftBody.isNotBlank()
            ) {
                lastPersistedDraftKey = "$targetRecipient\u0000$draftBody"
                body = draftBody
            }
            if (draftSimId >= 0 && latestSimSlots.any { it.subscriptionId == draftSimId }) {
                latestOnSelectSim(draftSimId)
            }
        }
    }

    val showSuggestions = !suppressSuggestions && uiState.contactSuggestions.isNotEmpty()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            PharosTopBar(
                title = newMsgText(isRu, en = "New message", ru = "Новое сообщение"),
                onBack = handleBack,
                backContentDescription = newMsgText(isRu, en = "Back", ru = "Назад"),
                showBottomHairline = true
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .consumeWindowInsets(
                    WindowInsets(top = innerPadding.calculateTopPadding())
                )
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Scrollable upper section: recipient field, contact suggestions, notices.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Spacer(modifier = Modifier.height(PharosSpacing.xxs))

                RecipientField(
                    value = recipient,
                    isRu = isRu,
                    onValueChange = { raw ->
                        val next = raw.take(MAX_RECIPIENT_LENGTH)
                        recipient = next
                        suppressSuggestions = false
                        if (next.trim() != trimmedRecipient) {
                            lastDraftLoadedRecipient = ""
                        }
                        onQueryContacts(next)
                    },
                    onClear = {
                        haptics.tick()
                        recipient = ""
                        suppressSuggestions = false
                        lastDraftLoadedRecipient = ""
                        onQueryContacts("")
                    }
                )

                AnimatedVisibility(
                    visible = showSuggestions,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    ContactSuggestionsCard(
                        suggestions = uiState.contactSuggestions,
                        isRu = isRu,
                        onScrollStart = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                        onSelect = { suggestion ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastSelectSuggestionAt >= ACTION_COOLDOWN_MS) {
                                lastSelectSuggestionAt = now
                                haptics.tick()
                                val chosen = suggestion.phoneNumber.trim().take(MAX_RECIPIENT_LENGTH)
                                recipient = chosen
                                suppressSuggestions = true
                                lastDraftLoadedRecipient = ""
                                onQueryContacts("")
                                if (body.isNotBlank()) {
                                    persistDraftIfSafe(chosen, body)
                                }
                            }
                        }
                    )
                }

                if (!uiState.isDefaultSmsApp) {
                    InlineNoticeBanner(
                        icon = Icons.Rounded.Info,
                        tint = PharosTheme.colors.warning,
                        text = newMsgText(
                            isRu,
                            en = "Set PharosMessages as your default SMS app to save sent messages to device history and enable incoming filters.",
                            ru = "Назначьте PharosMessages приложением SMS по умолчанию, чтобы сохранять отправленные в историю и фильтровать входящие."
                        )
                    )
                }

                if (!uiState.hasSendSmsPermission) {
                    InlineNoticeBanner(
                        icon = Icons.Rounded.WarningAmber,
                        tint = PharosTheme.colors.danger,
                        text = newMsgText(
                            isRu,
                            en = "SMS permission is required to send messages.",
                            ru = "Для отправки сообщений требуется разрешение на SMS."
                        )
                    )
                }
            }

            // Docked bottom composer area: dual-SIM selector, segment meter, input & Send.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                border = BorderStroke(
                    width = HAIRLINE_BORDER_WIDTH.dp,
                    color = PharosTheme.colors.hairline
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = PharosSpacing.screenHorizontal,
                            vertical = PharosSpacing.sm
                        ),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    if (uiState.simSlots.size >= 2) {
                        SimSelectorRow(
                            slots = uiState.simSlots,
                            selectedSubscriptionId = uiState.selectedSubscriptionId,
                            onSelectSim = { subId ->
                                haptics.tick()
                                onSelectSim(subId)
                            }
                        )
                    }

                    SmsSegmentIndicator(
                        segmentInfo = segmentInfo,
                        isRu = isRu
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        OutlinedTextField(
                            value = body,
                            onValueChange = { raw ->
                                val next = raw.take(MAX_MESSAGE_BODY_LENGTH)
                                body = next
                                hasUserEditedBody = true
                                if (next.isBlank()) {
                                    hasPreservedInitialBody = false
                                }
                            },
                            placeholder = {
                                Text(
                                    text = newMsgText(
                                        isRu,
                                        en = "Write a message",
                                        ru = "Текст сообщения"
                                    ),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            },
                            minLines = 1,
                            maxLines = 5,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                imeAction = ImeAction.Default
                            ),
                            shape = ComposerShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = PharosTheme.colors.surfaceSubtle,
                                unfocusedContainerColor = PharosTheme.colors.surfaceSubtle,
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = PharosTheme.colors.hairline
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        FilledIconButton(
                            onClick = handleSend,
                            enabled = canSend,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = PharosTheme.colors.surfaceSubtle,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.size(SendButtonSize)
                        ) {
                            if (isBusyOrSending) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(SendSpinnerSize),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = newMsgText(
                                        isRu,
                                        en = "Send message",
                                        ru = "Отправить сообщение"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipientField(
    value: String,
    isRu: Boolean,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = {
            Text(newMsgText(isRu, en = "Recipient", ru = "Получатель"))
        },
        placeholder = {
            Text(
                newMsgText(
                    isRu,
                    en = "Phone number or contact name",
                    ru = "Номер телефона или имя"
                )
            )
        },
        singleLine = true,
        textStyle = PharosTextStyles.tabularNumberBody,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Next
        ),
        keyboardActions = KeyboardActions.Default,
        shape = ControlShape,
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = newMsgText(isRu, en = "Clear recipient", ru = "Очистить"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ContactSuggestionsCard(
    suggestions: List<MessageContactSuggestion>,
    isRu: Boolean,
    onScrollStart: () -> Unit,
    onSelect: (MessageContactSuggestion) -> Unit
) {
    val listState = rememberLazyListState()
    val latestOnScrollStart by rememberUpdatedState(onScrollStart)
    val keyedSuggestions = remember(suggestions) {
        val seenKeys = HashMap<String, Int>(suggestions.size)
        suggestions.map { item ->
            val baseKey = "${item.displayName}_${item.phoneNumber}"
            val seen = seenKeys[baseKey] ?: 0
            seenKeys[baseKey] = seen + 1
            val stableKey = if (seen == 0) baseKey else "${baseKey}_$seen"
            stableKey to item
        }
    }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                latestOnScrollStart()
            }
        }
    }

    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HAIRLINE_BORDER_WIDTH.dp, PharosTheme.colors.hairline)
    } else {
        null
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = SuggestionsMaxHeight),
        shape = SurfaceCardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth()
        ) {
            itemsIndexed(
                items = keyedSuggestions,
                key = { _, pair -> pair.first },
                contentType = { _, _ -> "contact_suggestion" }
            ) { index, (_, suggestion) ->
                val formattedNumber = remember(suggestion.phoneNumber) {
                    SmsRepository.formatDisplayAddress(suggestion.phoneNumber).trim()
                }
                val cleanName = remember(suggestion.displayName) {
                    SmsRepository.sanitizeMmsDisplayText(suggestion.displayName).trim()
                }
                val distinctName = remember(cleanName, suggestion.phoneNumber, formattedNumber) {
                    if (cleanName.isEmpty()) {
                        null
                    } else if (formattedNumber.isEmpty()) {
                        cleanName
                    } else {
                        val nameKey = SmsRepository.canonicalAddressKey(cleanName)
                        val numberKey = SmsRepository.canonicalAddressKey(formattedNumber)
                        val duplicatesNumber = cleanName.equals(formattedNumber, ignoreCase = true) ||
                            cleanName.equals(suggestion.phoneNumber.trim(), ignoreCase = true) ||
                            (nameKey.isNotEmpty() && nameKey == numberKey)
                        if (duplicatesNumber) null else cleanName
                    }
                }
                val primaryLabel = distinctName
                    ?: formattedNumber.takeIf { it.isNotEmpty() }
                    ?: cleanName.takeIf { it.isNotEmpty() }
                    ?: newMsgText(isRu, en = "Unknown sender", ru = "Неизвестный номер")
                val secondaryNumber = if (distinctName != null && formattedNumber.isNotEmpty()) {
                    formattedNumber
                } else {
                    null
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
                        .clickable(role = Role.Button) { onSelect(suggestion) }
                        .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PharosAvatar(
                        name = primaryLabel,
                        size = SuggestionAvatarSize
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.sm))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = primaryLabel,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (secondaryNumber != null) {
                            Text(
                                text = secondaryNumber,
                                style = PharosTextStyles.tabularNumberBody,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (index < suggestions.lastIndex) {
                    PharosInsetDivider(startIndent = PharosSpacing.md + SuggestionAvatarSize + PharosSpacing.sm)
                }
            }
        }
    }
}

@Composable
private fun SimSelectorRow(
    slots: List<SimSlotInfo>,
    selectedSubscriptionId: Int,
    onSelectSim: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        slots.forEach { slot ->
            val isSelected = slot.subscriptionId == selectedSubscriptionId ||
                (selectedSubscriptionId < 0 && slot.isDefault)
            val containerColor = if (isSelected) {
                PharosTheme.colors.accentSoft
            } else {
                PharosTheme.colors.surfaceSubtle
            }
            val contentColor = if (isSelected) {
                PharosTheme.colors.accentInk
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            val border = if (isSelected) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
            } else {
                BorderStroke(HAIRLINE_BORDER_WIDTH.dp, PharosTheme.colors.hairline)
            }
            val simLabel = remember(slot) { buildSimChipLabel(slot) }

            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = SimChipMinHeight)
                    .clip(ChipShape)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelectSim(slot.subscriptionId) }
                    ),
                shape = ChipShape,
                color = containerColor,
                contentColor = contentColor,
                border = border
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SimCard,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(SimIconSize)
                    )
                    Text(
                        text = simLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun SmsSegmentIndicator(
    segmentInfo: SmsSegmentInfo,
    isRu: Boolean
) {
    val metrics = remember(segmentInfo, isRu) {
        val encodingLabel = when (segmentInfo.encoding) {
            SmsEncoding.GSM_7 -> "GSM-7"
            SmsEncoding.UCS_2 -> "UCS-2"
        }
        val remainingText = if (isRu) {
            "ост. ${segmentInfo.remainingInSegment}"
        } else {
            "${segmentInfo.remainingInSegment} left"
        }
        val segmentText = if (segmentInfo.segments == 0) {
            if (isRu) "0 частей" else "0 segments"
        } else if (isRu) {
            "${segmentInfo.segments} ${russianSegmentWord(segmentInfo.segments)}"
        } else {
            if (segmentInfo.segments == 1) "1 segment" else "${segmentInfo.segments} segments"
        }
        encodingLabel to "$remainingText · $segmentText"
    }
    val encodingLabel = metrics.first
    val summaryText = metrics.second
    val tint = when {
        segmentInfo.segments > 1 -> PharosTheme.colors.warning
        segmentInfo.encoding == SmsEncoding.UCS_2 -> PharosTheme.colors.warning
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .background(
                    if (segmentInfo.encoding == SmsEncoding.UCS_2) {
                        PharosTheme.colors.warning.copy(alpha = NOTICE_BG_ALPHA)
                    } else {
                        PharosTheme.colors.surfaceSubtle
                    }
                )
                .padding(horizontal = PharosSpacing.xs, vertical = 2.dp)
        ) {
            Text(
                text = encodingLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = tint,
                maxLines = 1,
                softWrap = false
            )
        }

        Text(
            text = summaryText,
            style = PharosTextStyles.tabularNumberCaption,
            color = tint,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun InlineNoticeBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    text: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = ControlShape,
        color = tint.copy(alpha = NOTICE_BG_ALPHA),
        border = BorderStroke(HAIRLINE_BORDER_WIDTH.dp, tint.copy(alpha = NOTICE_BORDER_ALPHA))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(NoticeIconSize)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun buildSimChipLabel(slot: SimSlotInfo): String {
    val indexLabel = "SIM ${slot.slotIndex + 1}"
    val detail = slot.displayName.trim().ifBlank { slot.carrierName.trim() }
    return if (detail.isEmpty() || detail.equals(indexLabel, ignoreCase = true)) {
        indexLabel
    } else {
        "$indexLabel · $detail"
    }
}

private fun isLikelyValidRecipient(value: String): Boolean =
    value.length >= 2 && value.any(Char::isLetterOrDigit)

private fun newMsgText(isRu: Boolean, en: String, ru: String): String =
    if (isRu) ru else en

private fun russianSegmentWord(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "частей"
        mod10 == 1 -> "часть"
        mod10 in 2..4 -> "части"
        else -> "частей"
    }
}
