package team.pharos.contacts.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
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
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
internal const val ALPHABET_RAIL_TOUCH_WIDTH_DP = 48
private val AlphabetRailTouchWidth = ALPHABET_RAIL_TOUCH_WIDTH_DP.dp
private val AlphabetRailVisualWidth = 24.dp
private val RailLetterSlotMinHeight = 16.dp
private val RailIndicatorSize = 56.dp
private val ChipShape = RoundedCornerShape(PharosCornerRadius.chip)
internal const val MIN_LETTERS_FOR_RAIL = 4
internal const val CONTENT_TYPE_SECTION_HEADER = "section_header"
internal const val CONTENT_TYPE_CONTACT_SWIPEABLE = "contact_swipeable"
internal const val CONTENT_TYPE_CONTACT_ROW = "contact_row"
private const val SCRUBBER_HAPTIC_THROTTLE_MS = 32L
private const val SWIPE_BG_ALPHA = 0.16f
private const val SELECTED_ROW_BG_ALPHA = 0.55f
private const val MAX_THUMBNAIL_DIMENSION_PX = 168
private const val MAX_THUMBNAIL_RAW_BYTES = 4 * 1024 * 1024
private const val PHOTO_CACHE_MAX_KB = 6 * 1024
private const val PHOTO_READ_BUFFER_BYTES = 8 * 1024
private const val BYTES_PER_KB = 1024
private const val ACTION_COOLDOWN_MS = 650L
private val HairlineStrokeWidth = 0.5.dp

private class CachedContactThumbnail(
    val bitmap: ImageBitmap?,
    val sizeKb: Int
)

private val contactPhotoThumbnailCache =
    object : LruCache<String, CachedContactThumbnail>(PHOTO_CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: CachedContactThumbnail): Int =
            value.sizeKb.coerceAtLeast(1)
    }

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
    modifier: Modifier = Modifier,
    onOpenTransferHub: () -> Unit = {},
    onExportSelectedVcf: () -> Unit = {}
) {
    val haptics = rememberPharosHaptics()
    val focusManager = LocalFocusManager.current
    var lastExportTapMs by remember { mutableLongStateOf(0L) }
    var lastImportTapMs by remember { mutableLongStateOf(0L) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val showSearchAndFilters = uiState.allContacts.isNotEmpty() ||
            uiState.searchQuery.isNotEmpty() ||
            uiState.activeFilter != ContactFilter.ALL ||
            uiState.isLoading ||
            uiState.errorMessage != null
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
                        actionLabel = stringResource(R.string.action_import),
                        onAction = {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastImportTapMs >= ACTION_COOLDOWN_MS) {
                                lastImportTapMs = now
                                focusManager.clearFocus()
                                haptics.tick()
                                onOpenTransferHub()
                            }
                        },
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
                            focusManager.clearFocus()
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
                        onContactClick = { contact ->
                            focusManager.clearFocus()
                            onContactClick(contact)
                        },
                        onToggleSelection = onToggleSelection,
                        onCallClick = onCallClick,
                        onSmsClick = onSmsClick
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.isMultiSelectActive,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            ContactsMultiSelectActionBar(
                selectedCount = uiState.selectedIds.size,
                exportLabel = stringResource(R.string.action_export_selected_vcf),
                onExportSelectedVcf = {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastExportTapMs >= ACTION_COOLDOWN_MS) {
                        lastExportTapMs = now
                        focusManager.clearFocus()
                        haptics.confirm()
                        onExportSelectedVcf()
                    }
                }
            )
        }
    }
}

