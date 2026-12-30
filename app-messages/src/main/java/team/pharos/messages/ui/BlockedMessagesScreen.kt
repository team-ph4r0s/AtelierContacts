package team.pharos.messages.ui

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.messages.core.SpamFilterEngine
import team.pharos.messages.data.QuarantinedMessageEntity
import team.pharos.messages.data.SmsRepository
import team.pharos.messages.data.SpamRuleEntity

private const val MAX_RULE_PATTERN_LENGTH = 128
private const val MAX_RULE_LABEL_LENGTH = 80
private const val BADGE_BG_ALPHA = 0.12f
private const val NOTICE_BG_ALPHA = 0.10f
private const val NOTICE_BORDER_ALPHA = 0.24f
private const val HAIRLINE_BORDER_WIDTH = 0.5f
private const val TAB_ANIMATION_MS = 160
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f
private const val ACTION_COOLDOWN_MS = 600L
private const val QUARANTINE_ACTION_TIMEOUT_MS = 2_000L

private val QuarantineFormatterCache = ConcurrentHashMap<Locale, DateTimeFormatter>()

private fun cachedQuarantineFormatter(locale: Locale): DateTimeFormatter =
    QuarantineFormatterCache.getOrPut(locale) {
        DateTimeFormatter.ofPattern("d MMM, HH:mm", locale)
    }

private val FloatingDockBottomPadding = 104.dp
private val FabListClearance = 80.dp
private val CardShape = RoundedCornerShape(PharosCornerRadius.surface)
private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val SegmentedTrackShape = RoundedCornerShape(PharosCornerRadius.control)
private val SegmentedPillShape = RoundedCornerShape(PharosCornerRadius.chip)
private val ActionIconSize = 20.dp
private val SmallButtonIconSize = 18.dp
private val QuarantineAvatarSize = 36.dp
private val NoticeIconSize = 18.dp

private enum class BlockedTab {
    RULES,
    QUARANTINE
}

private data class RuleDialogState(
    val editingRule: SpamRuleEntity? = null
)

/**
 * Manages local SMS filter rules (block or allow by number, number prefix, or word)
 * and quarantined incoming messages with restore and delete actions.
 */
