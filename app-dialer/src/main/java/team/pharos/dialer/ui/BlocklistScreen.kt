package team.pharos.dialer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import java.util.Locale
import team.pharos.design.chrome.PharosTopBar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosGroupedSection
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosListRow
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles
import team.pharos.dialer.R
import team.pharos.dialer.data.BlocklistRuleEntity
import team.pharos.dialer.telecom.BlockDecision
import team.pharos.dialer.telecom.BlockMatchType
import team.pharos.dialer.telecom.BlockRule
import team.pharos.dialer.telecom.BlocklistMatcher

private const val MAX_LABEL_LENGTH = 64
private const val BADGE_BACKGROUND_ALPHA = 0.12f
private const val REASON_HIDDEN = "hidden"
private const val REASON_ALLOWLIST = "allowlist"
private const val ACTION_DEBOUNCE_MS = 600L
private const val NANOS_PER_MS = 1_000_000L
private const val LARGE_FONT_SCALE_THRESHOLD = 1.3f

private val ControlShape = RoundedCornerShape(PharosCornerRadius.control)
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private val FabBottomClearance = 88.dp
private val StatusIconSize = 18.dp
private val DeleteIconSize = 20.dp
private val RuleRowMinHeight = 60.dp

@Composable
fun BlocklistScreen(
    rules: List<BlocklistRuleEntity>,
    blockHiddenNumbers: Boolean,
    onBack: () -> Unit,
    onToggleBlockHidden: (Boolean) -> Unit,
    onAddRule: (pattern: String, matchType: BlockMatchType, label: String, isAllowlist: Boolean) -> Unit,
    onDeleteRule: (Long) -> Unit,
    onExportRules: () -> Unit,
    onImportRules: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var testInput by rememberSaveable { mutableStateOf("") }
    val lastDeleteAtMs = remember { HashMap<Long, Long>() }

    LaunchedEffect(rules) {
        val validIds = rules.mapTo(HashSet(rules.size)) { it.id }
        lastDeleteAtMs.keys.retainAll(validIds)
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

    val blockRules = remember(rules) { rules.filter { !it.isAllowlist } }
    val allowRules = remember(rules) { rules.filter { it.isAllowlist } }
    val matcherRules = remember(rules) { rules.mapNotNull(BlocklistRuleEntity::toBlockRuleOrNull) }
    val testDecision = remember(testInput, matcherRules, blockHiddenNumbers) {
        if (testInput.isBlank()) {
            null
        } else {
            BlocklistMatcher.evaluate(
                incomingNumber = testInput,
                rules = matcherRules,
                blockHiddenNumbers = blockHiddenNumbers
            )
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            PharosTopBar(
                title = stringResource(R.string.blocklist_title),
                onBack = {
                    haptics.tick()
                    onBack()
                },
                backContentDescription = stringResource(R.string.blocklist_back),
                actions = {
                    BlocklistOverflowMenu(
                        onImportRules = {
                            haptics.tick()
                            onImportRules()
                        },
                        onExportRules = {
                            haptics.tick()
                            onExportRules()
                        }
                    )
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (!showAddDialog) {
                        haptics.tick()
                        showAddDialog = true
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.blocklist_add_rule)
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = PharosSpacing.screenHorizontal,
                    end = PharosSpacing.screenHorizontal,
                    top = innerPadding.calculateTopPadding() + PharosSpacing.xs,
                    bottom = innerPadding.calculateBottomPadding() + FabBottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(PharosSpacing.lg)
            ) {
                item(key = "screening_settings") {
                    PharosGroupedSection(title = stringResource(R.string.blocklist_section_screening)) {
                        PharosListRow(
                            title = stringResource(R.string.blocklist_block_hidden),
                            subtitle = stringResource(R.string.blocklist_block_hidden_desc),
                            trailing = {
                                Switch(
                                    checked = blockHiddenNumbers,
                                    onCheckedChange = { enabled ->
                                        haptics.tick()
                                        onToggleBlockHidden(enabled)
                                    }
                                )
                            },
                            onClick = {
                                haptics.tick()
                                onToggleBlockHidden(!blockHiddenNumbers)
                            }
                        )
                    }
                }

                item(key = "rule_tester") {
                    RuleTesterSection(
                        testInput = testInput,
                        decision = testDecision,
                        onTestInputChange = { testInput = it },
                        onClearInput = {
                            haptics.tick()
                            testInput = ""
                        }
                    )
                }

                if (blockRules.isEmpty() && allowRules.isEmpty()) {
                    item(key = "empty_rules") {
                        PharosEmptyState(
                            icon = Icons.Rounded.Shield,
                            title = stringResource(R.string.blocklist_empty_title),
                            description = stringResource(R.string.blocklist_empty_desc)
                        )
                    }
                }

                if (blockRules.isNotEmpty()) {
                    item(key = "blocked_rules") {
                        RuleListSection(
                            title = stringResource(R.string.blocklist_section_blocked),
                            rules = blockRules,
                            onDeleteRule = handleDeleteRule
                        )
                    }
                }

                if (allowRules.isNotEmpty()) {
                    item(key = "allowed_rules") {
                        RuleListSection(
                            title = stringResource(R.string.blocklist_section_allowed),
                            rules = allowRules,
                            onDeleteRule = handleDeleteRule
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddBlocklistRuleDialog(
            onAdd = { pattern, matchType, label, isAllowlist ->
                if (showAddDialog) {
                    showAddDialog = false
                    haptics.confirm()
                    onAddRule(pattern, matchType, label, isAllowlist)
                }
            },
            onDismiss = {
                if (showAddDialog) {
                    showAddDialog = false
                }
            }
        )
    }
}

@Composable
private fun BlocklistOverflowMenu(
    onImportRules: () -> Unit,
    onExportRules: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.blocklist_more_actions),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.blocklist_import_rules)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.FileDownload,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onImportRules()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.blocklist_export_rules)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.FileUpload,
                        contentDescription = null
                    )
                },
                onClick = {
                    expanded = false
                    onExportRules()
                }
            )
        }
    }
}

