package team.pharos.dialer.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import team.pharos.common.PhoneNormalizer
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosSectionHeader
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.data.RecordingRuleEntity
import team.pharos.dialer.recording.AutoRecordMode

internal const val CONTENT_TYPE_RULE_LEGAL_WARNING = "legal_warning"
internal const val CONTENT_TYPE_RULE_MODE_SECTION = "recording_rule_mode"
internal const val CONTENT_TYPE_RULE_EMPTY_STATE = "empty_recording_rules"
internal const val CONTENT_TYPE_RULE_SECTION_HEADER = "recording_rule_section_header"
internal const val CONTENT_TYPE_RECORDING_RULE_ROW = "recording_rule_row"
internal const val RECORDING_RULE_MIN_TOUCH_TARGET_DP = 48

internal enum class RecordingRuleKind {
    ALLOW,
    DENY
}

private const val ACTION_ALLOW = "ALLOW"
private const val MAX_PHONE_LENGTH = 64
private const val MAX_LABEL_LENGTH = 80
private const val MIN_SHORT_DIGITS = 2
private const val BADGE_BACKGROUND_ALPHA = 0.12f
private const val ACTION_DEBOUNCE_MS = 600L
private const val NANOS_PER_MS = 1_000_000L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val ENUM_PREFIX_REGEX = Regex(
    """^(?:ALLOW|DENY|ALLOWLIST|DENYLIST|ALLOWLIST_ONLY|EXCEPT_DENYLIST|ALL_CALLS|UNKNOWN_ONLY|AUTO_RECORD|RECORD_ALLOW|RECORD_DENY|RULE_ALLOW|RULE_DENY|BLOCKED|EXCLUDED)(?:_[A-Z0-9]+)*\s*[:\-–—]\s*"""
)
private val STANDALONE_ENUM_TOKEN_REGEX = Regex(
    """^(?:ALLOW|DENY|ALLOWLIST|DENYLIST|ALLOWLIST_ONLY|EXCEPT_DENYLIST|ALL_CALLS|UNKNOWN_ONLY|AUTO_RECORD|RECORD_ALLOW|RECORD_DENY|RULE_ALLOW|RULE_DENY|BLOCKED|EXCLUDED|OFF)(?:_[A-Z0-9]+)*$"""
)

private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val FabBottomClearance = 88.dp
private val DeleteIconSize = 20.dp
private val RuleRowMinHeight = 64.dp
private val GroupedCardBorderWidth = 0.5.dp
private val GroupedCardShapeSingle = RoundedCornerShape(PharosCornerRadius.surface)
private val GroupedCardShapeTop = RoundedCornerShape(
    topStart = PharosCornerRadius.surface,
    topEnd = PharosCornerRadius.surface
)
private val GroupedCardShapeBottom = RoundedCornerShape(
    bottomStart = PharosCornerRadius.surface,
    bottomEnd = PharosCornerRadius.surface
)

internal fun resolveRecordingRuleKind(rawAction: String): RecordingRuleKind =
    if (rawAction.trim().equals(ACTION_ALLOW, ignoreCase = true)) {
        RecordingRuleKind.ALLOW
    } else {
        RecordingRuleKind.DENY
    }

internal fun formatRecordingRuleActionLabel(kind: RecordingRuleKind, isRu: Boolean): String = when (kind) {
    RecordingRuleKind.ALLOW -> if (isRu) "Записывать" else "Allow"
    RecordingRuleKind.DENY -> if (isRu) "Исключение" else "Exclude"
}

internal fun formatAutoRecordModeLabel(mode: AutoRecordMode, isRu: Boolean): String = when (mode) {
    AutoRecordMode.OFF -> if (isRu) "Вручную" else "Manual only"
    AutoRecordMode.ALL_CALLS -> if (isRu) "Все вызовы" else "All calls"
    AutoRecordMode.UNKNOWN_ONLY -> if (isRu) "Только неизвестные" else "Unknown numbers only"
    AutoRecordMode.ALLOWLIST_ONLY -> if (isRu) "Только список разрешённых" else "Allowlist only"
    AutoRecordMode.EXCEPT_DENYLIST -> if (isRu) "Кроме списка исключений" else "Except denylist"
}

