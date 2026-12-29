package team.pharos.messages.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.PharosDeepLink
import team.pharos.interop.PharosInteropRouter
import team.pharos.messages.R
import team.pharos.messages.core.InspectedLink
import team.pharos.messages.core.LinkWarningFlag
import team.pharos.messages.core.MmsAttachmentItem
import team.pharos.messages.core.OtpMatch
import team.pharos.messages.core.SimSlotInfo
import team.pharos.messages.core.SmsDeliveryStatus
import team.pharos.messages.core.SmsDirection
import team.pharos.messages.core.SmsEncoding
import team.pharos.messages.core.SmsMessageItem
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SmsSegmentInfo
import team.pharos.messages.data.SmsRepository

private val BubbleCornerLarge = 18.dp
private val BubbleCornerTail = 4.dp
private val IncomingBubbleShape = RoundedCornerShape(
    topStart = BubbleCornerLarge,
    topEnd = BubbleCornerLarge,
    bottomEnd = BubbleCornerLarge,
    bottomStart = BubbleCornerTail,
)
private val OutgoingBubbleShape = RoundedCornerShape(
    topStart = BubbleCornerLarge,
    topEnd = BubbleCornerLarge,
    bottomStart = BubbleCornerLarge,
    bottomEnd = BubbleCornerTail,
)
private val LinkChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val HairlineWidth = 0.75.dp
private val BubbleMaxWidth = 308.dp
private val CompactChipMinHeight = 44.dp
private const val MULTIPART_WARNING_THRESHOLD = 3
private const val ACTION_COOLDOWN_MS = 600L
private const val RETRY_COOLDOWN_MS = 800L
private const val EMPTY_STATE_GRACE_MS = 1_200L
private const val MAX_CALENDAR_EVENT_TITLE_LENGTH = 80
private const val MAX_NOTE_BODY_LENGTH = 1_000
private const val TABULAR_NUMBERS = "tnum"
private val WHITESPACE_REGEX = Regex("\\s+")

@Immutable
private data class ConversationDateFormatters(
    val timeFormatter: DateTimeFormatter,
    val dateFormatter: DateTimeFormatter
)

@Immutable
private data class PreparedMessageItem(
    val stableKey: String,
    val contentType: String,
    val message: SmsMessageItem,
    val showDateHeader: Boolean,
    val dateLabel: String,
    val formattedTime: String
)

private val ConversationFormatterCache = ConcurrentHashMap<Locale, ConversationDateFormatters>()

private fun cachedConversationFormatters(locale: Locale): ConversationDateFormatters =
    ConversationFormatterCache.getOrPut(locale) {
        ConversationDateFormatters(
            timeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale),
            dateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)
        )
    }