@Composable
private fun RuleTesterSection(
    testInput: String,
    decision: BlockDecision?,
    onTestInputChange: (String) -> Unit,
    onClearInput: () -> Unit
) {
    PharosGroupedSection(title = stringResource(R.string.blocklist_section_tester)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(PharosSpacing.md),
            verticalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
        ) {
            OutlinedTextField(
                value = testInput,
                onValueChange = onTestInputChange,
                label = { Text(stringResource(R.string.blocklist_tester_label)) },
                placeholder = { Text(stringResource(R.string.blocklist_tester_placeholder)) },
                singleLine = true,
                textStyle = PharosTextStyles.tabularNumberBody,
                shape = ControlShape,
                trailingIcon = if (testInput.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = onClearInput,
                            modifier = Modifier.size(PharosSpacing.minTouchTarget)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.action_clear),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth()
            )

            if (decision != null) {
                RuleTestResultRow(decision = decision)
            }
        }
    }
}

@Composable
private fun RuleTestResultRow(decision: BlockDecision) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val (icon, tint, text) = when {
        decision.blocked && decision.reason == REASON_HIDDEN -> Triple(
            Icons.Rounded.Block,
            PharosTheme.colors.danger,
            stringResource(R.string.blocklist_test_blocked_hidden)
        )
        decision.blocked -> Triple(
            Icons.Rounded.Block,
            PharosTheme.colors.danger,
            stringResource(
                R.string.blocklist_test_blocked_rule,
                decision.matchedRule?.displaySummary().orEmpty()
            )
        )
        decision.reason == REASON_ALLOWLIST && decision.matchedRule != null -> Triple(
            Icons.Rounded.VerifiedUser,
            PharosTheme.colors.success,
            stringResource(
                R.string.blocklist_test_allowed_rule,
                decision.matchedRule.displaySummary()
            )
        )
        else -> Triple(
            Icons.Rounded.CheckCircleOutline,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.blocklist_test_not_blocked)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(StatusIconSize)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = tint,
            maxLines = if (isLargeFontScale) 4 else 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RuleListSection(
    title: String,
    rules: List<BlocklistRuleEntity>,
    onDeleteRule: (Long) -> Unit
) {
    PharosGroupedSection(title = title) {
        rules.forEachIndexed { index, rule ->
            key(rule.id) {
                BlocklistRuleRow(
                    rule = rule,
                    onDelete = { onDeleteRule(rule.id) }
                )
            }
            if (index < rules.lastIndex) {
                PharosInsetDivider(startIndent = PharosSpacing.md)
            }
        }
    }
}

@Composable
private fun BlocklistRuleRow(
    rule: BlocklistRuleEntity,
    onDelete: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val parsedMatchType = remember(rule.matchType) { parseMatchType(rule.matchType) }
    val matchTypeLabel = when (parsedMatchType) {
        BlockMatchType.EXACT -> stringResource(R.string.blocklist_match_exact)
        BlockMatchType.PREFIX -> stringResource(R.string.blocklist_match_prefix)
        BlockMatchType.MASK -> stringResource(R.string.blocklist_match_mask)
        null -> rule.matchType.lowercase(locale)
            .replaceFirstChar { it.titlecase(locale) }
    }
    val badgeTint = if (rule.isAllowlist) {
        PharosTheme.colors.success
    } else {
        PharosTheme.colors.danger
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
                Text(
                    text = rule.pattern,
                    style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                MatchTypeBadge(
                    label = matchTypeLabel,
                    tint = badgeTint
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = rule.pattern,
                        style = PharosTextStyles.tabularNumberBody.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    MatchTypeBadge(
                        label = matchTypeLabel,
                        tint = badgeTint
                    )
                }
            }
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

        Spacer(modifier = Modifier.width(PharosSpacing.xxs))

        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(PharosSpacing.minTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.blocklist_delete_rule),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(DeleteIconSize)
            )
        }
    }
}

