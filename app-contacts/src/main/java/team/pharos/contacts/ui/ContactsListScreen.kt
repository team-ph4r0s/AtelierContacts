package team.pharos.contacts.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import team.pharos.common.ContactAccountInfo
import team.pharos.common.ContactGroupInfo
import team.pharos.common.ContactRecord
import team.pharos.common.PhoneNormalizer
import team.pharos.contacts.R
import team.pharos.design.chrome.PharosSearchBar
import team.pharos.design.components.PharosAvatar
import team.pharos.design.components.PharosEmptyState
import team.pharos.design.components.PharosErrorState
import team.pharos.design.components.PharosInsetDivider
import team.pharos.design.components.PharosLoadingListSkeleton
import team.pharos.design.haptics.PharosHaptics
import team.pharos.design.haptics.rememberPharosHaptics
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing
import team.pharos.design.tokens.PharosTextStyles

private val AvatarSize = 42.dp
private val RowSlotSpacing = 14.dp
private val AlphabetRailWidth = 24.dp
private val RailIndicatorSize = 56.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
private const val MIN_LETTERS_FOR_RAIL = 4
private const val SWIPE_BG_ALPHA = 0.16f
private const val SELECTED_ROW_BG_ALPHA = 0.55f

@Suppress("UNUSED_PARAMETER")
@Composable
fun ContactsListScreen(
    uiState: ContactsUiState,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (ContactFilter, String?, String?) -> Unit,
    onContactClick: (ContactRecord) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit,
    onToggleFavorite: (ContactRecord) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberPharosHaptics()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val showSearchAndFilters = uiState.allContacts.isNotEmpty() || uiState.searchQuery.isNotEmpty() || uiState.isLoading || uiState.errorMessage != null
        if (showSearchAndFilters) {
            PharosSearchBar(
                query = uiState.searchQuery,
                onQueryChange = onSearchQueryChange,
                placeholder = stringResource(R.string.search_contacts_hint),
                clearContentDescription = stringResource(R.string.search_clear),
                modifier = Modifier.padding(
                    start = PharosSpacing.md,
                    end = PharosSpacing.md,
                    top = PharosSpacing.xs
                )
            )

            ContactFilterChipRow(
                uiState = uiState,
                onSelectFilter = { filter, groupTitle, accountKey ->
                    haptics.tick()
                    onSelectFilter(filter, groupTitle, accountKey)
                },
                modifier = Modifier.padding(top = PharosSpacing.xs, bottom = PharosSpacing.xxs)
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                uiState.isLoading && uiState.allContacts.isEmpty() -> {
                    PharosLoadingListSkeleton(
                        rowCount = 8,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                uiState.errorMessage != null -> {
                    PharosErrorState(
                        title = stringResource(R.string.contacts_error_title),
                        description = uiState.errorMessage,
                        retryLabel = stringResource(R.string.contacts_retry),
                        onRetry = onRefresh,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                uiState.allContacts.isEmpty() -> {
                    PharosEmptyState(
                        icon = Icons.Rounded.PersonOutline,
                        title = stringResource(R.string.contacts_empty_title),
                        description = stringResource(R.string.contacts_empty_desc),
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                uiState.sections.isEmpty() -> {
                    PharosEmptyState(
                        icon = Icons.Rounded.SearchOff,
                        title = stringResource(R.string.contacts_no_results_title),
                        description = stringResource(R.string.contacts_no_results_desc),
                        actionLabel = stringResource(R.string.contacts_reset_filters),
                        onAction = {
                            onSearchQueryChange("")
                            onSelectFilter(ContactFilter.ALL, null, null)
                        },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                else -> {
                    ContactsSectionedList(
                        uiState = uiState,
                        haptics = haptics,
                        onContactClick = onContactClick,
                        onToggleSelection = onToggleSelection,
                        onCallClick = onCallClick,
                        onSmsClick = onSmsClick
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactFilterChipRow(
    uiState: ContactsUiState,
    onSelectFilter: (ContactFilter, String?, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var groupsExpanded by remember { mutableStateOf(false) }
    var accountsExpanded by remember { mutableStateOf(false) }

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = PharosTheme.colors.accentSoft,
        selectedLabelColor = PharosTheme.colors.accentInk,
        selectedTrailingIconColor = PharosTheme.colors.accentInk,
        containerColor = Color.Transparent,
        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val chipBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = false,
        borderColor = PharosTheme.colors.hairline,
        selectedBorderColor = Color.Transparent
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.md),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = uiState.activeFilter == ContactFilter.ALL,
            onClick = { onSelectFilter(ContactFilter.ALL, null, null) },
            label = {
                FilterChipCountLabel(
                    title = stringResource(R.string.filter_all),
                    count = uiState.allContacts.size
                )
            },
            shape = ChipShape,
            colors = chipColors,
            border = if (uiState.activeFilter == ContactFilter.ALL) null else chipBorder
        )

        if (uiState.favoritesCount > 0 || uiState.activeFilter == ContactFilter.FAVORITES) {
            FilterChip(
                selected = uiState.activeFilter == ContactFilter.FAVORITES,
                onClick = { onSelectFilter(ContactFilter.FAVORITES, null, null) },
                label = {
                    FilterChipCountLabel(
                        title = stringResource(R.string.filter_favorites),
                        count = uiState.favoritesCount.takeIf { it > 0 }
                    )
                },
                shape = ChipShape,
                colors = chipColors,
                border = if (uiState.activeFilter == ContactFilter.FAVORITES) null else chipBorder
            )
        }

        if (uiState.groups.isNotEmpty()) {
            GroupsFilterChip(
                groups = uiState.groups,
                isSelected = uiState.activeFilter == ContactFilter.GROUP,
                selectedGroupTitle = uiState.selectedGroupTitle,
                expanded = groupsExpanded,
                onExpandedChange = { groupsExpanded = it },
                onSelectGroup = { title ->
                    groupsExpanded = false
                    onSelectFilter(ContactFilter.GROUP, title, null)
                },
                chipColors = chipColors,
                chipBorder = chipBorder
            )
        }

        if (uiState.needsAttentionCount > 0 || uiState.activeFilter == ContactFilter.NEEDS_ATTENTION) {
            FilterChip(
                selected = uiState.activeFilter == ContactFilter.NEEDS_ATTENTION,
                onClick = { onSelectFilter(ContactFilter.NEEDS_ATTENTION, null, null) },
                label = {
                    FilterChipCountLabel(
                        title = stringResource(R.string.filter_needs_attention),
                        count = uiState.needsAttentionCount.takeIf { it > 0 }
                    )
                },
                shape = ChipShape,
                colors = chipColors,
                border = if (uiState.activeFilter == ContactFilter.NEEDS_ATTENTION) null else chipBorder
            )
        }

        if (uiState.accounts.size > 1) {
            AccountsFilterChip(
                accounts = uiState.accounts,
                isSelected = uiState.activeFilter == ContactFilter.ACCOUNT,
                selectedAccountKey = uiState.selectedAccountKey,
                expanded = accountsExpanded,
                onExpandedChange = { accountsExpanded = it },
                onSelectAccount = { key ->
                    accountsExpanded = false
                    onSelectFilter(ContactFilter.ACCOUNT, null, key)
                },
                chipColors = chipColors,
                chipBorder = chipBorder
            )
        }
    }
}

@Composable
private fun FilterChipCountLabel(
    title: String,
    count: Int?
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false
        )
        if (count != null) {
            Text(
                text = count.toString(),
                style = PharosTextStyles.tabularNumberCaption,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun GroupsFilterChip(
    groups: List<ContactGroupInfo>,
    isSelected: Boolean,
    selectedGroupTitle: String?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectGroup: (String) -> Unit,
    chipColors: androidx.compose.material3.SelectableChipColors,
    chipBorder: androidx.compose.foundation.BorderStroke
) {
    val labelText = if (isSelected && !selectedGroupTitle.isNullOrBlank()) {
        selectedGroupTitle
    } else {
        stringResource(R.string.filter_groups)
    }

    Box {
        FilterChip(
            selected = isSelected,
            onClick = { onExpandedChange(true) },
            label = {
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            shape = ChipShape,
            colors = chipColors,
            border = if (isSelected) null else chipBorder
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            groups.forEach { group ->
                val isCurrent = isSelected && group.title == selectedGroupTitle
                DropdownMenuItem(
                    text = {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isCurrent) {
                                PharosTheme.colors.accentInk
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    onClick = { onSelectGroup(group.title) }
                )
            }
        }
    }
}

@Composable
private fun AccountsFilterChip(
    accounts: List<ContactAccountInfo>,
    isSelected: Boolean,
    selectedAccountKey: String?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectAccount: (String) -> Unit,
    chipColors: androidx.compose.material3.SelectableChipColors,
    chipBorder: androidx.compose.foundation.BorderStroke
) {
    val selectedAccount = remember(accounts, selectedAccountKey) {
        if (selectedAccountKey == null) null
        else accounts.firstOrNull { ContactsSearchFilter.accountKey(it) == selectedAccountKey }
    }
    val labelText = if (isSelected && selectedAccount != null) {
        selectedAccount.displayLabel()
    } else {
        stringResource(R.string.filter_accounts)
    }

    Box {
        FilterChip(
            selected = isSelected,
            onClick = { onExpandedChange(true) },
            label = {
                Text(
                    text = labelText,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            },
            shape = ChipShape,
            colors = chipColors,
            border = if (isSelected) null else chipBorder
        )

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            accounts.forEach { account ->
                val key = ContactsSearchFilter.accountKey(account)
                val isCurrent = isSelected && key == selectedAccountKey
                DropdownMenuItem(
                    text = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.sm)
                        ) {
                            Text(
                                text = account.displayLabel(),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isCurrent) {
                                    PharosTheme.colors.accentInk
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = account.contactCount.toString(),
                                style = PharosTextStyles.tabularNumberCaption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    },
                    onClick = { onSelectAccount(key) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactsSectionedList(
    uiState: ContactsUiState,
    haptics: PharosHaptics,
    onContactClick: (ContactRecord) -> Unit,
    onToggleSelection: (Long) -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit
) {
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val showRail = uiState.sectionLetters.size >= MIN_LETTERS_FOR_RAIL && !uiState.isMultiSelectActive
    val railEndPadding = if (showRail) AlphabetRailWidth else 0.dp
    var activeRailLetter by remember { mutableStateOf<String?>(null) }

    val sectionStartIndices = remember(uiState.sections) {
        val map = LinkedHashMap<String, Int>(uiState.sections.size)
        var runningIndex = 0
        uiState.sections.forEach { section ->
            map[section.key] = runningIndex
            runningIndex += 1 + section.items.size
        }
        map
    }

    val unnamedLabel = stringResource(R.string.contacts_unnamed)

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = PharosSpacing.xxl)
        ) {
            uiState.sections.forEach { section ->
                stickyHeader(key = "section_${section.key}") {
                    SectionLetterHeader(
                        letter = section.key,
                        endPadding = railEndPadding
                    )
                }

                itemsIndexed(
                    items = section.items,
                    key = { _, item -> item.contact.id }
                ) { index, item ->
                    val isSelected = item.contact.id in uiState.selectedIds
                    val phone = item.primaryPhone?.takeIf { it.isNotBlank() }

                    Column(modifier = Modifier.fillMaxWidth()) {
                        if (!uiState.isMultiSelectActive && phone != null) {
                            SwipeableContactRow(
                                item = item,
                                phone = phone,
                                unnamedLabel = unnamedLabel,
                                endPadding = railEndPadding,
                                haptics = haptics,
                                onClick = { onContactClick(item.contact) },
                                onLongClick = {
                                    haptics.confirm()
                                    onToggleSelection(item.contact.id)
                                },
                                onCallClick = onCallClick,
                                onSmsClick = onSmsClick
                            )
                        } else {
                            ContactRowContent(
                                item = item,
                                primaryPhone = phone,
                                unnamedLabel = unnamedLabel,
                                isSelected = isSelected,
                                isMultiSelectActive = uiState.isMultiSelectActive,
                                endPadding = railEndPadding,
                                onClick = {
                                    if (uiState.isMultiSelectActive) {
                                        haptics.tick()
                                        onToggleSelection(item.contact.id)
                                    } else {
                                        onContactClick(item.contact)
                                    }
                                },
                                onLongClick = {
                                    haptics.confirm()
                                    onToggleSelection(item.contact.id)
                                },
                                onCallClick = onCallClick
                            )
                        }

                        if (index < section.items.lastIndex) {
                            PharosInsetDivider(
                                startIndent = PharosSpacing.listInsetStart,
                                endIndent = railEndPadding
                            )
                        }
                    }
                }
            }
        }

        if (showRail) {
            AlphabetFastScrollRail(
                letters = uiState.sectionLetters,
                activeLetter = activeRailLetter,
                onSelectLetter = { letter ->
                    if (letter != activeRailLetter) {
                        activeRailLetter = letter
                        haptics.tick()
                        val targetIndex = sectionStartIndices[letter]
                        if (targetIndex != null) {
                            coroutineScope.launch { listState.scrollToItem(targetIndex) }
                        }
                    }
                },
                onRelease = { activeRailLetter = null },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(vertical = PharosSpacing.xs)
            )

            AnimatedVisibility(
                visible = activeRailLetter != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = AlphabetRailWidth + PharosSpacing.lg)
            ) {
                Box(
                    modifier = Modifier
                        .size(RailIndicatorSize)
                        .clip(CircleShape)
                        .background(PharosTheme.colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = activeRailLetter.orEmpty(),
                        style = MaterialTheme.typography.headlineMedium,
                        color = PharosTheme.colors.accentInk,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLetterHeader(
    letter: String,
    endPadding: Dp
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(
                start = PharosSpacing.md,
                end = PharosSpacing.md + endPadding,
                top = PharosSpacing.xs,
                bottom = PharosSpacing.xxs
            )
    ) {
        Text(
            text = letter,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = PharosTheme.colors.accentInk,
            maxLines = 1,
            modifier = Modifier.semantics { heading() }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableContactRow(
    item: FilteredContactItem,
    phone: String,
    unnamedLabel: String,
    endPadding: Dp,
    haptics: PharosHaptics,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCallClick: (String) -> Unit,
    onSmsClick: (String) -> Unit
) {
    val currentPhone by rememberUpdatedState(phone)
    val currentOnCall by rememberUpdatedState(onCallClick)
    val currentOnSms by rememberUpdatedState(onSmsClick)

    val dismissState = rememberSwipeToDismissBoxState(
        initialValue = SwipeToDismissBoxValue.Settled,
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    haptics.confirm()
                    currentOnCall(currentPhone)
                    false
                }

                SwipeToDismissBoxValue.EndToStart -> {
                    haptics.confirm()
                    currentOnSms(currentPhone)
                    false
                }

                SwipeToDismissBoxValue.Settled -> false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            SwipeActionBackground(direction = dismissState.dismissDirection)
        }
    ) {
        ContactRowContent(
            item = item,
            primaryPhone = phone,
            unnamedLabel = unnamedLabel,
            isSelected = false,
            isMultiSelectActive = false,
            endPadding = endPadding,
            onClick = onClick,
            onLongClick = onLongClick,
            onCallClick = onCallClick
        )
    }
}

@Composable
private fun SwipeActionBackground(direction: SwipeToDismissBoxValue) {
    val backgroundColor = when (direction) {
        SwipeToDismissBoxValue.StartToEnd -> PharosTheme.colors.success.copy(alpha = SWIPE_BG_ALPHA)
        SwipeToDismissBoxValue.EndToStart -> PharosTheme.colors.accentSoft
        SwipeToDismissBoxValue.Settled -> MaterialTheme.colorScheme.background
    }
    val alignment = when (direction) {
        SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
        SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
        SwipeToDismissBoxValue.Settled -> Alignment.CenterStart
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundColor)
            .padding(horizontal = PharosSpacing.lg),
        contentAlignment = alignment
    ) {
        when (direction) {
            SwipeToDismissBoxValue.StartToEnd -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = PharosTheme.colors.success,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.action_call),
                        style = MaterialTheme.typography.labelLarge,
                        color = PharosTheme.colors.success
                    )
                }
            }

            SwipeToDismissBoxValue.EndToStart -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs)
                ) {
                    Text(
                        text = stringResource(R.string.action_message),
                        style = MaterialTheme.typography.labelLarge,
                        color = PharosTheme.colors.accentInk
                    )
                    Icon(
                        imageVector = Icons.Rounded.Sms,
                        contentDescription = null,
                        tint = PharosTheme.colors.accentInk,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            SwipeToDismissBoxValue.Settled -> Unit
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContactRowContent(
    item: FilteredContactItem,
    primaryPhone: String?,
    unnamedLabel: String,
    isSelected: Boolean,
    isMultiSelectActive: Boolean,
    endPadding: Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onCallClick: (String) -> Unit
) {
    val contact = item.contact
    val hasDisplayName = contact.displayName.isNotBlank()
    val displayName = if (hasDisplayName) contact.displayName else unnamedLabel
    val highlightBg = PharosTheme.colors.accentSoft
    val highlightInk = PharosTheme.colors.accentInk

    val titleAnnotated = remember(displayName, hasDisplayName, item.nameMatches, highlightBg, highlightInk) {
        if (hasDisplayName && item.nameMatches.isNotEmpty()) {
            applyHighlightRanges(
                text = displayName,
                ranges = item.nameMatches,
                highlightBackground = highlightBg,
                highlightColor = highlightInk
            )
        } else {
            AnnotatedString(displayName)
        }
    }

    val formattedPhoneAnnotated = remember(primaryPhone, item.phoneMatches, highlightBg, highlightInk) {
        if (primaryPhone == null) {
            null
        } else {
            formatAndHighlightPhone(
                rawPhone = primaryPhone,
                rawMatches = item.phoneMatches,
                highlightBackground = highlightBg,
                highlightColor = highlightInk
            )
        }
    }

    val fallbackSubtitle = remember(contact.organization, contact.title, contact.emails, contact.emailEntries) {
        buildFallbackSubtitle(contact)
    }

    val rowBackground = if (isSelected) {
        PharosTheme.colors.accentSoft.copy(alpha = SELECTED_ROW_BG_ALPHA)
    } else {
        MaterialTheme.colorScheme.background
    }

    val showCallButton = !isMultiSelectActive && primaryPhone != null
    val trailingPadding = if (showCallButton) {
        endPadding + PharosSpacing.xxs
    } else {
        endPadding + PharosSpacing.md
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackground)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .defaultMinSize(minHeight = PharosSpacing.listRowMinHeight)
            .padding(
                start = PharosSpacing.md,
                end = trailingPadding,
                top = 10.dp,
                bottom = 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(AvatarSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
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
                name = contact.displayName,
                size = AvatarSize,
                isStarred = contact.favorite
            )
        }

        Spacer(modifier = Modifier.width(RowSlotSpacing))

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = titleAnnotated,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            when {
                formattedPhoneAnnotated != null -> {
                    Text(
                        text = formattedPhoneAnnotated,
                        style = PharosTextStyles.tabularNumberBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                !fallbackSubtitle.isNullOrBlank() -> {
                    Text(
                        text = fallbackSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (showCallButton && primaryPhone != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            IconButton(
                onClick = { onCallClick(primaryPhone) },
                modifier = Modifier.size(PharosSpacing.minTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = stringResource(R.string.action_call),
                    tint = PharosTheme.colors.accentInk,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun AlphabetFastScrollRail(
    letters: List<String>,
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentLetters by rememberUpdatedState(letters)
    val currentOnSelect by rememberUpdatedState(onSelectLetter)
    val currentOnRelease by rememberUpdatedState(onRelease)
    var railHeightPx by remember { mutableStateOf(0) }

    Column(
        modifier = modifier
            .width(AlphabetRailWidth)
            .onSizeChanged { railHeightPx = it.height }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    selectLetterForY(down.position.y, railHeightPx, currentLetters, currentOnSelect)
                    down.consume()

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) {
                            change.consume()
                            break
                        }
                        selectLetterForY(change.position.y, railHeightPx, currentLetters, currentOnSelect)
                        change.consume()
                    }
                    currentOnRelease()
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        letters.forEach { letter ->
            val isActive = letter == activeLetter
            Text(
                text = letter,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (isActive) {
                    PharosTheme.colors.accentInk
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun selectLetterForY(
    y: Float,
    heightPx: Int,
    letters: List<String>,
    onSelect: (String) -> Unit
) {
    if (letters.isEmpty() || heightPx <= 0) return
    val fraction = (y / heightPx.toFloat()).coerceIn(0f, 1f)
    val index = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
    onSelect(letters[index])
}

private fun ContactAccountInfo.displayLabel(): String =
    name.ifBlank { type }

private fun buildFallbackSubtitle(contact: ContactRecord): String? {
    val org = contact.organization.trim()
    val role = contact.title.trim()
    if (org.isNotEmpty() && role.isNotEmpty() && !org.equals(role, ignoreCase = true)) {
        return "$org · $role"
    }
    if (org.isNotEmpty()) return org
    if (role.isNotEmpty()) return role
    return contact.effectiveEmails().firstOrNull { it.address.isNotBlank() }?.address?.trim()
}

private fun applyHighlightRanges(
    text: String,
    ranges: List<ContactsHighlightRange>,
    highlightBackground: Color,
    highlightColor: Color
): AnnotatedString = buildAnnotatedString {
    append(text)
    val highlightStyle = SpanStyle(
        background = highlightBackground,
        color = highlightColor,
        fontWeight = FontWeight.Medium
    )
    ranges.forEach { range ->
        val start = range.start.coerceIn(0, text.length)
        val end = range.endExclusive.coerceIn(start, text.length)
        if (start < end) {
            addStyle(style = highlightStyle, start = start, end = end)
        }
    }
}

private fun formatAndHighlightPhone(
    rawPhone: String,
    rawMatches: List<ContactsHighlightRange>,
    highlightBackground: Color,
    highlightColor: Color
): AnnotatedString {
    val formatted = PhoneNormalizer.format(rawPhone)
    if (rawMatches.isEmpty()) {
        return AnnotatedString(formatted)
    }

    val matchedDigitIndices = mutableSetOf<Int>()
    var rawDigitIndex = 0
    for (i in rawPhone.indices) {
        if (rawPhone[i].isDigit()) {
            if (rawMatches.any { i >= it.start && i < it.endExclusive }) {
                matchedDigitIndices.add(rawDigitIndex)
            }
            rawDigitIndex++
        }
    }

    val formattedDigitCount = formatted.count(Char::isDigit)
    if (matchedDigitIndices.isEmpty() || formattedDigitCount != rawDigitIndex) {
        return applyHighlightRanges(
            text = rawPhone,
            ranges = rawMatches,
            highlightBackground = highlightBackground,
            highlightColor = highlightColor
        )
    }

    val mappedRanges = mutableListOf<ContactsHighlightRange>()
    var formattedDigitIndex = 0
    var runStart = -1
    var lastMatchedCharIndex = -1
    for (i in formatted.indices) {
        if (formatted[i].isDigit()) {
            if (formattedDigitIndex in matchedDigitIndices) {
                if (runStart == -1) runStart = i
                lastMatchedCharIndex = i
            } else if (runStart != -1) {
                mappedRanges.add(ContactsHighlightRange(runStart, lastMatchedCharIndex + 1))
                runStart = -1
                lastMatchedCharIndex = -1
            }
            formattedDigitIndex++
        }
    }
    if (runStart != -1) {
        mappedRanges.add(ContactsHighlightRange(runStart, lastMatchedCharIndex + 1))
    }

    return applyHighlightRanges(
        text = formatted,
        ranges = mappedRanges,
        highlightBackground = highlightBackground,
        highlightColor = highlightColor
    )
}