@Composable
fun ConversationDetailScreen(
    uiState: MessagesUiState,
    onBack: () -> Unit,
    onComposerChange: (String) -> Unit,
    onSend: () -> Unit,
    onRetryMessage: (SmsMessageItem) -> Unit,
    onSelectSim: (Int) -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleArchive: () -> Unit,
    onBlockSender: () -> Unit,
    onDeleteThread: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onShowMessage: (String) -> Unit = {},
    onOpenAttachment: (MmsAttachmentItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val haptics = rememberPharosHaptics()
    val locale = remember(configuration) {
        if (configuration.locales.isEmpty) Locale.getDefault() else configuration.locales[0]
    }
    val strings = rememberConversationStrings(locale)
    val activeThread = remember(uiState.threads, uiState.activeThreadId, uiState.activeThreadAddress) {
        val activeId = uiState.activeThreadId
        val activeAddressKey = SmsRepository.canonicalAddressKey(uiState.activeThreadAddress)
        uiState.threads.firstOrNull { thread ->
            (activeId != null && (thread.threadId == activeId || activeId in thread.allThreadIds)) ||
                (activeAddressKey.isNotEmpty() && SmsRepository.canonicalAddressKey(thread.address) == activeAddressKey)
        }
    }
    val threadAddress = remember(uiState.activeThreadAddress, activeThread?.address) {
        uiState.activeThreadAddress.trim().ifEmpty {
            activeThread?.address?.trim().orEmpty()
        }
    }
    val formattedAddress = remember(threadAddress) {
        if (threadAddress.isEmpty()) {
            ""
        } else {
            SmsRepository.formatDisplayAddress(threadAddress).trim()
        }
    }
    val hasSingleDialableAddress = remember(threadAddress, formattedAddress) {
        formattedAddress.isNotEmpty() && !SmsRepository.isMultiRecipientAddress(threadAddress)
    }
    val displayName = remember(uiState.activeThreadDisplayName, activeThread?.displayName) {
        uiState.activeThreadDisplayName
            ?.let(SmsRepository::sanitizeMmsDisplayText)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: activeThread?.displayName
                ?.let(SmsRepository::sanitizeMmsDisplayText)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
    }
    val distinctContactName = remember(displayName, threadAddress, formattedAddress) {
        if (displayName == null) {
            null
        } else if (formattedAddress.isEmpty()) {
            displayName
        } else {
            val nameKey = SmsRepository.canonicalAddressKey(displayName)
            val addressKey = SmsRepository.canonicalAddressKey(formattedAddress)
            val duplicatesAddress = displayName.equals(formattedAddress, ignoreCase = true) ||
                displayName.equals(threadAddress, ignoreCase = true) ||
                (nameKey.isNotEmpty() && nameKey == addressKey)
            if (duplicatesAddress) null else displayName
        }
    }
    val threadTitle = distinctContactName
        ?: formattedAddress.takeIf { it.isNotEmpty() }
        ?: displayName
        ?: strings.conversationFallbackTitle
    val threadSubtitle = if (distinctContactName != null && formattedAddress.isNotEmpty()) {
        formattedAddress
    } else {
        null
    }

    val saveAsNoteLabel = stringResource(R.string.detail_save_as_note_action)
    val createCalendarEventLabel = stringResource(R.string.detail_create_calendar_event_action)
    val calendarNotInstalledMessage = stringResource(R.string.detail_calendar_not_installed)
    val notesNotInstalledMessage = stringResource(R.string.detail_notes_not_installed)
    val callActionLabel = stringResource(R.string.action_call)
    val openContactActionLabel = stringResource(
        if (distinctContactName != null) R.string.detail_contact_action else R.string.detail_add_contact_action
    )
    val formatters = remember(locale) { cachedConversationFormatters(locale) }
    val zone = remember(configuration) { ZoneId.systemDefault() }
    val listState = rememberLazyListState()

    val isPinned = activeThread?.isPinned == true
    val isMuted = activeThread?.isMuted == true
    val isArchived = activeThread?.isArchived == true

    val latestIncomingOtp = remember(uiState.activeMessages) {
        uiState.activeMessages
            .lastOrNull { it.direction == SmsDirection.INCOMING }
            ?.otpMatch
    }

    val threadKey = remember(uiState.activeThreadAddress, uiState.activeThreadId) {
        uiState.activeThreadAddress.ifBlank { uiState.activeThreadId?.toString().orEmpty() }
    }
    val today = remember(zone, threadKey, uiState.activeMessages.size) {
        LocalDate.now(zone)
    }

    val preparedMessages = remember(uiState.activeMessages, formatters, zone, today, strings) {
        val messages = uiState.activeMessages
        val seenKeys = HashMap<String, Int>(messages.size)
        var previousDate: LocalDate? = null
        messages.map { message ->
            val ts = message.timestampMillis
            val dateTime = if (ts > 0L) Instant.ofEpochMilli(ts).atZone(zone) else null
            val currentDate = dateTime?.toLocalDate()
            var showDateHeader = false
            val dateLabel = if (currentDate != null) {
                if (currentDate != previousDate) {
                    showDateHeader = true
                    previousDate = currentDate
                    formatDayLabel(currentDate, today, formatters.dateFormatter, strings)
                } else {
                    ""
                }
            } else {
                ""
            }
            val formattedTime = if (dateTime != null) {
                formatters.timeFormatter.format(dateTime)
            } else {
                ""
            }
            val baseKey = if (message.id > 0L) {
                val kind = if (message.isMms) "mms" else "sms"
                "msg_${kind}_${message.direction.name}_${message.id}"
            } else {
                "tmp_${message.direction.name}_${message.timestampMillis}_${message.body.hashCode()}"
            }
            val seenCount = seenKeys[baseKey] ?: 0
            seenKeys[baseKey] = seenCount + 1
            val stableKey = if (seenCount == 0) baseKey else "${baseKey}_$seenCount"
            val contentType = when {
                message.direction == SmsDirection.OUTGOING && showDateHeader -> "out_header"
                message.direction == SmsDirection.OUTGOING -> "out"
                showDateHeader -> "in_header"
                else -> "in"
            }
            PreparedMessageItem(
                stableKey = stableKey,
                contentType = contentType,
                message = message,
                showDateHeader = showDateHeader,
                dateLabel = dateLabel,
                formattedTime = formattedTime
            )
        }
    }

    var overflowExpanded by remember { mutableStateOf(false) }
    var showBlockDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var linkToInspect by remember { mutableStateOf<InspectedLink?>(null) }
    var hasScrolledInitially by remember(threadKey) { mutableStateOf(false) }
    var lastAutoScrolledKey by remember(threadKey) { mutableStateOf<String?>(null) }
    var lastSendClickAt by remember { mutableLongStateOf(0L) }
    var lastCopyOtpAt by remember { mutableLongStateOf(0L) }
    var lastRetryAt by remember { mutableLongStateOf(0L) }
    var lastActionAt by remember { mutableLongStateOf(0L) }
    var sendPending by remember(threadKey) { mutableStateOf(false) }

    val expectInitialMessages = activeThread != null && activeThread.messageCount > 0
    var emptyGraceExpired by remember(threadKey) { mutableStateOf(false) }
    LaunchedEffect(threadKey, uiState.activeMessages.isEmpty(), expectInitialMessages) {
        if (uiState.activeMessages.isEmpty() && expectInitialMessages) {
            emptyGraceExpired = false
            delay(EMPTY_STATE_GRACE_MS)
            emptyGraceExpired = true
        } else {
            emptyGraceExpired = false
        }
    }

    LaunchedEffect(sendPending, uiState.isBusy) {
        if (sendPending && !uiState.isBusy) {
            delay(RETRY_COOLDOWN_MS)
            sendPending = false
        }
    }

    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                focusManager.clearFocus()
                keyboardController?.hide()
            }
        }
    }

    val isNearBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount
            if (total == 0) return@derivedStateOf true
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf true
            lastVisible >= (total - 2).coerceAtLeast(0)
        }
    }

    val lastItem = preparedMessages.lastOrNull()
    val lastMessageKey = lastItem?.stableKey
    val lastMessageDirection = lastItem?.message?.direction
    val messageCount = preparedMessages.size
    LaunchedEffect(threadKey, messageCount, lastMessageKey) {
        if (messageCount <= 0 || lastMessageKey == null) return@LaunchedEffect
        val targetIndex = messageCount - 1
        if (!hasScrolledInitially) {
            if (listState.layoutInfo.totalItemsCount == 0) {
                withFrameNanos { }
            }
            listState.scrollToItem(targetIndex)
            hasScrolledInitially = true
            lastAutoScrolledKey = lastMessageKey
        } else if (lastMessageKey != lastAutoScrolledKey &&
            (isNearBottom || lastMessageDirection == SmsDirection.OUTGOING)
        ) {
            listState.animateScrollToItem(targetIndex)
            lastAutoScrolledKey = lastMessageKey
        }
    }

    val runActionGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionAt >= ACTION_COOLDOWN_MS) {
            lastActionAt = now
            action()
        }
    }

    val handleBack: () -> Unit = {
        focusManager.clearFocus()
        keyboardController?.hide()
        onBack()
    }

    val selectedSim = remember(uiState.simSlots, uiState.selectedSubscriptionId) {
        uiState.simSlots.firstOrNull { it.subscriptionId == uiState.selectedSubscriptionId }
            ?: uiState.simSlots.firstOrNull { it.isDefault }
            ?: uiState.simSlots.firstOrNull()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PharosTopBar(
            title = threadTitle,
            subtitle = threadSubtitle,
            onBack = handleBack,
            backContentDescription = strings.back,
            showBottomHairline = true,
            titleContent = {
                Row(
                    modifier = Modifier.padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    PharosAvatar(name = threadTitle, size = 36.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = threadTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontFeatureSettings = TABULAR_NUMBERS
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (threadSubtitle != null) {
                            Text(
                                text = threadSubtitle,
                                style = PharosTextStyles.tabularNumberCaption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        if (hasSingleDialableAddress) {
                            runActionGuarded {
                                haptics.tick()
                                openDialer(context, threadAddress)
                            }
                        }
                    },
                    enabled = hasSingleDialableAddress,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = strings.call,
                        tint = if (hasSingleDialableAddress) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        }
                    )
                }

                if (distinctContactName != null && hasSingleDialableAddress) {
                    IconButton(
                        onClick = {
                            runActionGuarded {
                                haptics.tick()
                                PharosInteropRouter.open(
                                    context,
                                    PharosDeepLink.OpenContact(threadAddress)
                                )
                            }
                        },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = strings.openContact,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { overflowExpanded = true },
                        modifier = Modifier.size(PharosSpacing.minTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = strings.moreOptions,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    ConversationOverflowMenu(
                        expanded = overflowExpanded,
                        isPinned = isPinned,
                        isMuted = isMuted,
                        isArchived = isArchived,
                        strings = strings,
                        saveAsNoteLabel = saveAsNoteLabel,
                        createCalendarEventLabel = createCalendarEventLabel,
                        onDismiss = { overflowExpanded = false },
                        onTogglePin = {
                            overflowExpanded = false
                            haptics.tick()
                            onTogglePin()
                        },
                        onToggleMute = {
                            overflowExpanded = false
                            haptics.tick()
                            onToggleMute()
                        },
                        onToggleArchive = {
                            overflowExpanded = false
                            haptics.tick()
                            onToggleArchive()
                        },
                        onSaveAsNote = {
                            overflowExpanded = false
                            runActionGuarded {
                                haptics.tick()
                                val noteBody = uiState.activeMessages
                                    .asReversed()
                                    .asSequence()
                                    .map { it.body.trim() }
                                    .filter { it.isNotEmpty() }
                                    .take(5)
                                    .toList()
                                    .asReversed()
                                    .joinToString("\n")
                                    .take(MAX_NOTE_BODY_LENGTH)
                                val opened = PharosInteropRouter.createNote(
                                    context,
                                    title = threadTitle,
                                    body = noteBody,
                                    tags = "sms",
                                    label = "Message",
                                    contactRef = threadAddress.takeIf { it.isNotBlank() }
                                )
                                if (!opened) {
                                    onShowMessage(notesNotInstalledMessage)
                                }
                            }
                        },
                        onCreateCalendarEvent = {
                            overflowExpanded = false
                            runActionGuarded {
                                haptics.tick()
                                val latestBody = uiState.activeMessages
                                    .asReversed()
                                    .asSequence()
                                    .map { it.body.trim() }
                                    .firstOrNull { it.isNotEmpty() }
                                    .orEmpty()
                                val eventTitle = sanitizeCalendarEventTitle(latestBody, threadTitle)
                                val opened = PharosInteropRouter.createCalendarEvent(
                                    context,
                                    title = eventTitle,
                                    epochDay = LocalDate.now(zone).toEpochDay()
                                )
                                if (!opened) {
                                    onShowMessage(calendarNotInstalledMessage)
                                }
                            }
                        },
                        onRequestBlock = {
                            overflowExpanded = false
                            haptics.warning()
                            showBlockDialog = true
                        },
                        onRequestDelete = {
                            overflowExpanded = false
                            haptics.warning()
                            showDeleteDialog = true
                        }
                    )
                }
            }
        )

        AnimatedVisibility(
            visible = latestIncomingOtp != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            if (latestIncomingOtp != null) {
                OtpPinnedBanner(
                    otpMatch = latestIncomingOtp,
                    strings = strings,
                    onCopy = {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastCopyOtpAt >= ACTION_COOLDOWN_MS) {
                            lastCopyOtpAt = now
                            haptics.confirm()
                            onCopyOtp(latestIncomingOtp.code)
                        }
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = uiState.isGuestInspecting,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            GuestInspectingStrip()
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                preparedMessages.isEmpty() && (
                    uiState.isLoading ||
                        uiState.isBusy ||
                        (expectInitialMessages && !emptyGraceExpired)
                    ) -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                preparedMessages.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        PharosEmptyState(
                            icon = Icons.Rounded.Sms,
                            title = strings.emptyTitle,
                            description = strings.emptyDescription
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            horizontal = PharosSpacing.screenHorizontal,
                            vertical = PharosSpacing.sm
                        ),
                        verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                    ) {
                        itemsIndexed(
                            items = preparedMessages,
                            key = { _, item -> item.stableKey },
                            contentType = { _, item -> item.contentType }
                        ) { _, prepared ->
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (prepared.showDateHeader) {
                                    DateSeparator(label = prepared.dateLabel)
                                    Spacer(modifier = Modifier.height(PharosSpacing.xs))
                                }

                                MessageBubbleItem(
                                    message = prepared.message,
                                    formattedTime = prepared.formattedTime,
                                    canRetry = !uiState.isBusy,
                                    hasSenderAddress = hasSingleDialableAddress,
                                    strings = strings,
                                    createCalendarEventLabel = createCalendarEventLabel,
                                    saveAsNoteLabel = saveAsNoteLabel,
                                    callActionLabel = callActionLabel,
                                    openContactActionLabel = openContactActionLabel,
                                    onRetry = {
                                        val now = SystemClock.elapsedRealtime()
                                        if (!uiState.isBusy && now - lastRetryAt >= RETRY_COOLDOWN_MS) {
                                            lastRetryAt = now
                                            haptics.tick()
                                            onRetryMessage(prepared.message)
                                        }
                                    },
                                    onInspectLink = { link ->
                                        haptics.tick()
                                        linkToInspect = link
                                    },
                                    openAttachmentsOnlyInArca = uiState.openAttachmentsOnlyInArca,
                                    isGuestInspecting = uiState.isGuestInspecting,
                                    onOpenAttachment = { attachment ->
                                        runActionGuarded {
                                            haptics.tick()
                                            onOpenAttachment(attachment)
                                        }
                                    },
                                    onCreateCalendarEvent = {
                                        runActionGuarded {
                                            haptics.tick()
                                            val eventTitle = sanitizeCalendarEventTitle(prepared.message.body, threadTitle)
                                            val opened = PharosInteropRouter.createCalendarEvent(
                                                context,
                                                title = eventTitle,
                                                epochDay = LocalDate.now(zone).toEpochDay()
                                            )
                                            if (!opened) {
                                                onShowMessage(calendarNotInstalledMessage)
                                            }
                                        }
                                    },
                                    onSaveAsNote = {
                                        runActionGuarded {
                                            haptics.tick()
                                            val opened = PharosInteropRouter.createNote(
                                                context,
                                                title = threadTitle,
                                                body = prepared.message.body.trim().take(MAX_NOTE_BODY_LENGTH),
                                                tags = "sms",
                                                label = "Message",
                                                contactRef = threadAddress.takeIf { it.isNotBlank() }
                                            )
                                            if (!opened) {
                                                onShowMessage(notesNotInstalledMessage)
                                            }
                                        }
                                    },
                                    onDialNumber = {
                                        if (threadAddress.isNotBlank()) {
                                            runActionGuarded {
                                                haptics.tick()
                                                openDialer(context, threadAddress)
                                            }
                                        }
                                    },
                                    onOpenOrCreateContact = {
                                        if (threadAddress.isNotBlank()) {
                                            runActionGuarded {
                                                haptics.tick()
                                                PharosInteropRouter.openOrCreateContact(
                                                    context,
                                                    contactRef = if (distinctContactName != null) threadAddress else null,
                                                    name = distinctContactName,
                                                    phone = threadAddress
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        MessageComposerBar(
            composerText = uiState.activeComposerText,
            simSlots = uiState.simSlots,
            selectedSim = selectedSim,
            isBusy = uiState.isBusy || sendPending,
            hasRecipient = formattedAddress.isNotEmpty(),
            hasSendPermission = uiState.hasSendSmsPermission,
            strings = strings,
            onComposerChange = { raw ->
                onComposerChange(raw.take(SmsRepository.MAX_MESSAGE_BODY_LENGTH))
            },
            onSelectSim = { subId ->
                haptics.tick()
                onSelectSim(subId)
            },
            onSend = {
                val now = SystemClock.elapsedRealtime()
                if (uiState.activeComposerText.isNotBlank() &&
                    formattedAddress.isNotEmpty() &&
                    uiState.hasSendSmsPermission &&
                    !uiState.isBusy &&
                    !sendPending &&
                    now - lastSendClickAt >= ACTION_COOLDOWN_MS
                ) {
                    lastSendClickAt = now
                    sendPending = true
                    haptics.confirm()
                    onSend()
                }
            }
        )
    }

    if (showBlockDialog) {
        ConfirmActionDialog(
            title = strings.blockConfirmTitle,
            message = strings.blockConfirmBody(formattedAddress.ifEmpty { threadTitle }),
            confirmLabel = strings.blockSender,
            cancelLabel = strings.cancel,
            isDestructive = true,
            onConfirm = {
                showBlockDialog = false
                onBlockSender()
            },
            onDismiss = { showBlockDialog = false }
        )
    }

    if (showDeleteDialog) {
        ConfirmActionDialog(
            title = strings.deleteConfirmTitle,
            message = strings.deleteConfirmBody,
            confirmLabel = strings.deleteConversation,
            cancelLabel = strings.cancel,
            isDestructive = true,
            onConfirm = {
                showDeleteDialog = false
                onDeleteThread()
            },
            onDismiss = { showDeleteDialog = false }
        )
    }

    linkToInspect?.let { inspectedLink ->
        LinkCheckDialog(
            link = inspectedLink,
            strings = strings,
            onCancel = { linkToInspect = null },
            onOpenInBrowser = {
                linkToInspect = null
                openExternalUrl(context, inspectedLink.url)
            }
        )
    }
}

@Composable
private fun ConversationOverflowMenu(
    expanded: Boolean,
    isPinned: Boolean,
    isMuted: Boolean,
    isArchived: Boolean,
    strings: ConversationStrings,
    saveAsNoteLabel: String,
    createCalendarEventLabel: String,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleArchive: () -> Unit,
    onSaveAsNote: () -> Unit,
    onCreateCalendarEvent: () -> Unit,
    onRequestBlock: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val dangerColor = PharosTheme.colors.danger
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        DropdownMenuItem(
            text = { Text(if (isPinned) strings.unpin else strings.pin) },
            leadingIcon = {
                Icon(
                    imageVector = if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                    contentDescription = null
                )
            },
            onClick = onTogglePin
        )
        DropdownMenuItem(
            text = { Text(if (isMuted) strings.unmute else strings.mute) },
            leadingIcon = {
                Icon(
                    imageVector = if (isMuted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                    contentDescription = null
                )
            },
            onClick = onToggleMute
        )
        DropdownMenuItem(
            text = { Text(if (isArchived) strings.unarchive else strings.archive) },
            leadingIcon = {
                Icon(
                    imageVector = if (isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                    contentDescription = null
                )
            },
            onClick = onToggleArchive
        )
        DropdownMenuItem(
            text = { Text(saveAsNoteLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null
                )
            },
            onClick = onSaveAsNote
        )
        DropdownMenuItem(
            text = { Text(createCalendarEventLabel) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.CalendarMonth,
                    contentDescription = null
                )
            },
            onClick = onCreateCalendarEvent
        )
        HorizontalDivider(
            thickness = HairlineWidth,
            color = PharosTheme.colors.hairline
        )
        DropdownMenuItem(
            text = { Text(strings.blockSender) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = null
                )
            },
            colors = MenuDefaults.itemColors(
                textColor = dangerColor,
                leadingIconColor = dangerColor
            ),
            onClick = onRequestBlock
        )
        DropdownMenuItem(
            text = { Text(strings.deleteConversation) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = null
                )
            },
            colors = MenuDefaults.itemColors(
                textColor = dangerColor,
                leadingIconColor = dangerColor
            ),
            onClick = onRequestDelete
        )
    }
}

@Composable
private fun OtpPinnedBanner(
    otpMatch: OtpMatch,
    strings: ConversationStrings,
    onCopy: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = PharosTheme.colors.accentSoft,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(18.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = strings.otpLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = PharosTheme.colors.accentInk.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = otpMatch.code,
                    style = PharosTextStyles.monoCode.copy(
                        fontSize = 18.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.6.sp
                    ),
                    color = PharosTheme.colors.accentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(role = Role.Button, onClick = onCopy)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = strings.copy,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DateSeparator(label: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = PharosSpacing.xxs),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.pill),
            color = PharosTheme.colors.surfaceSubtle
        ) {
            Text(
                text = label,
                style = PharosTextStyles.tabularNumberCaption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xxs)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MessageBubbleItem(
    message: SmsMessageItem,
    formattedTime: String,
    canRetry: Boolean,
    hasSenderAddress: Boolean,
    strings: ConversationStrings,
    createCalendarEventLabel: String,
    saveAsNoteLabel: String,
    callActionLabel: String,
    openContactActionLabel: String,
    onRetry: () -> Unit,
    onInspectLink: (InspectedLink) -> Unit,
    openAttachmentsOnlyInArca: Boolean,
    isGuestInspecting: Boolean,
    onOpenAttachment: (MmsAttachmentItem) -> Unit,
    onCreateCalendarEvent: () -> Unit,
    onSaveAsNote: () -> Unit,
    onDialNumber: () -> Unit,
    onOpenOrCreateContact: () -> Unit
) {
    val haptics = rememberPharosHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val isOutgoing = message.direction == SmsDirection.OUTGOING
    val bubbleAlignment = if (isOutgoing) Alignment.End else Alignment.Start
    val bubbleShape = if (isOutgoing) OutgoingBubbleShape else IncomingBubbleShape
    val bubbleColor = if (isOutgoing) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val metaColor = contentColor.copy(alpha = 0.7f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = bubbleAlignment
    ) {
        Box {
            Surface(
                onClick = {
                    haptics.tick()
                    menuExpanded = true
                },
                shape = bubbleShape,
                color = bubbleColor,
                contentColor = contentColor,
                tonalElevation = 0.dp,
                modifier = Modifier.widthIn(max = BubbleMaxWidth)
            ) {
                Column(
                    modifier = Modifier.padding(
                        horizontal = PharosSpacing.sm,
                        vertical = PharosSpacing.xs
                    )
                ) {
                    if (message.body.isNotBlank()) {
                        SelectionContainer {
                            Text(
                                text = message.body,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                                color = contentColor
                            )
                        }
                    }

                    if (message.attachments.isNotEmpty()) {
                        if (message.body.isNotBlank()) {
                            Spacer(modifier = Modifier.height(PharosSpacing.xs))
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                        ) {
                            message.attachments.forEach { attachment ->
                                QuarantinedAttachmentCard(
                                    attachment = attachment,
                                    openOnlyInArca = openAttachmentsOnlyInArca,
                                    enabled = !isGuestInspecting,
                                    isOutgoing = isOutgoing,
                                    onClick = { onOpenAttachment(attachment) }
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(PharosSpacing.xxs))

                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                    ) {
                        if (formattedTime.isNotEmpty()) {
                            Text(
                                text = formattedTime,
                                style = PharosTextStyles.tabularNumberCaption.copy(fontSize = 11.sp),
                                color = metaColor,
                                maxLines = 1
                            )
                        }

                        if (isOutgoing) {
                            DeliveryStatusIcon(
                                status = message.deliveryStatus,
                                defaultTint = metaColor,
                                strings = strings
                            )
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                DropdownMenuItem(
                    text = { Text(createCalendarEventLabel) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.CalendarMonth,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onCreateCalendarEvent()
                    }
                )
                DropdownMenuItem(
                    text = { Text(saveAsNoteLabel) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onSaveAsNote()
                    }
                )
                if (hasSenderAddress) {
                    DropdownMenuItem(
                        text = { Text(callActionLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Call,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDialNumber()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(openContactActionLabel) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onOpenOrCreateContact()
                        }
                    )
                }
            }
        }

        if (isOutgoing && message.deliveryStatus == SmsDeliveryStatus.FAILED) {
            Row(
                modifier = Modifier
                    .padding(top = PharosSpacing.xxs)
                    .defaultMinSize(minHeight = CompactChipMinHeight)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(enabled = canRetry, role = Role.Button, onClick = onRetry)
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
            ) {
                Text(
                    text = strings.sendFailed,
                    style = MaterialTheme.typography.labelMedium,
                    color = PharosTheme.colors.danger
                )
                Text(
                    text = strings.retry,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (canRetry) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    }
                )
            }
        }

        if (message.inspectedLinks.isNotEmpty()) {
            Spacer(modifier = Modifier.height(PharosSpacing.xxs))
            FlowRow(
                modifier = Modifier.widthIn(max = BubbleMaxWidth),
                horizontalArrangement = Arrangement.spacedBy(
                    space = 6.dp,
                    alignment = if (isOutgoing) Alignment.End else Alignment.Start
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                message.inspectedLinks.forEach { link ->
                    LinkSafetyChip(
                        link = link,
                        strings = strings,
                        onClick = { onInspectLink(link) }
                    )
                }
            }
        }
    }
}

@Composable
private fun GuestInspectingStrip() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = PharosTheme.colors.surfaceSubtle
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = stringResource(R.string.guest_inspecting_status),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuarantinedAttachmentCard(
    attachment: MmsAttachmentItem,
    openOnlyInArca: Boolean,
    enabled: Boolean,
    isOutgoing: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val unnamedFallback = stringResource(R.string.attachment_unnamed_file)
    val safeName = remember(attachment.fileName, unnamedFallback) {
        sanitizeAttachmentFileName(attachment.fileName, unnamedFallback)
    }
    val cleanMime = remember(attachment.mimeType) {
        attachment.mimeType.trim().lowercase(Locale.ROOT).substringBefore(';').ifBlank { "application/octet-stream" }
    }
    val formattedSize = remember(attachment.sizeBytes, context) {
        formatAttachmentBytes(context, attachment.sizeBytes)
    }
    val metaLine = remember(cleanMime, formattedSize) {
        if (formattedSize.isNotEmpty()) "$cleanMime · $formattedSize" else cleanMime
    }
    val actionLabel = stringResource(
        if (openOnlyInArca) R.string.attachment_open_in_arca else R.string.attachment_open_in_guest
    )
    val a11yDescription = stringResource(R.string.attachment_cd_open, safeName, actionLabel)

    val fileIcon = remember(cleanMime) {
        when {
            cleanMime.startsWith("image/") -> Icons.Rounded.Image
            cleanMime == "application/pdf" -> Icons.Rounded.PictureAsPdf
            cleanMime.startsWith("text/") -> Icons.Rounded.Description
            else -> Icons.Rounded.AttachFile
        }
    }

    val cardColor = if (isOutgoing) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val actionColor = if (openOnlyInArca) {
        MaterialTheme.colorScheme.primary
    } else {
        PharosTheme.colors.accentInk
    }

    Surface(
        shape = RoundedCornerShape(PharosCornerRadius.control),
        color = cardColor,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clip(RoundedCornerShape(PharosCornerRadius.control))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = a11yDescription
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(PharosCornerRadius.chip))
                        .background(PharosTheme.colors.surfaceSubtle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = fileIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = safeName,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = metaLine,
                        style = PharosTextStyles.tabularNumberCaption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.attachment_quarantine_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (openOnlyInArca) Icons.Rounded.Shield else Icons.Rounded.Security,
                        contentDescription = null,
                        tint = actionColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = actionColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DeliveryStatusIcon(
    status: SmsDeliveryStatus,
    defaultTint: androidx.compose.ui.graphics.Color,
    strings: ConversationStrings
) {
    when (status) {
        SmsDeliveryStatus.SENDING -> Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = strings.statusSending,
            tint = defaultTint,
            modifier = Modifier.size(14.dp)
        )

        SmsDeliveryStatus.SENT -> Icon(
            imageVector = Icons.Rounded.Done,
            contentDescription = strings.statusSent,
            tint = defaultTint,
            modifier = Modifier.size(14.dp)
        )

        SmsDeliveryStatus.DELIVERED -> Icon(
            imageVector = Icons.Rounded.DoneAll,
            contentDescription = strings.statusDelivered,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp)
        )

        SmsDeliveryStatus.FAILED -> Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = strings.sendFailed,
            tint = PharosTheme.colors.danger,
            modifier = Modifier.size(14.dp)
        )

        SmsDeliveryStatus.NONE -> Unit
    }
}

@Composable
private fun LinkSafetyChip(
    link: InspectedLink,
    strings: ConversationStrings,
    onClick: () -> Unit
) {
    val isSuspicious = link.isSuspicious
    val warningColor = PharosTheme.colors.warning
    val containerColor = if (isSuspicious) {
        warningColor.copy(alpha = 0.12f)
    } else {
        PharosTheme.colors.surfaceSubtle
    }
    val borderColor = if (isSuspicious) {
        warningColor.copy(alpha = 0.45f)
    } else {
        PharosTheme.colors.hairline
    }
    val contentColor = if (isSuspicious) {
        warningColor
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val label = link.host.ifBlank { link.url }

    Surface(
        shape = LinkChipShape,
        color = containerColor,
        border = BorderStroke(HairlineWidth, borderColor),
        modifier = Modifier
            .defaultMinSize(minHeight = CompactChipMinHeight)
            .clip(LinkChipShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (isSuspicious) Icons.Rounded.WarningAmber else Icons.Rounded.Link,
                contentDescription = if (isSuspicious) strings.suspiciousLink else strings.checkLink,
                tint = contentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp)
            )
        }
    }
}

@Composable
private fun MessageComposerBar(
    composerText: String,
    simSlots: List<SimSlotInfo>,
    selectedSim: SimSlotInfo?,
    isBusy: Boolean,
    hasRecipient: Boolean,
    hasSendPermission: Boolean,
    strings: ConversationStrings,
    onComposerChange: (String) -> Unit,
    onSelectSim: (Int) -> Unit,
    onSend: () -> Unit
) {
    val segmentInfo = remember(composerText) {
        if (composerText.isNotEmpty()) SmsSegmentCalculator.calculate(composerText) else null
    }
    val canSend = composerText.isNotBlank() && hasRecipient && !isBusy && hasSendPermission
    val showDualSimSelector = simSlots.size >= 2
    val showMetadataRow = showDualSimSelector || segmentInfo != null

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
        ) {
            HorizontalDivider(
                thickness = HairlineWidth,
                color = PharosTheme.colors.hairline
            )

            if (!hasSendPermission) {
                Text(
                    text = strings.sendPermissionMissing,
                    style = MaterialTheme.typography.bodySmall,
                    color = PharosTheme.colors.warning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.xs
                        )
                )
            }

            if (showMetadataRow) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.xs
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    if (showDualSimSelector) {
                        SimSelectorChip(
                            simSlots = simSlots,
                            selectedSim = selectedSim,
                            onSelectSim = onSelectSim
                        )
                    }

                    if (segmentInfo != null) {
                        SegmentIndicator(
                            segmentInfo = segmentInfo,
                            strings = strings,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = PharosSpacing.screenHorizontal,
                        vertical = PharosSpacing.xs
                    ),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                OutlinedTextField(
                    value = composerText,
                    onValueChange = onComposerChange,
                    placeholder = {
                        Text(
                            text = strings.composerHint,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences
                    ),
                    shape = RoundedCornerShape(PharosCornerRadius.surface),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = PharosTheme.colors.surfaceSubtle,
                        unfocusedContainerColor = PharosTheme.colors.surfaceSubtle,
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        unfocusedBorderColor = PharosTheme.colors.hairline
                    ),
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = CircleShape,
                    color = if (canSend) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        PharosTheme.colors.surfaceSubtle
                    },
                    border = if (canSend) {
                        null
                    } else {
                        BorderStroke(HairlineWidth, PharosTheme.colors.hairline)
                    },
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    IconButton(
                        onClick = onSend,
                        enabled = canSend,
                        colors = IconButtonDefaults.iconButtonColors(
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = strings.send,
                            tint = if (canSend) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimSelectorChip(
    simSlots: List<SimSlotInfo>,
    selectedSim: SimSlotInfo?,
    onSelectSim: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val activeSlot = selectedSim ?: simSlots.first()
    val chipLabel = remember(activeSlot) { buildSimChipLabel(activeSlot) }
    val simSelectorCd = stringResource(R.string.detail_sim_selector_cd, chipLabel)

    Box {
        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.chip),
            color = PharosTheme.colors.surfaceSubtle,
            border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            modifier = Modifier
                .defaultMinSize(minHeight = CompactChipMinHeight)
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .clickable(role = Role.Button) { expanded = true }
                .semantics(mergeDescendants = true) {
                    contentDescription = simSelectorCd
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SimCard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = chipLabel,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            simSlots.forEach { slot ->
                val title = "SIM ${slot.slotIndex + 1} · ${slot.displayName}"
                val subtitle = slot.carrierName.takeIf { it.isNotBlank() && it != slot.displayName }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (slot.subscriptionId == activeSlot.subscriptionId) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            if (subtitle != null) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.SimCard,
                            contentDescription = null,
                            tint = if (slot.subscriptionId == activeSlot.subscriptionId) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectSim(slot.subscriptionId)
                    }
                )
            }
        }
    }
}

@Composable
private fun SegmentIndicator(
    segmentInfo: SmsSegmentInfo,
    strings: ConversationStrings,
    modifier: Modifier = Modifier
) {
    val label = remember(segmentInfo, strings) {
        val encodingLabel = when (segmentInfo.encoding) {
            SmsEncoding.GSM_7 -> "GSM-7"
            SmsEncoding.UCS_2 -> "UCS-2"
        }
        strings.segmentCounter(
            encoding = encodingLabel,
            remaining = segmentInfo.remainingInSegment,
            segments = segmentInfo.segments
        )
    }
    val textColor = if (segmentInfo.segments >= MULTIPART_WARNING_THRESHOLD) {
        PharosTheme.colors.warning
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = label,
        style = PharosTextStyles.tabularNumberCaption,
        color = textColor,
        textAlign = TextAlign.End,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

@Composable
private fun LinkCheckDialog(
    link: InspectedLink,
    strings: ConversationStrings,
    onCancel: () -> Unit,
    onOpenInBrowser: () -> Unit
) {
    val isSuspicious = link.isSuspicious
    val accentColor = if (isSuspicious) {
        PharosTheme.colors.warning
    } else {
        MaterialTheme.colorScheme.primary
    }

    AlertDialog(
        onDismissRequest = onCancel,
        icon = {
            Icon(
                imageVector = if (isSuspicious) Icons.Rounded.WarningAmber else Icons.Rounded.Link,
                contentDescription = null,
                tint = accentColor
            )
        },
        title = {
            Text(
                text = if (isSuspicious) strings.linkDialogSuspiciousTitle else strings.linkDialogTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.linkHostLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = link.host.ifBlank { "-" },
                        style = PharosTextStyles.monoCode.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                SelectionContainer {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(PharosCornerRadius.chip))
                            .background(PharosTheme.colors.surfaceSubtle)
                            .border(HairlineWidth, PharosTheme.colors.hairline, RoundedCornerShape(PharosCornerRadius.chip))
                            .padding(PharosSpacing.xs)
                    ) {
                        Text(
                            text = link.url,
                            style = PharosTextStyles.monoCode,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (link.flags.isEmpty()) {
                    Text(
                        text = strings.linkNoWarningsNote,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        link.flags.forEach { flag ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = PharosTheme.colors.warning,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp)
                                )
                                Text(
                                    text = strings.linkFlagReason(flag),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = strings.cancel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onOpenInBrowser,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = strings.openInBrowser,
                    color = if (isSuspicious) PharosTheme.colors.warning else MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    cancelLabel: String,
    isDestructive: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    var confirmSubmitted by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        dismissButton = {
            TextButton(
                enabled = !confirmSubmitted,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = cancelLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !confirmSubmitted,
                onClick = {
                    if (!confirmSubmitted) {
                        confirmSubmitted = true
                        onConfirm()
                    }
                },
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) PharosTheme.colors.danger else MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private fun buildSimChipLabel(slot: SimSlotInfo): String {
    val slotPrefix = "SIM ${slot.slotIndex + 1}"
    val label = slot.carrierName.takeIf { it.isNotBlank() }
        ?: slot.displayName.takeIf { it.isNotBlank() && !it.equals(slotPrefix, ignoreCase = true) }
    return if (label != null) "$slotPrefix · $label" else slotPrefix
}

private fun formatDayLabel(
    targetDate: LocalDate,
    today: LocalDate,
    formatter: DateTimeFormatter,
    strings: ConversationStrings
): String = when (targetDate) {
    today -> strings.today
    today.minusDays(1) -> strings.yesterday
    else -> formatter.format(targetDate)
}

private fun sanitizeCalendarEventTitle(rawBody: String, fallbackTitle: String): String =
    rawBody
        .trim()
        .replace(WHITESPACE_REGEX, " ")
        .take(MAX_CALENDAR_EVENT_TITLE_LENGTH)
        .trimEnd()
        .ifEmpty { fallbackTitle }

private fun openDialer(context: Context, phone: String) {
    val openedViaSuite = runCatching {
        PharosInteropRouter.dialNumber(context, phone)
    }.getOrDefault(false)
    if (openedViaSuite) return
    val fallback = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone, "+")}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(fallback) }
}

private fun openExternalUrl(context: Context, rawUrl: String) {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return
    val normalized = if ("://" in trimmed) trimmed else "https://$trimmed"
    val uri = runCatching { Uri.parse(normalized) }.getOrNull() ?: return
    val scheme = uri.scheme?.lowercase(Locale.ROOT)
    if (scheme != "http" && scheme != "https") return
    val intent = Intent(Intent.ACTION_VIEW, uri)
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Immutable
private class ConversationStrings(private val isRu: Boolean) {
    val conversationFallbackTitle: String = if (isRu) "Неизвестный номер" else "Unknown sender"
    val back: String = if (isRu) "Назад" else "Back"
    val call: String = if (isRu) "Позвонить" else "Call"
    val openContact: String = if (isRu) "Открыть контакт" else "Open contact"
    val moreOptions: String = if (isRu) "Ещё" else "More options"
    val pin: String = if (isRu) "Закрепить" else "Pin"
    val unpin: String = if (isRu) "Открепить" else "Unpin"
    val mute: String = if (isRu) "Без звука" else "Mute"
    val unmute: String = if (isRu) "Включить звук" else "Unmute"
    val archive: String = if (isRu) "В архив" else "Archive"
    val unarchive: String = if (isRu) "Из архива" else "Unarchive"
    val blockSender: String = if (isRu) "Заблокировать" else "Block sender"
    val deleteConversation: String = if (isRu) "Удалить диалог" else "Delete conversation"
    val blockConfirmTitle: String = if (isRu) "Заблокировать отправителя?" else "Block sender?"
    val deleteConfirmTitle: String = if (isRu) "Удалить диалог?" else "Delete conversation?"
    val deleteConfirmBody: String = if (isRu) {
        "Все сообщения в этом диалоге будут удалены с устройства."
    } else {
        "All messages in this conversation will be removed from your device."
    }
    val cancel: String = if (isRu) "Отмена" else "Cancel"
    val otpLabel: String = if (isRu) "Код подтверждения" else "Verification code"
    val copy: String = if (isRu) "Копировать" else "Copy"
    val emptyTitle: String = if (isRu) "Сообщений пока нет" else "No messages yet"
    val emptyDescription: String = if (isRu) {
        "Напишите сообщение ниже, чтобы начать переписку."
    } else {
        "Send a message below to start the conversation."
    }
    val today: String = if (isRu) "Сегодня" else "Today"
    val yesterday: String = if (isRu) "Вчера" else "Yesterday"
    val statusSending: String = if (isRu) "Отправляется" else "Sending"
    val statusSent: String = if (isRu) "Отправлено" else "Sent"
    val statusDelivered: String = if (isRu) "Доставлено" else "Delivered"
    val sendFailed: String = if (isRu) "Не отправлено" else "Not sent"
    val retry: String = if (isRu) "Повторить" else "Retry"
    val suspiciousLink: String = if (isRu) "Подозрительная ссылка" else "Suspicious link"
    val checkLink: String = if (isRu) "Проверить ссылку" else "Check link"
    val linkDialogTitle: String = if (isRu) "Проверка ссылки" else "Check link"
    val linkDialogSuspiciousTitle: String = if (isRu) "Подозрительная ссылка" else "Suspicious link"
    val linkHostLabel: String = if (isRu) "Домен" else "Host"
    val linkNoWarningsNote: String = if (isRu) {
        "Локальная проверка не нашла признаков подмены. Открывайте ссылку только если доверяете отправителю."
    } else {
        "Offline checks found no warning signs. Only open this link if you trust the sender."
    }
    val openInBrowser: String = if (isRu) "Открыть в браузере" else "Open in browser"
    val composerHint: String = if (isRu) "Сообщение" else "Message"
    val send: String = if (isRu) "Отправить" else "Send"
    val sendPermissionMissing: String = if (isRu) {
        "Выдайте разрешение на отправку SMS, чтобы отвечать."
    } else {
        "Grant SMS send permission to reply."
    }

    fun blockConfirmBody(sender: String): String = if (isRu) {
        "Новые сообщения от $sender будут отправляться в карантин."
    } else {
        "Future messages from $sender will be moved to quarantine."
    }

    fun segmentCounter(encoding: String, remaining: Int, segments: Int): String = if (isRu) {
        "$encoding · $remaining ост. ($segments SMS)"
    } else {
        "$encoding · $remaining left ($segments SMS)"
    }

    fun linkFlagReason(flag: LinkWarningFlag): String = when (flag) {
        LinkWarningFlag.PUNYCODE -> if (isRu) {
            "Используется Punycode (xn--) — домен может маскироваться под известный сайт."
        } else {
            "Uses Punycode (xn--), which can disguise lookalike characters."
        }

        LinkWarningFlag.IP_HOST -> if (isRu) {
            "Ссылка ведёт на IP-адрес вместо обычного домена."
        } else {
            "Points directly to an IP address instead of a domain name."
        }

        LinkWarningFlag.SHORTENER -> if (isRu) {
            "Сокращённая ссылка скрывает конечный адрес перехода."
        } else {
            "Shortened URL hides the final destination address."
        }

        LinkWarningFlag.HTTP_INSECURE -> if (isRu) {
            "Незащищённое соединение HTTP без шифрования."
        } else {
            "Uses unencrypted HTTP instead of HTTPS."
        }

        LinkWarningFlag.MIXED_SCRIPT -> if (isRu) {
            "В домене смешаны латинские и кириллические символы (риск подмены)."
        } else {
            "Mixes Latin and Cyrillic characters in the same label (lookalike risk)."
        }

        LinkWarningFlag.USERINFO_SPOOF -> if (isRu) {
            "Содержит символ @ перед доменом, что может скрывать настоящий адрес."
        } else {
            "Contains '@' before the host, which can mask the real domain."
        }

        LinkWarningFlag.DANGEROUS_SCHEME -> if (isRu) {
            "Небезопасная схема ссылки (не HTTP/HTTPS)."
        } else {
            "Uses a potentially dangerous non-HTTP(S) URI scheme."
        }
    }
}

@Composable
private fun rememberConversationStrings(locale: Locale): ConversationStrings {
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    return remember(isRu) { ConversationStrings(isRu) }
}
