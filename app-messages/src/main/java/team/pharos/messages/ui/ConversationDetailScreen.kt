package team.pharos.messages.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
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
import team.pharos.messages.core.InspectedLink
import team.pharos.messages.core.LinkWarningFlag
import team.pharos.messages.core.OtpMatch
import team.pharos.messages.core.SimSlotInfo
import team.pharos.messages.core.SmsDeliveryStatus
import team.pharos.messages.core.SmsDirection
import team.pharos.messages.core.SmsEncoding
import team.pharos.messages.core.SmsMessageItem
import team.pharos.messages.core.SmsSegmentCalculator
import team.pharos.messages.core.SmsSegmentInfo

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
private const val MULTIPART_WARNING_THRESHOLD = 3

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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptics = rememberPharosHaptics()
    val strings = rememberConversationStrings()
    val listState = rememberLazyListState()

    val threadAddress = uiState.activeThreadAddress
    val displayName = uiState.activeThreadDisplayName?.takeIf { it.isNotBlank() }
    val threadTitle = displayName ?: threadAddress.ifBlank { strings.conversationFallbackTitle }
    val showSubtitle = displayName != null && threadAddress.isNotBlank() && threadAddress != displayName

    val activeThread = remember(uiState.threads, uiState.activeThreadId) {
        uiState.threads.firstOrNull { it.threadId == uiState.activeThreadId }
    }
    val isPinned = activeThread?.isPinned == true
    val isMuted = activeThread?.isMuted == true
    val isArchived = activeThread?.isArchived == true

    val latestIncomingOtp = remember(uiState.activeMessages) {
        uiState.activeMessages
            .lastOrNull { it.direction == SmsDirection.INCOMING }
            ?.otpMatch
    }

    var overflowExpanded by remember { mutableStateOf(false) }
    var showBlockDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var linkToInspect by remember { mutableStateOf<InspectedLink?>(null) }
    var hasScrolledInitially by remember(uiState.activeThreadId) { mutableStateOf(false) }

    val messageCount = uiState.activeMessages.size
    val lastMessageId = uiState.activeMessages.lastOrNull()?.id
    LaunchedEffect(uiState.activeThreadId, messageCount, lastMessageId) {
        if (messageCount > 0) {
            val targetIndex = messageCount - 1
            if (!hasScrolledInitially) {
                listState.scrollToItem(targetIndex)
                hasScrolledInitially = true
            } else {
                listState.animateScrollToItem(targetIndex)
            }
        }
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
            subtitle = if (showSubtitle) threadAddress else null,
            onBack = onBack,
            backContentDescription = strings.back,
            showBottomHairline = true,
            titleContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                ) {
                    PharosAvatar(name = threadTitle, size = 36.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = threadTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (showSubtitle) {
                            Text(
                                text = threadAddress,
                                style = PharosTextStyles.tabularNumberCaption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = {
                        if (threadAddress.isNotBlank()) {
                            haptics.tick()
                            openDialer(context, threadAddress)
                        }
                    },
                    enabled = threadAddress.isNotBlank(),
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = strings.call,
                        tint = if (threadAddress.isNotBlank()) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                }

                if (displayName != null && threadAddress.isNotBlank()) {
                    IconButton(
                        onClick = {
                            haptics.tick()
                            PharosInteropRouter.open(
                                context,
                                PharosDeepLink.OpenContact(threadAddress)
                            )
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
                                .take(1000)
                            val opened = PharosInteropRouter.createNote(
                                context,
                                title = threadTitle,
                                body = noteBody,
                                tags = "sms",
                                label = "Message",
                                contactRef = threadAddress.takeIf { it.isNotBlank() }
                            )
                            if (!opened) {
                                Toast.makeText(
                                    context,
                                    strings.notesNotInstalled,
                                    Toast.LENGTH_SHORT
                                ).show()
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
                        haptics.confirm()
                        onCopyOtp(latestIncomingOtp.code)
                    }
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                (uiState.isLoading || uiState.isBusy) && uiState.activeMessages.isEmpty() -> {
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

                uiState.activeMessages.isEmpty() -> {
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
                    val timeFormatter = remember {
                        SimpleDateFormat("HH:mm", Locale.getDefault())
                    }
                    val dateFormatter = remember {
                        SimpleDateFormat("d MMM yyyy", Locale.getDefault())
                    }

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
                            items = uiState.activeMessages,
                            key = { index, item -> "${item.id}_${item.timestampMillis}_$index" }
                        ) { index, message ->
                            val previous = uiState.activeMessages.getOrNull(index - 1)
                            val showDateHeader = previous == null ||
                                !isSameCalendarDay(previous.timestampMillis, message.timestampMillis)

                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (showDateHeader && message.timestampMillis > 0L) {
                                    DateSeparator(
                                        label = formatDayLabel(
                                            timestampMillis = message.timestampMillis,
                                            formatter = dateFormatter,
                                            strings = strings
                                        )
                                    )
                                    Spacer(modifier = Modifier.height(PharosSpacing.xs))
                                }

                                MessageBubbleItem(
                                    message = message,
                                    formattedTime = if (message.timestampMillis > 0L) {
                                        timeFormatter.format(Date(message.timestampMillis))
                                    } else {
                                        ""
                                    },
                                    strings = strings,
                                    onRetry = {
                                        haptics.tick()
                                        onRetryMessage(message)
                                    },
                                    onInspectLink = { link ->
                                        haptics.tick()
                                        linkToInspect = link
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
            isBusy = uiState.isBusy,
            hasSendPermission = uiState.hasSendSmsPermission,
            strings = strings,
            onComposerChange = onComposerChange,
            onSelectSim = { subId ->
                haptics.tick()
                onSelectSim(subId)
            },
            onSend = {
                haptics.confirm()
                onSend()
            }
        )
    }

    if (showBlockDialog) {
        ConfirmActionDialog(
            title = strings.blockConfirmTitle,
            message = strings.blockConfirmBody(threadAddress.ifBlank { threadTitle }),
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
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleArchive: () -> Unit,
    onSaveAsNote: () -> Unit,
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
            text = { Text(strings.saveAsNote) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null
                )
            },
            onClick = onSaveAsNote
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
                    maxLines = 1,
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
                    maxLines = 1
                )
            }

            Surface(
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(onClick = onCopy)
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
                        maxLines = 1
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
    strings: ConversationStrings,
    onRetry: () -> Unit,
    onInspectLink: (InspectedLink) -> Unit
) {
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
        Surface(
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
                SelectionContainer {
                    Text(
                        text = message.body,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = contentColor
                    )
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

        if (isOutgoing && message.deliveryStatus == SmsDeliveryStatus.FAILED) {
            Row(
                modifier = Modifier
                    .padding(top = PharosSpacing.xxs)
                    .clip(RoundedCornerShape(PharosCornerRadius.chip))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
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
                    color = MaterialTheme.colorScheme.primary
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
            .clip(LinkChipShape)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = 5.dp),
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
                maxLines = 1,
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
    hasSendPermission: Boolean,
    strings: ConversationStrings,
    onComposerChange: (String) -> Unit,
    onSelectSim: (Int) -> Unit,
    onSend: () -> Unit
) {
    val segmentInfo = remember(composerText) {
        if (composerText.isNotEmpty()) SmsSegmentCalculator.calculate(composerText) else null
    }
    val canSend = composerText.isNotBlank() && !isBusy && hasSendPermission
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
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (showDualSimSelector) {
                        SimSelectorChip(
                            simSlots = simSlots,
                            selectedSim = selectedSim,
                            onSelectSim = onSelectSim
                        )
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    if (segmentInfo != null) {
                        SegmentIndicator(segmentInfo = segmentInfo, strings = strings)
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
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    IconButton(
                        onClick = onSend,
                        enabled = canSend,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = strings.send,
                            tint = if (canSend) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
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
    val chipLabel = buildSimChipLabel(activeSlot)

    Box {
        Surface(
            shape = RoundedCornerShape(PharosCornerRadius.chip),
            color = PharosTheme.colors.surfaceSubtle,
            border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
            modifier = Modifier
                .clip(RoundedCornerShape(PharosCornerRadius.chip))
                .clickable { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xxs),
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
                    maxLines = 1,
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
    strings: ConversationStrings
) {
    val encodingLabel = when (segmentInfo.encoding) {
        SmsEncoding.GSM_7 -> "GSM-7"
        SmsEncoding.UCS_2 -> "UCS-2"
    }
    val textColor = if (segmentInfo.segments >= MULTIPART_WARNING_THRESHOLD) {
        PharosTheme.colors.warning
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = strings.segmentCounter(
            encoding = encodingLabel,
            remaining = segmentInfo.remainingInSegment,
            segments = segmentInfo.segments
        ),
        style = PharosTextStyles.tabularNumberCaption,
        color = textColor,
        maxLines = 1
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
            Column(verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)) {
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
            TextButton(onClick = onCancel) {
                Text(text = strings.cancel)
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenInBrowser) {
                Text(
                    text = strings.openInBrowser,
                    color = if (isSuspicious) PharosTheme.colors.warning else MaterialTheme.colorScheme.primary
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
            TextButton(onClick = onDismiss) {
                Text(text = cancelLabel)
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) PharosTheme.colors.danger else MaterialTheme.colorScheme.primary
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

private fun isSameCalendarDay(firstMillis: Long, secondMillis: Long): Boolean {
    if (firstMillis <= 0L || secondMillis <= 0L) return false
    val first = Calendar.getInstance().apply { timeInMillis = firstMillis }
    val second = Calendar.getInstance().apply { timeInMillis = secondMillis }
    return first.get(Calendar.YEAR) == second.get(Calendar.YEAR) &&
        first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR)
}

private fun formatDayLabel(
    timestampMillis: Long,
    formatter: SimpleDateFormat,
    strings: ConversationStrings
): String {
    val today = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    if (today.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        today.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    ) {
        return strings.today
    }
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    ) {
        return strings.yesterday
    }
    return formatter.format(Date(timestampMillis))
}

private fun openDialer(context: Context, phone: String) {
    val openedViaSuite = runCatching {
        PharosInteropRouter.open(context, PharosDeepLink.DialNumber(phone))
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
    val conversationFallbackTitle: String = if (isRu) "Диалог" else "Conversation"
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
    val saveAsNote: String = if (isRu) "Сохранить как заметку" else "Save as note"
    val notesNotInstalled: String = if (isRu) {
        "Установите Pharos Notes, чтобы сохранять заметки"
    } else {
        "Install Pharos Notes to save notes"
    }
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
    }
}

@Composable
private fun rememberConversationStrings(): ConversationStrings {
    val isRu = Locale.getDefault().language == "ru"
    return remember(isRu) { ConversationStrings(isRu) }
}