@Composable
private fun ContactsMultiSelectActionBar(
    selectedCount: Int,
    exportLabel: String,
    onExportSelectedVcf: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = PharosTheme.colors.accentSoft
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = HairlineStrokeWidth,
                color = PharosTheme.colors.hairline
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PharosSpacing.md, vertical = PharosSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = pluralStringResource(
                        R.plurals.selected_contacts_count,
                        selectedCount,
                        selectedCount
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = PharosTheme.colors.accentInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(PharosSpacing.sm))
                FilledTonalButton(
                    onClick = onExportSelectedVcf,
                    enabled = selectedCount > 0,
                    shape = RoundedCornerShape(PharosCornerRadius.control),
                    modifier = Modifier.defaultMinSize(minHeight = PharosSpacing.minTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.UploadFile,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(PharosSpacing.xs))
                    Text(
                        text = exportLabel,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis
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

    LaunchedEffect(uiState.groups.isEmpty()) {
        if (uiState.groups.isEmpty()) groupsExpanded = false
    }
    LaunchedEffect(uiState.accounts.size <= 1) {
        if (uiState.accounts.size <= 1) accountsExpanded = false
    }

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
                    maxLines = 2,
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
                            maxLines = 2,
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
                    maxLines = 2,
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
                                maxLines = 2,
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
    val focusManager = LocalFocusManager.current
    val sectionStartIndices = remember(uiState.sections) {
        buildAlphabetIndexMap(uiState.sections)
    }
    val sectionLetters = remember(uiState.sectionLetters, uiState.sections) {
        if (uiState.sectionLetters.isNotEmpty()) {
            uiState.sectionLetters
        } else {
            uiState.sections.map { it.key }
        }
    }
    val showRail = sectionLetters.size >= MIN_LETTERS_FOR_RAIL && !uiState.isMultiSelectActive
    val railEndPadding = if (showRail) AlphabetRailTouchWidth else 0.dp

    LaunchedEffect(listState, focusManager) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { isScrolling ->
                if (isScrolling) {
                    focusManager.clearFocus()
                }
            }
    }

    val unnamedLabel = stringResource(R.string.contacts_unnamed)

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = PharosSpacing.xxl)
        ) {
            uiState.sections.forEach { section ->
                stickyHeader(
                    key = "section_${section.key}",
                    contentType = CONTENT_TYPE_SECTION_HEADER
                ) {
                    SectionLetterHeader(
                        letter = section.key,
                        endPadding = railEndPadding
                    )
                }

                itemsIndexed(
                    items = section.items,
                    key = { index, item ->
                        contactListItemKey(
                            sectionKey = section.key,
                            contactId = item.contact.id,
                            indexInSection = index
                        )
                    },
                    contentType = { _, item ->
                        contactRowContentType(
                            isMultiSelectActive = uiState.isMultiSelectActive,
                            primaryPhone = item.primaryPhone
                        )
                    }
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
            AlphabetFastScrollOverlay(
                listState = listState,
                letters = sectionLetters,
                sectionStartIndices = sectionStartIndices,
                haptics = haptics,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

@Composable
private fun AlphabetFastScrollOverlay(
    listState: LazyListState,
    letters: List<String>,
    sectionStartIndices: Map<String, Int>,
    haptics: PharosHaptics,
    modifier: Modifier = Modifier
) {
    val coroutineScope = rememberCoroutineScope()
    var activeRailLetter by remember { mutableStateOf<String?>(null) }
    var railScrollJob by remember { mutableStateOf<Job?>(null) }
    var lastHapticAtMs by remember { mutableLongStateOf(0L) }

    val visibleSectionLetter by remember(listState, sectionStartIndices) {
        derivedStateOf {
            resolveSectionLetterForListIndex(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                sectionStartIndices = sectionStartIndices
            )
        }
    }

    val currentLetters by rememberUpdatedState(letters)
    val currentSectionStartIndices by rememberUpdatedState(sectionStartIndices)
    val highlightedLetter = activeRailLetter ?: visibleSectionLetter

    Box(modifier = modifier) {
        AlphabetFastScrollRail(
            letters = letters,
            activeLetter = highlightedLetter,
            onScrubPosition = { y, heightPx ->
                val letter = resolveFastScrollLetter(y, heightPx, currentLetters) ?: return@AlphabetFastScrollRail
                if (letter != activeRailLetter) {
                    activeRailLetter = letter
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastHapticAtMs >= SCRUBBER_HAPTIC_THROTTLE_MS) {
                        lastHapticAtMs = now
                        haptics.dragDetent()
                    }
                    val targetIndex = resolveFastScrollSectionIndex(
                        y = y,
                        railHeightPx = heightPx,
                        letters = currentLetters,
                        sectionStartIndices = currentSectionStartIndices
                    )
                    if (targetIndex != null && targetIndex >= 0) {
                        railScrollJob?.cancel()
                        railScrollJob = coroutineScope.launch {
                            listState.scrollToItem(targetIndex)
                        }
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
                .padding(end = AlphabetRailTouchWidth + PharosSpacing.sm)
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

@Composable
private fun SectionLetterHeader(
    letter: String,
    endPadding: Dp
) {
    val headerEndPadding = if (endPadding > 0.dp) endPadding else PharosSpacing.md
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(
                start = PharosSpacing.md,
                end = headerEndPadding,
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
    var lastActionAtMs by remember { mutableLongStateOf(0L) }
    val coroutineScope = rememberCoroutineScope()

    val guardedCallClick: (String) -> Unit = remember {
        { targetPhone ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
                lastActionAtMs = now
                currentOnCall(targetPhone)
            }
        }
    }

    val dismissState = rememberSwipeToDismissBoxState(
        initialValue = SwipeToDismissBoxValue.Settled
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        onDismiss = { direction ->
            when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
                        lastActionAtMs = now
                        haptics.confirm()
                        currentOnCall(currentPhone)
                    }
                    coroutineScope.launch { dismissState.reset() }
                }

                SwipeToDismissBoxValue.EndToStart -> {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastActionAtMs >= ACTION_COOLDOWN_MS) {
                        lastActionAtMs = now
                        haptics.confirm()
                        currentOnSms(currentPhone)
                    }
                    coroutineScope.launch { dismissState.reset() }
                }

                SwipeToDismissBoxValue.Settled -> Unit
            }
        },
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
            onCallClick = guardedCallClick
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

    val callablePhone = if (isMultiSelectActive) null else primaryPhone
    val showCallButton = callablePhone != null
    val trailingPadding = when {
        showCallButton && endPadding > 0.dp -> endPadding
        showCallButton -> PharosSpacing.xxs
        endPadding > 0.dp -> endPadding + PharosSpacing.xs
        else -> PharosSpacing.md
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
            val photoThumbnail = rememberContactThumbnail(contact.photoUri)
            PharosAvatar(
                name = contact.displayName,
                size = AvatarSize,
                photo = photoThumbnail,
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
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            when {
                formattedPhoneAnnotated != null -> {
                    Text(
                        text = formattedPhoneAnnotated,
                        style = PharosTextStyles.tabularNumberBody,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                !fallbackSubtitle.isNullOrBlank() -> {
                    Text(
                        text = fallbackSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (callablePhone != null) {
            Spacer(modifier = Modifier.width(PharosSpacing.xxs))
            IconButton(
                onClick = { onCallClick(callablePhone) },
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
    onScrubPosition: (Float, Int) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentOnScrub by rememberUpdatedState(onScrubPosition)
    val currentOnRelease by rememberUpdatedState(onRelease)
    var railHeightPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val minSlotHeightPx = remember(density) {
        with(density) { RailLetterSlotMinHeight.roundToPx().coerceAtLeast(1) }
    }
    val displayedLetters = remember(letters, railHeightPx, minSlotHeightPx) {
        val maxSlots = if (railHeightPx > 0) {
            (railHeightPx / minSlotHeightPx).coerceAtLeast(MIN_LETTERS_FOR_RAIL)
        } else {
            letters.size
        }
        buildDisplayedRailLabels(letters, maxSlots)
    }

    Box(
        modifier = modifier
            .width(AlphabetRailTouchWidth)
            .defaultMinSize(minWidth = AlphabetRailTouchWidth)
            .onSizeChanged { railHeightPx = it.height }
            .pointerInput(Unit) {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        currentOnScrub(down.position.y, railHeightPx)
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUpIgnoreConsumed()) {
                                change.consume()
                                break
                            }
                            currentOnScrub(change.position.y, railHeightPx)
                            change.consume()
                        }
                    } finally {
                        currentOnRelease()
                    }
                }
            },
        contentAlignment = Alignment.CenterEnd
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(AlphabetRailVisualWidth)
                .padding(end = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            displayedLetters.forEach { letter ->
                val isActive = letter == activeLetter
                Text(
                    text = letter,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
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
}

internal fun buildAlphabetIndexMap(sections: List<ContactSection>): Map<String, Int> {
    if (sections.isEmpty()) return emptyMap()
    val map = LinkedHashMap<String, Int>(sections.size)
    var runningIndex = 0
    for (section in sections) {
        if (section.key.isNotEmpty() && !map.containsKey(section.key)) {
            map[section.key] = runningIndex
        }
        runningIndex += 1 + section.items.size
    }
    return map
}

internal fun resolveFastScrollLetter(
    y: Float,
    railHeightPx: Int,
    letters: List<String>
): String? {
    if (letters.isEmpty() || railHeightPx <= 0 || !y.isFinite()) return null
    val fraction = (y / railHeightPx.toFloat()).coerceIn(0f, 1f)
    val index = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
    return letters[index]
}

internal fun resolveFastScrollSectionIndex(
    y: Float,
    railHeightPx: Int,
    letters: List<String>,
    sectionStartIndices: Map<String, Int>
): Int? {
    val letter = resolveFastScrollLetter(y, railHeightPx, letters) ?: return null
    return sectionStartIndices[letter]
}

internal fun resolveSectionLetterForListIndex(
    firstVisibleItemIndex: Int,
    sectionStartIndices: Map<String, Int>
): String? {
    if (sectionStartIndices.isEmpty() || firstVisibleItemIndex < 0) return null
    var matchedLetter: String? = null
    var bestStart = Int.MIN_VALUE
    for ((letter, startIndex) in sectionStartIndices) {
        if (startIndex <= firstVisibleItemIndex && startIndex >= bestStart) {
            bestStart = startIndex
            matchedLetter = letter
        }
    }
    return matchedLetter
}

internal fun buildDisplayedRailLabels(
    letters: List<String>,
    maxVisibleSlots: Int
): List<String> {
    if (letters.isEmpty() || maxVisibleSlots <= 0) return emptyList()
    if (letters.size <= maxVisibleSlots) return letters
    if (maxVisibleSlots == 1) return listOf(letters.first())
    val result = ArrayList<String>(maxVisibleSlots)
    val lastSourceIndex = letters.lastIndex
    val denominator = maxVisibleSlots - 1
    for (slot in 0 until maxVisibleSlots) {
        val sourceIndex = (slot * lastSourceIndex + denominator / 2) / denominator
        result.add(letters[sourceIndex.coerceIn(0, lastSourceIndex)])
    }
    return result
}

internal fun contactListItemKey(
    sectionKey: String,
    contactId: Long,
    indexInSection: Int
): String = if (contactId > 0L) {
    "contact_$contactId"
} else {
    "contact_${sectionKey}_idx_$indexInSection"
}

internal fun contactRowContentType(
    isMultiSelectActive: Boolean,
    primaryPhone: String?
): String = if (!isMultiSelectActive && !primaryPhone.isNullOrBlank()) {
    CONTENT_TYPE_CONTACT_SWIPEABLE
} else {
    CONTENT_TYPE_CONTACT_ROW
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

internal fun mapPhoneHighlightRangesToFormatted(
    rawPhone: String,
    formattedPhone: String,
    rawMatches: List<ContactsHighlightRange>
): List<ContactsHighlightRange> {
    if (rawMatches.isEmpty() || rawPhone.isEmpty() || formattedPhone.isEmpty()) {
        return emptyList()
    }

    val matchedDigitIndices = mutableSetOf<Int>()
    val rawDigits = StringBuilder(rawPhone.length)
    var rawDigitIndex = 0
    for (i in rawPhone.indices) {
        val ch = rawPhone[i]
        if (ch.isDigit()) {
            rawDigits.append(ch)
            if (rawMatches.any { i >= it.start && i < it.endExclusive }) {
                matchedDigitIndices.add(rawDigitIndex)
            }
            rawDigitIndex++
        }
    }
    if (matchedDigitIndices.isEmpty()) return emptyList()

    val formattedDigits = PhoneNormalizer.searchableDigits(formattedPhone)
    val rawDigitsText = rawDigits.toString()
    val digitShift = when {
        formattedDigits.length == rawDigitsText.length -> 0
        formattedDigits.length > rawDigitsText.length && formattedDigits.endsWith(rawDigitsText) ->
            formattedDigits.length - rawDigitsText.length
        rawDigitsText.length > formattedDigits.length && rawDigitsText.endsWith(formattedDigits) ->
            -(rawDigitsText.length - formattedDigits.length)
        else -> return emptyList()
    }

    val targetDigitIndices = matchedDigitIndices.mapNotNullTo(HashSet(matchedDigitIndices.size)) { idx ->
        val shifted = idx + digitShift
        if (shifted in formattedDigits.indices) shifted else null
    }
    if (targetDigitIndices.isEmpty()) return emptyList()

    val mappedRanges = mutableListOf<ContactsHighlightRange>()
    var formattedDigitIndex = 0
    var runStart = -1
    var lastMatchedCharIndex = -1
    for (i in formattedPhone.indices) {
        if (formattedPhone[i].isDigit()) {
            if (formattedDigitIndex in targetDigitIndices) {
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
    return mappedRanges
}

private fun formatAndHighlightPhone(
    rawPhone: String,
    rawMatches: List<ContactsHighlightRange>,
    highlightBackground: Color,
    highlightColor: Color
): AnnotatedString {
    val formatted = PhoneNormalizer.format(rawPhone)
    val mappedRanges = mapPhoneHighlightRangesToFormatted(
        rawPhone = rawPhone,
        formattedPhone = formatted,
        rawMatches = rawMatches
    )
    return if (mappedRanges.isEmpty()) {
        AnnotatedString(formatted)
    } else {
        applyHighlightRanges(
            text = formatted,
            ranges = mappedRanges,
            highlightBackground = highlightBackground,
            highlightColor = highlightColor
        )
    }
}

@Composable
private fun rememberContactThumbnail(photoUri: String?): ImageBitmap? {
    val uriKey = photoUri?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val context = LocalContext.current
    val appResolver = remember(context) {
        (context.applicationContext ?: context).contentResolver
    }
    val cachedEntry = remember(uriKey) {
        contactPhotoThumbnailCache.get(uriKey)
    }
    var thumbnail by remember(uriKey) {
        mutableStateOf(cachedEntry?.bitmap)
    }

    if (cachedEntry == null) {
        LaunchedEffect(uriKey, appResolver) {
            val existing = contactPhotoThumbnailCache.get(uriKey)
            if (existing != null) {
                thumbnail = existing.bitmap
                return@LaunchedEffect
            }
            val loaded = loadContactThumbnailFromContentUri(appResolver, uriKey)
            val sizeKb = loaded?.let { image ->
                ((image.width * image.height * 4) / BYTES_PER_KB).coerceAtLeast(1)
            } ?: 1
            contactPhotoThumbnailCache.put(
                uriKey,
                CachedContactThumbnail(bitmap = loaded, sizeKb = sizeKb)
            )
            thumbnail = loaded
        }
    }

    return thumbnail
}

private suspend fun loadContactThumbnailFromContentUri(
    resolver: ContentResolver,
    uriString: String
): ImageBitmap? = withContext(Dispatchers.IO) {
    val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
    if (!isLocalContentUri(uri)) return@withContext null
    val bytes = readBoundedContentBytes(resolver, uri) ?: return@withContext null
    val decoded = decodeThumbnailBitmap(bytes, MAX_THUMBNAIL_DIMENSION_PX) ?: return@withContext null
    val scaled = downscaleThumbnailIfNeeded(decoded, MAX_THUMBNAIL_DIMENSION_PX)
    scaled.asImageBitmap()
}

private fun isLocalContentUri(uri: Uri): Boolean {
    val scheme = uri.scheme ?: return false
    return scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) &&
        !uri.authority.isNullOrBlank()
}

private fun readBoundedContentBytes(resolver: ContentResolver, uri: Uri): ByteArray? = runCatching {
    resolver.openInputStream(uri)?.use { stream ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(PHOTO_READ_BUFFER_BYTES)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            total += read
            if (total > MAX_THUMBNAIL_RAW_BYTES) return@runCatching null
            output.write(buffer, 0, read)
        }
        output.toByteArray().takeIf { it.isNotEmpty() }
    }
}.getOrNull()

private fun decodeThumbnailBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

    var sampleSize = 1
    while (
        bounds.outWidth / sampleSize > maxDimension * 2 ||
        bounds.outHeight / sampleSize > maxDimension * 2
    ) {
        sampleSize *= 2
    }

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
}.getOrNull()

private fun downscaleThumbnailIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
    val largest = max(bitmap.width, bitmap.height)
    if (largest <= maxDimension) return bitmap
    val ratio = maxDimension.toFloat() / largest.toFloat()
    val targetWidth = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val targetHeight = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return runCatching {
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        scaled
    }.getOrDefault(bitmap)
}
