package team.pharos.messages.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.components.PharosPermissionState
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.interop.ArcaInstallStatus
import team.pharos.messages.R
import team.pharos.messages.core.SmsCategory
import team.pharos.messages.core.SmsThreadSummary
import team.pharos.messages.data.SmsRepository

private val ThreadAvatarSize = 44.dp
private val RowSlotSpacing = 14.dp
private val StatusIconSize = 14.dp
private val OtpIconSize = 15.dp
private val BannerIconPlateSize = 36.dp
private val BannerIconSize = 18.dp
private val UnreadBadgeMinSize = 20.dp
private val UnreadBadgeHorizontalPadding = 6.dp
private val HairlineWidth = 0.5.dp
private val FabDockClearance = 88.dp
private val ListBottomClearance = 164.dp
private val OtpChipHeight = 44.dp
private val FilterChipMinHeight = 44.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val BannerShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ActionShape = RoundedCornerShape(PharosCornerRadius.control)
private const val SELECTED_ROW_BG_ALPHA = 0.45f
private const val ROW_SELECTION_ANIM_MS = 140
private const val UNREAD_OVERFLOW_THRESHOLD = 99
private const val TABULAR_NUMBERS = "tnum"
private const val WIDE_CAB_WIDTH_DP = 420
private const val ACTION_COOLDOWN_MS = 600L

@Immutable
private data class ThreadDateFormatters(
    val timeFormatter: DateTimeFormatter,
    val sameYearFormatter: DateTimeFormatter,
    val otherYearFormatter: DateTimeFormatter
)

private val ThreadDateFormatterCache = ConcurrentHashMap<Locale, ThreadDateFormatters>()

private fun cachedThreadDateFormatters(locale: Locale): ThreadDateFormatters =
    ThreadDateFormatterCache.getOrPut(locale) {
        ThreadDateFormatters(
            timeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale),
            sameYearFormatter = DateTimeFormatter.ofPattern("d MMM", locale),
            otherYearFormatter = DateTimeFormatter.ofPattern("dd.MM.yy", locale)
        )
    }