internal fun sanitizeRecordingRuleLabel(rawLabel: String): String {
    val trimmed = rawLabel.trim()
    if (trimmed.isEmpty()) return ""
    if (STANDALONE_ENUM_TOKEN_REGEX.matches(trimmed)) return ""
    val stripped = ENUM_PREFIX_REGEX.replaceFirst(trimmed, "").trim()
    return if (STANDALONE_ENUM_TOKEN_REGEX.matches(stripped)) "" else stripped
}

internal fun formatRecordingRulePhone(rawNumber: String): String {
    val trimmed = rawNumber.trim()
    if (trimmed.isEmpty()) return ""
    return PhoneNormalizer.format(trimmed).ifBlank { trimmed }
}

internal fun buildRecordingRuleItemKey(rule: RecordingRuleEntity, index: Int = 0): String =
    if (rule.id > 0L) {
        "rule_${rule.id}"
    } else {
        "rule_unsaved_${index}_${rule.action.trim().uppercase(Locale.ROOT)}_${rule.targetNumber.trim()}"
    }

private fun Modifier.groupedRuleItemChrome(
    isFirst: Boolean,
    isLast: Boolean,
    backgroundColor: Color,
    borderColor: Color?
): Modifier {
    val shape = when {
        isFirst && isLast -> GroupedCardShapeSingle
        isFirst -> GroupedCardShapeTop
        isLast -> GroupedCardShapeBottom
        else -> RectangleShape
    }
    val base = this
        .clip(shape)
        .background(backgroundColor)
    if (borderColor == null) return base
    return base.drawWithContent {
        drawContent()
        val strokePx = GroupedCardBorderWidth.toPx()
        val half = strokePx / 2f
        val w = size.width
        val h = size.height
        val radiusPx = PharosCornerRadius.surface.toPx().coerceAtMost(minOf(w, h) / 2f)
        val diameter = (radiusPx - half).coerceAtLeast(0f) * 2f
        val stroke = Stroke(width = strokePx)
        when {
            isFirst && isLast -> {
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(half, half),
                    size = Size((w - strokePx).coerceAtLeast(0f), (h - strokePx).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(
                        (radiusPx - half).coerceAtLeast(0f),
                        (radiusPx - half).coerceAtLeast(0f)
                    ),
                    style = stroke
                )
            }
            isFirst -> {
                val path = Path().apply {
                    moveTo(half, h)
                    lineTo(half, radiusPx)
                    arcTo(Rect(half, half, half + diameter, half + diameter), 180f, 90f, false)
                    lineTo(w - radiusPx, half)
                    arcTo(Rect(w - half - diameter, half, w - half, half + diameter), 270f, 90f, false)
                    lineTo(w - half, h)
                }
                drawPath(path = path, color = borderColor, style = stroke)
            }
            isLast -> {
                val path = Path().apply {
                    moveTo(half, 0f)
                    lineTo(half, h - radiusPx)
                    arcTo(Rect(half, h - half - diameter, half + diameter, h - half), 180f, -90f, false)
                    lineTo(w - radiusPx, h - half)
                    arcTo(Rect(w - half - diameter, h - half - diameter, w - half, h - half), 90f, -90f, false)
                    lineTo(w - half, 0f)
                }
                drawPath(path = path, color = borderColor, style = stroke)
            }
            else -> {
                drawLine(color = borderColor, start = Offset(half, 0f), end = Offset(half, h), strokeWidth = strokePx)
                drawLine(color = borderColor, start = Offset(w - half, 0f), end = Offset(w - half, h), strokeWidth = strokePx)
            }
        }
    }
}

private data class RecordingRulesStrings(
    val title: String,
    val backContentDescription: String,
    val modeSectionTitle: String,
    val modeAllowlistTitle: String,
    val modeAllowlistDesc: String,
    val modeDenylistTitle: String,
    val modeDenylistDesc: String,
    val sectionAllowed: String,
    val sectionExcluded: String,
    val addRule: String,
    val deleteRule: String,
    val emptyAllowlistTitle: String,
    val emptyAllowlistDesc: String,
    val emptyDenylistTitle: String,
    val emptyDenylistDesc: String,
    val dialogTitleAllow: String,
    val dialogTitleDeny: String,
    val dialogPhoneLabel: String,
    val dialogPhoneHint: String,
    val dialogPhoneError: String,
    val dialogLabelField: String,
    val saveAction: String,
    val cancelAction: String
)