@Composable
fun BlockedMessagesScreen(
    uiState: MessagesUiState,
    onSaveRule: (id: Long, uid: String?, pattern: String, matchType: String, action: String, label: String) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onRestoreQuarantined: (QuarantinedMessageEntity) -> Unit,
    onDeleteQuarantined: (Long) -> Unit,
    onClearQuarantined: () -> Unit,
    onRequestDefaultSms: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        if (configuration.locales.isEmpty) Locale.getDefault() else configuration.locales[0]
    }
    val isRu = remember(locale) { locale.language.equals("ru", ignoreCase = true) }
    val quarantineFormatter = remember(locale) { cachedQuarantineFormatter(locale) }
    val zone = remember(configuration) { ZoneId.systemDefault() }

    var selectedTab by rememberSaveable { mutableStateOf(BlockedTab.RULES) }
    var ruleDialogState by remember { mutableStateOf<RuleDialogState?>(null) }
    var pendingDeleteRule by remember { mutableStateOf<SpamRuleEntity?>(null) }
    var showClearQuarantineConfirm by rememberSaveable { mutableStateOf(false) }
    var pendingRestoreIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingDeleteQuarantineIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var lastActionAt by remember { mutableLongStateOf(0L) }

    val activeQuarantineIds = remember(uiState.quarantinedMessages) {
        uiState.quarantinedMessages.mapTo(HashSet(uiState.quarantinedMessages.size)) { it.id }
    }
    val senderNamesByKey = remember(uiState.quarantinedSenderNames, uiState.threads) {
        buildMap {
            for (thread in uiState.threads) {
                val name = thread.displayName?.trim().orEmpty()
                if (name.isEmpty() || SmsRepository.isMultiRecipientAddress(thread.address)) continue
                val key = SmsRepository.canonicalAddressKey(thread.address)
                if (key.isNotEmpty() && key !in this) {
                    put(key, name)
                }
            }
            for ((key, name) in uiState.quarantinedSenderNames) {
                val cleanName = name.trim()
                if (key.isNotEmpty() && cleanName.isNotEmpty()) {
                    put(key, cleanName)
                }
            }
        }
    }

    // Clear in-flight guards once items leave the list or after a short timeout on failure.
    LaunchedEffect(activeQuarantineIds, pendingRestoreIds) {
        if (pendingRestoreIds.isNotEmpty()) {
            val stillPresent = pendingRestoreIds.intersect(activeQuarantineIds)
            if (stillPresent.size != pendingRestoreIds.size) {
                pendingRestoreIds = stillPresent
            }
            if (stillPresent.isNotEmpty()) {
                delay(QUARANTINE_ACTION_TIMEOUT_MS)
                pendingRestoreIds = emptySet()
            }
        }
    }

    LaunchedEffect(activeQuarantineIds, pendingDeleteQuarantineIds) {
        if (pendingDeleteQuarantineIds.isNotEmpty()) {
            val stillPresent = pendingDeleteQuarantineIds.intersect(activeQuarantineIds)
            if (stillPresent.size != pendingDeleteQuarantineIds.size) {
                pendingDeleteQuarantineIds = stillPresent
            }
            if (stillPresent.isNotEmpty()) {
                delay(QUARANTINE_ACTION_TIMEOUT_MS)
                pendingDeleteQuarantineIds = emptySet()
            }
        }
    }

    val runActionGuarded: (() -> Unit) -> Unit = { action ->
        val now = SystemClock.elapsedRealtime()
        if (now - lastActionAt >= ACTION_COOLDOWN_MS) {
            lastActionAt = now
            action()
        }
    }

    val showClearAction = selectedTab == BlockedTab.QUARANTINE &&
        uiState.quarantinedMessages.isNotEmpty()
    val showFab = selectedTab == BlockedTab.RULES && uiState.spamRules.isNotEmpty()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            PharosTopBar(
                title = blockedText(
                    isRu,
                    en = "Blocked & Filters",
                    ru = "Фильтры и карантин"
                ),
                actions = {
                    if (showClearAction) {
                        IconButton(
                            onClick = {
                                haptics.tick()
                                showClearQuarantineConfirm = true
                            },
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = blockedText(
                                    isRu,
                                    en = "Clear quarantine",
                                    ru = "Очистить карантин"
                                ),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            if (showFab) {
                FloatingActionButton(
                    onClick = {
                        runActionGuarded {
                            haptics.tick()
                            ruleDialogState = RuleDialogState(editingRule = null)
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(bottom = FloatingDockBottomPadding)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = blockedText(
                            isRu,
                            en = "Add rule",
                            ru = "Добавить правило"
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        val bottomPadding = innerPadding.calculateBottomPadding() +
            FloatingDockBottomPadding +
            if (showFab) FabListClearance else PharosSpacing.md

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(
                start = PharosSpacing.screenHorizontal,
                end = PharosSpacing.screenHorizontal,
                top = innerPadding.calculateTopPadding() + PharosSpacing.xs,
                bottom = bottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            item(key = "segmented_tabs", contentType = "segmented_tabs") {
                BlockedSegmentedTabs(
                    selectedTab = selectedTab,
                    rulesCount = uiState.spamRules.size,
                    quarantineCount = uiState.quarantinedMessages.size,
                    isRu = isRu,
                    onSelectTab = { tab ->
                        if (selectedTab != tab) {
                            haptics.tick()
                            selectedTab = tab
                        }
                    }
                )
            }

            if (!uiState.isDefaultSmsApp) {
                item(key = "default_sms_notice", contentType = "default_sms_notice") {
                    DefaultSmsFilterBanner(
                        isRu = isRu,
                        onRequestDefaultSms = {
                            runActionGuarded {
                                haptics.tick()
                                onRequestDefaultSms()
                            }
                        }
                    )
                }
            }

            when (selectedTab) {
                BlockedTab.RULES -> {
                    when {
                        uiState.isLoading && uiState.spamRules.isEmpty() -> {
                            item(key = "rules_loading", contentType = "loading_skeleton") {
                                PharosLoadingListSkeleton(
                                    rowCount = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        uiState.spamRules.isEmpty() -> {
                            item(key = "rules_empty", contentType = "empty_state") {
                                PharosEmptyState(
                                    icon = Icons.Rounded.Shield,
                                    title = blockedText(
                                        isRu,
                                        en = "No filter rules",
                                        ru = "Нет правил фильтрации"
                                    ),
                                    description = blockedText(
                                        isRu,
                                        en = "Filter messages by number, number prefix, or word to block unwanted SMS or always allow trusted senders.",
                                        ru = "Фильтруйте сообщения по номеру, началу номера или слову в тексте, чтобы блокировать нежелательные SMS или разрешать доверенных отправителей."
                                    ),
                                    actionLabel = blockedText(
                                        isRu,
                                        en = "Add rule",
                                        ru = "Добавить правило"
                                    ),
                                    onAction = {
                                        runActionGuarded {
                                            haptics.tick()
                                            ruleDialogState = RuleDialogState(editingRule = null)
                                        }
                                    }
                                )
                            }
                        }

                        else -> {
                            items(
                                items = uiState.spamRules,
                                key = { rule -> "rule_${rule.id}_${rule.uid}" },
                                contentType = { "spam_rule" }
                            ) { rule ->
                                SpamRuleCard(
                                    rule = rule,
                                    isRu = isRu,
                                    onEdit = {
                                        runActionGuarded {
                                            haptics.tick()
                                            ruleDialogState = RuleDialogState(editingRule = rule)
                                        }
                                    },
                                    onDelete = {
                                        haptics.tick()
                                        pendingDeleteRule = rule
                                    }
                                )
                            }
                        }
                    }
                }

                BlockedTab.QUARANTINE -> {
                    when {
                        uiState.isLoading && uiState.quarantinedMessages.isEmpty() -> {
                            item(key = "quarantine_loading", contentType = "loading_skeleton") {
                                PharosLoadingListSkeleton(
                                    rowCount = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        uiState.quarantinedMessages.isEmpty() -> {
                            item(key = "quarantine_empty", contentType = "empty_state") {
                                PharosEmptyState(
                                    icon = Icons.Rounded.MarkEmailRead,
                                    title = blockedText(
                                        isRu,
                                        en = "Quarantine is empty",
                                        ru = "Карантин пуст"
                                    ),
                                    description = blockedText(
                                        isRu,
                                        en = "Incoming messages caught by your filter rules will appear here so you can review, restore, or delete them.",
                                        ru = "Входящие сообщения, задержанные фильтрами, появятся здесь для проверки, восстановления или удаления."
                                    )
                                )
                            }
                        }

                        else -> {
                            items(
                                items = uiState.quarantinedMessages,
                                key = { msg -> "quar_${msg.id}_${msg.uid}" },
                                contentType = { "quarantined_message" }
                            ) { message ->
                                val isActionPending = message.id in pendingRestoreIds ||
                                    message.id in pendingDeleteQuarantineIds
                                val senderKey = remember(message.sender) {
                                    SmsRepository.canonicalAddressKey(message.sender)
                                }
                                QuarantinedMessageCard(
                                    message = message,
                                    resolvedSenderName = senderNamesByKey[senderKey],
                                    formatter = quarantineFormatter,
                                    zone = zone,
                                    isActionPending = isActionPending,
                                    isRu = isRu,
                                    onRestore = {
                                        if (!isActionPending) {
                                            pendingRestoreIds = pendingRestoreIds + message.id
                                            haptics.confirm()
                                            onRestoreQuarantined(message)
                                        }
                                    },
                                    onDelete = {
                                        if (!isActionPending) {
                                            pendingDeleteQuarantineIds = pendingDeleteQuarantineIds + message.id
                                            haptics.warning()
                                            onDeleteQuarantined(message.id)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    ruleDialogState?.let { dialogState ->
        SpamRuleEditorDialog(
            editingRule = dialogState.editingRule,
            isRu = isRu,
            onSave = { pattern, matchType, action, label ->
                val target = dialogState.editingRule
                ruleDialogState = null
                haptics.confirm()
                onSaveRule(
                    target?.id ?: 0L,
                    target?.uid,
                    pattern,
                    matchType,
                    action,
                    label
                )
            },
            onDismiss = { ruleDialogState = null }
        )
    }

    pendingDeleteRule?.let { rule ->
        var deleteSubmitted by remember(rule.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pendingDeleteRule = null },
            title = {
                Text(blockedText(isRu, en = "Delete rule?", ru = "Удалить правило?"))
            },
            text = {
                Text(
                    blockedText(
                        isRu,
                        en = "Messages matching \"${rule.pattern}\" will no longer be affected by this rule.",
                        ru = "Сообщения, совпадающие с «${rule.pattern}», больше не будут обрабатываться этим правилом."
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !deleteSubmitted,
                    onClick = {
                        if (!deleteSubmitted) {
                            deleteSubmitted = true
                            pendingDeleteRule = null
                            haptics.warning()
                            onDeleteRule(rule.id)
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = blockedText(isRu, en = "Delete", ru = "Удалить"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !deleteSubmitted,
                    onClick = { pendingDeleteRule = null },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = blockedText(isRu, en = "Cancel", ru = "Отмена"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }

    if (showClearQuarantineConfirm && uiState.quarantinedMessages.isNotEmpty()) {
        var clearSubmitted by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showClearQuarantineConfirm = false },
            title = {
                Text(
                    blockedText(
                        isRu,
                        en = "Clear quarantine?",
                        ru = "Очистить карантин?"
                    )
                )
            },
            text = {
                Text(
                    blockedText(
                        isRu,
                        en = "All ${uiState.quarantinedMessages.size} quarantined messages will be permanently deleted from local storage.",
                        ru = "Все сообщения в карантине (${uiState.quarantinedMessages.size}) будут безвозвратно удалены."
                    )
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !clearSubmitted,
                    onClick = {
                        if (!clearSubmitted) {
                            clearSubmitted = true
                            showClearQuarantineConfirm = false
                            haptics.warning()
                            onClearQuarantined()
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = PharosTheme.colors.danger
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = blockedText(isRu, en = "Clear all", ru = "Очистить"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !clearSubmitted,
                    onClick = { showClearQuarantineConfirm = false },
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Text(
                        text = blockedText(isRu, en = "Cancel", ru = "Отмена"),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        )
    }
}

@Composable
private fun BlockedSegmentedTabs(
    selectedTab: BlockedTab,
    rulesCount: Int,
    quarantineCount: Int,
    isRu: Boolean,
    onSelectTab: (BlockedTab) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = SegmentedTrackShape,
        color = PharosTheme.colors.surfaceSubtle
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedTabItem(
                label = blockedText(isRu, en = "Rules", ru = "Правила"),
                count = rulesCount,
                selected = selectedTab == BlockedTab.RULES,
                onClick = { onSelectTab(BlockedTab.RULES) },
                modifier = Modifier.weight(1f)
            )
            SegmentedTabItem(
                label = blockedText(isRu, en = "Quarantine", ru = "Карантин"),
                count = quarantineCount,
                selected = selectedTab == BlockedTab.QUARANTINE,
                onClick = { onSelectTab(BlockedTab.QUARANTINE) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SegmentedTabItem(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        animationSpec = tween(durationMillis = TAB_ANIMATION_MS),
        label = "blocked_tab_bg"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = TAB_ANIMATION_MS),
        label = "blocked_tab_fg"
    )

    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            .clip(SegmentedPillShape)
            .selectable(
                selected = selected,
                role = Role.Tab,
                onClick = onClick
            ),
        shape = SegmentedPillShape,
        color = bgColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = PharosSpacing.sm, vertical = PharosSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = contentColor,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = count.toString(),
                style = PharosTextStyles.tabularNumberCaption.copy(
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (selected) PharosTheme.colors.accentInk else contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DefaultSmsFilterBanner(
    isRu: Boolean,
    onRequestDefaultSms: () -> Unit
) {
    val tint = PharosTheme.colors.warning
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = tint.copy(alpha = NOTICE_BG_ALPHA),
        border = BorderStroke(HAIRLINE_BORDER_WIDTH.dp, tint.copy(alpha = NOTICE_BORDER_ALPHA))
    ) {
        Column(
            modifier = Modifier.padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(NoticeIconSize)
                )
                Text(
                    text = blockedText(
                        isRu,
                        en = "Incoming SMS filtering activates automatically once Pharos Messages is set as your default SMS app. Rules you add now are saved and ready.",
                        ru = "Фильтрация входящих SMS включится автоматически, когда Pharos Messages станет приложением SMS по умолчанию. Созданные правила уже сохраняются."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            FilledTonalButton(
                onClick = onRequestDefaultSms,
                shape = ControlShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
                ),
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = blockedText(
                        isRu,
                        en = "Set as default",
                        ru = "Сделать основным"
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpamRuleCard(
    rule: SpamRuleEntity,
    isRu: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isAllow = rule.action.equals(SpamRuleEntity.ACTION_ALLOW, ignoreCase = true)
    val actionTint = if (isAllow) PharosTheme.colors.success else PharosTheme.colors.danger
    val actionLabel = if (isAllow) {
        blockedText(isRu, en = "Allow", ru = "Разрешить")
    } else {
        blockedText(isRu, en = "Block", ru = "Блокировать")
    }
    val matchLabel = remember(rule.matchType, isRu) { formatMatchTypeLabel(rule.matchType, isRu) }
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HAIRLINE_BORDER_WIDTH.dp, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = PharosSpacing.md,
                    end = PharosSpacing.xxs,
                    top = PharosSpacing.sm,
                    bottom = PharosSpacing.sm
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPill(
                        text = actionLabel,
                        containerColor = actionTint.copy(alpha = BADGE_BG_ALPHA),
                        contentColor = actionTint
                    )
                    StatusPill(
                        text = matchLabel,
                        containerColor = PharosTheme.colors.surfaceSubtle,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val displayPattern = remember(rule.pattern, rule.matchType) {
                    if (rule.matchType.equals(SpamRuleEntity.MATCH_TYPE_EXACT, ignoreCase = true)) {
                        SmsRepository.formatDisplayAddress(rule.pattern).ifBlank { rule.pattern }
                    } else {
                        rule.pattern
                    }
                }
                Text(
                    text = displayPattern,
                    style = PharosTextStyles.tabularNumberBody.copy(
                        fontWeight = FontWeight.Medium
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (rule.label.isNotBlank()) {
                    Text(
                        text = rule.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = blockedText(isRu, en = "Edit rule", ru = "Изменить правило"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(ActionIconSize)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = blockedText(isRu, en = "Delete rule", ru = "Удалить правило"),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(ActionIconSize)
                    )
                }
            }
        }
    }
}

@Composable
private fun QuarantinedMessageCard(
    message: QuarantinedMessageEntity,
    resolvedSenderName: String?,
    formatter: DateTimeFormatter,
    zone: ZoneId,
    isActionPending: Boolean,
    isRu: Boolean,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val formattedTime = remember(message.receivedAtMillis, formatter, zone) {
        formatQuarantineTimestamp(message.receivedAtMillis, formatter, zone)
    }
    val formattedSender = remember(message.sender) {
        SmsRepository.formatDisplayAddress(message.sender).trim()
    }
    val distinctSenderName = remember(resolvedSenderName, formattedSender, message.sender) {
        val cleanName = resolvedSenderName
            ?.let(SmsRepository::sanitizeMmsDisplayText)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return@remember null
        val duplicatesAddress = cleanName.equals(formattedSender, ignoreCase = true) ||
            cleanName.equals(message.sender.trim(), ignoreCase = true)
        if (duplicatesAddress) null else cleanName
    }
    val primarySenderLabel = distinctSenderName
        ?: formattedSender.ifEmpty {
            blockedText(isRu, en = "Unknown sender", ru = "Неизвестный номер")
        }
    val subtitleText = remember(distinctSenderName, formattedSender, formattedTime) {
        when {
            distinctSenderName != null && formattedSender.isNotEmpty() && formattedTime.isNotEmpty() ->
                "$formattedSender · $formattedTime"
            distinctSenderName != null && formattedSender.isNotEmpty() ->
                formattedSender
            else -> formattedTime
        }
    }
    val humanizedReason = remember(message.matchedRuleLabel, isRu) {
        SpamFilterEngine.humanizeMatchReason(message.matchedRuleLabel, isRussian = isRu)
    }
    val border = if (!PharosTheme.colors.isDark) {
        BorderStroke(HAIRLINE_BORDER_WIDTH.dp, PharosTheme.colors.hairline)
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = border
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                PharosAvatar(
                    name = primarySenderLabel,
                    size = QuarantineAvatarSize
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = primarySenderLabel,
                        style = PharosTextStyles.tabularNumberBody.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (subtitleText.isNotEmpty()) {
                        Text(
                            text = subtitleText,
                            style = PharosTextStyles.tabularNumberCaption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (humanizedReason.isNotBlank() && !isLargeFontScale) {
                    StatusPill(
                        text = humanizedReason,
                        containerColor = PharosTheme.colors.danger.copy(alpha = BADGE_BG_ALPHA),
                        contentColor = PharosTheme.colors.danger
                    )
                }
            }

            if (humanizedReason.isNotBlank() && isLargeFontScale) {
                StatusPill(
                    text = humanizedReason,
                    containerColor = PharosTheme.colors.danger.copy(alpha = BADGE_BG_ALPHA),
                    contentColor = PharosTheme.colors.danger
                )
            }

            Text(
                text = message.body.ifBlank {
                    blockedText(isRu, en = "(Empty message)", ru = "(Пустое сообщение)")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    enabled = !isActionPending,
                    onClick = onRestore,
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(SmallButtonIconSize)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = blockedText(isRu, en = "Restore", ru = "Восстановить"),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    enabled = !isActionPending,
                    onClick = onDelete,
                    modifier = Modifier.size(PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = blockedText(
                            isRu,
                            en = "Delete message",
                            ru = "Удалить сообщение"
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(ActionIconSize)
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(containerColor)
            .padding(horizontal = PharosSpacing.xs, vertical = 3.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SpamRuleEditorDialog(
    editingRule: SpamRuleEntity?,
    isRu: Boolean,
    onSave: (pattern: String, matchType: String, action: String, label: String) -> Unit,
    onDismiss: () -> Unit
) {
    var action by rememberSaveable(editingRule?.id) {
        mutableStateOf(
            if (editingRule?.action.equals(SpamRuleEntity.ACTION_ALLOW, ignoreCase = true)) {
                SpamRuleEntity.ACTION_ALLOW
            } else {
                SpamRuleEntity.ACTION_BLOCK
            }
        )
    }
    var matchType by rememberSaveable(editingRule?.id) {
        mutableStateOf(
            when (editingRule?.matchType?.uppercase(Locale.ROOT)) {
                SpamRuleEntity.MATCH_TYPE_PREFIX -> SpamRuleEntity.MATCH_TYPE_PREFIX
                SpamRuleEntity.MATCH_TYPE_KEYWORD -> SpamRuleEntity.MATCH_TYPE_KEYWORD
                else -> SpamRuleEntity.MATCH_TYPE_EXACT
            }
        )
    }
    var pattern by rememberSaveable(editingRule?.id) {
        mutableStateOf(editingRule?.pattern.orEmpty())
    }
    var label by rememberSaveable(editingRule?.id) {
        mutableStateOf(editingRule?.label.orEmpty())
    }
    var showPatternError by rememberSaveable { mutableStateOf(false) }
    var saveSubmitted by remember(editingRule?.id) { mutableStateOf(false) }

    val actionOptions = remember(isRu) {
        listOf(
            SpamRuleEntity.ACTION_BLOCK to blockedText(isRu, en = "Block", ru = "Блокировать"),
            SpamRuleEntity.ACTION_ALLOW to blockedText(isRu, en = "Allow", ru = "Разрешить")
        )
    }
    val matchTypeOptions = remember(isRu) {
        listOf(
            SpamRuleEntity.MATCH_TYPE_EXACT to formatMatchTypeLabel(SpamRuleEntity.MATCH_TYPE_EXACT, isRu),
            SpamRuleEntity.MATCH_TYPE_PREFIX to formatMatchTypeLabel(SpamRuleEntity.MATCH_TYPE_PREFIX, isRu),
            SpamRuleEntity.MATCH_TYPE_KEYWORD to formatMatchTypeLabel(SpamRuleEntity.MATCH_TYPE_KEYWORD, isRu)
        )
    }

    val isEditing = editingRule != null
    val title = if (isEditing) {
        blockedText(isRu, en = "Edit filter rule", ru = "Изменить правило")
    } else {
        blockedText(isRu, en = "Add filter rule", ru = "Новое правило")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                Text(
                    text = blockedText(isRu, en = "Action", ru = "Действие"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OptionChipRow(
                    options = actionOptions,
                    selectedKey = action,
                    accentForKey = { key ->
                        if (key == SpamRuleEntity.ACTION_ALLOW) {
                            PharosTheme.colors.success
                        } else {
                            PharosTheme.colors.danger
                        }
                    },
                    onSelect = { action = it }
                )

                Text(
                    text = blockedText(isRu, en = "Match by", ru = "Тип правила"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OptionChipRow(
                    options = matchTypeOptions,
                    selectedKey = matchType,
                    accentForKey = { MaterialTheme.colorScheme.primary },
                    onSelect = { matchType = it }
                )

                Spacer(modifier = Modifier.height(2.dp))

                OutlinedTextField(
                    value = pattern,
                    onValueChange = { raw ->
                        pattern = raw.take(MAX_RULE_PATTERN_LENGTH)
                        if (showPatternError && raw.isNotBlank()) {
                            showPatternError = false
                        }
                    },
                    label = {
                        Text(
                            text = when (matchType) {
                                SpamRuleEntity.MATCH_TYPE_KEYWORD -> blockedText(isRu, en = "Word or phrase in text", ru = "Слово или фраза в тексте")
                                SpamRuleEntity.MATCH_TYPE_PREFIX -> blockedText(isRu, en = "Start of number or sender", ru = "Начало номера или отправителя")
                                else -> blockedText(isRu, en = "Number or sender", ru = "Номер или отправитель")
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    isError = showPatternError,
                    supportingText = if (showPatternError) {
                        {
                            Text(
                                blockedText(
                                    isRu,
                                    en = "Enter a number, prefix, or word",
                                    ru = "Введите номер, начало номера или слово"
                                )
                            )
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    textStyle = PharosTextStyles.tabularNumberBody,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(MAX_RULE_LABEL_LENGTH) },
                    label = {
                        Text(
                            text = blockedText(isRu, en = "Note (optional)", ru = "Заметка (необязательно)"),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !saveSubmitted,
                onClick = {
                    val trimmedPattern = pattern.trim()
                    if (trimmedPattern.isEmpty()) {
                        showPatternError = true
                    } else if (!saveSubmitted) {
                        saveSubmitted = true
                        onSave(trimmedPattern, matchType, action, label.trim())
                    }
                },
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = blockedText(isRu, en = "Save", ru = "Сохранить"),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !saveSubmitted,
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = blockedText(isRu, en = "Cancel", ru = "Отмена"),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

@Composable
private fun OptionChipRow(
    options: List<Pair<String, String>>,
    selectedKey: String,
    accentForKey: @Composable (String) -> Color,
    onSelect: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        options.forEach { (key, displayLabel) ->
            val selected = key == selectedKey
            val accent = accentForKey(key)
            val bgColor = if (selected) accent.copy(alpha = BADGE_BG_ALPHA) else PharosTheme.colors.surfaceSubtle
            val textColor = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
            val border = if (selected) {
                BorderStroke(1.dp, accent.copy(alpha = 0.45f))
            } else {
                BorderStroke(HAIRLINE_BORDER_WIDTH.dp, PharosTheme.colors.hairline)
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                    .clip(ChipShape)
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = { onSelect(key) }
                    ),
                shape = ChipShape,
                color = bgColor,
                border = border
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = PharosSpacing.xs, vertical = PharosSpacing.xs),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = textColor,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun formatMatchTypeLabel(matchType: String, isRu: Boolean): String =
    when (matchType.uppercase(Locale.ROOT)) {
        SpamRuleEntity.MATCH_TYPE_PREFIX -> blockedText(isRu, en = "Number prefix", ru = "Начало номера")
        SpamRuleEntity.MATCH_TYPE_KEYWORD -> blockedText(isRu, en = "Word", ru = "Слово")
        else -> blockedText(isRu, en = "Number", ru = "Номер")
    }

private fun formatQuarantineTimestamp(
    timestampMillis: Long,
    formatter: DateTimeFormatter,
    zone: ZoneId
): String {
    if (timestampMillis <= 0L) return ""
    return formatter.format(Instant.ofEpochMilli(timestampMillis).atZone(zone))
}

private fun blockedText(isRu: Boolean, en: String, ru: String): String =
    if (isRu) ru else en