@Composable
fun ConversationsScreen(
    uiState: MessagesUiState,
    onCategorySelect: (SmsCategory) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onThreadClick: (SmsThreadSummary) -> Unit,
    onThreadLongClick: (SmsThreadSummary) -> Unit,
    onNewMessageClick: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRequestDefaultSms: () -> Unit,
    onToggleSelection: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onPinSelected: (Boolean) -> Unit,
    onArchiveSelected: (Boolean) -> Unit,
    onMuteSelected: (Boolean) -> Unit,
    onMarkSelectedRead: () -> Unit,
    onDeleteSelected: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onHelpClick: () -> Unit,
    onInstallArca: () -> Unit = {},
    onOpenBlocked: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val locale = remember(configuration) {
        if (configuration.locales.isEmpty) Locale.getDefault() else configuration.locales[0]
    }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val dateFormatters = remember(locale) { cachedThreadDateFormatters(locale) }
    val zone = remember(configuration) { ZoneId.systemDefault() }
    val today = remember(zone, uiState.filteredThreads.size, uiState.filteredThreads.firstOrNull()?.timestampMillis) {
        LocalDate.now(zone)
    }
    val listState = rememberLazyListState()
    var lastNavActionAt by remember { mutableLongStateOf(0L) }
    var lastCopyOtpAt by remember { mutableLongStateOf(0L) }
    var lastBulkActionAt by remember { mutableLongStateOf(0L) }

    val isSelectionMode = uiState.selectedThreadIds.isNotEmpty()
    val showsEmptyStateAction = uiState.hasReadSmsPermission &&
        !(uiState.isLoading && uiState.filteredThreads.isEmpty()) &&
        uiState.filteredThreads.isEmpty()
    val selectedThreads = remember(uiState.threads, uiState.selectedThreadIds) {
        if (uiState.selectedThreadIds.isEmpty()) {
            emptyList()
        } else {
            uiState.threads.filter { it.threadId in uiState.selectedThreadIds }
        }
    }
    val selectionFlags = remember(selectedThreads) {
        Triple(
            selectedThreads.isNotEmpty() && selectedThreads.all { it.isPinned },
            selectedThreads.isNotEmpty() && selectedThreads.all { it.isMuted },
            selectedThreads.isNotEmpty() && selectedThreads.all { it.isArchived }
        )
    }
    val allPinned = selectionFlags.first
    val allMuted = selectionFlags.second
    val allArchived = selectionFlags.third
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var arcaBannerDismissed by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = isSelectionMode) {
        haptics.tick()
        onClearSelection()
    }

    LaunchedEffect(isSelectionMode) {
        if (!isSelectionMode) {
            showDeleteConfirm = false
        } else {
            focusManager.clearFocus()
            keyboardController?.hide()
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

    val runNavGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastNavActionAt >= ACTION_COOLDOWN_MS) {
            lastNavActionAt = now
            action()
        }
    }
    val runCopyOtpGuarded: (String) -> Unit = { code ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastCopyOtpAt >= ACTION_COOLDOWN_MS) {
            lastCopyOtpAt = now
            haptics.confirm()
            onCopyOtp(code)
        }
    }
    val runBulkGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastBulkActionAt >= ACTION_COOLDOWN_MS) {
            lastBulkActionAt = now
            action()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isSelectionMode) {
                SelectionTopBar(
                    selectedCount = uiState.selectedThreadIds.size,
                    allPinned = allPinned,
                    allMuted = allMuted,
                    allArchived = allArchived,
                    isRu = isRu,
                    onClearSelection = {
                        haptics.tick()
                        onClearSelection()
                    },
                    onPinToggle = {
                        runBulkGuarded {
                            haptics.tick()
                            onPinSelected(!allPinned)
                        }
                    },
                    onMuteToggle = {
                        runBulkGuarded {
                            haptics.tick()
                            onMuteSelected(!allMuted)
                        }
                    },
                    onArchiveToggle = {
                        runBulkGuarded {
                            haptics.tick()
                            onArchiveSelected(!allArchived)
                        }
                    },
                    onMarkRead = {
                        runBulkGuarded {
                            haptics.tick()
                            onMarkSelectedRead()
                        }
                    },
                    onDeleteClick = {
                        haptics.warning()
                        showDeleteConfirm = true
                    }
                )
            } else {
                PharosTopBar(
                    title = if (isRu) "Сообщения" else "Messages",
                    actions = {
                        IconButton(
                            onClick = {
                                runNavGuarded {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    haptics.tick()
                                    onHelpClick()
                                }
                            },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = if (isRu) "Справка" else "Help",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
            }

            if (!uiState.hasReadSmsPermission) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = ListBottomClearance),
                    contentAlignment = Alignment.Center
                ) {
                    PharosPermissionState(
                        icon = Icons.Rounded.Sms,
                        title = if (isRu) "Доступ к SMS" else "SMS access needed",
                        description = if (isRu) {
                            "Сообщения остаются только на вашем устройстве и никуда не отправляются. Разрешите доступ для просмотра переписок и кодов подтверждения."
                        } else {
                            "Your messages stay strictly on this device and are never uploaded. Grant access to view conversations and verification codes."
                        },
                        grantLabel = if (isRu) "Предоставить доступ" else "Grant access",
                        onGrant = {
                            runNavGuarded {
                                haptics.confirm()
                                onRequestPermissions()
                            }
                        }
                    )
                }
            } else {
                AnimatedVisibility(
                    visible = !uiState.isDefaultSmsApp && !isSelectionMode,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    DefaultSmsBanner(
                        isRu = isRu,
                        onSetDefault = {
                            runNavGuarded {
                                haptics.confirm()
                                onRequestDefaultSms()
                            }
                        },
                        modifier = Modifier.padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.xs,
                            bottom = PharosSpacing.xxs
                        )
                    )
                }

                AnimatedVisibility(
                    visible = uiState.arcaStatus !is ArcaInstallStatus.InstalledOfficial &&
                        !arcaBannerDismissed &&
                        !isSelectionMode,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    ArcaInboxBanner(
                        untrustedSignature = uiState.arcaStatus is ArcaInstallStatus.InstalledUntrustedSignature,
                        onInstallArca = {
                            runNavGuarded {
                                haptics.confirm()
                                onInstallArca()
                            }
                        },
                        onDismiss = {
                            haptics.tick()
                            arcaBannerDismissed = true
                        },
                        modifier = Modifier.padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            top = PharosSpacing.xxs,
                            bottom = PharosSpacing.xxs
                        )
                    )
                }

                PharosSearchBar(
                    query = uiState.searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = if (isRu) {
                        "Поиск сообщений и номеров"
                    } else {
                        "Search messages and numbers"
                    },
                    clearContentDescription = if (isRu) "Очистить поиск" else "Clear search",
                    modifier = Modifier.padding(
                        start = PharosSpacing.screenHorizontal,
                        end = PharosSpacing.screenHorizontal,
                        top = PharosSpacing.xs,
                        bottom = PharosSpacing.xs
                    )
                )

                CategoryFilterRow(
                    selectedCategory = uiState.selectedCategory,
                    isRu = isRu,
                    onCategorySelect = { category ->
                        haptics.tick()
                        onCategorySelect(category)
                    }
                )

                AnimatedVisibility(
                    visible = uiState.quarantinedMessages.isNotEmpty() && !isSelectionMode,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    QuarantineShortcutBanner(
                        quarantinedCount = uiState.quarantinedMessages.size,
                        isRu = isRu,
                        onClick = {
                            runNavGuarded {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                haptics.tick()
                                onOpenBlocked()
                            }
                        },
                        modifier = Modifier.padding(
                            start = PharosSpacing.screenHorizontal,
                            end = PharosSpacing.screenHorizontal,
                            bottom = PharosSpacing.xs
                        )
                    )
                }

                when {
                    uiState.isLoading && uiState.filteredThreads.isEmpty() -> {
                        PharosLoadingListSkeleton(
                            rowCount = 6,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }

                    uiState.filteredThreads.isEmpty() -> {
                        ConversationsEmptyContent(
                            searchQuery = uiState.searchQuery,
                            category = uiState.selectedCategory,
                            isRu = isRu,
                            onClearSearch = { onSearchQueryChange("") },
                            onShowAll = { onCategorySelect(SmsCategory.ALL) },
                            onNewMessage = {
                                runNavGuarded {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    haptics.confirm()
                                    onNewMessageClick()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        )
                    }

                    else -> {
                        val threads = uiState.filteredThreads
                        val keyedThreads = remember(threads) {
                            val seenKeys = HashMap<Long, Int>(threads.size)
                            threads.map { thread ->
                                val seen = seenKeys[thread.threadId] ?: 0
                                seenKeys[thread.threadId] = seen + 1
                                val stableKey = if (seen == 0) {
                                    "thread_${thread.threadId}"
                                } else {
                                    "thread_${thread.threadId}_$seen"
                                }
                                stableKey to thread
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentPadding = PaddingValues(bottom = ListBottomClearance)
                        ) {
                            itemsIndexed(
                                items = keyedThreads,
                                key = { _, pair -> pair.first },
                                contentType = { _, pair ->
                                    if (pair.second.lastOtpCode.isNullOrBlank()) "thread_row" else "thread_row_otp"
                                }
                            ) { index, (_, thread) ->
                                val isSelected = thread.threadId in uiState.selectedThreadIds
                                ConversationThreadRow(
                                    thread = thread,
                                    isSelected = isSelected,
                                    isSelectionMode = isSelectionMode,
                                    isRu = isRu,
                                    dateFormatters = dateFormatters,
                                    zone = zone,
                                    today = today,
                                    onClick = {
                                        if (isSelectionMode) {
                                            haptics.tick()
                                            onToggleSelection(thread.threadId)
                                        } else {
                                            runNavGuarded {
                                                focusManager.clearFocus()
                                                keyboardController?.hide()
                                                onThreadClick(thread)
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        haptics.confirm()
                                        onThreadLongClick(thread)
                                    },
                                    onCopyOtp = { code ->
                                        if (isSelectionMode) {
                                            haptics.tick()
                                            onToggleSelection(thread.threadId)
                                        } else {
                                            runCopyOtpGuarded(code)
                                        }
                                    }
                                )
                                if (index < keyedThreads.lastIndex) {
                                    PharosInsetDivider()
                                }
                            }
                            item(key = "bottom_nav_inset", contentType = "bottom_nav_inset") {
                                Spacer(modifier = Modifier.navigationBarsPadding())
                            }
                        }
                    }
                }
            }
        }

        if (uiState.hasReadSmsPermission && !isSelectionMode && !showsEmptyStateAction) {
            FloatingActionButton(
                onClick = {
                    runNavGuarded {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        haptics.confirm()
                        onNewMessageClick()
                    }
                },
                shape = RoundedCornerShape(PharosCornerRadius.surface),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 2.dp,
                    pressedElevation = 4.dp
                ),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = PharosSpacing.md, bottom = FabDockClearance)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = if (isRu) "Новое сообщение" else "New message"
                )
            }
        }
    }

    if (showDeleteConfirm && uiState.selectedThreadIds.isNotEmpty()) {
        val count = uiState.selectedThreadIds.size
        DeleteConversationsDialog(
            count = count,
            isRu = isRu,
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                haptics.warning()
                showDeleteConfirm = false
                onDeleteSelected()
            }
        )
    }
}