private fun recordingRulesStrings(isRu: Boolean): RecordingRulesStrings = if (isRu) {
    RecordingRulesStrings(
        title = "Правила записи",
        backContentDescription = "Назад",
        modeSectionTitle = "Режим автоматической записи",
        modeAllowlistTitle = "Только список разрешённых",
        modeAllowlistDesc = "Записывать только номера, добавленные в разрешённый список",
        modeDenylistTitle = "Кроме списка исключений",
        modeDenylistDesc = "Записывать все звонки, кроме указанных исключений",
        sectionAllowed = "Разрешённые номера",
        sectionExcluded = "Исключённые номера",
        addRule = "Добавить правило",
        deleteRule = "Удалить правило",
        emptyAllowlistTitle = "Список разрешённых пуст",
        emptyAllowlistDesc = "Добавьте номера телефонов, разговоры с которыми нужно записывать автоматически.",
        emptyDenylistTitle = "Список исключений пуст",
        emptyDenylistDesc = "Добавьте номера телефонов, для которых автоматическая запись будет отключена.",
        dialogTitleAllow = "Разрешить запись для номера",
        dialogTitleDeny = "Исключить номер из записи",
        dialogPhoneLabel = "Номер телефона",
        dialogPhoneHint = "+7 900 123-45-67",
        dialogPhoneError = "Введите корректный номер телефона",
        dialogLabelField = "Метка (необязательно)",
        saveAction = "Сохранить",
        cancelAction = "Отмена"
    )
} else {
    RecordingRulesStrings(
        title = "Recording rules",
        backContentDescription = "Back",
        modeSectionTitle = "Automatic recording mode",
        modeAllowlistTitle = "Allowlist only",
        modeAllowlistDesc = "Record only calls matching numbers in your allowlist",
        modeDenylistTitle = "Except denylist",
        modeDenylistDesc = "Record all calls except numbers excluded below",
        sectionAllowed = "Allowed numbers",
        sectionExcluded = "Excluded numbers",
        addRule = "Add rule",
        deleteRule = "Delete rule",
        emptyAllowlistTitle = "No allowed numbers yet",
        emptyAllowlistDesc = "Add phone numbers that should be recorded automatically.",
        emptyDenylistTitle = "No excluded numbers yet",
        emptyDenylistDesc = "Add phone numbers to skip during automatic recording.",
        dialogTitleAllow = "Allow recording for number",
        dialogTitleDeny = "Exclude number from recording",
        dialogPhoneLabel = "Phone number",
        dialogPhoneHint = "+7 900 123-45-67",
        dialogPhoneError = "Enter a valid phone number",
        dialogLabelField = "Label (optional)",
        saveAction = "Save",
        cancelAction = "Cancel"
    )
}