@Composable
private fun MatchTypeBadge(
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
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AddBlocklistRuleDialog(
    onAdd: (pattern: String, matchType: BlockMatchType, label: String, isAllowlist: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var patternInput by rememberSaveable { mutableStateOf("") }
    var labelInput by rememberSaveable { mutableStateOf("") }
    var selectedMatchType by rememberSaveable { mutableStateOf(BlockMatchType.EXACT) }
    var isAllowlist by rememberSaveable { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    val trimmedPattern = patternInput.trim()
    val isPatternValid = trimmedPattern.isNotEmpty() &&
        trimmedPattern.length <= BlocklistMatcher.MAX_PATTERN_LENGTH
    val hintText = when (selectedMatchType) {
        BlockMatchType.EXACT -> stringResource(R.string.blocklist_dialog_hint_exact)
        BlockMatchType.PREFIX -> stringResource(R.string.blocklist_dialog_hint_prefix)
        BlockMatchType.MASK -> stringResource(R.string.blocklist_dialog_hint_mask)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.blocklist_add_rule),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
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
                    value = patternInput,
                    onValueChange = { next ->
                        if (next.length <= BlocklistMatcher.MAX_PATTERN_LENGTH) {
                            patternInput = next
                        }
                    },
                    label = { Text(stringResource(R.string.blocklist_dialog_pattern_label)) },
                    supportingText = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = hintText,
                                modifier = Modifier.weight(1f),
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(PharosSpacing.xs))
                            Text(
                                text = "${patternInput.length}/${BlocklistMatcher.MAX_PATTERN_LENGTH}",
                                style = PharosTextStyles.tabularNumberCaption
                            )
                        }
                    },
                    singleLine = true,
                    textStyle = PharosTextStyles.tabularNumberBody,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (selectedMatchType == BlockMatchType.MASK) {
                            KeyboardType.Text
                        } else {
                            KeyboardType.Phone
                        }
                    ),
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = stringResource(R.string.blocklist_dialog_match_type),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MatchTypeSelectorRow(
                        selected = selectedMatchType,
                        onSelect = { selectedMatchType = it }
                    )
                }

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { next ->
                        if (next.length <= MAX_LABEL_LENGTH) {
                            labelInput = next
                        }
                    },
                    label = { Text(stringResource(R.string.blocklist_dialog_label_field)) },
                    singleLine = true,
                    shape = ControlShape,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                        .clip(ControlShape)
                        .clickable(role = Role.Switch) { isAllowlist = !isAllowlist }
                        .padding(vertical = PharosSpacing.xxs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.blocklist_dialog_allowlist),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.blocklist_dialog_allowlist_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(PharosSpacing.sm))
                    Switch(
                        checked = isAllowlist,
                        onCheckedChange = { isAllowlist = it }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isPatternValid && !submitted) {
                        submitted = true
                        onAdd(trimmedPattern, selectedMatchType, labelInput.trim(), isAllowlist)
                    }
                },
                enabled = isPatternValid && !submitted,
                shape = ControlShape,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun MatchTypeSelectorRow(
    selected: BlockMatchType,
    onSelect: (BlockMatchType) -> Unit
) {
    val isLargeFontScale = LocalDensity.current.fontScale >= LARGE_FONT_SCALE_THRESHOLD
    val options = listOf(
        BlockMatchType.EXACT to stringResource(R.string.blocklist_match_exact),
        BlockMatchType.PREFIX to stringResource(R.string.blocklist_match_prefix),
        BlockMatchType.MASK to stringResource(R.string.blocklist_match_mask)
    )

    if (isLargeFontScale) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .clip(ControlShape)
                .background(PharosTheme.colors.surfaceSubtle)
                .padding(3.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEach { (matchType, label) ->
                val isSelected = matchType == selected
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clip(ChipShape)
                        .background(
                            if (isSelected) {
                                PharosTheme.colors.accentSoft
                            } else {
                                Color.Transparent
                            }
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelect(matchType) }
                        )
                        .padding(horizontal = PharosSpacing.sm, vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isSelected) {
                            PharosTheme.colors.accentInk
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .clip(ControlShape)
                .background(PharosTheme.colors.surfaceSubtle)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEach { (matchType, label) ->
                val isSelected = matchType == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = PharosSpacing.minTouchTarget)
                        .clip(ChipShape)
                        .background(
                            if (isSelected) {
                                PharosTheme.colors.accentSoft
                            } else {
                                Color.Transparent
                            }
                        )
                        .selectable(
                            selected = isSelected,
                            role = Role.RadioButton,
                            onClick = { onSelect(matchType) }
                        )
                        .padding(horizontal = PharosSpacing.xxs, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        color = if (isSelected) {
                            PharosTheme.colors.accentInk
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun parseMatchType(raw: String): BlockMatchType? =
    BlockMatchType.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }

private fun BlocklistRuleEntity.toBlockRuleOrNull(): BlockRule? {
    val parsedType = parseMatchType(matchType) ?: return null
    return BlockRule(
        id = id,
        pattern = pattern,
        matchType = parsedType,
        label = label,
        isAllowlist = isAllowlist
    )
}

private fun BlockRule.displaySummary(): String =
    label.trim().takeIf { it.isNotEmpty() } ?: pattern.trim()