@Composable
private fun SelectionTopBar(
    selectedCount: Int,
    allPinned: Boolean,
    allMuted: Boolean,
    allArchived: Boolean,
    isRu: Boolean,
    onClearSelection: () -> Unit,
    onPinToggle: () -> Unit,
    onMuteToggle: () -> Unit,
    onArchiveToggle: () -> Unit,
    onMarkRead: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val isWide = LocalConfiguration.current.screenWidthDp >= WIDE_CAB_WIDTH_DP
    val countA11y = if (isRu) "Выбрано: $selectedCount" else "$selectedCount selected"
    val visibleCountLabel = if (isWide) countA11y else selectedCount.toString()

    PharosTopBar(
        title = "",
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        showBottomHairline = true,
        titleContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = countA11y
                }
            ) {
                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = if (isRu) "Снять выделение" else "Clear selection",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                Text(
                    text = visibleCountLabel,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFeatureSettings = TABULAR_NUMBERS,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        actions = {
            CabActionIcon(
                icon = if (allPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                contentDescription = when {
                    allPinned && isRu -> "Открепить"
                    allPinned -> "Unpin"
                    isRu -> "Закрепить"
                    else -> "Pin"
                },
                tint = if (allPinned) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                onClick = onPinToggle
            )
            CabActionIcon(
                icon = if (allMuted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff,
                contentDescription = when {
                    allMuted && isRu -> "Включить звук"
                    allMuted -> "Unmute"
                    isRu -> "Отключить звук"
                    else -> "Mute"
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onMuteToggle
            )
            CabActionIcon(
                icon = if (allArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                contentDescription = when {
                    allArchived && isRu -> "Вернуть из архива"
                    allArchived -> "Unarchive"
                    isRu -> "В архив"
                    else -> "Archive"
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onArchiveToggle
            )
            CabActionIcon(
                icon = Icons.Rounded.MarkEmailRead,
                contentDescription = if (isRu) "Отметить прочитанным" else "Mark as read",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onMarkRead
            )
            CabActionIcon(
                icon = Icons.Rounded.DeleteOutline,
                contentDescription = if (isRu) "Удалить" else "Delete",
                tint = PharosTheme.colors.danger,
                onClick = onDeleteClick
            )
        }
    )
}

@Composable
private fun CabActionIcon(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(PharosSpacing.minTouchTarget)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint
        )
    }
}

@Composable
private fun DefaultSmsBanner(
    isRu: Boolean,
    onSetDefault: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BannerShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(BannerIconPlateSize)
                        .clip(CircleShape)
                        .background(PharosTheme.colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(BannerIconSize)
                    )
                }
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = if (isRu) "Режим чтения" else "Read-only mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.conversations_default_banner_exclusive_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onSetDefault,
                    shape = ActionShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = if (isRu) "Сделать основным" else "Set as default",
                        style = MaterialTheme.typography.labelLarge,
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
private fun ArcaInboxBanner(
    untrustedSignature: Boolean,
    onInstallArca: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (untrustedSignature) PharosTheme.colors.danger else PharosTheme.colors.accentInk
    val iconPlateColor = if (untrustedSignature) {
        PharosTheme.colors.danger.copy(alpha = 0.14f)
    } else {
        PharosTheme.colors.accentSoft
    }
    val borderColor = if (untrustedSignature) {
        PharosTheme.colors.danger.copy(alpha = 0.35f)
    } else {
        PharosTheme.colors.hairline
    }
    val buttonContainerColor = if (untrustedSignature) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val buttonContentColor = if (untrustedSignature) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val actionLabel = stringResource(
        if (untrustedSignature) {
            R.string.arca_reinstall_short
        } else {
            R.string.arca_install_short
        }
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = BannerShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(HairlineWidth, borderColor),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = PharosSpacing.sm, top = PharosSpacing.sm, end = PharosSpacing.xxs, bottom = PharosSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(iconPlateColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (untrustedSignature) Icons.Rounded.GppBad else Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (untrustedSignature) {
                                R.string.conversations_arca_untrusted_banner_title
                            } else {
                                R.string.conversations_arca_banner_title
                            }
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            if (untrustedSignature) {
                                R.string.conversations_arca_untrusted_banner_body
                            } else {
                                R.string.conversations_arca_banner_body
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_dismiss),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp + PharosSpacing.sm, end = PharosSpacing.sm),
                horizontalArrangement = Arrangement.Start
            ) {
                FilledTonalButton(
                    onClick = onInstallArca,
                    shape = ActionShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = buttonContainerColor,
                        contentColor = buttonContentColor
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge,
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
private fun QuarantineShortcutBanner(
    quarantinedCount: Int,
    isRu: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val title = remember(quarantinedCount, isRu) {
        formatQuarantineCountLabel(quarantinedCount, isRu)
    }
    val subtitle = if (isRu) "Отфильтрованные сообщения" else "Filtered messages"
    val actionLabel = if (isRu) "Открыть" else "Review"

    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .semantics(mergeDescendants = true) {},
        shape = ActionShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(HairlineWidth, PharosTheme.colors.hairline),
        tonalElevation = 0.dp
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
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(PharosTheme.colors.surfaceSubtle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Block,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.NavigateNext,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CategoryFilterRow(
    selectedCategory: SmsCategory,
    isRu: Boolean,
    onCategorySelect: (SmsCategory) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                bottom = PharosSpacing.xs
            ),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        SmsCategory.entries.forEach { category ->
            val selected = category == selectedCategory
            FilterChip(
                selected = selected,
                onClick = { onCategorySelect(category) },
                label = {
                    Text(
                        text = categoryLabel(category, isRu),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                shape = ChipShape,
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = PharosTheme.colors.accentSoft,
                    selectedLabelColor = PharosTheme.colors.accentInk
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = selected,
                    borderColor = PharosTheme.colors.hairline,
                    selectedBorderColor = Color.Transparent,
                    borderWidth = HairlineWidth
                ),
                modifier = Modifier.heightIn(min = FilterChipMinHeight)
            )
        }
    }
}

@Composable
private fun ConversationsEmptyContent(
    searchQuery: String,
    category: SmsCategory,
    isRu: Boolean,
    onClearSearch: () -> Unit,
    onShowAll: () -> Unit,
    onNewMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(bottom = ListBottomClearance),
        contentAlignment = Alignment.Center
    ) {
        when {
            searchQuery.isNotBlank() -> {
                val trimmedQuery = remember(searchQuery) { searchQuery.trim() }
                PharosEmptyState(
                    icon = Icons.Rounded.SearchOff,
                    title = if (isRu) "Ничего не найдено" else "No matches found",
                    description = if (isRu) {
                        "По запросу «$trimmedQuery» переписок не нашлось. Попробуйте другой номер или слово."
                    } else {
                        "No conversations match \"$trimmedQuery\". Try a different name, number, or word."
                    },
                    actionLabel = if (isRu) "Сбросить поиск" else "Clear search",
                    onAction = onClearSearch
                )
            }

            category != SmsCategory.ALL -> {
                val (icon, title, description) = when (category) {
                    SmsCategory.OTP -> Triple(
                        Icons.Rounded.Password,
                        if (isRu) "Нет кодов подтверждения" else "No verification codes",
                        if (isRu) {
                            "Здесь будут отображаться переписки с одноразовыми кодами для быстрого копирования."
                        } else {
                            "Conversations containing one-time codes will appear here for quick copying."
                        }
                    )

                    SmsCategory.ARCHIVED -> Triple(
                        Icons.Rounded.Archive,
                        if (isRu) "Архив пуст" else "Archive is empty",
                        if (isRu) {
                            "Архивированные диалоги скрываются из основного списка и остаются доступны здесь."
                        } else {
                            "Archived conversations stay out of your inbox and remain accessible here."
                        }
                    )

                    SmsCategory.PERSONAL -> Triple(
                        Icons.Rounded.ChatBubbleOutline,
                        if (isRu) "Нет личных переписок" else "No personal conversations",
                        if (isRu) {
                            "Обычные сообщения от контактов и абонентов появятся в этом разделе."
                        } else {
                            "Regular conversations from contacts and phone numbers will appear here."
                        }
                    )

                    SmsCategory.ALL -> Triple(
                        Icons.Rounded.Forum,
                        if (isRu) "Сообщений пока нет" else "No messages yet",
                        ""
                    )
                }
                PharosEmptyState(
                    icon = icon,
                    title = title,
                    description = description,
                    actionLabel = if (isRu) "Показать все" else "Show all",
                    onAction = onShowAll
                )
            }

            else -> {
                PharosEmptyState(
                    icon = Icons.Rounded.Forum,
                    title = if (isRu) "Сообщений пока нет" else "No messages yet",
                    description = if (isRu) {
                        "Начните новую переписку, чтобы отправить SMS."
                    } else {
                        "Start a new conversation to send an SMS."
                    },
                    actionLabel = if (isRu) "Новое сообщение" else "New message",
                    onAction = onNewMessage
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationThreadRow(
    thread: SmsThreadSummary,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    isRu: Boolean,
    dateFormatters: ThreadDateFormatters,
    zone: ZoneId,
    today: LocalDate,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCopyOtp: (String) -> Unit
) {
    val rowBackground by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = SELECTED_ROW_BG_ALPHA)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = ROW_SELECTION_ANIM_MS),
        label = "threadRowBackground"
    )
    val isUnread = thread.unreadCount > 0
    val cleanDisplayName = remember(thread.displayName) {
        thread.displayName
            ?.let(SmsRepository::sanitizeMmsDisplayText)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }
    val formattedAddress = remember(thread.address) {
        SmsRepository.formatDisplayAddress(thread.address).trim()
    }
    val secondaryAddress = remember(cleanDisplayName, formattedAddress, thread.address) {
        if (cleanDisplayName == null || formattedAddress.isEmpty()) {
            null
        } else {
            val rawTrimmed = thread.address.trim()
            val nameKey = SmsRepository.canonicalAddressKey(cleanDisplayName)
            val addressKey = SmsRepository.canonicalAddressKey(formattedAddress)
            val duplicatesTitle = cleanDisplayName.equals(formattedAddress, ignoreCase = true) ||
                cleanDisplayName.equals(rawTrimmed, ignoreCase = true) ||
                (nameKey.isNotEmpty() && nameKey == addressKey)
            if (duplicatesTitle) null else formattedAddress
        }
    }
    val displayTitle = remember(cleanDisplayName, formattedAddress, secondaryAddress, isRu) {
        when {
            cleanDisplayName != null && secondaryAddress != null -> cleanDisplayName
            formattedAddress.isNotEmpty() -> formattedAddress
            cleanDisplayName != null -> cleanDisplayName
            else -> if (isRu) "Неизвестный номер" else "Unknown sender"
        }
    }
    val formattedTime = remember(thread.timestampMillis, dateFormatters, zone, today) {
        formatThreadTimestamp(thread.timestampMillis, dateFormatters, zone, today)
    }
    val otpCode = remember(thread.lastOtpCode) {
        thread.lastOtpCode?.trim()?.takeIf { it.isNotEmpty() }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .semantics {
                if (isSelectionMode) {
                    semanticsSelected = isSelected
                }
            }
            .combinedClickable(
                role = Role.Button,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.sm),
        verticalAlignment = Alignment.Top
    ) {
        SelectableThreadAvatar(
            displayName = displayTitle,
            isSelected = isSelected,
            modifier = Modifier.padding(top = 2.dp)
        )

        Spacer(modifier = Modifier.width(RowSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Medium,
                        fontFeatureSettings = TABULAR_NUMBERS
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (thread.isPinned) {
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = if (isRu) "Закреплено" else "Pinned",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(StatusIconSize)
                    )
                }

                if (thread.isMuted) {
                    Spacer(modifier = Modifier.width(PharosSpacing.xxs))
                    Icon(
                        imageVector = Icons.Rounded.NotificationsOff,
                        contentDescription = if (isRu) "Без звука" else "Muted",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(StatusIconSize)
                    )
                }

                if (formattedTime.isNotEmpty()) {
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = formattedTime,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFeatureSettings = TABULAR_NUMBERS,
                            fontWeight = if (isUnread) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (isUnread) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            if (secondaryAddress != null) {
                Text(
                    text = secondaryAddress,
                    style = PharosTextStyles.tabularNumberCaption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = thread.snippet.ifBlank {
                        if (isRu) "Нет текста" else "No message text"
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isUnread) FontWeight.Medium else FontWeight.Normal
                    ),
                    color = if (isUnread) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = if (secondaryAddress != null) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (isUnread) {
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    UnreadCountPill(count = thread.unreadCount)
                }
            }

            if (otpCode != null) {
                Spacer(modifier = Modifier.height(2.dp))
                OtpCopyChip(
                    code = otpCode,
                    isRu = isRu,
                    enabled = !isSelectionMode,
                    onClick = { onCopyOtp(otpCode) }
                )
            }
        }
    }
}

@Composable
private fun SelectableThreadAvatar(
    displayName: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(ThreadAvatarSize),
        contentAlignment = Alignment.Center
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.surface,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        } else {
            PharosAvatar(
                name = displayName,
                size = ThreadAvatarSize
            )
        }
    }
}

@Composable
private fun UnreadCountPill(count: Int) {
    val label = if (count > UNREAD_OVERFLOW_THRESHOLD) "99+" else count.toString()
    Box(
        modifier = Modifier
            .heightIn(min = UnreadBadgeMinSize)
            .widthIn(min = UnreadBadgeMinSize)
            .clip(RoundedCornerShape(PharosCornerRadius.pill))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = UnreadBadgeHorizontalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = TABULAR_NUMBERS
            ),
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun OtpCopyChip(
    code: String,
    isRu: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val label = if (isRu) "Код $code" else "Copy $code"
    AssistChip(
        onClick = onClick,
        enabled = enabled,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFeatureSettings = TABULAR_NUMBERS,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(OtpIconSize)
            )
        },
        shape = ChipShape,
        colors = AssistChipDefaults.assistChipColors(
            containerColor = PharosTheme.colors.accentSoft,
            labelColor = PharosTheme.colors.accentInk,
            leadingIconContentColor = PharosTheme.colors.accentInk,
            disabledContainerColor = PharosTheme.colors.surfaceSubtle,
            disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
            disabledLeadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        border = null,
        modifier = Modifier.heightIn(min = OtpChipHeight)
    )
}

@Composable
private fun DeleteConversationsDialog(
    count: Int,
    isRu: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var confirmSubmitted by remember { mutableStateOf(false) }
    val title = remember(count, isRu) {
        when {
            count == 1 && isRu -> "Удалить переписку?"
            count == 1 -> "Delete conversation?"
            isRu -> "Удалить переписки ($count)?"
            else -> "Delete $count conversations?"
        }
    }
    val message = if (isRu) {
        "Выбранные сообщения будут удалены с этого устройства. Это действие нельзя отменить."
    } else {
        "Selected messages will be permanently removed from this device. This cannot be undone."
    }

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
        confirmButton = {
            TextButton(
                enabled = !confirmSubmitted,
                onClick = {
                    if (!confirmSubmitted) {
                        confirmSubmitted = true
                        onConfirm()
                    }
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = PharosTheme.colors.danger
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Удалить" else "Delete",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !confirmSubmitted,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = if (isRu) "Отмена" else "Cancel",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private fun categoryLabel(category: SmsCategory, isRu: Boolean): String = when (category) {
    SmsCategory.ALL -> if (isRu) "Все" else "All"
    SmsCategory.PERSONAL -> if (isRu) "Личные" else "Personal"
    SmsCategory.OTP -> if (isRu) "Коды" else "OTP"
    SmsCategory.ARCHIVED -> if (isRu) "Архив" else "Archived"
}

private fun formatQuarantineCountLabel(count: Int, isRu: Boolean): String {
    if (!isRu) {
        return if (count == 1) {
            "1 message in quarantine"
        } else {
            "$count messages in quarantine"
        }
    }
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "сообщений"
        mod10 == 1 -> "сообщение"
        mod10 in 2..4 -> "сообщения"
        else -> "сообщений"
    }
    return "В карантине $count $word"
}

private fun formatThreadTimestamp(
    timestampMillis: Long,
    formatters: ThreadDateFormatters,
    zone: ZoneId,
    today: LocalDate
): String {
    if (timestampMillis <= 0L) return ""
    val messageDateTime = Instant.ofEpochMilli(timestampMillis).atZone(zone)
    val messageDate = messageDateTime.toLocalDate()
    val formatter = when {
        messageDate == today -> formatters.timeFormatter
        messageDate.year == today.year -> formatters.sameYearFormatter
        else -> formatters.otherYearFormatter
    }
    return formatter.format(messageDateTime)
}