@Composable
fun RecordingRulesScreen(
    mode: AutoRecordMode,
    rules: List<RecordingRuleEntity>,
    onModeChange: (AutoRecordMode) -> Unit,
    onAddRule: (String, String?) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    legalConsentAcknowledged: Boolean = false,
    onAcknowledgeLegalConsent: () -> Unit = {},
    onAcknowledgeAndChangeMode: ((AutoRecordMode) -> Unit)? = null
) {
    val haptics = rememberPharosHaptics()
    val configuration = LocalConfiguration.current
    val isRu = remember(configuration) {
        val primaryLocale = if (configuration.locales.isEmpty) {
            Locale.getDefault()
        } else {
            configuration.locales[0] ?: Locale.getDefault()
        }
        primaryLocale.language.equals("ru", ignoreCase = true)
    }
    val strings = remember(isRu) { recordingRulesStrings(isRu) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var pendingModeName by rememberSaveable { mutableStateOf<String?>(null) }
    var showLegalInfoDialog by rememberSaveable { mutableStateOf(false) }
    val pendingMode = remember(pendingModeName) {
        pendingModeName?.let { saved -> AutoRecordMode.entries.firstOrNull { it.name == saved } }
    }
    val lastDeleteAtMs = remember { HashMap<Long, Long>() }

    LaunchedEffect(rules) {
        val validIds = rules.mapTo(HashSet(rules.size)) { it.id }
        lastDeleteAtMs.keys.retainAll(validIds)
    }

    val allowRules = remember(rules) {
        rules.filter { resolveRecordingRuleKind(it.action) == RecordingRuleKind.ALLOW }
    }
    val denyRules = remember(rules) {
        rules.filter { resolveRecordingRuleKind(it.action) == RecordingRuleKind.DENY }
    }

    val handleDeleteRule: (Long) -> Unit = { id ->
        val nowMs = System.nanoTime() / NANOS_PER_MS
        val lastMs = lastDeleteAtMs[id]
        if (lastMs == null || nowMs - lastMs >= ACTION_DEBOUNCE_MS) {
            lastDeleteAtMs[id] = nowMs
            haptics.warning()
            onDeleteRule(id)
        }
    }

    val openAddDialog: () -> Unit = {
        if (!showAddDialog) {
            haptics.tick()
            showAddDialog = true
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            PharosTopBar(
                title = strings.title,
                onBack = {
                    haptics.tick()
                    onBack()
                },
                backContentDescription = strings.backContentDescription
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = openAddDialog,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = strings.addRule
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
        ) {
            val cardSurfaceColor = MaterialTheme.colorScheme.surface
            val cardBorderColor = if (!PharosTheme.colors.isDark) PharosTheme.colors.hairline else null

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = innerPadding.calculateTopPadding() + PharosSpacing.xs,
                    bottom = innerPadding.calculateBottomPadding() + FabBottomClearance
                )
            ) {
                item(
                    key = "legal_warning",
                    contentType = CONTENT_TYPE_RULE_LEGAL_WARNING
                ) {
                    RecordingLegalWarningCard(
                        onClick = {
                            haptics.tick()
                            showLegalInfoDialog = true
                        }
                    )
                }

                item(
                    key = "recording_rule_mode",
                    contentType = CONTENT_TYPE_RULE_MODE_SECTION
                ) {
                    RecordingRuleModeSection(
                        selectedMode = mode,
                        isRu = isRu,
                        strings = strings,
                        onSelectMode = { nextMode ->
                            if (nextMode != mode) {
                                if (nextMode != AutoRecordMode.OFF && !legalConsentAcknowledged) {
                                    haptics.warning()
                                    pendingModeName = nextMode.name
                                } else {
                                    haptics.tick()
                                    onModeChange(nextMode)
                                }
                            }
                        },
                        modifier = Modifier.padding(top = PharosSpacing.lg)
                    )
                }

                if (allowRules.isEmpty() && denyRules.isEmpty()) {
                    item(
                        key = "empty_recording_rules",
                        contentType = CONTENT_TYPE_RULE_EMPTY_STATE
                    ) {
                        val isDenylist = mode == AutoRecordMode.EXCEPT_DENYLIST
                        Box(modifier = Modifier.padding(top = PharosSpacing.lg)) {
                            PharosEmptyState(
                                icon = Icons.Rounded.Mic,
                                title = if (isDenylist) {
                                    strings.emptyDenylistTitle
                                } else {
                                    strings.emptyAllowlistTitle
                                },
                                description = if (isDenylist) {
                                    strings.emptyDenylistDesc
                                } else {
                                    strings.emptyAllowlistDesc
                                },
                                actionLabel = strings.addRule,
                                onAction = openAddDialog
                            )
                        }
                    }
                }

                if (allowRules.isNotEmpty()) {
                    item(
                        key = "allowed_recording_rules_header",
                        contentType = CONTENT_TYPE_RULE_SECTION_HEADER
                    ) {
                        PharosSectionHeader(
                            title = strings.sectionAllowed,
                            modifier = Modifier.padding(top = PharosSpacing.lg)
                        )
                    }
                    val allowLastIndex = allowRules.lastIndex
                    itemsIndexed(
                        items = allowRules,
                        key = { index, rule -> buildRecordingRuleItemKey(rule, index) },
                        contentType = { _, _ -> CONTENT_TYPE_RECORDING_RULE_ROW }
                    ) { index, rule ->
                        val isFirst = index == 0
                        val isLast = index == allowLastIndex
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupedRuleItemChrome(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    backgroundColor = cardSurfaceColor,
                                    borderColor = cardBorderColor
                                )
                        ) {
                            RecordingRuleRow(
                                rule = rule,
                                isRu = isRu,
                                badgeTint = PharosTheme.colors.success,
                                deleteContentDescription = strings.deleteRule,
                                onDelete = { handleDeleteRule(rule.id) }
                            )
                            if (!isLast) {
                                PharosInsetDivider(startIndent = PharosSpacing.md)
                            }
                        }
                    }
                }

                if (denyRules.isNotEmpty()) {
                    item(
                        key = "excluded_recording_rules_header",
                        contentType = CONTENT_TYPE_RULE_SECTION_HEADER
                    ) {
                        PharosSectionHeader(
                            title = strings.sectionExcluded,
                            modifier = Modifier.padding(top = PharosSpacing.lg)
                        )
                    }
                    val denyLastIndex = denyRules.lastIndex
                    itemsIndexed(
                        items = denyRules,
                        key = { index, rule -> buildRecordingRuleItemKey(rule, index) },
                        contentType = { _, _ -> CONTENT_TYPE_RECORDING_RULE_ROW }
                    ) { index, rule ->
                        val isFirst = index == 0
                        val isLast = index == denyLastIndex
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .groupedRuleItemChrome(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    backgroundColor = cardSurfaceColor,
                                    borderColor = cardBorderColor
                                )
                        ) {
                            RecordingRuleRow(
                                rule = rule,
                                isRu = isRu,
                                badgeTint = PharosTheme.colors.danger,
                                deleteContentDescription = strings.deleteRule,
                                onDelete = { handleDeleteRule(rule.id) }
                            )
                            if (!isLast) {
                                PharosInsetDivider(startIndent = PharosSpacing.md)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddRecordingRuleDialog(
            isDenylistMode = mode == AutoRecordMode.EXCEPT_DENYLIST,
            strings = strings,
            onAdd = { phoneNumber, label ->
                if (showAddDialog) {
                    showAddDialog = false
                    haptics.confirm()
                    onAddRule(phoneNumber, label)
                }
            },
            onDismiss = {
                if (showAddDialog) {
                    showAddDialog = false
                }
            }
        )
    }

    val targetPendingMode = pendingMode
    if (targetPendingMode != null) {
        RecordingLegalWarningDialog(
            requireConsent = true,
            onConfirm = {
                pendingModeName = null
                haptics.confirm()
                val atomicUpdate = onAcknowledgeAndChangeMode
                if (atomicUpdate != null) {
                    atomicUpdate(targetPendingMode)
                } else {
                    onAcknowledgeLegalConsent()
                    onModeChange(targetPendingMode)
                }
            },
            onDismiss = {
                pendingModeName = null
            }
        )
    } else if (showLegalInfoDialog) {
        RecordingLegalWarningDialog(
            requireConsent = !legalConsentAcknowledged,
            onConfirm = {
                showLegalInfoDialog = false
                haptics.confirm()
                onAcknowledgeLegalConsent()
            },
            onDismiss = {
                showLegalInfoDialog = false
            }
        )
    }
}

@Composable
private fun RecordingRuleModeSection(
    selectedMode: AutoRecordMode,
    isRu: Boolean,
    strings: RecordingRulesStrings,
    onSelectMode: (AutoRecordMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = remember(strings) {
        listOf(
            Triple(
                AutoRecordMode.ALLOWLIST_ONLY,
                strings.modeAllowlistTitle,
                strings.modeAllowlistDesc
            ),
            Triple(
                AutoRecordMode.EXCEPT_DENYLIST,
                strings.modeDenylistTitle,
                strings.modeDenylistDesc
            )
        )
    }
    val modeFooter = if (selectedMode != AutoRecordMode.ALLOWLIST_ONLY &&
        selectedMode != AutoRecordMode.EXCEPT_DENYLIST
    ) {
        val currentLabel = formatAutoRecordModeLabel(selectedMode, isRu)
        if (isRu) "Текущий режим: $currentLabel" else "Current mode: $currentLabel"
    } else {
        null
    }

    PharosGroupedSection(
        title = strings.modeSectionTitle,
        footer = modeFooter,
        modifier = modifier
    ) {
        Column(modifier = Modifier.selectableGroup()) {
            options.forEachIndexed { index, (optionMode, title, subtitle) ->
                val isSelected = selectedMode == optionMode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelectMode(optionMode) }
                        )
                        .padding(
                            horizontal = PharosSpacing.md,
                            vertical = PharosSpacing.sm
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = null
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.sm))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyLarge,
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
                }
                if (index < options.lastIndex) {
                    PharosInsetDivider(startIndent = PharosSpacing.listInsetStart)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingRuleRow(
    rule: RecordingRuleEntity,
    isRu: Boolean,
    badgeTint: Color,
    deleteContentDescription: String,
    onDelete: () -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val formattedNumber = remember(rule.targetNumber) {
        formatRecordingRulePhone(rule.targetNumber)
    }
    val sanitizedLabel = remember(rule.label) {
        sanitizeRecordingRuleLabel(rule.label)
    }
    val actionLabel = remember(rule.action, isRu) {
        formatRecordingRuleActionLabel(resolveRecordingRuleKind(rule.action), isRu)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = RuleRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.xxs,
                top = 10.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
        ) {
            if (isLargeFontScale) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xxs)
                ) {
                    Text(
                        text = formattedNumber,
                        style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    RecordingActionBadge(
                        label = actionLabel,
                        tint = badgeTint
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = formattedNumber,
                        style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    RecordingActionBadge(
                        label = actionLabel,
                        tint = badgeTint
                    )
                }
            }
            if (sanitizedLabel.isNotEmpty()) {
                Text(
                    text = sanitizedLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.width(PharosSpacing.xxs))

        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = deleteContentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(DeleteIconSize)
            )
        }
    }
}

@Composable
private fun RecordingActionBadge(
    label: String,
    tint: Color
) {
    Box(
        modifier = Modifier
            .clip(ChipShape)
            .background(tint.copy(alpha = BADGE_BACKGROUND_ALPHA))
            .padding(horizontal = PharosSpacing.xs, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AddRecordingRuleDialog(
    isDenylistMode: Boolean,
    strings: RecordingRulesStrings,
    onAdd: (phoneNumber: String, label: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var phoneInput by rememberSaveable { mutableStateOf("") }
    var labelInput by rememberSaveable { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }

    val trimmedPhone = phoneInput.trim()
    val resolvedPhone = remember(trimmedPhone) { resolveValidRulePhone(trimmedPhone) }
    val showValidationError = trimmedPhone.isNotEmpty() && resolvedPhone == null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = if (isDenylistMode) strings.dialogTitleDeny else strings.dialogTitleAllow,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
            ) {
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { next ->
                        if (next.length <= MAX_PHONE_LENGTH) {
                            phoneInput = next
                        }
                    },
                    label = { Text(strings.dialogPhoneLabel) },
                    placeholder = { Text(strings.dialogPhoneHint) },
                    supportingText = if (showValidationError) {
                        {
                            Text(
                                text = strings.dialogPhoneError,
                                color = PharosTheme.colors.danger
                            )
                        }
                    } else {
                        null
                    },
                    isError = showValidationError,
                    singleLine = true,
                    textStyle = PharosTextStyles.tabularNumberBody,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { next ->
                        if (next.length <= MAX_LABEL_LENGTH) {
                            labelInput = next
                        }
                    },
                    label = { Text(strings.dialogLabelField) },
                    singleLine = true,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val target = resolvedPhone
                    if (target != null && !submitted) {
                        submitted = true
                        val cleanLabel = labelInput.trim().takeIf { it.isNotEmpty() }
                        onAdd(target, cleanLabel)
                    }
                },
                enabled = resolvedPhone != null && !submitted,
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = strings.saveAction,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = strings.cancelAction,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    )
}

private fun resolveValidRulePhone(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > MAX_PHONE_LENGTH) return null
    PhoneNormalizer.normalize(trimmed)?.let { return it }
    if (!trimmed.startsWith('+') &&
        !trimmed.contains('*') &&
        !trimmed.contains('#') &&
        PhoneNormalizer.isShortOrServiceCode(trimmed)
    ) {
        return PhoneNormalizer.searchableDigits(trimmed).takeIf { it.length >= MIN_SHORT_DIGITS }
    }
    return null
}
